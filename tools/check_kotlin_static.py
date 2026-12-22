#!/usr/bin/env python3
"""ตรวจเบื้องต้นแบบ static (ไม่ใช่ compiler): วงเล็บสมดุล + ชื่อฟังก์ชัน/คลาสที่อ้างถึงข้ามไฟล์มีจริง
รัน: python3 tools/check_kotlin_static.py"""
import re, glob, sys
files = glob.glob('app/src/main/java/**/*.kt', recursive=True)
def strip(src):
    out=[]; i=0; n=len(src); st=[]  # st: stack for string templates
    while i<n:
        c=src[i]
        if src.startswith('//',i):
            j=src.find('\n',i); i = n if j<0 else j; continue
        if src.startswith('/*',i):
            j=src.find('*/',i+2); i = n if j<0 else j+2; continue
        if src.startswith('"""',i):
            j=src.find('"""',i+3); i = n if j<0 else j+3; out.append('""'); continue
        if c=='"':
            i+=1
            while i<n and src[i]!='"':
                if src[i]=='\\': i+=1
                elif src.startswith('${',i):  # template: keep expression for balance by skipping nested braces
                    d=1; i+=2
                    while i<n and d:
                        if src[i]=='{': d+=1
                        elif src[i]=='}': d-=1
                        i+=1
                    continue
                i+=1
            i+=1; out.append('""'); continue
        if c=="'":
            j=i+1
            if src[j]=='\\': j+=1
            j+=2 if src[j]!='\\' else 1
            i=src.find("'",i+1)+1; out.append("''"); continue
        out.append(c); i+=1
    return ''.join(out)
bad=0; alltext={}
for f in files:
    src=open(f,encoding='utf-8').read(); t=strip(src); alltext[f]=t
    for o,c in ('()','{}','[]'):
        if t.count(o)!=t.count(c):
            print(f'UNBALANCED {o}{c} in {f}: {t.count(o)} vs {t.count(c)}'); bad+=1
# declared top-level / member names
decl=set()
for t in alltext.values():
    decl |= set(re.findall(r'\b(?:fun|class|object|interface|val|var|enum class|data class|sealed class)\s+(?:[\w<>?,. ]+\.)?(\w+)',t))
# functions called from UI that must exist
need = ['ChatScreen','AnalyticsScreen','SearchScreen','BarChart','ProportionBar','HBarRow','ChatEngine','likeTokens','lastDayKeys','startOfLastDays',
        'presetWidthDp','setPopupPreset','askChat','retryChat','clearChat','chatSources','setAnalyticsDays','MIGRATION_2_3','ChatEntity','ChatRole','SourceItem','ChatOutcome']
for n in need:
    if n not in decl: print('MISSING declaration:', n); bad+=1
# every vm.<member> used in UI exists in MainViewModel
vm=alltext['app/src/main/java/com/aismart/summarypro/MainViewModel.kt']
members=set(re.findall(r'\b(?:fun|val|var)\s+(?:<[^>]+>\s*)?(\w+)',vm))
for f,t in alltext.items():
    if '/ui/' in f:
        for m in set(re.findall(r'\bvm\.(\w+)',t)):
            if m not in members: print(f'vm.{m} not found in MainViewModel (used in {f})'); bad+=1
# K.<key> used exist
prefs=alltext['app/src/main/java/com/aismart/summarypro/data/Prefs.kt']
keys=set(re.findall(r'val (\w+) = (?:boolean|int|float|string|stringSet)PreferencesKey',prefs))
for f,t in alltext.items():
    for k in set(re.findall(r'\bK\.(\w+)',t)):
        if k not in keys: print(f'K.{k} not defined ({f})'); bad+=1
# AppSettings fields used as cur.<x>
fields=set(re.findall(r'val (\w+): ',re.search(r'data class AppSettings\((.*?)\n\)',prefs,re.S).group(1)))
for f,t in alltext.items():
    for k in set(re.findall(r'\bcur\??\.(\w+)',t)):
        if k not in fields and k not in ('allowedApps',): 
            if k not in fields: print(f'cur.{k} is not an AppSettings field ({f})'); bad+=1
print('static check:', 'OK' if not bad else f'{bad} problem(s)')
sys.exit(1 if bad else 0)
