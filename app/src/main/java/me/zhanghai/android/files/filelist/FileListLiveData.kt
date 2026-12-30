/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.os.AsyncTask
import android.util.Log
import me.zhanghai.android.files.BuildConfig
import android.os.Handler
import android.os.Looper
import java8.nio.file.AccessDeniedException
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.Path
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.util.CloseableLiveData
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.io.IOException
import java.text.Collator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException

class FileListLiveData(
    private val path: Path,
    private val sortOptions: () -> FileSortOptions? = { null }
) : CloseableLiveData<Stateful<List<FileItem>>>() {
    var localPrefixSort: FileSortOptions? = null
        private set
    var localPrefixHidden: Boolean? = null
        private set
    private var lastPublishedSecurityEpoch = -1L
    private var verifiedIdentity: LocalDirectoryRepository.Identity? = null
    private var verifiedEpoch = -1L
    private var resumeCheck: Future<*>? = null
    private var future: Future<Unit>? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    // Main thread owns generation changes; workers read it to stop superseded scans.
    @Volatile
    private var generation = 0L
    private var closed = false
    private var isLoading = false
    private var observedChangeDuringScan = false

    private val observer: PathObserver

    @Volatile
    private var isChangedWhileInactive = false

    init {
        loadValue()
        observer = PathObserver(path) { onChangeObserved() }
    }

    fun loadValue() {
        if (closed) return
        if (path.isLinuxPath) {
            loadLocal()
            return
        }
        val request = ++generation
        isLoading = true
        observedChangeDuringScan = false
        val previous = value?.value
        future?.cancel(true)
        value = Loading(previous)
        future = (AsyncTask.THREAD_POOL_EXECUTOR as ExecutorService).submit<Unit> {
            if (request != generation) return@submit
            val value = try {
                path.newDirectoryStream().use { directoryStream ->
                    if (request != generation) return@submit
                    val fileList = mutableListOf<FileItem>()
                    // A Collator is mutable: keep one local to this worker/scan.
                    val collator = Collator.getInstance()
                    val iterator = directoryStream.iterator()
                    while (request == generation && iterator.hasNext()) {
                        if (request != generation) return@submit
                        val path = iterator.next()
                        if (request != generation) return@submit
                        try {
                            fileList.add(path.loadFileItem(collator))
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
                if (closed || request != generation) return@post
                isLoading = false
                val refresh = observedChangeDuringScan
                observedChangeDuringScan = false
                this.value = value
                // A local observer burst (for example a large file copy) must not
                // repeatedly cancel an already running scan. Complete it, then
                // perform one fresh scan if anything changed during it.
                if (refresh && !closed && request == generation) {
                    if (hasActiveObservers()) loadValue() else isChangedWhileInactive = true
                }
            }
        }
    }

    private fun localCurrent(request: Long): Boolean = !closed && request == generation

    /** A viewer return does not announce Loading or enumerate an unchanged directory.
     * The watcher stays registered even while this LiveData is inactive. A cheap identity
     * check covers missed membership changes, and lack of a watcher falls back to a scan. */
    fun refreshAfterResume() {
        if (closed || !path.isLinuxPath || isLoading) return
        if (value !is Success || verifiedIdentity == null ||
            lastPublishedSecurityEpoch != LocalDirectoryRepository.securityEpoch ||
            verifiedEpoch != LocalDirectoryRepository.epoch || !observer.isWatching) {
            loadLocal()
            return
        }
        val expected = verifiedIdentity
        val request = generation
        val epoch = verifiedEpoch
        val securityEpoch = lastPublishedSecurityEpoch
        LocalDirectoryRepository.cancel(resumeCheck, LocalDirectoryRepository.io)
        resumeCheck = try {
            LocalDirectoryRepository.io.submit {
                val present = try { LocalDirectoryRepository.identity(path) } catch (_: Exception) { null }
                mainHandler.post {
                    if (!localCurrent(request) || isLoading) return@post
                    if (present != expected || epoch != LocalDirectoryRepository.epoch ||
                        securityEpoch != LocalDirectoryRepository.securityEpoch ||
                        !observer.isWatching) loadLocal()
                    else if (BuildConfig.DEBUG) Log.d("FilesWarm", "unchanged resume: retained snapshot")
                }
            }
        } catch (_: RejectedExecutionException) { loadLocal(); null }
    }

    private fun loadLocal() {
        LocalDirectoryRepository.cancel(resumeCheck, LocalDirectoryRepository.io)
        resumeCheck = null
        val request = ++generation
        if (BuildConfig.DEBUG) Log.d("FilesWarm", "directory scan")
        LocalDirectoryRepository.cancel(future, LocalDirectoryRepository.io)
        val granted = LocalDirectoryRepository.observePermission()
        val previous = if (granted && localPrefixSort == null &&
            lastPublishedSecurityEpoch == LocalDirectoryRepository.securityEpoch) value?.value else null
        localPrefixSort = null
        localPrefixHidden = null
        isLoading = false
        observedChangeDuringScan = false
        if (!granted) {
            value = Failure(null, AccessDeniedException(path.toString()))
            return
        }
        val requestEpoch = LocalDirectoryRepository.epoch
        val securityEpoch = LocalDirectoryRepository.securityEpoch
        val sort = sortOptions()
        val hidden = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
        isLoading = true
        value = Loading(previous)
        // A synchronous observer may change route/close us on the Loading event.
        if (!localCurrent(request)) return
        future = try {
            LocalDirectoryRepository.io.submit<Unit> {
                if (request != generation) return@submit
                try {
                    val before = LocalDirectoryRepository.identity(path)
                    val cached = LocalDirectoryRepository.cached(path, before, requestEpoch)
                    if (previous == null && cached != null) {
                        mainHandler.post {
                            if (localCurrent(request) && LocalDirectoryRepository.permissionGranted()
                                && requestEpoch == LocalDirectoryRepository.epoch) {
                                lastPublishedSecurityEpoch = LocalDirectoryRepository.securityEpoch
                                value = Loading(cached)
                            }
                        }
                    }
                    val scan = LocalDirectoryRepository.scan(path, sort, hidden, { request == generation }) { rows ->
                        if (cached == null && previous == null) mainHandler.post {
                            if (localCurrent(request) && LocalDirectoryRepository.permissionGranted()
                                && requestEpoch == LocalDirectoryRepository.epoch
                                && sort == sortOptions() && hidden == Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat) {
                                lastPublishedSecurityEpoch = LocalDirectoryRepository.securityEpoch
                                localPrefixSort = sort
                                localPrefixHidden = hidden
                                value = Loading(rows)
                            }
                        }
                    }
                    if (request != generation) return@submit
                    val after = LocalDirectoryRepository.identity(path)
                    val changed = before != after || requestEpoch != LocalDirectoryRepository.epoch
                    if (!changed && !scan.incomplete) {
                        LocalDirectoryRepository.remember(path, after, scan.rows, requestEpoch)
                    }
                    mainHandler.post {
                        if (!localCurrent(request)) return@post
                        isLoading = false
                        localPrefixSort = null
                        localPrefixHidden = null
                        if (!LocalDirectoryRepository.observePermission()) {
                            value = Failure(null, AccessDeniedException(path.toString()))
                            return@post
                        }
                        // Never mark a known-mutated scan authoritative. It can
                        // be displayed as a preview while one fresh scan runs.
                        if (securityEpoch != LocalDirectoryRepository.securityEpoch) {
                            value = Loading(null)
                            if (localCurrent(request) && hasActiveObservers()) loadLocal()
                            return@post
                        }
                        val refresh = changed || observedChangeDuringScan ||
                            requestEpoch != LocalDirectoryRepository.epoch
                        observedChangeDuringScan = false
                        lastPublishedSecurityEpoch = LocalDirectoryRepository.securityEpoch
                        verifiedIdentity = if (!refresh && !scan.incomplete) after else null
                        verifiedEpoch = if (verifiedIdentity != null) requestEpoch else -1L
                        value = when {
                            refresh -> Loading(scan.rows)
                            scan.incomplete -> Failure(scan.rows, LocalDirectoryPartialReadException())
                            else -> Success(scan.rows)
                        }
                        if (refresh && localCurrent(request)) {
                            if (hasActiveObservers()) loadLocal() else isChangedWhileInactive = true
                        }
                    }
                } catch (e: Exception) {
                    mainHandler.post {
                        if (!localCurrent(request)) return@post
                        isLoading = false
                        localPrefixSort = null
                        localPrefixHidden = null
                        // Do not keep names on permission loss, unmounted or
                        // replaced directory, or any failed authoritative scan.
                        value = Failure(null, e)
                    }
                }
            }
        } catch (e: RejectedExecutionException) {
            isLoading = false
            value = Failure(null, e)
            null
        }
    }

    private fun onChangeObserved() {
        if (closed) return
        if (path.isLinuxPath) LocalDirectoryRepository.invalidate(path)
        if (hasActiveObservers()) {
            if (isLoading && path.isLinuxPath) observedChangeDuringScan = true else loadValue()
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
        LocalDirectoryRepository.cancel(resumeCheck, LocalDirectoryRepository.io)
        if (path.isLinuxPath) LocalDirectoryRepository.cancel(future, LocalDirectoryRepository.io)
        else future?.cancel(true)
    }
}
