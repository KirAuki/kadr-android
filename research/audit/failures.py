"""Print failing AuditScreens tests from the last connected run (first lines of each failure)."""
import glob, html, re
for f in glob.glob('app/build/outputs/androidTest-results/connected/debug/*.xml'):
    t = open(f, encoding='utf-8').read()
    for m in re.finditer(r'<testcase name="(\w+)".*?(?:<failure[^>]*>(.*?)</failure>|/>)', t, re.S):
        if m.group(2):
            text = html.unescape(m.group(2))
            lines = [l for l in text.splitlines() if 'AuditScreens' in l or not l.startswith('\tat ')][:6]
            print(m.group(1), '\n  '.join(lines)[:700].encode('ascii', 'backslashreplace').decode()); print('---')
