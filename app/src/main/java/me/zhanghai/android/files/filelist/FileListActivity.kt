/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.content.getSystemService
import androidx.fragment.app.commit
import java8.nio.file.Path
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.putArgs

class FileListActivity : AppActivity() {
    private lateinit var fragment: FileListFragment

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null && isAnotherCopy()) {
            finish()
            if (!isIconOnOpenFiles()) {
                showInOpenFiles()
            }
            overridePendingTransition(0, 0)
            return
        }

        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null) {
            fragment = FileListFragment().putArgs(FileListFragment.Args(intent))
            supportFragmentManager.commit { add(android.R.id.content, fragment) }
        } else {
            fragment = supportFragmentManager.findFragmentById(android.R.id.content)
                as FileListFragment
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        if (!this::fragment.isInitialized) {
            return
        }
        if (getIntent().isPick) {
            // This list is choosing a file for a screen that waits for it, so leave it alone.
            startActivity(Intent(intent).setFlags(intent.flags and GRANT_FLAGS))
            return
        }
        if (intent.action != Intent.ACTION_MAIN) {
            setIntent(intent)
            fragment.showAsked(intent)
        }
    }

    // Shomer: Android puts one more list on top when Files is already open and the icon, an Open
    // button or another app opens it again. Back then went from one list to the next. A list opened
    // to choose a file, a list inside another app's own task, and a second window ("Open in new
    // task", which is the first screen of its own task) are not copies.
    private fun isAnotherCopy(): Boolean =
        !isTaskRoot && !intent.isPick && !intent.hasExtra(EXTRA_SENT_ON)
            && intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0

    /** Whether this only brings back Files, which began with a list: then it shows as it was left. */
    private fun isIconOnOpenFiles(): Boolean {
        if (intent.action != Intent.ACTION_MAIN) {
            return false
        }
        val task = getSystemService<ActivityManager>()!!.appTasks
            .mapNotNull { runCatching { it.taskInfo }.getOrNull() }
            .find { @Suppress("DEPRECATION") (it.id == taskId || it.persistentId == taskId) }
        return task?.baseActivity == componentName
    }

    /** Sends the same request on to the list already open here, or to a new one when there is none. */
    private fun showInOpenFiles() {
        startActivity(
            Intent(intent)
                .setComponent(componentName)
                .setFlags(
                    (intent.flags and GRANT_FLAGS) or Intent.FLAG_ACTIVITY_NEW_TASK
                        or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
                .putExtra(EXTRA_SENT_ON, true)
        )
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        // The initial fragment transaction is asynchronous, and stopped views must not act.
        if (this::fragment.isInitialized && fragment.isResumed
            && fragment.onKeyShortcut(keyCode, event)
        ) {
            return true
        }
        return super.onKeyShortcut(keyCode, event)
    }

    companion object {
        private const val EXTRA_SENT_ON = "com.shomer.files.extra.SENT_ON"

        private const val GRANT_FLAGS =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

        private val Intent.isPick: Boolean
            get() = when (action) {
                Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT,
                Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT_TREE -> true
                else -> false
            }

        fun createViewIntent(path: Path): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_VIEW)
                .apply { extraPath = path }
    }

    class OpenFileContract : ActivityResultContract<List<MimeType>, Path?>() {
        override fun createIntent(context: Context, input: List<MimeType>): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_OPEN_DOCUMENT)
                .setType(MimeType.ANY.value)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_MIME_TYPES, input.map { it.value }.toTypedArray())

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    class CreateFileContract : ActivityResultContract<Triple<MimeType, String?, Path?>, Path?>() {
        override fun createIntent(
            context: Context,
            input: Triple<MimeType, String?, Path?>
        ): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_CREATE_DOCUMENT)
                .setType(input.first.value)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .apply {
                    input.second?.let { putExtra(Intent.EXTRA_TITLE, it) }
                    input.third?.let { extraPath = it }
                }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    class OpenDirectoryContract : ActivityResultContract<Path?, Path?>() {
        override fun createIntent(context: Context, input: Path?): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .apply { input?.let { extraPath = it } }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }
}
