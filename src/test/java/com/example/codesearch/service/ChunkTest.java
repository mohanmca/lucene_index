package com.example.codesearch.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class ChunkTest {

    private static List<String> texts(String content) {
        return CodeSearchService.chunk(content).stream().map(CodeSearchService.Chunk::text).toList();
    }

    @Test
    void longParagraphsAreSplitWithoutLosingText() {
        String text = IntStream.range(0, 3000).mapToObj(i -> "w" + i).collect(Collectors.joining(" "));
        List<String> chunks = texts("Hello\n\n" + text + "\n\nBye");
        assertThat(chunks).allMatch(chunk -> chunk.length() <= 2000);
        assertThat(String.join("", chunks)).contains("Hello", "w1500 ", "w2999", "Bye");
    }

    @Test
    void codeChunksOverlap() {
        String code = IntStream.range(0, 60).mapToObj(i -> "line" + i).collect(Collectors.joining("\n"));
        List<String> chunks = texts(code);
        assertThat(chunks).hasSize(3);
        assertThat(chunks.get(0)).endsWith("line29");
        assertThat(chunks.get(1)).startsWith("line25\n");
        assertThat(CodeSearchService.chunk(code)).extracting(CodeSearchService.Chunk::line).containsExactly(1, 26, 51);
        assertThat(texts("")).isEmpty();
    }
}
