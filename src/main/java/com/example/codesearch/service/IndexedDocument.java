package com.example.codesearch.service;

import java.util.List;

/**
 * Everything about one file, email, note or row, for the preview.
 *
 * @param columns for a row, [start of the name, end of the name, end of the value] in the content for each column
 */
public record IndexedDocument(
        String path,
        String title,
        String category,
        String extension,
        String person,
        String folder,
        String date,
        List<String> attachments,
        NoteInfo note,
        RowInfo row,
        List<int[]> columns,
        String content,
        List<int[]> highlights) {
}
