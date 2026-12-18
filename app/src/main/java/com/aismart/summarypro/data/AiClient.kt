package com.aismart.summarypro.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class AiState { CHECKING, ONLINE, OFFLINE, BAD_TOKEN, NOT_CONFIGURED }

class HttpError(val code: Int, message: String) : Exception(message)

/** ผลจัดหมวดรายข้อความ: i = ลำดับข้อความภายในกลุ่ม (เริ่ม 0) ตามที่ส่งไป */
data class AiMsg(val i: Int, val category: Int, val reason: String, val needsReply: Boolean)

data class AiGroup(
    val id: String,
    val summary: String,
    val importance: Int,
    val replies: List<String>,
    val translation: String,
    val messages: List<AiMsg> = emptyList()
)

/** i = ลำดับข้อความต้นทางในกลุ่ม (-1 = ไม่ระบุ), ambiguous = AI ไม่แน่ใจวัน/เวลา */
data class AiTask(
    val groupId: String, val title: String, val date: String, val time: String,
    val i: Int = -1, val ambiguous: Boolean = false
)
data class AiResult(val groups: List<AiGroup>, val tasks: List<AiTask>)

/** คำตอบจาก AI Assistant: refs = id อ้างอิง เช่น "m1", "s2", "r3" (Backend กรองให้เหลือเฉพาะที่มีจริงในข้อมูลที่ส่งไป) */
data class ChatReply(val answer: String, val refs: List<String>)

object AiClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(70, TimeUnit.SECONDS)
        .build()
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private fun base(url: String) = url.trim().trimEnd('/')

    suspend fun health(url: String, token: String): AiState = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext AiState.NOT_CONFIGURED
        try {
            val req = Request.Builder().url(base(url) + "/health")
                .header("x-app-token", token).build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use AiState.OFFLINE
                val o = JSONObject(r.body?.string().orEmpty())
                if (!o.optBoolean("ok")) AiState.OFFLINE
                else if (!o.optBoolean("auth")) AiState.BAD_TOKEN
                else AiState.ONLINE
            }
        } catch (e: Exception) {
            AiState.OFFLINE
        }
    }

    /** IOException = ปัญหาเครือข่าย (ลองใหม่ได้), HttpError/JSONException = ปัญหาอื่น */
    suspend fun summarize(s: AppSettings, msgs: List<MessageEntity>): AiResult =
        withContext(Dispatchers.IO) {
            val groups = JSONArray()
            msgs.groupBy { it.pkg }.forEach { (pkg, list) ->
                val ms = JSONArray()
                list.forEachIndexed { idx, it ->
                    ms.put(
                        JSONObject().put("i", idx)
                            .put("sender", Redact.mask(it.sender))
                            .put("text", Redact.mask(it.text))
                            .put("time", isoTime(it.postTime))
                    )
                }
                groups.put(JSONObject().put("id", pkg).put("app", list.first().appLabel).put("messages", ms))
            }
            val body = JSONObject()
                .put("now", isoNow())
                .put("options", JSONObject()
                    .put("translateTo", s.translateTo)
                    .put("replies", s.replies)
                    .put("locale", "th"))
                .put("groups", groups)

            val req = Request.Builder().url(base(s.backendUrl) + "/v1/summarize")
                .header("x-app-token", s.token)
                .post(body.toString().toRequestBody(JSON)).build()

            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
                val o = JSONObject(text)
                val outGroups = mutableListOf<AiGroup>()
                val ga = o.getJSONArray("groups")
                for (i in 0 until ga.length()) {
                    val g = ga.getJSONObject(i)
                    val rep = g.optJSONArray("replies") ?: JSONArray()
                    val ma = g.optJSONArray("messages") ?: JSONArray()
                    val items = mutableListOf<AiMsg>()
                    for (k in 0 until ma.length()) {
                        val m = ma.optJSONObject(k) ?: continue
                        items += AiMsg(
                            i = m.optInt("i", -1),
                            category = m.optInt("category", Cat.GENERAL).coerceIn(Cat.GENERAL, Cat.URGENT),
                            reason = m.optString("reason").take(80),
                            needsReply = m.optBoolean("needsReply", false)
                        )
                    }
                    outGroups += AiGroup(
                        id = g.getString("id"),
                        summary = g.optString("summary"),
                        importance = g.optInt("importance", 0).coerceIn(0, 2),
                        replies = (0 until rep.length()).map { rep.optString(it) },
                        translation = g.strOrEmpty("translation"),
                        messages = items
                    )
                }
                val outTasks = mutableListOf<AiTask>()
                val ta = o.optJSONArray("tasks") ?: JSONArray()
                for (i in 0 until ta.length()) {
                    val t = ta.getJSONObject(i)
                    outTasks += AiTask(
                        t.optString("groupId"), t.optString("title"), t.strOrEmpty("date"), t.strOrEmpty("time"),
                        i = t.optInt("i", -1), ambiguous = t.optBoolean("ambiguous", false)
                    )
                }
                AiResult(outGroups, outTasks)
            }
        }
    /** ถามเกี่ยวกับประวัติแจ้งเตือน (ข้อมูลที่ส่งไปมาจากฐานข้อมูลในเครื่องภายใต้ขอบเขตที่ผู้ใช้อนุญาตเท่านั้น) */
    suspend fun chat(s: AppSettings, body: JSONObject): ChatReply = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(base(s.backendUrl) + "/v1/chat")
            .header("x-app-token", s.token)
            .post(body.toString().toRequestBody(JSON)).build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
            val o = JSONObject(text)
            val ra = o.optJSONArray("refs") ?: JSONArray()
            ChatReply(
                answer = o.getString("answer"),
                refs = (0 until ra.length()).map { ra.optString(it) }.filter { it.isNotEmpty() }
            )
        }
    }
}
