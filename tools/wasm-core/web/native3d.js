// The page's side of the Apple app (REALITYKIT-SPEC-ja.md §2): when the player runs inside the app's WKWebView, what the worker
// sends of the 3D (scene3d messages: meshes, textures, frames) is also handed to the app's Swift code, which draws it with
// RealityKit (in the room, a volume or a full space). player.js loads this file only when the app is there
// (window.webkit.messageHandlers.hz3d) and passes every scene3d message to forward().
//
// WKScriptMessageHandler takes plain values only, so the typed arrays go as base64. Meshes and textures go once each; of the
// frames only the newest of the scene the app shows goes, and the next only after the app said it took the last (ack): a slow
// app never gets a queue. The app calls window.hzNative (ack, ray, press, showing) with evaluateJavaScript.
self.hzNative3d = function (api, wake) {
  "use strict";
  const host = window.webkit.messageHandlers.hz3d;
  let busy = false, pending = null, vrKey = 0, sent = { meshes: 0, textures: 0, frames: 0 };
  const soundsSent = new Set();
  // 3D boards' videos (VR-SPEC-ja.md §9.6): each clip's MP4 goes to the app once (in pieces), and with each frame the page
  // video's time and whether it plays - the app plays it muted in step and fills the textures from its own pictures
  const clipsSent = new Set();
  function sendClip(clip) {
    if (clipsSent.has(clip)) return;
    clipsSent.add(clip);
    const c = api.videoOf && api.videoOf(clip);
    if (!c || !c.url) { post({ op: "log", text: "video " + clip + " not found on the page" }); return; }
    fetch(c.url).then((r) => r.arrayBuffer()).then((buf) => {
      const PIECE = 4 << 20, count = Math.max(1, Math.ceil(buf.byteLength / PIECE));
      for (let i = 0; i < count; i++)
        post({ op: "videoClip", clip, index: i, count, data: b64(new Uint8Array(buf, i * PIECE, Math.min(PIECE, buf.byteLength - i * PIECE))) });
    }).catch((e) => post({ op: "log", text: "video " + clip + " not sent: " + e }));
  }
  function videoTimes() {
    if (!clipsSent.size) return "";
    const out = [];
    for (const clip of [...clipsSent]) {
      const c = api.videoOf && api.videoOf(clip);
      if (!c || c.closed) { out.push(clip + ":-1:0"); clipsSent.delete(clip); continue; }
      out.push(clip + ":" + Math.round(c.video.currentTime * 1000) + ":" + (c.want && !c.video.paused ? 1 : 0));
    }
    return out.join(";");
  }
  // the card window's portal (visionOS): the 3D view's place on the card is cut out of the page (clip-path on the card's
  // canvas, the page round it see-through) and the app shows the scene in depth behind it, in a RealityKit portal there
  let portal = false, lastRect = "", cutCanvas = null, hole = null;
  // (a clip-path cuts the hole out of the canvas's hit testing too: a press there - the card's buttons over its 3D, its 3D
  // itself - went to the page round it and the card never had it, 2026-12-03 device check. Presses on the page in the hole
  // go on to the canvas as the card's own)
  function relay(e) {
    if (!portal || !cutCanvas || !hole || !e.isTrusted || e.target === cutCanvas || !(e.target instanceof Node) || !e.target.contains(cutCanvas)) return;
    if (e.clientX < hole[0] || e.clientY < hole[1] || e.clientX > hole[0] + hole[2] || e.clientY > hole[1] + hole[3]) return;
    e.stopPropagation(); e.preventDefault();
    cutCanvas.dispatchEvent(new PointerEvent(e.type, e));
  }
  for (const k of ["pointerdown", "pointermove"]) document.addEventListener(k, relay, true);
  // (the app's log: where each press landed and whether the browser cancelled one - a dead tap on the device is told by it)
  const named = (t) => t && t.nodeType === 1 ? t.tagName.toLowerCase() + (t.id ? "#" + t.id : "") + (t.className && typeof t.className === "string" ? "." + t.className.split(" ")[0] : "") : String(t);
  for (const k of ["pointerdown", "pointerup", "pointercancel"]) window.addEventListener(k, (e) => {
    if (!e.isTrusted) return;
    post({ op: "log", text: k + " " + e.pointerType + " #" + e.pointerId + " at " + Math.round(e.clientX) + "," + Math.round(e.clientY) + " on " + named(e.target) });
  }, true);
  const style = document.createElement("style");
  // (and in the app no part of the page pans or zooms: a press on the page round the card - the hole - was the browser's to
  // pan or zoom, so it cancelled the press the card had been handed, and a double tap zoomed the page, 2026-12-03 device check)
  // (in a space - in the room, part or all of it - the card stands in the 3D with no window round it: the page's frame and
  // shadow round the card showed faintly where the 3D filled the whole card, 2026-12-12. Its colour only, so the card's place
  // and size stay as the app measured them)
  style.textContent = ".hz-native-portal, .hz-native-portal body, .hz-native-portal #screen, .hz-native-portal #card { background: transparent !important; }"
    + " .hz-native-portal.hz-native-space #screen { border-color: transparent !important; box-shadow: none !important; }"
    + " html, body, body * { touch-action: none; -webkit-user-select: none; user-select: none; -webkit-touch-callout: none; }"
    + " input, textarea, [contenteditable] { -webkit-user-select: text; user-select: text; }";
  const vp = document.querySelector('meta[name="viewport"]');
  if (vp) vp.setAttribute("content", "width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no");
  document.head.appendChild(style);

  // (the app's log: the page itself standing still - its timer late - or the worker sending no 3D frames while the page runs,
  // and the page hidden or shown: which of them held the 3D up when it stood still after a tap, 2026-12-03 device check)
  let beatAt = performance.now(), workerAt = 0, quietSaid = false, lastEvent = "";
  for (const k of ["pointerdown", "pointerup", "visibilitychange", "blur", "focus", "pagehide", "pageshow"]) window.addEventListener(k, () => { lastEvent = k + " " + Math.round(performance.now()); }, true);
  document.addEventListener("visibilitychange", () => post({ op: "log", text: "page " + document.visibilityState }));
  setInterval(() => {
    const now = performance.now();
    if (now - beatAt > 300) post({ op: "log", text: "page stood still " + Math.round(now - beatAt) + " ms (last: " + lastEvent + ", now " + Math.round(now) + ")" });
    beatAt = now;
    if (workerAt && now - workerAt > 400 && !quietSaid) { quietSaid = true; post({ op: "log", text: "no 3D frame from the worker for " + Math.round(now - workerAt) + " ms while the page runs (last: " + lastEvent + ")" }); }
    else if (quietSaid && now - workerAt < 400) { quietSaid = false; post({ op: "log", text: "3D frames from the worker again" }); }
  }, 100);

  function b64(view) {
    const bytes = new Uint8Array(view.buffer, view.byteOffset, view.byteLength);
    let s = "";
    for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(s);
  }
  function post(m) { try { host.postMessage(m); } catch (e) { console.warn("native 3D: " + e); } }

  // (a frame the app has not said it took for 300 ms - its answer lost or held up - does not stop the next: the newest goes
  // anyway, and the app's log says so, with how long the answer took when it comes: the 3D stood still on a touch on the
  // device, 2026-12-03)
  let sentAt = 0, late = 0;
  function sendFrame(m) {
    busy = true; sent.frames++; sentAt = performance.now();
    // (the frame uniform carries the lights, the fog and the look; parts and partDraws the particles: REALITYKIT-SPEC §2)
    post({ op: "frame", key: m.key, draws: b64(m.draws), drawU: b64(m.drawU), cam: b64(m.cam), bg: b64(m.bg),
      frameU: m.frameU ? b64(m.frameU) : "", parts: m.parts && m.parts.length ? b64(m.parts) : "", partDraws: m.partDraws && m.partDraws.length ? b64(m.partDraws) : "",
      videos: videoTimes() });
  }

  // the card's picture under a see-through scene's view (its background's picture: CardRenderer's UNDER layer), for the
  // app's portal: the app puts it far behind the 3D, as big to the eye as the view (xr.js drawUnder does so in VR), so the
  // card shows through where the 3D has nothing, as on the screen - it was black there, 2026-12-06 simulator check. Sent as
  // PNG when the card's picture or the view's place changed, at most 4 times a second, and only when it is not the last sent
  const seeThrough = new Map();
  let underBusy = false, underAgain = null, underSent = "", underSentAt = 0, underPlace = "";
  function sendUnder(canvas, x, y, w, h, key) {
    if (underBusy) { underAgain = [canvas, x, y, w, h, key]; return; }
    underBusy = true;
    const done = () => {
      underBusy = false;
      if (underAgain) { const a = underAgain; underAgain = null; sendUnder(a[0], a[1], a[2], a[3], a[4], a[5]); }
    };
    setTimeout(() => {
      let c;
      try {
        c = new OffscreenCanvas(w, h);
        c.getContext("2d").drawImage(canvas, x, y, w, h, 0, 0, w, h); // (the canvas as it is now: newer than when asked)
      } catch (e) { post({ op: "log", text: "the card under the 3D not read: " + e }); done(); return; }
      c.convertToBlob({ type: "image/png" }).then((b) => b.arrayBuffer()).then((buf) => {
        const png = b64(new Uint8Array(buf));
        if (key + ":" + png !== underSent) { underSent = key + ":" + png; post({ op: "under", key, png }); }
        underSentAt = performance.now();
      }).catch((e) => post({ op: "log", text: "the card under the 3D not sent: " + e })).finally(done);
    }, Math.max(0, 250 - (performance.now() - underSentAt)));
  }

  /** a scene3d message from the worker (after scene3d.js had it) */
  const seen = {};
  function forward(m) {
    seen[m.op] = (seen[m.op] || 0) + 1;
    if (m.op === "frame") workerAt = performance.now();
    applyShowing();
    switch (m.op) {
      case "mesh": sent.meshes++; post({ op: "mesh", id: m.id, v: b64(m.vertices), i: b64(m.indices) }); break;
      case "meshVertices": post({ op: "meshVertices", id: m.id, v: b64(m.vertices) }); break;
      case "dropMesh": post({ op: "dropMesh", id: m.id }); break;
      case "texture": sent.textures++; post({ op: "texture", id: m.id, w: m.w, h: m.h, argb: b64(m.argb), smooth: !!m.smooth, repeat: !!m.repeat }); break;
      case "dropTexture": post({ op: "dropTexture", id: m.id }); break;
      case "videoTexture": sent.textures++; post({ op: "videoTexture", id: m.id, clip: m.clip, half: m.half, w: m.w, h: m.h }); sendClip(m.clip); break;
      case "log": post({ op: "log", text: m.text }); break; // (the worker's: WebScene3d's waits that ran out)
      case "vr": vrKey = m.key; post({ op: "vr", key: m.key }); break;
      // the stack's space styles and a style a script asked for (REALITYKIT-SPEC-ja.md §3: player.js, kind "space")
      case "spaceStyles": post({ op: "spaceStyles", text: m.text }); break;
      case "spaceRequest": post({ op: "spaceRequest", style: m.style }); break;
      case "drop": post({ op: "drop", key: m.key }); break;
      case "frame":
        if (m.bg && m.bg.length > 3) seeThrough.set(m.key, m.bg[3] < 1);
        if (vrKey && m.key !== vrKey) return; // (only the scene the card shows: the card's other views stay on the card)
        if (busy && performance.now() - sentAt > 300) {
          if (!late) post({ op: "log", text: "frame not taken for " + Math.round(performance.now() - sentAt) + " ms: sent again" });
          late++; pending = null; sendFrame(m);
        } else if (busy) pending = m; else sendFrame(m);
        break;
    }
  }

  // (the app may ask before scene3d.js is there - it comes with the first 3D message - so the wish is kept and applied then)
  let showWanted = null, showApplied = null;
  function applyShowing() {
    if (showWanted === null || showWanted === showApplied) return;
    const x = api.scene3dXr();
    if (x) { x.showing(showWanted, true); showApplied = showWanted; }
  }

  /** each card frame with views (player.js): the shown scene's view cut out of the card and its place told to the app */
  function shownAt(v) {
    for (let k = 0; v && k + 4 < v.length; k += 5) if (!vrKey || v[k] === vrKey) return k;
    return -1;
  }
  /** the key of the card's view the app shows in its portal (the page leaves its place clear), 0 when there is none: the
   *  card's other views - Hozuki Night's face beside the talk - are still the page's to draw (they were not drawn at all
   *  while the app showed the scene, 2026-12-05 device check); -1 in the portal with none of the views shown (all the page's) */
  function cutKey(v) {
    if (!portal) return 0;
    const at = shownAt(v);
    return at < 0 ? -1 : v[at];
  }
  function views(v, canvas, layers, fresh) {
    if (!portal) return;
    // (a frame with the 3D drawn into the card's picture: the hole and the app's scene as they were)
    if (v === "keep") return;
    const at = shownAt(v);
    // (a card with no 3D view, or none of the shown scene: the hole closed and the app's scene put away - the portal kept
    // the last card's 3D and the card under it was never seen, Hozuki Night's ending, 2026-12-05 device check)
    if (at < 0) { if (hole || lastRect) { portalOff(); post({ op: "vr", key: 0 }); } return; }
    if (!canvas.width) return;
    // (the size the page gave it, a fraction too: clientWidth is rounded, and the clip would cut its last pixels off)
    const W = parseFloat(canvas.style.width) || canvas.clientWidth, H = parseFloat(canvas.style.height) || canvas.clientHeight;
    const s = W / canvas.width, r = canvas.getBoundingClientRect();
    const x = v[at + 1] * s, y = v[at + 2] * s, w = v[at + 3] * s, h = v[at + 4] * s;
    canvas.style.clipPath = "polygon(evenodd, 0 0, " + W + "px 0, " + W + "px " + H + "px, 0 " + H + "px, 0 0, " + x + "px " + y + "px, "
      + (x + w) + "px " + y + "px, " + (x + w) + "px " + (y + h) + "px, " + x + "px " + (y + h) + "px, " + x + "px " + y + "px)";
    cutCanvas = canvas;
    // (the page's 3D layer stays: it draws the other views only, the shown one's place left clear - scene3d.compose)
    // (the page fits the card with a CSS scale: the clip-path is in the canvas's own CSS pixels, the place in the page's)
    const sx = r.width / canvas.width, sy = r.height / canvas.height;
    const rect = [r.left + v[at + 1] * sx, r.top + v[at + 2] * sy, v[at + 3] * sx, v[at + 4] * sy, window.innerWidth, window.innerHeight]
      .map((n) => Math.round(n * 10) / 10);
    hole = rect;
    // (and the whole card's place: the app sizes the card in the space by it, as xr.js sizes its panel)
    const card = [r.left, r.top, r.width, r.height].map((n) => Math.round(n * 10) / 10);
    const key = rect.join(",") + ";" + card.join(",");
    if (key !== lastRect) {
      lastRect = key;
      post({ op: "portal", x: rect[0], y: rect[1], w: rect[2], h: rect[3], vw: rect[4], vh: rect[5], cx: card[0], cy: card[1], cw: card[2], ch: card[3] });
    }
    // (a see-through scene: the card's picture under its view to the app, when it or the view's place is new)
    if (seeThrough.get(v[at])) {
      const ux = Math.round(v[at + 1]), uy = Math.round(v[at + 2]), uw = Math.round(v[at + 3]), uh = Math.round(v[at + 4]);
      const place = v[at] + ":" + ux + "," + uy + "," + uw + "," + uh;
      if (uw > 0 && uh > 0 && (fresh || place !== underPlace)) { underPlace = place; sendUnder(canvas, ux, uy, uw, uh, v[at]); }
    } else underPlace = "";
  }
  function portalOff() {
    if (cutCanvas) cutCanvas.style.clipPath = "";
    for (const c of document.querySelectorAll("canvas")) if (c.style.visibility === "hidden") c.style.visibility = "";
    lastRect = ""; hole = null;
    post({ op: "portal", x: 0, y: 0, w: 0, h: 0, vw: window.innerWidth, vh: window.innerHeight });
  }

  window.hzNative = {
    /** the card window shows the 3D in a portal (true) or the card draws it again */
    portal(on) {
      portal = !!on;
      document.documentElement.classList.toggle("hz-native-portal", portal);
      if (!portal) portalOff();
    },
    /** the app took the last frame: the newest since then goes */
    ack() {
      if (late) { post({ op: "log", text: "frames taken again after " + late + " sent unanswered" }); late = 0; }
      busy = false; if (pending) { const m = pending; pending = null; sendFrame(m); }
    },
    /** a pointer's ray in the scene (PlayerHost.RAY): phase 1 press, 2 release, 3 move, 4 gone */
    ray(phase, ox, oy, oz, dx, dy, dz) {
      if (phase === 1) api.xrPress(true);
      api.xrRay(phase, [ox, oy, oz], [dx, dy, dz]);
      if (phase === 2) api.xrPress(false);
    },
    /** the app shows the 3D itself (true: the card's own picture of it is not drawn) or no longer */
    showing(on) { showWanted = !!on; applyShowing(); },
    /** what the app shows (REALITYKIT-SPEC-ja.md §3): the styles this device can show (a comma list) and the one shown now,
     *  to the player (the spaceStyle3D, spaceStyleChanged3D) */
    spaceShown(styles, current) {
      document.documentElement.classList.toggle("hz-native-space", current === "mixed" || current === "progressive" || current === "full");
      api.sendText(20, (styles || "") + "\n" + (current || ""));
    },
    /** the app plays the sounds placed in 3D itself, from where their nodes are (spatial audio, §5): player.html hands each new
     *  voice over (voice) and keeps it silent */
    spatial: false,
    setSpatial(on) { this.spatial = !!on; },
    /** a new 3D voice the app plays: its sound's samples sent once (mono, float), then the voice */
    voice(m, buf) {
      if (!soundsSent.has(m.id)) {
        soundsSent.add(m.id);
        const n = buf.length, mono = new Float32Array(n);
        for (let c = 0; c < buf.numberOfChannels; c++) { const d = buf.getChannelData(c); for (let i = 0; i < n; i++) mono[i] += d[i] / buf.numberOfChannels; }
        post({ op: "sound", id: m.id, rate: buf.sampleRate, pcm: b64(mono) });
      }
      post({ op: "voice", voice: m.voice, id: m.id, loop: !!m.loop });
    },
    voicePlace(m) { post({ op: "voicePlace", voice: m.voice, x: m.x, y: m.y, z: m.z, volume: m.volume, range: m.range }); },
    voiceStop(voice) { post({ op: "voiceStop", voice }); },
    /** (checks) what went to the app so far */
    sent: () => Object.assign({ seen: Object.assign({}, seen), vrKey, busy, pending: !!pending }, sent)
  };
  post({ op: "hello", isolated: !!self.crossOriginIsolated, webgpu: !!navigator.gpu });
  return { forward, views, cutKey };
};
