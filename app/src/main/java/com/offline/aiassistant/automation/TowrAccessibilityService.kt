package com.offline.aiassistant.automation

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class TowrAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: TowrAccessibilityService? = null
            private set

        @Volatile
        private var pendingWhatsAppSendUntilMs: Long = 0L

        private val mainHandler = Handler(Looper.getMainLooper())
        private val waPackages = setOf("com.whatsapp", "com.whatsapp.w4b")

        fun scheduleWhatsAppAutoSend(timeoutMs: Long = 8000L): Boolean {
            val svc = instance ?: return false
            pendingWhatsAppSendUntilMs = System.currentTimeMillis() + timeoutMs
            svc.pollForWhatsAppSendButton(attemptsLeft = 10)
            return true
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pendingWhatsAppSendUntilMs > System.currentTimeMillis() && pkg in waPackages) {
            tryClickWhatsAppSendNow()
        }
    }

    override fun onInterrupt() {
        // Tidak ada state blocking yang perlu dibersihkan
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    private fun pollForWhatsAppSendButton(attemptsLeft: Int) {
        if (attemptsLeft <= 0 || System.currentTimeMillis() > pendingWhatsAppSendUntilMs) {
            pendingWhatsAppSendUntilMs = 0L
            return
        }
        mainHandler.postDelayed({
            if (pendingWhatsAppSendUntilMs <= System.currentTimeMillis()) return@postDelayed
            if (!tryClickWhatsAppSendNow()) {
                pollForWhatsAppSendButton(attemptsLeft - 1)
            }
        }, 700L)
    }

    private fun tryClickWhatsAppSendNow(): Boolean {
        val root = rootInActiveWindow ?: return false
        val rootPkg = root.packageName?.toString().orEmpty()
        if (rootPkg !in waPackages) return false

        val sendIds = listOf(
            "com.whatsapp:id/send",
            "com.whatsapp.w4b:id/send"
        )
        for (viewId in sendIds) {
            val matches = root.findAccessibilityNodeInfosByViewId(viewId)
            val button = matches?.firstOrNull { it.isVisibleToUser && it.isEnabled }
            if (button != null && performClickOnSelfOrParent(button)) {
                pendingWhatsAppSendUntilMs = 0L
                return true
            }
        }

        val sendNode = findFirstNode(root) { node ->
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            node.isVisibleToUser &&
                node.isEnabled &&
                (desc.equals("Send", ignoreCase = true) || desc.equals("Kirim", ignoreCase = true))
        }
        if (sendNode != null && performClickOnSelfOrParent(sendNode)) {
            pendingWhatsAppSendUntilMs = 0L
            return true
        }
        return false
    }

    fun readScreenSummary(maxItems: Int = 35): String {
        val root = rootInActiveWindow
            ?: return "⚠️ Tidak ada jendela layar aktif yang bisa dibaca saat ini."
        val pkg = root.packageName?.toString() ?: "unknown"
        val items = mutableListOf<String>()
        collectScreenNodes(root, items, maxItems)
        if (items.isEmpty()) {
            return "Layar aktif ($pkg) terbaca, namun tidak ditemukan teks/elemen yang bisa diambil."
        }
        return buildString {
            append("📱 Layar Aktif ($pkg) — ${items.size} elemen:\n")
            items.forEachIndexed { idx, line ->
                append("${idx + 1}. $line\n")
            }
        }.trim()
    }

    fun clickNodeByText(targetText: String): String {
        val query = targetText.trim()
        if (query.isBlank()) return "Sebutkan teks tombol/elemen layar yang ingin diklik."
        val root = rootInActiveWindow
            ?: return "⚠️ Tidak ada jendela layar aktif untuk diklik."

        val exactMatch = findFirstNode(root) { node ->
            node.isVisibleToUser && matchesNodeText(node, query, exact = true)
        }
        val partialMatch = exactMatch ?: findFirstNode(root) { node ->
            node.isVisibleToUser && matchesNodeText(node, query, exact = false)
        }
        if (partialMatch == null) {
            return "Elemen layar dengan teks '$query' tidak ditemukan."
        }
        return if (performClickOnSelfOrParent(partialMatch)) {
            "✅ Berhasil menekan elemen '$query'."
        } else {
            "Elemen '$query' ditemukan, namun tidak dapat diklik."
        }
    }

    fun inputText(text: String, fieldHint: String? = null): String {
        val root = rootInActiveWindow
            ?: return "⚠️ Tidak ada jendela layar aktif untuk mengisi teks."
        val hint = fieldHint?.trim().orEmpty()

        val targetNode = when {
            hint.isNotBlank() -> findFirstNode(root) { node ->
                node.isEditable && node.isVisibleToUser && matchesNodeText(node, hint, exact = false)
            }
            else -> findFirstNode(root) { node ->
                node.isEditable && node.isVisibleToUser && node.isFocused
            }
        } ?: findFirstNode(root) { node ->
            node.isEditable && node.isVisibleToUser
        }

        if (targetNode == null) {
            return "Tidak ditemukan kolom input teks aktif di layar."
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            "✅ Teks berhasil dimasukkan ke kolom input."
        } else {
            "Gagal memasukkan teks ke kolom input."
        }
    }

    fun scrollScreen(direction: String): String {
        val root = rootInActiveWindow
            ?: return "⚠️ Tidak ada jendela layar aktif untuk digulir."
        val isBackward = direction.lowercase() in listOf("up", "atas", "backward", "mundur", "kiri", "left")
        val action = if (isBackward) {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }
        val scrollable = findFirstNode(root) { node ->
            node.isVisibleToUser && node.isScrollable
        } ?: root

        return if (scrollable.performAction(action)) {
            "✅ Berhasil menggulir layar ke arah ${if (isBackward) "atas/sebelumnya" else "bawah/berikutnya"}."
        } else {
            "Tidak dapat menggulir layar saat ini."
        }
    }

    fun performSystemAction(actionName: String): String {
        val actionId = when (actionName.lowercase().trim()) {
            "back", "kembali" -> GLOBAL_ACTION_BACK
            "home", "beranda" -> GLOBAL_ACTION_HOME
            "recents", "recent", "terakhir" -> GLOBAL_ACTION_RECENTS
            "notifications", "notifikasi" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings", "pengaturan_cepat" -> GLOBAL_ACTION_QUICK_SETTINGS
            "screenshot", "tangkapan_layar" -> GLOBAL_ACTION_TAKE_SCREENSHOT
            else -> return "Aksi sistem '$actionName' tidak dikenali. Gunakan: back, home, recents, notifications, quick_settings, atau screenshot."
        }
        return if (performGlobalAction(actionId)) {
            "✅ Aksi sistem '$actionName' berhasil dijalankan."
        } else {
            "Gagal menjalankan aksi sistem '$actionName'."
        }
    }

    private fun collectScreenNodes(
        node: AccessibilityNodeInfo?,
        output: MutableList<String>,
        maxItems: Int
    ) {
        if (node == null || output.size >= maxItems) return
        if (node.isVisibleToUser) {
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val label = when {
                txt.isNotBlank() -> txt
                desc.isNotBlank() -> desc
                else -> ""
            }
            if (label.isNotBlank()) {
                val tag = when {
                    node.isEditable -> "[input]"
                    node.isClickable -> "[klik]"
                    else -> ""
                }
                val entry = if (tag.isNotBlank()) "$label $tag" else label
                if (output.lastOrNull() != entry) {
                    output.add(entry.take(100))
                }
            }
        }
        for (i in 0 until node.childCount) {
            if (output.size >= maxItems) break
            collectScreenNodes(node.getChild(i), output, maxItems)
        }
    }

    private fun findFirstNode(
        root: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (root == null) return null
        if (predicate(root)) return root
        for (i in 0 until root.childCount) {
            val found = findFirstNode(root.getChild(i), predicate)
            if (found != null) return found
        }
        return null
    }

    private fun matchesNodeText(node: AccessibilityNodeInfo, query: String, exact: Boolean): Boolean {
        val candidates = listOfNotNull(
            node.text?.toString()?.trim(),
            node.contentDescription?.toString()?.trim(),
            node.hintText?.toString()?.trim()
        )
        return candidates.any {
            if (exact) it.equals(query, ignoreCase = true)
            else it.contains(query, ignoreCase = true)
        }
    }

    private fun performClickOnSelfOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
            depth++
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }
}
