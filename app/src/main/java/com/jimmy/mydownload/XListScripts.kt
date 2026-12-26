package com.jimmy.mydownload

// JavaScript for X lists: swipes, the "last seen" mark, the previous / next video post.

/**
 * Viewer tabs opened from the Likes / Bookmarks lists: an up/down swipe must not scroll
 * X's recommendations; it asks the app for the previous / next video of THAT list
 * (console message "[MDLIST] next|prev"). Idempotent.
 */
internal val X_LIST_SWIPE_SCRIPT = """
(() => {
  if(window.__mydownloadListSwipe)return;
  window.__mydownloadListSwipe=true;
  let s=null,vertical=false,fired=false;
  const route=()=>/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname);
  const bad=e=>e.target instanceof Element&&!!e.target.closest(
    '#mydownload-optional-x-progress,[role="slider"],input,[data-testid="playButton"]');
  const zoomed=()=>{try{return !!(window.__mydownloadMediaZoom&&
    window.__mydownloadMediaZoom.isZoomed&&window.__mydownloadMediaZoom.isZoomed());}catch(_){return false;}};
  window.addEventListener('touchstart',e=>{
    s=null;vertical=false;fired=false;
    if(e.touches.length!==1||!route()||bad(e)||zoomed())return;
    const t=e.touches[0];s={x:t.clientX,y:t.clientY};
  },{capture:true,passive:true});
  window.addEventListener('touchmove',e=>{
    if(!s)return;
    if(e.touches.length!==1){s=null;vertical=false;return;}
    const t=e.touches[0],dx=t.clientX-s.x,dy=t.clientY-s.y;
    if(!vertical){
      if(Math.abs(dy)>6&&Math.abs(dy)>Math.abs(dx)*1.4)vertical=true;
      else if(Math.abs(dx)>14){s=null;return;}
    }
    if(vertical){if(e.cancelable)e.preventDefault();e.stopImmediatePropagation();}
  },{capture:true,passive:false});
  window.addEventListener('touchend',e=>{
    if(!s)return;
    const t=e.changedTouches[0],dy=t.clientY-s.y,was=vertical;
    s=null;vertical=false;
    if(!was)return;
    if(e.cancelable)e.preventDefault();
    e.stopImmediatePropagation();
    if(Math.abs(dy)>60&&!fired){
      fired=true;
      try{console.log('[MDLIST] '+(dy<0?'next':'prev'));}catch(_){}
    }
  },{capture:true,passive:false});
})()
""".trimIndent()

/**
 * X lists: the post watched last stands out (blue frame + tint). X drops and re-creates posts
 * while scrolling, so the mark is put back whenever the list changes. Idempotent.
 */
internal fun xSeenMarkScript(postId: String): String = """
(() => {
  const own=a=>{
    for(const l of a.querySelectorAll('a[href*="/status/"]')){
      const w=l.closest('[role="link"][tabindex]:not(a)');
      if(w&&w!==a&&a.contains(w))continue;
      const m=/^\/[^\/?#]+\/status\/(\d+)/.exec(l.getAttribute('href')||'');
      if(m)return m[1];
    }
    return '';
  };
  let S=window.__mdSeen;
  if(!S){
    S=window.__mdSeen={id:'',timer:0};
    S.apply=()=>{
      S.timer=0;
      if(!document.getElementById('md-seen-style')){
        const c=document.createElement('style');c.id='md-seen-style';
        c.textContent='article[data-md-seen]{background-color:rgba(29,155,240,.22)!important;'+
          'box-shadow:inset 0 0 0 3px #1d9bf0,inset 9px 0 0 0 #1d9bf0!important;border-radius:10px!important}';
        (document.head||document.documentElement).appendChild(c);
      }
      const list=!/\/status\/\d+/.test(location.pathname);
      document.querySelectorAll('article').forEach(a=>{
        const on=list&&!!S.id&&own(a)===S.id;
        if(on!==a.hasAttribute('data-md-seen'))a.toggleAttribute('data-md-seen',on);
      });
    };
    new MutationObserver(()=>{if(!S.timer)S.timer=setTimeout(S.apply,200);})
      .observe(document.documentElement,{childList:true,subtree:true});
  }
  if(S.id!=='__ID__'){S.id='__ID__';S.apply();}
})()
""".trimIndent().replace("__ID__", postId)

internal fun postIdOf(url: String): String? =
    Regex("/status/(\\d+)").find(url)?.groupValues?.get(1)

/** JS: the media id of the clip shown in a post (at a point if given), "" if not certain. */
internal const val X_CLIP_ID_JS = "(function(a,x,y){var re=/(?:ext_tw_video|amplify_video|tweet_video)(?:_thumb)?\\/(\\d{6,22})/;" +
    "var all={},hit='';a.querySelectorAll('video,img[src*=\"_thumb/\"],[style*=\"_thumb/\"]').forEach(function(e){" +
    "var m=re.exec(e.poster||'')||re.exec(e.currentSrc||e.src||'')||re.exec(e.getAttribute('style')||'');if(!m)return;" +
    "all[m[1]]=1;var r=e.getBoundingClientRect();" +
    "if(!hit&&x!=null&&r.width>0&&x>=r.left&&x<=r.right&&y>=r.top&&y<=r.bottom)hit=m[1];});" +
    "var k=Object.keys(all);return hit||(k.length===1?k[0]:'');})"

/** Runs in the (paused, still loaded) list tab: the previous/next VIDEO post around __ID__. */
/** [peek]: only look at what is loaded, without moving the list. [skip]: posts known to have no video. */
internal fun xListNeighborScript(
    currentId: String, dir: Int, first: Boolean, skip: List<String> = emptyList(), peek: Boolean = false
): String = """
(() => {
  const cur='__ID__',dir=__DIR__,peek=__PEEK__,skip=new Set([__SKIP__]);
  const hasVid=a=>!!a.querySelector('video,[data-testid="videoPlayer"],[data-testid="videoComponent"],'+
    '[data-testid="playButton"],button[aria-label*="查看媒體"],button[aria-label*="View media" i]');
  const info=a=>{
    for(const t of a.querySelectorAll('a[href*="/status/"] time')){
      const l=t.closest('a');
      if(!l||l.closest('[role="link"][tabindex]:not(a)'))continue;
      const m=/^\/([^\/?#]+)\/status\/(\d+)/.exec(l.getAttribute('href')||'');
      if(m)return {h:m[1],id:m[2]};
    }
    for(const l of a.querySelectorAll('a[href*="/status/"]')){
      const w=l.closest('[role="link"][tabindex]:not(a)');
      if(w&&a.contains(w)&&w!==a)continue;
      const m=/^\/([^\/?#]+)\/status\/(\d+)/.exec(l.getAttribute('href')||'');
      if(m)return {h:m[1],id:m[2]};
    }
    return null;
  };
  // An author's page: only this author's own videos (no reposts, ads, pictures or quoted
  // clips). There may be many posts without a video in between, and X removes posts that are
  // far off screen, so remember what was already looked at while loading further.
  const profileStep=owner=>{
    const ownVid=a=>Array.from(a.querySelectorAll('video,[data-testid="videoPlayer"],'+
      '[data-testid="videoComponent"],[data-testid="playButton"],img[src*="_thumb/"],[style*="_thumb/"],'+
      '[aria-label="播放"],[aria-label="Play" i]')).some(v=>{
        const q=v.closest('[role="link"][tabindex]:not(a)');
        return !(q&&q!==a&&a.contains(q));
      });
    const items=Array.from(document.querySelectorAll('article'))
      .map(a=>({a:a,i:info(a)})).filter(x=>x.i);
    let W=peek?null:window.__mdWalk;
    if(peek)W={seen:{}};
    else if(__FIRST__||!W||W.cur!==cur||W.dir!==dir)W=window.__mdWalk={cur:cur,dir:dir,seen:{},still:0,edge:''};
    const at=items.findIndex(x=>x.i.id===cur);
    const older=(x,y)=>x.length!==y.length?x.length<y.length:x<y;
    let todo;
    if(at>=0){
      todo=dir>0?items.slice(at+1):items.slice(0,at).reverse();
      (dir>0?items.slice(0,at+1):items.slice(at)).forEach(x=>{W.seen[x.i.id]=1;});
    }else{
      todo=dir>0?items:items.slice().reverse();
      // The current post is no longer on the page: an author's posts are in time order.
      if(!Object.keys(W.seen).length)
        todo=todo.filter(x=>dir>0?older(x.i.id,cur):older(cur,x.i.id));
    }
    for(const x of todo){
      if(W.seen[x.i.id])continue;
      W.seen[x.i.id]=1;
      if(x.i.h.toLowerCase()!==owner||skip.has(x.i.id)||!ownVid(x.a))continue;
      if(!peek)try{x.a.scrollIntoView({block:'center'});}catch(_){}
      try{x.i.v=__CLIP__(x.a);}catch(_){}
      return JSON.stringify(x.i);
    }
    if(peek)return 'none';
    const root=document.scrollingElement||document.documentElement;
    if(dir<0&&root.scrollTop<=0)return 'none';
    const edge=(items.length?items[dir>0?items.length-1:0].i.id:'')+'/'+Math.round(root.scrollTop);
    W.still=edge===W.edge?W.still+1:0;W.edge=edge;
    if(W.still>=5)return 'none';
    if(items.length){
      try{items[dir>0?items.length-1:0].a.scrollIntoView({block:dir>0?'end':'start'});}catch(_){}
    }
    window.scrollBy(0,dir*innerHeight*0.6);
    return 'more';
  };
  const own=(/^\/([A-Za-z0-9_]{1,15})(?:\/(?:media|with_replies|highlights))?\/?$/.exec(location.pathname)||[])[1];
  if(own&&!/^(?:home|explore|search|notifications|messages|i|settings)$/i.test(own))return profileStep(own.toLowerCase());
  const list=Array.from(document.querySelectorAll('article')).map(a=>({a:a,i:info(a)}));
  const idx=list.findIndex(x=>x.i&&x.i.id===cur);
  if(idx<0)return 'lost';
  for(let k=idx+dir;k>=0&&k<list.length;k+=dir){
    const x=list[k];
    if(x.i&&!skip.has(x.i.id)&&hasVid(x.a)){
      if(!peek)try{x.a.scrollIntoView({block:'center'});}catch(_){}
      try{x.i.v=__CLIP__(x.a);}catch(_){}
      return JSON.stringify(x.i);
    }
  }
  // Forward past the loaded part: bring the last post into view so X loads the next page
  // (the current post stays rendered next to it). The app retries afterwards.
  if(!peek&&dir>0&&list.length){
    try{list[list.length-1].a.scrollIntoView({block:'end'});}catch(_){}
    window.scrollBy(0,innerHeight*0.6);
    return 'more';
  }
  return 'none';
})()
""".trimIndent().replace("__ID__", currentId).replace("__DIR__", dir.toString())
    .replace("__CLIP__", X_CLIP_ID_JS).replace("__FIRST__", first.toString())
    .replace("__PEEK__", peek.toString())
    .replace("__SKIP__", skip.joinToString(",") { "'" + it + "'" })
