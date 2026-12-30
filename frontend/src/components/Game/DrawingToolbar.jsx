import { Eraser } from 'lucide-react';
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
    <fieldset className="panel tools" disabled={disabled} aria-label="Drawing tools">
      <div className="swatches">
        {COLORS.map(c => (
          <button key={c} onClick={() => { setColor(c); setIsEraser(false); }}
            aria-pressed={!isEraser && color === c} style={{backgroundColor: c}} title={c} aria-label={'Color ' + c}/>
        ))}
      </div>
      <div className="actions">
        {BRUSH_SIZES.map(({label, size}) => (
          <button key={size} className="outline-btn" aria-pressed={brushSize === size}
            onClick={() => setBrushSize(size)}>{label}</button>
        ))}
        <button className="outline-btn" onClick={() => setIsEraser(!isEraser)} aria-pressed={isEraser}><Eraser/> Eraser</button>
        <button className="outline-btn danger" onClick={onClear}>Clear</button>
      </div>
    </fieldset>
  );
}
