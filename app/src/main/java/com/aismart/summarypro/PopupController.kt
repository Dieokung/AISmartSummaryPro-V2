package com.aismart.summarypro

import android.app.Application
import androidx.compose.foundation.layout.Column
import com.aismart.summarypro.ui.FloatingVoicePanel
import com.aismart.summarypro.voice.VPhase
import com.aismart.summarypro.voice.VoiceViewModel
import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.aismart.summarypro.data.*
import com.aismart.summarypro.theme.ThemeRuntime
import com.aismart.summarypro.ui.AppTheme
import com.aismart.summarypro.ui.PopupContent
import com.aismart.summarypro.voice.VoiceLaunch
import kotlinx.coroutines.*
import kotlin.math.hypot

private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val reg = LifecycleRegistry(this)
    private val ssc = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = reg
    override val savedStateRegistry: SavedStateRegistry get() = ssc.savedStateRegistry

    init {
        ssc.performAttach()
        ssc.performRestore(null)
        reg.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() { reg.currentState = Lifecycle.State.DESTROYED }
}

/**
 * FrameLayout ที่รับท่าทางระดับหน้าต่าง (ใช้พิกัด raw เพื่อไม่ให้สั่นเวลาหน้าต่างขยับ)
 * - ลากส่วนหัว (หรือทั้งก้อนเมื่ออยู่ใน Mini Popup) = ย้ายตำแหน่ง
 * - ลากมุมล่างขวา = ปรับขนาด
 * การแตะปกติ (ไม่ลากเกิน slop) ส่งต่อให้ Compose จัดการตามเดิม
 */
private class DragFrame(
    ctx: Context,
    private val headerPx: Int,
    private val handlePx: Int,
    private val isMini: () -> Boolean,
    private val miniButtonPx: Int,
    private val onMove: (Int, Int) -> Unit,
    private val onResize: (Int, Int) -> Unit,
    private val onEnd: () -> Unit
) : FrameLayout(ctx) {
    private enum class Mode { NONE, MOVE, RESIZE }

    private var mode = Mode.NONE
    private var lx = 0f
    private var ly = 0f
    private var sx = 0f
    private var sy = 0f
    private var dragging = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private fun track(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sx = e.rawX; sy = e.rawY; lx = sx; ly = sy
                dragging = false
                mode = when {
                    isMini() -> if (e.x > width - miniButtonPx) Mode.NONE else Mode.MOVE   // โซนปุ่มไมค์ไม่ลาก
                    e.x > width - handlePx && e.y > height - handlePx -> Mode.RESIZE
                    e.y < headerPx -> Mode.MOVE
                    else -> Mode.NONE
                }
            }
            MotionEvent.ACTION_MOVE -> if (mode != Mode.NONE) {
                if (!dragging && hypot(e.rawX - sx, e.rawY - sy) > slop) {
                    dragging = true; lx = e.rawX; ly = e.rawY
                } else if (dragging) {
                    val dx = (e.rawX - lx).toInt()
                    val dy = (e.rawY - ly).toInt()
                    if (mode == Mode.MOVE) onMove(dx, dy) else onResize(dx, dy)
                    lx = e.rawX; ly = e.rawY
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false; onEnd()
            }
        }
        return dragging
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean = track(e)
    override fun onTouchEvent(e: MotionEvent): Boolean { track(e); return mode != Mode.NONE }
}

object PopupController {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val items = mutableStateOf<List<SummaryEntity>>(emptyList())
    private val widthDp = mutableIntStateOf(320)
    private val heightDp = mutableIntStateOf(360)
    private val mini = mutableStateOf(false)

    private const val MIN_W = 240
    private const val MAX_W = 480
    private const val MIN_H = 160
    private const val MAX_H = 520

    /** ความกว้างตามตัวเลือก เล็ก/กลาง/ใหญ่ (ใช้เมื่อผู้ใช้ยังไม่ได้ลากปรับขนาดเอง) */
    fun presetWidthDp(size: Int) = when (size) { 0 -> 280; 2 -> 360; else -> 320 }

    private val voiceOpen = mutableStateOf(false)
    private var voice: VoiceViewModel? = null     // ใช้อินสแตนซ์เดียว ปล่อยไมค์/TTS ด้วย shutdown()

    private var root: DragFrame? = null
    private var owner: OverlayOwner? = null
    private var vis: MutableTransitionState<Boolean>? = null
    private var wm: WindowManager? = null

    fun openIntent(ctx: Context, route: String = "history"): Intent =
        Intent(ctx, MainActivity::class.java)
            .putExtra("route", route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    suspend fun showIfNeeded(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        val s = Prefs(app).current()
        if (!force && (!s.monitoring || !s.popupEnabled)) return
        var list = AppDb.get(app).dao().popupItems()
        if (s.onlyImportant) list = list.filter { it.importance >= 1 || it.pinned }
        if (list.isEmpty() && !force) return
        if (Settings.canDrawOverlays(app)) {
            withContext(Dispatchers.Main) { show(app, list, s) }
        } else if (list.isNotEmpty()) {
            // ทางเลือกทดแทนเมื่อไม่ได้รับสิทธิ์แสดงทับแอปอื่น: แจ้งเตือนสรุป
            postNotification(app, list, s.showOnLock)
        }
    }

    suspend fun notifyOnLock(ctx: Context) {
        val app = ctx.applicationContext
        val s = Prefs(app).current()
        if (!s.popupEnabled) return
        var list = AppDb.get(app).dao().popupItems()
        if (s.onlyImportant) list = list.filter { it.importance >= 1 || it.pinned }
        if (list.isNotEmpty()) postNotification(app, list, true)
    }

    /**
     * ตำแหน่งสำเร็จรูป (แนวนอน 0 ซ้าย 1 กลาง 2 ขวา / แนวตั้ง 0 บน 1 กลาง 2 ล่าง) — ความสูงจริงของ Popup เปลี่ยนตามเนื้อหา
     * จึงคำนวณแบบประมาณ ผู้ใช้ลากปรับละเอียดเองได้เสมอ ตำแหน่งมีผลเมื่อ Popup แสดงครั้งถัดไป
     */
    suspend fun setAnchor(ctx: Context, h: Int, v: Int) {
        val app = ctx.applicationContext
        val s = Prefs(app).current()
        val dm = app.resources.displayMetrics
        val d = dm.density
        val maxW = minOf(MAX_W, (dm.widthPixels / d).toInt() - 16).coerceAtLeast(MIN_W)
        val w = (if (s.popupWidth > 0) s.popupWidth else presetWidthDp(s.popupSize)).coerceIn(MIN_W, maxW)
        val half = ((dm.widthPixels - w * d) / 2f).toInt().coerceAtLeast(0)
        val margin = (12 * d).toInt()
        val x = when (h) { 0 -> -(half - margin).coerceAtLeast(0); 2 -> (half - margin).coerceAtLeast(0); else -> 0 }
        val estH = ((s.popupHeight.coerceIn(MIN_H, MAX_H) + 150) * d).toInt()
        val top = (48 * d).toInt()
        val y = when (v) {
            0 -> top
            1 -> ((dm.heightPixels - estH) / 2).coerceAtLeast(top)
            else -> (dm.heightPixels - estH - (96 * d).toInt()).coerceAtLeast(top)
        }
        Prefs(app).edit { it[K.popupX] = x; it[K.popupY] = y }
        withContext(Dispatchers.Main) { if (root != null) remove() }
    }

    /** เรียกจาก background thread เท่านั้น (มีการเรนเดอร์รูปพื้นหลังของการแจ้งเตือน) */
    @androidx.annotation.WorkerThread
    fun postNotification(app: Context, list: List<SummaryEntity>, publicOnLock: Boolean, id: Int = 1001) {
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val pi = PendingIntent.getActivity(
            app, 0, openIntent(app), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val count = list.sumOf { it.messageCount }
        val pub = NotificationCompat.Builder(app, App.CHANNEL_SUMMARY)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("AI Smart Summary")
            .setContentText("มีสรุปใหม่ ${list.size} รายการ")
            .build()
        val cfg = ThemeRuntime.cfg
        val custom = NotifRender.build(app, list, cfg)
        val b = NotificationCompat.Builder(app, App.CHANNEL_SUMMARY)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(NotifRender.accentInt(cfg))
            .setContentTitle("สรุป $count ข้อความ")
            .setContentText(list.first().text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setVisibility(if (publicOnLock) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(if (publicOnLock) null else pub)
        if (custom != null) {
            // หน้าตาที่ผู้ใช้ปรับเอง (เนื้อหาส่วนตัวอยู่เฉพาะเวอร์ชัน private เหมือนเดิม — หน้าล็อกยังเห็นแค่เวอร์ชันสาธารณะ)
            b.setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(custom.first)
                .setCustomBigContentView(custom.second)
        } else {
            b.setStyle(NotificationCompat.BigTextStyle().bigText(list.joinToString("\n") { "• ${it.appLabel}: ${it.text}" }))
        }
        NotificationManagerCompat.from(app).notify(id, b.build())
    }

    @MainThread
    private fun show(app: Context, list: List<SummaryEntity>, s: AppSettings) {
        items.value = list
        if (root != null) {
            vis?.targetState = true
            return
        }
        try {
            val dm = app.resources.displayMetrics
            val density = dm.density
            val manager = app.getSystemService(WindowManager::class.java)
            wm = manager
            val o = OverlayOwner()
            owner = o

            // ขนาดและรูปแบบที่จำไว้ (จำกัดไม่ให้เกินหน้าจอ เช่น หลังหมุนจอ/เปลี่ยนเครื่อง)
            val maxW = minOf(MAX_W, (dm.widthPixels / density).toInt() - 16).coerceAtLeast(MIN_W)
            widthDp.intValue = (if (s.popupWidth > 0) s.popupWidth else presetWidthDp(s.popupSize)).coerceIn(MIN_W, maxW)
            heightDp.intValue = s.popupHeight.coerceIn(MIN_H, MAX_H)
            mini.value = s.popupMini

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                val halfSpace = ((dm.widthPixels - widthDp.intValue * density) / 2f).toInt().coerceAtLeast(0)
                x = s.popupX.coerceIn(-halfSpace, halfSpace)
                y = s.popupY.coerceIn(0, (dm.heightPixels - (72 * density).toInt()).coerceAtLeast(0))
                title = "AISummaryPopup"
            }
            val tv = MutableTransitionState(false).apply { targetState = true }
            vis = tv

            lateinit var frame: DragFrame
            fun relayout() { runCatching { manager.updateViewLayout(frame, params) } }
            frame = DragFrame(
                app, (64 * density).toInt(), (44 * density).toInt(),
                isMini = { mini.value && !voiceOpen.value },
                miniButtonPx = (48 * density).toInt(),
                onMove = { dx, dy ->
                    val halfSpace = ((dm.widthPixels - frame.width) / 2).coerceAtLeast(0)
                    params.x = (params.x + dx).coerceIn(-halfSpace, halfSpace)
                    params.y = (params.y + dy).coerceIn(0, (dm.heightPixels - (56 * density).toInt()).coerceAtLeast(0))
                    relayout()
                },
                onResize = { dx, dy ->
                    val oldW = widthDp.intValue
                    val newW = (oldW + dx / density).toInt().coerceIn(MIN_W, maxW)
                    val newH = (heightDp.intValue + dy / density).toInt().coerceIn(MIN_H, MAX_H)
                    if (newW != oldW) {
                        widthDp.intValue = newW
                        // หน้าต่างจัดกลางแนวนอน: ชดเชยเพื่อให้ขอบซ้ายอยู่ที่เดิม (ขอบขวาตามนิ้ว)
                        params.x += ((newW - oldW) * density / 2f).toInt()
                        relayout()
                    }
                    heightDp.intValue = newH
                },
                onEnd = {
                    val x = params.x; val y = params.y; val w = widthDp.intValue; val h = heightDp.intValue
                    scope.launch {
                        Prefs(app).edit {
                            it[K.popupX] = x; it[K.popupY] = y; it[K.popupWidth] = w; it[K.popupHeight] = h
                        }
                    }
                }
            )
            val cv = ComposeView(app).apply {
                setContent {
                    AppTheme(scaleUi = false) {
                        Column {
                        PopupContent(
                            items = items.value,
                            widthDp = widthDp.intValue,
                            heightDp = heightDp.intValue,
                            mini = mini.value,
                            vis = tv,
                            onClose = { closeAndMarkSeen() },
                            onOpen = {
                                app.startActivity(openIntent(app))
                                closeAndMarkSeen()
                            },
                            onPin = { id -> pin(id) },
                            onToggleMini = {
                                closeVoice()
                                val next = !mini.value
                                mini.value = next
                                scope.launch { Prefs(app).set(K.popupMini, next) }
                            },
                            onRemoved = { remove() },
                            onMic = { floatingVoice(app) }
                        )
                        val vm = voice
                        if (voiceOpen.value && vm != null) FloatingVoicePanel(
                            voiceVm = vm,
                            widthDp = if (mini.value) 280 else widthDp.intValue,
                            onMic = { floatingVoice(app) },
                            onOpenApp = { route ->
                                closeVoice()
                                runCatching { app.startActivity(openIntent(app, route)) }
                            },
                            onClose = { closeVoice() }
                        )
                        }
                    }
                }
            }
            frame.addView(cv)
            frame.setViewTreeLifecycleOwner(o)
            frame.setViewTreeSavedStateRegistryOwner(o)
            root = frame
            manager.addView(frame, params)
        } catch (e: Exception) {
            remove()
        }
    }

    /** ปุ่มไมค์: เปิดหน้า Voice ใน MainActivity แล้วย่อ Popup ไม่ให้บังหน้าจอ (ไม่บันทึกเป็นค่าถาวร) */
    private fun openVoice(app: Context) {
        VoiceLaunch.request()
        try {
            app.startActivity(openIntent(app, "voice"))
            mini.value = true
        } catch (e: Exception) {
            VoiceLaunch.consume()
            Toast.makeText(app, "เปิด Voice Assistant ไม่ได้ ลองเปิดจากในแอป", Toast.LENGTH_SHORT).show()
        }
    }

    /** ปุ่มไมค์: คุยใน Popup ได้เลย ถ้ายังไม่มีสิทธิ์ไมค์จึงเปิดแอปเพื่อขอสิทธิ์ (Overlay ขอเองไม่ได้) */
    private fun floatingVoice(app: Context) {
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            openVoice(app)
            return
        }
        val vm = voice ?: VoiceViewModel(app.applicationContext as Application).also { voice = it }
        if (!voiceOpen.value) mini.value = true    // ย่อชั่วคราว (ไม่บันทึก) ให้แผงเสียงไม่ล้นจอ
        voiceOpen.value = true
        if (vm.phase.value == VPhase.LISTENING) vm.stopListening() else vm.startListening()
    }

    private fun closeVoice() {
        voiceOpen.value = false
        voice?.shutdown()
    }

    private fun closeAndMarkSeen() {
        closeVoice()
        val ids = items.value.map { it.id }
        val app = root?.context?.applicationContext
        if (app != null && ids.isNotEmpty()) {
            scope.launch { AppDb.get(app).dao().markSeen(ids) }
        }
        vis?.targetState = false
    }

    private fun pin(id: Long) {
        val app = root?.context?.applicationContext ?: return
        scope.launch {
            AppDb.get(app).dao().togglePin(id)
            val fresh = items.value.map { if (it.id == id) it.copy(pinned = !it.pinned) else it }
            withContext(Dispatchers.Main) { items.value = fresh }
        }
    }

    @MainThread
    private fun remove() {
        closeVoice()
        root?.let { r ->
            runCatching { wm?.removeView(r) }
            (r.getChildAt(0) as? ComposeView)?.disposeComposition()   // V2.8: ปล่อย Composition ทันที
            r.removeAllViews()
        }
        owner?.destroy()
        root = null; owner = null; vis = null; wm = null
        items.value = emptyList()                                       // ไม่ถือรายการสรุปค้างไว้ใน RAM ตอน Popup ปิด
    }

    /** หยุดทันที: ปิด Popup โดยไม่รอแอนิเมชัน */
    fun dismissNow() {
        main.post { remove() }
    }
}
