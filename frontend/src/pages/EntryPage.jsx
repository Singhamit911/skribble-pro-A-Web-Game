import { Brand, ThemeSwitch } from '../components/Studio';
import { ArrowRight, Check, ExternalLink, Gamepad2, Linkedin, UserRound } from 'lucide-react';
import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import api from '../services/api';
import { useGameStore } from '../store/gameStore';

const COLOR_SWATCHES = [
  '#FF6B6B', '#4ECDC4', '#45B7D1', '#FED766',
  '#9B5DE5', '#F15BB5', '#00BBF9', '#00F5D4'
];

export default function EntryPage() {
  const navigate = useNavigate();
  const setSession = useGameStore((state) => state.setSession);

  const [name, setName] = useState('');
  const [selectedColor, setSelectedColor] = useState(COLOR_SWATCHES[0]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');

    const trimmed = name.trim();
    if (trimmed.length < 3 || trimmed.length > 20) {
      setError('Name must be between 3 and 20 characters');
      return;
    }

    setLoading(true);
    try {
      const response = await api.post('/sessions', {
        name: trimmed,
        color: selectedColor
      });

      setSession(response.data);
      navigate('/lobby');
    } catch (err) {
      console.error('Session error:', err);
      setError(err.response?.data?.message || 'Failed to create guest session. Is the server running?');
    } finally {
      setLoading(false);
    }
  };


  return (
    <main className="center-page welcome">
      <ThemeSwitch/>
      <div className="entry">
        <h1><Brand/></h1>
        <p>Draw, guess, and sabotage your friends.</p>
        <form onSubmit={handleSubmit} className="panel stack">
          {error && <p className="error" role="alert">{error}</p>}
          <label>Player name
            <input value={name} onChange={e => setName(e.target.value)} placeholder="e.g. PixelMaster"
              maxLength={20} autoFocus/>
          </label>
          <fieldset>
            <legend>Avatar color</legend>
            <div className="swatches">
              {COLOR_SWATCHES.map(color => (
                <button type="button" key={color} aria-label={'Avatar color ' + color}
                  aria-pressed={selectedColor === color} onClick={() => setSelectedColor(color)}
                  style={{ backgroundColor: color }}>
                  {selectedColor === color && <Check/>}
                </button>
              ))}
            </div>
          </fieldset>
          <button className="primary" disabled={loading}>
            {loading ? 'Creating session...' : <>Play Now <ArrowRight/></>}
          </button>
        </form>
        <small>No sign-in required</small>
      </div>

      <div className="entry-info">
        <section className="panel entry-card" aria-labelledby="how-to-play-heading">
          <h2 id="how-to-play-heading"><Gamepad2 aria-hidden="true"/> How to Play</h2>
          <ol className="how-steps">
            <li>
              <span className="step-num" aria-hidden="true">1</span>
              <div>
                <strong>Pick a word &amp; draw</strong>
                <p>Each turn, one player chooses from 3 words and sketches it on the canvas.</p>
              </div>
            </li>
            <li>
              <span className="step-num" aria-hidden="true">2</span>
              <div>
                <strong>Guess fast for more points</strong>
                <p>Type guesses in chat — close guesses show a hint, and faster answers score higher.</p>
              </div>
            </li>
            <li>
              <span className="step-num" aria-hidden="true">3</span>
              <div>
                <strong>Use power-ups</strong>
                <p>Guessers get 2 sabotage tokens per turn (Freeze, Erase, Fake Lines). Drawers can use Shield (6s) or Reveal Hint once per turn.</p>
              </div>
            </li>
            <li>
              <span className="step-num" aria-hidden="true">4</span>
              <div>
                <strong>Rotate &amp; win</strong>
                <p>Everyone takes a turn drawing. Highest total score after all rounds wins.</p>
              </div>
            </li>
          </ol>
        </section>

        <section className="panel entry-card about-card" aria-labelledby="about-heading">
          <h2 id="about-heading"><UserRound aria-hidden="true"/> About</h2>
          <div className="about-tags" aria-label="Developer profile">
            <span>Amit</span>
            <span>1.5 YOE</span>
            <span>Java Full-Stack · Backend-Heavy</span>
          </div>
          <p>
            Hi, I’m <strong>Amit</strong>, a Java Full-Stack Developer (backend-heavy) with 1.5 years of experience.
          </p>
          <p>
            I built <strong>SkribblePro</strong> purely as a hands-on learning project — to dive deeper into
            real-time WebSockets, Redis state management, PostgreSQL persistence, microservices, and resilient
            system design.
          </p>
          <p>
            It’s an independent project inspired by the classic drawing-and-guessing game format, with no
            intention of copying or replacing <strong>Skribbl.io</strong>.
          </p>
          <div className="about-footer">
            <a
              className="outline-btn"
              href="https://www.linkedin.com/in/contact-singhamit"
              target="_blank"
              rel="noopener noreferrer"
            >
              <Linkedin aria-hidden="true"/>
              Connect on LinkedIn
              <ExternalLink aria-hidden="true" style={{ width: '0.95em', height: '0.95em' }}/>
            </a>
          </div>
        </section>
      </div>
    </main>
  );
}
