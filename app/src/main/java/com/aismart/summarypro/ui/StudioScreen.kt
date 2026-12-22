package com.aismart.summarypro.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AColor
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aismart.summarypro.MainViewModel
import com.aismart.summarypro.theme.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val TAB_NAMES = listOf("ธีม", "สี", "รูปภาพ", "รูปทรง", "ตัวอักษร", "Animation", "แจ้งเตือน")
const val STUDIO_TAB_NOTIF = 6

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/**
 * Customization Studio (V2.7 หัวข้อ 4)
 * ทุกการแก้ไขจะ "พรีวิวสด" กับทั้งแอปทันที (ThemeRuntime.preview) แต่ยังไม่บันทึกลงเครื่องจนกด "บันทึก"
 * กลับโดยไม่บันทึก = ย้อนเป็นธีมที่บันทึกไว้
 */
@Composable
fun StudioScreen(vm: MainViewModel, back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = remember { ThemeRuntime.studio ?: StudioState(ThemeRuntime.saved).also { ThemeRuntime.studio = it } }
    var tab by rememberSaveable { mutableIntStateOf(ThemeRuntime.pendingStudioTab ?: 0) }
    LaunchedEffect(Unit) { ThemeRuntime.pendingStudioTab = null }

    // ออกจาก Studio ด้วยทางอื่นที่ไม่ใช่ปุ่มกลับ (เช่นเปิดจากการแจ้งเตือน) → ไม่ให้พรีวิวที่ยังไม่บันทึกค้างทั้งแอป
    // (การหมุนจอไม่นับ: ต้องเก็บร่างไว้)
    DisposableEffect(Unit) {
        onDispose {
            if (ctx.findActivity()?.isChangingConfigurations != true && ThemeRuntime.studio != null) {
                ThemeRuntime.revert()
                ThemeRuntime.studio = null
            }
        }
    }
    var editSlotKey by rememberSaveable { mutableStateOf<String?>(null) }
    var pickKey by rememberSaveable { mutableStateOf<String?>(null) }
    var showLeave by remember { mutableStateOf(false) }
    val dirty = st.draft != ThemeRuntime.saved
    val editSlot = ImageSlot.values().firstOrNull { it.key == editSlotKey }

    fun leave(discard: Boolean) {
        if (discard) ThemeRuntime.revert()
        ThemeRuntime.studio = null
        // เก็บกวาดรูปที่ไม่มีธีมไหนใช้แล้ว (รวมรูปที่เพิ่งเลือกแล้วทิ้ง)
        ImageStore.gc(ThemeLibrary.referencedImages())
        back()
    }

    fun save() {
        val d = st.draft
        ThemeRuntime.commit(d)
        // รูปของธีมอื่นและรูปที่ Undo/Redo ยังย้อนกลับไปใช้ได้ต้องไม่ถูกลบ
        ImageStore.gc(ThemeLibrary.referencedImages() + st.referencedImages())
        Toast.makeText(ctx, "บันทึกธีม \"${d.name}\" แล้ว", Toast.LENGTH_SHORT).show()
    }

    // ส่งออก/นำเข้าธีม (Storage Access Framework — ผู้ใช้เลือกที่เก็บไฟล์เอง ไม่ต้องขอสิทธิ์ไฟล์)
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val id = exportId; exportId = null
        val cfg = if (id == null) null else if (id == ThemeLibrary.activeId) st.draft else ThemeLibrary.get(id)
        if (uri != null && cfg != null) scope.launch {
            val ok = ThemeLibrary.export(ctx, cfg, uri)
            Toast.makeText(ctx, if (ok) "ส่งออกธีมแล้ว" else "ส่งออกไม่สำเร็จ", Toast.LENGTH_SHORT).show()
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            when (val r = ThemeLibrary.import(ctx, uri)) {
                is ThemeImport.Ok -> Toast.makeText(
                    ctx,
                    "นำเข้าธีม \"${r.name}\" แล้ว" + if (r.droppedImages > 0) " (ข้ามรูปที่ใช้ไม่ได้ ${r.droppedImages} รูป)" else "",
                    Toast.LENGTH_LONG
                ).show()
                is ThemeImport.Fail -> Toast.makeText(ctx, r.reason, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun onPicked(uri: Uri?) {
        val slot = ImageSlot.values().firstOrNull { it.key == pickKey }
        if (uri != null && slot != null) ImageImporter.start(ctx, uri, slot, st)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { onPicked(it) }
    // ทางสำรองสำหรับเครื่องที่ Photo Picker ใช้ไม่ได้ (ไม่ต้องขอสิทธิ์ไฟล์)
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { onPicked(it) }
    fun pickFile() {
        try { filePicker.launch("image/*") }
        catch (e: Exception) { ImageImporter.fail("เครื่องนี้ไม่มีแอปสำหรับเลือกไฟล์รูป") }
    }
    fun pickPhoto() {
        try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        catch (e: Exception) { pickFile() }
    }
    fun pick(slot: ImageSlot) {
        if (ImageImporter.busy) return
        pickKey = slot.key
        pickPhoto()
    }

    ImageImporter.error?.let { reason ->
        AlertDialog(
            onDismissRequest = { ImageImporter.clearError() },
            title = { Text("นำเข้ารูปไม่สำเร็จ") },
            text = { Text(reason) },
            confirmButton = { TextButton(onClick = { ImageImporter.clearError(); pickPhoto() }) { Text("ลองใหม่") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { ImageImporter.clearError() }) { Text("ปิด") }
                    TextButton(onClick = { ImageImporter.clearError(); pickFile() }) { Text("เลือกจากไฟล์") }
                }
            }
        )
    }

    BackHandler {
        when {
            editSlot != null -> editSlotKey = null
            dirty -> showLeave = true
            else -> leave(false)
        }
    }

    if (showLeave) AlertDialog(
        onDismissRequest = { showLeave = false },
        title = { Text("มีการเปลี่ยนแปลงที่ยังไม่บันทึก") },
        text = { Text("ต้องการบันทึกธีมก่อนออกหรือไม่") },
        confirmButton = { TextButton(onClick = { save(); showLeave = false; leave(false) }) { Text("บันทึกและออก") } },
        dismissButton = {
            Row {
                TextButton(onClick = { showLeave = false }) { Text("อยู่ต่อ") }
                TextButton(onClick = { showLeave = false; leave(true) }) { Text("ทิ้ง", color = Danger) }
            }
        }
    )

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    if (editSlot != null) editSlotKey = null else if (dirty) showLeave = true else leave(false)
                }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "กลับ") }
                Column(Modifier.weight(1f)) {
                    Text("Customization Studio", fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(st.draft.name + (if (dirty) " • ยังไม่บันทึก" else "") + " • พรีวิวสดทั้งแอป", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PButton("บันทึก", onClick = { save() }, enabled = dirty)
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("Undo", { st.undo() }, Modifier.weight(1f), Icons.AutoMirrored.Outlined.Undo, filled = false, enabled = st.canUndo)
                PButton("Redo", { st.redo() }, Modifier.weight(1f), Icons.AutoMirrored.Outlined.Redo, filled = false, enabled = st.canRedo)
                PButton("Reset", { st.edit { ThemeConfig(name = it.name) } }, Modifier.weight(1f), Icons.Outlined.RestartAlt, filled = false, danger = true)
            }
        }
        if (ImageImporter.busy) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Purple, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("กำลังนำเข้ารูป…", color = Muted, fontSize = 13.sp)
            }
        }
        if (editSlot != null) {
            item { ImageEditor(editSlot, st, onPick = { pick(editSlot) }) }
        } else {
            item { MiniPreview() }
            item {
                ScrollableTabRow(
                    selectedTabIndex = tab, edgePadding = 0.dp, containerColor = Color.Transparent,
                    contentColor = Purple, divider = {}
                ) {
                    TAB_NAMES.forEachIndexed { i, n ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(n, maxLines = 1) },
                            selectedContentColor = Purple, unselectedContentColor = Muted)
                    }
                }
            }
            item {
                when (tab) {
                    0 -> ThemesTab(
                        st, dirty,
                        onExport = { id -> exportId = id; exporter.launch("aismart_theme_${System.currentTimeMillis() / 1000}.zip") },
                        onImport = { importer.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
                    )
                    1 -> ColorsTab(st)
                    2 -> ImagesTab(st, onEdit = { editSlotKey = it.key }, onPick = { pick(it) })
                    3 -> ShapeTab(st)
                    4 -> TextTab(st)
                    5 -> AnimTab(st)
                    else -> NotifTab(vm, st, onEdit = { editSlotKey = it.key }, onPick = { pick(it) })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ preview
@Composable
private fun MiniPreview() {
    GlassCard(Modifier.fillMaxWidth()) {
        Text("ตัวอย่างการ์ด", fontWeight = FontWeight.SemiBold)
        Text("ข้อความรองตัวอย่าง — เปลี่ยนค่าด้านล่างแล้วดูผลได้ทันที", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PButton("ปุ่มหลัก", {}, icon = Icons.Outlined.AutoAwesome)
            PButton("ปุ่มรอง", {}, filled = false)
            Pill("สำคัญ", Warn)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("ด่วน", Danger); Pill("สำเร็จ", Ok); Pill("งาน", Blue) }
    }
}

// ------------------------------------------------------------------ small controls
@Composable
internal fun FSlider(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: (Float) -> String,
    onChange: (Float) -> Unit, onDone: () -> Unit = {}
) {
    Column {
        Row {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Text(label(value), color = Purple, fontSize = 13.sp)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange,
            onValueChangeFinished = onDone, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Purple, activeTrackColor = Purple)
        )
    }
}

@Composable
internal fun ChipRow(items: List<String>, selected: Int, onSelect: (Int) -> Unit, fonts: Boolean = false) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { i, n ->
            FilterChip(selected = selected == i, onClick = { onSelect(i) }, label = {
                Text(n, fontFamily = if (fonts) when (i) { 1 -> FontFamily.SansSerif; 2 -> FontFamily.Serif; 3 -> FontFamily.Monospace; 4 -> FontFamily.Cursive; else -> FontFamily.Default } else null)
            })
        }
    }
}

internal fun hex(c: Int) = "#%08X".format(c)
private fun parseHex(t: String): Int? {
    val h = t.trim().removePrefix("#")
    if (h.length != 6 && h.length != 8) return null
    return try {
        val v = h.toLong(16).toInt()
        if (h.length == 6) v or (0xFF shl 24) else v
    } catch (e: Exception) { null }
}

private val SWATCHES = listOf(
    0xFF8B5CF6, 0xFF3D8BFF, 0xFF2BB5E8, 0xFF4CC38A, 0xFFB7E34F, 0xFFFFB347,
    0xFFFF6B4A, 0xFFE5646E, 0xFFEC4899, 0xFFFFFFFF, 0xFF9A93B5, 0xFF000000
).map { it.toInt() }

/** เลือกสีแบบ HSV + ความโปร่งใส + Hex + สีสำเร็จรูป */
@Composable
internal fun ColorEditor(color: Int, onChange: (Int) -> Unit, onDone: () -> Unit = {}, withAlpha: Boolean = true) {
    fun toHsv(c: Int): Triple<Float, Float, Float> {
        val a = FloatArray(3); AColor.colorToHSV(c, a); return Triple(a[0], a[1], a[2])
    }
    var held by remember { mutableStateOf(toHsv(color)) }
    var lastOut by remember { mutableIntStateOf(color) }
    val hsv = if (color == lastOut) held else toHsv(color)
    val alpha = (color ushr 24) / 255f
    fun emit(h: Float, s: Float, v: Float, a: Float) {
        held = Triple(h, s, v)
        val c = AColor.HSVToColor((a * 255f).roundToInt(), floatArrayOf(h, s, v))
        lastOut = c; onChange(c)
    }
    Column {
        Box(Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(8.dp)).background(Color(color)).border(1.dp, OutlineC, RoundedCornerShape(8.dp)))
        FSlider("เฉดสี", hsv.first, 0f..360f, { "${it.toInt()}°" }, { emit(it, hsv.second, hsv.third, alpha) }, onDone)
        FSlider("ความเข้มของสี", hsv.second, 0f..1f, { "${(it * 100).toInt()}%" }, { emit(hsv.first, it, hsv.third, alpha) }, onDone)
        FSlider("ความสว่าง", hsv.third, 0f..1f, { "${(it * 100).toInt()}%" }, { emit(hsv.first, hsv.second, it, alpha) }, onDone)
        if (withAlpha) FSlider("ความโปร่งใส", alpha, 0f..1f, { "${(it * 100).toInt()}%" }, { emit(hsv.first, hsv.second, hsv.third, it) }, onDone)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SWATCHES.forEach { sw ->
                Box(Modifier.size(30.dp).clip(CircleShape).background(Color(sw)).border(1.dp, OutlineC, CircleShape)
                    .clickable { onChange(if (withAlpha) (sw and 0x00FFFFFF) or (color and (0xFF shl 24)) else sw); onDone() })
            }
        }
        var txt by remember(color) { mutableStateOf(hex(color)) }
        OutlinedTextField(
            value = txt, onValueChange = { txt = it; parseHex(it)?.let { c -> onChange(c); onDone() } },
            label = { Text("Hex (#RRGGBB หรือ #AARRGGBB)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
    }
}

// ------------------------------------------------------------------ tab: colors
@Composable
private fun ColorsTab(st: StudioState) {
    val d = st.draft
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("ชุดสีสำเร็จรูป", fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                COLOR_PRESETS.forEach { (n, map) ->
                    AssistChip(onClick = { st.edit { it.copy(colors = map) } }, label = { Text(n) },
                        leadingIcon = { Box(Modifier.size(14.dp).clip(CircleShape).background(Color(map[ColorKey.PRIMARY] ?: 0))) })
                }
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Text("สีแต่ละองค์ประกอบ", fontWeight = FontWeight.Medium)
            ColorKey.values().forEach { k ->
                val c = d.col(k)
                Row(
                    Modifier.fillMaxWidth().clickable { open = if (open == k.name) null else k.name }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(Color(c)).border(1.dp, OutlineC, CircleShape))
                    Spacer(Modifier.width(12.dp))
                    Text(k.label, Modifier.weight(1f))
                    Text(hex(c), color = Muted, fontSize = 11.sp)
                }
                AnimatedVisibility(visible = open == k.name, enter = Motion.popupEnter(), exit = Motion.popupExit()) {
                    ColorEditor(c, { v -> st.edit("c_${k.name}") { it.withColor(k, v) } }, { st.endGesture() })
                }
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            ToggleRow("พื้นหลังไล่สี (Gradient)", "ใช้เมื่อไม่มีรูปพื้นหลัง หรือรูปมีความโปร่งใส", d.bgGradient) { v -> st.edit { it.copy(bgGradient = v) } }
            if (d.bgGradient) {
                Spacer(Modifier.height(8.dp))
                ChipRow(listOf("แนวตั้ง", "เฉียง", "แนวนอน"), d.gradDir, { v -> st.edit { it.copy(gradDir = v) } })
                Spacer(Modifier.height(8.dp))
                Text("สีเริ่มต้น", fontWeight = FontWeight.Medium)
                ColorEditor(d.gradA, { v -> st.edit("gA") { it.copy(gradA = v) } }, { st.endGesture() }, withAlpha = false)
                Spacer(Modifier.height(8.dp))
                Text("สีปลายทาง", fontWeight = FontWeight.Medium)
                ColorEditor(d.gradB, { v -> st.edit("gB") { it.copy(gradB = v) } }, { st.endGesture() }, withAlpha = false)
            }
        }
    }
}

// ------------------------------------------------------------------ tab: images
@Composable
private fun ImagesTab(st: StudioState, onEdit: (ImageSlot) -> Unit, onPick: (ImageSlot) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("เลือกรูปจากแกลเลอรี่ (ไม่ต้องขอสิทธิ์เข้าถึงไฟล์) รูปจะถูกคัดลอกย่อขนาดเก็บในแอปเท่านั้น ไม่ถูกอัปโหลด", color = Muted, fontSize = 12.sp)
        ImageSlot.values().forEach { slot ->
            val spec = st.draft.images[slot.key]
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(54.dp).clip(if (slot.round) CircleShape else RoundedCornerShape(12.dp)).background(SurfaceHi)
                            .then(if (spec != null) Modifier.slotBg(slot, 160) else Modifier),
                        contentAlignment = Alignment.Center
                    ) { if (spec == null) Icon(Icons.Outlined.Image, null, tint = Muted) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(slot.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(slot.hint, color = Muted, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (spec == null) PButton("เลือกรูป", { onPick(slot) }, Modifier.weight(1f), Icons.Outlined.AddPhotoAlternate)
                    else {
                        PButton("ปรับแต่ง", { onEdit(slot) }, Modifier.weight(1f), Icons.Outlined.Tune)
                        PButton("ลบ", { st.edit { it.withImage(slot, null) } }, filled = false, danger = true, icon = Icons.Outlined.Delete)
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageEditor(slot: ImageSlot, st: StudioState, onPick: () -> Unit) {
    val spec = st.draft.images[slot.key]
    if (spec == null) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text(slot.label, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            PButton("เลือกรูปจากแกลเลอรี่", onPick, Modifier.fillMaxWidth(), Icons.Outlined.AddPhotoAlternate)
        }
        return
    }
    val a = spec.adjust
    fun adj(key: String? = null, f: (ImageAdjust) -> ImageAdjust) = st.edit(key) { it.withAdjust(slot, f) }
    val conf = LocalConfiguration.current
    val aspect = if (slot.aspect > 0f) slot.aspect else conf.screenWidthDp.toFloat() / conf.screenHeightDp.toFloat()
    val img = rememberLoaded(spec, 720)
    val cf = remember(a.brightness, a.contrast, a.saturation, a.filter) { colorFilterFor(a) }
    val shape = if (slot.round) CircleShape else RoundedCornerShape(16.dp)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text(slot.label, fontWeight = FontWeight.SemiBold)
            Text("ลาก = เลื่อน • บีบนิ้ว = ซูม • หมุนสองนิ้ว = หมุนภาพ (กรอบคือส่วนที่จะถูกใช้จริง = Crop)", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            val boxMod = if (aspect < 1f) Modifier.fillMaxWidth(0.6f) else Modifier.fillMaxWidth()
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(
                    boxMod.aspectRatio(aspect).clip(shape).background(Color.Black).clipToBounds()
                        .pointerInput(slot.key) {
                            detectTransformGestures { _, pan, zoom, rot ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                st.edit("gesture") { c ->
                                    c.withAdjust(slot) { x ->
                                        var r = x.rotation + rot
                                        while (r > 180f) r -= 360f
                                        while (r < -180f) r += 360f
                                        x.copy(
                                            zoom = (x.zoom * zoom).coerceIn(1f, 6f), rotation = r,
                                            offX = (x.offX + pan.x / w).coerceIn(-1f, 1f),
                                            offY = (x.offY + pan.y / h).coerceIn(-1f, 1f)
                                        )
                                    }
                                }
                            }
                        }
                ) {
                    if (img != null) {
                        drawAdjusted(img, a, size.width, size.height, cf)
                        if (a.overlayAlpha > 0f) drawRect(Color(a.overlayColor).copy(alpha = a.overlayAlpha))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("เปลี่ยนรูป", onPick, Modifier.weight(1f), Icons.Outlined.Image, filled = false)
                PButton("หมุน 90°", {
                    adj { x -> var r = x.rotation + 90f; if (r > 180f) r -= 360f; x.copy(rotation = r) }
                }, Modifier.weight(1f), Icons.Outlined.RotateRight, filled = false)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("รีเซ็ตตำแหน่ง", { adj { it.copy(zoom = 1f, rotation = 0f, offX = 0f, offY = 0f) } }, Modifier.weight(1f), filled = false)
                PButton("รีเซ็ตเอฟเฟกต์", {
                    adj { it.copy(brightness = 0f, contrast = 1f, saturation = 1f, sharpen = 0f, blur = 0, opacity = 1f, filter = 0, overlayAlpha = 0f) }
                }, Modifier.weight(1f), filled = false)
            }
            Spacer(Modifier.height(8.dp))
            PButton("ลบรูปนี้", { st.edit { it.withImage(slot, null) } }, Modifier.fillMaxWidth(), Icons.Outlined.Delete, filled = false, danger = true)
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Text("ตำแหน่งและขนาด", fontWeight = FontWeight.Medium)
            FSlider("ซูม", a.zoom, 1f..6f, { "%.2f×".format(it) }, { v -> adj("zoom") { x -> x.copy(zoom = v) } }, { st.endGesture() })
            FSlider("หมุน", a.rotation, -180f..180f, { "${it.toInt()}°" }, { v -> adj("rot") { x -> x.copy(rotation = v) } }, { st.endGesture() })
            FSlider("เลื่อนแนวนอน", a.offX, -1f..1f, { "${(it * 100).toInt()}%" }, { v -> adj("ox") { x -> x.copy(offX = v) } }, { st.endGesture() })
            FSlider("เลื่อนแนวตั้ง", a.offY, -1f..1f, { "${(it * 100).toInt()}%" }, { v -> adj("oy") { x -> x.copy(offY = v) } }, { st.endGesture() })
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Text("ภาพ", fontWeight = FontWeight.Medium)
            FSlider("ความสว่าง", a.brightness, -1f..1f, { "${(it * 100).toInt()}" }, { v -> adj("br") { x -> x.copy(brightness = v) } }, { st.endGesture() })
            FSlider("คอนทราสต์", a.contrast, 0.5f..1.6f, { "%.2f".format(it) }, { v -> adj("ct") { x -> x.copy(contrast = v) } }, { st.endGesture() })
            FSlider("ความอิ่มสี", a.saturation, 0f..2f, { "%.2f".format(it) }, { v -> adj("sa") { x -> x.copy(saturation = v) } }, { st.endGesture() })
            FSlider("ความคมชัด", a.sharpen, 0f..1f, { "${(it * 100).toInt()}%" }, { v -> adj("sh") { x -> x.copy(sharpen = v) } }, { st.endGesture() })
            FSlider("Blur", a.blur.toFloat(), 0f..25f, { "${it.toInt()}" }, { v -> adj("bl") { x -> x.copy(blur = v.toInt()) } }, { st.endGesture() })
            FSlider("Opacity (ความโปร่งใสของรูป)", a.opacity, 0f..1f, { "${(it * 100).toInt()}%" }, { v -> adj("op") { x -> x.copy(opacity = v) } }, { st.endGesture() })
            Spacer(Modifier.height(4.dp))
            Text("Filter", fontWeight = FontWeight.Medium)
            ChipRow(FILTER_NAMES, a.filter, { v -> adj { x -> x.copy(filter = v) } })
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Overlay สีทับรูป", fontWeight = FontWeight.Medium)
            FSlider("ความเข้มของ Overlay", a.overlayAlpha, 0f..0.9f, { "${(it * 100).toInt()}%" }, { v -> adj("oa") { x -> x.copy(overlayAlpha = v) } }, { st.endGesture() })
            ColorEditor(a.overlayColor, { v -> adj("oc") { x -> x.copy(overlayColor = v or (0xFF shl 24)) } }, { st.endGesture() }, withAlpha = false)
        }
    }
}

// ------------------------------------------------------------------ tab: shape
@Composable
private fun ShapeTab(st: StudioState) {
    val d = st.draft
    GlassCard(Modifier.fillMaxWidth()) {
        FSlider("มุมโค้ง Card", d.cardRadius.toFloat(), 0f..40f, { "${it.toInt()} dp" }, { v -> st.edit("cr") { it.copy(cardRadius = v.toInt()) } }, { st.endGesture() })
        FSlider("มุมโค้ง Button", d.buttonRadius.toFloat(), 0f..40f, { "${it.toInt()} dp" }, { v -> st.edit("br") { it.copy(buttonRadius = v.toInt()) } }, { st.endGesture() })
        FSlider("ความหนาเส้นขอบ", d.borderWidth, 0f..4f, { "%.1f dp".format(it) }, { v -> st.edit("bw") { it.copy(borderWidth = v) } }, { st.endGesture() })
        FSlider("เงา (Shadow)", d.shadow.toFloat(), 0f..24f, { "${it.toInt()} dp" }, { v -> st.edit("sh") { it.copy(shadow = v.toInt()) } }, { st.endGesture() })
        FSlider("ความโปร่งใสของการ์ด", d.cardAlpha, 0.1f..1f, { "${(it * 100).toInt()}%" }, { v -> st.edit("ca") { it.copy(cardAlpha = v) } }, { st.endGesture() })
        FSlider("ขนาดองค์ประกอบและระยะห่างรวม", d.uiScale, 0.85f..1.2f, { "${(it * 100).toInt()}%" }, { v -> st.edit("us") { it.copy(uiScale = v) } }, { st.endGesture() })
        Spacer(Modifier.height(4.dp))
        ToggleRow("Glassmorphism", "การ์ดโปร่งแสง + เบลอพื้นหลังรูปที่อยู่ด้านหลัง (ถ้ามีรูปพื้นหลัง)", d.glass) { v -> st.edit { it.copy(glass = v) } }
    }
}

// ------------------------------------------------------------------ tab: text
@Composable
private fun TextTab(st: StudioState) {
    val d = st.draft
    GlassCard(Modifier.fillMaxWidth()) {
        Text("รูปแบบ Font (ฟอนต์ของระบบ)", fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        ChipRow(FONT_NAMES, d.fontFamily, { v -> st.edit { it.copy(fontFamily = v) } }, fonts = true)
        Spacer(Modifier.height(8.dp))
        FSlider("ขนาดตัวอักษร", d.fontScale, 0.8f..1.4f, { "${(it * 100).toInt()}%" }, { v -> st.edit("fs") { it.copy(fontScale = v) } }, { st.endGesture() })
        ToggleRow("ตัวอักษรหนาขึ้น", null, d.bold) { v -> st.edit { it.copy(bold = v) } }
        Spacer(Modifier.height(6.dp))
        Text("สีตัวอักษรเปลี่ยนที่แท็บ \"สี\" (ตัวอักษรหลัก / ตัวอักษรรอง)", color = Muted, fontSize = 12.sp)
    }
}

// ------------------------------------------------------------------ tab: animation
@Composable
private fun AnimTab(st: StudioState) {
    val a = st.draft.anim
    fun an(key: String? = null, f: (AnimConfig) -> AnimConfig) = st.edit(key) { it.copy(anim = f(it.anim)) }
    var demo by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (demo) 1f else 0.55f, Motion.spring(), label = "demoScale")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(Modifier.fillMaxWidth()) {
            ToggleRow("เปิด Animation", "ปิดเพื่อประหยัดแบตเตอรี่/ทรัพยากร — ทุกการเปลี่ยนจะเป็นแบบทันที", a.enabled) { v -> an { it.copy(enabled = v) } }
            Spacer(Modifier.height(8.dp))
            ToggleRow("ลดอัตโนมัติเมื่อประหยัดพลังงาน", "ปิด Animation เมื่อเปิดโหมดประหยัดแบตเตอรี่ หรือปิดที่ตั้งค่านักพัฒนา/การเข้าถึงของระบบ", a.autoReduce) { v -> an { it.copy(autoReduce = v) } }
            if (ThemeRuntime.powerSave || ThemeRuntime.systemAnimOff) {
                Text(if (a.autoReduce) "ตอนนี้ระบบสั่งลด Animation อยู่" else "", color = Warn, fontSize = 12.sp)
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            FSlider("ความเร็ว", a.speed, 0.5f..2f, { "%.2f×".format(it) }, { v -> an("spd") { it.copy(speed = v) } }, { st.endGesture() })
            FSlider("ความหน่วงก่อนเริ่ม (เปลี่ยนหน้า)", a.delayMs.toFloat(), 0f..300f, { "${it.toInt()} ms" }, { v -> an("dly") { it.copy(delayMs = v.toInt()) } }, { st.endGesture() })
            Spacer(Modifier.height(4.dp))
            Text("รูปแบบการเปลี่ยนหน้า", fontWeight = FontWeight.Medium)
            ChipRow(STYLE_NAMES, a.style, { v -> an { it.copy(style = v) } })
            Spacer(Modifier.height(8.dp))
            Text("ความเด้งของ Spring", fontWeight = FontWeight.Medium)
            ChipRow(SPRING_NAMES, a.spring, { v -> an { it.copy(spring = v) } })
        }
        GlassCard(Modifier.fillMaxWidth()) {
            ToggleRow("เอฟเฟกต์ตอนกดปุ่ม (Spring)", null, a.pressEffect) { v -> an { it.copy(pressEffect = v) } }
            Spacer(Modifier.height(8.dp))
            ToggleRow("Subtle Parallax", "พื้นหลังขยับเล็กน้อยตามการเลื่อนหน้า", a.parallax) { v -> an { it.copy(parallax = v) } }
            Spacer(Modifier.height(8.dp))
            ToggleRow("Blur Transition", "หน้าเบลอแล้วคมขึ้นตอนเปลี่ยนหน้า (Android 12+ ใช้ GPU มากกว่า)", a.blurTransition) { v -> an { it.copy(blurTransition = v) } }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Text("ทดลอง Animation", fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(88.dp).graphicsLayer { scaleX = sc; scaleY = sc; alpha = 0.4f + 0.6f * sc }
                        .clip(RoundedCornerShape(ThemeRuntime.cfg.cardRadius.dp)).background(Purple)
                )
                androidx.compose.animation.AnimatedVisibility(visible = demo, enter = Motion.enter(), exit = Motion.exit()) {
                    Text("Hello", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
            PButton(if (demo) "ย้อนกลับ" else "เล่น", { demo = !demo }, Modifier.fillMaxWidth(), Icons.Outlined.PlayArrow)
        }
    }
}
