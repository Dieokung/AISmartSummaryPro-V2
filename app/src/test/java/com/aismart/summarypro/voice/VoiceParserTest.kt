package com.aismart.summarypro.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** ทดสอบการแปลความคำสั่ง (JVM ล้วน ไม่ต้องมีอุปกรณ์) รัน: gradle :app:testDebugUnitTest */
class VoiceParserTest {
    private fun p(s: String) = VoiceParser.parse(s)

    @Test fun thaiCommands() {
        assertEquals(VoiceIntent.WhoMessaged, p("มีใครทักมาบ้าง?"))
        assertEquals(VoiceIntent.CountToday, p("วันนี้มีข้อความกี่ข้อความ"))
        assertEquals(VoiceIntent.ReadLatest, p("อ่านข้อความล่าสุดให้ฟัง"))
        assertEquals(VoiceIntent.Important, p("มีข้อความสำคัญไหม"))
        assertEquals(VoiceIntent.Summarize, p("สรุปข้อความที่ได้รับ"))
        assertEquals(VoiceIntent.NeedReply, p("มีใครต้องการให้เราตอบกลับ"))
        assertEquals(VoiceIntent.Navigate("settings"), p("เปิดหน้า Settings"))
        assertEquals(VoiceIntent.Navigate("ai"), p("เปิดตั้งค่า AI"))
    }

    @Test fun englishCommands() {
        assertEquals(VoiceIntent.WhoMessaged, p("Who messaged me?"))
        assertEquals(VoiceIntent.CountToday, p("How many messages today?"))
        assertEquals(VoiceIntent.ReadLatest, p("Read my latest message"))
        assertEquals(VoiceIntent.Important, p("Any important messages?"))
        assertEquals(VoiceIntent.NeedReply, p("Who needs a reply?"))
        assertEquals(VoiceIntent.Navigate("settings"), p("Open settings"))
    }

    @Test fun generalQuestionsGoToAi() {
        assertTrue(p("สรุปข้อความจาก LINE ให้หน่อย") is VoiceIntent.General)
        assertTrue(p("ช่วยร่างข้อความตอบกลับเพื่อนเรื่องนัดกินข้าว") is VoiceIntent.General)
        assertTrue(p("มีงานอะไรที่ยังไม่ได้ทำ") is VoiceIntent.General)
    }

    @Test fun stop() {
        assertEquals(VoiceIntent.Stop, p("หยุด"))
        assertEquals(VoiceIntent.Stop, p("Stop"))
    }
}
