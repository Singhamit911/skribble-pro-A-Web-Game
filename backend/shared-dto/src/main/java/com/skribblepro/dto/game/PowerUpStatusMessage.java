package com.skribblepro.dto.game;

public record PowerUpStatusMessage(
    boolean drawer,
    int tokensRemaining,
    int maxTokens,
    boolean shieldAvailable,
    boolean hintAvailable,
    int freezeRemainingSeconds,
    int shieldRemainingSeconds,
    int freezeImmunitySeconds,
    int eraseCooldownSeconds
) {}
