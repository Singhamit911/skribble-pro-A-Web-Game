import React, { useEffect, useState } from 'react';
import { useParams, useNavigate, Link } from 'react-router-dom';
import api from '../services/api';
import socketService from '../services/socket';
import { useSession } from '../hooks/useSession';
import Canvas from '../components/Game/Canvas';

export default function GamePage() {
  const { id: gameId } = useParams();
  const session = useSession(true);
  const navigate = useNavigate();

  const [game, setGame] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  // Fetch Game Metadata
  useEffect(() => {
    let isMounted = true;

    const fetchGame = async () => {
      try {
        const response = await api.get(`/games/${gameId}`);
        if (isMounted) {
          setGame(response.data);
          setError('');

          // Connect STOMP socket if not already connected
          if (session?.sessionToken && response.data.roomCode) {
            socketService.connect({
              token: session.sessionToken,
              roomCode: response.data.roomCode
            });
          }
        }
      } catch (err) {
        console.error('Failed to load game:', err);
        if (isMounted) {
          setError(err.response?.data?.message || 'Game session not found.');
        }
      } finally {
        if (isMounted) setLoading(false);
      }
    };

    fetchGame();

    return () => {
      isMounted = false;
    };
  }, [gameId, session?.sessionToken]);

  if (loading) {
    return (
      <div className="min-h-screen flex items-center justify-center p-6 text-center">
        <div className="space-y-3">
          <div className="w-10 h-10 border-4 border-emerald-400 border-t-transparent rounded-full animate-spin mx-auto"></div>
          <p className="text-sm text-slate-400">Entering Drawing Arena...</p>
        </div>
      </div>
    );
  }

  if (error || !game) {
    return (
      <div className="min-h-screen flex items-center justify-center p-6">
        <div className="max-w-md w-full bg-slate-800 border border-slate-700 rounded-2xl p-8 text-center shadow-2xl">
          <div className="text-4xl mb-3">⚠️</div>
          <h2 className="text-xl font-bold text-white mb-2">Game Error</h2>
          <p className="text-sm text-slate-400 mb-6">{error || 'Unable to join game.'}</p>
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

  const isDrawer = session?.guestId === game.drawerGuestId;

  return (
    <div className="min-h-screen p-6 max-w-5xl mx-auto flex flex-col justify-between space-y-6">
      {/* Top Game Bar */}
      <header className="flex items-center justify-between pb-4 border-b border-slate-800">
        <div className="flex items-center gap-4">
          <div>
            <div className="text-[11px] font-bold text-slate-400 uppercase tracking-widest">Room</div>
            <div className="text-xl font-mono font-black text-emerald-400">{game.roomCode}</div>
          </div>

          <div className="hidden sm:flex items-center gap-2 pl-4 border-l border-slate-800">
            <span className="px-2.5 py-1 bg-slate-800 border border-slate-700 rounded-lg text-xs font-semibold text-slate-300">
              🎯 Round {game.currentRound} of {game.totalRounds}
            </span>
            <span className="px-2.5 py-1 bg-slate-800 border border-slate-700 rounded-lg text-xs font-semibold text-slate-300">
              Drawer: <strong className="text-white">{game.drawerName}</strong>
            </span>
          </div>
        </div>

        <div className="flex items-center gap-3">
          <Link
            to={`/room/${game.roomCode}`}
            className="text-xs text-slate-400 hover:text-white px-3 py-1.5 rounded-xl border border-slate-700 hover:border-slate-500 transition font-medium"
          >
            Lobby
          </Link>
          <Link
            to="/lobby"
            className="text-xs text-red-400 hover:text-red-300 px-3 py-1.5 rounded-xl bg-red-500/10 border border-red-500/30 hover:bg-red-500/20 transition font-medium"
          >
            Exit
          </Link>
        </div>
      </header>

      {/* Main Drawing Canvas Arena */}
      <main className="flex-1 flex flex-col justify-center">
        <Canvas
          isDrawer={isDrawer}
          roomCode={game.roomCode}
          gameId={gameId}
          drawerName={game.drawerName}
        />
      </main>

      {/* Footer */}
      <footer className="text-center text-xs text-slate-600 py-3 border-t border-slate-800">
        SkribblePro • Sprint 3 Drawing Canvas &amp; Stroke Synchronization
      </footer>
    </div>
  );
}
