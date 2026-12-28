package com.offline.aiassistant.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.offline.aiassistant.TowrBgDark
import com.offline.aiassistant.TowrBorderDim
import com.offline.aiassistant.TowrElectricCyan
import com.offline.aiassistant.TowrEmeraldGreen
import com.offline.aiassistant.TowrGreenBg
import com.offline.aiassistant.TowrRedBg
import com.offline.aiassistant.TowrRedDanger
import com.offline.aiassistant.TowrSkyBlue
import com.offline.aiassistant.TowrSurfaceDark
import com.offline.aiassistant.TowrSurfaceElevated
import com.offline.aiassistant.TowrTextPrimary
import com.offline.aiassistant.TowrTextSecondary
import com.offline.aiassistant.automation.AutomationEngine
import com.offline.aiassistant.automation.AutomationLogEntry
import com.offline.aiassistant.automation.AutomationRule
import com.offline.aiassistant.automation.AutomationScheduler
import com.offline.aiassistant.automation.AutomationStore
import com.offline.aiassistant.automation.CapturedNotification
import com.offline.aiassistant.automation.TowrPermissionHelper
import com.offline.aiassistant.automation.TriggerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AutomationDashboardDialog(
    onDismiss: () -> Unit,
    onRulesChanged: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val store = remember { AutomationStore(context) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var permissionStatus by remember { mutableStateOf(TowrPermissionHelper.checkAllPermissions(context)) }
    var rules by remember { mutableStateOf(store.getRules()) }
    var notifications by remember { mutableStateOf(store.getCapturedNotifications()) }
    var logs by remember { mutableStateOf(store.getLogs()) }
    var showCreateRuleDialog by remember { mutableStateOf(false) }

    fun refreshAll() {
        permissionStatus = TowrPermissionHelper.checkAllPermissions(context)
        rules = store.getRules()
        notifications = store.getCapturedNotifications()
        logs = store.getLogs()
        onRulesChanged()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TowrSurfaceDark,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Build, contentDescription = null, tint = TowrElectricCyan, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text("Panel Otomasi TOWR", color = TowrTextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            "${permissionStatus.activeCount}/5 izin aktif • ${rules.count { it.enabled }} aturan berjalan",
                            color = TowrSkyBlue,
                            fontSize = 11.sp
                        )
                    }
                }
                IconButton(onClick = { refreshAll() }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = "Segarkan", tint = TowrTextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
            ) {
                // Navigasi Tab
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(TowrBgDark)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("Izin", "Aturan", "Riwayat").forEachIndexed { idx, label ->
                        val active = selectedTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) TowrSurfaceElevated else Color.Transparent)
                                .border(
                                    width = if (active) 1.dp else 0.dp,
                                    color = if (active) TowrElectricCyan else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { selectedTab = idx }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) TowrElectricCyan else TowrTextSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (selectedTab) {
                        0 -> {
                            PermissionStatusCard(
                                title = "Akses Notifikasi",
                                description = "Menangkap notifikasi masuk untuk trigger aturan real-time.",
                                enabled = permissionStatus.notificationListenerEnabled,
                                onActionClick = { TowrPermissionHelper.openNotificationListenerSettings(context) }
                            )
                            PermissionStatusCard(
                                title = "Aksesibilitas Layar",
                                description = "Membaca layar, klik tombol, scroll, dan auto-kirim WhatsApp.",
                                enabled = permissionStatus.accessibilityEnabled,
                                onActionClick = { TowrPermissionHelper.openAccessibilitySettings(context) }
                            )
                            PermissionStatusCard(
                                title = "Akses Penggunaan",
                                description = "Memantau durasi pemakaian aplikasi 24 jam terakhir.",
                                enabled = permissionStatus.usageStatsEnabled,
                                onActionClick = { TowrPermissionHelper.openUsageAccessSettings(context) }
                            )
                            PermissionStatusCard(
                                title = "Akses Semua Berkas",
                                description = "Mencari, menggabungkan PDF, dan merapikan file lokal.",
                                enabled = permissionStatus.allFilesAccessEnabled,
                                onActionClick = { TowrPermissionHelper.openAllFilesAccessSettings(context) }
                            )
                            PermissionStatusCard(
                                title = "Izin Notifikasi TOWR",
                                description = "Menampilkan pengingat & hasil eksekusi otomasi background.",
                                enabled = permissionStatus.postNotificationsEnabled,
                                onActionClick = {
                                    onRequestPostNotificationPermission()
                                    TowrPermissionHelper.openAppNotificationSettings(context)
                                }
                            )
                        }

                        1 -> {
                            // Tombol tambah + template cepat
                            Button(
                                onClick = { showCreateRuleDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = TowrElectricCyan),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = TowrBgDark, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Buat Aturan Otomasi", color = TowrBgDark, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }

                            Text("Template Cepat (1-ketuk):", color = TowrTextSecondary, fontSize = 11.sp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                QuickPresetChip("AI Filter WA Penting") {
                                    val rule = AutomationRule(
                                        name = "AI Filter WA Penting",
                                        triggerType = TriggerType.NOTIFICATION,
                                        packageFilter = "whatsapp",
                                        keywordFilter = "",
                                        useAi = true,
                                        aiInstruction = "Jika pesan ini bersifat penting, mendesak, terkait kerja/kampus/keluarga/keuangan, atau meminta tindakan, buat ringkasan 1-2 kalimat dalam Bahasa Indonesia untuk notifikasi. Jika hanya sapaan/promo/grup santai, balas SKIP.",
                                        actionJson = """{"action":"notify_user","title":"WA Penting: {{title}}","text":"{{text}}"}"""
                                    )
                                    store.upsertRule(rule)
                                    refreshAll()
                                    Toast.makeText(context, "Template '${rule.name}' ditambahkan!", Toast.LENGTH_SHORT).show()
                                }
                                QuickPresetChip("Catat WA Penting") {
                                    val rule = AutomationRule(
                                        name = "Catat Pesan WA Penting",
                                        triggerType = TriggerType.NOTIFICATION,
                                        packageFilter = "whatsapp",
                                        keywordFilter = "penting,urgent,deadline,tugas",
                                        actionJson = """{"action":"save_note_for_notion","title":"WA_{{title}}","content":"Dari {{sender}} ({{time}}): {{text}}"}"""
                                    )
                                    store.upsertRule(rule)
                                    refreshAll()
                                    Toast.makeText(context, "Template '${rule.name}' ditambahkan!", Toast.LENGTH_SHORT).show()
                                }
                                QuickPresetChip("Cek Email / Jam") {
                                    val rule = AutomationRule(
                                        name = "Cek Email Setiap Jam",
                                        triggerType = TriggerType.SCHEDULE,
                                        intervalMinutes = 60L,
                                        actionJson = """{"action":"check_email","query":"is:unread"}"""
                                    )
                                    store.upsertRule(rule)
                                    AutomationScheduler.scheduleRule(context, rule)
                                    refreshAll()
                                    Toast.makeText(context, "Template '${rule.name}' dijadwalkan!", Toast.LENGTH_SHORT).show()
                                }
                                QuickPresetChip("Audit Duplikat Harian") {
                                    val rule = AutomationRule(
                                        name = "Audit File Duplikat",
                                        triggerType = TriggerType.SCHEDULE,
                                        intervalMinutes = 720L,
                                        actionJson = """{"action":"clean_duplicates","folder":"Download","delete_duplicates":false}"""
                                    )
                                    store.upsertRule(rule)
                                    AutomationScheduler.scheduleRule(context, rule)
                                    refreshAll()
                                    Toast.makeText(context, "Template '${rule.name}' dijadwalkan!", Toast.LENGTH_SHORT).show()
                                }
                            }

                            if (rules.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(TowrSurfaceElevated)
                                        .padding(14.dp)
                                ) {
                                    Text(
                                        "Belum ada aturan. Pilih template cepat di atas atau ketuk 'Buat Aturan Otomasi'.",
                                        color = TowrTextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            } else {
                                rules.forEach { rule ->
                                    AutomationRuleCard(
                                        rule = rule,
                                        onToggle = { enabled ->
                                            val updated = rule.copy(enabled = enabled)
                                            store.upsertRule(updated)
                                            AutomationScheduler.scheduleRule(context, updated)
                                            refreshAll()
                                        },
                                        onRunNow = {
                                            scope.launch {
                                                Toast.makeText(context, "Menjalankan '${rule.name}'...", Toast.LENGTH_SHORT).show()
                                                val entry = withContext(Dispatchers.IO) {
                                                    AutomationEngine(context).runRuleNow(rule)
                                                }
                                                refreshAll()
                                                Toast.makeText(
                                                    context,
                                                    if (entry.isSuccess) "Sukses: ${entry.resultSummary.take(60)}" else "Kendala: ${entry.resultSummary.take(60)}",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        },
                                        onDelete = {
                                            store.deleteRule(rule.id)
                                            AutomationScheduler.cancelRule(context, rule.id)
                                            refreshAll()
                                            Toast.makeText(context, "Aturan '${rule.name}' dihapus.", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        }

                        2 -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Log Eksekusi (${logs.size})", color = TowrElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                if (logs.isNotEmpty()) {
                                    Text(
                                        "Bersihkan",
                                        color = TowrRedDanger,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable {
                                            store.clearLogs()
                                            refreshAll()
                                        }
                                    )
                                }
                            }

                            if (logs.isEmpty()) {
                                Text("Belum ada eksekusi otomasi yang tercatat.", color = TowrTextSecondary, fontSize = 12.sp)
                            } else {
                                logs.take(15).forEach { log ->
                                    AutomationLogCard(log)
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Notifikasi Tertangkap (${notifications.size})", color = TowrSkyBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                if (notifications.isNotEmpty()) {
                                    Text(
                                        "Bersihkan",
                                        color = TowrRedDanger,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable {
                                            store.clearCapturedNotifications()
                                            refreshAll()
                                        }
                                    )
                                }
                            }

                            if (notifications.isEmpty()) {
                                Text("Belum ada notifikasi masuk yang tertangkap.", color = TowrTextSecondary, fontSize = 12.sp)
                            } else {
                                notifications.take(15).forEach { n ->
                                    CapturedNotificationCard(n)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = TowrElectricCyan)
            ) {
                Text("Tutup", color = TowrBgDark, fontWeight = FontWeight.Bold)
            }
        }
    )

    if (showCreateRuleDialog) {
        CreateRuleDialog(
            onDismiss = { showCreateRuleDialog = false },
            onSave = { newRule ->
                store.upsertRule(newRule)
                if (newRule.triggerType == TriggerType.SCHEDULE) {
                    AutomationScheduler.scheduleRule(context, newRule)
                }
                showCreateRuleDialog = false
                refreshAll()
                Toast.makeText(context, "Aturan '${newRule.name}' disimpan!", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun PermissionStatusCard(
    title: String,
    description: String,
    enabled: Boolean,
    onActionClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(TowrSurfaceElevated)
            .border(1.dp, if (enabled) TowrEmeraldGreen.copy(alpha = 0.6f) else TowrBorderDim, RoundedCornerShape(10.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (enabled) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null,
                tint = if (enabled) TowrEmeraldGreen else Color(0xFFFFB74D),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(title, color = TowrTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(description, color = TowrTextSecondary, fontSize = 10.sp, lineHeight = 13.sp)
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        if (enabled) {
            Text(
                "Aktif",
                color = TowrEmeraldGreen,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(TowrGreenBg)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        } else {
            OutlinedButton(
                onClick = onActionClick,
                border = BorderStroke(1.dp, TowrElectricCyan),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("Aktifkan", color = TowrElectricCyan, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun QuickPresetChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(TowrBgDark)
            .border(1.dp, TowrSkyBlue.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text("+ $label", color = TowrSkyBlue, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun AutomationRuleCard(
    rule: AutomationRule,
    onToggle: (Boolean) -> Unit,
    onRunNow: () -> Unit,
    onDelete: () -> Unit
) {
    val sdf = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(TowrSurfaceElevated)
            .border(1.dp, if (rule.enabled) TowrElectricCyan.copy(alpha = 0.5f) else TowrBorderDim, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (rule.useAi) "${rule.name}  [Smart AI]" else rule.name,
                    color = TowrTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val triggerText = when (rule.triggerType) {
                    TriggerType.NOTIFICATION -> "Trigger: Notifikasi (${rule.packageFilter.ifBlank { "semua app" }})"
                    TriggerType.SCHEDULE -> "Trigger: Tiap ${rule.intervalMinutes} menit"
                }
                Text(triggerText, color = TowrSkyBlue, fontSize = 10.sp)
                if (rule.keywordFilter.isNotBlank()) {
                    Text("Kata kunci: ${rule.keywordFilter}", color = TowrTextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Switch(
                checked = rule.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedThumbColor = TowrElectricCyan, checkedTrackColor = TowrGreenBg)
            )
        }
        Text(
            text = if (rule.useAi && rule.aiInstruction.isNotBlank()) "AI: ${rule.aiInstruction}" else rule.actionJson,
            color = if (rule.useAi && rule.aiInstruction.isNotBlank()) TowrElectricCyan else TowrTextSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (rule.lastRunAt > 0L) "Terakhir: ${sdf.format(Date(rule.lastRunAt))}" else "Belum pernah jalan",
                color = TowrTextSecondary,
                fontSize = 10.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onRunNow, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Jalankan sekarang", tint = TowrEmeraldGreen, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Hapus aturan", tint = TowrRedDanger, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun AutomationLogCard(log: AutomationLogEntry) {
    val sdf = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (log.isSuccess) TowrSurfaceElevated else TowrRedBg)
            .border(1.dp, if (log.isSuccess) TowrBorderDim else TowrRedDanger.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "${if (log.isSuccess) "✓" else "⚠"} ${log.ruleName}",
                color = if (log.isSuccess) TowrEmeraldGreen else TowrRedDanger,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Text("${sdf.format(Date(log.timestamp))} • ${log.latencyMs}ms", color = TowrTextSecondary, fontSize = 9.sp)
        }
        Text(log.triggerSummary, color = TowrSkyBlue, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(log.resultSummary, color = TowrTextPrimary, fontSize = 10.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CapturedNotificationCard(n: CapturedNotification) {
    val sdf = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(TowrSurfaceElevated)
            .border(1.dp, TowrBorderDim, RoundedCornerShape(8.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(TowrElectricCyan)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(n.appName, color = TowrElectricCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(sdf.format(Date(n.timestamp)), color = TowrTextSecondary, fontSize = 9.sp)
            }
            if (n.title.isNotBlank()) {
                Text(n.title, color = TowrTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (n.text.isNotBlank()) {
                Text(n.text, color = TowrTextSecondary, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CreateRuleDialog(
    onDismiss: () -> Unit,
    onSave: (AutomationRule) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var triggerType by remember { mutableStateOf(TriggerType.NOTIFICATION) }
    var packageFilter by remember { mutableStateOf("whatsapp") }
    var keywordFilter by remember { mutableStateOf("") }
    var intervalText by remember { mutableStateOf("60") }
    var useAi by remember { mutableStateOf(false) }
    var aiInstruction by remember { mutableStateOf("") }
    var actionJson by remember {
        mutableStateOf("""{"action":"notify_user","title":"Pesan {{app}}","text":"{{title}}: {{text}}"}""")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TowrSurfaceDark,
        title = { Text("Buat Aturan Baru", color = TowrTextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama Aturan", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TowrTextPrimary,
                        unfocusedTextColor = TowrTextPrimary,
                        focusedBorderColor = TowrElectricCyan,
                        unfocusedBorderColor = TowrBorderDim
                    )
                )

                Text("Jenis Trigger:", color = TowrTextSecondary, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TriggerType.entries.forEach { t ->
                        val active = triggerType == t
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) TowrGreenBg else TowrSurfaceElevated)
                                .border(1.dp, if (active) TowrElectricCyan else TowrBorderDim, RoundedCornerShape(8.dp))
                                .clickable { triggerType = t }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (t == TriggerType.NOTIFICATION) "Notifikasi" else "Jadwal",
                                color = if (active) TowrElectricCyan else TowrTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (triggerType == TriggerType.NOTIFICATION) {
                    OutlinedTextField(
                        value = packageFilter,
                        onValueChange = { packageFilter = it },
                        label = { Text("Filter Aplikasi (kosong = semua)", fontSize = 11.sp) },
                        placeholder = { Text("whatsapp / gmail / telegram", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TowrTextPrimary,
                            unfocusedTextColor = TowrTextPrimary,
                            focusedBorderColor = TowrElectricCyan,
                            unfocusedBorderColor = TowrBorderDim
                        )
                    )
                    OutlinedTextField(
                        value = keywordFilter,
                        onValueChange = { keywordFilter = it },
                        label = { Text("Kata Kunci (pisahkan koma)", fontSize = 11.sp) },
                        placeholder = { Text("penting, urgent, invoice", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TowrTextPrimary,
                            unfocusedTextColor = TowrTextPrimary,
                            focusedBorderColor = TowrElectricCyan,
                            unfocusedBorderColor = TowrBorderDim
                        )
                    )
                } else {
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = { intervalText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Interval (menit, min 15)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TowrTextPrimary,
                            unfocusedTextColor = TowrTextPrimary,
                            focusedBorderColor = TowrElectricCyan,
                            unfocusedBorderColor = TowrBorderDim
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Smart AI (Gemini)", color = TowrElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("Evaluasi & ringkas otomatis memakai Gemini", color = TowrTextSecondary, fontSize = 10.sp)
                    }
                    Switch(
                        checked = useAi,
                        onCheckedChange = { useAi = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = TowrElectricCyan, checkedTrackColor = TowrGreenBg)
                    )
                }

                if (useAi) {
                    OutlinedTextField(
                        value = aiInstruction,
                        onValueChange = { aiInstruction = it },
                        label = { Text("Instruksi AI (kapan bertindak / SKIP)", fontSize = 11.sp) },
                        placeholder = { Text("Ringkas jika penting, selain itu balas SKIP", fontSize = 10.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TowrTextPrimary,
                            unfocusedTextColor = TowrTextPrimary,
                            focusedBorderColor = TowrElectricCyan,
                            unfocusedBorderColor = TowrBorderDim
                        )
                    )
                }

                OutlinedTextField(
                    value = actionJson,
                    onValueChange = { actionJson = it },
                    label = { Text(if (useAi) "Aksi Fallback JSON" else "Aksi JSON (bisa multi-langkah)", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TowrTextPrimary,
                        unfocusedTextColor = TowrTextPrimary,
                        focusedBorderColor = TowrElectricCyan,
                        unfocusedBorderColor = TowrBorderDim
                    )
                )
                Text(
                    "Placeholder notifikasi: {{app}}, {{title}}, {{text}}, {{time}}",
                    color = TowrTextSecondary,
                    fontSize = 10.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val rule = AutomationRule(
                        name = name.trim().ifBlank { "Aturan TOWR Baru" },
                        triggerType = triggerType,
                        packageFilter = if (triggerType == TriggerType.NOTIFICATION) packageFilter.trim() else "",
                        keywordFilter = if (triggerType == TriggerType.NOTIFICATION) keywordFilter.trim() else "",
                        intervalMinutes = (intervalText.toLongOrNull() ?: 60L).coerceAtLeast(15L),
                        actionJson = actionJson.trim().ifBlank { """{"action":"check_email","query":"is:unread"}""" },
                        useAi = useAi,
                        aiInstruction = if (useAi) aiInstruction.trim() else ""
                    )
                    onSave(rule)
                },
                colors = ButtonDefaults.buttonColors(containerColor = TowrElectricCyan)
            ) {
                Text("Simpan", color = TowrBgDark, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = TowrTextSecondary)
            }
        }
    )
}
