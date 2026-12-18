package com.aismart.summarypro.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val Bg = Color(0xFF0E1320)
val Surface1 = Color(0xFF151B2B)
val SurfaceHi = Color(0xFF1E2740)
val Purple = Color(0xFF8B5CF6)   // Violet
val Blue = Color(0xFF3D8BFF)     // Electric Blue
val TextMain = Color(0xFFEDEAF7)
val Muted = Color(0xFF9A93B5)
val OutlineC = Color(0x335A7BFF)
val Danger = Color(0xFFE5646E)
val Ok = Color(0xFF4FC59A)
val Warn = Color(0xFFE0B04F)

private val Scheme = darkColorScheme(
    primary = Purple, onPrimary = Color.White,
    secondary = Blue, background = Bg, onBackground = TextMain,
    surface = Surface1, onSurface = TextMain, surfaceVariant = SurfaceHi,
    onSurfaceVariant = Muted, outline = OutlineC, error = Danger
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Scheme,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(20.dp)
        ),
        content = content
    )
}
