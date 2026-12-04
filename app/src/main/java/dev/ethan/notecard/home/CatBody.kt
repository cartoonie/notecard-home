package dev.ethan.notecard.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.PowerManager
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.ethan.notecard.C
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The cat, whole: NoteCard's black cat with a body, living on the NoteCard page.
 *
 * It sits, washes, stretches, naps and wanders across the page on its own. Tap it and it looks at
 * you; hold it and it purrs. When a card comes near it perks up and watches; [happy] makes it
 * pleased (a save), [squint] makes it squint (a wrong password).
 *
 * It's drawn in the current NoteCard theme: the theme's eye colour, a rim of the theme's light,
 * an outfit for the themes that have one (a Santa hat, a mop-top, a boa…), and a drawing style:
 * pixel art in the game themes, inked like a comic in Sunday Funnies, glass in Furtiger Aero.
 * In battery saver it just sits still.
 */
@SuppressLint("ViewConstructor")
class CatBody(ctx: Context) : View(ctx) {
    enum class Act { SIT, WALK, WASH, STRETCH, SLEEP, LOOK, PURR, WATCH, HAPPY, SQUINT }

    enum class Style { SMOOTH, PIXEL, INK, GLASS }

    private val d = resources.displayMetrics.density
    private val rnd = Random(System.nanoTime())
    var act = Act.SIT
        private set
    private var actLeft = 3f          // seconds left in the current act
    private var t = 0f                // seconds since start
    private var x = 0.5f              // where it stands, 0..1 across the stage
    private var dir = 1f              // which way it faces (1 right, -1 left)
    private var target = 0.5f
    private var blink = 0f
    private var nextBlink = 2.5f
    private var last = 0L
    private var running = false
    private val still: Boolean get() = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true

    // Theme bits, read once (the launcher restarts when the theme changes).
    private val eye = C.AMBER
    private val rim = C.alpha(C.GEM, 0.55f)
    private val fur = if (C.light) Color.parseColor("#1b1820") else Color.parseColor("#0e0c12")
    private val style = when {
        C.style == C.POLY || C.style == C.DUAL || C.style == C.ARCADE || C.style == C.BLOCKS || C.style == C.MMO -> Style.PIXEL
        C.funnies || C.style == C.PAPER -> Style.INK
        C.aero -> Style.GLASS
        else -> Style.SMOOTH
    }
    private val outfit = when {
        C.festive -> "santa"
        C.pop -> "moptop"
        C.glam -> "boa"
        C.kawaii -> "bow"
        C.dig -> "miner"
        C.term -> "headphones"
        C.vintage -> "bowtie"
        C.ritual -> "sigil"
        C.mmo -> "helmet"
        C.lab -> "goggles"
        else -> "collar"
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private var pixels: Bitmap? = null
    private var pixelCanvas: Canvas? = null
    private val pixelPaint = Paint().apply { isFilterBitmap = false }

    init {
        isClickable = true
        contentDescription = "The cat. Tap to say hi, hold to pet"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    // ------------------------------------------------------------------ what it does

    /** A card is near (reader mode is on): ears up, watching. */
    fun watch(on: Boolean) { if (on) set(Act.WATCH, 6f) else if (act == Act.WATCH) set(Act.SIT, 2f) }
    fun happy() { set(Act.HAPPY, 2.5f); performHapticFeedback(HapticFeedbackConstants.CONFIRM) }
    fun squint() = set(Act.SQUINT, 2f)
    /** Petted from the "pet the cat" command. */
    fun purr() { set(Act.PURR, 4f); performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }

    private fun set(a: Act, secs: Float) { act = a; actLeft = secs; invalidate() }

    private fun nextAct() {
        if (still) { set(Act.SIT, 999f); return }
        val hour = java.time.LocalTime.now().hour
        val sleepy = hour >= 23 || hour < 6
        val r = rnd.nextFloat()
        when {
            sleepy && r < 0.6f -> set(Act.SLEEP, 20f + rnd.nextFloat() * 20f)
            r < 0.30f -> { target = 0.15f + rnd.nextFloat() * 0.7f; dir = if (target > x) 1f else -1f; set(Act.WALK, 8f) }
            r < 0.50f -> set(Act.WASH, 3f + rnd.nextFloat() * 2f)
            r < 0.62f -> set(Act.STRETCH, 2.2f)
            r < 0.75f -> set(Act.SLEEP, 10f + rnd.nextFloat() * 15f)
            else -> set(Act.SIT, 3f + rnd.nextFloat() * 4f)
        }
    }

    private fun step(dt: Float) {
        t += dt
        actLeft -= dt
        if (act == Act.WALK) {
            val speed = 0.09f * dt
            if (abs(target - x) <= speed) { x = target; set(Act.SIT, 2f + rnd.nextFloat() * 2f) }
            else x += speed * dir
        }
        if (actLeft <= 0f && !(act == Act.PURR && touching)) nextAct()
        nextBlink -= dt
        if (nextBlink <= 0f) { blink = 0.16f; nextBlink = 2f + rnd.nextFloat() * 4f }
        if (blink > 0f) blink -= dt
    }

    // ------------------------------------------------------------------ touch

    private var downAt = 0L
    private var touching = false
    private val hold = Runnable { set(Act.PURR, 999f); performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); announceForAccessibility("Purr") }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { touching = true; downAt = System.currentTimeMillis(); postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong()); return true }
            MotionEvent.ACTION_MOVE -> if (act == Act.PURR && System.currentTimeMillis() % 300 < 20) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            MotionEvent.ACTION_UP -> {
                touching = false
                removeCallbacks(hold)
                if (act == Act.PURR) set(Act.HAPPY, 1.5f)
                else { dir = if (e.x > x * width) 1f else -1f; set(Act.LOOK, 2f); performClick() }
            }
            MotionEvent.ACTION_CANCEL -> { touching = false; removeCallbacks(hold); if (act == Act.PURR) set(Act.SIT, 2f) }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    // ------------------------------------------------------------------ the frame loop

    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; last = 0L; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); running = false }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); running = v == VISIBLE && isAttachedToWindow; if (running) { last = 0L; postInvalidateOnAnimation() } }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, 0.1f)
        last = now
        step(dt)
        if (style == Style.PIXEL) drawPixel(canvas) else drawCat(canvas, width.toFloat(), height.toFloat(), 1f)
        if (running && (!still || act != Act.SIT)) postInvalidateOnAnimation()
    }

    /** Pixel art: the same cat drawn small, then scaled up without smoothing. */
    private fun drawPixel(canvas: Canvas) {
        val scale = max(2f, 4f * d / 2.6f)
        val w = max(1, (width / scale).toInt()); val h = max(1, (height / scale).toInt())
        var b = pixels
        if (b == null || b.width != w || b.height != h) { b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); pixels = b; pixelCanvas = Canvas(b) }
        b.eraseColor(Color.TRANSPARENT)
        p.isAntiAlias = false; stroke.isAntiAlias = false
        drawCat(pixelCanvas!!, w.toFloat(), h.toFloat(), 1f / scale)
        p.isAntiAlias = true; stroke.isAntiAlias = true
        canvas.drawBitmap(b, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), pixelPaint)
    }

    // ------------------------------------------------------------------ drawing

    /** Draws the cat on a w x h stage. [k] scales the stroke widths (for pixel art). */
    private fun drawCat(cv: Canvas, w: Float, h: Float, k: Float) {
        val s = min(h / 1.25f, w / 2.4f)            // the cat's size unit
        val ground = h * 0.92f
        val cx = (s * 0.9f + x * (w - s * 1.8f))
        val breathe = sin(t * 2.2f) * 0.012f * s
        val walkPhase = if (act == Act.WALK) t * 9f else 0f
        val bob = if (act == Act.WALK) abs(sin(walkPhase)) * 0.03f * s else 0f

        cv.save()
        cv.translate(cx, 0f)
        cv.scale(dir, 1f)

        // Shadow
        p.shader = null; p.color = C.alpha(Color.BLACK, 0.25f)
        cv.drawOval(-s * 0.55f, ground - s * 0.05f, s * 0.6f, ground + s * 0.05f, p)

        val sleeping = act == Act.SLEEP
        val stretching = act == Act.STRETCH
        val bodyTop = ground - (if (sleeping) s * 0.38f else s * 0.62f) - bob
        val rear = if (stretching) ground - s * 0.72f else bodyTop

        // Tail: a sway; up and curled when happy, wrapped round when sleeping.
        stroke.color = fur; stroke.strokeWidth = s * 0.11f
        path.reset()
        val tailBaseX = -s * 0.42f
        val tailBaseY = ground - s * 0.25f
        path.moveTo(tailBaseX, tailBaseY)
        when {
            sleeping -> path.cubicTo(-s * 0.7f, ground, s * 0.1f, ground + s * 0.02f, s * 0.45f, ground - s * 0.05f)
            act == Act.HAPPY || act == Act.PURR || act == Act.WATCH ->
                path.cubicTo(-s * 0.75f, tailBaseY - s * 0.3f, -s * 0.6f, tailBaseY - s * 0.95f, -s * 0.38f + sin(t * 6f) * s * 0.05f, tailBaseY - s * 0.9f)
            else -> {
                val sw = sin(t * 1.6f) * s * 0.18f
                path.cubicTo(-s * 0.85f, tailBaseY, -s * 0.9f + sw, tailBaseY - s * 0.45f, -s * 0.7f + sw * 1.4f, tailBaseY - s * 0.62f)
            }
        }
        cv.drawPath(path, stroke)

        // Body
        bodyPaint(cv, s)
        if (sleeping) {
            cv.drawOval(-s * 0.55f, bodyTop, s * 0.45f, ground, p)
        } else {
            path.reset()
            path.moveTo(-s * 0.48f, ground)
            path.cubicTo(-s * 0.6f, rear, -s * 0.2f, bodyTop - s * 0.05f, s * 0.15f, bodyTop + s * 0.02f)
            path.cubicTo(s * 0.45f, bodyTop + s * 0.1f, s * 0.42f, ground - s * 0.2f, s * 0.38f, ground)
            path.close()
            cv.drawPath(path, p)
            // Legs: front pair (walking swings them), back paws
            stroke.color = fur; stroke.strokeWidth = s * 0.11f
            val swing = sin(walkPhase) * s * 0.08f
            val frontY = if (stretching) ground - s * 0.02f else ground
            cv.drawLine(s * 0.22f, bodyTop + s * 0.25f, s * 0.24f + swing, frontY, stroke)
            cv.drawLine(s * 0.34f, bodyTop + s * 0.25f, s * 0.36f - swing, frontY, stroke)
            if (stretching) cv.drawLine(s * 0.3f, ground - s * 0.03f, s * 0.6f, ground - s * 0.03f, stroke)
            cv.drawOval(-s * 0.48f, ground - s * 0.08f, -s * 0.2f, ground + s * 0.02f, p)
        }
        p.shader = null

        // Head
        val headR = s * 0.27f
        val hx = if (sleeping) s * 0.28f else if (stretching) s * 0.45f else s * 0.28f
        val hy = when {
            sleeping -> ground - s * 0.22f
            stretching -> ground - s * 0.25f
            act == Act.WASH -> bodyTop - s * 0.12f + sin(t * 5f) * s * 0.02f
            else -> bodyTop - s * 0.18f + breathe
        }
        bodyPaint(cv, s)
        cv.drawCircle(hx, hy, headR, p)
        // Ears: up when watching, back when squinting
        val earUp = when (act) { Act.WATCH, Act.LOOK -> 1.15f; Act.SQUINT -> 0.75f; else -> 1f }
        path.reset()
        path.moveTo(hx - headR * 0.85f, hy - headR * 0.3f)
        path.lineTo(hx - headR * 0.75f, hy - headR * 1.45f * earUp)
        path.lineTo(hx - headR * 0.15f, hy - headR * 0.85f)
        path.close()
        path.moveTo(hx + headR * 0.85f, hy - headR * 0.3f)
        path.lineTo(hx + headR * 0.7f, hy - headR * 1.45f * earUp)
        path.lineTo(hx + headR * 0.15f, hy - headR * 0.85f)
        path.close()
        cv.drawPath(path, p)
        p.shader = null

        // Wash: a paw up to the face
        if (act == Act.WASH) {
            bodyPaint(cv, s)
            cv.drawCircle(hx + headR * 0.6f, hy + headR * 0.5f + sin(t * 8f) * headR * 0.25f, headR * 0.3f, p)
            p.shader = null
        }

        // Rim light in the theme's colour, so a black cat reads on a dark theme.
        if (style != Style.INK) {
            stroke.color = rim; stroke.strokeWidth = max(1f, 1.4f * d * k)
            cv.drawArc(hx - headR, hy - headR, hx + headR, hy + headR, 200f, 120f, false, stroke)
        }

        drawFace(cv, hx, hy, headR, k)
        drawOutfit(cv, hx, hy, headR, s, bodyTop, k)

        cv.restore()

        // Zzz and purr notes, unflipped
        if (act == Act.SLEEP) {
            p.color = C.alpha(C.TEXT, 0.7f); p.textSize = s * 0.18f
            val z = (t % 3f) / 3f
            cv.drawText("z", cx + dir * s * 0.5f, ground - s * (0.6f + z * 0.4f), p)
            cv.drawText("z", cx + dir * s * 0.65f, ground - s * (0.8f + z * 0.4f), p.apply { textSize = s * 0.14f })
        }
        if (act == Act.PURR) {
            p.color = C.alpha(C.GEM, 0.8f); p.textSize = s * 0.16f
            val z = (t % 1.5f) / 1.5f
            cv.drawText("purr", cx - s * 0.2f, ground - s * (1.0f + z * 0.25f), p)
        }
    }

    private fun bodyPaint(cv: Canvas, s: Float) {
        when (style) {
            Style.INK -> { p.shader = null; p.color = Color.parseColor("#1a1a1a") }
            Style.GLASS -> {
                p.color = Color.WHITE
                p.shader = RadialGradient(0f, -s * 0.6f, s * 1.2f, intArrayOf(C.alpha(Color.parseColor("#2a3a55"), 0.92f), C.alpha(fur, 0.95f)), null, Shader.TileMode.CLAMP)
            }
            else -> { p.shader = null; p.color = fur }
        }
    }

    private fun drawFace(cv: Canvas, hx: Float, hy: Float, r: Float, k: Float) {
        val ey = hy + r * 0.05f
        val ex = r * 0.42f
        val ew = r * 0.24f
        val closed = blink > 0f || act == Act.SLEEP
        p.shader = null
        when {
            act == Act.HAPPY || act == Act.PURR -> {
                // ^ ^
                stroke.color = eye; stroke.strokeWidth = max(1f, r * 0.12f)
                for (sx in floatArrayOf(-ex, ex)) { path.reset(); path.moveTo(hx + sx - ew, ey + ew * 0.4f); path.lineTo(hx + sx, ey - ew * 0.5f); path.lineTo(hx + sx + ew, ey + ew * 0.4f); cv.drawPath(path, stroke) }
            }
            closed -> {
                stroke.color = C.alpha(eye, 0.7f); stroke.strokeWidth = max(1f, r * 0.08f)
                for (sx in floatArrayOf(-ex, ex)) cv.drawLine(hx + sx - ew, ey, hx + sx + ew, ey, stroke)
            }
            else -> {
                val open = when (act) { Act.SQUINT -> 0.35f; Act.WATCH, Act.LOOK -> 1.25f; else -> 1f }
                for (sx in floatArrayOf(-ex, ex)) {
                    // glow
                    p.color = C.alpha(eye, 0.25f)
                    cv.drawOval(hx + sx - ew * 1.5f, ey - ew * 1.1f * open, hx + sx + ew * 1.5f, ey + ew * 1.1f * open, p)
                    p.color = eye
                    cv.drawOval(hx + sx - ew, ey - ew * 0.75f * open, hx + sx + ew, ey + ew * 0.75f * open, p)
                    // slit pupil, drifting a little
                    p.color = Color.parseColor("#0a0808")
                    val drift = sin(t * 0.7f) * ew * 0.25f
                    val pw = if (act == Act.WATCH || act == Act.LOOK) ew * 0.45f else ew * 0.22f
                    cv.drawOval(hx + sx + drift - pw, ey - ew * 0.7f * open, hx + sx + drift + pw, ey + ew * 0.7f * open, p)
                }
            }
        }
        // nose
        p.color = C.alpha(eye, 0.55f)
        cv.drawCircle(hx + r * 0.0f, hy + r * 0.42f, max(1f, r * 0.07f), p)
    }

    private fun drawOutfit(cv: Canvas, hx: Float, hy: Float, r: Float, s: Float, bodyTop: Float, k: Float) {
        p.shader = null
        when (outfit) {
            "santa" -> {
                p.color = Color.parseColor("#c8283a")
                path.reset(); path.moveTo(hx - r * 0.9f, hy - r * 0.55f); path.quadTo(hx, hy - r * 2.1f, hx + r * 1.2f, hy - r * 1.3f)
                path.lineTo(hx + r * 0.9f, hy - r * 0.55f); path.close(); cv.drawPath(path, p)
                p.color = Color.WHITE
                cv.drawRoundRect(hx - r * 1.0f, hy - r * 0.75f, hx + r * 1.0f, hy - r * 0.45f, r * 0.15f, r * 0.15f, p)
                cv.drawCircle(hx + r * 1.2f, hy - r * 1.3f, r * 0.2f, p)
            }
            "moptop" -> {
                p.color = Color.parseColor("#2b1d14")
                cv.drawArc(hx - r * 1.1f, hy - r * 1.15f, hx + r * 1.1f, hy + r * 0.6f, 180f, 180f, true, p)
            }
            "boa" -> {
                for (i in 0..8) {
                    p.color = if (i % 2 == 0) Color.parseColor("#ff5fa2") else Color.parseColor("#ff8cc0")
                    val a = PI.toFloat() * (0.1f + i * 0.1f)
                    cv.drawCircle(hx + cos(a) * r * 1.0f, hy + r * 0.95f + sin(a) * r * 0.2f, r * 0.22f, p)
                }
            }
            "bow" -> {
                p.color = Color.parseColor("#ff9ec7")
                val bx = hx + r * 0.55f; val by = hy - r * 0.85f
                cv.drawOval(bx - r * 0.45f, by - r * 0.2f, bx, by + r * 0.2f, p)
                cv.drawOval(bx, by - r * 0.2f, bx + r * 0.45f, by + r * 0.2f, p)
                p.color = Color.parseColor("#ff6fa8"); cv.drawCircle(bx, by, r * 0.1f, p)
            }
            "miner", "helmet" -> {
                p.color = if (outfit == "miner") Color.parseColor("#e8b400") else Color.parseColor("#8a8f98")
                cv.drawArc(hx - r * 1.0f, hy - r * 1.05f, hx + r * 1.0f, hy + r * 0.3f, 180f, 180f, true, p)
                if (outfit == "miner") { p.color = Color.parseColor("#fff6c0"); cv.drawCircle(hx + r * 0.2f, hy - r * 0.75f, r * 0.17f, p) }
            }
            "headphones" -> {
                stroke.color = C.GEM; stroke.strokeWidth = max(1f, r * 0.14f)
                cv.drawArc(hx - r * 1.05f, hy - r * 1.15f, hx + r * 1.05f, hy + r * 0.9f, 200f, 140f, false, stroke)
                p.color = C.GEM
                cv.drawRoundRect(hx - r * 1.15f, hy - r * 0.25f, hx - r * 0.8f, hy + r * 0.35f, r * 0.1f, r * 0.1f, p)
                cv.drawRoundRect(hx + r * 0.8f, hy - r * 0.25f, hx + r * 1.15f, hy + r * 0.35f, r * 0.1f, r * 0.1f, p)
            }
            "bowtie" -> {
                p.color = Color.parseColor("#7a4a2a")
                val by = hy + r * 1.05f
                path.reset(); path.moveTo(hx, by); path.lineTo(hx - r * 0.4f, by - r * 0.2f); path.lineTo(hx - r * 0.4f, by + r * 0.2f); path.close()
                path.moveTo(hx, by); path.lineTo(hx + r * 0.4f, by - r * 0.2f); path.lineTo(hx + r * 0.4f, by + r * 0.2f); path.close()
                cv.drawPath(path, p)
            }
            "goggles" -> {
                stroke.color = Color.parseColor("#d9e6ef"); stroke.strokeWidth = max(1f, r * 0.12f)
                cv.drawCircle(hx - r * 0.42f, hy - r * 0.35f, r * 0.26f, stroke)
                cv.drawCircle(hx + r * 0.42f, hy - r * 0.35f, r * 0.26f, stroke)
            }
            "sigil" -> {
                p.color = C.GEM
                cv.drawCircle(hx, hy + r * 1.05f, r * 0.16f, p)
                stroke.color = C.alpha(C.GEM, 0.8f); stroke.strokeWidth = max(1f, r * 0.06f)
                cv.drawLine(hx - r * 0.6f, hy + r * 0.92f, hx + r * 0.6f, hy + r * 0.92f, stroke)
            }
            else -> {
                // A collar in the theme's accent, with a little tag.
                stroke.color = C.GEM; stroke.strokeWidth = max(1f, r * 0.13f)
                cv.drawArc(hx - r * 0.75f, hy + r * 0.45f, hx + r * 0.75f, hy + r * 1.05f, 20f, 140f, false, stroke)
                p.color = C.AMBER; cv.drawCircle(hx, hy + r * 1.08f, r * 0.11f, p)
            }
        }
    }
}
