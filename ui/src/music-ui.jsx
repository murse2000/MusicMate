import { useEffect, useState } from 'react';
import { AudioLines } from 'lucide-react';

export function send(command, data = {}) {
  window.MusicMate?.send(command, JSON.stringify(data));
}

export function durationText(duration) {
  const hours = Math.floor(duration / 3600);
  const minutes = Math.floor(duration / 60) % 60;
  const seconds = String(duration % 60).padStart(2, '0');
  return hours ? `${hours}:${String(minutes).padStart(2, '0')}:${seconds}` : `${minutes}:${seconds}`;
}

export function Cover({ song, className = '', eager = false }) {
  const [failed, setFailed] = useState(false);
  useEffect(() => setFailed(false), [song?.id, song?.artRev]);
  return (
    <div className={`cover-art ${className}`}>
      {song && !failed ? <img src={`/song-art/${song.id}.jpg?v=${song.artRev || 0}`} alt={eager ? `${song.title} 표지` : ''}
        loading={eager ? 'eager' : 'lazy'} onError={() => setFailed(true)} /> : <AudioLines aria-hidden="true" />}
    </div>
  );
}
