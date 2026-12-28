package com.offline.aiassistant.automation

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AutomationStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    companion object {
        private const val PREFS_NAME = "towr_automation_store"
        private const val KEY_RULES = "rules_json"
        private const val KEY_NOTIFICATIONS = "notifications_json"
        private const val KEY_LOGS = "logs_json"
        private const val MAX_NOTIFICATIONS = 50
        private const val MAX_LOGS = 50
        private val lock = Any()
    }

    fun getRules(): List<AutomationRule> = synchronized(lock) {
        val raw = prefs.getString(KEY_RULES, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<AutomationRule>>(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getRuleById(id: String): AutomationRule? = getRules().firstOrNull { it.id == id }

    fun saveRules(rules: List<AutomationRule>) = synchronized(lock) {
        prefs.edit().putString(KEY_RULES, json.encodeToString(rules)).apply()
    }

    fun upsertRule(rule: AutomationRule) = synchronized(lock) {
        val current = getRules().toMutableList()
        val idx = current.indexOfFirst { it.id == rule.id }
        if (idx >= 0) {
            current[idx] = rule
        } else {
            current.add(0, rule)
        }
        saveRules(current)
    }

    fun toggleRule(idOrName: String, enabled: Boolean? = null): AutomationRule? = synchronized(lock) {
        val current = getRules().toMutableList()
        val query = idOrName.trim()
        val idx = current.indexOfFirst {
            it.id.equals(query, ignoreCase = true) ||
                it.name.contains(query, ignoreCase = true)
        }
        if (idx == -1) return null
        val target = current[idx]
        val updated = target.copy(enabled = enabled ?: !target.enabled)
        current[idx] = updated
        saveRules(current)
        return updated
    }

    fun deleteRule(idOrName: String): AutomationRule? = synchronized(lock) {
        val current = getRules().toMutableList()
        val query = idOrName.trim()
        val idx = current.indexOfFirst {
            it.id.equals(query, ignoreCase = true) ||
                it.name.contains(query, ignoreCase = true)
        }
        if (idx == -1) return null
        val removed = current.removeAt(idx)
        saveRules(current)
        return removed
    }

    fun markRuleExecuted(ruleId: String, timestamp: Long = System.currentTimeMillis()) = synchronized(lock) {
        val current = getRules().toMutableList()
        val idx = current.indexOfFirst { it.id == ruleId }
        if (idx >= 0) {
            current[idx] = current[idx].copy(lastRunAt = timestamp)
            saveRules(current)
        }
    }

    fun getCapturedNotifications(): List<CapturedNotification> = synchronized(lock) {
        val raw = prefs.getString(KEY_NOTIFICATIONS, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<CapturedNotification>>(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addCapturedNotification(notification: CapturedNotification) = synchronized(lock) {
        val current = getCapturedNotifications().toMutableList()
        current.add(0, notification)
        val trimmed = current.take(MAX_NOTIFICATIONS)
        prefs.edit().putString(KEY_NOTIFICATIONS, json.encodeToString(trimmed)).apply()
    }

    fun clearCapturedNotifications() = synchronized(lock) {
        prefs.edit().remove(KEY_NOTIFICATIONS).apply()
    }

    fun getLogs(): List<AutomationLogEntry> = synchronized(lock) {
        val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<AutomationLogEntry>>(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addLog(entry: AutomationLogEntry) = synchronized(lock) {
        val current = getLogs().toMutableList()
        current.add(0, entry)
        val trimmed = current.take(MAX_LOGS)
        prefs.edit().putString(KEY_LOGS, json.encodeToString(trimmed)).apply()
    }

    fun clearLogs() = synchronized(lock) {
        prefs.edit().remove(KEY_LOGS).apply()
    }
}
