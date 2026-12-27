package com.example.codesearch.service;

import com.example.codesearch.config.CodeSearchProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Keeps the mail in the index the same as the mail in Outlook, reading only messages that changed. */
@Service
@ConditionalOnProperty("codesearch.sources.outlook.enabled")
public class OutlookIndexer {

    private static final Logger log = LoggerFactory.getLogger(OutlookIndexer.class);
    private static final int BATCH_SIZE = 50;

    private final OutlookReader reader;
    private final CodeSearchService index;
    private final CodeSearchProperties.Outlook settings;

    public OutlookIndexer(OutlookReader reader, CodeSearchService index, CodeSearchProperties properties) {
        this.reader = reader;
        this.index = index;
        this.settings = properties.sources().outlook();
    }

    @Scheduled(fixedDelayString = "${codesearch.sources.outlook.refresh:15m}")
    public synchronized void refresh() {
        try {
            OutlookReader.Listing mailbox = reader.list(settings.folders(), settings.since());
            mailbox.failedFolders().forEach((folder, reason) ->
                    log.warn("Outlook folder '{}' was not updated: {}", folder, reason));

            Map<String, CodeSearchService.IndexedEmail> indexed = index.indexedEmails();
            List<String> gone = indexed.values().stream()
                    .filter(email -> !mailbox.entries().containsKey(email.id()))
                    // A folder that can't be read right now keeps its mail, unless it was taken off the list
                    .filter(email -> !mailbox.failedFolders().containsKey(email.folder()))
                    .map(CodeSearchService.IndexedEmail::id)
                    .toList();
            index.removeEmails(gone);

            List<OutlookReader.Entry> changed = mailbox.entries().values().stream()
                    .filter(entry -> {
                        CodeSearchService.IndexedEmail known = indexed.get(entry.id());
                        return known == null || !known.modified().equals(entry.modified())
                                || !known.folder().equals(entry.folder());
                    })
                    .toList();
            int updated = 0;
            for (List<OutlookReader.Entry> batch : batches(changed)) {
                List<EmailMessage> messages = reader.fetch(batch);
                index.saveEmails(messages);
                updated += messages.size();
            }
            log.info("Outlook mail: {} updated, {} removed, {} in total",
                    updated, gone.size(), mailbox.entries().size());
        } catch (IOException e) {
            log.warn("Outlook mail was not updated: {}", e.getMessage());
        }
    }

    private static List<List<OutlookReader.Entry>> batches(List<OutlookReader.Entry> entries) {
        List<List<OutlookReader.Entry>> batches = new ArrayList<>();
        for (int start = 0; start < entries.size(); start += BATCH_SIZE) {
            batches.add(entries.subList(start, Math.min(start + BATCH_SIZE, entries.size())));
        }
        return batches;
    }
}
