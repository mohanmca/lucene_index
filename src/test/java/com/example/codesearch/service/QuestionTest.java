package com.example.codesearch.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class QuestionTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "How did I fix the missing class error? | fix missing class error",
            "Why did we choose Lucene over Elasticsearch? | choose Lucene over Elasticsearch",
            "what ideas did I have for improving memory games | ideas improving memory games",
            "missing class, fixed? | missing class fixed"})
    void keepsWhatAQuestionIsAbout(String question, String subject) {
        assertThat(Question.isQuestion(question)).isTrue();
        assertThat(Question.subject(question)).isEqualTo(subject);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?", "HashMap", "hash map", "what is", "null?", "where id = ?", "\"how did this happen\"",
            "how(a, b, c, d)", "quicksort partition values", "who knows"})
    void leavesOtherSearchesAlone(String q) {
        assertThat(Question.isQuestion(q)).isFalse();
        assertThat(Question.subject(q)).isEqualTo(q);
    }

    @Test
    void aQuestionOfCommonWordsStaysWhole() {
        assertThat(Question.subject("what is it for?")).isEqualTo("what is it for?");
    }
}
