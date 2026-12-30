import { Mascot } from '../Studio';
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
      {phase === 'DRAWING' && <div className="caption">
        {isDrawer ? 'You are the drawer!' : 'Watching ' + (drawerName || 'Drawer') + ' draw...'}
      </div>}
      {errorMessage && <p className="error" role="alert">{errorMessage}</p>}
      <div className={'board ' + (phase === 'DRAWING' ? '' : 'interlude')}>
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

        {!isDrawer && phase === 'PICKING' && (
          <div className="scene thinking">
            <Mascot/><h3>{drawerName || 'Drawer'} is choosing a word...</h3>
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
