package com.example.codesearch;

import com.example.codesearch.service.CodeSearchService;
import com.example.codesearch.service.NoteInfo;
import com.example.codesearch.service.NoteService;
import com.example.codesearch.service.SearchMode;
import com.example.codesearch.service.SearchRequest;
import com.example.codesearch.service.SearchResponse;
import com.example.codesearch.service.SearchResponse.Facet;
import com.example.codesearch.service.SearchResultItem;
import com.example.codesearch.service.SearchService;
import com.example.codesearch.service.SuggestService;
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
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.TEXT_PLAIN;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext // closes the index, so that Windows lets the temporary folder go
class NotesTest {

    @TempDir
    static Path temp;

    @Autowired
    NoteService notes;

    @Autowired
    SearchService searchService;

    @Autowired
    SuggestService suggestService;

    @Autowired
    CodeSearchService codeSearchService;

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void locations(DynamicPropertyRegistry registry) {
        registry.add("codesearch.index-path", () -> temp.resolve("index").toString());
        // The notes are inside an indexed folder here, and still have to be notes only
        registry.add("codesearch.sources.folders[0]", () -> temp.resolve("documents").toString());
        registry.add("codesearch.notes.folder", () -> folder().toString());
    }

    static Path folder() {
        return temp.resolve("documents").resolve("notes");
    }

    @BeforeEach
    void startWithoutNotes() throws IOException {
        if (Files.isDirectory(folder())) {
            try (Stream<Path> files = Files.walk(folder())) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    Files.delete(file);
                }
            }
        }
        notes.refresh();
    }

    private String create(String text) throws IOException {
        return notes.create(text, new NoteInfo(null, null, List.of()));
    }

    private void update(String path, String text, String was) throws IOException, NoteService.ChangedMeanwhileException {
        notes.update(path, text, was, null);
    }

    private SearchResponse ask(String q, String kind, String tag, String status) throws IOException {
        return searchService.search(SearchRequest.of(q, SearchMode.AUTO).withKind(kind).withTag(tag).withStatus(status));
    }

    private void waitForMeaning(int count) throws Exception {
        for (int i = 0; i < 300 && search("anything", SearchMode.SEMANTIC).size() < count; i++) {
            Thread.sleep(100);
        }
    }

    private List<SearchResultItem> search(String q, SearchMode mode) throws IOException {
        return searchService.search(new SearchRequest(q, "note", null, null, null, null, mode)).results();
    }

    private List<String> titles(String q) throws IOException {
        return search(q, SearchMode.KEYWORD).stream().map(SearchResultItem::title).toList();
    }

    @Test
    void aNewNoteIsAFileAndCanBeFoundAtOnce() throws IOException {
        Path file = Path.of(create("# Why we chose Lucene\r\n\r\nOffline search, without a server.\r\n"));

        assertThat(file).hasParentRaw(folder()).hasFileName(LocalDate.now() + "-why-we-chose-lucene.md");
        assertThat(Files.readString(file)).startsWith("---\ncreated: ")
                .endsWith("---\n\n# Why we chose Lucene\n\nOffline search, without a server.\n");
        SearchResultItem found = search("offline", SearchMode.KEYWORD).getFirst();
        assertThat(found.title()).isEqualTo("Why we chose Lucene");
        assertThat(found.category()).isEqualTo("note");
        assertThat(found.date()).startsWith(java.time.Instant.now().toString().substring(0, 10));
        assertThat(searchService.document(file.toString(), null).orElseThrow().content())
                .isEqualTo("# Why we chose Lucene\n\nOffline search, without a server.");
        assertThat(suggestService.suggest("chose")).singleElement()
                .satisfies(suggestion -> assertThat(suggestion.kind()).isEqualTo("note"));
    }

    @Test
    void notesAreFoundByMeaningALittleLater() throws Exception {
        create("Run mvn clean to fix a compilation error after moving classes");
        create("Buy oranges and bread");

        waitForMeaning(2);
        assertThat(search("the build is broken after refactoring", SearchMode.SEMANTIC).getFirst().title())
                .startsWith("Run mvn clean");
    }

    @Test
    void notesWithTheSameTitleGetFilesOfTheirOwn() throws IOException {
        String first = create("Idea\none");
        String second = create("Idea\ntwo");

        assertThat(second).isNotEqualTo(first);
        assertThat(titles("idea")).hasSize(2);
    }

    @Test
    void titlesCannotLeadOutOfTheFolder() throws IOException {
        assertThat(Path.of(create("../../evil\\..\\x: <\"|?*>"))).hasParentRaw(folder());
        assertThat(Path.of(create("???"))).hasFileName(LocalDate.now() + "-note.md");
        assertThat(Path.of(create("Größe 数学 " + "long ".repeat(100)))).hasParentRaw(folder());
    }

    @Test
    void changingANoteKeepsItsFileAndSettings() throws Exception {
        String path = create("Port 8080\n\nnetstat");
        String settings = Files.readString(Path.of(path)).replace("---\ncreated", "---\ntags: [windows]\ncreated");
        Files.writeString(Path.of(path), settings);

        update(path, "Port 8080\n\nGet-NetTCPConnection", "Port 8080\n\nnetstat");

        assertThat(Files.readString(Path.of(path))).startsWith("---\ntags: [windows]\ncreated: ")
                .endsWith("Get-NetTCPConnection\n");
        assertThat(titles("netstat")).isEmpty();
        assertThat(titles("NetTCPConnection")).containsExactly("Port 8080");
    }

    @Test
    void anEditDoesNotOverwriteChangesMadeElsewhere() throws IOException {
        String path = create("mine");
        Files.writeString(Path.of(path), "changed in another program");

        assertThatThrownBy(() -> update(path, "mine, longer", "mine"))
                .isInstanceOf(NoteService.ChangedMeanwhileException.class);
        assertThat(Files.readString(Path.of(path))).isEqualTo("changed in another program");
    }

    @Test
    void deletedNotesGoToTheTrashAndAreNotFound() throws IOException {
        String path = create("Obsolete");

        notes.delete(path);
        notes.refresh();

        assertThat(titles("obsolete")).isEmpty();
        assertThat(folder().resolve(".trash").resolve(Path.of(path).getFileName())).content().contains("Obsolete");
    }

    @Test
    void refreshFollowsOtherPrograms() throws IOException {
        Files.createDirectories(folder().resolve("sub"));
        Path file = folder().resolve("sub").resolve("other.md");
        Files.writeString(file, "---\r\ntitle: \"From elsewhere\"\r\ncreated: 2024-03-05\r\n---\r\nSome giraffe text\r\n");
        notes.refresh();
        SearchResultItem found = search("giraffe", SearchMode.KEYWORD).getFirst();
        assertThat(found.title()).isEqualTo("From elsewhere");
        assertThat(found.date()).startsWith("2024-03-0");

        Files.writeString(file, "Now about zebras");
        notes.refresh();
        assertThat(titles("giraffe")).isEmpty();
        assertThat(titles("zebras")).containsExactly("Now about zebras");

        Files.delete(file);
        notes.refresh();
        assertThat(titles("zebras")).isEmpty();
    }

    @Test
    void indexingFoldersLeavesNotesAlone() throws IOException {
        create("Unique walrus");
        Files.writeString(temp.resolve("documents").resolve("plain.md"), "walrus document");

        codeSearchService.indexFolders(List.of(temp.resolve("documents").toString()));

        assertThat(searchService.search(SearchRequest.of("walrus", SearchMode.KEYWORD)).results())
                .extracting(SearchResultItem::category).containsExactlyInAnyOrder("note", "document");
    }

    @Test
    void onlyNotesCanBeChanged() throws IOException {
        Path other = Files.writeString(temp.resolve("documents").resolve("other.md"), "not a note");
        create("a note");
        for (String path : List.of(other.toString(), folder().resolve("..").resolve("other.md").toString(), "", "x\0y")) {
            assertThatThrownBy(() -> notes.delete(path)).isInstanceOf(NoSuchFileException.class);
            assertThatThrownBy(() -> update(path, "x", "not a note")).isInstanceOf(NoSuchFileException.class);
        }
        assertThat(other).hasContent("not a note");
    }

    @Test
    void notesAreFilteredByTypeTagAndStatus() throws Exception {
        String open = notes.create("How does sleep help memory", new NoteInfo("question", null, List.of("Memory", "#sleep")));
        notes.create("How do vectors work", new NoteInfo("question", "answered", List.of("lucene")));
        notes.create("Harder levels", new NoteInfo("idea", null, List.of("memory")));
        create("Nothing special");

        assertThat(Files.readString(Path.of(open))).contains("\ntype: question\nstatus: open\ntags: [memory, sleep]\n---\n");
        assertThat(ask("", "question", null, null).results()).hasSize(2);
        assertThat(ask("", null, "#Memory", null).results()).hasSize(2);
        SearchResponse unanswered = ask("", null, null, "open");
        assertThat(unanswered.results()).singleElement().satisfies(note -> {
            assertThat(note.title()).isEqualTo("How does sleep help memory");
            assertThat(note.note()).isEqualTo(new NoteInfo("question", "open", List.of("memory", "sleep")));
        });
        assertThat(unanswered.facets().status()).containsExactlyInAnyOrder(new Facet("open", 1), new Facet("answered", 1));
        assertThat(ask("", null, null, null).facets().tag()).first().isEqualTo(new Facet("memory", 2));

        notes.update(open, "How does sleep help memory", "How does sleep help memory",
                new NoteInfo("question", "answered", List.of("memory")));
        assertThat(ask("", null, null, "open").results()).isEmpty();
        assertThat(ask("", null, "sleep", null).results()).isEmpty();
    }

    @Test
    void wordsMatchTagsToo() throws IOException {
        notes.create("Clean before building", new NoteInfo(null, null, List.of("maven")));

        assertThat(search("maven building", SearchMode.KEYWORD)).hasSize(1);
        assertThat(search("maven", SearchMode.KEYWORD)).singleElement()
                .satisfies(note -> assertThat(note.matchedIn()).containsExactly("tags"));
    }

    @Test
    void questionsAreAnsweredByWordsAndMeaning() throws Exception {
        create("Maven missing class after refactoring\n\nRunning mvn clean resolved the compilation error.");
        create("Increase the difficulty of the puzzle with recall accuracy");
        waitForMeaning(2);

        SearchResponse exact = ask("missing class", null, null, null);
        assertThat(exact.mode()).isEqualTo("keyword");
        assertThat(exact.results()).hasSize(1);

        SearchResponse question = ask("How did I fix the missing class error?", null, null, null);
        assertThat(question.mode()).isEqualTo("hybrid");
        assertThat(question.results().getFirst().title()).startsWith("Maven missing class");

        SearchResponse otherWords = ask("harder brain teasers", null, null, null);
        assertThat(otherWords.mode()).isEqualTo("hybrid");
        assertThat(otherWords.results().getFirst().title()).startsWith("Increase the difficulty");

        assertThat(searchService.search(SearchRequest.of("harder brain teasers", SearchMode.KEYWORD)).results()).isEmpty();
    }

    @Test
    void theApiKeepsTagsThatAreNotSent() throws Exception {
        String answer = mvc.perform(post("/notes").contentType(APPLICATION_JSON)
                        .content("{\"text\": \"Tagged\", \"kind\": \"idea\", \"tags\": [\"kept\"]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String path = com.jayway.jsonpath.JsonPath.read(answer, "$.path");
        mvc.perform(put("/notes").param("path", path).contentType(APPLICATION_JSON)
                .content("{\"text\": \"Tagged again\", \"was\": \"Tagged\"}")).andExpect(status().isOk());
        mvc.perform(get("/search").param("tag", "kept").param("kind", "idea"))
                .andExpect(jsonPath("$.results[0].title").value("Tagged again"))
                .andExpect(jsonPath("$.results[0].note.tags[0]").value("kept"))
                .andExpect(jsonPath("$.mode").value("keyword"));
    }

    @Test
    void theApiAnswersWithFittingStatuses() throws Exception {
        String answer = mvc.perform(post("/notes").contentType(APPLICATION_JSON).content("{\"text\": \"By request\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.path").exists())
                .andReturn().getResponse().getContentAsString();
        String path = com.jayway.jsonpath.JsonPath.read(answer, "$.path");
        mvc.perform(post("/notes").contentType(APPLICATION_JSON).content("{\"text\": \"  \"}")).andExpect(status().isBadRequest());
        mvc.perform(put("/notes").param("path", path).contentType(APPLICATION_JSON)
                .content("{\"text\": \"New\", \"was\": \"Something else\"}")).andExpect(status().isConflict());
        mvc.perform(put("/notes").param("path", path).contentType(APPLICATION_JSON)
                .content("{\"text\": \"New\", \"was\": \"By request\"}")).andExpect(status().isOk());
        mvc.perform(delete("/notes").param("path", path)).andExpect(status().isNoContent());
        mvc.perform(delete("/notes").param("path", path)).andExpect(status().isNotFound());
    }

    @Test
    void otherWebsitesAreRefused() throws Exception {
        String note = "{\"text\": \"planted\"}";
        mvc.perform(post("/notes").header("Host", "localhost").header("Origin", "https://evil.example")
                .contentType(APPLICATION_JSON).content(note)).andExpect(status().isForbidden());
        mvc.perform(post("/notes").header("Host", "localhost").header("Origin", "null")
                .contentType(APPLICATION_JSON).content(note)).andExpect(status().isForbidden());
        // What a plain form on another website can send
        mvc.perform(post("/notes").contentType(TEXT_PLAIN).content(note)).andExpect(status().isUnsupportedMediaType());
        // Another name that leads to this computer
        mvc.perform(get("/search").with(request -> {
            request.setServerName("evil.example");
            return request;
        })).andExpect(status().isForbidden());
        mvc.perform(post("/notes").header("Host", "localhost").header("Origin", "http://localhost")
                .contentType(APPLICATION_JSON).content(note)).andExpect(status().isCreated());
        assertThat(titles("planted")).hasSize(1);
    }
}
