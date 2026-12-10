import { useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { AudioLines, Download, House, ListMusic } from 'lucide-react';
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
  const download = useDownload();

  useEffect(() => {
    window.renderMusicMate = download.ingest;
    window.renderPlaylist = (payload) => setLibrary(JSON.parse(payload));
    window.renderPlayback = (payload) => setPlayback(JSON.parse(payload));
    window.renderLyrics = (payload) => setLyrics(JSON.parse(payload));
    window.lyricsImportError = (importError) => setLyrics((current) => ({ ...current, importError }));
    window.playlistSaved = (id) => setSavedPlaylist({ id });
    window.showMusicMateTab = (next) => { if (tabs.some((tab) => tab.value === next)) setTab(next); };
    send('ready');
    return () => {
      delete window.renderMusicMate;
      delete window.renderPlaylist;
      delete window.renderPlayback;
      delete window.renderLyrics;
      delete window.lyricsImportError;
      delete window.playlistSaved;
      delete window.showMusicMateTab;
    };
  }, [download.ingest]);

  useEffect(() => { window.scrollTo(0, 0); }, [tab]);

  return (
    <div className={`app-frame ${tab}-frame`} data-glass-backdrop>
      <div className="wallpaper" style={{ backgroundImage: `url(${recordArt})` }} aria-hidden="true" />
      <div className="wallpaper-shade" aria-hidden="true" />
      <main className="layout">
        <header className="brand" aria-label="YoutubeMusicMate">
          <span className="brand-icon"><AudioLines size={19} strokeWidth={1.8} /></span>
          <span>Youtube<span className="brand-light">MusicMate</span></span>
        </header>
        {tab === 'home' && <Player library={library} playback={playback} lyrics={lyrics} navigate={setTab} />}
        <div hidden={tab !== 'playlist'}><Library library={library} playback={playback} savedPlaylist={savedPlaylist} /></div>
        <DownloadScreen download={download} active={tab === 'download'} />
      </main>
      <nav className="bottom-navigation" aria-label="하단 메뉴">
        <GlassTabs aria-label="화면 선택" size="lg" options={tabs} value={tab} onValueChange={setTab}
          className="app-tabs" highlightClassName="bg-[#714453]" />
      </nav>
    </div>
  );
}

createRoot(document.getElementById('root')).render(<App />);
