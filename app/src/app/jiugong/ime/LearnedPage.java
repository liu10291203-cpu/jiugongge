package app.jiugong.ime;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class LearnedPage {
    private static final int PAGE_SIZE = 50;
    final List<WordFrequency.Entry> rows;
    final int index, last;
    final String heading, emptyMessage;

    LearnedPage(List<WordFrequency.Entry> entries, String query, int requestedPage) {
        String term = query.trim().toLowerCase(Locale.ROOT);
        List<WordFrequency.Entry> matches = entries;
        if (!term.isEmpty()) {
            String spelling = Normalizer.normalize(term, Normalizer.Form.NFD)
                    .replace("u\u0308", "v").replaceAll("[\\p{M}\\s'’]", "");
            matches = new ArrayList<>();
            for (WordFrequency.Entry entry : entries) {
                if (entry.word.contains(term) || entry.before != null && entry.before.contains(term) || (!spelling.isEmpty()
                        && entry.reading.replace(" ", "").contains(spelling))) {
                    matches.add(entry);
                }
            }
        }
        heading = (term.isEmpty() ? "已学 " : "匹配 ") + matches.size() + " 条";
        emptyMessage = !matches.isEmpty() ? null : term.isEmpty() ? "还没有学过的词。" : "没有匹配的词。";
        last = Math.max(0, matches.size() - 1) / PAGE_SIZE;
        index = Math.max(0, Math.min(requestedPage, last));
        int start = index * PAGE_SIZE;
        rows = matches.subList(start, Math.min(start + PAGE_SIZE, matches.size()));
    }
}
