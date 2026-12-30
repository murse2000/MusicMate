import QRCode from 'qrcode';
import {useState,useEffect} from 'react';
import {send} from './music-ui';

function Connection({status,scope}) {
  const [url,pin]=status.split('|');
  const [image,setImage]=useState('');
  useEffect(()=>{
    let active=true;
    if(url.startsWith('http://')) QRCode.toDataURL(url,{width:210,margin:4}).then(data=>{if(active)setImage(data)});
    return ()=>{active=false};
  },[url]);
  if(url==='승인 요청') return <div role="status"><p>{pin} 기기의 연결을 승인할까요?</p>
    {['approve','deny'].map(action=><button key={action} className="effect-chip" onClick={()=>send('transfer',{action,scope})}>{action==='approve'?'승인':'거절'}</button>)}</div>;
  if(!url.startsWith('http://')) return <p role="status">{status}</p>;
  return <div role="status" style={{textAlign:'center'}}>
    {image && <img alt="PC 연결 주소 QR" src={image} style={{margin:'12px auto',borderRadius:12}}/>}
    <strong style={{fontSize:24,letterSpacing:5}}>{pin}</strong>
    <p style={{overflowWrap:'anywhere',WebkitUserSelect:'text',userSelect:'text'}}>{url}</p>
    <button className="effect-chip" onClick={()=>send('copyPc',{url})}>주소 복사</button>
  </div>;
}

export function StudioPanel() {
  const [state,set] = useState(null);
  const [selected,select] = useState('');
  const [scope,pick] = useState('favorites');
  const [status,report] = useState('');
  const [theme,tint] = useState(localStorage.albumTheme!=='off');
  useEffect(()=>{
    window.studioState = data => set(JSON.parse(data));
    window.syncInfo = report;
    const refresh = () => send('studio');
    refresh();
    window.addEventListener('focus',refresh);
    return ()=> {
      window.removeEventListener('focus',refresh);
      window.studioState=window.syncInfo=()=>{};
    };
  },[]);
  if(!state) return null;
  const {devices,current,lists,config:c,allowed}=state;
  const device=selected||current;
  const profile=c[device]||{};
  const vehicle=device==='androidAuto'||profile.vehicle;
  const clock=min=>[Math.floor(min/60),min%60].map(n=>String(n).padStart(2,'0')).join(':');
  const minutes=s=>{const [h,m]=s.split(':').map(Number);return h*60+m};
  const bands=c.bands||[0,0,0,0,0];
  function save(change) {
    const config={...c,...change};
    set({...state,config});
    send('saveStudio',config);
  }
  const update=change=>save({[device]:{...profile,...change}});
  const options=<><option value="favorites">즐겨찾기</option><option value="all">전체 곡</option>
    {lists.map(l=><option key={l.id} value={l.id}>{l.name}</option>)}</>;
  return <>
    <section className="panel studio">
      <h2 className="section-label">재생 스튜디오</h2>
      <label>재생 속도 · {c.speed||1}배<input type="range" min=".5" max="2" step=".05" value={c.speed||1} onChange={e=>save({speed:+e.target.value})}/></label>
      <label>크로스페이드 · {c.fade ? c.fade+'초':'끄기'}<input type="range" min="0" max="12" value={c.fade||0} onChange={e=>save({fade:+e.target.value})}/></label>
      <div className="effect-chips">
        {Object.entries({smart:'스마트 셔플',silence:'무음 건너뛰기'}).map(([key,label])=>{
          const active=c[key]??(key==='smart');
          return <button key={key} aria-pressed={active} className={'effect-chip '+(active?'selected':'')} onClick={()=>save({[key]:!active})}>{label}</button>;
        })}
        <button className={'effect-chip '+(theme?'selected':'')} onClick={()=>{localStorage.albumTheme=theme?'off':'on';tint(!theme)}}>앨범 색상</button>
      </div>
      <p className="theme-hint">셔플을 켜면 같은 가수와 최근 24시간 동안 들은 곡을 뒤로 보냅니다. 취침 타이머와 구간 반복 중에는 크로스페이드가 쉽니다.</p>
      <h3>사용자 EQ</h3>
      {['저음','중저음','중음','중고음','고음'].map((name,i)=><label key={name}>{name} · {bands[i]} dB
        <input type="range" min="-12" max="12" value={bands[i]} onChange={e=>{
          const next=[...bands]; next[i]=+e.target.value; save({bands:next});
        }}/></label>)}
      <p className="theme-hint">아래 이퀄라이저에서 사용자 프리셋을 선택하세요. 주파수는 기기별로 다릅니다.</p>
    </section>
    <section className="panel studio">
      <h2 className="section-label">Android Auto · 기기별 재생</h2>
      {!allowed && <button className="effect-chip" onClick={()=>send('devices')}>블루투스 기기 접근 허용</button>}
      <label>출력 기기<select value={device} onChange={e=>select(e.target.value)}>
        {Object.entries(devices).map(([id,name])=><option key={id} value={id}>{name}{id===current?' · 연결됨':''}</option>)}</select></label>
      {device!=="androidAuto" && <label>음향<select value={profile.eq||''} onChange={e=>update({eq:e.target.value})}>
        {['기본 설정','플랫','저음 강조','보컬','록','사용자'].map((name,i)=><option key={i} value={['','flat','bass','vocal','rock','custom'][i]}>{name}</option>)}</select></label>}
      {device.includes(':') && <button className={'effect-chip '+(vehicle?'selected':'')} aria-pressed={!!vehicle}
        onClick={()=>update({vehicle:!vehicle,auto:false,scope:''})}>차량으로 지정</button>}
      {(device.includes(':') || vehicle) && <>
        <label>연결 시 재생<select value={profile.auto?profile.scope:''} onChange={e=>update({auto:!!e.target.value,scope:e.target.value})}>
          <option value="">자동 재생 끄기</option>
          {vehicle && <><option value="driveResume">차량별 이어듣기</option><option value="driveMix">드라이브 믹스</option></>}{options}</select></label>
        {vehicle && <>
          <div className="effect-chips">
            {[[ "stop","해제 시 정지",true ],["pauseGuidance","안내 중 일시정지",false],["weekends","주말 포함",false]].map(([key,label,fallback])=>{
              const on=profile[key]??fallback;
              return <button key={key} className={'effect-chip '+(on?'selected':'')} aria-pressed={on}
                onClick={()=>update({[key]:!on})}>{label}</button>;
            })}
          </div>
          <p className="theme-hint">안내 중 일시정지를 끄면 Android의 기본 음량 감소를 사용합니다. 내비게이션의 오디오 포커스 요청에 따라 동작합니다.</p>
          {['driveAM','drivePM'].map((key,i)=>{
            const start=profile[key+'Start']??(i?1020:420),end=profile[key+'End']??(i?1200:600);
            return <div className="commute" key={key}>
              <label>{i?'퇴근길':'출근길'}<select value={profile[key]||''} onChange={e=>update({[key]:e.target.value})}>
                <option value="">사용 안 함</option><option value="driveMix">드라이브 믹스</option>{options}</select></label>
              {profile[key] && <><div className="drive-hours">
                {['Start','End'].map((suffix,n)=><input key={suffix} type="time" aria-label={(i?'퇴근':'출근')+(n?' 종료':' 시작')}
                  value={clock(n?end:start)} onChange={e=>{if(e.target.value)update({[key+suffix]:minutes(e.target.value)})}}/>)}
              </div>{start>=end && <p role="alert">종료 시간이 더 늦어야 적용됩니다.</p>}</>}
            </div>
          })}
          <p className="theme-hint">{profile.auto?'연결 시 출근길 → 퇴근길 → 기본 재생 순으로 적용합니다.':'연결 시 재생을 켜면 출퇴근 시간표가 적용됩니다.'} 차량별 설정이 공통 설정보다 우선합니다.</p>
        </>}
        <p className="theme-hint">차량과 이어폰별로 저장됩니다. 백그라운드 실행 제한에 따라 연결 시 재생이 지연될 수 있습니다.</p>
      </>}
    </section>
    <section className="panel studio">
      <h2 className="section-label">음악 파일 전송</h2>
      <label>보낼 음악<select value={scope} onChange={e=>pick(e.target.value)}>{options}</select></label>
      <div className="effect-chips">
        {Object.entries({watch:'워치로 보내기',upload:'WebDAV 백업',restore:'최근 백업 복원',retry:'중단된 전송 재시도',start:'PC 전송 열기',stop:'PC 전송 닫기'}).map(([action,name])=>
          <button className="effect-chip" key={action} onClick={()=>{report('처리 중…');send('transfer',{action,scope})}}>{name}</button>)}
      </div>
      <p className="theme-hint">워치 앱도 v0.18 이상이 필요합니다. WebDAV와 워치는 완료된 곡을 건너뛰고 중단된 곡부터 다시 전송합니다.</p>
      <p className="theme-hint">PC에서 주소를 열고 6자리 코드를 입력한 뒤 휴대전화에서 승인하세요. 연결은 10분 후 종료됩니다. HTTP로 전송되므로 신뢰하는 Wi-Fi에서만 사용하세요.</p>
      <Connection status={status} scope={scope}/>
    </section>
  </>;
}
