#!/usr/bin/env python3
"""ตรวจ SQL ของ Room กับ SQLite จริง (ไม่ใช่การ compile Kotlin):
1) สร้าง DB เวอร์ชัน 2 + ข้อมูลตัวอย่าง  2) รัน SQL ใน MIGRATION_2_3 จริงจาก Db.kt
3) รันทุก @Query (แทนพารามิเตอร์ด้วยค่าตัวอย่าง) และตรวจผลของ Analytics/Search/Chat
รัน: python3 tools/check_sql.py"""
import re, sqlite3, sys, time
src = open('app/src/main/java/com/aismart/summarypro/data/Db.kt', encoding='utf-8').read()

db = sqlite3.connect(':memory:')
# ---- schema v2 (ตรงกับ MIGRATION_1_2 + entity) ----
db.executescript('''
CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, pkg TEXT NOT NULL, appLabel TEXT NOT NULL, sender TEXT NOT NULL, text TEXT NOT NULL, postTime INTEGER NOT NULL, hash TEXT NOT NULL, status INTEGER NOT NULL, attempts INTEGER NOT NULL, summaryId INTEGER, category INTEGER NOT NULL DEFAULT -1, reason TEXT NOT NULL DEFAULT '', needsReply INTEGER NOT NULL DEFAULT 0, pinned INTEGER NOT NULL DEFAULT 0, handled INTEGER NOT NULL DEFAULT 0);
CREATE TABLE summaries (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, createdAt INTEGER NOT NULL, pkg TEXT NOT NULL, appLabel TEXT NOT NULL, text TEXT NOT NULL, importance INTEGER NOT NULL, tasksJson TEXT NOT NULL, repliesJson TEXT NOT NULL, translation TEXT NOT NULL, messageCount INTEGER NOT NULL, pinned INTEGER NOT NULL, seen INTEGER NOT NULL);
CREATE TABLE reminders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, dueAt INTEGER, leadMinutes INTEGER NOT NULL, status INTEGER NOT NULL, createdAt INTEGER NOT NULL, pkg TEXT NOT NULL, appLabel TEXT NOT NULL, srcSender TEXT NOT NULL, srcText TEXT NOT NULL, srcTime INTEGER NOT NULL, dedupKey TEXT NOT NULL);
''')
now = int(time.time()*1000); H = 3600_000; D = 24*H
rows = [  # pkg,label,sender,text,time,cat,reason,needsReply,handled
 ('line','LINE','Somchai','พรุ่งนี้ส่งงานก่อนเที่ยง',now-1*H,3,'งานด่วน',1,0),
 ('line','LINE','Mali','ไปกินข้าวไหม 100% เลย_นะ',now-2*H,0,'ชวนคุย',1,0),
 ('fb','Messenger','Boss','ประชุมวันศุกร์ 14:00',now-30*H,2,'นัดประชุม',0,1),
 ('fb','Messenger','Ann','โปรโมชั่น',now-3*D,0,'โฆษณา',0,0),
 ('line','LINE','',  '',now-5*D,1,'',0,0),   # เนื้อหาถูกลบตาม retention
]
for i,r in enumerate(rows):
    db.execute("INSERT INTO messages(pkg,appLabel,sender,text,postTime,hash,status,attempts,category,reason,needsReply,handled) VALUES(?,?,?,?,?,?,2,0,?,?,?,?)",(r[0],r[1],r[2],r[3],r[4],'h%d'%i,r[5],r[6],r[7],r[8]))
db.execute("INSERT INTO summaries(createdAt,pkg,appLabel,text,importance,tasksJson,repliesJson,translation,messageCount,pinned,seen) VALUES(?,?,?,?,?,?,?,?,?,0,0)",(now-H,'line','LINE','Somchai ให้ส่งงาน',1,'[]','[]','',2))
db.execute("INSERT INTO reminders(title,dueAt,leadMinutes,status,createdAt,pkg,appLabel,srcSender,srcText,srcTime,dedupKey) VALUES('ส่งงาน',?,15,1,?,'line','LINE','Somchai','ส่งงานก่อนเที่ยง',?,'k1')",(now+D,now-H,now-H))
db.commit()
before = {t: db.execute(f'select count(*) from {t}').fetchone()[0] for t in ('messages','summaries','reminders')}

# ---- Migration 2→3 : ดึง SQL จาก Db.kt จริง ----
mig = src[src.index('val MIGRATION_2_3'):src.index('@Database')]
sql = ''.join(re.findall(r'"((?:[^"\\]|\\.)*)"', mig.split('override fun migrate')[1])).replace('\\"','"')
sql = sql.replace('db.execSQL(','')
stmts = [s for s in re.findall(r'CREATE TABLE[^;]*?\)(?=\s*$|CREATE|ALTER)', sql)] or [sql]
db.executescript(sql if sql.strip().upper().startswith('CREATE') else ''.join(stmts))
after = {t: db.execute(f'select count(*) from {t}').fetchone()[0] for t in ('messages','summaries','reminders')}
assert before == after, ('ข้อมูลเดิมหาย!', before, after)
cols = [r[1] for r in db.execute('pragma table_info(chat_messages)')]
assert cols == ['id','role','text','createdAt','refs'], cols
print('OK migration 2->3: ข้อมูลเดิมครบ', after, '| chat_messages cols', cols)

# ---- รันทุก @Query ----
qs = re.findall(r'@Query\(\s*(""".*?"""|"(?:[^"\\]|\\.)*")\s*\)', src, re.S)
defaults = dict(limit=10, n=5, from_=0, to=now+D, before=now, cat=-2, status=0, max=3, ids=None, id=1, sid=1, reason='x', needsReply=1, now=now, t1='%', t2='%', t3='%')
bad = 0
for q in qs:
    q = q.strip('"') if q.startswith('"""') is False else q[3:-3]
    q = q.replace('\\"','"')
    q2 = q.replace('(:ids)', '(1,2)')
    names = set(re.findall(r':(\w+)', q2))
    params = {k: defaults.get(k, 0) for k in names}
    if 'from' in params: params['from'] = 0
    if 'to' in params: params['to'] = now + D
    try:
        db.execute('BEGIN'); db.execute(q2, params).fetchall(); db.execute('ROLLBACK')
    except Exception as e:
        bad += 1; db.execute('ROLLBACK') if db.in_transaction else None
        print('SQL ERROR:', e, '\n  ', q2[:140].replace('\n',' '))
print(f'รัน @Query {len(qs)} ตัว, ผิดพลาด {bad}')
assert bad == 0

# ---- ตรวจผลลัพธ์ ----
def esc(t): return '%' + t.replace('\\','\\\\').replace('%','\\%').replace('_','\\_') + '%'
def q(name, **p):
    m = re.search(r'fun '+name+r'\(', src); i = src.rfind('@Query', 0, m.start())
    body = re.search(r'@Query\(\s*(""".*?"""|"(?:[^"\\]|\\.)*")\s*\)', src[i:], re.S).group(1)
    body = body[3:-3] if body.startswith('"""') else body[1:-1]
    return db.execute(body.replace('(:ids)','(1,2)'), p).fetchall()
d = q('dailyCounts', **{'from': now-7*D}); print('dailyCounts', d); assert sum(c for _,c in d) == 5
h = q('hourCounts', **{'from': now-7*D}); assert sum(c for _,c in h) == 5; print('hourCounts', h)
a = q('topApps', **{'from': now-7*D}); print('topApps', a); assert a[0] == ('LINE', 3)
c = q('catCountsSince', **{'from': now-7*D}); print('catCountsSince', c); assert dict(c) == {3:1,0:2,2:1,1:1}
r = q('searchMessages', t1=esc('Somchai'), t2='%', t3='%', **{'from': 0, 'cat': -2}); assert len(r) == 1; print('search sender OK')
r = q('searchMessages', t1=esc('line'), t2='%', t3='%', **{'from': 0, 'cat': -2}); assert len(r) == 3, len(r); print('search app name (case-insens.) OK')
r = q('searchMessages', t1=esc('งาน'), t2=esc('พรุ่งนี้'), t3='%', **{'from': 0, 'cat': -2}); assert len(r) == 1; print('search AND of 2 words OK')
r = q('searchMessages', t1=esc('100%'), t2='%', t3='%', **{'from': 0, 'cat': -2}); assert len(r) == 1; print('search literal % escaped OK')
r = q('searchMessages', t1=esc('เลย_นะ'), t2='%', t3='%', **{'from': 0, 'cat': -2}); assert len(r) == 1; r2 = q('searchMessages', t1=esc('เลยXนะ'), t2='%', t3='%', **{'from': 0, 'cat': -2}); assert len(r2) == 0; print('search literal _ escaped OK')
r = q('searchMessages', t1='%', t2='%', t3='%', **{'from': 0, 'cat': 3}); assert len(r) == 1; print('search category filter OK')
r = q('searchMessages', t1='%', t2='%', t3='%', **{'from': now-12*H, 'cat': -2}); assert len(r) == 2; print('search date filter OK')
assert len(q('searchSummaries', t1=esc('งาน'), t2='%', t3='%', **{'from': 0})) == 1
assert len(q('searchReminders', t1=esc('Somchai'), t2='%', t3='%', **{'from': 0})) == 1; print('search summaries/reminders OK')
ms = q('messagesSince', **{'from': now-7*D, 'limit': 80}); assert all(x[4] != '' for x in ms) and len(ms) == 4; print('messagesSince skips scrubbed rows OK')
print('ALL SQL CHECKS PASSED')
