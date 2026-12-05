import React from 'react';

export default function RoundRevealOverlay({ word, timeLeft, scores = [], currentRound, totalRounds }) {
  return (
    <div className="absolute inset-0 z-20 bg-slate-950/85 backdrop-blur-md flex flex-col items-center justify-center p-6 text-center rounded-2xl">
      <div className="text-xs font-bold uppercase tracking-widest text-slate-400 mb-1">
        Round {currentRound} of {totalRounds} Complete
      </div>

      <div className="text-sm text-slate-300 mb-2">The secret word was:</div>
      <div className="px-6 py-2.5 rounded-2xl bg-emerald-500/20 border border-emerald-400/50 text-3xl font-black tracking-widest text-emerald-300 uppercase shadow-lg mb-6">
        {word || '???'}
      </div>

      {scores && scores.length > 0 && (
        <div className="w-full max-w-xs space-y-1.5 mb-5">
          {scores.slice(0, 3).map((entry, idx) => (
            <div
              key={entry.guestId}
              className="flex items-center justify-between px-3 py-1.5 rounded-lg bg-slate-800/80 border border-slate-700 text-xs"
            >
              <div className="flex items-center gap-2">
                <span className="font-mono font-bold text-slate-400">#{idx + 1}</span>
                <span
                  className="w-2.5 h-2.5 rounded-full inline-block"
                  style={{ backgroundColor: entry.color || '#4ECDC4' }}
                />
                <span className="font-bold text-white">{entry.name}</span>
              </div>
              <span className="font-mono font-bold text-emerald-400">{entry.score} pts</span>
            </div>
          ))}
        </div>
      )}

      <div className="text-xs text-amber-300 font-semibold">
        {currentRound < totalRounds
          ? `Next turn starts in ${timeLeft}s...`
          : `Showing final results in ${timeLeft}s...`}
      </div>
    </div>
  );
}
