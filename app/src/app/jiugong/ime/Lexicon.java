package app.jiugong.ime;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.regex.*;

final class Lexicon {
    enum Group {
        ONE("单字"), TWO("二字词"), THREE("三字词"), FOUR("四字词"), IDIOMS("成语补充");

        final String title;
        Group(String title) { this.title = title; }
    }

    private static final Group[] BY_LENGTH = {Group.ONE, Group.TWO, Group.THREE, Group.FOUR};
    private static final int NO_MATCH = 7;
    private static final Pattern ROW = Pattern.compile("([〇㐀-䶿一-鿿]{1,4})\t([a-z]+(?: [a-z]+){0,3})\t(-?[0-9]+)");

    static final class Reading {
        final String pinyin, full, initials;
        final int weight;

        Reading(String pinyin, int weight) {
            this.pinyin = pinyin;
            this.weight = weight;
            full = pinyin.replace(" ", "");
            StringBuilder shortCode = new StringBuilder(4);
            for (int pos = 0; pos < pinyin.length(); pos++)
                if (pos == 0 || pinyin.charAt(pos - 1) == ' ') shortCode.append(pinyin.charAt(pos));
            initials = shortCode.toString();
        }

        String display() { return pinyin + " · " + WordFrequency.englishDigits(full); }
    }

    private static final Comparator<Reading> BY_READING = Comparator
            .comparingInt((Reading reading) -> reading.weight).reversed().thenComparing(reading -> reading.pinyin);

    static final class Entry {
        final String word;
        final Group group;
        final List<Reading> readings = new ArrayList<>(1);
        boolean idiom;

        Entry(String word) {
            this.word = word;
            group = BY_LENGTH[word.length() - 1];
        }

        private void add(Reading reading) {
            for (int pos = 0; pos < readings.size(); pos++) {
                Reading old = readings.get(pos);
                if (old.pinyin.equals(reading.pinyin)) {
                    if (old.weight >= reading.weight) return;
                    readings.remove(pos);
                    break;
                }
            }
            readings.add(reading);
            if (readings.size() > 1) readings.sort(BY_READING);
        }

        String groupLabel() { return idiom ? group.title + " · 成语补充" : group.title; }

        private int match(String term) {
            if (word.equals(term)) return 0;
            if (word.startsWith(term)) return 1;
            if (word.contains(term)) return 2;
            int best = NO_MATCH;
            for (Reading reading : readings) {
                if (reading.full.equals(term)) return 3;
                if (reading.full.startsWith(term)) best = Math.min(best, 4);
                else if (reading.initials.equals(term)) best = Math.min(best, 5);
                else if (reading.initials.startsWith(term)) best = Math.min(best, 6);
            }
            return best;
        }
    }

    private final List<Entry> all;
    private final Map<Group, List<Entry>> groups = new EnumMap<>(Group.class);

    private Lexicon(Collection<Entry> entries) {
        all = new ArrayList<>(entries);
        all.sort((left, right) -> {
            checkCancelled();
            int order = BY_READING.compare(left.readings.get(0), right.readings.get(0));
            return order != 0 ? order : left.word.compareTo(right.word);
        });
        for (Group group : Group.values()) groups.put(group, new ArrayList<>());
        for (Entry entry : all) {
            checkCancelled();
            groups.get(entry.group).add(entry);
            if (entry.idiom) groups.get(Group.IDIOMS).add(entry);
        }
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    static Lexicon read(InputStream dictionary, InputStream idioms) throws IOException {
        Map<String, Entry> entries = new HashMap<>();
        BufferedReader rows = new BufferedReader(new InputStreamReader(dictionary, StandardCharsets.UTF_8));
        Matcher row = ROW.matcher("");
        String line;
        while ((line = rows.readLine()) != null) {
            checkCancelled();
            if (!row.reset(line).matches()) continue;
            int weight;
            try {
                weight = Integer.parseInt(row.group(3));
            } catch (NumberFormatException invalid) {
                continue;
            }
            String word = row.group(1);
            Reading reading = new Reading(row.group(2), weight);
            if (reading.initials.length() == word.length())
                entries.computeIfAbsent(word, Entry::new).add(reading);
        }
        BufferedReader subset = new BufferedReader(new InputStreamReader(idioms, StandardCharsets.UTF_8));
        while ((line = subset.readLine()) != null) {
            checkCancelled();
            Entry entry = entries.get(line);
            if (entry != null && entry.group == Group.FOUR) entry.idiom = true;
        }
        return new Lexicon(entries.values());
    }

    int size() { return all.size(); }
    List<Entry> group(Group group) { return groups.get(group); }

    List<Entry> search(String query) {
        String term = query.trim().replace(" ", "").toLowerCase(Locale.ROOT);
        if (term.isEmpty()) return Collections.emptyList();
        List<List<Entry>> buckets = new ArrayList<>();
        for (int rank = 0; rank < NO_MATCH; rank++) buckets.add(new ArrayList<>());
        for (Entry entry : all) {
            checkCancelled();
            int rank = entry.match(term);
            if (rank < buckets.size()) buckets.get(rank).add(entry);
        }
        List<Entry> matches = new ArrayList<>();
        for (List<Entry> bucket : buckets) matches.addAll(bucket);
        return matches;
    }

    static boolean restoreDefaults(WordFrequency learned, PersonalWords personal) {
        if (learned.size() == 0 && personal.hidden().isEmpty()) return false;
        learned.clear();
        personal.clearHidden();
        return true;
    }
}
