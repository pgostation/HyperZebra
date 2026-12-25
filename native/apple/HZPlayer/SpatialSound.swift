// The sounds placed in 3D (play "x" at model3D …, Scene3DSound) as spatial audio (REALITYKIT-SPEC-ja.md §5): in a space the
// page hands each new voice to the app (native3d.js) and keeps its own silent; the app plays it from an entity at its node's
// place in the scene, heard as the head turns. Its loudness: the node's soundVolume (0-100) as the gain, louder the nearer
// from 1 m on (RealityKit's rolloff), nothing past its soundRange (checked against the head's place as it moves).
import RealityKit
import AVFoundation
import Foundation

@MainActor
final class SpatialSound {
    /// where the voices go: the scene's root of the space shown now (its coordinates are the scene's)
    var parent: Entity? {
        didSet { if parent !== oldValue { for v in voices.values { parent?.addChild(v.entity) } } }
    }
    /// the viewer's head in the scene, for soundRange (nil: not cut)
    var head: (() -> SIMD3<Float>?)?
    private var samples: [Int: (rate: Double, pcm: [Float])] = [:]
    private var resources: [String: AudioBufferResource] = [:]
    private struct Voice { let entity: Entity; var controller: AudioPlaybackController?; var volume: Float; var range: Float }
    private var voices: [Int: Voice] = [:]

    func handle(_ op: String, _ m: [String: Any]) {
        let int = { (k: String) in (m[k] as? NSNumber)?.intValue ?? 0 }
        let num = { (k: String) in (m[k] as? NSNumber)?.floatValue ?? 0 }
        switch op {
        case "sound":
            samples[int("id")] = ((m["rate"] as? NSNumber)?.doubleValue ?? 22050, Scene3DBridge.floats(m["pcm"]))
        case "voice":
            stop(int("voice"))
            let id = int("id"), loop = m["loop"] as? Bool ?? false
            guard let r = resource(id, loop) else { return }
            let e = Entity()
            e.name = "hz-voice"
            e.components.set(SpatialAudioComponent(gain: 0, directivity: .beam(focus: 0), distanceAttenuation: .rolloff(factor: 1)))
            parent?.addChild(e)
            var v = Voice(entity: e, controller: nil, volume: 100, range: 20)
            v.controller = e.playAudio(r)
            voices[int("voice")] = v
        case "voicePlace":
            guard var v = voices[int("voice")] else { return }
            v.entity.position = SIMD3(num("x"), num("y"), num("z"))
            v.volume = num("volume"); v.range = max(1, num("range"))
            voices[int("voice")] = v
            tune(v)
        case "voiceStop": stop(int("voice"))
        default: break
        }
    }

    /// each frame: the gains for where the head is now (nothing past a node's range)
    func tick() { for v in voices.values { tune(v) } }

    private func tune(_ v: Voice) {
        var db: Double = v.volume <= 0 ? -100 : 20 * log10(Double(v.volume) / 100)
        if let h = head?(), simd_distance(h, v.entity.position) >= v.range { db = -100 }
        if var c = v.entity.components[SpatialAudioComponent.self], abs(c.gain - db) > 0.1 {
            c.gain = db
            v.entity.components.set(c)
        }
    }

    private func stop(_ voice: Int) {
        guard let v = voices.removeValue(forKey: voice) else { return }
        v.controller?.stop()
        v.entity.removeFromParent()
    }

    private func resource(_ id: Int, _ loop: Bool) -> AudioBufferResource? {
        let key = "\(id)-\(loop)"
        if let r = resources[key] { return r }
        guard let s = samples[id], !s.pcm.isEmpty,
              let format = AVAudioFormat(standardFormatWithSampleRate: s.rate, channels: 1),
              let buf = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(s.pcm.count)) else { return nil }
        buf.frameLength = AVAudioFrameCount(s.pcm.count)
        s.pcm.withUnsafeBufferPointer { p in buf.floatChannelData![0].update(from: p.baseAddress!, count: s.pcm.count) }
        do {
            var cfg = AudioBufferResource.Configuration()
            cfg.shouldLoop = loop
            let r = try AudioBufferResource(buffer: buf, configuration: cfg)
            resources[key] = r
            return r
        } catch { NSLog("hz: spatial sound \(id): \(error)"); return nil }
    }
}
