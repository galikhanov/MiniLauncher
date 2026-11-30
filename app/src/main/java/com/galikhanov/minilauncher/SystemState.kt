package com.galikhanov.minilauncher

import android.Manifest
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.annotation.RequiresApi

/** The launcher's three grants and the RetroArch builds installed: all change on other activities. */
data class SystemState(
    val homeApp: Boolean = false,
    val overlay: Boolean = false,
    val storage: Boolean = false,
    val installedBuilds: Set<String> = emptySet(),
) {
    val grants: List<Boolean> get() = listOf(homeApp, overlay, storage)

    companion object {
        fun read(context: Context, builds: List<RetroArchBuild>) = SystemState(
            homeApp = isHomeApp(context),
            overlay = Settings.canDrawOverlays(context),
            storage = hasStorageAccess(context),
            installedBuilds = builds.map { it.pkg }
                .filterTo(HashSet()) { RetroArchLaunch.dataDir(context.packageManager, it) != null },
        )
    }
}

// What All Files Access is below Android 11, granted through the runtime dialog
val LEGACY_STORAGE_PERMISSIONS = arrayOf(
    Manifest.permission.READ_EXTERNAL_STORAGE,
    Manifest.permission.WRITE_EXTERNAL_STORAGE,
)

private fun isHomeApp(context: Context): Boolean {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName == context.packageName
}

// All Files Access is what reading arbitrary ROM folders and writing the
// config takes on stock Android 11+; the Retroid's firmware happens not to
// enforce it (doc §8)
private fun hasStorageAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        LEGACY_STORAGE_PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

/**
 * The system's dialog for the home role, which no app can take for itself;
 * below Android 10 there is no role, only the default-apps screen. Must be
 * started for a result.
 */
fun homeRoleIntent(context: Context): Intent {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val roles = context.getSystemService(RoleManager::class.java)
        if (roles.isRoleAvailable(RoleManager.ROLE_HOME)) return roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
    }
    return Intent(Settings.ACTION_HOME_SETTINGS)
}

fun overlaySettingsIntent(context: Context) =
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

// A settings screen rather than a runtime dialog
@RequiresApi(Build.VERSION_CODES.R)
fun openAllFilesAccessSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
        )
    } catch (e: ActivityNotFoundException) {
        // Builds without the per-app screen have the list of every app asking for it
        context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
    }
}
