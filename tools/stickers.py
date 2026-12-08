"""
Run: python3 tools/stickers.py && python3 tools/render_stickers.py (needs Chrome + Playwright)

cameraJS y2k stickers: original designs, drawn here as SVG and rendered by
Chrome to transparent PNGs in app/assets/stickers/<set>/<name>.png, with a
manifest (stickers.txt: set|name|class|rotation|alpha|pixel).

class: S small icon, W wide, T tall, X the seam (full height, on the split)
"""
import math, random, os, sys, html

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from glyphs import load

HERE = os.path.dirname(os.path.abspath(__file__))
G, TH = load(os.path.join(HERE, '..', 'app', 'src', 'com', 'camerajs', 'BlockFont.java'))
STK = []


def add(st, name, cls, rot, w, h, body, alpha=1.0, pixel=False):
    STK.append(dict(set=st, name=name, cls=cls, rot=rot, alpha=alpha, w=w, h=h, body=body, pixel=pixel))


DEFS = """
<linearGradient id="chrome" x1="0" y1="0" x2="0.25" y2="1">
 <stop offset="0" stop-color="#fbfbfd"/><stop offset="0.28" stop-color="#a7acb4"/>
 <stop offset="0.46" stop-color="#ffffff"/><stop offset="0.56" stop-color="#454a52"/>
 <stop offset="0.76" stop-color="#d2d6dc"/><stop offset="1" stop-color="#7a808a"/></linearGradient>
<linearGradient id="holo" x1="0" y1="0" x2="1" y2="1">
 <stop offset="0" stop-color="#ffc4ec"/><stop offset="0.3" stop-color="#d4c2ff"/>
 <stop offset="0.55" stop-color="#b3ecff"/><stop offset="0.8" stop-color="#c8ffe0"/>
 <stop offset="1" stop-color="#ffd6f0"/></linearGradient>
<linearGradient id="gloss" x1="0" y1="0" x2="0" y2="1">
 <stop offset="0" stop-color="#ffffff" stop-opacity="0.95"/><stop offset="1" stop-color="#ffffff" stop-opacity="0"/></linearGradient>
<radialGradient id="pearl" cx="0.38" cy="0.35" r="0.7">
 <stop offset="0" stop-color="#ffffff"/><stop offset="0.6" stop-color="#ebe6e1"/><stop offset="1" stop-color="#b9b0a8"/></radialGradient>
<radialGradient id="orb" cx="0.45" cy="0.4" r="0.65">
 <stop offset="0" stop-color="#d4f8ff"/><stop offset="0.45" stop-color="#36b7ea"/><stop offset="1" stop-color="#0a4f8f"/></radialGradient>
<radialGradient id="bubble" cx="0.5" cy="0.5" r="0.5">
 <stop offset="0" stop-color="#bfe9ff" stop-opacity="0.04"/><stop offset="0.75" stop-color="#9fdcff" stop-opacity="0.18"/>
 <stop offset="1" stop-color="#7fd0ff" stop-opacity="0.7"/></radialGradient>
<filter id="b3" x="-60%" y="-60%" width="220%" height="220%"><feGaussianBlur stdDeviation="3"/></filter>
<filter id="b6" x="-60%" y="-60%" width="220%" height="220%"><feGaussianBlur stdDeviation="6"/></filter>
<filter id="b10" x="-60%" y="-60%" width="220%" height="220%"><feGaussianBlur stdDeviation="10"/></filter>
<filter id="shadow" x="-30%" y="-30%" width="160%" height="160%"><feDropShadow dx="0" dy="3" stdDeviation="3" flood-color="#000" flood-opacity="0.4"/></filter>
"""


def f(v):
    return ('%.2f' % v).rstrip('0').rstrip('.')


def poly(pts):
    return 'M' + ' L'.join(f(x) + ',' + f(y) for x, y in pts) + ' Z'


def star(cx, cy, ro, ri, n=5, rot=-90):
    pts = []
    for i in range(n * 2):
        r = ro if i % 2 == 0 else ri
        a = math.radians(rot + i * 180 / n)
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return poly(pts)


def sparkle(cx, cy, r, w, rot=0):
    """a four-point star with curved sides; w = how fat its waist is"""
    pts = []
    for i in range(4):
        a = math.radians(rot + i * 90 - 90)
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    c = []
    for i in range(4):
        a = math.radians(rot + i * 90 - 45)
        c.append((cx + w * math.cos(a), cy + w * math.sin(a)))
    d = 'M%s,%s' % (f(pts[0][0]), f(pts[0][1]))
    for i in range(4):
        p = pts[(i + 1) % 4]
        d += ' Q%s,%s %s,%s' % (f(c[i][0]), f(c[i][1]), f(p[0]), f(p[1]))
    return d + ' Z'


def heart(cx, cy, s):
    pts = []
    for i in range(80):
        t = i / 80 * 2 * math.pi
        x = 16 * math.sin(t) ** 3
        y = -(13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t))
        pts.append((cx + x * s, cy + y * s))
    return poly(pts)


def heart_pts(cx, cy, s, n):
    out = []
    for i in range(n):
        t = i / n * 2 * math.pi
        x = 16 * math.sin(t) ** 3
        y = -(13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t))
        dx = 48 * math.sin(t) ** 2 * math.cos(t)
        dy = 13 * math.sin(t) - 10 * math.sin(2 * t) - 6 * math.sin(3 * t) - 4 * math.sin(4 * t)
        out.append((cx + x * s, cy + y * s, dx, dy))
    return out


def smooth_closed(pts):
    """Catmull-Rom through the points, closed, as cubic Beziers"""
    n = len(pts)
    d = 'M%s,%s' % (f(pts[0][0]), f(pts[0][1]))
    for i in range(n):
        p0, p1, p2, p3 = pts[(i - 1) % n], pts[i], pts[(i + 1) % n], pts[(i + 2) % n]
        c1 = (p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6)
        c2 = (p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6)
        d += ' C%s,%s %s,%s %s,%s' % (f(c1[0]), f(c1[1]), f(c2[0]), f(c2[1]), f(p2[0]), f(p2[1]))
    return d + ' Z'


def smooth_open(pts):
    n = len(pts)
    d = 'M%s,%s' % (f(pts[0][0]), f(pts[0][1]))
    for i in range(n - 1):
        p0, p1, p2, p3 = pts[max(0, i - 1)], pts[i], pts[i + 1], pts[min(n - 1, i + 2)]
        c1 = (p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6)
        c2 = (p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6)
        d += ' C%s,%s %s,%s %s,%s' % (f(c1[0]), f(c1[1]), f(c2[0]), f(c2[1]), f(p2[0]), f(p2[1]))
    return d


def outlined_text(x, y, s, size, fill, stroke, sw, family="DejaVu Sans", weight="bold", anchor="middle",
                  style="normal", extra=""):
    s = html.escape(s)
    return ('<text x="%s" y="%s" font-family="%s" font-weight="%s" font-style="%s" font-size="%s" '
            'text-anchor="%s" fill="%s" stroke="%s" stroke-width="%s" stroke-linejoin="round" '
            'paint-order="stroke" %s>%s</text>') % (f(x), f(y), family, weight, style, f(size), anchor, fill,
                                                   stroke, f(sw), extra, s)


def pixgrid(rows, pal, px, ox=0, oy=0):
    out = []
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch in pal:
                out.append('<rect x="%s" y="%s" width="%s" height="%s" fill="%s"/>' % (
                    f(ox + x * px), f(oy + y * px), f(px), f(px), pal[ch]))
    return ''.join(out)


def blocks(s, ox, oy, b, color, table=G, gap=1):
    out, x = [], ox
    for ch in s:
        g = table.get(ch) or table.get(ch.lower()) or table.get(ch.upper())
        if ch == ' ' or g is None:
            x += 3 * b
            continue
        for ry, row in enumerate(g):
            for rx, c in enumerate(row):
                if c != ' ':
                    out.append('<rect x="%s" y="%s" width="%s" height="%s" fill="%s"/>' % (
                        f(x + rx * b), f(oy + ry * b), f(b), f(b), color))
        x += (len(g[0]) + gap) * b
    return ''.join(out), x - ox - gap * b


# ====================================================================== y2k
def y2k():
    add('y2k', 'sparkle', 'S', 20, 200, 200,
        '<path d="%s" fill="#ff9ad5" filter="url(#b10)" opacity="0.9"/>' % sparkle(100, 100, 86, 12)
        + '<path d="%s" fill="url(#holo)" stroke="#fff" stroke-width="3" stroke-linejoin="round"/>' % sparkle(100, 100, 86, 12)
        + '<path d="%s" fill="#fff"/>' % sparkle(100, 100, 30, 5)
        + '<path d="%s" fill="#fff" filter="url(#b3)"/>' % sparkle(160, 42, 18, 3)
        + '<path d="%s" fill="#fff"/>' % sparkle(160, 42, 18, 3))
    wing_u = 'M100,96 C128,40 186,26 182,78 C178,110 140,114 102,104 Z'
    wing_l = 'M100,108 C140,112 168,146 146,170 C126,190 106,152 100,116 Z'
    wings = ''.join('<g transform="%s"><path d="%s" fill="url(#holo)" stroke="#fff" stroke-width="3.5"/>'
                    '<path d="%s" fill="none" stroke="#b58cff" stroke-width="1.5" opacity="0.6" transform="translate(4,2) scale(0.96)"/></g>'
                    % (t, p, p) for t in ('', 'translate(200,0) scale(-1,1)') for p in (wing_u, wing_l))
    add('y2k', 'butterfly', 'S', 25, 200, 200,
        '<g filter="url(#b6)" opacity="0.7"><path d="%s" fill="#fff"/><path d="%s" fill="#fff"/>'
        '<path d="%s" fill="#fff" transform="translate(200,0) scale(-1,1)"/><path d="%s" fill="#fff" transform="translate(200,0) scale(-1,1)"/></g>'
        % (wing_u, wing_l, wing_u, wing_l)
        + wings
        + '<ellipse cx="100" cy="108" rx="5" ry="30" fill="#6d5a92" stroke="#fff" stroke-width="2"/>'
        + '<path d="M98,80 C92,60 84,52 76,48 M102,80 C108,60 116,52 124,48" stroke="#6d5a92" stroke-width="2.5" fill="none" stroke-linecap="round"/>'
        + '<circle cx="76" cy="48" r="4" fill="#ff9ad5"/><circle cx="124" cy="48" r="4" fill="#ff9ad5"/>')
    add('y2k', 'chrome_heart', 'S', 15, 200, 190,
        '<path d="%s" fill="#fff" filter="url(#b6)" opacity="0.6"/>' % heart(100, 98, 5.2)
        + '<path d="%s" fill="url(#chrome)" stroke="#2b2e33" stroke-width="2.5"/>' % heart(100, 98, 5.2)
        + '<ellipse cx="68" cy="66" rx="16" ry="9" fill="#fff" opacity="0.85" transform="rotate(-35 68 66)"/>'
        + '<path d="%s" fill="#fff"/>' % sparkle(146, 60, 14, 2.5))
    chain = ''
    for (x, y, r) in ((52, 118, 36), (124, 78, 27), (184, 42, 19)):
        chain += '<path d="%s" fill="none" stroke="#2a1830" stroke-width="9" stroke-linejoin="round"/>' % star(x, y, r, r * 0.45)
        chain += '<path d="%s" fill="none" stroke="#fff" stroke-width="4" stroke-linejoin="round"/>' % star(x, y, r, r * 0.45)
    trail = smooth_open([(20, 150), (60, 150), (98, 112), (150, 92), (176, 64)])
    add('y2k', 'star_chain', 'W', 15, 230, 170,
        '<path d="%s" fill="none" stroke="#2a1830" stroke-width="7" stroke-linecap="round"/>' % trail
        + '<path d="%s" fill="none" stroke="#fff" stroke-width="3" stroke-linecap="round" stroke-dasharray="10 8"/>' % trail
        + chain)
    for name, word, fill, edge in (('xoxo', 'xoxo', 'url(#holo)', '#ff4fb8'), ('angel', 'angel', 'url(#chrome)', '#24272c'),
                                   ('luv', 'luv u', 'url(#holo)', '#8a5cff')):
        add('y2k', 'word_' + name, 'W', 12, 340, 130,
            outlined_text(170, 92, word, 84, 'none', '#ffffff', 26)
            + outlined_text(170, 92, word, 84, fill, edge, 10))
    sectors = ''
    cols = ['#ffc4ec', '#ffe9b3', '#c8ffe0', '#b3ecff', '#d4c2ff', '#ffc4ec', '#fff3b3', '#b3fff0', '#c2d4ff', '#ffd1e8']
    for i in range(10):
        a0, a1 = math.radians(i * 36), math.radians(i * 36 + 36)
        sectors += '<path d="M100,100 L%s,%s A92,92 0 0 1 %s,%s Z" fill="%s"/>' % (
            f(100 + 92 * math.cos(a0)), f(100 + 92 * math.sin(a0)), f(100 + 92 * math.cos(a1)), f(100 + 92 * math.sin(a1)), cols[i])
    add('y2k', 'cd', 'S', 0, 200, 200,
        '<defs><clipPath id="ring"><path d="M100,8 A92,92 0 1 1 99.99,8 Z M100,82 A18,18 0 1 0 100.01,82 Z" clip-rule="evenodd"/></clipPath>'
        '<radialGradient id="cdsheen" cx="0.5" cy="0.5" r="0.5"><stop offset="0.2" stop-color="#fff" stop-opacity="0.8"/>'
        '<stop offset="0.6" stop-color="#fff" stop-opacity="0"/><stop offset="1" stop-color="#fff" stop-opacity="0.35"/></radialGradient></defs>'
        '<g clip-path="url(#ring)">' + sectors + '<circle cx="100" cy="100" r="92" fill="url(#cdsheen)"/>'
        '<path d="M100,100 L190,70 A92,92 0 0 1 192,110 Z" fill="#fff" opacity="0.55"/>'
        '<path d="M100,100 L10,130 A92,92 0 0 1 8,90 Z" fill="#fff" opacity="0.45"/></g>'
        '<circle cx="100" cy="100" r="92" fill="none" stroke="#c9ccd3" stroke-width="3"/>'
        '<circle cx="100" cy="100" r="30" fill="none" stroke="#e8e8ee" stroke-width="10" opacity="0.8"/>'
        '<circle cx="100" cy="100" r="18" fill="none" stroke="#a9adb5" stroke-width="2"/>')
    keys = ''.join('<rect x="%s" y="%s" width="16" height="9" rx="3" fill="#e9ecf1" stroke="#7a808a" stroke-width="1"/>'
                   % (f(70 + c * 22), f(134 + r * 14)) for r in range(4) for c in range(3))
    add('y2k', 'flip_phone', 'S', 20, 200, 220,
        '<rect x="62" y="14" width="76" height="100" rx="16" fill="url(#chrome)" stroke="#2b2e33" stroke-width="2.5"/>'
        '<rect x="74" y="28" width="52" height="64" rx="6" fill="#1e3a5c"/>'
        '<rect x="78" y="32" width="44" height="56" rx="4" fill="#8fe3ff"/>'
        '<path d="%s" fill="#ff6fc8"/>' % heart(100, 62, 0.9)
        + '<rect x="62" y="116" width="76" height="98" rx="16" fill="url(#chrome)" stroke="#2b2e33" stroke-width="2.5"/>'
        + keys + '<rect x="84" y="120" width="32" height="8" rx="4" fill="#7a808a"/>'
        '<rect x="122" y="2" width="8" height="18" rx="4" fill="#7a808a"/>')


# ====================================================================== pixel
def pixel():
    W = {'#': '#111111', 'w': '#ffffff', 'g': '#9a9a9a'}
    arrow = ['#...........', '##..........', '#w#.........', '#ww#........', '#www#.......', '#wwww#......',
             '#wwwww#.....', '#wwwwww#....', '#wwwwwww#...', '#wwwwwwww#..', '#wwwwwwwww#.', '#wwwwww#####',
             '#www#ww#....', '#ww#.#ww#...', '#w#..#ww#...', '##....#ww#..', '#.....#ww#..', '.......##...']
    add('pixel', 'cursor', 'S', 0, 12 * 12, 18 * 12, pixgrid(arrow, W, 12), pixel=True)
    hand = ['.....##.........', '....#ww#........', '....#ww#........', '....#ww#........', '....#ww###......',
            '....#ww#ww###...', '....#ww#ww#ww##.', '.##.#ww#ww#ww#w#', '#ww##wwwwwwwwwww#', '#wwwwwwwwwwwwww#',
            '.#wwwwwwwwwwwww#', '.#wwwwwwwwwwwww#', '..#wwwwwwwwwwww#', '..#wwwwwwwwwww#.', '...#wwwwwwwwww#.',
            '....#wwwwwwww#..', '....##########..']
    add('pixel', 'hand', 'S', 0, 17 * 12, 17 * 12, pixgrid(hand, W, 12), pixel=True)
    for name, word in (('sleep', 'SLEEP'), ('brb', 'brb'), ('afk', 'afk'), ('lol', 'lol')):
        txt, tw = blocks(word, 0, 0, 6, '#111111')
        bw = tw + 48
        frame = ('<rect x="6" y="6" width="%s" height="54" fill="#fff"/>' % f(bw)
                 + '<rect x="6" y="0" width="%s" height="6" fill="#111"/><rect x="6" y="60" width="%s" height="6" fill="#111"/>' % (f(bw), f(bw))
                 + '<rect x="0" y="6" width="6" height="54" fill="#111"/><rect x="%s" y="6" width="6" height="54" fill="#111"/>' % f(bw + 6)
                 + '<rect x="24" y="66" width="18" height="6" fill="#111"/><rect x="24" y="66" width="12" height="6" fill="#fff"/>'
                 + '<rect x="24" y="72" width="12" height="6" fill="#111"/><rect x="24" y="66" width="6" height="12" fill="#111"/>'
                 + '<rect x="30" y="66" width="6" height="6" fill="#fff"/>')
        add('pixel', 'bubble_' + name, 'W', 0, bw + 12, 80, frame + '<g transform="translate(30,18)">' + txt + '</g>', pixel=True)
    heartp = ['.##...##.', '#rr#.#rr#', '#rwr#rrr#', '#rrrrrrr#', '.#rrrrr#.', '..#rrr#..', '...#r#...', '....#....']
    add('pixel', 'heart', 'S', 10, 9 * 16, 8 * 16, pixgrid(heartp, {'#': '#2b0a14', 'r': '#ff3b6b', 'w': '#ffd0dc'}, 16), pixel=True)
    q = ['..#####..', '.#wwwww#.', '#wwwwwww#', '#ww###ww#', '####.#ww#', '....#ww#.', '...#ww#..', '...#ww#..',
         '...####..', '...#ww#..', '...#ww#..', '...####..']
    add('pixel', 'question', 'S', 15, 10 * 14, 13 * 14,
        pixgrid(q, {'#': '#222', 'w': '#222'}, 14, 14, 14) + pixgrid(q, W, 14), pixel=True)
    starp = ['....#....', '...#y#...', '...#y#...', '####yy###', '#yyyyyyy#', '.#yyyyy#.', '..#yyy#..', '.#yy#yy#.', '#yy#.#yy#', '##.....##']
    add('pixel', 'star', 'S', 0, 9 * 16, 10 * 16, pixgrid(starp, {'#': '#3a2a00', 'y': '#ffe34a'}, 16), pixel=True)
    title, tw = blocks('error.exe', 0, 0, 3, '#ffffff', TH)
    msg, mw = blocks('oh no', 0, 0, 4, '#111111')
    ok, _ = blocks('ok', 0, 0, 3, '#111111')
    win = ('<rect x="0" y="0" width="300" height="160" fill="#c3c3c3"/>'
           '<rect x="0" y="0" width="300" height="4" fill="#fff"/><rect x="0" y="0" width="4" height="160" fill="#fff"/>'
           '<rect x="296" y="0" width="4" height="160" fill="#404040"/><rect x="0" y="156" width="300" height="4" fill="#404040"/>'
           '<rect x="8" y="8" width="284" height="30" fill="#1b2f8f"/><rect x="150" y="8" width="142" height="30" fill="#3a6fd8"/>'
           '<rect x="262" y="12" width="24" height="22" fill="#c3c3c3"/><rect x="262" y="12" width="24" height="3" fill="#fff"/>'
           + '<g transform="translate(266,15)">' + blocks('x', 0, 0, 3, '#111')[0] + '</g>'
           + '<g transform="translate(16,16)">' + title + '</g>'
           + '<path d="M44,62 L68,108 L20,108 Z" fill="#ffd400" stroke="#111" stroke-width="4" stroke-linejoin="miter"/>'
           + '<rect x="42" y="74" width="5" height="18" fill="#111"/><rect x="42" y="96" width="5" height="6" fill="#111"/>'
           + '<g transform="translate(90,70)">' + msg + '</g>'
           + '<rect x="114" y="120" width="72" height="28" fill="#c3c3c3"/><rect x="114" y="120" width="72" height="3" fill="#fff"/>'
           + '<rect x="114" y="120" width="3" height="28" fill="#fff"/><rect x="183" y="120" width="3" height="28" fill="#404040"/>'
           + '<rect x="114" y="145" width="72" height="3" fill="#404040"/>'
           + '<g transform="translate(138,127)">' + ok + '</g>')
    add('pixel', 'error_window', 'W', 0, 300, 160, win, pixel=True)
    load_t, lw = blocks('loading', 0, 0, 4, '#ffffff')
    cells = ''.join('<rect x="%d" y="46" width="18" height="22" fill="#7dff8a"/>' % (10 + i * 24) for i in range(7))
    add('pixel', 'loading', 'W', 0, 260, 80,
        '<rect x="0" y="40" width="260" height="34" fill="#111"/><rect x="4" y="44" width="252" height="26" fill="#2a2a2a"/>'
        + cells + '<g transform="translate(0,4)">' + blocks('loading...', 0, 0, 4, '#111111')[0] + '</g>'
        + '<g transform="translate(0,0)">' + blocks('loading...', 0, 0, 4, '#ffffff')[0] + '</g>', pixel=True)


# ====================================================================== draincore
def draincore():
    rnd = random.Random(7)
    lace = ['<rect x="18" y="0" width="84" height="1200" fill="#fff" opacity="0.12"/>']
    for y in range(0, 1200, 24):
        lace.append('<path d="M18,%d A12,12 0 0 0 18,%d" fill="none" stroke="#fff" stroke-width="3"/>' % (y, y + 24))
        lace.append('<path d="M102,%d A12,12 0 0 1 102,%d" fill="none" stroke="#fff" stroke-width="3"/>' % (y, y + 24))
        lace.append('<circle cx="8" cy="%d" r="2.5" fill="#fff"/><circle cx="112" cy="%d" r="2.5" fill="#fff"/>' % (y + 12, y + 12))
    for y in range(0, 1200, 100):
        lace.append('<circle cx="60" cy="%d" r="24" fill="none" stroke="#fff" stroke-width="3"/>' % (y + 50))
        lace.append('<circle cx="60" cy="%d" r="9" fill="#fff"/>' % (y + 50))
        for k in range(8):
            a = math.radians(k * 45)
            lace.append('<circle cx="%s" cy="%s" r="3.5" fill="#fff"/>' % (f(60 + 16 * math.cos(a)), f(y + 50 + 16 * math.sin(a))))
        lace.append('<path d="M60,%d L80,%d L60,%d L40,%d Z" fill="none" stroke="#fff" stroke-width="2.5"/>' % (y + 78, y + 100, y + 122, y + 100))
    for y in range(-60, 1260, 20):
        lace.append('<path d="M18,%d L102,%d M18,%d L102,%d" stroke="#fff" stroke-width="0.9" opacity="0.5"/>' % (y, y + 84, y + 84, y))
    lace.append('<line x1="18" y1="0" x2="18" y2="1200" stroke="#fff" stroke-width="2.5"/>'
                '<line x1="102" y1="0" x2="102" y2="1200" stroke="#fff" stroke-width="2.5"/>')
    add('draincore', 'lace_seam', 'X', 0, 120, 1200,
        '<defs><clipPath id="band"><rect x="0" y="0" width="120" height="1200"/></clipPath></defs><g clip-path="url(#band)">'
        + ''.join(lace) + '</g>', alpha=0.9)
    ch = ['<path d="M20,40 C60,10 180,10 220,40" fill="none" stroke="#fff" stroke-width="3"/>']
    for sx in (40, 200):
        ch.append('<path d="M%d,36 c-14,-18 -34,-6 -24,8 c8,10 20,2 14,-6" fill="none" stroke="#fff" stroke-width="2.5"/>' % sx)
    for i, x in enumerate(range(36, 220, 20)):
        n = 6 + (i * 5 % 7)
        for k in range(n):
            ch.append('<circle cx="%d" cy="%d" r="3" fill="#fff"/>' % (x, 44 + k * 14))
        ty = 44 + n * 14
        ch.append('<path d="M%d,%d C%d,%d %d,%d %d,%d C%d,%d %d,%d %d,%d Z" fill="#fff" opacity="0.9"/>'
                  % (x, ty - 4, x + 8, ty + 6, x + 6, ty + 16, x, ty + 20, x - 6, ty + 16, x - 8, ty + 6, x, ty - 4))
    for x in (70, 120, 170):
        ch.append('<path d="M%d,30 c-10,-22 20,-22 10,0" fill="none" stroke="#fff" stroke-width="2"/>' % x)
    add('draincore', 'chandelier', 'T', 0, 240, 200, '<g filter="url(#b3)" opacity="0.6">' + ''.join(ch) + '</g>' + ''.join(ch), alpha=0.9)
    lines = []
    y = 26
    while y < 210:
        x = 12 + rnd.random() * 10
        pts = []
        while x < 276:
            word = rnd.randint(2, 7)
            for _ in range(word):
                k = rnd.choice('nneeluuog')
                if k == 'n': pts += [(x, y), (x + 2, y - 7), (x + 5, y - 7), (x + 7, y)]
                elif k == 'e': pts += [(x, y), (x + 5, y - 6), (x + 2, y - 7), (x + 3, y - 2), (x + 7, y)]
                elif k == 'l': pts += [(x, y), (x + 5, y - 17), (x + 2, y - 18), (x + 3, y - 3), (x + 7, y)]
                elif k == 'u': pts += [(x, y - 6), (x + 2, y), (x + 5, y), (x + 7, y - 6)]
                elif k == 'o': pts += [(x, y - 5), (x + 3, y - 8), (x + 6, y - 4), (x + 3, y), (x + 1, y - 4), (x + 7, y - 6)]
                else: pts += [(x, y), (x + 3, y - 6), (x + 5, y), (x + 4, y + 9), (x + 1, y + 7), (x + 7, y)]
                x += 7 + rnd.random() * 2
            lines.append(smooth_open([(px + (y - py) * 0.3, py) for px, py in pts]))
            pts = []
            x += 9 + rnd.random() * 6
        y += 26
    add('draincore', 'handwriting', 'W', 8, 300, 220,
        ''.join('<path d="%s" fill="none" stroke="#fff" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"/>' % d
                for d in lines), alpha=0.75)
    bud = ('<ellipse cx="0" cy="0" rx="18" ry="22" fill="#f7f7f7" stroke="#9aa0a8" stroke-width="2"/>'
           '<ellipse cx="-5" cy="-6" rx="6" ry="8" fill="#fff"/>'
           '<rect x="-6" y="16" width="12" height="40" rx="6" fill="#f2f2f2" stroke="#9aa0a8" stroke-width="2"/>')
    cable = smooth_open([(70, 106), (74, 150), (96, 172), (120, 168), (106, 150), (92, 168), (110, 196), (130, 188),
                         (118, 172), (104, 196), (124, 224)])
    add('draincore', 'earbuds', 'S', 25, 200, 240,
        '<path d="%s" fill="none" stroke="#e8e8e8" stroke-width="4" stroke-linecap="round"/>' % cable
        + '<path d="M138,106 C140,140 128,156 110,170" fill="none" stroke="#e8e8e8" stroke-width="4" stroke-linecap="round"/>'
        + '<g transform="translate(70,50) rotate(-12)">%s</g><g transform="translate(138,50) rotate(14)">%s</g>' % (bud, bud)
        + '<rect x="116" y="222" width="16" height="16" rx="3" fill="#f2f2f2" stroke="#9aa0a8" stroke-width="2"/>')
    # one wing (the left), feathers from its root at (140, 90): long ones up and out, short ones down
    feathers = ''
    rx0, ry0 = 140, 92
    for layer, (scale, col) in enumerate(((1.0, '#efe9e1'), (0.78, '#f7f3ee'), (0.52, '#ffffff'))):
        n = 7 - layer
        for k in range(n):
            t = k / (n - 1)
            a = math.radians(196 + 52 * t)
            r = (126 - 60 * (1 - t) ** 1.4) * scale
            x2, y2 = rx0 + r * math.cos(a), ry0 + r * math.sin(a) + 30 * (1 - t) * scale
            mx, my = (rx0 + x2) / 2, (ry0 + y2) / 2
            nx, ny = -(y2 - ry0) / r * 9, (x2 - rx0) / r * 9
            feathers += ('<path d="M%s,%s Q%s,%s %s,%s Q%s,%s %s,%s Z" fill="%s" stroke="#a99f93" stroke-width="1.6"/>'
                         % (f(rx0), f(ry0), f(mx + nx), f(my + ny), f(x2), f(y2), f(mx - nx), f(my - ny), f(rx0), f(ry0), col))
    add('draincore', 'wings', 'W', 10, 300, 150,
        '<g filter="url(#b6)" opacity="0.55"><g>%s</g><g transform="translate(300,0) scale(-1,1)">%s</g></g>' % (feathers, feathers)
        + '<g>%s</g><g transform="translate(300,0) scale(-1,1)">%s</g>' % (feathers, feathers))
    thorns = ''
    for (x, y, dx, dy) in heart_pts(100, 100, 5, 22):
        l = math.hypot(dx, dy) or 1
        nx, ny = dy / l, -dx / l
        thorns += '<path d="M%s,%s L%s,%s L%s,%s Z" fill="#fff"/>' % (
            f(x - dx / l * 4), f(y - dy / l * 4), f(x + nx * 12), f(y + ny * 12), f(x + dx / l * 4), f(y + dy / l * 4))
    add('draincore', 'thorn_heart', 'S', 10, 200, 190,
        '<path d="%s" fill="none" stroke="#fff" stroke-width="4"/>' % heart(100, 100, 5) + thorns)
    trefoil = lambda x, y: ''.join('<circle cx="%s" cy="%s" r="9"/>' % (f(x + dx), f(y + dy)) for dx, dy in ((0, 0), (-9, 9), (9, 9)))
    crossg = ('<rect x="86" y="20" width="28" height="210" rx="4"/><rect x="30" y="76" width="140" height="28" rx="4"/>'
              + '<circle cx="100" cy="16" r="16"/><circle cx="100" cy="238" r="16"/><circle cx="24" cy="90" r="16"/><circle cx="176" cy="90" r="16"/>'
              + '<circle cx="100" cy="90" r="24"/>')
    add('draincore', 'gothic_cross', 'T', 8, 200, 260,
        '<g fill="#fff" filter="url(#b10)" opacity="0.7">%s</g>' % crossg
        + '<g fill="url(#chrome)" stroke="#202328" stroke-width="2.5">%s</g>' % crossg
        + '<circle cx="100" cy="90" r="11" fill="#5a1020" stroke="#202328" stroke-width="2"/>'
        + '<circle cx="96" cy="86" r="3" fill="#fff" opacity="0.8"/>')
    pearls = ''
    for k in range(17):
        t = k / 16
        x = 14 + t * 272
        y = 30 + 90 * math.sin(math.pi * t) ** 1.2
        pearls += '<circle cx="%s" cy="%s" r="11" fill="url(#pearl)" stroke="#a79c92" stroke-width="1"/>' % (f(x), f(y))
    add('draincore', 'pearls', 'W', 10, 300, 140, '<g filter="url(#shadow)">' + pearls + '</g>')


# ====================================================================== chrome / hyperpop
def chrome():
    add('chrome', 'star4', 'S', 20, 200, 200,
        '<path d="%s" fill="#fff" filter="url(#b10)" opacity="0.8"/>' % sparkle(100, 100, 90, 16)
        + '<path d="%s" fill="url(#chrome)" stroke="#1d1f23" stroke-width="2.5" stroke-linejoin="round"/>' % sparkle(100, 100, 90, 16)
        + '<path d="%s" fill="#fff"/>' % sparkle(78, 70, 12, 2))
    rnd = random.Random(3)
    pts = [(100 + (60 + rnd.random() * 32) * math.cos(a), 100 + (56 + rnd.random() * 30) * math.sin(a))
           for a in [i * 2 * math.pi / 9 for i in range(9)]]
    add('chrome', 'blob', 'S', 30, 200, 200,
        '<path d="%s" fill="url(#chrome)" stroke="#1d1f23" stroke-width="2.5"/>' % smooth_closed(pts)
        + '<ellipse cx="78" cy="70" rx="20" ry="10" fill="#fff" opacity="0.85" transform="rotate(-30 78 70)"/>'
        + '<circle cx="130" cy="128" r="5" fill="#fff" opacity="0.8"/>')
    add('chrome', 'target_star', 'S', 15, 220, 220,
        '<path d="%s" fill="#e0303a" stroke="#fff" stroke-width="4" stroke-linejoin="round"/>' % star(110, 116, 80, 34)
        + '<path d="%s" fill="#b81c28"/>' % star(110, 116, 36, 15)
        + '<circle cx="74" cy="80" r="44" fill="none" stroke="#1b1b1b" stroke-width="3"/>'
        + '<path d="M74,26 L74,58 M74,102 L74,134 M20,80 L52,80 M96,80 L128,80" stroke="#1b1b1b" stroke-width="3"/>'
        + '<circle cx="74" cy="80" r="4" fill="#1b1b1b"/>'
        + '<circle cx="162" cy="160" r="26" fill="none" stroke="#1b1b1b" stroke-width="2.5"/>'
        + '<path d="M162,126 L162,146 M162,174 L162,194 M128,160 L148,160 M176,160 L196,160" stroke="#1b1b1b" stroke-width="2.5"/>')
    cross = 'M88,10 L112,10 L112,70 L172,70 L172,94 L112,94 L112,210 L100,238 L88,210 L88,94 L28,94 L28,70 L88,70 Z'
    add('chrome', 'cross', 'T', 10, 200, 250,
        '<path d="%s" fill="#fff" filter="url(#b10)" opacity="0.7"/>' % cross
        + '<path d="%s" fill="url(#chrome)" stroke="#1d1f23" stroke-width="2.5" stroke-linejoin="round"/>' % cross
        + '<rect x="94" y="16" width="5" height="180" fill="#fff" opacity="0.7"/>')
    rnd = random.Random(11)
    burst = []
    for i in range(32):
        a = math.radians(i * 360 / 32)
        r = (112 if i % 2 == 0 else 70) * (0.85 + rnd.random() * 0.3)
        burst.append((150 + r * math.cos(a) * 1.25, 110 + r * math.sin(a) * 0.85))
    add('chrome', 'burst_omg', 'W', 12, 300, 220,
        '<path d="%s" fill="#111" stroke="#fff" stroke-width="5" stroke-linejoin="round"/>' % poly(burst)
        + outlined_text(152, 132, 'OMG!!', 58, '#fff', '#111', 4, style='italic'))
    bolt = 'M120,8 L48,118 L96,118 L70,232 L160,96 L110,96 L146,8 Z'
    add('chrome', 'bolt', 'S', 15, 200, 240,
        '<path d="%s" fill="#c8f0ff" filter="url(#b10)" opacity="0.8"/>' % bolt
        + '<path d="%s" fill="url(#chrome)" stroke="#1d1f23" stroke-width="2.5" stroke-linejoin="round"/>' % bolt)
    drop = 'M100,10 C130,70 160,110 160,150 C160,190 132,216 100,216 C68,216 40,190 40,150 C40,110 70,70 100,10 Z'
    add('chrome', 'drop', 'S', 20, 200, 230,
        '<path d="%s" fill="url(#chrome)" stroke="#1d1f23" stroke-width="2.5"/>' % drop
        + '<ellipse cx="78" cy="140" rx="10" ry="26" fill="#fff" opacity="0.8" transform="rotate(15 78 140)"/>')


# ====================================================================== cybersigilism
def thorn(x, y, ang, length, width, bend):
    """a curved, tapering spike from (x, y), pointing at ang (degrees)"""
    a = math.radians(ang)
    dx, dy = math.cos(a), math.sin(a)
    nx, ny = -dy, dx
    tx = x + dx * length + nx * bend * length
    ty = y + dy * length + ny * bend * length
    cx = x + dx * length * 0.55 + nx * bend * length * 0.2
    cy = y + dy * length * 0.55 + ny * bend * length * 0.2
    lx, ly = x + nx * width / 2, y + ny * width / 2
    rx, ry = x - nx * width / 2, y - ny * width / 2
    return 'M%s,%s Q%s,%s %s,%s Q%s,%s %s,%s Z' % (
        f(lx), f(ly), f(cx + nx * width * 0.35), f(cy + ny * width * 0.35), f(tx), f(ty),
        f(cx - nx * width * 0.35), f(cy - ny * width * 0.35), f(rx), f(ry))


def sigil(seed, w, h, horizontal=False, fill='#0d0d0f', edge='#ffffff'):
    rnd = random.Random(seed)
    cx = w / 2
    parts = []
    # the spine: a long thin diamond with curved sides
    top, bot = 10, h - 10
    sw = 10 + rnd.random() * 6
    mid = top + (bot - top) * (0.4 + rnd.random() * 0.15)
    parts.append('M%s,%s Q%s,%s %s,%s Q%s,%s %s,%s Q%s,%s %s,%s Q%s,%s %s,%s Z' % (
        f(cx), f(top), f(cx + sw * 0.3), f((top + mid) / 2), f(cx + sw), f(mid), f(cx + sw * 0.3), f((mid + bot) / 2),
        f(cx), f(bot), f(cx - sw * 0.3), f((mid + bot) / 2), f(cx - sw), f(mid), f(cx - sw * 0.3), f((top + mid) / 2), f(cx), f(top)))
    n = rnd.randint(4, 7)
    for i in range(n):
        y = top + 30 + (bot - top - 60) * (i + rnd.random() * 0.6) / n
        ang = rnd.choice((-70, -50, -30, -10, 10, 30, 50)) + rnd.random() * 12
        length = (w / 2 - 14) * (0.45 + rnd.random() * 0.55)
        width = 11 + rnd.random() * 12
        bend = rnd.choice((-0.45, -0.3, 0.3, 0.45, 0.6))
        for side in (1, -1):
            a = ang if side == 1 else 180 - ang
            parts.append(thorn(cx + side * sw * 0.4, y, a, length, width, bend * side))
            if rnd.random() < 0.45:
                ar = math.radians(a)
                mx, my = cx + side * sw * 0.4 + math.cos(ar) * length * 0.5, y + math.sin(ar) * length * 0.5
                parts.append(thorn(mx, my, a + side * (-50 if bend > 0 else 50), length * 0.35, width * 0.6, -bend * side))
    for i in range(rnd.randint(1, 3)):
        y = top + (bot - top) * rnd.random()
        parts.append(sparkle(cx, y, 10 + rnd.random() * 10, 2.5))
    d = ' '.join(parts)
    g = ('<path d="%s" fill="%s" stroke="%s" stroke-width="3" stroke-linejoin="round" paint-order="stroke"/>'
         % (d, fill, edge))
    if horizontal:
        g = '<g transform="translate(%s,0) rotate(90 %s %s)">%s</g>' % (f((h - w) / 2), f(w / 2), f(h / 2), g)
    return g


def sigils():
    for i, seed in enumerate((5, 12, 23, 31)):
        fill, edge = ('#0d0d0f', '#ffffff') if i % 2 == 0 else ('#ffffff', '#0d0d0f')
        add('sigil', 'tall_%d' % (i + 1), 'T', 6, 180, 320, sigil(seed, 180, 320, fill=fill, edge=edge))
    for i, seed in enumerate((44, 57)):
        fill, edge = ('#0d0d0f', '#ffffff') if i == 0 else ('#ffffff', '#0d0d0f')
        add('sigil', 'wide_%d' % (i + 1), 'W', 6, 320, 320, sigil(seed, 180, 320, horizontal=True, fill=fill, edge=edge))


# ====================================================================== frutiger aero
def aero():
    add('aero', 'bubble', 'S', 0, 200, 200,
        '<circle cx="100" cy="100" r="84" fill="url(#bubble)" stroke="#ffffff" stroke-opacity="0.8" stroke-width="2"/>'
        '<ellipse cx="72" cy="62" rx="30" ry="16" fill="url(#gloss)" transform="rotate(-30 72 62)"/>'
        '<path d="M150,128 A60,60 0 0 1 118,162" fill="none" stroke="#fff" stroke-width="4" stroke-linecap="round" opacity="0.7"/>'
        + '<path d="%s" fill="#fff"/>' % sparkle(60, 56, 9, 1.8), alpha=0.95)
    add('aero', 'orb', 'S', 0, 200, 200,
        '<circle cx="100" cy="100" r="82" fill="url(#orb)" stroke="#0a4f8f" stroke-width="1.5"/>'
        '<ellipse cx="100" cy="58" rx="56" ry="32" fill="url(#gloss)"/>'
        '<ellipse cx="100" cy="160" rx="40" ry="12" fill="#bff3ff" opacity="0.35"/>'
        + '<path d="%s" fill="#fff"/>' % sparkle(146, 52, 14, 2.5))
    leaf = 'M30,170 C40,80 110,20 180,24 C176,100 120,170 30,170 Z'
    add('aero', 'leaf_drop', 'S', 25, 210, 200,
        '<defs><linearGradient id="leafg" x1="0" y1="1" x2="1" y2="0"><stop offset="0" stop-color="#2f9a3a"/>'
        '<stop offset="1" stop-color="#c9f76a"/></linearGradient></defs>'
        '<path d="%s" fill="url(#leafg)" stroke="#1f6e2a" stroke-width="2"/>' % leaf
        + '<path d="M34,166 C80,120 120,80 176,28" fill="none" stroke="#e9ffd0" stroke-width="3" opacity="0.8"/>'
        + '<path d="M60,120 C80,70 120,44 160,36" fill="none" stroke="#fff" stroke-width="8" opacity="0.35" stroke-linecap="round"/>'
        + '<path d="M120,96 C128,110 134,118 134,126 C134,136 126,142 120,142 C114,142 106,136 106,126 C106,118 112,110 120,96 Z" '
          'fill="#bff0ff" fill-opacity="0.55" stroke="#fff" stroke-width="2"/>'
        + '<ellipse cx="115" cy="124" rx="3" ry="6" fill="#fff"/>')
    add('aero', 'goldfish', 'S', 15, 230, 160,
        '<defs><linearGradient id="fishg" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffd27a"/>'
        '<stop offset="1" stop-color="#ff6a14"/></linearGradient></defs>'
        '<path d="M160,80 C190,40 222,40 226,60 C214,72 214,88 226,100 C222,120 190,120 160,80 Z" fill="url(#fishg)" stroke="#c8460a" stroke-width="2" opacity="0.9"/>'
        '<path d="M20,80 C40,30 130,30 166,80 C130,130 40,130 20,80 Z" fill="url(#fishg)" stroke="#c8460a" stroke-width="2"/>'
        '<path d="M80,46 C96,20 124,22 130,48 Z" fill="#ffb15a" stroke="#c8460a" stroke-width="2"/>'
        '<ellipse cx="80" cy="60" rx="40" ry="10" fill="url(#gloss)" opacity="0.8"/>'
        '<circle cx="48" cy="74" r="9" fill="#fff"/><circle cx="46" cy="74" r="5" fill="#111"/><circle cx="44" cy="72" r="1.5" fill="#fff"/>')
    add('aero', 'swoosh', 'W', 10, 320, 140,
        '<defs><linearGradient id="sw" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#6fe0ff" stop-opacity="0"/>'
        '<stop offset="0.5" stop-color="#4fc3ff"/><stop offset="1" stop-color="#a7ff9a" stop-opacity="0.2"/></linearGradient></defs>'
        '<path d="M10,90 C80,20 160,140 310,40 C220,130 100,60 10,110 Z" fill="url(#sw)"/>'
        '<path d="M10,70 C90,10 170,110 310,24" fill="none" stroke="#fff" stroke-width="3" opacity="0.7"/>'
        '<path d="M20,104 C90,70 170,120 300,60" fill="none" stroke="url(#sw)" stroke-width="8" opacity="0.6"/>', alpha=0.9)
    flare = ''
    for i, (r, col, op) in enumerate(((46, '#bff8ff', 0.35), (22, '#9effc7', 0.4), (34, '#ffffff', 0.25), (14, '#7fe0ff', 0.5), (28, '#c9b3ff', 0.3))):
        x = 60 + i * 56
        flare += ('<circle cx="%d" cy="%d" r="%d" fill="%s" opacity="%s"/><circle cx="%d" cy="%d" r="%d" fill="none" stroke="#fff" stroke-opacity="0.5" stroke-width="1.5"/>'
                  % (x, 70 + i * 6, r, col, op, x, 70 + i * 6, r))
    add('aero', 'flare', 'W', 0, 330, 140,
        flare + '<path d="%s" fill="#fff" filter="url(#b3)"/>' % sparkle(40, 60, 34, 4)
        + '<path d="%s" fill="#fff"/>' % sparkle(40, 60, 34, 4), alpha=0.9)


# ====================================================================== sparkles
def sparkles():
    def cluster(col, seed):
        rnd = random.Random(seed)
        out = '<path d="%s" fill="%s"/>' % (sparkle(110, 120, 86, 5), col)
        for _ in range(6):
            x, y, r = 30 + rnd.random() * 170, 20 + rnd.random() * 200, 10 + rnd.random() * 26
            out += '<path d="%s" fill="%s"/>' % (sparkle(x, y, r, max(1.5, r * 0.08)), col)
            if rnd.random() < 0.5:
                out += '<path d="%s" fill="%s"/>' % (sparkle(x, y, r * 0.55, 1.2, 45), col)
        return out
    add('sparkle', 'atomic_black', 'T', 0, 220, 240, cluster('#0b0b0b', 3))
    add('sparkle', 'atomic_white', 'T', 0, 220, 240,
        '<g filter="url(#b3)" opacity="0.5">' + cluster('#000', 9) + '</g>' + cluster('#ffffff', 9))
    rnd = random.Random(21)
    glit = ''
    for _ in range(22):
        x, y, r = 14 + rnd.random() * 252, 14 + rnd.random() * 192, 5 + rnd.random() * 12
        glit += '<path d="%s" fill="url(#chrome)" stroke="#6b7079" stroke-width="0.8" opacity="%s"/>' % (
            star(x, y, r, r * 0.45, rot=-90 + rnd.random() * 40), f(0.5 + rnd.random() * 0.5))
    add('sparkle', 'glitter', 'W', 0, 280, 220, glit, alpha=0.9)
    add('sparkle', 'twinkle', 'S', 0, 200, 200,
        '<g filter="url(#b6)"><path d="%s" fill="#fff"/><path d="%s" fill="#fff"/></g>' % (sparkle(100, 100, 90, 7), sparkle(100, 100, 55, 4, 45))
        + '<path d="%s" fill="#fff"/><path d="%s" fill="#fff"/>' % (sparkle(100, 100, 90, 7), sparkle(100, 100, 55, 4, 45))
        + '<circle cx="100" cy="100" r="10" fill="#fff"/>')
    chain = ''
    for (x, y, r) in ((46, 196, 36), (96, 120, 28), (140, 56, 22)):
        chain += '<path d="%s" fill="none" stroke="#3a1420" stroke-width="10" stroke-linejoin="round"/>' % star(x, y, r, r * 0.45, rot=-75)
        chain += '<path d="%s" fill="none" stroke="#ffd9e6" stroke-width="4" stroke-linejoin="round"/>' % star(x, y, r, r * 0.45, rot=-75)
        chain += '<path d="M%s,%s l-34,26 M%s,%s l-26,30" stroke="#ffd9e6" stroke-width="3" stroke-linecap="round"/>' % (
            f(x - r * 0.6), f(y + r * 0.3), f(x - r * 0.2), f(y + r * 0.7))
    add('sparkle', 'falling_stars', 'T', 20, 190, 250, chain)
    trio = ''.join('<path d="%s" fill="#fff"/>' % sparkle(x, y, r, r * 0.1) for x, y, r in ((70, 90, 60), (146, 46, 28), (150, 140, 22)))
    add('sparkle', 'glints', 'S', 0, 200, 190, '<g filter="url(#b6)">' + trio + '</g>' + trio)


# ====================================================================== 2016 tumblr
JP = "'Noto Sans CJK JP'"
JPS = "'Noto Serif CJK JP'"


def tumblr():
    add('tumblr', 'kaomoji_sad', 'W', 8, 360, 110,
        outlined_text(180, 76, '(｡•́︿•̀｡)', 58, '#ffffff', '#111111', 8, family=JP))
    add('tumblr', 'kaomoji_bear', 'W', 8, 300, 110,
        outlined_text(150, 78, 'ʕ•ᴥ•ʔ', 64, '#ffffff', '#111111', 8, family="DejaVu Sans"))
    add('tumblr', 'kaomoji_love', 'W', 8, 330, 110,
        outlined_text(165, 76, '(˘ ³˘)♥', 58, '#ffffff', '#ff4f9a', 8, family="DejaVu Sans"))
    chars = 'ネオンの夢'
    vert = ''.join(outlined_text(60, 82 + i * 84, c, 76, '#ffffff', '#1a1a1a', 10, family=JP, weight='900')
                   for i, c in enumerate(chars))
    add('tumblr', 'jp_vertical', 'T', 0, 120, 82 + len(chars) * 84 - 50,
        '<g filter="url(#shadow)">' + vert + '</g>')
    para = ['今日も君のことを考えていた。', '夜の街は静かで、星は見えない。', 'それでも私は空を見上げる。',
            '君がどこかで笑っていれば、', 'それだけでいいと思った。', '明日はきっと晴れるだろう。',
            'ありがとう、そしてさよなら。', 'いつかまた会える日まで。']
    block = ''.join(outlined_text(8, 26 + i * 27, l, 18, '#ffffff', '#3a2a2a', 2.5, family=JP, weight='500', anchor='start')
                    for i, l in enumerate(para))
    add('tumblr', 'jp_block', 'T', 0, 290, 236, block, alpha=0.85)
    add('tumblr', 'jp_black', 'W', 0, 420, 110,
        outlined_text(8, 44, 'あなたがこれを見ているなら', 34, '#111111', '#ffffff', 5, family=JPS, weight='400', anchor='start')
        + outlined_text(8, 94, '手を振ってください', 34, '#111111', '#ffffff', 5, family=JPS, weight='400', anchor='start'))
    add('tumblr', 'bleh', 'W', 0, 260, 110,
        '<g filter="url(#shadow)">' + outlined_text(130, 80, 'bleh', 76, '#ffffff', 'none', 0, family="Liberation Sans") + '</g>')
    doodle = ('<circle cx="100" cy="92" r="30"/><circle cx="90" cy="88" r="2.5" fill="#111"/><circle cx="110" cy="88" r="2.5" fill="#111"/>'
              '<path d="M88,106 q6,-5 12,0 q6,5 12,0"/><path d="M100,122 L96,196 M98,140 L64,172 M99,140 L140,160 M96,196 L76,240 M96,196 L118,240"/>'
              '<path d="M60,40 a10,10 0 1 0 0.1,0 Z M78,26 L78,52 M78,42 L92,30 M80,40 L94,52 M102,50 l0,0.1 M110,50 l0,0.1 M118,50 l0,0.1"/>')
    add('tumblr', 'doodle_ok', 'T', 8, 180, 250,
        '<g fill="none" stroke="#fff" stroke-width="8" stroke-linecap="round" stroke-linejoin="round">%s</g>' % doodle
        + '<g fill="none" stroke="#111" stroke-width="3" stroke-linecap="round" stroke-linejoin="round">%s</g>' % doodle)
    add('tumblr', 'alien', 'S', 15, 180, 210,
        '<defs><radialGradient id="al" cx="0.4" cy="0.35" r="0.7"><stop offset="0" stop-color="#d7ffb8"/>'
        '<stop offset="1" stop-color="#4fcf3a"/></radialGradient></defs>'
        '<path d="M90,10 C150,10 172,60 166,100 C160,150 116,200 90,200 C64,200 20,150 14,100 C8,60 30,10 90,10 Z" '
        'fill="url(#al)" stroke="#1d5a12" stroke-width="3"/>'
        '<path d="M34,96 C40,70 78,80 76,112 C70,132 40,124 34,96 Z" fill="#101010"/>'
        '<path d="M146,96 C140,70 102,80 104,112 C110,132 140,124 146,96 Z" fill="#101010"/>'
        '<ellipse cx="54" cy="94" rx="6" ry="4" fill="#fff" opacity="0.9"/><ellipse cx="126" cy="94" rx="6" ry="4" fill="#fff" opacity="0.9"/>'
        '<path d="M80,160 q10,5 20,0" stroke="#1d5a12" stroke-width="3" fill="none" stroke-linecap="round"/>')
    pin = ('<path d="M30,150 L170,40 M40,160 L176,52 C188,44 186,26 170,28 L164,34"/><circle cx="30" cy="156" r="12"/>'
           '<path d="M160,22 L184,22 L184,46 L160,46 Z"/>'
           '<path d="M92,150 c-8,-14 -28,-6 -20,8 l20,18 l20,-18 c8,-14 -12,-22 -20,-8 Z"/>')
    add('tumblr', 'pin_heart', 'S', 20, 200, 190,
        '<g fill="none" stroke="#fff" stroke-width="7" stroke-linecap="round" stroke-linejoin="round">%s</g>' % pin
        + '<g fill="none" stroke="#111" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">%s</g>' % pin)


SETS = ['y2k', 'pixel', 'draincore', 'chrome', 'sigil', 'aero', 'sparkle', 'tumblr']

if __name__ == '__main__':
    y2k(); pixel(); draincore(); chrome(); sigils(); aero(); sparkles(); tumblr()
    import json
    json.dump(STK, open('/tmp/stk_list.json', 'w'))
    print(len(STK), 'stickers')
