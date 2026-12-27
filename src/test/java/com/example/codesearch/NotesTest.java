package com.example.codesearch;

import com.example.codesearch.service.CodeSearchService;
import com.example.codesearch.service.NoteService;
import com.example.codesearch.service.SearchMode;
import com.example.codesearch.service.SearchRequest;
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

    private List<SearchResultItem> search(String q, SearchMode mode) throws IOException {
        return searchService.search(new SearchRequest(q, "note", null, null, null, null, mode)).results();
    }

    private List<String> titles(String q) throws IOException {
        return search(q, SearchMode.KEYWORD).stream().map(SearchResultItem::title).toList();
    }

    @Test
    void aNewNoteIsAFileAndCanBeFoundAtOnce() throws IOException {
        Path file = Path.of(notes.create("# Why we chose Lucene\r\n\r\nOffline search, without a server.\r\n"));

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
    void notesAreFoundByMeaning() throws IOException {
        notes.create("Run mvn clean to fix a compilation error after moving classes");
        notes.create("Buy oranges and bread");

        assertThat(search("the build is broken after refactoring", SearchMode.SEMANTIC).getFirst().title())
                .startsWith("Run mvn clean");
    }

    @Test
    void notesWithTheSameTitleGetFilesOfTheirOwn() throws IOException {
        String first = notes.create("Idea\none");
        String second = notes.create("Idea\ntwo");

        assertThat(second).isNotEqualTo(first);
        assertThat(titles("idea")).hasSize(2);
    }

    @Test
    void titlesCannotLeadOutOfTheFolder() throws IOException {
        assertThat(Path.of(notes.create("../../evil\\..\\x: <\"|?*>"))).hasParentRaw(folder());
        assertThat(Path.of(notes.create("???"))).hasFileName(LocalDate.now() + "-note.md");
        assertThat(Path.of(notes.create("Größe 数学 " + "long ".repeat(100)))).hasParentRaw(folder());
    }

    @Test
    void changingANoteKeepsItsFileAndSettings() throws Exception {
        String path = notes.create("Port 8080\n\nnetstat");
        String settings = Files.readString(Path.of(path)).replace("---\ncreated", "---\ntags: [windows]\ncreated");
        Files.writeString(Path.of(path), settings);

        notes.update(path, "Port 8080\n\nGet-NetTCPConnection", "Port 8080\n\nnetstat");

        assertThat(Files.readString(Path.of(path))).startsWith("---\ntags: [windows]\ncreated: ")
                .endsWith("Get-NetTCPConnection\n");
        assertThat(titles("netstat")).isEmpty();
        assertThat(titles("NetTCPConnection")).containsExactly("Port 8080");
    }

    @Test
    void anEditDoesNotOverwriteChangesMadeElsewhere() throws IOException {
        String path = notes.create("mine");
        Files.writeString(Path.of(path), "changed in another program");

        assertThatThrownBy(() -> notes.update(path, "mine, longer", "mine"))
                .isInstanceOf(NoteService.ChangedMeanwhileException.class);
        assertThat(Files.readString(Path.of(path))).isEqualTo("changed in another program");
    }

    @Test
    void deletedNotesGoToTheTrashAndAreNotFound() throws IOException {
        String path = notes.create("Obsolete");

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
        notes.create("Unique walrus");
        Files.writeString(temp.resolve("documents").resolve("plain.md"), "walrus document");

        codeSearchService.indexFolders(List.of(temp.resolve("documents").toString()));

        assertThat(searchService.search(SearchRequest.of("walrus", SearchMode.KEYWORD)).results())
                .extracting(SearchResultItem::category).containsExactlyInAnyOrder("note", "document");
    }

    @Test
    void onlyNotesCanBeChanged() throws IOException {
        Path other = Files.writeString(temp.resolve("documents").resolve("other.md"), "not a note");
        notes.create("a note");
        for (String path : List.of(other.toString(), folder().resolve("..").resolve("other.md").toString(), "", "x\0y")) {
            assertThatThrownBy(() -> notes.delete(path)).isInstanceOf(NoSuchFileException.class);
            assertThatThrownBy(() -> notes.update(path, "x", "not a note")).isInstanceOf(NoSuchFileException.class);
        }
        assertThat(other).hasContent("not a note");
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
