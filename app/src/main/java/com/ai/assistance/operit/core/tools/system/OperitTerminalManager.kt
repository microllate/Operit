package com.ai.assistance.operit.core.tools.system

import android.content.Context
import android.content.pm.PackageManager

object OperitTerminalManager {
    const val PACKAGE_NAME = "com.ai.assistance.operit.terminal"

    fun isInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun getInstalledVersion(context: Context): String? {
        return try {
            val packageInfo = context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
            packageInfo.versionName
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

}
