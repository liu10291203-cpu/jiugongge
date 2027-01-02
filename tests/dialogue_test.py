"""Reproduce the training table and measure the direct bigram term on held-out turns."""
import math
import struct
import sys
from collections import Counter, defaultdict
from pathlib import Path

sys.path.insert(0, str(Path("build").resolve()))
import dialogue as corpus

root = corpus.AUDIT
assets = Path("build/out/assets")
counts = Counter()
train, held = corpus.partitions(counts)
segment = corpus.tokenizer(assets / "rime")
counts_train = corpus.estimate(train, segment, Counter())
counts_held = corpus.estimate(held, segment, Counter())
assert corpus.table(counts_train) == corpus.TABLE.read_bytes()
assert len(train) == 1193 and len(held) == 368 and set(train.values()).isdisjoint(held.values())
assert not ((set(train) | set(held)) & corpus.benchmark())
assert not any(corpus.overlaps(a, b) for a in held for b in train)
assert segment("我☃你") == ["我", None, "你"]
assert corpus.estimate({"我☃你": "test"}, segment, Counter()) == {}
assert not corpus.estimate(dict.fromkeys(["表情包", "大模型", "评论区"], "test"), segment, Counter())
print("SplitTest passed=7 failed=0 skipped=0")

# Read the actual ids and log probabilities from the deployed vocabulary.
def read_lexicon(data):
    magic,nodes,posts,words,blob = struct.unpack_from("<5I", data)
    assert magic == 0x1439
    start = 20+12*(nodes+1)+4*posts
    assert len(data) == start+20*words+blob
    ids, p, strings = {}, Counter(), data[-blob:]
    for offset,i,_,_,score in struct.iter_unpack("<IIIIf", data[start:-blob]):
        w = strings[offset:strings.index(0,offset)].decode()
        assert ids.setdefault(w,i) == i
        p[i] = max(p[i],math.exp(score))
    assert len(ids) == len(p) == max(p)
    return ids, p


def read_pairs(model):
    size = struct.unpack_from("<I", model, 8)[0]
    rows,n = struct.unpack_from("<II", model, 24)
    assert size == 12+rows*4+n*8 and rows%4 == 0 and 1 <= rows-len(ids) <= 4
    off = struct.unpack_from(f"<{rows+1}I", model, 32)
    assert off[0] == 0 and off[-1] == n
    start = 36+4*rows
    pairs = {}
    for x,(i,j) in enumerate(zip(off,off[1:])):
        last = 0
        assert i <= j
        for y,b in struct.iter_unpack("<If", model[start+i*8:start+j*8]):
            assert 0 < x <= len(ids) and last < y <= len(ids) and 0 <= b <= 4
            last = y
            pairs[x,y] = b
    return pairs


for name in ("ends", "lex", "classes"):
    assert (root/"terms/beam"/(name+".bin")).read_bytes() == Path("build/out/beam",name+".bin").read_bytes()
ids, uni = read_lexicon(Path("build/out/beam/lex.bin").read_bytes())
before = read_pairs((root/"terms/beam.bin").read_bytes())
after = read_pairs((assets/"beam.bin").read_bytes())
known = {(ids[x],ids[y]): c for (x,y),c in counts_train.items()}
assert after.keys() == before.keys() | known.keys()
assert all(after[k] == v for k,v in before.items() if k not in known)
totals, types = Counter(), Counter()
for (x,y), c in known.items():
    totals[x] += c
    types[x] += 1
for (x,y), c in known.items():
    ratio = (c / uni[y] + types[x]) / (totals[x]+types[x])
    delta = max(0, min(4, math.log(ratio))) * c / (c+2)
    assert abs(after[x,y]-min(4,before.get((x,y),0)+delta)) < 1e-5
print(f"observed={len(known)} prior={len(before)} fused={len(after)} changed={sum(after[k] != before.get(k,0) for k in known)}")
print(f"PairTest passed={len(known)} failed=0 skipped=0")

# Normalize only the direct transition component; no tag, edge or character fallback.
def loss(pairs):
    z = defaultdict(float)
    mass = sum(uni.values())
    for (i,j), b in pairs.items():
        z[i] += uni[j]*math.expm1(.75*b)
    total = 0
    for (x,y), c in counts_held.items():
        i,j = ids[x],ids[y]
        total += c*(math.log(mass+z[i]) - math.log(uni[j]) - .75*pairs.get((i,j),0))
    return total / sum(counts_held.values())


with (root/"held.tsv").open("w") as output:
    print("model\tpairs\tcovered\tmean_nats\tperplexity", file=output)
    for name,pairs in [("prior",before),("fused",after)]:
        nll = loss(pairs)
        hits = sum(c for (a,b),c in counts_held.items() if pairs.get((ids[a],ids[b]),0)>0)
        print(name,sum(counts_held.values()),hits,round(nll,6),round(math.exp(nll),3),sep="\t",file=output)
print((root/"held.tsv").read_text().strip())
