package com.moyu.browser.browser

import android.webkit.JavascriptInterface

/**
 * 注入到页面里的媒体嗅探器。
 *
 * 通过 hook <video>/<audio> 的 src、load()/play()、XHR open、fetch、
 * setAttribute 与动态插入节点，捕获页面实际播放的媒体地址，
 * 再通过 JavascriptInterface 回传给 Kotlin 层。
 */
object MediaSniffer {

    const val INTERFACE_NAME = "MoyuSniffer"

    class Bridge(
        private val onFound: (url: String, kind: String, title: String, pageUrl: String) -> Unit
    ) {
        @JavascriptInterface
        fun onFound(url: String?, kind: String?, title: String?, pageUrl: String?) {
            if (url.isNullOrBlank()) return
            onFound(url, kind.orEmpty(), title.orEmpty(), pageUrl.orEmpty())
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

  function toAbs(u){
    try { return new URL(u, location.href).href; } catch(e){ return String(u); }
  }

  function isMedia(u){
    var s = String(u).toLowerCase();
    if (/\.(m3u8|mp4|flv|mkv|webm|ts|m4s|mp3|m4a|aac|wav|mov|m4v)(\?|#|$)/.test(s)) return true;
    if (s.indexOf('m3u8') >= 0) return true;
    if (s.indexOf('mpegurl') >= 0) return true;
    if (s.indexOf('/hls/') >= 0) return true;
    if (s.indexOf('manifest.mpd') >= 0) return true;
    return false;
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
      bridge.onFound(a, kind || '', t.substring(0, 120), location.href);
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

  /* 5. XHR：hls.js / dplayer 等通过 XHR 拉取 m3u8 与分片 */
  try {
    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(method, url){
      try { if (url) report(url, 'xhr'); } catch(e){}
      return origOpen.apply(this, arguments);
    };
  } catch(e){}

  /* 6. fetch */
  try {
    if (window.fetch) {
      var origFetch = window.fetch;
      window.fetch = function(input, init){
        try {
          var u = (typeof input === 'string') ? input : (input && input.url);
          if (u) report(u, 'fetch');
        } catch(e){}
        return origFetch.apply(this, arguments);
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
