package com.example.codesearch.service;

import jakarta.annotation.PreDestroy;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.IndexWriterConfig.OpenMode;
import org.apache.lucene.index.SegmentInfos;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.store.Directory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;

/** The one open index: a single writer, and searchers that see its changes once they are published. */
@Component
public class SearchIndex {

    /** Raise this when fields or analysis change; an index with another version is built again from scratch. */
    private static final String VERSION = "2";

    public interface SearchFunction<T> {
        T apply(IndexSearcher searcher) throws IOException;
    }

    private final IndexWriter writer;
    private final SearcherManager searchers;

    public SearchIndex(Directory directory) throws IOException {
        boolean usable = DirectoryReader.indexExists(directory)
                && VERSION.equals(SegmentInfos.readLatestCommit(directory).getUserData().get("version"));
        writer = new IndexWriter(directory, new IndexWriterConfig(CodeAnalyzer.forIndexing())
                .setOpenMode(usable ? OpenMode.CREATE_OR_APPEND : OpenMode.CREATE));
        writer.setLiveCommitData(Map.of("version", VERSION).entrySet());
        writer.commit();
        searchers = new SearcherManager(writer, null);
    }

    IndexWriter writer() {
        return writer;
    }

    /** Saves the changes made so far and lets searches see them. */
    void publish() throws IOException {
        writer.commit();
        searchers.maybeRefreshBlocking();
    }

    public <T> T search(SearchFunction<T> function) throws IOException {
        IndexSearcher searcher = searchers.acquire();
        try {
            return function.apply(searcher);
        } finally {
            searchers.release(searcher);
        }
    }

    @PreDestroy
    void close() throws IOException {
        searchers.close();
        writer.close();
    }
}
