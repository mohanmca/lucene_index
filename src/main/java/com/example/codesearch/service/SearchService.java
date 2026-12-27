package com.example.codesearch.service;

import com.example.codesearch.config.CodeSearchProperties;
import com.example.codesearch.service.SearchResponse.Facet;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.LongField;
import org.apache.lucene.facet.FacetsCollector;
import org.apache.lucene.facet.FacetsCollectorManager;
import org.apache.lucene.facet.LabelAndValue;
import org.apache.lucene.facet.StringDocValuesReaderState;
import org.apache.lucene.facet.StringValueFacetCounts;
import org.apache.lucene.index.MultiDocValues;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.simple.SimpleQueryParser;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.KnnFloatVectorQuery;
import org.apache.lucene.search.MatchAllDocsQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.Sort;
import org.apache.lucene.search.SortedNumericSelector;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class SearchService {

    // A vector search always finds a "nearest" item, however unrelated, so keep only the best few
    private static final int MAX_SEMANTIC_RESULTS = 10;
    private static final int VECTOR_CANDIDATES = 100;
    // Usual constant for reciprocal rank fusion
    private static final int RRF_K = 60;
    private static final int MAX_FACET_VALUES = 8;

    private final SearchIndex index;
    private final EmbeddingService embeddingService;
    private final CodeSearchService codeSearchService;
    private final int maxResults;

    public SearchService(SearchIndex index, EmbeddingService embeddingService, CodeSearchService codeSearchService,
                         CodeSearchProperties properties) {
        this.index = index;
        this.embeddingService = embeddingService;
        this.codeSearchService = codeSearchService;
        this.maxResults = properties.search().maxResults();
    }

    public SearchResponse search(SearchRequest request) throws IOException {
        return index.search(searcher -> {
            List<SearchResultItem> results;
            long total;
            // There is no meaning to compare without a query, so just list what the filters let through
            boolean keywordOnly = request.mode() == SearchMode.KEYWORD || request.q().isEmpty();
            if (keywordOnly) {
                results = keywordSearch(searcher, request);
                total = searcher.count(mainQuery(request));
            } else {
                results = semanticSearch(searcher, request);
                if (request.mode() == SearchMode.HYBRID) {
                    results = merge(keywordSearch(searcher, request), results);
                }
                total = results.size();
            }

            SearchResponse.Facets facets = new SearchResponse.Facets(
                    facet(searcher, "category", request.withCategory(null), keywordOnly),
                    facet(searcher, "extension", request.withExt(null), keywordOnly),
                    facet(searcher, "person", request.withFrom(null), keywordOnly));
            boolean incomplete = codeSearchService.isIndexing() || !keywordOnly && codeSearchService.isEmbedding();
            return new SearchResponse(total, results, facets, incomplete);
        });
    }

    /** Reads from the index only, so it can't be used to open other files. */
    public Optional<IndexedDocument> document(String path, String q) throws IOException {
        return index.search(searcher -> {
            Query query = new BooleanQuery.Builder()
                    .add(new TermQuery(new Term("path", path)), BooleanClause.Occur.FILTER)
                    .add(new TermQuery(new Term("kind", "main")), BooleanClause.Occur.FILTER)
                    .build();
            ScoreDoc[] hits = searcher.search(query, 1).scoreDocs;
            if (hits.length == 0) {
                return Optional.empty();
            }
            List<int[]> highlights = q == null || q.isBlank()
                    ? List.of()
                    : MatchFinder.find(searcher, textQuery(q), new int[] {hits[0].doc}).getFirst().content();
            Document doc = searcher.storedFields().document(hits[0].doc);
            return Optional.of(new IndexedDocument(path, doc.get("title"), doc.get("category"), doc.get("extension"),
                    doc.get("person"), doc.get("folder"), date(doc), List.of(doc.getValues("attachment")),
                    doc.get("content"), highlights));
        });
    }

    private List<SearchResultItem> keywordSearch(IndexSearcher searcher, SearchRequest request) throws IOException {
        Query query = mainQuery(request);
        TopDocs hits = request.q().isEmpty()
                ? searcher.search(query, maxResults,
                        new Sort(LongField.newSortField("date", true, SortedNumericSelector.Type.MAX)))
                : searcher.search(query, maxResults);

        int[] docs = new int[hits.scoreDocs.length];
        for (int i = 0; i < docs.length; i++) {
            docs[i] = hits.scoreDocs[i].doc;
        }
        List<MatchFinder.Matches> matches = request.q().isEmpty()
                ? List.of() : MatchFinder.find(searcher, textQuery(request.q()), docs);

        List<SearchResultItem> results = new ArrayList<>();
        StoredFields storedFields = searcher.storedFields();
        for (int i = 0; i < docs.length; i++) {
            Document doc = storedFields.document(docs[i]);
            List<int[]> inTitle = matches.isEmpty() ? List.of() : matches.get(i).title();
            List<int[]> inContent = matches.isEmpty() ? List.of() : matches.get(i).content();
            List<String> matchedIn = new ArrayList<>();
            if (!inTitle.isEmpty()) {
                matchedIn.add("name");
            }
            if (!inContent.isEmpty()) {
                matchedIn.add("content");
            }
            results.add(item(doc, hits.scoreDocs[i].score, inTitle, snippet(doc, inContent), matchedIn));
        }
        return results;
    }

    private static Snippet snippet(Document doc, List<int[]> matches) {
        String content = doc.get("content");
        if (matches.isEmpty() && "email".equals(doc.get("category"))) {
            // Skip the sender and recipients, which come before the first empty line
            return Snippet.start(content.substring(content.indexOf("\n\n") + 2), 1);
        }
        return Snippet.around(content, matches);
    }

    /** Vectors belong to chunks, so each file or email is represented by its best chunk. */
    private List<SearchResultItem> semanticSearch(IndexSearcher searcher, SearchRequest request) throws IOException {
        BooleanQuery.Builder filter = new BooleanQuery.Builder()
                .add(new TermQuery(new Term("kind", "chunk")), BooleanClause.Occur.FILTER);
        addFilters(filter, request);
        Query query = new KnnFloatVectorQuery(
                "vector", embeddingService.embedQuery(request.q()), VECTOR_CANDIDATES, filter.build());

        Map<String, SearchResultItem> bestByPath = new LinkedHashMap<>();
        StoredFields storedFields = searcher.storedFields();
        for (ScoreDoc hit : searcher.search(query, VECTOR_CANDIDATES).scoreDocs) {
            if (bestByPath.size() == MAX_SEMANTIC_RESULTS) {
                break;
            }
            Document doc = storedFields.document(hit.doc);
            bestByPath.computeIfAbsent(doc.get("path"), path -> item(doc, hit.score, List.of(),
                    Snippet.start(doc.get("chunk"), doc.getField("line").numericValue().intValue()),
                    List.of("meaning")));
        }
        return List.copyOf(bestByPath.values());
    }

    /** Reciprocal rank fusion: keyword and vector scores aren't comparable, but their ranks are. */
    private List<SearchResultItem> merge(List<SearchResultItem> keyword, List<SearchResultItem> semantic) {
        Map<String, SearchResultItem> merged = new LinkedHashMap<>();
        for (List<SearchResultItem> ranking : List.of(keyword, semantic)) {
            for (int i = 0; i < ranking.size(); i++) {
                float score = 1f / (RRF_K + i + 1);
                merged.merge(ranking.get(i).path(), ranking.get(i).withScore(score), (known, same) -> {
                    List<String> matchedIn = new ArrayList<>(known.matchedIn());
                    matchedIn.addAll(same.matchedIn());
                    return known.withScore(known.score() + same.score()).withMatchedIn(matchedIn);
                });
            }
        }
        return merged.values().stream()
                .sorted(Comparator.comparing(SearchResultItem::score).reversed())
                .limit(maxResults)
                .toList();
    }

    private static SearchResultItem item(Document doc, float score, List<int[]> titleHighlights, Snippet snippet,
                                         List<String> matchedIn) {
        return new SearchResultItem(doc.get("path"), doc.get("title"), doc.get("category"), doc.get("extension"),
                doc.get("person"), doc.get("folder"), date(doc), List.of(doc.getValues("attachment")),
                Float.isNaN(score) ? 0 : score, titleHighlights, snippet, matchedIn);
    }

    static String date(Document doc) {
        return Instant.ofEpochMilli(doc.getField("date").numericValue().longValue()).toString();
    }

    private static Query mainQuery(SearchRequest request) {
        BooleanQuery.Builder query = new BooleanQuery.Builder()
                .add(new TermQuery(new Term("kind", "main")), BooleanClause.Occur.FILTER);
        if (request.q().isEmpty()) {
            query.add(new MatchAllDocsQuery(), BooleanClause.Occur.MUST);
        } else {
            query.add(textQuery(request.q()), BooleanClause.Occur.MUST);
        }
        addFilters(query, request);
        return query.build();
    }

    /** Every word has to match somewhere; a match in the title counts more. Never fails on odd input. */
    private static Query textQuery(String q) {
        SimpleQueryParser parser = new SimpleQueryParser(
                CodeAnalyzer.forQueries(), Map.of("title", 3f, "content", 1f));
        parser.setDefaultOperator(BooleanClause.Occur.MUST);
        return parser.parse(q);
    }

    private static void addFilters(BooleanQuery.Builder query, SearchRequest request) {
        if (isSet(request.category())) {
            query.add(new TermQuery(new Term("category", request.category())), BooleanClause.Occur.FILTER);
        }
        if (isSet(request.ext())) {
            query.add(new TermQuery(new Term("extension", request.ext())), BooleanClause.Occur.FILTER);
        }
        if (isSet(request.from())) {
            SimpleQueryParser parser = new SimpleQueryParser(CodeAnalyzer.forQueries(), Map.of("person", 1f), 0);
            parser.setDefaultOperator(BooleanClause.Occur.MUST);
            query.add(parser.parse(request.from()), BooleanClause.Occur.FILTER);
        }
        if (request.after() != null || request.before() != null) {
            query.add(LongField.newRangeQuery("date",
                    request.after() == null ? Long.MIN_VALUE : startOf(request.after()),
                    request.before() == null ? Long.MAX_VALUE : startOf(request.before()) - 1),
                    BooleanClause.Occur.FILTER);
        }
    }

    private static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }

    private static long startOf(LocalDate day) {
        return day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static List<Facet> facet(IndexSearcher searcher, String field, SearchRequest request, boolean counted)
            throws IOException {
        if (MultiDocValues.getSortedSetValues(searcher.getIndexReader(), field) == null) {
            return List.of(); // nothing indexed has this field yet
        }
        // Without counts, offer the values of everything that vector search could return
        SearchRequest scope = counted ? request : new SearchRequest(
                "", request.category(), request.ext(), request.from(), request.after(), request.before(), null);
        FacetsCollector matching = searcher.search(mainQuery(scope), new FacetsCollectorManager());
        StringValueFacetCounts counts = new StringValueFacetCounts(
                new StringDocValuesReaderState(searcher.getIndexReader(), field), matching);

        List<Facet> facets = new ArrayList<>();
        for (LabelAndValue value : counts.getTopChildren(MAX_FACET_VALUES, field).labelValues) {
            facets.add(new Facet(value.label, counted ? value.value.intValue() : null));
        }
        return facets;
    }
}
