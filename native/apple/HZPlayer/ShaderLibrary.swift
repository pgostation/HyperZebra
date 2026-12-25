// The stack's shaders other than standard, and the particles' material, as ShaderGraph materials (REALITYKIT-SPEC-ja.md §2,
// SHADER-SPEC-ja.md §2): HZShaders.usda (made from the shaders' graphs by ShaderMaterialX3D: tools/realitykit/gen-shaders.sh)
// loaded once at the start, with what each shader takes from a draw (the file's "# hz-shader" lines). Until they are there, or
// when one did not load, Scene3DRenderer draws that surface with the shader's substitute PBR values (Shaders3D.substitute).
import RealityKit
import Foundation
import CoreGraphics

/// What a draw gives a shader (one "# hz-shader" line of HZShaders.usda: ShaderMaterialX3D.manifest)
struct ShaderInfo: Decodable {
    /// its Shaders3D id (the draw uniform's u[61]; -1: one of the stack's own) and name
    let id: Int; let name: String
    /// one of the stack's own (SHADER-SPEC-ja.md §6, H2): Shaders3D.textHash of its text, the draw uniform's u[89]
    let hash: Int?
    /// the material, and the one for a see-through or cut-out draw (nil: it is see-through itself)
    let material: String; let blend: String?
    /// pbr, unlit, toon, add
    let lighting: String
    let seeThrough: Bool
    /// it reads the time: drawn again every frame
    let moving: Bool
    /// its number parameters' inputs, in the uniform's order (u[64...]), and its colour's (u[76...78])
    let params: [String]; let colour: String?
    /// the per-draw inputs it reads: world, normal, inverse (the draw's matrices), eye, camera, light, time, and the material's
    /// other textures by their input names
    let reads: [String]
    func reads(_ what: String) -> Bool { reads.contains(what) }
}

@MainActor
final class ShaderLibrary {
    static let shared = ShaderLibrary()
    /// by the material's name in the file (ShaderInfo.material, .blend; Particle)
    private(set) var materials: [String: ShaderGraphMaterial] = [:]
    /// the built-in ones by the shader's id, the stack's own by their text's hash (read at once: the substitute look before
    /// the materials are loaded needs them too)
    let infos: [Int: ShaderInfo]
    let ownInfos: [Int: ShaderInfo]
    private init() {
        let all = ShaderLibrary.readInfos()
        infos = Dictionary(all.filter { $0.hash == nil }.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        ownInfos = Dictionary(all.compactMap { i in i.hash.map { ($0, i) } }, uniquingKeysWith: { a, _ in a })
    }
    private(set) var loaded = false
    /// a 1x1 white picture: the base texture of a draw that has none
    let white: TextureResource? = {
        var px: [UInt32] = [0xFFFF_FFFF]
        let data = Data(bytes: &px, count: 4) as CFData
        guard let p = CGDataProvider(data: data),
              let cg = CGImage(width: 1, height: 1, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                               bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue), provider: p, decode: nil,
                               shouldInterpolate: false, intent: .defaultIntent)
        else { return nil }
        return try? TextureResource(image: cg, options: .init(semantic: .color))
    }()

    /// the shaders the file has (its "# hz-shader" lines)
    nonisolated static func readInfos() -> [ShaderInfo] {
        guard let url = Bundle.main.url(forResource: "HZShaders", withExtension: "usda"),
              let text = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        var out: [ShaderInfo] = []
        for line in text.split(separator: "\n") {
            if line.hasPrefix("def ") { break }
            guard line.hasPrefix("# hz-shader ") else { continue }
            do { out.append(try JSONDecoder().decode(ShaderInfo.self, from: Data(line.dropFirst(12).utf8))) }
            catch { NSLog("hz: HZShaders.usda: \(error)") }
        }
        return out
    }

    func load() async {
        if loaded { return }
        var names = (infos.keys.sorted().compactMap { infos[$0] } + ownInfos.keys.sorted().compactMap { ownInfos[$0] })
            .flatMap { [$0.material] + ($0.blend.map { [$0] } ?? []) }
        names.append("Particle")
        // (a picture for each eye: ShaderMaterialX3D.STEREO)
        names += ["Stereo", "StereoBlend", "StereoLit", "StereoLitBlend"]
        for n in names {
            do { materials[n] = try await ShaderGraphMaterial(named: "/Root/" + n, from: "HZShaders.usda", in: Bundle.main) }
            catch { NSLog("hz: shader \(n) did not load: \(error)") }
        }
        loaded = true
        NSLog("hz: shaders loaded: \(materials.keys.sorted().joined(separator: ", "))")
    }

    func info(_ id: Int) -> ShaderInfo? { infos[id] }
    /// a draw's shader: a stack's own by its text's hash (u[89]; nil when the app was made without it - drawn with its
    /// substitute), a built-in one by its id
    func info(_ id: Int, hash: Int) -> ShaderInfo? { hash > 0 ? ownInfos[hash] : infos[id] }

    /// the material of that name with its inputs set (nil: not loaded)
    func make(_ name: String, _ set: (inout ShaderGraphMaterial) throws -> Void) -> ShaderGraphMaterial? {
        guard var m = materials[name] else { return nil }
        do { try set(&m) } catch { NSLog("hz: shader \(name): \(error)"); return nil }
        return m
    }
}

extension ShaderGraphMaterial {
    /// an input set, or left as it is when this material has no such input of that type (a graph that does not use one -
    /// the hologram's metallic - takes no value for it)
    mutating func put(_ name: String, value: MaterialParameters.Value) {
        do { try setParameter(name: name, value: value) } catch {}
    }
}
