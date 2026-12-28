package com.example.codesearch.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@ConfigurationProperties("codesearch")
public record CodeSearchProperties(
        @DefaultValue("./index") String indexPath,
        @DefaultValue Sources sources,
        @DefaultValue Notes notes,
        @DefaultValue Types types,
        @DefaultValue Search search) {

    /**
     * @param exclude     names of subfolders to skip
     * @param maxFileSize larger files are skipped
     * @param databases   SQLite files
     */
    public record Sources(
            @DefaultValue List<String> folders,
            @DefaultValue({".git", "node_modules", "target", "build", "dist"}) List<String> exclude,
            @DefaultValue("1MB") DataSize maxFileSize,
            @DefaultValue Outlook outlook,
            @DefaultValue List<Database> databases,
            @DefaultValue("15m") Duration databaseRefresh,
            @DefaultValue("100000") int maxRowsPerTable) {

        public Sources {
            Set<String> names = new HashSet<>();
            for (Database database : databases) {
                if (!names.add(database.name())) {
                    throw new IllegalArgumentException("Two databases have the name '" + database.name() + "'");
                }
            }
            if (maxRowsPerTable < 1) {
                throw new IllegalArgumentException("codesearch.sources.max-rows-per-table must be at least 1");
            }
        }
    }

    /**
     * A SQLite file.
     *
     * @param name    what to search for with db:
     * @param exclude tables, or columns such as users.password_hash, that are not indexed
     * @param titles  columns such as hosts.hostname that name the rows of their table
     */
    public record Database(String name, String file, @DefaultValue List<String> exclude, @DefaultValue List<String> titles) {

        public Database {
            if (name == null || !name.matches("[a-z0-9][a-z0-9_.-]*")) {
                throw new IllegalArgumentException("Not a usable database name: '" + name
                        + "'. Use lower-case letters, digits, dashes, dots and underscores");
            }
            if (file == null || file.isBlank()) {
                throw new IllegalArgumentException("The database '" + name + "' has no file");
            }
        }

        public Path path() {
            return Path.of(file).toAbsolutePath().normalize();
        }
    }

    /** @param folder where notes are kept, as one Markdown file each; created with the first note */
    public record Notes(@DefaultValue("./notes") String folder) {

        public Path path() {
            return Path.of(folder).toAbsolutePath().normalize();
        }
    }

    /** File extensions that count as code and as documents. Other files are not indexed. */
    public record Types(
            @DefaultValue({"java", "py", "js", "ts", "tsx", "cpp", "c", "h", "html", "css", "php"}) List<String> code,
            @DefaultValue({"md", "txt", "adoc"}) List<String> document) {
    }

    public record Search(@DefaultValue("50") int maxResults) {
    }

    public record Outlook(
            @DefaultValue("false") boolean enabled,
            @DefaultValue({"inbox", "sentitems"}) List<String> folders,
            @DefaultValue("365d") Duration since,
            @DefaultValue("15m") Duration refresh) {

        public Outlook {
            for (String folder : folders) {
                // The names are handed to PowerShell as one argument separated by semicolons
                if (folder.isBlank() || folder.contains(";") || folder.contains("\"")) {
                    throw new IllegalArgumentException("Not a usable Outlook folder name: '" + folder + "'");
                }
            }
            if (since.toDays() < 1) {
                throw new IllegalArgumentException("codesearch.sources.outlook.since must be at least 1d");
            }
        }
    }
}
