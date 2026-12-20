import { useCallback, useEffect, useRef, useState } from 'react';
import { Check, ChevronRight, Clipboard, Download, FolderOpen, Link2, Music2, Play, Search } from 'lucide-react';
import { GlassButton } from './vendor/liquid-glass/glass-button';
import { GlassCard } from './vendor/liquid-glass/glass-card';
import { durationText, send } from './music-ui';

const initialState = { url: '', folder: '다운로드 / YoutubeMusicMate', busy: '', progress: -1 };
const heroOptics = { dark: { tintColor: '#281721', borderAlpha: 0.26 }, borderAlpha: 0.26 };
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
  const queueItems = state.queue || [];
  const pendingQueue = queueItems.filter((item) => item.status === 'queued');
  const hasActiveDownloads = queueItems.some((item) => item.status === 'queued' || item.status === 'running');
  const qualityLabel = ({ vbr: 'VBR', 320: '320 kbps', 192: '192 kbps', 128: '128 kbps' })[state.downloadQuality] || 'VBR';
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
          <GlassCard tint={0.33} blur={4} optics={heroOptics} className="format-card rounded-full" aria-label="다운로드 음질과 음량 정규화 설정">
            <Music2 size={15} aria-hidden="true" /><span>{`MP3 · ${qualityLabel}${state.normalizeVolume === false ? '' : ' · 음량 정규화'}${state.wifiOnlyDownloads ? ' · Wi-Fi 전용' : ''}`}</span>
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

        {queueItems.length > 0 && (
          <section className="panel queue-panel" aria-labelledby="queue-heading">
            <div className="playlist-head">
              <h2 id="queue-heading">다운로드 대기열</h2>
              <span className="queue-actions">
                {hasActiveDownloads && (
                  <button type="button" className="text-button"
                    onClick={() => send(state.downloadPaused ? 'resumeDownloads' : 'pauseDownloads')}>
                    {state.downloadPaused ? '계속' : '일시정지'}
                  </button>
                )}
                {hasActiveDownloads && (
                  <button type="button" className="text-button" onClick={() => send('cancelAllDownloads')}>전체 취소</button>
                )}
                {!hasActiveDownloads && (
                  <button type="button" className="text-button" onClick={() => send('clearQueue')}>완료 목록 지우기</button>
                )}
              </span>
            </div>
            {state.downloadBlocked === 'wifi' && (
              <p className="queue-notice" role="status">Wi-Fi에 연결되면 자동으로 다운로드를 시작합니다.</p>
            )}
            {state.downloadPaused && hasActiveDownloads && (
              <p className="queue-notice" role="status">다운로드가 일시정지되었습니다. 현재 곡이 끝나면 멈춥니다.</p>
            )}
            <div className="entry-list">
              {queueItems.map((item) => {
                const pendingIndex = pendingQueue.findIndex((queued) => queued.id === item.id);
                return (
                <div key={item.id} className="entry-row queue-row">
                  <span className="entry-text">
                    <span className="entry-title">{item.title}</span>
                    <span className="entry-meta">
                      {item.status === 'queued' && (state.downloadBlocked === 'wifi' ? 'Wi-Fi 연결 대기 중'
                        : state.downloadPaused ? '일시정지됨' : '대기 중')}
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
                  {item.status === 'queued' && pendingIndex >= 0 && (
                    <>
                      <button type="button" className="queue-order-btn" aria-label={`${item.title} 위로 이동`}
                        disabled={pendingIndex === 0} onClick={() => send('moveDownload', { id: item.id, direction: -1 })}>↑</button>
                      <button type="button" className="queue-order-btn" aria-label={`${item.title} 아래로 이동`}
                        disabled={pendingIndex === pendingQueue.length - 1}
                        onClick={() => send('moveDownload', { id: item.id, direction: 1 })}>↓</button>
                    </>
                  )}
                  {item.status === 'failed' && (
                    <button type="button" className="text-button" onClick={() => send('retryDownload', { id: item.id })}>다시 시도</button>
                  )}
                  {(item.status === 'queued' || item.status === 'running') && (
                    <button type="button" className="text-button" onClick={() => send('cancelDownload', { id: item.id })}>취소</button>
                  )}
                </div>
                );
              })}
            </div>
          </section>
        )}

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

