package com.example.codesearch.service;

import com.example.codesearch.config.CodeSearchProperties;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.KnnFloatVectorField;
import org.apache.lucene.document.LongField;
import org.apache.lucene.document.SortedSetDocValuesField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.index.VectorSimilarityFunction;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.util.BytesRef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Fills the index. Each file, email, note or row becomes one "main" document for keyword search,
 * and one "chunk" document per piece of text for vector search, which rows are left out of.
 * Mail and files can be saved at the same time, so that mail needn't wait for a large folder.
 */
@Service
public class CodeSearchService {

    private static final Logger log = LoggerFactory.getLogger(CodeSearchService.class);

    static final String FOLDER = "folder";
    static final String OUTLOOK = "outlook";
    static final String NOTES = "notes";
    static final String DATABASE = "database";

    // The model reads about 512 tokens at a time, so text is embedded in overlapping chunks
    private static final int CHUNK_LINES = 30;
    private static final int CHUNK_OVERLAP = 5;
    private static final int MAX_CHUNK_CHARS = 2000;
    private static final Duration PUBLISH_INTERVAL = Duration.ofSeconds(10);
    /** Ends the stamp of a file that has no vectors yet. */
    private static final String WORDS_ONLY = " words only";
    /** Longer notes share the work with the threads that files use. */
    private static final int FEW_CHUNKS = 4;

    /** What the index knows about an email, for finding out what changed. */
    public record IndexedEmail(String id, String folder, String modified) {
    }

    record Chunk(int line, String text) {
    }

    /**
     * The searchable facts about a file, email, note or row. Person and folder are for email, note for notes, and row
     * for rows, which have no date.
     */
    private record Item(String source, String category, String path, String title, String extension,
                        Instant date, String person, String folder, NoteInfo note, RowInfo row) {
    }

    private final SearchIndex index;
    private final EmbeddingService embeddingService;
    private final CodeSearchProperties properties;
    private volatile boolean indexing;
    private volatile boolean embedding;
    private long lastPublished = System.nanoTime();

    public CodeSearchService(SearchIndex index, EmbeddingService embeddingService, CodeSearchProperties properties) {
        this.index = index;
        this.embeddingService = embeddingService;
        this.properties = properties;
    }

    /** Whether files are still being read, so that searches may miss some. */
    public boolean isIndexing() {
        return indexing;
    }

    /** Whether files are still being prepared for search by meaning. */
    public boolean isEmbedding() {
        return embedding;
    }

    /** Makes the index match the folders, reading only files that are new or changed. */
    public synchronized void indexFolders(List<String> folders) throws IOException {
        indexing = true;
        try {
            if (!properties.sources().outlook().enabled()) {
                index.writer().deleteDocuments(new Term("source", OUTLOOK));
            }

            Map<String, String> indexed = stamps(FOLDER);
            Map<Path, BasicFileAttributes> found = new LinkedHashMap<>();
            for (String folder : folders) {
                Path root = Path.of(folder).toAbsolutePath().normalize();
                if (Files.isDirectory(root)) {
                    findFiles(root, found);
                } else {
                    log.warn("Folder {} does not exist or is not available; keeping what is indexed from it", root);
                    indexed.keySet().removeIf(path -> Path.of(path).startsWith(root));
                }
            }

            // First the words, which is quick, so that searching works almost at once
            Map<Path, BasicFileAttributes> withoutVectors = new LinkedHashMap<>();
            int updated = 0;
            for (Map.Entry<Path, BasicFileAttributes> file : found.entrySet()) {
                String stamp = stamp(file.getValue());
                String known = indexed.remove(file.getKey().toString());
                if (stamp.equals(known)) {
                    continue;
                }
                withoutVectors.put(file.getKey(), file.getValue());
                if (!(stamp + WORDS_ONLY).equals(known)) {
                    saveFile(file.getKey(), file.getValue(), false);
                    updated++;
                    publishNowAndThen();
                }
            }
            // Whatever is left was indexed before and no longer exists
            for (String path : indexed.keySet()) {
                delete(FOLDER, path);
            }
            index.publish();
            log.info("Files: {} updated, {} removed, {} in total", updated, indexed.size(), found.size());
            indexing = false;

            // Then the meaning, which takes far longer. Small files first: large ones are mostly data
            if (!withoutVectors.isEmpty()) {
                embedding = true;
                log.info("Preparing {} files for search by meaning; this continues in the background",
                        withoutVectors.size());
                List<Map.Entry<Path, BasicFileAttributes>> bySize = withoutVectors.entrySet().stream()
                        .sorted(Comparator.comparingLong(file -> file.getValue().size())).toList();
                int done = 0;
                for (Map.Entry<Path, BasicFileAttributes> file : bySize) {
                    saveFile(file.getKey(), file.getValue(), true);
                    done++;
                    if (publishNowAndThen()) {
                        log.info("{} of {} files are ready for search by meaning", done, bySize.size());
                    }
                }
                index.publish();
                log.info("All files are ready for search by meaning");
            }
        } finally {
            indexing = false;
            embedding = false;
        }
    }

    /** Lets results appear while there is more to do, and an interrupted run carry on where it was. */
    private boolean publishNowAndThen() throws IOException {
        if (System.nanoTime() - lastPublished < PUBLISH_INTERVAL.toNanos()) {
            return false;
        }
        index.publish();
        lastPublished = System.nanoTime();
        return true;
    }

    static String stamp(BasicFileAttributes attributes) {
        return attributes.lastModifiedTime().toMillis() + "-" + attributes.size();
    }

    private void findFiles(Path root, Map<Path, BasicFileAttributes> found) throws IOException {
        List<String> excluded = properties.sources().exclude();
        long maxSize = properties.sources().maxFileSize().toBytes();
        Path notes = properties.notes().path();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) {
                boolean skip = folder.equals(notes) // NoteService takes care of these
                        || !folder.equals(root) && excluded.contains(folder.getFileName().toString());
                return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (attributes.isRegularFile() && attributes.size() <= maxSize && category(file) != null) {
                    found.put(file, attributes);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                log.warn("Could not read {}: {}", file, e.toString());
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void saveFile(Path file, BasicFileAttributes attributes, boolean withVectors) throws IOException {
        String content;
        try {
            content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Could not read {}: {}", file, e.toString());
            return;
        }
        Item item = new Item(FOLDER, category(file), file.toString(), file.getFileName().toString(),
                extension(file), attributes.lastModifiedTime().toInstant(), null, null, null, null);

        Document main = mainDocument(item, content);
        main.add(new StoredField("stamp", withVectors ? stamp(attributes) : stamp(attributes) + WORDS_ONLY));
        if (item.category().equals("code")) {
            for (SymbolExtractor.Symbol symbol : SymbolExtractor.extract(content)) {
                main.add(new TextField("symbol", symbol.name(), Field.Store.NO));
                main.add(new StoredField("symbolAt", symbol.line() + " " + symbol.name()));
            }
        }
        try {
            save(item, main, content, withVectors ? embeddingService::embedAll : null);
        } catch (IllegalArgumentException e) {
            log.warn("Could not index {}: {}", file, e.toString()); // text that Lucene refuses
        }
    }

    /** The path of every indexed file of a source, with what it was like when it was indexed. */
    private Map<String, String> stamps(String source) throws IOException {
        Map<String, String> files = new HashMap<>();
        for (Document doc : mainDocuments(new TermQuery(new Term("source", source)))) {
            files.put(doc.get("path"), doc.get("stamp"));
        }
        return files;
    }

    private void delete(String source, String path) throws IOException {
        index.writer().deleteDocuments(new BooleanQuery.Builder()
                .add(new TermQuery(new Term("path", path)), BooleanClause.Occur.FILTER)
                .add(new TermQuery(new Term("source", source)), BooleanClause.Occur.FILTER)
                .build());
    }

    Map<String, String> indexedNotes() throws IOException {
        return stamps(NOTES);
    }

    /** The vectors for search by meaning. Making them can take seconds when the computer is busy. */
    List<float[]> noteVectors(String title, String body) {
        List<String> texts = texts(title, chunk(body));
        return texts.size() <= FEW_CHUNKS ? embeddingService.embedNow(texts) : embeddingService.embedAll(texts);
    }

    /** @param vectors from noteVectors; null to make the note searchable by its words only for now */
    void saveNote(Path file, NoteFile note, Instant date, String stamp, List<float[]> vectors)
            throws IOException {
        Item item = new Item(NOTES, "note", file.toString(), note.title(), null, date, null, null, note.info(), null);
        Document main = mainDocument(item, note.body());
        main.add(new TextField("tags", String.join(" ", note.info().tags()), Field.Store.NO));
        main.add(new StoredField("stamp", vectors == null ? stamp + WORDS_ONLY : stamp));
        save(item, main, note.body(), vectors == null ? null : texts -> vectors);
        index.publish();
    }

    void removeNotes(Collection<String> paths) throws IOException {
        for (String path : paths) {
            delete(NOTES, path);
        }
        index.publish();
    }

    /** The path of every indexed row of a database, with its stamp. */
    Map<String, String> indexedRows(String database) throws IOException {
        Map<String, String> rows = new HashMap<>();
        for (Document doc : mainDocuments(new TermQuery(new Term(DATABASE, database)))) {
            rows.put(doc.get("path"), doc.get("stamp"));
        }
        return rows;
    }

    /** Saves a row, which searches see after publish. */
    void saveRow(String database, DatabaseRow row) throws IOException {
        Item item = new Item(DATABASE, "database", row.path(database), row.title(), null, null, null, null, null,
                new RowInfo(database, row.table()));
        Document main = mainDocument(item, row.content());
        main.add(new StoredField("stamp", row.stamp()));
        if (row.named()) {
            main.add(new StringField("named", "yes", Field.Store.NO)); // worth suggesting
        }
        for (int[] column : row.columns()) {
            main.add(new StoredField("column", column[0] + " " + column[1] + " " + column[2]));
        }
        save(item, main, row.content(), null);
    }

    void removeRows(Collection<String> paths) throws IOException {
        for (String path : paths) {
            index.writer().deleteDocuments(new Term("path", path));
        }
    }

    /** Forgets the databases that are no longer in the settings. */
    void keepDatabases(Collection<String> names) throws IOException {
        BooleanQuery.Builder others = new BooleanQuery.Builder()
                .add(new TermQuery(new Term("source", DATABASE)), BooleanClause.Occur.FILTER);
        for (String name : names) {
            others.add(new TermQuery(new Term(DATABASE, name)), BooleanClause.Occur.MUST_NOT);
        }
        index.writer().deleteDocuments(others.build());
        index.publish();
    }

    void publish() throws IOException {
        index.publish();
    }

    public Map<String, IndexedEmail> indexedEmails() throws IOException {
        Map<String, IndexedEmail> emails = new HashMap<>();
        for (Document doc : mainDocuments(new TermQuery(new Term("source", OUTLOOK)))) {
            String id = doc.get("emailId");
            emails.put(id, new IndexedEmail(id, doc.get("folder"), doc.get("stamp")));
        }
        return emails;
    }

    /** All main documents that match, without their contents. */
    private List<Document> mainDocuments(Query which) throws IOException {
        Query query = new BooleanQuery.Builder()
                .add(new TermQuery(new Term("kind", "main")), BooleanClause.Occur.FILTER)
                .add(which, BooleanClause.Occur.FILTER)
                .build();
        return index.search(searcher -> {
            StoredFields storedFields = searcher.storedFields();
            List<Document> documents = new ArrayList<>();
            int limit = Math.max(1, searcher.getIndexReader().maxDoc());
            for (ScoreDoc hit : searcher.search(query, limit).scoreDocs) {
                documents.add(storedFields.document(hit.doc, Set.of("path", "stamp", "emailId", "folder")));
            }
            return documents;
        });
    }

    public void removeEmails(Collection<String> ids) throws IOException {
        for (String id : ids) {
            index.writer().deleteDocuments(new Term("path", emailPath(id)));
        }
        index.publish();
    }

    public void saveEmails(List<EmailMessage> emails) throws IOException {
        for (EmailMessage email : emails) {
            String subject = email.subject() == null || email.subject().isBlank() ? "(no subject)" : email.subject();
            String person = email.senderAddress() == null || email.senderAddress().isBlank()
                    ? email.sender() : email.sender() + " <" + email.senderAddress() + ">";
            Item item = new Item(OUTLOOK, "email", emailPath(email.id()), subject, null,
                    Instant.parse(email.received()), person, email.folder(), null, null);

            StringBuilder content = new StringBuilder()
                    .append("From: ").append(person)
                    .append("\nTo: ").append(email.recipients());
            if (!email.attachments().isEmpty()) {
                content.append("\nAttachments: ").append(String.join(", ", email.attachments()));
            }
            content.append("\n\n").append(email.body());

            Document main = mainDocument(item, content.toString());
            main.add(new StoredField("emailId", email.id()));
            main.add(new StoredField("stamp", email.modified()));
            email.attachments().forEach(name -> main.add(new StoredField("attachment", name)));
            save(item, main, content.toString(), embeddingService::embedAll);
        }
        index.publish();
    }

    private static String emailPath(String id) {
        return "outlook:" + id;
    }

    /** @param embedder turns the pieces of the content into vectors; null to leave those out for now */
    private void save(Item item, Document main, String content, Function<List<String>, List<float[]>> embedder)
            throws IOException {
        List<Document> documents = new ArrayList<>();
        documents.add(main);

        List<Chunk> chunks = embedder == null ? List.of() : chunk(content);
        List<float[]> vectors = chunks.isEmpty() ? List.of() : embedder.apply(texts(item.title(), chunks));
        for (int i = 0; i < chunks.size(); i++) {
            Document doc = baseDocument(item, "chunk");
            doc.add(new StoredField("chunk", chunks.get(i).text()));
            doc.add(new StoredField("line", chunks.get(i).line()));
            doc.add(new KnnFloatVectorField("vector", vectors.get(i), VectorSimilarityFunction.COSINE));
            documents.add(doc);
        }
        index.writer().updateDocuments(new Term("path", item.path()), documents);
    }

    private static List<String> texts(String title, List<Chunk> chunks) {
        return chunks.stream().map(chunk -> title + "\n" + chunk.text()).toList();
    }

    private static Document mainDocument(Item item, String content) {
        Document doc = baseDocument(item, "main");
        doc.add(new TextField("content", content, Field.Store.YES));
        return doc;
    }

    /** The fields that results show and filters use, for main documents and chunks alike. */
    private static Document baseDocument(Item item, String kind) {
        Document doc = new Document();
        doc.add(new StringField("kind", kind, Field.Store.NO));
        doc.add(new StringField("source", item.source(), Field.Store.NO));
        doc.add(new StringField("path", item.path(), Field.Store.YES));
        doc.add(new TextField("title", item.title(), Field.Store.YES));
        if (item.date() != null) {
            doc.add(new LongField("date", item.date().toEpochMilli(), Field.Store.YES));
        }
        addFilter(doc, "category", item.category());
        if (item.extension() != null) {
            addFilter(doc, "extension", item.extension());
        }
        if (item.person() != null) {
            doc.add(new TextField("person", item.person(), Field.Store.YES));
            doc.add(new SortedSetDocValuesField("person", bytes(item.person())));
        }
        if (item.folder() != null) {
            doc.add(new StoredField("folder", item.folder()));
        }
        if (item.note() != null) {
            if (item.note().kind() != null) {
                addFilter(doc, "noteKind", item.note().kind());
            }
            if (item.note().status() != null) {
                addFilter(doc, "noteStatus", item.note().status());
            }
            item.note().tags().forEach(tag -> addFilter(doc, "noteTag", tag));
        }
        if (item.row() != null) {
            addFilter(doc, DATABASE, item.row().database());
            addFilter(doc, "table", item.row().table());
        }
        return doc;
    }

    private static void addFilter(Document doc, String field, String value) {
        doc.add(new StringField(field, value, Field.Store.YES));
        doc.add(new SortedSetDocValuesField(field, bytes(value)));
    }

    private static BytesRef bytes(String value) {
        return new BytesRef(value.substring(0, Math.min(value.length(), 1000)));
    }

    static List<Chunk> chunk(String content) {
        // Email paragraphs and minified code can be one very long line
        List<Chunk> lines = new ArrayList<>();
        int number = 0;
        for (String line : content.split("\\R")) {
            number++;
            for (int from = 0; from == 0 || from < line.length(); from += MAX_CHUNK_CHARS) {
                lines.add(new Chunk(number, line.substring(from, Math.min(from + MAX_CHUNK_CHARS, line.length()))));
            }
        }

        List<Chunk> chunks = new ArrayList<>();
        int start = 0;
        while (start < lines.size()) {
            int end = start;
            int chars = 0;
            while (end < lines.size() && end - start < CHUNK_LINES
                    && (end == start || chars + lines.get(end).text().length() <= MAX_CHUNK_CHARS)) {
                chars += lines.get(end).text().length() + 1;
                end++;
            }
            String text = lines.subList(start, end).stream().map(Chunk::text).collect(Collectors.joining("\n"));
            if (!text.isBlank()) {
                chunks.add(new Chunk(lines.get(start).line(), text));
            }
            if (end == lines.size()) {
                break;
            }
            // Full-length chunks overlap by CHUNK_OVERLAP lines, short ones by proportionally fewer
            start = end - (end - start) * CHUNK_OVERLAP / CHUNK_LINES;
        }
        return chunks;
    }

    /** "code", "document", or null for files that aren't indexed. */
    private String category(Path file) {
        String extension = extension(file);
        if (properties.types().code().contains(extension)) {
            return "code";
        }
        return properties.types().document().contains(extension) ? "document" : null;
    }

    private static String extension(Path file) {
        String name = file.getFileName().toString();
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }
}
