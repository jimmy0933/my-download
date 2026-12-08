package com.jimmy.mydownload

/**
 * Import X Bookmarks / Likes into 我的收藏. The logged-in page loads its own timeline
 * (GraphQL JSON with every video's variants); this hook only READS those responses while
 * the app scrolls the list to the end. No requests of our own, so X's query IDs can change.
 */
internal val X_IMPORT_HOOK_JS = """
(function(){
  if (window.__mdImp) return 'ok';
  var st = window.__mdImp = {items: [], seen: {}, responses: 0};
  function user(u) {
    var r = u && (u.result || u);
    if (!r) return {h: '', a: ''};
    var h = (r.core && r.core.screen_name) || (r.legacy && r.legacy.screen_name) || '';
    var a = (r.avatar && r.avatar.image_url) || (r.legacy && r.legacy.profile_image_url_https) || '';
    return {h: h, a: a};
  }
  function tweet(t) {
    var media = (t.legacy.extended_entities && t.legacy.extended_entities.media) || [];
    var u = user(t.core && t.core.user_results);
    media.forEach(function(m) {
      if (!m.video_info || !m.video_info.variants) return;
      var id = m.id_str || '';
      if (!id || st.seen[id]) return;
      var mp4 = null, hls = null;
      m.video_info.variants.forEach(function(v) {
        if (v.content_type === 'video/mp4') { if (!mp4 || (v.bitrate || 0) > (mp4.bitrate || 0)) mp4 = v; }
        else if (/mpegurl/i.test(v.content_type || '')) hls = v;
      });
      if (!mp4 && !hls) return;
      st.seen[id] = 1;
      st.items.push({id: id, post: 'https://x.com/' + (u.h || 'i') + '/status/' + t.rest_id,
        h: u.h, a: u.a, v: (mp4 || hls).url, f: (mp4 && hls) ? hls.url : ''});
    });
  }
  function walk(o, d) {
    if (!o || typeof o !== 'object' || d > 60) return;
    if (Array.isArray(o)) { for (var i = 0; i < o.length; i++) walk(o[i], d + 1); return; }
    if (o.rest_id && o.legacy && o.core && o.core.user_results) {
      tweet(o);
      if (o.legacy.retweeted_status_result) walk(o.legacy.retweeted_status_result, d + 1);
      return;
    }
    for (var k in o) { if (k !== 'quoted_status_result') walk(o[k], d + 1); }
  }
  function take(url, data) {
    if (!/\/graphql\//.test(url || '')) return;
    if (/HomeTimeline|HomeLatestTimeline|TweetDetail|SearchTimeline|ExplorePage/i.test(url)) return;
    st.responses++;
    try { walk(typeof data === 'string' ? JSON.parse(data) : data, 0); } catch (e) {}
  }
  var of = window.fetch;
  if (of) window.fetch = function() {
    var a = arguments, url = (a[0] && a[0].url) || String(a[0]);
    return of.apply(this, a).then(function(r) {
      try { if (/\/graphql\//.test(url)) r.clone().text().then(function(t) { take(url, t); }).catch(function(){}); } catch (e) {}
      return r;
    });
  };
  var oo = XMLHttpRequest.prototype.open, os = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function(m, u) { this.__mdUrl = u; return oo.apply(this, arguments); };
  XMLHttpRequest.prototype.send = function() {
    var x = this;
    x.addEventListener('load', function() {
      try {
        var u = String(x.__mdUrl || '');
        if (!/\/graphql\//.test(u)) return;
        take(u, (x.responseType === '' || x.responseType === 'text') ? x.responseText : x.response);
      } catch (e) {}
    });
    return os.apply(this, arguments);
  };
  return 'installed';
})()
""".trimIndent()

/** Scroll the list one step and report progress. */
internal const val X_IMPORT_STEP_JS =
    "(function(){var s=document.scrollingElement||document.documentElement;" +
        "window.scrollBy(0,innerHeight*1.5);var st=window.__mdImp||{items:[],responses:0};" +
        "return JSON.stringify({n:st.items.length,r:st.responses,h:s.scrollHeight," +
        "y:Math.round(scrollY+innerHeight)});})()"

internal const val X_IMPORT_RESULT_JS =
    "JSON.stringify((window.__mdImp&&window.__mdImp.items)||[])"
