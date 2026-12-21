/*
 * Shomer: keypad (no touch screen) support for the TCL Flip 2.
 */

package me.zhanghai.android.files.util

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.Menu
import android.view.MenuItem
import android.widget.TextView

/**
 * True on phones driven by a keypad (D-pad + soft keys) instead of a touch screen.
 */
val Context.isKeypadDevice: Boolean
    get() {
        val configuration = resources.configuration
        return configuration.touchscreen == Configuration.TOUCHSCREEN_NOTOUCH ||
            configuration.keyboard == Configuration.KEYBOARD_12KEY ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }

/**
 * Moves every item of this menu into the overflow, so that one soft-key press lists all actions
 * (icons in a toolbar are hard to reach with a D-pad).
 */
fun Menu.moveAllItemsToOverflow() {
    for (index in 0..<size()) {
        val item = getItem(index)
        var showAsAction = MenuItem.SHOW_AS_ACTION_NEVER
        if (item.actionView != null) {
            showAsAction = showAsAction or MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW
        }
        item.setShowAsAction(showAsAction)
    }
}

/**
 * Implemented by fragments that want to handle the left soft key (or the menu key) themselves.
 */
interface SoftKeyMenuHandler {
    /**
     * @return true if handled; false to let the activity open its options menu.
     */
    fun onSoftLeftKey(): Boolean

    /**
     * Label shown above the left soft key, or null to show the activity's default ("Menu" when
     * it has a menu, otherwise nothing).
     */
    fun softLeftLabel(): CharSequence? = null
}

/**
 * True on screens narrower than 360dp and on keypad phones, which get the compact layout
 * (see values-sw360dp-notouch-v13 and values-sw360dp-12key-v13).
 */
val Context.isSmallScreen: Boolean
    get() = resources.configuration.smallestScreenWidthDp < 360 || isKeypadDevice

/**
 * Shrinks the big (240dp) picture above an empty/error message so it fits a small screen.
 */
fun TextView.shrinkTopDrawableForSmallScreen(sizeDp: Int = 96) {
    if (!context.isSmallScreen) {
        return
    }
    val drawables = compoundDrawablesRelative
    val top = drawables[1] ?: return
    val size = (sizeDp * resources.displayMetrics.density).toInt()
    top.setBounds(0, 0, size, size)
    setCompoundDrawablesRelative(drawables[0], top, drawables[2], drawables[3])
}
