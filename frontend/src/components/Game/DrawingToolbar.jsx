import React from 'react';

const COLORS = [
  '#FFFFFF', // White
  '#000000', // Black
  '#EF4444', // Red
  '#F97316', // Orange
  '#F59E0B', // Amber
  '#10B981', // Emerald
  '#06B6D4', // Cyan
  '#3B82F6', // Blue
  '#8B5CF6', // Purple
  '#EC4899', // Pink
  '#78350F', // Brown
  '#64748B'  // Slate
];

const BRUSH_SIZES = [
  { label: 'S', size: 3 },
  { label: 'M', size: 8 },
  { label: 'L', size: 16 }
];

export default function DrawingToolbar({
  color,
  setColor,
  brushSize,
  setBrushSize,
  isEraser,
  setIsEraser,
  onClear,
  disabled = false
}) {
  return (
    <div
      className={`bg-slate-800/90 border border-slate-700 rounded-2xl p-4 shadow-xl flex flex-wrap items-center justify-between gap-4 backdrop-blur-sm transition ${
        disabled ? 'opacity-60 pointer-events-none select-none' : ''
      }`}
    >
      {/* 12 Colors Palette */}
      <div className="flex items-center gap-1.5 flex-wrap">
        {COLORS.map((c) => (
          <button
            key={c}
            onClick={() => {
              setColor(c);
              setIsEraser(false);
            }}
            className={`w-7 h-7 rounded-full border-2 transition-transform ${
              !isEraser && color === c
                ? 'scale-110 border-white ring-2 ring-emerald-400'
                : 'border-slate-600 hover:scale-105'
            }`}
            style={{ backgroundColor: c }}
            title={c}
            aria-label={`Color ${c}`}
          />
        ))}
      </div>

      <div className="flex items-center gap-3">
        {/* Brush Sizes */}
        <div className="flex items-center gap-1 bg-slate-900/60 p-1 rounded-xl border border-slate-700">
          {BRUSH_SIZES.map(({ label, size }) => (
            <button
              key={size}
              onClick={() => setBrushSize(size)}
              className={`w-7 h-7 rounded-lg text-xs font-bold transition ${
                brushSize === size
                  ? 'bg-emerald-400 text-slate-950 shadow'
                  : 'text-slate-400 hover:text-white'
              }`}
            >
              {label}
            </button>
          ))}
        </div>

        {/* Eraser Toggle */}
        <button
          onClick={() => setIsEraser(!isEraser)}
          className={`px-3 py-1.5 rounded-xl text-xs font-bold flex items-center gap-1.5 border transition ${
            isEraser
              ? 'bg-amber-500/20 border-amber-500/50 text-amber-300 ring-1 ring-amber-400/30'
              : 'bg-slate-700 hover:bg-slate-600 border-slate-600 text-slate-300'
          }`}
        >
          <span>🧹</span>
          <span>Eraser</span>
        </button>

        {/* Clear All Button */}
        <button
          onClick={onClear}
          disabled={disabled}
          className="px-3 py-1.5 rounded-xl text-xs font-bold text-red-400 bg-red-500/10 hover:bg-red-500/20 border border-red-500/30 transition flex items-center gap-1 disabled:opacity-50"
        >
          <span>🗑️</span>
          <span>Clear</span>
        </button>
      </div>
    </div>
  );
}
