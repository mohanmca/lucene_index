package com.example.codesearch;

import com.example.codesearch.config.CodeSearchProperties;
import com.example.codesearch.service.CodeSearchService;
import com.example.codesearch.service.NoteService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class CodeSearchApplication implements CommandLineRunner {

    @Autowired
    private CodeSearchService codeSearchService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private CodeSearchProperties properties;

    public static void main(String[] args) {
        SpringApplication.run(CodeSearchApplication.class, args);
    }

    @Override
    public void run(String... args) throws Exception {
        // Index the notes and folders on startup
        noteService.refresh();
        codeSearchService.indexFolders(properties.sources().folders());
    }
}
