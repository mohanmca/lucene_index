package com.example.codesearch.controller;

import com.example.codesearch.service.IndexedDocument;
import com.example.codesearch.service.SearchMode;
import com.example.codesearch.service.SearchRequest;
import com.example.codesearch.service.SearchResponse;
import com.example.codesearch.service.SearchService;
import com.example.codesearch.service.SuggestService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

import static org.springframework.format.annotation.DateTimeFormat.ISO.DATE;

@RestController
public class SearchController {

    private final SearchService searchService;
    private final SuggestService suggestService;

    public SearchController(SearchService searchService, SuggestService suggestService) {
        this.searchService = searchService;
        this.suggestService = suggestService;
    }

    @GetMapping("/search")
    public SearchResponse search(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String ext,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate after,
            @RequestParam(required = false) @DateTimeFormat(iso = DATE) LocalDate before,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String db,
            @RequestParam(required = false) String table,
            @RequestParam(defaultValue = "auto") SearchMode mode) throws IOException {
        return searchService.search(
                new SearchRequest(q, type, ext, from, after, before, kind, tag, status, db, table, mode));
    }

    @GetMapping("/suggest")
    public List<SuggestService.Suggestion> suggest(@RequestParam(defaultValue = "") String q) throws IOException {
        return suggestService.suggest(q);
    }

    @GetMapping("/databases")
    public List<SearchService.DatabaseTables> databases() throws IOException {
        return searchService.databases();
    }

    @GetMapping("/document")
    public ResponseEntity<IndexedDocument> document(
            @RequestParam String path, @RequestParam(required = false) String q) throws IOException {
        return ResponseEntity.of(searchService.document(path, q));
    }
}
