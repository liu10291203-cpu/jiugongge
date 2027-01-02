"""Fixed-profile regression checks. Preserve the recorded 0.1.86 side of both runs."""
import csv
import sys
from math import ceil
from pathlib import Path
from statistics import mean, median

root = Path("build/iter20")
before, after = root / "before", root / "after"
dynamic = sys.argv[1:] == ["--dynamic"]
assert dynamic or not sys.argv[1:]


def read(folder, name):
    with (folder / (name + ".tsv")).open() as f:
        return list(csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE))


def last(rows):
    return [r for r in rows if r["n"] == r["keys"]]


def hits(rows, k):
    return {i for i, row in enumerate(rows, 1) if 0 < int(row["rank"]) <= k}


def check_dynamic(prior, current, old, new):
    """Verify changed cuts against the independent beam and model traces.

    iter13-preview already checks every syllable against the dictionary and
    physical keys. Retain the strict identity check for the legacy profile.
    """
    def identity(row):
        return row["group"], row["target"], row["key"]

    def same_except(a, b, fields):
        assert a.keys() == b.keys()
        assert all(a[k] == b[k] for k in a.keys() - fields), identity(a)

    beams = {identity(row): row for row in read(after, "beam")}
    timing = read(after, "timing")
    assert len(timing) == len(current)
    changed, extended = set(), 0
    for i, (a, b, t) in enumerate(zip(prior, current, timing), 2):
        assert identity(a) == identity(b) and b["key"] == t["key"] and b["first"] == t["first"], i
        if a == b:
            continue
        same_except(a, b, {"first", "preview", "end", "editable", "initial"})
        assert a["first"] != b["first"] and a["first"] != a["target"], i
        assert all(a[k] == "false" for k in ("full", "initial", "correction", "fallback")), i
        assert int(a["end"]) <= int(b["end"]) == len(b["key"]), i
        beam = beams[identity(b)]
        choices, winner = t["choices"].split(","), int(t["winner"])
        assert beam["panel"] and 0 <= winner < len(choices) and choices[winner] == b["first"], i
        assert b["first"] in (beam["before"] + "," + beam["panel"]).split(","), i
        assert b["first"] != "" and b["preview"] and b["editable"], i
        changed.add(identity(b))
        extended += int(b["end"] != a["end"])
    assert len(old) == len(new) == 624
    for a, b in zip(old, new):
        if a == b:
            continue
        same_except(a, b, {"first", "preview", "top5", "count"})
        assert identity(b) in beams and beams[identity(b)]["panel"]
        assert abs(int(a["count"]) - int(b["count"])) <= 1
        assert b["first"] == b["top5"].split(",")[0]
        if a["first"] != b["first"]:
            assert identity(b) in changed
        else:
            assert a["preview"] == b["preview"]
            assert a["top5"].split(",")[:2] == b["top5"].split(",")[:2]
            assert b["top5"].split(",")[2] in beams[identity(b)]["panel"].split(",")
    print("dynamic verified changes", len(changed), "extended to full consumption", extended)


with (root / "comparison.tsv").open("w") as out:
    print("profile", "id", "target", "oldRank", "rank", "oldFirst", "first", sep="\t", file=out)
    for name, total in [("results", 624), ("learned", 160)]:
        old, new = (read(folder, name) for folder in (before, after))
        if name == "learned":
            assert len(old) == len(new) == 3915
            keys = [line.split("\t")[2] for line in (root / "learned.tsv").read_text().splitlines()]
            dictionary = {tuple(line.split("\t")[:2]) for line in
                          Path("build/out/assets/rime/pinyin_simp.dict.yaml").read_text().splitlines() if "\t" in line}
            exact = 0
            for a, b in zip(old, new):
                assert all(a[k] == b[k] for k in ("id", "target", "n", "keys"))
                if a["front"] != b["front"]:
                    # A dictionary lead can precede the learned characters only on an exact hit.
                    assert int(b["n"]) >= 14 and b["first"] == b["natural"] and not b["choices"]
                    assert b["front"] == b["first"] + "," + a["front"]
                    assert int(b["priority"]) == int(a["priority"]) + 1
                    reading = b["preview"].replace("'", " ")
                    assert (b["first"], reading) in dictionary
                    assert reading.replace(" ", "").translate(str.maketrans(
                        "abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999")) == keys[int(b["id"])-1][:int(b["n"])]
                    exact += 1
                else:
                    assert a["priority"] == b["priority"]
                if int(b["n"]) < 14:
                    assert a["first"] == b["first"] and a["end"] == b["end"]
                assert b["retained"] == "true"
                if b["choices"]:
                    assert int(b["winner"]) >= 0 and b["first"] == b["choices"].split(",")[int(b["winner"])]
                    assert b["end"] == b["n"]
            print("exact dictionary leads protected", exact)
            print("LearnedStepTest passed=3915 failed=0 skipped=0")
            old, new = last(old), last(new)
        else:
            prior, current = read(before, "keys"), read(after, "keys")
            assert len(prior) == len(current) == 6893
            if dynamic:
                check_dynamic(prior, current, old, new)
            else:
                # Two raw baseline steps exceeded the native 60 ms deadline.
                # Accept a different intermediate label only with an identical,
                # independently recorded replay of that step on the old binaries.
                slow = {(r["target"], r["key"]) for r in read(before, "beam") if int(r["us"]) >= 60000}
                repeat = read(root / "recheck", "keys")
                changes = []
                for i, (a, b) in enumerate(zip(prior, current), 2):
                    if a != b:
                        assert (a["target"], a["key"]) in slow and b in repeat, i
                        changes.append(i)
                print("baseline deadline rechecks", changes)
                assert old == new
            print("EmptyStepTest passed=6893 failed=0 skipped=0")
        assert len(old) == len(new) == total
        for i, (a, b) in enumerate(zip(old, new), 1):
            assert a["target"] == b["target"]
            print(name, i, a["target"], a["rank"], b["rank"], a["first"], b["first"], sep="\t", file=out)
        for k in (1, 3):
            x, y = hits(old, k), hits(new, k)
            print(name, "top", k, len(x), "->", len(y), "gains", len(y-x), "losses", sorted(x-y))
            assert x <= y
        if name == "learned":
            active = [r for r in new if int(r["priority"])]
            print("front present", len(active), "scored", sum(bool(r["choices"]) for r in active),
                  "complete", sum(r["n"] == r["end"] for r in active))
        print(f"{name.title()}Test passed={total} failed=0 skipped=0")

inputs = [line.split("\t") for line in Path("tests/iter20.tsv").read_text().splitlines()]
old, new = (last(read(folder, "phone")) for folder in (before, after))
assert len(old) == len(new) == len(inputs) == 3
for (_, target, digits, reading), a, b in zip(inputs, old, new):
    assert a["first"] in a["front"].split(",") and not a["choices"] and int(a["end"]) < len(digits)
    assert b["eligible"] == "true" and int(b["paths"]) > 0 and b["panel"] and b["retained"] == "true"
    choices = b["choices"].split(",")
    assert len(set(choices)) == len(choices) <= 9
    assert b["first"] == choices[int(b["winner"])] and int(b["end"]) == len(digits)
    assert b["preview"].replace("'", "").translate(str.maketrans("abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999")) == digits
    print(len(digits), "preview", b["preview"], "first", b["first"], "target", b["rank"],
          "expanded", b["expandedRank"], "choice", choices.index(target)+1 if target in choices else 0)
print("SentenceTest passed=3 failed=0 skipped=0")

with (root / "latency.tsv").open("w") as out:
    print("profile", "keys", "sample", "n", "mean_ms", "median_ms", "p95_ms", "beam_median_ms", "beam_p95_ms", sep="\t", file=out)
    for folder in (before, after):
        all_rows = read(folder, "latency")
        assert len(all_rows) == 11 * sum(len(row[2]) for row in inputs)
        for _, target, digits, _ in inputs:
            steps = [r for r in all_rows if r["target"] == target and int(r["id"]) > len(inputs)]
            assert len(steps) == 10 * len(digits) and len(last(steps)) == 10
            if folder == after:
                assert all(r["end"] == r["keys"] and r["choices"] for r in last(steps))
            for label, rows in [("all", steps), ("end", last(steps)), ("49+", [r for r in steps if int(r["n"]) > 48])]:
                if not rows:
                    continue
                times, beam = (sorted(int(r[k])/1e6 for r in rows) for k in ("ns", "beam_ns"))
                i = ceil(.95*len(rows))-1
                stats = mean(times), median(times), times[i], median(beam), beam[i]
                print(folder.name, len(digits), label, len(rows), *(f"{x:.3f}" for x in stats), sep="\t", file=out)
print("TimingTest passed=6 failed=0 skipped=0")
