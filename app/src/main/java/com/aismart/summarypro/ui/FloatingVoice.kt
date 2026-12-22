package com.aismart.summarypro.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aismart.summarypro.voice.VPhase
import com.aismart.summarypro.voice.VoiceViewModel

/** แผงคุยกับ AI ใต้ Floating Popup: สถานะมาจาก VoiceViewModel จริง */
@Composable
fun FloatingVoicePanel(
    voiceVm: VoiceViewModel,
    widthDp: Int,
    onMic: () -> Unit,
    onOpenApp: (String) -> Unit,
    onClose: () -> Unit
) {
    val phase by voiceVm.phase.collectAsState()
    val command by voiceVm.command.collectAsState()
    val answer by voiceVm.answer.collectAsState()
    val error by voiceVm.error.collectAsState()
    val waiting by voiceVm.awaitingSend.collectAsState()
    val route by voiceVm.route.collectAsState()

    LaunchedEffect(route) {
        route?.let { voiceVm.consumeRoute(); onOpenApp(it) }
    }

    Surface(
        modifier = Modifier.padding(top = 6.dp).width(widthDp.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(Modifier.padding(12.dp)) {
            Chibi(when (phase) {
                VPhase.LISTENING -> "LISTENING"
                VPhase.RECOGNIZING, VPhase.THINKING -> "THINKING"
                VPhase.SPEAKING -> "SPEAKING"
                VPhase.ERROR -> "ERROR"
                VPhase.IDLE -> if (listOf("ขอบคุณ", "เก่งมาก", "ดีมาก", "thank").any { command.contains(it, true) }) "HAPPY" else "IDLE"
            })
            Text(
                when (phase) {
                    VPhase.LISTENING -> "กำลังฟัง…"
                    VPhase.RECOGNIZING, VPhase.THINKING -> "กำลังประมวลผล…"
                    VPhase.SPEAKING -> "กำลังพูด…"
                    VPhase.ERROR -> "เกิดข้อผิดพลาด"
                    VPhase.IDLE -> "พร้อม"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Row {
                when {
                    phase == VPhase.LISTENING -> TextButton(onClick = onMic) { Text("หยุดฟัง") }
                    phase == VPhase.SPEAKING -> TextButton(onClick = { voiceVm.stopSpeaking() }) { Text("หยุดเสียง") }
                    phase == VPhase.THINKING || phase == VPhase.RECOGNIZING ->
                        TextButton(onClick = { voiceVm.cancel() }) { Text("ยกเลิก") }
                    else -> TextButton(onClick = onMic) { Text("พูด") }
                }
                if (waiting) TextButton(onClick = { voiceVm.submit(command) }) { Text("ส่ง") }
                if (error?.permission == true) TextButton(onClick = { onOpenApp("voice") }) { Text("เปิดแอป") }
                TextButton(onClick = onClose) { Text("ปิด") }
            }
            Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                if (command.isNotBlank()) Text("คุณ: $command", style = MaterialTheme.typography.bodySmall)
                if (answer.isNotBlank()) Text(answer, style = MaterialTheme.typography.bodyMedium)
                error?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
