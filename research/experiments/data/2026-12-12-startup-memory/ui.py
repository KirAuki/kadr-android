"""tap TEXT | dump : drive the emulator UI by visible text or content-desc via uiautomator."""
import os,re,subprocess,sys,time
ADB=os.path.join(os.environ['LOCALAPPDATA'],'Android/Sdk/platform-tools/adb.exe')
def sh(*a): return subprocess.run([ADB,'shell',*a],capture_output=True,text=True,encoding='utf-8').stdout
def nodes():
    sh('uiautomator','dump','/sdcard/ui.xml')
    x=subprocess.run([ADB,'exec-out','cat','/sdcard/ui.xml'],capture_output=True).stdout.decode('utf-8')
    for m in re.finditer(r'<node [^>]*>',x):
        n=m.group(0)
        g=lambda k:(re.search(k+r'="([^"]*)"',n) or [None,''])[1]
        b=list(map(int,re.findall(r'\d+',g('bounds'))))
        yield g('text'),g('content-desc'),b
def tap(label):
    for _ in range(10):
        for text,desc,b in nodes():
            if label in (text,desc) or (label.startswith('~') and label[1:] in text+desc):
                x,y=(b[0]+b[2])//2,(b[1]+b[3])//2; sh('input','tap',str(x),str(y)); print('tap',label,x,y); return
        time.sleep(1)
    sys.exit('not found: '+label)
if sys.argv[1]=='dump':
    for t,d,b in nodes():
        if t or d: print(repr(t),repr(d),b)
else:
    for l in sys.argv[2:]: tap(l); time.sleep(1.5)
