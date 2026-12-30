import { useEffect, useMemo, useRef, useState } from 'react';
import { AudioLines, ChevronRight, Download, Ellipsis, Heart, ListMusic, Menu, MicVocal, Pause, Play, SlidersHorizontal, Repeat, Repeat1, Shuffle, SkipBack, SkipForward, Volume1, Volume2, X } from 'lucide-react';
import { Cover, durationText, send } from './music-ui';
import {FullLyrics,Meter,useCoverGestures} from './listening';
import { CoverLyrics } from './lyrics';
import { Sheet } from './song-sheet';
import { parseLrc } from './lrc';

export function Player({ library, playback, lyrics, navigate, inspect, lyricsOffset = 0 }) {
  const [full,setFull]=useState(false);
  const gestures=useCoverGestures(playback, () => { if (song) setFull(true); });
  const [panel, setPanel] = useState('');
  const [showTimed, setShowTimed] = useState(true);
  const [queueSave, setQueueSave] = useState(null);
  const [drag, setDrag] = useState(null);
  const dragRef = useRef(null);
  const queueListRef = useRef(null);
  const { songs, favorites } = library;
  const songMap = useMemo(() => new Map(songs.map((entry) => [entry.id, entry])), [songs]);
  const next = songMap.get(playback.nextId);
  const current = songMap.get(playback.id);
  const previous = songMap.get(playback.lastId);
  const song = current || previous || songs[0];
  const actualQueue = Boolean(current && playback.queue?.length);
  const queueKey = playback.queue ? playback.queue.join('\u0001') : '';
  const queue = useMemo(() => (actualQueue
    ? playback.queue.map((id, index) => ({ song: songMap.get(id), index })).filter((entry) => entry.song)
    : songs.map((entry, index) => ({ song: entry, index }))),
    [actualQueue, queueKey, songMap, songs]);
  const loopA = playback.loopA ?? -1;
  const loopB = playback.loopB ?? -1;
  const duration = current ? playback.duration || song?.duration || 0 : song?.duration || 0;
  const playing = Boolean(current && playback.playing);
  const position = current ? Math.min(duration || 0, playback.position || 0) : 0;
  const isFavorite = Boolean(song && favorites.includes(song.id));
  const starLabel = isFavorite ? '즐겨찾기 해제' : '즐겨찾기에 추가';
  const ready = Boolean(playback.ready && song);
  const repeat = playback.repeat || 0;
  const synced = song && lyrics.id === song.id ? lyrics.synced || '' : '';
  const timedLines = useMemo(() => parseLrc(synced), [synced]);
  const hasTimed = timedLines.some((line) => line.text);
  const timedVisible = Boolean(current && hasTimed && showTimed);
  const lyricSong = current?.id || (full ? song?.id : undefined);

  useEffect(() => {
    if (lyricSong) send('trackLyrics', { id: lyricSong });
  }, [lyricSong]);

  useEffect(() => {
    if (!timedVisible && !full) return;
    send('lyricsVisible', { visible: true });
    return () => send('lyricsVisible', { visible: false });
  }, [timedVisible,full]);

  function closePanel() {
    setPanel('');
    setQueueSave(null);
    dragRef.current = null;
    setDrag(null);
  }

  function toggle() {
    if (!song) return;
    if (current || previous) send('playToggle');
    else send('playTrack', { id: song.id });
  }

  function startQueueDrag(event, entry, position) {
    const list = queueListRef.current;
    if (!list || !actualQueue) return;
    const rows = [...list.querySelectorAll(':scope > li')];
    if (!rows.length) return;
    const first = rows[0].getBoundingClientRect();
    const last = rows[rows.length - 1].getBoundingClientRect();
    const state = {
      pointerId: event.pointerId, from: position, entryIndex: entry.index,
      startY: event.clientY, over: position, dy: 0,
      rowH: (last.bottom - first.top) / rows.length || 44,
    };
    dragRef.current = state;
    try { event.currentTarget.setPointerCapture(event.pointerId); } catch (ignored) { }
    setDrag(state);
  }

  function moveQueueDrag(event) {
    const state = dragRef.current;
    if (!state || event.pointerId !== state.pointerId) return;
    const dy = event.clientY - state.startY;
    const over = Math.max(0, Math.min(queue.length - 1, state.from + Math.round(dy / state.rowH)));
    const next = { ...state, dy, over };
    dragRef.current = next;
    setDrag(next);
  }

  function endQueueDrag(event) {
    const state = dragRef.current;
    if (!state || event.pointerId !== state.pointerId) return;
    dragRef.current = null;
    setDrag(null);
    if (state.over !== state.from) {
      const target = queue[Math.max(0, Math.min(queue.length - 1, state.over))];
      if (target) send('queueMove', { from: state.entryIndex, to: target.index });
    }
  }

  function queueRowStyle(position) {
    if (!drag) return undefined;
    if (position === drag.from) return { transform: `translateY(${drag.dy}px)`, zIndex: 2 };
    if (drag.from < drag.over && position > drag.from && position <= drag.over) return { transform: `translateY(${-drag.rowH}px)` };
    if (drag.over < drag.from && position >= drag.over && position < drag.from) return { transform: `translateY(${drag.rowH}px)` };
    return undefined;
  }

  // 제목만 길면 한 방향으로 계속 흘려 보여준다. 가수와 재생시간은 고정 열에 둔다 (내용이 바뀐 행만 측정한다).
  function measureMarquee(el) {
    if (!el) return;
    const text = el.firstElementChild?.textContent || '';
    if (el.dataset.mqText === text) return;
    const box = el.parentElement;
    if (!box || !box.clientWidth || !el.scrollWidth) return;
    el.dataset.mqText = text;
    el.classList.remove('mq-on');
    el.style.animationDuration = '';
    const contentW = el.scrollWidth;
    if (contentW > box.clientWidth + 4) {
      el.style.animationDuration = `${Math.max(3, contentW / 45).toFixed(1)}s`;
      el.classList.add('mq-on');
    }
  }

  function toggleLyrics() { setFull(true); }

  const [visual,setVisual] = useState({});
  const [color,setColor] = useState();
  useEffect(() => {
    setColor(undefined);
    window.waveResult = data => setVisual(JSON.parse(data));
    if (song) send('wave',{id:song.id});
    const img = new Image();
    img.onload = () => {
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = 12;
      const ctx = canvas.getContext('2d');
      ctx.drawImage(img, 0, 0, 12, 12);
      const pixels = ctx.getImageData(0, 0, 12, 12).data;
      const rgb = [0, 0, 0];
      for (let i = 0; i < pixels.length; i += 4) {
        const channels = pixels.subarray(i, i + 3);
        const saturation = Math.max(...channels) - Math.min(...channels);
        channels.forEach((v, c) => { rgb[c] += v * saturation * saturation; });
      }
      const peak = Math.max(...rgb);
      if (peak) setColor('rgb(' + rgb.map(v => Math.round(132 + 123 * v / peak)).join(',') + ')');
    };
    if (song && localStorage.albumTheme !== 'off') img.src='/song-art/'+song.id+'.jpg?v='+(song.artRev||0);
    return () => { img.onload=null; window.waveResult=()=>{}; };
  },[song?.id,song?.artRev]);
  return (
    <section style={{"--album":color}} className="player-screen" aria-label="음원 플레이어">
      <div className="player-ambience" aria-hidden="true">
        {song && <Cover key={song.id} song={song} className="ambient-cover" />}
      </div>
      <header className="now-header">
        <AudioLines aria-hidden="true" size={19}/>
        <h2>{playing ? '지금 재생 중' : current ? '일시정지' : '음악 재생'}</h2>
        {actualQueue && <button className="queue-count" onClick={() => setPanel('queue')} aria-label="대기열 보기">
          {playback.currentIndex + 1} / {playback.queue.length}
        </button>}
        <button className="round-btn" disabled={!song} aria-label="곡 상세" onClick={() => inspect(song.id)}><Ellipsis/></button>
      </header>
      <div className="player-layout">
        <div {...gestures} data-deck={localStorage.deck||"cover"} data-swipes={!!gestures.onPointerDown} data-playing={playing} className="player-visual">
          <Cover key={song?.id || 'empty'} song={song} eager className="player-cover" />
          {localStorage.deck==='tape' && <div className="tape18" aria-hidden="true"><i/><i/></div>}
          {hasTimed && <button className="toggle18" aria-pressed={showTimed} onClick={()=>setShowTimed(!showTimed)}>가사 {showTimed?'숨기기':'보기'}</button>}
          <div className="player-shade" aria-hidden="true" />
          {timedVisible && <CoverLyrics lines={timedLines} position={Math.max(0, (playback.position || 0) + lyricsOffset)} />}
        </div>
        {full && song && <FullLyrics song={song} lyrics={lyrics} lines={timedLines} position={position} playing={playing}
          offset={lyricsOffset} seekable={!!current && playback.seekable} close={()=>setFull(false)}/>}
        <div className="player-details">
          {song ? (
            <div className="song-heading">
              <div key={song.id} className="song-heading-copy">
                <h1>{song.title}</h1>
                <p>{song.artist || '가수 미상'}</p>
                {song.album && <small>{song.album}</small>}
              </div>
              <PlayerButton label={starLabel} pressed={isFavorite} onClick={() => send('favorite', { id: song.id })}>
                <Heart fill={isFavorite ? 'currentColor' : 'none'} />
              </PlayerButton>
            </div>
          ) : (
            <div className="player-empty">
              <h1>재생할 음원이 없어요</h1>
              <button className="empty-download" type="button" onClick={() => navigate('download')}><Download size={17} /> 음원 다운로드</button>
            </div>
          )}

          {localStorage.meter==='on' && <Meter playing={playing}/>}
          <div className="player-timeline">
            {visual.id===song?.id && visual.peaks && <svg aria-hidden="true" viewBox="0 0 384 40" preserveAspectRatio="none" style={{display:'block',width:'100%',height:32}}>
              {visual.peaks.map((v,i)=><rect key={i} x={4*i} width="3" rx="1.5" y={19-v} height={2*v+2}
                fill={i*duration < position*96 ? 'var(--album,#ff93ba)' : '#ffffff52'}/>)}
            </svg>}
            <PlayerSlider key={song?.id} label="재생 위치" value={position} max={duration || 1} step={100}
              disabled={!current || !playback.seekable || !duration} format={(value) => durationText(Math.floor(value / 1000))}
              onCommit={(position) => send('seek', { position })} />
            <div className="time-labels"><span>{durationText(Math.floor(position / 1000))}</span>
              <span>{duration ? `−${durationText(Math.floor(Math.max(0, duration - position) / 1000))}` : '–'}</span></div>
          </div>

          <div className="player-transport">
            <PlayerButton label="셔플" pressed={Boolean(playback.shuffle)} disabled={!ready} onClick={() => send('playShuffle')}><Shuffle /></PlayerButton>
            <PlayerButton label="이전 곡" disabled={!current || !playback.previous} onClick={() => send('playPrevious')}><SkipBack fill="currentColor" /></PlayerButton>
            <PlayerButton primary label={playing ? '일시정지' : '재생'} disabled={!ready} onClick={toggle}>
              {playing ? <Pause fill="currentColor" /> : <Play fill="currentColor" />}
            </PlayerButton>
            <PlayerButton label="다음 곡" disabled={!current || !playback.next} onClick={() => send('playNext')}><SkipForward fill="currentColor" /></PlayerButton>
            <PlayerButton label={repeat === 1 ? '한 곡 반복' : repeat === 2 ? '전체 반복' : '반복 꺼짐'} pressed={Boolean(repeat)}
              disabled={!ready} onClick={() => send('playRepeat')}>{repeat === 1 ? <Repeat1 /> : <Repeat />}</PlayerButton>
          </div>

          <div className="volume-row">
            <Volume1 size={17} aria-hidden="true" />
            <PlayerSlider label="플레이어 음량" value={Math.round((playback.volume ?? 1) * 100)} max={100} step={1}
              disabled={!playback.ready} format={(value) => `${value}%`} onCommit={(value) => send('playVolume', { volume: value / 100 })} />
            <Volume2 size={19} aria-hidden="true" />
          </div>

          <div className="player-actions">
            <button type="button" aria-expanded={full} onClick={toggleLyrics} disabled={!song}>
              <MicVocal size={18} aria-hidden="true" /> 전체 가사
            </button>
            <button type="button" aria-expanded={panel === 'queue'} onClick={() => setPanel('queue')} disabled={!queue.length}>
              <ListMusic size={19} aria-hidden="true" /> 대기열
            </button>
            <button type="button" aria-expanded={panel === 'tools'} onClick={() => setPanel('tools')} disabled={!song}>
              <SlidersHorizontal size={18}/> {loopA >= 0 ? '반복 설정' : '재생 도구'}
            </button>
          </div>
          {next && current && <button type="button" className="up-next" onClick={() => setPanel('queue')}>
            <Cover song={next}/>
            <span><small>다음 곡</small><strong>{next.title}{next.artist && ' · ' + next.artist}</strong></span>
            <ChevronRight size={18}/>
          </button>}
          {panel === 'tools' && <Sheet title="재생 도구" close={closePanel}>
          <div className="player-extras">
            <div className="extra-group" role="group" aria-label="구간 반복">
              <span className="extra-label">구간 반복</span>
              <button type="button" className={`extra-chip ${loopA >= 0 ? 'active' : ''}`} disabled={!current}
                onClick={() => send('abSetA')}>{loopA >= 0 ? `A ${durationText(Math.floor(loopA / 1000))}` : 'A 지점'}</button>
              <button type="button" className={`extra-chip ${loopB >= 0 ? 'active' : ''}`}
                disabled={!current || loopA < 0 || position <= loopA + 500} onClick={() => send('abSetB')}>
                {loopB >= 0 ? `B ${durationText(Math.floor(loopB / 1000))}` : 'B 지점'}</button>
              {(loopA >= 0 || loopB >= 0) && <button type="button" className="extra-chip" onClick={() => send('abClear')}>해제</button>}
            </div>
            {hasTimed && (
              <div className="extra-group" role="group" aria-label="가사 오프셋">
                <span className="extra-label">가사 오프셋</span>
                <button type="button" className="extra-chip" onClick={() => send('lyricsOffsetDelta', { delta: -500 })}>−0.5초</button>
                <span className="extra-value">{lyricsOffset > 0 ? '+' : ''}{(lyricsOffset / 1000).toFixed(1)}초</span>
                <button type="button" className="extra-chip" onClick={() => send('lyricsOffsetDelta', { delta: 500 })}>+0.5초</button>
                {lyricsOffset !== 0 && <button type="button" className="extra-chip" onClick={() => send('lyricsOffsetSet', { value: 0 })}>초기화</button>}
              </div>
            )}
          </div>
          {!hasTimed && <p className="tool-note">시간 정보가 있는 가사에서는 싱크를 조절할 수 있어요.</p>}
          </Sheet>}
          {playback.message && <p role="status" className="playlist-message">{playback.message}</p>}
        </div>
      </div>

      {panel === 'queue' && <Sheet title={queueSave === null ? '대기열 · ' + queue.length + '곡' : '대기열 저장'}
        close={closePanel} back={queueSave !== null ? () => setQueueSave(null) : undefined}>
        {queueSave === null && <>
        {actualQueue && <div className="queue-save-row">
          <button type="button" className="text-button" onClick={() => setQueueSave('')}>현재 대기열을 플레이리스트로 저장</button>
        </div>}
        <ol className="player-queue" ref={queueListRef}>{queue.map((entry, position) => (
            <li key={`${entry.song.id}-${entry.index}`} className={drag?.from === position ? 'dragging' : undefined}
              style={queueRowStyle(position)}>
              {actualQueue && <button type="button" className="queue-drag" aria-label={`${entry.song.title} 드래그하여 순서 변경`}
                onPointerDown={(event) => startQueueDrag(event, entry, position)}
                onPointerMove={moveQueueDrag} onPointerUp={endQueueDrag} onPointerCancel={endQueueDrag}>
                <Menu size={18} aria-hidden="true" />
              </button>}
              <button type="button" className="queue-jump" aria-current={entry.song.id === current?.id || undefined} onClick={() =>
                actualQueue ? send('playJump', { id: entry.song.id }) : send('playTrack', { id: entry.song.id })}>
                <span className="queue-line"><span className="queue-marquee" ref={measureMarquee}><span>{entry.song.title}</span><span aria-hidden="true">{entry.song.title}</span></span></span>
                <span className="queue-artist">{entry.song.artist || '가수 미상'}</span>
                {entry.song.duration > 0 && <span className="queue-duration">{durationText(Math.floor(entry.song.duration / 1000))}</span>}
              </button>
              {actualQueue && <button type="button" className="queue-remove" aria-label={`${entry.song.title} 대기열에서 제거`}
                onClick={() => send('queueRemove', { index: entry.index })}><X size={16} aria-hidden="true" /></button>}
            </li>
          ))}</ol>
        </>}
        {queueSave !== null && (
          <form className="tag-edit-card" aria-label="대기열을 플레이리스트로 저장"
            onSubmit={(event) => {
              event.preventDefault();
              const name = queueSave.trim();
              if (!name || !actualQueue) return;
              send('saveQueuePlaylist', { name, ids: playback.queue });
              setQueueSave(null);
            }}>
            <h2>대기열을 플레이리스트로 저장</h2>
            <p>{queue.length}곡을 새 플레이리스트에 저장합니다.</p>
            <label>플레이리스트 이름
              <input value={queueSave} maxLength={80} autoFocus placeholder="예: 퇴근길"
                onFocus={(event) => setTimeout(() => event.target.scrollIntoView({ block: 'center' }), 350)}
                onChange={(event) => setQueueSave(event.target.value)} />
            </label>
            <div className="exit-actions">
              <button type="button" onClick={() => setQueueSave(null)}>취소</button>
              <button type="submit" className="exit-confirm" disabled={!queueSave.trim()}>저장</button>
            </div>
          </form>
        )}
      </Sheet>}
    </section>
  );
}

function PlayerButton({ label, disabled, pressed, primary, onClick, children }) {
  return (
    <button type="button" className={`player-control ${primary ? 'player-control-primary' : ''}`} aria-label={label}
      aria-pressed={pressed} disabled={disabled} onClick={onClick}>
      <span aria-hidden="true">{children}</span>
    </button>
  );
}

function PlayerSlider({ label, value, max, step, disabled, format, onCommit }) {
  const [draft, setDraft] = useState(null);
  const timer = useRef(null);
  const displayed = draft ?? value;
  useEffect(() => () => clearTimeout(timer.current), []);

  function update(value) {
    setDraft(value);
    clearTimeout(timer.current);
    timer.current = setTimeout(() => {
      onCommit(value);
      setDraft(null);
    }, 140);
  }

  return <div className="scrubber">
    {draft !== null && <output style={{ left: 'clamp(30px, ' + (displayed / max * 100) + '%, calc(100% - 30px))' }}>{format(displayed)}</output>}
    <input type="range" className="player-slider" aria-label={label} aria-valuetext={format(displayed)}
    style={{ '--progress': `${Math.min(100, (displayed / max) * 100)}%` }} min="0" max={max} step={step}
    value={displayed} disabled={disabled} onChange={(event) => update(Number(event.target.value))} />
  </div>;
}
