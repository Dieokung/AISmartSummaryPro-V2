package com.aismart.summarypro

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.aismart.summarypro.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * ตั้งเวลาเตือนด้วย AlarmManager แบบ setAndAllowWhileIdle (ไม่ต้องขอสิทธิ์ Exact Alarm)
 * ข้อจำกัด: ระบบอาจเลื่อนเวลาเตือนได้หลายนาทีเมื่ออยู่ในโหมดประหยัดพลังงาน (Doze)
 */
object ReminderScheduler {
    private fun pi(ctx: Context, id: Long): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, id.toInt(),
            Intent(ctx, ReminderReceiver::class.java).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /** @return true ถ้าตั้งเวลาได้ (ACTIVE และมีเวลาที่ยังไม่ผ่าน) */
    fun schedule(ctx: Context, r: ReminderEntity): Boolean {
        cancel(ctx, r.id)
        val due = r.dueAt ?: return false
        if (r.status != RStatus.ACTIVE) return false
        val now = System.currentTimeMillis()
        if (due <= now) return false
        // ถ้าเลยเวลาเตือนล่วงหน้าไปแล้วแต่ยังไม่ถึงเวลานัด ให้เตือนทันที
        val trigger = maxOf(due - r.leadMinutes * 60_000L, now + 2_000L)
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi(ctx, r.id))
        return true
    }

    fun cancel(ctx: Context, id: Long) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pi(ctx, id))
        NotificationManagerCompat.from(ctx).cancel(NOTIF_BASE + id.toInt())
    }

    suspend fun rescheduleAll(ctx: Context) {
        val dao = AppDb.get(ctx).dao()
        dao.upcomingReminders(System.currentTimeMillis()).forEach { schedule(ctx, it) }
    }

    const val EXTRA_ID = "reminder_id"
    const val NOTIF_BASE = 10_000
}

class ReminderReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ReminderScheduler.EXTRA_ID, -1L)
        if (id < 0) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val r = AppDb.get(app).dao().reminder(id)
                if (r != null && r.status == RStatus.ACTIVE &&
                    NotificationManagerCompat.from(app).areNotificationsEnabled()
                ) {
                    val open = PendingIntent.getActivity(
                        app, id.toInt(),
                        Intent(app, MainActivity::class.java)
                            .putExtra("route", "reminders")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    // เวอร์ชันสาธารณะ (หน้าล็อก) ไม่แสดงหัวข้อ เพื่อความเป็นส่วนตัว
                    val pub = NotificationCompat.Builder(app, App.CHANNEL_REMINDER)
                        .setSmallIcon(R.drawable.ic_stat)
                        .setContentTitle("มี Reminder ถึงเวลา")
                        .build()
                    val n = NotificationCompat.Builder(app, App.CHANNEL_REMINDER)
                        .setSmallIcon(R.drawable.ic_stat)
                        .setColor(NotifRender.accentInt(com.aismart.summarypro.theme.ThemeRuntime.cfg))
                        .setContentTitle(r.title)
                        .setContentText(fmtDue(r.dueAt))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setCategory(NotificationCompat.CATEGORY_REMINDER)
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .setPublicVersion(pub)
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build()
                    NotificationManagerCompat.from(app).notify(ReminderScheduler.NOTIF_BASE + id.toInt(), n)
                }
            } catch (e: Exception) {
                // ไม่บันทึกเนื้อหา Reminder ลง log
            } finally {
                pending.finish()
            }
        }
    }
}

/** ตั้งเวลาเตือนใหม่หลังรีบูตเครื่อง/อัปเดตแอป (ระบบล้าง Alarm ตอนรีบูต) */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { ReminderScheduler.rescheduleAll(app) } catch (e: Exception) { } finally { pending.finish() }
        }
    }
}

/** สร้าง Reminder จากงานที่ AI ตรวจพบ — ใช้ร่วมกับ SummaryWorker */
object ReminderFactory {

    private fun key(s: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)

    /**
     * วัน+เวลาชัดเจนและยังไม่ผ่าน และ AI ไม่ได้ระบุว่าไม่แน่ใจ → ACTIVE
     * นอกนั้น → PENDING_CONFIRM ให้ผู้ใช้ตรวจ/แก้/ยืนยันก่อน (ยังไม่ตั้งเวลาเตือน)
     */
    suspend fun fromTask(
        ctx: Context, s: AppSettings, task: AiTask, src: MessageEntity?, pkg: String, appLabel: String
    ): Boolean {
        val title = task.title.trim().take(120)
        if (title.isEmpty()) return false
        val now = System.currentTimeMillis()
        val due = parseDue(task.date, task.time)
        val clear = due != null && due > now && !task.ambiguous
        val status = if (clear && s.reminderAuto) RStatus.ACTIVE else RStatus.PENDING_CONFIRM
        val r = ReminderEntity(
            title = title, dueAt = due, leadMinutes = s.reminderLead, status = status, createdAt = now,
            pkg = pkg, appLabel = appLabel,
            srcSender = src?.sender.orEmpty().take(120), srcText = src?.text.orEmpty().take(300),
            srcTime = src?.postTime ?: now,
            dedupKey = key("$pkg|$title|${task.date}|${task.time}")
        )
        val dao = AppDb.get(ctx).dao()
        val id = dao.insertReminder(r)
        if (id == -1L) return false          // ซ้ำ: ข้าม
        if (status == RStatus.ACTIVE) ReminderScheduler.schedule(ctx, r.copy(id = id))
        return true
    }
}
