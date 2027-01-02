package app.jiugong.ime;

import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Eligible folded sentences followed by distinct full-spelling panel sentences. */
final class NeuralRank {
    private static final int LIMIT = 9;
    static final String ASSET = "sentence-model.safetensors";
    private static final String SHA256 = "86ac529510cb3b4968a5e6ade83ec8080f5b34a0a681e75c362accbbd387d1c1";
    private static boolean loaded;
    private static native boolean load(byte[] data);
    private static native int best(String[] choices, String before);
    private static native void clearPrefix();
    static synchronized void clearSession() { if (loaded) clearPrefix(); }
    String before, after;

    private int conditioned() {
        if (after.isEmpty()) return best(choices, before);
        String[] withRight = choices.clone();
        int extra = Math.min(2, after.length());
        for (String choice : choices) extra = Math.min(extra, 64-choice.length());
        for (int i = 0; i < choices.length; i++) withRight[i] += after.substring(0, extra);
        return best(withRight, before);
    }

    final String[] choices;
    NeuralRank baseline;
    int oldWinner = -1;
    boolean baselineOnly;
    private final int[] slots;
    private final boolean learnedPrefix;

    private NeuralRank(List<String> candidates, int[] slots, int count, boolean learnedPrefix) {
        this.learnedPrefix = learnedPrefix;
        this.slots = Arrays.copyOf(slots, count);
        choices = candidates.toArray(new String[0]);
    }

    static NeuralRank select(Composition c, String[] words, ExpandedCandidates more,
                             List<String> pins, FrequencyRanking ranked) {
        if (words.length == 0 || !pins.isEmpty() || ranked != null && ranked.protectsOrder()
                || !c.neuralEligible() || more != null && (more.correctionsFolded
                || !more.customExact.isEmpty() || !more.customInitials.isEmpty())) return null;
        boolean beam = more != null && !more.beamOrder.isEmpty() && c.beamEligible();
        boolean prefix = !c.assembled(words[0], more);
        // A recalled character need not occur in the native result. Its learned
        // span is authoritative even when the native matcher has no reading.
        Integer learnedEnd = ranked == null ? null : ranked.learnedEnd(words[0]);
        boolean learnedPrefix = learnedEnd != null && learnedEnd < c.rawLength() && words[0].length() == 1;
        boolean personal = more != null && !more.personalPaths.isEmpty();
        if (prefix && !personal && !learnedPrefix && (!beam || !c.sentencePrefix(words[0], more))) return null;
        List<String> candidates = new ArrayList<>(LIMIT);
        int[] slots = new int[LIMIT];
        int count = 0;
        for (int i = 0; i < words.length && count < LIMIT; i++) {
            if (i == 0 ? !prefix : c.assembled(words[i], more)) {
                candidates.add(words[i]);
                slots[count++] = i;
            }
        }
        if (beam) {
            // A one-item bar has no third slot. Use the same projected, filtered paths.
            List<String> panel = words.length == 1 ? more.beamOrder : more.beamPanel;
            for (int i = 0; i < Math.min(panel.size(), BeamSearch.PANEL_LIMIT)
                    && candidates.size() < LIMIT; i++) {
                String word = panel.get(i);
                if (!candidates.contains(word) && c.assembled(word, more)) candidates.add(word);
            }
            if (prefix && !personal && Collections.disjoint(candidates, more.beamOrder)) return null;
        }
        if (candidates.size() < (prefix && (beam || personal) ? 1 : 2)) return null;
        NeuralRank result = new NeuralRank(candidates, slots, count, learnedPrefix);
        result.before = c.before;
        result.after = c.after;
        return result;
    }

    // Called only on the engine queue, including the first digest check and BOS pass.
    synchronized static int score(NeuralRank request, BeamSearch.Asset asset) {
        try {
            if (!loaded) {
                System.loadLibrary("jiugong");
                byte[] bytes = new byte[4486280];
                try (DataInputStream in = new DataInputStream(asset.open())) {
                    in.readFully(bytes);
                    if (in.read() != -1) return -1;
                }
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
                StringBuilder hex = new StringBuilder();
                for (byte b : digest) hex.append(Integer.toHexString(256 + (b & 255)).substring(1));
                if (!SHA256.contentEquals(hex) || !load(bytes)) return -1;
                loaded = true;
            }
            int winner = request.conditioned();
            if (request.baseline != null)
                request.oldWinner = Arrays.equals(request.choices, request.baseline.choices)
                        ? winner : request.baseline.conditioned();
            return winner;
        } catch (IOException | NoSuchAlgorithmException | LinkageError | RuntimeException | OutOfMemoryError ignored) {
            return -1;
        }
    }

    static synchronized void release() {
        if (loaded) load(null);
        loaded = false;
    }

    // Index zero can be the first complete sentence after a partial lead.
    String[] promote(String[] words, int winner) {
        if (winner < 0 || winner >= choices.length || choices[winner].equals(words[0])) return words;
        if (winner >= slots.length || slots[0] != 0) {
            List<String> result = new ArrayList<>(Arrays.asList(words));
            if (winner < slots.length) result.remove(slots[winner]);
            // Keep both existing whole sentences in the top three when a panel
            // winner joins a bar containing a short prefix between them.
            if (slots.length >= 2 && slots[0] == 0 && slots[1] == 2)
                result.add(1, result.remove(2));
            // If a new winner joins [learned character, sentence, sentence],
            // retain both existing whole sentences and keep the character next.
            if (learnedPrefix && winner >= 2 && slots.length >= 2 && slots[0] == 1 && slots[1] == 2)
                result.add(2, result.remove(0));
            result.add(0, choices[winner]);
            return result.toArray(new String[0]);
        }
        // Both first and winner are folded sentences. Keep all other slots fixed.
        String[] copy = words.clone();
        for (int i = winner; i > 0; --i) copy[slots[i]] = choices[i-1];
        copy[0] = choices[winner];
        return copy;
    }
}
