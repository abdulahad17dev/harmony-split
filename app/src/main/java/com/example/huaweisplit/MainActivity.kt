package com.example.huaweisplit

import android.app.Activity
import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.view.Window
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

import android.content.ComponentName
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.View
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.LinearLayout.LayoutParams as LP

class MainActivity : Activity() {
    private val prefs by lazy { Prefs(this) }
    private val presets by lazy { PresetStore(this) }
    private lateinit var leftButton: Button
    private lateinit var rightButton: Button
    private lateinit var overlayButton: Button
    private lateinit var presetList: LinearLayout
    private lateinit var count: TextView
    private val ratios = mutableMapOf<Int, Button>()
    private val ink = Color.WHITE
    private val muted = Color.parseColor("#B5BFCE")
    private val surface = Color.parseColor("#1C212B")
    private val tile = Color.parseColor("#2A313F")
    private val red = Color.parseColor("#D92040")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(color: Int, radius: Int = 16) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun stack(horizontal: Boolean = false) = LinearLayout(this).apply {
        orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (horizontal) gravity = Gravity.CENTER_VERTICAL
    }

    private fun LinearLayout.put(child: View, weight: Float = 0f, gap: Int = 0, width: Int = -1) {
        val row = orientation == LinearLayout.HORIZONTAL
        addView(child, LP(if (row && weight > 0) 0 else width, -2, weight).apply {
            if (row) marginStart = dp(gap) else topMargin = dp(gap)
        })
    }

    private fun title(label: String, size: Float, tint: Int = ink) = TextView(this).apply {
        text = label
        textSize = size
        setTextColor(tint)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun Button.paintButton(color: Int) {
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(color, 13), null)
    }

    private fun action(label: String, color: Int = tile, click: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(ink)
        minWidth = 0
        minHeight = dp(52)
        stateListAnimator = null
        backgroundTintList = null
        paintButton(color)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener { click() }
    }

    private fun panel() = stack().apply {
        background = shape(surface, 22)
        val pad = dp(18)
        setPadding(pad, pad, pad, pad)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val wide = resources.configuration.screenWidthDp >= 800
        val root = stack().apply { setPadding(dp(18), dp(12), dp(18), dp(12)) }
        val top = stack(true)
        top.addView(ImageView(this).apply { setImageResource(R.mipmap.red_split) }, LP(dp(46), dp(46)))
        top.put(title("Red Split", 26f), 1f, 12)
        overlayButton = action("") { toggleOverlay() }
        top.put(overlayButton, width = -2)
        root.put(top)

        val editor = panel()
        val apps = stack(true)
        leftButton = action("") { pick(true) }
        rightButton = action("") { pick(false) }
        apps.put(leftButton, 1f)
        apps.put(action("⇄") {
            if (!SplitLauncher.swapLast(this)) Toast.makeText(this, "Сначала выбери пару", Toast.LENGTH_SHORT).show()
            refreshLabels()
        }.apply {
            textSize = 25f
            contentDescription = "Поменять местами и запустить"
        }, gap = 8, width = dp(52))
        apps.put(rightButton, 1f, 8)
        editor.put(apps)
        editor.put(title("Пропорции экрана", 15f, muted), gap = 16)
        val choices = stack(true)
        SplitLauncher.RATIOS.forEachIndexed { i, ratio ->
            val button = action(when (ratio) { 33 -> "1 : 2"; 67 -> "2 : 1"; else -> "1 : 1" }) {
                prefs.ratio = ratio
                refreshLabels()
            }
            ratios[ratio] = button
            choices.put(button, 1f, if (i == 0) 0 else 8)
        }
        editor.put(choices, gap = 8)
        val commands = stack(true)
        commands.put(action("Сохранить пару") { saveCurrentAsPreset() }, 1f)
        commands.put(action("Запустить", red) { launchSplit() }, 1f, 8)
        editor.put(commands, gap = 16)

        val saved = panel()
        val heading = stack(true)
        heading.put(title("Мои пары", 21f), 1f)
        count = title("", 16f, muted)
        heading.put(count, width = -2)
        saved.put(heading)
        presetList = stack()
        saved.put(presetList, gap = 12)
        val body = stack(wide)
        body.gravity = Gravity.TOP
        body.put(editor, if (wide) 1.45f else 0f)
        body.put(saved, if (wide) 1f else 0f, 16)
        root.put(body, gap = 16)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#10141C"))
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the overlay permission screen: start the button if it was requested.
        if (prefs.overlayEnabled && Settings.canDrawOverlays(this)) OverlayService.start(this)
        refreshLabels()
        refreshPresets()
    }

    private fun Button.bindApp(side: String, component: String?, label: String?) {
        text = "$side\n${label ?: "Выбрать"}"
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        val icon = component?.let { ComponentName.unflattenFromString(it) }?.let {
            runCatching { packageManager.getActivityIcon(it) }.getOrNull()
        } ?: getDrawable(android.R.drawable.ic_input_add)
        icon?.setBounds(0, 0, dp(38), dp(38))
        compoundDrawablePadding = dp(6)
        setCompoundDrawables(null, icon, null, null)
    }

    private fun refreshLabels() {
        leftButton.bindApp("Слева", prefs.leftComponent, prefs.leftLabel)
        rightButton.bindApp("Справа", prefs.rightComponent, prefs.rightLabel)
        val enabled = prefs.overlayEnabled && Settings.canDrawOverlays(this)
        overlayButton.text = if (enabled) "●  Плавающая кнопка вкл." else "○  Плавающая кнопка выкл."
        overlayButton.setTextColor(if (enabled) 0xFF82EDD0.toInt() else muted)
        ratios.forEach { (ratio, button) ->
            button.isSelected = ratio == prefs.ratio
            button.paintButton(if (button.isSelected) ink else tile)
            button.setTextColor(if (button.isSelected) surface else muted)
        }
    }

    private fun sheet(label: String, maxWidth: Int, fill: Boolean, content: LinearLayout.(Dialog) -> Unit) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val body = panel()
        val heading = stack(true)
        heading.put(title(label, 21f), 1f)
        heading.put(action("×") { dialog.dismiss() }.apply {
            textSize = 24f
            contentDescription = "Закрыть"
        }, gap = 8, width = dp(52))
        body.put(heading)
        body.content(dialog)
        dialog.setContentView(body)
        dialog.setCanceledOnTouchOutside(true)
        val win = requireNotNull(dialog.window)
        win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        win.setDimAmount(0.64f)
        dialog.show()
        val bounds = windowManager.currentWindowMetrics
        val bars = bounds.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val w = bounds.bounds.width() - bars.left - bars.right - dp(32)
        val h = bounds.bounds.height() - bars.top - bars.bottom - dp(32)
        win.setLayout(minOf(w, dp(maxWidth)), if (fill) minOf(h, dp(520)) else LP.WRAP_CONTENT)
    }

    private fun pick(left: Boolean) {
        val apps = SplitLauncher.launchableApps(this)
        val current = if (left) prefs.leftComponent else prefs.rightComponent
        sheet(if (left) "Приложение слева" else "Приложение справа", 700, true) { dialog ->
            val grid = stack()
            val columns = if (resources.configuration.screenWidthDp >= 640) 3 else 2
            apps.chunked(columns).forEachIndexed { index, group ->
                val row = stack(true)
                repeat(columns) { col ->
                    val app = group.getOrNull(col)
                    val card = if (app == null) View(this@MainActivity) else {
                        val selected = current == app.component
                        action(app.label, if (selected) red else tile) {
                            if (left) prefs.setLeft(app.component, app.label)
                            else prefs.setRight(app.component, app.label)
                            refreshLabels()
                            dialog.dismiss()
                        }.apply {
                            isSelected = selected
                            minHeight = dp(76)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER_VERTICAL or Gravity.START
                            app.icon.setBounds(0, 0, dp(38), dp(38))
                            setCompoundDrawables(app.icon, null, null, null)
                            compoundDrawablePadding = dp(10)
                            setPadding(dp(12), 0, dp(10), 0)
                        }
                    }
                    row.put(card, 1f, if (col == 0) 0 else 10)
                }
                grid.put(row, gap = if (index == 0) 0 else 10)
            }
            if (apps.isEmpty()) grid.put(title("Нет доступных приложений", 16f, muted))
            addView(ScrollView(this@MainActivity).apply { addView(grid) },
                LP(LP.MATCH_PARENT, 0, 1f).apply { topMargin = dp(14) })
        }
    }

    private fun confirmRemoval(i: Int, pair: PresetStore.Preset) {
        sheet("Удалить пару?", 440, false) { dialog ->
            put(title("${pair.leftLabel}  +  ${pair.rightLabel}", 18f, muted), gap = 12)
            val buttons = stack(true)
            buttons.put(action("Отмена") { dialog.dismiss() }, 1f)
            buttons.put(action("Удалить", red) {
                dialog.dismiss()
                if (presets.all().getOrNull(i) == pair) presets.remove(i)
                refreshPresets()
            }, 1f, 10)
            put(buttons, gap = 22)
        }
    }

    private fun launchSplit() {
        val left = prefs.leftComponent
        val right = prefs.rightComponent
        if (left == null || right == null) {
            Toast.makeText(this, "Выбери оба приложения", Toast.LENGTH_SHORT).show()
            return
        }
        if (!SplitLauncher.launchPair(this, left, prefs.leftLabel.orEmpty(), right, prefs.rightLabel.orEmpty())) Toast.makeText(this, "Не удалось открыть", Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------------ presets

    private fun saveCurrentAsPreset() {
        val left = prefs.leftComponent
        val right = prefs.rightComponent
        if (left == null || right == null) {
            Toast.makeText(this, "Сначала выбери оба приложения", Toast.LENGTH_SHORT).show()
            return
        }
        if (presets.isFull) {
            Toast.makeText(this, "Максимум ${PresetStore.MAX} пресета, удали один", Toast.LENGTH_SHORT).show()
            return
        }
        if (!presets.add(PresetStore.Preset(left, prefs.leftLabel.orEmpty(), right, prefs.rightLabel.orEmpty()))) {
            Toast.makeText(this, "Такая пара уже есть", Toast.LENGTH_SHORT).show()
        }
        refreshPresets()
    }

    private fun refreshPresets() {
        presetList.removeAllViews()
        val all = presets.all()
        count.text = "${all.size} / ${PresetStore.MAX}"
        if (all.isEmpty()) {
            presetList.put(title("Выбери два приложения и нажми «Сохранить пару». Здесь их можно будет запустить одним касанием.", 16f, muted).apply {
                setLineSpacing(dp(4).toFloat(), 1f)
            })
        }
        all.forEachIndexed { i, p ->
            val row = stack(true)
            row.put(action("${p.leftLabel}\n${p.rightLabel}") {
                SplitLauncher.launchPair(this, p.left, p.leftLabel, p.right, p.rightLabel)
                refreshLabels()
            }.apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                minHeight = dp(72)
                setPadding(dp(12), 0, dp(8), 0)
            }, 1f)
            if (all.size > 1) {
                row.put(action(if (i == 0) "↓" else "↑") {
                    presets.move(i, if (i == 0) 1 else -1)
                    refreshPresets()
                }.apply {
                    textSize = 22f
                    contentDescription = if (i == 0) "Переместить вниз" else "Переместить вверх"
                }, gap = 6, width = dp(48))
            }
            row.put(action("×") {
                confirmRemoval(i, p)
            }.apply {
                textSize = 24f
                setTextColor(0xFFFF8894.toInt())
                contentDescription = "Удалить пару"
            }, gap = 6, width = dp(48))
            presetList.put(row, gap = if (i == 0) 0 else 10)
        }
    }

    // ------------------------------------------------------------------ floating button

    private fun toggleOverlay() {
        if (prefs.overlayEnabled) {
            prefs.overlayEnabled = false
            OverlayService.stop(this)
            refreshLabels()
            return
        }
        prefs.overlayEnabled = true
        if (Settings.canDrawOverlays(this)) {
            OverlayService.start(this)
        } else {
            // The car may lack this settings screen; then the permission is granted once over adb.
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }.onFailure {
                Toast.makeText(this, "Нет разрешения «поверх других окон»", Toast.LENGTH_LONG).show()
            }
        }
        refreshLabels()
    }
}
