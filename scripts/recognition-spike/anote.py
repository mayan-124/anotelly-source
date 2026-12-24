"""Reads the strokes of an .anote notebook (spike, not part of the app).

usage: python anote.py <file.anote> <out.json> [sheet.png]
Output: one entry per page, strokes as [[x, y, pressure, ms], ...] with ms counted from the first
stroke. Stroke start times are estimated from the addStroke operation (written at pen lift) minus
the stroke's duration. Only strokes still on the page are exported.
"""
import io
import json
import struct
import sys
import zipfile


def varint(f):
    shift = value = 0
    while True:
        b = f.read(1)[0]
        value |= (b & 0x7F) << shift
        if b < 0x80:
            return value
        shift += 7


def signed(f):
    n = varint(f)
    return (n >> 1) ^ -(n & 1)


def string(f):
    return f.read(varint(f)).decode()


def stroke(body):
    f = io.BytesIO(body)
    sid, brush = string(f), string(f)
    f.read(4)
    width = struct.unpack('<f', f.read(4))[0]
    raw = [0] * 6
    points = []
    for _ in range(varint(f)):
        raw = [v + signed(f) for v in raw]
        points.append([raw[0] / 100, raw[1] / 100, raw[2] / 10000, raw[5]])
    return dict(id=sid, brush=brush, width=round(width, 2), points=points)


def blob(data):
    f = io.BytesIO(data)
    assert f.read(4) == b'ANSK'
    f.read(2)
    out = []
    for _ in range(varint(f)):
        out.append(stroke(f.read(varint(f))))
        f.read(4)
    return out


def added_at(log):
    """stroke id -> timestamp (ms) of its addStroke operation."""
    f = io.BytesIO(log)
    assert f.read(4) == b'ANOL'
    f.read(1)
    out = {}
    while f.tell() < len(log):
        e = io.BytesIO(f.read(varint(f)))
        f.read(4)
        kind = e.read(1)[0]
        string(e)
        varint(e)
        when = varint(e)
        if kind == 1:
            string(e)
            out.setdefault(stroke(e.read(varint(e)))['id'], when)
    return out


def load(path):
    with zipfile.ZipFile(path) as z:
        times = added_at(z.read('oplog.bin'))
        pages = []
        for name in z.namelist():
            if not name.endswith('.strokes'):
                continue
            strokes = blob(z.read(name))
            for s in strokes:
                end = times.get(s['id'])
                s['start'] = None if end is None else end - s['points'][-1][3]
            known = [s['start'] for s in strokes if s['start'] is not None]
            zero = min(known, default=0)
            for s in strokes:
                s['start'] = None if s['start'] is None else s['start'] - zero
                s['points'] = [[x, y, p, (s['start'] or 0) + t] for x, y, p, t in s['points']]
            pages.append(dict(page=name.split('/')[-1][:-8], strokes=strokes))
    return pages


def sheet(pages, path, scale=2.0):
    from PIL import Image, ImageDraw
    strokes = [s for p in pages for s in p['strokes']]
    xs = [q[0] for s in strokes for q in s['points']]
    ys = [q[1] for s in strokes for q in s['points']]
    x0, y0 = min(xs) - 20, min(ys) - 20
    im = Image.new('RGB', (int((max(xs) - x0 + 20) * scale), int((max(ys) - y0 + 20) * scale)), 'white')
    d = ImageDraw.Draw(im)
    for i, s in enumerate(strokes):
        pts = [((q[0] - x0) * scale, (q[1] - y0) * scale) for q in s['points']]
        d.line(pts if len(pts) > 1 else pts * 2, fill='black', width=2)
        d.text((pts[0][0], pts[0][1] - 10), str(i), fill=(200, 60, 60))
    im.save(path)


if __name__ == '__main__':
    pages = load(sys.argv[1])
    json.dump(pages, open(sys.argv[2], 'w'))
    if len(sys.argv) > 3:
        sheet(pages, sys.argv[3])
    for p in pages:
        print(p['page'], len(p['strokes']), 'strokes',
              sorted({s['brush'] for s in p['strokes']}),
              'untimed', sum(s['start'] is None for s in p['strokes']))
