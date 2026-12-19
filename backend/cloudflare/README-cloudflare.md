# Backend บน Cloudflare Workers (ชื่อ ai-proxy)

เส้นทางเหมือน server.js: GET /health, POST /v1/summarize, POST /v1/chat

## วิธีที่ 1: Dashboard (ไม่ต้องใช้คำสั่ง)
1. Cloudflare Dashboard → Workers & Pages → เลือก Worker `ai-proxy` → Edit code
2. ลบโค้ดเดิม วางเนื้อหาทั้งหมดของ `worker.js` แล้วกด Deploy
3. Settings → Variables and Secrets: ต้องมี Secret `APP_TOKEN` (ตรงกับที่ใส่ในแอป, อย่างน้อย 16 ตัวอักษร) และคีย์ AI อย่างใดอย่างหนึ่ง
   - `GEMINI_API_KEY` = คีย์จาก Google AI Studio (ใช้โมเดล gemini-3.5-flash-lite เป็นค่าเริ่มต้น)
   - `ANTHROPIC_API_KEY` = คีย์ Claude ที่ขึ้นต้น `sk-ant-` (ถ้ามีทั้งสอง จะใช้ Gemini)
   - ตั้งตัวแปร `MODEL` เพื่อเปลี่ยนโมเดลได้

## วิธีที่ 2: wrangler
cd backend/cloudflare && npx wrangler secret put GEMINI_API_KEY && npx wrangler secret put APP_TOKEN && npx wrangler deploy

## ตรวจสอบ
เปิด https://<worker>.workers.dev/health ต้องได้ {"ok":true,"auth":false}
ในแอปใส่ URL แค่โดเมน (ไม่ต่อท้าย /health)

หมายเหตุ: Rate limit เป็นแบบในหน่วยความจำต่อ isolate (กันการยิงถี่ ๆ แบบหยาบ ไม่ใช่ตัวจำกัดที่เข้มงวด)
