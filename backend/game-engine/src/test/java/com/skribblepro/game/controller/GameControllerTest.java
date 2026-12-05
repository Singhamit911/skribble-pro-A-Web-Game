package com.skribblepro.game.controller;

import com.skribblepro.dto.StrokeEvent;
import com.skribblepro.dto.game.GameSummaryResponse;
import com.skribblepro.dto.game.PlayerScoreDto;
import com.skribblepro.dto.game.WordPromptMessage;
import com.skribblepro.game.service.DrawingService;
import com.skribblepro.game.service.GameService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GameControllerTest {

    @Mock
    private GameService gameService;

    @Mock
    private DrawingService drawingService;

    private GameController controller;

    @BeforeEach
    void setUp() {
        controller = new GameController(gameService, drawingService);
    }

    @Test
    @DisplayName("startGame invokes gameService when valid X-Guest-Id is present")
    void testStartGame() {
        UUID gameId = UUID.randomUUID();
        when(gameService.startGame("XK92TZ", "host-1")).thenReturn(
                new GameSummaryResponse(gameId, "XK92TZ", "IN_PROGRESS", "host-1", "Alice", 1, 3)
        );

        ResponseEntity<GameSummaryResponse> response = controller.startGame("XK92TZ", "host-1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().gameId()).isEqualTo(gameId);
    }

    @Test
    @DisplayName("startGame throws 401 when X-Guest-Id is missing")
    void testStartGameMissingHeader() {
        assertThatThrownBy(() -> controller.startGame("XK92TZ", null))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Missing X-Guest-Id header");
    }

    @Test
    @DisplayName("getDrawerWord returns private prompt when X-Guest-Id is provided")
    void testGetDrawerWord() {
        WordPromptMessage prompt = new WordPromptMessage(List.of("pizza", "dragon", "robot"), null, 15);
        when(gameService.getDrawerWordPrompt("game-123", "drawer-1")).thenReturn(prompt);

        ResponseEntity<WordPromptMessage> response = controller.getDrawerWord("game-123", "drawer-1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().choices()).containsExactly("pizza", "dragon", "robot");
    }

    @Test
    @DisplayName("getScores returns sorted leaderboard")
    void testGetScores() {
        List<PlayerScoreDto> scores = List.of(new PlayerScoreDto("p1", "Alice", "#FF6B6B", 950, 1));
        when(gameService.getScores("game-123")).thenReturn(scores);

        ResponseEntity<List<PlayerScoreDto>> response = controller.getScores("game-123");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
    }

    @Test
    @DisplayName("getStrokes returns list of past strokes for catch-up")
    void testGetStrokes() {
        List<StrokeEvent> strokes = List.of(StrokeEvent.draw(0.1, 0.2, 0.3, 0.4, "#FF0000", 4));
        when(drawingService.getStrokes("game-123")).thenReturn(strokes);

        ResponseEntity<List<StrokeEvent>> response = controller.getStrokes("game-123");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
    }

    @Test
    @DisplayName("clearStrokes invokes drawingService.clearStrokes")
    void testClearStrokes() {
        ResponseEntity<Void> response = controller.clearStrokes("game-123");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(drawingService).clearStrokes("game-123");
    }
}
