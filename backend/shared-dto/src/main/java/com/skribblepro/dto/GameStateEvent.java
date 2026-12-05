package com.skribblepro.dto;

import com.skribblepro.dto.game.PlayerScoreDto;

import java.util.List;
import java.util.UUID;

public record GameStateEvent(
    UUID gameId,
    String roomCode,
    String phase,       // "PICKING" | "DRAWING" | "REVEAL" | "GAME_OVER"
    int currentRound,
    int totalRounds,
    String drawerGuestId,
    String drawerName,
    int wordLength,
    String blanks,      // e.g. "_ _ _ _ _"
    String word,        // Only populated during REVEAL / GAME_OVER phase, otherwise null
    int timeLeft,
    List<PlayerScoreDto> scores
) {
    public GameStateEvent(String phase, int currentRound, int totalRounds, String drawerName, int wordLength, String blanks, String word, int timeLeft) {
        this(null, null, phase, currentRound, totalRounds, null, drawerName, wordLength, blanks, word, timeLeft, List.of());
    }
}
