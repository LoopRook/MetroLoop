"""Draw the made-up record covers used on the MetroLoop preview page.

Run:  python tools/make_covers.py
Writes covers/<key>.svg. Every artist, title and picture here is invented.
Each cover is built around one main colour (MAIN below); the page uses the
same colour for tints, so keep them in step if you change a drawing.
"""
import math
import pathlib
import random

OUT = pathlib.Path(__file__).resolve().parent.parent / "covers"
S = 600  # every cover is 600 x 600

# key: (main colour, artist, title)
MAIN = {
    "a1": ("#5e6a7f", "Pale Cartographer", "Paper Lighthouse"),
    "a2": ("#965e59", "Tallow Kings", "Night Market Hymns"),
    "a3": ("#82242c", "Cinder Atlas", "Red Weather"),
    "a4": ("#7f4646", "Marlowe Static", "Signal Fade"),
    "a5": ("#776d5c", "Dune Telegraph", "Long Dry Summer"),
    "a6": ("#567a98", "Saltglass", "Cold Swim"),
    "a7": ("#7f5658", "Velvet Abacus", "Counting Rooms"),
    "g1": ("#26788c", "Kestrel Bloom", "Glass Weather"),
    "g2": ("#b6593b", "Sunday Foundry", "Kiln Season"),
    "g3": ("#832c78", "Moth Parade", "Porchlight"),
    "g4": ("#4d7f41", "Fernhouse", "Moss Telephone"),
    "g5": ("#45468f", "Lowfield Choir", "Quiet Engine Room"),
    "g6": ("#9a6f26", "Brass Meridian", "Clockwork Noon"),
}


def mix(a, b, t):
    """Blend two #rrggbb colours; t=0 gives a, t=1 gives b."""
    pa = [int(a[i:i + 2], 16) for i in (1, 3, 5)]
    pb = [int(b[i:i + 2], 16) for i in (1, 3, 5)]
    return "#" + "".join(f"{round(x + (y - x) * t):02x}" for x, y in zip(pa, pb))


def grain(id_, amount=0.10, freq=0.85):
    """A fine paper grain laid over the whole cover."""
    return (f'<filter id="{id_}" x="0" y="0" width="100%" height="100%">'
            f'<feTurbulence type="fractalNoise" baseFrequency="{freq}" numOctaves="2" seed="7"/>'
            f'<feColorMatrix values="0 0 0 0 0.5  0 0 0 0 0.5  0 0 0 0 0.5  0 0 0 {amount} 0"/></filter>')


def wrap(defs, body, grain_amount=0.10):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {S} {S}" width="{S}" height="{S}">'
            f'<defs>{defs}{grain("gr", grain_amount)}</defs>{body}'
            f'<rect width="{S}" height="{S}" filter="url(#gr)"/></svg>\n')


def p(*pts):
    return " ".join(f"{x:.1f},{y:.1f}" for x, y in pts)


# ---------------------------------------------------------------- a1 lighthouse
def a1(c):
    sky = (f'<linearGradient id="sk" x1="0" y1="0" x2="0" y2="1">'
           f'<stop offset="0" stop-color="{mix(c, "#000000", .35)}"/>'
           f'<stop offset=".62" stop-color="{c}"/>'
           f'<stop offset="1" stop-color="{mix(c, "#f2d8b0", .45)}"/></linearGradient>'
           f'<linearGradient id="beam" x1="0" y1="0" x2="1" y2="0">'
           f'<stop offset="0" stop-color="#fff6dc" stop-opacity=".75"/>'
           f'<stop offset="1" stop-color="#fff6dc" stop-opacity="0"/></linearGradient>')
    b = [f'<rect width="600" height="600" fill="url(#sk)"/>']
    rnd = random.Random(1)
    for _ in range(40):
        b.append(f'<circle cx="{rnd.uniform(0, 600):.0f}" cy="{rnd.uniform(0, 250):.0f}" '
                 f'r="{rnd.uniform(.8, 2):.1f}" fill="#fff" opacity="{rnd.uniform(.3, .8):.2f}"/>')
    b.append(f'<polygon points="{p((372, 236), (600, 120), (600, 330))}" fill="url(#beam)"/>')
    sea = mix(c, "#0b0f18", .55)
    b.append(f'<rect y="430" width="600" height="170" fill="{sea}"/>')
    for i in range(9):
        y = 446 + i * 17
        w = 40 + i * 22
        b.append(f'<rect x="{360 - w / 2:.0f}" y="{y}" width="{w}" height="3" rx="1.5" fill="#f6e2bf" opacity="{.5 - i * .045:.2f}"/>')
    cliff = mix(c, "#05070c", .78)
    b.append(f'<path d="M0 600V392c60-6 120-30 190-30 70 0 112 22 150 34 40 12 70 16 110 40 40 24 80 60 150 70V600Z" fill="{cliff}"/>')
    # tower
    b.append(f'<polygon points="{p((332, 372), (344, 244), (370, 244), (382, 372))}" fill="#efe9dd"/>')
    for y in (270, 306, 342):
        b.append(f'<polygon points="{p((336 - (y - 244) * 0.03 + 0, y), (378 + (y - 244) * 0.03, y), (380 + (y - 244) * 0.03, y + 16), (334 - (y - 244) * 0.03, y + 16))}" fill="{mix(c, "#9b2f2f", .7)}"/>')
    b.append(f'<rect x="340" y="226" width="34" height="20" fill="#fff4cf"/>')
    b.append(f'<circle cx="357" cy="236" r="26" fill="#fff4cf" opacity=".25"/>')
    b.append(f'<path d="M334 226h46l-23-20z" fill="{cliff}"/>')
    b.append(f'<rect x="330" y="244" width="54" height="5" fill="{cliff}"/>')
    return wrap(sky, "".join(b))


# ---------------------------------------------------------------- a2 lanterns
def a2(c):
    bg = mix(c, "#120808", .72)
    d = (f'<radialGradient id="gl"><stop offset="0" stop-color="#ffd9a0" stop-opacity=".55"/>'
         f'<stop offset="1" stop-color="#ffd9a0" stop-opacity="0"/></radialGradient>')
    b = [f'<rect width="600" height="600" fill="{bg}"/>']
    rnd = random.Random(2)
    # three sagging strings of lanterns
    rows = [(70, 150, 9), (200, 300, 8), (330, 430, 7)]
    for k, (y0, sag, n) in enumerate(rows):
        pts = []
        for i in range(n):
            t = i / (n - 1)
            x = -20 + t * 640
            y = y0 + (sag - y0) * (1 - (2 * t - 1) ** 2) * .55 + k * 6
            pts.append((x, y))
        b.append(f'<path d="M{pts[0][0]:.0f} {pts[0][1]:.0f}' + "".join(
            f' Q{(a[0] + bb[0]) / 2:.0f} {max(a[1], bb[1]) + 14:.0f} {bb[0]:.0f} {bb[1]:.0f}' for a, bb in zip(pts, pts[1:])) +
            f'" stroke="{mix(c, "#000000", .5)}" stroke-width="2" fill="none"/>')
        for x, y in pts[1:-1]:
            r = rnd.uniform(18, 30) * (1 - k * .12)
            hue = rnd.choice([c, mix(c, "#f0b070", .55), mix(c, "#ffe6b0", .35), mix(c, "#d0453a", .4)])
            b.append(f'<circle cx="{x:.0f}" cy="{y + r + 8:.0f}" r="{r * 2.6:.0f}" fill="url(#gl)"/>')
            b.append(f'<line x1="{x:.0f}" y1="{y:.0f}" x2="{x:.0f}" y2="{y + 8:.0f}" stroke="#000" stroke-opacity=".4" stroke-width="2"/>')
            b.append(f'<ellipse cx="{x:.0f}" cy="{y + r + 8:.0f}" rx="{r:.0f}" ry="{r * 1.15:.0f}" fill="{hue}"/>')
            b.append(f'<ellipse cx="{x - r * .25:.0f}" cy="{y + r * .8 + 8:.0f}" rx="{r * .35:.0f}" ry="{r * .6:.0f}" fill="#fff3d6" opacity=".35"/>')
            for dy in (-.5, 0, .5):
                b.append(f'<path d="M{x - r * .98:.0f} {y + r + 8 + dy * r:.0f} q{r:.0f} {r * .22:.0f} {r * 1.96:.0f} 0" stroke="#000" stroke-opacity=".15" fill="none" stroke-width="1.5"/>')
            b.append(f'<rect x="{x - r * .35:.0f}" y="{y + r * 2.15 + 8:.0f}" width="{r * .7:.0f}" height="5" fill="#000" opacity=".35"/>')
    # a crowd of heads, very dark, at the bottom
    for i in range(16):
        x = i * 40 + rnd.uniform(-8, 8)
        r = rnd.uniform(16, 22)
        y = 560 + rnd.uniform(-10, 10)
        b.append(f'<circle cx="{x:.0f}" cy="{y:.0f}" r="{r:.0f}" fill="#0b0606"/>')
        b.append(f'<rect x="{x - r * 1.5:.0f}" y="{y + r * .6:.0f}" width="{r * 3:.0f}" height="60" rx="{r:.0f}" fill="#0b0606"/>')
    return wrap(d, "".join(b), .12)


# ---------------------------------------------------------------- a3 eclipse
def a3(c):
    d = (f'<radialGradient id="co" cx=".5" cy=".5" r=".5"><stop offset=".55" stop-color="#ffd7a8" stop-opacity=".9"/>'
         f'<stop offset=".7" stop-color="{mix(c, "#ff9a6a", .5)}" stop-opacity=".45"/>'
         f'<stop offset="1" stop-color="{c}" stop-opacity="0"/></radialGradient>')
    b = [f'<rect width="600" height="600" fill="{c}"/>']
    # thin horizontal bands, darker towards the bottom
    for i in range(30):
        y = 330 + i * 9
        b.append(f'<rect y="{y}" width="600" height="4" fill="#000" opacity="{.05 + i * .012:.3f}"/>')
    b.append(f'<circle cx="300" cy="260" r="210" fill="url(#co)"/>')
    b.append(f'<circle cx="300" cy="260" r="122" fill="#160708"/>')
    b.append(f'<circle cx="300" cy="260" r="124" fill="none" stroke="#fff1d8" stroke-width="2.5"/>')
    b.append(f'<circle cx="398" cy="186" r="9" fill="#fff6e6"/>')
    b.append(f'<circle cx="398" cy="186" r="22" fill="#fff6e6" opacity=".25"/>')
    # a horizon line and a tiny figure
    b.append(f'<rect y="470" width="600" height="130" fill="{mix(c, "#000000", .62)}"/>')
    b.append(f'<rect x="250" y="440" width="5" height="30" fill="#100405"/><circle cx="252.5" cy="434" r="6" fill="#100405"/>')
    return wrap(d, "".join(b))


# ---------------------------------------------------------------- a4 profile in scan lines
def a4(c):
    head = ("M600 80 L430 80 C336 80 272 132 258 206 L250 248 L222 290 C217 297 222 303 231 304 "
            "L246 307 L240 323 L251 331 L245 344 C247 362 263 370 291 365 L301 368 L306 432 "
            "C246 452 206 506 196 600 L600 600 Z")
    d = f'<clipPath id="hd"><path d="{head}"/></clipPath>'
    light = mix(c, "#f3d9c9", .6)
    b = [f'<rect width="600" height="600" fill="{mix(c, "#1a0c0c", .3)}"/>']
    # test-card bars on the left
    bars = [mix(c, "#f0e0c8", .5), mix(c, "#d9a441", .45), mix(c, "#5aa0a0", .45), mix(c, "#6a9a52", .4),
            mix(c, "#b05a9a", .35), c, mix(c, "#1a0c0c", .6)]
    for i, col in enumerate(bars):
        b.append(f'<rect x="{i * 30}" y="0" width="30" height="600" fill="{col}"/>')
    b.append(f'<circle cx="380" cy="250" r="190" fill="{mix(c, "#000000", .35)}"/>')
    rnd = random.Random(4)
    g = []
    for i in range(0, 600, 7):
        shift = 0 if rnd.random() > .14 else rnd.uniform(-36, 36)
        g.append(f'<rect x="{shift:.0f}" y="{i}" width="640" height="4" fill="{light}"/>')
    b.append(f'<g clip-path="url(#hd)">{"".join(g)}</g>')
    b.append(f'<rect x="0" y="296" width="600" height="12" fill="{mix(c, "#000000", .3)}" opacity=".8"/>')
    b.append(f'<rect x="0" y="296" width="600" height="2" fill="#ffefe4" opacity=".6"/>')
    return wrap(d, "".join(b), .14)


# ---------------------------------------------------------------- a5 dunes and telegraph poles
def a5(c):
    d = (f'<linearGradient id="sk" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{mix(c, "#e9dcc0", .55)}"/>'
         f'<stop offset="1" stop-color="{mix(c, "#f4c890", .5)}"/></linearGradient>')
    b = [f'<rect width="600" height="600" fill="url(#sk)"/>',
         f'<circle cx="420" cy="250" r="64" fill="#fbecd0"/>']
    layers = [(300, .05), (350, .22), (410, .42), (480, .62)]
    for k, (y, t) in enumerate(layers):
        col = mix(c, "#2a2216", t)
        a = 30 + k * 10
        path = f"M0 600V{y}"
        for x in range(0, 601, 50):
            path += f" L{x} {y + a * math.sin(x / (90 + k * 30) + k):.1f}"
        path += " V600Z"
        b.append(f'<path d="{path}" fill="{col}"/>')
    # poles on the far dune with sagging wire
    poles = [(70, 330), (180, 318), (290, 312), (400, 316), (510, 326)]
    pole_col = mix(c, "#1b150c", .75)
    for (x1, y1), (x2, y2) in zip(poles, poles[1:]):
        b.append(f'<path d="M{x1} {y1 - 70} Q{(x1 + x2) / 2} {max(y1, y2) - 52} {x2} {y2 - 70}" stroke="{pole_col}" stroke-width="1.6" fill="none"/>')
    for x, y in poles:
        b.append(f'<rect x="{x - 2.5}" y="{y - 78}" width="5" height="80" fill="{pole_col}"/>')
        b.append(f'<rect x="{x - 14}" y="{y - 74}" width="28" height="4" fill="{pole_col}"/>')
    return wrap(d, "".join(b))


# ---------------------------------------------------------------- a6 pool seen from above
def a6(c):
    d = ""
    water = mix(c, "#9fd0e6", .25)
    b = [f'<rect width="600" height="600" fill="{water}"/>']
    rnd = random.Random(6)
    # caustic lines
    for i in range(46):
        x = rnd.uniform(0, 600)
        y = rnd.uniform(0, 600)
        w = rnd.uniform(30, 90)
        b.append(f'<path d="M{x:.0f} {y:.0f} q{w / 2:.0f} {rnd.uniform(-14, 14):.0f} {w:.0f} 0" stroke="#e8f8ff" stroke-opacity="{rnd.uniform(.15, .45):.2f}" stroke-width="{rnd.uniform(1.5, 4):.1f}" fill="none"/>')
    # lane ropes
    for x in (120, 300, 480):
        for y in range(-10, 610, 22):
            b.append(f'<rect x="{x - 7}" y="{y}" width="14" height="18" rx="7" fill="{"#e9edf1" if (y // 22) % 4 else "#d5463b"}"/>')
    # lane lines on the floor
    for x in (210, 390):
        b.append(f'<rect x="{x - 6}" y="40" width="12" height="520" fill="{mix(c, "#0c2234", .55)}" opacity=".55"/>')
        b.append(f'<rect x="{x - 24}" y="520" width="48" height="12" fill="{mix(c, "#0c2234", .55)}" opacity=".55"/>')
    # a swimmer: body, arms and wake
    sw = "#f2c9a8"
    b.append(f'<path d="M210 410c-30 30-40 80-30 140" stroke="#ffffff" stroke-opacity=".45" stroke-width="22" fill="none" stroke-linecap="round"/>')
    b.append(f'<ellipse cx="210" cy="330" rx="20" ry="62" fill="{mix(c, "#11273a", .6)}"/>')
    b.append(f'<circle cx="210" cy="262" r="17" fill="#c8312a"/>')
    b.append(f'<path d="M196 296 L150 236" stroke="{sw}" stroke-width="12" stroke-linecap="round"/>')
    b.append(f'<path d="M224 300 L262 360" stroke="{sw}" stroke-width="12" stroke-linecap="round"/>')
    b.append(f'<path d="M202 390 L196 440 M218 390 L228 438" stroke="{sw}" stroke-width="11" stroke-linecap="round"/>')
    return wrap(d, "".join(b), .08)


# ---------------------------------------------------------------- a7 abacus
def a7(c):
    bg = mix(c, "#efe1d8", .18)
    b = [f'<rect width="600" height="600" fill="{bg}"/>']
    frame = mix(c, "#1c0c0e", .6)
    b.append(f'<rect x="60" y="70" width="480" height="460" fill="none" stroke="{frame}" stroke-width="22"/>')
    b.append(f'<rect x="60" y="210" width="480" height="12" fill="{frame}"/>')
    rnd = random.Random(7)
    rows = 9
    for r in range(rows):
        y = 100 + r * 48 if r < 3 else 100 + r * 48 + 16
        if y > 500:
            break
        b.append(f'<rect x="70" y="{y - 1.5}" width="460" height="3" fill="{frame}" opacity=".7"/>')
        n = rnd.randint(2, 7)
        left = rnd.randint(0, 9 - n)
        for i in range(9):
            on = left <= i < left + n
            x = 112 + i * 44 + (0 if on else (60 if i >= left + n else -10))
            x = max(96, min(504, x))
            fill = mix(c, "#f6e8de", .85) if on else mix(c, "#2a1416", .35)
            b.append(f'<ellipse cx="{x}" cy="{y}" rx="19" ry="16" fill="{fill}"/>')
            b.append(f'<ellipse cx="{x - 6}" cy="{y - 6}" rx="6" ry="4" fill="#fff" opacity=".35"/>')
    return wrap("", "".join(b), .09)


# ---------------------------------------------------------------- g1 hovering kestrel
def g1(c):
    d = (f'<linearGradient id="sk" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{mix(c, "#06222b", .45)}"/>'
         f'<stop offset="1" stop-color="{mix(c, "#bfe6e4", .35)}"/></linearGradient>')
    b = [f'<rect width="600" height="600" fill="url(#sk)"/>']
    for k, (y, op) in enumerate([(420, .25), (470, .35), (520, .5)]):
        b.append(f'<path d="M0 {y} C120 {y - 30} 200 {y + 20} 320 {y - 10} S520 {y - 40} 600 {y - 5} V600H0Z" fill="{mix(c, "#062a30", .3 + k * .2)}"/>')
    # clouds
    for x, y, s in [(90, 150, 1), (430, 110, .8), (330, 300, .6)]:
        b.append(f'<g transform="translate({x} {y}) scale({s})" fill="#e7f6f4" opacity=".55"><ellipse cx="0" cy="0" rx="80" ry="22"/><ellipse cx="-30" cy="-16" rx="40" ry="24"/><ellipse cx="28" cy="-20" rx="46" ry="28"/></g>')
    bird = mix(c, "#071417", .82)
    b.append(f'<g transform="translate(300 250)" fill="{bird}">'
             '<path d="M0-6 C-40-40-110-58-190-40 C-130-26-80-6-30 14Z"/>'
             '<path d="M0-6 C40-40 110-58 190-40 C130-26 80-6 30 14Z"/>'
             '<ellipse cx="0" cy="18" rx="15" ry="40"/>'
             '<circle cx="0" cy="-16" r="13"/>'
             '<path d="M-12 52 L0 96 L12 52Z"/></g>')
    return wrap(d, "".join(b))


# ---------------------------------------------------------------- g2 pots on a shelf
def g2(c):
    bg = mix(c, "#f6d7b8", .12)
    b = [f'<rect width="600" height="600" fill="{bg}"/>',
         f'<rect y="0" width="600" height="380" fill="{mix(c, "#ffe8cc", .22)}"/>',
         f'<circle cx="160" cy="150" r="96" fill="{mix(c, "#fff0d6", .7)}"/>']
    shelf = mix(c, "#3a170c", .55)
    b.append(f'<rect x="0" y="440" width="600" height="18" fill="{shelf}"/>')
    pots = [  # x, width, height, colour, shape
        (110, 110, 170, mix(c, "#2b0f08", .55), "jar"),
        (250, 90, 240, mix(c, "#fff1e0", .25), "vase"),
        (380, 130, 120, mix(c, "#5a1d0e", .25), "bowl"),
        (500, 70, 190, mix(c, "#1b0904", .7), "bottle"),
    ]
    for x, w, h, col, kind in pots:
        top = 440 - h
        if kind == "jar":
            path = f"M{x - w * .3} {top} h{w * .6} c0 30 {w * .2} 30 {w * .2} 70 v{h - 90} c0 15-10 20-20 20 h{-w * .8} c-10 0-20-5-20-20 v{-(h - 90)} c0-40 {w * .2}-40 {w * .2}-70z"
        elif kind == "vase":
            path = f"M{x - w * .18} {top} h{w * .36} c0 40-6 60 {w * .3} 110 c40 55 0 {h - 110} -{w * .16} {h - 110} h-{w * .68} c-{w * .32} 0-{w * .62}-{h - 165}-{w * .16}-{h - 110} c{w * .36}-50 {w * .3}-70 {w * .3}-110z"
        elif kind == "bowl":
            path = f"M{x - w / 2} {top} h{w} c0 {h * .7}-{w * .2} {h}-{w * .5} {h} s-{w / 2}-{h * .3}-{w / 2}-{h}z"
        else:
            path = f"M{x - w * .12} {top} h{w * .24} v60 c{w * .4} 20 {w * .4} 40 {w * .4} 70 v{h - 140} c0 10-6 10-10 10 h-{w * .8 - 20} c-4 0-10 0-10-10 v-{h - 140} c0-30 0-50 {w * .4}-70z"
        b.append(f'<path d="{path}" fill="{col}"/>')
        b.append(f'<path d="{path}" fill="#fff" opacity=".08" transform="translate(-8 0)"/>')
    # stripes on the vase
    for y in (300, 318, 336):
        b.append(f'<rect x="222" y="{y}" width="56" height="5" fill="{mix(c, "#2b0f08", .4)}"/>')
    b.append(f'<rect y="458" width="600" height="142" fill="{mix(c, "#2a0e06", .4)}"/>')
    return wrap("", "".join(b), .11)


# ---------------------------------------------------------------- g3 moth and porch light
def g3(c):
    d = (f'<radialGradient id="lt"><stop offset="0" stop-color="#fff3c4"/><stop offset=".2" stop-color="#ffe29a" stop-opacity=".8"/>'
         f'<stop offset="1" stop-color="{c}" stop-opacity="0"/></radialGradient>')
    bg = mix(c, "#12030f", .55)
    b = [f'<rect width="600" height="600" fill="{bg}"/>',
         f'<circle cx="300" cy="110" r="250" fill="url(#lt)" opacity=".8"/>',
         f'<rect x="296" y="0" width="8" height="70" fill="#1a0616"/>',
         f'<ellipse cx="300" cy="96" rx="26" ry="32" fill="#fff8de"/>']
    wing = mix(c, "#f2c7e4", .35)
    dark = mix(c, "#1c0419", .6)
    g = (f'<path d="M0 0 C-40-80-170-120-210-40 C-230 10-150 40-60 30 Z" fill="{wing}"/>'
         f'<path d="M0 10 C-40 40-150 70-150 140 C-150 190-60 150-10 60 Z" fill="{mix(wing, dark, .35)}"/>'
         f'<circle cx="-120" cy="-30" r="26" fill="{dark}"/><circle cx="-120" cy="-30" r="12" fill="#f8e7a8"/>'
         f'<circle cx="-90" cy="96" r="12" fill="{dark}"/>'
         f'<path d="M-30-6 C-80-40-150-60-190-30" stroke="{dark}" stroke-width="3" fill="none"/>')
    b.append(f'<g transform="translate(300 360)">{g}<g transform="scale(-1 1)">{g}</g>'
             f'<ellipse cx="0" cy="30" rx="16" ry="70" fill="{dark}"/>'
             f'<path d="M-6-30 C-20-80-40-100-60-110 M6-30 C20-80 40-100 60-110" stroke="{dark}" stroke-width="4" fill="none" stroke-linecap="round"/></g>')
    return wrap(d, "".join(b))


# ---------------------------------------------------------------- g4 fern fronds
def g4(c):
    bg = mix(c, "#0d1a0b", .55)
    b = [f'<rect width="600" height="600" fill="{bg}"/>']

    def frond(x, y, ang, length, col, w):
        out = []
        rad = math.radians(ang)
        dx, dy = math.cos(rad), math.sin(rad)
        nx, ny = -dy, dx
        out.append(f'<path d="M{x} {y} L{x + dx * length:.0f} {y + dy * length:.0f}" stroke="{col}" stroke-width="{w}" stroke-linecap="round"/>')
        n = 18
        for i in range(1, n):
            t = i / n
            px, py = x + dx * length * t, y + dy * length * t
            leaf = (1 - t) * 70 + 8
            for side in (1, -1):
                ex = px + (nx * side * .9 + dx * .45) * leaf
                ey = py + (ny * side * .9 + dy * .45) * leaf
                out.append(f'<path d="M{px:.0f} {py:.0f} Q{(px + ex) / 2 + nx * side * 6:.0f} {(py + ey) / 2 + ny * side * 6:.0f} {ex:.0f} {ey:.0f}" stroke="{col}" stroke-width="{max(3, w * (1 - t) * 1.6):.1f}" stroke-linecap="round" fill="none"/>')
        return "".join(out)

    b.append(frond(-20, 640, -58, 560, mix(c, "#0b1609", .35), 6))
    b.append(frond(620, 660, -118, 600, mix(c, "#0b1609", .2), 6))
    b.append(frond(300, 640, -88, 520, c, 7))
    b.append(frond(140, 660, -70, 430, mix(c, "#cfe7a8", .3), 5))
    b.append(frond(470, 650, -104, 420, mix(c, "#cfe7a8", .45), 5))
    rnd = random.Random(9)
    for _ in range(22):
        x, y, r = rnd.uniform(40, 560), rnd.uniform(60, 520), rnd.uniform(3, 7)
        b.append(f'<circle cx="{x:.0f}" cy="{y:.0f}" r="{r:.1f}" fill="#eaf6d8" opacity=".75"/>')
        b.append(f'<circle cx="{x - r * .3:.0f}" cy="{y - r * .3:.0f}" r="{r * .35:.1f}" fill="#fff"/>')
    return wrap("", "".join(b))


# ---------------------------------------------------------------- g5 city at night
def g5(c):
    d = (f'<linearGradient id="sk" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{mix(c, "#05051a", .6)}"/>'
         f'<stop offset="1" stop-color="{mix(c, "#c890c8", .25)}"/></linearGradient>')
    b = [f'<rect width="600" height="600" fill="url(#sk)"/>',
         f'<circle cx="460" cy="130" r="40" fill="#f6eed8"/><circle cx="478" cy="118" r="40" fill="{mix(c, "#05051a", .55)}"/>']
    rnd = random.Random(5)
    for layer, (base, tone) in enumerate([(430, .35), (480, .6), (540, .8)]):
        x = -10
        while x < 610:
            w = rnd.randint(40, 90)
            h = rnd.randint(90, 280) - layer * 40
            col = mix(c, "#04040e", tone)
            top = base - h
            b.append(f'<rect x="{x}" y="{top}" width="{w}" height="{600 - top}" fill="{col}"/>')
            if layer == 2:
                for wy in range(top + 14, 600, 18):
                    for wx in range(x + 8, x + w - 8, 14):
                        if rnd.random() < .28:
                            b.append(f'<rect x="{wx}" y="{wy}" width="6" height="9" fill="#ffd98a" opacity="{rnd.uniform(.55, 1):.2f}"/>')
            x += w + rnd.randint(0, 8)
    return wrap(d, "".join(b), .1)


# ---------------------------------------------------------------- g6 globe and clock hand
def g6(c):
    bg = mix(c, "#f6e9c8", .62)
    b = [f'<rect width="600" height="600" fill="{bg}"/>']
    ink = mix(c, "#22170a", .55)
    b.append(f'<circle cx="300" cy="300" r="210" fill="{c}"/>')
    b.append(f'<circle cx="300" cy="300" r="210" fill="none" stroke="{ink}" stroke-width="5"/>')
    for k in range(1, 6):
        rx = 210 * math.cos(math.radians(k * 15))
        b.append(f'<ellipse cx="300" cy="300" rx="{rx:.0f}" ry="210" fill="none" stroke="{ink}" stroke-width="2" opacity=".7"/>')
    for k in range(-3, 4):
        y = 300 + 210 * math.sin(math.radians(k * 22))
        half = 210 * math.cos(math.radians(k * 22))
        b.append(f'<ellipse cx="300" cy="{y:.0f}" rx="{half:.0f}" ry="{half * .14:.0f}" fill="none" stroke="{ink}" stroke-width="2" opacity=".7"/>')
    # a hand like a clock's, pointing to noon
    b.append(f'<path d="M300 300 L292 150 L300 100 L308 150Z" fill="#f8efd8" stroke="{ink}" stroke-width="3"/>')
    b.append(f'<path d="M300 300 L380 350" stroke="#f8efd8" stroke-width="10" stroke-linecap="round"/>')
    b.append(f'<circle cx="300" cy="300" r="14" fill="{ink}"/>')
    for k in range(12):
        a = math.radians(k * 30)
        b.append(f'<rect x="297" y="56" width="6" height="{24 if k % 3 == 0 else 12}" fill="{ink}" transform="rotate({k * 30} 300 300)"/>')
    return wrap("", "".join(b), .12)


DRAW = {"a1": a1, "a2": a2, "a3": a3, "a4": a4, "a5": a5, "a6": a6, "a7": a7,
        "g1": g1, "g2": g2, "g3": g3, "g4": g4, "g5": g5, "g6": g6}

if __name__ == "__main__":
    OUT.mkdir(exist_ok=True)
    for key, fn in DRAW.items():
        (OUT / f"{key}.svg").write_text(fn(MAIN[key][0]), encoding="utf-8")
    print("wrote", len(DRAW), "covers to", OUT)
