// The browser's side of the 3D scene part (3D-BASIC-SPEC-ja.md §9): WebScene3d.java (in the player's worker) sends each
// frame of a scene here and this draws it with WebGPU on the page, with the same shader as the desktop's wgpu
// (Shading3DWgsl.SOURCE, given at init), so the browser shows what the desktop shows. player.js loads this file the first
// time the worker sends a "scene3d" message and hands every such message to message().
//
// Why on the page: the worker runs the player for ever and waits with Atomics.wait, so it never gets back to its event loop
// and WebGPU's promises (the adapter, the device, mapAsync) would never settle there. The page has an event loop; the
// worker reads what comes back from SharedArrayBuffers it made and sent along:
//   state   Int32Array: [0] 1 ready / -1 nothing draws here (0 while starting), [1] pictures back since the worker last looked,
//           [2] what draws: 1 WebGPU, 2 WebGL 2 (only the check mode below), 3 nothing (no WebGPU, but a headset can be
//           used: the frames are only kept for VR, the card's pictures drawn in Java), [3] VR: 0 no headset here, 1 a headset
//           can be used (the worker then says which scene VR shows: op "vr"), 2 a VR session is showing, [4] how often
//           WebGPU was started again after its device was lost (the worker then sends the meshes, textures and scenes again)
//   result  per scene (made again at another size): Int32Array [0] seq, [1] width, [2] height, [3] busy (the worker sets it
//           when it sends a frame, this clears it when the picture is back), then width x height ARGB ints
// and the page wakes the worker (player.js's wake) when a picture is back, so the card is drawn again.
//
// While one picture of a scene is on its way the worker sends no other frame of it: no queue builds up behind a slow card.
//
// What the worker sent is also kept here (store, the last frame of each scene) where a VR headset can be used: WebXR draws
// only with WebGL, so a VR session draws the scene with WebGL 2 (xr.js, scene3d-gl.js), each eye from the headset's place.
// The card's pictures are never drawn with WebGL (2026-11-29: no WebGL 2 backend; a browser without WebGPU draws them in
// Java) - except in the check mode webgl3d=1 in the page's address, which draws them as a headset would, to compare.
self.hzScene3d = function (wake, options) {
  "use strict";
  let device = null, queue = null, shader = null, layout = null, bglFrame = null, bglDraw = null, bglTex = null, state = null;
  let white = null, flatNormal = null, frameBuf = null, drawBuf = null, drawCap = 0, frameBG = null, drawBG = null;
  const DRAW_INTS = 13; // per draw: mesh, first, count, cull, clockwise, five textures, casts a shadow, see-through, the right eye's base texture (WebScene3d.DRAW_INTS)
  const pipelines = new Map(), meshes = new Map(), textures = new Map(), groups = new Map(), targets = new Map();
  const PARTICLE_WORDS = 12; // (Particles3D.FLOATS)
  let partBuf = null;
  const FRAME_BYTES = 159 * 16, DRAW_BYTES = 20 * 16, STRIDE = 512, SHADOW_PARAMS = 153 * 4; // (Shading3DWgsl.FRAME_VEC4S, DRAW_VEC4S, DRAW_STRIDE, SHADOW_PARAMS)
  let bglShadowFrame = null, shadowLayout = null, shadowPipe = null, shadowTex = null, shadowSize = 0, shadowSampler = null, shadowFrameBG = null;
  const VIS = 3; // GPUShaderStage.VERTEX | FRAGMENT
  options = options || {};
  /** what the worker sent: meshes (id → {v, i, ver, indexVer}) and textures (id → {w, h, argb, smooth, repeat, ver}; a video's:
   *  argb null and video {clip, half}); videoOf finds a clip (player.js: {video, frames}) */
  const store = { meshes: new Map(), textures: new Map(), videoOf: (id) => options.videoOf ? options.videoOf(id) : null };
  /** the textures a page video fills (WebScene3d videoTexture: a 3D board's video, VR-SPEC-ja.md §9.6): id → {clip, half,
   *  w, h, frames (the clip's picture count when last copied), canvas (where a browser cannot copy part of a video)} */
  const videoTex = new Map();
  /** each scene's last frame (by key), the scene VR shows (0: none, null: not said yet), the GLSL (Shading3DGlsl), the WebGL picture drawer */
  const latest = new Map();
  let vrKey = null, glsl = null, glPictures = null, version = 0, xrShowing = false, appShowing = false, onVr = null, noGpu = false;
  /** the meshes that moved while a VR session showed (ids): not written to WebGPU's buffers yet */
  const moved = new Set();
  /** pictures drawn so far: with WebGPU, with WebGL, not drawn (a VR session showing) - for tests and the curious */
  const drawn = { webgpu: 0, webgl: 0, skipped: 0, composed: 0 };

  /** WebGPU cannot draw here, or stopped drawing (lost, failing or not answering): the scenes are drawn in Java from now on,
   *  and the worker draws the card again (state[1]) so a 3D space it left to the page is not left white; where a headset can
   *  be used the frames still come, kept for VR only */
  let failed = false;
  function fail(why, quiet) {
    if (failed) return;
    failed = true;
    console.warn("3D drawn without the graphics card: " + why);
    // (the page tells the player too - Java draws a big scene a frame in seconds, which looks like a hang - but not a browser
    // that simply has no WebGPU: there it was always so)
    if (!quiet && options.problem) { try { options.problem(why); } catch (e) {} }
    device = null; noGpu = true;
    if (options.xr) ready(3); else { Atomics.store(state, 0, -1); Atomics.add(state, 1, 1); wake(); }
  }
  /** The device was lost (the graphics process restarted, or took it for other pages): a new one is asked for and the worker
   *  sends everything again (state[4]). Before, the 3D was drawn in Java from then on - a frame in seconds, a game's battle
   *  could not go on (2026-12-22). Lost more than RESTARTS times in RESTART_SPAN_MS it is given up */
  const RESTARTS = 3, RESTART_SPAN_MS = 300000;
  let wgsl = null, losses = [];
  function lost(why) {
    const now = performance.now();
    losses = losses.filter((t) => now - t < RESTART_SPAN_MS);
    losses.push(now);
    if (losses.length > RESTARTS) { fail(why); return; }
    console.warn("3D: " + why + "; started again");
    device = queue = shader = null;
    // (the lost device's: nothing to destroy, and nothing of it can be used with the new one)
    for (const m of [pipelines, meshes, textures, groups, targets, composeTargets]) m.clear();
    shadowPipe = shadowTex = drawBuf = partBuf = canvasCtx = blitPipe = null;
    shadowSize = drawCap = badFrames = workSince = 0;
    Atomics.store(state, 0, 0);
    start(() => Atomics.add(state, 4, 1));
  }

  /** how long WebGPU may take to start (a browser whose graphics process hangs never settles its promises: Safari, 2026-12-13) */
  const START_WAIT_MS = 8000;

  function init(m) {
    state = new Int32Array(m.state);
    glsl = m.glsl;
    // (a VR session may be showing already: one started on a card without 3D, the title)
    if (options.xr || xrShowing) Atomics.store(state, 3, xrShowing ? (appShowing ? 3 : 2) : 1);
    const webgl = (why) => { // (the check mode: the card's pictures drawn as a VR headset draws the scene)
      loadGl().then(() => {
        const canvas = typeof OffscreenCanvas !== "undefined" ? new OffscreenCanvas(1, 1) : document.createElement("canvas");
        const gl = canvas.getContext("webgl2", { antialias: false, depth: false, alpha: true, premultipliedAlpha: false });
        if (!gl) throw new Error(why + ", and no WebGL 2");
        glPictures = self.hzScene3dGl(gl, glsl, store);
        ready(2);
      }).catch((e) => fail(String(e && e.message || e)));
    };
    if (options.webgl) { webgl("webgl3d=1"); return; }
    // (the visionOS app draws the 3D itself: the frames still come - kept as for a headset - but nothing is drawn here)
    if (options.noGpu) { device = null; noGpu = true; ready(3); return; }
    if (!navigator.gpu || options.noWebGpu) { fail(navigator.gpu ? "webgpu=0" : "this browser has no WebGPU", true); return; }
    wgsl = m.wgsl;
    start();
  }

  /** WebGPU's device asked for; begun (or null) is called before the worker hears that it draws */
  function start(begun) {
    let settled = false;
    const late = setTimeout(() => { if (!settled) { settled = true; fail("WebGPU did not start in " + START_WAIT_MS / 1000 + " s"); } }, START_WAIT_MS);
    navigator.gpu.requestAdapter({ powerPreference: "high-performance" })
      .then((a) => { if (!a) throw new Error("no graphics adapter"); return a.requestDevice(); })
      .then((d) => {
        if (settled) { d.destroy(); return; } // (too late: the scenes are drawn in Java by now)
        settled = true; clearTimeout(late);
        device = d; queue = d.queue;
        // (this page never destroys its device: a loss of any reason - Safari's graphics process restarting - is a failure)
        d.lost.then((info) => { if (device === d) lost("the graphics card was lost: " + (info.message || info.reason)); });
        d.onuncapturederror = (e) => console.warn("3D (WebGPU): " + e.error.message);
        setUp(wgsl);
        if (begun) begun();
        ready(1);
      })
      .catch((e) => { settled = true; clearTimeout(late); fail(String(e && e.message || e)); });
  }

  /** Drawing here can start (1 WebGPU, 2 WebGL): the worker draws the card again, so a still scene it drew meanwhile in Java
   *  is sent here too (else it would stay the Java picture, and a headset would have no frame of it) */
  function ready(backend) {
    Atomics.store(state, 2, backend); Atomics.store(state, 0, 1); Atomics.add(state, 1, 1); wake();
  }

  /** scene3d-gl.js, loaded the first time WebGL draws */
  let glLoading = null;
  function loadGl() {
    if (self.hzScene3dGl) return Promise.resolve();
    if (!glLoading) glLoading = new Promise((resolve, reject) => {
      const s = document.createElement("script");
      s.src = "scene3d-gl.js";
      s.onload = resolve;
      s.onerror = () => reject(new Error("scene3d-gl.js is missing"));
      document.head.appendChild(s);
    });
    return glLoading;
  }

  function setUp(wgsl) {
    shader = device.createShaderModule({ code: wgsl, label: "HyperZebra shading 1" });
    bglFrame = device.createBindGroupLayout({ entries: [{ binding: 0, visibility: VIS, buffer: { type: "uniform", minBindingSize: FRAME_BYTES } },
      { binding: 1, visibility: VIS, texture: { sampleType: "depth" } }, { binding: 2, visibility: VIS, sampler: { type: "comparison" } }] });
    bglShadowFrame = device.createBindGroupLayout({ entries: [{ binding: 0, visibility: VIS, buffer: { type: "uniform", minBindingSize: FRAME_BYTES } }] });
    bglDraw = device.createBindGroupLayout({ entries: [{ binding: 0, visibility: VIS, buffer: { type: "uniform", hasDynamicOffset: true, minBindingSize: DRAW_BYTES } }] });
    const tex = [];
    for (let i = 0; i < 5; i++) tex.push({ binding: i, visibility: VIS, texture: { sampleType: "float" } });
    for (let i = 0; i < 5; i++) tex.push({ binding: i + 5, visibility: VIS, sampler: { type: "filtering" } });
    bglTex = device.createBindGroupLayout({ entries: tex });
    layout = device.createPipelineLayout({ bindGroupLayouts: [bglFrame, bglDraw, bglTex] });
    frameBuf = device.createBuffer({ size: FRAME_BYTES, usage: GPUBufferUsage.UNIFORM | GPUBufferUsage.COPY_DST });
    shadowLayout = device.createPipelineLayout({ bindGroupLayouts: [bglShadowFrame, bglDraw] });
    shadowFrameBG = device.createBindGroup({ layout: bglShadowFrame, entries: [{ binding: 0, resource: { buffer: frameBuf, size: FRAME_BYTES } }] });
    shadowSampler = device.createSampler({ compare: "less-equal", magFilter: "nearest", minFilter: "nearest", addressModeU: "clamp-to-edge", addressModeV: "clamp-to-edge" });
    ensureShadow(1);
    white = makeTexture(1, 1, new Int32Array([-1]), true, true);
    flatNormal = makeTexture(1, 1, new Int32Array([0xff8080ff | 0]), true, true);
  }

  /** The shadow map at that size (1: none needed) and the frame bind group that samples it */
  function ensureShadow(size) {
    if (shadowTex && shadowSize === size) return;
    if (shadowTex) shadowTex.destroy();
    shadowSize = size;
    shadowTex = device.createTexture({ size: [size, size], format: "depth32float", usage: GPUTextureUsage.RENDER_ATTACHMENT | GPUTextureUsage.TEXTURE_BINDING });
    frameBG = device.createBindGroup({ layout: bglFrame, entries: [{ binding: 0, resource: { buffer: frameBuf, size: FRAME_BYTES } },
      { binding: 1, resource: shadowTex.createView() }, { binding: 2, resource: shadowSampler }] });
  }
  function shadowPipeline() {
    if (!shadowPipe) shadowPipe = device.createRenderPipeline({
      layout: shadowLayout,
      vertex: { module: shader, entryPoint: "vsShadow", buffers: [{ arrayStride: 48, attributes: [{ shaderLocation: 0, offset: 0, format: "float32x3" }] }] },
      primitive: { topology: "triangle-list", cullMode: "none" },
      depthStencil: { format: "depth32float", depthWriteEnabled: true, depthCompare: "less" }
    });
    return shadowPipe;
  }

  /** blend: see-through (Shading3D.blended): 1 src-alpha blending, 2 added (Shading3D.added: a shader's lighting add, the
   *  colour times its alpha added), depth tested but not written; 0 opaque */
  function pipeline(cull, cw, blend, samples) {
    const key = (cull ? 1 : 0) | (cw ? 2 : 0) | blend << 2 | samples << 4;
    let p = pipelines.get(key);
    if (p) return p;
    p = device.createRenderPipeline({
      layout,
      vertex: { module: shader, entryPoint: "vs", buffers: [{ arrayStride: 48, attributes: [
        { shaderLocation: 0, offset: 0, format: "float32x3" }, { shaderLocation: 1, offset: 12, format: "float32x3" },
        { shaderLocation: 2, offset: 24, format: "float32x2" }, { shaderLocation: 3, offset: 32, format: "float32x4" }] }] },
      fragment: { module: shader, entryPoint: "fs", targets: [blend === 2 ? { format: "rgba8unorm", blend: {
        color: { operation: "add", srcFactor: "src-alpha", dstFactor: "one" },
        alpha: { operation: "add", srcFactor: "one", dstFactor: "one" } } } : blend ? { format: "rgba8unorm", blend: {
        color: { operation: "add", srcFactor: "src-alpha", dstFactor: "one-minus-src-alpha" },
        alpha: { operation: "add", srcFactor: "one", dstFactor: "one-minus-src-alpha" } } } : { format: "rgba8unorm" }] },
      primitive: { topology: "triangle-list", frontFace: cw ? "cw" : "ccw", cullMode: cull ? "back" : "none" },
      depthStencil: { format: "depth32float", depthWriteEnabled: !blend, depthCompare: "less" },
      multisample: { count: samples }
    });
    pipelines.set(key, p);
    return p;
  }

  /** The 3D particles' pipeline (PARTICLE-3D-SPEC-ja.md §6.2, as Wgpu3dRenderer.particlePipeline): vsParticle / fsParticle, six
   *  vertices an instance of Particles3D.FLOATS words; depth tested, not written, both sides; blended over, or added (add) */
  function particlePipeline(add, samples) {
    const key = 1 << 16 | (add ? 1 : 0) | samples << 1;
    let p = pipelines.get(key);
    if (p) return p;
    p = device.createRenderPipeline({
      layout,
      vertex: { module: shader, entryPoint: "vsParticle", buffers: [{ arrayStride: PARTICLE_WORDS * 4, stepMode: "instance", attributes: [
        { shaderLocation: 0, offset: 0, format: "float32x3" }, { shaderLocation: 1, offset: 12, format: "float32x3" },
        { shaderLocation: 2, offset: 24, format: "float32x2" }, { shaderLocation: 3, offset: 32, format: "uint32" },
        { shaderLocation: 4, offset: 36, format: "float32x3" }] }] },
      fragment: { module: shader, entryPoint: "fsParticle", targets: [{ format: "rgba8unorm", blend: add
        ? { color: { operation: "add", srcFactor: "src-alpha", dstFactor: "one" }, alpha: { operation: "add", srcFactor: "one", dstFactor: "one" } }
        : { color: { operation: "add", srcFactor: "src-alpha", dstFactor: "one-minus-src-alpha" },
            alpha: { operation: "add", srcFactor: "one", dstFactor: "one-minus-src-alpha" } } }] },
      primitive: { topology: "triangle-list", cullMode: "none" },
      depthStencil: { format: "depth32float", depthWriteEnabled: false, depthCompare: "less" },
      multisample: { count: samples }
    });
    pipelines.set(key, p);
    return p;
  }
  /** The frame's particle instances in the one buffer they share (grown as needed) */
  function particleBuffer(parts) {
    if (!partBuf || partBuf.size < parts.byteLength) {
      if (partBuf) partBuf.destroy();
      partBuf = device.createBuffer({ size: Math.max(1024 * PARTICLE_WORDS * 4, 2 ** Math.ceil(Math.log2(parts.byteLength))), usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST });
    }
    queue.writeBuffer(partBuf, 0, parts);
    return partBuf;
  }

  /** ARGB ints (Java's) → RGBA bytes */
  function rgba(argb) {
    const out = new Uint8Array(argb.length * 4);
    for (let i = 0; i < argb.length; i++) {
      const c = argb[i];
      out[i * 4] = (c >>> 16) & 255; out[i * 4 + 1] = (c >>> 8) & 255; out[i * 4 + 2] = c & 255; out[i * 4 + 3] = c >>> 24;
    }
    return out;
  }

  function makeTexture(w, h, argb, smooth, repeat) {
    // (a video's, argb null: the page's video copied in - copyExternalImageToTexture wants it a render attachment too)
    const usage = GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST | (argb ? 0 : GPUTextureUsage.RENDER_ATTACHMENT);
    const texture = device.createTexture({ size: [w, h], format: "rgba8unorm", usage });
    if (argb) queue.writeTexture({ texture }, rgba(argb), { bytesPerRow: w * 4 }, { width: w, height: h });
    const mode = repeat ? "repeat" : "clamp-to-edge", filter = smooth ? "linear" : "nearest";
    const sampler = device.createSampler({ addressModeU: mode, addressModeV: mode, magFilter: filter, minFilter: filter });
    return { texture, view: texture.createView(), sampler };
  }

  function dropMesh(id) {
    const m = meshes.get(id);
    if (m) { m.vb.destroy(); m.ib.destroy(); meshes.delete(id); }
  }
  /** The videos' new pictures into their textures (before a frame is drawn): the clip's picture count tells a new one */
  function updateVideos() {
    for (const [id, v] of videoTex) {
      const t = textures.get(id), c = store.videoOf(v.clip);
      if (!t || !c || c.closed || !c.video || c.video.readyState < 2 || c.frames === v.frames) continue;
      const video = c.video, x = v.half === 2 ? Math.max(0, video.videoWidth - v.w) : 0;
      try {
        if (!v.canvas) queue.copyExternalImageToTexture({ source: video, origin: [x, 0] }, { texture: t.texture }, [v.w, v.h]);
      } catch (e) { v.canvas = new OffscreenCanvas(v.w, v.h); } // (no part of a video copied here: through a canvas from now on)
      try {
        if (v.canvas) {
          v.canvas.getContext("2d").drawImage(video, x, 0, v.w, v.h, 0, 0, v.w, v.h);
          queue.copyExternalImageToTexture({ source: v.canvas }, { texture: t.texture }, [v.w, v.h]);
        }
        v.frames = c.frames;
      } catch (e) { console.warn("3D: a video's picture not taken: " + e); v.frames = c.frames; }
    }
  }

  function dropTexture(id) {
    const t = textures.get(id);
    if (t) { t.texture.destroy(); textures.delete(id); }
    for (const k of [...groups.keys()]) if (k.split(",").includes(String(id))) groups.delete(k);
  }

  function textureGroup(ids) {
    const key = ids.join(",");
    let g = groups.get(key);
    if (g) return g;
    const entries = [];
    for (let i = 0; i < 5; i++) {
      const t = ids[i] > 0 ? textures.get(ids[i]) : null;
      const use = t || (i === 2 ? flatNormal : white);
      entries.push({ binding: i, resource: use.view });
      entries.push({ binding: i + 5, resource: use.sampler });
    }
    g = device.createBindGroup({ layout: bglTex, entries });
    groups.set(key, g);
    return g;
  }

  /** The scene's colour, depth and read-back buffers for its size, and where its pictures go (result) */
  function target(key, w, h, samples, result) {
    let t = targets.get(key);
    if (t && t.w === w && t.h === h && t.samples === samples && t.result === result) return t;
    if (t) { t.color.destroy(); if (t.ms) t.ms.destroy(); t.depth.destroy(); if (!t.mapping) t.read.destroy(); }
    const row = (w * 4 + 255) & ~255;
    t = { w, h, samples, row, result, mapping: false,
      color: device.createTexture({ size: [w, h], format: "rgba8unorm", usage: GPUTextureUsage.RENDER_ATTACHMENT | GPUTextureUsage.COPY_SRC }),
      ms: samples > 1 ? device.createTexture({ size: [w, h], format: "rgba8unorm", sampleCount: samples, usage: GPUTextureUsage.RENDER_ATTACHMENT }) : null,
      depth: device.createTexture({ size: [w, h], format: "depth32float", sampleCount: samples, usage: GPUTextureUsage.RENDER_ATTACHMENT }),
      read: device.createBuffer({ size: row * h, usage: GPUBufferUsage.COPY_DST | GPUBufferUsage.MAP_READ }) };
    targets.set(key, t);
    return t;
  }

  /** A frame: background, the frame uniform, per draw 12 ints (mesh, first index, count, cull, clockwise, five textures, caster, see-through; the see-through last, farthest first) and its uniform (128 floats) */
  function frame(m) {
    const { key, w, h, samples } = m;
    m.at = performance.now(); // (a headset moves the particles on from here: scene3d-gl.js)
    latest.set(key, m);
    if (m.compose) return; // (kept for the card frame that composes it: compose)
    const head = new Int32Array(m.result, 0, 4);
    // while a VR session shows the scene nobody sees the card: its picture is not drawn (the headset gets the time). The
    // Apple app showing it still has the card in view: a picture asked for (a visual effect's next card) is drawn
    if (xrShowing && !appShowing) { drawn.skipped++; Atomics.store(head, 3, 0); return; }
    if (glPictures) {
      try {
        glPictures.pictureOf(m, w, h, samples, new Int32Array(m.result, 16, w * h));
        drawn.webgl++;
        head[1] = w; head[2] = h;
        Atomics.add(head, 0, 1);
      } catch (e) { console.warn("3D (WebGL): " + e); }
      Atomics.store(head, 3, 0);
      Atomics.add(state, 1, 1);
      wake();
      return;
    }
    if (!device) { Atomics.store(head, 3, 0); return; }
    let t;
    try {
      t = target(key, w, h, samples, m.result);
      const enc = encode(m, t);
      enc.copyTextureToBuffer({ texture: t.color }, { buffer: t.read, bytesPerRow: t.row, rowsPerImage: h }, { width: w, height: h });
      queue.submit([enc.finish()]);
    } catch (e) { // (no picture comes: the worker draws it in Java, and every one after it)
      fail("a 3D picture could not be drawn: " + (e && e.message || e));
      Atomics.store(head, 3, 0);
      return;
    }
    drawn.webgpu++;
    t.mapping = true;
    const read = t.read;
    read.mapAsync(GPUMapMode.READ).then(() => {
      const bytes = new Uint8Array(read.getMappedRange());
      const px = new Int32Array(m.result, 16, w * h);
      for (let y = 0; y < h; y++) {
        let o = y * t.row;
        for (let x = 0; x < w; x++, o += 4) px[y * w + x] = (bytes[o + 3] << 24) | (bytes[o] << 16) | (bytes[o + 1] << 8) | bytes[o + 2];
      }
      read.unmap();
      head[1] = w; head[2] = h;
      Atomics.add(head, 0, 1);
    }).catch((e) => console.warn("3D (WebGPU): a picture did not come back: " + e))
      .finally(() => {
        t.mapping = false;
        if (targets.get(key) !== t) read.destroy();
        Atomics.store(head, 3, 0);
        Atomics.add(state, 1, 1);
        wake();
      });
  }

  /** A frame's drawing into a target's colour (t.color, multisampled through t.ms) and depth: the shadow map, then the scene.
   *  The frame's uniforms are written now, so the encoder is submitted before another frame is encoded */
  function encode(m, t) {
    if (videoTex.size) updateVideos();
    const { samples, bg, frameU, draws, drawU } = m;
    const shadowCount = frameU[SHADOW_PARAMS] | 0, shadows = shadowCount > 0;
    // (Shading3D.atlasTiles / tileSize: the shadow views as tiles of one atlas)
    const tiles = shadows ? frameU[SHADOW_PARAMS + 4] | 0 : 1, SHADOW_SIZE = shadows ? Math.round(1 / frameU[SHADOW_PARAMS + 1]) : 1;
    ensureShadow(shadows ? SHADOW_SIZE * tiles : 1);
    queue.writeBuffer(frameBuf, 0, frameU);
    const count = draws.length / DRAW_INTS, uniforms = drawU.length / (STRIDE / 4); // (the particles' uniforms after the draws')
    if (!drawBuf || drawCap < uniforms) {
      if (drawBuf) drawBuf.destroy();
      drawCap = Math.max(64, uniforms * 2);
      drawBuf = device.createBuffer({ size: drawCap * STRIDE, usage: GPUBufferUsage.UNIFORM | GPUBufferUsage.COPY_DST });
      drawBG = device.createBindGroup({ layout: bglDraw, entries: [{ binding: 0, resource: { buffer: drawBuf, size: DRAW_BYTES } }] });
    }
    if (uniforms) queue.writeBuffer(drawBuf, 0, drawU);
    const enc = device.createCommandEncoder();
    if (shadows) { // the shadow map first: the casters' depths from the light
      const sp = enc.beginRenderPass({ colorAttachments: [], depthStencilAttachment: { view: shadowTex.createView(), depthLoadOp: "clear", depthStoreOp: "store", depthClearValue: 1 } });
      sp.setPipeline(shadowPipeline());
      sp.setBindGroup(0, shadowFrameBG);
      for (let s = 0; s < shadowCount; s++) { // shadow s into its tile, drawn as the instance s (vsShadow takes its matrix by that)
        sp.setViewport((s % tiles) * SHADOW_SIZE, Math.floor(s / tiles) * SHADOW_SIZE, SHADOW_SIZE, SHADOW_SIZE, 0, 1);
        let lastShadowMesh = -1;
        for (let i = 0; i < count; i++) {
          const d = i * DRAW_INTS, mesh = meshes.get(draws[d]);
          if (!mesh || draws[d + 10] === 0) continue;
          sp.setBindGroup(1, drawBG, [i * STRIDE]);
          if (draws[d] !== lastShadowMesh) { sp.setVertexBuffer(0, mesh.vb); sp.setIndexBuffer(mesh.ib, "uint32"); lastShadowMesh = draws[d]; }
          sp.drawIndexed(draws[d + 2], 1, draws[d + 1], 0, s);
        }
      }
      sp.end();
    }
    const pass = enc.beginRenderPass({
      colorAttachments: [{ view: (t.ms || t.color).createView(), resolveTarget: t.ms ? t.color.createView() : undefined,
        loadOp: "clear", storeOp: t.ms ? "discard" : "store", clearValue: { r: bg[0], g: bg[1], b: bg[2], a: bg[3] } }],
      depthStencilAttachment: { view: t.depth.createView(), depthLoadOp: "clear", depthStoreOp: "discard", depthClearValue: 1 }
    });
    pass.setBindGroup(0, frameBG);
    let lastPipe = null, lastMesh = -1, lastTex = null;
    // the particles (WebScene3d.particles): per emitter first, count, added, the draw it goes before (-1: after all, added),
    // its picture (a texture), its uniform's place
    const PD = 6, pd = m.partDraws && m.parts && m.parts.length ? m.partDraws : null;
    const pbuf = pd ? particleBuffer(m.parts) : null;
    let nextP = 0;
    const drawSet = (o) => {
      pass.setBindGroup(1, drawBG, [pd[o + 5] * STRIDE]);
      pass.setBindGroup(2, textureGroup([pd[o + 4], 0, 0, 0, 0]));
      pass.draw(6, pd[o + 1], 0, pd[o]);
    };
    const particlesUpTo = (before) => { // the normal ones that go before draw `before` (count: after every draw)
      if (!pd || nextP * PD >= pd.length || pd[nextP * PD + 2] !== 0 || pd[nextP * PD + 3] > before) return;
      pass.setVertexBuffer(0, pbuf);
      pass.setPipeline(particlePipeline(false, samples));
      for (; nextP * PD < pd.length && pd[nextP * PD + 2] === 0 && pd[nextP * PD + 3] <= before; nextP++) drawSet(nextP * PD);
      lastPipe = null; lastTex = null; lastMesh = -1;
    };
    for (let i = 0; i < count; i++) {
      const d = i * DRAW_INTS, mesh = meshes.get(draws[d]);
      particlesUpTo(i);
      if (!mesh) continue;
      const p = pipeline(draws[d + 3] !== 0, draws[d + 4] !== 0, draws[d + 11], samples);
      if (p !== lastPipe) { pass.setPipeline(p); lastPipe = p; }
      pass.setBindGroup(1, drawBG, [i * STRIDE]);
      const g = textureGroup([draws[d + 5], draws[d + 6], draws[d + 7], draws[d + 8], draws[d + 9]]);
      if (g !== lastTex) { pass.setBindGroup(2, g); lastTex = g; }
      if (draws[d] !== lastMesh) { pass.setVertexBuffer(0, mesh.vb); pass.setIndexBuffer(mesh.ib, "uint32"); lastMesh = draws[d]; }
      pass.drawIndexed(draws[d + 2], 1, draws[d + 1], 0, 0);
    }
    particlesUpTo(count);
    if (pd && nextP * PD < pd.length) { // the added ones last
      pass.setVertexBuffer(0, pbuf);
      pass.setPipeline(particlePipeline(true, samples));
      for (; nextP * PD < pd.length; nextP++) drawSet(nextP * PD);
    }
    pass.end();
    return enc;
  }

  // ---------------------------------------------------------------- the card's 3D composed on the page (3D-BASIC-SPEC-ja.md §9)
  // The card frame comes as two layers (the card's canvas under the 3D, player.js's layer over it) and the 3D views to draw
  // between them (WebScene3d.post: key, x, y, width, height in canvas pixels). Each view's last frame is drawn into a picture of
  // its own (as frame draws it, without reading it back), then the pictures one over the other at their places on the canvas
  // between the layers: straight alpha as the card's pictures have, so a transparent sky shows the layer under it.
  const composeTargets = new Map();
  let canvasCtx = null, canvasFormat = null, blitPipe = null, blitLayout = null, blitSampler = null;
  const BLIT = `
    struct R { r: vec4f };
    @group(0) @binding(0) var<uniform> U: R;
    @group(0) @binding(1) var tex: texture_2d<f32>;
    @group(0) @binding(2) var smp: sampler;
    struct O { @builtin(position) p: vec4f, @location(0) uv: vec2f };
    @vertex fn vs(@builtin(vertex_index) i: u32) -> O {
      var c = array<vec2f, 6>(vec2f(0.0, 0.0), vec2f(1.0, 0.0), vec2f(0.0, 1.0), vec2f(0.0, 1.0), vec2f(1.0, 0.0), vec2f(1.0, 1.0));
      let k = c[i];
      var o: O;
      o.p = vec4f(mix(U.r.x, U.r.z, k.x), mix(U.r.y, U.r.w, k.y), 0.0, 1.0);
      o.uv = k;
      return o;
    }
    @fragment fn fs(i: O) -> @location(0) vec4f { let c = textureSample(tex, smp, i.uv); return vec4f(c.rgb * c.a, c.a); }`;
  function blitPipeline(format) {
    if (blitPipe && canvasFormat === format) return blitPipe;
    const module = device.createShaderModule({ code: BLIT, label: "HyperZebra 3D over the card" });
    blitLayout = device.createBindGroupLayout({ entries: [{ binding: 0, visibility: VIS, buffer: { type: "uniform" } },
      { binding: 1, visibility: VIS, texture: { sampleType: "float" } }, { binding: 2, visibility: VIS, sampler: { type: "filtering" } }] });
    blitSampler = device.createSampler({ magFilter: "linear", minFilter: "linear" }); // (a picture drawn larger than its place: as the card smooths it)
    blitPipe = device.createRenderPipeline({
      layout: device.createPipelineLayout({ bindGroupLayouts: [blitLayout] }),
      vertex: { module, entryPoint: "vs" },
      fragment: { module, entryPoint: "fs", targets: [{ format, blend: {
        color: { operation: "add", srcFactor: "one", dstFactor: "one-minus-src-alpha" },
        alpha: { operation: "add", srcFactor: "one", dstFactor: "one-minus-src-alpha" } } }] },
      primitive: { topology: "triangle-list" }
    });
    canvasFormat = format;
    for (const t of composeTargets.values()) t.group = null;
    return blitPipe;
  }
  /** A view's own picture (its colour, multisampled colour, depth) and what places it on the canvas */
  function composeTarget(key, w, h, samples) {
    let t = composeTargets.get(key);
    if (t && t.w === w && t.h === h && t.samples === samples) return t;
    if (t) { t.color.destroy(); if (t.ms) t.ms.destroy(); t.depth.destroy(); t.rect.destroy(); }
    t = { w, h, samples, group: null,
      color: device.createTexture({ size: [w, h], format: "rgba8unorm", usage: GPUTextureUsage.RENDER_ATTACHMENT | GPUTextureUsage.TEXTURE_BINDING }),
      ms: samples > 1 ? device.createTexture({ size: [w, h], format: "rgba8unorm", sampleCount: samples, usage: GPUTextureUsage.RENDER_ATTACHMENT }) : null,
      depth: device.createTexture({ size: [w, h], format: "depth32float", sampleCount: samples, usage: GPUTextureUsage.RENDER_ATTACHMENT }),
      rect: device.createBuffer({ size: 16, usage: GPUBufferUsage.UNIFORM | GPUBufferUsage.COPY_DST }) };
    composeTargets.set(key, t);
    return t;
  }
  /** The views (key, x, y, w, h …) drawn on canvas (cw x ch pixels: the card's canvas), but the one keyed cut (the Apple app
   *  shows that one itself, in its portal: its place left clear); false when nothing can draw here */
  function compose(views, canvas, cw, ch, cut) {
    if (!device || (xrShowing && !cut)) return false;
    // (the worker left the card's 3D to this page: when it cannot be drawn here the card showed white where the 3D was, and
    // stayed so - Safari with its graphics process in trouble, 2026-12-13 - so WebGPU is given up and Java draws it)
    if (stalled()) { fail("the graphics card did not answer for " + HANG_MS / 1000 + " s"); return false; }
    const d = device, scopes = watch(d);
    try {
      composeViews(views, canvas, cw, ch, cut);
    } catch (e) {
      fail("the card's 3D could not be drawn: " + (e && e.message || e));
      return false;
    } finally {
      checked(d, scopes);
    }
    return true;
  }

  /** WebGPU's errors do not throw: each composed frame is watched (error scopes), and the 3D given up after errors in
   *  FAILED_FRAMES frames in a row (one bad frame is let pass: a texture being made again). A graphics card that stopped
   *  answering draws nothing and says nothing: frames submitted but not done for HANG_MS while the page is seen give it up too */
  const FAILED_FRAMES = 3, HANG_MS = 5000, SCOPES = ["internal", "out-of-memory", "validation"];
  let badFrames = 0, workSince = 0;
  function watch(d) {
    let n = 0;
    for (const f of SCOPES) { try { d.pushErrorScope(f); n++; } catch (e) {} } // (a browser without one of them: the others)
    return n;
  }
  function checked(d, scopes) {
    const pops = [];
    for (let i = 0; i < scopes; i++) pops.push(d.popErrorScope().catch(() => null));
    Promise.all(pops).then((errors) => {
      if (device !== d) return;
      const e = errors.find((x) => x);
      if (!e) { badFrames = 0; return; }
      if (++badFrames === 1) console.warn("3D (WebGPU): " + e.message);
      if (badFrames >= FAILED_FRAMES) fail("WebGPU could not draw the card's 3D: " + e.message);
    });
    if (!workSince) {
      workSince = performance.now();
      d.queue.onSubmittedWorkDone().then(() => { if (device === d) workSince = 0; }, () => {});
    }
  }
  function stalled() {
    if (!workSince) return false;
    if (document.visibilityState !== "visible") { workSince = performance.now(); return false; } // (a hidden page's time not counted)
    return performance.now() - workSince > HANG_MS;
  }

  function composeViews(views, canvas, cw, ch, cut) {
    if (canvas.width !== cw || canvas.height !== ch) { canvas.width = cw; canvas.height = ch; }
    const format = navigator.gpu.getPreferredCanvasFormat();
    if (!canvasCtx || canvasCtx.canvas !== canvas || canvasCtx.hzFormat !== format) {
      const c = canvas.getContext("webgpu");
      if (!c) throw new Error("no WebGPU canvas");
      c.configure({ device, format, alphaMode: "premultiplied" });
      c.hzFormat = format;
      canvasCtx = c;
    }
    const pipe = blitPipeline(format), placed = [];
    for (let i = 0; i + 4 < views.length; i += 5) {
      const key = views[i], x = views[i + 1], y = views[i + 2], w = views[i + 3], h = views[i + 4], m = latest.get(key);
      if (!m || w <= 0 || h <= 0 || key === cut) continue;
      const t = composeTarget(key, m.w, m.h, m.samples); // (the picture's own size: WebScene3d.post's, put into w x h)
      // (each view submitted on its own: the frame's uniforms are one buffer)
      queue.submit([encode(m, t).finish()]);
      drawn.composed++;
      queue.writeBuffer(t.rect, 0, new Float32Array([x / cw * 2 - 1, 1 - y / ch * 2, (x + w) / cw * 2 - 1, 1 - (y + h) / ch * 2]));
      if (!t.group) t.group = device.createBindGroup({ layout: blitLayout, entries: [{ binding: 0, resource: { buffer: t.rect } },
        { binding: 1, resource: t.color.createView() }, { binding: 2, resource: blitSampler }] });
      placed.push(t);
    }
    const enc = device.createCommandEncoder();
    const pass = enc.beginRenderPass({ colorAttachments: [{ view: canvasCtx.getCurrentTexture().createView(), loadOp: "clear", storeOp: "store",
      clearValue: { r: 0, g: 0, b: 0, a: 0 } }] });
    pass.setPipeline(pipe);
    for (const t of placed) { pass.setBindGroup(0, t.group); pass.draw(6); }
    pass.end();
    queue.submit([enc.finish()]);
    return true;
  }

  /** What the worker sent */
  function message(m) {
    switch (m.op) {
      case "init": init(m); break;
      case "mesh":
        if (keeping()) store.meshes.set(m.id, { v: m.vertices, i: m.indices, ver: ++version, indexVer: version });
        if (!device) return;
        dropMesh(m.id);
        {
          const vb = device.createBuffer({ size: Math.max(16, m.vertices.byteLength), usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST });
          queue.writeBuffer(vb, 0, m.vertices);
          const ib = device.createBuffer({ size: Math.max(16, m.indices.byteLength), usage: GPUBufferUsage.INDEX | GPUBufferUsage.COPY_DST });
          if (m.indices.length) queue.writeBuffer(ib, 0, m.indices);
          meshes.set(m.id, { vb, ib });
        }
        break;
      case "meshVertices": { // a mesh moved (an animation's pose): the same size, written over
        const kept = store.meshes.get(m.id);
        if (kept) { kept.v = m.vertices; kept.ver = ++version; }
        const mesh = device && meshes.get(m.id);
        // (a VR session showing: nothing is drawn here meanwhile, and a wood full of people is hundreds of megabytes a second:
        // written when it is over, as the meshes are then)
        if (mesh && kept && xrShowing && !appShowing) moved.add(m.id);
        else if (mesh) queue.writeBuffer(mesh.vb, 0, m.vertices);
        break;
      }
      case "dropMesh": store.meshes.delete(m.id); moved.delete(m.id); if (device) dropMesh(m.id); break;
      case "texture":
        videoTex.delete(m.id);
        if (keeping()) store.textures.set(m.id, { w: m.w, h: m.h, argb: m.argb, smooth: m.smooth, repeat: m.repeat, ver: ++version });
        if (device) { dropTexture(m.id); textures.set(m.id, makeTexture(m.w, m.h, m.argb, m.smooth, m.repeat)); }
        break;
      case "videoTexture": // (a 3D board's video: filled from the page's video, updateVideos)
        if (keeping()) store.textures.set(m.id, { w: m.w, h: m.h, argb: null, video: { clip: m.clip, half: m.half }, smooth: m.smooth, repeat: m.repeat, ver: ++version });
        videoTex.set(m.id, { clip: m.clip, half: m.half, w: m.w, h: m.h, frames: -1, canvas: null });
        if (device) { dropTexture(m.id); textures.set(m.id, makeTexture(m.w, m.h, null, m.smooth, m.repeat)); }
        break;
      case "dropTexture": store.textures.delete(m.id); videoTex.delete(m.id); if (device) dropTexture(m.id); break;
      case "shaders": // (the shaders again with a scene's stack shaders in, before the frames that choose them; SHADER-SPEC-ja.md H2)
        wgsl = m.wgsl; glsl = m.glsl; store.glsl = m.glsl; store.glslVersion = (store.glslVersion || 0) + 1;
        if (device) {
          shader = device.createShaderModule({ code: m.wgsl, label: "HyperZebra shading 1" });
          pipelines.clear(); shadowPipe = null;
        }
        break;
      case "frame": frame(m); break;
      case "vr": vrKey = m.key; if (onVr) onVr(vrKey); break;
      case "drop": {
        latest.delete(m.key);
        const t = targets.get(m.key);
        if (t) { t.color.destroy(); if (t.ms) t.ms.destroy(); t.depth.destroy(); if (!t.mapping) t.read.destroy(); targets.delete(m.key); }
        const c = composeTargets.get(m.key);
        if (c) { c.color.destroy(); if (c.ms) c.ms.destroy(); c.depth.destroy(); c.rect.destroy(); composeTargets.delete(m.key); }
        break;
      }
    }
  }
  /** the store is kept where WebGL may draw: a headset could be used (or it is not known yet), or the check mode */
  function keeping() { return !options.noStore && (!!options.webgl || options.xr !== false); }

  /** For xr.js: what VR draws and how it says it is showing */
  const xr = {
    store, /** the GLSL (null before the worker's first 3D) */ glsl: () => glsl, loadGl, drawn,
    /** the frame of the scene VR shows (its key from the worker; until it says, the one scene there is), or null: none, a card
     *  without 3D (back on the title, the scene of the card before stayed all round it) */
    frame() {
      if (vrKey !== null) return vrKey && latest.get(vrKey) || null;
      return latest.size === 1 ? latest.values().next().value : null;
    },
    vrKey: () => vrKey || 0,
    /** a scene's last frame by its key (the card's other 3D views on the VR panel), or undefined */
    frameOf: (key) => latest.get(key),
    onVr(f) { onVr = f; },
    /** a VR session started (true) or ended: the worker is told (state[3]: 2), the card's pictures drawn again after. app:
     *  the Apple app shows it (native3d.js; state[3]: 3) - the card is still seen, and the pictures the worker asks for (a
     *  visual effect's, a frame the page cannot compose) are drawn: they were left out, and the card went white a moment
     *  coming from the title, 2026-12-06 */
    showing(on, app) {
      xrShowing = on;
      appShowing = on && !!app;
      // (started before any 3D came: this card has none. The first scene to come may be the next card's, drawn for the effect
      // that opens it: it stood round the title, its panel tilted to it, until the effect was over)
      if (on && !state) vrKey = 0;
      if (!on || app) {
        for (const id of moved) { const mesh = device && meshes.get(id), kept = store.meshes.get(id); if (mesh && kept) queue.writeBuffer(mesh.vb, 0, kept.v); }
        moved.clear();
      }
      // (after it the worker sends every scene again: their pictures were not drawn meanwhile; WebScene3d.newFrames)
      if (state) { Atomics.store(state, 3, on ? (appShowing ? 3 : 2) : 1); if (!on) Atomics.add(state, 1, 1); wake(); }
    },
    /** player.js found out whether a headset can be used here (false: what was kept for it is let go where WebGPU draws) */
    possible(yes) {
      options.xr = yes;
      if (state && !xrShowing) Atomics.store(state, 3, yes ? 1 : 0);
      if (yes && noGpu && state && Atomics.load(state, 0) === -1) ready(3); // (the frames come after all, kept for VR)
      if (!yes && !options.webgl) { store.meshes.clear(); store.textures.clear(); latest.clear(); }
    }
  };
  return { message, xr, compose };
};
