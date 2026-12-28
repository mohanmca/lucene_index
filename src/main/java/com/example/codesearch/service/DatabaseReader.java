package com.example.codesearch.service;

import com.example.codesearch.config.CodeSearchProperties.Database;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.sqlite.SQLiteConfig;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reads the tables of one SQLite file and never changes it. Rows are read in small batches, with no lock in between,
 * so that other programs can go on writing.
 */
final class DatabaseReader implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DatabaseReader.class);

    private static final int BATCH_SIZE = 1000;
    private static final int MAX_VALUE_CHARS = 20_000;
    private static final int MAX_TITLE_CHARS = 200;
    private static final int BUSY_TIMEOUT_MS = 5000;
    private static final List<String> TITLES = List.of("name", "title", "label", "subject", "hostname", "username", "email");

    /**
     * @param columns the ones to read, without those that are excluded
     * @param keys    what tells rows apart: SQLite's own row number, or the primary key of a table without one
     * @param title   the column that names a row; null if there is none
     */
    record Table(String name, List<String> columns, List<String> keys, String title) {
    }

    interface RowConsumer {
        void accept(List<DatabaseRow> rows) throws IOException;
    }

    private final Database settings;
    private final Connection connection;

    DatabaseReader(Database settings) throws SQLException, IOException {
        this.settings = settings;
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        config.setBusyTimeout(BUSY_TIMEOUT_MS);
        connection = config.createConnection("jdbc:sqlite:" + address(settings.path()));
    }

    private static String address(Path file) throws IOException {
        if (!usesWal(file) || Files.exists(wal(file))) {
            return file.toString();
        }
        // Nobody has this file open. SQLite would leave two new files beside it, or fail where it may not write,
        // unless it is told that nothing is going to change
        String path = file.toString().replace('\\', '/').replace("%", "%25").replace("?", "%3f").replace("#", "%23");
        return "file://" + (path.startsWith("/") ? "" : "/") + path + "?immutable=1";
    }

    /** Where SQLite keeps recent changes in WAL mode. */
    static Path wal(Path file) {
        return file.resolveSibling(file.getFileName() + "-wal");
    }

    private static boolean usesWal(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] header = in.readNBytes(20);
            return header.length == 20 && header[19] == 2;
        }
    }

    /** The tables to search. Views, virtual tables and the ones that SQLite keeps for itself are left out. */
    List<Table> tables() throws SQLException {
        Set<String> unknown = Stream.concat(settings.exclude().stream(), settings.titles().stream())
                .map(DatabaseReader::lower).collect(Collectors.toCollection(HashSet::new));
        List<Table> tables = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet found = statement.executeQuery("SELECT name, wr FROM pragma_table_list "
                     + "WHERE schema = 'main' AND type = 'table' AND name NOT LIKE 'sqlite\\_%' ESCAPE '\\' ORDER BY name")) {
            while (found.next()) {
                Table table = table(found.getString("name"), found.getBoolean("wr"), unknown);
                if (table != null) {
                    tables.add(table);
                }
            }
        }
        if (!unknown.isEmpty()) {
            log.warn("Database {} has no table or column {}, so check these names under exclude and titles",
                    settings.name(), unknown);
        }
        return tables;
    }

    /** @param unknown the names from the settings that weren't seen yet */
    private Table table(String name, boolean withoutRowId, Set<String> unknown) throws SQLException {
        unknown.remove(lower(name));
        List<String> all = new ArrayList<>();
        List<String> columns = new ArrayList<>();
        List<String> primaryKey = new ArrayList<>();
        String title = null;
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT name, pk FROM pragma_table_xinfo(?) WHERE hidden <> 1 ORDER BY cid")) {
            statement.setString(1, name);
            try (ResultSet found = statement.executeQuery()) {
                while (found.next()) {
                    String column = found.getString("name");
                    String fullName = name + "." + column;
                    unknown.remove(lower(fullName));
                    all.add(lower(column));
                    if (found.getInt("pk") > 0) {
                        primaryKey.add(column);
                    }
                    if (!contains(settings.exclude(), fullName)) {
                        columns.add(column);
                        title = contains(settings.titles(), fullName) ? column : title;
                    }
                }
            }
        }
        if (contains(settings.exclude(), name) || columns.isEmpty()) {
            return null;
        }
        List<String> keys;
        if (withoutRowId) {
            if (!columns.containsAll(primaryKey)) {
                log.warn("Table {} of {} is left out, because its rows can only be told apart by an excluded column",
                        name, settings.name());
                return null;
            }
            keys = primaryKey;
        } else {
            // A column can have the same name as the row number, but hardly all three of them
            keys = Stream.of("rowid", "_rowid_", "oid").filter(key -> !all.contains(key)).limit(1).toList();
            if (keys.isEmpty()) {
                log.warn("Table {} of {} is left out, because its row numbers can't be read", name, settings.name());
                return null;
            }
        }
        return new Table(name, columns, keys, title != null ? title : usualTitle(columns));
    }

    private static String usualTitle(List<String> columns) {
        for (String usual : TITLES) {
            for (String column : columns) {
                if (column.equalsIgnoreCase(usual)) {
                    return column;
                }
            }
        }
        return columns.stream().filter(column -> lower(column).endsWith("name")).findFirst().orElse(null);
    }

    /** Hands over all rows, up to the limit, in batches. */
    void read(Table table, int limit, RowConsumer consumer) throws SQLException, IOException {
        List<Object> last = null;
        int count = 0;
        while (true) {
            int size = Math.min(BATCH_SIZE, limit - count);
            if (size == 0) {
                if (!batch(table, last, 1, new ArrayList<>()).isEmpty()) {
                    log.warn("Table {} of {} has more than {} rows; the others are not searched. "
                            + "Raise codesearch.sources.max-rows-per-table for more", table.name(), settings.name(), limit);
                }
                return;
            }
            List<DatabaseRow> rows = new ArrayList<>();
            last = batch(table, last, size, rows);
            count += rows.size();
            if (!rows.isEmpty()) {
                consumer.accept(rows);
            }
            if (rows.size() < size) {
                return;
            }
        }
    }

    /** Reads the rows after the given key, and answers with the key of the last one. */
    private List<Object> batch(Table table, List<Object> after, int size, List<DatabaseRow> rows) throws SQLException {
        String keys = table.keys().stream().map(DatabaseReader::quote).collect(Collectors.joining(", "));
        // SQLite knows best how to write its values as text. Images and the like have no text
        String values = table.columns().stream().map(DatabaseReader::quote)
                .map(column -> "CASE WHEN typeof(" + column + ") <> 'blob' THEN substr(" + column + ", 1, "
                        + (MAX_VALUE_CHARS + 1) + ") END")
                .collect(Collectors.joining(", "));
        String sql = "SELECT " + keys + ", " + values + " FROM " + quote(table.name())
                + (after == null ? "" : " WHERE (" + keys + ") > (" + "?, ".repeat(after.size() - 1) + "?)")
                + " ORDER BY " + keys + " LIMIT " + size;

        List<Object> last = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; after != null && i < after.size(); i++) {
                statement.setObject(i + 1, after.get(i));
            }
            try (ResultSet found = statement.executeQuery()) {
                while (found.next()) {
                    last.clear();
                    for (int i = 0; i < table.keys().size(); i++) {
                        last.add(found.getObject(i + 1));
                    }
                    List<String> texts = new ArrayList<>();
                    for (int i = 0; i < table.columns().size(); i++) {
                        texts.add(shorten(found.getString(table.keys().size() + i + 1), MAX_VALUE_CHARS));
                    }
                    String key = last.stream().map(DatabaseReader::keyText).collect(Collectors.joining(","));
                    rows.add(DatabaseRow.of(table.name(), key, name(table, texts), table.columns(), texts));
                }
            }
        }
        return last;
    }

    /** What the row is called, or null. */
    private static String name(Table table, List<String> values) {
        String title = table.title() == null ? null : values.get(table.columns().indexOf(table.title()));
        return title == null || title.isBlank() ? null
                : shorten(title.strip().replaceAll("\\s+", " "), MAX_TITLE_CHARS);
    }

    private static String shorten(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private static String keyText(Object key) {
        return key instanceof byte[] bytes ? HexFormat.of().formatHex(bytes) : String.valueOf(key);
    }

    private static String quote(String name) {
        return '"' + name.replace("\"", "\"\"") + '"';
    }

    private static boolean contains(List<String> names, String name) {
        return names.stream().anyMatch(name::equalsIgnoreCase);
    }

    private static String lower(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
