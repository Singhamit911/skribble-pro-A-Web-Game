package com.skribblepro.dto.game;

public record ChatMessageEvent(
    String senderGuestId,
    String senderName,
    String senderColor,
    String text,
    String type,         // "GUESS" | "SUCCESS" | "CLOSE" | "SYSTEM"
    int pointsAwarded
) {}
