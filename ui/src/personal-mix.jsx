import { useEffect, useState } from 'react';
import { ChevronDown, CloudSun, Play, RefreshCw, Sparkles } from 'lucide-react';
import { useViewState, useBack } from './navigation';
import { Cover, send } from './music-ui';
import './personal-mix.css';

const action = (key, action, options) => send('personalMix', { key, action, ...options });
const groups = [
  ['daily', 'now', 'weather', 'rediscover'],
  ['morning', 'noon', 'evening', 'night'],
  ['7080', '8090', '2000', '2010', '2020'],
];

function Weather({ weather }) {
  const city = weather.cities.includes(weather.choice);
  return <div className="mix-weather">
    <label><CloudSun size={17}/> 날씨
      <select aria-label="날씨 또는 도시 선택" value={weather.choice}
        onChange={e => action('weather', 'weather', { choice: e.target.value })}>
        <option value="">조회 꺼짐</option>
        <optgroup label="직접 선택">{['맑음','흐림','비','눈'].map(name => <option key={name}>{name}</option>)}</optgroup>
        <optgroup label="도시별 현재 날씨">{weather.cities.map(city => <option key={city}>{city}</option>)}</optgroup>
      </select>
    </label>
    {city && <button aria-label="날씨 새로고침" disabled={weather.waiting} onClick={() => action('weather','update')}>
      <RefreshCw size={15}/> {weather.waiting ? '조회 중' : weather.condition || '다시 시도'}
    </button>}
    <p>{weather.error || '도시를 고르면 해당 도시의 대표 좌표로 Open-Meteo에서 날씨를 조회합니다. GPS는 사용하지 않습니다.'}</p>
    {city && weather.at > 0 && <p>Open-Meteo · {new Date(weather.at).toLocaleString('ko-KR')}</p>}
  </div>;
}

export function PersonalMix({ songMap, currentId }) {
  const [open, setOpen] = useViewState('mix-open', false);
  const [key, choose] = useViewState('mix-key', 'daily');
  useBack(() => setOpen(false), open, 10);
  const [data, setData] = useState(null);
  useEffect(() => {
    if (!open) return;
    window.renderPersonalMix = text => setData(JSON.parse(text));
    action(key, 'load');
    return () => {
      delete window.renderPersonalMix;
      action(key, 'close');
    };
  }, [open, key]);
  useEffect(() => {
    if (!open || !data?.scanning) return;
    const timer = setTimeout(() => action(key, 'load'), 1800);
    return () => clearTimeout(timer);
  }, [open, key, data]);
  const ready = data?.key === key;
  const tracks = ready ? data.ids.map(id => songMap.get(id)).filter(Boolean) : [];
  const play = id => action(key, 'play', { ids: tracks.map(s => s.id), id });
  return <section className="panel personal-mix">
    <button className="mix-open" aria-expanded={open} onClick={() => setOpen(!open)}>
      <Sparkles size={19}/><b>나를 위한 믹스</b>
      {!open && <small>매일 · 시간대 · 날씨 · 시대</small>}<ChevronDown size={16}/>
    </button>
    {open && data && <div className="mix-body">
      {groups.map((keys,i) => <div key={i} className="mix-chips" role="group" aria-label={['추천','시간대','시대'][i]}>
        {keys.map(id => <button key={id} aria-pressed={id === key} onClick={() => choose(id)}>
          {data.mixes[id].replace(/ · .+$/, '').replace('데일리 믹스','데일리').replace('날씨 믹스','날씨')
            .replace('지금 시간대','지금').replace('잊고 지낸 명곡','재발견').replace('년대','')}
        </button>)}
      </div>)}
      {key === 'weather' && <Weather weather={data.weather}/>}
      {ready && <>
        <div className="mix-head"><b>{data.label}</b>
          {!!tracks.length && <button onClick={() => play(tracks[0].id)}><Play size={13} fill="currentColor"/>{tracks.length}곡 재생</button>}
        </div>
        <p>{key === 'rediscover' ? '세 번 이상 듣고 최근 30일 동안 듣지 않은 곡입니다.'
          : /^\d/.test(key) ? '파일 정보와 직접 입력한 발매 연도를 기준으로 선곡합니다.'
          : '보관함에서 최대 30곡을 고릅니다. 최근 30일간 일찍 넘긴 ' + data.skipped + '곡은 추천 순위를 낮춥니다.'}</p>
        {data.scanning && <p>곡 정보를 읽고 있습니다.</p>}
        {!tracks.length && key !== 'weather' && <p>조건에 맞는 곡이 없습니다.</p>}
        <div className="mix-tracks">
          {tracks.map((song,i) => <button key={song.id} aria-current={song.id === currentId} onClick={() => play(song.id)}>
            <small>{i+1}</small><Cover song={song}/>
            <span><b>{song.title}</b><small>{song.artist || '가수 미상'}</small></span>
            <Play size={14}/>
          </button>)}
        </div>
      </>}
    </div>}
  </section>;
}
