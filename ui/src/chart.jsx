import { memo, useEffect, useState } from 'react';
import { AudioLines, Check, ExternalLink, ListMusic, Play, RefreshCw, Search, X } from 'lucide-react';
import { send } from './music-ui';
import './chart.css';

const chart = (action, id = '') => send('koreaChart', { action, id });
const fold = s => s.toLocaleLowerCase('ko-KR').normalize('NFKC').replace(/[\s\p{P}]/gu, '');

function Movement({ track }) {
  if (!track.previous) return null;
  if (track.previous < 0) return <small className="chart-new">NEW</small>;
  const change = track.previous - track.rank;
  return change ? <small className={change > 0 ? 'chart-up' : 'chart-down'}>
    {change > 0 ? '▲' : '▼'} {Math.abs(change)}
  </small> : <small>−</small>;
}

function Row({ track, active }) {
  const local = Boolean(track.localId);
  return <li className={'chart-row' + (active ? ' is-current' : '')} value={track.rank}>
    <div className="chart-position" aria-label={track.rank + '위'}>
      <strong data-top={track.rank <= 3}>{track.rank}</strong>
      <Movement track={track}/>
    </div>
    <button className="chart-info" onClick={() => chart(local ? 'play' : 'link', track.localId || track.id)}
      aria-label={track.title + ' · ' + track.artist + (local ? ' 보관함에서 재생' : ' Apple Music에서 열기')}>
      <strong>{track.title}</strong><span>{track.artist}</span>
    </button>
    {local && <button className="chart-track-play" aria-label={track.title + ' 보관함에서 재생'}
      onClick={() => chart('play', track.localId)}>
      {active ? <AudioLines size={17}/> : <Play size={16} fill="currentColor"/>}
    </button>}
    <button className="chart-link" onClick={() => chart('link', track.id)} aria-label={track.title + ' Apple Music에서 열기'}>
      <ExternalLink size={15}/>
    </button>
  </li>;
}

export const KoreaChart = memo(function KoreaChart({ currentId }) {
  const [data, setData] = useState({ tracks: [], loading: true, localCount: 0 });
  const [query, setQuery] = useState('');
  const [local, setLocal] = useState(false);
  useEffect(() => {
    window.renderKoreaChart = payload => setData(JSON.parse(payload));
    const load = () => chart('load');
    load();
    window.addEventListener('focus', load);
    return () => {
      delete window.renderKoreaChart;
      window.removeEventListener('focus', load);
      chart('close');
    };
  }, []);
  const key = fold(query);
  const rows = data.tracks.filter(track => (!local || track.localId) &&
    (!key || fold(track.title + track.artist).includes(key)));
  const last = data.time && new Date(data.time).toLocaleString('ko-KR', {
    month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit',
  });
  return <section className="korea-chart" aria-labelledby="chart-heading">
    <header className="panel chart-cover">
      <div className="chart-bars" aria-hidden="true">{[22,45,68,38,87,55,106].map((height,i) =>
        <i key={i} style={{height}}/>)}</div>
      <button className="chart-source" onClick={() => chart('link')}>Apple Music <ExternalLink size={12}/></button>
      <h1 id="chart-heading">한국 TOP 100</h1>
      <div className="chart-updated" role="status">
        <span>{last ? last + ' 확인' : data.loading ? '순위를 불러오는 중…' : '순위 확인 필요'}</span>
        <button className="chart-refresh" disabled={data.loading} aria-label="차트 새로고침" onClick={() => chart('refresh')}>
          <RefreshCw size={14}/>{data.loading && last ? '갱신 중' : '새로고침'}
        </button>
      </div>
      {data.error && <p className="chart-warning">{data.error}{last ? ' 마지막으로 저장한 순위입니다.' : ''}</p>}
      {data.localCount > 0 && <button className="chart-play" onClick={() => chart('play')}>
        <Play size={14} fill="currentColor"/> 보관함 {data.localCount}곡 순위대로 재생
      </button>}
    </header>
    {data.tracks.length > 0 && <>
      <div className="chart-filters">
        <button aria-pressed={!local} onClick={() => setLocal(false)}>{!local && <Check size={13}/>}전체 100</button>
        <button aria-pressed={local} onClick={() => setLocal(true)}><ListMusic size={14}/>보관함 {data.localCount}</button>
        <label><Search size={14}/><input type="text" value={query} onChange={e => setQuery(e.target.value)}
          aria-label="차트 곡명 또는 가수 검색" placeholder="곡명, 가수" />
          {query && <button aria-label="검색어 지우기" onClick={() => setQuery('')}><X size={13}/></button>}
        </label>
      </div>
      <p className="chart-hint">보관함의 곡은 앱에서 재생됩니다. 다른 곡은 Apple Music에서 열립니다.</p>
      {data.tracks.some(t => t.previous) && <p className="chart-hint">순위 변화는 이 기기에서 확인한 직전 차트와 비교합니다.</p>}
      {rows.length ? <ol aria-label="한국 인기곡 순위" className="panel chart-list">
        {rows.map(track => <Row key={track.id} track={track} active={!!currentId && track.localId === currentId}/>)}
      </ol> : <p className="panel chart-empty">{local && !data.localCount
        ? '곡명과 가수가 일치하는 곡이 보관함에 없습니다. 설정에서 가수 별칭을 추가할 수 있습니다.'
        : '검색 결과가 없습니다.'}</p>}
    </>}
    {!data.tracks.length && !data.loading && <button className="panel chart-empty" onClick={() => chart('link')}>
      Apple Music에서 한국 TOP 100 보기 <ExternalLink size={16}/>
    </button>}
  </section>;
});
