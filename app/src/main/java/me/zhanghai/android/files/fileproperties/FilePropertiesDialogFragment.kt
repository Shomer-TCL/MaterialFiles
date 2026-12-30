/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.fileproperties

import android.app.Dialog
import android.content.DialogInterface
import androidx.appcompat.app.AlertDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.fragment.app.Fragment
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.viewpager.widget.ViewPager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.FilePropertiesDialogBinding
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.filelist.name
import me.zhanghai.android.files.fileproperties.apk.FilePropertiesApkTabFragment
import me.zhanghai.android.files.fileproperties.audio.FilePropertiesAudioTabFragment
import me.zhanghai.android.files.fileproperties.basic.FilePropertiesBasicTabFragment
import me.zhanghai.android.files.fileproperties.checksum.FilePropertiesChecksumTabFragment
import me.zhanghai.android.files.fileproperties.image.FilePropertiesImageTabFragment
import me.zhanghai.android.files.fileproperties.permission.FilePropertiesPermissionTabFragment
import me.zhanghai.android.files.fileproperties.video.FilePropertiesVideoTabFragment
import me.zhanghai.android.files.ui.TabFragmentPagerAdapter
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.isKeypadDevice
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.show
import me.zhanghai.android.files.util.viewModels

class FilePropertiesDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    private val viewModel by viewModels { { FilePropertiesFileViewModel(args.file) } }

    private lateinit var binding: FilePropertiesDialogBinding

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(getString(R.string.file_properties_title_format, args.file.name))
            .apply {
                binding = FilePropertiesDialogBinding.inflate(context.layoutInflater)
                setView(binding.root)
            }
            .setNeutralButton(R.string.refresh, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()

    // HACK: Work around child FragmentManager requiring a view.
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = binding.root

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        // Initialize the shared file view model before child fragments are created.
        viewModel.fileLiveData
        val tabs = mutableListOf<Pair<Int, () -> Fragment>>()
            .apply {
                add(R.string.file_properties_basic to { FilePropertiesBasicTabFragment() })
                if (FilePropertiesPermissionTabFragment.isAvailable(args.file)) {
                    add(
                        R.string.file_properties_permission
                            to { FilePropertiesPermissionTabFragment() }
                    )
                }
                if (FilePropertiesImageTabFragment.isAvailable(args.file)) {
                    add(
                        R.string.file_properties_image to {
                            FilePropertiesImageTabFragment().putArgs(
                                FilePropertiesImageTabFragment.Args(
                                    args.file.path, args.file.mimeType
                                )
                            )
                        }
                    )
                }
                if (FilePropertiesAudioTabFragment.isAvailable(args.file)) {
                    add(
                        R.string.file_properties_audio to {
                            FilePropertiesAudioTabFragment().putArgs(
                                FilePropertiesAudioTabFragment.Args(args.file.path)
                            )
                        }
                    )
                }
                if (FilePropertiesVideoTabFragment.isAvailable(args.file)) {
                    add(
                        R.string.file_properties_video to {
                            FilePropertiesVideoTabFragment().putArgs(
                                FilePropertiesVideoTabFragment.Args(args.file.path)
                            )
                        }
                    )
                }
                if (FilePropertiesApkTabFragment.isAvailable(args.file)) {
                    add(
                        R.string.file_properties_apk to {
                            FilePropertiesApkTabFragment().putArgs(
                                FilePropertiesApkTabFragment.Args(args.file.path)
                            )
                        }
                    )
                }
                if (FilePropertiesChecksumTabFragment.isAvailable(args.file)) {
                    add(
                        R.string.file_properties_checksum to {
                            FilePropertiesChecksumTabFragment().putArgs(
                                FilePropertiesChecksumTabFragment.Args(args.file.path)
                            )
                        }
                    )
                }
            }
            .map { getString(it.first) to it.second }
            .toTypedArray()
        val tabAdapter = TabFragmentPagerAdapter(childFragmentManager, *tabs)
        binding.viewPager.offscreenPageLimit = (tabAdapter.count - 1).coerceAtLeast(1)
        binding.viewPager.adapter = tabAdapter
        binding.tabLayout.setupWithViewPager(binding.viewPager)
        // A horizontal scrolling tab strip can have its title hidden by the
        // platform focus overlay at 240x320. A real, compact Shomer button
        // renders the current title and exposes all pages via OK or arrows.
        val compact = requireContext().isKeypadDevice || resources.configuration.screenWidthDp < 360
        binding.tabStrip.isVisible = !compact
        binding.tabSelector.isVisible = compact
        if (compact) {
            fun setTitle(position: Int) {
                binding.tabSelector.text = tabAdapter.getPageTitle(position)
            }
            setTitle(binding.viewPager.currentItem)
            binding.viewPager.addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
                override fun onPageSelected(position: Int) = setTitle(position)
            })
            binding.tabSelector.setOnClickListener { anchor ->
                PopupMenu(requireContext(), anchor).apply {
                    for (position in 0 until tabAdapter.count) {
                        menu.add(0, position, position, tabAdapter.getPageTitle(position))
                            .isCheckable = true
                    }
                    menu.findItem(binding.viewPager.currentItem)?.isChecked = true
                    setOnMenuItemClickListener { item ->
                        binding.viewPager.setCurrentItem(item.itemId, false)
                        true
                    }
                    show()
                }
            }
            var armed: Pair<Int, Long>? = null
            binding.tabSelector.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) armed = null }
            binding.tabSelector.setOnKeyListener { _, code, event ->
                if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (event.action == KeyEvent.ACTION_DOWN) armed = null
                    return@setOnKeyListener false
                }
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
                        armed = if (event.isCanceled) null else code to event.downTime
                    }
                    KeyEvent.ACTION_UP -> {
                        val matched = armed == (code to event.downTime) && !event.isCanceled
                        armed = null
                        if (matched) {
                            val delta = if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                            binding.viewPager.setCurrentItem((binding.viewPager.currentItem + delta)
                                .coerceIn(0, tabAdapter.count - 1), false)
                        }
                    }
                }
                true
            }
        }
    }

    override fun onStart() {
        super.onStart()

        // AlertDialog (its AlertController) adds FLAG_ALT_FOCUSABLE_IM when the initial custom
        // view doesn't have any view that returns true for onCheckIsTextEditor().
        requireDialog().window!!.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        (requireDialog() as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.setOnClickListener {
            childFragmentManager.fragments.filterIsInstance<FilePropertiesTabFragment>()
                .firstOrNull { it.isResumed }?.refresh()
        }
    }

    companion object {
        fun show(file: FileItem, fragment: Fragment) {
            FilePropertiesDialogFragment().putArgs(Args(file)).show(fragment)
        }
    }

    @Parcelize
    class Args(val file: FileItem): ParcelableArgs
}
