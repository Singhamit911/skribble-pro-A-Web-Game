import { Mascot } from '../Studio';
import { Timer } from 'lucide-react';
import React from 'react';

export default function WordPickModal({ choices = [], timeLeft = 15, onPickWord }) {
  return (
    <div className="scene">
      <div className="panel pick">
        <Mascot/>
        <strong className="accent"><Timer/> Pick a word ({timeLeft}s)</strong>
        <h2>It’s your turn to draw!</h2>
        <p>Choose a word before time runs out.</p>
        {choices?.length ? <div className="choices">
          {choices.map(word => <button key={word} onClick={() => onPickWord(word)}>{word}</button>)}
        </div> : <p>Loading word choices...</p>}
        <small>A word will be picked automatically.</small>
      </div>
    </div>
  );
}
