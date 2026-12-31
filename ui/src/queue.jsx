import { memo, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { AudioLines, ListMinus, ListPlus, LocateFixed, Menu, Play, Search, Undo2, X } from 'lucide-react';
import { Cover, durationText, send } from './music-ui';
import { matchesSong } from './music-filter';
import { Sheet } from './song-sheet';

// Do not repaint a long queue on every playback-position tick.
export function QueueSheet({ songs, playback, close, navigate }) {
  const live = !!playback.queue?.length;
  const order = live ? playback.queue : (playback.savedQueue || []);
  const selected = live ? playback.currentIndex : savedIndex(order, playback.lastId, playback.occurrence);
  const key = order.join('\u0001');
  const entries = useMemo(() => {
    const byId = new Map(songs.map(song => [song.id, song]));
    return order.map((id, index) => ({ song: byId.get(id), index })).filter(entry => entry.song);
  }, [songs, key]);
  return <QueuePanel entries={entries} live={live} selected={selected}
    undo={playback.undo} shuffle={playback.shuffle} ready={playback.ready} navigate={navigate} close={close}/>;
}

function savedIndex(order, id, occurrence = 1) {
  const found = order.findIndex(item => item === id && --occurrence <= 0);
  return found < 0 ? order.indexOf(id) : found;
}

const QueuePanel = memo(function QueuePanel({ entries, live, selected, undo, shuffle, ready, navigate, close }) {
  const [query, setQuery] = useState('');
  const [view, setView] = useState('list');
  const [name, setName] = useState('');
  const [drag, setDrag] = useState(null);
  const dragRef = useRef(null);
  const queueListRef = useRef(null);
  const term = query.trim().toLocaleLowerCase('ko');
  const queue = term ? entries.filter(({song}) => matchesSong(song, term)) : entries;
  const current = entries.find(entry => entry.index === selected);
  const saved = !live && entries.length > 0;
  const total = entries.reduce((sum, entry) => sum + (entry.song.duration || 0), 0);
  const unique = new Set(entries.map(entry => entry.song.id));
  const title = view === 'save' ? '대기열 저장' : view === 'keep' ? '현재 곡만 남기기' :
    saved ? '이전 대기열' : '재생 대기열';
  const back = view !== 'list' ? () => setView('list') : query ? () => setQuery('') : undefined;

  function centerCurrent() {
    const list = queueListRef.current;
    const row = list?.querySelector('[aria-current=true]')?.closest('li');
    if (!row) return;
    list.scrollTop += row.getBoundingClientRect().top - list.getBoundingClientRect().top
      - (list.clientHeight - row.clientHeight) / 2;
  }

  function locate() {
    setQuery('');
    requestAnimationFrame(centerCurrent);
  }

  useLayoutEffect(() => {
    if (view !== 'list') return;
    const frame = requestAnimationFrame(centerCurrent);
    return () => cancelAnimationFrame(frame);
  }, [live, view]);

  useLayoutEffect(() => {
    dragRef.current = null;
    setDrag(null);
  }, [entries, term]);

  function startQueueDrag(event, entry, position) {
    const list = queueListRef.current;
    if (!list || !live || term || !event.isPrimary) return;
    const rows = [...list.querySelectorAll(':scope > li')];
    if (!rows.length) return;
    const first = rows[0].getBoundingClientRect();
    const last = rows[rows.length - 1].getBoundingClientRect();
    const state = {
      pointerId: event.pointerId, from: position, entry,
      startY: event.clientY, over: position, dy: 0,
      rowH: (last.bottom - first.top) / rows.length || 44,
    };
    dragRef.current = state;
    try { event.currentTarget.setPointerCapture(event.pointerId); } catch (ignored) { }
    setDrag(state);
  }

  function moveQueueDrag(event) {
    const state = dragRef.current;
    if (!state || event.pointerId !== state.pointerId) return;
    const dy = event.clientY - state.startY;
    const over = Math.max(0, Math.min(queue.length - 1, state.from + Math.round(dy / state.rowH)));
    const next = { ...state, dy, over };
    dragRef.current = next;
    setDrag(next);
  }

  function endQueueDrag(event) {
    const state = dragRef.current;
    if (!state || event.pointerId !== state.pointerId) return;
    dragRef.current = null;
    setDrag(null);
    if (state.over !== state.from) move(state.entry, queue[state.over]);
  }

  function cancelQueueDrag() {
    dragRef.current = null;
    setDrag(null);
  }

  function move(entry, target) {
    if (target) send('queueMove', { index: entry.index, id: entry.song.id, to: target.index, targetId: target.song.id });
  }

  function queueRowStyle(position) {
    if (!drag) return undefined;
    if (position === drag.from) return { transform: `translateY(${drag.dy}px)`, zIndex: 2 };
    if (drag.from < drag.over && position > drag.from && position <= drag.over) return { transform: `translateY(${-drag.rowH}px)` };
    if (drag.over < drag.from && position >= drag.over && position < drag.from) return { transform: `translateY(${drag.rowH}px)` };
    return undefined;
  }

  // 제목만 길면 한 방향으로 계속 흘려 보여준다. 가수와 재생시간은 고정 열에 둔다 (내용이 바뀐 행만 측정한다).
  function measureMarquee(el) {
    if (!el) return;
    const text = el.firstElementChild?.textContent || '';
    if (el.dataset.mqText === text) return;
    const box = el.parentElement;
    if (!box || !box.clientWidth || !el.scrollWidth) return;
    el.dataset.mqText = text;
    el.classList.remove('mq-on');
    el.style.animationDuration = '';
    const contentW = el.scrollWidth;
    if (contentW > box.clientWidth + 4) {
      el.style.animationDuration = `${Math.max(3, contentW / 45).toFixed(1)}s`;
      el.classList.add('mq-on');
    }
  }

  return <Sheet title={title} close={close} back={back} className={view === 'list' ? 'queue-sheet' : ''}>
    {view === 'list' && <>
      {entries.length > 0 && <>
        <div className="queue-summary">
          <strong>{term ? '검색 결과 ' + queue.length + '곡' : entries.length + '곡'}</strong>
          {!term && total > 0 && <span>총 {durationText(Math.floor(total / 1000))}</span>}
          {live && shuffle && <span>셔플 켜짐</span>}
        </div>
        <div className="queue-find">
          <label className="library-search">
            <Search size={17}/><input aria-label="대기열 검색" type="search" value={query}
              placeholder="곡명 · 가수 · 초성" onChange={e => setQuery(e.target.value)}
              onKeyDown={e => { if (e.key === 'Enter' && !e.nativeEvent.isComposing) e.currentTarget.blur(); }}/>
          </label>
          {current && <button aria-label="현재 곡으로 이동" onClick={locate}>
            <LocateFixed size={16}/> {live ? '현재 곡' : '마지막 곡'}
          </button>}
        </div>
        <div className="queue-tools">
          {saved && <button disabled={!ready} onClick={() => send('playToggle')}><Play size={15}/>이어 듣기</button>}
          <button onClick={() => { setName(''); setView('save'); }}><ListPlus size={16}/>목록 저장</button>
          {live && current && entries.length > 1 && <button onClick={() => setView('keep')}>
            <ListMinus size={16}/>현재 곡만 남기기
          </button>}
        </div>
      </>}
      {undo && <button className="queue-undo" onClick={() => send('queueUndo')}>
        <Undo2 size={16}/>{undo} 되돌리기
      </button>}
      {!entries.length ? <div className="queue-empty"><p>대기열이 비어 있습니다.</p>
        <button onClick={() => { close(); navigate('playlist'); }}>보관함에서 곡 찾기</button></div>
        : !queue.length ? <p className="queue-empty">일치하는 곡이 없습니다.</p>
        : <ol className="player-queue" aria-label="대기열 곡 목록" ref={queueListRef}>
          {queue.map((entry, position) => {
            const { song, index } = entry;
            const here = index === selected;
            const target = { index, id: song.id };
            return <li key={index + ':' + song.id} value={index + 1}
              className={drag?.from === position ? 'dragging' : undefined} style={queueRowStyle(position)}>
              {live && !term && entries.length > 1 ? <button type="button" className="queue-drag"
                aria-label={song.title + ' 드래그하여 순서 변경'}
                onPointerDown={e => startQueueDrag(e, entry, position)}
                onPointerMove={moveQueueDrag} onPointerUp={endQueueDrag} onPointerCancel={cancelQueueDrag}
                onKeyDown={e => {
                  const step = e.key === 'ArrowDown' ? 1 : e.key === 'ArrowUp' ? -1 : 0;
                  if (!step || !queue[position + step]) return;
                  e.preventDefault();
                  move(entry, queue[position + step]);
                }}>
                <Menu size={16}/><small>{index + 1}</small>
              </button> : <span className="queue-number">{index + 1}</span>}
              <button type="button" className="queue-jump" aria-current={here || undefined} disabled={!ready}
                aria-label={(index + 1) + '번 ' + song.title + ' 재생'}
                onClick={() => send(live ? 'playJump' : 'playSavedIndex', target)}>
                <Cover song={song} className="song-cover"/>
                <span className="queue-line">
                  <span className="queue-marquee" ref={measureMarquee}>
                    <span>{song.title}</span><span aria-hidden="true">{song.title}</span>
                  </span>
                  <small>{song.artist || '가수 미상'}</small>
                </span>
                {here ? <AudioLines size={17} aria-hidden="true"/> : song.duration > 0 &&
                  <span className="queue-duration">{durationText(Math.floor(song.duration / 1000))}</span>}
              </button>
              {live && <button type="button" className="queue-remove" aria-label={song.title + ' 대기열에서 제거'}
                onClick={() => send('queueRemove', target)}><X size={16}/></button>}
            </li>;
          })}
        </ol>}
    </>}
    {view === 'save' && <form className="tag-edit-card" aria-label="대기열을 플레이리스트로 저장"
      onSubmit={e => {
        e.preventDefault();
        if (!name.trim() || !unique.size) return;
        send('saveQueuePlaylist', { name: name.trim(), ids: [...unique] });
        setView('list');
      }}>
      <p>전체 대기열에서 중복을 제외한 {unique.size}곡을 저장합니다.</p>
      <label>플레이리스트 이름
        <input value={name} maxLength={80} autoFocus placeholder="예를 들어 퇴근길" onChange={e => setName(e.target.value)}/>
      </label>
      <div className="exit-actions">
        <button type="button" onClick={back}>취소</button>
        <button type="submit" className="exit-confirm" disabled={!name.trim() || !unique.size}>저장</button>
      </div>
    </form>}
    {view === 'keep' && <>
      <p>‘{current?.song.title}’ 외 {Math.max(0, entries.length - 1)}곡을 대기열에서 뺍니다. 보관함과 파일은 유지됩니다.</p>
      <div className="exit-actions">
        <button onClick={back}>취소</button>
        <button className="exit-confirm" disabled={!current || !live || entries.length < 2} onClick={() => {
          send('queueKeepCurrent', { id: current.song.id, index: current.index });
          setQuery('');
          setView('list');
        }}>현재 곡만 남기기</button>
      </div>
    </>}
  </Sheet>;
});
