package com.aismart.summarypro.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.withResumed
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aismart.summarypro.MainViewModel
import com.aismart.summarypro.data.AppSettings
import com.aismart.summarypro.data.K
import com.aismart.summarypro.theme.Motion
import com.aismart.summarypro.voice.VPhase
import com.aismart.summarypro.voice.VoiceLaunch
import com.aismart.summarypro.voice.VoiceViewModel
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

private val EXAMPLES_TH = listOf(
    "มีใครทักมาบ้าง?", "วันนี้มีข้อความกี่ข้อความ?", "อ่านข้อความล่าสุดให้ฟัง",
    "มีข้อความสำคัญไหม?", "สรุปข้อความที่ได้รับ", "มีใครต้องการให้เราตอบกลับ?", "เปิดหน้า Settings"
)
private val EXAMPLES_EN = listOf(
    "Who messaged me?", "How many messages today?", "Read my latest message",
    "Any important messages?", "Summarize my messages", "Who needs a reply?", "Open settings"
)

/**
 * Voice Assistant (Push-to-Talk): ผู้ใช้กดไมค์เองทุกครั้ง ไม่มี Always Listening
 * ออกจากหน้า/แอปไปเบื้องหลัง → ปิดไมค์ + หยุดเสียง + คืน TextToSpeech ทันที
 */
@Composable
fun VoiceScreen(mainVm: MainViewModel, go: (String) -> Unit, back: () -> Unit, voice: VoiceViewModel = viewModel()) {
    val ctx = LocalContext.current
    val s: AppSettings = mainVm.settings.collectAsStateWithLifecycle().value ?: AppSettings()
    val phase by voice.phase.collectAsStateWithLifecycle()
    val command by voice.command.collectAsStateWithLifecycle()
    val awaiting by voice.awaitingSend.collectAsStateWithLifecycle()
    val answer by voice.answer.collectAsStateWithLifecycle()
    val error by voice.error.collectAsStateWithLifecycle()
    val route by voice.route.collectAsStateWithLifecycle()
    val voices by voice.voices.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val micAvailable = remember { voice.micAvailable }
    val en = s.voiceLang.startsWith("en")

    // ปิดไมค์/หยุดเสียง/คืน TTS ทุกครั้งที่หน้าถูกซ่อน (ปิดหน้าจอ สลับแอป ออกจากหน้า)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { voice.shutdown() }
    DisposableEffect(Unit) { onDispose { voice.shutdown() } }

    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) voice.startListening() else voice.onPermissionDenied()
    }
    fun startMic() {
        // ขอสิทธิ์เฉพาะตอนที่ผู้ใช้กดไมค์ ไม่ขอตอนเปิดแอป
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) voice.startListening()
        else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun onMicTap() = when (phase) {
        VPhase.LISTENING -> voice.stopListening()
        VPhase.RECOGNIZING, VPhase.THINKING -> voice.cancel()
        else -> startMic()          // IDLE / ERROR / SPEAKING (พูดทับ = คำสั่งใหม่ หยุดเสียงเดิมทันที)
    }

    // จากปุ่มไมค์บน Popup: รอให้หน้าแสดงพร้อม (RESUMED) แล้วเริ่มฟังครั้งเดียว
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(VoiceLaunch.tick) {
        owner.lifecycle.withResumed { }
        if (VoiceLaunch.consume() && voice.phase.value != VPhase.LISTENING) startMic()
    }

    // เปิดหน้าตามคำสั่ง หลังอ่านคำตอบจบ (มีเวลาสำรอง กัน TTS ค้าง)
    LaunchedEffect(route, phase) {
        val r = route
        if (r != null && phase != VPhase.SPEAKING) { voice.consumeRoute(); go(r) }
    }
    LaunchedEffect(route) {
        if (route != null) { delay(6000); voice.route.value?.let { voice.consumeRoute(); go(it) } }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            PageHeader(
                "Voice Assistant", "กดไมค์เพื่อพูด • ตอบจากข้อมูลจริงในเครื่อง", onBack = back,
                trailing = {
                    Row {
                        IconButton(onClick = { voice.setMuted(!s.voiceMuted) }) {
                            Icon(if (s.voiceMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp, if (s.voiceMuted) "เปิดเสียงตอบ" else "ปิดเสียงตอบ",
                                tint = if (s.voiceMuted) Danger else Purple)
                        }
                        IconButton(onClick = { showSettings = !showSettings }) { Icon(Icons.Outlined.Tune, "ตั้งค่าเสียง") }
                    }
                }
            )
        }

        item {
            AnimatedVisibility(showSettings, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                VoiceSettings(s, mainVm, voice, voices)
            }
        }

        // ---------- ไมค์ + คลื่นเสียง ----------
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                MicOrb(phase, { voice.level.floatValue }, micAvailable, ::onMicTap)
                Spacer(Modifier.height(4.dp))
                Waveform(phase, { voice.level.floatValue }, Modifier.fillMaxWidth().height(56.dp))
                Text(
                    when (phase) {
                        VPhase.IDLE -> if (micAvailable) "แตะไมค์เพื่อเริ่มพูด" else "เครื่องนี้ไม่มีบริการรู้จำเสียง — พิมพ์คำสั่งแทนได้"
                        VPhase.LISTENING -> "กำลังฟัง… แตะไมค์อีกครั้งเมื่อพูดจบ"
                        VPhase.RECOGNIZING -> "กำลังประมวลผลเสียง… (แตะเพื่อยกเลิก)"
                        VPhase.THINKING -> "กำลังหาคำตอบ… (แตะเพื่อยกเลิก)"
                        VPhase.SPEAKING -> "กำลังอ่านคำตอบ • แตะไมค์เพื่อพูดคำสั่งใหม่"
                        VPhase.ERROR -> "เกิดข้อผิดพลาด"
                    },
                    color = if (phase == VPhase.ERROR) Danger else Muted, fontSize = 13.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp)
                )
                AnimatedVisibility(phase == VPhase.LISTENING) {
                    TextButton(onClick = { voice.cancel() }) { Icon(Icons.Outlined.Close, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("หยุดการฟัง (ยกเลิก)") }
                }
            }
        }

        // ---------- ข้อความคำสั่ง (แก้ไข/ยกเลิกได้) ----------
        item {
            GlassCard(Modifier.fillMaxWidth().animateContentSize()) {
                Text("คำสั่งของคุณ", fontWeight = FontWeight.SemiBold)
                Text(if (en) "Language: English" else "ภาษาที่ฟัง: ไทย", color = Muted, fontSize = 11.sp)
                OutlinedTextField(
                    value = command, onValueChange = { voice.editCommand(it) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp), maxLines = 3,
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text("ข้อความที่ได้ยินจะขึ้นที่นี่ แก้ไขได้ หรือพิมพ์คำสั่งเอง") },
                    trailingIcon = {
                        if (command.isNotEmpty()) IconButton(onClick = { voice.cancel() }) { Icon(Icons.Outlined.Close, "ล้างคำสั่ง") }
                    }
                )
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PButton(
                        "ส่งคำสั่ง", { voice.submit(command) }, icon = Icons.AutoMirrored.Outlined.Send,
                        enabled = command.isNotBlank() && phase != VPhase.LISTENING && phase != VPhase.THINKING && phase != VPhase.RECOGNIZING
                    )
                    if (awaiting) Text("ตรวจ/แก้ไขแล้วกดส่ง", color = Muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
        }

        // ---------- ข้อผิดพลาด ----------
        item {
            AnimatedVisibility(error != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                val e = error
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(e?.message.orEmpty(), color = Danger, fontSize = 13.sp)
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (e?.permission == true) {
                            PButton("เปิดการตั้งค่าแอป", {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }, icon = Icons.Outlined.Settings)
                            PButton("ลองอีกครั้ง", { startMic() }, filled = false)
                        } else if (e?.ttsMissing != true && micAvailable) {
                            PButton("ลองอีกครั้ง", { startMic() }, icon = Icons.Outlined.Mic)
                        }
                    }
                }
            }
        }

        // ---------- คำตอบ AI ----------
        item {
            AnimatedVisibility(answer.isNotBlank(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.AutoAwesome, null, tint = Purple, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("คำตอบ", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { clipboard.setText(AnnotatedString(answer)) }, Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.ContentCopy, "คัดลอกคำตอบ", Modifier.size(18.dp))
                        }
                    }
                    Text(answer, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PButton("เล่นอีกครั้ง", { voice.replay() }, icon = Icons.Outlined.PlayArrow, enabled = phase != VPhase.SPEAKING)
                        PButton("หยุดเสียง", { voice.stopSpeaking() }, icon = Icons.Outlined.Stop, filled = false, enabled = phase == VPhase.SPEAKING)
                    }
                    if (s.voiceMuted) Text("ปิดเสียงตอบอยู่ — กดไอคอนลำโพงด้านบนเพื่อเปิด หรือกด \"เล่นอีกครั้ง\" เพื่อฟังครั้งนี้", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        // ---------- ตัวอย่างคำสั่ง (ส่งผ่านเส้นทางเดียวกับเสียง ไม่ใช้ไมค์) ----------
        item {
            Text("ลองสั่ง (แตะเพื่อส่งโดยไม่ใช้ไมค์)", color = Muted, fontSize = 12.sp)
            LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(if (en) EXAMPLES_EN else EXAMPLES_TH) { q ->
                    AssistChip(onClick = { voice.submit(q) }, label = { Text(q, fontSize = 12.sp) },
                        enabled = phase != VPhase.LISTENING)
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("ความเป็นส่วนตัว", fontWeight = FontWeight.SemiBold)
                Text(
                    "• ไมค์เปิดเฉพาะตอนที่คุณกดปุ่มไมค์ และปิดทันทีเมื่อพูดจบ/ออกจากหน้า/ปิดหน้าจอ ไม่มีการฟังเบื้องหลัง\n" +
                        "• แอปไม่บันทึกไฟล์เสียง ได้รับเฉพาะข้อความผลรู้จำเสียงจากระบบ — บางเครื่อง ตัวรู้จำเสียงของระบบ (เช่น Google) อาจส่งเสียงไปประมวลผลออนไลน์ เปิด \"รู้จำเสียงบนเครื่อง\" ในตั้งค่าเสียงถ้าเครื่องรองรับ\n" +
                        "• คำสั่งเกี่ยวกับแจ้งเตือน (นับ/อ่าน/สำคัญ/ตอบกลับ) ค้นจากฐานข้อมูลในเครื่องและไม่ส่งออกอินเทอร์เน็ต\n" +
                        "• คำถามทั่วไปจะส่งไป AI Backend เฉพาะเมื่อคุณเปิด AI และรับทราบการส่งข้อมูลแล้ว (เหมือนหน้า AI Assistant)\n" +
                        "• เครื่องล็อกอยู่และไม่ได้อนุญาตแสดงบนหน้าล็อก → จะไม่อ่านเนื้อหาข้อความ",
                    color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun VoiceSettings(s: AppSettings, mainVm: MainViewModel, voice: VoiceViewModel, voices: List<com.aismart.summarypro.voice.TtsVoice>) {
    var menu by remember { mutableStateOf(false) }
    GlassCard(Modifier.fillMaxWidth()) {
        Text("ภาษาที่ฟังคำสั่ง", fontWeight = FontWeight.SemiBold)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = s.voiceLang == "th-TH", onClick = { voice.setLang("th-TH") }, label = { Text("ไทย") })
            FilterChip(selected = s.voiceLang == "en-US", onClick = { voice.setLang("en-US") }, label = { Text("English") })
        }
        Text("เสียงตอบเลือกภาษาไทย/อังกฤษอัตโนมัติตามข้อความคำตอบ", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(8.dp))
        SliderRow("ความเร็วเสียงพูด", s.voiceRatePct, 50..200, "%") { mainVm.put(K.voiceRatePct, it) }
        Box {
            PButton(
                if (s.voiceName.isEmpty()) "เสียง: ค่าเริ่มต้นของเครื่อง" else "เสียง: ${voices.firstOrNull { it.name == s.voiceName }?.label ?: "ที่เลือกไว้"}",
                { voice.prepareTts(); voice.refreshVoices(); menu = true }, Modifier.fillMaxWidth(), icon = Icons.Outlined.RecordVoiceOver, filled = false
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("ค่าเริ่มต้นของเครื่อง") }, onClick = { mainVm.put(K.voiceName, ""); menu = false })
                if (voices.isEmpty()) DropdownMenuItem(text = { Text("ไม่พบเสียงเพิ่มเติม (หรือกำลังโหลด)", color = Muted) }, onClick = { voice.refreshVoices() })
                voices.forEach { v -> DropdownMenuItem(text = { Text(v.label) }, onClick = { mainVm.put(K.voiceName, v.name); menu = false }) }
            }
        }
        Spacer(Modifier.height(4.dp))
        ToggleRow("ส่งคำสั่งอัตโนมัติเมื่อพูดจบ", "ปิด = รอให้คุณตรวจ/แก้ไขแล้วกดส่งเอง", s.voiceAutoSend) { mainVm.put(K.voiceAutoSend, it) }
        ToggleRow("รู้จำเสียงบนเครื่อง (ถ้ารองรับ)", "ลดการส่งเสียงออกอินเทอร์เน็ต อาจใช้ไม่ได้บางภาษา/บางเครื่อง", s.voiceOffline) { mainVm.put(K.voiceOffline, it) }
        ToggleRow("ปิดเสียงตอบ", "แสดงคำตอบเป็นข้อความอย่างเดียว", s.voiceMuted) { voice.setMuted(it) }
    }
}

// ======================================================================
// ปุ่มไมค์ + เอฟเฟกต์ (Canvas — อ่านระดับเสียง/เฟสในขั้นตอน draw จึงไม่ Recompose ทุกเฟรม; ปิด Animation แล้วไม่สร้าง transition เลย)
// ======================================================================
@Composable
private fun MicOrb(phase: VPhase, level: () -> Float, enabled: Boolean, onClick: () -> Unit) {
    val busy = phase == VPhase.RECOGNIZING || phase == VPhase.THINKING
    val live = (phase == VPhase.LISTENING || phase == VPhase.SPEAKING) && Motion.enabled
    val tint = when (phase) { VPhase.ERROR -> Danger; VPhase.SPEAKING -> Blue; else -> Purple }
    val pulse: State<Float> = if (live) {
        rememberInfiniteTransition(label = "pulse").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "p"
        )
    } else remember { mutableStateOf(0f) }

    Box(Modifier.size(184.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val base = 66.dp.toPx()
            if (live) {
                for (k in 0..1) {
                    val p = (pulse.value + k * 0.5f) % 1f
                    drawCircle(tint.copy(alpha = (1f - p) * 0.30f), radius = base * (1f + 0.32f * p) + level() * 14.dp.toPx())
                }
            } else if (phase == VPhase.LISTENING) {
                drawCircle(tint.copy(alpha = 0.18f), radius = base * 1.2f)
            }
        }
        Box(
            Modifier.size(132.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(tint, tint.copy(alpha = 0.55f), Blue.copy(alpha = 0.8f))))
                .clickable(enabled = enabled || phase != VPhase.IDLE, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                when (phase) {
                    VPhase.LISTENING -> Icons.Outlined.Stop
                    VPhase.RECOGNIZING, VPhase.THINKING -> Icons.Outlined.Close
                    VPhase.SPEAKING -> Icons.Outlined.GraphicEq
                    VPhase.ERROR -> Icons.Outlined.MicOff
                    else -> if (enabled) Icons.Outlined.Mic else Icons.Outlined.MicOff
                },
                when (phase) { VPhase.LISTENING -> "หยุดฟังและส่งคำสั่ง"; VPhase.RECOGNIZING, VPhase.THINKING -> "ยกเลิก"; else -> "กดเพื่อพูด" },
                Modifier.size(52.dp), tint = Color.White
            )
        }
        if (busy) CircularProgressIndicator(Modifier.size(152.dp), color = tint, strokeWidth = 3.dp)
    }
}

@Composable
private fun Waveform(phase: VPhase, level: () -> Float, modifier: Modifier) {
    val active = (phase == VPhase.LISTENING || phase == VPhase.SPEAKING) && Motion.enabled
    val color = if (phase == VPhase.SPEAKING) Blue else Purple
    val ph: State<Float> = if (active) {
        rememberInfiniteTransition(label = "wave").animateFloat(
            initialValue = 0f, targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "ph"
        )
    } else remember { mutableStateOf(0f) }

    Canvas(modifier) {
        val n = 30
        val gap = size.width / n
        val bw = gap * 0.5f
        val mid = size.height / 2f
        // ตอนฟัง: ความสูงตามระดับเสียงไมค์จริง; ตอนอ่านคำตอบ: คลื่นตกแต่ง (TTS ไม่ส่งระดับเสียงให้แอป)
        val lv = when (phase) { VPhase.LISTENING -> level(); VPhase.SPEAKING -> 0.55f; else -> 0f }
        for (i in 0 until n) {
            val w = if (active) (sin(ph.value + i * 0.45f) * 0.5f + 0.5f) else 0.2f
            val env = sin(PI * (i + 0.5) / n).toFloat()
            val amp = (0.08f + lv * 0.92f * w) * env
            val h = (size.height * amp).coerceAtLeast(3.dp.toPx())
            drawRoundRect(
                color.copy(alpha = 0.35f + 0.65f * amp.coerceIn(0f, 1f)),
                topLeft = Offset(i * gap + (gap - bw) / 2f, mid - h / 2f),
                size = Size(bw, h), cornerRadius = CornerRadius(bw / 2f)
            )
        }
    }
}
