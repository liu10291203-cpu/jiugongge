"""Compare the same clean-profile key sequences after freezing both new models."""
import csv
from hashlib import sha256
from pathlib import Path

root = Path("build/iter19")
folders = (Path("build/iter18/after"), root/"terms", root/"after")
assert sha256((folders[0]/"results.tsv").read_bytes()).hexdigest() == "bd613a63574b12aa0cdb460512697b4233cd241be16c1d60dd0fd42dacabab5a"


def load(folder, name):
    with (folder/(name+".tsv")).open() as f:
        return list(csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE))


def identity(row):
    return row["group"],row["target"],row["key"]


def hit(row, k):
    return 0 < int(row["rank"]) <= k


results = [load(d,"results") for d in folders]
inputs = [tuple(line.split("\t")[:3]) for line in (root/"input.tsv").read_text().splitlines()]
assert len(inputs) == 625 and inputs[-1][0] == "全截图"
assert all(list(map(identity, rows)) == inputs for rows in results)
cases = list(zip(*results))
with (root/"comparison.tsv").open("w") as out:
    print("id\tgroup\ttarget\tkey\toldRank\ttermsRank\tnewRank\toldFirst\ttermsFirst\tnewFirst\tpreview\ttop3",file=out)
    for n,rows in enumerate(cases,1):
        new = rows[-1]
        print(n,*identity(new),*(r["rank"] for r in rows),*(r["first"] for r in rows),
              new["preview"],",".join(new["top5"].split(",")[:3]),sep="\t",file=out)

with (root/"summary.tsv").open("w") as out:
    print("group\tn\told1\tterms1\tnew1\told3\tterms3\tnew3\tgain1\tloss1\tgain3\tloss3", file=out)
    for label,prefix,size in (("全部","",624), ("长句全拼","全",160), ("长句全简拼","简",160),
                              ("全日常","全日常",30), ("简日常","简日常",30),
                              ("全网络","全网络",15), ("简网络","简网络",15),
                              ("全AI","全AI",15), ("简AI","简AI",15),
                              ("其他",None,304), ("截图","全截图",1)):
        group = cases[-1:] if label=="截图" else [
            row for row in cases[:-1] if (row[0]["group"].startswith(prefix) if prefix is not None
                                        else row[0]["group"][0] not in "全简")]
        assert len(group) == size
        hits = [sum(hit(row[i],k) for row in group) for k in (1,3) for i in range(3)]
        changes = [sum(hit(row[i],k) and not hit(row[2-i],k) for row in group) for k in (1,3) for i in (2,0)]
        print(label,size,*hits,*changes,file=out,sep="\t")
print((root/"summary.tsv").read_text().strip())
print("CaseTest passed=625 failed=0 skipped=0")

control, actual = folders[1:]
before,after = (load(d,"keys") for d in (control,actual))
timing = load(actual,"timing")
assert len(before)==len(after)==len(timing)==6931
short = changed = scored = 0
for a,b,t in zip(before,after,timing):
    assert identity(a)==identity(b) and b["key"]==t["key"] and b["first"]==t["first"]
    if len(b["key"])<14:
        assert a==b
        short+=1
    if a["first"]!=b["first"]:
        changed+=1
    if t["choices"]:
        choices = t["choices"].split(",")
        assert len(set(choices))==len(choices)<=9 and 0<=int(t["winner"])<len(choices)
        assert choices[int(t["winner"])]==b["first"] and int(b["end"])==len(b["key"])
        scored+=1
print(f"identical short steps={short} changed first={changed} scored={scored}")
print("GateTest passed=6931 failed=0 skipped=0")
paths0,paths1 = (load(d,"beam") for d in (control,actual))
assert len(paths0)==len(paths1) and list(map(identity,paths0))==list(map(identity,paths1))
print("changed beam panels",sum(a["panel"]!=b["panel"] for a,b in zip(paths0,paths1)),"/",len(paths1))
print("screenshot choices",timing[-1]["choices"],"winner",timing[-1]["first"],"target rank",cases[-1][-1]["rank"])
