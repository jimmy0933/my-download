package com.jimmy.mydownload

// JavaScript for X pages: what is shown (buttons, texts, font size).

internal val X_DISPLAY_SCRIPT = """
(() => {
  // Only restyle X/Twitter. No network hooks or changes to post/media handlers.
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return;
  const flags = [__FLAGS__];
  const selectors = [
    '[data-testid="SideNav_NewTweet_Button"]',
    '[data-testid="FloatingActionButton"]',
    '[data-testid="FloatingActionButtonContainer"]',
    '[data-testid="FloatingActionButtons_Tweet_Button"]',
    'a[href="/compose/post"]', 'a[href^="/compose/post?"]',
    'a[href="/compose/tweet"]', 'a[href^="/compose/tweet?"]'
  ];
  // X-only app: X's own bottom navigation bar and the floating compose button
  // are always hidden (the app toolbar replaces them).
  selectors.push(
    'a[href^="/compose"]', '[data-testid*="NewTweet" i]',
    '[data-testid*="FloatingAction" i]',
    '[aria-label="發佈"]:is(a,button,[role="link"],[role="button"])',
    '[aria-label="Post" i]:is(a[href^="/compose"],button[data-testid*="Tweet" i])',
    '[data-testid="BottomBar"]', '[data-testid="BottomNav"]',
    'nav:has([data-testid^="AppTabBar_"])',
    'nav:has(a[href="/home"]):has(a[href^="/notifications"])',
    '[role="navigation"]:has(a[href="/home"]):has(a[href^="/notifications"])',
    'nav[aria-label="Bottom navigation" i]'
  );
  // X's /mediaviewer action buttons carry only an aria-label (no data-testid), so
  // the testid rules above/below never hid them there. Same switches, by label.
  const mv = 'html[data-mydownload-actions-route="1"] ';
  if (flags[0]) selectors.push(
    mv + ':is(button,[role="button"],a)[aria-label*="回覆"]',
    mv + ':is(button,[role="button"],a)[aria-label*="Repl" i]');
  if (flags[1]) selectors.push(
    mv + ':is(button,[role="button"],a)[aria-label*="轉貼"]',
    mv + ':is(button,[role="button"],a)[aria-label*="轉發"]',
    mv + ':is(button,[role="button"],a)[aria-label*="轉推"]',
    mv + ':is(button,[role="button"],a)[aria-label*="Repost" i]',
    mv + ':is(button,[role="button"],a)[aria-label*="Retweet" i]');
  if (flags[3] || flags[17]) selectors.push(
    mv + ':is(button,[role="button"],a)[aria-label*="分享"]',
    mv + ':is(button,[role="button"],a)[aria-label*="Share" i]');
  if (flags[2] || flags[16]) selectors.push(
    mv + ':is(button,[role="button"],a)[aria-label*="觀看"]',
    mv + ':is(button,[role="button"],a)[aria-label*="View" i]');
  // X's newer mobile web dropped data-testid on the feed's action buttons too (only an
  // aria-label like "12 回覆。回覆" is left), so the same switches also match by label.
  // Never the composer's own "回覆/Reply" submit button, never Like / Bookmark.
  const act = ':is(button,[role="button"],a):not([data-testid^="tweetButton"])' +
    ':not([aria-label*="喜歡"]):not([aria-label*="Like" i]):not([aria-label*="書籤"])' +
    ':not([aria-label*="Bookmark" i])';
  if (flags[0]) selectors.push(
    act + '[aria-label*="回覆"]:not([aria-label="回覆"][type="submit"])',
    act + '[aria-label*="Repl" i]');
  if (flags[1]) selectors.push(
    act + '[aria-label*="轉貼"]', act + '[aria-label*="轉發"]', act + '[aria-label*="轉推"]',
    act + '[aria-label*="Repost" i]', act + '[aria-label*="Retweet" i]');
  if (flags[2]) selectors.push(
    act + '[aria-label*="次觀看"]', act + '[aria-label*="觀看次數"]',
    act + '[aria-label*="查看貼文分析"]', act + '[aria-label*="post analytics" i]',
    act + '[aria-label*=" views" i]', 'a[href*="/status/"][href$="/analytics"]');
  if (flags[3]) selectors.push(
    act + '[aria-label="分享貼文"]', act + '[aria-label="分享"]',
    act + '[aria-label="Share post" i]', act + '[aria-label="Share" i]');
  // Diagnostic (once per page): what the first feed post's action buttons look like.
  if (!/\/status\//.test(location.pathname) && window.__mydownloadActDump !== location.pathname) {
    const art = document.querySelector('article');
    if (art) {
      window.__mydownloadActDump = location.pathname;
      const out = [];
      art.querySelectorAll('button,[role="button"],a[href$="/analytics"]').forEach(el => {
        const r = el.getBoundingClientRect();
        if (r.width < 2 || out.length >= 10) return;
        out.push((el.getAttribute('data-testid') || '-') + ':' +
          (el.getAttribute('aria-label') || '').slice(0, 24) + ':' + getComputedStyle(el).display);
      });
      console.log('[MDVIT] 貼文按鈕 ' + location.pathname + ' ' + out.join(' | '));
    }
  }
  if (flags[0]) selectors.push('[data-testid="reply"]');
  if (flags[1]) selectors.push('[data-testid="retweet"]', '[data-testid="unretweet"]');
  if (flags[2]) selectors.push(
    '[data-testid="tweet"] [data-testid="impressions"]',
    '[data-testid="tweet"] [data-testid="analyticsButton"]',
    '[data-testid="tweet"] [data-testid="analytics"]',
    '[data-testid="tweet"] [data-testid="viewCount"]',
    // Never hide an analytics parent. On X mobile that parent may also
    // contain Like and Bookmark in the same compact action group.
    '[data-testid="tweet"] a[href$="/analytics"]'
  );
  if (flags[3]) selectors.push(
    '[data-testid="share"]:not(:has([data-testid="like"],' +
    '[data-testid="unlike"],[data-testid*="bookmark" i]))'
  );
  if (flags[4]) selectors.push(
    // A generic BottomBar can also be X's immersive video action toolbar.
    // Only hide actual HOME/notifications navigation, never Like/Bookmark.
    '#layers nav:has(a[href="/home"]):has(a[href^="/notifications"])',
    '[data-testid="BottomBar"]:has(a[href="/home"],' +
      'a[data-testid="AppTabBar_Home_Link"])',
    'nav[aria-label="Bottom navigation"]:has(a[href="/home"])'
  );
  // Limit caption/title filtering to a media viewer dialog, never the feed.
  // CSS survives React's in-place gallery swipes without rebuilding the WebView.
  const mediaDialog = '#layers [role="dialog"]:has([data-testid="swipe-to-dismiss"],[data-testid="tweetPhoto"],[data-testid="videoPlayer"],video)';
  if (flags[5]) selectors.push(
    mediaDialog + ' [data-testid="tweetText"]'
  );
  if (flags[6]) selectors.push(
    mediaDialog + ' h1',
    mediaDialog + ' h2',
    mediaDialog + ' [role="heading"]'
  );
  // Mobile X uses AppTabBar anchors. Restrict these selectors to mobile
  // navigation containers so post links and the desktop side menu remain.
  const mobileBar = ':is([data-testid="BottomBar"],[data-testid="BottomNav"],' +
    '[data-testid="AppTabBar"],nav[aria-label="Bottom navigation"],' +
    'nav[aria-label="Bottom Navigation"],nav:has([data-testid^="AppTabBar_"]))';
  const mobileButtons = [];
  const hideInMobileBar = (enabled, matches) => {
    if (enabled) matches.forEach(match => mobileButtons.push(mobileBar + ' ' + match));
  };
  hideInMobileBar(flags[7], [
    'a[data-testid="AppTabBar_Home_Link"]', 'a[href="/home"]'
  ]);
  hideInMobileBar(flags[8], [
    'a[data-testid="AppTabBar_Explore_Link"]', 'a[href="/explore"]', 'a[href^="/search"]'
  ]);
  hideInMobileBar(flags[9], [
    'a[data-testid="AppTabBar_Grok_Link"]', 'a[href^="/i/grok"]', 'a[href^="/grok"]'
  ]);
  hideInMobileBar(flags[10], [
    'a[data-testid="AppTabBar_DirectMessage_Link"]',
    'a[data-testid="AppTabBar_Chat_Link"]',
    'a[href^="/messages"]', 'a[href^="/i/chat"]', 'a[href^="/i/dm"]'
  ]);
  hideInMobileBar(flags[11], [
    'a[data-testid="AppTabBar_Notifications_Link"]', 'a[href^="/notifications"]'
  ]);
  hideInMobileBar(flags[12], [
    '[data-testid="share"]', 'button[aria-label="Share"]',
    'button[aria-label="分享"]'
  ]);
  // Photo/video viewer share controls can appear outside AppTabBar.
  if (flags[12]) selectors.push(
    '#layers [role="dialog"]:has([data-testid="tweetPhoto"],video) ' +
    '[data-testid="share"]:not(:has([data-testid="like"],' +
    '[data-testid="unlike"],[data-testid*="bookmark" i]))'
  );
  // X's portrait / immersive video viewer often has neither a dialog nor
  // a native role=slider seekbar. Scope CSS to the active media viewer, rather
  // than requiring both markers (the old rule failed on these layouts).
  const videoNodes = Array.from(document.querySelectorAll('video'));
  const visibleVideos = videoNodes.filter(node => {
    const r = node.getBoundingClientRect();
    return r.width >= 120 && r.height >= 90 &&
      r.right > 0 && r.left < innerWidth &&
      r.bottom > 0 && r.top < innerHeight;
  });
  const immersiveRoot = document.querySelector(
    '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"]'
  );
  const modalRoot = document.querySelector(
    '#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])'
  );
  const mediaRoute = /\/status\/\d+\/(?:(?:photo|video)\/\d+|mediaviewer)\/?$/i.test(location.pathname) ||
    /^\/i\/status\/\d+\/?$/.test(location.pathname);
  const seekbarVisible = Array.from(document.querySelectorAll(
    '[role="slider"],input[type="range"],[data-testid="videoPlayer"] [aria-valuenow]'
  )).some(node => {
    const rect = node.getBoundingClientRect();
    const css = getComputedStyle(node);
    return rect.width >= 80 && rect.height > 0 && rect.bottom > 0 &&
      rect.top < innerHeight && css.display !== 'none' &&
      css.visibility !== 'hidden';
  });
  const playingViewer = visibleVideos.length > 0 && !!(
    immersiveRoot || modalRoot ||
    (mediaRoute && seekbarVisible) ||
    (window.__mydownloadVideoFullscreen?.enabled && seekbarVisible)
  );
  document.documentElement.dataset.mydownloadXSeek =
    playingViewer ? '1' : '0';

  const scopeAttr = 'data-mydownload-video-details-root';
  document.querySelectorAll('[' + scopeAttr + '="1"]').forEach(el =>
    el.removeAttribute(scopeAttr));
  const markScope = el => {
    if (el && el.nodeType === 1) el.setAttribute(scopeAttr,'1');
  };
  if (playingViewer) {
    markScope(immersiveRoot);
    markScope(modalRoot);
    if (!immersiveRoot && !modalRoot) {
      // For X's full-page media route, find the smallest parent containing
      // both the visible player and its post details.
      const activeVideo = visibleVideos.sort((a,b) => {
        const ar=a.getBoundingClientRect(),br=b.getBoundingClientRect();
        return br.width*br.height-ar.width*ar.height;
      })[0];
      let container=activeVideo;
      for (let depth=0;container && depth<14;depth++) {
        if (container===document.body || container===document.documentElement)
          break;
        const caption=container.querySelector?.(
          '[data-testid="tweetText"],[data-testid="videoDescription"],' +
          '[data-testid^="immersive-tweet-ui-content-container"]'
        );
        if (caption) { markScope(container); break; }
        container=container.parentElement;
      }
      if (!document.querySelector('['+scopeAttr+'="1"]')) {
        markScope(activeVideo.closest('article[data-testid="tweet"]'));
      }
    }
  }

  // The full-screen / vertical X viewer uses its own bottom action strip.
  // Keep these two opt-in switches independent of the ordinary tweet controls.
  // Only the individual view-count and share actions are marked, never a
  // player/container node, video, seek bar, or gesture surface.
  const viewerViewAttribute = 'data-mydownload-hide-viewer-views';
  const viewerShareAttribute = 'data-mydownload-hide-viewer-share';
  const nextViewNodes = new Set();
  const nextShareNodes = new Set();
  const viewerActionScope = immersiveRoot || modalRoot;
  const viewerParent = viewerActionScope?.parentElement;
  const videoActionRoot = visibleVideos.length ?
    visibleVideos[0].closest('article[data-testid="tweet"]') : null;
  const actionIsInViewer = el => {
    if (viewerActionScope?.contains(el)) return true;
    if (viewerParent && viewerParent !== document.body &&
        viewerParent !== document.documentElement &&
        viewerParent.contains(el)) return true;
    if (modalRoot && el.closest('#layers')) return true;
    if (mediaRoute && videoActionRoot?.contains(el)) return true;
    // X sometimes renders its action strip in a separate portal. Its
    // fullscreen viewer must still be open and the control near the bottom.
    return !!(immersiveRoot && el.closest('#layers'));
  };
  // Like, Unlike and Bookmark must NEVER be hidden as a side effect of
  // hiding view counts or Share, even when X nests several actions together.
  const preservedActions =
    '[data-testid="like"],[data-testid="unlike"],' +
    '[data-testid*="bookmark" i],[aria-label*="bookmark" i],' +
    '[aria-label*="like" i],[aria-label*="unlike" i],' +
    '[aria-label*="收藏"],[aria-label*="書籤"],' +
    '[aria-label*="喜歡"],[aria-label*="讚"]';
  const markViewerAction = (candidate, attribute, next) => {
    const el = candidate.closest('button,[role="button"],a[href]') || candidate;
    if (el.closest('nav,[role="navigation"]') ||
        el.matches(preservedActions) || el.querySelector(preservedActions) ||
        el.querySelector('video') ||
        el.querySelector('[data-testid="videoPlayer"]')) return;
    const r = el.getBoundingClientRect();
    if (r.width < 12 || r.height < 10 ||
        r.width > Math.max(210,innerWidth*0.58) || r.height > 88 ||
        r.top < innerHeight*0.63 || r.bottom > innerHeight+12 ||
        r.left < -8 || r.right > innerWidth+12) return;
    if (!actionIsInViewer(el)) return;
    el.setAttribute(attribute,'1');
    next.add(el);
  };
  if (playingViewer && (flags[16] || flags[17])) {
    if (flags[16]) {
      document.querySelectorAll(
        '[data-testid="impressions"],[data-testid="analyticsButton"],' +
        '[data-testid="analytics"],[data-testid="viewCount"],' +
        'a[href$="/analytics"],a[href*="/analytics?"],' +
        '[aria-label*="views" i],[aria-label*="觀看次數"],' +
        '[aria-label*="次觀看"],[aria-label*="瀏覽次數"],' +
        '[title*="views" i]'
      ).forEach(el=>markViewerAction(el,viewerViewAttribute,nextViewNodes));
    }
    if (flags[17]) {
      document.querySelectorAll(
        '[data-testid="share"],[data-testid*="shareButton" i],' +
        'button[aria-label*="share" i],button[aria-label*="分享"],' +
        '[role="button"][aria-label*="share" i],' +
        '[role="button"][aria-label*="分享"],' +
        'svg[data-testid*="share" i]'
      ).forEach(el=>markViewerAction(el,viewerShareAttribute,nextShareNodes));
    }
  }
  for (const el of document.querySelectorAll(
    '['+viewerViewAttribute+'],['+viewerShareAttribute+']'
  )) {
    if (!nextViewNodes.has(el)) el.removeAttribute(viewerViewAttribute);
    if (!nextShareNodes.has(el)) el.removeAttribute(viewerShareAttribute);
  }

  const playbackScope = '['+scopeAttr+'="1"]';
  const detailSelectors = [
    '[data-testid="tweetText"]',
    '[data-testid="media-caption"]',
    '[data-testid="video-caption"]',
    '[data-testid="videoDescription"]',
    '[data-testid="videoTitle"]'
  ];
  const authorSelectors = [
    '[data-testid="User-Name"]',
    '[data-testid="UserName"]',
    '[data-testid="User-Names"]',
    '[data-testid^="UserAvatar-Container"]',
    '[data-testid="Tweet-User-Avatar"]'
  ];
  // The combined switch hides caption + author with a single action.
  // Independent switches below it still work when the combined switch is off.
  if (flags[13] || flags[15]) detailSelectors.forEach(sel =>
    selectors.push(playbackScope+' '+sel));
  if (flags[14] || flags[15]) authorSelectors.forEach(sel =>
    selectors.push(playbackScope+' '+sel));
  if (flags[13] || flags[15]) selectors.push(
    // X reuses [lang] and [dir=auto] in action groups too. Target only
    // non-interactive text leaves, never parent rows containing actions.
    playbackScope+' [data-testid^="immersive-tweet-ui-content-container"] ' +
      'span[lang]:not(:has(button,a,[role="button"],[role="group"]))',
    playbackScope+' [data-testid^="immersive-tweet-ui-content-container"] ' +
      'span[dir="auto"]:not(:has(button,a,[role="button"],[role="group"]))'
  );
  const id = 'mydownload-x-display';
  let style = document.getElementById(id);
  if (!style) {
    style = document.createElement('style');
    style.id = id;
    (document.head || document.documentElement).appendChild(style);
  }
  const css = selectors.join(',\n') + ' { display: none !important; }' +
    (mobileButtons.length ?
      '\n@media (max-width: 900px) { ' + mobileButtons.join(',\n') +
      ' { display: none !important; } }' : '') +
    '\n[data-mydownload-fab="1"] { display: none !important; }' +
    '\n['+viewerViewAttribute+'="1"],['+viewerShareAttribute+'="1"]' +
    ' { visibility: hidden !important; pointer-events: none !important; }';
  if (style.textContent !== css) style.textContent = css;

  // X's floating compose button has no stable selector. Find any small fixed
  // element near the bottom-right corner instead and mark it for the CSS above.
  // Skipped on video viewer routes, whose own controls may also be fixed.
  if (!/\/status\/\d+\/(?:mediaviewer|video\/\d+|photo\/\d+)\/?$/.test(location.pathname) &&
      !document.querySelector('[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"]')) {
    const fabNow = performance.now();
    const marked = document.querySelector('[data-mydownload-fab]');
    const fabLast = window.__mydownloadFabProbeAt;
    // Often while the page is still building up, rarely afterwards.
    if (!marked && (fabLast === undefined || fabNow - fabLast > (fabNow < 20000 ? 2000 : 15000))) {
      window.__mydownloadFabProbeAt = fabNow;
    } else {
      return;
    }
    const seen = new Set();
    for (let dx = 10; dx <= 110; dx += 25) {
      for (let dy = 30; dy <= 190; dy += 25) {
        const hit = document.elementFromPoint(innerWidth - dx, innerHeight - dy);
        if (!hit || hit.closest('article,header,nav,[role="navigation"]')) continue;
        // Outermost small ancestor around the hit: the button itself or its wrapper.
        let best = null;
        for (let el = hit; el && el !== document.body; el = el.parentElement) {
          const r = el.getBoundingClientRect();
          if (r.width > 100 || r.height > 100) break;
          if (r.width > 20 && r.height > 20 && r.right > innerWidth - 130 &&
              r.bottom > innerHeight - 210) best = el;
        }
        if (!best || seen.has(best)) continue;
        seen.add(best);
        const label = (best.getAttribute('aria-label') || '') +
          (best.getAttribute('href') || '') + (best.getAttribute('data-testid') || '');
        const interactive = best.matches('a,button,[role="button"],[role="link"]') ||
          !!best.querySelector('a,button,[role="button"],[role="link"]');
        if (interactive && !best.querySelector('video,input,textarea,img[src]') &&
            !/like|bookmark|喜歡|書籤|share|分享/i.test(label))
          best.setAttribute('data-mydownload-fab', '1');
      }
    }
  }
})()
""".trimIndent()

internal fun xDisplayScript(options: XDisplayOptions): String {
    // The bottom navigation, media-viewer text and below-progress-info switches were
    // removed from Settings (the app now always hides them), so stored values of those
    // old options must never take effect: they are passed as false.
    val flags = listOf(
        options.hideReply, options.hideRepost, options.hideViews,
        options.hideShare, false,
        false, false,
        false, false,
        false, false,
        false, false,
        false, false,
        false,
        options.hideViewerViews, options.hideViewerShare
    ).joinToString(",") { it.toString() }
    // Optional seekbar options are separate from the X cosmetic CSS.
    // Neither switch is enabled by default. No video DOM reparenting.
    return X_DISPLAY_SCRIPT.replace("__FLAGS__", flags) +
        ";\n" + xVideoProgressScript(options) +
        ";\n" + xVideoNativeActionsScript(options)
}

/**
 * Only show/hide the REAL X Like and Bookmark controls. Never create another
 * button or proxy a click: X must own all actions, colors and saved states.
 * Reapplies safe visibility to the active native controls after React swaps
 * video cards without changing X's carousel, footer or video DOM.
 */
internal val X_VIDEO_NATIVE_ACTION_VISIBILITY_SCRIPT = """
(() => {
  if(!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname))
    return 'not-x';
  const likeAttr='data-mydownload-native-like';
  const bookmarkAttr='data-mydownload-native-bookmark';
  const keepAttr='data-mydownload-native-actions-keep-visible';
  const keepDisplayAttr='data-mydownload-native-actions-keep-display';
  const styleId='mydownload-x-native-actions-css';
  const state=window.__mydownloadXNativeVisibility ||
    (window.__mydownloadXNativeVisibility={
      savedDisplays:new WeakMap(),orientation:null,rotatedAt:0,
      lastVerified:0,scheduled:false,observer:null,listenerInstalled:false,
      timerIds:[],refresh:null
    });
  state.showLike=__SHOW_LIKE__;
  state.showBookmark=__SHOW_BOOKMARK__;

  // Never create replacement buttons. Remove v244's ineffective proxies.
  const replica=window.__mydownloadXActionButtons;
  if(replica){
    replica.refresh=()=>{};
    replica.root?.remove();
    replica.root=null;
    for(const el of replica.marks||[])
      el?.removeAttribute?.('data-mydownload-x-action-native');
    replica.marks?.clear?.();
  }
  document.getElementById('mydownload-x-video-actions')?.remove();
  document.getElementById('mydownload-x-video-actions-css')?.remove();
  document.getElementById('mydownload-x-action-hint')?.remove();
  for(const el of document.querySelectorAll(
    '[data-mydownload-x-action-native]'))
    el.removeAttribute('data-mydownload-x-action-native');

  let sheet=document.getElementById(styleId);
  if(!sheet){
    sheet=document.createElement('style');
    sheet.id=styleId;
    (document.head||document.documentElement).appendChild(sheet);
  }
  // The earlier layout forced flex on every ancestor. After rotating X may
  // rebuild those rows as grid/contents, so a blanket flex rule breaks them.
  // Only a genuinely display:none parent receives the display override.
  const css='['+likeAttr+'="hide"],['+bookmarkAttr+'="hide"]{'+
    'display:none!important;pointer-events:none!important;}' +
    '['+likeAttr+'="show"],['+bookmarkAttr+'="show"]{'+
    'display:var(--mydownload-x-original-display,inline-flex)!important;'+
    'visibility:visible!important;opacity:1!important;'+
    'pointer-events:auto!important;}' +
    '['+keepAttr+'="1"]{visibility:visible!important;'+
    'opacity:1!important;pointer-events:auto!important;}' +
    '['+keepDisplayAttr+'="1"]{'+
    'display:var(--mydownload-x-original-display,flex)!important;}' +
    // /mediaviewer has no vss-scroll-view/immersive-viewer root, so the scan
    // below never finds it and X's idle fade (opacity:0 on the action row, as
    // with the seek bar) left Like/Bookmark invisible in portrait. Keep the
    // action row and the buttons themselves opaque on that route; ancestors
    // that contain the video are excluded so the player is untouched.
    // The diagnostic log showed X's /mediaviewer Like/Bookmark buttons carry only an
    // aria-label (no data-testid), and the layer that fades them out on idle also
    // contains the video, so the ancestors are forced opaque too.
    'html[data-mydownload-actions-route="1"] :is(' +
      '[data-testid="like"],[data-testid="unlike"],[data-testid="bookmark"],' +
      '[data-testid="removeBookmark"],[aria-label*="喜歡"],[aria-label*="書籤"],' +
      '[aria-label*="Like" i],[aria-label*="Bookmark" i]),' +
    'html[data-mydownload-actions-route="1"] ' +
      ':is(div,span,section,footer,nav):has(' +
      '[data-testid="like"],[data-testid="unlike"],[data-testid="bookmark"],' +
      '[data-testid="removeBookmark"],[aria-label*="喜歡"],[aria-label*="書籤"],' +
      '[aria-label*="Like" i],[aria-label*="Bookmark" i]){' +
      'opacity:1!important;visibility:visible!important;}';
  if(sheet.textContent!==css)sheet.textContent=css;
  if(/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))
    document.documentElement.setAttribute('data-mydownload-actions-route','1');
  else document.documentElement.removeAttribute('data-mydownload-actions-route');

  const clearAll=()=>{
    document.querySelectorAll('['+likeAttr+'],['+bookmarkAttr+'],'+
      '['+keepAttr+'],['+keepDisplayAttr+']').forEach(el=>{
      el.removeAttribute(likeAttr);
      el.removeAttribute(bookmarkAttr);
      el.removeAttribute(keepAttr);
      el.removeAttribute(keepDisplayAttr);
      el.style.removeProperty('--mydownload-x-original-display');
    });
  };
  const orientation=()=>innerWidth>innerHeight;
  const isVisibleGeometry=(el)=>{
    if(!el || el.closest('[aria-hidden="true"],[inert]'))return false;
    const r=el.getBoundingClientRect();
    if(r.width<120||r.height<65||r.right<=0||r.bottom<=0||
       r.left>=innerWidth||r.top>=innerHeight)return false;
    const css=getComputedStyle(el);
    // Opacity is deliberately NOT checked here. During X's rotation fade,
    // a visible open viewer may temporarily be opacity:0.
    return css.display!=='none'&&css.visibility!=='hidden';
  };
  const viewerRoots=()=>Array.from(document.querySelectorAll(
    '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
    '#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])'
  )).filter(el=>{
    if(!isVisibleGeometry(el))return false;
    const r=el.getBoundingClientRect();
    return r.width>=innerWidth*.48&&r.height>=innerHeight*.60&&
      r.top<innerHeight*.30&&r.bottom>innerHeight*.72;
  });
  const videoScore=video=>{
    if(!isVisibleGeometry(video))return -Infinity;
    const r=video.getBoundingClientRect();
    const w=Math.max(0,Math.min(r.right,innerWidth)-Math.max(r.left,0));
    const h=Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(r.top,0));
    return w*h-Math.abs((r.top+r.bottom)/2-innerHeight/2)*400+
      (video.paused?0:100000);
  };
  const activeVideo=scope=>Array.from(scope.querySelectorAll('video'))
    .sort((a,b)=>videoScore(b)-videoScore(a))
    .find(v=>videoScore(v)>0)||null;
  const candidateViewer=()=>{
    for(const root of viewerRoots()){
      const video=activeVideo(root);
      if(!video)continue;
      // X may keep an ordinary feed rooted inside the same DOM container.
      let visiblePosts=0;
      for(const article of root.querySelectorAll('article[data-testid="tweet"]')){
        if(isVisibleGeometry(article) && ++visiblePosts>=2)break;
      }
      if(visiblePosts>=2)continue;
      return {root,video};
    }
    return null;
  };
  const likeSelector=[
    '[data-testid="like"]','[data-testid="unlike"]',
    'button[aria-label="Like" i]','button[aria-label="Unlike" i]',
    '[role="button"][aria-label="Like" i]',
    '[role="button"][aria-label="Unlike" i]',
    '[aria-label="喜歡"]','[aria-label="取消喜歡"]',
    '[aria-label="讚"]','[aria-label="收回讚"]'
  ].join(',');
  const bookmarkSelector=[
    '[data-testid="bookmark"]','[data-testid="removeBookmark"]',
    '[data-testid="unbookmark"]','[data-testid="bookmarkButton"]',
    'button[aria-label="Bookmark" i]',
    'button[aria-label="Remove Bookmark" i]',
    '[role="button"][aria-label="Bookmark" i]',
    '[role="button"][aria-label="Remove Bookmark" i]',
    '[aria-label="加入書籤"]','[aria-label="移除書籤"]',
    '[aria-label="收藏"]','[aria-label="取消收藏"]'
  ].join(',');
  const saveDisplay=(el,fallback)=>{
    if(!el.style)return;
    const display=getComputedStyle(el).display;
    const marked=el.hasAttribute(likeAttr)||el.hasAttribute(bookmarkAttr)||
      el.hasAttribute(keepDisplayAttr);
    if(display!=='none' && !marked)
      state.savedDisplays.set(el,display);
    const original=state.savedDisplays.get(el)||fallback;
    if(el.style.getPropertyValue('--mydownload-x-original-display')!==original)
      el.style.setProperty('--mydownload-x-original-display',original);
  };
  const findButtons=(selector,root,article)=>{
    const found=new Set();
    for(const child of document.querySelectorAll(selector)){
      const el=child.closest('button,[role="button"],a[href]')||
        (child.matches('button,[role="button"]')?child:null);
      if(!el||!el.isConnected||found.has(el)||
         el.closest('#mydownload-optional-x-progress')||
         el.closest('nav:has(a[href="/home"]),' +
           '[role="navigation"]:has(a[href="/home"])')||
         el.querySelector('video,[data-testid="videoPlayer"]')||
         el.querySelectorAll('button,[role="button"],a[href]').length>1||
         el.closest('[role="menu"],[role="menuitem"]'))continue;
      const owner=el.closest('article[data-testid="tweet"]');
      if(article&&owner&&owner!==article)continue;
      if(!root&&(!article||owner!==article))continue;
      if(root&&!root.contains(el)){
        // Allow native X portal actions, but not an adjacent feed post.
        if(owner||!el.closest('#layers'))continue;
        const r=el.getBoundingClientRect();
        if(r.bottom<innerHeight*.30||r.top>innerHeight)continue;
      }
      found.add(el);
    }
    return found;
  };
  const scan=()=>{
    const physicalOrientation=orientation();
    const rotated=state.orientation!==null&&
      state.orientation!==physicalOrientation;
    state.orientation=physicalOrientation;
    if(rotated){
      // Do NOT clear the markers: the CSS keeps the real Like/Bookmark visible
      // through X's rebuild. Wiping them left the buttons hidden until the new
      // layout was rediscovered. Only forget stale per-layout display values.
      state.savedDisplays=new WeakMap();
      state.rotatedAt=Date.now();
    }

    const nativeVerified=__DEDICATED_VIEWER__;
    if(nativeVerified){
      state.lastVerified=Date.now();
      state.verifiedHref=location.href;
    }
    const candidate=candidateViewer();
    // React briefly fades/remounts its immersive root on rotation, and X also
    // fades its whole control layer (opacity:0) when idle, together with the
    // seek bar. The strict viewer check rejects opacity:0, so without a
    // tolerance every marker (and Like/Bookmark) was cleared on each fade.
    // While the geometry-only candidate still exists, stay in the same viewer
    // (same URL) or within a generous grace window.
    const sinceVerified=Date.now()-Math.max(state.rotatedAt,state.lastVerified);
    const rotationGrace=sinceVerified<8000 ||
      (state.verifiedHref===location.href && sinceVerified<10*60*1000);
    if(!nativeVerified && !(candidate&&rotationGrace)){
      clearAll();
      return 'not-viewer';
    }
    if(!candidate){
      // Native X has not mounted the next card yet. Keep current markers;
      // the resize retries / DOM observer will discover the new card.
      return 'waiting-for-native-card';
    }
    const root=candidate.root;
    const video=candidate.video;
    const article=video.closest('article[data-testid="tweet"]');
    const likes=findButtons(likeSelector,root,article);
    const bookmarks=findButtons(bookmarkSelector,root,article);
    for(const el of likes)if(bookmarks.has(el)){
      likes.delete(el);bookmarks.delete(el);
    }
    const previouslyMarked=Array.from(document.querySelectorAll(
      '['+likeAttr+'],['+bookmarkAttr+']'));
    const previouslyKept=Array.from(document.querySelectorAll(
      '['+keepAttr+'],['+keepDisplayAttr+']'));
    for(const el of previouslyMarked){
      if(!likes.has(el))el.removeAttribute(likeAttr);
      if(!bookmarks.has(el))el.removeAttribute(bookmarkAttr);
      if(!likes.has(el)&&!bookmarks.has(el))
        el.style.removeProperty('--mydownload-x-original-display');
    }
    const apply=(elements,attr,enabled)=>{
      for(const el of elements){
        if(enabled)saveDisplay(el,'inline-flex');
        else el.style.removeProperty('--mydownload-x-original-display');
        if(el.getAttribute(attr)!==(enabled?'show':'hide'))
          el.setAttribute(attr,enabled?'show':'hide');
      }
    };
    apply(likes,likeAttr,state.showLike);
    apply(bookmarks,bookmarkAttr,state.showBookmark);

    // An invisible ancestor hides the child even with opacity:1 on that
    // child. Preserve only compact native action wrappers, never the
    // carousel root, video surface or whole tweet.
    const kept=new Set(), keptDisplay=new Set();
    const keepParents=button=>{
      for(let el=button.parentElement,depth=0;
          el&&depth<12;el=el.parentElement,depth++){
        if(el===document.body||el===document.documentElement||
           el===root||el===article||el.querySelector('video,canvas'))break;
        const r=el.getBoundingClientRect();
        if(r.height>innerHeight*.65&&r.width>innerWidth*.65)break;
        kept.add(el);
        const display=getComputedStyle(el).display;
        if(display==='none'||el.hasAttribute(keepDisplayAttr)){
          saveDisplay(el,el.tagName==='SPAN'?'inline-flex':'flex');
          keptDisplay.add(el);
        }else if(!el.hasAttribute(keepAttr)){
          state.savedDisplays.set(el,display);
        }
      }
    };
    if(state.showLike)for(const el of likes)keepParents(el);
    if(state.showBookmark)for(const el of bookmarks)keepParents(el);
    for(const el of previouslyKept){
      if(!kept.has(el)){
        el.removeAttribute(keepAttr);
        el.removeAttribute(keepDisplayAttr);
        el.style.removeProperty('--mydownload-x-original-display');
      }else if(!keptDisplay.has(el)){
        el.removeAttribute(keepDisplayAttr);
        el.style.removeProperty('--mydownload-x-original-display');
      }
    }
    for(const el of kept){
      if(!el.hasAttribute(keepAttr))el.setAttribute(keepAttr,'1');
      if(keptDisplay.has(el) && !el.hasAttribute(keepDisplayAttr))
        el.setAttribute(keepDisplayAttr,'1');
    }
    return 'native-actions-protected:'+likes.size+'/'+bookmarks.size;
  };
  // Every 950ms WebView refresh replaces this function with current
  // preferences. Observers/listeners always call the newest scan closure.
  state.refresh=scan;
  // X mutates class/style on the feed constantly while scrolling. Scanning the whole
  // DOM for viewer buttons on every burst made list scrolling choppy, so do nothing
  // unless a video viewer (route or dialog) can actually be open.
  const viewerPossible=()=>
    /\/status\/\d+\/(?:mediaviewer|video\/\d+|photo\/\d+)\/?$/.test(location.pathname) ||
    !!document.querySelector('[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
      '#layers [role="dialog"]');
  const schedule=()=>{
    if(state.scheduled)return;
    if(!viewerPossible()){
      if(state.hadViewer){state.hadViewer=false;clearAll();}
      return;
    }
    state.hadViewer=true;
    state.scheduled=true;
    // The carousel rewrites style/class on every animation frame while the
    // user swipes between posts. Scanning each frame (querySelectorAll +
    // getComputedStyle) made swiping stutter, so run at most every ~140ms.
    const wait=Math.max(0,140-(performance.now()-(state.lastScanAt||0)));
    const run=()=>requestAnimationFrame(()=>{
      state.scheduled=false;
      state.lastScanAt=performance.now();
      state.refresh?.();
    });
    if(wait>0)setTimeout(run,wait);else run();
  };
  state.schedule=schedule;
  const postRotation=()=>{
    for(const id of state.timerIds)clearTimeout(id);
    state.timerIds=[];
    for(const ms of [80,220,480,900,1600,2800,4500]){
      state.timerIds.push(setTimeout(()=>state.schedule?.(),ms));
    }
  };
  if(!state.listenerInstalled){
    state.listenerInstalled=true;
    const changed=()=>{state.schedule?.();postRotation();};
    window.addEventListener('orientationchange',changed,{passive:true});
    window.addEventListener('resize',changed,{passive:true});
  }
  if(!state.observer){
    state.observer=new MutationObserver(mutations=>{
      // Attribute changes (class/style) drive X's fade; childList changes
      // indicate React replaced a clip or footer after orientation changes.
      if(mutations.some(m=>
        m.type==='childList' ? m.addedNodes.length||m.removedNodes.length :
        ['class','style','aria-hidden','inert'].includes(m.attributeName)))
        state.schedule?.();
    });
    state.observer.observe(document.body||document.documentElement,{
      subtree:true,childList:true,attributes:true,
      attributeFilter:['class','style','aria-hidden','inert']
    });
  }
  return scan();
})()
""".trimIndent()

internal fun xVideoNativeActionsScript(options: XDisplayOptions): String =
    X_VIDEO_NATIVE_ACTION_VISIBILITY_SCRIPT
        .replace("__SHOW_LIKE__", options.showViewerLike.toString())
        .replace("__SHOW_BOOKMARK__", options.showViewerBookmark.toString())
        .replace("__DEDICATED_VIEWER__", X_DEDICATED_X_VIDEO_VIEWER_SCRIPT)
