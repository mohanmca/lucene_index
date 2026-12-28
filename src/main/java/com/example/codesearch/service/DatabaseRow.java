package com.example.codesearch.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * One row of a database table, with its values as text.
 *
 * @param key     tells the rows of a table apart
 * @param named   whether the title comes from the row, and not just from its table and key
 * @param content one "column: value" line for each column that has a value
 * @param columns [start of the name, end of the name, end of the value] in the content, for each of these columns
 */
record DatabaseRow(String table, String key, String title, boolean named, String content, List<int[]> columns) {

    private static final String SEPARATOR = ": ";
    private static final int MAX_KEY_CHARS = 1000;
    private static final int MAX_KEY_CHARS_IN_TITLE = 200;

    /**
     * @param name   what the row is called; null if it has no name
     * @param values null for a column without a value
     */
    static DatabaseRow of(String table, String key, String name, List<String> names, List<String> values) {
        StringBuilder content = new StringBuilder();
        List<int[]> columns = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            if (values.get(i) == null) {
                continue;
            }
            if (!content.isEmpty()) {
                content.append('\n');
            }
            int start = content.length();
            int nameEnd = content.append(names.get(i)).length();
            columns.add(new int[] {start, nameEnd, content.append(SEPARATOR).append(values.get(i)).length()});
        }
        String title = name != null ? name
                : table + " " + key.substring(0, Math.min(key.length(), MAX_KEY_CHARS_IN_TITLE));
        return new DatabaseRow(table, key, title, name != null, content.toString(), columns);
    }

    /** What every path of a table starts with. */
    static String pathOfTable(String database, String table) {
        return "db:" + database + "/" + encode(table) + "/";
    }

    String path(String database) {
        // Lucene refuses very long paths
        return pathOfTable(database, table) + (key.length() > MAX_KEY_CHARS ? checksum(key) : encode(key));
    }

    /** Differs when the row would look different in the index. */
    String stamp() {
        return checksum(title + "\n" + content);
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private static String checksum(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java has it
        }
    }
}
