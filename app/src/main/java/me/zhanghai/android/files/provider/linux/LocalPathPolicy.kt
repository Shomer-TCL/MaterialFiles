/*
 * Shomer: local files are limited to the user storage volumes.
 */

package me.zhanghai.android.files.provider.linux

import android.os.Environment
import android.os.SystemClock
import java8.nio.file.AccessDeniedException
import java8.nio.file.Path
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.storageManager
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.compat.storageVolumesCompat
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.archive.isArchivePath

/**
 * The only local (file system) places this app may touch are the user storage volumes (internal
 * shared storage and any SD card / USB volume) and the folders inside them, plus the app's own
 * private data folder (used internally for caches). Everything above a volume root ("/",
 * "/storage", "/storage/emulated", "/data", "/system", ...) is refused.
 */
object LocalPathPolicy {
    /** Other names for the internal shared storage root. */
    private val PRIMARY_ALIASES = listOf("/sdcard", "/storage/self/primary", "/mnt/sdcard")

    private const val REFRESH_INTERVAL_MILLIS = 2000L

    @Volatile
    private var cachedRoots: List<String> = emptyList()
    @Volatile
    private var cachedRootsTime = 0L

    val primaryRoot: String
        get() = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
            .ifEmpty { "/storage/emulated/0" }

    /** Roots of the storage volumes, primary first. */
    fun getStorageRoots(forceRefresh: Boolean = false): List<String> {
        val now = SystemClock.elapsedRealtime()
        val roots = cachedRoots
        if (!forceRefresh && roots.isNotEmpty() && now - cachedRootsTime < REFRESH_INTERVAL_MILLIS) {
            return roots
        }
        val newRoots = mutableListOf(primaryRoot)
        try {
            for (volume in storageManager.storageVolumesCompat) {
                val root = try {
                    volume.pathCompat
                } catch (e: Exception) {
                    null
                }?.trimEnd('/')
                if (!root.isNullOrEmpty() && root !in newRoots) {
                    newRoots += root
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        cachedRoots = newRoots
        cachedRootsTime = now
        return newRoots
    }

    private val privateRoots: List<String> by lazy {
        val packageName = application.packageName
        listOfNotNull(
            application.applicationInfo.dataDir?.trimEnd('/'), "/data/data/$packageName",
            "/data/user/0/$packageName"
        ).distinct()
    }

    private fun String.isAtOrUnder(root: String): Boolean =
        this == root || startsWith("$root/")

    private fun normalize(path: Path): String =
        path.toAbsolutePath().normalize().toString().let { if (it.length > 1) it.trimEnd('/') else it }

    private fun isStoragePath(pathString: String, roots: List<String>): Boolean =
        roots.any { pathString.isAtOrUnder(it) }
            || PRIMARY_ALIASES.any { pathString.isAtOrUnder(it) }

    /** Whether the app itself may access this local path (central check in the provider). */
    fun isAllowed(path: Path): Boolean {
        val pathString = normalize(path)
        if (privateRoots.any { pathString.isAtOrUnder(it) }) {
            return true
        }
        // The primary root is already unconditionally in getStorageRoots().
        // Avoid a second StorageManager binder query for every primary path.
        if (pathString.isAtOrUnder(primaryRoot) || PRIMARY_ALIASES.any { pathString.isAtOrUnder(it) }) {
            return true
        }
        if (isStoragePath(pathString, getStorageRoots())) {
            return true
        }
        // A volume may have just been mounted.
        return isStoragePath(pathString, getStorageRoots(true))
    }

    @Throws(AccessDeniedException::class)
    fun checkAllowed(path: Path) {
        if (!isAllowed(path)) {
            throw AccessDeniedException(path.toString(), null, "Outside the user storage")
        }
    }

    /** Whether this path is the root of a storage volume (the top of the path bar). */
    fun isStorageRoot(path: Path): Boolean {
        if (!path.isLinuxPath) {
            return false
        }
        val pathString = normalize(path)
        return pathString == primaryRoot || pathString in getStorageRoots()
    }

    /**
     * Where the file list may go for this path: the path itself when it is inside a storage volume
     * (aliases like /sdcard are rewritten to the real root), otherwise the internal storage root.
     * Non-local paths (network, document trees) are left as they are; archives are checked by the
     * archive file.
     */
    fun getBrowsablePath(path: Path): Path {
        if (path.isArchivePath) {
            val archiveFile = path.archiveFile
            val browsableArchiveFile = getBrowsablePath(archiveFile)
            return when {
                browsableArchiveFile == archiveFile -> path
                // Outside the storage volumes.
                isStorageRoot(browsableArchiveFile) -> browsableArchiveFile
                // The same archive by its real name: still show what is in it.
                else -> browsableArchiveFile.createArchiveRootPath().fileSystem
                    .getPath(path.toString())
            }
        }
        if (!path.isLinuxPath) {
            return path
        }
        var pathString = normalize(path)
        for (alias in PRIMARY_ALIASES) {
            if (pathString.isAtOrUnder(alias)) {
                pathString = primaryRoot + pathString.substring(alias.length)
                break
            }
        }
        if (pathString.isAtOrUnder(primaryRoot)) {
            return if (pathString == normalize(path)) path else path.fileSystem.getPath(pathString)
        }
        var roots = getStorageRoots()
        if (roots.none { pathString.isAtOrUnder(it) }) {
            roots = getStorageRoots(true)
        }
        return if (roots.any { pathString.isAtOrUnder(it) }) {
            if (pathString == normalize(path)) path else path.fileSystem.getPath(pathString)
        } else {
            getPrimaryRootPath(path)
        }
    }

    private fun getPrimaryRootPath(linuxPath: Path): Path = linuxPath.fileSystem.getPath(primaryRoot)
}
