package com.skribblepro.game.repository;

import com.skribblepro.game.model.GameScore;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface GameScoreRepository extends JpaRepository<GameScore, UUID> {
    List<GameScore> findByGameIdOrderByScoreDesc(UUID gameId);
    List<GameScore> findByGameIdInOrderByScoreDesc(List<UUID> gameIds);
}
