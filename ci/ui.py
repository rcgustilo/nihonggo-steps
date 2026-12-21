import subprocess,re,time,random,csv,os,sys,html
import xml.etree.ElementTree as ET
PK='ph.nihongo.steps'; random.seed(3); os.makedirs('ci/out',exist_ok=True)
log=open('ci/out/log.txt','w')
def P(*a):
    print(*a,flush=True); print(*a,file=log,flush=True)
def sh(c,**k): return subprocess.run(c,shell=True,capture_output=True,text=True,**k).stdout
def nodes():
    for _ in range(6):
        sh('adb shell uiautomator dump /sdcard/u.xml'); x=sh('adb exec-out cat /sdcard/u.xml')
        try:
            r=[]
            for n in ET.fromstring(x).iter('node'):
                m=list(map(int,re.findall(r'\d+',n.get('bounds'))))
                r.append((n.get('text') or n.get('content-desc'),((m[0]+m[2])//2,(m[1]+m[3])//2),n.get('class'),n.get('clickable')))
            return r
        except Exception: time.sleep(1)
    return []
def shot(n): sh(f'adb exec-out screencap -p > ci/out/{n}.png')
def tap(sub,ns=None,exact=False):
    for t,p,c,k in (ns or nodes()):
        if (t==sub if exact else sub.lower() in t.lower()): sh(f'adb shell input tap {p[0]} {p[1]}'); time.sleep(1.2); return True
    P('NOT FOUND',sub,[n[0] for n in nodes() if n[0]]); return False
def menu(item):
    if not tap('More options'): return False
    return tap(item)
rows=[l.rstrip('\n').split('\t') for l in open('app/src/main/assets/sessions.tsv',encoding='utf-8')]
def label(r): return r[2]+(f'  ({r[3]})' if r[3] else '')
def practice(tag,wrong=0.15):
    n=0; kinds={}
    while n<170:
        ns=nodes(); T=[x[0] for x in ns if x[0]]
        if any('Finish lesson' in t or t=='Close' for t in T): P(tag,'END',n,'questions',kinds,T); shot(tag+'_end'); tap('Finish lesson',ns) if 'Finish lesson ✓' in T else tap('Close',ns); return
        if any(t=='Next ▸' for t in T): tap('Next ▸',ns); continue
        pr=[t for t in T if t.endswith('?') and ('mean' in t or 'one' in t or 'read' in t) or t.startswith('Say this') or t.startswith('Which')]
        if not pr:
            time.sleep(.5); n+=10; P('no prompt',T); continue
        kind=pr[0]
        if kind not in kinds: shot(f'{tag}_q{len(kinds)}'); P(tag,kind,T)
        kinds[kind]=kinds.get(kind,0)+1; n+=1
        if kind.startswith('Say this'):
            tap('Show the answer',ns); 
            if kinds[kind]==1: shot(tag+'_recall')
            tap('I forgot' if random.random()<wrong else 'I knew it'); time.sleep(.6); continue
        opts=[x for x in ns if x[2]=='android.widget.Button' and x[0] and 'listen' not in x[0].lower()]
        if not 2<=len(opts)<=4: P('BAD OPTIONS',T)
        i=T.index(kind); q=T[i+1] if i+1<len(T) else ''
        good=None
        for o in opts:
            for r in rows:
                if (q==r[2] and o[0] in(r[5],r[4])) or (q in(r[5],r[4]) and o[0]==label(r)): good=o
        c=good if good and random.random()>wrong else random.choice(opts)
        sh(f'adb shell input tap {c[1][0]} {c[1][1]}'); 
        if n==2: time.sleep(.4); shot(tag+'_answered')
        time.sleep(1.4)
    P(tag,'TOO LONG')
def crash():
    x=sh('adb logcat -d -b crash'); P('CRASH LOG:',x[-3000:] if PK in x else 'none')
def prefs(f): return sh(f'adb shell run-as {PK} cat shared_prefs/{f}.xml')
sh('adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0')
P(sh('adb install -r app/build/outputs/apk/debug/app-debug.apk'))
def start(): sh(f'adb shell am start -W -n {PK}/.MainActivity'); time.sleep(4); 
def later():
    ns=nodes()
    if any(x[0].lower()=='later' for x in ns): P('no JP voice dialog shown'); tap('later',ns,True)
def opt(): return [x[0] for x in nodes() if x[2]=='android.widget.Button' and 'listen' not in x[0].lower()][0]
# 1 fresh
start(); later(); shot('1_fresh'); P([x[0] for x in nodes() if x[0]])
tap('Practice ▸'); tap(opt()); tap('Navigate up'); shot('A_leave'); P([x[0] for x in nodes() if x[0]]); tap('Keep going')
# 2 old version's progress with 100 sessions done
sh(f'adb shell am force-stop {PK}; adb shell run-as {PK} rm -r shared_prefs')
open('p.xml','w').write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n<string name=\"done\">"+'1'*100+'0'*900+"</string>\n<int name=\"current\" value=\"101\" />\n<int name=\"streak\" value=\"4\" />\n<int name=\"best\" value=\"9\" />\n<string name=\"lastDay\">2026-01-01</string>\n</map>")
sh('adb push p.xml /data/local/tmp/p.xml; adb shell chmod 644 /data/local/tmp/p.xml')
sh(f'adb shell run-as {PK} mkdir shared_prefs; adb shell run-as {PK} cp /data/local/tmp/p.xml shared_prefs/progress.xml')
start(); later(); shot('2_migrated'); P([x[0] for x in nodes() if x[0]][:8])
P('srs entries',prefs('srs').count('\n'))
menu('Finish without practice'); time.sleep(1); shot('B_skip')
tap('Stay here'); before=(prefs('srs'),re.search('name="done">(.*?)<',prefs('progress')).group(1))
# 3 backup, wipe, restore
menu('Save progress'); time.sleep(3); shot('3_save'); tap('save',exact=False) ; time.sleep(3); P('files',sh('adb shell ls -l /sdcard/Download /sdcard/Documents'))
sh(f'adb shell am force-stop {PK}; adb shell run-as {PK} rm -r shared_prefs'); start(); later()
menu('Load progress'); time.sleep(3); shot('3_load'); P([x[0] for x in nodes() if x[0]]); tap([x[0] for x in nodes() if x[0].startswith('nihongo-steps-')][0],exact=True); time.sleep(3); shot('3_confirm'); P([x[0] for x in nodes() if x[0]]); tap('Load',exact=True) or tap('LOAD',exact=True); time.sleep(2)
after=(prefs('srs'),re.search('name="done">(.*?)<',prefs('progress') or 'name="done"><'))
P('restore same words:',after[0]==before[0],'same done:',bool(after[1]) and after[1].group(1)==before[1]); shot('3_restored')
# 4 mark up to
sh(f'adb shell am force-stop {PK}; adb shell run-as {PK} rm -r shared_prefs'); start(); later()
menu('I already finished'); sh('adb shell input text 12'); time.sleep(1); shot('4_dialog'); tap('OK',exact=True); shot('4_marked'); P([x[0] for x in nodes() if x[0]][:6])
menu('Review old words'); time.sleep(1); shot('4_review_only'); P([x[0] for x in nodes() if x[0]]); tap('Close')
tap('Practice ▸'); practice('B_migrated'); time.sleep(1); shot('B_dialog'); P([x[0] for x in nodes() if x[0]])

tap('Stay here'); crash(); P('SCRIPT DONE')
