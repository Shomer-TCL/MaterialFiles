/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import me.zhanghai.android.files.compat.getDrawableCompat
import me.zhanghai.android.files.compat.setTintCompat
import me.zhanghai.android.files.navigation.StandardDirectoriesLiveData
import me.zhanghai.android.files.navigation.StandardDirectory
import me.zhanghai.android.files.navigation.getExternalStorageDirectory
import me.zhanghai.android.files.ui.PreferenceFragmentCompat
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.valueCompat

class StandardDirectoryListPreferenceFragment : PreferenceFragmentCompat(),
    Preference.OnPreferenceClickListener {
    override fun onCreatePreferencesFix(
        savedInstanceState: Bundle?,
        rootKey: String?
    ) {}

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        StandardDirectoriesLiveData.observe(viewLifecycleOwner) { onStandardDirectoriesChanged(it) }
    }

    private fun onStandardDirectoriesChanged(
        standardDirectories: List<StandardDirectory>
    ) {
        var preferenceScreen = preferenceScreen
        val context = requireContext()
        val currentScreen = preferenceScreen
        if (currentScreen != null
            && currentScreen.preferenceCount == standardDirectories.size
            && standardDirectories.indices.all {
                currentScreen.getPreference(it).key == standardDirectories[it].key
            }) {
            // A switch update should not remove the currently focused row from the adapter.
            standardDirectories.forEachIndexed { index, directory ->
                val preference = currentScreen.getPreference(index) as SwitchPreferenceCompat
                bindPreference(preference, directory)
            }
            return
        }
        val oldPreferences = mutableMapOf<String, Preference>()
        if (preferenceScreen == null) {
            preferenceScreen = preferenceManager.createPreferenceScreen(context)
            setPreferenceScreen(preferenceScreen)
        } else {
            for (index in preferenceScreen.preferenceCount - 1 downTo 0) {
                val preference = preferenceScreen.getPreference(index)
                preferenceScreen.removePreference(preference)
                oldPreferences[preference.key] = preference
            }
        }
        for (standardDirectory in standardDirectories) {
            val key = standardDirectory.key
            var preference = oldPreferences[key] as SwitchPreferenceCompat?
            if (preference == null) {
                preference = SwitchPreferenceCompat(context).apply {
                    this.key = key
                    isPersistent = false
                    onPreferenceClickListener = this@StandardDirectoryListPreferenceFragment
                }
            }
            bindPreference(preference, standardDirectory)
            preferenceScreen.addPreference(preference)
        }
    }

    private fun bindPreference(
        preference: SwitchPreferenceCompat,
        standardDirectory: StandardDirectory
    ) {
        val context = requireContext()
        val secondaryTextColor = context.getColorByAttr(android.R.attr.textColorSecondary)
        preference.apply {
            icon = context.getDrawableCompat(standardDirectory.iconRes).apply {
                mutate()
                setTintCompat(secondaryTextColor)
            }
            title = standardDirectory.getTitle(context)
            summary = getExternalStorageDirectory(standardDirectory.relativePath)
            isChecked = standardDirectory.isEnabled
        }
    }

    override fun onPreferenceClick(preference: Preference): Boolean {
        preference as SwitchPreferenceCompat
        val id = preference.key
        if (preferenceScreen?.findPreference<Preference>(id) !== preference) {
            return true
        }
        val standardDirectory = StandardDirectoriesLiveData.valueCompat.find { it.key == id }
            ?: return true
        val isEnabled = preference.isChecked
        val settingsList = Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.toMutableList()
        val index = settingsList.indexOfFirst { it.id == id }
        if (index != -1) {
            settingsList[index] = settingsList[index].copy(isEnabled = isEnabled)
        } else {
            settingsList += standardDirectory.toSettings().copy(isEnabled = isEnabled)
        }
        Settings.STANDARD_DIRECTORY_SETTINGS.putValue(settingsList)
        return true
    }
}
