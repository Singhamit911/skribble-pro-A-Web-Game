package com.skribblepro.game.repository;

import com.skribblepro.game.model.Game;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface GameRepository extends JpaRepository<Game, UUID> {
    List<Game> findByStatusOrderByEndedAtDesc(String status, Pageable pageable);
}
