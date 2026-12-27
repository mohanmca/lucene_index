package com.example.codesearch.service;

import java.util.List;

/**
 * @param title           file name or email subject
 * @param person          sender, for email
 * @param folder          Outlook folder, for email
 * @param date            when the file was modified or the email received, as an ISO time
 * @param titleHighlights [start, end) positions in the title that matched
 * @param matchedIn       why this was found: "name", "content" and/or "meaning"
 */
public record SearchResultItem(
        String path,
        String title,
        String category,
        String extension,
        String person,
        String folder,
        String date,
        List<String> attachments,
        float score,
        List<int[]> titleHighlights,
        Snippet snippet,
        List<String> matchedIn) {

    SearchResultItem withScore(float score) {
        return new SearchResultItem(path, title, category, extension, person, folder, date, attachments,
                score, titleHighlights, snippet, matchedIn);
    }

    SearchResultItem withMatchedIn(List<String> matchedIn) {
        return new SearchResultItem(path, title, category, extension, person, folder, date, attachments,
                score, titleHighlights, snippet, matchedIn);
    }
}
