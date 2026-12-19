package com.aismart.summarypro.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.app.NotificationManager
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import com.aismart.summarypro.App
import com.aismart.summarypro.MainViewModel
import com.aismart.summarypro.PopupController
import com.aismart.summarypro.data.K
import com.aismart.summarypro.data.SummaryEntity
import com.aismart.summarypro.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ====================================================================== แท็บ "ธีม" (V2.7 หัวข้อ 5)

private class NameAction(val kind: Int, val id: String?)   // 0 สร้างใหม่, 1 บันทึกเป็นธีมใหม่, 2 เปลี่ยนชื่อ

@Composable
private fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = t, onValueChange = { t = it.take(40) }, singleLine = true, label = { Text("ชื่อธีม") }) },
        confirmButton = { TextButton(onClick = { onOk(t) }, enabled = t.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ยกเลิก") } }
    )
}

@Composable
internal fun ThemesTab(st: StudioState, dirty: Boolean, onExport: (String) -> Unit, onImport: () -> Unit) {
    val ctx = LocalContext.current
    val themes = ThemeLibrary.items
    val active = ThemeLibrary.activeId
    var nameAction by remember { mutableStateOf<NameAction?>(null) }
    var pendingSwitch by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show()
    fun limit() = toast("มีธีมครบ ${ThemeLibrary.MAX_THEMES} ชุดแล้ว ลบธีมที่ไม่ใช้ก่อน")

    fun requestSwitch(id: String) {
        if (id == ThemeLibrary.activeId) return
        if (dirty) pendingSwitch = id else ThemeRuntime.activate(id)
    }

    nameAction?.let { a ->
        val ini = when (a.kind) { 2 -> ThemeLibrary.get(a.id ?: "")?.name ?: ""; 1 -> st.draft.name + " 2"; else -> "ธีมใหม่" }
        NameDialog(
            title = when (a.kind) { 2 -> "ตั้งชื่อธีม"; 1 -> "บันทึกเป็นธีมใหม่"; else -> "สร้างธีมใหม่" },
            initial = ini, confirm = if (a.kind == 2) "ตกลง" else "สร้าง",
            onDismiss = { nameAction = null },
            onOk = { name ->
                nameAction = null
                when (a.kind) {
                    2 -> a.id?.let { id -> if (id == ThemeLibrary.activeId) ThemeRuntime.renameActive(name) else ThemeLibrary.rename(id, name) }
                    1 -> {
                        val id = ThemeLibrary.create(name, st.draft)
                        if (id == null) limit() else { ThemeRuntime.activate(id); toast("บันทึกเป็นธีมใหม่แล้ว") }
                    }
                    else -> {
                        val id = ThemeLibrary.create(name)
                        if (id == null) limit() else requestSwitch(id)
                    }
                }
            }
        )
    }

    pendingSwitch?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSwitch = null },
            title = { Text("มีการเปลี่ยนแปลงที่ยังไม่บันทึก") },
            text = { Text("ต้องการบันทึกธีมปัจจุบันก่อนสลับหรือไม่") },
            confirmButton = {
                TextButton(onClick = { ThemeRuntime.commit(st.draft); ThemeRuntime.activate(target); pendingSwitch = null }) { Text("บันทึกแล้วสลับ") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { pendingSwitch = null }) { Text("ยกเลิก") }
                    TextButton(onClick = { ThemeRuntime.activate(target); pendingSwitch = null }) { Text("ทิ้งแล้วสลับ", color = Danger) }
                }
            }
        )
    }

    pendingDelete?.let { id ->
        val nm = ThemeLibrary.get(id)?.name ?: ""
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("ลบธีม \"$nm\" ?") },
            text = { Text("ลบแล้วกู้คืนไม่ได้ (รูปที่ธีมอื่นไม่ได้ใช้จะถูกลบด้วย)") },
            confirmButton = {
                TextButton(onClick = {
                    val wasActive = id == ThemeLibrary.activeId
                    val next = ThemeLibrary.delete(id)
                    if (wasActive) ThemeRuntime.activate(next)
                    ImageStore.gc(ThemeLibrary.referencedImages() + st.referencedImages())
                    pendingDelete = null
                }) { Text("ลบ", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("ยกเลิก") } }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("ธีมของฉัน (${themes.size}/${ThemeLibrary.MAX_THEMES})", fontWeight = FontWeight.SemiBold)
            Text(
                "ธีมแต่ละชุดเก็บสี รูปภาพและค่าที่ปรับ ฟอนต์ รูปทรง Animation และหน้าตาการแจ้งเตือนทั้งหมด สลับได้ทันที",
                color = Muted, fontSize = 12.sp
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("สร้างใหม่", { nameAction = NameAction(0, null) }, Modifier.weight(1f), Icons.Outlined.Add)
                PButton("บันทึกเป็นชุดใหม่", { nameAction = NameAction(1, null) }, Modifier.weight(1f), Icons.Outlined.SaveAs, filled = false)
            }
            Spacer(Modifier.height(8.dp))
            PButton("นำเข้าธีมจากไฟล์", onImport, Modifier.fillMaxWidth(), Icons.Outlined.FileOpen, filled = false)
        }
        themes.forEach { t ->
            val isActive = t.id == active
            val shape = RoundedCornerShape(10.dp)
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(shape).background(Color(t.bg)).border(1.dp, OutlineC, shape), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(16.dp).clip(CircleShape).background(Color(t.primary)))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (isActive) st.draft.name else t.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            (if (t.hasImage) "มีรูปภาพ" else "สีล้วน") + if (isActive && dirty) " • มีการแก้ไขที่ยังไม่บันทึก" else "",
                            color = if (isActive && dirty) Warn else Muted, fontSize = 11.sp
                        )
                    }
                    if (isActive) Pill("ใช้งานอยู่", Ok) else PButton("ใช้ธีมนี้", { requestSwitch(t.id) })
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { nameAction = NameAction(2, t.id) }, label = { Text("เปลี่ยนชื่อ") }, leadingIcon = { Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp)) })
                    AssistChip(onClick = {
                        val id = ThemeLibrary.duplicate(t.id, if (isActive) st.draft else null)
                        if (id == null) limit() else toast("คัดลอกธีมแล้ว")
                    }, label = { Text("คัดลอก") }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp)) })
                    AssistChip(onClick = { onExport(t.id) }, label = { Text("ส่งออก") }, leadingIcon = { Icon(Icons.Outlined.IosShare, null, Modifier.size(16.dp)) })
                    if (themes.size > 1) AssistChip(onClick = { pendingDelete = t.id }, label = { Text("ลบ", color = Danger) }, leadingIcon = { Icon(Icons.Outlined.Delete, null, Modifier.size(16.dp), tint = Danger) })
                }
            }
        }
    }
}

// ====================================================================== แท็บ "แจ้งเตือน" (V2.7 หัวข้อ 6)

private fun sampleSummaries(): List<SummaryEntity> {
    val now = System.currentTimeMillis()
    return listOf(
        SummaryEntity(
            id = -1, createdAt = now, pkg = "sample", appLabel = "ตัวอย่าง",
            text = "นี่คือข้อความตัวอย่างสำหรับดูหน้าตา — เมื่อมีข้อความจริง สรุปจาก AI จะแสดงที่นี่",
            importance = 1, tasksJson = "[]", repliesJson = "[\"รับทราบครับ\"]", translation = "", messageCount = 3
        ),
        SummaryEntity(
            id = -2, createdAt = now, pkg = "sample", appLabel = "ตัวอย่าง",
            text = "ตัวอย่างข้อความด่วน", importance = 2, tasksJson = "[]", repliesJson = "[]", translation = "", messageCount = 1
        )
    )
}

private fun importanceName(i: Int) = when (i) {
    NotificationManager.IMPORTANCE_NONE -> "ปิดอยู่"
    NotificationManager.IMPORTANCE_MIN -> "ต่ำสุด"
    NotificationManager.IMPORTANCE_LOW -> "ต่ำ"
    NotificationManager.IMPORTANCE_DEFAULT -> "ปกติ"
    NotificationManager.IMPORTANCE_HIGH, 5 -> "สูง"
    else -> "ไม่ทราบ"
}

@Composable
internal fun NotifTab(vm: MainViewModel, st: StudioState, onEdit: (ImageSlot) -> Unit, onPick: (ImageSlot) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val d = st.draft
    val n = d.notif
    fun nEdit(key: String? = null, f: (NotifStyle) -> NotifStyle) = st.edit(key) { it.copy(notif = f(it.notif)) }

    val settings by vm.settings.collectAsStateWithLifecycle()
    val overlay by vm.overlayGranted.collectAsStateWithLifecycle()
    val real by vm.latest.collectAsStateWithLifecycle()
    val usingSample = real.isNullOrEmpty()
    val sample = remember { sampleSummaries() }
    val items = if (usingSample) sample else real!!

    val tick = ThemeRuntime.resumeTick
    val notifOk = remember(tick) { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    val channelImp = remember(tick) {
        try { ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(App.CHANNEL_SUMMARY)?.importance ?: -1 } catch (e: Exception) { -1 }
    }
    fun openSettings(i: Intent) { try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { } }

    var openColor by rememberSaveable { mutableStateOf<String?>(null) }
    var mini by remember { mutableStateOf(false) }
    var replay by remember { mutableIntStateOf(0) }
    val vis = remember { MutableTransitionState(false).apply { targetState = true } }
    LaunchedEffect(replay, n.anim) {
        vis.targetState = false
        delay(Motion.ms(260).toLong() + 40L)
        vis.targetState = true
    }
    var hSel by remember { mutableIntStateOf(1) }
    var vSel by remember { mutableIntStateOf(0) }

    val screenW = LocalConfiguration.current.screenWidthDp
    val prefW = settings?.let { if (it.popupWidth > 0) it.popupWidth else PopupController.presetWidthDp(it.popupSize) } ?: 320
    val previewW = prefW.coerceAtMost(screenW - 64).coerceAtLeast(240)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // ---- Live Preview ----
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Live Preview", fontWeight = FontWeight.SemiBold)
            Text(
                (if (usingSample) "ใช้ข้อความตัวอย่าง (ยังไม่มีสรุปจริง)" else "ใช้สรุปล่าสุดของคุณ (แสดงในเครื่องนี้เท่านั้น)") +
                    " • ลากส่วนเนื้อหาไปข้าง = ปิด • ปุ่ม \"—\" = Mini",
                color = Muted, fontSize = 12.sp
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF3A4A66), Color(0xFF1B2335))))
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                PopupContent(
                    items = items, widthDp = previewW, heightDp = 170, mini = mini, vis = vis,
                    onClose = { replay++ }, onOpen = {}, onPin = {}, onToggleMini = { mini = !mini }, onRemoved = {}
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("เล่น Animation", { replay++ }, Modifier.weight(1f), Icons.Outlined.PlayArrow, filled = false)
                PButton("ทดลอง Popup จริง", { vm.previewPopup() }, Modifier.weight(1f), Icons.Outlined.Visibility, enabled = overlay)
            }
            Spacer(Modifier.height(8.dp))
            PButton("ส่งการแจ้งเตือนทดลอง (ของระบบ)", {
                if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
                    Toast.makeText(ctx, "ยังไม่ได้อนุญาตการแจ้งเตือนของแอปนี้", Toast.LENGTH_SHORT).show()
                } else {
                    val list = items
                    val app = ctx.applicationContext
                    scope.launch(Dispatchers.IO) { PopupController.postNotification(app, list, false, 1002) }
                    Toast.makeText(ctx, "ส่งแล้ว ดูที่แถบแจ้งเตือน", Toast.LENGTH_SHORT).show()
                }
            }, Modifier.fillMaxWidth(), Icons.Outlined.NotificationsActive, filled = false)
        }

        // ---- สถานะระบบ ----
        GlassCard(Modifier.fillMaxWidth()) {
            Text("สถานะและสิทธิ์ของระบบ", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                if (overlay) "โหมดตอนนี้: Popup ลอยทับแอปอื่น (ใช้หน้าตาด้านล่างเต็มรูปแบบ)"
                else "โหมดตอนนี้: การแจ้งเตือนของระบบ (ยังไม่ได้อนุญาต \"แสดงทับแอปอื่น\")",
                fontSize = 13.sp
            )
            Text(
                "การแจ้งเตือนของแอป: " + (if (notifOk) "อนุญาต" else "ปิดอยู่") +
                    " • ช่อง \"สรุปข้อความ\": " + (if (channelImp < 0) "ไม่พบ" else importanceName(channelImp)),
                color = if (notifOk) Muted else Warn, fontSize = 12.sp
            )
            Text(
                "เสียง การสั่น และความสำคัญของการแจ้งเตือนระบบ ผู้ใช้ควบคุมในตั้งค่าของ Android — แอปปรับแทนไม่ได้",
                color = Muted, fontSize = 11.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("ตั้งค่าแจ้งเตือนแอป", {
                    openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                }, Modifier.weight(1f), filled = false)
                PButton("ตั้งค่าช่อง", {
                    openSettings(
                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, App.CHANNEL_SUMMARY)
                    )
                }, Modifier.weight(1f), filled = false)
            }
            if (!overlay) {
                Spacer(Modifier.height(8.dp))
                PButton("อนุญาตแสดงทับแอปอื่น", { openOverlaySettings(ctx) }, Modifier.fillMaxWidth(), filled = false)
            }
            Spacer(Modifier.height(8.dp))
            ToggleRow(
                "ใช้หน้าตานี้กับการแจ้งเตือนของระบบด้วย",
                "รูปพื้นหลัง สี ไอคอน และขนาดตัวอักษร (บางยี่ห้อ/Android อาจแสดงต่างไปหรือไม่รองรับ ระบบจะตกกลับเป็นแบบมาตรฐาน)",
                n.systemCustom
            ) { v -> nEdit { it.copy(systemCustom = v) } }
        }

        // ---- รูปพื้นหลัง + ไอคอน ----
        GlassCard(Modifier.fillMaxWidth()) {
            Text("รูปภาพ", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            val bgSpec = d.images[ImageSlot.POPUP_BG.key]
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (bgSpec == null) PButton("เลือกรูปพื้นหลัง", { onPick(ImageSlot.POPUP_BG) }, Modifier.weight(1f), Icons.Outlined.AddPhotoAlternate)
                else {
                    PButton("ปรับรูปพื้นหลัง", { onEdit(ImageSlot.POPUP_BG) }, Modifier.weight(1f), Icons.Outlined.Tune)
                    PButton("ลบ", { st.edit { it.withImage(ImageSlot.POPUP_BG, null) } }, filled = false, danger = true, icon = Icons.Outlined.Delete)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("ไอคอนหัว Popup / การแจ้งเตือน", fontWeight = FontWeight.Medium)
            ChipRow(NOTIF_ICON_NAMES, n.iconStyle, { v -> nEdit { it.copy(iconStyle = v) } })
            val iconSlot = when (n.iconStyle) { 1 -> ImageSlot.PROFILE; 2 -> ImageSlot.ICON_DECOR; else -> null }
            if (iconSlot != null) {
                Spacer(Modifier.height(6.dp))
                if (d.images[iconSlot.key] == null) {
                    PButton("เลือกรูป: ${iconSlot.label}", { onPick(iconSlot) }, Modifier.fillMaxWidth(), Icons.Outlined.AddPhotoAlternate, filled = false)
                } else {
                    PButton("ปรับรูป: ${iconSlot.label}", { onEdit(iconSlot) }, Modifier.fillMaxWidth(), Icons.Outlined.Tune, filled = false)
                }
            }
        }

        // ---- สี ----
        GlassCard(Modifier.fillMaxWidth()) {
            ToggleRow("ใช้สีแยกจากธีมแอป", "ปิด = ใช้สีของธีม", n.ownColors) { v -> nEdit { it.copy(ownColors = v) } }
            if (n.ownColors) {
                listOf(
                    Triple("bg", "สีพื้นหลัง", n.bgColor), Triple("tx", "สีตัวอักษร", n.textColor), Triple("ac", "สีเน้น / ปุ่ม", n.accentColor)
                ).forEach { (k, label, c) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { openColor = if (openColor == k) null else k }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(26.dp).clip(CircleShape).background(Color(c)).border(1.dp, OutlineC, CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Text(label, Modifier.weight(1f))
                    }
                    if (openColor == k) ColorEditor(c, { v ->
                        val o = v or (0xFF shl 24)
                        nEdit("n_$k") { s -> when (k) { "bg" -> s.copy(bgColor = o); "tx" -> s.copy(textColor = o); else -> s.copy(accentColor = o) } }
                    }, { st.endGesture() }, withAlpha = false)
                }
            }
            Spacer(Modifier.height(4.dp))
            FSlider("ความโปร่งใสพื้นหลัง Popup", n.bgAlpha, 0.3f..1f, { "${(it * 100).toInt()}%" }, { v -> nEdit("nba") { it.copy(bgAlpha = v) } }, { st.endGesture() })
        }

        // ---- รูปแบบ ----
        GlassCard(Modifier.fillMaxWidth()) {
            FSlider("มุมโค้ง Popup", n.radius.toFloat(), 0f..40f, { "${it.toInt()} dp" }, { v -> nEdit("nr") { it.copy(radius = v.toInt()) } }, { st.endGesture() })
            FSlider("ความหนาเส้นขอบ", n.borderWidth, 0f..4f, { "%.1f dp".format(it) }, { v -> nEdit("nbw") { it.copy(borderWidth = v) } }, { st.endGesture() })
            FSlider("ขนาดตัวอักษร Popup/แจ้งเตือน", n.textScale, 0.8f..1.4f, { "${(it * 100).toInt()}%" }, { v -> nEdit("nts") { it.copy(textScale = v) } }, { st.endGesture() })
            Text("รูปแบบ Font ใช้ตามธีม (แท็บ \"ตัวอักษร\")", color = Muted, fontSize = 12.sp)
        }

        // ---- Animation ----
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Animation ตอนแสดง Popup", fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            ChipRow(NOTIF_ANIM_NAMES, n.anim, { v -> nEdit { it.copy(anim = v) } })
            Text("ความเร็ว/การปิด Animation ใช้ค่าจากแท็บ \"Animation\" (ปิดอัตโนมัติเมื่อประหยัดพลังงาน)", color = Muted, fontSize = 12.sp)
        }

        // ---- ขนาดและตำแหน่ง (ตั้งค่าเครื่อง ไม่ผูกกับธีม) ----
        GlassCard(Modifier.fillMaxWidth()) {
            Text("ขนาดและตำแหน่ง", fontWeight = FontWeight.Medium)
            Text("เป็นค่าของเครื่องนี้ ไม่ติดไปกับธีม • ลากส่วนหัว/มุมของ Popup จริงเพื่อปรับละเอียดได้", color = Muted, fontSize = 12.sp)
            val s = settings
            if (s != null) {
                SliderRow("ความกว้าง", if (s.popupWidth > 0) s.popupWidth else PopupController.presetWidthDp(s.popupSize), 240..480, "dp") { vm.put(K.popupWidth, it) }
                SliderRow("ความสูงสูงสุดของรายการ", s.popupHeight, 160..520, "dp") { vm.put(K.popupHeight, it) }
            }
            Text("ตำแหน่งแนวนอน", fontWeight = FontWeight.Medium)
            ChipRow(listOf("ซ้าย", "กลาง", "ขวา"), hSel, { v ->
                hSel = v
                scope.launch { PopupController.setAnchor(ctx, hSel, vSel) }
            })
            Spacer(Modifier.height(6.dp))
            Text("ตำแหน่งแนวตั้ง", fontWeight = FontWeight.Medium)
            ChipRow(listOf("บน", "กลาง", "ล่าง"), vSel, { v ->
                vSel = v
                scope.launch { PopupController.setAnchor(ctx, hSel, vSel) }
            })
            Text("ตำแหน่งแบบประมาณ — มีผลเมื่อ Popup แสดงครั้งถัดไป", color = Muted, fontSize = 11.sp)
        }

        PButton("รีเซ็ตการตั้งค่าแจ้งเตือนทั้งหมด", { nEdit { NotifStyle() } }, Modifier.fillMaxWidth(), Icons.Outlined.RestartAlt, filled = false, danger = true)
    }
}
