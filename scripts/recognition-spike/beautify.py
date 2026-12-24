"""Offline beautification prototype (spike): typeset recognised ink in an OFL font, in place.

usage: python beautify.py <font-dir> <out-dir> <set.json> <results.json> <stress.json> <stress-results.json>
The font directory must hold Kalam-Regular.ttf, PatrickHand-Regular.ttf and IndieFlower-Regular.ttf.
"""
import json
import statistics
import struct
import sys

from PIL import Image, ImageDraw, ImageFont

import layout

FONTS = ('Kalam-Regular.ttf', 'PatrickHand-Regular.ttf', 'IndieFlower-Regular.ttf')
K = 4  # pixels per page point
X_LETTERS = set('acemnorsuvwxz')


def name_table(path):
    """The font's own name records: 0 copyright, 1 family, 5 version, 13 licence, 14 licence URL."""
    d = open(path, 'rb').read()
    for i in range(struct.unpack('>H', d[4:6])[0]):
        tag, _, off, _ = struct.unpack('>4sIII', d[12 + 16 * i:28 + 16 * i])
        if tag != b'name':
            continue
        _, count, strings = struct.unpack('>HHH', d[off:off + 6])
        out = {}
        for k in range(count):
            platform, _, _, nid, length, at = struct.unpack('>6H', d[off + 6 + 12 * k:off + 18 + 12 * k])
            raw = d[off + strings + at:off + strings + at + length]
            if platform == 3:
                out[nid] = raw.decode('utf-16be')
        return out


def metrics(font_path):
    """x-height of the font, in em."""
    return -ImageFont.truetype(font_path, 1000).getbbox('x', anchor='ls')[1] / 1000


def even_spacing(placed, groups, strokes, font_path, intensity):
    """Moves each word of a line towards equal gaps (intensity 1) or leaves it on its ink (0)."""
    spans = [(min(layout.box(strokes[i])[0] for i in g), max(layout.box(strokes[i])[2] for i in g)) for g in groups]
    gap = statistics.median(b[0] - a[1] for a, b in zip(spans, spans[1:]))
    f = ImageFont.truetype(font_path, 1000)
    out, cursor = [], placed[0][1][1]
    for word, (size, left, base, stretch) in placed:
        out.append((word, (size, left + (cursor - left) * intensity, base, stretch)))
        cursor += f.getlength(word) / 1000 * size * stretch + gap
    return out


def place(strokes, text, font_path, snap=1.0):
    """Returns (font size, left, baseline) in page points, and the horizontal stretch.

    Size comes from the x-height when the word has x-height letters, else from the cap height.
    snap 0..1 pulls the typeset width towards the font's own width (1) or the ink width (0).
    """
    y, _, xh = layout.baseline(strokes, slope=False)
    boxes = [layout.box(s) for s in strokes]
    left, top, right = min(b[0] for b in boxes), min(b[1] for b in boxes), max(b[2] for b in boxes)
    font_x = metrics(font_path)
    if X_LETTERS & set(text):
        size = xh / font_x
    else:
        # digits and capitals: match the height of this very text above the baseline
        size = (y - top) / (-ImageFont.truetype(font_path, 1000).getbbox(text, anchor='ls')[1] / 1000)
    f = ImageFont.truetype(font_path, 1000)
    box = f.getbbox(text, anchor='ls')
    natural = (box[2] - box[0]) / 1000 * size
    fit = max(.8, min(1.25, (right - left) / natural))
    stretch = fit + (1 - fit) * snap
    return size, left, y, stretch


def paint_text(image, text, font_path, size, left, base, stretch, origin, color):
    f = ImageFont.truetype(font_path, max(4, round(size * K)))
    x0, y0, x1, y1 = f.getbbox(text, anchor='ls')
    layer = Image.new('L', (x1 - x0 + 4, y1 - y0 + 4), 0)
    ImageDraw.Draw(layer).text((2 - x0, 2 - y0), text, font=f, fill=255, anchor='ls')
    layer = layer.resize((max(1, round(layer.width * stretch)), layer.height), Image.LANCZOS)
    at = (round((left - origin[0]) * K) - 2, round((base - origin[1]) * K) + y0 - 2)
    image.paste(color, at, layer)


def paint_ink(draw, strokes, origin, color):
    for s in strokes:
        draw.line([((p[0] - origin[0]) * K, (p[1] - origin[1]) * K) for p in s], fill=color, width=5, joint='curve')


def figure(rows, font_dir, path, font_names, snap):
    """rows: (label, sample, recognised words). Columns: ink, one per font, overlay of the first."""
    width = max(max(p[0] for s in r[1]['strokes'] for p in s) - 30 for r in rows) + 20
    cell, rh = int(width * K), 62 * K
    columns = ['original ink'] + [n.split('-')[0] for n in font_names] + ['overlay']
    image = Image.new('RGB', (cell * len(columns), rh * len(rows) + 40), 'white')
    draw = ImageDraw.Draw(image)
    label = ImageFont.load_default(22)
    for c, title in enumerate(columns):
        draw.text((c * cell + 10, 8), title, fill=(180, 0, 0), font=label)
    for r, (note, sample, words) in enumerate(rows):
        top = 40 + r * rh
        tile_origin = (30, 60)
        groups = layout.truth(sample)
        for c in range(len(columns)):
            tile = Image.new('RGB', (cell, rh), 'white')
            td = ImageDraw.Draw(tile)
            td.line([(0, (100 - 60) * K), (cell, (100 - 60) * K)], fill=(205, 220, 240), width=2)
            if c == 0 or c == len(columns) - 1:
                paint_ink(td, sample['strokes'], tile_origin, 'black' if c == 0 else (190, 190, 190))
            if c:
                name = font_names[0 if c == len(columns) - 1 else c - 1]
                font = f'{font_dir}/{name}'
                placed = []
                if len(words) == len(groups):
                    placed = [(w, place([sample['strokes'][i] for i in g], w, font, snap)) for w, g in zip(words, groups)]
                else:
                    placed = [(' '.join(words), place(sample['strokes'], ' '.join(words), font, snap))]
                if len(placed) > 1:  # a line shares one size and one baseline
                    size = statistics.median(p[1][0] for p in placed)
                    base = statistics.median(p[1][2] for p in placed)
                    placed = [(w, (size, p[1], base, p[3])) for w, p in placed]
                    placed = even_spacing(placed, groups, sample['strokes'], font, 1.0)
                for w, (size, left, base, stretch) in placed:
                    paint_text(tile, w, font, size, left, base, stretch, tile_origin,
                               (0, 90, 200) if c == len(columns) - 1 else (0, 0, 0))
            td.text((10, rh - 28), note if c == 0 else '', fill=(120, 120, 120), font=label)
            image.paste(tile, (c * cell, top))
        draw.line([(0, top), (image.width, top)], fill=(220, 220, 220))
    image.save(path)


def main():
    font_dir, out_dir = sys.argv[1], sys.argv[2]
    samples = json.load(open(sys.argv[3])) + json.load(open(sys.argv[5]))
    results = [r for p in (sys.argv[4], sys.argv[6]) for r in json.load(open(p, encoding='utf-8-sig'))]

    def pick(text, style):
        for s, r in zip(samples, results):
            if s['text'] == text and s['style'] == style:
                return (f'{style}: read as "{r["rec"]}"', s, r['rec'].split())

    figure([pick(*p) for p in (('jumping', 'neat'), ('physics', 'messy'), ('energy', 'right'),
                               ('chapter', 'left'), ('31415', 'neat'), ('India', 'messy'),
                               ('because', 'rough'))],
           font_dir, f'{out_dir}/beautify-words.png', FONTS, snap=.5)
    figure([pick(*p) for p in (('what is the derivative', 'messy'), ('meeting moved to Friday', 'messy'))],
           font_dir, f'{out_dir}/beautify-lines.png', FONTS[:2], snap=.5)
    for name in FONTS:
        n = name_table(f'{font_dir}/{name}')
        print(name, '\n  family:', n.get(1), '| version:', n.get(5), '\n  copyright:', n.get(0),
              '\n  licence:', n.get(13), '\n  url:', n.get(14))


if __name__ == '__main__':
    main()
