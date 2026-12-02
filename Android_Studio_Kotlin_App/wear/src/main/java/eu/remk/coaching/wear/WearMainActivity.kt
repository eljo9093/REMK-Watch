package eu.remk.coaching.wear

import android.Manifest
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.InputType
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * RE:MK 360° Watch App (Wear OS 5 / Pixel Watch 4) – v38.8 Play-Beta Responsive (40mm-47mm)
 * - Konturiertes 2×2 Saphir-Quadranten Home-Menü mit zentralem LV.-Kern & direktem +250 ml Bogen
 * - 60-fps Finger-Follow-Swipe mit Feder-Physik, Tactile Press-Depth & Swipe-Right zum Abhaken
 * - Konkave Rauchglas-Scrub-Dials (Finger-Scrub + Drehkrone + 1-Tap Auto-Close Zahlenstrahl)
 * - Doppeltipp = Satz abhaken | Long-Press auf ✓ = Undo | Hintergrund-Pausen-Benachrichtigung
 * - 100 % v37.22 Sync-Vertrag (lv, rk, xpPct, rad, ep/ec/ef, tc/tf) & Security-Hardening (0 Hardcoded Keys)
 */
class WearMainActivity : Activity(), SensorEventListener, LocationListener {

    data class WatchExercise(
        val id: String,
        var name: String,
        var sets: Int,
        var targetReps: Int,
        var kg: Float,
        var prevRef: String,
        val unilateral: Boolean = false,
        var doneSets: Int = 0
    )

    data class WatchMeal(
        val slot: String,
        val title: String,
        var kcal: Int,
        var done: Boolean = false
    )

    data class WatchShopItem(
        val origIdx: Int,
        val title: String,
        var done: Boolean = false
    )

    data class WodPreset(
        val id: String,
        val label: String,
        val workSec: Int,
        val restSec: Int,
        val totalRounds: Int,
        val met: Double,
        val defaultRpe: Int
    )

    data class SportProfile(
        val id: String,
        val label: String,
        val isOutdoorGps: Boolean,
        val lapKm: Float,
        val met: Double,
        val defaultRpe: Int,
        val hikingElevBonus: Boolean = false
    )

    data class ActivityPreset(
        val emoji: String,
        val title: String,
        val kind: String,
        val durationMin: Int,
        val defaultRpe: Int,
        val met: Double
    )

    // =========================================================================
    // CUSTOM CANVAS LUXURY VIEWS (HYPER-CHRONO LUMINOUSGLASS)
    // =========================================================================

    /**
     * Domed Sapphire Crystal Glass Overlay (v37.25 WOW Edition)
     * - Rendert die gekrümmte Saphirglas-Spiegelung und feine 1.5px-Lichtkante einmalig in ein
     *   transparentes Bitmap (0% CPU-Last bei 60 fps!) und liegt nicht-klickbar über jedem Screen.
     */
    inner class SapphireGlassOverlayView(context: Context) : View(context) {
        private var cachedBmp: Bitmap? = null
        private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            isClickable = false
            isFocusable = false
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return
            try {
                cachedBmp?.recycle()
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                val cx = w / 2f
                val cy = h / 2f
                val r = min(w, h) / 2f

                val clipPath = Path().apply { addCircle(cx, cy, r - 1f, Path.Direction.CW) }
                c.save()
                c.clipPath(clipPath)

                // 1. Soft curved top-left domed crystal reflection
                val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        cx - r * 0.28f, cy - r * 0.62f, r * 0.98f,
                        intArrayOf(Color.argb(38, 235, 248, 255), Color.argb(14, 195, 230, 255), Color.argb(0, 180, 220, 255)),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                c.drawOval(RectF(cx - r * 1.15f, cy - r * 1.32f, cx + r * 0.85f, cy + r * 0.08f), sheenPaint)

                // 2. Subtle bottom-right crystal rim bounce
                val botBounce = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = dp(4).toFloat()
                    color = Color.argb(24, 140, 220, 255)
                }
                c.drawArc(RectF(cx - r + dp(4), cy - r + dp(4), cx + r - dp(4), cy + r - dp(4)), 25f, 95f, false, botBounce)

                // 3. Razor-thin luminous crystal bezel chamfer glint
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = dp(1.5f).toFloat()
                    color = Color.argb(40, 210, 238, 255)
                }
                c.drawCircle(cx, cy, r - dp(1).toFloat(), rimPaint)
                rimPaint.color = Color.argb(85, 255, 255, 255)
                c.drawArc(RectF(cx - r + dp(1), cy - r + dp(1), cx + r - dp(1), cy + r - dp(1)), 208f, 124f, false, rimPaint)
                c.restore()
                cachedBmp = bmp
            } catch (e: Exception) {
                cachedBmp = null
            }
        }

        override fun onDraw(canvas: Canvas) {
            cachedBmp?.let { canvas.drawBitmap(it, 0f, 0f, bmpPaint) }
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            try { cachedBmp?.recycle() } catch (e: Exception) {}
            cachedBmp = null
        }
    }

    /**
     * 60-fps Neon Energy Shockwave & Radial Micro-Spark Celebration Overlay!
     * Zündet bei Satz-Abschluss, +250 ml Wasser, Quest-Check oder Workout Complete.
     */
    inner class KineticSparkOverlayView(context: Context) : View(context) {
        private var animT = 1f
        private var burstColor = Color.parseColor("#14F195")
        private var originYRatio = 0.72f
        private var activeAnim: ValueAnimator? = null
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }

        init {
            isClickable = false
            isFocusable = false
        }

        fun burst(colorHex: String, yRatio: Float = 0.65f) {
            burstColor = Color.parseColor(colorHex)
            originYRatio = yRatio.coerceIn(0.25f, 0.88f)
            activeAnim?.cancel()
            activeAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 480L
                interpolator = DecelerateInterpolator(2.0f)
                addUpdateListener {
                    animT = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (animT >= 0.99f) return
            val w = width.toFloat()
            val h = height.toFloat()
            val ox = w / 2f
            val oy = h * originYRatio
            val maxR = min(w, h) * 0.48f
            val fade = (1f - animT).coerceIn(0f, 1f)
            val rCol = Color.red(burstColor)
            val gCol = Color.green(burstColor)
            val bCol = Color.blue(burstColor)

            // Expanding luminous shockwave ring (2-layer bloom)
            val curR = dp(12).toFloat() + maxR * animT
            ringPaint.color = Color.argb((fade * 95).toInt(), rCol, gCol, bCol)
            ringPaint.strokeWidth = dp(9).toFloat() * fade + dp(2).toFloat()
            canvas.drawCircle(ox, oy, curR, ringPaint)
            ringPaint.color = Color.argb((fade * 220).toInt(), 255, 255, 255)
            ringPaint.strokeWidth = dp(2).toFloat() * fade + 1f
            canvas.drawCircle(ox, oy, curR, ringPaint)

            // 14 glowing radial micro-sparks
            val sparkCount = 14
            for (i in 0 until sparkCount) {
                val ang = Math.toRadians((i * (360.0 / sparkCount) + 12.0))
                val speedMul = if (i % 2 == 0) 1.08f else 0.78f
                val dist = dp(10).toFloat() + (maxR * 0.95f * speedMul * animT)
                val sx = ox + (dist * cos(ang)).toFloat()
                val sy = oy + (dist * sin(ang)).toFloat()
                val sr = (dp(3.5f).toFloat() * fade).coerceAtLeast(1.2f)
                sparkPaint.color = Color.argb((fade * 210).toInt(), rCol, gCol, bCol)
                canvas.drawCircle(sx, sy, sr * 1.9f, sparkPaint)
                corePaint.alpha = (fade * 245).toInt()
                canvas.drawCircle(sx, sy, sr * 0.85f, corePaint)
            }
        }
    }

    /**
     * Äußerer LuminousGlass Fortschritts-Ring mit feinen Chronographen-Ticks & Puls-Animation
     */
    inner class HyperArcRingView(
        context: Context,
        var progressPct: Float = 0.65f,
        var primaryColorHex: String = "#FF6B00",
        var secondaryColorHex: String? = null,
        var startDeg: Float = -150f,
        var maxSweepDeg: Float = 300f,
        var showMicroTicks: Boolean = true
    ) : View(context) {
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#223045")
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
        }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#121926")
            strokeCap = Paint.Cap.ROUND
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val rect = RectF()
        private var pulseBoost = 0f

        fun animatePulse() {
            ValueAnimator.ofFloat(0f, 1f, 0f).apply {
                duration = 420L
                addUpdateListener {
                    pulseBoost = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        private val coreFilamentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(185, 255, 255, 255)
            strokeCap = Paint.Cap.ROUND
        }
        private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val size = min(width, height).toFloat()
            val cx = width / 2f
            val cy = height / 2f
            val stroke = dp(4.5f).toFloat() + pulseBoost * dp(3.5f).toFloat()
            val pad = dp(6.5f).toFloat()
            val rArc = (size / 2f) - pad
            rect.set(cx - rArc, cy - rArc, cx + rArc, cy + rArc)

            if (showMicroTicks) {
                val rOut = size / 2f - dp(2).toFloat()
                val rIn = rOut - dp(4).toFloat()
                for (i in 0 until 48) {
                    val a = Math.toRadians((i * 7.5 - 90.0))
                    canvas.drawLine(
                        cx + (rIn * cos(a)).toFloat(), cy + (rIn * sin(a)).toFloat(),
                        cx + (rOut * cos(a)).toFloat(), cy + (rOut * sin(a)).toFloat(),
                        tickPaint
                    )
                }
            }

            trackPaint.strokeWidth = dp(4).toFloat()
            canvas.drawArc(rect, startDeg, maxSweepDeg, false, trackPaint)

            val sweep = maxSweepDeg * progressPct.coerceIn(0.05f, 1f)
            val c1 = Color.parseColor(primaryColorHex)
            val c2 = secondaryColorHex?.let { Color.parseColor(it) } ?: c1

            // Layer 1: Wide outer neon aura
            glowPaint.strokeWidth = stroke + dp(9).toFloat()
            glowPaint.color = Color.argb((48 + (pulseBoost * 75).toInt()).coerceIn(0, 150), Color.red(c1), Color.green(c1), Color.blue(c1))
            canvas.drawArc(rect, startDeg, sweep, false, glowPaint)

            // Layer 2: Intense tight mid-bloom
            glowPaint.strokeWidth = stroke + dp(4.5f).toFloat()
            glowPaint.color = Color.argb((105 + (pulseBoost * 90).toInt()).coerceIn(0, 215), Color.red(c1), Color.green(c1), Color.blue(c1))
            canvas.drawArc(rect, startDeg, sweep, false, glowPaint)

            // Layer 3: Saturated neon tube core
            arcPaint.strokeWidth = stroke
            if (secondaryColorHex != null) {
                arcPaint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, c1, c2, Shader.TileMode.CLAMP)
            } else {
                arcPaint.shader = null
                arcPaint.color = c1
            }
            canvas.drawArc(rect, startDeg, sweep, false, arcPaint)

            // Layer 4: White-hot inner luminous filament
            coreFilamentPaint.strokeWidth = dp(1.5f).toFloat()
            canvas.drawArc(rect, startDeg, sweep, false, coreFilamentPaint)

            // Glowing End-Cap Orb at tip of progress arc
            val tipRad = Math.toRadians((startDeg + sweep).toDouble())
            val tx = cx + (rArc * cos(tipRad)).toFloat()
            val ty = cy + (rArc * sin(tipRad)).toFloat()
            orbPaint.color = Color.argb(150, Color.red(c2), Color.green(c2), Color.blue(c2))
            canvas.drawCircle(tx, ty, dp(5.5f).toFloat(), orbPaint)
            orbPaint.color = Color.WHITE
            canvas.drawCircle(tx, ty, dp(2.3f).toFloat(), orbPaint)
        }
    }

    /**
     * Konturiertes 2×2 Saphir-Quadranten Home-Menü (exakt nach Hyper-Chrono Entwurf):
     * - 4 gebogene Rauchglas-Quadranten entlang der runden Lünette mit Thin-Line-Vektor-Icons
     * - Schwebender zentraler LV.-Kern in der Mitte
     * - Gebogene obere Status-Zeile (Uhrzeit • RE:MK 360° • ❤️ BPM)
     * - Gebogene untere Cyan-Pille (💧 +250 ml • 1,75 L) als Direkt-Aktion auf dem Home-Screen!
     */
    inner class SapphireQuadrantHubView(context: Context) : View(context) {
        private var pressedZone = -1 // 0=TL, 1=TR, 2=BL, 3=BR, 4=CENTER_LVL, 5=WATER_BOTTOM
        private var waterRipple = 0f
        private var breathPhase = 0f
        private var breathAnim: ValueAnimator? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            breathAnim?.cancel()
            breathAnim = ValueAnimator.ofFloat(0f, 1f, 0f).apply {
                duration = 2600L
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    breathPhase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            breathAnim?.cancel()
            breathAnim = null
            super.onDetachedFromWindow()
        }

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat() }
        private val glowRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(5).toFloat() }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        private val arcTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        private val outerRect = RectF()
        private val innerRect = RectF()
        private val textArcPath = Path()

        private fun triggerWaterPulse() {
            ValueAnimator.ofFloat(0f, 1f, 0f).apply {
                duration = 460L
                addUpdateListener {
                    waterRipple = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        private fun hitTestZone(x: Float, y: Float): Int {
            val cx = width / 2f
            val cy = height / 2f
            val dx = x - cx
            val dy = y - cy
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            val size = min(width, height).toFloat()

            if (dist <= size * 0.165f) return 4 // Center LV. Core
            if (dy > size * 0.30f && abs(dx) < size * 0.30f) return 5 // Bottom +250 ml arc
            if (dy < -size * 0.33f) return 6 // Top status -> Cardio/Sync quick jump

            return when {
                dx < 0 && dy < 0 -> 0 // TL: Training
                dx >= 0 && dy < 0 -> 1 // TR: Ernährung
                dx < 0 && dy >= 0 -> 2 // BL: Cockpit
                else -> 3 // BR: Einkauf
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressedZone = hitTestZone(event.x, event.y)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pressedZone = -1
                    invalidate()
                }
                MotionEvent.ACTION_UP -> {
                    val z = hitTestZone(event.x, event.y)
                    val matched = (z == pressedZone)
                    pressedZone = -1
                    invalidate()
                    if (matched) {
                        triggerVibration(22)
                        when (z) {
                            0 -> navigateFromHomeHubToPage(0) // Deck 0: 0-Scroll Satz-Cockpit
                            1 -> navigateFromHomeHubToPage(2) // Deck 2: Ernährung & Einkauf (2-Tab)
                            2, 4 -> navigateFromHomeHubToPage(3) // Deck 3: 360° LVL-Cockpit
                            3 -> navigateFromHomeHubToPage(1) // Deck 1: Wandern, Outdoor & 19 Sportprofile
                            5 -> {
                                addWaterLiters(0.25f, reRender = false)
                                triggerWaterPulse()
                                sparkOverlay?.burst("#00E5FF", 0.86f)
                                Toast.makeText(context, "💧 +250 ml (${String.format("%.2f", prefs.getFloat("drank_liters", 0f)).replace(".", ",")} L)", Toast.LENGTH_SHORT).show()
                            }
                            6 -> navigateFromHomeHubToPage(1) // Deck 1: Wandern & Outdoor
                        }
                    }
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun buildQuadrantPath(cx: Float, cy: Float, rOuter: Float, rInner: Float, startDeg: Float, sweepDeg: Float, gapPx: Float): Path {
            val p = Path()
            outerRect.set(cx - rOuter, cy - rOuter, cx + rOuter, cy + rOuter)
            innerRect.set(cx - rInner, cy - rInner, cx + rInner, cy + rInner)
            val a1 = startDeg + gapPx
            val a2 = startDeg + sweepDeg - gapPx
            p.arcTo(outerRect, a1, a2 - a1, true)
            p.arcTo(innerRect, a2, -(a2 - a1), false)
            p.close()
            return p
        }

        private fun drawThinIcon(canvas: Canvas, zone: Int, icx: Float, icy: Float, colorInt: Int, sc: Float) {
            iconPaint.color = colorInt
            iconPaint.strokeWidth = dp(2).toFloat()
            val u = (min(width, height) * 0.030f) * sc
            when (zone) {
                0 -> { // Thin-line Dumbbell
                    canvas.drawLine(icx - u * 1.1f, icy, icx + u * 1.1f, icy, iconPaint)
                    canvas.drawRoundRect(icx - u * 1.45f, icy - u * 0.75f, icx - u * 0.95f, icy + u * 0.75f, dp(2).toFloat(), dp(2).toFloat(), iconPaint)
                    canvas.drawRoundRect(icx + u * 0.95f, icy - u * 0.75f, icx + u * 1.45f, icy + u * 0.75f, dp(2).toFloat(), dp(2).toFloat(), iconPaint)
                    canvas.drawLine(icx - u * 1.8f, icy - u * 0.45f, icx - u * 1.8f, icy + u * 0.45f, iconPaint)
                    canvas.drawLine(icx + u * 1.8f, icy - u * 0.45f, icx + u * 1.8f, icy + u * 0.45f, iconPaint)
                }
                1 -> { // Thin-line Apple
                    canvas.drawCircle(icx - u * 0.35f, icy + u * 0.15f, u * 0.78f, iconPaint)
                    canvas.drawCircle(icx + u * 0.35f, icy + u * 0.15f, u * 0.78f, iconPaint)
                    canvas.drawLine(icx, icy - u * 0.55f, icx + u * 0.25f, icy - u * 1.15f, iconPaint)
                }
                2 -> { // Thin-line Hexagon Radar
                    val hp = Path()
                    for (i in 0 until 6) {
                        val a = Math.toRadians((i * 60 - 90).toDouble())
                        val px = icx + (u * 1.15f * cos(a)).toFloat()
                        val py = icy + (u * 1.15f * sin(a)).toFloat()
                        if (i == 0) hp.moveTo(px, py) else hp.lineTo(px, py)
                    }
                    hp.close()
                    canvas.drawPath(hp, iconPaint)
                    val hp2 = Path()
                    for (i in 0 until 6) {
                        val a = Math.toRadians((i * 60 - 90).toDouble())
                        val px = icx + (u * 0.55f * cos(a)).toFloat()
                        val py = icy + (u * 0.55f * sin(a)).toFloat()
                        if (i == 0) hp2.moveTo(px, py) else hp2.lineTo(px, py)
                    }
                    hp2.close()
                    canvas.drawPath(hp2, iconPaint)
                }
                3 -> { // Thin-line Cardio Pulse & Mountain Wave
                    val wp = Path().apply {
                        moveTo(icx - u * 1.45f, icy + u * 0.1f)
                        lineTo(icx - u * 0.75f, icy + u * 0.1f)
                        lineTo(icx - u * 0.38f, icy - u * 0.95f)
                        lineTo(icx + u * 0.12f, icy + u * 0.85f)
                        lineTo(icx + u * 0.55f, icy - u * 0.35f)
                        lineTo(icx + u * 0.88f, icy + u * 0.1f)
                        lineTo(icx + u * 1.45f, icy + u * 0.1f)
                    }
                    canvas.drawPath(wp, iconPaint)
                }
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val size = min(w, h)

            canvas.drawColor(Color.parseColor("#05070B"))

            // 1. Curved Top Status Arc ("17:42 • RE:MK 360° • ❤️ 72")
            val nowClock = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date())
            val topR = size * 0.435f
            textArcPath.reset()
            outerRect.set(cx - topR, cy - topR, cx + topR, cy + topR)
            textArcPath.addArc(outerRect, 208f, 124f)
            arcTextPaint.color = Color.parseColor("#CBD5E1")
            arcTextPaint.textSize = dp(10).toFloat()
            canvas.drawTextOnPath("$nowClock  •  RE:MK 360°  •  ❤️ $liveBpm", textArcPath, 0f, dp(3).toFloat(), arcTextPaint)

            // 2. 4 Sculpted Smoked-Sapphire Quadrants
            val qSpecs = listOf(
                Triple(0, 185f to 80f, "#FF6B00" to "Training"),
                Triple(1, 275f to 80f, "#14F195" to "Ernährung"),
                Triple(2, 95f to 80f, "#00E5FF" to "Cockpit"),
                Triple(3, 5f to 80f, "#3B9EFF" to "Cardio")
            )
            val baseOuterR = size * 0.372f
            val baseInnerR = size * 0.165f

            for ((z, angles, meta) in qSpecs) {
                val (colHex, lbl) = meta
                val colInt = Color.parseColor(colHex)
                val isPressed = (pressedZone == z)
                val sc = if (isPressed) 0.96f else 1.0f
                val rO = baseOuterR * sc
                val rI = baseInnerR

                val qPath = buildQuadrantPath(cx, cy, rO, rI, angles.first, angles.second, 3.5f)
                val midRad = Math.toRadians((angles.first + angles.second / 2.0))
                val midR = (rO + rI) * 0.51f
                val mcx = cx + (midR * cos(midRad)).toFloat()
                val mcy = cy + (midR * sin(midRad)).toFloat()

                // Vivid Smoked-Sapphire Fill with luminous colored glass-spill
                bgPaint.style = Paint.Style.FILL
                bgPaint.shader = RadialGradient(
                    mcx, mcy - dp(6), rO * 0.62f,
                    Color.argb(if (isPressed) 150 else 92, Color.red(colInt), Color.green(colInt), Color.blue(colInt)),
                    Color.parseColor("#F5060910"),
                    Shader.TileMode.CLAMP
                )
                canvas.drawPath(qPath, bgPaint)
                bgPaint.shader = null

                // 3-Layer Neon Rim (Wide Aura -> Mid Bloom -> Vivid Core + White Glass Glint)
                glowRimPaint.strokeWidth = dp(8).toFloat()
                glowRimPaint.color = Color.argb(if (isPressed) 130 else 65, Color.red(colInt), Color.green(colInt), Color.blue(colInt))
                canvas.drawPath(qPath, glowRimPaint)
                glowRimPaint.strokeWidth = dp(4).toFloat()
                glowRimPaint.color = Color.argb(if (isPressed) 200 else 135, Color.red(colInt), Color.green(colInt), Color.blue(colInt))
                canvas.drawPath(qPath, glowRimPaint)
                rimPaint.color = colInt
                rimPaint.strokeWidth = dp(2.2f).toFloat()
                canvas.drawPath(qPath, rimPaint)

                // Thin-line custom vector icon + crisp label
                drawThinIcon(canvas, z, mcx, mcy - dp(7), colInt, sc)
                textPaint.color = Color.parseColor("#F8FAFC")
                textPaint.textSize = (size * 0.042f)
                canvas.drawText(lbl, mcx, mcy + (size * 0.056f), textPaint)
            }

            // 3. Floating Center Breathing Neon LV. Medallion
            val coreR = size * (if (pressedZone == 4) 0.132f else (0.142f + breathPhase * 0.004f))
            val cyanCol = Color.parseColor("#00E5FF")
            bgPaint.style = Paint.Style.FILL
            bgPaint.shader = RadialGradient(cx, cy - dp(4), coreR * 1.1f, Color.parseColor("#142238"), Color.parseColor("#05080F"), Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, coreR, bgPaint)
            bgPaint.shader = null
            glowRimPaint.strokeWidth = dp(7).toFloat() + breathPhase * dp(3).toFloat()
            glowRimPaint.color = Color.argb((65 + (breathPhase * 75).toInt()), 0, 229, 255)
            canvas.drawCircle(cx, cy, coreR, glowRimPaint)
            rimPaint.color = cyanCol
            rimPaint.strokeWidth = dp(2.2f).toFloat()
            canvas.drawCircle(cx, cy, coreR, rimPaint)
            rimPaint.color = Color.argb(170, 255, 255, 255)
            rimPaint.strokeWidth = dp(1).toFloat()
            canvas.drawArc(RectF(cx - coreR + 1f, cy - coreR + 1f, cx + coreR - 1f, cy + coreR - 1f), 210f, 120f, false, rimPaint)

            textPaint.color = Color.WHITE
            textPaint.textSize = (size * 0.048f)
            canvas.drawText("LV. $lvlOverall", cx, cy + (size * 0.008f), textPaint)
            textPaint.color = cyanCol
            textPaint.textSize = (size * 0.034f)
            canvas.drawText("$lvlRankCode-RANG", cx, cy + (size * 0.048f), textPaint)

            // 4. Curved Bottom Direct-Action Water Arc ("💧 +250 ml • 1,75 L") hugging the circular bezel!
            val drankL = prefs.getFloat("drank_liters", 0.0f)
            val waterStr = String.format("%.2f", drankL).replace(".", ",")
            val botR = size * 0.432f
            if (pressedZone == 5 || waterRipple > 0.05f) {
                outerRect.set(cx - botR, cy - botR, cx + botR, cy + botR)
                glowRimPaint.color = Color.argb((110 + (waterRipple * 120).toInt()).coerceIn(0, 230), 0, 212, 255)
                glowRimPaint.strokeWidth = dp(14).toFloat()
                canvas.drawArc(outerRect, 54f, 72f, false, glowRimPaint)
            }
            // Counter-clockwise arc from 142° to 38° so bottom curved text reads upright left-to-right!
            textArcPath.reset()
            outerRect.set(cx - botR, cy - botR, cx + botR, cy + botR)
            textArcPath.addArc(outerRect, 146f, -112f)
            arcTextPaint.color = if (pressedZone == 5 || waterRipple > 0.1f) Color.WHITE else Color.parseColor("#38D6FF")
            arcTextPaint.textSize = dp(10.5f).toFloat()
            canvas.drawTextOnPath("💧 +250 ml  •  $waterStr L", textArcPath, 0f, dp(3).toFloat(), arcTextPaint)
        }
    }

    /**
     * Konkaver Rauchglas-Scrub-Dial für Gewicht (40 kg) & Wdh. (10 Wdh.):
     * - Finger links/rechts ziehen = stufenloses Scrubbing mit Haptik-Tick pro Schritt!
     * - Tipp links/rechts = - / + Schritt
     * - Tipp Mitte = 1-Tap Auto-Close Zahlenstrahl
     */
    /**
     * Gebogene obere Rand-Statuszeile (z. B. "17:42 • ● LIVE • ❤️ 124 BPM") entlang der runden Lünette
     */
    inner class CurvedTopStatusArcView(
        context: Context,
        private val arcText: String,
        private val colorHex: String = "#CBD5E1",
        private val onTopTap: (() -> Unit)? = null
    ) : View(context) {
        private val arcPath = Path()
        private val rect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            fontFeatureSettings = "tnum"
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (onTopTap != null && event.actionMasked == MotionEvent.ACTION_UP && event.y < height * 0.24f) {
                triggerVibration(16)
                onTopTap.invoke()
                return true
            }
            return false
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val size = min(width, height).toFloat()
            val cx = width / 2f
            val cy = height / 2f
            val r = size * 0.432f
            arcPath.reset()
            rect.set(cx - r, cy - r, cx + r, cy + r)
            arcPath.addArc(rect, 206f, 128f)
            paint.color = Color.parseColor(colorHex)
            paint.textSize = dp(9.5f).toFloat()
            canvas.drawTextOnPath(arcText, arcPath, 0f, dp(3).toFloat(), paint)
        }
    }

    /**
     * Sculpted Curved Emerald Arc-Pill CTA Button (exakt wie "✓ SATZ 1 ABHAKEN" in 1799961b.jpeg!)
     * - Folgt der unteren Rundung des Displays mit sanftem Emerald-Glow
     * - Klick = Satz abhaken + elastisches Einsinken | Long-Press = sofortiges Undo
     */
    inner class CurvedEmeraldCtaView(
        context: Context,
        private val labelText: String,
        private val onTap: () -> Unit,
        private val onLongPressUndo: () -> Unit
    ) : View(context) {
        private var isDown = false
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = Color.argb(90, 16, 185, 129)
        }
        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            color = Color.parseColor("#05070B")
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            fontFeatureSettings = "tnum"
        }
        private val rect = RectF()
        private val textPath = Path()
        private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                onTap()
                return true
            }
            override fun onLongPress(e: MotionEvent) {
                triggerVibration(45)
                onLongPressUndo()
            }
        })

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            gestureDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isDown = true
                    animate().scaleX(0.94f).scaleY(0.94f).setDuration(75).start()
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isDown = false
                    animate().scaleX(1f).scaleY(1f).setDuration(150).setInterpolator(OvershootInterpolator(1.5f)).start()
                    invalidate()
                    return true
                }
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            // Gentle downward-curving arc spanning the bottom thumb zone
            val arcR = w * 0.88f
            val arcCx = w / 2f
            val arcCy = h - arcR - dp(15).toFloat()
            rect.set(arcCx - arcR, arcCy - arcR, arcCx + arcR, arcCy + arcR)

            val strokeH = min(dp(28).toFloat(), h * 0.66f)
            // Layer 1: Wide bioluminescent emerald outer aura
            glowPaint.color = Color.argb(if (isDown) 125 else 72, 20, 241, 149)
            glowPaint.strokeWidth = strokeH + dp(14).toFloat()
            canvas.drawArc(rect, 56f, 68f, false, glowPaint)
            // Layer 2: Tight electric inner halo
            glowPaint.color = Color.argb(if (isDown) 185 else 130, 20, 241, 149)
            glowPaint.strokeWidth = strokeH + dp(6).toFloat()
            canvas.drawArc(rect, 56f, 68f, false, glowPaint)

            pillPaint.strokeWidth = strokeH
            pillPaint.shader = LinearGradient(
                w * 0.15f, 0f, w * 0.85f, 0f,
                Color.parseColor("#00D67D"),
                Color.parseColor("#14F195"),
                Shader.TileMode.CLAMP
            )
            canvas.drawArc(rect, 56f, 68f, false, pillPaint)
            pillPaint.shader = null
            // Subtle glossy top white glass highlight along the curved button edge
            glowPaint.color = Color.argb(135, 255, 255, 255)
            glowPaint.strokeWidth = dp(2).toFloat()
            val glintRect = RectF(rect.left + dp(11), rect.top + dp(11), rect.right - dp(11), rect.bottom - dp(11))
            canvas.drawArc(glintRect, 62f, 56f, false, glowPaint)

            // Upright curved text along bottom arc (counter-clockwise 124° -> 56°)
            textPath.reset()
            textPath.addArc(rect, 124f, -68f)
            textPaint.textSize = dp(11.5f).toFloat()
            canvas.drawTextOnPath(labelText, textPath, 0f, dp(4).toFloat(), textPaint)
        }
    }

    /**
     * Echter RUNDER konkaver Rauchglas-Scrub-Dial für Gewicht (40 kg) & Wdh. (10 Wdh.) — 1:1 wie 1799961b.jpeg!
     * - Perfekte Kreisform mit tiefem #060910 Radial-Shading, oberem Glasglanz & gekrümmter Tick-Skala unten
     * - Finger links/rechts ziehen = stufenloses Scrubbing mit Haptik-Tick | Tipp links/rechts = −/+ | Tipp Mitte = Zahlenstrahl
     */
    inner class ConcaveScrubDialView(
        context: Context,
        private val valueText: String,
        private val unitText: String,
        private val isFocused: Boolean,
        private val accentHex: String,
        private val onStep: (Int) -> Unit,
        private val onCenterTap: () -> Unit
    ) : View(context) {
        private var lastScrubX = 0f
        private var didScrub = false
        private var isDown = false

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND }
        private val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            fontFeatureSettings = "tnum"
        }
        private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val sheenRect = RectF()

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastScrubX = event.x
                    didScrub = false
                    isDown = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    animate().scaleX(0.94f).scaleY(0.94f).setDuration(75).start()
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = event.x - lastScrubX
                    val stepThreshold = dp(16).toFloat()
                    if (abs(delta) >= stepThreshold) {
                        val dir = if (delta > 0) 1 else -1
                        lastScrubX = event.x
                        didScrub = true
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onStep(dir)
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isDown = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    animate().scaleX(1f).scaleY(1f).setDuration(145).setInterpolator(OvershootInterpolator(1.6f)).start()
                    if (event.actionMasked == MotionEvent.ACTION_UP && !didScrub) {
                        val w = width.toFloat().coerceAtLeast(1f)
                        when {
                            event.x < w * 0.28f -> { triggerVibration(16); onStep(-1) }
                            event.x > w * 0.72f -> { triggerVibration(16); onStep(1) }
                            else -> { triggerVibration(20); onCenterTap() }
                        }
                    }
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = (min(w, h) / 2f) - dp(3.5f).toFloat()
            val acc = Color.parseColor(accentHex)

            // 1. Deep Smoked-Sapphire Concave Radial Gradient
            fillPaint.shader = RadialGradient(
                cx, cy - r * 0.22f, r * 1.15f,
                Color.parseColor("#182132"),
                Color.parseColor("#070A11"),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, fillPaint)
            fillPaint.shader = null

            // 2. Subtle Top Specular Glass Crescent Sheen
            sheenPaint.shader = LinearGradient(
                cx, cy - r, cx, cy - r * 0.1f,
                Color.argb(36, 255, 255, 255),
                Color.argb(0, 255, 255, 255),
                Shader.TileMode.CLAMP
            )
            sheenRect.set(cx - r * 0.82f, cy - r * 0.88f, cx + r * 0.82f, cy + r * 0.15f)
            canvas.drawOval(sheenRect, sheenPaint)
            sheenPaint.shader = null

            // 3. 3-Layer Vivid Neon Halo + Hot-Core Rim + Top Specular White Glint
            if (isFocused || isDown) {
                borderPaint.color = Color.argb(if (isDown) 125 else 68, Color.red(acc), Color.green(acc), Color.blue(acc))
                borderPaint.strokeWidth = dp(9).toFloat()
                canvas.drawCircle(cx, cy, r, borderPaint)
                borderPaint.color = Color.argb(if (isDown) 195 else 140, Color.red(acc), Color.green(acc), Color.blue(acc))
                borderPaint.strokeWidth = dp(4.5f).toFloat()
                canvas.drawCircle(cx, cy, r, borderPaint)
            }
            borderPaint.color = if (isFocused) acc else Color.parseColor("#64748B")
            borderPaint.strokeWidth = if (isFocused) dp(2.2f).toFloat() else dp(1.5f).toFloat()
            canvas.drawCircle(cx, cy, r, borderPaint)
            borderPaint.color = Color.argb(if (isFocused) 185 else 90, 255, 255, 255)
            borderPaint.strokeWidth = dp(1).toFloat()
            canvas.drawArc(RectF(cx - r + 1f, cy - r + 1f, cx + r - 1f, cy + r - 1f), 215f, 110f, false, borderPaint)

            // 4. Curved Precision Micro-Tick Scale along lower inner circular rim (40° to 140°)
            tickPaint.color = if (isFocused) Color.argb(170, Color.red(acc), Color.green(acc), Color.blue(acc)) else Color.parseColor("#475569")
            val rTickOut = r - dp(3).toFloat()
            for (deg in 42..138 step 8) {
                val rad = Math.toRadians(deg.toDouble())
                val len = if (deg == 90) dp(5).toFloat() else dp(3).toFloat()
                val rTickIn = rTickOut - len
                canvas.drawLine(
                    cx + (rTickIn * cos(rad)).toFloat(), cy + (rTickIn * sin(rad)).toFloat(),
                    cx + (rTickOut * cos(rad)).toFloat(), cy + (rTickOut * sin(rad)).toFloat(),
                    tickPaint
                )
            }

            // 5. Flanking − / + Indicators (radius-proportional for 40mm–47mm)
            subPaint.textSize = (r * 0.34f).coerceAtLeast(dp(10).toFloat())
            subPaint.color = if (isFocused) acc else Color.parseColor("#94A3B8")
            canvas.drawText("−", cx - r * 0.68f, cy + r * 0.11f, subPaint)
            canvas.drawText("+", cx + r * 0.68f, cy + r * 0.11f, subPaint)

            // 6. Monumental Tabular Value + Unit (radius-proportional, never clips rim)
            valPaint.textSize = (r * 0.54f).coerceAtLeast(dp(14).toFloat())
            canvas.drawText(valueText, cx, cy + r * 0.12f, valPaint)
            subPaint.textSize = (r * 0.25f).coerceAtLeast(dp(8).toFloat())
            subPaint.color = Color.parseColor("#94A3B8")
            canvas.drawText(unitText, cx, cy + r * 0.45f, subPaint)
        }
    }

    /**
     * Juwelen-artiges 6-Achsen-Radar für Screen 2 (360° LVL-Cockpit)
     */
    inner class JewelHexRadarView(
        context: Context,
        private val axes: FloatArray
    ) : View(context) {
        private val labels = arrayOf("STR", "ATH", "END", "MOB", "REC", "CON")
        private var animProgress = 0.25f

        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#24334C"); strokeWidth = 1.5f }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#00E5FF"); strokeWidth = 2.6f }
        private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.parseColor("#14F195") }
        private val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CBD5E1"); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }

        init {
            ValueAnimator.ofFloat(0.25f, 1.0f).apply {
                duration = 380L
                interpolator = OvershootInterpolator(1.2f)
                addUpdateListener { animProgress = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val s = dp(86)
            setMeasuredDimension(s, s)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val maxR = min(cx, cy) - dp(12)
            lblPaint.textSize = dp(7).toFloat()

            for (sc in floatArrayOf(0.5f, 1.0f)) {
                val p = Path()
                for (i in 0 until 6) {
                    val a = Math.toRadians((i * 60 - 90).toDouble())
                    val x = cx + (maxR * sc * cos(a)).toFloat()
                    val y = cy + (maxR * sc * sin(a)).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                canvas.drawPath(p, gridPaint)
            }

            fillPaint.shader = LinearGradient(cx - maxR, cy - maxR, cx + maxR, cy + maxR,
                Color.parseColor("#5500D4FF"), Color.parseColor("#5510B981"), Shader.TileMode.CLAMP)

            val dataPath = Path()
            for (i in 0 until 6) {
                val a = Math.toRadians((i * 60 - 90).toDouble())
                val norm = ((axes.getOrElse(i) { 65f } / 100f) * animProgress).coerceIn(0.15f, 1f)
                val dx = cx + (maxR * norm * cos(a)).toFloat()
                val dy = cy + (maxR * norm * sin(a)).toFloat()
                if (i == 0) dataPath.moveTo(dx, dy) else dataPath.lineTo(dx, dy)

                val lx = cx + ((maxR + dp(7)) * cos(a)).toFloat()
                val ly = cy + ((maxR + dp(7)) * sin(a)).toFloat() + dp(2)
                canvas.drawText(labels[i], lx, ly, lblPaint)
            }
            dataPath.close()
            canvas.drawPath(dataPath, fillPaint)
            canvas.drawPath(dataPath, strokePaint)

            for (i in 0 until 6) {
                val a = Math.toRadians((i * 60 - 90).toDouble())
                val norm = ((axes.getOrElse(i) { 65f } / 100f) * animProgress).coerceIn(0.15f, 1f)
                canvas.drawCircle(cx + (maxR * norm * cos(a)).toFloat(), cy + (maxR * norm * sin(a)).toFloat(), dp(2).toFloat(), nodePaint)
            }
        }
    }

    /**
     * 60-fps Finger-Follow-Swipe Container mit Tiefen-Skalierung & Feder-Snap
     */
    inner class KineticSwipeFrameLayout(context: Context) : FrameLayout(context) {
        private var downX = 0f
        private var downY = 0f
        private var swipingHoriz = false

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (showHomeHub || showPairingScreen || inlineRulerMode != "none" || restSecondsLeft > 0 || showWorkoutCompleteOverlay || hrRecoverySecondsLeft > 0 || showWodOverlay) {
                return false
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; swipingHoriz = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (abs(dx) > dp(34) && abs(dx) > abs(dy) * 1.55f) {
                        swipingHoriz = true
                        return true
                    }
                }
            }
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            val child = if (childCount > 0) getChildAt(0) else null
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (swipingHoriz && child != null) {
                        val dx = ev.x - downX
                        val frac = (abs(dx) / width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        child.translationX = dx * 0.65f
                        val sc = 1f - (frac * 0.06f)
                        child.scaleX = sc; child.scaleY = sc
                        child.alpha = 1f - (frac * 0.25f)
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dx = ev.x - downX
                    if (swipingHoriz && abs(dx) > dp(46) && ev.actionMasked == MotionEvent.ACTION_UP) {
                        triggerVibration(18)
                        val goNext = (dx < 0)
                        activePage = if (goNext) (activePage + 1) % totalPages else (activePage - 1 + totalPages) % totalPages
                        renderCurrentScreen(slideFromDir = if (goNext) 1 else -1)
                        swipingHoriz = false
                        return true
                    } else if (child != null) {
                        child.animate().translationX(0f).scaleX(1f).scaleY(1f).alpha(1f)
                            .setDuration(200).setInterpolator(OvershootInterpolator(1.3f)).start()
                    }
                    swipingHoriz = false
                }
            }
            return swipingHoriz || super.onTouchEvent(ev)
        }
    }

    // =========================================================================
    // STATE VARIABLES (v38.3 MASTER SPECIFICATION)
    // =========================================================================
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var rootFrame: KineticSwipeFrameLayout
    private var sparkOverlay: KineticSparkOverlayView? = null

    private var showPairingScreen = false
    private var showHomeHub = true
    // 4 Fokussierte Zero-Clutter Decks (v38.5 Play-Beta):
    // 0=Satz-Cockpit | 1=Wandern & Outdoor-GPS | 2=Ernährung & Einkauf (2-Tab) | 3=360° LVL-Cockpit
    private var activePage = 0
    private val totalPages = 4
    private var showWodOverlay = false
    private var nutritionTabIdx = 0 // 0=Mahlzeiten, 1=Einkauf
    private var showWorkoutCompleteOverlay = false
    private var workoutFeelingTag = "Top"

    // v38.5 Smartphone 1:1 Live-Fokus Felder (ad, rest, ae, as, run, rst)
    private var phoneRestDay = false
    private var manualRestDayOverride = false
    private var phoneWorkoutRunning = false
    private var phoneRestEndMs = 0L

    // Workout State
    private var inlineRulerMode = "none"
    private var focusedField = "kg"
    private var activeEnv = "gym" // gym | homegym | bodyweight | calisthenics
    private var weightStep = 2.5f
    private var activeSetType = "N" // N | W | D | F
    private var currentRir = 2
    private var currentDayIdx = 0
    private var currentExIdx = 0
    private var currentSetIdx = 1
    private var unilateralPhaseRight = false
    private var todayMovedVolumeKg = 0
    private var readinessMode = 0 // 0=100%, 1=-5%, 2=-15%
    private var seatPinsMap = mutableMapOf<String, String>()

    // Undo
    private var canUndoLastSet = false
    private var undoDayIdx = 0
    private var undoExIdx = 0
    private var undoSetIdx = 1
    private var undoKg = 40.0f
    private var undoReps = 10
    private var showUndoBannerUntilMs = 0L

    private var liveKg = 40.0f
    private var liveReps = 10

    // Rest Timer
    private var restTimer: CountDownTimer? = null
    private var restSecondsLeft = 0
    private var restTotalSeconds = 90
    private var restEndTimestampMs = 0L
    private var hrRecoveryNotifiedThisRest = false
    private val hrRecoveryThresholdBpm = 122

    private var workoutRingView: HyperArcRingView? = null
    private var restRingView: HyperArcRingView? = null
    private var restCountdownTv: TextView? = null
    private var restHrBadgeTv: TextView? = null
    private var wodRingView: HyperArcRingView? = null
    private var wodCountdownTv: TextView? = null
    private var cardioLiveTv: TextView? = null
    private var cardioMetaTv: TextView? = null
    private var cardioRunWalkTv: TextView? = null
    private var hrRecCountdownTv: TextView? = null
    private var hrRecDropTv: TextView? = null

    // Nutrition & Macros (v38.3: k, ek, p, tc, tf, ep, ec, ef, tw)
    private var targetKcal = 2400
    private var eatenKcalToday = 1150
    private var targetProt = 160
    private var targetCarbs = 260
    private var targetFat = 75
    private var eatenProt = 82
    private var eatenCarbs = 120
    private var eatenFat = 34
    private var targetWaterL = 3.0f
    private var manualSnackDeltaKcal = 0
    private var activePartnerSlot = "p1"

    // 360° LVL-Cockpit (v38.3: lv, rk, xpPct, st, fl, rad)
    private var lvlOverall = 24
    private var lvlRankCode = "B"
    private var lvlXpPct = 64
    private var lvlStreakDays = 5
    private var floorsToday = 0
    private var lvlAcwr = 1.08f
    private var radarAxes = floatArrayOf(72f, 64f, 58f, 41f, 86f, 79f)
    private val questIds = arrayOf("q_water", "q_protein", "q_workout")
    private val questTitles = arrayOf("Wasser-Ziel", "Protein-Anker", "Training / 8k")
    private val questDone = booleanArrayOf(false, false, false)

    // Screen 2: WOD / Intervall-Timer (Alle 5 v38.3 Presets!)
    private val wodPresets = listOf(
        WodPreset("boxsack", "🥊 Box-Runden", 180, 60, 4, 9.0, 8),
        WodPreset("seilsprung", "🪢 Seilsprung", 60, 30, 8, 11.0, 8),
        WodPreset("hyrox", "🔥 Tabata 20/10", 20, 10, 8, 10.5, 9),
        WodPreset("fitnesskurs", "⚡ HIIT 40/20", 40, 20, 10, 9.5, 8),
        WodPreset("fitnesskurs", "⏱ EMOM 60s", 60, 0, 10, 8.5, 7)
    )
    private var wodPresetIdx = 0
    private var wodRunning = false
    private var wodIsWorkPhase = true
    private var wodRound = 1
    private var wodSecLeft = 180
    private var wodElapsedTotalSec = 0
    private var wodStartMs = 0L
    private var wodTimer: CountDownTimer? = null

    // Screen 3: Alle 19 Sportprofile (v38.3 Vollumfang!)
    private val all19SportProfiles = listOf(
        SportProfile("wandern", "🥾 Wandern", true, 1.0f, 6.5, 6, hikingElevBonus = true),
        SportProfile("laufen", "🏃 Laufen", true, 1.0f, 9.8, 7),
        SportProfile("trailrunning", "⛰️ Trailrunning", true, 1.0f, 10.5, 8, hikingElevBonus = true),
        SportProfile("spazieren", "🚶 Spazieren", true, 1.0f, 3.8, 3),
        SportProfile("nordic_walking", "🥢 Nordic Walk", true, 1.0f, 5.2, 5),
        SportProfile("rad_outdoor", "🚴 Rad Outdoor", true, 5.0f, 8.0, 6),
        SportProfile("spinning", "🚲 Spinning", false, 5.0f, 8.5, 8),
        SportProfile("schwimmen", "🏊 Schwimmen", false, 1.0f, 8.3, 7),
        SportProfile("rudern", "🚣 Rudern", false, 1.0f, 7.5, 7),
        SportProfile("crosstrainer", "⚙️ Crosstrainer", false, 1.0f, 6.8, 6),
        SportProfile("treppen", "🪜 Treppen", false, 1.0f, 8.8, 8, hikingElevBonus = true),
        SportProfile("inlineskaten", "🛼 Inlineskaten", true, 1.0f, 7.2, 6),
        SportProfile("fussball", "⚽ Fußball", true, 1.0f, 7.8, 7),
        SportProfile("punktspiel", "🏆 Punktspiel", true, 1.0f, 9.5, 9),
        SportProfile("boxsack", "🥊 Boxsack", false, 1.0f, 9.0, 8),
        SportProfile("seilsprung", "🪢 Seilsprung", false, 1.0f, 11.0, 8),
        SportProfile("hyrox", "⚡ Hyrox / WOD", false, 1.0f, 9.8, 9),
        SportProfile("fitnesskurs", "🏋️ Fitnesskurs", false, 1.0f, 6.8, 7),
        SportProfile("yoga", "🧘 Yoga", false, 1.0f, 3.0, 4)
    )
    private var selectedSportIdx = 0 // Default: Wandern

    // Cardio Sensors, Barometer, HR-Zones, Pulswarner, Run/Walk, Auto-Pause, Auto-Lap, HR-Recovery
    private var sensorManager: SensorManager? = null
    private var heartRateSensor: Sensor? = null
    private var pressureSensor: Sensor? = null
    private var stepDetectorSensor: Sensor? = null
    private var locationManager: LocationManager? = null

    private var cardioRunning = false
    private var cardioPausedManual = false
    private var cardioAutoPaused = false
    private var cardioAutoStartedFlag = false
    private var cardioStartMs = 0L
    private var cardioLastMoveMs = 0L
    private var cardioDurationSec = 0
    private var cardioMovingSec = 0
    private var cardioDistKm = 0.0f
    private var lastGpsLocation: Location? = null
    private var lastPolyLocation: Location? = null
    private var cardioTimer: CountDownTimer? = null

    // Barometer & Altitude
    private var smoothedAltM: Float? = null
    private var sessionMinAltM = Float.MAX_VALUE
    private var sessionMaxAltM = -Float.MAX_VALUE
    private var sessionElevGainM = 0.0f
    private var sessionElevLossM = 0.0f
    private var lastBaroFloorRefM: Float? = null
    private var dailyBaroAscentM = 0.0f

    // HR Telemetry & Coaching
    private var athleteAge = 36
    private var restingBpm = 0 // 0 = Tanaka; >0 = Karvonen
    private var hrAlertMode = 0 // 0=AUS, 1=Z2, 2=Z3, 3=88% HFmax
    private var lastHrAlertMs = 0L
    private var runWalkMode = 0 // 0=AUS, 1=2m/1m, 2=3m/1m
    private var lastRunWalkPhaseRun = true
    private var liveBpm = 112
    private var bpmSum = 0L
    private var bpmSamples = 0
    private var sessionMinHr = 999
    private var sessionMaxHr = 0
    private val hrZonesSec = IntArray(5)
    private val hrSeries = mutableListOf<Pair<Int, Int>>()
    private val altSeries = mutableListOf<Pair<Int, Int>>()
    private val polyPoints = mutableListOf<Pair<Double, Double>>()
    private var lastTelemetrySampleSec = -10

    // Auto-Lap Splits & Drift
    private var nextLapTargetKm = 1.0f
    private var lapIndex = 1
    private var lapStartSec = 0
    private var lapStartDistKm = 0f
    private var lapHrSum = 0L
    private var lapHrCnt = 0
    private var lapStartElevGain = 0f
    private var bestPaceSecKm = Int.MAX_VALUE
    private val splitsList = mutableListOf<JSONObject>()

    // 1-Minuten-HR-Recovery nach Trainingsende
    private var hrRecoveryTimer: CountDownTimer? = null
    private var hrRecoverySecondsLeft = 0
    private var hrAtSessionStop = 0
    private var hrRecoveryDropBpm = 0
    private var pendingCardioEndMs = 0L

    // Live-Sync & 3.5s Scroll-Lock-Guard
    private val syncHandler = Handler(Looper.getMainLooper())
    private var isSyncInProgress = false
    private var lastCloudSyncOk = true
    private var lastTouchTimestampMs = 0L
    private var lastCloudDataSignature = ""

    private val autoSyncRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                val idleMs = System.currentTimeMillis() - lastTouchTimestampMs
                if (idleMs > 3500L && WearOfflineSyncQueue.isPaired(this@WearMainActivity)) {
                    val needsInitial = !WearOfflineSyncQueue.hasRealCloudData(this@WearMainActivity)
                    triggerBackgroundCloudPull(silent = true, forceFull = needsInitial)
                }
                val nextDelay = if (phoneWorkoutRunning || (!showHomeHub && activePage == 0)) 4000L else 6000L
                syncHandler.postDelayed(this, nextDelay)
            }
        }
    }

    private var trainingDays = mutableListOf(
        "Tag 1 - Push" to mutableListOf(
            WatchExercise("ex_0_0", "Schrägbankdrücken", 3, 10, 40.0f, "W1: 37,5×10"),
            WatchExercise("ex_0_1", "Bankdrücken", 3, 10, 80.0f, "W1: 77,5×10"),
            WatchExercise("ex_0_2", "Seitheben", 3, 12, 12.5f, "W1: 12,5×12"),
            WatchExercise("ex_0_3", "Trizepsdrücken", 3, 12, 25.0f, "W1: 25×12")
        ),
        "Tag 2 - Pull" to mutableListOf(
            WatchExercise("ex_1_0", "Latzug breit", 3, 10, 65.0f, "W1: 65×10"),
            WatchExercise("ex_1_1", "Rudern am Kabel", 3, 10, 70.0f, "W1: 67,5×10"),
            WatchExercise("ex_1_2", "SZ-Curls", 3, 12, 30.0f, "W1: 30×12")
        ),
        "Tag 3 - Beine & Core" to mutableListOf(
            WatchExercise("ex_2_0", "Kniebeugen", 3, 10, 90.0f, "W1: 87,5×10"),
            WatchExercise("ex_2_1", "Bulgarian Split Squats", 3, 10, 20.0f, "W1: 20×10", unilateral = true),
            WatchExercise("ex_2_2", "Ab Wheel Rollout", 3, 15, 0.0f, "BW×15")
        )
    )

    private val dailyMeals = mutableListOf(
        WatchMeal("Frühstück", "High-Protein Porridge", 590, false),
        WatchMeal("Mittag", "Hähnchen-Reis-Bowl", 740, false),
        WatchMeal("Snack", "Skyr & Beeren", 390, false),
        WatchMeal("Abend", "Ofen-Lachs & Kartoffeln", 680, false)
    )

    private val shoppingItems = mutableListOf(
        WatchShopItem(0, "1,2 kg Hähnchenbrust", false),
        WatchShopItem(1, "1 kg Skyr Natur", false),
        WatchShopItem(2, "500 g Haferflocken", false),
        WatchShopItem(3, "800 g Basmatireis", false)
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lastTouchTimestampMs = System.currentTimeMillis()

        prefs = getSharedPreferences(WearOfflineSyncQueue.PREFS_NAME, Context.MODE_PRIVATE)
        checkAndPerformLocalMidnightReset()
        loadPersistedWatchState()

        val skippedDemo = prefs.getBoolean("pairing_skipped_demo", false)
        showPairingScreen = (!WearOfflineSyncQueue.isPaired(this) && !skippedDemo)

        val nowMs = System.currentTimeMillis()
        val lastRestStart = prefs.getLong("last_rest_start_ms", 0L)
        val restTarget = prefs.getInt("rest_target_sec", 90)
        val localEnd = if (lastRestStart > 0L) lastRestStart + restTarget * 1000L else 0L
        val effEnd = maxOf(localEnd, phoneRestEndMs)
        val remRest = ((effEnd - nowMs) / 1000L).toInt()
        if (remRest in 3..300 || phoneWorkoutRunning) {
            showHomeHub = false
            activePage = 0
        }

        handleLaunchIntentExtras(intent)

        val stageFrame = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#05070B")) }
        rootFrame = KineticSwipeFrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#05070B"))
            isFocusable = true
            isFocusableInTouchMode = true
        }
        sparkOverlay = KineticSparkOverlayView(this)
        val sapphireGlassOverlay = SapphireGlassOverlayView(this)

        stageFrame.addView(rootFrame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stageFrame.addView(sparkOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stageFrame.addView(sapphireGlassOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        setContentView(stageFrame)
        rootFrame.requestFocus()

        renderCurrentScreen(slideFromDir = 0)
        rootFrame.postDelayed({ initWatchHardwareSensorsAndPermissions() }, 320L)

        // Auto-Run-Wächter automatisch wieder aktivieren, falls vom Nutzer eingeschaltet
        if (prefs.getBoolean("auto_run_enabled", false) && !AutoRunDetectorService.isWatcherRunning) {
            AutoRunDetectorService.startWatcher(this)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (handleLaunchIntentExtras(intent)) {
            renderCurrentScreen(slideFromDir = 0)
        }
    }

    private fun handleLaunchIntentExtras(i: Intent?): Boolean {
        if (i == null) return false
        var changed = false
        val reqPage = i.getIntExtra("start_page", -1)
        if (reqPage in 0 until totalPages) {
            activePage = reqPage
            showHomeHub = false
            changed = true
        }
        if (i.getBooleanExtra("skip_home_hub", false)) {
            showHomeHub = false
            changed = true
        }
        if (i.getBooleanExtra("from_rest_alarm", false)) {
            stopRestCountdown(silent = true)
            showHomeHub = false
            activePage = 0
            changed = true
        }
        val presetSp = i.getStringExtra("preset_sport_id")
        if (!presetSp.isNullOrEmpty()) {
            val idx = all19SportProfiles.indexOfFirst { it.id == presetSp }
            if (idx >= 0) {
                selectedSportIdx = idx
                prefs.edit().putString("cardio_sport_id", all19SportProfiles[idx].id).putString("cardio_sport_name", all19SportProfiles[idx].label).apply()
            }
            changed = true
        }
        if (i.getBooleanExtra("auto_run_handover", false) && AutoRunDetectorService.isAutoRunActive) {
            adoptRunningAutoRunFromService()
            showHomeHub = false
            activePage = 1
            changed = true
        }
        return changed
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        lastTouchTimestampMs = System.currentTimeMillis()
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent?): Boolean {
        if (ev != null && ev.action == MotionEvent.ACTION_SCROLL &&
            ev.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
        ) {
            lastTouchTimestampMs = System.currentTimeMillis()
            val delta = -ev.getAxisValue(MotionEvent.AXIS_SCROLL)
            val dir = if (delta > 0) 1 else -1
            rootFrame.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

            if (!showHomeHub && !showPairingScreen && activePage == 0 && restSecondsLeft <= 0 && !showWorkoutCompleteOverlay) {
                if (focusedField == "reps") {
                    val isTimed = isIsometricOrTimedExercise(trainingDays[currentDayIdx].second[currentExIdx].name)
                    stepReps(if (isTimed) dir * 5 else dir)
                } else {
                    stepWeight(dir * weightStep)
                }
                return true
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        lastTouchTimestampMs = System.currentTimeMillis()
        checkAndPerformLocalMidnightReset()
        loadPersistedWatchState()
        if (restSecondsLeft > 0 && System.currentTimeMillis() >= restEndTimestampMs) {
            restSecondsLeft = 0
        }
        renderCurrentScreen(slideFromDir = 0)
        syncHandler.removeCallbacks(autoSyncRunnable)
        syncHandler.postDelayed(autoSyncRunnable, 1200L)
    }

    override fun onPause() {
        super.onPause()
        syncHandler.removeCallbacks(autoSyncRunnable)
        saveWatchStateAndRefreshAll()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            inlineRulerMode != "none" -> { inlineRulerMode = "none"; renderCurrentScreen() }
            showWodOverlay -> { showWodOverlay = false; renderCurrentScreen() }
            hrRecoverySecondsLeft > 0 -> { finishHrRecoveryAndOpenSaveDialog() }
            restSecondsLeft > 0 -> stopRestCountdown(silent = false)
            showWorkoutCompleteOverlay -> { showWorkoutCompleteOverlay = false; renderCurrentScreen() }
            !showHomeHub && !showPairingScreen -> { showHomeHub = true; renderCurrentScreen() }
            else -> super.onBackPressed()
        }
    }

    private fun navigateFromHomeHubToPage(pageIdx: Int) {
        activePage = pageIdx.coerceIn(0, totalPages - 1)
        showHomeHub = false
        renderCurrentScreen(slideFromDir = 0, zoomEntrance = true)
    }

    // =========================================================================
    // HAUPT-RENDERER (6 SCREENS + OVERLAYS + 60-FPS EINGANGS-ANIMATION)
    // =========================================================================
    private fun renderCurrentScreen(slideFromDir: Int = 0, zoomEntrance: Boolean = false) {
        if (!::rootFrame.isInitialized || isFinishing || isDestroyed) return
        rootFrame.removeAllViews()
        workoutRingView = null; restRingView = null; restCountdownTv = null; restHrBadgeTv = null
        wodRingView = null; wodCountdownTv = null; cardioLiveTv = null; cardioMetaTv = null
        cardioRunWalkTv = null; hrRecCountdownTv = null; hrRecDropTv = null

        val screenView: View = when {
            showPairingScreen -> buildPairingScreenView()
            showWodOverlay -> buildWodIntervalOverlayView()
            hrRecoverySecondsLeft > 0 -> buildHrRecoveryOverlayView()
            showWorkoutCompleteOverlay -> buildWorkoutCompleteOverlayView()
            !showHomeHub && activePage == 0 && restSecondsLeft > 0 -> buildAutoRestTimerOverlayView()
            showHomeHub -> SapphireQuadrantHubView(this)
            else -> when (activePage) {
                0 -> buildDeck0KineticWorkoutView()
                1 -> buildDeck1CardioOutdoorView()
                2 -> buildDeck2NutritionShopView()
                else -> buildDeck3LvlCockpitView()
            }
        }

        rootFrame.addView(screenView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        if (slideFromDir != 0) {
            screenView.translationX = slideFromDir * dp(60).toFloat()
            screenView.scaleX = 0.94f; screenView.scaleY = 0.94f; screenView.alpha = 0.65f
            screenView.animate()
                .translationX(0f).scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(220L).setInterpolator(DecelerateInterpolator(1.8f)).start()
        } else if (zoomEntrance) {
            screenView.scaleX = 0.91f; screenView.scaleY = 0.91f; screenView.alpha = 0.7f
            screenView.animate()
                .scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(210L).setInterpolator(OvershootInterpolator(1.2f)).start()
        }
    }

    // =========================================================================
    // ERST-KOPPLUNG (SECURITY-HARDENED — 0 HARDCODED KEYS!)
    // =========================================================================
    private fun buildPairingScreenView(): View {
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; setBackgroundColor(Color.parseColor("#05070B")) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(20), dp(18), dp(20), dp(24)) }

        box.addView(TextView(this).apply { text = "RE:MK 360° v38.8"; setTextColor(Color.parseColor("#00E5FF")); textSize = spScaled(14f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD) })
        box.addView(TextView(this).apply { text = "Uhr mit App koppeln"; setTextColor(Color.WHITE); textSize = spScaled(12f); gravity = Gravity.CENTER; setPadding(0, dp(2), 0, dp(8)) })

        val nameInput = EditText(this).apply {
            hint = "Dein Name / Nickname"
            setText(WearOfflineSyncQueue.getSyncUserName(this@WearMainActivity))
            setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#64748B")); textSize = spScaled(12.5f); setSingleLine(true)
            background = roundedBg("#060910", "#334155", 14); setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val keyInput = EditText(this).apply {
            hint = "Lizenz- / Sync-Key"
            setText(WearOfflineSyncQueue.getSyncKey(this@WearMainActivity))
            setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#64748B")); textSize = spScaled(12.5f); setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            background = roundedBg("#060910", "#00E5FF", 14); setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        box.addView(nameInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        box.addView(keyInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        box.addView(buildGlassPillBtn("🔗 Verbinden & Force-Sync", "#FF6B00", "#05070B", 12f) {
            val k = keyInput.text.toString().trim()
            val n = nameInput.text.toString().trim()
            if (k.isEmpty()) { Toast.makeText(this, "Bitte Lizenz-Key eingeben", Toast.LENGTH_SHORT).show(); return@buildGlassPillBtn }
            WearOfflineSyncQueue.savePairingCredentials(this, n, k)
            showPairingScreen = false; showHomeHub = true
            renderCurrentScreen(zoomEntrance = true)
            triggerBackgroundCloudPull(silent = false, forceFull = true)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).apply { bottomMargin = dp(6) })

        box.addView(buildGlassPillBtn("▶ Lokal testen", "#060910", "#94A3B8", 11f, borderHex = "#334155") {
            prefs.edit().putBoolean("pairing_skipped_demo", true).apply()
            showPairingScreen = false; showHomeHub = true; renderCurrentScreen(zoomEntrance = true)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)))

        scroll.addView(box)
        return scroll
    }

    // =========================================================================
    // DECK 0: ZERO-CLUTTER 0-SCROLL SATZ-COCKPIT (1:1 HANDY-SYNC + PLAN MODAL)
    // =========================================================================
    @SuppressLint("ClickableViewAccessibility")
    private fun buildDeck0KineticWorkoutView(): View {
        val dayPair = trainingDays[currentDayIdx]
        val exList = dayPair.second
        val curEx = exList[currentExIdx.coerceIn(0, (exList.size - 1).coerceAtLeast(0))]
        val isTimedEx = isIsometricOrTimedExercise(curEx.name)

        detectEnvironmentFromDayTitle(dayPair.first)
        val (sanKg, sanReps) = sanitizeExerciseWeightAndReps(curEx.name, liveKg, liveReps)
        liveKg = sanKg; liveReps = sanReps; curEx.kg = sanKg; curEx.targetReps = sanReps

        val wrapper = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#05070B")) }

        val doneTotal = exList.sumOf { it.doneSets }
        val targetTotal = exList.sumOf { it.sets }.coerceAtLeast(1)
        val restDayBannerActive = (phoneRestDay && !manualRestDayOverride)
        workoutRingView = HyperArcRingView(
            this, (doneTotal.toFloat() / targetTotal.toFloat()).coerceIn(0.18f, 1f),
            if (restDayBannerActive) "#00E5FF" else "#FF6B00",
            if (restDayBannerActive) "#14F195" else "#FB923C", 138f, 264f, true
        )
        wrapper.addView(workoutRingView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val pendingCnt = WearOfflineSyncQueue.getPendingCount(this)
        val topTag = when {
            !WearOfflineSyncQueue.isPaired(this) -> "○ LOKAL"
            pendingCnt > 0 -> "⚡$pendingCnt"
            phoneWorkoutRunning -> "● HANDY-SYNC"
            lastCloudSyncOk -> "● LIVE"
            else -> "○ OFF"
        }
        wrapper.addView(
            CurvedTopStatusArcView(this, "$topTag  •  ❤️ $liveBpm", if (phoneWorkoutRunning) "#14F195" else "#CBD5E1") {
                showHomeHub = true; renderCurrentScreen(zoomEntrance = true)
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(14), dp(24), dp(14), dp(6)) }

        // Optionaler kompakter Ruhetag-Hinweis (rest == 1) mit 1-Tap-Tageswechsel!
        if (restDayBannerActive) {
            val restChip = buildGlassPillBtn("🌙 Ruhetag • Tageswechsel ⟳", "#091822", "#00E5FF", 9.5f, borderHex = "#00E5FF") {
                manualRestDayOverride = true
                prefs.edit().putBoolean("manual_rest_override", true).apply()
                RemkTileHelper.requestAllTilesRefresh(this)
                RemkComplicationService.requestUpdateAll(this)
                openPlanAndToolsModal()
            }
            container.addView(restChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(24)).apply { bottomMargin = dp(2) })
        }

        // Übungs-Titel (< Schrägbankdrücken >) + Doppeltipp = Blitz-Abhaken
        val doubleTapDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean { workoutRingView?.animatePulse(); completeCurrentSet(); return true }
        })
        val exRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        exRow.addView(TextView(this).apply {
            text = "‹"; setTextColor(Color.parseColor("#FF6B00")); textSize = spScaled(19f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
            setOnClickListener { triggerVibration(16); switchExerciseSafely(currentExIdx - 1) }
        }, LinearLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.WRAP_CONTENT))
        val uniBadge = if (curEx.unilateral) (if (unilateralPhaseRight) " (R)" else " (L)") else ""
        exRow.addView(TextView(this).apply {
            text = "${curEx.name}$uniBadge"
            setTextColor(Color.WHITE); textSize = spScaled(13f); setSingleLine(true); ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
            setOnTouchListener { _, ev -> doubleTapDetector.onTouchEvent(ev); false }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        exRow.addView(TextView(this).apply {
            text = "›"; setTextColor(Color.parseColor("#FF6B00")); textSize = spScaled(19f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
            setOnClickListener { triggerVibration(16); switchExerciseSafely(currentExIdx + 1) }
        }, LinearLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.WRAP_CONTENT))
        container.addView(exRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Ein einziger sauberer Chip "Satz 1/3 · Plan ▾" (öffnet T1-T6, Readiness, Besetzt, N/W/D/F, RIR & WOD!)
        val pin = lookupSeatPin(curEx.name)
        val planPillTxt = if (pin.isNotEmpty()) "S$currentSetIdx/${curEx.sets} · 📌 ${pin.take(7)} ▾" else "Satz $currentSetIdx/${curEx.sets} · Plan ▾"
        container.addView(TextView(this).apply {
            text = planPillTxt
            setTextColor(Color.parseColor("#00E5FF")); textSize = spScaled(9.5f); setSingleLine(true); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
            background = roundedBg("#060910", "#22344D", 10); setPadding(dp(9), dp(2), dp(9), dp(2))
            setOnClickListener { triggerVibration(16); openPlanAndToolsModal() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })

        // 2 Runde Konkave Rauchglas-Scrub-Dials (oder Auto-Close Zahlenstrahl)
        if (inlineRulerMode == "kg") {
            container.addView(buildAutoCloseNumberLine(isKg = true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else if (inlineRulerMode == "reps") {
            container.addView(buildAutoCloseNumberLine(isKg = false), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            val dialRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            val dialSize = dp(if (restDayBannerActive) 68 else 76)
            dialRow.addView(ConcaveScrubDialView(
                this, if (liveKg <= 0f) "BW" else fmtKg(liveKg), if (liveKg <= 0f) "0 kg" else "kg",
                focusedField == "kg", "#FF6B00",
                onStep = { dir -> focusedField = "kg"; stepWeight(dir * weightStep) },
                onCenterTap = { focusedField = "kg"; inlineRulerMode = "kg"; renderCurrentScreen() }
            ), LinearLayout.LayoutParams(dialSize, dialSize).apply { rightMargin = dp(4) })
            dialRow.addView(ConcaveScrubDialView(
                this, "$liveReps", if (isTimedEx) "Sek." else "Wdh.",
                focusedField == "reps", "#38D6FF",
                onStep = { dir -> focusedField = "reps"; stepReps(if (isTimedEx) dir * 5 else dir) },
                onCenterTap = { focusedField = "reps"; inlineRulerMode = "reps"; renderCurrentScreen() }
            ), LinearLayout.LayoutParams(dialSize, dialSize).apply { leftMargin = dp(4) })
            container.addView(dialRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        // Gebogener Biolumineszenz-Emerald CTA (Long-Press = Undo!)
        val btnText = if (curEx.unilateral && !unilateralPhaseRight) "✓ LINKS ➔ RECHTS" else "✓ SATZ $currentSetIdx ABHAKEN"
        container.addView(CurvedEmeraldCtaView(
            this, btnText,
            onTap = { workoutRingView?.animatePulse(); completeCurrentSet() },
            onLongPressUndo = {
                if (canUndoLastSet) {
                    undoLastCompletedSet()
                    Toast.makeText(this@WearMainActivity, "↩ Satz rückgängig", Toast.LENGTH_SHORT).show()
                }
            }
        ), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))

        if (canUndoLastSet && System.currentTimeMillis() < showUndoBannerUntilMs) {
            container.addView(TextView(this).apply {
                text = "↩ Undo"; setTextColor(Color.parseColor("#FF6B00")); textSize = spScaled(9f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
                setOnClickListener { undoLastCompletedSet() }
            })
        } else {
            container.addView(buildBottomPageDotsStrip())
        }

        wrapper.addView(container, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return wrapper
    }

    /**
     * Sauberes 1-Tap Modal für alle Kraft-Sekundärtools (T1-T6, Readiness, Besetzt, N/W/D/F, RIR, Ort, Übungen & WOD)
     */
    private fun openPlanAndToolsModal() {
        var dlg: AlertDialog? = null
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; setBackgroundColor(Color.parseColor("#05070B")) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(14), dp(14), dp(14), dp(22)) }

        fun rebuild() {
            box.removeAllViews()
            box.addView(TextView(this).apply { text = "PLAN & TOOLS"; setTextColor(Color.parseColor("#FF6B00")); textSize = spScaled(11.5f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(5)) })

            // T1-T6 Tag-Switcher
            val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            val dayCnt = min(trainingDays.size, 6)
            for (i in 0 until dayCnt) {
                val sel = (i == currentDayIdx)
                dayRow.addView(buildGlassPillBtn("T${i + 1}", if (sel) "#FF6B00" else "#060910", if (sel) "#05070B" else "#94A3B8", 10.5f, borderHex = if (sel) "#FF6B00" else "#26344D") {
                    manualRestDayOverride = true; prefs.edit().putBoolean("manual_rest_override", true).apply()
                    currentDayIdx = i; switchExerciseSafely(0); rebuild()
                }, LinearLayout.LayoutParams(0, dp(28), 1f).apply { setMargins(dp(1), 0, dp(1), 0) })
            }
            box.addView(dayRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })

            // Readiness 100% / -5% / -15%
            val readRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for ((m, lbl, col) in listOf(Triple(0, "100%", "#14F195"), Triple(1, "-5%", "#FFB020"), Triple(2, "-15%", "#EF4444"))) {
                val sel = (readinessMode == m)
                readRow.addView(buildGlassPillBtn(lbl, if (sel) col else "#060910", if (sel) "#05070B" else col, 10.5f, borderHex = col) {
                    applyReadinessAutoregulation(m); rebuild()
                }, LinearLayout.LayoutParams(0, dp(28), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
            }
            box.addView(readRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })

            // Satz-Typ (N/W/D/F) & RIR
            val metaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (st in listOf("N", "W", "D", "F")) {
                val sel = (activeSetType == st)
                metaRow.addView(buildGlassPillBtn(st, if (sel) "#FF6B00" else "#060910", if (sel) "#05070B" else "#94A3B8", 10f, borderHex = if (sel) "#FF6B00" else "#26344D") {
                    activeSetType = st; rebuild(); renderCurrentScreen()
                }, LinearLayout.LayoutParams(0, dp(28), 1f).apply { setMargins(dp(1), 0, dp(1), 0) })
            }
            metaRow.addView(buildGlassPillBtn("RIR $currentRir", "#060910", "#00E5FF", 9.5f, borderHex = "#00E5FF") {
                currentRir = if (currentRir <= 0) 3 else currentRir - 1; rebuild(); renderCurrentScreen()
            }, LinearLayout.LayoutParams(0, dp(28), 1.4f).apply { leftMargin = dp(2) })
            box.addView(metaRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) })

            // Besetzt | Trainingsort | WOD-Timer
            val toolRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            toolRow.addView(buildGlassPillBtn("⏳ Besetzt", "#1A140B", "#FFB020", 10f, borderHex = "#FFB020") {
                postponeOccupiedExercise(); try { dlg?.dismiss() } catch (e: Exception) {}
            }, LinearLayout.LayoutParams(0, dp(31), 1f).apply { rightMargin = dp(2) })
            toolRow.addView(buildGlassPillBtn("📍 ${activeEnv.uppercase()}", "#060910", "#00E5FF", 10f, borderHex = "#00E5FF") {
                cycleTrainingEnvironment(); rebuild()
            }, LinearLayout.LayoutParams(0, dp(31), 1f).apply { leftMargin = dp(2) })
            box.addView(toolRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })

            box.addView(buildGlassPillBtn("🔥 WOD / Intervall-Timer", "#060910", "#FF6B00", 10.5f, borderHex = "#FF6B00") {
                try { dlg?.dismiss() } catch (e: Exception) {}
                showWodOverlay = true; renderCurrentScreen(zoomEntrance = true)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { bottomMargin = dp(6) })

            // Übungen des Tages (Satz-Gedächtnis)
            val exList = trainingDays[currentDayIdx].second
            exList.forEachIndexed { idx, ex ->
                val isCur = (idx == currentExIdx); val isDone = (ex.doneSets >= ex.sets)
                box.addView(buildGlassPillBtn(
                    "${idx + 1}. ${ex.name.take(15)} (${ex.doneSets}/${ex.sets})",
                    "#060910", if (isDone) "#14F195" else "#F8FAFC", 10.5f,
                    borderHex = if (isCur) "#FF6B00" else if (isDone) "#14F195" else "#26344D"
                ) {
                    switchExerciseSafely(idx); try { dlg?.dismiss() } catch (e: Exception) {}
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(31)).apply { bottomMargin = dp(3) })
            }
        }
        rebuild()
        scroll.addView(box)
        dlg = AlertDialog.Builder(this).setView(scroll).create()
        dlg.show()
    }

    // =========================================================================
    // DECK 1: ZERO-CLUTTER WANDERN, OUTDOOR-GPS & 19 SPORTPROFILE (+ COACH MODAL)
    // =========================================================================
    private fun buildDeck1CardioOutdoorView(): View {
        val sp = all19SportProfiles[selectedSportIdx]
        val (zLbl, zCol, _) = getHeartRateZoneInfo(liveBpm)
        val wrapper = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#05070B")) }
        wrapper.addView(HyperArcRingView(this, if (cardioRunning) ((cardioMovingSec % 60) / 60f).coerceIn(0.12f, 1f) else 0.72f, "#00E5FF", "#14F195", 138f, 264f, true), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        wrapper.addView(CurvedTopStatusArcView(this, "${sp.label}  •  $zLbl", zCol) { showHomeHub = true; renderCurrentScreen(zoomEntrance = true) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(18), dp(26), dp(18), dp(8)) }

        val mm = (cardioMovingSec / 60).toString().padStart(2, '0')
        val ss = (cardioMovingSec % 60).toString().padStart(2, '0')
        val pauseTag = when { cardioPausedManual -> " ⏸"; cardioAutoPaused -> " 🚦"; else -> "" }

        // Monumentale Hauptzahl: km (Outdoor) oder Zeit (Indoor)
        cardioLiveTv = TextView(this).apply {
            text = if (sp.isOutdoorGps) "${String.format(Locale.GERMANY, "%.2f", cardioDistKm)} km" else "$mm:$ss"
            setTextColor(Color.WHITE); textSize = spScaled(27f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
            setOnClickListener { if (!cardioRunning) open19SportPickerDialog() }
        }
        content.addView(cardioLiveTv)

        val gainI = sessionElevGainM.roundToInt()
        cardioMetaTv = TextView(this).apply {
            text = "❤️ $liveBpm$pauseTag • ⛰️ +${gainI}m • $mm:$ss"
            setTextColor(Color.parseColor(zCol)); textSize = spScaled(11f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
            setPadding(0, dp(2), 0, dp(6))
        }
        content.addView(cardioMetaTv)

        if (runWalkMode > 0 && cardioRunning) {
            cardioRunWalkTv = TextView(this).apply {
                text = formatRunWalkBanner(cardioMovingSec)
                setTextColor(Color.parseColor(if (lastRunWalkPhaseRun) "#14F195" else "#00E5FF"))
                textSize = spScaled(9.5f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
                background = roundedBg("#060910", if (lastRunWalkPhaseRun) "#14F195" else "#00E5FF", 10)
                setPadding(dp(8), dp(2), dp(8), dp(2))
            }
            content.addView(cardioRunWalkTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) })
        }

        // Genau 2 ruhige Buttons unten: ▶ START + ⚙️ Coach (bzw. ⏸ + ⏹ Stopp im Lauf!)
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        if (cardioRunning || cardioMovingSec >= 10) {
            btnRow.addView(buildGlassPillBtn(
                if (cardioPausedManual) "▶ Weiter" else "⏸ Pause",
                if (cardioPausedManual) "#14F195" else "#FF6B00", "#05070B", 12f
            ) { toggleCardioTracking() }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(3) })
            btnRow.addView(buildGlassPillBtn("⏹ Stopp", "#060910", "#EF4444", 12f, borderHex = "#EF4444") {
                stopCardioAndStartHrRecovery()
            }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { leftMargin = dp(3) })
        } else {
            btnRow.addView(buildGlassPillBtn("▶ START", "#14F195", "#05070B", 12.5f) {
                toggleCardioTracking()
            }, LinearLayout.LayoutParams(0, dp(40), 1.25f).apply { rightMargin = dp(4) })
            btnRow.addView(buildGlassPillBtn("⚙️ Coach", "#060910", "#CBD5E1", 11.5f, borderHex = "#334155") {
                openCardioCoachModal()
            }, LinearLayout.LayoutParams(0, dp(40), 0.9f).apply { leftMargin = dp(4) })
        }
        content.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4); bottomMargin = dp(4) })

        content.addView(buildBottomPageDotsStrip())
        wrapper.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return wrapper
    }

    /**
     * Sauberes 1-Tap Coach-Modal: Alle 19 Sportarten, Pulswarner, Run/Walk, Karvonen, Auto-Start, WOD & Schnell-Log
     */
    private fun openCardioCoachModal() {
        var dlg: AlertDialog? = null
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; setBackgroundColor(Color.parseColor("#05070B")) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(14), dp(14), dp(14), dp(22)) }

        fun rebuild() {
            box.removeAllViews()
            val sp = all19SportProfiles[selectedSportIdx]
            box.addView(TextView(this).apply { text = "OUTDOOR & COACH"; setTextColor(Color.parseColor("#00E5FF")); textSize = spScaled(11.5f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(6)) })

            box.addView(buildGlassPillBtn("${sp.label} (19 Sportarten) ▾", "#060910", "#38D6FF", 11f, borderHex = "#3B9EFF") {
                try { dlg?.dismiss() } catch (e: Exception) {}
                open19SportPickerDialog()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)).apply { bottomMargin = dp(4) })

            val hrLabels = arrayOf("🔔 Pulswarner: AUS", "🔔 Pulswarner: Z2", "🔔 Pulswarner: Z3", "🔔 Pulswarner: 88%")
            box.addView(buildGlassPillBtn(hrLabels[hrAlertMode], "#060910", if (hrAlertMode > 0) "#FFB020" else "#94A3B8", 10.5f, borderHex = if (hrAlertMode > 0) "#FFB020" else "#26344D") {
                hrAlertMode = (hrAlertMode + 1) % 4; prefs.edit().putInt("hr_alert_mode", hrAlertMode).apply(); rebuild(); renderCurrentScreen()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { bottomMargin = dp(4) })

            val rwLabels = arrayOf("🏃 Run/Walk: AUS", "🏃 Run/Walk: 2m/1m", "🏃 Run/Walk: 3m/1m")
            box.addView(buildGlassPillBtn(rwLabels[runWalkMode], "#060910", if (runWalkMode > 0) "#00E5FF" else "#94A3B8", 10.5f, borderHex = if (runWalkMode > 0) "#00E5FF" else "#26344D") {
                runWalkMode = (runWalkMode + 1) % 3; prefs.edit().putInt("run_walk_mode", runWalkMode).apply(); rebuild(); renderCurrentScreen()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { bottomMargin = dp(4) })

            val autoOn = prefs.getBoolean("auto_run_enabled", false)
            box.addView(buildGlassPillBtn(
                if (autoOn) "🏃 Auto-Lauf: AN (≥145 SPM)" else "🏃 Auto-Lauf: AUS",
                if (autoOn) "#0B2219" else "#060910", if (autoOn) "#14F195" else "#94A3B8", 10.5f,
                borderHex = if (autoOn) "#14F195" else "#26344D"
            ) {
                val next = !prefs.getBoolean("auto_run_enabled", false)
                prefs.edit().putBoolean("auto_run_enabled", next).apply()
                if (next) AutoRunDetectorService.startWatcher(this) else AutoRunDetectorService.stopWatcher(this)
                rebuild()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { bottomMargin = dp(4) })

            val karvLabel = if (restingBpm > 0) "❤️ Karvonen (Ruhe $restingBpm)" else "❤️ Zonen: Tanaka ($athleteAge J.)"
            box.addView(buildGlassPillBtn(karvLabel, "#060910", "#94A3B8", 10f, borderHex = "#26344D") {
                restingBpm = when (restingBpm) { 0 -> 58; 58 -> 64; 64 -> 52; else -> 0 }
                prefs.edit().putInt("resting_bpm", restingBpm).apply(); rebuild()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)).apply { bottomMargin = dp(4) })

            box.addView(buildGlassPillBtn("🔥 WOD / Intervall-Timer", "#060910", "#FF6B00", 10.5f, borderHex = "#FF6B00") {
                try { dlg?.dismiss() } catch (e: Exception) {}
                showWodOverlay = true; renderCurrentScreen(zoomEntrance = true)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { bottomMargin = dp(4) })

            box.addView(buildGlassPillBtn("⚡ Einheit schnell nachtragen", "#060910", "#14F195", 10.5f, borderHex = "#14F195") {
                try { dlg?.dismiss() } catch (e: Exception) {}
                openQuickManualCardioLogDialog(sp)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)))
        }
        rebuild()
        scroll.addView(box)
        dlg = AlertDialog.Builder(this).setView(scroll).create()
        dlg.show()
    }

    private fun open19SportPickerDialog() {
        val names = all19SportProfiles.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("19 Sportprofile")
            .setItems(names) { _, which ->
                selectedSportIdx = which
                val sp = all19SportProfiles[which]
                prefs.edit().putString("cardio_sport_id", sp.id).putString("cardio_sport_name", sp.label).apply()
                renderCurrentScreen()
            }.show()
    }

    private fun openQuickManualCardioLogDialog(sp: SportProfile) {
        val durChoices = arrayOf("20 Min.", "30 Min.", "45 Min.", "60 Min.", "90 Min.")
        val durMins = intArrayOf(20, 30, 45, 60, 90)
        AlertDialog.Builder(this)
            .setTitle("${sp.label} schnell loggen")
            .setItems(durChoices) { _, which ->
                val sec = durMins[which] * 60
                val estDist = if (sp.isOutdoorGps) (durMins[which] * 0.12f) else 0f
                openCardioConfirmDialog(sp.id, sp.label, sec, sec, estDist, sp.defaultRpe, sp.met, autoStarted = false)
            }.show()
    }

    // =========================================================================
    // DECK 2: ERNÄHRUNG & EINKAUF (2-TAB UMSCHALTER — KEIN ENDLOS-SCROLLEN!)
    // =========================================================================
    private fun buildDeck2NutritionShopView(): View {
        val wrapper = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#05070B")) }
        val openKcal = getPersonalOpenKcal()
        val eatenKcal = (targetKcal - openKcal).coerceIn(0, targetKcal)
        val drankL = prefs.getFloat("drank_liters", 0.0f)

        val ring = HyperArcRingView(this, (eatenKcal.toFloat() / targetKcal.coerceAtLeast(1000).toFloat()).coerceIn(0.08f, 1f), "#00E5FF", "#14F195", 138f, 264f, true)
        wrapper.addView(ring, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        wrapper.addView(CurvedTopStatusArcView(this, "${formatDeInt(eatenKcal)} / ${formatDeInt(targetKcal)} kcal", "#14F195") { showHomeHub = true; renderCurrentScreen(zoomEntrance = true) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS; setPadding(dp(18), dp(24), dp(18), dp(24)) }

        // 1. Sleek 2-Tab Toggle: Mahlzeiten | Einkauf (N)
        val openShop = shoppingItems.filter { !it.done }
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        tabRow.addView(buildGlassPillBtn("Mahlzeiten", if (nutritionTabIdx == 0) "#14F195" else "#060910", if (nutritionTabIdx == 0) "#05070B" else "#94A3B8", 10.5f, borderHex = if (nutritionTabIdx == 0) "#14F195" else "#26344D") {
            nutritionTabIdx = 0; renderCurrentScreen()
        }, LinearLayout.LayoutParams(0, dp(30), 1f).apply { rightMargin = dp(3) })
        tabRow.addView(buildGlassPillBtn("Einkauf (${openShop.size})", if (nutritionTabIdx == 1) "#3B9EFF" else "#060910", if (nutritionTabIdx == 1) "#05070B" else "#94A3B8", 10.5f, borderHex = if (nutritionTabIdx == 1) "#3B9EFF" else "#26344D") {
            nutritionTabIdx = 1; renderCurrentScreen()
        }, LinearLayout.LayoutParams(0, dp(30), 1f).apply { leftMargin = dp(3) })
        box.addView(tabRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })

        if (nutritionTabIdx == 0) {
            // Kompakte 1-Zeilen-Makro-Pille (EW · KH · F)
            box.addView(TextView(this).apply {
                text = "EW ${eatenProt}g  ·  KH ${eatenCarbs}g  ·  F ${eatenFat}g"
                setTextColor(Color.parseColor("#E2E8F0")); textSize = spScaled(10f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
                background = roundedBg("#060910", "#22344D", 12); setPadding(dp(8), dp(4), dp(8), dp(4))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) })

            dailyMeals.forEachIndexed { idx, meal ->
                val mBtn = buildGlassPillBtn(
                    "${if (meal.done) "✓" else "○"} ${meal.slot} · ${meal.title.take(14)}",
                    if (meal.done) "#0D261C" else "#060910", if (meal.done) "#14F195" else "#F8FAFC", 11f,
                    borderHex = if (meal.done) "#14F195" else "#26344D"
                ) { toggleMealItem(idx) }
                attachSwipeRightAction(mBtn) { toggleMealItem(idx) }
                box.addView(mBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(33)).apply { bottomMargin = dp(3) })
            }
        } else {
            if (openShop.isEmpty()) {
                box.addView(TextView(this).apply { text = "✓ Alles im Korb!"; setTextColor(Color.parseColor("#14F195")); textSize = spScaled(12.5f); gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)) })
            } else {
                for (item in openShop) {
                    val sBtn = buildGlassPillBtn("○ ${item.title}", "#060910", "#F8FAFC", 11f, borderHex = "#26344D") { checkOffShopItem(item) }
                    attachSwipeRightAction(sBtn) { checkOffShopItem(item) }
                    box.addView(sBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(33)).apply { bottomMargin = dp(3) })
                }
            }
        }

        // Direkter Wasser-CTA (+250 ml)
        val wTxt = "${String.format("%.2f", drankL).replace(".", ",")} L"
        box.addView(buildGlassPillBtn("💧 +250 ml  ·  $wTxt", "#00E5FF", "#05070B", 11.5f) {
            ring.animatePulse(); addWaterLiters(0.25f, reRender = true)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply { topMargin = dp(4); bottomMargin = dp(5) })

        // Dezente Sync- & Kopplungs-Zeile am Fußende
        val utilRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        utilRow.addView(buildGlassPillBtn(if (isSyncInProgress) "⏳..." else "🔄 Sync", "#060910", "#00E5FF", 10f, borderHex = "#00E5FF") {
            if (!WearOfflineSyncQueue.isPaired(this)) { showPairingScreen = true; renderCurrentScreen(zoomEntrance = true) }
            else triggerBackgroundCloudPull(silent = false, forceFull = true)
        }, LinearLayout.LayoutParams(0, dp(29), 1f).apply { rightMargin = dp(3) })
        utilRow.addView(buildGlassPillBtn("🔑 Konto", "#060910", "#94A3B8", 10f, borderHex = "#334155") {
            showPairingScreen = true; renderCurrentScreen(zoomEntrance = true)
        }, LinearLayout.LayoutParams(0, dp(29), 1f).apply { leftMargin = dp(3) })
        box.addView(utilRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        box.addView(buildBottomPageDotsStrip())
        scroll.addView(box)
        wrapper.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        scroll.post { scroll.scrollTo(0, 0) }
        return wrapper
    }

    // =========================================================================
    // DECK 3: 360° LVL-COCKPIT (RUHIGER 1-SCREEN-BLICK + MISSIONEN-MODAL)
    // =========================================================================
    private fun buildDeck3LvlCockpitView(): View {
        val wrapper = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#05070B")) }
        wrapper.addView(HyperArcRingView(this, (lvlXpPct / 100f).coerceIn(0.14f, 1f), "#00E5FF", "#14F195", 138f, 264f, true), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        wrapper.addView(CurvedTopStatusArcView(this, "$lvlXpPct% XP  •  🔥 ${lvlStreakDays}d  •  🪜 $floorsToday Et.", "#CBD5E1") { showHomeHub = true; renderCurrentScreen(zoomEntrance = true) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(24), dp(16), dp(8)) }

        box.addView(TextView(this).apply {
            text = "LV. $lvlOverall  •  $lvlRankCode-RANG"
            setTextColor(Color.parseColor("#00E5FF")); textSize = spScaled(12.5f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
            background = roundedBg("#060910", "#00E5FF", 15, strokeDp = 1); setPadding(dp(12), dp(3), dp(12), dp(3))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })

        val radarRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        radarRow.addView(JewelHexRadarView(this, radarAxes), LinearLayout.LayoutParams(dp(84), dp(84)).apply { rightMargin = dp(6) })

        val pillsCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        for ((lbl, col) in listOf("STR ${radarAxes[0].toInt()}" to "#00E5FF", "END ${radarAxes[2].toInt()}" to "#14F195", "REC ${radarAxes[4].toInt()}" to "#FF6B00")) {
            pillsCol.addView(TextView(this).apply {
                text = lbl; setTextColor(Color.parseColor(col)); textSize = spScaled(10.5f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
                background = roundedBg("#060910", col, 13); setPadding(dp(8), dp(4), dp(8), dp(4))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(3) })
        }
        radarRow.addView(pillsCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(radarRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

        val doneQ = questDone.count { it }
        val footRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        footRow.addView(buildGlassPillBtn("✓ $doneQ/3 Missionen", "#060910", "#14F195", 10.5f, borderHex = "#14F195") {
            openQuestsModal()
        }, LinearLayout.LayoutParams(0, dp(32), 1.4f).apply { rightMargin = dp(4) })
        footRow.addView(buildGlassPillBtn("🏠", "#060910", "#00E5FF", 12f, borderHex = "#00E5FF") {
            showHomeHub = true; renderCurrentScreen(zoomEntrance = true)
        }, LinearLayout.LayoutParams(dp(42), dp(32)))
        box.addView(footRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        box.addView(buildBottomPageDotsStrip())
        wrapper.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return wrapper
    }

    private fun openQuestsModal() {
        var dlg: AlertDialog? = null
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.parseColor("#05070B")); setPadding(dp(16), dp(14), dp(16), dp(16)) }
        fun rebuild() {
            box.removeAllViews()
            box.addView(TextView(this).apply { text = "TÄGLICHE MISSIONEN"; setTextColor(Color.parseColor("#00E5FF")); textSize = spScaled(11f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(6)) })
            for (q in 0..2) {
                val done = questDone[q]
                box.addView(buildGlassPillBtn("${if (done) "✓" else "○"} ${questTitles[q]}", if (done) "#0D261C" else "#060910", if (done) "#14F195" else "#F8FAFC", 11.5f, borderHex = if (done) "#14F195" else "#26344D") {
                    toggleDailyQuest(q); rebuild()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply { bottomMargin = dp(4) })
            }
            box.addView(buildGlassPillBtn("Fertig", "#00E5FF", "#05070B", 11.5f) { try { dlg?.dismiss() } catch (e: Exception) {} }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)).apply { topMargin = dp(4) })
        }
        rebuild()
        dlg = AlertDialog.Builder(this).setView(box).create()
        dlg.show()
    }

    // =========================================================================
    // DEDIZIERTES WOD / INTERVALL-OVERLAY (BOX, SEIL, TABATA, HIIT 40/20, EMOM)
    // =========================================================================
    private fun buildWodIntervalOverlayView(): View {
        val wrapper = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#05070B")) }
        val p = wodPresets[wodPresetIdx]
        val phaseMax = (if (wodIsWorkPhase) p.workSec else p.restSec).coerceAtLeast(1)
        val wodPct = (wodSecLeft.toFloat() / phaseMax.toFloat()).coerceIn(0.05f, 1f)
        wodRingView = HyperArcRingView(this, wodPct, if (wodIsWorkPhase) "#FF6B00" else "#00E5FF", if (wodIsWorkPhase) "#FFB020" else "#14F195", -90f, 360f, true)
        wrapper.addView(wodRingView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(20), dp(16), dp(20), dp(10)) }
        content.addView(buildGlassPillBtn("${p.label} ⟳", "#060910", "#FF6B00", 11.5f, borderHex = "#FF6B00") {
            wodPresetIdx = (wodPresetIdx + 1) % wodPresets.size; stopWodTimer(reset = true)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { bottomMargin = dp(3) })

        content.addView(TextView(this).apply {
            text = "${if (wodIsWorkPhase) "🔥 WORK" else "💧 PAUSE"} • Runde $wodRound/${p.totalRounds} • ❤️ $liveBpm"
            setTextColor(Color.parseColor(if (wodIsWorkPhase) "#FF6B00" else "#00E5FF"))
            textSize = spScaled(10f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
        })

        val wm = (wodSecLeft / 60).toString().padStart(2, '0')
        val ws = (wodSecLeft % 60).toString().padStart(2, '0')
        wodCountdownTv = TextView(this).apply {
            text = "$wm:$ws"; setTextColor(Color.WHITE); textSize = spScaled(34f); gravity = Gravity.CENTER
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD); fontFeatureSettings = "tnum"
        }
        content.addView(wodCountdownTv)

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        btnRow.addView(buildGlassPillBtn(if (wodRunning) "⏸ Pause" else "▶ Start", "#060910", "#00E5FF", 12f, borderHex = "#00E5FF") {
            toggleWodTimer()
        }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(3) })
        btnRow.addView(buildGlassPillBtn("💾 Speichern", "#14F195", "#05070B", 12f) {
            wodTimer?.cancel(); wodRunning = false; showWodOverlay = false
            val durSec = maxOf(180, wodElapsedTotalSec.coerceAtLeast(p.workSec * wodRound))
            openCardioConfirmDialog(p.id, p.label, durSec, durSec, 0f, p.defaultRpe, p.met, autoStarted = false)
        }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { leftMargin = dp(3) })
        content.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        content.addView(buildGlassPillBtn("✕ Schließen", "#060910", "#94A3B8", 10f, borderHex = "#334155") {
            showWodOverlay = false; renderCurrentScreen()
        }, LinearLayout.LayoutParams(dp(96), dp(28)).apply { topMargin = dp(5) })

        wrapper.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return wrapper
    }

    private fun toggleMealItem(idx: Int) {
        if (idx !in dailyMeals.indices) return
        val meal = dailyMeals[idx]
        meal.done = !meal.done
        if (meal.done) {
            triggerWaterHaptic(); sparkOverlay?.burst("#14F195", 0.60f)
            eatenKcalToday = (eatenKcalToday + meal.kcal).coerceAtMost(targetKcal)
        } else {
            triggerVibration(18)
            eatenKcalToday = (eatenKcalToday - meal.kcal).coerceAtLeast(0)
        }
        prefs.edit().putBoolean("meal_done_$idx", meal.done).putInt("eaten_kcal_today", eatenKcalToday).apply()
        saveWatchStateAndRefreshAll()
        WearOfflineSyncQueue.enqueueEvent(this, "WATCH_MEAL_TOGGLED", "slotIdx=$idx&done=${meal.done}", mapOf("slotIdx" to idx, "done" to meal.done))
        renderCurrentScreen()
    }

    private fun checkOffShopItem(item: WatchShopItem) {
        triggerWaterHaptic(); sparkOverlay?.burst("#3B9EFF", 0.55f)
        item.done = true
        prefs.edit().putBoolean("shop_done_${item.origIdx}", true).apply()
        saveWatchStateAndRefreshAll()
        WearOfflineSyncQueue.enqueueEvent(this, "WATCH_SHOP_TOGGLED", "idx=${item.origIdx}&done=true&name=${item.title}", mapOf("idx" to item.origIdx, "done" to true, "name" to item.title))
        renderCurrentScreen()
    }

    // =========================================================================
    // OVERLAYS: PAUSEN-TIMER, 1-MIN.-HR-RECOVERY, WORKOUT COMPLETE & CARDIO SAVE
    // =========================================================================
    private fun buildAutoRestTimerOverlayView(): View {
        val wrapper = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#05070B")) }
        val isRec = (liveBpm < hrRecoveryThresholdBpm)
        val pct = (restSecondsLeft.toFloat() / restTotalSeconds.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        restRingView = HyperArcRingView(this, pct, if (restSecondsLeft <= 5) "#EF4444" else "#FF6B00", if (isRec) "#14F195" else "#00E5FF", -90f, 360f)
        wrapper.addView(restRingView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(22), dp(18), dp(22), dp(16)) }
        content.addView(TextView(this).apply {
            text = "SATZPAUSE"; setTextColor(Color.parseColor("#FF6B00")); textSize = spScaled(11f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
            setOnClickListener { if (canUndoLastSet) undoLastCompletedSet() }
        })
        val m = (restSecondsLeft / 60).toString().padStart(2, '0')
        val s = (restSecondsLeft % 60).toString().padStart(2, '0')
        restCountdownTv = TextView(this).apply { text = "$m:$s"; setTextColor(Color.WHITE); textSize = spScaled(35f); gravity = Gravity.CENTER; setTypeface(Typeface.MONOSPACE, Typeface.BOLD); fontFeatureSettings = "tnum" }
        content.addView(restCountdownTv)

        restHrBadgeTv = TextView(this).apply {
            text = if (isRec) "💚 $liveBpm BPM • Bereit" else "❤️ $liveBpm BPM • Erholung"
            setTextColor(Color.parseColor(if (isRec) "#14F195" else "#FFB020")); textSize = spScaled(11f); setSingleLine(true); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
            background = roundedBg(if (isRec) "#0D261C" else "#1E1910", if (isRec) "#14F195" else "#FFB020", 12); setPadding(dp(10), dp(3), dp(10), dp(3))
        }
        content.addView(restHrBadgeTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

        val adjRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        adjRow.addView(buildGlassPillBtn("-15s", "#060910", "#FFFFFF", 12f, borderHex = "#334155") {
            restSecondsLeft = (restSecondsLeft - 15).coerceAtLeast(5); startRestCountdown(restSecondsLeft)
        }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(4) })
        adjRow.addView(buildGlassPillBtn("+30s", "#060910", "#FFFFFF", 12f, borderHex = "#334155") {
            restSecondsLeft += 30; restTotalSeconds = maxOf(restTotalSeconds, restSecondsLeft); startRestCountdown(restSecondsLeft)
        }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { leftMargin = dp(4) })
        content.addView(adjRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

        content.addView(buildGlassPillBtn("Überspringen", "#FF6B00", "#05070B", 13f) { stopRestCountdown(silent = false) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))
        wrapper.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return wrapper
    }

    /**
     * 60-Sekunden HR-Recovery Overlay nach Kardio-/Wander-Ende (v38.3 Benchmark!)
     */
    private fun buildHrRecoveryOverlayView(): View {
        val wrapper = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#05070B")) }
        wrapper.addView(HyperArcRingView(this, (hrRecoverySecondsLeft / 60f).coerceIn(0.04f, 1f), "#00E5FF", "#14F195", -90f, 360f), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(20), dp(18), dp(20), dp(16)) }
        box.addView(TextView(this).apply { text = "❤️ 1-MIN. HR-RECOVERY"; setTextColor(Color.parseColor("#00E5FF")); textSize = spScaled(11f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD) })
        hrRecCountdownTv = TextView(this).apply {
            text = "${hrRecoverySecondsLeft}s"; setTextColor(Color.WHITE); textSize = spScaled(34f); gravity = Gravity.CENTER; setTypeface(Typeface.MONOSPACE, Typeface.BOLD); fontFeatureSettings = "tnum"
        }
        box.addView(hrRecCountdownTv)
        hrRecDropTv = TextView(this).apply {
            text = "Puls: $liveBpm BPM (Abfall: -${hrRecoveryDropBpm} BPM)"
            setTextColor(Color.parseColor("#14F195")); textSize = spScaled(11f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); setPadding(0, dp(2), 0, dp(10))
        }
        box.addView(hrRecDropTv)
        box.addView(buildGlassPillBtn("✓ Überspringen & Speichern", "#14F195", "#05070B", 11.5f) {
            finishHrRecoveryAndOpenSaveDialog()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))
        wrapper.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return wrapper
    }

    private fun buildWorkoutCompleteOverlayView(): View {
        val exList = trainingDays[currentDayIdx].second
        val totalSets = exList.sumOf { it.sets }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.parseColor("#05070B")); setPadding(dp(18), dp(16), dp(18), dp(16)) }
        box.addView(TextView(this).apply { text = "🏆 WORKOUT COMPLETE"; setTextColor(Color.parseColor("#14F195")); textSize = spScaled(13.5f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD) })
        box.addView(TextView(this).apply { text = "✓ $totalSets/$totalSets Sätze\n🔥 ${formatDeInt(todayMovedVolumeKg)} kg Tonnage"; setTextColor(Color.WHITE); textSize = spScaled(15f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); setPadding(0, dp(5), 0, dp(7)) })
        val feelRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for ((tag, col) in listOf("Top" to "#14F195", "Ok" to "#00E5FF", "Schwer" to "#FF6B00")) {
            val sel = (workoutFeelingTag == tag)
            feelRow.addView(buildGlassPillBtn(tag, if (sel) col else "#060910", if (sel) "#05070B" else col, 11.5f, borderHex = col) {
                workoutFeelingTag = tag; renderCurrentScreen()
            }, LinearLayout.LayoutParams(0, dp(32), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        box.addView(feelRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        box.addView(buildGlassPillBtn("☁️ Speichern & Syncen", "#14F195", "#05070B", 13f) {
            WearOfflineSyncQueue.enqueueEvent(
                this, "WATCH_WORKOUT_COMPLETED",
                "dayIdx=$currentDayIdx&tonnageKg=$todayMovedVolumeKg&feeling=$workoutFeelingTag",
                mapOf("dayIdx" to currentDayIdx, "tonnageKg" to todayMovedVolumeKg, "feeling" to workoutFeelingTag)
            )
            exList.forEach { it.doneSets = 0 }
            currentDayIdx = (currentDayIdx + 1) % trainingDays.size
            currentExIdx = 0; currentSetIdx = 1; showWorkoutCompleteOverlay = false; showHomeHub = true
            saveWatchStateAndRefreshAll(); renderCurrentScreen(zoomEntrance = true)
            Toast.makeText(this, "🏆 Workout synchronisiert!", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))
        return box
    }

    /**
     * Bestätigungs-Dialog für Ausdauer/Wandern/WOD -> sendet STRIKT NUR EIN Event WATCH_CARDIO_SAVED (v38.3)!
     */
    private fun openCardioConfirmDialog(
        sportId: String,
        sportLabel: String,
        durSec: Int,
        movSec: Int,
        distKm: Float,
        defaultRpe: Int,
        met: Double,
        autoStarted: Boolean
    ) {
        var selRpe = defaultRpe.coerceIn(1, 10)
        var dlg: AlertDialog? = null
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.parseColor("#05070B")); setPadding(dp(14), dp(12), dp(14), dp(14)) }
        fun rebuild() {
            box.removeAllViews()
            val dStr = if (distKm > 0.05f) "${String.format(Locale.GERMANY, "%.2f", distKm)} km • " else ""
            val gainStr = if (sessionElevGainM >= 5f) " • +${sessionElevGainM.roundToInt()}m" else ""
            box.addView(TextView(this).apply {
                text = "$sportLabel\n${dStr}${durSec / 60} Min$gainStr"
                setTextColor(Color.parseColor("#00E5FF")); textSize = spScaled(12f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(6))
            })
            val rRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            rRow.addView(buildGlassPillBtn("−", "#060910", "#FF6B00", 16f, borderHex = "#FF6B00") { selRpe = (selRpe - 1).coerceAtLeast(1); rebuild() }, LinearLayout.LayoutParams(dp(42), dp(36)))
            rRow.addView(TextView(this).apply { text = "RPE $selRpe/10"; setTextColor(Color.WHITE); textSize = spScaled(14f); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); setPadding(dp(8), 0, dp(8), 0) })
            rRow.addView(buildGlassPillBtn("+", "#060910", "#00E5FF", 16f, borderHex = "#00E5FF") { selRpe = (selRpe + 1).coerceAtMost(10); rebuild() }, LinearLayout.LayoutParams(dp(42), dp(36)))
            box.addView(rRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
            box.addView(buildGlassPillBtn("☁️ In RE:MK speichern", "#14F195", "#05070B", 12f) {
                emitSingleWatchCardioSavedV383(sportId, sportLabel, durSec, movSec, distKm, selRpe, met, autoStarted)
                try { dlg?.dismiss() } catch (e: Exception) {}
                sparkOverlay?.burst("#14F195", 0.65f)
                Toast.makeText(this, "✓ $sportLabel synchronisiert!", Toast.LENGTH_SHORT).show()
                renderCurrentScreen()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
        }
        rebuild()
        dlg = AlertDialog.Builder(this).setView(box).create()
        dlg.show()
    }

    // =========================================================================
    // KARDIO-TRACKING ENGINE & EXAKTER v38.3 WATCH_CARDIO_SAVED EXPORT
    // =========================================================================
    @SuppressLint("MissingPermission")
    private fun toggleCardioTracking() {
        val sp = all19SportProfiles[selectedSportIdx]
        if (!cardioRunning) {
            cardioRunning = true; cardioPausedManual = false; cardioAutoPaused = false; cardioAutoStartedFlag = false
            AutoRunDetectorService.manualSessionActiveInApp = true
            cardioStartMs = System.currentTimeMillis(); cardioLastMoveMs = cardioStartMs
            cardioDurationSec = 0; cardioMovingSec = 0; cardioDistKm = 0f
            lastGpsLocation = null; lastPolyLocation = null
            smoothedAltM = null; sessionMinAltM = Float.MAX_VALUE; sessionMaxAltM = -Float.MAX_VALUE
            sessionElevGainM = 0f; sessionElevLossM = 0f
            bpmSum = 0L; bpmSamples = 0; sessionMinHr = 999; sessionMaxHr = 0
            for (i in 0..4) hrZonesSec[i] = 0
            hrSeries.clear(); altSeries.clear(); polyPoints.clear(); splitsList.clear()
            lastTelemetrySampleSec = -10; lapIndex = 1; nextLapTargetKm = sp.lapKm
            lapStartSec = 0; lapStartDistKm = 0f; lapHrSum = 0L; lapHrCnt = 0; lapStartElevGain = 0f
            bestPaceSecKm = Int.MAX_VALUE; lastRunWalkPhaseRun = true
            startCardioSensorsAndTimer(sp)
            triggerSetPowerHaptic()
        } else {
            cardioPausedManual = !cardioPausedManual
            if (!cardioPausedManual) cardioLastMoveMs = System.currentTimeMillis()
            triggerVibration(25)
        }
        renderCurrentScreen()
    }

    private fun adoptRunningAutoRunFromService() {
        val runIdx = all19SportProfiles.indexOfFirst { it.id == "laufen" }.coerceAtLeast(0)
        selectedSportIdx = runIdx
        val sp = all19SportProfiles[runIdx]
        cardioRunning = true; cardioPausedManual = false; cardioAutoPaused = false; cardioAutoStartedFlag = true
        AutoRunDetectorService.manualSessionActiveInApp = true
        cardioStartMs = AutoRunDetectorService.handoverStartMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        cardioLastMoveMs = System.currentTimeMillis()
        cardioMovingSec = AutoRunDetectorService.handoverMovingSec.coerceAtLeast(1)
        cardioDurationSec = ((System.currentTimeMillis() - cardioStartMs) / 1000L).toInt().coerceAtLeast(cardioMovingSec)
        cardioDistKm = AutoRunDetectorService.handoverDistKm
        sessionElevGainM = AutoRunDetectorService.handoverElevGainM
        sessionElevLossM = AutoRunDetectorService.handoverElevLossM
        // Stoppe Service-GPS sauber, App übernimmt nahtlos
        try {
            startService(Intent(this, AutoRunDetectorService::class.java).apply { action = AutoRunDetectorService.ACTION_HANDOVER_TO_APP })
        } catch (e: Exception) {}
        startCardioSensorsAndTimer(sp)
    }

    @SuppressLint("MissingPermission")
    private fun startCardioSensorsAndTimer(sp: SportProfile) {
        try {
            if (sp.isOutdoorGps && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)) {
                locationManager?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 2.0f, this)
                if (locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true) {
                    locationManager?.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 6000L, 8.0f, this)
                }
            }
        } catch (e: Exception) {}

        cardioTimer?.cancel()
        cardioTimer = object : CountDownTimer(6 * 3600 * 1000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                if (!cardioRunning) return
                val now = System.currentTimeMillis()
                cardioDurationSec = ((now - cardioStartMs) / 1000L).toInt().coerceAtLeast(1)

                // Auto-Pause bei Outdoor-GPS nach 15s Stillstand
                cardioAutoPaused = (!cardioPausedManual && sp.isOutdoorGps && (now - cardioLastMoveMs) > 15_000L && cardioDurationSec > 20)
                val activeNow = (!cardioPausedManual && !cardioAutoPaused)

                if (activeNow) {
                    cardioMovingSec += 1
                    if (liveBpm in 42..220) {
                        val (_, _, zIdx) = getHeartRateZoneInfo(liveBpm)
                        hrZonesSec[zIdx] += 1
                        bpmSum += liveBpm; bpmSamples += 1
                        lapHrSum += liveBpm; lapHrCnt += 1
                        if (liveBpm < sessionMinHr) sessionMinHr = liveBpm
                        if (liveBpm > sessionMaxHr) sessionMaxHr = liveBpm
                        checkHrAlertCoach(liveBpm, now)
                    }
                    checkRunWalkIntervalCue(cardioMovingSec)
                }

                // Telemetrie-Sampling alle 10 Sek. (wird beim Export auf <= 80 Punkte verdichtet)
                if (cardioDurationSec - lastTelemetrySampleSec >= 10) {
                    lastTelemetrySampleSec = cardioDurationSec
                    if (liveBpm in 42..220) hrSeries.add(cardioDurationSec to liveBpm)
                    smoothedAltM?.let { altSeries.add(cardioDurationSec to it.roundToInt()) }
                }

                // Live UI aktualisieren (nur TextViews, kein Full-Redraw -> 0 Scroll-Jump!)
                val mm = (cardioMovingSec / 60).toString().padStart(2, '0')
                val ss = (cardioMovingSec % 60).toString().padStart(2, '0')
                val (zLbl, zCol, _) = getHeartRateZoneInfo(liveBpm)
                val pauseTag = when { cardioPausedManual -> " ⏸"; cardioAutoPaused -> " 🚦AUTO-P"; else -> "" }
                cardioLiveTv?.text = if (sp.isOutdoorGps) "${String.format(Locale.GERMANY, "%.2f", cardioDistKm)} km" else "$mm:$ss"
                val gI = sessionElevGainM.roundToInt()
                cardioMetaTv?.text = "❤️ $liveBpm$pauseTag • ⛰️ +${gI}m • $mm:$ss"
                cardioMetaTv?.setTextColor(Color.parseColor(zCol))
                if (runWalkMode > 0) cardioRunWalkTv?.text = formatRunWalkBanner(cardioMovingSec)
            }
            override fun onFinish() { cardioRunning = false }
        }.start()
    }

    private fun checkHrAlertCoach(bpm: Int, nowMs: Long) {
        if (hrAlertMode == 0) return
        if ((nowMs - lastHrAlertMs) < 45_000L) return // 45s Cooldown!
        val hfMax = getAthleteHfMax()
        val limit = when (hrAlertMode) {
            1 -> getZoneUpperBpm(1) // Z2 Obergrenze
            2 -> getZoneUpperBpm(2) // Z3 Obergrenze
            else -> (hfMax * 0.88f).roundToInt()
        }
        if (bpm > limit) {
            lastHrAlertMs = nowMs
            triggerWaterHaptic()
            Toast.makeText(this, "🔔 Puls $bpm > Limit $limit BPM", Toast.LENGTH_SHORT).show()
        }
    }

    private fun checkRunWalkIntervalCue(movSec: Int) {
        if (runWalkMode == 0 || movSec <= 1) return
        val runSec = if (runWalkMode == 1) 120 else 180
        val cycle = runSec + 60
        val inRun = (movSec % cycle) < runSec
        if (inRun != lastRunWalkPhaseRun) {
            lastRunWalkPhaseRun = inRun
            triggerSetPowerHaptic()
            Toast.makeText(this, if (inRun) "🏃 LAUFEN!" else "🚶 1 Min. GEHEN!", Toast.LENGTH_SHORT).show()
        }
    }

    private fun formatRunWalkBanner(movSec: Int): String {
        val runSec = if (runWalkMode == 1) 120 else 180
        val cycle = runSec + 60
        val pos = movSec % cycle
        return if (pos < runSec) "🏃 LAUFEN (${runSec - pos}s)" else "🚶 GEHEN (${cycle - pos}s)"
    }

    private fun stopCardioAndStartHrRecovery() {
        cardioRunning = false; cardioPausedManual = false; cardioAutoPaused = false
        AutoRunDetectorService.manualSessionActiveInApp = false
        cardioTimer?.cancel()
        try { locationManager?.removeUpdates(this) } catch (e: Exception) {}

        pendingCardioEndMs = System.currentTimeMillis()
        hrAtSessionStop = liveBpm.coerceIn(55, 215)
        hrRecoveryDropBpm = 0
        hrRecoverySecondsLeft = 60
        triggerSetPowerHaptic()
        renderCurrentScreen(zoomEntrance = true)

        hrRecoveryTimer?.cancel()
        hrRecoveryTimer = object : CountDownTimer(60_000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                hrRecoverySecondsLeft = (millisUntilFinished / 1000L).toInt().coerceAtLeast(1)
                hrRecoveryDropBpm = (hrAtSessionStop - liveBpm).coerceAtLeast(0)
                hrRecCountdownTv?.text = "${hrRecoverySecondsLeft}s"
                hrRecDropTv?.text = "Puls: $liveBpm BPM (Abfall: -${hrRecoveryDropBpm} BPM)"
            }
            override fun onFinish() {
                hrRecoveryDropBpm = (hrAtSessionStop - liveBpm).coerceAtLeast(0)
                triggerSetPowerHaptic()
                finishHrRecoveryAndOpenSaveDialog()
            }
        }.start()
    }

    private fun finishHrRecoveryAndOpenSaveDialog() {
        hrRecoveryTimer?.cancel()
        hrRecoverySecondsLeft = 0
        val sp = all19SportProfiles[selectedSportIdx]
        val finalDur = cardioDurationSec.coerceAtLeast(60)
        val finalMov = cardioMovingSec.coerceIn(60, finalDur)
        renderCurrentScreen()
        openCardioConfirmDialog(sp.id, sp.label, finalDur, finalMov, cardioDistKm, sp.defaultRpe, sp.met, cardioAutoStartedFlag)
    }

    /**
     * Erzeugt exakt das v38.3 JSON-Schema für WATCH_CARDIO_SAVED inkl. Downsampling (50K-Schutz)!
     */
    private fun emitSingleWatchCardioSavedV383(
        sportId: String,
        sportLabel: String,
        durSec: Int,
        movSec: Int,
        distKm: Float,
        rpe: Int,
        met: Double,
        autoStarted: Boolean
    ) {
        val endMs = if (pendingCardioEndMs > 0L) pendingCardioEndMs else System.currentTimeMillis()
        val startMs = if (cardioStartMs > 0L && cardioStartMs < endMs) cardioStartMs else (endMs - durSec * 1000L)
        val avgHr = if (bpmSamples > 0) (bpmSum / bpmSamples).toInt() else liveBpm.coerceIn(85, 185)
        val maxHrVal = if (sessionMaxHr > 0) sessionMaxHr else (avgHr + 16).coerceAtMost(210)
        val minHrVal = if (sessionMinHr < 999) sessionMinHr else (avgHr - 22).coerceAtLeast(52)
        val avgPace = if (distKm >= 0.05f) (movSec / distKm).roundToInt().coerceIn(150, 1800) else 0
        val bestPace = if (bestPaceSecKm < Int.MAX_VALUE) bestPaceSecKm else avgPace
        val gainM = sessionElevGainM.roundToInt().coerceAtLeast(0)
        val lossM = sessionElevLossM.roundToInt().coerceAtLeast(0)
        val floors = (gainM / 3.0).roundToInt().coerceAtLeast(0)
        val minAlt = if (sessionMinAltM < Float.MAX_VALUE) sessionMinAltM.roundToInt() else 0
        val maxAlt = if (sessionMaxAltM > -Float.MAX_VALUE) sessionMaxAltM.roundToInt() else 0

        // Kalorien inkl. Höhenmeter-Zuschlagsfaktor beim Wandern/Trail/Treppen
        val baseKcal = (met * 80.0 * (movSec / 3600.0))
        val elevBonusKcal = if (all19SportProfiles.getOrNull(selectedSportIdx)?.hikingElevBonus == true) (gainM * 0.42) else (gainM * 0.15)
        val kcal = (baseKcal + elevBonusKcal).roundToInt().coerceAtLeast(25)

        // TRIMP, VO2max-Schätzung & Cardiac Drift (%)
        val hfMax = getAthleteHfMax().toDouble()
        val hfRest = (if (restingBpm > 0) restingBpm else 58).toDouble()
        val hrRatio = ((avgHr - hfRest) / (hfMax - hfRest).coerceAtLeast(40.0)).coerceIn(0.2, 1.0)
        val trimp = ((movSec / 60.0) * hrRatio * 0.64 * Math.exp(1.92 * hrRatio)).roundToInt().coerceAtLeast(8)
        val vo2 = ((15.3 * (hfMax / hfRest)) * (0.85 + 0.15 * hrRatio)).let { (it * 10.0).roundToInt() / 10.0 }.coerceIn(28.0, 75.0)
        var driftPct = 0.0
        if (hrSeries.size >= 6) {
            val half = hrSeries.size / 2
            val firstAvg = hrSeries.subList(0, half).map { it.second }.average()
            val secondAvg = hrSeries.subList(half, hrSeries.size).map { it.second }.average()
            if (firstAvg > 60.0) driftPct = (((secondAvg - firstAvg) / firstAvg) * 100.0).let { (it * 10.0).roundToInt() / 10.0 }.coerceIn(-15.0, 30.0)
        }

        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val details = JSONObject().apply {
            put("id", "wc_$endMs")
            put("sport", sportId)
            put("sportLabel", sportLabel)
            put("startedAt", isoFmt.format(Date(startMs)))
            put("endedAt", isoFmt.format(Date(endMs)))
            put("durationSec", durSec)
            put("movingSec", movSec)
            put("distanceKm", (distKm * 100f).roundToInt() / 100.0)
            put("avgPaceSecKm", avgPace)
            put("bestPaceSecKm", bestPace)
            put("avgHr", avgHr)
            put("maxHr", maxHrVal)
            put("minHr", minHrVal)
            put("hrZonesSec", JSONArray(hrZonesSec.toList()))
            put("hrRecovery1Min", hrRecoveryDropBpm)
            put("elevGainM", gainM)
            put("elevLossM", lossM)
            put("floors", floors)
            put("minAltM", minAlt)
            put("maxAltM", maxAlt)
            put("kcal", kcal)
            put("rpe", rpe)
            put("trimpLoad", trimp)
            put("vo2", vo2)
            put("driftPct", driftPct)
            put("autoStarted", autoStarted)

            val hrArr = JSONArray()
            for ((t, b) in WearOfflineSyncQueue.downsampleList(hrSeries, 80)) hrArr.put(JSONArray().put(t).put(b))
            put("hrSeries", hrArr)

            val altArr = JSONArray()
            for ((t, a) in WearOfflineSyncQueue.downsampleList(altSeries, 80)) altArr.put(JSONArray().put(t).put(a))
            put("altSeries", altArr)

            val spArr = JSONArray()
            for (spObj in splitsList) spArr.put(spObj)
            put("splits", spArr)

            val polyArr = JSONArray()
            for ((la, lo) in WearOfflineSyncQueue.downsampleList(polyPoints, 120)) {
                polyArr.put(JSONArray().put((la * 100000.0).roundToInt() / 100000.0).put((lo * 100000.0).roundToInt() / 100000.0))
            }
            put("poly", polyArr)
        }

        floorsToday += floors
        prefs.edit()
            .putInt("floors_today", floorsToday)
            .putBoolean("phone_rest_day", phoneRestDay)
            .putBoolean("manual_rest_override", manualRestDayOverride)
            .putBoolean("phone_workout_running", phoneWorkoutRunning)
            .putLong("phone_rest_end_ms", phoneRestEndMs)
            .putString("last_cardio_dist", "${String.format(Locale.GERMANY, "%.2f", distKm)} km")
            .putString("last_cardio_dur", "${(durSec / 60).toString().padStart(2, '0')}:${(durSec % 60).toString().padStart(2, '0')}")
            .apply()

        // STRIKT EIN Event WATCH_CARDIO_SAVED!
        WearOfflineSyncQueue.enqueueCardioSavedEvent(this, details)
        saveWatchStateAndRefreshAll()
        pendingCardioEndMs = 0L; cardioStartMs = 0L; cardioMovingSec = 0; cardioDurationSec = 0; cardioDistKm = 0f
    }

    // =========================================================================
    // KRAFT-AKTIONEN, SENSOREN, BAROMETER & v38.3 FORCE-PULL CLOUD-PARSER
    // =========================================================================
    private fun detectEnvironmentFromDayTitle(title: String) {
        val low = title.lowercase()
        when {
            low.contains("home") -> { activeEnv = "homegym"; weightStep = 2.0f }
            low.contains("calisthenics") || low.contains("park") -> { activeEnv = "calisthenics"; weightStep = 2.0f }
            low.contains("bodyweight") || low.contains("hiit") -> { activeEnv = "bodyweight"; weightStep = 2.0f }
            else -> { if (activeEnv == "gym") weightStep = 2.5f }
        }
    }

    private fun cycleTrainingEnvironment() {
        val list = listOf("gym", "homegym", "bodyweight", "calisthenics")
        activeEnv = list[(list.indexOf(activeEnv) + 1) % list.size]
        weightStep = if (activeEnv == "gym") 2.5f else 2.0f
        prefs.edit().putFloat("weight_step", weightStep).putString("active_env", activeEnv).apply()
        WearOfflineSyncQueue.enqueueEvent(this, "WATCH_SWITCH_ENV", "targetEnv=$activeEnv", mapOf("targetEnv" to activeEnv))
        Toast.makeText(this, "Ort: ${activeEnv.uppercase()} (±${fmtKg(weightStep)}kg)", Toast.LENGTH_SHORT).show()
        renderCurrentScreen()
    }

    private fun lookupSeatPin(exName: String): String {
        val norm = exName.lowercase(Locale.GERMANY).trim()
        seatPinsMap[norm]?.let { if (it.isNotEmpty()) return it }
        for ((k, v) in seatPinsMap) if (norm.contains(k) || k.contains(norm)) return v
        return ""
    }

    private fun toggleDailyQuest(q: Int) {
        questDone[q] = !questDone[q]
        if (questDone[q]) { triggerSetPowerHaptic(); sparkOverlay?.burst("#00E5FF", 0.68f) } else triggerVibration(20)
        prefs.edit().putBoolean("quest_done_$q", questDone[q]).apply()
        WearOfflineSyncQueue.enqueueEvent(this, "WATCH_QUEST_TOGGLED", "questId=${questIds[q]}&done=${if (questDone[q]) 1 else 0}", mapOf("questId" to questIds[q], "done" to (if (questDone[q]) 1 else 0)))
        saveWatchStateAndRefreshAll()
        renderCurrentScreen()
    }

    private fun completeCurrentSet() {
        val exList = trainingDays[currentDayIdx].second
        val curEx = exList[currentExIdx]
        if (curEx.unilateral && !unilateralPhaseRight) {
            triggerVibration(35); unilateralPhaseRight = true
            Toast.makeText(this, "🔄 Seite wechseln: RECHTS!", Toast.LENGTH_SHORT).show()
            renderCurrentScreen(); return
        }
        unilateralPhaseRight = false; triggerSetPowerHaptic(); sparkOverlay?.burst("#14F195", 0.78f); inlineRulerMode = "none"

        canUndoLastSet = true; undoDayIdx = currentDayIdx; undoExIdx = currentExIdx; undoSetIdx = currentSetIdx
        undoKg = liveKg; undoReps = liveReps; showUndoBannerUntilMs = System.currentTimeMillis() + 5000L

        if (activeSetType != "W") {
            curEx.doneSets = currentSetIdx.coerceAtMost(curEx.sets)
            todayMovedVolumeKg += (liveKg * liveReps).roundToInt()
            prefs.edit().putInt("done_sets_today", prefs.getInt("done_sets_today", 0) + 1).apply()
        }

        // Verbindlicher v38.3 Event-Name: WATCH_SET_DONE!
        WearOfflineSyncQueue.enqueueEvent(
            this, "WATCH_SET_DONE",
            "exId=${curEx.id}&setIdx=$currentSetIdx&kg=$liveKg&reps=$liveReps&rir=$currentRir",
            mapOf("exId" to curEx.id, "setIdx" to currentSetIdx, "kg" to liveKg.toDouble(), "reps" to liveReps, "rir" to currentRir, "setType" to activeSetType)
        )

        val autoRest = calculateOptimalRestSeconds(curEx, activeSetType)
        val wasWarmup = (activeSetType == "W")
        if (wasWarmup) activeSetType = "N"

        if (!wasWarmup) {
            if (currentSetIdx < curEx.sets) currentSetIdx += 1
            else {
                val nextOpen = exList.indexOfFirst { it.doneSets < it.sets }
                if (nextOpen >= 0) {
                    currentExIdx = nextOpen
                    val nx = exList[currentExIdx]
                    currentSetIdx = (nx.doneSets + 1).coerceAtMost(nx.sets)
                    val (k, r) = sanitizeExerciseWeightAndReps(nx.name, nx.kg, nx.targetReps)
                    liveKg = k; liveReps = r
                } else {
                    saveWatchStateAndRefreshAll(); triggerRestAlarmPattern()
                    showWorkoutCompleteOverlay = true; renderCurrentScreen(zoomEntrance = true); return
                }
            }
        }
        saveWatchStateAndRefreshAll()
        startRestCountdown(autoRest)
    }

    private fun undoLastCompletedSet() {
        if (!canUndoLastSet) return
        triggerVibration(40); canUndoLastSet = false
        currentDayIdx = undoDayIdx; currentExIdx = undoExIdx; currentSetIdx = undoSetIdx
        liveKg = undoKg; liveReps = undoReps
        val curEx = trainingDays[currentDayIdx].second[currentExIdx]
        curEx.doneSets = (undoSetIdx - 1).coerceAtLeast(0)
        todayMovedVolumeKg = (todayMovedVolumeKg - (undoKg * undoReps).roundToInt()).coerceAtLeast(0)
        prefs.edit().putInt("done_sets_today", (prefs.getInt("done_sets_today", 1) - 1).coerceAtLeast(0)).apply()
        WearOfflineSyncQueue.removeLastSetEventIfUndo(this, curEx.id, undoSetIdx)
        stopRestCountdown(silent = true); saveWatchStateAndRefreshAll(); renderCurrentScreen()
    }

    private fun postponeOccupiedExercise() {
        triggerVibration(25)
        val exList = trainingDays[currentDayIdx].second
        if (exList.size > 1) {
            val moved = exList.removeAt(currentExIdx)
            exList.add(moved)
            switchExerciseSafely(currentExIdx)
        }
    }

    private fun applyReadinessAutoregulation(newMode: Int) {
        val prevF = when (readinessMode) { 1 -> 0.95f; 2 -> 0.85f; else -> 1.0f }
        val nextF = when (newMode) { 1 -> 0.95f; 2 -> 0.85f; else -> 1.0f }
        readinessMode = newMode
        if (liveKg > 0f) {
            val base = liveKg / prevF
            liveKg = (((base * nextF) * 4f).roundToInt() / 4f).coerceAtLeast(0f)
            trainingDays[currentDayIdx].second[currentExIdx].kg = liveKg
        }
        saveWatchStateAndRefreshAll(); renderCurrentScreen()
    }

    private fun calculateOptimalRestSeconds(ex: WatchExercise, setType: String): Int {
        if (setType == "D") return 20
        if (setType == "W") return 60
        val low = ex.name.lowercase()
        if (isBodyweightExercise(ex.name) || low.contains("seitheben") || low.contains("curl") || low.contains("trizeps")) return 60
        if (low.contains("kniebeug") || low.contains("kreuzheben") || low.contains("bankdrücken") || low.contains("beinpresse")) return 120
        return 90
    }

    private fun startRestCountdown(seconds: Int) {
        restTimer?.cancel(); restSecondsLeft = seconds; restTotalSeconds = seconds.coerceAtLeast(1)
        hrRecoveryNotifiedThisRest = false; restEndTimestampMs = System.currentTimeMillis() + seconds * 1000L
        prefs.edit().putLong("last_rest_start_ms", System.currentTimeMillis()).putInt("rest_target_sec", seconds).apply()
        val curEx = trainingDays[currentDayIdx].second[currentExIdx]
        RestTimerScheduler.scheduleRestEndAlarm(this, seconds, curEx.name, currentSetIdx, curEx.sets, if (liveKg <= 0f) "BW" else "${fmtKg(liveKg)}kg", liveReps)
        RemkComplicationService.requestUpdateAll(this)
        renderCurrentScreen(zoomEntrance = true)

        restTimer = object : CountDownTimer(seconds * 1000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val rem = ((restEndTimestampMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                restSecondsLeft = rem
                val m = (rem / 60).toString().padStart(2, '0')
                val s = (rem % 60).toString().padStart(2, '0')
                val isRec = (liveBpm < hrRecoveryThresholdBpm)
                if (rem in 1..3) triggerVibration(85)
                if (isRec && !hrRecoveryNotifiedThisRest && rem < (seconds - 15)) { hrRecoveryNotifiedThisRest = true; triggerVibration(45) }
                restCountdownTv?.text = "$m:$s"
                restRingView?.progressPct = (rem.toFloat() / restTotalSeconds.toFloat()).coerceIn(0f, 1f)
                restRingView?.invalidate()
                restHrBadgeTv?.text = if (isRec) "💚 $liveBpm BPM • Bereit" else "❤️ $liveBpm BPM • Erholung"
            }
            override fun onFinish() {
                restSecondsLeft = 0; triggerRestAlarmPattern()
                RemkComplicationService.requestUpdateAll(this@WearMainActivity)
                renderCurrentScreen()
            }
        }.start()
    }

    private fun stopRestCountdown(silent: Boolean) {
        restTimer?.cancel(); restSecondsLeft = 0
        phoneRestEndMs = 0L; prefs.edit().putLong("last_rest_start_ms", 0L).putLong("phone_rest_end_ms", 0L).apply()
        RestTimerScheduler.cancelRestEndAlarm(this)
        RemkComplicationService.requestUpdateAll(this)
        if (!silent) renderCurrentScreen()
    }

    private fun toggleWodTimer() {
        if (wodRunning) { wodRunning = false; wodTimer?.cancel(); renderCurrentScreen(); return }
        if (wodStartMs == 0L) wodStartMs = System.currentTimeMillis()
        wodRunning = true; startWodPhase(wodSecLeft)
    }

    private fun startWodPhase(sec: Int) {
        wodTimer?.cancel(); wodSecLeft = sec.coerceAtLeast(1)
        val endMs = System.currentTimeMillis() + wodSecLeft * 1000L
        renderCurrentScreen()
        wodTimer = object : CountDownTimer(wodSecLeft * 1000L, 500L) {
            override fun onTick(millisUntilFinished: Long) {
                val rem = ((endMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                if (rem != wodSecLeft) {
                    wodSecLeft = rem; wodElapsedTotalSec += 1
                    if (rem in 1..3) triggerVibration(70)
                    wodCountdownTv?.text = "${(rem / 60).toString().padStart(2, '0')}:${(rem % 60).toString().padStart(2, '0')}"
                    val pr = wodPresets[wodPresetIdx]
                    wodRingView?.progressPct = (rem.toFloat() / (if (wodIsWorkPhase) pr.workSec else pr.restSec).coerceAtLeast(1).toFloat()).coerceIn(0.03f, 1f)
                    wodRingView?.invalidate()
                }
            }
            override fun onFinish() {
                triggerRestAlarmPattern()
                val pr = wodPresets[wodPresetIdx]
                if (wodIsWorkPhase && pr.restSec > 0) { wodIsWorkPhase = false; startWodPhase(pr.restSec) }
                else if (wodRound < pr.totalRounds) { wodIsWorkPhase = true; wodRound += 1; startWodPhase(pr.workSec) }
                else {
                    wodRunning = false
                    openCardioConfirmDialog(pr.id, pr.label, maxOf(180, wodElapsedTotalSec), maxOf(180, wodElapsedTotalSec), 0f, pr.defaultRpe, pr.met, autoStarted = false)
                }
            }
        }.start()
    }

    private fun stopWodTimer(reset: Boolean) {
        wodTimer?.cancel(); wodRunning = false
        if (reset) { val p = wodPresets[wodPresetIdx]; wodIsWorkPhase = true; wodRound = 1; wodSecLeft = p.workSec; wodElapsedTotalSec = 0; wodStartMs = 0L }
        renderCurrentScreen()
    }

    private fun switchExerciseSafely(newIdx: Int) {
        val exList = trainingDays[currentDayIdx].second
        if (exList.isEmpty()) return
        inlineRulerMode = "none"; unilateralPhaseRight = false; activeSetType = "N"
        currentExIdx = (newIdx + exList.size) % exList.size
        val curEx = exList[currentExIdx]
        currentSetIdx = (curEx.doneSets + 1).coerceAtMost(curEx.sets)
        val (k, r) = sanitizeExerciseWeightAndReps(curEx.name, curEx.kg, curEx.targetReps)
        liveKg = k; liveReps = r
        saveWatchStateAndRefreshAll(); renderCurrentScreen()
    }

    private fun setExactWeight(newKg: Float, autoClose: Boolean) {
        liveKg = ((newKg.coerceAtLeast(0f)) * 4f).roundToInt() / 4f
        trainingDays[currentDayIdx].second[currentExIdx].kg = liveKg
        if (autoClose) inlineRulerMode = "none"
        saveWatchStateAndRefreshAll(); renderCurrentScreen()
    }

    private fun setExactReps(newReps: Int, autoClose: Boolean) {
        liveReps = newReps.coerceIn(1, 300)
        trainingDays[currentDayIdx].second[currentExIdx].targetReps = liveReps
        if (autoClose) inlineRulerMode = "none"
        saveWatchStateAndRefreshAll(); renderCurrentScreen()
    }

    private fun stepWeight(delta: Float) = setExactWeight(liveKg + delta, autoClose = false)
    private fun stepReps(delta: Int) = setExactReps(liveReps + delta, autoClose = false)

    private fun addWaterLiters(deltaL: Float, reRender: Boolean = true) {
        triggerWaterHaptic()
        if (reRender) sparkOverlay?.burst("#00E5FF", 0.62f)
        val curL = prefs.getFloat("drank_liters", 0.0f)
        val nextL = ((curL + deltaL).coerceAtLeast(0f) * 100f).roundToInt() / 100f
        prefs.edit().putFloat("drank_liters", nextL).apply()
        if (nextL >= targetWaterL * 0.75f) { questDone[0] = true; prefs.edit().putBoolean("quest_done_0", true).apply() }
        saveWatchStateAndRefreshAll()
        val ml = (deltaL * 1000f).roundToInt()
        WearOfflineSyncQueue.enqueueEvent(this, "WATCH_WATER_ADDED", "addedMl=$ml&drankLiters=$nextL", mapOf("addedMl" to ml, "drankLiters" to nextL.toDouble()))
        if (reRender) renderCurrentScreen()
    }

    private fun isIsometricOrTimedExercise(exName: String): Boolean {
        val low = exName.lowercase()
        return low.contains("plank") || low.contains("hold") || low.contains("stretch") || low.contains("mobility") || low.contains("hollow")
    }

    private fun isBodyweightExercise(exName: String): Boolean {
        val low = exName.lowercase()
        val kw = listOf("ab wheel", "rollout", "plank", "crunch", "leg raise", "beinheben", "liegestütz", "push-up", "klimmzug", "pull-up", "dip", "burpee", "pistol", "stretch", "mobility")
        return kw.any { low.contains(it) }
    }

    private fun sanitizeExerciseWeightAndReps(exName: String, rawKg: Float, rawReps: Int): Pair<Float, Int> {
        val isBw = isBodyweightExercise(exName)
        val isTimed = isIsometricOrTimedExercise(exName)
        val cleanKg = if (isBw && (rawKg == 60.0f || rawKg == 44.0f)) 0.0f else rawKg.coerceAtLeast(0f)
        val cleanReps = if (!isTimed && isBw && rawReps == 45) 15 else rawReps.coerceAtLeast(1)
        return cleanKg to cleanReps
    }

    private fun getPersonalOpenKcal(): Int {
        return (targetKcal - eatenKcalToday).coerceIn(0, targetKcal)
    }

    private fun checkAndPerformLocalMidnightReset() {
        try {
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(Date())
            val last = prefs.getString("last_daily_reset_date", "") ?: ""
            if (last.isNotEmpty() && last != today) {
                val ed = prefs.edit()
                ed.putString("last_daily_reset_date", today)
                ed.putFloat("drank_liters", 0f).putInt("done_sets_today", 0).putInt("today_volume_kg", 0)
                ed.putInt("manual_snack_delta_kcal", 0).putInt("eaten_kcal_today", 0).putInt("floors_today", 0).putBoolean("manual_rest_override", false)
                for (i in 0..10) ed.putBoolean("meal_done_$i", false)
                for (q in 0..2) { ed.putBoolean("quest_done_$q", false); questDone[q] = false }
                ed.apply()
            } else if (last.isEmpty()) prefs.edit().putString("last_daily_reset_date", today).apply()
        } catch (e: Exception) {}
    }

    private fun initWatchHardwareSensorsAndPermissions() {
        try {
            sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            heartRateSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_HEART_RATE)
            pressureSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE)
            stepDetectorSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val miss = mutableListOf<String>()
                if (checkSelfPermission(Manifest.permission.BODY_SENSORS) != PackageManager.PERMISSION_GRANTED) miss.add(Manifest.permission.BODY_SENSORS)
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) miss.add(Manifest.permission.ACCESS_FINE_LOCATION)
                if (Build.VERSION.SDK_INT >= 29 && checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) miss.add(Manifest.permission.ACTIVITY_RECOGNITION)
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) miss.add(Manifest.permission.POST_NOTIFICATIONS)
                if (miss.isNotEmpty()) requestPermissions(miss.toTypedArray(), 404)
            }
            heartRateSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
            pressureSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
            stepDetectorSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        } catch (e: Exception) {}
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.values.isEmpty()) return
        when (event.sensor.type) {
            Sensor.TYPE_HEART_RATE -> {
                val bpm = event.values[0].toInt()
                if (bpm in 42..220 && bpm != liveBpm) {
                    liveBpm = bpm
                    prefs.edit().putInt("last_live_bpm", liveBpm).apply()
                }
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                if (cardioRunning && !cardioPausedManual) {
                    cardioLastMoveMs = System.currentTimeMillis()
                }
            }
            Sensor.TYPE_PRESSURE -> {
                val alt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, event.values[0])
                // Täglicher Barometer-Etagenzähler (1 Etage = 3m Aufstieg)
                val ref = lastBaroFloorRefM
                if (ref == null) {
                    lastBaroFloorRefM = alt
                } else {
                    val deltaDay = alt - ref
                    if (abs(deltaDay) >= 1.2f) {
                        if (deltaDay > 0f) {
                            dailyBaroAscentM += deltaDay
                            if (dailyBaroAscentM >= 3.0f) {
                                val gainedFloors = (dailyBaroAscentM / 3.0f).toInt()
                                dailyBaroAscentM -= gainedFloors * 3.0f
                                floorsToday += gainedFloors
                                prefs.edit().putInt("floors_today", floorsToday)
            .putBoolean("phone_rest_day", phoneRestDay)
            .putBoolean("manual_rest_override", manualRestDayOverride)
            .putBoolean("phone_workout_running", phoneWorkoutRunning)
            .putLong("phone_rest_end_ms", phoneRestEndMs).apply()
                            }
                        }
                        lastBaroFloorRefM = alt
                    }
                }
                // Sitzungs-Höhenmeter (Barometer EMA-geglättet)
                if (cardioRunning && !cardioPausedManual) {
                    val prev = smoothedAltM
                    if (prev == null) {
                        smoothedAltM = alt; sessionMinAltM = alt; sessionMaxAltM = alt
                    } else {
                        val next = prev * 0.85f + alt * 0.15f
                        val diff = next - prev
                        if (abs(diff) >= 0.35f) {
                            if (diff > 0f) sessionElevGainM += diff else sessionElevLossM += abs(diff)
                            smoothedAltM = next
                            if (next < sessionMinAltM) sessionMinAltM = next
                            if (next > sessionMaxAltM) sessionMaxAltM = next
                        }
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onLocationChanged(loc: Location) {
        if (!cardioRunning || cardioPausedManual) return
        val sp = all19SportProfiles[selectedSportIdx]
        val prev = lastGpsLocation
        if (prev != null) {
            val d = prev.distanceTo(loc)
            if (d in 2.0f..140f) {
                cardioDistKm += (d / 1000f)
                cardioLastMoveMs = System.currentTimeMillis()
                // Fallback GPS-Höhe falls kein Barometer-Wert vorliegt
                if (smoothedAltM == null && loc.hasAltitude()) {
                    val ga = loc.altitude.toFloat()
                    smoothedAltM = ga; sessionMinAltM = ga; sessionMaxAltM = ga
                }
                // Auto-Lap Split (1 km Laufen/Wandern/Trail bzw. 5 km Rad)
                if (cardioDistKm >= nextLapTargetKm) {
                    val lapSec = (cardioMovingSec - lapStartSec).coerceAtLeast(30)
                    val lapDist = (cardioDistKm - lapStartDistKm).coerceAtLeast(0.1f)
                    val lapPace = (lapSec / lapDist).roundToInt()
                    if (lapPace in 150..1800 && lapPace < bestPaceSecKm) bestPaceSecKm = lapPace
                    val lapAvgHr = if (lapHrCnt > 0) (lapHrSum / lapHrCnt).toInt() else liveBpm
                    val lapElev = (sessionElevGainM - lapStartElevGain).roundToInt().coerceAtLeast(0)
                    splitsList.add(JSONObject().apply {
                        put("km", nextLapTargetKm.roundToInt())
                        put("sec", lapSec)
                        put("paceSecKm", lapPace)
                        put("avgHr", lapAvgHr)
                        put("elevGainM", lapElev)
                    })
                    lapIndex += 1
                    nextLapTargetKm += sp.lapKm
                    lapStartSec = cardioMovingSec; lapStartDistKm = cardioDistKm
                    lapHrSum = 0L; lapHrCnt = 0; lapStartElevGain = sessionElevGainM
                    triggerWaterHaptic()
                }
            }
        }
        lastGpsLocation = loc
        val prevPoly = lastPolyLocation
        if (prevPoly == null || prevPoly.distanceTo(loc) >= 16f) {
            polyPoints.add(loc.latitude to loc.longitude)
            lastPolyLocation = loc
        }
    }

    private fun getAthleteHfMax(): Int = (208.0 - 0.7 * athleteAge).roundToInt().coerceIn(155, 205)

    private fun getZoneUpperBpm(zoneIdx: Int): Int {
        val hfMax = getAthleteHfMax()
        val frac = when (zoneIdx) { 0 -> 0.60f; 1 -> 0.70f; 2 -> 0.80f; 3 -> 0.90f; else -> 1.0f }
        return if (restingBpm in 38..95) (restingBpm + (hfMax - restingBpm) * frac).roundToInt()
        else (hfMax * frac).roundToInt()
    }

    private fun getHeartRateZoneInfo(bpm: Int): Triple<String, String, Int> {
        val hfMax = getAthleteHfMax()
        val pct = if (restingBpm in 38..95) {
            (((bpm - restingBpm).toFloat() / (hfMax - restingBpm).coerceAtLeast(40).toFloat()) * 100f).coerceIn(0f, 100f)
        } else {
            ((bpm.toFloat() / hfMax.toFloat()) * 100f).coerceIn(0f, 100f)
        }
        return when {
            pct < 60f -> Triple("Z1 (${pct.roundToInt()}%)", "#00E5FF", 0)
            pct < 70f -> Triple("Z2 (${pct.roundToInt()}%)", "#14F195", 1)
            pct < 80f -> Triple("Z3 (${pct.roundToInt()}%)", "#FFB020", 2)
            pct < 90f -> Triple("Z4 (${pct.roundToInt()}%)", "#FF6B00", 3)
            else -> Triple("Z5 (${pct.roundToInt()}%)", "#EF4444", 4)
        }
    }

    private fun formatPaceMinPerKm(sec: Int, distKm: Float): String {
        if (distKm < 0.03f || sec <= 0) return "--:--"
        val spk = (sec / distKm).roundToInt().coerceIn(150, 1800)
        return "${spk / 60}:${(spk % 60).toString().padStart(2, '0')}"
    }

    private fun loadPersistedWatchState() {
        manualSnackDeltaKcal = prefs.getInt("manual_snack_delta_kcal", 0)
        activeEnv = prefs.getString("active_env", "gym") ?: "gym"
        athleteAge = prefs.getInt("athlete_age", 36).coerceIn(16, 85)
        restingBpm = prefs.getInt("resting_bpm", 0).coerceIn(0, 95)
        hrAlertMode = prefs.getInt("hr_alert_mode", 0).coerceIn(0, 3)
        runWalkMode = prefs.getInt("run_walk_mode", 0).coerceIn(0, 2)

        val savedSportId = prefs.getString("cardio_sport_id", "wandern") ?: "wandern"
        val foundSp = all19SportProfiles.indexOfFirst { it.id == savedSportId }
        if (foundSp >= 0) selectedSportIdx = foundSp

        phoneRestDay = prefs.getBoolean("phone_rest_day", false)
        manualRestDayOverride = prefs.getBoolean("manual_rest_override", false)
        phoneWorkoutRunning = prefs.getBoolean("phone_workout_running", false)
        phoneRestEndMs = prefs.getLong("phone_rest_end_ms", 0L)
        lvlOverall = prefs.getInt("lvl_overall", 24).coerceIn(1, 60)
        lvlRankCode = prefs.getString("lvl_rank_code", RemkComplicationHelper.computeRankCode(lvlOverall)) ?: "B"
        lvlXpPct = prefs.getInt("lvl_xp_pct", 64).coerceIn(0, 100)
        lvlStreakDays = prefs.getInt("lvl_streak_days", 5)
        floorsToday = prefs.getInt("floors_today", 0).coerceAtLeast(0)
        lvlAcwr = prefs.getFloat("lvl_acwr", 1.08f)
        radarAxes = RemkComplicationHelper.readRadarAxes(prefs)

        targetKcal = prefs.getInt("personal_target_kcal", 2400).let { if (it in 1100..4600) it else 2400 }
        eatenKcalToday = prefs.getInt("eaten_kcal_today", 1150).coerceIn(0, targetKcal)
        targetProt = prefs.getInt("macro_target_p", 160)
        targetCarbs = prefs.getInt("macro_target_c", 260)
        targetFat = prefs.getInt("macro_target_f", 75)
        eatenProt = prefs.getInt("macro_eaten_p", 82)
        eatenCarbs = prefs.getInt("macro_eaten_c", 120)
        eatenFat = prefs.getInt("macro_eaten_f", 34)
        targetWaterL = prefs.getFloat("water_target_l", 3.0f).coerceIn(1.5f, 6.0f)
        for (q in 0..2) questDone[q] = prefs.getBoolean("quest_done_$q", false)

        try {
            val rawPins = prefs.getString("seat_pins_map_json", "{}") ?: "{}"
            val pObj = JSONObject(rawPins)
            val ks = pObj.keys()
            while (ks.hasNext()) {
                val k = ks.next(); val v = pObj.optString(k, "").trim()
                if (v.isNotEmpty()) seatPinsMap[k.lowercase(Locale.GERMANY)] = v
            }
        } catch (e: Exception) {}

        try {
            val rawPlan = prefs.getString("custom_watch_plan_json", "") ?: ""
            if (rawPlan.isNotEmpty()) applyCompactPlanV385(rawPlan, planJustImported = false)
        } catch (e: Exception) {}

        try {
            val mapObj = JSONObject(prefs.getString("completed_sets_map_json", "{}") ?: "{}")
            trainingDays.forEachIndexed { dIdx, pair ->
                pair.second.forEach { ex ->
                    val v = maxOf(mapObj.optInt("${dIdx}_${ex.id}", 0), mapObj.optInt(ex.id, 0))
                    if (v > ex.doneSets) ex.doneSets = v.coerceIn(0, ex.sets)
                }
            }
        } catch (e: Exception) {}

        weightStep = prefs.getFloat("weight_step", 2.5f)
        currentDayIdx = prefs.getInt("day_idx", 0).coerceIn(0, (trainingDays.size - 1).coerceAtLeast(0))
        val exList = trainingDays[currentDayIdx].second
        currentExIdx = prefs.getInt("cur_ex_idx", 0).coerceIn(0, (exList.size - 1).coerceAtLeast(0))
        val curEx = exList[currentExIdx]
        currentSetIdx = prefs.getInt("cur_set_idx", (curEx.doneSets + 1).coerceAtMost(curEx.sets))
        val sameEx = (prefs.getString("cur_ex_id", "") == curEx.id)
        val (k, r) = sanitizeExerciseWeightAndReps(
            curEx.name,
            if (sameEx) prefs.getFloat("cur_kg", curEx.kg) else curEx.kg,
            if (sameEx) prefs.getInt("cur_reps", curEx.targetReps) else curEx.targetReps
        )
        liveKg = k; liveReps = r
        todayMovedVolumeKg = prefs.getInt("today_volume_kg", 0)
    }

    private fun saveWatchStateAndRefreshAll() {
        val dayPair = trainingDays[currentDayIdx]
        val exList = dayPair.second
        val curEx = exList[currentExIdx.coerceIn(0, (exList.size - 1).coerceAtLeast(0))]
        val openKcal = getPersonalOpenKcal()

        val mapObj = JSONObject()
        trainingDays.forEachIndexed { dIdx, pair ->
            pair.second.forEach { ex ->
                if (ex.doneSets > 0) { mapObj.put("${dIdx}_${ex.id}", ex.doneSets); mapObj.put(ex.id, ex.doneSets) }
            }
        }

        prefs.edit()
            .putFloat("weight_step", weightStep)
            .putInt("day_idx", currentDayIdx)
            .putInt("cur_ex_idx", currentExIdx)
            .putInt("cur_set_idx", currentSetIdx)
            .putInt("cur_total_sets", curEx.sets)
            .putInt("total_sets_today", exList.sumOf { it.sets })
            .putString("cur_ex_id", curEx.id)
            .putString("cur_ex_name", curEx.name)
            .putString("cur_prev_ref", curEx.prevRef)
            .putInt("today_volume_kg", todayMovedVolumeKg)
            .putFloat("cur_kg", liveKg)
            .putInt("cur_reps", liveReps)
            .putInt("personal_target_kcal", targetKcal)
            .putInt("eaten_kcal_today", eatenKcalToday)
            .putInt("open_kcal", openKcal)
            .putFloat("water_target_l", targetWaterL)
            .putInt("floors_today", floorsToday)
            .putBoolean("phone_rest_day", phoneRestDay)
            .putBoolean("manual_rest_override", manualRestDayOverride)
            .putBoolean("phone_workout_running", phoneWorkoutRunning)
            .putLong("phone_rest_end_ms", phoneRestEndMs)
            .putInt("macro_target_p", targetProt).putInt("macro_target_c", targetCarbs).putInt("macro_target_f", targetFat)
            .putInt("macro_eaten_p", eatenProt).putInt("macro_eaten_c", eatenCarbs).putInt("macro_eaten_f", eatenFat)
            .putInt("lvl_overall", lvlOverall).putString("lvl_rank_code", lvlRankCode).putInt("lvl_xp_pct", lvlXpPct)
            .putInt("lvl_streak_days", lvlStreakDays).putFloat("lvl_acwr", lvlAcwr)
            .putString("lvl_radar_csv", radarAxes.joinToString(",") { it.toInt().toString() })
            .putString("completed_sets_map_json", mapObj.toString())
            .apply()

        RemkTileHelper.requestAllTilesRefresh(this)
        RemkComplicationService.requestUpdateAll(this)
    }

    /**
     * Vollständiger v38.3 compactPlan-Parser:
     * k, ek, p, tc, tf, ep, ec, ef, tw, fl, lv, rk, st, xpPct, rad, w, slot, d, m, sh!
     */
    private fun applyCompactPlanV385(jsonStr: String, planJustImported: Boolean): Boolean {
        return try {
            val obj = JSONObject(jsonStr)
            val incK = obj.optInt("k", targetKcal)
            targetKcal = if (incK in 1100..4600) incK else 2400
            if (obj.has("ek")) eatenKcalToday = obj.optInt("ek", eatenKcalToday).coerceIn(0, targetKcal)
            if (obj.has("p")) targetProt = obj.optInt("p", targetProt).coerceIn(40, 350)
            if (obj.has("tc")) targetCarbs = obj.optInt("tc", targetCarbs).coerceIn(30, 700)
            if (obj.has("tf")) targetFat = obj.optInt("tf", targetFat).coerceIn(20, 200)
            if (obj.has("ep")) eatenProt = obj.optInt("ep", eatenProt).coerceAtLeast(0)
            if (obj.has("ec")) eatenCarbs = obj.optInt("ec", eatenCarbs).coerceAtLeast(0)
            if (obj.has("ef")) eatenFat = obj.optInt("ef", eatenFat).coerceAtLeast(0)
            if (obj.has("tw")) {
                val twVal = obj.optDouble("tw", targetWaterL.toDouble()).toFloat()
                if (twVal in 1.5f..6.0f) targetWaterL = twVal
            }
            if (obj.has("fl")) floorsToday = maxOf(floorsToday, obj.optInt("fl", 0).coerceAtLeast(0))
            if (obj.has("lv")) lvlOverall = obj.optInt("lv", lvlOverall).coerceIn(1, 60)
            if (obj.has("rk")) lvlRankCode = obj.optString("rk", RemkComplicationHelper.computeRankCode(lvlOverall)).ifEmpty { RemkComplicationHelper.computeRankCode(lvlOverall) }
            if (obj.has("xpPct")) lvlXpPct = obj.optInt("xpPct", lvlXpPct).coerceIn(0, 100)
            if (obj.has("st")) lvlStreakDays = obj.optInt("st", lvlStreakDays).coerceAtLeast(0)
            activePartnerSlot = obj.optString("slot", activePartnerSlot).ifEmpty { "p1" }

            val radArr = obj.optJSONArray("rad")
            if (radArr != null && radArr.length() >= 6) {
                radarAxes = FloatArray(6) { i -> radArr.optDouble(i, 50.0).toFloat().coerceIn(5f, 100f) }
            }

            val dArr = obj.optJSONArray("d")
            if (dArr != null && dArr.length() > 0) {
                val newDays = mutableListOf<Pair<String, MutableList<WatchExercise>>>()
                for (i in 0 until dArr.length()) {
                    val dObj = dArr.optJSONObject(i) ?: continue
                    val dTitle = dObj.optString("t", "Tag ${i + 1}")
                    val eArr = dObj.optJSONArray("e")
                    val exList = mutableListOf<WatchExercise>()
                    val seen = mutableSetOf<String>()
                    if (eArr != null) {
                        for (j in 0 until eArr.length()) {
                            val eObj = eArr.optJSONObject(j) ?: continue
                            val exName = eObj.optString("n", "Übung ${j + 1}").trim()
                            val norm = exName.lowercase(Locale.GERMANY)
                            if (seen.contains(norm)) continue
                            seen.add(norm)
                            val setsVal = eObj.optInt("s", 3).coerceAtLeast(1)
                            val (wVal, rVal) = sanitizeExerciseWeightAndReps(exName, eObj.optDouble("w", 0.0).toFloat(), eObj.optInt("r", 10))
                            val defPrev = if (isIsometricOrTimedExercise(exName)) "BW×${rVal}s" else if (wVal <= 0f) "BW×$rVal" else "${fmtKg(wVal)}×$rVal"
                            val rawPrev = eObj.optString("p", defPrev)
                            val isUni = (eObj.optInt("u", 0) == 1) || eObj.optBoolean("u", false)
                            exList.add(WatchExercise(eObj.optString("i", "ex_${i}_$j"), exName, setsVal, rVal, wVal, rawPrev, isUni, eObj.optInt("ds", 0).coerceIn(0, setsVal)))
                        }
                    }
                    if (exList.isNotEmpty()) newDays.add(dTitle to exList)
                }
                if (newDays.isNotEmpty()) {
                    trainingDays = newDays
                }
            }

            // v38.5: 1:1 Smartphone Live-Fokus Felder (ad, rest, ae, as, run, rst)
            if (obj.has("rest")) {
                val incRest = (obj.optInt("rest", 0) == 1) || obj.optBoolean("rest", false)
                if (incRest != phoneRestDay) {
                    phoneRestDay = incRest
                    if (!incRest) manualRestDayOverride = false
                }
            }
            if (obj.has("run")) {
                phoneWorkoutRunning = (obj.optInt("run", 0) == 1) || obj.optBoolean("run", false)
            }
            if (obj.has("rst")) {
                val incRst = obj.optLong("rst", 0L)
                phoneRestEndMs = if (incRst > System.currentTimeMillis()) incRst else 0L
            }

            val idleMs = System.currentTimeMillis() - lastTouchTimestampMs
            val canApplyLiveFocus = planJustImported && (idleMs > 3500L)
            if (canApplyLiveFocus && trainingDays.isNotEmpty()) {
                if (obj.has("ad") && !manualRestDayOverride) {
                    val incAd = obj.optInt("ad", currentDayIdx)
                    if (incAd in trainingDays.indices) currentDayIdx = incAd
                }
                val exListNow = trainingDays[currentDayIdx.coerceIn(0, trainingDays.size - 1)].second
                if (obj.has("ae") && exListNow.isNotEmpty()) {
                    val incAe = obj.optInt("ae", currentExIdx)
                    if (incAe in exListNow.indices) currentExIdx = incAe
                }
                if (exListNow.isNotEmpty()) {
                    val ex = exListNow[currentExIdx.coerceIn(0, exListNow.size - 1)]
                    if (obj.has("as")) {
                        val incAs = obj.optInt("as", currentSetIdx)
                        currentSetIdx = (if (incAs <= 0) 1 else incAs).coerceIn(1, ex.sets)
                    }
                    liveKg = ex.kg; liveReps = ex.targetReps
                    prefs.edit().putFloat("cur_kg", ex.kg).putInt("cur_reps", ex.targetReps).putString("cur_ex_id", ex.id).apply()
                }
            } else if (planJustImported && trainingDays.isNotEmpty()) {
                val dI = currentDayIdx.coerceIn(0, trainingDays.size - 1)
                val eI = currentExIdx.coerceIn(0, trainingDays[dI].second.size - 1)
                val ex = trainingDays[dI].second[eI]
                liveKg = ex.kg; liveReps = ex.targetReps
                prefs.edit().putFloat("cur_kg", ex.kg).putInt("cur_reps", ex.targetReps).putString("cur_ex_id", ex.id).apply()
            }

            val mArr = obj.optJSONArray("m")
            if (mArr != null && mArr.length() > 0) {
                val tempMeals = mutableListOf<WatchMeal>()
                for (i in 0 until mArr.length()) {
                    val mObj = mArr.optJSONObject(i) ?: continue
                    val mTitle = mObj.optString("n", mObj.optString("t", "Gericht"))
                    val cloudDone = (mObj.optInt("dn", 0) == 1) || mObj.optBoolean("dn", false) || mObj.optBoolean("d", false)
                    tempMeals.add(WatchMeal(mObj.optString("s", "Mahlzeit"), mTitle, mObj.optInt("k", 520).coerceAtLeast(100), cloudDone || prefs.getBoolean("meal_done_$i", false)))
                }
                if (tempMeals.isNotEmpty()) { dailyMeals.clear(); dailyMeals.addAll(tempMeals) }
            }

            val sArr = obj.optJSONArray("sh")
            if (sArr != null && sArr.length() > 0) {
                shoppingItems.clear()
                for (i in 0 until sArr.length()) {
                    val itemObj = sArr.optJSONObject(i)
                    if (itemObj != null) {
                        val sTitle = itemObj.optString("n", itemObj.optString("title", "")).trim()
                        val sDone = (itemObj.optInt("dn", 0) == 1) || itemObj.optBoolean("dn", false) || prefs.getBoolean("shop_done_$i", false)
                        if (sTitle.isNotEmpty()) shoppingItems.add(WatchShopItem(i, sTitle, sDone))
                    } else {
                        val sTxt = sArr.optString(i, "").trim()
                        if (sTxt.isNotEmpty() && !sTxt.startsWith("{")) shoppingItems.add(WatchShopItem(i, sTxt, prefs.getBoolean("shop_done_$i", false)))
                    }
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun triggerBackgroundCloudPull(silent: Boolean, forceFull: Boolean = false) {
        if (isSyncInProgress || !WearOfflineSyncQueue.isPaired(this)) return
        isSyncInProgress = true

        WearOfflineSyncQueue.pullCloudStateToWatchAsync(this, forceFullPull = forceFull || !silent) { ok, unchanged, cloudObj ->
            runOnUiThread {
                isSyncInProgress = false
                lastCloudSyncOk = ok
                if (ok && unchanged) {
                    if (!silent) {
                        WearOfflineSyncQueue.pushWatchStateToCloudAsync(this)
                        Toast.makeText(this, "✓ Alles aktuell (v38.8 Sync)", Toast.LENGTH_SHORT).show()
                    }
                    return@runOnUiThread
                }

                if (ok && cloudObj != null) {
                    val planRaw = cloudObj.opt("watchPlanCompactJson")
                    val planJson = when (planRaw) {
                        is JSONObject -> planRaw.toString()
                        is String -> planRaw
                        else -> ""
                    }
                    val pinsJson = cloudObj.optString("seatPinsMap", "")
                    val cSets = cloudObj.optInt("doneSetsToday", -1)
                    val cWater = cloudObj.optDouble("drankLiters", -1.0)
                    val cEatenKcal = cloudObj.optInt("eatenKcalToday", -1)
                    val cFloors = cloudObj.optInt("floorsToday", -1)

                    val sig = "${planJson.hashCode()}_${pinsJson.hashCode()}_${cSets}_${cWater}_${cEatenKcal}_${cFloors}"
                    val changed = (sig != lastCloudDataSignature)
                    lastCloudDataSignature = sig

                    if (planJson.startsWith("{") && applyCompactPlanV385(planJson, planJustImported = true)) {
                        prefs.edit().putString("custom_watch_plan_json", planJson).apply()
                        WearOfflineSyncQueue.markRealCloudDataLoaded(this)
                    }
                    if (pinsJson.startsWith("{")) prefs.edit().putString("seat_pins_map_json", pinsJson).apply()
                    if (cSets >= 0) prefs.edit().putInt("done_sets_today", maxOf(prefs.getInt("done_sets_today", 0), cSets)).apply()
                    if (cWater >= 0.0) prefs.edit().putFloat("drank_liters", maxOf(prefs.getFloat("drank_liters", 0f), cWater.toFloat())).apply()
                    if (cEatenKcal in 0..4600) {
                        eatenKcalToday = cEatenKcal
                        prefs.edit().putInt("eaten_kcal_today", cEatenKcal).apply()
                    }
                    if (cFloors >= 0) {
                        floorsToday = maxOf(floorsToday, cFloors)
                        prefs.edit().putInt("floors_today", floorsToday)
            .putBoolean("phone_rest_day", phoneRestDay)
            .putBoolean("manual_rest_override", manualRestDayOverride)
            .putBoolean("phone_workout_running", phoneWorkoutRunning)
            .putLong("phone_rest_end_ms", phoneRestEndMs).apply()
                    }

                    saveWatchStateAndRefreshAll()
                    // Sofortiger Zifferblatt-Refresh nach jedem Sync!
                    RemkComplicationService.requestUpdateAll(this)

                    // v38.5: Wenn auf dem Smartphone ein Pausen-Timer (rst > now) läuft -> direkt Countdown anzeigen!
                    val remPhoneRestSec = ((phoneRestEndMs - System.currentTimeMillis()) / 1000L).toInt()
                    val idleMs = System.currentTimeMillis() - lastTouchTimestampMs
                    if (remPhoneRestSec in 3..300 && restSecondsLeft <= 0 && !cardioRunning && idleMs > 3500L) {
                        showHomeHub = false
                        activePage = 0
                        startRestCountdown(remPhoneRestSec)
                    } else if ((changed && idleMs > 3500L) || !silent) {
                        renderCurrentScreen()
                    }
                    if (!silent) Toast.makeText(this, "✓ v38.8 Live-Sync erfolgreich!", Toast.LENGTH_SHORT).show()
                } else if (!silent) {
                    Toast.makeText(this, "⚠ Offline-Queue aktiv", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // =========================================================================
    // KINETISCHE UI-HELPER (TACTILE PRESS, SWIPE-RIGHT, AUTO-CLOSE RULER & HAPTIK)
    // =========================================================================
    @SuppressLint("ClickableViewAccessibility")
    private fun attachTactilePress(view: View) {
        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(75).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(150).setInterpolator(OvershootInterpolator(1.5f)).start()
            }
            false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachSwipeRightAction(view: View, onSwipeCheck: () -> Unit) {
        var sx = 0f; var swiping = false
        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = ev.x; swiping = false; v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(70).start() }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - sx
                    if (dx > dp(16)) { swiping = true; v.parent?.requestDisallowInterceptTouchEvent(true); v.translationX = dx.coerceAtMost(dp(72).toFloat()) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(130).start()
                    if (swiping && ev.actionMasked == MotionEvent.ACTION_UP && (ev.x - sx) > dp(42)) {
                        v.animate().translationX(dp(120).toFloat()).alpha(0f).setDuration(150).withEndAction { onSwipeCheck() }.start()
                        return@setOnTouchListener true
                    } else v.animate().translationX(0f).setDuration(160).setInterpolator(OvershootInterpolator(1.3f)).start()
                    swiping = false
                }
            }
            false
        }
    }

    private fun buildGlassPillBtn(label: String, bgHex: String, txtHex: String, fontSp: Float, borderHex: String? = null, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label; setTextColor(Color.parseColor(txtHex)); textSize = spScaled(fontSp); setSingleLine(true); ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
            background = roundedBg(bgHex, borderHex ?: bgHex, 18); setPadding(dp(8), dp(6), dp(8), dp(6))
            attachTactilePress(this); setOnClickListener { triggerVibration(18); onClick() }
        }
    }

    private fun buildHomeReturnChip(): View {
        return buildGlassPillBtn("🏠 Home-Menü", "#060910", "#00E5FF", 10.5f, borderHex = "#00E5FF") {
            showHomeHub = true; renderCurrentScreen(zoomEntrance = true)
        }.apply { layoutParams = LinearLayout.LayoutParams(dp(118), dp(30)).apply { topMargin = dp(6) } }
    }

    private fun buildBottomPageDotsStrip(): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) }
        for (i in 0 until totalPages) {
            val active = (i == activePage)
            row.addView(TextView(this).apply {
                text = if (active) "●" else "•"; setTextColor(Color.parseColor(if (active) "#00E5FF" else "#334155"))
                textSize = spScaled(if (active) 9.5f else 11.5f); gravity = Gravity.CENTER; setPadding(dp(3), 0, dp(3), 0)
                setOnClickListener { triggerVibration(14); activePage = i; renderCurrentScreen() }
            })
        }
        return row
    }

    private fun buildAutoCloseNumberLine(isKg: Boolean): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = roundedBg("#060910", if (isKg) "#FF6B00" else "#14F195", 16, strokeDp = 2); setPadding(dp(5), dp(4), dp(5), dp(4))
        }
        val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val track = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        var activeChip: View? = null

        if (isKg) {
            val step = if (activeEnv == "gym") 2.5f else 2.0f
            val stops = mutableListOf(0f)
            var w = step; while (w <= 120f) { stops.add(w); w += step }
            var wb = 125f; while (wb <= 200f) { stops.add(wb); wb += 5f }
            for (v in stops) {
                val sel = abs(v - liveKg) < 0.25f
                val chip = TextView(this).apply {
                    text = if (v == 0f) "BW" else fmtKg(v); setTextColor(Color.parseColor(if (sel) "#05070B" else "#FFFFFF"))
                    textSize = spScaled(if (sel) 14.5f else 12.5f); setSingleLine(true); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
                    background = roundedBg(if (sel) "#FF6B00" else "#121926", if (sel) "#FFFFFF" else "#2B3B55", 11); setPadding(dp(10), dp(7), dp(10), dp(7))
                    setOnClickListener { triggerVibration(20); setExactWeight(v, autoClose = true) }
                }
                track.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(2), 0, dp(2), 0) })
                if (sel) activeChip = chip
            }
        } else {
            val stops = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 14, 15, 16, 18, 20, 25, 30, 45, 60)
            for (r in stops) {
                val sel = (r == liveReps)
                val chip = TextView(this).apply {
                    text = "$r"; setTextColor(Color.parseColor(if (sel) "#05070B" else "#FFFFFF"))
                    textSize = spScaled(if (sel) 14.5f else 12.5f); setSingleLine(true); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD); fontFeatureSettings = "tnum"
                    background = roundedBg(if (sel) "#14F195" else "#121926", if (sel) "#FFFFFF" else "#2B3B55", 11); setPadding(dp(11), dp(7), dp(11), dp(7))
                    setOnClickListener { triggerVibration(20); setExactReps(r, autoClose = true) }
                }
                track.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(2), 0, dp(2), 0) })
                if (sel) activeChip = chip
            }
        }
        hScroll.addView(track)
        box.addView(hScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (activeChip != null) hScroll.post { hScroll.scrollTo((activeChip.left - hScroll.width / 2 + activeChip.width / 2).coerceAtLeast(0), 0) }
        box.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) }
        return box
    }

    private fun roundedBg(fillHex: String, strokeHex: String, radiusDp: Int, strokeDp: Int = 1): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), Color.parseColor(strokeHex))
        }
    }

    private fun formatDeInt(v: Int): String = try { NumberFormat.getIntegerInstance(Locale.GERMANY).format(v) } catch (e: Exception) { v.toString() }
    private fun fmtKg(v: Float): String = if (v % 1f == 0f) v.toInt().toString() else v.toString().replace(".", ",")
    // v38.8 Responsive Skalierung für alle Wear OS Uhren (40mm 192dp bis 47mm Ultra 240dp)
    private val screenMinDp: Float
        get() {
            val dm = resources.displayMetrics
            val minPx = min(dm.widthPixels, dm.heightPixels).toFloat()
            return (minPx / dm.density.coerceAtLeast(1f)).coerceIn(170f, 300f)
        }

    private val uiScale: Float
        get() = (screenMinDp / 225f).coerceIn(0.82f, 1.12f)

    private fun spScaled(baseSp: Float): Float {
        val rawFs = resources.configuration.fontScale.coerceAtLeast(0.85f)
        val clampedFs = rawFs.coerceIn(0.85f, 1.12f)
        return (baseSp * uiScale * (clampedFs / rawFs)).coerceAtLeast(7.5f)
    }

    private fun dp(value: Int): Int {
        if (value == 0) return 0
        val px = (value * resources.displayMetrics.density * uiScale).roundToInt()
        return if (value > 0 && px == 0) 1 else if (value < 0 && px == 0) -1 else px
    }

    private fun dp(value: Float): Int {
        if (value == 0f) return 0
        val px = (value * resources.displayMetrics.density * uiScale).roundToInt()
        return if (value > 0f && px == 0) 1 else if (value < 0f && px == 0) -1 else px
    }

    private fun triggerVibration(durationMs: Long) {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (vib != null && vib.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vib.vibrate(VibrationEffect.createOneShot(durationMs, 180))
                else { @Suppress("DEPRECATION") vib.vibrate(durationMs) }
            }
        } catch (e: Exception) {}
    }

    private fun triggerWaterHaptic() {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (vib != null && vib.hasVibrator()) {
                val p = longArrayOf(0, 18, 42, 28)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vib.vibrate(VibrationEffect.createWaveform(p, -1))
                else { @Suppress("DEPRECATION") vib.vibrate(p, -1) }
            }
        } catch (e: Exception) {}
    }

    private fun triggerSetPowerHaptic() {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (vib != null && vib.hasVibrator()) {
                val p = longArrayOf(0, 24, 38, 62)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vib.vibrate(VibrationEffect.createWaveform(p, -1))
                else { @Suppress("DEPRECATION") vib.vibrate(p, -1) }
            }
        } catch (e: Exception) {}
    }

    private fun triggerRestAlarmPattern() {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (vib != null && vib.hasVibrator()) {
                val pattern = longArrayOf(0, 240, 110, 240, 110, 420)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vib.vibrate(VibrationEffect.createWaveform(pattern, -1))
                else { @Suppress("DEPRECATION") vib.vibrate(pattern, -1) }
            }
        } catch (e: Exception) {}
    }

    override fun onDestroy() {
        syncHandler.removeCallbacks(autoSyncRunnable)
        restTimer?.cancel(); wodTimer?.cancel(); cardioTimer?.cancel(); hrRecoveryTimer?.cancel()
        AutoRunDetectorService.manualSessionActiveInApp = false
        try { sensorManager?.unregisterListener(this) } catch (e: Exception) {}
        try { locationManager?.removeUpdates(this) } catch (e: Exception) {}
        super.onDestroy()
    }
}
