package app.jiugong.ime;

import java.io.*;
import java.util.*;

/** Bounded aggregate evidence. Empty replacement denotes a verified immediate deletion. */
final class EditFeedback {
    static final int LIMIT = 1500;
    static final class Row {
        final String code, from, to, reading;
        final int day, count;
        Row(String code, String from, String to, String reading, int day, int count) {
            this.code = code; this.from = from; this.to = to; this.reading = reading;
            this.day = day; this.count = count;
        }
        String id() { return code+"\t"+from+"\t"+to+"\t"+reading+"\t"+day; }
        boolean relates(String word) { return word.equals(from) || word.equals(to); }
        double weight(int today) {
            int age = Math.max(0, today-day);
            return age >= 90 ? 0 : count * Math.pow(.5, age/14.0);
        }
        boolean valid() {
            return code.matches("[2-9]{1,64}") && from.matches("[一-鿿]{1,64}") && !from.equals(to)
                    && (to.isEmpty() || to.matches("[一-鿿]{1,64}"))
                    && (reading.isEmpty() || PersonalMemory.valid(from+"\t"+reading))
                    && day >= 0 && day <= 3650000 && count > 0;
        }
    }
    private final NavigableMap<String,Row> rows = new TreeMap<>();
    int size() { return rows.size(); }
    boolean same(EditFeedback other) {
        if (!rows.keySet().equals(other.rows.keySet())) return false;
        for (String key : rows.keySet()) if (rows.get(key).count != other.rows.get(key).count) return false;
        return true;
    }
    boolean contains(String word) {
        for (Row row : rows.values()) if (row.relates(word)) return true;
        return false;
    }
    void forget(String word, EditFeedback removed) {
        rows.values().removeIf(row -> {
            if (!row.relates(word)) return false;
            if (removed != null) removed.rows.put(row.id(), row);
            return true;
        });
    }
    void clear() { rows.clear(); }
    private void trim() {
        if (rows.size() <= LIMIT) return;
        List<Row> sorted = new ArrayList<>(rows.values());
        sorted.sort(Comparator.comparingInt(r -> r.day));
        for (Row r : sorted) {
            if (rows.size() <= LIMIT) break;
            rows.remove(r.id());
        }
    }
    void merge(EditFeedback source, int shift) {
        for (Row r : source.rows.values()) {
            Row next = new Row(r.code,r.from,r.to,r.reading,Math.max(0,r.day+shift),r.count);
            rows.merge(next.id(),next,(a,b) -> a.count >= b.count ? a : b);
        }
        trim();
    }
    Row add(String code, String from, String to, String reading, int today) {
        Row unit = new Row(code,from,to,reading,today,1);
        if (!unit.valid()) return null;
        Row old = rows.get(unit.id());
        if (old != null) unit = new Row(code,from,to,reading,today,Math.min(Integer.MAX_VALUE-1,old.count)+1);
        rows.put(unit.id(),unit);
        trim();
        return unit;
    }
    // Successive backspaces widen the same deletion. Replace only its own last increment.
    void undo(Row row) {
        if (row == null || rows.get(row.id()) != row) return;
        if (row.count == 1) rows.remove(row.id());
        else rows.put(row.id(),new Row(row.code,row.from,row.to,row.reading,row.day,row.count-1));
    }
    double evidence(String code, String from, String to, int day) {
        double sum = 0;
        String prefix = code+"\t"+from+"\t";
        for (Row r : rows.subMap(prefix,prefix+'\uffff').values())
            if (to == null || r.to.equals(to)) sum += r.weight(day);
        return sum/(sum+2);
    }
    Map<String,Double> scores(String code, int day) {
        Map<String,Double> result = new HashMap<>();
        String prefix = code+"\t";
        for (Row r : rows.subMap(prefix,prefix+'\uffff').values()) {
            double weight = r.weight(day);
            if (weight == 0) continue;
            result.merge(r.from, -weight, Double::sum);
            if (!r.to.isEmpty()) result.merge(r.to,weight,Double::sum);
        }
        result.replaceAll((word,w) -> w/(Math.abs(w)+2));
        return result;
    }
    void write(DataOutputStream out) throws IOException {
        out.writeInt(rows.size());
        for (Row r : rows.values()) {
            out.writeUTF(r.code); out.writeUTF(r.from); out.writeUTF(r.to); out.writeUTF(r.reading);
            out.writeInt(r.day); out.writeInt(r.count);
        }
    }
    void read(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > LIMIT) throw new IOException("纠错对数量无效");
        for (int i=0;i<n;i++) {
            Row r = new Row(in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF(),in.readInt(),in.readInt());
            if (!r.valid() || rows.putIfAbsent(r.id(),r) != null) throw new IOException("纠错对无效");
        }
    }
}
