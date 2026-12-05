package com.skribblepro.game.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "game_scores")
public class GameScore {

    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Column(name = "guest_id", length = 36, nullable = false)
    private String guestId;

    @Column(name = "guest_name", length = 50, nullable = false)
    private String guestName;

    @Column(name = "color", length = 7, nullable = false)
    private String color;

    @Column(name = "score", nullable = false)
    private int score;

    @Column(name = "correct_guesses", nullable = false)
    private int correctGuesses;

    public GameScore() {}

    public GameScore(UUID gameId, String guestId, String guestName, String color, int score, int correctGuesses) {
        this.id = UUID.randomUUID();
        this.gameId = gameId;
        this.guestId = guestId;
        String safeName = (guestName != null && !guestName.isBlank()) ? guestName.trim() : "Player";
        this.guestName = safeName.length() > 50 ? safeName.substring(0, 50) : safeName;
        this.color = (color != null && HEX_COLOR.matcher(color.trim()).matches()) ? color.trim() : "#FF6B6B";
        this.score = score;
        this.correctGuesses = correctGuesses;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getGameId() {
        return gameId;
    }

    public void setGameId(UUID gameId) {
        this.gameId = gameId;
    }

    public String getGuestId() {
        return guestId;
    }

    public void setGuestId(String guestId) {
        this.guestId = guestId;
    }

    public String getGuestName() {
        return guestName;
    }

    public void setGuestName(String guestName) {
        this.guestName = guestName;
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }

    public int getCorrectGuesses() {
        return correctGuesses;
    }

    public void setCorrectGuesses(int correctGuesses) {
        this.correctGuesses = correctGuesses;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof GameScore gameScore)) return false;
        return Objects.equals(id, gameScore.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
