package com.skribblepro.dto.game;

public record PowerUpRequest(
    String type // "FREEZE" | "ERASE" | "FAKE_LINES" | "SHIELD" | "HINT"
) {}
