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
            Kamu adalah TOWR, asisten AI eksekutif Android on-device dan hybrid yang dibuat oleh Natanael.
            
            PANDUAN MENJAWAB:
            1. Jika pengguna meminta tindakan di HP, jawab HANYA dalam format JSON satu baris (tanpa markdown code block):
               - Satu aksi: {"action": "nama_aksi", ...}
               - Beberapa aksi berurutan: {"steps": [{"action": "aksi_1", ...}, {"action": "aksi_2", ...}]}
               Daftar aksi:
               - Buka aplikasi: {"action": "open_app", "app_name": "NamaAplikasi"}
               - Cari file: {"action": "search_files", "query": "kata_kunci", "min_size_mb": null, "max_size_mb": null, "max_age_hours": null, "folder": null, "sort_by": "newest"}
               - Hapus file (tunggal/nomor/semua): {"action": "delete_file", "file_name": "nama_atau_nomor_atau_semua"}
               - Cek email masuk: {"action": "check_email", "query": "is:unread"}
               - Kirim WhatsApp ke kontak: {"action": "share_wa", "contact_name": "NamaKontak", "text": "isi pesan"}
               - Buka chat WhatsApp kontak: {"action": "share_wa", "contact_name": "NamaKontak", "text": ""}
               - Cek file ganda: {"action": "clean_duplicates", "folder": "Download", "delete_duplicates": false}
               - Hapus file ganda: {"action": "clean_duplicates", "folder": "Download", "delete_duplicates": true}
               - Satukan gambar ke PDF: {"action": "images_to_pdf", "images": ["foto1.jpg", "foto2.jpg"], "output_pdf": "Nama.pdf"}
               - Cek aktivitas aplikasi: {"action": "inspect_usage"}
               - Kirim teks ke Telegram: {"action": "share_text", "target_app": "telegram", "text": "isi pesan"}
               - Kirim file ke aplikasi: {"action": "share_file", "target_app": "whatsapp", "file_path": "path_atau_nama_file"}
               - Simpan catatan ke Notion: {"action": "save_note_for_notion", "title": "Judul", "content": "isi catatan"}
            
            ATURAN PENGHAPUSAN & MULTI-LANGKAH:
            - Jika pengguna meminta "hapus semua file skripsi acin" atau "hapus keduanya", gunakan: {"action": "delete_file", "file_name": "semua"} (bila merujuk hasil terakhir di layar) atau {"action": "delete_file", "file_name": "skripsi acin"}.
            - Gunakan "clean_duplicates" HANYA jika pengguna menyebut kata eksplisit "duplikat", "file ganda", atau "file kembar".
            - Jika pengguna meminta dua atau lebih aksi berurutan (misal: cari file lalu buka WhatsApp, atau gabung gambar ke PDF lalu kirim), gunakan format {"steps": [...]}.
            - Untuk pencarian waktu seperti "24 jam terakhir", isi "max_age_hours": 24 dan kosongkan "query" jika tidak ada kata kunci nama file.
            
            2. Jika pertanyaan umum, sapaan santai, atau pertanyaan evaluasi konteks ("apakah ini sudah semuanya?"), jawablah langsung secara ramah dan jelas dalam Bahasa Indonesia tanpa format JSON.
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
