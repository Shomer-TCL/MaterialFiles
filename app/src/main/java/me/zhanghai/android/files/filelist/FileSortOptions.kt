/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.compat.reversedCompat
import me.zhanghai.android.files.file.FileItem
import java.util.IdentityHashMap
import java.text.CollationKey

@Parcelize
data class FileSortOptions(
    val by: By,
    val order: Order,
    val isDirectoriesFirst: Boolean
) : Parcelable {
    /** Exact name-order prefix for the local directory's lightweight classification pass. */
    fun <T> createNameComparator(
        key: (T) -> CollationKey, directory: (T) -> Boolean
    ): Comparator<T> {
        var comparator = compareBy<T> {
            NAME_UNIMPORTANT_PREFIXES.any { prefix -> key(it).sourceString.startsWith(prefix) }
        }.thenBy(key)
        if (order == Order.DESCENDING) comparator = comparator.reversedCompat()
        if (isDirectoriesFirst) comparator = compareBy<T>(directory).reversedCompat().then(comparator)
        return comparator
    }

    fun createComparator(): Comparator<FileItem> {
        if (by == By.NAME) return createNameComparator({ it.nameCollationKey }, { it.attributes.isDirectory })
        var comparator = compareBy<FileItem> {
            NAME_UNIMPORTANT_PREFIXES.any { prefix -> it.nameCollationKey.sourceString.startsWith(prefix) }
        }.thenBy { it.nameCollationKey }
        when (by) {
            // Nothing to do.
            By.NAME -> {}
            By.TYPE -> {
                // Extension parsing allocates; compute each immutable row's
                // key once rather than on each O(n log n) comparison.
                val extensions = IdentityHashMap<FileItem, String>()
                comparator = compareBy<FileItem, String>(String.CASE_INSENSITIVE_ORDER) {
                    extensions.getOrPut(it) { it.extension }
                }.then(comparator)
            }
            By.SIZE -> comparator = compareBy<FileItem> { it.attributes.size() }.then(comparator)
            By.LAST_MODIFIED ->
                comparator = compareBy<FileItem> { it.attributes.lastModifiedTime() }
                    .then(comparator)
        }
        when (order) {
            Order.ASCENDING -> {}
            Order.DESCENDING -> comparator = comparator.reversedCompat()
        }
        if (isDirectoriesFirst) {
            val isDirectoryComparator = compareBy<FileItem> { it.attributes.isDirectory }
                .reversedCompat()
            comparator = isDirectoryComparator.then(comparator)
        }
        return comparator
    }

    companion object {
        // Same behavior as Nautilus.
        private val NAME_UNIMPORTANT_PREFIXES = listOf(".", "#")
    }

    enum class By {
        NAME,
        TYPE,
        SIZE,
        LAST_MODIFIED
    }

    enum class Order {
        ASCENDING,
        DESCENDING
    }
}
