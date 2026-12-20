import { useEffect, useState } from 'react';
import {
  Ban, Bug, Check, CircleDashed, Clock, CloudRain, Flower2, HardDrive, Heart, Leaf, Moon, Orbit,
  PartyPopper, Pause, RefreshCw, SkipBack, SkipForward, Snowflake, Sparkles, Trash2, Volume2, Waves,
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
  const minutes = Math.round((ms || 0) / 60000);
  if (minutes < 1) return '1분 미만';
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return hours > 0 ? `${hours}시간 ${rest}분` : `${rest}분`;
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
  const active = Boolean(sleep.active) && endsAt > 0;
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!active) return undefined;
    setNow(Date.now());
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [active, endsAt]);
  const remaining = active ? Math.max(0, endsAt - now) : 0;
  return (
    <section className="panel sleep-panel" aria-labelledby="sleep-heading">
      <h2 id="sleep-heading" className="section-label"><Moon size={15} aria-hidden="true" /> 취침 타이머</h2>
      <p className="theme-hint">설정한 시간이 지나면 마지막 15초 동안 볼륨을 서서히 줄이고 재생을 멈춥니다.</p>
      {active && (
        <div className="sleep-status" role="timer" aria-live="off">
          <Clock size={16} aria-hidden="true" />
          <strong>{formatCountdown(remaining)}</strong>
          <span>뒤 재생 정지</span>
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
        {active && <button type="button" className="effect-chip danger-chip"
          onClick={() => send('setSleepTimer', { minutes: 0 })}>타이머 끄기</button>}
      </div>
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

export function SettingsScreen({ state, song }) {
  useEffect(() => { send('loadReport'); }, []);
  useEffect(() => {
    if (!state.storage?.scanned && !state.storage?.scanning) send('scanStorage');
  }, []);
  const selected = AA_THEMES.find(theme => theme.key === state.aaTheme) || AA_THEMES[0];
  const cleanup = state.cleanup && typeof state.cleanup === 'object' ? state.cleanup : {};
  const storage = state.storage && typeof state.storage === 'object' ? state.storage : {};
  const reencode = state.reencode && typeof state.reencode === 'object' ? state.reencode : {};
  const outdated = state.reencodeOutdated || 0;
  const lastBackup = state.lastBackupAt > 0 ? new Date(state.lastBackupAt).toLocaleString('ko-KR') : '아직 없음';
  return (
    <section aria-label="설정">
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

      <SleepTimerPanel sleepTimer={state.sleepTimer} />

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
      </section>

      <CleanupPanel cleanup={cleanup} />
      <ReportPanel report={state.report} />

      <section className="panel watch-panel" aria-labelledby="watch-heading">
        <h2 id="watch-heading" className="section-label">갤럭시 워치 연동</h2>
        <p className="theme-hint">Wear OS 워치용 MusicMate 앱을 설치하면 워치에서 재생/일시정지, 이전·다음 곡, 셔플·반복, 즐겨찾기, 차플리 저장, 빠른 재생과 플레이리스트를 바로 실행할 수 있습니다. 빠른 재생을 누르면 폰 앱이 꺼져 있을 때 자동으로 폰 앱을 엽니다.</p>
        <p className="theme-hint">Galaxy Watch4 이상(Wear OS)에서 동작하며, 배포된 워치용 APK를 워치에 설치한 뒤 블루투스로 폰과 연결해 사용하세요.</p>
      </section>

      <section className="panel version-panel" aria-labelledby="version-heading">
        <h2 id="version-heading" className="section-label">앱 정보</h2>
        <div className="version-row">
          <span className="version-label">현재 버전</span>
          <strong>{state.appVersion || '…'}</strong>
        </div>
        <button type="button" className="text-button" onClick={() => send('checkUpdate')}>
          <RefreshCw size={15} aria-hidden="true" /> 업데이트 확인
        </button>
        <p className="theme-hint">GitHub 최신 릴리스를 확인합니다.</p>
      </section>
    </section>
  );
}
