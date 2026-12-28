package com.example.codesearch.service;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * What a note is about, apart from its text. Unknown types are ignored.
 *
 * @param kind   one of KINDS, or null
 * @param status "open" or "answered" for a question, otherwise null
 * @param tags   in lower case, without # and spaces
 */
public record NoteInfo(String kind, String status, List<String> tags) {

    static final Set<String> KINDS = Set.of("idea", "learning", "solution", "question", "decision");
    static final NoteInfo NONE = new NoteInfo(null, null, List.of());

    public NoteInfo {
        kind = kind == null ? null : kind.strip().toLowerCase(Locale.ROOT);
        kind = kind != null && KINDS.contains(kind) ? kind : null;
        status = !"question".equals(kind) ? null
                : status != null && status.strip().equalsIgnoreCase("answered") ? "answered" : "open";
        tags = tags == null ? List.of() : tags.stream().filter(Objects::nonNull)
                .map(NoteInfo::tag).filter(tag -> !tag.isEmpty()).distinct().toList();
    }

    static String tag(String text) {
        String tag = text.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", "-")
                .replaceAll("[^\\p{L}\\p{N}_+#./-]", "").replaceFirst("^#+", "");
        return tag.substring(0, Math.min(tag.length(), 50));
    }
}
