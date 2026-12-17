/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.fileproperties

import android.os.AsyncTask
import android.os.Handler
import android.os.Looper
import java8.nio.file.Path
import me.zhanghai.android.files.filelist.PathObserver
import me.zhanghai.android.files.util.CloseableLiveData

abstract class PathObserverLiveData<T>(protected val path: Path) : CloseableLiveData<T>() {
    private lateinit var observer: PathObserver
    private val mainHandler = Handler(Looper.getMainLooper())
    private var loadGeneration = 0L
    private var closed = false

    @Volatile
    private var changedWhileInactive = false

    protected fun observe() {
        observer = PathObserver(path) { onChangeObserved() }
    }

    abstract fun loadValue()

    protected fun loadLatestValue(loading: (T?) -> T, load: (T?) -> T) {
        if (closed) return
        val generation = ++loadGeneration
        val previous = value
        value = loading(previous)
        AsyncTask.THREAD_POOL_EXECUTOR.execute {
            val result = load(previous)
            mainHandler.post {
                if (!closed && generation == loadGeneration) value = result
            }
        }
    }

    private fun onChangeObserved() {
        if (hasActiveObservers()) {
            loadValue()
        } else {
            changedWhileInactive = true
        }
    }

    override fun onActive() {
        if (changedWhileInactive) {
            loadValue()
            changedWhileInactive = false
        }
    }

    override fun close() {
        closed = true
        ++loadGeneration
        observer.close()
    }
}
