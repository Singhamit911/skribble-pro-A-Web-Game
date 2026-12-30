import React, { useState } from 'react';
import { Link } from 'react-router-dom';
import { Sun, Moon, LoaderCircle } from 'lucide-react';

export function Mascot() {
  return (
    <svg className="mascot" viewBox="0 0 160 58" aria-hidden="true">
      <g stroke="var(--outline)" strokeWidth="1.4" fill="#160c48">
        <path d="M27 51 Q24 6 72 5 Q112 4 114 51Z"/>
        <path d="M113 52L131 12L144 18L128 52Z" fill="#994dff"/>
        <path d="M131 12L145 2L144 18Z" fill="#ffd3ae"/>
        <path d="M140 6L145 2L145 8Z" fill="#5422aa"/>
        <path d="M17 52C7 36 42 25 49 43Q55 58 41 53Q36 60 29 53Q23 59 17 52ZM133 29Q149 29 148 41Q155 54 134 56Q124 51 133 45Q120 35 133 29Z"/>
      </g>
      <g transform="rotate(-10 78 29)">
        <ellipse cx="68" cy="30" rx="8" ry="12" fill="white"/>
        <ellipse cx="93" cy="30" rx="8" ry="12" fill="white"/>
        <g fill="#160c48"><ellipse cx="72" cy="32" rx="3.5" ry="6"/><ellipse cx="97" cy="32" rx="3.5" ry="6"/></g>
      </g>
    </svg>
  );
}

export function Brand() {
  return <span className="brand"><Mascot/>Skribble<span>Pro</span></span>;
}

export function Avatar({ color }) {
  return (
    <svg className="avatar" viewBox="0 0 48 48" aria-hidden="true">
      <circle cx="24" cy="24" r="24" fill={color || '#9971ff'}/>
      {[18, 30].map(x => <g key={x}>
        <ellipse cx={x} cy="18" rx="4" ry="6" fill="white"/>
        <ellipse cx={x+1} cy="19" rx="1.7" ry="2.8" fill={color || '#9971ff'}/>
      </g>)}
      <path d="M17 31 Q24 38 31 31" fill="none" stroke="white" strokeWidth="2.8" strokeLinecap="round"/>
    </svg>
  );
}

export function ThemeSwitch() {
  const [night, setNight] = useState(() => document.documentElement.dataset.theme === 'night');
  function toggle() {
    const theme = night ? 'day' : 'night';
    document.documentElement.dataset.theme = theme;
    setNight(!night);
    try { localStorage.setItem('skribblepro-theme', theme); } catch { /* Keep the current view usable. */ }
  }
  return (
    <button type="button" className="theme-switch" aria-label="Night mode" role="switch"
      aria-checked={night} title={night ? 'Use day mode' : 'Use night mode'} onClick={toggle}>
      <Sun/><Moon/>
    </button>
  );
}

export function Header({ children }) {
  return <header className="panel topbar"><Brand/><ThemeSwitch/><div className="actions">{children}</div></header>;
}

export function PageStatus({ error, children }) {
  return (
    <main className="center-page">
      <section className="panel stack text-center">
        {error ? <><h2>{children}</h2><p role="alert">{error}</p>
          <Link className="primary" to="/lobby">Back to Lobby</Link></> :
          <><LoaderCircle className="animate-spin mx-auto"/>{children}</>}
      </section>
    </main>
  );
}
