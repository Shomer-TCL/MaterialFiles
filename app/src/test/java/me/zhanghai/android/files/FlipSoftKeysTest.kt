package me.zhanghai.android.files

import android.app.Activity
import android.app.Dialog
import android.os.Bundle
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.about.AboutActivity
import me.zhanghai.android.files.filelist.FileListAdapter
import me.zhanghai.android.files.filelist.FileViewType
import me.zhanghai.android.files.util.isKeypadDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Proxy

/**
 * TCL Flip 2 (240x320, no touch screen, 12-key keypad, Android 11): every screen shows the
 * soft-key label bar, the right soft key goes back, and a file row is a single D-pad stop.
 * Writes a picture of each screen to the folder in system property shots.dir (if set).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w240dp-h320dp-port-mdpi-notouch-12key")
class FlipSoftKeysTest {

    /** App sets its Application from a ContentProvider, which Robolectric does not start. */
    @Before fun setApplication() {
        val field = Class.forName("me.zhanghai.android.files.app.AppProviderKt")
            .getDeclaredField("application")
        field.isAccessible = true
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        field.set(null, app)
        // core-ktx's receiver permission, which the merged manifest grants on a phone.
        shadowOf(app).grantPermissions(app.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        if (!providersInstalled) {
            me.zhanghai.android.files.provider.FileSystemProviders.install()
            providersInstalled = true
        }
    }

    companion object {
        private var providersInstalled = false
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun <T : Activity> open(c: Class<T>): T = Robolectric.buildActivity(c).setup().get()

    private fun shot(a: Activity, name: String) {
        idle()
        val dir = System.getProperty("shots.dir") ?: return
        val view = a.window.decorView
        view.measure(
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 240, 320)
        val bmp = Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun label(a: Activity, id: Int) = a.findViewById<TextView>(id).text.toString()

    private fun assertBar(a: Activity, name: String) {
        val bar = a.findViewById<View>(R.id.dpad_softkey_bar)
        assertNotNull("$name: soft-key bar", bar)
        assertEquals("$name: soft-key bar visible", View.VISIBLE, bar.visibility)
        assertFalse("$name: bar is not a D-pad stop", bar.isFocusable)
        assertEquals("$name: right label", "Back", label(a, R.id.dpad_softkey_right))
    }

    @Test fun isKeypadOnFlip() {
        assertTrue(open(AboutActivity::class.java).isKeypadDevice)
    }

    @Test fun about() {
        val a = open(AboutActivity::class.java)
        shot(a, "about")
        assertBar(a, "about")
    }

    @Test fun barDoesNotCoverTheScreen() {
        val a = open(AboutActivity::class.java)
        shot(a, "about")
        val content = a.findViewById<ViewGroup>(android.R.id.content)
        val bar = a.findViewById<View>(R.id.dpad_softkey_bar)
        val screen = (0 until content.childCount).map { content.getChildAt(it) }.first { it !== bar }
        assertTrue("screen ends above the bar", screen.bottom <= bar.top)
        assertEquals("bar at the very bottom", 320, IntArray(2).also { bar.getLocationInWindow(it) }[1] + bar.height)
    }

    @Test fun barAddedOncePerScreen() {
        val controller = Robolectric.buildActivity(AboutActivity::class.java).setup()
        controller.pause().resume().pause().resume()
        idle()
        var bars = 0
        fun count(v: View) {
            if (v.id == R.id.dpad_softkey_bar) bars++
            if (v is ViewGroup) for (i in 0 until v.childCount) count(v.getChildAt(i))
        }
        count(controller.get().window.decorView)
        assertEquals(1, bars)
    }

    private fun key(
        a: Activity,
        action: Int,
        code: Int,
        downTime: Long,
        repeatCount: Int = 0,
        deviceId: Int = 0,
        flags: Int = 0
    ) {
        val event = KeyEvent(
            downTime, SystemClock.uptimeMillis(), action, code, repeatCount, 0, deviceId, 0, flags
        )
        assertTrue(a.window.callback.dispatchKeyEvent(event))
    }

    @Test fun rightSoftKeyGoesBack() {
        val a = open(AboutActivity::class.java)
        val code = KeyEvent.KEYCODE_SOFT_RIGHT
        val downTime = SystemClock.uptimeMillis()
        key(a, KeyEvent.ACTION_DOWN, code, downTime)
        key(a, KeyEvent.ACTION_DOWN, code, downTime, repeatCount = 1)
        assertFalse("not on key down or repeat", a.isFinishing)
        key(a, KeyEvent.ACTION_UP, code, downTime)
        assertTrue("finished on matching key up", a.isFinishing)
    }

    @Test fun orphanAndCanceledRightSoftKeyDoNotGoBack() {
        val a = open(AboutActivity::class.java)
        val code = KeyEvent.KEYCODE_SOFT_RIGHT
        val downTime = SystemClock.uptimeMillis()
        key(a, KeyEvent.ACTION_UP, code, downTime)
        key(a, KeyEvent.ACTION_DOWN, code, downTime)
        key(a, KeyEvent.ACTION_UP, code, downTime, deviceId = 1)
        assertFalse(a.isFinishing)
        key(a, KeyEvent.ACTION_UP, code, downTime, flags = KeyEvent.FLAG_CANCELED)
        key(a, KeyEvent.ACTION_UP, code, downTime)
        assertFalse(a.isFinishing)
    }

    @Test fun windowFocusLossDisarmsRightSoftKey() {
        val a = open(AboutActivity::class.java)
        val code = KeyEvent.KEYCODE_SOFT_RIGHT
        val downTime = SystemClock.uptimeMillis()
        key(a, KeyEvent.ACTION_DOWN, code, downTime)
        a.onWindowFocusChanged(false)
        a.onWindowFocusChanged(true)
        key(a, KeyEvent.ACTION_UP, code, downTime)
        assertFalse(a.isFinishing)
    }

    class LabelTestDialog : AppCompatDialogFragment() {
        override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
            AlertDialog.Builder(requireContext())
                .setMessage("Delete it?")
                .setPositiveButton("Delete", null)
                .setNegativeButton(android.R.string.cancel, null)
                .create()
    }

    @Test fun dialogLabelsNameWhatTheSoftKeysDoInIt() {
        val a = open(AboutActivity::class.java) as AppCompatActivity
        idle()
        LabelTestDialog().show(a.supportFragmentManager, "labels")
        idle()
        assertEquals("left soft key presses the positive button", "Delete", label(a, R.id.dpad_softkey_left))
        assertEquals("right soft key cancels", "Back", label(a, R.id.dpad_softkey_right))
        val dialog = (a.supportFragmentManager.findFragmentByTag("labels") as LabelTestDialog).dialog!!
        val downTime = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            dialog.dispatchKeyEvent(
                KeyEvent(downTime, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_SOFT_LEFT, 0)
            )
        }
        idle()
        assertFalse("left soft key closed it", dialog.isShowing)
        assertEquals("screen's own labels again", "", label(a, R.id.dpad_softkey_left))
        assertEquals("Back", label(a, R.id.dpad_softkey_right))
    }

    @Test fun dialogRejectsMismatchedSoftKeyRelease() {
        val a = open(AboutActivity::class.java) as AppCompatActivity
        idle()
        LabelTestDialog().show(a.supportFragmentManager, "mismatched")
        idle()
        val dialog = (a.supportFragmentManager.findFragmentByTag("mismatched") as LabelTestDialog).dialog!!
        val downTime = SystemClock.uptimeMillis()
        dialog.dispatchKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN,
            KeyEvent.KEYCODE_SOFT_LEFT, 0))
        dialog.dispatchKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_UP,
            KeyEvent.KEYCODE_SOFT_RIGHT, 0))
        idle()
        assertTrue("release from another key must not activate or cancel", dialog.isShowing)
        val next = SystemClock.uptimeMillis()
        dialog.dispatchKeyEvent(KeyEvent(next, next, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT, 0))
        dialog.dispatchKeyEvent(KeyEvent(next, next, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_RIGHT, 0))
        idle()
        assertFalse("a complete right softkey press cancels", dialog.isShowing)
    }

    @Test fun leftLabelEmptyWithoutMenu() {
        val a = open(AboutActivity::class.java)
        idle()
        assertEquals("", label(a, R.id.dpad_softkey_left))
    }

    private fun holder(type: FileViewType): FileListAdapter.ViewHolder {
        val a = open(AboutActivity::class.java)
        val listener = Proxy.newProxyInstance(
            FileListAdapter.Listener::class.java.classLoader,
            arrayOf(FileListAdapter.Listener::class.java)
        ) { _, _, _ -> null } as FileListAdapter.Listener
        val adapter = FileListAdapter(listener)
        adapter.viewType = type
        val parent = RecyclerView(a).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(a)
        }
        return adapter.onCreateViewHolder(parent, type.ordinal)
    }

    @Test fun fileRowIsOneStopList() = fileRowIsOneStop(FileViewType.LIST)

    @Test fun fileRowIsOneStopGrid() = fileRowIsOneStop(FileViewType.GRID)

    private fun fileRowIsOneStop(type: FileViewType) {
        val h = holder(type)
        // A laid-out view with no size can't take focus; give the row a real size first.
        h.itemView.measure(
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.AT_MOST)
        )
        h.itemView.layout(0, 0, 240, h.itemView.measuredHeight.coerceAtLeast(1))
        val stops = ArrayList<View>()
        // D-pad use is non-touch mode; Robolectric starts in touch mode, so ask for all stops.
        h.itemView.addFocusables(stops, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
        assertEquals("$type: one D-pad stop per row", listOf<View>(h.itemLayout), stops)
        assertEquals("$type: no ⋮ button", View.GONE, h.menuButton.visibility)
        assertTrue("$type: file actions still there", h.popupMenu.menu.size() > 0)
    }
}
