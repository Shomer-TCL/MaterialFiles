/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.fileproperties.checksum

import android.os.AsyncTask
import android.os.Handler
import android.os.Looper
import java8.nio.file.Path
import me.zhanghai.android.files.fileproperties.PathObserverLiveData
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.toHexString
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

class ChecksumInfoLiveData(path: Path) : PathObserverLiveData<Stateful<ChecksumInfo>>(path) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var future: Future<Unit>? = null
    private var generation = 0L
    private var closed = false

    init {
        loadValue()
        observe()
    }

    override fun loadValue() {
        if (closed) return
        val owner = ++generation
        future?.cancel(true)
        val prior = value?.value
        value = Loading(prior)
        future = (AsyncTask.THREAD_POOL_EXECUTOR as ExecutorService).submit<Unit> {
            val value = try {
                val messageDigests =
                    ChecksumInfo.Algorithm.entries.associateWith { it.createMessageDigest() }
                path.newInputStream().use { inputStream ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                        val readSize = inputStream.read(buffer)
                        if (readSize == -1) {
                            break
                        }
                        if (readSize == 0) throw IOException("File read made no progress")
                        messageDigests.values.forEach { it.update(buffer, 0, readSize) }
                    }
                }
                val checksumInfo = ChecksumInfo(
                    messageDigests.mapValues { it.value.digest().toHexString() }
                )
                Success(checksumInfo)
            } catch (e: Exception) {
                Failure(prior, e)
            }
            mainHandler.post {
                if (!closed && generation == owner) {
                    this.value = value
                }
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        ++generation
        future?.cancel(true)
        super.close()
    }
}
