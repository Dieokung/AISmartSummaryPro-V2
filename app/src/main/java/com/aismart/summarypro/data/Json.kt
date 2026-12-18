package com.aismart.summarypro.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class TaskItem(val title: String, val date: String, val time: String)

fun parseStrings(json: String): List<String> = try {
    val a = JSONArray(json)
    (0 until a.length()).map { a.getString(it) }
} catch (e: Exception) { emptyList() }

fun parseTasks(json: String): List<TaskItem> = try {
    val a = JSONArray(json)
    (0 until a.length()).map {
        val o = a.getJSONObject(it)
        TaskItem(o.optString("title"), o.optString("date"), o.optString("time"))
    }
} catch (e: Exception) { emptyList() }

fun fmtTime(ms: Long): String =
    SimpleDateFormat("d MMM HH:mm", Locale("th", "TH")).format(Date(ms))

fun isoNow(): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date())

fun isoTime(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date(ms))

fun JSONObject.strOrEmpty(key: String): String =
    if (isNull(key)) "" else optString(key, "")

/** แปลง "YYYY-MM-DD" + "HH:MM" เป็นเวลา (ms) ตามเขตเวลาเครื่อง; คืน null ถ้าไม่ครบ/รูปแบบผิด */
fun parseDue(date: String, time: String): Long? {
    val d = date.trim(); val t = time.trim()
    if (d.isEmpty() || d == "null" || t.isEmpty() || t == "null") return null
    return try {
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        f.isLenient = false
        f.parse("$d $t")?.time
    } catch (e: Exception) { null }
}

fun startOfDay(ms: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = ms
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

/** ต้นวันถัดไป (รองรับวันเปลี่ยนเวลาตามฤดูกาล ไม่ใช้ +24 ชม.ตรง ๆ) */
fun startOfNextDay(dayStart: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = dayStart
    c.add(Calendar.DAY_OF_YEAR, 1)
    return c.timeInMillis
}

fun fmtDue(ms: Long?): String =
    if (ms == null) "ยังไม่กำหนดวัน/เวลา"
    else SimpleDateFormat("EEE d MMM HH:mm", Locale("th", "TH")).format(Date(ms))

fun fmtDay(ms: Long): String =
    SimpleDateFormat("EEEE d MMM yyyy", Locale("th", "TH")).format(Date(ms))

fun fmtDayShort(ms: Long): String =
    SimpleDateFormat("d MMM", Locale("th", "TH")).format(Date(ms))

fun fmtDateOnly(ms: Long): String =
    SimpleDateFormat("d MMM yyyy", Locale("th", "TH")).format(Date(ms))

fun fmtTimeOnly(ms: Long): String =
    SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))

/** "YYYY-MM-DD" (เขตเวลาเครื่อง) → ต้นวัน (ms) */
fun dayKeyToStart(k: String): Long? = try {
    SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(k)?.time
} catch (e: Exception) { null }

/** ต้นวันของ "n วันล่าสุดรวมวันนี้" เช่น n=1 → ต้นวันนี้, n=7 → ต้นวันของ 6 วันก่อน */
fun startOfLastDays(n: Int, now: Long = System.currentTimeMillis()): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = startOfDay(now)
    c.add(Calendar.DAY_OF_YEAR, -(n.coerceAtLeast(1) - 1))
    return c.timeInMillis
}

/** รายการ "yyyy-MM-dd" ตั้งแต่ n-1 วันก่อนถึงวันนี้ (เรียงเก่า→ใหม่) */
fun lastDayKeys(n: Int, now: Long = System.currentTimeMillis()): List<String> {
    val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val c = Calendar.getInstance()
    c.timeInMillis = startOfLastDays(n, now)
    return List(n.coerceAtLeast(1)) { f.format(Date(c.timeInMillis)).also { c.add(Calendar.DAY_OF_YEAR, 1) } }
}

/** แปลงคำค้นเป็นรูปแบบ LIKE (หนีอักขระ % _ \\) สูงสุด 3 คำ คำที่ไม่มีใช้ "%" (ตรงทุกอย่าง) */
fun likeTokens(q: String): List<String> {
    val words = q.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(3)
    val out = words.map { w -> "%" + w.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }
    return out + List(3 - out.size) { "%" }
}
