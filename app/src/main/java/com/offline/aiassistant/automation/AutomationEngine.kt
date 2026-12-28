package com.offline.aiassistant.automation

import android.content.Context
import com.offline.aiassistant.router.ActionRouter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AutomationEngine(private val context: Context) {

    private val store = AutomationStore(context.applicationContext)

    suspend fun onNotificationReceived(notification: CapturedNotification) {
        val rules = store.getRules().filter {
            it.enabled && it.triggerType == TriggerType.NOTIFICATION
        }
        if (rules.isEmpty()) return

        val hayStack = "${notification.title} ${notification.text}".lowercase()

        for (rule in rules) {
            val pkgMatch = rule.packageFilter.isBlank() ||
                notification.packageName.contains(rule.packageFilter.trim(), ignoreCase = true) ||
                notification.appName.contains(rule.packageFilter.trim(), ignoreCase = true)

            val kwMatch = rule.keywordFilter.isBlank() ||
                rule.keywordFilter.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
                    .any { hayStack.contains(it) }

            if (pkgMatch && kwMatch) {
                val resolvedJson = replacePlaceholders(rule.actionJson, notification)
                executeRule(
                    rule = rule,
                    actionPayload = resolvedJson,
                    triggerSummary = "Notifikasi ${notification.appName}: ${notification.title.ifBlank { notification.text.take(40) }}"
                )
            }
        }
    }

    suspend fun runScheduledRule(ruleId: String): AutomationLogEntry? {
        val rule = store.getRuleById(ruleId) ?: return null
        if (!rule.enabled) return null
        return executeRule(
            rule = rule,
            actionPayload = replaceTimePlaceholder(rule.actionJson),
            triggerSummary = "Jadwal tiap ${rule.intervalMinutes} menit"
        )
    }

    suspend fun runRuleNow(rule: AutomationRule): AutomationLogEntry {
        return executeRule(
            rule = rule,
            actionPayload = replaceTimePlaceholder(rule.actionJson),
            triggerSummary = "Eksekusi manual"
        )
    }

    suspend fun runAdHocAction(
        label: String,
        actionPayload: String,
        triggerSummary: String
    ): AutomationLogEntry {
        val start = System.currentTimeMillis()
        val router = ActionRouter(context.applicationContext)
        val response = try {
            router.processInstructionBackground(actionPayload)
        } catch (e: Exception) {
            null
        }
        val latency = System.currentTimeMillis() - start
        val message = response?.message ?: "Gagal menjalankan aksi terjadwal '$label'."
        val isSuccess = response != null &&
            !message.startsWith("Gagal") &&
            !message.startsWith("❌")

        val entry = AutomationLogEntry(
            ruleId = "one_off",
            ruleName = label,
            triggerSummary = triggerSummary,
            resultSummary = message.take(240),
            isSuccess = isSuccess,
            latencyMs = latency
        )
        store.addLog(entry)
        TowrNotificationHelper.postNotification(
            context = context.applicationContext,
            title = "TOWR: $label",
            body = message.take(220)
        )
        return entry
    }

    private suspend fun executeRule(
        rule: AutomationRule,
        actionPayload: String,
        triggerSummary: String
    ): AutomationLogEntry {
        val start = System.currentTimeMillis()
        val router = ActionRouter(context.applicationContext)
        val response = try {
            router.processInstructionBackground(actionPayload)
        } catch (e: Exception) {
            null
        }
        val latency = System.currentTimeMillis() - start
        val resultText = response?.message ?: "Gagal menjalankan aturan '${rule.name}'."
        val isSuccess = response != null &&
            !resultText.startsWith("Gagal") &&
            !resultText.startsWith("❌") &&
            !resultText.startsWith("Aksi '")

        store.markRuleExecuted(rule.id)

        val log = AutomationLogEntry(
            ruleId = rule.id,
            ruleName = rule.name,
            triggerSummary = triggerSummary,
            resultSummary = resultText.take(260),
            isSuccess = isSuccess,
            latencyMs = latency
        )
        store.addLog(log)

        if (rule.notifyOnRun || response?.pendingDelete != null) {
            val notifTitle = if (response?.pendingDelete != null) {
                "TOWR Perlu Konfirmasi: ${rule.name}"
            } else {
                "TOWR Otomasi: ${rule.name}"
            }
            TowrNotificationHelper.postNotification(
                context = context.applicationContext,
                title = notifTitle,
                body = resultText.take(220)
            )
        }

        return log
    }

    private fun replacePlaceholders(template: String, notification: CapturedNotification): String {
        val now = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(notification.timestamp))
        return template
            .replace("{{app}}", escapeJsonValue(notification.appName))
            .replace("{{package}}", escapeJsonValue(notification.packageName))
            .replace("{{title}}", escapeJsonValue(notification.title))
            .replace("{{sender}}", escapeJsonValue(notification.title))
            .replace("{{text}}", escapeJsonValue(notification.text))
            .replace("{{time}}", escapeJsonValue(now))
    }

    private fun replaceTimePlaceholder(template: String): String {
        val now = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
        return template.replace("{{time}}", escapeJsonValue(now))
    }

    private fun escapeJsonValue(value: String): String {
        return value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", " ")
            .replace("\r", " ")
    }
}
