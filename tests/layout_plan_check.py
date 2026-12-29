#!/usr/bin/env python3
# 已退役，仅供 031 设计稿考古，不校验当前键盘，不接入 tests/run.sh。
"""离线核对 031 规划表、图注和实际 SVG 元素。运行目录不限。"""
from math import isclose
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

DOCS = Path(__file__).resolve().parents[1] / "docs"
passed = failed = 0


def check(name, test, *args):
    global passed, failed
    try:
        test(*args)
    except Exception as error:
        failed += 1
        print(f"失败　{name}　{type(error).__name__} {error}")
    else:
        passed += 1
        print(f"通过　{name}")


def equal(actual, expected):
    if actual != expected:
        raise ValueError(f"读到 {actual!r}，期望 {expected!r}")


def near(actual, expected, where):
    if len(actual) != len(expected) or any(
        not isclose(a, b, abs_tol=0.01) for a, b in zip(actual, expected)
    ):
        raise ValueError(f"{where} 读到 {actual}，期望 {expected}")


def attrs(node, names):
    return [float(node.attrib[name]) for name in names.split()]


def table(name, columns=None):
    rows = [row[1:] for row in tables
            if row[0] == name and (columns is None or len(row) == columns)]
    equal(len(rows), 1)
    return rows[0]


def audit():
    for line in ("18/19/19/19/18", "18/12/40/12/18",
                 "0.65/0.65/0.65/1.7/0.65/0.65/0.65", "2 + 7 + 1.25 = 10.25"):
        equal(line in md, True)
    # 旧底行是双层分配。侧列先分，只有中央净宽参与 12/40/12。
    center = 354 * 57 / 93
    widths = [354 * 18 / 93 - 6, center / 3 - 6, (center - 18) * 12 / 64,
              (center - 18) * 40 / 64, 294 / 10, 300 / 10.25,
              600 / 10.25, 375 / 10.25, 312 * .65 / 5.6, 312 * 1.7 / 5.6]
    rows = [r for r in tables if len(r) == 5 and r[3] in ("56 / 39", "180 / 129", "118 / 84")]
    near([float(rows[i][2]) for i in (0, 1, 7, 8, 10, 13, 12, 14, 15, 17)],
         widths, "现行净宽")


def heights():
    for name, heights in [("栏高", [60, 60]), ("行槽", [62, 45]), ("单键高", [56, 39]),
                          ("左列高", [180, 129]), ("双行回车高", [118, 84]),
                          ("总高", [315, 247])]:
        equal(list(map(int, table(name))), heights)
    for i, step in enumerate([62, 45]):
        equal(60 + 3 + 4 * step + 4, int(table("总高")[i]))
        for count, name in enumerate(("单键高", "双行回车高", "左列高"), 1):
            equal(count * step - 6, int(table(name)[i]))
    equal("60 dp 候选框替换工具栏" in html, True)


def offline():
    equal(bool(re.search(r'@import|@font-face|url\s*\(|https?:|<script\b|<link\b', html, re.I)), False)
    ids = [node.get("id") for node in root.iter() if "id" in node.attrib]
    equal(len(ids), len(set(ids)))
    for node in root.iter():
        equal("src" in node.attrib, False)
        for name, value in node.attrib.items():
            if name.endswith("href"):
                equal(value.startswith("#") and value[1:] in ids, True)
    equal("system-ui" in root.findtext("head/style"), True)
    equal("width=device-width" in root.find('head/meta[@name="viewport"]').get("content"), True)


def figures():
    equal(len(root.findall(".//figure")), 4)
    equal(set(views), {(p, t) for p in pages for t in ("light", "dark")})
    for (page, theme), fig in views.items():
        svg = fig.find("svg")
        equal(svg.get("viewBox"), "0 0 360 315")
        equal([child.tag for child in svg], ["use"])
        equal(svg.find("use").attrib, {"href": "#" + page})
        equal(fig.findtext("h2/small"), {"light": "浅色", "dark": "深色"}[theme])
        equal(fig.find("h2").text.strip(), pages[page] + "页")
        equal(len(fig.findall("figcaption/div")), 2 if page == "nine" else 4)
        near(attrs(groups[page].find("rect"), "x y width height"), [0, 0, 360, 315], page)


def toolbar():
    bar = root.find('.//defs/g[@id="bar"]')
    near(attrs(bar.find("rect"), "x y width height"), [0, 0, 360, 60], "栏")
    circles = bar.findall("circle")
    equal(len(circles), 4)
    for dot, x in zip(circles, [32, 224, 276, 328]):
        near(attrs(dot, "cx cy r"), [x, 30, 24], "圆钮")
    equal([node.get("aria-label") for node in bar.iter() if "aria-label" in node.attrib],
          ["工具菜单", "剪贴板", "常用语", "收起"])
    for group in groups.values():
        equal(group.find("use").attrib, {"href": "#bar"})


def weights(source):
    result = []
    for item in source.split("/"):
        parts = item.split("×")
        value = float(parts[0])
        repeat = int(parts[1]) if len(parts) == 2 else 1
        result.extend([value] * repeat)
    return result


def row(page, name, expected):
    title = pages[page] + name
    raw, total, dimensions = table(title)
    w = weights(raw)
    equal(w, expected)
    equal(float(total), sum(w))
    for theme in ("light", "dark"):
        lines = views[page, theme].findall("figcaption/div")
        caption, = [el for el in lines if el.findtext("b") == name + "权重"]
        equal(weights(caption.findtext("em")), w)
        equal(caption.findtext("small"), f"和 {sum(w):g}")
    if page == "nine":
        # 外层三个槽等比划分。中槽再扣三个键的横边距。
        middle = sum(w[1:4])
        available = 352 * middle / sum(w) - 12
        side = 352 * w[0] / sum(w) - 4
        widths = [side] + [available * i / middle for i in w[1:4]] + [side]
    else:
        empty = name == "次行"
        room = 352 - 4 * (len(w) - int(empty))
        widths = [room * i / sum(w) for i in w]
        if empty:  # 两个半槽各含一侧 2 dp 边距
            widths[0] += 2
            widths[-1] += 2
    near(list(map(float, dimensions.split("/"))), widths, title)
    return widths


def face(page, key):
    return keys[page][key].find('rect[@class="face"]')


def locate(page, key, x, y, width, height=56):
    node = face(page, key)
    near(attrs(node, "x y width height rx"), [x, y, width, height, 10], pages[page] + key)


def nine_main():
    widths = row("nine", "主区", [31, 38, 38, 38, 31])
    for i, key in enumerate(digits):
        col, line = i % 3, i // 3
        x = 6 + sum(widths[:col+1]) + 4 * (col+1)
        locate("nine", key, x, 66 + line * 62, widths[col+1])
    for i, key in enumerate(["删除", "重输", "回车"]):
        locate("nine", key, 354-widths[4], 66+i*62, widths[4], 118 if i == 2 else 56)


def nine_bottom():
    widths = row("nine", "底行", [31, 19, 76, 19, 31])
    x = 6
    for key, width in zip(["符号", "123", "空格", "中/英", "回车"], widths):
        tall = key == "回车"
        locate("nine", key, x, 190 if tall else 252, width, 118 if tall else 56)
        x += width + 4
    near([x - 4], [354], "右沿")


def punctuation():
    rail = groups["nine"].find('g[@id="punctuation"]')
    near(attrs(rail.find("rect"), "x y width height rx"), [6, 66, 58, 180, 10], "左列")
    equal([el.text for el in rail.findall("text")], list("，。？！"))
    equal(len(rail.findall("line")), 3)
    for el, y in zip(rail.findall("text"), [88, 133, 178, 223.5]):
        near(attrs(el, "x y font-size"), [35, y, 21], "标点")
    for el, y in zip(rail.findall("line"), [110.5, 155.5, 200.5]):
        equal(el.get("class"), "divider")
        near(attrs(el, "x1 x2 y1 y2"), [14, 56, y, y], "分隔线")
    equal(".divider { stroke:var(--muted); stroke-width:1; opacity:.25 }" in html, True)
    equal(float(face("nine", "符号").get("y")) - (66+180), 6)


def english_line(index, name, labels, distribution):
    widths = row("english", name, distribution)
    x = 6
    if index == 1:
        x += widths[0]
        widths = widths[1:-1]
    equal(len(labels), len(widths))
    for key, width in zip(labels, widths):
        locate("english", key, x, 66 + index * 62, width)
        x += width + 4
    near([x-4], [336.4 if index == 1 else 354], "英文行末")


def legend(page, main, hints, functions):
    equal(len(groups[page].findall('g[@aria-label]')), len(main)+len(functions))
    equal(set(keys[page]), set(main) | set(functions))
    for key, group in keys[page].items():
        x, y, w, h = attrs(face(page, key), "x y width height")
        primary = key in main
        is_input = primary or key in ("，", "。", "空格")
        equal(group.get("class"), "key input" if is_input else "key function")
        titles = group.findall('text[@class="title"]')
        if key == "删除":
            equal(len(titles), 0)
            equal(group.find("use").get("href"), "#erase")
            near(attrs(group.find("use"), "x y"), [x+w/2-11, y+17], key)
        else:
            size = (18 if page == "nine" else 20) if primary else {
                "中/英": 14, "，": 21, "。": 21}.get(key, 16)
            equal([node.text for node in titles], [key])
            near(attrs(titles[0], "x y font-size"), [x+w/2, y+h/2+9*primary, size], key)
        hint = hints.get(key, "")
        corners = group.findall('text[@class="hint"]')
        equal([el.text for el in corners], [hint] if hint else [])
        if hint:
            near(attrs(corners[0], "x y font-size"), [x+w-4, y+10, 12], key+" 角标")


def mapping():
    for letters, values in zip(alphabet, holds):
        equal(table(letters, columns=2), ["`" + " ".join(c or "∅" for c in values) + "`"])
    equal("1–9" in md and "长按出 0" in md, True)


def detail(page, labels):
    # 逐键表与权重表分开校验，防止调整方案时只改其中一处。
    section = md.split("、" + pages[page] + "页主方案", 1)[1].split("\n## ", 1)[0]
    seen = set()
    for line in section.splitlines():
        if not line.startswith("| ") or not re.search(r"\d × \d", line):
            continue
        name, weight, size, _ = [cell.strip() for cell in line.split("|")[1:-1]]
        key = labels.get(name, name)
        seen.add(key)
        if key == "左列":
            shape = groups[page].find('g[@id="punctuation"]/rect')
        else:
            shape = face(page, key)
        width, height = attrs(shape, "width height")
        span = {"左列": 3, "回车": 2}.get(key, 1) if page == "nine" else 1
        near([float(n) for n in re.split(" × | / ", size.lstrip("各 "))],
             [width, height, 45*span-6], name)
        equal(int(re.search(r"\d+", weight).group()), expected[page][key])
    equal(seen, set(expected[page]))


def space(page, target, old_space, old_switch):
    x, width = attrs(face(page, "空格"), "x width")
    switch, = attrs(face(page, "中/英"), "width")
    near([x+width/2, width, switch], [180, target, 36], "空格与中/英")
    equal(width > old_space and switch < old_switch and width == switch * (target // 36), True)
    for theme in ("light", "dark"):
        equal(views[page, theme].findtext("h2/span"), f"空格 {target} dp")
    if page == "english":
        vx, vw = attrs(face(page, "v"), "x width")
        near([vx+vw/2], [180], "v 中线")


if __name__ == "__main__":
    try:
        md = (DOCS / "layout-plan-20261229.md").read_text(encoding="utf-8")
        html = (DOCS / "layout-plan-20261229.html").read_text(encoding="utf-8")
        tables = [[c.strip() for c in line.split("|")[1:-1]]
                  for line in md.splitlines() if line.startswith("| ")]
        root = ET.fromstring(html)
        pages = {"nine": "九键", "english": "英文"}
        views = {(fig.find("svg/use").attrib["href"][1:], fig.attrib["class"]): fig
                 for fig in root.findall(".//figure")}
        groups = {p: root.find(f'.//defs/g[@id="{p}"]') for p in pages}
        keys = {p: {g.attrib["aria-label"]: g for g in group.findall("g[@aria-label]")}
                for p, group in groups.items()}
    except (OSError, ET.ParseError, KeyError, AttributeError) as error:
        sys.exit(f"失败　读取规划与图形　{error}\n合计　通过 0，失败 1，跳过 0")

    digits = "@# ABC DEF GHI JKL MNO PQRS TUV WXYZ".split()
    alphabet = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
    holds = [list("1234567890"), list("-/:;()~'\""), ["@", "-", "#", "&", "?!", "…", ""]]
    bottom = ["符号", "123", "，", "空格", "。", "中/英", "回车"]
    check("现行两页权重与 360 dp 净宽", audit)
    check("候选框 60，四行总高竖 315 / 横 247", heights)
    check("单文件、系统字体、仅内部引用", offline)
    check("两页各浅深两图，画布均为 360 × 315", figures)
    check("两页共用 60 高工具栏与四枚 48 圆钮", toolbar)
    check("九键主区权重和 176，三行九键与右列坐标", nine_main)
    check("九键底行权重和 176，净宽与 118 高回车", nine_bottom)
    check("左列 180 高，四标点三细线，符号上方空 6", punctuation)
    check("九键标签、字号、分层与 1–9、0 角标", legend, "nine", digits,
          dict(zip(digits, "123456789"), 空格="0"), ["删除", "重输", "回车", "符号", "123", "空格", "中/英"])
    check("英文首行权重和 10，十键净宽与坐标", english_line, 0, "首行", alphabet[0], [1]*10)
    check("英文次行权重和 10，半槽与九键坐标", english_line, 1, "次行", alphabet[1], [.5]+[1]*9+[.5])
    check("英文第三行权重和 395，两端各 48.8", english_line, 2, "第三行",
          ["大写"]+list(alphabet[2])+["删除"], [61]+[39]*7+[61])
    check("英文底行权重和 54，七键顺序、净宽与坐标", english_line, 3, "底行", bottom, [7,6,5,18,5,6,7])
    check("文档逐键长按映射，m 无角标", mapping)
    check("英文标签、字号、分层与全部长按角标", legend, "english", list("".join(alphabet)),
          dict(zip("".join(alphabet), sum(holds, [])), 空格="0"), bottom+["删除", "大写"])
    expected = {
        "nine": {"左列": 31, "@#": 38, "删除": 31, "回车": 31, "符号": 31,
                 "123": 19, "空格": 76, "中/英": 19},
        "english": {"q": 1, "a": 1, "z": 39, "大写": 61, "删除": 61,
                    **dict(zip(bottom, [7, 6, 5, 18, 5, 6, 7]))},
    }
    check("九键逐键尺寸表与图形、横屏跨度一致", detail, "nine",
          {"@# ABC DEF / GHI JKL MNO / PQRS TUV WXYZ": "@#", "删除、重输": "删除", "空格⁰": "空格"})
    check("英文逐键尺寸表与图形、横屏跨度一致", detail, "english",
          {**{letters: letters[0] for letters in alphabet}, "大写键": "大写", "空格⁰": "空格"})
    center_net = 354 * 57 / 93 - 18
    check("九键空格居中拓宽至 144，中/英缩至 36，比例 4 倍", space, "nine",
          144, center_net * 40/64, center_net * 12/64)
    check("英文空格与 v 居中，空格 108，中/英 36，比例 3 倍", space, "english",
          108, 312 * 1.7/5.6, 312 * .65/5.6)
    print(f"合计　通过 {passed}，失败 {failed}，跳过 0")
    sys.exit(int(failed > 0))
