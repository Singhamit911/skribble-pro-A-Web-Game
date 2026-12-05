import React, { useState, useRef, useEffect } from 'react';

export default function ChatPanel({ messages = [], isDrawer, hasGuessed, phase, onSendGuess }) {
  const [guess, setGuess] = useState('');
  const bottomRef = useRef(null);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages]);

  const inputDisabled = isDrawer || hasGuessed || phase !== 'DRAWING';

  const placeholder = isDrawer
    ? 'You are drawing!'
    : hasGuessed
      ? 'You guessed it! 🎉'
      : phase !== 'DRAWING'
        ? 'Waiting for drawing...'
        : 'Type your guess...';

  const handleSubmit = (e) => {
    e.preventDefault();
    const trimmed = guess.trim();
    if (!trimmed || inputDisabled) return;
    const sent = onSendGuess(trimmed);
    if (sent !== false) {
      setGuess('');
    }
  };

  return (
    <aside className="bg-slate-800/80 border border-slate-700 rounded-2xl p-4 shadow-xl flex flex-col h-[460px]">
      <div className="flex items-center justify-between pb-3 mb-3 border-b border-slate-700/80">
        <h3 className="text-xs font-bold uppercase tracking-wider text-slate-300">Guesses &amp; Chat</h3>
        <span className="text-[10px] text-slate-500">Live</span>
      </div>

      <div className="flex-1 overflow-y-auto space-y-2 pr-1 text-xs">
        {messages.map((msg, idx) => {
          if (msg.type === 'SUCCESS') {
            return (
              <div
                key={idx}
                className="px-3 py-2 rounded-xl bg-emerald-500/15 border border-emerald-500/30 text-emerald-300 font-bold"
              >
                ✅ {msg.text}{' '}
                {msg.pointsAwarded > 0 && (
                  <span className="text-emerald-200 font-mono">+{msg.pointsAwarded} pts</span>
                )}
              </div>
            );
          }

          if (msg.type === 'CLOSE') {
            return (
              <div
                key={idx}
                className="px-3 py-2 rounded-xl bg-amber-500/15 border border-amber-500/30 text-amber-300 font-semibold"
              >
                💡 {msg.text}
              </div>
            );
          }

          if (msg.type === 'SYSTEM') {
            return (
              <div
                key={idx}
                className="px-3 py-2 rounded-xl bg-slate-800 border border-slate-600/80 text-slate-300 font-medium text-center"
              >
                🔔 {msg.text}
              </div>
            );
          }

          return (
            <div key={idx} className="px-2.5 py-1.5 rounded-lg bg-slate-900/60 text-slate-200 break-words">
              <span className="font-bold mr-1.5" style={{ color: msg.senderColor || '#4ECDC4' }}>
                {msg.senderName}:
              </span>
              <span>{msg.text}</span>
            </div>
          );
        })}

        {messages.length === 0 && (
          <div className="text-slate-500 text-center py-8">
            Guesses will appear here once drawing starts!
          </div>
        )}
        <div ref={bottomRef} />
      </div>

      <form onSubmit={handleSubmit} className="mt-3 pt-3 border-t border-slate-700/80">
        <div className="flex gap-2">
          <input
            type="text"
            value={guess}
            onChange={(e) => setGuess(e.target.value)}
            disabled={inputDisabled}
            placeholder={placeholder}
            maxLength={60}
            className="flex-1 px-3 py-2 rounded-xl bg-slate-900 border border-slate-700 text-white text-xs placeholder-slate-500 focus:outline-none focus:ring-2 focus:ring-emerald-400 disabled:opacity-50 disabled:cursor-not-allowed"
          />
          <button
            type="submit"
            disabled={inputDisabled || !guess.trim()}
            className="px-3 py-2 rounded-xl text-xs font-bold bg-emerald-400 text-slate-950 hover:bg-emerald-300 disabled:opacity-40 disabled:cursor-not-allowed transition"
          >
            Send
          </button>
        </div>
      </form>
    </aside>
  );
}
