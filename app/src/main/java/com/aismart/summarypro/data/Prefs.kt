package com.aismart.summarypro.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

data class AppSettings(
    val monitoring: Boolean = false,
    val aiConsent: Boolean = false,
    val allowedApps: Set<String> = emptySet(),
    val backendUrl: String = "",
    val token: String = "",
    val onlyImportant: Boolean = false,
    val popupEnabled: Boolean = true,
    val popupSize: Int = 1,
    val popupX: Int = 0,
    val popupY: Int = 160,
    val showOnLock: Boolean = false,
    val translateTo: String = "",
    val replies: Boolean = true,
    val batchSize: Int = 30,
    val delaySec: Int = 30,
    val retentionHours: Int = 24,
    val reminderLead: Int = 15,          // นาที
    val reminderAuto: Boolean = true,    // สร้าง Reminder อัตโนมัติเมื่อ AI ระบุวัน+เวลาชัดเจน
    // ---- V2.0 ครึ่งหลัง ----
    val popupWidth: Int = 0,             // dp; 0 = ใช้ขนาดตามตัวเลือก เล็ก/กลาง/ใหญ่
    val popupHeight: Int = 360,          // dp ความสูงสูงสุดของรายการใน Popup
    val popupMini: Boolean = false,      // จำรูปแบบ Mini Popup
    val chatAck: Boolean = false,        // ผู้ใช้รับทราบแล้วว่า AI Assistant จะส่งประวัติแจ้งเตือนไปประมวลผล
    val chatScopeDays: Int = 1,          // ขอบเขตประวัติที่อนุญาตให้ AI Assistant ใช้ (วัน)
    // ---- V2.8 Part 2: Voice Assistant ----
    val voiceLang: String = "th-TH",     // ภาษาที่ใช้ฟังคำสั่ง: th-TH / en-US
    val voiceRatePct: Int = 100,         // ความเร็วเสียงพูด 50–200 (%)
    val voiceMuted: Boolean = false,     // ปิดเสียงตอบ (แสดงเป็นข้อความอย่างเดียว)
    val voiceName: String = "",          // ชื่อเสียง TTS ที่เลือก ("" = ค่าเริ่มต้นของเครื่อง)
    val voiceOffline: Boolean = false,   // ขอให้รู้จำเสียงบนเครื่อง (ถ้าเครื่องรองรับ)
    val voiceAutoSend: Boolean = true,   // ส่งคำสั่งอัตโนมัติเมื่อฟังจบ (ปิด = รอผู้ใช้กดส่ง)
    // ---- V2.9 Part 1: Dashboard ----
    val footballToken: String = "",
    val placeName: String = "กรุงเทพมหานคร",
    val placeLat: Float = 13.75f,
    val placeLon: Float = 100.50f
)

object K {
    val monitoring = booleanPreferencesKey("monitoring")
    val consent = booleanPreferencesKey("consent")
    val apps = stringSetPreferencesKey("apps")
    val url = stringPreferencesKey("url")
    val token = stringPreferencesKey("token")
    val onlyImportant = booleanPreferencesKey("only_important")
    val popupEnabled = booleanPreferencesKey("popup_enabled")
    val popupSize = intPreferencesKey("popup_size")
    val popupX = intPreferencesKey("popup_x")
    val popupY = intPreferencesKey("popup_y")
    val showOnLock = booleanPreferencesKey("show_on_lock")
    val translateTo = stringPreferencesKey("translate_to")
    val replies = booleanPreferencesKey("replies")
    val batch = intPreferencesKey("batch")
    val delay = intPreferencesKey("delay")
    val retention = intPreferencesKey("retention")
    val reminderLead = intPreferencesKey("reminder_lead")
    val reminderAuto = booleanPreferencesKey("reminder_auto")
    val popupWidth = intPreferencesKey("popup_width")
    val popupHeight = intPreferencesKey("popup_height")
    val popupMini = booleanPreferencesKey("popup_mini")
    val chatAck = booleanPreferencesKey("chat_ack")
    val chatScopeDays = intPreferencesKey("chat_scope_days")
    val voiceLang = stringPreferencesKey("voice_lang")
    val voiceRatePct = intPreferencesKey("voice_rate_pct")
    val voiceMuted = booleanPreferencesKey("voice_muted")
    val voiceName = stringPreferencesKey("voice_name")
    val voiceOffline = booleanPreferencesKey("voice_offline")
    val voiceAutoSend = booleanPreferencesKey("voice_auto_send")
    val footballToken = stringPreferencesKey("football_token")
    val placeName = stringPreferencesKey("place_name")
    val placeLat = floatPreferencesKey("place_lat")
    val placeLon = floatPreferencesKey("place_lon")
}

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext

    val flow: Flow<AppSettings> = app.dataStore.data.map { p ->
        AppSettings(
            monitoring = p[K.monitoring] ?: false,
            aiConsent = p[K.consent] ?: false,
            allowedApps = p[K.apps] ?: emptySet(),
            backendUrl = p[K.url] ?: "",
            token = p[K.token] ?: "",
            onlyImportant = p[K.onlyImportant] ?: false,
            popupEnabled = p[K.popupEnabled] ?: true,
            popupSize = p[K.popupSize] ?: 1,
            popupX = p[K.popupX] ?: 0,
            popupY = p[K.popupY] ?: 160,
            showOnLock = p[K.showOnLock] ?: false,
            translateTo = p[K.translateTo] ?: "",
            replies = p[K.replies] ?: true,
            batchSize = p[K.batch] ?: 30,
            delaySec = p[K.delay] ?: 30,
            retentionHours = p[K.retention] ?: 24,
            reminderLead = p[K.reminderLead] ?: 15,
            reminderAuto = p[K.reminderAuto] ?: true,
            popupWidth = p[K.popupWidth] ?: 0,
            popupHeight = p[K.popupHeight] ?: 360,
            popupMini = p[K.popupMini] ?: false,
            chatAck = p[K.chatAck] ?: false,
            chatScopeDays = p[K.chatScopeDays] ?: 1,
            voiceLang = p[K.voiceLang] ?: "th-TH",
            voiceRatePct = p[K.voiceRatePct] ?: 100,
            voiceMuted = p[K.voiceMuted] ?: false,
            voiceName = p[K.voiceName] ?: "",
            voiceOffline = p[K.voiceOffline] ?: false,
            voiceAutoSend = p[K.voiceAutoSend] ?: true,
            footballToken = p[K.footballToken] ?: "",
            placeName = p[K.placeName] ?: "กรุงเทพมหานคร",
            placeLat = p[K.placeLat] ?: 13.75f,
            placeLon = p[K.placeLon] ?: 100.50f
        )
    }.distinctUntilChanged()

    suspend fun current(): AppSettings = flow.first()

    suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        app.dataStore.edit { it[key] = value }
    }

    suspend fun edit(block: (MutablePreferences) -> Unit) {
        app.dataStore.edit { block(it) }
    }
}
