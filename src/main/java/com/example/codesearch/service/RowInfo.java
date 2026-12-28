package com.example.codesearch.service;

/** Where a row comes from: the name of its database in the settings, and its table. */
public record RowInfo(String database, String table) {
}
