package com.aismart.summarypro.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/** ตัวเลือกเสียง TTS ที่เครื่องมี (กรองตามภาษา) */
data class TtsVoice(val name: String, val label: String)

/**
 * ตัวห่อ [TextToSpeech] — สร้างเมื่อต้องใช้ ปล่อยเมื่อออกจากหน้า ([release]) เพื่อไม่ถือ RAM/Engine ค้าง
 * ทุกเมธอดเรียกจาก Main Thread; callback ของ UtteranceProgressListener มาจาก Thread อื่น จึงส่งต่อผ่าน [post]
 */
class SpeechOutput(context: Context, private val post: (() -> Unit) -> Unit, private val cb: Callback) {

    interface Callback {
        fun onReadyChanged(ready: Boolean, unavailable: Boolean)
        fun onStart()
        fun onDone()                 // อ่านครบทุกส่วน หรือถูกหยุด
        fun onFail(noLanguage: Boolean)
    }

    private val app = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready = false
    private var failedInit = false
    private var pending: (() -> Unit)? = null     // คำสั่งพูดที่มาก่อน Engine พร้อม
    private var token = 0                         // ตัด callback ของรอบเก่า
    private var remaining = 0

    val isReady get() = ready
    val isUnavailable get() = failedInit

    fun ensure() {
        if (tts != null || failedInit) return
        tts = try {
            TextToSpeech(app) { status ->
                post {
                    if (status == TextToSpeech.SUCCESS) {
                        ready = true
                        tts?.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                        )
                        tts?.setOnUtteranceProgressListener(listener)
                        cb.onReadyChanged(true, false)
                        pending?.invoke(); pending = null
                    } else {
                        failedInit = true; ready = false
                        tts?.shutdown(); tts = null
                        pending = null
                        cb.onReadyChanged(false, true)
                    }
                }
            }
        } catch (e: Exception) { failedInit = true; cb.onReadyChanged(false, true); null }
    }

    /** id ของ utterance = "u<token>_<ลำดับท่อน>" ใช้ตัด callback ที่มาจากรอบเก่า */
    private fun tokOf(id: String?): Int = id?.removePrefix("u")?.substringBefore('_')?.toIntOrNull() ?: -1

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            val t = tokOf(utteranceId)
            post { if (t == token) cb.onStart() }
        }
        override fun onDone(utteranceId: String?) {
            val t = tokOf(utteranceId)
            post { if (t == token && --remaining <= 0) cb.onDone() }
        }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) { fail(utteranceId, false) }
        override fun onError(utteranceId: String?, errorCode: Int) {
            // -8 = ERROR_NOT_INSTALLED_YET, -8/-4 มักเกิดจากไม่มีข้อมูลภาษา
            fail(utteranceId, errorCode == TextToSpeech.ERROR_NOT_INSTALLED_YET || errorCode == TextToSpeech.ERROR_INVALID_REQUEST)
        }
        private fun fail(id: String?, noLang: Boolean) {
            val t = tokOf(id)
            post { if (t == token) { remaining = 0; cb.onFail(noLang) } }
        }
    }

    /**
     * พูดข้อความ: ภาษาเลือกอัตโนมัติจากตัวอักษรในข้อความ (ไทย/อังกฤษ), rate = 0.5–2.0
     * คืน false ถ้าภาษานั้นไม่มีข้อมูลเสียงในเครื่อง (ผู้เรียกแสดงข้อความแทน)
     */
    fun speak(text: String, rate: Float, voiceName: String): Boolean {
        if (text.isBlank()) return true
        ensure()
        if (failedInit) return false
        val job = { doSpeak(text, rate, voiceName) }
        if (!ready) { pending = { job() }; return true }
        return job()
    }

    private fun doSpeak(text: String, rate: Float, voiceName: String): Boolean {
        val t = tts ?: return false
        val loc = if (isThai(text)) Locale("th", "TH") else Locale.US
        val r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            cb.onFail(true); return false
        }
        // เสียงที่ผู้ใช้เลือก ใช้เฉพาะเมื่อเป็นภาษาเดียวกับที่กำลังจะพูด
        if (voiceName.isNotEmpty()) {
            val v = try { t.voices?.firstOrNull { it.name == voiceName } } catch (e: Exception) { null }
            if (v != null && v.locale.language == loc.language) t.voice = v
        }
        t.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
        t.setPitch(com.aismart.summarypro.data.MyAi.num("pitch", 100) / 100f)
        val chunks = chunk(text, (try { TextToSpeech.getMaxSpeechInputLength() } catch (e: Exception) { 3900 }).coerceAtMost(900))
        token++
        remaining = chunks.size
        chunks.forEachIndexed { i, c ->
            val res = t.speak(c, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, com.aismart.summarypro.data.MyAi.num("volume", 100) / 100f) }, "u${token}_$i")
            if (res != TextToSpeech.SUCCESS) { cb.onFail(false); return false }
        }
        return true
    }

    /** หยุดเสียงทันที (ไม่เรียก onDone ของรอบเก่า) */
    fun stop() {
        token++
        remaining = 0
        pending = null
        try { tts?.stop() } catch (_: Exception) {}
    }

    /** เสียงที่เครื่องมีสำหรับภาษาไทย/อังกฤษ (ต้อง ensure() และพร้อมแล้ว) */
    fun voicesFor(lang: String): List<TtsVoice> {
        val t = tts ?: return emptyList()
        if (!ready) return emptyList()
        val code = lang.substringBefore('-')
        return try {
            (t.voices ?: emptySet<Voice>())
                .filter { it.locale.language == code && !it.isNetworkConnectionRequired }
                .sortedBy { it.name }
                .take(24)
                .mapIndexed { i, v -> TtsVoice(v.name, "${v.locale.displayName} #${i + 1}") }
        } catch (e: Exception) { emptyList() }
    }

    fun release() {
        token++
        remaining = 0
        pending = null
        ready = false
        try { tts?.stop() } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = null
        // failedInit คงไว้ เพื่อไม่ลองสร้างซ้ำถี่ ๆ ในหน้าเดียวกัน (รีเซ็ตเมื่อสร้างตัวใหม่)
    }

    companion object {
        fun isThai(s: String): Boolean {
            var th = 0; var lat = 0
            for (ch in s) {
                if (ch in '\u0E00'..'\u0E7F') th++ else if (ch in 'A'..'Z' || ch in 'a'..'z') lat++
            }
            return th > 0 && th >= lat / 3
        }

        /** แบ่งเป็นท่อนสั้นตามประโยค/บรรทัด (TTS มีขีดจำกัดความยาวต่อคำสั่ง) */
        fun chunk(text: String, max: Int): List<String> {
            val out = ArrayList<String>()
            val sb = StringBuilder()
            fun flush() { if (sb.isNotBlank()) out += sb.toString().trim(); sb.setLength(0) }
            text.split(Regex("(?<=[.!?。\\n])\\s*")).forEach { part ->
                if (part.isBlank()) return@forEach
                if (part.length > max) {
                    flush()
                    part.chunked(max).forEach { out += it }
                } else {
                    if (sb.length + part.length + 1 > max) flush()
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(part)
                }
            }
            flush()
            return if (out.isEmpty()) listOf(text.take(max)) else out
        }
    }
}
