package com.example.codesearch.service;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The parts of a note's file.
 *
 * @param frontMatter the settings between --- lines at the top, exactly as they are in the file; may be empty
 * @param title       from the settings, or else the first line of the text
 * @param created     null if the file doesn't say
 */
record NoteFile(String frontMatter, String title, Instant created, NoteInfo info, String body) {

    private static final Pattern FRONT_MATTER = Pattern.compile("\\A\\uFEFF?---[ \\t]*\\R(?:.*\\R)*?---[ \\t]*(?:\\R\\s*|\\z)");
    private static final int MAX_TITLE = 100;

    static NoteFile parse(String content) {
        Matcher matcher = FRONT_MATTER.matcher(content);
        String frontMatter = matcher.lookingAt() ? matcher.group() : "";
        String body = clean(content.substring(frontMatter.length()));
        String title = setting(frontMatter, "title");
        return new NoteFile(frontMatter, title == null ? titleOf(body) : title,
                instant(setting(frontMatter, "created")),
                new NoteInfo(setting(frontMatter, "type"), setting(frontMatter, "status"), tags(frontMatter)), body);
    }

    /** The settings with this information. Whatever else they say, and what stays the same, is left as it was written. */
    String frontMatterWith(NoteInfo changed) {
        String result = frontMatter;
        if (!Objects.equals(changed.kind(), info.kind())) {
            result = with(result, "type", changed.kind());
        }
        if (!Objects.equals(changed.status(), info.status())) {
            result = with(result, "status", changed.status());
        }
        if (!changed.tags().equals(info.tags())) {
            result = with(result, "tags", changed.tags().isEmpty() ? null : "[" + String.join(", ", changed.tags()) + "]");
        }
        return result;
    }

    private static String with(String frontMatter, String name, String value) {
        String line = value == null ? "" : name + ": " + value + "\n";
        // Along with the items of a list on the lines below
        Matcher known = Pattern.compile("(?m)^" + name + ":.*\\R(?:[ \\t]*-[ \\t]+.*\\R)*").matcher(frontMatter);
        if (known.find()) {
            return frontMatter.substring(0, known.start()) + line + frontMatter.substring(known.end());
        }
        if (line.isEmpty()) {
            return frontMatter;
        }
        if (frontMatter.isEmpty()) {
            return "---\n" + line + "---\n\n";
        }
        int end = frontMatter.lastIndexOf("\n---") + 1;
        return frontMatter.substring(0, end) + line + frontMatter.substring(end);
    }

    /** Written as [a, b] or a, b, or as a list with one item per line. */
    private static List<String> tags(String frontMatter) {
        Matcher list = Pattern.compile("(?m)^tags:[ \\t]*\\R((?:[ \\t]*-[ \\t]+.*\\R)+)").matcher(frontMatter);
        if (list.find()) {
            return list.group(1).lines().map(line -> line.replaceFirst("^[ \\t]*-", "")).toList();
        }
        String value = setting(frontMatter, "tags");
        return value == null ? List.of() : List.of(value.replaceAll("^\\[|\\]$", "").split(","));
    }

    static String clean(String text) {
        return text.replace("\uFEFF", "").replaceAll("\\R", "\n").strip();
    }

    static String titleOf(String body) {
        String line = body.lines().filter(text -> !text.isBlank()).findFirst().orElse("")
                // Without Markdown for headings, lists, quotes and emphasis
                .replaceFirst("^[\\s#>*+-]+(?=\\S)", "").replaceAll("[*`]+", "").strip();
        if (line.isEmpty()) {
            return "Note";
        }
        if (line.length() <= MAX_TITLE) {
            return line;
        }
        int space = line.lastIndexOf(' ', MAX_TITLE);
        return line.substring(0, space > MAX_TITLE / 2 ? space : MAX_TITLE) + "…";
    }

    private static String setting(String frontMatter, String name) {
        Matcher matcher = Pattern.compile("(?m)^" + name + ":[ \\t]*(.+?)[ \\t]*$").matcher(frontMatter);
        if (!matcher.find()) {
            return null;
        }
        String value = matcher.group(1).replaceAll("^([\"'])(.*)\\1$", "$2");
        return value.isBlank() ? null : value;
    }

    private static Instant instant(String value) {
        if (value == null) {
            return null;
        }
        try {
            return value.length() == 10
                    ? LocalDate.parse(value).atStartOfDay(ZoneId.systemDefault()).toInstant() : Instant.parse(value);
        } catch (DateTimeException e) {
            return null;
        }
    }
}
