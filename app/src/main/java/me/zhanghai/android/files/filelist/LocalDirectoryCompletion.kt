package me.zhanghai.android.files.filelist

import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.io.IOException

/** The directory itself was successfully enumerated and its identity/permission
 * verified, but one or more children could not be loaded. Unlike an advisory
 * cache/prefix or a failed directory, readable rows can be acted on. */
internal class LocalDirectoryPartialReadException : IOException("Some files could not be read")

internal enum class LocalDirectoryCompletion {
    ADVISORY_OR_FAILED, PARTIAL, COMPLETE;

    val allowsVerifiedActions: Boolean get() = this != ADVISORY_OR_FAILED
    val allowsSelectAll: Boolean get() = this == COMPLETE

    companion object {
        fun from(state: Stateful<*>): LocalDirectoryCompletion = when {
            state is Success -> COMPLETE
            state is Failure && state.value != null &&
                state.throwable is LocalDirectoryPartialReadException -> PARTIAL
            else -> ADVISORY_OR_FAILED
        }
    }
}
