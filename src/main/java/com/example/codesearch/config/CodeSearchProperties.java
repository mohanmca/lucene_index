package com.example.codesearch.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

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
     */
    public record Sources(
            @DefaultValue List<String> folders,
            @DefaultValue({".git", "node_modules", "target", "build", "dist"}) List<String> exclude,
            @DefaultValue("1MB") DataSize maxFileSize,
            @DefaultValue Outlook outlook) {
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
