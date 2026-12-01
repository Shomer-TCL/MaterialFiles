/*
 * Shomer copy: this app must never hand a file to a package installer.
 */

package me.zhanghai.android.files.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

private val PACKAGE_FILE_EXTENSIONS = setOf("apk", "apks", "apkm", "xapk", "aab")

private val VIEW_LIKE_ACTIONS = setOf(
    Intent.ACTION_VIEW, Intent.ACTION_EDIT, Intent.ACTION_ATTACH_DATA,
    @Suppress("DEPRECATION")
    Intent.ACTION_INSTALL_PACKAGE
)

/** True if starting this intent could hand an app package to an installer. */
fun Intent.isPackageInstallIntent(): Boolean {
    @Suppress("DEPRECATION")
    if (action == Intent.ACTION_INSTALL_PACKAGE) {
        return true
    }
    if (action == Intent.ACTION_CHOOSER) {
        val target = getParcelableExtraSafe<Intent>(Intent.EXTRA_INTENT)
        return target != null && target.isPackageInstallIntent()
    }
    if (action !in VIEW_LIKE_ACTIONS) {
        return false
    }
    if (type.equals(APK_MIME_TYPE, ignoreCase = true)) {
        return true
    }
    val data = data ?: return false
    if (data.scheme.equals("package", ignoreCase = true)) {
        return true
    }
    val name = (data.lastPathSegment ?: data.path ?: return false).lowercase()
    return PACKAGE_FILE_EXTENSIONS.any { name.endsWith(".$it") }
}

private fun Context.findPackageInstallerComponents(): List<ComponentName> {
    val probeUri = Uri.parse("content://${packageName}.probe/probe.apk")
    val probes = listOf(
        Intent(Intent.ACTION_VIEW).setDataAndType(probeUri, APK_MIME_TYPE),
        @Suppress("DEPRECATION")
        Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(probeUri, APK_MIME_TYPE)
    )
    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        PackageManager.MATCH_ALL
    } else {
        PackageManager.MATCH_DEFAULT_ONLY
    }
    return probes.flatMap { probe ->
        try {
            packageManager.queryIntentActivities(probe, flags).mapNotNull {
                val activityInfo = it.activityInfo ?: return@mapNotNull null
                ComponentName(activityInfo.packageName, activityInfo.name)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }.filter { it.packageName != packageName }.distinct()
}

/**
 * For "open with"/"open as" intents whose type is a wildcard, the system resolver could offer a
 * package installer; wrap such intents in a chooser that leaves installers out.
 */
fun Intent.excludingPackageInstallers(context: Context): Intent {
    if (action !in VIEW_LIKE_ACTIONS) {
        return this
    }
    val type = type
    if (type != null && !type.contains('*')) {
        return this
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
        return this
    }
    val installers = context.findPackageInstallerComponents()
    if (installers.isEmpty()) {
        return this
    }
    return Intent.createChooser(this, null)
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, installers.toTypedArray())
        .addFlags(flags and Intent.FLAG_ACTIVITY_NEW_TASK)
}
