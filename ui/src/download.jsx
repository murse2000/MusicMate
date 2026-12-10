import { useCallback, useEffect, useRef, useState } from 'react';
import { Ban, Bug, Check, ChevronRight, CircleDashed, Clipboard, CloudRain, Download, Flower2, FolderOpen, Leaf, Link2, Music2, Orbit, PartyPopper, Play, Search, Snowflake, Sparkles, Waves } from 'lucide-react';
import { GlassButton } from './vendor/liquid-glass/glass-button';
import { GlassCard } from './vendor/liquid-glass/glass-card';
import { durationText, send } from './music-ui';

const initialState = { url: '', folder: '다운로드 / YoutubeMusicMate', busy: '', progress: -1 };
const heroOptics = { dark: { tintColor: '#281721', borderAlpha: 0.26 }, borderAlpha: 0.26 };
const AA_THEMES = [
  { key: 'auto', label: '자동', c1: '#7d8b93', c2: '#39434c' },
  { key: 'black', label: '딥 블랙', c1: '#3d3d44', c2: '#101013' },
  { key: 'warm', label: '웜 브라운', c1: '#9c8065', c2: '#382a20' },
  { key: 'green', label: '딥 그린', c1: '#719a8d', c2: '#24372f' },
  { key: 'blue', label: '딥 블루', c1: '#3a6bc0', c2: '#0f203f' },
  { key: 'red', label: '딥 레드', c1: '#b8404a', c2: '#331016' },
  { key: 'lavender', label: '라벤더', c1: '#8d7fc0', c2: '#2d2547' },
  { key: 'mustard', label: '머스타드', c1: '#cfa83a', c2: '#3f300b' },
  { key: 'christmas', label: '크리스마스', c1: '#2e6b4f', c2: '#0e2920' },
];
const BG_EFFECTS = [
  { key: 'none', label: '없음', icon: Ban },
  { key: 'snow', label: '눈', icon: Snowflake },
  { key: 'rain', label: '비', icon: CloudRain },
  { key: 'galaxy', label: '은하수', icon: Orbit },
  { key: 'petals', label: '벚꽃잎', icon: Flower2 },
  { key: 'fireflies', label: '반딧불이', icon: Bug },
  { key: 'bubbles', label: '거품', icon: CircleDashed },
  { key: 'aurora', label: '오로라', icon: Waves },
  { key: 'sparkles', label: '반짝이', icon: Sparkles },
  { key: 'leaves', label: '낙엽', icon: Leaf },
  { key: 'confetti', label: '컨페티', icon: PartyPopper },
];

export function useDownload() {
  const [state, setState] = useState(initialState);
  const [url, setUrl] = useState('');
  const [fields, setFields] = useState({ title: '', artist: '', album: '' });
  const [folderOptions, setFolderOptions] = useState(false);
  const linkRevision = useRef(-1);
  const fieldRevision = useRef(-1);
  const metadata = useRef(null);


  const ingest = useCallback((payload) => {
    const next = JSON.parse(payload);
    if (next.urlChange !== linkRevision.current) {
      linkRevision.current = next.urlChange;
      setUrl(next.url);
    }
    if (next.track && next.track.revision !== fieldRevision.current) {
      fieldRevision.current = next.track.revision;
      const { title, artist, album } = next.track;
      setFields({ title, artist, album });
    }
    setState(next);
  }, []);

  return { state, url, setUrl, fields, setFields, folderOptions, setFolderOptions, metadata, ingest };
}

export function DownloadScreen({ download, active }) {
  const { state, url, setUrl, fields, setFields, folderOptions, setFolderOptions, metadata } = download;
  const busy = Boolean(state.busy);
  const track = url.trim() === state.url ? state.track : null;
  const [selected, setSelected] = useState(new Set());
  const [selectionKey, setSelectionKey] = useState('');

  useEffect(() => {
    if (state.playlist) {
      const key = `${state.playlist.title}|${state.playlist.entries.length}|${state.playlist.entries[0]?.id || ''}`;
      if (key !== selectionKey) {
        setSelectionKey(key);
        setSelected(new Set(state.playlist.entries.map((entry) => entry.id)));
      }
    }
  }, [state.playlist, selectionKey]);

  const queueHasCurrent = track && (state.queue || []).some((item) =>
    item.url === track.url && (item.status === 'queued' || item.status === 'running'));

  useEffect(() => {
    if (active && track && metadata.current && !busy && !state.saved) {
      const top = metadata.current.getBoundingClientRect().top;
      if (top > window.innerHeight * 0.72) metadata.current.scrollIntoView({ block: 'start' });
    }
  }, [track?.revision]);

  function focusReveal(event) {
    // 키보드가 열린 뒤 입력 칸이 키보드에 가리지 않도록 화면 중앙으로 올린다.
    const target = event.target;
    setTimeout(() => target.scrollIntoView({ block: 'center' }), 350);
  }

  function inspect(event) {
    event.preventDefault();
    document.activeElement?.blur();
    if (!busy && url.trim()) send('inspect', { url });
  }

  function save(event) {
    event.preventDefault();
    document.activeElement?.blur();
    if (!busy && fields.title.trim()) send('save', { url, ...fields });
  }


  return (
    <div hidden={!active}>
        <section className="hero" aria-labelledby="hero-title">
          <div className="hero-copy">
            <h1 id="hero-title">음원을<br /><span>MP3로 저장</span></h1>
            <p>유튜브 영상 링크를 붙여넣으세요.</p>
          </div>
          <GlassCard tint={0.33} blur={4} optics={heroOptics} className="format-card rounded-full" aria-label="고음질 가변 비트레이트 MP3">
            <Music2 size={15} aria-hidden="true" /><span>MP3 · VBR</span>
          </GlassCard>
        </section>

        <section className="panel link-panel" aria-labelledby="link-heading">
          <form onSubmit={inspect}>
            <label className="section-label" id="link-heading" htmlFor="video-url">영상 링크</label>
            <div className="link-row">
              <div className="link-field">
                <Link2 size={19} aria-hidden="true" />
                <input id="video-url" type="text" inputMode="url" autoComplete="off" spellCheck={false} maxLength={4096}
                  placeholder="https://youtu.be/…" value={url} onChange={(event) => setUrl(event.target.value)} onFocus={focusReveal} disabled={busy} />
              </div>
              <GlassButton size="lg" className="paste-button" icon={<Clipboard aria-hidden="true" />}
                aria-label="링크 붙여넣기" disabled={busy} pull={false} onClick={() => send('paste')} />
            </div>
            <GlassButton type="submit" size="lg" material="tinted" className="primary-button w-full" pull={false}
              icon={<Search aria-hidden="true" />} iconPosition="start" disabled={busy || !url.trim()}>
              영상 정보 조회
            </GlassButton>
          </form>
          {(state.busy === 'inspect' || state.busy === 'inspectPlaylist') && <Status state={state} />}
          {!busy && state.message && !track && !state.playlist && <Status state={state} />}
        </section>

        {track && (
          <section ref={metadata} className="panel track-panel" aria-labelledby="track-heading">
            <div className="track-top">
              <div className="track-art">
                {track.cover ? <img src={track.cover} alt="영상 표지" /> : <Music2 size={25} aria-hidden="true" />}
              </div>
              <div className="track-summary">
                <h2 id="track-heading">곡 정보</h2>
                <p>{track.duration > 0 ? `${durationText(track.duration)} · ` : ''}{track.cover ? '영상 표지 포함' : '영상 표지 없음'}</p>
              </div>
            </div>
            <form onSubmit={save}>
              <div className="details-grid">
                {Object.entries({ title: '곡명', artist: '가수', album: '앨범' }).map(([field, label]) => (
                  <label key={field} className={field === 'title' ? 'detail detail-title' : 'detail'}>
                    {label}
                    <input value={fields[field]} maxLength={500} disabled={busy} required={field === 'title'}
                      onChange={(event) => setFields({ ...fields, [field]: event.target.value })}
                      onFocus={focusReveal}
                      placeholder={field === 'title' ? '곡명 입력' : '선택 입력'} />
                  </label>
                ))}
              </div>
              {track.notice && !fields.artist.trim() && <p className="field-hint">{track.notice}</p>}
              <GlassButton size="lg" type="submit" material="tinted" className="primary-button w-full" pull={false}
                icon={<Download aria-hidden="true" />} iconPosition="start" disabled={busy || !fields.title.trim() || queueHasCurrent}>
                {queueHasCurrent ? '이미 대기열에 있음' : 'MP3로 저장'}
              </GlassButton>
            </form>
            {state.message && <Status state={state} />}
          </section>
        )}

        {state.saved && (
          <section className="panel saved-panel" aria-label="저장 결과" aria-live="polite">
            <span className="folder-icon success-icon"><Check size={20} aria-hidden="true" /></span>
            <div className="saved-text"><h2>저장 완료</h2><p>{state.saved.name}</p><small>{state.saved.summary}</small></div>
            <GlassButton className="play-button" size="lg" icon={<Play aria-hidden="true" />} pull={false}
              aria-label="저장한 MP3 열기" onClick={() => send('open')} />
          </section>
        )}

        {state.playlist && (
          <section className="panel playlist-panel" aria-labelledby="playlist-heading">
            <div className="playlist-head">
              <div>
                <h2 id="playlist-heading">{state.playlist.title}</h2>
                <p>재생목록 · {state.playlist.entries.length}곡</p>
              </div>
              <button type="button" className="text-button" onClick={() => send('clearPlaylist')}>닫기</button>
            </div>
            <div className="playlist-actions">
              <button type="button" className="text-button"
                onClick={() => setSelected(selected.size === state.playlist.entries.length
                  ? new Set() : new Set(state.playlist.entries.map((entry) => entry.id)))}>
                {selected.size === state.playlist.entries.length ? '전체 해제' : '전체 선택'}
              </button>
            </div>
            <div className="entry-list">
              {state.playlist.entries.map((entry) => (
                <label key={entry.id} className="entry-row">
                  <input type="checkbox" checked={selected.has(entry.id)}
                    onChange={() => {
                      const next = new Set(selected);
                      if (next.has(entry.id)) next.delete(entry.id); else next.add(entry.id);
                      setSelected(next);
                    }} />
                  <span className="entry-text">
                    <span className="entry-title">{entry.title}</span>
                    <span className="entry-meta">{entry.artist}{entry.duration > 0 ? ` · ${durationText(entry.duration)}` : ''}</span>
                  </span>
                </label>
              ))}
            </div>
            <GlassButton size="lg" material="tinted" className="primary-button w-full" pull={false}
              icon={<Download aria-hidden="true" />} iconPosition="start" disabled={!selected.size}
              onClick={() => send('enqueuePlaylist', { ids: [...selected] })}>
              선택한 곡 다운로드 ({selected.size})
            </GlassButton>
            {state.message && <Status state={state} />}
          </section>
        )}

        {state.queue && state.queue.length > 0 && (
          <section className="panel queue-panel" aria-labelledby="queue-heading">
            <div className="playlist-head">
              <h2 id="queue-heading">다운로드 대기열</h2>
              <span className="queue-actions">
                {state.queue.some((item) => item.status === 'queued' || item.status === 'running') && (
                  <button type="button" className="text-button" onClick={() => send('cancelAllDownloads')}>전체 취소</button>
                )}
                {!state.queue.some((item) => item.status === 'queued' || item.status === 'running') && (
                  <button type="button" className="text-button" onClick={() => send('clearQueue')}>완료 목록 지우기</button>
                )}
              </span>
            </div>
            <div className="entry-list">
              {state.queue.map((item) => (
                <div key={item.id} className="entry-row queue-row">
                  <span className="entry-text">
                    <span className="entry-title">{item.title}</span>
                    <span className="entry-meta">
                      {item.status === 'queued' && '대기 중'}
                      {item.status === 'running' && (item.percent >= 0 ? `${item.message || '다운로드 중'} ${item.percent}%` : (item.message || '다운로드 중'))}
                      {item.status === 'done' && '완료'}
                      {item.status === 'failed' && (item.message || '실패')}
                      {item.status === 'skipped' && (item.message || '이미 있는 곡')}
                      {item.status === 'cancelled' && '취소됨'}
                    </span>
                    {item.status === 'running' && item.percent >= 0 && (
                      <progress aria-label="곡 다운로드 진행률" max={100} value={item.percent} />
                    )}
                  </span>
                  {(item.status === 'queued' || item.status === 'running') && (
                    <button type="button" className="text-button" onClick={() => send('cancelDownload', { id: item.id })}>취소</button>
                  )}
                </div>
              ))}
            </div>
          </section>
        )}

        <section className="panel theme-panel" aria-labelledby="theme-heading">
          <h2 id="theme-heading" className="section-label">차량 화면 배경색</h2>
          <p className="theme-hint">Android Auto 재생 화면의 아트워크 배경에 적용됩니다. 크리스마스 테마는 전구 장식이 함께 표시됩니다.</p>
          <div className="theme-swatches">
            {AA_THEMES.map((theme) => (
              <button key={theme.key} type="button"
                className={`swatch ${state.aaTheme === theme.key ? 'selected' : ''}`}
                aria-label={theme.label} aria-pressed={state.aaTheme === theme.key}
                onClick={() => send('setAaTheme', { theme: theme.key })}>
                <span className="swatch-dot" style={{ background: `linear-gradient(150deg, ${theme.c1}, ${theme.c2})` }} />
                <span>{theme.label}</span>
              </button>
            ))}
          </div>
          <h3 className="theme-sub">배경 효과</h3>
          <p className="theme-hint">휴대전화 화면 배경과 차량 아트워크에 적용됩니다.</p>
          <div className="effect-chips">
            {BG_EFFECTS.map((fx) => {
              const Icon = fx.icon;
              return (
                <button key={fx.key} type="button"
                  className={`effect-chip ${state.bgEffect === fx.key ? 'selected' : ''}`}
                  aria-pressed={state.bgEffect === fx.key}
                  onClick={() => send('setBgEffect', { effect: fx.key })}>
                  <Icon size={14} aria-hidden="true" /> {fx.label}
                </button>
              );
            })}
          </div>
        </section>

        <section className="folder-section" aria-label="저장 폴더">
          <button type="button" className="panel folder-button" disabled={busy}
            aria-expanded={state.customFolder ? folderOptions : undefined}
            onClick={() => state.customFolder ? setFolderOptions(!folderOptions) : send('folder')}>
            <span className="folder-icon"><FolderOpen size={19} aria-hidden="true" /></span>
            <span className="folder-text"><strong>저장 폴더</strong><span>{state.folder}</span></span>
            <ChevronRight size={18} className="folder-arrow" aria-hidden="true" />
          </button>
          {state.customFolder && folderOptions && (
            <div className="folder-options">
              <GlassButton size="lg" pull={false} disabled={busy} onClick={() => { setFolderOptions(false); send('folder'); }}>폴더 변경</GlassButton>
              <GlassButton size="lg" pull={false} disabled={busy} onClick={() => { setFolderOptions(false); send('defaultFolder'); }}>기본 폴더로</GlassButton>
            </div>
          )}
        </section>
        <footer><span className="footer-mark" /><span>YouTube · YouTube Music</span></footer>
    </div>
  );
}

function Status({ state }) {
  const determinate = state.progress >= 0;
  return (
    <div className={`status ${state.tone === 'error' ? 'status-error' : ''}`} role={state.tone === 'error' ? 'alert' : 'status'}>
      <div className="status-text"><span>{state.message}</span>{state.busy && determinate && <span>{state.progress}%</span>}</div>
      {state.busy && <>
        <progress aria-label="작업 진행률" max={100} value={determinate ? state.progress : undefined} />
        <button type="button" onClick={() => send('cancel')} disabled={state.canceling}>작업 취소</button>
      </>}
    </div>
  );
}

