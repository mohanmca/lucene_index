package com.example.codesearch.service;

import com.example.codesearch.config.CodeSearchProperties.Database;
import com.example.codesearch.config.CodeSearchProperties.Outlook;
import com.example.codesearch.config.CodeSearchProperties.Sources;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatabaseReaderTest {

    @TempDir
    Path folder;

    private Path create(String... sql) throws SQLException {
        Path file = folder.resolve("50% of #1.db"); // characters that mean something in an address
        try (Connection connection = connect(file)) {
            run(connection, sql);
        }
        return file;
    }

    private static Connection connect(Path file) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + file);
    }

    private static void run(Connection connection, String... sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String each : sql) {
                statement.execute(each);
            }
        }
    }

    private static Database database(Path file, String... excluded) {
        return new Database("test", file.toString(), List.of(excluded), List.of("named.code"));
    }

    private static List<DatabaseRow> read(Database database, int limit) throws SQLException, IOException {
        List<DatabaseRow> rows = new ArrayList<>();
        try (DatabaseReader reader = new DatabaseReader(database)) {
            for (DatabaseReader.Table table : reader.tables()) {
                reader.read(table, limit, rows::addAll);
            }
        }
        return rows;
    }

    private static String numbers(int count) {
        return "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < " + count + ") ";
    }

    @Test
    void readsValuesOfAllKinds() throws Exception {
        Path file = create("CREATE TABLE \"Order \"\"Details\"\"\" (id INTEGER PRIMARY KEY, \"unit price\" REAL, note, picture BLOB, empty TEXT)",
                "INSERT INTO \"Order \"\"Details\"\"\" VALUES (7, 1.5, 'Zoë\nsecond line', x'00ff', NULL)");

        DatabaseRow row = read(database(file), 10).getFirst();

        assertThat(row.table()).isEqualTo("Order \"Details\"");
        assertThat(row.title()).isEqualTo("Order \"Details\" 7");
        assertThat(row.content()).isEqualTo("id: 7\nunit price: 1.5\nnote: Zoë\nsecond line");
        assertThat(row.columns().stream().map(c -> row.content().substring(c[0], c[1]))).containsExactly("id", "unit price", "note");
        assertThat(row.columns().stream().map(c -> row.content().substring(c[1] + 2, c[2]))).containsExactly("7", "1.5", "Zoë\nsecond line");
        assertThat(row.path("x")).isEqualTo("db:x/Order+%22Details%22/7");
    }

    @Test
    void findsAColumnThatNamesTheRow() throws Exception {
        Path file = create("CREATE TABLE a (id INTEGER PRIMARY KEY, first_name, Name)", "INSERT INTO a VALUES (1, 'x', ' The   name ')",
                "CREATE TABLE b (id INTEGER PRIMARY KEY, city_name)", "INSERT INTO b VALUES (1, 'Oslo'), (2, NULL)",
                "CREATE TABLE named (name, code)", "INSERT INTO named VALUES ('x', 'chosen')");

        assertThat(read(database(file), 10)).extracting(DatabaseRow::title).containsExactly("The name", "Oslo", "b 2", "chosen");
    }

    @Test
    void readsEveryRowOnceInBatches() throws Exception {
        Path file = create("CREATE TABLE numbered (value)", numbers(2500) + "INSERT INTO numbered SELECT i FROM n",
                "CREATE TABLE keyed (a TEXT, b INTEGER, PRIMARY KEY (a, b)) WITHOUT ROWID",
                numbers(2500) + "INSERT INTO keyed SELECT 'k' || (i % 3), i FROM n");

        List<DatabaseRow> rows = read(database(file), 100_000);
        assertThat(rows).hasSize(5000);
        assertThat(rows.stream().map(row -> row.path("x")).distinct()).hasSize(5000);
        assertThat(read(database(file), 1200)).hasSize(2400);
    }

    @Test
    void leavesOutWhatIsExcludedAndWhatIsNoTable() throws Exception {
        Path file = create("CREATE TABLE users (id INTEGER PRIMARY KEY, name, Password_Hash)", "INSERT INTO users VALUES (1, 'ann', 'secret')",
                "CREATE TABLE audit_log (x)", "INSERT INTO audit_log VALUES ('secret')",
                "CREATE TABLE people (ssn TEXT PRIMARY KEY, name) WITHOUT ROWID", "INSERT INTO people VALUES ('secret', 'bob')",
                "CREATE TABLE cards (number TEXT PRIMARY KEY, name)", "INSERT INTO cards VALUES ('secret', 'cy')",
                "CREATE VIEW everything AS SELECT * FROM users", "CREATE VIRTUAL TABLE words USING fts5(x)",
                "INSERT INTO words VALUES ('secret')");

        List<DatabaseRow> rows = read(database(file, "users.password_hash", "Audit_Log", "people.ssn", "cards.number"), 10);

        assertThat(rows).extracting(DatabaseRow::title).containsExactly("cy", "ann");
        assertThat(rows.toString() + rows.stream().map(row -> row.path("x")).toList()).doesNotContain("secret");
    }

    @Test
    void neverChangesAnything() throws Exception {
        for (String mode : List.of("DELETE", "WAL")) {
            Path file = create("DROP TABLE IF EXISTS t", "PRAGMA journal_mode = " + mode, "CREATE TABLE t (x)", "INSERT INTO t VALUES (1)");
            byte[] before = Files.readAllBytes(file);

            assertThat(read(database(file), 10)).hasSize(1);

            assertThat(Files.readAllBytes(file)).isEqualTo(before);
            try (Stream<Path> files = Files.list(folder)) {
                assertThat(files).as(mode).containsExactly(file);
            }
        }
    }

    @Test
    void readsRecentChangesOfAProgramThatHasTheFileOpen() throws Exception {
        Path file = create("PRAGMA journal_mode = WAL", "CREATE TABLE t (x)");
        try (Connection other = connect(file)) {
            run(other, "INSERT INTO t VALUES ('new')");
            assertThat(DatabaseReader.wal(file)).isNotEmptyFile();
            assertThat(read(database(file), 10)).hasSize(1);
        }
    }

    @Test
    void otherProgramsCanWriteBetweenBatches() throws Exception {
        Path file = create("CREATE TABLE t (x)", numbers(1500) + "INSERT INTO t SELECT i FROM n");
        try (Connection other = connect(file); DatabaseReader reader = new DatabaseReader(database(file))) {
            run(other, "PRAGMA busy_timeout = 0");
            reader.read(reader.tables().getFirst(), 10_000, rows -> {
                try {
                    run(other, "UPDATE t SET x = 0 WHERE rowid = 1");
                } catch (SQLException e) {
                    throw new IOException(e);
                }
            });
        }
    }

    @Test
    void refusesOtherFiles() throws Exception {
        Path file = Files.writeString(folder.resolve("other.db"), "This is not a database at all. ".repeat(100));
        assertThatThrownBy(() -> read(database(file), 10)).isInstanceOf(SQLException.class);
    }

    @Test
    void settingsHaveToMakeSense() {
        Database one = new Database("one", "one.db", List.of(), List.of());
        assertThatThrownBy(() -> new Sources(List.of(), List.of(), DataSize.ofMegabytes(1),
                new Outlook(false, List.of(), Duration.ofDays(1), Duration.ofDays(1)), List.of(one, one), Duration.ofDays(1), 1))
                .hasMessageContaining("Two databases have the name 'one'");
        assertThatThrownBy(() -> new Database("My db", "x.db", List.of(), List.of())).hasMessageContaining("My db");
        assertThatThrownBy(() -> new Database("x", null, List.of(), List.of())).hasMessageContaining("no file");
    }
}
