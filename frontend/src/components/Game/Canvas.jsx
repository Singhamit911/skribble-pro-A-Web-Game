import React, { useEffect } from 'react';
import useCanvas from '../../hooks/useCanvas';
import DrawingToolbar from './DrawingToolbar';

export default function Canvas({
  isDrawer,
  phase = 'DRAWING',
  currentRound = 1,
  roomCode,
  gameId,
  drawerName,
  freezeRemainingSeconds = 0,
  shieldRemainingSeconds = 0,
  sabotageEffect = null,
  children
}) {
  const isFrozen = phase === 'DRAWING' && freezeRemainingSeconds > 0;
  const isShielded = phase === 'DRAWING' && shieldRemainingSeconds > 0;

  const {
    canvasRef,
    startDrawing,
    draw,
    stopDrawing,
    color,
    setColor,
    brushSize,
    setBrushSize,
    isEraser,
    setIsEraser,
    sendClear,
    errorMessage
  } = useCanvas({
    isDrawer,
    phase,
    currentRound,
    roomCode,
    gameId,
    isFrozen,
    sabotageEffect
  });

  const canDraw = isDrawer && phase === 'DRAWING' && !isFrozen;

  // Initialize canvas background once mounted
  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#0F172A';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
  }, [canvasRef]);

  return (
    <div className="space-y-3 w-full">
      {/* Top Banner Status */}
      <div className="flex items-center justify-between text-xs font-semibold px-1 gap-2 flex-wrap">
        <div className="flex items-center gap-2 flex-wrap">
          {phase === 'PICKING' ? (
            <span className="px-3 py-1 rounded-full bg-amber-500/15 border border-amber-500/30 text-amber-300 flex items-center gap-1.5">
              <span>🤔</span>
              <span>
                {isDrawer ? 'Pick a word to begin drawing!' : `${drawerName || 'Drawer'} is choosing a word...`}
              </span>
            </span>
          ) : isDrawer ? (
            <span className="px-3 py-1 rounded-full bg-emerald-500/15 border border-emerald-500/30 text-emerald-400 flex items-center gap-1.5">
              <span>✏️</span>
              <span>You are the Drawer! Draw for everyone to guess.</span>
            </span>
          ) : (
            <span className="px-3 py-1 rounded-full bg-cyan-500/15 border border-cyan-500/30 text-cyan-400 flex items-center gap-1.5">
              <span>👀</span>
              <span>Watching <strong>{drawerName || 'Drawer'}</strong> draw...</span>
            </span>
          )}

          {isShielded && (
            <span className="px-3 py-1 rounded-full bg-amber-500/20 border border-amber-400/50 text-amber-200 flex items-center gap-1 animate-pulse">
              <span>🛡️</span>
              <span>Shielded ({shieldRemainingSeconds}s)</span>
            </span>
          )}

          {isFrozen && (
            <span className="px-3 py-1 rounded-full bg-sky-500/20 border border-sky-400/50 text-sky-200 flex items-center gap-1 animate-pulse">
              <span>❄️</span>
              <span>Frozen ({freezeRemainingSeconds}s)</span>
            </span>
          )}
        </div>

        {errorMessage && (
          <div className="px-3 py-1 rounded-full bg-red-500/20 border border-red-500/40 text-red-300 animate-bounce">
            ⚠️ {errorMessage}
          </div>
        )}
      </div>

      {/* Canvas Board + Phase & Sabotage Overlays */}
      <div
        className={`relative rounded-2xl overflow-hidden border-2 bg-slate-900 shadow-2xl transition-all duration-300 ${
          isFrozen
            ? 'border-sky-400 shadow-sky-500/30 ring-2 ring-sky-400/40'
            : isShielded
              ? 'border-amber-400 shadow-amber-500/30 ring-2 ring-amber-400/50'
              : 'border-slate-700'
        }`}
      >
        <canvas
          ref={canvasRef}
          width={800}
          height={500}
          onMouseDown={startDrawing}
          onMouseMove={draw}
          onMouseUp={stopDrawing}
          onMouseLeave={stopDrawing}
          onTouchStart={startDrawing}
          onTouchMove={draw}
          onTouchEnd={stopDrawing}
          className={`w-full aspect-[16/10] block touch-none ${
            canDraw ? 'cursor-crosshair' : 'pointer-events-none cursor-not-allowed select-none'
          }`}
        />

        {/* Freeze Ice Lock Overlay */}
        {isFrozen && (
          <div className="absolute inset-0 bg-sky-500/15 backdrop-blur-[2px] pointer-events-none flex items-center justify-center">
            <div className="px-5 py-3 rounded-2xl bg-slate-950/85 border border-sky-400/60 shadow-2xl text-center">
              <div className="text-2xl mb-0.5">❄️</div>
              <div className="text-xs font-black uppercase tracking-widest text-sky-300">
                Canvas Frozen • {freezeRemainingSeconds}s
              </div>
              <div className="text-[11px] text-slate-300 mt-0.5">
                {isDrawer ? 'Your brush is locked temporarily!' : `${drawerName || 'Drawer'} is frozen!`}
              </div>
            </div>
          </div>
        )}

        {/* Golden Shield Aura Overlay */}
        {isShielded && !isFrozen && (
          <div className="absolute inset-0 border-4 border-amber-400/50 rounded-2xl pointer-events-none">
            <div className="absolute top-3 left-3 px-3 py-1 rounded-full bg-amber-500/20 border border-amber-400/50 text-amber-200 text-[11px] font-bold backdrop-blur-sm">
              🛡️ Sabotage Shield Active ({shieldRemainingSeconds}s)
            </div>
          </div>
        )}

        {/* Overlay Modals (Word Pick or Round Reveal) */}
        {children}

        {/* Guesser Overlay Indicator */}
        {!isDrawer && phase === 'DRAWING' && (
          <div className="absolute bottom-3 right-3 px-2.5 py-1 rounded-lg bg-slate-950/70 border border-slate-800 text-[11px] text-slate-400 pointer-events-none backdrop-blur-sm">
            Live Streamed • Guessing Mode
          </div>
        )}
      </div>

      {/* Drawing Toolbar (Active Drawer Only while DRAWING) */}
      {isDrawer && phase === 'DRAWING' && (
        <DrawingToolbar
          color={color}
          setColor={setColor}
          brushSize={brushSize}
          setBrushSize={setBrushSize}
          isEraser={isEraser}
          setIsEraser={setIsEraser}
          onClear={sendClear}
          disabled={isFrozen}
        />
      )}
    </div>
  );
}
