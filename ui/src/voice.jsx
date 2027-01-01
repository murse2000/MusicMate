import { useEffect, useState } from 'react';
import { AudioLines, Play, Search, RotateCw } from 'lucide-react';
import { send } from './music-ui';
import './voice.css';

const examples = [
  ['인기 차트', '요즘 인기곡 틀어줘'],
  ['상위 10곡', '인기곡 10위까지만 틀어줘'],
  ['신규 진입', '이번에 새로 진입한 곡 틀어줘'],
  ['즐겨찾기 추가', '지금 노래 즐겨찾기에 추가해줘'],
  ['가수 전곡', '이 가수 노래 전부 틀어줘'],
  ['출근길', '출근할 때 자주 듣는 음악 틀어줘'],
  ['타이머', '30분 후 음악 꺼줘'],
  ['다음 곡 예약', '이 노래 다음에 아이유 노래 틀어줘'],
  ['데일리 믹스', '데일리 믹스 틀어줘'],
  ['90년대', '90년대 노래 틀어줘'],
  ['신나는 곡', '신나는 음악 틀어줘'],
  ['비 오는 날', '비 오는 날 듣기 좋은 노래 틀어줘'],
  ['같은 가수', '지금 가수의 다른 노래 틀어줘'],
  ['오랜만에', '최근에 안 들었던 노래 틀어줘'],
  ['내 취향', '내 취향에 맞는 음악 틀어줘'],
];

function VoiceTags({ song, value, update }) {
  const [tags, setTags] = useState(value);
  const input = (key, label, hint) => (
    <label>{label}
      <input value={tags[key]} maxLength={key === 'year' ? 4 : 50} placeholder={hint}
        inputMode={key === 'year' ? 'numeric' : 'text'}
        onChange={e => setTags({ ...tags, [key]: e.target.value })} />
    </label>
  );
  return <details>
    <summary>이 곡의 검색 정보</summary>
    <strong>{song.title}</strong><p>{song.artist}</p>
    <p>빈 항목은 파일에 있는 정보를 사용합니다. 원본 파일은 그대로 유지됩니다.</p>
    <div className="voice-tags">
      {input('year', '발매 연도', String(value.fileYear || '미상'))}
      {input('genre', '장르', value.fileGenre || '미상')}
      {input('mood', '분위기', '잔잔한, 비 오는 날')}
    </div>
    <button className="effect-chip" onClick={() => update('tags', tags)}>검색 정보 저장</button>
  </details>;
}

function VoiceLog({ state, update, tryQuery }) {
  return <details>
    <summary>수신 기록 · {state.enabled ? state.events.length + '건' : '꺼짐'}</summary>
    <p>최근 20건의 연결·제어, 검색어, 요청 앱, 검색 결과와 재생 오류를 기기에 저장합니다. 음성은 녹음하지 않습니다. 끄면 기록이 삭제됩니다.</p>
    <div className="effect-chips">
      <button aria-pressed={state.enabled} className={'effect-chip' + (state.enabled ? ' selected' : '')}
        onClick={() => update('logging', { enabled: !state.enabled })}>{state.enabled ? '기록 끄기' : '기록 켜기'}</button>
      <button className="effect-chip" onClick={() => update('load')}><RotateCw size={13}/>새로고침</button>
      {!!state.events.length && <button className="effect-chip" onClick={() => update('clear')}>지우기</button>}
    </div>
    {state.enabled && !state.events.length && <p>아직 기록이 없습니다. 차량에서 앱을 열고 음성으로 요청한 뒤 주차 중 새로고침하세요.</p>}
    <div className="voice-events">
      {[...state.events].reverse().map((event, index) => <article key={index}>
        <small>{new Date(event.time).toLocaleString('ko-KR')} · {event.action}{event.projected && ' · 차량 연결'}</small>
        {!event.diagnostic && <strong>{event.query || '검색어 없음'}</strong>}
        {!!event.hints.length && <p>{event.hints.join(' · ')}</p>}
        <p>{event.reason}{!event.diagnostic && !event.resume && ' · ' + event.count + '곡'}{event.shuffle && ' · 셔플'}</p>
        <small>{event.source}</small>
        {event.query && <button className="effect-chip" onClick={() => tryQuery(event.query)}>검색어만 테스트</button>}
      </article>)}
    </div>
  </details>;
}

export function VoicePanel({ song }) {
  const [state, setState] = useState(null);
  const [query, setQuery] = useState('');
  const [preview, setPreview] = useState(null);
  const [aliases, setAliases] = useState(null);
  const id = song?.id || '';
  const update = (action, params = {}) => send('voice', { action, ...params, id });
  const tryQuery = text => {
    setQuery(text);
    setPreview(null);
    update('preview', { query: text });
    document.getElementById('voice-heading')?.scrollIntoView({ block: 'start' });
  };
  useEffect(() => {
    window.voiceState = json => {
      const data = JSON.parse(json);
      if (data.tag.id !== id) return;
      setState(data);
      if (data.preview) setPreview(data.preview);
      if (!data.error && ['tags', 'aliases'].includes(data.action)) setPreview(null);
      if (!data.error && data.action === 'aliases') setAliases(null);
    };
    const refresh = () => update('load');
    refresh();
    window.addEventListener('focus', refresh);
    return () => {
      delete window.voiceState;
      window.removeEventListener('focus', refresh);
    };
  }, [id]);
  useEffect(() => {
    if (!state?.scanning) return;
    const timer = setTimeout(() => update('load'), 2500);
    return () => clearTimeout(timer);
  }, [state]);

  const result = preview?.query === query.trim() ? preview : null;
  return <section className="panel studio voice" aria-labelledby="voice-heading">
    <h2 id="voice-heading" className="section-label"><AudioLines size={18}/>Android Auto 음성 검색</h2>
    <p>Gemini에 “뮤직메이트에서 90년대 노래 틀어줘”라고 말해 보세요. 앱에 전달된 요청으로 보관함을 검색합니다.</p>
    {state?.scanning && <p role="status">파일의 장르와 연도를 읽는 중입니다.</p>}
    <form onSubmit={e => { e.preventDefault(); if (query.trim()) update('preview', { query }); }}>
      <input aria-label="테스트할 음성 명령" value={query} placeholder="명령을 입력하거나 아래에서 선택" maxLength={160}
        onChange={e => { setQuery(e.target.value); setPreview(null); }} />
      <button type="submit" className="effect-chip selected" disabled={!query.trim()}><Search size={14}/>미리보기</button>
    </form>
    <div className="effect-chips">
      {examples.map(([name, text]) => <button key={name} className="effect-chip"
        onClick={() => tryQuery(text)}>{name}</button>)}
    </div>
    {result && <div className="voice-result" aria-live="polite">
      <strong>{result.reason}{!result.control && !result.resume && ' · ' + result.count + '곡'}{result.shuffle && ' · 셔플'}</strong>
      {result.items.map((track, i) => <p key={i}>{i + 1}. {track.title}{track.artist && ' · ' + track.artist}</p>)}
      {result.count > 5 && <p>외 {result.count - 5}곡</p>}
      {result.control || result.resume || result.count > 0
        ? <button className="effect-chip selected" onClick={() => update('play', { query })}><Play size={13}/>{result.control ? '명령 실행' : '재생 테스트'}</button>
        : <p>일치하는 곡이 없습니다. 검색 정보와 가수 별칭을 확인하세요.</p>}
    </div>}
    {state && <>
      {song && state.tag.id === id && <VoiceTags key={id} song={song} value={state.tag} update={update}/>}
      <details>
        <summary>가수 별칭 사전</summary>
        <p>아이유와 IU, 방탄소년단과 BTS 등은 기본으로 연결됩니다. 추가할 가수는 한 줄에 한 명씩 입력하세요.</p>
        <textarea rows={3} aria-label="가수 별칭" placeholder="가수명=별칭,다른 발음" maxLength={3000}
          value={aliases ?? state.aliases} onChange={e => setAliases(e.target.value)}/>
        <button className="effect-chip" onClick={() => update('aliases', { aliases: aliases ?? state.aliases })}>별칭 저장</button>
      </details>
      <VoiceLog state={state} update={update} tryQuery={tryQuery}/>
      {(state.error || state.message) && <p role="status">{state.error || state.message}</p>}
    </>}
  </section>;
}
