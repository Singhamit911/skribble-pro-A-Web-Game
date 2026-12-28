import { useEffect, useRef, useState, useCallback } from 'react';
import socketService from '../services/socket';
import api from '../services/api';

const BG_COLOR = '#0F172A'; // Slate-900 canvas background

export function toCanvasCoordinates(clientX, clientY, rect, canvasWidth, canvasHeight) {
  const scaleX = rect.width > 0 ? canvasWidth / rect.width : 1;
  const scaleY = rect.height > 0 ? canvasHeight / rect.height : 1;

  return {
    x: (clientX - rect.left) * scaleX,
    y: (clientY - rect.top) * scaleY
  };
}

export function applySabotageCanvasEvent(canvas, event, drawSegmentFn) {
  if (!canvas || !event) return false;
  const ctx = canvas.getContext('2d');
  if (!ctx) return false;

  if (event.type === 'ERASE' && event.region) {
    const { x, y, width, height } = event.region;
    ctx.fillStyle = BG_COLOR;
    ctx.fillRect(
      x * canvas.width,
      y * canvas.height,
      width * canvas.width,
      height * canvas.height
    );
    return true;
  }

  if (event.type === 'FAKE_LINES' && Array.isArray(event.strokes)) {
    event.strokes.forEach((stroke) => {
      drawSegmentFn(
        ctx,
        stroke.x1 * canvas.width,
        stroke.y1 * canvas.height,
        stroke.x2 * canvas.width,
        stroke.y2 * canvas.height,
        stroke.color || '#94A3B8',
        stroke.brushSize || 3,
        stroke.type || 'draw'
      );
    });
    return true;
  }

  return false;
}

export function useCanvas({
  isDrawer,
  phase,
  currentRound,
  roomCode,
  gameId,
  isFrozen = false,
  sabotageEffect = null
}) {
  const canvasRef = useRef(null);
  const isDrawingRef = useRef(false);
  const lastPosRef = useRef({ x: 0, y: 0 });
  const clearEpochRef = useRef(0);
  const errorTimerRef = useRef(null);
  const canDraw = isDrawer && (!phase || phase === 'DRAWING') && !isFrozen;

  const [color, setColor] = useState('#FFFFFF');
  const [brushSize, setBrushSize] = useState(6);
  const [isEraser, setIsEraser] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');

  // Release active pointer stroke immediately if drawer gets frozen
  useEffect(() => {
    if (isFrozen) {
      isDrawingRef.current = false;
    }
  }, [isFrozen]);

  // Helper to draw a line segment on a 2D context
  const drawSegment = useCallback((ctx, x1, y1, x2, y2, strokeColor, size, type) => {
    ctx.save();
    ctx.beginPath();
    ctx.moveTo(x1, y1);
    ctx.lineTo(x2, y2);

    if (type === 'erase') {
      ctx.strokeStyle = BG_COLOR;
      ctx.lineWidth = size * 2; // Eraser slightly larger for comfort
    } else {
      ctx.strokeStyle = strokeColor;
      ctx.lineWidth = size;
    }

    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    ctx.stroke();
    ctx.restore();
  }, []);

  // Clear the canvas element
  const clearLocalCanvas = useCallback(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = BG_COLOR;
    ctx.fillRect(0, 0, canvas.width, canvas.height);
  }, []);

  // Apply ERASE or FAKE_LINES sabotage events dispatched from PowerUp subscription
  useEffect(() => {
    if (!sabotageEffect?.event || !canvasRef.current) return;
    applySabotageCanvasEvent(canvasRef.current, sabotageEffect.event, drawSegment);
  }, [sabotageEffect, drawSegment]);

  // Fetch past strokes on mount (Late-joiner catch-up)
  useEffect(() => {
    if (!gameId) return;

    let isMounted = true;
    const fetchEpoch = clearEpochRef.current;
    const fetchHistory = async () => {
      try {
        const response = await api.get(`/games/${gameId}/strokes`);
        if (
          isMounted
          && clearEpochRef.current === fetchEpoch
          && canvasRef.current
          && Array.isArray(response.data)
        ) {
          const canvas = canvasRef.current;
          const ctx = canvas.getContext('2d');

          response.data.forEach((stroke) => {
            if (stroke.type === 'clear') {
              clearLocalCanvas();
            } else if (stroke.type === 'erase_rect') {
              ctx.fillStyle = BG_COLOR;
              ctx.fillRect(
                stroke.x1 * canvas.width,
                stroke.y1 * canvas.height,
                stroke.x2 * canvas.width,
                stroke.y2 * canvas.height
              );
            } else {
              const x1 = stroke.x1 * canvas.width;
              const y1 = stroke.y1 * canvas.height;
              const x2 = stroke.x2 * canvas.width;
              const y2 = stroke.y2 * canvas.height;
              drawSegment(ctx, x1, y1, x2, y2, stroke.color, stroke.brushSize, stroke.type);
            }
          });
        }
      } catch (err) {
        console.warn('Failed to load stroke history:', err);
      }
    };

    fetchHistory();
    return () => {
      isMounted = false;
    };
  }, [gameId, drawSegment, clearLocalCanvas]);

  // Subscribe to real-time stroke broadcasts & error channel
  useEffect(() => {
    if (!roomCode) return;
    const normalizedRoomCode = roomCode.toUpperCase();

    // 1. Subscribe to /topic/room/{roomCode}/strokes
    const strokeSub = socketService.subscribe(`/topic/room/${normalizedRoomCode}/strokes`, (stroke) => {
      const canvas = canvasRef.current;
      if (!canvas) return;
      const ctx = canvas.getContext('2d');

      if (stroke.type === 'clear') {
        clearEpochRef.current += 1;
        clearLocalCanvas();
      } else if (stroke.type === 'erase_rect') {
        ctx.fillStyle = BG_COLOR;
        ctx.fillRect(
          stroke.x1 * canvas.width,
          stroke.y1 * canvas.height,
          stroke.x2 * canvas.width,
          stroke.y2 * canvas.height
        );
      } else {
        const x1 = stroke.x1 * canvas.width;
        const y1 = stroke.y1 * canvas.height;
        const x2 = stroke.x2 * canvas.width;
        const y2 = stroke.y2 * canvas.height;
        drawSegment(ctx, x1, y1, x2, y2, stroke.color, stroke.brushSize, stroke.type);
      }
    });

    // 2. Subscribe to private error queue: /user/queue/errors
    const errorSub = socketService.subscribe('/user/queue/errors', (errorData) => {
      console.warn('[Canvas Error]', errorData);
      setErrorMessage(errorData.message || errorData.error || 'Action failed');
      if (errorTimerRef.current) {
        clearTimeout(errorTimerRef.current);
      }
      errorTimerRef.current = setTimeout(() => setErrorMessage(''), 3000);
    });

    return () => {
      if (strokeSub?.unsubscribe) strokeSub.unsubscribe();
      if (errorSub?.unsubscribe) errorSub.unsubscribe();
      if (errorTimerRef.current) {
        clearTimeout(errorTimerRef.current);
        errorTimerRef.current = null;
      }
    };
  }, [roomCode, drawSegment, clearLocalCanvas]);

  // Coordinates helper (maps CSS client pixels into canvas internal bitmap coordinates)
  const getCoordinates = (e) => {
    const canvas = canvasRef.current;
    if (!canvas) return { x: 0, y: 0 };
    const rect = canvas.getBoundingClientRect();
    const point = (e.touches && e.touches.length > 0) ? e.touches[0] : e;

    return toCanvasCoordinates(point.clientX, point.clientY, rect, canvas.width, canvas.height);
  };

  // Clear local canvas at the beginning of each new round
  useEffect(() => {
    if (phase === 'PICKING') {
      clearEpochRef.current += 1;
      clearLocalCanvas();
    }
  }, [phase, currentRound, clearLocalCanvas]);

  const startDrawing = (e) => {
    if (!canDraw) return;
    e.preventDefault();
    const pos = getCoordinates(e);
    isDrawingRef.current = true;
    lastPosRef.current = pos;
  };

  const draw = (e) => {
    if (!canDraw || !isDrawingRef.current) return;
    e.preventDefault();

    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    const currentPos = getCoordinates(e);

    const x1 = lastPosRef.current.x;
    const y1 = lastPosRef.current.y;
    const x2 = currentPos.x;
    const y2 = currentPos.y;

    const strokeType = isEraser ? 'erase' : 'draw';
    const activeColor = isEraser ? BG_COLOR : color;

    // 1. Draw locally on canvas immediately (zero lag)
    drawSegment(ctx, x1, y1, x2, y2, activeColor, brushSize, strokeType);

    // 2. Normalize coordinates (0.0 to 1.0)
    const normStroke = {
      x1: x1 / canvas.width,
      y1: y1 / canvas.height,
      x2: x2 / canvas.width,
      y2: y2 / canvas.height,
      color: activeColor,
      brushSize,
      type: strokeType
    };

    // 3. Transmit to server via STOMP
    const normalizedRoomCode = roomCode.toUpperCase();
    socketService.send(`/app/room/${normalizedRoomCode}/draw`, normStroke);

    lastPosRef.current = currentPos;
  };

  const stopDrawing = () => {
    isDrawingRef.current = false;
  };

  const sendClear = () => {
    if (!canDraw || !roomCode) return;
    const normalizedRoomCode = roomCode.toUpperCase();
    socketService.send(`/app/room/${normalizedRoomCode}/draw`, {
      x1: 0,
      y1: 0,
      x2: 0,
      y2: 0,
      color: '#000000',
      brushSize: 0,
      type: 'clear'
    });
  };

  return {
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
  };
}

export default useCanvas;
