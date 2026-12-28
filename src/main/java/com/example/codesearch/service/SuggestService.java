package com.example.codesearch.service;

import org.apache.lucene.document.Document;
import org.apache.lucene.document.LongField;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.Sort;
import org.apache.lucene.search.SortedNumericSelector;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.WildcardQuery;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/** Suggestions while typing, straight from the search index so that they are never out of step with it. */
@Service
public class SuggestService {

    private static final int PER_GROUP = 5;
    private static final int CANDIDATES = 200;

    /**
     * @param kind   person, symbol, note, file, row or email
     * @param label  what to show
     * @param detail where it is, or who sent it; for a row, its database and table
     * @param path   the item to open; null for a person
     * @param line   where a symbol is declared
     */
    public record Suggestion(String kind, String label, String detail, String path, Integer line) {
    }

    private final SearchIndex index;

    public SuggestService(SearchIndex index) {
        this.index = index;
    }

    public List<Suggestion> suggest(String q) throws IOException {
        List<String> words = Stream.of(q.toLowerCase(Locale.ROOT).split("[\\s*?\\\\]+"))
                .filter(word -> !word.isEmpty()).toList();
        if (words.isEmpty()) {
            return List.of();
        }
        return index.search(searcher -> {
            List<Suggestion> suggestions = new ArrayList<>();
            suggestions.addAll(best(words, people(searcher, words)));
            suggestions.addAll(best(words, symbols(searcher, words)));
            suggestions.addAll(best(words, titles(searcher, words, "note", "note")));
            suggestions.addAll(best(words, titles(searcher, words, "file", "code", "document")));
            suggestions.addAll(best(words, titles(searcher, words, "row", "database")));
            // The newest emails are more useful than those with the shortest subject
            suggestions.addAll(titles(searcher, words, "email", "email").stream()
                    .distinct().limit(PER_GROUP).toList());
            return suggestions;
        });
    }

    private static List<Suggestion> people(IndexSearcher searcher, List<String> words) throws IOException {
        return find(searcher, "person", words, "email").stream()
                .map(doc -> new Suggestion("person", doc.get("person"), null, null, null))
                .distinct().toList();
    }

    private static List<Suggestion> symbols(IndexSearcher searcher, List<String> words) throws IOException {
        List<Suggestion> symbols = new ArrayList<>();
        for (Document doc : find(searcher, "symbol", words, "code")) {
            for (String symbol : doc.getValues("symbolAt")) {
                int space = symbol.indexOf(' ');
                String name = symbol.substring(space + 1);
                if (containsAll(name, words)) {
                    symbols.add(new Suggestion("symbol", name, doc.get("title"), doc.get("path"),
                            Integer.valueOf(symbol.substring(0, space))));
                }
            }
        }
        return symbols;
    }

    private static List<Suggestion> titles(IndexSearcher searcher, List<String> words, String kind,
                                           String... categories) throws IOException {
        return find(searcher, "title", words, categories).stream()
                .map(doc -> new Suggestion(kind, doc.get("title"),
                        switch (kind) {
                            case "email" -> doc.get("person");
                            case "row" -> doc.get("database") + " · " + doc.get("table");
                            default -> doc.get("path");
                        }, doc.get("path"), null))
                .toList();
    }

    /** Newest first. Every word has to be part of the field, not necessarily at the start of a word. */
    private static List<Document> find(IndexSearcher searcher, String field, List<String> words, String... categories)
            throws IOException {
        BooleanQuery.Builder query = new BooleanQuery.Builder()
                .add(new TermQuery(new Term("kind", "main")), BooleanClause.Occur.FILTER);
        BooleanQuery.Builder anyCategory = new BooleanQuery.Builder();
        for (String category : categories) {
            anyCategory.add(new TermQuery(new Term("category", category)), BooleanClause.Occur.SHOULD);
        }
        query.add(anyCategory.build(), BooleanClause.Occur.FILTER);
        if (List.of(categories).contains("database")) {
            // Others only have a number, and there can be very many of them
            query.add(new TermQuery(new Term("named", "yes")), BooleanClause.Occur.FILTER);
        }
        for (String word : words) {
            query.add(new WildcardQuery(new Term(field, "*" + word + "*")), BooleanClause.Occur.FILTER);
        }

        StoredFields storedFields = searcher.storedFields();
        List<Document> documents = new ArrayList<>();
        Sort newest = new Sort(LongField.newSortField("date", true, SortedNumericSelector.Type.MAX));
        for (ScoreDoc hit : searcher.search(query.build(), CANDIDATES, newest).scoreDocs) {
            documents.add(storedFields.document(hit.doc, Set.of("title", "path", "person", "symbolAt", "database", "table")));
        }
        return documents;
    }

    /** Names that start with what was typed come first, then the shortest. */
    private static List<Suggestion> best(List<String> words, List<Suggestion> suggestions) {
        return suggestions.stream()
                .sorted(Comparator
                        .comparing((Suggestion s) -> !s.label().toLowerCase(Locale.ROOT).startsWith(words.getFirst()))
                        .thenComparing(s -> s.label().length()))
                .limit(PER_GROUP)
                .toList();
    }

    private static boolean containsAll(String name, List<String> words) {
        String lower = name.toLowerCase(Locale.ROOT);
        return words.stream().allMatch(lower::contains);
    }
}
