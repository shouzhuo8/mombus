package com.mom.bus.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Builders for the few kinds of large views the app is made of. */
class Views(private val context: Context) {
    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun column(): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun text(content: String, sizeSp: Float, color: Int = Color.WHITE, bold: Boolean = true): TextView =
        TextView(context).apply {
            text = content
            textSize = sizeSp
            setTextColor(color)
            gravity = Gravity.CENTER
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }

    /**
     * Text that takes [maxSp] when it fits on one line and shrinks down to [minSp] when it does not,
     * so that a long stop name never breaks the layout.
     */
    fun fitText(content: String, maxSp: Float, minSp: Float, color: Int = Color.WHITE): TextView =
        text(content, maxSp, color).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setAutoSizeTextTypeUniformWithConfiguration(
                    minSp.toInt(),
                    maxSp.toInt(),
                    1,
                    TypedValue.COMPLEX_UNIT_SP,
                )
            } else {
                textSize = minSp
            }
            maxLines = 1
        }

    /** Places [view] in a column and gives it [weight] of the spare height. */
    fun <T : View> stretched(view: T, weight: Float, margin: Boolean = true): T {
        view.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, weight).apply {
            if (margin) setMargins(dp(10), dp(10), dp(10), dp(10))
        }
        return view
    }

    /** Places [view] in a column, as tall as its content. */
    fun <T : View> block(view: T): T {
        view.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(dp(10), dp(4), dp(10), dp(4)) }
        return view
    }

    /** Places [view] in a row and gives it [weight] of the width. */
    fun <T : View> share(view: T, weight: Float): T {
        view.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight).apply {
            setMargins(dp(10), dp(10), dp(10), dp(10))
        }
        return view
    }

    /** A button as large as a playing card: a pictogram over a few big characters. */
    fun button(
        label: String,
        pictogram: String,
        fill: Int,
        textSizeSp: Float,
        pictogramSp: Float = 64f,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = pressed(fill)
        isClickable = true
        isFocusable = true
        contentDescription = label
        minimumHeight = dp(120)
        if (pictogram.isNotEmpty()) addView(text(pictogram, pictogramSp))
        addView(text(label, textSizeSp))
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
    }

    private fun pressed(fill: Int): RippleDrawable {
        val shape = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(28).toFloat()
        }
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(28).toFloat()
        }
        return RippleDrawable(ColorStateList.valueOf(0x80FFFFFF.toInt()), shape, mask)
    }
}
