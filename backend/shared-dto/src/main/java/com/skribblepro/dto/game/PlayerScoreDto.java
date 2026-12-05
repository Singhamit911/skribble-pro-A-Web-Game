package com.skribblepro.dto.game;

public record PlayerScoreDto(
    String guestId,
    String name,
    String color,
    int score,
    int correctGuesses
) {}
