package eu.remk.coaching.wear

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.wear.tiles.ActionBuilders
import androidx.wear.tiles.ColorBuilders.argb
import androidx.wear.tiles.DimensionBuilders.degrees
import androidx.wear.tiles.DimensionBuilders.dp
import androidx.wear.tiles.DimensionBuilders.expand
import androidx.wear.tiles.DimensionBuilders.sp
import androidx.wear.tiles.LayoutElementBuilders
import androidx.wear.tiles.ModifiersBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.ResourceBuilders
import androidx.wear.tiles.StateBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import androidx.wear.tiles.TimelineBuilders
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.min

/**
 * RE:MK 360° — 2 Kontext-Adaptive Responsive Super-Kacheln (v38.7 Play-Store-Safe 40mm–47mm Ultra)
 * - Automatische Display-Skalierung (192dp Samsung 40mm / Pixel 41mm bis 240dp Galaxy Watch Ultra)
 *   plus Schutz gegen übergroße Samsung-Systemschriften (fontScale > 1.12x sanft gedämpft).
 * - Kachel 1: "RE:MK 1. Aktiv" (3-in-1 Auto-Morph: Training · Auto-Pause · Ruhetag)
 * - Kachel 2: "RE:MK 2. Tag" (Ultra-Clean: kcal offen + 1 Makro-Pille + 💧 +250 ml)
 */
class TileLogSetActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(WearOfflineSyncQueue.PREFS_NAME, Context.MODE_PRIVATE)
        RemkTileHelper.vibrateClick(this)
        RemkTileHelper.handleDirectAction(this, "tile_log_set", prefs)
        RemkTileHelper.requestAllTilesRefresh(this)
        RemkComplicationService.requestUpdateAll(this)
        Toast.makeText(applicationContext, "✓ Satz abgehakt!", Toast.LENGTH_SHORT).show()
        finish()
        overridePendingTransition(0, 0)
    }
}

abstract class BaseOpenAppPageActivity(
    private val targetPage: Int,
    private val presetSportId: String? = null
) : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = Intent(this, WearMainActivity::class.java).apply {
            putExtra("start_page", targetPage)
            putExtra("skip_home_hub", true)
            if (presetSportId != null) putExtra("preset_sport_id", presetSportId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(i)
        finish()
        overridePendingTransition(0, 0)
    }
}

class TileOpenWorkoutActivity : BaseOpenAppPageActivity(0)
class TileOpenCardioHikingActivity : BaseOpenAppPageActivity(1, "wandern")
class TileOpenCardioRunActivity : BaseOpenAppPageActivity(1, "laufen")
class TileOpenNutritionActivity : BaseOpenAppPageActivity(2)

@Suppress("DEPRECATION")
object RemkTileHelper {

    const val TILE_RES_VERSION = "v38_7_responsive"

    fun computeTileScale(context: Context): Float {
        return try {
            val dm = context.resources.displayMetrics
            val minDp = (min(dm.widthPixels, dm.heightPixels).toFloat() / dm.density.coerceAtLeast(1f)).coerceIn(170f, 300f)
            (minDp / 225f).coerceIn(0.82f, 1.12f)
        } catch (e: Exception) {
            1.0f
        }
    }

    fun computeTileSpScale(context: Context): Float {
        val sc = computeTileScale(context)
        val rawFs = try { context.resources.configuration.fontScale.coerceAtLeast(0.85f) } catch (e: Exception) { 1.0f }
        val clampedFs = rawFs.coerceIn(0.85f, 1.12f)
        return sc * (clampedFs / rawFs)
    }

    fun vibrateClick(context: Context) {
        try {
            val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (vib != null && vib.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createOneShot(35L, 180))
                } else {
                    @Suppress("DEPRECATION")
                    vib.vibrate(35L)
                }
            }
        } catch (e: Exception) {}
    }

    fun getSanitizedOpenKcal(prefs: android.content.SharedPreferences): Int {
        val target = prefs.getInt("personal_target_kcal", 2400).let { if (it in 1100..4600) it else 2400 }
        val ek = prefs.getInt("eaten_kcal_today", -1)
        if (ek >= 0) return (target - ek).coerceIn(0, target)
        val raw = prefs.getInt("open_kcal", 1250)
        return if (raw > 4800) target else raw.coerceAtLeast(0)
    }

    fun formatGermanInt(value: Int): String {
        return try {
            NumberFormat.getIntegerInstance(Locale.GERMANY).format(value)
        } catch (e: Exception) {
            value.toString()
        }
    }

    fun extractClickedId(requestParams: RequestBuilders.TileRequest): String {
        val c1 = requestParams.currentState?.lastClickableId ?: ""
        if (c1.isNotEmpty()) return c1
        return requestParams.state?.lastClickableId ?: ""
    }

    fun requestAllTilesRefresh(context: Context) {
        try {
            val updater = TileService.getUpdater(context)
            updater.requestUpdate(RemkTileService::class.java)
            updater.requestUpdate(RemkNutritionTileService::class.java)
        } catch (e: Exception) {}
    }

    fun handleDirectAction(context: Context, actionId: String, prefs: android.content.SharedPreferences) {
        if (actionId.isEmpty()) return
        vibrateClick(context)
        val ed = prefs.edit()
        when (actionId) {
            "tile_kg_minus" -> {
                val cur = prefs.getFloat("cur_kg", 40f)
                val step = prefs.getFloat("weight_step", 2.5f)
                val nextKg = (cur - step).coerceAtLeast(0f)
                ed.putFloat("cur_kg", nextKg).commit()
                WearOfflineSyncQueue.enqueueEvent(context, "WATCH_KG_CHANGED", "kg=$nextKg")
            }
            "tile_kg_plus" -> {
                val cur = prefs.getFloat("cur_kg", 40f)
                val step = prefs.getFloat("weight_step", 2.5f)
                val nextKg = cur + step
                ed.putFloat("cur_kg", nextKg).commit()
                WearOfflineSyncQueue.enqueueEvent(context, "WATCH_KG_CHANGED", "kg=$nextKg")
            }
            "tile_log_set" -> {
                val dIdx = prefs.getInt("day_idx", 0)
                val exIdx = prefs.getInt("cur_ex_idx", 0)
                val exId = prefs.getString("cur_ex_id", "ex_0_0") ?: "ex_0_0"
                val exName = prefs.getString("cur_ex_name", "Schrägbankdrücken") ?: "Schrägbankdrücken"
                val sIdx = prefs.getInt("cur_set_idx", 1)
                val totS = prefs.getInt("cur_total_sets", 3).coerceAtLeast(1)
                val curKg = prefs.getFloat("cur_kg", 40f)
                val curReps = prefs.getInt("cur_reps", 10)
                val doneToday = prefs.getInt("done_sets_today", 0) + 1
                val movedVol = prefs.getInt("today_volume_kg", 0) + (curKg * curReps).toInt()
                ed.putInt("done_sets_today", doneToday)
                ed.putInt("today_volume_kg", movedVol)
                try {
                    val mapObj = org.json.JSONObject(prefs.getString("completed_sets_map_json", "{}") ?: "{}")
                    mapObj.put("${dIdx}_${exId}", sIdx.coerceAtMost(totS))
                    mapObj.put(exId, sIdx.coerceAtMost(totS))
                    ed.putString("completed_sets_map_json", mapObj.toString())
                } catch (e: Exception) {}
                val nextSet = if (sIdx < totS) sIdx + 1 else 1
                ed.putInt("cur_set_idx", nextSet)
                if (sIdx >= totS) {
                    ed.putInt("cur_ex_idx", (exIdx + 1) % 4)
                }
                val restSec = prefs.getInt("rest_target_sec", 90).coerceIn(30, 180)
                ed.putLong("last_rest_start_ms", System.currentTimeMillis())
                ed.putInt("rest_target_sec", restSec)
                ed.commit()

                val kgStr = if (curKg <= 0f) "BW" else if (curKg % 1f == 0f) "${curKg.toInt()}kg" else "${curKg.toString().replace(".", ",")}kg"
                RestTimerScheduler.scheduleRestEndAlarm(context, restSec, exName, nextSet, totS, kgStr, curReps)
                WearOfflineSyncQueue.enqueueEvent(
                    context,
                    "WATCH_SET_DONE",
                    "exId=$exId&setIdx=$sIdx&kg=$curKg&reps=$curReps&rir=2",
                    mapOf("exId" to exId, "setIdx" to sIdx, "kg" to curKg.toDouble(), "reps" to curReps, "rir" to 2)
                )
            }
            "tile_rest_plus30" -> {
                val now = System.currentTimeMillis()
                val localEnd = prefs.getLong("last_rest_start_ms", 0L).let { if (it > 0L) it + prefs.getInt("rest_target_sec", 90) * 1000L else 0L }
                val phoneEnd = prefs.getLong("phone_rest_end_ms", 0L)
                val effRem = ((maxOf(localEnd, phoneEnd) - now) / 1000L).toInt().coerceAtLeast(0) + 30
                ed.putLong("last_rest_start_ms", now)
                ed.putInt("rest_target_sec", effRem)
                ed.putLong("phone_rest_end_ms", now + effRem * 1000L)
                ed.commit()
                RestTimerScheduler.scheduleRestEndAlarm(
                    context, effRem,
                    prefs.getString("cur_ex_name", "Satzpause") ?: "Satzpause",
                    prefs.getInt("cur_set_idx", 1),
                    prefs.getInt("cur_total_sets", 3),
                    "${prefs.getFloat("cur_kg", 40f).toInt()}kg",
                    prefs.getInt("cur_reps", 10)
                )
            }
            "tile_rest_skip" -> {
                ed.putLong("last_rest_start_ms", 0L)
                ed.putLong("phone_rest_end_ms", 0L)
                ed.commit()
                RestTimerScheduler.cancelRestEndAlarm(context)
            }
            "tile_override_rest_day" -> {
                ed.putBoolean("manual_rest_override", true).commit()
            }
            "tile_water_250" -> {
                val curL = ((prefs.getFloat("drank_liters", 0.0f) + 0.25f) * 100f).toInt() / 100f
                ed.putFloat("drank_liters", curL).commit()
                WearOfflineSyncQueue.enqueueEvent(
                    context,
                    "WATCH_WATER_ADDED",
                    "addedMl=250&drankLiters=$curL",
                    mapOf("addedMl" to 250, "drankLiters" to curL.toDouble())
                )
            }
        }
        RemkComplicationService.requestUpdateAll(context)
    }

    fun buildInTileActionPill(
        label: String,
        clickId: String,
        bgColor: Int,
        txtColor: Int,
        borderColor: Int? = null,
        fontSp: Float = 13f,
        padH: Float = 14f,
        padV: Float = 8f,
        cornerRadiusDp: Float = 22f,
        sc: Float = 1.0f,
        spSc: Float = 1.0f
    ): LayoutElementBuilders.LayoutElement {
        val loadClickable = ModifiersBuilders.Clickable.Builder()
            .setId(clickId)
            .setOnClick(
                ActionBuilders.LoadAction.Builder()
                    .setRequestState(StateBuilders.State.Builder().build())
                    .build()
            )
            .build()

        val mod = ModifiersBuilders.Modifiers.Builder()
            .setPadding(
                ModifiersBuilders.Padding.Builder()
                    .setStart(dp(padH * sc)).setEnd(dp(padH * sc)).setTop(dp(padV * sc)).setBottom(dp(padV * sc))
                    .build()
            )
            .setClickable(loadClickable)
            .setBackground(
                ModifiersBuilders.Background.Builder()
                    .setColor(argb(bgColor))
                    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(cornerRadiusDp * sc)).build())
                    .build()
            )
        if (borderColor != null) {
            mod.setBorder(ModifiersBuilders.Border.Builder().setWidth(dp(1.5f * sc)).setColor(argb(borderColor)).build())
        }

        return LayoutElementBuilders.Box.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(mod.build())
            .addContent(
                LayoutElementBuilders.Text.Builder()
                    .setText(label)
                    .setMaxLines(1)
                    .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
                    .setFontStyle(
                        LayoutElementBuilders.FontStyle.Builder()
                            .setSize(sp((fontSp * spSc).coerceAtLeast(8.5f)))
                            .setColor(argb(txtColor))
                            .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                            .build()
                    )
                    .build()
            )
            .build()
    }

    fun buildLaunchActivityPill(
        pkg: String,
        targetClassName: String,
        label: String,
        clickId: String,
        bgColor: Int,
        txtColor: Int,
        borderColor: Int? = null,
        fontSp: Float = 13f,
        padH: Float = 16f,
        padV: Float = 8f,
        cornerRadiusDp: Float = 22f,
        sc: Float = 1.0f,
        spSc: Float = 1.0f
    ): LayoutElementBuilders.LayoutElement {
        val launchClickable = ModifiersBuilders.Clickable.Builder()
            .setId(clickId)
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(pkg)
                            .setClassName(targetClassName)
                            .build()
                    )
                    .build()
            )
            .build()

        val mod = ModifiersBuilders.Modifiers.Builder()
            .setPadding(
                ModifiersBuilders.Padding.Builder()
                    .setStart(dp(padH * sc)).setEnd(dp(padH * sc)).setTop(dp(padV * sc)).setBottom(dp(padV * sc))
                    .build()
            )
            .setClickable(launchClickable)
            .setBackground(
                ModifiersBuilders.Background.Builder()
                    .setColor(argb(bgColor))
                    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(cornerRadiusDp * sc)).build())
                    .build()
            )
        if (borderColor != null) {
            mod.setBorder(ModifiersBuilders.Border.Builder().setWidth(dp(1.4f * sc)).setColor(argb(borderColor)).build())
        }

        return LayoutElementBuilders.Box.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(mod.build())
            .addContent(
                LayoutElementBuilders.Text.Builder()
                    .setText(label)
                    .setMaxLines(1)
                    .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
                    .setFontStyle(
                        LayoutElementBuilders.FontStyle.Builder()
                            .setSize(sp((fontSp * spSc).coerceAtLeast(8.5f)))
                            .setColor(argb(txtColor))
                            .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                            .build()
                    )
                    .build()
            )
            .build()
    }

    fun wrapInHyperChronoRingTile(
        column: LayoutElementBuilders.Column,
        curvedTopHeader: String,
        curvedHeaderColor: Int,
        primaryArcColor: Int,
        primaryArcSweepDeg: Float,
        primaryAnchorDeg: Float = 215f,
        secondaryArcColor: Int? = null,
        secondaryArcSweepDeg: Float = 0f,
        secondaryAnchorDeg: Float = 40f,
        freshnessMs: Long = 15000L,
        sc: Float = 1.0f,
        spSc: Float = 1.0f
    ): ListenableFuture<TileBuilders.Tile> {
        val trackThick = (4.2f * sc).coerceIn(3.5f, 5.2f)
        val activeThick = (5.5f * sc).coerceIn(4.4f, 6.4f)

        val leftTrackArc = LayoutElementBuilders.Arc.Builder()
            .setAnchorAngle(degrees(215f))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_START)
            .addContent(LayoutElementBuilders.ArcLine.Builder().setLength(degrees(105f)).setThickness(dp(trackThick)).setColor(argb(0xFF141C2B.toInt())).build())
            .build()

        val rightTrackArc = LayoutElementBuilders.Arc.Builder()
            .setAnchorAngle(degrees(40f))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_START)
            .addContent(LayoutElementBuilders.ArcLine.Builder().setLength(degrees(105f)).setThickness(dp(trackThick)).setColor(argb(0xFF141C2B.toInt())).build())
            .build()

        val primaryArc = LayoutElementBuilders.Arc.Builder()
            .setAnchorAngle(degrees(primaryAnchorDeg))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_START)
            .addContent(LayoutElementBuilders.ArcLine.Builder().setLength(degrees(primaryArcSweepDeg.coerceIn(24f, 105f))).setThickness(dp(activeThick)).setColor(argb(primaryArcColor)).build())
            .build()

        val curvedHeaderArc = LayoutElementBuilders.Arc.Builder()
            .setAnchorAngle(degrees(0f))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_CENTER)
            .addContent(
                LayoutElementBuilders.ArcText.Builder()
                    .setText(curvedTopHeader)
                    .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp((9.4f * spSc).coerceAtLeast(8.0f))).setColor(argb(curvedHeaderColor)).setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD).build())
                    .build()
            )
            .build()

        val rootBoxBuilder = LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(4f * sc)).setEnd(dp(4f * sc)).setTop(dp(4f * sc)).setBottom(dp(4f * sc)).build())
                    .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(0xFF05070B.toInt())).build())
                    .build()
            )
            .addContent(leftTrackArc)
            .addContent(rightTrackArc)
            .addContent(primaryArc)
            .addContent(curvedHeaderArc)

        if (secondaryArcColor != null && secondaryArcSweepDeg > 1f) {
            val secondaryArc = LayoutElementBuilders.Arc.Builder()
                .setAnchorAngle(degrees(secondaryAnchorDeg))
                .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_START)
                .addContent(LayoutElementBuilders.ArcLine.Builder().setLength(degrees(secondaryArcSweepDeg.coerceIn(20f, 105f))).setThickness(dp(activeThick)).setColor(argb(secondaryArcColor)).build())
                .build()
            rootBoxBuilder.addContent(secondaryArc)
        }

        val innerBox = LayoutElementBuilders.Box.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(14f * sc)).setEnd(dp(14f * sc)).setTop(dp(20f * sc)).setBottom(dp(12f * sc)).build()).build())
            .addContent(column)
            .build()

        rootBoxBuilder.addContent(innerBox)

        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(TILE_RES_VERSION)
            .setFreshnessIntervalMillis(freshnessMs)
            .setTimeline(
                TimelineBuilders.Timeline.Builder()
                    .addTimelineEntry(
                        TimelineBuilders.TimelineEntry.Builder()
                            .setLayout(LayoutElementBuilders.Layout.Builder().setRoot(rootBoxBuilder.build()).build())
                            .build()
                    )
                    .build()
            )
            .build()

        return Futures.immediateFuture(tile)
    }
}

/**
 * SUPER-KACHEL 1: "RE:MK 1. Aktiv" — 3-in-1 Responsive Auto-Morph (Training · Auto-Pause · Ruhetag)
 */
@Suppress("DEPRECATION")
class RemkTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val prefs = getSharedPreferences(WearOfflineSyncQueue.PREFS_NAME, Context.MODE_PRIVATE)
        val clickedId = RemkTileHelper.extractClickedId(requestParams)
        if (clickedId.isNotEmpty()) RemkTileHelper.handleDirectAction(this, clickedId, prefs)

        val sc = RemkTileHelper.computeTileScale(this)
        val spSc = RemkTileHelper.computeTileSpScale(this)
        val now = System.currentTimeMillis()
        val liveBpm = prefs.getInt("last_live_bpm", 118).coerceIn(45, 220)

        // 1. Prüfe laufende Pause (lokal ODER Smartphone Live-Fokus rst)
        val lastStart = prefs.getLong("last_rest_start_ms", 0L)
        val targetSec = prefs.getInt("rest_target_sec", 90).coerceAtLeast(30)
        val localEndMs = if (lastStart > 0L) lastStart + (targetSec * 1000L) else 0L
        val phoneEndMs = prefs.getLong("phone_rest_end_ms", 0L)
        val effectiveEndMs = maxOf(localEndMs, phoneEndMs)
        val remSec = ((effectiveEndMs - now) / 1000L).toInt().coerceAtLeast(0)

        if (remSec > 0) {
            val m = (remSec / 60).toString().padStart(2, '0')
            val s = (remSec % 60).toString().padStart(2, '0')
            val isReady = (liveBpm < 122)
            val sweep = ((remSec.toFloat() / targetSec.toFloat()) * 105f).coerceIn(24f, 105f)

            val col = LayoutElementBuilders.Column.Builder()
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(
                    LayoutElementBuilders.Text.Builder()
                        .setText("$m:$s")
                        .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(35f * spSc)).setColor(argb(0xFFF8FAFC.toInt())).setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD).build())
                        .build()
                )
                .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(4f * sc)).build())
                .addContent(
                    LayoutElementBuilders.Box.Builder()
                        .setModifiers(
                            ModifiersBuilders.Modifiers.Builder()
                                .setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(11f * sc)).setEnd(dp(11f * sc)).setTop(dp(4f * sc)).setBottom(dp(4f * sc)).build())
                                .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(0xFF060910.toInt())).setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(15f * sc)).build()).build())
                                .setBorder(ModifiersBuilders.Border.Builder().setWidth(dp(1.4f * sc)).setColor(argb(if (isReady) 0xFF14F195.toInt() else 0xFFFFB020.toInt())).build())
                                .build()
                        )
                        .addContent(
                            LayoutElementBuilders.Text.Builder()
                                .setText(if (isReady) "💚 $liveBpm BPM • Bereit" else "❤️ $liveBpm BPM • Pause")
                                .setMaxLines(1)
                                .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(10.5f * spSc)).setColor(argb(if (isReady) 0xFF14F195.toInt() else 0xFFFFB020.toInt())).setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD).build())
                                .build()
                        )
                        .build()
                )
                .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(9f * sc)).build())
                .addContent(
                    LayoutElementBuilders.Row.Builder()
                        .addContent(RemkTileHelper.buildInTileActionPill("+30s", "tile_rest_plus30", 0xFF060910.toInt(), 0xFF00E5FF.toInt(), 0xFF00E5FF.toInt(), 12f, 15f, 8f, 20f, sc, spSc))
                        .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(6f * sc)).build())
                        .addContent(RemkTileHelper.buildInTileActionPill("Weiter", "tile_rest_skip", 0xFF060910.toInt(), 0xFFF8FAFC.toInt(), 0xFF475569.toInt(), 12f, 15f, 8f, 20f, sc, spSc))
                        .build()
                )
                .build()

            return RemkTileHelper.wrapInHyperChronoRingTile(
                column = col,
                curvedTopHeader = "SATZPAUSE • AUTO-TIMER",
                curvedHeaderColor = 0xFFFF6B00.toInt(),
                primaryArcColor = 0xFFFF6B00.toInt(),
                primaryArcSweepDeg = sweep,
                primaryAnchorDeg = 215f,
                secondaryArcColor = 0xFF00E5FF.toInt(),
                secondaryArcSweepDeg = 88f,
                secondaryAnchorDeg = 40f,
                freshnessMs = 5000L,
                sc = sc,
                spSc = spSc
            )
        }

        // 2. Prüfe Ruhetag (rest == 1 vom Smartphone)
        val isRestDay = prefs.getBoolean("phone_rest_day", false) && !prefs.getBoolean("manual_rest_override", false)
        if (isRestDay) {
            val col = LayoutElementBuilders.Column.Builder()
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(
                    LayoutElementBuilders.Text.Builder()
                        .setText("🌙 Ruhetag")
                        .setMaxLines(1)
                        .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(17.5f * spSc)).setColor(argb(0xFFF8FAFC.toInt())).setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD).build())
                        .build()
                )
                .addContent(
                    LayoutElementBuilders.Text.Builder()
                        .setText("Heute kein Kraftplan")
                        .setMaxLines(1)
                        .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(10f * spSc)).setColor(argb(0xFF94A3B8.toInt())).setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD).build())
                        .build()
                )
                .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(7f * sc)).build())
                .addContent(
                    LayoutElementBuilders.Row.Builder()
                        .addContent(RemkTileHelper.buildLaunchActivityPill(packageName, TileOpenCardioHikingActivity::class.java.name, "🥾 Wandern", "tile_open_hike", 0xFF060910.toInt(), 0xFF14F195.toInt(), 0xFF14F195.toInt(), 11f, 9f, 8f, 18f, sc, spSc))
                        .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(5f * sc)).build())
                        .addContent(RemkTileHelper.buildLaunchActivityPill(packageName, TileOpenCardioRunActivity::class.java.name, "🏃 Laufen", "tile_open_run", 0xFF060910.toInt(), 0xFF00E5FF.toInt(), 0xFF00E5FF.toInt(), 11f, 9f, 8f, 18f, sc, spSc))
                        .build()
                )
                .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(7f * sc)).build())
                .addContent(
                    RemkTileHelper.buildInTileActionPill("Tageswechsel ⟳", "tile_override_rest_day", 0xFF060910.toInt(), 0xFFCBD5E1.toInt(), 0xFF334155.toInt(), 10.5f, 16f, 7f, 18f, sc, spSc)
                )
                .build()

            return RemkTileHelper.wrapInHyperChronoRingTile(
                column = col,
                curvedTopHeader = "RE:MK 360° • REGENERATION",
                curvedHeaderColor = 0xFF00E5FF.toInt(),
                primaryArcColor = 0xFF00E5FF.toInt(),
                primaryArcSweepDeg = 84f,
                primaryAnchorDeg = 215f,
                secondaryArcColor = 0xFF14F195.toInt(),
                secondaryArcSweepDeg = 84f,
                secondaryAnchorDeg = 40f,
                sc = sc,
                spSc = spSc
            )
        }

        // 3. Aktives Krafttraining (ultra-clean & responsive auf 40mm–47mm)
        val exName = prefs.getString("cur_ex_name", "Schrägbankdrücken") ?: "Schrägbankdrücken"
        val setIdx = prefs.getInt("cur_set_idx", 1)
        val totalSets = prefs.getInt("cur_total_sets", 3).coerceAtLeast(1)
        val doneToday = prefs.getInt("done_sets_today", 0)
        val totToday = prefs.getInt("total_sets_today", 12).coerceAtLeast(1)
        val curKg = prefs.getFloat("cur_kg", 40.0f)
        val curReps = prefs.getInt("cur_reps", 10)
        val kgStr = if (curKg <= 0f) "BW" else if (curKg % 1.0f == 0.0f) "${curKg.toInt()} kg" else "${curKg.toString().replace(".", ",")} kg"
        val phoneRun = prefs.getBoolean("phone_workout_running", false)
        val sweep = ((doneToday.toFloat() / totToday.toFloat()) * 105f).coerceIn(32f, 105f)
        val maxTitleChars = if (sc < 0.90f) 15 else 18

        val col = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(
                RemkTileHelper.buildLaunchActivityPill(
                    packageName, TileOpenWorkoutActivity::class.java.name,
                    exName.take(maxTitleChars), "open_workout_title",
                    0x00000000, 0xFFF8FAFC.toInt(), null, 13.5f, 6f, 1f, 8f, sc, spSc
                )
            )
            .addContent(
                LayoutElementBuilders.Text.Builder()
                    .setText("Satz $setIdx/$totalSets")
                    .setMaxLines(1)
                    .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(11f * spSc)).setColor(argb(0xFF94A3B8.toInt())).setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD).build())
                    .build()
            )
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(7f * sc)).build())
            .addContent(
                LayoutElementBuilders.Row.Builder()
                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                    .addContent(RemkTileHelper.buildInTileActionPill("−", "tile_kg_minus", 0xFF060910.toInt(), 0xFFFF6B00.toInt(), 0xFFFF6B00.toInt(), 14.5f, 11f, 8f, 22f, sc, spSc))
                    .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(4f * sc)).build())
                    .addContent(RemkTileHelper.buildLaunchActivityPill(packageName, TileOpenWorkoutActivity::class.java.name, "$kgStr × $curReps", "open_workout_val", 0xFF060910.toInt(), 0xFFFFFFFF.toInt(), 0xFF334155.toInt(), 13f, 9f, 8f, 22f, sc, spSc))
                    .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(4f * sc)).build())
                    .addContent(RemkTileHelper.buildInTileActionPill("+", "tile_kg_plus", 0xFF060910.toInt(), 0xFFFF6B00.toInt(), 0xFFFF6B00.toInt(), 14.5f, 11f, 8f, 22f, sc, spSc))
                    .build()
            )
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(8f * sc)).build())
            .addContent(RemkTileHelper.buildInTileActionPill("✓ SATZ $setIdx", "tile_log_set", 0xFF14F195.toInt(), 0xFF05070B.toInt(), null, 13.5f, 26f, 9f, 24f, sc, spSc))
            .build()

        return RemkTileHelper.wrapInHyperChronoRingTile(
            column = col,
            curvedTopHeader = if (phoneRun) "● HANDY-SYNC • ❤️ $liveBpm" else "● LIVE • ❤️ $liveBpm BPM",
            curvedHeaderColor = if (phoneRun) 0xFF14F195.toInt() else 0xFF94A3B8.toInt(),
            primaryArcColor = 0xFFFF6B00.toInt(),
            primaryArcSweepDeg = sweep,
            primaryAnchorDeg = 215f,
            secondaryArcColor = 0xFFFF6B00.toInt(),
            secondaryArcSweepDeg = sweep * 0.85f,
            secondaryAnchorDeg = 40f,
            sc = sc,
            spSc = spSc
        )
    }

    override fun onResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        return Futures.immediateFuture(ResourceBuilders.Resources.Builder().setVersion(RemkTileHelper.TILE_RES_VERSION).build())
    }
}

/**
 * SUPER-KACHEL 2: "RE:MK 2. Tag" — Responsive Tages-Kachel (40mm–47mm Ultra)
 */
@Suppress("DEPRECATION")
class RemkNutritionTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val prefs = getSharedPreferences(WearOfflineSyncQueue.PREFS_NAME, Context.MODE_PRIVATE)
        val clickedId = RemkTileHelper.extractClickedId(requestParams)
        if (clickedId.isNotEmpty()) RemkTileHelper.handleDirectAction(this, clickedId, prefs)

        val sc = RemkTileHelper.computeTileScale(this)
        val spSc = RemkTileHelper.computeTileSpScale(this)

        val targetKcal = prefs.getInt("personal_target_kcal", 2400).let { if (it in 1100..4600) it else 2400 }
        val openKcal = RemkTileHelper.getSanitizedOpenKcal(prefs)
        val eatenKcal = (targetKcal - openKcal).coerceIn(0, targetKcal)
        val drankL = prefs.getFloat("drank_liters", 0.0f)
        val targetWaterL = prefs.getFloat("water_target_l", 3.0f).coerceIn(1.5f, 6.0f)
        val waterStr = "${String.format("%.2f", drankL).replace(".", ",")} L"
        val lv = prefs.getInt("lvl_overall", 12).coerceIn(1, 60)

        val ep = prefs.getInt("macro_eaten_p", 82).coerceAtLeast(0)
        val ec = prefs.getInt("macro_eaten_c", 120).coerceAtLeast(0)
        val ef = prefs.getInt("macro_eaten_f", 34).coerceAtLeast(0)

        val kcalSweep = ((eatenKcal.toFloat() / targetKcal.toFloat()) * 105f).coerceIn(28f, 105f)
        val waterSweep = ((drankL / targetWaterL) * 105f).coerceIn(28f, 105f)

        val col = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(
                RemkTileHelper.buildLaunchActivityPill(
                    packageName, TileOpenNutritionActivity::class.java.name,
                    RemkTileHelper.formatGermanInt(openKcal),
                    "open_nutri_header",
                    0x00000000, 0xFFF8FAFC.toInt(), null, 29f, 8f, 0f, 8f, sc, spSc
                )
            )
            .addContent(
                LayoutElementBuilders.Text.Builder()
                    .setText("kcal offen")
                    .setMaxLines(1)
                    .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(11f * spSc)).setColor(argb(0xFF94A3B8.toInt())).setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD).build())
                    .build()
            )
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(7f * sc)).build())
            .addContent(
                RemkTileHelper.buildLaunchActivityPill(
                    packageName, TileOpenNutritionActivity::class.java.name,
                    "EW $ep  ·  KH $ec  ·  F $ef",
                    "open_nutri_macros",
                    0xFF060910.toInt(), 0xFFE2E8F0.toInt(), 0xFF26344D.toInt(), 10.8f, 11f, 7f, 18f, sc, spSc
                )
            )
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(8f * sc)).build())
            .addContent(
                RemkTileHelper.buildInTileActionPill(
                    "💧 +250 ml · $waterStr", "tile_water_250",
                    0xFF00E5FF.toInt(), 0xFF05070B.toInt(), null, 11.8f, 16f, 8.5f, 24f, sc, spSc
                )
            )
            .build()

        return RemkTileHelper.wrapInHyperChronoRingTile(
            column = col,
            curvedTopHeader = "RE:MK 360° • LV. $lv",
            curvedHeaderColor = 0xFF14F195.toInt(),
            primaryArcColor = 0xFF00E5FF.toInt(),
            primaryArcSweepDeg = waterSweep,
            primaryAnchorDeg = 215f,
            secondaryArcColor = 0xFF14F195.toInt(),
            secondaryArcSweepDeg = kcalSweep,
            secondaryAnchorDeg = 40f,
            sc = sc,
            spSc = spSc
        )
    }

    override fun onResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        return Futures.immediateFuture(ResourceBuilders.Resources.Builder().setVersion(RemkTileHelper.TILE_RES_VERSION).build())
    }
}
