package com.offline.aiassistant.router

import android.content.Context
import com.offline.aiassistant.automation.AutomationRule
import com.offline.aiassistant.automation.AutomationScheduler
import com.offline.aiassistant.automation.AutomationStore
import com.offline.aiassistant.automation.TowrAccessibilityService
import com.offline.aiassistant.automation.TowrNotificationHelper
import com.offline.aiassistant.automation.TowrScreenAgent
import com.offline.aiassistant.automation.TriggerType
import com.offline.aiassistant.tools.AppLauncherTool
import com.offline.aiassistant.tools.FileItemInfo
import com.offline.aiassistant.tools.FileTools
import com.offline.aiassistant.tools.ShareBridgeTool
import com.offline.aiassistant.tools.UsageStatsTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONObject
import android.os.Environment
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class AgentAction(
    val action: String,
    val query: String? = null,
    val file_name: String? = null,
    val min_size_mb: Double? = null,
    val max_size_mb: Double? = null,
    val max_age_hours: Long? = null,
    val sort_by: String? = null,
    val app_name: String? = null,
    val folder: String? = null,
    val delete_duplicates: Boolean? = false,
    val images: List<String>? = null,
    val output_pdf: String? = null,
    val target_app: String? = null,
    val contact_name: String? = null,
    val text: String? = null,
    val file_path: String? = null,
    val title: String? = null,
    val content: String? = null,
    val auto_send: Boolean? = false,
    val direction: String? = null,
    val field_hint: String? = null,
    val global_action: String? = null,
    val limit: Int? = null,
    val rule_id: String? = null,
    val rule_name: String? = null,
    val trigger_type: String? = null,
    val package_filter: String? = null,
    val keyword_filter: String? = null,
    val interval_minutes: Long? = null,
    val delay_minutes: Long? = null,
    val enabled: Boolean? = null,
    val use_ai: Boolean? = false,
    val ai_instruction: String? = null,
    val goal: String? = null,
    val max_steps: Int? = null,
    val task_action: AgentAction? = null,
    val steps: List<AgentAction>? = null
)

data class StepExecutionLog(
    val action: String,
    val detail: String,
    val latencyMs: Long,
    val isSuccess: Boolean
)

// =========================================================================
// KONTRAK DATA P2: GUARDRAIL & KARTU KONFIRMASI HAPUS BERKAS
// =========================================================================
data class PendingDeleteInfo(
    val summaryTitle: String,
    val files: List<FileItemInfo>,
    val fileCount: Int = files.size
)

data class RouterResponse(
    val message: String,
    val files: List<FileItemInfo> = emptyList(),
    val pendingDelete: PendingDeleteInfo? = null,
    val stepLogs: List<StepExecutionLog> = emptyList()
)

class ActionRouter(private val context: Context) {

    val fileTools = FileTools(context)
    private val appLauncherTool = AppLauncherTool(context)
    private val usageStatsTool = UsageStatsTool(context)
    private val shareBridgeTool = ShareBridgeTool(context)
    private val automationStore = AutomationStore(context)

    private val prefs = context.getSharedPreferences("towr_prefs", Context.MODE_PRIVATE)

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    // Eksekusi final saat pengguna menekan tombol "Hapus Permanen" pada kartu dialog
    fun executeConfirmedDelete(pending: PendingDeleteInfo): String {
        var deletedCount = 0
        var failedCount = 0
        for (item in pending.files) {
            val f = File(item.path)
            if (f.exists() && f.delete()) {
                deletedCount++
                FileTools.lastSearchResults.removeAll { it.path == item.path }
            } else {
                failedCount++
            }
        }
        return if (failedCount == 0) {
            "🗑️ Berhasil menghapus semua ($deletedCount berkas) secara permanen."
        } else {
            "🗑️ Berhasil menghapus $deletedCount berkas ($failedCount berkas gagal dihapus)."
        }
    }

    // Fungsi utilitas hapus langsung berdasarkan nama berkas
    fun deleteFileByName(targetName: String): String {
        val cleanName = targetName.trim()
        if (cleanName.isBlank()) return "Sebutkan nama file yang ingin dihapus."
        val found = fileTools.resolveTargetFiles(cleanName)
        if (found.isEmpty()) return "Berkas '$targetName' tidak ditemukan di penyimpanan."
        var deleted = 0
        for (item in found) {
            val f = File(item.path)
            if (f.exists() && f.delete()) {
                deleted++
                FileTools.lastSearchResults.removeAll { it.path == item.path }
            }
        }
        return if (deleted > 0) "Berhasil menghapus $deleted berkas yang cocok dengan '$targetName'."
        else "Gagal menghapus berkas '$targetName'."
    }

    // Menyiapkan respons konfirmasi guardrail sebelum file dihapus
    private fun prepareDeleteResponse(targetName: String): RouterResponse {
        val cleanName = targetName.trim()
        if (cleanName.isBlank()) {
            return RouterResponse("Sebutkan nama file yang ingin dihapus.")
        }
        val found = fileTools.resolveTargetFiles(cleanName)
        if (found.isEmpty()) {
            return RouterResponse("Berkas '$cleanName' tidak ditemukan di penyimpanan.")
        }
        val pending = PendingDeleteInfo(
            summaryTitle = "Konfirmasi Hapus: $cleanName",
            files = found,
            fileCount = found.size
        )
        return RouterResponse(
            message = "Ditemukan ${found.size} berkas '$cleanName'. Konfirmasi untuk menghapus secara permanen:",
            files = found,
            pendingDelete = pending
        )
    }

    suspend fun processInstructionBackground(input: String): RouterResponse =
        processInstructionInternal(input, backgroundMode = true)

    suspend fun processInstruction(input: String): RouterResponse =
        processInstructionInternal(input, backgroundMode = false)

    private suspend fun processInstructionInternal(
        input: String,
        backgroundMode: Boolean
    ): RouterResponse = withContext(Dispatchers.IO) {
        val trimmed = input.trim()

        val actionPlan = extractActionPlan(trimmed)
        if (actionPlan != null) {
            if (actionPlan.isEmpty()) {
                return@withContext RouterResponse("Tidak ada aksi valid yang ditemukan dalam rencana JSON.")
            }
            return@withContext if (actionPlan.size == 1) {
                val start = System.currentTimeMillis()
                val res = executeJsonAction(actionPlan[0], null, backgroundMode)
                val log = StepExecutionLog(
                    action = actionPlan[0].action,
                    detail = res.message.lineSequence().firstOrNull()?.take(80) ?: "",
                    latencyMs = System.currentTimeMillis() - start,
                    isSuccess = !res.message.startsWith("Gagal") && !res.message.startsWith("❌")
                )
                res.copy(stepLogs = listOf(log))
            } else {
                executeActionPlan(actionPlan, backgroundMode)
            }
        }

        val lower = trimmed.lowercase()

        when {
            // PINTASAN INSTAN CEK EMAIL (P3)
            lower.contains("cek email") || lower.contains("email masuk") || lower.contains("baca email") || lower.contains("ada email") -> {
                RouterResponse(fetchEmailsFromGas(null))
            }

            // BACA NOTIFIKASI MASUK (NotificationListenerService)
            lower.contains("cek notifikasi") || lower.contains("baca notifikasi") || lower.contains("notifikasi terbaru") || lower.contains("ada notifikasi") -> {
                RouterResponse(readCapturedNotifications(10, null))
            }

            // DAFTAR ATURAN OTOMASI
            lower.contains("daftar aturan") || lower.contains("aturan otomatis") || lower.contains("list aturan") -> {
                RouterResponse(listAutomationRules())
            }

            // BACA & KENDALI LAYAR (AccessibilityService)
            lower.contains("baca layar") || lower.contains("lihat layar") || lower.contains("isi layar") -> {
                val svc = TowrAccessibilityService.instance
                RouterResponse(svc?.readScreenSummary() ?: accessibilityNotEnabledMessage())
            }

            lower.startsWith("klik ") || lower.startsWith("tekan ") -> {
                val target = trimmed.replace(Regex("(?i)^(klik|tekan)\\s+"), "").trim()
                val svc = TowrAccessibilityService.instance
                RouterResponse(svc?.clickNodeByText(target) ?: accessibilityNotEnabledMessage())
            }

            lower.startsWith("gulir ") || lower.startsWith("scroll ") -> {
                val dir = trimmed.replace(Regex("(?i)^(gulir|scroll)\\s+"), "").trim()
                val svc = TowrAccessibilityService.instance
                RouterResponse(svc?.scrollScreen(dir) ?: accessibilityNotEnabledMessage())
            }

            // EKSEKUSI PENGHAPUSAN FILE DENGAN GUARDRAIL & KARTU KONFIRMASI (P2)
            lower.startsWith("hapus file") || lower.startsWith("hapus") -> {
                if (lower.contains("ganda") || lower.contains("duplikat")) {
                    if (backgroundMode) {
                        val list = fileTools.getDuplicateFilesList("Download")
                        RouterResponse("Ditemukan ${list.size} file duplikat di folder Download. Buka TOWR untuk mengonfirmasi penghapusan.")
                    } else {
                        val msg = fileTools.cleanDuplicateFiles("Download", deleteDuplicates = true)
                        RouterResponse(msg)
                    }
                } else {
                    val targetName = trimmed
                        .replace(Regex("(?i)^(hapus file|hapus)\\s*"), "")
                        .replace(Regex("(?i)(yang bernama|file|berkas)\\s*"), "")
                        .trim()

                    prepareDeleteResponse(targetName)
                }
            }

            // PENGIRIMAN PESAN WHATSAPP
            Regex("\\b(whatsapp|wa)\\b").containsMatchIn(lower) -> {
                val (contactName, waText) = parseWhatsAppCommand(trimmed)
                RouterResponse(shareBridgeTool.shareTextToApp(waText, "whatsapp", contactName))
            }

            Regex("\\b(telegram|tele|tg)\\b").containsMatchIn(lower) -> {
                val messageText = trimmed.replace(Regex("(?i)^(kirim ke telegram|kirim pesan ke telegram|bagikan ke telegram|telegram|tele|tg)\\s*[:,-]?\\s*"), "")
                RouterResponse(shareBridgeTool.shareTextToApp(messageText, "telegram"))
            }

            lower.contains("notion") -> {
                val noteContent = trimmed.replace(Regex("(?i)^(simpan ke notion|catatan notion|notion)\\s*[:,-]?\\s*"), "")
                RouterResponse(shareBridgeTool.saveNoteForNotion("Catatan_TOWR", noteContent))
            }

            lower.startsWith("buka aplikasi") || lower.startsWith("buka") -> {
                val appName = trimmed.replace(Regex("(?i)^(buka aplikasi|buka)\\s*"), "")
                val msg = if (appName.isBlank()) "Sebutkan nama aplikasi yang ingin dibuka." else appLauncherTool.openAppByName(appName)
                RouterResponse(msg)
            }

            lower.contains("file ganda") || lower.contains("duplikat") || lower.contains("file double") -> {
                val list = fileTools.getDuplicateFilesList("Download")
                FileTools.lastSearchResults.clear()
                FileTools.lastSearchResults.addAll(list)
                FileTools.lastSearchQuery = "File duplikat (Download)"
                RouterResponse("Ditemukan ${list.size} file duplikat di folder Download:", list)
            }

            lower.contains("pdf") && (lower.contains("satukan") || lower.contains("ubah") || lower.contains("gabung")) -> {
                val imageList = extractImageNames(trimmed)
                val msg = if (imageList.isEmpty()) "Sebutkan nama file gambar (contoh: foto1.jpg, foto2.jpg)."
                          else fileTools.convertImagesToPdf(imageList, "Dokumen_TOWR.pdf")
                RouterResponse(msg)
            }

            lower.contains("aktivitas") || lower.contains("latar belakang") || lower.contains("pemakaian") -> {
                RouterResponse(usageStatsTool.getRecentUsageSummary())
            }

            lower.startsWith("cari file") || lower.startsWith("cari") || lower.startsWith("temukan") -> {
                var minMb: Double? = null
                var maxMb: Double? = null
                var maxAgeHours: Long? = null
                var folderFilter: String? = null
                var sortBy: String? = null

                val sizeMatch = Regex("(lebih dari|>|di atas)\\s*(\\d+)\\s*(mb|megabyte)", RegexOption.IGNORE_CASE).find(lower)
                if (sizeMatch != null) minMb = sizeMatch.groupValues[2].toDoubleOrNull()

                val smallerMatch = Regex("(kurang dari|<|di bawah)\\s*(\\d+)\\s*(mb|megabyte)", RegexOption.IGNORE_CASE).find(lower)
                if (smallerMatch != null) maxMb = smallerMatch.groupValues[2].toDoubleOrNull()

                val hoursMatch = Regex("(\\d+)\\s*jam\\s*(terakhir|ke belakang)?", RegexOption.IGNORE_CASE).find(lower)
                if (hoursMatch != null) maxAgeHours = hoursMatch.groupValues[1].toLongOrNull()

                if (lower.contains("folder download") || lower.contains("di download") || lower.contains("unduhan")) {
                    folderFilter = "Download"
                }

                if (lower.contains("paling lama") || lower.contains("terlama")) sortBy = "oldest"
                if (lower.contains("paling baru") || lower.contains("terbaru")) sortBy = "newest"
                if (lower.contains("paling besar") || lower.contains("terbesar")) sortBy = "largest"

                val cleanQuery = trimmed
                    .replace(Regex("(?i)^(cari file|cari|temukan)\\s*"), "")
                    .replace(Regex("(?i)(\\d+\\s*jam\\s*(terakhir|ke belakang)?|folder\\s+download|di\\s+download|unduhan)"), "")
                    .replace(Regex("(?i)(yang|berukuran|lebih dari|kurang dari|di atas|di bawah|\\d+\\s*mb|paling lama|paling baru|paling besar|terlama|terbaru|terbesar)"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()

                val foundFiles = fileTools.searchFilesAdvanced(
                    query = cleanQuery,
                    minSizeMb = minMb,
                    maxSizeMb = maxMb,
                    sortBy = sortBy,
                    maxAgeHours = maxAgeHours,
                    folderFilter = folderFilter
                )

                if (foundFiles.isEmpty()) {
                    RouterResponse("Tidak ditemukan file yang memenuhi kriteria pencarian.")
                } else {
                    RouterResponse("Ditemukan ${foundFiles.size} file yang cocok:", foundFiles)
                }
            }

            else -> {
                RouterResponse("Instruksi diterima: '$trimmed'.\nGunakan tombol cepat atau beri perintah spesifik.")
            }
        }
    }

    private suspend fun executeActionPlan(
        actions: List<AgentAction>,
        backgroundMode: Boolean
    ): RouterResponse {
        val stepLogs = mutableListOf<StepExecutionLog>()
        val messages = mutableListOf<String>()
        var latestFiles: List<FileItemInfo> = emptyList()
        var pendingDelete: PendingDeleteInfo? = null
        var lastGeneratedFilePath: String? = null

        for ((index, action) in actions.withIndex()) {
            val stepStart = System.currentTimeMillis()
            val response = try {
                executeJsonAction(action, lastGeneratedFilePath, backgroundMode)
            } catch (e: Exception) {
                RouterResponse("Gagal menjalankan langkah ${index + 1} (${action.action}): ${e.localizedMessage}")
            }
            val latency = System.currentTimeMillis() - stepStart

            if (action.action.equals("images_to_pdf", ignoreCase = true) && response.message.startsWith("Berhasil")) {
                val pdfName = action.output_pdf ?: "TOWR_Result.pdf"
                val candidate = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), pdfName)
                if (candidate.exists()) {
                    lastGeneratedFilePath = candidate.absolutePath
                }
            }

            if (response.files.isNotEmpty()) {
                latestFiles = response.files
            }

            val isSuccess = !response.message.startsWith("Gagal") &&
                !response.message.startsWith("❌") &&
                !response.message.startsWith("Aksi '")
            stepLogs.add(
                StepExecutionLog(
                    action = "Langkah ${index + 1}: ${action.action}",
                    detail = response.message.lineSequence().firstOrNull()?.take(80) ?: "",
                    latencyMs = latency,
                    isSuccess = isSuccess
                )
            )
            messages.add("${index + 1}. ${response.message}")

            if (response.pendingDelete != null) {
                pendingDelete = response.pendingDelete
                if (index < actions.lastIndex) {
                    messages.add("⏸️ Sisa ${actions.size - 1 - index} langkah ditunda menunggu konfirmasi penghapusan.")
                }
                break
            }
        }

        return RouterResponse(
            message = "⚡ Eksekusi beruntun (${stepLogs.size}/${actions.size} langkah):\n\n" + messages.joinToString("\n\n"),
            files = latestFiles,
            pendingDelete = pendingDelete,
            stepLogs = stepLogs
        )
    }

    private suspend fun executeJsonAction(
        action: AgentAction,
        fallbackFilePath: String?,
        backgroundMode: Boolean
    ): RouterResponse {
        return when (action.action.lowercase()) {
            // INTEGRASI EMAIL (GOOGLE APPS SCRIPT)
            "check_email", "fetch_emails", "get_emails", "read_emails", "list_emails", "email" -> {
                RouterResponse(fetchEmailsFromGas(action.query))
            }
            "delete_file" -> {
                val target = action.file_name ?: action.query ?: ""
                prepareDeleteResponse(target)
            }
            "search_files" -> {
                val list = fileTools.searchFilesAdvanced(
                    query = action.query ?: action.file_name ?: "",
                    minSizeMb = action.min_size_mb,
                    maxSizeMb = action.max_size_mb,
                    sortBy = action.sort_by,
                    maxAgeHours = action.max_age_hours,
                    folderFilter = action.folder
                )
                RouterResponse("Ditemukan ${list.size} file:", list)
            }
            "clean_duplicates" -> {
                if (action.delete_duplicates == true && !backgroundMode) {
                    RouterResponse(fileTools.cleanDuplicateFiles(action.folder ?: "Download", deleteDuplicates = true))
                } else {
                    val folder = action.folder ?: "Download"
                    val list = fileTools.getDuplicateFilesList(folder)
                    FileTools.lastSearchResults.clear()
                    FileTools.lastSearchResults.addAll(list)
                    FileTools.lastSearchQuery = "File duplikat ($folder)"
                    val note = if (action.delete_duplicates == true && backgroundMode) {
                        " (penghapusan otomatis ditahan, buka TOWR untuk konfirmasi)"
                    } else ""
                    RouterResponse("Ditemukan ${list.size} file ganda di $folder$note:", list)
                }
            }
            "images_to_pdf" -> RouterResponse(fileTools.convertImagesToPdf(action.images ?: emptyList(), action.output_pdf ?: "TOWR_Result.pdf"))
            "open_app" -> RouterResponse(appLauncherTool.openAppByName(action.app_name ?: ""))
            "inspect_usage" -> RouterResponse(usageStatsTool.getRecentUsageSummary())
            "share_wa" -> {
                val openResult = shareBridgeTool.shareTextToApp(action.text ?: "", "whatsapp", action.contact_name)
                if (action.auto_send == true) {
                    val queued = TowrAccessibilityService.scheduleWhatsAppAutoSend()
                    val suffix = if (queued) {
                        "\n🤖 Auto-kirim diaktifkan via Accessibility Service."
                    } else {
                        "\n⚠️ Auto-kirim belum aktif. Aktifkan 'TOWR Screen Automation' di Panel Otomasi agar tombol Kirim ditekan otomatis."
                    }
                    RouterResponse(openResult + suffix)
                } else {
                    RouterResponse(openResult)
                }
            }
            "share_text" -> RouterResponse(shareBridgeTool.shareTextToApp(action.text ?: "", action.target_app ?: "general", action.contact_name))
            "share_file" -> {
                val requestedPath = action.file_path?.trim().orEmpty()
                val resolvedPath = when {
                    requestedPath.isNotBlank() && File(requestedPath).exists() -> requestedPath
                    requestedPath.isNotBlank() -> fileTools.resolveTargetFiles(requestedPath).firstOrNull()?.path ?: requestedPath
                    !fallbackFilePath.isNullOrBlank() -> fallbackFilePath
                    else -> FileTools.lastSearchResults.firstOrNull()?.path ?: ""
                }
                if (resolvedPath.isBlank()) {
                    RouterResponse("Sebutkan berkas yang ingin dibagikan.")
                } else {
                    RouterResponse(shareBridgeTool.shareFileToApp(resolvedPath, action.target_app ?: "general"))
                }
            }
            "save_note_for_notion" -> RouterResponse(shareBridgeTool.saveNoteForNotion(action.title ?: "Catatan", action.content ?: ""))

            // NOTIFIKASI (NotificationListenerService & NotificationHelper)
            "read_notifications", "check_notifications", "get_notifications" -> {
                RouterResponse(readCapturedNotifications(action.limit ?: 10, action.package_filter ?: action.query))
            }
            "notify_user", "notify" -> {
                val title = action.title?.ifBlank { "TOWR Reminder" } ?: "TOWR Reminder"
                val body = action.text ?: action.content ?: action.query ?: ""
                val ok = TowrNotificationHelper.postNotification(context, title, body)
                if (ok) RouterResponse("🔔 Notifikasi terkirim: $title")
                else RouterResponse("⚠️ Izin notifikasi belum aktif. Aktifkan izin notifikasi di Panel Otomasi.")
            }

            // OTOMASI LAYAR (AccessibilityService)
            "read_screen", "inspect_screen" -> {
                val svc = TowrAccessibilityService.instance
                RouterResponse(svc?.readScreenSummary() ?: accessibilityNotEnabledMessage())
            }
            "click_screen", "tap_screen" -> {
                val target = action.text ?: action.query ?: ""
                val svc = TowrAccessibilityService.instance
                RouterResponse(svc?.clickNodeByText(target) ?: accessibilityNotEnabledMessage())
            }
            "input_screen_text", "type_text" -> {
                val svc = TowrAccessibilityService.instance
                RouterResponse(svc?.inputText(action.text ?: "", action.field_hint) ?: accessibilityNotEnabledMessage())
            }
            "scroll_screen" -> {
                val svc = TowrAccessibilityService.instance
                RouterResponse(svc?.scrollScreen(action.direction ?: "down") ?: accessibilityNotEnabledMessage())
            }
            "global_action" -> {
                val svc = TowrAccessibilityService.instance
                RouterResponse(svc?.performSystemAction(action.global_action ?: action.text ?: "") ?: accessibilityNotEnabledMessage())
            }
            "run_goal", "agent_goal", "automate_ui" -> {
                val goalText = (action.goal ?: action.text ?: action.query).orEmpty().trim()
                if (goalText.isBlank()) {
                    RouterResponse("Sebutkan tujuan otomasi layar yang ingin dijalankan.")
                } else if (backgroundMode) {
                    TowrNotificationHelper.postNotification(
                        context,
                        "TOWR Smart Agent",
                        "Tujuan layar '$goalText' siap dijalankan saat Anda membuka TOWR."
                    )
                    RouterResponse("⏸️ Otomasi layar '$goalText' ditunda karena dipicu di latar belakang.")
                } else {
                    val result = TowrScreenAgent(context).runGoal(goalText, action.max_steps ?: 6)
                    RouterResponse(result.summary)
                }
            }

            // ATURAN OTOMASI & PENJADWALAN (WorkManager)
            "list_rules" -> RouterResponse(listAutomationRules())
            "create_rule" -> RouterResponse(createAutomationRuleFromAction(action))
            "toggle_rule" -> {
                val target = action.rule_id ?: action.rule_name ?: action.query ?: ""
                val updated = automationStore.toggleRule(target, action.enabled)
                if (updated == null) {
                    RouterResponse("Aturan '$target' tidak ditemukan.")
                } else {
                    AutomationScheduler.scheduleRule(context, updated)
                    RouterResponse("⚡ Aturan '${updated.name}' sekarang ${if (updated.enabled) "AKTIF" else "NONAKTIF"}.")
                }
            }
            "delete_rule" -> {
                val target = action.rule_id ?: action.rule_name ?: action.query ?: ""
                val removed = automationStore.deleteRule(target)
                if (removed == null) {
                    RouterResponse("Aturan '$target' tidak ditemukan.")
                } else {
                    AutomationScheduler.cancelRule(context, removed.id)
                    RouterResponse("🗑️ Aturan '${removed.name}' berhasil dihapus.")
                }
            }
            "schedule_action" -> {
                val delayMin = (action.delay_minutes ?: action.interval_minutes ?: 15L).coerceAtLeast(1L)
                val label = action.rule_name ?: action.title ?: "Tugas Terjadwal TOWR"
                val nestedJson = when {
                    !action.steps.isNullOrEmpty() -> jsonParser.encodeToString(action.steps)
                    action.task_action != null -> jsonParser.encodeToString(action.task_action)
                    else -> {
                        val fallbackText = action.text ?: action.content ?: action.query ?: label
                        jsonParser.encodeToString(
                            AgentAction(action = "notify_user", title = label, text = fallbackText)
                        )
                    }
                }
                AutomationScheduler.scheduleOneOffAction(context, label, nestedJson, delayMin)
                RouterResponse("⏰ Tugas '$label' dijadwalkan berjalan dalam $delayMin menit via WorkManager.")
            }

            else -> RouterResponse("Aksi '${action.action}' tidak dikenali oleh sistem TOWR.")
        }
    }

    private fun accessibilityNotEnabledMessage(): String {
        return "⚠️ Layanan Aksesibilitas TOWR belum aktif.\nBuka ikon Panel Otomasi [⚡] di kanan atas > Aktifkan 'TOWR Screen Automation'."
    }

    private fun readCapturedNotifications(limit: Int, filter: String?): String {
        val all = automationStore.getCapturedNotifications()
        if (all.isEmpty()) {
            return "🔔 Belum ada notifikasi yang tercatat.\nPastikan izin 'TOWR Notification Trigger' aktif di Panel Otomasi."
        }
        val q = filter?.trim().orEmpty()
        val filtered = if (q.isBlank()) all else all.filter {
            it.appName.contains(q, ignoreCase = true) ||
                it.packageName.contains(q, ignoreCase = true) ||
                it.title.contains(q, ignoreCase = true) ||
                it.text.contains(q, ignoreCase = true)
        }
        val shown = filtered.take(limit.coerceIn(1, 20))
        if (shown.isEmpty()) {
            return "🔔 Tidak ada notifikasi yang cocok dengan filter '$q'."
        }
        val sdf = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        return buildString {
            append("🔔 ${shown.size} Notifikasi Terbaru:\n\n")
            shown.forEachIndexed { idx, n ->
                val timeStr = sdf.format(Date(n.timestamp))
                append("${idx + 1}. [${n.appName} • $timeStr]\n")
                if (n.title.isNotBlank()) append("   • ${n.title}\n")
                if (n.text.isNotBlank()) append("   • ${n.text.take(140)}\n")
            }
        }.trim()
    }

    private fun listAutomationRules(): String {
        val rules = automationStore.getRules()
        if (rules.isEmpty()) {
            return "⚡ Belum ada aturan otomasi.\nKetuk ikon Panel Otomasi [⚡] di kanan atas untuk membuat aturan dari template atau custom."
        }
        return buildString {
            append("⚡ Daftar Aturan Otomasi (${rules.size}):\n\n")
            rules.forEachIndexed { idx, r ->
                val status = if (r.enabled) "🟢 AKTIF" else "⚪ NONAKTIF"
                val aiBadge = if (r.useAi) " [Smart AI]" else ""
                val triggerDesc = when (r.triggerType) {
                    TriggerType.NOTIFICATION -> "Notifikasi (${r.packageFilter.ifBlank { "semua app" }}${if (r.keywordFilter.isNotBlank()) ", kata: '${r.keywordFilter}'" else ""})"
                    TriggerType.SCHEDULE -> "Tiap ${r.intervalMinutes} menit"
                }
                append("${idx + 1}. [${r.id}] ${r.name}$aiBadge — $status\n")
                append("   • Trigger: $triggerDesc\n")
            }
        }.trim()
    }

    private fun createAutomationRuleFromAction(action: AgentAction): String {
        val name = action.rule_name?.trim().orEmpty().ifBlank { "Aturan TOWR Baru" }
        val trig = if (action.trigger_type.equals("notification", ignoreCase = true)) {
            TriggerType.NOTIFICATION
        } else {
            TriggerType.SCHEDULE
        }
        val payloadJson = when {
            !action.steps.isNullOrEmpty() -> jsonParser.encodeToString(action.steps)
            action.task_action != null -> jsonParser.encodeToString(action.task_action)
            !action.text.isNullOrBlank() && action.text.trim().startsWith("{") -> action.text.trim()
            else -> jsonParser.encodeToString(
                AgentAction(action = "notify_user", title = name, text = action.text ?: action.content ?: "Aturan '$name' aktif.")
            )
        }
        val aiInstr = action.ai_instruction?.trim().orEmpty()
        val useAiFlag = action.use_ai == true || aiInstr.isNotBlank()
        val rule = AutomationRule(
            name = name,
            enabled = true,
            triggerType = trig,
            packageFilter = action.package_filter?.trim().orEmpty(),
            keywordFilter = action.keyword_filter?.trim().orEmpty(),
            intervalMinutes = (action.interval_minutes ?: 60L).coerceAtLeast(15L),
            actionJson = payloadJson,
            notifyOnRun = true,
            useAi = useAiFlag,
            aiInstruction = aiInstr
        )
        automationStore.upsertRule(rule)
        if (rule.triggerType == TriggerType.SCHEDULE) {
            AutomationScheduler.scheduleRule(context, rule)
        }
        val modeLabel = if (useAiFlag) " (Smart AI Gemini aktif)" else ""
        return "✅ Aturan otomasi '${rule.name}'$modeLabel berhasil dibuat (ID: ${rule.id}) dan diaktifkan!"
    }

    private fun parseWhatsAppCommand(trimmed: String): Pair<String?, String> {
        val stripped = trimmed
            .replace(Regex("(?i)^(kirim\\s+(pesan\\s+)?(ke\\s+)?(wa|whatsapp)|chat\\s+(wa|whatsapp)|wa|whatsapp)\\s*[:,-]?\\s*"), "")
            .trim()

        // Pola: "ke Budi: halo apa kabar" atau "Budi: halo apa kabar"
        val colonMatch = Regex("(?i)^(?:ke\\s+)?([^:,-]+?)\\s*[:,]\\s*(.*)$").find(stripped)
        if (colonMatch != null) {
            val contact = colonMatch.groupValues[1].trim()
            val message = colonMatch.groupValues[2].trim()
            return Pair(contact.ifBlank { null }, message)
        }

        // Pola: "ke Budi pesan halo apa kabar" / "ke Budi halo"
        val toMatch = Regex("(?i)^ke\\s+([^\\s]+)(?:\\s+(?:pesan|isi|bilang)\\s+|\\s+)?(.*)$").find(stripped)
        if (toMatch != null) {
            val contact = toMatch.groupValues[1].trim()
            val message = toMatch.groupValues[2].trim()
            return Pair(contact.ifBlank { null }, message)
        }

        return Pair(null, stripped)
    }

    private suspend fun fetchEmailsFromGas(query: String?): String = withContext(Dispatchers.IO) {
        val rawUrl = prefs.getString("gas_webhook_url", "")?.trim() ?: ""
        if (rawUrl.isBlank()) {
            return@withContext "⚠️ URL Webhook GAS belum diisi.\n\nBuka Pengaturan [⚙️] di kanan atas dan tempelkan Webhook URL dari Google Apps Script Anda."
        }
        if (!rawUrl.endsWith("/exec")) {
            return@withContext "⚠️ URL Webhook GAS harus berakhiran '/exec'.\n\nURL tersimpan saat ini: $rawUrl\nSilakan periksa kembali tautan Web App Anda di menu Pengaturan [⚙️]."
        }

        try {
            val qParam = if (!query.isNullOrBlank()) "&q=" + URLEncoder.encode(query, "UTF-8") else ""
            val targetUrl = "$rawUrl?action=get_inbox$qParam"

            val responseBody = executeHttpGetWithRedirect(targetUrl)
            parseGasEmailResponse(responseBody)
        } catch (e: Exception) {
            "❌ Gagal mengambil email dari Google Apps Script:\n${e.localizedMessage ?: "Koneksi terputus atau timeout."}"
        }
    }

    private fun executeHttpGetWithRedirect(initialUrl: String): String {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects < 5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 15000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "TOWR-Android-Assistant")
                setRequestProperty("Accept", "application/json")
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == 307 || code == 308) {
                val newLocation = conn.getHeaderField("Location")
                conn.disconnect()
                if (!newLocation.isNullOrBlank()) {
                    currentUrl = newLocation
                    redirects++
                    continue
                }
            }

            if (code in 200..299) {
                val response = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                return response
            } else {
                val errStream = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: "HTTP $code"
                conn.disconnect()
                throw Exception("Server GAS merespons HTTP $code: $errStream")
            }
        }
        throw Exception("Terlalu banyak pengalihan (redirect) dari Google Apps Script.")
    }

    private fun parseGasEmailResponse(jsonString: String): String {
        return try {
            val root = JSONObject(jsonString)
            val status = root.optString("status", "")
            if (status != "success") {
                val errMsg = root.optString("message", "Terjadi kendala pada skrip GAS.")
                return "⚠️ Respon Google Apps Script: $errMsg"
            }

            val emailsArray = root.optJSONArray("emails")
            val count = emailsArray?.length() ?: 0
            if (count == 0) {
                return "📬 Kotak Masuk Bersih!\nTidak ada email belum dibaca di akun Google Anda."
            }

            val sb = StringBuilder()
            sb.append("📬 Ditemukan $count Email Masuk Terbaru:\n\n")

            for (i in 0 until count) {
                val emailObj = emailsArray!!.getJSONObject(i)
                val from = emailObj.optString("from", "Pengirim Tidak Diketahui")
                val subject = emailObj.optString("subject", "(Tanpa Subjek)")
                val snippet = emailObj.optString("snippet", "")

                sb.append("📩 [${i + 1}] $subject\n")
                sb.append("   • Dari: $from\n")
                if (snippet.isNotBlank()) {
                    val cleanSnippet = snippet.take(120).replace("\n", " ").trim()
                    sb.append("   • Cuplikan: \"$cleanSnippet...\"\n")
                }
                if (i < count - 1) sb.append("\n")
            }
            sb.toString()
        } catch (e: Exception) {
            "Respon GAS diterima namun format tidak standar:\n${jsonString.take(300)}"
        }
    }

    private fun extractImageNames(text: String): List<String> {
        val regex = Regex("([a-zA-Z0-9_-]+\\.(jpg|jpeg|png))", RegexOption.IGNORE_CASE)
        return regex.findAll(text).map { it.value }.toList()
    }

    private fun extractActionPlan(text: String): List<AgentAction>? {
        val cleaned = text
            .replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()

        if (!cleaned.contains("\"action\"")) return null

        // 1. Cek jika formatnya adalah {"steps": [...]} atau {"action": ...}
        val objStart = cleaned.indexOf('{')
        val objEnd = cleaned.lastIndexOf('}')
        val arrStart = cleaned.indexOf('[')
        val arrEnd = cleaned.lastIndexOf(']')

        // Jika JSON array muncul lebih dulu daripada object, parse sebagai array langkah
        if (arrStart != -1 && arrEnd > arrStart && (objStart == -1 || arrStart < objStart)) {
            val arrCandidate = cleaned.substring(arrStart, arrEnd + 1).trim()
            val parsedArray = tryParseActionArray(arrCandidate)
            if (parsedArray != null) return parsedArray
        }

        if (objStart != -1 && objEnd > objStart) {
            val objCandidate = cleaned.substring(objStart, objEnd + 1).trim()
            try {
                val element = jsonParser.parseToJsonElement(objCandidate)
                if (element is JsonObject) {
                    val stepsElement = element["steps"]
                    if (stepsElement is JsonArray) {
                        val actions = stepsElement.mapNotNull { step ->
                            try {
                                jsonParser.decodeFromString<AgentAction>(step.toString())
                            } catch (_: Exception) {
                                null
                            }
                        }
                        if (actions.isNotEmpty()) return actions
                    }
                    if (element.containsKey("action")) {
                        return listOf(jsonParser.decodeFromString<AgentAction>(objCandidate))
                    }
                }
            } catch (_: Exception) {
                return null
            }
        }

        if (arrStart != -1 && arrEnd > arrStart) {
            val arrCandidate = cleaned.substring(arrStart, arrEnd + 1).trim()
            return tryParseActionArray(arrCandidate)
        }

        return null
    }

    private fun tryParseActionArray(candidate: String): List<AgentAction>? {
        return try {
            val element = jsonParser.parseToJsonElement(candidate)
            if (element is JsonArray) {
                val actions = element.mapNotNull { item ->
                    if (item is JsonObject && item.containsKey("action")) {
                        try {
                            jsonParser.decodeFromString<AgentAction>(item.toString())
                        } catch (_: Exception) {
                            null
                        }
                    } else null
                }
                actions.ifEmpty { null }
            } else null
        } catch (_: Exception) {
            null
        }
    }
}
