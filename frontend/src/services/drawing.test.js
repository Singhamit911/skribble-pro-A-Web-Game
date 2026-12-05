import { describe, it, expect } from 'vitest';
import { toCanvasCoordinates } from '../hooks/useCanvas';

describe('Drawing Coordinate Normalization', () => {
  it('correctly scales CSS cursor coordinates when canvas CSS width differs from internal width', () => {
    const rect = { left: 100, top: 50, width: 560, height: 350 };
    // Cursor exactly at visual center (100 + 280, 50 + 175) on an 800x500 canvas
    const pos = toCanvasCoordinates(380, 225, rect, 800, 500);

    expect(pos.x).toBe(400);
    expect(pos.y).toBe(250);
  });

  it('correctly normalizes canvas coordinates to 0.0 - 1.0 range', () => {
    const canvasWidth = 800;
    const canvasHeight = 500;

    const rawX1 = 400;
    const rawY1 = 250;
    const rawX2 = 600;
    const rawY2 = 375;

    const normX1 = rawX1 / canvasWidth;
    const normY1 = rawY1 / canvasHeight;
    const normX2 = rawX2 / canvasWidth;
    const normY2 = rawY2 / canvasHeight;

    expect(normX1).toBe(0.5);
    expect(normY1).toBe(0.5);
    expect(normX2).toBe(0.75);
    expect(normY2).toBe(0.75);
  });

  it('correctly denormalizes coordinates on receiver canvas with different dimensions', () => {
    const receiverWidth = 1200;
    const receiverHeight = 750;

    const normX = 0.5;
    const normY = 0.5;

    const denormX = normX * receiverWidth;
    const denormY = normY * receiverHeight;

    expect(denormX).toBe(600);
    expect(denormY).toBe(375);
  });
});
