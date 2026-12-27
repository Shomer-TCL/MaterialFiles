/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.app

import androidx.core.content.edit
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R

private const val KEY_VERSION_CODE = "key_version_code"

private const val VERSION_CODE_BELOW_1_1_0 = 17
private const val VERSION_CODE_FOLLOW_SYSTEM = 4
private const val VERSION_CODE_LATEST = BuildConfig.VERSION_CODE

private var lastVersionCode: Int
    get() {
        if (defaultSharedPreferences.all.isEmpty()) {
            // This is a new install.
            lastVersionCode = VERSION_CODE_LATEST
            return VERSION_CODE_LATEST
        }
        return defaultSharedPreferences.getInt(KEY_VERSION_CODE, VERSION_CODE_BELOW_1_1_0)
    }
    set(value) {
        defaultSharedPreferences.edit { putInt(KEY_VERSION_CODE, value) }
    }

fun upgradeApp() {
    upgradeAppFrom(lastVersionCode)
    lastVersionCode = VERSION_CODE_LATEST
}

private fun upgradeAppFrom(lastVersionCode: Int) {
    // Shomer restarted at 0.1.0, versionCode 1. Upstream's steps (upgradeAppTo1_1_0 to
    // upgradeAppTo1_7_2 in AppUpgraders.kt, keyed on upstream codes 18 to 37) are already the
    // defaults of a fresh install, so they must not run on an upgrade from a new code such as 1,
    // which is below those numbers. A phone with an older build (code 41) has to uninstall before
    // 0.1.0 installs, and that clears the stored code.
    // Add new steps as `if (lastVersionCode < X)` with X on the new scale.
    if (lastVersionCode < VERSION_CODE_FOLLOW_SYSTEM) {
        upgradeThemeToFollowSystem()
    }
}

// Up to 0.1.2 the theme started as "On" (dark), and opening Settings stored that by itself, so a
// stored "On" doesn't show a choice. It now starts as Follow system. Anything else was picked.
private fun upgradeThemeToFollowSystem() {
    val key = application.getString(R.string.pref_key_night_mode)
    if (defaultSharedPreferences.getString(key, null) == "2") {
        defaultSharedPreferences.edit { remove(key) }
    }
}
