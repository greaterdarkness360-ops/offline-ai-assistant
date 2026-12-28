package com.offline.aiassistant.automation

import android.content.Context
import com.offline.aiassistant.ai.GeminiCloudEngine
import com.offline.aiassistant.router.ActionRouter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AutomationEngine(private val context: Context) {

    private val store = AutomationStore(context.applicationContext)
    private val prefs = context.applicationContext.getSharedPreferences("towr_prefs", Context.MODE_PRIVATE)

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
                val contextText = "Notifikasi dari ${notification.appName} (${notification.packageName})\nJudul: ${notification.title}\nIsi: ${notification.text}"
                val resolvedJson = replacePlaceholders(rule.actionJson, notification)
                executeRule(
                    rule = rule,
                    actionPayload = resolvedJson,
                    triggerSummary = "Notifikasi ${notification.appName}: ${notification.title.ifBlank { notification.text.take(40) }}",
                    aiContextText = contextText
                )
            }
        }
    }

    suspend fun runScheduledRule(ruleId: String): AutomationLogEntry? {
        val rule = store.getRuleById(ruleId) ?: return null
        if (!rule.enabled) return null
        val now = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        return executeRule(
            rule = rule,
            actionPayload = replaceTimePlaceholder(rule.actionJson),
            triggerSummary = "Jadwal tiap ${rule.intervalMinutes} menit",
            aiContextText = "Tugas terjadwal '${rule.name}' dipicu pada $now (interval tiap ${rule.intervalMinutes} menit)."
        )
    }

    suspend fun runRuleNow(rule: AutomationRule): AutomationLogEntry {
        val now = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        return executeRule(
            rule = rule,
            actionPayload = replaceTimePlaceholder(rule.actionJson),
            triggerSummary = "Eksekusi manual",
            aiContextText = "Eksekusi manual aturan '${rule.name}' pada $now."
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
        triggerSummary: String,
        aiContextText: String
    ): AutomationLogEntry {
        val start = System.currentTimeMillis()
        val router = ActionRouter(context.applicationContext)

        // Jika mode Smart AI aktif dan API Key Gemini tersedia, minta Gemini memutuskan aksi/ringkasan
        if (rule.useAi && rule.aiInstruction.isNotBlank()) {
            val apiKey = prefs.getString("gemini_api_key", "")?.trim().orEmpty()
            val modelName = prefs.getString("gemini_selected_model", GeminiCloudEngine.DEFAULT_MODEL)
                ?.trim()
                .orEmpty()
                .ifBlank { GeminiCloudEngine.DEFAULT_MODEL }

            if (apiKey.isNotBlank()) {
                val aiSystemPrompt = """
                    Kamu adalah otak otomasi latar belakang TOWR.
                    Evaluasi kejadian pemicu berdasarkan INSTRUKSI ATURAN pengguna.
                    Pilih salah satu format respons:
                    1. Jika kejadian TIDAK relevan dan tidak perlu tindakan, balas persis: SKIP
                    2. Jika perlu tindakan sistem HP, balas HANYA JSON satu baris (tanpa markdown):
                       - {"action":"notify_user","title":"Judul","text":"Pesan ringkas"}
                       - {"action":"save_note_for_notion","title":"Judul","content":"Ringkasan"}
                       - {"action":"check_email","query":"is:unread"}
                       - {"action":"clean_duplicates","folder":"Download","delete_duplicates":false}
                       - {"action":"share_wa","contact_name":"Nama","text":"Pesan"}
                       - {"steps":[...]}
                    3. Atau balas teks ringkas Bahasa Indonesia untuk dikirim sebagai notifikasi ke pengguna.
                """.trimIndent()

                val aiUserPrompt = "ATURAN: ${rule.name}\nINSTRUKSI: ${rule.aiInstruction}\n\nKEJADIAN:\n$aiContextText"
                val aiOutput = GeminiCloudEngine.askGeminiFlash(
                    apiKey = apiKey,
                    systemPrompt = aiSystemPrompt,
                    conversationHistory = "",
                    userPrompt = aiUserPrompt,
                    customModelName = modelName,
                    temperature = 0.25f
                ).trim()

                if (aiOutput.equals("SKIP", ignoreCase = true)) {
                    store.markRuleExecuted(rule.id)
                    val skipLog = AutomationLogEntry(
                        ruleId = rule.id,
                        ruleName = rule.name,
                        triggerSummary = "$triggerSummary [AI]",
                        resultSummary = "Diabaikan oleh Smart AI (tidak relevan).",
                        isSuccess = true,
                        latencyMs = System.currentTimeMillis() - start
                    )
                    store.addLog(skipLog)
                    return skipLog
                }

                if (!aiOutput.startsWith("ERROR") && aiOutput.isNotBlank()) {
                    val effectiveText = if (aiOutput.contains("\"action\"")) {
                        val aiRes = router.processInstructionBackground(aiOutput)
                        val latency = System.currentTimeMillis() - start
                        store.markRuleExecuted(rule.id)
                        val ok = !aiRes.message.startsWith("Gagal") && !aiRes.message.startsWith("❌")
                        val log = AutomationLogEntry(
                            ruleId = rule.id,
                            ruleName = rule.name,
                            triggerSummary = "$triggerSummary [AI]",
                            resultSummary = aiRes.message.take(260),
                            isSuccess = ok,
                            latencyMs = latency
                        )
                        store.addLog(log)
                        if (rule.notifyOnRun || aiRes.pendingDelete != null) {
                            TowrNotificationHelper.postNotification(
                                context = context.applicationContext,
                                title = "TOWR AI: ${rule.name}",
                                body = aiRes.message.take(220)
                            )
                        }
                        return log
                    } else {
                        aiOutput
                    }

                    val latency = System.currentTimeMillis() - start
                    store.markRuleExecuted(rule.id)
                    val log = AutomationLogEntry(
                        ruleId = rule.id,
                        ruleName = rule.name,
                        triggerSummary = "$triggerSummary [AI]",
                        resultSummary = effectiveText.take(260),
                        isSuccess = true,
                        latencyMs = latency
                    )
                    store.addLog(log)
                    if (rule.notifyOnRun) {
                        TowrNotificationHelper.postNotification(
                            context = context.applicationContext,
                            title = "TOWR AI: ${rule.name}",
                            body = effectiveText.take(220)
                        )
                    }
                    return log
                }
            }
        }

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
