package com.example.huaweisplit

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("huaweisplit", Context.MODE_PRIVATE)

    val leftComponent get() = sp.getString("left", null)
    val leftLabel get() = sp.getString("left_label", null)
    val rightComponent get() = sp.getString("right", null)
    val rightLabel get() = sp.getString("right_label", null)

    fun setLeft(component: String, label: String) = sp.edit().putString("left", component).putString("left_label", label).apply()
    fun setRight(component: String, label: String) = sp.edit().putString("right", component).putString("right_label", label).apply()

    /** Width of the left window in percent: one of [SplitLauncher.RATIOS]. */
    var ratio: Int
        get() = sp.getInt("ratio", SplitLauncher.RATIO_DEFAULT).takeIf { it in SplitLauncher.RATIOS } ?: SplitLauncher.RATIO_DEFAULT
        set(value) = sp.edit().putInt("ratio", value).apply()

    var overlayEnabled: Boolean
        get() = sp.getBoolean("overlay_enabled", false)
        set(value) = sp.edit().putBoolean("overlay_enabled", value).apply()

    var buttonX: Int
        get() = sp.getInt("button_x", -1)
        set(value) = sp.edit().putInt("button_x", value).apply()

    var buttonY: Int
        get() = sp.getInt("button_y", -1)
        set(value) = sp.edit().putInt("button_y", value).apply()
}
