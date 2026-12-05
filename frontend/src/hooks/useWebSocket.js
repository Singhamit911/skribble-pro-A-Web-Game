import { useEffect, useState, useCallback } from 'react';
import socketService from '../services/socket';
import { useGameStore } from '../store/gameStore';

export function useWebSocket(roomCode) {
  const session = useGameStore((state) => state.session);
  const setPlayers = useGameStore((state) => state.setPlayers);
  const players = useGameStore((state) => state.players);

  const [isConnected, setIsConnected] = useState(false);

  useEffect(() => {
    if (!roomCode || !session?.sessionToken) return;

    const normalizedRoomCode = roomCode.toUpperCase();

    socketService.connect({
      token: session.sessionToken,
      roomCode: normalizedRoomCode,
      onConnect: () => {
        setIsConnected(true);
      },
      onDisconnect: () => {
        setIsConnected(false);
      },
      onError: (err) => {
        console.error('[WebSocket Error]', err);
        setIsConnected(false);
      }
    });

    const subscription = socketService.subscribe(`/topic/room/${normalizedRoomCode}/players`, (updatedPlayers) => {
      if (Array.isArray(updatedPlayers)) {
        setPlayers(updatedPlayers);
      }
    });

    return () => {
      if (subscription?.unsubscribe) {
        subscription.unsubscribe();
      }
      // Keep socket alive under StrictMode remounts or when entering the active Game arena
      const currentPath = typeof window !== 'undefined' ? window.location.pathname.toUpperCase() : '';
      const stillInRoom = currentPath === `/ROOM/${normalizedRoomCode}`;
      const enteringGameArena = currentPath.startsWith('/GAME/');
      if (!stillInRoom && !enteringGameArena) {
        socketService.disconnect();
      }
      setIsConnected(false);
    };
  }, [roomCode, session?.sessionToken, setPlayers]);

  const toggleReady = useCallback(() => {
    if (!roomCode) return;
    const normalizedRoomCode = roomCode.toUpperCase();
    socketService.send(`/app/room/${normalizedRoomCode}/ready`, {});
  }, [roomCode]);

  // Determine current player's ready state
  const currentPlayer = players.find((p) => p.guestId === session?.guestId);
  const isReady = currentPlayer?.ready || false;

  return {
    isConnected,
    isReady,
    toggleReady
  };
}

export default useWebSocket;
