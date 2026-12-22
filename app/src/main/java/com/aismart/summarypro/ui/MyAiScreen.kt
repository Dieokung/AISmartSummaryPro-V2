package com.aismart.summarypro.ui

import android.Manifest
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.aismart.summarypro.data.Prefs
import com.aismart.summarypro.voice.SpeechInput
import com.aismart.summarypro.voice.SpeechOutput
import com.aismart.summarypro.voice.SttError
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.aismart.summarypro.data.MyAi

/** ภาพจิบิตามสถานะ ถ้าไม่มีใช้ IDLE */
@Composable
fun Chibi(state: String, version: Int = 0) {
    if (MyAi.num("chibi", 1) == 0) return
    if (MyAi.num("show_$state", 1) == 0) return
    val align = when (MyAi.num("pos", 1)) { 0 -> Alignment.CenterStart; 2 -> Alignment.CenterEnd; else -> Alignment.Center }
    val anim = MyAi.num("anim", 1) == 1
    val scale = remember { Animatable(1f) }
    LaunchedEffect(state) { if (anim) { scale.snapTo(0.9f); scale.animateTo(1f, tween(200)) } }
    Box(Modifier.fillMaxWidth(), contentAlignment = align) {
    Crossfade(state, animationSpec = if (anim) tween(200) else snap(), label = "chibi") { s ->
        val bmp = remember(s, version) {
            val f = MyAi.image(s).takeIf { it.exists() } ?: MyAi.image("IDLE")
            MyAi.bitmap(f)?.asImageBitmap()
        }
        if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(MyAi.num("size", 96).dp).graphicsLayer {
            scaleX = scale.value; scaleY = scale.value; alpha = MyAi.num("alpha", 100) / 100f
        })
    }
    }
}

@Composable
private fun Toggle(label: String, key: String, def: Int) {
    var on by remember { mutableStateOf(MyAi.num(key, def) == 1) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f))
        Switch(on, { on = it; MyAi.setNum(key, if (it) 1 else 0) })
    }
}

@Composable
private fun Level(label: String, key: String, def: Int, range: ClosedFloatingPointRange<Float>) {
    var v by remember { mutableIntStateOf(MyAi.num(key, def)) }
    Text("$label: $v")
    Slider(v.toFloat(), { v = it.toInt() }, valueRange = range, onValueChangeFinished = { MyAi.setNum(key, v) })
}

@Composable
fun MyAiScreen(onVoice: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    var target by remember { mutableStateOf("IDLE") }
    var preview by remember { mutableStateOf("IDLE") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && MyAi.import(target, uri)) { if (target != "PROFILE") preview = target; version++ }
    }
    Page("AI ของฉัน") {
        item {
            Column {
                Toggle("อนุญาตให้ส่งข้อมูลนี้ให้ AI", "share", 0)
                MyAi.fields.forEach { (key, label) ->
                    var t by remember(version) { mutableStateOf(MyAi.text(key)) }
                    OutlinedTextField(t, { t = it.take(300); MyAi.setText(key, t) }, Modifier.fillMaxWidth(), label = { Text(label) })
                }
            }
        }
        item {
            Column {
                val photo = remember(version) { MyAi.bitmap(MyAi.image("PROFILE"))?.asImageBitmap() }
                if (photo != null) Image(photo, "รูปโปรไฟล์", Modifier.size(80.dp))
                Row {
                    TextButton({ target = "PROFILE"; pick.launch(arrayOf("image/*")) }) { Text("เลือกรูปโปรไฟล์") }
                    TextButton({ MyAi.image("PROFILE").delete(); version++ }) { Text("ลบ") }
                }
                TextButton({ MyAi.fields.forEach { MyAi.setText(it.first, "") }; version++ }) { Text("ลบข้อมูลโปรไฟล์ทั้งหมด") }
                TextButton(onVoice) { Text("ภาษา เสียง ความเร็ว อ่านอัตโนมัติ") }
                VoiceTest()
            }
        }
        item {
            Column {
                Level("ระดับเสียงแหลม (Pitch %)", "pitch", 100, 50f..200f)
                Level("ความดังเสียง AI (%)", "volume", 100, 0f..100f)
            }
        }
        item {
            Column {
                Toggle("แสดงจิบิใน Popup", "chibi", 1)
                Toggle("แอนิเมชัน", "anim", 1)
                Level("ขนาดจิบิ", "size", 96, 48f..160f)
                Level("ความทึบ (%)", "alpha", 100, 20f..100f)
                Level("ตำแหน่ง: 0 ซ้าย 1 กลาง 2 ขวา", "pos", 1, 0f..2f)
                Row {
                    (0..2).forEach { p ->
                        TextButton({ MyAi.setNum("preset", p); version++ }) {
                            Text(if (MyAi.num("preset", 0) == p && version >= 0) "● ชุด ${p + 1}" else "ชุด ${p + 1}")
                        }
                    }
                }
                TextButton({
                    val src = MyAi.image(preview)
                    if (src.exists()) STATES.filter { it != preview }.forEach { src.copyTo(MyAi.image(it), overwrite = true) }
                    version++
                }) { Text("ใช้รูป $preview กับทุกสถานะ") }
                Chibi(preview, version)
                STATES.forEach { s ->
                    Toggle("แสดงสถานะ $s", "show_$s", 1)
                    Row {
                        TextButton({ preview = s }) { Text(s) }
                        TextButton({ target = s; pick.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }) { Text("เลือกรูป") }
                        TextButton({ MyAi.image(s).delete(); version++ }) { Text("ลบ") }
                    }
                }
            }
        }
    }
}

private val STATES = listOf("IDLE", "LISTENING", "THINKING", "SPEAKING", "HAPPY", "ERROR")

/** ทดสอบไมค์ (แสดงข้อความที่ได้ยิน ไม่ส่งให้ AI) และลองฟังเสียง TTS */
@Composable
private fun VoiceTest() {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var heard by remember { mutableStateOf("") }
    val stt = remember {
        SpeechInput(ctx, object : SpeechInput.Callback {
            override fun onReady() { heard = "กำลังฟัง…" }
            override fun onLevel(level: Float) {}
            override fun onPartial(text: String) { heard = text }
            override fun onSpeechEnded() {}
            override fun onFinal(text: String) { heard = "ได้ยินว่า: $text" }
            override fun onError(e: SttError) { heard = "ทดสอบไม่สำเร็จ: $e" }
        })
    }
    val tts = remember {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        SpeechOutput(ctx, { r -> main.post { r() } }, object : SpeechOutput.Callback {
            override fun onReadyChanged(ready: Boolean, unavailable: Boolean) { if (unavailable) heard = "เครื่องไม่มีบริการ TTS" }
            override fun onStart() {}
            override fun onDone() {}
            override fun onFail(noLanguage: Boolean) { heard = "อ่านออกเสียงไม่สำเร็จ" }
        })
    }
    DisposableEffect(Unit) { onDispose { stt.release(); tts.release() } }
    fun listen() { tts.stop(); scope.launch { val s = Prefs(ctx).current(); stt.start(s.voiceLang, s.voiceOffline) } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) listen() else heard = "ไม่ได้รับสิทธิ์ไมโครโฟน"
    }
    Row {
        TextButton({ permission.launch(Manifest.permission.RECORD_AUDIO) }) { Text("ทดสอบไมค์") }
        TextButton({
            stt.release()
            scope.launch { val s = Prefs(ctx).current(); tts.speak("สวัสดีครับ นี่คือเสียงทดสอบ", s.voiceRatePct / 100f, s.voiceName) }
        }) { Text("ลองฟังเสียง") }
        TextButton({ stt.release(); tts.stop() }) { Text("หยุด") }
    }
    if (heard.isNotBlank()) Text(heard)
}
