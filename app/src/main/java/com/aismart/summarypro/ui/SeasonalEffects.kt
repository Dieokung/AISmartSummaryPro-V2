package com.aismart.summarypro.ui

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.aismart.summarypro.theme.Motion
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.random.Random

enum class Season(val label: String, val color: Long) {
    CHRISTMAS("คริสต์มาส (หิมะ)", 0xFFE8F4FF), HALLOWEEN("ฮาโลวีน (ค้างคาว)", 0xFFFF8A00),
    SUMMER("ฤดูร้อน (ฟองอากาศ)", 0xFF6FD6FF), SPRING("ฤดูใบไม้ผลิ (กลีบดอก)", 0xFFFF9EC4),
    AUTUMN("ฤดูใบไม้ร่วง (ใบไม้)", 0xFFD9772B), RAINY("ฤดูฝน", 0xFF7FA8D9)
}

/** from/to เป็นเลข เดือน*100+วัน เช่น 1225; 0 = ไม่ตั้งช่วง */
data class Preset(val name: String, val season: Season, val count: Float, val speed: Float, val alpha: Float, val from: Int = 0, val to: Int = 0) {
    fun covers(day: Int) = from > 0 && to > 0 && if (from <= to) day in from..to else day >= from || day <= to
    fun encode() = listOf(name.replace("|", " ").replace("\n", " "), season.name, count, speed, alpha, from, to).joinToString("|")
    companion object {
        fun decode(line: String): Preset? = runCatching {
            val p = line.split("|")
            Preset(p[0], Season.valueOf(p[1]), p[2].toFloat(), p[3].toFloat(), p[4].toFloat(), p[5].toInt(), p[6].toInt())
        }.getOrNull()
    }
}

/** ค่าเอฟเฟกต์ เก็บใน SharedPreferences ค่าเริ่มต้น: ปิด */
object Effects {
    var mode by mutableStateOf(1); var on by mutableStateOf(false); var auto by mutableStateOf(false)
    var season by mutableStateOf(Season.CHRISTMAS); var homeOnly by mutableStateOf(false)
    var count by mutableStateOf(30f); var speed by mutableStateOf(1f); var alpha by mutableStateOf(0.6f)
    private var loaded = false
    var presets by mutableStateOf(listOf<Preset>())
    fun putPresets(c: Context, list: List<Preset>) {
        presets = list
        sp(c).edit().putString("presets", list.joinToString("\n") { it.encode() }).apply()
    }
    fun apply(c: Context, p: Preset) { season = p.season; count = p.count; speed = p.speed; alpha = p.alpha; auto = false; save(c) }
    /** ค่าที่ใช้จริง: โหมดอัตโนมัติให้ Preset ที่ตรงช่วงวันมาก่อน */
    fun current(): Preset {
        val now = Calendar.getInstance()
        val day = (now.get(Calendar.MONTH) + 1) * 100 + now.get(Calendar.DAY_OF_MONTH)
        return (if (auto) presets.firstOrNull { it.covers(day) } else null) ?: Preset("", active(), count, speed, alpha)
    }
    private fun sp(c: Context) = c.getSharedPreferences("seasonal", Context.MODE_PRIVATE)
    fun load(c: Context) {
        if (loaded) return
        val p = sp(c)
        mode = p.getInt("mode", 1)
        on = p.getBoolean("on", false); auto = p.getBoolean("auto", false); homeOnly = p.getBoolean("home", false)
        season = Season.values().getOrElse(p.getInt("season", 0)) { Season.CHRISTMAS }
        count = p.getFloat("count", 30f); speed = p.getFloat("speed", 1f); alpha = p.getFloat("alpha", 0.6f)
        presets = p.getString("presets", "")!!.split("\n").mapNotNull { Preset.decode(it) }
        loaded = true
    }
    fun save(c: Context) = sp(c).edit().putInt("mode", mode).putBoolean("on", on).putBoolean("auto", auto).putBoolean("home", homeOnly)
        .putInt("season", season.ordinal).putFloat("count", count).putFloat("speed", speed).putFloat("alpha", alpha).apply()
    /** โหมดอัตโนมัติ: เลือกตามเดือน */
    fun active(): Season = if (!auto) season else when (Calendar.getInstance().get(Calendar.MONTH) + 1) {
        12, 1 -> Season.CHRISTMAS; 10 -> Season.HALLOWEEN; 3, 4, 5 -> Season.SUMMER
        2 -> Season.SPRING; 11 -> Season.AUTUMN; else -> Season.RAINY
    }
}

@Composable
fun SeasonalOverlay(route: String?) {
    val c = LocalContext.current
    Effects.load(c)
    if (!Effects.on || Effects.mode == 0 || (Effects.homeOnly && route != "home")) return
    // เคารพ Reduce Motion และการปิด Animation ของแอป
    val reduced = Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    if (reduced || !Motion.enabled) return
    val seeds = remember { FloatArray(80 * 3) { Random.nextFloat() } }
    val bat = remember { Path() }
    var t by remember { mutableStateOf(0f) }
    var saver by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        // หยุดเองเมื่อแอปไม่อยู่หน้าจอ; ~30 FPS, ประหยัดแบต ~15 FPS
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
            while (true) {
                saver = pm.isPowerSaveMode
                val step = if (saver) 66L else 33L
                delay(step); t += step / 1000f * Effects.current().speed
            }
        }
    }
    val now = Effects.current()
    val season = now.season
    val color = Color(season.color)
    Canvas(Modifier.fillMaxSize()) {   // ไม่มี pointerInput จึงไม่บังการกด
        val n = (if (saver) now.count / 2 else now.count).toInt().coerceIn(0, if (Effects.mode == 1) 30 else 80)
        val a = now.alpha
        val d = density
        for (i in 0 until n) {
            val sx = seeds[i * 3]; val sy = seeds[i * 3 + 1]; val k = 0.5f + seeds[i * 3 + 2]
            val fall = when (season) { Season.RAINY -> 0.7f; Season.SUMMER -> -0.06f; Season.HALLOWEEN -> 0.02f; else -> 0.07f }
            val y = ((sy + t * fall * k) % 1f + 1f) % 1f * size.height
            val sway = if (season == Season.RAINY) 0f else kotlin.math.sin(t * k + sx * 6.28f) * 14f * d
            val drift = if (season == Season.HALLOWEEN) t * 0.05f * k else 0f
            val x = (sx + drift) % 1f * size.width + sway
            val r = (2f + 3f * k) * d
            val o = Offset(x, y)
            when (season) {
                Season.CHRISTMAS -> drawCircle(color, r * 0.7f, o, a)
                Season.RAINY -> drawLine(color, o, Offset(x, y + r * 4), d, alpha = a)
                Season.SUMMER -> drawCircle(color, r * 1.5f, o, a, style = Stroke(d))
                Season.SPRING -> drawOval(color, o, Size(r * 2f, r * 1.2f), a)
                Season.AUTUMN -> drawOval(if (i % 2 == 0) color else Color(0xFFC0392B), o, Size(r * 2.4f, r * 1.4f), a)
                Season.HALLOWEEN -> {
                    val flap = kotlin.math.sin(t * 8f * k) * r
                    bat.reset(); bat.moveTo(x, y); bat.lineTo(x - r * 2.5f, y - flap)
                    bat.lineTo(x - r, y + r); bat.lineTo(x + r, y + r); bat.lineTo(x + r * 2.5f, y - flap); bat.close()
                    drawPath(bat, color, a)
                }
            }
        }
    }
}

@Composable
fun SeasonalScreen(back: () -> Unit) {
    val c = LocalContext.current
    Effects.load(c)
    @Composable fun toggle(label: String, v: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f).padding(top = 12.dp)); Switch(v, { set(it); Effects.save(c) })
    }
    @Composable fun slider(label: String, v: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
        Text(label); Slider(v, set, valueRange = range, onValueChangeFinished = { Effects.save(c) })
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        TextButton(back) { Text("‹ กลับ") }
        Text("เอฟเฟกต์ตามฤดูกาล", style = MaterialTheme.typography.titleLarge)
        toggle("เปิดเอฟเฟกต์", Effects.on) { Effects.on = it }
        toggle("เลือกอัตโนมัติตามเดือน", Effects.auto) { Effects.auto = it }
        toggle("แสดงเฉพาะหน้าแรก", Effects.homeOnly) { Effects.homeOnly = it }
        Text("โหมดประสิทธิภาพของเอฟเฟกต์")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ประหยัดแบต", "สมดุล", "ลื่นไหล").forEachIndexed { i, label ->
                FilterChip(Effects.mode == i, { Effects.mode = i; Effects.save(c) }, { Text(label) })
            }
        }
        Season.values().forEach { s ->
            Row {
                RadioButton(Effects.active() == s, { Effects.season = s; Effects.auto = false; Effects.save(c) })
                Text(s.label, Modifier.padding(top = 12.dp))
            }
        }
        slider("จำนวนอนุภาค: ${Effects.count.toInt()}", Effects.count, 5f..80f) { Effects.count = it }
        slider("ความเร็ว", Effects.speed, 0.3f..2f) { Effects.speed = it }
        slider("ความเข้ม", Effects.alpha, 0.2f..1f) { Effects.alpha = it }
        PresetSection()
    }
}

@Composable
private fun PresetSection() {
    val c = LocalContext.current
    var name by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    // รับรูปแบบ วัน/เดือน เช่น 25/12
    fun day(t: String): Int {
        val p = t.trim().split("/").mapNotNull { it.toIntOrNull() }
        return if (p.size == 2 && p[0] in 1..31 && p[1] in 1..12) p[1] * 100 + p[0] else 0
    }
    Text("Preset ของฉัน", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("ชื่อ Preset") }, singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(from, { from = it }, Modifier.weight(1f), label = { Text("เริ่ม วัน/เดือน") }, singleLine = true)
        OutlinedTextField(to, { to = it }, Modifier.weight(1f), label = { Text("จบ วัน/เดือน") }, singleLine = true)
    }
    val exists = Effects.presets.any { it.name == name.trim() }
    Button({
        val p = Preset(name.trim(), Effects.season, Effects.count, Effects.speed, Effects.alpha, day(from), day(to))
        Effects.putPresets(c, Effects.presets.filter { it.name != p.name } + p)
    }, enabled = name.isNotBlank() && '|' !in name) { Text(if (exists) "บันทึกทับ" else "บันทึก Preset") }
    Effects.presets.forEach { p ->
        Text(p.name + if (p.from > 0 && p.to > 0) " (${p.from % 100}/${p.from / 100} - ${p.to % 100}/${p.to / 100})" else "")
        Row {
            TextButton({ Effects.apply(c, p) }) { Text("ใช้") }
            TextButton({ Effects.putPresets(c, Effects.presets + p.copy(name = p.name + " สำเนา")) },
                enabled = Effects.presets.none { it.name == p.name + " สำเนา" }) { Text("คัดลอก") }
            TextButton({ Effects.putPresets(c, Effects.presets.map { if (it.name == p.name) it.copy(name = name.trim()) else it }) },
                enabled = name.isNotBlank() && '|' !in name && !exists) { Text("เปลี่ยนชื่อ") }
            TextButton({ Effects.putPresets(c, Effects.presets - p) }) { Text("ลบ") }
        }
    }
    TextButton({
        Effects.season = Season.CHRISTMAS; Effects.count = 30f; Effects.speed = 1f; Effects.alpha = 0.6f
        Effects.auto = false; Effects.save(c)
    }) { Text("คืนค่าเริ่มต้น") }
}
