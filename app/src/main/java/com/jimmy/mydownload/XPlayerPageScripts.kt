package com.jimmy.mydownload

// JavaScript for X's own video page: zoom, full screen, landscape, double tap to seek.

/**
 * Two-finger media zoom is implemented inside the existing X document. This
 * leaves one-finger gallery/video swipes to X, so the page never has to reload
 * and the native browser toolbar and download overlay stay at their size.
 */
internal val X_MEDIA_PINCH_ZOOM_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return;
  const existing = window.__mydownloadMediaZoom;
  if (existing) { existing.ensure(); return; }

  const state = {
    path: location.pathname, media: null, scale: 1, x: 0, y: 0,
    startDistance: 0, startScale: 1, startX: 0, startY: 0,
    startPanX: 0, startPanY: 0, mode: '', nativePinch: false, singleStart: null,
    originalScale: '', originalTranslate: '', originalOrigin: '',
    originalScalePriority: '', originalTranslatePriority: ''
  };
  const clamp = (n,lo,hi) => Math.min(hi,Math.max(lo,n));
  const dist = (a,b) => Math.hypot(a.clientX-b.clientX,a.clientY-b.clientY);
  const visible = rect => rect.width>90 && rect.height>65 &&
    rect.right>0 && rect.left<innerWidth &&
    rect.bottom>0 && rect.top<innerHeight;
  const videoViewer = () => !!window.__mydownloadVideoFullscreen?.enabled ||
    !!document.querySelector('[data-testid="vss-scroll-view"]') ||
    !!document.querySelector('#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])');
  const viewer = () => {
    if (/\/status\/\d+/.test(location.pathname) ||
        /^\/i\/status\/\d+/.test(location.pathname) ||
        window.__mydownloadVideoFullscreen?.enabled) return true;
    if (document.querySelector(
        '#layers [role="dialog"]:has(video,[data-testid="tweetPhoto"])'
      )) return true;
    // X may open videos in an inline immersive viewer with no /video/1 path.
    // A large visible video is a safe signal when the user pinches on it.
    return [...document.querySelectorAll('video')].some(v => {
      const r=v.getBoundingClientRect();
      return visible(r) && r.width>=innerWidth*0.44 &&
        r.height>=innerHeight*0.30;
    });
  };
  const reset = () => {
    if (state.media) {
      const media=state.media;
      media.style.setProperty('scale',state.originalScale,
        state.originalScalePriority);
      media.style.setProperty('translate',state.originalTranslate,
        state.originalTranslatePriority);
      media.style.transformOrigin=state.originalOrigin;
    }
    state.media=null;
    state.scale=1;state.x=0;state.y=0;state.mode='';
    state.startDistance=0;state.nativePinch=false;state.singleStart=null;
  };
  const ensure = () => {
    if (state.path!==location.pathname ||
        (state.media && (!state.media.isConnected ||
          (document.querySelector('[data-testid="vss-scroll-view"]') &&
           !visible(state.media.getBoundingClientRect()))))) {
      reset();
      state.path=location.pathname;
    }
  };
  const chooseMedia = (x,y) => {
    const candidates=[...document.querySelectorAll('video,img,div[style*="background-image"]')]
      .map(media=>({media,rect:media.getBoundingClientRect()}))
      .filter(({rect})=>visible(rect) && rect.width>=120 && rect.height>=80)
      .map(item=>{
        const r=item.rect;
        const inside=x>=r.left && x<=r.right && y>=r.top && y<=r.bottom;
        const overlap=Math.max(0,Math.min(r.right,innerWidth)-Math.max(0,r.left))*
          Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(0,r.top));
        const dx=(r.left+r.right)/2-x,dy=(r.top+r.bottom)/2-y;
        return {...item,inside,overlap,distance:Math.hypot(dx,dy)};
      });
    if (!candidates.length) return null;
    // Video first, never a poster/image overlay that happens to cover it.
    // A second video above or below the swipe must not be selected.
    candidates.sort((a,b)=>
      Number(b.inside)-Number(a.inside) ||
      Number(b.media.tagName==='VIDEO')-Number(a.media.tagName==='VIDEO') ||
      a.distance-b.distance || b.overlap-a.overlap);
    const chosen=candidates[0];
    if (!chosen.inside && chosen.distance>Math.max(innerWidth,innerHeight)*0.48)
      return null;
    return chosen.media;
  };
  const capture = media => {
    if (!media) return false;
    if (state.media!==media) {
      reset();
      state.media=media;
      state.originalScale=media.style.getPropertyValue('scale');
      state.originalTranslate=media.style.getPropertyValue('translate');
      state.originalOrigin=media.style.transformOrigin;
      state.originalScalePriority=media.style.getPropertyPriority('scale');
      state.originalTranslatePriority=media.style.getPropertyPriority('translate');
    }
    return true;
  };
  const render = () => {
    if (!state.media) return;
    state.media.style.transformOrigin='center center';
    // Keep X's original transform/scroll logic. Scale and translate are
    // individual properties, so we never reparent or force the video fixed.
    state.media.style.setProperty('scale',String(state.scale),'important');
    state.media.style.setProperty('translate',
      state.x+'px '+state.y+'px','important');
  };
  const applyScale = factor => {
    if (!state.media || !Number.isFinite(factor) || factor<=0) return;
    state.scale=clamp(state.scale*factor,1,5);
    if (state.scale<=1.005) {state.scale=1;state.x=0;state.y=0;}
    render();
  };
  const movePan = p => {
    if (!state.media) return;
    const rect=state.media.getBoundingClientRect();
    const maxX=Math.max(0,rect.width*(state.scale-1)/(2*state.scale));
    const maxY=Math.max(0,rect.height*(state.scale-1)/(2*state.scale));
    state.x=clamp(state.startPanX+p.clientX-state.startX,-maxX,maxX);
    state.y=clamp(state.startPanY+p.clientY-state.startY,-maxY,maxY);
    render();
  };
  const nativeStart = (xFraction,yFraction) => {
    ensure();
    if (!viewer()) return false;
    const x=innerWidth*clamp(xFraction,0,1);
    const y=innerHeight*clamp(yFraction,0,1);
    if (!capture(chooseMedia(x,y))) return false;
    state.startX=x;state.startY=y;
    state.startPanX=state.x;state.startPanY=state.y;
    state.mode='native';
    state.nativePinch=true;
    return true;
  };
  const nativeScale = factor => {
    if (!state.nativePinch || !state.media) return false;
    applyScale(factor);
    return true;
  };
  const nativeEnd = () => {
    state.nativePinch=false;
    if (state.mode==='native') state.mode='';
  };
  document.addEventListener('touchstart',e=>{
    ensure();
    if (!viewer()) return;
    if (e.touches.length===2) {
      const x=(e.touches[0].clientX+e.touches[1].clientX)/2;
      const y=(e.touches[0].clientY+e.touches[1].clientY)/2;
      const media=chooseMedia(x,y);
      if (!capture(media)) return;
      state.startDistance=Math.max(1,dist(e.touches[0],e.touches[1]));
      state.startScale=state.scale;
      state.startX=x;state.startY=y;
      state.startPanX=state.x;state.startPanY=state.y;
      state.singleStart=null;
      if (!state.nativePinch) state.mode='pinch';
      if (e.cancelable) e.preventDefault();
      e.stopImmediatePropagation();
    } else if (e.touches.length===1 && state.media && state.media.tagName!=='VIDEO' &&
               state.scale>1.01) {
      // A zoomed PHOTO is dragged with one finger (X would swipe to the next photo).
      state.mode='pan1';
      state.startX=e.touches[0].clientX;state.startY=e.touches[0].clientY;
      state.startPanX=state.x;state.startPanY=state.y;
      if (e.cancelable) e.preventDefault();
      e.stopImmediatePropagation();
    } else if (e.touches.length===1 && videoViewer()) {
      // One finger may select the next/previous clip, never pan the zoomed media.
      state.singleStart={x:e.touches[0].clientX,y:e.touches[0].clientY};
    }
  },{capture:true,passive:false});
  document.addEventListener('touchmove',e=>{
    // This must run BEFORE the zoomed-media check: a video is usually not
    // captured until the first pinch, but sideways one-finger drags are
    // forbidden during normal playback too.
    if(e.touches.length===1 && state.singleStart && videoViewer()) {
      const dx=e.touches[0].clientX-state.singleStart.x;
      const dy=e.touches[0].clientY-state.singleStart.y;
      const slider=e.target?.closest?.(
        '[role="slider"],input[type="range"],[data-testid*="seek"],[data-testid*="progress"]');
      if(!slider && Math.abs(dx)>12 && Math.abs(dx)>Math.abs(dy)*1.25) {
        if(e.cancelable)e.preventDefault();
        e.stopImmediatePropagation();
        return;
      }
    }
    if (!state.media || !viewer()) return;
    if (e.touches.length===1 && state.mode==='pan1') {
      movePan({clientX:e.touches[0].clientX,clientY:e.touches[0].clientY});
      if(e.cancelable)e.preventDefault();
      e.stopImmediatePropagation();
      return;
    }
    if (e.touches.length===2 &&
        (state.mode==='pinch' || state.nativePinch)) {
      if (!state.nativePinch && state.startDistance>0) {
        const ratio=dist(e.touches[0],e.touches[1])/state.startDistance;
        state.scale=clamp(state.startScale*ratio,1,5);
        if(state.scale<=1.005){state.scale=1;state.x=0;state.y=0;}
        render();
      }
      // Panning and zooming both require two active fingers.
      if(state.scale>1.01) movePan({
        clientX:(e.touches[0].clientX+e.touches[1].clientX)/2,
        clientY:(e.touches[0].clientY+e.touches[1].clientY)/2
      });
      if(e.cancelable)e.preventDefault();
      e.stopImmediatePropagation();
    }
  },{capture:true,passive:false});
  const end=e=>{
    state.singleStart=null;
    // Lifting one finger after a pinch must not enable one-finger dragging.
    if(e.touches.length<2 && !state.nativePinch) state.mode='';
  };
  document.addEventListener('touchend',end,{capture:true,passive:true});
  document.addEventListener('touchcancel',end,{capture:true,passive:true});
  document.addEventListener('dblclick',e=>{
    if (state.media && state.scale>1.01 && viewer()) {
      e.preventDefault();e.stopImmediatePropagation();reset();
    }
  },{capture:true});
  window.__mydownloadMediaZoom={
    ensure, isZoomed:()=>state.scale>1.01,
    nativeStart,nativeScale,nativeEnd,reset
  };
})()
""".trimIndent()

/**
 * X fullscreen is the same inline player as portrait: only Android chrome and
 * system bars are hidden. Never force a fixed-position video overlay because
 * it can black out Android's hardware-accelerated video surface in landscape.
 */
internal val X_VIDEO_FULLSCREEN_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return 'not-x';
  const enabled = __ENABLED__;
  const state = window.__mydownloadVideoFullscreen ||
    (window.__mydownloadVideoFullscreen = { enabled: false });

  // Restore styles from older fullscreen implementations, if any. X owns its
  // original player DOM, video surface, swipe gestures and playback controls.
  // Do not force the video container to position:fixed: this can produce an
  // entirely black compositor layer on Android landscape playback.
  if (state.player) {
    if (state.playerStyle === null) state.player.removeAttribute('style');
    else if (state.playerStyle !== undefined)
      state.player.setAttribute('style', state.playerStyle);
    state.player.removeAttribute('data-mydownload-fullscreen');
  }
  if (state.video) {
    if (state.videoStyle === null) state.video.removeAttribute('style');
    else if (state.videoStyle !== undefined)
      state.video.setAttribute('style', state.videoStyle);
  }
  state.player = null;
  state.video = null;
  if (!enabled) {
    state.enabled = false;
    return 'exited';
  }

  const playingVideo = Array.from(document.querySelectorAll('video')).some(video => {
    const rect = video.getBoundingClientRect();
    return rect.width >= 80 && rect.height >= 60 &&
      rect.right > 0 && rect.left < innerWidth &&
      rect.bottom > 0 && rect.top < innerHeight;
  });
  if (!playingVideo) {
    // On a swipe X may temporarily have no visible video while the next frame
    // mounts. Preserve an already-enabled fullscreen session in that gap.
    return state.enabled ? 'fullscreen' : 'no-video';
  }
  // Only a UI/immersive-mode flag. No video.pause(), play(), seek(), reload()
  // or DOM re-parenting, so landscape behaves like portrait.
  state.enabled = true;
  return 'fullscreen';
})()
""".trimIndent()

internal fun xVideoFullscreenScript(enabled: Boolean): String =
    X_VIDEO_FULLSCREEN_SCRIPT.replace("__ENABLED__", enabled.toString())

/**
 * Lightweight landscape fix. X still owns touch handling, video playback and
 * the scroll animation. Only the carousel's outer slide sizing and CSS snap
 * are adjusted, at mount/resize rather than at each swipe.
 */
internal val X_LANDSCAPE_CAROUSEL_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname))
    return 'not-x';

  const state=window.__mydownloadLandscapeCarousel ||
    (window.__mydownloadLandscapeCarousel={});
  const trackAttr='data-mydownload-landscape-track';
  const scrollAttr='data-mydownload-landscape-scroll';
  const styleId='mydownload-landscape-track-css';

  // The rotation-only implementation removed the original full-height
  // carousel snap. Its replacement required 2 visible media cards, while X
  // often virtualizes to just one. That is why the next post can remain
  // partially above the current video after a landscape swipe.
  if(state.repairVersion!==2){
    for(const id of ['mydownload-landscape-fit-css',
      'mydownload-landscape-track-css'])document.getElementById(id)?.remove();
    state.fitTrack?.removeAttribute('data-mydownload-landscape-fit');
    document.querySelectorAll('[data-mydownload-landscape-fit],'+
      '[data-mydownload-landscape-track],'+
      '[data-mydownload-landscape-scroll]').forEach(el=>{
        el.removeAttribute('data-mydownload-landscape-fit');
        el.removeAttribute('data-mydownload-landscape-track');
        el.removeAttribute('data-mydownload-landscape-scroll');
      });
    for(const timer of state.restoreTimers||[])clearTimeout(timer);
    clearTimeout(state.rotationTimer);
    state.track=null;
    state.scroll=null;
    state.height=0;
    state.repairVersion=2;
  }
  // Remove pre-native-carousel experimental styles and scroll handlers.
  if(!window.__mydownloadNativeCarouselCleaned){
    const old=window.__mydownloadImmersiveFit;
    if(old){
      old.active=false;
      old.gesture=null;
      old.restoreToken=(old.restoreToken||0)+1;
      clearTimeout(old.timer);
      clearTimeout(old.playbackTimer);
      clearTimeout(old.healthTimer);
      old.scrollObserver?.disconnect?.();
      if(old.prepareRaf)cancelAnimationFrame(old.prepareRaf);
      if(old.settleRaf)cancelAnimationFrame(old.settleRaf);
      if(old.boundScroller){
        old.boundScroller.removeEventListener('scroll',old.scrollHandler);
        old.boundScroller.removeEventListener('scrollend',old.scrollEndHandler);
        old.boundScroller=null;
      }
      old.handleResize=()=>{};
      old.onScroll=()=>{};
      old.onScrollEnd=()=>{};
      old.healthCheck=()=>{};
      old.prepareSlides=()=>{};
      old.attachScroller=()=>{};
      old.nativeStart=()=>{};
      old.nativeFinish=()=>{};
      old.nativeCancel=()=>{};
    }
    document.getElementById('mydownload-immersive-layout-repair')?.remove();
    document.getElementById('mydownload-fullscreen-card-size')?.remove();
    document.querySelectorAll('[data-mydownload-immersive-slide],'+
      '[data-mydownload-fullscreen-card],'+
      '[data-mydownload-fullscreen-scroll]').forEach(el=>{
      el.removeAttribute('data-mydownload-immersive-slide');
      el.removeAttribute('data-mydownload-fullscreen-card');
      el.removeAttribute('data-mydownload-fullscreen-scroll');
    });
    window.__mydownloadNativeCarouselCleaned=true;
  }

  const landscape=()=>innerWidth>innerHeight*1.12;
  const clear=()=>{
    state.track?.removeAttribute(trackAttr);
    state.scroll?.removeAttribute(scrollAttr);
    document.getElementById(styleId)?.remove();
    state.track=null;
    state.scroll=null;
    state.height=0;
  };
  const layout=()=>{
    const scroll=document.querySelector('[data-testid="vss-scroll-view"]');
    if(!scroll||scroll.closest('[aria-hidden="true"],[inert]'))return null;
    const rect=scroll.getBoundingClientRect();
    if(rect.width<120||rect.height<150||rect.right<=0||rect.bottom<=0||
       rect.left>=innerWidth||rect.top>=innerHeight)return null;
    const css=getComputedStyle(scroll);
    if(css.display==='none'||css.visibility==='hidden')return null;
    // Find the parent of FULL carousel slides. This supports X's one-card
    // virtualization as well as multiple visible tweet/video cards.
    let track=scroll.firstElementChild;
    let cards=0;
    for(let depth=0;track&&depth<7;depth++){
      const children=Array.from(track.children).filter(el=>el instanceof HTMLElement);
      if(!children.length)return null;
      const media=children.filter(el=>el.querySelector(
        'video,[data-testid^="immersive-tweet-ui-content-container"]'));
      if(media.length>1 || (media.length===1&&children.length>1)){
        cards=media.length;break;
      }
      if(media.length===1&&children.length===1&&
         media[0].querySelectorAll('video').length<=1){
        // X only mounted the active card. Style its outer container rather
        // than refusing to repair the carousel, as recent versions did.
        cards=1;break;
      }
      if(children.length!==1)return null;
      track=children[0];
    }
    if(!track||!cards)return null;
    const height=Math.round(Math.min(rect.height||scroll.clientHeight,innerHeight));
    return height>=150?{scroll,track,height}:null;
  };
  const activeCard=geometry=>{
    if(!geometry)return null;
    const {scroll,track}=geometry,rr=scroll.getBoundingClientRect();
    let best=null,score=-Infinity;
    for(const video of track.querySelectorAll('video')){
      const r=video.getBoundingClientRect();
      const w=Math.max(0,Math.min(r.right,rr.right,innerWidth)-
        Math.max(r.left,rr.left,0));
      const h=Math.max(0,Math.min(r.bottom,rr.bottom,innerHeight)-
        Math.max(r.top,rr.top,0));
      if(w<100||h<50)continue;
      const rank=w*h-Math.abs((r.top+r.bottom-rr.top-rr.bottom)/2)*500+
        (video.paused?0:20000);
      if(rank>score){
        let card=video;
        while(card&&card.parentElement!==track)card=card.parentElement;
        if(card&&card!==track){
          score=rank;
          // Identity (post id) and position (in viewport heights) let a
          // rotation restore the SAME clip even if X rebuilds its card DOM.
          const link=card.querySelector('a[href*="/status/"]');
          const idMatch=/\/status\/(\d+)/.exec(link?.getAttribute('href')||'');
          best={card,video,source:video.currentSrc||video.src||'',
            id:idMatch?idMatch[1]:'',
            ratio:scroll.scrollTop/Math.max(1,scroll.clientHeight)};
        }
      }
    }
    return best;
  };
  const apply=geometry=>{
    if(!geometry){clear();return false;}
    const {scroll,track,height}=geometry;
    if(state.track!==track||state.scroll!==scroll){
      clear();
      state.track=track;
      state.scroll=scroll;
      track.setAttribute(trackAttr,'1');
      scroll.setAttribute(scrollAttr,'1');
    }
    if(state.height===height&&document.getElementById(styleId))return false;
    // Restore the known-working 2026-11-07 outer-card sizing and snap:
    // no video reparenting, direct playback control or swipe interception.
    // One stylesheet per track/size change, never per 950ms DOM scan.
    const css='['+trackAttr+'="1"] > * {'+
      'min-height:'+height+'px !important;'+
      'scroll-snap-align:start !important;box-sizing:border-box !important;'+
      '} ['+scrollAttr+'="1"] {'+
      'scroll-snap-type:y mandatory !important;'+
      'scroll-padding-top:0 !important;}';
    let sheet=document.getElementById(styleId);
    if(!sheet){
      sheet=document.createElement('style');
      sheet.id=styleId;
      (document.head||document.documentElement).appendChild(sheet);
    }
    sheet.textContent=css;
    state.height=height;
    return true;
  };
  const restoreRotatedCard=anchor=>{
    if(!anchor)return;
    const geometry=layout();
    if(!geometry)return;
    const {scroll}=geometry;
    if(scroll.scrollHeight<=scroll.clientHeight+2)return;
    const rr=scroll.getBoundingClientRect();
    // 1) the same card element, 2) the same post id, 3) the same position
    // measured in viewport heights. Rotation changes the viewport height, and
    // X keeps the old pixel scrollTop, which is how playback skipped ahead
    // to the 2nd/3rd next clip.
    let card=anchor.card?.isConnected&&geometry.track.contains(anchor.card)
      ? anchor.card : null;
    if(!card&&anchor.id){
      for(const child of geometry.track.children){
        if(child.querySelector('a[href*="/status/'+anchor.id+'"]')){card=child;break;}
      }
    }
    let delta;
    if(card)delta=card.getBoundingClientRect().top-rr.top;
    else if(Number.isFinite(anchor.ratio))
      delta=Math.round(anchor.ratio)*scroll.clientHeight-scroll.scrollTop;
    else return;
    // Rotation can leave the list several cards away (e.g. two clips ahead),
    // so allow a large correction; only ignore sub-pixel noise.
    if(Math.abs(delta)<18||Math.abs(delta)>Math.max(rr.height,innerHeight)*12)return;
    // Rotation only. Never snap manually after a native user swipe.
    const oldSnap=scroll.style.scrollSnapType,oldBehavior=scroll.style.scrollBehavior;
    scroll.style.scrollSnapType='none';
    scroll.style.scrollBehavior='auto';
    scroll.scrollTop+=delta;
    requestAnimationFrame(()=>{
      scroll.style.scrollSnapType=oldSnap;
      scroll.style.scrollBehavior=oldBehavior;
    });
  };
  const scheduleRotation=()=>{
    const anchor=state.anchor;
    clearTimeout(state.rotationTimer);
    for(const t of state.restoreTimers||[])clearTimeout(t);
    state.restoreTimers=[];
    state.rotating=true;
    const token=++state.rotationToken;
    // Wait for X/Android to settle the WebView resize before changing card
    // heights; doing so mid-rotation caused the older "skip two clips" bug.
    state.rotationTimer=setTimeout(()=>{
      if(token!==state.rotationToken)return;
      state.rotating=false;
      const geometry=layout();
      if(state.enabled&&landscape())apply(geometry);
      // Return to the clip that was playing, in BOTH directions and whether
      // or not in-app fullscreen is on. X keeps the old pixel scrollTop after
      // the resize, which landed two clips ahead. Retry as X's layout settles.
      if(anchor){
        for(const delay of [0,420,1000,1900,3200]){
          state.restoreTimers.push(setTimeout(()=>{
            if(token!==state.rotationToken||state.touching)return;
            requestAnimationFrame(()=>restoreRotatedCard(anchor));
          },delay));
        }
      }
      state.anchor=anchor||activeCard(geometry);
    },240);
  };
  const refresh=()=>{
    const nowLandscape=landscape();
    const didRotate=state.orientation!==undefined&&
      state.orientation!==nowLandscape;
    state.orientation=nowLandscape;
    if(didRotate)scheduleRotation();
    if(!state.enabled||!nowLandscape){
      if(state.track)clear();
      if(!nowLandscape)state.anchor=activeCard(layout());
      return 'native';
    }
    if(state.rotating)return 'rotation-pending';
    const geometry=layout();
    if(!geometry)return 'no-cards';
    if(!state.touching)apply(geometry);
    if(!state.touching)state.anchor=activeCard(geometry);
    return 'landscape-snapped';
  };

  state.enabled=__ENABLED__;
  state.refresh=refresh;
  if(!state.listenerInstalledV2){
    state.listenerInstalledV2=true;
    state.rotationToken=0;
    state.touching=false;
    // Keep the remembered clip current after momentum/snap scrolling and
    // autoplay-advance, but never while a rotation is changing the layout.
    document.addEventListener('scroll',()=>{
      clearTimeout(state.anchorTimer);
      state.anchorTimer=setTimeout(()=>{
        if(state.rotating||state.touching||
            state.orientation!==landscape())return;
        const geometry=layout();
        const current=geometry&&activeCard(geometry);
        if(current)state.anchor=current;
      },160);
    },{passive:true,capture:true});
    window.addEventListener('resize',()=>refresh(),{passive:true});
    window.addEventListener('orientationchange',()=>refresh(),{passive:true});
    document.addEventListener('touchstart',()=>{
      state.touching=true;
      // A deliberate swipe wins over any pending rotation restore.
      for(const t of state.restoreTimers||[])clearTimeout(t);
      state.restoreTimers=[];
      clearTimeout(state.touchEndTimer);
    },{passive:true,capture:true});
    const finishTouch=()=>{
      clearTimeout(state.touchEndTimer);
      state.touchEndTimer=setTimeout(()=>{
        state.touching=false;
        if(state.enabled&&!state.rotating&&landscape())refresh();
      },180);
    };
    document.addEventListener('touchend',finishTouch,{passive:true,capture:true});
    document.addEventListener('touchcancel',finishTouch,{passive:true,capture:true});
  }
  return refresh();
})()
""".trimIndent()

internal fun xImmersiveFitScript(enabled: Boolean): String =
    X_LANDSCAPE_CAROUSEL_SCRIPT.replace("__ENABLED__", enabled.toString())

/**
 * Detect an open X immersive/media viewer without treating every video card
 * on the /home feed as a viewer. Read-only: do not navigate, alter layout or
 * touch video playback.
 */
internal val X_DEDICATED_X_VIDEO_VIEWER_SCRIPT = """
(() => {
  if(!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname))
    return false;
  const visible=(el,w,h)=>{
    if(!el||el.closest('[aria-hidden="true"],[inert]'))return false;
    const r=el.getBoundingClientRect();
    if(r.width<w||r.height<h||r.right<=0||r.bottom<=0||
       r.left>=innerWidth||r.top>=innerHeight)return false;
    const style=getComputedStyle(el);
    return style.display!=='none'&&style.visibility!=='hidden'&&
      style.opacity!=='0';
  };
  const visibleVideo=(root)=>{
    for(const video of root.querySelectorAll('video')){
      if(visible(video,120,75))return true;
    }
    return false;
  };
  const immersiveRoots=document.querySelectorAll(
    '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
    '#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])'
  );
  // A real immersive viewer occupies most of the screen. An inline
  // video/card inside the X feed is NOT a dedicated viewer, even if
  // a stale fullscreen flag or media URL remains in browser history.
  for(const root of immersiveRoots){
    if(!visible(root,innerWidth*.54,innerHeight*.65))continue;
    const r=root.getBoundingClientRect();
    if(r.top>innerHeight*.23||r.bottom<innerHeight*.77)continue;
    // Some X builds reuse a large DOM container for the ordinary timeline.
    // More than one visible tweet card means this is a feed, not the
    // dedicated one-video viewer, even if its wrapper resembles a dialog.
    let visibleCards=0;
    for(const article of root.querySelectorAll('article[data-testid="tweet"]')){
      if(visible(article,120,55) && ++visibleCards>=2)break;
    }
    if(visibleCards>=2)continue;
    if(visibleVideo(root))return true;
  }

  // Standalone /status/id/video/1 pages can omit all immersive testids.
  // Check the visible page, not merely the URL: a returning user may still
  // have a /status/... route while scrolling multiple feed/reply cards.
  const videoRoute=/\/status\/\d{6,22}\/(?:(?:video|photo)\/\d+|mediaviewer)\/?$/i.test(
    location.pathname);
  if(!videoRoute)return false;
  let visiblePosts=0;
  for(const article of document.querySelectorAll('article[data-testid="tweet"]')){
    if(!visible(article,120,55))continue;
    if(++visiblePosts>=2)return false;
  }
  // A genuine standalone player dominates the viewport, unlike an
  // embedded 16:9 thumbnail in a scrolling list.
  for(const video of document.querySelectorAll('video')){
    if(!visible(video,innerWidth*.48,innerHeight*.56))continue;
    const r=video.getBoundingClientRect();
    if(r.top<innerHeight*.27&&r.bottom>innerHeight*.71)return true;
  }
  return false;
})()
""".trimIndent()

internal val X_VIDEO_DOUBLE_TAP_SEEK_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return;
  // Exactly one gesture listener set per live X document.
  if (window.__mydownloadVideoSeek) return;
  window.__mydownloadVideoSeek = true;

  const PAIR_MS=390, MAX_TAP_MS=300, MAX_MOVE=24, MAX_PAIR_DISTANCE=78;
  let tapStart=null, lastTap=null, recentSideTap=null;
  let pointerStart=null, lastSeek=null;
  const distance=(a,b)=>Math.hypot(a.x-b.x,a.y-b.y);
  const viewer=()=>__DEDICATED_VIEWER__;
  const validTarget=e=>{
    if(!(e.target instanceof Element))return true;
    if(e.target.closest(
      '#mydownload-optional-x-progress,button,input,'+
      '[role="button"],[role="slider"],[data-testid="playButton"]'))return false;
    // Large link overlays (author/post links laid over the picture) are not controls:
    // excluding them let X's own, unguarded double-tap seek run and jump far.
    // Small links (the avatar) stay excluded.
    const a=e.target.closest('a');
    if(a){
      const r=a.getBoundingClientRect();
      if(r.width<=110&&r.height<=110)return false;
    }
    return true;
  };
  const sideAt=x=>x<innerWidth*.40?'left':x>innerWidth*.60?'right':'';
  const visibleVideo=video=>{
    const r=video.getBoundingClientRect();
    return r.width>=120&&r.height>=75&&r.right>0&&r.left<innerWidth&&
      r.bottom>0&&r.top<innerHeight&&
      !video.closest('[aria-hidden="true"],[inert]');
  };
  const activeVideo=()=>{
    const root=Array.from(document.querySelectorAll(
      '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],'+
      '#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])'
    )).find(el=>{
      const r=el.getBoundingClientRect();
      return r.width>=innerWidth*.40&&r.height>=innerHeight*.40&&
        r.right>0&&r.left<innerWidth&&r.bottom>0&&r.top<innerHeight;
    });
    const candidates=Array.from((root||document).querySelectorAll('video'))
      .filter(video=>visibleVideo(video)&&Number.isFinite(video.duration)&&
        video.duration>0);
    if(!candidates.length)return null;
    // One foreground clip wins, not a previous/next carousel card.
    candidates.sort((a,b)=>{
      const score=video=>{
        const r=video.getBoundingClientRect();
        const w=Math.max(0,Math.min(r.right,innerWidth)-Math.max(0,r.left));
        const h=Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(0,r.top));
        const y=Math.abs((r.top+r.bottom)/2-innerHeight/2);
        return (video.paused?0:100000000)+w*h-y*500;
      };
      return score(b)-score(a);
    });
    return candidates[0];
  };
  const sameRegion=(a,b)=>!!(a&&b&&a.side===b.side&&
    a.video===b.video&&distance(a,b)<=MAX_PAIR_DISTANCE);
  const block=e=>{
    if(e.cancelable)e.preventDefault();
    e.stopImmediatePropagation();
  };
  const feedback=(side)=>{
    const id='mydownload-seek-feedback';
    let el=document.getElementById(id);
    if(!el){
      el=document.createElement('div');
      el.id=id;
      Object.assign(el.style,{
        position:'fixed',top:'36%',zIndex:'2147483647',
        padding:'8px 11px',borderRadius:'22px',pointerEvents:'none',
        color:'white',background:'rgba(0,0,0,0.45)',
        font:'600 15px sans-serif',transition:'opacity 120ms'
      });
      (document.body||document.documentElement).appendChild(el);
    }
    el.style.left=side==='left'?'11%':'auto';
    el.style.right=side==='right'?'11%':'auto';
    el.textContent=side==='left'?'↶ 10':'10 ↷';
    el.style.opacity='1';
    clearTimeout(el.__hideTimer);
    el.__hideTimer=setTimeout(()=>{el.style.opacity='0';},360);
  };
  const seekOnce=(video,side,now)=>{
    const duration=video.duration;
    if(!Number.isFinite(duration)||duration<=0)return;
    const prior=lastSeek;
    // Android WebView/X may report a stale currentTime while a previous
    // asynchronous seek is still settling. Accumulate on the last target.
    // Guard: a stale target (slow buffering, or X moved the playhead itself)
    // must never be extended. If it is far from the real position, start over
    // from the real position so one tap pair can never jump a long way.
    const current=video.currentTime;
    const useTarget=prior?.video===video &&
      (video.seeking||now-prior.at<2500) &&
      Number.isFinite(current) && Math.abs(prior.target-current)<=25;
    const base=useTarget ? prior.target : current;
    if(!Number.isFinite(base))return;
    const next=Math.max(0,Math.min(
      base+(side==='left'?-10:10),Math.max(0,duration-.1)));
    const record={video,target:next,at:now};
    lastSeek=record;
    if(Math.abs(next-base)<.01)return; // Already at start/end.
    try {
      video.currentTime=next; // Exactly one seek for each complete tap pair.
      window.__mydownloadOptionalXSeek?.updateClock?.();
      feedback(side);
      // If X's own double-tap handler ALSO moved the playhead, undo only the
      // overshoot in the seek direction (never touch a stall or a newer tap).
      const dir=side==='left'?-1:1;
      for(const delay of [300,750]){
        setTimeout(()=>{
          if(lastSeek!==record||video.seeking||!video.isConnected)return;
          const expected=next+(video.paused?0:(performance.now()-record.at)/1000);
          if((video.currentTime-expected)*dir>2.5){
            try{video.currentTime=Math.max(0,Math.min(expected,
              Math.max(0,video.duration-.1)));}catch(_){}
          }
        },delay);
      }
    }catch(_) { lastSeek=null; }
  };
  // X's own double-tap tracker can also pair a video tap with a PREVIOUS tap
  // (e.g. on Like/Bookmark) and seek by itself, which looked like random long
  // jumps. After any side tap that we did not turn into a seek, undo a big
  // unexpected playhead move.
  const guardNativeSeek=(video,from,at)=>{
    if(!Number.isFinite(from))return;
    const paused=video.paused;
    for(const delay of [300,800]){
      setTimeout(()=>{
        if(!video.isConnected||video.seeking||activeVideo()!==video)return;
        // We seeked on purpose shortly before or after this tap: the playhead may still be
        // settling (currentTime can be stale), so never "undo" anything around our own seeks.
        if(lastSeek&&lastSeek.video===video&&lastSeek.at>=at-8000)return;
        const expected=from+(paused||video.paused?0:(performance.now()-at)/1000);
        if(Math.abs(video.currentTime-expected)>3){
          try{video.currentTime=Math.max(0,Math.min(expected,
            Math.max(0,video.duration-.1)));}catch(_){}
        }
      },delay);
    }
  };
  const avatarAt=(x,y)=>{
    for(const a of document.querySelectorAll('a[href]')){
      const h=(a.getAttribute('href')||'').split('?')[0];
      if(!/^\/[A-Za-z0-9_]{1,15}\/?$/.test(h))continue;
      const r=a.getBoundingClientRect();
      if(r.width<24||r.width>110||r.height<24||r.height>110||Math.abs(r.width-r.height)>10)continue;
      if(x>=r.left-8&&x<=r.right+8&&y>=r.top-8&&y<=r.bottom+8)return true;
    }
    return false;
  };
  const candidate=(x,y,now)=>{
    if(!viewer())return null;
    if(avatarAt(x,y))return null; // the avatar opens the author's profile, not a seek
    const side=sideAt(x),video=side?activeVideo():null;
    return video?{x,y,time:now,side,video}:null;
  };

  // Let X see touch movement (native vertical swipes), but capture the
  // completed short tap so X never applies its own second seek.
  window.addEventListener('touchstart',e=>{
    tapStart=null;
    // Zoomed or not, a stationary two-tap on the left/right side seeks. A pan or pinch
    // moves more than MAX_MOVE (or uses two fingers), so it never counts as a tap.
    if(e.touches.length!==1||!validTarget(e)){
      // A Like/Bookmark/button tap must not chain into the next seek: X's own
      // tap tracker can pair it with the following video tap.
      lastTap=null;lastSeek=null;return;
    }
    const t=e.touches[0];
    const tap=candidate(t.clientX,t.clientY,performance.now());
    if(!tap){lastTap=null;return;}
    tapStart=tap;
    // The site must not interpret the second down as another double-tap.
    if(lastTap&&sameRegion(tap,lastTap)&&
       tap.time-lastTap.time<=PAIR_MS)block(e);
  },{capture:true,passive:false});
  window.addEventListener('touchmove',e=>{
    if(!tapStart)return;
    if(e.touches.length!==1||
        distance(tapStart,{x:e.touches[0].clientX,
          y:e.touches[0].clientY})>MAX_MOVE){
      tapStart=null;
      lastTap=null;
      lastSeek=null; // A real swipe is navigation, not another seek pair.
    }
  },{capture:true,passive:true});
  window.addEventListener('touchend',e=>{
    const start=tapStart;
    tapStart=null;
    if(!start||e.touches.length!==0||e.changedTouches.length!==1)return;
    const t=e.changedTouches[0],now=performance.now();
    const tap={...start,x:t.clientX,y:t.clientY,time:now};
    if(now-start.time>MAX_TAP_MS||
       distance(tap,start)>MAX_MOVE||!viewer()||
       !start.video.isConnected){
      lastTap=null;return;
    }
    // Stop X's touchend AND its synthesized click for each video-side tap.
    // No arbitrary 680ms lock: four taps = two deliberate 10s seeks.
    recentSideTap=tap;
    guardNativeSeek(tap.video,start.video.currentTime,now);
    // A single tap must still reveal the optional progress controls even
    // though we swallow X's native touchend to prevent duplicate seeking.
    window.__mydownloadOptionalXSeek?.revealBar?.();
    block(e);
    if(lastTap&&sameRegion(tap,lastTap)&&
       now-lastTap.time<=PAIR_MS){
      lastTap=null;
      seekOnce(tap.video,tap.side,now);
    }else lastTap=tap;
  },{capture:true,passive:false});
  window.addEventListener('touchcancel',()=>{
    tapStart=null;lastTap=null;pointerStart=null;
  },{capture:true,passive:true});

  // X can also listen to PointerEvents rather than TouchEvents. Only block
  // a completed stationary touch; pointermoves remain native for scrolling.
  window.addEventListener('pointerdown',e=>{
    pointerStart=null;
    if(e.pointerType!=='touch'||!validTarget(e))return;
    pointerStart=candidate(e.clientX,e.clientY,performance.now());
  },{capture:true,passive:true});
  window.addEventListener('pointermove',e=>{
    if(pointerStart && (e.pointerType!=='touch'||
       distance(pointerStart,{x:e.clientX,y:e.clientY})>MAX_MOVE))
      pointerStart=null;
  },{capture:true,passive:true});
  window.addEventListener('pointerup',e=>{
    const start=pointerStart;
    pointerStart=null;
    if(!start||e.pointerType!=='touch'||!validTarget(e))return;
    if(performance.now()-start.time<=MAX_TAP_MS&&
       distance(start,{x:e.clientX,y:e.clientY})<=MAX_MOVE)
      block(e);
  },{capture:true,passive:false});
  window.addEventListener('pointercancel',()=>{pointerStart=null;},
    {capture:true,passive:true});

  const blockSynthetic=e=>{
    if(!recentSideTap||performance.now()-recentSideTap.time>750||
       !viewer()||!validTarget(e))return;
    const point={x:e.clientX,y:e.clientY,
      side:sideAt(e.clientX),video:recentSideTap.video};
    if(sameRegion(point,recentSideTap))block(e);
  };
  window.addEventListener('click',blockSynthetic,{capture:true});
  window.addEventListener('dblclick',blockSynthetic,{capture:true});
})()
""".trimIndent().replace(
    "__DEDICATED_VIEWER__", X_DEDICATED_X_VIDEO_VIEWER_SCRIPT
)
