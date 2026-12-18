/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.image

import android.content.Intent
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnPreDraw
import androidx.fragment.app.Fragment
import androidx.core.view.isVisible
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import dev.chrisbanes.insetter.applySystemWindowInsetsToPadding
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.ImageViewerFragmentBinding
import me.zhanghai.android.files.databinding.ImageViewerItemBinding
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.ui.DepthPageTransformer
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.SoftKeyMenuHandler
import me.zhanghai.android.files.util.ParcelableListParceler
import me.zhanghai.android.files.util.ParcelableState
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.createSendImageIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.extraPathList
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.getState
import me.zhanghai.android.files.util.mediumAnimTime
import me.zhanghai.android.files.util.putState
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.withChooser
import me.zhanghai.android.systemuihelper.SystemUiHelper
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

class ImageViewerFragment : Fragment(), ConfirmDeleteDialogFragment.Listener,
    SoftKeyMenuHandler {
    private val args by args<Args>()
    private val argsPaths by lazy { args.intent.extraPathList }

    private lateinit var paths: MutableList<Path>

    private lateinit var binding: ImageViewerFragmentBinding

    private lateinit var systemUiHelper: SystemUiHelper

    private lateinit var adapter: ImageViewerAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        paths = (savedInstanceState?.getState<State>()?.paths ?: argsPaths).toMutableList()

        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        ImageViewerFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        if (paths.isEmpty()) {
            // TODO: Show a toast.
            finish()
            return
        }

        val activity = activity as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        // Our app bar will draw the status bar background.
        activity.window.statusBarColor = Color.TRANSPARENT
        binding.appBarLayout.applySystemWindowInsetsToPadding(left = true, top = true, right = true)
        systemUiHelper = SystemUiHelper(
            activity, SystemUiHelper.LEVEL_IMMERSIVE, SystemUiHelper.FLAG_IMMERSIVE_STICKY
        ) { visible: Boolean ->
            isSystemUiVisible = visible
            binding.appBarLayout.animate()
                .alpha(if (visible) 1f else 0f)
                .translationY(if (visible) 0f else -binding.appBarLayout.bottom.toFloat())
                .setDuration(mediumAnimTime.toLong())
                .setInterpolator(FastOutSlowInInterpolator())
                .start()
        }
        // This will set up window flags.
        systemUiHelper.show()
        adapter = ImageViewerAdapter(viewLifecycleOwner) { systemUiHelper.toggle() }.apply {
            replace(paths)
        }
        binding.viewPager.apply {
            // 1 is the default for the old androidx.viewpager.widget.ViewPager.
            offscreenPageLimit = 1
            adapter = this@ImageViewerFragment.adapter
            // ViewPager saves its position and will restore it later.
            setCurrentItem(args.position, false)
            setPageTransformer(DepthPageTransformer)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    updateTitle()
                }
            })
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)

        if (paths.isEmpty()) {
            // We did finish the activity in onActivityCreated(), however we will still be called
            // here before the activity is actually finished.
            return
        }

        updateTitle()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putState(State(paths))
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)

        inflater.inflate(R.menu.image_viewer, menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.action_delete -> {
                confirmDelete()
                true
            }
            R.id.action_share -> {
                share()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }

    private fun confirmDelete() {
        val path = currentPath ?: return
        ConfirmDeleteDialogFragment.show(path, this)
    }

    override fun delete(path: Path) {
        try {
            path.delete()
        } catch (e: IOException) {
            e.printStackTrace()
            showToast(e.toString())
            return
        }
        paths.removeAll(listOf(path))
        if (paths.isEmpty()) {
            finish()
            return
        }
        adapter.replace(paths)
        // ViewPager only asynchronously sets current item to 0, which isn't a desirable behavior
        // for us and will make updateTitle() crash for index out of bounds.
        if (binding.viewPager.currentItem > paths.lastIndex) {
            binding.viewPager.currentItem = paths.lastIndex
        }
        updateTitle()
        // Work around blank screen due to ViewPager2.PageTransformer not being called (and thus the
        // next item keeps its 0 alpha) when we have offscreenPageLimit = 1.
        binding.viewPager.doOnPreDraw { binding.viewPager.requestTransform() }
    }

    private fun updateTitle() {
        val path = currentPath ?: return
        requireActivity().title = path.fileName.toString()
        val size = paths.size
        binding.toolbar.subtitle = if (size > 1) {
            getString(
                R.string.image_viewer_subtitle_format, binding.viewPager.currentItem + 1, size
            )
        } else {
            null
        }
    }

    private fun share() {
        val path = currentPath ?: return
        val intent = path.fileProviderUri.createSendImageIntent()
            .apply { extraPath = path }
            .withChooser()
        startActivitySafe(intent)
    }

    private val currentPath: Path?
        get() {
            val currentView = view ?: return null
            if (currentView !== binding.root) return null
            return paths.getOrNull(binding.viewPager.currentItem)
        }

    // Shomer: keypad support. # zooms in, * zooms out, the D-pad pans while zoomed in and
    // otherwise left/right go to the previous/next image, OK shows or hides the toolbar.
    private var isSystemUiVisible = true

    override fun onSoftLeftKey(): Boolean {
        if (isSystemUiVisible) {
            return false
        }
        // Show the toolbar first so that the menu has something to drop down from.
        systemUiHelper.show()
        val toolbar = binding.toolbar
        toolbar.postDelayed({
            if (isResumed && view === binding.root && binding.toolbar === toolbar
                && toolbar.hasWindowFocus()
            ) {
                requireActivity().openOptionsMenu()
            }
        }, mediumAnimTime.toLong())
        return true
    }

    private var viewerOkPress: KeyEvent? = null

    fun clearViewerOkPress() {
        viewerOkPress = null
    }

    override fun onPause() {
        clearViewerOkPress()
        super.onPause()
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!this::adapter.isInitialized || view !== binding.root) {
            return false
        }
        val isDown = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_POUND, KeyEvent.KEYCODE_ZOOM_IN, KeyEvent.KEYCODE_PLUS -> {
                if (isDown) {
                    zoom(true)
                }
                return true
            }
            KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_ZOOM_OUT, KeyEvent.KEYCODE_MINUS -> {
                if (isDown) {
                    zoom(false)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_6,
            KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_8 -> {
                val (dx, dy) = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> -1 to 0
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> 1 to 0
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> 0 to -1
                    else -> 0 to 1
                }
                if (isZoomedIn()) {
                    if (isDown) {
                        pan(dx, dy)
                    }
                    return true
                }
                if (dx != 0) {
                    if (isDown && event.repeatCount == 0) {
                        val viewPager = binding.viewPager
                        val position = viewPager.currentItem + dx
                        if (position in 0..<adapter.itemCount) {
                            viewPager.setCurrentItem(position, true)
                        }
                    }
                    return true
                }
                // Not zoomed in: up/down only move the focus in the toolbar when it is shown.
                return !isSystemUiVisible
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                val down = viewerOkPress
                if (isSystemUiVisible && down == null) {
                    // Let the focused toolbar button (if any) get the click.
                    return false
                }
                // Shomer: act on OK's UP (only for a press whose DOWN came here).
                if (isDown) {
                    if (event.repeatCount == 0) {
                        viewerOkPress = KeyEvent(event)
                    }
                } else if (event.action == KeyEvent.ACTION_UP && down != null
                    && down.keyCode == event.keyCode && down.deviceId == event.deviceId
                    && down.downTime == event.downTime
                ) {
                    clearViewerOkPress()
                    if (!event.isCanceled) {
                        systemUiHelper.toggle()
                    }
                }
                return true
            }
        }
        return false
    }

    private val currentItemBinding: ImageViewerItemBinding?
        get() {
            val recyclerView = binding.viewPager.getChildAt(0) as? RecyclerView ?: return null
            val holder = recyclerView.findViewHolderForAdapterPosition(
                binding.viewPager.currentItem
            ) as? ImageViewerAdapter.ViewHolder
            return holder?.binding
        }

    private fun isZoomedIn(): Boolean {
        val itemBinding = currentItemBinding ?: return false
        val largeImage = itemBinding.largeImage
        if (largeImage.isVisible) {
            return largeImage.isReady && largeImage.scale > largeImage.minScale * 1.01f
        }
        val image = itemBinding.image
        return image.isVisible && image.scale > image.minimumScale * 1.01f
    }

    private fun zoom(zoomIn: Boolean) {
        val itemBinding = currentItemBinding ?: return
        val factor = if (zoomIn) ZOOM_STEP else 1 / ZOOM_STEP
        val largeImage = itemBinding.largeImage
        if (largeImage.isVisible) {
            if (!largeImage.isReady) {
                return
            }
            largeImage.maxScale = max(largeImage.maxScale, largeImage.minScale * MAX_ZOOM)
            val scale = (largeImage.scale * factor)
                .coerceIn(largeImage.minScale, largeImage.maxScale)
            val center = largeImage.center ?: return
            largeImage.animateScaleAndCenter(scale, center)
                ?.withDuration(ZOOM_ANIMATION_DURATION)
                ?.start()
            return
        }
        val image = itemBinding.image
        if (!image.isVisible) {
            return
        }
        val minimumScale = image.minimumScale
        if (image.maximumScale < minimumScale * MAX_ZOOM) {
            image.setScaleLevels(minimumScale, image.mediumScale, minimumScale * MAX_ZOOM)
        }
        val scale = (image.scale * factor).coerceIn(minimumScale, image.maximumScale)
        image.setScale(scale, image.width / 2f, image.height / 2f, true)
    }

    private fun pan(dx: Int, dy: Int) {
        val itemBinding = currentItemBinding ?: return
        val largeImage = itemBinding.largeImage
        if (largeImage.isVisible) {
            val center = largeImage.center ?: return
            val scale = largeImage.scale
            val stepX = largeImage.width * PAN_STEP / scale
            val stepY = largeImage.height * PAN_STEP / scale
            val newCenter = PointF(center.x + dx * stepX, center.y + dy * stepY)
            largeImage.animateCenter(newCenter)
                ?.withDuration(PAN_ANIMATION_DURATION)
                ?.start()
            return
        }
        val image = itemBinding.image
        val matrix = Matrix()
        image.getSuppMatrix(matrix)
        // Moving the view onto the right part of the image moves the image to the left.
        matrix.postTranslate(
            -dx * image.width * PAN_STEP, -dy * image.height * PAN_STEP
        )
        image.setDisplayMatrix(matrix)
    }

    companion object {
        private const val ZOOM_STEP = 1.5f
        private const val MAX_ZOOM = 8f
        private const val PAN_STEP = 0.25f
        private const val ZOOM_ANIMATION_DURATION = 200L
        private const val PAN_ANIMATION_DURATION = 150L
    }

    @Parcelize
    class Args(val intent: Intent, val position: Int) : ParcelableArgs

    @Parcelize
    private class State(val paths: @WriteWith<ParcelableListParceler> List<Path>) : ParcelableState
}
