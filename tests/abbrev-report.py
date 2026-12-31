"""Paired evaluation of folded candidate ranks. Rank zero means absent."""
from pathlib import Path
import sys


def read(path):
    rows = []
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        group, code, word, rank, first, end, candidates = line.split("\t")
        rank = int(rank)
        if (rank == 1) != (word == first) or (1 <= rank <= 5) != (word in candidates.split(",")):
            raise ValueError("inconsistent candidate ranks")
        rows.append(((group, code, word), rank, first, int(end)))
    return rows


before, after = map(read, sys.argv[1:])
if [r[0] for r in before] != [r[0] for r in after]:
    raise ValueError("samples or order differ")
categories = {
    "initial": ("2-initial", "3-initial", "4-initial"),
    "first": ("2-first", "3-first", "4-first"),
    "last": ("2-last", "3-last", "4-last"),
    "spoken": ("spoken-initial", "spoken-first", "spoken-last"),
    "full": ("full",),
}
categories["mixed"] = categories["first"] + categories["last"]
for group in sorted({r[0][0] for r in before} - {"full"}):
    categories[group] = (group,)


def stats(rows):
    hits = sum(r[1] == 1 for r in rows)
    five = sum(1 <= r[1] <= 5 for r in rows)
    recalled = sum(r[1] > 0 for r in rows)
    partial = sum(r[3] < len(r[0][1]) for r in rows)
    return f"{hits} ({hits/len(rows):.2%}) / {five} ({five/len(rows):.2%}) / {recalled} / {partial}"


print("group n distinct_codes   before -> after (top1 / top5 / recalled / partial leads)")
for label, groups in categories.items():
    old, new = ([r for r in data if r[0][0] in groups] for data in (before, after))
    print(label, len(old), len({r[0][1] for r in old}), stats(old), "->", stats(new))
    if label == "full":
        changes = sum(a[2] != b[2] for a, b in zip(old, new))
        print("full first changes", changes)
        if len(old) != 1454 or changes:
            raise AssertionError("full-spelling control changed")
    if label == "initial" and len({r[0][2] for r in old}) < 1000:
        raise AssertionError("too few distinct words")
if not any(r[:3] == (("spoken-first", "6455", "你看看"), 1, "你看看") and r[3] == 4 for r in after):
    raise AssertionError("6455 must commit the complete phrase")
