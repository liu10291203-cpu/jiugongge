"""Freeze frequent, distinct dictionary entries independently of the ranking code."""
from collections import defaultdict
from pathlib import Path

digits = str.maketrans("abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999")
rows = defaultdict(dict)
for line in Path("engine/data/pinyin_simp.dict.yaml").read_text(encoding="utf-8").splitlines():
    if line.startswith("#") or "\t" not in line:
        continue
    word, spelling, weight = line.split("\t")
    if len(word) in (2, 3, 4):
        group = rows[len(word)]
        group[word] = max(group.get(word, (0, "")), (int(weight), spelling))


def emit(group, word, spelling):
    parts = spelling.translate(digits).split()
    assert len(parts) == len(word)
    codes = {kind: "".join(p if i == full else p[0] for i, p in enumerate(parts))
             for kind, full in (("initial", -1), ("first", 0), ("last", len(parts) - 1))}
    for kind, code in codes.items():
        if kind != "initial" and len(code) == len(word):
            continue  # A one-letter syllable adds no mixed spelling.
        print(group + "-" + kind, code, word, sep="\t")


for length, entries in sorted(rows.items()):
    for word in sorted(entries, key=lambda w: (-entries[w][0], w))[:500]:
        emit(str(length), word, entries[word][1])

# Keep the spoken challenge set separate, including phrases missing as whole entries.
for word, spelling in [
    ("你看看", "ni kan kan"), ("我看看", "wo kan kan"), ("来看看", "lai kan kan"),
    ("想看看", "xiang kan kan"), ("你想想", "ni xiang xiang"), ("我想想", "wo xiang xiang"),
    ("你说说", "ni shuo shuo"), ("我问问", "wo wen wen"), ("再试试", "zai shi shi"),
    ("你听听", "ni ting ting"), ("去找找", "qu zhao zhao"), ("再等等", "zai deng deng"),
]:
    emit("spoken", word, spelling)
for line in Path("tests/accuracy-expanded.tsv").read_text(encoding="utf-8").splitlines():
    if line and not line.startswith("#"):
        print("full", line, sep="\t")
