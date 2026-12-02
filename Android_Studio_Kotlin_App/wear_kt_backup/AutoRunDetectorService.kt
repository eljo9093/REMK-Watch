package eu.remk.coaching.wear

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * RE:MK 360° Automatische Lauferkennung (v38.3 Final – Pixel Watch 4 / Wear OS 5)
 * - Alltag (Standby): Nutzt ausschließlich Sensor.TYPE_STEP_DETECTOR (GPS bleibt 100 % AUS!).
 * - Trigger: Kadenz >= 145 SPM über >= 95 Sek. am Stück (ohne laufende manuelle Session).
 * - Start: Kurze Vibration + Hinweis „🏃 Lauf erkannt · Läuft / ✕ Abbrechen“, schaltet GPS &
 *   Barometer zu und rechnet Startzeit + Startstrecke (~0,95 m/Schritt) verlustfrei zurück.
 * - Auto-Pause (15s Stillstand) + Auto-Stopp (4 Min. ohne Lauf-Kadenz) -> speichert am Ende
 *   STRIKT EIN Event WATCH_CARDIO_SAVED (autoStarted = true) mit verdichteten Kurven.
 */
class AutoRunDetectorService : Service(), SensorEventListener, LocationListener {

    companion object {
        const val CHANNEL_ID = "remk_auto_run_channel_v383"
        const val NOTIF_ID_STANDBY = 38310
        const val NOTIF_ID_RUNNING = 38311

        const val ACTION_START_WATCHER = "eu.remk.coaching.wear.AUTO_RUN_START"
        const val ACTION_STOP_WATCHER = "eu.remk.coaching.wear.AUTO_RUN_STOP"
        const val ACTION_CANCEL_DETECTED = "eu.remk.coaching.wear.AUTO_RUN_CANCEL"
        const val ACTION_HANDOVER_TO_APP = "eu.remk.coaching.wear.AUTO_RUN_HANDOVER"

        @Volatile var isWatcherRunning: Boolean = false
        @Volatile var isAutoRunActive: Boolean = false
        @Volatile var manualSessionActiveInApp: Boolean = false

        // Live-Übergabe-Werte, falls der Nutzer auf die Benachrichtigung tippt & Screen 3 öffnet
        @Volatile var handoverStartMs: Long = 0L
        @Volatile var handoverDistKm: Float = 0f
        @Volatile var handoverMovingSec: Int = 0
        @Volatile var handoverElevGainM: Float = 0f
        @Volatile var handoverElevLossM: Float = 0f

        fun startWatcher(context: Context) {
            try {
                val i = Intent(context.applicationContext, AutoRunDetectorService::class.java).apply {
                    action = ACTION_START_WATCHER
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.applicationContext.startForegroundService(i)
                } else {
                    context.applicationContext.startService(i)
                }
            } catch (e: Exception) {}
        }

        fun stopWatcher(context: Context) {
            try {
                val i = Intent(context.applicationContext, AutoRunDetectorService::class.java).apply {
                    action = ACTION_STOP_WATCHER
                }
                context.applicationContext.startService(i)
            } catch (e: Exception) {}
        }
    }

    private var sensorManager: SensorManager? = null
    private var locationManager: LocationManager? = null
    private val handler = Handler(Looper.getMainLooper())

    // Standby cadence sliding window
    private val stepTimestampsMs = ArrayDeque<Long>()
    private var sustainedRunStartMs = 0L
    private var preTriggerSteps = 0

    // Active auto-run recording state
    private var runStartMs = 0L
    private var lastMoveMs = 0L
    private var lastRunCadenceMs = 0L
    private var movingSec = 0
    private var distKm = 0.0f
    private var lastLoc: Location? = null
    private var smoothedAltM: Float? = null
    private var minAltM = Float.MAX_VALUE
    private var maxAltM = -Float.MAX_VALUE
    private var elevGainM = 0.0f
    private var elevLossM = 0.0f
    private var liveHr = 0
    private var hrSum = 0L
    private var hrCnt = 0
    private var minHr = 999
    private var maxHr = 0
    private val hrZonesSec = IntArray(5)
    private val hrSeries = mutableListOf<Pair<Int, Int>>()
    private val altSeries = mutableListOf<Pair<Int, Int>>()
    private val polyPoints = mutableListOf<Pair<Double, Double>>()
    private var lastPolyLoc: Location? = null
    private var lastSampleSec = -10
    private var currentSplitIdx = 1
    private var splitStartDistKm = 0f
    private var splitStartSec = 0
    private var splitHrSum = 0L
    private var splitHrCnt = 0
    private var splitStartElevGain = 0f
    private val splitsJson = mutableListOf<JSONObject>()
    private var bestPaceSecKm = Int.MAX_VALUE

    private val monitorTick = object : Runnable {
        override fun run() {
            if (!isWatcherRunning) return
            val now = System.currentTimeMillis()
            if (isAutoRunActive) {
                val elapsedSec = ((now - runStartMs) / 1000L).toInt().coerceAtLeast(1)
                val isMoving = (now - lastMoveMs) <= 15_000L
                if (isMoving) {
                    movingSec += 1
                    if (liveHr in 45..220) {
                        val z = getZoneIndex(liveHr)
                        hrZonesSec[z] += 1
                        hrSum += liveHr; hrCnt += 1
                        splitHrSum += liveHr; splitHrCnt += 1
                        if (liveHr < minHr) minHr = liveHr
                        if (liveHr > maxHr) maxHr = liveHr
                    }
                }
                if (elapsedSec - lastSampleSec >= 10) {
                    lastSampleSec = elapsedSec
                    if (liveHr in 45..220) hrSeries.add(elapsedSec to liveHr)
                    smoothedAltM?.let { altSeries.add(elapsedSec to it.roundToInt()) }
                }

                // Update live handover snapshots
                handoverStartMs = runStartMs
                handoverDistKm = distKm
                handoverMovingSec = movingSec
                handoverElevGainM = elevGainM
                handoverElevLossM = elevLossM

                // Auto-Stopp nach 4 Minuten ohne Lauf-Kadenz (>= 130 SPM)
                if ((now - lastRunCadenceMs) >= 240_000L) {
                    finishAndSaveAutoRun()
                } else {
                    updateRunningNotification(elapsedSec)
                }
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_WATCHER -> {
                stopActiveSensorsAndGps()
                isAutoRunActive = false
                isWatcherRunning = false
                handler.removeCallbacks(monitorTick)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CANCEL_DETECTED -> {
                stopActiveSensorsAndGps()
                isAutoRunActive = false
                sustainedRunStartMs = 0L
                preTriggerSteps = 0
                startStandbyForeground()
                vibrateShort(30)
                return START_STICKY
            }
            ACTION_HANDOVER_TO_APP -> {
                stopActiveSensorsAndGps()
                isAutoRunActive = false
                sustainedRunStartMs = 0L
                preTriggerSteps = 0
                startStandbyForeground()
                return START_STICKY
            }
            else -> {
                isWatcherRunning = true
                startStandbyForeground()
                registerStepDetectorOnly()
                handler.removeCallbacks(monitorTick)
                handler.postDelayed(monitorTick, 1000L)
                return START_STICKY
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val ch = NotificationChannel(CHANNEL_ID, "RE:MK Auto-Lauferkennung", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Stromsparende Schrittfrequenz-Erkennung für automatisches Lauf-Tracking"
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun startStandbyForeground() {
        val notif = buildNotification(
            title = "RE:MK Auto-Lauf aktiv",
            text = "Wartet stromsparend (GPS aus)",
            isRunning = false
        )
        startSafeForeground(NOTIF_ID_STANDBY, notif, includeLocation = false)
    }

    private fun updateRunningNotification(elapsedSec: Int) {
        val m = elapsedSec / 60
        val s = (elapsedSec % 60).toString().padStart(2, '0')
        val dStr = String.format(Locale.GERMANY, "%.2f", distKm)
        val notif = buildNotification(
            title = "🏃 Lauf erkannt • $dStr km",
            text = "$m:$s • ❤️ ${if (liveHr > 0) liveHr else "--"} BPM • Läuft",
            isRunning = true
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(NOTIF_ID_RUNNING, notif)
    }

    private fun buildNotification(title: String, text: String, isRunning: Boolean): Notification {
        val openIntent = Intent(this, WearMainActivity::class.java).apply {
            putExtra("start_page", 1)
            putExtra("skip_home_hub", true)
            if (isRunning) putExtra("auto_run_handover", true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(this, 38320, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_cardio)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)

        if (isRunning) {
            val cancelIntent = Intent(this, AutoRunDetectorService::class.java).apply { action = ACTION_CANCEL_DETECTED }
            val cancelPi = PendingIntent.getService(this, 38321, cancelIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(0, "Öffnen", openPi)
            builder.addAction(0, "✕ Abbrechen", cancelPi)
        }
        return builder.build()
    }

    private fun startSafeForeground(id: Int, notif: Notification, includeLocation: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val hasHealthPerm = (checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED) ||
                    (checkSelfPermission(Manifest.permission.BODY_SENSORS) == PackageManager.PERMISSION_GRANTED)
                val hasLocPerm = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                var fgsType = 0
                if (hasHealthPerm) fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
                if (includeLocation && hasLocPerm) fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                if (fgsType != 0) {
                    startForeground(id, notif, fgsType)
                } else {
                    startForeground(id, notif)
                }
            } else {
                startForeground(id, notif)
            }
        } catch (e: Exception) {
            try { startForeground(id, notif) } catch (_: Exception) {}
        }
    }

    private fun registerStepDetectorOnly() {
        try {
            val stepSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            if (stepSensor != null) {
                sensorManager?.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_NORMAL)
            }
        } catch (e: Exception) {}
    }

    @SuppressLint("MissingPermission")
    private fun activateLiveGpsAndTelemetry(backCalcStartMs: Long, estimatedStartKm: Float) {
        isAutoRunActive = true
        runStartMs = backCalcStartMs
        lastMoveMs = System.currentTimeMillis()
        lastRunCadenceMs = System.currentTimeMillis()
        movingSec = ((System.currentTimeMillis() - backCalcStartMs) / 1000L).toInt().coerceAtLeast(1)
        distKm = estimatedStartKm
        lastLoc = null; lastPolyLoc = null
        smoothedAltM = null; minAltM = Float.MAX_VALUE; maxAltM = -Float.MAX_VALUE
        elevGainM = 0f; elevLossM = 0f
        hrSum = 0L; hrCnt = 0; minHr = 999; maxHr = 0
        for (i in 0..4) hrZonesSec[i] = 0
        hrSeries.clear(); altSeries.clear(); polyPoints.clear(); splitsJson.clear()
        lastSampleSec = -10; currentSplitIdx = 1; splitStartDistKm = 0f; splitStartSec = 0
        splitHrSum = 0L; splitHrCnt = 0; splitStartElevGain = 0f; bestPaceSecKm = Int.MAX_VALUE

        vibrateAlert()
        val notif = buildNotification("🏃 Lauf erkannt • Läuft", "GPS + Puls gestartet", isRunning = true)
        startSafeForeground(NOTIF_ID_RUNNING, notif, includeLocation = true)

        try {
            sensorManager?.getDefaultSensor(Sensor.TYPE_HEART_RATE)?.let {
                sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
            sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
                sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                locationManager?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 2.5f, this)
            }
        } catch (e: Exception) {}
    }

    private fun stopActiveSensorsAndGps() {
        try {
            locationManager?.removeUpdates(this)
            sensorManager?.unregisterListener(this)
            if (isWatcherRunning) registerStepDetectorOnly()
        } catch (e: Exception) {}
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        val now = System.currentTimeMillis()
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> {
                stepTimestampsMs.addLast(now)
                while (stepTimestampsMs.isNotEmpty() && (now - stepTimestampsMs.first()) > 30_000L) {
                    stepTimestampsMs.removeFirst()
                }
                val spm = stepTimestampsMs.size * 2 // 30s Fenster * 2 = Schritte/Min.
                if (isAutoRunActive) {
                    lastMoveMs = now
                    if (spm >= 130) lastRunCadenceMs = now
                } else if (!manualSessionActiveInApp) {
                    val prefs = getSharedPreferences(WearOfflineSyncQueue.PREFS_NAME, Context.MODE_PRIVATE)
                    val lastSaved = prefs.getLong("last_cardio_saved_ts_ms", 0L)
                    if ((now - lastSaved) < 15 * 60_000L) return // 15-Min.-Doppel-Buchungs-Schutz!

                    if (spm >= 145) {
                        if (sustainedRunStartMs == 0L) {
                            sustainedRunStartMs = now
                            preTriggerSteps = stepTimestampsMs.size
                        } else {
                            preTriggerSteps += 1
                            // 95 Sekunden durchgehende Lauf-Kadenz -> Auto-Start!
                            if ((now - sustainedRunStartMs) >= 95_000L) {
                                val backStart = sustainedRunStartMs
                                val estKm = (preTriggerSteps * 0.95f) / 1000f
                                sustainedRunStartMs = 0L
                                preTriggerSteps = 0
                                activateLiveGpsAndTelemetry(backStart, estKm)
                            }
                        }
                    } else if (spm < 128) {
                        sustainedRunStartMs = 0L
                        preTriggerSteps = 0
                    }
                }
            }
            Sensor.TYPE_HEART_RATE -> {
                if (event.values.isNotEmpty()) {
                    val bpm = event.values[0].toInt()
                    if (bpm in 42..220) liveHr = bpm
                }
            }
            Sensor.TYPE_PRESSURE -> {
                if (isAutoRunActive && event.values.isNotEmpty()) {
                    val alt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, event.values[0])
                    val prev = smoothedAltM
                    if (prev == null) {
                        smoothedAltM = alt
                        minAltM = alt; maxAltM = alt
                    } else {
                        val next = prev * 0.85f + alt * 0.15f
                        val diff = next - prev
                        if (abs(diff) >= 0.35f) {
                            if (diff > 0f) elevGainM += diff else elevLossM += abs(diff)
                            smoothedAltM = next
                            if (next < minAltM) minAltM = next
                            if (next > maxAltM) maxAltM = next
                        }
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onLocationChanged(loc: Location) {
        if (!isAutoRunActive) return
        val prev = lastLoc
        if (prev != null) {
            val d = prev.distanceTo(loc)
            if (d in 2.0f..140f) {
                distKm += (d / 1000f)
                lastMoveMs = System.currentTimeMillis()
                // 1 km Auto-Lap Split
                if (distKm >= currentSplitIdx.toFloat()) {
                    val lapSec = (movingSec - splitStartSec).coerceAtLeast(30)
                    val lapDist = (distKm - splitStartDistKm).coerceAtLeast(0.1f)
                    val lapPace = (lapSec / lapDist).roundToInt()
                    if (lapPace in 150..1200 && lapPace < bestPaceSecKm) bestPaceSecKm = lapPace
                    val lapAvgHr = if (splitHrCnt > 0) (splitHrSum / splitHrCnt).toInt() else liveHr
                    val lapElev = (elevGainM - splitStartElevGain).roundToInt().coerceAtLeast(0)
                    splitsJson.add(JSONObject().apply {
                        put("km", currentSplitIdx)
                        put("sec", lapSec)
                        put("paceSecKm", lapPace)
                        put("avgHr", lapAvgHr)
                        put("elevGainM", lapElev)
                    })
                    currentSplitIdx += 1
                    splitStartSec = movingSec; splitStartDistKm = distKm
                    splitHrSum = 0L; splitHrCnt = 0; splitStartElevGain = elevGainM
                    vibrateShort(40)
                }
            }
        }
        lastLoc = loc
        val prevPoly = lastPolyLoc
        if (prevPoly == null || prevPoly.distanceTo(loc) >= 18f) {
            polyPoints.add(loc.latitude to loc.longitude)
            lastPolyLoc = loc
        }
    }

    private fun finishAndSaveAutoRun() {
        val endMs = System.currentTimeMillis()
        val durSec = ((endMs - runStartMs) / 1000L).toInt().coerceAtLeast(60)
        val movSec = movingSec.coerceIn(60, durSec)
        val finalDist = distKm.coerceAtLeast(0.2f)
        val avgPace = (movSec / finalDist).roundToInt().coerceIn(180, 1200)
        val bestPace = if (bestPaceSecKm < Int.MAX_VALUE) bestPaceSecKm else avgPace
        val avgHr = if (hrCnt > 0) (hrSum / hrCnt).toInt() else liveHr.coerceIn(115, 175)
        val finalMaxHr = if (maxHr > 0) maxHr else (avgHr + 14)
        val finalMinHr = if (minHr < 999) minHr else (avgHr - 18).coerceAtLeast(60)
        val gainM = elevGainM.roundToInt().coerceAtLeast(0)
        val lossM = elevLossM.roundToInt().coerceAtLeast(0)
        val floors = (gainM / 3.0).roundToInt().coerceAtLeast(0)
        val kcal = (finalDist * 68f + gainM * 0.08f).roundToInt().coerceAtLeast(45)
        val trimp = ((movSec / 60.0) * (avgHr / 145.0) * 1.45).roundToInt().coerceAtLeast(10)

        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val details = JSONObject().apply {
            put("id", "wc_$endMs")
            put("sport", "laufen")
            put("sportLabel", "🏃 Laufen")
            put("startedAt", isoFmt.format(Date(runStartMs)))
            put("endedAt", isoFmt.format(Date(endMs)))
            put("durationSec", durSec)
            put("movingSec", movSec)
            put("distanceKm", (finalDist * 100f).roundToInt() / 100.0)
            put("avgPaceSecKm", avgPace)
            put("bestPaceSecKm", bestPace)
            put("avgHr", avgHr)
            put("maxHr", finalMaxHr)
            put("minHr", finalMinHr)
            put("hrZonesSec", JSONArray(hrZonesSec.toList()))
            put("hrRecovery1Min", 0)
            put("elevGainM", gainM)
            put("elevLossM", lossM)
            put("floors", floors)
            put("minAltM", if (minAltM < Float.MAX_VALUE) minAltM.roundToInt() else 0)
            put("maxAltM", if (maxAltM > -Float.MAX_VALUE) maxAltM.roundToInt() else 0)
            put("kcal", kcal)
            put("rpe", 7)
            put("trimpLoad", trimp)
            put("vo2", 45.0)
            put("driftPct", 0.0)
            put("autoStarted", true)

            val hrArr = JSONArray()
            for ((t, b) in WearOfflineSyncQueue.downsampleList(hrSeries, 80)) hrArr.put(JSONArray().put(t).put(b))
            put("hrSeries", hrArr)

            val altArr = JSONArray()
            for ((t, a) in WearOfflineSyncQueue.downsampleList(altSeries, 80)) altArr.put(JSONArray().put(t).put(a))
            put("altSeries", altArr)

            val spArr = JSONArray()
            for (sp in splitsJson) spArr.put(sp)
            put("splits", spArr)

            val polyArr = JSONArray()
            for ((la, lo) in WearOfflineSyncQueue.downsampleList(polyPoints, 120)) {
                polyArr.put(JSONArray().put((la * 100000.0).roundToInt() / 100000.0).put((lo * 100000.0).roundToInt() / 100000.0))
            }
            put("poly", polyArr)
        }

        val prefs = getSharedPreferences(WearOfflineSyncQueue.PREFS_NAME, Context.MODE_PRIVATE)
        val totalFloors = prefs.getInt("floors_today", 0) + floors
        prefs.edit()
            .putInt("floors_today", totalFloors)
            .putString("last_cardio_dist", "${String.format(Locale.GERMANY, "%.2f", finalDist)} km")
            .putString("last_cardio_dur", "${(durSec / 60).toString().padStart(2, '0')}:${(durSec % 60).toString().padStart(2, '0')}")
            .apply()

        WearOfflineSyncQueue.enqueueCardioSavedEvent(this, details)
        RemkTileHelper.requestAllTilesRefresh(this)
        RemkComplicationService.requestUpdateAll(this)

        stopActiveSensorsAndGps()
        isAutoRunActive = false
        startStandbyForeground()
        vibrateAlert()
    }

    private fun getZoneIndex(bpm: Int): Int {
        val prefs = getSharedPreferences(WearOfflineSyncQueue.PREFS_NAME, Context.MODE_PRIVATE)
        val age = prefs.getInt("athlete_age", 36).coerceIn(16, 85)
        val hfMax = (208.0 - 0.7 * age).roundToInt().coerceIn(155, 205)
        val pct = (bpm.toFloat() / hfMax.toFloat()) * 100f
        return when {
            pct < 60f -> 0
            pct < 70f -> 1
            pct < 80f -> 2
            pct < 90f -> 3
            else -> 4
        }
    }

    private fun vibrateShort(ms: Long) {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (vib != null && vib.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vib.vibrate(VibrationEffect.createOneShot(ms, 180))
                else { @Suppress("DEPRECATION") vib.vibrate(ms) }
            }
        } catch (e: Exception) {}
    }

    private fun vibrateAlert() {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (vib != null && vib.hasVibrator()) {
                val p = longArrayOf(0, 120, 80, 180)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vib.vibrate(VibrationEffect.createWaveform(p, -1))
                else { @Suppress("DEPRECATION") vib.vibrate(p, -1) }
            }
        } catch (e: Exception) {}
    }

    override fun onDestroy() {
        handler.removeCallbacks(monitorTick)
        stopActiveSensorsAndGps()
        isWatcherRunning = false
        isAutoRunActive = false
        super.onDestroy()
    }
}
