import { useLayoutEffect, useRef, useState } from 'react';
import { ArrowLeft, Check, Heart, Image, ListPlus, ListEnd, MinusCircle, Pencil, Plus, Search, Trash2, X } from 'lucide-react';
import { Cover, durationText, send } from './music-ui';
import { useBack } from './navigation';

export function Sheet({ title, close, back, children, className = '' }) {
  const dialog = useRef(null);
  const drag = useRef(null);
  useBack(back || close, true, 80);
  useLayoutEffect(() => {
    const el = dialog.current;
    el.showModal();
    return () => el.close();
  }, []);
  useLayoutEffect(() => { dialog.current.scrollTop = 0; }, [title]);

  return <dialog ref={dialog} className={'sheet ' + className} aria-label={title}
    onCancel={e => { e.preventDefault(); (back || close)(); }}
    onClick={e => { if (e.target === dialog.current && e.clientY < e.target.getBoundingClientRect().top) close(); }}>
    <header onPointerDown={e => {
      if (e.target.closest('button')) return;
      drag.current = e.clientY;
      e.currentTarget.setPointerCapture(e.pointerId);
    }} onPointerCancel={() => { drag.current = null; }} onPointerUp={e => {
      if (drag.current !== null && e.clientY - drag.current > 65) close();
      drag.current = null;
    }}>
      {back && <button className="round-btn" aria-label="뒤로" onClick={back}><ArrowLeft/></button>}
      <h2>{title}</h2>
      <button className="round-btn" aria-label="닫기" onClick={close}><X/></button>
    </header>
    <div className="sheet-body" key={title}>{children}</div>
  </dialog>;
}

export function PlaylistPicker({ ids, playlists, close }) {
  const [name, setName] = useState('');
  return <>
    <form className="sheet-create" onSubmit={e => {
      e.preventDefault();
      if (!name.trim() || !ids.length) return;
      send('savePlaylist', { id: '', name: name.trim(), tracks: ids });
      close();
    }}>
      <input aria-label="새 플레이리스트 이름" placeholder="새 플레이리스트 이름" value={name} maxLength={80}
        onChange={e => setName(e.target.value)}/>
      <button className="round-btn" disabled={!name.trim() || !ids.length} aria-label="생성하고 추가"><Plus/></button>
    </form>
    <div className="sheet-menu">{playlists.map(list => {
      const existing = new Set(list.tracks);
      const missing = ids.filter(id => !existing.has(id));
      return <button key={list.id} disabled={!missing.length} onClick={() => {
        send('addToPlaylistBatch', { playlistId: list.id, ids: missing });
        close();
      }}>
        {missing.length ? <Plus/> : <Check/>}{list.name}
        {!missing.length ? ' · 추가됨' : ids.length > 1 ? ' · ' + missing.length + '곡 추가' : ''}
      </button>;
    })}</div>
  </>;
}

export function QueueNote({ playback }) {
  if (!playback.ready) return null;
  const empty = !playback.id && !playback.savedQueue?.length;
  const ordered = playback.shuffle || playback.repeat === 1;
  if (playback.id && !ordered) return null;
  return <p className="queue-note">
    {empty && '대기열이 비어 있어 예약하면 바로 재생됩니다.'}
    {!empty && !playback.id && '이전 대기열에 예약하고 일시정지 상태를 유지합니다.'}
    {ordered && ' 예약하면 셔플과 한 곡 반복이 해제됩니다.'}
  </p>;
}

const titles = { main: '곡 상세', list: '플레이리스트에 추가', edit: '곡 정보와 가사', remove: '보관함에서 제외', delete: '파일 삭제' };

export function SongSheet({ song, library, state, close, playback }) {
  const [view, setView] = useState('main');
  const { id, title, artist = '', album = '' } = song;
  const [draft, setDraft] = useState({ id, title, artist, album });
  const [searched, setSearched] = useState(false);
  const favorite = library.favorites.includes(id);
  const back = () => setView('main');
  function perform(action, data = { id }) {
    send(action, data);
    close();
  }

  return <Sheet title={titles[view]} back={view === 'main' ? null : back} close={close}>
    <div className="sheet-track">
      <Cover song={song} eager />
      <div>
        <strong>{title}</strong>
        <p>{[artist || '가수 미상', album].filter(Boolean).join(' · ')}</p>
        <small>{song.duration > 0 && durationText(Math.floor(song.duration / 1000)) + ' · '}재생 {song.playCount || 0}회</small>
      </div>
      {view === 'main' && <button aria-label={favorite ? '즐겨찾기 해제' : '즐겨찾기에 추가'} aria-pressed={favorite}
        className="round-btn" onClick={() => send('favorite', { id })}><Heart fill={favorite ? 'currentColor' : 'none'}/></button>}
    </div>
    {view === 'main' && <div className="sheet-menu">
      <button disabled={!playback.ready} onClick={() => perform('queueNext')}><ListPlus/>다음에 재생</button>
      <button disabled={!playback.ready} onClick={() => perform('queueLast')}><ListEnd/>맨 뒤에 예약</button>
      <QueueNote playback={playback}/>
      <button onClick={() => setView('list')}><ListPlus/>플레이리스트에 추가</button>
      <button onClick={() => setView('edit')}><Pencil/>태그 수정 · 가사 찾기</button>
      <button onClick={() => perform('pickCover')}><Image/>커버 변경</button>
      <hr/>
      <button onClick={() => setView('remove')}><MinusCircle/>보관함에서 제외</button>
      <button className="danger" onClick={() => setView('delete')}><Trash2/>파일 삭제</button>
    </div>}
    {view === 'list' && <PlaylistPicker ids={[id]} playlists={library.playlists} close={close}/>}
    {view === 'edit' && <form className="tag-edit-card" onSubmit={e => {
      e.preventDefault();
      if (draft.title.trim()) perform('updateTags', draft);
    }}>
      {Object.entries({ title: '곡명', artist: '가수', album: '앨범' }).map(([field, label]) =>
        <label key={field}>{label}<input value={draft[field]} maxLength={500} required={field === 'title'}
          onChange={e => { setSearched(false); setDraft({ ...draft, [field]: e.target.value }); }}/></label>)}
      <div className="exit-actions">
        <button type="button" disabled={state.lyricsSearching || !draft.title.trim()}
          onClick={() => { setSearched(true); send('searchLyrics', draft); }}>
          <Search size={16}/> {state.lyricsSearching ? '검색 중…' : '가사 찾기'}
        </button>
        <button type="submit" disabled={!draft.title.trim()} className="exit-confirm">태그 저장</button>
      </div>
      {searched && !state.lyricsSearching && state.lyricsCandidates &&
        <div className="lyrics-candidates">
          {state.lyricsCandidates.length === 0 && <p className="lyrics-none">일치하는 가사가 없습니다.</p>}
          {state.lyricsCandidates.map(item =>
            <button type="button" key={item.id} className="lyrics-candidate"
              onClick={() => perform('applyLyrics', { id, candidateId: item.id })}>
              <span className="entry-text">
                <span className="entry-title">{item.title}</span>
                <span className="entry-meta">{item.artist}{item.duration > 0 && ' · ' + durationText(item.duration)}</span>
              </span>
              {item.synced && <span className="sync-badge">싱크</span>}
            </button>)}
        </div>}
    </form>}
    {(view === 'remove' || view === 'delete') && <>
      <p>{view === 'delete' ? '기기에서 이 음악 파일을 영구 삭제합니다. 이 작업은 되돌릴 수 없습니다.' :
        '이 곡을 보관함에서 제외합니다. 기기의 음악 파일은 그대로 남습니다.'}</p>
      <div className="exit-actions">
        <button onClick={back}>취소</button>
        {view === 'delete' ? <button className="delete-confirm-btn" onClick={() => perform('deleteSongFile')}>영구 삭제</button>
          : <button className="exit-confirm" onClick={() => perform('removeTrack')}>제외</button>}
      </div>
    </>}
  </Sheet>;
}
