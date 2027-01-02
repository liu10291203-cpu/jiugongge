"""Compare the frozen clean-profile baseline with the current host JNI replay."""
import csv
import hashlib
import math
import sys
import zipfile
from collections import Counter
from pathlib import Path

root = Path('build/iter15')
current = root/('final' if len(sys.argv) == 1 else sys.argv[1])
def rows(path):
    with path.open() as f:
        return list(csv.DictReader(f, delimiter='\t'))

def samples(n):
    return [x.split('\t') for x in Path(f'tests/iter{n}.tsv').read_text().splitlines()]

def digits(pinyin):
    return ''.join(pinyin.split()).translate(str.maketrans('abcdefghijklmnopqrstuvwxyz','22233344455566677778889999'))

old, new = samples(13), samples(15)
assert len(old) == 504 and len(new) == 120
assert len({r[1] for r in new}) == 60 and not {r[1] for r in old} & {r[1] for r in new}
assert Counter(r[0] for r in new) == {m+g:n for m in '全简' for g,n in [('日常',30),('网络',15),('AI',15)]}
spellings = {r.split('\t')[1] for r in Path('build/out/assets/rime/spellings.tsv').read_text().splitlines()}
for full,init in zip(new[::2],new[1::2]):
    group,word,key,py = full
    parts = py.split()
    letters = ''.join(p[0] for p in parts)
    assert group[0] == '全' and len(word) == len(parts) and set(parts) <= spellings and key == digits(py)
    assert init == ['简'+group[1:],word,digits(letters),letters]
cases = old+new
assert cases == [s.split('\t') for s in (root/'input.tsv').read_text().splitlines()]
before, after = (rows(p/'results.tsv') for p in [root/'before', current])
assert len(before) == len(after) == len(cases)
keys0,keys1 = (rows(p/'keys.tsv') for p in [root/'before', current])
assert len(keys0) == len(keys1) == sum(len(x[2]) for x in cases)
beam = rows(current/'beam.tsv')
trace = {(r['group'],r['target'],r['key']):r for r in beam}
assert len(trace) == len(beam)
def identity(row):
    return row['group'],row['target'],row['key']

def hit(r, k):
    return 0 < int(r['rank']) <= k

def score(data, k):
    return sum(hit(r,k) for r in data)

def change(indices, k, gained):
    return sum(hit(after[i],k) == gained and hit(before[i],k) != gained for i in indices)

def describe(label, indices, writer):
    n = len(indices)
    result = [label,n]
    for data in before,after:
        ranks = [data[i] for i in indices]
        for k in 1,3,99999:
            count = score(ranks,k)
            result += [count, '%.2f'%(100*count/n)]
    result += [change(indices,k,won) for k in [1,3] for won in [True,False]]
    result += [sum(tuple(cases[i][:3]) in active for i in indices)]
    writer.writerow(result)
    print(label,n,*result[2:14:2],*result[14:])

active=set()
readings=set()
for line in Path('build/out/assets/rime/pinyin_simp.dict.yaml').read_text().splitlines():
    if '\t' in line and not line.startswith('#'):
        word,py,_ = line.split('\t')
        readings.add((word,py))
path_count = 0
for r in beam:
    front = r['before'].split(',')
    new_front = r['after'].split(',')
    assert front[:2] == new_front[:2]
    if r['panel']:
        active.add(identity(r))
        assert r['panel'].split(',')[0] == new_front[2]
    else:
        assert front == new_front
    for entry in r['paths'][1:-1].split(', '):
        if not entry: continue
        word,py = entry.split('=')
        assert len(word) >= 5 and digits(py.replace('|',' ').replace("'",' ')) == r['key']
        start=0
        for token in py.split('|'):
            n = token.count("'")+1
            assert (word[start:start+n],token.replace("'",' ')) in readings
            start+=n
        assert start == len(word)
        path_count += 1

i_key=0
with (root/'comparison.tsv').open('w') as f:
    writer=csv.writer(f,delimiter='\t',lineterminator='\n')
    writer.writerow(['group','target','key','rank0','rank1','top5_0','top5_1','beam','panel'])
    for i,(a,b,case) in enumerate(zip(before,after,cases)):
        key = tuple(case[:3])
        assert identity(a) == identity(b) == key
        assert (a['first'],a['preview'],a['end']) == (b['first'],b['preview'],b['end']), key
        if case[0].startswith('全'):
            assert not hit(a,3) or hit(b,3),key
        for j in range(1,len(case[2])+1):
            x,y = keys0[i_key],keys1[i_key]
            assert identity(x) == identity(y) == (*key[:2],case[2][:j])
            if 14 <= j <= 48:
                assert identity(y) in trace and x == y, identity(y)
            i_key+=1
        writer.writerow([*key,a['rank'],b['rank'],a['top5'],b['top5'],int(key in active),trace.get(key,{}).get('panel','')])
assert path_count > 0 and active
with (root/'summary.tsv').open('w') as f:
    writer=csv.writer(f,delimiter='\t',lineterminator='\n')
    writer.writerow(['group','n']+[p+k+s for p in ['old','new'] for k in ['1','3','all'] for s in ['', '%']]
                    +['won1','lost1','won3','lost3','beam'])
    for label,lo,hi in [('合并',0,624),('旧集',0,504),('新增',504,624)]:
        sub=range(lo,hi)
        describe(label,sub,writer)
        for mode in ('全','简'):
            describe(label+mode,[i for i in sub if cases[i][0].startswith(mode)],writer)
    for group in dict.fromkeys(row[0] for row in cases):
        describe(group,[i for i,r in enumerate(cases) if r[0]==group],writer)
latencies = sorted(int(r['us']) for r in beam[1:])
print('keys',len(keys0),'changed',sum(a!=b for a,b in zip(keys0,keys1)), 'long',len(beam),'panels',len(active),
      'extra',sum(',' in r['panel'] for r in beam),'paths',path_count)
print('cold us',beam[0]['us'],'p50/p95/p99/max us',*[latencies[math.ceil(q*len(latencies))-1] for q in (.5,.95,.99,1)])
for n in (81,82):
    apk=Path(f'build/jiugong-ime-0.1.{n}-arm64-v8a-unsigned.apk')
    print(apk.name,apk.stat().st_size,hashlib.sha256(apk.read_bytes()).hexdigest())
    with zipfile.ZipFile(apk) as z:
        for name in ['classes.dex','lib/arm64-v8a/libjiugong.so','assets/beam.bin']:
            if name in z.namelist():
                file=z.getinfo(name)
                print(name,file.file_size,file.compress_size)
        if n==82:
            assert z.read('assets/beam.bin') == Path('build/out/assets/beam.bin').read_bytes()
print('Iter15Test passed=%d failed=0 skipped=0'%(len(cases)+len(new)//2+len(beam)+path_count))
