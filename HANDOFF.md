# HANDOFF สำหรับ AI/ผู้ช่วยที่รับช่วงต่อ

โปรเจกต์นี้ (V1 + V2 ครึ่งแรก) เขียนโดยไม่มี Android SDK ในมือ **จึงไม่เคยถูกคอมไพล์** งานของคุณคือ

1. สร้าง GitHub repo (private) แล้ว push ทั้งโฟลเดอร์นี้ขึ้น branch `main`
2. รัน workflow **Build APK** (แท็บ Actions) อ่าน log
3. **แก้ compile error ทุกจุดจนผ่าน** (คาดว่าจะมี: import ผิด, ชื่อ API ของ Compose/Material3 บางตัวตามเวอร์ชัน, ksp/Room) โดยรักษาพฤติกรรมเดิม
4. เมื่อ build ผ่าน ให้ดาวน์โหลด `app-debug.apk` ส่งให้ผู้ใช้ติดตั้งทดสอบ
5. อย่าบอกผู้ใช้ว่าฟีเจอร์ใดทำงานได้ ถ้ายังไม่ได้ทดสอบจริง (ดูเช็กลิสต์ใน README.md)

## ข้อห้าม (ข้อกำหนดของผู้ใช้ ห้ามตัดออก)
- ห้ามฝัง API Key ใน APK, ห้ามส่งข้อความไป AI ก่อนผู้ใช้เปิดและยอมรับ
- ห้ามแสดงข้อมูลส่วนตัวบนหน้าล็อกโดยผู้ใช้ไม่ได้ตั้งค่า
- ห้ามเปลี่ยนเป็น mockup/ข้อมูลปลอม

## ไฟล์สำคัญ
- `NotifListener.kt` อ่านแจ้งเตือน + รับ SCREEN_ON/USER_PRESENT
- `SummaryWorker.kt` Batch + retry + สถานะ Waiting/Processing/Completed/Failed
- `PopupController.kt` / `ui/PopupUi.kt` Popup แบบ overlay (ลาก ย่อขยาย ปักหมุด)
- `backend/server.js` ตัวกลางเรียก Claude (`ANTHROPIC_API_KEY`, `APP_TOKEN` เป็น env)

## V2.0 ครึ่งแรก — จุดที่ควรเช็กตอน compile
- `data/Db.kt`: Room version 2 + `MIGRATION_1_2` (ต้องตรงกับ schema ของ entity; ใช้ `@ColumnInfo(defaultValue=...)` ให้ตรงกับ `ALTER TABLE ... DEFAULT`) ถ้า Room แจ้ง "Migration didn't properly handle" ให้เทียบ SQL กับ entity
- `MainViewModel.kt`: ใช้ `flatMapLatest` (มี `@OptIn(ExperimentalCoroutinesApi)`)
- `ui/V2Screens.kt`: Home/Inbox/Briefing/Reminder; ใช้ `android.app.DatePickerDialog/TimePickerDialog` (ไม่ใช้ Material3 DatePicker เพื่อลดความเสี่ยง API experimental)
- `Reminders.kt`: AlarmManager + `ReminderReceiver` + `BootReceiver` (ประกาศใน Manifest แล้ว)

## V2.0 ครึ่งหลัง — จุดที่ควรเช็กตอน compile
- เขียนครบ D Popup 2.0 / E AI Assistant / F Analytics / G Search แต่ **ยังไม่เคย compile** (ดู README หัวข้อครึ่งหลัง)
- `data/Db.kt`: Room version 3 + `MIGRATION_2_3` (ตาราง `chat_messages`, คอลัมน์ `refs` มี default ''); Query ค้นหาใช้ `ESCAPE '\'` ใน raw string
- `PopupController.kt`: `DragFrame` ใหม่ (MOVE/RESIZE) ต้องทดสอบบนเครื่องจริง; `ui/PopupUi.kt` ใช้ `AnimatedContent`/`togetherWith`, `detectHorizontalDragGestures`
- `MainViewModel.kt`: `combine(...).debounce` ต้องมี `@OptIn(FlowPreview)` (ใส่แล้ว)
- เครื่องมือตรวจ: `backend/test/mock-test.js`, `tools/check_sql.py`, `tools/check_kotlin_static.py`
