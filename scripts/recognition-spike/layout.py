"""Word boundaries and baseline detection (spike).

usage: python layout.py set.json stress.json [results.json stress-results.json]
"""
import json
import statistics
import sys


def box(stroke):
    xs, ys = [p[0] for p in stroke], [p[1] for p in stroke]
    return min(xs), min(ys), max(xs), max(ys)


def x_height_guess(strokes):
    """Causal size estimate: median height of the strokes that are not dots or bars."""
    heights = [b[3] - b[1] for b in map(box, strokes) if b[3] - b[1] > 4]
    return statistics.median(heights) if heights else 14.0


def segment(strokes, k):
    """Causal: a stroke starts a new word when it is more than k x-heights right of the current word.
    A stroke that falls inside an earlier word (late dot or bar) joins that word."""
    words = []  # [x0, x1, [stroke indices]]
    for i, s in enumerate(strokes):
        x0, _, x1, _ = box(s)
        xh = x_height_guess(strokes[:i + 1])
        for w in reversed(words):
            if x0 <= w[1] + k * xh and x1 >= w[0] - k * xh:
                w[0], w[1] = min(w[0], x0), max(w[1], x1)
                w[2].append(i)
                break
        else:
            words.append([x0, x1, [i]])
    return [w[2] for w in words]


def truth(sample):
    groups = {}
    for i, w in enumerate(sample['words']):
        groups.setdefault(w, []).append(i)
    return list(groups.values())


def same(a, b):
    return sorted(map(sorted, a)) == sorted(map(sorted, b))


def extrema(strokes, sign):
    """Lowest (sign=1) or highest (sign=-1) turning points of every stroke, screen y down."""
    out = []
    for s in strokes:
        ys = [sign * p[1] for p in s]
        if len(s) < 3 or max(ys) - min(ys) < 3:
            continue
        found = []
        for i, y in enumerate(ys):
            window = ys[max(0, i - 3):i + 4]
            if y == max(window) and (not found or i - found[-1] > 3) and y > (max(ys) + min(ys)) / 2:
                found.append(i)
        out += [(s[i][0], s[i][1]) for i in found]
    return out


def densest(values, width):
    """Centre of the densest window: ignores descenders and ascenders."""
    best = max(values, key=lambda v: sum(abs(u - v) <= width for u in values))
    near = [u for u in values if abs(u - best) <= width]
    return statistics.median(near)


def baseline(strokes, slope=True):
    """Returns (baseline y at the word's centre, slope, x-height)."""
    guess = x_height_guess(strokes)
    low = extrema(strokes, 1)
    if not low:
        y = max(box(s)[3] for s in strokes)
        return y, 0.0, guess
    cx = (min(p[0] for p in low) + max(p[0] for p in low)) / 2
    y = densest([p[1] for p in low], .2 * guess)
    m = 0.0
    near = [p for p in low if abs(p[1] - y) < .45 * guess]
    # a slope needs a long enough run of points, or noise dominates
    if slope and len(near) >= 5 and max(p[0] for p in near) - min(p[0] for p in near) > 4 * guess:
        pairs = [(b[1] - a[1]) / (b[0] - a[0]) for a in near for b in near if b[0] - a[0] > 2 * guess]
        if pairs:
            m = statistics.median(pairs)
            y = statistics.median(p[1] - m * (p[0] - cx) for p in near)
    tops = [y - p[1] for p in extrema(strokes, -1) if y - p[1] > .4 * guess]
    if not tops:
        return y, m, guess
    # x-height is the lower cluster of tops; ascenders and capitals sit well above it
    low_tops = sorted(tops)[:max(1, int(len(tops) * .75))]
    return y, m, densest(low_tops, .2 * guess)


if __name__ == '__main__':
    sets = [json.load(open(p)) for p in sys.argv[1:3]]
    sentences = [s for st in sets for s in st if s['category'] == 'sentence']
    styles = list(dict.fromkeys(s['style'] for s in sentences))
    print('spatial gap rule: sentences segmented exactly')
    print('k     ' + ' '.join(f'{s:>7}' for s in styles) + '   all')
    for k in (.2, .35, .5, .65, .8, 1.0):
        ok = {st: [same(segment(s['strokes'], k), truth(s)) for s in sentences if s['style'] == st] for st in styles}
        print(f'{k:<5} ' + ' '.join(f'{sum(v):>4}/{len(v)}' for v in ok.values())
              + f'  {sum(map(sum, ok.values()))}/{len(sentences)}')

    if len(sys.argv) > 4:
        found = [r for p in sys.argv[3:5] for r in json.load(open(p, encoding='utf-8-sig'))]
        everything = [s for st in sets for s in st]
        print('\nInkAnalyzer word grouping: sentences segmented exactly')
        for st in styles:
            v = [same(r['anaGroups'], truth(s)) for s, r in zip(everything, found)
                 if s['category'] == 'sentence' and s['style'] == st]
            print(f'  {st:7} {sum(v)}/{len(v)}')

    # words were generated with the baseline at y = 100 and an x-height of 14
    print('\nbaseline and x-height error, % of true x-height (median / worst)')
    for st in styles:
        rows = [s for part in sets for s in part if s['style'] == st and s['category'] == 'word']
        by, xh = [], []
        for s in rows:
            y, _, h = baseline(s['strokes'], slope=False)
            by.append(100 * abs(y - 100) / 14)
            xh.append(100 * abs(h - 14) / 14)
        print(f'  {st:7} baseline {statistics.median(by):4.0f} / {max(by):4.0f}   '
              f'x-height {statistics.median(xh):4.0f} / {max(xh):4.0f}')
