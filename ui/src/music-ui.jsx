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

// Keep the same placeholder tint for all tracks on an album.
const tints = ['#af6185', '#6b73b7', '#4c838a', '#a27053', '#7661a5', '#547b9f', '#9c5d78'];
function coverTint(text) {
  let hash = 0;
  for (const c of text) hash = (hash * 31 + c.codePointAt(0)) >>> 0;
  return tints[hash % tints.length];
}

export function Cover({ song, className = '', eager = false }) {
  const [failed, setFailed] = useState(false);
  useEffect(() => setFailed(false), [song?.id, song?.artRev]);
  return (
    <div className={`cover-art ${className}`} style={failed && song ? { '--cover-tone': coverTint(song.album || song.artist || song.id) } : undefined}>
      {song && !failed ? <img src={`/song-art/${song.id}.jpg?v=${song.artRev || 0}`} alt={eager ? `${song.title} 표지` : ''}
        loading={eager ? 'eager' : 'lazy'} onError={() => setFailed(true)} /> : <AudioLines aria-hidden="true" />}
    </div>
  );
}
