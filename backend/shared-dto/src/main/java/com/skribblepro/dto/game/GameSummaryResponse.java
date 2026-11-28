package com.skribblepro.dto.game;

import java.util.UUID;

public record GameSummaryResponse(
    UUID gameId,
    String roomCode,
    String status,
    String drawerGuestId,
    String drawerName,
    int currentRound,
    int totalRounds
) {}
