package com.aismart.summarypro.theme

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/**
 * Smooth Animation Engine (V2.7 หัวข้อ 3)
 * ทุกเวลา/สปริงผ่านที่นี่ที่เดียว → ปรับความเร็ว/หน่วง/ปิดทั้งแอปได้จากค่าเดียว
 */
object Motion {
    private val a: AnimConfig get() = ThemeRuntime.motion
    val enabled: Boolean get() = a.enabled
    val pressEnabled: Boolean get() = a.enabled && a.pressEffect

    fun ms(base: Int): Int = if (!a.enabled) 0 else (base / a.speed).toInt().coerceAtLeast(1)

    fun <T> tween(base: Int, withDelay: Boolean = false, easing: Easing = FastOutSlowInEasing): FiniteAnimationSpec<T> =
        if (!a.enabled) snap() else androidx.compose.animation.core.tween(ms(base), if (withDelay) a.delayMs else 0, easing)

    fun <T> spring(): FiniteAnimationSpec<T> {
        if (!a.enabled) return snap()
        val (damp, stiff) = when (a.spring) {
            0 -> Spring.DampingRatioNoBouncy to Spring.StiffnessLow
            2 -> Spring.DampingRatioMediumBouncy to Spring.StiffnessMedium
            else -> Spring.DampingRatioLowBouncy to Spring.StiffnessMediumLow
        }
        return androidx.compose.animation.core.spring(damp, stiff * a.speed)
    }

    fun pressSpec(): FiniteAnimationSpec<Float> = if (pressEnabled) spring() else snap()

    // ----- NavHost transitions -----
    fun enter(): EnterTransition {
        if (!a.enabled) return EnterTransition.None
        return when (a.style) {
            1 -> fadeIn(tween<Float>(260, true))
            2 -> fadeIn(tween<Float>(220, true)) + scaleIn(tween<Float>(260, true), initialScale = 0.92f)
            3 -> fadeIn(tween<Float>(200, true)) + slideInHorizontally(spring<IntOffset>()) { it / 6 }
            else -> fadeIn(tween<Float>(220, true)) + slideInHorizontally(tween<IntOffset>(240, true)) { it / 12 }
        }
    }

    fun exit(): ExitTransition {
        if (!a.enabled) return ExitTransition.None
        return when (a.style) {
            2 -> fadeOut(tween<Float>(160)) + scaleOut(tween<Float>(180), targetScale = 0.96f)
            else -> fadeOut(tween<Float>(160))
        }
    }

    fun popEnter(): EnterTransition {
        if (!a.enabled) return EnterTransition.None
        return when (a.style) {
            1 -> fadeIn(tween<Float>(260, true))
            2 -> fadeIn(tween<Float>(220, true)) + scaleIn(tween<Float>(260, true), initialScale = 1.06f)
            3 -> fadeIn(tween<Float>(200, true)) + slideInHorizontally(spring<IntOffset>()) { -it / 6 }
            else -> fadeIn(tween<Float>(220, true)) + slideInHorizontally(tween<IntOffset>(240, true)) { -it / 12 }
        }
    }

    fun popExit(): ExitTransition {
        if (!a.enabled) return ExitTransition.None
        return when (a.style) {
            1 -> fadeOut(tween<Float>(160))
            2 -> fadeOut(tween<Float>(160)) + scaleOut(tween<Float>(180), targetScale = 1.05f)
            else -> fadeOut(tween<Float>(160)) + slideOutHorizontally(tween<IntOffset>(200)) { it / 12 }
        }
    }

    /** Popup / Dialog / Notification ที่แสดงขึ้นมา (ค่าเริ่มต้นตามธีม) */
    fun popupEnter(): EnterTransition =
        if (!a.enabled) EnterTransition.None
        else fadeIn(tween<Float>(200)) + scaleIn(spring<Float>(), initialScale = 0.9f) +
            slideInVertically(tween<IntOffset>(220)) { -it / 8 }

    fun popupExit(): ExitTransition =
        if (!a.enabled) ExitTransition.None
        else fadeOut(tween<Float>(160)) + scaleOut(tween<Float>(160), targetScale = 0.95f)

    /** Animation ตอนแสดง/ซ่อน Popup แจ้งเตือนตามที่ผู้ใช้เลือกใน Studio (0 = ตามธีม) */
    fun notifEnter(style: Int): EnterTransition {
        if (!a.enabled) return EnterTransition.None
        return when (style) {
            1 -> fadeIn(tween<Float>(260))
            2 -> fadeIn(tween<Float>(180)) + slideInVertically(tween<IntOffset>(300)) { -it }
            3 -> fadeIn(tween<Float>(180)) + slideInVertically(tween<IntOffset>(300)) { it }
            4 -> fadeIn(tween<Float>(160)) + scaleIn(spring<Float>(), initialScale = 0.6f)
            5 -> fadeIn(tween<Float>(180)) + slideInHorizontally(tween<IntOffset>(300)) { it }
            else -> popupEnter()
        }
    }

    fun notifExit(style: Int): ExitTransition {
        if (!a.enabled) return ExitTransition.None
        return when (style) {
            1 -> fadeOut(tween<Float>(180))
            2 -> fadeOut(tween<Float>(160)) + slideOutVertically(tween<IntOffset>(220)) { -it }
            3 -> fadeOut(tween<Float>(160)) + slideOutVertically(tween<IntOffset>(220)) { it }
            4 -> fadeOut(tween<Float>(140)) + scaleOut(tween<Float>(160), targetScale = 0.7f)
            5 -> fadeOut(tween<Float>(160)) + slideOutHorizontally(tween<IntOffset>(220)) { it }
            else -> popupExit()
        }
    }
}

/**
 * Blur Transition: หน้าที่กำลังเข้า/ออกจะเบลอแล้วคมขึ้น (Android 12+ และเปิดไว้เท่านั้น เพราะใช้ GPU)
 * ใช้ภายใน composable() ของ NavHost
 */
@OptIn(ExperimentalTransitionApi::class, ExperimentalAnimationApi::class)
@Composable
fun AnimatedContentScope.PageFx(content: @Composable () -> Unit) {
    val m = ThemeRuntime.motion
    if (!m.enabled || !m.blurTransition || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        content(); return
    }
    val r by transition.animateDp(transitionSpec = { tween(Motion.ms(260)) }, label = "pageBlur") { s ->
        if (s == EnterExitState.Visible) 0.dp else 14.dp
    }
    Box(if (r > 0.dp) Modifier.blur(r) else Modifier) { content() }
}

/** Subtle Parallax: สะสมระยะเลื่อนของหน้าจอเล็กน้อยไปขยับพื้นหลัง (ไม่แตะ layout ของหน้า) */
class ParallaxConnection : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val m = ThemeRuntime.motion
        if (m.enabled && m.parallax) {
            ThemeRuntime.parallaxY = (ThemeRuntime.parallaxY + consumed.y * 0.05f).coerceIn(-40f, 40f)
        }
        return Offset.Zero
    }
}
