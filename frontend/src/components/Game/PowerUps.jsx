import { Snowflake, Shield, Lightbulb, Eraser, Spline } from 'lucide-react';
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
    <section aria-label="Sabotage Power-Ups" className="panel powers">
      {alertBanner?.message && <p role="status" className="accent">{alertBanner.message}</p>}
      <div className="spread">
        <strong>{isDrawer ? 'Drawer Power-Ups' : 'Sabotage Attacks'}</strong>
        {isDrawer ? <small>1 Use Each / Turn</small> :
          <small data-testid="sabotage-token-badge">Tokens: {tokensRemaining}/{maxTokens}</small>}
      </div>
      <div className="choices">
        {isDrawer ? <>
          <button
            type="button"
            disabled={!shieldAvailable}
            onClick={() => onUsePowerUp('SHIELD')}
            className="shield"
            title="Activate a 6-second shield that absorbs guesser sabotage attacks"
          >
            <Shield/>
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
            className="hint"
            title="Reveal one unguessed letter in the word blanks"
          >
            <Lightbulb/>
            <span>{hintAvailable ? 'Reveal Hint' : 'Hint Used'}</span>
          </button>
        </> : <>
          <button
            type="button"
            disabled={freezeDisabled}
            onClick={() => onUsePowerUp('FREEZE')}
            className="freeze"
            title="Lock the drawer's canvas for 3 seconds (10s immunity afterward)"
          >
            <Snowflake/>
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
            className="erase"
            title="Erase a random chunk of the canvas (8s global cooldown)"
          >
            <Eraser/>
            <span>{eraseCooldown > 0 ? `Wait (${eraseCooldown}s)` : 'Erase'}</span>
          </button>

          <button
            type="button"
            disabled={fakeLinesDisabled}
            onClick={() => onUsePowerUp('FAKE_LINES')}
            className="lines"
            title="Inject 5 thin gray distractor strokes onto the canvas"
          >
            <Spline/>
            <span>Fake Lines</span>
          </button>
        </>}
      </div>
    </section>
  );
}
