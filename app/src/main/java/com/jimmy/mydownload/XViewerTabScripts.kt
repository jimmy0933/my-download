package com.jimmy.mydownload

// JavaScript for the viewer tab under the built-in player: what it shows, its size, diagnostics.

/**
 * Opening a video from an X list (Home, Bookmarks, Likes) makes X's single-page
 * app tear the list down and rebuild it on Back, which looked like jumping and
 * flashing. A tap on a list video is therefore sent to the app, which opens the
 * video in a NEW tab and keeps this list's WebView untouched. Closing that tab
 * returns to the exact, still-live list. Everything else is left to X.
 */
internal val X_VIEW_IN_TAB_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return;
  if (window.__mydownloadViewInTab) return;
  window.__mydownloadViewInTab = true;
  try{console.log('[MDVIT] 點擊攔截已安裝 path='+location.pathname);}catch(_){}

  const MAX_TAP_MS=500, MAX_MOVE=14;
  let start=null, swallowClickUntil=0;
  const clipIdOf=__CLIP__;
  // An author's profile timeline counts as a list too: its clips open in the built-in
  // player in their own tab, so the profile stays exactly where it was.
  const profilePage=()=>
    /^\/[A-Za-z0-9_]{1,15}(?:\/(?:media|with_replies|highlights))?\/?$/.test(location.pathname)&&
    !/^\/(?:home|explore|search|notifications|messages|i|settings|compose|login|logout|tos|privacy)(?:\/|$)/i
      .test(location.pathname);
  const listPage=()=>/^\/(?:home|i\/bookmarks(?:\/\d+)?|i\/history(?:\/likes)?|[^\/]+\/likes)\/?$/.test(
    location.pathname);
  const clipListPage=()=>listPage()||profilePage();
  const interactive=el=>!!el.closest(
    'button,a,input,textarea,select,[role="button"],[role="link"],'+
    '[role="slider"],[role="menuitem"],[role="menu"],[role="switch"],'+
    '#mydownload-optional-x-progress,[data-testid="User-Name"],'+
    '[data-testid="Tweet-User-Avatar"],[data-testid="socialContext"]');
  // X now lays a "view media" button over the video, which used to count as some
  // other interactive element and made this handler skip the tap.
  const mediaButton=el=>el.closest(
    'button[aria-label*="查看媒體"],button[aria-label*="View media" i],'+
    'button[aria-label*="媒體"],button[aria-label*="media" i]');
  let curHandle='';
  const grab=href=>{const m=/^\/([^\/?#]+)\/status\/(\d+)/.exec(href||'');
    if(m){curHandle=m[1];return m[2];}
    const n=/\/status\/(\d+)/.exec(href||'');return n?n[1]:null;};
  let lastDbg=0;
  const dbg=m=>{const n=performance.now();if(n-lastDbg<400)return;lastDbg=n;
    try{console.log('[MDVIT] '+m);}catch(_){}};
  // A picture tile (also in a post that has a video next to it): left to X's photo viewer.
  const pictureAt=(article,e)=>{
    const t=e.touches&&e.touches[0];if(!t)return false;
    const x=t.clientX,y=t.clientY;
    let pic=null;
    for(const el of article.querySelectorAll(
        'img[src*="pbs.twimg.com/media/"],[style*="pbs.twimg.com/media/"]')){
      const q=el.getBoundingClientRect();
      if(q.width>60&&q.height>60&&x>=q.left&&x<=q.right&&y>=q.top&&y<=q.bottom){pic=q;break;}
    }
    if(!pic)return false;
    // A video whose cover is such a picture has its player / play button on the same tile.
    for(const el of article.querySelectorAll('video,[data-testid="videoPlayer"],'+
        '[data-testid="videoComponent"],[data-testid="playButton"],[aria-label*="播放"],[aria-label^="Play" i],'+
        '[aria-label="影片"],[aria-label="Video" i],[role="slider"]')){
      const q=el.getBoundingClientRect();
      if(q.width>0&&q.left<pic.right-4&&q.right>pic.left+4&&q.top<pic.bottom-4&&q.bottom>pic.top+4)return false;
    }
    return true;
  };
  const statusId=e=>{
    if(!clipListPage()||!(e.target instanceof Element))return null;
    const article=e.target.closest('article');
    if(!article)return null;
    if(pictureAt(article,e)){dbg('略過:點到圖片');return null;}
    const mb=mediaButton(e.target);
    const hasVideo=!!article.querySelector('[data-testid="videoPlayer"],[data-testid="videoComponent"],'+
      'video,[data-testid="playButton"],[aria-label*="播放"],[aria-label*="Play" i]');
    let player=null;
    if(mb&&article.contains(mb)&&hasVideo){
      player=mb;
    }else{
      if(interactive(e.target)){
        dbg('略過:點到其他可點元素 '+e.target.tagName+' mb='+(!!mb)+' 影片='+hasVideo);
        return null;
      }
      player=e.target.closest('[data-testid="videoPlayer"],'+
        '[data-testid="videoComponent"]')||
        (e.target.tagName==='VIDEO'?e.target:null);
    }
    if(!player||!article.contains(player)){
      dbg('略過:不是影片區 '+e.target.tagName+' mb='+(!!mb)+' 影片='+hasVideo);
      return null;
    }
    // Tapped the clip inside a quoted post: that post's clip, when its link is there.
    const quote=player.closest('[role="link"][tabindex]:not(a)');
    if(quote&&quote!==article&&article.contains(quote)){
      const own=player.closest('a[href*="/status/"]')||quote.querySelector('a[href*="/status/"]');
      const id=own&&grab(own.getAttribute('href'));
      if(id){dbg('命中引用貼文的影片 id='+id);return id;}
    }
    // The post's own timestamp link, never a quoted post's.
    for(const time of article.querySelectorAll('a[href*="/status/"] time')){
      const a=time.closest('a');
      if(!a||a.closest('[role="link"][tabindex]:not(a)'))continue;
      const id=grab(a.getAttribute('href'));
      if(id){dbg('命中影片 id='+id);return id;}
    }
    // New X markup: no usable <time> link. Take any link to a post. A quoted post is a
    // link-role wrapper INSIDE this article; wrappers outside it are fine.
    const hrefs=[];
    for(const a of article.querySelectorAll('a[href*="/status/"]')){
      const href=a.getAttribute('href')||'';
      hrefs.push(href.slice(0,40));
      const wrap=a.closest('[role="link"][tabindex]:not(a)');
      if(wrap&&article.contains(wrap)&&wrap!==article)continue;
      const id=grab(href);
      if(id){dbg('命中影片(備用連結) id='+id);return id;}
    }
    dbg('略過:找不到貼文連結 '+hrefs.join(' | '));
    return null;
  };
  // Raw diagnostics: do touch events reach this script at all, and does it throw?
  const rawAt={};
  const raw=(kind,e)=>{const n=performance.now();if(n-(rawAt[kind]||0)<700)return;rawAt[kind]=n;
    try{const t=e.target;console.log('[MDVIT] 原始 '+kind+' path='+location.pathname+
      ' 目標='+(t&&t.tagName)+' 在貼文內='+(!!(t&&t.closest&&t.closest('article')))+
      ' 手指='+(e.touches?e.touches.length:'-'));}catch(_){}};
  window.addEventListener('error',ev=>{
    try{console.log('[MDVIT] 腳本錯誤 '+ev.message+' @'+(ev.lineno||''));}catch(_){}
  },true);
  document.addEventListener('click',e=>raw('click',e),{capture:true});
  document.addEventListener('pointerdown',e=>raw('pointerdown',e),{capture:true});
  document.addEventListener('touchstart',e=>{
    raw('touchstart',e);
    start=null;
    if(e.touches.length!==1)return;
    let id=null;
    try{id=statusId(e);}catch(err){
      try{console.log('[MDVIT] statusId 出錯 '+(err&&err.message));}catch(_){}
    }
    if(!id)return;
    const t=e.touches[0];
    let clip='';
    try{clip=clipIdOf(e.target.closest('article'),t.clientX,t.clientY);}catch(_){}
    start={x:t.clientX,y:t.clientY,time:performance.now(),id,clip,handle:curHandle};
  },{capture:true,passive:true});
  document.addEventListener('touchmove',e=>{
    if(!start)return;
    const t=e.touches[0];
    if(e.touches.length!==1||
        Math.hypot(t.clientX-start.x,t.clientY-start.y)>MAX_MOVE)start=null;
  },{capture:true,passive:true});
  document.addEventListener('touchend',e=>{
    const s=start;start=null;
    if(!s)return;
    if(e.touches.length!==0||performance.now()-s.time>MAX_TAP_MS){
      try{console.log('[MDVIT] 略過:按太久 '+Math.round(performance.now()-s.time)+'ms');}catch(_){}
      return;
    }
    try{console.log('[MDVIT] 攔截成功 → 開分頁 '+s.id+' 影片='+(s.clip||'未知'));}catch(_){}
    if(e.cancelable)e.preventDefault();
    e.stopImmediatePropagation();
    swallowClickUntil=performance.now()+700;
    // Handled natively (WebViewClient): opens a new tab, leaves this page as is.
    // Straight to X's player route when the author is known, skipping the post page.
    const target=s.handle&&s.handle!=='i'?
      'https://x.com/'+s.handle+'/status/'+s.id+'/mediaviewer':
      'https://x.com/i/status/'+s.id;
    location.href='mydownloadviewer://open?u='+encodeURIComponent(target)+
      '&v='+s.clip;
  },{capture:true,passive:false});
  // List pages: links that lead to other websites are not allowed to open.
  const xHost=h=>/(?:^|\.)(?:x\.com|twitter\.com|twimg\.com)$/i.test(h);
  document.addEventListener('click',e=>{
    if(!listPage()||!(e.target instanceof Element))return;
    const a=e.target.closest('a[href]');
    if(!a)return;
    let u;
    try{u=new URL(a.getAttribute('href'),location.href);}catch(_){return;}
    if(u.protocol!=='http:'&&u.protocol!=='https:')return;
    if(xHost(u.hostname))return;
    e.preventDefault();e.stopImmediatePropagation();
    try{console.log('[MDEXT] '+u.hostname);}catch(_){}
  },{capture:true});
  document.addEventListener('click',e=>{
    if(performance.now()<swallowClickUntil&&e.target instanceof Element&&
        (mediaButton(e.target)||!interactive(e.target))){
      e.preventDefault();e.stopImmediatePropagation();
    }
  },{capture:true});
})()
""".trimIndent().replace("__CLIP__", X_CLIP_ID_JS)

/** What fills the screen in X's viewer: "video", "photo", or "" (still loading). */
internal const val X_VIEWER_KIND_SCRIPT = "(function(){var w=innerWidth,h=innerHeight;" +
    "function on(e){var r=e.getBoundingClientRect();return (r.width>=w*.85||r.height>=h*.85)&&" +
    "r.left<=w/2&&r.right>=w/2&&r.top<=h/2&&r.bottom>=h/2;}" +
    "function any(q){return Array.prototype.some.call(document.querySelectorAll(q),on);}" +
    "if(any('video,[data-testid=\"videoPlayer\"],[data-testid=\"videoComponent\"]'))return 'video';" +
    "return any('img[src*=\"pbs.twimg.com/media/\"],[style*=\"pbs.twimg.com/media/\"]')?'photo':'';})()"

/** The X viewer's scroll container: the scrollable ancestor of the most visible video. */
internal const val X_VIEWER_SCROLLER_JS =
    "(function(){var best=null,score=-1;document.querySelectorAll('video').forEach(function(v){" +
        "var r=v.getBoundingClientRect();var vis=Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(0,r.top));" +
        "if(vis>score){score=vis;best=v;}});var el=best;while(el&&el!==document.body){" +
        "var cs=getComputedStyle(el);if(/(auto|scroll)/.test(cs.overflowY)&&el.scrollHeight>el.clientHeight+10)break;" +
        "el=el.parentElement;}return (el&&el!==document.body)?el:(document.scrollingElement||document.documentElement);})()"

internal const val X_VIEWER_SCROLL_GET_JS =
    "(function(){var sc=" + X_VIEWER_SCROLLER_JS + ";return Math.round(sc.scrollTop);})()"

internal fun xViewerScrollSetJs(top: Int): String =
    "(function(){var sc=" + X_VIEWER_SCROLLER_JS + ";if(Math.abs(sc.scrollTop-" + top + ")>40){" +
        "sc.scrollTop=" + top + ";return 'set:'+Math.round(sc.scrollTop);}return 'ok';})()"

/** Viewer page under the built-in player: its own videos never make a sound. Idempotent. */
internal const val X_VIEWER_SILENCE_SCRIPT = "(function(){if(window.__mdSilence)return;window.__mdSilence=1;" +
    "function f(e){var v=e.target;if(v&&v.tagName==='VIDEO'&&!v.muted&&" +
    "/\\/status\\/\\d+\\/mediaviewer\\/?$/i.test(location.pathname))v.muted=true;}" +
    "['play','playing','volumechange'].forEach(function(n){document.addEventListener(n,f,true);});" +
    "document.querySelectorAll('video').forEach(function(v){f({target:v});});})()"

/**
 * Viewer tabs only. The post page opened from a list shows the video inline and
 * needs one more real tap to enter X's own playback viewer. X ignores scripted
 * clicks, so this only REPORTS where the player is; the app then sends a genuine
 * touch there (see autoEnterViewer).
 */
internal val X_VIEWER_PROBE_SCRIPT = """
(() => {
  const open=/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname)||!!document.querySelector(
    '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],'+
    '#layers [role="dialog"]:has(video)');
  const post=/^\/[^\/]+\/status\/\d+\/?$/.test(location.pathname);
  const player=document.querySelector('article [data-testid="videoPlayer"]')||
    document.querySelector('[data-testid="videoPlayer"]');
  const video=(player&&player.querySelector('video'))||
    document.querySelector('article video');
  const target=video||player;
  if(!target)return JSON.stringify({open:open,ready:false});
  const r=target.getBoundingClientRect();
  const cy=(r.top+r.bottom)/2;
  return JSON.stringify({
    open:open,
    ready:post&&r.width>80&&r.height>60&&cy>0&&cy<innerHeight,
    x:r.left+r.width/2,y:cy,w:r.width,dpr:window.devicePixelRatio||1
  });
})()
""".trimIndent()

/** Describes what sits in the bottom-right corner of X pages (the compose button). */
internal val X_CORNER_DIAG_SCRIPT = """
(() => {
  const out=[];
  for(const [dx,dy] of [[45,100],[40,130],[60,90]]){
    const chain=[];
    for(let el=document.elementFromPoint(innerWidth-dx,innerHeight-dy);
        el&&el!==document.body&&chain.length<6;el=el.parentElement){
      const r=el.getBoundingClientRect();
      chain.push([el.tagName,(el.getAttribute('data-testid')||'').slice(0,24),
        (el.getAttribute('aria-label')||'').slice(0,12),
        getComputedStyle(el).position,Math.round(r.width)+'x'+Math.round(r.height),
        el.getAttribute('data-mydownload-fab')||'']);
    }
    out.push(chain);
  }
  return JSON.stringify({path:location.pathname.slice(0,40),iw:innerWidth,ih:innerHeight,
    fab:document.querySelectorAll('[data-mydownload-fab]').length,c:out});
})()
""".trimIndent()

/**
 * X's player page overlays the author name, handle, caption and "show more" on the
 * video. Keep only the avatar (and the buttons): hide every other text in the lower part
 * of the screen. X's new markup has no stable test ids, so this goes by text and
 * position, not by selector. Idempotent; runs on the /mediaviewer route only.
 */
internal val X_MEDIAVIEWER_INFO_SCRIPT = """
(() => {
  if(!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))return 'no';
  if(!document.getElementById('mydownload-hide-info-css')){
    const st=document.createElement('style');
    st.id='mydownload-hide-info-css';
    st.textContent='[data-mydownload-hide-info="1"]{visibility:hidden!important;pointer-events:none!important}';
    (document.head||document.documentElement).appendChild(st);
  }
  // Tapping the author avatar opens the author's profile (the page path names the author
  // of the clip on screen). Hit-tested by coordinates because X layers overlays on top.
  if(!window.__mydownloadAvatarTap){
    window.__mydownloadAvatarTap=true;
    document.addEventListener('click',e=>{
      const m=/^\/([^\/?#]+)\/status\/\d+\/mediaviewer\/?$/i.exec(location.pathname);
      if(!m||m[1]==='i')return;
      const x=e.clientX,y=e.clientY;
      // Whatever is under the finger: a small square image (or background image) in the
      // lower part of the screen is the avatar. Not tied to the image URL, which is a
      // placeholder on a freshly loaded first clip.
      // Landscape is wide and short: the overlay starts higher and spreads further right.
      const land=innerWidth>innerHeight*1.12;
      const lower=y>innerHeight*(land?0.25:0.45);
      const leftZone=x<innerWidth*(land?0.5:0.4);
      let hit=false;
      const seen=[];
      for(const c of document.elementsFromPoint(x,y)){
        const r=c.getBoundingClientRect();
        const sq=r.width>=24&&r.width<=90&&r.height>=24&&r.height<=90&&
          Math.abs(r.width-r.height)<=8;
        const css=getComputedStyle(c);
        const img=c.tagName==='IMG'||/url\(/.test(css.backgroundImage||'');
        if(lower&&leftZone)seen.push(c.tagName+(sq?'□':'')+(img?'●':''));
        if(sq&&img){hit=true;break;}
      }
      // X turns the avatar link pointer-events:none while its controls are hidden (and
      // after a rotation), so hit-testing misses it. Fall back to the link's own box.
      if(!hit){
        for(const a of document.querySelectorAll('a[href]')){
          const h=(a.getAttribute('href')||'').split('?')[0].toLowerCase().replace(/\/$/,'');
          if(h!=='/'+m[1].toLowerCase())continue;
          const r=a.getBoundingClientRect();
          if(r.width<24||r.width>110||r.height<24||r.height>110||Math.abs(r.width-r.height)>10)continue;
          if(x>=r.left-8&&x<=r.right+8&&y>=r.top-8&&y<=r.bottom+8){hit=true;seen.push('A□盒');break;}
        }
      }
      if(lower&&leftZone){
        try{console.log('[MDVIT] 頭像探測 '+(land?'橫 ':'直 ')+(hit?'命中':'沒中')+' '+seen.join('>'));}catch(_){}
      }
      if(!hit||!lower||!leftZone)return;
      e.preventDefault();e.stopImmediatePropagation();
      const handle=m[1];
      const a=Array.from(document.querySelectorAll('a[href]')).find(el=>
        (el.getAttribute('href')||'').toLowerCase()==='/'+handle.toLowerCase());
      if(a){a.click();return;}
      try{
        history.pushState({},'','/'+handle);
        window.dispatchEvent(new PopStateEvent('popstate',{state:{}}));
      }catch(_){location.href='/'+handle;}
    },{capture:true});
  }
  // Tapping where the hidden author name / caption was must not open the post page:
  // swallow the click there (buttons, like/bookmark and the avatar still work).
  if(!window.__mydownloadHiddenTapGuard){
    window.__mydownloadHiddenTapGuard=true;
    document.addEventListener('click',e=>{
      if(!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))return;
      const x=e.clientX,y=e.clientY;
      let inside=false;
      for(const h of document.querySelectorAll('[data-mydownload-hide-info]')){
        const r=h.getBoundingClientRect();
        if(r.width>1&&x>=r.left-6&&x<=r.right+6&&y>=r.top-6&&y<=r.bottom+6){inside=true;break;}
      }
      if(!inside)return;
      for(const c of document.elementsFromPoint(x,y)){
        if(c.closest&&c.closest('button,[role="button"],#mydownload-optional-x-progress,[aria-label*="喜歡"],[aria-label*="書籤"],[aria-label*="Like" i],[aria-label*="Bookmark" i]'))return;
      }
      e.preventDefault();e.stopImmediatePropagation();
    },{capture:true});
  }
  // The player page is a dead end by design: any tap on a link (post page, profile, ads,
  // "view post" overlays) is swallowed. Our own avatar handler clicks programmatically
  // (not trusted), which is let through.
  if(!window.__mydownloadViewerLinkGuard){
    window.__mydownloadViewerLinkGuard=true;
    document.addEventListener('click',e=>{
      if(!e.isTrusted)return;
      if(!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))return;
      const t=e.target&&e.target.closest?e.target:null;
      const link=t&&t.closest('a[href],[role="link"]');
      if(!link)return;
      if(t.closest('button,[role="button"],#mydownload-optional-x-progress'))return;
      e.preventDefault();e.stopImmediatePropagation();
      try{console.log('[MDVIT] 擋下連結點擊 '+(link.getAttribute('href')||link.getAttribute('aria-label')||link.tagName).slice(0,80));}catch(_){}
    },{capture:true});
  }
  const keep='button,[role="button"],#mydownload-optional-x-progress,video,'+
    '[aria-label*="喜歡"],[aria-label*="書籤"],[aria-label*="Like" i],[aria-label*="Bookmark" i]';
  const more=/^(?:顯示更多|显示更多|Show more|…|\.\.\.|翻譯自.*|翻译自.*|Translated from.*|顯示原文|显示原文|Show original)$/i;
  const follow=/^(?:跟隨|跟随|關注|关注|Follow|Following|正在跟隨|正在跟随|已跟隨|已跟随)$/i;
  const scan=root=>{
  // The blue verified tick next to the author name.
  let n=0;
  for(const badge of (root||document).querySelectorAll(
      '[data-testid="icon-verified"],svg[aria-label*="認證"],svg[aria-label*="已驗證"],'+
      'svg[aria-label*="Verified" i]')){
    if(badge.hasAttribute('data-mydownload-hide-info'))continue;
    const r=badge.getBoundingClientRect();
    const card=Math.floor((r.top+r.bottom)/2/innerHeight);
    const within=((r.top+r.bottom)/2)-card*innerHeight;
    if(r.width<2||within<innerHeight*(innerWidth>innerHeight*1.12?0.2:0.35))continue;
    badge.setAttribute('data-mydownload-hide-info','1');
    n++;
  }
  const walker=document.createTreeWalker(root||document.body,NodeFilter.SHOW_TEXT);
  let node;
  while((node=walker.nextNode())){
    const text=(node.nodeValue||'').trim();
    if(!text)continue;
    const el=node.parentElement;
    if(!el||el.hasAttribute('data-mydownload-hide-info'))continue;
    if(el.closest('script,style,noscript'))continue;
    const isMore=more.test(text);
    const isFollow=follow.test(text);
    if(!isMore&&!isFollow&&el.closest(keep))continue;
    if((isMore||isFollow)&&el.closest('#mydownload-optional-x-progress'))continue;
    const r=el.getBoundingClientRect();
    // The overlay sits in the lower part of a card; ignore the top bar area.
    const card=Math.floor((r.top+r.bottom)/2/innerHeight);
    const within=((r.top+r.bottom)/2)-card*innerHeight;
    if(r.width<2||r.height<2||within<innerHeight*(innerWidth>innerHeight*1.12?0.2:0.35))continue;
    // The Follow button goes too: hide the whole button, not just its label.
    const target=isFollow?(el.closest('button,[role="button"]')||el):el;
    target.setAttribute('data-mydownload-hide-info','1');
    const link=target.closest('a[href],[role="link"]');
    if(link&&!link.querySelector('video,button,[role="button"],img')){
      const lr=link.getBoundingClientRect();
      if(lr.height<140)link.setAttribute('data-mydownload-hide-info','1');
    }
    n++;
  }
    return n;
  };
  window.__mydownloadHideInfoScan=scan;
  // X rebuilds the overlay (first clip loading, tapping the video) faster than the app's
  // polling; re-hide on every DOM change and shortly after every tap.
  if(!window.__mydownloadHideInfoObs){
    let timer=0,full=false;
    const pending=new Set();
    const later=(ms,all)=>{
      if(all)full=true;
      if(timer)return;
      timer=setTimeout(()=>{
        timer=0;
        const roots=Array.from(pending),doFull=full||roots.length>40;
        pending.clear();full=false;
        if(!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))return;
        const f=window.__mydownloadHideInfoScan;
        if(!f)return;
        try{
          if(doFull)f();
          else for(const r of roots)if(r.isConnected)f(r);
        }catch(_){}
      },ms);
    };
    // Only newly ADDED nodes matter (X rebuilding the overlay). Counter / clock text updates
    // and removals are ignored, and only the added subtrees are scanned: scanning the whole
    // page on every mutation made the player stutter.
    window.__mydownloadHideInfoObs=new MutationObserver(list=>{
      for(const m of list){
        if(!m.addedNodes||!m.addedNodes.length)continue;
        for(const n of m.addedNodes){
          const el=n.nodeType===1?n:n.parentElement;
          if(!el||!el.closest||el.closest('#mydownload-optional-x-progress,video,button,[role="slider"]'))continue;
          pending.add(el);
        }
      }
      if(pending.size)later(160,false);
    });
    window.__mydownloadHideInfoObs.observe(document.body,{childList:true,subtree:true});
    for(const ev of ['touchend','click']){
      document.addEventListener(ev,()=>{later(0,true);setTimeout(()=>later(0,true),150);setTimeout(()=>later(0,true),500);},{capture:true,passive:true});
    }
  }
  return 'hid:'+scan();
})()
""".trimIndent()

/** One compact JSON line describing the fullscreen layout, for the diagnostic log. */
internal val X_LAYOUT_DIAG_SCRIPT = """
(() => {
  const rect=e=>{
    if(!e)return null;
    const b=e.getBoundingClientRect();
    return [Math.round(b.left),Math.round(b.top),Math.round(b.width),Math.round(b.height)];
  };
  const q=s=>document.querySelector(s);
  const videos=Array.from(document.querySelectorAll('video')).sort((a,b)=>{
    const A=a.getBoundingClientRect(),B=b.getBoundingClientRect();
    return B.width*B.height-A.width*A.height;
  });
  const bar=document.getElementById('mydownload-optional-x-progress');
  const carousel=window.__mydownloadLandscapeCarousel||{};
  const vv=window.visualViewport;
  return JSON.stringify({
    path:location.pathname,
    iw:innerWidth,ih:innerHeight,dpr:window.devicePixelRatio,
    vv:vv?[Math.round(vv.width),Math.round(vv.height),vv.scale]:null,
    attrs:Array.from(document.documentElement.attributes)
      .filter(a=>a.name.indexOf('data-mydownload')===0)
      .map(a=>a.name.replace('data-mydownload-','')+'='+a.value).join(','),
    video:rect(videos[0]),
    acts:Array.from(document.querySelectorAll(
      '[data-testid="like"],[data-testid="unlike"],[data-testid="bookmark"],[data-testid="removeBookmark"],'+
      '[data-testid="reply"],[data-testid="retweet"],[role="group"],'+
      '[aria-label*="Like" i],[aria-label*="Bookmark" i],[aria-label*="喜歡"],[aria-label*="書籤"],[aria-label*="讚"]'))
      .slice(0,8).map(e=>{
        const c=getComputedStyle(e);
        let hid='';
        for(let p=e;p&&p!==document.body;p=p.parentElement){
          const k=getComputedStyle(p);
          if(k.display==='none'||k.visibility==='hidden'||k.opacity==='0'){
            hid=(p.getAttribute('data-testid')||p.tagName)+':'+k.display+'/'+k.visibility+'/'+k.opacity;break;
          }
        }
        return [(e.getAttribute('data-testid')||e.getAttribute('aria-label')||e.tagName).slice(0,24),rect(e),e.getAttribute('data-mydownload-native-like')||
          e.getAttribute('data-mydownload-native-bookmark')||'',hid];
      }),
    viewer:rect(q('[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"]')),
    dialog:rect(q('#layers [role="dialog"]')),
    bar:bar?[bar.style.display,rect(bar)]:null,
    carousel:{h:carousel.height,on:carousel.enabled,rot:carousel.rotating,track:!!carousel.track},
    zoomed:window.__mydownloadMediaZoom&&window.__mydownloadMediaZoom.isZoomed?
      window.__mydownloadMediaZoom.isZoomed():null
  });
})()
""".trimIndent()

/**
 * X's /mediaviewer page always reserves a fixed strip (~92 CSS px) under the video for
 * its own controls. In the app's fullscreen mode that strip is just black, so the
 * video never fills the screen. Scale the video column up to use it, but only as far
 * as the picture still fits the width (never crop the sides). Idempotent; "off"
 * removes everything it added.
 */
internal fun xMediaviewerFillScript(on: Boolean): String = """
(() => {
  const attr='data-mydownload-fill';
  const release=el=>{
    el.removeAttribute(attr);
    el.style.removeProperty('transform');
    el.style.removeProperty('transform-origin');
  };
  const clearAll=()=>{for(const el of document.querySelectorAll('['+attr+']'))release(el);};
  if(!__ON__||!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname)){
    clearAll();return 'off';
  }
  const ih=innerHeight,iw=innerWidth;
  // X stacks one card per video vertically and swipes between them, so EVERY card
  // gets its own scale (picking just the "current" one left the next card unscaled).
  const targets=new Map();
  for(const video of document.querySelectorAll('video')){
    const vh=video.offsetHeight,vw=video.offsetWidth;
    if(!vh||!vw)continue;
    // The column: the highest ancestor that is still only as tall as the video.
    let col=video;
    for(let p=video.parentElement;p&&p!==document.body;p=p.parentElement){
      if(p.offsetHeight>vh+3)break;
      col=p;
    }
    const holder=col.parentElement;
    const free=ih-col.offsetHeight;
    if(!holder||holder.offsetHeight<ih*0.9||free<20||free>220)continue;
    // Displayed picture inside the (object-fit: contain) element.
    const ratio=(video.videoWidth&&video.videoHeight)?video.videoWidth/video.videoHeight:vw/vh;
    const pictureW=Math.min(vw,vh*ratio);
    const scale=Math.min(ih/col.offsetHeight,iw/Math.max(1,pictureW));
    if(scale<1.02)continue;
    targets.set(col,scale);
  }
  for(const el of document.querySelectorAll('['+attr+']'))if(!targets.has(el))release(el);
  for(const [col,scale] of targets){
    col.setAttribute(attr,'1');
    col.style.setProperty('transform-origin','50% 0','important');
    col.style.setProperty('transform','scale('+scale.toFixed(4)+')','important');
  }
  return 'scaled:'+targets.size;
})()
""".trimIndent().replace("__ON__", on.toString())
