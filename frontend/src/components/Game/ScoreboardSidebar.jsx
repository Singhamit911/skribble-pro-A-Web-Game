import { Avatar } from '../Studio';
import { Pencil, CheckCircle2 } from 'lucide-react';
import React from 'react';

export default function ScoreboardSidebar({ players = [], drawerGuestId, currentGuestId }) {
  return (
    <aside className="panel scoreboard" aria-label="Players">
      <h3>Players ({players.length})</h3>
      {players.map(player => (
        <div className="person" key={player.guestId} title={player.name} aria-current={player.guestId === currentGuestId ? 'true' : undefined}>
          <Avatar color={player.color}/>
          <strong>{player.guestId === currentGuestId ? <>
            <span className="full-name">{player.name} (You)</span><span className="short-name">You</span>
          </> : player.name}</strong>
          <small>{player.score || 0} pts</small>
          {player.guestId === drawerGuestId ? <Pencil aria-label="Drawing"/> :
            player.hasGuessed && <CheckCircle2 className="ready" aria-label="Guessed"/>}
        </div>
      ))}
      {!players.length && <p>Waiting for player list...</p>}
    </aside>
  );
}
