package app.jiugong.ime;

import java.util.*;

/** One immutable candidate projection per lookup. No link to a previous key's winner. */
final class SplitBeam {
    enum Mode { FULL, INITIAL, OPEN, LITERAL }
    static final class Part {
        final int start, end;
        final String syllable;
        final Mode mode;
        Part(int start, int end, String syllable, Mode mode) {
            this.start = start;
            this.end = end;
            this.syllable = syllable;
            this.mode = mode;
        }
    }
    final String text, editable, preview;
    final int consumed;
    final Part[] parts;

    private SplitBeam(String text, String editable, String preview, int consumed, Part[] parts) {
        this.text = text;
        this.editable = editable;
        this.preview = preview;
        this.consumed = consumed;
        this.parts = parts;
    }

    private static final class State {
        final State prev;
        final Part edge;
        final double score;
        final int end;
        final String signature;
        State() { prev = null; edge = null; end = 0; score = 0; signature = ""; }
        State(State prev, Part edge, double bonus) {
            this.prev = prev;
            this.edge = edge;
            this.end = edge.end;
            this.score = prev.score + bonus;
            signature = prev.signature + (char)(4 * end + edge.mode.ordinal());
        }
    }

    // One representative per boundary/mode signature. Reserve a place for each
    // terminal mode, even when a large homophone class has a much higher prior.
    private static void offer(List<State> beam, State next) {
        for (int i = 0; i < beam.size(); i++) {
            State old = beam.get(i);
            if (old.signature.equals(next.signature)) {
                if (old.score >= next.score) return;
                beam.remove(i);
                break;
            }
        }
        int at = 0;
        while (at < beam.size() && beam.get(at).score >= next.score) at++;
        beam.add(at, next);
        if (beam.size() <= 12) return;
        for (int i = beam.size()-1; i > 0; i--)
            for (int j = 0; j < i; j++)
                if (beam.get(i).edge.mode == beam.get(j).edge.mode) { beam.remove(i); return; }
    }

    // Intersect the digit lattice with this text's readings. Revisit all
    // boundaries on every call, including syllables that were complete one key ago.
    static List<SplitBeam> paths(Composition c, String text, String preferred, int end) {
        String digits = c.digits();
        if (end <= 0 || end > digits.length() || text.length() > end) return Collections.emptyList();
        String[] known = preferred.split("'");
        List<State> beam = Collections.singletonList(new State());
        for (int i = 0; i < text.length(); i++) {
            List<State> next = new ArrayList<>();
            List<String> readings = c.letters(text.substring(i, i+1));
            String wanted = i < known.length ? known[i] : "";
            boolean finalChar = i == text.length()-1;
            for (State state : beam) {
                int start = state.end;
                if (start >= end) continue;
                for (int r = -1; r < readings.size(); r++) {
                    String part = r < 0 ? wanted : readings.get(r);
                    if (r >= 0 && part.equals(wanted)) continue;
                    String code = c.digitsFor(part);
                    if (code == null || code.charAt(0) != digits.charAt(start)) continue;
                    double prior = r < 0 ? 4 : 1.0/(r+1);
                    int stop = start + code.length();
                    if ((finalChar ? stop == end : stop < end) && digits.startsWith(code, start))
                        offer(next, new State(state, new Part(start, stop, part, Mode.FULL), prior + 3));
                    if (code.length() > 1 && (finalChar ? start+1 == end : start+1 < end))
                        offer(next, new State(state, new Part(start, start+1, part, Mode.INITIAL), prior - 2));
                    if (finalChar && end == digits.length() && stop > end && code.startsWith(digits.substring(start)))
                        offer(next, new State(state, new Part(start, end, part, Mode.OPEN), prior - .5));
                }
            }
            beam = next;
            if (beam.isEmpty()) break;
        }
        List<SplitBeam> results = new ArrayList<>();
        for (State state : beam) {
            if (state.end != end) continue;
            Part[] parts = new Part[text.length()];
            for (State p = state; p.prev != null; p = p.prev) parts[p.signature.length()-1] = p.edge;
            StringJoiner raw = new StringJoiner("'"), reading = new StringJoiner("'");
            for (Part part : parts) {
                raw.add(part.syllable.substring(0, part.end - part.start));
                reading.add(part.syllable);
            }
            results.add(new SplitBeam(text, raw.toString(), reading.toString(), end, parts));
        }
        return results;
    }

    // The native path includes the exact edge widths. Do not guess a cut
    // from the winning characters (polyphones can have multiple valid cuts).
    static SplitBeam decoded(Composition c,String word,String path,String shape) {
        String[] labels = path.split("[|']");
        if (shape.length()!=labels.length || labels.length!=word.length()) return null;
        Part[] parts = new Part[labels.length];
        String digits = c.digits();
        StringJoiner typed = new StringJoiner("'");
        int start=0;
        for(int i=0;i<labels.length;i++) {
            String label=labels[i], code=c.digitsFor(label);
            int width=shape.charAt(i)-'0';
            Mode mode=width==0 ? Mode.INITIAL : width==7 ? Mode.OPEN : Mode.FULL;
            int stop=mode==Mode.OPEN ? digits.length() : start+Math.max(1,width);
            if (code==null || stop>digits.length() || stop<=start
                    || mode==Mode.FULL && width!=code.length()
                    || mode==Mode.OPEN && (i!=labels.length-1 || stop-start>=code.length())
                    || !code.startsWith(digits.substring(start,stop))) return null;
            parts[i]=new Part(start,stop,label,mode);
            typed.add(label.substring(0,stop-start));
            start=stop;
        }
        return start==digits.length() ? new SplitBeam(word,typed.toString(),String.join("'",labels),start,parts) : null;
    }

    static SplitBeam candidate(Composition c, String word, ExpandedCandidates more, String key, int end) {
        SplitBeam decoded = more == null ? null : more.flexible.get(word);
        if (decoded != null && decoded.consumed == end) return decoded;
        String[] single = { word };
        String raw = c.originalDisplay(single, more);
        String reading = c.originalPreview(single, more, raw, key);
        String[] typed = raw.split("'"), labels = reading.split("'");
        boolean corrected = more != null && (more.customExact.contains(word)
                || Arrays.asList(more.corrections).contains(word));
        if (!corrected && word.length()>0 && word.charAt(0)>=0x4e00 && !c.inFallback() && !c.isLiteral() && c.lockedCount() == 0 && c.rawLength() == c.digits().length()
                && end == c.rawLength() && c.commonHan(word)) {
            List<SplitBeam> choices = paths(c, word, reading, end);
            if (!choices.isEmpty()) {
                // An attested full reading or an indexed mixed spelling outranks
                // alternative character readings for the same text.
                for (SplitBeam choice : choices)
                    if (raw.equals(choice.editable) && reading.equals(choice.preview)
                            && (choice.parts[word.length()-1].mode != Mode.OPEN || !c.isInitialWord(word)))
                        return choice;
                SplitBeam best = choices.get(0);
                // A one-key abbreviation has an explicit initial mode. It is
                // not a partially typed full syllable.
                if (word.length() == end && end > 1 && c.isInitialWord(word)) for (SplitBeam path : choices)
                    if (path.parts[end-1].mode == Mode.INITIAL) return path;
                return best;
            }
        }
        // Literal, corrected, locked or prefix choices retain authoritative
        // editor spans. Never infer key consumption from an expanded label.
        List<Part> result = new ArrayList<>();
        int offset = 0;
        for (int i = 0; i < typed.length && offset < c.rawLength(); i++) {
            int stop = c.partEnd(typed[i], offset, i);
            if (stop <= offset) break;
            String label = labels.length == typed.length ? labels[i] : typed[i];
            Mode mode = c.partMode(offset, typed[i], label);
            result.add(new Part(offset, stop, label, mode));
            offset = stop;
        }
        return new SplitBeam(word, raw, reading, end, result.toArray(new Part[0]));
    }
}
