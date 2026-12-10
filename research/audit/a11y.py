"""Summarise audit accessibility dumps (AuditScreens .tsv): small touch targets, actions without a spoken label,
headings and what TalkBack reads for glyphs. Usage: a11y.py research/local/audit/<label> [...]

A clickable node is labelled when it or a node inside it (deeper rows that follow it) has text or a description:
that is what TalkBack merges and reads. System windows (status bar, navigation bar) are skipped.
"""
import collections, glob, os, sys

GLYPHS = '★☆♡♥✓→✧'


def nodes(path):
    head, out, system = None, [], False
    for line in open(path, encoding='utf-8'):
        line = line.rstrip('\n')
        if head is None:
            head = line.split('\t'); continue
        if line.startswith('# window'):
            system = line.split()[2] != '1'  # TYPE_APPLICATION = 1; 2 = IME, 3 = system, 4 = a11y overlay
            continue
        if not system:
            out.append(dict(zip(head, line.split('\t'))))
    return out


for d in sys.argv[1:]:
    small, unlabeled, glyphs = collections.Counter(), collections.Counter(), collections.Counter()
    first, scenes, headings = {}, 0, 0
    for path in sorted(glob.glob(os.path.join(d, '*.tsv'))):
        scenes += 1
        scene = os.path.splitext(os.path.basename(path))[0]
        rows = nodes(path)
        for i, n in enumerate(rows):
            headings += n['heading'] == '1'
            own = n['text'] or n['description']
            for g in GLYPHS:
                if g in own: glyphs[f'«{own[:50]}»'] += 1; first.setdefault(f'«{own[:50]}»', scene)
            if n['clickable'] != '1': continue
            depth, label = int(n['depth']), own
            for m in rows[i + 1:]:
                if int(m['depth']) <= depth: break
                label = label or m['text'] or m['description']
            w, h, y = int(n['w_dp']), int(n['h_dp']), int(n['y_dp'])
            # Nodes cut by the screen edge report clipped bounds: skip those touching the top bar or 0-size.
            if (w < 48 or h < 48) and y > 30 and w > 0 and h > 0:
                key = f"«{label[:45]}» {w}×{h}"
                small[key] += 1; first.setdefault(key, scene)
            if not label:
                key = f"{n['class']} {w}×{h} at {n['x_dp']},{y}"
                unlabeled[key] += 1; first.setdefault(key, scene)
    print(f'== {d}: {scenes} scenes, heading nodes: {headings}')
    print('-- clickable targets under 48 dp (times seen, first scene)')
    for k, c in small.most_common(25): print(f'{c:4}  {k}  [{first[k]}]')
    print('-- clickable nodes without any spoken label')
    for k, c in unlabeled.most_common(15): print(f'{c:4}  {k}  [{first[k]}]')
    print('-- labels with symbol glyphs (TalkBack reads them aloud)')
    for k, c in glyphs.most_common(15): print(f'{c:4}  {k}  [{first[k]}]')
