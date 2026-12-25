// The graphics card's side of Gpu3d.java (src/ppc/graphics3d): the classic player's 3D build (player-classic-3d.wasm,
// WebClassic3dMain) draws QuickDraw 3D, RAVE and OpenGL with it. The worker loads this file the first time the player asks
// for it (WebGpu3d: importScripts) and keeps one WebGL 2 context on an OffscreenCanvas of its own that is never shown:
// every draw context of the program is a framebuffer here (a target: colour RGBA8, depth and stencil DEPTH32F_STENCIL8),
// and the frames go back to the player as pixels (read), which puts them on the Mac's screen as the renderers always did.
//
// The player's stream (Gpu3d.java says what each op holds) is run by run(): the whole of it goes up once as the vertex
// buffer, each DRAW draws its run of vertices from it. The renderers do all the vertex work (transforms, lighting, clipping,
// RAVE's screen vertices); the shaders below do the per-pixel part as the Java rasterizers do (GlRenderer.fragment,
// RaveRenderer.shade): texture environments, RAVE's texture operations and fog, the alpha test, and the depth written as the
// renderers keep it (gl_FragDepth). Colours are kept as B, G, R, A: the bytes read back are Java's ARGB ints, and textures
// go up as the ARGB ints they are (the shaders swap them).
//
// Both eyes (VR-SPEC-ja.md §10: a classic program's 3D seen with depth in a headset): while the page shows a headset's two
// eyes (shared words STEREO, player.js), each target has a twin, the right eye's, and run() goes through the stream a second
// time into the twins with every vertex moved sideways by how far away it is (its 1/w: the renderers' own perspective, so the
// right eye's picture is the scene seen from a little to the right, not a guess from a flat picture). The left eye is the
// program's own frame. The frame a renderer hands over (a whole read: present) is kept with its twin (shown), and right()
// makes the right eye's screen: the page's frame with the 3D's places (placed: where the player saw the frames go on the
// screen, Stereo68k.java) taken from the twin where the screen still shows the left eye's pixel - a menu, a cursor, a score
// drawn over the 3D stay as they are, at the screen's depth.
self.hzGpu3d = function () {
  "use strict";
  const VERTEX = 18;
  let canvas = null, gl = null, gen = 0, why = "";
  let prog = null, uS = null, uView = null, depthProg = null, uDepthAt = null, vao = null, vbo = null, white = null;
  const targets = new Map(), textures = new Map();
  let cur = null;
  let fixedNow = null; // the FIXED block last applied (Int32Array of 24)
  let scratch = null;  // {fb, tex, w, h}: depth and frames read back through it
  let bytesProg = null, uBytes = null;
  let stereoProg = null, stereoU = null, uEye = null;
  /** the last UNIFORMS block (the second pass starts from the state the first started with) and what each unit samples */
  let uniformsNow = null;
  const texNow = [null, null];

  const VS = `#version 300 es
layout(location = 0) in vec4 aPos;
layout(location = 1) in vec4 aColor;
layout(location = 2) in vec3 aTc0;
layout(location = 3) in vec3 aTc1;
layout(location = 4) in vec4 aExtra;
uniform vec4 uView;
uniform vec4 uS[8];
// the right eye's pass (stereo): x on, y how far a thing far away moves (pixels, to the right), z the 1/w that stays where it
// is (the screen's depth), w the most a near thing moves the other way (pixels). 1/w 0 or exactly 1 is flat (orthographic
// GL - w is 1 -, glDrawPixels, points; RAVE's 2D): it stays at the screen's depth
uniform vec4 uEye;
out vec4 vColor; out vec3 vTc0; out vec3 vTc1; out vec4 vExtra; out vec2 vZW;
void main() {
  // window / RAVE pixel coordinates straight to the target's (no perspective here: the attributes are interpolated in
  // screen space, as the rasterizers do; the fragment shader divides what is perspective-correct)
  float x = aPos.x;
  // (x + k (1/w0 - 1/w) is exactly where the point is seen from k / f to the right; 1/w and the attributes over w stay linear
  // in the moved triangle, so its texturing is as right as the left eye's)
  if (uEye.x != 0.0 && aPos.w > 0.0 && aPos.w != 1.0) x += max(uEye.y * (1.0 - aPos.w / uEye.z), -uEye.w);
  gl_Position = vec4(x * uView.x - 1.0, (aPos.y + uS[6].w) * uView.y - 1.0, 0.0, 1.0);
  gl_PointSize = uS[7].x;
  vColor = aColor; vTc0 = aTc0; vTc1 = aTc1; vExtra = aExtra; vZW = aPos.zw;
}`;
  const FS = `#version 300 es
precision highp float; precision highp int;
uniform highp sampler2D uTex0, uTex1;
uniform vec4 uS[8];
in vec4 vColor; in vec3 vTc0; in vec3 vTc1; in vec4 vExtra; in vec2 vZW;
out vec4 outColor;
bool cmp(int f, float a, float r) {
  if (f == 1) return false; if (f == 2) return a < r; if (f == 3) return a == r; if (f == 4) return a <= r;
  if (f == 5) return a > r; if (f == 6) return a != r; if (f == 7) return a >= r; return true;
}
// OpenGL 1.2's texture environments by the texture's base format (GlRenderer.fragment)
vec4 env(int mode, int fmt, vec4 c, vec4 t, vec4 cc) {
  if (mode == 7681) { // REPLACE
    if (fmt == 6406) c.a = t.a; else if (fmt == 6409 || fmt == 6407) c.rgb = t.rgb; else c = t;
  } else if (mode == 8449) { // DECAL
    if (fmt == 6407) c.rgb = t.rgb; else if (fmt == 6408) c.rgb = mix(c.rgb, t.rgb, t.a);
  } else if (mode == 3042) { // BLEND
    if (fmt != 6406) c.rgb = c.rgb * (1.0 - t.rgb) + cc.rgb * t.rgb;
    if (fmt == 32841) c.a = c.a * (1.0 - t.a) + cc.a * t.a; else if (fmt == 6406 || fmt == 6410 || fmt == 6408) c.a *= t.a;
  } else if (mode == 260) { // ADD
    if (fmt != 6406) c.rgb = min(vec3(1.0), c.rgb + t.rgb);
    if (fmt == 32841) c.a = min(1.0, c.a + t.a); else if (fmt == 6406 || fmt == 6410 || fmt == 6408) c.a *= t.a;
  } else { // MODULATE
    if (fmt != 6406) c.rgb *= t.rgb;
    if (fmt != 6407 && fmt != 6409) c.a *= t.a;
  }
  return c;
}
void main() {
  int pipe = int(uS[0].x), flags = int(uS[0].y), afunc = int(uS[0].z);
  vec4 c; float depth;
  if (pipe == 0) { // OpenGL: colours, texture coordinates and fog came times 1/w
    float w = 1.0 / vZW.y;
    c = vColor * w;
    vec4 t0 = texture(uTex0, (flags & 16) != 0 ? vTc0.xy : vTc0.xy / vTc0.z).bgra;
    vec4 t1 = texture(uTex1, vTc1.xy / vTc1.z).bgra;
    if ((flags & 16) != 0) { // an image: glDrawPixels' texels, glBitmap's mask in the raster colour
      if ((flags & 32) != 0) { if (t0.a < 0.5) discard; } else c = t0;
    } else {
      if ((flags & 4) != 0) c = env(int(uS[1].x), int(uS[1].y), c, t0, uS[2]);
      if ((flags & 8) != 0) c = env(int(uS[1].z), int(uS[1].w), c, t1, uS[3]);
    }
    if ((flags & 2) != 0) { float f = vExtra.x * w; c.rgb = f * c.rgb + (1.0 - f) * uS[4].rgb; }
    if (afunc != 0 && !cmp(afunc, c.a, uS[6].x)) discard;
    depth = clamp(vZW.x, 0.0, 1.0);
  } else { // RAVE (RaveRenderer.shade): colours as they are, u/w v/w 1/w for textures
    vec4 col = vColor;
    float q = vZW.y;
    if ((flags & 16) != 0) { // a bitmap: its texels, or its mask in the vertex colour
      vec4 t = texture(uTex0, vTc0.xy).bgra;
      col = (flags & 32) != 0 ? vec4(col.rgb, t.a * col.a) : vec4(t.rgb, t.a * col.a);
    } else if ((flags & 128) != 0) {
      float tq = vTc0.z;
      vec2 uv = vec2(vTc0.x / tq, 1.0 - vTc0.y / tq); // (v runs up from the image's bottom row)
      // the mipmap level as the software engine chose it: by the texels a pixel covers (the area, not the longer side as the
      // card would), the level whose texels are no smaller than a pixel: (floor(log2 area) + 2) / 2, plus the bias
      vec2 st = uv * vec2(textureSize(uTex0, 0));
      vec2 sx = dFdx(st), sy = dFdy(st);
      float area = abs(sx.x * sy.y - sx.y * sy.x);
      float level = area > 0.0 ? max(0.0, floor((floor(log2(area)) + 2.0) * 0.5) + uS[6].y) : 0.0;
      vec4 t = textureLod(uTex0, uv, level).bgra;
      if ((flags & 512) != 0 && all(equal(floor(t.rgb * 255.0 + 0.5), floor(uS[7].yzw * 255.0 + 0.5)))) discard;
      int op = int(uS[1].x);
      float ta = t.a;
      if ((op & 4) != 0) { t.rgb = ta * t.rgb + (1.0 - ta) * col.rgb; ta = col.a; }
      else if ((op & 16) != 0) { t.rgb = (1.0 - t.rgb) * col.rgb + t.rgb * uS[2].rgb; ta *= col.a; }
      else ta *= col.a;
      if ((op & 1) != 0) t.rgb = min(t.rgb * vTc1, vec3(1.0));
      if ((op & 2) != 0) t.rgb += vExtra.xyz;
      col = vec4(t.rgb, ta);
    }
    float a = col.a;
    if (afunc == 0 && a <= 0.0) discard; // (fully transparent: nothing written, not even the depth)
    int fogMode = int(uS[0].w);
    if (fogMode != 0) {
      float f;
      if (fogMode == 1) { f = a; a = 1.0; }
      else {
        vec4 fp = uS[5];
        float d = q != 0.0 ? 1.0 / q : 0.0;
        if (fp.w > 0.0) d /= fp.w;
        if ((flags & 64) != 0 && fogMode != 2 && fp.y > fp.x) {
          float e = fp.z * clamp((d - fp.x) / (fp.y - fp.x), 0.0, 1.0);
          f = fogMode == 3 ? exp(-3.0 * e) : exp(-4.0 * e * e);
        } else f = fogMode == 2 ? (fp.y != fp.x ? (fp.y - d) / (fp.y - fp.x) : 1.0) : fogMode == 3 ? exp(-fp.z * d) : exp(-(fp.z * d) * (fp.z * d));
      }
      f = clamp(f, 0.0, 1.0);
      col.rgb = f * col.rgb + (1.0 - f) * uS[4].rgb;
    }
    if (afunc != 0 && !cmp(afunc, a, uS[6].x)) discard;
    c = vec4(clamp(col.rgb, 0.0, 1.0), clamp(a, 0.0, 1.0));
    // Z as it is (below the cleared 1), or 1/w scaled by 2^-20 (kQAPerspectiveZ_On: larger nearer, cleared to 0)
    depth = uS[6].z != 0.0 ? clamp(q * 9.5367431640625e-7, 0.0, 1.0) : clamp(vZW.x, 0.0, 0.99999994);
  }
  gl_FragDepth = depth;
  outColor = c.bgra;
}`;
  // the depth values of a rectangle as bytes (glReadPixels of GL_DEPTH_COMPONENT: WebGL reads no depth)
  // a frame as a Mac GWorld holds it (bytes pad/A, R, G, B per pixel, rows top first): the colour target drawn through this
  // into the scratch target, then read with the GWorld's row length - no conversion or flip left for the player to do
  const BFS = `#version 300 es
precision highp float; precision highp int;
uniform highp sampler2D uColor; uniform ivec4 uB; // height, flip, opaque
out vec4 o;
void main() {
  ivec2 p = ivec2(gl_FragCoord.xy);
  vec4 t = texelFetch(uColor, ivec2(p.x, uB.y != 0 ? uB.x - 1 - p.y : p.y), 0); // (kept as B G R A)
  o = vec4(uB.z != 0 ? 1.0 : t.a, t.b, t.g, t.r);
}`;
  const DVS = `#version 300 es
void main() { gl_Position = vec4(float((gl_VertexID & 1) * 4 - 1), float((gl_VertexID >> 1) * 4 - 1), 0.0, 1.0); }`;
  const DFS = `#version 300 es
precision highp float; precision highp int;
uniform highp sampler2D uDepth; uniform ivec2 uAt;
out vec4 o;
void main() {
  uint b = floatBitsToUint(texelFetch(uDepth, ivec2(gl_FragCoord.xy) + uAt, 0).r);
  o = vec4(float(b & 255u), float((b >> 8) & 255u), float((b >> 16) & 255u), float(b >> 24)) / 255.0;
}`;
  // the right eye's screen (right()): the page's frame as it is (SVS + SFS, uWhole 1), then over each place a renderer's frame
  // was shown, its twin's pixel where the screen still shows the frame's own (uWhole 0). Screen pixels from the top; the
  // canvas's drawing buffer is drawn upside down (WebGL's rows go up), so the bitmap made of it is the right way up
  const SVS = `#version 300 es
uniform vec4 uRect; uniform vec2 uSize; // the rectangle drawn, screen pixels (x0 y0 x1 y1), the screen's size
void main() {
  int k = gl_VertexID; vec2 c = vec2((k == 1 || k == 2 || k == 4) ? uRect.z : uRect.x, (k == 2 || k == 4 || k == 5) ? uRect.w : uRect.y);
  gl_Position = vec4(c.x / uSize.x * 2.0 - 1.0, 1.0 - c.y / uSize.y * 2.0, 0.0, 1.0);
}`;
  const SFS = `#version 300 es
precision highp float; precision highp int;
uniform highp sampler2D uScreen, uLeft, uRight;
uniform vec2 uSize; uniform vec4 uDst, uFrame; // where the frame went (screen pixels), the part of the frame that went there
uniform vec4 uInfo; // the frame's width, height, its rows bottom first (1), the colour difference still the same pixel
uniform int uWhole;
out vec4 o;
void main() {
  vec2 p = vec2(gl_FragCoord.x, uSize.y - gl_FragCoord.y);
  vec4 s = texelFetch(uScreen, ivec2(p), 0);
  if (uWhole != 0) { o = vec4(s.rgb, 1.0); return; }
  vec2 f = uFrame.xy + (p - uDst.xy) / (uDst.zw - uDst.xy) * (uFrame.zw - uFrame.xy);
  ivec2 at = ivec2(clamp(floor(f), vec2(0.0), uInfo.xy - 1.0));
  if (uInfo.z != 0.0) at.y = int(uInfo.y) - 1 - at.y;
  vec3 l = texelFetch(uLeft, at, 0).bgr, r = texelFetch(uRight, at, 0).bgr; // (kept as B G R A)
  if (any(greaterThan(abs(s.rgb - l), vec3(uInfo.w)))) discard; // (something else is on the screen there)
  o = vec4(r, 1.0);
}`;

  function shader(type, src) {
    const s = gl.createShader(type);
    gl.shaderSource(s, src); gl.compileShader(s);
    if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error("shader: " + gl.getShaderInfoLog(s));
    return s;
  }
  function program(vs, fs) {
    const p = gl.createProgram();
    gl.attachShader(p, shader(gl.VERTEX_SHADER, vs)); gl.attachShader(p, shader(gl.FRAGMENT_SHADER, fs));
    gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error("program: " + gl.getProgramInfoLog(p));
    return p;
  }
  /** The context and everything made once in it; false when this browser has no WebGL 2 */
  function init() {
    targets.clear(); textures.clear(); cur = null; fixedNow = null; scratch = null; uniformsNow = null; texNow[0] = texNow[1] = null; screenTex = null;
    canvas = new OffscreenCanvas(1, 1);
    gl = canvas.getContext("webgl2", { alpha: true, depth: false, stencil: false, antialias: false, premultipliedAlpha: false,
      preserveDrawingBuffer: false, powerPreference: "high-performance" });
    if (!gl) { why = "no WebGL 2 context"; return false; }
    prog = program(VS, FS);
    gl.useProgram(prog);
    uS = gl.getUniformLocation(prog, "uS"); uView = gl.getUniformLocation(prog, "uView"); uEye = gl.getUniformLocation(prog, "uEye");
    gl.uniform1i(gl.getUniformLocation(prog, "uTex0"), 0); gl.uniform1i(gl.getUniformLocation(prog, "uTex1"), 1);
    depthProg = program(DVS, DFS);
    bytesProg = program(DVS, BFS);
    uBytes = gl.getUniformLocation(bytesProg, "uB");
    gl.useProgram(bytesProg); gl.uniform1i(gl.getUniformLocation(bytesProg, "uColor"), 2);
    uDepthAt = gl.getUniformLocation(depthProg, "uAt");
    stereoProg = program(SVS, SFS);
    stereoU = {};
    for (const n of ["uRect", "uSize", "uDst", "uFrame", "uInfo", "uWhole"]) stereoU[n] = gl.getUniformLocation(stereoProg, n);
    gl.useProgram(stereoProg);
    gl.uniform1i(gl.getUniformLocation(stereoProg, "uScreen"), 3); gl.uniform1i(gl.getUniformLocation(stereoProg, "uLeft"), 4); gl.uniform1i(gl.getUniformLocation(stereoProg, "uRight"), 5);
    gl.useProgram(depthProg); gl.uniform1i(gl.getUniformLocation(depthProg, "uDepth"), 2);
    gl.useProgram(prog);
    vao = gl.createVertexArray(); gl.bindVertexArray(vao);
    vbo = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    const stride = VERTEX * 4;
    for (const [loc, size, at] of [[0, 4, 0], [1, 4, 16], [2, 3, 32], [3, 3, 44], [4, 4, 56]]) {
      gl.enableVertexAttribArray(loc); gl.vertexAttribPointer(loc, size, gl.FLOAT, false, stride, at);
    }
    gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1); gl.pixelStorei(gl.PACK_ALIGNMENT, 1);
    gl.disable(gl.DITHER);
    // (a texture unit with no texture samples white)
    white = gl.createTexture();
    gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, white);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([255, 255, 255, 255]));
    for (const u of [0, 1]) { gl.activeTexture(gl.TEXTURE0 + u); gl.bindTexture(gl.TEXTURE_2D, white); }
    return true;
  }
  /** The context lost (the browser threw it away: graphics memory, the page long hidden): made again; the player gives
   *  everything again when the generation changes (a lost context is never given back while this thread runs) */
  function alive() {
    if (gl && !gl.isContextLost()) return true;
    gen++;
    try { return init(); } catch (e) { why = String(e); return false; }
  }

  function applyFixed(f) {
    const fl = f[0];
    const on = (cap, b) => b ? gl.enable(cap) : gl.disable(cap);
    on(gl.DEPTH_TEST, fl & 1); gl.depthMask(!!(fl & 2)); gl.depthFunc(f[1]);
    on(gl.STENCIL_TEST, fl & 4);
    gl.stencilFunc(f[12], f[13], f[14]); gl.stencilMask(f[15]); gl.stencilOp(f[16], f[17], f[18]);
    on(gl.BLEND, fl & 8);
    gl.blendFuncSeparate(f[2], f[3], f[4], f[5]); gl.blendEquationSeparate(f[6], f[7]);
    const c = new Float32Array(f.buffer, f.byteOffset + 32, 4); gl.blendColor(c[0], c[1], c[2], c[3]);
    on(gl.SCISSOR_TEST, fl & 16); gl.scissor(f[19], f[20], f[21], f[22]);
    gl.colorMask(!!(fl & 32), !!(fl & 64), !!(fl & 128), !!(fl & 256));
  }
  /** Whatever this side changed for itself (clearing a new target, reading depth) put back as the stream left it */
  function restore() {
    if (fixedNow) applyFixed(fixedNow);
    gl.useProgram(prog); gl.bindVertexArray(vao);
    gl.bindFramebuffer(gl.FRAMEBUFFER, cur ? cur.fb : null);
    if (cur) gl.viewport(0, 0, cur.w, cur.h);
  }
  function plain() {
    gl.disable(gl.SCISSOR_TEST); gl.colorMask(true, true, true, true); gl.depthMask(true); gl.stencilMask(255);
    gl.disable(gl.BLEND); gl.disable(gl.DEPTH_TEST); gl.disable(gl.STENCIL_TEST);
  }
  function makeTarget(id, w, h, flags) {
    const t = buffers(id, w, h, flags);
    targets.set(id, t);
    return t;
  }
  /** A framebuffer of w x h (colour; depth and stencil with flags 1), as the Java buffers start: colour 0, depth 1, stencil 0 */
  function buffers(id, w, h, flags) {
    const t = { id, w, h, flags, fb: gl.createFramebuffer(), color: gl.createTexture(), depth: null };
    gl.activeTexture(gl.TEXTURE2);
    gl.bindTexture(gl.TEXTURE_2D, t.color);
    gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGBA8, w, h);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    if (flags & 1) {
      t.depth = gl.createTexture();
      gl.bindTexture(gl.TEXTURE_2D, t.depth);
      gl.texStorage2D(gl.TEXTURE_2D, 1, gl.DEPTH32F_STENCIL8, w, h);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, t.fb);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t.color, 0);
    if (t.depth) gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.DEPTH_STENCIL_ATTACHMENT, gl.TEXTURE_2D, t.depth, 0);
    // as the Java buffers start: colour 0, depth 1, stencil 0
    plain(); gl.viewport(0, 0, w, h);
    gl.clearColor(0, 0, 0, 0); gl.clearDepth(1); gl.clearStencil(0);
    gl.clear(gl.COLOR_BUFFER_BIT | (t.depth ? gl.DEPTH_BUFFER_BIT | gl.STENCIL_BUFFER_BIT : 0));
    return t;
  }
  function freeBuffers(t) { if (!t) return; gl.deleteFramebuffer(t.fb); gl.deleteTexture(t.color); if (t.depth) gl.deleteTexture(t.depth); }
  function dropTarget(id) {
    const t = targets.get(id); if (!t) return;
    freeBuffers(t); dropTwin(t);
    targets.delete(id); if (cur === t) cur = null;
  }
  function wrap(m) { return m === 0x2901 ? gl.REPEAT : m === 0x8370 ? gl.MIRRORED_REPEAT : gl.CLAMP_TO_EDGE; }
  function sampled(t, min, mag, ws, wt, max) {
    const p = t.p;
    if (p[0] === min && p[1] === mag && p[2] === ws && p[3] === wt && p[4] === max) return;
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, min); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, mag);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, wrap(ws)); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, wrap(wt));
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAX_LEVEL, Math.max(0, Math.min(max, t.levels - 1)));
    t.p = [min, mag, ws, wt, max];
  }

  /** Runs ops[0..n): the left eye's pass (into the targets; with st, counting each target's 1/w for the screen's depth), or
   *  the right eye's (eye: into their twins, the vertices moved) */
  function pass(o, n, f32, eye, st) {
    for (let i = 0; i < n;) {
      switch (o[i]) {
        case 1: { // TARGET id w h flags
          const id = o[i + 1], w = o[i + 2], h = o[i + 3], fl = o[i + 4];
          if (eye) {
            const t = targets.get(id);
            cur = t ? twinOf(t) : null;
            if (cur) { gl.bindFramebuffer(gl.FRAMEBUFFER, cur.fb); gl.viewport(0, 0, w, h); gl.uniform4f(uView, 2 / w, 2 / h, 0, 0); eyeFor(t, st); }
            i += 5; break;
          }
          let t = targets.get(id);
          if (t && (t.w !== w || t.h !== h || t.flags !== fl)) { dropTarget(id); t = null; }
          if (!t) { t = makeTarget(id, w, h, fl); if (fixedNow) applyFixed(fixedNow); }
          cur = t;
          gl.bindFramebuffer(gl.FRAMEBUFFER, t.fb); gl.viewport(0, 0, w, h);
          gl.uniform4f(uView, 2 / w, 2 / h, 0, 0);
          i += 5; break;
        }
        case 2: if (!eye) { dropTarget(o[i + 1]); if (!cur) gl.bindFramebuffer(gl.FRAMEBUFFER, null); } i += 2; break;
        case 3: fixedNow = o.slice(i + 1, i + 25); applyFixed(fixedNow); i += 25; break;
        case 4: uniformsNow = f32.slice(i + 1, i + 33); gl.uniform4fv(uS, uniformsNow); i += 33; break;
        case 5: { // TEX unit id min mag wrapS wrapT maxLevel
          const t = o[i + 2] ? textures.get(o[i + 2]) : null;
          gl.activeTexture(gl.TEXTURE0 + o[i + 1]);
          gl.bindTexture(gl.TEXTURE_2D, t ? t.tex : white);
          if (t) sampled(t, o[i + 3], o[i + 4], o[i + 5], o[i + 6], o[i + 7]);
          texNow[o[i + 1]] = o.slice(i + 2, i + 8);
          i += 8; break;
        }
        case 6: { // DRAW prim count first (its vertices follow, from vertex index first)
          const prim = o[i + 1], count = o[i + 2], first = o[i + 3];
          if (cur && count > 0) {
            gl.drawArrays(prim, first, count);
            if (st && !eye) count1w(cur, f32, first, count);
          }
          i = (first + count) * VERTEX; break;
        }
        case 7: { // CLEAR mask r g b a depth stencil
          const m = o[i + 1];
          gl.clearColor(f32[i + 2], f32[i + 3], f32[i + 4], f32[i + 5]); gl.clearDepth(f32[i + 6]); gl.clearStencil(o[i + 7]);
          if (cur) gl.clear((m & 1 ? gl.COLOR_BUFFER_BIT : 0) | (m & 2 && cur.depth ? gl.DEPTH_BUFFER_BIT : 0) | (m & 4 && cur.depth ? gl.STENCIL_BUFFER_BIT : 0));
          i += 8; break;
        }
        case 8: { // BLIT from x y w h mask (the right eye's: from the other target's twin, or the target itself if it has none)
          let from = targets.get(o[i + 1]);
          if (from && eye) from = from.twin || from;
          const x = o[i + 2], y = o[i + 3], w = o[i + 4], h = o[i + 5];
          if (from && cur && from !== cur) {
            let mask = o[i + 6] & 1 ? gl.COLOR_BUFFER_BIT : 0;
            if (o[i + 6] & 2 && from.depth && cur.depth) mask |= gl.DEPTH_BUFFER_BIT | gl.STENCIL_BUFFER_BIT;
            gl.bindFramebuffer(gl.READ_FRAMEBUFFER, from.fb); gl.bindFramebuffer(gl.DRAW_FRAMEBUFFER, cur.fb);
            if (mask) gl.blitFramebuffer(x, y, x + w, y + h, x, y, x + w, y + h, mask, gl.NEAREST);
            gl.bindFramebuffer(gl.FRAMEBUFFER, cur.fb);
          }
          i += 7; break;
        }
        default: throw new Error("gpu3d: op " + o[i] + " at " + i);
      }
    }
  }
  /** A texture unit sampling as a TEX op left it (null: nothing, the white texel) */
  function bindUnit(u, b) {
    const t = b && b[0] ? textures.get(b[0]) : null;
    gl.activeTexture(gl.TEXTURE0 + u);
    gl.bindTexture(gl.TEXTURE_2D, t ? t.tex : white);
    if (t) sampled(t, b[1], b[2], b[3], b[4], b[5]);
  }

  // ------------------------------------------------------------------ both eyes (VR)
  /** shared words of player.js's (RING + RING_SIZE * EVENT_WORDS + 46): on, then the strength, the screen's depth and the
   *  nearest, each x 10000 (StereoSettings: a share of the 3D's width; the share of the scene behind the screen) */
  const STEREO = 16 + 256 * 8 + 46;
  let forced; // (the checks' setting, stereoForTest: undefined = the page's words)
  function stereoNow() {
    if (forced !== undefined) return forced;
    const sh = self.hz && self.hz.shared;
    if (!sh || sh.length < STEREO + 4 || !Atomics.load(sh, STEREO)) return null;
    const v = (k) => Atomics.load(sh, STEREO + k) / 10000;
    return { strength: v(1), convergence: v(2), pop: v(3) };
  }
  /** Some target has a twin (they are let go when the page stops showing both eyes) */
  let twins = false;
  /** The right eye's buffers of t (made the first time, as t's are made) */
  function twinOf(t) {
    if (!t.twin) { t.twin = buffers(-t.id, t.w, t.h, t.flags); twins = true; restore(); }
    return t.twin;
  }
  function dropTwin(t) {
    freeBuffers(t.twin); t.twin = null;
    for (const k of ["shownLeft", "shownRight"]) if (t[k]) { gl.deleteFramebuffer(t[k].fb); gl.deleteTexture(t[k].tex); t[k] = null; }
  }
  function dropTwins() { for (const t of targets.values()) if (t.twin || t.shownLeft) dropTwin(t); twins = false; restore(); }
  /** The right eye's move for drawing into t's twin (uEye): nothing until t's 1/w has been counted once */
  function eyeFor(t, st) {
    if (!t || !t.w0 || !st) { gl.uniform4f(uEye, 0, 0, 0, 0); return; }
    gl.uniform4f(uEye, 1, st.strength * t.w, t.w0, st.pop * t.w);
  }
  /** 1/w of a draw's vertices into t's histogram (log2, half steps from 2^-32): the screen's depth is taken from it at each
   *  frame (shown) */
  const BINS = 128;
  function count1w(t, f32, first, count) {
    let h = t.hist;
    if (!h) h = t.hist = new Float64Array(BINS + 1);
    const step = count > 4096 ? Math.ceil(count / 4096) : 1; // (a big draw: a sample of it)
    for (let v = first, end = first + count; v < end; v += step) {
      const w = f32[v * VERTEX + 3];
      if (!(w > 0) || w === 1) continue;
      const b = Math.floor((Math.log2(w) + 32) * 2);
      h[b < 0 ? 0 : b >= BINS ? BINS - 1 : b] += step;
      h[BINS] += step;
    }
  }
  /** The frame t has drawn so far is the one shown (a whole read: the renderer hands it over): it and its twin kept for right(),
   *  and the screen's depth taken: the 1/w with that share of the counted vertices farther away (smoothed) */
  function shown(t, flip) {
    const st = stereoNow();
    if (!st || !t.twin) return;
    for (const [from, k] of [[t, "shownLeft"], [t.twin, "shownRight"]]) {
      let c = t[k];
      if (!c || c.w !== t.w || c.h !== t.h) {
        if (c) { gl.deleteFramebuffer(c.fb); gl.deleteTexture(c.tex); }
        c = t[k] = { w: t.w, h: t.h, fb: gl.createFramebuffer(), tex: gl.createTexture() };
        gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, c.tex);
        gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGBA8, t.w, t.h);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
        gl.bindFramebuffer(gl.FRAMEBUFFER, c.fb);
        gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, c.tex, 0);
      }
      gl.bindFramebuffer(gl.READ_FRAMEBUFFER, from.fb); gl.bindFramebuffer(gl.DRAW_FRAMEBUFFER, c.fb);
      gl.disable(gl.SCISSOR_TEST);
      gl.blitFramebuffer(0, 0, t.w, t.h, 0, 0, t.w, t.h, gl.COLOR_BUFFER_BIT, gl.NEAREST);
    }
    t.shownFlip = flip; t.shownAt = ++shownCount;
    const h = t.hist;
    if (h && h[BINS] > 0) {
      const want = h[BINS] * Math.max(0, Math.min(1, st.convergence));
      let b = 0, sum = 0;
      for (; b < BINS - 1; b++) { sum += h[b]; if (sum >= want) break; }
      const w0 = Math.pow(2, (b + 0.5) / 2 - 32);
      // (smoothed in log2, a fifth of the way a frame: the screen's depth does not jump with each thing that comes and goes)
      t.w0 = t.w0 ? Math.pow(2, Math.log2(t.w0) * 0.8 + Math.log2(w0) * 0.2) : w0;
      h.fill(0);
    }
    restore();
  }
  let shownCount = 0;
  /** Where the player saw the frames go on the screen (Stereo68k.show, at each frame of the screen) */
  let placedNow = null;
  let screenTex = null;
  const api = {
    ok: false,
    why: "",
    generation() { return gen; },
    /** Runs ops[0..n) (Gpu3d.java); while the page shows both eyes, once more into the twins (the right eye) */
    run(o, n) {
      if (!alive()) return;
      const f32 = new Float32Array(o.buffer, o.byteOffset, o.length);
      gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
      gl.bufferData(gl.ARRAY_BUFFER, o.subarray(0, n), gl.STREAM_DRAW);
      const st = stereoNow();
      if (!st) { if (twins) dropTwins(); pass(o, n, f32, false, null); return; }
      // (the state the stream starts from, given again before the second pass: it changes the same way in both)
      const fixed0 = fixedNow, uniforms0 = uniformsNow, tex0 = [texNow[0], texNow[1]], cur0 = cur;
      pass(o, n, f32, false, st);
      const fixed1 = fixedNow, uniforms1 = uniformsNow, tex1 = [texNow[0], texNow[1]], cur1 = cur;
      fixedNow = fixed0; if (fixed0) applyFixed(fixed0);
      if (uniforms0) gl.uniform4fv(uS, uniforms0);
      for (const u of [0, 1]) bindUnit(u, tex0[u]);
      cur = cur0 && targets.get(cur0.id) === cur0 ? twinOf(cur0) : null;
      gl.bindFramebuffer(gl.FRAMEBUFFER, cur ? cur.fb : null);
      if (cur) { gl.viewport(0, 0, cur.w, cur.h); gl.uniform4f(uView, 2 / cur.w, 2 / cur.h, 0, 0); eyeFor(cur0, st); }
      pass(o, n, f32, true, st);
      gl.uniform4f(uEye, 0, 0, 0, 0);
      // (as the first pass left it: what comes next is drawn for the left eye)
      fixedNow = fixed1; uniformsNow = uniforms1; texNow[0] = tex1[0]; texNow[1] = tex1[1];
      cur = cur1 && targets.get(cur1.id) === cur1 ? cur1 : null;
      gl.bindFramebuffer(gl.FRAMEBUFFER, cur ? cur.fb : null);
      if (cur) { gl.viewport(0, 0, cur.w, cur.h); gl.uniform4f(uView, 2 / cur.w, 2 / cur.h, 0, 0); }
    },
    /** A level of texture id from ARGB ints (first row = t 0) */
    upload(id, level, w, h, px) {
      if (!alive()) return;
      let t = textures.get(id);
      if (!t) { t = { tex: gl.createTexture(), levels: 0, p: [] }; textures.set(id, t); }
      gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, t.tex);
      gl.texImage2D(gl.TEXTURE_2D, level, gl.RGBA8, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(px.buffer, px.byteOffset, w * h * 4));
      t.levels = Math.max(t.levels, level + 1); t.p = [];
    },
    deleteTexture(id) {
      const t = textures.get(id); if (!t) return;
      if (gl && !gl.isContextLost()) gl.deleteTexture(t.tex);
      textures.delete(id);
    },
    /** ARGB ints of a rectangle of a target's colour (rows as kept, bottom first; flip: top first) */
    read(id, x, y, w, h, flip) {
      const out = new Int32Array(w * h), t = alive() ? targets.get(id) : null;
      if (!t || w <= 0 || h <= 0) return out;
      gl.bindFramebuffer(gl.READ_FRAMEBUFFER, t.fb);
      gl.readPixels(x, y, w, h, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(out.buffer));
      gl.bindFramebuffer(gl.READ_FRAMEBUFFER, cur ? cur.fb : null);
      if (flip) flipRows(out, w, h);
      if (t.twin && x === 0 && y === 0 && w === t.w && h === t.h) shown(t, flip); // (RAVE's pixels(): its frame handed over)
      return out;
    },
    /** The whole colour of a target as a GWorld's bytes (rowBytes a row, rows top first: flip for a target kept bottom first;
     *  opaque: the pad byte 0xFF, else the alpha) */
    readBytes(id, w, h, rowBytes, flip, opaque) {
      const out = new Int8Array(Math.max(0, rowBytes * h)), t = alive() ? targets.get(id) : null;
      if (!t || w <= 0 || h <= 0 || rowBytes < w * 4 || rowBytes % 4) return out;
      useScratch(w, h);
      gl.useProgram(bytesProg); gl.uniform4i(uBytes, h, flip ? 1 : 0, opaque ? 1 : 0, 0);
      gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, t.color);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
      gl.pixelStorei(gl.PACK_ROW_LENGTH, rowBytes / 4);
      gl.readPixels(0, 0, w, h, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(out.buffer));
      gl.pixelStorei(gl.PACK_ROW_LENGTH, 0);
      restore();
      if (t.twin && w === t.w && h === t.h) shown(t, flip); // (a frame presented: aglSwapBuffers, RAVE's swap)
      return out;
    },
    readDepth(id, x, y, w, h) {
      const out = new Float32Array(Math.max(0, w * h)), t = alive() ? targets.get(id) : null;
      if (!t || !t.depth || w <= 0 || h <= 0) return out;
      useScratch(w, h);
      gl.useProgram(depthProg); gl.uniform2i(uDepthAt, x, y);
      gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, t.depth);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
      gl.readPixels(0, 0, w, h, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(out.buffer));
      restore();
      // (outside the target: 0, as the Java buffer reads)
      for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) if (x + i < 0 || y + j < 0 || x + i >= t.w || y + j >= t.h) out[j * w + i] = 0;
      return out;
    },
    /** ARGB ints into a rectangle of a target's colour (rows bottom first; flip: given top first) */
    write(id, x, y, w, h, px, flip) {
      const t = alive() ? targets.get(id) : null;
      if (!t || w <= 0 || h <= 0) return;
      const rows = flip ? flipRows(px.slice(), w, h) : px;
      for (const c of t.twin ? [t.color, t.twin.color] : [t.color]) { // (pixels the program put there: at the screen's depth for both eyes)
        gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, c);
        gl.texSubImage2D(gl.TEXTURE_2D, 0, x, y, w, h, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(rows.buffer, rows.byteOffset, w * h * 4));
      }
    },
    /** Where the player saw renderers' frames go on the screen (Stereo68k.show): screen width, height, depth, a place's colour
     *  difference still the same pixel; then for each place 13 numbers: target, the part of its frame x0 y0 x1 y1 (frame
     *  pixels, from the top), where on the screen x0 y0 x1 y1, the part of that showing (clip) x0 y0 x1 y1 */
    placed(list) { placedNow = list && list.length >= 4 ? list : null; },
    /** Whether the page shows both eyes now (the worker makes right() frames then) */
    stereo() { return !!stereoNow(); },
    /** The checks' setting of both eyes ({strength, convergence, pop}, null: off; undefined: the page's shared words again) */
    stereoForTest(v) { forced = v; },
    /** The right eye's screen for the page's frame (an ImageBitmap of the screen): null when nothing on it is a renderer's
     *  frame shown with its twin (the page shows the left eye's frame to both eyes then) */
    right(frame) {
      const st = stereoNow(), list = placedNow;
      if (!st || !list || !frame || !alive()) return null;
      const W = list[0], H = list[1], k = 13, places = [];
      for (let i = 4; i + k <= list.length; i += k) {
        const t = targets.get(list[i]);
        if (!t || !t.shownLeft || !t.shownRight || t.shownLeft.w !== t.w) continue;
        const cx0 = Math.max(0, list[i + 9]), cy0 = Math.max(0, list[i + 10]), cx1 = Math.min(W, list[i + 11]), cy1 = Math.min(H, list[i + 12]);
        if (cx1 <= cx0 || cy1 <= cy0 || list[i + 7] <= list[i + 5] || list[i + 8] <= list[i + 6]) continue;
        places.push({ t, frame: list.subarray(i + 1, i + 5), dst: list.subarray(i + 5, i + 9), clip: [cx0, cy0, cx1, cy1] });
      }
      if (!places.length) return null;
      // (the screen's size is the frame's: a page scaling the canvas scales the places with it)
      const fw = frame.width, fh = frame.height, sx = fw / W, sy = fh / H;
      if (canvas.width !== fw || canvas.height !== fh) { canvas.width = fw; canvas.height = fh; }
      if (!screenTex) {
        screenTex = gl.createTexture();
        gl.activeTexture(gl.TEXTURE3); gl.bindTexture(gl.TEXTURE_2D, screenTex);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      }
      gl.activeTexture(gl.TEXTURE3); gl.bindTexture(gl.TEXTURE_2D, screenTex);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE, frame);
      gl.bindFramebuffer(gl.FRAMEBUFFER, null);
      gl.viewport(0, 0, fw, fh); plain();
      gl.useProgram(stereoProg);
      gl.uniform2f(stereoU.uSize, fw, fh);
      gl.uniform4f(stereoU.uRect, 0, 0, fw, fh); gl.uniform1i(stereoU.uWhole, 1);
      gl.drawArrays(gl.TRIANGLES, 0, 6);
      gl.uniform1i(stereoU.uWhole, 0);
      for (const p of places) {
        const t = p.t;
        gl.activeTexture(gl.TEXTURE4); gl.bindTexture(gl.TEXTURE_2D, t.shownLeft.tex);
        gl.activeTexture(gl.TEXTURE5); gl.bindTexture(gl.TEXTURE_2D, t.shownRight.tex);
        gl.uniform4f(stereoU.uDst, p.dst[0] * sx, p.dst[1] * sy, p.dst[2] * sx, p.dst[3] * sy);
        gl.uniform4f(stereoU.uFrame, p.frame[0], p.frame[1], p.frame[2], p.frame[3]);
        gl.uniform4f(stereoU.uInfo, t.w, t.h, t.shownFlip ? 1 : 0, list[3]);
        gl.uniform4f(stereoU.uRect, p.clip[0] * sx, p.clip[1] * sy, p.clip[2] * sx, p.clip[3] * sy);
        gl.drawArrays(gl.TRIANGLES, 0, 6);
      }
      let b = null;
      try { b = canvas.transferToImageBitmap(); } catch (e) { b = null; }
      restore();
      return b;
    },
  };
  /** The scratch target (RGBA8, at least w x h) bound for drawing over w x h, every test and mask off */
  function useScratch(w, h) {
    if (!scratch || scratch.w < w || scratch.h < h) {
      if (scratch) { gl.deleteFramebuffer(scratch.fb); gl.deleteTexture(scratch.tex); }
      scratch = { fb: gl.createFramebuffer(), tex: gl.createTexture(), w: Math.max(w, 64), h: Math.max(h, 64) };
      gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, scratch.tex);
      gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGBA8, scratch.w, scratch.h);
      gl.bindFramebuffer(gl.FRAMEBUFFER, scratch.fb);
      gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, scratch.tex, 0);
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, scratch.fb); gl.viewport(0, 0, w, h); plain();
  }
  function flipRows(a, w, h) {
    const row = new Int32Array(w);
    for (let top = 0, bottom = h - 1; top < bottom; top++, bottom--) {
      row.set(a.subarray(top * w, top * w + w)); a.copyWithin(top * w, bottom * w, bottom * w + w); a.set(row, bottom * w);
    }
    return a;
  }
  try { api.ok = init(); } catch (e) { api.ok = false; why = String(e); }
  api.why = why;
  return api;
};
