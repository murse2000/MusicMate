import { useLayoutEffect, useRef, useState } from 'react';
import { ArrowLeft, Check, Heart, Image, ListPlus, ListEnd, MinusCircle, Pencil, Plus, Search, Trash2, X } from 'lucide-react';
import { Cover, durationText, send } from './music-ui';
import { useBack } from './navigation';

export function Sheet({ title, close, back, children }) {
  const dialog = useRef(null);
  const drag = useRef(null);
  useBack(back || close, true, 80);
  useLayoutEffect(() => {
    const el = dialog.current;
    el.showModal();
    return () => el.close();
  }, []);
  useLayoutEffect(() => { dialog.current.scrollTop = 0; }, [title]);

  return <dialog ref={dialog} className="sheet" aria-label={title}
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

const titles = { main: '곡 상세', list: '플레이리스트에 추가', edit: '곡 정보와 가사', remove: '보관함에서 제외', delete: '파일 삭제' };

export function SongSheet({ song, library, state, close }) {
  const [view, setView] = useState('main');
  const { id, title, artist = '', album = '' } = song;
  const [draft, setDraft] = useState({ id, title, artist, album });
  const [name, setName] = useState('');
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
      <button onClick={() => perform('queueNext')}><ListEnd/>다음에 재생</button>
      <button onClick={() => setView('list')}><ListPlus/>플레이리스트에 추가</button>
      <button onClick={() => setView('edit')}><Pencil/>태그 수정 · 가사 찾기</button>
      <button onClick={() => perform('pickCover')}><Image/>커버 변경</button>
      <hr/>
      <button onClick={() => setView('remove')}><MinusCircle/>보관함에서 제외</button>
      <button className="danger" onClick={() => setView('delete')}><Trash2/>파일 삭제</button>
    </div>}
    {view === 'list' && <>
      <form className="sheet-create" onSubmit={e => {
        e.preventDefault();
        if (name.trim()) perform('savePlaylist', { id: '', name: name.trim(), tracks: [id] });
      }}>
        <input aria-label="새 플레이리스트 이름" placeholder="새 플레이리스트 이름" value={name} maxLength={80} onChange={e => setName(e.target.value)}/>
        <button className="round-btn" disabled={!name.trim()} aria-label="생성하고 추가"><Plus/></button>
      </form>
      <div className="sheet-menu">{library.playlists.map(list => {
        const added = list.tracks.includes(id);
        return <button key={list.id} disabled={added} onClick={() => perform('addToPlaylist', { id: list.id, song: id })}>
          {added ? <Check/> : <Plus/>}{list.name}{added && ' · 추가됨'}
        </button>;
      })}</div>
    </>}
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
