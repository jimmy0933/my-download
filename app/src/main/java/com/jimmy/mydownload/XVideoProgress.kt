package com.jimmy.mydownload

/**
 * Optional X progress controls. Both switches default to false, preserving
 * X's original UI. Never resize, reparent, restyle, or reload a video element.
 *
 * The original timeline filter marks only thin seek elements. It does not
 * hide the player, its control row, or any parent container.
 */
internal fun xVideoProgressScript(options: XDisplayOptions): String {
    val settings = "{hideNative:" + options.hideNativeXVideoProgress +
        ",showCustom:" + options.showCustomXVideoProgress +
        // The "author shortcut" switch was removed (the player overlay is handled by
        // X_MEDIAVIEWER_INFO_SCRIPT); the native-title hiding follows the custom bar.
        ",hideAuthor:false" +
        ",hideNativeTitle:" + options.showCustomXVideoProgress +
        ",autoHideSeconds:" + options.customXProgressAutoHideSeconds.coerceIn(0, 30) + "}"
    return X_OPTIONAL_VIDEO_PROGRESS_SCRIPT
        .replace("__SETTINGS__", settings)
        .replace("__DEDICATED_VIEWER__", X_DEDICATED_X_VIDEO_VIEWER_SCRIPT)
}

private val X_OPTIONAL_VIDEO_PROGRESS_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return 'not-x';

  const settings = __SETTINGS__;
  // Fully opt-in: with both switches off, leave X's DOM and playback
  // rendering unchanged. Previously saved overlay settings are not reused.
  if (!settings.hideNative && !settings.showCustom && !settings.hideAuthor &&
      !settings.hideNativeTitle && !window.__mydownloadOptionalXSeek)
    return 'untouched-native';
  const state = window.__mydownloadOptionalXSeek ||
    (window.__mydownloadOptionalXSeek = {
      root:null,zone:null,line:null,fill:null,video:null,seekVideo:null,
      playButton:null,pauseButton:null,elapsedNode:null,durationNode:null,
      seeking:false,pointerId:null,oldTracks:new Set(),authorLinks:new Set(),
      lastFraction:-1,observer:null,refresh:null,busy:false,
      boundVideo:null,boundListener:null,settings:null,
      nativeToggle:null,nativeToggleMarks:new Set(),
      barShown:false,autoHideTimer:null,autoHideDelay:null,
      tapListenerInstalled:false,tapStart:null,
      bottomFadeNodes:new Set(),clearBottomFade:null,refreshBottomFade:null,
      nativeTitleNodes:new Set(),clearNativeTitle:null,refreshNativeTitle:null,
      overlayVideo:null
    });

  state.settings=settings;
  state.authorLinks=state.authorLinks||new Set();
  // v2 adds the route-wide /mediaviewer rule; drop the stale v1 stylesheet.
  const mediaviewerRoute=()=>
    /\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname);
  const syncRouteFlag=()=>{
    if(mediaviewerRoute())
      document.documentElement.setAttribute('data-mydownload-mediaviewer','1');
    else document.documentElement.removeAttribute('data-mydownload-mediaviewer');
  };
  syncRouteFlag();
  document.getElementById('mydownload-optional-native-seek-css')?.remove();
  document.getElementById('mydownload-optional-native-seek-css-v2')?.remove();
  document.getElementById('mydownload-optional-native-seek-css-v3')?.remove();
  document.getElementById('mydownload-optional-native-seek-css-v4')?.remove();
  const cssId='mydownload-optional-native-seek-css-v5';
  if (!document.getElementById(cssId)) {
    const style=document.createElement('style');
    style.id=cssId;
    // Apply to future X controls BEFORE they are measured or individually
    // tagged. CSS persists across React video changes, preventing a one-frame
    // reappearance while the next seekbar mounts.
    style.textContent=`
      html[data-mydownload-timeline-pref="1"]
      [data-mydownload-x-native-track="1"],
      html[data-mydownload-timeline-pref="1"]
      :is([data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],
          [data-testid="videoPlayer"],#layers [role="dialog"]:has(video))
      :is(
        [role="slider"]:not([aria-label*="volume" i]):not([aria-label*="音量"]):not([data-testid*="volume" i]),
        input[type="range"]:not([aria-label*="volume" i]):not([aria-label*="音量"]),
        [data-testid*="seek" i],[data-testid*="scrub" i],
        [data-testid*="video-progress" i],[data-testid*="video-timeline" i],
        [aria-label*="seek" i],[aria-label*="timeline" i],
        [aria-label*="播放進度"]
      ) {
        opacity:0 !important;
        pointer-events:none !important;
      }
      /* X's /mediaviewer has none of the containers above, so hide the native seek
         bar for the whole route; otherwise it flashes on every swipe until the
         script has found and marked it. Never touch our own progress bar. */
      html[data-mydownload-timeline-pref="1"][data-mydownload-mediaviewer="1"]
      :is(
        [role="slider"]:not([aria-label*="volume" i]):not([aria-label*="音量"]):not([data-testid*="volume" i]),
        input[type="range"]:not([aria-label*="volume" i]):not([aria-label*="音量"]),
        [data-testid*="seek" i],[data-testid*="scrub" i],
        [data-testid*="video-progress" i],[data-testid*="video-timeline" i],
        [aria-label*="seek" i],[aria-label*="播放進度"]
      ):not(#mydownload-optional-x-progress):not(#mydownload-optional-x-progress *):not(:has(video,[data-testid="like"],[data-testid="unlike"],[data-testid="bookmark"],
                 [data-testid="removeBookmark"],[data-testid="reply"],[data-testid="retweet"])) {
        opacity:0 !important;
        pointer-events:none !important;
      }
      /* Home / list feeds: a tap opens the video in the app's own viewer, so X's inline
         seek line on feed videos is useless clutter. Hide it (not the volume slider). */
      html[data-mydownload-timeline-pref="1"]
      article :is(
        [aria-label="搜尋滑桿"],[aria-label*="Seek slider" i],
        [role="slider"]:not([aria-label*="volume" i]):not([aria-label*="音量"]):not([data-testid*="volume" i])
      ) {
        opacity:0 !important;
        pointer-events:none !important;
      }
      html[data-mydownload-hide-x-author="1"]
      [data-mydownload-x-author-shortcut="1"],
      html[data-mydownload-hide-x-native-toggle="1"]
      [data-mydownload-x-native-toggle="1"] {
        opacity:0 !important;
        pointer-events:none !important;
      }
      html[data-mydownload-hide-x-native-toggle="1"]
      :is([data-testid="videoPlayer"],[data-testid="vss-scroll-view"],
          [data-testid="immersive-viewer"])
      :is(button,[role="button"]):is(
          [aria-label="Play" i],[aria-label="Pause" i],
          [aria-label="播放"],[aria-label="暫停"],
          [data-testid="playButton"],[data-testid="pauseButton"],
          [data-testid*="videoPlayButton" i],
          [data-testid*="videoPauseButton" i]
      ) {
        opacity:0 !important;
        pointer-events:none !important;
      }
      /* These marks are applied only inside the active X video viewer.
         Keep controls and video untouched; remove only dark gradient paint. */
      html[data-mydownload-simplify-x-player="1"]
      [data-mydownload-x-bottom-fade~="bg"] {
        background-image:none !important;
      }
      html[data-mydownload-simplify-x-player="1"]
      [data-mydownload-x-bottom-fade~="before"]::before {
        background-image:none !important;
      }
      html[data-mydownload-simplify-x-player="1"]
      [data-mydownload-x-bottom-fade~="after"]::after {
        background-image:none !important;
      }
      html[data-mydownload-hide-x-native-title="1"]
      [data-mydownload-x-native-title="1"] {
        opacity:0 !important;
        visibility:hidden !important;
        pointer-events:none !important;
      }
    `;
    (document.head || document.documentElement).appendChild(style);
  }

  const clearNative=()=>{
    for (const el of state.oldTracks) {
      if (el.isConnected) el.removeAttribute('data-mydownload-x-native-track');
    }
    state.oldTracks.clear();
    document.documentElement.removeAttribute('data-mydownload-hide-x-timeline');
  };

  const fadeAttr='data-mydownload-x-bottom-fade';
  const nativeTitleAttr='data-mydownload-x-native-title';
  state.bottomFadeNodes=state.bottomFadeNodes||new Set();
  state.nativeTitleNodes=state.nativeTitleNodes||new Set();

  // X moves its controls/title around on rotation and between carousel
  // clips. Match the active visible video, never a generic feed post.
  const activeViewer=video=>{
    if(!video)return null;
    const direct=video.closest(
      '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
      '#layers [role="dialog"]');
    if(direct)return direct;
    const immersive=document.querySelector(
      '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"]');
    if(immersive?.contains(video))return immersive;
    const layers=document.getElementById('layers');
    if(layers?.contains(video))return layers;
    if(window.__mydownloadVideoFullscreen?.enabled ||
        /\/status\/\d+\/(?:(?:video|photo)\/\d+|mediaviewer)\/?$/i.test(location.pathname)){
      let container=video.parentElement;
      for(let i=0;i<5&&container?.parentElement &&
          container.parentElement!==document.body;i++)
        container=container.parentElement;
      return container;
    }
    return null;
  };

  // X reuses the same atomic CSS classes for the gradient on every card. Learn
  // the class signature once and add a persistent rule, so the NEXT card's
  // gradient is already removed on its first paint (no dark flash while the
  // per-node scan catches up).
  state.fadeSignatures=state.fadeSignatures||new Set();
  state.rememberFadeSignature=(node,modes)=>{
    try{
      const names=typeof node.className==='string'?
        node.className.split(/\s+/).filter(Boolean):[];
      if(!names.length||names.length>14)return;
      const sel=names.map(n=>'.'+CSS.escape(n)).join('');
      const base='html[data-mydownload-simplify-x-player="1"] '+sel;
      const rules=[];
      if(modes.includes('bg'))rules.push(base+'{background-image:none!important}');
      if(modes.includes('before'))
        rules.push(base+'::before{background-image:none!important}');
      if(modes.includes('after'))
        rules.push(base+'::after{background-image:none!important}');
      let changed=false;
      for(const r of rules)if(!state.fadeSignatures.has(r)){
        if(state.fadeSignatures.size>=40)return;
        state.fadeSignatures.add(r);changed=true;
      }
      if(!changed)return;
      let sheet=document.getElementById('mydownload-x-fade-signature-css');
      if(!sheet){
        sheet=document.createElement('style');
        sheet.id='mydownload-x-fade-signature-css';
        (document.head||document.documentElement).appendChild(sheet);
      }
      sheet.textContent=Array.from(state.fadeSignatures).join('\n');
    }catch(_){}
  };

  state.clearBottomFade=()=>{
    document.documentElement.removeAttribute('data-mydownload-simplify-x-player');
    for(const node of state.bottomFadeNodes){
      if(node.isConnected)node.removeAttribute(fadeAttr);
    }
    state.bottomFadeNodes.clear();
  };

  // The old implementation restored X's gradient when the custom seekbar
  // auto-hid, leaving the whole lower half dark. Keep fade cleanup
  // independent of the progress bar's visibility and countdown.
  state.refreshBottomFade=()=>{
    const video=state.video;
    if(!video||!state.settings?.showCustom){
      state.clearBottomFade?.();return;
    }
    const viewer=activeViewer(video);
    if(!viewer)return;
    const vr=video.getBoundingClientRect();
    if(vr.width<120||vr.height<90)return;
    document.documentElement.setAttribute('data-mydownload-simplify-x-player','1');
    const darkGradient=css=>{
      const image=css?.backgroundImage||'';
      if(!/gradient\(/i.test(image)||/url\(/i.test(image))return false;
      return /rgba?\(\s*0\s*[, ]\s*0\s*[, ]\s*0\b|#000\b|#000000\b|#111\b|#111111\b/i.test(image) ||
        /rgb\(\s*0\s+0\s+0\s*\//i.test(image);
    };
    let examined=0;
    for(const node of viewer.querySelectorAll('div,section,aside')){
      if(++examined>1800)break;
      if(node===video||node===state.root ||
         node.closest('#mydownload-optional-x-progress'))continue;
      // A gradient can cover most of the video in landscape, not just the
      // last 44%. Only remove the paint, never hide/reposition the element.
      const r=node.getBoundingClientRect();
      if(r.width<innerWidth*.54||r.height<32 ||
         r.height>innerHeight*1.1 ||
         r.top>innerHeight*.78||r.bottom<innerHeight*.72||
         r.left>innerWidth*.40||r.right<innerWidth*.60)continue;
      if(node.hasAttribute(fadeAttr)){
        state.bottomFadeNodes.add(node);continue;
      }
      const hasMedia=node.contains(video)||!!node.querySelector('video,canvas');
      let modes=[];
      if(!hasMedia&&darkGradient(getComputedStyle(node)))modes.push('bg');
      try{
        if(darkGradient(getComputedStyle(node,'::before')))modes.push('before');
        if(darkGradient(getComputedStyle(node,'::after')))modes.push('after');
      }catch(_){}
      if(!modes.length)continue;
      node.setAttribute(fadeAttr,modes.join(' '));
      state.bottomFadeNodes.add(node);
      state.rememberFadeSignature?.(node,modes);
    }
    for(const node of state.bottomFadeNodes){
      if(!node.isConnected){
        state.bottomFadeNodes.delete(node);
      }
    }
  };

  state.clearNativeTitle=()=>{
    document.documentElement.removeAttribute(
      'data-mydownload-hide-x-native-title');
    for(const node of state.nativeTitleNodes){
      if(node.isConnected)node.removeAttribute(nativeTitleAttr);
    }
    state.nativeTitleNodes.clear();
  };

  state.refreshNativeTitle=()=>{
    const video=state.video;
    if(!video||!state.settings?.hideNativeTitle){
      state.clearNativeTitle?.();return;
    }
    const viewer=activeViewer(video);
    if(!viewer)return;
    document.documentElement.setAttribute(
      'data-mydownload-hide-x-native-title','1');
    const vr=video.getBoundingClientRect();
    // "來自 〈creator〉" is X's transient native video attribution.
    // Match the small left-side badge, NOT generic tweet text/author cards.
    let visited=0;
    for(const leaf of viewer.querySelectorAll('span,div,p,small')){
      if(++visited>3200)break;
      if(leaf.childElementCount>0 ||
          leaf.closest('#mydownload-optional-x-progress'))continue;
      const value=(leaf.textContent||'').trim().replace(/\s+/g,' ');
      if(!/^(來自|来自|From:?|來自 .{1,75}|来自 .{1,75}|From:?\s+.{1,75})$/i.test(value))
        continue;
      const r=leaf.getBoundingClientRect();
      if(r.width<5||r.height<8||r.height>85||
         r.left<0||r.left>innerWidth*.44 ||
         r.top<Math.max(vr.top,innerHeight*.16)||
         r.bottom>Math.min(innerHeight-8,vr.bottom+35))continue;
      let candidate=leaf;
      // Climb only through the compact attribution row, so the black
      // profile badge disappears with the "來自" label.
      for(let depth=0;depth<4;depth++){
        const parent=candidate.parentElement;
        if(!parent||parent===viewer||parent.contains(video)||
           parent.contains(state.root)||
           parent.querySelector('video,canvas,button,[role="button"]'))
          break;
        const p=parent.getBoundingClientRect();
        const txt=(parent.textContent||'').trim();
        if(p.width>innerWidth*.64||p.height>90 ||
           p.left<0||p.left>innerWidth*.44||
           p.top<vr.top-10||p.bottom>innerHeight+5||txt.length>110)
          break;
        candidate=parent;
      }
      if(candidate.hasAttribute(nativeTitleAttr))continue;
      candidate.setAttribute(nativeTitleAttr,'1');
      state.nativeTitleNodes.add(candidate);
    }
    for(const node of state.nativeTitleNodes){
      if(!node.isConnected)state.nativeTitleNodes.delete(node);
    }
  };

  const cancelHideTimer=()=>{
    if(state.autoHideTimer!==null){
      clearTimeout(state.autoHideTimer);
      state.autoHideTimer=null;
    }
  };
  state.revealBar=()=>{
    if(!state.root?.isConnected || !state.video ||
        !state.settings?.showCustom)return;
    cancelHideTimer();
    state.barShown=true;
    state.root.style.display='flex';
    const seconds=Math.max(0,Math.min(30,
      Math.round(Number(state.settings.autoHideSeconds)||0)));
    // A seek drag can last longer than the timer. Only start counting when
    // the finger is released, not during pointer capture.
    if(seconds>0&&!state.seeking){
      state.autoHideTimer=setTimeout(()=>{
        state.autoHideTimer=null;
        if(!state.seeking&&state.barShown&&state.settings?.showCustom &&
            state.root?.isConnected){
          state.root.style.display='none';
          state.barShown=false;
        }
      },seconds*1000);
    }
  };

  // Like / bookmark / share / repost / reply presses must not pop the bar up.
  const actionTarget=el=>!!el.closest(
    '[data-testid="share"],[data-testid="like"],[data-testid="unlike"],'+
    '[data-testid="bookmark"],[data-testid="removeBookmark"],'+
    '[aria-label*="喜歡"],[aria-label*="書籤"],[aria-label*="分享"],'+
    '[aria-label*="轉貼"],[aria-label*="回覆"],[aria-label*="Like" i],'+
    '[aria-label*="Bookmark" i],[aria-label*="Share" i],[aria-label*="Repost" i],'+
    '[aria-label*="Reply" i]');
  // Once per document: a short SINGLE tap in the currently visible video
  // reveals our controls. Never cancel X's touch event or its swipe gestures,
  // and never confuse a swipe, pinch or download button press with a tap.
  if(!state.tapListenerInstalled){
    state.tapListenerInstalled=true;
    document.addEventListener('touchstart',event=>{
      state.tapStart=null;
      if(!state.settings?.showCustom||!state.video ||
         event.touches.length!==1)return;
      const t=event.touches[0];
      state.tapStart={x:t.clientX,y:t.clientY,time:performance.now(),
        video:state.video};
    },{capture:true,passive:true});
    document.addEventListener('touchmove',event=>{
      const start=state.tapStart;
      if(!start)return;
      if(event.touches.length!==1){
        state.tapStart=null;return;
      }
      const t=event.touches[0];
      if(Math.hypot(start.x-t.clientX,start.y-t.clientY)>18)
        state.tapStart=null;
    },{capture:true,passive:true});
    document.addEventListener('touchend',event=>{
      const start=state.tapStart;
      state.tapStart=null;
      if(!start || !state.settings?.showCustom ||
         event.touches.length!==0 || event.changedTouches.length!==1 ||
         start.video!==state.video)return;
      const t=event.changedTouches[0];
      if(performance.now()-start.time>340 ||
         Math.hypot(start.x-t.clientX,start.y-t.clientY)>18)return;
      const target=event.target;
      if(target instanceof Element&&(target.closest(
        '#mydownload-optional-x-progress,a[href],input')||actionTarget(target)))return;
      const r=state.video.getBoundingClientRect();
      // Also the strip right under the picture, where X keeps its own controls.
      if(t.clientX<r.left||t.clientX>r.right||
         t.clientY<r.top||t.clientY>Math.min(innerHeight,r.bottom+140))return;
      state.revealBar?.();
    },{capture:true,passive:true});
    document.addEventListener('touchcancel',()=>{
      state.tapStart=null;
    },{capture:true,passive:true});
    // Pointer/mouse support when running in WebView with a pointing device.
    document.addEventListener('click',event=>{
      if(!state.settings?.showCustom || !state.video ||
         event.detail===0)return;
      const target=event.target;
      if(target instanceof Element&&(target.closest(
        '#mydownload-optional-x-progress,a[href],input')||actionTarget(target)))return;
      const r=state.video.getBoundingClientRect();
      if(event.clientX>=r.left&&event.clientX<=r.right&&
         event.clientY>=r.top&&event.clientY<=Math.min(innerHeight,r.bottom+140))
        state.revealBar?.();
    },{capture:true,passive:true});
  }

  const create=()=>{
    if (state.root?.isConnected) return;
    // Only a narrow control strip receives touches; the rest of the
    // WebView, video surface and X's vertical swipe carousel are untouched.
    const root=document.createElement('div');
    root.id='mydownload-optional-x-progress';
    Object.assign(root.style,{
      position:'fixed',left:'12px',right:'12px',
      bottom:'60px',height:'56px',zIndex:'2147483647',
      display:'none',alignItems:'center',gap:'7px',
      pointerEvents:'none',background:'transparent',
      boxSizing:'border-box',isolation:'isolate'
    });
    const control=(text,label)=>{
      const button=document.createElement('button');
      button.type='button';
      button.textContent=text;
      button.setAttribute('aria-label',label);
      button.title=label;
      Object.assign(button.style,{
        flex:'0 0 38px',width:'38px',height:'38px',
        border:'1px solid rgba(215,235,242,.35)',borderRadius:'22px',
        background:'rgba(9,20,33,.68)',color:'#f0ffff',
        fontSize:'19px',fontWeight:'700',padding:'0',
        display:'flex',alignItems:'center',justifyContent:'center',
        appearance:'none',WebkitAppearance:'none',
        zIndex:'2',position:'relative',
        cursor:'pointer',pointerEvents:'auto',touchAction:'manipulation'
      });
      // X's author layer has pointer and click handlers. Prevent them
      // receiving new control gestures, but keep our own click handler active.
      for(const type of ['pointerdown','pointerup','touchstart','touchend']){
        button.addEventListener(type,event=>event.stopPropagation());
      }
      return button;
    };
    // A single toggle always stays on the LEFT. Its icon and accessible
    // label follow the media's actual paused/playing state.
    const toggle=control('▶','播放影片');
    const middle=document.createElement('div');
    Object.assign(middle.style,{
      flex:'1 1 auto',minWidth:'0',display:'flex',
      flexDirection:'column',justifyContent:'center',gap:'3px'
    });
    const clocks=document.createElement('div');
    Object.assign(clocks.style,{
      display:'flex',justifyContent:'space-between',
      color:'#f1fbff',fontSize:'12px',fontFamily:'system-ui,sans-serif',
      lineHeight:'16px',textShadow:'0 1px 3px rgba(0,0,0,.85)',
      fontVariantNumeric:'tabular-nums',pointerEvents:'none'
    });
    const elapsed=document.createElement('span');
    const duration=document.createElement('span');
    const elapsedNode=document.createTextNode('0:00');
    const durationNode=document.createTextNode('--:--');
    elapsed.appendChild(elapsedNode);duration.appendChild(durationNode);
    clocks.appendChild(elapsed);clocks.appendChild(duration);
    const zone=document.createElement('div');
    zone.setAttribute('role','slider');
    zone.setAttribute('aria-label','自訂影片播放進度');
    zone.setAttribute('aria-valuemin','0');
    zone.setAttribute('aria-valuemax','100');
    zone.setAttribute('aria-valuenow','0');
    zone.tabIndex=0;
    Object.assign(zone.style,{
      height:'27px',width:'100%',display:'flex',alignItems:'center',
      touchAction:'none',pointerEvents:'auto',cursor:'pointer'
    });
    const line=document.createElement('div');
    Object.assign(line.style,{
      background:'rgba(219,233,240,.62)',width:'100%',
      height:'5px',borderRadius:'5px',overflow:'hidden'
    });
    const fill=document.createElement('div');
    Object.assign(fill.style,{
      height:'100%',width:'0%',background:'#27DBB3',
      borderRadius:'5px'
    });
    line.appendChild(fill);zone.appendChild(line);
    middle.appendChild(clocks);middle.appendChild(zone);
    root.appendChild(toggle);root.appendChild(middle);
    // Stay above X's author/content portal. X mounts its video UI under
    // #layers; placing our controls at the end of that layer avoids
    // underlying profile links intercepting taps.
    (document.getElementById('layers')||document.body||
      document.documentElement).appendChild(root);
    state.root=root;state.zone=zone;state.line=line;state.fill=fill;
    state.playButton=toggle;state.pauseButton=null;
    state.elapsedNode=elapsedNode;state.durationNode=durationNode;
    state.lastFraction=-1;
    state.barShown=false;

    // X sometimes keeps its own React-controlled play state. Dispatch the
    // equivalent action through X's original toggle (hidden visually but
    // preserved), then set HTMLVideoElement state as an idempotent fallback.
    const setPlayback=shouldPlay=>{
      const video=state.video;
      if(!video || (shouldPlay?!video.paused:video.paused))return;
      const native=state.nativeToggle;
      if(native?.isConnected){
        try{native.click();}catch(_){}
      }
      try{
        if(shouldPlay){
          if(video.paused){
            const result=video.play();
            result?.catch?.(()=>{});
          }
        }else if(!video.paused)video.pause();
      }catch(_){}
      state.updateClock?.();
    };
    toggle.addEventListener('click',event=>{
      event.preventDefault();event.stopPropagation();
      const video=state.video;
      if(!video)return;
      // Derive intent at tap time from the active video, never from a cached
      // icon, so external X playback/pauses remain in sync.
      setPlayback(video.paused);
      state.revealBar?.();
    });

    const setTime=event=>{
      const v=state.seekVideo;
      if (!v || !Number.isFinite(v.duration) || v.duration<=0) return;
      const r=zone.getBoundingClientRect();
      if (!r.width) return;
      const fraction=Math.max(0,Math.min(1,(event.clientX-r.left)/r.width));
      let target=fraction*v.duration;
      if (v.seekable?.length) {
        const earliest=v.seekable.start(0);
        const latest=v.seekable.end(v.seekable.length-1);
        if (latest>=earliest) target=Math.max(earliest,Math.min(latest,target));
      }
      try { v.currentTime=target; } catch (_) {}
      state.updateProgress(fraction);
      state.updateClock?.();
    };
    zone.addEventListener('pointerdown',event=>{
      const v=state.video;
      if (!v || !Number.isFinite(v.duration) || v.duration<=0) return;
      event.preventDefault();event.stopPropagation();
      state.seeking=true;state.seekVideo=v;state.pointerId=event.pointerId;
      state.revealBar?.();
      try { zone.setPointerCapture(event.pointerId); } catch (_) {}
      setTime(event);
    });
    zone.addEventListener('pointermove',event=>{
      if (!state.seeking || event.pointerId!==state.pointerId) return;
      event.preventDefault();event.stopPropagation();setTime(event);
    });
    const finish=event=>{
      if (!state.seeking || event.pointerId!==state.pointerId) return;
      event.preventDefault();event.stopPropagation();
      if (event.type==='pointerup') setTime(event);
      try { zone.releasePointerCapture(event.pointerId); } catch (_) {}
      state.seeking=false;state.seekVideo=null;state.pointerId=null;
      state.updateClock?.();
      state.revealBar?.();
    };
    zone.addEventListener('pointerup',finish);
    zone.addEventListener('pointercancel',finish);
    zone.addEventListener('keydown',event=>{
      const v=state.video;
      if (!v || !Number.isFinite(v.duration) || v.duration<=0) return;
      const step=event.key==='ArrowRight'?5:event.key==='ArrowLeft'?-5:0;
      if (!step) return;
      event.preventDefault();event.stopPropagation();
      try { v.currentTime=Math.max(0,Math.min(v.duration,v.currentTime+step)); }
      catch (_) {}
      state.revealBar?.();
    });
  };

  state.updateProgress=fraction=>{
    if (!state.fill || !state.zone) return;
    const safe=Math.max(0,Math.min(1,Number.isFinite(fraction)?fraction:0));
    if (Math.abs(safe-state.lastFraction)>0.0008) {
      state.fill.style.width=(100*safe).toFixed(2)+'%';
      state.zone.setAttribute('aria-valuenow',String(Math.round(100*safe)));
      state.lastFraction=safe;
    }
  };

  // Use existing <video> media events to update time without timers, video
  // reloads or WebView polling. Text node changes don't trigger childList.
  const clock=seconds=>{
    if(!Number.isFinite(seconds)||seconds<0)return '--:--';
    const n=Math.floor(seconds);
    const h=Math.floor(n/3600),m=Math.floor(n%3600/60),sec=n%60;
    const pad=v=>String(v).padStart(2,'0');
    return h>0?h+':'+pad(m)+':'+pad(sec):m+':'+pad(sec);
  };
  state.updateClock=()=>{
    const video=state.video;
    if(!video||!state.elapsedNode||!state.durationNode)return;
    const elapsed=clock(video.currentTime);
    const duration=clock(video.duration);
    if(state.elapsedNode.nodeValue!==elapsed)state.elapsedNode.nodeValue=elapsed;
    if(state.durationNode.nodeValue!==duration)state.durationNode.nodeValue=duration;
    if(state.playButton){
      const paused=!!video.paused;
      const nextIcon=paused?'▶':'❚❚';
      const nextLabel=paused?'播放影片':'暫停影片';
      if(state.playButton.textContent!==nextIcon)
        state.playButton.textContent=nextIcon;
      if(state.playButton.getAttribute('aria-label')!==nextLabel){
        state.playButton.setAttribute('aria-label',nextLabel);
        state.playButton.title=nextLabel;
      }
      state.playButton.style.opacity='1';
    }
  };
  const videoEvents=[
    'timeupdate','durationchange','loadedmetadata','seeking','seeked',
    'play','pause','playing','ended'
  ];
  const bindVideo=video=>{
    if(state.boundVideo===video)return;
    if(state.boundVideo&&state.boundListener){
      for(const name of videoEvents){
        state.boundVideo.removeEventListener(name,state.boundListener);
      }
    }
    state.boundVideo=video;
    if(!video)return;
    if(!state.boundListener){
      state.boundListener=()=>{
        const active=state.video;
        if(!active)return;
        state.updateClock?.();
        if(!state.seeking&&Number.isFinite(active.duration)&&active.duration>0)
          state.updateProgress(active.currentTime/active.duration);
      };
    }
    for(const name of videoEvents)video.addEventListener(name,state.boundListener);
  };

  const currentVideo=()=>{
    // Use the EXACT same viewer predicate as the native Android download
    // shortcut. Neither stale fullscreen state nor a post/status URL may
    // turn an autoplay feed-card video into a global fullscreen timeline.
    if(!__DEDICATED_VIEWER__)return null;
    const visibleRoots=Array.from(document.querySelectorAll(
      '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
      '#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])'
    )).filter(root=>{
      if(root.closest('[aria-hidden="true"],[inert]'))return false;
      const r=root.getBoundingClientRect();
      if(r.width<innerWidth*.54||r.height<innerHeight*.65 ||
         r.top>innerHeight*.23||r.bottom<innerHeight*.77 ||
         r.right<=0||r.left>=innerWidth)return false;
      const css=getComputedStyle(root);
      return css.display!=='none'&&css.visibility!=='hidden'&&
        css.opacity!=='0';
    });
    const cx=innerWidth/2,cy=innerHeight/2;
    let winner=null,rank=-Infinity;
    for(const video of document.querySelectorAll('video')){
      // A standalone media URL may have no X viewer root. Otherwise the
      // selected video must belong to the visible dedicated viewer, never
      // to a post in the underlying feed.
      if(visibleRoots.length &&
         !visibleRoots.some(root=>root.contains(video)))continue;
      const r=video.getBoundingClientRect();
      const visW=Math.max(0,Math.min(r.right,innerWidth)-Math.max(r.left,0));
      const visH=Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(r.top,0));
      if(visW<110||visH<65)continue;
      const centered=cx>=r.left&&cx<=r.right&&cy>=r.top&&cy<=r.bottom;
      const score=(centered?1e6:0)+visW*visH-
        Math.abs((r.top+r.bottom)/2-cy)*200;
      if(score>rank){winner=video;rank=score;}
    }
    return winner;
  };
  const hideNativeTracks=video=>{
    // Never clear existing marks on a normal X refresh: that briefly paints
    // the original progress before it is found again.
    for (const el of state.oldTracks) {
      if (!el.isConnected) state.oldTracks.delete(el);
    }
    if (!video || !settings.hideNative) return;
    const vr=video.getBoundingClientRect();
    let scope=video.closest(
      '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
      '#layers [role="dialog"]');
    if (!scope) {
      scope=video.parentElement;
      for (let i=0;i<3&&scope?.parentElement &&
          scope.parentElement!==document.body;i++) scope=scope.parentElement;
    }
    if (!scope) return;
    const minWidth=Math.max(105,Math.min(180,vr.width*0.38));
    const minTop=Math.max(vr.top+vr.height*0.43,innerHeight*0.52);
    let matches=0;
    const mark=el=>{
      if (!el || el.closest('#mydownload-optional-x-progress')) return false;
      if (el.closest('button,[role="button"],a,nav,[role="navigation"]')) return false;
      if (el.querySelector('video,button,[role="button"]')) return false;
      const r=el.getBoundingClientRect();
      if (r.width<minWidth || r.height<=0 || r.height>32 ||
          r.top<minTop || r.top>=innerHeight ||
          r.right<=0 || r.left>=innerWidth) return false;
      if (Math.min(r.right,vr.right)-Math.max(r.left,vr.left)<minWidth*.55)
        return false;
      const label=[
        el.getAttribute('aria-label')||'',
        el.getAttribute('data-testid')||'',
        typeof el.className==='string'?el.className:''
      ].join(' ').toLowerCase();
      if (/volume|speaker|mute|audio|音量|靜音|download|下載/.test(label)) return false;
      const explicit=/seek|scrub|timeline|progress|播放進度|播放位置|時間軸|進度/.test(label) ||
        el.matches('[role="slider"],input[type="range"]');
      if (!explicit) {
        // Do not hide arbitrary controls; only an unlabelled, painted
        // thin line in the active video's lower area can be a seek track.
        if (r.height>7) return false;
        const cs=getComputedStyle(el);
        const color=cs.backgroundColor;
        const painted=color && color!=='transparent' &&
          color!=='rgba(0, 0, 0, 0)' && color!=='rgba(0,0,0,0)';
        if (!painted && cs.backgroundImage==='none') return false;
      }
      el.setAttribute('data-mydownload-x-native-track','1');
      state.oldTracks.add(el);
      return true;
    };
    // X has both semantic sliders and unlabelled narrow tracks. The
    // latter are searched ONLY within the current viewer, not the feed.
    const selectors=[
      '[role="slider"]','input[type="range"]',
      '[data-testid*="seek" i]','[data-testid*="scrub" i]',
      '[data-testid*="progress" i]','[data-testid*="timeline" i]',
      '[aria-label*="seek" i]','[aria-label*="timeline" i]'
    ].join(',');
    for (const el of scope.querySelectorAll(selectors)) {
      if (mark(el)) matches++;
    }
    // Avoid broad style changes: mark only elements up to seven pixels
    // tall, never their parent containers (which can paint the video black).
    if (matches===0) {
      const elements=scope.querySelectorAll('div,span');
      for (let i=0;i<Math.min(elements.length,1400);i++) {
        const el=elements[i];
        const r=el.getBoundingClientRect();
        if (r.height>0&&r.height<=7 && mark(el))matches++;
        if (matches>=3) break;
      }
    }
  };

  // Only the native play/pause icon is removed while our own controls
  // are visible. It is kept in the DOM so a programmatic click can still
  // change X's React playback state. No parent/control bar is hidden.
  const clearNativeToggle=()=>{
    for(const el of state.nativeToggleMarks){
      if(el.isConnected)el.removeAttribute('data-mydownload-x-native-toggle');
    }
    state.nativeToggleMarks.clear();
    state.nativeToggle=null;
    document.documentElement.removeAttribute('data-mydownload-hide-x-native-toggle');
  };
  const locateNativeToggle=video=>{
    if(!video)return;
    const vr=video.getBoundingClientRect();
    const bottom=innerWidth>innerHeight?52:60;
    const barTop=innerHeight-bottom-56;
    const low=Math.max(vr.top+vr.height*.55,barTop-225);
    const high=Math.min(innerHeight-36,barTop+35);
    const candidates=document.querySelectorAll(
      'button,[role="button"],[data-testid*="playButton" i],' +
      '[data-testid*="pauseButton" i]');
    let winner=null,best=-Infinity;
    for(const el of candidates){
      if(el.closest('#mydownload-optional-x-progress') ||
          el.closest('nav,[role="navigation"]') ||
          el.querySelector('video'))continue;
      const r=el.getBoundingClientRect();
      if(r.width<12||r.width>96||r.height<12||r.height>82||
         r.top<low||r.top>high||r.left<vr.left-8||
         r.right>Math.min(vr.left+Math.max(130,vr.width*.38),innerWidth))continue;
      const descriptor=[
        el.getAttribute('aria-label')||'',
        el.getAttribute('title')||'',
        el.getAttribute('data-testid')||''
      ].join(' ').toLowerCase();
      const explicit=/^(play|pause|播放|暫停)$/.test(descriptor.trim()) ||
        /(?:play|pause)button|video.?play|video.?pause/.test(descriptor);
      const excluded=/volume|mute|share|like|unlike|bookmark|save|favorite|favourite|follow|back|close|sound|more|下載|音量|分享|愛心|喜歡|讚|收藏|書籤/.test(descriptor);
      const protectedActions='[data-testid="like"],[data-testid="unlike"],'+
        '[data-testid*="bookmark" i],[aria-label*="like" i],'+
        '[aria-label*="bookmark" i],[aria-label*="收藏"],'+
        '[aria-label*="喜歡"],[aria-label*="書籤"]';
      if(excluded||el.matches(protectedActions)||
         el.querySelector(protectedActions))continue;
      const viewer=video.closest(
        '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
        '#layers [role="dialog"],[data-testid="videoPlayer"]');
      if(viewer && !viewer.contains(el) && !el.closest('#layers'))continue;
      // Never guess that an unlabeled SVG is play/pause. In some X
      // immersive layouts it is actually Like or Bookmark.
      if(!explicit)continue;
      const score=10000-Math.abs(r.top-(barTop-95))*8-r.left;
      if(score>best){best=score;winner=el;}
    }
    if(!winner){
      // Remove any stale legacy marks that might hide Like/Bookmark.
      clearNativeToggle();
      return;
    }
    for(const el of state.nativeToggleMarks){
      if(el!==winner && el.isConnected){
        el.removeAttribute('data-mydownload-x-native-toggle');
        state.nativeToggleMarks.delete(el);
      }
    }
    winner.setAttribute('data-mydownload-x-native-toggle','1');
    state.nativeToggleMarks.add(winner);
    state.nativeToggle=winner;
    document.documentElement.setAttribute('data-mydownload-hide-x-native-toggle','1');
  };

  // Hide only the profile shortcut link in X's active video viewer.
  // A valid X profile URL has one path segment (@handle), unlike status links.
  // Geometry limits removal to a small clickable target near the custom bar.
  const clearAuthor=()=>{
    for(const el of state.authorLinks){
      if(el.isConnected)el.removeAttribute('data-mydownload-x-author-shortcut');
    }
    state.authorLinks.clear();
    document.documentElement.removeAttribute('data-mydownload-hide-x-author');
  };
  const markAuthor=video=>{
    if(!video||!settings.hideAuthor)return;
    const viewer=video.closest(
      '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
      '#layers [role="dialog"]');
    const layers=document.getElementById('layers');
    // X's author/footer is often a sibling of the active video, not a
    // descendant of its player. Restrict by media viewer + screen location.
    if(!viewer && !layers)return;
    for(const el of state.authorLinks){
      if(!el.isConnected)state.authorLinks.delete(el);
    }
    const bottom=innerWidth>innerHeight?52:60;
    const barTop=innerHeight-bottom-56;
    const minY=Math.max(innerHeight*.47,barTop-160);
    const maxY=Math.min(innerHeight-10,barTop+105);
    const candidates=document.querySelectorAll(
      'a[href],[data-testid="User-Name"],[data-testid="UserName"],' +
      '[data-testid="User-Names"],[data-testid^="UserAvatar-Container"]'
    );
    for(const candidate of candidates){
      if(candidate.closest('#mydownload-optional-x-progress'))continue;
      if(candidate.querySelector('video'))continue;
      if(viewer && !viewer.contains(candidate) &&
         !(layers?.contains(candidate)))continue;
      const r=candidate.getBoundingClientRect();
      if(r.width<8||r.width>innerWidth-8||r.height<8||r.height>90||
         r.left<0||r.left>innerWidth*.63||
         r.top<minY||r.top>maxY||r.bottom>innerHeight+5)continue;
      let isProfile=false;
      if(candidate.matches('a[href]')){
        let target;
        try{target=new URL(candidate.getAttribute('href'),location.href);}
        catch(_){continue;}
        if(target.hostname!==location.hostname)continue;
        if(!/^\/[A-Za-z0-9_]{1,15}\/?$/.test(target.pathname))continue;
        const handle=target.pathname.slice(1).replace(/\/$/,'').toLowerCase();
        isProfile=!/^(home|explore|search|notifications|messages|compose|settings|i|grok|login)$/.test(handle);
      }else{
        isProfile=true; // Exact X User-Name/avatar testids only.
      }
      if(!isProfile)continue;
      candidate.setAttribute('data-mydownload-x-author-shortcut','1');
      state.authorLinks.add(candidate);
    }
  };

  // Markers and observer are active only while the user enables the option.
  // Set the root flag immediately, even before loadedmetadata, so X's next
  // seekbar is hidden by the persistent CSS on its very first paint.
  // "timeline-pref" mirrors the user's setting and, unlike hide-x-timeline, is never
  // cleared when the active video is momentarily unknown during a swipe, so the
  // route-wide /mediaviewer rule keeps hiding X's native bar across clip changes.
  if (settings.hideNative) {
    document.documentElement.setAttribute('data-mydownload-hide-x-timeline','1');
    document.documentElement.setAttribute('data-mydownload-timeline-pref','1');
  } else {
    clearNative();
    document.documentElement.removeAttribute('data-mydownload-timeline-pref');
  }
  if(settings.hideAuthor){
    document.documentElement.setAttribute('data-mydownload-hide-x-author','1');
  } else {
    clearAuthor();
  }
  if(!settings.hideNative&&!settings.hideAuthor&&!settings.showCustom &&
      !settings.hideNativeTitle){
    state.observer?.disconnect();
    state.observer=null;
  }

  state.refresh=()=>{
    if (state.busy) return;
    state.busy=true;
    try {
      syncRouteFlag();
      const video=currentVideo();
      const playable=video && Number.isFinite(video.duration) &&
        video.duration>0 && video.readyState>=1;
      // On X list pages, keep both the native and custom timeline as X
      // originally renders them. Never leave a stale hidden native track
      // marked from a previously opened viewer.
      if (!video) {
        if (settings.hideNative) clearNative();
        clearAuthor();
      } else if (settings.hideNative) hideNativeTracks(video);
      if (settings.hideAuthor && video) markAuthor(video);
      const videoChanged=state.overlayVideo!==video;
      if(videoChanged){
        // Keep the gradient fix across clip changes: clearing it here made the
        // lower half flash dark until the new card was scanned.
        state.clearNativeTitle?.();
        state.overlayVideo=video;
      }
      // Native title and X's gradient are independent of our bar timer.
      // The page must look clean even when the new progress auto-hides.
      state.video=video;
      if(settings.hideNativeTitle && video)state.refreshNativeTitle?.();
      else state.clearNativeTitle?.();
      if(settings.showCustom && video)state.refreshBottomFade?.();
      else if(!settings.showCustom || !document.querySelector(
          '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],'+
          '#layers [role="dialog"]'))state.clearBottomFade?.();
      if (!settings.showCustom || !playable) {
        cancelHideTimer();
        state.barShown=false;
        state.autoHideDelay=null;
        clearNativeToggle();
        // A not-yet-playable NEW clip must not bring the dark gradient back.
        if(!settings.showCustom)state.clearBottomFade?.();
        if (state.root) state.root.style.display='none';
        state.video=null;bindVideo(null);
        state.seeking=false;state.seekVideo=null;
        return 'native-only';
      }
      const created=!state.root?.isConnected;
      const progressVideoChanged=state.boundVideo!==video;
      const delay=Math.max(0,Math.min(30,
        Math.round(Number(settings.autoHideSeconds)||0)));
      const delayChanged=state.autoHideDelay!==delay;
      create();
      state.video=video;
      state.autoHideDelay=delay;
      bindVideo(video);
      state.root.style.bottom=(innerWidth>innerHeight?'52px':'60px');
      // Do NOT force display:flex during routine React/950ms refresh.
      // Otherwise the bar would reappear immediately after auto hiding.
      if(created||progressVideoChanged||delayChanged)state.revealBar?.();
      locateNativeToggle(video);
      if (!state.seeking) state.updateProgress(video.currentTime/video.duration);
      state.updateClock();
      return state.barShown?'custom-visible':'custom-auto-hidden';
    } finally {
      state.busy=false;
    }
  };

  // X's vertical carousel mounts the next controls without a page reload.
  // A MutationObserver runs at the DOM microtask checkpoint, before paint,
  // unlike the browser's existing 950ms refresh. Observe only structural
  // changes, and never touch the video or controls container.
  if ((settings.hideNative || settings.hideAuthor || settings.showCustom ||
       settings.hideNativeTitle) && !state.observer) {
    state.observer=new MutationObserver(mutations=>{
      if (!(state.settings?.hideNative || state.settings?.hideAuthor ||
            state.settings?.showCustom || state.settings?.hideNativeTitle) ||
          !mutations.some(m=>m.addedNodes.length||m.removedNodes.length))return;
      // Leading + trailing throttle: the first change is handled at once (so a
      // new card is cleaned before paint), but the burst of DOM changes during a
      // swipe is collapsed into one refresh per ~120ms instead of one each.
      const now=performance.now();
      const wait=120-(now-(state.lastObserved||0));
      if(wait<=0){state.lastObserved=now;state.refresh?.();return;}
      if(state.observeTimer)return;
      state.observeTimer=setTimeout(()=>{
        state.observeTimer=null;
        state.lastObserved=performance.now();
        state.refresh?.();
      },wait);
    });
    state.observer.observe(document.documentElement,{
      childList:true,subtree:true
    });
  }
  return state.refresh();
})()
""".trimIndent()
