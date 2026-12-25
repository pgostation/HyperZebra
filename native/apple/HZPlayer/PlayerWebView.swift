// The card: the exported player in a WKWebView (scripts, the 2D card, sound), served by LocalServer. The page's 3D goes to
// Scene3DBridge through the "hz3d" message handler (native3d.js); its console warnings and errors go to the app's log.
import SwiftUI
import WebKit

struct PlayerWebView {
    let url: URL?
    let bridge: Scene3DBridge

    func makeWebView() -> WKWebView {
        let config = WKWebViewConfiguration()
        let ucc = WKUserContentController()
        ucc.add(bridge, name: "hz3d")
        // (the page's console in the app's log: console.warn / console.error and uncaught errors)
        let log = """
        (function(){ const h = window.webkit.messageHandlers.hz3d; const send = (k, a) => { try { h.postMessage({ op: 'log', text: k + ': ' + Array.from(a).map(String).join(' ') }); } catch (e) {} };
          const w = console.warn, e = console.error; console.warn = function(){ send('warn', arguments); w.apply(console, arguments); };
          console.error = function(){ send('error', arguments); e.apply(console, arguments); };
          window.addEventListener('error', (ev) => send('uncaught', [ev.message, ev.filename + ':' + ev.lineno])); })();
        """
        ucc.addUserScript(WKUserScript(source: log, injectionTime: .atDocumentStart, forMainFrameOnly: false))
        #if os(visionOS)
        // (visionOS: the app shows the 3D in a space itself, so the page keeps it as for a headset: player.js, native3d.js)
        ucc.addUserScript(WKUserScript(source: "window.hzNativeImmersive = true;", injectionTime: .atDocumentStart, forMainFrameOnly: true))
        #endif
        config.userContentController = ucc
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        let v = WKWebView(frame: .zero, configuration: config)
        v.isInspectable = true
        v.isOpaque = false
        v.backgroundColor = .clear
        v.scrollView.isScrollEnabled = false
        v.scrollView.contentInsetAdjustmentBehavior = .never
        #if !os(macOS)
        // (the card never zooms: a double tap zoomed the page, 2026-12-03 device check)
        v.scrollView.minimumZoomScale = 1
        v.scrollView.maximumZoomScale = 1
        v.scrollView.bouncesZoom = false
        v.scrollView.pinchGestureRecognizer?.isEnabled = false
        #endif
        bridge.webView = v
        // (the page's process ended by the system: loaded again, Scene3DBridge.webViewWebContentProcessDidTerminate)
        v.navigationDelegate = bridge
        if let url { v.load(URLRequest(url: url)) }
        return v
    }

    func update(_ v: WKWebView) {
        if let url, v.url == nil { v.load(URLRequest(url: url)) }
    }
}

#if os(macOS)
extension PlayerWebView: NSViewRepresentable {
    func makeNSView(context: Context) -> WKWebView { makeWebView() }
    func updateNSView(_ v: WKWebView, context: Context) { update(v) }
}
#else
extension PlayerWebView: UIViewRepresentable {
    func makeUIView(context: Context) -> WKWebView { makeWebView() }
    func updateUIView(_ v: WKWebView, context: Context) { update(v) }
}
#endif
