package com.skribblepro.game.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
}
