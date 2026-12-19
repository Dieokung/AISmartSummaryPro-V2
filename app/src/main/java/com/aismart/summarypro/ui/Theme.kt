package com.aismart.summarypro.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.aismart.summarypro.theme.ColorKey
import com.aismart.summarypro.theme.ThemeRuntime

// V2.7: สีทุกตัวอ่านจากธีมที่ผู้ใช้ตั้ง (เป็น getter → อ่านใน Composable แล้วอัปเดตทันทีเมื่อเปลี่ยนธีม)
// ชื่อเดิมคงไว้ทั้งหมด โค้ดหน้าจอเดิมจึงใช้งานต่อได้โดยไม่ต้องแก้
val Bg: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.BG))
val Surface1: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.SURFACE))
val SurfaceHi: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.SURFACE_HI))
val Purple: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.PRIMARY))   // สีหลัก (เดิม Violet)
val Blue: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.SECONDARY))   // สีรอง (เดิม Electric Blue)
val TextMain: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.TEXT))
val Muted: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.MUTED))
val OutlineC: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.OUTLINE))
val Danger: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.DANGER))
val Ok: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.OK))
val Warn: Color get() = Color(ThemeRuntime.cfg.col(ColorKey.WARN))

private fun fontOf(i: Int): FontFamily = when (i) {
    1 -> FontFamily.SansSerif
    2 -> FontFamily.Serif
    3 -> FontFamily.Monospace
    4 -> FontFamily.Cursive
    else -> FontFamily.Default
}

private fun TextStyle.themed(f: FontFamily, bold: Boolean) =
    copy(fontFamily = f, fontWeight = if (bold && (fontWeight == null || fontWeight == FontWeight.Normal)) FontWeight.SemiBold else fontWeight)

private fun Typography.themed(f: FontFamily, bold: Boolean) = Typography(
    displayLarge = displayLarge.themed(f, bold), displayMedium = displayMedium.themed(f, bold),
    displaySmall = displaySmall.themed(f, bold), headlineLarge = headlineLarge.themed(f, bold),
    headlineMedium = headlineMedium.themed(f, bold), headlineSmall = headlineSmall.themed(f, bold),
    titleLarge = titleLarge.themed(f, bold), titleMedium = titleMedium.themed(f, bold),
    titleSmall = titleSmall.themed(f, bold), bodyLarge = bodyLarge.themed(f, bold),
    bodyMedium = bodyMedium.themed(f, bold), bodySmall = bodySmall.themed(f, bold),
    labelLarge = labelLarge.themed(f, bold), labelMedium = labelMedium.themed(f, bold),
    labelSmall = labelSmall.themed(f, bold)
)

/**
 * @param scaleUi false สำหรับหน้าต่าง Popup แบบ overlay (ขนาดหน้าต่างคำนวณเป็น px แยกต่างหาก
 *                จึงไม่ปรับ "ขนาดองค์ประกอบ" ตามธีม แต่ยังใช้สี/ฟอนต์/ขนาดตัวอักษรตามธีม)
 */
@Composable
fun AppTheme(scaleUi: Boolean = true, content: @Composable () -> Unit) {
    val cfg = ThemeRuntime.cfg
    val bg = Color(cfg.col(ColorKey.BG))
    val light = bg.luminance() > 0.5f
    val primary = Color(cfg.col(ColorKey.PRIMARY))
    val scheme = remember(cfg.colors) {
        val surf = Color(cfg.col(ColorKey.SURFACE))
        val hi = Color(cfg.col(ColorKey.SURFACE_HI))
        val txt = Color(cfg.col(ColorKey.TEXT))
        val mut = Color(cfg.col(ColorKey.MUTED))
        val sec = Color(cfg.col(ColorKey.SECONDARY))
        val line = Color(cfg.col(ColorKey.OUTLINE))
        val err = Color(cfg.col(ColorKey.DANGER))
        if (light) lightColorScheme(
            primary = primary, onPrimary = Color.White, secondary = sec, background = bg, onBackground = txt,
            surface = surf, onSurface = txt, surfaceVariant = hi, onSurfaceVariant = mut, outline = line, error = err,
            surfaceContainer = surf, surfaceContainerHigh = hi
        ) else darkColorScheme(
            primary = primary, onPrimary = Color.White, secondary = sec, background = bg, onBackground = txt,
            surface = surf, onSurface = txt, surfaceVariant = hi, onSurfaceVariant = mut, outline = line, error = err,
            surfaceContainer = surf, surfaceContainerHigh = hi
        )
    }
    val fam = fontOf(cfg.fontFamily)
    val typo = remember(cfg.fontFamily, cfg.bold) { Typography().themed(fam, cfg.bold) }
    val base = LocalDensity.current
    val dens = Density(
        density = base.density * (if (scaleUi) cfg.uiScale else 1f),
        fontScale = base.fontScale * cfg.fontScale
    )
    val r = cfg.cardRadius
    CompositionLocalProvider(LocalDensity provides dens) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typo,
            shapes = Shapes(
                small = RoundedCornerShape((r * 0.6f).dp),
                medium = RoundedCornerShape((r * 0.8f).dp),
                large = RoundedCornerShape(r.dp)
            ),
            content = content
        )
    }
}
