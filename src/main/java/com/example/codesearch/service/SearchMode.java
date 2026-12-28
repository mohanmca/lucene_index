package com.example.codesearch.service;

public enum SearchMode {
    /** Like HYBRID for a question or when nothing has all of the words, and otherwise like KEYWORD. */
    AUTO,
    /** Matches the words in the query. */
    KEYWORD,
    /** Finds the code closest in meaning to the query, using vectors. */
    SEMANTIC,
    /** Merges both rankings. */
    HYBRID
}
