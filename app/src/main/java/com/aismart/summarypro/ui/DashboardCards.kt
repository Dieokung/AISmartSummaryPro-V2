package com.aismart.summarypro.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aismart.summarypro.MainViewModel
import com.aismart.summarypro.data.AppSettings
import com.aismart.summarypro.data.dashboard.*
import com.aismart.summarypro.theme.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** เล่นครั้งเดียว — เลื่อนกลับมาไม่เล่นซ้ำ */
@Composable
private fun Modifier.appearOnce(): Modifier {
    var shown by rememberSaveable { mutableStateOf(false) }
    val a = remember { Animatable(if (shown || !Motion.enabled) 1f else 0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, Motion.tween(350)); shown = true }
    return graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 24.dp.toPx() }
}

@Composable
private fun FeedStatus(updatedAt: Long, loading: Boolean, error: String?) {
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp).height(2.dp), color = Purple)
    val time = if (updatedAt > 0) "ข้อมูลล่าสุดเมื่อ ${thaiKickoff(updatedAt)} น." else ""
    if (error != null) Text(
        if (time.isEmpty()) error else "$error · แสดงข้อมูลเก่า", color = Warn, fontSize = 11.sp,
        modifier = Modifier.padding(top = 6.dp)
    )
    if (time.isNotEmpty()) Text(time, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun SourceLink(text: String, url: String) {
    val uri = LocalUriHandler.current
    Text(text, color = Muted, fontSize = 10.sp, modifier = Modifier.clickable { runCatching { uri.openUri(url) } }.padding(vertical = 4.dp))
}

// ------------------------------------------------------------------ Weather
@Composable
fun WeatherCard(vm: MainViewModel, s: AppSettings) {
    val feed by vm.weather.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    GlassCard(Modifier.fillMaxWidth().appearOnce()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.placeName, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { picking = true }) { Icon(Icons.Outlined.LocationOn, "เลือกพื้นที่", tint = Purple) }
        }
        val w = feed.data
        if (w == null) {
            if (feed.error == null) Skeleton(Modifier.fillMaxWidth().height(90.dp))
            else Text("ยังไม่มีข้อมูลอากาศ", color = Muted, fontSize = 13.sp)
        } else {
            val (icon, label) = weatherText(w.code, w.isDay)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("%.1f°".format(w.temp), fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color(tempColor(w.temp.toFloat())))
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(icon, fontSize = 28.sp)
                    Text(label, fontSize = 13.sp)
                }
            }
            TempBar(w.temp.toFloat())
            Spacer(Modifier.height(10.dp))
            Row {
                WStat("รู้สึกเหมือน", w.feels?.let { "%.0f°".format(it) }, Modifier.weight(1f))
                WStat("ความชื้น", w.humidity?.let { "$it%" }, Modifier.weight(1f))
                WStat("ลม กม./ชม.", w.wind?.let { "%.0f".format(it) }, Modifier.weight(1f))
                WStat("โอกาสฝน", w.rainChance?.let { "$it%" }, Modifier.weight(1f))
            }
        }
        FeedStatus(feed.updatedAt, feed.loading, feed.error)
        SourceLink("Weather data by Open-Meteo.com (CC BY 4.0)", "https://open-meteo.com/")
    }
    if (picking) PlaceDialog(vm) { picking = false }
}

@Composable
private fun WStat(label: String, value: String?, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value ?: "—", fontWeight = FontWeight.SemiBold)
        Text(label, color = Muted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun TempBar(temp: Float) {
    val pos = remember { Animatable(0f) }
    LaunchedEffect(temp) { pos.animateTo(tempFraction(temp), Motion.tween(800)) }
    val stops = remember { TEMP_STOPS.map { tempFraction(it.first) to Color(it.second) }.toTypedArray() }
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        val r = 5.dp.toPx()
        val top = size.height / 2 - r
        val radius = androidx.compose.ui.geometry.CornerRadius(r)
        val brush = Brush.horizontalGradient(*stops, startX = 0f, endX = size.width)
        val x = r + (size.width - 2 * r) * pos.value
        drawRoundRect(brush, androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, 2 * r), radius, alpha = 0.25f)
        drawRoundRect(brush, androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(x + r, 2 * r), radius)
        drawCircle(Color.White, size.height / 2, androidx.compose.ui.geometry.Offset(x.coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2))
        drawCircle(Color(tempColor(temp)), size.height / 2 - 3.dp.toPx(), androidx.compose.ui.geometry.Offset(x.coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2))
    }
}

@Composable
private fun PlaceDialog(vm: MainViewModel, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var online by remember { mutableStateOf<List<Place>>(emptyList()) }
    var note by remember { mutableStateOf<String?>(null) }
    fun choose(p: Place) { vm.setPlace(p); close() }
    fun locate() {
        note = "กำลังหาตำแหน่ง…"
        currentLocation(ctx) { loc ->
            if (loc == null) note = "หาตำแหน่งไม่ได้ — เปิด Location ของเครื่อง หรือเลือกจังหวัดแทน"
            else choose(Place("ตำแหน่งปัจจุบัน", loc.latitude, loc.longitude))
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) locate() else note = "ไม่ได้รับสิทธิ์ตำแหน่ง — เลือกจังหวัดแทนได้"
    }
    val list = PROVINCES.filter { it.name.contains(q.trim()) }
    AlertDialog(
        onDismissRequest = close,
        confirmButton = { TextButton(onClick = close) { Text("ปิด") } },
        title = { Text("เลือกพื้นที่") },
        text = {
            Column {
                TextButton(onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate()
                    else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }) { Text("📍 ใช้ตำแหน่งปัจจุบัน (ครั้งเดียว)") }
                OutlinedTextField(q, { q = it; online = emptyList() }, label = { Text("จังหวัดหรือเมือง") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (q.trim().length >= 2) TextButton(onClick = {
                    scope.launch {
                        note = "กำลังค้นหา…"
                        try {
                            online = vm.searchPlaces(q)
                            note = if (online.isEmpty()) "ไม่พบเมืองนี้" else null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            note = "ค้นหาออนไลน์ไม่ได้"
                        }
                    }
                }) { Text("ค้นหาเมืองออนไลน์") }
                note?.let { Text(it, color = Warn, fontSize = 12.sp) }
                LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(online + list) { p ->
                        Text(p.name, Modifier.fillMaxWidth().clickable { choose(p) }.padding(vertical = 12.dp))
                    }
                }
            }
        }
    )
}

/** อ่านตำแหน่งครั้งเดียวขณะอยู่หน้าจอ ไม่มีการติดตามเบื้องหลัง */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun currentLocation(ctx: Context, done: (Location?) -> Unit) {
    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
    if (provider == null) return done(null)
    try {
        if (Build.VERSION.SDK_INT >= 30) {
            lm.getCurrentLocation(provider, CancellationSignal(), ContextCompat.getMainExecutor(ctx)) { done(it) }
        } else {
            val last = lm.getLastKnownLocation(provider)
            if (last != null) done(last)
            else lm.requestSingleUpdate(provider, object : LocationListener {
                override fun onLocationChanged(l: Location) = done(l)
                override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
                override fun onProviderEnabled(p: String) {}
                override fun onProviderDisabled(p: String) = done(null)
            }, Looper.getMainLooper())
        }
    } catch (e: Exception) {
        // สิทธิ์ตำแหน่งแบบคร่าว ๆ ใช้ GPS ไม่ได้บน Android เก่า
        done(null)
    }
}

// ------------------------------------------------------------------ Football
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FootballCard(vm: MainViewModel, s: AppSettings) {
    val feed by vm.football.collectAsStateWithLifecycle()
    var tokenDialog by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf<Phase?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val hasToken = s.footballToken.isNotBlank()
    GlassCard(Modifier.fillMaxWidth().appearOnce()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("⚽ ผลบอล", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            IconButton(onClick = { tokenDialog = true }) { Icon(Icons.Outlined.Key, "ตั้งค่า Token ผลบอล", tint = Purple) }
        }
        val all = if (hasToken) feed.data else null
        if (!hasToken) {
            Text("ไม่มีข้อมูลการแข่งขัน — ใส่ Token ฟรีจาก football-data.org ก่อน", color = Muted, fontSize = 13.sp)
            TextButton(onClick = { tokenDialog = true }) { Text("ใส่ Token") }
        } else if (all == null) {
            if (feed.error == null) Skeleton(Modifier.fillMaxWidth().height(80.dp))
            else Text("ไม่มีข้อมูลการแข่งขัน", color = Muted, fontSize = 13.sp)
        } else {
            val tab = chosen ?: when {
                all.any { it.phase == Phase.LIVE } -> Phase.LIVE
                all.any { it.phase == Phase.UPCOMING } -> Phase.UPCOMING
                else -> Phase.FT
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Phase.LIVE to "LIVE", Phase.FT to "FT", Phase.UPCOMING to "UPCOMING").forEach { (p, label) ->
                    FilterChip(selected = tab == p, onClick = { chosen = p; expanded = false }, label = { Text(label, fontSize = 11.sp) })
                }
            }
            val list = remember(all, tab) {
                val l = all.filter { it.phase == tab || (tab == Phase.UPCOMING && it.phase == Phase.OTHER) }
                if (tab == Phase.FT) l.sortedByDescending { it.utcMs } else l.sortedBy { it.utcMs }
            }
            if (list.isEmpty()) Text("ไม่มีข้อมูลการแข่งขัน", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
            val old = feed.error != null || System.currentTimeMillis() - feed.updatedAt > 10 * MINUTE
            list.take(if (expanded) 15 else 4).forEach { MatchRow(it, old) }
            if (list.size > 4) TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "ย่อ" else "ดูเพิ่ม (${minOf(list.size, 15)})")
            }
        }
        if (hasToken) FeedStatus(feed.updatedAt, feed.loading, feed.error)
        Text("เวลาไทย · แพ็กเกจฟรีอาจส่งสกอร์ล่าช้า", color = Muted, fontSize = 10.sp)
        SourceLink("Football data provided by the Football-Data.org API", "https://www.football-data.org/")
    }
    if (tokenDialog) TokenDialog(vm, s.footballToken) { tokenDialog = false }
}

@Composable
private fun MatchRow(m: Match, old: Boolean) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).background(SurfaceHi.copy(alpha = 0.45f)).padding(8.dp)) {
        Row {
            Text(m.competition, Modifier.weight(1f), color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (label, color) = when (m.phase) {
                Phase.LIVE -> if (old) "LIVE (ข้อมูลเก่า)" to Warn else (if (m.status == "PAUSED") "LIVE · พักครึ่ง" else "LIVE") to Danger
                Phase.FT -> "FT" to Muted
                Phase.UPCOMING -> "UPCOMING" to Blue
                Phase.OTHER -> (if (m.status == "POSTPONED") "เลื่อน" else if (m.status == "CANCELLED") "ยกเลิก" else "หยุดชั่วคราว") to Warn
            }
            Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(m.home.name, Modifier.weight(1f).padding(end = 6.dp), fontSize = 13.sp, textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Crest(m.home)
            val showScore = m.phase != Phase.UPCOMING && m.homeGoals != null && m.awayGoals != null
            Text(
                if (showScore) "${m.homeGoals} - ${m.awayGoals}" else "vs",
                Modifier.width(60.dp), textAlign = TextAlign.Center, fontSize = 18.sp, fontWeight = FontWeight.Bold
            )
            Crest(m.away)
            Text(m.away.name, Modifier.weight(1f).padding(start = 6.dp), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val pens = if (m.homePens != null && m.awayPens != null) " · จุดโทษ ${m.homePens}-${m.awayPens}" else ""
        Text(thaiKickoff(m.utcMs) + " น." + pens, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun TokenDialog(vm: MainViewModel, current: String, close: () -> Unit) {
    var t by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = close,
        confirmButton = { TextButton(onClick = { vm.setFootballToken(t); close() }) { Text("บันทึก") } },
        dismissButton = { TextButton(onClick = close) { Text("ยกเลิก") } },
        title = { Text("Token ผลบอล") },
        text = {
            Column {
                OutlinedTextField(t, { t = it }, label = { Text("X-Auth-Token") }, singleLine = true)
                SourceLink("สมัครฟรีที่ football-data.org/client/register", "https://www.football-data.org/client/register")
            }
        }
    )
}
