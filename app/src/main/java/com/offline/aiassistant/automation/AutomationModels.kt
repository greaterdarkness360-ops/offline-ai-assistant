package com.offline.aiassistant.automation

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class TriggerType {
    NOTIFICATION,
    SCHEDULE
}

@Serializable
data class AutomationRule(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val enabled: Boolean = true,
    val triggerType: TriggerType,
    val packageFilter: String = "",
    val keywordFilter: String = "",
    val intervalMinutes: Long = 60L,
    val actionJson: String,
    val notifyOnRun: Boolean = true,
    val useAi: Boolean = false,
    val aiInstruction: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lastRunAt: Long = 0L
)

@Serializable
data class CapturedNotification(
    val id: String = UUID.randomUUID().toString().take(8),
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Serializable
data class AutomationLogEntry(
    val id: String = UUID.randomUUID().toString().take(8),
    val ruleId: String,
    val ruleName: String,
    val triggerSummary: String,
    val resultSummary: String,
    val isSuccess: Boolean,
    val latencyMs: Long,
    val timestamp: Long = System.currentTimeMillis()
)

data class AutomationPermissionStatus(
    val notificationListenerEnabled: Boolean,
    val accessibilityEnabled: Boolean,
    val usageStatsEnabled: Boolean,
    val allFilesAccessEnabled: Boolean,
    val postNotificationsEnabled: Boolean
) {
    val activeCount: Int
        get() = listOf(
            notificationListenerEnabled,
            accessibilityEnabled,
            usageStatsEnabled,
            allFilesAccessEnabled,
            postNotificationsEnabled
        ).count { it }
}
