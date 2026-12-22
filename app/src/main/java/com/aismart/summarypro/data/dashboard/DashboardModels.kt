package com.aismart.summarypro.data.dashboard

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// ตรรกะล้วน (ไม่พึ่ง Android) เพื่อให้ทดสอบบน JVM ได้

data class Team(val name: String, val tla: String, val crest: String)

enum class Phase { LIVE, FT, UPCOMING, OTHER }

data class Match(
    val id: Long, val competition: String, val utcMs: Long, val status: String,
    val home: Team, val away: Team,
    val homeGoals: Int?, val awayGoals: Int?,
    val homePens: Int?, val awayPens: Int?
) {
    val phase: Phase get() = when (status) {
        "IN_PLAY", "PAUSED" -> Phase.LIVE
        "FINISHED", "AWARDED" -> Phase.FT
        "SCHEDULED", "TIMED" -> Phase.UPCOMING
        else -> Phase.OTHER
    }
}

data class Weather(
    val temp: Double, val feels: Double?, val humidity: Int?, val wind: Double?,
    val rainChance: Int?, val code: Int, val isDay: Boolean
)

data class Place(val name: String, val lat: Double, val lon: Double)

private fun fmt(pattern: String, zone: String, locale: Locale = Locale.US) =
    SimpleDateFormat(pattern, locale).apply { timeZone = TimeZone.getTimeZone(zone) }

fun thaiKickoff(ms: Long): String = fmt("d MMM HH:mm", "Asia/Bangkok", Locale("th", "TH")).format(Date(ms))
fun utcDay(ms: Long): String = fmt("yyyy-MM-dd", "UTC").format(Date(ms))
private fun parseUtc(s: String): Long =
    try { fmt("yyyy-MM-dd'T'HH:mm:ss'Z'", "UTC").parse(s)?.time ?: 0L } catch (e: Exception) { 0L }

private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)
private fun JSONObject.intOrNull(k: String): Int? = if (isNull(k)) null else optDouble(k).takeIf { !it.isNaN() }?.toInt()
private fun JSONObject.dblOrNull(k: String): Double? = if (isNull(k)) null else optDouble(k).takeIf { !it.isNaN() }

private fun team(o: JSONObject?): Team {
    val t = o ?: JSONObject()
    val name = t.str("shortName").ifBlank { t.str("name") }.ifBlank { "รอยืนยันทีม" }
    return Team(name, t.str("tla").ifBlank { name.take(3).uppercase() }, t.str("crest"))
}

/** โยน Exception ถ้าไม่ใช่รูปแบบที่คาด — จะไม่ถูกตีความว่า "ไม่มีการแข่งขัน" */
fun parseMatches(json: String): List<Match> {
    val a = JSONObject(json).getJSONArray("matches")
    return (0 until a.length()).map { i ->
        val m = a.getJSONObject(i)
        val score = m.optJSONObject("score") ?: JSONObject()
        val full = score.optJSONObject("fullTime")
        val pens = score.optJSONObject("penalties")
        var h = full?.intOrNull("home")
        var g = full?.intOrNull("away")
        // ดวลจุดโทษ: v4 รวมลูกจุดโทษใน fullTime จึงใช้สกอร์ 90 นาที + ต่อเวลาแทน
        if (score.str("duration") == "PENALTY_SHOOTOUT") {
            val r = score.optJSONObject("regularTime")
            val e = score.optJSONObject("extraTime")
            val rh = r?.intOrNull("home"); val ra = r?.intOrNull("away")
            if (rh != null && ra != null) {
                h = rh + (e?.intOrNull("home") ?: 0)
                g = ra + (e?.intOrNull("away") ?: 0)
            }
        }
        Match(
            m.optLong("id"), m.optJSONObject("competition")?.str("name").orEmpty(),
            parseUtc(m.str("utcDate")), m.str("status"),
            team(m.optJSONObject("homeTeam")), team(m.optJSONObject("awayTeam")),
            h, g, pens?.intOrNull("home"), pens?.intOrNull("away")
        )
    }
}

fun parseWeather(json: String): Weather {
    val root = JSONObject(json)
    val c = root.getJSONObject("current")
    val rain = root.optJSONObject("hourly")?.optJSONArray("precipitation_probability")
    return Weather(
        temp = c.getDouble("temperature_2m"),
        feels = c.dblOrNull("apparent_temperature"),
        humidity = c.intOrNull("relative_humidity_2m"),
        wind = c.dblOrNull("wind_speed_10m"),
        rainChance = if (rain == null || rain.length() == 0 || rain.isNull(0)) null else rain.getInt(0),
        code = c.optInt("weather_code", -1),
        isDay = c.optInt("is_day", 1) == 1
    )
}

fun parsePlaces(json: String): List<Place> {
    val a = JSONObject(json).optJSONArray("results") ?: return emptyList()
    return (0 until a.length()).map {
        val o = a.getJSONObject(it)
        val area = listOf(o.str("admin1"), o.str("country")).filter { s -> s.isNotBlank() }.joinToString(", ")
        Place(o.str("name") + if (area.isBlank()) "" else " · $area", o.getDouble("latitude"), o.getDouble("longitude"))
    }
}

/** รหัสสภาพอากาศ WMO → (ไอคอน, ข้อความ) */
fun weatherText(code: Int, isDay: Boolean): Pair<String, String> = when (code) {
    0 -> (if (isDay) "☀️" else "🌙") to (if (isDay) "แดดออก" else "ท้องฟ้าโปร่ง")
    1, 2 -> (if (isDay) "⛅" else "☁️") to "มีเมฆบางส่วน"
    3 -> "☁️" to "เมฆมาก"
    45, 48 -> "🌫️" to "มีหมอก"
    in 51..57 -> "🌦️" to "ฝนปรอย"
    in 61..67, in 80..82 -> "🌧️" to "ฝนตก"
    in 71..77, 85, 86 -> "🌨️" to "หิมะตก"
    in 95..99 -> "⛈️" to "ฝนฟ้าคะนอง"
    else -> "🌡️" to "ไม่ทราบสภาพอากาศ"
}

const val TEMP_MIN = 0f
const val TEMP_MAX = 45f

/** จุดสีบนหลอด: (องศา, ARGB) — ใช้ร่วมกันทั้ง gradient และสีตัวเลข */
val TEMP_STOPS: List<Pair<Float, Long>> = listOf(
    0f to 0xFF2F5BEA, 20f to 0xFF38BDF8, 25f to 0xFF5EEAD4,
    28f to 0xFFFACC15, 30f to 0xFFFB923C, 38f to 0xFFEF4444, 45f to 0xFFB91C1C
)

fun tempColor(t: Float): Long {
    val x = t.coerceIn(TEMP_MIN, TEMP_MAX)
    val hi = TEMP_STOPS.indexOfFirst { it.first >= x }.coerceAtLeast(1)
    val (a, ca) = TEMP_STOPS[hi - 1]
    val (b, cb) = TEMP_STOPS[hi]
    val f = ((x - a) / (b - a)).coerceIn(0f, 1f)
    fun ch(shift: Int): Long {
        val s = (ca shr shift) and 0xFF
        val e = (cb shr shift) and 0xFF
        return (s + ((e - s) * f).toLong()) shl shift
    }
    return 0xFF000000L or ch(16) or ch(8) or ch(0)
}

fun tempFraction(t: Float): Float = ((t - TEMP_MIN) / (TEMP_MAX - TEMP_MIN)).coerceIn(0f, 1f)

const val MINUTE = 60_000L
fun weatherTtl(): Long = 30 * MINUTE

/** มีนัดสดหรือใกล้เตะ → 2 นาที, ไม่มี → 15 นาที (โควตาฟรี 10 ครั้ง/นาที) */
fun footballTtl(matches: List<Match>, now: Long): Long {
    val hot = matches.any {
        it.phase == Phase.LIVE || (it.phase == Phase.UPCOMING && it.utcMs - now in -150 * MINUTE..5 * MINUTE)
    }
    return if (hot) 2 * MINUTE else 15 * MINUTE
}

/** พิกัดโดยประมาณของตัวเมืองแต่ละจังหวัด */
val PROVINCES: List<Place> = """
กรุงเทพมหานคร,13.75,100.50;กระบี่,8.09,98.91;กาญจนบุรี,14.02,99.53;กาฬสินธุ์,16.43,103.51;กำแพงเพชร,16.48,99.52;ขอนแก่น,16.44,102.84
จันทบุรี,12.61,102.10;ฉะเชิงเทรา,13.69,101.07;ชลบุรี,13.36,100.98;ชัยนาท,15.19,100.13;ชัยภูมิ,15.81,102.03;ชุมพร,10.49,99.18
เชียงราย,19.91,99.83;เชียงใหม่,18.79,98.99;ตรัง,7.56,99.61;ตราด,12.24,102.51;ตาก,16.88,99.13;นครนายก,14.21,101.21
นครปฐม,13.82,100.06;นครพนม,17.41,104.78;นครราชสีมา,14.97,102.10;นครศรีธรรมราช,8.43,99.96;นครสวรรค์,15.70,100.14;นนทบุรี,13.86,100.51
นราธิวาส,6.43,101.82;น่าน,18.78,100.78;บึงกาฬ,18.36,103.65;บุรีรัมย์,14.99,103.10;ปทุมธานี,14.02,100.53;ประจวบคีรีขันธ์,11.81,99.80
ปราจีนบุรี,14.05,101.37;ปัตตานี,6.87,101.25;พระนครศรีอยุธยา,14.35,100.58;พะเยา,19.17,99.90;พังงา,8.45,98.53;พัทลุง,7.62,100.07
พิจิตร,16.44,100.35;พิษณุโลก,16.82,100.26;เพชรบุรี,13.11,99.94;เพชรบูรณ์,16.42,101.16;แพร่,18.14,100.14;ภูเก็ต,7.88,98.39
มหาสารคาม,16.18,103.30;มุกดาหาร,16.54,104.72;แม่ฮ่องสอน,19.30,97.97;ยโสธร,15.79,104.15;ยะลา,6.54,101.28;ร้อยเอ็ด,16.05,103.65
ระนอง,9.96,98.64;ระยอง,12.68,101.28;ราชบุรี,13.54,99.81;ลพบุรี,14.80,100.65;ลำปาง,18.29,99.49;ลำพูน,18.58,99.01
เลย,17.49,101.72;ศรีสะเกษ,15.12,104.32;สกลนคร,17.16,104.15;สงขลา,7.19,100.60;สตูล,6.62,100.07;สมุทรปราการ,13.60,100.60
สมุทรสงคราม,13.41,100.00;สมุทรสาคร,13.55,100.27;สระแก้ว,13.81,102.07;สระบุรี,14.53,100.91;สิงห์บุรี,14.89,100.40;สุโขทัย,17.01,99.82
สุพรรณบุรี,14.47,100.12;สุราษฎร์ธานี,9.14,99.33;สุรินทร์,14.88,103.49;หนองคาย,17.88,102.74;หนองบัวลำภู,17.20,102.44;อ่างทอง,14.59,100.46
อำนาจเจริญ,15.86,104.63;อุดรธานี,17.41,102.79;อุตรดิตถ์,17.62,100.10;อุทัยธานี,15.38,100.02;อุบลราชธานี,15.23,104.86
""".trim().split(';', '\n').map { val p = it.split(','); Place(p[0], p[1].toDouble(), p[2].toDouble()) }
