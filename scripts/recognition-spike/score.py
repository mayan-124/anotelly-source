"""Accuracy and latency tables from recognize.ps1 output. usage: python score.py results.json [-v]"""
import json
import statistics
import sys


def distance(a, b):
    row = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        prev, row[0] = row[0], i
        for j, cb in enumerate(b, 1):
            prev, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, prev + (ca != cb))
    return row[-1]


results = json.load(open(sys.argv[1], encoding='utf-8-sig'))
for engine, key, ms in (('InkRecognizerContainer', 'rec', 'recMs'), ('InkAnalyzer', 'ana', 'anaMs')):
    if key not in results[0]:
        continue
    print(f'\n== {engine}')
    print('category  style   exact  nocase  char-error')
    for category in ('word', 'sentence', 'number', None):
        for style in tuple(dict.fromkeys(r['style'] for r in results)) + (None,):
            rows = [r for r in results
                    if category in (None, r['category']) and style in (None, r['style'])]
            if not rows:
                continue
            exact = sum(r[key] == r['text'] for r in rows)
            nocase = sum(r[key].lower() == r['text'].lower() for r in rows)
            errors = sum(distance(r[key], r['text']) for r in rows)
            chars = sum(len(r['text']) for r in rows)
            print(f"{category or 'ALL':9} {style or 'all':6} {exact:3}/{len(rows):<3} {nocase:3}/{len(rows):<3} {100 * errors / chars:5.1f}%")
    times = sorted(r[ms] for r in results[1:])
    per_word = [r[ms] / len(r['text'].split()) for r in results[1:]]
    print(f"latency per sample ms: median {statistics.median(times):.1f}, p95 {times[int(len(times) * .95)]:.1f}, "
          f"max {times[-1]:.1f}, first (cold) {results[0][ms]:.1f}; per word median {statistics.median(per_word):.1f}")
    if '-v' in sys.argv:
        for r in results:
            if r[key] != r['text']:
                print(f"  [{r['style']}] {r['text']!r} -> {r[key]!r}")
