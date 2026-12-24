"""Real handwriting: builds test sets, scores them and tries the word-boundary rules (spike).

usage: python real.py sets <strokes.json from anote.py> <labels.json> <outdir>
       python real.py report <outdir>

labels.json: {"rows": [[{"text": "Zora Quill", "style": "joined", "words": [[1], [2]]}, ...]]}
Stroke numbers are positions on the page (see anote.py's sheet image). Strokes that no label
names are left out. The labels describe private handwriting, so keep them out of the repository.
"""
import json
import math
import os
import statistics
import sys

from layout import segment, x_height_guess


def distance(a, b):  # score.py runs on import, so its function is repeated here
    row = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        prev, row[0] = row[0], i
        for j, cb in enumerate(b, 1):
            prev, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, prev + (ca != cb))
    return row[-1]


def pts(strokes, ids):
    return [strokes[i]['points'] for i in ids]


def sample(strokes, category, style, text, groups):
    ids = sorted(i for g in groups for i in g)
    owner = {i: w for w, g in enumerate(groups) for i in g}
    return dict(category=category, style=style, text=text, ids=ids,
                strokes=pts(strokes, ids), words=[owner[i] for i in ids])


def sets(strokes_path, labels_path, out):
    strokes = json.load(open(strokes_path))[0]['strokes']
    labels = json.load(open(labels_path))['rows']
    lines, words, rows = [], [], []
    for row in labels:
        for line in row:
            lines.append(sample(strokes, 'line', line['style'], line['text'], line['words']))
            for text, group in zip(line['text'].split(), line['words']):
                words.append(sample(strokes, 'word', line['style'], text, [group]))
        rows.append(sample(strokes, 'sentence', 'row', ' '.join(l['text'] for l in row),
                           [g for l in row for g in l['words']]))
    for name, data in (('lines', lines), ('words', words), ('rows', rows)):
        json.dump(data, open(f'{out}/{name}.json', 'w'))
    with open(f'{out}/jna.tsv', 'w') as f:
        for s in lines:
            f.write(s['text'] + '\t' + ';'.join(
                ' '.join(f'{p[0]},{p[1]}' for p in stroke) for stroke in s['strokes']) + '\n')
    print(len(lines), 'lines', len(words), 'words', len(rows), 'rows')


def errors(pairs, fold=False):
    f = str.lower if fold else str
    wrong = sum(distance(f(got), f(want)) for got, want in pairs)
    chars = sum(len(want) for _, want in pairs)
    return f'{100 * wrong / chars:.1f}%'


def same(a, b):
    return sorted(map(sorted, a)) == sorted(map(sorted, b))


def truth(s):
    groups = {}
    for i, w in enumerate(s['words']):
        groups.setdefault(w, []).append(i)
    return list(groups.values())


def pause(strokes, ms):
    groups = [[0]]
    for i in range(1, len(strokes)):
        if strokes[i][0][3] - strokes[i - 1][-1][3] > ms:
            groups.append([])
        groups[-1].append(i)
    return groups


def breaks(groups, n):
    """Positions i where stroke i starts a different word from stroke i - 1."""
    owner = {i: w for w, g in enumerate(groups) for i in g}
    return {i for i in range(1, n) if owner[i] != owner[i - 1]}


def rule_report(rows, name, rule):
    exact, found, missed, false, total = 0, 0, 0, 0, 0
    for s in rows:
        want, got = truth(s), rule(s['strokes'])
        exact += same(want, got)
        a, b = breaks(want, len(s['strokes'])), breaks(got, len(s['strokes']))
        found += len(a & b)
        missed += len(a - b)
        false += len(b - a)
        total += len(a)
    print(f'  {name:22} rows exact {exact}/{len(rows)}  breaks found {found}/{total}  '
          f'missed {missed}  false {false}')


def report(out):
    def load(name):
        return json.load(open(f'{out}/{name}', encoding='utf-8-sig'))

    for name in ('lines', 'words', 'rows'):
        if not os.path.exists(f'{out}/{name}-results.json'):
            continue
        res = load(f'{name}-results.json')
        for key, engine in (('rec', 'InkRecognizerContainer'), ('ana', 'InkAnalyzer')):
            print(f'\n== {name} / {engine}')
            for style in dict.fromkeys(r['style'] for r in res):
                part = [r for r in res if r['style'] == style]
                pairs = [(r[key], r['text']) for r in part]
                print(f"  {style:10} exact {sum(a == b for a, b in pairs)}/{len(pairs)}  "
                      f"any case {sum(a.lower() == b.lower() for a, b in pairs)}/{len(pairs)}  "
                      f"CER {errors(pairs)}  CER any case {errors(pairs, True)}")
            pairs = [(r[key], r['text']) for r in res]
            print(f'  all        CER {errors(pairs)}  any case {errors(pairs, True)}')
            for r in res:
                print(f"    {r['style']:10} {r['text']!r:30} -> {r[key]!r}")
        if name == 'words':
            top5 = sum(any(r['text'].lower() == c.lower() for c in sum(r['recAlternates'], []))
                       for r in res)
            print(f'  right word among the top five (any case): {top5}/{len(res)}')
        print('  latency median ms', {k: statistics.median(r[k] for r in res) for k in ('recMs', 'anaMs')})

    print('\n== writing speed (page units per second of pen-down time) and x-height')
    for style in ('joined', 'separate'):
        part = [s for s in load('lines.json') if s['style'] == style]
        length = sum(math.dist(a[:2], b[:2]) for s in part for k in s['strokes'] for a, b in zip(k, k[1:]))
        down = sum(k[-1][3] - k[0][3] for s in part for k in s['strokes']) / 1000
        print(f'  {style:9} {length / down:.0f} u/s, {sum(len(s["strokes"]) for s in part)} strokes, '
              f'median x-height guess {statistics.median(x_height_guess(s["strokes"]) for s in part):.0f}')

    rows = load('rows.json')
    inside, between = [], []
    for s in rows:
        b = breaks(truth(s), len(s['strokes']))
        for i in range(1, len(s['strokes'])):
            (between if i in b else inside).append(s['strokes'][i][0][3] - s['strokes'][i - 1][-1][3])
    for label, v in (('inside a word', inside), ('between words', between)):
        print(f'\npause {label}: n={len(v)} min {min(v)} median {statistics.median(v)} max {max(v)} ms')

    print('\n== word grouping on each handwritten row')
    for k in (.35, .5, .65, .8, 1.0):
        rule_report(rows, f'gap k={k}', lambda st: segment(st, k))
    for ms in (150, 200, 300, 500, 1000, 1500):
        rule_report(rows, f'pause > {ms} ms', lambda st: pause(st, ms))
    if os.path.exists(f'{out}/rows-results.json'):
        groups = iter(load('rows-results.json'))
        rule_report(rows, 'InkAnalyzer', lambda st: [g if isinstance(g, list) else [g]
                                                     for g in next(groups)['anaGroups']])


if __name__ == '__main__':
    if sys.argv[1] == 'sets':
        sets(*sys.argv[2:5])
    else:
        report(sys.argv[2])
