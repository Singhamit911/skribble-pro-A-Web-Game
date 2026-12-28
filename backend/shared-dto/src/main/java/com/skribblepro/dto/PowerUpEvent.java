package com.skribblepro.dto;

import com.skribblepro.dto.game.EraseRegion;

import java.util.List;

public record PowerUpEvent(
    String type,        // "FREEZE" | "ERASE" | "FAKE_LINES" | "SHIELD_ACTIVATED" | "SHIELD_BLOCKED" | "HINT"
    String byGuestId,
    String byName,
    String targetDrawer,
    int duration,
    EraseRegion region,
    List<StrokeEvent> strokes,
    Integer index,
    String letter,
    String blanks,
    String message
) {
    public PowerUpEvent {
        strokes = strokes != null ? List.copyOf(strokes) : List.of();
    }

    public PowerUpEvent(String type, String byGuestId, String byName) {
        this(type, byGuestId, byName, null, 0, null, List.of(), null, null, null, null);
    }

    public static PowerUpEvent freeze(String byGuestId, String byName, String targetDrawer, int durationSeconds, String message) {
        return new PowerUpEvent("FREEZE", byGuestId, byName, targetDrawer, durationSeconds, null, List.of(), null, null, null, message);
    }

    public static PowerUpEvent erase(String byGuestId, String byName, String targetDrawer, EraseRegion region, String message) {
        return new PowerUpEvent("ERASE", byGuestId, byName, targetDrawer, 0, region, List.of(), null, null, null, message);
    }

    public static PowerUpEvent fakeLines(String byGuestId, String byName, String targetDrawer, List<StrokeEvent> strokes, String message) {
        return new PowerUpEvent("FAKE_LINES", byGuestId, byName, targetDrawer, 0, null, strokes, null, null, null, message);
    }

    public static PowerUpEvent shieldActivated(String byGuestId, String byName, int durationSeconds, String message) {
        return new PowerUpEvent("SHIELD_ACTIVATED", byGuestId, byName, byName, durationSeconds, null, List.of(), null, null, null, message);
    }

    public static PowerUpEvent shieldBlocked(String byGuestId, String byName, String targetDrawer, String message) {
        return new PowerUpEvent("SHIELD_BLOCKED", byGuestId, byName, targetDrawer, 0, null, List.of(), null, null, null, message);
    }

    public static PowerUpEvent hint(String byGuestId, String byName, int index, String letter, String blanks, String message) {
        return new PowerUpEvent("HINT", byGuestId, byName, byName, 0, null, List.of(), index, letter, blanks, message);
    }
}
