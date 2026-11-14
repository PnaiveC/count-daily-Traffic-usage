package com.example.dailytraffic.data

import android.app.usage.NetworkStats
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Process
import com.example.dailytraffic.R

data class ResolvedUid(
    val label: String,
    val packageNames: List<String>,
    val icon: Drawable?,
    val isSharedUid: Boolean,
    val openPackage: String? = null
)

interface UidPackageResolver {
    fun resolve(uid: Int): ResolvedUid
}

class PackageResolver(context: Context) : UidPackageResolver {
    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager
    private val defaultIcon: Drawable = packageManager.defaultActivityIcon

    override fun resolve(uid: Int): ResolvedUid {
        if (uid == NetworkStats.Bucket.UID_ALL) {
            return ResolvedUid(
                appContext.getString(R.string.uid_all),
                emptyList(),
                defaultIcon,
                false,
                null
            )
        }
        if (uid == NetworkStats.Bucket.UID_TETHERING) {
            return ResolvedUid(
                appContext.getString(R.string.uid_tethering),
                emptyList(),
                defaultIcon,
                false,
                null
            )
        }
        if (uid == NetworkStats.Bucket.UID_REMOVED) {
            return ResolvedUid(
                appContext.getString(R.string.uid_removed),
                emptyList(),
                defaultIcon,
                false,
                null
            )
        }
        if (uid < 0) {
            return ResolvedUid(
                appContext.getString(R.string.uid_system_entry, uid),
                emptyList(),
                defaultIcon,
                false,
                null
            )
        }

        val packageNames = try {
            packageManager.getPackagesForUid(uid)
                ?.filter { it.isNotBlank() }
                ?.toList()
                .orEmpty()
        } catch (_: RuntimeException) {
            emptyList()
        }

        if (packageNames.isEmpty()) {
            val label = if (uid < Process.FIRST_APPLICATION_UID) {
                appContext.getString(R.string.uid_system, uid)
            } else {
                appContext.getString(R.string.uid_unknown, uid)
            }
            return ResolvedUid(label, emptyList(), defaultIcon, false, null)
        }

        if (packageNames.size > 1) {
            return ResolvedUid(
                appContext.getString(R.string.shared_uid_title, packageNames.size),
                packageNames,
                defaultIcon,
                true,
                null
            )
        }

        val packageName = packageNames.first()
        val openPackage = packageName.takeIf { uid >= Process.FIRST_APPLICATION_UID }
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            val label = info.loadLabel(packageManager).toString()
                .takeIf { it.isNotBlank() }
                ?: packageName
            val icon = try {
                info.loadIcon(packageManager)
            } catch (_: RuntimeException) {
                defaultIcon
            }
            ResolvedUid(label, packageNames, icon, false, openPackage)
        } catch (_: PackageManager.NameNotFoundException) {
            ResolvedUid(packageName, packageNames, defaultIcon, false, openPackage)
        } catch (_: RuntimeException) {
            ResolvedUid(packageName, packageNames, defaultIcon, false, openPackage)
        }
    }
}
