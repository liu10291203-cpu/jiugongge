package app.jiugong.ime;

import java.util.*;

/**
 * Small, bounded supplement to Rime's sentence, for unseparated keys only.
 * The grammar supplies local transitions, never new readings or frequencies.
 * Index shared, search scratch local to the worker. No input retained.
 */
final class SentencePaths {
    private static final int WIDTH = 12;
    private static final int RESERVE = 8;
    private final Map<String, List<Token>> initials = new HashMap<>(), full = new HashMap<>();
    private final Map<String, List<Token>> variants = new HashMap<>();

    // Right-hand tags are ordered by preference. A period permits termination.
    private enum Tag {
        START("PTDBNQAMVI"),
        P("TMAVQIBG."),           // person
        T("TPVAIMBDG"),         // time
        N("AVGIMQEB."),          // noun
        D("N"),                   // determiner
        A("VIMB"),               // adverb
        M("VIAB"),               // modal
        V("NDPTQG"),           // transitive
        I("E."),                // intransitive or state
        B("PNDB"),                 // preposition
        G("NVD"),                 // 的
        E("."),                   // sentence particle
        Q("IVAMN.");              // question word
        final String next;
        Tag(String next) { this.next = next; }
    }

    SentencePaths(Composition c) {
        add(c, Tag.P, "我 你 他 她 我们 你们 他们 大家 自己 朋友 孩子 客户 同事 老师 老板 爸爸 妈妈");
        add(c, Tag.T, "今天 明天 昨天 现在 今年 明年 上午 下午 中午 晚上 早上 早晨 最近 周末 周一 周五 星期一 " +
                "星期天 上周 下周 以后 之前 今天晚上 明天早上 今天下午 昨天晚上 下班以后 一会 等会 " +
                "一点 两点 三点 四点 五点 六点 七点 八点 九点 十点 十一点 十二点 这个月");
        add(c, Tag.N, "时间 地点 工作 生活 公司 学校 医院 公园 超市 银行 家 家里 门口 路上 办公室 地铁站 " +
                "火车站 文件 资料 邮件 消息 信息 电话 手机 电脑 地址 快递 天气 东西 衣服 水果 苹果 电影 " +
                "问题 事情 会议 方案 项目 客户 功能 报告 结果 数据 计划 活动 任务 产品 系统 设备 订单 " +
                "生日 礼物 主意 意见 朋友 负责人 公交车 输入法 身份证 一下 一遍 一斤 几分钟");
        add(c, Tag.D, "这个 那个 一个 一张 一本 一杯 一份 这件 这次 这家 我的 你的 我们的 他们的");
        add(c, Tag.A, "已经 正在 可能 还是 一起 马上 刚刚 刚才 最近 今天 又 都 再 还 也 就 很 太 真 刚 " +
                "还没 没有 不要 尽快 重新 提前 早点 直接 一定 随时 非常 有点 真的 准时");
        add(c, Tag.M, "要 想 会 可以 应该 能 需要 希望 能够 不能 准备 打算 觉得 可能 想要 不用");
        add(c, Tag.V, "有 没有 是 在 吃 喝 买 去 找 看 说 问 等 叫 发 做 用 给 帮 要 知道 喜欢 认识 " +
                "收到 回复 联系 通知 看看 处理 申请 确认 安排 参加 检查 解决 完成 讨论 修改 取消 确定 " +
                "开始 准备 看到 发给 打开 记得 忘了 带上 放在 了解 注意 需要 希望 连接");
        add(c, Tag.I, "来 去 回 回来 回去 出去 到 到家 回家 上班 下班 开会 加班 上线 工作 休息 睡觉 睡着 " +
                "起床 吃饭 出门 见面 打电话 看电影 出差 上网 有空 有时间 没问题 不知道 没关系 好 不错 " +
                "忙 冷 热 行 不行 可以 清楚 知道 解决 完成 取消 确定 开始 结束 不舒服 好了 到了 去了 " +
                "来了 怎么样 好不好");
        add(c, Tag.B, "在 从 到 和 跟 给 把 帮 请 让 对 向 为 为了");
        add(c, Tag.G, "的");
        add(c, Tag.E, "了 吗 呢 吧 啊 啦 好吗 了吗 没有 是吗");
        add(c, Tag.Q, "谁 什么时候 哪里 哪儿 什么 怎么 为什么 多少 几点 怎么样 多远 多少钱");
    }

    private static final class Token {
        final String word, reading;
        final Tag tag;
        final double score;

        Token(String word, String reading, Tag tag, int weight) {
            this.word = word;
            this.reading = reading;
            this.tag = tag;
            int n = word.length();
            // Compare frequencies within length bands. Prefer a complete phrase
            // to an accidental chain of individually common single characters.
            double normalized = (double) weight / (n == 1 ? 200000 : n == 2 ? 30000 : n == 3 ? 2000 : 500);
            score = Math.max(-1.5, Math.min(1.5, Math.log(normalized))) * .35 + (n - 2) * .8;
        }
    }

    private void add(Composition c, Tag tag, String words) {
        for (String word : words.split(" ")) {
            String reading = c.mainReading(word);
            if (reading == null || !c.commonHan(word)) continue;
            Token token = new Token(word, reading, tag, c.weight(word));
            StringBuilder shortKey = new StringBuilder(), fullKey = new StringBuilder();
            for (String part : reading.split(" ")) {
                shortKey.append(InitialFallback.keyOf(part.charAt(0)));
                fullKey.append(c.digitsFor(part));
            }
            initials.computeIfAbsent(shortKey.toString(), k -> new ArrayList<>()).add(token);
            full.computeIfAbsent(fullKey.toString(), k -> new ArrayList<>()).add(token);
            variants.computeIfAbsent(shortKey.toString(), k -> new ArrayList<>()).add(token);
            // Additional pronunciations are only for the ambiguous initial index.
            for (String alternate : c.sentenceReadings(word)) {
                if (alternate.equals(reading)) continue;
                StringBuilder code = new StringBuilder();
                for (String part : alternate.split(" ")) code.append(InitialFallback.keyOf(part.charAt(0)));
                variants.computeIfAbsent(code.toString(), k -> new ArrayList<>())
                        .add(new Token(word, alternate, tag, c.readingWeight(word, alternate)));
            }
        }
    }

    private static final class Path {
        final String text, verb;
        final Tag last;
        final Token tail;
        final int previousLength;
        final double score;
        final int phrases;
        final boolean predicate, negative;

        Path() {
            text = "";
            verb = "";
            last = Tag.START;
            tail = null;
            previousLength = 0;
            score = 0;
            phrases = 0;
            predicate = negative = false;
        }

        Path(Path prev, Token token, double score) {
            last = token.tag;
            tail = token;
            previousLength = prev.tail == null ? 0 : prev.tail.word.length();
            this.score = score;
            text = prev.text + token.word;
            verb = last == Tag.V ? token.word : last == Tag.D ? prev.verb : "";
            phrases = prev.phrases + (token.word.length() > 1 ? 1 : 0);
            negative = prev.last == Tag.A && prev.text.endsWith("没");
            predicate = prev.predicate || last == Tag.V || last == Tag.I;
        }
    }

    // Keep the top WIDTH unchanged. In the remaining slots, take the best
    // continuation per pair of final word lengths, reading and grammatical tag.
    // Paths in a beam end at the same key, so lengths identify both boundaries.
    private static void offer(List<Path> next, Path p, Token token, double score, boolean diverse) {
        int limit = diverse ? WIDTH + RESERVE : WIDTH;
        if (next.size() == limit && score <= next.get(limit - 1).score) return;
        int at = 0;
        while (at < next.size() && next.get(at).score >= score) at++;
        next.add(at, new Path(p, token, score));
        if (diverse && next.size() > WIDTH) {
            // Remove later duplicates of the inserted or displaced state.
            for (int i = next.size() - 1; i >= WIDTH; i--) {
                Path path = next.get(i);
                for (int j = 0; j < i; j++) {
                    Path other = next.get(j);
                    if (path.last == other.last && path.previousLength == other.previousLength
                            && path.tail.reading.equals(other.tail.reading)) {
                        next.remove(i);
                        break;
                    }
                }
            }
        }
        if (next.size() > limit) next.remove(limit);
    }

    // Reconstruct the reading on the UI snapshot from the same word arcs.
    // Match complete tokens, so a polyphone does not inherit its isolated reading.
    String reading(String word, String key) {
        if (key.length() < 7 || key.length() > 13 || word.length() != key.length()) return null;
        String[] suffix = new String[key.length() + 1];
        suffix[key.length()] = "";
        for (int i = key.length() - 1; i >= 0; i--) {
            for (int j = Math.min(i + 4, key.length()); j > i && suffix[i] == null; j--) {
                if (suffix[j] == null) continue;
                List<Token> row = variants.get(key.substring(i, j));
                if (row == null) continue;
                for (Token token : row) if (word.startsWith(token.word, i)) {
                    suffix[i] = token.reading + (suffix[j].isEmpty() ? "" : " " + suffix[j]);
                    break;
                }
            }
        }
        return suffix[0];
    }

    private static final Set<String> STATES = new HashSet<>(Arrays.asList(
            "好", "忙", "冷", "热", "不舒服", "清楚", "不错", "不行"));
    private static final Set<String> EVENTS = new HashSet<>(Arrays.asList(
            "会议", "活动", "工作", "项目", "计划"));
    private static final Set<String> PLACES = new HashSet<>(Arrays.asList(
            "公司", "学校", "医院", "家", "家里", "门口", "路上", "办公室", "公园", "超市",
            "银行", "地铁站", "火车站"));

    private static boolean isDay(String text) {
        return text.endsWith("天") || text.endsWith("周") || text.endsWith("周末");
    }

    List<String> search(String key, boolean abbreviated) {
        List<String> original = search(key, abbreviated, false);
        if (!abbreviated || original.isEmpty()) return original;
        // A new prefix can score very highly on the final key. Keep the original
        // first two selections intact and reserve one of the first three
        // places for a distinct path. Keep the displaced choice immediately after it.
        boolean inserted = false;
        for (String text : search(key, true, true)) {
            if (original.contains(text)) continue;
            original.add(inserted ? original.size() : Math.min(2, original.size()), text);
            inserted = true;
            if (original.size() == 6) break;
        }
        return original;
    }

    private List<String> search(String key, boolean abbreviated, boolean diverse) {
        Map<String, List<Token>> table = !abbreviated ? full : diverse ? variants : initials;
        int size = key.length();
        List<List<Path>> beam = new ArrayList<>(size + 1);
        for (int i = 0; i <= size; i++) beam.add(new ArrayList<>());
        beam.get(0).add(new Path());
        for (int i = 0; i < size; i++) {
            if (beam.get(i).isEmpty()) continue;
            int limit = Math.min(size, i + (abbreviated ? 4 : 24));
            for (int j = i + 1; j <= limit; j++) {
                List<Token> row = table.get(key.substring(i, j));
                if (row == null) continue;
                List<Path> next = beam.get(j);
                for (Token token : row) for (Path p : beam.get(i)) {
                    int rank = p.last.next.indexOf(token.tag.name());
                    if (rank < 0 || p.text.endsWith(token.word)) continue;
                    if (j == size && (token.tag.next.indexOf('.') < 0
                            || !p.predicate && token.tag != Tag.I && token.tag != Tag.V)) continue;
                    double score = p.score + token.score - rank * .16;
                    // Time, person and object positions carry stronger evidence
                    // than a string of isolated high-frequency predicates.
                    if (p.last == Tag.START && token.tag == Tag.T) score += .55;
                    if (p.last == Tag.T && token.tag == Tag.T) {
                        boolean hour = token.word.endsWith("点");
                        if (hour ? p.text.endsWith("点") : !isDay(p.text)
                                || !"上午 下午 中午 晚上 早上 早晨".contains(token.word)) continue;
                        score += 1.1;
                    }
                    if (!abbreviated && p.last == Tag.T && token.word.endsWith("点")) score += .9;
                    if (p.last == Tag.V && token.tag == Tag.T && !p.text.endsWith("希望")) continue;
                    if (p.last == Tag.V && token.tag == Tag.P && j < size) score -= .45;
                    if (p.last == Tag.V && token.tag == Tag.Q) score += .9;
                    if (p.last == Tag.B && token.tag == Tag.P) score += 1;
                    // Restrict ambiguous initials using adjacent parts of speech.
                    // Keep these constraints out of unabridged, attested readings.
                    if (abbreviated) {
                        if (p.last == Tag.M && (token.tag == Tag.A || token.word.equals("没有"))) continue;
                        if (p.last == Tag.Q && p.predicate && token.tag != Tag.N) continue;
                        if (p.last == Tag.A && p.text.endsWith("没") && token.word.endsWith("了")) continue;
                        if (p.negative && token.tag == Tag.E && token.word.startsWith("了")) continue;
                        if (p.last == Tag.T && token.tag == Tag.T && token.word.endsWith("点")
                                && p.text.endsWith("晚上") && "一点 两点 三点 四点 五点".contains(token.word)) score -= 2;
                        if (p.last == Tag.P && token.tag == Tag.T && p.predicate) continue;
                        if (p.last == Tag.T && token.tag == Tag.P && token.word.length() > 1) score -= .8;
                        if (p.last == Tag.A && (p.text.endsWith("有点") || p.text.endsWith("很")
                                || p.text.endsWith("太")) && !STATES.contains(token.word)) continue;
                        if (p.last == Tag.V && token.tag == Tag.P && j < size
                                && !p.text.endsWith("叫") && !p.text.endsWith("希望")) continue;
                        if (!p.verb.isEmpty() && token.tag == Tag.N) {
                            if (p.verb.equals("参加") && !EVENTS.contains(token.word)) continue;
                            if (p.verb.equals("在") || p.verb.equals("去")) {
                                if (!PLACES.contains(token.word)) continue;
                                score += 1;
                            }
                            if (p.verb.equals("吃") && !token.word.equals("水果")
                                    && !token.word.equals("苹果")) continue;
                            if (j == size) score += .6;
                        }
                        if (token.tag == Tag.A && p.last == Tag.Q) score += .9;
                        if (token.tag == Tag.Q && p.last == Tag.V && j == size) score += 2.6;
                        if (p.last == Tag.A && token.tag == Tag.M) score += .6;
                        if (p.last == Tag.I && token.tag == Tag.E) score += 1.2;
                        // A question particle is a complete syntactic unit, not a weak single Han token.
                        if (token.tag == Tag.E && token.word.equals("吗")) score += .8;
                        if (token.tag == Tag.I && p.last == Tag.T && token.word.length() > 1) score += .5;
                        if (p.last == Tag.A && token.tag == Tag.I && token.word.length() == 1) score -= .6;
                        if (p.last == Tag.I && p.text.endsWith("了") && token.word.startsWith("了")) continue;
                        if (token.tag == Tag.I && p.last == Tag.N && p.predicate) continue;
                        if (p.last == Tag.T && token.tag == Tag.G && p.text.endsWith("点")) continue;
                        if (p.last == Tag.T && token.tag == Tag.I && p.text.endsWith("点")) score += 1;
                        if (p.last == Tag.T && token.tag == Tag.P && p.text.endsWith("点")) score -= 1;
                    }
                    if (token.tag == Tag.E) score += 1.1;
                    if (token.tag == Tag.I && p.last == Tag.A) score += .6;
                    if (token.tag == Tag.A && p.last == Tag.T) score += .6;
                    if (token.tag == Tag.B && p.predicate) score -= .8;
                    if (p.last == Tag.T && token.tag == Tag.I && token.word.length() > 1) score += .65;
                    if (p.last == Tag.T && token.tag == Tag.T && p.text.length() >= 4) score -= 1.2;
                    if (token.tag == Tag.Q && j == size) score += .8;
                    if (token.tag == Tag.I && j == size) score += .8;
                    if (token.tag == Tag.N && j == size) score += .35;
                    if (token.tag == Tag.G && p.last == Tag.T) score += 1;
                    if (token.tag == Tag.P && i == 0 && token.word.length() == 1) score += .9;
                    if (token.tag == Tag.V && p.predicate) score -= 1;
                    if (token.tag == Tag.N && p.last == Tag.D) score += .65;
                    offer(next, p, token, score, diverse);
                }
            }
        }
        List<String> result = new ArrayList<>(3);
        for (Path p : beam.get(size)) {
            if (abbreviated && p.score < 1.5) break;
            if (p.phrases >= 2 && p.text.length() >= 5 && !result.contains(p.text)) result.add(p.text);
            if (!diverse && result.size() == 3) break;
        }
        return result;
    }
}
