/*
 * Shomer: a label bar at the bottom of the screen saying what the two soft keys do (TCL Flip 2).
 * The keys themselves are handled in AppActivity.dispatchKeyEvent.
 */

package me.zhanghai.android.files.dpad

import android.app.Activity
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import me.zhanghai.android.files.R

object SoftKeyBar {
    /** Height of the bar in dp. */
    const val HEIGHT_DP = 27

    /**
     * Adds the bar once, at the bottom of the activity's content frame. The frame gets a bottom
     * padding as tall as the bar, so the screen's own views (added now or later by fragments)
     * end above it and nothing is drawn under it.
     */
    fun install(activity: Activity): Boolean {
        val content = activity.findViewById<FrameLayout>(android.R.id.content) ?: return false
        if (content.findViewById<View>(R.id.dpad_softkey_bar) != null) {
            return true
        }
        val height = (HEIGHT_DP * activity.resources.displayMetrics.density).toInt()
        content.setPadding(
            content.paddingLeft, content.paddingTop, content.paddingRight,
            content.paddingBottom + height
        )
        content.clipToPadding = false
        val bar = createBar(activity)
        content.addView(
            bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply {
                gravity = Gravity.BOTTOM
                bottomMargin = -height
            }
        )
        return true
    }

    /** Sets the two labels; an empty label means the key does nothing here. */
    fun setLabels(activity: Activity, left: CharSequence, right: CharSequence) {
        activity.findViewById<TextView>(R.id.dpad_softkey_left)?.let {
            if (it.text.toString() != left.toString()) {
                it.text = left
            }
        }
        activity.findViewById<TextView>(R.id.dpad_softkey_right)?.let {
            if (it.text.toString() != right.toString()) {
                it.text = right
            }
        }
    }

    private fun createBar(activity: Activity): View {
        val density = activity.resources.displayMetrics.density
        fun label(gravity: Int, id: Int) = TextView(activity).apply {
            this.id = id
            this.gravity = gravity or Gravity.CENTER_VERTICAL
            setTextColor(ContextCompat.getColor(activity, R.color.shomer_softkey_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            paint.isFakeBoldText = true
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        return LinearLayout(activity).apply {
            id = R.id.dpad_softkey_bar
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setBackgroundColor(ContextCompat.getColor(activity, R.color.shomer_softkey_background))
            val padding = (8 * density).toInt()
            setPadding(padding, 0, padding, 0)
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            addView(
                label(Gravity.START, R.id.dpad_softkey_left),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            )
            addView(
                label(Gravity.END, R.id.dpad_softkey_right),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            )
        }
    }
}
