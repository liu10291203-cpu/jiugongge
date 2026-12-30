package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.UnsupportedEncodingException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Per-composition opt-in pins. Hiding a pin removes it in the same preference transaction. */
final class CandidatePins {
    private final SharedPreferences store;

    CandidatePins(SharedPreferences store) { this.store = store; }

    // Index by the exact lookup (including locks and manual breaks), without saving raw keys.
    private static String index(String code) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(code.getBytes("UTF-8"));
            StringBuilder key = new StringBuilder(64);
            for (byte b : hash) {
                key.append(Character.forDigit((b >>> 4) & 15, 16));
                key.append(Character.forDigit(b & 15, 16));
            }
            return key.toString();
        } catch (NoSuchAlgorithmException | UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    List<String> load(String code) {
        if (code.isEmpty()) return Collections.emptyList();
        String value = store.getString(index(code), "");
        return value.isEmpty() ? Collections.emptyList() : Arrays.asList(value.split("\n"));
    }

    List<String> toggle(String code, String word) {
        List<String> next = new ArrayList<>(load(code));
        if (code.isEmpty() || word.isEmpty() || word.indexOf('\n') >= 0) return next;
        if (!next.remove(word)) next.add(0, word);
        SharedPreferences.Editor editor = store.edit();
        update(editor, code, next);
        editor.apply();
        return next;
    }

    void unpin(SharedPreferences.Editor editor, String code, String word) {
        List<String> next = new ArrayList<>(load(code));
        if (next.remove(word)) update(editor, code, next);
    }

    private void update(SharedPreferences.Editor editor, String code, List<String> next) {
        String key = index(code);
        write(editor, key, next);
    }

    private static void write(SharedPreferences.Editor editor, String key, List<String> next) {
        if (next.isEmpty()) editor.remove(key);
        else editor.putString(key, String.join("\n", next));
    }

    // This store also holds words and hidden entries. Never interpret their keys as pins.
    private Map<String, List<String>> byHash() {
        Map<String, List<String>> found = new HashMap<>();
        for (Map.Entry<String, ?> e : store.getAll().entrySet()) {
            String key = e.getKey();
            if (key != null && key.matches("[0-9a-fA-F]{64}") && e.getValue() instanceof String) {
                List<String> words = new ArrayList<>(Arrays.asList(((String) e.getValue()).split("\n")));
                words.removeIf(String::isEmpty);
                found.put(key, words);
            }
        }
        return found;
    }

    Set<String> all() {
        Set<String> result = new TreeSet<>();
        for (List<String> words : byHash().values()) result.addAll(words);
        return result;
    }

    Runnable removeEverywhere(String word) {
        Map<String, Integer> positions = new HashMap<>();
        SharedPreferences.Editor editor = store.edit();
        byHash().forEach((key, words) -> {
            int position = words.indexOf(word);
            if (position < 0) return;
            positions.put(key, position);
            words.removeIf(word::equals);
            write(editor, key, words);
        });
        if (positions.isEmpty()) return null;
        editor.apply();
        return () -> {
            Map<String, List<String>> current = byHash();
            SharedPreferences.Editor restore = store.edit();
            positions.forEach((key, position) -> {
                List<String> words = current.getOrDefault(key, new ArrayList<>());
                if (words.contains(word)) return;
                words.add(Math.min(position, words.size()), word);
                write(restore, key, words);
            });
            restore.apply();
        };
    }

    static boolean needsSupplement(Composition request, String[] primary, List<String> pins) {
        return primary != null && !request.empty() && request.lockedCount() == 0
                && (primary.length == 0 || !Arrays.asList(primary).containsAll(pins));
    }

    // Never invent a match. Expanded-only results need the current lookup's consumption offset.
    static String[] rank(String[] original, ExpandedCandidates more, List<String> pins) {
        if (pins.isEmpty()) return more == null ? original : more.folded(original);
        List<String> base = Arrays.asList(original);
        Set<String> result = new LinkedHashSet<>();
        for (String word : pins)
            if (base.contains(word) || (more != null && more.extraEnds.containsKey(word)
                    && !more.customInitials.contains(word))) result.add(word);
        result.addAll(base);
        return result.toArray(new String[0]);
    }

    // Keep each syllable group intact. Never mutate the engine's natural order.
    static Collection<List<String>> groups(Map<String, List<String>> original, List<String> pins) {
        if (pins.isEmpty()) return original.values();
        List<List<String>> ordered = new ArrayList<>();
        // Keep a pinned engine group's unpinned neighbors behind explicit full matches.
        if (original.containsKey(ExpandedCandidates.CUSTOM) || original.containsKey(ExpandedCandidates.SHORT)) {
            List<String> first = new ArrayList<>();
            for (List<String> group : original.values()) {
                List<String> rest = new ArrayList<>();
                for (String word : group) (pins.contains(word) ? first : rest).add(word);
                if (!rest.isEmpty()) ordered.add(rest);
            }
            first.sort(Comparator.comparingInt(pins::indexOf));
            if (!first.isEmpty()) ordered.add(0, first);
            return ordered;
        }
        for (List<String> group : original.values()) {
            if (group.isEmpty()) continue;
            List<String> copy = new ArrayList<>(group);
            copy.sort(Comparator.comparingInt(word -> priority(word, pins)));
            ordered.add(copy);
        }
        ordered.sort(Comparator.comparingInt(group -> priority(group.get(0), pins)));
        return ordered;
    }

    private static int priority(String word, List<String> pins) {
        int rank = pins.indexOf(word);
        return rank < 0 ? pins.size() : rank;
    }
}
