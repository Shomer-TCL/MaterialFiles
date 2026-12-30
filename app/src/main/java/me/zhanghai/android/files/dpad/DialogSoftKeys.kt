/*
 * Shomer: soft keys in dialogs on keypad phones (TCL Flip 2).
 */

package me.zhanghai.android.files.dpad

import android.app.Dialog
import android.content.DialogInterface
import android.view.KeyEvent
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager

/**
 * A dialog has its own window, so the activity's soft-key handling never sees its keys. This
 * gives every dialog fragment's dialog the same soft keys: the right one cancels, the left one
 * presses the positive button (OK, Delete, Rename...) when it is shown and enabled. While a
 * dialog shows, the screen's label bar names those two keys (see [labels]).
 */
object DialogSoftKeys : FragmentManager.FragmentLifecycleCallbacks() {
    override fun onFragmentStarted(fm: FragmentManager, f: Fragment) {
        if (f !is DialogFragment) return
        install(f, f.dialog ?: return)
        refreshLabels(f)
    }

    override fun onFragmentStopped(fm: FragmentManager, f: Fragment) {
        if (f is DialogFragment) refreshLabels(f)
    }

    private fun refreshLabels(f: Fragment) {
        (f.activity as? me.zhanghai.android.files.app.AppActivity)?.updateSoftKeyLabels()
    }

    /**
     * The soft-key labels for the dialog showing over [fm]'s screen (searched in child fragments
     * too), or null when none is showing: left = the positive button's text (what the left soft
     * key presses; empty when the dialog has none), right = Back when the dialog can be cancelled.
     */
    fun labels(fm: FragmentManager, back: CharSequence): Pair<CharSequence, CharSequence>? {
        for (f in fm.fragments.asReversed()) {
            if (f.isAdded) labels(f.childFragmentManager, back)?.let { return it }
            if (f is DialogFragment && f.isAdded && !f.isRemoving) {
                val dialog = f.dialog
                if (dialog != null && dialog.isShowing) {
                    val positive = when (dialog) {
                        is androidx.appcompat.app.AlertDialog ->
                            dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                        is android.app.AlertDialog ->
                            dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                        else -> null
                    }
                    val left = positive?.takeIf { it.isShown }?.text ?: ""
                    return left to (if (f.isCancelable) back else "")
                }
            }
        }
        return null
    }

    private fun install(fragment: DialogFragment, dialog: Dialog) {
        // Only a release whose press began in this dialog, not the end of the press that
        // opened it.
        data class Press(val code: Int, val device: Int, val time: Long, val focus: android.view.View?)
        var armed: Press? = null
        dialog.window?.decorView?.viewTreeObserver?.let { tree ->
            tree.addOnWindowFocusChangeListener { focused -> if (!focused) armed = null }
            tree.addOnGlobalFocusChangeListener { old, new -> if (old !== new) armed = null }
        }
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_SOFT_LEFT && keyCode != KeyEvent.KEYCODE_SOFT_RIGHT &&
                keyCode != KeyEvent.KEYCODE_MENU) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) armed = null
                return@setOnKeyListener Dpad.stepList(dialog.currentFocus, event)
            }
            when (event.action) {
                KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0 || event.isCanceled) {
                    armed = if (event.isCanceled) null else
                        Press(keyCode, event.deviceId, event.downTime, dialog.currentFocus)
                }
                KeyEvent.ACTION_UP -> {
                    val press = armed
                    armed = null
                    if (press != null && !event.isCanceled && press.code == keyCode &&
                        press.device == event.deviceId && press.time == event.downTime &&
                        press.focus === dialog.currentFocus && dialog.isShowing) {
                        if (keyCode == KeyEvent.KEYCODE_SOFT_RIGHT) {
                            if (fragment.isCancelable) dialog.cancel()
                        } else {
                            positiveButton(dialog)?.performClick()
                        }
                    }
                }
            }
            true
        }
    }

    private fun positiveButton(dialog: Dialog): android.widget.Button? {
        val button = when (dialog) {
            is androidx.appcompat.app.AlertDialog -> dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            is android.app.AlertDialog -> dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            else -> null
        }
        return button?.takeIf { it.isShown && it.isEnabled }
    }
}
