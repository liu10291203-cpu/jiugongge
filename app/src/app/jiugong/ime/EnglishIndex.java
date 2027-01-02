package app.jiugong.ime;

import java.io.*;
import java.util.*;

/** Immutable, frequency-ordered T9 postings. Only the bundled dictionary is indexed. */
final class EnglishIndex {
    // Budget both the underlying words and their displayed case variants.
    private static final int MAX_GROUPS = 5, MAX_FORMS = 7;
    private static final int MAX_COMPLETIONS = 2;
    private static final int SHORT_WORD = 6;
    private static final int COMPLETION_WEIGHT_CAP = 350;
    private static final class Entry {
        final String word, lower, digits, title;
        final int frequency;
        final boolean added;

        Entry(String word, int frequency, boolean added) {
            this.word = word;
            lower = word.toLowerCase(Locale.ROOT);
            title = word.equals(word.toUpperCase(Locale.ROOT)) ? word.charAt(0) + lower.substring(1) : null;
            digits = WordFrequency.englishDigits(lower);
            this.frequency = frequency;
            this.added = added;
        }
    }

    private final Map<String, List<Entry>> postings = new HashMap<>();

    EnglishIndex(InputStream input) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, "US-ASCII"));
        int previous = Integer.MAX_VALUE;
        for (String line; (line = reader.readLine()) != null;) {
            int tab = line.indexOf('\t');
            if (tab < 0 || !WordFrequency.isEnglish(line.substring(0, tab))) throw new IOException("英文词表格式错误");
            int flag = line.indexOf('\t', tab + 1);
            boolean added = flag >= 0;
            if (added && !line.substring(flag).equals("\tnew")) throw new IOException("英文词表标记错误");
            int frequency;
            try {
                frequency = Integer.parseInt(line.substring(tab + 1, added ? flag : line.length()));
            } catch (NumberFormatException invalid) {
                throw new IOException("英文词频格式错误", invalid);
            }
            if (frequency <= 0 || frequency > previous) throw new IOException("英文词频顺序错误");
            previous = frequency;
            Entry entry = new Entry(line.substring(0, tab), frequency, added);
            // Bound index size. Longer prefixes filter just the matching three-key bucket.
            for (int n = 2; n <= Math.min(3, entry.digits.length()); n++) {
                String key = entry.digits.substring(0, n);
                postings.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
            }
            // A two-letter word can end before the third key used to select a bucket.
            if (entry.digits.length() == 2) {
                for (char next = '2'; next <= '9'; next++)
                    postings.computeIfAbsent(entry.digits + next, k -> new ArrayList<>()).add(entry);
            }
        }
    }

    /** A pair uses one lower-case ranking key, including during learning and context promotion. */
    static final class Result {
        final String[] groups;
        final Map<String, String> preferred;
        final Map<String, String> titles;
        final Set<String> pairedForms;

        Result(List<String> groups, Map<String, String> preferred, Map<String, String> titles, Set<String> pairedForms) {
            this.groups = groups.toArray(new String[0]);
            this.preferred = preferred;
            this.titles = titles;
            this.pairedForms = pairedForms;
        }

        String[] expand(String[] ordered) {
            if (preferred.isEmpty() && titles.isEmpty()) return ordered;
            List<String> words = new ArrayList<>(ordered.length + preferred.size());
            for (String word : ordered) {
                String form = preferred.get(word);
                if (form != null) words.add(form);
                words.add(word);
                String title = titles.get(word);
                if (title != null) words.add(title);
            }
            return words.toArray(new String[0]);
        }
    }

    Result merge(Composition c, String[] base, List<String> pins, PersonalWords.Matches personal) {
        if (c.empty() || c.isLiteral() || c.lockedCount() != 0) return null;
        String code = c.input();
        if (code.length() < 2 || code.indexOf('\'') >= 0) return null;
        List<Entry> bucket = postings.get(code.substring(0, Math.min(3, code.length())));
        if (bucket == null) return null;

        Map<String, Integer> weights = new HashMap<>();
        List<String> original = new ArrayList<>(), additions = new ArrayList<>();
        Map<String, String> pairs = new HashMap<>(), titles = new HashMap<>();
        List<String> segments = new ArrayList<>();
        Set<String> pairedForms = new HashSet<>();
        Set<String> matchedPins = new HashSet<>();
        // Evaluate the decoder's lead independently of explicit choices. A sentence
        // can cover the whole input without having a dictionary row of its own.
        String lead = null;
        for (String word : base) if (!pins.contains(word) && !personal.exact.contains(word)) {
            lead = word;
            break;
        }
        int typedLead = lead == null ? -1 : c.typedWeight(lead);
        // At two or three keys, raw combinations like 嗯怕 have no advantage
        // over an attested shortcut. Only protect a real dictionary match there.
        boolean covered = typedLead >= 0 || code.length() > 3 && lead != null && lead.length() > 1
                && !c.isInitialWord(lead) && c.matchedEnd(lead, null) == c.rawLength();
        boolean shortcutLead = lead != null && lead.length() >= 3 && c.isInitialWord(lead);
        boolean single = typedLead >= 0 && lead.length() == 1 && code.length() <= 3;
        int leadWeight = !covered ? Integer.MAX_VALUE
                : typedLead >= 0 ? typedLead : c.totalWeight(lead);
        if (shortcutLead) leadWeight = Math.max(1, c.totalWeight(lead));
        int completionCap = Math.min(COMPLETION_WEIGHT_CAP, leadWeight - 1);
        // A frequent prediction must never exhaust the quota before a typed word.
        // The index is frequency ordered, including ties within each length bucket.
        List<Entry> exact = new ArrayList<>(), predictions = new ArrayList<>();
        List<Entry> parts = new ArrayList<>();
        // The original table also enables the same-span Chinese sort. Keep
        // that decision independent of how many predictions are displayed.
        boolean legacyPrediction = false;
        for (Entry entry : bucket) {
            int extra = entry.digits.length() - code.length();
            if (extra < 0 ? !code.startsWith(entry.digits) : !entry.digits.startsWith(code)) continue;
            if (!pins.isEmpty()) {
                // Keep explicit choices even when the automatic suggestion would be filtered.
                for (String pin : pins) {
                    if ((pin.equals(entry.lower) || pin.equals(entry.word)
                            || (extra < 0 || extra == 0 && c.hasPending()) && pin.equals(entry.title))
                            && available(pin, personal)) matchedPins.add(pin);
                }
            }
            if (extra < 0) parts.add(entry);
            else if (extra == 0) exact.add(entry);
            else if (code.length() > 2 || !entry.added) {
                // Use the existing dictionary's estimated weights. Require more
                // evidence for two missing letters and never guess a long suffix.
                if (!legacyPrediction && !entry.added &&
                        (available(entry.lower, personal) || available(entry.word, personal)))
                    legacyPrediction = true;
                boolean near = extra == 1 && entry.frequency >= 175;
                boolean shortWord = extra == 2 && code.length() >= 3
                        && entry.digits.length() <= SHORT_WORD && entry.frequency >= 500;
                if (near || shortWord) predictions.add(entry);
            }
        }
        int completionLimit = code.length() == 2 ? 1 : MAX_COMPLETIONS;
        int completions = 0;
        int groupsLeft = MAX_GROUPS;
        int formsLeft = code.length() <= 3 ? 5 : MAX_FORMS;
        boolean addedCompletion = false;
        int lowestExact = Integer.MAX_VALUE;
        String shortExact = null;
        List<String> longCompletions = new ArrayList<>();
        exact.addAll(predictions);
        exact.addAll(parts);
        for (Entry entry : exact) {
            if (groupsLeft == 0 || formsLeft == 0) break;
            boolean segment = entry.digits.length() < code.length();
            boolean completion = entry.digits.length() > code.length();
            // Reserve room for already typed segments before a second guess.
            if (completion && (completions >= completionLimit || entry.added && addedCompletion
                    || completions > 0 && groupsLeft <= Math.min(3, parts.size()))) continue;
            boolean lower = available(entry.lower, personal);
            boolean preferred = !entry.word.equals(entry.lower) && available(entry.word, personal);
            // Offer title case for a fully typed acronym in a segmented sentence only.
            boolean title = entry.title != null && (segment || c.hasPending() && entry.digits.equals(code))
                    && available(entry.title, personal);
            // A pin moves only its own spelling. Never split a pair to fill a quota.
            lower &= !matchedPins.contains(entry.lower);
            preferred &= !matchedPins.contains(entry.word);
            title &= !matchedPins.contains(entry.title);
            int forms = (lower ? 1 : 0) + (preferred ? 1 : 0) + (title ? 1 : 0);
            if (forms == 0 || forms > formsLeft) continue;
            if (completion && parts.size() >= 3 && formsLeft - forms < 3) continue;
            groupsLeft--;
            formsLeft -= forms;
            if (!entry.word.equals(entry.lower)) {
                if (lower) pairedForms.add(entry.lower);
                if (preferred) pairedForms.add(entry.word);
                if (title) pairedForms.add(entry.title);
            }
            String key = lower ? entry.lower : preferred ? entry.word : entry.title;
            if (lower && preferred) pairs.put(key, entry.word);
            if (title && (lower || preferred)) titles.put(key, entry.title);
            if (segment) {
                segments.add(key);
            } else if (completion) {
                completions++;
                addedCompletion |= entry.added;
                if (key.length() > SHORT_WORD) {
                    longCompletions.add(key);
                } else {
                    weights.put(key, Math.min(Math.min(completionCap, lowestExact - 1), entry.frequency));
                    additions.add(key);
                }
            } else {
                lowestExact = Math.min(lowestExact, entry.frequency);
                if (shortExact == null && !entry.added && code.length() >= 3 && code.length() <= SHORT_WORD)
                    shortExact = key;
                weights.put(key, entry.frequency);
                (entry.added ? additions : original).add(key);
            }
        }
        if (groupsLeft == MAX_GROUPS && matchedPins.isEmpty() && !legacyPrediction) return null;

        Set<String> fixed = new LinkedHashSet<>();
        for (String pin : pins)
            if (matchedPins.contains(pin) || Arrays.asList(base).contains(pin)) fixed.add(pin);
        for (String word : base) if (personal.exact.contains(word)) fixed.add(word);
        List<String> words = new ArrayList<>(fixed);
        // With no original English match the decoder's order must stay intact.
        // Otherwise use the existing same-span frequency sort and fallback order.
        boolean mix = legacyPrediction || !original.isEmpty();
        List<String> fallback = new ArrayList<>();
        for (String word : base) {
            if (fixed.contains(word)) continue;
            boolean shortcut = c.isInitialWord(word);
            int typed = word.equals(lead) ? typedLead : c.typedWeight(word);
            // Use the same span as a tap. A polyphone may have another reading
            // that fits more digits than the one selected by the decoder.
            int end = shortcut ? c.rawLength() : c.matchedEnd(word, null);
            boolean partial = shortcut ? covered && !single && typed < 0
                    : end > 0 && end < c.rawLength();
            if (!partial) {
                int weight = typed >= 0 ? typed : c.totalWeight(word);
                // Preserve the shortcut ranking across the English merge. A
                // short common word must not borrow its raw full-code weight.
                if (shortcutLead && shortcut && typed < 0) {
                    weight = word.equals(lead) ? leadWeight
                            : Math.min(leadWeight, (int) Abbreviations.score(word, weight));
                }
                if (single && shortcut && typed < 0)
                    weight = Math.min(leadWeight - 1, (int) Abbreviations.score(word, weight));
                // A promoted edit has no matching reading. Keep it behind the
                // decoded result even if the latter is an unweighted sentence.
                if (end < 0 && covered && lead.length() > 1) weight = Math.min(leadWeight, weight);
                weights.put(word, weight);
            }
            if (!mix) words.add(word);
            else if (partial) fallback.add(word);
            else original.add(word);
        }
        Comparator<String> byWeight = Comparator.comparingInt((String word) -> weights.get(word)).reversed();
        original.sort(byWeight);
        words.addAll(original);
        words.addAll(fallback);

        // Merge new groups behind explicit choices and the original leader.
        additions.sort(byWeight);
        int pos = Math.min(words.size(), Math.max(1, fixed.size()));
        for (String word : additions) {
            while (pos < words.size() && weights.getOrDefault(words.get(pos), 0) >= weights.get(word)) pos++;
            words.add(pos++, word);
        }
        // Shorter words don't compete for the lead or displace full-span matches.
        int at = Math.min(words.size(), Math.max(1, fixed.size()));
        while (at < words.size() && weights.containsKey(words.get(at))) at++;
        words.addAll(at, segments);
        // Keep a short typed word in reach even if a new acronym has two
        // display forms. The decoder leader and explicit choices stay put.
        if (shortExact != null) {
            int front = Math.max(1, fixed.size());
            while (front < 3 && front < words.size() && !WordFrequency.isEnglish(words.get(front))) front++;
            if (words.indexOf(shortExact) > front) {
                words.remove(shortExact);
                words.add(front, shortExact);
            }
        }
        words.addAll(longCompletions);
        return new Result(words, pairs, titles, pairedForms);
    }

    private static boolean available(String form, PersonalWords.Matches personal) {
        return !personal.excluded.contains(form) && !personal.exact.contains(form);
    }
}
