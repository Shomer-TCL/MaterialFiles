package me.zhanghai.android.files.filelist

import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Success
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class LocalDirectoryCompletionTest {
    @Test fun readableSubsetPermitsExactActionsButNotSelectAll() {
        val rows = listOf("readable")
        val partial = LocalDirectoryCompletion.from(Failure(rows, LocalDirectoryPartialReadException()))
        assertTrue(partial.allowsVerifiedActions)
        assertFalse(partial.allowsSelectAll)
        for (state in listOf(Loading(rows), Failure(rows, IOException("directory failed")),
            Failure<List<String>>(null, LocalDirectoryPartialReadException()))) {
            assertFalse(LocalDirectoryCompletion.from(state).allowsVerifiedActions)
            assertFalse(LocalDirectoryCompletion.from(state).allowsSelectAll)
        }
        assertTrue(LocalDirectoryCompletion.from(Success(rows)).allowsSelectAll)
    }
}
