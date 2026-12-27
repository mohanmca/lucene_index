package com.example.codesearch;

import com.example.codesearch.service.CodeSearchService;
import com.example.codesearch.service.EmailMessage;
import com.example.codesearch.service.SearchMode;
import com.example.codesearch.service.SearchRequest;
import com.example.codesearch.service.SearchResponse;
import com.example.codesearch.service.SearchResponse.Facet;
import com.example.codesearch.service.SearchResultItem;
import com.example.codesearch.service.SearchService;
import com.example.codesearch.service.SuggestService;
import com.example.codesearch.service.SuggestService.Suggestion;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext // closes the index, so that Windows lets the temporary folder go
class SearchServiceTest {

    @TempDir
    static Path temp;

    static Path repo;

    @Autowired
    CodeSearchService codeSearchService;

    @Autowired
    SearchService searchService;

    @Autowired
    SuggestService suggestService;

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void locations(DynamicPropertyRegistry registry) {
        registry.add("codesearch.index-path", () -> temp.resolve("index").toString());
        registry.add("codesearch.notes.folder", () -> temp.resolve("notes").toString());
        registry.add("codesearch.sources.folders[0]", () -> temp.resolve("repo").toString());
    }

    @BeforeAll
    static void writeRepo() throws IOException {
        repo = Files.createDirectories(temp.resolve("repo"));
        write("Mailer.java",
                "import org.apache.mail.Transport;\n\npublic class Mailer {\n    void send(String recipient, String subject) {\n"
                        + "        smtp.deliver(recipient, subject);\n    }\n}\n");
        write("Sorter.java",
                "class Sorter { int[] quicksort(int[] values) { return partition(values, 0, values.length); } }");
        write("login.py", "def authenticate(username, password):\n    return check_hash(username, password)\n");
        write("guide.md", "# Guide\n\nHow to sort a list with quicksort.\n");
        write("Empty.java", "");
        write("ignored.bin", "quicksort");
        write("node_modules/lib.js", "quicksort");
        Files.setLastModifiedTime(repo.resolve("login.py"), FileTime.from(Instant.parse("2020-05-05T12:00:00Z")));
    }

    private static void write(String name, String content) throws IOException {
        Path file = repo.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @BeforeEach
    void index() throws IOException {
        codeSearchService.indexFolders(List.of(repo.toString()));
    }

    private static SearchRequest keyword(String query) {
        return SearchRequest.of(query, SearchMode.KEYWORD);
    }

    private static SearchRequest semantic(String query) {
        return SearchRequest.of(query, SearchMode.SEMANTIC);
    }

    private List<String> titles(SearchRequest request) throws IOException {
        return searchService.search(request).results().stream().map(SearchResultItem::title).toList();
    }

    @Test
    void indexesOnlyConfiguredFiles() throws IOException {
        assertThat(titles(keyword("quicksort"))).containsExactlyInAnyOrder("Sorter.java", "guide.md");
        assertThat(titles(keyword("email"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"apache", "mail.transport", "org.apache.mail.Transport", "Transport", "trans*",
            "smtp deliver", "\"void send\"", "mailer"})
    void findsPartsOfNames(String query) throws IOException {
        assertThat(titles(keyword(query))).containsExactly("Mailer.java");
    }

    @ParameterizedTest
    @ValueSource(strings = {"foo(", "\"open", "a:b:c", "((", "+-|*", "\\", "[1 TO"})
    void oddInputIsNotAnError(String query) throws IOException {
        for (SearchMode mode : SearchMode.values()) {
            searchService.search(SearchRequest.of(query, mode));
        }
        suggestService.suggest(query);
    }

    @Test
    void everyWordHasToMatch() throws IOException {
        assertThat(titles(keyword("recipient partition"))).isEmpty();
        assertThat(titles(keyword("hash password"))).containsExactly("login.py");
    }

    @Test
    void showsWhereItMatched() throws IOException {
        SearchResultItem result = searchService.search(keyword("deliver")).results().getFirst();
        assertThat(result.matchedIn()).containsExactly("content");
        assertThat(result.snippet().line()).isEqualTo(3);
        int[] highlight = result.snippet().highlights().getFirst();
        assertThat(result.snippet().text().substring(highlight[0], highlight[1])).isEqualTo("deliver");

        assertThat(searchService.search(keyword("sorter java")).results().getFirst().matchedIn()).contains("name");
    }

    @Test
    void filtersAndCountsThem() throws IOException {
        SearchResponse all = searchService.search(keyword("quicksort"));
        assertThat(all.total()).isEqualTo(2);
        assertThat(all.facets().category()).containsExactlyInAnyOrder(new Facet("code", 1), new Facet("document", 1));

        SearchResponse code = searchService.search(keyword("quicksort").withCategory("code"));
        assertThat(code.results()).extracting(SearchResultItem::title).containsExactly("Sorter.java");
        // The other choice stays visible, while the other filters narrow down
        assertThat(code.facets().category()).hasSize(2);
        assertThat(code.facets().extension()).containsExactly(new Facet("java", 1));
    }

    @Test
    void filtersByDateAndListsNewestFirstWithoutQuery() throws IOException {
        assertThat(titles(keyword(""))).hasSize(5).last().isEqualTo("login.py");
        assertThat(titles(new SearchRequest("", null, null, null, null, LocalDate.of(2020, 6, 1), null)))
                .containsExactly("login.py");
        assertThat(titles(new SearchRequest("password", null, null, null, LocalDate.of(2020, 6, 1), null, null)))
                .isEmpty();
    }

    @Test
    void semanticSearchFindsRelatedCodeWithoutSharedWords() throws IOException {
        assertThat(titles(semantic("email a customer"))).first().isEqualTo("Mailer.java");
        assertThat(titles(semantic("verify user sign in"))).first().isEqualTo("login.py");
        assertThat(titles(semantic("verify user sign in").withExt("java")))
                .isNotEmpty().allMatch(name -> name.endsWith(".java"));
        assertThat(searchService.search(semantic("sign in")).facets().category()).extracting(Facet::count).containsOnlyNulls();
    }

    @Test
    void hybridSearchListsEachFileOnce() throws IOException {
        List<SearchResultItem> results =
                searchService.search(SearchRequest.of("quicksort", SearchMode.HYBRID)).results();
        assertThat(results).extracting(SearchResultItem::title).doesNotHaveDuplicates();
        assertThat(results.getFirst().matchedIn()).contains("content", "meaning");
    }

    @Test
    void suggestsSymbolsAndFiles() throws IOException {
        assertThat(suggestService.suggest("mail")).containsExactly(
                new Suggestion("symbol", "Mailer", "Mailer.java", repo.resolve("Mailer.java").toString(), 3),
                new Suggestion("file", "Mailer.java", repo.resolve("Mailer.java").toString(),
                        repo.resolve("Mailer.java").toString(), null));
        assertThat(suggestService.suggest("henti")).extracting(Suggestion::label).containsExactly("authenticate");
        assertThat(suggestService.suggest(" ")).isEmpty();
    }

    @Test
    void indexesOnlyChanges() throws IOException {
        write("Temp.java", "class Temp { String colour = \"purple\"; }");
        index();
        assertThat(titles(keyword("purple"))).containsExactly("Temp.java");

        write("Temp.java", "class Temp { String colour = \"turquoise\"; }");
        index();
        assertThat(titles(keyword("purple"))).isEmpty();
        assertThat(titles(keyword("turquoise"))).containsExactly("Temp.java");

        Files.delete(repo.resolve("Temp.java"));
        index();
        assertThat(titles(keyword("turquoise"))).isEmpty();
        assertThat(titles(keyword("quicksort"))).hasSize(2);
    }

    @Test
    void keepsFilesOfAFolderThatIsUnavailable() throws IOException {
        Path moved = temp.resolve("moved");
        Files.move(repo, moved);
        try {
            index();
            assertThat(titles(keyword("quicksort"))).hasSize(2);
        } finally {
            Files.move(moved, repo);
        }
    }

    @Test
    void switchingOutlookOffRemovesItsMail() throws IOException {
        codeSearchService.saveEmails(List.of(new EmailMessage(
                "X", "inbox", "m", "Secret", "Ann", "ann@example.com", "Bob", "2026-01-01T00:00:00Z", List.of(), "Text")));
        assertThat(codeSearchService.indexedEmails()).containsOnlyKeys("X");
        index();
        assertThat(codeSearchService.indexedEmails()).isEmpty();
    }

    @Test
    void answersOverHttp() throws Exception {
        mvc.perform(get("/search").param("q", "email a customer").param("mode", "semantic"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.results[0].title").value("Mailer.java"));
        mvc.perform(get("/search").param("type", "document").param("after", "2021-01-01"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/search").param("mode", "nonsense")).andExpect(status().isBadRequest());
        mvc.perform(get("/suggest").param("q", "sort"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].label").value("Sorter"));

        mvc.perform(get("/document").param("path", repo.resolve("guide.md").toString()).param("q", "quicksort"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.highlights.length()").value(1));
    }

    @Test
    void previewOnlyOpensIndexedFiles() throws Exception {
        for (Path path : List.of(repo.resolve("ignored.bin"), temp.resolve("index"), Path.of("C:/Windows/win.ini"))) {
            mvc.perform(get("/document").param("path", path.toString())).andExpect(status().isNotFound());
        }
    }

    @Test
    void luceneUsesTheJavaVectorApi() {
        assertThat(ModuleLayer.boot().findModule("jdk.incubator.vector")).isPresent();
    }
}
