import { useBack, usePagePosition, useViewState, rememberPage } from './navigation';
import {Appearance} from './listening';
import { VoicePanel } from './voice';
import { StudioPanel } from "./studio";
import { useEffect, useState } from 'react';
import {
  ArrowLeft, Car, ChartColumn, ChevronRight, Download, Info, Palette, Search, Watch, X, Ban, Bug, Check, CircleDashed, Clock, Cloud, CloudRain, Flower2, FolderInput, HardDrive, Heart, Image as ImageIcon,
  Leaf, Moon, Orbit, PartyPopper, Pause, RefreshCw, SkipBack, SkipForward, SlidersHorizontal, Snowflake, Sparkles,
  Trash2, Volume2, Waves, Wifi,
} from 'lucide-react';
import { send } from './music-ui';

const AA_THEMES = [
  { key: 'auto', label: '자동', c1: '#CC447E', c2: '#451A67' },
  { key: 'black', label: '딥 블랙', c1: '#323344', c2: '#07080D' },
  { key: 'warm', label: '웜 브라운', c1: '#CB743E', c2: '#582930' },
  { key: 'green', label: '딥 그린', c1: '#139F83', c2: '#053D44' },
  { key: 'blue', label: '딥 블루', c1: '#2378EF', c2: '#10267F' },
  { key: 'red', label: '딥 레드', c1: '#EF394F', c2: '#7E0A36' },
  { key: 'lavender', label: '라벤더', c1: '#9772ED', c2: '#512893' },
  { key: 'mustard', label: '머스타드', c1: '#E9A618', c2: '#874311' },
  { key: 'christmas', label: '크리스마스', c1: '#148454', c2: '#063829' },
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
const QUALITIES = [
  { key: 'vbr', label: '최고 음질 (VBR)' },
  { key: '320', label: '320 kbps' },
  { key: '192', label: '192 kbps' },
  { key: '128', label: '128 kbps' },
];

function formatListen(ms) {
  if (!ms || ms <= 0) return '0분';
  const minutes = Math.floor(ms / 60000);
  if (ms < 1000) return '1초 미만';
  const seconds = Math.floor(ms / 1000) % 60;
  if (!minutes) return seconds + '초';
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return hours > 0 ? `${hours}시간 ${rest}분` : `${rest}분 ${seconds}초`;
}

function CarPreview({ state, theme, song }) {
  const art = song && `/car-art/${song.id}.jpg?theme=${theme.key}&fx=${state.bgEffect || 'none'}`;
  return (
    <div className="car-preview" aria-label="Android Auto 테마 미리보기"
      style={{ background: `linear-gradient(135deg, ${theme.c1}, ${theme.c2})` }}>
      {art && theme.key === 'auto' && <img className="car-ambient" src={art} alt="" />}
      <div className="car-meta">
        <small>Android Auto · 미리보기</small>
        <strong>{song?.title || 'MusicMate'}</strong>
        <span>{song?.artist || song?.album || theme.label}</span>
        <div className="car-progress" aria-hidden="true" />
        <div className="car-controls" aria-hidden="true">
          <Pause fill="currentColor" /><SkipBack fill="currentColor" /><SkipForward fill="currentColor" /><Heart />
        </div>
      </div>
      {art ? <img className="car-cover" src={art} alt="" /> : <div className="car-disc" />}
    </div>
  );
}

function CleanupPanel({ cleanup }) {
  const [confirmDedupe, setConfirmDedupe] = useState(false);
  const scanning = Boolean(cleanup.scanning);
  const scanned = Boolean(cleanup.scanned);
  const missing = cleanup.missing || [];
  const untracked = cleanup.untracked || [];
  const dupGroups = cleanup.duplicateGroups || [];
  const dupRemove = dupGroups.reduce((sum, group) => sum + (group.remove?.length || 0), 0);
  const nothing = scanned && missing.length === 0 && untracked.length === 0 && dupGroups.length === 0;
  return (
    <section className="panel cleanup-panel" aria-labelledby="cleanup-heading">
      <h2 id="cleanup-heading" className="section-label">라이브러리 정리</h2>
      <p className="theme-hint">사라진 파일, 목록에 없는 MP3 파일, 중복 곡을 검사합니다.</p>
      <button type="button" className="text-button cleanup-scan" disabled={scanning}
        onClick={() => { setConfirmDedupe(false); send('scanCleanup'); }}>
        <RefreshCw size={15} aria-hidden="true" /> {scanning ? '검사 중…' : scanned ? '다시 검사' : '라이브러리 검사'}
      </button>
      {nothing && <p className="cleanup-ok">정리할 항목이 없습니다.</p>}
      {missing.length > 0 && (
        <div className="cleanup-group">
          <strong>사라진 파일 {missing.length}곡</strong>
          <ul>{missing.slice(0, 5).map((item) => <li key={item.id}>{item.title}</li>)}</ul>
          {missing.length > 5 && <small>외 {missing.length - 5}곡</small>}
          <button type="button" className="text-button" onClick={() => send('cleanupRemoveMissing')}>
            <Trash2 size={15} aria-hidden="true" /> 목록에서 제거
          </button>
        </div>
      )}
      {untracked.length > 0 && (
        <div className="cleanup-group">
          <strong>목록에 없는 파일 {untracked.length}곡</strong>
          <ul>{untracked.slice(0, 5).map((item) => <li key={item.uri}>{item.name}</li>)}</ul>
          {untracked.length > 5 && <small>외 {untracked.length - 5}곡</small>}
          <button type="button" className="text-button" onClick={() => send('cleanupImportUntracked')}>
            라이브러리에 추가
          </button>
        </div>
      )}
      {dupGroups.length > 0 && (
        <div className="cleanup-group">
          <strong>중복 곡 {dupRemove}곡 · {dupGroups.length}쌍</strong>
          <ul>{dupGroups.slice(0, 5).map((group) => (
            <li key={group.keep.id}>{group.keep.title}{group.keep.artist ? ` · ${group.keep.artist}` : ''}</li>
          ))}</ul>
          {dupGroups.length > 5 && <small>외 {dupGroups.length - 5}쌍</small>}
          {confirmDedupe ? (
            <div className="cleanup-confirm">
              <span>중복 파일 {dupRemove}곡을 삭제하고 목록에서 정리할까요?</span>
              <div className="cleanup-confirm-actions">
                <button type="button" className="text-button" onClick={() => setConfirmDedupe(false)}>취소</button>
                <button type="button" className="text-button danger"
                  onClick={() => { setConfirmDedupe(false); send('cleanupDedupe'); }}>삭제하고 정리</button>
              </div>
            </div>
          ) : (
            <button type="button" className="text-button" onClick={() => setConfirmDedupe(true)}>
              <Trash2 size={15} aria-hidden="true" /> 중복 정리
            </button>
          )}
        </div>
      )}
    </section>
  );
}

function ReportPanel({ report }) {
  const months = report && report.months ? report.months : [];
  return (
    <section className="panel report-panel" aria-labelledby="report-heading">
      <h2 id="report-heading" className="section-label">청취 리포트</h2>
      <p className="theme-hint">실제로 재생한 시간을 합산합니다. 30초 또는 곡 길이의 절반 중 먼저 도달한 시점에 1회로 셉니다.</p>
      {months.length === 0 ? (
        <p className="theme-hint">아직 기록이 없습니다. 음악을 재생하면 월별 재생 시간과 최다 곡·가수가 여기에 쌓입니다.</p>
      ) : (
        <div className="report-list">
          {months.slice(0, 6).map((month) => (
            <article key={month.month} className="report-month">
              <header><strong>{month.label}</strong><span>{month.plays}회 · {formatListen(month.totalMs)}</span></header>
              {month.topSongs?.length > 0 && (
                <div className="report-block">
                  <small>최다 재생 곡</small>
                  <ol>{month.topSongs.map((item, index) => (
                    <li key={index}><span>{item.title}<em>{item.artist || '가수 미상'}</em></span><b>{item.plays}회</b></li>
                  ))}</ol>
                </div>
              )}
              {month.topArtists?.length > 0 && (
                <div className="report-block">
                  <small>최다 재생 가수</small>
                  <ol>{month.topArtists.map((item, index) => (
                    <li key={index}><span>{item.name}</span><b>{item.plays}회</b></li>
                  ))}</ol>
                </div>
              )}
            </article>
          ))}
        </div>
      )}
      <p className="theme-hint">이 버전 이후 재생한 기록부터 집계됩니다.</p>
    </section>
  );
}

const SLEEP_OPTIONS = [10, 20, 30, 60];

function formatBytes(bytes) {
  const value = Number(bytes) || 0;
  if (value <= 0) return '0 MB';
  if (value >= 1024 * 1024 * 1024) return `${(value / (1024 * 1024 * 1024)).toFixed(value >= 10 * 1024 * 1024 * 1024 ? 0 : 1)} GB`;
  if (value >= 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(value >= 100 * 1024 * 1024 ? 0 : 1)} MB`;
  return `${Math.max(1, Math.round(value / 1024))} KB`;
}

function formatCountdown(ms) {
  const total = Math.max(0, Math.ceil(ms / 1000));
  const minutes = Math.floor(total / 60);
  const seconds = total % 60;
  return `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
}

function SleepTimerPanel({ sleepTimer }) {
  const sleep = sleepTimer && typeof sleepTimer === 'object' ? sleepTimer : {};
  const endsAt = Number(sleep.endsAt) || 0;
  const stopAfterSong = Boolean(sleep.stopAfterSong && sleep.active);
  const active = Boolean(sleep.active) && endsAt > 0 && !stopAfterSong;
  const [now, setNow] = useState(() => Date.now());
  const [custom, setCustom] = useState('');
  useEffect(() => {
    if (!active) return undefined;
    setNow(Date.now());
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [active, endsAt]);
  const remaining = active ? Math.max(0, endsAt - now) : 0;
  const activeAny = active || stopAfterSong;
  function applyCustom() {
    const minutes = Math.max(1, Math.min(240, Math.round(Number(custom) || 0)));
    if (!minutes) return;
    send('setSleepTimer', { minutes });
    setCustom('');
  }
  return (
    <section className="panel sleep-panel" aria-labelledby="sleep-heading">
      <h2 id="sleep-heading" className="section-label"><Moon size={15} aria-hidden="true" /> 취침 타이머</h2>
      <p className="theme-hint">설정한 시간이 지나면 마지막 15초 동안 볼륨을 서서히 줄이고 재생을 멈춥니다. “이 곡이 끝나면”은 현재 곡이 끝난 뒤 정지합니다.</p>
      {active && (
        <div className="sleep-status" role="timer" aria-live="off">
          <Clock size={16} aria-hidden="true" />
          <strong>{formatCountdown(remaining)}</strong>
          <span>뒤 재생 정지</span>
        </div>
      )}
      {stopAfterSong && (
        <div className="sleep-status" role="status">
          <Clock size={16} aria-hidden="true" />
          <strong className="sleep-end-song">이 곡이 끝나면 정지</strong>
        </div>
      )}
      <div className="effect-chips">
        {SLEEP_OPTIONS.map((minutes) => {
          const selected = active && sleep.minutes === minutes;
          return (
            <button key={minutes} type="button" className={`effect-chip ${selected ? 'selected' : ''}`}
              aria-pressed={selected} onClick={() => send('setSleepTimer', { minutes })}>
              {minutes}분
            </button>
          );
        })}
        <button type="button" className={`effect-chip ${stopAfterSong ? 'selected' : ''}`}
          aria-pressed={stopAfterSong} onClick={() => send('setSleepTimer', { stopAfterSong: true })}>
          이 곡 끝나면
        </button>
        {activeAny && <button type="button" className="effect-chip danger-chip"
          onClick={() => send('setSleepTimer', { minutes: 0 })}>타이머 끄기</button>}
      </div>
      <div className="sleep-custom">
        <input type="number" min="1" max="240" inputMode="numeric" value={custom} placeholder="직접 입력"
          aria-label="취침 타이머 직접 입력(분)"
          onChange={(event) => setCustom(event.target.value)} />
        <span>분</span>
        <button type="button" className="text-button" disabled={!custom.trim() || Number(custom) <= 0}
          onClick={applyCustom}>적용</button>
      </div>
    </section>
  );
}

function EqualizerPanel({ value }) {
  const PRESETS = [
    ['flat', '플랫'], ['bass', '저음 강조'], ['vocal', '보컬'], ['rock', '록'], ['custom', '사용자'],
  ];
  return (
    <section className="panel equalizer-panel" aria-labelledby="equalizer-heading">
      <h2 id="equalizer-heading" className="section-label"><SlidersHorizontal size={15} aria-hidden="true" /> 이퀄라이저</h2>
      <p className="theme-hint">차량 스피커에 맞춰 저음·보컬·록 프리셋을 적용합니다. 기기와 오디오 출력 경로에 따라 지원 여부와 효과가 달라질 수 있습니다.</p>
      <div className="effect-chips">
        {PRESETS.map(([key, label]) => (
          <button key={key} type="button" className={`effect-chip ${value === key ? 'selected' : ''}`}
            aria-pressed={value === key} onClick={() => send('setEqualizerPreset', { value: key })}>{label}</button>
        ))}
      </div>
    </section>
  );
}

function CloudBackupPanel({ state }) {
  const [url, setUrl] = useState(state.webdavUrl || '');
  const [user, setUser] = useState(state.webdavUser || '');
  const [password, setPassword] = useState('');
  const [enabled, setEnabled] = useState(Boolean(state.cloudBackupEnabled));
  useEffect(() => {
    setUrl(state.webdavUrl || '');
    setUser(state.webdavUser || '');
    setEnabled(Boolean(state.cloudBackupEnabled));
  }, [state.webdavUrl, state.webdavUser, state.cloudBackupEnabled]);
  const last = state.lastCloudBackupAt > 0
    ? `${new Date(state.lastCloudBackupAt).toLocaleString('ko-KR')} · ${state.lastCloudBackupStatus || ''}`
    : '아직 없음';
  function save(event) {
    event.preventDefault();
    send('saveCloudBackup', { url, user, password, enabled });
    setPassword('');
  }
  return (
    <section className="panel cloud-panel" aria-labelledby="cloud-heading">
      <h2 id="cloud-heading" className="section-label"><Cloud size={15} aria-hidden="true" /> 클라우드 백업 (WebDAV)</h2>
      <p className="theme-hint">자동 백업이 만들어질 때마다 WebDAV 서버에도 최신 JSON을 올립니다. 주소가 /로 끝나면 <strong>musicmate-latest.json</strong>으로 저장됩니다.</p>
      <form className="settings-form" onSubmit={save}>
        <label className="settings-field">WebDAV 주소
          <input value={url} inputMode="url" placeholder="https://dav.example.com/remote.php/dav/files/me/MusicMate/"
            onChange={(event) => setUrl(event.target.value)} />
        </label>
        <div className="settings-field-row">
          <label className="settings-field">사용자 이름
            <input value={user} autoComplete="username" onChange={(event) => setUser(event.target.value)} />
          </label>
          <label className="settings-field">비밀번호
            <input type="password" value={password} autoComplete="new-password"
              placeholder={state.hasWebdavPassword ? '저장됨 · 변경할 때만 입력' : '비밀번호'}
              onChange={(event) => setPassword(event.target.value)} />
          </label>
        </div>
        <div className="effect-chips">
          <button type="button" className={`effect-chip ${enabled ? 'selected' : ''}`}
            aria-pressed={enabled} onClick={() => setEnabled(!enabled)}>
            자동 업로드 {enabled ? '켜짐' : '꺼짐'}
          </button>
        </div>
        <button type="submit" className="text-button backup-now" disabled={enabled && !url.trim()}>클라우드 설정 저장</button>
      </form>
      <p className="theme-hint">마지막 클라우드 백업: {last}</p>
      <p className="theme-hint">비밀번호는 Android Keystore로 암호화해 기기에 저장합니다. “지금 백업”을 누르면 로컬 백업과 함께 업로드됩니다.</p>
    </section>
  );
}

function CoverFillPanel({ coverFill }) {
  const data = coverFill && typeof coverFill === 'object' ? coverFill : {};
  const running = Boolean(data.running);
  return (
    <section className="panel cover-panel" aria-labelledby="cover-fill-heading">
      <h2 id="cover-fill-heading" className="section-label"><ImageIcon size={15} aria-hidden="true" /> 앨범아트 일괄 보완</h2>
      <p className="theme-hint">앨범아트가 없는 곡의 표지를 iTunes Search API에서 찾아 MP3에 넣습니다. 재생 중인 곡은 건너뜁니다.</p>
      {running ? (
        <div className="bulk-lyrics">
          <progress aria-label="앨범아트 보완 진행률" max={data.total || 1} value={data.done} />
          <span>{data.done}/{data.total || '?'}곡 확인 중… · {data.applied || 0}곡 추가</span>
          <button type="button" className="text-button" onClick={() => send('cancelCoverFill')}>중지</button>
        </div>
      ) : (
        <div className="effect-chips">
          <button type="button" className="effect-chip" onClick={() => send('fillMissingCovers')}>
            누락된 앨범아트 찾기
          </button>
        </div>
      )}
      {!running && data.total > 0 && (
        <p className="theme-hint">마지막 결과: {data.done || 0}/{data.total || 0}곡 확인 · {data.applied || 0}곡 추가{(data.failed || 0) > 0 ? ` · ${data.failed}곡 실패` : ''}</p>
      )}
    </section>
  );
}

function FolderMigrationPanel({ state }) {
  const migration = state.migration && typeof state.migration === 'object' ? state.migration : {};
  const running = Boolean(migration.running);
  return (
    <section className="panel migration-panel" aria-labelledby="migration-heading">
      <h2 id="migration-heading" className="section-label"><FolderInput size={15} aria-hidden="true" /> 저장 폴더 이전</h2>
      <p className="theme-hint">현재 저장 폴더: <strong>{state.folder}</strong></p>
      <p className="theme-hint">라이브러리의 MP3를 새 폴더로 복사한 뒤 기존 파일을 정리하고 목록 경로를 갱신합니다. 재생 중인 곡은 건너뜁니다.</p>
      {running ? (
        <div className="bulk-lyrics">
          <progress aria-label="폴더 이전 진행률" max={migration.total || 1} value={migration.done} />
          <span>{migration.done}/{migration.total}곡 · {migration.message || '이동 중…'}</span>
          <button type="button" className="text-button" onClick={() => send('cancelMigration')}>중지</button>
        </div>
      ) : (
        <div className="effect-chips">
          <button type="button" className="effect-chip" onClick={() => send('migrateFolder')}>새 폴더 선택해서 이전</button>
          <button type="button" className="effect-chip" onClick={() => send('migrateDefaultFolder')}>기본 폴더로 이전</button>
        </div>
      )}
      {!running && migration.message && (
        <p className="theme-hint">마지막 이전: {migration.applied || 0}곡 이동{(migration.skipped || 0) > 0 ? ` · ${migration.skipped}곡 제외` : ''}{(migration.failed || 0) > 0 ? ` · ${migration.failed}곡 실패` : ''}</p>
      )}
    </section>
  );
}

function fitCanvasText(ctx, text, maxWidth) {
  let value = String(text || '');
  if (ctx.measureText(value).width <= maxWidth) return value;
  while (value.length > 1 && ctx.measureText(`${value}…`).width > maxWidth) value = value.slice(0, -1);
  return `${value}…`;
}

function buildYearCard(report) {
  const year = report?.year && typeof report.year === 'object' ? report.year : {};
  const canvas = document.createElement('canvas');
  canvas.width = 720;
  canvas.height = 960;
  const ctx = canvas.getContext('2d');
  const gradient = ctx.createLinearGradient(0, 0, 720, 960);
  gradient.addColorStop(0, '#42243d');
  gradient.addColorStop(0.55, '#201526');
  gradient.addColorStop(1, '#0f0b13');
  ctx.fillStyle = gradient;
  ctx.fillRect(0, 0, 720, 960);
  ctx.fillStyle = 'rgba(255,156,186,0.16)';
  ctx.beginPath(); ctx.arc(650, 70, 230, 0, Math.PI * 2); ctx.fill();
  ctx.fillStyle = 'rgba(192,132,252,0.12)';
  ctx.beginPath(); ctx.arc(40, 890, 210, 0, Math.PI * 2); ctx.fill();
  ctx.textBaseline = 'alphabetic';
  ctx.fillStyle = '#ffb3cc';
  ctx.font = 'bold 22px system-ui, sans-serif';
  ctx.fillText('YoutubeMusicMate', 48, 76);
  ctx.fillStyle = '#ffffff';
  ctx.font = 'bold 54px system-ui, sans-serif';
  ctx.fillText(`${year.year || new Date().getFullYear()} 음악 결산`, 48, 150);
  const stats = [
    ['재생 횟수', `${year.plays || 0}회`],
    ['감상 시간', formatListen(year.totalMs || 0)],
    ['활동한 달', `${year.months || 0}개월`],
  ];
  stats.forEach(([label, value], index) => {
    const x = 48 + index * 212;
    ctx.fillStyle = 'rgba(255,255,255,0.08)';
    ctx.fillRect(x, 190, 196, 112);
    ctx.fillStyle = '#d6bdd0';
    ctx.font = '18px system-ui, sans-serif';
    ctx.fillText(label, x + 18, 226);
    ctx.fillStyle = '#ffffff';
    ctx.font = 'bold 29px system-ui, sans-serif';
    ctx.fillText(fitCanvasText(ctx, value, 162), x + 18, 276);
  });
  ctx.fillStyle = '#ffc4d8';
  ctx.font = 'bold 24px system-ui, sans-serif';
  ctx.fillText('자주 들은 곡', 48, 368);
  const songs = Array.isArray(year.topSongs) ? year.topSongs.slice(0, 4) : [];
  songs.forEach((item, index) => {
    const y = 412 + index * 52;
    ctx.fillStyle = '#ff9cba';
    ctx.font = 'bold 20px system-ui, sans-serif';
    ctx.fillText(`${index + 1}`, 48, y);
    ctx.fillStyle = '#ffffff';
    ctx.font = 'bold 22px system-ui, sans-serif';
    ctx.fillText(fitCanvasText(ctx, item.title, 430), 86, y);
    ctx.fillStyle = '#c7b6c4';
    ctx.font = '17px system-ui, sans-serif';
    ctx.fillText(fitCanvasText(ctx, `${item.artist || '가수 미상'} · ${item.plays || 0}회`, 190), 500, y);
  });
  if (!songs.length) {
    ctx.fillStyle = '#c7b6c4';
    ctx.font = '20px system-ui, sans-serif';
    ctx.fillText('아직 재생 기록이 없습니다.', 48, 412);
  }
  ctx.fillStyle = '#ffc4d8';
  ctx.font = 'bold 24px system-ui, sans-serif';
  ctx.fillText('함께 들은 가수', 48, 658);
  const artists = Array.isArray(year.topArtists) ? year.topArtists.slice(0, 3) : [];
  artists.forEach((item, index) => {
    const y = 700 + index * 44;
    ctx.fillStyle = '#ff9cba';
    ctx.font = 'bold 19px system-ui, sans-serif';
    ctx.fillText(`${index + 1}`, 48, y);
    ctx.fillStyle = '#ffffff';
    ctx.font = 'bold 21px system-ui, sans-serif';
    ctx.fillText(fitCanvasText(ctx, item.name, 390), 84, y);
    ctx.fillStyle = '#c7b6c4';
    ctx.font = '17px system-ui, sans-serif';
    ctx.fillText(`${item.plays || 0}회`, 520, y);
  });
  if (!artists.length) {
    ctx.fillStyle = '#c7b6c4';
    ctx.font = '19px system-ui, sans-serif';
    ctx.fillText('아직 가수 기록이 없습니다.', 48, 700);
  }
  ctx.fillStyle = '#9c879d';
  ctx.font = '16px system-ui, sans-serif';
  ctx.fillText('MusicMate · 나의 음악 기록', 48, 928);
  return canvas.toDataURL('image/jpeg', 0.86);
}

function YearSummaryPanel({ report }) {
  const year = report?.year && typeof report.year === 'object' ? report.year : null;
  const [failed, setFailed] = useState(false);
  function share() {
    try {
      const dataUrl = buildYearCard(report);
      const caption = `${year?.year || new Date().getFullYear()}년 MusicMate 결산 · ${year?.plays || 0}회 재생 · ${formatListen(year?.totalMs || 0)}`;
      send('shareYearCard', { dataUrl, text: caption, year: year?.year || new Date().getFullYear() });
      setFailed(false);
    } catch (error) {
      setFailed(true);
    }
  }
  return (
    <section className="panel year-panel" aria-labelledby="year-heading">
      <h2 id="year-heading" className="section-label">연말 결산 카드</h2>
      {year ? (
        <>
          <div className="year-stats">
            <div><small>재생 횟수</small><strong>{year.plays || 0}회</strong></div>
            <div><small>감상 시간</small><strong>{formatListen(year.totalMs || 0)}</strong></div>
            <div><small>활동한 달</small><strong>{year.months || 0}개월</strong></div>
          </div>
          {year.topSongs?.length > 0 && (
            <div className="report-block">
              <small>{year.year}년 최다 재생 곡</small>
              <ol>{year.topSongs.slice(0, 5).map((item, index) => (
                <li key={index}><span>{item.title}<em>{item.artist || '가수 미상'}</em></span><b>{item.plays}회</b></li>
              ))}</ol>
            </div>
          )}
          {failed && <p className="theme-hint">공유 카드를 만들지 못했습니다. 다시 시도해 주세요.</p>}
          <button type="button" className="text-button backup-now" onClick={share}>공유 카드 만들기 · 저장/공유</button>
          <p className="theme-hint">720×960 JPEG 카드를 만들어 공유 화면을 열고 Downloads/YoutubeMusicMate에도 저장합니다.</p>
        </>
      ) : <p className="theme-hint">청취 리포트를 불러오면 올해 결산 카드를 만들 수 있습니다.</p>}
    </section>
  );
}

function StoragePanel({ storage, scanning, busy }) {
  const data = storage && typeof storage === 'object' ? storage : {};
  const scanned = Boolean(data.scanned);
  const working = Boolean(scanning);
  const [confirmShrink, setConfirmShrink] = useState(false);
  useEffect(() => { if (working) setConfirmShrink(false); }, [working]);
  const buckets = Array.isArray(data.buckets) ? data.buckets : [];
  const large = Array.isArray(data.large) ? data.large : [];
  const totalBytes = data.totalBytes || 0;
  const highCount = data.highCount || 0;
  const highBytes = data.highBytes || 0;
  return (
    <section className="panel storage-panel" aria-labelledby="storage-heading">
      <h2 id="storage-heading" className="section-label">저장공간 관리</h2>
      <p className="theme-hint">곡 파일의 용량과 추정 음질 분포를 분석하고, 고비트레이트 곡을 128 kbps로 줄일 수 있습니다.</p>
      <button type="button" className="text-button cleanup-scan" disabled={working}
        onClick={() => { setConfirmShrink(false); send('scanStorage'); }}>
        <RefreshCw size={15} aria-hidden="true" /> {working ? '분석 중…' : scanned ? '다시 분석' : '저장공간 분석'}
      </button>
      {working && <p className="theme-hint storage-scanning">곡 파일의 용량을 계산하는 중…</p>}
      {scanned && (
        <>
          <div className="storage-summary">
            <span>전체</span>
            <strong>{data.totalSongs || 0}곡 · {formatBytes(totalBytes)}</strong>
          </div>
          {buckets.length > 0 && (
            <ul className="storage-buckets" aria-label="추정 음질별 분포">
              {buckets.map((bucket) => {
                const ratio = totalBytes > 0 ? Math.max(0, Math.min(100, (bucket.bytes / totalBytes) * 100)) : 0;
                return (
                  <li key={bucket.name}>
                    <div className="storage-bucket-head">
                      <span>{bucket.name}</span>
                      <small>{bucket.count}곡 · {formatBytes(bucket.bytes)}</small>
                    </div>
                    <div className="storage-bar" aria-hidden="true"><span style={{ width: `${ratio}%` }} /></div>
                  </li>
                );
              })}
            </ul>
          )}
          <div className="storage-shrink">
            {highCount > 0 ? (
              <>
                <p className="theme-hint">160 kbps 이상으로 추정되는 곡 {highCount}곡 · {formatBytes(highBytes)}. 128 kbps로 다시 변환하면 용량을 줄일 수 있으며, 재생 중인 곡은 건너뜁니다. 다운로드 음질 설정은 그대로 유지됩니다.</p>
                {confirmShrink ? (
                  <div className="cleanup-confirm">
                    <span>{highCount}곡을 128 kbps로 다시 변환할까요? 원본은 되돌릴 수 없습니다.</span>
                    <div className="cleanup-confirm-actions">
                      <button type="button" className="text-button" onClick={() => setConfirmShrink(false)}>취소</button>
                      <button type="button" className="text-button danger" disabled={busy}
                        onClick={() => { setConfirmShrink(false); send('shrinkHighBitrate'); }}>128k로 변환</button>
                    </div>
                  </div>
                ) : (
                  <button type="button" className="text-button" disabled={busy}
                    onClick={() => setConfirmShrink(true)}>
                    <HardDrive size={15} aria-hidden="true" /> 고비트레이트 {highCount}곡 128k로 줄이기
                  </button>
                )}
              </>
            ) : <p className="theme-hint">128k로 줄일 만한 고비트레이트 곡이 없습니다.</p>}
            {busy && <p className="theme-hint">다른 곡 변환이 진행 중입니다. 끝난 뒤 다시 시도하세요.</p>}
          </div>
          {large.length > 0 && (
            <div className="storage-large">
              <h3 className="theme-sub">용량 큰 곡</h3>
              <ol>
                {large.map((item) => (
                  <li key={item.id}>
                    <span>{item.title}{item.artist ? <em>{item.artist}</em> : null}</span>
                    <b>{formatBytes(item.bytes)}{item.kbps > 0 ? ` · ${item.kbps}k` : ''}</b>
                  </li>
                ))}
              </ol>
            </div>
          )}
        </>
      )}
      {!scanned && !working && data.failed && (
        <p className="theme-hint">저장공간을 분석하지 못했습니다. 다시 시도해 주세요.</p>
      )}
    </section>
  );
}

const sections = [
  ['player', '재생과 음향', '취침 타이머 · 이퀄라이저 · 재생 속도', SlidersHorizontal, '#ffaac4', '저음 보컬 스튜디오 크로스페이드 무음 건너뛰기 스마트 셔플 EQ 음질 수면 예약 종료'],
  ['appearance', '화면과 제스처', '플레이어 디자인 · 야간 모드 · 배경 효과', Palette, '#c9b0ff', '앨범 색상 LP CD 미니멀 카세트 커버 스펙트럼 밝기 OLED 테마 스와이프'],
  ['car', 'Android Auto', '차량 화면 · 음성 검색 · 기기별 재생', Car, '#96caff', '안드로이드 오토 자동차 출퇴근 운전 제미나이 재미나이 Gemini 차플리 블루투스 자동 재생 이어폰 배경색 안내 출근길 퇴근길'],
  ['download', '다운로드', '음질 · Wi-Fi 전용 · 저장 폴더 이전', Download, '#8cdbcb', '음량 정규화 일괄 변환 다시 변환 와이파이 데이터 mp3'],
  ['storage', '저장공간과 백업', '보관함 정리 · WebDAV · 앨범아트', HardDrive, '#f8c087', '정리 클라우드 자동 백업 용량 중복 삭제 가사 라이브러리 커버 비밀번호'],
  ['devices', '워치와 파일 전송', 'Galaxy Watch · PC 연결 · 복원', Watch, '#a0dfeb', '기기 갤럭시 워치 전송 wear os 동기화 음악 WebDAV 백업'],
  ['reports', '청취 기록', '청취 리포트 · 연말 결산 카드', ChartColumn, '#fcb3e3', '통계 재생 횟수 감상 시간 공유'],
  ['about', '앱 정보', '현재 버전 · 업데이트 확인', Info, '#d0c4da', 'github 릴리즈 릴리스'],
];

const searchKey = text => text.toLocaleLowerCase('ko').replace(/[\s·-]/g, '');

export function SettingsScreen({ state, song }) {
  const [category, setCategory] = useViewState('settings-category', '');
  const [query, setQuery] = useViewState('settings-query', '');
  const current = sections.find(item => item[0] === category);
  const term = searchKey(query);
  const results = sections.filter(([, name, description, , , tags]) =>
    searchKey([name, description, tags].join(' ')).includes(term));
  const open = id => { rememberPage(); setCategory(id); };
  usePagePosition('settings:' + category);
  useBack(() => {
    if (current) open('');
    else if (query) setQuery('');
    else return false;
  });
  useEffect(() => {
    if (category === 'reports') send('loadReport');
    if (category === 'storage' && !state.storage?.scanned && !state.storage?.scanning) send('scanStorage');
  }, [category]);
  const selected = AA_THEMES.find(theme => theme.key === state.aaTheme) || AA_THEMES[0];
  const cleanup = state.cleanup && typeof state.cleanup === 'object' ? state.cleanup : {};
  const storage = state.storage && typeof state.storage === 'object' ? state.storage : {};
  const reencode = state.reencode && typeof state.reencode === 'object' ? state.reencode : {};
  const outdated = state.reencodeOutdated || 0;
  const lastBackup = state.lastBackupAt > 0 ? new Date(state.lastBackupAt).toLocaleString('ko-KR') : '아직 없음';
  return (
    <section className="settings-page" aria-label="설정">
      {current ? <div className="settings-top">
        <button className="round-btn" aria-label="설정 목록" onClick={() => open('')}><ArrowLeft/></button>
        <h1>{current[1]}</h1>
      </div> : <>
        <h1>설정</h1>
        <div className="settings-top">
          <label className="library-search">
            <Search size={19}/><input type="search" aria-label="설정 검색" value={query}
              placeholder="설정 검색" onChange={e => setQuery(e.target.value)}/>
          </label>
          {query && <button aria-label="검색어 지우기" className="round-btn" onClick={() => setQuery('')}><X/></button>}
        </div>
        <nav className="settings-links" aria-label="설정 분류">
          {results.map(([id,name,desc,Icon,tone]) => <button key={id} onClick={() => open(id)}>
            <span className="settings-icon" style={{color:tone}}><Icon size={21}/></span>
            <span><strong>{name}</strong><small>{id === 'about' && state.appVersion ? 'v' + state.appVersion + ' · 업데이트 확인' : desc}</small></span>
            <ChevronRight size={17}/>
          </button>)}
        </nav>
        {!results.length && <p role="status" className="theme-hint">일치하는 설정이 없어요. 다른 이름으로 검색해 보세요.</p>}
      </>}
      {category === 'car' && <>
      <section className="panel theme-panel" aria-labelledby="theme-heading">
        <h2 id="theme-heading" className="section-label">차량 화면 배경색</h2>
        <CarPreview state={state} theme={selected} song={song} />
        <p className="theme-hint">자동은 앨범 커버에서 색을 고릅니다. 테마는 차량용 커버에 적용되며 전체 배경색과 밝기는 Android Auto 버전에 따라 달라집니다.</p>
        <div className="theme-swatches">
          {AA_THEMES.map((theme) => (
            <button key={theme.key} type="button"
              className={`swatch ${selected.key === theme.key ? 'selected' : ''}`}
              aria-label={theme.label} aria-pressed={selected.key === theme.key}
              onClick={() => send('setAaTheme', { theme: theme.key })}>
              <span className="swatch-dot" style={{ background: `linear-gradient(150deg, ${theme.c1}, ${theme.c2})` }}>
                {selected.key === theme.key && <Check size={18} strokeWidth={3} aria-hidden="true" />}
              </span>
              <span>{theme.label}</span>
            </button>
          ))}
        </div>
      </section>
      <VoicePanel song={song} />
      </>}
      {category === 'appearance' && <>
      <Appearance />
      <section className="panel theme-panel">
        <h2 className="section-label">배경 효과</h2>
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

      </>}
      {category === 'player' && <>
        <SleepTimerPanel sleepTimer={state.sleepTimer} />
        <EqualizerPanel value={state.equalizerPreset || 'flat'} />
      </>}
      <StudioPanel category={category}/>
      {category === 'download' && <>
      <section className="panel download-settings-panel" aria-labelledby="download-settings-heading">
        <h2 id="download-settings-heading" className="section-label">다운로드 설정</h2>
        <h3 className="theme-sub">음질</h3>
        <p className="theme-hint">새로 내려받는 곡부터 적용됩니다. 용량을 줄이면 다운로드가 빨라집니다.</p>
        <div className="effect-chips">
          {QUALITIES.map((quality) => (
            <button key={quality.key} type="button"
              className={`effect-chip ${state.downloadQuality === quality.key ? 'selected' : ''}`}
              aria-pressed={state.downloadQuality === quality.key}
              onClick={() => send('setDownloadQuality', { value: quality.key })}>
              {quality.label}
            </button>
          ))}
        </div>
        <h3 className="theme-sub">음량 정규화</h3>
        <p className="theme-hint">곡마다 다른 음량을 비슷하게 맞춰 차량에서 곡이 바뀔 때 볼륨 차이를 줄입니다. 새로 받는 곡에 적용됩니다.</p>
        <div className="effect-chips">
          <button type="button"
            className={`effect-chip ${state.normalizeVolume ? 'selected' : ''}`}
            aria-pressed={Boolean(state.normalizeVolume)}
            onClick={() => send('setNormalizeVolume', { value: !state.normalizeVolume })}>
            <Volume2 size={14} aria-hidden="true" /> {state.normalizeVolume ? '켜짐' : '꺼짐'}
          </button>
        </div>
        <h3 className="theme-sub">Wi-Fi에서만 다운로드</h3>
        <p className="theme-hint">모바일 데이터 사용을 막고 Wi-Fi에 연결됐을 때만 다운로드를 시작합니다. 연결되면 자동으로 이어서 받습니다.</p>
        <div className="effect-chips">
          <button type="button"
            className={`effect-chip ${state.wifiOnlyDownloads ? 'selected' : ''}`}
            aria-pressed={Boolean(state.wifiOnlyDownloads)}
            onClick={() => send('setWifiOnlyDownloads', { value: !state.wifiOnlyDownloads })}>
            <Wifi size={14} aria-hidden="true" /> {state.wifiOnlyDownloads ? 'Wi-Fi 전용 켜짐' : 'Wi-Fi 전용 꺼짐'}
          </button>
        </div>
        <h3 className="theme-sub">기존 곡 일괄 변환</h3>
        <p className="theme-hint">이미 받아 둔 곡에 현재 음질과 음량 정규화를 다시 적용합니다. 재생 중인 곡은 건너뛰며, 나중에 다시 실행하면 변환됩니다.</p>
        {reencode.running ? (
          <div className="bulk-lyrics">
            <progress aria-label="일괄 변환 진행률" max={reencode.total || 1} value={reencode.done} />
            <span>{reencode.done}/{reencode.total}곡 변환 중…</span>
            <button type="button" className="text-button" onClick={() => send('cancelReencode')}>중지</button>
          </div>
        ) : (
          <div className="effect-chips">
            <button type="button" className="effect-chip" disabled={outdated === 0}
              onClick={() => send('reencodeLibrary')}>
              <RefreshCw size={14} aria-hidden="true" /> 기존 곡 일괄 변환 ({outdated}곡)
            </button>
          </div>
        )}
        {!reencode.running && outdated === 0 && <p className="theme-hint">모든 곡에 현재 설정이 적용되어 있습니다.</p>}
      </section>

      <FolderMigrationPanel state={state} />
      </>}
      {category === 'storage' && <>
      <StoragePanel storage={storage} scanning={Boolean(storage.scanning)} busy={Boolean(reencode.running)} />

      <section className="panel backup-panel" aria-labelledby="backup-heading">
        <h2 id="backup-heading" className="section-label">자동 백업</h2>
        <p className="theme-hint">라이브러리가 바뀐 뒤 약 1분 뒤 자동으로 JSON 백업을 만들어 Downloads/YoutubeMusicMate/backups에 최근 5개까지 보관합니다.</p>
        <div className="effect-chips">
          <button type="button" className={`effect-chip ${state.autoBackup ? 'selected' : ''}`}
            aria-pressed={Boolean(state.autoBackup)}
            onClick={() => send('setAutoBackup', { value: !state.autoBackup })}>
            자동 백업 {state.autoBackup ? '켜짐' : '꺼짐'}
          </button>
        </div>
        <button type="button" className="text-button backup-now" onClick={() => send('backupNow')}>
          지금 백업
        </button>
        <p className="theme-hint">마지막 백업: {lastBackup}</p>
      {state.cloudBackupEnabled && <p className="theme-hint">클라우드 자동 업로드가 켜져 있어 “지금 백업”도 WebDAV로 업로드됩니다.</p>}
      </section>

      <CloudBackupPanel state={state} />
      <CoverFillPanel coverFill={state.coverFill} />
      <CleanupPanel cleanup={cleanup} />
      </>}
      {category === 'reports' && <>
        <ReportPanel report={state.report} />
        <YearSummaryPanel report={state.report} />
      </>}
      {category === 'devices' &&
      <section className="panel watch-panel" aria-labelledby="watch-heading">
        <h2 id="watch-heading" className="section-label">갤럭시 워치 연동</h2>
        <p className="theme-hint">Wear OS 워치용 MusicMate 앱을 설치하면 워치에서 재생/일시정지, 이전·다음 곡, 셔플·반복, 즐겨찾기, 차플리 저장, 음량 조절, 곡 검색, 대기열 확인, 취침 타이머 설정, 빠른 재생과 플레이리스트를 사용할 수 있습니다. 빠른 재생을 누르면 폰 앱이 꺼져 있을 때 자동으로 폰 앱을 엽니다.</p>
        <p className="theme-hint">워치 앱은 실행할 때 GitHub의 워치용 새 버전을 확인해 업데이트 버튼을 표시하고, Wear OS 타일에서 현재 곡과 이전/재생/다음 버튼을 제공합니다.</p>
        <p className="theme-hint">Galaxy Watch4 이상(Wear OS)에서 동작하며, 배포된 워치용 APK를 워치에 설치한 뒤 블루투스로 폰과 연결해 사용하세요.</p>
      </section>}
      {category === 'about' && <section className="panel version-panel" aria-labelledby="version-heading">
        <h2 id="version-heading" className="section-label">앱 정보</h2>
        <div className="version-row">
          <span className="version-label">현재 버전</span>
          <strong>{state.appVersion || '…'}</strong>
        </div>
        <button type="button" className="text-button" onClick={() => send('checkUpdate')}>
          <RefreshCw size={15} aria-hidden="true" /> 업데이트 확인
        </button>
        <p className="theme-hint">GitHub 최신 릴리스를 확인합니다.</p>
      </section>}
    </section>
  );
}
