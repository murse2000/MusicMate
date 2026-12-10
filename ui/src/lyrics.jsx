import { ArrowUpFromLine } from 'lucide-react';
import { activeLine } from './lrc';
import { send } from './music-ui';

export function CoverLyrics({ lines, position }) {
  const index = activeLine(lines, position);
  const line = lines[index];
  if (!line?.text) return null;

  return <div key={`${line.start}-${index}`} className="cover-lyrics" role="region" aria-label="현재 재생 가사">
    <p dir="auto">{line.words.length ? line.words.map((word, index) => (
      <span key={index} className={word.start <= position ? 'karaoke-sung' : 'karaoke-upcoming'}>{word.text}</span>
    )) : line.text}</p>
  </div>;
}

export function Lyrics({ song, lyrics }) {
  const data = lyrics.id === song.id ? lyrics : {};
  return <section className="karaoke" aria-label="가사 화면">
    <div className="karaoke-header">
      <div><h2>가사</h2><p>{data.loading ? '시간 가사 찾는 중…' : '일반 가사'}</p></div>
      <button type="button" aria-label="LRC 가져오기" onClick={() => send('pickLrc', { id: song.id })}>
        <ArrowUpFromLine size={16} aria-hidden="true" /> LRC
      </button>
    </div>
    {lyrics.importError && <p className="lyrics-notice" role="status">{lyrics.importError}</p>}
    <div className="karaoke-scroll">
      <p className="player-lyrics" aria-live="polite">{data.text || (data.loading || data.id !== song.id
        ? '가사를 읽는 중…' : data.status || '시간 정보나 일반 가사가 없습니다.')}</p>
    </div>
  </section>;
}
