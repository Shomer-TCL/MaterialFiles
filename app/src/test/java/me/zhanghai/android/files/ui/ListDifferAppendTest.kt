package me.zhanghai.android.files.ui

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListUpdateCallback
import org.junit.Assert.*
import org.junit.Test

class ListDifferAppendTest {
    private data class Entry(val id: Int, val content: String)

    private val callback = object : DiffUtil.ItemCallback<Entry>() {
        override fun areItemsTheSame(oldItem: Entry, newItem: Entry) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: Entry, newItem: Entry) = oldItem == newItem
    }

    @Test
    fun cumulativeSearchOnlyNotifiesNewRows() {
        val notifications = mutableListOf<String>()
        val differ = ListDiffer(object : ListUpdateCallback {
            override fun onInserted(position: Int, count: Int) { notifications += "insert:$position:$count" }
            override fun onRemoved(position: Int, count: Int) { fail("Unexpected removal") }
            override fun onMoved(fromPosition: Int, toPosition: Int) { fail("Unexpected move") }
            override fun onChanged(position: Int, count: Int, payload: Any?) { fail("Unexpected change") }
        }, callback)
        val first = Entry(1, "first")
        val second = Entry(2, "second")
        val third = Entry(3, "third")
        assertTrue(differ.appendIfSamePrefix(listOf(first, second)))
        assertTrue(differ.appendIfSamePrefix(listOf(first, second, third)))
        assertTrue(differ.appendIfSamePrefix(listOf(first, second, third)))
        assertEquals(listOf("insert:0:2", "insert:2:1"), notifications)
        assertSame(first, differ.list[0])
        assertSame(third, differ.list[2])
    }

    @Test
    fun replacementReorderAndRemovalNeverTakeAppendPath() {
        val notifications = mutableListOf<String>()
        val differ = ListDiffer(object : ListUpdateCallback {
            override fun onInserted(position: Int, count: Int) { notifications += "insert:$position:$count" }
            override fun onRemoved(position: Int, count: Int) { fail("Unexpected removal") }
            override fun onMoved(fromPosition: Int, toPosition: Int) { fail("Unexpected move") }
            override fun onChanged(position: Int, count: Int, payload: Any?) { fail("Unexpected change") }
        }, callback)
        val first = Entry(1, "first")
        val second = Entry(2, "second")
        assertTrue(differ.appendIfSamePrefix(listOf(first, second)))
        assertFalse(differ.appendIfSamePrefix(listOf(first.copy(), second)))
        assertFalse(differ.appendIfSamePrefix(listOf(first.copy(content = "changed"), second)))
        assertFalse(differ.appendIfSamePrefix(listOf(second, first)))
        assertFalse(differ.appendIfSamePrefix(listOf(first)))
        assertEquals(listOf("insert:0:2"), notifications)
        assertSame(first, differ.list[0])
        assertSame(second, differ.list[1])
    }

    @Test
    fun workerPreparedResultCannotReplaceNewOwner() {
        val notifications = mutableListOf<String>()
        val differ = ListDiffer(object : ListUpdateCallback {
            override fun onInserted(position: Int, count: Int) { notifications += "insert:$count" }
            override fun onRemoved(position: Int, count: Int) { notifications += "remove:$count" }
            override fun onMoved(fromPosition: Int, toPosition: Int) { notifications += "move" }
            override fun onChanged(position: Int, count: Int, payload: Any?) { notifications += "change" }
        }, callback)
        val old = differ.list
        val late = differ.prepare(old, listOf(Entry(1, "old route")))
        differ.list = listOf(Entry(2, "new route"))
        assertFalse(differ.applyPrepared(late))
        assertEquals(listOf(Entry(2, "new route")), differ.list)
        assertEquals(listOf("insert:1"), notifications)
    }
}
