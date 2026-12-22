package com.aismart.summarypro.data.dashboard

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.*
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Feed<T>(
    val data: T? = null,
    val updatedAt: Long = 0L,
    val loading: Boolean = false,
    val error: String? = null
)

val dashboardHttp: OkHttpClient by lazy {
    OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
}

/** ยกเลิก Coroutine = ยกเลิก Request จริง */
suspend fun Call.awaitBytes(maxBytes: Long = 2_000_000): ByteArray = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }
        override fun onResponse(call: Call, response: Response) {
            try {
                response.use {
                    if (!it.isSuccessful) throw HttpError(it.code)
                    val src = it.body!!.source()
                    if (src.request(maxBytes + 1)) throw IOException("response too large")
                    val bytes = src.buffer.readByteArray()
                    if (cont.isActive) cont.resume(bytes)
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
    })
}

class HttpError(val code: Int) : IOException("HTTP $code")

private fun message(e: Exception): String = when {
    e is HttpError && (e.code == 400 || e.code == 401 || e.code == 403) -> "คำขอถูกปฏิเสธ (${e.code}) — ตรวจสอบ Token/สิทธิ์ของแพ็กเกจ"
    e is HttpError && e.code == 429 -> "เรียกข้อมูลถี่เกินโควตา ลองใหม่ภายหลัง"
    e is HttpError -> "เซิร์ฟเวอร์ตอบผิดพลาด (${e.code})"
    e is IOException -> "เชื่อมต่ออินเทอร์เน็ตไม่ได้"
    else -> "อ่านข้อมูลจากเซิร์ฟเวอร์ไม่ได้"
}

/** แหล่งข้อมูล 1 ชุด: แคชลงไฟล์ (บรรทัดแรก = key, บรรทัดสอง = เวลา) + จำกัดรอบ */
private class Source<T>(private val file: File, private val parse: (String) -> T) {
    val state = MutableStateFlow(Feed<T>())
    private val lock = Mutex()
    private var key: String? = null
    private var lastAttempt = 0L

    suspend fun refresh(newKey: String, force: Boolean, ttl: (T) -> Long, fetch: suspend () -> String) = lock.withLock {
        if (key != newKey) {
            key = newKey
            lastAttempt = 0L
            state.value = withContext(Dispatchers.IO) { load(newKey) }
        }
        val now = System.currentTimeMillis()
        val prev = state.value
        if (now - lastAttempt < if (force) 15_000L else MINUTE) return@withLock
        if (!force && prev.data != null && now - prev.updatedAt < ttl(prev.data)) return@withLock
        lastAttempt = now
        state.value = prev.copy(loading = true)
        try {
            val body = fetch()
            val data = withContext(Dispatchers.Default) { parse(body) }
            withContext(Dispatchers.IO) { runCatching { file.writeText("$newKey\n$now\n$body") } }
            state.value = Feed(data, now)
        } catch (e: CancellationException) {
            lastAttempt = 0L
            state.value = prev.copy(loading = false)
            throw e
        } catch (e: Exception) {
            state.value = prev.copy(loading = false, error = message(e))
        }
    }

    private fun load(k: String): Feed<T> = runCatching {
        val p = file.readText().split('\n', limit = 3)
        if (p[0] != k) Feed() else Feed(parse(p[2]), p[1].toLong())
    }.getOrElse { Feed() }
}

class DashboardRepository(ctx: Context) {
    private val football = Source(File(ctx.filesDir, "dash_football.cache"), ::parseMatches)
    private val weather = Source(File(ctx.filesDir, "dash_weather.cache"), ::parseWeather)

    val footballState: StateFlow<Feed<List<Match>>> get() = football.state
    val weatherState: StateFlow<Feed<Weather>> get() = weather.state

    private suspend fun get(url: String, token: String? = null): String {
        val req = Request.Builder().url(url).apply { if (token != null) header("X-Auth-Token", token) }.build()
        return String(dashboardHttp.newCall(req).awaitBytes(), Charsets.UTF_8)
    }

    suspend fun refreshWeather(p: Place, force: Boolean) {
        val at = String.format(Locale.US, "latitude=%.2f&longitude=%.2f", p.lat, p.lon)
        weather.refresh(at, force, { weatherTtl() }) {
            get(
                "https://api.open-meteo.com/v1/forecast?$at" +
                    "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,is_day" +
                    "&hourly=precipitation_probability&forecast_hours=1&timezone=auto"
            )
        }
    }

    suspend fun refreshFootball(token: String, force: Boolean) {
        if (token.isBlank()) return
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        // dateTo ไม่ถูกนับรวม และช่วงสูงสุด 10 วัน
        football.refresh(token.hashCode().toString(), force, { footballTtl(it, System.currentTimeMillis()) }) {
            get("https://api.football-data.org/v4/matches?dateFrom=${utcDay(now - 3 * day)}&dateTo=${utcDay(now + 7 * day)}", token)
        }
    }

    suspend fun searchPlaces(q: String): List<Place> = parsePlaces(
        get("https://geocoding-api.open-meteo.com/v1/search?count=8&language=th&name=" + URLEncoder.encode(q.trim(), "UTF-8"))
    )
}
