"""Compare real C++ outputs to frozen iter16 NumPy results, including abstentions."""
from collections import defaultdict
import csv
from pathlib import Path
import subprocess

old = Path('build/iter16')
out = Path('build/iter17')
out.mkdir(exist_ok=True)
subprocess.run(['python3', 'build/lm_layout.py', out/'lm_layout.inc'], check=True)
subprocess.run(['g++', '-std=c++17', '-O3', '-Wall', '-Wextra', '-Iapp/jni', '-I'+str(out),
                'tests/neural.cpp', '-o', out/'neural'], check=True)

def table(name):
    with (old/name).open() as f:
        return list(csv.DictReader(f, delimiter='\t', quoting=csv.QUOTE_NONE))

rows = table('comparison.tsv')
ref = {r['word']: float(r['fp32']) for r in table('scores.tsv')}
pool = defaultdict(list)
with (old/'audit/pool.tsv').open() as f:
    for line in f:
        seq, j, w, end, kind, protected = line.rstrip().split('\t')
        assert len(pool[seq]) == int(j)
        pool[seq].append((w, kind, protected == 'true'))

def selection(r):
    items = pool[r['id']]
    if not items or items[0][2] or items[0][1] == 'dict':
        return []
    accepted = ('sentence', 'initial', 'beam', 'fallback', 'dict')
    matches = [i for i, (_, k, _) in enumerate(items) if k in accepted][:9]
    return matches if len(matches) >= 2 and matches[0] == 0 else []

indices = [selection(r) for r in rows]
batches = [[pool[r['id']][i][0] for i in idx] for r, idx in zip(rows, indices)]
control = [['甲', '甲'], ['甲'*65, '乙'], ['甲'*64, '乙'*64], ['甲'], ['甲']*9]
data = ''.join('\t'.join(words)+'\n' for words in batches+control)
run = subprocess.run([out/'neural', old/'source/sentence-model.safetensors'], input=data,
                     text=True, stdout=subprocess.PIPE, check=True)
lines = run.stdout.splitlines()
assert len(lines) == len(rows)+len(control) and len(rows) == 624
errors, deltas = [], []
with (out/'alignment.tsv').open('w') as f:
    print('id\tref\tcpp\tfirst\tmax_diff', file=f)
    for r, idx, words, line in zip(rows, indices, batches, lines):
        best, *scores = line.split('\t')
        assert r['compared'] == ','.join(str(i+1) for i in idx)
        assert len(scores) == len(words)
        winner = idx[int(best)] if idx else 0
        first = pool[r['id']][winner][0]
        diff = [abs(float(v)-ref[w]) for w, v in zip(words, scores)]
        deltas.extend(diff)
        if winner+1 != int(r['winner']) or first != r['first1']:
            errors.append(r['id'])
        print(r['id'], r['winner'], winner+1, first, max(diff, default=0), sep='\t', file=f)
print('AlignmentTest passed=%d failed=%d skipped=0' % (624-len(errors), len(errors)), errors[:10])
print('compared', len(deltas), 'unique', len(set(w for x in batches for w in x)), 'max diff', max(deltas))
assert not errors and len(deltas) == 771 and all(d < 1e-4 for d in deltas)
print('ScoreTest passed=771 failed=0 skipped=0')
for i, line in enumerate(lines[-len(control):]):
    best, *scores = line.split('\t')
    if i == 2:
        assert all(float(s) < 0 for s in scores)
    else:
        assert best == '0'
print('BoundaryTest passed=5 failed=0 skipped=0')
