"""Rank multi-character initial codes using only the bundled Rime dictionary."""
from pathlib import Path
import sys

root, dest = map(Path, sys.argv[1:])
keys = dict(zip("abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999"))
common = (root / "common-han.bin").read_bytes()


def allowed(ch):
    bit = ord(ch) - 0x4e00
    return 0 <= bit < len(common) * 8 and common[bit // 8] & (1 << (bit % 8))


rows = {}
with (root / "pinyin_simp.dict.yaml").open(encoding="utf-8") as source:
    for line in source:
        if "\t" not in line or line.startswith("#"):
            continue
        word, reading, weight = line.split("\t")
        if len(word) < 2 or not all(map(allowed, word)):
            continue
        code = "".join(keys[part[0]] for part in reading.split())
        assert len(code) == len(word)
        row = rows.setdefault(code, {})
        row[word] = max(int(weight), row.get(word, 0))

with dest.open("w", encoding="utf-8", newline="\n") as output:
    for code, row in sorted(rows.items()):
        best = sorted(row, key=lambda word: (-row[word], word))[:16]
        print(code, *best, sep="\t", file=output)
