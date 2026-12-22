package com.aismart.summarypro.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Context
import com.aismart.summarypro.theme.slotBg
import com.aismart.summarypro.theme.ThemeLibrary
import com.aismart.summarypro.theme.ThemeRuntime
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aismart.summarypro.*
import com.aismart.summarypro.data.*

// ---------- helpers ----------
fun openListenerSettings(c: Context) = c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
fun openOverlaySettings(c: Context) =
    c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")))
fun openAppNotifSettings(c: Context) =
    c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName))
fun openAppInfo(c: Context) =
    c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))
fun openBatterySettings(c: Context) =
    c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))

@Composable
fun WarnCard(text: String, button: String, onClick: () -> Unit) {
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, null, tint = Warn)
            Spacer(Modifier.width(10.dp))
            Text(text, Modifier.weight(1f), fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))
        PButton(button, onClick, filled = false)
    }
}

@Composable
fun StatCard(label: String, value: Int, modifier: Modifier) {
    GlassCard(modifier) {
        Text(value.toString(), fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 12.sp)
    }
}

@Composable
fun SummaryCard(item: SummaryEntity, onPin: (() -> Unit)?, onDelete: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val tasks = remember(item.tasksJson) { parseTasks(item.tasksJson) }
    val replies = remember(item.repliesJson) { parseStrings(item.repliesJson) }
    GlassCard(Modifier.fillMaxWidth(), onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.appLabel, color = Purple, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.width(8.dp))
            Pill(importanceLabel(item.importance), importanceColor(item.importance))
            Spacer(Modifier.weight(1f))
            Text(fmtTime(item.createdAt), color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(item.text, fontSize = 14.sp, maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
        Text("${item.messageCount} ข้อความ", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        AnimatedVisibility(open) {
            Column(Modifier.padding(top = 10.dp)) {
                if (tasks.isNotEmpty()) {
                    Text("งาน/กำหนดการ", color = Muted, fontSize = 12.sp)
                    tasks.forEach {
                        val whenText = listOf(it.date, it.time).filter { s -> s.isNotBlank() && s != "null" }.joinToString(" ")
                        Text("• ${it.title}" + if (whenText.isNotBlank()) " — $whenText" else "", fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (item.translation.isNotBlank()) {
                    Text("คำแปล", color = Muted, fontSize = 12.sp)
                    Text(item.translation, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                }
                if (replies.isNotEmpty()) {
                    Text("คำตอบที่แนะนำ (แตะเพื่อคัดลอก)", color = Muted, fontSize = 12.sp)
                    replies.forEach { r ->
                        Box(
                            Modifier.padding(top = 4.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                .background(SurfaceHi).clickable { clipboard.setText(AnnotatedString(r)) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) { Text(r, fontSize = 13.sp) }
                    }
                }
                if (onPin != null || onDelete != null) {
                    Row(Modifier.padding(top = 8.dp)) {
                        if (onPin != null) TextButton(onClick = onPin) {
                            Icon(if (item.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp)); Text(if (item.pinned) "เลิกปักหมุด" else "ปักหมุด")
                        }
                        if (onDelete != null) TextButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete, null, Modifier.size(16.dp), tint = Danger)
                            Spacer(Modifier.width(6.dp)); Text("ลบ", color = Danger)
                        }
                    }
                }
            }
        }
    }
}

// ---------- 2. History ----------
@Composable
fun HistoryScreen(vm: MainViewModel, back: () -> Unit) {
    val list by vm.summaries.collectAsStateWithLifecycle()
    Page("ประวัติการสรุป", "แตะการ์ดเพื่อดูรายละเอียด", onBack = back) {
        val l = list
        if (l == null) {
            items(3) { Skeleton(Modifier.fillMaxWidth().height(110.dp), androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) }
        } else if (l.isEmpty()) {
            item { Text("ยังไม่มีประวัติการสรุป", color = Muted) }
        } else {
            items(l, key = { it.id }) {
                SummaryCard(it, onPin = { vm.togglePin(it.id) }, onDelete = { vm.deleteSummary(it.id) })
            }
        }
    }
}

// ---------- 3. Notification Manager ----------
private val RECOMMENDED = setOf("jp.naver.line.android", "com.facebook.orca", "com.discord", "org.telegram.messenger", "com.whatsapp")

@Composable
fun NotifScreen(vm: MainViewModel, back: () -> Unit) {
    val c = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val granted by vm.listenerGranted.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.ensureApps() }
    var tab by remember { mutableIntStateOf(0) }
    var q by remember { mutableStateOf("") }

    Page("จัดการแอปและคิวข้อความ", "เลือกแอปที่อนุญาตให้อ่าน", onBack = back) {
        item {
            TabRow(selectedTabIndex = tab, containerColor = Color.Transparent, contentColor = Purple) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("แอปที่ติดตาม") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("คิวข้อความ") })
            }
        }
        if (!granted) item { WarnCard("ยังไม่ได้ให้สิทธิ์อ่านการแจ้งเตือน", "ไปเปิดสิทธิ์") { openListenerSettings(c) } }
        if (tab == 0) {
            item {
                OutlinedTextField(
                    q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("ค้นหาแอป") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                )
            }
            val cur = s
            val list = apps
            if (cur == null || list == null) {
                items(5) { Skeleton(Modifier.fillMaxWidth().height(56.dp)) }
            } else {
                val shown = list.filter { q.isBlank() || it.label.contains(q, true) || it.pkg.contains(q, true) }
                    .sortedWith(compareByDescending<AppInfo> { it.pkg in cur.allowedApps }.thenByDescending { it.pkg in RECOMMENDED })
                items(shown, key = { it.pkg }) { a ->
                    Row(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .clickable { vm.toggleApp(a.pkg) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).clip(CircleShape).background(SurfaceHi), contentAlignment = Alignment.Center) {
                            Text(a.label.take(1).uppercase(), color = Purple, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (a.pkg in RECOMMENDED) "แนะนำ • ${a.pkg}" else a.pkg, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Switch(
                            checked = a.pkg in cur.allowedApps, onCheckedChange = { vm.toggleApp(a.pkg) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Purple, checkedThumbColor = Color.White)
                        )
                    }
                }
            }
        } else {
            if (failed > 0) item { PButton("ลองประมวลผลที่ล้มเหลวใหม่ ($failed)", { vm.retryFailed() }, icon = Icons.Outlined.Refresh) }
            if (queue.isEmpty()) item { Text("ยังไม่มีข้อความในคิว", color = Muted) }
            items(queue, key = { it.id }) { m ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.appLabel, color = Purple, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        when (m.status) {
                            Status.WAITING -> Pill("Waiting", Warn)
                            Status.PROCESSING -> Pill("Processing", Blue)
                            Status.COMPLETED -> Pill("Completed", Ok)
                            else -> Pill("Failed", Danger)
                        }
                    }
                    Text(m.sender, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(m.text, color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------- 4. AI Configuration ----------
@Composable
fun AiConfigScreen(vm: MainViewModel, back: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val ai by vm.aiState.collectAsStateWithLifecycle()
    val cur = s
    var showConsent by remember { mutableStateOf(false) }
    Page("ตั้งค่า AI", "เชื่อมต่อ Backend ที่เก็บ API Key ไว้อย่างปลอดภัย", onBack = back) {
        if (cur == null) { items(3) { Skeleton(Modifier.fillMaxWidth().height(90.dp), androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) }; return@Page }
        item {
            var url by remember(cur.backendUrl) { mutableStateOf(cur.backendUrl) }
            var token by remember(cur.token) { mutableStateOf(cur.token) }
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Backend", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("URL (https://…)") },
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("App Token") },
                    visualTransformation = PasswordVisualTransformation())
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PButton("บันทึกและทดสอบ", { vm.saveBackend(url.trim(), token.trim()) }, icon = Icons.Outlined.Bolt)
                    when (ai) {
                        AiState.ONLINE -> Pill("เชื่อมต่อได้", Ok)
                        AiState.CHECKING -> Pill("กำลังตรวจ…", Muted)
                        AiState.BAD_TOKEN -> Pill("Token ผิด", Warn)
                        AiState.NOT_CONFIGURED -> Pill("ยังไม่ตั้งค่า", Warn)
                        AiState.OFFLINE -> Pill("เชื่อมต่อไม่ได้", Danger)
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                ToggleRow("ส่งข้อความไปสรุปด้วย AI", "ปิดอยู่จนกว่าคุณจะเปิดเอง", cur.aiConsent) { on ->
                    if (on) showConsent = true else vm.setConsent(false)
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                ToggleRow("แนะนำคำตอบกลับ", null, cur.replies) { vm.put(K.replies, it) }
                Spacer(Modifier.height(12.dp))
                Text("แปลสรุปเป็นภาษา", fontWeight = FontWeight.Medium)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("" to "ไม่แปล", "English" to "English", "Thai" to "ไทย", "Chinese" to "中文", "Japanese" to "日本語").forEach { (v, l) ->
                        FilterChip(selected = cur.translateTo == v, onClick = { vm.put(K.translateTo, v) }, label = { Text(l) })
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                SliderRow("ขนาด Batch ต่อครั้ง", cur.batchSize, 10..50, "ข้อความ") { vm.put(K.batch, it) }
                SliderRow("รอรวมข้อความก่อนส่ง", cur.delaySec, 10..120, "วินาที") { vm.put(K.delay, it) }
                Text("ยิ่งรอนาน ยิ่งรวมได้มาก ประหยัดการเรียก API", color = Muted, fontSize = 12.sp)
            }
        }
    }
    if (showConsent) {
        AlertDialog(
            onDismissRequest = { showConsent = false },
            title = { Text("ยืนยันการส่งข้อความไป AI") },
            text = { Text("ข้อความแจ้งเตือนจากแอปที่คุณเลือก (ชื่อผู้ส่ง เนื้อหา เวลา) จะถูกส่งไปยัง Backend ของคุณ เพื่อส่งต่อให้บริการ AI สรุป คุณปิดได้ทุกเมื่อ และกด \"หยุดทันที\" ได้ที่หน้าแรก") },
            confirmButton = { TextButton({ vm.setConsent(true); showConsent = false }) { Text("ยอมรับและเปิดใช้") } },
            dismissButton = { TextButton({ showConsent = false }) { Text("ยกเลิก") } }
        )
    }
}

// ---------- 5. Popup Customization ----------
@Composable
fun PopupCustomScreen(vm: MainViewModel, go: (String) -> Unit, back: () -> Unit) {
    val c = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val overlay by vm.overlayGranted.collectAsStateWithLifecycle()
    val cur = s
    Page("ปรับแต่ง Popup", "ลากส่วนหัวเพื่อย้าย • ลากมุมล่างขวาเพื่อปรับขนาด • ปัดเนื้อหาเพื่อซ่อน", onBack = back) {
        if (cur == null) { items(3) { Skeleton(Modifier.fillMaxWidth().height(80.dp), androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) }; return@Page }
        if (!overlay) item { WarnCard("ยังไม่ได้อนุญาต \"แสดงทับแอปอื่น\" ตอนนี้ระบบจะส่งเป็นการแจ้งเตือนสรุปแทน", "ไปเปิดสิทธิ์") { openOverlaySettings(c) } }
        item {
            GlassCard(Modifier.fillMaxWidth(), onClick = { ThemeRuntime.pendingStudioTab = STUDIO_TAB_NOTIF; go("studio") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Palette, null, tint = Purple)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("หน้าตา Popup และการแจ้งเตือน", fontWeight = FontWeight.SemiBold)
                        Text("รูปพื้นหลัง สี ไอคอน/โปรไฟล์ Animation ตอนแสดง พร้อม Live Preview", color = Muted, fontSize = 12.sp)
                    }
                    Icon(Icons.Outlined.ChevronRight, null, tint = Muted)
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                ToggleRow("แสดง Popup เมื่อเปิดหน้าจอ", "แสดงหลังปลดล็อกเครื่อง", cur.popupEnabled) { vm.put(K.popupEnabled, it) }
                Spacer(Modifier.height(12.dp))
                ToggleRow("แสดงเฉพาะข้อความสำคัญ", "ซ่อนสรุปปกติ แสดงเฉพาะสำคัญ/ด่วนและที่ปักหมุด", cur.onlyImportant) { vm.put(K.onlyImportant, it) }
                Spacer(Modifier.height(12.dp))
                ToggleRow("เริ่มแบบ Mini Popup", "แสดงเป็นปุ่มเล็กพร้อมจำนวนข้อความ แตะเพื่อขยาย (ปุ่ม \"—\" บน Popup ก็ย่อได้)", cur.popupMini) { vm.put(K.popupMini, it) }
                Spacer(Modifier.height(12.dp))
                ToggleRow("แสดงสรุปบนหน้าล็อก", "ปิดไว้เพื่อความเป็นส่วนตัว — เปิดแล้วเนื้อหาอาจมองเห็นก่อนปลดล็อก", cur.showOnLock) { vm.put(K.showOnLock, it) }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("ขนาด Popup", fontWeight = FontWeight.Medium)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("เล็ก", "กลาง", "ใหญ่").forEachIndexed { i, l ->
                        FilterChip(selected = cur.popupSize == i && cur.popupWidth == 0, onClick = { vm.setPopupPreset(i) }, label = { Text(l) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                SliderRow("ความกว้าง", if (cur.popupWidth > 0) cur.popupWidth else PopupController.presetWidthDp(cur.popupSize), 240..480, "dp") { vm.put(K.popupWidth, it) }
                SliderRow("ความสูงสูงสุดของรายการ", cur.popupHeight, 160..520, "dp") { vm.put(K.popupHeight, it) }
                Text("ลากมุมล่างขวาของ Popup เพื่อปรับขนาดโดยตรงก็ได้ ระบบจำตำแหน่ง ขนาด และรูปแบบ (เต็ม/Mini) ให้", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PButton("ทดลองแสดง", { vm.previewPopup() }, icon = Icons.Outlined.Visibility, enabled = overlay)
                    PButton("รีเซ็ตตำแหน่ง/ขนาด", { vm.resetPopupPosition() }, filled = false)
                }
            }
        }
    }
}

// ---------- 6. General Settings ----------
@Composable
fun GeneralSettingsScreen(vm: MainViewModel, back: () -> Unit) {
    val c = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val cur = s
    Page("ตั้งค่าทั่วไป", onBack = back) {
        if (cur == null) { items(2) { Skeleton(Modifier.fillMaxWidth().height(80.dp), androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) }; return@Page }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                SliderRow("เก็บข้อความดิบที่สรุปแล้วไว้", cur.retentionHours, 1..72, "ชั่วโมง") { vm.put(K.retention, it) }
                Text("หลังครบกำหนด เนื้อหาข้อความดิบจะถูกลบ เหลือสรุป และเมทาดาทา (เวลา/แอป/หมวด) ไว้ 60 วันเพื่อให้รายงานย้อนหลังนับถูกต้อง", color = Muted, fontSize = 12.sp)
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                ToggleRow("สร้าง Reminder อัตโนมัติ", "เมื่อ AI พบวัน+เวลาชัดเจน (ถ้าไม่ชัดจะรอให้คุณยืนยันเสมอ)", cur.reminderAuto) { vm.put(K.reminderAuto, it) }
                Spacer(Modifier.height(12.dp))
                SliderRow("เตือนล่วงหน้าเริ่มต้น", cur.reminderLead, 0..120, "นาที") { vm.put(K.reminderLead, it) }
                Text("ใช้กับ Reminder ที่สร้างใหม่ แก้รายตัวได้ในหน้า Reminder", color = Muted, fontSize = 12.sp)
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("ให้ทำงานต่อเนื่องในเบื้องหลัง", fontWeight = FontWeight.Medium)
                Text("บางยี่ห้อ (Xiaomi, OPPO, Vivo, Samsung) อาจปิดแอปเบื้องหลัง ให้ตั้งค่าแบตเตอรี่เป็น \"ไม่จำกัด\"", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PButton("ตั้งค่าแบตเตอรี่", { openBatterySettings(c) }, filled = false)
                    PButton("ข้อมูลแอป", { openAppInfo(c) }, filled = false)
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("AI Smart Summary Pro", fontWeight = FontWeight.SemiBold)
                Text("เวอร์ชัน 2.7.0 (V2.0: Smart Priority Inbox, Daily Briefing, Reminder, Popup 2.0, AI Assistant, Analytics, Smart Search • V2.7: ธีมและรูปภาพส่วนตัว, Customization Studio, Animation Engine, การแจ้งเตือนที่ปรับแต่งได้)", color = Muted, fontSize = 12.sp)
            }
        }
    }
}

// ---------- 7. Privacy & Permissions ----------
@Composable
fun PrivacyScreen(vm: MainViewModel, back: () -> Unit) {
    val c = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val listener by vm.listenerGranted.collectAsStateWithLifecycle()
    val overlay by vm.overlayGranted.collectAsStateWithLifecycle()
    val notif by vm.notifGranted.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.ensureApps() }
    var confirmDelete by remember { mutableStateOf(false) }
    val cur = s

    @Composable
    fun permRow(title: String, desc: String, ok: Boolean, action: () -> Unit) {
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Medium)
                    Text(desc, color = Muted, fontSize = 12.sp)
                }
                Spacer(Modifier.width(8.dp))
                if (ok) Pill("อนุญาตแล้ว", Ok) else PButton("เปิดสิทธิ์", action, filled = false)
            }
        }
    }

    Page("ความเป็นส่วนตัวและสิทธิ์", onBack = back) {
        item { permRow("อ่านการแจ้งเตือน", "จำเป็น — ใช้อ่านข้อความจากแอปที่คุณเลือกเท่านั้น", listener) { openListenerSettings(c) } }
        item { permRow("แสดงทับแอปอื่น", "ใช้แสดง Popup สรุป (ไม่บังคับ)", overlay) { openOverlaySettings(c) } }
        item { permRow("ส่งการแจ้งเตือน", "ใช้ส่งสรุปแทน Popup (ไม่บังคับ)", notif) { openAppNotifSettings(c) } }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("แอปที่กำลังถูกอ่าน", fontWeight = FontWeight.SemiBold)
                val names = cur?.allowedApps?.map { p -> apps?.firstOrNull { it.pkg == p }?.label ?: p }.orEmpty()
                Text(if (names.isEmpty()) "ไม่มี" else names.joinToString(", "), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(10.dp))
                Text("ข้อมูลที่ส่งไป AI: ชื่อผู้ส่ง เนื้อหา และเวลาของข้อความ (เมื่อคุณเปิดใช้งาน AI เท่านั้น) แอปข้ามข้อความที่เหมือน OTP/รหัสยืนยัน ปิดบังอีเมลและเลขยาว ๆ (เช่นเลขบัตร) ก่อนส่ง และไม่อ่านแอปรหัสผ่าน API Key ไม่ได้อยู่ในแอป สำเนาข้อความต้นทางที่เก็บในแต่ละ Reminder จะถูกลบเมื่อกด \"ลบประวัติทั้งหมด\"", color = Muted, fontSize = 12.sp)
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("AI Assistant (ถามเกี่ยวกับประวัติแจ้งเตือน)", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                ToggleRow("อนุญาตให้ AI Assistant ใช้ประวัติ", "ปิดไว้ = ไม่ส่งประวัติไปตอบคำถาม ต้องเปิด \"ใช้งาน AI\" ด้วย", cur?.chatAck == true) { vm.put(K.chatAck, it) }
                Spacer(Modifier.height(8.dp))
                Text("ขอบเขตประวัติที่ AI ดูได้", fontWeight = FontWeight.Medium)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "วันนี้", 3 to "3 วัน", 7 to "7 วัน").forEach { (d, l) ->
                        FilterChip(selected = cur?.chatScopeDays == d, onClick = { vm.put(K.chatScopeDays, d) }, label = { Text(l) })
                    }
                }
                Text("ส่งสูงสุด 80 ข้อความ + สรุป + Reminder ในช่วงนี้ต่อหนึ่งคำถาม ประวัติแชตเก็บในเครื่อง 30 วันและลบได้ที่หน้า AI Assistant หรือ \"ลบประวัติทั้งหมด\"", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PButton("หยุดทันที (ปิดอ่าน + ปิดส่ง AI)", { vm.emergencyStop() }, Modifier.fillMaxWidth(), icon = Icons.Outlined.PowerSettingsNew, danger = true)
                PButton("ลบประวัติทั้งหมด", { confirmDelete = true }, Modifier.fillMaxWidth(), icon = Icons.Outlined.DeleteForever, filled = false, danger = true)
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("ลบประวัติทั้งหมด?") },
            text = { Text("ข้อความในคิว สรุป ประวัติแชต AI Assistant และสำเนาข้อความต้นทางในรายการ Reminder จะถูกลบถาวร (ตัว Reminder ยังอยู่)") },
            confirmButton = { TextButton({ vm.clearAll(); confirmDelete = false }) { Text("ลบ", color = Danger) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("ยกเลิก") } }
        )
    }
}

// ---------- More hub ----------
@Composable
fun MoreScreen(go: (String) -> Unit) {
    Page("เพิ่มเติม") {
        item { hub("เอฟเฟกต์ตามฤดูกาล", "หิมะ ฝน ใบไม้ และอื่น ๆ", Icons.Outlined.AutoAwesome) { go("seasonal") } }
        item { hub("Music Center", "นำเข้าและเล่นเพลงจากเครื่อง", Icons.Outlined.AutoAwesome) { go("music") } }
        item { hub("AI ของฉัน", "โปรไฟล์ ตัวตน AI เสียง และจิบิ", Icons.Outlined.AutoAwesome) { go("myai") } }
        item { hub("Voice Assistant", "สั่งด้วยเสียง ถามเรื่องแจ้งเตือน ฟังคำตอบ (กดไมค์เองทุกครั้ง)", Icons.Outlined.Mic) { go("voice") } }
        item { hub("Daily AI Briefing", "รายงานสรุปประจำวัน ดูย้อนหลังได้", Icons.Outlined.AutoAwesome) { go("briefing") } }
        item { hub("สถิติการแจ้งเตือน", "รายวัน แอปที่ส่งมากสุด สัดส่วนประเภท ช่วงเวลา", Icons.Outlined.BarChart) { go("analytics") } }
        item { hub("ค้นหา", "ค้นหาคน แอป คำสำคัญ พร้อมกรองวันที่/ประเภท", Icons.Outlined.Search) { go("search") } }
        item { hub("ประวัติการสรุป AI", "สรุปทั้งหมด ปักหมุด/ลบ", Icons.Outlined.History) { go("history") } }
        item { hub("จัดการแอปและคิวข้อความ", "เลือกแอปที่ติดตาม ดูสถานะคิว", Icons.Outlined.Notifications) { go("notif") } }
        item { hub("ตั้งค่า AI", "Backend, การยอมรับส่งข้อมูล, Batch", Icons.Outlined.Bolt) { go("ai") } }
        item { ThemeQuickSwitch() }
        item { hub("Customization Studio", "ธีมหลายชุด สี รูปภาพ ฟอนต์ มุมโค้ง Animation การแจ้งเตือน พร้อมดูตัวอย่างสด", Icons.Outlined.Palette) { go("studio") } }
        item { hub("ปรับแต่ง Popup", "ขนาด ตำแหน่ง ตัวกรอง", Icons.Outlined.PictureInPicture) { go("popup") } }
        item { hub("ตั้งค่าทั่วไป", "การเก็บข้อมูล Reminder แบตเตอรี่", Icons.Outlined.Tune) { go("settings") } }
        item { hub("ความเป็นส่วนตัวและสิทธิ์", "สิทธิ์ ลบประวัติ หยุดทันที", Icons.Outlined.Shield) { go("privacy") } }
    }
}

/** สลับธีมที่บันทึกไว้ได้ทันทีจากหน้านี้ (สร้าง/แก้/ลบธีมอยู่ใน Customization Studio) */
@Composable
private fun ThemeQuickSwitch() {
    val themes = ThemeLibrary.items
    val active = ThemeLibrary.activeId
    if (themes.size < 2) return
    GlassCard(Modifier.fillMaxWidth()) {
        Text("สลับธีมของฉัน", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(themes, key = { it.id }) { t ->
                FilterChip(
                    selected = t.id == active,
                    onClick = { if (t.id != active) ThemeRuntime.activate(t.id) },
                    label = { Text(t.name, maxLines = 1) },
                    leadingIcon = { Box(Modifier.size(14.dp).clip(CircleShape).background(Color(t.primary))) }
                )
            }
        }
    }
}

@Composable
private fun hub(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Purple.copy(.35f), Blue.copy(.35f)))).slotBg(com.aismart.summarypro.theme.ImageSlot.ICON_DECOR, 160), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = TextMain)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(sub, color = Muted, fontSize = 12.sp)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = Muted)
        }
    }
}
