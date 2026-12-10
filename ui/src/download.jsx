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
  const track = url.trim() === state.url ? state.track : null;

  useEffect(() => {
    if (active && track && metadata.current && !busy && !state.saved) {
      const top = metadata.current.getBoundingClientRect().top;
      if (top > window.innerHeight * 0.72) metadata.current.scrollIntoView({ block: 'start' });
    }
  }, [track?.revision]);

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
                  placeholder="https://youtu.be/…" value={url} onChange={(event) => setUrl(event.target.value)} disabled={busy} />
              </div>
              <GlassButton size="lg" className="paste-button" icon={<Clipboard aria-hidden="true" />}
                aria-label="링크 붙여넣기" disabled={busy} pull={false} onClick={() => send('paste')} />
            </div>
            <GlassButton type="submit" size="lg" material="tinted" className="primary-button w-full" pull={false}
              icon={<Search aria-hidden="true" />} iconPosition="start" disabled={busy || !url.trim()}>
              영상 정보 조회
            </GlassButton>
          </form>
          {state.busy === 'inspect' && <Status state={state} />}
          {!busy && state.message && !track && <Status state={state} />}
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
                      placeholder={field === 'title' ? '곡명 입력' : '선택 입력'} />
                  </label>
                ))}
              </div>
              {track.notice && !fields.artist.trim() && <p className="field-hint">{track.notice}</p>}
              <GlassButton size="lg" type="submit" material="tinted" className="primary-button w-full" pull={false}
                icon={<Download aria-hidden="true" />} iconPosition="start" disabled={busy || !fields.title.trim()}>
                MP3로 저장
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

