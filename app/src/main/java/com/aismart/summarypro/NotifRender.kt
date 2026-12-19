package com.aismart.summarypro

import android.content.Context
import android.graphics.Bitmap
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.WorkerThread
import com.aismart.summarypro.data.SummaryEntity
import com.aismart.summarypro.theme.ImageSlot
import com.aismart.summarypro.theme.ImageStore
import com.aismart.summarypro.theme.ThemeConfig

/**
 * V2.7 หัวข้อ 6: สร้างหน้าตาการแจ้งเตือนสรุปของระบบ Android จากธีมที่ผู้ใช้ตั้ง
 * ใช้ RemoteViews (Compose วาดในการแจ้งเตือนไม่ได้) → รูปพื้นหลัง/ไอคอนถูกเรนเดอร์เป็น Bitmap ด้วยค่าปรับเดียวกับในแอป
 *
 * ข้อจำกัดของระบบ (ไม่ใช่ข้อจำกัดของแอป):
 *  - Android 12+ ครอบ layout ที่เราทำไว้ด้วยหัวการแจ้งเตือนมาตรฐาน และจำกัดความสูงแบบย่อ/ขยาย
 *  - ผู้ผลิตบางรายอาจปรับ/ไม่แสดง custom layout; ผู้ใช้ปิดหรือลดความสำคัญของช่องแจ้งเตือนในตั้งค่าระบบได้เสมอ
 *  - เมื่อปรับไม่ได้ จะตกกลับเป็นการแจ้งเตือนแบบข้อความมาตรฐานโดยอัตโนมัติ
 */
object NotifRender {

    fun accentInt(cfg: ThemeConfig): Int = cfg.notif.accent(cfg) or (0xFF shl 24)

    /** คืน (แบบย่อ, แบบขยาย) หรือ null ถ้าผู้ใช้ปิด/สร้างไม่ได้ → ให้ใช้แบบมาตรฐาน */
    @WorkerThread
    fun build(app: Context, list: List<SummaryEntity>, cfg: ThemeConfig): Pair<RemoteViews, RemoteViews>? {
        val s = cfg.notif
        if (!s.systemCustom || list.isEmpty()) return null
        return try {
            val bgColor = s.bg(cfg) or (0xFF shl 24)
            val text = s.text(cfg) or (0xFF shl 24)
            val muted = (text and 0x00FFFFFF) or (0xB8 shl 24)
            val accent = accentInt(cfg)
            val scale = s.textScale.coerceIn(0.85f, 1.3f)

            val count = list.sumOf { it.messageCount }
            val title = "สรุป $count ข้อความ"
            val first = list.first().text
            val body = list.take(6).joinToString("\n") { "• ${it.appLabel}: ${it.text}" }

            val bgSpec = cfg.images[ImageSlot.POPUP_BG.key]
            val bgSmall = bgSpec?.let { ImageStore.renderAdjusted(it.path, it.adjust, 640, 128) }
            val bgBig = bgSpec?.let { ImageStore.renderAdjusted(it.path, it.adjust, 640, 320) }

            val iconSlot = when (s.iconStyle) { 1 -> ImageSlot.PROFILE; 2 -> ImageSlot.ICON_DECOR; else -> null }
            val iconSpec = iconSlot?.let { cfg.images[it.key] }
            val icon = iconSpec?.let { ImageStore.renderAdjusted(it.path, it.adjust, 96, 96, round = true) }

            fun fill(rv: RemoteViews, bg: Bitmap?, titleSp: Float, textSp: Float, content: String) {
                rv.setInt(R.id.n_root, "setBackgroundColor", bgColor)
                if (bg != null) {
                    rv.setImageViewBitmap(R.id.n_bg, bg)
                    rv.setViewVisibility(R.id.n_bg, View.VISIBLE)
                } else rv.setViewVisibility(R.id.n_bg, View.GONE)
                if (icon != null) rv.setImageViewBitmap(R.id.n_icon, icon)
                else {
                    rv.setImageViewResource(R.id.n_icon, R.drawable.ic_stat)
                    rv.setInt(R.id.n_icon, "setColorFilter", accent)
                }
                rv.setTextViewText(R.id.n_title, title)
                rv.setTextColor(R.id.n_title, text)
                rv.setTextViewTextSize(R.id.n_title, TypedValue.COMPLEX_UNIT_SP, titleSp * scale)
                rv.setTextViewText(R.id.n_text, content)
                rv.setTextColor(R.id.n_text, muted)
                rv.setTextViewTextSize(R.id.n_text, TypedValue.COMPLEX_UNIT_SP, textSp * scale)
            }

            val small = RemoteViews(app.packageName, R.layout.notif_collapsed)
            val big = RemoteViews(app.packageName, R.layout.notif_expanded)
            fill(small, bgSmall, 14f, 12f, first)
            fill(big, bgBig, 15f, 13f, body)
            small to big
        } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
    }
}
