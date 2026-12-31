"""Make aliases for the dictionary's own spellings. Rime still segments and ranks."""
from pathlib import Path
import hashlib
import re
import shutil
import sys

out = Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=True)
dictionary = Path("engine/data/pinyin_simp.dict.yaml")
extra = dictionary.with_name("idiom-extra.tsv")
idioms = []
for number, line in enumerate(extra.read_text(encoding="utf8").splitlines(), 1):
    fields = line.split("\t")
    if len(fields) != 3:
        raise ValueError(f"{extra}:{number}: expected word, syllables and weight")
    word, code, weight = fields
    code = code.replace("\u3000", " ")
    if word == "吸风饮露" and code == "xi fen\u0261 yin lu":
        code = "xi feng yin lu"
    if len(word) != 4 or not re.fullmatch(r"[a-z]+(?: [a-z]+){3}", code):
        raise ValueError(f"{extra}:{number}: expected four characters and lowercase ASCII syllables")
    if not re.fullmatch(r"-?[0-9]+", weight):
        raise ValueError(f"{extra}:{number}: expected integer weight")
    idioms.append(f"{word}\t{code}\t{weight}\n")
shutil.copyfile(dictionary, out / dictionary.name)
with (out / dictionary.name).open("a", encoding="utf8", newline="\n") as output:
    output.writelines(idioms)
with (out / "idioms.txt").open("w", encoding="utf8", newline="\n") as output:
    output.writelines(line.partition("\t")[0] + "\n" for line in idioms)
shutil.copyfile("engine/default.yaml", out / "default.yaml")
weights = {}
for line in dictionary.read_text(encoding="utf8").splitlines():
    if "\t" not in line or line.startswith("#"):
        continue
    word, code, weight = line.split("\t")
    for syllable in code.split():
        assert syllable.isascii() and syllable.isalpha() and syllable.islower()
        weights.setdefault(syllable, 0)
    if " " not in code:
        weights[code] += int(weight)
table = str.maketrans("abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999")
aliases, choices = [], []
for syllable in sorted(weights, key=lambda s: (-weights[s], s)):
    digits = syllable.translate(table)
    aliases.append(f"    - 'derive/^{syllable}$/{digits}/'")
    choices.append(f"{digits}\t{syllable}\n")
template = Path("engine/jiugong.schema.in").read_text(encoding="utf8")
(out / "jiugong.schema.yaml").write_text(template.replace("@DERIVE@", "\n".join(aliases)), encoding="utf8")
(out / "spellings.tsv").write_text("".join(choices), encoding="ascii")

# Pin the 6,763 GB2312 Han characters at build time. Android's "GB2312"
# alias can include GBK extensions. One bit per U+4E00..U+9FFF code point.
han = bytearray((0xa000 - 0x4e00) // 8)
for i in range(len(han) * 8):
    if chr(0x4e00 + i).encode("gb2312", errors="ignore"):
        han[i // 8] |= 1 << (i % 8)
if hashlib.sha256(han).hexdigest() != "a87415e3791f08e3a2e54ea7ed18357b1cebac45ac9ed1a938e56d7469aac620":
    raise ValueError("unexpected GB2312 Han repertoire")
(out / "common-han.bin").write_bytes(han)
