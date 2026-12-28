package com.offline.aiassistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object GeminiCloudEngine {

    const val DEFAULT_MODEL = "gemini-3.8-flash"

    private fun normalizeModelName(raw: String?): String {
        return raw?.trim()
            ?.removePrefix("models/")
            ?.ifBlank { DEFAULT_MODEL }
            ?: DEFAULT_MODEL
    }

    /**
     * Mengambil daftar model Gemini aktif dari akun Google AI Studio pengguna
     * yang mendukung metode generateContent.
     */
    suspend fun listAvailableModels(apiKey: String): Pair<Boolean, List<String>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Pair(false, listOf("API Key belum diisi."))
        }

        val urlStr = "https://generativelanguage.googleapis.com/v1beta/models?key=$cleanKey"
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = JSONObject(body)
                val modelsArray = root.optJSONArray("models") ?: JSONArray()
                val names = mutableListOf<String>()
                for (i in 0 until modelsArray.length()) {
                    val obj = modelsArray.optJSONObject(i) ?: continue
                    val rawName = obj.optString("name", "").removePrefix("models/")
                    val methods = obj.optJSONArray("supportedGenerationMethods")
                    var supportsGenerate = false
                    if (methods != null) {
                        for (j in 0 until methods.length()) {
                            if (methods.optString(j) == "generateContent") {
                                supportsGenerate = true
                                break
                            }
                        }
                    }
                    if (rawName.isNotBlank() && supportsGenerate && rawName.contains("gemini", ignoreCase = true)) {
                        names.add(rawName)
                    }
                }
                if (names.isEmpty()) {
                    Pair(false, listOf("Tidak ditemukan model Gemini aktif yang mendukung generateContent."))
                } else {
                    val prioritized = names.sortedWith(
                        compareByDescending<String> { it.contains("flash", ignoreCase = true) }
                            .thenBy { it.contains("preview", ignoreCase = true) || it.contains("exp", ignoreCase = true) }
                            .thenByDescending { it }
                    )
                    Pair(true, prioritized.take(12))
                }
            } else {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "HTTP $code"
                Pair(false, listOf("Gagal mengambil daftar model (HTTP $code): ${err.take(140)}"))
            }
        } catch (e: Exception) {
            Pair(false, listOf("Kendala jaringan: ${e.localizedMessage ?: "Tidak ada koneksi"}"))
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * PING DIAGNOSTIK REAL-TIME:
     * Menguji koneksi langsung ke Google AI Studio tanpa perlu mengirim obrolan manual.
     * Mengembalikan Pair(isSuccess, diagnosticMessage)
     */
    suspend fun testConnection(
        apiKey: String,
        modelName: String = DEFAULT_MODEL
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Pair(false, "API Key belum diisi di kolom Pengaturan.")
        }

        val cleanModel = normalizeModelName(modelName)
        val testUrl = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$cleanKey"
        val startTime = System.currentTimeMillis()
        var conn: HttpURLConnection? = null

        try {
            conn = (URL(testUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connectTimeout = 6000
                readTimeout = 8000
                doOutput = true
            }

            val testPayload = """{"contents":[{"role":"user","parts":[{"text":"ping"}]}]}"""
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(testPayload)
                writer.flush()
            }

            val code = conn.responseCode
            val latency = System.currentTimeMillis() - startTime

            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    Pair(true, "🟢 Terhubung Sukses! Gemini ($cleanModel) Siap • Latensi: ${latency}ms")
                }
                503 -> {
                    Pair(false, "🟡 Server Padat (HTTP 503): Antrean server Google sedang penuh sesaat. Coba beberapa saat lagi.")
                }
                429 -> {
                    Pair(false, "🟡 Limit Kecepatan (HTTP 429): Terlalu banyak permintaan dalam 1 menit.")
                }
                404 -> {
                    Pair(false, "🔴 Model Tidak Ditemukan (HTTP 404): Model '$cleanModel' tidak tersedia di akun Anda. Ketuk 'Ambil Daftar Model'.")
                }
                else -> {
                    val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    Pair(false, "🔴 Gagal (HTTP $code): ${err.take(120)}")
                }
            }
        } catch (e: Exception) {
            Pair(false, "🔴 Kendala Koneksi: ${e.localizedMessage ?: "Tidak ada jaringan"}")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun askGeminiFlash(
        apiKey: String,
        systemPrompt: String,
        conversationHistory: String,
        userPrompt: String,
        customModelName: String? = null,
        temperature: Float = 0.8f
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext "ERROR: API Key Gemini belum diatur di menu Pengaturan [⚙️]."
        }

        val modelTarget = normalizeModelName(customModelName)

        val userContentText = buildString {
            if (conversationHistory.isNotBlank()) {
                append("[RIWAYAT OBROLAN]:\n")
                append(conversationHistory.trim())
                append("\n\n")
            }
            append("[PESAN PENGGUNA]:\n")
            append(userPrompt)
        }

        val rootJson = JSONObject().apply {
            if (systemPrompt.isNotBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemPrompt))
                    )
                )
            }
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", userContentText)))
                )
            )
            put(
                "generationConfig",
                JSONObject().put("temperature", temperature.coerceIn(0.1f, 1.0f).toDouble())
            )
        }

        val jsonPayloadString = rootJson.toString()

        var lastError = ""
        val maxRetries = 2

        for (attempt in 0..maxRetries) {
            if (attempt > 0) {
                delay(1200L * attempt)
            }

            var conn: HttpURLConnection? = null
            try {
                val generateUrl = "https://generativelanguage.googleapis.com/v1beta/models/$modelTarget:generateContent?key=$cleanKey"
                conn = (URL(generateUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    connectTimeout = 8000
                    readTimeout = 15000
                    doOutput = true
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(jsonPayloadString)
                    writer.flush()
                }

                val responseCode = conn.responseCode
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    val responseStr = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                        it.readText()
                    }
                    val responseJson = JSONObject(responseStr)
                    val candidates = responseJson.optJSONArray("candidates")
                    if (candidates != null && candidates.length() > 0) {
                        val candidate = candidates.getJSONObject(0)
                        val content = candidate.optJSONObject("content")
                        val parts = content?.optJSONArray("parts")
                        if (parts != null && parts.length() > 0) {
                            val combined = buildString {
                                for (idx in 0 until parts.length()) {
                                    val p = parts.optJSONObject(idx) ?: continue
                                    val t = p.optString("text", "")
                                    if (t.isNotBlank()) {
                                        if (isNotEmpty()) append("\n")
                                        append(t)
                                    }
                                }
                            }.trim()
                            if (combined.isNotBlank()) {
                                return@withContext combined
                            }
                        }
                    }
                    return@withContext "Jawaban kosong dari server Gemini ($modelTarget)."
                } else {
                    val errorMsg = conn.errorStream?.let {
                        BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
                    } ?: "HTTP $responseCode"

                    lastError = "Google AI Studio ($responseCode): ${errorMsg.take(220)}"

                    if (responseCode == 503 || responseCode == 429) {
                        continue
                    }

                    return@withContext "ERROR: $lastError"
                }
            } catch (e: Exception) {
                lastError = e.localizedMessage ?: "Jaringan terputus"
            } finally {
                conn?.disconnect()
            }
        }

        "ERROR: Server Gemini Cloud ($modelTarget) sedang padat atau tidak dapat dijangkau: $lastError"
    }
}
