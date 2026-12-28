/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.os.AsyncTask
import android.os.Handler
import android.os.Looper
import java8.nio.file.Path
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.provider.common.search
import me.zhanghai.android.files.util.CloseableLiveData
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.io.IOException
import java.io.InterruptedIOException
import java.text.Collator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

class SearchFileListLiveData(
    private val path: Path,
    private val query: String
) : CloseableLiveData<Stateful<List<FileItem>>>() {
    private var future: Future<Unit>? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var generation = 0L
    private var closed = false

    init {
        loadValue()
    }

    fun loadValue() {
        if (closed) return
        val request = ++generation
        future?.cancel(true)
        value = Loading(emptyList())
        future = (AsyncTask.THREAD_POOL_EXECUTOR as ExecutorService).submit<Unit> {
            if (request != generation) return@submit
            val fileList = mutableListOf<FileItem>()
            val collator = Collator.getInstance()
            fun checkCurrent() {
                if (request != generation || Thread.currentThread().isInterrupted) {
                    throw InterruptedIOException()
                }
            }
            try {
                path.search(query, INTERVAL_MILLIS) { paths: List<Path> ->
                    for (path in paths) {
                        checkCurrent()
                        val fileItem = try {
                            path.loadFileItem(collator)
                        } catch (e: InterruptedIOException) {
                            throw e
                        } catch (e: IOException) {
                            e.printStackTrace()
                            // TODO: Support file without information.
                            continue
                        }
                        checkCurrent()
                        fileList.add(fileItem)
                    }
                    checkCurrent()
                    publish(request, Loading(fileList.toList()))
                }
                checkCurrent()
                publish(request, Success(fileList.toList()))
            } catch (e: Exception) {
                if (request == generation) publish(request, Failure(fileList.toList(), e))
            }
        }
    }

    private fun publish(request: Long, result: Stateful<List<FileItem>>) {
        mainHandler.post {
            if (!closed && request == generation) value = result
        }
    }

    override fun close() {
        closed = true
        ++generation
        future?.cancel(true)
    }

    companion object {
        private const val INTERVAL_MILLIS = 500L
    }
}
