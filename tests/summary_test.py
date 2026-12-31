from summary import summarize

count = 0


def verify(name, lines, ok, counts):
    global count
    output = []
    result = summarize(lines.split("|"), {"DemoTest"}, output.append)
    if result != ok or ("PASS=%d FAIL=%d SKIP=%d" % counts) not in output:
        raise AssertionError(name)
    count += 1
    print("PASS", name)


verify("显式失败与跳过分别计数且失败返回非零",
       "PASS a|SKIP b|FAIL c|DemoTest passed=1 failed=1 skipped=1", False, (1, 1, 1))
verify("旧式通过小计也不能掩盖失败", "FAIL b|PASS a|DemoTest passed=1", False, (1, 1, 0))
verify("显式跳过不记为通过", "SKIP a|PASS b|DemoTest passed=1", True, (1, 0, 1))
verify("拒绝跳过数矛盾", "SKIP a|PASS b|DemoTest passed=1 skipped=0", False, (1, 0, 1))
verify("拒绝同用例异状态", "SKIP x|PASS x|DemoTest passed=1", False, (1, 0, 1))
verify("拒绝同用例同状态重复", "PASS x|PASS x|DemoTest passed=2", False, (2, 0, 0))
verify("拒绝通过数矛盾", "PASS a|DemoTest passed=2", False, (1, 0, 0))
verify("拒绝重复套件", "PASS a|DemoTest passed=1|PASS a|DemoTest passed=1", False, (2, 0, 0))
verify("拒绝尾部孤立状态", "PASS a|DemoTest passed=1|SKIP b", False, (1, 0, 1))
verify("拒绝伪造汇总行", "PASS a|DemoTest passed=1|PASS=1 FAIL=0 SKIP=0", False, (1, 0, 0))
print("SummaryTest passed=" + str(count))
