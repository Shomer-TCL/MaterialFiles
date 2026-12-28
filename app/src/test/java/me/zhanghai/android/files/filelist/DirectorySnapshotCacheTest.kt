package me.zhanghai.android.files.filelist

import org.junit.Assert.*
import org.junit.Test

class DirectorySnapshotCacheTest {
    private data class Identity(val volume: Int, val inode: Int, val modified: Long)

    @Test fun routeVolumeDirectoryMutationAndPermissionInvalidation() {
        val cache = DirectorySnapshotCache<String, Identity, Int>(8, 4096, 30_000)
        val original = Identity(1, 2, 3)
        val rows = listOf(7, 8)
        cache.put("/a", original, rows, 10)
        assertSame(rows, cache.get("/a", original, 20))
        assertNull(cache.get("/b", original, 20))
        assertNull(cache.get("/a", original.copy(volume = 2), 20))
        cache.put("/a", original, rows, 20)
        assertNull(cache.get("/a", original.copy(inode = 3), 20))
        cache.put("/a", original, rows, 20)
        assertNull(cache.get("/a", original.copy(modified = 4), 20))
        cache.put("/a", original, rows, 20)
        cache.remove("/a")
        assertNull(cache.get("/a", original, 20))
        cache.put("/a", original, rows, 20)
        cache.clear() // permission or storage epoch
        assertNull(cache.get("/a", original, 20))
    }

    @Test fun boundedRowsAndAgeAndLeastRecentlyUsed() {
        val cache = DirectorySnapshotCache<String, Int, Int>(2, 4096, 30_000)
        val hundred = List(100) { it }
        val thousand = List(1000) { it }
        cache.put("a", 1, hundred, 0)
        cache.put("b", 1, thousand, 0)
        assertSame(hundred, cache.get("a", 1, 1))
        cache.put("c", 1, hundred, 2)
        assertNull(cache.get("b", 1, 3))
        assertSame(hundred, cache.get("a", 1, 3))
        cache.put("oversized", 1, List(10_000) { it }, 3)
        assertNull(cache.get("oversized", 1, 3))
        assertNull(cache.get("a", 1, 30_001))
        cache.put("big", 1, List(4096) { it }, 30_001)
        assertNull(cache.get("c", 1, 30_001))
        assertEquals(4096, cache.get("big", 1, 30_001)?.size)
    }
}
