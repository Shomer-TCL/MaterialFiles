/*
 * Shomer: D-pad layer for keypad phones (TCL Flip 2: no touch screen, no Menu key).
 */

package me.zhanghai.android.files.dpad

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * The parts of the D-pad layer this app uses:
 * - [isOk]: the keys that mean OK.
 * - [stepList]: Up/Down in a one-column list moves exactly one row per press, also while the key
 *   is held, and a row that has to come into view comes in flush with the list's edge (focus never
 *   jumps out of the list to a bar in the middle of a long list). Left/Right move a screenful, and
 *   held they go to the first or last row.
 */
object Dpad {
    fun isOk(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

    /**
     * Called from the activity's dispatchKeyEvent. Acts only when the focused view is a row of a
     * vertical one-column RecyclerView and the row above/below exists and can take focus; in every
     * other case (first/last row, a button inside a row, grids, headers that can't be focused) it
     * returns false and the platform moves focus as before.
     */
    fun stepList(activity: Activity, event: KeyEvent): Boolean = stepList(activity.currentFocus, event)

    fun stepList(currentFocus: View?, event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) {
            return false
        }
        val down = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> true
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT -> false
            else -> return false
        }
        val paging = event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        val focused = currentFocus ?: return false
        val list = focused.parent as? RecyclerView ?: return false
        val layoutManager = list.layoutManager as? LinearLayoutManager ?: return false
        if (layoutManager.orientation != RecyclerView.VERTICAL ||
            (layoutManager is GridLayoutManager && layoutManager.spanCount != 1)) {
            return false
        }
        val position = list.getChildAdapterPosition(focused)
        val itemCount = list.adapter?.itemCount ?: return false
        if (position == RecyclerView.NO_POSITION) {
            return false
        }
        val target = if (paging) {
            // Left/Right move a screenful; held, they go to the first or last row.
            val room = list.height - list.paddingTop - list.paddingBottom
            val page = (room / focused.height.coerceAtLeast(1)).coerceAtLeast(1)
            val far = if (event.repeatCount > 0) itemCount else page
            (position + if (down) far else -far).coerceIn(0, itemCount - 1)
        } else {
            position + if (down) 1 else -1
        }
        if (paging && target == position) {
            return true
        }
        if (target !in 0..<itemCount) {
            return false
        }
        val next = layoutManager.findViewByPosition(target)
        if (next != null) {
            if (!next.isFocusable) {
                return paging
            }
            if (isFullyShown(list, next)) {
                return next.requestFocus()
            }
        }
        // Bring the row in flush with the edge it comes from, then focus it once laid out.
        val rowHeight = next?.height ?: focused.height
        val room = list.height - list.paddingTop - list.paddingBottom
        val offset = if (down) (room - rowHeight).coerceAtLeast(0) else 0
        layoutManager.scrollToPositionWithOffset(target, offset)
        val direction = if (down) View.FOCUS_DOWN else View.FOCUS_UP
        list.post {
            if (!list.hasWindowFocus() || !list.hasFocus() ||
                (focused.isAttachedToWindow && list.findFocus() !== focused)) return@post
            val view = layoutManager.findViewByPosition(target)
            if (view != null && view.isFocusable) {
                view.requestFocus()
            } else if (focused.isAttachedToWindow) {
                focused.focusSearch(direction)?.requestFocus(direction)
            }
        }
        return true
    }

    private fun isFullyShown(list: RecyclerView, row: View): Boolean =
        row.top >= list.paddingTop && row.bottom <= list.height - list.paddingBottom
}
