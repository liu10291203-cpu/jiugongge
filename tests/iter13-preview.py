"""Check recorded UI labels against dictionary rows and T9 keys, independently of Composition."""
import csv
import sys
from collections import Counter, defaultdict
from pathlib import Path

def digits(text):
    return text.replace("'", "").translate(str.maketrans("abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999"))

def one_edit(observed, corrected):
    if len(observed) == len(corrected):
        diff = [i for i, (a, b) in enumerate(zip(observed, corrected)) if a != b]
        if len(diff) == 1:
            return True
        if len(diff) == 2:
            i, j = diff
            return j == i+1 and observed[i:j+1] == corrected[i:j+1][::-1]
        return False
    if len(observed) < len(corrected):
        observed, corrected = corrected, observed
    return any(observed[:i]+observed[i+1:] == corrected for i in range(len(observed)))

def check(readings, row):
    key, word = row["key"], row["first"]
    label, edit = row["preview"], row["editable"]
    end = int(row["end"])
    assert word and label and 0 < end <= len(key), "empty"
    if word.isascii():
        assert label == edit, "English"
        return "english"
    parts = label.strip("'").split("'")
    assert len(parts) >= len(word), "missing syllable"
    spoken, tail = parts[:len(word)], parts[len(word):]
    # Accept a dictionary segmentation, without assuming how Rime split the sentence.
    reachable = {0}
    for i in range(len(word)):
        if i in reachable:
            for j in range(i+1, len(word)+1):
                if tuple(spoken[i:j]) in readings.get(word[i:j], ()):
                    reachable.add(j)
    assert len(word) in reachable, "not a dictionary reading"
    for phrase, sound in (("银行", ["yin", "hang"]), ("睡觉", ["shui", "jiao"])):
        i = word.find(phrase)
        if i >= 0:
            assert spoken[i:i+2] == sound, phrase
    assert digits("".join(tail)) == key[end:], "unconsumed suffix"
    full = digits("".join(spoken))
    if row["correction"] == "true":
        assert any(one_edit(key, full[:i]) for i in range(len(full)-len(spoken[-1])+1, len(full)+1)), "bad edit"
        return "correction"
    if row["initial"] == "true" or row["fallback"] == "true":
        typed = edit.strip("'").split("'")
        assert digits(edit) == key and len(typed) == len(spoken), "key segments"
        assert all(p == q or p == q[0] for p,q in zip(typed,spoken)), "mixed reading"
        return "fallback" if row["fallback"] == "true" else "initial"
    assert full.startswith(key[:end]) and end > len(full)-len(spoken[-1]), "reading vs keys"
    if tail:
        return "prefix"
    return "complete" if len(full) == end else "completion"

def main():
    out, source, dictionary = map(Path, sys.argv[1:])
    readings = defaultdict(set)
    for line in dictionary.read_text().splitlines():
        f = line.split("\t")
        if len(f) >= 2 and not line.startswith("#"):
            readings[f[0]].add(tuple(f[1].split()))
    cases = [line.split("\t") for line in source.read_text().splitlines()]
    with (out/"keys.tsv").open() as stream:
        rows = list(csv.DictReader(stream, delimiter="\t"))
    counts, bad, switches, n = Counter(), [], 0, 0
    for group, target, code, *_ in cases:
        previous = ""
        for length in range(1,len(code)+1):
            row = rows[n]
            n += 1
            assert (row["group"],row["target"],row["key"]) == (group,target,code[:length]), n
            switches += bool(previous and previous != row["first"])
            previous = row["first"]
            try:
                counts[check(readings,row)] += 1
            except AssertionError as exc:
                bad.append((n,str(exc),row["key"],row["first"],row["preview"],row["end"],row["editable"]))
    assert len(rows) == n
    for failure in bad[:20]:
        print(*failure,sep="\t")
    print("cases",len(cases),"keys",n,"first changes",switches,dict(counts))
    print("PreviewTest passed=%d failed=%d skipped=0" % (n-len(bad),len(bad)))
    if bad:
        raise SystemExit(1)

if __name__ == "__main__":
    main()
