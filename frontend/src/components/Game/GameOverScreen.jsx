import React from 'react';
import { Link } from 'react-router-dom';

const MEDALS = ['🥇', '🥈', '🥉'];

export default function GameOverScreen({ scores = [], roomCode, lastWord, endReason = '' }) {
  const winner = scores.length > 0 ? scores[0] : null;

  return (
    <div className="w-full max-w-2xl mx-auto bg-slate-800/90 border border-slate-700 rounded-3xl p-8 text-center shadow-2xl backdrop-blur-sm">
      <div className="text-5xl mb-3">🏆</div>
      <h2 className="text-3xl font-black text-white mb-1">Game Over!</h2>
      {endReason && (
        <div className="mt-2 mb-3 inline-block px-4 py-1.5 rounded-xl bg-amber-500/15 border border-amber-500/30 text-amber-300 text-xs font-semibold">
          {endReason}
        </div>
      )}
      {lastWord && (
        <p className="text-xs text-slate-400 mb-4">
          Final word: <strong className="text-emerald-400 uppercase">{lastWord}</strong>
        </p>
      )}

      {winner && (
        <div className="mb-6 p-4 rounded-2xl bg-amber-500/10 border border-amber-400/30">
          <div className="text-xs font-bold uppercase tracking-widest text-amber-300 mb-1">Champion</div>
          <div className="text-xl font-black text-white">
            {winner.name} — <span className="text-amber-300">{winner.score} pts</span>
          </div>
        </div>
      )}

      <div className="space-y-2 mb-8 text-left">
        {scores.map((entry, idx) => (
          <div
            key={entry.guestId}
            className="flex items-center justify-between px-4 py-3 rounded-xl bg-slate-900/80 border border-slate-700/80"
          >
            <div className="flex items-center gap-3">
              <span className="text-lg w-6 text-center">{MEDALS[idx] || `#${idx + 1}`}</span>
              <div
                className="w-8 h-8 rounded-full flex items-center justify-center text-white font-bold text-sm"
                style={{ backgroundColor: entry.color || '#FF6B6B' }}
              >
                {entry.name ? entry.name.charAt(0).toUpperCase() : '?'}
              </div>
              <div>
                <div className="font-bold text-white text-sm">{entry.name}</div>
                <div className="text-[11px] text-slate-400">
                  {entry.correctGuesses || 0} correct {entry.correctGuesses === 1 ? 'guess' : 'guesses'}
                </div>
              </div>
            </div>
            <div className="font-mono font-black text-lg text-emerald-400">{entry.score}</div>
          </div>
        ))}
      </div>

      <div className="flex flex-col sm:flex-row gap-3 justify-center">
        {roomCode && (
          <Link
            to={`/room/${roomCode}`}
            className="px-6 py-3 rounded-xl font-bold text-sm text-slate-950 bg-emerald-400 hover:bg-emerald-300 transition shadow-lg shadow-emerald-500/20"
          >
            Return to Room
          </Link>
        )}
        <Link
          to="/lobby"
          className="px-6 py-3 rounded-xl font-bold text-sm text-white bg-slate-700 hover:bg-slate-600 border border-slate-600 transition"
        >
          Back to Lobby
        </Link>
      </div>
    </div>
  );
}
