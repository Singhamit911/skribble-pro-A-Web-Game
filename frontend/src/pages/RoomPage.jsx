import { Header, Avatar, PageStatus } from '../components/Studio';
import { Copy, Crown, CheckCircle2, Timer, Layers, Play, Check, Clock, Target } from 'lucide-react';
import React, { useEffect, useState } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import api from '../services/api';
import socketService from '../services/socket';
import { useSession } from '../hooks/useSession';
import { useGameStore } from '../store/gameStore';
import { useWebSocket } from '../hooks/useWebSocket';

export default function RoomPage() {
  const { roomCode } = useParams();
  const session = useSession(true);
  const navigate = useNavigate();

  const room = useGameStore((state) => state.room);
  const players = useGameStore((state) => state.players);
  const setRoom = useGameStore((state) => state.setRoom);
  const setPlayers = useGameStore((state) => state.setPlayers);

  const [loading, setLoading] = useState(!room);
  const [error, setError] = useState('');
  const [copied, setCopied] = useState(false);
  const [leaving, setLeaving] = useState(false);

  // Sprint 2: Real-time presence via STOMP WebSocket
  const { isConnected, isReady, toggleReady } = useWebSocket(roomCode);

  useEffect(() => {
    let isMounted = true;

    const fetchRoom = async () => {
      try {
        const response = await api.get(`/rooms/${roomCode.toUpperCase()}`);
        if (isMounted) {
          setRoom(response.data);
          // Only seed players if store doesn't already have live WS players
          setPlayers((prev) => (prev.length > 0 ? prev : response.data.players || []));
          setError('');
        }
      } catch (err) {
        console.error('Failed to load room:', err);
        if (isMounted) {
          setError(err.response?.data?.message || 'Room not found or expired.');
        }
      } finally {
        if (isMounted) setLoading(false);
      }
    };

    fetchRoom();

    return () => {
      isMounted = false;
    };
  }, [roomCode, setRoom, setPlayers]);

  const handleCopyCode = async () => {
    try {
      await navigator.clipboard.writeText(roomCode.toUpperCase());
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch (err) {
      console.warn('Failed to copy room code:', err);
      setCopied(false);
    }
  };

  const handleLeaveRoom = async () => {
    setLeaving(true);
    try {
      socketService.send(`/app/room/${roomCode.toUpperCase()}/leave`, {});
      await api.delete(`/rooms/${roomCode.toUpperCase()}/leave`);
    } catch (err) {
      console.warn('Error while leaving room:', err);
    } finally {
      socketService.disconnect();
      setRoom(null);
      setPlayers([]);
      navigate('/lobby');
    }
  };

  // Listen for game-state broadcast to navigate all players to game arena
  useEffect(() => {
    if (!roomCode) return;
    const sub = socketService.subscribe(`/topic/room/${roomCode.toUpperCase()}/game-state`, (gameState) => {
      if (gameState?.gameId && gameState.phase !== 'GAME_OVER') {
        navigate(`/game/${gameState.gameId}`);
      }
    });

    return () => {
      if (sub?.unsubscribe) sub.unsubscribe();
    };
  }, [roomCode, navigate]);

  const handleStartGame = async () => {
    try {
      const response = await api.post(`/games/start?room=${roomCode.toUpperCase()}`);
      if (response.data?.gameId) {
        navigate(`/game/${response.data.gameId}`);
      }
    } catch (err) {
      console.error('Failed to start game:', err);
      alert(err.response?.data?.message || 'Failed to start game.');
    }
  };

  // Determine dynamic host status (survives host re-election over WS)
  const isHost = players.find((p) => p.guestId === session?.guestId)?.isHost
    || room?.hostGuestId === session?.guestId;

  // Start game condition: at least 2 players, and all non-hosts are ready
  const nonHostPlayers = players.filter((p) => !p.isHost);
  const allNonHostsReady = nonHostPlayers.length > 0 && nonHostPlayers.every((p) => p.ready);
  const canStartGame = players.length >= 2 && allNonHostsReady;



  if (loading) return <PageStatus>Connecting to room {roomCode}...</PageStatus>;
  if (error) return <PageStatus error={error}>Room Error</PageStatus>;

  return (
    <div className="shell">
      <Header>
        <span className={isConnected ? 'live' : ''}>{isConnected ? 'Live Sync Active' : 'Connecting...'}</span>
        <button className="outline-btn danger" onClick={handleLeaveRoom} disabled={leaving}>
          {leaving ? 'Leaving...' : 'Leave Room'}
        </button>
      </Header>
      <main className="content stack">
        <section className="panel spread room-info">
          <div>
            <strong>Room Code</strong>
            <div className="actions">
              <h1>{roomCode.toUpperCase()}</h1>
              <button className="outline-btn" onClick={handleCopyCode}><Copy/>{copied ? 'Copied' : 'Copy'}</button>
            </div>
          </div>
          <div className="actions">
            <span><Target/> {room?.rounds || 3} Rounds</span>
            <span><Timer/> {room?.drawTime || 80}s</span>
            <span><Layers/> {room?.category || 'General'}</span>
          </div>
        </section>
        <section className="panel stack waiting">
          <div className="spread"><h2>Waiting Lobby</h2><strong>{players.length} / {room?.maxPlayers || 8} Players</strong></div>
          <p>Share the room code with your friends.</p>
          <div className="roster">
            {players.map(player => (
              <div key={player.guestId} style={{ '--player': player.color }}>
                <Avatar color={player.color}/>
                <strong>{player.name}{player.guestId === session?.guestId && ' (You)'}</strong>
                {player.isHost ? <span><Crown/> Host</span> : player.ready ?
                  <span className="ready"><CheckCircle2/> Ready</span> : <span><Clock/> Not Ready</span>}
              </div>
            ))}
          </div>
          <div className="text-center">
            {isHost ? <>
              <button className="primary" onClick={handleStartGame} disabled={!canStartGame}><Play/> Start Game</button>
              {!canStartGame && <p>{players.length < 2 ? 'Waiting for at least 1 more player to join...' : 'Waiting for all players to click Ready...'}</p>}
            </> : <>
              <button className="primary" onClick={toggleReady} aria-pressed={isReady}><Check/>{isReady ? 'Ready!' : 'Ready Up'}</button>
              <p>{isReady ? 'Waiting for host to start...' : 'Click when you are ready'}</p>
            </>}
          </div>
        </section>
      </main>
    </div>
  );
}
