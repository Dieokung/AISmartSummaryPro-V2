package com.aismart.summarypro

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aismart.summarypro.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppInfo(val pkg: String, val label: String)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val dao = AppDb.get(ctx).dao()
    val prefs = Prefs(ctx)

    // ---------- V2.9 Part 1: Dashboard ----------
    private val dashRepo = com.aismart.summarypro.data.dashboard.DashboardRepository(ctx)
    val football = dashRepo.footballState
    val weather = dashRepo.weatherState

    /** เรียกจาก Coroutine ของหน้า Home เท่านั้น — ออกจากหน้า = ยกเลิก Request */
    suspend fun refreshDashboard(s: AppSettings, force: Boolean = false) = kotlinx.coroutines.coroutineScope {
        launch {
            dashRepo.refreshWeather(
                com.aismart.summarypro.data.dashboard.Place(s.placeName, s.placeLat.toDouble(), s.placeLon.toDouble()), force
            )
        }
        launch { dashRepo.refreshFootball(s.footballToken, force) }
        Unit
    }

    suspend fun searchPlaces(q: String) = dashRepo.searchPlaces(q)

    fun setPlace(p: com.aismart.summarypro.data.dashboard.Place) = viewModelScope.launch {
        prefs.edit { it[K.placeName] = p.name; it[K.placeLat] = p.lat.toFloat(); it[K.placeLon] = p.lon.toFloat() }
    }

    fun setFootballToken(t: String) = viewModelScope.launch { prefs.set(K.footballToken, t.trim()) }

    val settings: StateFlow<AppSettings?> =
        prefs.flow.map<AppSettings, AppSettings?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val share = SharingStarted.WhileSubscribed(5_000)

    // V2.8: ดึงตัวเลข 4 ค่าจาก Query เดียว (เดิม 4 Query รันซ้ำทุกครั้งที่มีแจ้งเตือนเข้า)
    private val counts = dao.msgCounts().stateIn(viewModelScope, share, MsgCounts(0, 0, 0, 0))
    val total = counts.map { it.total }.distinctUntilChanged().stateIn(viewModelScope, share, 0)
    val done = counts.map { it.done }.distinctUntilChanged().stateIn(viewModelScope, share, 0)
    val pending = counts.map { it.pending }.distinctUntilChanged().stateIn(viewModelScope, share, 0)
    val failed = counts.map { it.failed }.distinctUntilChanged().stateIn(viewModelScope, share, 0)
    val queue = dao.recentMessages().stateIn(viewModelScope, share, emptyList())
    val summaries: StateFlow<List<SummaryEntity>?> =
        dao.summaries().map<List<SummaryEntity>, List<SummaryEntity>?> { it }
            .stateIn(viewModelScope, share, null)
    val latest: StateFlow<List<SummaryEntity>?> =
        dao.latest().map<List<SummaryEntity>, List<SummaryEntity>?> { it }
            .stateIn(viewModelScope, share, null)

    // ---------- V2.0: Priority Inbox / Briefing / Reminder ----------
    private val dayStart = MutableStateFlow(startOfDay(System.currentTimeMillis()))

    val inboxFilter = MutableStateFlow(Cat.ALL)
    val inbox: StateFlow<List<MessageEntity>?> =
        inboxFilter.flatMapLatest { dao.inbox(it) }
            .map<List<MessageEntity>, List<MessageEntity>?> { it }
            .stateIn(viewModelScope, share, null)

    val todayStats: StateFlow<DayStats> =
        dayStart.flatMapLatest { dao.dayStats(it, startOfNextDay(it)) }
            .stateIn(viewModelScope, share, DayStats(0, 0, 0, 0, 0))
    val todayCats: StateFlow<Map<Int, Int>> =
        dayStart.flatMapLatest { dao.catCounts(it, startOfNextDay(it)) }
            .map { l -> l.associate { c -> c.category to c.c } }
            .stateIn(viewModelScope, share, emptyMap())
    val urgent: StateFlow<List<MessageEntity>> = dao.urgent().stateIn(viewModelScope, share, emptyList())

    val briefingDay = MutableStateFlow(startOfDay(System.currentTimeMillis()))
    val briefingStats: StateFlow<DayStats> =
        briefingDay.flatMapLatest { dao.dayStats(it, startOfNextDay(it)) }
            .stateIn(viewModelScope, share, DayStats(0, 0, 0, 0, 0))
    val briefingHighlights: StateFlow<List<SummaryEntity>> =
        briefingDay.flatMapLatest { dao.highlights(it, startOfNextDay(it)) }
            .stateIn(viewModelScope, share, emptyList())
    val briefingReminders: StateFlow<List<ReminderEntity>> =
        briefingDay.flatMapLatest { dao.remindersBetween(it, startOfNextDay(it)) }
            .stateIn(viewModelScope, share, emptyList())
    val briefingDays: StateFlow<List<Long>> =
        dao.messageDays().map { l -> l.mapNotNull { dayKeyToStart(it) } }
            .stateIn(viewModelScope, share, emptyList())
    val briefingMsg = MutableStateFlow<String?>(null)

    val reminders: StateFlow<List<ReminderEntity>?> =
        dao.reminders().map<List<ReminderEntity>, List<ReminderEntity>?> { it }
            .stateIn(viewModelScope, share, null)
    val pendingReminders = dao.pendingReminderCount().stateIn(viewModelScope, share, 0)

    // ---------- V2.0 ครึ่งหลัง: AI Assistant (Chat with Notifications) ----------
    val chats: StateFlow<List<ChatEntity>?> =
        dao.chats().map<List<ChatEntity>, List<ChatEntity>?> { it }.stateIn(viewModelScope, share, null)
    val chatSending = MutableStateFlow(false)
    val chatError = MutableStateFlow<String?>(null)
    private var pendingQuestion: String? = null

    /** ถาม AI Assistant: ตอบจากประวัติในเครื่องตามขอบเขตที่ผู้ใช้อนุญาตเท่านั้น (ดู ChatEngine) */
    fun askChat(question: String) {
        val q = question.trim().take(500)
        if (q.isEmpty() || chatSending.value) return
        sendChat(q, insertUser = true)
    }

    /** ลองส่งคำถามล่าสุดซ้ำหลังล้มเหลว (ไม่เพิ่มบับเบิลคำถามซ้ำ) */
    fun retryChat() {
        val q = pendingQuestion ?: return
        if (chatSending.value) return
        sendChat(q, insertUser = false)
    }

    private fun sendChat(q: String, insertUser: Boolean) {
        viewModelScope.launch {
            chatSending.value = true
            chatError.value = null
            pendingQuestion = q
            val history = dao.lastChats(8).let { if (!insertUser && it.isNotEmpty()) it.dropLast(1) else it }
            if (insertUser) dao.insertChat(ChatEntity(role = ChatRole.USER, text = q, createdAt = System.currentTimeMillis()))
            when (val r = ChatEngine.ask(ctx, prefs.current(), q, history)) {
                is ChatOutcome.Answer -> {
                    dao.insertChat(ChatEntity(role = ChatRole.AI, text = r.text, createdAt = System.currentTimeMillis(), refs = r.refs))
                    pendingQuestion = null
                }
                ChatOutcome.NotAllowed -> chatError.value = "ยังไม่ได้เปิดใช้ AI หรือยังไม่ได้รับทราบการส่งข้อมูล"
                ChatOutcome.Offline -> chatError.value = "ไม่มีอินเทอร์เน็ตหรือเชื่อมต่อ Backend ไม่ได้ — กดลองใหม่เมื่อออนไลน์"
                is ChatOutcome.Failed -> chatError.value = r.message
            }
            chatSending.value = false
        }
    }

    fun clearChat() { viewModelScope.launch { dao.clearChats(); chatError.value = null; pendingQuestion = null } }
    fun dismissChatError() { chatError.value = null }
    suspend fun chatSources(refs: String): List<SourceItem> = ChatEngine.sources(ctx, refs)

    // ---------- V2.0 ครึ่งหลัง: Notification Analytics ----------
    val analyticsDays = MutableStateFlow(7)
    val aDaily: StateFlow<List<DayCount>> =
        analyticsDays.flatMapLatest { dao.dailyCounts(startOfLastDays(it)) }.stateIn(viewModelScope, share, emptyList())
    val aHours: StateFlow<List<HourCount>> =
        analyticsDays.flatMapLatest { dao.hourCounts(startOfLastDays(it)) }.stateIn(viewModelScope, share, emptyList())
    val aApps: StateFlow<List<AppCount>> =
        analyticsDays.flatMapLatest { dao.topApps(startOfLastDays(it)) }.stateIn(viewModelScope, share, emptyList())
    val aCats: StateFlow<Map<Int, Int>> =
        analyticsDays.flatMapLatest { dao.catCountsSince(startOfLastDays(it)) }
            .map { l -> l.associate { c -> c.category to c.c } }.stateIn(viewModelScope, share, emptyMap())
    fun setAnalyticsDays(d: Int) { analyticsDays.value = d }

    // ---------- V2.0 ครึ่งหลัง: Smart Search ----------
    val searchQuery = MutableStateFlow("")
    val searchCat = MutableStateFlow(Cat.ALL)
    val searchDays = MutableStateFlow(0)        // 0 = ทุกช่วงเวลา
    private val searchKey = combine(searchQuery, searchCat, searchDays) { q, c, d -> Triple(q, c, d) }.debounce(250)

    private fun searchActive(q: String, c: Int, d: Int) = q.isNotBlank() || c != Cat.ALL || d != 0
    private fun searchFrom(d: Int) = if (d == 0) 0L else startOfLastDays(d)

    val searchMessages: StateFlow<List<MessageEntity>> = searchKey.flatMapLatest { (q, c, d) ->
        if (!searchActive(q, c, d)) flowOf(emptyList<MessageEntity>()) else {
            val t = likeTokens(q)
            dao.searchMessages(t[0], t[1], t[2], searchFrom(d), c)
        }
    }.stateIn(viewModelScope, share, emptyList())

    /** สรุป AI ไม่มีหมวดรายข้อความ จึงค้นเฉพาะเมื่อไม่ได้กรองหมวด */
    val searchSummaries: StateFlow<List<SummaryEntity>> = searchKey.flatMapLatest { (q, c, d) ->
        if (!searchActive(q, c, d) || c != Cat.ALL) flowOf(emptyList<SummaryEntity>()) else {
            val t = likeTokens(q)
            dao.searchSummaries(t[0], t[1], t[2], searchFrom(d))
        }
    }.stateIn(viewModelScope, share, emptyList())

    /** Reminder คืองาน/กำหนดการ จึงค้นเมื่อไม่กรองหมวด หรือกรองหมวด "งาน" */
    val searchReminders: StateFlow<List<ReminderEntity>> = searchKey.flatMapLatest { (q, c, d) ->
        if (!searchActive(q, c, d) || (c != Cat.ALL && c != Cat.TASK)) flowOf(emptyList<ReminderEntity>()) else {
            val t = likeTokens(q)
            dao.searchReminders(t[0], t[1], t[2], searchFrom(d))
        }
    }.stateIn(viewModelScope, share, emptyList())

    fun searchActiveNow() = searchActive(searchQuery.value, searchCat.value, searchDays.value)

    val aiState = MutableStateFlow(AiState.CHECKING)
    val listenerGranted = MutableStateFlow(false)
    val overlayGranted = MutableStateFlow(false)
    val notifGranted = MutableStateFlow(false)
    val apps = MutableStateFlow<List<AppInfo>?>(null)

    init {
        refreshPermissions()
        checkAi()
    }

    fun refreshPermissions() {
        listenerGranted.value = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
        overlayGranted.value = Settings.canDrawOverlays(ctx)
        notifGranted.value = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    private var lastCheck = 0L

    /** force=false: ข้ามถ้าเพิ่งตรวจไปไม่ถึง 60 วินาที (ประหยัดเครือข่าย/แบตเตอรี่) */
    fun checkAi(force: Boolean = true) {
        val now = System.currentTimeMillis()
        if (!force && now - lastCheck < 60_000) return
        lastCheck = now
        viewModelScope.launch {
            aiState.value = AiState.CHECKING
            val s = prefs.current()
            aiState.value = AiClient.health(s.backendUrl, s.token)
        }
    }

    /** โหลดรายชื่อแอปเมื่อจำเป็นเท่านั้น (หน้าเลือกแอป/ความเป็นส่วนตัว) */
    fun ensureApps() {
        if (apps.value != null) return
        viewModelScope.launch {
            apps.value = withContext(Dispatchers.IO) {
                val pm = ctx.packageManager
                val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                pm.queryIntentActivities(i, 0)
                    .map { AppInfo(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                    .filter { it.pkg != ctx.packageName }
                    .distinctBy { it.pkg }
                    .sortedBy { it.label.lowercase() }
            }
        }
    }

    fun <T> put(key: Preferences.Key<T>, v: T) { viewModelScope.launch { prefs.set(key, v) } }

    fun setMonitoring(on: Boolean) {
        viewModelScope.launch {
            prefs.set(K.monitoring, on)
            if (on) kickIfPending() else PopupController.dismissNow()
        }
    }

    fun setConsent(on: Boolean) {
        viewModelScope.launch {
            prefs.set(K.consent, on)
            if (on) kickIfPending() else SummaryScheduler.cancel(ctx)
        }
    }

    private suspend fun kickIfPending() {
        if (dao.waitingCount() > 0) SummaryScheduler.schedule(ctx, 0)
    }

    fun toggleApp(pkg: String) {
        viewModelScope.launch {
            val cur = prefs.current().allowedApps
            prefs.set(K.apps, if (pkg in cur) cur - pkg else cur + pkg)
        }
    }

    fun saveBackend(url: String, token: String) {
        viewModelScope.launch {
            prefs.edit { it[K.url] = url; it[K.token] = token }
            checkAi()
        }
    }

    fun processNow() { SummaryScheduler.schedule(ctx, 0) }

    fun retryFailed() {
        viewModelScope.launch {
            dao.retryFailed()
            SummaryScheduler.schedule(ctx, 0)
        }
    }

    /** เรียกเมื่อกลับเข้าแอป: อัปเดตขอบเขต "วันนี้" ถ้าข้ามเที่ยงคืน */
    fun refreshDay() {
        val today = startOfDay(System.currentTimeMillis())
        if (briefingDay.value == dayStart.value) briefingDay.value = today
        dayStart.value = today
    }

    fun setInboxFilter(c: Int) { inboxFilter.value = c }
    fun toggleMessagePin(id: Long) { viewModelScope.launch { dao.toggleMessagePin(id) } }
    fun toggleHandled(id: Long) { viewModelScope.launch { dao.toggleHandled(id) } }
    fun selectBriefingDay(ms: Long) { briefingDay.value = ms }

    /** Refresh รายงาน: ตรวจวัน + สั่งประมวลผลข้อความที่ค้างอยู่ (ถ้าเปิด AI) ให้ตัวเลขล่าสุด */
    fun refreshBriefing() {
        refreshDay()
        viewModelScope.launch {
            val s = prefs.current()
            val n = dao.waitingCount()
            briefingMsg.value = when {
                n == 0 -> "อัปเดตแล้ว — ไม่มีข้อความรอประมวลผล"
                !s.monitoring || !s.aiConsent || s.backendUrl.isBlank() ->
                    "อัปเดตแล้ว — มี $n ข้อความรอ AI แต่ AI ยังปิดอยู่ จึงยังไม่ถูกจัดหมวด"
                else -> { SummaryScheduler.schedule(ctx, 0); "อัปเดตแล้ว — กำลังส่ง $n ข้อความไปวิเคราะห์ (ต้องมีอินเทอร์เน็ต)" }
            }
        }
    }

    fun saveReminder(orig: ReminderEntity?, title: String, due: Long?, lead: Int) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val status = when {
                orig?.status == RStatus.DONE -> RStatus.DONE
                due != null && due > now -> RStatus.ACTIVE
                else -> RStatus.PENDING_CONFIRM
            }
            val t = title.trim().take(120)
            if (orig == null) {
                val r = ReminderEntity(
                    title = t, dueAt = due, leadMinutes = lead, status = status, createdAt = now,
                    pkg = "", appLabel = "", srcSender = "", srcText = "", srcTime = now,
                    dedupKey = "manual|$now|${System.nanoTime()}"
                )
                val id = dao.insertReminder(r)
                if (status == RStatus.ACTIVE) ReminderScheduler.schedule(ctx, r.copy(id = id))
            } else {
                val r = orig.copy(title = t, dueAt = due, leadMinutes = lead, status = status)
                dao.updateReminder(r)
                if (status == RStatus.ACTIVE) ReminderScheduler.schedule(ctx, r) else ReminderScheduler.cancel(ctx, r.id)
            }
        }
    }

    fun setReminderDone(r: ReminderEntity, done: Boolean) {
        viewModelScope.launch {
            val due = r.dueAt
            val ns = when {
                done -> RStatus.DONE
                due != null && due > System.currentTimeMillis() -> RStatus.ACTIVE
                else -> RStatus.PENDING_CONFIRM
            }
            val u = r.copy(status = ns)
            dao.updateReminder(u)
            if (ns == RStatus.ACTIVE) ReminderScheduler.schedule(ctx, u) else ReminderScheduler.cancel(ctx, u.id)
        }
    }

    fun deleteReminder(id: Long) {
        viewModelScope.launch {
            ReminderScheduler.cancel(ctx, id)
            dao.deleteReminder(id)
        }
    }

    fun togglePin(id: Long) { viewModelScope.launch { dao.togglePin(id) } }
    fun deleteSummary(id: Long) { viewModelScope.launch { dao.deleteSummary(id) } }

    fun clearAll() {
        viewModelScope.launch {
            SummaryScheduler.cancel(ctx)
            dao.clearMessages()
            dao.clearSummaries()
            dao.clearChats()
            chatError.value = null
            dao.scrubReminderSources()   // ลบสำเนาข้อความต้นทางใน Reminder แต่เก็บ Reminder ไว้
        }
    }

    /** หยุดทันที: ปิดการอ่าน ปิดการส่งไป AI ยกเลิกงานที่รออยู่ ปิด Popup */
    fun emergencyStop() {
        viewModelScope.launch {
            prefs.edit { it[K.monitoring] = false; it[K.consent] = false }
            SummaryScheduler.cancel(ctx)
            dao.resetProcessing()
            PopupController.dismissNow()
        }
    }

    fun previewPopup() { viewModelScope.launch(Dispatchers.IO) { PopupController.showIfNeeded(ctx, force = true) } }

    /** เลือกขนาดสำเร็จรูป (เล็ก/กลาง/ใหญ่) = ล้างขนาดที่ลากปรับเอง */
    fun setPopupPreset(i: Int) {
        viewModelScope.launch { prefs.edit { it[K.popupSize] = i; it[K.popupWidth] = 0 } }
    }

    fun resetPopupPosition() {
        viewModelScope.launch {
            prefs.edit { it[K.popupX] = 0; it[K.popupY] = 160; it[K.popupWidth] = 0; it[K.popupHeight] = 360; it[K.popupMini] = false }
        }
    }
}
