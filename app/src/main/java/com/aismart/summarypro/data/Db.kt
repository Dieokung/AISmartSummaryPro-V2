package com.aismart.summarypro.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

object Status {
    const val WAITING = 0
    const val PROCESSING = 1
    const val COMPLETED = 2
    const val FAILED = 3
}

/** หมวดของข้อความ (Smart Priority Inbox) ตัวเลขยิ่งมากยิ่งสำคัญ */
object Cat {
    const val UNCLASSIFIED = -1
    const val GENERAL = 0
    const val TASK = 1
    const val IMPORTANT = 2
    const val URGENT = 3
    const val ALL = -2          // ใช้เป็นตัวกรอง "ทั้งหมด" เท่านั้น ไม่เก็บลงฐานข้อมูล
}

object RStatus {
    const val PENDING_CONFIRM = 0   // รอผู้ใช้ยืนยัน (วัน/เวลาไม่ชัดเจน)
    const val ACTIVE = 1
    const val DONE = 2
}

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["hash"], unique = true),
        Index(value = ["status", "postTime"]),   // waiting()/scrubDone()/purgeDone() ไม่ต้องสแกนทั้งตาราง
        Index(value = ["postTime"])              // รายงาน/Analytics/Search ตามช่วงเวลา
    ]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pkg: String,
    val appLabel: String,
    val sender: String,
    val text: String,
    val postTime: Long,
    val hash: String,
    val status: Int = Status.WAITING,
    val attempts: Int = 0,
    val summaryId: Long? = null,
    // ---- V2.0 (เพิ่มใน Migration 1→2) ----
    @ColumnInfo(defaultValue = "-1") val category: Int = Cat.UNCLASSIFIED,
    @ColumnInfo(defaultValue = "''") val reason: String = "",
    @ColumnInfo(defaultValue = "0") val needsReply: Boolean = false,
    @ColumnInfo(defaultValue = "0") val pinned: Boolean = false,
    @ColumnInfo(defaultValue = "0") val handled: Boolean = false
)

@Entity(tableName = "summaries")
data class SummaryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val pkg: String,
    val appLabel: String,
    val text: String,
    val importance: Int,          // 0 ปกติ, 1 สำคัญ, 2 ด่วน
    val tasksJson: String,
    val repliesJson: String,
    val translation: String,
    val messageCount: Int,
    val pinned: Boolean = false,
    val seen: Boolean = false
)

@Entity(tableName = "reminders", indices = [Index(value = ["dedupKey"], unique = true)])
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val dueAt: Long?,              // null = ยังไม่ทราบวัน/เวลา (ต้องให้ผู้ใช้กำหนด)
    val leadMinutes: Int,          // เตือนล่วงหน้ากี่นาที
    val status: Int,               // RStatus
    val createdAt: Long,
    val pkg: String,               // แอปต้นทาง ("" = ผู้ใช้สร้างเอง)
    val appLabel: String,
    val srcSender: String,         // สำเนาข้อความต้นทาง (ลบได้ที่หน้า Privacy)
    val srcText: String,
    val srcTime: Long,
    val dedupKey: String
)

/** ประวัติคุยกับ AI Assistant (role: 0 = ผู้ใช้, 1 = AI) refs = id ข้อความ/สรุป/Reminder ที่ AI อ้างอิง เช่น "m12,s3" */
@Entity(tableName = "chat_messages")
data class ChatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: Int,
    val text: String,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "''") val refs: String = ""
)

object ChatRole {
    const val USER = 0
    const val AI = 1
}

data class DayCount(val day: String, val c: Int)
data class HourCount(val hour: Int, val c: Int)
data class AppCount(val app: String, val c: Int)

data class DayStats(
    val total: Int,
    val important: Int,
    val needReply: Int,
    val tasks: Int,
    val unhandled: Int
)

data class CatCount(val category: Int, val c: Int)

/** จำนวนข้อความแยกสถานะ ในคำสั่งเดียว (แทน 4 Query เดิม → Room ตรวจ/รันใหม่ 1 ครั้งต่อการเปลี่ยนตาราง แทนที่จะเป็น 4) */
data class MsgCounts(val total: Int, val done: Int, val pending: Int, val failed: Int)

@Dao
interface AppDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(m: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE status = 0 ORDER BY postTime LIMIT :limit")
    suspend fun waiting(limit: Int): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE status = 0")
    suspend fun waitingCount(): Int

    @Query("UPDATE messages SET status = :status WHERE id IN (:ids)")
    suspend fun setStatus(ids: List<Long>, status: Int)

    @Query("UPDATE messages SET status = 2, summaryId = :sid WHERE id IN (:ids)")
    suspend fun complete(ids: List<Long>, sid: Long)

    @Query("UPDATE messages SET status = CASE WHEN attempts + 1 >= :max THEN 3 ELSE 0 END, attempts = attempts + 1 WHERE id IN (:ids)")
    suspend fun fail(ids: List<Long>, max: Int)

    @Query("UPDATE messages SET status = 0, attempts = 0 WHERE status = 3")
    suspend fun retryFailed()

    @Query("UPDATE messages SET status = 0 WHERE status = 1")
    suspend fun resetProcessing()

    @Query("""SELECT COUNT(*) AS total,
        COALESCE(SUM(CASE WHEN status = 2 THEN 1 ELSE 0 END), 0) AS done,
        COALESCE(SUM(CASE WHEN status = 0 OR status = 1 THEN 1 ELSE 0 END), 0) AS pending,
        COALESCE(SUM(CASE WHEN status = 3 THEN 1 ELSE 0 END), 0) AS failed
        FROM messages""")
    fun msgCounts(): Flow<MsgCounts>

    @Query("SELECT COUNT(*) FROM messages")
    fun totalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages WHERE status = 2")
    fun doneCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages WHERE status = 0 OR status = 1")
    fun pendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages WHERE status = 3")
    fun failedCount(): Flow<Int>

    @Query("SELECT * FROM messages WHERE text <> '' ORDER BY postTime DESC LIMIT 100")
    fun recentMessages(): Flow<List<MessageEntity>>

    @Query("DELETE FROM messages WHERE status = 2 AND postTime < :before")
    suspend fun purgeDone(before: Long)

    @Insert
    suspend fun insertSummary(s: SummaryEntity): Long

    // จำกัดไม่เกิน 500 รายการ (เดิมไม่จำกัด: ที่ปักหมุดไม่ถูกลบอัตโนมัติ จึงโตได้ไม่สิ้นสุด)
    @Query("SELECT * FROM summaries ORDER BY pinned DESC, createdAt DESC LIMIT 500")
    fun summaries(): Flow<List<SummaryEntity>>

    @Query("SELECT * FROM summaries ORDER BY createdAt DESC LIMIT 3")
    fun latest(): Flow<List<SummaryEntity>>

    @Query("SELECT * FROM summaries WHERE seen = 0 OR pinned = 1 ORDER BY pinned DESC, importance DESC, createdAt DESC LIMIT 30")
    suspend fun popupItems(): List<SummaryEntity>

    @Query("UPDATE summaries SET seen = 1 WHERE id IN (:ids)")
    suspend fun markSeen(ids: List<Long>)

    @Query("UPDATE summaries SET pinned = NOT pinned WHERE id = :id")
    suspend fun togglePin(id: Long)

    @Query("DELETE FROM summaries WHERE id = :id")
    suspend fun deleteSummary(id: Long)

    @Query("DELETE FROM summaries WHERE pinned = 0 AND createdAt < :before")
    suspend fun purgeSummaries(before: Long)

    @Query("DELETE FROM messages")
    suspend fun clearMessages()

    @Query("DELETE FROM summaries")
    suspend fun clearSummaries()

    // ---------- V2.0: Priority Inbox ----------
    @Query("UPDATE messages SET category = :cat, reason = :reason, needsReply = :needsReply WHERE id = :id")
    suspend fun classify(id: Long, cat: Int, reason: String, needsReply: Boolean)

    @Query("SELECT * FROM messages WHERE text <> '' AND (:cat = -2 OR category = :cat) ORDER BY handled ASC, pinned DESC, category DESC, postTime DESC LIMIT 200")
    fun inbox(cat: Int): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE text <> '' AND category = 3 AND handled = 0 ORDER BY postTime DESC LIMIT 3")
    fun urgent(): Flow<List<MessageEntity>>

    @Query("UPDATE messages SET pinned = NOT pinned WHERE id = :id")
    suspend fun toggleMessagePin(id: Long)

    @Query("UPDATE messages SET handled = NOT handled WHERE id = :id")
    suspend fun toggleHandled(id: Long)

    @Query("SELECT category, COUNT(*) AS c FROM messages WHERE postTime >= :from AND postTime < :to GROUP BY category")
    fun catCounts(from: Long, to: Long): Flow<List<CatCount>>

    // ---------- V2.0: Daily Briefing (คำนวณจากข้อมูลจริง ไม่มีตารางสำเนา จึงไม่นับซ้ำ) ----------
    @Query("""SELECT COUNT(*) AS total,
        COALESCE(SUM(CASE WHEN category >= 2 THEN 1 ELSE 0 END), 0) AS important,
        COALESCE(SUM(CASE WHEN needsReply = 1 THEN 1 ELSE 0 END), 0) AS needReply,
        COALESCE(SUM(CASE WHEN category = 1 THEN 1 ELSE 0 END), 0) AS tasks,
        COALESCE(SUM(CASE WHEN handled = 0 AND (category >= 1 OR needsReply = 1) THEN 1 ELSE 0 END), 0) AS unhandled
        FROM messages WHERE postTime >= :from AND postTime < :to""")
    fun dayStats(from: Long, to: Long): Flow<DayStats>

    @Query("SELECT * FROM summaries WHERE createdAt >= :from AND createdAt < :to AND importance >= 1 ORDER BY importance DESC, createdAt DESC LIMIT 5")
    fun highlights(from: Long, to: Long): Flow<List<SummaryEntity>>

    @Query("SELECT DISTINCT strftime('%Y-%m-%d', postTime / 1000, 'unixepoch', 'localtime') FROM messages ORDER BY 1 DESC LIMIT 60")
    fun messageDays(): Flow<List<String>>

    /** ลบเฉพาะเนื้อหา เก็บเมทาดาทา (เวลา/แอป/หมวด) ไว้ให้รายงานย้อนหลังนับถูกต้อง */
    @Query("UPDATE messages SET text = '', sender = '' WHERE status = 2 AND postTime < :before AND text <> ''")
    suspend fun scrubDone(before: Long)

    @Query("DELETE FROM messages WHERE postTime < :before AND text = ''")
    suspend fun purgeScrubbed(before: Long)

    // ---------- V2.0: Reminder ----------
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReminder(r: ReminderEntity): Long

    @Update
    suspend fun updateReminder(r: ReminderEntity)

    @Query("SELECT * FROM reminders ORDER BY CASE status WHEN 0 THEN 0 WHEN 1 THEN 1 ELSE 2 END, (dueAt IS NULL), dueAt")
    fun reminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun reminder(id: Long): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE status = 1 AND dueAt IS NOT NULL AND dueAt > :now")
    suspend fun upcomingReminders(now: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE dueAt >= :from AND dueAt < :to ORDER BY dueAt")
    fun remindersBetween(from: Long, to: Long): Flow<List<ReminderEntity>>

    @Query("SELECT COUNT(*) FROM reminders WHERE status = 0")
    fun pendingReminderCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM reminders WHERE status = 1")
    fun activeReminderCount(): Flow<Int>

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminder(id: Long)

    @Query("DELETE FROM reminders WHERE status = 2")
    suspend fun clearDoneReminders()

    // ---------- V2.0 ครึ่งหลัง: AI Assistant (Chat) ----------
    @Insert
    suspend fun insertChat(c: ChatEntity): Long

    @Query("SELECT * FROM chat_messages ORDER BY createdAt ASC, id ASC LIMIT 200")
    fun chats(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM (SELECT * FROM chat_messages ORDER BY createdAt DESC, id DESC LIMIT :n) ORDER BY createdAt ASC, id ASC")
    suspend fun lastChats(n: Int): List<ChatEntity>

    @Query("DELETE FROM chat_messages")
    suspend fun clearChats()

    @Query("DELETE FROM chat_messages WHERE createdAt < :before")
    suspend fun purgeChats(before: Long)

    /** ข้อความในขอบเขตที่ผู้ใช้อนุญาต (เฉพาะที่ยังมีเนื้อหา) ใหม่สุดก่อน */
    @Query("SELECT * FROM messages WHERE text <> '' AND postTime >= :from ORDER BY postTime DESC LIMIT :limit")
    suspend fun messagesSince(from: Long, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM summaries WHERE createdAt >= :from ORDER BY createdAt DESC LIMIT :limit")
    suspend fun summariesSince(from: Long, limit: Int): List<SummaryEntity>

    @Query("SELECT * FROM reminders WHERE status IN (0, 1) OR createdAt >= :from ORDER BY (dueAt IS NULL), dueAt LIMIT :limit")
    suspend fun remindersForChat(from: Long, limit: Int): List<ReminderEntity>

    // ---------- V2.8 Part 2: Voice Assistant (อ่านอย่างเดียว ใช้ index postTime เดิม ไม่เปลี่ยน schema) ----------
    @Query("SELECT COUNT(*) FROM messages WHERE postTime >= :from AND postTime < :to")
    suspend fun countBetween(from: Long, to: Long): Int

    @Query("SELECT * FROM messages WHERE text <> '' AND category >= 2 AND postTime >= :from ORDER BY category DESC, postTime DESC LIMIT :limit")
    suspend fun importantSince(from: Long, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE text <> '' AND needsReply = 1 AND handled = 0 AND postTime >= :from ORDER BY postTime DESC LIMIT :limit")
    suspend fun needReplySince(from: Long, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id IN (:ids)")
    suspend fun messagesByIds(ids: List<Long>): List<MessageEntity>

    @Query("SELECT * FROM summaries WHERE id IN (:ids)")
    suspend fun summariesByIds(ids: List<Long>): List<SummaryEntity>

    @Query("SELECT * FROM reminders WHERE id IN (:ids)")
    suspend fun remindersByIds(ids: List<Long>): List<ReminderEntity>

    // ---------- V2.0 ครึ่งหลัง: Analytics (คำนวณจากตาราง messages โดยตรง ไม่เก็บสำเนา) ----------
    @Query("SELECT strftime('%Y-%m-%d', postTime / 1000, 'unixepoch', 'localtime') AS day, COUNT(*) AS c FROM messages WHERE postTime >= :from GROUP BY day ORDER BY day")
    fun dailyCounts(from: Long): Flow<List<DayCount>>

    @Query("SELECT CAST(strftime('%H', postTime / 1000, 'unixepoch', 'localtime') AS INTEGER) AS hour, COUNT(*) AS c FROM messages WHERE postTime >= :from GROUP BY hour")
    fun hourCounts(from: Long): Flow<List<HourCount>>

    @Query("SELECT appLabel AS app, COUNT(*) AS c FROM messages WHERE postTime >= :from GROUP BY pkg ORDER BY c DESC LIMIT 5")
    fun topApps(from: Long): Flow<List<AppCount>>

    @Query("SELECT category, COUNT(*) AS c FROM messages WHERE postTime >= :from GROUP BY category")
    fun catCountsSince(from: Long): Flow<List<CatCount>>

    // ---------- V2.0 ครึ่งหลัง: Smart Search (AND ของคำค้นสูงสุด 3 คำ ค้นใน เนื้อหา/ผู้ส่ง/ชื่อแอป/เหตุผล) ----------
    @Query("""SELECT * FROM messages WHERE postTime >= :from AND (:cat = -2 OR category = :cat)
        AND (text LIKE :t1 ESCAPE '\' OR sender LIKE :t1 ESCAPE '\' OR appLabel LIKE :t1 ESCAPE '\' OR reason LIKE :t1 ESCAPE '\')
        AND (text LIKE :t2 ESCAPE '\' OR sender LIKE :t2 ESCAPE '\' OR appLabel LIKE :t2 ESCAPE '\' OR reason LIKE :t2 ESCAPE '\')
        AND (text LIKE :t3 ESCAPE '\' OR sender LIKE :t3 ESCAPE '\' OR appLabel LIKE :t3 ESCAPE '\' OR reason LIKE :t3 ESCAPE '\')
        ORDER BY postTime DESC LIMIT 100""")
    fun searchMessages(t1: String, t2: String, t3: String, from: Long, cat: Int): Flow<List<MessageEntity>>

    @Query("""SELECT * FROM summaries WHERE createdAt >= :from
        AND (text LIKE :t1 ESCAPE '\' OR appLabel LIKE :t1 ESCAPE '\')
        AND (text LIKE :t2 ESCAPE '\' OR appLabel LIKE :t2 ESCAPE '\')
        AND (text LIKE :t3 ESCAPE '\' OR appLabel LIKE :t3 ESCAPE '\')
        ORDER BY createdAt DESC LIMIT 30""")
    fun searchSummaries(t1: String, t2: String, t3: String, from: Long): Flow<List<SummaryEntity>>

    @Query("""SELECT * FROM reminders WHERE createdAt >= :from
        AND (title LIKE :t1 ESCAPE '\' OR appLabel LIKE :t1 ESCAPE '\' OR srcText LIKE :t1 ESCAPE '\' OR srcSender LIKE :t1 ESCAPE '\')
        AND (title LIKE :t2 ESCAPE '\' OR appLabel LIKE :t2 ESCAPE '\' OR srcText LIKE :t2 ESCAPE '\' OR srcSender LIKE :t2 ESCAPE '\')
        AND (title LIKE :t3 ESCAPE '\' OR appLabel LIKE :t3 ESCAPE '\' OR srcText LIKE :t3 ESCAPE '\' OR srcSender LIKE :t3 ESCAPE '\')
        ORDER BY (dueAt IS NULL), dueAt LIMIT 30""")
    fun searchReminders(t1: String, t2: String, t3: String, from: Long): Flow<List<ReminderEntity>>

    /** ลบสำเนาข้อความต้นทางของ Reminder (ใช้ตอน "ลบประวัติทั้งหมด") แต่เก็บ Reminder ไว้ */
    @Query("UPDATE reminders SET srcText = '', srcSender = ''")
    suspend fun scrubReminderSources()
}

/**
 * Migration 1→2: เพิ่มคอลัมน์ใหม่ในตาราง messages และสร้างตาราง reminders
 * ข้อมูลเดิมทั้งหมดคงอยู่ (ข้อความเดิมจะเป็น category = -1 "ยังไม่จัดหมวด")
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `category` INTEGER NOT NULL DEFAULT -1")
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `reason` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `needsReply` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `pinned` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `handled` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `reminders` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, `dueAt` INTEGER, `leadMinutes` INTEGER NOT NULL, " +
                "`status` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `pkg` TEXT NOT NULL, " +
                "`appLabel` TEXT NOT NULL, `srcSender` TEXT NOT NULL, `srcText` TEXT NOT NULL, " +
                "`srcTime` INTEGER NOT NULL, `dedupKey` TEXT NOT NULL)"
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_reminders_dedupKey` ON `reminders` (`dedupKey`)")
    }
}

/**
 * Migration 2→3 (V2.0 ครึ่งหลัง): เพิ่มตาราง chat_messages สำหรับ AI Assistant
 * ไม่แตะตารางเดิม ข้อมูลผู้ใช้ทั้งหมดคงอยู่ (Analytics/Search คำนวณจากตารางเดิม ไม่ต้องมีตารางใหม่)
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chat_messages` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`role` INTEGER NOT NULL, `text` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "`refs` TEXT NOT NULL DEFAULT '')"
        )
    }
}

/** Migration 3→4 (V2.8): เพิ่ม index ให้ตาราง messages เท่านั้น ไม่แตะข้อมูลผู้ใช้ */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_status_postTime` ON `messages` (`status`, `postTime`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_postTime` ON `messages` (`postTime`)")
    }
}

@Database(
    entities = [MessageEntity::class, SummaryEntity::class, ReminderEntity::class, ChatEntity::class],
    version = 4,
    exportSchema = false
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(ctx: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "summary.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)   // ห้ามใช้ fallbackToDestructiveMigration: ต้องไม่ลบข้อมูลผู้ใช้
                .build().also { inst = it }
        }
    }
}
