import { memo, useEffect, useMemo, useState } from 'react';
import { AudioLines, ExternalLink, Bookmark, Music2, Link2, ChevronDown, LoaderCircle, Play, RefreshCw, Search, X } from 'lucide-react';
import { send } from './music-ui';
import { useBack, usePagePosition, useViewState, resetPage } from './navigation';
import './chart.css';

const regions = { KR: '한국', US: '미국', JP: '일본', GLOBAL: '글로벌' };
const chart = (region, action, options) => send('koreaChart', { region, action, ...options });
const fold = s => s.toLocaleLowerCase('ko-KR').normalize('NFKC').replace(/[\s\p{P}]/gu, '');

function Movement({ track }) {
  if (!track.previous) return null;
  if (track.previous < 0) return <small className="chart-new">NEW</small>;
  const change = track.previous - track.rank;
  return change ? <small className={change > 0 ? 'chart-up' : 'chart-down'}>
    {change > 0 ? '▲' : '▼'} {Math.abs(change)}
  </small> : <small>−</small>;
}

function Trend({ days }) {
  const [range, setRange] = useState(7);
  const points = days.slice(-range);
  const ranked = points.filter(rank => rank && rank <= 100);
  const x = i => 35 + i * 228 / (range - 1);
  const y = rank => 10 + (rank - 1) * .66;
  const date = i => {
    const d = new Date();
    d.setDate(d.getDate() - range + 1 + i);
    return (d.getMonth() + 1) + '/' + d.getDate();
  };
  return <div className="chart-trend">
    <div className="chart-detail-line">
      <b>순위 추이 {ranked.length > 0 && '· 최고 ' + Math.min(...ranked) + '위'}</b>
      {[7,30].map(n => <button key={n} aria-pressed={range === n} onClick={() => setRange(n)}>{n}일</button>)}
    </div>
    <svg viewBox="0 0 276 108" role="img" aria-label={points.map((rank,i) =>
      date(i) + ' ' + (!rank ? '미확인' : rank > 100 ? '순위 밖' : rank + '위')).join(', ')}>
      {[1,50,100].map(rank => <g key={rank}>
        <text x="0" y={y(rank)+3}>{rank}위</text>
        <path d={'M35 ' + y(rank) + ' h228'} stroke="var(--stroke)" strokeDasharray="3 3"/>
      </g>)}
      {points.map((rank,i) => rank && <g key={i}>
        {rank <= 100 && points[i-1] && points[i-1] <= 100 &&
          <line x1={x(i-1)} x2={x(i)} y1={y(points[i-1])} y2={y(rank)} stroke="var(--pink)" strokeWidth="2"/>}
        <circle cx={x(i)} cy={rank > 100 ? 84 : y(rank)} r={range === 7 ? 3.6 : 2.5}
          fill={rank > 100 ? 'var(--muted)' : 'var(--pink)'}/>
      </g>)}
      {[0,Math.floor(range/2),range-1].map(i =>
        <text key={i} x={x(i)} y="102" textAnchor="middle">{date(i)}</text>)}
    </svg>
    <p className="chart-hint">기기에서 확인한 날만 표시합니다. 회색 점은 100위 밖입니다.</p>
  </div>;
}

function Detail({ track, detail, songs, sendAction }) {
  const [search, setSearch] = useState('');
  const linked = songs.find(song => track.localId === song.id);
  const key = fold(search);
  const candidates = key ? songs.filter(s => fold(s.title + s.artist).includes(key)).slice(0,12)
    : (detail?.candidates || []).map(id => songs.find(s => s.id === id)).filter(Boolean);
  const link = localId => {
    sendAction('linkTrack', { id: track.id, localId });
    setSearch('');
  };
  return <div className="chart-detail">
    <div className="chart-detail-line">
      <b>{track.title} · {track.artist}</b>
    </div>
    <div className="chart-detail-line chart-sources">
      <button onClick={() => sendAction('lyricsSearch', { id: track.id })}>YouTube 가사 검색 <Search size={13}/></button>
      <button onClick={() => sendAction('link', { id: track.id })}>Apple Music <ExternalLink size={13}/></button>
    </div>
    {detail && <Trend days={detail.days}/>}
    <div className="chart-detail-line">
      <b><Link2 size={14}/> {track.manual ? (linked ? '직접 연결' : '연결 제외') : '자동 연결'}</b>
      {linked && <button onClick={() => link('-')}>연결 해제</button>}
      {track.manual && <button onClick={() => link('')}>자동으로 복원</button>}
    </div>
    <p className="chart-hint">{linked ? linked.title + ' · ' + linked.artist : '보관함에서 같은 곡을 골라 연결하세요.'}</p>
    <label className="chart-find"><Search size={15}/>
      <input value={search} placeholder="보관함 곡명, 가수 검색" aria-label="연결할 곡 검색" onChange={e => setSearch(e.target.value)}/>
    </label>
    {candidates.filter(s => s.id !== track.localId).map(s =>
      <button className="chart-candidate" key={s.id} onClick={() => link(s.id)}>
        <span>{s.title} · {s.artist}</span><b>연결</b>
      </button>)}
    {key && !candidates.length && <p className="chart-hint">일치하는 곡이 없습니다.</p>}
  </div>;
}

function Row({ track, active, pending, region, expanded, open, detail, songs, sendAction, filter }) {
  const [failed, setFailed] = useState(false);
  return <li className={'chart-row' + (active ? ' is-current' : '')} value={track.rank}>
    <div className="chart-position" aria-label={track.rank ? track.rank + '위' : '순위 밖'}>
      <strong data-top={track.rank > 0 && track.rank <= 3}>{track.rank || '–'}</strong>
      {!!track.rank && <Movement track={track}/>}
    </div>
    <button className="chart-info" onClick={open} aria-expanded={expanded}
      aria-label={track.title + ' · ' + track.artist + ' 순위 추이 및 곡 연결'}>
      <span className="chart-art">{track.art && !failed
        ? <img loading="lazy" alt="" src={'/chart-cover/' + region + '/' + track.id} onError={() => setFailed(true)}/>
        : <Music2 size={18}/>}</span>
      <span className="chart-name"><strong>{track.title}</strong><span>{track.artist}</span></span>
      <ChevronDown size={13}/>
    </button>
    {track.localId && <button className="chart-track-play" aria-label={track.title + ' 보관함에서 재생'}
      onClick={() => sendAction('play', { id: track.localId, fresh: filter === 'new', savedOnly: filter === 'wish' })}>
      {active ? <AudioLines size={17}/> : <Play size={16} fill="currentColor"/>}
    </button>}
    <button className="chart-video" aria-busy={pending} disabled={pending}
      onClick={() => sendAction('lyricsVideo', { id: track.id })}
      aria-label={track.title + ' · ' + track.artist + (pending ? ' 가사 영상 찾는 중' : ' YouTube 가사 영상 열기')}>
      {pending ? <LoaderCircle size={19}/> : <svg width="23" height="17" viewBox="0 0 24 18" aria-hidden="true">
        <rect x=".5" y="1" width="23" height="16" rx="5" fill="#f12543"/>
        <path d="M10 5.5 16 9l-6 3.5z" fill="white"/>
      </svg>}
    </button>
    <button className="chart-link" onClick={() => sendAction('wish', { id: track.id })} aria-pressed={track.wish}
      aria-label={track.title + (track.wish ? ' 관심 해제' : ' 관심곡에 추가')}>
      <Bookmark size={18} fill={track.wish ? 'currentColor' : 'none'}/>
    </button>
    {expanded && <Detail track={track} detail={detail} songs={songs} sendAction={sendAction}/>}
  </li>;
}

export const KoreaChart = memo(function KoreaChart({ currentId, songs }) {
  const [region, chooseRegion] = useState(() => localStorage.getItem('chartRegion') || 'KR');
  const [payload, setPayload] = useState(null);
  const [query, setQuery] = useViewState('chart-search', '');
  const [filter, setFilter] = useViewState('chart-filter', 'all');
  const [expanded, setExpanded] = useViewState('chart-detail', '');
  usePagePosition('chart');
  useBack(() => {
    if (expanded) setExpanded('');
    else if (query) setQuery('');
    else if (filter !== 'all') setFilter('all');
    else return false;
  });
  const [pending, setPending] = useState('');
  const [detail, setDetail] = useState(null);
  const data = payload?.region === region ? payload : { tracks: [], loading: true, localCount: 0 };
  const sendAction = (action, options) => chart(region, action, options);
  useEffect(() => {
    localStorage.setItem('chartRegion', region);
    const load = () => chart(region, 'load');
    window.renderKoreaChart = value => {
      const next = JSON.parse(value);
      if (next.region === region) setPayload(next);
    };
    window.chartVideoPending = setPending;
    setPending('');
    window.chartDetail = value => setDetail(JSON.parse(value));
    load();
    window.addEventListener('focus', load);
    return () => {
      delete window.renderKoreaChart;
      delete window.chartVideoPending;
      delete window.chartDetail;
      window.removeEventListener('focus', load);
      chart(region, 'close');
    };
  }, [region]);
  useEffect(() => {
    if (expanded) {
      chart(region, 'detail', { id: expanded });
    }
  }, [expanded, region, data.time]);
  const sets = useMemo(() => ({
    all: data.tracks.filter(t => t.rank),
    local: data.tracks.filter(t => t.rank && t.localId),
    new: data.tracks.filter(t => t.rank && t.previous === -1),
    wish: data.tracks.filter(t => t.wish),
  }), [data.tracks]);
  const key = fold(query);
  const rows = sets[filter].filter(track => !key || fold(track.title + track.artist).includes(key));
  const freshCount = new Set(sets.new.map(t => t.localId).filter(Boolean)).size;
  const count = filter === 'new' ? freshCount : data.localCount;
  const last = data.time && new Date(data.time).toLocaleString('ko-KR', {
    month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit',
  });
  return <section className="korea-chart" aria-labelledby="chart-heading">
    <div className="chart-filters chart-regions" role="group" aria-label="차트 지역">
      {Object.entries(regions).map(([code, label]) => <button key={code} aria-pressed={region === code}
        onClick={() => { chooseRegion(code); setExpanded(''); setQuery(''); resetPage('chart'); window.scrollTo(0,0); }}>{label}</button>)}
    </div>
    <header className="panel chart-cover">
      <div className="chart-bars" aria-hidden="true">{[22,45,68,38,87,55,106].map((height,i) =>
        <i key={i} style={{height}}/>)}</div>
      <button className="chart-source" onClick={() => sendAction('link')}>Apple Music <ExternalLink size={12}/></button>
      <h1 id="chart-heading">{regions[region]} TOP 100</h1>
      <div className="chart-updated" role="status">
        <span>{last ? last + ' 확인' : data.loading ? '순위를 불러오는 중…' : '순위 확인 필요'}</span>
        <button className="chart-refresh" disabled={data.loading} aria-label="차트 새로고침" onClick={() => sendAction('refresh')}>
          <RefreshCw size={14}/>{data.loading && last ? '갱신 중' : '새로고침'}
        </button>
      </div>
      {data.error && <p className="chart-warning">{data.error}{last ? ' 마지막으로 저장한 순위입니다.' : ''}</p>}
      {count > 0 && filter !== 'wish' && <button className="chart-play" onClick={() => sendAction('play', { fresh: filter === 'new' })}>
        <Play size={14} fill="currentColor"/> {filter === 'new' ? '신규 진입' : '보관함'} {count}곡 순위대로 재생
      </button>}
    </header>
    {data.tracks.length > 0 && <>
      <div className="chart-tools"><div className="chart-filters chart-sets" role="group" aria-label="순위 필터">
        {Object.entries({ all: '전체', local: '보관함', new: '신규', wish: '관심' }).map(([id,label]) =>
          <button key={id} aria-pressed={filter === id} onClick={() => { setFilter(id); setExpanded(''); }}>
            {label} {sets[id].length}
          </button>)}
      </div>
      <label className="chart-find"><Search size={15}/><input type="text" value={query} onChange={e => setQuery(e.target.value)}
        aria-label="차트 곡명 또는 가수 검색" placeholder="차트에서 곡명, 가수 검색"/>
        {query && <button aria-label="검색어 지우기" onClick={() => setQuery('')}><X size={14}/></button>}
      </label></div>
      <p className="chart-hint">{filter === 'wish' ? '관심곡은 차트에서 내려가도 이 목록에 남습니다.'
        : '곡명은 순위 상세, 빨간 버튼은 YouTube 가사 영상을 엽니다.'}</p>
      {rows.length ? <ol aria-label={regions[region] + ' 인기곡 순위'} className="panel chart-list">
        {rows.map(track => <Row key={region + track.id} track={track} active={!!currentId && track.localId === currentId}
          region={region} songs={songs} pending={pending === track.id} expanded={expanded === track.id} sendAction={sendAction} filter={filter}
          open={e => {
            const button = e.currentTarget.closest('li');
            if (expanded !== track.id) requestAnimationFrame(() => button.scrollIntoView({block: 'start', behavior:matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth'}));
            setExpanded(expanded === track.id ? '' : track.id);
          }}
          detail={detail?.region === region && detail.id === track.id ? detail : null}/>)}
      </ol> : <p className="panel chart-empty">{key ? '검색 결과가 없습니다.' : ({
        local: '연결된 곡이 없습니다. 전체 목록에서 곡을 눌러 보관함과 연결할 수 있습니다.',
        new: '신규 진입곡이 없습니다. 이 기기에서 직전과 다른 순위를 확인하면 비교합니다.',
        wish: '북마크를 누르면 이 지역의 관심곡에 저장됩니다.',
        all: '저장된 순위가 없습니다.',
      })[filter]}</p>}
    </>}
    {!data.tracks.length && !data.loading && <button className="panel chart-empty" onClick={() => sendAction('link')}>
      Apple Music에서 {regions[region]} TOP 100 보기 <ExternalLink size={16}/>
    </button>}
  </section>;
});
