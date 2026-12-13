import { Check, Heart, Pause, SkipBack, SkipForward, Ban, Bug, CircleDashed, CloudRain, Flower2, Leaf, Orbit, PartyPopper, RefreshCw, Snowflake, Sparkles, Waves } from 'lucide-react';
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

export function SettingsScreen({ state, song }) {
  const selected = AA_THEMES.find(theme => theme.key === state.aaTheme) || AA_THEMES[0];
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
