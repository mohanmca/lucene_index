package com.example.codesearch.service;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Reads mail by running scripts/outlook-classic.ps1, which talks to classic Outlook. */
@Component
public class OutlookReader {

    // Outlook can stop and wait for someone to answer a security warning
    private static final long TIMEOUT_MINUTES = 30;

    /** A message in the mailbox, without its contents. */
    public record Entry(String id, String store, String folder, String modified) {
    }

    /** @param failedFolders folders that couldn't be read, with the reason */
    public record Listing(Map<String, Entry> entries, Map<String, String> failedFolders) {
    }

    /** One line of script output; each kind fills in only some of these. */
    record Line(String kind, String id, String store, String folder, String modified, String message,
                String subject, String sender, String senderAddress, String recipients, String received,
                List<String> attachments, String body) {
    }

    private final JsonMapper json;

    public OutlookReader(JsonMapper json) {
        this.json = json;
    }

    public Listing list(List<String> folders, Duration since) throws IOException {
        Map<String, Entry> entries = new LinkedHashMap<>();
        Map<String, String> failedFolders = new LinkedHashMap<>();
        List<String> arguments = List.of(
                "-Mode", "list", "-Folders", String.join(";", folders), "-SinceDays", String.valueOf(since.toDays()));

        for (Line line : run(arguments, "")) {
            switch (line.kind()) {
                case "entry" -> entries.put(line.id(),
                        new Entry(line.id(), line.store(), line.folder(), line.modified()));
                case "folder-error" -> failedFolders.put(line.folder(), line.message());
                default -> { }
            }
        }
        return new Listing(entries, failedFolders);
    }

    /** Messages that can't be read, for example because they were just deleted, are left out. */
    public List<EmailMessage> fetch(List<Entry> wanted) throws IOException {
        Map<String, Entry> byId = new LinkedHashMap<>();
        StringBuilder input = new StringBuilder();
        for (Entry entry : wanted) {
            byId.put(entry.id(), entry);
            input.append(entry.id()).append('|').append(entry.store()).append('\n');
        }

        List<EmailMessage> messages = new ArrayList<>();
        for (Line line : run(List.of("-Mode", "fetch"), input.toString())) {
            Entry entry = line.kind().equals("message") ? byId.get(line.id()) : null;
            if (entry != null) {
                messages.add(new EmailMessage(line.id(), entry.folder(), entry.modified(), line.subject(),
                        line.sender(), line.senderAddress(), line.recipients(), line.received(),
                        line.attachments() == null ? List.of() : line.attachments(), line.body()));
            }
        }
        return messages;
    }

    /** Puts the script in the given empty folder and returns the file to run. */
    protected Path prepareScript(Path folder) throws IOException {
        Path script = folder.resolve("outlook-classic.ps1");
        try (InputStream source = OutlookReader.class.getResourceAsStream("/scripts/outlook-classic.ps1")) {
            Files.copy(source, script, StandardCopyOption.REPLACE_EXISTING);
        }
        return script;
    }

    private List<Line> run(List<String> arguments, String input) throws IOException {
        Path folder = Files.createTempDirectory("code-search-outlook");
        try {
            List<String> command = new ArrayList<>(List.of(
                    powershell(), "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "RemoteSigned",
                    "-File", prepareScript(folder).toString()));
            command.addAll(arguments);
            return run(new ProcessBuilder(command).redirectErrorStream(true), input);
        } finally {
            try (var files = Files.list(folder)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(folder);
        }
    }

    private List<Line> run(ProcessBuilder builder, String input) throws IOException {
        Process process = builder.start();
        AtomicBoolean timedOut = new AtomicBoolean();
        CompletableFuture<Void> timeout = CompletableFuture.runAsync(() -> {
            timedOut.set(true);
            process.destroyForcibly();
        }, CompletableFuture.delayedExecutor(TIMEOUT_MINUTES, TimeUnit.MINUTES));

        List<Line> lines = new ArrayList<>();
        Set<String> kinds = new HashSet<>();
        StringBuilder otherOutput = new StringBuilder();
        try {
            try (Writer writer = process.outputWriter(StandardCharsets.US_ASCII)) {
                writer.write(input);
            }
            try (BufferedReader reader = process.inputReader(StandardCharsets.US_ASCII)) {
                for (String text = reader.readLine(); text != null; text = reader.readLine()) {
                    if (text.startsWith("{")) {
                        Line line = json.readValue(text, Line.class);
                        if (line.kind().equals("error")) {
                            throw new IOException(line.message());
                        }
                        kinds.add(line.kind());
                        lines.add(line);
                    } else if (otherOutput.length() < 500) {
                        otherOutput.append(text).append(' ');
                    }
                }
            } catch (JacksonException e) {
                // Without the original text, which could contain mail
                throw new IOException("The Outlook script wrote something unexpected.");
            }
        } finally {
            timeout.cancel(false);
            process.destroy();
        }

        if (timedOut.get()) {
            throw new IOException("Outlook didn't answer within " + TIMEOUT_MINUTES
                    + " minutes. It may be showing a message that needs an answer.");
        }
        if (!kinds.contains("done")) {
            throw new IOException("The Outlook script stopped early. " + otherOutput);
        }
        return lines;
    }

    private static String powershell() {
        String windows = System.getenv("SystemRoot");
        return windows == null
                ? "powershell.exe"
                : windows + "\\System32\\WindowsPowerShell\\v1.0\\powershell.exe";
    }
}
