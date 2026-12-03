/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.app

import android.os.Bundle
import android.view.KeyEvent
import android.view.Menu
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import me.zhanghai.android.files.dpad.Dpad
import me.zhanghai.android.files.theme.custom.CustomThemeHelper
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.SoftKeyMenuHandler
import me.zhanghai.android.files.util.isKeypadDevice
import me.zhanghai.android.files.util.moveAllItemsToOverflow

abstract class AppActivity : AppCompatActivity() {
    private var isDelegateCreated = false

    override fun getDelegate(): AppCompatDelegate {
        val delegate = super.getDelegate()

        if (!isDelegateCreated) {
            isDelegateCreated = true
            NightModeHelper.apply(this)
        }
        return delegate
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CustomThemeHelper.apply(this)

        super.onCreate(savedInstanceState)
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
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_MENU -> {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    onSoftLeftKey()
                }
                return true
            }
            KeyEvent.KEYCODE_SOFT_RIGHT -> {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    onSoftRightKey()
                }
                return true
            }
        }
        // Shomer: one row per Up/Down in lists (see Dpad.stepList); everything else as before.
        if (Dpad.stepList(this, event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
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
        }
        return result
    }
}
