package com.aismart.summarypro.theme

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.unit.IntSize
import org.json.JSONObject

/** ตำแหน่งที่ใส่รูปภาพได้ (V2.7 หัวข้อ 1) */
enum class ImageSlot(val key: String, val label: String, val hint: String, val aspect: Float, val round: Boolean = false) {
    MAIN_BG("main_bg", "พื้นหลังหลักของแอป", "ใช้กับทุกหน้าที่ไม่ได้ตั้งพื้นหลังแยก", 0f),
    SETTINGS_BG("settings_bg", "พื้นหลังหน้า Settings", "เพิ่มเติม / ตั้งค่า / Popup / AI / ความเป็นส่วนตัว / Studio", 0f),
    DASHBOARD_BG("dashboard_bg", "พื้นหลังหน้า Dashboard", "หน้าแรก / สถิติ / Briefing", 0f),
    CARD_BG("card_bg", "พื้นหลังการ์ด", "ทุกการ์ดในแอป", 2f),
    BUTTON_DECOR("button_decor", "ภาพตกแต่งปุ่ม", "ปุ่มหลัก (แบบเติมสี)", 3.5f),
    PROFILE("profile", "รูปโปรไฟล์", "แสดงที่มุมหน้าแรก แตะเพื่อเปิด Studio", 1f, true),
    ICON_DECOR("icon_decor", "ไอคอน/องค์ประกอบ UI", "วงกลมไอคอนในเมนูเพิ่มเติม", 1f, true),
    POPUP_BG("popup_bg", "พื้นหลัง Notification Popup", "หน้าต่าง Popup และการแจ้งเตือนสรุปของระบบ", 0.9f);

    /** ขนาดด้านยาวสุดที่ถอดรหัสรูปของ slot นี้ — ใช้ร่วมกันทั้งตอนวาดและตอน preload เพื่อให้ตรงกับ key ในแคช */
    val decodeSide: Int
        get() = when (this) {
            MAIN_BG, SETTINGS_BG, DASHBOARD_BG -> 1080
            BUTTON_DECOR -> 480
            PROFILE -> 256
            ICON_DECOR -> 160
            else -> 640
        }
}

val FILTER_NAMES = listOf("ไม่มี", "ขาวดำ", "ซีเปีย", "อบอุ่น", "เย็น", "สดใส", "ซีด")
val FONT_NAMES = listOf("ค่าเริ่มต้น", "Sans-serif", "Serif", "Monospace", "ลายมือ")
val STYLE_NAMES = listOf("Fade + Slide", "Fade", "Scale", "Spring Slide")
val SPRING_NAMES = listOf("นุ่ม", "สมดุล", "เด้ง")

data class ImageAdjust(
    val zoom: Float = 1f,            // 1..6
    val rotation: Float = 0f,        // -180..180 องศา
    val offX: Float = 0f,            // สัดส่วนของความกว้างกรอบ -1..1
    val offY: Float = 0f,
    val brightness: Float = 0f,      // -1..1
    val contrast: Float = 1f,        // 0.5..1.6
    val saturation: Float = 1f,      // 0..2
    val sharpen: Float = 0f,         // 0..1  (ความคมชัด)
    val blur: Int = 0,               // 0..25
    val opacity: Float = 1f,         // 0..1
    val filter: Int = 0,
    val overlayColor: Int = 0xFF000000.toInt(),
    val overlayAlpha: Float = 0f
) {
    fun toJson() = JSONObject().put("zoom", zoom.toDouble()).put("rot", rotation.toDouble())
        .put("ox", offX.toDouble()).put("oy", offY.toDouble()).put("br", brightness.toDouble())
        .put("ct", contrast.toDouble()).put("sa", saturation.toDouble()).put("sh", sharpen.toDouble())
        .put("bl", blur).put("op", opacity.toDouble()).put("fl", filter)
        .put("oc", overlayColor).put("oa", overlayAlpha.toDouble())

    companion object {
        fun from(j: JSONObject?): ImageAdjust {
            if (j == null) return ImageAdjust()
            val d = ImageAdjust()
            return ImageAdjust(
                zoom = j.optDouble("zoom", d.zoom.toDouble()).toFloat().coerceIn(0.5f, 8f),
                rotation = j.optDouble("rot", 0.0).toFloat(),
                offX = j.optDouble("ox", 0.0).toFloat().coerceIn(-2f, 2f),
                offY = j.optDouble("oy", 0.0).toFloat().coerceIn(-2f, 2f),
                brightness = j.optDouble("br", 0.0).toFloat().coerceIn(-1f, 1f),
                contrast = j.optDouble("ct", 1.0).toFloat().coerceIn(0.3f, 2f),
                saturation = j.optDouble("sa", 1.0).toFloat().coerceIn(0f, 3f),
                sharpen = j.optDouble("sh", 0.0).toFloat().coerceIn(0f, 1f),
                blur = j.optInt("bl", 0).coerceIn(0, 25),
                opacity = j.optDouble("op", 1.0).toFloat().coerceIn(0f, 1f),
                filter = j.optInt("fl", 0).coerceIn(0, FILTER_NAMES.lastIndex),
                overlayColor = j.optInt("oc", d.overlayColor),
                overlayAlpha = j.optDouble("oa", 0.0).toFloat().coerceIn(0f, 1f)
            )
        }
    }
}

/** path = ชื่อไฟล์ใน filesDir/theme_images (ไม่ใช้ URI ภายนอก จึงไม่หมดสิทธิ์หลังปิดแอป) */
data class ImageSpec(val path: String, val adjust: ImageAdjust = ImageAdjust())

data class AnimConfig(
    val enabled: Boolean = true,
    val speed: Float = 1f,           // 0.5..2
    val delayMs: Int = 0,            // 0..300
    val style: Int = 0,
    val spring: Int = 1,
    val pressEffect: Boolean = true,
    val blurTransition: Boolean = false,   // ใช้ได้ Android 12+ (ปิดไว้เป็นค่าเริ่มต้นเพื่อประหยัดแบตเตอรี่)
    val parallax: Boolean = true,
    val autoReduce: Boolean = true   // ลดอัตโนมัติเมื่อเปิดโหมดประหยัดแบตเตอรี่ / ปิด Animation ที่ระบบ
) {
    fun toJson() = JSONObject().put("en", enabled).put("sp", speed.toDouble()).put("dl", delayMs)
        .put("st", style).put("spr", spring).put("pr", pressEffect).put("bt", blurTransition)
        .put("px", parallax).put("ar", autoReduce)

    companion object {
        fun from(j: JSONObject?): AnimConfig {
            if (j == null) return AnimConfig()
            val d = AnimConfig()
            return AnimConfig(
                enabled = j.optBoolean("en", d.enabled),
                speed = j.optDouble("sp", 1.0).toFloat().coerceIn(0.5f, 2f),
                delayMs = j.optInt("dl", 0).coerceIn(0, 300),
                style = j.optInt("st", 0).coerceIn(0, STYLE_NAMES.lastIndex),
                spring = j.optInt("spr", 1).coerceIn(0, SPRING_NAMES.lastIndex),
                pressEffect = j.optBoolean("pr", d.pressEffect),
                blurTransition = j.optBoolean("bt", d.blurTransition),
                parallax = j.optBoolean("px", d.parallax),
                autoReduce = j.optBoolean("ar", d.autoReduce)
            )
        }
    }
}

enum class ColorKey(val label: String, val def: Int) {
    BG("พื้นหลังแอป", 0xFF0E1320.toInt()),
    SURFACE("การ์ด / พื้นผิว", 0xFF151B2B.toInt()),
    SURFACE_HI("พื้นผิวเด่น / กล่องข้อความ", 0xFF1E2740.toInt()),
    PRIMARY("สีหลัก (ปุ่ม ไฮไลต์)", 0xFF8B5CF6.toInt()),
    SECONDARY("สีรอง", 0xFF3D8BFF.toInt()),
    TEXT("ตัวอักษรหลัก", 0xFFEDEAF7.toInt()),
    MUTED("ตัวอักษรรอง", 0xFF9A93B5.toInt()),
    OUTLINE("เส้นขอบ", 0x335A7BFF),
    DANGER("สีเตือน/ด่วน", 0xFFE5646E.toInt()),
    OK("สีสำเร็จ", 0xFF4FC59A.toInt()),
    WARN("สีสำคัญ", 0xFFE0B04F.toInt())
}

val NOTIF_ANIM_NAMES = listOf("ตามธีม", "Fade", "Slide ลง", "Slide ขึ้น", "Scale + Spring", "Slide ข้าง")
val NOTIF_ICON_NAMES = listOf("ไอคอน AI", "รูปโปรไฟล์", "ภาพไอคอน UI")

/**
 * V2.7 หัวข้อ 6: การปรับแต่ง Notification (Popup แบบ overlay + การแจ้งเตือนสรุปของระบบ)
 * เก็บอยู่ในธีมแต่ละชุด → สลับ/คัดลอก/Export/Import พร้อมธีมได้ รวมอยู่ใน Undo/Redo ของ Studio
 * รูปพื้นหลัง/โปรไฟล์/ไอคอนใช้ slot รูปของธีม (POPUP_BG / PROFILE / ICON_DECOR) ตัวเดียวกับที่ปรับในแท็บ "รูปภาพ"
 */
data class NotifStyle(
    val ownColors: Boolean = false,          // false = ใช้สีของธีมแอป
    val bgColor: Int = 0xFF151B2B.toInt(),
    val textColor: Int = 0xFFEDEAF7.toInt(),
    val accentColor: Int = 0xFF8B5CF6.toInt(),
    val bgAlpha: Float = 0.92f,              // ความโปร่งใสพื้นหลัง Popup
    val radius: Int = 22,                    // dp
    val borderWidth: Float = 1f,             // dp
    val textScale: Float = 1f,               // 0.8..1.4
    val iconStyle: Int = 0,                  // 0 ไอคอน AI, 1 รูปโปรไฟล์, 2 ภาพไอคอน UI
    val anim: Int = 0,                       // รูปแบบ Animation ตอนแสดง Popup
    val systemCustom: Boolean = true         // ใช้หน้าตาที่ปรับเองกับการแจ้งเตือนของระบบด้วย
) {
    fun bg(c: ThemeConfig): Int = if (ownColors) bgColor else c.col(ColorKey.SURFACE)
    fun text(c: ThemeConfig): Int = if (ownColors) textColor else c.col(ColorKey.TEXT)
    fun accent(c: ThemeConfig): Int = if (ownColors) accentColor else c.col(ColorKey.PRIMARY)

    fun toJson() = JSONObject().put("oc", ownColors).put("bg", bgColor).put("tx", textColor).put("ac", accentColor)
        .put("ba", bgAlpha.toDouble()).put("r", radius).put("bw", borderWidth.toDouble())
        .put("ts", textScale.toDouble()).put("ic", iconStyle).put("an", anim).put("sc", systemCustom)

    companion object {
        fun from(j: JSONObject?): NotifStyle {
            if (j == null) return NotifStyle()
            val d = NotifStyle()
            return NotifStyle(
                ownColors = j.optBoolean("oc", d.ownColors),
                bgColor = j.optInt("bg", d.bgColor), textColor = j.optInt("tx", d.textColor),
                accentColor = j.optInt("ac", d.accentColor),
                bgAlpha = j.optDouble("ba", d.bgAlpha.toDouble()).toFloat().coerceIn(0.3f, 1f),
                radius = j.optInt("r", d.radius).coerceIn(0, 40),
                borderWidth = j.optDouble("bw", d.borderWidth.toDouble()).toFloat().coerceIn(0f, 4f),
                textScale = j.optDouble("ts", 1.0).toFloat().coerceIn(0.8f, 1.4f),
                iconStyle = j.optInt("ic", 0).coerceIn(0, NOTIF_ICON_NAMES.lastIndex),
                anim = j.optInt("an", 0).coerceIn(0, NOTIF_ANIM_NAMES.lastIndex),
                systemCustom = j.optBoolean("sc", d.systemCustom)
            )
        }
    }
}

data class ThemeConfig(
    val name: String = "ค่าเริ่มต้น",
    val colors: Map<ColorKey, Int> = ColorKey.values().associateWith { it.def },
    val bgGradient: Boolean = false,
    val gradA: Int = 0xFF1B1038.toInt(),
    val gradB: Int = 0xFF0B2447.toInt(),
    val gradDir: Int = 1,            // 0 แนวตั้ง 1 เฉียง 2 แนวนอน
    val fontFamily: Int = 0,
    val fontScale: Float = 1f,       // 0.8..1.4
    val bold: Boolean = false,
    val cardRadius: Int = 20,        // dp
    val buttonRadius: Int = 14,
    val borderWidth: Float = 1f,     // dp
    val shadow: Int = 0,             // dp
    val cardAlpha: Float = 1f,       // ความโปร่งใสการ์ด
    val glass: Boolean = false,      // Glassmorphism
    val uiScale: Float = 1f,         // 0.85..1.2 ขนาด/ระยะห่างโดยรวม
    val images: Map<String, ImageSpec> = emptyMap(),
    val anim: AnimConfig = AnimConfig(),
    val notif: NotifStyle = NotifStyle()
) {
    fun col(k: ColorKey): Int = colors[k] ?: k.def
    fun withColor(k: ColorKey, v: Int) = copy(colors = colors + (k to v))
    fun withImage(slot: ImageSlot, s: ImageSpec?) =
        copy(images = if (s == null) images - slot.key else images + (slot.key to s))
    fun withAdjust(slot: ImageSlot, f: (ImageAdjust) -> ImageAdjust): ThemeConfig {
        val s = images[slot.key] ?: return this
        return withImage(slot, s.copy(adjust = f(s.adjust)))
    }

    fun toJson(): JSONObject {
        val c = JSONObject(); colors.forEach { (k, v) -> c.put(k.name, v) }
        val im = JSONObject(); images.forEach { (k, v) -> im.put(k, JSONObject().put("p", v.path).put("a", v.adjust.toJson())) }
        return JSONObject().put("v", 1).put("name", name).put("colors", c).put("grad", bgGradient)
            .put("gA", gradA).put("gB", gradB).put("gD", gradDir).put("font", fontFamily)
            .put("fs", fontScale.toDouble()).put("bold", bold).put("cr", cardRadius).put("br", buttonRadius)
            .put("bw", borderWidth.toDouble()).put("sh", shadow).put("ca", cardAlpha.toDouble())
            .put("glass", glass).put("us", uiScale.toDouble()).put("images", im).put("anim", anim.toJson())
            .put("notif", notif.toJson())
    }

    companion object {
        fun from(j: JSONObject): ThemeConfig {
            val d = ThemeConfig()
            val cj = j.optJSONObject("colors")
            val colors = ColorKey.values().associateWith { k -> if (cj != null && cj.has(k.name)) cj.optInt(k.name, k.def) else k.def }
            val ij = j.optJSONObject("images")
            val images = HashMap<String, ImageSpec>()
            if (ij != null) for (key in ij.keys()) {
                val o = ij.optJSONObject(key) ?: continue
                val p = o.optString("p", "")
                // กัน path traversal: รับเฉพาะชื่อไฟล์เปล่า
                if (p.isNotEmpty() && !p.contains('/') && !p.contains('\\') && !p.contains("..")) {
                    images[key] = ImageSpec(p, ImageAdjust.from(o.optJSONObject("a")))
                }
            }
            return ThemeConfig(
                name = cleanName(j.optString("name", d.name), d.name),
                colors = colors,
                bgGradient = j.optBoolean("grad", false),
                gradA = j.optInt("gA", d.gradA), gradB = j.optInt("gB", d.gradB),
                gradDir = j.optInt("gD", 1).coerceIn(0, 2),
                fontFamily = j.optInt("font", 0).coerceIn(0, FONT_NAMES.lastIndex),
                fontScale = j.optDouble("fs", 1.0).toFloat().coerceIn(0.8f, 1.4f),
                bold = j.optBoolean("bold", false),
                cardRadius = j.optInt("cr", d.cardRadius).coerceIn(0, 40),
                buttonRadius = j.optInt("br", d.buttonRadius).coerceIn(0, 40),
                borderWidth = j.optDouble("bw", 1.0).toFloat().coerceIn(0f, 4f),
                shadow = j.optInt("sh", 0).coerceIn(0, 24),
                cardAlpha = j.optDouble("ca", 1.0).toFloat().coerceIn(0.1f, 1f),
                glass = j.optBoolean("glass", false),
                uiScale = j.optDouble("us", 1.0).toFloat().coerceIn(0.85f, 1.2f),
                images = images,
                anim = AnimConfig.from(j.optJSONObject("anim")),
                notif = NotifStyle.from(j.optJSONObject("notif"))
            )
        }
    }
}

/** ชื่อธีม: ตัดอักขระควบคุม/ช่องว่างหัวท้าย ความยาวไม่เกิน 40 */
fun cleanName(raw: String, fallback: String = "ธีมของฉัน"): String {
    val t = raw.filter { !it.isISOControl() }.trim().take(40)
    return t.ifEmpty { fallback }
}

private fun pal(bg: Long, s: Long, sh: Long, p: Long, sec: Long, t: Long, m: Long, o: Long) = mapOf(
    ColorKey.BG to bg.toInt(), ColorKey.SURFACE to s.toInt(), ColorKey.SURFACE_HI to sh.toInt(),
    ColorKey.PRIMARY to p.toInt(), ColorKey.SECONDARY to sec.toInt(), ColorKey.TEXT to t.toInt(),
    ColorKey.MUTED to m.toInt(), ColorKey.OUTLINE to o.toInt(),
    ColorKey.DANGER to ColorKey.DANGER.def, ColorKey.OK to ColorKey.OK.def, ColorKey.WARN to ColorKey.WARN.def
)

/** ชุดสีสำเร็จรูป (ชื่อ -> สี) */
val COLOR_PRESETS: List<Pair<String, Map<ColorKey, Int>>> = listOf(
    "Violet Night" to ColorKey.values().associateWith { it.def },
    "Ocean" to pal(0xFF08141F, 0xFF0E2233, 0xFF16344D, 0xFF2BB5E8, 0xFF5EE6C0, 0xFFE6F4FA, 0xFF8FB0C2, 0x333DB5E8),
    "Sunset" to pal(0xFF1A0E14, 0xFF28141C, 0xFF3A1D28, 0xFFFF6B4A, 0xFFFFB347, 0xFFFBEDE8, 0xFFC49A92, 0x33FF8A65),
    "Forest" to pal(0xFF0C1610, 0xFF132319, 0xFF1C3526, 0xFF4CC38A, 0xFFB7E34F, 0xFFE8F5EC, 0xFF93B5A0, 0x334CC38A),
    "Light" to pal(0xFFF4F5FA, 0xFFFFFFFF, 0xFFE9EBF5, 0xFF6D4AE0, 0xFF2F6FE4, 0xFF1B1E2B, 0xFF646A80, 0x335A7BFF)
)

/** สถานะธีมของทั้งแอป — อ่านใน Composable แล้วจะ recompose อัตโนมัติเมื่อเปลี่ยน */
object ThemeRuntime {
    var cfg: ThemeConfig by mutableStateOf(ThemeConfig())
        private set
    var saved: ThemeConfig = ThemeConfig()
        private set
    var powerSave by mutableStateOf(false)
        private set
    var systemAnimOff by mutableStateOf(false)
        private set
    var bgSize by mutableStateOf(IntSize.Zero)
    var parallaxY by mutableFloatStateOf(0f)
    var studio: StudioState? = null

    /** เพิ่มทุกครั้งที่สลับธีม — ใช้เล่น Animation ตอนเปลี่ยนธีม */
    var switchTick by mutableIntStateOf(0)
        private set

    /** เพิ่มทุกครั้งที่กลับเข้าแอป — ให้หน้าที่แสดงสถานะสิทธิ์/ระบบอ่านค่าใหม่ */
    var resumeTick by mutableIntStateOf(0)
        private set

    /** แท็บที่ให้ Studio เปิดครั้งถัดไป (null = ค่าเดิม) */
    var pendingStudioTab: Int? = null

    private var inited = false
    private var offCache: Pair<AnimConfig, AnimConfig>? = null

    /** Animation ที่ใช้จริง (หลังคำนึงถึงโหมดประหยัดพลังงาน/การตั้งค่าระบบ) — ไม่สร้างอ็อบเจกต์ใหม่ทุกครั้งที่อ่าน */
    val motion: AnimConfig
        get() {
            val a = cfg.anim
            val off = !a.enabled || (a.autoReduce && (powerSave || systemAnimOff))
            if (!off) return a
            if (!a.enabled) return a
            val c = offCache
            if (c != null && c.first === a) return c.second
            val n = a.copy(enabled = false)
            offCache = a to n
            return n
        }

    fun init(ctx: Context) {
        if (inited) return
        inited = true
        ImageStore.init(ctx)
        val c = ThemeLibrary.init(ctx)
        cfg = c; saved = c
        refreshSystem(ctx)
        ImageStore.gcAsync(ThemeLibrary.referencedImages())   // เก็บกวาดไฟล์รูปตกค้าง (เช่นแอปปิดตัวระหว่างแก้)
        ImageStore.preload(c)
    }

    fun refreshSystem(ctx: Context) {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        powerSave = pm?.isPowerSaveMode == true
        systemAnimOff = try {
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (e: Exception) { false }
    }

    fun markResumed() { resumeTick++ }

    fun preview(c: ThemeConfig) { cfg = c }
    fun revert() { cfg = saved }

    /** บันทึกลงธีมที่ใช้งานอยู่ */
    fun commit(c: ThemeConfig) {
        cfg = c; saved = c
        ThemeLibrary.save(ThemeLibrary.activeId, c)
    }

    /** สลับไปใช้ธีมอื่นทันที (การแก้ไขที่ยังไม่บันทึกของธีมเดิมถูกทิ้ง — ผู้เรียกต้องถามผู้ใช้ก่อน) */
    fun activate(id: String) {
        val c = ThemeLibrary.get(id) ?: return
        ThemeLibrary.setActive(id)
        cfg = c; saved = c
        studio?.resetTo(c)
        switchTick++
        ImageStore.preload(c)
    }

    /** เปลี่ยนชื่อธีมที่ใช้งานอยู่ (มีผลทันที ไม่นับเป็นการแก้ไขที่ยังไม่บันทึก) */
    fun renameActive(name: String) {
        val n = cleanName(name, saved.name)
        saved = saved.copy(name = n)
        cfg = cfg.copy(name = n)
        studio?.rename(n)
        ThemeLibrary.save(ThemeLibrary.activeId, saved)
    }
}

/** ตัวช่วย Undo/Redo ของ Customization Studio — คงอยู่ข้ามการหมุนจอจนกว่าจะบันทึก/ทิ้ง */
class StudioState(initial: ThemeConfig) {
    var draft by mutableStateOf(initial)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    private val undoS = ArrayDeque<ThemeConfig>()
    private val redoS = ArrayDeque<ThemeConfig>()
    private var lastKey: String? = null
    private var lastAt = 0L

    /** key เดียวกันที่แก้ต่อเนื่อง (เช่นลากสไลเดอร์) จะรวมเป็น 1 ขั้นของ Undo */
    fun edit(key: String? = null, f: (ThemeConfig) -> ThemeConfig) {
        val n = f(draft)
        if (n == draft) return
        val now = SystemClock.uptimeMillis()
        if (!(key != null && key == lastKey && now - lastAt < 800)) {
            undoS.addLast(draft)
            if (undoS.size > 60) undoS.removeFirst()
            redoS.clear()
        }
        lastKey = key; lastAt = now
        draft = n
        ThemeRuntime.preview(n)
        sync()
    }

    fun endGesture() { lastKey = null }

    fun undo() {
        if (undoS.isEmpty()) return
        redoS.addLast(draft); draft = undoS.removeLast(); lastKey = null
        ThemeRuntime.preview(draft); sync()
    }

    fun redo() {
        if (redoS.isEmpty()) return
        undoS.addLast(draft); draft = redoS.removeLast(); lastKey = null
        ThemeRuntime.preview(draft); sync()
    }

    /** เริ่มใหม่กับธีมอื่น (ล้างประวัติ Undo/Redo) — ไม่เรียก preview เอง ผู้เรียก (ThemeRuntime.activate) ตั้งค่าให้แล้ว */
    fun resetTo(c: ThemeConfig) {
        undoS.clear(); redoS.clear(); lastKey = null
        draft = c
        sync()
    }

    /** เปลี่ยนชื่อโดยไม่ลง Undo */
    fun rename(name: String) { draft = draft.copy(name = name) }

    /** ไฟล์รูปที่ draft และประวัติ Undo/Redo ยังอ้างถึง (กันไม่ให้ลบไฟล์ที่ย้อนกลับแล้วต้องใช้) */
    fun referencedImages(): Set<String> {
        val out = HashSet<String>()
        fun add(c: ThemeConfig) { c.images.values.forEach { out.add(it.path) } }
        add(draft); undoS.forEach { add(it) }; redoS.forEach { add(it) }
        return out
    }

    private fun sync() { canUndo = undoS.isNotEmpty(); canRedo = redoS.isNotEmpty() }
}
