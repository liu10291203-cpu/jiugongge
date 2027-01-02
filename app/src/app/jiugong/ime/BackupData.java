package app.jiugong.ime;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

final class BackupData {
    static final int MAX_ROWS = 10000;
    static final Pattern HASH = Pattern.compile("[a-fA-F0-9]{64}");
    final Map<String, Integer> learned = new TreeMap<>();
    WordFrequency.Snapshot evolution;
    final Map<String, Object> settings = new TreeMap<>();
    final Map<String, List<String>> pins = new TreeMap<>();
    final List<String> words = new ArrayList<>(), hidden = new ArrayList<>();
    List<Map.Entry<String, String>> phrases;
    List<Map.Entry<String, Boolean>> clips;

    static Map.Entry<String, String> phrase(String text, String abbreviation) {
        return new AbstractMap.SimpleImmutableEntry<>(text, abbreviation);
    }

    void addClip(String text, boolean pinned) {
        if (clips == null) clips = new ArrayList<>();
        clips.add(new AbstractMap.SimpleImmutableEntry<>(text, false));
    }

    boolean same(BackupData other) {
        return learned.equals(other.learned) && sameLearning(other) && pins.equals(other.pins) && words.equals(other.words)
                && hidden.equals(other.hidden) && settings.equals(other.settings) && Objects.equals(phrases, other.phrases)
                && Objects.equals(clips, other.clips);
    }

    private boolean sameLearning(BackupData other) {
        if (evolution == null && other.evolution == null) return true;
        if (evolution == null) return other.sameLearning(this);
        WordFrequency.Snapshot expected = other.evolution;
        if (expected == null) {
            expected = new WordFrequency.Snapshot(evolution.day, evolution.config);
            expected.addLegacy(other.learned);
        }
        if (expected.day != evolution.day || expected.records.size() != evolution.records.size()) return false;
        for (WordFrequency.Entry entry : evolution.records.values())
            if (!entry.same(expected.records.get(entry.key))) return false;
        try { return Arrays.equals(evolution.extension(true), expected.extension(true))
                && evolution.memory.promoted.equals(expected.memory.promoted)
                && evolution.memory.edits.same(expected.memory.edits); }
        catch (IOException invalid) { return false; }
    }

    int pinCount() {
        int count = 0;
        for (List<String> group : pins.values()) count += group.size();
        return count;
    }

    String summary() {
        return "已学词 " + (evolution == null ? learned.size() : evolution.portable().records.size()) + "　常用语 " + (phrases == null ? 0 : phrases.size())
                + (evolution == null ? "" : "　组合关系 " + evolution.memory.edges.size()+"　删改证据 "+evolution.memory.edits.size())
                + "\n我的词语 " + words.size() + "　置顶 " + pinCount() + "　隐藏 " + hidden.size()
                + "\n设置 " + settings.size() + "　剪贴板 " + (clips == null ? "未包含" : clips.size());
    }

    static void require(boolean valid, String name) throws IOException {
        if (!valid) throw new IOException(name + "无效");
    }

    static void bound(int count, int limit) throws IOException {
        if (count < 0 || count > limit) throw new IOException("数据超出上限");
    }

    void validate(PersonalWords.Readings table) throws IOException {
        if (evolution != null) {
            require(evolution.counts().equals(learned), "学习条目与次数");
            WordFrequency.Config config = evolution.config;
            require(Objects.equals(settings.getOrDefault(WordFrequency.ENABLED, true), config.enabled)
                    && Objects.equals(settings.getOrDefault(InputSettings.LIMIT, InputSettings.PROMOTIONS.fallback), config.limit)
                    && Objects.equals(settings.getOrDefault(InputSettings.THRESHOLD.key, InputSettings.THRESHOLD.fallback), config.minimum), "学习配置");
        }
        bound(learned.size(), WordFrequency.LIMIT);
        for (Map.Entry<String, Integer> entry : learned.entrySet())
            require(WordFrequency.valid(entry.getKey()) && entry.getValue() > 0, "已学词或次数");
        bound(pinCount(), MAX_ROWS);
        for (Map.Entry<String, List<String>> group : pins.entrySet()) {
            require(HASH.matcher(group.getKey()).matches() && !group.getValue().isEmpty(), "置顶编码");
            for (String word : group.getValue()) require(validCandidate(word), "置顶词");
        }
        bound(words.size(), MAX_ROWS);
        for (String row : words) {
            bound(row.length(), 256);
            int tab = row.indexOf('\t');
            require(tab > 0 && PersonalWords.validEntry(table, row.substring(0, tab), row.substring(tab + 1)), "我的词语或拼音");
        }
        bound(hidden.size(), MAX_ROWS);
        for (String row : hidden) {
            int tab = row.indexOf('\t');
            require(tab > 0 && validCandidate(row.substring(0, tab)) && row.length() - tab - 1 <= 2 * Composition.MAX_DIGITS
                    && row.substring(tab + 1).matches("[a-zA-Z2-9]+('[a-zA-Z2-9]+)*'?")
                    && row.substring(tab + 1).replace("'", "").length() <= Composition.MAX_DIGITS, "隐藏词或编码");
        }
        if (phrases != null) {
            bound(phrases.size(), LocalTexts.Phrases.LIMIT);
            for (Map.Entry<String, String> item : phrases) {
                require(LocalTexts.validPhrase(item.getKey()), "常用语或长度");
                require(item.getValue().equals(LocalTexts.Phrases.normalize(item.getValue())), "常用语缩写");
            }
        }
        if (clips != null) {
            bound(clips.size(), LocalTexts.History.LIMIT);
            for (Map.Entry<String, Boolean> clip : clips)
                require(LocalTexts.withinLimit(clip.getKey(), LocalTexts.History.MAX_CHARS), "剪贴板长度");
        }
        for (Map.Entry<String, Object> entry : settings.entrySet()) {
            InputSettings.Setting item = InputSettings.find(entry.getKey());
            Object value = entry.getValue();
            boolean valid = item instanceof InputSettings.Flag && value instanceof Boolean;
            if (item instanceof InputSettings.Size && value instanceof Integer) {
                InputSettings.Size size = (InputSettings.Size) item;
                valid = (Integer) value >= size.min && (Integer) value <= size.max;
            }
            if (item instanceof SymbolColumn && value instanceof String)
                valid = ((String) value).length() <= 512 && ((SymbolColumn) item).valid((String) value);
            require(valid, "设置类型、范围或符号");
        }
    }

    private static boolean validCandidate(String word) {
        return LocalTexts.withinLimit(word, 128) && !word.contains("\n") && !word.contains("\t");
    }

    static final class Plan {
        final BackupData target = new BackupData();
        int kept, restored, lostWords, lostPhrases, lostClips;

        String preview() {
            return "恢复 " + restored + " 项本机未改设置、保留 " + kept + " 项本机已改设置（含侧边栏符号）。"
                    + (lostWords + lostPhrases + lostClips == 0 ? "" : "\n超限将舍弃：已学词 " + lostWords
                    + "、常用语 " + lostPhrases + "、剪贴板 " + lostClips + " 条。");
        }
    }

    static Plan merge(BackupData local, BackupData incoming) {
        Plan plan = new Plan();
        BackupData result = plan.target;
        Map<String, Set<String>> orderedPins = new TreeMap<>();
        for (BackupData source : Arrays.asList(local, incoming)) {
            source.learned.forEach((key, count) -> result.learned.merge(key, count, Math::max));
            source.pins.forEach((hash, group) -> orderedPins.computeIfAbsent(hash.toLowerCase(Locale.ROOT),
                    ignored -> new LinkedHashSet<>()).addAll(group));
        }
        result.words.addAll(union(local.words, incoming.words));
        result.hidden.addAll(union(local.hidden, incoming.hidden));
        Set<String> removed = new HashSet<>(), hiddenCodes = new HashSet<>();
        for (String row : result.hidden) {
            int tab = row.indexOf('\t');
            String word = row.substring(0, tab), code = row.substring(tab + 1);
            Set<String> group = orderedPins.get(CandidatePins.index(code));
            if (group != null) group.remove(word);
            if (WordFrequency.isEnglish(word)) {
                if (code.equals(WordFrequency.englishDigits(word))) result.learned.remove(word);
            } else {
                StringBuilder digits = new StringBuilder();
                for (char letter : code.toCharArray()) if (letter != '\'')
                    digits.append(Character.isDigit(letter) ? letter : InitialFallback.keyOf(Character.toLowerCase(letter)));
                String exact = word + "\t" + digits;
                hiddenCodes.add(exact);
                if (word.length() == 1) {
                    for (int length = 1; length <= Math.min(6, digits.length()); length++)
                        removed.add(word + "\t" + digits.substring(0, length));
                } else removed.add(exact);
            }
        }
        orderedPins.forEach((hash, group) -> { if (!group.isEmpty()) result.pins.put(hash, new ArrayList<>(group)); });
        result.learned.keySet().removeIf(key -> {
            int tab = key.indexOf('\t');
            return tab > 0 && removed.contains(key.substring(0, tab + 1) + WordFrequency.readingDigits(key.substring(tab + 1)));
        });
        Set<String> keep = new HashSet<>();
        for (List<String> words : result.pins.values()) keep.addAll(words);
        for (String row : result.words) keep.add(row.substring(0, row.indexOf('\t')));
        if (result.learned.size() > WordFrequency.LIMIT) {
            Map<String,Integer> ages = new HashMap<>();
            for (BackupData source : Arrays.asList(local, incoming)) {
                if (source.evolution == null) continue;
                for (WordFrequency.Entry entry : source.evolution.records.values()) {
                    if (entry.counted() && Objects.equals(result.learned.get(entry.key), entry.count))
                        ages.merge(entry.key, source.evolution.day - entry.day, Math::min);
                }
            }
            List<String> ranked = new ArrayList<>(result.learned.keySet());
            ranked.sort(Comparator.comparing((String key) -> !keep.contains(key.split("\t", 2)[0]))
                    .thenComparingInt(key -> ages.getOrDefault(key, 0))
                    .thenComparing(Comparator.<String>comparingInt(result.learned::get).reversed())
                    .thenComparing(key -> !local.learned.containsKey(key)).thenComparing(Comparator.naturalOrder()));
            plan.lostWords = ranked.size() - WordFrequency.LIMIT;
            for (String key : ranked.subList(WordFrequency.LIMIT, ranked.size())) result.learned.remove(key);
        }
        result.settings.putAll(local.settings);
        plan.kept = local.settings.size();
        incoming.settings.forEach(result.settings::putIfAbsent);
        if (local.evolution != null || incoming.evolution != null) {
            int today = local.evolution != null ? local.evolution.day : incoming.evolution.day;
            WordFrequency.Config config = new WordFrequency.Config((boolean) result.settings.getOrDefault(WordFrequency.ENABLED, true),
                    (int) result.settings.getOrDefault(InputSettings.LIMIT, InputSettings.PROMOTIONS.fallback),
                    (int) result.settings.getOrDefault(InputSettings.THRESHOLD.key, InputSettings.THRESHOLD.fallback));
            result.evolution = new WordFrequency.Snapshot(today, config);
            Set<String> hiddenWords = new HashSet<>();
            for (String row : result.hidden) hiddenWords.add(row.substring(0, row.indexOf('\t')));
            for (BackupData source : Arrays.asList(local, incoming)) {
                if (source.evolution == null) continue;
                result.evolution.memory.merge(source.evolution.memory, today - source.evolution.day);
                for (WordFrequency.Entry entry : source.evolution.at(today)) {
                    if (entry.counted()) {
                        if (!Objects.equals(result.learned.get(entry.key), entry.count)) continue;
                    } else if (entry.kind == WordFrequency.Kind.PAIR) {
                        if (hiddenWords.contains(entry.word) || hiddenWords.contains(entry.before)) continue;
                    } else if (hiddenCodes.contains(entry.word + "\t" + entry.digits)
                            || result.learned.containsKey(entry.key)) continue;
                    result.evolution.records.merge(entry.key, entry, (first, second) -> {
                        if (first.draft() != second.draft()) return first.draft() ? second : first;
                        return first.effective(today) >= second.effective(today) ? first : second;
                    });
                }
            }
            result.evolution.memory.trim(keep);
            result.evolution.addLegacy(result.learned);
            plan.lostWords += result.evolution.trimMerged(keep);
            result.learned.keySet().retainAll(result.evolution.records.keySet());
        }
        plan.restored = result.settings.size() - plan.kept;
        if (local.phrases != null || incoming.phrases != null) {
            List<Map.Entry<String, String>> merged = mergeCopies(local.phrases, incoming.phrases);
            plan.lostPhrases = Math.max(0, merged.size() - LocalTexts.Phrases.LIMIT);
            result.phrases = merged.subList(0, merged.size() - plan.lostPhrases);
        }
        if (incoming.clips == null) result.clips = local.clips;
        else {
            List<Map.Entry<String, Boolean>> merged = mergeCopies(local.clips, incoming.clips);
            result.clips = new ArrayList<>(merged.subList(0, Math.min(merged.size(), LocalTexts.History.LIMIT)));
            plan.lostClips = merged.size() - result.clips.size();
        }
        return plan;
    }

    // Phrases and edited clips may have identical rows. Match copies one for
    // one across devices without collapsing distinct rows within either list.
    private static <Item> List<Item> mergeCopies(List<Item> local, List<Item> incoming) {
        List<Item> merged = new ArrayList<>();
        Map<Item, Integer> copies = new HashMap<>();
        if (local != null) for (Item item : local) {
            merged.add(item);
            copies.merge(item, 1, Integer::sum);
        }
        if (incoming != null) for (Item item : incoming) {
            int n = copies.getOrDefault(item, 0);
            if (n > 0) copies.put(item, n - 1);
            else merged.add(item);
        }
        return merged;
    }

    private static <Item> Set<Item> union(List<Item> local, List<Item> other) {
        Set<Item> rows = new LinkedHashSet<>();
        if (local != null) rows.addAll(local);
        if (other != null) rows.addAll(other);
        return rows;
    }
}
