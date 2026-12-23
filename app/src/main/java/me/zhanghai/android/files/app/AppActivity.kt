/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.app

import android.os.Bundle
import android.view.KeyEvent
import android.view.Menu
import android.view.View
import android.view.Window
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import me.zhanghai.android.files.R
import me.zhanghai.android.files.dpad.DialogSoftKeys
import me.zhanghai.android.files.dpad.Dpad
import me.zhanghai.android.files.dpad.SoftKeyBar
import me.zhanghai.android.files.theme.custom.CustomThemeHelper
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.SoftKeyMenuHandler
import me.zhanghai.android.files.util.isKeypadDevice
import me.zhanghai.android.files.util.moveAllItemsToOverflow

abstract class AppActivity : AppCompatActivity() {
    private var isDelegateCreated = false

    // Shomer: whether the options menu has anything to show, for the soft-key label.
    private var hasOptionsMenuItems = false

    private data class SoftKeyPress(
        val keyCode: Int,
        val deviceId: Int,
        val downTime: Long,
        val focusedView: View?
    )

    private var softKeyPress: SoftKeyPress? = null

    private val softKeyFocusListener =
        android.view.ViewTreeObserver.OnGlobalFocusChangeListener { oldFocus, newFocus ->
            if (oldFocus !== newFocus) {
                softKeyPress = null
            }
            updateSoftKeyLabels()
        }

    override fun getDelegate(): AppCompatDelegate {
        val delegate = super.getDelegate()

        if (!isDelegateCreated) {
            isDelegateCreated = true
            NightModeHelper.apply(this)
        }
        return delegate
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Shomer: before any content, so TCL's MenuBar is never added (also below API 29).
        TclMenuBar.beforeContent(this)
        CustomThemeHelper.apply(this)

        super.onCreate(savedInstanceState)
        // Shomer: soft keys in dialogs too (their own window never reaches dispatchKeyEvent).
        if (isKeypadDevice) {
            supportFragmentManager.registerFragmentLifecycleCallbacks(DialogSoftKeys, true)
        }
    }

    // Shomer: label bar for the two soft keys, on keypad phones only.
    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        // Physical Menu keys also use this ownership guard on non-keypad devices.
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener(softKeyFocusListener)
        if (isKeypadDevice && SoftKeyBar.install(this)) {
            updateSoftKeyLabels()
        }
    }

    override fun onResume() {
        super.onResume()
        updateSoftKeyLabels()
    }

    override fun onPause() {
        softKeyPress = null
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) {
            softKeyPress = null
        }
        super.onWindowFocusChanged(hasFocus)
    }

    override fun onDestroy() {
        window.peekDecorView()?.viewTreeObserver?.let {
            if (it.isAlive) {
                it.removeOnGlobalFocusChangeListener(softKeyFocusListener)
            }
        }
        super.onDestroy()
    }

    /** Updates the soft-key labels; call when what the left soft key does may have changed. */
    fun updateSoftKeyLabels() {
        if (!isKeypadDevice) {
            return
        }
        // A dialog over this screen takes the soft keys (DialogSoftKeys), so its labels win.
        DialogSoftKeys.labels(supportFragmentManager, getString(R.string.softkey_back))?.let {
            SoftKeyBar.setLabels(this, it.first, it.second)
            return
        }
        var left: CharSequence? = null
        for (fragment in supportFragmentManager.fragments) {
            if (fragment is SoftKeyMenuHandler && fragment.isResumed) {
                left = fragment.softLeftLabel()
                if (left != null) {
                    break
                }
            }
        }
        if (left == null) {
            left = if (hasOptionsMenuItems) getString(R.string.softkey_menu) else ""
        }
        SoftKeyBar.setLabels(this, left, getString(R.string.softkey_back))
    }

    override fun onSupportNavigateUp(): Boolean {
        if (!super.onSupportNavigateUp()) {
            finish()
        }
        return true
    }

    // Shomer: soft keys. Left soft key (and the menu key) opens the menu, right soft key goes
    // back (which also closes selection mode, the drawer, search, etc.).
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SOFT_RIGHT -> {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> if (event.isCanceled) {
                        softKeyPress = null
                    } else if (event.repeatCount == 0) {
                        softKeyPress = SoftKeyPress(
                            event.keyCode, event.deviceId, event.downTime, currentFocus
                        )
                    }
                    KeyEvent.ACTION_UP -> {
                        val press = softKeyPress
                        if (press != null && press.keyCode == event.keyCode
                            && press.deviceId == event.deviceId && press.downTime == event.downTime) {
                            softKeyPress = null
                            if (!event.isCanceled && press.focusedView === currentFocus) {
                                if (event.keyCode == KeyEvent.KEYCODE_SOFT_RIGHT) {
                                    onSoftRightKey()
                                } else {
                                    onSoftLeftKey()
                                }
                            }
                        }
                    }
                }
                return true
            }
        }
        disarmSoftKeyOnOtherKeyDown(event)
        // Shomer: one row per Up/Down, a page per Left/Right in lists (see Dpad.stepList).
        if (Dpad.stepList(this, event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    protected fun disarmSoftKeyOnOtherKeyDown(event: KeyEvent) {
        // A different physical press breaks ownership even when focus stays on the same view.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            softKeyPress = null
        }
    }

    protected open fun onSoftLeftKey() {
        for (fragment in supportFragmentManager.fragments) {
            if (fragment is SoftKeyMenuHandler && fragment.isResumed && fragment.onSoftLeftKey()) {
                return
            }
        }
        openOptionsMenu()
    }

    protected open fun onSoftRightKey() {
        onBackPressedDispatcher.onBackPressed()
    }

    override fun onPreparePanel(featureId: Int, view: View?, menu: Menu): Boolean {
        val result = super.onPreparePanel(featureId, view, menu)
        if (isKeypadDevice) {
            menu.moveAllItemsToOverflow()
            if (featureId == Window.FEATURE_OPTIONS_PANEL) {
                // MenuBuilder.hasVisibleItems() is forced true for toolbars, so look at the items.
                hasOptionsMenuItems = result && (0 until menu.size()).any { menu.getItem(it).isVisible }
                updateSoftKeyLabels()
            }
        }
        return result
    }
}
