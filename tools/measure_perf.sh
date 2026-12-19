#!/usr/bin/env bash
# วัด RAM/CPU จริงบนเครื่อง (ต้องมี adb + เครื่องต่อ USB/Wi-Fi debugging) — ใช้ชุดเดียวกันทั้งก่อน/หลัง
# ใช้: tools/measure_perf.sh <label> [วินาทีที่วัดต่อสถานการณ์=60]
# ผลลัพธ์: perf_<label>.txt  (ติดตั้ง APV ตัวเดิม V2.7 วัดเป็น "before" แล้วติดตั้ง V2.8 วัดเป็น "after")
set -euo pipefail
PKG=com.aismart.summarypro
L=${1:?label}; T=${2:-60}; OUT=perf_$L.txt; : > "$OUT"
snap() { # $1 = ชื่อสถานการณ์
  echo "=== $1 @ $(date +%T) ===" >> "$OUT"
  adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS|TOTAL:|Java Heap|Native Heap|Graphics" >> "$OUT" || true
  adb shell "top -b -n 1 -m 30" | grep $PKG >> "$OUT" || echo "(process ไม่ทำงาน)" >> "$OUT"
}
cpu_window() { adb shell dumpsys cpuinfo | grep $PKG >> "$OUT" || true; }
echo "[1] เปิดแอปใช้งานปกติ"; adb shell am start -n $PKG/.MainActivity >/dev/null; sleep "$T"; snap "1-foreground"
echo "[7] สลับหน้าจอ"; for r in inbox assistant reminders more home; do adb shell am start -n $PKG/.MainActivity --es route $r >/dev/null; sleep 2; done; snap "7-switch-screens"
echo "[2] ปิดแอป (Home) ให้ Service ทำงานต่อ"; adb shell input keyevent KEYCODE_HOME; sleep "$T"; snap "2-background"; cpu_window
echo "[3] ปิดหน้าจอ"; adb shell input keyevent KEYCODE_SLEEP; sleep "$T"; snap "3-screen-off"
echo "[4] ส่งแจ้งเตือนต่อเนื่อง 30 รายการ (แอปที่เลือกไว้ต้องเป็น shell/แอปทดสอบ)"
for i in $(seq 1 30); do adb shell cmd notification post -S bigtext -t "ทดสอบ $i" "perf_$i" "ข้อความทดสอบ $i" >/dev/null; sleep 1; done; snap "4-notifications"
echo "[5] ประมวลผล AI Summary (ต้องตั้ง Backend ไว้)"; adb shell input keyevent KEYCODE_WAKEUP; sleep "$T"; snap "5-ai-summary"
echo "[6] ใช้งานนาน: รันสคริปต์นี้ซ้ำหลังทิ้งเครื่อง >1 ชม. แล้วเทียบไฟล์"
echo "เสร็จ -> $OUT"
