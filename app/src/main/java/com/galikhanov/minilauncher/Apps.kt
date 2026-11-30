package com.galikhanov.minilauncher

import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase

/** A row of the app_categories table: whether an app is listed under Games or Apps. */
data class AppCategory(val id: String, val name: String)

/** A launcher activity: one row on Games or Apps, as on any home screen, rather than one per package. */
class LauncherApp(val label: String, val activity: ActivityInfo) {
    val pkg: String get() = activity.packageName

    /** A preinstalled app can only be disabled, or have its updates uninstalled. */
    val removable: Boolean get() = activity.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0
}

/** The installed launcher apps, and the category picked by hand for any of them (`apps` rows). */
class AppStore(private val database: LauncherDatabase, private val packageManager: PackageManager) {

    companion object {
        const val GAME = "game"
        const val APP = "app"
    }

    val categories: List<AppCategory> = loadCategories()

    private val picked: MutableMap<String, String> = loadPicked()

    private var packagesSeen = 0
    private var changes = 0

    /** In title order, without [ownPkg]. */
    fun launcherApps(ownPkg: String): List<LauncherApp> =
        launcherActivities(ownPkg)
            .map { LauncherApp(it.loadLabel(packageManager).toString(), it) }
            .sortedBy { it.label.lowercase() }

    /** The ids of the categories with at least one app; without labels, which are slow to load. */
    fun categoriesInUse(ownPkg: String): Set<String> = launcherActivities(ownPkg).mapTo(HashSet(), ::categoryId)

    fun category(app: LauncherApp): AppCategory = categories.first { it.id == categoryId(app.activity) }

    // Android's own category is the app's android:appCategory, or "game" for
    // the older android:isGame; most apps declare neither, many games included
    private fun categoryId(activity: ActivityInfo): String =
        picked[activity.packageName]
            ?: if (activity.applicationInfo.category == ApplicationInfo.CATEGORY_GAME) GAME else APP

    private fun launcherActivities(ownPkg: String): List<ActivityInfo> =
        packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo }
            .filter { it.packageName != ownPkg }

    fun pick(app: LauncherApp, category: AppCategory) {
        database.writableDatabase.insertWithOnConflict(
            "apps",
            null,
            ContentValues().apply {
                put("package", app.pkg)
                put("category", category.id)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        picked[app.pkg] = category.id
        changes++
    }

    /** Moves on with every package installed, updated or removed, and every category picked. */
    fun revision(): Int {
        packageManager.getChangedPackages(packagesSeen)?.let {
            packagesSeen = it.sequenceNumber
            changes++
        }
        return changes
    }

    private fun loadCategories(): List<AppCategory> =
        database.readableDatabase.rawQuery("SELECT id, name FROM app_categories ORDER BY rowid", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(AppCategory(cursor.getString(0), cursor.getString(1))) }
        }

    private fun loadPicked(): MutableMap<String, String> =
        database.readableDatabase.rawQuery("SELECT package, category FROM apps", null).use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1)) }.toMutableMap()
        }
}
