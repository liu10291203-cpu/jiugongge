package app.jiugong.ime;

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** Additional evidence in WordFrequency. A spelling key identifies one term, including polyphones.
 * Immutable evidence permits the writer and import journal to take shallow snapshots. */
final class PersonalMemory {
    static final int TERMS = 3000, EDGES = 6000, WIDTH = 24;
    static final double INTERNAL = .45, INITIALS = .60;
    private static final Pattern KEY = Pattern.compile("[一-鿿]{1,64}\\t[a-z]{1,6}( [a-z]{1,6}){0,63}");
    static final int ENDPOINT = 0, FRAGMENT = 1, BLOCK = 2;
    final Map<String, Node> terms = new LinkedHashMap<>();
    final Map<String, Edge> edges = new LinkedHashMap<>();
    private Map<String, List<Node>> full, shortCodes;
    private Map<String, List<Edge>> outgoing;
    private long serial;
    final EditFeedback edits = new EditFeedback();
    // Retain only a reading. Counts and ranking continue to belong to WordFrequency.
    final Map<String,String> promoted = new LinkedHashMap<>();
    private Map<String,List<String>> durable;
    void addWord(String word, String reading) {
        if (promoted.size() < TERMS && promoted.putIfAbsent(word, reading) == null) durable = null;
    }
    boolean removeWord(String word) {
        durable = null;
        return promoted.remove(word) != null;
    }
    List<String> vocabulary(String digits) {
        if (durable == null) {
            durable = new HashMap<>();
            promoted.forEach((word, reading) -> durable.computeIfAbsent(WordFrequency.readingDigits(reading),
                    k -> new ArrayList<>()).add(word));
        }
        return durable.getOrDefault(digits, Collections.emptyList());
    }
    static boolean wordEntry(String word, String reading) {
        return word.length() >= 2 && word.length() <= 8 && valid(word+"\t"+reading);
    }

    static String text(String key) { return key.substring(0, key.indexOf('\t')); }
    static String reading(String key) { return key.substring(key.indexOf('\t') + 1); }
    static boolean valid(String key) {
        if (key == null || key.length() > 512 || !KEY.matcher(key).matches()) return false;
        return key.indexOf('\t') == reading(key).split(" ").length;
    }
    static String combine(String a, String b) {
        return a == null ? b : text(a) + text(b) + "\t" + reading(a) + " " + reading(b);
    }
    private static int inc(int count) { return count == Integer.MAX_VALUE ? count : count + 1; }
    private static double decay(int age) { return Math.pow(.5, Math.max(0, age) / 60.0); }

    static final class Node {
        final String key, full, initials;
        final int count, day, source;
        final long order;
        Node(String key, int count, int day, int source, long order) {
            this.key = key;
            this.count = count;
            this.day = day;
            this.source = source;
            this.order = order;
            full = WordFrequency.readingDigits(reading(key));
            StringBuilder code = new StringBuilder();
            for (String syllable : reading(key).split(" ")) code.append(InitialFallback.keyOf(syllable.charAt(0)));
            initials = code.toString();
        }
        double weight(int today) {
            return Math.log1p(count) * (source == FRAGMENT ? INTERNAL : 1) * decay(today - day);
        }
    }

    static final class Edge {
        final String left, right;
        final int direct, internal, day;
        final long order;
        Edge(String left, String right, int direct, int internal, int day, long order) {
            this.left = left;
            this.right = right;
            this.direct = direct;
            this.internal = internal;
            this.day = day;
            this.order = order;
        }
        double weight(int today) {
            return Math.log1p(direct + INTERNAL * internal) * decay(today - day);
        }
        int count() { return (int) Math.min(Integer.MAX_VALUE, (long) direct + internal); }
    }

    static final class Block {
        final List<String> pieces;
        final String key;
        Block(List<String> pieces) {
            this.pieces = new ArrayList<>(pieces);
            String all = null;
            for (String piece : pieces) all = combine(all, piece);
            key = all;
        }
        boolean single() { return pieces.size() == 1; }
    }

    // Prefer the actual selected path, then longest dictionary units. A missing
    // reading leaves the original frequency policy in charge, without inventing edges.
    static Block segment(Composition composition, String word, String spelling) {
        if (word.isEmpty() || word.length() > 64 || !word.matches("[一-鿿]+")) return null;
        if (spelling == null) return null;
        spelling = spelling.replace('\'', ' ');
        if (!valid(word + "\t" + spelling.replace('|', ' '))) return null;
        List<String> parts = new ArrayList<>();
        int start = 0;
        if (spelling.indexOf('|') >= 0) {
            for (String unit : spelling.split("\\|")) {
                int end = start + unit.split(" ").length;
                parts.add(word.substring(start, end) + "\t" + unit);
                start = end;
            }
            return new Block(parts);
        }
        String[] syllables = spelling.split(" ");
        while (start < word.length()) {
            int end = Math.min(word.length(), start + 6);
            while (end > start + 1) {
                String token = word.substring(start, end);
                if (composition.mainReading(token) != null && composition.sentenceReadings(token)
                        .contains(String.join(" ", Arrays.copyOfRange(syllables, start, end)))) break;
                end--;
            }
            parts.add(word.substring(start, end) + "\t" + String.join(" ", Arrays.copyOfRange(syllables, start, end)));
            start = end;
        }
        return new Block(parts);
    }

    private void touch(String key, int source, int today) {
        Node old = terms.get(key);
        if (source == ENDPOINT && old != null && old.count > 0) return;
        int count = old == null ? 0 : old.count;
        if (source != ENDPOINT) count = inc(count);
        terms.put(key, new Node(old == null ? key : old.key, count, today,
                Math.max(source, old == null ? 0 : old.source), ++serial));
    }
    private static String pair(String a, String b) { return a + '\n' + b; }
    private void link(String a, String b, boolean direct, int day, Set<String> seen) {
        String id = pair(a, b);
        if (!seen.add(id) || !terms.containsKey(a) || !terms.containsKey(b)) return;
        Edge e = edges.get(id);
        int x = e == null ? 0 : e.direct, y = e == null ? 0 : e.internal;
        edges.put(id, new Edge(terms.get(a).key, terms.get(b).key, direct ? inc(x) : x,
                direct ? y : inc(y), day, ++serial));
    }

    // One transaction per verified editor commit. Repetition inside a single block
    // cannot by itself qualify any edge or fragment for first place.
    void record(Block previous, Block block, int today) {
        if (block == null || !valid(block.key)) return;
        Map<String,Integer> seen = new LinkedHashMap<>();
        List<String> parts = block.pieces;
        seen.put(block.key, block.single() ? ENDPOINT : BLOCK);
        for (int i = 0; i < parts.size(); i++) {
            String piece = null;
            for (int j = i; j < Math.min(i + 4, parts.size()); j++) {
                piece = combine(piece, parts.get(j));
                seen.putIfAbsent(piece, j == i ? ENDPOINT : FRAGMENT);
            }
        }
        seen.forEach((key, source) -> touch(key, source, today));
        Set<String> linked = new HashSet<>();
        if (previous != null) {
            link(previous.key, block.key, true, today, linked);
            link(previous.pieces.get(previous.pieces.size()-1), parts.get(0), true, today, linked);
        }
        for (int i = 1; i < parts.size(); i++) link(parts.get(i-1), parts.get(i), false, today, linked);
        full = null;
    }

    private Set<String> endings(String word) {
        Set<String> result = new HashSet<>();
        if (word.length() < 2 || word.length() > 64 || edges.isEmpty()) return result;
        if (full == null) index();
        List<Set<String>> tails = new ArrayList<>();
        for (int offset = 0; offset < word.length(); offset++) tails.add(new HashSet<>());
        for (String key : outgoing.keySet()) {
            String prefix = text(key);
            if (prefix.length() < word.length() && word.startsWith(prefix)) tails.get(prefix.length()).add(key);
        }
        for (int offset = 1; offset < word.length(); offset++) {
            for (String left : tails.get(offset)) {
                for (Edge edge : outgoing.getOrDefault(left, Collections.emptyList())) {
                    String next = text(edge.right);
                    if (!word.startsWith(next, offset)) continue;
                    int end = offset + next.length();
                    if (end == word.length()) result.add(pair(left, edge.right));
                    else tails.get(end).add(edge.right);
                }
            }
        }
        return result;
    }

    boolean contains(String word) {
        for (String key : terms.keySet()) if (text(key).equals(word)) return true;
        return promoted.containsKey(word) || edits.contains(word) || !endings(word).isEmpty();
    }

    PersonalMemory forget(String word) {
        Set<String> cut = endings(word);
        PersonalMemory removed = new PersonalMemory();
        edits.forget(word, removed.edits);
        if (promoted.containsKey(word)) {
            removed.addWord(word, promoted.get(word));
            removeWord(word);
        }
        terms.entrySet().removeIf(item -> {
            if (!text(item.getKey()).equals(word)) return false;
            removed.terms.put(item.getKey(), item.getValue());
            return true;
        });
        edges.forEach((id, edge) -> {
            if (cut.contains(id) || removed.terms.containsKey(edge.left) || removed.terms.containsKey(edge.right))
                removed.edges.put(id, edge);
        });
        removed.edges.keySet().forEach(edges::remove);
        full = null;
        return removed;
    }

    void restore(PersonalMemory removed) {
        edits.merge(removed.edits, 0);
        removed.promoted.forEach(this::addWord);
        removed.terms.forEach(terms::putIfAbsent);
        removed.edges.forEach((id, edge) -> {
            if (terms.containsKey(edge.left) && terms.containsKey(edge.right)) edges.putIfAbsent(id, edge);
        });
        full = null;
    }
    private void prune() {
        edges.values().removeIf(e -> !terms.containsKey(e.left) || !terms.containsKey(e.right));
        full = null;
    }

    void trim(Set<String> keep) {
        if (terms.size() > TERMS) {
            List<Node> oldest = new ArrayList<>(terms.values());
            oldest.sort(Comparator.comparing((Node n) -> keep.contains(text(n.key)))
                    .thenComparingInt(n -> n.day).thenComparingLong(n -> n.order));
            for (Node n : oldest) {
                if (terms.size() <= TERMS) break;
                terms.remove(n.key);
            }
            prune();
        }
        if (edges.size() > EDGES) {
            List<Edge> oldest = new ArrayList<>(edges.values());
            oldest.sort(Comparator.comparingInt((Edge e) -> e.day).thenComparingLong(e -> e.order));
            for (Edge e : oldest) {
                if (edges.size() <= EDGES) break;
                edges.remove(pair(e.left, e.right));
            }
            full = null;
        }
    }

    void index() {
        full = new HashMap<>();
        shortCodes = new HashMap<>();
        outgoing = new HashMap<>();
        for (Node n : terms.values()) {
            full.computeIfAbsent(n.full, k -> new ArrayList<>()).add(n);
            shortCodes.computeIfAbsent(n.initials, k -> new ArrayList<>()).add(n);
        }
        for (Edge e : edges.values()) outgoing.computeIfAbsent(e.left, k -> new ArrayList<>()).add(e);
    }

    static final class Path {
        final String key, word;
        final int count;
        final boolean abbreviated;
        final double score;
        final Node tail;
        Path(String key, int count, boolean abbreviated, double score, Node tail) {
            this.key = key;
            this.word = text(key);
            this.count = count;
            this.abbreviated = abbreviated;
            this.score = score;
            this.tail = tail;
        }
        boolean eligible() { return count >= 2 && (!abbreviated || word.length() > 2) && score >= .25; }
    }

    private static final Comparator<Path> BEST = Comparator.comparingDouble((Path p) -> p.score).reversed()
            .thenComparing(p -> p.abbreviated).thenComparing(p -> p.word);
    private static void offer(List<Path> beam, Path p) {
        if (beam.size() == WIDTH && BEST.compare(p, beam.get(WIDTH-1)) >= 0) return;
        int i = Collections.binarySearch(beam, p, BEST);
        beam.add(i < 0 ? -i-1 : i, p);
        if (beam.size() > WIDTH) beam.remove(WIDTH);
    }

    // Two independent exact T9 beams. Accumulate personal edge scores BEFORE pruning,
    // including paths absent from the static vocabulary. Never mix initials and full codes.
    List<Path> search(String digits, int today) {
        return search(digits, today, "", "");
    }

    List<Path> search(String digits, int today, String before, String after) {
        if (terms.isEmpty() || digits.length() < 2) return Collections.emptyList();
        if (full == null) index();
        Map<String,Path> hits = new HashMap<>();
        Map<String,Double> left = new HashMap<>(), right = new HashMap<>();
        if (!before.isEmpty() || !after.isEmpty()) for (Edge edge : edges.values()) {
            if (before.endsWith(text(edge.left))) left.merge(edge.right, edge.weight(today), Math::max);
            if (after.startsWith(text(edge.right))) right.merge(edge.left, edge.weight(today), Math::max);
        }
        for (boolean abbreviated : new boolean[]{false, true}) {
            Map<String,List<Node>> starts = abbreviated ? shortCodes : full;
            double factor = abbreviated ? INITIALS : 1;
            int size = digits.length();
            List<List<Path>> beams = new ArrayList<>(size + 1);
            for (int i = 0; i <= size; i++) beams.add(new ArrayList<>());
            for (int end = 1; end <= size; end++) {
                List<Path> beam = beams.get(end);
                List<Node> seed = starts.get(digits.substring(0, end));
                if (seed != null) for (Node n : seed) {
                    double context = factor * left.getOrDefault(n.key, 0.0);
                    if (end < size && outgoing.containsKey(n.key))
                        offer(beam, new Path(n.key, Integer.MAX_VALUE, abbreviated, context, n));
                    if (end == size && n.count > 0)
                        offer(beam, new Path(n.key, n.count, abbreviated, context + factor * (n.weight(today) + right.getOrDefault(n.key, 0.0)), n));
                }
                if (end == size) break;
                for (Path p : beam) {
                    for (Edge e : outgoing.getOrDefault(p.tail.key, Collections.emptyList())) {
                        Node n = terms.get(e.right);
                        String code = abbreviated ? n.initials : n.full;
                        if (!digits.startsWith(code, end) || p.word.length() + n.initials.length() > 64) continue;
                        int to = end + code.length();
                        if (to < size && !outgoing.containsKey(n.key)) continue;
                        String key = combine(p.key, n.key);
                        int count = e.count();
                        double score = p.score + factor * e.weight(today);
                        if (to == size) score += factor * right.getOrDefault(n.key, 0.0);
                        if (to == size && !p.key.equals(p.tail.key)) {
                            Node whole = terms.get(key);
                            count = whole == null ? 0 : whole.count;
                            if (count > 0) score *= decay(today - whole.day);
                        }
                        offer(beams.get(to), new Path(key, count, abbreviated, score, n));
                    }
                }
            }
            for (Path p : beams.get(size)) hits.merge(p.word, p, (a,b) -> BEST.compare(a,b) <= 0 ? a : b);
        }
        List<Path> result = new ArrayList<>(hits.values());
        result.sort(BEST);
        return result;
    }

    PersonalMemory copy() {
        PersonalMemory result = new PersonalMemory();
        result.edits.merge(edits, 0);
        result.promoted.putAll(promoted);
        result.terms.putAll(terms);
        result.edges.putAll(edges);
        result.serial = serial;
        return result;
    }

    void merge(PersonalMemory source, int shift) {
        edits.merge(source.edits, shift);
        source.promoted.forEach(this::addWord);
        for (Node n : source.terms.values()) {
            Node a = terms.get(n.key);
            terms.put(n.key, new Node(n.key, Math.max(n.count, a == null ? 0 : a.count),
                    Math.max(a == null ? 0 : a.day, n.day + shift), Math.max(n.source, a == null ? 0 : a.source), n.order));
        }
        source.edges.forEach((id, e) -> {
            Edge a = edges.get(id);
            edges.put(id, new Edge(e.left, e.right, Math.max(e.direct, a == null ? 0 : a.direct),
                    Math.max(e.internal, a == null ? 0 : a.internal), Math.max(a == null ? 0 : a.day, e.day + shift), e.order));
        });
        serial = Math.max(serial, source.serial);
        full = null;
    }

    // Shared terms refer to the canonical frequency row. Other terms are written
    // once here. Edges always reference ordinal IDs, never a second copy of text.
    void write(DataOutputStream out, Map<String,Integer> rows) throws IOException {
        Map<String,Integer> ids = new HashMap<>();
        out.writeInt(terms.size());
        for (Node n : terms.values()) {
            ids.put(n.key, ids.size());
            Integer row = rows.get(n.key);
            out.writeInt(row == null ? -1 : row);
            if (row == null) out.writeUTF(n.key);
            out.writeInt(n.count); out.writeInt(n.day); out.writeByte(n.source); out.writeLong(n.order);
        }
        out.writeInt(edges.size());
        for (Edge e : edges.values()) {
            out.writeInt(ids.get(e.left)); out.writeInt(ids.get(e.right));
            out.writeInt(e.direct); out.writeInt(e.internal); out.writeInt(e.day); out.writeLong(e.order);
        }
    }

    static PersonalMemory read(DataInputStream in, List<String> rows) throws IOException {
        PersonalMemory m = new PersonalMemory();
        int count = in.readInt();
        if (count < 0 || count > TERMS) throw new IOException("组合词条超限");
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int row = in.readInt();
            if (row < -1 || row >= rows.size()) throw new IOException();
            String key = row == -1 ? in.readUTF() : rows.get(row);
            int uses = in.readInt(), day = in.readInt(), source = in.readUnsignedByte();
            long order = in.readLong();
            if (!valid(key) || m.terms.containsKey(key) || uses < 0 || day < 0 || day > 3650000
                    || source > BLOCK || (source == ENDPOINT) != (uses == 0) || order < 0) throw new IOException();
            ids.add(key);
            m.terms.put(key, new Node(key, uses, day, source, order));
            m.serial = Math.max(order, m.serial);
        }
        int links = in.readInt();
        if (links < 0 || links > EDGES) throw new IOException("组合关系超限");
        for (int i = 0; i < links; i++) {
            int a = in.readInt(), b = in.readInt(), x = in.readInt(), y = in.readInt(), day = in.readInt();
            long order = in.readLong();
            if (a < 0 || b < 0 || a >= count || b >= count || x < 0 || y < 0 || x == 0 && y == 0
                    || day < 0 || day > 3650000 || order < 0) throw new IOException();
            Edge e = new Edge(ids.get(a), ids.get(b), x, y, day, order);
            if (m.edges.put(pair(e.left, e.right), e) != null) throw new IOException();
            m.serial = Math.max(order, m.serial);
        }
        return m;
    }
}
