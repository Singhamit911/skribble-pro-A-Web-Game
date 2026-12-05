import React from 'react';

export default function ScoreboardSidebar({ players = [], drawerGuestId, currentGuestId }) {
  return (
    <aside className="bg-slate-800/80 border border-slate-700 rounded-2xl p-4 shadow-xl flex flex-col h-full">
      <div className="flex items-center justify-between pb-3 mb-3 border-b border-slate-700/80">
        <h3 className="text-xs font-bold uppercase tracking-wider text-slate-300">Players</h3>
        <span className="text-[11px] font-mono text-slate-400">{players.length}</span>
      </div>

      <div className="space-y-2 overflow-y-auto flex-1">
        {players.map((player, idx) => {
          const isDrawer = player.guestId === drawerGuestId;
          const isMe = player.guestId === currentGuestId;
          return (
            <div
              key={player.guestId}
              className={`p-2.5 rounded-xl border flex items-center gap-2.5 transition ${
                player.hasGuessed
                  ? 'bg-emerald-500/10 border-emerald-500/40'
                  : isDrawer
                    ? 'bg-amber-500/10 border-amber-500/40'
                    : isMe
                      ? 'bg-slate-900/90 border-slate-600'
                      : 'bg-slate-900/50 border-slate-800'
              }`}
            >
              <span className="text-[11px] font-mono font-bold text-slate-500 w-4">#{idx + 1}</span>

              <div
                className="w-8 h-8 rounded-full flex items-center justify-center text-white font-bold text-xs shrink-0 shadow"
                style={{ backgroundColor: player.color || '#FF6B6B' }}
              >
                {player.name ? player.name.charAt(0).toUpperCase() : '?'}
              </div>

              <div className="min-w-0 flex-1">
                <div className="flex items-center gap-1">
                  <span className="text-xs font-bold text-white truncate">{player.name}</span>
                  {isMe && <span className="text-[10px] text-emerald-400 font-bold">(You)</span>}
                </div>
                <div className="text-[11px] font-mono text-emerald-400 font-semibold">
                  {player.score || 0} pts
                </div>
              </div>

              <div className="text-sm shrink-0" title={isDrawer ? 'Drawing' : player.hasGuessed ? 'Guessed' : ''}>
                {isDrawer ? '✏️' : player.hasGuessed ? '✅' : ''}
              </div>
            </div>
          );
        })}

        {players.length === 0 && (
          <div className="text-xs text-slate-500 text-center py-6">Waiting for player list...</div>
        )}
      </div>
    </aside>
  );
}
