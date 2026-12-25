// A HyperZebra stack as an Apple app (REALITYKIT-SPEC-ja.md): the card in a window (the exported player in a WKWebView), its
// 3D drawn by RealityKit in the ways the stack allows (§3): on visionOS the card window (its 3D in depth behind it) or an
// immersive space - mixed (in the room), progressive or full - chosen with the buttons under the card or by the stack's
// script (the volume, a box beside the card, was dropped: it could not be made to work well, 2026-12-06); on iPhone and
// iPad the card (the page draws its 3D with WebGPU) or AR (the 3D on a table or the floor through the camera, the card
// over it); on the Mac (as an iPad app) the card.
import SwiftUI
import RealityKit
import WebKit
#if os(visionOS)
import ARKit
#endif
#if os(iOS)
import ARKit
#endif

@Observable
@MainActor
final class PlayerModel {
    let bridge = Scene3DBridge()
    var url: URL?
    var failure: String?
    /// the shown way: "window" (the card only) or the immersive space's style "mixed", "progressive", "full" (iPhone and
    /// iPad: "mixed" is AR). A stack's "volume" is not shown on any device (deviceStyles)
    var style = "window"
    /// the stack's space styles (REALITYKIT-SPEC-ja.md §3.3): those it allows, the one it starts in
    var allowedStyles = ["window"]
    var firstStyle = "window"
    @ObservationIgnored private var stylesKnown = false
    /// a style asked for (the stack's first style, a script's set the spaceStyle3D): the views switch to it
    var requested: String?
    /// what this device can show
    static let deviceStyles: [String] = {
        #if os(visionOS)
        return ["window", "mixed", "progressive", "full"]
        #elseif os(iOS)
        if ProcessInfo.processInfo.isiOSAppOnMac { return ["window"] }
        return ARWorldTrackingConfiguration.isSupported ? ["window", "mixed"] : ["window"]
        #else
        return ["window"]
        #endif
    }()
    /// the styles the buttons offer: the stack's that this device can show (the card always)
    var usableStyles: [String] {
        let u = allowedStyles.filter { Self.deviceStyles.contains($0) }
        return u.contains("window") ? u : ["window"] + u
    }
    /// the sounds placed in 3D, heard from where they are (in a space)
    let sound = SpatialSound()
    #if !os(macOS)
    @ObservationIgnored private var web: WKWebView?
    /// the card's web view, made once: the window and the space (or the AR view) take it in turn (the player keeps running)
    func webView() -> WKWebView? {
        if web == nil, let u = url { web = PlayerWebView(url: u, bridge: bridge).makeWebView() }
        return web
    }
    #endif
    #if os(visionOS)
    var immersion: any ImmersionStyle = .mixed
    /// where the card's one web view is shown: "window" (the card window) or "space" (the card in the immersive space)
    var webPlace = "window"
    /// (checks: the launch arguments acted on once, not again when the card window opens anew)
    @ObservationIgnored var launchChecksDone = false
    /// the hand pad (HandPad) on; it needs the immersive space open (hand tracking runs only there): with the card in its
    /// window the space is opened with nothing in it but the pad's stick
    var handPadOn = false
    /// the export offers the hand pad (web/app.json "handPad", Export for Apple Devices): its button under the card
    var handPadOffered = true
    /// the immersive space is open (a style of it, or only for the hand pad)
    var spaceOpen = false
    @ObservationIgnored var hands: HandPad!
    #endif
    private var server: LocalServer?

    init() {
        SceneTapTarget.registerComponent()
        guard let web = Bundle.main.url(forResource: "web", withExtension: nil) else { failure = "web folder missing"; return }
        #if os(visionOS)
        if let d = try? Data(contentsOf: web.appendingPathComponent("app.json")),
           let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any], let on = o["handPad"] as? Bool {
            handPadOffered = on
        }
        #endif
        let s = LocalServer(root: web)
        do { try s.start { [weak self] u in self?.url = u; NSLog("hz: serving \(u)") } } catch { failure = "\(error)" }
        server = s
        // (the stack's shaders as ShaderGraph materials: the draws use the nearest PBR look until they are there)
        Task { await ShaderLibrary.shared.load() }
        #if os(visionOS)
        let b = bridge
        hands = HandPad { st, bits in b.handPad(st.x, st.y, bits) }
        #endif
        bridge.onSpaceStyles = { [weak self] text in self?.spaceStyles(text) }
        bridge.onSpaceRequest = { [weak self] style in self?.ask(style) }
        bridge.onHello = { [weak self] in self?.tellShown() }
        bridge.onGaveUp = { [weak self] why in self?.failure = why }
        #if !os(macOS)
        // (the device short of memory: what the app keeps is in the log, before the system may end the page's process)
        let b2 = bridge
        NotificationCenter.default.addObserver(forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: .main) { _ in
            NSLog("hz: memory warning: \(b2.memoryLine())")
        }
        #endif
        let snd = sound
        bridge.onSound = { op, m in snd.handle(op, m) }
    }

    /// the stack's space styles: "allowed\nfirst\nw,h,d\nset"; the first time, the stack starts in its first style
    private func spaceStyles(_ text: String) {
        let l = text.components(separatedBy: "\n")
        let allowed = (l.first ?? "").split(separator: ",").map(String.init).filter { !$0.isEmpty }
        allowedStyles = allowed.isEmpty ? ["window"] : allowed
        firstStyle = l.count > 1 && !l[1].isEmpty ? l[1] : allowedStyles[0]
        NSLog("hz: space styles \(allowedStyles.joined(separator: ",")), first \(firstStyle)")
        if !stylesKnown {
            stylesKnown = true
            if firstStyle != style && usableStyles.contains(firstStyle) && !ProcessInfo.processInfo.arguments.contains("-hzStyle") { requested = firstStyle }
        }
    }

    /// set the spaceStyle3D: the player checked it is allowed and this device has it
    private func ask(_ style: String) {
        guard usableStyles.contains(style), style != self.style else { return }
        requested = style
    }

    /// what is shown now to the player (the spaceStyle3D, spaceStyleChanged3D) and whether the app plays the 3D sounds
    func tellShown() {
        #if os(visionOS)
        let spatial = ["mixed", "progressive", "full"].contains(style)
        #else
        let spatial = false
        #endif
        bridge.spaceShown(device: Self.deviceStyles, current: style, spatial: spatial)
    }
}

@main
struct HZPlayerApp: App {
    @State private var model = PlayerModel()

    var body: some SwiftUI.Scene {
        WindowGroup(id: "card") {
            CardView().environment(model)
        }
        .defaultSize(width: 1100, height: 680)
        #if os(visionOS)
        // (the portal's metres grow with the window as it moves away, as the page's points do: they stay lined up)
        .defaultWorldScaling(.dynamic)
        // (no glass behind the card: the portal's 3D was seen through the frosted glass, very blurred, 2026-12-03 device check;
        // the card draws its own background, the page round it is see-through)
        .windowStyle(.plain)
        #endif
        #if os(visionOS)
        ImmersiveSpace(id: "space") {
            SpaceView().environment(model)
        }
        .immersionStyle(selection: $model.immersion, in: .mixed, .progressive, .full)
        #endif
    }
}

struct CardView: View {
    @Environment(PlayerModel.self) private var model
    #if os(visionOS)
    @Environment(\.openImmersiveSpace) private var openSpace
    @Environment(\.dismissImmersiveSpace) private var dismissSpace
    #endif

    var body: some View {
        Group {
            if let f = model.failure { Text(f).padding() }
            else if let u = model.url {
                #if os(visionOS)
                let _ = u
                // (the card's 3D in depth: a portal behind the page, where the page cut the 3D view out)
                ZStack {
                    // (the portal on the window's plane - a view of no depth, so its metres are the page's points - and the
                    // page just in front of it: behind the plane the window hides the portal, on it the portal hides the page)
                    PortalView().environment(model).frame(depth: 0)
                    WebHost(model: model, active: model.webPlace == "window").offset(z: 2)
                }
                #elseif os(iOS)
                let _ = u
                if model.style == "mixed" { ARCardView().environment(model) }
                else {
                    VStack(spacing: 0) {
                        WebHost(model: model, active: true)
                        if model.usableStyles.count > 1 { StyleBar().environment(model).padding(.bottom, 4) }
                    }
                }
                #else
                PlayerWebView(url: u, bridge: model.bridge)
                #endif
            }
            else { ProgressView() }
        }
        #if os(visionOS)
        .task {
            // (checks: -hzStyle mixed|progressive|full at launch opens the space once the page is there)
            if model.launchChecksDone { return }
            model.launchChecksDone = true
            let args = ProcessInfo.processInfo.arguments
            // (checks: -hzMessage "go card 2" sends that line as the message box would, once the stack runs)
            if let i = args.firstIndex(of: "-hzMessage"), i + 1 < args.count {
                while model.url == nil { try? await Task.sleep(for: .milliseconds(200)) }
                try? await Task.sleep(for: .seconds(6))
                let line = args[i + 1].replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\"", with: "\\\"")
                _ = try? await model.bridge.webView?.evaluateJavaScript("window.hzPlayer && hzPlayer.sendText(6, \"\(line)\")")
            }
            // (checks: -hzJS "code" runs that in the page 10 s after it opened, its result in the log)
            if let i = args.firstIndex(of: "-hzJS"), i + 1 < args.count {
                while model.url == nil { try? await Task.sleep(for: .milliseconds(200)) }
                try? await Task.sleep(for: .seconds(10))
                do {
                    let r = try await model.bridge.webView?.callAsyncJavaScript(args[i + 1], contentWorld: .page)
                    NSLog("hz: js -> \(String(describing: r))")
                } catch { NSLog("hz: js failed: \(error)") }
            }
            // (checks: -hzHandPad turns the hand pad on once the page is there)
            if args.contains("-hzHandPad") {
                while model.url == nil { try? await Task.sleep(for: .milliseconds(200)) }
                try? await Task.sleep(for: .seconds(3))
                await StyleBar.setHandPad(true, model: model, actions: actions)
            }
            if let i = args.firstIndex(of: "-hzStyle"), i + 1 < args.count {
                while model.url == nil { try? await Task.sleep(for: .milliseconds(200)) }
                try? await Task.sleep(for: .seconds(3))
                await choose(args[i + 1])
            }
        }
        .ornament(attachmentAnchor: .scene(.bottom)) {
            // (nothing to choose: no bar - one style and the hand pad not offered)
            if model.usableStyles.count > 1 || model.handPadOffered { StyleBar().environment(model) }
        }
        .modifier(StyleRequests())
        #endif
        #if os(iOS)
        .onChange(of: model.requested) { _, r in
            guard let r else { return }
            model.requested = nil
            model.style = r
            model.tellShown()
        }
        #endif
    }

    #if os(visionOS)
    private func choose(_ style: String) async { await StyleBar.switchTo(style, model: model, actions: actions) }
    @Environment(\.openWindow) private var openWindow
    @Environment(\.dismissWindow) private var dismissWindow
    private var actions: StyleBar.Actions { StyleBar.Actions(openSpace: openSpace, dismissSpace: dismissSpace, openWindow: openWindow, dismissWindow: dismissWindow) }
    #endif
}

#if os(visionOS)
/// The buttons choosing the way the stack is shown: under the card window (an ornament), and under the card in the space.
/// The card window shows the card with its 3D in a portal; the space styles show the card in the space, where xr.js puts its
/// panel, with the 3D round it (the window is closed meanwhile: the card is one, as in WebXR)
struct StyleBar: View {
    @Environment(PlayerModel.self) private var model
    @Environment(\.openImmersiveSpace) private var openSpace
    @Environment(\.dismissImmersiveSpace) private var dismissSpace
    @Environment(\.openWindow) private var openWindow
    @Environment(\.dismissWindow) private var dismissWindow

    struct Actions {
        let openSpace: OpenImmersiveSpaceAction
        let dismissSpace: DismissImmersiveSpaceAction
        let openWindow: OpenWindowAction
        let dismissWindow: DismissWindowAction
    }

    var body: some View {
        HStack(spacing: 12) {
            // (the styles the stack allows that this device has: none when the card is all - REALITYKIT-SPEC-ja.md §3.2)
            let styles = model.usableStyles
            if styles.count > 1 {
                ForEach(styles, id: \.self) { st in
                    switch st {
                    case "window": button("window", "カード", "rectangle")
                    case "mixed": button("mixed", "部屋に", "cube.transparent")
                    case "progressive": button("progressive", "一部", "circle.lefthalf.filled")
                    default: button("full", "全体", "globe")
                    }
                }
                if model.handPadOffered { Divider().frame(height: 32) }
            }
            if model.handPadOffered {
            Button {
                let a = Actions(openSpace: openSpace, dismissSpace: dismissSpace, openWindow: openWindow, dismissWindow: dismissWindow)
                Task { await Self.setHandPad(!model.handPadOn, model: model, actions: a) }
            } label: { Label("手のパッド", systemImage: "hand.raised") }
                .buttonStyle(.bordered)
                .tint(model.handPadOn ? .accentColor : nil)
                .help("左手を握って動かすとスティック、右手の親指を中指・薬指・小指につけるとボタン 1・2・3")
            }
        }
        .padding(12)
        .glassBackgroundEffect()
    }

    private func button(_ style: String, _ title: String, _ symbol: String) -> some View {
        Button {
            let a = Actions(openSpace: openSpace, dismissSpace: dismissSpace, openWindow: openWindow, dismissWindow: dismissWindow)
            Task { await Self.switchTo(style, model: model, actions: a) }
        } label: { Label(title, systemImage: symbol) }
            .buttonStyle(.bordered)
            .tint(model.style == style ? .accentColor : nil)
    }

    @MainActor
    static func switchTo(_ style: String, model: PlayerModel, actions a: Actions) async {
        let was = model.style
        if style == was { return }
        defer { model.tellShown() }
        let was2 = was
        switch style {
        case "mixed": model.immersion = .mixed
        case "progressive": model.immersion = .progressive
        case "full": model.immersion = .full
        default: break
        }
        if style == "window" {
            // (the window first, the card back in it, then the space goes - or stays, empty, for the hand pad)
            model.style = style
            a.openWindow(id: "card")
            model.webPlace = "window"
            if !model.handPadOn { await a.dismissSpace() }
            return
        }
        if was2 == "window" {
            if !model.spaceOpen {
                switch await a.openSpace(id: "space") {
                case .opened: model.spaceOpen = true
                default: NSLog("hz: the immersive space did not open"); return
                }
            }
            model.style = style
            model.webPlace = "space"
            a.dismissWindow(id: "card")
            return
        }
        model.style = style
    }

    /// the hand pad on or off: with the card in its window, the space opened (empty) for it or closed again
    @MainActor
    static func setHandPad(_ on: Bool, model: PlayerModel, actions a: Actions) async {
        if on == model.handPadOn { return }
        if !on {
            model.handPadOn = false
            model.hands.reset()
            if model.style == "window" && model.spaceOpen { await a.dismissSpace() }
            return
        }
        if !HandTrackingProvider.isSupported { NSLog("hz: hand tracking is not supported here (the simulator): the pad shows, no hand moves it") }
        if !model.spaceOpen {
            switch await a.openSpace(id: "space") {
            case .opened: model.spaceOpen = true
            default: NSLog("hz: the immersive space did not open for the hand pad"); return
            }
        }
        model.handPadOn = true
    }
}

/// A style asked for (the stack's first, a script's set the spaceStyle3D): switched to by the first view that sees it (the
/// card window or the space, whichever is open)
struct StyleRequests: ViewModifier {
    @Environment(PlayerModel.self) private var model
    @Environment(\.openImmersiveSpace) private var openSpace
    @Environment(\.dismissImmersiveSpace) private var dismissSpace
    @Environment(\.openWindow) private var openWindow
    @Environment(\.dismissWindow) private var dismissWindow
    func body(content: Content) -> some View {
        content.onChange(of: model.requested, initial: true) { _, r in
            guard let r else { return }
            model.requested = nil
            let a = StyleBar.Actions(openSpace: openSpace, dismissSpace: dismissSpace, openWindow: openWindow, dismissWindow: dismissWindow)
            Task { await StyleBar.switchTo(r, model: model, actions: a) }
        }
    }
}
#endif

#if !os(macOS)
/// The card's one web view where it is shown now (PlayerModel.webView): taken from the other place when this one is active
struct WebHost: UIViewRepresentable {
    let model: PlayerModel
    let active: Bool

    final class Holder: UIView {
        weak var web: WKWebView?
        override func layoutSubviews() {
            super.layoutSubviews()
            if let w = web, w.superview === self { w.frame = bounds }
        }
    }

    func makeUIView(context: Context) -> Holder {
        let h = Holder()
        h.backgroundColor = .clear
        claim(h)
        return h
    }
    func updateUIView(_ h: Holder, context: Context) { claim(h) }

    private func claim(_ h: Holder) {
        guard active, let w = model.webView() else { return }
        if w.superview !== h {
            w.removeFromSuperview()
            h.addSubview(w)
            h.web = w
            w.frame = h.bounds
        }
    }
}
#endif

#if os(visionOS)

/// The card window's 3D in depth: a RealityKit portal where the page cut out the 3D view (native3d.js), the scene behind it
/// with the camera in front of it so it lines up with the card's own picture. Taps go to the page in front (the card's
/// own clicks: the player finds the 3D under them as it always does).
struct PortalView: View {
    @Environment(PlayerModel.self) private var model
    @State private var renderer = Scene3DRenderer()
    @State private var world = Entity()
    @State private var portal = ModelEntity()
    /// how far behind the page the portal is (m): close enough that it looks the page's size, far enough not to be hidden
    /// (checks: -hzPortalBehind 0.02)
    static let behind: Float = {
        let a = ProcessInfo.processInfo.arguments
        if let i = a.firstIndex(of: "-hzPortalBehind"), i + 1 < a.count, let v = Float(a[i + 1]) { return v }
        // (0: on the window's plane, the page 2 points in front. 0.02 left the portal 2 cm back - smaller than the cut-out,
        // a gap round it, 2026-12-03 device check; 0 lined up exactly in the simulator)
        return 0
    }()

    var body: some View {
        let count = model.bridge.frameCount
        let rect = model.bridge.portalRect
        let page = model.bridge.pageSize
        // (the card shows its 3D in the window style)
        let shown = model.style == "window"
        GeometryReader3D { geo in
            RealityView { content, attachments in
                // (each RealityKit frame shows the newest scene frame: SwiftUI's updates alone stood still on a touch, 2026-12-03)
                let bridge = model.bridge, r = renderer
                r.takesPinches = false
                r.tick = content.subscribe(to: SceneEvents.Update.self) { _ in MainActor.assumeIsolated { r.apply(bridge) } }
                world.components.set(WorldComponent())
                world.addChild(renderer.rig)
                content.add(world)
                portal.model = ModelComponent(mesh: .generatePlane(width: 1, height: 1), materials: [PortalMaterial()])
                portal.components.set(PortalComponent(target: world))
                portal.isEnabled = false
                content.add(portal)
                if let ruler = attachments.entity(for: "ruler") { ruler.isEnabled = true; content.add(ruler) }
            } update: { content, attachments in
                _ = count
                renderer.active = shown
                guard shown, let r = rect, page.width > 0, geo.size.width > 0,
                      let ruler = attachments.entity(for: "ruler") else { portal.isEnabled = false; return }
                // metres a point, as this window draws them: the 100-point ruler's drawn width (content.convert's metres
                // came out ~0.76 of the drawn size in the simulator, 2026-12-03)
                let mpp = ruler.visualBounds(relativeTo: nil).extents.x / 100
                guard mpp > 0 else { portal.isEnabled = false; return }
                // the page's CSS pixels as this view's points; the view's centre is the scene's origin, y up
                let k = geo.size.width / page.width
                let cx = Float(r.midX * k - geo.size.width / 2) * mpp, cy = -Float(r.midY * k - geo.size.height / 2) * mpp
                let w = Float(r.width * k) * mpp, h = Float(r.height * k) * mpp
                // (the page is drawn at the front of the view's depth; the portal a little behind it, else the page hides it)
                let zPage = Float(geo.size.depth) * mpp
                let centre = SIMD3<Float>(cx, cy, zPage - Self.behind)
                portal.isEnabled = true
                portal.transform = Transform(scale: SIMD3(w, h, 1), rotation: simd_quatf(), translation: centre)
                renderer.showSky = true
                renderer.placement = .portal(centre: centre, height: h)
                renderer.apply(model.bridge)
            } attachments: {
                Attachment(id: "ruler") { Color.clear.frame(width: 100, height: 100) }
            }
        }
    }
}

struct SpaceView: View {
    @Environment(PlayerModel.self) private var model
    @State private var renderer = Scene3DRenderer()
    @State private var session = ARKitSession()
    @State private var world = WorldTrackingProvider()
    @State private var pressHead: SIMD3<Float>?

    @Environment(\.openWindow) private var openWindow
    /// the card's size in the space, in points (the page lays the card out in it as in the card window)
    static let cardSize = CGSize(width: 1100, height: 680)

    var body: some View {
        let count = model.bridge.frameCount // (read here: a new frame updates the view)
        let sky = model.style != "mixed"
        let hole = model.bridge.portalRect, card = model.bridge.cardRect, page = model.bridge.pageSize
        let here = model.webPlace == "space"
        // (the space open only for the hand pad, the card in its window: nothing in it but the pad's stick)
        let padOnly = model.style == "window"
        RealityView { content, attachments in
            let bridge = model.bridge, r = renderer, snd = model.sound, w = world
            // (each frame: the particles face the head, the 3D sounds are heard from it)
            let head: () -> SIMD3<Float>? = {
                guard w.state == .running, let a = w.queryDeviceAnchor(atTimestamp: CACurrentMediaTime()) else { return nil }
                let c = a.originFromAnchorTransform.columns.3
                return r.sceneFromSpace(SIMD3(c.x, c.y, c.z))
            }
            snd.parent = r.root
            snd.head = head
            r.tick = content.subscribe(to: SceneEvents.Update.self) { _ in MainActor.assumeIsolated {
                r.viewerEye = head()
                r.apply(bridge)
                snd.tick()
            } }
            content.add(renderer.rig)
            content.add(model.hands.root)
            if let c = attachments.entity(for: "card") { c.name = "hz-card"; content.add(c) }
        } update: { content, attachments in
            _ = count
            renderer.rig.isEnabled = !padOnly
            renderer.active = !padOnly
            if let c = attachments.entity(for: "card") { c.isEnabled = !padOnly }
            if padOnly { return }
            renderer.showSky = sky
            renderer.groundShadows = !sky
            renderer.apply(model.bridge)
            // the card where xr.js puts its panel (its 3D view lined up with the 3D round it, the page see-through there) as the
            // space opens, then left there: the next cards' cameras and views do not move it (it moved at every go card, and
            // with a moving camera, 2026-12-04); placed again only when the eyes are re-fitted (stood up, sat down)
            guard let c = attachments.entity(for: "card") else { return }
            let unscaled = c.visualBounds(relativeTo: c).extents.x
            guard unscaled > 0 else { return }
            // (the page's size as it last told it; before it has, the attachment's: a CSS pixel a point)
            let pageNow = page.width > 0 ? page : Self.cardSize
            if let f = model.bridge.frame {
                if renderer.cardPlaced == nil || !renderer.cardPlacedBy3D || renderer.cardPlaced!.eyeHeight != renderer.eyeHeight {
                    guard let p = Scene3DRenderer.cardPlace(cam: f.cam, eyeHeight: renderer.eyeHeight, hole: hole, card: card, page: pageNow) else { return }
                    renderer.cardPlaced = (p.position, p.orientation, p.metresPerPixel, renderer.eyeHeight)
                    renderer.cardPlacedBy3D = true
                }
            } else if renderer.cardPlaced == nil || (!renderer.cardPlacedBy3D && renderer.cardPlaced!.eyeHeight != renderer.eyeHeight) {
                // a card with no 3D (Hozuki Night's title): straight ahead at the eyes, as xr.js puts a card without a view, until
                // the first card with 3D puts it where its view lines up with the 3D round it (the title was never put in the
                // space: nothing showed and nothing could be pressed, 2026-12-06)
                let whole = CGRect(origin: .zero, size: pageNow)
                guard let p = Scene3DRenderer.cardPlace(cam: [0, 0, 0, 0, 0, 0, 1], eyeHeight: renderer.eyeHeight, hole: nil, card: whole, page: pageNow) else { return }
                renderer.cardPlaced = (p.position, p.orientation, p.metresPerPixel, renderer.eyeHeight)
                renderer.cardPlacedBy3D = false
            }
            guard let at = renderer.cardPlaced else { return }
            // (the page's CSS pixels: the attachment's points over the page's width)
            let metresPerPoint = unscaled / Float(Self.cardSize.width)
            let pointsPerPixel = Float(Self.cardSize.width / pageNow.width)
            let k = at.metresPerPixel / (metresPerPoint * pointsPerPixel)
            c.transform = Transform(scale: SIMD3(repeating: k), rotation: at.orientation, translation: at.position)
        } attachments: {
            Attachment(id: "card") {
                VStack(spacing: 24) {
                    WebHost(model: model, active: here)
                        .frame(width: Self.cardSize.width, height: Self.cardSize.height)
                    StyleBar().environment(model)
                }
                .frame(width: Self.cardSize.width)
            }
        }
        // a pinch on a shape: pressed while held, let go when the fingers part (a press and a release at the same moment
        // reached the player as one, 2026-12-03 device check); moving while held is the pointer moving
        .modifier(StyleRequests())
        .onAppear { model.spaceOpen = true; renderer.cardPlaced = nil; renderer.cardPlacedBy3D = false }
        .onDisappear {
            model.spaceOpen = false
            if model.handPadOn { model.handPadOn = false; model.hands.reset() }
            // (the space closed by the system - the Digital Crown pressed: the card back in its window)
            if model.style != "window" {
                model.style = "window"
                openWindow(id: "card")
                model.webPlace = "window"
                model.tellShown()
            }
        }
        // (only the scene's shapes: a gesture on any entity took the card's own taps too - the card attachment is one - and
        // nothing on the card could be pressed in a space, 2026-12-06)
        .gesture(DragGesture(minimumDistance: 0).targetedToEntity(where: .has(SceneTapTarget.self))
            .onChanged { v in
                if Self.onCard(v.entity) { return }
                let hit = v.convert(v.location3D, from: .local, to: renderer.root)
                if pressHead == nil {
                    let head = renderer.sceneFromSpace(headInSpace())
                    pressHead = head
                    let d = simd_normalize(hit - head)
                    NSLog("hz: press on \(v.entity.name) at \(hit)")
                    model.bridge.ray(3, origin: head, direction: d)
                    model.bridge.ray(1, origin: head, direction: d)
                } else if let head = pressHead {
                    model.bridge.ray(3, origin: head, direction: simd_normalize(hit - head))
                }
            }
            .onEnded { v in
                if pressHead == nil { return }
                let head = pressHead ?? renderer.sceneFromSpace(headInSpace())
                let hit = v.convert(v.location3D, from: .local, to: renderer.root)
                model.bridge.ray(2, origin: head, direction: simd_normalize(hit - head))
                pressHead = nil
            })
        .task {
            while world.state != .running && !Task.isCancelled { try? await Task.sleep(for: .milliseconds(200)) }
            // the eyes where the head is: its height when the space opens, and again when it stays a good way off that for a
            // while - stood up or sat down (a fixed 1.5 m put the scene's camera above or below the eyes, 2026-12-03 device
            // check). WebXR's local-floor space starts at the head the same way.
            var off = 0
            var first = true
            while !Task.isCancelled {
                if let y = headHeight() {
                    if first { renderer.eyeHeight = y; first = false; NSLog("hz: eyes at \(y) m") }
                    else if abs(y - renderer.eyeHeight) > 0.25 {
                        off += 1
                        if off >= 4 { renderer.eyeHeight = y; off = 0; NSLog("hz: eyes now at \(y) m") }
                    } else { off = 0 }
                }
                try? await Task.sleep(for: .milliseconds(500))
            }
        }
        // the hand pad's hands, tracked while it is on (asked for the first time it is turned on, not when the space opens)
        .task(id: model.handPadOn) {
            guard model.handPadOn, HandTrackingProvider.isSupported else { return }
            let handSession = ARKitSession(), hands = HandTrackingProvider()
            // (the log says whether the person let the app see the hands: denied once, it stays so until Settings changes it)
            let allowed = await handSession.queryAuthorization(for: [.handTracking])
            NSLog("hz: hand tracking allowed: \(allowed[.handTracking].map { "\($0)" } ?? "unknown")")
            do { try await handSession.run([hands]) } catch { NSLog("hz: hand tracking did not start: \(error)"); return }
            NSLog("hz: hand pad on")
            await withTaskCancellationHandler {
                for await u in hands.anchorUpdates {
                    let head = world.state == .running ? world.queryDeviceAnchor(atTimestamp: CACurrentMediaTime())?.originFromAnchorTransform : nil
                    if u.event == .removed { model.hands.lost(u.anchor.chirality) } else { model.hands.update(u.anchor, head: head) }
                }
            } onCancel: { handSession.stop() }
            model.hands.reset()
        }
        .task {
            if WorldTrackingProvider.isSupported { try? await session.run([world]) }
            // (checks: -hzRayAt x,y,z presses and lets go at that point of the scene, from the head, 4 s after the space opened)
            let args = ProcessInfo.processInfo.arguments
            if let i = args.firstIndex(of: "-hzRayAt"), i + 1 < args.count {
                let p = args[i + 1].split(separator: ",").compactMap { Float($0) }
                guard p.count == 3 else { return }
                try? await Task.sleep(for: .seconds(4))
                let head = renderer.sceneFromSpace(headInSpace())
                let d = simd_normalize(SIMD3(p[0], p[1], p[2]) - head)
                NSLog("hz: ray from \(head) to \(p)")
                model.bridge.ray(3, origin: head, direction: d)
                model.bridge.ray(1, origin: head, direction: d)
                try? await Task.sleep(for: .milliseconds(100))
                model.bridge.ray(2, origin: head, direction: d)
            }
        }
    }

    /// (the card's own presses are the page's)
    static func onCard(_ e: Entity) -> Bool {
        var x: Entity? = e
        while let y = x { if y.name == "hz-card" { return true }; x = y.parent }
        return false
    }

    /// the head's height above the space's floor, once world tracking gives it
    private func headHeight() -> Float? {
        guard world.state == .running, let a = world.queryDeviceAnchor(atTimestamp: CACurrentMediaTime()), a.isTracked else { return nil }
        let y = a.originFromAnchorTransform.columns.3.y
        return y > 0.3 && y < 2.5 ? y : nil
    }

    /// where the head is in the space (the device's place when world tracking runs, else straight above the origin)
    private func headInSpace() -> SIMD3<Float> {
        if world.state == .running, let a = world.queryDeviceAnchor(atTimestamp: CACurrentMediaTime()) {
            let c = a.originFromAnchorTransform.columns.3
            return SIMD3(c.x, c.y, c.z)
        }
        return SIMD3(0, renderer.eyeHeight, 0)
    }
}
#endif

#if os(iOS)
/// iPhone and iPad (§3.4): the card, or AR - the 3D through the camera on a table or the floor - when the stack allows mixed
struct StyleBar: View {
    @Environment(PlayerModel.self) private var model
    var body: some View {
        HStack(spacing: 12) {
            ForEach(model.usableStyles, id: \.self) { st in
                Button {
                    model.style = st
                    model.tellShown()
                } label: { Label(st == "mixed" ? "AR" : "カード", systemImage: st == "mixed" ? "arkit" : "rectangle") }
                    .buttonStyle(.bordered)
                    .tint(model.style == st ? .accentColor : nil)
            }
        }
    }
}

/// AR: the scene through the camera, put on the first table or floor found (what the camera looks at on it, 1 = 1 m; two
/// fingers make it smaller or larger), with the card over it in a corner; a touch on a shape is a ray from the camera
struct ARCardView: View {
    @Environment(PlayerModel.self) private var model
    var body: some View {
        GeometryReader { geo in
            let w = min(geo.size.width * (geo.size.width > geo.size.height ? 0.42 : 0.9), 640)
            let h = w * 0.62
            ZStack(alignment: .bottomLeading) {
                ARSceneView(model: model).ignoresSafeArea()
                VStack(alignment: .leading, spacing: 6) {
                    WebHost(model: model, active: true)
                        .frame(width: w, height: h)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                    StyleBar().environment(model)
                }
                .padding(10)
            }
        }
    }
}

struct ARSceneView: UIViewRepresentable {
    let model: PlayerModel

    @MainActor final class Coordinator: NSObject {
        let renderer = Scene3DRenderer()
        weak var view: ARView?
        var model: PlayerModel?
        var pressFrom: SIMD3<Float>?
        var baseScale: Float = 1

        /// a touch on the AR view: pressed, moved, let go - a ray from the camera through it, in the scene
        @objc func press(_ g: UILongPressGestureRecognizer) {
            guard let v = view, let m = model, let r = v.ray(through: g.location(in: v)) else { return }
            let o = renderer.sceneFromSpace(r.origin)
            let d = simd_normalize(renderer.sceneFromSpace(r.origin + r.direction) - o)
            switch g.state {
            case .began: pressFrom = o; m.bridge.ray(3, origin: o, direction: d); m.bridge.ray(1, origin: o, direction: d)
            case .changed: m.bridge.ray(3, origin: o, direction: d)
            case .ended, .cancelled: if pressFrom != nil { m.bridge.ray(2, origin: o, direction: d) }; pressFrom = nil
            default: break
            }
        }
        /// two fingers: the scene smaller or larger on its table
        @objc func pinch(_ g: UIPinchGestureRecognizer) {
            if g.state == .began { baseScale = renderer.rig.scale.x }
            let s = max(0.01, min(10, baseScale * Float(g.scale)))
            renderer.rig.scale = SIMD3(repeating: s)
        }
    }
    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> ARView {
        let c = context.coordinator
        let v = ARView(frame: .zero, cameraMode: .ar, automaticallyConfigureSession: false)
        let cfg = ARWorldTrackingConfiguration()
        cfg.planeDetection = [.horizontal]
        cfg.environmentTexturing = .automatic
        v.session.run(cfg)
        c.view = v; c.model = model
        let r = c.renderer
        r.showSky = false
        r.groundShadows = true
        r.placement = .volume(size: SIMD3(1, 0, 1)) // (what the camera looks at, on the table's surface)
        let anchor = AnchorEntity(.plane(.horizontal, classification: .any, minimumBounds: SIMD2(0.2, 0.2)))
        anchor.addChild(r.rig)
        v.scene.addAnchor(anchor)
        let bridge = model.bridge
        r.tick = v.scene.subscribe(to: SceneEvents.Update.self) { _ in MainActor.assumeIsolated {
            if let cam = c.view?.cameraTransform.translation { r.viewerEye = r.sceneFromSpace(cam) }
            r.apply(bridge)
        } }
        let press = UILongPressGestureRecognizer(target: c, action: #selector(Coordinator.press(_:)))
        press.minimumPressDuration = 0
        v.addGestureRecognizer(press)
        v.addGestureRecognizer(UIPinchGestureRecognizer(target: c, action: #selector(Coordinator.pinch(_:))))
        return v
    }
    func updateUIView(_ v: ARView, context: Context) {}
    static func dismantleUIView(_ v: ARView, coordinator: Coordinator) {
        v.session.pause()
        coordinator.renderer.tick = nil
    }
}
#endif
