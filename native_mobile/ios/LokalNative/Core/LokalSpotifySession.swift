import Foundation
import UIKit
import WebKit

/// Native iOS port of Flutter's `LokalSpotifySession`:
/// Uses a non-persistent hidden `WKWebView` loaded with `https://open.spotify.com/`
/// and the listener's own `sp_dc` cookie to capture live WebPlayer `accessToken`,
/// `clientToken`, and Pathfinder GraphQL `queryHashes` for Spotify Discovery & Canvas.
final class LokalSpotifySession: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
    static let shared = LokalSpotifySession()

    private let store = WKWebsiteDataStore.nonPersistent()
    private var webView: WKWebView?
    private var completion: ((String?) -> Void)?
    private var timer: Timer?
    private var deadline = Date()
    private var readyAt: Date?
    private var accessToken: String?
    private var clientToken: String?
    private var expiresAt = Date()
    private var clientExpiresAt = Date()
    private var hashes: [String: String] = [:]

    private static let sessionHookJS = #"""
    (function () {
      if (window.__lokalSpotifySessionHook) return;
      window.__lokalSpotifySessionHook = true;
      const operations = new Set(['home', 'canvas', 'searchTracks', 'fetchPlaylist', 'fetchLibraryTracks', 'libraryV3', 'addToLibrary']);
      const report = value => { try { const bridge=window.KonnektedSpotifyTokenBridge;const data=JSON.stringify(value);if(bridge.postMessage)bridge.postMessage(data);else bridge.onSessionPayload(data); } catch (_) {} };
      const spotify = raw => { if(typeof raw!=='string')return false;try { const u = new URL(raw, location.href); return u.protocol === 'https:' && (u.hostname === 'spotify.com' || u.hostname.endsWith('.spotify.com')); } catch (_) { return false; } };
      function headers(raw, input, init) {
        if (!spotify(raw)) return;
        try {
          const h = new Headers(init && init.headers || input && input.headers || {});
          const auth = h.get('authorization'), client = h.get('client-token');
          if (auth || client) report({kind:'headers', authorization:auth, clientToken:client});
          let body = init && init.body;
          if (!body) { const u = new URL(raw, location.href); body = JSON.stringify({operationName:u.searchParams.get('operationName'),extensions:JSON.parse(u.searchParams.get('extensions') || '{}')}); }
          if (typeof body === 'string') {
            const q = JSON.parse(body), hash = q.extensions && q.extensions.persistedQuery && q.extensions.persistedQuery.sha256Hash;
            if (operations.has(q.operationName) && /^[a-f0-9]{64}$/.test(hash || '')) report({kind:'hash',operation:q.operationName,hash});
          }
        } catch (_) {}
      }
      function payload(raw, text) {
        if (!spotify(raw)) return;
        try {
          const u = new URL(raw, location.href), data = JSON.parse(text);
          if (/\/api\/token|\/get_access_token/.test(u.pathname)) report({kind:'access',data});
          else if (u.hostname === 'clienttoken.spotify.com' && u.pathname === '/v1/clienttoken') report({kind:'client',data});
        } catch (_) {}
      }
      const originalFetch = window.fetch;
      if (originalFetch) window.fetch = function(input, init) {
        const raw = input && input.url || input;
        headers(raw,input,init);
        const result = originalFetch.apply(this,arguments);
        if (spotify(raw)) result.then(res => {
          try { const u = new URL(raw,location.href); if (/\/api\/token|\/get_access_token|\/v1\/clienttoken/.test(u.pathname)) res.clone().text().then(text=>payload(raw,text)).catch(()=>{}); } catch (_) {}
        }).catch(()=>{});
        return result;
      };
      const open = XMLHttpRequest.prototype.open, send = XMLHttpRequest.prototype.send, set = XMLHttpRequest.prototype.setRequestHeader;
      XMLHttpRequest.prototype.open = function(method,url) { this.__lokalUrl=url;this.__lokalHeaders={};return open.apply(this,arguments); };
      XMLHttpRequest.prototype.setRequestHeader = function(key,value) { (this.__lokalHeaders || (this.__lokalHeaders={}))[key]=value;return set.apply(this,arguments); };
      XMLHttpRequest.prototype.send = function(body) {
        const xhr=this;headers(xhr.__lokalUrl,null,{headers:xhr.__lokalHeaders,body});
        xhr.addEventListener('load',()=>{try {payload(xhr.__lokalUrl,xhr.responseText);}catch(_){}});
        return send.apply(this,arguments);
      };
      const scripts = new Set();
      function scanScripts() {
        for (const entry of performance.getEntriesByType('resource')) {
          if (scripts.size >= 12 || scripts.has(entry.name)) continue;
          let u;try {u=new URL(entry.name);}catch(_){continue;}
          if (u.protocol!=='https:' || !(/^(open\.spotify\.com|[^/]+\.scdn\.co)$/.test(u.hostname)) || !u.pathname.endsWith('.js')) continue;
          scripts.add(entry.name);
          originalFetch(entry.name,{credentials:'omit'}).then(r=>r.text()).then(js=>{
            if(js.length>8000000)return;
            const pattern=/["'](canvas|searchTracks|libraryV3|fetchLibraryTracks|addToLibrary|home|fetchPlaylist)["']\s*,\s*["'](?:query|mutation)["']\s*,\s*["']([0-9a-f]{64})["']/g;
            let m;while((m=pattern.exec(js)))report({kind:'hash',operation:m[1],hash:m[2]});
          }).catch(()=>{});
        }
      }
      if (originalFetch) { scanScripts();const interval=setInterval(scanScripts,700);setTimeout(()=>clearInterval(interval),12000); }
    })();
    """#

    func mintTokens(rawSpDc: String, completion: @escaping (String?) -> Void) {
        DispatchQueue.main.async {
            let trimmed = rawSpDc.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleaned = trimmed.hasPrefix("sp_dc=") ? String(trimmed.dropFirst(6)) : trimmed
            let cookieVal = cleaned.split(separator: ";").first.map(String.init)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard self.completion == nil,
                  !cookieVal.isEmpty,
                  !cookieVal.contains("\n"),
                  let sessionCookie = HTTPCookie(properties: [
                    .domain: ".spotify.com",
                    .path: "/",
                    .name: "sp_dc",
                    .value: cookieVal,
                    .secure: "TRUE"
                  ]) else {
                completion(nil)
                return
            }

            self.completion = completion
            self.accessToken = nil
            self.clientToken = nil
            self.hashes = [:]
            self.readyAt = nil
            self.expiresAt = Date().addingTimeInterval(2700)
            self.clientExpiresAt = self.expiresAt
            self.deadline = Date().addingTimeInterval(30)

            let config = WKWebViewConfiguration()
            config.websiteDataStore = self.store
            config.mediaTypesRequiringUserActionForPlayback = .all
            let script = """
            if (location.origin === 'https://open.spotify.com') {
              window.KonnektedSpotifyTokenBridge = { postMessage: value => window.webkit.messageHandlers.lokalSpotify.postMessage(value) };
              \(Self.sessionHookJS)
            }
            """
            config.userContentController.add(self, name: "lokalSpotify")
            config.userContentController.addUserScript(WKUserScript(source: script, injectionTime: .atDocumentStart, forMainFrameOnly: true))

            let web = WKWebView(frame: .zero, configuration: config)
            web.navigationDelegate = self
            web.customUserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
            self.webView = web

            if let windowScene = UIApplication.shared.connectedScenes.first(where: { $0.activationState == .foregroundActive }) as? UIWindowScene,
               let hostView = windowScene.windows.first(where: { $0.isKeyWindow })?.rootViewController?.view {
                web.frame = hostView.bounds
                web.isUserInteractionEnabled = false
                web.accessibilityElementsHidden = true
                hostView.insertSubview(web, at: 0)
            }

            self.store.httpCookieStore.getAllCookies { [weak self, weak web] existing in
                guard let self, let web, self.webView === web else { return }
                let group = DispatchGroup()
                for c in existing where c.name == "sp_dc" && c.domain.hasSuffix("spotify.com") {
                    group.enter()
                    self.store.httpCookieStore.delete(c) { group.leave() }
                }
                group.notify(queue: .main) {
                    guard self.webView === web else { return }
                    self.store.httpCookieStore.setCookie(sessionCookie) {
                        guard self.webView === web else { return }
                        web.load(URLRequest(url: URL(string: "https://open.spotify.com/")!))
                    }
                }
            }

            self.timer = Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { [weak self] _ in
                self?.checkReady()
            }
        }
    }

    private func checkReady() {
        if let access = accessToken, let client = clientToken {
            if readyAt == nil { readyAt = Date() }
            if (hashes["home"] != nil && hashes["canvas"] != nil) || Date().timeIntervalSince(readyAt!) >= 3.0 {
                let expMs = Int(min(expiresAt, clientExpiresAt).timeIntervalSince1970 * 1000.0)
                let dict: [String: Any] = [
                    "accessToken": access,
                    "clientToken": client,
                    "expiresAtMs": expMs,
                    "queryHashes": hashes
                ]
                let jsonStr = (try? JSONSerialization.data(withJSONObject: dict)).flatMap { String(data: $0, encoding: .utf8) }
                finish(jsonStr)
                return
            }
        }
        if Date() >= deadline {
            finish(nil)
        }
    }

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard message.frameInfo.isMainFrame,
              message.frameInfo.securityOrigin.protocol == "https",
              message.frameInfo.securityOrigin.host == "open.spotify.com",
              let text = message.body as? String,
              text.utf8.count <= 65536,
              let bytes = text.data(using: .utf8),
              let root = (try? JSONSerialization.jsonObject(with: bytes)) as? [String: Any] else { return }
        switch root["kind"] as? String {
        case "headers":
            if let auth = root["authorization"] as? String, auth.hasPrefix("Bearer ") {
                accessToken = String(auth.dropFirst(7))
            }
            if let tok = root["clientToken"] as? String, !tok.isEmpty, tok != "null" {
                clientToken = tok
            }
        case "access":
            guard let data = root["data"] as? [String: Any] else { return }
            if data["isAnonymous"] as? Bool == true {
                finish(nil)
                return
            }
            if let tok = data["accessToken"] as? String, !tok.isEmpty { accessToken = tok }
            if let exp = data["accessTokenExpirationTimestampMs"] as? NSNumber {
                expiresAt = Date(timeIntervalSince1970: exp.doubleValue / 1000.0)
            }
        case "client":
            if let data = root["data"] as? [String: Any],
               let granted = data["granted_token"] as? [String: Any],
               let tok = granted["token"] as? String, !tok.isEmpty {
                clientToken = tok
                let ttl = (granted["expires_after_seconds"] as? NSNumber)?.doubleValue ?? 3600.0
                clientExpiresAt = Date().addingTimeInterval(ttl)
            }
        case "hash":
            if let op = root["operation"] as? String,
               let h = root["hash"] as? String,
               ["home", "canvas", "searchTracks", "fetchPlaylist", "fetchLibraryTracks", "libraryV3", "addToLibrary"].contains(op),
               h.range(of: "^[a-f0-9]{64}$", options: .regularExpression) != nil {
                hashes[op] = h
            }
        default:
            break
        }
    }

    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = navigationAction.request.url,
              url.scheme == "https",
              url.host?.lowercased() == "open.spotify.com" else {
            decisionHandler(.cancel)
            return
        }
        decisionHandler(.allow)
    }

    private func finish(_ value: String?) {
        let cb = completion
        completion = nil
        timer?.invalidate()
        timer = nil
        webView?.stopLoading()
        webView?.configuration.userContentController.removeScriptMessageHandler(forName: "lokalSpotify")
        webView?.removeFromSuperview()
        webView = nil
        cb?(value)
    }
}
