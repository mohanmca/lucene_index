package com.example.codesearch.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NoteFileTest {

    private static NoteInfo info(String frontMatter) {
        return NoteFile.parse(frontMatter + "\nText").info();
    }

    @Test
    void readsTagsHoweverTheyAreWritten() {
        assertThat(info("---\ntags: [Maven, '#java', \"memory games\"]\n---").tags()).containsExactly("maven", "java", "memory-games");
        assertThat(info("---\r\ntags: maven, c#\r\n---").tags()).containsExactly("maven", "c#");
        assertThat(info("---\ntags:\n  - maven\n- java\ntitle: x\n---").tags()).containsExactly("maven", "java");
        assertThat(info("---\ntags:\ntitle: x\n---").tags()).isEmpty();
        assertThat(info("").tags()).isEmpty();
    }

    @Test
    void onlyQuestionsHaveAStatus() {
        assertThat(info("---\ntype: Question\n---")).isEqualTo(new NoteInfo("question", "open", List.of()));
        assertThat(info("---\ntype: question\nstatus: answered\n---").status()).isEqualTo("answered");
        assertThat(info("---\ntype: idea\nstatus: open\n---").status()).isNull();
        assertThat(info("---\ntype: meeting\n---").kind()).isNull();
    }

    @Test
    void changesOnlyTheSettingsThatDiffer() {
        NoteFile note = NoteFile.parse("---\ntags:\n  - maven\ntype: meeting\naliases: [a]\n---\n\nText");

        assertThat(note.frontMatterWith(note.info())).isEqualTo(note.frontMatter());
        assertThat(note.frontMatterWith(new NoteInfo(null, null, List.of("maven", "java"))))
                .isEqualTo("---\ntags: [maven, java]\ntype: meeting\naliases: [a]\n---\n\n");
        assertThat(note.frontMatterWith(new NoteInfo("question", null, List.of())))
                .isEqualTo("---\ntype: question\naliases: [a]\nstatus: open\n---\n\n");
    }

    @Test
    void addsSettingsToAFileWithoutAny() {
        NoteFile note = NoteFile.parse("Text");
        String changed = note.frontMatterWith(new NoteInfo("idea", null, List.of("x"))) + note.body();

        assertThat(changed).isEqualTo("---\ntype: idea\ntags: [x]\n---\n\nText");
        assertThat(NoteFile.parse(changed).info()).isEqualTo(new NoteInfo("idea", null, List.of("x")));
        assertThat(NoteFile.parse(changed).body()).isEqualTo("Text");
    }
}
