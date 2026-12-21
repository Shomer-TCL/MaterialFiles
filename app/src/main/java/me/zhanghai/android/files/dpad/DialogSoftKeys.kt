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
 * presses the positive button (OK, Delete, Rename...) when it is shown and enabled.
 */
object DialogSoftKeys : FragmentManager.FragmentLifecycleCallbacks() {
    override fun onFragmentStarted(fm: FragmentManager, f: Fragment) {
        if (f !is DialogFragment) return
        install(f, f.dialog ?: return)
    }

    private fun install(fragment: DialogFragment, dialog: Dialog) {
        // Only a release whose press began in this dialog, not the end of the press that
        // opened it.
        var downTime = -1L
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_SOFT_LEFT && keyCode != KeyEvent.KEYCODE_SOFT_RIGHT) {
                return@setOnKeyListener false
            }
            when (event.action) {
                KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
                    downTime = if (event.isCanceled) -1L else event.downTime
                }
                KeyEvent.ACTION_UP -> {
                    val pressed = downTime == event.downTime && !event.isCanceled
                    downTime = -1L
                    if (pressed) {
                        if (keyCode == KeyEvent.KEYCODE_SOFT_RIGHT) {
                            // Dialog.cancel() ignores setCancelable(false), so check it here.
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
