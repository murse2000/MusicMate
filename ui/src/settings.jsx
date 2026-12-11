import { Ban, Bug, CircleDashed, CloudRain, Flower2, Leaf, Orbit, PartyPopper, RefreshCw, Snowflake, Sparkles, Waves } from 'lucide-react';
import { send } from './music-ui';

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

export function SettingsScreen({ state }) {
  return (
    <section aria-label="설정">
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
