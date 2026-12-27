package com.example.codesearch;

import com.example.codesearch.service.CodeSearchService;
import com.example.codesearch.service.EmailMessage;
import com.example.codesearch.service.OutlookIndexer;
import com.example.codesearch.service.OutlookReader;
import com.example.codesearch.service.SearchMode;
import com.example.codesearch.service.SearchRequest;
import com.example.codesearch.service.SearchResponse;
import com.example.codesearch.service.SearchResultItem;
import com.example.codesearch.service.SearchService;
import com.example.codesearch.service.SuggestService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the real PowerShell script against a made-up mailbox. */
@SpringBootTest
@DirtiesContext // closes the index, so that Windows lets the temporary folder go
@EnabledOnOs(OS.WINDOWS)
class OutlookSearchTest {

    private static final String RECENT = Instant.now().minus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
    private static final String TOO_OLD = Instant.now().minus(800, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
    private static final List<String> FETCHED = new ArrayList<>();

    @TempDir
    static Path temp;

    @Autowired
    OutlookIndexer indexer;

    @Autowired
    OutlookReader reader;

    @Autowired
    CodeSearchService codeSearchService;

    @Autowired
    SearchService searchService;

    @Autowired
    SuggestService suggestService;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("codesearch.index-path", () -> temp.resolve("index").toString());
        registry.add("codesearch.notes.folder", () -> temp.resolve("notes").toString());
        registry.add("codesearch.sources.folders[0]", () -> temp.resolve("repo").toString());
        registry.add("codesearch.sources.outlook.enabled", () -> "true");
        registry.add("codesearch.sources.outlook.refresh", () -> "1h");
    }

    @TestConfiguration
    static class MockOutlook {
        @Bean
        @Primary
        OutlookReader mockOutlookReader(JsonMapper json) {
            return new OutlookReader(json) {
                @Override
                protected Path prepareScript(Path folder) throws IOException {
                    super.prepareScript(folder);
                    Files.copy(temp.resolve("mailbox.json"), folder.resolve("mailbox.json"));
                    Path mock = folder.resolve("mock-outlook.ps1");
                    try (InputStream source = OutlookSearchTest.class.getResourceAsStream("/mock-outlook.ps1")) {
                        Files.copy(source, mock);
                    }
                    return mock;
                }

                @Override
                public List<EmailMessage> fetch(List<Entry> wanted) throws IOException {
                    wanted.forEach(entry -> FETCHED.add(entry.id()));
                    return super.fetch(wanted);
                }
            };
        }
    }

    @BeforeAll
    static void writeRepo() throws IOException {
        Path repo = Files.createDirectories(temp.resolve("repo"));
        Files.writeString(repo.resolve("Invoice.java"), "class Invoice { int total; }");
        writeMailbox(Map.of());
    }

    @BeforeEach
    void startWithTwoMessages() throws IOException {
        writeMailbox(Map.of("inbox", List.of(invoice("v1")), "sent", List.of(lunch())));
        indexer.refresh();
        FETCHED.clear();
    }

    private static void writeMailbox(Map<String, Object> mailbox) throws IOException {
        Files.writeString(temp.resolve("mailbox.json"), new JsonMapper().writeValueAsString(mailbox));
    }

    private static Map<String, Object> message(String id, String subject, String body, String received, int version) {
        return Map.of("id", id, "class", "IPM.Note", "subject", subject, "body", body, "received", received,
                "modified", Instant.parse(received).plusSeconds(version).toString(),
                "sender", "Zoë Müller", "address", "zoe@example.com", "to", "Sam", "attachments", List.of("scan.pdf"));
    }

    private static Map<String, Object> invoice(String version) {
        return message("A1", "Invoice 4711", "The invoice total is 99 €. Marker" + version, RECENT, version.hashCode() % 100);
    }

    private static Map<String, Object> lunch() {
        return message("B2", "Thursday", "Shall we grab some food at noon?", RECENT, 0);
    }

    private List<SearchResultItem> mail(String query, SearchMode mode) throws IOException {
        return searchService.search(SearchRequest.of(query, mode).withCategory("email")).results();
    }

    private List<String> subjects(String query, SearchMode mode) throws IOException {
        return mail(query, mode).stream().map(SearchResultItem::title).toList();
    }

    @Test
    void findsMailFromInboxAndSentItemsByDefault() throws IOException {
        assertThat(subjects("invoice", SearchMode.KEYWORD)).containsExactly("Invoice 4711");
        assertThat(subjects("noon", SearchMode.KEYWORD)).containsExactly("Thursday");
        assertThat(subjects("scan.pdf", SearchMode.KEYWORD)).hasSize(2);

        SearchResultItem email = mail("invoice", SearchMode.KEYWORD).getFirst();
        assertThat(email.person()).isEqualTo("Zoë Müller <zoe@example.com>");
        assertThat(email.snippet().text()).contains("99 €");
        assertThat(email.date()).isEqualTo(RECENT);
        assertThat(mail("thursday", SearchMode.KEYWORD).getFirst().snippet().text()).startsWith("Shall we grab");
        assertThat(email.folder()).isEqualTo("inbox");
        assertThat(email.attachments()).containsExactly("scan.pdf");
    }

    @Test
    void filtersBySenderAndSuggestsPeople() throws IOException {
        SearchRequest all = SearchRequest.of("", SearchMode.KEYWORD);
        assertThat(searchService.search(all.withFrom("müller")).results()).hasSize(2);
        assertThat(searchService.search(all.withFrom("Zoë Müller <zoe@example.com>")).results()).hasSize(2);
        assertThat(searchService.search(all.withFrom("alex")).results()).isEmpty();
        assertThat(searchService.search(all).facets().person())
                .containsExactly(new SearchResponse.Facet("Zoë Müller <zoe@example.com>", 2));

        assertThat(suggestService.suggest("mül")).extracting(SuggestService.Suggestion::kind).containsExactly("person");
        assertThat(suggestService.suggest("invo")).extracting(SuggestService.Suggestion::kind)
                .containsExactly("symbol", "file", "email");
    }

    @Test
    void findsMailByMeaning() throws IOException {
        assertThat(subjects("lunch plans", SearchMode.SEMANTIC)).first().isEqualTo("Thursday");
    }

    @Test
    void searchesMailAndCodeTogether() throws IOException {
        assertThat(searchService.search(SearchRequest.of("invoice", SearchMode.KEYWORD)).results())
                .extracting(SearchResultItem::title)
                .containsExactlyInAnyOrder("Invoice.java", "Invoice 4711");
    }

    @Test
    void readsOnlyWhatChanged() throws IOException {
        indexer.refresh();
        assertThat(FETCHED).isEmpty();

        writeMailbox(Map.of("inbox", List.of(invoice("v2")), "sent", List.of(lunch())));
        indexer.refresh();
        assertThat(FETCHED).containsExactly("A1");
        assertThat(subjects("markerv2", SearchMode.KEYWORD)).hasSize(1);
        assertThat(subjects("markerv1", SearchMode.KEYWORD)).isEmpty();
    }

    @Test
    void removesDeletedMail() throws IOException {
        writeMailbox(Map.of("sent", List.of(lunch())));
        indexer.refresh();
        assertThat(codeSearchService.indexedEmails()).containsOnlyKeys("B2");
        assertThat(subjects("invoice", SearchMode.SEMANTIC)).containsExactly("Thursday");
    }

    @Test
    void ignoresOldMailAndMeetingRequests() throws IOException {
        Map<String, Object> meeting = new java.util.HashMap<>(message("C3", "Meeting", "x", RECENT, 0));
        meeting.put("class", "IPM.Schedule.Meeting.Request");
        writeMailbox(Map.of("inbox", List.of(meeting, message("D4", "Ancient", "x", TOO_OLD, 0)), "sent", List.of(lunch())));
        indexer.refresh();
        assertThat(codeSearchService.indexedEmails()).containsOnlyKeys("B2");
    }

    @Test
    void keepsMailWhenOutlookOrAFolderIsUnavailable() throws IOException {
        writeMailbox(Map.of("outlookFails", true));
        indexer.refresh();
        assertThat(codeSearchService.indexedEmails()).containsOnlyKeys("A1", "B2");

        writeMailbox(Map.of("inboxFails", true, "sent", List.of()));
        indexer.refresh();
        assertThat(codeSearchService.indexedEmails()).containsOnlyKeys("A1");
    }

    @Test
    void keepsMailWhenFoldersAreIndexedAgain() throws IOException {
        codeSearchService.indexFolders(List.of(temp.resolve("repo").toString()));
        assertThat(codeSearchService.indexedEmails()).containsOnlyKeys("A1", "B2");
    }

    @Test
    void readsSubfoldersAndReportsUnknownOnes() throws IOException {
        writeMailbox(Map.of("projects", List.of(message("P1", "Plan", "x", RECENT, 0))));
        OutlookReader.Listing listing =
                reader.list(List.of("Inbox/Projects", "sent-items", "Nowhere"), Duration.ofDays(30));
        assertThat(listing.entries()).containsOnlyKeys("P1");
        assertThat(listing.failedFolders()).containsOnlyKeys("Nowhere");
    }
}
