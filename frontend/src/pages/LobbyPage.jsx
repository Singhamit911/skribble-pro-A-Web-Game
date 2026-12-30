import { Header, Avatar, Mascot } from '../components/Studio';
import { Trophy, House, KeyRound, Send, Plus } from 'lucide-react';
import React, { useState, useEffect } from 'react';
import { useNavigate, Link } from 'react-router-dom';
import api from '../services/api';
import { useSession } from '../hooks/useSession';
import { useGameStore } from '../store/gameStore';

export default function LobbyPage() {
  const session = useSession(true);
  const clearSession = useGameStore((state) => state.clearSession);
  const setRoom = useGameStore((state) => state.setRoom);
  const setPlayers = useGameStore((state) => state.setPlayers);
  const navigate = useNavigate();

  // Create room options
  const [rounds, setRounds] = useState(3);
  const [drawTime, setDrawTime] = useState(80);
  const [category, setCategory] = useState('General');
  const [createLoading, setCreateLoading] = useState(false);
  const [createError, setCreateError] = useState('');

  // Join room state
  const [roomCode, setRoomCode] = useState('');
  const [joinLoading, setJoinLoading] = useState(false);
  const [joinError, setJoinError] = useState('');

  // Recent games history state
  const [recentGames, setRecentGames] = useState([]);
  const [recentLoading, setRecentLoading] = useState(true);

  useEffect(() => {
    if (!session?.sessionToken) return;
    let isMounted = true;
    const fetchRecent = async () => {
      try {
        const res = await api.get('/games/recent?limit=10');
        if (isMounted) {
          setRecentGames(Array.isArray(res.data) ? res.data : []);
        }
      } catch (err) {
        console.warn('Could not load recent games:', err);
      } finally {
        if (isMounted) setRecentLoading(false);
      }
    };
    fetchRecent();
    return () => {
      isMounted = false;
    };
  }, [session?.sessionToken]);

  const handleLogout = () => {
    clearSession();
    navigate('/');
  };

  const handleCreateRoom = async () => {
    setCreateError('');
    setCreateLoading(true);

    try {
      const response = await api.post('/rooms', {
        rounds: Number(rounds),
        drawTime: Number(drawTime),
        maxPlayers: 8,
        category
      });

      setRoom(response.data);
      setPlayers(response.data.players || []);
      navigate(`/room/${response.data.code}`);
    } catch (err) {
      console.error('Create room error:', err);
      setCreateError(err.response?.data?.message || 'Failed to create room. Please try again.');
    } finally {
      setCreateLoading(false);
    }
  };

  const handleJoin = async (e) => {
    e.preventDefault();
    setJoinError('');

    const normalizedRoomCode = roomCode.trim().toUpperCase();
    if (normalizedRoomCode.length !== 6) {
      setJoinError('Room code must be exactly 6 characters');
      return;
    }

    setJoinLoading(true);
    try {
      const response = await api.post(`/rooms/${normalizedRoomCode}/join`);
      setRoom(response.data);
      setPlayers(response.data.players || []);
      navigate(`/room/${response.data.code}`);
    } catch (err) {
      console.error('Join room error:', err);
      setJoinError(err.response?.data?.message || 'Room not found or unable to join.');
    } finally {
      setJoinLoading(false);
    }
  };


  return (
    <div className="shell">
      <Header>
        <strong className="person"><Avatar color={session.color}/><span>{session.name}</span></strong>
        <Link to="/leaderboard"><Trophy/> Leaderboard</Link>
        <button className="outline-btn" onClick={handleLogout}>Change Avatar</button>
      </Header>
      <main className="content stack">
        <div className="pair">
          <section className="panel stack setup">
            <h2><House/> Create a Private Room</h2>
            {createError && <p role="alert" className="error">{createError}</p>}
            <Options title="Rounds" values={[3,5,8]} selected={rounds} choose={setRounds}/>
            <Options title="Draw Time" values={[60,80,100]} selected={drawTime} choose={setDrawTime} unit="s"/>
            <label className="setting">Word Category
              <select value={category} onChange={e => setCategory(e.target.value)}>
                <option value="General">General Mix</option>
                <option value="Animals">Animals &amp; Nature</option>
                <option value="Food">Food &amp; Cooking</option>
                <option value="Gaming">Gaming</option>
                <option value="Tech">Tech &amp; Gadgets</option>
                <option value="Movies">Movies &amp; TV</option>
              </select>
            </label>
            <button className="primary" onClick={handleCreateRoom} disabled={createLoading}>
              {createLoading ? 'Generating Room...' : <><Plus/> Create Room</>}
            </button>
          </section>
          <form className="panel stack setup" onSubmit={handleJoin}>
            <h2><KeyRound/> Join by Room Code</h2>
            <div className="paper-plane"><Mascot/><Send/></div>
            {joinError && <p className="error" role="alert">{joinError}</p>}
            <label>6-character room code
              <input value={roomCode} onChange={e => setRoomCode(e.target.value.toUpperCase())}
                placeholder="e.g. XK92TZ" maxLength={6}/>
            </label>
            <button className="primary" disabled={joinLoading || roomCode.trim().length !== 6}>
              {joinLoading ? 'Connecting...' : 'Join Room'}
            </button>
          </form>
        </div>
        <section className="panel history">
          <div className="spread"><h2>Recent Games</h2><Link to="/leaderboard">View All-Time Top 10 →</Link></div>
          {recentLoading ? <p>Loading recent matches...</p> : !recentGames.length ?
            <p>No completed matches yet. Start a room to play the first game!</p> :
            recentGames.map(game => (
              <div className="recent" key={game.gameId}>
                <strong>{game.roomCode}</strong>
                <small>{game.playerCount} {game.playerCount === 1 ? 'player' : 'players'} · R{game.currentRound}/{game.totalRounds}</small>
                <strong>{game.finalWord}</strong>
                <span>{game.winnerName && <><Trophy/> {game.winnerName} ({game.winnerScore} pts)</>}</span>
                <span className="success">Finished</span>
              </div>
            ))}
        </section>
      </main>
    </div>
  );
}

function Options({ title, values, choose, selected, unit = '' }) {
  return (
    <div className="setting" role="group" aria-label={title}>
      {title}
      <div className="choices">
        {values.map(value => <button key={value} className="outline-btn"
          aria-pressed={selected === value} onClick={() => choose(value)}>{value}{unit}</button>)}
      </div>
    </div>
  );
}
