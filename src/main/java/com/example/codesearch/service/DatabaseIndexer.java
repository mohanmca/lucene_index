package com.example.codesearch.service;

import com.example.codesearch.config.CodeSearchProperties;
import com.example.codesearch.config.CodeSearchProperties.Database;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.SQLException;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Keeps the rows in the index the same as those in the SQLite files, saving only the ones that changed. */
@Service
public class DatabaseIndexer {

    private static final Logger log = LoggerFactory.getLogger(DatabaseIndexer.class);
    private static final Duration PUBLISH_INTERVAL = Duration.ofSeconds(5);

    private final CodeSearchService index;
    private final List<Database> databases;
    private final int maxRows;
    /** What each file was like when it was last read completely. */
    private final Map<String, String> known = new HashMap<>();
    private volatile boolean firstTime;

    public DatabaseIndexer(CodeSearchService index, CodeSearchProperties properties) {
        this.index = index;
        this.databases = properties.sources().databases();
        this.maxRows = properties.sources().maxRowsPerTable();
        this.firstTime = !databases.isEmpty();
    }

    /** Whether databases are being read for the first time, so that searches may miss some rows. */
    boolean isIndexing() {
        return firstTime;
    }

    @Scheduled(fixedDelayString = "${codesearch.sources.database-refresh:15m}")
    public synchronized void refresh() throws IOException {
        try {
            index.keepDatabases(databases.stream().map(Database::name).toList());
            for (Database database : databases) {
                try {
                    refresh(database);
                } catch (SQLException | IOException e) {
                    // What is indexed stays, and the next time may work
                    log.warn("Database {} was not updated: {}", database.name(), e.getMessage());
                }
            }
        } finally {
            firstTime = false;
        }
    }

    private void refresh(Database database) throws SQLException, IOException {
        Path file = database.path();
        if (!Files.isRegularFile(file)) {
            log.warn("Database {} is not available at {}; keeping what is indexed from it", database.name(), file);
            known.remove(database.name());
            return;
        }
        String stamp = stamp(file) + " " + stamp(DatabaseReader.wal(file));
        if (stamp.equals(known.get(database.name()))) {
            return;
        }

        Map<String, String> indexed = index.indexedRows(database.name());
        int total = 0;
        int[] updated = {0};
        boolean complete = true;
        long[] published = {System.nanoTime()};
        try (DatabaseReader reader = new DatabaseReader(database)) {
            for (DatabaseReader.Table table : reader.tables()) {
                Set<String> found = new HashSet<>();
                try {
                    reader.read(table, maxRows, rows -> {
                        for (DatabaseRow row : rows) {
                            String path = row.path(database.name());
                            found.add(path);
                            if (!row.stamp().equals(indexed.get(path))) {
                                index.saveRow(database.name(), row);
                                updated[0]++;
                            }
                        }
                        if (System.nanoTime() - published[0] > PUBLISH_INTERVAL.toNanos()) {
                            index.publish();
                            published[0] = System.nanoTime();
                        }
                    });
                    indexed.keySet().removeAll(found);
                } catch (SQLException e) {
                    log.warn("Table {} of {} was not updated completely: {}", table.name(), database.name(), e.getMessage());
                    String path = DatabaseRow.pathOfTable(database.name(), table.name());
                    indexed.keySet().removeIf(row -> row.startsWith(path));
                    complete = false;
                }
                total += found.size();
            }
        }
        // Whatever is left was indexed before and no longer exists, or is excluded now
        index.removeRows(indexed.keySet());
        index.publish();
        if (complete) {
            known.put(database.name(), stamp);
        }
        log.info("Database {}: {} rows updated, {} removed, {} in total", database.name(), updated[0], indexed.size(), total);
    }

    private static String stamp(Path file) throws IOException {
        return Files.exists(file) ? CodeSearchService.stamp(Files.readAttributes(file, BasicFileAttributes.class)) : "";
    }
}
