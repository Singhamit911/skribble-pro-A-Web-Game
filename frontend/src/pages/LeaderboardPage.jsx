import { Header, Avatar } from '../components/Studio';
import { RefreshCw, Trophy } from 'lucide-react';
import React, { useEffect, useState, useCallback } from 'react';
import { Link } from 'react-router-dom';
import api from '../services/api';
import { useSession } from '../hooks/useSession';

const MEDALS = ['🥇', '🥈', '🥉'];

export default function LeaderboardPage() {
  const session = useSession(true);
  const [entries, setEntries] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const fetchLeaderboard = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const response = await api.get('/games/leaderboard?limit=10');
      setEntries(Array.isArray(response.data) ? response.data : []);
    } catch (err) {
      console.error('Failed to load leaderboard:', err);
      setError(err.response?.data?.message || 'Unable to load leaderboard right now.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!session?.sessionToken) return;
    fetchLeaderboard();
  }, [session?.sessionToken, fetchLeaderboard]);

  const topThree = entries.slice(0, 3);


  const colors = ['#ff626d', '#18c7aa', '#864fff', '#17a1ff', '#ed62ae'];
  return (
    <div className="shell">
      <Header>
        <button onClick={fetchLeaderboard} disabled={loading}><RefreshCw/>{loading ? 'Refreshing...' : 'Refresh'}</button>
        <Link to="/lobby" className="outline-btn">← Back to Lobby</Link>
      </Header>
      <main className="content stack ranks">
        <div className="text-center">
          <h1><Trophy/> All-Time Leaderboard</h1>
          <p>Cumulative scores across completed matches</p>
        </div>
        {error && <p className="error" role="alert">{error}</p>}
        {loading ? <p>Loading top players...</p> : !entries.length ? (
          <section className="panel stack text-center">
            <h2>No Champions Yet</h2>
            <p>Finish a match to claim the #1 spot on the all-time leaderboard!</p>
            <Link to="/lobby">Go to Lobby</Link>
          </section>
        ) : <>
          <div className="podium">
            {topThree.map((entry, idx) => (
              <section key={entry.rank} className="panel person">
                <span className="text-3xl">{MEDALS[idx]}</span>
                <Avatar color={colors[idx]}/>
                <div><small>Rank #{entry.rank}</small><h3>{entry.name}</h3>{entry.score.toLocaleString()} pts</div>
              </section>
            ))}
          </div>
          <div className="panel">
            <table>
              <thead><tr><th>Rank</th><th>Player</th><th>Total Score</th></tr></thead>
              <tbody>
                {entries.map((entry, idx) => (
                  <tr key={entry.guestId || entry.rank}>
                    <td>{entry.rank}</td>
                    <td><div className="person"><Avatar color={colors[idx % colors.length]}/>
                      <span>{entry.name}{entry.guestId && entry.guestId === session?.guestId && ' (You)'}</span>
                    </div></td>
                    <td>{entry.score.toLocaleString()} pts</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>}
      </main>
    </div>
  );
}
