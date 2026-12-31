import { memo, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowDown, ArrowLeft, ArrowUp, Check, ChevronDown, ChevronRight, Disc3, Ellipsis, Heart, LayoutGrid, List, ListEnd, ListMusic, ListPlus, Shuffle,
  Music2, Pencil, Play, Plus, Search, Sparkles, Trash2, UserRound, X,
} from 'lucide-react';
import { Cover, durationText, send } from './music-ui';
import { useBack, usePagePosition, rememberPage, resetPage } from './navigation';
import { Sheet, PlaylistPicker, QueueNote } from './song-sheet';
import { includes, matchesSong, selectedTrackIds, toggleVisible } from './music-filter';
import { PersonalMix } from './personal-mix';
import { GlassButton } from './vendor/liquid-glass/glass-button';

const filters = [
  ['all', '전체 곡'], ['playlists', '플레이리스트'], ['smart', '스마트'], ['favorites', '즐겨찾기'], ['recent', '최근 재생'], ['frequent', '자주 듣는 곡'], ['artist', '가수'], ['album', '앨범'],
];
const SORTS = [
  ['default', '기본순'], ['title', '제목순'], ['artist', '가수순'], ['added', '최근 추가순'], ['played', '최근 재생순'],
];
const SMART_LISTS = [
  ['no_lyrics', '가사 없는 곡'],
  ['needs_encode', '음질·음량 설정이 다른 곡'],
  ['recent_added', '최근 7일 추가'],
  ['never_played', '한 번도 안 들은 곡'],
  ['played_10plus', '10회 이상 재생'],
];

function matchesSmart(song, rule) {
  if (rule === 'no_lyrics') return !song.lyrics && !song.synced;
  if (rule === 'needs_encode') return Boolean(song.needsEncode);
  if (rule === 'recent_added') return (song.addedAt || 0) >= Date.now() - 7 * 24 * 60 * 60 * 1000;
  if (rule === 'never_played') return !song.playCount && !song.lastPlayedAt;
  if (rule === 'played_10plus') return (song.playCount || 0) >= 10;
  return true;
}
const titleCollator = new Intl.Collator('ko', { numeric: true, sensitivity: 'base' });

function sortSongs(list, mode) {
  if (mode === 'default') return list;
  const sorted = list.slice();
  if (mode === 'title') {
    sorted.sort((a, b) => titleCollator.compare(a.title || '', b.title || ''));
  } else if (mode === 'artist') {
    sorted.sort((a, b) => titleCollator.compare(a.artist || '', b.artist || '')
      || titleCollator.compare(a.title || '', b.title || ''));
  } else if (mode === 'added') {
    sorted.sort((a, b) => (b.addedAt || 0) - (a.addedAt || 0) || titleCollator.compare(a.title || '', b.title || ''));
  } else if (mode === 'played') {
    sorted.sort((a, b) => (b.lastPlayedAt || 0) - (a.lastPlayedAt || 0) || titleCollator.compare(a.title || '', b.title || ''));
  }
  return sorted;
}

function LibraryView({ active, library, playback, savedPlaylist, inspect, bulkLyrics }) {
  const [category, setCategory] = useState('all');
  const [grid, setGrid] = useState(() => localStorage.libraryView !== 'list');
  const [showAlbums, setShowAlbums] = useState(() => localStorage.recentAlbums
    ? localStorage.recentAlbums === 'show' : window.innerHeight > 680);
  const [manage, setManage] = useState(false);
  const [jump, setJump] = useState(false);
  const recentOffset = useRef(0);
  const songList = useRef(null);
  const [filtersByPage, setFilters] = useState({});
  const [detail, setDetail] = useState(null);
  const [editing, setEditing] = useState(null);
  const [selecting, setSelecting] = useState(false);
  const [selected, setSelected] = useState(new Set());
  const [batchPanel, setBatchPanel] = useState('');
  const [batchTags, setBatchTags] = useState({ artist: '', album: '' });
  const { songs, playlists, favorites } = library;
  const songMap = useMemo(() => new Map(songs.map((song) => [song.id, song])), [songs]);
  const browseLists = [...(library.automatic || []), ...playlists];
  const list = detail?.type === 'playlist' ? browseLists.find((entry) => entry.id === detail.id) : null;
  const automatic = list?.id.startsWith('chart-');
  const activeDetail = detail && (detail.type !== 'playlist' || list);
  const favoritesSet = useMemo(() => new Set(favorites), [favorites]);
  const page = 'library:' + (activeDetail ? detail.type + ':' + detail.id : category);
  const { query = '', sort = 'default', words = false } = filtersByPage[page] || {};
  const updateFilters = values => setFilters(all => ({ ...all, [page]: { ...all[page], ...values } }));
  usePagePosition(editing ? 'editor' : page, active);
  useBack(() => {
    if (batchPanel) setBatchPanel('');
    else if (editing) setEditing(null);
    else if (selecting) exitSelecting();
    else if (query) updateFilters({ query: '' });
    else if (activeDetail) leaveGroup();
    else if (category !== 'all') selectCategory('all');
    else return false;
  }, active, batchPanel || editing || selecting ? 50 : 0);
  const recentAlbums = useMemo(() => {
    const albums = new Map();
    for (const song of songs) {
      if (song.album && song.lastPlayedAt > (albums.get(song.album)?.lastPlayedAt || 0)) albums.set(song.album, song);
    }
    return [...albums.values()].sort((a,b) => b.lastPlayedAt - a.lastPlayedAt).slice(0, 10);
  }, [songs]);
  const term = query.trim().toLocaleLowerCase('ko');

  useEffect(() => {
    if (!savedPlaylist) return;
    setEditing(null);
    setFilters(all => ({ ...all, ['library:playlist:' + savedPlaylist.id]: {} }));
    resetPage('library:playlist:' + savedPlaylist.id);
    setCategory('playlists');
    setDetail({ type: 'playlist', id: savedPlaylist.id });
  }, [savedPlaylist]);

  function exitSelecting() {
    setSelecting(false);
    setSelected(new Set());
    setBatchPanel('');
  }

  function startSelecting() {
    setSelecting(true);
    setSelected(new Set());
    setBatchPanel('');
  }

  function toggleSelected(id) {
    setSelected((current) => {
      const next = new Set(current);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  function leaveGroup() {
    rememberPage();
    exitSelecting();
    setDetail(null);
  }

  function selectCategory(next) {
    leaveGroup();
    setCategory(next);
  }

  function selectDetail(type, id) {
    rememberPage();
    exitSelecting();
    setDetail({ type, id });
  }

  function editPlaylist(value) {
    rememberPage();
    resetPage('editor');
    setManage(false);
    setEditing(value || { id: '', name: '', tracks: [] });
  }

  useEffect(() => {
    if (!selecting) return;
    setSelected((current) => {
      const live = new Set(songs.map((song) => song.id));
      const next = new Set([...current].filter((id) => live.has(id)));
      return next.size === current.size ? current : next;
    });
  }, [songs, selecting]);

  const [hits,setHits] = useState(null);
  useEffect(() => {
    setHits(null);
    if (!words || !term) return;
    window.wordResults = data => {
      const result = JSON.parse(data);
      if (result.term === term) setHits(new Set(result.ids));
    };
    const timer = setTimeout(() => send('words',{term}),350);
    return () => { clearTimeout(timer); window.wordResults = () => {}; };
  },[term,words,songs.length]);
  if (editing) return <PlaylistEditor active={active} value={editing} setValue={setEditing} songs={songs} songMap={songMap}
    onCancel={() => setEditing(null)} />;

  const grouped = !activeDetail && (category === 'artist' || category === 'album');
  const groupedPlaylists = !activeDetail && category === 'playlists';
  const smartGroups = !activeDetail && category === 'smart';
  const scopedTracks = list ? list.tracks.map((id) => songMap.get(id)).filter(Boolean)
    : activeDetail && detail.type === 'smart' ? songs.filter((song) => matchesSmart(song, detail.id))
    : activeDetail ? songs.filter((song) => song[detail.type] === detail.id)
    : category === 'favorites' ? favorites.map((id) => songMap.get(id)).filter(Boolean)
    : category === 'recent' ? songs.filter((song) => song.lastPlayedAt > 0)
      .slice().sort((a, b) => b.lastPlayedAt - a.lastPlayedAt)
    : category === 'frequent' ? songs.filter((song) => song.playCount > 0)
      .slice().sort((a, b) => b.playCount - a.playCount || b.lastPlayedAt - a.lastPlayedAt)
    : songs;
  const sortedTracks = automatic ? scopedTracks : sortSongs(scopedTracks, sort);
  const visible = sortedTracks.filter(song => words && term ? hits?.has(song.id) : matchesSong(song, term));
  const searchingLyrics = words && term && !hits;
  const smartTitle = activeDetail && detail.type === 'smart'
    ? (SMART_LISTS.find(([key]) => key === detail.id)?.[1] || detail.id) : '';
  const title = list?.name ?? (activeDetail ? smartTitle || detail.id || unknown(detail.type) : '보관함');
  const showSort = !automatic && !grouped && !groupedPlaylists && !smartGroups && songs.length > 1;
  const canSelect = !grouped && !groupedPlaylists && !smartGroups && scopedTracks.length > 0;
  const initials = new Map();
  if (showSort && (sort === 'title' || sort === 'artist') && visible.length >= 10) {
    visible.forEach((song, index) => {
      const first = (song[sort] || '').trim()[0] || '#';
      const letter = /[가-힣]/.test(first) ? 'ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ'[Math.floor((first.charCodeAt(0) - 44032) / 588)]
        : /[a-z]/i.test(first) ? first.toUpperCase() : '#';
      if (!initials.has(letter)) initials.set(letter, index);
    });
  }
  function manageLibrary(command, data) {
    setManage(false);
    send(command, data);
  }
  const selectedIds = selectedTrackIds(sortedTracks, selected);
  const selectedVisible = selecting ? visible.filter(song => selected.has(song.id)).length : 0;
  const hiddenCount = selectedIds.length - selectedVisible;
  const visibleSelectedAll = visible.length > 0 && visible.every((song) => selected.has(song.id));
  const allFavorite = selected.size > 0 && selectedIds.every((id) => favoritesSet.has(id));

  function play(id, mode = automatic ? 'ranked' : 'row') {
    // Send a snapshot. Rebuilding the scope natively loses search, sorting and lyrics filters.
    send('playCollection', { ids: visible.map(song => song.id), id, mode });
  }

  function playSelected(mode) {
    if (!selectedIds.length || !playback.ready) return;
    if (mode === 'next' || mode === 'last') {
      send(mode === 'next' ? 'queueNext' : 'queueLast', { ids: selectedIds });
    } else {
      send('playCollection', { ids: selectedIds, mode });
    }
    exitSelecting();
  }

  function batchFavorite() {
    send('setFavoritesBatch', { ids: selectedIds, favorite: !allFavorite });
    exitSelecting();
  }

  return (
    <section className="playlist-page library-page" aria-labelledby="playlist-title">
      {activeDetail && <button type="button" className="library-back" onClick={leaveGroup}>
        <ArrowLeft size={19}/> {filters.find(item => item[0] === category)?.[1]}
      </button>}
      <div className="playlist-heading">
        <div><h1 id="playlist-title">{title}</h1><p>{activeDetail ? scopedTracks.length : songs.length}곡</p></div>
        {!activeDetail && <>
          <button className="import-music" onClick={() => send('pickMp3')}><Plus size={18}/>MP3 추가</button>
          <button className="round-btn" aria-label="보관함 관리" onClick={() => setManage(true)}><Ellipsis/></button>
        </>}
        {list && !automatic && <button className="import-music" onClick={() => editPlaylist({ ...list })}><Pencil size={16}/>편집</button>}
      </div>
      {(songs.length > 0 || browseLists.length > 0) && <div className="library-find">
        <label className="library-search">
          <Search size={18}/><input type="search" aria-label="보관함 검색"
            placeholder={grouped || groupedPlaylists || smartGroups ? '이름 검색' : words ? '저장된 가사 검색' : '곡명 · 가수 · 초성 검색'}
            value={query} onChange={e => updateFilters({ query: e.target.value })}/>
        </label>
        {canSelect && <button className="select-toggle" aria-pressed={words} onClick={() => updateFilters({ words: !words })}>
          {words && term && !hits ? '검색 중' : '가사'}</button>}
        {initials.size > 1 && !selecting && <button className="select-toggle" aria-label="초성 바로가기" onClick={() => setJump(true)}>ㄱ–ㅎ</button>}
      </div>}
      {!activeDetail && <div ref={el => {
        if (el && !el.dataset.restored && active) {
          el.dataset.restored = 'true';
          const current = el.querySelector('[aria-pressed=true]');
          if (current) el.scrollLeft = current.offsetLeft - el.offsetLeft - 16;
        }
      }} className="library-categories" role="group" aria-label="음원 분류">
        {filters.map(([value, label]) => <button key={value} type="button" aria-pressed={category === value}
          onClick={e => {
            const el = e.currentTarget;
            const rect = el.getBoundingClientRect();
            const parent = el.parentElement.getBoundingClientRect();
            if (rect.right > parent.right - 8) el.parentElement.scrollLeft += rect.right - parent.right + 16;
            else if (rect.left < parent.left + 8) el.parentElement.scrollLeft -= parent.left - rect.left + 16;
            selectCategory(value);
          }}>{label}</button>)}
      </div>}
      {active && !activeDetail && category === 'all' && !term && !selecting && <PersonalMix songMap={songMap} currentId={playback.id}/>}
      {!activeDetail && category === 'all' && !term && !selecting && recentAlbums.length > 0 &&
        <section className="recent-albums" aria-label="최근 들은 앨범">
          <h2><button aria-expanded={showAlbums} onClick={() => {
            localStorage.recentAlbums = !showAlbums ? 'show' : 'hide';
            setShowAlbums(!showAlbums);
          }}>최근 들은 앨범<ChevronDown size={16}/></button></h2>
          <div hidden={!showAlbums} ref={el => {
            if (el && el.scrollLeft !== recentOffset.current) el.scrollLeft = recentOffset.current;
          }} onScroll={e => { recentOffset.current = e.target.scrollLeft; }}>{recentAlbums.map(song => <button key={song.id} onClick={() => selectDetail('album', song.album)}>
            <Cover song={song}/><span>{song.album}</span>
          </button>)}</div>
        </section>}
      {(grouped || groupedPlaylists) && <div className="library-toolbar">
        {groupedPlaylists && <button className="import-music" onClick={() => editPlaylist()}><Plus size={16}/>새 플레이리스트</button>}
        <button className="round-btn" aria-label={grid ? '목록으로 보기' : '격자로 보기'}
          onClick={() => { localStorage.libraryView = grid ? 'list' : 'grid'; setGrid(!grid); }}>
          {grid ? <List/> : <LayoutGrid/>}
        </button>
      </div>}
      {(showSort || canSelect) && !selecting && <div className="library-toolbar">
        <strong>{term ? '검색 결과' : activeDetail ? '수록곡' : filters.find(item => item[0] === category)?.[1]} {visible.length}곡</strong>
        {showSort && <select aria-label="정렬" value={sort} onChange={e => updateFilters({ sort: e.target.value })}>
          {SORTS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>}
        {canSelect && <button className="select-toggle" disabled={!visible.length} onClick={startSelecting}>선택</button>}
      </div>}
      {active && jump && <Sheet title="초성 바로가기" close={() => setJump(false)}>
        <div className="letter-index">{[...initials].map(([label,index]) =>
          <button key={label} onClick={() => {
            setJump(false);
            requestAnimationFrame(() => songList.current?.children[index]?.scrollIntoView({ block: 'start' }));
          }}>{label}</button>)}</div>
      </Sheet>}
      {active && manage && <Sheet title="보관함 관리" close={() => setManage(false)}>
        <div className="sheet-menu">
          <button onClick={() => editPlaylist()}><ListPlus/>새 플레이리스트</button>
          {bulkLyrics?.running ? <button onClick={() => send('cancelBulkLyrics')}>
            <X/>가사 찾기 중지 ({bulkLyrics.done}/{bulkLyrics.total}곡)</button>
            : songs.some(song => !song.synced) && <button onClick={() => send('bulkLyrics')}><Search/>
              가사 일괄 찾기 ({songs.filter(song => !song.synced).length}곡)</button>}
          <hr/>
          <button onClick={() => manageLibrary('importLibrary')}><ArrowDown/>백업 가져오기</button>
          <button onClick={() => manageLibrary('exportLibrary')}><ArrowUp/>백업 내보내기</button>
          <button onClick={() => manageLibrary('importM3u')}><ArrowDown/>M3U 가져오기</button>
          <button onClick={() => manageLibrary('exportM3u', { playlistId: '' })}><ArrowUp/>전체 M3U 내보내기</button>
        </div>
      </Sheet>}
      {bulkLyrics?.running && <button className="text-button" onClick={() => setManage(true)}>
        {bulkLyrics.done}/{bulkLyrics.total}곡 가사 찾는 중…</button>}
      {canSelect && !selecting && visible.length > 0 && !searchingLyrics && <div className="collection-play">
        <button disabled={!playback.ready} onClick={() => play(visible[0].id, 'order')}>
          <Play size={16} fill="currentColor"/> {term ? '검색 결과 재생' : '전체 재생'}
        </button>
        {visible.length > 1 && <button disabled={!playback.ready} onClick={() => play(visible[0].id, 'shuffle')}>
          <Shuffle size={16}/> 셔플 재생
        </button>}
      </div>}
      {list && !automatic && <div className="playlist-export-row">
        <button type="button" className="text-button" onClick={() => send('exportM3u', { playlistId: list.id })}>
          이 플레이리스트 M3U 내보내기
        </button>
      </div>}
      {playback.message && <p className="playlist-message" role="status">{playback.message}</p>}

      {selecting && (
        <section className="panel select-bar" aria-label="선택한 곡 작업">
          <div className="select-bar-head">
            <strong>{selectedIds.length}곡 선택</strong>
            <div className="select-bar-links">
              <button type="button" className="text-button" disabled={!visible.length}
                onClick={() => setSelected(current => toggleVisible(current, visible))}>
                {visibleSelectedAll ? (term ? '결과 해제' : '선택 해제') : (term ? '결과 선택' : '전체 선택')}
              </button>
              <button type="button" className="text-button" onClick={exitSelecting}>완료</button>
            </div>
          </div>
          {hiddenCount > 0 && <small>다른 검색에서 고른 {hiddenCount}곡도 포함됩니다.</small>}
          <div className="collection-play batch-play">
            <button disabled={!playback.ready || !selectedIds.length} onClick={() => playSelected('order')}>
              <Play size={15} fill="currentColor"/> 선택 재생
            </button>
            <button disabled={!playback.ready || !selectedIds.length} onClick={() => playSelected('next')}>
              <ListPlus size={16}/> 다음에 재생
            </button>
            <button aria-label="선택한 곡 더보기" disabled={!selectedIds.length} onClick={() => setBatchPanel('menu')}>
              <Ellipsis size={20}/>
            </button>
          </div>
          {selectedIds.length > 0 && <QueueNote playback={playback}/>}
        </section>
      )}
      {active && batchPanel === 'menu' && <Sheet title={selectedIds.length + '곡 선택'} close={() => setBatchPanel('')}>
        <div className="sheet-menu">
          <button disabled={!playback.ready} onClick={() => playSelected('shuffle')}><Shuffle/>선택곡 셔플 재생</button>
          <button disabled={!playback.ready} onClick={() => playSelected('last')}><ListEnd/>맨 뒤에 예약</button>
          <QueueNote playback={playback}/>
          <button onClick={() => setBatchPanel('playlist')}><ListMusic/>플레이리스트에 추가</button>
          <button onClick={batchFavorite}><Heart/>{allFavorite ? '즐겨찾기 해제' : '즐겨찾기 추가'}</button>
          <button onClick={() => { setBatchTags({ artist: '', album: '' }); setBatchPanel('tags'); }}><Pencil/>태그 수정</button>
          <button onClick={() => { send('reencodeBatch', { ids: selectedIds }); exitSelecting(); }}><Disc3/>다시 변환</button>
          <hr/>
          <button className="danger" onClick={() => setBatchPanel('delete')}><Trash2/>파일 삭제</button>
        </div>
      </Sheet>}

      {grouped ? <GroupList grid={grid} type={category} songs={songs} term={term} select={selectDetail} />
        : groupedPlaylists ? <GroupButtons grid={grid}
          groups={browseLists.filter((entry) => includes(entry.name, term)).map((entry) => ({
            id: entry.id, title: entry.name, count: entry.tracks.length, cover: songMap.get(entry.tracks[0]), covers: entry.tracks.slice(0, 4).map(id => songMap.get(id)).filter(Boolean),
          }))}
          empty={term ? '일치하는 플레이리스트가 없습니다.' : '새 플레이리스트에 원하는 곡을 모아 보세요.'}
          icon={ListMusic} select={(id) => selectDetail('playlist', id)} />
        : smartGroups ? <GroupButtons
          groups={SMART_LISTS.filter(([,label]) => includes(label, term)).map(([id, label]) => ({ id, title: label, count: songs.filter((song) => matchesSmart(song, id)).length }))}
          empty={term ? '검색 결과가 없습니다.' : '곡을 저장하면 스마트 목록이 만들어집니다.'}
          icon={Sparkles} select={(id) => selectDetail('smart', id)} />
        : visible.length > 0 ? <ul ref={songList} className="panel song-list" aria-label="음원 목록">
          {visible.map((song) => <SongRow key={song.id} song={song} favorite={favoritesSet.has(song.id)}
            playing={playback.id === song.id && playback.playing} active={playback.id === song.id}
            enabled={Boolean(playback.ready)} inspect={inspect} play={play}
            selecting={selecting} selected={selected.has(song.id)} onToggleSelect={toggleSelected}
            onLongPress={target => { setSelecting(true); setSelected(new Set([target.id])); }} />)}
        </ul> : <LibraryEmpty text={searchingLyrics ? '저장된 가사를 검색하고 있습니다…' : term ? '검색 결과가 없습니다.'
          : activeDetail && detail.type === 'smart' ? '조건에 맞는 곡이 없습니다.'
          : category === 'favorites' ? '즐겨찾기에 넣은 곡이 없습니다.'
          : activeDetail ? '아직 이 목록에 저장된 곡이 없습니다.' : '다운로드한 MP3가 여기에 표시됩니다.'} />}

      {active && batchPanel === 'playlist' && <Sheet title={selectedIds.length + '곡을 플레이리스트에 추가'}
        close={() => setBatchPanel('')} back={() => setBatchPanel('menu')}>
        <PlaylistPicker playlists={playlists} ids={selectedIds} close={exitSelecting}/>
      </Sheet>}

      {batchPanel === 'tags' && (
        <form className="exit-overlay" aria-label="태그 일괄 수정" onClick={() => setBatchPanel('')}
          onSubmit={(event) => {
            event.preventDefault();
            if (batchTags.artist.trim() || batchTags.album.trim()) {
              send('updateTagsBatch', { ids: selectedIds, artist: batchTags.artist, album: batchTags.album });
              exitSelecting();
            }
          }}>
          <div className="exit-card tag-edit-card" onClick={(event) => event.stopPropagation()}>
            <h2>태그 일괄 수정</h2>
            <p>{selected.size}곡 · 빈 칸은 기존 값을 유지합니다. 재생 중인 곡은 제외됩니다.</p>
            <label>가수
              <input value={batchTags.artist} maxLength={500} placeholder="새 가수명"
                onFocus={(event) => setTimeout(() => event.target.scrollIntoView({ block: 'center' }), 350)}
                onChange={(event) => setBatchTags({ ...batchTags, artist: event.target.value })} />
            </label>
            <label>앨범
              <input value={batchTags.album} maxLength={500} placeholder="새 앨범명"
                onFocus={(event) => setTimeout(() => event.target.scrollIntoView({ block: 'center' }), 350)}
                onChange={(event) => setBatchTags({ ...batchTags, album: event.target.value })} />
            </label>
            <div className="exit-actions">
              <button type="button" onClick={() => setBatchPanel('')}>취소</button>
              <button type="submit" className="exit-confirm" disabled={!batchTags.artist.trim() && !batchTags.album.trim()}>적용</button>
            </div>
          </div>
        </form>
      )}

      {batchPanel === 'delete' && (
        <div className="exit-overlay" onClick={() => setBatchPanel('')}>
          <div className="exit-card" role="alertdialog" aria-modal="true" aria-label="파일 일괄 삭제 확인" onClick={(event) => event.stopPropagation()}>
            <span className="exit-icon danger-icon"><Trash2 size={22} aria-hidden="true" /></span>
            <h2>선택한 {selected.size}곡을 삭제할까요?</h2>
            <p>기기에서 파일을 완전히 삭제합니다. 재생 중인 곡은 제외됩니다.</p>
            <div className="exit-actions">
              <button type="button" onClick={() => setBatchPanel('')}>취소</button>
              <button type="button" className="delete-confirm-btn" onClick={() => {
                send('deleteSongsBatch', { ids: selectedIds });
                exitSelecting();
              }}>삭제</button>
            </div>
          </div>
        </div>
      )}
    </section>
  );
}

// 재생 위치 갱신(650ms/160ms)마다 숨겨진 라이브러리 목록 전체가 다시 그려지지 않도록
// 이 화면이 실제로 쓰는 값만 비교한다.
function sameLibraryProps(prev, next) {
  const a = prev.playback || {};
  const b = next.playback || {};
  const bulkA = prev.bulkLyrics || {};
  const bulkB = next.bulkLyrics || {};
  return prev.active === next.active && prev.library === next.library
    && a.shuffle === b.shuffle && a.repeat === b.repeat && a.savedQueue?.length === b.savedQueue?.length
    && a.id === b.id && a.playing === b.playing && a.ready === b.ready && a.message === b.message
    && prev.savedPlaylist === next.savedPlaylist
    && bulkA.running === bulkB.running && bulkA.done === bulkB.done && bulkA.total === bulkB.total;
}

export const Library = memo(LibraryView, sameLibraryProps);

function SongRow({ song, favorite, active, playing, enabled, inspect, play, onLongPress,
  selecting, selected, onToggleSelect }) {
  const pressTimer = useRef(null);
  const longPressed = useRef(false);

  useEffect(() => pressEnd, []);
  function pressStart() {
    longPressed.current = false;
    if (selecting) return;
    pressTimer.current = setTimeout(() => {
      longPressed.current = true;
      navigator.vibrate?.(15);
      onLongPress?.(song);
    }, 550);
  }

  function pressEnd() {
    if (pressTimer.current) {
      clearTimeout(pressTimer.current);
      pressTimer.current = null;
    }
  }

  return (
    <li className={`song-row ${selecting ? 'selecting' : ''} ${selected ? 'selected' : ''}`} data-active={active}>
      <button type="button" className="song-main" aria-current={active || undefined}
        aria-pressed={selecting ? selected : undefined} disabled={!enabled && !selecting}
        onPointerDown={pressStart} onPointerUp={pressEnd} onPointerLeave={pressEnd} onPointerCancel={pressEnd}
        onContextMenu={(event) => { event.preventDefault();
          pressEnd();
          if (!selecting && !longPressed.current) { longPressed.current = true; onLongPress(song); } }}
        onClick={() => {
          if (longPressed.current) { longPressed.current = false; return; }
          if (selecting) { onToggleSelect?.(song.id); return; }
          play(song.id);
        }}>
        {selecting && <span className={`select-check ${selected ? 'checked' : ''}`} aria-hidden="true">
          {selected && <Check size={14} strokeWidth={3} />}
        </span>}
        <span className="row-art"><Cover song={song} className="song-cover" />
          {playing && <span className="playing-marker"><span className="playing-bars" aria-label="재생 중"><i/><i/><i/></span></span>}
        </span>
        <span className="song-copy"><strong>{song.title}
          {song.synced ? <span className="lyrics-badge synced">싱크</span>
            : song.lyrics ? <span className="lyrics-badge">가사</span> : null}
        </strong>
          <small>{[song.artist, song.duration > 0 ? durationText(Math.floor(song.duration / 1000)) : ''].filter(Boolean).join(' · ') || 'MP3'}</small>
        </span>
      </button>
      {!selecting && <button type="button" className="row-action row-heart" aria-label={`${song.title} ${favorite ? '즐겨찾기 해제' : '즐겨찾기에 추가'}`}
        aria-pressed={favorite} onClick={() => send('favorite', { id: song.id })}><Heart size={17} fill={favorite ? 'currentColor' : 'none'} /></button>}
      {!selecting && <button type="button" className="row-action" aria-label={song.title + ' 곡 상세'}
        onClick={() => inspect(song.id)}><Ellipsis size={20}/></button>}
    </li>
  );
}

function GroupList({ grid, type, songs, term, select }) {
  const buckets = new Map();
  for (const song of songs) {
    const id = song[type];
    const group = buckets.get(id) ?? { id, title: id || unknown(type), count: 0, cover: song };
    group.count++;
    buckets.set(id, group);
  }
  const groups = [...buckets.values()].filter(({ title }) => includes(title, term))
    .sort((left, right) => titleCollator.compare(left.title, right.title));
  return <GroupButtons grid={grid} groups={groups} icon={type === 'artist' ? UserRound : Disc3} select={(id) => select(type, id)}
    empty={term ? '검색 결과가 없습니다.' : '분류할 음원이 없습니다.'} />;
}

function GroupButtons({ grid, groups, icon: Icon, select, empty }) {
  if (!groups.length) return <LibraryEmpty text={empty} />;
  return <ul className={grid ? 'group-grid' : 'panel song-list'}>{groups.map((group) => (
    <li key={group.id} className="group-row"><button type="button" onClick={() => select(group.id)}>
      {group.covers?.length === 4 ? <span className="mosaic song-cover">
        {group.covers.map((song,i) => <Cover song={song} key={i}/>)}</span>
        : group.cover ? <Cover song={group.cover} className="song-cover" />
        : <span className="song-icon"><Icon size={19} aria-hidden="true" /></span>}
      <span className="song-copy"><strong>{group.title}</strong><small>{group.count}곡</small></span>
      <ChevronRight size={18} className="group-chevron" aria-hidden="true" />
    </button></li>
  ))}</ul>;
}

function PlaylistEditor({ active, value, setValue, songs, songMap, onCancel }) {
  const [query, setQuery] = useState('');
  const [confirmDelete, setConfirmDelete] = useState(false);
  useBack(() => setConfirmDelete(false), active && confirmDelete, 60);
  const selected = new Set(value.tracks);
  const available = songs.filter((song) => matchesSong(song, query.trim().toLocaleLowerCase('ko')));

  function toggle(id) {
    setValue({ ...value, tracks: selected.has(id) ? value.tracks.filter((track) => track !== id) : [...value.tracks, id] });
  }

  function move(from, to) {
    const tracks = [...value.tracks];
    [tracks[from], tracks[to]] = [tracks[to], tracks[from]];
    setValue({ ...value, tracks });
  }

  function save(event) {
    event.preventDefault();
    if (value.name.trim()) send('savePlaylist', value);
  }

  return (
    <section className="playlist-page library-page" aria-labelledby="playlist-editor-title">
      <button type="button" className="library-back" onClick={onCancel}><ArrowLeft size={19} aria-hidden="true" /> 취소</button>
      <div className="playlist-heading"><h1 id="playlist-editor-title">{value.id ? '플레이리스트 편집' : '새 플레이리스트'}</h1></div>
      <form onSubmit={save} className="playlist-editor">
        <label className="playlist-name">이름<input value={value.name} required maxLength={80} placeholder="플레이리스트 이름"
          onChange={(event) => setValue({ ...value, name: event.target.value })} /></label>
        {value.tracks.length > 0 && <>
          <h2>재생 순서</h2>
          <ol className="panel ordered-tracks">{value.tracks.map((id, index) => (
            <li key={id}><span>{songMap.get(id)?.title}</span>
              <button type="button" aria-label={`${index + 1}번째 곡 위로`} disabled={index === 0}
                onClick={() => move(index, index - 1)}><ArrowUp size={17} /></button>
              <button type="button" aria-label={`${index + 1}번째 곡 아래로`} disabled={index === value.tracks.length - 1}
                onClick={() => move(index, index + 1)}><ArrowDown size={17} /></button>
            </li>
          ))}</ol>
        </>}
        <h2>곡 선택 <small>{value.tracks.length}곡</small></h2>
        <label className="library-search">
          <Search size={18} aria-hidden="true" /><input type="search" aria-label="추가할 곡 검색" placeholder="곡명, 가수, 앨범 검색"
            value={query} onChange={(event) => setQuery(event.target.value)} />
        </label>
        {available.length ? <ul className="panel song-choices">{available.map((song) => (
          <li key={song.id}><label><input type="checkbox" checked={selected.has(song.id)} onChange={() => toggle(song.id)} />
            <span><strong>{song.title}</strong><small>{song.artist || '가수 미상'}</small></span></label></li>
        ))}</ul> : <LibraryEmpty text={songs.length ? '검색 결과가 없습니다.' : '곡을 저장하거나 MP3를 추가한 후 선택하세요.'} />}
        <GlassButton size="lg" type="submit" material="tinted" className="primary-button w-full" pull={false}
          disabled={!value.name.trim()}>플레이리스트 저장</GlassButton>
      </form>
      {value.id && (confirmDelete ? <div className="delete-confirm" role="group" aria-label="플레이리스트 삭제 확인">
        <p>플레이리스트를 삭제할까요? 원본 MP3는 저장 위치에 남습니다.</p>
        <button type="button" onClick={() => setConfirmDelete(false)}>취소</button>
        <button type="button" onClick={() => { send('deletePlaylist', { id: value.id }); onCancel(); }}>삭제</button>
      </div> : <button type="button" className="delete-playlist" onClick={() => setConfirmDelete(true)}>
        <Trash2 size={17} aria-hidden="true" /> 플레이리스트 삭제
      </button>)}
    </section>
  );
}

function LibraryEmpty({ text }) {
  return <div className="panel playlist-empty"><span className="empty-icon"><Music2 size={23} aria-hidden="true" /></span><p>{text}</p></div>;
}

function unknown(type) { return type === 'artist' ? '가수 미상' : '앨범 미상'; }
