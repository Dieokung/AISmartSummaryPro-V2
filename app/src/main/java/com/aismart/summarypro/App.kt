package com.aismart.summarypro

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.aismart.summarypro.theme.ImageStore
import com.aismart.summarypro.theme.ThemeRuntime

class App : Application() {

    // โหมดประหยัดแบตเตอรี่เปิด/ปิดระหว่างใช้งาน → ลด/คืน Animation ทันที (ไม่ต้องรอเปิดแอปใหม่)
    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { ThemeRuntime.refreshSystem(c) }
    }

    override fun onCreate() {
        super.onCreate()
        com.aismart.summarypro.data.MyAi.app = this
        ThemeRuntime.init(this)
        ContextCompat.registerReceiver(
            this, powerReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SUMMARY, "สรุปข้อความ", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDER, "Reminder", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    // คืน RAM ที่แคชรูปถืออยู่เมื่อระบบกดดัน หรือเมื่อผู้ใช้ออกจากแอป (บริการอ่านแจ้งเตือนยังทำงานต่อโดยใช้ RAM น้อยที่สุด)
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ImageStore.onTrim(level)
        com.aismart.summarypro.ui.CrestLoader.onTrim(level)
    }

    companion object {
        const val CHANNEL_SUMMARY = "summary"
        const val CHANNEL_REMINDER = "reminder"
    }
}
