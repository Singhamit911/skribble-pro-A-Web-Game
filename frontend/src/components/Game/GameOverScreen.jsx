import { Avatar } from '../Studio';
import { Trophy, Crown, Play } from 'lucide-react';
import React from 'react';
import { Link } from 'react-router-dom';

const MEDALS = ['🥇', '🥈', '🥉'];
const CONFETTI_COLORS = ['#10B981', '#F59E0B', '#06B6D4', '#EC4899', '#8B5CF6', '#F97316'];
const CONFETTI_PIECES = Array.from({ length: 18 }, (_, i) => ({
  id: i,
  left: `${(i * 5.5 + 3) % 96}%`,
  color: CONFETTI_COLORS[i % CONFETTI_COLORS.length],
  delay: `${(i % 6) * 0.35}s`,
  duration: `${2.8 + (i % 4) * 0.45}s`
}));

export default function GameOverScreen({ scores = [], rounds = [], roomCode, lastWord, endReason = '' }) {
  const winner = scores.length > 0 ? scores[0] : null;
  const showConfetti = Boolean(winner && !endReason);

  return (
    <div className="content results relative overflow-hidden text-center">
      {showConfetti && (
        <div aria-hidden="true" className="absolute inset-0 overflow-hidden pointer-events-none">
          {CONFETTI_PIECES.map((piece) => (
            <span
              key={piece.id}
              className="confetti-piece"
              style={{
                left: piece.left,
                backgroundColor: piece.color,
                animationDelay: piece.delay,
                animationDuration: piece.duration
              }}
            />
          ))}
        </div>
      )}

      <div className="relative stack">
        <div>
          <Trophy className="award"/>
          <h1>Game Over!</h1>
          {endReason && <p>{endReason}</p>}
          {lastWord && <p>Final word: <strong className="accent uppercase">{lastWord}</strong></p>}
        </div>
        {winner && <h3 className="champion">
          <Avatar color={winner.color}/><Crown/> Champion <span>{winner.name} · {winner.score} pts</span>
        </h3>}
        <div className="pair text-left">
          <section className="panel">
            <h2>Final scores</h2>
            {scores.map((entry, idx) => (
              <div className="result" key={entry.guestId}>
                {MEDALS[idx] || '#' + (idx+1)} <Avatar color={entry.color}/>
                <div className="grow"><strong>{entry.name}</strong>
                  <small>{entry.correctGuesses || 0} correct {entry.correctGuesses === 1 ? 'guess' : 'guesses'}</small>
                </div>
                <strong>{entry.score}</strong>
              </div>
            ))}
          </section>
          {Array.isArray(rounds) && rounds.length > 0 && <section className="panel recap">
            <h2>Round Recap</h2>
            {rounds.map(r => (
              <div key={r.roundNumber + '-' + r.drawerGuestId} className="result">
                R{r.roundNumber}
                <Avatar color={scores.find(p => p.guestId === r.drawerGuestId)?.color}/>
                <span className="grow">{r.drawerName}</span>
                <strong className="accent uppercase">{r.word}</strong>
              </div>
            ))}
          </section>}
        </div>
        <div className="actions justify-center">
          {roomCode && <Link to={'/room/' + roomCode} className="primary"><Play/> Play Again</Link>}
          <Link to="/lobby" className="outline-btn">New Room</Link>
          <Link to="/leaderboard" className="outline-btn"><Trophy/> Leaderboard</Link>
        </div>
      </div>
    </div>
  );
}
