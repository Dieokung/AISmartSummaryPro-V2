package com.aismart.summarypro.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/** เปิด/ปิดการ์ดบน Dashboard และจำค่าไว้ การ์ดที่ปิดจะไม่ถูกสร้าง */
@Composable
fun DashToggle(key: String, label: String, card: @Composable () -> Unit) {
    val c = LocalContext.current
    val sp = remember { c.getSharedPreferences("dashboard_cards", Context.MODE_PRIVATE) }
    var show by remember { mutableStateOf(sp.getBoolean(key, true)) }
    Column(Modifier.fillMaxWidth()) {
        TextButton({ show = !show; sp.edit().putBoolean(key, show).apply() }) {
            Text(if (show) "ซ่อนการ์ด$label" else "แสดงการ์ด$label")
        }
        if (show) card()
    }
}

@Composable
fun QuickCard(go: (String) -> Unit) {
    androidx.compose.material3.Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton({ go("voice") }) { Text("สั่งด้วยเสียง") }
            TextButton({ go("search") }) { Text("ค้นหา") }
            TextButton({ go("seasonal") }) { Text("เอฟเฟกต์") }
        }
    }
}

@Composable
fun MusicCard(open: () -> Unit) {
    val c = LocalContext.current
    LaunchedEffect(Unit) { Music.load(c) }
    androidx.compose.material3.Card(open, Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            TextButton(open) { Text("Music Center • ${Music.tracks.size} เพลง") }
        }
    }
}
