/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.ui

import android.os.Bundle
import android.view.View
import androidx.preference.ListPreference
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.util.isSmallScreen
import androidx.preference.Preference
import com.takisoft.preferencex.PreferenceFragmentCompat as TakisoftPreferenceFragmentCompat

abstract class PreferenceFragmentCompat : TakisoftPreferenceFragmentCompat() {
    // @see https://github.com/Gericop/Android-Support-Preference-V7-Fix/issues/201
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (preferenceScreen == null) {
            val preferenceScreen = preferenceManager.createPreferenceScreen(requireContext())
            setPreferenceScreen(preferenceScreen)
        }

        super.onViewCreated(view, savedInstanceState)
        if (requireContext().isSmallScreen) {
            listView.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(child: View) {
                    // Categories are headers, not controls. Preserve the original editor/widget
                    // and click listeners; only selectable settings acquire the same card edge.
                    if (child.isFocusable || child.isClickable) {
                        child.background = CheckableItemBackground.shomerCard(child.context)
                        if (android.os.Build.VERSION.SDK_INT >= 26) child.setDefaultFocusHighlightEnabled(false)
                    }
                }
                override fun onChildViewDetachedFromWindow(child: View) = Unit
            })
            val edge = (4 * resources.displayMetrics.density + .5f).toInt()
            listView.setPadding(edge, listView.paddingTop, edge, listView.paddingBottom)
        }
    }

    override fun onDisplayPreferenceDialog(preference: Preference) {
        if (parentFragmentManager.findFragmentByTag(DIALOG_FRAGMENT_TAG) == null
            && preference is ListPreference) {
            displayPreferenceDialog(MaterialListPreferenceDialogFragmentCompat(), preference.key)
        } else {
            super.onDisplayPreferenceDialog(preference)
        }
    }

    companion object {
        // @see PreferenceFragmentCompat.DIALOG_FRAGMENT_TAG
        private const val DIALOG_FRAGMENT_TAG = "androidx.preference.PreferenceFragment.DIALOG"
    }
}
