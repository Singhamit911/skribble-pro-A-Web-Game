package com.skribblepro.game.controller;

import com.skribblepro.dto.StrokeEvent;
import com.skribblepro.dto.game.GameSummaryResponse;
import com.skribblepro.dto.game.PlayerScoreDto;
import com.skribblepro.dto.game.WordPromptMessage;
import com.skribblepro.game.service.DrawingService;
import com.skribblepro.game.service.GameService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/games")
public class GameController {

    private static final Logger log = LoggerFactory.getLogger(GameController.class);

    private final GameService gameService;
    private final DrawingService drawingService;

    public GameController(GameService gameService, DrawingService drawingService) {
        this.gameService = gameService;
        this.drawingService = drawingService;
    }

    @PostMapping("/start")
    public ResponseEntity<GameSummaryResponse> startGame(
            @RequestParam("room") String rawRoomCode,
            @RequestHeader(value = "X-Guest-Id", required = false) String guestId) {

        if (guestId == null || guestId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing X-Guest-Id header");
        }

        log.info("REST POST /games/start: room [{}], caller ({})", rawRoomCode, guestId);
        GameSummaryResponse response = gameService.startGame(rawRoomCode, guestId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{gameId}")
    public ResponseEntity<GameSummaryResponse> getGame(@PathVariable String gameId) {
        log.debug("REST GET /games/{}", gameId);
        return ResponseEntity.ok(gameService.getGame(gameId));
    }

    @GetMapping("/{gameId}/word")
    public ResponseEntity<WordPromptMessage> getDrawerWord(
            @PathVariable String gameId,
            @RequestHeader(value = "X-Guest-Id", required = false) String guestId) {

        if (guestId == null || guestId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing X-Guest-Id header");
        }
        return ResponseEntity.ok(gameService.getDrawerWordPrompt(gameId, guestId));
    }

    @GetMapping("/{gameId}/scores")
    public ResponseEntity<List<PlayerScoreDto>> getScores(@PathVariable String gameId) {
        log.debug("REST GET /games/{}/scores", gameId);
        return ResponseEntity.ok(gameService.getScores(gameId));
    }

    @GetMapping("/{gameId}/strokes")
    public ResponseEntity<List<StrokeEvent>> getStrokes(@PathVariable String gameId) {
        log.debug("REST GET /games/{}/strokes (late joiner catch-up)", gameId);
        List<StrokeEvent> strokes = drawingService.getStrokes(gameId);
        return ResponseEntity.ok(strokes);
    }

    @DeleteMapping("/{gameId}/strokes")
    public ResponseEntity<Void> clearStrokes(@PathVariable String gameId) {
        log.info("REST DELETE /games/{}/strokes", gameId);
        drawingService.clearStrokes(gameId);
        return ResponseEntity.noContent().build();
    }
}
