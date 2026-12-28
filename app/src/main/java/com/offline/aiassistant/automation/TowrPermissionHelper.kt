package com.offline.aiassistant.automation

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings

object TowrPermissionHelper {

    fun checkAllPermissions(context: Context): AutomationPermissionStatus {
        return AutomationPermissionStatus(
            notificationListenerEnabled = isNotificationListenerEnabled(context),
            accessibilityEnabled = isAccessibilityServiceEnabled(context),
            usageStatsEnabled = hasUsageStatsPermission(context),
            allFilesAccessEnabled = hasAllFilesAccess(),
            postNotificationsEnabled = TowrNotificationHelper.canPostNotifications(context)
        )
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val flat = ComponentName(context, TowrNotificationListenerService::class.java).flattenToString()
        val shortFlat = ComponentName(context, TowrNotificationListenerService::class.java).flattenToShortString()
        return enabledListeners.split(":").any {
            it.equals(flat, ignoreCase = true) ||
                it.equals(shortFlat, ignoreCase = true) ||
                it.contains(context.packageName, ignoreCase = true)
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        if (TowrAccessibilityService.instance != null) return true
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val flat = ComponentName(context, TowrAccessibilityService::class.java).flattenToString()
        val shortFlat = ComponentName(context, TowrAccessibilityService::class.java).flattenToShortString()
        return enabledServices.split(":").any {
            it.equals(flat, ignoreCase = true) ||
                it.equals(shortFlat, ignoreCase = true) ||
                it.contains("${context.packageName}/.automation.TowrAccessibilityService", ignoreCase = true)
        }
    }

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    fun openNotificationListenerSettings(context: Context) {
        launchSettingsSafely(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun openAccessibilitySettings(context: Context) {
        launchSettingsSafely(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openUsageAccessSettings(context: Context) {
        launchSettingsSafely(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    fun openAllFilesAccessSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val specific = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            try {
                specific.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(specific)
            } catch (_: Exception) {
                launchSettingsSafely(context, Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            openAppNotificationSettings(context)
        }
    }

    fun openAppNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        launchSettingsSafely(context, intent)
    }

    private fun launchSettingsSafely(context: Context, intent: Intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (_: Exception) {
            }
        }
    }
}
