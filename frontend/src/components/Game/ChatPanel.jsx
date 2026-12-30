import { Send, MessageCircleMore } from 'lucide-react';
import React, { useState, useRef, useEffect } from 'react';

export default function ChatPanel({ messages = [], isDrawer, hasGuessed, phase, onSendGuess }) {
  const [guess, setGuess] = useState('');
  const logRef = useRef(null);

  useEffect(() => {
    const log = logRef.current;
    if (log) log.scrollTop = log.scrollHeight;
  }, [messages]);

  useEffect(() => {
    const log = logRef.current;
    const observer = new ResizeObserver(() => { log.scrollTop = log.scrollHeight; });
    observer.observe(log);
    return () => observer.disconnect();
  }, []);

  const inputDisabled = isDrawer || hasGuessed || phase !== 'DRAWING';

  const placeholder = isDrawer
    ? 'You are drawing!'
    : hasGuessed
      ? 'You guessed it! 🎉'
      : phase !== 'DRAWING'
        ? 'Waiting for drawing...'
        : 'Type your guess...';

  const handleSubmit = (e) => {
    e.preventDefault();
    const trimmed = guess.trim();
    if (!trimmed || inputDisabled) return;
    const sent = onSendGuess(trimmed);
    if (sent !== false) {
      setGuess('');
    }
  };

  return (
    <aside className="panel chat">
      <h3 className="live">Guesses &amp; Chat</h3>
      <div ref={logRef} className="messages" role="log">
        {messages.map((msg, idx) => {
          if (msg.type === 'SUCCESS') return (
            <div className="success" key={idx}>
              {msg.text} {msg.pointsAwarded > 0 && <strong>+{msg.pointsAwarded} pts</strong>}
            </div>
          );
          if (msg.type === 'CLOSE') return <div className="close-guess" key={idx}>💡 {msg.text}</div>;
          if (msg.type === 'SYSTEM') return <p key={idx}>{msg.text}</p>;
          return (
            <div key={idx}><strong style={{ '--player': msg.senderColor || '#4ECDC4' }}>{msg.senderName}: </strong>{msg.text}</div>
          );
        })}
        {!messages.length && <p className="empty-chat"><MessageCircleMore/>Guesses will appear here once drawing starts!</p>}
      </div>
      <form onSubmit={handleSubmit} className="flex gap-2">
        <input aria-label="Guess" value={guess} onChange={e => setGuess(e.target.value)}
          disabled={inputDisabled} placeholder={placeholder} maxLength={60}/>
        <button className="primary" aria-label="Send" disabled={inputDisabled || !guess.trim()}><Send/></button>
      </form>
    </aside>
  );
}
