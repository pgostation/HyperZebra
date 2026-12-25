// The card's 3D as RealityKit entities (REALITYKIT-SPEC-ja.md §2): one ModelEntity per draw of the newest frame - its mesh (a
// LowLevelMesh of the draw's index range, its vertices written in place when an animation moves them), its place (the draw
// uniform's world matrix) and a material from the draw uniform - and the frame's lights, ambient (an image-based light of the
// look's sky and ground), fog and particles:
//   - standard: PhysicallyBasedMaterial; unlit and the sky: UnlitMaterial; the other shaders: the ShaderGraph materials of
//     HZShaders.usda made from their graphs (ShaderLibrary, ShaderMaterialX3D), their substitute PBR values until they are loaded
//   - lights: directional, point and spot lights of the scene, their shadows where the scene has them (point lights have none
//     in RealityKit); in the room (mixed) the casters also ground their shadows on the room's surfaces
//   - fog: a share of the fog's colour per draw by its distance from the camera (the GPU's is per pixel)
//   - particles: per emitter one mesh of squares made each frame, facing the viewer's eyes, in the Particle material
// Not drawn the stack's way: the look's grade (tone map, contrast, vignette) and dither, the toon's outline and shadows (one
// light by hand), the shaders' noise (MaterialX's), the material's maps other than the base texture under a shader.
//
// The scene sits in the space as the WebXR VR puts it (xr.js rigOf): the viewer at the main camera, turned by the camera's
// heading only (the horizon level), 1 = 1 m.
import RealityKit

/// The scene's own shapes, the ones a pinch in a space presses (SpaceView's gesture): not the card's attachment
struct SceneTapTarget: Component {}
import Foundation
import CoreGraphics
import Metal
#if os(macOS)
import AppKit
typealias PlatformColor = NSColor
#else
import UIKit
typealias PlatformColor = UIColor
#endif

@MainActor
final class Scene3DRenderer {
    /// placed in the space: the viewer's eyes at the main camera
    let rig = Entity()
    /// the scene's own space (the entities' parent)
    let root = Entity()
    /// the sky and other "sky" draws drawn (full, progressive), or left out so the room shows through (mixed)
    var showSky = false
    /// in the room (mixed): the shapes that cast shadows ground them on the room's surfaces
    var groundShadows = false
    /// where the eyes are above the space's origin (the floor under the viewer) until the head's place is known
    var eyeHeight: Float = 1.5
    /// where the viewer's eyes are in the scene now (the particles face them), nil: the scene's camera
    var viewerEye: SIMD3<Float>?
    /// where the card was put in the space (SpaceView), and for which eye height: kept so the card stays put while the cards
    /// and their cameras change (placed each frame, it moved at every go card, 2026-12-04)
    var cardPlaced: (position: SIMD3<Float>, orientation: simd_quatf, metresPerPixel: Float, eyeHeight: Float)?
    /// the card was put where the 3D view lines up with the 3D round it (false: straight ahead, a card with no 3D)
    var cardPlacedBy3D = false
    /// where the scene goes: an immersive space (the viewer at the camera), behind the card window's portal - the portal's
    /// centre and height in the window's space (m): the camera stands in front of it as far as its field of view spans the
    /// portal's height, so what the portal shows lines up with the card's own picture of the view, in depth - or in a volume
    /// of that size (m), what the camera looks at on the volume's floor
    enum Placement: Equatable {
        case immersive
        case portal(centre: SIMD3<Float>, height: Float)
        case volume(size: SIMD3<Float>)
    }
    var placement: Placement = .immersive

    private struct MeshKey: Hashable { let id: Int; let first: Int; let count: Int }
    /// a draw's mesh: its LowLevelMesh (the whole vertex buffer as WebScene3d sends it, the draw's indices) and the resource
    /// made of it once; a pose writes the vertices in place (the model keeps its resource)
    private final class MeshEntry {
        let low: LowLevelMesh; let resource: MeshResource; var version: Int; let vertexCount: Int
        var bounds: BoundingBox
        init(low: LowLevelMesh, resource: MeshResource, version: Int, vertexCount: Int, bounds: BoundingBox) {
            self.low = low; self.resource = resource; self.version = version; self.vertexCount = vertexCount; self.bounds = bounds
        }
    }
    private var meshCache: [MeshKey: MeshEntry] = [:]
    private var textureCache: [Int: (resource: TextureResource, version: Int)] = [:]
    /// the bridge's drops seen: the caches keep only what the bridge still has (a dropped mesh's buffers were kept for good)
    private var droppedSeen = 0, generationSeen = 0
    private var entities: [ModelEntity] = []
    private var signatures: [Int] = []
    /// each entity's mesh resource: the model and the collision shape are made again only when it changes, a changed material
    /// alone is set in place (a new collision shape a change, many a second, failed to register in the device's renderer -
    /// "Failed to add dependencies of asset …compiledcollisionshape" - and the 3D stood still, 2026-12-03)
    private var meshOf: [ObjectIdentifier?] = []
    /// the box each collision shape was made for (a mesh changed each frame - 05's wave - keeps its box while it fits)
    private var boxes: [(centre: SIMD3<Float>, extents: SIMD3<Float>)?] = []
    /// the entities take pinches (a collision shape and an input target, and the system's hover glow on visionOS): in the
    /// immersive space and the volume; the card window's taps are the page's
    var takesPinches = true
    /// RealityKit's frame tick showing the newest frame, not only SwiftUI's view updates (held here: dropped, it stops)
    var tick: Any?
    /// this view shows the scene now (the card window's portal while the card is in the window, the space's while it is not)
    var active = true
    private var lastFrame = -1
    private var lastSky = false
    private var lastPlacement: Placement = .immersive
    private var lastShaders = false
    /// the background's colour round everything when there is no sky (a sphere seen from inside)
    private let backdrop = ModelEntity()
    private var backdropColour: [Float] = []
    /// a see-through scene's background: the card's picture under its view (Scene3DBridge.under) far behind the 3D, filling
    /// the camera's view there - as big to the eye as the view, so the 3D stands in front of it as on the screen (xr.js
    /// drawUnder); the scene's own transparent background had a black sphere round it, 2026-12-06
    private let underlay = ModelEntity()
    private var underlayVersion = -1
    private var lastUnder = -1
    /// the scene's lights (children of root: they move with the scene)
    private let lightRoot = Entity()
    private var lights: [Entity] = []
    private var lightKinds: [Int] = []
    /// the ambient light as an image-based light (made again when the colours change)
    private let ambientLight = Entity()
    private var ambientKey: [Float] = []
    private var ambientPending = false
    /// the particles: one entity and mesh per emitter
    private var particleEntities: [ModelEntity] = []
    private var particleMeshes: [(low: LowLevelMesh, resource: MeshResource, capacity: Int)?] = []
    private var particleMaterialKey: [Int] = []
    /// (checks) the light's strength: lux a unit of the scene's radiance (-hzLux), the ambient's exponent (-hzAmbient)
    static let luxPerRadiance: Float = arg("-hzLux") ?? 2000
    static let ambientExponent: Float = arg("-hzAmbient") ?? 0
    private static func arg(_ k: String) -> Float? {
        let a = ProcessInfo.processInfo.arguments
        if let i = a.firstIndex(of: k), i + 1 < a.count { return Float(a[i + 1]) }
        return nil
    }

    init() {
        rig.name = "hz-rig"; root.name = "hz-scene"
        rig.addChild(root)
        backdrop.name = "hz-backdrop"
        backdrop.isEnabled = false
        root.addChild(backdrop)
        underlay.name = "hz-under"
        underlay.isEnabled = false
        root.addChild(underlay)
        lightRoot.name = "hz-lights"
        root.addChild(lightRoot)
        ambientLight.name = "hz-ambient"
        root.addChild(ambientLight)
    }

    /// the newest frame shown (nothing done when it is the one shown already)
    func apply(_ bridge: Scene3DBridge) {
        bridge.videos.update() // (the boards' videos' new pictures: their textures change in place)
        let shaders = ShaderLibrary.shared.loaded
        if active, bridge.frame == nil, bridge.frameCount != lastFrame {
            // (no scene now - a card without 3D: what was shown goes)
            lastFrame = bridge.frameCount
            for e in entities { e.isEnabled = false }
            for e in particleEntities { e.isEnabled = false }
            backdrop.isEnabled = false
            underlay.isEnabled = false
            return
        }
        guard active, let f = bridge.frame,
              bridge.frameCount != lastFrame || showSky != lastSky || placement != lastPlacement || shaders != lastShaders
                || bridge.underCount != lastUnder else { return }
        lastFrame = bridge.frameCount; lastSky = showSky; lastPlacement = placement; lastShaders = shaders; lastUnder = bridge.underCount
        if bridge.generation != generationSeen {
            generationSeen = bridge.generation
            meshCache.removeAll(); textureCache.removeAll()
        }
        if bridge.dropped != droppedSeen {
            droppedSeen = bridge.dropped
            meshCache = meshCache.filter { bridge.meshes[$0.key.id] != nil }
            textureCache = textureCache.filter { bridge.textures[$0.key] != nil }
        }
        if f.cam.count >= 7 {
            switch placement {
            case .immersive: root.transform = Transform(matrix: Self.sceneToSpace(cam: f.cam, eyeHeight: eyeHeight))
            case .portal(let c, let h): root.transform = Transform(matrix: Self.sceneToPortal(cam: f.cam, centre: c, height: h))
            case .volume(let size): root.transform = Transform(matrix: Self.sceneToVolume(cam: f.cam, size: size))
            }
        }
        let fu = FrameInfo(f.frameU, cam: f.cam)
        applyLights(fu)
        applyAmbient(fu)
        var sky = false
        let n = f.draws.count / Scene3DBridge.DRAW_INTS
        var used = 0
        let eye = viewerEye ?? fu.eye
        for i in 0..<n {
            let d = Array(f.draws[(i * Scene3DBridge.DRAW_INTS)..<((i + 1) * Scene3DBridge.DRAW_INTS)])
            let at = i * Scene3DBridge.DRAW_FLOATS
            guard at + Self.DRAW_READ <= f.drawU.count else { break }
            let u = Array(f.drawU[at..<(at + Self.DRAW_READ)])
            if u[44] >= 2 && !showSky { continue } // (the sky: the room shows through in mixed)
            if u[44] >= 2 { sky = true }
            let key = MeshKey(id: Int(d[0]), first: Int(d[1]), count: Int(d[2]))
            guard let entry = mesh(key, bridge) else { continue }
            let e: ModelEntity
            if used < entities.count { e = entities[used] } else {
                e = ModelEntity(); entities.append(e); signatures.append(0); meshOf.append(nil); boxes.append(nil); root.addChild(e)
                if takesPinches {
                    e.components.set(InputTargetComponent())
                    e.components.set(SceneTapTarget())
                    #if os(visionOS)
                    e.components.set(HoverEffectComponent())
                    #endif
                }
                e.components.set(ImageBasedLightReceiverComponent(imageBasedLight: ambientLight))
            }
            e.isEnabled = true
            let world = Self.matrix(u, 0)
            let shader = Int(u[61] + 0.5)
            let oldToon = shader == 0 && u[60] > 0.5 && u[44] < 1
            let look = Look(u: u, draw: d, frame: fu, world: world, centre: entry.bounds.center, eye: eye,
                            info: ShaderLibrary.shared.info(oldToon ? 1 : shader, hash: Int(u[89] + 0.5)))
            // (the material made again only when what it reads changed)
            var h = Hasher()
            h.combine(key); h.combine(entry.version)
            for k in 32..<Self.DRAW_READ where k < 60 || k == 61 || k >= 64 { h.combine(u[k]) }
            for k in 3..<Scene3DBridge.DRAW_INTS { h.combine(d[k]) }
            for k in [5, 6, 7, 8, 9, 12] { h.combine(bridge.textures[Int(d[k])]?.version ?? 0) }
            look.hashMoving(into: &h)
            h.combine(shaders)
            let sig = h.finalize()
            if signatures[used] != sig {
                signatures[used] = sig
                let mat = material(look, bridge)
                if meshOf[used] != ObjectIdentifier(entry.resource) || e.model == nil {
                    meshOf[used] = ObjectIdentifier(entry.resource)
                    e.model = ModelComponent(mesh: entry.resource, materials: [mat])
                } else {
                    e.model?.materials = [mat]
                }
                if takesPinches {
                    let b = entry.bounds
                    let near = boxes[used].map { simd_length($0.centre - b.center) < 0.02 && simd_length($0.extents - b.extents) < 0.04 } ?? false
                    if !near {
                        boxes[used] = (b.center, b.extents)
                        e.components.set(CollisionComponent(shapes: [ShapeResource.generateBox(size: max(b.extents, SIMD3(repeating: 0.001))).offsetBy(translation: b.center)]))
                    }
                }
                // shadows: the scene's casters cast them from its lights; in the room they also ground on its surfaces
                let caster = d[10] != 0
                e.components.set(DynamicLightShadowComponent(castsShadow: caster))
                if caster && groundShadows { e.components.set(GroundingShadowComponent(castsShadow: true)) }
                else { e.components.remove(GroundingShadowComponent.self) }
            }
            e.transform = Transform(matrix: world)
            used += 1
        }
        for k in used..<entities.count { entities[k].isEnabled = false }
        // (a see-through scene - transparent: background alpha 0 - has the card's picture behind it, not its colour round it)
        let seeThrough = f.bg.count >= 4 && f.bg[3] < 1
        backdropFor(f, shown: showSky && !sky && !seeThrough)
        underlayFor(f, bridge, shown: showSky && !sky && seeThrough)
        applyParticles(f, fu, bridge)
    }

    /// no sky drawn where the room is not to show: the background colour all round the camera, inside the far plane
    private func backdropFor(_ f: HZFrame, shown: Bool) {
        backdrop.isEnabled = shown && f.bg.count >= 3 && f.cam.count >= 9
        guard backdrop.isEnabled else { return }
        let rgb = Array(f.bg[0..<3])
        if rgb != backdropColour || backdrop.model == nil {
            backdropColour = rgb
            var m = UnlitMaterial(color: PlatformColor(red: CGFloat(rgb[0]), green: CGFloat(rgb[1]), blue: CGFloat(rgb[2]), alpha: 1))
            m.faceCulling = .front // (seen from inside)
            backdrop.model = ModelComponent(mesh: .generateSphere(radius: 1), materials: [m])
        }
        let r = max(1, min(f.cam[8] * 0.9, 900))
        backdrop.transform = Transform(scale: SIMD3(repeating: r), rotation: simd_quatf(), translation: SIMD3(f.cam[0], f.cam[1], f.cam[2]))
    }

    /// the card's picture under a see-through scene: a plane square to the camera far ahead of it (where the backdrop's sphere
    /// would be), as big as the camera's view there; nothing until the page has sent the picture of this scene
    private func underlayFor(_ f: HZFrame, _ bridge: Scene3DBridge, shown: Bool) {
        guard shown, let u = bridge.under, u.key == f.key, f.cam.count >= 10, u.image.width > 0, u.image.height > 0 else {
            underlay.isEnabled = false
            return
        }
        if u.version != underlayVersion || underlay.model == nil {
            guard let tex = try? TextureResource(image: u.image, options: .init(semantic: .color)) else { underlay.isEnabled = false; return }
            underlayVersion = u.version
            let s = MTLSamplerDescriptor()
            s.minFilter = .linear; s.magFilter = .linear; s.sAddressMode = .clampToEdge; s.tAddressMode = .clampToEdge
            var m = UnlitMaterial()
            m.color = .init(tint: .white, texture: MaterialParameters.Texture(tex, sampler: MaterialParameters.Texture.Sampler(s)))
            underlay.model = ModelComponent(mesh: .generatePlane(width: 1, height: 1), materials: [m])
        }
        let q = simd_quatf(ix: f.cam[3], iy: f.cam[4], iz: f.cam[5], r: f.cam[6])
        let r = max(1, min(f.cam[8] * 0.9, 900))
        let ortho = f.cam.count > 10 && f.cam[10] == 1
        let fov = f.cam[9] > 1 ? f.cam[9] : 50
        let h = ortho ? (f.cam.count > 11 && f.cam[11] > 0 ? f.cam[11] : 1) : 2 * r * tan(fov * .pi / 360)
        let w = h * Float(u.image.width) / Float(u.image.height)
        underlay.transform = Transform(scale: SIMD3(w, h, 1), rotation: q, translation: SIMD3(f.cam[0], f.cam[1], f.cam[2]) + q.act(SIMD3(0, 0, -r)))
        underlay.isEnabled = true
    }

    /// where the viewer's head is, in the scene (for a tap's ray)
    func sceneFromSpace(_ p: SIMD3<Float>) -> SIMD3<Float> {
        let m = root.transformMatrix(relativeTo: nil).inverse
        let r = m * SIMD4(p, 1)
        return SIMD3(r.x, r.y, r.z)
    }

    // MARK: the frame uniform

    /// what the frame uniform (Shading3DWgsl.frameUniform) says: the camera, the lights, the ambient, the fog, the look
    struct FrameInfo {
        struct Light { var kind: Int; var vec: SIMD3<Float>; var radiance: SIMD3<Float>; var range: Float; var spotDir: SIMD3<Float>; var cosOuter: Float; var cosInner: Float; var shadow: Bool }
        var eye = SIMD3<Float>(0, 0, 0), fwd = SIMD3<Float>(0, 0, -1), right = SIMD3<Float>(1, 0, 0)
        var ortho = false
        var lights: [Light] = []
        var ambient = SIMD3<Float>(repeating: 0.2)
        var fog = false, fogColour = SIMD3<Float>(0, 0, 0), fogNear: Float = 0, fogFar: Float = 1
        var sky = SIMD3<Float>(1, 1, 1), ground = SIMD3<Float>(1, 1, 1)
        var time: Float = 0
        static let LOOK_AT = 155 * 4

        init(_ u: [Float], cam: [Float]) {
            if u.count < 40 {
                if cam.count >= 7 {
                    eye = SIMD3(cam[0], cam[1], cam[2])
                    let q = simd_quatf(ix: cam[3], iy: cam[4], iz: cam[5], r: cam[6])
                    fwd = q.act(SIMD3(0, 0, -1)); right = q.act(SIMD3(1, 0, 0))
                }
                return
            }
            eye = SIMD3(u[16], u[17], u[18]); ortho = u[19] > 0.5
            fwd = SIMD3(u[20], u[21], u[22]); right = SIMD3(u[31], u[34], u[35])
            ambient = SIMD3(u[24], u[25], u[26])
            fog = u[27] > 0.5; fogColour = SIMD3(u[28], u[29], u[30]); fogNear = u[32]; fogFar = u[33]
            let count = min(16, Int(u[23]))
            for i in 0..<max(0, count) {
                let o = (9 + i * 4) * 4
                guard o + 15 < u.count else { break }
                lights.append(Light(kind: Int(u[o + 3] + 0.5), vec: SIMD3(u[o], u[o + 1], u[o + 2]), radiance: SIMD3(u[o + 4], u[o + 5], u[o + 6]),
                                    range: u[o + 7], spotDir: SIMD3(u[o + 8], u[o + 9], u[o + 10]), cosOuter: u[o + 11], cosInner: u[o + 12],
                                    shadow: u[o + 13] >= 0))
            }
            let lk = Self.LOOK_AT
            if u.count > lk + 14 {
                time = u[lk + 7]
                sky = SIMD3(u[lk + 8], u[lk + 9], u[lk + 10]); ground = SIMD3(u[lk + 12], u[lk + 13], u[lk + 14])
            }
        }

        /// the fog's share at a distance from the camera
        func fogShare(at p: SIMD3<Float>) -> Float {
            guard fog, fogFar > fogNear else { return 0 }
            let dist = ortho ? simd_dot(p - eye, fwd) : simd_length(p - eye)
            return max(0, min(1, (dist - fogNear) / (fogFar - fogNear)))
        }

        /// the light the toon shader takes by hand: the strongest (toward it from p, its radiance)
        func keyLight(at p: SIMD3<Float>) -> (dir: SIMD3<Float>, radiance: SIMD3<Float>) {
            var best: (SIMD3<Float>, SIMD3<Float>)? = nil
            var most: Float = -1
            for l in lights {
                var dir = l.vec, rad = l.radiance
                if l.kind > 0 {
                    let to = l.vec - p, d2 = max(simd_length_squared(to), 1e-4)
                    dir = simd_normalize(to); rad = l.radiance / d2
                }
                let s = rad.x + rad.y + rad.z
                if s > most { most = s; best = (dir, rad) }
            }
            return best ?? (SIMD3(0, 1, 0), SIMD3(repeating: 0))
        }
    }

    /// the scene's lights as RealityKit lights (made again only when a light's kind changes)
    private func applyLights(_ fu: FrameInfo) {
        let kinds = fu.lights.map { $0.kind * 2 + ($0.shadow ? 1 : 0) }
        if kinds != lightKinds {
            for e in lights { e.removeFromParent() }
            lights = kinds.map { _ in let e = Entity(); lightRoot.addChild(e); return e }
            lightKinds = kinds
        }
        for (i, l) in fu.lights.enumerated() {
            let e = lights[i]
            let peak = max(l.radiance.x, l.radiance.y, l.radiance.z)
            let colour = peak > 0 ? Self.colour(l.radiance.x / peak, l.radiance.y / peak, l.radiance.z / peak) : PlatformColor.black
            // (the scene's lights give radiance x n.l with no 1/π: a unit of it is luxPerRadiance lux from a directional light,
            // and a point or spot light that bright at 1 m - lumens over 4π sr)
            let lux = peak * Self.luxPerRadiance
            // (a scene made smaller - the volume, the portal - has its lights nearer in metres: as bright at the same places of
            // the scene, a point or spot light k² as strong and reaching k as far)
            let k = max(1e-3, root.scale.x), near = lux * 4 * .pi * k * k
            switch l.kind {
            case 0:
                e.components.set(DirectionalLightComponent(color: colour, intensity: lux))
                if l.shadow { e.components.set(DirectionalLightComponent.Shadow(maximumDistance: 30 * k, depthBias: 2)) }
                e.orientation = Self.facing(-l.vec)
            case 1:
                e.components.set(PointLightComponent(color: colour, intensity: near, attenuationRadius: (l.range > 0 ? l.range : 60) * k))
                e.position = l.vec
            default:
                let outer = acos(max(-1, min(1, l.cosOuter))) * 180 / .pi, inner = acos(max(-1, min(1, l.cosInner))) * 180 / .pi
                let c = SpotLightComponent(color: colour, intensity: near, innerAngleInDegrees: min(inner, outer) * 2,
                                           outerAngleInDegrees: outer * 2, attenuationRadius: (l.range > 0 ? l.range : 60) * k)
                e.components.set(c)
                if l.shadow { e.components.set(SpotLightComponent.Shadow()) }
                e.position = l.vec
                e.orientation = Self.facing(l.spotDir)
            }
        }
    }

    /// a turn putting -z along d
    static func facing(_ d: SIMD3<Float>) -> simd_quatf {
        let l = simd_length(d)
        guard l > 1e-6 else { return simd_quatf() }
        return simd_quatf(from: SIMD3(0, 0, -1), to: d / l)
    }

    /// the ambient light (Look3D: from the sky above, the ground below) as an image-based light all the draws receive
    private func applyAmbient(_ fu: FrameInfo) {
        let key = [fu.ambient.x, fu.ambient.y, fu.ambient.z, fu.sky.x, fu.sky.y, fu.sky.z, fu.ground.x, fu.ground.y, fu.ground.z]
        if key == ambientKey || ambientPending { return }
        ambientKey = key
        ambientPending = true
        let top = fu.ambient * fu.sky, bottom = fu.ambient * fu.ground
        Task { @MainActor in
            defer { ambientPending = false }
            guard let img = Self.equirect(top: top, bottom: bottom) else { return }
            do {
                let env = try await EnvironmentResource(equirectangular: img, withName: nil)
                ambientLight.components.set(ImageBasedLightComponent(source: .single(env), intensityExponent: Self.ambientExponent))
            } catch { NSLog("hz: ambient light: \(error)") }
        }
    }

    /// a 64x32 equirectangular picture (linear, float) from the colour above to the one below, by the direction's height
    static func equirect(top: SIMD3<Float>, bottom: SIMD3<Float>) -> CGImage? {
        let w = 64, h = 32
        var px = [Float](repeating: 1, count: w * h * 4)
        for y in 0..<h {
            let ny = cos(Float.pi * (Float(y) + 0.5) / Float(h)) // (1 straight up … -1 straight down)
            let c = bottom + (top - bottom) * (0.5 + 0.5 * ny)
            for x in 0..<w { let o = (y * w + x) * 4; px[o] = c.x; px[o + 1] = c.y; px[o + 2] = c.z }
        }
        let data = px.withUnsafeBufferPointer { Data(buffer: $0) } as CFData
        guard let p = CGDataProvider(data: data), let space = CGColorSpace(name: CGColorSpace.extendedLinearSRGB) else { return nil }
        return CGImage(width: w, height: h, bitsPerComponent: 32, bitsPerPixel: 128, bytesPerRow: w * 16, space: space,
                       bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.floatComponents.rawValue | CGBitmapInfo.byteOrder32Little.rawValue),
                       provider: p, decode: nil, shouldInterpolate: true, intent: .defaultIntent)
    }

    // MARK: meshes, textures, materials

    private func mesh(_ key: MeshKey, _ bridge: Scene3DBridge) -> MeshEntry? {
        guard let m = bridge.meshes[key.id] else { return nil }
        let vf = Scene3DBridge.VERTEX_FLOATS, count = m.vertices.count / vf
        if let c = meshCache[key] {
            if c.version == m.version { return c }
            if c.vertexCount == count {
                // (a pose: the same vertices moved, written into the mesh the model already has)
                c.low.withUnsafeMutableBytes(bufferIndex: 0) { raw in m.vertices.withUnsafeBytes { raw.copyMemory(from: $0) } }
                c.bounds = Self.bounds(m.vertices, count)
                c.low.parts.replaceAll([LowLevelMesh.Part(indexCount: key.count, topology: .triangle, bounds: c.bounds)])
                c.version = m.version
                return c
            }
        }
        guard count > 0, key.first >= 0, key.count > 0, key.first + key.count <= m.indices.count else { return nil }
        var desc = LowLevelMesh.Descriptor()
        desc.vertexAttributes = [
            .init(semantic: .position, format: .float3, offset: 0),
            .init(semantic: .normal, format: .float3, offset: 12),
            .init(semantic: .uv0, format: .float2, offset: 24),
            .init(semantic: .tangent, format: .float3, offset: 32),
        ]
        desc.vertexLayouts = [.init(bufferIndex: 0, bufferStride: vf * 4)]
        desc.vertexCapacity = count
        desc.indexCapacity = key.count
        desc.indexType = .uint32
        guard let low = try? LowLevelMesh(descriptor: desc) else { return nil }
        low.withUnsafeMutableBytes(bufferIndex: 0) { raw in m.vertices.withUnsafeBytes { raw.copyMemory(from: $0) } }
        low.withUnsafeMutableIndices { raw in
            m.indices.withUnsafeBufferPointer { src in
                raw.copyMemory(from: UnsafeRawBufferPointer(rebasing: UnsafeRawBufferPointer(src)[(key.first * 4)..<((key.first + key.count) * 4)]))
            }
        }
        let b = Self.bounds(m.vertices, count)
        low.parts.replaceAll([LowLevelMesh.Part(indexCount: key.count, topology: .triangle, bounds: b)])
        guard let r = try? MeshResource(from: low) else { return nil }
        let e = MeshEntry(low: low, resource: r, version: m.version, vertexCount: count, bounds: b)
        meshCache[key] = e
        return e
    }

    static func bounds(_ v: [Float], _ count: Int) -> BoundingBox {
        var lo = SIMD3<Float>(repeating: .greatestFiniteMagnitude), hi = SIMD3<Float>(repeating: -.greatestFiniteMagnitude)
        v.withUnsafeBufferPointer { p in
            for i in 0..<count {
                let o = i * Scene3DBridge.VERTEX_FLOATS
                let q = SIMD3(p[o], p[o + 1], p[o + 2])
                lo = simd_min(lo, q); hi = simd_max(hi, q)
            }
        }
        return count > 0 ? BoundingBox(min: lo, max: hi) : BoundingBox()
    }

    private func texture(_ id: Int, _ bridge: Scene3DBridge) -> TextureResource? {
        if id > 0, bridge.videos.has(id) { return bridge.videos.resource(id) } // (a board's video: VideoTextures)
        guard id > 0, let t = bridge.textures[id], t.width > 0, t.height > 0, t.argb.count >= t.width * t.height else { return nil }
        if let c = textureCache[id], c.version == t.version { return c.resource }
        // ARGB ints: in memory B, G, R, A (little-endian) = 32-bit little-endian with alpha first, not premultiplied. The rows go
        // bottom first: glTF's v runs down the picture and RealityKit's up, so the meshes' uv go as they are
        var rows = [UInt32](repeating: 0, count: t.width * t.height)
        t.argb.withUnsafeBufferPointer { src in
            rows.withUnsafeMutableBufferPointer { dst in
                for y in 0..<t.height {
                    let from = (t.height - 1 - y) * t.width
                    for x in 0..<t.width { dst[y * t.width + x] = src[from + x] }
                }
            }
        }
        let data = rows.withUnsafeBufferPointer { Data(buffer: $0) } as CFData
        guard let provider = CGDataProvider(data: data),
              let cg = CGImage(width: t.width, height: t.height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: t.width * 4,
                               space: CGColorSpace(name: CGColorSpace.sRGB)!,
                               bitmapInfo: CGBitmapInfo(rawValue: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.first.rawValue),
                               provider: provider, decode: nil, shouldInterpolate: t.smooth, intent: .defaultIntent),
              let r = try? TextureResource(image: cg, options: .init(semantic: .color)) else { return nil }
        textureCache[id] = (r, t.version)
        return r
    }

    /// the floats of a draw's uniform read (Shading3DWgsl.drawUniform's DRAW_VEC4S·4, then the shader's substitute PBR values
    /// WebScene3d puts after them: Shaders3D.substitute, then a stack shader's text hash: Shaders3D.textHash)
    static let DRAW_READ = 90

    /// what a draw's material reads: its uniform, its draw ints, its shader (nil: standard, or one this app does not have),
    /// and what the frame gives it (the fog's share, the scene's time, the viewer's eyes, the toon light - all in the scene)
    private struct Look {
        let u: [Float]; let d: [Int32]
        let shader: Int; let toonSteps: Float
        let info: ShaderInfo?
        let fog: Float; let fogColour: SIMD3<Float>
        let time: Float
        let eye: SIMD3<Float>; let camRight: SIMD3<Float>; let camForward: SIMD3<Float>
        let keyDir: SIMD3<Float>; let keyRadiance: SIMD3<Float>; let ambient: SIMD3<Float>
        init(u: [Float], draw d: [Int32], frame fu: FrameInfo, world: simd_float4x4, centre: SIMD3<Float>, eye: SIMD3<Float>, info: ShaderInfo?) {
            self.u = u; self.d = d; self.info = info
            shader = Int(u[61] + 0.5); toonSteps = u[60]
            let c4 = world * SIMD4(centre, 1)
            let c = SIMD3(c4.x, c4.y, c4.z)
            fog = u[44] >= 2 ? 0 : fu.fogShare(at: c)
            fogColour = fu.fogColour
            time = fu.time
            self.eye = eye; camRight = fu.right; camForward = fu.fwd
            let key = fu.keyLight(at: c)
            keyDir = key.dir; keyRadiance = key.radiance
            ambient = fu.ambient * (fu.sky + fu.ground) * 0.5
        }
        /// the material's own toon steps (no shader): drawn with the toon shader's graph, hard steps, no rim
        var oldToon: Bool { shader == 0 && toonSteps > 0.5 && u[44] < 1 }
        /// how the shader lights it: 0 pbr, 1 unlit, 2 toon, 3 add (Shading3DWgsl's D.v[15].z)
        var lighting: Int { oldToon ? 2 : Int(u[62] + 0.5) }
        /// its substitute PBR values (base, alpha, emissive, metallic, roughness: Shaders3D.substitute; nil: none sent)
        var substitute: (base: SIMD3<Float>, alpha: Float, emissive: SIMD3<Float>, metallic: Float, roughness: Float)? {
            guard shader != 0, u.count >= 89, u[80] >= 0 else { return nil }
            return (SIMD3(u[80], u[81], u[82]), u[83], SIMD3(u[84], u[85], u[86]), u[87], u[88])
        }
        /// what changes as things move: the fog; what the shader reads of the time, the eyes, the camera, the light and the
        /// draw's place (each frame only for those that read it)
        func hashMoving(into h: inout Hasher) {
            h.combine(Int(fog * 64))
            guard let i = info else { return }
            if i.moving { h.combine(time) }
            if i.reads("eye") { for k in 0..<3 { h.combine(Int(eye[k] * 100)) } }
            if i.reads("camera") { for k in 0..<3 { h.combine(Int(camRight[k] * 256)); h.combine(Int(camForward[k] * 256)) } }
            if i.reads("light") { for k in 0..<3 { h.combine(Int(keyDir[k] * 64)) }; h.combine(keyRadiance.x); h.combine(ambient.x) }
            if i.reads("world") || i.reads("normal") || i.reads("inverse") { for k in 0..<16 { h.combine(u[k]) } }
        }
    }

    private func sampler(_ id: Int, _ bridge: Scene3DBridge) -> MaterialParameters.Texture.Sampler {
        guard let t = bridge.textures[id] else { return MaterialParameters.Texture.Sampler() }
        let s = MTLSamplerDescriptor()
        s.minFilter = t.smooth ? .linear : .nearest; s.magFilter = t.smooth ? .linear : .nearest; s.mipFilter = t.smooth ? .linear : .notMipmapped
        s.sAddressMode = t.repeats ? .repeat : .clampToEdge; s.tAddressMode = t.repeats ? .repeat : .clampToEdge
        return MaterialParameters.Texture.Sampler(s)
    }

    private func material(_ k: Look, _ bridge: Scene3DBridge) -> any RealityKit.Material {
        let u = k.u, d = k.d
        let alpha = u[35]
        let texID = Int(d[5])
        let tex = texture(texID, bridge)
        let blended = d[11] != 0 || u[53] != 0
        let cutout = u[45] != 0
        let texParam = tex.map { MaterialParameters.Texture($0, sampler: sampler(texID, bridge)) }
        // (faces: one side when the draw culls - the other when its world mirrors them - else both)
        let culling: MaterialParameterTypes.FaceCulling = d[3] == 0 ? .none : (d[4] != 0 ? .front : .back)
        let fogKeep = 1 - k.fog
        let sub = k.substitute
        // a picture for each eye (VR-SPEC-ja.md §9): the standard material's look, the right eye its own texture
        if k.shader == 0 && !k.oldToon, let tex, let right = texture(Int(d[12]), bridge),
           let m = stereo(k, left: tex, right: right, blended: blended, cutout: cutout, lit: u[44] < 1) {
            var g = m
            g.faceCulling = u[44] >= 2 ? .none : culling
            return g
        }
        if u[44] >= 1 && (k.shader == 0 || k.lighting == 0 || k.lighting == 2) {
            // unlit (1) and the sky (2); a shader lit by the scene's light drawn unlit: its substitute colour
            var m = UnlitMaterial()
            let c = (sub?.base ?? SIMD3(u[32], u[33], u[34])) * fogKeep + k.fogColour * k.fog
            m.color = .init(tint: Self.colour(c.x, c.y, c.z), texture: texParam)
            if blended { m.blending = .transparent(opacity: .init(floatLiteral: sub?.alpha ?? alpha)) }
            if cutout { m.opacityThreshold = u[43] }
            m.faceCulling = u[44] >= 2 ? .none : culling
            return m
        }
        if k.shader != 0 || k.oldToon, let m = graph(k, tex: tex, bridge: bridge, blended: blended, cutout: cutout) {
            var g = m
            g.faceCulling = culling
            return g
        }
        // (no graph - not loaded yet, or one this app does not have: the shader's substitute PBR values)
        let seeThrough = blended || (k.info?.seeThrough ?? false)
        // (an added one, lighting 3, fades out in the fog: its opacity less, not the fog's colour - Shading3D.shade)
        let fades = k.lighting == 3
        let base = (sub?.base ?? SIMD3(u[32], u[33], u[34])) * (fades ? 1 : fogKeep)
        let em = (sub?.emissive ?? SIMD3(u[36], u[37], u[38])) * (fades ? 1 : fogKeep) + (fades ? .zero : k.fogColour * k.fog)
        let opacity = (sub?.alpha ?? alpha) * (fades ? fogKeep : 1)
        if k.lighting == 1 || k.lighting == 3 {
            var m = UnlitMaterial()
            let c = base + em
            m.color = .init(tint: Self.colour(c.x, c.y, c.z), texture: texParam)
            if seeThrough { m.blending = .transparent(opacity: .init(floatLiteral: k.lighting == 3 ? opacity * 0.6 : opacity)) }
            if cutout { m.opacityThreshold = u[43] }
            m.faceCulling = culling
            return m
        }
        var m = PhysicallyBasedMaterial()
        m.baseColor = .init(tint: Self.colour(base.x, base.y, base.z), texture: texParam)
        m.metallic = .init(floatLiteral: sub?.metallic ?? u[39])
        m.roughness = .init(floatLiteral: max(0.04, sub?.roughness ?? u[40]))
        if em.x > 0 || em.y > 0 || em.z > 0 {
            m.emissiveColor = .init(color: Self.colour(em.x, em.y, em.z))
            m.emissiveIntensity = 1
        }
        if seeThrough { m.blending = .transparent(opacity: .init(floatLiteral: opacity)) }
        if cutout { m.opacityThreshold = u[43] }
        m.faceCulling = culling
        return m
    }

    /// the stereo material of HZShaders.usda (ShaderMaterialX3D.stereo: Stereo, StereoLit, and their …Blend; nil: not loaded):
    /// the left eye (and a flat view) the draw's base texture, the right eye its right one
    private func stereo(_ k: Look, left: TextureResource, right: TextureResource, blended: Bool, cutout: Bool, lit: Bool) -> ShaderGraphMaterial? {
        let u = k.u
        let name = "Stereo" + (lit ? "Lit" : "") + (blended || cutout ? "Blend" : "")
        return ShaderLibrary.shared.make(name) { m in
            func v3(_ v: SIMD3<Float>) -> MaterialParameters.Value { .simd3Float(v) }
            m.put("BaseColor", value: v3(SIMD3(u[32], u[33], u[34])))
            m.put("Opacity", value: .float(blended ? u[35] : 1))
            m.put("BaseTexture", value: .textureResource(left))
            m.put("RightTexture", value: .textureResource(right))
            m.put("Emissive", value: v3(SIMD3(u[36], u[37], u[38])))
            m.put("Cutoff", value: .float(cutout ? u[43] : 0))
            m.put("Fog", value: .float(k.fog))
            m.put("FogColour", value: v3(k.fogColour))
            m.put("UvOffset", value: .simd2Float(SIMD2(u[58], u[59])))
            if lit {
                m.put("Metallic", value: .float(u[39]))
                m.put("Roughness", value: .float(max(0.04, u[40])))
            }
        }
    }

    /// a ShaderGraph material of HZShaders.usda for the draw's shader (nil: not loaded, or one the file does not have), its
    /// inputs set as ShaderMaterialX3D describes them
    private func graph(_ k: Look, tex: TextureResource?, bridge: Scene3DBridge, blended: Bool, cutout: Bool) -> ShaderGraphMaterial? {
        let u = k.u, d = k.d
        guard let info = k.info, let white = ShaderLibrary.shared.white else { return nil }
        let name = (blended || cutout) && info.blend != nil ? info.blend! : info.material
        let texture = tex ?? white
        return ShaderLibrary.shared.make(name) { m in
            func v3(_ v: SIMD3<Float>) -> MaterialParameters.Value { .simd3Float(v) }
            m.put("BaseColor", value: v3(SIMD3(u[32], u[33], u[34])))
            m.put("Opacity", value: .float(u[35]))
            m.put("BaseTexture", value: .textureResource(texture))
            m.put("Emissive", value: v3(SIMD3(u[36], u[37], u[38])))
            m.put("Metallic", value: .float(u[39]))
            m.put("Roughness", value: .float(max(0.04, u[40])))
            m.put("Cutoff", value: .float(cutout ? u[43] : 0))
            m.put("Fog", value: .float(k.fog))
            m.put("FogColour", value: v3(k.fogColour))
            m.put("UvOffset", value: .simd2Float(SIMD2(u[58], u[59])))
            if info.moving { m.put("Time", value: .float(k.time)) }
            if k.oldToon {
                // (the material's old toon style: its steps, hard, unlit in the shadow, no rim)
                let old: [String: Float] = ["steps": k.toonSteps, "softness": 0.0001, "highlight": 0, "rim": 0]
                for p in info.params { m.put(p, value: .float(old[p] ?? 0)) }
                if let c = info.colour { m.put(c, value: v3(.zero)) }
            } else {
                for (i, p) in info.params.enumerated() where i < 12 { m.put(p, value: .float(u[64 + i])) }
                if let c = info.colour { m.put(c, value: v3(SIMD3(u[76], u[77], u[78]))) }
            }
            // the draw's world matrix (column-major u[0..15]) by its rows, its normal matrix (u[16..31]), its 3x3's inverse
            if info.reads("world") {
                for r in 0..<3 { m.put("WorldRow\(r)", value: v3(SIMD3(u[r], u[4 + r], u[8 + r]))) }
                m.put("WorldOffset", value: v3(SIMD3(u[12], u[13], u[14])))
            }
            if info.reads("normal") {
                for r in 0..<3 { m.put("NormalRow\(r)", value: v3(SIMD3(u[16 + r], u[20 + r], u[24 + r]))) }
            }
            if info.reads("inverse") {
                let w = simd_float3x3(SIMD3(u[0], u[1], u[2]), SIMD3(u[4], u[5], u[6]), SIMD3(u[8], u[9], u[10]))
                let inv = abs(simd_determinant(w)) > 1e-12 ? w.inverse : matrix_identity_float3x3
                for r in 0..<3 { m.put("InverseRow\(r)", value: v3(SIMD3(inv[0][r], inv[1][r], inv[2][r]))) }
            }
            if info.reads("eye") { m.put("Eye", value: v3(k.eye)) }
            if info.reads("camera") {
                m.put("CamRight", value: v3(k.camRight))
                m.put("CamUp", value: v3(simd_cross(k.camRight, k.camForward)))
                m.put("CamForward", value: v3(k.camForward))
            }
            if info.reads("light") {
                m.put("LightDir", value: v3(k.keyDir))
                m.put("LightColour", value: v3(k.keyRadiance))
                m.put("Ambient", value: v3(k.ambient))
            }
            // the material's other textures a graph reads (white when the draw has none)
            for (slot, input) in ["MetallicRoughnessTexture", "NormalTexture", "OcclusionTexture", "EmissiveTexture"].enumerated() where info.reads(input) {
                m.put(input, value: .textureResource(self.texture(Int(d[6 + slot]), bridge) ?? white))
            }
        }
    }

    // MARK: particles

    /// the particles (PARTICLE-3D-SPEC-ja.md §6.2, Shading3DWgsl's vsParticle): per emitter a mesh of squares toward the
    /// viewer's eyes (up the world's up), long along their velocity, flat on the ground or upright, each with its colour
    /// (sRGB to linear, times the emitter's light, fogged by its distance) and its picture's cell
    private func applyParticles(_ f: HZFrame, _ fu: FrameInfo, _ bridge: Scene3DBridge) {
        let sets = f.partDraws.count / 6
        let pf = 12
        var used = 0
        let eye = viewerEye ?? fu.eye
        for k in 0..<sets {
            let o = k * 6
            let first = Int(f.partDraws[o]), count = Int(f.partDraws[o + 1]), added = f.partDraws[o + 2] != 0
            let picture = Int(f.partDraws[o + 4]), slot = Int(f.partDraws[o + 5])
            let uo = slot * Scene3DBridge.DRAW_FLOATS
            guard count > 0, (first + count) * pf <= f.parts.count, uo + 12 <= f.drawU.count else { continue }
            let cols = max(f.drawU[uo], 1), rows = max(f.drawU[uo + 1], 1), facing = Int(f.drawU[uo + 2] + 0.5), inset = f.drawU[uo + 3]
            let light = SIMD3(f.drawU[uo + 4], f.drawU[uo + 5], f.drawU[uo + 6])
            let ownEye = f.drawU[uo + 11] > 0.5 ? SIMD3(f.drawU[uo + 8], f.drawU[uo + 9], f.drawU[uo + 10]) : nil
            let faceEye = ownEye ?? eye
            // (4 corners a particle: position, uv, colour rg, colour ba)
            let stride = 9
            var verts = [Float](repeating: 0, count: count * 4 * stride)
            var lo = SIMD3<Float>(repeating: .greatestFiniteMagnitude), hi = SIMD3<Float>(repeating: -.greatestFiniteMagnitude)
            f.parts.withUnsafeBufferPointer { p in
                for j in 0..<count {
                    let q = (first + j) * pf
                    let pos = SIMD3(p[q], p[q + 1], p[q + 2]), vel = SIMD3(p[q + 3], p[q + 4], p[q + 5])
                    let size = p[q + 6], turn = p[q + 7]
                    let bits = p[q + 8].bitPattern
                    let cell = Float(Int(p[q + 9] + 0.5)), show = p[q + 10], dist = p[q + 11]
                    var rgb = SIMD3(Self.toLinear(Float(bits & 255) / 255), Self.toLinear(Float(bits >> 8 & 255) / 255), Self.toLinear(Float(bits >> 16 & 255) / 255)) * light
                    var a = Float(bits >> 24) / 255 * show
                    if fu.fog && fu.fogFar > fu.fogNear {
                        let s = max(0, min(1, (dist - fu.fogNear) / (fu.fogFar - fu.fogNear)))
                        // (an added one fades out, with what it covers: ShaderMaterialX3D.particle)
                        if added { a *= 1 - s } else { rgb += (fu.fogColour - rgb) * s }
                    }
                    let half = size * 0.5
                    var t: SIMD3<Float>
                    if fu.ortho && ownEye == nil { t = -fu.fwd } else {
                        t = faceEye - pos
                        let l = simd_length(t)
                        t = l > 1e-6 ? t / l : -fu.fwd
                    }
                    var ax = SIMD3<Float>(half, 0, 0), bx = SIMD3<Float>(0, half, 0)
                    var done = false
                    if facing == 2 { // flat on the ground, turned round y
                        let c = cos(turn), s = sin(turn)
                        ax = SIMD3(c, 0, -s) * half; bx = -SIMD3(s, 0, c) * half
                        done = true
                    }
                    if facing == 1 {
                        let sp = simd_length(vel)
                        if sp > 1e-4 {
                            let along = vel / sp
                            var side = simd_cross(along, t)
                            let sl = simd_length(side)
                            if sl > 1e-4 { side /= sl; ax = side * half; bx = along * (half * (1 + turn * sp)); done = true }
                        }
                    }
                    if !done {
                        var r = SIMD3<Float>(t.z, 0, -t.x)
                        var rl = simd_length(r)
                        if rl < 1e-3 { r = fu.right; rl = simd_length(r) }
                        r /= max(rl, 1e-6)
                        var up = simd_cross(t, r)
                        if facing == 3 { up = SIMD3(0, 1, 0) }
                        let tn = facing == 0 ? turn : 0
                        let c = cos(tn), s = sin(tn)
                        ax = (r * c + up * s) * half; bx = (up * c - r * s) * half
                    }
                    let cy = min(floor(cell / cols), rows - 1), cx = cell - floor(cell / cols) * cols
                    for (ci, corner) in [SIMD2<Float>(0, 0), SIMD2(1, 0), SIMD2(0, 1), SIMD2(1, 1)].enumerated() {
                        let sx = corner.x * 2 - 1, sy = 1 - corner.y * 2
                        let wp = pos + ax * sx + bx * sy
                        lo = simd_min(lo, wp); hi = simd_max(hi, wp)
                        let uv = (SIMD2(cx, cy) + SIMD2(repeating: inset) + corner * (1 - 2 * inset)) / SIMD2(cols, rows)
                        let v = (j * 4 + ci) * stride
                        verts[v] = wp.x; verts[v + 1] = wp.y; verts[v + 2] = wp.z
                        verts[v + 3] = uv.x; verts[v + 4] = uv.y
                        verts[v + 5] = rgb.x; verts[v + 6] = rgb.y; verts[v + 7] = rgb.z; verts[v + 8] = a
                    }
                }
            }
            let e: ModelEntity
            if used < particleEntities.count { e = particleEntities[used] } else {
                e = ModelEntity(); e.name = "hz-particles"
                particleEntities.append(e); particleMeshes.append(nil); particleMaterialKey.append(0)
                root.addChild(e)
            }
            e.isEnabled = true
            // the mesh grows (doubling) as the emitter needs; its squares written each frame
            var entry = particleMeshes[used]
            if entry == nil || entry!.capacity < count {
                let cap = max(64, entry.map { $0.capacity * 2 } ?? 64, count)
                var desc = LowLevelMesh.Descriptor()
                desc.vertexAttributes = [
                    .init(semantic: .position, format: .float3, offset: 0),
                    .init(semantic: .uv0, format: .float2, offset: 12),
                    .init(semantic: .uv1, format: .float2, offset: 20),
                    .init(semantic: .uv2, format: .float2, offset: 28),
                ]
                desc.vertexLayouts = [.init(bufferIndex: 0, bufferStride: stride * 4)]
                desc.vertexCapacity = cap * 4
                desc.indexCapacity = cap * 6
                desc.indexType = .uint32
                guard let low = try? LowLevelMesh(descriptor: desc) else { continue }
                low.withUnsafeMutableIndices { raw in
                    let ix = raw.bindMemory(to: UInt32.self)
                    for j in 0..<cap {
                        let b = UInt32(j * 4)
                        for (t, v) in [b, b + 2, b + 1, b + 1, b + 2, b + 3].enumerated() { ix[j * 6 + t] = v }
                    }
                }
                guard let r = try? MeshResource(from: low) else { continue }
                entry = (low, r, cap)
                particleMeshes[used] = entry
                e.model = nil
            }
            guard let pm = entry else { continue }
            pm.low.withUnsafeMutableBytes(bufferIndex: 0) { raw in verts.withUnsafeBytes { raw.copyMemory(from: $0) } }
            let bb = count > 0 ? BoundingBox(min: lo, max: hi) : BoundingBox()
            pm.low.parts.replaceAll([LowLevelMesh.Part(indexCount: count * 6, topology: .triangle, bounds: bb)])
            var mh = Hasher(); mh.combine(picture); mh.combine(bridge.textures[picture]?.version ?? 0); mh.combine(added)
            mh.combine(ShaderLibrary.shared.loaded); mh.combine(ObjectIdentifier(pm.resource))
            let mk = mh.finalize()
            if e.model == nil || particleMaterialKey[used] != mk {
                particleMaterialKey[used] = mk
                let tex = texture(picture, bridge)
                var mat: any RealityKit.Material
                if let t = tex ?? ShaderLibrary.shared.white,
                   var g = ShaderLibrary.shared.make("Particle", { m in
                       m.put( "BaseTexture", value: .textureResource(t))
                       m.put( "AddMode", value: .float(added ? 1 : 0))
                   }) {
                    g.faceCulling = .none
                    g.writesDepth = false
                    mat = g
                } else {
                    var m = UnlitMaterial()
                    m.color = .init(tint: .white, texture: tex.map { MaterialParameters.Texture($0) })
                    m.blending = .transparent(opacity: .init(floatLiteral: 1))
                    m.faceCulling = .none
                    m.writesDepth = false
                    mat = m
                }
                e.model = ModelComponent(mesh: pm.resource, materials: [mat])
            }
            used += 1
        }
        for k in used..<particleEntities.count { particleEntities[k].isEnabled = false }
    }

    static func toLinear(_ c: Float) -> Float { c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4) }

    // MARK: maths

    /// a linear colour as a CGColor in the linear space (a shader graph's colour input)
    nonisolated static func linearColour(_ v: SIMD3<Float>) -> CGColor {
        CGColor(colorSpace: CGColorSpace(name: CGColorSpace.extendedLinearSRGB)!, components: [CGFloat(v.x), CGFloat(v.y), CGFloat(v.z), 1])
            ?? CGColor(red: CGFloat(v.x), green: CGFloat(v.y), blue: CGFloat(v.z), alpha: 1)
    }

    /// a linear colour (the draw uniform's) as the platform's colour (sRGB)
    static func colour(_ r: Float, _ g: Float, _ b: Float) -> PlatformColor {
        func s(_ c: Float) -> CGFloat {
            let x = max(0, min(1, c))
            return CGFloat(x <= 0.0031308 ? 12.92 * x : 1.055 * pow(x, 1 / 2.4) - 0.055)
        }
        return PlatformColor(red: s(r), green: s(g), blue: s(b), alpha: 1)
    }

    /// a column-major 4x4 at u[o]
    static func matrix(_ u: [Float], _ o: Int) -> simd_float4x4 {
        simd_float4x4(columns: (SIMD4(u[o], u[o + 1], u[o + 2], u[o + 3]), SIMD4(u[o + 4], u[o + 5], u[o + 6], u[o + 7]),
                                SIMD4(u[o + 8], u[o + 9], u[o + 10], u[o + 11]), SIMD4(u[o + 12], u[o + 13], u[o + 14], u[o + 15])))
    }

    /// the camera's heading about the up axis (xr.js yawOf)
    static func yaw(_ q: simd_quatf) -> Float {
        var f = q.act(SIMD3<Float>(0, 0, -1))
        if abs(f.x) < 1e-6 && abs(f.z) < 1e-6 {
            let up = q.act(SIMD3<Float>(0, 1, 0))
            f = f.y > 0 ? SIMD3(-up.x, 0, -up.z) : SIMD3(up.x, 0, up.z)
        }
        return atan2(-f.x, -f.z)
    }

    /// the scene behind the portal: the camera (its whole turn) in front of the portal's centre, looking into it, as far as its
    /// vertical field of view spans the portal's height (an orthographic camera: as far as the portal is high)
    static func sceneToPortal(cam: [Float], centre: SIMD3<Float>, height: Float) -> simd_float4x4 {
        let q = simd_quatf(ix: cam[3], iy: cam[4], iz: cam[5], r: cam[6])
        let fov = cam.count > 9 && cam[9] > 1 ? cam[9] : 50
        let ortho = cam.count > 10 && cam[10] == 1
        let d = ortho ? height : (height / 2) / tan(fov * .pi / 360)
        var toCam = matrix_identity_float4x4
        toCam.columns.3 = SIMD4(-cam[0], -cam[1], -cam[2], 1)
        var eye = matrix_identity_float4x4
        eye.columns.3 = SIMD4(centre.x, centre.y, centre.z + d, 1)
        return eye * simd_float4x4(q.inverse) * toCam
    }

    /// Where the card stands in the space (xr.js panelOf): the card's 3D view (hole, CSS pixels of the page) set so the camera's
    /// field of view spans it from the eyes - the world seen through it is the card's picture - the card PANEL_WIDTH (1.6 m)
    /// wide when its view is too small for that; no view (or an orthographic camera): the card 1 m ahead, 1.6 m wide. The
    /// camera's pitch and roll tilt it. Gives the page's centre (page: its CSS size), the turn, and metres a CSS pixel.
    static func cardPlace(cam: [Float], eyeHeight: Float, hole: CGRect?, card: CGRect, page: CGSize)
        -> (position: SIMD3<Float>, orientation: simd_quatf, metresPerPixel: Float)? {
        guard card.width > 0, page.width > 0 else { return nil }
        let qc = simd_quatf(ix: cam[3], iy: cam[4], iz: cam[5], r: cam[6])
        let q = simd_quatf(angle: -yaw(qc), axis: SIMD3(0, 1, 0)) * qc
        let fov = cam.count > 9 && cam[9] > 1 ? cam[9] : 50
        let ortho = cam.count > 10 && cam[10] == 1
        var d: Float = 1, s = 1.6 / Float(card.width), at = card
        if let h = hole, h.height > 0, !ortho {
            let t = tan(fov * .pi / 360)
            d = max(0.6, Float(h.height / card.width) * 1.6 / 2 / t)
            s = 2 * d * t / Float(h.height)
            at = h
        }
        let ox = Float(at.midX - page.width / 2) * s, oy = Float(at.midY - page.height / 2) * s
        let p = SIMD3<Float>(0, eyeHeight, 0) + q.act(SIMD3(-ox, oy, -d))
        return (p, q, s)
    }

    /// The scene in a volume (a box of that size, its origin at its centre): what the camera looks at - where its line of
    /// sight meets the ground (y 0) within 30 m, else 3 m ahead - on the volume's floor, the scene turned by the camera's
    /// heading so the box is seen from the camera's side, and made smaller so that what the camera sees across (about its
    /// distance to that place) fits the box's width (at most 4 times larger); what is outside the box is cut off by the volume.
    /// (1 = 1 m kept only the middle of a card's scene in a 1 m box: 3D Feature Lab card 1 showed its floor alone, 2026-12-04)
    static func sceneToVolume(cam: [Float], size: SIMD3<Float>) -> simd_float4x4 {
        let q = simd_quatf(ix: cam[3], iy: cam[4], iz: cam[5], r: cam[6])
        let eye = SIMD3(cam[0], cam[1], cam[2]), fwd = q.act(SIMD3<Float>(0, 0, -1))
        var target = eye + fwd * 3
        if fwd.y < -1e-3 {
            let t = -eye.y / fwd.y
            if t > 0 && t < 30 { target = eye + fwd * t }
        }
        let turn = simd_float4x4(simd_quatf(angle: -yaw(q), axis: SIMD3(0, 1, 0)))
        var toTarget = matrix_identity_float4x4
        toTarget.columns.3 = SIMD4(-target.x, -target.y, -target.z, 1)
        let seen = max(0.2, simd_distance(eye, target) * 0.9)
        let k = min(4, size.x / seen)
        let scale = simd_float4x4(diagonal: SIMD4(k, k, k, 1))
        var floor = matrix_identity_float4x4
        floor.columns.3 = SIMD4(0, -size.y / 2, 0, 1)
        return floor * scale * turn * toTarget
    }

    /// the scene into the space: the camera at the eyes (eyeHeight above the origin), its heading straight ahead (-z)
    static func sceneToSpace(cam: [Float], eyeHeight: Float) -> simd_float4x4 {
        let q = simd_quatf(ix: cam[3], iy: cam[4], iz: cam[5], r: cam[6])
        let turn = simd_float4x4(simd_quatf(angle: -yaw(q), axis: SIMD3(0, 1, 0)))
        var toCam = matrix_identity_float4x4
        toCam.columns.3 = SIMD4(-cam[0], -cam[1], -cam[2], 1)
        var up = matrix_identity_float4x4
        up.columns.3 = SIMD4(0, eyeHeight, 0, 1)
        return up * turn * toCam
    }
}
