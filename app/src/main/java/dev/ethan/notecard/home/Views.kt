package dev.ethan.notecard.home

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One icon: an app, a pinned shortcut or a folder, with its label underneath. Drawn by hand
 * (no ImageView + TextView pair) so a page of them is cheap to draw while swiping.
 */
@SuppressLint("ViewConstructor")
class IconView(private val a: HomeActivity, private val onWallpaper: Boolean) : View(a) {
    enum class Kind { APP, SHORTCUT, FOLDER, MISSING }

    var kind = Kind.APP
        private set
    /** The layout item this shows (0 for an app in the drawer). */
    var itemId = 0L
        private set
    var app: AppInfo? = null
        private set
    var label: String = ""
        private set
    var showLabel = true
        set(v) { field = v; invalidate() }

    /** Called when you long-press and then move: start dragging this icon. */
    var onDragOut: ((IconView) -> Unit)? = null

    private val iconPx = a.dp(if (onWallpaper) 56 else 52)
    private var bmp: Bitmap? = null
    private val mini = arrayOfNulls<Bitmap>(4)
    private var token = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = a.dpf(12.5f)
        typeface = a.look.tag
        color = if (onWallpaper) a.look.homeText else a.look.onSurface
        if (onWallpaper && a.look.homeShadow != 0) setShadowLayer(a.dpf(2.5f), 0f, a.dpf(0.8f), a.look.homeShadow)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()

    /** The apps whose notifications put a dot on this icon (one app, or a folder's apps). */
    private var dotRefs: List<Pair<String, Long>> = emptyList()
    private var dot = false

    /** Checks for notifications again (Dots changed). */
    fun refreshDot() {
        val d = dotRefs.any { Dots.has(it.first, it.second) }
        if (d != dot) { dot = d; invalidate() }
    }

    init {
        isClickable = true
        isLongClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun bindApp(info: AppInfo, shownLabel: String, id: Long) {
        kind = Kind.APP; app = info; label = shownLabel; itemId = id
        dotRefs = listOf(info.ref.pkg to info.ref.user); dot = dotRefs.any { Dots.has(it.first, it.second) }
        contentDescription = (if (info.isWork) "$shownLabel, work" else shownLabel) + (if (dot) ", has notifications" else "")
        val t = ++token
        bmp = a.icons.cached("app:${info.ref.key}", iconPx)
        if (bmp == null) a.icons.app(info, iconPx) { b -> if (t == token) { bmp = b; invalidate() } }
        invalidate()
    }

    fun bindShortcut(id: Long, shownLabel: String, icon: Bitmap?) {
        kind = Kind.SHORTCUT; app = null; label = shownLabel; itemId = id; bmp = icon; token++
        dotRefs = emptyList(); dot = false
        contentDescription = shownLabel
        invalidate()
    }

    fun setShortcutIcon(b: Bitmap?) { bmp = b; invalidate() }

    fun bindMissing(id: Long, shownLabel: String) {
        kind = Kind.MISSING; app = null; label = shownLabel; itemId = id; bmp = null; token++
        dotRefs = emptyList(); dot = false
        contentDescription = "$shownLabel, not available"
        invalidate()
    }

    fun bindFolder(id: Long, name: String, apps: List<AppInfo>, count: Int) {
        kind = Kind.FOLDER; app = null; label = name; itemId = id; bmp = null
        dotRefs = apps.map { it.ref.pkg to it.ref.user }; dot = dotRefs.any { Dots.has(it.first, it.second) }
        contentDescription = (if (name.isBlank()) "Folder" else "Folder: $name") + ", $count apps"
        val t = ++token
        val px = (iconPx * 0.36f).toInt()
        for (i in 0 until 4) {
            mini[i] = null
            val info = apps.getOrNull(i) ?: continue
            mini[i] = a.icons.cached("app:${info.ref.key}", px)
            if (mini[i] == null) a.icons.app(info, px) { b -> if (t == token) { mini[i] = b; invalidate() } }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val lh = if (showLabel && label.isNotEmpty()) text.fontSpacing else 0f
        val gap = if (lh > 0) a.dpf(6f) else 0f
        val total = iconPx + gap + lh
        val top = max(0f, (height - total) / 2f)
        val left = (width - iconPx) / 2f
        dst.set(left, top, left + iconPx, top + iconPx)
        when (kind) {
            Kind.FOLDER -> drawFolder(canvas)
            Kind.MISSING -> {
                fill.color = Look.withAlpha(if (onWallpaper) a.look.homeText else a.look.onSurfaceMuted, 0.35f)
                canvas.drawOval(dst, fill)
            }
            else -> bmp?.let { canvas.drawBitmap(it, null, dst, paint) } ?: run {
                fill.color = Look.withAlpha(if (onWallpaper) a.look.homeText else a.look.onSurfaceMuted, 0.15f)
                canvas.drawOval(dst, fill)
            }
        }
        if (dot) {
            // A notification dot in the theme's accent, ringed so it shows on any icon.
            val r = iconPx * 0.11f
            val cx = dst.right - r * 0.9f; val cy = dst.top + r * 0.9f
            fill.color = a.look.surface; canvas.drawCircle(cx, cy, r * 1.3f, fill)
            fill.color = a.look.accent; canvas.drawCircle(cx, cy, r, fill)
        }
        if (lh > 0) {
            val shown = TextUtils.ellipsize(label, text, width - a.dpf(8f), TextUtils.TruncateAt.END).toString()
            val w = text.measureText(shown)
            canvas.drawText(shown, (width - w) / 2f, top + iconPx + gap - text.ascent(), text)
        }
    }

    private fun drawFolder(canvas: Canvas) {
        fill.color = a.look.folderFill
        canvas.drawOval(dst, fill)
        val s = iconPx * 0.36f
        val g = iconPx * 0.06f
        val ox = dst.centerX() - s - g / 2
        val oy = dst.centerY() - s - g / 2
        for (i in 0 until 4) {
            val b = mini[i] ?: continue
            val x = ox + (i % 2) * (s + g)
            val y = oy + (i / 2) * (s + g)
            canvas.drawBitmap(b, null, RectF(x, y, x + s, y + s), paint)
        }
    }

    // Press feedback, and long-press-then-move starts a drag.
    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private val slop = ViewConfiguration.get(a).scaledTouchSlop

    override fun performLongClick(): Boolean {
        longPressed = true
        return super.performLongClick()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; longPressed = false
                animate().scaleX(0.92f).scaleY(0.92f).setDuration(110).start()
            }
            MotionEvent.ACTION_MOVE -> if (longPressed && onDragOut != null && abs(e.x - downX) + abs(e.y - downY) > slop * 1.5f) {
                longPressed = false
                animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                onDragOut?.invoke(this)
                cancelLongPress()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(120).start()
        }
        return super.onTouchEvent(e)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Button"
        info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, "Options"))
    }
}

/** A grid of cols x rows cells. Children say where they sit with [Cell] layout params. */
class CellLayout(private val a: HomeActivity, val cols: Int, val rows: Int, val page: Int) : ViewGroup(a) {
    class Cell(val x: Int, val y: Int, val w: Int = 1, val h: Int = 1) : LayoutParams(-1, -1)

    /** Long-press on an empty spot. */
    var onEmptyLongPress: ((CellLayout, Int, Int) -> Unit)? = null

    val cellW: Int get() = (width - paddingLeft - paddingRight) / cols
    val cellH: Int get() = (height - paddingTop - paddingBottom) / rows

    private var hoverX = -1
    private var hoverY = -1
    private var hoverFolder = false
    private val hoverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = a.dpf(2f) }
    private val hoverFill = Paint(Paint.ANTI_ALIAS_FLAG)

    init { setWillNotDraw(false); isMotionEventSplittingEnabled = false }

    fun add(v: View, x: Int, y: Int, w: Int = 1, h: Int = 1) = addView(v, Cell(x, y, w, h))

    fun cellAt(px: Float, py: Float): Pair<Int, Int> {
        val cw = max(1, cellW); val ch = max(1, cellH)
        val x = ((px - paddingLeft) / cw).toInt().coerceIn(0, cols - 1)
        val y = ((py - paddingTop) / ch).toInt().coerceIn(0, rows - 1)
        return x to y
    }

    fun childAt(x: Int, y: Int): View? {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val p = c.layoutParams as? Cell ?: continue
            if (x >= p.x && x < p.x + p.w && y >= p.y && y < p.y + p.h) return c
        }
        return null
    }

    fun setHover(x: Int, y: Int, folder: Boolean) {
        if (x == hoverX && y == hoverY && folder == hoverFolder) return
        hoverX = x; hoverY = y; hoverFolder = folder
        invalidate()
    }

    fun clearHover() = setHover(-1, -1, false)

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        val h = MeasureSpec.getSize(hSpec)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight) / cols
        val ch = (h - paddingTop - paddingBottom) / rows
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val p = c.layoutParams as? Cell ?: Cell(0, 0)
            c.measure(MeasureSpec.makeMeasureSpec(cw * p.w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch * p.h, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = cellW; val ch = cellH
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val p = c.layoutParams as? Cell ?: continue
            val x = paddingLeft + p.x * cw
            val y = paddingTop + p.y * ch
            c.layout(x, y, x + cw * p.w, y + ch * p.h)
        }
    }

    override fun checkLayoutParams(p: LayoutParams?) = p is Cell
    override fun generateDefaultLayoutParams(): LayoutParams = Cell(0, 0)

    override fun onDraw(canvas: Canvas) {
        if (hoverX < 0) return
        val cw = cellW.toFloat(); val ch = cellH.toFloat()
        val l = paddingLeft + hoverX * cw; val t = paddingTop + hoverY * ch
        val inset = a.dpf(6f)
        val r = RectF(l + inset, t + inset, l + cw - inset, t + ch - inset)
        val base = if (a.look.darkTextOnWallpaper) a.look.homeText else android.graphics.Color.WHITE
        hoverFill.color = Look.withAlpha(base, if (hoverFolder) 0.30f else 0.14f)
        hoverPaint.color = Look.withAlpha(base, 0.55f)
        val rad = min(cw, ch) / 4f
        canvas.drawRoundRect(r, rad, rad, hoverFill)
        canvas.drawRoundRect(r, rad, rad, hoverPaint)
    }

    // Long-press on empty space.
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(a).scaledTouchSlop
    private val longPress = Runnable {
        val (x, y) = cellAt(downX, downY)
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        onEmptyLongPress?.invoke(this, x, y)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                if (onEmptyLongPress != null) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return true
    }
}

/**
 * The home screen pages, side by side. Swipe left and right between them; the wallpaper scrolls
 * along (live wallpapers that follow the pages do).
 */
class Workspace(private val a: HomeActivity) : ViewGroup(a) {
    /** Which child is showing. Children before [lead] aren't home pages (the NoteCard page). */
    var index = 0
        private set
    /** How many pages come before the first home page (1 when the NoteCard page is on). */
    var lead = 0
    /** The home page showing: 0 is the first, -1 is the NoteCard page. */
    val page: Int get() = index - lead
    var onPageChanged: ((Int) -> Unit)? = null

    private val scroller = OverScroller(a)
    private var velocity: VelocityTracker? = null
    private val slop = ViewConfiguration.get(a).scaledPagingTouchSlop
    private val minFling = ViewConfiguration.get(a).scaledMinimumFlingVelocity * 3
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false
    private val wallpaper = WallpaperManager.getInstance(a)

    /** Home pages (not counting the NoteCard page). */
    val pageCount: Int get() = childCount - lead

    fun pageView(i: Int): CellLayout? = getChildAt(i + lead) as? CellLayout

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec); val h = MeasureSpec.getSize(hSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t)
        if (changed && w > 0) { scrollTo(index.coerceIn(0, max(0, childCount - 1)) * w, 0); updateWallpaper() }
    }

    /** Jumps (or slides) to home page [p] (-1: the NoteCard page). */
    fun snapTo(p: Int, animate: Boolean = true) = snapToIndex(p + lead, animate)

    fun snapToIndex(i: Int, animate: Boolean = true) {
        val target = i.coerceIn(0, max(0, childCount - 1))
        val changed = target != index
        index = target
        if (width == 0) return
        if (animate) {
            scroller.forceFinished(true)
            scroller.startScroll(scrollX, 0, target * width - scrollX, 0, 320)
            postInvalidateOnAnimation()
        } else { scroller.forceFinished(true); scrollTo(target * width, 0); updateWallpaper() }
        if (changed) onPageChanged?.invoke(page)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, 0)
            updateWallpaper()
            postInvalidateOnAnimation()
        }
    }

    private fun updateWallpaper() {
        val n = childCount
        val token = windowToken ?: return
        try {
            val step = if (n > 1) 1f / (n - 1) else 0f
            wallpaper.setWallpaperOffsetSteps(step, 1f)
            val x = if (n > 1 && width > 0) (scrollX.toFloat() / (width * (n - 1))).coerceIn(0f, 1f) else 0.5f
            wallpaper.setWallpaperOffsets(token, x, 0.5f)
        } catch (_: Exception) { }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; dragging = false
                if (!scroller.isFinished) { scroller.forceFinished(true); dragging = true }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(e.x - downX); val dy = abs(e.y - downY)
                if (!dragging && childCount > 1 && dx > slop && dx > dy * 1.2f) { dragging = true; lastX = e.x; parent?.requestDisallowInterceptTouchEvent(true) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (velocity == null) velocity = VelocityTracker.obtain()
        velocity?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = e.x; return true }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    if (abs(e.x - downX) > slop && childCount > 1) { dragging = true; parent?.requestDisallowInterceptTouchEvent(true) } else return true
                }
                val dx = lastX - e.x
                lastX = e.x
                val maxX = max(0, (childCount - 1) * width)
                // A little resistance past the first and last page.
                val nx = scrollX + dx
                val resisted = if (nx < 0 || nx > maxX) scrollX + dx / 3f else nx
                scrollTo(resisted.toInt().coerceIn(-width / 4, maxX + width / 4), 0)
                updateWallpaper()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    velocity?.computeCurrentVelocity(1000)
                    val vx = velocity?.xVelocity ?: 0f
                    val w = max(1, width)
                    val target = when {
                        vx < -minFling -> index + 1
                        vx > minFling -> index - 1
                        else -> (scrollX + w / 2) / w
                    }
                    snapToIndex(target)
                }
                dragging = false
                velocity?.recycle(); velocity = null
            }
        }
        return true
    }
}

/** The dots under the pages. Hidden when there's only one page. */
class PageDots(private val a: HomeActivity) : View(a) {
    /** Dots before this are the NoteCard page, drawn as a ring. */
    var lead = 0
    var count = 1
        set(v) { field = v; visibility = if (v > 1) VISIBLE else INVISIBLE; invalidate() }
    var current = 0
        set(v) { field = v; invalidate(); contentDescription = if (v < lead) "NoteCard page" else "Page ${v - lead + 1} of ${count - lead}" }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        if (count < 2) return
        val r = a.dpf(3.2f); val gap = a.dpf(12f)
        val total = (count - 1) * gap
        var x = (width - total) / 2f
        for (i in 0 until count) {
            p.color = Look.withAlpha(a.look.homeText, if (i == current) 0.95f else 0.4f)
            if (i < lead) {
                p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.6f
                canvas.drawCircle(x, height / 2f, r * 1.1f, p)
                p.style = Paint.Style.FILL
            } else canvas.drawCircle(x, height / 2f, if (i == current) r * 1.15f else r, p)
            x += gap
        }
    }
}
