package com.skribblepro.dto.room;

public record RoomPlayerDto(
    String guestId,
    String name,
    String color,
    boolean isHost,
    boolean ready,
    int score,
    boolean hasGuessed
) {
    public RoomPlayerDto(String guestId, String name, String color, boolean isHost) {
        this(guestId, name, color, isHost, false, 0, false);
    }

    public RoomPlayerDto(String guestId, String name, String color, boolean isHost, boolean ready) {
        this(guestId, name, color, isHost, ready, 0, false);
    }
}
