// The hand pad (REALITYKIT-SPEC-ja.md §9.7, §9.9): a game pad worked by the hands as ARKit's hand tracking sees them, so the
// eyes can stay on the character (the page's own pads are worked by looking at them and pinching: too awkward to play
// with, 2026-12-03 device check).
//   stick: one hand loosely closed (the middle and ring fingers curled), the thumb moved where it rests - measured in the
//          hand's own space (ARKit's pose of the whole hand), the hand itself the reference: the thumb towards the index
//          finger's tip is up, back towards the palm down, and to the right or left (the left hand) right or left. Where it
//          rests when the hand closes is the middle; the hand opened, or the thumb on the index finger's tip (visionOS's
//          tap), lets it go. (Before: a fist moved in the air had no reference, a wrist tilted palm down tired the arm, and
//          the index finger's joints - hidden in a closed hand - made a jumpy rail: the 2026-12-03/04 device checks.) A
//          faint ring at the index knuckle while the hand is seen, a coloured one and a ball while the stick is held
//   buttons: the other hand's thumb on its middle finger (button 1), ring finger (2) or little finger (3), the index finger
//          held away from the thumb; a small light at the thumb while one is held
// The thumb on the index finger is left alone: it is visionOS's own tap, still used to press what one looks at.
// Both hands' measures go to the log every 2 s while the pad is on (the thresholds are set from them).
// The page takes the state (player.html hzHandPad): the stack's touch controls or the key pad when the page shows them,
// else a game controller's left stick and buttons 1-3.
#if os(visionOS)
import Foundation
import RealityKit
import ARKit
import QuartzCore
import UIKit

@MainActor
final class HandPad {
    /// the stick (-1 to 1 each way, y down, as a game controller's) and the buttons held (bit i: button i+1)
    private(set) var stick = SIMD2<Float>(0, 0)
    private(set) var bits = 0
    /// the stick in the left hand (the buttons in the right), or the other way round
    var stickLeft = true
    /// shown while the stick is held: a ring at the wrist, a ball where the stick points
    let root = Entity()
    private let base = ModelEntity(), knob = ModelEntity(), mark = ModelEntity()
    private var held = false
    private var ringLit: Bool?
    /// the ring at the wrist: faint while the hand is seen but not held out, brighter while the stick is held
    private static let restGlass: UnlitMaterial = { var m = UnlitMaterial(color: UIColor(white: 1, alpha: 1)); m.blending = .transparent(opacity: .init(floatLiteral: 0.15)); return m }()
    private static let heldGlass: UnlitMaterial = { var m = UnlitMaterial(color: UIColor(red: 0.45, green: 0.8, blue: 1, alpha: 1)); m.blending = .transparent(opacity: .init(floatLiteral: 0.45)); return m }()
    private var middle = SIMD3<Float>(0, 0, 0)
    /// the hand's turn in the room (its space to the room's)
    private var handTurn = matrix_identity_float3x3
    private var touching = [false, false, false], touchFrames = [0, 0, 0]
    private var sentStick = SIMD2<Float>(9, 9), sentBits = -1
    private var stickSaid = "", buttonSaid = "", saidAt: CFTimeInterval = 0
    private let motion = MotionLog(hand: "L")
    private var thumbInHand = SIMD3<Float>(0, 0, 0), thumbBaseInHand = SIMD3<Float>(0, 0, 0), thumbTipSeen = false, fingersReach: Float = 0
    private let send: (SIMD2<Float>, Int) -> Void

    /// cm of thumb movement from the middle: still within, and all the way beyond still + full (a small circle, 2026-12-04)
    static let still: Float = 0.4, full: Float = 0.8
    /// metres above the index knuckle the stick's ring and ball are shown
    static let shownAbove: Float = 0.08
    /// the thumb's tip at rest in the hand's space (z, y cm: the user's, 2026-12-04 motion log)
    static let rest = SIMD2<Float>(-3.5, 2.8)
    /// the middle and ring fingers' reach (cm) to take the stick and to keep it (straight about 7-8 cm), and the thumb's
    /// nearest to the index finger's tip (cm) before it counts as a tap, not the stick
    static let reachTake: Float = 4.5, reachKeep: Float = 5.5, tapNear: Float = 1.3
    /// centimetres between the thumb's tip and a finger's: pressed under, let go over; the index finger at least this far
    static let press: Float = 1.8, letGo: Float = 3.0, indexAway: Float = 4.0
    /// updates a touch is seen before it counts (the tracking jumps for one now and then)
    static let settle = 3

    init(send: @escaping (SIMD2<Float>, Int) -> Void) {
        self.send = send
        root.name = "hz-handpad"
        var glass = UnlitMaterial(color: UIColor(white: 1, alpha: 1))
        glass.blending = .transparent(opacity: .init(floatLiteral: 0.3))
        base.model = ModelComponent(mesh: .generateCylinder(height: 0.003, radius: 0.04), materials: [glass])
        var solid = UnlitMaterial(color: UIColor(red: 0.45, green: 0.8, blue: 1, alpha: 1))
        solid.blending = .transparent(opacity: .init(floatLiteral: 0.85))
        knob.model = ModelComponent(mesh: .generateSphere(radius: 0.01), materials: [solid])
        var lit = UnlitMaterial(color: UIColor(red: 1, green: 0.8, blue: 0.3, alpha: 1))
        lit.blending = .transparent(opacity: .init(floatLiteral: 0.85))
        mark.model = ModelComponent(mesh: .generateSphere(radius: 0.01), materials: [lit])
        root.addChild(base); root.addChild(knob); root.addChild(mark)
        base.isEnabled = false; knob.isEnabled = false; mark.isEnabled = false
    }

    /// a hand as tracking sees it now (head: the device's place - the stick's hand is held out when raised in front)
    func update(_ a: HandAnchor, head: simd_float4x4?) {
        guard a.isTracked, let s = a.handSkeleton else { lost(a.chirality); return }
        func p(_ j: HandSkeleton.JointName) -> SIMD3<Float>? {
            let jt = s.joint(j)
            guard jt.isTracked else { return nil }
            let c = (a.originFromAnchorTransform * jt.anchorFromJointTransform).columns.3
            return SIMD3(c.x, c.y, c.z)
        }
        func q(_ j: HandSkeleton.JointName) -> (SIMD3<Float>, Bool) {
            let jt = s.joint(j)
            let c = (a.originFromAnchorTransform * jt.anchorFromJointTransform).columns.3
            return (SIMD3(c.x, c.y, c.z), jt.isTracked)
        }
        // (the thumb's tip in the hand's own space - ARKit's pose of the whole hand, its origin the wrist - which does not
        // lean on the index finger's joints: a closed hand hides them, 2026-12-04 device log)
        let tj = s.joint(.thumbTip), kj = s.joint(.thumbKnuckle)
        thumbInHand = SIMD3(tj.anchorFromJointTransform.columns.3.x, tj.anchorFromJointTransform.columns.3.y, tj.anchorFromJointTransform.columns.3.z)
        thumbBaseInHand = SIMD3(kj.anchorFromJointTransform.columns.3.x, kj.anchorFromJointTransform.columns.3.y, kj.anchorFromJointTransform.columns.3.z)
        thumbTipSeen = tj.isTracked
        let m = a.originFromAnchorTransform
        handTurn = simd_float3x3(SIMD3(m.columns.0.x, m.columns.0.y, m.columns.0.z), SIMD3(m.columns.1.x, m.columns.1.y, m.columns.1.z),
                                 SIMD3(m.columns.2.x, m.columns.2.y, m.columns.2.z))
        // (the middle and ring fingers' reach in the hand's space: tip ahead of knuckle along the hand, cm; small when curled)
        func ax(_ j: HandSkeleton.JointName) -> Float { s.joint(j).anchorFromJointTransform.columns.3.x }
        fingersReach = ((ax(.middleFingerTip) - ax(.middleFingerKnuckle)) + (ax(.ringFingerTip) - ax(.ringFingerKnuckle))) / 2 * 100
        if (a.chirality == .left) == stickLeft { stickHand(p, q, head: head) } else { buttonHand(p) }
        let now = CACurrentMediaTime()
        if now - saidAt > 2 && !(stickSaid.isEmpty && buttonSaid.isEmpty) {
            saidAt = now
            NSLog("hz: hand pad measures: stick \(stickSaid); buttons \(buttonSaid)")
        }
    }

    /// a hand no longer seen: what it held is let go
    func lost(_ c: HandAnchor.Chirality) {
        if (c == .left) == stickLeft { release("hand lost"); base.isEnabled = false }
        else if bits != 0 || touching.contains(true) { touching = [false, false, false]; touchFrames = [0, 0, 0]; bits = 0; mark.isEnabled = false; flush() }
    }

    /// everything let go (the pad turned off, the space closed)
    func reset() {
        motion.clear()
        held = false; touching = [false, false, false]; touchFrames = [0, 0, 0]
        stick = .zero; bits = 0
        base.isEnabled = false; knob.isEnabled = false; mark.isEnabled = false
        flush(force: true)
    }

    private func release(_ why: String) {
        guard held else { return }
        held = false; stick = .zero
        knob.isEnabled = false
        NSLog("hz: hand pad stick let go (\(why))")
        flush()
    }

    private static func deg(_ r: Float) -> Float { r * 180 / .pi }
    private static func f1(_ v: Float) -> String { String(format: "%.1f", v) }

    private func stickHand(_ p: (HandSkeleton.JointName) -> SIMD3<Float>?, _ q: (HandSkeleton.JointName) -> (SIMD3<Float>, Bool),
                           head: simd_float4x4?) {
        // (joints the tracking did not see are taken where it estimates them - a closed hand hides its fingers - and named in
        // the log)
        let (wrist, s1) = q(.wrist), (knuckle, s2) = q(.indexFingerKnuckle), (joint, s3) = q(.indexFingerIntermediateBase)
        let (indexTip, s4) = q(.indexFingerTip), (thumb, s5) = q(.thumbTip)
        let unseen = [("wrist", s1), ("index knuckle", s2), ("index joint", s3), ("index tip", s4), ("thumb", s5)]
            .filter { !$0.1 }.map { $0.0 }.joined(separator: ",")
        let segment = simd_distance(joint, knuckle)
        guard segment > 0.015 else { stickSaid = "hand not seen"; release("hand not seen"); return }
        // the index finger's first segment (knuckle to middle joint) is the stick's rail: the thumb along it is up and down
        let u = (joint - knuckle) / segment
        let rel = thumb - knuckle
        let along = simd_dot(rel, u) * 100                                  // cm from the knuckle towards the joint
        let off = rel - simd_dot(rel, u) * u
        let gap = simd_length(off) * 100                                     // cm from the rail
        // across: the room's right as the eyes see it (the hand may be turned any way)
        var right = SIMD3<Float>(1, 0, 0)
        if let h = head { let r = SIMD3(h.columns.0.x, 0, h.columns.0.z); if simd_length(r) > 0.1 { right = simd_normalize(r) } }
        let across = simd_dot(off, right) * 100
        // the index finger curled (its tip back nearer the wrist than its middle joint is, about): a hand loosely closed
        let curl = (simd_distance(indexTip, wrist) - simd_distance(joint, wrist)) * 100
        let len = segment * 100
        // (the movement log: the thumb as the hand itself sees it too - along the index, towards the little finger across
        // the knuckles, out of the hand - and how far each measure went, for the thresholds: the user's own range)
        let (littleK, _) = q(.littleFingerKnuckle)
        var toLittle = littleK - knuckle
        toLittle -= simd_dot(toLittle, u) * u
        let ok = simd_length(toLittle) > 0.005
        let side = ok ? simd_normalize(toLittle) : SIMD3<Float>(0, 0, 0)
        let out = ok ? simd_cross(u, side) : SIMD3<Float>(0, 0, 0)
        motion.add(["along": along, "off": gap, "right": across, "up": simd_dot(off, SIMD3(0, 1, 0)) * 100,
                    "toLittle": simd_dot(rel, side) * 100, "outOfHand": simd_dot(rel, out) * 100, "indexCurl": curl,
                    "thumbToIndexTip": simd_distance(thumb, indexTip) * 100,
                    "handX": thumbInHand.x * 100, "handY": thumbInHand.y * 100, "handZ": thumbInHand.z * 100,
                    "baseX": (thumbInHand.x - thumbBaseInHand.x) * 100, "baseY": (thumbInHand.y - thumbBaseInHand.y) * 100,
                    "baseZ": (thumbInHand.z - thumbBaseInHand.z) * 100, "fingersReach": fingersReach], held: held, unseen: unseen)
        // the stick: the thumb's tip in the hand's own space (2026-12-04 motion logs: there it stands still to 0.3 cm while
        // the thumb rests, shake 0.01-0.03 cm, where the index-finger measures jumped 2-3 cm with its joints hidden). It
        // moves in the hand's y-z plane: y towards the index finger's tip (up), z to the right as the left hand is held
        let t = thumbInHand * 100
        let tap = simd_distance(thumb, indexTip) * 100
        let on = (held ? fingersReach < Self.reachKeep : fingersReach < Self.reachTake) && tap > Self.tapNear
        stickSaid = "thumb in hand y \(Self.f1(t.y)) z \(Self.f1(t.z)) cm, fingers reach \(Self.f1(fingersReach)) cm, thumb to index tip "
            + "\(Self.f1(tap)) cm" + (unseen.isEmpty ? "" : ", not seen: " + unseen)
        base.isEnabled = true
        // (shown above the hand, not at the knuckle: the hand hid it, 2026-12-04 device check)
        base.position = knuckle + SIMD3<Float>(0, Self.shownAbove, 0)
        if ringLit != on { ringLit = on; base.model?.materials = [on ? Self.heldGlass : Self.restGlass] }
        if !on { release("hand not closed or near a tap: \(stickSaid)"); return }
        if !held {
            held = true
            // (the middle: where the thumb rests when the hand closes, at most 1 cm from the usual rest)
            middle = SIMD3(t.x, min(max(t.y, Self.rest.y - 1), Self.rest.y + 1), min(max(t.z, Self.rest.x - 1), Self.rest.x + 1))
            knob.isEnabled = true
            NSLog("hz: hand pad stick held (\(stickSaid))")
        }
        // the thumb's way from the middle as the eyes see it (2026-12-04, the user: left of the middle goes left, right right,
        // above up, below down - the hand's own axes came out turned): the hand's space turned into the room's, then the
        // head's right and up
        // (a floating middle: the thumb beyond the stick's full reach drags the middle with it, so the other way is always
        // within reach - a middle taken with the thumb off its rest left up or down out of reach, 2026-12-04 device check)
        var dHand = t - middle
        let reach = Self.still + Self.full, far = simd_length(dHand)
        if far > reach { middle += dHand * (1 - reach / far); dHand = t - middle }
        let dRoom = handTurn * dHand
        var eyeRight = SIMD3<Float>(1, 0, 0), eyeUp = SIMD3<Float>(0, 1, 0), eyeAway = SIMD3<Float>(0, 0, -1)
        if let h = head {
            let r = SIMD3(h.columns.0.x, h.columns.0.y, h.columns.0.z), u = SIMD3(h.columns.1.x, h.columns.1.y, h.columns.1.z)
            let f = -SIMD3(h.columns.2.x, h.columns.2.y, h.columns.2.z)
            if simd_length(r) > 0.1 { eyeRight = simd_normalize(r) }
            if simd_length(u) > 0.1 { eyeUp = simd_normalize(u) }
            if simd_length(f) > 0.1 { eyeAway = simd_normalize(f) }
        }
        // (up: the thumb raised or pushed away, as a pad's stick is pushed - whichever is more; down: lowered or drawn back.
        // Away alone hardly went up, 2026-12-04 device check)
        let raised = simd_dot(dRoom, eyeUp), pushed = simd_dot(dRoom, eyeAway)
        let seen = SIMD2(simd_dot(dRoom, eyeRight), abs(raised) > abs(pushed) ? raised : pushed)
        // a round stick: still within still cm of the middle, all the way at still + full (the same every way)
        let dist: Float = simd_length(seen)
        var v = SIMD2<Float>(0, 0)
        if dist > Self.still {
            let k: Float = min(1, (dist - Self.still) / Self.full) / dist
            v = seen * k
        }
        stick = SIMD2<Float>(v.x, -v.y)
        let shown: SIMD3<Float> = eyeRight * v.x + eyeUp * v.y
        knob.position = base.position + shown * 0.03
        flush()
    }

    private func buttonHand(_ p: (HandSkeleton.JointName) -> SIMD3<Float>?) {
        guard let thumb = p(.thumbTip) else { buttonSaid = "thumb not seen"; return }
        // (the joints are inside the fingers: touching tips are about 1-2 cm apart. A relaxed hand has the thumb near the
        // middle finger, 2-3 cm: the first thresholds - 3 cm - pressed with the fingers apart, 2026-12-03 device check. So the
        // index finger has to be away from the thumb too: in a relaxed hand it is near; and it keeps the system's tap apart)
        func cm(_ j: HandSkeleton.JointName) -> Float? { p(j).map { simd_distance($0, thumb) * 100 } }
        let indexD = cm(.indexFingerTip) ?? 0
        let ds = [cm(.middleFingerTip), cm(.ringFingerTip), cm(.littleFingerTip)]
        buttonSaid = "thumb to index \(Self.f1(indexD)) middle \(ds[0].map(Self.f1) ?? "-") ring \(ds[1].map(Self.f1) ?? "-") little \(ds[2].map(Self.f1) ?? "-") cm"
        var b = 0
        for i in 0..<3 {
            guard let d = ds[i] else { if touching[i] { b |= 1 << i }; continue } // (a lost tip keeps what it was)
            if touching[i] {
                if d > Self.letGo { touching[i] = false; touchFrames[i] = 0 }
            } else {
                // nearest of the three, and the index finger away
                let others = ds.enumerated().filter { $0.offset != i }.compactMap { $0.element }
                let near = d < Self.press && others.allSatisfy { $0 > d + 0.5 } && indexD > Self.indexAway
                touchFrames[i] = near ? touchFrames[i] + 1 : 0
                if touchFrames[i] >= Self.settle { touching[i] = true }
            }
            if touching[i] { b |= 1 << i }
        }
        if b != bits { NSLog("hz: hand pad buttons \(b) (\(buttonSaid))") }
        bits = b
        mark.isEnabled = b != 0
        if b != 0 { mark.position = thumb }
        flush()
    }

    /// the state to the page when it changed (the stick by more than a little)
    private func flush(force: Bool = false) {
        if !force && bits == sentBits && simd_distance(stick, sentStick) < 0.02 && !(stick == .zero && sentStick != .zero) { return }
        sentStick = stick; sentBits = bits
        send(stick, bits)
    }
}
/// The stick hand's movement, for finding a player's range (2026-12-04: the user asked for their hand's movement and its
/// range in the log): each measure 4 times a second, and every 5 s each one's range - the last 5 s (lowest, 5%, middle, 95%,
/// highest) and since the pad was turned on (lowest, highest). Centimetres.
@MainActor
final class MotionLog {
    private let hand: String
    private var recent: [(CFTimeInterval, [String: Float])] = []
    private var lowest: [String: Float] = [:], highest: [String: Float] = [:]
    private var lineAt: CFTimeInterval = 0, rangeAt: CFTimeInterval = 0, start: CFTimeInterval = 0
    private static let order = ["along", "off", "right", "up", "toLittle", "outOfHand", "indexCurl", "thumbToIndexTip",
                                "handX", "handY", "handZ", "baseX", "baseY", "baseZ", "fingersReach"]

    init(hand: String) { self.hand = hand }

    func clear() { recent = []; lowest = [:]; highest = [:]; start = 0 }

    func add(_ m: [String: Float], held: Bool, unseen: String) {
        let now = CACurrentMediaTime()
        if start == 0 { start = now; rangeAt = now }
        recent.append((now, m))
        recent.removeAll { now - $0.0 > 5 }
        for (k, v) in m { lowest[k] = min(lowest[k] ?? v, v); highest[k] = max(highest[k] ?? v, v) }
        if now - lineAt >= 0.25 {
            lineAt = now
            let vals = Self.order.compactMap { k in m[k].map { k + " " + String(format: "%.1f", $0) } }.joined(separator: " ")
            NSLog("hz: hand \(hand) t \(String(format: "%.2f", now - start)) \(vals)\(held ? " HELD" : "")\(unseen.isEmpty ? "" : " (not seen: " + unseen + ")")")
        }
        if now - rangeAt >= 5 {
            rangeAt = now
            var parts: [String] = []
            for k in Self.order {
                let xs = recent.compactMap { $0.1[k] }.sorted()
                guard !xs.isEmpty, let lo = lowest[k], let hi = highest[k] else { continue }
                func at(_ f: Float) -> Float { xs[min(xs.count - 1, Int(Float(xs.count - 1) * f + 0.5))] }
                let f = { (v: Float) in String(format: "%.1f", v) }
                // (and how much it jumps from one update to the next - the tracking's own shake - the middle of the jumps)
                let seq = recent.compactMap { $0.1[k] }
                var jumps: [Float] = []
                for i in 1..<max(1, seq.count) { jumps.append(abs(seq[i] - seq[i - 1])) }
                jumps.sort()
                let shake = jumps.isEmpty ? 0 : jumps[jumps.count / 2]
                parts.append("\(k) \(f(xs[0]))/\(f(at(0.05)))/\(f(at(0.5)))/\(f(at(0.95)))/\(f(xs[xs.count - 1])) all \(f(lo))..\(f(hi)) shake \(String(format: "%.2f", shake))")
            }
            NSLog("hz: hand \(hand) range (last 5 s low/5%/mid/95%/high, since on): " + parts.joined(separator: "; "))
        }
    }
}
#endif
