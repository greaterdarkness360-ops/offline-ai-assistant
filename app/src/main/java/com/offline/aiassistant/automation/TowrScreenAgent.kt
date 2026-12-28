package com.offline.aiassistant.automation

import android.content.Context
import com.offline.aiassistant.ai.GeminiCloudEngine
import com.offline.aiassistant.tools.AppLauncherTool
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class ScreenAgentDecision(
    val action: String,
    val text: String? = null,
    val app_name: String? = null,
    val field_hint: String? = null,
    val direction: String? = null,
    val global_action: String? = null,
    val reason: String? = null
)

data class ScreenAgentResult(
    val completed: Boolean,
    val summary: String,
    val stepsTaken: List<String>
)

/**
 * Agen Otomasi Layar (Observe -> Think -> Act) berbasis Gemini.
 * Membaca struktur layar lewat TowrAccessibilityService, meminta Gemini
 * memilih SATU langkah JSON terbaik, mengeksekusinya, lalu mengulang
 * sampai tujuan tercapai atau batas langkah habis.
 */
class TowrScreenAgent(private val context: Context) {

    private val prefs = context.getSharedPreferences("towr_prefs", Context.MODE_PRIVATE)
    private val appLauncher = AppLauncherTool(context)
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    companion object {
        private val SCREEN_AGENT_SYSTEM_PROMPT = """
            Kamu adalah agen otomasi layar Android TOWR yang menjalankan loop Observe -> Think -> Act.
            Kamu menerima TUJUAN pengguna, RIWAYAT LANGKAH sebelumnya, dan daftar ELEMEN LAYAR AKTIF saat ini.
            Tugasmu: pilih TEPAT SATU langkah berikutnya dalam format JSON satu baris (tanpa markdown code block).

            Aksi yang tersedia:
            - Buka aplikasi: {"action": "open_app", "app_name": "NamaAplikasi", "reason": "alasan singkat"}
            - Klik elemen layar: {"action": "click_screen", "text": "TeksPersisAtauSebagian", "reason": "alasan singkat"}
            - Ketik teks di kolom input: {"action": "input_screen_text", "text": "isi teks", "field_hint": null, "reason": "alasan singkat"}
            - Gulir layar: {"action": "scroll_screen", "direction": "down|up", "reason": "alasan singkat"}
            - Tombol sistem: {"action": "global_action", "global_action": "back|home|recents|notifications|screenshot", "reason": "alasan singkat"}
            - Tunggu sebentar (animasi/loading): {"action": "wait", "reason": "alasan singkat"}
            - Selesai (tujuan tercapai): {"action": "done", "text": "ringkasan hasil dalam Bahasa Indonesia"}
            - Gagal/butuh bantuan user (login, OTP, pembayaran, captcha, atau tidak yakin): {"action": "fail", "text": "penjelasan singkat mengapa berhenti"}

            ATURAN KEAMANAN & KETELITIAN:
            1. Jangan pernah menekan tombol hapus permanen, transfer uang, beli/bayar, atau kirim konfirmasi sensitif tanpa persetujuan langsung. Gunakan "fail" dan minta pengguna mengonfirmasi.
            2. Jangan mengulang langkah yang sama persis jika layar tidak berubah.
            3. Balas HANYA satu objek JSON valid.
        """.trimIndent()
    }

    suspend fun runGoal(goal: String, maxSteps: Int = 6): ScreenAgentResult {
        val svc = TowrAccessibilityService.instance
            ?: return ScreenAgentResult(
                completed = false,
                summary = "⚠️ Layanan Aksesibilitas TOWR belum aktif.\nBuka Panel Otomasi [Build] > Izin > Aktifkan 'TOWR Screen Automation'.",
                stepsTaken = emptyList()
            )

        val apiKey = prefs.getString("gemini_api_key", "")?.trim().orEmpty()
        val modelName = prefs.getString("gemini_selected_model", GeminiCloudEngine.DEFAULT_MODEL)
            ?.trim()
            .orEmpty()
            .ifBlank { GeminiCloudEngine.DEFAULT_MODEL }

        if (apiKey.isBlank()) {
            return ScreenAgentResult(
                completed = false,
                summary = "⚠️ Mode Smart Agent membutuhkan API Key Gemini.\nBuka Pengaturan [⚙️], aktifkan Mode Hybrid Cloud, lalu tempel API Key Gemini Anda.",
                stepsTaken = emptyList()
            )
        }

        val stepsLimit = maxSteps.coerceIn(1, 10)
        val history = mutableListOf<String>()

        for (step in 1..stepsLimit) {
            val screenSnapshot = svc.readScreenSummary(maxItems = 50)
            val userPrompt = buildString {
                append("TUJUAN PENGGUNA: $goal\n")
                append("LANGKAH KE: $step dari $stepsLimit\n\n")
                if (history.isNotEmpty()) {
                    append("RIWAYAT LANGKAH SEBELUMNYA:\n")
                    history.forEach { append("- $it\n") }
                    append("\n")
                }
                append("ELEMEN LAYAR AKTIF SAAT INI:\n$screenSnapshot\n")
            }

            val rawDecision = GeminiCloudEngine.askGeminiFlash(
                apiKey = apiKey,
                systemPrompt = SCREEN_AGENT_SYSTEM_PROMPT,
                conversationHistory = "",
                userPrompt = userPrompt,
                customModelName = modelName,
                temperature = 0.2f
            )

            if (rawDecision.startsWith("ERROR")) {
                return ScreenAgentResult(
                    completed = false,
                    summary = "❌ Agen layar berhenti pada langkah $step karena kendala Gemini:\n$rawDecision",
                    stepsTaken = history
                )
            }

            val decision = parseDecision(rawDecision)
                ?: return ScreenAgentResult(
                    completed = false,
                    summary = "❌ Agen layar tidak dapat membaca keputusan JSON pada langkah $step:\n${rawDecision.take(200)}",
                    stepsTaken = history
                )

            val reasonNote = decision.reason?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
            when (decision.action.lowercase()) {
                "done" -> {
                    val doneMsg = decision.text?.ifBlank { "Tujuan '$goal' selesai dijalankan." }
                        ?: "Tujuan '$goal' selesai dijalankan."
                    history.add("[$step] Selesai: $doneMsg")
                    return ScreenAgentResult(
                        completed = true,
                        summary = buildResultSummary("✅ Smart Agent Selesai", doneMsg, history),
                        stepsTaken = history
                    )
                }

                "fail" -> {
                    val failMsg = decision.text?.ifBlank { "Berhenti karena membutuhkan bantuan pengguna." }
                        ?: "Berhenti karena membutuhkan bantuan pengguna."
                    history.add("[$step] Berhenti: $failMsg")
                    return ScreenAgentResult(
                        completed = false,
                        summary = buildResultSummary("⏸️ Smart Agent Membutuhkan Bantuan", failMsg, history),
                        stepsTaken = history
                    )
                }

                "open_app" -> {
                    val res = appLauncher.openAppByName(decision.app_name.orEmpty())
                    history.add("[$step] open_app(${decision.app_name})$reasonNote -> $res")
                    delay(1200L)
                }

                "click_screen", "tap_screen" -> {
                    val res = svc.clickNodeByText(decision.text.orEmpty())
                    history.add("[$step] click(${decision.text})$reasonNote -> $res")
                    delay(900L)
                }

                "input_screen_text", "type_text" -> {
                    val res = svc.inputText(decision.text.orEmpty(), decision.field_hint)
                    history.add("[$step] input(${decision.text?.take(30)})$reasonNote -> $res")
                    delay(700L)
                }

                "scroll_screen" -> {
                    val res = svc.scrollScreen(decision.direction ?: "down")
                    history.add("[$step] scroll(${decision.direction ?: "down"})$reasonNote -> $res")
                    delay(800L)
                }

                "global_action" -> {
                    val res = svc.performSystemAction(decision.global_action ?: decision.text.orEmpty())
                    history.add("[$step] global(${decision.global_action})$reasonNote -> $res")
                    delay(800L)
                }

                "wait" -> {
                    history.add("[$step] wait$reasonNote")
                    delay(1200L)
                }

                else -> {
                    history.add("[$step] Aksi tidak dikenal: ${decision.action}")
                    return ScreenAgentResult(
                        completed = false,
                        summary = buildResultSummary("⚠️ Smart Agent Berhenti", "Aksi '${decision.action}' tidak dikenali.", history),
                        stepsTaken = history
                    )
                }
            }
        }

        return ScreenAgentResult(
            completed = false,
            summary = buildResultSummary(
                "⏸️ Batas Langkah Tercapai",
                "Agen telah menjalankan $stepsLimit langkah untuk tujuan '$goal'. Periksa layar aktif dan lanjutkan bila perlu.",
                history
            ),
            stepsTaken = history
        )
    }

    private fun parseDecision(raw: String): ScreenAgentDecision? {
        val cleaned = raw
            .replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start == -1 || end <= start) return null
        val candidate = cleaned.substring(start, end + 1)
        return try {
            jsonParser.decodeFromString<ScreenAgentDecision>(candidate)
        } catch (_: Exception) {
            null
        }
    }

    private fun buildResultSummary(
        header: String,
        message: String,
        steps: List<String>
    ): String {
        return buildString {
            append("$header\n$message")
            if (steps.isNotEmpty()) {
                append("\n\nJejak Langkah:\n")
                steps.forEach { append("• $it\n") }
            }
        }.trim()
    }
}
