package com.offline.aiassistant.automation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class AutomationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_RULE_ID = "rule_id"
        const val KEY_ONE_OFF_ACTION_JSON = "one_off_action_json"
        const val KEY_ONE_OFF_LABEL = "one_off_label"
    }

    override suspend fun doWork(): Result {
        val engine = AutomationEngine(applicationContext)
        val ruleId = inputData.getString(KEY_RULE_ID)
        if (!ruleId.isNullOrBlank()) {
            engine.runScheduledRule(ruleId)
            return Result.success()
        }

        val actionJson = inputData.getString(KEY_ONE_OFF_ACTION_JSON)
        if (!actionJson.isNullOrBlank()) {
            val label = inputData.getString(KEY_ONE_OFF_LABEL) ?: "Tugas Terjadwal"
            engine.runAdHocAction(label, actionJson, triggerSummary = "Jadwal satu kali (WorkManager)")
            return Result.success()
        }

        return Result.success()
    }
}

object AutomationScheduler {

    private fun workNameForRule(ruleId: String): String = "towr_rule_$ruleId"

    fun scheduleRule(context: Context, rule: AutomationRule) {
        val wm = WorkManager.getInstance(context.applicationContext)
        val workName = workNameForRule(rule.id)

        if (!rule.enabled || rule.triggerType != TriggerType.SCHEDULE) {
            wm.cancelUniqueWork(workName)
            return
        }

        val safeInterval = rule.intervalMinutes.coerceAtLeast(15L)
        val inputData = Data.Builder()
            .putString(AutomationWorker.KEY_RULE_ID, rule.id)
            .build()

        val request = PeriodicWorkRequestBuilder<AutomationWorker>(safeInterval, TimeUnit.MINUTES)
            .setInputData(inputData)
            .build()

        wm.enqueueUniquePeriodicWork(
            workName,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelRule(context: Context, ruleId: String) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(workNameForRule(ruleId))
    }

    fun rescheduleAllEnabledRules(context: Context) {
        val store = AutomationStore(context.applicationContext)
        val rules = store.getRules()
        for (rule in rules) {
            if (rule.enabled && rule.triggerType == TriggerType.SCHEDULE) {
                val wm = WorkManager.getInstance(context.applicationContext)
                val safeInterval = rule.intervalMinutes.coerceAtLeast(15L)
                val inputData = Data.Builder()
                    .putString(AutomationWorker.KEY_RULE_ID, rule.id)
                    .build()
                val request = PeriodicWorkRequestBuilder<AutomationWorker>(safeInterval, TimeUnit.MINUTES)
                    .setInputData(inputData)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    workNameForRule(rule.id),
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }
    }

    fun scheduleOneOffAction(
        context: Context,
        label: String,
        actionJson: String,
        delayMinutes: Long
    ) {
        val safeDelay = delayMinutes.coerceAtLeast(1L)
        val inputData = Data.Builder()
            .putString(AutomationWorker.KEY_ONE_OFF_LABEL, label)
            .putString(AutomationWorker.KEY_ONE_OFF_ACTION_JSON, actionJson)
            .build()

        val request = OneTimeWorkRequestBuilder<AutomationWorker>()
            .setInitialDelay(safeDelay, TimeUnit.MINUTES)
            .setInputData(inputData)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueue(request)
    }
}
