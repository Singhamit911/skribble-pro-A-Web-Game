import React, { useEffect } from 'react';
import useCanvas from '../../hooks/useCanvas';
import DrawingToolbar from './DrawingToolbar';

export default function Canvas({ isDrawer, phase = 'DRAWING', currentRound = 1, roomCode, gameId, drawerName, children }) {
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
  } = useCanvas({ isDrawer, phase, currentRound, roomCode, gameId });

  const canDraw = isDrawer && phase === 'DRAWING';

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
      <div className="flex items-center justify-between text-xs font-semibold px-1">
        <div className="flex items-center gap-2">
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
        </div>

        {errorMessage && (
          <div className="px-3 py-1 rounded-full bg-red-500/20 border border-red-500/40 text-red-300 animate-bounce">
            ⚠️ {errorMessage}
          </div>
        )}
      </div>

      {/* Canvas Board + Phase Overlays */}
      <div className="relative rounded-2xl overflow-hidden border-2 border-slate-700 bg-slate-900 shadow-2xl">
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

        {/* Overlay Modals (Word Pick or Round Reveal) */}
        {children}

        {/* Guesser Overlay Indicator */}
        {!canDraw && phase === 'DRAWING' && (
          <div className="absolute bottom-3 right-3 px-2.5 py-1 rounded-lg bg-slate-950/70 border border-slate-800 text-[11px] text-slate-400 pointer-events-none backdrop-blur-sm">
            Live Streamed • Guessing Mode
          </div>
        )}
      </div>

      {/* Drawing Toolbar (Active Drawer Only) */}
      {canDraw && (
        <DrawingToolbar
          color={color}
          setColor={setColor}
          brushSize={brushSize}
          setBrushSize={setBrushSize}
          isEraser={isEraser}
          setIsEraser={setIsEraser}
          onClear={sendClear}
        />
      )}
    </div>
  );
}
