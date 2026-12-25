// VR headsets in the web player (VR-SPEC-ja.md §3, WebXR): the 3D the card shows - its 3D space, else its first scene3D
// window - seen all round in a headset (Meta Quest's browser, Safari on Apple Vision Pro), as the card shows it on a screen.
// player.js loads this where the browser says a VR (or AR) session can be had, and attach() puts VR / AR buttons on the page.
//
//   - Where you stand: the scene's main camera. The headset starts at the camera's place, facing the way it faces (turned
//     about the up axis only: the horizon stays level), and moves and turns from there; a script that moves the camera moves
//     you. Metres are metres. AR (Quest 3) shows the room behind the scene instead of its sky.
//   - Drawing: the frames the worker sends (scene3d.js keeps the last of the scene VR shows, the worker says which), drawn with
//     WebGL 2 (scene3d-gl.js, the same shading) for each eye, all round; the card's own pictures are not drawn meanwhile.
//   - The card: a panel in front of you, the card as the screen shows it - its two layers (the one under the 3D and the one
//     over it: buttons, fields, the card's picture; player.js hands them over, xrLayers) and its other 3D views - placed where
//     the card's view of the 3D lines up with the world: from where you start, the 3D seen through the panel is the card's
//     picture, and it goes on past the panel's edges. Things nearer than the panel stand out of it. The panel goes with the
//     camera (as the card's window does), tilted as it looks.
//   - Pointing: a controller's or hand's ray, or Vision Pro's look-and-pinch, is the pointer. On the panel (outside its 3D
//     view, or on the layer over it) it is the mouse on the card; elsewhere it points into the 3D (PlayerHost.RAY): a press
//     and a release click the node it points at (mouseDown, mouseUp, clickNode3D, clickPoint3D), mouseWithin follows it. A
//     controller's ray is drawn. A thumbstick gives the arrow keys.
self.hzXr = (function () {
  "use strict";
  const PRESS = 1, RELEASE = 2, MOVE = 3, GONE = 4;
  const RAY_LENGTH = 4, STICK_ON = 0.6, STICK_OFF = 0.4, ARROWS = [[37, 0, -1], [39, 0, 1], [38, 1, -1], [40, 1, 1]];
  /** the card panel: its width in metres, and the nearest it comes (a small 3D view would put it at your nose otherwise) */
  const PANEL_WIDTH = 1.6, PANEL_NEAREST = 0.6, PANEL_DEFAULT = 1.0, BACKDROP = 200;
  /** a press this near a button or field (card pixels at 1920 wide, as a share of the card's width) is on it: Vision Pro's
   *  look-and-pinch lands where the eyes were, a degree or so off, and a small button (card 3's 100×40) was missed into the
   *  3D behind it (a ball thrown); held there, the press stays on it unless the pointer goes a good way off */
  const SNAP = 28 / 1920, SNAP_KINDS = new Set(["button", "popup", "checkbox", "radio", "textbox", "list"]);
  const IDENTITY = new Float32Array([1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1]);
  /** the headset's resolution, a fraction of the full one (?xrscale=0.7: faster on a slow headset; Vision Pro's Safari takes no notice of it) */
  const SCALE = (() => { const m = /[?&]xrscale=([0-9.]+)/.exec(location.search); const v = m ? parseFloat(m[1]) : 1; return v > 0.2 && v <= 2 ? v : 1; })();
  let api = null, bar = null, vrButton = null, arButton = null, padButton = null, session = null, shownPanel = null, shownCard = null;

  // ------------------------------------------------------------------ 4x4 matrices (columns, as WebXR's and the shaders')
  function mul(a, b) {
    const o = new Float32Array(16);
    for (let c = 0; c < 4; c++) for (let r = 0; r < 4; r++) {
      let s = 0;
      for (let k = 0; k < 4; k++) s += a[k * 4 + r] * b[c * 4 + k];
      o[c * 4 + r] = s;
    }
    return o;
  }
  /** a 4x4's inverse (a projection times a view: not rigid) */
  function invert(m) {
    const o = new Float32Array(16);
    const [a00, a01, a02, a03, a10, a11, a12, a13, a20, a21, a22, a23, a30, a31, a32, a33] = m;
    const b00 = a00 * a11 - a01 * a10, b01 = a00 * a12 - a02 * a10, b02 = a00 * a13 - a03 * a10, b03 = a01 * a12 - a02 * a11;
    const b04 = a01 * a13 - a03 * a11, b05 = a02 * a13 - a03 * a12, b06 = a20 * a31 - a21 * a30, b07 = a20 * a32 - a22 * a30;
    const b08 = a20 * a33 - a23 * a30, b09 = a21 * a32 - a22 * a31, b10 = a21 * a33 - a23 * a31, b11 = a22 * a33 - a23 * a32;
    const det = b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06, k = det ? 1 / det : 0;
    o[0] = (a11 * b11 - a12 * b10 + a13 * b09) * k; o[1] = (a02 * b10 - a01 * b11 - a03 * b09) * k;
    o[2] = (a31 * b05 - a32 * b04 + a33 * b03) * k; o[3] = (a22 * b04 - a21 * b05 - a23 * b03) * k;
    o[4] = (a12 * b08 - a10 * b11 - a13 * b07) * k; o[5] = (a00 * b11 - a02 * b08 + a03 * b07) * k;
    o[6] = (a32 * b02 - a30 * b05 - a33 * b01) * k; o[7] = (a20 * b05 - a22 * b02 + a23 * b01) * k;
    o[8] = (a10 * b10 - a11 * b08 + a13 * b06) * k; o[9] = (a01 * b08 - a00 * b10 - a03 * b06) * k;
    o[10] = (a30 * b04 - a31 * b02 + a33 * b00) * k; o[11] = (a21 * b02 - a20 * b04 - a23 * b00) * k;
    o[12] = (a11 * b07 - a10 * b09 - a12 * b06) * k; o[13] = (a00 * b09 - a01 * b07 + a02 * b06) * k;
    o[14] = (a31 * b01 - a30 * b03 - a32 * b00) * k; o[15] = (a20 * b03 - a21 * b01 + a22 * b00) * k;
    return o;
  }
  function apply(m, p, w) { return [m[0] * p[0] + m[4] * p[1] + m[8] * p[2] + m[12] * w, m[1] * p[0] + m[5] * p[1] + m[9] * p[2] + m[13] * w, m[2] * p[0] + m[6] * p[1] + m[10] * p[2] + m[14] * w]; }
  function rotate(q, v) { // a quaternion (x, y, z, w) turning a vector
    const [x, y, z, w] = q, tx = 2 * (y * v[2] - z * v[1]), ty = 2 * (z * v[0] - x * v[2]), tz = 2 * (x * v[1] - y * v[0]);
    return [v[0] + w * tx + y * tz - z * ty, v[1] + w * ty + z * tx - x * tz, v[2] + w * tz + x * ty - y * tx];
  }
  /** the camera's heading about the up axis, radians (Panorama3D.yawOf: looking straight up or down, its up says) */
  function yawOf(q) {
    let f = rotate(q, [0, 0, -1]);
    if (Math.abs(f[0]) < 1e-6 && Math.abs(f[2]) < 1e-6) { const u = rotate(q, [0, 1, 0]); f = f[1] > 0 ? [-u[0], 0, -u[2]] : [u[0], 0, u[2]]; }
    return Math.atan2(-f[0], -f[2]);
  }
  /** where the headset's space is in the scene: at the camera, turned by its heading (and the way back) */
  function rigOf(cam) {
    const yaw = yawOf([cam[3], cam[4], cam[5], cam[6]]), c = Math.cos(yaw), s = Math.sin(yaw);
    const rig = new Float32Array([c, 0, -s, 0, 0, 1, 0, 0, s, 0, c, 0, cam[0], cam[1], cam[2], 1]);
    const tx = -cam[0], ty = -cam[1], tz = -cam[2];
    const inverse = new Float32Array([c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0, c * tx - s * tz, ty, s * tx + c * tz, 1]);
    return { rig, inverse };
  }
  function qmul(a, b) {
    return [a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1], a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
      a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3], a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]];
  }
  const add = (a, b, k) => [a[0] + b[0] * k, a[1] + b[1] * k, a[2] + b[2] * k];
  const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];

  /**
   * Where the card's panel is in the headset's space (the rig's: the camera at its origin, turned by its heading): the card
   * (cw x ch canvas pixels) with its 3D view (key's rectangle in views: key, x, y, w, h …) set so the view's field of view
   * spans it from the camera - the world seen through it is the card's picture. No view of it (or an orthographic camera):
   * the card ahead at PANEL_DEFAULT. {c (centre), r, u (half width and height along the panel), hole (the view's uv rect)}
   */
  function panelOf(f, views, cw, ch) {
    let rect = null;
    if (f && views) for (let i = 0; i + 4 < views.length; i += 5) if (views[i] === f.key) { rect = views.slice(i + 1, i + 5); break; }
    const fov = f && f.cam.length > 9 ? f.cam[9] : 50, ortho = f && f.cam.length > 10 && f.cam[10] === 1;
    let d = PANEL_DEFAULT, k = PANEL_WIDTH / cw, dx = 0, dy = 0;
    if (rect && rect[3] > 0 && !ortho) {
      const t = Math.tan(fov * Math.PI / 360);
      d = Math.max(PANEL_NEAREST, rect[3] * PANEL_WIDTH / cw / 2 / t);
      k = 2 * d * t / rect[3];
      dx = rect[0] + rect[2] / 2 - cw / 2; dy = rect[1] + rect[3] / 2 - ch / 2;
    }
    // the camera's turn left after its heading (the rig's): its pitch and roll
    let q = [0, 0, 0, 1];
    if (f) {
      const qc = [f.cam[3], f.cam[4], f.cam[5], f.cam[6]], yaw = yawOf(qc);
      q = qmul([0, Math.sin(-yaw / 2), 0, Math.cos(-yaw / 2)], qc);
    }
    const r = rotate(q, [cw * k / 2, 0, 0]), u = rotate(q, [0, ch * k / 2, 0]), c = rotate(q, [-dx * k, dy * k, -d]);
    // (a side of the view on the card's edge, or within a pixel of it: the hole goes on past that edge. The edge's pixels, half
    // on the panel, are shaded at their centres just off it - outside the hole - and drew the under layer's edge there: a
    // faint frame round a card that is all 3D, 2026-12-12)
    const lo = (v, size) => v <= 1 ? -1 : v / size, hi = (v, size) => v >= size - 1 ? 2 : v / size;
    const hole = rect ? [lo(rect[0], cw), lo(rect[1], ch), hi(rect[0] + rect[2], cw), hi(rect[1] + rect[3], ch)] : null;
    return { c, r, u, n: rotate(q, [0, 0, 1]), hole, cw, ch };
  }
  /** a pose (as WebXR gives one) for a ray from o along d */
  function poseFrom(o, d) {
    const n = Math.hypot(d[0], d[1], d[2]) || 1, v = [d[0] / n, d[1] / n, d[2] / n];
    // the turn taking -Z to v (half way round it about y)
    let q = [v[1], -v[0], 0, 1 - v[2]];
    const m = Math.hypot(q[0], q[1], q[2], q[3]);
    q = m < 1e-6 ? [0, 1, 0, 0] : [q[0] / m, q[1] / m, q[2] / m, q[3] / m];
    return { transform: { position: { x: o[0], y: o[1], z: o[2] }, orientation: { x: q[0], y: q[1], z: q[2], w: q[3] } } };
  }
  /** a point of the panel at uv (0,0 its top left) */
  /** an eye's pixels a card pixel on the panel (a dithered scene's dots: Shading3DGlsl.DITHER), from the eye at e (the
   *  panel's space) with a viewport vh pixels high and the projection's vertical scale py (1 / tan(half the fov)) */
  function dotOf(p, e, vh, py) {
    const ch = api && api.cardSize ? api.cardSize()[1] : 0;
    const dist = Math.hypot(p.c[0] - e[0], p.c[1] - e[1], p.c[2] - e[2]);
    if (!(ch > 0) || !(dist > 0) || !(py > 0)) return 1;
    return vh / 2 * py * 2 * Math.hypot(p.u[0], p.u[1], p.u[2]) / dist / ch;
  }
  function panelPoint(p, s, t) { return add(add(p.c, p.r, s * 2 - 1), p.u, 1 - t * 2); }
  /** where a ray (in the headset's space) meets the panel: {s, t (uv), d (how far)}, or null */
  function panelHit(p, o, dir) {
    const den = dot(dir, p.n);
    if (Math.abs(den) < 1e-6) return null;
    const d = dot([p.c[0] - o[0], p.c[1] - o[1], p.c[2] - o[2]], p.n) / den;
    if (d <= 0) return null;
    const x = add(o, dir, d), rel = [x[0] - p.c[0], x[1] - p.c[1], x[2] - p.c[2]];
    const s = (dot(rel, p.r) / dot(p.r, p.r) + 1) / 2, t = (1 - dot(rel, p.u) / dot(p.u, p.u)) / 2;
    return { s, t, d };
  }

  /** a pose's ray (its -z) in the scene */
  function rayOf(pose, rig) {
    const t = pose.transform, p = t.position, o = t.orientation;
    const d = rotate([o.x, o.y, o.z, o.w], [0, 0, -1]);
    return { o: apply(rig, [p.x, p.y, p.z], 1), d: apply(rig, d, 0) };
  }

  // ------------------------------------------------------------------ the hand pad
  /** The hand pad (REALITYKIT-SPEC-ja.md §9.7, HandPad.swift in the Apple app) from WebXR's hand joints: the left hand loosely
   *  closed (middle and ring fingers curled) and its thumb moved is the stick, measured in the hand's own space from where
   *  the thumb rested when it closed; the right thumb on its middle, ring or little finger is button 1, 2 or 3 (the index
   *  finger away). The thumb on the index finger is left alone: the system's pinch. The state goes to the page as the
   *  app's does (player.html hzHandPad). An export offers it (data-handpad="on": a 手のパッド button on the VR bar) */
  function handPad() {
    const STILL = 0.4, FULL = 0.8, REACH_TAKE = 4.5, REACH_KEEP = 5.5, TAP_NEAR = 1.3, PRESS = 1.8, LET_GO = 3.0, INDEX_AWAY = 4.0, SETTLE = 3;
    let held = false, middle = null, stickV = [0, 0], bits = 0, sent = null;
    const touching = [false, false, false], frames = [0, 0, 0];
    let ring = null, knob = null, mark = null; // (what is drawn this frame: in the headset's space)
    const at = (frame, src, space, name) => {
      const j = src.hand.get(name);
      const p = j ? frame.getJointPose(j, space) : null;
      return p ? p.transform : null;
    };
    const pos = (t) => [t.position.x, t.position.y, t.position.z];
    const dist = (a, b) => Math.hypot(a[0] - b[0], a[1] - b[1], a[2] - b[2]);
    const sub = (a, b) => [a[0] - b[0], a[1] - b[1], a[2] - b[2]];
    const dot3 = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    function flush(force) {
      const now = [stickV[0], stickV[1], bits];
      if (!force && sent && sent[2] === bits && Math.hypot(now[0] - sent[0], now[1] - sent[1]) < 0.02
        && !(now[0] === 0 && now[1] === 0 && (sent[0] || sent[1]))) return;
      sent = now;
      if (window.hzHandPad) window.hzHandPad(now[0], now[1], now[2]);
    }
    function letGoStick() { if (held) { held = false; stickV = [0, 0]; knob = null; flush(); } }
    function stickHand(frame, src, space, head) {
      ring = null;
      const wrist = at(frame, src, space, "wrist"), thumbT = at(frame, src, space, "thumb-tip"), indexT = at(frame, src, space, "index-finger-tip");
      const knuckle = at(frame, src, space, "index-finger-phalanx-proximal");
      if (!wrist || !thumbT || !indexT || !knuckle) { letGoStick(); return; }
      const w = pos(wrist);
      let reach = 0, n = 0;
      for (const f of ["middle-finger", "ring-finger"]) {
        const tip = at(frame, src, space, f + "-tip"), base = at(frame, src, space, f + "-phalanx-proximal");
        if (tip && base) { reach += (dist(pos(tip), w) - dist(pos(base), w)) * 100; n++; }
      }
      if (!n) { letGoStick(); return; }
      reach /= n;
      const tap = dist(pos(thumbT), pos(indexT)) * 100;
      const on = (held ? reach < REACH_KEEP : reach < REACH_TAKE) && tap > TAP_NEAR;
      const k = pos(knuckle);
      ring = { c: [k[0], k[1] + 0.08, k[2]], on };
      if (!on) { letGoStick(); return; }
      // the thumb's tip in the hand's own space (the wrist's), cm
      const inv = wrist.inverse.matrix, tp = pos(thumbT);
      const t = [0, 1, 2].map((r) => (inv[r] * tp[0] + inv[4 + r] * tp[1] + inv[8 + r] * tp[2] + inv[12 + r]) * 100);
      if (!held) { held = true; middle = t.slice(); }
      // (a floating middle: the thumb beyond the full reach drags it along, so the other way is always within reach)
      let d = sub(t, middle);
      const far = Math.hypot(d[0], d[1], d[2]), most = STILL + FULL;
      if (far > most) { middle = middle.map((m, i) => m + d[i] * (1 - most / far)); d = sub(t, middle); }
      const m = wrist.matrix, room = [0, 1, 2].map((r) => m[r] * d[0] + m[4 + r] * d[1] + m[8 + r] * d[2]);
      // the way as the eyes see it: the head's right, and up (raised) or away (pushed) - whichever is more
      const h = head ? head.matrix : IDENTITY;
      const right = [h[0], h[1], h[2]], up = [h[4], h[5], h[6]], away = [-h[8], -h[9], -h[10]];
      const raised = dot3(room, up), pushed = dot3(room, away);
      const seen = [dot3(room, right), Math.abs(raised) > Math.abs(pushed) ? raised : pushed];
      const len = Math.hypot(seen[0], seen[1]);
      let v = [0, 0];
      if (len > STILL) { const f = Math.min(1, (len - STILL) / FULL) / len; v = [seen[0] * f, seen[1] * f]; }
      stickV = [v[0], -v[1]];
      knob = [0, 1, 2].map((i) => ring.c[i] + (right[i] * v[0] + up[i] * v[1]) * 0.03);
      flush();
    }
    function buttonHand(frame, src, space) {
      mark = null;
      const thumbT = at(frame, src, space, "thumb-tip");
      if (!thumbT) return;
      const th = pos(thumbT);
      const cm = (name) => { const j = at(frame, src, space, name); return j ? dist(pos(j), th) * 100 : null; };
      const indexD = cm("index-finger-tip") ?? 0;
      const ds = [cm("middle-finger-tip"), cm("ring-finger-tip"), cm("pinky-finger-tip")];
      let b = 0;
      for (let i = 0; i < 3; i++) {
        const d = ds[i];
        if (d == null) { if (touching[i]) b |= 1 << i; continue; }
        if (touching[i]) { if (d > LET_GO) { touching[i] = false; frames[i] = 0; } }
        else {
          const others = ds.filter((x, j) => j !== i && x != null);
          const near = d < PRESS && others.every((x) => x > d + 0.5) && indexD > INDEX_AWAY;
          frames[i] = near ? frames[i] + 1 : 0;
          if (frames[i] >= SETTLE) touching[i] = true;
        }
        if (touching[i]) b |= 1 << i;
      }
      bits = b;
      if (b) mark = th;
      flush();
    }
    return {
      /** each frame: the hands as tracking sees them (head: the viewer's transform) */
      update(frame, sources, space, head) {
        let left = false, right = false;
        for (const src of sources) {
          if (!src.hand || !frame.getJointPose) continue;
          if (src.handedness === "left") { left = true; stickHand(frame, src, space, head); }
          else if (src.handedness === "right") { right = true; buttonHand(frame, src, space); }
        }
        if (!left) { ring = null; letGoStick(); }
        if (!right && (bits || touching.some((x) => x))) { touching.fill(false); frames.fill(0); bits = 0; mark = null; flush(); }
      },
      /** everything let go (the session over, the pad turned off) */
      reset() { held = false; stickV = [0, 0]; bits = 0; touching.fill(false); frames.fill(0); ring = knob = mark = null; flush(true); },
      /** the ring over the stick hand, the stick's ball, the pressed thumb: lines to draw ([rays, colour]) */
      lines() {
        const out = [];
        const circle = (c, r, n) => { const l = []; for (let i = 0; i < n; i++) { const a = i / n * Math.PI * 2, b = (i + 1) / n * Math.PI * 2;
          const p = [c[0] + Math.cos(a) * r, c[1], c[2] + Math.sin(a) * r], q = [c[0] + Math.cos(b) * r, c[1], c[2] + Math.sin(b) * r];
          const d = sub(q, p), len = Math.hypot(d[0], d[1], d[2]); l.push({ o: p, d: d.map((x) => x / len), len }); } return l; };
        const cross = (c, r) => [[1, 0, 0], [0, 1, 0], [0, 0, 1]].map((d) => ({ o: [c[0] - d[0] * r, c[1] - d[1] * r, c[2] - d[2] * r], d, len: 2 * r }));
        if (ring) out.push([circle(ring.c, 0.04, 20), ring.on ? [0.45, 0.8, 1, 0.8] : [1, 1, 1, 0.3]]);
        if (knob) out.push([cross(knob, 0.012), [0.45, 0.8, 1, 1]]);
        if (mark) out.push([cross(mark, 0.012), [1, 0.8, 0.3, 1]]);
        return out;
      },
    };
  }
  /** the hand pad turned on with the VR bar's button (kept in this browser) */
  const HANDPAD_KEY = "hyperzebra-handpad";
  const handPadOffered = () => document.documentElement.dataset.handpad === "on";
  const handPadOn = () => { try { return handPadOffered() && localStorage.getItem(HANDPAD_KEY) === "on"; } catch (e) { return false; } };

  // ------------------------------------------------------------------ the session
  function enter(mode) {
    if (session) { session.end(); return; }
    // (before the stack's first 3D - on a title - it is not there yet: the button did nothing there until 2026-12-15)
    const loading = api.loadScene3d();
    // (a touch screen's keyboard put away: Vision Pro's stayed up over the headset's view)
    if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
    // (asked first, while the click still counts as the user's: Safari wants that)
    navigator.xr.requestSession(mode, { optionalFeatures: ["local-floor", "hand-tracking"] })
      .then((s) => loading.then((scene3d) => { if (scene3d) return run(s, mode, scene3d); s.end(); throw new Error("scene3d.js is missing"); }))
      .catch((e) => { console.warn("VR: " + e); api.status && api.status("VR could not start: " + (e && e.message || e)); });
  }

  async function run(s, mode, scene3d) {
    session = s;
    // (the headset's view is the page in front: the key target blurred above, or the page's blur as the session opens, said the
    // page was left, and a stack that pauses when inactive - the default - stood still in VR: its clips, motions and videos.
    // VR-SPEC-ja.md §9.6, 2026-12-11)
    api.inXr = true;
    if (api.setInBack) api.setInBack(false);
    const ar = mode === "immersive-ar";
    let gl = null, pointerProgram = null, card = null, near = 0, far = 0, space = null;
    const held = new Map(); // input source → { pressed, keys: Set of arrow codes held }
    const pad = handPadOn() ? handPad() : null;
    /** the 3D's drawing (scene3d-gl.js), made once its shaders are known: at the start, or - a session started on a card
     *  without 3D, before any - when the worker's first 3D comes; the card is its panel in the dark until then */
    const renderer = { gl3d: null,
      make() { if (!this.gl3d && scene3d.glsl()) this.gl3d = self.hzScene3dGl(gl, scene3d.glsl(), scene3d.store); },
      draw(f, target) { this.gl3d.draw(f, target); } };
    let pointer = null, lastSent = null, lastSentAt = 0, onCard = false, cardPress = false, panel = null;
    /** where a held press was last: let go there when the pointer is gone at the release (Vision Pro's look-and-pinch
     *  pointer goes away as the fingers part: no pose at selectend) - {s, t} on the card, or the 3D ray */
    let lastCard = null, lastWorld = null, stuck = null;
    let base = null, anchored = false;
    const ended = () => {
      session = null;
      api.inXr = false;
      api.xrLayers = null;
      scene3d.showing(false);
      for (const h of held.values()) for (const code of h.keys) api.padKey(false, code, 0, 0, 0);
      if (cardPress) api.xrMouse(RELEASE, 0, 0);
      api.xrPress(false);
      if (pad) pad.reset();
      api.xrRay(GONE, [0, 0, 0], [0, 0, -1]);
      if (card) card.dispose();
      label(false);
    };
    s.addEventListener("end", ended);
    try {
      await scene3d.loadGl();
      const canvas = document.createElement("canvas");
      gl = canvas.getContext("webgl2", { xrCompatible: true, antialias: false, alpha: ar });
      if (!gl) throw new Error("this browser has no WebGL 2");
      if (gl.makeXRCompatible) await gl.makeXRCompatible();
      renderer.make();
      pointerProgram = linePrograms(gl);
      card = cardPanel(gl, scene3d, renderer);
      s.updateRenderState({ baseLayer: new XRWebGLLayer(s, gl, { antialias: true, alpha: ar, framebufferScaleFactor: SCALE }) });
      base = space = await s.requestReferenceSpace("local");
      // the headset recentred (Vision Pro: the Digital Crown held): the card ahead again, from where the head is then
      if (base.addEventListener) base.addEventListener("reset", () => { anchored = false; space = base; });
    } catch (e) {
      console.warn("VR: " + e);
      s.end();
      return;
    }
    // the card's layers from now on, as the worker draws them (it composes for the headset now: WebScene3d.composes), and
    // the whole card at once to begin with
    api.xrLayers = (m, w, h) => card.layers(m, w, h);
    scene3d.showing(true);
    // the card's layers at its own size at least (the page shows it smaller in a small window: blurry on the panel)
    const SCALE_WORD = 13, pageScale = Atomics.load(api.shared, SCALE_WORD) / 1000;
    if (pageScale > 0 && pageScale < 1) api.setScale(1); else api.redraw();
    s.addEventListener("end", () => { if (pageScale > 0 && pageScale < 1) api.setScale(pageScale); });
    label(true, mode);

    /** a pose's ray: in the scene (for the 3D) and in the headset's space (for the panel), and where it meets the card */
    const aim = (pose, f, exact) => {
      const local = rayOf(pose, IDENTITY), hit = panel ? panelHit(panel, local.o, local.d) : null;
      const inside = !!hit && hit.s >= 0 && hit.s <= 1 && hit.t >= 0 && hit.t <= 1;
      // the card's: on it, but not where its 3D view shows through (unless the layer over the 3D has something there)
      const cardOwn = inside && (!panel.hole || !(hit.s >= panel.hole[0] && hit.s <= panel.hole[2] && hit.t >= panel.hole[1] && hit.t <= panel.hole[3])
        || card.overAt(hit.s, hit.t, exact));
      return { world: f ? rayOf(pose, rigOf(f.cam).rig) : null, hit, cardOwn };
    };
    /** a press with no pose yet (Vision Pro's look-and-pinch: its pointer appears with the pinch) → whether it was let go
     *  meanwhile; pressed at the source's first frame with a pose */
    const waiting = new Map(), lastPoses = new Map();
    let gaze = false; // look-and-pinch seen (Vision Pro): the hands' rays are not how it points, not drawn nor followed
    /** the hands' pointing rays this frame (hand source → pose), made from their joints: from about the shoulder through the
     *  knuckle of the index finger - it hardly moves as the fingers pinch, so a pinch lands where the hand pointed */
    const handRays = new Map();
    let hovered = []; // [{part, held}] the buttons the hands point at (outlined), one per hand
    /** each hand's thumb-to-index-tip gap this frame (m): the one pinching has its fingers together */
    const pinchGaps = new Map();
    /** a look-and-pinch's hand, kept from its press to its release (the fingers part at the release) */
    const pressedWith = new Map();
    const PINCHED = 0.03;
    /** the hand a press is with: the pinching hand itself, or Vision Pro's look-and-pinch's - the hand whose fingers are
     *  together (else its handedness, else the pointing one) - its ray is the press's, not the eyes' */
    function handOf(src, down) {
      if (src.hand) return handRays.has(src) ? src : null;
      if (!down && pressedWith.has(src)) { const h = pressedWith.get(src); pressedWith.delete(src); return handRays.has(h) ? h : null; }
      if (!handRays.size) return null;
      let hand = null, gap = PINCHED;
      for (const h of handRays.keys()) { const g = pinchGaps.get(h); if (g !== undefined && g < gap) { gap = g; hand = h; } }
      if (!hand) for (const h of handRays.keys()) if (h.handedness === src.handedness) { hand = h; break; }
      if (!hand) hand = pointer && handRays.has(pointer) ? pointer : handRays.keys().next().value;
      if (down) pressedWith.set(src, hand);
      return hand;
    }
    /** a hand's thumb-to-index-tip gap, or undefined */
    function pinchGap(frame, src) {
      try {
        const a = frame.getJointPose(src.hand.get("thumb-tip"), space), b = frame.getJointPose(src.hand.get("index-finger-tip"), space);
        if (!a || !b) return undefined;
        const p = a.transform.position, q = b.transform.position;
        return Math.hypot(p.x - q.x, p.y - q.y, p.z - q.z);
      } catch (e) { return undefined; }
    }
    const press = (e, down) => {
      const src = e.inputSource;
      if (src.targetRayMode === "transient-pointer") gaze = true;
      // (look-and-pinch: where the eyes were is the press's, its own ray - the pinching hand's ray, from the shoulder through
      // the knuckle, went where the hand rested: a tap on the right walked the boy left, 2026-12-05 Vision Pro check; the hand's
      // only when the pinch has no pose at all)
      let own = null;
      if (src.targetRayMode === "transient-pointer") { try { own = e.frame.getPose(src.targetRaySpace, space); } catch (x) { own = null; } }
      const hand = own ? null : handOf(src, down);
      if (hand) {
        if (down) pointer = hand;
        if (down || pointer === hand) pressAt(hand, handRays.get(hand), down); else letGo();
        return;
      }
      let pose = own;
      if (!pose) try { pose = e.frame.getPose(src.targetRaySpace, space); } catch (x) { pose = null; }
      if (!pose && down) pose = lastPoses.get(src) || null;
      if (!pose && down) { waiting.set(src, false); return; }
      if (!down && waiting.has(src)) { waiting.set(src, true); return; }
      if (!pose) { letGo(); return; }
      pressAt(src, pose, down);
    };
    function pressAt(src, pose, down) {
      const f = scene3d.frame(), a = aim(pose, f, down);
      pointer = src;
      if (down) { // near a button: on it
        stuck = a.hit ? partNear(a.hit.s, a.hit.t, SNAP) : null;
        if (stuck) { a.cardOwn = true; a.hit = { s: stuck.s, t: stuck.t, d: a.hit.d }; }
      } else if (stuck && cardPress) a.hit = keepOn(a.hit);
      if (down ? a.cardOwn : cardPress) { // the mouse on the card (held: it stays the card's until let go)
        if (!onCard && !cardPress) { api.xrRay(GONE, [0, 0, 0], [0, 0, -1]); onCard = true; }
        // (a release off the card: where it was last on it, clamped to the card, as a mouse let go outside)
        const at = a.hit ? { s: Math.max(0, Math.min(1, a.hit.s)), t: Math.max(0, Math.min(1, a.hit.t)) } : lastCard || { s: 0, t: 0 };
        cardPress = down; lastCard = down ? at : null;
        if (!down) stuck = null;
        api.xrMouse(down ? PRESS : RELEASE, at.s, at.t);
        return;
      }
      if (!a.world) { if (!down) letGo(); return; }
      onCard = false;
      if (down) api.xrPress(true);
      api.xrRay(down ? PRESS : RELEASE, a.world.o, a.world.d);
      if (!down) api.xrPress(false);
      lastWorld = down ? a.world : null;
      lastSent = a.world; lastSentAt = performance.now();
    }
    /** a held press let go where it was last (its pointer has no pose any more, or is gone) */
    /** a hand's pointing ray (a pose in the headset's space) from its joints, or null */
    function handRay(frame, src, head) {
      if (!frame.getJointPose || !src.hand.get) return null;
      let k = null;
      try { const j = src.hand.get("index-finger-metacarpal"); k = j ? frame.getJointPose(j, space) : null; } catch (e) { k = null; }
      if (!k) return null;
      const hp = head.transform.position, ho = head.transform.orientation, yaw = yawOf([ho.x, ho.y, ho.z, ho.w]);
      const off = rotate([0, Math.sin(yaw / 2), 0, Math.cos(yaw / 2)], [src.handedness === "left" ? -0.17 : 0.17, -0.2, 0]);
      const kp = k.transform.position, o = [kp.x, kp.y, kp.z];
      return poseFrom(o, [o[0] - hp.x - off[0], o[1] - hp.y - off[1], o[2] - hp.z - off[2]]);
    }
    /** a part's rect on the panel as lines a little in front of it */
    function outline(p, part) {
      const cw = card.width() || 1, ch = card.height() || 1, m = cw * 3 / 1920; // (the layers' pixels: a little round it)
      const x0 = (part.x - m) / cw, y0 = (part.y - m) / ch, x1 = (part.x + part.w + m) / cw, y1 = (part.y + part.h + m) / ch;
      const lift = (q) => add(q, p.n, 0.004);
      const c = [lift(panelPoint(p, x0, y0)), lift(panelPoint(p, x1, y0)), lift(panelPoint(p, x1, y1)), lift(panelPoint(p, x0, y1))];
      return c.map((a, i) => {
        const b = c[(i + 1) % 4], d = [b[0] - a[0], b[1] - a[1], b[2] - a[2]], len = Math.hypot(d[0], d[1], d[2]) || 1;
        return { o: a, d: [d[0] / len, d[1] / len, d[2] / len], len };
      });
    }
    /** the nearest button or field to a card point (uv) within reach (a share of the card's width): {s, t} on it, its rect */
    function partNear(s, t, reach) {
      if (s < -reach || s > 1 + reach || t < -reach || t > 1 + reach || !api.xrParts) return null;
      const cw = card.width() || 1, ch = card.height() || 1, x = s * cw, y = t * ch, r = reach * cw;
      let best = null, bestD = Infinity;
      for (const p of api.xrParts(cw, ch)) {
        if (!SNAP_KINDS.has(p.kind) || p.w < 2 || p.h < 2) continue;
        // (inset a little: the release lands inside it too)
        const nx = Math.max(p.x + 2, Math.min(p.x + p.w - 2, x)), ny = Math.max(p.y + 2, Math.min(p.y + p.h - 2, y));
        const d = Math.hypot(nx - x, ny - y);
        if (d <= r && d < bestD) { bestD = d; best = { s: nx / cw, t: ny / ch, part: p }; }
      }
      return best;
    }
    /** a held press's place kept on its button while the pointer stays near it (a hand moves as the fingers part) */
    function keepOn(hit) {
      if (!stuck || !hit) return hit;
      const cw = card.width() || 1, ch = card.height() || 1, p = stuck.part, x = hit.s * cw, y = hit.t * ch;
      const nx = Math.max(p.x + 2, Math.min(p.x + p.w - 2, x)), ny = Math.max(p.y + 2, Math.min(p.y + p.h - 2, y));
      if (Math.hypot(nx - x, ny - y) > 3 * SNAP * cw) return hit;
      return { s: nx / cw, t: ny / ch, d: hit.d };
    }
    function letGo() {
      stuck = null;
      if (cardPress) { cardPress = false; const at = lastCard || { s: 0, t: 0 }; lastCard = null; api.xrMouse(RELEASE, at.s, at.t); return; }
      if (lastWorld) { const r = lastWorld; lastWorld = null; api.xrRay(RELEASE, r.o, r.d); api.xrPress(false); }
    }
    s.addEventListener("selectstart", (e) => press(e, true));
    s.addEventListener("selectend", (e) => press(e, false));
    s.addEventListener("inputsourceschange", (e) => {
      for (const src of e.added) if (src.targetRayMode === "transient-pointer") gaze = true;
      for (const src of e.removed) {
        waiting.delete(src); lastPoses.delete(src);
        const h = held.get(src);
        if (h) for (const code of h.keys) api.padKey(false, code, 0, 0, 0);
        held.delete(src);
        if (pointer === src) { pointer = null; letGo(); }
      }
    });

    const onFrame = (t, frame) => {
      try { renderer.make(); } catch (e) { console.warn("VR: " + e); s.end(); return; } // (its shaders do not compile here)
      s.requestAnimationFrame(onFrame);
      const layer = s.renderState.baseLayer, f = scene3d.frame(), pose = frame.getViewerPose(space);
      // the card's other 3D views first (into pictures of their own, when their frames changed)
      card.views();
      gl.bindFramebuffer(gl.FRAMEBUFFER, layer.framebuffer);
      // the headset's space from where the head was at the start, turned the way it faced (level): the card straight ahead
      // of you at your eyes' height, wherever the browser put its origin (Vision Pro: not at the eyes)
      if (pose && !anchored) {
        const p = pose.transform.position, o = pose.transform.orientation, yaw = yawOf([o.x, o.y, o.z, o.w]);
        space = base.getOffsetReferenceSpace(new XRRigidTransform({ x: p.x, y: p.y, z: p.z }, { x: 0, y: Math.sin(yaw / 2), z: 0, w: Math.cos(yaw / 2) }));
        anchored = true;
        return;
      }
      if (!pose || (!f && !card.ready())) { gl.clearColor(0, 0, 0, ar ? 0 : 1); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT); return; }
      if (f && (f.cam[7] !== near || f.cam[8] !== far)) { near = f.cam[7]; far = f.cam[8]; s.updateRenderState({ depthNear: near, depthFar: far }); }
      const { rig, inverse } = f ? rigOf(f.cam) : { rig: IDENTITY, inverse: IDENTITY };
      panel = card.ready() ? panelOf(f, card.viewList(), card.width(), card.height()) : null;
      shownPanel = panel; shownCard = card;
      const views = [];
      for (const v of pose.views) {
        const vp = layer.getViewport(v), o = v.transform.orientation, p = v.transform.position;
        const local = mul(v.projectionMatrix, v.transform.inverse.matrix);
        views.push({ x: vp.x, y: vp.y, w: vp.width, h: vp.height, local, right: v.eye === "right",
          viewProj: mul(local, inverse),
          eye: apply(rig, [p.x, p.y, p.z], 1), fwd: apply(rig, rotate([o.x, o.y, o.z, o.w], [0, 0, -1]), 0),
          dot: panel ? dotOf(panel, [p.x, p.y, p.z], vp.height, v.projectionMatrix[5]) : 0 });
      }
      // the 3D all round, the card's panel in it: an opaque sky is drawn first and the card's under layer then stands in it
      // with its 3D view's place left open (a window); a see-through one shows the layer under it, as on the screen
      const bg = f ? f.bg : [0, 0, 0, 1], seeThrough = ar || bg[3] < 1;
      const clear = ar ? [0, 0, 0, 0] : [bg[0], bg[1], bg[2], 1];
      if (seeThrough || !f) {
        // (all of it at once, both eyes: a clear of a part makes the graphics card load the rest first)
        gl.clearColor(clear[0], clear[1], clear[2], clear[3]); gl.depthMask(true); gl.clearDepth(1);
        gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
        if (panel && !ar) card.drawSky(views, panel);
        // (the picture under the 3D far behind it, as big to the eye: the 3D stands in front of it, as on the screen)
        if (panel) card.drawUnder(views, panel, false, f ? Math.min(BACKDROP, f.cam[8] * 0.5) / Math.max(0.05, Math.abs(dot(panel.c, panel.n))) : 1);
        if (f) renderer.draw(f, { fb: layer.framebuffer, views, clear: null, zFix: 0 });
      } else {
        renderer.draw(f, { fb: layer.framebuffer, views, clear, zFix: 0 });
        if (panel) card.drawUnder(views, panel, true);
      }
      if (panel) { card.drawViews(views, panel); card.drawOver(views, panel); }
      // the controllers: their rays drawn (to the card where they meet it), the pointing one's sent as it moves, the
      // thumbsticks as arrow keys
      const lines = [];
      handRays.clear();
      for (const src of s.inputSources) {
        const r = src.hand ? handRay(frame, src, pose) : null;
        if (r) { handRays.set(src, r); const g = pinchGap(frame, src); if (g === undefined) pinchGaps.delete(src); else pinchGaps.set(src, g); }
        else pinchGaps.delete(src);
      }
      hovered = [];
      let hasRight = false;
      for (const src of s.inputSources) if (src.targetRayMode === "tracked-pointer" && src.handedness === "right") hasRight = true;
      for (const src of s.inputSources) {
        const rp = handRays.get(src) || frame.getPose(src.targetRaySpace, space);
        if (rp) {
          lastPoses.set(src, rp);
          if (waiting.has(src)) { const up = waiting.get(src); waiting.delete(src); pressAt(src, rp, true); if (up) pressAt(src, rp, false); }
          // (look-and-pinch with the hands known: the hand points, its ray is followed)
          if (src.targetRayMode === "transient-pointer" && handRays.size) continue;
          if (gaze && src.hand && !handRays.has(src)) { if (pointer === src) pointer = null; continue; }
          const a = aim(rp, f), local = rayOf(rp, IDENTITY);
          if (src.targetRayMode === "tracked-pointer") { // (a controller or a hand: its ray drawn; Vision Pro's look-and-pinch is not)
            // (on the card's own pixels it stops there; through its 3D view, or past the card, it goes on into the 3D - as
            // far as the scene's far plane, short of the picture behind it - and the 3D's depth hides it where it meets
            // something)
            const inside = a.hit && a.hit.s >= 0 && a.hit.s <= 1 && a.hit.t >= 0 && a.hit.t <= 1;
            const len = a.hit && a.cardOwn ? a.hit.d : f ? Math.max(RAY_LENGTH, Math.min(f.cam[8] * 0.45, BACKDROP * 0.9))
              : inside ? Math.min(RAY_LENGTH, a.hit.d) : RAY_LENGTH;
            lines.push({ o: local.o, d: local.d, len });
            // (the right one to begin with, the left when it is the only one; a press with either makes it the pointer)
            if (!pointer && (src.handedness !== "left" || !hasRight)) pointer = src;
            // the button each hand is on, outlined (a hover, as Vision Pro's own apps light what you look at)
            const pressing = src === pointer && cardPress;
            const near = pressing ? stuck : a.hit ? partNear(a.hit.s, a.hit.t, SNAP) : null;
            if (near && panel) hovered.push({ part: near.part, held: pressing });
          }
          if (src === pointer) follow(a);
        }
        if (src.gamepad) stick(src);
      }
      if (lines.length) drawLines(gl, pointerProgram, views, lines);
      if (pad) { pad.update(frame, s.inputSources, space, pose.transform); for (const [l, c] of pad.lines()) drawLines(gl, pointerProgram, views, l, c); }
      if (panel) for (const h of hovered) drawLines(gl, pointerProgram, views, outline(panel, h.part), h.held ? [1, 0.8, 0.25, 1] : [0.35, 0.75, 1, 1]);
    };
    s.requestAnimationFrame(onFrame);

    /** the pointer moving: on the card the mouse follows it (held there, it stays the card's), else the 3D's ray */
    function follow(a) {
      if (cardPress || a.cardOwn) {
        if (!onCard) { api.xrRay(GONE, [0, 0, 0], [0, 0, -1]); onCard = true; }
        if (a.hit) {
          const h = cardPress ? keepOn(a.hit) : a.hit;
          const at = { s: Math.max(0, Math.min(1, h.s)), t: Math.max(0, Math.min(1, h.t)) };
          if (cardPress) lastCard = at;
          api.xrMouse(MOVE, at.s, at.t);
        }
        return;
      }
      if (onCard) { onCard = false; lastSent = null; }
      if (a.world) { if (lastWorld) lastWorld = a.world; sendMove(a.world); }
    }
    /** the pointing ray when it has moved (at most 30 times a second): mouseWithin and drags follow it */
    function sendMove(r) {
      const now = performance.now();
      if (now - lastSentAt < 33) return;
      if (lastSent && Math.hypot(r.o[0] - lastSent.o[0], r.o[1] - lastSent.o[1], r.o[2] - lastSent.o[2]) < 0.005
        && r.d[0] * lastSent.d[0] + r.d[1] * lastSent.d[1] + r.d[2] * lastSent.d[2] > 0.99995) return;
      api.xrRay(MOVE, r.o, r.d);
      lastSent = r; lastSentAt = now;
    }
    /** a thumbstick pushed past STICK_ON presses that arrow key, back under STICK_OFF lets it go */
    function stick(src) {
      const a = src.gamepad.axes;
      const x = a.length >= 4 ? a[2] : a[0] || 0, y = a.length >= 4 ? a[3] : a[1] || 0;
      let h = held.get(src);
      if (!h) { h = { keys: new Set() }; held.set(src, h); }
      for (const [code, axis, sign] of ARROWS) {
        const v = (axis ? y : x) * sign, on = h.keys.has(code);
        if (!on && v > STICK_ON) { h.keys.add(code); api.padKey(true, code, 0, 0, 0); }
        else if (on && v < STICK_OFF) { h.keys.delete(code); api.padKey(false, code, 0, 0, 0); }
      }
    }
  }

  // ------------------------------------------------------------------ the card's panel
  /**
   * The card's layers on a panel (panelOf): the one under the 3D, the one over it, and the card's other 3D views (each scene's
   * last frame drawn with WebGL into a picture of its own, as the page would compose it). The layers come with the card's
   * frames (player.js's xrLayers, before its canvases take them): a frame of only 3D leaves them as they were.
   */
  function cardPanel(gl, scene3d, renderer) {
    const vs = "#version 300 es\nuniform mat4 uVP; layout(location = 0) in vec3 aPos; layout(location = 1) in vec2 aUv; out vec2 vUv;"
      + " void main() { vUv = aUv; gl_Position = uVP * vec4(aPos, 1.0); }";
    const fs = "#version 300 es\nprecision mediump float; uniform sampler2D uTex; uniform vec4 uHole; in vec2 vUv; out vec4 o;"
      + " void main() { if (vUv.x >= uHole.x && vUv.x <= uHole.z && vUv.y >= uHole.y && vUv.y <= uHole.w) discard;"
      + " vec4 c = texture(uTex, vUv); if (c.a < 0.004) discard; o = c; }";
    const program = gl.createProgram();
    for (const [type, text] of [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]]) {
      const sh = gl.createShader(type);
      gl.shaderSource(sh, text); gl.compileShader(sh);
      if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) throw new Error("VR panel: " + gl.getShaderInfoLog(sh));
      gl.attachShader(program, sh);
    }
    gl.linkProgram(program);
    const uVP = gl.getUniformLocation(program, "uVP"), uTex = gl.getUniformLocation(program, "uTex"), uHole = gl.getUniformLocation(program, "uHole");
    const vao = gl.createVertexArray(), buffer = gl.createBuffer();
    gl.bindVertexArray(vao);
    gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
    gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 2, gl.FLOAT, false, 20, 12);
    gl.bindVertexArray(null);
    const NO_HOLE = [2, 2, -1, -1];
    // the sky round the panel where the 3D has none of its own (a see-through background: the card's picture under the 3D is
    // its sky): the under layer's colours from top to bottom, blurred across, by how high you look - the card's sky goes on
    const skyFs = "#version 300 es\nprecision highp float; uniform sampler2D uTex; uniform mat4 uInv; uniform vec4 uVp; uniform vec3 uUp;"
      + " uniform float uTanA, uLod; out vec4 o;"
      + " void main() { vec2 n = (gl_FragCoord.xy - uVp.xy) / uVp.zw * 2.0 - 1.0;"
      + " vec4 a = uInv * vec4(n, -1.0, 1.0), b = uInv * vec4(n, 1.0, 1.0); vec3 d = normalize(b.xyz / b.w - a.xyz / a.w);"
      + " float e = asin(clamp(dot(d, uUp), -1.0, 1.0)); float v = clamp(0.5 - tan(clamp(e, -1.4, 1.4)) / uTanA * 0.5, 0.0, 1.0);"
      + " o = vec4(textureLod(uTex, vec2(0.5, v), uLod).rgb, 1.0); }";
    const skyVs = "#version 300 es\nvoid main() { vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2)); gl_Position = vec4(p * 2.0 - 1.0, 1.0, 1.0); }";
    const sky = gl.createProgram();
    for (const [type, text] of [[gl.VERTEX_SHADER, skyVs], [gl.FRAGMENT_SHADER, skyFs]]) {
      const sh = gl.createShader(type);
      gl.shaderSource(sh, text); gl.compileShader(sh);
      if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) throw new Error("VR sky: " + gl.getShaderInfoLog(sh));
      gl.attachShader(sky, sh);
    }
    gl.linkProgram(sky);
    const skyU = {};
    for (const n of ["uTex", "uInv", "uVp", "uUp", "uTanA", "uLod"]) skyU[n] = gl.getUniformLocation(sky, n);
    let under = null, over = null, cw = 0, ch = 0, viewList = null, mask = null;
    const pictures = new Map(); // the other views: key → {w, h, tex, fb, depth, frame}

    /** a layer's picture into a texture, its storage made once for its size (a picture handed over whole: a copy on the
     *  graphics card; a part of one - UNPACK_SKIP_* - was read back to the processor first, slower than all of it) */
    function texture(old, bitmap) {
      const w = bitmap.width, h = bitmap.height, levels = 1 + Math.floor(Math.log2(Math.max(w, h)));
      let t = old;
      if (!t || t.w !== w || t.h !== h) {
        if (t) gl.deleteTexture(t.tex);
        t = { tex: gl.createTexture(), w, h };
        gl.bindTexture(gl.TEXTURE_2D, t.tex);
        gl.texStorage2D(gl.TEXTURE_2D, levels, gl.RGBA8, w, h);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR); // (the panel seen from afar: no shimmer)
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      } else gl.bindTexture(gl.TEXTURE_2D, t.tex);
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false); gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
      gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, w, h, gl.RGBA, gl.UNSIGNED_BYTE, bitmap);
      gl.generateMipmap(gl.TEXTURE_2D);
      return t;
    }
    /** the over layer's alpha, small (its mip level 2): where the pointer is the card's though the 3D shows there (a HUD's
     *  button). Read back without waiting: into a buffer of the graphics card's, fetched a frame or more later once its fence
     *  has passed (a read of the picture there and then - getImageData - stalled the headset's frame) */
    const MASK_LEVEL = 2;
    let maskRead = null, maskFb = null, maskAgain = false;
    function maskOf(t) {
      const w = Math.max(1, t.w >> MASK_LEVEL), h = Math.max(1, t.h >> MASK_LEVEL);
      // (one still on its way is kept, the next read after it: thrown away for each new picture, a headset whose card frames
      // came as often as its own never had one - and a pinch on a button over the 3D went into the 3D)
      if (maskRead) { maskAgain = true; return; }
      if (!maskFb) maskFb = gl.createFramebuffer();
      // (what was bound to read from is not asked for: an answer waits for the graphics process - and each frame binds its own)
      gl.bindFramebuffer(gl.READ_FRAMEBUFFER, maskFb);
      gl.framebufferTexture2D(gl.READ_FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t.tex, MASK_LEVEL);
      const buffer = gl.createBuffer();
      gl.bindBuffer(gl.PIXEL_PACK_BUFFER, buffer);
      gl.bufferData(gl.PIXEL_PACK_BUFFER, w * h * 4, gl.STREAM_READ);
      gl.readPixels(0, 0, w, h, gl.RGBA, gl.UNSIGNED_BYTE, 0);
      gl.bindBuffer(gl.PIXEL_PACK_BUFFER, null);
      gl.bindFramebuffer(gl.READ_FRAMEBUFFER, null);
      maskRead = { buffer, w, h, sync: gl.fenceSync(gl.SYNC_GPU_COMMANDS_COMPLETE, 0) };
      gl.flush();
    }
    /** (each headset frame) the mask's read, when the graphics card is done with it */
    function maskArrived() {
      if (!maskRead || gl.clientWaitSync(maskRead.sync, 0, 0) === gl.TIMEOUT_EXPIRED) return;
      const r = maskRead, d = new Uint8Array(r.w * r.h * 4), a = new Uint8Array(r.w * r.h);
      maskRead = null;
      gl.bindBuffer(gl.PIXEL_PACK_BUFFER, r.buffer);
      gl.getBufferSubData(gl.PIXEL_PACK_BUFFER, 0, d);
      gl.bindBuffer(gl.PIXEL_PACK_BUFFER, null);
      gl.deleteSync(r.sync); gl.deleteBuffer(r.buffer);
      for (let i = 0; i < a.length; i++) a[i] = d[i * 4 + 3];
      mask = { w: r.w, h: r.h, alpha: a };
      if (maskAgain && over) { maskAgain = false; maskOf(over); }
    }
    /** the layer over the 3D at uv, read there and then (a press: one pixel, exact - the mask may be a frame or more old) */
    function overPixel(s, t) {
      if (!over) return false;
      const x = Math.min(over.w - 1, Math.max(0, Math.floor(s * over.w))), y = Math.min(over.h - 1, Math.max(0, Math.floor(t * over.h)));
      if (!maskFb) maskFb = gl.createFramebuffer();
      const d = new Uint8Array(4);
      gl.bindFramebuffer(gl.READ_FRAMEBUFFER, maskFb);
      gl.framebufferTexture2D(gl.READ_FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, over.tex, 0);
      gl.readPixels(x, y, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, d);
      gl.bindFramebuffer(gl.READ_FRAMEBUFFER, null);
      return d[3] > 32;
    }

    /** a card frame (player.js): its layers when drawn this time; views (key, x, y, w, h …) when it composes 3D */
    function layers(m, w, h) {
      cw = w; ch = h;
      if (m.views) {
        viewList = m.views;
        if (m.bitmap) under = texture(under, m.bitmap);
        if (m.over) { over = texture(over, m.over); maskOf(over); }
      } else if (m.bitmap) { // (the card in one picture: no 3D composed on it)
        viewList = null;
        under = texture(under, m.bitmap);
        if (over) { gl.deleteTexture(over.tex); over = null; }
        if (maskRead) { gl.deleteSync(maskRead.sync); gl.deleteBuffer(maskRead.buffer); maskRead = null; }
        mask = null; maskAgain = false;
      }
    }

    /** the other 3D views' pictures, drawn again when their scenes sent a new frame */
    function views() {
      maskArrived();
      if (!viewList) return;
      const main = scene3d.frame(), seen = new Set();
      for (let i = 0; i + 4 < viewList.length; i += 5) {
        const key = viewList[i], f = scene3d.frameOf(key);
        if (!f || f === main || main && key === main.key) continue;
        seen.add(key);
        let p = pictures.get(key);
        if (!p || p.w !== f.w || p.h !== f.h) {
          if (p) dropPicture(p);
          p = { w: f.w, h: f.h, tex: gl.createTexture(), depth: gl.createRenderbuffer(), fb: gl.createFramebuffer(), frame: null };
          gl.bindTexture(gl.TEXTURE_2D, p.tex);
          gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGBA8, f.w, f.h);
          gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
          gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
          gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
          gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
          gl.bindRenderbuffer(gl.RENDERBUFFER, p.depth);
          gl.renderbufferStorage(gl.RENDERBUFFER, gl.DEPTH_COMPONENT24, f.w, f.h);
          gl.bindFramebuffer(gl.FRAMEBUFFER, p.fb);
          gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, p.tex, 0);
          gl.framebufferRenderbuffer(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.RENDERBUFFER, p.depth);
          pictures.set(key, p);
        }
        if (p.frame !== f) {
          // (its picture's pixels a card pixel: a dithered scene's dots as big as on the screen)
          const cardW = api && api.cardSize ? api.cardSize()[0] : 0, wide = viewList[i + 3] * (cardW || cw) / (cw || 1);
          renderer.draw(f, { fb: p.fb, views: [{ x: 0, y: 0, w: f.w, h: f.h, dot: wide > 0 ? f.w / wide : 1 }], clear: f.bg, zFix: 1 });
          p.frame = f;
        }
      }
      for (const [key, p] of [...pictures]) if (!seen.has(key)) { dropPicture(p); pictures.delete(key); }
    }
    function dropPicture(p) { gl.deleteTexture(p.tex); gl.deleteRenderbuffer(p.depth); gl.deleteFramebuffer(p.fb); }

    /** quads: [{tex, corners: 4 points (top left, top right, bottom left, bottom right), uv: 4 pairs, hole}] for each eye */
    function quads(views, list, depth) {
      gl.useProgram(program);
      gl.bindVertexArray(vao);
      gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
      gl.activeTexture(gl.TEXTURE0);
      gl.uniform1i(uTex, 0);
      gl.disable(gl.CULL_FACE);
      gl.enable(gl.BLEND);
      gl.blendFuncSeparate(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA, gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      if (depth) { gl.enable(gl.DEPTH_TEST); gl.depthFunc(gl.LEQUAL); gl.depthMask(true); }
      else { gl.disable(gl.DEPTH_TEST); gl.depthMask(false); }
      for (const v of views) {
        gl.viewport(v.x, v.y, v.w, v.h);
        gl.uniformMatrix4fv(uVP, false, v.local);
        for (const q of list) {
          const c = q.corners, uv = q.uv, data = new Float32Array(20);
          for (let i = 0; i < 4; i++) data.set([c[i][0], c[i][1], c[i][2], uv[i][0], uv[i][1]], i * 5);
          gl.bufferData(gl.ARRAY_BUFFER, data, gl.STREAM_DRAW);
          gl.uniform4fv(uHole, q.hole || NO_HOLE);
          gl.bindTexture(gl.TEXTURE_2D, q.tex);
          gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
        }
      }
      gl.bindVertexArray(null);
      gl.disable(gl.BLEND); gl.enable(gl.DEPTH_TEST); gl.depthFunc(gl.LESS); gl.depthMask(true);
    }
    const whole = (p) => [panelPoint(p, 0, 0), panelPoint(p, 1, 0), panelPoint(p, 0, 1), panelPoint(p, 1, 1)];
    const UV = [[0, 0], [1, 0], [0, 1], [1, 1]], UV_GL = [[0, 1], [1, 1], [0, 0], [1, 0]]; // (WebGL's pictures: rows from the bottom)

    /** the sky round it all (drawn first, no depth) from the under layer, for a scene with no sky of its own */
    function drawSky(views, p) {
      if (!under) return;
      gl.useProgram(sky);
      gl.bindVertexArray(null);
      gl.disable(gl.DEPTH_TEST); gl.depthMask(false); gl.disable(gl.BLEND); gl.disable(gl.CULL_FACE);
      gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, under.tex);
      gl.uniform1i(skyU.uTex, 0);
      const len = Math.hypot(...p.u), dist = Math.abs(dot(p.c, p.n));
      gl.uniform3f(skyU.uUp, p.u[0] / len, p.u[1] / len, p.u[2] / len);
      gl.uniform1f(skyU.uTanA, len / Math.max(0.01, dist));
      gl.uniform1f(skyU.uLod, Math.max(0, Math.log2(Math.max(cw, 1)) - 3)); // (about eight colours across: the sky's, not the picture's)
      for (const v of views) {
        gl.viewport(v.x, v.y, v.w, v.h);
        gl.uniformMatrix4fv(skyU.uInv, false, invert(v.local));
        gl.uniform4f(skyU.uVp, v.x, v.y, v.w, v.h);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
      }
      gl.enable(gl.DEPTH_TEST); gl.depthMask(true);
    }

    /** the layer under the 3D; window: its 3D view left open and depth kept (the 3D drawn first); else drawn first, far
     *  (the panel scaled from the eye by far: the same size to the eye) */
    function drawUnder(views, p, window, far) {
      if (!under) return;
      const k = window ? 1 : far || 1, corners = whole(p).map((c) => [c[0] * k, c[1] * k, c[2] * k]);
      quads(views, [{ tex: under.tex, corners, uv: UV, hole: window ? p.hole : null }], window);
    }
    /** the card's other 3D views (a map camera's), over the 3D in their places on the card, as the page composes them */
    function drawViews(views, p) {
      const list = [];
      if (viewList) for (let i = 0; i + 4 < viewList.length; i += 5) {
        const pic = pictures.get(viewList[i]);
        if (!pic) continue;
        const x0 = viewList[i + 1] / cw, y0 = viewList[i + 2] / ch, x1 = (viewList[i + 1] + viewList[i + 3]) / cw, y1 = (viewList[i + 2] + viewList[i + 4]) / ch;
        list.push({ tex: pic.tex, corners: [panelPoint(p, x0, y0), panelPoint(p, x1, y0), panelPoint(p, x0, y1), panelPoint(p, x1, y1)], uv: UV_GL, hole: null });
      }
      if (list.length) quads(views, list, false);
    }
    /** the layer over the 3D, over everything (as on the screen) */
    function drawOver(views, p) { if (over) quads(views, [{ tex: over.tex, corners: whole(p), uv: UV, hole: null }], false); }

    return {
      layers, views, drawSky, drawUnder, drawViews, drawOver,
      ready: () => !!under && cw > 0,
      viewList: () => viewList, width: () => cw, height: () => ch, pictures,
      /** something on the layer over the 3D at uv (exact: read there and then, for a press) */
      overAt(s, t, exact) {
        if (exact) return overPixel(s, t);
        if (!mask || !mask.alpha) return false;
        const x = Math.min(mask.w - 1, Math.max(0, Math.floor(s * mask.w))), y = Math.min(mask.h - 1, Math.max(0, Math.floor(t * mask.h)));
        return mask.alpha[y * mask.w + x] > 32;
      },
      dispose() {
        for (const p of pictures.values()) dropPicture(p);
        pictures.clear();
        if (under) gl.deleteTexture(under.tex);
        if (over) gl.deleteTexture(over.tex);
        if (maskRead) { gl.deleteSync(maskRead.sync); gl.deleteBuffer(maskRead.buffer); maskRead = null; }
        if (maskFb) { gl.deleteFramebuffer(maskFb); maskFb = null; }
        under = over = null; viewList = null; mask = null;
      }
    };
  }

  // ------------------------------------------------------------------ the controllers' rays
  function linePrograms(gl) {
    const vs = "#version 300 es\nuniform mat4 uVP; layout(location = 0) in vec3 aPos; void main() { gl_Position = uVP * vec4(aPos, 1.0); }";
    const fs = "#version 300 es\nprecision mediump float; uniform vec4 uColor; out vec4 o; void main() { o = uColor; }";
    const p = gl.createProgram();
    for (const [type, text] of [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]]) {
      const sh = gl.createShader(type);
      gl.shaderSource(sh, text); gl.compileShader(sh); gl.attachShader(p, sh);
    }
    gl.linkProgram(p);
    return { program: p, vp: gl.getUniformLocation(p, "uVP"), color: gl.getUniformLocation(p, "uColor"), buffer: gl.createBuffer(), vao: gl.createVertexArray() };
  }
  /** rays in the headset's space ({o, d, len}), drawn for each eye */
  function drawLines(gl, l, views, rays, color) {
    const pts = new Float32Array(rays.length * 6);
    rays.forEach((r, i) => pts.set([r.o[0], r.o[1], r.o[2], r.o[0] + r.d[0] * r.len, r.o[1] + r.d[1] * r.len, r.o[2] + r.d[2] * r.len], i * 6));
    gl.useProgram(l.program);
    const c = color || [0.85, 0.92, 1.0, 0.9];
    gl.uniform4f(l.color, c[0], c[1], c[2], c[3]);
    gl.bindVertexArray(l.vao);
    gl.bindBuffer(gl.ARRAY_BUFFER, l.buffer);
    gl.bufferData(gl.ARRAY_BUFFER, pts, gl.STREAM_DRAW);
    gl.enableVertexAttribArray(0);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 0, 0);
    gl.enable(gl.DEPTH_TEST); gl.depthMask(true);
    for (const v of views) {
      gl.viewport(v.x, v.y, v.w, v.h);
      gl.uniformMatrix4fv(l.vp, false, v.local);
      gl.drawArrays(gl.LINES, 0, rays.length * 2);
    }
    gl.bindVertexArray(null);
  }

  // ------------------------------------------------------------------ the page's buttons
  function label(on, mode) {
    if (vrButton) vrButton.textContent = on && mode === "immersive-vr" ? "Exit VR" : "VR";
    if (arButton) arButton.textContent = on && mode === "immersive-ar" ? "Exit AR" : "AR";
  }
  /** shown while the card has 3D to show (the worker says which scene: scene3d.js op "vr") */
  function update() {
    const scene3d = api.scene3dXr();
    // the stack's space styles (REALITYKIT-SPEC-ja.md §3.4), when it set them: AR for mixed, VR for progressive or full
    const lines = (api.spaceStyles || "").split("\n"), styles = (lines[0] || "").split(","), set = lines[3] === "set";
    // (an export's choice, data-xr, in place of the stack's: player.js asked only for the sessions it names)
    const always = document.documentElement.dataset.xr !== undefined;
    const vrOk = always || !set || styles.includes("progressive") || styles.includes("full"), arOk = always || !set || styles.includes("mixed");
    if (vrButton) vrButton.hidden = !vrOk && !session;
    if (arButton) arButton.hidden = !arOk && !session;
    // (an export of a stack with 3D, data-xr: on every card - the title has none, and the button came only on the next card,
    // 2026-12-05 Vision Pro check; a card without 3D is its panel in the dark there)
    bar.hidden = (!session && !always && !(scene3d && (scene3d.vrKey() > 0 || scene3d.frame()))) || (!session && !vrOk && !arOk);
  }

  /** The VR (and AR) buttons for a player (window.hzPlayer's api); kinds: {vr, ar} the sessions the browser can have */
  function attach(playerApi, kinds) {
    api = playerApi;
    bar = document.getElementById("xrbar");
    if (!bar) { bar = document.createElement("div"); bar.id = "xrbar"; document.body.appendChild(bar); }
    bar.hidden = true;
    const button = (kind, text, title) => {
      const b = document.createElement("button");
      b.type = "button"; b.textContent = text; b.title = title;
      b.addEventListener("click", () => enter(kind));
      bar.appendChild(b);
      return b;
    };
    if (kinds.vr) vrButton = button("immersive-vr", "VR", "See the card's 3D in a VR headset");
    if (kinds.ar) arButton = button("immersive-ar", "AR", "See the card's 3D in the room (passthrough)");
    // the hand pad, when the export offers it: on or off for the next session (kept in this browser)
    if (handPadOffered()) {
      padButton = document.createElement("button");
      padButton.type = "button"; padButton.textContent = "手のパッド";
      padButton.title = "In VR: the left hand closed and its thumb moved is the stick; the right thumb on the middle, ring or little finger is button 1, 2 or 3";
      const show = () => padButton.setAttribute("aria-pressed", String(handPadOn()));
      padButton.addEventListener("click", () => { try { localStorage.setItem(HANDPAD_KEY, handPadOn() ? "off" : "on"); } catch (e) { /* (no storage) */ } show(); });
      show();
      bar.appendChild(padButton);
    }
    const hook = () => { const s = api.scene3dXr(); if (s) { s.onVr(update); s.loadGl(); update(); } else setTimeout(hook, 500); };
    // (the button is on every card: what the session needs is fetched now, not at the press)
    if (document.documentElement.dataset.xr !== undefined) api.loadScene3d().then(hook); else hook();
    update();
    setInterval(update, 1000); // (a scene's first frame shows the buttons too)
  }

  return { attach, handPad, rigOf, rayOf, yawOf, panelOf, panelHit, panelPoint, /** (checks) where the card's panel is now */ panel: () => shownPanel, card: () => shownCard };
})();
