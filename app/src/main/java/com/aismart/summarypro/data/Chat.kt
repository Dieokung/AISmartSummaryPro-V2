package com.aismart.summarypro.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** ผลของการถาม AI Assistant */
sealed class ChatOutcome {
    data class Answer(val text: String, val refs: String) : ChatOutcome()   // refs เช่น "m12,s3"
    data object NotAllowed : ChatOutcome()                                  // ยังไม่เปิด AI / ยังไม่รับทราบ
    data object Offline : ChatOutcome()
    data class Failed(val message: String) : ChatOutcome()
}

/** แหล่งข้อมูลที่ AI อ้างอิง แสดงให้ผู้ใช้ตรวจสอบกับข้อมูลจริงในเครื่อง */
data class SourceItem(val kind: String, val title: String, val body: String, val time: Long?)

object ChatEngine {
    private const val MAX_MESSAGES = 80
    private const val MAX_SUMMARIES = 30
    private const val MAX_REMINDERS = 30

    private fun catName(c: Int) = when (c) {
        Cat.URGENT -> "urgent"; Cat.IMPORTANT -> "important"; Cat.TASK -> "task"
        Cat.GENERAL -> "general"; else -> "unclassified"
    }

    /**
     * สร้างบริบทจากฐานข้อมูลในเครื่อง "เฉพาะช่วง [AppSettings.chatScopeDays] วันที่ผู้ใช้อนุญาต" แล้วถาม AI
     * - ไม่มีข้อมูลในขอบเขตเลย → ตอบเองในเครื่อง ไม่เรียก AI (ไม่ให้ AI มีโอกาสแต่งข้อมูล และประหยัดค่าใช้จ่าย)
     * - ชื่อผู้ส่ง/ข้อความผ่าน Redact.mask (อีเมล, เลขยาว) ก่อนส่ง; ข้อความคล้าย OTP ถูกข้ามตั้งแต่ตอนรับเข้า
     * - ไม่ส่งสำเนาข้อความต้นทางของ Reminder, ไม่เขียนเนื้อหาลง Log
     */
    suspend fun ask(ctx: Context, s: AppSettings, question: String, history: List<ChatEntity>): ChatOutcome =
        withContext(Dispatchers.IO) {
            if (!s.aiConsent || !s.chatAck || s.backendUrl.isBlank()) return@withContext ChatOutcome.NotAllowed
            val dao = AppDb.get(ctx.applicationContext).dao()
            val from = startOfLastDays(s.chatScopeDays)

            val msgs = dao.messagesSince(from, MAX_MESSAGES).reversed()
            val sums = dao.summariesSince(from, MAX_SUMMARIES).reversed()
            val rems = dao.remindersForChat(from, MAX_REMINDERS)
            if (msgs.isEmpty() && sums.isEmpty() && rems.isEmpty()) {
                return@withContext ChatOutcome.Answer(
                    "ไม่พบข้อมูลในประวัติช่วง ${scopeLabel(s.chatScopeDays)} ที่คุณอนุญาตให้ผมดู " +
                        "(ข้อความดิบเก่ากว่าเวลาที่ตั้งไว้ถูกลบแล้ว) จึงตอบไม่ได้", ""
                )
            }

            val ids = HashMap<String, Long>()   // id อ้างอิงชั่วคราวของคำขอนี้ → id จริงในฐานข้อมูล
            val ma = JSONArray(); msgs.forEachIndexed { i, m ->
                val id = "m${i + 1}"; ids[id] = m.id
                ma.put(JSONObject().put("id", id).put("app", m.appLabel)
                    .put("sender", Redact.mask(m.sender)).put("text", Redact.mask(m.text))
                    .put("time", isoTime(m.postTime)).put("category", catName(m.category))
                    .put("needsReply", m.needsReply).put("handled", m.handled))
            }
            val sa = JSONArray(); sums.forEachIndexed { i, m ->
                val id = "s${i + 1}"; ids[id] = m.id
                sa.put(JSONObject().put("id", id).put("app", m.appLabel).put("time", isoTime(m.createdAt))
                    .put("text", Redact.mask(m.text)).put("importance", m.importance))
            }
            val ra = JSONArray(); rems.forEachIndexed { i, m ->
                val id = "r${i + 1}"; ids[id] = m.id
                ra.put(JSONObject().put("id", id).put("title", Redact.mask(m.title))
                    .put("due", m.dueAt?.let { isoTime(it) } ?: "")
                    .put("status", when (m.status) { RStatus.DONE -> "done"; RStatus.ACTIVE -> "active"; else -> "pending" })
                    .put("app", m.appLabel))
            }
            val h = JSONArray()
            history.takeLast(6).forEach {
                h.put(JSONObject().put("role", if (it.role == ChatRole.USER) "user" else "assistant").put("text", Redact.mask(it.text).take(600)))
            }
            val body = JSONObject()
                .put("now", isoNow())
                .put("question", Redact.mask(question).take(500))
                .put("history", h)
                .put("persona", Redact.mask(MyAi.persona()))
                .put("data", JSONObject().put("scopeDays", s.chatScopeDays).put("messages", ma).put("summaries", sa).put("reminders", ra))

            try {
                val r = AiClient.chat(s, body)
                // แปลง id อ้างอิงของคำตอบ (m1, s2 ...) เป็น id จริงในฐานข้อมูล เก็บเป็น "m<id>,s<id>"
                val real = r.refs.mapNotNull { ref -> ids[ref]?.let { "${ref.first()}$it" } }.distinct()
                ChatOutcome.Answer(r.answer.trim(), real.joinToString(","))
            } catch (e: IOException) {
                ChatOutcome.Offline
            } catch (e: HttpError) {
                ChatOutcome.Failed(
                    when (e.code) {
                        401 -> "Token ไม่ถูกต้อง ตรวจสอบที่ ตั้งค่า AI"
                        429 -> "ถามถี่เกินไป รอสักครู่แล้วลองใหม่"
                        413 -> "ข้อมูลที่ส่งใหญ่เกินไป ลองลดขอบเขตประวัติ"
                        else -> "AI ตอบไม่สำเร็จ (รหัส ${e.code}) ลองใหม่อีกครั้ง"
                    }
                )
            } catch (e: Exception) {
                ChatOutcome.Failed("อ่านคำตอบจาก AI ไม่สำเร็จ ลองใหม่อีกครั้ง")
            }
        }

    fun scopeLabel(days: Int) = if (days <= 1) "วันนี้" else "$days วันล่าสุด"

    /** โหลดแหล่งอ้างอิง ("m12,s3,r4") จากฐานข้อมูลจริง เพื่อให้ผู้ใช้ตรวจคำตอบได้ */
    suspend fun sources(ctx: Context, refs: String): List<SourceItem> = withContext(Dispatchers.IO) {
        if (refs.isBlank()) return@withContext emptyList()
        val dao = AppDb.get(ctx.applicationContext).dao()
        val parts = refs.split(",").filter { it.length > 1 }
        fun idsOf(k: Char) = parts.filter { it[0] == k }.mapNotNull { it.substring(1).toLongOrNull() }
        val out = mutableListOf<SourceItem>()
        idsOf('m').takeIf { it.isNotEmpty() }?.let { l ->
            dao.messagesByIds(l).forEach { out += SourceItem(it.appLabel, it.sender.ifBlank { "-" }, it.text, it.postTime) }
        }
        idsOf('s').takeIf { it.isNotEmpty() }?.let { l ->
            dao.summariesByIds(l).forEach { out += SourceItem("สรุป • ${it.appLabel}", "", it.text, it.createdAt) }
        }
        idsOf('r').takeIf { it.isNotEmpty() }?.let { l ->
            dao.remindersByIds(l).forEach { out += SourceItem("Reminder", it.title, fmtDue(it.dueAt), it.dueAt) }
        }
        out
    }
}
