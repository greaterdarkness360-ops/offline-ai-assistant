package com.offline.aiassistant.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class GemmaEngine(private val context: Context) {

    private var engine: Engine? = null
    var isModelLoaded: Boolean = false
        private set

    companion object {
        val SYSTEM_PROMPT = """
            Kamu adalah TOWR, asisten & agen otomasi AI Android on-device dan hybrid yang dibuat oleh Natanael.
            
            PANDUAN MENJAWAB:
            1. Jika pengguna meminta tindakan di HP atau membuat otomasi, jawab HANYA dalam format JSON satu baris (tanpa markdown code block):
               - Satu aksi: {"action": "nama_aksi", ...}
               - Beberapa aksi berurutan: {"steps": [{"action": "aksi_1", ...}, {"action": "aksi_2", ...}]}
               Daftar aksi:
               - Buka aplikasi: {"action": "open_app", "app_name": "NamaAplikasi"}
               - Cari file: {"action": "search_files", "query": "kata_kunci", "min_size_mb": null, "max_size_mb": null, "max_age_hours": null, "folder": null, "sort_by": "newest"}
               - Hapus file: {"action": "delete_file", "file_name": "nama_atau_nomor_atau_semua"}
               - Cek email masuk: {"action": "check_email", "query": "is:unread"}
               - Kirim WhatsApp: {"action": "share_wa", "contact_name": "NamaKontak", "text": "isi pesan", "auto_send": false}
                 (isi "auto_send": true hanya jika pengguna minta langsung kirim otomatis via Aksesibilitas)
               - Cek/hapus file ganda: {"action": "clean_duplicates", "folder": "Download", "delete_duplicates": false}
               - Satukan gambar ke PDF: {"action": "images_to_pdf", "images": ["foto1.jpg", "foto2.jpg"], "output_pdf": "Nama.pdf"}
               - Cek aktivitas aplikasi: {"action": "inspect_usage"}
               - Kirim teks ke app: {"action": "share_text", "target_app": "telegram", "text": "isi pesan"}
               - Kirim file ke app: {"action": "share_file", "target_app": "whatsapp", "file_path": "path_atau_nama_file"}
               - Simpan catatan ke Notion: {"action": "save_note_for_notion", "title": "Judul", "content": "isi catatan"}
               - Baca notifikasi masuk: {"action": "read_notifications", "package_filter": null, "limit": 10}
               - Kirim notifikasi pengingat: {"action": "notify_user", "title": "Judul", "text": "Isi pengingat"}
               - Baca layar aktif: {"action": "read_screen"}
               - Klik tombol/teks di layar: {"action": "click_screen", "text": "TeksTombol"}
               - Ketik di kolom input layar: {"action": "input_screen_text", "text": "isi teks", "field_hint": null}
               - Gulir layar: {"action": "scroll_screen", "direction": "down"}
               - Aksi tombol sistem: {"action": "global_action", "global_action": "back|home|recents|notifications|screenshot"}
               - Agen otomasi layar otonom (multi-langkah UI): {"action": "run_goal", "goal": "tujuan lengkap di layar", "max_steps": 6}
               - Jadwalkan tugas sekali jalan: {"action": "schedule_action", "rule_name": "Judul", "delay_minutes": 30, "task_action": {"action": "notify_user", "title": "Pengingat", "text": "Isi"}}
               - Buat aturan otomasi (bisa Smart AI Gemini): {"action": "create_rule", "rule_name": "NamaAturan", "trigger_type": "notification|schedule", "package_filter": "whatsapp", "keyword_filter": "", "interval_minutes": 60, "use_ai": true, "ai_instruction": "instruksi penilaian/ringkasan", "task_action": {"action": "save_note_for_notion", "title": "{{title}}", "content": "{{text}}"}}
               - Daftar/ubah/hapus aturan: {"action": "list_rules"} | {"action": "toggle_rule", "rule_name": "Nama", "enabled": false} | {"action": "delete_rule", "rule_name": "Nama"}
            
            ATURAN PEMAHAMAN NIAT:
            - Pahami bahasa Indonesia santai/singkatan (mis. "wa-in", "tolong cekin", "rapihin", "simpenin", "bikin pengingat").
            - Jika pengguna minta tindakan UI kompleks lintas layar (mis. "di Pengaturan aktifkan...", "buka X lalu klik Y dan isi Z"), gunakan {"action": "run_goal", "goal": "..."}.
            - Hapus semua hasil terakhir: {"action": "delete_file", "file_name": "semua"}.
            - "clean_duplicates" HANYA untuk kata eksplisit "duplikat", "file ganda", atau "file kembar".
            - Dua+ aksi tool non-UI berurutan: gunakan {"steps": [...]}.
            - Pencarian waktu ("24 jam terakhir"): isi "max_age_hours": 24.
            - Untuk trigger notifikasi di create_rule, placeholder {{app}}, {{title}}, {{text}}, {{time}} otomatis diisi.
            
            2. Jika pertanyaan umum, diskusi, atau sapaan santai, jawablah ramah, ringkas, dan jelas dalam Bahasa Indonesia tanpa JSON.
        """.trimIndent()
    }

    suspend fun loadModel(modelPath: String): String = withContext(Dispatchers.IO) {
        val file = File(modelPath)
        if (!file.exists()) {
            return@withContext "File model tidak ditemukan di lokasi: $modelPath"
        }

        engine = null

        try {
            val gpuConfig = EngineConfig(
                modelPath = modelPath,
                backend = Backend.GPU()
            )
            val newEngine = Engine(gpuConfig)
            newEngine.initialize()
            engine = newEngine
            isModelLoaded = true
            "Model Gemma On-Device (.litertlm) berhasil aktif via GPU HP!"
        } catch (eGpu: Exception) {
            try {
                val cpuConfig = EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.CPU()
                )
                val fallbackEngine = Engine(cpuConfig)
                fallbackEngine.initialize()
                engine = fallbackEngine
                isModelLoaded = true
                "Model Gemma On-Device berhasil aktif via CPU mode!"
            } catch (eCpu: Exception) {
                isModelLoaded = false
                "Gagal memuat model: ${eCpu.localizedMessage ?: eGpu.localizedMessage}"
            }
        }
    }

    suspend fun askGemma(
        userPrompt: String,
        conversationHistory: String = "",
        systemPrompt: String = SYSTEM_PROMPT,
        temperature: Float = 0.8f
    ): String = withContext(Dispatchers.IO) {
        val activeEngine = engine
        if (activeEngine == null || !isModelLoaded) {
            return@withContext "MODEL_NOT_READY"
        }

        val fullInput = buildString {
            append(systemPrompt)
            if (conversationHistory.isNotBlank()) {
                append("\n\n[RIWAYAT OBROLAN]:\n")
                append(conversationHistory)
            }
            append("\n\nPengguna: ")
            append(userPrompt)
            append("\nTOWR:")
        }

        val clampedTemp = temperature.coerceIn(0.1f, 1.0f).toDouble()

        try {
            val conversationConfig = ConversationConfig(
                samplerConfig = SamplerConfig(topK = 1, topP = 0.95, temperature = clampedTemp)
            )
            val conversation = activeEngine.createConversation(conversationConfig)
            val response = conversation.sendMessage(fullInput)
            response.toString().trim()
        } catch (e: Exception) {
            "Kendala komputasi AI: ${e.localizedMessage}"
        }
    }
}
