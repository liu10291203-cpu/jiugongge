package app.jiugong.ime;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;
import java.util.*;

/** Offline supplementary channel. Decode on the engine queue, project after personal ranking. */
final class BeamSearch {
    private BeamSearch() {}
    static final int PANEL_LIMIT = 6;
    interface Asset { InputStream open() throws IOException; }

    // JNI holds views into this buffer. Keep a strong reference until reset(true).
    private static ByteBuffer model;
    private static native String[] decode(ByteBuffer data, String digits, String before, String after);
    private static native void reset(boolean release);

    private static ByteBuffer load(Asset asset) throws IOException {
        try (DataInputStream in = new DataInputStream(asset.open())) {
            int length = in.readInt();
            if (length < 16 || length > 16 * 1024 * 1024) throw new IOException("Invalid model size");
            // The model comes exclusively from the installed APK. Check for copying errors.
            int expected = in.readInt();
            byte[] chunk = new byte[32768];
            CRC32 crc = new CRC32();
            ByteBuffer data = ByteBuffer.allocateDirect(length);
            while (data.hasRemaining()) {
                int n = Math.min(chunk.length, data.remaining());
                in.readFully(chunk, 0, n);
                crc.update(chunk, 0, n);
                data.put(chunk, 0, n);
            }
            if (in.read() != -1 || (int) crc.getValue() != expected)
                throw new IOException("Incomplete model");
            data.flip();
            return data;
        }
    }

    static synchronized void clear(boolean release) {
        if (model == null) return;
        try { reset(release); }
        catch (LinkageError ignored) { /* optional decoder unavailable */ }
        if (release) model = null;
    }

    static synchronized void supplement(Composition c, ExpandedCandidates more, Asset asset) {
        if (more == null || !c.beamEligible()) return;
        try {
            if (model == null) {
                System.loadLibrary("jiugong");
                model = load(asset);
            }
            String[] rows = decode(model, c.input(), c.before, c.after);
            if (rows == null) return;
            Map<String,String> paths = new LinkedHashMap<>();
            Map<String,SplitBeam> flexible = new LinkedHashMap<>();
            for (String row : rows) {
                int split = row.indexOf('\t');
                if (split < 5) continue;
                String text = row.substring(0, split);
                // Preserve word boundaries. The spelling also determines each physical key span.
                int next = row.indexOf('\t',split+1);
                if (next>0) {
                    SplitBeam decoded = SplitBeam.decoded(c,text,row.substring(split+1,next),row.substring(next+1));
                    if (decoded!=null && c.commonHan(text)) flexible.putIfAbsent(text,decoded);
                    continue;
                }
                String path = row.substring(split + 1);
                if (c.commonHan(text) && c.matchesFull(spelling(path))) paths.put(text, path);
            }
            more.beamReadings = paths;
            more.flexible = flexible;
        } catch (IOException | LinkageError | RuntimeException | OutOfMemoryError ignored) {
            // Leave Rime's complete result usable. Never log input or candidates.
        }
    }

    static String spelling(String path) {
        return path.replace('|', ' ').replace('\'', ' ');
    }

    // Never mutate the worker output. A later hide or pin reuses that original snapshot.
    static ExpandedCandidates project(Composition c, String[] primary, ExpandedCandidates more,
                                      ExpandedCandidates source, Set<String> hidden) {
        if (more == null || source == null || (source.beamReadings.isEmpty() && source.flexible.isEmpty()) || !c.beamEligible()) return more;
        ExpandedCandidates copy = ExpandedCandidates.display(more);
        copy.groups.putAll(more.groups);
        copy.beamReadings = new LinkedHashMap<>();
        List<String> original = Arrays.asList(primary);
        for (Map.Entry<String,String> row : source.beamReadings.entrySet()) {
            String word = row.getKey();
            if (hidden.contains(word) || more.extraEnds.containsKey(word)
                    || Arrays.asList(more.corrections).contains(word)) continue;
            // Existing selections keep their reading and consumption, including partial matches.
            if (original.contains(word)) {
                if (c.consumptionEnd(word, more) != c.rawLength()) continue;
            } else {
                copy.extraEnds.put(word, c.rawLength());
                copy.beamReadings.put(word, row.getValue());
            }
            copy.beamOrder.add(word);
        }
        copy.flexible = new LinkedHashMap<>();
        // Complete sentences have the stronger spelling prior. Where the native
        // search lacks a full lead, score mixed/open paths against partial Rime
        // results in the same neural batch. Never replace an existing tap span.
        if (copy.beamOrder.isEmpty() && primary.length > 0 && c.sentencePrefix(primary[0],more)) {
            for (SplitBeam path : source.flexible.values()) {
                String word=path.text;
                if (hidden.contains(word) || original.contains(word) || more.extraEnds.containsKey(word)
                        || Arrays.asList(more.corrections).contains(word)) continue;
                copy.extraEnds.put(word,path.consumed);
                copy.flexible.put(word,path);
                copy.beamOrder.add(word);
                if (copy.flexible.size()==3) break;
            }
        }
        return copy;
    }

    /** Merge exact personal beams before neural selection. */
    static final class Personal {
        final ExpandedCandidates more;
        final String[] folded;
        final Map<String,PersonalMemory.Path> paths = new LinkedHashMap<>();
        final int fixed;

        Personal(WordFrequency data, Composition c, ExpandedCandidates source, List<String> pins,
                 FrequencyRanking ranked, Set<String> hidden, String[] base, String[] words) {
            String code = c.digits();
            List<PersonalMemory.Path> exact = c.neuralEligible() && c.input().equals(code)
                    ? data.recall(code, c.before, c.after) : Collections.emptyList();
            int protectedCount = ranked == null ? 0 : ranked.hardCount();
            if (!exact.isEmpty()) {
                for (int i = 0; i < words.length; i++) {
                    String word = words[i];
                    if (!pins.contains(word) && (source == null || !source.customExact.contains(word)
                            && !source.customInitials.contains(word))) break;
                    protectedCount = Math.max(protectedCount, i + 1);
                }
                if (base.length > 0 && c.fullWord(base[0]) && data.tier(code, base[0]) == 0)
                    protectedCount = Math.max(protectedCount, Arrays.asList(words).indexOf(base[0]) + 1);
                if (words.length > 0 && (WordFrequency.isEnglish(words[0])
                        || source != null && source.correctionsFolded)) protectedCount = Math.max(protectedCount, 1);
                for (PersonalMemory.Path p : exact) {
                    if (hidden.contains(p.word) || data.tier(code, p.word) > 0
                            || ranked != null && ranked.learnedEnd(p.word) != null
                            || source != null && (source.customExact.contains(p.word)
                            || Arrays.asList(source.corrections).contains(p.word))) continue;
                    paths.put(p.word, p);
                    if (paths.size() == PANEL_LIMIT) break;
                }
            }
            fixed = Math.min(words.length, protectedCount);
            if (paths.isEmpty()) {
                folded = words;
                more = source;
                return;
            }
            more = ExpandedCandidates.display(source);
            if (source != null) more.groups.putAll(source.groups);
            more.personalPaths = new LinkedHashMap<>();
            List<String> bar = new ArrayList<>(Arrays.asList(words));
            int insert = Math.max(1, fixed);
            for (PersonalMemory.Path path : paths.values()) {
                String word = path.word;
                more.extraEnds.put(word, c.rawLength());
                more.personalPaths.put(word, PersonalMemory.reading(path.key));
                int old = bar.indexOf(word);
                if (old >= 0 && old < insert || bar.isEmpty() && !path.eligible()) continue;
                bar.remove(word);
                bar.add(Math.min(insert++, bar.size()), word);
            }
            folded = bar.toArray(new String[0]);
        }

        String[] finish(String[] scored, String oldLead) {
            if (paths.isEmpty() || scored.length == 0) return scored;
            if (fixed > 0) return folded;
            // A first exposure is visible and scored but cannot win by that
            // evidence alone. A naturally winning duplicate keeps its own rank.
            String lead = scored[0];
            PersonalMemory.Path first = paths.get(lead);
            if (first != null && !first.eligible() && !lead.equals(oldLead))
                lead = oldLead != null && Arrays.asList(scored).contains(oldLead) ? oldLead : folded[0];
            double best = .5;
            for (PersonalMemory.Path path : paths.values()) {
                if (!path.eligible()) continue;
                double strength = path.score + (path.word.equals(scored[0]) ? .5 : 0);
                if (strength > best) {
                    lead = path.word;
                    best = strength;
                }
            }
            if (lead.equals(scored[0])) return scored;
            List<String> order = new ArrayList<>(Arrays.asList(scored));
            order.remove(lead);
            order.add(0, lead);
            return order.toArray(new String[0]);
        }
    }

    static String[] merge(String[] words, ExpandedCandidates more, List<String> pins, FrequencyRanking ranked) {
        if (more == null || more.beamOrder.isEmpty()) return words;
        more.beamPanel = Collections.emptyList();
        if (words.length < 2 || !pins.isEmpty() || ranked != null && ranked.protectsOrder()
                || !more.customExact.isEmpty() || more.correctionsFolded
                || Arrays.asList(more.corrections).contains(words[0]) || WordFrequency.isEnglish(words[0]))
            return words;
        List<String> panel = new ArrayList<>(PANEL_LIMIT);
        for (String word : more.beamOrder) {
            if (word.equals(words[0]) || word.equals(words[1])) continue;
            panel.add(word);
            if (panel.size() == PANEL_LIMIT) break;
        }
        if (panel.isEmpty()) return words;
        more.beamPanel = panel;
        String third = panel.get(0);
        List<String> result = new ArrayList<>(Arrays.asList(words));
        result.remove(third);
        result.add(2, third);
        return result.toArray(new String[0]);
    }
}
