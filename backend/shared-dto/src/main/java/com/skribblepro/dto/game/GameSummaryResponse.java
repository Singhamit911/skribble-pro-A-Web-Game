package com.skribblepro.dto.game;

import java.util.List;
import java.util.UUID;

public record GameSummaryResponse(
    UUID gameId,
    String roomCode,
    String status,
    String phase,
    String drawerGuestId,
    String drawerName,
    int currentRound,
    int totalRounds,
    int timeLeft,
    int wordLength,
    String blanks,
    String word,
    List<PlayerScoreDto> scores,
    List<GameRoundSummaryDto> rounds
) {
    public GameSummaryResponse {
        scores = scores != null ? List.copyOf(scores) : List.of();
        rounds = rounds != null ? List.copyOf(rounds) : List.of();
    }

    public GameSummaryResponse(UUID gameId, String roomCode, String status, String drawerGuestId, String drawerName, int currentRound, int totalRounds) {
        this(gameId, roomCode, status, "PICKING", drawerGuestId, drawerName, currentRound, totalRounds, 15, 0, "", null, List.of(), List.of());
    }

    public GameSummaryResponse(UUID gameId, String roomCode, String status, String phase, String drawerGuestId, String drawerName, int currentRound, int totalRounds, int timeLeft, int wordLength, String blanks, String word, List<PlayerScoreDto> scores) {
        this(gameId, roomCode, status, phase, drawerGuestId, drawerName, currentRound, totalRounds, timeLeft, wordLength, blanks, word, scores, List.of());
    }
}
