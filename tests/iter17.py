"""Independent audit of strict production gates and slot rotation on iter16 inputs."""
from collections import defaultdict
import csv
from math import ceil
from pathlib import Path

root = Path("build/iter17/replay")
old = Path("build/iter16")

def table(path):
    with path.open() as f:
        return list(csv.DictReader(f, delimiter='\t', quoting=csv.QUOTE_NONE))

def stats(label, times):
    data = sorted(x/1e6 for x in times)
    print(f'{label} n={len(data)} mean={sum(data)/len(data):.4f} '
          + ' '.join('p%d=%.4f' % (p, data[ceil(len(data)*p/100)-1]) for p in (50, 95, 99, 100)))

timing = table(root/'on/timing.tsv')
before, after = [table(root/mode/'results.tsv') for mode in ('off', 'on')]
scored = [r for r in timing if r['choices']]
print('Host milliseconds, including digest + load + BOS on first inference')
def total(r):
    return sum(int(r[k]) for k in ('gate_ns', 'model_ns', 'apply_ns'))
print('cold model %.4f' % (int(scored[0]['model_ns'])/1e6))
baseline = table(root/'off/timing.tsv')
assert len(baseline) == len(timing)
stats('decode off', [int(r['decode_ns']) for r in baseline])
stats('decode + neural on', [int(r['decode_ns'])+total(r) for r in timing])
stats('neural all keys', [total(r) for r in timing])
stats('warm ranked keys', [total(r) for r in scored[1:]])
stats('warm model', [int(r['model_ns']) for r in scored[1:]])
stats('abstain', [total(r) for r in timing if not r['choices']])
keys = [table(root/mode/'keys.tsv') for mode in ('off', 'on')]
assert len(timing) == len(keys[0]) == len(keys[1]) == 6893
for t, a, b in zip(timing, *keys):
    assert t['key'] == a['key'] == b['key'] and t['first'] == b['first']
    if a['fallback'] == 'true' or a['full'] == 'true' or a['correction'] == 'true':
        assert not t['choices'] and a == b, (t, a)
    if not t['choices']:
        assert a == b
    else:
        choices = t['choices'].split(',')
        assert choices[0] == a['first'] and choices[int(t['winner'])] == b['first']
        assert 2 <= len(choices) <= 9 and int(a['end']) == int(b['end']) == len(t['key'])
print('KeyGateTest passed=6893 failed=0 skipped=0')
final = {int(r['id']):r for r in timing}
ref = {r['word']: float(r['fp32']) for r in table(old/'scores.tsv')}
pool = defaultdict(list)
with (old/'audit/pool.tsv').open() as f:
    for line in f:
        seq, pos, word, end, kind, guard = line.rstrip().split('\t')
        pool[int(seq)].append((word, int(end), kind, guard))
assert len(before) == len(after) == len(final) == 624
comparison = table(old/'comparison.tsv')
changed, disagreements, decisions = 0, [], 0
with (root/'comparison.tsv').open('w') as f:
    print('id\tgroup\ttarget\tkey\tbefore\tafter\tfirst0\tfirst1\tchoices\twinner', file=f)
    for i, (a, b, previous) in enumerate(zip(before, after, comparison), 1):
        t = final[i]
        assert a['key'] == b['key'] == t['key'] and a['target'] == b['target']
        items = pool[i]
        slots = [j for j, row in enumerate(items) if row[2] in ('sentence', 'initial', 'beam')][:9]
        if len(slots) < 2 or slots[0] != 0 or items[0][3] == 'true':
            slots = []
        choices = [items[j][0] for j in slots]
        assert t['choices'] == ','.join(choices), (i, t['choices'], choices)
        winner = max(range(len(choices)), key=lambda j:ref[choices[j]]) if choices else 0
        assert int(t['winner']) == winner
        if slots:
            decisions += 1
            for j in range(winner, 0, -1):
                items[slots[j]] = items[slots[j-1]]
            items[0] = (choices[winner], len(a['key']), '', '')
        rank = next((j+1 for j,r in enumerate(items) if r[0]==a['target'] and r[1]==len(a['key'])), 0)
        assert len(items) == int(a['count']) == int(b['count']) and int(b['rank']) == rank
        assert b['first'] == items[0][0] and b['top5'] == ','.join(r[0] for r in items[:5]), i
        if b['first'] != previous['first1']:
            disagreements.append(i)
        changed += a['first'] != b['first']
        print(i, a['group'], a['target'], a['key'], a['rank'], rank, a['first'], b['first'],
              t['choices'], winner, sep='\t', file=f)
print('ProductionTest passed=624 failed=0 skipped=0')
print('scored', decisions, 'changed', changed, 'vs iter16', disagreements)
for label, prefix in [('全部',''), ('长句全拼','全'), ('长句全简拼','简')]:
    def matches(rows, n):
        return {i for i,r in enumerate(rows) if r['group'].startswith(prefix) and 0 < int(r['rank']) <= n}
    for n in (1, 3):
        a, b = matches(before, n), matches(after, n)
        print(label, n, len(a), len(b), 'gained', len(b-a), 'lost', len(a-b))
