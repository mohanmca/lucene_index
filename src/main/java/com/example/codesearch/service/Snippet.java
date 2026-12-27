package com.example.codesearch.service;

import java.util.ArrayList;
import java.util.List;

/**
 * A few lines of a result.
 *
 * @param line       number of the first line
 * @param highlights [start, end) positions in the text that matched
 */
public record Snippet(int line, String text, List<int[]> highlights) {

    private static final int CONTEXT_LINES = 2;
    private static final int MAX_LINE_CHARS = 240;

    /** The line with the most matches, with the lines around it. Expects the matches in order. */
    static Snippet around(String content, List<int[]> matches) {
        List<int[]> lines = lines(content);
        int best = 0;
        int bestCount = 0;
        int match = 0;
        for (int i = 0; i < lines.size() && match < matches.size(); i++) {
            int count = 0;
            while (match < matches.size() && matches.get(match)[0] < Math.max(lines.get(i)[1], lines.get(i)[0] + 1)) {
                match++;
                count++;
            }
            if (count > bestCount) {
                best = i;
                bestCount = count;
            }
        }
        return cut(content, lines, Math.max(0, best - CONTEXT_LINES),
                Math.min(lines.size(), best + CONTEXT_LINES + 1), matches, 0);
    }

    /** The first lines of a piece of text that starts at the given line of its file. */
    static Snippet start(String text, int firstLine) {
        List<int[]> lines = lines(text);
        return cut(text, lines, 0, Math.min(lines.size(), 2 * CONTEXT_LINES + 1), List.of(), firstLine - 1);
    }

    private static Snippet cut(String content, List<int[]> lines, int from, int to, List<int[]> matches, int offset) {
        StringBuilder text = new StringBuilder();
        List<int[]> highlights = new ArrayList<>();
        for (int i = from; i < to; i++) {
            int lineStart = lines.get(i)[0];
            int lineEnd = lines.get(i)[1];
            List<int[]> inLine = matches.stream().filter(m -> m[0] < lineEnd && m[1] > lineStart).toList();

            // Of a very long line, show the part around its first match
            int start = lineStart;
            int end = lineEnd;
            if (lineEnd - lineStart > MAX_LINE_CHARS) {
                if (!inLine.isEmpty()) {
                    start = Math.max(lineStart, inLine.getFirst()[0] - MAX_LINE_CHARS / 4);
                }
                end = Math.min(lineEnd, start + MAX_LINE_CHARS);
            }

            if (i > from) {
                text.append('\n');
            }
            if (start > lineStart) {
                text.append('…');
            }
            int shift = text.length() - start;
            text.append(content, start, end);
            if (end < lineEnd) {
                text.append('…');
            }
            for (int[] m : inLine) {
                int highlightStart = Math.max(m[0], start);
                int highlightEnd = Math.min(m[1], end);
                if (highlightStart < highlightEnd) {
                    highlights.add(new int[] {highlightStart + shift, highlightEnd + shift});
                }
            }
        }
        return new Snippet(from + 1 + offset, text.toString(), highlights);
    }

    /** [start, end) of each line, without its line break. */
    private static List<int[]> lines(String content) {
        List<int[]> lines = new ArrayList<>();
        int start = 0;
        for (int i = 0; i <= content.length(); i++) {
            if (i == content.length() || content.charAt(i) == '\n') {
                int end = i > start && content.charAt(i - 1) == '\r' ? i - 1 : i;
                lines.add(new int[] {start, end});
                start = i + 1;
            }
        }
        return lines;
    }
}
