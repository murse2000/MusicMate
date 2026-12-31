import { memo, useCallback, useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { AudioLines, ChartNoAxesColumn, Download, Disc3, ListMusic, Power, Settings } from 'lucide-react';
import { GlassTabs } from './vendor/liquid-glass/glass-tabs';
import { DownloadScreen, useDownload } from './download';
import { KoreaChart } from './chart';
import { Library } from './playlist';
import { QueueSheet } from './queue';
import { Player } from './player';
import { SettingsScreen } from './settings';
import { send } from './music-ui';
import { useBack, usePagePosition, rememberPage, closeCurrentView } from './navigation';
import { SongSheet } from './song-sheet';
import recordArt from './record.png';
import {Mini,applyNight} from './listening';
applyNight();
import './style.css';
import './listening.css';

import './refresh.css';

import './queue.css';

const tabs = [
  { value: 'home', label: '재생', icon: <Disc3 aria-hidden="true" /> },
  { value: 'playlist', label: '보관함', icon: <ListMusic aria-hidden="true" /> },
  { value: 'chart', label: '차트', icon: <ChartNoAxesColumn aria-hidden="true" /> },
  { value: 'download', label: '다운로드', icon: <Download aria-hidden="true" /> },
  { value: 'settings', label: '설정', icon: <Settings aria-hidden="true" /> },
];

const MemoDownloadScreen = memo(DownloadScreen, (prev, next) =>
  prev.active === next.active && prev.download.state === next.download.state
  && prev.download.url === next.download.url && prev.download.fields === next.download.fields
  && prev.download.folderOptions === next.download.folderOptions);

const MemoSettingsScreen = memo(SettingsScreen, (prev, next) =>
  prev.song?.id === next.song?.id && prev.state.aaTheme === next.state.aaTheme
  && prev.state.bgEffect === next.state.bgEffect && prev.state.appVersion === next.state.appVersion
  && prev.state.downloadQuality === next.state.downloadQuality
  && prev.state.normalizeVolume === next.state.normalizeVolume
  && prev.state.cleanup === next.state.cleanup && prev.state.report === next.state.report
  && prev.state.autoBackup === next.state.autoBackup && prev.state.lastBackupAt === next.state.lastBackupAt
  && prev.state.reencodeOutdated === next.state.reencodeOutdated
  && prev.state.storage === next.state.storage
  && prev.state.wifiOnlyDownloads === next.state.wifiOnlyDownloads
  && prev.state.equalizerPreset === next.state.equalizerPreset
  && prev.state.coverFill?.running === next.state.coverFill?.running
  && prev.state.coverFill?.done === next.state.coverFill?.done
  && prev.state.coverFill?.total === next.state.coverFill?.total
  && prev.state.coverFill?.applied === next.state.coverFill?.applied
  && prev.state.coverFill?.failed === next.state.coverFill?.failed
  && prev.state.migration?.running === next.state.migration?.running
  && prev.state.migration?.done === next.state.migration?.done
  && prev.state.migration?.total === next.state.migration?.total
  && prev.state.migration?.applied === next.state.migration?.applied
  && prev.state.migration?.failed === next.state.migration?.failed
  && prev.state.migration?.message === next.state.migration?.message
  && prev.state.cloudBackupEnabled === next.state.cloudBackupEnabled
  && prev.state.webdavUrl === next.state.webdavUrl
  && prev.state.webdavUser === next.state.webdavUser
  && prev.state.hasWebdavPassword === next.state.hasWebdavPassword
  && prev.state.lastCloudBackupAt === next.state.lastCloudBackupAt
  && prev.state.lastCloudBackupStatus === next.state.lastCloudBackupStatus
  && prev.state.sleepTimer?.active === next.state.sleepTimer?.active
  && prev.state.sleepTimer?.minutes === next.state.sleepTimer?.minutes
  && prev.state.sleepTimer?.endsAt === next.state.sleepTimer?.endsAt
  && prev.state.sleepTimer?.stopAfterSong === next.state.sleepTimer?.stopAfterSong
  && prev.state.reencode?.running === next.state.reencode?.running
  && prev.state.reencode?.done === next.state.reencode?.done
  && prev.state.reencode?.total === next.state.reencode?.total);

function App() {
  const [tab, setTab] = useState('home');
  const [library, setLibrary] = useState({ songs: [], playlists: [], favorites: [] });
  const [playback, setPlayback] = useState({});
  const [lyrics, setLyrics] = useState({});
  const [savedPlaylist, setSavedPlaylist] = useState('');
  const [importPreview, setImportPreview] = useState(null);
  const [exitShow, setExitShow] = useState(false);
  const [showQueue, setShowQueue] = useState(false);
  const openQueue = useCallback(() => setShowQueue(true), []);
  const closeQueue = useCallback(() => setShowQueue(false), []);
  const [inspect, setInspect] = useState('');
  const inspected = inspect && library.songs.find(item => item.id === inspect);
  const currentTab = useRef('home');
  const history = useRef([]);
  const navigate = useCallback((next, back = false) => {
    if (!tabs.some(t => t.value === next) || currentTab.current === next) return;
    rememberPage();
    if (!back) history.current = [...history.current.filter(t => t !== next && t !== currentTab.current), currentTab.current];
    currentTab.current = next;
    setInspect('');
    setShowQueue(false);
    setTab(next);
  }, []);
  usePagePosition(tab, tab === 'home' || tab === 'download');
  useBack(() => setExitShow(false), exitShow, 110);
  useBack(() => { setImportPreview(null); send('cancelImportBackup'); }, !!importPreview, 105);
  useEffect(() => { if (inspect && !inspected) setInspect(''); }, [inspect, inspected]);
  const download = useDownload();

  useEffect(() => {
    window.renderMusicMate = download.ingest;
    window.renderPlaylist = (payload) => setLibrary(JSON.parse(payload));
    window.renderPlayback = (payload) => setPlayback(JSON.parse(payload));
    window.renderLyrics = (payload) => setLyrics(JSON.parse(payload));
    window.lyricsImportError = (importError) => setLyrics((current) => ({ ...current, importError }));
    window.renderImportPreview = (payload) => setImportPreview(JSON.parse(payload));
    window.playlistSaved = (id) => setSavedPlaylist({ id });
    window.showMusicMateTab = next => navigate(next);
    window.MusicMateExit = { show: () => {
      if (window.closeLyrics) window.closeLyrics();
      else if (!closeCurrentView()) {
        if (history.current.length) navigate(history.current.pop(), true);
        else setExitShow(true);
      }
      return true;
    } };
    send('ready');
    return () => {
      delete window.renderMusicMate;
      delete window.renderPlaylist;
      delete window.renderPlayback;
      delete window.renderLyrics;
      delete window.lyricsImportError;
      delete window.renderImportPreview;
      delete window.playlistSaved;
      delete window.showMusicMateTab;
      delete window.MusicMateExit;
    };
  }, [download.ingest, navigate]);

  useEffect(() => {
    document.body.classList.toggle('xmas-theme', download.state.aaTheme === 'christmas');
    const effect = download.state.bgEffect || 'none';
    const layer = document.getElementById('fx-layer');
    if (!layer) return;
    layer.replaceChildren();
    layer.className = `fx-layer fx-${effect}`;
    if (effect === 'none') return;
    const make = (cls, style, text) => {
      const el = document.createElement('span');
      el.className = cls;
      if (text) el.textContent = text;
      Object.assign(el.style, style);
      layer.appendChild(el);
    };
    if (effect === 'snow') {
      for (let i = 0; i < 36; i++) {
        const size = 3 + Math.random() * 5;
        make('snow', { width: `${size}px`, height: `${size}px`, left: `${Math.random() * 100}%`,
          animationDuration: `${6 + Math.random() * 6}s`, animationDelay: `${-Math.random() * 10}s` });
      }
    } else if (effect === 'rain') {
      for (let i = 0; i < 70; i++) {
        make('rain', { height: `${12 + Math.random() * 12}px`, left: `${Math.random() * 100}%`,
          animationDuration: `${0.55 + Math.random() * 0.45}s`, animationDelay: `${-Math.random() * 2}s`,
          opacity: `${0.35 + Math.random() * 0.4}` });
      }
    } else if (effect === 'galaxy') {
      const band = document.createElement('div');
      band.className = 'galaxyband';
      layer.appendChild(band);
      for (let i = 0; i < 110; i++) {
        const inBand = i < 70;
        const t = Math.random();
        const x = inBand ? t * 100 : Math.random() * 100;
        const y = inBand ? 62 - 42 * t + (Math.random() - 0.5) * 14 : Math.random() * 90;
        const size = 1.5 + Math.random() * 2.2;
        make('star', { width: `${size}px`, height: `${size}px`, left: `${x}%`, top: `${y}%`,
          animationDuration: `${1.2 + Math.random() * 2.2}s`, animationDelay: `${-Math.random() * 3}s` });
      }
    } else if (effect === 'petals') {
      for (let i = 0; i < 22; i++) {
        const size = 8 + Math.random() * 7;
        make('petal', { width: `${size}px`, height: `${size * 0.62}px`, left: `${Math.random() * 100}%`,
          animationDuration: `${7 + Math.random() * 5}s`, animationDelay: `${-Math.random() * 10}s`,
          opacity: `${0.55 + Math.random() * 0.35}` });
      }
    } else if (effect === 'fireflies') {
      for (let i = 0; i < 18; i++) {
        const size = 4 + Math.random() * 3;
        make('firefly', { width: `${size}px`, height: `${size}px`, left: `${Math.random() * 96}%`,
          top: `${12 + Math.random() * 72}%`, animationDuration: `${2.4 + Math.random() * 2.1}s`,
          animationDelay: `${-Math.random() * 4}s` });
      }
    } else if (effect === 'bubbles') {
      for (let i = 0; i < 24; i++) {
        const size = 10 + Math.random() * 22;
        make('bubble', { width: `${size}px`, height: `${size}px`, left: `${Math.random() * 96}%`,
          animationDuration: `${7 + Math.random() * 6}s`, animationDelay: `${-Math.random() * 12}s`,
          opacity: `${0.5 + Math.random() * 0.4}` });
      }
    } else if (effect === 'aurora') {
      for (let i = 0; i < 3; i++) {
        const band = document.createElement('div');
        band.className = 'aurora-band';
        band.style.top = `${10 + i * 16}%`;
        band.style.animationDelay = `${-i * 2.2}s`;
        layer.appendChild(band);
      }
    } else if (effect === 'sparkles') {
      for (let i = 0; i < 22; i++) {
        make('sparkle', { left: `${Math.random() * 97}%`, top: `${Math.random() * 92}%`,
          fontSize: `${12 + Math.random() * 14}px`, animationDelay: `${-Math.random() * 1.6}s` }, '✦');
      }
    } else if (effect === 'leaves') {
      const colors = ['#e08a3c', '#c75b39', '#a86a2c', '#d9a441', '#9c4a2f'];
      for (let i = 0; i < 24; i++) {
        const size = 10 + Math.random() * 10;
        make('leaf', { width: `${size}px`, height: `${size * 0.6}px`, left: `${Math.random() * 100}%`,
          background: colors[Math.floor(Math.random() * colors.length)],
          animationDuration: `${8 + Math.random() * 6}s`, animationDelay: `${-Math.random() * 12}s`,
          opacity: `${0.75 + Math.random() * 0.25}` });
      }
    } else if (effect === 'confetti') {
      const colors = ['#ff5a8a', '#ffd43b', '#4dd0e1', '#8a7cff', '#ff7a45', '#7ee08a'];
      for (let i = 0; i < 36; i++) {
        make('confetti', { width: `${7 + Math.random() * 7}px`, height: `${5 + Math.random() * 4}px`,
          left: `${Math.random() * 100}%`, background: colors[Math.floor(Math.random() * colors.length)],
          borderRadius: i % 3 === 0 ? '50%' : '2px',
          animationDuration: `${3 + Math.random() * 3}s`, animationDelay: `${-Math.random() * 6}s` });
      }
    }
  }, [download.state.aaTheme, download.state.bgEffect]);

  return (
    <div className={`app-frame ${tab}-frame`} data-glass-backdrop>
      <div id="fx-layer" className="fx-layer" aria-hidden="true" />
      <div className="wallpaper" style={{ backgroundImage: `url(${recordArt})` }} aria-hidden="true" />
      <div className="wallpaper-shade" aria-hidden="true" />
      <main className="layout">
        {tab === 'download' && <header className="brand" aria-label="YoutubeMusicMate">
          <span className="brand-icon"><AudioLines size={19} strokeWidth={1.8} /></span>
          <span>Youtube<span className="brand-light">MusicMate</span></span>
        </header>}
        {tab === 'home' && <Player openQueue={openQueue} library={library} playback={playback} lyrics={lyrics} navigate={navigate} inspect={setInspect}
          lyricsOffset={download.state.lyricsOffsetMs || 0} />}
        <div hidden={tab !== 'playlist'}><Library inspect={setInspect} active={tab === 'playlist'} library={library} playback={playback} savedPlaylist={savedPlaylist}
          bulkLyrics={download.state.bulkLyrics} /></div>
        {tab === 'chart' && <KoreaChart currentId={playback.id} songs={library.songs}/>}
        <MemoDownloadScreen download={download} active={tab === 'download'} />
        {tab === 'settings' && <MemoSettingsScreen state={download.state}
          song={library.songs.find(song => song.id === (playback.id || playback.lastId)) || library.songs[0]} />}
      </main>
      {showQueue && <QueueSheet songs={library.songs} playback={playback} close={closeQueue} navigate={navigate}/>}
      {inspected && <SongSheet key={inspected.id} song={inspected} library={library} playback={playback}
        close={() => setInspect('')} state={download.state} />}
      {importPreview && (
        <div className="exit-overlay" onClick={() => { setImportPreview(null); send('cancelImportBackup'); }}>
          <div className="exit-card import-card" role="dialog" aria-modal="true" aria-label="백업 가져오기 확인"
            onClick={(event) => event.stopPropagation()}>
            <span className="exit-icon"><ListMusic size={22} aria-hidden="true" /></span>
            <h2>백업 가져오기</h2>
            <p>{importPreview.fileName || '선택한 백업 파일'}</p>
            <ul className="import-summary">
              <li><span>새로 추가할 곡</span><strong>{importPreview.newSongs}곡</strong></li>
              <li><span>통계만 갱신할 곡</span><strong>{importPreview.updatedSongs}곡</strong></li>
              <li><span>이미 있는 곡</span><strong>{importPreview.existingSongs}곡</strong></li>
              {importPreview.chartEntries > 0 && <li><span>차트 연결·관심곡</span><strong>{importPreview.chartEntries}건</strong></li>}
              {importPreview.voiceTags > 0 && <li><span>백업에 포함된 곡별 검색 정보</span><strong>{importPreview.voiceTags}곡</strong></li>}
              {importPreview.artistAliases && <li><span>가수 별칭 사전</span><strong>병합</strong></li>}
              <li><span>새 플레이리스트</span><strong>{importPreview.newPlaylists}개</strong></li>
              <li><span>갱신할 플레이리스트</span><strong>{importPreview.updatedPlaylists}개</strong></li>
              <li><span>즐겨찾기 추가</span><strong>{importPreview.favoritesAdded}곡</strong></li>
            </ul>
            <p className="theme-hint">가져오기 전에 현재 라이브러리를 자동으로 백업합니다.</p>
            <div className="exit-actions">
              <button type="button" onClick={() => { setImportPreview(null); send('cancelImportBackup'); }}>취소</button>
              <button type="button" className="exit-confirm" onClick={() => { setImportPreview(null); send('confirmImportBackup'); }}>가져오기</button>
            </div>
          </div>
        </div>
      )}
      {exitShow && (
        <div className="exit-overlay" role="alertdialog" aria-modal="true" aria-label="앱 종료 확인">
          <div className="exit-card">
            <span className="exit-icon"><Power size={22} aria-hidden="true" /></span>
            <h2>앱을 종료할까요?</h2>
            <p>다운로드 중인 곡이 있으면 백그라운드에서 계속됩니다.</p>
            <div className="exit-actions">
              <button type="button" onClick={() => setExitShow(false)}>취소</button>
              <button type="button" className="exit-confirm" onClick={() => send('exitApp')}>종료</button>
            </div>
          </div>
        </div>
      )}
      {tab!=='home' && <Mini openQueue={openQueue} library={library} playback={playback} home={()=>navigate('home')}/>}
      <nav className="bottom-navigation" aria-label="하단 메뉴">
        <GlassTabs aria-label="화면 선택" size="lg" options={tabs} value={tab} onValueChange={next => navigate(next)}
          className="app-tabs" highlightClassName="bg-[#714453]" />
      </nav>
    </div>
  );
}

createRoot(document.getElementById('root')).render(<App />);
