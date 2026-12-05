package com.skribblepro.game.repository;

import com.skribblepro.game.model.GameRound;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface GameRoundRepository extends JpaRepository<GameRound, UUID> {
    List<GameRound> findByGameIdOrderByRoundNumberAsc(UUID gameId);
}
