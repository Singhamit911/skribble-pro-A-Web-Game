package com.skribblepro.dto.game;

public record LeaderboardEntryDto(
    int rank,
    String guestId,
    String name,
    int score
) {
    public LeaderboardEntryDto(int rank, String name, int score) {
        this(rank, null, name, score);
    }
}
