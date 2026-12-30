package com.skribblepro.dto.game;

import java.time.LocalDateTime;

public record GameRoundSummaryDto(
    int roundNumber,
    String drawerGuestId,
    String drawerName,
    String word,
    LocalDateTime startedAt,
    LocalDateTime endedAt
) {}
