package com.example.codesearch.controller;

import com.example.codesearch.service.NoteService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.NoSuchFileException;

@RestController
@RequestMapping("/notes")
public class NoteController {

    /** @param was for a change: the text that it started from */
    public record NoteText(String text, String was) {
    }

    public record Saved(String path) {
    }

    private final NoteService notes;

    public NoteController(NoteService notes) {
        this.notes = notes;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Saved create(@RequestBody NoteText note) throws IOException {
        return new Saved(notes.create(note.text()));
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public Saved update(@RequestParam String path, @RequestBody NoteText note)
            throws IOException, NoteService.ChangedMeanwhileException {
        notes.update(path, note.text(), note.was());
        return new Saved(path);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@RequestParam String path) throws IOException {
        notes.delete(path);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void unusable() {
    }

    @ExceptionHandler(NoSuchFileException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    void missing() {
    }

    @ExceptionHandler(NoteService.ChangedMeanwhileException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    void changedMeanwhile() {
    }
}
