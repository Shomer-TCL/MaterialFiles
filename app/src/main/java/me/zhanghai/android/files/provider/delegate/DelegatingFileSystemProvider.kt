/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.delegate

import java8.nio.channels.FileChannel
import java8.nio.channels.SeekableByteChannel
import java8.nio.file.AccessMode
import java8.nio.file.CopyOption
import java8.nio.file.DirectoryStream
import java8.nio.file.FileStore
import java8.nio.file.FileSystem
import java8.nio.file.LinkOption
import java8.nio.file.OpenOption
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileAttribute
import java8.nio.file.attribute.FileAttributeView
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.common.PathObservable
import me.zhanghai.android.files.provider.common.PathObservableProvider
import me.zhanghai.android.files.provider.common.Searchable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI

abstract class DelegatingFileSystemProvider(
    localProviderCreator: (FileSystemProvider) -> FileSystemProvider
) : FileSystemProvider(), PathObservableProvider, Searchable {
    protected open val localProvider: FileSystemProvider = localProviderCreator(this)

    override fun getScheme(): String = localProvider.scheme

    @Throws(IOException::class)
    override fun newFileSystem(uri: URI, env: Map<String, *>): FileSystem =
        localProvider.newFileSystem(uri, env)

    override fun getFileSystem(uri: URI): FileSystem = localProvider.getFileSystem(uri)

    override fun getPath(uri: URI): Path = localProvider.getPath(uri)

    @Throws(IOException::class)
    override fun newInputStream(path: Path, vararg options: OpenOption): InputStream =
        callLocal(path) { newInputStream(path, *options) }

    @Throws(IOException::class)
    override fun newOutputStream(path: Path, vararg options: OpenOption): OutputStream =
        callLocal(path) { newOutputStream(path, *options) }

    @Throws(IOException::class)
    override fun newFileChannel(
        path: Path,
        options: Set<OpenOption>,
        vararg attributes: FileAttribute<*>
    ): FileChannel = callLocal(path) { newFileChannel(path, options, *attributes) }

    @Throws(IOException::class)
    override fun newByteChannel(
        path: Path,
        options: Set<OpenOption>,
        vararg attributes: FileAttribute<*>
    ): SeekableByteChannel = callLocal(path) { newByteChannel(path, options, *attributes) }

    @Throws(IOException::class)
    override fun newDirectoryStream(
        directory: Path,
        filter: DirectoryStream.Filter<in Path>
    ): DirectoryStream<Path> = callLocal(directory) { newDirectoryStream(directory, filter) }

    @Throws(IOException::class)
    override fun createDirectory(directory: Path, vararg attributes: FileAttribute<*>) {
        callLocal(directory) { createDirectory(directory, *attributes) }
    }

    @Throws(IOException::class)
    override fun createSymbolicLink(link: Path, target: Path, vararg attributes: FileAttribute<*>) {
        callLocal(link) { createSymbolicLink(link, target, *attributes) }
    }

    @Throws(IOException::class)
    override fun createLink(link: Path, existing: Path) {
        callLocal(link, existing) {createLink(link, existing) }
    }

    @Throws(IOException::class)
    override fun delete(path: Path) {
        callLocal(path) { delete(path) }
    }

    @Throws(IOException::class)
    override fun readSymbolicLink(link: Path): Path = callLocal(link) { readSymbolicLink(link) }

    @Throws(IOException::class)
    override fun copy(source: Path, target: Path, vararg options: CopyOption) {
        callLocal(source, target) { copy(source, target, *options) }
    }

    @Throws(IOException::class)
    override fun move(source: Path, target: Path, vararg options: CopyOption) {
        callLocal(source, target) { move(source, target, *options) }
    }

    @Throws(IOException::class)
    override fun isSameFile(path: Path, path2: Path): Boolean =
        callLocal(path, path2, true) { isSameFile(path, path2) }

    @Throws(IOException::class)
    override fun isHidden(path: Path): Boolean = callLocal(path, true) { isHidden(path) }

    @Throws(IOException::class)
    override fun getFileStore(path: Path): FileStore = localProvider.getFileStore(path)

    @Throws(IOException::class)
    override fun checkAccess(path: Path, vararg modes: AccessMode) {
        callLocal(path) {checkAccess(path, *modes) }
    }

    override fun <V : FileAttributeView> getFileAttributeView(
        path: Path,
        type: Class<V>,
        vararg options: LinkOption
    ): V? = localProvider.getFileAttributeView(path, type, *options)

    @Throws(IOException::class)
    override fun <A : BasicFileAttributes> readAttributes(
        path: Path,
        type: Class<A>,
        vararg options: LinkOption
    ): A = callLocal(path, true) { readAttributes(path, type, *options) }

    @Throws(IOException::class)
    override fun readAttributes(
        path: Path,
        attributes: String,
        vararg options: LinkOption
    ): Map<String, Any> = callLocal(path, true) { readAttributes(path, attributes, *options) }

    @Throws(IOException::class)
    override fun setAttribute(
        path: Path,
        attribute: String,
        value: Any,
        vararg options: LinkOption
    ) {
        callLocal(path, true) { setAttribute(path, attribute, value, *options) }
    }

    @Throws(IOException::class)
    override fun observe(path: Path, intervalMillis: Long): PathObservable {
        if (localProvider !is PathObservableProvider) {
            throw UnsupportedOperationException()
        }
        return callLocal(path) {
            // observe() may or may not be able to detect denied access, and that is expensive on
            // Linux (having to create the WatchService first before registering a WatchKey). So we
            // check the access beforehand.
            run {
                val attributes = try {
                    readAttributes(path, BasicFileAttributes::class.java)
                } catch (ignored: IOException) {
                    readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                }
                if (attributes.isSymbolicLink) {
                    readSymbolicLink(path)
                } else {
                    checkAccess(path, AccessMode.READ)
                }
            }
            (this as PathObservableProvider).observe(path, intervalMillis)
        }
    }

    @Throws(IOException::class)
    override fun search(
        directory: Path,
        query: String,
        intervalMillis: Long,
        listener: (List<Path>) -> Unit
    ) {
        callLocal(directory) {
            (this as Searchable).search(directory, query, intervalMillis, listener)
        }
    }

    /** Shomer: central check, called before every path operation. Throws if not allowed. */
    @Throws(IOException::class)
    protected open fun checkPathAllowed(path: Path) {}

    @Suppress("UNUSED_PARAMETER")
    @Throws(IOException::class)
    private fun <R> callLocal(
        path: Path,
        isAttributeAccess: Boolean = false,
        block: FileSystemProvider.() -> R
    ): R {
        checkPathAllowed(path)
        return localProvider.block()
    }

    @Suppress("UNUSED_PARAMETER")
    @Throws(IOException::class)
    private fun <R> callLocal(
        path1: Path,
        path2: Path,
        isAttributeAccess: Boolean = false,
        block: FileSystemProvider.() -> R
    ): R {
        checkPathAllowed(path1)
        checkPathAllowed(path2)
        return localProvider.block()
    }
}
