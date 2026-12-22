package com.aismart.summarypro.theme

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** ข้อมูลย่อของธีมสำหรับแสดงในรายการ (สีตัวอย่าง + ชื่อ) */
data class ThemeMeta(val id: String, val name: String, val primary: Int, val bg: Int, val hasImage: Boolean)

sealed class ThemeImport {
    data class Ok(val id: String, val name: String, val droppedImages: Int) : ThemeImport()
    data class Fail(val reason: String) : ThemeImport()
}

/**
 * V2.7 หัวข้อ 5: ระบบธีมหลายชุด
 * - ธีมแต่ละชุด = ไฟล์ JSON หนึ่งไฟล์ใน filesDir/theme/lib/<id>.json (สี รูป การตั้งค่าปรับรูป Animation Notification ทั้งหมด)
 * - ไฟล์รูปอยู่ที่ filesDir/theme_images (ไม่ซ้ำกัน ธีมหลายชุดอ้างไฟล์เดียวกันได้ เพราะรูปไม่ถูกแก้ ค่าปรับเก็บใน JSON)
 * - index.json เก็บธีมที่ใช้งานอยู่และลำดับ  ทุกอย่างอยู่ในแคชหน่วยความจำ สลับธีมจึงทันที ไม่ต้องอ่านไฟล์
 * - ไฟล์ส่งออก = zip (theme.json + โฟลเดอร์ images) นำเข้าผ่าน ImageStore.import เสมอ → ตรวจรูป/ย่อขนาดซ้ำ กันไฟล์แปลกปลอม
 */
object ThemeLibrary {
    const val MAX_THEMES = 20
    private const val FORMAT = "aismart-theme"
    private const val MAX_ENTRIES = 40
    private const val MAX_TOTAL_BYTES = 60L * 1024 * 1024
    private const val MAX_JSON_BYTES = 256 * 1024
    private val ID_RE = Regex("^[A-Za-z0-9_]{1,40}$")
    private val IMG_RE = Regex("^[A-Za-z0-9_.\\-]{1,80}$")

    var items: List<ThemeMeta> by mutableStateOf(emptyList())
        private set
    var activeId: String by mutableStateOf("")
        private set

    private val cache = LinkedHashMap<String, ThemeConfig>()
    private lateinit var dir: File
    private lateinit var legacy: File
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "theme-io").apply { isDaemon = true } }

    /** โหลดไลบรารี (เรียกครั้งเดียวตอนเริ่มแอป) คืนค่าธีมที่ใช้งานอยู่ */
    fun init(ctx: Context): ThemeConfig {
        val base = File(ctx.filesDir, "theme").apply { mkdirs() }
        dir = File(base, "lib").apply { mkdirs() }
        legacy = File(base, "current.json")

        var order: List<String> = emptyList()
        var active = ""
        try {
            val idx = File(dir, "index.json")
            if (idx.exists()) {
                val j = JSONObject(idx.readText())
                active = j.optString("active", "")
                val a = j.optJSONArray("order")
                if (a != null) order = (0 until a.length()).map { a.optString(it) }
            }
        } catch (_: Exception) { }

        val loaded = LinkedHashMap<String, ThemeConfig>()
        dir.listFiles()?.filter { it.name.endsWith(".json") && it.name != "index.json" }
            ?.sortedBy { it.lastModified() }?.forEach { f ->
                val id = f.name.removeSuffix(".json")
                if (!ID_RE.matches(id)) return@forEach
                try { loaded[id] = ThemeConfig.from(JSONObject(f.readText())) } catch (_: Exception) { }
            }
        cache.clear()
        order.forEach { id -> loaded[id]?.let { cache[id] = it } }
        loaded.forEach { (id, c) -> if (id !in cache) cache[id] = c }

        // ย้ายธีมเดียวของ V2.7 ครึ่งแรก (current.json) เข้าไลบรารีครั้งแรก
        if (cache.isEmpty()) {
            val c = try {
                if (legacy.exists()) ThemeConfig.from(JSONObject(legacy.readText())) else ThemeConfig()
            } catch (_: Exception) { ThemeConfig() }
            val id = newId()
            cache[id] = c
            write(id, c)
            active = id
        }
        if (active !in cache) active = cache.keys.first()
        activeId = active
        writeIndex()
        refresh()
        return cache.getValue(active)
    }

    fun get(id: String): ThemeConfig? = cache[id]

    /** ไฟล์รูปที่ธีมทุกชุดอ้างถึง (ใช้กันไม่ให้ GC ลบรูปของธีมที่ไม่ได้ใช้อยู่) */
    fun referencedImages(): Set<String> {
        val out = HashSet<String>()
        cache.values.forEach { c -> c.images.values.forEach { out.add(it.path) } }
        return out
    }

    fun save(id: String, c: ThemeConfig) {
        if (id !in cache) return
        cache[id] = c
        write(id, c)
        refresh()
    }

    fun setActive(id: String) {
        if (id !in cache) return
        activeId = id
        writeIndex()
    }

    fun canAdd() = cache.size < MAX_THEMES

    /** สร้างธีมใหม่จาก base (null = ค่าเริ่มต้น) คืน id หรือ null ถ้าครบจำนวนสูงสุด */
    fun create(name: String, base: ThemeConfig? = null): String? {
        if (!canAdd()) return null
        val id = newId()
        val c = (base ?: ThemeConfig()).copy(name = uniqueName(cleanName(name)))
        cache[id] = c
        write(id, c)
        writeIndex()
        refresh()
        return id
    }

    /** คัดลอกธีม; override = ใช้ค่าที่กำลังแก้อยู่แทนค่าที่บันทึก (กรณีธีมที่เปิดอยู่) */
    fun duplicate(id: String, override: ThemeConfig? = null): String? {
        val src = override ?: cache[id] ?: return null
        return create(src.name + " (คัดลอก)", src)
    }

    fun rename(id: String, name: String) {
        val c = cache[id] ?: return
        save(id, c.copy(name = cleanName(name, c.name)))
    }

    /** ลบธีม คืน id ของธีมที่ใช้งานหลังลบ (ถ้าลบธีมสุดท้าย จะสร้างธีมเริ่มต้นให้) */
    fun delete(id: String): String {
        if (id !in cache) return activeId
        cache.remove(id)
        val f = File(dir, "$id.json")
        io.execute { try { f.delete() } catch (_: Exception) { } }
        if (cache.isEmpty()) {
            val nid = newId()
            val c = ThemeConfig()
            cache[nid] = c
            write(nid, c)
        }
        if (activeId == id || activeId !in cache) activeId = cache.keys.first()
        writeIndex()
        refresh()
        return activeId
    }

    private fun uniqueName(base: String): String {
        val names = cache.values.map { it.name }.toSet()
        if (base !in names) return base
        var n = 2
        while (true) {
            val suffix = " $n"
            val cand = base.take(40 - suffix.length) + suffix
            if (cand !in names) return cand
            n++
        }
    }

    private fun newId(): String {
        while (true) {
            val id = "t" + System.currentTimeMillis().toString(36) + (Math.random() * 46656).toInt().toString(36)
            if (id !in cache) return id
        }
    }

    private fun refresh() {
        items = cache.map { (id, c) ->
            ThemeMeta(id, c.name, c.col(ColorKey.PRIMARY), c.col(ColorKey.BG), c.images.isNotEmpty())
        }
    }

    private fun write(id: String, c: ThemeConfig) {
        val text = c.toJson().toString()
        val f = File(dir, "$id.json")
        io.execute { atomicWrite(f, text) }
    }

    private fun writeIndex() {
        val text = JSONObject().put("active", activeId).put("order", JSONArray(cache.keys.toList())).toString()
        val f = File(dir, "index.json")
        io.execute { atomicWrite(f, text) }
    }

    private fun atomicWrite(f: File, text: String) {
        try {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() }
        } catch (_: Exception) { }
    }

    // ------------------------------------------------------------------ Export / Import

    /** ส่งออกธีมเป็นไฟล์ zip ไปที่ uri ที่ผู้ใช้เลือก (Storage Access Framework — ไม่ต้องขอสิทธิ์ไฟล์) */
    suspend fun export(ctx: Context, c: ThemeConfig, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val out = ctx.contentResolver.openOutputStream(uri, "w") ?: return@withContext false
            ZipOutputStream(out.buffered()).use { z ->
                val json = c.toJson().put("format", FORMAT).put("version", 1).toString()
                z.putNextEntry(ZipEntry("theme.json"))
                z.write(json.toByteArray(Charsets.UTF_8))
                z.closeEntry()
                c.images.values.map { it.path }.toSet().forEach { name ->
                    val f = ImageStore.fileOf(name)?.takeIf { it.exists() } ?: return@forEach
                    z.putNextEntry(ZipEntry("images/$name"))
                    f.inputStream().use { it.copyTo(z) }
                    z.closeEntry()
                }
            }
            true
        } catch (e: Exception) { false }
    }

    /** นำเข้าธีมจากไฟล์ zip — สร้างเป็นธีมใหม่เสมอ ไม่ทับธีมเดิม ไม่สลับธีมให้เอง */
    suspend fun import(ctx: Context, uri: Uri): ThemeImport = withContext(Dispatchers.IO) {
        // cache ถูกแตะจาก Main thread เท่านั้น
        if (!withContext(Dispatchers.Main) { canAdd() }) {
            return@withContext ThemeImport.Fail("มีธีมครบ $MAX_THEMES ชุดแล้ว ลบธีมที่ไม่ใช้ก่อน")
        }
        val tmp = File(ctx.cacheDir, "theme_import_${System.currentTimeMillis()}").apply { mkdirs() }
        ImageStore.beginImport()
        try {
            var jsonText: String? = null
            val files = HashSet<String>()
            var total = 0L
            var entries = 0
            val input = ctx.contentResolver.openInputStream(uri)
                ?: return@withContext ThemeImport.Fail("เปิดไฟล์ไม่ได้")
            ZipInputStream(input.buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    if (++entries > MAX_ENTRIES) return@withContext ThemeImport.Fail("ไฟล์ธีมนี้มีรายการมากผิดปกติ")
                    val raw = e.name
                    val isJson = raw == "theme.json"
                    val imgName = if (raw.startsWith("images/")) raw.removePrefix("images/") else null
                    // กัน zip-slip: รับเฉพาะ theme.json และ images/<ชื่อไฟล์เปล่า>
                    if (!isJson && (imgName == null || !IMG_RE.matches(imgName) || imgName.contains(".."))) continue
                    val buf = ByteArrayOutputStream()
                    val tmpFile = if (isJson) null else File(tmp, imgName!!)
                    val sink = tmpFile?.outputStream()
                    val chunk = ByteArray(16 * 1024)
                    try {
                        while (true) {
                            val n = z.read(chunk)
                            if (n < 0) break
                            total += n
                            if (total > MAX_TOTAL_BYTES) return@withContext ThemeImport.Fail("ไฟล์ธีมใหญ่เกินไป")
                            if (isJson) {
                                if (buf.size() + n > MAX_JSON_BYTES) return@withContext ThemeImport.Fail("ไฟล์ธีมไม่ถูกต้อง")
                                buf.write(chunk, 0, n)
                            } else sink!!.write(chunk, 0, n)
                        }
                    } finally { sink?.close() }
                    if (isJson) jsonText = buf.toString("UTF-8") else files.add(imgName!!)
                }
            }
            val jt = jsonText ?: return@withContext ThemeImport.Fail("ไม่พบข้อมูลธีมในไฟล์นี้")
            val j = try { JSONObject(jt) } catch (e: Exception) { return@withContext ThemeImport.Fail("อ่านข้อมูลธีมไม่ได้") }
            if (j.optString("format") != FORMAT) return@withContext ThemeImport.Fail("นี่ไม่ใช่ไฟล์ธีมของแอปนี้")
            val parsed = ThemeConfig.from(j)

            // รูปทุกรูปต้องผ่าน ImageStore.import (ตรวจว่าเป็นรูปจริง ย่อขนาด แก้ EXIF) → ได้ชื่อไฟล์ใหม่
            val remap = HashMap<String, String>()
            var dropped = 0
            val images = HashMap<String, ImageSpec>()
            parsed.images.forEach { (slotKey, spec) ->
                if (ImageSlot.values().none { it.key == slotKey }) return@forEach
                val newName = remap.getOrPut(spec.path) {
                    if (spec.path !in files) "" else (ImageStore.import(ctx, Uri.fromFile(File(tmp, spec.path))) as? ImageImportResult.Ok)?.name ?: ""
                }
                if (newName.isEmpty()) dropped++ else images[slotKey] = spec.copy(path = newName)
            }
            val made = withContext(Dispatchers.Main) {
                create(parsed.name, parsed.copy(images = images))?.let { it to cache.getValue(it).name }
            } ?: return@withContext ThemeImport.Fail("มีธีมครบ $MAX_THEMES ชุดแล้ว")
            ThemeImport.Ok(made.first, made.second, dropped)
        } catch (e: Exception) {
            ThemeImport.Fail("นำเข้าไม่สำเร็จ ไฟล์อาจเสียหาย")
        } catch (e: OutOfMemoryError) {
            ThemeImport.Fail("หน่วยความจำไม่พอสำหรับไฟล์นี้")
        } finally {
            ImageStore.endImport()
            try { tmp.deleteRecursively() } catch (_: Exception) { }
        }
    }
}
