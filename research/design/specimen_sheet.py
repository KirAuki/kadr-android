"""Design-system specimens on one dark sheet, packed into columns:
specimen_sheet.py OUT.png COLUMNS DIR [DIR ...]  — every DIR/*.png in name order; one DIR per font scale gives
side-by-side columns when COLUMNS equals the number of DIRs."""
import glob, os, sys
from PIL import Image, ImageDraw, ImageFont

out, columns, dirs = sys.argv[1], int(sys.argv[2]), sys.argv[3:]
pad, label, width = 24, 34, 720
try: font = ImageFont.truetype('arial.ttf', 22)
except OSError: font = ImageFont.load_default()

shots = []
for d in dirs:
    for p in sorted(glob.glob(os.path.join(d, '*.png'))):
        im = Image.open(p).convert('RGB')
        im = im.resize((width, round(im.height * width / im.width)), Image.LANCZOS)
        shots.append((os.path.basename(d) + ' / ' + os.path.splitext(os.path.basename(p))[0], im))

# One DIR per column when they match; otherwise fill the shortest column first.
cols = [[] for _ in range(columns)]
heights = [0] * columns
names = [os.path.basename(d) for d in dirs]
for name, im in shots:
    c = names.index(name.split(' / ')[0]) if len(dirs) == columns else heights.index(min(heights))
    cols[c].append((name, im)); heights[c] += im.height + label + pad

sheet = Image.new('RGB', (columns * (width + pad) + pad, max(heights) + pad), (12, 9, 8))
draw = ImageDraw.Draw(sheet)
for c, col in enumerate(cols):
    x, y = pad + c * (width + pad), pad
    for name, im in col:
        draw.text((x, y), name, fill=(191, 175, 165), font=font)
        sheet.paste(im, (x, y + label)); y += im.height + label + pad
sheet.save(out, quality=85) if out.lower().endswith(".jpg") else sheet.save(out)
print(out, sheet.size)
