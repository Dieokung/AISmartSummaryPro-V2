package com.aismart.summarypro.theme

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * นำเข้ารูปจากแกลเลอรี (Photo Picker ไม่ต้องขอสิทธิ์อ่านไฟล์) → ย่อ + แก้ EXIF → เก็บในที่เก็บส่วนตัวของแอป
 * รูปต้นฉบับในเครื่องไม่ถูกแก้ไข/ลบ และไม่มีการอัปโหลดไปที่ใด
 */
object ImageStore {
    private val SHARPEN_SHIFTS = intArrayOf(16, 8, 0)
    private const val IMPORT_MAX_SIDE = 1440
    private const val MAX_INPUT_BYTES = 60L * 1024 * 1024
    private lateinit var dir: File

    // ---- Image Cache (V2.7 หัวข้อ 7) ----
    // จำกัดไม่เกิน 1/8 ของ heap (สูงสุด 48MB) และลดเหลือ 16MB บนเครื่อง RAM น้อย
    private fun newCache(bytes: Int) = object : LruCache<String, Bitmap>(bytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private var cache: LruCache<String, Bitmap> =
        newCache(min(Runtime.getRuntime().maxMemory() / 8, 48L * 1024 * 1024).toInt())

    @Volatile private var lowRam = false

    /** เครื่อง RAM น้อย: ถอดรหัสรูปเล็กลง 25% และใช้ RGB_565 กับรูปที่ไม่มีความโปร่งใส */
    private val sizeFactor: Float get() = if (lowRam) 0.75f else 1f

    // ถอดรหัสทีละไม่เกิน 2 งาน และใช้ thread ลำดับรองลงมา: ไม่แย่งงานวาดหน้าจอ ไม่กิน RAM พุ่งตอนเปิดหน้าที่มีรูปหลายใบ
    private val decodeDispatcher = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "img-decode").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + decodeDispatcher)

    // รูป key เดียวกันที่ถูกขอพร้อมกัน (เช่นการ์ด 10 ใบใช้ภาพเดียวกัน) แชร์งานถอดรหัสเดียว ไม่ทำซ้ำ
    private val inflight = HashMap<String, Deferred<Bitmap?>>()
    private val lock = Any()

    private val importing = AtomicInteger(0)

    fun beginImport() { importing.incrementAndGet() }
    fun endImport() { importing.decrementAndGet() }

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "theme_images").apply { mkdirs() }
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        lowRam = am != null && (am.isLowRamDevice || am.memoryClass <= 96)
        if (lowRam) cache = newCache(min(Runtime.getRuntime().maxMemory() / 8, 16L * 1024 * 1024).toInt())
    }

    /** เรียกจาก Application.onTrimMemory — คืน RAM ให้ระบบตามระดับความกดดัน */
    fun onTrim(level: Int) {
        when {
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> cache.evictAll()
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> cache.trimToSize(cache.maxSize() / 4)   // ผู้ใช้ออกจากหน้าแอป
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> cache.trimToSize(cache.maxSize() / 2)
        }
    }

    /** โหลดรูปของธีมไว้ในแคชล่วงหน้า (ตอนว่าง) เพื่อให้การเปลี่ยนหน้าครั้งแรกไม่กระตุก — ข้ามบนเครื่อง RAM น้อย */
    fun preload(cfg: ThemeConfig) {
        if (lowRam) return
        scope.launch {
            delay(1200)
            ImageSlot.values().forEach { slot ->
                val sp = cfg.images[slot.key] ?: return@forEach
                if (slot == ImageSlot.PROFILE || slot == ImageSlot.ICON_DECOR) return@forEach
                load(sp.path, slot.decodeSide, sp.adjust.blur, sp.adjust.sharpen)
            }
        }
    }

    fun fileOf(name: String): File? =
        if (name.isEmpty() || name.contains('/') || name.contains('\\') || name.contains("..")) null else File(dir, name)

    /** คืนชื่อไฟล์ที่บันทึก หรือ null ถ้าอ่าน/ถอดรหัสรูปไม่ได้ */
    suspend fun import(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        importing.incrementAndGet()
        try {
            val cr = ctx.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return@withContext null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            if (bounds.outWidth.toLong() * bounds.outHeight > 120_000_000L) return@withContext null
            cr.openAssetFileDescriptor(uri, "r")?.use { if (it.length > MAX_INPUT_BYTES) return@withContext null }

            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > IMPORT_MAX_SIDE * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@withContext null

            val orient = try {
                cr.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (e: Exception) { ExifInterface.ORIENTATION_NORMAL }

            val m = Matrix()
            when (orient) {
                ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            }
            val side = max(bmp.width, bmp.height)
            if (side > IMPORT_MAX_SIDE) { val k = IMPORT_MAX_SIDE.toFloat() / side; m.postScale(k, k) }
            if (!m.isIdentity) {
                val t = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (t !== bmp) bmp.recycle()
                bmp = t
            }
            val png = bmp.hasAlpha()
            val name = "img_${System.currentTimeMillis()}_${(Math.random() * 99999).toInt()}" + if (png) ".png" else ".jpg"
            File(dir, name).outputStream().use {
                bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it)
            }
            bmp.recycle()
            name
        } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
        finally { importing.decrementAndGet() }
    }

    /** ดูในแคชอย่างเดียว (ไม่ถอดรหัส) — ใช้เป็นค่าเริ่มต้นของ UI เพื่อไม่ต้อง recompose ซ้ำเมื่อรูปอยู่ในแคชแล้ว */
    fun peek(name: String, maxSide: Int, blur: Int, sharpen: Float): ImageBitmap? =
        cache.get("$name|$maxSide|$blur|${(sharpen * 10).roundToInt()}")?.asImageBitmap()

    /** โหลดรูปตามขนาดที่ใช้จริง (+ blur/sharpen ที่ประมวลผลครั้งเดียวแล้วแคช) — คำขอ key เดียวกันที่มาพร้อมกันแชร์งานเดียว */
    suspend fun load(name: String, maxSide: Int, blur: Int, sharpen: Float): ImageBitmap? {
        val key = "$name|$maxSide|$blur|${(sharpen * 10).roundToInt()}"
        cache.get(key)?.let { return it.asImageBitmap() }
        val job = synchronized(lock) {
            inflight[key] ?: scope.async { decode(key, name, maxSide, blur, sharpen) }.also { d ->
                inflight[key] = d
                d.invokeOnCompletion { synchronized(lock) { inflight.remove(key) } }
            }
        }
        // ผู้ขอยกเลิก (เช่นออกจากหน้า) งานถอดรหัสยังทำต่อจนเสร็จและเข้าแคช เผื่อใช้ครั้งถัดไป
        return job.await()?.asImageBitmap()
    }

    private fun decode(key: String, name: String, maxSide: Int, blur: Int, sharpen: Float): Bitmap? {
        cache.get(key)?.let { return it }
        val bmp = decodeProcessed(name, maxSide, blur, sharpen) ?: return null
        cache.put(key, bmp)
        return bmp
    }

    /** ถอดรหัสตามขนาด + ย่อ + blur/sharpen (ไม่ผ่านแคช) คืน Bitmap ใหม่ที่ผู้เรียกเป็นเจ้าของ */
    private fun decodeProcessed(name: String, maxSide: Int, blur: Int, sharpen: Float): Bitmap? {
        try {
            val f = fileOf(name)?.takeIf { it.exists() } ?: return null
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, b)
            if (b.outWidth <= 0) return null
            val want = max(64, (maxSide * sizeFactor).toInt())
            val target = if (blur > 0) min(want, 360) else want   // ภาพเบลอไม่ต้องละเอียด → ประหยัด RAM/CPU
            var sample = 1
            while (max(b.outWidth, b.outHeight) / (sample * 2) >= target) sample *= 2
            val cfg565 = lowRam && name.endsWith(".jpg") && blur == 0 && sharpen <= 0.01f
            var bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = if (cfg565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            }) ?: return null
            val side = max(bmp.width, bmp.height)
            if (side > target) {
                val k = target.toFloat() / side
                val t = Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * k).toInt()), max(1, (bmp.height * k).toInt()), true)
                if (t !== bmp) bmp.recycle()
                bmp = t
            }
            if (blur > 0) {
                val r = max(1, (blur * 0.5f).toInt())
                val t = boxBlur(bmp, r)
                bmp.recycle(); bmp = t
            } else if (sharpen > 0.01f) {
                val t = sharpen(bmp, sharpen)
                bmp.recycle(); bmp = t
            }
            return bmp
        } catch (e: Exception) { return null } catch (e: OutOfMemoryError) { cache.evictAll(); return null }
    }

    /**
     * วาดรูปที่ปรับแต่งแล้ว (ซูม/หมุน/เลื่อน/สี/Filter/Opacity/Overlay) ลง Bitmap ขนาด w×h
     * ใช้กับการแจ้งเตือนของระบบ (RemoteViews วาดด้วย Compose ไม่ได้) — ผลลัพธ์เหมือนที่ drawAdjusted วาดบนจอ
     * เรียกจาก background thread เท่านั้น
     */
    fun renderAdjusted(name: String, a: ImageAdjust, w: Int, h: Int, round: Boolean = false): Bitmap? {
        if (w <= 0 || h <= 0) return null
        val src = decodeProcessed(name, max(w, h) * 2, a.blur, a.sharpen) ?: return null
        try {
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            if (round) {
                val path = Path().apply { addOval(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW) }
                c.clipPath(path)
            }
            val bw = src.width.toFloat(); val bh = src.height.toFloat()
            val rad = Math.toRadians(a.rotation.toDouble())
            val cs = abs(cos(rad)).toFloat(); val sn = abs(sin(rad)).toFloat()
            val s0 = max(w / (bw * cs + bh * sn), h / (bw * sn + bh * cs))
            val s = s0 * a.zoom
            val m = Matrix()
            m.postTranslate(-bw / 2f, -bh / 2f)
            m.postScale(s, s)
            m.postRotate(a.rotation)
            m.postTranslate(w / 2f + a.offX * w, h / 2f + a.offY * h)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (a.opacity * 255f).roundToInt().coerceIn(0, 255)
                colorMatrixFor(a)?.let { colorFilter = ColorMatrixColorFilter(it) }
            }
            c.drawBitmap(src, m, paint)
            if (a.overlayAlpha > 0f) {
                val oa = (a.overlayAlpha * 255f).roundToInt().coerceIn(0, 255)
                c.drawColor((a.overlayColor and 0x00FFFFFF) or (oa shl 24))
            }
            return out
        } catch (e: Exception) { return null } catch (e: OutOfMemoryError) { return null }
        finally { src.recycle() }
    }

    /** ลบไฟล์รูปที่ไม่มีธีมไหนอ้างอิงแล้ว (ข้ามถ้ากำลังนำเข้ารูปอยู่ กันลบไฟล์ที่เพิ่งสร้าง) */
    fun gc(referenced: Set<String>) {
        if (importing.get() > 0) return
        try {
            dir.listFiles()?.forEach { f ->
                if (f.name in referenced) return@forEach
                if (f.delete()) {
                    // ล้างเฉพาะรายการแคชของไฟล์ที่ลบ (ไม่ล้างทั้งหมด → รูปอื่นที่แสดงอยู่ไม่ต้องถอดรหัสใหม่)
                    val prefix = f.name + "|"
                    cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
                }
            }
        } catch (_: Exception) { }
    }

    fun gcAsync(referenced: Set<String>) {
        scope.launch { gc(referenced) }
    }

    fun clearCache() = cache.evictAll()

    // ---------------- image processing ----------------
    private fun boxBlur(src: Bitmap, r: Int): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        repeat(2) { pass(px, w, h, r, true); pass(px, w, h, r, false) }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun pass(px: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val stride = if (horizontal) 1 else w
        val tmp = IntArray(len)
        val div = 2 * r + 1
        for (l in 0 until lines) {
            val base = if (horizontal) l * w else l
            var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) {
                val p = px[base + k.coerceIn(0, len - 1) * stride]
                sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255
            }
            for (i in 0 until len) {
                tmp[i] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val a = px[base + (i + r + 1).coerceAtMost(len - 1) * stride]
                val d = px[base + (i - r).coerceAtLeast(0) * stride]
                sr += ((a shr 16) and 255) - ((d shr 16) and 255)
                sg += ((a shr 8) and 255) - ((d shr 8) and 255)
                sb += (a and 255) - (d and 255)
            }
            for (i in 0 until len) px[base + i * stride] = tmp[i]
        }
    }

    private fun sharpen(src: Bitmap, amount: Float): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val out = px.copyOf()
        val a = amount * 1.2f
        if (w > 2 && h > 2) for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            var res = px[i] and (0xFF shl 24)
            for (sh in SHARPEN_SHIFTS) {   // V2.8: เดิมสร้าง intArrayOf ใหม่ทุกพิกเซล (หลายล้านอ็อบเจ็กต์ต่อรูป)
                val c = (px[i] shr sh) and 255
                val n = ((px[i - w] shr sh) and 255) + ((px[i + w] shr sh) and 255) +
                    ((px[i - 1] shr sh) and 255) + ((px[i + 1] shr sh) and 255)
                val v = (c * (1f + 4f * a) - a * n).roundToInt().coerceIn(0, 255)
                res = res or (v shl sh)
            }
            out[i] = res
        }
        val o = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        o.setPixels(out, 0, w, 0, 0, w, h)
        return o
    }
}

// ---------------- ColorMatrix: ความสว่าง / คอนทราสต์ / สี / Filter ----------------
private val ID = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)

/** ผลลัพธ์ = ใช้ b ก่อน แล้วตามด้วย a */
private fun mul(a: FloatArray, b: FloatArray): FloatArray {
    val r = FloatArray(20)
    for (i in 0 until 4) for (j in 0 until 5) {
        var s = 0f
        for (k in 0 until 4) s += a[i * 5 + k] * b[k * 5 + j]
        if (j == 4) s += a[i * 5 + 4]
        r[i * 5 + j] = s
    }
    return r
}

private fun satM(s: Float): FloatArray {
    val rw = 0.213f; val gw = 0.715f; val bw = 0.072f
    return floatArrayOf(
        rw * (1 - s) + s, gw * (1 - s), bw * (1 - s), 0f, 0f,
        rw * (1 - s), gw * (1 - s) + s, bw * (1 - s), 0f, 0f,
        rw * (1 - s), gw * (1 - s), bw * (1 - s) + s, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
}

private fun contrastM(c: Float): FloatArray {
    val t = 128f * (1f - c)
    return floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)
}

private fun brightM(b: Float): FloatArray {
    val t = b * 255f
    return floatArrayOf(1f, 0f, 0f, 0f, t, 0f, 1f, 0f, 0f, t, 0f, 0f, 1f, 0f, t, 0f, 0f, 0f, 1f, 0f)
}

private fun filterM(f: Int): FloatArray? = when (f) {
    1 -> satM(0f)
    2 -> floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    3 -> floatArrayOf(1.10f, 0f, 0f, 0f, 8f, 0f, 1.0f, 0f, 0f, 0f, 0f, 0f, 0.88f, 0f, -6f, 0f, 0f, 0f, 1f, 0f)
    4 -> floatArrayOf(0.90f, 0f, 0f, 0f, -4f, 0f, 1.0f, 0f, 0f, 0f, 0f, 0f, 1.12f, 0f, 8f, 0f, 0f, 0f, 1f, 0f)
    5 -> mul(contrastM(1.12f), satM(1.45f))
    6 -> mul(brightM(0.06f), mul(contrastM(0.82f), satM(0.8f)))
    else -> null
}

/** เมทริกซ์สี 4x5 ของการปรับความสว่าง/คอนทราสต์/ความอิ่มสี/Filter — null = ไม่ต้องใช้ (ประหยัดงานวาด) */
fun colorMatrixFor(a: ImageAdjust): FloatArray? {
    if (a.brightness == 0f && a.contrast == 1f && a.saturation == 1f && a.filter == 0) return null
    var m = ID
    filterM(a.filter)?.let { m = mul(it, m) }
    if (a.saturation != 1f) m = mul(satM(a.saturation), m)
    if (a.contrast != 1f) m = mul(contrastM(a.contrast), m)
    if (a.brightness != 0f) m = mul(brightM(a.brightness), m)
    return m
}

/** null = ไม่ต้องใช้ฟิลเตอร์สี (ประหยัดงานวาด) */
fun colorFilterFor(a: ImageAdjust): ColorFilter? =
    colorMatrixFor(a)?.let { ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(it)) }
