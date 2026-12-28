package com.skribblepro.game.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class WordTextUtilsTest {

    @Test
    @DisplayName("buildBlanks turns words into spaced underscores while preserving word breaks")
    void testBuildBlanks() {
        assertThat(WordTextUtils.buildBlanks("pizza")).isEqualTo("_ _ _ _ _");
        assertThat(WordTextUtils.buildBlanks("ice cream")).isEqualTo("_ _ _    _ _ _ _ _");
        assertThat(WordTextUtils.buildBlanks("  ")).isEmpty();
    }

    @Test
    @DisplayName("levenshteinDistance calculates edit distance case-insensitively")
    void testLevenshteinDistance() {
        assertThat(WordTextUtils.levenshteinDistance("dragon", "DRAGON")).isZero();
        assertThat(WordTextUtils.levenshteinDistance("drgon", "dragon")).isEqualTo(1);
        assertThat(WordTextUtils.levenshteinDistance("dragons", "dragon")).isEqualTo(1);
        assertThat(WordTextUtils.levenshteinDistance("apple", "dragon")).isGreaterThan(1);
    }

    @Test
    @DisplayName("revealRandomLetter reveals an unrevealed character and guards single remaining blank")
    void testRevealRandomLetter() {
        WordTextUtils.HintReveal first = WordTextUtils.revealRandomLetter("pizza", "_ _ _ _ _", new Random(0L));
        assertThat(first).isNotNull();
        assertThat(first.blanks()).contains("_");
        assertThat(first.blanks()).contains(first.letter());

        WordTextUtils.HintReveal multi = WordTextUtils.revealRandomLetter("ice cream", "_ _ _    _ _ _ _ _", new Random(3L));
        assertThat(multi).isNotNull();
        assertThat(multi.blanks()).contains("    ");

        // Only 1 hidden letter remaining -> refuses to spoil whole word
        assertThat(WordTextUtils.revealRandomLetter("pizza", "_ i z z a", new Random(0L))).isNull();
    }
}
