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

  if (loading) {
    return (
      <div className="min-h-screen flex items-center justify-center p-6 text-center">
        <div className="space-y-3">
          <div className="w-10 h-10 border-4 border-emerald-400 border-t-transparent rounded-full animate-spin mx-auto"></div>
          <p className="text-sm text-slate-400">Connecting to room {roomCode}...</p>
        </div>
      </div>
    );
  }

  if (error) {
    return (
      <div className="min-h-screen flex items-center justify-center p-6">
        <div className="max-w-md w-full bg-slate-800 border border-slate-700 rounded-2xl p-8 text-center shadow-2xl">
          <div className="text-4xl mb-3">⚠️</div>
          <h2 className="text-xl font-bold text-white mb-2">Room Error</h2>
          <p className="text-sm text-slate-400 mb-6">{error}</p>
          <button
            onClick={() => navigate('/lobby')}
            className="w-full py-3 px-4 rounded-xl font-bold text-slate-950 bg-emerald-400 hover:bg-emerald-300 transition"
          >
            Back to Lobby
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="min-h-screen p-6 max-w-4xl mx-auto flex flex-col justify-between">
      {/* Top Bar */}
      <header className="flex items-center justify-between pb-6 border-b border-slate-800">
        <div className="flex items-center gap-4">
          <div>
            <div className="text-[11px] font-bold text-slate-400 uppercase tracking-widest">Room Code</div>
            <div className="flex items-center gap-2">
              <span className="text-3xl font-mono font-black text-emerald-400 tracking-wider">
                {roomCode?.toUpperCase()}
              </span>
              <button
                onClick={handleCopyCode}
                className="text-xs bg-slate-800 hover:bg-slate-700 text-slate-300 px-2.5 py-1 rounded-lg border border-slate-700 transition"
              >
                {copied ? '✓ Copied' : 'Copy'}
              </button>
            </div>
          </div>

          {/* Room Settings Badges */}
          <div className="hidden sm:flex items-center gap-2 pl-4 border-l border-slate-800">
            <span className="px-2.5 py-1 bg-slate-800 border border-slate-700 rounded-lg text-xs font-semibold text-slate-300">
              🎯 {room?.rounds || 3} Rounds
            </span>
            <span className="px-2.5 py-1 bg-slate-800 border border-slate-700 rounded-lg text-xs font-semibold text-slate-300">
              ⏱️ {room?.drawTime || 80}s
            </span>
            <span className="px-2.5 py-1 bg-slate-800 border border-slate-700 rounded-lg text-xs font-semibold text-slate-300">
              📚 {room?.category || 'General'}
            </span>
          </div>
        </div>

        <div className="flex items-center gap-3">
          {/* Live WebSocket Sync Pill */}
          <div
            className={`flex items-center gap-1.5 px-3 py-1.5 rounded-full border text-xs font-medium transition ${
              isConnected
                ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-400'
                : 'bg-amber-500/10 border-amber-500/30 text-amber-400'
            }`}
          >
            <span
              className={`w-2 h-2 rounded-full ${
                isConnected ? 'bg-emerald-400 animate-pulse' : 'bg-amber-400 animate-ping'
              }`}
            />
            <span>{isConnected ? 'Live Sync Active' : 'Connecting WS...'}</span>
          </div>

          <button
            onClick={handleLeaveRoom}
            disabled={leaving}
            className="text-xs text-red-400 hover:text-red-300 px-3.5 py-2 rounded-xl bg-red-500/10 border border-red-500/30 hover:bg-red-500/20 transition font-semibold"
          >
            {leaving ? 'Leaving...' : 'Leave Room'}
          </button>
        </div>
      </header>

      {/* Main Waiting Area */}
      <main className="py-8 space-y-6">
        {/* Banner */}
        <div className="bg-slate-800/80 border border-slate-700 rounded-2xl p-6 flex flex-col sm:flex-row items-center justify-between gap-4 shadow-xl backdrop-blur-sm">
          <div>
            <h2 className="text-lg font-bold text-white flex items-center gap-2">
              <span>Waiting Lobby</span>
              <span className="text-xs px-2 py-0.5 rounded-full bg-emerald-500/15 border border-emerald-500/30 text-emerald-400">
                {players.length} / {room?.maxPlayers || 8} Players
              </span>
            </h2>
            <p className="text-xs text-slate-400 mt-1">
              Share the 6-character code with your friends. Player joins, leaves, and ready toggles sync in real time!
            </p>
          </div>

          <div className="flex flex-col sm:flex-row items-center gap-3 w-full sm:w-auto">
            {isHost ? (
              <div className="flex flex-col items-end gap-1.5 w-full sm:w-auto">
                <button
                  onClick={handleStartGame}
                  disabled={!canStartGame}
                  className={`w-full sm:w-auto px-6 py-3 rounded-xl font-bold flex items-center justify-center gap-2 text-sm transition shadow-lg ${
                    canStartGame
                      ? 'bg-emerald-400 hover:bg-emerald-300 text-slate-950 shadow-emerald-500/20 cursor-pointer'
                      : 'bg-slate-700 text-slate-400 cursor-not-allowed opacity-60'
                  }`}
                >
                  <span>Start Game</span>
                  <span>🎮</span>
                </button>
                {!canStartGame && (
                  <span className="text-[11px] text-amber-400">
                    {players.length < 2
                      ? 'Waiting for at least 1 more player to join...'
                      : 'Waiting for all players to click Ready...'}
                  </span>
                )}
              </div>
            ) : (
              <div className="flex items-center gap-3 w-full sm:w-auto justify-end">
                <button
                  onClick={toggleReady}
                  className={`px-5 py-2.5 rounded-xl font-bold text-xs flex items-center gap-2 transition ${
                    isReady
                      ? 'bg-emerald-500/20 border border-emerald-500/40 text-emerald-300 hover:bg-emerald-500/30'
                      : 'bg-slate-700 hover:bg-slate-600 text-white border border-slate-600'
                  }`}
                >
                  <span>{isReady ? '✅ Ready!' : '⏳ Ready Up'}</span>
                </button>
                <div className="text-xs text-slate-400 hidden sm:block">
                  {isReady ? 'Waiting for host to start...' : 'Click when you are ready'}
                </div>
              </div>
            )}
          </div>
        </div>

        {/* Players Grid */}
        <div>
          <h3 className="text-xs font-bold text-slate-400 uppercase tracking-wider mb-3">
            Connected Players ({players.length})
          </h3>

          <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-4 gap-4">
            {players.map((player) => {
              const isCurrentUser = player.guestId === session?.guestId;
              return (
                <div
                  key={player.guestId}
                  className={`p-4 rounded-xl border flex items-center gap-3 shadow-md transition ${
                    isCurrentUser
                      ? 'bg-slate-800/90 border-emerald-500/50 ring-1 ring-emerald-500/30'
                      : 'bg-slate-800/50 border-slate-700'
                  }`}
                >
                  <div
                    className="w-11 h-11 rounded-full flex items-center justify-center text-white font-bold text-lg shadow shrink-0"
                    style={{ backgroundColor: player.color }}
                  >
                    {player.name ? player.name.charAt(0).toUpperCase() : '?'}
                  </div>

                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-1.5">
                      <span className="font-bold text-white text-sm truncate">{player.name}</span>
                      {player.isHost && (
                        <span className="text-[10px] px-1.5 py-0.5 rounded bg-amber-500/20 text-amber-300 border border-amber-500/30 font-bold shrink-0">
                          HOST
                        </span>
                      )}
                    </div>
                    <div className="text-[11px] flex items-center gap-1.5 mt-0.5">
                      {player.isHost ? (
                        <span className="text-amber-400 font-medium">👑 Host</span>
                      ) : player.ready ? (
                        <span className="text-emerald-400 font-semibold flex items-center gap-1">
                          <span className="w-1.5 h-1.5 rounded-full bg-emerald-400"></span>
                          Ready
                        </span>
                      ) : (
                        <span className="text-slate-400 flex items-center gap-1">
                          <span className="w-1.5 h-1.5 rounded-full bg-slate-500"></span>
                          Not Ready
                        </span>
                      )}

                      {isCurrentUser && (
                        <span className="text-emerald-400/80 font-bold ml-auto text-[10px]">(You)</span>
                      )}
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      </main>

      {/* Footer */}
      <footer className="text-center text-xs text-slate-600 py-4 border-t border-slate-800">
        SkribblePro • Sprint 2 WebSocket Foundation & Live Presence
      </footer>
    </div>
  );
}
