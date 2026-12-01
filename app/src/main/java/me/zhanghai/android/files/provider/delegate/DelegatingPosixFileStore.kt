/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.delegate

import android.os.Parcelable
import java8.nio.file.Path
import java8.nio.file.attribute.FileAttributeView
import me.zhanghai.android.files.provider.common.PosixFileStore
import java.io.IOException

abstract class DelegatingPosixFileStore(
    private val path: Path,
    private val localFileStore: PosixFileStore
) : PosixFileStore(), Parcelable {

    @Throws(IOException::class)
    override fun refresh() {
        localFileStore.refresh()
    }

    override fun name(): String = localFileStore.name()

    override fun type(): String = localFileStore.type()

    override fun isReadOnly(): Boolean = localFileStore.isReadOnly

    @Throws(IOException::class)
    override fun setReadOnly(readOnly: Boolean) {
        localFileStore.isReadOnly = readOnly
    }

    @Throws(IOException::class)
    override fun getTotalSpace(): Long = callLocal(path) { totalSpace }

    @Throws(IOException::class)
    override fun getUsableSpace(): Long = callLocal(path) { usableSpace }

    @Throws(IOException::class)
    override fun getUnallocatedSpace(): Long = callLocal(path) { unallocatedSpace }

    override fun supportsFileAttributeView(type: Class<out FileAttributeView>): Boolean =
        localFileStore.supportsFileAttributeView(type)

    override fun supportsFileAttributeView(name: String): Boolean =
        localFileStore.supportsFileAttributeView(name)

    @Suppress("UNUSED_PARAMETER")
    @Throws(IOException::class)
    private fun <R> callLocal(path: Path, block: PosixFileStore.() -> R): R =
        localFileStore.block()
}
