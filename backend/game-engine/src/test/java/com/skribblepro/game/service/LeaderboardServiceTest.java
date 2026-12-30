package com.skribblepro.game.service;

import com.skribblepro.dto.game.LeaderboardEntryDto;
import com.skribblepro.dto.game.RecentGameDto;
import com.skribblepro.game.model.Game;
import com.skribblepro.game.model.GameScore;
import com.skribblepro.game.repository.GameRepository;
import com.skribblepro.game.repository.GameScoreRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LeaderboardServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ZSetOperations<String, String> zSetOperations;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameScoreRepository gameScoreRepository;

    private LeaderboardService leaderboardService;

    @BeforeEach
    void setUp() {
        leaderboardService = new LeaderboardService(redisTemplate, gameRepository, gameScoreRepository);
    }

    @Test
    @DisplayName("getTopPlayers resolves display names from leaderboard:names and keeps identical names separate by guestId")
    void testGetTopPlayers() {
        Set<ZSetOperations.TypedTuple<String>> tuples = new LinkedHashSet<>();
        tuples.add(ZSetOperations.TypedTuple.of("guest-a", 1000.0));
        tuples.add(ZSetOperations.TypedTuple.of("guest-b", 100.0));

        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(zSetOperations.reverseRangeWithScores("leaderboard:alltime", 0, 9)).thenReturn(tuples);
        when(hashOperations.get("leaderboard:names", "guest-a")).thenReturn("Robin");
        when(hashOperations.get("leaderboard:names", "guest-b")).thenReturn("Robin");

        List<LeaderboardEntryDto> entries = leaderboardService.getTopPlayers(10);

        assertThat(entries).hasSize(2);
        assertThat(entries.get(0)).isEqualTo(new LeaderboardEntryDto(1, "guest-a", "Robin", 1000));
        assertThat(entries.get(1)).isEqualTo(new LeaderboardEntryDto(2, "guest-b", "Robin", 100));
    }

    @Test
    @DisplayName("getTopPlayers returns empty list gracefully when Redis errors")
    void testGetTopPlayersRedisFailure() {
        when(redisTemplate.opsForZSet()).thenThrow(new RuntimeException("Redis unavailable"));

        assertThat(leaderboardService.getTopPlayers(10)).isEmpty();
    }

    @Test
    @DisplayName("getRecentGames returns finished games with winner and player count via batch query")
    void testGetRecentGames() {
        UUID game1Id = UUID.randomUUID();
        UUID game2Id = UUID.randomUUID();

        Game g1 = new Game(game1Id, UUID.randomUUID(), "XK92TZ");
        g1.setStatus("FINISHED");
        g1.setCurrentRound(3);
        g1.setTotalRounds(3);
        g1.setFinalWord("lantern");
        g1.setEndedAt(LocalDateTime.now());

        Game g2 = new Game(game2Id, UUID.randomUUID(), "AB12CD");
        g2.setStatus("FINISHED");
        g2.setCurrentRound(1);
        g2.setTotalRounds(3);
        g2.setFinalWord("pizza");
        g2.setEndedAt(LocalDateTime.now().minusMinutes(5));

        GameScore s1 = new GameScore(game1Id, "g1", "Alice", "#FF6B6B", 1200, 2);
        GameScore s2 = new GameScore(game1Id, "g2", "Bob", "#4ECDC4", 800, 1);
        GameScore s3 = new GameScore(game2Id, "g3", "Charlie", "#06B6D4", 600, 1);

        when(gameRepository.findByStatusOrderByEndedAtDesc(eq("FINISHED"), eq(PageRequest.of(0, 10))))
                .thenReturn(List.of(g1, g2));
        when(gameScoreRepository.findByGameIdInOrderByScoreDesc(List.of(game1Id, game2Id)))
                .thenReturn(List.of(s1, s2, s3));

        List<RecentGameDto> recent = leaderboardService.getRecentGames(10);

        assertThat(recent).hasSize(2);
        assertThat(recent.get(0).roomCode()).isEqualTo("XK92TZ");
        assertThat(recent.get(0).playerCount()).isEqualTo(2);
        assertThat(recent.get(0).winnerName()).isEqualTo("Alice");
        assertThat(recent.get(0).winnerScore()).isEqualTo(1200);
        assertThat(recent.get(0).finalWord()).isEqualTo("lantern");

        assertThat(recent.get(1).roomCode()).isEqualTo("AB12CD");
        assertThat(recent.get(1).playerCount()).isEqualTo(1);
        assertThat(recent.get(1).winnerName()).isEqualTo("Charlie");
    }
}
