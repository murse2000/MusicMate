import {useEffect,useRef,useState} from 'react';
import {Pause,Play,SkipForward,SkipBack,X,Heart,ListMusic,ArrowUpFromLine} from 'lucide-react';
import {Cover,send} from './music-ui';
import {activeLine} from './lrc';

export function Mini({library,playback:p,home,openQueue}) {
  const song=library.songs.find(s=>s.id===(p.id||p.lastId));
  if(!song) return null;
  const liked=library.favorites.includes(song.id);
  return <aside className="mini18" aria-label="미니 플레이어">
    <button className="mini-open" onClick={home}><Cover song={song}/><span>{song.title}<small>{song.artist||'가수 미상'}</small></span></button>
    <button aria-label="대기열 보기" onClick={openQueue}><ListMusic size={19}/></button>
    <button aria-label="즐겨찾기" aria-pressed={liked} onClick={()=>send('favorite',{id:song.id})}><Heart size={18} fill={liked?'#ff94b4':'none'}/></button>
    <button aria-label={p.playing?'일시정지':'재생'} onClick={()=>send('playToggle')}>{p.playing?<Pause/>:<Play/>}</button>
    <button aria-label="다음 곡" disabled={!p.next} onClick={()=>send('playNext')}><SkipForward size={19}/></button>
    <i style={{width:Math.min(100,100*(p.position||0)/(p.duration||1))+'%'}}/>
  </aside>;
}

export function FullLyrics({song,lyrics,lines,position,offset,playing,close,seekable}) {
  const dialog=useRef(null),scroller=useRef(null),hold=useRef(0);
  const index=activeLine(lines,position+offset);
  const data=lyrics.id===song.id?lyrics:{};
  useEffect(()=>{
    const node=dialog.current;
    node.showModal();
    window.closeLyrics=()=>node.close();
    return ()=>{delete window.closeLyrics; if(node.open) node.close()};
  },[]);
  useEffect(()=>{
    const area=scroller.current;
    const line=area.querySelector('[aria-current=true]');
    if(!line || Date.now()<hold.current) return;
    area.scrollTo({top:line.offsetTop-(area.clientHeight-line.clientHeight)/2,behavior:'smooth'});
  },[index,lines]);
  return <dialog ref={dialog} className="full18" onClose={close} aria-label="전체 가사">
    <header><Cover song={song}/><div>{song.title}<small>{song.artist}</small></div>
      <button aria-label="LRC 가져오기" onClick={()=>send('pickLrc',{id:song.id})}><ArrowUpFromLine/></button>
      <button aria-label="닫기" onClick={close}><X/></button></header>
    <div ref={scroller} className="lines18" onTouchMove={()=>hold.current=Date.now()+3500}>
      {lines.some(l=>l.text)?lines.map((line,i)=>line.text && <button key={i} aria-current={i===index} disabled={!seekable}
        onClick={()=>{hold.current=0;send('seek',{position:Math.max(0,line.start-offset)})}}>{line.text}</button>):
      <p>{lyrics.importError||data.text||data.status||(data.loading?'가사를 찾는 중…':'저장된 가사가 없습니다. LRC를 가져올 수 있습니다.')}</p>}
    </div>
    <footer>
      <button aria-label="이전 곡" onClick={()=>send('playPrevious')}><SkipBack/></button>
      <button aria-label={playing?'일시정지':'재생'} onClick={()=>send('playToggle')}>{playing?<Pause/>:<Play/>}</button>
      <button aria-label="다음 곡" onClick={()=>send('playNext')}><SkipForward/></button>
    </footer>
  </dialog>;
}

export function Meter({playing}) {
  const ref=useRef(null);
  useEffect(()=>{
    if(!playing) return;
    const timer=setInterval(()=>{
      if(document.hidden || !ref.current) return;
      const values=JSON.parse(window.MusicMate?.spectrum?.()||'[]');
      Array.from(ref.current.children).forEach((bar,i)=>bar.style.transform='scaleY('+Math.max(.045,(values[i]||0)/100)+')');
    },75);
    return ()=>clearInterval(timer);
  },[playing]);
  if(!playing) return null;
  return <div className="meter18" ref={ref} aria-hidden="true">{Array.from({length:20},(_,i)=><i key={i}/>)}</div>;
}

export function useCoverGestures(p, onTap) {
  const origin=useRef(null);
  if (localStorage.swipes === 'off') return {
    onClick(e) { if (!e.target.closest('button')) onTap(); }
  };
  return {
    onPointerDown(e) {
      if(!e.isPrimary || !p.ready || e.target.closest('button')) return;
      e.currentTarget.setPointerCapture(e.pointerId);
      origin.current={x:e.clientX,y:e.clientY,v:p.volume??1};
    },
    onPointerCancel(){origin.current=null},
    onPointerUp(e) {
      const start=origin.current;
      if(!start || !e.isPrimary) return;
      origin.current=null;
      const dx=e.clientX-start.x,dy=e.clientY-start.y;
      if (Math.hypot(dx, dy) < 10) onTap();
      if(Math.abs(dx)>55 && Math.abs(dx)>1.4*Math.abs(dy)) send(dx<0?'playNext':'playPrevious');
      if(Math.abs(dy)>36 && Math.abs(dy)>1.4*Math.abs(dx)) send('playVolume',{volume:Math.min(1,Math.max(0,start.v-dy/380))});
    }
  };
}

export function Appearance() {
  const [style,choose]=useState(localStorage.deck||'cover');
  const [night,darken]=useState(localStorage.night==='on');
  const [level,setLevel]=useState(Number(localStorage.dim||90));
  const [theme, tint] = useState(localStorage.albumTheme !== 'off');
  const [meter,setMeter]=useState(localStorage.meter==='on');
  const [swipes,setSwipes]=useState(localStorage.swipes!=='off');
  return <section className="panel studio">
    <h2 className="section-label">플레이어 디자인</h2>
    <div className="effect-chips">{Object.entries({cover:'앨범',lp:'LP',tape:'카세트',cd:'CD',simple:'미니멀'}).map(([key,label])=>
      <button key={key} className={'effect-chip '+(style===key?'selected':'')} aria-pressed={style===key}
        onClick={()=>{localStorage.deck=key;choose(key)}}>{label}</button>)}</div>
    <div className="effect-chips" style={{marginTop:14}}>
      <button className={'effect-chip '+(theme?'selected':'')} aria-pressed={theme}
        onClick={()=>{localStorage.albumTheme=theme?'off':'on';tint(!theme)}}>앨범 색상</button>
      {[[meter,setMeter,'meter','스펙트럼'],[swipes,setSwipes,'swipes','제스처'],[night,darken,'night','OLED 야간']].map(([on,set,key,label])=>
        <button key={key} aria-pressed={on} className={'effect-chip '+(on?'selected':'')}
          onClick={()=>{localStorage[key]=on?'off':'on';set(!on);applyNight()}}>{label}</button>)}
    </div>
    {night && <label>앱 밝기 · {level}%<input type="range" min="40" max="100" value={level}
      onChange={e=>{localStorage.dim=e.target.value;setLevel(+e.target.value);applyNight()}}/></label>}
    <p className="theme-hint">커버를 누르면 전체 가사가 열립니다. 좌우로 밀어 곡을 바꾸고 위아래로 밀어 음량을 조절하세요. 가사 화면에서 원하는 줄을 누르면 해당 위치로 이동합니다.</p>
  </section>;
}

export function applyNight() {
  document.documentElement.classList.toggle('night18',localStorage.night==='on');
  document.documentElement.style.setProperty('--dim18',String(1-Number(localStorage.dim||90)/100));
}
