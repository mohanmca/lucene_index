package com.example.codesearch.service;

import java.time.LocalDate;

/**
 * @param q        the words to find; without them, everything that passes the filters is listed, newest first
 * @param category code, document, email or note
 * @param ext      a file extension, such as java
 * @param from     words from a sender's name or address
 * @param after    this day or later
 * @param before   earlier than this day
 */
public record SearchRequest(String q, String category, String ext, String from,
                            LocalDate after, LocalDate before, SearchMode mode) {

    public SearchRequest {
        q = q == null ? "" : q.strip();
        mode = mode == null ? SearchMode.KEYWORD : mode;
    }

    public static SearchRequest of(String q, SearchMode mode) {
        return new SearchRequest(q, null, null, null, null, null, mode);
    }

    public SearchRequest withCategory(String category) {
        return new SearchRequest(q, category, ext, from, after, before, mode);
    }

    public SearchRequest withExt(String ext) {
        return new SearchRequest(q, category, ext, from, after, before, mode);
    }

    public SearchRequest withFrom(String from) {
        return new SearchRequest(q, category, ext, from, after, before, mode);
    }
}
