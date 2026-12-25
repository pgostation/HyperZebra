// A classic program's page in a headset (VR-SPEC-ja.md §10, WebXR: Meta Quest's browser, Safari on Apple Vision Pro):
// the Mac's screen as a big screen in front of you, and its 3D with depth.
//
//   - The screen: a flat panel SCREEN_WIDTH metres wide, SCREEN_DISTANCE metres ahead of where the head is when the session
//     starts (turned about the up axis only; recentring the headset puts it ahead again), the page's frames on it.
//   - Both eyes: the left eye sees the program's own frames. While the session runs the player draws each QuickDraw 3D, RAVE
//     and OpenGL frame a second time from a little to the right (gpu3d.js: every vertex moved by its own 1/w, the renderers'
//     perspective) and the worker sends the right eye's screen with each frame (m.right): the 3D seen through the screen, the
//     rest - menus, windows, a score drawn over the 3D - flat on it. A frame with no 3D on it goes to both eyes.
//   - Pointing: a controller's or hand's ray, or Vision Pro's look-and-pinch, is the mouse on the screen; the trigger or the
//     pinch is its button. A thumbstick gives the arrow keys, A (or X) Space, B (or Y) Return. With the grip held, the stick
//     changes the depth instead: up and down how deep (strength), left and right where the screen sits in the scene
//     (convergence); kept in this browser for the program.
// attach() puts the session on the page's VR button; preview() shows the right eye beside the screen without a headset
// (classic.html ?stereo=preview: a check, and cross-eyed viewing).
self.hzXrClassic = (function () {
  "use strict";
  const PRESS = 1, RELEASE = 2, MOVE = 3;
  const SCREEN_WIDTH = (() => { const m = /[?&]xrwidth=([0-9.]+)/.exec(location.search); const v = m ? parseFloat(m[1]) : 2.4; return v > 0.3 && v < 20 ? v : 2.4; })();
  const SCREEN_DISTANCE = (() => { const m = /[?&]xrdistance=([0-9.]+)/.exec(location.search); const v = m ? parseFloat(m[1]) : 2.0; return v > 0.3 && v < 30 ? v : 2.0; })();
  const SCALE = (() => { const m = /[?&]xrscale=([0-9.]+)/.exec(location.search); const v = m ? parseFloat(m[1]) : 1; return v > 0.2 && v <= 2 ? v : 1; })();
  const STICK_ON = 0.6, STICK_OFF = 0.4, ARROWS = [[37, 2, -1], [39, 2, 1], [38, 3, -1], [40, 3, 1]];
  /** the program's own buttons: A / X → Space, B / Y → Return (xr-standard gamepad buttons 4 and 5) */
  const BUTTON_KEYS = [[4, 32, 32], [5, 13, 13]];
  /** the depth settings' defaults and ranges (shares of the 3D's width; convergence: the share of the scene behind the screen) */
  const DEFAULTS = { strength: 0.02, convergence: 0.75, pop: 0.02 };
  const LIMITS = { strength: [0, 0.05], convergence: [0, 1], pop: [0, 0.05] };

  // ------------------------------------------------------------------ 4x4 matrices (columns, as WebXR's)
  function mul(a, b) {
    const o = new Float32Array(16);
    for (let c = 0; c < 4; c++) for (let r = 0; r < 4; r++) {
      let s = 0;
      for (let k = 0; k < 4; k++) s += a[k * 4 + r] * b[c * 4 + k];
      o[c * 4 + r] = s;
    }
    return o;
  }
  function rotate(q, v) { // a quaternion (x, y, z, w) turning a vector
    const [x, y, z, w] = q, tx = 2 * (y * v[2] - z * v[1]), ty = 2 * (z * v[0] - x * v[2]), tz = 2 * (x * v[1] - y * v[0]);
    return [v[0] + w * tx + y * tz - z * ty, v[1] + w * ty + z * tx - x * tz, v[2] + w * tz + x * ty - y * tx];
  }
  const add = (a, b, k) => [a[0] + b[0] * k, a[1] + b[1] * k, a[2] + b[2] * k];
  const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
  const clamp = (v, [lo, hi]) => Math.max(lo, Math.min(hi, v));

  // ------------------------------------------------------------------ the depth settings
  /** what the export chose (manifest "stereo"), then what was changed in a headset for this program (this browser's) */
  function settingsOf(chosen, key) {
    const s = Object.assign({}, DEFAULTS);
    if (chosen && typeof chosen === "object") for (const k of Object.keys(DEFAULTS)) if (typeof chosen[k] === "number") s[k] = chosen[k];
    try { const kept = JSON.parse(localStorage.getItem("hz-stereo " + key) || "null"); if (kept) for (const k of Object.keys(DEFAULTS)) if (typeof kept[k] === "number") s[k] = kept[k]; } catch (e) {}
    for (const k of Object.keys(DEFAULTS)) s[k] = clamp(s[k], LIMITS[k]);
    return s;
  }
  function keep(key, s) { try { localStorage.setItem("hz-stereo " + key, JSON.stringify(s)); } catch (e) {} }

  // ------------------------------------------------------------------ drawing
  function programs(gl) {
    function compile(vs, fs) {
      const p = gl.createProgram();
      for (const [type, src] of [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]]) {
        const s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s);
        if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error("shader: " + gl.getShaderInfoLog(s));
        gl.attachShader(p, s);
      }
      gl.linkProgram(p);
      if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error("program: " + gl.getProgramInfoLog(p));
      return p;
    }
    // a quad: centre, half its width and half its height as vectors (the screen, its frame, the pointer's dot)
    const quad = compile(`#version 300 es
uniform mat4 uMvp; uniform vec3 uC, uR, uU;
out vec2 vUv;
void main() {
  int k = gl_VertexID; vec2 uv = vec2((k == 1 || k == 2 || k == 4) ? 1.0 : 0.0, (k == 2 || k == 4 || k == 5) ? 1.0 : 0.0);
  vUv = uv;
  gl_Position = uMvp * vec4(uC + uR * (uv.x * 2.0 - 1.0) + uU * (1.0 - uv.y * 2.0), 1.0);
}`, `#version 300 es
precision mediump float;
uniform sampler2D uTex; uniform vec4 uColor; uniform int uTextured;
in vec2 vUv; out vec4 o;
void main() { o = uTextured != 0 ? vec4(texture(uTex, vUv).rgb, 1.0) : uColor; }`);
    const line = compile(`#version 300 es
uniform mat4 uMvp; uniform vec3 uA, uB;
void main() { gl_Position = uMvp * vec4(gl_VertexID == 0 ? uA : uB, 1.0); }`, `#version 300 es
precision mediump float; uniform vec4 uColor; out vec4 o; void main() { o = uColor; }`);
    const u = (p, names) => Object.fromEntries(names.map((n) => [n, gl.getUniformLocation(p, n)]));
    return { quad, line, q: u(quad, ["uMvp", "uC", "uR", "uU", "uTex", "uColor", "uTextured"]), l: u(line, ["uMvp", "uA", "uB", "uColor"]) };
  }
  function texture(gl, old, bitmap) {
    const t = old || gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, t);
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, bitmap);
    gl.generateMipmap(gl.TEXTURE_2D);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    return t;
  }

  // ------------------------------------------------------------------ checks (tools/spatial-media/xr-classic-eyes.cjs)
  /** the frames shown, and with keepPairs the last pair of screens (left eye's, right eye's) as pixels */
  let lastPair = null;
  function counted(left, right) {
    const x = self.hzXrClassic;
    if (left) x.leftFrames = (x.leftFrames || 0) + 1;
    if (right) x.rightFrames = (x.rightFrames || 0) + 1;
    if (!x.keepPairs || !left || !right || left.width !== right.width || left.height !== right.height) return;
    const c = new OffscreenCanvas(left.width, left.height), g = c.getContext("2d", { willReadFrequently: true });
    g.drawImage(left, 0, 0); const l = g.getImageData(0, 0, c.width, c.height).data;
    g.drawImage(right, 0, 0); const r = g.getImageData(0, 0, c.width, c.height).data;
    lastPair = { w: c.width, h: c.height, l, r };
  }
  /** the last pair: the share of pixels that differ, and the share of the menu bar's (the top 20 rows) that are the same */
  function compareLast() {
    if (!lastPair) return null;
    const { w, h, l, r } = lastPair, off = (i) => Math.abs(l[i] - r[i]) > 8 || Math.abs(l[i + 1] - r[i + 1]) > 8 || Math.abs(l[i + 2] - r[i + 2]) > 8;
    let differ = 0, bar = 0;
    for (let i = 0; i < w * h * 4; i += 4) if (off(i)) { differ++; if (i < w * 20 * 4) bar++; }
    return { width: w, height: h, differ: differ / (w * h), menuBarSame: 1 - bar / (w * 20) };
  }

  // ------------------------------------------------------------------ the session
  let session = null;
  /**
   * The VR button (opts.button) starts and ends a session. opts: chosen (the export's depth settings, manifest "stereo";
   * false: the screen without depth), key (the program's, for the settings kept here), status (a line for the page)
   */
  function attach(api, opts) {
    const button = opts.button;
    if (!button || !navigator.xr || !navigator.xr.isSessionSupported) return;
    navigator.xr.isSessionSupported("immersive-vr").then((yes) => {
      if (!yes) return;
      button.hidden = false;
      button.addEventListener("click", () => {
        if (session) { session.end(); return; }
        if (document.activeElement && document.activeElement.blur) document.activeElement.blur(); // (Vision Pro: the keyboard away)
        navigator.xr.requestSession("immersive-vr", { optionalFeatures: ["local-floor", "hand-tracking"] })
          .then((s) => run(s, api(), opts))
          .catch((e) => { console.warn("VR: " + e); if (opts.status) opts.status("VR could not start: " + (e && e.message || e)); });
      });
    }).catch(() => {});
  }

  async function run(s, api, opts) {
    if (!api) { s.end(); return; }
    session = s;
    const button = opts.button, depthOn = opts.chosen !== false;
    const settings = settingsOf(opts.chosen, opts.key || "");
    let gl = null, progs = null, space = null, base = null, anchored = false, screen = null;
    let left = null, right = null, rightNow = false, frameW = 4, frameH = 3;
    const held = new Map(); // input source → {keys: Set, buttons: [], adjusting}
    const pending = new Map(); // a press waiting for its source's first pose (Vision Pro's look-and-pinch)
    const lastHit = new Map(); // source → {s, t} where its ray met the screen last
    let pressedBy = null;
    const ended = () => {
      session = null;
      api.xrLayers = null; api.inXr = false;
      api.stereo(false);
      for (const h of held.values()) for (const code of h.keys) api.padKey(false, code, 0, 0, 0);
      if (pressedBy) { const at = lastHit.get(pressedBy) || { s: 0, t: 0 }; api.xrMouse(RELEASE, at.s, at.t); pressedBy = null; }
      if (gl) { for (const t of [left, right]) if (t) gl.deleteTexture(t); }
      if (button) button.textContent = "VR";
    };
    s.addEventListener("end", ended);
    try {
      const canvas = document.createElement("canvas");
      gl = canvas.getContext("webgl2", { xrCompatible: true, antialias: false, alpha: false });
      if (!gl) throw new Error("this browser has no WebGL 2");
      if (gl.makeXRCompatible) await gl.makeXRCompatible();
      progs = programs(gl);
      s.updateRenderState({ baseLayer: new XRWebGLLayer(s, gl, { antialias: true, framebufferScaleFactor: SCALE }) });
      base = space = await s.requestReferenceSpace("local");
      if (base.addEventListener) base.addEventListener("reset", () => { anchored = false; space = base; });
    } catch (e) {
      console.warn("VR: " + e);
      s.end();
      return;
    }
    if (button) button.textContent = "Exit VR";
    api.inXr = true;
    // the page's frames from now on: the left eye's, and the right eye's when the frame has 3D on it
    api.xrLayers = (m) => {
      counted(m.bitmap, m.right);
      if (m.bitmap) { left = texture(gl, left, m.bitmap); frameW = m.bitmap.width; frameH = m.bitmap.height; }
      if (m.right) { right = texture(gl, right, m.right); rightNow = true; }
      else if (m.bitmap) rightNow = false;
    };
    api.stereo(depthOn, settings.strength, settings.convergence, settings.pop);
    api.redraw();

    /** the screen: its centre, half its width and half its height as vectors, and its normal (in the session's space) */
    function screenAt(pose) {
      const p = pose.transform.position, q = pose.transform.orientation;
      const f = rotate([q.x, q.y, q.z, q.w], [0, 0, -1]);
      const yaw = Math.atan2(-f[0], -f[2]), fw = [-Math.sin(yaw), 0, -Math.cos(yaw)], r = [Math.cos(yaw), 0, -Math.sin(yaw)];
      const h = SCREEN_WIDTH * frameH / frameW;
      return { c: add([p.x, p.y, p.z], fw, SCREEN_DISTANCE), r: [r[0] * SCREEN_WIDTH / 2, 0, r[2] * SCREEN_WIDTH / 2], u: [0, h / 2, 0], n: [-fw[0], 0, -fw[2]] };
    }
    /** where a ray meets the screen: s, t from its top left (0-1 on it), and the point */
    function hit(o, d) {
      if (!screen) return null;
      const den = dot(d, screen.n);
      if (Math.abs(den) < 1e-6) return null;
      const k = dot([screen.c[0] - o[0], screen.c[1] - o[1], screen.c[2] - o[2]], screen.n) / den;
      if (k <= 0) return null;
      const p = add(o, d, k), v = [p[0] - screen.c[0], p[1] - screen.c[1], p[2] - screen.c[2]];
      const s = (dot(v, screen.r) / dot(screen.r, screen.r) + 1) / 2, t = (1 - dot(v, screen.u) / dot(screen.u, screen.u)) / 2;
      return { s, t, p, k, on: s >= 0 && s <= 1 && t >= 0 && t <= 1 };
    }
    function rayOf(pose) {
      const p = pose.transform.position, q = pose.transform.orientation;
      return { o: [p.x, p.y, p.z], d: rotate([q.x, q.y, q.z, q.w], [0, 0, -1]) };
    }
    function press(src, down) {
      const at = lastHit.get(src);
      if (down) {
        if (!at || !at.on || pressedBy) return;
        pressedBy = src; api.xrMouse(PRESS, at.s, at.t);
      } else if (pressedBy === src) {
        const a = at || { s: 0, t: 0 };
        pressedBy = null; api.xrMouse(RELEASE, clamp(a.s, [0, 1]), clamp(a.t, [0, 1]));
      }
    }
    s.addEventListener("selectstart", (e) => { if (lastHit.has(e.inputSource)) press(e.inputSource, true); else pending.set(e.inputSource, true); });
    s.addEventListener("selectend", (e) => {
      if (pending.has(e.inputSource)) { pending.set(e.inputSource, false); return; } // (let go before it had a pose: pressed then let go)
      press(e.inputSource, false);
    });
    s.addEventListener("inputsourceschange", (e) => {
      for (const src of e.removed || []) {
        const h = held.get(src); if (h) for (const code of h.keys) api.padKey(false, code, 0, 0, 0);
        held.delete(src); pending.delete(src);
        if (pressedBy === src) press(src, false);
        lastHit.delete(src);
      }
    });
    /** the stick and buttons of a controller: keys, or with the grip held the depth settings */
    function pad(src, dt) {
      const g = src.gamepad; if (!g) return;
      let h = held.get(src); if (!h) { h = { keys: new Set(), buttons: [] }; held.set(src, h); }
      const grip = g.buttons[1] && g.buttons[1].pressed;
      const ax = g.axes.length >= 4 ? [g.axes[2], g.axes[3]] : g.axes.length >= 2 ? [g.axes[0], g.axes[1]] : [0, 0];
      if (grip && depthOn) {
        for (const code of h.keys) api.padKey(false, code, 0, 0, 0);
        h.keys.clear();
        const dz = (v) => Math.abs(v) < 0.2 ? 0 : v;
        const up = -dz(ax[1]), side = dz(ax[0]);
        if (up || side) {
          settings.strength = clamp(settings.strength + up * 0.01 * dt, LIMITS.strength); settings.pop = clamp(settings.strength, LIMITS.pop);
          settings.convergence = clamp(settings.convergence - side * 0.25 * dt, LIMITS.convergence);
          api.stereo(true, settings.strength, settings.convergence, settings.pop);
          h.changed = true;
        } else if (h.changed) { h.changed = false; keep(opts.key || "", settings); }
      } else for (const [code, axis, sign] of ARROWS) {
        const v = (axis === 2 ? ax[0] : ax[1]) * sign, on = h.keys.has(code);
        if (!on && v > STICK_ON) { h.keys.add(code); api.padKey(true, code, 0, 0, 0); }
        else if (on && v < STICK_OFF) { h.keys.delete(code); api.padKey(false, code, 0, 0, 0); }
      }
      for (const [index, code, ch] of BUTTON_KEYS) {
        const b = g.buttons[index], down = !!(b && b.pressed);
        if (down !== !!h.buttons[index]) { h.buttons[index] = down; api.padKey(down, code, down ? ch : 0, 0, 0); }
      }
    }

    let lastTime = 0;
    const frame = (time, f) => {
      if (!session) return;
      s.requestAnimationFrame(frame);
      const dt = lastTime ? Math.min(0.1, (time - lastTime) / 1000) : 0; lastTime = time;
      const viewer = f.getViewerPose(space);
      if (!viewer) return;
      if (!anchored) { screen = screenAt(viewer); anchored = true; }
      else if (screen) { const h = SCREEN_WIDTH * frameH / frameW; if (Math.abs(screen.u[1] * 2 - h) > 1e-4) screen.u = [0, h / 2, 0]; }
      // pointing: each source's ray, the mouse where the pressing one (else a controller's) meets the screen
      const rays = [];
      let mover = null;
      for (const src of s.inputSources) {
        if (src.gamepad) pad(src, dt);
        const pose = src.targetRaySpace ? f.getPose(src.targetRaySpace, space) : null;
        if (!pose) continue;
        const r = rayOf(pose), at = hit(r.o, r.d);
        if (at) lastHit.set(src, at); else lastHit.delete(src);
        if (pending.has(src)) { const still = pending.get(src); pending.delete(src); press(src, true); if (!still) press(src, false); }
        if (src.targetRayMode === "tracked-pointer") rays.push({ r, at });
        if (pressedBy === src || !mover && src.targetRayMode === "tracked-pointer" && at && at.on) mover = { src, at };
      }
      if (mover) api.xrMouse(MOVE, clamp(mover.at.s, [0, 1]), clamp(mover.at.t, [0, 1]));
      // the views
      const layer = s.renderState.baseLayer;
      gl.bindFramebuffer(gl.FRAMEBUFFER, layer.framebuffer);
      gl.clearColor(0.045, 0.047, 0.055, 1); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
      gl.enable(gl.DEPTH_TEST); gl.disable(gl.CULL_FACE);
      for (const view of viewer.views) {
        const vp = layer.getViewport(view);
        gl.viewport(vp.x, vp.y, vp.width, vp.height);
        const mvp = mul(view.projectionMatrix, view.transform.inverse.matrix);
        if (!screen) continue;
        gl.useProgram(progs.quad);
        gl.uniformMatrix4fv(progs.q.uMvp, false, mvp);
        // a dark frame a little behind the screen, then the screen: the left eye's frame, or for the right eye its own
        const back = add(screen.c, screen.n, -0.01);
        gl.uniform1i(progs.q.uTextured, 0); gl.uniform4f(progs.q.uColor, 0.12, 0.12, 0.13, 1);
        gl.uniform3fv(progs.q.uC, back); gl.uniform3fv(progs.q.uR, screen.r.map((v) => v * 1.03)); gl.uniform3fv(progs.q.uU, [0, screen.u[1] + SCREEN_WIDTH * 0.015, 0]);
        gl.drawArrays(gl.TRIANGLES, 0, 6);
        const tex = view.eye === "right" && rightNow && right ? right : left;
        if (tex) {
          gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, tex); gl.uniform1i(progs.q.uTex, 0);
          gl.uniform1i(progs.q.uTextured, 1);
          gl.uniform3fv(progs.q.uC, screen.c); gl.uniform3fv(progs.q.uR, screen.r); gl.uniform3fv(progs.q.uU, screen.u);
          gl.drawArrays(gl.TRIANGLES, 0, 6);
        }
        // the controllers' rays, and a dot where they meet the screen
        gl.uniform1i(progs.q.uTextured, 0);
        for (const { r, at } of rays) {
          if (at && at.on) {
            const dotAt = add(at.p, screen.n, 0.004), size = SCREEN_WIDTH * 0.004;
            gl.uniform4f(progs.q.uColor, 1, 1, 1, 1);
            gl.uniform3fv(progs.q.uC, dotAt); gl.uniform3fv(progs.q.uR, [screen.r[0] / (SCREEN_WIDTH / 2) * size, 0, screen.r[2] / (SCREEN_WIDTH / 2) * size]); gl.uniform3fv(progs.q.uU, [0, size, 0]);
            gl.drawArrays(gl.TRIANGLES, 0, 6);
          }
        }
        gl.useProgram(progs.line);
        gl.uniformMatrix4fv(progs.l.uMvp, false, mvp);
        for (const { r, at } of rays) {
          const end = at && at.on ? at.p : add(r.o, r.d, 3);
          gl.uniform4f(progs.l.uColor, 0.55, 0.75, 1, 1);
          gl.uniform3fv(progs.l.uA, r.o); gl.uniform3fv(progs.l.uB, end);
          gl.drawArrays(gl.LINES, 0, 2);
        }
      }
    };
    s.requestAnimationFrame(frame);
  }

  /**
   * Without a headset: the right eye's screen in {@code canvas} beside the page's (classic.html ?stereo=preview), each frame
   * that has one. Returns a function that ends it.
   */
  function preview(api, canvas, chosen, key) {
    const settings = settingsOf(chosen, key || "");
    const g = canvas.getContext("2d");
    let frames = 0;
    api.rightEye = (right, left) => {
      counted(left, right);
      if (canvas.width !== right.width || canvas.height !== right.height) { canvas.width = right.width; canvas.height = right.height; }
      g.drawImage(right, 0, 0); frames++;
      self.hzXrClassic.previewFrames = frames;
    };
    api.stereo(true, settings.strength, settings.convergence, settings.pop);
    return () => { api.rightEye = null; api.stereo(false); };
  }

  return { attach, preview, settingsOf, compareLast, DEFAULTS, LIMITS };
})();
