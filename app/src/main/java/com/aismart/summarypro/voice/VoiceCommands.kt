package com.aismart.summarypro.voice

import android.app.KeyguardManager
import android.content.Context
import com.aismart.summarypro.data.*
import kotlinx.coroutines.flow.first

/** ผลการแปลความคำสั่งเสียง (ทำบนเครื่อง ไม่ส่งออกอินเทอร์เน็ต) */
sealed class VoiceIntent {
    data object Stop : VoiceIntent()
    data class Navigate(val route: String) : VoiceIntent()
    data object CountToday : VoiceIntent()
    data object ReadLatest : VoiceIntent()
    data object Important : VoiceIntent()
    data object NeedReply : VoiceIntent()
    data object WhoMessaged : VoiceIntent()
    data object Summarize : VoiceIntent()
    data class General(val question: String) : VoiceIntent()
}

/** คำตอบ: text = ข้อความที่แสดง/พูด, route = หน้าที่ให้แอปเปิด (ถ้ามี), viaAi = ถามผ่าน Backend AI, refs = แหล่งอ้างอิงจาก AI */
data class VoiceAnswer(
    val text: String,
    val route: String? = null,
    val viaAi: Boolean = false,
    val refs: String = "",
    val isError: Boolean = false
)

/** ตัวแปลความคำสั่งแบบกฎคำสำคัญ (ไทย+อังกฤษ) — ฟังก์ชันล้วน ไม่แตะ Android จึงทดสอบหน่วยได้ */
object VoiceParser {
    private val OPEN_VERBS = listOf("เปิด", "ไปที่", "ไปหน้า", "พาไป", "ขอดูหน้า", "open", "go to", "take me to", "show me the")

    // เรียงจากเฉพาะเจาะจงไปทั่วไป (ตั้งค่า AI ต้องมาก่อน ตั้งค่า)
    private val TARGETS: List<Pair<String, List<String>>> = listOf(
        "ai" to listOf("ตั้งค่า ai", "ตั้งค่าai", "ตั้งค่าเอไอ", "ตั้งค่า เอไอ", "ai config", "ai settings", "ai setting"),
        "privacy" to listOf("ความเป็นส่วนตัว", "ส่วนตัว", "privacy", "permission", "สิทธิ์"),
        "popup" to listOf("ป๊อปอัป", "ป๊อปอัพ", "ป๊อบอัพ", "popup", "pop-up", "pop up"),
        "studio" to listOf("ธีม", "สตูดิโอ", "studio", "theme", "customization"),
        "history" to listOf("ประวัติ", "history"),
        "analytics" to listOf("สถิติ", "วิเคราะห์", "analytics", "statistics"),
        "briefing" to listOf("รายงาน", "briefing", "สรุปประจำวัน"),
        "search" to listOf("ค้นหา", "search"),
        "inbox" to listOf("inbox", "อินบ็อกซ์", "อินบอกซ์", "กล่องข้อความ"),
        "reminders" to listOf("reminder", "เตือนความจำ", "การเตือน", "รีมายด์เดอร์"),
        "notif" to listOf("จัดการแอป", "คิวข้อความ"),
        "assistant" to listOf("ผู้ช่วย", "assistant", "แชต", "chat"),
        "home" to listOf("หน้าแรก", "home"),
        "settings" to listOf("ตั้งค่า", "settings", "setting", "เซ็ตติ้ง", "เซตติ้ง")
    )

    fun routeLabel(route: String, en: Boolean): String = when (route) {
        "ai" -> if (en) "AI settings" else "ตั้งค่า AI"
        "privacy" -> if (en) "Privacy & permissions" else "ความเป็นส่วนตัวและสิทธิ์"
        "popup" -> if (en) "Popup customization" else "ปรับแต่ง Popup"
        "studio" -> if (en) "Customization Studio" else "Customization Studio"
        "history" -> if (en) "AI summary history" else "ประวัติการสรุป AI"
        "analytics" -> if (en) "Analytics" else "สถิติการแจ้งเตือน"
        "briefing" -> if (en) "Daily briefing" else "รายงานประจำวัน"
        "search" -> if (en) "Search" else "ค้นหา"
        "inbox" -> if (en) "Inbox" else "Inbox"
        "reminders" -> if (en) "Reminders" else "Reminder"
        "notif" -> if (en) "App and queue manager" else "จัดการแอปและคิวข้อความ"
        "assistant" -> if (en) "AI Assistant" else "AI Assistant"
        "home" -> if (en) "Home" else "หน้าแรก"
        else -> if (en) "Settings" else "ตั้งค่าทั่วไป"
    }

    fun normalize(s: String): String =
        s.lowercase().replace(Regex("[?!.,;:\"'“”‘’()\\[\\]]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun has(t: String, vararg keys: String) = keys.any { t.contains(it) }

    fun parse(raw: String): VoiceIntent {
        val t = normalize(raw)
        if (t.isEmpty()) return VoiceIntent.General(raw.trim())
        val compact = t.replace(" ", "")

        if (t in setOf("หยุด", "หยุดพูด", "เงียบ", "พอแล้ว", "stop", "stop talking", "be quiet", "quiet")) return VoiceIntent.Stop

        if (OPEN_VERBS.any { t.contains(it) }) {
            TARGETS.firstOrNull { (_, keys) -> keys.any { k -> t.contains(k) || compact.contains(k.replace(" ", "")) } }
                ?.let { return VoiceIntent.Navigate(it.first) }
        }

        val short = t.length <= 40
        val draftLike = has(t, "ร่าง", "เขียน", "draft", "write", "compose", "แนะนำ", "suggest", "แปล", "translate")

        if (has(t, "สรุป", "summar") && t.length <= 28 && !has(t, "จาก", " from ", " of ", "ประจำวัน")) return VoiceIntent.Summarize
        if (has(t, "ใครทัก", "ใครส่ง", "มีใครติดต่อ", "ใครติดต่อ", "ทักมาบ้าง", "who messaged", "who texted", "who contacted", "who sent", "who has messaged")) return VoiceIntent.WhoMessaged
        if (!draftLike && has(t, "ตอบกลับ", "ต้องตอบ", "รอตอบ", "need to reply", "needs reply", "need a reply", "needs a reply", "need to respond", "waiting for a reply", "awaiting reply", "to reply to") &&
            has(t, "ใคร", "ต้อง", "ค้าง", "ไหม", "บ้าง", "who", "any", "need", "waiting", "awaiting")) return VoiceIntent.NeedReply
        if (has(t, "กี่ข้อความ", "กี่ข้อ", "กี่แจ้งเตือน", "กี่รายการ", "จำนวนข้อความ", "จำนวนแจ้งเตือน", "how many messages", "how many notifications", "how many message", "number of messages")) return VoiceIntent.CountToday
        if (short && !draftLike && has(t, "สำคัญ", "ด่วน", "important", "urgent")) return VoiceIntent.Important
        if (has(t, "อ่านข้อความ", "อ่านล่าสุด", "ข้อความล่าสุด", "อ่านให้ฟัง", "ล่าสุดให้ฟัง", "read my latest", "read the latest", "read latest", "read my last", "read last", "read my messages", "read messages", "read my notifications", "latest message", "last message")) return VoiceIntent.ReadLatest
        return VoiceIntent.General(raw.trim().take(500))
    }
}

/**
 * ตอบคำสั่งเสียง:
 * - คำสั่งเกี่ยวกับ Notification ค้นจาก Database เดิมในเครื่อง "ไม่ส่งออกอินเทอร์เน็ต"
 * - คำถามทั่วไปส่งต่อ [ChatEngine] เดิม (ต้องเปิด AI + รับทราบ + ตั้ง Backend ก่อน ตามที่ ChatEngine ตรวจอยู่แล้ว)
 * - เครื่องล็อกอยู่และผู้ใช้ไม่ได้อนุญาตให้แสดงบนหน้าล็อก → ไม่อ่านเนื้อหาข้อความ (ตอบได้เฉพาะจำนวน/เปิดหน้า)
 */
object VoiceBrain {
    private const val SPOKEN_MAX = 200

    private fun isLocked(ctx: Context): Boolean =
        ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun t(en: Boolean, th: String, e: String) = if (en) e else th

    /** ข้อความที่จะอ่านออกเสียง: ปิดบังอีเมล/เลขยาว ตัดลิงก์ และจำกัดความยาว */
    private fun speakable(s: String, en: Boolean): String {
        val noUrl = Regex("https?://\\S+").replace(Redact.mask(s), if (en) "link" else "ลิงก์")
        val one = noUrl.replace(Regex("\\s+"), " ").trim()
        return if (one.length > SPOKEN_MAX) one.take(SPOKEN_MAX) + "…" else one
    }

    private fun who(m: MessageEntity, en: Boolean): String {
        val name = m.sender.trim()
        return if (name.isEmpty() || name == m.appLabel) m.appLabel
        else if (en) "$name on ${m.appLabel}" else "$name ทาง ${m.appLabel}"
    }

    private fun refuseLocked(en: Boolean) = VoiceAnswer(
        t(en, "เครื่องกำลังล็อกอยู่ ผมจึงไม่อ่านเนื้อหาข้อความส่วนตัวให้ฟัง กรุณาปลดล็อกก่อน (หรือเปิดอนุญาตแสดงบนหน้าล็อกในตั้งค่า Popup)",
            "The device is locked, so I won't read private message content. Please unlock first (or allow lock-screen display in Popup settings).")
    )

    suspend fun answer(ctx: Context, s: AppSettings, raw: String, en: Boolean): VoiceAnswer {
        val dao = AppDb.get(ctx.applicationContext).dao()
        val now = System.currentTimeMillis()
        val dayFrom = startOfDay(now)
        val dayTo = startOfNextDay(dayFrom)
        val locked = isLocked(ctx) && !s.showOnLock

        return when (val intent = VoiceParser.parse(raw)) {
            VoiceIntent.Stop -> VoiceAnswer("")
            is VoiceIntent.Navigate -> VoiceAnswer(
                t(en, "กำลังเปิดหน้า ${VoiceParser.routeLabel(intent.route, false)}", "Opening ${VoiceParser.routeLabel(intent.route, true)}"),
                route = intent.route
            )

            VoiceIntent.CountToday -> {
                val st = dao.dayStats(dayFrom, dayTo).first()
                if (st.total == 0) VoiceAnswer(t(en, "วันนี้ยังไม่มีข้อความที่แอปบันทึกไว้", "There are no recorded messages today."))
                else VoiceAnswer(
                    t(en, "วันนี้มี ${st.total} ข้อความ สำคัญหรือด่วน ${st.important} ข้อความ และรอตอบกลับ ${st.needReply} ข้อความ",
                        "Today there are ${st.total} messages, ${st.important} important or urgent, and ${st.needReply} waiting for a reply.") +
                        aiNote(s, en)
                )
            }

            VoiceIntent.ReadLatest -> {
                if (locked) return refuseLocked(en)
                val list = dao.messagesSince(0L, 3)
                if (list.isEmpty()) VoiceAnswer(t(en, "ยังไม่มีข้อความที่บันทึกไว้", "There are no saved messages yet."))
                else VoiceAnswer(list.withIndex().joinToString("\n") { (i, m) ->
                    t(en, "ข้อความที่ ${i + 1} จาก ${who(m, false)} เวลา ${fmtTimeOnly(m.postTime)}: ${speakable(m.text, false)}",
                        "Message ${i + 1} from ${who(m, true)} at ${fmtTimeOnly(m.postTime)}: ${speakable(m.text, true)}")
                })
            }

            VoiceIntent.Important -> {
                val st = dao.dayStats(dayFrom, dayTo).first()
                if (st.important == 0) VoiceAnswer(t(en, "วันนี้ไม่พบข้อความสำคัญหรือด่วน", "No important or urgent messages found today.") + aiNote(s, en))
                else if (locked) VoiceAnswer(
                    t(en, "วันนี้มีข้อความสำคัญหรือด่วน ${st.important} ข้อความ แต่เครื่องล็อกอยู่ จึงยังไม่อ่านเนื้อหา", "There are ${st.important} important or urgent messages today, but the device is locked so I won't read them.")
                )
                else {
                    val list = dao.importantSince(dayFrom, 3)
                    val head = t(en, "วันนี้มีข้อความสำคัญหรือด่วน ${st.important} ข้อความ", "Today there are ${st.important} important or urgent messages.")
                    VoiceAnswer(head + "\n" + list.joinToString("\n") {
                        t(en, "จาก ${who(it, false)}: ${speakable(it.text, false)}", "From ${who(it, true)}: ${speakable(it.text, true)}")
                    })
                }
            }

            VoiceIntent.NeedReply -> {
                val list = dao.needReplySince(startOfLastDays(3), 20)
                if (list.isEmpty()) VoiceAnswer(t(en, "ไม่พบข้อความที่รอให้ตอบกลับใน 3 วันล่าสุด", "No messages waiting for a reply in the last 3 days.") + aiNote(s, en))
                else if (locked) VoiceAnswer(
                    t(en, "มี ${list.size} ข้อความที่รอตอบกลับ แต่เครื่องล็อกอยู่ จึงยังไม่อ่านรายละเอียด", "${list.size} messages are waiting for a reply, but the device is locked so I won't read details.")
                )
                else VoiceAnswer(
                    t(en, "มี ${list.size} ข้อความที่รอตอบกลับ ได้แก่", "${list.size} messages are waiting for a reply:") + "\n" +
                        list.take(3).joinToString("\n") { "${who(it, en)}: ${speakable(it.text, en)}" }
                )
            }

            VoiceIntent.WhoMessaged -> {
                val list = dao.messagesSince(dayFrom, 100)
                if (list.isEmpty()) VoiceAnswer(t(en, "วันนี้ยังไม่มีใครทักเข้ามาในแอปที่ติดตาม", "Nobody has messaged you today in the tracked apps."))
                else if (locked) VoiceAnswer(
                    t(en, "วันนี้มี ${list.size} ข้อความ แต่เครื่องล็อกอยู่ จึงยังไม่บอกชื่อผู้ส่ง", "There are ${list.size} messages today, but the device is locked so I won't name senders.")
                )
                else {
                    val groups = list.groupBy { if (it.sender.isBlank()) it.appLabel else it.sender.trim() + "|" + it.appLabel }
                        .values.sortedByDescending { it.size }
                    val parts = groups.take(5).joinToString(if (en) "; " else " ") { g -> "${who(g.first(), en)} ${g.size} ${t(en, "ข้อความ", "messages")}" }
                    val more = if (groups.size > 5) t(en, " และอื่น ๆ อีก ${groups.size - 5}", ", and ${groups.size - 5} more") else ""
                    VoiceAnswer(t(en, "วันนี้มีผู้ติดต่อ ${groups.size} ราย ได้แก่ ", "Today ${groups.size} contacts messaged you: ") + parts + more)
                }
            }

            VoiceIntent.Summarize -> {
                val sums = dao.summariesSince(dayFrom, 3)
                if (sums.isEmpty()) {
                    val waiting = dao.waitingCount()
                    VoiceAnswer(
                        if (waiting > 0) t(en, "ยังไม่มีสรุปวันนี้ มี $waiting ข้อความรอ AI ประมวลผล", "No summaries yet today; $waiting messages are waiting for AI processing.")
                        else t(en, "ยังไม่มีสรุปของวันนี้", "There are no summaries for today yet.")
                    )
                } else if (locked) VoiceAnswer(
                    t(en, "มีสรุปวันนี้ ${sums.size} รายการ แต่เครื่องล็อกอยู่ จึงยังไม่อ่านให้ฟัง", "There are ${sums.size} summaries today, but the device is locked so I won't read them.")
                )
                else VoiceAnswer(sums.joinToString("\n") {
                    t(en, "สรุปจาก ${it.appLabel}: ${speakable(it.text, false)}", "Summary from ${it.appLabel}: ${speakable(it.text, true)}")
                })
            }

            is VoiceIntent.General -> general(ctx, dao, s, intent.question, en, locked)
        }
    }

    private fun aiNote(s: AppSettings, en: Boolean): String =
        if (s.aiConsent && s.backendUrl.isNotBlank()) ""
        else t(en, " (ยังไม่ได้เปิด AI จึงยังไม่ได้จัดหมวดความสำคัญ/การตอบกลับ ตัวเลขนี้อาจไม่ครบ)", " (AI is off, so importance/reply flags are not classified; this may be incomplete.)")

    private suspend fun general(ctx: Context, dao: AppDao, s: AppSettings, q: String, en: Boolean, locked: Boolean): VoiceAnswer {
        if (locked) return refuseLocked(en)
        val history = dao.lastChats(8)
        return when (val r = ChatEngine.ask(ctx.applicationContext, s, q, history)) {
            is ChatOutcome.Answer -> {
                // บันทึกเฉพาะคำถามที่ถามผ่าน AI ลงประวัติแชตเดียวกับหน้า AI Assistant (คำสั่งที่ตอบในเครื่องไม่ถูกบันทึก)
                val t0 = System.currentTimeMillis()
                dao.insertChat(ChatEntity(role = ChatRole.USER, text = q.take(500), createdAt = t0))
                dao.insertChat(ChatEntity(role = ChatRole.AI, text = r.text, createdAt = t0 + 1, refs = r.refs))
                VoiceAnswer(r.text, viaAi = true, refs = r.refs)
            }
            ChatOutcome.NotAllowed -> VoiceAnswer(
                t(en, "คำถามนี้ต้องใช้ AI ซึ่งยังไม่ได้เปิดหรือยังไม่ได้รับทราบการส่งข้อมูล ไปที่แท็บ AI Assistant เพื่อรับทราบก่อน ผมจึงไม่ได้ส่งอะไรออกไป",
                    "This question needs AI, which is off or not yet acknowledged. Open the AI Assistant tab to allow it first. Nothing was sent."),
                isError = true
            )
            ChatOutcome.Offline -> VoiceAnswer(
                t(en, "ไม่มีอินเทอร์เน็ตหรือเชื่อมต่อ Backend ไม่ได้ คำสั่งที่ใช้ข้อมูลในเครื่อง (เช่น นับข้อความ อ่านข้อความล่าสุด) ยังใช้ได้",
                    "No internet or the backend is unreachable. Local commands (count, read latest) still work."),
                isError = true
            )
            is ChatOutcome.Failed -> VoiceAnswer(r.message, isError = true)
        }
    }
}
