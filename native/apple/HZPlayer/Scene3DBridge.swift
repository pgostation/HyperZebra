// What the page's native3d.js sends (REALITYKIT-SPEC-ja.md §2): meshes, textures and the newest frame of the scene the card
// shows, the typed arrays as base64. Kept here as plain data; Scene3DRenderer makes RealityKit entities of it.
import Foundation
import WebKit
import Observation
import QuartzCore
import ImageIO
import os
import AVFoundation
import RealityKit
import Metal
import CoreVideo

/// One mesh as WebScene3d sends it: VERTEX_FLOATS (12) floats a vertex (position, normal, uv, tangent), indices by slot
struct HZMesh { var vertices: [Float]; var indices: [UInt32]; var version: Int }
/// A texture: ARGB ints, row by row from the top
struct HZTexture { var width: Int; var height: Int; var argb: [UInt32]; var smooth: Bool; var repeats: Bool; var version: Int }
/// A frame: per draw 13 ints (mesh, first, count, cull, clockwise, five textures, caster, see-through, the right eye's base
/// texture: VR-SPEC-ja.md §9, 0 both eyes the same) and its uniform
/// (DRAW_FLOATS floats at i * 128: Shading3DWgsl.drawUniform), the camera (position, rotation, near, far, fov, projection,
/// height) and the background (rgba, dither …); the frame uniform (Shading3DWgsl.frameUniform: lights, fog, the look); the
/// particles (Particles3D.FLOATS floats each, the colour word's bits as a float) and per emitter 6 ints (first, count, added,
/// before which draw, picture, its uniform's draw slot)
/// The card's picture under a see-through scene's view (its background's picture), as the page sent it last: drawn far behind
/// the 3D, as big to the eye as the view, so the card shows through where the 3D has nothing (native3d.js sendUnder)
struct HZUnder { var key: Int; var image: CGImage; var version: Int }
struct HZFrame {
    var key: Int; var draws: [Int32]; var drawU: [Float]; var cam: [Float]; var bg: [Float]
    var frameU: [Float] = []; var parts: [Float] = []; var partDraws: [Int32] = []
}

@Observable
final class Scene3DBridge: NSObject, WKScriptMessageHandler, WKNavigationDelegate {
    static let DRAW_INTS = 13, DRAW_FLOATS = 128, VERTEX_FLOATS = 12

    @ObservationIgnored var meshes: [Int: HZMesh] = [:]
    @ObservationIgnored var textures: [Int: HZTexture] = [:]
    /// the 3D boards' videos (VR-SPEC-ja.md §9.6): their textures filled from the clips the app plays in step with the page
    @ObservationIgnored let videos = VideoTextures()
    /// the newest frame (observed: the renderer updates when it changes)
    var frame: HZFrame?
    var frameCount = 0
    /// the card's picture under the shown scene when the scene is see-through (nil: none sent), and a count of its changes
    @ObservationIgnored var under: HZUnder?
    var underCount = 0
    /// the card's 3D view cut out of the page for the portal, in the page's CSS pixels, and the page's size (nil: none)
    var portalRect: CGRect?
    var pageSize: CGSize = .zero
    /// the whole card's place on the page (CSS pixels): the card in the space is sized by it
    var cardRect: CGRect = .zero
    /// what the page said at the start: cross-origin isolated, WebGPU there
    var isolated: Bool?
    var webgpu: Bool?
    @ObservationIgnored weak var webView: WKWebView?
    /// the stack's space styles ("allowed\nfirst\nw,h,d\nset", SpaceStyle3D.poll) and a style its script asked for
    /// (REALITYKIT-SPEC-ja.md §3): PlayerModel's
    @ObservationIgnored var onSpaceStyles: ((String) -> Void)?
    @ObservationIgnored var onSpaceRequest: ((String) -> Void)?
    /// the page loaded (again): what the app shows is told to it
    @ObservationIgnored var onHello: (() -> Void)?
    /// the sounds placed in 3D the app plays (§5): SpatialSound's
    @ObservationIgnored var onSound: ((_ op: String, _ m: [String: Any]) -> Void)?
    @ObservationIgnored private var lastFrameAt: CFTimeInterval = 0
    @ObservationIgnored private var version = 0
    /// counts meshes and textures let go (and the page starting anew): the renderers drop their own copies of them then
    @ObservationIgnored var dropped = 0
    /// counts new pages: their ids may name other meshes than the old page's, so the renderers start their caches anew
    @ObservationIgnored var generation = 0
    /// the page's WebContent process ended by the system (memory, mostly): when, for the reloads' limit
    @ObservationIgnored private var crashes: [CFTimeInterval] = []
    /// the page could not be brought back (ended again and again): what the app says instead of the card
    @ObservationIgnored var onGaveUp: ((String) -> Void)?

    /// a new page (loaded again): what the old one sent is let go, the new one sends all it shows
    func reset() {
        meshes.removeAll(); textures.removeAll(); videos.reset()
        frame = nil
        under = nil; underCount += 1
        lastFrameAt = 0
        dropped += 1; generation += 1
    }

    /// The system ended the page's process (visionOS does so for memory without a warning to the page): the card went
    /// blank and the 3D stood still. The page is loaded again: the stack's changes the player kept in IndexedDB (each second,
    /// PlayerSaving) and the games' save data come back with it, as when the app is opened anew - the stack starts again
    /// as HyperCard opens a stack (its first card, openStack), the variables gone. Three ends in two minutes: given up.
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        let now = CACurrentMediaTime()
        crashes = crashes.filter { now - $0 < 120 } + [now]
        NSLog("hz: the page's process ended (\(crashes.count) in 2 min; \(memoryLine()))")
        reset()
        if crashes.count > 3 {
            NSLog("hz: the page ended too often: not loaded again")
            onGaveUp?("The card stopped: the device ran short of memory.")
            return
        }
        if webView.url != nil { webView.reload() } else if let u = webView.backForwardList.currentItem?.url { webView.load(URLRequest(url: u)) }
    }

    /// the app's own memory: what it keeps of the 3D (vertices, indices, texture pixels) and what the system still gives it
    func memoryLine() -> String {
        var bytes = 0
        for m in meshes.values { bytes += m.vertices.count * 4 + m.indices.count * 4 }
        for t in textures.values { bytes += t.argb.count * 4 }
        let mb = { (n: Int) in String(format: "%.1f MB", Double(n) / 1_048_576) }
        var line = "3D kept \(mb(bytes)) (\(meshes.count) meshes, \(textures.count) textures)"
        #if !os(macOS)
        // (0: no limit known - the simulator)
        let left = os_proc_available_memory()
        line += left > 0 ? ", app can still use \(mb(left))" : ", app's limit not known"
        #endif
        return line
    }

    func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let m = message.body as? [String: Any], let op = m["op"] as? String else { return }
        switch op {
        case "hello":
            // (a page loaded again - reloaded after its process ended - sends all anew; the old one's are let go)
            if !meshes.isEmpty || !textures.isEmpty || frame != nil { reset() }
            isolated = m["isolated"] as? Bool
            webgpu = m["webgpu"] as? Bool
            NSLog("hz: page isolated=\(isolated ?? false) webgpu=\(webgpu ?? false)")
            #if os(visionOS)
            // (visionOS: the app shows the 3D itself - the card window's portal, or the space - from the start)
            portal(true)
            showing(true)
            #endif
            onHello?()
        case "mesh":
            guard let id = int(m["id"]) else { return }
            version += 1
            meshes[id] = HZMesh(vertices: Self.floats(m["v"]), indices: Self.ints(m["i"]).map { UInt32(bitPattern: $0) }, version: version)
        case "meshVertices":
            guard let id = int(m["id"]), var mesh = meshes[id] else { return }
            version += 1
            mesh.vertices = Self.floats(m["v"]); mesh.version = version
            meshes[id] = mesh
        case "dropMesh":
            if let id = int(m["id"]) { meshes[id] = nil; dropped += 1 }
        case "texture":
            guard let id = int(m["id"]), let w = int(m["w"]), let h = int(m["h"]) else { return }
            version += 1
            textures[id] = HZTexture(width: w, height: h, argb: Self.ints(m["argb"]).map { UInt32(bitPattern: $0) },
                                     smooth: m["smooth"] as? Bool ?? true, repeats: m["repeat"] as? Bool ?? false, version: version)
        case "dropTexture":
            if let id = int(m["id"]) { textures[id] = nil; videos.drop(id); dropped += 1 }
        case "videoTexture":
            guard let id = int(m["id"]), let clip = int(m["clip"]), let w = int(m["w"]), let h = int(m["h"]) else { return }
            version += 1
            videos.bind(id, clip: clip, half: int(m["half"]) ?? 0, w: w, h: h)
        case "videoClip":
            guard let clip = int(m["clip"]), let index = int(m["index"]), let count = int(m["count"]) else { return }
            videos.piece(clip: clip, index: index, count: count, data: Self.bytes(m["data"]))
        case "frame":
            frame = HZFrame(key: int(m["key"]) ?? 0, draws: Self.ints(m["draws"]), drawU: Self.floats(m["drawU"]),
                            cam: Self.floats(m["cam"]), bg: Self.floats(m["bg"]), frameU: Self.floats(m["frameU"]),
                            parts: Self.floats(m["parts"]), partDraws: Self.ints(m["partDraws"]))
            if let v = m["videos"] as? String, !v.isEmpty { videos.pageTimes(v) }
            frameCount += 1
            // (a stand-still between frames in the log: the 3D stopped on a touch on the device, 2026-12-03)
            let now = CACurrentMediaTime()
            if lastFrameAt > 0, now - lastFrameAt > 0.25, now - lastFrameAt < 30 {
                NSLog("hz: no frame for \(Int((now - lastFrameAt) * 1000)) ms (frame \(frameCount))")
            }
            lastFrameAt = now
            if frameCount % 600 == 0 { NSLog("hz: memory: \(memoryLine())") }
            if frameCount == 1 || frameCount % 60 == 0 {
                NSLog("hz: frame \(frameCount) key \(frame!.key): \(frame!.draws.count / Self.DRAW_INTS) draws, \(meshes.count) meshes, \(textures.count) textures, \(frame!.partDraws.count / 6) emitters, \(frame!.parts.count / 12) particles")
            }
            webView?.evaluateJavaScript("window.hzNative && hzNative.ack()")
        case "under":
            guard let key = int(m["key"]), let s = m["png"] as? String, let data = Data(base64Encoded: s),
                  let src = CGImageSourceCreateWithData(data as CFData, nil), let image = CGImageSourceCreateImageAtIndex(src, 0, nil) else {
                NSLog("hz: the card under the 3D could not be read")
                return
            }
            version += 1
            under = HZUnder(key: key, image: image, version: version)
            underCount += 1
        case "portal":
            let d = { (k: String) in CGFloat((m[k] as? NSNumber)?.doubleValue ?? 0) }
            pageSize = CGSize(width: d("vw"), height: d("vh"))
            cardRect = CGRect(x: d("cx"), y: d("cy"), width: d("cw"), height: d("ch"))
            portalRect = d("w") > 0 && d("h") > 0 ? CGRect(x: d("x"), y: d("y"), width: d("w"), height: d("h")) : nil
        case "vr":
            // (no scene shown - a card without 3D: the last card's scene put away, not left standing round the card)
            if int(m["key"]) ?? 0 == 0, frame != nil { frame = nil; frameCount += 1 }
        case "spaceStyles": onSpaceStyles?(m["text"] as? String ?? "")
        case "spaceRequest": onSpaceRequest?(m["style"] as? String ?? "")
        case "sound", "voice", "voicePlace", "voiceStop": onSound?(op, m)
        case "log":
            NSLog("hz page: \(m["text"] as? String ?? "")")
        default: break
        }
    }

    /// a pointer's ray in the scene to the player (PlayerHost.RAY): phase 1 press, 2 release, 3 move, 4 gone
    func ray(_ phase: Int, origin o: SIMD3<Float>, direction d: SIMD3<Float>) {
        webView?.evaluateJavaScript("window.hzNative && hzNative.ray(\(phase),\(o.x),\(o.y),\(o.z),\(d.x),\(d.y),\(d.z))")
    }
    /// the app shows the 3D itself (the card's picture of it is then not drawn) or no longer
    /// the card window shows the 3D in a portal (the view cut out of the page) or the card draws it
    /// the hand pad's stick (-1 to 1, y down) and buttons (bit i: button i+1) to the page (player.html hzHandPad)
    func handPad(_ x: Float, _ y: Float, _ bits: Int) {
        guard let w = webView else { NSLog("hz: hand pad: no page to tell"); return }
        w.evaluateJavaScript("window.hzHandPad ? hzHandPad(\(x),\(y),\(bits)) : 'no hzHandPad'") { r, e in
            if let e { NSLog("hz: hand pad: the page refused it: \(e)") } else if let s = r as? String, s == "no hzHandPad" { NSLog("hz: hand pad: the page has no hzHandPad") }
        }
    }
    /// what the app shows (the styles this device can show, the one shown now) to the player: the spaceStyle3D,
    /// spaceStyleChanged3D; and whether the app plays the sounds placed in 3D itself (in a space)
    func spaceShown(device: [String], current: String, spatial: Bool) {
        webView?.evaluateJavaScript("window.hzNative && (hzNative.setSpatial(\(spatial)), hzNative.spaceShown('\(device.joined(separator: ","))', '\(current)'))")
    }
    func portal(_ on: Bool) { webView?.evaluateJavaScript("window.hzNative && hzNative.portal(\(on))") }
    func showing(_ on: Bool) { webView?.evaluateJavaScript("window.hzNative && hzNative.showing(\(on))") }

    private func int(_ v: Any?) -> Int? { (v as? NSNumber)?.intValue }
    static func bytes(_ v: Any?) -> Data { (v as? String).flatMap { Data(base64Encoded: $0) } ?? Data() }
    static func floats(_ v: Any?) -> [Float] {
        let d = bytes(v)
        return d.withUnsafeBytes { Array($0.bindMemory(to: Float.self)) }
    }
    static func ints(_ v: Any?) -> [Int32] {
        let d = bytes(v)
        return d.withUnsafeBytes { Array($0.bindMemory(to: Int32.self)) }
    }
}

/// 3D boards' videos (VR-SPEC-ja.md §9.6): the page sends a clip's MP4 once, in pieces (videoClip), and which of the scene's
/// textures shows which part of it (videoTexture: all, the left half, the right half); each frame carries the page video's
/// time and whether it plays. The app plays the MP4 itself, muted (the page's video has the sound), in step with the page,
/// and copies each new picture's part into a LowLevelTexture (upside down, as Scene3DRenderer.texture lays the page's
/// pictures, and decoded from sRGB: the Stereo materials read it as a colour texture's linear values).
@MainActor
final class VideoTextures {
    struct Binding: Equatable { let clip: Int; let half: Int; let w: Int; let h: Int }
    final class Clip {
        var parts: [Int: Data] = [:]; var count = 0
        var file: URL?
        var player: AVPlayer?; var output: AVPlayerItemVideoOutput?
        var buffer: CVPixelBuffer?; var bufferVersion = 0
        var pageMs = -1; var playing = false; var lastSeek: CFTimeInterval = 0
    }
    final class Tex {
        let low: LowLevelTexture; let resource: TextureResource; let binding: Binding; var version = -1
        init(low: LowLevelTexture, resource: TextureResource, binding: Binding) { self.low = low; self.resource = resource; self.binding = binding }
    }
    private var clips: [Int: Clip] = [:]
    private var bindings: [Int: Binding] = [:]
    private var textures: [Int: Tex] = [:]
    private let device = MTLCreateSystemDefaultDevice()
    private lazy var queue = device?.makeCommandQueue()
    private var cache: CVMetalTextureCache?
    private var pipeline: MTLComputePipelineState?
    private var said = Set<String>()

    /// whether the texture id is a video's
    func has(_ id: Int) -> Bool { bindings[id] != nil }

    /// the page let go of everything (a new page)
    func reset() {
        for c in clips.values { c.player?.pause(); if let f = c.file { try? FileManager.default.removeItem(at: f) } }
        clips.removeAll(); bindings.removeAll(); textures.removeAll()
    }

    func bind(_ id: Int, clip: Int, half: Int, w: Int, h: Int) {
        let b = Binding(clip: clip, half: half, w: w, h: h)
        if bindings[id] != b { bindings[id] = b; textures[id] = nil }
    }
    func drop(_ id: Int) { bindings[id] = nil; textures[id] = nil }

    /// a piece of a clip's MP4 (index of count, base64): the whole of it written to a file and played
    func piece(clip: Int, index: Int, count: Int, data: Data) {
        let c = clips[clip] ?? Clip()
        clips[clip] = c
        if c.file != nil { return }
        c.count = count; c.parts[index] = data
        guard c.parts.count == count else { return }
        var all = Data()
        for i in 0..<count { all.append(c.parts[i] ?? Data()) }
        c.parts.removeAll()
        let f = FileManager.default.temporaryDirectory.appendingPathComponent("hz-video-\(clip)-\(UUID().uuidString).mp4")
        do { try all.write(to: f) } catch { NSLog("hz: video \(clip) not written: \(error)"); return }
        c.file = f
        let item = AVPlayerItem(url: f)
        let out = AVPlayerItemVideoOutput(pixelBufferAttributes: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
                                                                  kCVPixelBufferMetalCompatibilityKey as String: true])
        item.add(out)
        let p = AVPlayer(playerItem: item)
        p.isMuted = true
        p.actionAtItemEnd = .pause
        c.player = p; c.output = out
        NSLog("hz: video \(clip): \(all.count) bytes, playing in step with the page")
        follow(c)
    }

    /// the page videos' times and play states ("clip:ms:playing;…"; ms -1: the clip closed)
    func pageTimes(_ s: String) {
        for one in s.split(separator: ";") {
            let f = one.split(separator: ":").compactMap { Int($0) }
            guard f.count == 3 else { continue }
            if f[1] < 0 {
                if let c = clips.removeValue(forKey: f[0]) { c.player?.pause(); if let u = c.file { try? FileManager.default.removeItem(at: u) } }
                continue
            }
            let c = clips[f[0]] ?? Clip()
            clips[f[0]] = c
            c.pageMs = f[1]; c.playing = f[2] != 0
            follow(c)
        }
    }
    /// the app's player kept with the page's: playing when it plays, at its time (sought again when a quarter second off)
    private func follow(_ c: Clip) {
        guard let p = c.player, c.pageMs >= 0 else { return }
        let page = Double(c.pageMs) / 1000, own = p.currentTime().seconds
        let now = CACurrentMediaTime()
        if !own.isFinite || abs(own - page) > 0.25, now - c.lastSeek > 0.5 || !c.playing {
            c.lastSeek = now
            p.seek(to: CMTime(seconds: page, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
        }
        if c.playing, p.rate == 0 { p.play() } else if !c.playing, p.rate != 0 { p.pause() }
    }

    /// at each of RealityKit's frames: each clip's newest picture taken, and copied into the textures that show it
    func update() {
        guard !bindings.isEmpty else { return }
        for c in clips.values {
            guard let out = c.output else { continue }
            let t = out.itemTime(forHostTime: CACurrentMediaTime())
            if out.hasNewPixelBuffer(forItemTime: t), let b = out.copyPixelBuffer(forItemTime: t, itemTimeForDisplay: nil) {
                c.buffer = b; c.bufferVersion += 1
            }
        }
        for (id, b) in bindings {
            guard let c = clips[b.clip], let buffer = c.buffer, let t = texture(id) else { continue }
            if t.version == c.bufferVersion { continue }
            t.version = c.bufferVersion
            copy(buffer, half: b.half, into: t)
        }
    }

    /// the texture an id names (made the first time), nil when it is not a video's or cannot be made here
    func resource(_ id: Int) -> TextureResource? { texture(id)?.resource }

    private func texture(_ id: Int) -> Tex? {
        if let t = textures[id] { return t }
        guard let b = bindings[id], b.w > 0, b.h > 0 else { return nil }
        let d = LowLevelTexture.Descriptor(textureType: .type2D, pixelFormat: .rgba16Float, width: b.w, height: b.h, depth: 1,
                                           mipmapLevelCount: 1, textureUsage: [.shaderRead, .shaderWrite])
        do {
            let low = try LowLevelTexture(descriptor: d)
            let t = Tex(low: low, resource: try TextureResource(from: low), binding: b)
            textures[id] = t
            return t
        } catch {
            once("texture", "hz: a video's texture could not be made: \(error)")
            return nil
        }
    }

    private func copy(_ buffer: CVPixelBuffer, half: Int, into t: Tex) {
        guard let device, let queue, let pipe = kernel(device) else { return }
        if cache == nil { CVMetalTextureCacheCreate(nil, nil, device, nil, &cache) }
        guard let cache else { return }
        let w = CVPixelBufferGetWidth(buffer), h = CVPixelBufferGetHeight(buffer)
        var ref: CVMetalTexture?
        guard CVMetalTextureCacheCreateTextureFromImage(nil, cache, buffer, nil, .bgra8Unorm_srgb, w, h, 0, &ref) == kCVReturnSuccess,
              let ref, let src = CVMetalTextureGetTexture(ref), let cb = queue.makeCommandBuffer() else { return }
        let dst = t.low.replace(using: cb)
        guard let enc = cb.makeComputeCommandEncoder() else { return }
        enc.setComputePipelineState(pipe)
        enc.setTexture(src, index: 0); enc.setTexture(dst, index: 1)
        var origin = SIMD2<UInt32>(UInt32(half == 2 ? max(0, w - t.binding.w) : 0), 0)
        enc.setBytes(&origin, length: MemoryLayout<SIMD2<UInt32>>.size, index: 0)
        let g = MTLSize(width: 16, height: 16, depth: 1)
        enc.dispatchThreadgroups(MTLSize(width: (t.binding.w + 15) / 16, height: (t.binding.h + 15) / 16, depth: 1), threadsPerThreadgroup: g)
        enc.endEncoding()
        let kept = Kept(ref)
        cb.addCompletedHandler { _ in _ = kept } // (the video's picture kept until the copy is done)
        cb.commit()
    }

    /// a video picture's Metal texture held by the command buffer's completion (only kept, never used there)
    private final class Kept: @unchecked Sendable { let ref: CVMetalTexture; init(_ ref: CVMetalTexture) { self.ref = ref } }

    /// the copy: the part of the video's picture from origin, upside down (the page's pictures' rows go bottom first here)
    private func kernel(_ device: MTLDevice) -> MTLComputePipelineState? {
        if let pipeline { return pipeline }
        let source = """
        #include <metal_stdlib>
        using namespace metal;
        kernel void hzVideoPart(texture2d<float, access::read> src [[texture(0)]], texture2d<float, access::write> dst [[texture(1)]],
                                constant uint2 &origin [[buffer(0)]], uint2 g [[thread_position_in_grid]]) {
            uint w = dst.get_width(), h = dst.get_height();
            if (g.x >= w || g.y >= h) return;
            uint2 from = uint2(min(origin.x + g.x, src.get_width() - 1), min(h - 1 - g.y, src.get_height() - 1));
            dst.write(float4(src.read(from).rgb, 1.0), g);
        }
        """
        do {
            let lib = try device.makeLibrary(source: source, options: nil)
            guard let f = lib.makeFunction(name: "hzVideoPart") else { return nil }
            pipeline = try device.makeComputePipelineState(function: f)
        } catch { once("kernel", "hz: the video copy could not be made: \(error)") }
        return pipeline
    }

    private func once(_ key: String, _ text: String) { if said.insert(key).inserted { NSLog("%@", text) } }
}
