package com.skribblepro.dto.room;

public record RoomPlayerDto(
    String guestId,
    String name,
    String color,
    boolean isHost,
    boolean ready
) {
    public RoomPlayerDto(String guestId, String name, String color, boolean isHost) {
        this(guestId, name, color, isHost, false);
    }
}
