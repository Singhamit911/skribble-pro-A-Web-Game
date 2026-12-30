package com.skribblepro.game.service;

import com.skribblepro.dto.game.LeaderboardEntryDto;
import com.skribblepro.dto.game.RecentGameDto;
import com.skribblepro.game.model.Game;
import com.skribblepro.game.model.GameScore;
import com.skribblepro.game.repository.GameRepository;
import com.skribblepro.game.repository.GameScoreRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class LeaderboardService {

    private static final Logger log = LoggerFactory.getLogger(LeaderboardService.class);
    public static final String LEADERBOARD_KEY = "leaderboard:alltime";
    public static final String LEADERBOARD_NAMES_KEY = "leaderboard:names";

    private final StringRedisTemplate redisTemplate;
    private final GameRepository gameRepository;
    private final GameScoreRepository gameScoreRepository;

    public LeaderboardService(StringRedisTemplate redisTemplate,
                              GameRepository gameRepository,
                              GameScoreRepository gameScoreRepository) {
        this.redisTemplate = redisTemplate;
        this.gameRepository = gameRepository;
        this.gameScoreRepository = gameScoreRepository;
    }

    public List<LeaderboardEntryDto> getTopPlayers(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        try {
            ZSetOperations<String, String> zSetOps = redisTemplate.opsForZSet();
            if (zSetOps == null) {
                return List.of();
            }

            Set<ZSetOperations.TypedTuple<String>> tuples =
                    zSetOps.reverseRangeWithScores(LEADERBOARD_KEY, 0, safeLimit - 1);
            if (tuples == null || tuples.isEmpty()) {
                return List.of();
            }

            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            List<LeaderboardEntryDto> entries = new ArrayList<>(tuples.size());
            int rank = 1;
            for (ZSetOperations.TypedTuple<String> tuple : tuples) {
                String member = tuple.getValue();
                if (member == null || member.isBlank()) {
                    continue;
                }
                Object storedName = hashOps != null ? hashOps.get(LEADERBOARD_NAMES_KEY, member) : null;
                String displayName = (storedName instanceof String s && !s.isBlank()) ? s : member;
                int score = tuple.getScore() != null ? (int) Math.round(tuple.getScore()) : 0;
                entries.add(new LeaderboardEntryDto(rank++, member, displayName, score));
            }
            return entries;
        } catch (Exception ex) {
            log.warn("Failed to read all-time leaderboard from Redis: {}", ex.getMessage());
            return List.of();
        }
    }

    public List<RecentGameDto> getRecentGames(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        List<Game> finishedGames = gameRepository.findByStatusOrderByEndedAtDesc(
                "FINISHED", PageRequest.of(0, safeLimit)
        );
        if (finishedGames == null || finishedGames.isEmpty()) {
            return List.of();
        }

        List<UUID> gameIds = finishedGames.stream()
                .map(Game::getId)
                .toList();

        List<GameScore> allScores = gameScoreRepository.findByGameIdInOrderByScoreDesc(gameIds);
        Map<UUID, List<GameScore>> scoresByGameId = new HashMap<>();
        if (allScores != null) {
            for (GameScore score : allScores) {
                scoresByGameId.computeIfAbsent(score.getGameId(), ignored -> new ArrayList<>()).add(score);
            }
        }

        List<RecentGameDto> result = new ArrayList<>(finishedGames.size());
        for (Game game : finishedGames) {
            List<GameScore> gameScores = scoresByGameId.getOrDefault(game.getId(), List.of());
            GameScore winner = !gameScores.isEmpty() ? gameScores.get(0) : null;
            int totalRounds = game.getTotalRounds() > 0 ? game.getTotalRounds() : Math.max(1, game.getCurrentRound());

            result.add(new RecentGameDto(
                    game.getId(),
                    game.getRoomCode(),
                    game.getStatus(),
                    Math.max(1, game.getCurrentRound()),
                    totalRounds,
                    gameScores.size(),
                    winner != null ? winner.getGuestName() : null,
                    winner != null ? winner.getScore() : 0,
                    game.getFinalWord(),
                    game.getEndedAt()
            ));
        }
        return result;
    }
}
