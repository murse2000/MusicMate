import { useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { AudioLines, Download, House, ListMusic, Power } from 'lucide-react';
import { GlassTabs } from './vendor/liquid-glass/glass-tabs';
import { DownloadScreen, useDownload } from './download';
import { Library } from './playlist';
import { Player } from './player';
import { send } from './music-ui';
import recordArt from './record.png';
import './style.css';

const tabs = [
  { value: 'home', label: '홈', icon: <House aria-hidden="true" /> },
  { value: 'playlist', label: '재생목록', icon: <ListMusic aria-hidden="true" /> },
  { value: 'download', label: '다운로드', icon: <Download aria-hidden="true" /> },
];

function App() {
  const [tab, setTab] = useState('home');
  const [library, setLibrary] = useState({ songs: [], playlists: [], favorites: [] });
  const [playback, setPlayback] = useState({});
  const [lyrics, setLyrics] = useState({});
  const [savedPlaylist, setSavedPlaylist] = useState('');
  const [exitShow, setExitShow] = useState(false);
  const download = useDownload();

  useEffect(() => {
    window.renderMusicMate = download.ingest;
    window.renderPlaylist = (payload) => setLibrary(JSON.parse(payload));
    window.renderPlayback = (payload) => setPlayback(JSON.parse(payload));
    window.renderLyrics = (payload) => setLyrics(JSON.parse(payload));
    window.lyricsImportError = (importError) => setLyrics((current) => ({ ...current, importError }));
    window.playlistSaved = (id) => setSavedPlaylist({ id });
    window.showMusicMateTab = (next) => { if (tabs.some((tab) => tab.value === next)) setTab(next); };
    window.MusicMateExit = { show: () => { setExitShow(true); return true; } };
    send('ready');
    return () => {
      delete window.renderMusicMate;
      delete window.renderPlaylist;
      delete window.renderPlayback;
      delete window.renderLyrics;
      delete window.lyricsImportError;
      delete window.playlistSaved;
      delete window.showMusicMateTab;
      delete window.MusicMateExit;
    };
  }, [download.ingest]);

  useEffect(() => { window.scrollTo(0, 0); }, [tab]);

  useEffect(() => {
    const xmas = download.state.aaTheme === 'christmas';
    document.body.classList.toggle('xmas-theme', xmas);
    const layer = document.getElementById('xmas-layer');
    if (!layer) return;
    if (xmas && layer.childElementCount === 0) {
      for (let i = 0; i < 36; i++) {
        const snow = document.createElement('span');
        const size = 3 + Math.random() * 5;
        snow.style.width = `${size}px`;
        snow.style.height = `${size}px`;
        snow.style.left = `${Math.random() * 100}%`;
        snow.style.animationDuration = `${6 + Math.random() * 6}s`;
        snow.style.animationDelay = `${-Math.random() * 10}s`;
        layer.appendChild(snow);
      }
    }
    if (!xmas) layer.replaceChildren();
  }, [download.state.aaTheme]);

  return (
    <div className={`app-frame ${tab}-frame`} data-glass-backdrop>
      <div id="xmas-layer" className="xmas-layer" aria-hidden="true" />
      <div className="wallpaper" style={{ backgroundImage: `url(${recordArt})` }} aria-hidden="true" />
      <div className="wallpaper-shade" aria-hidden="true" />
      <main className="layout">
        <header className="brand" aria-label="YoutubeMusicMate">
          <span className="brand-icon"><AudioLines size={19} strokeWidth={1.8} /></span>
          <span>Youtube<span className="brand-light">MusicMate</span></span>
        </header>
        {tab === 'home' && <Player library={library} playback={playback} lyrics={lyrics} navigate={setTab} />}
        <div hidden={tab !== 'playlist'}><Library library={library} playback={playback} savedPlaylist={savedPlaylist}
          lyricsCandidates={download.state.lyricsCandidates} lyricsSearching={download.state.lyricsSearching} /></div>
        <DownloadScreen download={download} active={tab === 'download'} />
      </main>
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
      <nav className="bottom-navigation" aria-label="하단 메뉴">
        <GlassTabs aria-label="화면 선택" size="lg" options={tabs} value={tab} onValueChange={setTab}
          className="app-tabs" highlightClassName="bg-[#714453]" />
      </nav>
    </div>
  );
}

createRoot(document.getElementById('root')).render(<App />);
