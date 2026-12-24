"""Synthetic handwriting-like strokes for the recognition spike (not part of the app).

Glyph skeletons are our own. Units: x-height = 1, baseline = 0, y up.
In a glyph, '/' separates strokes and '|' marks a sharp corner inside a stroke.
usage: python synth.py <out.json> [sheet.png]
"""
import json
import math
import random
import sys

G = {
    'a': (1.0, ".85,.8 .5,1 .15,.75 .1,.4 .25,.05 .55,.05 .85,.35|.88,1|.85,.3 .9,.05 1,.1"),
    'b': (.9, ".1,2|.1,0|.12,.6 .4,1 .75,.85 .82,.45 .65,.08 .35,0 .1,.15"),
    'c': (.8, ".75,.82 .5,1 .18,.8 .08,.45 .22,.1 .5,0 .78,.18"),
    'd': (.95, ".8,.75 .5,1 .15,.75 .1,.4 .25,.05 .55,.05 .8,.35|.85,2|.85,0"),
    'e': (.85, ".12,.5|.78,.55 .7,.9 .45,1 .18,.8 .1,.45 .25,.1 .55,0 .8,.2"),
    'f': (.6, ".65,1.9 .45,2 .3,1.7 .28,1|.28,0/.05,1|.6,1"),
    'g': (.95, ".8,.8 .5,1 .15,.75 .12,.4 .3,.08 .6,.12 .82,.45|.85,1|.82,-.5 .6,-.95 .25,-.8"),
    'h': (.9, ".1,2|.1,0|.12,.6 .4,.98 .7,.9 .78,.6|.78,0"),
    'i': (.35, ".18,1|.18,0/.18,1.4|.2,1.48"),
    'j': (.45, ".3,1|.3,-.5 .15,-.95 -.15,-.8/.3,1.4|.32,1.48"),
    'k': (.8, ".1,2|.1,0/.7,1|.12,.4|.32,.55|.75,0"),
    'l': (.35, ".15,2|.15,.3 .2,.05 .35,.05"),
    'm': (1.3, ".1,1|.1,0|.12,.65 .35,.98 .58,.85 .62,.55|.62,0|.64,.65 .87,.98 1.1,.85 1.14,.55|1.14,0"),
    'n': (.9, ".1,1|.1,0|.12,.6 .4,.98 .7,.9 .78,.6|.78,0"),
    'o': (.9, ".5,1 .18,.82 .08,.45 .22,.1 .5,0 .78,.18 .85,.55 .72,.9 .48,1"),
    'p': (.9, ".1,1|.1,-1|.12,.6 .4,1 .75,.85 .82,.45 .65,.08 .35,0 .12,.2"),
    'q': (.95, ".8,.75 .5,1 .15,.75 .1,.4 .25,.05 .55,.05 .8,.35|.83,1|.83,-1|1,-.75"),
    'r': (.65, ".1,1|.1,0|.12,.55 .35,.95 .65,.92"),
    's': (.75, ".68,.85 .42,1 .15,.82 .2,.6 .45,.5 .68,.35 .65,.1 .4,0 .1,.12"),
    't': (.65, ".28,1.65|.28,.3 .38,.03 .62,.1/.04,1.1|.6,1.1"),
    'u': (.9, ".1,1|.1,.35 .22,.05 .45,.02 .68,.2 .78,.5|.78,1|.78,.25 .85,.02 .95,.08"),
    'v': (.8, ".05,1|.4,0|.75,1"),
    'w': (1.2, ".05,1|.3,0|.58,.8|.86,0|1.12,1"),
    'x': (.8, ".08,1|.72,0/.72,1|.08,0"),
    'y': (.8, ".08,1|.42,.05/.75,1|.42,.05|.18,-.75 -.02,-.95"),
    'z': (.8, ".1,1|.72,1|.08,0|.75,0"),
    '0': (1.0, ".5,2 .2,1.65 .1,1 .2,.35 .5,0 .78,.35 .88,1 .78,1.65 .48,2"),
    '1': (.6, ".08,1.55|.4,2|.4,0"),
    '2': (1.0, ".15,1.6 .35,1.95 .7,1.9 .82,1.55 .65,1.1|.1,0|.88,0"),
    '3': (.95, ".15,1.8 .5,2 .8,1.7 .65,1.25 .35,1.08|.7,.95 .85,.55 .68,.12 .35,0 .1,.2"),
    '4': (1.0, ".65,2|.08,.65|.92,.65/.68,1.35|.68,0"),
    '5': (.95, ".8,2|.22,2|.16,1.15 .5,1.3 .8,1.05 .85,.55 .62,.1 .3,0 .1,.18"),
    '6': (.95, ".72,1.95 .35,1.5 .12,.8 .2,.2 .5,0 .8,.25 .82,.7 .55,.95 .18,.7"),
    '7': (.9, ".1,2|.85,2|.35,0"),
    '8': (.95, ".5,1.05 .2,1.35 .25,1.85 .52,2 .78,1.82 .75,1.4 .5,1.05 .18,.65 .18,.2 .5,0 .82,.2 .82,.65 .5,1.05"),
    '9': (.95, ".82,1.55 .55,1.95 .2,1.8 .15,1.35 .4,1.05 .7,1.2 .82,1.55|.82,2|.72,0"),
    'A': (1.2, ".05,0|.55,2|1.1,0/.25,.7|.88,.7"),
    'B': (1.05, ".1,2|.1,0/.1,2|.6,1.95 .82,1.6 .65,1.15 .1,1.05|.65,1 .95,.6 .75,.1 .1,0"),
    'C': (1.15, "1.0,1.65 .7,2 .3,1.8 .1,1.1 .2,.4 .55,0 .95,.15 1.05,.4"),
    'D': (1.15, ".1,2|.1,0/.1,2|.6,1.9 1.0,1.4 1.0,.65 .65,.1 .1,0"),
    'E': (.95, ".85,2|.1,2|.1,0|.85,0/.1,1.05|.7,1.05"),
    'F': (.9, ".85,2|.1,2|.1,0/.1,1.05|.7,1.05"),
    'G': (1.2, "1.0,1.7 .7,2 .3,1.8 .1,1.1 .2,.35 .55,0 .9,.15 1.05,.5|1.05,.85|.65,.85"),
    'H': (1.1, ".1,2|.1,0/.95,2|.95,0/.1,1|.95,1"),
    'I': (.7, ".35,2|.35,0/.08,2|.62,2/.08,0|.62,0"),
    'J': (.85, ".7,2|.7,.5 .5,.05 .25,.05 .08,.4"),
    'K': (1.0, ".1,2|.1,0/.9,2|.12,.9/.38,1.15|.95,0"),
    'L': (.85, ".1,2|.1,0|.8,0"),
    'M': (1.35, ".1,0|.15,2|.65,.7|1.15,2|1.22,0"),
    'N': (1.15, ".1,0|.1,2|.98,0|.98,2"),
    'O': (1.25, ".62,2 .25,1.75 .1,1.05 .25,.3 .62,0 .98,.28 1.12,1 .98,1.72 .6,2"),
    'P': (1.0, ".1,2|.1,0/.1,2|.65,1.95 .9,1.55 .7,1.1 .1,.98"),
    'Q': (1.25, ".62,2 .25,1.75 .1,1.05 .25,.3 .62,0 .98,.28 1.12,1 .98,1.72 .6,2/.7,.55|1.15,-.1"),
    'R': (1.05, ".1,2|.1,0/.1,2|.65,1.95 .9,1.55 .7,1.15 .1,1.02|.95,0"),
    'S': (1.0, ".85,1.75 .55,2 .2,1.8 .18,1.4 .5,1.1 .82,.85 .88,.4 .6,.03 .3,0 .08,.25"),
    'T': (1.0, ".5,2|.5,0/.04,2|.96,2"),
    'U': (1.1, ".1,2|.1,.65 .25,.15 .55,0 .85,.18 .98,.65|.98,2"),
    'V': (1.1, ".05,2|.55,0|1.05,2"),
    'W': (1.55, ".05,2|.4,0|.77,1.5|1.14,0|1.5,2"),
    'X': (1.05, ".08,2|.95,0/.95,2|.08,0"),
    'Y': (1.05, ".05,2|.52,1.05|1.0,2/.52,1.05|.52,0"),
    'Z': (1.0, ".1,2|.9,2|.08,0|.92,0"),
    '.': (.3, ".12,.02|.14,.06"),
    ',': (.3, ".18,.1|.05,-.3"),
    '?': (.8, ".1,1.65 .35,2 .7,1.85 .72,1.45 .42,1.05|.4,.55/.4,.05|.42,.1"),
}


def spline(pts, step=.06):
    if len(pts) == 2:
        (ax, ay), (bx, by) = pts
        n = max(1, int(math.hypot(bx - ax, by - ay) / step))
        return [(ax + (bx - ax) * i / n, ay + (by - ay) * i / n) for i in range(n + 1)]
    p = [pts[0]] + pts + [pts[-1]]
    out = []
    for i in range(1, len(p) - 2):
        n = max(2, int(math.dist(p[i], p[i + 1]) / step))
        for j in range(n):
            t = j / n
            out.append(tuple(
                .5 * (2 * p[i][k] + (p[i + 1][k] - p[i - 1][k]) * t
                      + (2 * p[i - 1][k] - 5 * p[i][k] + 4 * p[i + 1][k] - p[i + 2][k]) * t * t
                      + (3 * p[i][k] - p[i - 1][k] - 3 * p[i + 1][k] + p[i + 2][k]) * t ** 3)
                for k in (0, 1)))
    out.append(pts[-1])
    return out


def glyph(ch):
    width, src = G[ch]
    strokes = []
    for s in src.split('/'):
        out = []
        for seg in _segments(s):
            part = spline(seg)
            out += part[1:] if out else part
        strokes.append(out)
    return width, strokes


def _segments(s):
    """Splits a stroke at corners; the corner point ends one segment and starts the next."""
    tokens = s.replace('|', ' | ').split()
    segments, current = [], []
    for i, tok in enumerate(tokens):
        if tok == '|':
            if len(current) > 1:
                segments.append(current)
                current = [current[-1]]
            continue
        current.append(tuple(float(v) for v in tok.split(',')))
    if len(current) > 1:
        segments.append(current)
    return segments


# letter gap and word gap are in x-heights
STYLES = {
    'neat': dict(slant=0, jitter=.015, size=.02, base=.015, gap=.22, space=1.1),
    'messy': dict(slant=0, jitter=.075, size=.17, base=.16, gap=.14, space=.85),
    'right': dict(slant=18, jitter=.03, size=.05, base=.04, gap=.2, space=1.0),
    'left': dict(slant=-18, jitter=.03, size=.05, base=.04, gap=.2, space=1.0),
}


def write(text, style, seed, xh=14.0, x0=40.0, y0=100.0):
    """Returns (strokes, word index per stroke). Points are [x, y, pressure, ms]."""
    s = STYLES[style]
    r = random.Random(seed)
    strokes, words = [], []
    x, t, word = 0.0, 0.0, 0
    lean = math.tan(math.radians(s['slant']))
    for ch in text:
        if ch == ' ':
            x += s['space'] * r.uniform(.8, 1.2)
            t += r.uniform(280, 700)
            word += 1
            continue
        width, glyph_strokes = glyph(ch)
        scale = 1 + r.gauss(0, s['size'])
        dy = r.gauss(0, s['base'])
        for g in glyph_strokes:
            # Low-frequency wobble: a random offset at both ends, blended along the stroke.
            ax, ay, bx, by = (r.gauss(0, s['jitter']) for _ in range(4))
            pts = []
            for i, (px, py) in enumerate(g):
                f = i / max(1, len(g) - 1)
                px = px * scale + ax * (1 - f) + bx * f + r.gauss(0, s['jitter'] * .15)
                py = py * scale + ay * (1 - f) + by * f + r.gauss(0, s['jitter'] * .15) + dy
                px += x + lean * py
                pts.append([round(x0 + px * xh, 2), round(y0 - py * xh, 2),
                            round(r.uniform(.4, .7), 4), int(t)])
                t += r.uniform(6, 11)
            strokes.append(pts)
            words.append(word)
            t += r.uniform(60, 210)  # pen lift inside a word
        x += width * scale + s['gap'] * r.uniform(.6, 1.4)
    return strokes, words


WORDS = ['hello', 'notes', 'quick', 'brown', 'jumping', 'energy', 'physics', 'matrix',
         'Monday', 'India', 'chapter', 'solve', 'because', 'minimum']
SENTENCES = ['the cat sat on the mat', 'Revise chapter five today', 'water boils at 100 degrees',
             'what is the derivative', 'meeting moved to Friday', 'Please bring your notebook']
NUMBERS = ['42', '1234', '9081', '2026', '31415', '700']


def test_set():
    out = []
    for category, texts in (('word', WORDS), ('sentence', SENTENCES), ('number', NUMBERS)):
        for style in STYLES:
            for text in texts:
                strokes, words = write(text, style, f'{style}:{text}')
                out.append(dict(category=category, style=style, text=text,
                                strokes=strokes, words=words))
    return out


def sheet(samples, path):
    from PIL import Image, ImageDraw
    pick = [s for s in samples if s['text'] in ('jumping', 'Revise chapter five today', '31415')]
    k = 3
    im = Image.new('RGB', (1500, 100 * len(pick)), 'white')
    d = ImageDraw.Draw(im)
    for row, s in enumerate(pick):
        for st in s['strokes']:
            d.line([(p[0] * k - 60, (p[1] - 100) * k + 70 + row * 100) for p in st], fill='black', width=3)
        d.text((1400, row * 100 + 60), s['style'], fill='red')
    im.save(path)


if __name__ == '__main__':
    samples = test_set()
    json.dump(samples, open(sys.argv[1], 'w'))
    if len(sys.argv) > 2:
        sheet(samples, sys.argv[2])
    print(len(samples), 'samples')
