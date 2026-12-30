import { Brand, ThemeSwitch, PageStatus } from '../components/Studio';
import { Timer } from 'lucide-react';
import React, { useEffect, useState, useRef } from 'react';
import { useParams, useNavigate, Link } from 'react-router-dom';
import api from '../services/api';
import socketService from '../services/socket';
import { useSession } from '../hooks/useSession';
import { useGameStore } from '../store/gameStore';
import Canvas from '../components/Game/Canvas';
import WordPickModal from '../components/Game/WordPickModal';
import RoundRevealOverlay from '../components/Game/RoundRevealOverlay';
import GameOverScreen from '../components/Game/GameOverScreen';
import ScoreboardSidebar from '../components/Game/ScoreboardSidebar';
import ChatPanel from '../components/Game/ChatPanel';
import PowerUps from '../components/Game/PowerUps';

export default function GamePage() {
  const { id: gameId } = useParams();
  const session = useSession(true);
  const navigate = useNavigate();

  const gameState = useGameStore((state) => state.gameState);
  const setGameState = useGameStore((state) => state.setGameState);
  const setRoom = useGameStore((state) => state.setRoom);
  const players = useGameStore((state) => state.players);
  const setPlayers = useGameStore((state) => state.setPlayers);
  const wordPrompt = useGameStore((state) => state.wordPrompt);
  const setWordPrompt = useGameStore((state) => state.setWordPrompt);
  const chatMessages = useGameStore((state) => state.chatMessages);
  const addChatMessage = useGameStore((state) => state.addChatMessage);
  const clearChatMessages = useGameStore((state) => state.clearChatMessages);
  const updateGameBlanks = useGameStore((state) => state.updateGameBlanks);
  const powerUpStatus = useGameStore((state) => state.powerUpStatus);
  const setPowerUpStatus = useGameStore((state) => state.setPowerUpStatus);
  const resetPowerUpStatus = useGameStore((state) => state.resetPowerUpStatus);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [exiting, setExiting] = useState(false);
  const [sabotageEffect, setSabotageEffect] = useState(null);
  const [powerUpAlert, setPowerUpAlert] = useState(null);
  const [completedRounds, setCompletedRounds] = useState([]);
  const prevRoundRef = useRef(null);
  const prevDrawerRef = useRef(null);
  const sabotageSeqRef = useRef(1);
  const alertTimerRef = useRef(null);

  // 1. Fetch Initial Game Metadata & Seed Room Players
  useEffect(() => {
    let isMounted = true;
    clearChatMessages();
    setWordPrompt({ choices: [], word: null, timeLeft: 0 });

    const fetchGame = async () => {
      try {
        const response = await api.get(`/games/${gameId}`);
        if (!isMounted) return;

        const data = response.data;
        prevRoundRef.current = data.currentRound;
        prevDrawerRef.current = data.drawerGuestId;
        setCompletedRounds(Array.isArray(data.rounds) ? data.rounds : []);
        setGameState(data);
        setError('');

        if (data.roomCode) {
          if (session?.sessionToken) {
            socketService.connect({
              token: session.sessionToken,
              roomCode: data.roomCode
            });
          }

          try {
            const roomRes = await api.get(`/rooms/${data.roomCode}`);
            if (isMounted && Array.isArray(roomRes.data?.players)) {
              setPlayers((prev) => (prev.length > 0 ? prev : roomRes.data.players));
            }
          } catch (_) {
            // Live WS players will still sync cleanly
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
      setGameState(null);
      setWordPrompt({ choices: [], word: null, timeLeft: 0 });
      resetPowerUpStatus();
      clearChatMessages();
      if (alertTimerRef.current) {
        clearTimeout(alertTimerRef.current);
        alertTimerRef.current = null;
      }
      const currentPath = typeof window !== 'undefined' ? window.location.pathname : '';
      const stayingOnGame = currentPath === `/game/${gameId}`;
      const returningToRoom = currentPath.startsWith('/room/');
      if (!stayingOnGame && !returningToRoom) {
        socketService.disconnect();
      }
    };
  }, [gameId, session?.sessionToken, setGameState, setPlayers, setWordPrompt, resetPowerUpStatus, clearChatMessages]);

  const roomCode = gameState?.roomCode;
  const phase = gameState?.phase || 'PICKING';
  const currentRound = gameState?.currentRound || 1;
  const isDrawer = session?.guestId === gameState?.drawerGuestId;

  // 2. Fetch private drawer word prompt via REST (guards Round 1 transition race & page refreshes)
  useEffect(() => {
    if (!gameId || !isDrawer || (phase !== 'PICKING' && phase !== 'DRAWING')) return;

    let isMounted = true;
    const fetchDrawerWord = async () => {
      try {
        const res = await api.get(`/games/${gameId}/word`);
        if (isMounted && res.data) {
          setWordPrompt(res.data);
        }
      } catch (err) {
        console.warn('Could not fetch drawer word prompt:', err);
      }
    };

    fetchDrawerWord();
    return () => {
      isMounted = false;
    };
  }, [gameId, isDrawer, phase, currentRound, gameState?.drawerGuestId, setWordPrompt]);

  // 2b. Sync Sprint 5 Power-Up tokens, drawer powers, and active timers across DRAWING transitions / refresh
  useEffect(() => {
    if (!gameId) return;
    if (phase !== 'DRAWING') {
      resetPowerUpStatus();
      setPowerUpAlert(null);
      return;
    }

    let isMounted = true;
    const fetchPowerUpStatus = async () => {
      try {
        const res = await api.get(`/games/${gameId}/power-ups`);
        if (isMounted && res.data) {
          setPowerUpStatus(res.data);
        }
      } catch (err) {
        console.warn('Could not fetch power-up status:', err);
      }
    };

    fetchPowerUpStatus();
    return () => {
      isMounted = false;
    };
  }, [gameId, phase, currentRound, gameState?.drawerGuestId, setPowerUpStatus, resetPowerUpStatus]);

  // 2c. Tick local freeze/shield/cooldown badges cleanly every 1s
  const hasActivePowerUpTimers =
    powerUpStatus.freezeRemainingSeconds > 0 ||
    powerUpStatus.shieldRemainingSeconds > 0 ||
    powerUpStatus.freezeImmunitySeconds > 0 ||
    powerUpStatus.eraseCooldownSeconds > 0;

  useEffect(() => {
    if (!hasActivePowerUpTimers) return;
    const interval = setInterval(() => {
      setPowerUpStatus((prev) => ({
        ...prev,
        freezeRemainingSeconds: Math.max(0, prev.freezeRemainingSeconds - 1),
        shieldRemainingSeconds: Math.max(0, prev.shieldRemainingSeconds - 1),
        freezeImmunitySeconds: Math.max(0, prev.freezeImmunitySeconds - 1),
        eraseCooldownSeconds: Math.max(0, prev.eraseCooldownSeconds - 1)
      }));
    }, 1000);
    return () => clearInterval(interval);
  }, [hasActivePowerUpTimers, setPowerUpStatus]);

  // 2d. Fetch completed round-by-round breakdown once game finishes
  useEffect(() => {
    if (!gameId || phase !== 'GAME_OVER') {
      return;
    }
    let isMounted = true;
    const fetchSummary = async () => {
      try {
        const res = await api.get(`/games/${gameId}`);
        if (isMounted && Array.isArray(res.data?.rounds)) {
          setCompletedRounds(res.data.rounds);
        }
      } catch (err) {
        console.warn('Could not fetch round recap:', err);
      }
    };
    fetchSummary();
    return () => {
      isMounted = false;
    };
  }, [gameId, phase]);

  // 3. Subscribe to live STOMP channels (game-state, players, chat, private chat, private word)
  useEffect(() => {
    if (!roomCode) return;
    const normalizedRoomCode = roomCode.toUpperCase();

    const stateSub = socketService.subscribe(`/topic/room/${normalizedRoomCode}/game-state`, (event) => {
      if (event?.gameId && gameId && String(event.gameId) !== String(gameId)) {
        return;
      }
      if (event.currentRound !== prevRoundRef.current || event.drawerGuestId !== prevDrawerRef.current) {
        prevRoundRef.current = event.currentRound;
        prevDrawerRef.current = event.drawerGuestId;
        setWordPrompt({ choices: [], word: null, timeLeft: event.timeLeft || 0 });
      } else if (event.phase === 'REVEAL' || event.phase === 'GAME_OVER') {
        setWordPrompt({ choices: [], word: null, timeLeft: 0 });
      }
      setGameState(event);
    });

    const playersSub = socketService.subscribe(`/topic/room/${normalizedRoomCode}/players`, (updatedPlayers) => {
      if (Array.isArray(updatedPlayers)) {
        setPlayers(updatedPlayers);
      }
    });

    const publicChatSub = socketService.subscribe(`/topic/room/${normalizedRoomCode}/chat`, (msg) => {
      addChatMessage(msg);
    });

    const privateChatSub = socketService.subscribe('/user/queue/chat', (msg) => {
      addChatMessage(msg);
    });

    const wordSub = socketService.subscribe('/user/queue/word', (prompt) => {
      setWordPrompt(prompt);
    });

    const powerUpStatusSub = socketService.subscribe('/user/queue/power-ups', (status) => {
      if (status) {
        setPowerUpStatus(status);
      }
    });

    const powerUpTopicSub = socketService.subscribe(`/topic/room/${normalizedRoomCode}/power-ups`, (event) => {
      if (!event) return;

      if (event.message) {
        setPowerUpAlert({ type: event.type, message: event.message });
        if (alertTimerRef.current) {
          clearTimeout(alertTimerRef.current);
        }
        alertTimerRef.current = setTimeout(() => setPowerUpAlert(null), 3500);
      }

      if (event.type === 'FREEZE') {
        const duration = event.duration || 3;
        setPowerUpStatus((prev) => ({
          ...prev,
          freezeRemainingSeconds: duration,
          freezeImmunitySeconds: duration + 10
        }));
      } else if (event.type === 'ERASE') {
        setPowerUpStatus((prev) => ({
          ...prev,
          eraseCooldownSeconds: 8
        }));
        setSabotageEffect({ seq: sabotageSeqRef.current++, event });
      } else if (event.type === 'FAKE_LINES') {
        setSabotageEffect({ seq: sabotageSeqRef.current++, event });
      } else if (event.type === 'SHIELD_ACTIVATED') {
        setPowerUpStatus((prev) => ({
          ...prev,
          shieldRemainingSeconds: event.duration || 6
        }));
      } else if (event.type === 'HINT' && event.blanks) {
        updateGameBlanks(event.blanks);
      }
    });

    return () => {
      stateSub?.unsubscribe?.();
      playersSub?.unsubscribe?.();
      publicChatSub?.unsubscribe?.();
      privateChatSub?.unsubscribe?.();
      wordSub?.unsubscribe?.();
      powerUpStatusSub?.unsubscribe?.();
      powerUpTopicSub?.unsubscribe?.();
    };
  }, [roomCode, setGameState, setPlayers, addChatMessage, setWordPrompt, setPowerUpStatus, updateGameBlanks]);

  const handleUsePowerUp = (type) => {
    if (!roomCode || phase !== 'DRAWING') return false;
    return socketService.send(`/app/room/${roomCode.toUpperCase()}/power-up`, { type });
  };

  const handlePickWord = (word) => {
    if (!roomCode) return;
    socketService.send(`/app/room/${roomCode.toUpperCase()}/word-pick`, { word });
  };

  const handleSendGuess = (guess) => {
    if (!roomCode) return false;
    return socketService.send(`/app/room/${roomCode.toUpperCase()}/guess`, { guess });
  };

  const handleExitGame = async () => {
    setExiting(true);
    const normalizedCode = roomCode?.toUpperCase();
    try {
      if (normalizedCode) {
        socketService.send(`/app/room/${normalizedCode}/leave`, {});
        await api.delete(`/rooms/${normalizedCode}/leave`);
      }
    } catch (err) {
      console.warn('Error while leaving game room:', err);
    } finally {
      socketService.disconnect();
      setRoom(null);
      setPlayers([]);
      setGameState(null);
      setWordPrompt({ choices: [], word: null, timeLeft: 0 });
      resetPowerUpStatus();
      navigate('/lobby');
    }
  };

  if (loading) return <PageStatus>Entering Drawing Arena...</PageStatus>;
  if (error || !gameState) return <PageStatus error={error || 'Unable to join game.'}>Game Error</PageStatus>;

  const currentPlayer = players.find((p) => p.guestId === session?.guestId);
  const hasGuessed = currentPlayer?.hasGuessed || false;
  const timeLeft = gameState.timeLeft ?? 0;
  const isUrgent = phase === 'DRAWING' && timeLeft <= 10 && timeLeft > 0;
  const endReason =
    [...chatMessages]
      .reverse()
      .find((m) => m.type === 'SYSTEM' && m.text?.includes('Not enough players'))?.text || '';

  return (
    <div className="shell game">
      <header className="panel game-bar">
        <Brand/>
        <div className="game-info">
          <strong>Room {roomCode}</strong>
          <small>Round {currentRound} of {gameState.totalRounds}</small>
        </div>
        <div className="prompt">
          {phase === 'DRAWING' && <>
            <span>{isDrawer ? 'Your word' : 'Guess word'}</span>
            <strong>{isDrawer && wordPrompt?.word ? wordPrompt.word : gameState.blanks || '_ _ _'}
              {!isDrawer && gameState.wordLength > 0 && <small> ({gameState.wordLength})</small>}
            </strong>
          </>}
          {phase === 'PICKING' && (isDrawer ? 'Choose your word!' : gameState.drawerName + ' is picking a word...')}
          {phase === 'REVEAL' && <>Word: {gameState.word}</>}
        </div>
        {phase !== 'GAME_OVER' && <strong className={isUrgent ? 'time danger' : 'time'}><Timer/>{timeLeft}s</strong>}
        <ThemeSwitch/>
        <div className="actions">
          {phase === 'GAME_OVER' && <Link className="outline-btn" to={'/room/' + roomCode}>Lobby</Link>}
          <button className="outline-btn danger" onClick={handleExitGame} disabled={exiting}>{exiting ? 'Exiting...' : 'Exit'}</button>
        </div>
      </header>
      {/* Main Content */}
      {phase === 'GAME_OVER' ? (
        <main className="flex-1 flex items-center justify-center py-6">
          <GameOverScreen
            scores={gameState.scores || []}
            rounds={completedRounds}
            roomCode={gameState.roomCode}
            lastWord={gameState.word}
            endReason={endReason}
          />
        </main>
      ) : (
        <main className="arena">
          {/* Left: Scoreboard Sidebar */}
          <div className="scores">
            <ScoreboardSidebar
              players={players}
              drawerGuestId={gameState.drawerGuestId}
              currentGuestId={session?.guestId}
            />
          </div>

          {/* Center: Canvas + Phase Overlays + Sabotage Power-Ups */}
          <div className="stage">
            <Canvas
              isDrawer={isDrawer}
              phase={phase}
              currentRound={currentRound}
              roomCode={gameState.roomCode}
              gameId={gameId}
              drawerName={gameState.drawerName}
              freezeRemainingSeconds={powerUpStatus.freezeRemainingSeconds}
              shieldRemainingSeconds={powerUpStatus.shieldRemainingSeconds}
              sabotageEffect={sabotageEffect}
            >
              {phase === 'PICKING' && isDrawer && (
                <WordPickModal
                  choices={wordPrompt?.choices || []}
                  timeLeft={timeLeft}
                  onPickWord={handlePickWord}
                />
              )}

              {phase === 'REVEAL' && (
                <RoundRevealOverlay
                  word={gameState.word}
                  timeLeft={timeLeft}
                  scores={gameState.scores || []}
                  currentRound={gameState.currentRound}
                  totalRounds={gameState.totalRounds}
                />
              )}
            </Canvas>

            <PowerUps
              isDrawer={isDrawer}
              phase={phase}
              status={powerUpStatus}
              alertBanner={powerUpAlert}
              onUsePowerUp={handleUsePowerUp}
            />
          </div>

          {/* Right: Chat & Guessing Panel */}
          <div className="chat-wrap">
            <ChatPanel
              messages={chatMessages}
              isDrawer={isDrawer}
              hasGuessed={hasGuessed}
              phase={phase}
              onSendGuess={handleSendGuess}
            />
          </div>
        </main>
      )}

    </div>
  );
}
