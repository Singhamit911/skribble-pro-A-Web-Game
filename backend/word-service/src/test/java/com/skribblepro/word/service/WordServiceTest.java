package com.skribblepro.word.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WordServiceTest {

    private WordService wordService;

    @BeforeEach
    void setUp() {
        wordService = new WordService();
    }

    @Test
    @DisplayName("getWords returns requested count of unique words for known category")
    void testGetWordsForCategory() {
        List<String> words = wordService.getWords("Animals", 3);

        assertThat(words).hasSize(3);
        assertThat(new HashSet<>(words)).hasSize(3);
    }

    @Test
    @DisplayName("getWords falls back to General category when unknown category is requested")
    void testFallbackToGeneral() {
        List<String> words = wordService.getWords("UnknownCategory", 3);

        assertThat(words).hasSize(3);
        assertThat(wordService.normalizeCategory("UnknownCategory")).isEqualTo("General");
    }

    @Test
    @DisplayName("getWords bounds count safely to at least 1 and at most pool size")
    void testBoundsCountSafely() {
        assertThat(wordService.getWords("Food", 0)).hasSize(1);
        assertThat(wordService.getWords("Food", 100)).hasSize(25);
    }
}
