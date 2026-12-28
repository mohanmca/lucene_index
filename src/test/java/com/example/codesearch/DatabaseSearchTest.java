package com.example.codesearch;

import com.example.codesearch.service.DatabaseIndexer;
import com.example.codesearch.service.RowInfo;
import com.example.codesearch.service.SearchMode;
import com.example.codesearch.service.SearchRequest;
import com.example.codesearch.service.SearchResponse;
import com.example.codesearch.service.SearchResponse.Facet;
import com.example.codesearch.service.SearchResultItem;
import com.example.codesearch.service.SearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext // closes the index, so that Windows lets the temporary folder go
class DatabaseSearchTest {

    @TempDir
    static Path temp;

    @Autowired
    DatabaseIndexer indexer;

    @Autowired
    SearchService searchService;

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void locations(DynamicPropertyRegistry registry) {
        registry.add("codesearch.index-path", () -> temp.resolve("index").toString());
        registry.add("codesearch.sources.folders[0]", () -> temp.resolve("code").toString());
        registry.add("codesearch.notes.folder", () -> temp.resolve("notes").toString());
        registry.add("codesearch.sources.databases[0].name", () -> "network-db");
        registry.add("codesearch.sources.databases[0].file", () -> temp.resolve("network.db").toString());
        registry.add("codesearch.sources.databases[0].exclude[0]", () -> "users.password_hash");
        registry.add("codesearch.sources.databases[1].name", () -> "customer-db");
        registry.add("codesearch.sources.databases[1].file", () -> temp.resolve("customers.db").toString());
    }

    @BeforeEach
    void fill() throws Exception {
        run("network.db", "DROP TABLE IF EXISTS hosts", "DROP TABLE IF EXISTS users", "DROP TABLE IF EXISTS extra",
                "CREATE TABLE hosts (id INTEGER PRIMARY KEY, hostname, ip_address, notes)",
                "INSERT INTO hosts VALUES (1, 'core-router-01', '10.0.0.5', 'Replaced after the power failure')",
                "INSERT INTO hosts VALUES (2, 'edge-switch-07', '10.0.0.55', NULL)",
                "CREATE TABLE users (id INTEGER PRIMARY KEY, name, password_hash)", "INSERT INTO users VALUES (1, 'ann', 'c0ffee')");
        run("customers.db", "DROP TABLE IF EXISTS customers", "CREATE TABLE customers (id INTEGER PRIMARY KEY, name, city)",
                "INSERT INTO customers VALUES (1, 'Router Repairs Ltd', 'Oslo'), (2, NULL, 'Bergen')");
        indexer.refresh();
    }

    private static void run(String file, String... sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + temp.resolve(file));
             Statement statement = connection.createStatement()) {
            for (String each : sql) {
                statement.execute(each);
            }
        }
    }

    private SearchResponse search(String q, String database, String table) throws IOException {
        return searchService.search(SearchRequest.of(q, SearchMode.AUTO).withDatabase(database).withTable(table));
    }

    private List<String> titles(String q) throws IOException {
        return search(q, null, null).results().stream().map(SearchResultItem::title).toList();
    }

    @Test
    void rowsAreFoundByTheirValuesAndColumnNames() throws IOException {
        assertThat(titles("power failure")).containsExactly("core-router-01");
        assertThat(titles("router")).containsExactlyInAnyOrder("core-router-01", "Router Repairs Ltd");
        assertThat(titles("10.0.0.5")).containsExactly("core-router-01");
        assertThat(titles("city")).containsExactlyInAnyOrder("Router Repairs Ltd", "customers 2");
        assertThat(search("switch", null, null).results()).singleElement().satisfies(row -> {
            assertThat(row.row()).isEqualTo(new RowInfo("network-db", "hosts"));
            assertThat(row.category()).isEqualTo("database");
            assertThat(row.date()).isNull();
        });
    }

    @Test
    void databasesAndTablesAreFilters() throws IOException {
        SearchResponse network = search("", "network-db", null);
        assertThat(network.results()).hasSize(3);
        assertThat(network.facets().table()).containsExactlyInAnyOrder(new Facet("hosts", 2), new Facet("users", 1));
        assertThat(network.facets().database()).containsExactlyInAnyOrder(new Facet("network-db", 3), new Facet("customer-db", 2));
        assertThat(search("", "network-db", "users").results()).extracting(SearchResultItem::title).containsExactly("ann");
        assertThat(search("router", "customer-db", null).results()).hasSize(1);
        // Rows have no date
        assertThat(searchService.search(new SearchRequest("router", null, null, null, LocalDate.of(2000, 1, 1), null, null)).results()).isEmpty();
    }

    @Test
    void questionsAreAnsweredFromRowsByTheirWords() throws IOException {
        assertThat(search("which router had a power failure?", null, null).results())
                .extracting(SearchResultItem::title).containsExactly("core-router-01");
    }

    @Test
    void changesAreFollowed() throws Exception {
        run("network.db", "UPDATE hosts SET notes = 'Moved to the basement' WHERE id = 1", "DELETE FROM hosts WHERE id = 2",
                "DROP TABLE users", "CREATE TABLE extra (name)", "INSERT INTO extra VALUES ('spare part')");
        indexer.refresh();

        assertThat(titles("basement")).containsExactly("core-router-01");
        assertThat(titles("failure")).isEmpty();
        assertThat(search("", "network-db", null).results()).extracting(SearchResultItem::title)
                .containsExactlyInAnyOrder("core-router-01", "spare part");
    }

    @Test
    void rowsStayWhileTheirFileIsAwayOrLocked() throws Exception {
        Path file = temp.resolve("network.db");
        Files.move(file, temp.resolve("away.db"));
        try {
            indexer.refresh();
            assertThat(titles("failure")).hasSize(1);
        } finally {
            Files.move(temp.resolve("away.db"), file);
        }

        run("network.db", "INSERT INTO users VALUES (2, 'bob', '')");
        try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + file); Statement statement = other.createStatement()) {
            statement.execute("BEGIN EXCLUSIVE");
            indexer.refresh();
            assertThat(titles("failure")).hasSize(1);
            assertThat(titles("bob")).isEmpty();
        }
        indexer.refresh();
        assertThat(titles("bob")).hasSize(1);
    }

    @Test
    void theApiAnswers() throws Exception {
        mvc.perform(get("/databases")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", contains("network-db", "customer-db")))
                .andExpect(jsonPath("$[0].tables", contains("hosts", "users")));
        mvc.perform(get("/search").param("db", "network-db").param("table", "hosts"))
                .andExpect(jsonPath("$.results", hasSize(2)));
        mvc.perform(get("/document").param("path", "db:network-db/users/1").param("q", "ann"))
                .andExpect(jsonPath("$.content").value("id: 1\nname: ann"))
                .andExpect(jsonPath("$.columns[1]", contains(6, 10, 15)))
                .andExpect(jsonPath("$.highlights", hasSize(1)));
        mvc.perform(get("/suggest").param("q", "rout"))
                .andExpect(jsonPath("$[?(@.kind == 'row')].detail", hasSize(2)));
        // A row without a name is only a number
        mvc.perform(get("/suggest").param("q", "customers")).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/search").param("q", "c0ffee").param("mode", "keyword")).andExpect(jsonPath("$.total").value(0));
    }
}
