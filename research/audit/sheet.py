"""Contact sheet of audit screenshots: sheet.py OUT.png HEIGHT DIR/scene.png [DIR/scene.png ...]"""
import os, sys
from PIL import Image, ImageDraw, ImageFont

out, height, paths = sys.argv[1], int(sys.argv[2]), sys.argv[3:]
shots = []
for p in paths:
    im = Image.open(p).convert('RGB')
    im = im.resize((round(im.width * height / im.height), height), Image.LANCZOS)
    shots.append((os.path.basename(os.path.dirname(p)) + '/' + os.path.splitext(os.path.basename(p))[0], im))
pad, label = 12, 28
sheet = Image.new('RGB', (sum(im.width for _, im in shots) + pad * (len(shots) + 1), height + label + pad * 2), (255, 255, 255))
draw = ImageDraw.Draw(sheet)
try: font = ImageFont.truetype('arial.ttf', 20)
except OSError: font = ImageFont.load_default()
x = pad
for name, im in shots:
    draw.text((x, pad // 2), name, fill=(0, 0, 0), font=font)
    sheet.paste(im, (x, label + pad)); x += im.width + pad
sheet.save(out, quality=80) if out.lower().endswith('.jpg') else sheet.save(out)
