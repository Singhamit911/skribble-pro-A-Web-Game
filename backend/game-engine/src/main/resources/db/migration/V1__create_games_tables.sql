CREATE TABLE games (
    id          UUID PRIMARY KEY,
    room_id     UUID NOT NULL,
    room_code   VARCHAR(6) NOT NULL,
    status      VARCHAR(20) DEFAULT 'IN_PROGRESS' NOT NULL,
    started_at  TIMESTAMP WITHOUT TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
    ended_at    TIMESTAMP WITHOUT TIME ZONE
);

CREATE INDEX idx_games_room_code ON games(room_code);

CREATE TABLE game_rounds (
    id              UUID PRIMARY KEY,
    game_id         UUID NOT NULL,
    round_number    INT NOT NULL,
    drawer_guest_id VARCHAR(36) NOT NULL,
    drawer_name     VARCHAR(50) NOT NULL,
    word            VARCHAR(100) NOT NULL,
    started_at      TIMESTAMP WITHOUT TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
    ended_at        TIMESTAMP WITHOUT TIME ZONE,
    CONSTRAINT fk_game_rounds_game FOREIGN KEY (game_id) REFERENCES games(id) ON DELETE CASCADE
);

CREATE INDEX idx_game_rounds_game_id ON game_rounds(game_id);

CREATE TABLE game_scores (
    id              UUID PRIMARY KEY,
    game_id         UUID NOT NULL,
    guest_id        VARCHAR(36) NOT NULL,
    guest_name      VARCHAR(50) NOT NULL,
    color           VARCHAR(7) NOT NULL,
    score           INT DEFAULT 0 NOT NULL,
    correct_guesses INT DEFAULT 0 NOT NULL,
    CONSTRAINT fk_game_scores_game FOREIGN KEY (game_id) REFERENCES games(id) ON DELETE CASCADE
);

CREATE INDEX idx_game_scores_game_id ON game_scores(game_id);
