"""Compile the bundled dictionary into sorted, bounded prefix rows for the IME."""
from pathlib import Path
import sys

rows = {}


def add(word, weight):
    # Multiple pronunciations of the same word must not multiply its score.
    for i in range(1, len(word)):
        suffixes = rows.setdefault(word[:i], {})
        suffix = word[i:]
        suffixes[suffix] = max(suffixes.get(suffix, 0), weight)


assets = Path(sys.argv[1])
with (assets / "rime/pinyin_simp.dict.yaml").open(encoding="utf-8") as source:
    for line in source:
        if "\t" in line and not line.startswith("#"):
            word, _, weight = line.split("\t")
            add(word, int(weight))
with Path("engine/data/association-extra.tsv").open(encoding="utf-8") as extra:
    for line in extra:
        word, weight = line.split("\t")
        add(word, int(weight))

with (assets / "associations.tsv").open("w", encoding="utf-8", newline="\n") as out:
    for prefix, suffixes in sorted(rows.items()):
        best = sorted(suffixes, key=lambda s: (-suffixes[s], s))[:8]
        out.write("\t".join([prefix, *best]) + "\n")
