package com.example.codesearch.service;

public enum SearchMode {
    /** Matches the words in the query. */
    KEYWORD,
    /** Finds the code closest in meaning to the query, using vectors. */
    SEMANTIC,
    /** Merges both rankings. */
    HYBRID
}
