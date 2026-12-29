package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;

/** Private persistence for the symbol page's recent list. */
final class RecentSymbols {
    private static final String KEY = "items";
    private static final String SEP = "";

    private RecentSymbols() {}

    static List<String> load(SharedPreferences preferences) {
        String encoded = preferences == null ? "" : preferences.getString(KEY, "");
        if (encoded == null || encoded.isEmpty()) return new ArrayList<>();
        ArrayList<String> result = new ArrayList<>();
        for (String item : encoded.split(SEP, -1)) {
            if (!item.isEmpty() && !result.contains(item) && result.size() < 30) result.add(item);
        }
        return result;
    }

    static List<String> record(List<String> recent, String symbol) {
        return SymbolLayout.record(recent, symbol);
    }

    static void clear(SharedPreferences preferences) {
        preferences.edit().clear().apply();
    }

    static void save(SharedPreferences preferences, List<String> recent) {
        if (preferences == null) return;
        StringBuilder encoded = new StringBuilder();
        if (recent != null) {
            int count = 0;
            for (String item : recent) {
                if (count == 30) break;
                if (item == null || item.isEmpty() || item.indexOf(SEP) >= 0) continue;
                if (encoded.length() > 0) encoded.append(SEP);
                encoded.append(item);
                count++;
            }
        }
        preferences.edit().putString(KEY, encoded.toString()).apply();
    }
}
