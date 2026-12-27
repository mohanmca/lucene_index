package com.example.codesearch.service;

import java.util.List;

/**
 * @param total    how many items match; for semantic and hybrid search, how many are shown
 * @param indexing whether files are still being read, so that results may be missing
 */
public record SearchResponse(long total, List<SearchResultItem> results, Facets facets, boolean indexing) {

    /** Values to filter by. Each list ignores its own filter, so that the alternatives stay visible. */
    public record Facets(List<Facet> category, List<Facet> extension, List<Facet> person) {
    }

    /** @param count null where a count would mislead: vector search has no fixed set of matches */
    public record Facet(String value, Integer count) {
    }
}
