"""Size of each candidate font in the APK: full variable, subset to Latin + Cyrillic, static weights cut from it.

Usage: font_size.py <folder with Onest[wght].ttf, Manrope[wght].ttf, Literata[opsz,wght].ttf>
Needs fonttools and brotli. Sizes are KB raw / deflated (an APK stores fonts deflated)."""
import io, sys, zlib
from fontTools.ttLib import TTFont
from fontTools import subset
from fontTools.varLib import instancer
UNI = 'U+0020-007E,U+00A0-00FF,U+0401,U+0410-044F,U+0451,U+2010-2026,U+00AB,U+00BB,U+2116,U+20BD,U+2190-2193,U+2605,U+2606'
def size(font):
    b = io.BytesIO(); font.save(b); raw = b.getvalue()
    return len(raw), len(zlib.compress(raw, 9))  # an APK stores fonts deflated
def sub(path):
    f = TTFont(path)
    opts = subset.Options(); opts.layout_features = ['kern', 'liga', 'calt', 'locl', 'tnum', 'lnum']; opts.name_IDs = ['*']
    s = subset.Subsetter(opts); s.populate(unicodes=subset.parse_unicodes(UNI)); s.subset(f); return f
import os
os.chdir(sys.argv[1] if len(sys.argv) > 1 else ".")
for path, weights, extra in [('Onest[wght].ttf', [400, 600], {}), ('Manrope[wght].ttf', [500, 800], {}), ('Literata[opsz,wght].ttf', [700], {'opsz': 24})]:
    full = TTFont(path); print(path, 'full', [round(x / 1024) for x in size(full)], 'KB raw/deflated')
    s = sub(path); print('   subset variable', [round(x / 1024) for x in size(s)])
    for w in weights:
        loc = dict(wght=w, **extra)
        st = instancer.instantiateVariableFont(sub(path), loc)
        print(f'   static {loc}', [round(x / 1024) for x in size(st)])
