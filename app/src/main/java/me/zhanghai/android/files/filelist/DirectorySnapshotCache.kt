package me.zhanghai.android.files.filelist

/** Tiny process-only LRU; callers own synchronization and permission epochs. */
internal class DirectorySnapshotCache<K, I, V>(
    private val maxDirectories: Int, private val maxRows: Int, private val maxAge: Long
) {
    private data class Entry<I, V>(val identity: I, val rows: List<V>, val at: Long)
    private val entries = LinkedHashMap<K, Entry<I, V>>(8, .75f, true)

    fun get(key: K, identity: I, now: Long): List<V>? {
        val entry = entries[key] ?: return null
        if (entry.identity != identity || now - entry.at > maxAge) {
            entries.remove(key)
            return null
        }
        return entry.rows
    }

    fun put(key: K, identity: I, rows: List<V>, now: Long) {
        if (rows.size > maxRows) return
        entries[key] = Entry(identity, rows, now)
        while (entries.size > maxDirectories || entries.values.sumOf { it.rows.size } > maxRows) {
            val iterator = entries.entries.iterator()
            iterator.next()
            iterator.remove()
        }
    }

    fun remove(key: K) { entries.remove(key) }
    fun clear() { entries.clear() }
}
