package com.example.codesearch.service;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Tells questions, such as "How did I fix the build?", from words and names to look for. */
final class Question {

    private static final Pattern START = Pattern.compile("(how|what|why|when|where|which|who)\\s.*", Pattern.DOTALL);

    private static final Set<String> COMMON_WORDS = Set.of(("a about am an and any are as at be been but by can could did do "
            + "does doing for from had has have how i if in into is it its me my of on or our should so some that the "
            + "their them there these they this those to was we were what when where which who why will with would you "
            + "your").split(" "));

    private Question() {
    }

    static boolean isQuestion(String q) {
        // Quotes and the like are for exact searches, and brackets for code
        if (q.matches("(?s).*[\"(){}\\[\\];=*|].*")) {
            return false;
        }
        int words = words(q).size();
        return words >= 3 && q.strip().endsWith("?")
                || words >= 4 && START.matcher(q.strip().toLowerCase(Locale.ROOT)).matches();
    }

    /** The words of a question that say what it is about. Anything else is returned as it is. */
    static String subject(String q) {
        if (!isQuestion(q)) {
            return q;
        }
        String subject = words(q).stream()
                .filter(word -> !COMMON_WORDS.contains(word.toLowerCase(Locale.ROOT).replaceAll("\\W", "")))
                .collect(Collectors.joining(" "));
        return subject.isEmpty() ? q : subject;
    }

    private static List<String> words(String q) {
        return Stream.of(q.replaceAll("[?!,]+(?=\\s|$)", "").strip().split("\\s+")).filter(word -> !word.isEmpty()).toList();
    }
}
