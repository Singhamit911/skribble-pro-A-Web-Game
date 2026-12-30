package com.skribblepro.dto.game;

import java.time.LocalDateTime;
import java.util.UUID;

public record RecentGameDto(
    UUID gameId,
    String roomCode,
    String status,
    int currentRound,
    int totalRounds,
    int playerCount,
    String winnerName,
    int winnerScore,
    String finalWord,
    LocalDateTime endedAt
) {}
