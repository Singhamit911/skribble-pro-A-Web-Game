import React from 'react';

export default function WordPickModal({ choices = [], timeLeft = 15, onPickWord }) {
  return (
    <div className="absolute inset-0 z-20 bg-slate-950/85 backdrop-blur-md flex flex-col items-center justify-center p-6 text-center rounded-2xl">
      <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-amber-500/20 border border-amber-500/40 text-amber-300 text-xs font-bold mb-4">
        <span>⏳</span>
        <span>Pick a word ({timeLeft}s)</span>
      </div>

      <h2 className="text-2xl font-black text-white mb-2">It&apos;s Your Turn to Draw!</h2>
      <p className="text-xs text-slate-400 mb-6">
        Select one of the words below. Auto-picks when the timer runs out.
      </p>

      {choices && choices.length > 0 ? (
        <div className="flex flex-wrap items-center justify-center gap-3 w-full max-w-lg">
          {choices.map((word) => (
            <button
              key={word}
              type="button"
              onClick={() => onPickWord(word)}
              className="px-6 py-3.5 rounded-xl font-bold text-sm uppercase tracking-wider bg-slate-800 hover:bg-emerald-400 text-white hover:text-slate-950 border border-slate-600 hover:border-emerald-300 shadow-lg transition transform hover:-translate-y-0.5 cursor-pointer"
            >
              {word}
            </button>
          ))}
        </div>
      ) : (
        <div className="flex items-center gap-2 text-xs text-slate-400">
          <div className="w-4 h-4 border-2 border-emerald-400 border-t-transparent rounded-full animate-spin"></div>
          <span>Loading word choices...</span>
        </div>
      )}
    </div>
  );
}
