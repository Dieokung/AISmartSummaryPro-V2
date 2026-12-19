package com.aismart.summarypro.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aismart.summarypro.MainViewModel
import com.aismart.summarypro.data.*

// ======================================================================
// E. AI Assistant (Chat with Notifications)
// ======================================================================
private val SUGGESTIONS = listOf(
    "วันนี้มีใครติดต่อมาบ้าง?",
    "มีงานอะไรที่ยังไม่ได้ทำ?",
    "สรุปข้อความจาก LINE ให้หน่อย",
    "มีข้อความสำคัญอะไรบ้าง?"
)

@Composable
fun ChatScreen(vm: MainViewModel, go: (String) -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val chats by vm.chats.collectAsStateWithLifecycle()
    val sending by vm.chatSending.collectAsStateWithLifecycle()
    val error by vm.chatError.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var input by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val cur = s
    val list = chats.orEmpty()
    val extra = if (sending || error != null) 1 else 0

    // เลื่อนไปท้ายแชตเมื่อมีข้อความใหม่ (index 0 = ส่วนหัวของรายการ)
    LaunchedEffect(list.size, extra) { listState.animateScrollToItem(list.size + extra) }

    if (cur == null) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Skeleton(Modifier.fillMaxWidth().height(40.dp))
            Skeleton(Modifier.fillMaxWidth().height(120.dp), RoundedCornerShape(20.dp))
        }
        return
    }
    val aiReady = cur.aiConsent && cur.backendUrl.isNotBlank()
    val canAsk = aiReady && cur.chatAck && !sending

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("AI Assistant", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("ตอบจากประวัติแจ้งเตือนจริงในเครื่องเท่านั้น", color = Muted, fontSize = 13.sp)
                }
                IconButton(onClick = { go("voice") }) { Icon(Icons.Outlined.Mic, "Voice Assistant", tint = Purple) }
                IconButton(onClick = { confirmClear = true }, enabled = list.isNotEmpty()) {
                    Icon(Icons.Outlined.DeleteSweep, "ล้างแชต")
                }
            }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ขอบเขตที่ AI ดูได้:", color = Muted, fontSize = 12.sp)
                listOf(1 to "วันนี้", 3 to "3 วัน", 7 to "7 วัน").forEach { (d, l) ->
                    FilterChip(selected = cur.chatScopeDays == d, onClick = { vm.put(K.chatScopeDays, d) }, label = { Text(l) })
                }
            }
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = listState,
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!aiReady) WarnCard("ต้องตั้งค่า Backend และเปิดใช้งาน AI ก่อน จึงจะถามได้", "ตั้งค่า AI") { go("ai") }
                    else if (!cur.chatAck) {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text("ก่อนใช้ AI Assistant", fontWeight = FontWeight.SemiBold)
                            Text(
                                "เมื่อคุณถาม แอปจะส่งข้อความ สรุป และ Reminder ในช่วง \"${ChatEngine.scopeLabel(cur.chatScopeDays)}\" " +
                                    "(สูงสุด 80 ข้อความ) ไปยัง Backend ของคุณเพื่อให้ AI ประมวลผล อีเมลและเลขยาว ๆ ถูกปิดบังก่อนส่ง " +
                                    "ข้อความคล้าย OTP ไม่ถูกเก็บ AI จะตอบจากข้อมูลนี้เท่านั้น และถ้าไม่พบจะบอกว่าไม่พบ " +
                                    "ข้อความดิบเก่ากว่า ${cur.retentionHours} ชั่วโมงถูกลบแล้ว AI จะเห็นเฉพาะสรุปของช่วงนั้น " +
                                    "ปิดได้ทุกเมื่อที่ ความเป็นส่วนตัว หรือปุ่มหยุดทันที",
                                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp)
                            )
                            PButton("รับทราบและเริ่มใช้", { vm.put(K.chatAck, true) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.CheckCircle)
                        }
                    } else if (list.isEmpty() && !sending) {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text("ถามได้เลย", fontWeight = FontWeight.SemiBold)
                            Text("เช่น ใครติดต่อมาบ้าง มีงานค้างอะไร สรุปข้อความจากแอปหนึ่ง ๆ — ผมตอบจากข้อมูลที่มีจริงเท่านั้น และกด \"ดูแหล่งข้อมูล\" เพื่อตรวจสอบได้", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            items(list, key = { it.id }) { c ->
                if (c.role == ChatRole.USER) UserBubble(c.text) else AiBubble(vm, c)
            }
            if (extra == 1) item {
                if (sending) {
                    AiShell { Text("กำลังค้นข้อมูลและเรียบเรียงคำตอบ…", color = Muted, fontSize = 13.sp); Skeleton(Modifier.padding(top = 8.dp).fillMaxWidth(0.6f).height(10.dp)) }
                } else {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(error.orEmpty(), color = Danger, fontSize = 13.sp)
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PButton("ลองใหม่", { vm.retryChat() }, icon = Icons.Outlined.Refresh)
                            PButton("ปิด", { vm.dismissChatError() }, filled = false)
                        }
                    }
                }
            }
        }

        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SUGGESTIONS.forEach { q -> AssistChip(onClick = { vm.askChat(q) }, enabled = canAsk, label = { Text(q, fontSize = 12.sp) }) }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it.take(500) },
                modifier = Modifier.weight(1f), enabled = canAsk, maxLines = 3,
                shape = RoundedCornerShape(16.dp),
                placeholder = { Text(if (cur.chatAck) "ถามเกี่ยวกับการแจ้งเตือน…" else "รับทราบการส่งข้อมูลก่อนจึงจะถามได้") }
            )
            IconButton(
                onClick = { vm.askChat(input); input = "" },
                enabled = canAsk && input.isNotBlank()
            ) { Icon(Icons.AutoMirrored.Outlined.Send, "ส่ง", tint = if (canAsk && input.isNotBlank()) Purple else Muted) }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("ล้างประวัติแชต?") },
            text = { Text("ลบการสนทนากับ AI Assistant ทั้งหมดในเครื่อง (ไม่กระทบข้อความแจ้งเตือน)") },
            confirmButton = { TextButton({ vm.clearChat(); confirmClear = false }) { Text("ล้าง", color = Danger) } },
            dismissButton = { TextButton({ confirmClear = false }) { Text("ยกเลิก") } }
        )
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Box(
            Modifier.widthIn(max = 300.dp)
                .background(Purple.copy(alpha = 0.85f), RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) { Text(text, color = Color.White, fontSize = 14.sp) }
    }
}

@Composable
private fun AiShell(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Column(
            Modifier.widthIn(max = 330.dp).background(Surface1, shape).border(1.dp, OutlineC, shape).padding(12.dp),
            content = content
        )
    }
}

@Composable
private fun AiBubble(vm: MainViewModel, c: ChatEntity) {
    val clipboard = LocalClipboardManager.current
    var open by remember { mutableStateOf(false) }
    val refCount = remember(c.refs) { c.refs.split(",").count { it.length > 1 } }
    AiShell {
        Text(c.text, fontSize = 14.sp)
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (refCount > 0) {
                TextButton(onClick = { open = !open }) {
                    Text(if (open) "ซ่อนแหล่งข้อมูล" else "ดูแหล่งข้อมูล ($refCount)", fontSize = 12.sp)
                }
            } else {
                Text("ไม่ได้อ้างอิงรายการใดโดยเฉพาะ", color = Muted, fontSize = 11.sp)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { clipboard.setText(AnnotatedString(c.text)) }, Modifier.size(32.dp)) {
                Icon(Icons.Outlined.ContentCopy, "คัดลอกคำตอบ", Modifier.size(16.dp))
            }
        }
        if (open) {
            val src by produceState(initialValue = emptyList<SourceItem>(), c.refs) { value = vm.chatSources(c.refs) }
            if (src.isEmpty()) Text("แหล่งข้อมูลต้นทางถูกลบไปแล้วตามระยะเวลาเก็บข้อมูล", color = Muted, fontSize = 12.sp)
            src.forEach { it ->
                Column(Modifier.padding(top = 6.dp).fillMaxWidth().background(SurfaceHi, RoundedCornerShape(12.dp)).padding(10.dp)) {
                    Row {
                        Text(it.kind, color = Purple, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (it.time != null) Text(fmtTime(it.time), color = Muted, fontSize = 11.sp)
                    }
                    if (it.title.isNotBlank()) Text(it.title, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(it.body, fontSize = 12.sp, color = Muted, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ======================================================================
// F. Notification Analytics
// ======================================================================
@Composable
fun AnalyticsScreen(vm: MainViewModel, back: () -> Unit) {
    val days by vm.analyticsDays.collectAsStateWithLifecycle()
    val daily by vm.aDaily.collectAsStateWithLifecycle()
    val hours by vm.aHours.collectAsStateWithLifecycle()
    val apps by vm.aApps.collectAsStateWithLifecycle()
    val cats by vm.aCats.collectAsStateWithLifecycle()
    val total = cats.values.sum()
    val important = (cats[Cat.IMPORTANT] ?: 0) + (cats[Cat.URGENT] ?: 0)

    val keys = remember(days) { lastDayKeys(days) }
    val dailyValues = remember(keys, daily) { val m = daily.associate { it.day to it.c }; keys.map { m[it] ?: 0 } }
    val hourValues = remember(hours) { List(24) { h -> hours.firstOrNull { it.hour == h }?.c ?: 0 } }
    val peakHour = remember(hourValues) { hourValues.indices.maxByOrNull { hourValues[it] } ?: 0 }
    val peakDay = remember(dailyValues) { dailyValues.indices.maxByOrNull { dailyValues[it] } ?: -1 }
    fun short(k: String) = k.substring(8) + "/" + k.substring(5, 7)

    Page("สถิติการแจ้งเตือน", "คำนวณจากข้อมูลในเครื่อง ไม่ส่งออกไปที่ใด", onBack = back) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7 to "7 วัน", 14 to "14 วัน", 30 to "30 วัน").forEach { (d, l) ->
                    FilterChip(selected = days == d, onClick = { vm.setAnalyticsDays(d) }, label = { Text(l) })
                }
            }
        }
        if (total == 0) {
            item { Text("ยังไม่มีข้อมูลในช่วงนี้ — เมื่อมีข้อความจากแอปที่เลือก สถิติจะแสดงที่นี่ (เก็บเมทาดาทาย้อนหลังสูงสุด 60 วัน)", color = Muted) }
            return@Page
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("ทั้งหมด", total, Modifier.weight(1f))
                StatCard("สำคัญ+ด่วน", important, Modifier.weight(1f))
                StatCard("เฉลี่ย/วัน", (total + days - 1) / days, Modifier.weight(1f))
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("จำนวนแจ้งเตือนรายวัน", fontWeight = FontWeight.SemiBold)
                if (peakDay >= 0 && dailyValues[peakDay] > 0)
                    Text("มากที่สุด ${short(keys[peakDay])} (${dailyValues[peakDay]} ข้อความ)", color = Muted, fontSize = 12.sp)
                BarChart(
                    dailyValues, listOf(short(keys.first()), short(keys[keys.size / 2]), short(keys.last())),
                    Modifier.padding(top = 10.dp), highlightIndex = peakDay
                )
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("ช่วงเวลาที่ข้อความเข้ามามากที่สุด", fontWeight = FontWeight.SemiBold)
                if (hourValues[peakHour] > 0)
                    Text("%02d:00–%02d:59 (%d ข้อความ)".format(peakHour, peakHour, hourValues[peakHour]), color = Muted, fontSize = 12.sp)
                BarChart(hourValues, listOf("00", "06", "12", "18", "23"), Modifier.padding(top = 10.dp), color = Blue, highlightIndex = peakHour)
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("สัดส่วนข้อความแต่ละประเภท", fontWeight = FontWeight.SemiBold)
                val parts = listOf(
                    Triple("ด่วน", Danger, cats[Cat.URGENT] ?: 0),
                    Triple("สำคัญ", Warn, cats[Cat.IMPORTANT] ?: 0),
                    Triple("งาน", Blue, cats[Cat.TASK] ?: 0),
                    Triple("ทั่วไป", Muted, cats[Cat.GENERAL] ?: 0),
                    Triple("รอ AI จัดหมวด", Color(0xFF3A4566), cats[Cat.UNCLASSIFIED] ?: 0)
                )
                ProportionBar(parts.map { it.second to it.third }, Modifier.padding(vertical = 10.dp))
                parts.filter { it.third > 0 }.forEach { (l, col, v) ->
                    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Pill(l, col)
                        Spacer(Modifier.weight(1f))
                        Text("$v (${v * 100 / total}%)", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("แอปที่ส่งข้อความมากที่สุด", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                val mx = apps.firstOrNull()?.c ?: 1
                apps.forEach { HBarRow(it.app, it.c, mx) }
            }
        }
    }
}

// ======================================================================
// G. Smart Search
// ======================================================================
@Composable
fun SearchScreen(vm: MainViewModel, back: () -> Unit, go: (String) -> Unit) {
    val cat by vm.searchCat.collectAsStateWithLifecycle()
    val days by vm.searchDays.collectAsStateWithLifecycle()
    val msgs by vm.searchMessages.collectAsStateWithLifecycle()
    val sums by vm.searchSummaries.collectAsStateWithLifecycle()
    val rems by vm.searchReminders.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf(vm.searchQuery.value) }
    val clipboard = LocalClipboardManager.current
    val active = text.isNotBlank() || cat != Cat.ALL || days != 0

    Page("ค้นหา", "ค้นหาในประวัติ: ชื่อคน ชื่อแอป คำสำคัญ", onBack = back) {
        item {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(80); vm.searchQuery.value = text },
                modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = if (text.isNotEmpty()) ({
                    IconButton(onClick = { text = ""; vm.searchQuery.value = "" }) { Icon(Icons.Outlined.Close, "ล้าง") }
                }) else null,
                placeholder = { Text("เช่น สมชาย  LINE  ประชุม") }
            )
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Cat.ALL to "ทุกประเภท", Cat.URGENT to "ด่วน", Cat.IMPORTANT to "สำคัญ", Cat.TASK to "งาน/กำหนดการ", Cat.GENERAL to "ทั่วไป").forEach { (v, l) ->
                    FilterChip(selected = cat == v, onClick = { vm.searchCat.value = v }, label = { Text(l) })
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "ทุกช่วงเวลา", 1 to "วันนี้", 7 to "7 วัน", 30 to "30 วัน").forEach { (v, l) ->
                    FilterChip(selected = days == v, onClick = { vm.searchDays.value = v }, label = { Text(l) })
                }
            }
        }
        if (!active) {
            item {
                Text(
                    "พิมพ์ชื่อคน (เช่น สมชาย) ชื่อแอป (เช่น LINE) หรือคำสำคัญ (เช่น ประชุม) ใช้ได้สูงสุด 3 คำ โดยต้องพบครบทุกคำ " +
                        "หรือเลือกประเภท/ช่วงเวลาเพื่อดูรายการ เช่น \"งาน/กำหนดการ\" หรือ \"ด่วน\"",
                    color = Muted, fontSize = 13.sp
                )
            }
            return@Page
        }
        item {
            Text("พบ ${msgs.size} ข้อความ • ${sums.size} สรุป • ${rems.size} Reminder", color = Muted, fontSize = 12.sp)
        }
        if (msgs.isEmpty() && sums.isEmpty() && rems.isEmpty()) {
            item {
                Text(
                    "ไม่พบผลลัพธ์ — ข้อความดิบที่เก่ากว่าเวลาเก็บข้อมูลที่ตั้งไว้ถูกลบเนื้อหาแล้ว (ยังค้นจากสรุปได้ประมาณ 30 วัน)",
                    color = Muted, fontSize = 13.sp
                )
            }
        }
        if (msgs.isNotEmpty()) {
            item { Text("ข้อความ", fontWeight = FontWeight.SemiBold) }
            items(msgs, key = { "m${it.id}" }) { m ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.appLabel, color = Purple, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Spacer(Modifier.width(8.dp))
                        Pill(catLabel(m.category), catColor(m.category))
                        Spacer(Modifier.weight(1f))
                        Text(fmtTime(m.postTime), color = Muted, fontSize = 11.sp)
                    }
                    Text(m.sender.ifBlank { "-" }, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(m.text.ifBlank { "(เนื้อหาถูกลบตามระยะเวลาเก็บข้อมูล)" }, fontSize = 13.sp, color = if (m.text.isBlank()) Muted else Color.Unspecified, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    if (m.reason.isNotBlank()) Text("เหตุผล: ${m.reason}", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    if (m.text.isNotBlank()) {
                        TextButton(onClick = { clipboard.setText(AnnotatedString(m.text)) }) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("คัดลอก", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        if (sums.isNotEmpty()) {
            item { Text("สรุปจาก AI", fontWeight = FontWeight.SemiBold) }
            items(sums, key = { "s${it.id}" }) { SummaryCard(it, null, null) }
        }
        if (rems.isNotEmpty()) {
            item { Text("Reminder / กำหนดการ", fontWeight = FontWeight.SemiBold) }
            items(rems, key = { "r${it.id}" }) { r ->
                GlassCard(Modifier.fillMaxWidth(), onClick = { go("reminders") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Alarm, null, tint = Blue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.title, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(fmtDue(r.dueAt) + if (r.appLabel.isNotBlank()) " • ${r.appLabel}" else "", color = Muted, fontSize = 12.sp)
                        }
                        Pill(when (r.status) { RStatus.DONE -> "เสร็จแล้ว"; RStatus.ACTIVE -> "ตั้งเตือนแล้ว"; else -> "รอยืนยัน" },
                            when (r.status) { RStatus.DONE -> Ok; RStatus.ACTIVE -> Blue; else -> Warn }, dot = false)
                    }
                }
            }
        }
    }
}
