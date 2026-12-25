package com.example.huaweisplit

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Saved app pairs, at most [MAX], in the user's order. No names: the card shows icons and app labels. */
class PresetStore(context: Context) {
    data class Preset(
        val left: String,
        val leftLabel: String,
        val right: String,
        val rightLabel: String,
    )

    private val sp = context.getSharedPreferences("huaweisplit_presets", Context.MODE_PRIVATE)

    /** At most [MAX]; a third pair saved by an older version is no longer shown. */
    fun all(): List<Preset> = allStored().take(MAX)

    private fun allStored(): List<Preset> {
        val json = JSONArray(sp.getString(KEY, "[]"))
        return (0 until json.length()).map { i ->
            val o = json.getJSONObject(i)
            Preset(o.getString("left"), o.getString("leftLabel"), o.getString("right"), o.getString("rightLabel"))
        }
    }

    val isFull get() = all().size >= MAX

    /** Adds the pair unless the list is full or the same pair is already saved. */
    fun add(preset: Preset): Boolean {
        val list = all()
        if (list.size >= MAX || list.any { it.left == preset.left && it.right == preset.right }) return false
        save(list + preset)
        return true
    }

    fun remove(index: Int) = save(all().toMutableList().apply { removeAt(index) })

    /** Moves the preset at [index] by [delta] (-1 = up, +1 = down). */
    fun move(index: Int, delta: Int) {
        val list = all().toMutableList()
        val target = index + delta
        if (target !in list.indices) return
        list.add(target, list.removeAt(index))
        save(list)
    }

    private fun save(list: List<Preset>) {
        val json = JSONArray()
        list.forEach {
            json.put(JSONObject().apply {
                put("left", it.left)
                put("leftLabel", it.leftLabel)
                put("right", it.right)
                put("rightLabel", it.rightLabel)
            })
        }
        sp.edit().putString(KEY, json.toString()).apply()
    }

    companion object {
        const val MAX = 2
        private const val KEY = "presets"
    }
}
