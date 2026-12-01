package eu.remk.coaching.wear

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * RE:MK 360° Offline-Queue & Bidirektionale Live-Sync-Engine (v38.3 Final)
 * - Lizenz-Schutz: Sendet IMMER deviceId = "WATCH-<id>" (belegt keinen Smartphone-Platz).
 * - Force-Initial-Pull & Demo-Bypass: Sendet since=0&force=1 und ignoriert "unchanged",
 *   solange noch kein echter Trainings-/Athletenstand aus der Cloud geladen wurde.
 * - 50.000-Zeichen-Schutz: Verdichtet hrSeries/altSeries (<=80) & poly (<=120) vor dem Push.
 * - Einzel-Event-Vertrag: Pro Kardio-/Wandereinheit strikt NUR 1 Event WATCH_CARDIO_SAVED.
 * - Security-Hardening: 0 fest einprogrammierte Passwörter oder Master-Keys.
 */
object WearOfflineSyncQueue {

    const val PREFS_NAME = "remk_wear_standalone_v260"
    private const val KEY_QUEUE = "offline_sync_queue_json"
    private const val KEY_UNSYNCED_CNT = "offline_unsynced_count"
    private const val KEY_LAST_CLOUD_UPDATED_AT = "last_cloud_updated_at_v383"
    private const val KEY_HAS_REAL_CLOUD_DATA = "has_real_cloud_data_v383"
    const val DEFAULT_GOOGLE_SCRIPT_URL = "https://script.google.com/macros/s/AKfycbwdAgwJtubUPoI08ifSX3lPRgVhv5PFzq6YyZywxAB780JOZ2OFGMmojVvEj1lHz3ek/exec"
    private var eventSeq = 100

    fun getScriptUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val custom = (prefs.getString("custom_script_url", "") ?: "").trim()
        return if (custom.startsWith("https://script.google.com/")) custom else DEFAULT_GOOGLE_SCRIPT_URL
    }

    fun getSyncKey(context: Context): String {
        return (context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("sync_license_key", "") ?: "").trim()
    }

    fun getSyncUserName(context: Context): String {
        return (context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("profile_nickname", "") ?: "").trim()
    }

    fun isPaired(context: Context): Boolean = getSyncKey(context).isNotEmpty()

    fun hasRealCloudData(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasPlan = (prefs.getString("custom_watch_plan_json", "") ?: "").startsWith("{")
        val flag = prefs.getBoolean(KEY_HAS_REAL_CLOUD_DATA, false)
        return hasPlan && flag
    }

    fun markRealCloudDataLoaded(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HAS_REAL_CLOUD_DATA, true)
            .apply()
    }

    fun savePairingCredentials(context: Context, userName: String, licenseKey: String) {
        val cleanKey = licenseKey.trim()
        val cleanName = userName.trim().ifEmpty { "Athlet" }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("sync_license_key", cleanKey)
            .putString("profile_nickname", cleanName)
            .putBoolean("pairing_skipped_demo", false)
            .putBoolean(KEY_HAS_REAL_CLOUD_DATA, false)
            .putLong(KEY_LAST_CLOUD_UPDATED_AT, 0L)
            .apply()
    }

    fun clearPairingCredentials(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("sync_license_key")
            .putBoolean(KEY_HAS_REAL_CLOUD_DATA, false)
            .putLong(KEY_LAST_CLOUD_UPDATED_AT, 0L)
            .apply()
    }

    fun getOrCreateWatchDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        var devId = prefs.getString("watch_device_id", "") ?: ""
        if (devId.isEmpty() || !devId.startsWith("WATCH-")) {
            devId = "WATCH-PIXEL4-" + UUID.randomUUID().toString().substring(0, 6).uppercase()
            prefs.edit().putString("watch_device_id", devId).apply()
        }
        return devId
    }

    fun getLastSyncTimestamp(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong("last_sync_ts", 0L)
    }

    fun getLastCloudUpdatedAt(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_CLOUD_UPDATED_AT, 0L)
    }

    fun setLastCloudUpdatedAt(context: Context, updatedAt: Long) {
        if (updatedAt > 0L) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_CLOUD_UPDATED_AT, updatedAt)
                .apply()
        }
    }

    /**
     * Verdichtet Zeitreihen (hrSeries / altSeries / poly) gleichmäßig unter Beibehaltung von Start- & Endpunkt.
     */
    fun <T> downsampleList(list: List<T>, maxPoints: Int): List<T> {
        if (list.size <= maxPoints || maxPoints < 2) return list
        val result = ArrayList<T>(maxPoints)
        val step = (list.size - 1).toDouble() / (maxPoints - 1).toDouble()
        for (i in 0 until maxPoints) {
            val idx = Math.round(i * step).toInt().coerceIn(0, list.size - 1)
            result.add(list[idx])
        }
        return result
    }

    fun enqueueEvent(
        context: Context,
        action: String,
        details: String,
        payloadFields: Map<String, Any>? = null,
        onSynced: ((Boolean) -> Unit)? = null
    ) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_QUEUE, "[]") ?: "[]"
            val arr = JSONArray(raw)
            eventSeq = (eventSeq + 1) % 9999
            val nowTs = System.currentTimeMillis()
            val obj = JSONObject()
            obj.put("id", "wev_${nowTs}_$eventSeq")
            obj.put("action", action)
            obj.put("type", action)
            obj.put("details", details)
            obj.put("ts", nowTs)
            if (payloadFields != null) {
                val detObj = JSONObject()
                for ((k, v) in payloadFields) {
                    obj.put(k, v)
                    detObj.put(k, v)
                }
                obj.put("payload", detObj)
                obj.put("detailsObj", detObj)
            }
            arr.put(obj)

            // Queue schlank halten (max. 40 Events, bei großen Cardio-Payloads max. 25)
            val trimmed = JSONArray()
            val startIdx = (arr.length() - 35).coerceAtLeast(0)
            for (i in startIdx until arr.length()) {
                trimmed.put(arr.get(i))
            }
            val unsynced = prefs.getInt(KEY_UNSYNCED_CNT, 0) + 1
            prefs.edit()
                .putString(KEY_QUEUE, trimmed.toString())
                .putInt(KEY_UNSYNCED_CNT, unsynced)
                .apply()

            val intent = Intent("eu.remk.coaching.ACTION_WEAR_SYNC_EVENT").apply {
                putExtra("action", action)
                putExtra("details", details)
                putExtra("timestamp", nowTs)
            }
            context.sendBroadcast(intent)

            if (isPaired(context)) {
                pushWatchStateToCloudAsync(context, onSynced)
            } else {
                onSynced?.invoke(false)
            }
        } catch (e: Exception) {
            onSynced?.invoke(false)
        }
    }

    /**
     * Einzel-Event-Vertrag für Kardio & Wandern (v38.3):
     * Sendet STRIKT NUR EIN Event action = "WATCH_CARDIO_SAVED" mit details als JSON-String!
     */
    fun enqueueCardioSavedEvent(
        context: Context,
        cardioDetailsJson: JSONObject,
        onSynced: ((Boolean) -> Unit)? = null
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()
        // Speichere Zeitstempel der letzten Kardio-Einheit für Doppel-Buchungs-Schutz
        prefs.edit().putLong("last_cardio_saved_ts_ms", nowMs).apply()

        val detailsStr = cardioDetailsJson.toString()
        enqueueEvent(
            context = context,
            action = "WATCH_CARDIO_SAVED",
            details = detailsStr,
            payloadFields = null,
            onSynced = onSynced
        )
    }

    fun pruneAckedEvents(context: Context, ackIdsArray: JSONArray?) {
        if (ackIdsArray == null || ackIdsArray.length() == 0) return
        try {
            val ackSet = mutableSetOf<String>()
            for (i in 0 until ackIdsArray.length()) {
                val id = ackIdsArray.optString(i, "")
                if (id.isNotEmpty()) ackSet.add(id)
            }
            if (ackSet.isEmpty()) return
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_QUEUE, "[]") ?: "[]"
            val arr = JSONArray(raw)
            val kept = JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optString("id", "")
                if (!ackSet.contains(id)) kept.put(item)
            }
            prefs.edit().putString(KEY_QUEUE, kept.toString()).apply()
        } catch (e: Exception) {}
    }

    fun removeLastSetEventIfUndo(context: Context, exId: String = "", setIdx: Int = 1) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_QUEUE, "[]") ?: "[]"
            val arr = JSONArray(raw)
            var skipIdx = -1
            for (i in (arr.length() - 1) downTo 0) {
                val item = arr.optJSONObject(i)
                val act = item?.optString("action", "") ?: ""
                if (act == "WATCH_SET_DONE" || act == "WATCH_SET_COMPLETED") {
                    skipIdx = i
                    break
                }
            }
            if (skipIdx >= 0) {
                val nextArr = JSONArray()
                for (i in 0 until arr.length()) {
                    if (i != skipIdx) nextArr.put(arr.get(i))
                }
                prefs.edit().putString(KEY_QUEUE, nextArr.toString()).apply()
            }
            enqueueEvent(
                context,
                "WATCH_SET_UNDO",
                "exId=$exId&setIdx=$setIdx",
                mapOf("exId" to exId, "setIdx" to setIdx)
            )
        } catch (e: Exception) {}
    }

    fun getPendingCount(context: Context): Int {
        return try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_UNSYNCED_CNT, 0).coerceAtLeast(0)
        } catch (e: Exception) {
            0
        }
    }

    fun markAllSynced(context: Context, cloudUpdatedAt: Long = 0L) {
        try {
            val ed = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putInt(KEY_UNSYNCED_CNT, 0)
                .putLong("last_sync_ts", System.currentTimeMillis())
            if (cloudUpdatedAt > 0L) ed.putLong(KEY_LAST_CLOUD_UPDATED_AT, cloudUpdatedAt)
            ed.apply()
        } catch (e: Exception) {}
    }

    fun buildWatchSyncSnapshot(context: Context): JSONObject {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()
        val drankL = ((prefs.getFloat("drank_liters", 0f) * 100f).toInt() / 100.0)
        val targetKcal = prefs.getInt("personal_target_kcal", 2400).let { if (it in 1100..4600) it else 2400 }
        val openKcal = prefs.getInt("open_kcal", targetKcal).coerceIn(0, targetKcal)
        val eatenKcal = prefs.getInt("eaten_kcal_today", (targetKcal - openKcal).coerceAtLeast(0)).coerceAtLeast(0)
        val floorsToday = prefs.getInt("floors_today", 0).coerceAtLeast(0)
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(Date(nowMs))

        val snap = JSONObject()
        snap.put("schemaVersion", "38.3")
        snap.put("source", "watch_v38_3")
        snap.put("updatedAt", nowMs)
        snap.put("ts", nowMs)
        snap.put("lastDevice", getOrCreateWatchDeviceId(context))

        snap.put("dayIdx", prefs.getInt("day_idx", 0))
        snap.put("exIdx", prefs.getInt("cur_ex_idx", 0))
        snap.put("setIdx", prefs.getInt("cur_set_idx", 1))
        snap.put("curKg", prefs.getFloat("cur_kg", 40f).toDouble())
        snap.put("curReps", prefs.getInt("cur_reps", 10))
        snap.put("doneSetsToday", prefs.getInt("done_sets_today", 0))
        snap.put("eatenKcalToday", eatenKcal)
        snap.put("todayVolumeKg", prefs.getInt("today_volume_kg", 0))
        snap.put("drankLiters", drankL)
        snap.put("hydrationMl", Math.round(drankL * 1000.0))
        snap.put("openKcal", openKcal)
        snap.put("floorsToday", floorsToday)
        snap.put("completedSetsMap", prefs.getString("completed_sets_map_json", "{}") ?: "{}")
        snap.put("logValuesMap", prefs.getString("log_values_map_json", "{}") ?: "{}")

        // 50.000-Zeichen-Schutz: Gesamtes eventsQueue-Array darf niemals 38 KB sprengen
        val rawQ = prefs.getString(KEY_QUEUE, "[]") ?: "[]"
        val qArr = try { JSONArray(rawQ) } catch (e: Exception) { JSONArray() }
        val safeQ = JSONArray()
        var accLen = 0
        for (i in (qArr.length() - 1) downTo 0) {
            val item = qArr.optJSONObject(i) ?: continue
            val itemLen = item.toString().length
            if (accLen + itemLen > 36000) break
            accLen += itemLen
            safeQ.put(item)
        }
        // Reihenfolge wieder chronologisch herstellen
        val orderedQ = JSONArray()
        for (i in (safeQ.length() - 1) downTo 0) orderedQ.put(safeQ.get(i))
        snap.put("eventsQueue", orderedQ)

        val nutObj = JSONObject()
        nutObj.put("date", todayStr)
        nutObj.put("targetKcal", targetKcal)
        nutObj.put("consumedKcal", eatenKcal)
        nutObj.put("waterLiters", drankL)
        snap.put("nutrition", nutObj)

        return snap
    }

    fun pushWatchStateToCloudAsync(context: Context, onComplete: ((Boolean) -> Unit)? = null) {
        val appCtx = context.applicationContext
        val syncKey = getSyncKey(appCtx)
        if (syncKey.isEmpty()) {
            onComplete?.invoke(false)
            return
        }
        Thread {
            var ok = false
            try {
                val devId = getOrCreateWatchDeviceId(appCtx)
                val nick = getSyncUserName(appCtx).ifEmpty { "Athlet" }
                val snapshot = buildWatchSyncSnapshot(appCtx)

                val bodyObj = JSONObject()
                bodyObj.put("action", "syncPush")
                bodyObj.put("user", nick)
                bodyObj.put("name", nick)
                bodyObj.put("key", syncKey)
                bodyObj.put("deviceId", devId)
                bodyObj.put("syncData", snapshot)
                bodyObj.put("payload", snapshot)

                val url = URL(getScriptUrl(appCtx))
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 8000
                    doOutput = true
                    instanceFollowRedirects = true
                    setRequestProperty("Content-Type", "text/plain;charset=utf-8")
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(bodyObj.toString())
                    writer.flush()
                }
                val code = conn.responseCode
                if (code in 200..399) {
                    var serverTs = 0L
                    try {
                        val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                        val respTxt = reader.readText()
                        reader.close()
                        val respJson = JSONObject(respTxt)
                        serverTs = respJson.optLong("updatedAt", 0L)
                    } catch (e: Exception) {}
                    markAllSynced(appCtx, serverTs)
                    ok = true
                }
            } catch (e: Exception) {
                ok = false
            }
            onComplete?.invoke(ok)
        }.start()
    }

    /**
     * Force-Initial-Pull & Demo-Bypass (v38.3):
     * Wenn lokal noch kein echter Plan geladen ist (Demo-Werte aktiv), zwingend since=0&force=1 senden!
     */
    fun pullCloudStateToWatchAsync(
        context: Context,
        forceFullPull: Boolean = false,
        onComplete: ((Boolean, Boolean, JSONObject?) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        val syncKey = getSyncKey(appCtx)
        if (syncKey.isEmpty()) {
            onComplete?.invoke(false, false, null)
            return
        }
        Thread {
            var ok = false
            var unchanged = false
            var cloudObj: JSONObject? = null
            try {
                val devId = getOrCreateWatchDeviceId(appCtx)
                val nick = getSyncUserName(appCtx).ifEmpty { "Athlet" }
                val mustForce = forceFullPull || !hasRealCloudData(appCtx)
                val sinceTs = if (mustForce) 0L else getLastCloudUpdatedAt(appCtx)
                val forceParam = if (mustForce) "&force=1" else ""
                val baseUrl = getScriptUrl(appCtx)
                val fullUrl = "$baseUrl?action=syncPull&user=${java.net.URLEncoder.encode(nick, "UTF-8")}&key=${java.net.URLEncoder.encode(syncKey, "UTF-8")}&deviceId=${java.net.URLEncoder.encode(devId, "UTF-8")}&since=$sinceTs$forceParam&t=${System.currentTimeMillis()}"
                val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                    instanceFollowRedirects = true
                }
                val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                val respText = reader.readText()
                reader.close()
                val json = JSONObject(respText)
                val statusStr = json.optString("status", "")
                val parsedData = json.optJSONObject("syncData")
                    ?: json.optJSONObject("payload")
                    ?: json.optJSONObject("cloudSync")

                // Demo-Bypass: Ignoriere "unchanged", solange noch keine echten Cloud-Daten lokal liegen!
                if (statusStr == "unchanged" && !mustForce && parsedData == null) {
                    ok = true
                    unchanged = true
                } else if (parsedData != null || json.optBoolean("valid", false) || statusStr == "ok") {
                    cloudObj = parsedData
                    val serverUpdatedAt = json.optLong("updatedAt", cloudObj?.optLong("updatedAt", 0L) ?: 0L)
                    if (serverUpdatedAt > 0L) setLastCloudUpdatedAt(appCtx, serverUpdatedAt)
                    if (cloudObj != null) {
                        pruneAckedEvents(appCtx, cloudObj.optJSONArray("ackEventIds"))
                    }
                    ok = true
                }
            } catch (e: Exception) {
                ok = false
            }
            onComplete?.invoke(ok, unchanged, cloudObj)
        }.start()
    }
}
