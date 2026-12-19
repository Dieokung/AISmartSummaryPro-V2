# HANDOFF สำหรับ AI/ผู้ช่วยที่รับช่วงต่อ

> **V2.8 Part 2 (Voice Assistant) เขียนแล้ว ยังไม่เคย build/ทดสอบบนเครื่อง** อ่าน `V2.8_PART2_REPORT.md` ก่อน (มีเช็กลิสต์ทดสอบ)

> **V2.8 Part 1 (RAM/Performance) แก้โค้ดแล้ว แต่ยัง build/วัดจริงไม่ได้** อ่าน `V2.8_PART1_REPORT.md` ก่อน — มี `MIGRATION_3_4` ที่ต้องทดสอบอัปเกรดจริง

> **V2.7 ครบหัวข้อ 1–7 แล้ว (ครึ่งหลังเพิ่งเขียน) — ยังไม่เคย compile** ดูหัวข้อ "V2.7 ครึ่งแรก" และ "V2.7 ครึ่งหลัง" ท้ายไฟล์

โปรเจกต์นี้ (V2.6 = V1 + V2 ครบ A–G) เขียนโดยไม่มี Android SDK ในมือ **จึงไม่เคยถูกคอมไพล์** งานของคุณคือ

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


## V2.7 ครึ่งแรก (หัวข้อ 1–4: รูปภาพ / ปรับแต่ง UI / Animation / Studio) — จุดที่ควรเช็กตอน compile
ไฟล์ใหม่ใน `theme/`: `ThemeModel.kt` (ThemeConfig, JSON, ThemeRuntime, StudioState undo/redo), `ImageStore.kt`
(นำเข้ารูป/แคช/blur/sharpen/ColorMatrix), `ThemedUi.kt` (drawAdjusted, slotBg, glassBackdrop, ThemedBackground, ProfileAvatar),
`Motion.kt` (Animation engine, PageFx, Parallax) และ `ui/StudioScreen.kt` (Customization Studio)

แก้ของเดิม: `ui/Theme.kt` (สีเป็น getter อ่านจากธีม ชื่อเดิมคงไว้), `ui/Components.kt` (GlassCard/PButton/Skeleton/Page),
`MainActivity.kt` (พื้นหลังธีม, transition จาก Motion, route `studio`, `page()` helper), `PopupUi.kt`, `PopupController.kt`, `App.kt`, `Screens.kt` (เมนู), `V2Screens.kt` (avatar)

ความเสี่ยงที่ต้องดูตอน compile:
- `AnimatedContentScope.transition.animateDp` ใน `PageFx`, `Modifier.blur`
- `Icons.AutoMirrored.Outlined.Undo/Redo` ต้องใช้ material-icons-extended รุ่นใน BOM 2024.06
- `Typography(...)` / `lightColorScheme(surfaceContainer...)` ต้องเป็น Material3 1.2+
- ยังไม่ทำ: Shared Element Transition (ต้องใช้ Compose 1.7+), animateItem ของ LazyColumn, ธีมหลายชุด/Export-Import (หัวข้อ 5), Notification Personalization ของการแจ้งเตือนระบบ (หัวข้อ 6), ปรับแต่งประสิทธิภาพเพิ่มเติม (หัวข้อ 7)
- ธีมเก็บที่ `filesDir/theme/current.json`, รูปที่ `filesDir/theme_images/` (ถ้าทำหัวข้อ 5 ต้องแก้ `ImageStore.gc` ให้นับรูปของทุกธีม)


## V2.7 ครึ่งหลัง (หัวข้อ 5–7: ธีมหลายชุด / Notification / ประสิทธิภาพ) — จุดที่ควรเช็กตอน compile
ไฟล์ใหม่: `theme/ThemeLibrary.kt` (ไลบรารีธีม + Export/Import zip), `ui/StudioExtra.kt` (แท็บ "ธีม" และ "แจ้งเตือน"),
`NotifRender.kt` + `res/layout/notif_collapsed.xml`, `notif_expanded.xml` (การแจ้งเตือนระบบแบบ RemoteViews)

แก้ของเดิม: `ThemeModel.kt` (NotifStyle ใน ThemeConfig, ThemeRuntime ใช้ ThemeLibrary, StudioState.resetTo/rename),
`ImageStore.kt` (แชร์งานถอดรหัสซ้ำ, ตัวจำกัด thread, onTrim, preload, renderAdjusted, gc แบบเจาะจง, โหมด RAM น้อย),
`ThemedUi.kt` (Parallax อ่านในขั้นวาด, ThemeSwitchVeil, notifPalette), `Motion.kt` (notifEnter/Exit), `PopupUi.kt`, `PopupController.kt`
(setAnchor, postNotification แบบ custom view + id), `StudioScreen.kt` (7 แท็บ, ส่งออก/นำเข้า), `MainActivity.kt` (veil, จำกัดความกว้าง 720dp),
`App.kt` (onTrimMemory, power-save receiver), `Reminders.kt` (สีเน้น), `Screens.kt` (สลับธีมเร็วในเมนูเพิ่มเติม)

ความเสี่ยงที่ต้องดูตอน compile/ทดสอบเครื่องจริง:
- `Modifier.slotBg(slot, maxSide = slot.decodeSide)` ใช้ default ที่อ้าง parameter ก่อนหน้า, `Animatable<Float, *>` ใน BgImage
- `ActivityResultContracts.CreateDocument("application/zip")` (ต้อง activity-compose 1.9 ✓)
- RemoteViews: layout ใช้ RelativeLayout + ImageView ผูกขนาดกับ n_content — ต้องดูบนเครื่องจริง (Android 12+ ครอบหัวมาตรฐาน/จำกัดความสูง)
- ThemeLibrary.import ใช้ Dispatchers.Main สำหรับแตะ cache; รูปทุกใบผ่าน ImageStore.import ซ้ำ (ตรวจ + ย่อ)
- ย้ายธีมเดิม `theme/current.json` เข้าไลบรารีอัตโนมัติครั้งแรก (`theme/lib/*.json`, `index.json`)

ยังไม่ได้ทำ: Shared Element Transition (ต้อง Compose 1.7+ / อัปเกรด BOM หลัง build ผ่านแล้ว), animateItem ของ LazyColumn
