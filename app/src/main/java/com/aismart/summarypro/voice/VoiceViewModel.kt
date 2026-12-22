package com.aismart.summarypro.voice

import android.media.AudioFocusRequest
import android.media.AudioManager
import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableFloatStateOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aismart.summarypro.data.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

enum class VPhase { IDLE, LISTENING, RECOGNIZING, THINKING, SPEAKING, ERROR }

/** ข้อผิดพลาดที่แสดงบนหน้าจอ: permission = ต้องมีปุ่มไปเปิดสิทธิ์, retry = ลองกดไมค์ใหม่ได้ */
data class VoiceError(val message: String, val permission: Boolean = false, val ttsMissing: Boolean = false)

/**
 * ผู้ควบคุมผู้ช่วยเสียง (Push-to-Talk)
 * ผูกกับหน้า Voice: หน้าจอเรียก [shutdown] เมื่อออกจากหน้า/แอปไปเบื้องหลัง → คืนไมค์และ TTS ทันที
 * ไม่มี Service/Thread ค้าง ไม่เปิดไมค์เอง — เริ่มฟังได้จาก [startListening] ที่ผู้ใช้กดเท่านั้น
 */
class VoiceViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val prefs = Prefs(ctx)
    private val main = Handler(Looper.getMainLooper())

    private val _phase = MutableStateFlow(VPhase.IDLE)
    val phase: StateFlow<VPhase> = _phase.asStateFlow()

    /** ข้อความที่ตรวจจับได้/แก้ไขได้ (ช่องแก้ไขในหน้าจอ) */
    private val _command = MutableStateFlow("")
    val command: StateFlow<String> = _command.asStateFlow()

    /** true = คำสั่งรอผู้ใช้กดส่ง (ปิดส่งอัตโนมัติ หรือผู้ใช้แก้ไขอยู่) */
    private val _awaitingSend = MutableStateFlow(false)
    val awaitingSend: StateFlow<Boolean> = _awaitingSend.asStateFlow()

    private val _answer = MutableStateFlow("")
    val answer: StateFlow<String> = _answer.asStateFlow()

    private val _error = MutableStateFlow<VoiceError?>(null)
    val error: StateFlow<VoiceError?> = _error.asStateFlow()

    private val _voices = MutableStateFlow<List<TtsVoice>>(emptyList())
    val voices: StateFlow<List<TtsVoice>> = _voices.asStateFlow()

    /** ระดับเสียงไมค์ 0..1 — อ่านในขั้นตอน draw เท่านั้น (ไม่ทำให้ Recompose ทุกเฟรม) */
    val level = mutableFloatStateOf(0f)

    /** หน้าที่ต้องเปิดตามคำสั่ง (หน้าจอใช้แล้วเรียก [consumeRoute]) */
    private val _route = MutableStateFlow<String?>(null)
    val route: StateFlow<String?> = _route.asStateFlow()

    private var lastSpoken = ""
    private var job: Job? = null
    private var startJob: Job? = null
    private var userStopped = false

    private val stt = SpeechInput(app, object : SpeechInput.Callback {
        override fun onReady() { /* ไมค์พร้อมแล้ว */ }
        override fun onLevel(level: Float) { this@VoiceViewModel.level.floatValue = this@VoiceViewModel.level.floatValue * 0.55f + level * 0.45f }
        override fun onPartial(text: String) { _command.value = text }
        override fun onSpeechEnded() { if (_phase.value == VPhase.LISTENING) _phase.value = VPhase.RECOGNIZING; level.floatValue = 0f }
        override fun onFinal(text: String) { level.floatValue = 0f; onRecognized(text) }
        override fun onError(e: SttError) { level.floatValue = 0f; onSttError(e) }
    })

    private val tts = SpeechOutput(app, { r -> main.post { r() } }, object : SpeechOutput.Callback {
        override fun onReadyChanged(ready: Boolean, unavailable: Boolean) {
            if (unavailable) _error.value = VoiceError("เครื่องนี้ไม่มีบริการอ่านออกเสียง (TTS) ที่ใช้งานได้ — ยังแสดงคำตอบเป็นข้อความได้ตามปกติ", ttsMissing = true)
            else refreshVoices()
        }
        override fun onStart() { if (_phase.value != VPhase.LISTENING) _phase.value = VPhase.SPEAKING }
        override fun onDone() { if (_phase.value == VPhase.SPEAKING) _phase.value = VPhase.IDLE }
        override fun onFail(noLanguage: Boolean) {
            if (_phase.value == VPhase.SPEAKING || _phase.value == VPhase.THINKING) _phase.value = VPhase.IDLE
            _error.value = VoiceError(
                if (noLanguage) "เครื่องไม่มีข้อมูลเสียงของภาษานี้ ติดตั้งได้ที่ ตั้งค่าเครื่อง > ภาษา > ข้อความเป็นคำพูด — ยังอ่านคำตอบเป็นข้อความได้"
                else "อ่านออกเสียงไม่สำเร็จ ลองกดเล่นอีกครั้ง",
                ttsMissing = noLanguage
            )
        }
    })

    val micAvailable: Boolean get() = stt.isAvailable()

    // ---------------- Audio Focus: พักเสียงแอปอื่นระหว่างฟัง/พูด ----------------
    private val audio = app.getSystemService(AudioManager::class.java)
    private var focus: AudioFocusRequest? = null

    init {
        viewModelScope.launch {
            _phase.collect {
                VoiceLaunch.listening = it == VPhase.LISTENING
                audioFocus(it == VPhase.LISTENING || it == VPhase.SPEAKING)
            }
        }
    }

    private fun audioFocus(want: Boolean) {
        if (want && focus == null) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setOnAudioFocusChangeListener { c -> if (c < 0) stopSpeaking() }
                .build().also { audio.requestAudioFocus(it) }
        } else if (!want) {
            focus?.let { audio.abandonAudioFocusRequest(it) }
            focus = null
        }
    }

    // ---------------- Push-to-Talk ----------------

    /** เรียกหลังผู้ใช้กดไมค์และมีสิทธิ์ RECORD_AUDIO แล้วเท่านั้น */
    fun startListening() {
        startJob?.cancel()                 // กันไมค์เปิดหลังผู้ใช้ออกจากหน้าไปแล้ว
        startJob = viewModelScope.launch {
            val s = prefs.current()
            stopSpeaking()                    // คำสั่งใหม่ → หยุดเสียงเดิมทันที (กันไมค์รับเสียงตัวเอง)
            job?.cancel()
            _error.value = null
            _answer.value = ""
            _command.value = ""
            _awaitingSend.value = false
            userStopped = false
            level.floatValue = 0f
            _phase.value = VPhase.LISTENING
            stt.start(s.voiceLang, s.voiceOffline)
        }
    }

    /** กดหยุดฟัง: ใช้ที่ได้ยินมาจนถึงตอนนี้ */
    fun stopListening() {
        if (_phase.value != VPhase.LISTENING) return
        userStopped = true
        _phase.value = VPhase.RECOGNIZING
        stt.stopListening()
    }

    /** ยกเลิกทุกอย่าง: ไมค์ + กำลังประมวลผล + เสียงพูด */
    fun cancel() {
        startJob?.cancel()
        job?.cancel(); job = null
        stt.release()
        tts.stop()
        level.floatValue = 0f
        _awaitingSend.value = false
        _command.value = ""
        _phase.value = VPhase.IDLE
    }

    private fun onRecognized(text: String) {
        _command.value = text
        viewModelScope.launch {
            if (prefs.current().voiceAutoSend) submit(text) else { _awaitingSend.value = true; _phase.value = VPhase.IDLE }
        }
    }

    private fun onSttError(e: SttError) {
        // ผู้ใช้กดหยุดโดยยังไม่ได้พูด/ไม่มีผล ไม่ถือเป็นข้อผิดพลาดร้ายแรง
        if (userStopped && (e == SttError.NO_MATCH || e == SttError.NO_SPEECH)) {
            _phase.value = VPhase.IDLE
            if (_command.value.isNotBlank()) _awaitingSend.value = true
            return
        }
        val msg = when (e) {
            SttError.NO_PERMISSION -> VoiceError("ยังไม่ได้อนุญาตใช้ไมโครโฟน — แอปจะไม่เปิดไมค์จนกว่าคุณอนุญาตและกดปุ่มไมค์เอง", permission = true)
            SttError.UNAVAILABLE -> VoiceError("เครื่องนี้ไม่มีบริการรู้จำเสียง (Speech Recognition) ที่ใช้งานได้ — พิมพ์คำสั่งในช่องข้อความแทนได้")
            SttError.NETWORK -> VoiceError("รู้จำเสียงต้องใช้อินเทอร์เน็ต (หรือเปิด \"รู้จำเสียงบนเครื่อง\" ถ้าเครื่องรองรับ) — พิมพ์คำสั่งในช่องข้อความแทนได้ และคำสั่งที่ใช้ข้อมูลในเครื่องยังทำงานได้")
            SttError.NO_SPEECH -> VoiceError("ไม่ได้ยินเสียงพูด ลองกดไมค์แล้วพูดอีกครั้ง")
            SttError.NO_MATCH -> VoiceError("ฟังไม่เข้าใจ ลองพูดให้ชัดขึ้นหรือเปลี่ยนภาษาที่ฟัง")
            SttError.BUSY -> VoiceError("ตัวรู้จำเสียงยังไม่ว่าง รอสักครู่แล้วลองใหม่")
            SttError.AUDIO -> VoiceError("เปิดไมโครโฟนไม่ได้ (อาจถูกแอปอื่นใช้อยู่) ลองใหม่อีกครั้ง")
            SttError.LANGUAGE -> VoiceError("เครื่องไม่รองรับการรู้จำเสียงภาษานี้ ลองเปลี่ยนภาษาที่ฟัง")
            SttError.OTHER -> VoiceError("รู้จำเสียงไม่สำเร็จ ลองใหม่อีกครั้ง")
        }
        stt.release()
        _error.value = msg
        _phase.value = VPhase.ERROR
    }

    /** ผู้ใช้ปฏิเสธสิทธิ์ไมค์ (เรียกจากหน้าจอ) */
    fun onPermissionDenied() {
        _error.value = VoiceError("ไม่ได้รับอนุญาตให้ใช้ไมโครโฟน จึงฟังคำสั่งเสียงไม่ได้ — พิมพ์คำสั่งแทนได้ หรือเปิดสิทธิ์ที่การตั้งค่าแอป", permission = true)
        _phase.value = VPhase.ERROR
    }

    // ---------------- ประมวลผลคำสั่ง ----------------

    /** ส่งคำสั่ง (จากเสียงที่แก้แล้ว จากช่องพิมพ์ หรือจากชิปตัวอย่าง — ใช้เส้นทางเดียวกันทั้งหมด) */
    fun submit(text: String) {
        val q = text.trim().take(500)
        if (q.isEmpty()) return
        stt.release()
        stopSpeaking()
        job?.cancel()
        _command.value = q
        _awaitingSend.value = false
        _error.value = null
        _answer.value = ""
        _phase.value = VPhase.THINKING
        job = viewModelScope.launch {
            val s = prefs.current()
            val en = s.voiceLang.startsWith("en")
            val a = try {
                VoiceBrain.answer(ctx, s, q, en)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                VoiceAnswer("ประมวลผลคำสั่งไม่สำเร็จ ลองใหม่อีกครั้ง", isError = true)
            }
            if (VoiceParser.parse(q) == VoiceIntent.Stop) { _phase.value = VPhase.IDLE; return@launch }
            if (a.isError) _error.value = VoiceError(a.text) else _answer.value = a.text
            a.route?.let { _route.value = it }
            _phase.value = VPhase.IDLE
            if (!s.voiceMuted && a.text.isNotBlank() && !a.isError) speak(a.text, s)
        }
    }

    fun editCommand(t: String) { _command.value = t.take(500); _awaitingSend.value = t.isNotBlank() }

    fun consumeRoute() { _route.value = null }

    // ---------------- เสียงตอบกลับ ----------------

    private suspend fun speak(text: String, s: AppSettings) {
        lastSpoken = text
        _phase.value = VPhase.SPEAKING
        val ok = tts.speak(text, s.voiceRatePct / 100f, s.voiceName)
        if (!ok) { if (_phase.value == VPhase.SPEAKING) _phase.value = VPhase.IDLE }
    }

    /** ปุ่ม "เล่นอีกครั้ง" */
    fun replay() {
        val text = _answer.value.ifBlank { lastSpoken }
        if (text.isBlank()) return
        viewModelScope.launch {
            stt.release(); level.floatValue = 0f
            _error.value = null
            speak(text, prefs.current())
        }
    }

    fun stopSpeaking() {
        tts.stop()
        if (_phase.value == VPhase.SPEAKING) _phase.value = VPhase.IDLE
    }

    fun setMuted(m: Boolean) { viewModelScope.launch { prefs.set(K.voiceMuted, m) }; if (m) stopSpeaking() }

    /** เตรียม TTS เมื่อเปิดหน้า (สร้างเมื่อใช้งานเท่านั้น) เพื่อให้รายการเสียงพร้อมในตัวเลือก */
    fun prepareTts() { tts.ensure() }

    fun refreshVoices() {
        viewModelScope.launch { _voices.value = tts.voicesFor(prefs.current().voiceLang) }
    }

    fun setLang(lang: String) {
        viewModelScope.launch { prefs.edit { it[K.voiceLang] = lang; it[K.voiceName] = "" }; refreshVoices() }
    }

    // ---------------- Lifecycle ----------------

    /** ออกจากหน้า/แอปไปเบื้องหลัง: ปิดไมค์ หยุดเสียง คืน Engine ทั้งสอง (สร้างใหม่เมื่อกลับมาใช้) */
    fun shutdown() {
        startJob?.cancel()
        job?.cancel(); job = null
        stt.release()
        tts.release()
        VoiceLaunch.listening = false
        level.floatValue = 0f
        _awaitingSend.value = false
        if (_phase.value != VPhase.ERROR) _phase.value = VPhase.IDLE
        _voices.value = emptyList()
    }

    override fun onCleared() {
        main.removeCallbacksAndMessages(null)
        VoiceLaunch.listening = false
        stt.release()
        tts.release()
        super.onCleared()
    }
}
