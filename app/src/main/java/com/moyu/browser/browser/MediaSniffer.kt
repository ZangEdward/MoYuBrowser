package com.moyu.browser.browser

import android.webkit.JavascriptInterface

/**
 * 注入到页面里的媒体嗅探器。
 *
 * 通过 hook <video>/<audio> 的 src、load()/play()、XHR open/send、fetch、
 * setAttribute 与动态插入节点，捕获页面实际播放的媒体地址及其请求头，
 * 再通过 JavascriptInterface 回传给 Kotlin 层。
 */
object MediaSniffer {

    const val INTERFACE_NAME = "MoyuSniffer"

    class Bridge(
        private val onFound: (
            url: String, kind: String, title: String, pageUrl: String,
            headers: Map<String, String>
        ) -> Unit,
        private val onHeaders: (url: String, headers: Map<String, String>) -> Unit = { _, _ -> },
        private val onSize: (url: String, size: Long) -> Unit = { _, _ -> }
    ) {
        @JavascriptInterface
        fun onFound(url: String?, kind: String?, title: String?, pageUrl: String?) {
            deliver(url, kind, title, pageUrl, null)
        }

        /** 带请求头版本（JS 能拿到时优先使用） */
        @JavascriptInterface
        fun onFound(
            url: String?, kind: String?, title: String?, pageUrl: String?, headersJson: String?
        ) {
            deliver(url, kind, title, pageUrl, headersJson)
        }

        private fun deliver(
            url: String?, kind: String?, title: String?, pageUrl: String?, headersJson: String?
        ) {
            if (url.isNullOrBlank()) return
            val captured = headersJson?.let { RequestHeaderStore.parseHeaders(it) }.orEmpty()
            if (captured.isNotEmpty()) RequestHeaderStore.save(url, captured)
            val merged = RequestHeaderStore.headersFor(url) + captured
            onFound(url, kind.orEmpty(), title.orEmpty(), pageUrl.orEmpty(), merged)
        }

        /** JS hook 捕获的自定义请求头（Authorization / X-Token 等） */
        @JavascriptInterface
        fun onHeaders(url: String?, headersJson: String?) {
            if (url.isNullOrBlank()) return
            onHeaders(url, RequestHeaderStore.parseHeaders(headersJson))
        }

        /** 响应头里的 Content-Length，嗅探列表可立即显示准确体积 */
        @JavascriptInterface
        fun onSize(url: String?, size: String?) {
            val length = size?.toLongOrNull() ?: return
            if (url.isNullOrBlank()) return
            RequestHeaderStore.saveSize(url, length)
            onSize(url, length)
        }
    }

    /** 完整注入脚本，幂等：同一 document 只安装一次 */
    fun script(): String = """
(function(){
  if (window.__moyuSniffInstalled === true) return;
  window.__moyuSniffInstalled = true;
  var bridge = window.$INTERFACE_NAME;
  if (!bridge) return;

  var seen = {};
  var headerMap = {};   // url -> headers
  var xhrHeaders = [];  // 当前进行中的 XHR 请求头

  function toAbs(u){
    try { return new URL(u, location.href).href; } catch(e){ return String(u); }
  }

  function isMedia(u){
    var s = String(u).toLowerCase();
    // 只看路径：查询串里带 .mp4/.ts 字样的是统计打点，不是媒体
    var path = s.split('#')[0].split('?')[0];
    if (/\.(m3u8|mp4|flv|mkv|webm|ts|m4s|mp3|m4a|aac|wav|mov|m4v)$/.test(path)) return true;
    if (path.indexOf('m3u8') >= 0) return true;
    if (path.indexOf('manifest.mpd') >= 0) return true;
    if (path.indexOf('/hls/') >= 0) return true;
    return false;
  }

  function saveHeaders(u, h){
    try {
      if (!u || !h) return;
      var a = toAbs(u);
      var old = headerMap[a] || {};
      for (var k in h) { if (Object.prototype.hasOwnProperty.call(h, k)) old[k] = String(h[k]); }
      headerMap[a] = old;
      bridge.onHeaders(a, JSON.stringify(old));
    } catch(e){}
  }

  function headersOf(u){
    try {
      var a = toAbs(u);
      var h = headerMap[a] || {};
      // 附带页面 Cookie，供无法读取 HttpOnly 的站点兜底
      try { if (document.cookie) h.Cookie = document.cookie; } catch(e){}
      return h;
    } catch(e){ return {}; }
  }

  function report(u, kind){
    try {
      if (!u) return;
      var a = toAbs(u);
      if (a.indexOf('http://') !== 0 && a.indexOf('https://') !== 0) return;
      if (seen[a]) return;
      if (!isMedia(a)) return;
      seen[a] = 1;
      var t = document.title || '';
      var hs = JSON.stringify(headersOf(a));
      try { bridge.onFound(a, kind || '', t.substring(0, 120), location.href, hs); }
      catch(e){ bridge.onFound(a, kind || '', t.substring(0, 120), location.href); }
    } catch(e){}
  }

  /* 1. HTMLMediaElement.src 的 setter */
  try {
    var desc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'src');
    if (desc && desc.set) {
      Object.defineProperty(HTMLMediaElement.prototype, 'src', {
        configurable: true,
        get: function(){ return desc.get.call(this); },
        set: function(v){
          try { report(v, 'media'); } catch(e){}
          return desc.set.call(this, v);
        }
      });
    }
  } catch(e){}

  /* 2. load() / play() 时读 currentSrc 与 <source> 子元素 */
  ['load', 'play'].forEach(function(name){
    try {
      var orig = HTMLMediaElement.prototype[name];
      if (!orig) return;
      HTMLMediaElement.prototype[name] = function(){
        try {
          var u = this.currentSrc || this.src;
          if (u) report(u, 'media');
          if (this.querySelectorAll) {
            var srcs = this.querySelectorAll('source[src]');
            for (var i = 0; i < srcs.length; i++) report(srcs[i].getAttribute('src'), 'media');
          }
        } catch(e){}
        return orig.apply(this, arguments);
      };
    } catch(e){}
  });

  /* 3. setAttribute('src', ...) */
  try {
    var origSet = Element.prototype.setAttribute;
    Element.prototype.setAttribute = function(n, v){
      try {
        if (n && String(n).toLowerCase() === 'src') report(v, 'dom');
      } catch(e){}
      return origSet.apply(this, arguments);
    };
  } catch(e){}

  /* 4. 动态插入 video/audio/source 节点 */
  try {
    var origAppend = Node.prototype.appendChild;
    Node.prototype.appendChild = function(child){
      try {
        if (child && child.tagName && /^(VIDEO|AUDIO|SOURCE)$/i.test(child.tagName)) {
          var u = child.src || child.getAttribute('src');
          if (u) report(u, 'dom');
        }
      } catch(e){}
      return origAppend.apply(this, arguments);
    };
  } catch(e){}

  /* 5. XHR：hls.js / dplayer 等通过 XHR 拉取 m3u8 与分片，同时记录 setRequestHeader */
  try {
    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(method, url){
      try {
        if (url) {
          report(url, 'xhr');
          this.__moyuUrl = url;
          this.__moyuHeaders = {};
        }
      } catch(e){}
      return origOpen.apply(this, arguments);
    };
    var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
    XMLHttpRequest.prototype.setRequestHeader = function(k, v){
      try {
        if (this.__moyuHeaders) this.__moyuHeaders[k] = String(v);
      } catch(e){}
      return origSetHeader.apply(this, arguments);
    };
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.send = function(){
      try {
        var self = this;
        var reqUrl = this.__moyuUrl;
        if (reqUrl && this.__moyuHeaders && Object.keys(this.__moyuHeaders).length) {
          saveHeaders(reqUrl, this.__moyuHeaders);
          xhrHeaders.push({url: reqUrl, headers: this.__moyuHeaders});
          if (xhrHeaders.length > 60) xhrHeaders.shift();
        }
        // CocoCut 从 onHeadersReceived 读 Content-Length；WebView 无该回调，
        // 改为在 XHR 的 load 事件里读响应头，避免额外发一次探测请求。
        if (reqUrl) {
          self.addEventListener('load', function(){
            try {
              var len = parseInt(self.getResponseHeader('Content-Length'), 10);
              if (len > 0 && isMedia(reqUrl)) bridge.onSize(toAbs(reqUrl), String(len));
              var ct = self.getResponseHeader('Content-Type') || '';
              if (/mpegurl|m3u/i.test(ct)) report(reqUrl, 'xhr');
            } catch(e){}
          });
        }
      } catch(e){}
      return origSend.apply(this, arguments);
    };
  } catch(e){}

  /* 6. fetch：记录 init.headers，兼容 Headers / 数组 / 普通对象 */
  try {
    if (window.fetch) {
      var origFetch = window.fetch;
      window.fetch = function(input, init){
        try {
          var u = (typeof input === 'string') ? input : (input && input.url);
          if (u) {
            report(u, 'fetch');
            var h = {};
            var raw = init && init.headers;
            if (raw) {
              if (typeof raw.forEach === 'function') {
                raw.forEach(function(v, k){ h[k] = String(v); });
              } else if (Array.isArray(raw)) {
                for (var j = 0; j < raw.length; j++) h[raw[j][0]] = String(raw[j][1]);
              } else {
                for (var k2 in raw) { if (Object.prototype.hasOwnProperty.call(raw, k2)) h[k2] = String(raw[k2]); }
              }
            }
            if (init && init.credentials === 'include') {
              try { if (document.cookie) h.Cookie = document.cookie; } catch(e){}
            }
            if (Object.keys(h).length) saveHeaders(u, h);
          }
        } catch(e){}
        var promise = origFetch.apply(this, arguments);
        try {
          if (u && promise && typeof promise.then === 'function') {
            promise.then(function(resp){
              try {
                var rawLen = resp.headers && resp.headers.get ? resp.headers.get('content-length') : null;
                var len = parseInt(rawLen, 10);
                if (len > 0 && isMedia(u)) bridge.onSize(toAbs(u), String(len));
                var ct = resp.headers && resp.headers.get ? (resp.headers.get('content-type') || '') : '';
                if (/mpegurl|m3u/i.test(ct)) report(u, 'fetch');
              } catch(e){}
              return resp;
            });
          }
        } catch(e){}
        return promise;
      };
    }
  } catch(e){}

  /* 7. 定时扫描页面中已有的媒体元素，覆盖注入前就开始播放的情况 */
  function scan(){
    try {
      var els = document.querySelectorAll('video[src],audio[src],source[src]');
      for (var i = 0; i < els.length; i++) {
        var u = els[i].src || els[i].getAttribute('src');
        if (u) report(u, 'dom');
      }
    } catch(e){}
  }
  setTimeout(scan, 300);
  setTimeout(scan, 1500);
  setTimeout(scan, 5000);
})();
""".trimIndent()
}
