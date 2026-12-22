package com.aismart.summarypro.theme

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** พื้นหลังที่ใช้อยู่ตอนนี้ (กำหนดโดย route) — การ์ดแบบ Glass ใช้อ้างอิงรูปเดียวกัน */
val LocalBgSlot = compositionLocalOf { ImageSlot.MAIN_BG }

/**
 * วาดรูปให้ "เต็มกรอบ" (cover) แล้วซูม/หมุน/เลื่อนตามค่าที่ผู้ใช้ปรับ
 * ใช้ฟังก์ชันเดียวกันทั้งตัวแก้ไข พื้นหลัง การ์ด และ Popup เพื่อให้ผลลัพธ์ตรงกันทุกที่
 * (ผู้เรียกต้อง clip กรอบเอง)
 */
fun DrawScope.drawAdjusted(
    img: ImageBitmap, a: ImageAdjust, destW: Float, destH: Float,
    cf: ColorFilter?, extraScale: Float = 1f, extraOffsetY: Float = 0f
) {
    val bw = img.width.toFloat(); val bh = img.height.toFloat()
    if (bw <= 0f || bh <= 0f || destW <= 0f || destH <= 0f) return
    val rad = Math.toRadians(a.rotation.toDouble())
    val cs = abs(cos(rad)).toFloat(); val sn = abs(sin(rad)).toFloat()
    val s0 = max(destW / (bw * cs + bh * sn), destH / (bw * sn + bh * cs))
    val s = s0 * a.zoom * extraScale
    withTransform({
        translate(destW / 2f + a.offX * destW, destH / 2f + a.offY * destH + extraOffsetY)
        rotate(a.rotation, Offset.Zero)
        scale(s, s, Offset.Zero)
    }) {
        drawImage(img, topLeft = Offset(-bw / 2f, -bh / 2f), alpha = a.opacity, colorFilter = cf, filterQuality = FilterQuality.Medium)
    }
}

/** โหลดรูปของ slot แบบ async + แคช (ค้างภาพเก่าไว้จนภาพใหม่พร้อม ไม่กะพริบ) */
@Composable
fun rememberLoaded(spec: ImageSpec?, maxSide: Int): ImageBitmap? {
    val path = spec?.path
    val blur = spec?.adjust?.blur ?: 0
    val sharpen = ((spec?.adjust?.sharpen ?: 0f) * 10f).toInt() / 10f
    val cached = if (path == null) null else ImageStore.peek(path, maxSide, blur, sharpen)
    var shown by remember { mutableStateOf(cached) }
    // ต้องโหลดใหม่ทุกครั้งที่ค่าใดค่าหนึ่งเปลี่ยน แม้จะมีภาพเก่าค้างอยู่
    LaunchedEffect(path, maxSide, blur, sharpen) {
        shown = if (path == null) null else ImageStore.load(path, maxSide, blur, sharpen)
    }
    return if (path == null) null else cached ?: shown
}

/** ใส่ภาพของ slot เป็นพื้นหลังของ composable นี้ (การ์ด ปุ่ม Popup ฯลฯ) */
@Composable
fun Modifier.slotBg(slot: ImageSlot, maxSide: Int = slot.decodeSide): Modifier {
    val spec = ThemeRuntime.cfg.images[slot.key]
    val img = rememberLoaded(spec, maxSide)
    if (spec == null || img == null) return this
    val a = spec.adjust
    val cf = remember(a.brightness, a.contrast, a.saturation, a.filter) { colorFilterFor(a) }
    return this.clipToBounds().drawBehind {
        drawAdjusted(img, a, size.width, size.height, cf)
        if (a.overlayAlpha > 0f) drawRect(Color(a.overlayColor).copy(alpha = a.overlayAlpha))
    }
}

/** Glassmorphism: วาดพื้นหลังหน้าจอเวอร์ชันเบลอทับตรงตำแหน่งการ์ด แล้วเคลือบสีขาวบาง ๆ */
@Composable
fun Modifier.glassBackdrop(): Modifier {
    val cfg = ThemeRuntime.cfg
    if (!cfg.glass) return this
    val slot = LocalBgSlot.current
    val spec = cfg.images[slot.key] ?: cfg.images[ImageSlot.MAIN_BG.key]
    val glassSpec = spec?.let { it.copy(adjust = it.adjust.copy(blur = max(it.adjust.blur, 18), sharpen = 0f)) }
    val img = rememberLoaded(glassSpec, 480)
    var pos by remember { mutableStateOf(Offset.Zero) }
    val bs = ThemeRuntime.bgSize
    val a = glassSpec?.adjust
    val cf = remember(a?.brightness, a?.contrast, a?.saturation, a?.filter) { a?.let { colorFilterFor(it) } }
    return this.onGloballyPositioned { pos = it.positionInRoot() }.drawBehind {
        if (img != null && a != null && bs.width > 0) {
            translate(-pos.x, -pos.y) { drawAdjusted(img, a, bs.width.toFloat(), bs.height.toFloat(), cf) }
        }
        drawRect(Color.White.copy(alpha = 0.07f))
    }
}

private fun bgBrush(cfg: ThemeConfig, w: Float, h: Float): Brush? {
    if (!cfg.bgGradient) return null
    val c = listOf(Color(cfg.gradA), Color(cfg.gradB))
    return when (cfg.gradDir) {
        0 -> Brush.verticalGradient(c)
        2 -> Brush.horizontalGradient(c)
        else -> Brush.linearGradient(c, Offset.Zero, Offset(w, h))
    }
}

/** พื้นหลังของทั้งแอป: สีพื้น/Gradient → รูปภาพ (+Crossfade เมื่อเปลี่ยนรูป) → Overlay สี */
@Composable
fun ThemedBackground(slot: ImageSlot, modifier: Modifier = Modifier) {
    val cfg = ThemeRuntime.cfg
    val spec = cfg.images[slot.key] ?: cfg.images[ImageSlot.MAIN_BG.key]
    val m = ThemeRuntime.motion
    val parallaxOn = m.enabled && m.parallax
    // Parallax: ค่าที่ขยับตามการเลื่อนถูกอ่านใน "ขั้นวาด" เท่านั้น (ไม่ทำให้ทั้งหน้า recompose ทุกครั้งที่เลื่อน)
    val px = remember { Animatable(0f) }
    LaunchedEffect(parallaxOn) {
        if (!parallaxOn) { px.snapTo(0f); return@LaunchedEffect }
        snapshotFlow { ThemeRuntime.parallaxY }.collectLatest { px.animateTo(it, Motion.spring()) }
    }
    val base = Color(cfg.col(ColorKey.BG))
    Box(
        modifier.fillMaxSize().onSizeChanged { ThemeRuntime.bgSize = it }
            .drawBehind {
                val b = bgBrush(cfg, size.width, size.height)
                if (b != null) drawRect(b) else drawRect(base)
            }
    ) {
        Crossfade(
            targetState = spec?.path, animationSpec = Motion.tween(400), label = "bgImage"
        ) { path ->
            if (path != null) {
                val cur = (cfg.images[slot.key] ?: cfg.images[ImageSlot.MAIN_BG.key])?.takeIf { it.path == path } ?: spec
                BgImage(cur, px, parallaxOn)
            }
        }
    }
}

@Composable
private fun BgImage(spec: ImageSpec?, parallaxPx: Animatable<Float, *>, parallax: Boolean) {
    val img = rememberLoaded(spec, ImageSlot.MAIN_BG.decodeSide)
    if (spec == null || img == null) return
    val a = spec.adjust
    val cf = remember(a.brightness, a.contrast, a.saturation, a.filter) { colorFilterFor(a) }
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        drawAdjusted(img, a, size.width, size.height, cf, if (parallax) 1.08f else 1f, if (parallax) parallaxPx.value else 0f)
        if (a.overlayAlpha > 0f) drawRect(Color(a.overlayColor).copy(alpha = a.overlayAlpha))
    }
}

/**
 * ผ้าคลุมสีพื้นที่จางหายตอนสลับธีม → การเปลี่ยนสี/รูปทั้งแอปดูนุ่มนวลไม่กระตุกเป็นก้อน
 * อ่านค่าอนิเมชันในขั้นวาดเท่านั้น และไม่รับการสัมผัส (วางบนสุดของหน้าจอได้)
 */
@Composable
fun ThemeSwitchVeil() {
    val a = remember { Animatable(0f) }
    val tick = ThemeRuntime.switchTick
    LaunchedEffect(tick) {
        if (tick == 0 || !ThemeRuntime.motion.enabled) return@LaunchedEffect
        a.snapTo(0.85f)
        a.animateTo(0f, Motion.tween<Float>(420))
    }
    Box(Modifier.fillMaxSize().drawBehind {
        val v = a.value
        if (v > 0.002f) drawRect(Color(ThemeRuntime.cfg.col(ColorKey.BG)).copy(alpha = v))
    })
}

/** สีของ Popup/การแจ้งเตือน (V2.7 หัวข้อ 6): ใช้สีของธีมแอป หรือสีที่ผู้ใช้กำหนดแยกสำหรับ Notification */
@Immutable
class NotifPalette(val bg: Color, val text: Color, val muted: Color, val accent: Color, val accent2: Color)

@Composable
fun notifPalette(): NotifPalette {
    val cfg = ThemeRuntime.cfg
    val n = cfg.notif
    val text = Color(n.text(cfg))
    val accent = Color(n.accent(cfg))
    return NotifPalette(
        bg = Color(n.bg(cfg)).copy(alpha = n.bgAlpha), text = text, muted = text.copy(alpha = 0.66f),
        accent = accent, accent2 = if (n.ownColors) accent else Color(cfg.col(ColorKey.SECONDARY))
    )
}

/** รูปโปรไฟล์ (วงกลม) — ไม่มีรูปแสดงไอคอนคน */
@Composable
fun ProfileAvatar(size: androidx.compose.ui.unit.Dp = 44.dp, onClick: (() -> Unit)? = null) {
    val has = ThemeRuntime.cfg.images[ImageSlot.PROFILE.key] != null
    val tint = Color(ThemeRuntime.cfg.col(ColorKey.PRIMARY))
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(Brush.linearGradient(listOf(tint.copy(alpha = .35f), Color(ThemeRuntime.cfg.col(ColorKey.SECONDARY)).copy(alpha = .35f))))
            .then(if (has) Modifier.slotBg(ImageSlot.PROFILE, 256) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (!has) Icon(Icons.Outlined.Person, "โปรไฟล์", tint = Color(ThemeRuntime.cfg.col(ColorKey.TEXT)))
    }
}
