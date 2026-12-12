"""Before/after sheet of one screen: before_after.py OUT.jpg BEFORE_DIR AFTER_DIR 'scene,scene' 'scene,scene' [...]
Each pair of DIR arguments is one font scale: a row of «до» scenes over a row of «после» scenes, each labelled."""
import os, sys
from PIL import Image, ImageDraw, ImageFont

out, before_scenes, after_scenes, dirs = sys.argv[1], sys.argv[2].split(','), sys.argv[3].split(','), sys.argv[4:]
width, pad, label = 280, 14, 28
try: font = ImageFont.truetype('arial.ttf', 20)
except OSError: font = ImageFont.load_default()

rows = []
for before, after in zip(dirs[::2], dirs[1::2]):
    for title, d, scenes in (('до', before, before_scenes), ('после', after, after_scenes)):
        ims = []
        for s in scenes:
            im = Image.open(os.path.join(d, s + '.png')).convert('RGB')
            ims.append((s, im.resize((width, round(im.height * width / im.width)), Image.LANCZOS)))
        rows.append((f'{title} · {os.path.basename(d)}', ims))

cols = max(len(ims) for _, ims in rows)
row_h = [label + max(im.height for _, im in ims) + label for _, ims in rows]
sheet = Image.new('RGB', (pad + cols * (width + pad), pad + sum(h + pad for h in row_h)), (12, 9, 8))
draw = ImageDraw.Draw(sheet)
y = pad
for (title, ims), h in zip(rows, row_h):
    draw.text((pad, y), title, fill=(255, 122, 136), font=font)
    for i, (scene, im) in enumerate(ims):
        x = pad + i * (width + pad)
        sheet.paste(im, (x, y + label))
        draw.text((x, y + label + im.height + 4), scene, fill=(194, 175, 184), font=font)
    y += h + pad
sheet.save(out, quality=74)
print(out, sheet.size)
