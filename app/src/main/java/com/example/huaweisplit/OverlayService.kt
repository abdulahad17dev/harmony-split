package com.example.huaweisplit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

/**
 * Floating glass button on the left or right screen edge. Tap → a glass card grows out of the
 * button (the user's design, 2026-12-20):
 *   rows 1–2: saved pairs | ratio      tap = open; drag up/down = reorder; fast long swipe right = delete
 *   row 3:    "Выберите"  | ratio      pick two apps, they open, nothing is saved
 *   ⇄ at the bottom.
 * A ratio tap only remembers the choice; the next pair opens at it (running apps keep Huawei's size).
 */
class OverlayService : Service() {
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val prefs by lazy { Prefs(this) }
    private val density by lazy { resources.displayMetrics.density }
    private var button: View? = null
    private var buttonParams: WindowManager.LayoutParams? = null
    private var overlay: FrameLayout? = null
    private var card: LinearLayout? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        addButton()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        removeOverlay()
        button?.let { runCatching { wm.removeView(it) } }
        button = null
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * density).toInt()

    private fun glass(radiusDp: Int, strength: Float = 1f, tint: Int = 0) =
        GlassDrawable(radiusDp * density, density, strength, tint)

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Red Split", NotificationManager.IMPORTANCE_MIN))
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Red Split")
            .setContentText("Плавающая кнопка включена")
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun overlayParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width, height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    // ------------------------------------------------------------------ press animation

    /** Liquid-glass press: the element shrinks a little and lights up, then springs back. */
    private fun View.pressIn() {
        animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE).setDuration(110).setInterpolator(DecelerateInterpolator()).start()
        (background as? GlassDrawable)?.boost = 1.6f
    }

    private fun View.pressOut() {
        animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(OvershootInterpolator(3f)).start()
        (background as? GlassDrawable)?.boost = 1f
    }

    /** Click with the press animation. */
    @SuppressLint("ClickableViewAccessibility")
    private fun View.tap(onClick: () -> Unit) {
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.pressIn()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.pressOut()
            }
            false
        }
        setOnClickListener { onClick() }
    }

    // ------------------------------------------------------------------ floating button

    @SuppressLint("ClickableViewAccessibility")
    private fun addButton() {
        val size = dp(BUTTON_DP)
        val screen = wm.maximumWindowMetrics.bounds
        val params = overlayParams(size, size).apply {
            y = (prefs.buttonY.takeIf { it >= 0 } ?: (screen.height() / 2 - size / 2)).coerceIn(0, screen.height() - size)
            x = edgeX(prefs.buttonX.takeIf { it >= 0 } ?: screen.width(), size, screen.width())
        }
        val view = GlassButtonView(this)
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y
                    moved = false
                    v.pressIn()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) {
                        params.x = (startX + dx.toInt()).coerceIn(0, screen.width() - size)
                        params.y = (startY + dy.toInt()).coerceIn(0, screen.height() - size)
                        wm.updateViewLayout(view, params)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.pressOut()
                    if (moved) {
                        snapToEdge(view, params, size, screen.width())
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        showPresets()
                    }
                }
            }
            true
        }
        wm.addView(view, params)
        button = view
        buttonParams = params
    }

    /** The button lives on the left or the right edge, never in the middle. */
    private fun edgeX(x: Int, size: Int, screenWidth: Int) =
        if (x + size / 2 < screenWidth / 2) dp(EDGE_DP) else screenWidth - size - dp(EDGE_DP)

    private fun snapToEdge(view: View, params: WindowManager.LayoutParams, size: Int, screenWidth: Int) {
        val target = edgeX(params.x, size, screenWidth)
        ValueAnimator.ofInt(params.x, target).apply {
            duration = 350
            interpolator = OvershootInterpolator(1.2f)
            addUpdateListener {
                params.x = it.animatedValue as Int
                runCatching { wm.updateViewLayout(view, params) }
            }
            start()
        }
        prefs.buttonX = target
        prefs.buttonY = params.y
    }

    /** Round clear-glass button with two light panes, the split symbol. */
    private class GlassButtonView(context: Context) : View(context) {
        private val d = context.resources.displayMetrics.density
        private val glass = GlassDrawable(1000f, d, strength = 1.1f).also { background = it }
        private val pane = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6FFFFFF.toInt()
            setShadowLayer(3f * d, 0f, d, 0x55000000)
        }
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val top = h * 0.33f
            val bottom = h * 0.67f
            val r = w * 0.05f
            rect.set(w * 0.27f, top, w * 0.44f, bottom)
            canvas.drawRoundRect(rect, r, r, pane)
            rect.set(w * 0.50f, top, w * 0.73f, bottom)
            canvas.drawRoundRect(rect, r, r, pane)
        }
    }

    // ------------------------------------------------------------------ the card

    private fun showPresets() {
        val content = presetsContent()
        showCard(content, LinearLayout.LayoutParams.WRAP_CONTENT, fromButton = true)
    }

    /** Re-draws the card in place (after reorder, delete or a ratio choice), no open animation. */
    private fun refreshPresets() {
        val c = card ?: return showPresets()
        c.removeAllViews()
        c.addView(presetsContent())
    }

    private fun presetsContent(): View {
        val store = PresetStore(this)
        val all = store.all()
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cells = arrayOfNulls<View>(PresetStore.MAX)
        SplitLauncher.RATIOS.forEachIndexed { row, ratio ->
            val left: View = when {
                row < PresetStore.MAX -> all.getOrNull(row)?.let { presetCell(store, row, it, all.size, cells) } ?: plusCell()
                else -> chooseCell()
            }
            if (row < PresetStore.MAX) cells[row] = left
            content.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
                addView(left, LinearLayout.LayoutParams(dp(CELL_W), dp(ROW_H)).apply { marginEnd = dp(GAP) })
                addView(ratioCell(ratio), LinearLayout.LayoutParams(dp(CELL_W), dp(ROW_H)))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(GAP) })
        }
        content.clipChildren = false
        content.addView(swapBar(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(SWAP_H)))
        return content
    }

    /**
     * A saved pair. Tap = open it. Drag up/down past half a row = swap with the neighbour.
     * A fast and long swipe to the right = delete (slow or short swipes spring back, so a stray
     * touch while driving does not lose a pair). Other cells stay where they are.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun presetCell(store: PresetStore, index: Int, p: PresetStore.Preset, count: Int, cells: Array<View?>): View {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = glass(CELL_RADIUS)
            addView(appCell(iconOf(p.left), p.leftLabel))
            addView(appCell(iconOf(p.right), p.rightLabel))
        }
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val step = dp(ROW_H + GAP).toFloat()
        var downX = 0f
        var downY = 0f
        var axis = 0 // 0 = none yet, 1 = horizontal, 2 = vertical
        var tracker: VelocityTracker? = null
        cell.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; axis = 0
                    tracker = VelocityTracker.obtain().also { it.addMovement(e) }
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    v.pressIn()
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(e)
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (axis == 0 && (abs(dx) > slop || abs(dy) > slop)) axis = if (abs(dx) > abs(dy)) 1 else 2
                    when (axis) {
                        1 -> {
                            v.translationX = dx.coerceAtLeast(0f)
                            v.alpha = 1f - (v.translationX / v.width).coerceIn(0f, 0.6f)
                        }
                        2 -> {
                            val min = if (index > 0) -step else -step * 0.25f
                            val max = if (index < count - 1) step else step * 0.25f
                            v.translationY = dy.coerceIn(min, max)
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tracker?.addMovement(e)
                    tracker?.computeCurrentVelocity(1000)
                    val vx = tracker?.xVelocity ?: 0f
                    tracker?.recycle()
                    tracker = null
                    val up = e.actionMasked == MotionEvent.ACTION_UP
                    when {
                        axis == 0 && up -> {
                            v.pressOut()
                            closeCard { SplitLauncher.launchPair(this, p.left, p.leftLabel, p.right, p.rightLabel) }
                        }
                        axis == 1 && up && v.translationX > v.width * DELETE_DISTANCE && vx > dp(DELETE_SPEED_DP) -> {
                            v.animate().translationX(v.width * 1.3f).alpha(0f).scaleX(0.9f).scaleY(0.9f)
                                .setDuration(220).setInterpolator(AccelerateInterpolator())
                                .withEndAction { store.remove(index); refreshPresets() }.start()
                        }
                        axis == 2 && up && abs(v.translationY) > step / 2 -> {
                            val delta = if (v.translationY < 0) -1 else 1
                            val other = cells.getOrNull(index + delta)
                            other?.animate()?.translationY(-delta * step)?.setDuration(220)?.start()
                            v.animate().translationY(delta * step).scaleX(1f).scaleY(1f).setDuration(220)
                                .withEndAction { store.move(index, delta); refreshPresets() }.start()
                            (v.background as? GlassDrawable)?.boost = 1f
                        }
                        else -> {
                            v.animate().translationX(0f).translationY(0f).alpha(1f).scaleX(1f).scaleY(1f)
                                .setDuration(320).setInterpolator(OvershootInterpolator(2f)).start()
                            (v.background as? GlassDrawable)?.boost = 1f
                        }
                    }
                }
            }
            true
        }
        return cell
    }

    /** Empty preset row: "+" → pick two apps, the pair is saved and opens. */
    private fun plusCell() = TextView(this).apply {
        text = "+"
        setTextColor(0xCCFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
        gravity = Gravity.CENTER
        shadow()
        background = glass(CELL_RADIUS, 0.7f)
        tap { showPicker(save = true) }
    }

    /** Row 3: pick any two apps; they open but are not saved. */
    private fun chooseCell() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = glass(CELL_RADIUS)
        repeat(2) {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(TextView(context).apply {
                    text = "+"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                    gravity = Gravity.CENTER
                    shadow()
                    background = glass(ICON_RADIUS, 1.3f)
                }, LinearLayout.LayoutParams(dp(PRESET_ICON_DP), dp(PRESET_ICON_DP)))
                addView(label("Выберите", LABEL_SP, maxLines = 1).apply { setPadding(dp(2), dp(4), dp(2), 0) })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        tap { showPicker(save = false) }
    }

    /** Ratio as two glass panes sized like the split. Tap = remember it for the next pair. */
    private fun ratioCell(ratio: Int): View {
        val selected = ratio == prefs.ratio
        val (l, r) = when (ratio) {
            SplitLauncher.RATIO_HUAWEI -> 1f to 2f
            50 -> 1f to 1f
            else -> 2f to 1f
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val pad = dp(8)
            setPadding(pad, pad, pad, pad)
            background = glass(CELL_RADIUS, if (selected) 1.5f else 1f, if (selected) SELECTED_TINT else 0)
            val strength = if (selected) 1.9f else 1.1f
            addView(View(context).apply { background = glass(PANE_RADIUS, strength) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, l).apply { marginEnd = dp(6) })
            addView(View(context).apply { background = glass(PANE_RADIUS, strength) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, r))
            tap {
                prefs.ratio = ratio
                postDelayed({ refreshPresets() }, 150)
            }
        }
    }

    private fun swapBar() = TextView(this).apply {
        val enabled = prefs.leftComponent != null && prefs.rightComponent != null
        text = "⇄"
        setTextColor(if (enabled) Color.WHITE else 0x66FFFFFF)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        gravity = Gravity.CENTER
        shadow()
        background = glass(SWAP_H / 2, 1.1f)
        if (enabled) tap { closeCard { SplitLauncher.swapLast(this@OverlayService) } }
    }

    /** App cell for a pair: icon with the app name under it. */
    private fun appCell(icon: Drawable?, label: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        addView(ImageView(context).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(PRESET_ICON_DP), dp(PRESET_ICON_DP)))
        addView(label(label, LABEL_SP, maxLines = 1).apply { setPadding(dp(2), dp(4), dp(2), 0) })
    }

    private fun label(text: String, sp: Float, maxLines: Int) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        gravity = Gravity.CENTER
        this.maxLines = maxLines
        ellipsize = TextUtils.TruncateAt.END
        shadow()
    }

    /** White text stays readable on clear glass over any background. */
    private fun TextView.shadow() = setShadowLayer(3f * density, 0f, density, 0x99000000.toInt())

    private fun iconOf(component: String) = runCatching {
        packageManager.getActivityIcon(ComponentName.unflattenFromString(component)!!)
    }.getOrNull()

    // ------------------------------------------------------------------ pick two apps

    /** First app (left) → second app (right) → opens; saved as a preset only when [save]. */
    private fun showPicker(save: Boolean) {
        val apps = SplitLauncher.launchableApps(this)
        val screen = wm.maximumWindowMetrics.bounds
        val title = label("", 18f, maxLines = 1).apply {
            gravity = Gravity.START
            setPadding(dp(4), 0, 0, dp(8))
        }
        val grid = GridLayout(this).apply { columnCount = COLUMNS }
        val cardWidth = (screen.width() * 0.62f).toInt()
        val cellWidth = (cardWidth - dp(CARD_PAD * 2)) / COLUMNS

        var first: SplitLauncher.App? = null
        fun fill() {
            grid.removeAllViews()
            title.text = first?.let { "Второе приложение (рядом с ${it.label})" } ?: "Первое приложение (слева)"
            apps.filter { it.component != first?.component }.forEach { app ->
                grid.addView(pickerCell(app, cellWidth) {
                    val chosen = first
                    if (chosen == null) {
                        first = app
                        fill()
                    } else {
                        if (save) PresetStore(this).add(PresetStore.Preset(chosen.component, chosen.label, app.component, app.label))
                        closeCard { SplitLauncher.launchPair(this, chosen.component, chosen.label, app.component, app.label) }
                    }
                })
            }
        }
        fill()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(ScrollView(context).apply { addView(grid) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (screen.height() * 0.55f).toInt()))
        }
        showCard(content, cardWidth, fromButton = false)
    }

    private fun pickerCell(app: SplitLauncher.App, width: Int, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(2), dp(8), dp(2), dp(8))
        layoutParams = GridLayout.LayoutParams().apply { this.width = width }
        addView(ImageView(context).apply { setImageDrawable(app.icon) }, LinearLayout.LayoutParams(dp(PICKER_ICON_DP), dp(PICKER_ICON_DP)))
        addView(label(app.label, LABEL_SP, maxLines = 2).apply { setPadding(0, dp(4), 0, 0) })
        tap(onClick)
    }

    // ------------------------------------------------------------------ glass card window

    /**
     * Full-screen overlay (lightly dimmed, a tap outside closes) with the glass card a little left
     * of the screen centre. The card grows out of the floating button with a spring and shrinks
     * back into it when closed. The car has cross-window blur off (mBlurEnabled=false), so the
     * glass is clear, not frosted.
     */
    private fun showCard(content: View, width: Int, fromButton: Boolean) {
        removeOverlay()
        val screen = wm.maximumWindowMetrics.bounds
        val pad = dp(CARD_PAD)
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = glass(CARD_RADIUS)
            clipChildren = false
            isClickable = true // taps on the card must not close it
            addView(content)
            alpha = 0f
        }
        val dim = ColorDrawable(DIM_COLOR).apply { alpha = 0 }
        val root = FrameLayout(this).apply {
            background = dim
            setOnClickListener { closeCard() }
            addView(c, FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        }
        wm.addView(root, overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))
        overlay = root
        card = c

        c.post {
            // A little left of centre (the user's wish), vertically centred.
            val left = (screen.width() * CARD_CENTER_X - c.width / 2f).toInt().coerceAtLeast(dp(EDGE_DP))
            val top = ((screen.height() - c.height) / 2).coerceAtLeast(0)
            (c.layoutParams as FrameLayout.LayoutParams).apply { leftMargin = left; topMargin = top }
            c.requestLayout()
            val bp = buttonParams
            if (fromButton && bp != null) {
                c.pivotX = (bp.x + dp(BUTTON_DP) / 2f - left)
                c.pivotY = (bp.y + dp(BUTTON_DP) / 2f - top)
            } else {
                c.pivotX = c.width / 2f
                c.pivotY = c.height / 2f
            }
            c.scaleX = OPEN_FROM; c.scaleY = OPEN_FROM
            c.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(OvershootInterpolator(1.1f)).start()
            ValueAnimator.ofInt(0, 255).apply {
                duration = 300
                addUpdateListener { dim.alpha = it.animatedValue as Int }
                start()
            }
        }
    }

    /** Shrinks the card back into the button, then runs [after] (for example a launch). */
    private fun closeCard(after: (() -> Unit)? = null) {
        val c = card
        val root = overlay
        card = null
        if (c == null || root == null) {
            removeOverlay()
            after?.invoke()
            return
        }
        after?.invoke()
        (root.background as? ColorDrawable)?.let { dim ->
            ValueAnimator.ofInt(dim.alpha, 0).apply {
                duration = 200
                addUpdateListener { dim.alpha = it.animatedValue as Int }
                start()
            }
        }
        c.animate().alpha(0f).scaleX(OPEN_FROM).scaleY(OPEN_FROM).setDuration(220).setInterpolator(AccelerateInterpolator())
            .withEndAction { if (overlay === root) removeOverlay() else runCatching { wm.removeView(root) } }.start()
    }

    private fun removeOverlay() {
        overlay?.let { runCatching { wm.removeView(it) } }
        overlay = null
        card = null
    }

    companion object {
        private const val CHANNEL = "overlay"
        private const val NOTIFICATION_ID = 1
        private const val BUTTON_DP = 52
        private const val EDGE_DP = 12
        private const val PRESET_ICON_DP = 36
        private const val PICKER_ICON_DP = 44
        private const val ICON_RADIUS = 10
        private const val LABEL_SP = 11f
        private const val CELL_W = 170
        private const val ROW_H = 74
        private const val SWAP_H = 44
        private const val GAP = 8
        private const val CARD_PAD = 16
        private const val CARD_RADIUS = 28
        private const val CELL_RADIUS = 20
        private const val PANE_RADIUS = 10
        private const val CARD_CENTER_X = 0.42f
        private const val DIM_COLOR = 0x26000000
        private const val OPEN_FROM = 0.15f
        private const val PRESS_SCALE = 0.94f
        private const val DELETE_DISTANCE = 0.45f
        private const val DELETE_SPEED_DP = 600
        private const val SELECTED_TINT = 0x4D2F8BFF
        private const val COLUMNS = 6

        fun start(context: Context) {
            context.startForegroundService(Intent(context, OverlayService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }
}
