package com.aismart.summarypro.ui

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** เครื่องเล่นเพลงภายในแอป เล่นเฉพาะไฟล์ที่ผู้ใช้นำเข้า ไม่แก้ไฟล์ต้นฉบับ */
object Music {
    var tracks by mutableStateOf(listOf<String>())
    var current by mutableStateOf<String?>(null)
    var playing by mutableStateOf(false)
    var repeat by mutableStateOf(false)
    var shuffle by mutableStateOf(false)
    var favorites by mutableStateOf(setOf<String>())
    var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var am: AudioManager? = null
    private fun sp(c: Context) = c.getSharedPreferences("music", Context.MODE_PRIVATE)

    fun load(c: Context) {
        tracks = sp(c).getString("tracks", "")!!.split("\n").filter { it.isNotEmpty() }
        favorites = sp(c).getStringSet("fav", emptySet())!!.toSet()
    }
    fun save(c: Context) = sp(c).edit().putString("tracks", tracks.joinToString("\n"))
        .putStringSet("fav", favorites).apply()

    fun name(c: Context, uri: String): String = runCatching {
        c.contentResolver.query(Uri.parse(uri), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: "ไฟล์เปิดไม่ได้"

    private fun requestFocus(c: Context): Boolean {
        val m = c.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am = m
        val r = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            // AI พูดหรือมีสายเข้า → หยุดเพลง ผู้ใช้กดเล่นต่อเอง
            .setOnAudioFocusChangeListener { if (it < 0) pause() }.build().also { focus = it }
        return m.requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun play(c: Context, uri: String) {
        player?.release(); player = null; playing = false; current = uri
        if (!requestFocus(c)) return
        val p = MediaPlayer()
        player = p
        runCatching {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            p.setDataSource(c.applicationContext, Uri.parse(uri))
            p.setOnPreparedListener { if (player === it) { it.start(); playing = true } }
            p.setOnCompletionListener { if (repeat) play(c, uri) else step(c, 1) }
            p.setOnErrorListener { _, _, _ -> playing = false; true }
            p.prepareAsync()
        }.onFailure { p.release(); player = null }
    }
    fun pause() { runCatching { player?.pause() }; playing = false }
    fun toggle(c: Context) {
        val p = player
        if (playing) pause()
        else if (p != null && requestFocus(c)) runCatching { p.start(); playing = true }
        else current?.let { play(c, it) }
    }
    fun step(c: Context, dir: Int) {
        if (tracks.isEmpty()) return
        val i = tracks.indexOf(current)
        val next = if (shuffle) tracks.indices.random() else (i + dir).mod(tracks.size)
        play(c, tracks[next])
    }
    fun remove(c: Context, uri: String) {
        if (current == uri) { player?.release(); player = null; current = null; playing = false }
        tracks = tracks - uri; favorites = favorites - uri; save(c)
    }
}

@Composable
fun MusicScreen(back: () -> Unit) {
    val c = LocalContext.current
    LaunchedEffect(Unit) { Music.load(c) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { runCatching { c.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        Music.tracks = (Music.tracks + uris.map { it.toString() }).distinct()
        Music.save(c)
    }
    var pos by remember { mutableStateOf(0f) }
    var len by remember { mutableStateOf(1f) }
    LaunchedEffect(Music.playing, Music.current) {
        if (!Music.playing) return@LaunchedEffect
        while (true) {
            Music.player?.let { pos = it.currentPosition.toFloat(); len = it.duration.coerceAtLeast(1).toFloat() }
            delay(500)
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TextButton(back) { Text("‹ กลับ") }
        Text("Music Center", style = MaterialTheme.typography.titleLarge)
        Button({ picker.launch(arrayOf("audio/*")) }) { Text("นำเข้าเพลง") }
        LazyColumn(Modifier.weight(1f)) {
            items(Music.tracks, key = { it }) { u ->
                val title = remember(u) { Music.name(c, u) }
                Row(Modifier.fillMaxWidth().clickable { Music.play(c, u) }) {
                    Text((if (Music.current == u) "▶ " else "") + title, Modifier.weight(1f).padding(vertical = 12.dp), maxLines = 1)
                    TextButton({
                        Music.favorites = if (u in Music.favorites) Music.favorites - u else Music.favorites + u
                        Music.save(c)
                    }) { Text(if (u in Music.favorites) "★" else "☆") }
                    TextButton({ Music.remove(c, u) }) { Text("ลบ") }
                }
            }
        }
        Slider(pos.coerceIn(0f, len), { pos = it }, valueRange = 0f..len,
            onValueChangeFinished = { runCatching { Music.player?.seekTo(pos.toInt()) } })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton({ Music.step(c, -1) }) { Text("⏮") }
            TextButton({ Music.toggle(c) }) { Text(if (Music.playing) "⏸" else "▶") }
            TextButton({ Music.step(c, 1) }) { Text("⏭") }
        }
        Row {
            FilterChip(Music.repeat, { Music.repeat = !Music.repeat }, { Text("เล่นซ้ำ") })
            Spacer(Modifier.width(8.dp))
            FilterChip(Music.shuffle, { Music.shuffle = !Music.shuffle }, { Text("สุ่ม") })
        }
    }
}

/** แถบเล่นเพลงย่อ แสดงเมื่อมีเพลงที่เลือกอยู่ */
@Composable
fun MiniPlayer(open: () -> Unit) {
    val c = LocalContext.current
    val uri = Music.current ?: return
    val title = remember(uri) { Music.name(c, uri) }
    Surface(Modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClick = open).padding(horizontal = 16.dp)) {
            Text(title, Modifier.weight(1f).padding(vertical = 12.dp), maxLines = 1)
            TextButton({ Music.toggle(c) }) { Text(if (Music.playing) "⏸" else "▶") }
            TextButton({ Music.step(c, 1) }) { Text("⏭") }
        }
    }
}
