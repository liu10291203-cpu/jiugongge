package app.jiugong.ime;

import java.io.*;
import java.util.*;

/** Sorted TSV rows for bundled associations or initials. No input history. */
final class Associations {
    static final String[] EMPTY = {};
    private final String[] rows;

    Associations(InputStream table) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(table, "UTF-8"));
        List<String> lines = new ArrayList<>();
        String row;
        while ((row = reader.readLine()) != null) lines.add(row);
        rows = lines.toArray(new String[0]);
    }

    String[] lookup(String word) {
        // The tab distinguishes an exact prefix key from longer keys beginning with it.
        String key = word + '\t';
        int i = ~Arrays.binarySearch(rows, key);
        if (i < 0 || i >= rows.length || !rows[i].startsWith(key)) return EMPTY;
        return rows[i].substring(key.length()).split("\t");
    }
}
