package com.aismart.summarypro.ui

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aismart.summarypro.data.dashboard.Team
import com.aismart.summarypro.data.dashboard.awaitBytes
import com.aismart.summarypro.data.dashboard.dashboardHttp
import com.caverock.androidsvg.SVG
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/** โหลดตราจาก URL ที่ API ส่งมาเท่านั้น: แคช RAM 2 MB + ดิสก์ (ย่อเหลือ 96 px) */
object CrestLoader {
    private const val SIDE = 96
    private val memory = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun cached(url: String): Bitmap? = memory.get(url)

    fun onTrim(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) memory.evictAll()
    }

    suspend fun load(ctx: Context, url: String): Bitmap? = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://")) return@withContext null
        val dir = File(ctx.cacheDir, "crests").apply { mkdirs() }
        val name = MessageDigest.getInstance("MD5").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = File(dir, name)
        val bmp = (if (file.exists()) BitmapFactory.decodeFile(file.path) else null) ?: try {
            val bytes = dashboardHttp.newCall(Request.Builder().url(url).build()).awaitBytes(1_000_000)
            (if (url.endsWith(".svg", true)) renderSvg(bytes) else decode(bytes))?.also { b ->
                if ((dir.list()?.size ?: 0) > 200) dir.listFiles()?.forEach { it.delete() }
                file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        bmp?.also { memory.put(url, it) }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= SIDE) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun renderSvg(bytes: ByteArray): Bitmap {
        val svg = SVG.getFromInputStream(bytes.inputStream())
        if (svg.documentViewBox == null && svg.documentWidth > 0 && svg.documentHeight > 0)
            svg.setDocumentViewBox(0f, 0f, svg.documentWidth, svg.documentHeight)
        svg.setDocumentWidth("100%")
        svg.setDocumentHeight("100%")
        val b = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        svg.renderToCanvas(Canvas(b))
        return b
    }
}

@Composable
fun Crest(team: Team) {
    val ctx = LocalContext.current.applicationContext
    var bmp by remember(team.crest) { mutableStateOf(CrestLoader.cached(team.crest)) }
    LaunchedEffect(team.crest) { if (bmp == null) bmp = CrestLoader.load(ctx, team.crest) }
    val b = bmp
    if (b != null) Image(b.asImageBitmap(), "ตรา ${team.name}", Modifier.size(28.dp))
    else Box(Modifier.size(28.dp).clip(CircleShape).background(SurfaceHi), contentAlignment = Alignment.Center) {
        Text(team.tla.take(3), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Muted)
    }
}
