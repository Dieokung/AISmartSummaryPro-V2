package com.aismart.summarypro.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** สาเหตุที่รู้จำเสียงไม่สำเร็จ แยกให้หน้าจอแสดงข้อความ/ปุ่มที่ถูกต้อง */
enum class SttError {
    NO_PERMISSION, UNAVAILABLE, NETWORK, NO_SPEECH, NO_MATCH, BUSY, AUDIO, LANGUAGE, OTHER
}

/**
 * ตัวห่อ [SpeechRecognizer] ของระบบ — Push-to-Talk เท่านั้น (ไม่มี Always Listening / Wake Word)
 * - ต้องเรียกทุกเมธอดจาก Main Thread (ข้อกำหนดของ SpeechRecognizer)
 * - 1 ครั้งที่ [start] = ฟัง 1 ประโยค แล้วปล่อยตัวรู้จำเสียงทิ้งทันที ([release]) ไม่ถือ Resource ค้าง
 * - ไม่บันทึกไฟล์เสียง: แอปไม่ได้เปิด AudioRecord เอง ได้เฉพาะข้อความผลลัพธ์จากตัวรู้จำเสียงของระบบ
 *   (หมายเหตุ: ตัวรู้จำเสียงของระบบเช่น Google อาจส่งเสียงไปประมวลผลออนไลน์ ขึ้นกับเครื่อง/การตั้งค่า)
 */
class SpeechInput(context: Context, private val cb: Callback) {

    interface Callback {
        fun onReady()
        fun onLevel(level: Float)          // 0..1
        fun onPartial(text: String)
        fun onSpeechEnded()                // ผู้ใช้พูดจบ กำลังประมวลผลเสียง
        fun onFinal(text: String)
        fun onError(e: SttError)
    }

    private val app = context.applicationContext
    private var rec: SpeechRecognizer? = null
    private var gen = 0                    // ตัดผลลัพธ์ค้างจากรอบเก่า (หลัง cancel/release)

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(app)

    fun start(lang: String, preferOffline: Boolean) {
        release()
        if (!isAvailable()) { cb.onError(SttError.UNAVAILABLE); return }
        val myGen = ++gen
        val r = try { SpeechRecognizer.createSpeechRecognizer(app) } catch (e: Exception) { null }
        if (r == null) { cb.onError(SttError.UNAVAILABLE); return }
        r.setRecognitionListener(object : RecognitionListener {
            private fun live() = myGen == gen
            override fun onReadyForSpeech(params: Bundle?) { if (live()) cb.onReady() }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                // rmsdB ราว -2..10 → 0..1
                if (live()) cb.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            }
            override fun onBufferReceived(buffer: ByteArray?) {}   // ไม่เก็บเสียงดิบ
            override fun onEndOfSpeech() { if (live()) cb.onSpeechEnded() }
            override fun onError(error: Int) {
                if (!live()) return
                cb.onError(map(error))
            }
            override fun onResults(results: Bundle?) {
                if (!live()) return
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                if (t.isEmpty()) cb.onError(SttError.NO_MATCH) else cb.onFinal(t)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                if (!live()) return
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isNotBlank()) cb.onPartial(t)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        rec = r
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
        }
        try { r.startListening(i) } catch (e: Exception) { release(); cb.onError(SttError.OTHER) }
    }

    /** ผู้ใช้กดหยุดฟัง: ให้ตัวรู้จำเสียงสรุปผลจากที่ได้ยินแล้วส่ง onFinal/onError ตามปกติ */
    fun stopListening() { try { rec?.stopListening() } catch (_: Exception) {} }

    /** ยกเลิกทั้งหมด ทิ้งผลลัพธ์ และคืน Resource (ไมค์) ทันที */
    fun release() {
        gen++
        val r = rec ?: return
        rec = null
        try { r.cancel() } catch (_: Exception) {}
        try { r.destroy() } catch (_: Exception) {}
    }

    private fun map(code: Int): SttError = when (code) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SttError.NO_PERMISSION
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        SpeechRecognizer.ERROR_SERVER -> SttError.NETWORK
        SpeechRecognizer.ERROR_AUDIO -> SttError.AUDIO
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SttError.NO_SPEECH
        SpeechRecognizer.ERROR_NO_MATCH -> SttError.NO_MATCH
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT,
        10 /* TOO_MANY_REQUESTS */, 11 /* SERVER_DISCONNECTED */ -> SttError.BUSY
        12 /* LANGUAGE_NOT_SUPPORTED */, 13 /* LANGUAGE_UNAVAILABLE */ -> SttError.LANGUAGE
        else -> SttError.OTHER
    }
}
