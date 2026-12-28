import React from 'react';

export default function PowerUps({
  isDrawer,
  phase,
  status,
  alertBanner,
  onUsePowerUp
}) {
  if (phase !== 'DRAWING') {
    return null;
  }

  const tokensRemaining = status?.tokensRemaining ?? 0;
  const maxTokens = status?.maxTokens ?? 2;
  const shieldAvailable = Boolean(status?.shieldAvailable);
  const hintAvailable = Boolean(status?.hintAvailable);
  const freezeRemaining = status?.freezeRemainingSeconds ?? 0;
  const shieldRemaining = status?.shieldRemainingSeconds ?? 0;
  const freezeImmunity = status?.freezeImmunitySeconds ?? 0;
  const eraseCooldown = status?.eraseCooldownSeconds ?? 0;

  const freezeDisabled = tokensRemaining <= 0 || freezeRemaining > 0 || freezeImmunity > 0;
  const eraseDisabled = tokensRemaining <= 0 || eraseCooldown > 0;
  const fakeLinesDisabled = tokensRemaining <= 0;

  return (
    <section
      aria-label="Sabotage Power-Ups"
      className="bg-slate-800/85 border border-slate-700 rounded-2xl p-3.5 shadow-xl space-y-3"
    >
      {/* Power-up Event Banner */}
      {alertBanner?.message && (
        <div
          className={`px-3 py-2 rounded-xl text-xs font-bold flex items-center gap-2 border transition ${
            alertBanner.type === 'SHIELD_BLOCKED' || alertBanner.type === 'SHIELD_ACTIVATED'
              ? 'bg-amber-500/15 border-amber-400/40 text-amber-200'
              : alertBanner.type === 'FREEZE'
                ? 'bg-sky-500/15 border-sky-400/40 text-sky-200'
                : alertBanner.type === 'HINT'
                  ? 'bg-emerald-500/15 border-emerald-400/40 text-emerald-200'
                  : 'bg-purple-500/15 border-purple-400/40 text-purple-200'
          }`}
        >
          <span>
            {alertBanner.type === 'FREEZE'
              ? '❄️'
              : alertBanner.type === 'ERASE'
                ? '🧹'
                : alertBanner.type === 'FAKE_LINES'
                  ? '✏️'
                  : alertBanner.type === 'HINT'
                    ? '💡'
                    : '🛡️'}
          </span>
          <span>{alertBanner.message}</span>
        </div>
      )}

      {isDrawer ? (
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <span className="text-xs font-bold uppercase tracking-wider text-slate-300">
              Drawer Power-Ups
            </span>
            <span className="text-[11px] px-2 py-0.5 rounded-full bg-amber-500/15 border border-amber-500/30 text-amber-300 font-semibold">
              1 Use Each / Turn
            </span>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              disabled={!shieldAvailable}
              onClick={() => onUsePowerUp('SHIELD')}
              className={`px-3.5 py-2 rounded-xl text-xs font-bold border transition flex items-center gap-1.5 ${
                shieldRemaining > 0
                  ? 'bg-amber-500/25 border-amber-400 text-amber-200 cursor-not-allowed'
                  : shieldAvailable
                    ? 'bg-amber-500/15 hover:bg-amber-500/25 border-amber-500/40 text-amber-300 cursor-pointer'
                    : 'bg-slate-900/60 border-slate-700 text-slate-500 cursor-not-allowed opacity-60'
              }`}
              title="Activate a 6-second shield that absorbs guesser sabotage attacks"
            >
              <span>🛡️</span>
              <span>
                {shieldRemaining > 0
                  ? `Shield (${shieldRemaining}s)`
                  : shieldAvailable
                    ? 'Shield (6s)'
                    : 'Shield Used'}
              </span>
            </button>

            <button
              type="button"
              disabled={!hintAvailable}
              onClick={() => onUsePowerUp('HINT')}
              className={`px-3.5 py-2 rounded-xl text-xs font-bold border transition flex items-center gap-1.5 ${
                hintAvailable
                  ? 'bg-emerald-500/15 hover:bg-emerald-500/25 border-emerald-500/40 text-emerald-300 cursor-pointer'
                  : 'bg-slate-900/60 border-slate-700 text-slate-500 cursor-not-allowed opacity-60'
              }`}
              title="Reveal one unguessed letter in the word blanks"
            >
              <span>💡</span>
              <span>{hintAvailable ? 'Reveal Hint' : 'Hint Used'}</span>
            </button>
          </div>
        </div>
      ) : (
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <span className="text-xs font-bold uppercase tracking-wider text-slate-300">
              Sabotage Attacks
            </span>
            <span
              data-testid="sabotage-token-badge"
              className={`text-[11px] font-mono font-bold px-2.5 py-0.5 rounded-full border ${
                tokensRemaining > 0
                  ? 'bg-emerald-500/15 border-emerald-500/40 text-emerald-300'
                  : 'bg-slate-900/70 border-slate-700 text-slate-500'
              }`}
            >
              Tokens: {tokensRemaining}/{maxTokens}
            </span>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              disabled={freezeDisabled}
              onClick={() => onUsePowerUp('FREEZE')}
              className={`px-3 py-2 rounded-xl text-xs font-bold border transition flex items-center gap-1.5 ${
                !freezeDisabled
                  ? 'bg-sky-500/15 hover:bg-sky-500/25 border-sky-400/40 text-sky-300 cursor-pointer'
                  : 'bg-slate-900/60 border-slate-700 text-slate-500 cursor-not-allowed opacity-60'
              }`}
              title="Lock the drawer's canvas for 3 seconds (10s immunity afterward)"
            >
              <span>❄️</span>
              <span>
                {freezeRemaining > 0
                  ? `Frozen (${freezeRemaining}s)`
                  : freezeImmunity > 0
                    ? `Immune (${freezeImmunity}s)`
                    : 'Freeze'}
              </span>
            </button>

            <button
              type="button"
              disabled={eraseDisabled}
              onClick={() => onUsePowerUp('ERASE')}
              className={`px-3 py-2 rounded-xl text-xs font-bold border transition flex items-center gap-1.5 ${
                !eraseDisabled
                  ? 'bg-rose-500/15 hover:bg-rose-500/25 border-rose-400/40 text-rose-300 cursor-pointer'
                  : 'bg-slate-900/60 border-slate-700 text-slate-500 cursor-not-allowed opacity-60'
              }`}
              title="Erase a random chunk of the canvas (8s global cooldown)"
            >
              <span>🧹</span>
              <span>{eraseCooldown > 0 ? `Wait (${eraseCooldown}s)` : 'Erase'}</span>
            </button>

            <button
              type="button"
              disabled={fakeLinesDisabled}
              onClick={() => onUsePowerUp('FAKE_LINES')}
              className={`px-3 py-2 rounded-xl text-xs font-bold border transition flex items-center gap-1.5 ${
                !fakeLinesDisabled
                  ? 'bg-purple-500/15 hover:bg-purple-500/25 border-purple-400/40 text-purple-300 cursor-pointer'
                  : 'bg-slate-900/60 border-slate-700 text-slate-500 cursor-not-allowed opacity-60'
              }`}
              title="Inject 5 thin gray distractor strokes onto the canvas"
            >
              <span>✏️</span>
              <span>Fake Lines</span>
            </button>
          </div>
        </div>
      )}
    </section>
  );
}
