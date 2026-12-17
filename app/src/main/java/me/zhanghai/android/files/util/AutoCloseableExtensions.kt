/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.util

/** Runs a body with a custom close action, retaining its failure if close also fails. */
internal inline fun <T> useWithClose(crossinline close: () -> Unit, block: () -> T): T =
    java.io.Closeable { close() }.use { block() }

fun AutoCloseable.closeSafe() {
    try {
        close()
    } catch (e: Exception) {
        e.printStackTrace()
    }
}
