package com.sonora.tv.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

object TvUi {
    const val BG = 0xFF090A0D.toInt()
    const val PANEL = 0xFF17191F.toInt()
    const val PANEL_HI = 0xFF242730.toInt()
    const val RED = 0xFFFA3159.toInt()
    const val WHITE = 0xFFF8F8FA.toInt()
    const val MUTED = 0xFF9DA0AA.toInt()

    // Design baseline is 1280x720 px. TVs report wildly different densities
    // (a 720p panel may claim xhdpi, shrinking the dp canvas to 640x360),
    // so scale from physical width instead: 720p=1.0, 1080p=1.5, 4K=3.0.
    fun scale(context: Context): Float =
        (context.resources.displayMetrics.widthPixels / 1280f).coerceIn(0.6f, 3f)

    fun dp(context: Context, value: Float): Int = (value * scale(context) + 0.5f).toInt()

    fun textPx(context: Context, view: android.widget.TextView, size: Float) {
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * scale(context))
    }

    fun text(context: Context, value: String, sizeSp: Float, bold: Boolean = false, color: Int = WHITE): TextView =
        TextView(context).apply {
            text = value
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sizeSp * scale(context))
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = true
        }

    fun rounded(color: Int, radiusPx: Float, strokeColor: Int = Color.TRANSPARENT, strokePx: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusPx
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }

    fun button(context: Context, label: String, selected: Boolean = false, onClick: () -> Unit): TextView =
        text(context, label, 16f, bold = true, color = if (selected) WHITE else 0xFFD5D6DC.toInt()).apply {
            gravity = Gravity.CENTER
            setPadding(dp(context, 20f), 0, dp(context, 20f), 0)
            minHeight = dp(context, 50f)
            isFocusable = true
            isClickable = true
            background = rounded(if (selected) RED else PANEL, dp(context, 18f).toFloat())
            setOnFocusChangeListener { view, focused ->
                view.background = rounded(
                    when {
                        selected -> RED
                        focused -> PANEL_HI
                        else -> PANEL
                    },
                    dp(context, 18f).toFloat(),
                    if (focused) RED else Color.TRANSPARENT,
                    if (focused) dp(context, 2f) else 0,
                )
                // Direct transform keeps a visible D-pad focus cue without starting an animation.
                view.scaleX = if (focused) 1.025f else 1f
                view.scaleY = if (focused) 1.025f else 1f
            }
            setOnClickListener { onClick() }
        }

    fun horizontal(context: Context, gapDp: Int = 12): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun vertical(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }

    fun space(context: Context, widthDp: Int = 0, heightDp: Int = 0): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(context, widthDp.toFloat()), dp(context, heightDp.toFloat()))
    }
}
