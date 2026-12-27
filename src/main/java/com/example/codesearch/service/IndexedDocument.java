package com.example.codesearch.service;

import java.util.List;

/** Everything about one file or email, for the preview. */
public record IndexedDocument(
        String path,
        String title,
        String category,
        String extension,
        String person,
        String folder,
        String date,
        List<String> attachments,
        String content,
        List<int[]> highlights) {
}
