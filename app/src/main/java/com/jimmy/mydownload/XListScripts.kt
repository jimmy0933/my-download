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

/** JS: author and id of an article's own post (never those of a post quoted in it). */
private val X_POST_INFO_JS = """
a=>{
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
  }
""".trim()

/** JS: a pinned post stands first whatever its age. */
private const val X_POST_PINNED_JS = "(a=>{const s=a.querySelector('[data-testid=\"socialContext\"]');" +
    "return !!s&&/置頂|置顶|釘選|钉选|pinned/i.test(s.textContent||'');})"

/**
 * Moves a list (behind the player) down to post [postId]: an author's page ([handle]), or
 * Bookmarks / Likes ([handle] blank). For 觀看書籤 and lists Android dropped. Run again and
 * again: every run looks at what X has rendered and scrolls on to the last post there, which
 * makes X load more. Returns "found", "passed" (the post is gone; stopped where it would
 * be), "end" (the page has no more posts) or how many posts were looked at so far.
 */
internal fun xListSeekScript(postId: String, handle: String, path: String, quiet: Boolean): String = """
(() => {
  const cur='__ID__',owner='__OWNER__'.toLowerCase();
  // Still the page before it (or a blank one): the list is loading.
  if(location.pathname.replace(/\/$/,'').toLowerCase()!=='__PATH__'.toLowerCase())return '0';
  if(__QUIET__)document.querySelectorAll('video').forEach(v=>{v.muted=true;try{v.pause()}catch(_){}});
  const info=__INFO__;
  const pinned=__PINNED__;
  const older=(x,y)=>x.length!==y.length?x.length<y.length:x<y;
  const root=document.scrollingElement||document.documentElement;
  const items=Array.from(document.querySelectorAll('article'))
    .map(a=>({a:a,i:info(a)})).filter(x=>x.i);
  const hit=items.find(x=>x.i.id===cur);
  let S=window.__mdSeek;
  if(!S||S.id!==cur){
    S=window.__mdSeek={id:cur,seen:{},n:0,run:0,top:0,had:-1,still:0,done:''};
    // The page may stand further down already: look from the top.
    if(!hit&&root.scrollTop>0){window.scrollTo(0,0);return '0';}
  }
  if(S.done)return S.done;
  if(hit){
    try{hit.a.scrollIntoView({block:'center'});}catch(_){}
    window.__mdPos={id:cur,top:root.scrollTop};
    return S.done='found';
  }
  for(const x of items){
    if(S.seen[x.i.id])continue;
    S.seen[x.i.id]=1;S.n++;
    // Bookmarks / Likes have no time order: only the post itself counts there.
    if(!owner||x.i.h.toLowerCase()!==owner||pinned(x.a))continue;
    // One old post proves nothing: X shows the start of a thread above its newest reply.
    if(older(x.i.id,cur)){
      if(!S.run)S.top=root.scrollTop+x.a.getBoundingClientRect().top;
      S.run++;
    }else S.run=0;
  }
  const stop=()=>{window.scrollTo(0,Math.max(0,S.top-innerHeight/3));return S.done='passed';};
  if(S.run>=4)return stop();
  const last=items[items.length-1];
  S.still=S.n===S.had?S.still+1:0;S.had=S.n;
  if(S.still>=6){
    // X could not load more (e.g. the network was away): its own button asks again.
    const outside=q=>Array.from(document.querySelectorAll(q)).filter(e=>!e.closest('article'));
    const retry=outside('button,[role="button"]').find(b=>
      /^(重試|重试|再試一次|再试一次|Retry|Try again)$/i.test((b.textContent||'').trim()));
    if(retry&&S.still%12===6)retry.click();
    const loading=!!outside('[role="progressbar"]').length;
    if(S.still>=(S.n&&!loading?40:100)){
      if(!retry)return S.run?stop():(S.done='end');
      S.still=0;
    }
  }
  if(last)try{last.a.scrollIntoView({block:'start'});}catch(_){}
  // X loads more when the end of the list comes near: a small nudge if it does not.
  if(S.still%6===5)window.scrollBy(0,-innerHeight/2);
  return ''+S.n;
})()
""".trimIndent().replace("__ID__", postId).replace("__OWNER__", handle)
    .replace("__PATH__", path)
    .replace("__QUIET__", quiet.toString())
    .replace("__INFO__", X_POST_INFO_JS).replace("__PINNED__", X_POST_PINNED_JS)

/** After a search that found nothing: the list back to where the current post is. */
internal const val X_LIST_RETURN_JS =
    "(function(){var p=window.__mdPos;if(p)window.scrollTo(0,p.top);})()"

/** Runs in the (paused, still loaded) list tab: the previous/next VIDEO post around __ID__. */
/** [peek]: only look at what is loaded, without moving the list. [skip]: posts known to have no video. */
internal fun xListNeighborScript(
    currentId: String, dir: Int, first: Boolean, skip: List<String> = emptyList(), peek: Boolean = false
): String = """
(() => {
  const cur='__ID__',dir=__DIR__,peek=__PEEK__,skip=new Set([__SKIP__]);
  const hasVid=a=>!!a.querySelector('video,[data-testid="videoPlayer"],[data-testid="videoComponent"],'+
    '[data-testid="playButton"],button[aria-label*="查看媒體"],button[aria-label*="View media" i]');
  const info=__INFO__;
  const pinned=__PINNED__;
  // There may be many posts without a video in between, and X removes posts that are far off
  // screen (the current one too), so remember what was already looked at while loading further.
  // [owner]: an author's page, only this author's own videos (no reposts, ads, pictures or
  // quoted clips); '' for Bookmarks / Likes.
  const step=owner=>{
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
    const mine=x=>x.i.h.toLowerCase()===owner&&!pinned(x.a);
    const root=document.scrollingElement||document.documentElement;
    // Where the current post is: a search that finds nothing goes back there.
    const known=window.__mdPos&&window.__mdPos.id===cur?window.__mdPos:null;
    if(!peek&&at>=0&&(__FIRST__||!known))window.__mdPos={id:cur,top:root.scrollTop};
    if(!owner&&at<0&&(peek||!Object.keys(W.seen).length)){
      // The list has no time order: without the current post, first return to its place.
      if(peek||!known||!__FIRST__)return 'lost';
      window.scrollTo(0,known.top);
      return 'more';
    }
    let todo;
    if(at>=0){
      todo=dir>0?items.slice(at+1):items.slice(0,at).reverse();
      (dir>0?items.slice(0,at+1):items.slice(at)).forEach(x=>{W.seen[x.i.id]=1;});
    }else{
      todo=dir>0?items:items.slice().reverse();
      // The current post was never on the page: an author's posts are in time order. For the
      // whole search, and not above a newer post: X shows the old start of a thread there.
      if(!Object.keys(W.seen).length)W.byTime=true;
      if(W.byTime){
        if(dir>0)for(let k=items.length-1;k>=0;k--)
          if(mine(items[k])&&older(cur,items[k].i.id)){todo=items.slice(k+1);break;}
        todo=todo.filter(x=>mine(x)&&(dir>0?older(x.i.id,cur):older(cur,x.i.id)));
      }
    }
    for(const x of todo){
      if(W.seen[x.i.id])continue;
      W.seen[x.i.id]=1;
      if(skip.has(x.i.id)||(owner?x.i.h.toLowerCase()!==owner||!ownVid(x.a):!hasVid(x.a)))continue;
      if(!peek){
        try{x.a.scrollIntoView({block:'center'});}catch(_){}
        window.__mdPos={id:x.i.id,top:root.scrollTop};
      }
      try{x.i.v=__CLIP__(x.a);}catch(_){}
      return JSON.stringify(x.i);
    }
    if(peek)return 'none';
    if(dir<0&&root.scrollTop<=0)return 'none';
    const edge=(items.length?items[dir>0?items.length-1:0].i.id:'')+'/'+Math.round(root.scrollTop);
    W.still=edge===W.edge?W.still+1:0;W.edge=edge;
    if(W.still>=(owner?5:8))return 'none';
    if(items.length){
      try{items[dir>0?items.length-1:0].a.scrollIntoView({block:dir>0?'end':'start'});}catch(_){}
    }
    window.scrollBy(0,dir*innerHeight*0.6);
    return 'more';
  };
  const own=(/^\/([A-Za-z0-9_]{1,15})(?:\/(?:media|with_replies|highlights))?\/?$/.exec(location.pathname)||[])[1];
  if(own&&!/^(?:home|explore|search|notifications|messages|i|settings)$/i.test(own))return step(own.toLowerCase());
  return step('');
})()
""".trimIndent().replace("__ID__", currentId).replace("__DIR__", dir.toString())
    .replace("__INFO__", X_POST_INFO_JS).replace("__PINNED__", X_POST_PINNED_JS)
    .replace("__CLIP__", X_CLIP_ID_JS).replace("__FIRST__", first.toString())
    .replace("__PEEK__", peek.toString())
    .replace("__SKIP__", skip.joinToString(",") { "'" + it + "'" })

/**
 * Remembers, for every page of X in this document, the post at the top of the screen and where
 * it stood. X measures its lists anew after going back, so a scroll offset alone led to other
 * posts. `restore(path, y)` brings that post back; a finger on the page ends it. Idempotent.
 */
internal val X_ANCHOR_SCRIPT = """
(() => {
  if(window.__mdAnchor)return;
  const info=__INFO__;
  const A=window.__mdAnchor={at:{},hold:0,run:0,timer:0,busy:false,shown:{},page:'',left:null};
  const root=()=>document.scrollingElement||document.documentElement;
  const clean=p=>p.replace(/(.)\/$/,'$1');
  const path=()=>clean(location.pathname);
  const posts=()=>Array.from(document.querySelectorAll('article'))
    .map(a=>({r:a.getBoundingClientRect(),i:info(a)})).filter(p=>p.i);
  const note=()=>{
    if(performance.now()<A.hold||/\/status\//.test(location.pathname))return;
    const all=posts(),page=A.page=path();
    // Posts seen on this page, the latest 400.
    const seen=A.shown[page]||(A.shown[page]=new Set());
    all.forEach(p=>{seen.delete(p.i.id);seen.add(p.i.id);});
    for(const i of seen){if(seen.size<=400)break;seen.delete(i);}
    const x=all.filter(p=>p.r.bottom>120&&p.r.top<innerHeight).sort((p,q)=>p.r.top-q.r.top)[0];
    if(x)A.at[page]={id:x.i.id,top:Math.round(x.r.top),y:Math.round(root().scrollTop)};
  };
  const later=()=>{if(!A.timer)A.timer=setTimeout(()=>{A.timer=0;note();},250);};
  addEventListener('scroll',later,{capture:true,passive:true});
  // The page left behind: noted before X takes it away. A finger also ends putting it back.
  addEventListener('touchstart',()=>{A.run++;A.busy=false;if(performance.now()<A.hold)A.hold=0;else note();},{capture:true,passive:true});
  // What tells the page being left from the wanted one: its posts, and whose they are.
  const leaving=to=>{
    const known=A.shown[to]||new Set(),ids=new Set(posts().map(p=>p.i.id));
    let author='';
    if(A.page!==to){
      (A.shown[A.page]||[]).forEach(i=>ids.add(i));
      const h=A.page.split('/')[1]||'';
      if(!/^(home|i|explore|search|notifications|messages)$/.test(h)&&h.toLowerCase()!==to.split('/')[1].toLowerCase())
        author=h.toLowerCase();
    }
    known.forEach(i=>ids.delete(i));
    return all=>all.filter(p=>ids.has(p.i.id)||(author&&p.i.h.toLowerCase()===author)).length*2>all.length;
  };
  // Going back: nothing is noted until the place is found again.
  addEventListener('popstate',()=>{A.hold=performance.now()+4500;A.left=leaving(path());},{capture:true});
  A.restore=(p,fallback)=>{
    const to=clean(p),want=A.at[to];
    if(!want||path()!==to)return 'none';
    const mine=++A.run,begun=performance.now(),left=A.left||leaving(to);
    A.left=null;A.busy=true;
    A.hold=begun+17000;
    const steps=[0,2,-2,4,-4,6,-6,8,-8];
    let from=0,step=0,missing=0,found=false;
    const base=want.y||fallback;
    const tick=()=>{
      if(mine!==A.run)return;
      const now=performance.now(),all=posts();
      // X may take seconds to draw the list again: do not search in the page that was left.
      if(!from&&all.length&&!left(all))from=now;
      const t=from?now-from:0;
      if(path()!==to||t>3600||(!from&&now-begun>12000)){A.hold=0;A.busy=false;note();return;}
      if(!from){setTimeout(tick,90);return;}
      const hit=all.find(x=>x.i.id===want.id);
      if(hit){
        found=true;missing=0;
        const d=hit.r.top-want.top;
        if(Math.abs(d)>8)window.scrollBy(0,d);
      }else if(all.length&&t>400&&++missing>=2&&step<=steps.length){
        // Not where X (or the offset) says: look around, then stay at the old offset.
        missing=0;
        if(!found||step)window.scrollTo(0,Math.max(0,base+(steps[step]||0)*innerHeight));
        step++;
      }
      setTimeout(tick,found?120:90);
    };
    tick();
    return 'anchor';
  };
  note();
})()
""".trimIndent().replace("__INFO__", X_POST_INFO_JS)
