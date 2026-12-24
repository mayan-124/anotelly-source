"""Harder variants of the test set. usage: python stress.py <out-dir>
rough: much more distortion. joined: letters of a word connected without lifting.
late: dots and crossbars written after the rest of the word. notime: rough with all times zero.
"""
import json
import sys

import synth

synth.STYLES['rough'] = dict(slant=8, jitter=.16, size=.28, base=.3, gap=.04, space=.7)


def regroup(strokes, words, mode):
    out, out_words = [], []
    for w in sorted(set(words)):
        group = [s for s, k in zip(strokes, words) if k == w]
        small = []
        for s in group:
            xs, ys = [p[0] for p in s], [p[1] for p in s]
            dot = max(xs) - min(xs) < 5 and max(ys) - min(ys) < 5
            bar = max(ys) - min(ys) < 4 and max(xs) - min(xs) < 14
            small.append(dot or bar)
        body = [s for s, m in zip(group, small) if not m]
        tail = [s for s, m in zip(group, small) if m]
        if mode == 'joined':
            merged = []
            for s in body:
                # join to the previous stroke when the pen would only move forwards a little
                if merged and 0 < s[0][0] - merged[-1][-1][0] < 14:
                    merged[-1] = merged[-1] + s
                else:
                    merged.append(list(s))
            body = merged
        ordered = body + tail
        out += ordered
        out_words += [w] * len(ordered)
    # keep times increasing after reordering
    t = 0
    retimed = []
    for i, s in enumerate(out):
        if i:
            t += 450 if out_words[i] != out_words[i - 1] else 120
        retimed.append([[p[0], p[1], p[2], t + 8 * j] for j, p in enumerate(s)])
        t += 8 * len(s)
    return retimed, out_words


def build():
    out = []
    for category, texts in (('word', synth.WORDS), ('sentence', synth.SENTENCES), ('number', synth.NUMBERS)):
        for text in texts:
            for style in ('rough', 'joined', 'late', 'notime'):
                base = {'rough': 'rough', 'notime': 'rough'}.get(style, 'right')
                strokes, words = synth.write(text, base, f'stress:{text}')
                if style in ('joined', 'late'):
                    strokes, words = regroup(strokes, words, style)
                if style == 'notime':
                    strokes = [[[p[0], p[1], p[2], 0] for p in s] for s in strokes]
                out.append(dict(category=category, style=style, text=text, strokes=strokes, words=words))
    return out


if __name__ == '__main__':
    json.dump(build(), open(sys.argv[1] + '/stress.json', 'w'))
