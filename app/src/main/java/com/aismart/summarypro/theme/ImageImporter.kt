package com.aismart.summarypro.theme

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** สถานะการนำเข้ารูป อยู่นอก Composable เพื่อให้งานไม่หายเมื่อ Activity ถูกสร้างใหม่ (หมุนจอ) */
object ImageImporter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun start(ctx: Context, uri: Uri, slot: ImageSlot, st: StudioState) {
        if (busy) return
        busy = true
        error = null
        val app = ctx.applicationContext
        scope.launch {
            try {
                when (val r = ImageStore.import(app, uri)) {
                    is ImageImportResult.Ok -> if (ThemeRuntime.studio === st) {
                        st.edit { it.withImage(slot, ImageSpec(r.name)) }
                        Toast.makeText(app, "นำเข้ารูปแล้ว กด \"บันทึก\" เพื่อเก็บไว้", Toast.LENGTH_SHORT).show()
                    }
                    is ImageImportResult.Fail -> error = r.reason
                }
            } finally {
                busy = false
            }
        }
    }

    fun fail(reason: String) { error = reason }
    fun clearError() { error = null }
}
