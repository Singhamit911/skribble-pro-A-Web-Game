package com.skribblepro.game.service;

public final class WordTextUtils {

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
