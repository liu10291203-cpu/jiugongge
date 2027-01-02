"""Count the actual case lines, then cross-check every suite's own totals."""
import re
import sys
from collections import Counter

SUITES = set("""EngineTest CachedTest LogStoreTest PolicyTest ServiceTest Iteration22Test PersonalMemoryTest AssociationTest LocalTextsTest
                InitialsTest SymbolLayoutTest StyleTest KeyboardGridTest EnterActionLabelTest Review047Test
                BackupTest LexiconTest LayoutEditorTest AutoEvolveTest Build074aTest Build074bTest ToolbarTest SummaryTest ApkTest
                InputTraceTest""".split())
STATUS = re.compile(r"(PASS|FAIL|SKIP)(?:\s+|$)(.*)")
REPORT = re.compile(r"(\w+Test) passed=(\d+)(?: failed=(\d+))?(?: skipped=(\d+))?")


def summarize(lines, expected=SUITES, echo=print):
    seen = set()
    total, cases = Counter(), Counter()
    labels, errors = set(), []
    for raw in lines:
        line = raw.strip()
        echo(line)
        status = STATUS.fullmatch(line)
        report = REPORT.fullmatch(line)
        if status:
            result, name = status.groups()
            total[result] += 1
            cases[result] += 1
            if not name:
                errors.append("空用例")
            elif name in labels:
                errors.append("同一用例重复：" + name)
            else:
                labels.add(name)
        elif report:
            suite, passed, failed, skipped = report.groups()
            if suite in seen or suite not in expected or not cases:
                errors.append(suite + " 重复、未知或没有用例")
            seen.add(suite)
            for field, value in zip(("PASS", "FAIL", "SKIP"), (passed, failed, skipped)):
                if value is not None and int(value) != cases[field]:
                    errors.append(suite + " " + field + " 计数不一致")
            cases.clear()
            labels.clear()
        elif re.match(r"(?:PASS|FAIL|SKIP)=|\w+Test\s+passed=", line):
            errors.append("不接受嵌套总数或格式异常的报告")
    if cases or seen != expected:
        errors.append("套件缺失或存在未归组用例")
    echo("PASS=%d FAIL=%d SKIP=%d" % (total["PASS"], total["FAIL"], total["SKIP"]))
    for error in errors:
        echo("ERROR " + error)
    return not errors and not total["FAIL"]


if __name__ == "__main__":
    sys.exit(0 if summarize(sys.stdin) else 1)
