package com.example.codesearch.service;

import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.uhighlight.Passage;
import org.apache.lucene.search.uhighlight.PassageFormatter;
import org.apache.lucene.search.uhighlight.UnifiedHighlighter;
import org.apache.lucene.search.uhighlight.WholeBreakIterator;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Finds where a query matches in the title and content of documents. */
final class MatchFinder {

    /** [start, end) positions, in order and without overlaps. */
    record Matches(List<int[]> title, List<int[]> content) {
    }

    private MatchFinder() {
    }

    static List<Matches> find(IndexSearcher searcher, Query query, int[] docs) throws IOException {
        if (docs.length == 0) {
            return List.of();
        }
        UnifiedHighlighter highlighter = UnifiedHighlighter.builder(searcher, CodeAnalyzer.forIndexing())
                .withBreakIterator(WholeBreakIterator::new)
                .withMaxLength(Integer.MAX_VALUE - 1)
                .withMaxNoHighlightPassages(0)
                .withFormatter(new PositionFormatter())
                .build();
        Map<String, String[]> found = highlighter.highlightFields(
                new String[] {"title", "content"}, query, docs, new int[] {1, 1});

        List<Matches> matches = new ArrayList<>();
        for (int i = 0; i < docs.length; i++) {
            matches.add(new Matches(parse(found.get("title")[i]), parse(found.get("content")[i])));
        }
        return matches;
    }

    private static List<int[]> parse(String positions) {
        List<int[]> ranges = new ArrayList<>();
        if (positions != null && !positions.isEmpty()) {
            for (String range : positions.split(",")) {
                int dash = range.indexOf('-');
                ranges.add(new int[] {
                        Integer.parseInt(range.substring(0, dash)), Integer.parseInt(range.substring(dash + 1))});
            }
        }
        return ranges;
    }

    /** Writes "start-end,start-end" instead of marked-up text, so that nothing has to be escaped here. */
    private static final class PositionFormatter extends PassageFormatter {
        @Override
        public String format(Passage[] passages, String content) {
            List<int[]> ranges = new ArrayList<>();
            for (Passage passage : passages) {
                for (int i = 0; i < passage.getNumMatches(); i++) {
                    ranges.add(new int[] {passage.getMatchStarts()[i], passage.getMatchEnds()[i]});
                }
            }
            ranges.sort(Comparator.comparingInt((int[] range) -> range[0]));

            List<int[]> merged = new ArrayList<>();
            for (int[] range : ranges) {
                if (!merged.isEmpty() && range[0] <= merged.getLast()[1]) {
                    merged.getLast()[1] = Math.max(merged.getLast()[1], range[1]);
                } else {
                    merged.add(range);
                }
            }
            return String.join(",", merged.stream().map(range -> range[0] + "-" + range[1]).toList());
        }
    }
}
