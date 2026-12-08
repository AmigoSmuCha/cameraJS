"""Renders /tmp/stk_list.json (from stickers.py) with Chrome to PNGs + manifest + a contact sheet."""
import json, os, io, sys
from PIL import Image
from playwright.sync_api import sync_playwright

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import stickers as S

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'assets', 'stickers')
LONG = 768      # render size of the long side
KEEP = 640      # stored size of the long side

items = json.load(open('/tmp/stk_list.json'))
os.makedirs(OUT, exist_ok=True)
manifest = []
thumbs = []
with sync_playwright() as p:
    b = p.chromium.launch(executable_path='/usr/bin/google-chrome', args=['--no-sandbox'])
    page = b.new_page()
    for it in items:
        w, h = it['w'], it['h']
        scale = LONG / max(w, h)
        if it['pixel']:
            scale = max(1, int(scale))       # whole pixels for pixel art
        pw, ph = int(round(w * scale)), int(round(h * scale))
        pad = int(30 * scale)
        svg = ('<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="%s %s %s %s" %s>'
               '<defs>%s</defs>%s</svg>') % (pw + 2 * pad, ph + 2 * pad, -30, -30, w + 60, h + 60,
                                            'shape-rendering="crispEdges"' if it['pixel'] else '', S.DEFS, it['body'])
        page.set_viewport_size({'width': pw + 2 * pad, 'height': ph + 2 * pad})
        page.set_content('<html><body style="margin:0;background:transparent">%s</body></html>' % svg)
        page.wait_for_timeout(30)
        png = page.screenshot(omit_background=True, clip={'x': 0, 'y': 0, 'width': pw + 2 * pad, 'height': ph + 2 * pad})
        im = Image.open(io.BytesIO(png)).convert('RGBA')
        bbox = im.getchannel('A').point(lambda a: 255 if a > 6 else 0).getbbox()
        if bbox:
            m = 4
            im = im.crop((max(0, bbox[0] - m), max(0, bbox[1] - m), min(im.width, bbox[2] + m), min(im.height, bbox[3] + m)))
        if max(im.size) > KEEP and not it['pixel']:
            k = KEEP / max(im.size)
            im = im.resize((round(im.width * k), round(im.height * k)), Image.LANCZOS)
        d = os.path.join(OUT, it['set'])
        os.makedirs(d, exist_ok=True)
        im.save(os.path.join(d, it['name'] + '.png'), optimize=True)
        manifest.append('%s|%s|%s|%d|%s|%d' % (it['set'], it['name'], it['cls'], it['rot'], it['alpha'], 1 if it['pixel'] else 0))
        thumbs.append((it['set'], it['name'], im))
    b.close()

open(os.path.join(OUT, 'stickers.txt'), 'w').write('\n'.join(manifest) + '\n')

# contact sheet: one row per set, on a split grey ground so white and black stickers both read
cell = 170
sets = []
for s, n, im in thumbs:
    if not sets or sets[-1][0] != s:
        sets.append((s, []))
    sets[-1][1].append((n, im))
cols = max(len(v) for _, v in sets)
sheet = Image.new('RGBA', (cols * cell + 20, len(sets) * cell + 20), (60, 60, 66, 255))
for r, (s, lst) in enumerate(sets):
    for c, (n, im) in enumerate(lst):
        x0, y0 = 10 + c * cell, 10 + r * cell
        bg = Image.new('RGBA', (cell - 10, cell - 10), (150, 140, 160, 255) if (r + c) % 2 else (95, 90, 105, 255))
        t = im.copy()
        t.thumbnail((cell - 24, cell - 24))
        bg.alpha_composite(t, ((bg.width - t.width) // 2, (bg.height - t.height) // 2))
        sheet.alpha_composite(bg, (x0, y0))
sheet.convert('RGB').save('/tmp/stk_sheet.png')
total = sum(os.path.getsize(os.path.join(dp, fn)) for dp, _, fs in os.walk(OUT) for fn in fs)
print(len(manifest), 'stickers,', round(total / 1024), 'KB')
