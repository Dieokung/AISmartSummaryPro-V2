package com.aismart.summarypro.data

/**
 * กรองข้อมูลละเอียดอ่อนก่อนส่งออกไป AI (ทำบนเครื่อง)
 * ข้อความที่เหมือน OTP จะถูกข้ามตั้งแต่ NotifListener อยู่แล้ว ที่นี่ปิดบังเพิ่ม: เลขบัตร/เลขประจำตัวยาว ๆ และอีเมล
 * หมายเหตุ: เป็นการเดาด้วยรูปแบบข้อความ ไม่ครอบคลุม 100%
 */
object Redact {
    private val LONG_NUMBER = Regex("(?<![\\d])(?:\\d[ -]?){12,19}(?![\\d])")
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

    fun mask(t: String): String =
        t.replace(EMAIL, "[อีเมล]").replace(LONG_NUMBER, "[เลขยาว]")
}
