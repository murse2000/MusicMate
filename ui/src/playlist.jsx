import { memo, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowDown, ArrowLeft, ArrowUp, AudioLines, ChevronRight, Disc3, Heart, ListMusic,
  Music2, Pencil, Play, Plus, Search, Trash2, UserRound, X,
} from 'lucide-react';
import { Cover, durationText, send } from './music-ui';
import { GlassButton } from './vendor/liquid-glass/glass-button';

const filters = [
  ['all', '전체 곡'], ['playlists', '플레이리스트'], ['favorites', '즐겨찾기'], ['recent', '최근 재생'], ['frequent', '자주 듣는 곡'], ['artist', '가수'], ['album', '앨범'],
];
const SORTS = [
  ['default', '기본순'], ['title', '제목순'], ['artist', '가수순'], ['added', '최근 추가순'], ['played', '최근 재생순'],
];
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

function LibraryView({ library, playback, savedPlaylist, lyricsCandidates, lyricsSearching, bulkLyrics }) {
  const [category, setCategory] = useState('all');
  const [sort, setSort] = useState('default');
  const [detail, setDetail] = useState(null);
  const [editing, setEditing] = useState(null);
  const [query, setQuery] = useState('');
  const [actionSong, setActionSong] = useState(null);
  const [tagEdit, setTagEdit] = useState(null);
  const [deleteSong, setDeleteSong] = useState(null);
  const { songs, playlists, favorites } = library;
  const songMap = useMemo(() => new Map(songs.map((song) => [song.id, song])), [songs]);
  const list = detail?.type === 'playlist' ? playlists.find((entry) => entry.id === detail.id) : null;
  const activeDetail = detail && (detail.type !== 'playlist' || list);
  const favoritesSet = useMemo(() => new Set(favorites), [favorites]);
  const term = query.trim().toLocaleLowerCase('ko');

  useEffect(() => {
    if (!savedPlaylist) return;
    setEditing(null);
    setQuery('');
    setCategory('playlists');
    setDetail({ type: 'playlist', id: savedPlaylist.id });
  }, [savedPlaylist]);

  function selectCategory(next) {
    setDetail(null);
    setQuery('');
    setCategory(next);
  }

  function selectDetail(type, id) {
    setQuery('');
    setDetail({ type, id });
  }

  function newPlaylist() { setEditing({ id: '', name: '', tracks: [] }); }

  if (editing) return <PlaylistEditor value={editing} setValue={setEditing} songs={songs} songMap={songMap}
    onCancel={() => setEditing(null)} />;

  const grouped = !activeDetail && (category === 'artist' || category === 'album');
  const groupedPlaylists = !activeDetail && category === 'playlists';
  const scopedTracks = list ? list.tracks.map((id) => songMap.get(id)).filter(Boolean)
    : activeDetail ? songs.filter((song) => song[detail.type] === detail.id)
    : category === 'favorites' ? favorites.map((id) => songMap.get(id)).filter(Boolean)
    : category === 'recent' ? songs.filter((song) => song.lastPlayedAt > 0)
      .slice().sort((a, b) => b.lastPlayedAt - a.lastPlayedAt)
    : category === 'frequent' ? songs.filter((song) => song.playCount > 0)
      .slice().sort((a, b) => b.playCount - a.playCount || b.lastPlayedAt - a.lastPlayedAt)
    : songs;
  const sortedTracks = sortSongs(scopedTracks, sort);
  const visible = sortedTracks.filter((song) => matchesSong(song, term));
  const scope = list ? `playlist:${list.id}` : activeDetail ? `${detail.type}:${detail.id}` : category;
  const title = list?.name ?? (activeDetail ? detail.id || unknown(detail.type) : '재생목록');
  const showSort = !grouped && !groupedPlaylists && songs.length > 1;

  function play(id) { send('playTrack', { id, scope }); }

  return (
    <section className="playlist-page library-page" aria-labelledby="playlist-title">
      {activeDetail && <button type="button" className="library-back" onClick={() => { setDetail(null); setQuery(''); }}>
        <ArrowLeft size={19} aria-hidden="true" /> 재생목록
      </button>}
      <div className="playlist-heading">
        <div><h1 id="playlist-title">{title}</h1><p>{activeDetail ? scopedTracks.length : songs.length}곡</p></div>
        {!activeDetail && <GlassButton size="lg" className="add-mp3" pull={false} icon={<Plus aria-hidden="true" />}
          iconPosition="start" onClick={() => send('pickMp3')}>MP3 추가</GlassButton>}
        {list && <GlassButton size="lg" pull={false} className="edit-list" icon={<Pencil aria-hidden="true" />} iconPosition="start"
          onClick={() => setEditing({ ...list })}>편집</GlassButton>}
      </div>

      {!activeDetail && <div className="library-categories" role="group" aria-label="음원 분류">
        {filters.map(([value, label]) => <button key={value} type="button" aria-pressed={category === value}
          onClick={() => selectCategory(value)}>{label}</button>)}
      </div>}
      {showSort && <div className="library-sort" role="group" aria-label="정렬">
        <ArrowDown size={15} aria-hidden="true" className="sort-icon" />
        {SORTS.map(([value, label]) => <button key={value} type="button" aria-pressed={sort === value}
          onClick={() => setSort(value)}>{label}</button>)}
      </div>}
      {(songs.length > 0 || playlists.length > 0) && <label className="library-search">
        <Search size={18} aria-hidden="true" /><input type="search" aria-label="재생목록 검색" placeholder="재생목록에서 검색"
          value={query} onChange={(event) => setQuery(event.target.value)} />
      </label>}
      {!activeDetail && songs.some((song) => !song.synced) && (
        <div className="bulk-lyrics">
          {bulkLyrics?.running ? <>
            <progress aria-label="가사 찾기 진행률" max={bulkLyrics.total || 1} value={bulkLyrics.done} />
            <span>{bulkLyrics.done}/{bulkLyrics.total}곡 가사 찾는 중…</span>
            <button type="button" className="text-button" onClick={() => send('cancelBulkLyrics')}>중지</button>
          </> : <button type="button" className="text-button" onClick={() => send('bulkLyrics')}>
            가사 없는 곡 일괄 찾기 ({songs.filter((song) => !song.synced).length}곡)
          </button>}
        </div>
      )}
      {!activeDetail && <div className="backup-row">
        <button type="button" className="text-button" onClick={() => send('exportLibrary')}>백업 내보내기</button>
        <button type="button" className="text-button" onClick={() => send('importLibrary')}>백업 가져오기</button>
      </div>}
      {!activeDetail && <button type="button" className="add-playlist" onClick={newPlaylist}>
        <span className="song-icon"><Plus size={18} aria-hidden="true" /></span><span>새 플레이리스트</span>
        <ChevronRight size={17} aria-hidden="true" />
      </button>}
      {activeDetail && scopedTracks.length > 0 && <GlassButton size="lg" className="play-all" material="tinted" pull={false}
        disabled={!playback.ready} icon={<Play aria-hidden="true" />} iconPosition="start"
        onClick={() => play(scopedTracks[0].id)}>전체 재생</GlassButton>}
      {playback.message && <p className="playlist-message" role="status">{playback.message}</p>}

      {grouped ? <GroupList type={category} songs={songs} term={term} select={selectDetail} />
        : groupedPlaylists ? <GroupButtons
          groups={playlists.filter((entry) => includes(entry.name, term)).map((entry) => ({
            id: entry.id, title: entry.name, count: entry.tracks.length, cover: songMap.get(entry.tracks[0]),
          }))}
          empty={term ? '일치하는 플레이리스트가 없습니다.' : '새 플레이리스트에 원하는 곡을 모아 보세요.'}
          icon={ListMusic} select={(id) => selectDetail('playlist', id)} />
        : visible.length > 0 ? <ul className="panel song-list" aria-label="음원 목록">
          {visible.map((song) => <SongRow key={song.id} song={song} favorite={favoritesSet.has(song.id)}
            playing={playback.id === song.id && playback.playing} active={playback.id === song.id}
            enabled={Boolean(playback.ready)} allowRemove={!activeDetail && category === 'all'} play={play}
            onLongPress={(target) => setActionSong(target)} />)}
        </ul> : <LibraryEmpty text={term ? '검색 결과가 없습니다.' : category === 'favorites' ? '즐겨찾기에 넣은 곡이 없습니다.'
          : activeDetail ? '아직 이 목록에 저장된 곡이 없습니다.' : '다운로드한 MP3가 여기에 표시됩니다.'} />}

      {actionSong && (
        <div className="exit-overlay" onClick={() => setActionSong(null)}>
          <div className="exit-card" role="alertdialog" aria-modal="true" aria-label="곡 메뉴" onClick={(event) => event.stopPropagation()}>
            <span className="exit-icon"><Music2 size={22} aria-hidden="true" /></span>
            <h2>{actionSong.title}</h2>
            <p>{actionSong.artist || '가수 미상'}</p>
            <div className="song-action-list">
              <button type="button" onClick={() => {
                setTagEdit({ id: actionSong.id, title: actionSong.title, artist: actionSong.artist || '', album: actionSong.album || '' });
                setActionSong(null);
              }}><Pencil size={18} aria-hidden="true" /> 태그 정보 수정</button>
              <button type="button" className="danger" onClick={() => { setDeleteSong(actionSong); setActionSong(null); }}>
                <Trash2 size={18} aria-hidden="true" /> 파일 삭제
              </button>
              <button type="button" onClick={() => setActionSong(null)}>취소</button>
            </div>
          </div>
        </div>
      )}

      {tagEdit && (
        <form className="exit-overlay" aria-label="태그 정보 수정" onSubmit={(event) => {
          event.preventDefault();
          if (tagEdit.title.trim()) { send('updateTags', tagEdit); setTagEdit(null); }
        }} onClick={() => setTagEdit(null)}>
          <div className="exit-card tag-edit-card" onClick={(event) => event.stopPropagation()}>
            <h2>태그 정보 수정</h2>
            {Object.entries({ title: '곡명', artist: '가수', album: '앨범' }).map(([field, label]) => (
              <label key={field}>{label}
                <input value={tagEdit[field]} maxLength={500} required={field === 'title'}
                  onFocus={(event) => setTimeout(() => event.target.scrollIntoView({ block: 'center' }), 350)}
                  onChange={(event) => setTagEdit({ ...tagEdit, [field]: event.target.value })} />
              </label>
            ))}
            <button type="button" className="lyrics-search-btn" disabled={lyricsSearching}
              onClick={() => send('searchLyrics', tagEdit)}>
              <Search size={17} aria-hidden="true" /> {lyricsSearching ? '가사 검색 중…' : '가사 다시 찾기'}
            </button>
            {lyricsCandidates && lyricsCandidates.length > 0 && (
              <div className="lyrics-candidates">
                {lyricsCandidates.map((candidate) => (
                  <button type="button" key={candidate.id} className="lyrics-candidate"
                    onClick={() => { send('applyLyrics', { id: tagEdit.id, candidateId: candidate.id }); setTagEdit(null); }}>
                    <span className="entry-text">
                      <span className="entry-title">{candidate.title}</span>
                      <span className="entry-meta">{candidate.artist}{candidate.duration > 0 ? ` · ${durationText(candidate.duration)}` : ''}</span>
                    </span>
                    {candidate.synced && <span className="sync-badge">싱크</span>}
                  </button>
                ))}
              </div>
            )}
            {lyricsCandidates && lyricsCandidates.length === 0 && !lyricsSearching && (
              <p className="lyrics-none">일치하는 가사가 없습니다. 제목·가수명을 정리한 뒤 다시 검색해 보세요.</p>
            )}
            <div className="exit-actions">
              <button type="button" onClick={() => setTagEdit(null)}>취소</button>
              <button type="submit" className="exit-confirm" disabled={!tagEdit.title.trim()}>저장</button>
            </div>
          </div>
        </form>
      )}

      {deleteSong && (
        <div className="exit-overlay" onClick={() => setDeleteSong(null)}>
          <div className="exit-card" role="alertdialog" aria-modal="true" aria-label="파일 삭제 확인" onClick={(event) => event.stopPropagation()}>
            <span className="exit-icon danger-icon"><Trash2 size={22} aria-hidden="true" /></span>
            <h2>파일을 삭제할까요?</h2>
            <p>{deleteSong.title} 파일을 기기에서 완전히 삭제합니다.</p>
            <div className="exit-actions">
              <button type="button" onClick={() => setDeleteSong(null)}>취소</button>
              <button type="button" className="delete-confirm-btn" onClick={() => { send('deleteSongFile', { id: deleteSong.id }); setDeleteSong(null); }}>삭제</button>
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
  return prev.library === next.library
    && a.id === b.id && a.playing === b.playing && a.ready === b.ready && a.message === b.message
    && prev.savedPlaylist === next.savedPlaylist
    && prev.lyricsCandidates === next.lyricsCandidates
    && prev.lyricsSearching === next.lyricsSearching
    && bulkA.running === bulkB.running && bulkA.done === bulkB.done && bulkA.total === bulkB.total;
}

export const Library = memo(LibraryView, sameLibraryProps);

function SongRow({ song, favorite, active, playing, enabled, allowRemove, play, onLongPress }) {
  const pressTimer = useRef(null);
  const longPressed = useRef(false);

  function pressStart() {
    longPressed.current = false;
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
    <li className="song-row" data-active={active}>
      <button type="button" className="song-main" aria-current={active || undefined} disabled={!enabled}
        onPointerDown={pressStart} onPointerUp={pressEnd} onPointerLeave={pressEnd} onPointerCancel={pressEnd}
        onContextMenu={(event) => { event.preventDefault(); onLongPress?.(song); }}
        onClick={() => {
          if (longPressed.current) { longPressed.current = false; return; }
          play(song.id);
        }}>
        <span className="row-art"><Cover song={song} className="song-cover" />
          {playing && <span className="playing-marker"><AudioLines size={15} aria-hidden="true" /></span>}
        </span>
        <span className="song-copy"><strong>{song.title}
          {song.synced ? <span className="lyrics-badge synced">싱크</span>
            : song.lyrics ? <span className="lyrics-badge">가사</span> : null}
        </strong>
          <small>{[song.artist, song.duration > 0 ? durationText(Math.floor(song.duration / 1000)) : ''].filter(Boolean).join(' · ') || 'MP3'}</small>
        </span>
      </button>
      <button type="button" className="row-action row-heart" aria-label={`${song.title} ${favorite ? '즐겨찾기 해제' : '즐겨찾기에 추가'}`}
        aria-pressed={favorite} onClick={() => send('favorite', { id: song.id })}><Heart size={17} fill={favorite ? 'currentColor' : 'none'} /></button>
      {allowRemove && <button type="button" className="row-action" aria-label={`${song.title}을 전체 곡 목록에서 제거`}
        onClick={() => send('removeTrack', { id: song.id })}><X size={16} /></button>}
    </li>
  );
}

function GroupList({ type, songs, term, select }) {
  const buckets = new Map();
  for (const song of songs) {
    const id = song[type];
    const group = buckets.get(id) ?? { id, title: id || unknown(type), count: 0, cover: song };
    group.count++;
    buckets.set(id, group);
  }
  const groups = [...buckets.values()].filter(({ title }) => includes(title, term))
    .sort((left, right) => left.title.localeCompare(right.title, 'ko'));
  return <GroupButtons groups={groups} icon={type === 'artist' ? UserRound : Disc3} select={(id) => select(type, id)}
    empty={term ? '검색 결과가 없습니다.' : '분류할 음원이 없습니다.'} />;
}

function GroupButtons({ groups, icon: Icon, select, empty }) {
  if (!groups.length) return <LibraryEmpty text={empty} />;
  return <ul className="panel song-list">{groups.map((group) => (
    <li key={group.id} className="group-row"><button type="button" onClick={() => select(group.id)}>
      {group.cover ? <Cover song={group.cover} className="song-cover" />
        : <span className="song-icon"><Icon size={19} aria-hidden="true" /></span>}
      <span className="song-copy"><strong>{group.title}</strong><small>{group.count}곡</small></span>
      <ChevronRight size={18} className="group-chevron" aria-hidden="true" />
    </button></li>
  ))}</ul>;
}

function PlaylistEditor({ value, setValue, songs, songMap, onCancel }) {
  const [query, setQuery] = useState('');
  const [confirmDelete, setConfirmDelete] = useState(false);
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

function matchesSong(song, term) { return includes(`${song.title} ${song.artist} ${song.album}`, term); }
function includes(text, term) { return text.toLocaleLowerCase('ko').includes(term); }
function unknown(type) { return type === 'artist' ? '가수 미상' : '앨범 미상'; }
