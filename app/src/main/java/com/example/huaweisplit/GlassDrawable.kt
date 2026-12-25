package com.example.huaweisplit

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * "Liquid glass" surface, drawn in layers (the blur of what is behind, when the system allows it,
 * comes from the window, see OverlayService.showCard):
 * 1. an almost clear white fill, a little brighter at the top;
 * 2. a soft glow along the inner edge (the lens look of thick glass);
 * 3. a sheen over the upper part;
 * 4. a thin bright rim, light at top-left and bottom-right, faint in between.
 *
 * [strength] scales the brightness: 1 for a panel, more for a selected element.
 * [tint] (ARGB, may be 0) colours the glass, for example red for "delete".
 */
class GlassDrawable(
    private val radiusPx: Float,
    private val density: Float,
    private val strength: Float = 1f,
    private val tint: Int = 0,
) : Drawable() {
    private val rect = RectF()
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * density
        maskFilter = BlurMaskFilter(4f * density, BlurMaskFilter.Blur.NORMAL)
    }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.3f * density
    }

    /** Extra light while the element is pressed (the glass "lights up" under the finger), 1 = none. */
    var boost = 1f
        set(value) {
            field = value
            if (!rect.isEmpty) shade()
            invalidateSelf()
        }

    private fun white(alpha: Float) = (alpha.coerceIn(0f, 1f) * 255).toInt() shl 24 or 0xFFFFFF

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        val half = rim.strokeWidth / 2
        rect.set(bounds.left + half, bounds.top + half, bounds.right - half, bounds.bottom - half)
        val r = radius()
        path.reset()
        path.addRoundRect(rect, r, r, Path.Direction.CW)
        shade()
    }

    private fun shade() {
        val s = strength * boost
        fill.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, white(0.20f * s), white(0.07f * s), Shader.TileMode.CLAMP)
        sheen.shader = LinearGradient(0f, rect.top, 0f, rect.top + rect.height() * 0.45f, white(0.16f * s), white(0f), Shader.TileMode.CLAMP)
        glow.color = white(0.30f * s)
        rim.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(white(0.95f), white(0.18f), white(0.12f), white(0.70f)),
            floatArrayOf(0f, 0.35f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    private fun radius() = radiusPx.coerceAtMost(minOf(rect.width(), rect.height()) / 2)

    override fun draw(canvas: Canvas) {
        if (rect.isEmpty) return
        canvas.drawPath(path, fill)
        if (tint != 0) canvas.drawPath(path, tintPaint)
        canvas.save()
        canvas.clipPath(path)
        canvas.drawRect(rect, sheen)
        canvas.drawPath(path, glow)
        canvas.restore()
        canvas.drawPath(path, rim)
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radiusPx.coerceAtMost(minOf(bounds.width(), bounds.height()) / 2f))
        outline.alpha = 0f // no system shadow under clear glass
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
