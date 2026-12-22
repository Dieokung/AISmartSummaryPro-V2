package com.aismart.summarypro.voice

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * คำขอ "เปิดแล้วฟังทันที" จากปุ่มไมค์บน Popup — ใช้ได้ครั้งเดียว และอยู่ในหน่วยความจำของแอปเท่านั้น
 * (ไม่ส่งผ่าน Intent: แอปอื่นสั่งเปิดไมค์ไม่ได้ และหมุนจอ/Recompose ไม่เริ่มฟังซ้ำ)
 */
object VoiceLaunch {
    private const val TTL_MS = 5_000L
    private var requestedAt = 0L

    var tick by mutableIntStateOf(0)
        private set

    /** ให้ปุ่มไมค์บน Popup แสดงสถานะกำลังฟัง */
    var listening by mutableStateOf(false)

    fun request() {
        requestedAt = SystemClock.elapsedRealtime()
        tick++
    }

    fun consume(): Boolean {
        val ok = requestedAt != 0L && SystemClock.elapsedRealtime() - requestedAt < TTL_MS
        requestedAt = 0L
        return ok
    }
}
