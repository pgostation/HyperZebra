// The app's own small web server (REALITYKIT-SPEC-ja.md §2): the player needs SharedArrayBuffer and Atomics, which the
// page has only when it is cross-origin isolated - served from a secure origin with COOP/COEP headers. 127.0.0.1 is a
// secure origin, so the exported player (the "web" folder in the app's bundle) is served from here, on the loopback only.
import Foundation
import Network

final class LocalServer {
    private var listener: NWListener?
    private let root: URL
    private let queue = DispatchQueue(label: "hz.localserver")
    private(set) var port: UInt16 = 0

    init(root: URL) { self.root = root.standardizedFileURL }

    /// The app's own port, the same at every launch: the page keeps its save data, its settings and the player's controls
    /// by its address (the origin, port and all), so a port chosen afresh each time lost them all when the app was closed
    /// (Hozuki Night's つづきから never showed, 2026-12-06). Made of the bundle ID (FNV-1a, not hashValue: that changes from
    /// launch to launch), in 49152-64999; the next ones when it is taken, any free one last.
    static func ownPort(_ id: String) -> UInt16 {
        var h: UInt32 = 2166136261
        for b in id.utf8 { h = (h ^ UInt32(b)) &* 16777619 }
        return UInt16(49152 + h % 15848)
    }

    /// Starts listening on 127.0.0.1 (the app's own port, ownPort); ready gets the page's address
    func start(ready: @escaping (URL) -> Void) throws {
        let first = Self.ownPort(Bundle.main.bundleIdentifier ?? "net.hyperzebra.player")
        try listen(on: first, tries: 0, ready: ready)
    }

    private func listen(on port: UInt16, tries: Int, ready: @escaping (URL) -> Void) throws {
        let params = NWParameters.tcp
        // (after 8 taken ports: any free one - the page then starts without what it kept)
        let p: NWEndpoint.Port = tries < 8 ? (NWEndpoint.Port(rawValue: port) ?? .any) : .any
        params.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: p)
        params.allowLocalEndpointReuse = true
        let l = try NWListener(using: params)
        l.newConnectionHandler = { [weak self] c in self?.serve(c) }
        l.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            if case .ready = state, let p = l.port?.rawValue {
                self.port = p
                let url = URL(string: "http://127.0.0.1:\(p)/index.html")!
                DispatchQueue.main.async { ready(url) }
            }
            if case .failed(let e) = state {
                NSLog("hz: server failed on port \(port): \(e)")
                l.cancel()
                if tries < 8 { try? self.listen(on: port &+ 1, tries: tries + 1, ready: ready) }
            }
        }
        l.start(queue: queue)
        listener = l
    }

    private func serve(_ c: NWConnection) {
        c.start(queue: queue)
        receiveRequest(c, buffer: Data())
    }

    private func receiveRequest(_ c: NWConnection, buffer: Data) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] data, _, done, error in
            guard let self else { return }
            var b = buffer
            if let data { b.append(data) }
            if let end = b.range(of: Data("\r\n\r\n".utf8)) {
                let head = String(decoding: b[..<end.lowerBound], as: UTF8.self)
                self.respond(c, head: head)
            } else if done || error != nil || b.count > 1 << 20 {
                c.cancel()
            } else {
                self.receiveRequest(c, buffer: b)
            }
        }
    }

    private func respond(_ c: NWConnection, head: String) {
        let first = head.split(separator: "\r\n").first.map(String.init) ?? ""
        let parts = first.split(separator: " ")
        guard parts.count >= 2, parts[0] == "GET" || parts[0] == "HEAD" else { return send(c, status: "405 Method Not Allowed", body: Data(), type: "text/plain", headOnly: false) }
        var path = String(parts[1])
        if let q = path.firstIndex(where: { $0 == "?" || $0 == "#" }) { path = String(path[..<q]) }
        path = path.removingPercentEncoding ?? path
        if path.hasSuffix("/") { path += "index.html" }
        var file = root.appendingPathComponent(String(path.drop(while: { $0 == "/" }))).standardizedFileURL
        // (Xcode leaves "._name" files, a file's resource fork, out of the app: the export keeps them as "hz-fork~name",
        // AppleExport.renameSidecars)
        if file.lastPathComponent.hasPrefix("._") {
            file = file.deletingLastPathComponent().appendingPathComponent("hz-fork~" + String(file.lastPathComponent.dropFirst(2)))
        }
        // (nothing outside the web folder)
        guard file.path.hasPrefix(root.path + "/"), let body = try? Data(contentsOf: file) else {
            return send(c, status: "404 Not Found", body: Data("not found".utf8), type: "text/plain", headOnly: parts[0] == "HEAD")
        }
        send(c, status: "200 OK", body: body, type: Self.type(of: file.pathExtension), headOnly: parts[0] == "HEAD")
    }

    private func send(_ c: NWConnection, status: String, body: Data, type: String, headOnly: Bool) {
        var h = "HTTP/1.1 \(status)\r\n"
        h += "Content-Type: \(type)\r\nContent-Length: \(body.count)\r\n"
        h += "Cross-Origin-Opener-Policy: same-origin\r\nCross-Origin-Embedder-Policy: require-corp\r\n"
        h += "Cross-Origin-Resource-Policy: same-origin\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n"
        var out = Data(h.utf8)
        if !headOnly { out.append(body) }
        c.send(content: out, completion: .contentProcessed { _ in c.cancel() })
    }

    static func type(of ext: String) -> String {
        switch ext.lowercased() {
        case "html", "htm": return "text/html; charset=utf-8"
        case "js", "mjs": return "text/javascript; charset=utf-8"
        case "wasm": return "application/wasm"
        case "json", "webmanifest": return "application/json"
        case "css": return "text/css"
        case "png": return "image/png"
        case "jpg", "jpeg": return "image/jpeg"
        case "svg": return "image/svg+xml"
        case "txt", "po": return "text/plain; charset=utf-8"
        case "mp3": return "audio/mpeg"
        case "wav": return "audio/wav"
        case "mp4", "m4v": return "video/mp4"
        default: return "application/octet-stream"
        }
    }
}
