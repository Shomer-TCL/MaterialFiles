package me.zhanghai.android.files.filelist

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.os.Trace
import android.system.OsConstants
import androidx.core.content.ContextCompat
import java8.nio.file.AccessDeniedException
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.provider.common.isHidden
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.linux.LocalPathPolicy
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import java.io.IOException
import java.io.InterruptedIOException
import java.text.CollationKey
import java.text.Collator
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Future
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Local shared-storage only. Every cached row is a prior verified immutable
 * FileItem, never a synthetic attribute record. No disk/name cache and no
 * remote, SAF or archive caching. A cached row is advisory until revalidated.
 */
internal object LocalDirectoryRepository {
    private const val MAX_DIRECTORIES = 8
    private const val MAX_ROWS = 4096
    private const val MAX_AGE = 30_000L
    private const val FIRST_ROWS = 24

    // Independent of the shared AsyncTask executor (SMB setup/watchers/jobs).
    // Queued obsolete Futures are removed on cancel; saturation fails honestly.
    private fun pool(threads: Int, name: String) = ThreadPoolExecutor(
        threads, threads, 30L, TimeUnit.SECONDS, ArrayBlockingQueue(16),
        { runnable -> Thread(runnable, name).apply { isDaemon = true } }
    )
    val io = pool(2, "Files-local-directory")
    val presentation = pool(1, "Files-local-presentation")
    val actions = pool(1, "Files-local-action")
    fun cancel(future: Future<*>?, executor: ThreadPoolExecutor) {
        future?.cancel(true)
        (future as? Runnable)?.let(executor::remove)
    }

    data class Identity(
        val path: Path, val rootPath: String, val rootKey: Any,
        val directoryKey: Any, val modified: java8.nio.file.attribute.FileTime
    )

    // All access to the tiny bounded in-memory cache is synchronized; disk
    // and storage provider calls happen outside its monitor.
    private val cache = DirectorySnapshotCache<Path, Identity, FileItem>(
        MAX_DIRECTORIES, MAX_ROWS, MAX_AGE
    )
    private var permission: Boolean? = null
    @Volatile var epoch = 0L
        private set
    @Volatile var securityEpoch = 0L
        private set

    fun permissionGranted(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(application, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    @Synchronized
    fun observePermission(): Boolean {
        val granted = permissionGranted()
        if (permission != granted) {
            permission = granted
            invalidateAll()
        }
        return granted
    }

    @Synchronized
    fun invalidateAll() {
        ++securityEpoch
        invalidateForMutation()
    }

    @Synchronized
    fun invalidateForMutation() {
        ++epoch
        cache.clear()
    }

    @Synchronized
    fun invalidate(path: Path) {
        ++epoch
        cache.remove(path)
    }

    /** Actual mounted directory and root identities, not a volume label or path alone. */
    @Throws(IOException::class)
    fun identity(path: Path): Identity {
        if (!path.isLinuxPath || !observePermission()) throw AccessDeniedException(path.toString())
        LocalPathPolicy.checkAllowed(path)
        val canonical = path.toAbsolutePath().normalize()
        val value = canonical.toString()
        val root = LocalPathPolicy.getStorageRoots(true).filter {
            value == it || value.startsWith("$it/")
        }.maxByOrNull { it.length } ?: throw AccessDeniedException(path.toString())
        val rootAttributes = path.fileSystem.getPath(root).readAttributes(BasicFileAttributes::class.java)
        val directory = canonical.readAttributes(BasicFileAttributes::class.java)
        if (!rootAttributes.isDirectory || !directory.isDirectory) throw IOException("Not a directory")
        return Identity(canonical, root, rootAttributes.fileKey() ?: throw IOException("Unknown volume"),
            directory.fileKey() ?: throw IOException("Unknown directory"), directory.lastModifiedTime())
    }

    @Synchronized
    fun cached(path: Path, identity: Identity, requestEpoch: Long): List<FileItem>? {
        if (epoch != requestEpoch || permission != true) return null
        return cache.get(path, identity, SystemClock.elapsedRealtime())
    }

    @Synchronized
    fun remember(path: Path, identity: Identity, rows: List<FileItem>, requestEpoch: Long) {
        if (epoch != requestEpoch || permission != true || rows.size > MAX_ROWS) return
        cache.put(path, identity, rows, SystemClock.elapsedRealtime())
    }

    data class Scan(val rows: List<FileItem>, val incomplete: Boolean)
    private data class Probe(val path: Path, val key: CollationKey, val directory: Boolean)

    /**
     * For name sorting, classify all names with cheap no-follow stat before
     * loading rich owner/group/SELinux attributes. Only a globally ordered,
     * fully verified prefix may be published; unknowns/mutations skip it.
     * Size/type/date sorts retain exact ordering by waiting for all metadata.
     */
    @Throws(IOException::class)
    fun scan(
        path: Path, sort: FileSortOptions?, showHidden: Boolean,
        current: () -> Boolean, preview: (List<FileItem>) -> Unit
    ): Scan {
        fun checkCurrent() {
            if (!current() || Thread.currentThread().isInterrupted) throw InterruptedIOException()
        }
        val paths = mutableListOf<Path>()
        Trace.beginSection("Files.local.enumerate")
        try {
            path.newDirectoryStream().use { stream ->
                val iterator = stream.iterator()
                while (true) {
                    checkCurrent()
                    if (!iterator.hasNext()) break
                    paths.add(iterator.next())
                }
            }
        } finally { Trace.endSection() }
        val collator = Collator.getInstance()
        val loaded = mutableMapOf<Path, FileItem>()
        if (sort?.by == FileSortOptions.By.NAME && paths.size > FIRST_ROWS * 2) {
            Trace.beginSection("Files.local.first-prefix")
            try {
                val probes = ArrayList<Probe>(paths.size)
                var valid = true
                for (entry in paths) {
                    checkCurrent()
                    try {
                        if (!showHidden && entry.isHidden) continue
                        // Same path policy as the existing provider (including
                        // byte-string paths); avoid owner/group/SELinux lookups
                        // merely to classify the name-order prefix.
                        LocalPathPolicy.checkAllowed(entry)
                        val bytes = (entry as LinuxPath).toByteString()
                        val stat = Syscall.lstat(bytes)
                        val directory = if (OsConstants.S_ISLNK(stat.st_mode)) {
                            try { OsConstants.S_ISDIR(Syscall.stat(bytes).st_mode) }
                            catch (_: Exception) { false }
                        } else OsConstants.S_ISDIR(stat.st_mode)
                        probes += Probe(entry, collator.getCollationKeyForFileName(entry.name), directory)
                    } catch (_: Exception) {
                        valid = false
                        break
                    }
                }
                if (valid) {
                    val ordered = probes.sortedWith(sort.createNameComparator({ it.key }, { it.directory }))
                    for (probe in ordered.take(FIRST_ROWS)) {
                        checkCurrent()
                        val row = try { probe.path.loadFileItem(collator) } catch (_: IOException) { valid = false; break }
                        // The actual metadata must agree with the lightweight
                        // classification. Never show a guessed folder.
                        if (row.attributes.isDirectory != probe.directory || (!showHidden && row.isHidden)) {
                            valid = false
                            break
                        }
                        loaded[probe.path] = row
                    }
                    if (valid && loaded.isNotEmpty()) preview(loaded.values.toList())
                }
            } finally { Trace.endSection() }
        }
        var incomplete = false
        val rows = ArrayList<FileItem>(paths.size)
        Trace.beginSection("Files.local.metadata")
        try {
            for (entry in paths) {
                checkCurrent()
                val file = loaded[entry] ?: try { entry.loadFileItem(collator) }
                catch (e: InterruptedIOException) { throw e }
                catch (_: IOException) { incomplete = true; continue }
                rows += file
            }
            checkCurrent()
        } finally { Trace.endSection() }
        return Scan(rows, incomplete)
    }

    /** Immutable row identity and content evidence, without doing IO on main. */
    fun sameEvidence(file: FileItem, fresh: FileItem): Boolean {
        fun same(a: BasicFileAttributes, b: BasicFileAttributes): Boolean =
            a.fileKey() != null && a.fileKey() == b.fileKey()
                && a.isDirectory == b.isDirectory && a.isRegularFile == b.isRegularFile
                && a.isSymbolicLink == b.isSymbolicLink
                && (a.isDirectory || a.lastModifiedTime() == b.lastModifiedTime() && a.size() == b.size())
        return file.path == fresh.path && same(file.attributesNoFollowLinks, fresh.attributesNoFollowLinks) &&
            file.symbolicLinkTarget == fresh.symbolicLinkTarget &&
            same(file.attributes, fresh.attributes)
    }

    /** Recheck exact row evidence immediately before an actual local action. */
    fun matches(file: FileItem): Boolean {
        if (!file.path.isLinuxPath) return true
        if (!observePermission()) return false
        return try { sameEvidence(file, file.path.loadFileItem()) } catch (_: Exception) { false }
    }
}
