package com.example.codesearch.service;

import java.util.List;

/**
 * @param total    how many items match; for semantic and hybrid search, how many are shown
 * @param mode     how the search was done: keyword, semantic or hybrid
 * @param indexing whether files are still being read, so that results may be missing
 */
public record SearchResponse(long total, List<SearchResultItem> results, Facets facets, String mode,
                             boolean indexing) {

    /** Values to filter by. Each list ignores its own filter, so that the alternatives stay visible. */
    public record Facets(List<Facet> category, List<Facet> extension, List<Facet> person,
                         List<Facet> kind, List<Facet> tag, List<Facet> status,
                         List<Facet> database, List<Facet> table) {
    }

    /** @param count null where a count would mislead: vector search has no fixed set of matches */
    public record Facet(String value, Integer count) {
    }
}
