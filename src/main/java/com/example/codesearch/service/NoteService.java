package com.example.codesearch.service;

import com.example.codesearch.config.CodeSearchProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Personal notes, each a Markdown file of its own. The files are what counts: they can be edited with other programs,
 * and the index follows.
 */
@Service
public class NoteService {

    private static final Logger log = LoggerFactory.getLogger(NoteService.class);
    private static final String TRASH = ".trash";
    private static final int MAX_LENGTH = 1_000_000;

    /** The file was changed by something else since the edit began. */
    public static class ChangedMeanwhileException extends Exception {
    }

    private final CodeSearchService index;
    private final Path folder;
    private final ExecutorService background = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("notes").factory());

    public NoteService(CodeSearchService index, CodeSearchProperties properties) {
        this.index = index;
        this.folder = properties.notes().path();
    }

    /** @return the path of the new note */
    public synchronized String create(String text, NoteInfo info) throws IOException {
        String body = usable(text);
        Files.createDirectories(folder);
        String name = LocalDate.now() + "-" + fileName(NoteFile.titleOf(body));
        Path file = folder.resolve(name + ".md");
        for (int i = 2; Files.exists(file); i++) {
            file = folder.resolve(name + "-" + i + ".md");
        }
        NoteFile empty = NoteFile.parse("---\ncreated: " + Instant.now().truncatedTo(ChronoUnit.SECONDS) + "\n---\n\n");
        write(file, empty.frontMatterWith(info) + body + "\n");
        return file.toString();
    }

    /**
     * @param was  the text that the edit started from
     * @param info null to leave it as it is
     */
    public synchronized void update(String path, String text, String was, NoteInfo info)
            throws IOException, ChangedMeanwhileException {
        String body = usable(text);
        Path file = existing(path);
        NoteFile current = NoteFile.parse(Files.readString(file));
        if (was == null || !current.body().equals(NoteFile.clean(was))) {
            throw new ChangedMeanwhileException();
        }
        write(file, (info == null ? current.frontMatter() : current.frontMatterWith(info)) + body + "\n");
    }

    /** Moves the note to a folder that isn't searched, so that it can still be brought back by hand. */
    public synchronized void delete(String path) throws IOException {
        Path file = existing(path);
        Path trash = Files.createDirectories(folder.resolve(TRASH));
        Path target = trash.resolve(file.getFileName());
        for (int i = 2; Files.exists(target); i++) {
            target = trash.resolve(i + "-" + file.getFileName());
        }
        Files.move(file, target);
        index.removeNotes(List.of(path));
    }

    /** Picks up notes that were added, changed or removed with other programs. */
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1M")
    public synchronized void refresh() throws IOException {
        Map<String, String> indexed = index.indexedNotes();
        if (Files.isDirectory(folder)) {
            int updated = 0;
            for (Path file : files()) {
                String known = indexed.remove(file.toString());
                try {
                    if (!stamp(attributes(file)).equals(known)) {
                        saveToIndex(file);
                        updated++;
                    }
                } catch (IOException | IllegalArgumentException e) {
                    log.warn("Could not index the note {}: {}", file, e.toString());
                }
            }
            if (updated > 0 || !indexed.isEmpty()) {
                log.info("Notes: {} updated, {} removed", updated, indexed.size());
            }
        } else {
            // Perhaps on a drive that isn't connected now, so only forget notes of another folder
            indexed.keySet().removeIf(path -> Path.of(path).startsWith(folder));
        }
        if (!indexed.isEmpty()) {
            index.removeNotes(indexed.keySet());
        }
    }

    private void write(Path file, String content) throws IOException {
        // Never leaves half a note behind
        Path draft = Files.createTempFile(folder, ".saving", null);
        try {
            Files.writeString(draft, content);
            Files.move(draft, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(draft);
        }
        saveToIndex(file);
    }

    /** Makes the note searchable by its words at once, and by its meaning a little later. */
    private void saveToIndex(Path file) throws IOException {
        saveToIndex(file, read(file), attributes(file), null);
        background.execute(() -> addMeaning(file));
    }

    private void addMeaning(Path file) {
        try {
            BasicFileAttributes attributes = attributes(file);
            NoteFile note = read(file);
            List<float[]> vectors = index.noteVectors(note.title(), note.body());
            synchronized (this) {
                // Otherwise it was changed in the meantime, and that change takes care of itself
                if (stamp(attributes).equals(stamp(attributes(file)))) {
                    saveToIndex(file, note, attributes, vectors);
                }
            }
        } catch (NoSuchFileException e) {
            // Deleted in the meantime
        } catch (IOException | RuntimeException e) {
            log.warn("The note {} can't be found by meaning yet: {}", file, e.toString());
        }
    }

    private void saveToIndex(Path file, NoteFile note, BasicFileAttributes attributes, List<float[]> vectors)
            throws IOException {
        Instant date = note.created() != null ? note.created() : attributes.lastModifiedTime().toInstant();
        index.saveNote(file, note, date, stamp(attributes), vectors);
    }

    private static NoteFile read(Path file) throws IOException {
        // Not readString, which refuses files in other encodings
        return NoteFile.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    @PreDestroy
    void close() throws InterruptedException {
        // What isn't done yet is picked up by the next start
        background.shutdownNow();
        background.awaitTermination(10, TimeUnit.SECONDS);
    }

    /** Raise the number when more is indexed about notes, so that all are read again. */
    private static String stamp(BasicFileAttributes attributes) {
        return "2:" + CodeSearchService.stamp(attributes);
    }

    private static BasicFileAttributes attributes(Path file) throws IOException {
        return Files.readAttributes(file, BasicFileAttributes.class);
    }

    /** Only notes that are really there can be changed, whatever path was sent. */
    private Path existing(String path) throws IOException {
        if (Files.isDirectory(folder)) {
            for (Path file : files()) {
                if (file.toString().equals(path)) {
                    return file;
                }
            }
        }
        throw new NoSuchFileException(path);
    }

    private List<Path> files() throws IOException {
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(folder, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                boolean hidden = !directory.equals(folder) && directory.getFileName().toString().startsWith(".");
                return hidden ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                if (attributes.isRegularFile() && name.endsWith(".md") && attributes.size() <= 4L * MAX_LENGTH) {
                    files.add(file);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                log.warn("Could not read {}: {}", file, e.toString());
                return FileVisitResult.CONTINUE;
            }
        });
        return files;
    }

    private static String usable(String text) {
        String body = text == null ? "" : NoteFile.clean(text);
        if (body.isEmpty()) {
            throw new IllegalArgumentException("The note is empty");
        }
        if (body.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("The note is too long");
        }
        return body;
    }

    private static String fileName(String title) {
        String name = title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "-");
        name = name.substring(0, Math.min(name.length(), 60)).replaceAll("^-|-$", "");
        return name.isEmpty() ? "note" : name;
    }
}
