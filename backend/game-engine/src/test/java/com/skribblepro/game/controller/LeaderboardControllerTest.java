package com.skribblepro.game.controller;

import com.skribblepro.dto.game.LeaderboardEntryDto;
import com.skribblepro.dto.game.RecentGameDto;
import com.skribblepro.game.service.LeaderboardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LeaderboardControllerTest {

    @Mock
    private LeaderboardService leaderboardService;

    private LeaderboardController controller;

    @BeforeEach
    void setUp() {
        controller = new LeaderboardController(leaderboardService);
    }

    @Test
    @DisplayName("GET /leaderboard returns top players from LeaderboardService")
    void testGetLeaderboard() {
        List<LeaderboardEntryDto> expected = List.of(
                new LeaderboardEntryDto(1, "Alice", 2000),
                new LeaderboardEntryDto(2, "Bob", 1500)
        );
        when(leaderboardService.getTopPlayers(10)).thenReturn(expected);

        ResponseEntity<List<LeaderboardEntryDto>> response = controller.getLeaderboard(10);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(expected);
    }

    @Test
    @DisplayName("GET /games/recent returns recent completed games")
    void testGetRecentGames() {
        List<RecentGameDto> expected = List.of(
                new RecentGameDto(UUID.randomUUID(), "XK92TZ", "FINISHED", 3, 3, 2, "Alice", 1200, "dragon", LocalDateTime.now())
        );
        when(leaderboardService.getRecentGames(10)).thenReturn(expected);

        ResponseEntity<List<RecentGameDto>> response = controller.getRecentGames(10);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(expected);
    }
}
