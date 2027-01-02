"""Compare current default JNI replay against the frozen 0.1.83 default, plus one separate case."""
import csv
from collections import Counter
from math import ceil
from pathlib import Path

root = Path("build/iter18")
before, after = root/"before", root/"after"
old = Path("build/iter17/replay/on")


def rows(folder, name):
    with (folder/(name+".tsv")).open() as f:
        return list(csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE))


def hit(row, n):
    return 0 < int(row["rank"]) <= n


def ident(row):
    return row["group"], row["target"], row["key"]


left, right = [rows(folder, "results") for folder in (before, after)]
keys0, keys1 = [rows(folder, "keys") for folder in (before, after)]
assert len(left) == len(right) == 625 and left[:624] == rows(old, "results")
assert len(keys0) == len(keys1) == 6931 and keys0[:6893] == rows(old, "keys")
assert left[-1]["group"] == "全截图" and left[-1]["target"] == "那接下来你有没有推荐的长句"
print("BaselineTest passed=2 failed=0 skipped=0")

times = rows(after, "timing")
assert len(times) == len(keys1)
paths = {ident(row): row for row in rows(after, "beam")}
changed = short = scored = 0
for a, b, t in zip(keys0, keys1, times):
    assert ident(a) == ident(b) and b["key"] == t["key"] and b["first"] == t["first"]
    if len(b["key"]) < 14:
        assert a == b, (a,b)
        short += 1
    if t["choices"]:
        words = t["choices"].split(",")
        assert 1 <= len(words) <= 9 and len(set(words)) == len(words)
        assert 0 <= int(t["winner"]) < len(words) and words[int(t["winner"])] == b["first"]
        scored += 1
    if a != b:
        beam = paths[ident(b)]
        assert 14 <= len(a["key"]) <= 48 and beam["panel"] and t["choices"], (a,b)
        assert a["full"] == "false" and int(b["end"]) == len(b["key"])
        assert b["preview"] == b["editable"] and len(b["preview"].split("'")) == len(b["first"])
        changed += 1
print("unchanged below 14 keys", short, "scored", scored, "changed", changed)
print("KeyGateTest passed=%d failed=0 skipped=0" % len(times))
for name, folder in (("before", before), ("after", after)):
    samples = [sum(int(row[k]) for k in ("gate_ns","model_ns","apply_ns"))/1e6
               for row in rows(folder,"timing") if len(row["key"]) >= 14 and row["choices"]]
    samples.sort()
    print(name, "long ranked keys", len(samples), "ms", *(f"p{p}={samples[ceil(len(samples)*p/100)-1]:.2f}" for p in (50,95,99,100)))

groups = {"全部":[], "长句全拼":[], "长句全简拼":[], "其他":[], "截图":[]}
changes = Counter()
with (root/"comparison.tsv").open("w") as f:
    print("id\tgroup\ttarget\tkey\trank0\trank1\tfirst0\tfirst1\tpreview\ttop3", file=f)
    for i,(a,b) in enumerate(zip(left,right),1):
        assert ident(a) == ident(b)
        if i == 625:
            groups["截图"].append((a,b))
        else:
            groups["全部"].append((a,b))
            group = {"全":"长句全拼","简":"长句全简拼"}.get(b["group"][0],"其他")
            groups[group].append((a,b))
            if group != "长句全拼":
                assert a == b, i
            for n in (1,3):
                if hit(a,n) != hit(b,n):
                    changes[n,hit(b,n)] += 1
        print(i, *ident(a), a["rank"], b["rank"], a["first"], b["first"], b["preview"],
              ",".join(b["top5"].split(",")[:3]), sep="\t", file=f)
assert [len(g) for g in groups.values()] == [624,160,160,304,1]
with (root/"summary.tsv").open("w") as f:
    print("group\tn\tbefore1\tafter1\tbefore3\tafter3", file=f)
    for group, pairs in groups.items():
        counts = [sum(hit(pair[i],n) for pair in pairs) for n in (1,3) for i in (0,1)]
        print(group,len(pairs),*counts,sep="\t",file=f)
        print(group,len(pairs),*counts)
for n in (1,3):
    print("top", n, "gain", changes[n,True], "loss", changes[n,False])
print("NonLongFullTest passed=464 failed=0 skipped=0")
