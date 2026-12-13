package io.github.srxnvseid.goodbyedpi

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroupAdapter
import androidx.recyclerview.widget.RecyclerView

/**
 * Draws grouped dark cards (surface_1 + 1dp hairline, 16dp corners) behind each
 * run of preference rows between category headers, with hairline dividers.
 */
class PreferenceCardDecoration(context: Context) : RecyclerView.ItemDecoration() {

    private val density = context.resources.displayMetrics.density
    private val margin = (16 * density).toInt()
    private val radius = 16 * density
    private val stroke = 1 * density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.surface_1)
        style = Paint.Style.FILL
    }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.border_subtle)
        style = Paint.Style.STROKE
        strokeWidth = stroke
    }
    private val divider = Paint().apply {
        color = ContextCompat.getColor(context, R.color.border_subtle)
        strokeWidth = stroke
    }

    private fun isCategory(parent: RecyclerView, position: Int): Boolean {
        val adapter = parent.adapter as? PreferenceGroupAdapter ?: return false
        if (position < 0 || position >= adapter.itemCount) return true
        return adapter.getItem(position) is PreferenceCategory
    }

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val pos = parent.getChildAdapterPosition(view)
        outRect.left = margin
        outRect.right = margin
        if (pos != RecyclerView.NO_POSITION && !isCategory(parent, pos) && isCategory(parent, pos + 1)) {
            outRect.bottom = (8 * density).toInt()
        }
    }

    override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val count = parent.childCount
        var groupTop = Float.NaN
        var groupLeft = 0f
        var groupRight = 0f
        for (i in 0 until count) {
            val child = parent.getChildAt(i)
            val pos = parent.getChildAdapterPosition(child)
            if (pos == RecyclerView.NO_POSITION || isCategory(parent, pos)) continue

            val top = child.top + child.translationY
            val bottom = child.bottom + child.translationY
            val startsGroup = isCategory(parent, pos - 1)
            val endsGroup = isCategory(parent, pos + 1)

            if (groupTop.isNaN()) {
                groupTop = if (startsGroup) top else -radius * 2
                groupLeft = child.left.toFloat()
                groupRight = child.right.toFloat()
            }
            val lastVisible = i == count - 1
            if (endsGroup || lastVisible) {
                val groupBottom = if (endsGroup) bottom else parent.height + radius * 2
                val rect = RectF(groupLeft, groupTop, groupRight, groupBottom)
                c.drawRoundRect(rect, radius, radius, fill)
                rect.inset(stroke / 2, stroke / 2)
                c.drawRoundRect(rect, radius, radius, border)
                groupTop = Float.NaN
            }
            if (!endsGroup) {
                c.drawLine(child.left + margin.toFloat(), bottom, child.right - margin.toFloat(), bottom, divider)
            }
        }
    }
}
