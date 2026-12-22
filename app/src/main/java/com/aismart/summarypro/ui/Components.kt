package com.aismart.summarypro.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.shadow
import com.aismart.summarypro.theme.*
import com.aismart.summarypro.theme.Motion

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val cfg = ThemeRuntime.cfg
    val shape = RoundedCornerShape(cfg.cardRadius.dp)
    val tint = Surface1.copy(alpha = cfg.cardAlpha * (if (cfg.glass) 0.55f else 1f))
    Column(
        modifier
            .then(if (cfg.shadow > 0) Modifier.shadow(cfg.shadow.dp, shape, clip = false) else Modifier)
            .clip(shape)
            .glassBackdrop()
            .background(tint)
            .slotBg(ImageSlot.CARD_BG)
            .background(Brush.verticalGradient(listOf(Color(0x14FFFFFF), Color(0x06FFFFFF))))
            .then(if (cfg.borderWidth > 0f) Modifier.border(cfg.borderWidth.dp, OutlineC, shape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        content = content
    )
}

@Composable
fun Skeleton(modifier: Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    // ปิด Animation = ไม่สร้าง infinite transition เลย (ไม่กินแบตเตอรี่)
    val a = if (Motion.enabled) {
        val t = rememberInfiniteTransition(label = "sk")
        val pulse by t.animateFloat(
            initialValue = 0.35f, targetValue = 0.75f,
            animationSpec = infiniteRepeatable(tween(Motion.ms(900)), RepeatMode.Reverse), label = "a"
        )
        pulse
    } else 0.55f
    Box(modifier.clip(shape).background(SurfaceHi.copy(alpha = a)))
}

@Composable
fun PButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    filled: Boolean = true,
    danger: Boolean = false,
    enabled: Boolean = true,
    accent: Color? = null
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed && Motion.pressEnabled) 0.94f else 1f, Motion.pressSpec(), label = "press")
    val tint = if (danger) Danger else (accent ?: Purple)
    val bs = RoundedCornerShape(ThemeRuntime.cfg.buttonRadius.dp)
    val hasImg = filled && ThemeRuntime.cfg.images.containsKey(ImageSlot.BUTTON_DECOR.key)
    val m = modifier.graphicsLayer { scaleX = sc; scaleY = sc }
        .then(if (hasImg) Modifier.clip(bs).slotBg(ImageSlot.BUTTON_DECOR, 480) else Modifier)
    val body: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, maxLines = 1)
    }
    if (filled) {
        Button(
            onClick = onClick, modifier = m, enabled = enabled,
            shape = bs,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (hasImg) Color.Transparent else tint, contentColor = Color.White,
                disabledContainerColor = tint.copy(alpha = 0.3f)
            ),
            interactionSource = src, content = body
        )
    } else {
        OutlinedButton(
            onClick = onClick, modifier = m, enabled = enabled,
            shape = bs,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = tint),
            border = BorderStroke(1.dp, tint.copy(alpha = 0.5f)),
            interactionSource = src, content = body
        )
    }
}

@Composable
fun Pill(text: String, color: Color, dot: Boolean = true) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, color = Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Purple, checkedThumbColor = Color.White)
        )
    }
}

@Composable
fun SliderRow(title: String, value: Int, range: IntRange, unit: String, onCommit: (Int) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column {
        Row {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.Medium)
            Text("${v.toInt()} $unit", color = Purple)
        }
        Slider(
            value = v, onValueChange = { v = it },
            onValueChangeFinished = { onCommit(v.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(thumbColor = Purple, activeTrackColor = Purple)
        )
    }
}

@Composable
fun PageHeader(
    title: String, subtitle: String? = null, onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "กลับ") }
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, color = Muted, fontSize = 13.sp)
        }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
    }
}

@Composable
fun Page(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { PageHeader(title, subtitle, onBack, trailing) }
        content()
    }
}

fun catLabel(c: Int) = when (c) {
    com.aismart.summarypro.data.Cat.URGENT -> "ด่วน"
    com.aismart.summarypro.data.Cat.IMPORTANT -> "สำคัญ"
    com.aismart.summarypro.data.Cat.TASK -> "งาน"
    com.aismart.summarypro.data.Cat.GENERAL -> "ทั่วไป"
    else -> "รอ AI"
}

fun catColor(c: Int) = when (c) {
    com.aismart.summarypro.data.Cat.URGENT -> Danger
    com.aismart.summarypro.data.Cat.IMPORTANT -> Warn
    com.aismart.summarypro.data.Cat.TASK -> Blue
    else -> Muted
}
