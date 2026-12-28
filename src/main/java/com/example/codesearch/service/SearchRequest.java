package com.example.codesearch.service;

import java.time.LocalDate;

/**
 * @param q        the words to find; without them, everything that passes the filters is listed, newest first
 * @param category code, document, email or note
 * @param ext      a file extension, such as java
 * @param from     words from a sender's name or address
 * @param after    this day or later
 * @param before   earlier than this day
 * @param kind     the type of a note, such as question
 * @param tag      a tag of a note
 * @param status   open or answered, for notes that are questions
 * @param database the name of a database in the settings
 * @param table    a table of a database
 */
public record SearchRequest(String q, String category, String ext, String from, LocalDate after, LocalDate before,
                            String kind, String tag, String status, String database, String table, SearchMode mode) {

    public SearchRequest {
        q = q == null ? "" : q.strip();
        tag = tag == null ? null : NoteInfo.tag(tag);
        mode = mode == null ? SearchMode.KEYWORD : mode;
    }

    public SearchRequest(String q, String category, String ext, String from,
                         LocalDate after, LocalDate before, SearchMode mode) {
        this(q, category, ext, from, after, before, null, null, null, null, null, mode);
    }

    public static SearchRequest of(String q, SearchMode mode) {
        return new SearchRequest(q, null, null, null, null, null, mode);
    }

    public SearchRequest withQ(String q) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }

    public SearchRequest withCategory(String category) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }

    public SearchRequest withExt(String ext) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }

    public SearchRequest withFrom(String from) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }

    public SearchRequest withKind(String kind) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }

    public SearchRequest withTag(String tag) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }

    public SearchRequest withStatus(String status) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }

    public SearchRequest withDatabase(String database) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }

    public SearchRequest withTable(String table) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }

    public SearchRequest withMode(SearchMode mode) {
        return new SearchRequest(q, category, ext, from, after, before, kind, tag, status, database, table, mode);
    }
}
