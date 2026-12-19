package com.aismart.summarypro

import android.app.KeyguardManager
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.aismart.summarypro.data.*
import kotlinx.coroutines.*
import java.security.MessageDigest

class NotifListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: Prefs
    private lateinit var dao: AppDao
    private val labelCache = HashMap<String, String>()
    private val recent = LinkedHashMap<String, Long>()
    private var receiverRegistered = false
    @Volatile private var cached = AppSettings()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_ON -> scope.launch { onScreenOn() }
                Intent.ACTION_USER_PRESENT -> scope.launch { PopupController.showIfNeeded(applicationContext) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(applicationContext)
        dao = AppDb.get(applicationContext).dao()
        scope.launch { prefs.flow.collect { cached = it } }
    }

    override fun onListenerConnected() {
        ServiceState.listenerConnected.value = true
        if (!receiverRegistered) {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(this, screenReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        }
    }

    override fun onListenerDisconnected() {
        ServiceState.listenerConnected.value = false
        unregister()
    }

    override fun onDestroy() {
        ServiceState.listenerConnected.value = false
        unregister()
        scope.cancel()
        super.onDestroy()
    }

    private fun unregister() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
    }

    private suspend fun onScreenOn() {
        val s = prefs.current()
        if (!s.monitoring) return
        if (s.aiConsent && dao.waitingCount() > 0) SummaryScheduler.schedule(applicationContext, 0)
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) {
            // ไม่มีล็อกหน้าจอ: แสดง Popup ได้เลย
            delay(600)
            PopupController.showIfNeeded(applicationContext)
        } else if (s.showOnLock) {
            // ผู้ใช้อนุญาตชัดเจนให้แสดงบนหน้าล็อก
            PopupController.notifyOnLock(applicationContext)
        }
        // ค่าเริ่มต้น: ไม่แสดงเนื้อหาส่วนตัวบนหน้าล็อก รอจนปลดล็อก (USER_PRESENT)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // กรองก่อนทำงานอื่นทั้งหมด: ไม่ใช่แอปที่เลือก = ไม่แตะข้อมูลเลย
        val s = cached
        if (!s.monitoring || sbn.packageName !in s.allowedApps) return
        val n = sbn.notification ?: return
        if (sbn.packageName == packageName) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (n.visibility == Notification.VISIBILITY_SECRET) return
        if (n.category in BLOCKED_CATEGORIES) return
        if (sbn.packageName in BLOCKED_PACKAGES) return

        val pkg = sbn.packageName
        val items = extract(n, sbn.postTime)
        if (items.isEmpty()) return

        scope.launch {
            val label = labelOf(pkg)
            var inserted = false
            for ((sender, text, time) in items) {
                if (looksSensitive(text) || looksSensitive(sender)) continue
                val key = "$pkg|$sender|$text"
                val now = System.currentTimeMillis()
                val dup = synchronized(recent) {
                    recent.entries.removeAll { now - it.value > 5000 }
                    recent.put(key, now) != null
                }
                if (dup) continue
                val id = dao.insertMessage(
                    MessageEntity(
                        pkg = pkg, appLabel = label, sender = sender.take(120), text = text.take(600),
                        postTime = time, hash = sha("$pkg|$sender|$text|$time")
                    )
                )
                if (id != -1L) inserted = true
            }
            if (inserted && s.aiConsent && s.backendUrl.isNotBlank()) {
                SummaryScheduler.schedule(applicationContext, s.delaySec.toLong())
            }
        }
    }

    private fun extract(n: Notification, postTime: Long): List<Triple<String, String, Long>> {
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        if (style != null && style.messages.isNotEmpty()) {
            val conv = style.conversationTitle?.toString()
            return style.messages.mapNotNull { m ->
                val t = m.text?.toString().orEmpty()
                if (t.isBlank()) null else {
                    val who = m.person?.name?.toString()
                    val sender = listOfNotNull(conv, who).joinToString(" • ").ifBlank { "-" }
                    Triple(sender, t, m.timestamp)
                }
            }
        }
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString().orEmpty()
        return if (text.isBlank()) emptyList() else listOf(Triple(title.ifBlank { "-" }, text, postTime))
    }

    private fun labelOf(pkg: String): String = labelCache.getOrPut(pkg) {
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) { pkg }
    }

    private fun sha(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        val out = CharArray(d.size * 2)
        for (i in d.indices) {
            val v = d[i].toInt() and 0xFF
            out[i * 2] = HEX[v ushr 4]; out[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(out)
    }

    companion object {
        private val HEX = "0123456789abcdef".toCharArray()
        private val BLOCKED_CATEGORIES = setOf(
            Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM, Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_SERVICE, Notification.CATEGORY_SYSTEM,
            Notification.CATEGORY_STATUS
        )

        // แอปจัดการรหัสผ่าน/ยืนยันตัวตน ไม่อ่านเด็ดขาด
        private val BLOCKED_PACKAGES = setOf(
            "com.x8bit.bitwarden", "com.bitwarden.authenticator", "com.lastpass.lpandroid",
            "com.onepassword.android", "com.agilebits.onepassword", "com.google.android.apps.authenticator2",
            "com.authy.authy", "com.azure.authenticator", "org.keepassdroid", "com.kunzisoft.keepass.free",
            "com.android.systemui", "android"
        )

        private val OTP_WORDS = Regex("otp|one[- ]?time|verification code|passcode|password|รหัส|ยืนยัน", RegexOption.IGNORE_CASE)
        private val DIGITS = Regex("\\b\\d{4,8}\\b")

        /** ข้ามข้อความที่เหมือน OTP/รหัสยืนยัน */
        fun looksSensitive(t: String) = OTP_WORDS.containsMatchIn(t) && DIGITS.containsMatchIn(t)
    }
}
