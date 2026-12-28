package com.skribblepro.game.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

public final class WordTextUtils {

    public record HintReveal(int index, String letter, String blanks) {}

    private WordTextUtils() {}

    /**
     * Converts a secret word into masked blanks for guessers (e.g. "pizza" -> "_ _ _ _ _").
     */
    public static String buildBlanks(String word) {
        if (word == null || word.isBlank()) {
            return "";
        }
        String trimmed = word.trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(ch == ' ' ? "  " : "_");
        }
        return sb.toString();
    }

    /**
     * Reveals one random unrevealed letter in {@code currentBlanks}, leaving at least one character hidden when possible.
     */
    public static HintReveal revealRandomLetter(String secretWord, String currentBlanks) {
        return revealRandomLetter(secretWord, currentBlanks, ThreadLocalRandom.current());
    }

    public static HintReveal revealRandomLetter(String secretWord, String currentBlanks, Random random) {
        if (secretWord == null || secretWord.isBlank() || random == null) {
            return null;
        }
        String trimmed = secretWord.trim();
        String baseline = buildBlanks(trimmed);
        String working = (currentBlanks != null && currentBlanks.length() == baseline.length())
                ? currentBlanks
                : baseline;

        record Slot(int wordIdx, int blanksPos) {}
        List<Slot> unrevealed = new ArrayList<>();

        int pos = 0;
        for (int i = 0; i < trimmed.length(); i++) {
            if (i > 0) {
                pos += 1;
            }
            char ch = trimmed.charAt(i);
            if (ch == ' ') {
                pos += 2;
                continue;
            }
            if (pos < working.length() && working.charAt(pos) == '_') {
                unrevealed.add(new Slot(i, pos));
            }
            pos += 1;
        }

        // Guard against revealing the final remaining hidden letter
        if (unrevealed.size() <= 1) {
            return null;
        }

        Slot chosen = unrevealed.get(random.nextInt(unrevealed.size()));
        char[] updated = working.toCharArray();
        char letter = trimmed.charAt(chosen.wordIdx());
        updated[chosen.blanksPos()] = letter;

        return new HintReveal(chosen.wordIdx(), String.valueOf(letter), new String(updated));
    }

    /**
     * Computes case-insensitive Levenshtein edit distance to detect near-miss guesses.
     */
    public static int levenshteinDistance(String source, String target) {
        if (source == null || target == null) {
            return Integer.MAX_VALUE;
        }
        String s1 = source.trim().toLowerCase();
        String s2 = target.trim().toLowerCase();

        int len1 = s1.length();
        int len2 = s2.length();

        int[] prev = new int[len2 + 1];
        int[] curr = new int[len2 + 1];

        for (int j = 0; j <= len2; j++) {
            prev[j] = j;
        }

        for (int i = 1; i <= len1; i++) {
            curr[0] = i;
            for (int j = 1; j <= len2; j++) {
                int cost = (s1.charAt(i - 1) == s2.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(
                        Math.min(curr[j - 1] + 1, prev[j] + 1),
                        prev[j - 1] + cost
                );
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }

        return prev[len2];
    }
}
