package com.aismart.summarypro.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aismart.summarypro.*
import com.aismart.summarypro.data.*
import java.util.Calendar

private fun greeting(): String {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when {
        h < 12 -> "สวัสดีตอนเช้า"
        h < 17 -> "สวัสดีตอนบ่าย"
        else -> "สวัสดีตอนเย็น"
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
}

// ======================================================================
// Home (Dashboard 2.0)
// ======================================================================
@Composable
fun HomeScreen(vm: MainViewModel, go: (String) -> Unit) {
    val c = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val ai by vm.aiState.collectAsStateWithLifecycle()
    val connected by ServiceState.listenerConnected.collectAsStateWithLifecycle()
    val granted by vm.listenerGranted.collectAsStateWithLifecycle()
    val latest by vm.latest.collectAsStateWithLifecycle()
    val today by vm.todayStats.collectAsStateWithLifecycle()
    val cats by vm.todayCats.collectAsStateWithLifecycle()
    val urgent by vm.urgent.collectAsStateWithLifecycle()
    val pendingRem by vm.pendingReminders.collectAsStateWithLifecycle()
    val cur = s

    // V2.9: โหลดเฉพาะตอนหน้า Home แสดงอยู่ ไม่ผูกกับ Recomposition
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(cur?.placeLat, cur?.placeLon, cur?.footballToken) {
        val st = cur ?: return@LaunchedEffect
        owner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                vm.refreshDashboard(st)
                kotlinx.coroutines.delay(60_000)
            }
        }
    }

    Page(greeting(), "ผู้ช่วยสรุปข้อความอัจฉริยะ", trailing = { com.aismart.summarypro.theme.ProfileAvatar(onClick = { go("studio") }) }) {
        if (cur == null) {
            item { Skeleton(Modifier.fillMaxWidth().height(32.dp)) }
            item { Skeleton(Modifier.fillMaxWidth().height(90.dp), RoundedCornerShape(20.dp)) }
            item { Skeleton(Modifier.fillMaxWidth().height(90.dp), RoundedCornerShape(20.dp)) }
            return@Page
        }

        // 1. สถานะระบบ
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when (ai) {
                    AiState.ONLINE -> Pill("AI Online", Ok)
                    AiState.CHECKING -> Pill("กำลังตรวจสอบ…", Muted)
                    AiState.BAD_TOKEN -> Pill("Token ไม่ถูกต้อง", Warn)
                    AiState.NOT_CONFIGURED -> Pill("ยังไม่ตั้งค่า AI", Warn)
                    AiState.OFFLINE -> Pill("AI Offline", Danger)
                }
                val running = cur.monitoring && connected && granted
                Pill(if (running) "Service ทำงาน" else "Service หยุด", if (running) Ok else Muted)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { go("search") }) { Icon(Icons.Outlined.Search, "ค้นหา") }
                IconButton(onClick = { vm.checkAi(); vm.refreshPermissions(); vm.refreshDay(); scope.launch { vm.refreshDashboard(cur, force = true) } }) { Icon(Icons.Outlined.Refresh, "รีเฟรช") }
                IconButton(onClick = { go("settings") }) { Icon(Icons.Outlined.Settings, "ตั้งค่า") }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                ToggleRow(
                    "ระบบอัตโนมัติ",
                    if (cur.monitoring) "กำลังติดตามแอปที่เลือก ${cur.allowedApps.size} แอป" else "ปิดอยู่ — ไม่อ่านการแจ้งเตือน",
                    cur.monitoring
                ) { on -> if (on && !granted) go("privacy") else vm.setMonitoring(on) }
            }
        }
        if (!granted) item { WarnCard("ยังไม่ได้ให้สิทธิ์อ่านการแจ้งเตือน", "ไปเปิดสิทธิ์") { openListenerSettings(c) } }
        if (cur.allowedApps.isEmpty()) item { WarnCard("ยังไม่ได้เลือกแอปที่จะติดตาม", "เลือกแอป") { go("notif") } }
        if (cur.backendUrl.isBlank()) item { WarnCard("ยังไม่ได้ตั้งค่า Backend ของ AI", "ตั้งค่า AI") { go("ai") } }
        else if (!cur.aiConsent) item { WarnCard("AI ยังปิดอยู่ ข้อความจะไม่ถูกส่งออกจากเครื่อง (จึงยังไม่มีการจัดหมวด)", "เปิดใช้งาน AI") { go("ai") } }

        // V2.9: อากาศ + ฟุตบอล
        item(key = "quick") { DashToggle("quick", "ทางลัด") { QuickCard(go) } }
        item(key = "music") { DashToggle("music", "เพลง") { MusicCard { go("music") } } }
        item(key = "weather") { DashToggle("weather", if ("weather" == "weather") "สภาพอากาศ" else "ฟุตบอล") { WeatherCard(vm, cur) } }
        item(key = "football") { DashToggle("football", if ("football" == "weather") "สภาพอากาศ" else "ฟุตบอล") { FootballCard(vm, cur) } }

        // 2. Today's Briefing
        item {
            GlassCard(Modifier.fillMaxWidth(), onClick = { go("briefing") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.AutoAwesome, null, tint = Purple, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Today's Briefing", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Outlined.ChevronRight, null, tint = Muted)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BriefStat("สำคัญ", today.important, Warn, Modifier.weight(1f))
                    BriefStat("ต้องตอบ", today.needReply, Blue, Modifier.weight(1f))
                    BriefStat("งาน", today.tasks, Purple, Modifier.weight(1f))
                    BriefStat("ค้างอยู่", today.unhandled, Danger, Modifier.weight(1f))
                }
            }
        }

        // 6. ปุ่มเข้าถึง AI Assistant
        item {
            GlassCard(Modifier.fillMaxWidth(), onClick = { go("assistant") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Purple, Blue))),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Outlined.AutoAwesome, null, tint = Color.White) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("ถาม AI Assistant", fontWeight = FontWeight.SemiBold)
                        Text("เช่น วันนี้มีใครติดต่อมาบ้าง? มีงานอะไรยังไม่ได้ทำ?", color = Muted, fontSize = 12.sp)
                    }
                    Icon(Icons.Outlined.ChevronRight, null, tint = Muted)
                }
            }
        }

        // 3. Urgent Notifications
        if (urgent.isNotEmpty()) {
            item { SectionTitle("ข้อความด่วน") }
            items(urgent, key = { it.id }) { m ->
                GlassCard(Modifier.fillMaxWidth(), onClick = { vm.setInboxFilter(Cat.URGENT); go("inbox") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.appLabel, color = Purple, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                        Pill("ด่วน", Danger)
                        Spacer(Modifier.weight(1f))
                        Text(fmtTime(m.postTime), color = Muted, fontSize = 11.sp)
                    }
                    Text(m.sender, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(m.text, color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (m.reason.isNotBlank()) Text(m.reason, color = Danger, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }

        // 4. Smart Priority Cards
        item { SectionTitle("ข้อความวันนี้ตามความสำคัญ") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PriorityCard("ด่วน", cats[Cat.URGENT] ?: 0, Danger, Modifier.weight(1f)) { vm.setInboxFilter(Cat.URGENT); go("inbox") }
                PriorityCard("สำคัญ", cats[Cat.IMPORTANT] ?: 0, Warn, Modifier.weight(1f)) { vm.setInboxFilter(Cat.IMPORTANT); go("inbox") }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PriorityCard("งาน/กำหนดการ", cats[Cat.TASK] ?: 0, Blue, Modifier.weight(1f)) { vm.setInboxFilter(Cat.TASK); go("inbox") }
                PriorityCard("ทั่วไป", cats[Cat.GENERAL] ?: 0, Muted, Modifier.weight(1f)) { vm.setInboxFilter(Cat.GENERAL); go("inbox") }
            }
        }
        if (pendingRem > 0) item {
            WarnCard("มี $pendingRem Reminder ที่รอให้คุณยืนยันวัน/เวลา", "ตรวจสอบ") { go("reminders") }
        }

        // 5. สถิติวันนี้
        item { SectionTitle("สถิติวันนี้") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("ได้รับวันนี้", today.total, Modifier.weight(1f))
                StatCard("สรุปแล้ว (ทั้งหมด)", done, Modifier.weight(1f))
                StatCard("รอประมวลผล", pending, Modifier.weight(1f))
            }
        }
        if (failed > 0) item { WarnCard("มี $failed ข้อความที่ประมวลผลไม่สำเร็จ", "ลองใหม่") { vm.retryFailed() } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PButton("สรุปทันที", { vm.processNow() }, Modifier.weight(1f), icon = Icons.Outlined.AutoAwesome, enabled = pending > 0 && cur.aiConsent)
                PButton("หยุดทันที", { vm.emergencyStop() }, Modifier.weight(1f), icon = Icons.Outlined.PowerSettingsNew, filled = false, danger = true)
            }
        }
        item { SectionTitle("สรุปล่าสุด") }
        val l = latest
        if (l == null) item { Skeleton(Modifier.fillMaxWidth().height(100.dp), RoundedCornerShape(20.dp)) }
        else if (l.isEmpty()) item { Text("ยังไม่มีสรุป — เมื่อมีข้อความใหม่จากแอปที่เลือก สรุปจะแสดงที่นี่", color = Muted, fontSize = 13.sp) }
        else items(l, key = { it.id }) { SummaryCard(it, null, null) }
    }
}

@Composable
private fun BriefStat(label: String, value: Int, color: Color, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.12f)).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value.toString(), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = color)
        Text(label, fontSize = 11.sp, color = Muted)
    }
}

@Composable
private fun PriorityCard(label: String, count: Int, color: Color, modifier: Modifier, onClick: () -> Unit) {
    GlassCard(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(8.dp))
            Text(label, color = Muted, fontSize = 12.sp, maxLines = 1)
        }
        Text(count.toString(), fontSize = 26.sp, fontWeight = FontWeight.Bold)
    }
}

// ======================================================================
// A. Smart Priority Inbox
// ======================================================================
@Composable
fun InboxScreen(vm: MainViewModel, onSearch: () -> Unit) {
    val list by vm.inbox.collectAsStateWithLifecycle()
    val filter by vm.inboxFilter.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    Page("Smart Inbox", "ข้อความจัดลำดับความสำคัญโดย AI") {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = onSearch, label = { Text("ค้นหา") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(16.dp)) }
                )
                listOf(
                    Cat.ALL to "ทั้งหมด", Cat.URGENT to "ด่วน", Cat.IMPORTANT to "สำคัญ",
                    Cat.TASK to "งาน", Cat.GENERAL to "ทั่วไป"
                ).forEach { (v, l) ->
                    FilterChip(selected = filter == v, onClick = { vm.setInboxFilter(v) }, label = { Text(l) })
                }
            }
        }
        val l = list
        if (l == null) {
            items(3) { Skeleton(Modifier.fillMaxWidth().height(110.dp), RoundedCornerShape(20.dp)) }
        } else if (l.isEmpty()) {
            item {
                Text(
                    if (filter == Cat.ALL) "ยังไม่มีข้อความ — เมื่อมีข้อความจากแอปที่เลือก จะแสดงที่นี่"
                    else "ไม่มีข้อความในหมวดนี้",
                    color = Muted
                )
            }
        } else {
            items(l, key = { it.id }) { m ->
                GlassCard(Modifier.fillMaxWidth().alpha(if (m.handled) 0.55f else 1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.appLabel, color = Purple, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Spacer(Modifier.width(8.dp))
                        Pill(catLabel(m.category), catColor(m.category))
                        if (m.pinned) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Filled.PushPin, null, tint = Purple, modifier = Modifier.size(14.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        Text(fmtTime(m.postTime), color = Muted, fontSize = 11.sp)
                    }
                    Text(m.sender, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(m.text, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    if (m.reason.isNotBlank()) {
                        Text("เหตุผล: ${m.reason}", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (m.needsReply) {
                        Box(Modifier.padding(top = 6.dp)) { Pill("ต้องตอบกลับ", Blue) }
                    }
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(onClick = { vm.toggleMessagePin(m.id) }) {
                            Icon(if (m.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp)); Text(if (m.pinned) "เลิกปักหมุด" else "ปักหมุด", fontSize = 12.sp)
                        }
                        TextButton(onClick = { clipboard.setText(AnnotatedString(m.text)) }) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp)); Text("คัดลอก", fontSize = 12.sp)
                        }
                        TextButton(onClick = { vm.toggleHandled(m.id) }) {
                            Icon(if (m.handled) Icons.Outlined.RadioButtonUnchecked else Icons.Outlined.CheckCircle, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp)); Text(if (m.handled) "ยังไม่เสร็จ" else "จัดการแล้ว", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// B. Daily AI Briefing
// ======================================================================
@Composable
fun BriefingScreen(vm: MainViewModel, back: () -> Unit) {
    val day by vm.briefingDay.collectAsStateWithLifecycle()
    val stats by vm.briefingStats.collectAsStateWithLifecycle()
    val highlights by vm.briefingHighlights.collectAsStateWithLifecycle()
    val rems by vm.briefingReminders.collectAsStateWithLifecycle()
    val days by vm.briefingDays.collectAsStateWithLifecycle()
    val msg by vm.briefingMsg.collectAsStateWithLifecycle()
    val todayStart = remember(day) { startOfDay(System.currentTimeMillis()) }
    val allDays = remember(days, todayStart) { (listOf(todayStart) + days.filter { it != todayStart }).distinct() }

    Page("Daily AI Briefing", "รายงานจากข้อความที่แอปบันทึกไว้จริง", onBack = back) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                allDays.forEach { d ->
                    FilterChip(
                        selected = day == d, onClick = { vm.selectBriefingDay(d) },
                        label = { Text(if (d == todayStart) "วันนี้" else fmtDayShort(d)) }
                    )
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fmtDay(day), color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                PButton("Refresh", { vm.refreshBriefing() }, icon = Icons.Outlined.Refresh, filled = false)
            }
        }
        if (msg != null) item { Text(msg.orEmpty(), color = Muted, fontSize = 12.sp) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("ข้อความทั้งหมด", stats.total, Modifier.weight(1f))
                StatCard("ข้อความสำคัญ", stats.important, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("ต้องตอบกลับ", stats.needReply, Modifier.weight(1f))
                StatCard("งาน/กำหนดการ", stats.tasks, Modifier.weight(1f))
            }
        }
        item { StatCard("ยังไม่ได้จัดการ", stats.unhandled, Modifier.fillMaxWidth()) }

        if (highlights.isNotEmpty()) {
            item { SectionTitle("ประเด็นสำคัญ") }
            items(highlights, key = { it.id }) { h ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(h.appLabel, color = Purple, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                        Pill(importanceLabel(h.importance), importanceColor(h.importance))
                    }
                    Text(h.text, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (rems.isNotEmpty()) {
            item { SectionTitle("กำหนดการของวันนี้/วันที่เลือก") }
            items(rems, key = { "r${it.id}" }) { r ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(r.title, fontSize = 14.sp, textDecoration = if (r.status == RStatus.DONE) TextDecoration.LineThrough else null)
                    Text(fmtDue(r.dueAt) + if (r.status == RStatus.PENDING_CONFIRM) " • รอยืนยัน" else "", color = Muted, fontSize = 12.sp)
                }
            }
        }
        if (stats.total == 0) {
            item { Text("ไม่มีข้อความที่บันทึกไว้ในวันนี้", color = Muted, fontSize = 13.sp) }
        }
        item {
            Text(
                "หมายเหตุ: ตัวเลขนับจากข้อความที่แอปบันทึกจริง (ไม่นับซ้ำ) ข้อความที่ AI ยังไม่ได้จัดหมวดจะยังไม่ถูกนับเป็น สำคัญ/งาน " +
                    "ข้อมูลตัวเลขเก็บ 60 วัน ส่วนประเด็นสำคัญเก็บ 30 วัน",
                color = Muted, fontSize = 11.sp
            )
        }
    }
}

// ======================================================================
// C. AI Reminder
// ======================================================================
@Composable
fun ReminderScreen(vm: MainViewModel) {
    val c = LocalContext.current
    val list by vm.reminders.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ReminderEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<ReminderEntity?>(null) }
    var deleting by remember { mutableStateOf<ReminderEntity?>(null) }
    val lead = s?.reminderLead ?: 15

    Page("Reminder", "สร้างจากข้อความ — ถ้าวัน/เวลาไม่ชัดจะรอให้คุณยืนยัน") {
        item { PButton("เพิ่ม Reminder เอง", { adding = true }, icon = Icons.Outlined.Add) }
        val l = list
        if (l == null) {
            items(3) { Skeleton(Modifier.fillMaxWidth().height(90.dp), RoundedCornerShape(20.dp)) }
        } else if (l.isEmpty()) {
            item { Text("ยังไม่มี Reminder — เมื่อ AI พบนัดหมายหรืองานในข้อความ จะสร้างให้ที่นี่", color = Muted) }
        } else {
            val pending = l.filter { it.status == RStatus.PENDING_CONFIRM }
            val active = l.filter { it.status == RStatus.ACTIVE }
            val done = l.filter { it.status == RStatus.DONE }
            if (pending.isNotEmpty()) {
                item { SectionTitle("รอการยืนยัน (${pending.size})") }
                items(pending, key = { it.id }) { r ->
                    ReminderCard(r, { vm.setReminderDone(r, true) }, { viewing = r }, { editing = r }, { deleting = r })
                }
            }
            if (active.isNotEmpty()) {
                item { SectionTitle("กำลังจะถึง (${active.size})") }
                items(active, key = { it.id }) { r ->
                    ReminderCard(r, { vm.setReminderDone(r, true) }, { viewing = r }, { editing = r }, { deleting = r })
                }
            }
            if (done.isNotEmpty()) {
                item { SectionTitle("เสร็จแล้ว (${done.size})") }
                items(done, key = { it.id }) { r ->
                    ReminderCard(r, { vm.setReminderDone(r, false) }, { viewing = r }, { editing = r }, { deleting = r })
                }
            }
        }
        item {
            Text(
                "การเตือนใช้ AlarmManager แบบประหยัดพลังงาน ระบบอาจเลื่อนเวลาเตือนได้เล็กน้อยเมื่อเครื่องอยู่ในโหมดประหยัดแบตเตอรี่",
                color = Muted, fontSize = 11.sp
            )
        }
    }

    if (adding) {
        ReminderEditDialog(null, lead, { adding = false }) { t, d, ld -> vm.saveReminder(null, t, d, ld); adding = false }
    }
    editing?.let { r ->
        ReminderEditDialog(r, lead, { editing = null }) { t, d, ld -> vm.saveReminder(r, t, d, ld); editing = null }
    }
    viewing?.let { r ->
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text("ข้อความต้นทาง") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(r.title, fontWeight = FontWeight.SemiBold)
                    if (r.pkg.isBlank()) {
                        Text("Reminder นี้ถูกสร้างเอง ไม่มีข้อความต้นทาง", color = Muted, fontSize = 13.sp)
                    } else {
                        Text("${r.appLabel} • ${fmtTime(r.srcTime)}", color = Purple, fontSize = 12.sp)
                        if (r.srcText.isBlank()) {
                            Text("สำเนาข้อความต้นทางถูกลบแล้ว (ตามการตั้งค่าความเป็นส่วนตัว)", color = Muted, fontSize = 13.sp)
                        } else {
                            if (r.srcSender.isNotBlank()) Text(r.srcSender, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(r.srcText, fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = {
                if (r.pkg.isNotBlank() && c.packageManager.getLaunchIntentForPackage(r.pkg) != null) {
                    TextButton({
                        c.packageManager.getLaunchIntentForPackage(r.pkg)?.let { c.startActivity(it) }
                        viewing = null
                    }) { Text("เปิดแอปต้นทาง") }
                } else TextButton({ viewing = null }) { Text("ปิด") }
            },
            dismissButton = { TextButton({ viewing = null }) { Text("ปิด") } }
        )
    }
    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("ลบ Reminder?") },
            text = { Text(r.title) },
            confirmButton = { TextButton({ vm.deleteReminder(r.id); deleting = null }) { Text("ลบ", color = Danger) } },
            dismissButton = { TextButton({ deleting = null }) { Text("ยกเลิก") } }
        )
    }
}

@Composable
private fun ReminderCard(
    r: ReminderEntity,
    onToggleDone: () -> Unit,
    onOpenSource: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val done = r.status == RStatus.DONE
    GlassCard(Modifier.fillMaxWidth().alpha(if (done) 0.6f else 1f), onClick = onOpenSource) {
        Row(verticalAlignment = Alignment.Top) {
            IconButton(onClick = onToggleDone, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    if (done) "ทำเครื่องหมายว่ายังไม่เสร็จ" else "ทำเครื่องหมายว่าเสร็จแล้ว",
                    tint = if (done) Ok else Muted
                )
            }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    r.title, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    textDecoration = if (done) TextDecoration.LineThrough else null
                )
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Schedule, null, Modifier.size(14.dp), tint = Muted)
                    Spacer(Modifier.width(4.dp))
                    Text(fmtDue(r.dueAt), color = if (r.dueAt == null) Warn else Muted, fontSize = 12.sp)
                }
                if (r.status == RStatus.ACTIVE) {
                    Text(
                        if (r.leadMinutes == 0) "เตือนตรงเวลา" else "เตือนล่วงหน้า ${r.leadMinutes} นาที",
                        color = Muted, fontSize = 11.sp
                    )
                }
                if (r.status == RStatus.PENDING_CONFIRM) {
                    Text("วัน/เวลาไม่ชัดเจน — ตรวจสอบแล้วกดยืนยันก่อนจึงจะมีการเตือน", color = Warn, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
                if (r.appLabel.isNotBlank()) Text("จาก ${r.appLabel}", color = Purple, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                Row(Modifier.padding(top = 4.dp)) {
                    TextButton(onClick = onEdit) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (r.status == RStatus.PENDING_CONFIRM) "ตรวจสอบและยืนยัน" else "แก้ไข", fontSize = 12.sp)
                    }
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Outlined.Delete, null, Modifier.size(16.dp), tint = Danger)
                        Spacer(Modifier.width(4.dp)); Text("ลบ", color = Danger, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private fun pickDate(ctx: Context, base: Long?, onPick: (Long) -> Unit) {
    val cal = Calendar.getInstance()
    cal.timeInMillis = base ?: System.currentTimeMillis()
    DatePickerDialog(ctx, { _, y, m, d ->
        val r = Calendar.getInstance()
        r.timeInMillis = base ?: System.currentTimeMillis()
        if (base == null) { r.set(Calendar.HOUR_OF_DAY, 9); r.set(Calendar.MINUTE, 0) }
        r.set(Calendar.SECOND, 0); r.set(Calendar.MILLISECOND, 0)
        r.set(y, m, d)
        onPick(r.timeInMillis)
    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
}

private fun pickTime(ctx: Context, base: Long?, onPick: (Long) -> Unit) {
    val cal = Calendar.getInstance()
    cal.timeInMillis = base ?: System.currentTimeMillis()
    TimePickerDialog(ctx, { _, h, min ->
        val r = Calendar.getInstance()
        r.timeInMillis = base ?: System.currentTimeMillis()
        r.set(Calendar.HOUR_OF_DAY, h); r.set(Calendar.MINUTE, min)
        r.set(Calendar.SECOND, 0); r.set(Calendar.MILLISECOND, 0)
        onPick(r.timeInMillis)
    }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
}

@Composable
private fun ReminderEditDialog(
    initial: ReminderEntity?,
    defaultLead: Int,
    onDismiss: () -> Unit,
    onSave: (String, Long?, Int) -> Unit
) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var due by remember { mutableStateOf(initial?.dueAt) }
    var lead by remember { mutableIntStateOf(initial?.leadMinutes ?: defaultLead) }
    var err by remember { mutableStateOf(false) }
    val pendingMode = initial?.status == RStatus.PENDING_CONFIRM

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "เพิ่ม Reminder" else if (pendingMode) "ตรวจสอบและยืนยัน" else "แก้ไข Reminder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("หัวข้อ") }, maxLines = 3)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PButton(due?.let { fmtDateOnly(it) } ?: "เลือกวัน", { pickDate(ctx, due) { due = it; err = false } },
                        Modifier.weight(1f), icon = Icons.Outlined.Event, filled = false)
                    PButton(due?.let { fmtTimeOnly(it) } ?: "เลือกเวลา", { pickTime(ctx, due) { due = it; err = false } },
                        Modifier.weight(1f), icon = Icons.Outlined.Schedule, filled = false)
                }
                Text("เตือนล่วงหน้า", color = Muted, fontSize = 12.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 5, 15, 30, 60, 120).forEach { m ->
                        FilterChip(selected = lead == m, onClick = { lead = m }, label = { Text(if (m == 0) "ตรงเวลา" else "$m นาที") })
                    }
                }
                if (err) Text("เวลาต้องเป็นอนาคต", color = Danger, fontSize = 12.sp)
                else if (due == null) Text("ยังไม่กำหนดวัน/เวลา — จะยังไม่มีการเตือน", color = Warn, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = {
                val d = due
                if (d != null && d <= System.currentTimeMillis() && initial?.status != RStatus.DONE) {
                    err = true
                } else {
                    onSave(title, d, lead)
                }
            }) { Text(if (pendingMode) "ยืนยัน" else "บันทึก") }
        },
        dismissButton = { TextButton(onDismiss) { Text("ยกเลิก") } }
    )
}
