from hashlib import sha256
from pathlib import Path


everyday = """
我去+学校 明天+上班 今天+工作 晚上+吃饭 早上+起床 中午+休息 下午+开会 周末+回家
一起+出去 出门+小心 注意+安全 路上+慢点 早点+睡觉 记得+喝水 现在+出发 马上+回来
已经+到了 还有+时间 没有+关系 非常+感谢 真的+不错 有点+担心 特别+喜欢 不太+清楚
天气+很好 外面+下雨 里面+有人 家里+没人 快点+过来 等我+一下 下次+再说 明年+再见
帮我+看看 给你+电话 请你+帮忙 麻烦+大家 谢谢+支持 欢迎+光临 祝你+幸福 生日+快乐
身体+健康 生活+愉快 新年+快乐 万事+如意 工作+顺利 考试+成功 继续+努力 加油+学习
打开+电脑 关闭+窗口 保存+文件 输入+密码 检查+网络 下载+软件 安装+系统 解决+问题
收到+消息 回复+邮件 发送+短信 联系+方式 手机+号码 会议+记录 修改+内容 查看+图片
准备+晚饭 出去+散步 记得+吃药 去+医院 到+公司 在+北京 买+东西 看+电影
坐+地铁 听+音乐 玩+游戏 学+英语 吃+水果 喝+咖啡 做+作业 回+宿舍
""".split()

digits = str.maketrans("abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999")
readings = {}
for line in Path("engine/data/pinyin_simp.dict.yaml").read_text(encoding="utf-8").splitlines():
    if "\t" in line and not line.startswith("#"):
        word, reading, weight = line.split("\t")
        readings[word] = max(readings.get(word, (-1, "")), (int(weight), reading))


def emit(previous, expected):
    code = readings[expected][1].replace(" ", "").translate(digits)
    assert code.isdigit() and len(expected) == 2
    print(previous, code, expected, sep="\t")


pairs = [tuple(pair.split("+")) for pair in everyday]
assert len(set(pairs)) == len(pairs) == 80
for previous, expected in pairs:
    emit(previous, expected)
for size in (3, 4):
    pool = [word for word in readings if len(word) == size
            and word[:-2] in readings and word[-2:] in readings
            and (word[:-2], word[-2:]) not in pairs
            and readings[word][1] == readings[word[:-2]][1] + " " + readings[word[-2:]][1]
            and len(word.encode("gb2312", errors="ignore")) == 2 * size]
    assert len(pool) >= 240
    for word in sorted(pool, key=lambda text: sha256(text.encode()).digest())[:240]:
        emit(word[:-2], word[-2:])
