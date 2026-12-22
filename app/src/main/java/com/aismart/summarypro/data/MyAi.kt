package com.aismart.summarypro.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/** โปรไฟล์ ตัวตน AI และจิบิ (เก็บในพื้นที่ส่วนตัวของแอป) */
object MyAi {
    lateinit var app: Context
    private val sp get() = app.getSharedPreferences("my_ai", Context.MODE_PRIVATE)

    val fields = listOf(
        "userName" to "ชื่อของคุณ", "callMe" to "ให้ AI เรียกคุณว่า", "about" to "เกี่ยวกับคุณ / เป้าหมาย / ความสนใจ",
        "aiName" to "ชื่อ AI", "role" to "บทบาท AI", "style" to "บุคลิก ความเป็นทางการ และความยาวคำตอบ",
        "greeting" to "คำทักทาย", "lang" to "ภาษาที่ให้ตอบ"
    )

    fun text(k: String) = sp.getString(k, "").orEmpty()
    fun setText(k: String, v: String) = sp.edit().putString(k, v.take(300)).apply()
    fun num(k: String, d: Int) = sp.getInt(k, d)
    fun setNum(k: String, v: Int) = sp.edit().putInt(k, v).apply()

    /** ส่งไปกับคำถามเฉพาะเมื่อผู้ใช้เปิดอนุญาต */
    fun persona(): String = if (num("share", 0) == 0) "" else
        fields.filter { text(it.first).isNotBlank() }.joinToString("\n") { "${it.second}: ${text(it.first)}" }

    fun image(state: String): File {
        val p = num("preset", 0)
        val pre = if (p == 0 || state == "PROFILE") "" else "p${p}_"
        return File(app.filesDir, "chibi_$pre$state.png")
    }

    private val cache = object : android.util.LruCache<String, Bitmap>(6 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    fun bitmap(f: File): Bitmap? {
        if (!f.exists()) return null
        val key = "${f.path}:${f.lastModified()}:${f.length()}"
        return cache.get(key) ?: BitmapFactory.decodeFile(f.path)?.also { cache.put(key, it) }
    }

    /** ย่อภาพก่อนเก็บ (ด้านยาวไม่เกินราว 512px) คงพื้นหลังโปร่งใส */
    fun import(state: String, uri: Uri): Boolean = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        o.inSampleSize = 1
        while (maxOf(o.outWidth, o.outHeight) / o.inSampleSize > 512) o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        val b = app.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }!!
        image(state).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.isSuccess
}
