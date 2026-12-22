package com.example.portable_translator

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View

/**
 * Pass-through overlay view rendered with FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE
 * so gameplay taps pass straight through while translated text boxes remain visible.
 */
class TranslationOverlayView(context: Context) : View(context) {
    private var blocks: List<TranslatedBlock> = emptyList()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 16, 18, 26)
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 0, 229, 255)
        style = Paint.Style.STROKE
        strokeWidth = dpToPx(1f)
    }

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = spToPx(12f)
    }

    private val boxPadding = dpToPx(4f)
    private val cornerRadius = dpToPx(6f)
    private val rectF = RectF()

    fun setBlocks(newBlocks: List<TranslatedBlock>) {
        blocks = newBlocks
        invalidate()
    }

    fun clear() {
        if (blocks.isEmpty()) return
        blocks = emptyList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (blocks.isEmpty()) return

        for (block in blocks) {
            val left = (block.bounds.left - boxPadding).coerceAtLeast(0f)
            val top = (block.bounds.top - boxPadding).coerceAtLeast(0f)
            val right = (block.bounds.right + boxPadding).coerceAtMost(width.toFloat())
            val bottom = (block.bounds.bottom + boxPadding).coerceAtMost(height.toFloat())

            val availableWidth = (right - left - boxPadding * 2).toInt().coerceAtLeast(dpToPx(48f).toInt())
            val layout = StaticLayout.Builder
                .obtain(block.translatedText, 0, block.translatedText.length, textPaint, availableWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.05f)
                .setIncludePad(false)
                .build()

            val finalRight = (left + availableWidth + boxPadding * 2).coerceAtMost(width.toFloat())
            val finalBottom = maxOf(bottom, top + layout.height + boxPadding * 2).coerceAtMost(height.toFloat())

            rectF.set(left, top, finalRight, finalBottom)
            canvas.drawRoundRect(rectF, cornerRadius, cornerRadius, bgPaint)
            canvas.drawRoundRect(rectF, cornerRadius, cornerRadius, borderPaint)

            canvas.save()
            canvas.translate(left + boxPadding, top + boxPadding)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun dpToPx(dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
}
