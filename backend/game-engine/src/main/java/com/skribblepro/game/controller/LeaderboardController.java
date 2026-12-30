package com.skribblepro.game.controller;

import com.skribblepro.dto.game.LeaderboardEntryDto;
import com.skribblepro.dto.game.RecentGameDto;
import com.skribblepro.game.service.LeaderboardService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class LeaderboardController {

    private static final Logger log = LoggerFactory.getLogger(LeaderboardController.class);

    private final LeaderboardService leaderboardService;

    public LeaderboardController(LeaderboardService leaderboardService) {
        this.leaderboardService = leaderboardService;
    }

    @GetMapping({"/leaderboard", "/games/leaderboard"})
    public ResponseEntity<List<LeaderboardEntryDto>> getLeaderboard(
            @RequestParam(defaultValue = "10") int limit) {
        log.debug("REST GET /leaderboard?limit={}", limit);
        return ResponseEntity.ok(leaderboardService.getTopPlayers(limit));
    }

    @GetMapping("/games/recent")
    public ResponseEntity<List<RecentGameDto>> getRecentGames(
            @RequestParam(defaultValue = "10") int limit) {
        log.debug("REST GET /games/recent?limit={}", limit);
        return ResponseEntity.ok(leaderboardService.getRecentGames(limit));
    }
}
