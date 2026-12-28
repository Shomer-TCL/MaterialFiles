/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.ui

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListUpdateCallback

class ListDiffer<T>(
    private val updateCallback: ListUpdateCallback,
    private val diffCallback: DiffUtil.ItemCallback<T>
) {
    private var _list: List<T> = emptyList()
    /**
     * A caller with immutable, cumulative snapshots can append without the
     * expensive general move/insert diff. Reference identity (not value
     * equality) proves that the existing prefix hasn't been replaced.
     */
    fun appendIfSamePrefix(newList: List<T>): Boolean {
        val oldSize = _list.size
        if (newList.size < oldSize || _list.indices.any { _list[it] !== newList[it] }) {
            return false
        }
        _list = newList
        val added = newList.size - oldSize
        if (added > 0) updateCallback.onInserted(oldSize, added)
        return true
    }

    var list: List<T>
        get() = _list
        set(newList) {
            if (newList === _list || newList.isEmpty() && _list.isEmpty()) {
                return
            }
            if (newList.isEmpty()) {
                val oldListSize = _list.size
                _list = emptyList()
                updateCallback.onRemoved(0, oldListSize)
                return
            }
            if (_list.isEmpty()) {
                _list = newList
                updateCallback.onInserted(0, newList.size)
                return
            }
            applyPrepared(prepare(_list, newList))
        }

    class Prepared<T> internal constructor(
        internal val oldList: List<T>, internal val newList: List<T>,
        internal val result: DiffUtil.DiffResult?
    )

    /** Pure computation over immutable snapshots; safe on a worker. */
    fun prepare(oldList: List<T>, newList: List<T>): Prepared<T> {
        if (oldList === newList || oldList.isEmpty() || newList.isEmpty()) {
            return Prepared(oldList, newList, null)
        }
        val result = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int {
                return oldList.size
            }

            override fun getNewListSize(): Int {
                return newList.size
            }

            override fun areItemsTheSame(
                oldItemPosition: Int,
                newItemPosition: Int
            ): Boolean {
                val oldItem: T? = oldList[oldItemPosition]
                val newItem: T? = newList[newItemPosition]
                return if (oldItem != null && newItem != null) {
                    diffCallback.areItemsTheSame(oldItem, newItem)
                } else {
                    oldItem == null && newItem == null
                }
            }

            override fun areContentsTheSame(
                oldItemPosition: Int,
                newItemPosition: Int
            ): Boolean {
                val oldItem: T? = oldList[oldItemPosition]
                val newItem: T? = newList[newItemPosition]
                return if (oldItem != null && newItem != null) {
                    diffCallback.areContentsTheSame(oldItem, newItem)
                } else if (oldItem == null && newItem == null) {
                    true
                } else {
                    throw AssertionError()
                }
            }

            override fun getChangePayload(
                oldItemPosition: Int,
                newItemPosition: Int
            ): Any? {
                val oldItem: T? = oldList[oldItemPosition]
                val newItem: T? = newList[newItemPosition]
                return if (oldItem != null && newItem != null) {
                    diffCallback.getChangePayload(oldItem, newItem)
                } else {
                    throw AssertionError()
                }
            }
        })
        return Prepared(oldList, newList, result)
    }

    /** Main-thread commit only if the exact old snapshot still owns the adapter. */
    fun applyPrepared(prepared: Prepared<T>): Boolean {
        if (_list !== prepared.oldList) return false
        val old = _list
        val new = prepared.newList
        if (old === new || old.isEmpty() && new.isEmpty()) return true
        _list = new
        when {
            old.isEmpty() -> updateCallback.onInserted(0, new.size)
            new.isEmpty() -> updateCallback.onRemoved(0, old.size)
            else -> checkNotNull(prepared.result).dispatchUpdatesTo(updateCallback)
        }
        return true
    }
}
