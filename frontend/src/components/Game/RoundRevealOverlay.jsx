import { Avatar } from '../Studio';
import React from 'react';

export default function RoundRevealOverlay({ word, timeLeft, scores = [], currentRound, totalRounds }) {
  return (
    <div className="scene reveal">
      <span>Round {currentRound} of {totalRounds} complete</span>
      <h3>The secret word was</h3>
      <h1>{word || '???'}</h1>
      {scores?.slice(0,3).map((entry, idx) => (
        <div className="result" key={entry.guestId}>
          #{idx + 1} <Avatar color={entry.color}/> <span className="grow">{entry.name}</span>
          <strong>{entry.score} pts</strong>
        </div>
      ))}
      <b>{currentRound < totalRounds ? 'Next turn starts in ' : 'Showing final results in '}{timeLeft}s...</b>
    </div>
  );
}
