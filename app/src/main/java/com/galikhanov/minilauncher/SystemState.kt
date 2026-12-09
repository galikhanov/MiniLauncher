package com.galikhanov.minilauncher

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** The launcher's grants and whether RetroArch is installed: all change on other activities. */
data class SystemState(
    val homeApp: Boolean = false,
    val overlay: Boolean = false,
    val retroArchInstalled: Boolean = false,
    /** The path of RetroArch's folder, while the launcher has a grant on it and it exists. */
    val retroArchFolder: String? = null,
) {
    val grants: List<Boolean> get() = listOf(homeApp, overlay)

    companion object {
        fun read(context: Context) = SystemState(
            homeApp = isHomeApp(context),
            overlay = Settings.canDrawOverlays(context),
            retroArchInstalled = RetroArchLaunch.dataDir(context.packageManager) != null,
            retroArchFolder = RetroArchStorage.find(context)?.takeIf { it.present() }?.root,
        )
    }
}

private fun isHomeApp(context: Context): Boolean {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName == context.packageName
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

/** Keeps a folder grant's read access only. */
fun releaseKeptWrite(context: Context, uri: Uri) {
    val resolver = context.contentResolver
    val grant = resolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return
    if (grant.isWritePermission) resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
}

/** Drops a kept folder grant, whatever it allows. */
fun releaseKeptGrant(context: Context, uri: Uri) {
    val resolver = context.contentResolver
    val grant = resolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return
    var modes = 0
    if (grant.isReadPermission) modes = modes or Intent.FLAG_GRANT_READ_URI_PERMISSION
    if (grant.isWritePermission) modes = modes or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    resolver.releasePersistableUriPermission(uri, modes)
}
