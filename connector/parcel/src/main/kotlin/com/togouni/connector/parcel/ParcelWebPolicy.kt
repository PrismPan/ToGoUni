package com.togouni.connector.parcel

import com.togouni.core.model.ParcelPlatform
import java.util.Locale

/**
 * Pure WebView navigation policy for ParcelHub identity-code containers:
 * - Blocks external App-launch schemes (e.g. tbopen, pinduoduo, openapp.jdmobile, intent).
 * - Supports configurable same-origin proxy rewrites for cross-origin H5 APIs.
 * - Tracks per-platform cookie domains for isolated session clearing.
 */
object ParcelWebPolicy {

  data class IdentityEndpoint(
    val platform: ParcelPlatform,
    val title: String,
    val primaryUrl: String = "",
    val secondaryUrl: String? = null,
    val loginFallbackUrl: String? = null,
    val appDeepLink: String? = null,
    val cookieDomains: List<String> = emptyList(),
    val autoRefreshMinutes: Int = 0,
    val warnsAppSessionKick: Boolean = false,
  )

  private val BLOCKED_APP_SCHEMES = setOf(
    "tbopen",
    "taobao",
    "tmall",
    "cainiao",
    "pinduoduo",
    "openapp.jdmobile",
    "openjd",
    "intent",
    "market",
    "alipays",
    "weixin",
    "kuaidi100",
    "baiduboxapp",
    "baidusearch",
    "bdapi",
    "sfexpress",
    "sf-express",
    "ztoky",
    "yto",
    "yunda",
    "jtexpress",
  )

  private val ALLOWED_WEB_SCHEMES = setOf("http", "https", "about", "blob", "data")

  private val SILENT_SYNC_SKIP_EXTENSIONS = setOf(
    ".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp", ".ico",
    ".woff", ".woff2", ".ttf", ".otf", ".eot",
    ".mp4", ".webm", ".mp3", ".m4a",
  )

  private val SILENT_SYNC_SKIP_HOSTS = listOf(
    "mmstat.com",
    "arms-retcode.aliyuncs.com",
    "log.pinduoduo.com",
    "t.pinduoduo.com",
  )

  /**
   * Returns true for purely non-functional static media, web fonts, and analytics telemetry during
   * invisible background sync so Taobao/PDD/JD silent sync never wastes bandwidth or decode time on
   * promo banners/fonts/beacons. Never blocks HTML, JS, CSS, JSON, MTOP, or login/security paths.
   */
  fun shouldSkipSilentSyncResource(url: String, isForMainFrame: Boolean = false): Boolean {
    if (isForMainFrame) return false
    val lower = url.trim().lowercase(Locale.ROOT)
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
    val noQuery = lower.substringBefore('?').substringBefore('#')
    val host = noQuery
      .removePrefix("https://")
      .removePrefix("http://")
      .substringBefore('/')
    if (host.contains("login") || host.contains("passport") || host.contains("baxia") || host.contains("sec.")) {
      return false
    }
    // Never intercept JS scripts even on telemetry/analytics hosts (e.g. aplus_wap.js / bl.js),
    // as returning 204 for SDK scripts triggers downstream "Script error." in UniApp/Rax pages.
    if (noQuery.endsWith(".js") || noQuery.endsWith(".mjs")) {
      return false
    }
    if (SILENT_SYNC_SKIP_HOSTS.any { h -> host == h || host.endsWith(".$h") }) {
      return true
    }
    return SILENT_SYNC_SKIP_EXTENSIONS.any { ext -> noQuery.endsWith(ext) }
  }

  /**
   * Returns true if a WebView navigation URL attempts to hijack into an external shopping App.
   */
  fun shouldBlockExternalScheme(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return false
    val colonIdx = trimmed.indexOf(':')
    if (colonIdx <= 0) return false
    val scheme = trimmed.substring(0, colonIdx).lowercase(Locale.ROOT)
    if (scheme in ALLOWED_WEB_SCHEMES) return false
    return scheme in BLOCKED_APP_SCHEMES || scheme.startsWith("tb") || scheme.startsWith("pdd")
  }

  /**
   * Rewrites a request URL when it starts with [crossOriginPrefix] to [sameOriginProxyPrefix].
   */
  fun rewriteSameOriginUrl(
    url: String,
    crossOriginPrefix: String,
    sameOriginProxyPrefix: String,
  ): String {
    if (crossOriginPrefix.isBlank() || sameOriginProxyPrefix.isBlank()) return url
    if (!url.startsWith(crossOriginPrefix, ignoreCase = true)) return url
    return sameOriginProxyPrefix + url.substring(crossOriginPrefix.length)
  }

  /**
   * Builds a lightweight JS shim that rewrites `fetch` and `XMLHttpRequest` targets matching
   * [crossOriginPrefix] (including protocol-relative `//host/...` and `http://` variants)
   * to [sameOriginProxyPrefix] without touching cookies or headers.
   */
  fun buildSameOriginShimJs(
    crossOriginPrefix: String,
    sameOriginProxyPrefix: String,
  ): String {
    val safeFrom = crossOriginPrefix.replace("'", "")
    val safeTo = sameOriginProxyPrefix.replace("'", "")
    val strippedHostPath = safeFrom
      .removePrefix("https://")
      .removePrefix("http://")
      .removePrefix("//")
    val protoRelativeFrom = "//$strippedHostPath"
    val httpFrom = "http://$strippedHostPath"
    return """
      (function() {
        if (window.__tguSameOriginPatched) return;
        window.__tguSameOriginPatched = true;
        window.__tguRewriteCount = 0;
        var FROMS = ['$safeFrom', '$protoRelativeFrom', '$httpFrom'];
        var TO = '$safeTo';
        function rw(u) {
          if (typeof u !== 'string') return u;
          for (var i = 0; i < FROMS.length; i++) {
            var f = FROMS[i];
            if (f && u.indexOf(f) === 0) {
              window.__tguRewriteCount = (window.__tguRewriteCount || 0) + 1;
              return TO + u.slice(f.length);
            }
          }
          return u;
        }
        if (window.fetch) {
          var origFetch = window.fetch;
          window.fetch = function(input, init) {
            if (typeof input === 'string') {
              input = rw(input);
            } else if (input && typeof input.url === 'string') {
              var next = rw(input.url);
              if (next !== input.url) {
                input = new Request(next, input);
              }
            }
            return origFetch.call(this, input, init);
          };
        }
        var origOpen = XMLHttpRequest.prototype.open;
        XMLHttpRequest.prototype.open = function(method, url) {
          var args = Array.prototype.slice.call(arguments);
          if (typeof url === 'string') args[1] = rw(url);
          return origOpen.apply(this, args);
        };
      })();
    """.trimIndent()
  }

  /**
   * Clean-room helper for Taobao campus identity code page:
   * 1. Removes only the redundant 52px login iframe caption bar so OTP inputs stay visible.
   * 2. When authenticated but the official barcode image failed initial load (blank / pickup-1001),
   *    invokes the official page's own refresh button after React settles (max 3 retries, 6s apart).
   * Never clicks agreements/login buttons or calls private APIs.
   */
  fun buildTaobaoIdentityHelperJs(): String = """
    (function() {
      if (window.__tguTaobaoHelperInstalled) return;
      window.__tguTaobaoHelperInstalled = true;
      var retryCount = 0, lastClickAt = 0, firstSeenAt = Date.now();
      function setImp(node, prop, val) {
        if (node.style.getPropertyValue(prop) !== val || node.style.getPropertyPriority(prop) !== 'important') {
          node.style.setProperty(prop, val, 'important');
        }
      }
      function polishLoginFrame() {
        if (!document.body) return;
        var w = document.createTreeWalker(document.body, 4), t;
        while ((t = w.nextNode())) {
          if (!t.parentElement || /^(SCRIPT|STYLE|TEXTAREA)$/.test(t.parentElement.tagName)) continue;
          if ((t.nodeValue || '').replace(/\s/g, '') !== '您需要登录才能继续访问') continue;
          for (var h = t.parentElement, d = 0; h && h !== document.body && d < 4; h = h.parentElement, d++) {
            if ((h.textContent || '').replace(/\s/g, '') !== '您需要登录才能继续访问关闭') continue;
            if (h.querySelector('iframe,input,textarea,form,[contenteditable]')) continue;
            var p = h.parentElement;
            if (!p || p === document.body) continue;
            var frames = Array.prototype.filter.call(p.children, function(c) { return c.tagName === 'IFRAME'; });
            if (frames.length !== 1) continue;
            setImp(h, 'display', 'none');
            var f = frames[0];
            setImp(f, 'top', '0px'); setImp(f, 'bottom', '0px'); setImp(f, 'height', '100%');
            setImp(f, 'padding-top', '0px'); setImp(f, 'margin-top', '0px');
            break;
          }
        }
      }
      function isLoginActive() {
        if (/^(login|passport|aq|sec)\./i.test(location.hostname)) return true;
        var frames = document.querySelectorAll('iframe');
        for (var i = 0; i < frames.length; i++) {
          var r = frames[i].getBoundingClientRect();
          if (r.width > 120 && r.height > 120) return true;
        }
        var inputs = document.querySelectorAll('input,textarea');
        for (var j = 0; j < inputs.length; j++) {
          var tp = (inputs[j].type || '').toLowerCase();
          if (/^(hidden|checkbox|radio|button|submit|reset)$/.test(tp)) continue;
          if (inputs[j].getClientRects().length > 0) return true;
        }
        return false;
      }
      function barcodeReady() {
        var img = document.querySelector('img[class*="width-origin--"],img[class*="width-rotate--"]');
        return Boolean(img && img.complete && img.naturalWidth > 0);
      }
      function findOfficialRefreshBtn() {
        var root = document.querySelector('[class*="identity--"]') || document.body;
        if (!root) return null;
        var nodes = root.querySelectorAll('button,[role="button"],span,div');
        for (var i = 0; i < nodes.length; i++) {
          var n = nodes[i];
          if ((n.textContent || '').trim() !== '刷新' || !n.getClientRects().length) continue;
          var btn = n.closest ? (n.closest('button,[role="button"]') || n) : n;
          if (typeof btn.click === 'function') return btn;
        }
        return null;
      }
      function tick() {
        polishLoginFrame();
        if (location.pathname.indexOf('identity-code') === -1) return;
        if (barcodeReady() || isLoginActive() || retryCount >= 3) return;
        var now = Date.now();
        if (now - firstSeenAt < 1200) return;
        if (lastClickAt > 0 && now - lastClickAt < 6000) return;
        var btn = findOfficialRefreshBtn();
        if (btn) {
          lastClickAt = now;
          retryCount++;
          btn.click();
        }
      }
      var timer = setInterval(tick, 900);
      setTimeout(function() { clearInterval(timer); }, 30000);
      tick();
    })();
  """.trimIndent()

  /**
   * Clean-room DOM projection for JD campus identity code page:
   * Keeps official Vue `#root` alive off-screen so its auth, expiry timer, and `.refresh` handler
   * work natively while rendering only the masked phone, live official SVG barcode, and expiry note
   * with tap-to-rotate-90deg zoom.
   */
  fun buildJdIdentityProjectionJs(): String = """
    (function() {
      if (window.top !== window || location.pathname !== '/identityCode') return;
      if (window.__tguJdProjected) return;
      var source = document.getElementById('root');
      if (!document.body || !source) return;
      window.__tguJdProjected = true;
      var style = document.createElement('style');
      style.textContent =
        'html,body{margin:0!important;padding:0!important;background:#fff!important;overflow:hidden!important}' +
        '#root{position:fixed!important;left:-20000px!important;top:0!important;width:100vw!important;pointer-events:none!important;visibility:hidden!important}' +
        '#tgu-jd-stage{box-sizing:border-box;min-height:240px;padding:20px 16px;display:flex;flex-direction:column;align-items:center;justify-content:center;font-family:system-ui,sans-serif;color:#1f2430;text-align:center}' +
        '.tgu-jd-phone{font-size:15px;font-weight:600;margin:0 0 14px;color:#1f2430}' +
        '.tgu-jd-bar{width:100%;padding:12px 10px;background:#fff;border-radius:12px;transition:transform .28s ease;transform-origin:center center}' +
        '.tgu-jd-bar.zoomed{transform:rotate(90deg) scale(1.22);margin:72px 0}' +
        '.tgu-jd-bar svg{display:block;width:100%;height:96px}' +
        '.tgu-jd-note{font-size:12px;color:#667085;margin:14px 0 0}';
      document.head.appendChild(style);
      var stage = document.createElement('main'); stage.id = 'tgu-jd-stage';
      var phone = document.createElement('p'); phone.className = 'tgu-jd-phone'; phone.textContent = '正在加载京东校园身份码…';
      var bar = document.createElement('div'); bar.className = 'tgu-jd-bar';
      var note = document.createElement('p'); note.className = 'tgu-jd-note';
      bar.addEventListener('click', function() { if (bar.querySelector('svg')) bar.classList.toggle('zoomed'); });
      stage.append(phone, bar, note);
      document.body.appendChild(stage);
      var lastSig = '';
      function sync() {
        var svg = source.querySelector('.qr svg');
        var p = source.querySelector('.font-18');
        if (svg && svg.querySelectorAll('rect').length > 10 && p && p.textContent.trim()) {
          var sig = svg.outerHTML + p.textContent;
          if (sig !== lastSig) {
            lastSig = sig;
            phone.textContent = p.textContent.trim().replace(/(1\d{2})\d{4}(\d{4})/g, '${'$'}1****${'$'}2');
            bar.innerHTML = '';
            bar.appendChild(svg.cloneNode(true));
          }
          var hint = source.querySelector('.content-right > div');
          note.textContent = (hint && /分钟.*更新/.test(hint.textContent)) ? (hint.textContent.trim() + ' · 点击条码放大') : '每20分钟自动更新 · 点击条码放大';
        }
      }
      window.__tguJdRefresh = function() {
        var btn = source.querySelector('.refresh');
        if (btn && typeof btn.click === 'function') { btn.click(); return true; }
        return false;
      };
      new MutationObserver(sync).observe(source, { subtree: true, childList: true, characterData: true });
      sync();
    })();
  """.trimIndent()

  /**
   * Clean-room Document-Start passive MTOP / JSONP / Fetch / XHR observer for Taobao's campus
   * pending-parcels page (`m-end-school-tab/home`):
   * - Passively inspects MTOP JSONP callbacks (`mtopjsonp*`), `fetch`, and `XMLHttpRequest` JSON
   *   responses without modifying any request, cookie, signature, or popup.
   * - Extracts structured pending pickup items (`code`, `station`, `mailNo`, `cpName`) directly
   *   from MTOP payloads while filtering out already signed/picked-up/returned entries.
   * - Records strictly zero-PII MTOP status telemetry (`apiName:retCode(count)`) for diagnosis.
   */
  fun buildTaobaoPendingObserverJs(): String = """
    (function() {
      if (window.top !== window) return;
      if (window.__tguTaobaoMtopInstalled) return;
      window.__tguTaobaoMtopInstalled = true;

      var state = {
        installedAt: Date.now(),
        items: [],
        calls: [],
        jsErrors: [],
        loginExpired: false,
        captcha: false,
        listApiSucceeded: false,
        lastError: ''
      };
      var seenCodes = Object.create(null);
      window.__tguTaobaoMtopState = state;

      function pushSafeJsErr(raw) {
        if (state.jsErrors.length >= 3 || !raw) return;
        var s = String(raw)
          .replace(/https?:\/\/\S+/g, '[u]')
          .replace(/\d{4,}/g, '***')
          .replace(/\s+/g, ' ')
          .trim()
          .slice(0, 72);
        if (s && state.jsErrors.indexOf(s) === -1) state.jsErrors.push(s);
      }
      window.addEventListener('error', function(e) {
        try { pushSafeJsErr(e && (e.message || (e.error && e.error.message))); } catch (_) {}
      });
      window.addEventListener('unhandledrejection', function(e) {
        try {
          var r = e && e.reason;
          if (!r) return;
          var c = Array.isArray(r.ret) ? r.ret.join(',') : (r.ret || r.code || r.errorCode || '');
          var m = r.message || r.msg || r.errorMsg || '';
          pushSafeJsErr(c ? (c + ':' + m) : (m || r.name || typeof r));
        } catch (_) {}
      });

      var STRONG_CODE_KEYS = {
        pickcode: 1, pickupcode: 1, takecode: 1, fetchcode: 1,
        selfpickcode: 1, getcode: 1, opencode: 1, mailcode: 1,
        packagecode: 1, pickupcodetext: 1, takegoodscode: 1
      };
      var CONTEXT_KEYS = [
        'mailNo', 'waybillNo', 'waybillCode', 'cpName', 'cpCode',
        'stationName', 'siteName', 'postName', 'packageId', 'orderCode',
        'logisticsStatus', 'packageStatus'
      ];
      var STATION_KEYS = [
        'stationName', 'staName', 'siteName', 'siteTitle', 'postName', 'stationTitle', 'serviceName',
        'addressName', 'groupName', 'deptName', 'storeName', 'campusStationName',
        'cpStationName', 'stationDesc'
      ];
      var WAYBILL_KEYS = [
        'mailNo', 'waybillNo', 'waybillCode', 'trackingNo', 'logisticsNo', 'expressNo', 'billCode'
      ];
      var CARRIER_KEYS = [
        'cpName', 'companyName', 'carrierName', 'expressCompany', 'cpShortName', 'cpCode'
      ];
      var STATUS_KEYS = [
        'status', 'packageStatus', 'statusDesc', 'stateDesc', 'logisticsStatus', 'bizStatus', 'tabType', 'orderStatus'
      ];

      function normalizeCodeVal(v) {
        if (v === null || v === undefined) return '';
        var s = String(v).trim()
          .replace(/[－—–−~～]/g, '-')
          .replace(/\s*-\s*/g, '-')
          .replace(/\s+/g, '')
          .toUpperCase();
        if (s.length < 4 || s.length > 18) return '';
        if (/^(?:19|20)\d{2}-\d{1,2}(?:-\d{1,2})?$/.test(s)) return '';
        if (/^1[3-9]\d{9}$/.test(s) || /^1[3-9]\d-\d{4}-\d{4}$/.test(s)) return '';
        if (/^(?:200|400|401|403|404|500|502|503|0000|1000|1001)$/.test(s)) return '';
        if (/^(?:[A-Za-z]{0,3}\d{1,4}(?:-[A-Za-z0-9]{1,6}){1,3}|[A-Za-z]{1,3}-\d{3,6}|[A-Za-z]\d{4,6}|\d{4,8})$/.test(s)) {
          return s;
        }
        return '';
      }

      function pickFirstStr(obj, keys) {
        for (var i = 0; i < keys.length; i++) {
          var v = obj[keys[i]];
          if (typeof v === 'string' && v.trim()) return v.trim();
        }
        return '';
      }

      function isSignedOrClosed(obj) {
        for (var i = 0; i < STATUS_KEYS.length; i++) {
          var v = obj[STATUS_KEYS[i]];
          if (typeof v === 'string' && /(已签收|已取件|已退回|已拒收|已取消|SIGNED|PICKED|RETURNED|CANCEL)/i.test(v)) {
            return true;
          }
        }
        return false;
      }

      function hasParcelContext(obj) {
        for (var i = 0; i < CONTEXT_KEYS.length; i++) {
          if (obj[CONTEXT_KEYS[i]] !== undefined && obj[CONTEXT_KEYS[i]] !== null && obj[CONTEXT_KEYS[i]] !== '') {
            return true;
          }
        }
        return false;
      }

      function inferStation(obj, inherited) {
        var direct = pickFirstStr(obj, STATION_KEYS);
        if (direct && direct.length <= 48) return direct;
        var title = pickFirstStr(obj, ['title', 'name', 'headerTitle']);
        if (title && title.length <= 48 && /(驿站|临时场地|快递柜|丰巢|服务站|自提|大学|学院|望星|东苑|西苑|菜鸟)/.test(title)) {
          return title;
        }
        return inherited || '';
      }

      function scanObject(root, maxNodes) {
        var added = 0;
        var visited = [];
        var stack = [{ node: root, depth: 0, station: '' }];
        var steps = 0;
        while (stack.length > 0 && steps < maxNodes) {
          var cur = stack.pop();
          var n = cur.node;
          if (!n || typeof n !== 'object') continue;
          if (visited.indexOf(n) !== -1) continue;
          visited.push(n);
          steps++;

          if (Array.isArray(n)) {
            if (cur.depth < 8) {
              for (var a = n.length - 1; a >= 0; a--) {
                if (n[a] && typeof n[a] === 'object') {
                  stack.push({ node: n[a], depth: cur.depth + 1, station: cur.station });
                }
              }
            }
            continue;
          }

          if (isSignedOrClosed(n)) continue;
          var stationHere = inferStation(n, cur.station);
          var keys = Object.keys(n);
          var ctxOk = hasParcelContext(n);

          for (var k = 0; k < keys.length; k++) {
            var key = keys[k];
            var val = n[key];
            if (val === null || val === undefined) continue;
            if (typeof val === 'string' || typeof val === 'number') {
              if (typeof val === 'string' && val.length >= 20 && val.length <= 200000 &&
                  (val.charAt(0) === '{' || val.charAt(0) === '[') && cur.depth < 6) {
                try {
                  var nested = JSON.parse(val);
                  if (nested && typeof nested === 'object') {
                    stack.push({ node: nested, depth: cur.depth + 1, station: stationHere });
                  }
                } catch (_) {}
              }
              var lowKey = key.toLowerCase();
              var isStrong = !!STRONG_CODE_KEYS[lowKey];
              var isWeak = (lowKey === 'code' || lowKey === 'verifycode') && ctxOk;
              if (isStrong || isWeak) {
                var code = normalizeCodeVal(val);
                if (code && !seenCodes[code]) {
                  seenCodes[code] = true;
                  state.items.push({
                    code: code,
                    station: stationHere,
                    mailNo: pickFirstStr(n, WAYBILL_KEYS),
                    cpName: pickFirstStr(n, CARRIER_KEYS)
                  });
                  added++;
                }
              }
            } else if (typeof val === 'object' && cur.depth < 8) {
              stack.push({ node: val, depth: cur.depth + 1, station: stationHere });
            }
          }
        }
        return added;
      }

      function parseJsonLoose(raw) {
        if (raw && typeof raw === 'object') return raw;
        if (typeof raw !== 'string') return null;
        var s = raw.trim();
        var l = s.indexOf('{');
        var r = s.lastIndexOf('}');
        if (l < 0 || r <= l) return null;
        try { return JSON.parse(s.slice(l, r + 1)); } catch (_) { return null; }
      }

      function ingestMtopPayload(apiHint, raw) {
        var obj = parseJsonLoose(raw);
        if (!obj || typeof obj !== 'object') return;
        var retStr = Array.isArray(obj.ret) ? obj.ret.join(';') : String(obj.ret || '');
        var apiName = String(obj.api || apiHint || '').replace(/^mtop\./i, '').slice(0, 44);
        var isMtopLike = !!retStr || /mtop|cainiao|school|package|pick/i.test(apiName);
        if (!isMtopLike && !obj.data) return;

        var retCode = retStr ? retStr.split('::')[0].slice(0, 32) : 'OK';
        if (/FAIL_SYS_SESSION_EXPIRED|ERR_SID_INVALID|SESSION_EXPIRED|NOT_LOGIN|LOGIN_REQUIRED/i.test(retStr)) {
          state.loginExpired = true;
        }
        if (/RGV587|FAIL_SYS_USER_VALIDATE|PUNISH|X5SEC|BAXIA/i.test(retStr)) {
          state.captcha = true;
        }
        if (retStr && !/^SUCCESS\b/i.test(retStr)) {
          state.lastError = retCode;
        }
        var added = 0;
        if (obj.data && typeof obj.data === 'object') {
          added = scanObject(obj.data, 2500);
        }
        if (/^SUCCESS\b/i.test(retStr) &&
            /(package|parcel|pick|school|home|station|mail|tab|list|multisite|pkg)/i.test(apiName) &&
            !/(gettimestamp|precheck)/i.test(apiName)) {
          state.listApiSucceeded = true;
        }
        if (state.calls.length < 16 && (apiName || retStr)) {
          state.calls.push((apiName || 'api') + ':' + retCode + '(' + added + ')');
        }
      }

      // Guard against Taobao UniApp loading two lib-mtop copies (defer 2.6.1 + dynamic 2.7.3)
      // whose private JSONP counters both start at 0 (mtopjsonp1), causing callback overwrite and
      // "Uncaught ReferenceError: mtopjsonp1 is not defined" on queryMultiStaPackages4Xy.
      var mtopInstanceSeq = 0;
      function patchMtopObject(mtopFn) {
        if (!mtopFn || mtopFn.__tguMtopPatched) return mtopFn;
        mtopFn.__tguMtopPatched = true;
        var instPrefix = 'g' + (++mtopInstanceSeq) + '_';
        function wrapMethodProp(prop) {
          var currentFn = mtopFn[prop];
          function makeWrapped(fn) {
            if (typeof fn !== 'function' || fn.__tguMtopReqWrapped) return fn;
            var wrapped = function(params) {
              try {
                if (params && typeof params === 'object' && !params.jsonpIncPrefix) {
                  params.jsonpIncPrefix = instPrefix;
                }
              } catch (_) {}
              return fn.apply(this, arguments);
            };
            wrapped.__tguMtopReqWrapped = true;
            return wrapped;
          }
          currentFn = makeWrapped(currentFn);
          try {
            Object.defineProperty(mtopFn, prop, {
              configurable: true,
              enumerable: true,
              get: function() { return currentFn; },
              set: function(v) { currentFn = makeWrapped(v); }
            });
          } catch (_) {}
        }
        wrapMethodProp('request');
        wrapMethodProp('H5Request');
        return mtopFn;
      }
      try {
        window.lib = window.lib || {};
        var curMtopRef = window.lib.mtop ? patchMtopObject(window.lib.mtop) : window.lib.mtop;
        Object.defineProperty(window.lib, 'mtop', {
          configurable: true,
          enumerable: true,
          get: function() { return curMtopRef; },
          set: function(v) { curMtopRef = patchMtopObject(v); }
        });
      } catch (_) {}

      function wrapJsonpFromUrl(url) {
        if (typeof url !== 'string') return;
        if (!/(mtop|h5api\.m\.taobao|acs\.m\.taobao|cainiao)/i.test(url)) return;
        var cbMatch = url.match(/[?&](?:callback|jsonpCallback)=([A-Za-z0-9_$.]+)/);
        if (!cbMatch || !cbMatch[1]) return;
        var cbName = cbMatch[1];
        var apiMatch = url.match(/[?&]api=([^&]+)/) || url.match(/\/h5\/([^/?]+)\//);
        var apiHint = apiMatch ? decodeURIComponent(apiMatch[1]) : cbName;
        var orig = window[cbName];
        if (typeof orig === 'function' && !orig.__tguWrapped) {
          var wrapped = function(data) {
            try { ingestMtopPayload(apiHint, data); } catch (_) {}
            return orig.apply(this, arguments);
          };
          wrapped.__tguWrapped = true;
          window[cbName] = wrapped;
        }
      }

      function hookScriptNode(node) {
        try {
          if (node && node.tagName === 'SCRIPT') {
            var src = (node.getAttribute && node.getAttribute('src')) || node.src || '';
            if (src) wrapJsonpFromUrl(src);
          }
        } catch (_) {}
      }

      if (typeof Node !== 'undefined' && Node.prototype) {
        var origAppend = Node.prototype.appendChild;
        if (typeof origAppend === 'function') {
          Node.prototype.appendChild = function(child) {
            hookScriptNode(child);
            return origAppend.apply(this, arguments);
          };
        }
        var origInsert = Node.prototype.insertBefore;
        if (typeof origInsert === 'function') {
          Node.prototype.insertBefore = function(child) {
            hookScriptNode(child);
            return origInsert.apply(this, arguments);
          };
        }
      }

      if (typeof Element !== 'undefined' && Element.prototype && typeof Element.prototype.append === 'function') {
        var origElemAppend = Element.prototype.append;
        Element.prototype.append = function() {
          for (var i = 0; i < arguments.length; i++) {
            hookScriptNode(arguments[i]);
          }
          return origElemAppend.apply(this, arguments);
        };
      }

      if (typeof HTMLScriptElement !== 'undefined' && HTMLScriptElement.prototype) {
        try {
          var srcDesc = Object.getOwnPropertyDescriptor(HTMLScriptElement.prototype, 'src');
          if (srcDesc && typeof srcDesc.set === 'function') {
            Object.defineProperty(HTMLScriptElement.prototype, 'src', {
              configurable: true,
              enumerable: srcDesc.enumerable,
              get: srcDesc.get,
              set: function(v) {
                try { if (typeof v === 'string' && v) wrapJsonpFromUrl(v); } catch (_) {}
                return srcDesc.set.call(this, v);
              }
            });
          }
        } catch (_) {}
      }

      if (typeof window.fetch === 'function') {
        var origFetch = window.fetch;
        window.fetch = function(input) {
          var reqUrl = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
          var p = origFetch.apply(this, arguments);
          try {
            if (/(mtop|taobao|cainiao)/i.test(reqUrl)) {
              p.then(function(res) {
                if (res && typeof res.clone === 'function') {
                  res.clone().text().then(function(txt) {
                    var am = reqUrl.match(/[?&]api=([^&]+)/) || reqUrl.match(/\/h5\/([^/?]+)\//);
                    ingestMtopPayload(am ? decodeURIComponent(am[1]) : 'fetch', txt);
                  }).catch(function() {});
                }
              }).catch(function() {});
            }
          } catch (_) {}
          return p;
        };
      }

      if (window.XMLHttpRequest && window.XMLHttpRequest.prototype) {
        var origOpen = XMLHttpRequest.prototype.open;
        var origSend = XMLHttpRequest.prototype.send;
        XMLHttpRequest.prototype.open = function(method, url) {
          try { this.__tguUrl = url ? String(url) : ''; } catch (_) {}
          return origOpen.apply(this, arguments);
        };
        XMLHttpRequest.prototype.send = function() {
          try {
            this.addEventListener('load', function() {
              try {
                var u = this.__tguUrl || '';
                if (!/(mtop|taobao|cainiao)/i.test(u)) return;
                var rt = this.responseType || '';
                var payload = null;
                if (rt === '' || rt === 'text') {
                  payload = typeof this.responseText === 'string' ? this.responseText : null;
                } else if (rt === 'json') {
                  payload = this.response;
                }
                if (payload) {
                  var am = u.match(/[?&]api=([^&]+)/) || u.match(/\/h5\/([^/?]+)\//);
                  ingestMtopPayload(am ? decodeURIComponent(am[1]) : 'xhr', payload);
                }
              } catch (_) {}
            });
          } catch (_) {}
          return origSend.apply(this, arguments);
        };
      }
    })();
  """.trimIndent()

  /**
   * Clean-room silent helper for the Taobao campus pending-parcels page:
   * 1. Auto-selects the "待取件" tab once rendered (never hides station headers or touches login/CAPTCHA dialogs).
   * 2. Merges passive Document-Start MTOP JSON items with DOM fallback extraction.
   * 3. Detects expired/anonymous login screens (`needsLogin`) and anti-bot checks (`captcha`) cleanly,
   *    returning strictly zero-PII diagnostic metadata alongside the extracted text.
   */
  fun buildTaobaoPendingHelperJs(): String = """
    (function() {
      if (window.top !== window) return;
      if (window.__tguTaobaoPendingInstalled) return;
      window.__tguTaobaoPendingInstalled = true;

      var clutterTokens = ['添加包裹', '绑定手机号', '查看地址', '求助', '好友代取', '跑腿送货', '看包裹', '还有包裹未显示'];
      var tabSelected = false;
      var helperInstalledAt = Date.now();

      function detectLoginReason(bodyText, mtopState) {
        var href = String(location.href || '').toLowerCase();
        if (href.indexOf('login.m.taobao.com') >= 0 || href.indexOf('login.taobao.com') >= 0 ||
            href.indexOf('passport') >= 0 || href.indexOf('aq.taobao.com') >= 0 ||
            href.indexOf('/mlapp/login') >= 0 || href.indexOf('/login.htm') >= 0) {
          return 'url_login';
        }
        var frames = document.querySelectorAll('iframe');
        for (var i = 0; i < frames.length; i++) {
          var src = String(frames[i].src || '').toLowerCase();
          if (src.indexOf('login') >= 0 || src.indexOf('passport') >= 0 || src.indexOf('havana') >= 0) {
            return 'iframe_login';
          }
        }
        var pwd = document.querySelector('input[type="password"]');
        if (pwd && pwd.offsetParent !== null) return 'pwd_input';
        if (mtopState && mtopState.loginExpired) return 'mtop_session_expired';
        if (bodyText && /(您需要登录才能继续访问|账号密码登录|短信验证码登录|请先登录|登录后查看|立即登录)/.test(bodyText)) {
          return 'text_login';
        }
        return '';
      }

      function detectCaptcha(bodyText, mtopState) {
        var href = String(location.href || '').toLowerCase();
        if (href.indexOf('punish') >= 0 || href.indexOf('baxia') >= 0 ||
            href.indexOf('x5sec') >= 0 || href.indexOf('sec.taobao.com') >= 0 ||
            href.indexOf('nocaptcha') >= 0) {
          return true;
        }
        if (mtopState && mtopState.captcha) return true;
        if (bodyText && /(拖动滑块|滑动验证|安全验证|人机验证|请完成验证|被挤爆啦)/.test(bodyText)) {
          return true;
        }
        return false;
      }

      function selectPendingTabIfNeeded() {
        if (tabSelected || !document.body) return;
        var candidates = document.querySelectorAll('div,span,button,li,a');
        for (var i = 0; i < candidates.length; i++) {
          var node = candidates[i];
          if (!node || node.children.length > 2) continue;
          var txt = (node.textContent || '').replace(/\s+/g, '');
          if (/^待取件\d*$/.test(txt) || txt === '待取包裹') {
            tabSelected = true;
            try { node.click(); } catch (_) {}
            break;
          }
        }
      }

      function findPendingContainer() {
        if (!document.body) return null;
        var walker = document.createTreeWalker(document.body, 4);
        var node;
        var tabEl = null;
        while ((node = walker.nextNode())) {
          var v = (node.nodeValue || '').trim();
          if (/^待取件(\s*\d+)?$/.test(v)) {
            tabEl = node.parentElement;
            break;
          }
        }
        if (!tabEl) return null;
        var cur = tabEl.parentElement;
        while (cur && cur !== document.body) {
          var txt = cur.textContent || '';
          if (txt.indexOf('追踪中') !== -1 && txt.indexOf('已签收') !== -1) {
            var stripped = txt.replace(/待取件|追踪中|已签收|已退回|[\d\s]/g, '');
            if (stripped.length >= 8) {
              return cur;
            }
          }
          cur = cur.parentElement;
        }
        return null;
      }

      function extractUnwrappedTextNodes(root) {
        if (!root) return '';
        var walker = document.createTreeWalker(root, 4);
        var node;
        var lines = [];
        while ((node = walker.nextNode())) {
          var p = node.parentElement;
          if (p && /^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE)$/.test(p.tagName)) continue;
          var val = (node.nodeValue || '').replace(/\s+/g, ' ').trim();
          if (val.length >= 2) lines.push(val);
        }
        return lines.join('\n');
      }

      function cleanLines(rawText) {
        var raw = (rawText || '').split(/\r?\n/);
        var out = [];
        for (var i = 0; i < raw.length; i++) {
          var line = raw[i].trim();
          if (line.length < 2) continue;
          var skip = false;
          for (var c = 0; c < clutterTokens.length; c++) {
            if (line === clutterTokens[c]) { skip = true; break; }
          }
          if (!skip) out.push(line);
        }
        return out.join('\n').slice(0, 6000);
      }

      function hasCodeOrEmptySignal(text) {
        if (!text) return false;
        if (/取件码|取货码|提货码/.test(text)) return true;
        var segMatches = text.match(/(?:^|[^A-Za-z0-9-])((?:[A-Za-z]{1,2}\d{0,3}|\d{1,3})-\d{1,3}-\d{2,6})(?![A-Za-z0-9-])/g);
        if (segMatches) {
          for (var i = 0; i < segMatches.length; i++) {
            var token = segMatches[i].replace(/^[^A-Za-z0-9-]+/, '');
            if (!/^(?:19|20)\d{2}-\d{1,2}-\d{1,2}$/.test(token) && !/^1[3-9]\d-\d{4}-\d{4}$/.test(token)) {
              return true;
            }
          }
        }
        if (/暂无待取|没有待取|暂无包裹|空空如也|当前没有待取|待取件\s*0\b/.test(text)) return true;
        return false;
      }

      function buildMtopText(mtopState) {
        if (!mtopState || !Array.isArray(mtopState.items) || mtopState.items.length === 0) return '';
        var lines = [];
        for (var i = 0; i < mtopState.items.length; i++) {
          var it = mtopState.items[i];
          if (!it || !it.code) continue;
          var st = it.station ? ('【' + it.station + '】') : '';
          var cp = it.cpName ? (' ' + it.cpName) : '';
          var wb = it.mailNo ? (' ' + it.mailNo) : '';
          lines.push(st + '取件码：' + it.code + cp + wb);
        }
        return lines.join('\n');
      }

      function extractSafeStructuralLabels(bodyText) {
        if (!bodyText) return [];
        var raw = bodyText.split(/\r?\n/);
        var out = [];
        var seen = Object.create(null);
        for (var i = 0; i < raw.length && out.length < 6; i++) {
          var line = raw[i].trim().replace(/\s+/g, '');
          // Strictly pure Chinese UI headings/labels only (zero digits, letters, codes, or masked names)
          if (/^[\u4e00-\u9fa5]{2,12}$/.test(line) && !seen[line]) {
            seen[line] = true;
            out.push(line);
          }
        }
        return out;
      }

      function buildSafeDiag(bodyText, nodesText, box, mtopState, loginReason, captcha) {
        var frames = document.querySelectorAll('iframe');
        var frameHosts = [];
        for (var i = 0; i < frames.length && frameHosts.length < 3; i++) {
          try {
            var s = frames[i].src || '';
            if (s) {
              var u = new URL(s, location.href);
              frameHosts.push(u.host + u.pathname);
            } else {
              frameHosts.push('about:blank');
            }
          } catch (_) {}
        }
        var safeTitle = String(document.title || '')
          .replace(/\d{3,}/g, '***')
          .replace(/\s+/g, ' ')
          .trim()
          .slice(0, 24);
        return {
          urlPath: String(location.host || '') + String(location.pathname || ''),
          readyState: String(document.readyState || ''),
          viewport: String(window.innerWidth || 0) + 'x' + String(window.innerHeight || 0),
          title: safeTitle,
          bodyLen: bodyText ? bodyText.length : 0,
          nodesLen: nodesText ? nodesText.length : 0,
          foundContainer: !!box,
          iframeCount: frames.length,
          iframeHosts: frameHosts,
          mtopInstalled: !!window.__tguTaobaoMtopInstalled,
          mtopItems: (mtopState && Array.isArray(mtopState.items)) ? mtopState.items.length : 0,
          mtopError: (mtopState && mtopState.lastError) ? String(mtopState.lastError) : '',
          mtopCalls: (mtopState && Array.isArray(mtopState.calls)) ? mtopState.calls.slice(0, 8) : [],
          jsErrors: (mtopState && Array.isArray(mtopState.jsErrors)) ? mtopState.jsErrors.slice(0, 3) : [],
          loginReason: loginReason,
          captcha: !!captcha,
          labels: extractSafeStructuralLabels(nodesText || bodyText)
        };
      }

      window.__tguTaobaoPokeScroll = function() {
        try {
          window.scrollTo(0, 260);
          window.dispatchEvent(new Event('scroll'));
          setTimeout(function() {
            try {
              window.scrollTo(0, 0);
              window.dispatchEvent(new Event('scroll'));
            } catch (_) {}
          }, 120);
        } catch (_) {}
      };

      window.__tguExtractPendingText = function() {
        var mtopState = window.__tguTaobaoMtopState || null;
        var mtopText = buildMtopText(mtopState);
        var box = findPendingContainer();
        var rawDom = box ? extractUnwrappedTextNodes(box) : extractUnwrappedTextNodes(document.body);
        var domText = cleanLines(rawDom);
        if (mtopText && domText) return mtopText + '\n' + domText;
        return mtopText || domText;
      };

      window.__tguExtractTaobaoPendingJson = function() {
        var mtopState = window.__tguTaobaoMtopState || null;
        var fullBody = document.body ? (document.body.innerText || '') : '';
        var mtopText = buildMtopText(mtopState);
        var box = findPendingContainer();
        // Use TreeWalker(SHOW_TEXT) so CSS-squeezed narrow cards never break codes across lines
        var rawNodes = box ? extractUnwrappedTextNodes(box) : extractUnwrappedTextNodes(document.body);
        var domText = cleanLines(rawNodes || fullBody);
        var combined = (mtopText && domText) ? (mtopText + '\n' + domText) : (mtopText || domText);
        var hasCode = hasCodeOrEmptySignal(combined);
        var loginReason = hasCode ? '' : detectLoginReason(fullBody || rawNodes, mtopState);
        var captcha = hasCode ? false : detectCaptcha(fullBody || rawNodes, mtopState);
        var diag = buildSafeDiag(fullBody, rawNodes, box, mtopState, loginReason, captcha);

        if (loginReason) {
          return JSON.stringify({ ready: true, foundContainer: !!box, needsLogin: true, captcha: false, text: '', diag: diag });
        }
        if (captcha) {
          return JSON.stringify({ ready: true, foundContainer: !!box, needsLogin: false, captcha: true, text: '', diag: diag });
        }
        selectPendingTabIfNeeded();
        var mtopEmptySettled = !!(mtopState && mtopState.listApiSucceeded && (box ? (Date.now() - helperInstalledAt >= 1800) : (Date.now() - helperInstalledAt >= 4000)));
        var ready = (mtopText.length > 0) || hasCode || mtopEmptySettled;
        return JSON.stringify({
          ready: ready,
          foundContainer: !!box,
          needsLogin: false,
          captcha: false,
          text: combined,
          diag: diag
        });
      };

      var queued = false;
      function schedule() {
        if (queued) return;
        queued = true;
        setTimeout(function() { queued = false; selectPendingTabIfNeeded(); }, 200);
      }
      if (document.documentElement) {
        new MutationObserver(schedule).observe(document.documentElement, { subtree: true, childList: true });
      }
      selectPendingTabIfNeeded();
    })();
  """.trimIndent()

  /**
   * Clean-room Document-Start passive JSON observer for JD's mobile orders page:
   * Passively inspects `fetch` and `XMLHttpRequest` JSON payloads containing `orderList`,
   * extracts arrived/ready-for-pickup campus parcels (title, status, pickup code, station/detail),
   * and exposes `window.__tguGetJdOrdersJson()` for native Jetpack Compose rendering.
   */
  fun buildJdOrdersObserverJs(): String = """
    (function() {
      if (window.top !== window) return;
      if (window.__tguJdOrdersInstalled) return;
      window.__tguJdOrdersInstalled = true;

      var state = { captured: false, busy: false, items: [] };
      var seenIds = Object.create(null);
      var arrivedRe = /(已到站|待取|待自提|已存入|已入柜|已放入|已到达.*驿站|代收点|快递柜|菜鸟驿站|京东快递驿站|取件码|提货码|取货码|凭码)/;
      var codeLabelRe = /(?:取件码|提货码|取货码|凭码|验证码)[：:\s为是]*([A-Za-z0-9]{1,4}(?:-[A-Za-z0-9]{1,5}){1,3}|[A-Za-z]?\d{4,8})/;
      var dashCodeRe = /(?:^|[^A-Za-z0-9-])((?:[A-Za-z]{1,2}\d{0,3}|\d{1,3})-\d{1,3}-\d{2,6})(?![A-Za-z0-9-])/;
      var stationRe = /([^\s，,。；;【】\[\]]{2,22}(?:菜鸟驿站|驿站|邮政快递|快递柜|丰巢|速递易|自提点|代收点|快递超市|服务站|妈妈驿站|兔喜))/;

      function extractCode(text) {
        if (!text) return '';
        var m = text.match(codeLabelRe);
        if (m && m[1]) return m[1];
        var d = text.match(dashCodeRe);
        if (d && d[1] && !/^(?:19|20)\d{2}-\d{1,2}-\d{1,2}$/.test(d[1]) && !/^1[3-9]\d-\d{4}-\d{4}$/.test(d[1])) {
          return d[1];
        }
        return '';
      }

      function extractStation(text) {
        if (!text) return '';
        var m = text.match(stationRe);
        return (m && m[1]) ? m[1] : '';
      }

      function collectOrderText(order) {
        var parts = [];
        var statusInfo = order.orderStatusInfo || {};
        if (statusInfo.orderStatusName) parts.push(String(statusInfo.orderStatusName));
        var prog = order.progressInfo || {};
        if (prog.title) parts.push(String(prog.title));
        if (prog.content) parts.push(String(prog.content));
        if (prog.subContent) parts.push(String(prog.subContent));
        if (prog.tip) parts.push(String(prog.tip));
        var prompt = order.promptInfo || {};
        if (prompt.content) parts.push(String(prompt.content));
        if (Array.isArray(prompt.variableList)) {
          for (var i = 0; i < prompt.variableList.length; i++) {
            var v = prompt.variableList[i];
            if (v && v.value) parts.push(String(v.value));
          }
        }
        return parts.join(' ');
      }

      function ingestPayload(text) {
        if (!text || typeof text !== 'string') return;
        if (text.indexOf('大促异常火爆') !== -1 || text.indexOf('服务繁忙') !== -1) {
          state.busy = true;
          return;
        }
        if (text.indexOf('orderList') === -1) return;
        var jsonText = text.trim();
        var start = jsonText.indexOf('{');
        var end = jsonText.lastIndexOf('}');
        if (start < 0 || end <= start) return;
        var parsed;
        try { parsed = JSON.parse(jsonText.slice(start, end + 1)); } catch (e) { return; }
        var list = parsed.orderList || (parsed.data && parsed.data.orderList);
        if (!Array.isArray(list)) return;

        state.captured = true;
        state.busy = false;
        for (var i = 0; i < list.length; i++) {
          var order = list[i];
          if (!order) continue;
          var combined = collectOrderText(order);
          var code = extractCode(combined);
          if (!code && !arrivedRe.test(combined)) continue;
          var id = String(order.orderId || ('jd_' + i));
          if (seenIds[id]) continue;
          seenIds[id] = true;
          var ware = (Array.isArray(order.wareInfoList) && order.wareInfoList[0]) ? order.wareInfoList[0] : {};
          var statusName = (order.orderStatusInfo && order.orderStatusInfo.orderStatusName) ? String(order.orderStatusInfo.orderStatusName) : '待取件';
          var prog = order.progressInfo || {};
          var detail = String(prog.content || prog.tip || prog.subContent || combined).trim().slice(0, 120);
          state.items.push({
            id: id,
            name: String(ware.wareName || order.shopName || '京东包裹').trim(),
            station: extractStation(combined),
            status: statusName,
            detail: detail,
            code: code
          });
        }
      }

      if (typeof window.fetch === 'function') {
        var origFetch = window.fetch;
        window.fetch = function() {
          var p = origFetch.apply(this, arguments);
          try {
            p.then(function(res) {
              if (res && typeof res.clone === 'function') {
                res.clone().text().then(ingestPayload).catch(function() {});
              }
            }).catch(function() {});
          } catch (e) {}
          return p;
        };
      }

      if (window.XMLHttpRequest && window.XMLHttpRequest.prototype) {
        var origSend = window.XMLHttpRequest.prototype.send;
        window.XMLHttpRequest.prototype.send = function() {
          try {
            this.addEventListener('load', function() {
              try {
                if (typeof this.responseText === 'string') ingestPayload(this.responseText);
              } catch (e) {}
            });
          } catch (e) {}
          return origSend.apply(this, arguments);
        };
      }

      window.__tguGetJdOrdersJson = function() {
        return JSON.stringify(state);
      };
    })();
  """.trimIndent()

  /**
   * Clean-room helper for PDD's official `/login.html` page (aligned with HandyCode's QR login flow):
   * - Unlocks the official React login store's QR-code login entry so users can scan from PDD App
   *   and stay signed in simultaneously without kicking out the main PDD mobile app session.
   * - Emits `__TGU_PDD_QR_SAVE__:<base64Png>` via `console.info` when the user taps one-tap QR login
   *   so native Android saves a white-bordered QR PNG to Gallery and launches PDD's QR scanner.
   */
  fun buildPddQrLoginJs(): String = """
    (function() {
      if (window.top !== window || location.pathname !== '/login.html') return;
      if (window.__tguPddQrLoginInstalled) {
        if (window.__tguPddQrSync) window.__tguPddQrSync();
        return;
      }
      window.__tguPddQrLoginInstalled = true;

      var PREFIX = 'data:image/png;base64,';
      var MAX_LEN = 512000;
      var cachedStore = null;
      var autoDispatchPending = false;
      var autoDispatchArmedAt = 0;
      var autoDispatchedForModal = false;
      var hadQr = false;
      var queued = false;

      function ensureStyle() {
        if (document.getElementById('tgu-pdd-qr-style')) return;
        var st = document.createElement('style');
        st.id = 'tgu-pdd-qr-style';
        st.textContent =
          '.qr-code-login-container{z-index:30!important}' +
          '.qr-code-login-container .qr-code-wrapper{background:#fff!important;padding:8px!important;border-radius:10px!important}' +
          '.tgu-pdd-qr-actions{width:100%;max-width:300px;margin:18px auto 0;padding:0 16px;box-sizing:border-box;text-align:center}' +
          '.tgu-pdd-qr-btn{display:block;width:100%;min-height:44px;padding:10px 16px;border:none;border-radius:10px;background:#e02e24;color:#fff;font-size:15px;font-weight:600;cursor:pointer}' +
          '.tgu-pdd-qr-btn:disabled{background:#d4d8df;color:#6f7785}' +
          '.tgu-pdd-qr-guide{margin:10px 0 0;font-size:12px;line-height:1.6;color:#58595b;text-align:center}' +
          '.tgu-pdd-login-note{margin:18px auto 20px;padding:0 22px;max-width:520px;font-size:12px;line-height:1.65;color:#747b86;text-align:left}';
        (document.head || document.documentElement).appendChild(st);
      }

      function isValidStore(c) {
        return !!c && typeof c === 'object'
          && typeof c.showQRCodeLoginPopup === 'function'
          && typeof c.hideQRCodeLogin === 'function';
      }

      function inspectFiber(rootFiber) {
        if (!rootFiber || typeof rootFiber !== 'object') return null;
        var visited = [];
        var q = [{ f: rootFiber, d: 0 }];
        while (q.length > 0 && visited.length < 180) {
          var cur = q.shift();
          var f = cur.f;
          if (!f || typeof f !== 'object' || visited.indexOf(f) !== -1) continue;
          visited.push(f);
          var ps = f.memoizedProps && f.memoizedProps.store;
          if (isValidStore(ps)) return ps;
          var ss = f.stateNode && f.stateNode.props && f.stateNode.props.store;
          if (isValidStore(ss)) return ss;
          if (cur.d < 40) {
            if (f.return) q.push({ f: f.return, d: cur.d + 1 });
            if (f.child) q.push({ f: f.child, d: cur.d + 1 });
            if (f.sibling) q.push({ f: f.sibling, d: cur.d + 1 });
          }
        }
        return null;
      }

      function findStore() {
        if (isValidStore(cachedStore)) return cachedStore;
        var roots = [];
        var loginEl = document.getElementById('login');
        var mainEl = document.getElementById('main');
        if (loginEl) {
          roots.push(loginEl);
          var lc = loginEl.querySelectorAll('*');
          for (var i = 0; i < lc.length && i < 40; i++) roots.push(lc[i]);
        }
        if (mainEl && mainEl !== loginEl) {
          roots.push(mainEl);
          var mc = mainEl.querySelectorAll('*');
          for (var j = 0; j < mc.length && j < 40; j++) roots.push(mc[j]);
        }
        for (var r = 0; r < roots.length; r++) {
          var node = roots[r];
          if (!node || typeof node !== 'object') continue;
          var keys = Object.keys(node);
          for (var k = 0; k < keys.length; k++) {
            var key = keys[k];
            if (/^__react(?:Fiber|InternalInstance)\$/.test(key)) {
              var found = inspectFiber(node[key]);
              if (found) { cachedStore = found; return found; }
            } else if (key === '_reactRootContainer') {
              var c = node[key];
              var internal = c && (c._internalRoot || c);
              var fr = inspectFiber(internal && internal.current);
              if (fr) { cachedStore = fr; return fr; }
            }
          }
        }
        return null;
      }

      function armAuto() {
        autoDispatchPending = true;
        autoDispatchArmedAt = Date.now();
        autoDispatchedForModal = false;
      }

      function emitSave(b64) {
        if (b64 && b64.length > 64 && b64.length < MAX_LEN) {
          console.info('__TGU_PDD_QR_SAVE__:' + b64);
        }
      }

      function readQrBase64(container) {
        if (!container) return '';
        var img = container.querySelector('.qr-code-wrapper img.qr-code-box') || container.querySelector('.qr-code-wrapper img');
        if (img) {
          var src = (img.getAttribute && img.getAttribute('src')) || img.src || '';
          if (src.indexOf(PREFIX) === 0) {
            var d = src.slice(PREFIX.length).trim();
            if (d && d.length < MAX_LEN) return d;
          }
        }
        var canvas = container.querySelector('.qr-code-wrapper canvas');
        if (canvas && typeof canvas.toDataURL === 'function') {
          try {
            var u = canvas.toDataURL('image/png') || '';
            if (u.indexOf(PREFIX) === 0) {
              var cd = u.slice(PREFIX.length).trim();
              if (cd && cd.length < MAX_LEN) return cd;
            }
          } catch (e) {}
        }
        return '';
      }

      function unlockEntry() {
        var store = findStore();
        if (!store) return;
        if (!store.qrcodeLoginConfig || !store.qrcodeLoginConfig.show) {
          store.qrcodeLoginConfig = Object.assign({}, store.qrcodeLoginConfig || {}, { show: true });
        }
        if (!store.isPCPlatform) store.isPCPlatform = true;
        var box = document.querySelector('#login .main .login-box');
        if (!box) return;
        var official = box.querySelectorAll('.qrcode-login:not(.tgu-qr-fallback)');
        var fb = box.querySelector('.tgu-qr-fallback');
        if (official.length > 0) {
          if (fb && fb.parentNode) fb.parentNode.removeChild(fb);
          for (var i = 0; i < official.length; i++) {
            var btn = official[i];
            var lbl = btn.querySelector('span') || btn;
            if (lbl && lbl.textContent && lbl.textContent.trim() === '扫码登录') {
              lbl.textContent = '一键扫码登录';
            }
            if (!btn.__tguBound) {
              btn.__tguBound = true;
              btn.addEventListener('click', armAuto);
            }
          }
        } else if (!fb) {
          var div = document.createElement('div');
          div.className = 'qrcode-login tgu-qr-fallback';
          var sp = document.createElement('span');
          sp.textContent = '一键扫码登录';
          div.appendChild(sp);
          div.addEventListener('click', function() {
            var cur = findStore();
            if (cur && typeof cur.showQRCodeLoginPopup === 'function') {
              armAuto();
              cur.showQRCodeLoginPopup();
            }
          });
          box.appendChild(div);
        }
      }

      function enhanceQrModal() {
        var container = document.querySelector('.qr-code-login-container');
        if (!container) {
          if (hadQr) { hadQr = false; autoDispatchPending = false; autoDispatchedForModal = false; }
          return;
        }
        hadQr = true;
        var content = container.querySelector('.qr-code-login-content');
        if (!content) return;
        var actions = content.querySelector('.tgu-pdd-qr-actions');
        if (!actions) {
          actions = document.createElement('div');
          actions.className = 'tgu-pdd-qr-actions';
          var btn = document.createElement('button');
          btn.type = 'button';
          btn.className = 'tgu-pdd-qr-btn';
          btn.addEventListener('click', function() {
            if (btn.disabled) return;
            var payload = readQrBase64(document.querySelector('.qr-code-login-container')) || btn.dataset.qrBase64 || '';
            emitSave(payload);
          });
          var guide = document.createElement('p');
          guide.className = 'tgu-pdd-qr-guide';
          guide.textContent = '自动存图并直达拼多多「扫一扫」→ 点「相册」选最新二维码确认，即可与拼多多 App 同时在线不互挤。';
          actions.appendChild(btn);
          actions.appendChild(guide);
          var area = content.querySelector('.qr-code-area');
          if (area && area.nextSibling) content.insertBefore(actions, area.nextSibling);
          else content.appendChild(actions);
        }
        var button = actions.querySelector('.tgu-pdd-qr-btn');
        if (!button) return;
        if (container.querySelector('.success-area')) {
          autoDispatchPending = false;
          button.disabled = true;
          button.textContent = '扫码成功，正在登录…';
          return;
        }
        var mask = container.querySelector('.qr-code-mask');
        if (mask) {
          var hasRefresh = !!mask.querySelector('.refresh-btn');
          if (hasRefresh) autoDispatchPending = false;
          button.disabled = true;
          button.textContent = hasRefresh ? '二维码已失效，请点上方刷新' : '二维码加载中…';
          return;
        }
        var b64 = readQrBase64(container);
        if (b64) {
          button.dataset.qrBase64 = b64;
          if (autoDispatchPending && Date.now() - autoDispatchArmedAt <= 15000) {
            autoDispatchPending = false;
            autoDispatchedForModal = true;
            emitSave(b64);
          }
          button.disabled = false;
          button.textContent = autoDispatchedForModal ? '重新保存并打开拼多多扫码' : '保存二维码并打开拼多多扫码';
        } else {
          button.disabled = true;
          button.textContent = '二维码加载中…';
        }
      }

      function addNotice() {
        var msg = '推荐使用「一键扫码登录」：点击后自动存图并直达拼多多扫一扫，选相册第一张二维码确认，可与主号 App 同时在线不挤下线。';
        document.querySelectorAll('#login > .main, #login > .container').forEach(function(surface) {
          if (surface.querySelector('.tgu-pdd-login-note')) return;
          var p = document.createElement('p');
          p.className = 'tgu-pdd-login-note';
          p.textContent = msg;
          surface.appendChild(p);
        });
      }

      function sync() {
        queued = false;
        if (!document.documentElement || location.pathname !== '/login.html') return;
        ensureStyle();
        unlockEntry();
        enhanceQrModal();
        addNotice();
      }

      window.__tguPddQrSync = sync;
      new MutationObserver(function() {
        if (!queued) { queued = true; setTimeout(sync, 80); }
      }).observe(document.documentElement || document, { childList: true, subtree: true });
      sync();
    })();
  """.trimIndent()

  /**
   * Clean-room Document-Start passive JSON observer for PDD's `/mdkd/package` silent sync:
   * Passively inspects `/proxy/api/` and `pinduoduo` `fetch` / `XMLHttpRequest` JSON payloads,
   * extracts pickup codes + station names directly, detects empty package lists (`listApiSettled`)
   * and expired sessions (`loginExpired`) so PDD finishes in ~1-2s instead of waiting for DOM timeout.
   */
  fun buildPddPendingObserverJs(): String = """
    (function() {
      if (window.top !== window) return;
      if (window.__tguPddApiInstalled) return;
      window.__tguPddApiInstalled = true;

      var state = {
        installedAt: Date.now(),
        items: [],
        calls: [],
        listApiSettled: false,
        loginExpired: false,
        lastError: ''
      };
      var seenCodes = Object.create(null);
      window.__tguPddApiState = state;

      var CODE_KEYS = {
        pickupcode: 1, pickcode: 1, takecode: 1, fetchcode: 1,
        verifycode: 1, getcode: 1, waybillpickupcode: 1, packagecode: 1
      };
      var STATION_KEYS = ['stationName', 'station_name', 'siteName', 'site_name', 'storeName', 'store_name', 'address', 'stationAddress'];
      var WAYBILL_KEYS = ['trackingNumber', 'tracking_number', 'mailNo', 'mail_no', 'waybillNo', 'waybill_no', 'shippingId'];
      var STATUS_KEYS = ['statusDesc', 'status_desc', 'packageStatusDesc', 'statusText', 'status_text'];

      function normCode(v) {
        if (v === null || v === undefined) return '';
        var s = String(v).trim().replace(/[－—–−~～]/g, '-').replace(/\s*-\s*/g, '-').replace(/\s+/g, '').toUpperCase();
        if (s.length < 4 || s.length > 18) return '';
        if (/^(?:19|20)\d{2}-\d{1,2}(?:-\d{1,2})?$/.test(s)) return '';
        if (/^1[3-9]\d{9}$/.test(s) || /^1[3-9]\d-\d{4}-\d{4}$/.test(s)) return '';
        if (/^(?:[A-Za-z]{0,3}\d{1,4}(?:-[A-Za-z0-9]{1,6}){1,3}|[A-Za-z]{1,3}-\d{3,6}|[A-Za-z]\d{4,6}|\d{4,8})$/.test(s)) {
          return s;
        }
        return '';
      }

      function pickStr(o, keys) {
        for (var i = 0; i < keys.length; i++) {
          var v = o[keys[i]];
          if (typeof v === 'string' && v.trim()) return v.trim();
        }
        return '';
      }

      function isClosed(o) {
        for (var i = 0; i < STATUS_KEYS.length; i++) {
          var v = o[STATUS_KEYS[i]];
          if (typeof v === 'string' && /(已签收|已取件|已退回|已拒收)/.test(v)) return true;
        }
        return false;
      }

      function scanPdd(root) {
        var added = 0;
        var visited = [];
        var stack = [{ node: root, depth: 0, station: '' }];
        var steps = 0;
        while (stack.length > 0 && steps < 500) {
          var cur = stack.pop();
          var n = cur.node;
          if (!n || typeof n !== 'object' || visited.indexOf(n) !== -1) continue;
          visited.push(n);
          steps++;
          if (Array.isArray(n)) {
            if (cur.depth < 7) {
              for (var i = n.length - 1; i >= 0; i--) {
                if (n[i] && typeof n[i] === 'object') stack.push({ node: n[i], depth: cur.depth + 1, station: cur.station });
              }
            }
            continue;
          }
          if (isClosed(n)) continue;
          var st = pickStr(n, STATION_KEYS) || cur.station;
          var keys = Object.keys(n);
          for (var k = 0; k < keys.length; k++) {
            var key = keys[k];
            var val = n[key];
            if (val === null || val === undefined) continue;
            if (typeof val === 'string' || typeof val === 'number') {
              var low = key.toLowerCase().replace(/_/g, '');
              if (CODE_KEYS[low]) {
                var code = normCode(val);
                if (code && !seenCodes[code]) {
                  seenCodes[code] = true;
                  state.items.push({ code: code, station: st || '多多驿站', mailNo: pickStr(n, WAYBILL_KEYS) });
                  added++;
                }
              }
            } else if (typeof val === 'object' && cur.depth < 7) {
              stack.push({ node: val, depth: cur.depth + 1, station: st });
            }
          }
        }
        return added;
      }

      function ingestPdd(url, text) {
        if (!text || typeof text !== 'string' || text.length < 2) return;
        var s = text.trim();
        if (s.charAt(0) !== '{') return;
        var obj;
        try { obj = JSON.parse(s); } catch (_) { return; }
        var shortPath = String(url || '').split('?')[0].replace(/^https?:\/\/[^/]+/, '').slice(-42);
        var errCode = obj.error_code || obj.errorCode || 0;
        if (errCode === 40001 || errCode === 40002 || /未登录|请先登录/.test(String(obj.error_msg || ''))) {
          state.loginExpired = true;
          state.lastError = 'auth_' + errCode;
        }
        var added = scanPdd(obj);
        if (/(package|parcel|pick|station|wait|mdkd|list)/i.test(shortPath) && !errCode) {
          state.listApiSettled = true;
        }
        if (state.calls.length < 12) {
          state.calls.push((shortPath || 'api') + ':' + (errCode || 'OK') + '(' + added + ')');
        }
      }

      if (typeof window.fetch === 'function') {
        var origFetch = window.fetch;
        window.fetch = function(input) {
          var u = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
          var p = origFetch.apply(this, arguments);
          try {
            if (/\/api\/|pinduoduo/i.test(u)) {
              p.then(function(res) {
                if (res && typeof res.clone === 'function') {
                  res.clone().text().then(function(t) { ingestPdd(u, t); }).catch(function() {});
                }
              }).catch(function() {});
            }
          } catch (_) {}
          return p;
        };
      }

      if (window.XMLHttpRequest && window.XMLHttpRequest.prototype) {
        var origOpen = XMLHttpRequest.prototype.open;
        var origSend = XMLHttpRequest.prototype.send;
        XMLHttpRequest.prototype.open = function(m, u) {
          try { this.__tguPddUrl = typeof u === 'string' ? u : ''; } catch (_) {}
          return origOpen.apply(this, arguments);
        };
        XMLHttpRequest.prototype.send = function() {
          try {
            this.addEventListener('load', function() {
              try {
                var u = this.__tguPddUrl || '';
                if (typeof this.responseText === 'string' && /\/api\/|pinduoduo/i.test(u)) {
                  ingestPdd(u, this.responseText);
                }
              } catch (_) {}
            });
          } catch (_) {}
          return origSend.apply(this, arguments);
        };
      }
    })();
  """.trimIndent()

  /**
   * Clean-room text extractor for PDD's `/mdkd/package` page during silent background sync:
   * Merges Document-Start API observer items with DOM text, switches from `ID_CODE` tab to
   * pending-parcel tab if needed (never touching login/captcha), and returns zero-PII diagnostics.
   */
  fun buildPddPendingExtractorJs(): String = """
    (function() {
      if (window.__tguExtractPddPendingJson) return;
      var installedAt = Date.now();
      var tabClicked = false;

      function switchToPendingTabIfOnIdCode() {
        if (tabClicked || !document.body) return;
        var nodes = document.querySelectorAll('div,span,li,button,a');
        for (var i = 0; i < nodes.length; i++) {
          var n = nodes[i];
          if (!n || n.children.length > 2) continue;
          var t = (n.textContent || '').replace(/\s+/g, '');
          if (t === '待取包裹' || t === '待取件' || t === '待取快递' || /^待取(?:包裹|件)\d+$/.test(t)) {
            tabClicked = true;
            try { n.click(); } catch (_) {}
            break;
          }
        }
      }

      function buildApiText(apiState) {
        if (!apiState || !Array.isArray(apiState.items) || apiState.items.length === 0) return '';
        var out = [];
        for (var i = 0; i < apiState.items.length; i++) {
          var it = apiState.items[i];
          if (!it || !it.code) continue;
          out.push('【' + (it.station || '多多驿站') + '】取件码：' + it.code + (it.mailNo ? (' ' + it.mailNo) : ''));
        }
        return out.join('\n');
      }

      function safeLabels(txt) {
        if (!txt) return [];
        var raw = txt.split(/\r?\n/);
        var out = [], seen = Object.create(null);
        for (var i = 0; i < raw.length && out.length < 6; i++) {
          var l = raw[i].trim().replace(/\s+/g, '');
          if (/^[\u4e00-\u9fa5]{2,12}$/.test(l) && !seen[l]) { seen[l] = true; out.push(l); }
        }
        return out;
      }

      window.__tguExtractPddPendingJson = function() {
        var apiState = window.__tguPddApiState || null;
        var txt = document.body ? (document.body.innerText || '').trim() : '';
        var href = String(location.href || '').toLowerCase();
        var needsLogin = (href.indexOf('/login') >= 0) ||
          !!(apiState && apiState.loginExpired) ||
          /(请先登录|手机号登录|一键扫码登录|验证码登录|登录后查看)/.test(txt);

        var apiText = buildApiText(apiState);
        if (!apiText && !needsLogin) switchToPendingTabIfOnIdCode();

        var lines = txt.split(/\r?\n/).map(function(s) { return s.trim(); }).filter(function(s) { return s.length >= 2; });
        var domText = lines.join('\n').slice(0, 6000);
        var combined = (apiText && domText) ? (apiText + '\n' + domText) : (apiText || domText);
        var hasCode = /(?:取件码|取货码|提货码)/.test(combined) ||
          /(?:^|[^A-Za-z0-9-])(?:[A-Za-z]{1,2}\d{0,3}|\d{1,3})-\d{1,3}-\d{2,6}(?![A-Za-z0-9-])/.test(combined);
        var hasEmpty = /(暂无待取|没有待取|暂无包裹|暂无快递|空空如也|去添加|已全部取完|当前没有待取|暂无可取)/.test(txt);
        var apiSettledEmpty = !!(apiState && apiState.listApiSettled && (Date.now() - installedAt >= 1200));
        var onIdCodeSettled = (document.readyState === 'complete' && /身份码/.test(txt) && (Date.now() - installedAt >= 2200));

        var diag = {
          urlPath: String(location.host || '') + String(location.pathname || ''),
          readyState: String(document.readyState || ''),
          viewport: String(window.innerWidth || 0) + 'x' + String(window.innerHeight || 0),
          bodyLen: txt.length,
          foundContainer: hasCode || hasEmpty,
          mtopInstalled: !!window.__tguPddApiInstalled,
          mtopItems: (apiState && Array.isArray(apiState.items)) ? apiState.items.length : 0,
          mtopError: (apiState && apiState.lastError) ? String(apiState.lastError) : '',
          mtopCalls: (apiState && Array.isArray(apiState.calls)) ? apiState.calls.slice(0, 8) : [],
          loginReason: needsLogin ? 'pdd_login' : '',
          captcha: false,
          labels: safeLabels(txt)
        };

        return JSON.stringify({
          ready: needsLogin || (apiText.length > 0) || hasCode || hasEmpty || apiSettledEmpty || onIdCodeSettled,
          needsLogin: needsLogin,
          text: needsLogin ? '' : combined,
          diag: diag
        });
      };
    })();
  """.trimIndent()

  /**
   * Document-start passive observer for Baidu Mobile express tracking (`m.baidu.com/s?word=...`).
   * Hooks fetch/XHR for `wise_express` / `pc_express` JSON responses WITHOUT modifying or clicking
   * any CAPTCHA, login, or anti-bot prompts.
   */
  fun buildBaiduExpressObserverJs(): String = """
    (function() {
      if (window.__tguBaiduTrackHooked) return;
      window.__tguBaiduTrackHooked = true;
      window.__tguBaiduTrackJson = '';
      function isTrackUrl(u) {
        if (!u) return false;
        var s = String(u);
        return s.indexOf('alayn.baidu.com/express/') >= 0 || s.indexOf('express.baidu.com/express/') >= 0;
      }
      function captureBody(text) {
        if (!text || text.length < 24) return;
        if (text.indexOf('"context"') >= 0 || text.indexOf('"list"') >= 0 || text.indexOf('"officalService"') >= 0 || text.indexOf('手机号') >= 0) {
          window.__tguBaiduTrackJson = text;
        }
      }
      if (typeof window.fetch === 'function') {
        var origFetch = window.fetch;
        window.fetch = function(input, init) {
          var url = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
          var p = origFetch.apply(this, arguments);
          if (isTrackUrl(url)) {
            p.then(function(resp) {
              try { resp.clone().text().then(captureBody).catch(function(){}); } catch (_) {}
            }).catch(function(){});
          }
          return p;
        };
      }
      var origOpen = XMLHttpRequest.prototype.open;
      var origSend = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open = function(method, url) {
        this.__tguTrackUrl = url;
        return origOpen.apply(this, arguments);
      };
      XMLHttpRequest.prototype.send = function() {
        if (isTrackUrl(this.__tguTrackUrl)) {
          this.addEventListener('load', function() {
            try { captureBody(this.responseText || ''); } catch (_) {}
          });
        }
        return origSend.apply(this, arguments);
      };
    })();
  """.trimIndent()

  /**
   * Read-only extractor evaluated inside the 1dp Baidu Mobile WebView (`m.baidu.com/s?word=...`):
   * 1. Immediately aborts if Baidu shows a security/CAPTCHA page (never touches or bypasses CAPTCHA).
   * 2. Returns captured `wise_express` / `pc_express` JSON if already intercepted by Document-Start hook.
   * 3. Triggers one read-only in-page JSONP probe against the page's embedded `wise_express` `dataUrl`
   *    (using the real WebView session) to obtain the complete multi-node timeline JSON.
   * 4. Falls back to parsing the rendered official express card DOM (`最新进展：...`) if JSONP is unavailable.
   */
  fun buildBaiduExpressExtractJs(
    waybillNumber: String,
    carrierCode: String,
    phoneLast4: String,
  ): String {
    val safeNu = waybillNumber.replace("'", "").replace("\\", "")
    val safeCom = carrierCode.replace("'", "").replace("\\", "")
    val safePhone = phoneLast4.filter { it.isDigit() }.takeLast(4)
    return """
      (function() {
        try {
          var title = String(document.title || '');
          var href = String(location.href || '');
          if (title.indexOf('安全验证') >= 0 || href.indexOf('wappass.baidu.com') >= 0 || href.indexOf('captcha') >= 0) {
            return JSON.stringify({ state: 'captcha' });
          }
          if (window.__tguBaiduTrackJson && window.__tguBaiduTrackJson.length > 20) {
            return JSON.stringify({ state: 'ok', payloadType: 'json', payload: window.__tguBaiduTrackJson });
          }
          if (!window.__tguJsonpFired) {
            var html = document.documentElement ? document.documentElement.innerHTML : '';
            var mUrl = html.match(/https:[^"'\s<>]+wise_express[^"'\s<>]+/);
            if (mUrl && mUrl[0]) {
              window.__tguJsonpFired = true;
              var dataUrl = mUrl[0].replace(/\\\//g, '/').replace(/\\u0026/g, '&').replace(/&amp;/g, '&');
              var mCom = html.match(/"expCom"\s*:\s*"([a-zA-Z0-9_]+)"/);
              var com = (mCom && mCom[1]) ? mCom[1] : '$safeCom';
              var cbName = '__tguWiseCb_' + Date.now();
              window[cbName] = function(res) {
                try {
                  if (res && typeof res === 'object') {
                    window.__tguBaiduTrackJson = JSON.stringify(res);
                  }
                } catch (_) {}
                try { delete window[cbName]; } catch (_) {}
              };
              var sep = dataUrl.indexOf('?') >= 0 ? '&' : '?';
              var fullUrl = dataUrl + sep + 'nu=' + encodeURIComponent('$safeNu') +
                (com ? '&com=' + encodeURIComponent(com) : '') +
                ('${safePhone}'.length === 4 ? '&phone=' + encodeURIComponent('$safePhone') : '') +
                '&cb=' + cbName;
              var s = document.createElement('script');
              s.src = fullUrl;
              s.async = true;
              (document.head || document.body || document.documentElement).appendChild(s);
            }
          }
          var text = (document.body && document.body.innerText) ? document.body.innerText : '';
          var idxCard = text.indexOf('快递单号查询');
          if (idxCard < 0) idxCard = text.indexOf('最新进展');
          if (idxCard >= 0) {
            var slice = text.slice(Math.max(0, idxCard - 60), Math.min(text.length, idxCard + 1800));
            var mCarrier = slice.match(/([\u4e00-\u9fa5A-Za-z]{2,10}?(?:快递|速运|速递|物流|邮政|EMS))/);
            var mStatus = slice.match(/(已揽件|已揽收|运输中|派送中|派件中|待取件|已签收|异常|已退回)/);
            var mLatest = slice.match(/最新进展[：:]\s*((?:20\d{2}-\d{2}-\d{2}\s+\d{2}:\d{2}(?::\d{2})?)?[^\n]+(?:\n(?!进展更新于|更多物流详情|我的快递)[^\n]+){0,3})/);
            var mSendTime = slice.match(/发件时间[：:]\s*(20\d{2}-\d{2}-\d{2}\s+\d{2}:\d{2}(?::\d{2})?)/);
            if (mLatest && mLatest[1]) {
              var rawLine = mLatest[1].replace(/\s+/g, ' ').trim();
              var mTs = rawLine.match(/^(20\d{2}-\d{2}-\d{2}\s+\d{2}:\d{2}(?::\d{2})?)\s*(.+)$/);
              var evTime = mTs ? mTs[1] : (mSendTime ? mSendTime[1] : '');
              var evDesc = mTs ? mTs[2].trim() : rawLine;
              if (evDesc.length >= 4) {
                var domObj = {
                  carrierName: mCarrier ? mCarrier[1] : '',
                  carrierCode: '$safeCom',
                  statusText: mStatus ? mStatus[1] : '',
                  events: [{ ftime: evTime, desc: evDesc }]
                };
                return JSON.stringify({ state: 'dom_ready', payloadType: 'dom', payload: JSON.stringify(domObj) });
              }
            }
            if (slice.indexOf('手机号') >= 0 || slice.indexOf('尾号') >= 0) {
              return JSON.stringify({ state: 'ok', payloadType: 'dom', payload: JSON.stringify({ statusText: '需要手机号后四位', events: [] }) });
            }
          }
          return JSON.stringify({ state: 'pending' });
        } catch (e) {
          return JSON.stringify({ state: 'pending' });
        }
      })();
    """.trimIndent()
  }
}
