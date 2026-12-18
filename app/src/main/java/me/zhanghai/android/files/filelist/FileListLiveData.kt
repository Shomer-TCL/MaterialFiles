/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.os.AsyncTask
import android.os.Handler
import android.os.Looper
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.Path
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.util.CloseableLiveData
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

class FileListLiveData(private val path: Path) : CloseableLiveData<Stateful<List<FileItem>>>() {
    private var future: Future<Unit>? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    // Main thread owns generation changes; workers read it to stop superseded scans.
    @Volatile
    private var generation = 0L
    private var closed = false

    private val observer: PathObserver

    @Volatile
    private var isChangedWhileInactive = false

    init {
        loadValue()
        observer = PathObserver(path) { onChangeObserved() }
    }

    fun loadValue() {
        if (closed) return
        val request = ++generation
        val previous = value?.value
        future?.cancel(true)
        value = Loading(previous)
        future = (AsyncTask.THREAD_POOL_EXECUTOR as ExecutorService).submit<Unit> {
            if (request != generation) return@submit
            val value = try {
                path.newDirectoryStream().use { directoryStream ->
                    if (request != generation) return@submit
                    val fileList = mutableListOf<FileItem>()
                    val iterator = directoryStream.iterator()
                    while (request == generation && iterator.hasNext()) {
                        if (request != generation) return@submit
                        val path = iterator.next()
                        if (request != generation) return@submit
                        try {
                            fileList.add(path.loadFileItem())
                        } catch (e: DirectoryIteratorException) {
                            // TODO: Ignoring such a file can be misleading and we need to support
                            //  files without information.
                            e.printStackTrace()
                        } catch (e: IOException) {
                            e.printStackTrace()
                        }
                    }
                    if (request != generation) return@submit
                    Success(fileList as List<FileItem>)
                }
            } catch (e: Exception) {
                Failure(previous, e)
            }
            mainHandler.post {
                if (!closed && request == generation) this.value = value
            }
        }
    }

    private fun onChangeObserved() {
        if (closed) return
        if (hasActiveObservers()) {
            loadValue()
        } else {
            isChangedWhileInactive = true
        }
    }

    override fun onActive() {
        if (isChangedWhileInactive) {
            loadValue()
            isChangedWhileInactive = false
        }
    }

    override fun close() {
        closed = true
        ++generation
        observer.close()
        future?.cancel(true)
    }
}
