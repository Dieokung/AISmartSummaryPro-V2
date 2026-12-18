package com.aismart.summarypro.ui

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Minimize
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aismart.summarypro.data.SummaryEntity
import com.aismart.summarypro.data.parseStrings
import kotlin.math.abs

fun importanceColor(i: Int) = when (i) { 2 -> Danger; 1 -> Warn; else -> Muted }
fun importanceLabel(i: Int) = when (i) { 2 -> "ด่วน"; 1 -> "สำคัญ"; else -> "ปกติ" }

private val PopupBg = Color(0xE6120E1E)

/**
 * Smart Popup 2.0
 * - ลากส่วนหัว = ย้ายตำแหน่ง, ลากมุมล่างขวา = ปรับขนาด (จัดการที่ DragFrame ใน PopupController)
 * - ปุ่ม "—" = ย่อเป็น Mini Popup (แตะเพื่อขยาย, ลากย้ายได้)
 * - ปัดเนื้อหาไปซ้าย/ขวา = ซ่อน
 * - แตะรายการ = ดูเต็ม + คำตอบที่ AI แนะนำ (แตะเพื่อคัดลอก); ไอคอนคัดลอก = คัดลอกข้อความสรุป
 */
@Composable
fun PopupContent(
    items: List<SummaryEntity>,
    widthDp: Int,
    heightDp: Int,
    mini: Boolean,
    vis: MutableTransitionState<Boolean>,
    onClose: () -> Unit,
    onOpen: () -> Unit,
    onPin: (Long) -> Unit,
    onToggleMini: () -> Unit,
    onRemoved: () -> Unit
) {
    LaunchedEffect(vis.currentState, vis.targetState) {
        if (!vis.targetState && !vis.currentState) onRemoved()
    }
    AnimatedVisibility(
        visibleState = vis,
        enter = fadeIn(tween(200)) + scaleIn(tween(220), initialScale = 0.92f) + slideInVertically(tween(220)) { -it / 8 },
        exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.95f)
    ) {
        AnimatedContent(
            targetState = mini,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "popupMode"
        ) { isMini ->
            if (isMini) MiniPill(items, onToggleMini)
            else FullPopup(items, widthDp, heightDp, vis.targetState, onClose, onOpen, onPin, onToggleMini)
        }
    }
}

@Composable
private fun MiniPill(items: List<SummaryEntity>, onExpand: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val count = items.sumOf { it.messageCount }
    val top = items.maxOfOrNull { it.importance } ?: 0
    Row(
        Modifier.clip(shape).background(PopupBg).border(1.dp, Purple.copy(alpha = 0.45f), shape)
            .clickable(onClick = onExpand).padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Purple, Blue))),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Outlined.AutoAwesome, "ขยาย Popup", tint = Color.White, modifier = Modifier.size(16.dp)) }
        Spacer(Modifier.width(8.dp))
        Text(if (count == 0) "AI" else "$count", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
        if (top >= 1) {
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(8.dp).clip(CircleShape).background(importanceColor(top)))
        }
    }
}

@Composable
private fun FullPopup(
    items: List<SummaryEntity>,
    widthDp: Int,
    heightDp: Int,
    visible: Boolean,
    onClose: () -> Unit,
    onOpen: () -> Unit,
    onPin: (Long) -> Unit,
    onToggleMini: () -> Unit
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    fun copy(text: String, what: String) {
        clipboard.setText(AnnotatedString(text))
        Toast.makeText(ctx, "คัดลอก$what แล้ว", Toast.LENGTH_SHORT).show()
    }

    var expandedId by remember { mutableStateOf<Long?>(null) }

    // ปัดซ้าย/ขวาเพื่อซ่อน (เฉพาะส่วนเนื้อหา; ส่วนหัวใช้ลากย้ายหน้าต่าง)
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val threshold = with(density) { 110.dp.toPx() }
    val offPx = with(density) { (widthDp + 40).dp.toPx() }
    // ถ้า Popup ถูกเรียกแสดงอีกครั้งระหว่างกำลังซ่อน ให้กลับมาอยู่ตำแหน่งปกติ
    LaunchedEffect(visible) { if (visible) { gone = false; dragX = 0f } }
    val shown by animateFloatAsState(
        targetValue = if (dragging || gone) dragX else 0f,
        animationSpec = if (dragging) snap() else tween(180),
        label = "swipe"
    )

    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.width(widthDp.dp)
            .clip(shape)
            .background(PopupBg)
            .background(Brush.verticalGradient(listOf(Color(0x1AFFFFFF), Color(0x05FFFFFF))))
            .border(1.dp, Purple.copy(alpha = 0.45f), shape)
            .padding(14.dp)
    ) {
        // ---- ส่วนหัว (ลากเพื่อย้าย) ----
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Purple, Blue))),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Outlined.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("AI Smart Summary", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                Text(
                    if (items.isEmpty()) "ยังไม่มีสรุปใหม่" else "${items.sumOf { it.messageCount }} ข้อความ • ${items.size} สรุป",
                    fontSize = 11.sp, color = Muted
                )
            }
            IconButton(onClick = onToggleMini, Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Minimize, "ย่อเป็น Mini Popup", tint = TextMain)
            }
            IconButton(onClick = onClose, Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Close, "ปิด", tint = TextMain)
            }
        }

        // ---- เนื้อหา (ปัดเพื่อซ่อน) ----
        Column(
            Modifier
                .graphicsLayer {
                    translationX = shown
                    alpha = (1f - abs(shown) / (threshold * 4f)).coerceIn(0.2f, 1f)
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = {
                            dragging = false
                            if (abs(dragX) > threshold) {
                                dragX = if (dragX > 0) offPx else -offPx
                                gone = true
                                onClose()
                            } else dragX = 0f
                        },
                        onDragCancel = { dragging = false; dragX = 0f },
                        onHorizontalDrag = { change, amount -> change.consume(); dragX += amount }
                    )
                }
        ) {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.heightIn(max = heightDp.dp).verticalScroll(rememberScrollState())) {
                if (items.isEmpty()) {
                    Text("เมื่อมีข้อความใหม่จากแอปที่เลือก สรุปจะแสดงที่นี่", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                }
                val sorted = items.sortedWith(compareByDescending<SummaryEntity> { it.pinned }.thenByDescending { it.importance })
                sorted.groupBy { it.appLabel }.forEach { (app, list) ->
                    Row(Modifier.padding(top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(app, fontSize = 12.sp, color = Purple, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text("${list.sumOf { it.messageCount }} ข้อความ", fontSize = 11.sp, color = Muted)
                    }
                    list.forEach { it ->
                        val open = expandedId == it.id
                        val replies = remember(it.repliesJson) { parseStrings(it.repliesJson) }
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable { expandedId = if (open) null else it.id }
                                .padding(vertical = 3.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                Box(Modifier.padding(top = 6.dp).size(7.dp).clip(CircleShape).background(importanceColor(it.importance)))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    it.text, fontSize = 13.sp, color = TextMain, modifier = Modifier.weight(1f),
                                    maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis
                                )
                                IconButton(onClick = { copy(it.text, "ข้อความ") }, Modifier.size(30.dp)) {
                                    Icon(Icons.Outlined.ContentCopy, "คัดลอกข้อความ", tint = Muted, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onPin(it.id) }, Modifier.size(30.dp)) {
                                    Icon(
                                        if (it.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, "ปักหมุด",
                                        tint = if (it.pinned) Purple else Muted, modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            AnimatedVisibility(open) {
                                Column(Modifier.padding(start = 15.dp, top = 4.dp)) {
                                    if (replies.isEmpty()) {
                                        Text("ไม่มีคำตอบที่ AI แนะนำ (ปิดไว้ในตั้งค่า AI)", color = Muted, fontSize = 11.sp)
                                    } else {
                                        Text("คำตอบที่ AI แนะนำ (แตะเพื่อคัดลอก)", color = Muted, fontSize = 11.sp)
                                        replies.forEach { r ->
                                            Row(
                                                Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                                    .background(Purple.copy(alpha = 0.16f))
                                                    .clickable { copy(r, "คำตอบ AI") }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(r, fontSize = 12.sp, color = TextMain, modifier = Modifier.weight(1f))
                                                Icon(Icons.Outlined.ContentCopy, null, tint = Purple, modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // ปุ่มล่าง + มุมจับปรับขนาด (ขนาดตรงกับโซนที่ DragFrame ตรวจจับ)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PButton("ดูรายละเอียด", onOpen, Modifier.weight(1f), icon = Icons.Outlined.OpenInNew)
                Box(Modifier.size(40.dp), contentAlignment = Alignment.BottomEnd) {
                    Icon(Icons.Outlined.OpenInFull, "ลากเพื่อปรับขนาด", tint = Muted, modifier = Modifier.size(16.dp).rotate(90f))
                }
            }
        }
    }
}
