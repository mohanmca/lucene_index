package com.example.codesearch.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class SnippetTest {

    private static List<int[]> find(String content, String word) {
        List<int[]> matches = new ArrayList<>();
        Matcher matcher = Pattern.compile(Pattern.quote(word)).matcher(content);
        while (matcher.find()) {
            matches.add(new int[] {matcher.start(), matcher.end()});
        }
        return matches;
    }

    private static List<String> highlighted(Snippet snippet) {
        return snippet.highlights().stream().map(h -> snippet.text().substring(h[0], h[1])).toList();
    }

    @Test
    void showsTheBestLineWithContext() {
        String content = "a\r\nhit\r\n\r\nb\r\nc\r\nhit and hit\r\nd\r\ne\r\nf";
        Snippet snippet = Snippet.around(content, find(content, "hit"));
        assertThat(snippet.line()).isEqualTo(4);
        assertThat(snippet.text()).isEqualTo("b\nc\nhit and hit\nd\ne");
        assertThat(highlighted(snippet)).containsExactly("hit", "hit");
    }

    @Test
    void cutsLongLinesAroundTheMatch() {
        String content = "x".repeat(5000) + " needle " + "y".repeat(5000);
        Snippet snippet = Snippet.around(content, find(content, "needle"));
        assertThat(snippet.text()).hasSizeLessThan(260).startsWith("…").endsWith("…");
        assertThat(highlighted(snippet)).containsExactly("needle");
    }

    @Test
    void startsAtTheTopWithoutMatches() {
        assertThat(Snippet.around("one\ntwo\nthree\nfour", List.of()).text()).isEqualTo("one\ntwo\nthree");
        assertThat(Snippet.around("", List.of()).text()).isEmpty();
        assertThat(Snippet.start("a\nb", 26).line()).isEqualTo(26);
    }
}
