package com.jimmy.mydownload

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Read-only discovery of video elements on the currently visible web page.
 * No DOM changes, cookie extraction, DRM bypass, or protected X API requests.
 */
data class VisibleVideo(
    val url: String,
    val right: Float,
    val top: Float,
    val mediaId: String = "",
    val postText: String = "",
    val postUrl: String = "",
    /** False when [mediaId] is only a guess from the segments being downloaded. */
    val mediaIdSure: Boolean = false
)
data class VisibleVideos(
    val viewportWidth: Float = 1f,
    val videos: List<VisibleVideo> = emptyList(),
    val pageText: String = "",
    val pagePostUrl: String = ""
)

object BrowserVideoDiscovery {
    fun isXPage(url: String): Boolean = runCatching {
        val host = URI(url).host.orEmpty().lowercase()
        host == "x.com" || host == "www.x.com" ||
            host == "twitter.com" || host == "www.twitter.com"
    }.getOrDefault(false)

    /** Only complete, directly addressable HTTPS video playlists/files are downloaded.
     * blob:, .m4s fragments, and encrypted streams are not direct download URLs.
     */
    fun kind(url: String): String? = runCatching {
        val uri = URI(url)
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() ||
            uri.userInfo != null) return@runCatching null
        when {
            uri.path.orEmpty().lowercase().endsWith(".mp4") -> "mp4"
            uri.path.orEmpty().lowercase().endsWith(".m3u8") -> "hls"
            else -> null
        }
    }.getOrNull()

    fun decode(raw: String): VisibleVideos = runCatching {
        // evaluateJavascript returns a JSON-escaped *string*.
        val text = JSONArray("[" + raw + "]").getString(0)
        val json = JSONObject(text)
        val width = json.optDouble("width", 0.0).toFloat()
        if (width <= 0f) return@runCatching VisibleVideos()
        val array = json.optJSONArray("videos") ?: return@runCatching VisibleVideos(width)
        val pageText = json.optString("pageText")
        val pagePostUrl = json.optString("pagePostUrl")
        VisibleVideos(width, buildList {
            for (i in 0 until minOf(30, array.length())) {
                val item = array.optJSONObject(i) ?: continue
                val right = item.optDouble("right", -1.0).toFloat()
                val top = item.optDouble("top", -1.0).toFloat()
                if (right < 0 || top < 0 || !right.isFinite() || !top.isFinite()) continue
                add(VisibleVideo(
                    item.optString("src"), right, top,
                    item.optString("mediaId").takeIf { it.matches(Regex("""\d{6,22}""")) }.orEmpty(),
                    item.optString("postText"), item.optString("postUrl"),
                    item.optBoolean("mediaIdSure")
                ))
            }
        }, pageText, pagePostUrl)
    }.getOrDefault(VisibleVideos())

    fun decodeResourceList(raw: String): List<String> = runCatching {
        val data = JSONArray(JSONArray("[" + raw + "]").getString(0))
        buildList {
            for (i in 0 until minOf(30, data.length())) {
                val address = data.optString(i)
                if (kind(address) != null && address !in this) add(address)
            }
        }
    }.getOrDefault(emptyList())

    // Media players may use blob: URLs for <video>. These entries only expose
    // already-loaded network media resources, without making new API calls.
    /**
     * Scans the LIVE active player at download-click time. Unlike SCAN_SCRIPT,
     * which lists every visible/preloaded video, this returns one active clip
     * with caption and post identity from its own card. Never reuse stale
     * scan results from a previous swipe.
     */
    val ACTIVE_VIDEO_SCAN_SCRIPT = """
(() => {
  const result = {width:innerWidth, videos:[], pageText:'', pagePostUrl:''};
  // The browser keeps only 250 resource-timing entries and then silently stops recording,
  // so after a few clips "the latest segments" were really old ones (a previously
  // downloaded clip). Make room, and start over whenever the buffer fills up.
  try{
    if(!window.__mdRtGuard){
      window.__mdRtGuard=true;
      performance.setResourceTimingBufferSize(5000);
      performance.addEventListener('resourcetimingbufferfull',()=>{
        try{performance.clearResourceTimings();}catch(_){}
      });
    }
  }catch(_){}
  const within = rect => rect.width >= 100 && rect.height >= 70 &&
    rect.left < innerWidth && rect.right > 0 &&
    rect.top < innerHeight && rect.bottom > 0;
  const visibleArea = rect =>
    Math.max(0,Math.min(innerWidth,rect.right)-Math.max(0,rect.left)) *
    Math.max(0,Math.min(innerHeight,rect.bottom)-Math.max(0,rect.top));
  const entries = [...document.querySelectorAll('video')].map(video => {
    const rect = video.getBoundingClientRect();
    const area = visibleArea(rect);
    const centerY = (rect.top+rect.bottom)/2;
    const centerX = (rect.left+rect.right)/2;
    const distance = Math.abs(centerY-innerHeight/2)/Math.max(innerHeight,1) +
      Math.abs(centerX-innerWidth/2)/Math.max(innerWidth,1);
    const playing = !video.paused && !video.ended && video.readyState >= 1;
    return {video,rect,area,distance,playing};
  }).filter(entry => within(entry.rect) && entry.area>10000);
  if (!entries.length) return JSON.stringify(result);
  // Prefer the clip occupying the current screen. The previous video
  // can remain "playing" briefly after a swipe while only a thin strip of it
  // is visible at the edge, so playing-state alone is not authoritative.
  entries.sort((a,b) => b.area-a.area || a.distance-b.distance ||
    Number(b.playing)-Number(a.playing));
  const {video,rect} = entries[0];

  const currentStatus = /\/status\/(\d{6,22})/.exec(location.pathname)?.[1] || '';
  const statusLinks = container => container
    ? [...container.querySelectorAll('a[href*="/status/"]')].map(a=>a.href)
       .filter(url => /\/status\/\d{6,22}/.test(url)) : [];

  // Read the active video's own post, independently from whether X has
  // hidden its caption visually. CSS display:none clears innerText, but
  // textContent still holds the original post content.
  const article = video.closest('article');
  const getText = node => {
    const candidate = node?.querySelector(
      '[data-testid="tweetText"],[data-testid="media-caption"],' +
      '[data-testid="video-caption"],[data-testid="videoDescription"]'
    );
    return (candidate?.innerText?.trim() ||
      candidate?.textContent?.trim() || '').slice(0,1200);
  };
  const ownLink = article?.querySelector('time')?.
    closest('a[href*="/status/"]')?.href || '';
  let text = getText(article);
  let url = ownLink || statusLinks(article)[0] || '';

  // A swipe can leave the old video and its caption mounted in X's DOM.
  // Never walk into the feed or a carousel containing multiple posts/videos.
  if (!text || !url) {
    let node=video.parentElement;
    for (let depth=0;node && depth<12;node=node.parentElement,depth++) {
      if (node===document.body || node===document.documentElement ||
          node.id==='layers') break;
      if (node.querySelectorAll('article').length>1 ||
          node.querySelectorAll('video').length>1) break;
      const links=statusLinks(node);
      const matchingUrl=currentStatus ?
        links.find(link=>link.includes('/status/'+currentStatus)) : '';
      const candidateUrl=matchingUrl || (links.length===1?links[0]:'');
      const candidateText=getText(node);
      if (!text && candidateText) text=candidateText;
      if (!url && candidateUrl) url=candidateUrl;
      if (text && url) break;
    }
  }

  // An explicit post URL can locate a caption in a separate X viewer portal.
  // Only use it if the active video has no conflicting article/post identity.
  if (currentStatus) {
    const exact=[...document.querySelectorAll('article')].find(node =>
      statusLinks(node).some(link=>link.includes('/status/'+currentStatus)));
    if (exact && (!article || article===exact) &&
        (!url || url.includes('/status/'+currentStatus))) {
      text=getText(exact) || text;
    }
    if (!url) url=location.href;
  }

  // For a single-video modal, its own hidden caption is still readable.
  // Do not use "nearest visible tweet": that can belong to the previous clip.
  if (!text) {
    const viewer=video.closest('[data-testid^="immersive-tweet-ui-content-container"]') ||
      video.closest('#layers [role="dialog"]');
    if (viewer && viewer.querySelectorAll('video').length===1)
      text=getText(viewer);
  }

  const src=video.currentSrc || video.src ||
    video.querySelector('source')?.src || '';
  const thumb=video.poster ||
    article?.querySelector('img[src*="twimg.com"]')?.src || '';
  const idRegexThumb=/(?:ext_tw_video_thumb|amplify_video_thumb|tweet_video_thumb)\/(\d+)/;
  const idRegexMedia=/(?:ext_tw_video|amplify_video|tweet_video|tv_video)\/(\d+)/;
  // IDs grow with time and a clip is uploaded before its post: a newer ID is another clip.
  const possible=id=>!!id&&(!currentStatus||id.length<currentStatus.length||
    (id.length===currentStatus.length&&id<=currentStatus));
  const pick=m=>m&&possible(m[1])?m[1]:'';
  // X's newer /mediaviewer cards have no poster and a blob: source, so also look for
  // a thumbnail in the video's own card (img or CSS background), stopping before a
  // container that holds another video.
  const nearbyThumbId=()=>{
    let node=video.parentElement;
    for(let depth=0;node&&depth<10;node=node.parentElement,depth++){
      if(node===document.body||node===document.documentElement||node.id==='layers')break;
      if(node.querySelectorAll('video').length>1)break;
      for(const el of node.querySelectorAll('img[src*="_thumb/"],[style*="_thumb/"]')){
        // Only a cover lying on this video; the container may hold the next card's too.
        const q=el.getBoundingClientRect();
        if(Math.min(q.right,rect.right)-Math.max(q.left,rect.left)<20||
            Math.min(q.bottom,rect.bottom)-Math.max(q.top,rect.top)<20)continue;
        const text=(el.getAttribute('src')||'')+' '+(el.getAttribute('style')||'');
        const id=pick(idRegexThumb.exec(text));
        if(id)return id;
      }
    }
    return '';
  };
  // The clip X's own player component was given: climb from this video through the page's
  // component data (read only) until a level names exactly one clip.
  const componentId=()=>{
    try{
      let host=video,key='';
      for(let i=0;host&&i<8;i++,host=host.parentElement){
        if(host.querySelectorAll('video').length>1)return '';
        key=Object.keys(host).find(k=>k.startsWith('__reactFiber$'))||'';
        if(key)break;
      }
      if(!key)return '';
      let fiber=host[key],budget=3000;
      for(let level=0;fiber&&level<40&&budget>0;level++,fiber=fiber.return){
        const dom=fiber.stateNode;
        if(dom instanceof Element&&dom.querySelectorAll('video').length>1)return '';
        const ids=new Set(),seen=new Set();
        const scan=(value,depth)=>{
          if(budget--<=0||value==null)return;
          if(typeof value==='string'){
            if(value.length>600)return;
            const m=idRegexThumb.exec(value)||idRegexMedia.exec(value)||
              /^(?:7|13|16)_(\d{6,22})$/.exec(value);
            if(m)ids.add(m[1]);
            return;
          }
          if(typeof value!=='object'||depth>4||seen.has(value)||value instanceof Node||
              value.${'$'}${'$'}typeof)return;
          seen.add(value);
          for(const k of Object.keys(value)){
            if(k==='children')continue;
            let next;try{next=value[k];}catch(_){continue;}
            scan(next,depth+1);
          }
        };
        scan(fiber.memoizedProps,0);
        if(ids.size>1)return '';
        if(ids.size===1){const id=[...ids][0];return possible(id)?id:'';}
      }
    }catch(_){}
    return '';
  };
  // Last resort: the media ID the player is fetching segments for right now. The
  // playing clip keeps requesting segments; a preloaded neighbour only a few.
  const recentSegmentId=()=>{
    try{
      const all=performance.getEntriesByType('resource').filter(e=>
        /\/(?:ext_tw_video|amplify_video|tweet_video|tv_video)\/\d+\/.*\.(?:m4s|ts|mp4|aac)/
          .test(e.name));
      // Segments fetched in the last 10 seconds first; only if there are none (paused
      // clip) fall back to the last few entries.
      const nowMs=performance.now();
      const fresh=all.filter(e=>nowMs-e.startTime<10000);
      const list=(fresh.length?fresh:all).slice(-12);
      const counts={};
      for(const e of list){
        const m=idRegexMedia.exec(e.name);
        if(m&&possible(m[1]))counts[m[1]]=(counts[m[1]]||0)+1;
      }
      let best='',n=0;
      for(const k in counts)if(counts[k]>n){best=k;n=counts[k];}
      return best;
    }catch(_){return '';}
  };
  // X's /mediaviewer cards are not <article>s and their caption has no test id. Take the
  // caption from the active card's own text: the ancestor that holds this video and its
  // like button (but no other video), ignoring buttons, our bar, the author's name/handle
  // links and counters. textContent is read, so our own visibility:hidden does not matter.
  const mediaviewerText=()=>{
    try{
      const m=/^\/([^\/?#]+)\/status\/\d+\/mediaviewer\/?$/i.exec(location.pathname);
      if(!m)return '';
      const handle=m[1].toLowerCase();
      let card=null,node=video.parentElement;
      for(let depth=0;node&&depth<16;node=node.parentElement,depth++){
        if(node===document.body||node===document.documentElement||node.id==='layers')break;
        if(node.querySelectorAll('video').length>1)break;
        if(node.querySelector('[aria-label*="喜歡"],[aria-label*="Like" i]'))card=node;
      }
      if(!card)return '';
      const junk=/^(?:取消|Cancel|確定|關閉|Close|追蹤|關注|跟隨|正在追蹤|正在關注|正在跟隨|Follow|Following|顯示更多|显示更多|Show more|…|\.\.\.|·|翻譯自.*|翻译自.*|Translated from.*|顯示原文|显示原文|Show original|\d{1,2}:\d{2}|-?\d{1,2}:\d{2}:\d{2}|[\d,.]+[KkMm萬万]?|\d+x)$/;
      // The author row: avatar with the display name beside it (not always a link), then
      // the handle. Collect the name's spellings and the avatar's box to leave them out.
      const isAuthor=a=>(a.getAttribute('href')||'').split(/[?#]/)[0].toLowerCase().replace(/\/$/,'')==='/'+handle;
      const squash=v=>(v||'').replace(/\s+/g,' ').trim();
      const names=new Set();
      let avatar=null;
      for(const a of document.querySelectorAll('a[href]')){
        if(!isAuthor(a))continue;
        const name=squash(a.textContent);
        if(name&&name.length<=60&&name[0]!=='@')names.add(name);
        if(!card.contains(a))continue;
        const q=a.getBoundingClientRect();
        if(!avatar&&q.width>=20&&q.width<=110&&Math.abs(q.width-q.height)<=10)avatar=q;
      }
      if(!avatar){
        const img=card.querySelector('img[src*="profile_images/"]');
        const q=img&&img.getBoundingClientRect();
        if(q&&q.width>=20&&q.width<=110)avatar=q;
      }
      const besideAvatar=t=>{
        if(!avatar)return false;
        const range=document.createRange();range.selectNodeContents(t);
        const q=range.getClientRects()[0];
        if(!q||!q.width)return false;
        const y=(q.top+q.bottom)/2;
        return q.left>=avatar.right-4&&y>=avatar.top-4&&y<=(avatar.top+avatar.bottom)/2+4;
      };
      let handleSeen=false;
      const out=[];
      const walker=document.createTreeWalker(card,NodeFilter.SHOW_TEXT);
      let t;
      while((t=walker.nextNode())){
        const v=(t.nodeValue||'').replace(/\s+/g,' ').trim();
        if(!v)continue;
        const el=t.parentElement;
        if(!el||el.closest('script,style,noscript,button,[role="button"],#mydownload-optional-x-progress'))continue;
        const link=el.closest('a[href]');
        if(link){
          const h=(link.getAttribute('href')||'').split(/[?#]/)[0].toLowerCase();
          if(h==='/'+handle){
            // Everything before the author's handle is the author row, not the caption.
            if(!handleSeen&&v.toLowerCase()==='@'+handle){handleSeen=true;out.length=0;}
            continue;
          }
        }
        if(!handleSeen&&v.toLowerCase()==='@'+handle){handleSeen=true;out.length=0;continue;}
        if(!link&&!handleSeen&&/^@\w{1,15}$/.test(v)){ if(out.length)out.pop(); continue; }
        if(junk.test(v)||names.has(v)||besideAvatar(t))continue;
        out.push(v);
      }
      return out.join(' ').slice(0,1200);
    }catch(_){return '';}
  };
  if(!text)text=mediaviewerText();
  const sureId=pick(idRegexThumb.exec(video.poster||'')) || pick(idRegexMedia.exec(src)) ||
    componentId() || nearbyThumbId() || pick(idRegexThumb.exec(thumb));
  const mediaId=sureId || recentSegmentId();
  result.pageText=text.slice(0,1200);
  result.pagePostUrl=url || (currentStatus?location.href:'');
  result.videos.push({
    // The visible active video may be partially clipped by a carousel edge.
    // Keep coordinates valid for the Android decoder without changing the DOM.
    src,right:Math.max(0,rect.right),top:Math.max(0,rect.top),mediaId,mediaIdSure:!!sureId,
    postText:result.pageText,postUrl:result.pagePostUrl
  });
  return JSON.stringify(result);
})()
""".trimIndent()

    val RESOURCE_SCAN_SCRIPT = """
(() => JSON.stringify(performance.getEntriesByType('resource')
  .map(entry => entry.name)
  .filter(url => /^https:\/\//.test(url) && /\.(?:mp4|m3u8)(?:[?#]|$)/i.test(url))
  .slice(-30)))()
""".trimIndent()

    val SCAN_SCRIPT = """
(() => {
  const isStatus = /\/status\/(\d{6,22})/.exec(location.pathname);
  const posts = [...document.querySelectorAll('article')];
  const matchingPost = isStatus
    ? posts.find(article => [...article.querySelectorAll('a[href*="/status/"]')]
        .some(link => link.getAttribute('href')?.includes('/status/' + isStatus[1])))
    : null;
  // Never borrow the first feed article when the current post is not found.
  const detailPost = matchingPost;
  const dataFor = (article) => {
    if (!article) return {text:'', url:''};
    const candidate = article.querySelector(
      '[data-testid="tweetText"],[data-testid="media-caption"],' +
      '[data-testid="video-caption"],[data-testid="videoDescription"]'
    );
    const text = candidate?.innerText?.trim() ||
      candidate?.textContent?.trim() || '';
    const link = article.querySelector('time')?.closest('a[href*="/status/"]') ||
      article.querySelector('a[href*="/status/"]');
    return {text: text.slice(0, 1000), url: link?.href || ''};
  };
  const detail = dataFor(detailPost);
  const found = {
    width: innerWidth, pageText: detail.text,
    pagePostUrl: detail.url || (isStatus ? location.href : ''),
    videos: []
  };
  for (const video of document.querySelectorAll('video')) {
    const rect = video.getBoundingClientRect();
    if (rect.width < 80 || rect.height < 65) continue;
    if (rect.right <= 0 || rect.left >= innerWidth ||
        rect.bottom <= 0 || rect.top >= innerHeight) continue;
    const raw = video.currentSrc || video.src ||
      video.querySelector('source')?.src || '';
    // Only pair a detached player with the route post when it is the sole clip.
    const article = video.closest('article') ||
      (detailPost && document.querySelectorAll('video').length===1 ? detailPost : null);
    const post = dataFor(article);
    const thumb = video.poster ||
      (article && [...article.querySelectorAll('img[src*="twimg.com"]')]
        .map(img => img.src)
        .find(src => /(?:ext_tw_video_thumb|amplify_video_thumb|tweet_video_thumb)\/\d+/.test(src))) || '';
    const mediaId = ((/(?:ext_tw_video_thumb|amplify_video_thumb|tweet_video_thumb)\/(\d+)/.exec(thumb)) || [,''])[1];
    found.videos.push({
      src: raw, right: rect.right, top: rect.top, mediaId,
      postText: post.text, postUrl: post.url || (isStatus ? location.href : '')
    });
    if (found.videos.length >= 30) break;
  }
  return JSON.stringify(found);
})()
""".trimIndent()
}
