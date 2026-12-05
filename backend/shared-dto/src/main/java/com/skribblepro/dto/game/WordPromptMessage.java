package com.skribblepro.dto.game;

import java.util.List;

public record WordPromptMessage(
    List<String> choices,
    String word,
    int timeLeft
) {}
