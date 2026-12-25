// P2: the player's Web Worker. It waits for the page's start message (the shared memory, the card's size, the stack),
// then runs the Java player (player.wasm, WebMain), which never returns: from then on it reads input from the shared
// memory and sleeps on it (waits below: suspended where the browser has JSPI, else in Atomics.wait, and then this thread
// never yields). It draws on its own OffscreenCanvas and sends each finished frame to the page as an ImageBitmap
// (hz.present): a canvas handed over by the page would show nothing while this thread does not yield.
// Everything the Java side needs is on self.hz.
importScripts("wasm-gc-runtime.min.js");
/** shared word 12: the frames the page has shown (player.js) */
const FRAMES_SHOWN = 12;
/** shared word 13: the scale the page shows the card at, in screen pixels per card pixel x 1000 (0: 1) */
const SCALE = 13;
/** shared word 14: counts the page's asks for the card again (a frame it could not show); by 1 << 20 when a frame came
 *  empty (player.js blankFrame: the card's canvas is made again, canvasLost) */
const REDRAW = 14;

// The drawing helpers CanvasGfx.java calls (on self.hz.ctx): one-pixel lines on pixel centres, inversion as the
// "difference" of white, HyperCard's grey as a 2x2 pattern aligned to the card, pictures from ARGB words.
function drawing() {
  const ctx = () => self.hz.ctx;
  const metrics = new Map();
  let fontNow = "";
  function rgba(c) { return "rgba(" + ((c >> 16) & 255) + "," + ((c >> 8) & 255) + "," + (c & 255) + "," + (((c >>> 24) & 255) / 255) + ")"; }
  function roundPath(c, x, y, w, h, a) {
    const r = Math.max(0, Math.min(a / 2, w / 2, h / 2));
    c.beginPath();
    if (c.roundRect) c.roundRect(x, y, w, h, r); else c.rect(x, y, w, h);
  }
  return {
    reset() { fontNow = ""; },
    color(c) { const s = rgba(c); const x = ctx(); x.fillStyle = s; x.strokeStyle = s; },
    rect(x, y, w, h) { const c = ctx(); c.lineWidth = 1; c.strokeRect(x + 0.5, y + 0.5, w - 1, h - 1); },
    roundRect(x, y, w, h, a, stroke) {
      const c = ctx();
      if (stroke) { c.lineWidth = 1; roundPath(c, x + 0.5, y + 0.5, w, h, a); c.stroke(); }
      else { roundPath(c, x, y, w, h, a); c.fill(); }
    },
    oval(x, y, w, h, stroke) {
      const c = ctx();
      c.beginPath();
      if (stroke) { c.lineWidth = 1; c.ellipse(x + w / 2, y + h / 2, Math.max(0, (w - 1) / 2), Math.max(0, (h - 1) / 2), 0, 0, 2 * Math.PI); c.stroke(); }
      else { c.ellipse(x + w / 2, y + h / 2, w / 2, h / 2, 0, 0, 2 * Math.PI); c.fill(); }
    },
    line(x1, y1, x2, y2) {
      const c = ctx();
      if (x1 === x2) { c.fillRect(x1, Math.min(y1, y2), 1, Math.abs(y2 - y1) + 1); return; }
      if (y1 === y2) { c.fillRect(Math.min(x1, x2), y1, Math.abs(x2 - x1) + 1, 1); return; }
      c.lineWidth = 1; c.beginPath(); c.moveTo(x1 + 0.5, y1 + 0.5); c.lineTo(x2 + 0.5, y2 + 0.5); c.stroke();
    },
    invert(kind, x, y, w, h, a) {
      const c = ctx();
      c.save();
      c.globalCompositeOperation = "difference";
      c.fillStyle = "#fff";
      if (kind === 0) c.fillRect(x, y, w, h);
      else if (kind === 1) { roundPath(c, x, y, w, h, a); c.fill(); }
      else { c.beginPath(); c.ellipse(x + w / 2, y + h / 2, w / 2, h / 2, 0, 0, 2 * Math.PI); c.fill(); }
      c.restore();
    },
    checker(x, y, w, h) {
      const c = ctx();
      const tile = new OffscreenCanvas(2, 2), t = tile.getContext("2d");
      t.fillStyle = c.fillStyle; t.fillRect(0, 0, 1, 1); t.fillRect(1, 1, 1, 1);
      const p = c.createPattern(tile, "repeat"), m = c.getTransform();
      p.setTransform(new DOMMatrix([1, 0, 0, 1, -m.e / m.a, -m.f / m.d])); // (aligned to the card, in card pixels at any scale)
      const old = c.fillStyle;
      c.fillStyle = p; c.fillRect(x, y, w, h); c.fillStyle = old;
    },
    image(px, w, h, into) { // into: a canvas made here before, refilled in place
      // a picture's canvas whose graphics the browser threw away (its context lost, out of graphics memory or the page long
      // hidden) comes back empty: marked, and CanvasGfx fills it again from the picture's pixels (lost: every card picture
      // in HyperPiece 2 was gone after a while, the parts still drawn). A context still lost is never given back while this
      // thread runs on (the browser restores it in a task, which may never come here: waits), and pixels put into it go nowhere:
      // a new canvas then, as for one made before the card's canvas failed (canvasLost: its graphics may be gone without
      // the context saying so) (CarChaser: the menu card's picture stayed white after the frames had failed in a race)
      // Kept in memory (willReadFrequently: a canvas the graphics card does not hold, as the glyphs' and OffscreenGfx's):
      // a graphics-card one could come back empty with its context not lost and no event (Royal Game of Ur, the pane
      // hidden a few minutes: the board picture and every icon gone for good, the text still drawn; a read of it in
      // between kept it). Drawn onto the card's canvas no slower (200 frames of 2 pictures + 30 icons: 37 ms vs 55-75 ms)
      if (into) { const ic = into.getContext("2d"); if (into.hzGen !== self.hz.gen || (ic && ic.isContextLost && ic.isContextLost())) into = null; }
      const canvas = into || new OffscreenCanvas(w, h), c = canvas.getContext("2d", { willReadFrequently: true });
      if (!into) {
        const lost = () => { canvas.hzLost = true; self.hz.lostPictures = (self.hz.lostPictures | 0) + 1; };
        canvas.addEventListener("contextlost", lost); canvas.addEventListener("contextrestored", lost);
      }
      canvas.hzLost = false; canvas.hzGen = self.hz.gen;
      // (px: the canvas's own bytes R, G, B, A, one Int32 each: CanvasGfx swapped red and blue, so the buffer is put as it is)
      c.putImageData(new ImageData(new Uint8ClampedArray(px.buffer, px.byteOffset, w * h * 4), w, h), 0, 0);
      return canvas;
    },
    /** a region of a picture's canvas refilled (CanvasGfx: only that changed); false: the canvas is not one to fill in place */
    imagePart(into, px, x, y, w, h) {
      const ic = into.getContext("2d", { willReadFrequently: true });
      if (into.hzLost || into.hzGen !== self.hz.gen || (ic && ic.isContextLost && ic.isContextLost())) return false;
      ic.putImageData(new ImageData(new Uint8ClampedArray(px.buffer, px.byteOffset, w * h * 4), w, h), x, y);
      return true;
    },
    font(css) {
      if (css === fontNow) return;
      fontNow = css;
      const c = ctx(); c.font = css; c.textBaseline = "alphabetic";
    },
    metric(which) {
      // (keyed by the canvas's own font when the one set last is forgotten - reset: after a restore, and at each call on an
      // offscreen canvas, OffscreenGfx - not by "": every font measured then had the first one's ascent, and the music
      // video's short outlined fields, drawn on an effect's layer, put their text below themselves, out of sight)
      const key = fontNow || ctx().font;
      let m = metrics.get(key);
      if (!m) {
        const t = ctx().measureText("Hgjp日本");
        m = [Math.round(t.fontBoundingBoxAscent || t.actualBoundingBoxAscent || 10), Math.round(t.fontBoundingBoxDescent || t.actualBoundingBoxDescent || 3)];
        metrics.set(key, m);
      }
      return m[which];
    },
    // (pixels as the canvas keeps them: R, G, B, A bytes, one Int32 each; CanvasGfx swaps red and blue)
    // (the card's canvas drawn larger than the card - hz.scale - is read as card pixels, the middle of each, and written back
    // as card pixels made larger: a visual effect's frames)
    // (made larger here, pixel by pixel, and put straight into the screen's pixels: drawn through a second canvas
    // (putImageData there, drawImage onto the card's), the frames transferToImageBitmap made of it were often empty in the
    // 68K player: Train Set's card went blank for each "unlock screen with visual barn door close", and stayed blank when
    // nothing drew after it; a read of the canvas in between hid it)
    getPixels(x, y, w, h) {
      const c = ctx(), m = c.getTransform();
      if (m.a === 1 && m.d === 1) { const d = c.getImageData(x + m.e, y + m.f, w, h).data; return new Int32Array(d.buffer, d.byteOffset, w * h); }
      const X = Math.round(x * m.a + m.e), Y = Math.round(y * m.d + m.f), W = Math.max(1, Math.round(w * m.a)), H = Math.max(1, Math.round(h * m.d));
      const d = c.getImageData(X, Y, W, H).data, src = new Int32Array(d.buffer, d.byteOffset, W * H), out = new Int32Array(w * h);
      for (let j = 0; j < h; j++) {
        const row = Math.min(H - 1, Math.floor((j + 0.5) * H / h)) * W;
        for (let i = 0; i < w; i++) out[j * w + i] = src[row + Math.min(W - 1, Math.floor((i + 0.5) * W / w))];
      }
      return out;
    },
    putPixels(px, x, y, w, h) {
      const c = ctx(), m = c.getTransform(), data = new ImageData(new Uint8ClampedArray(px.buffer, px.byteOffset, w * h * 4), w, h);
      if (m.a === 1 && m.d === 1) { c.putImageData(data, x + m.e, y + m.f); return; }
      // (the screen's rectangle as getPixels reads it, so pixels read and put back stay where they were)
      const X = Math.round(x * m.a + m.e), Y = Math.round(y * m.d + m.f), W = Math.max(1, Math.round(w * m.a)), H = Math.max(1, Math.round(h * m.d));
      const out = new Int32Array(W * H), cols = new Int32Array(W);
      for (let i = 0; i < W; i++) cols[i] = Math.min(w - 1, Math.floor((i + 0.5) * w / W));
      for (let j = 0; j < H; j++) {
        const row = Math.min(h - 1, Math.floor((j + 0.5) * h / H)) * w, o = j * W;
        for (let i = 0; i < W; i++) out[o + i] = px[row + cols[i]];
      }
      c.putImageData(new ImageData(new Uint8ClampedArray(out.buffer), W, H), X, Y);
    },
  };
}
// P4: text for the java.awt subset (CanvasGlyphs.java): line metrics and glyph images in 1/64 pixels, from a canvas of
// its own; a glyph's alpha bytes wait in hz.glyphs.alpha for the Java side to copy.
function glyphs() {
  const canvas = new OffscreenCanvas(64, 64), c = canvas.getContext("2d", { willReadFrequently: true });
  const lines = new Map(), widths = new Map();
  function font(css) { if (c.font !== css) c.font = css; }
  const api = {
    alpha: null,
    metrics(css) {
      let m = lines.get(css);
      if (!m) {
        font(css);
        const t = c.measureText("Hgjp"), w = c.measureText("W").width, mm = c.measureText("M").width;
        const asc = t.fontBoundingBoxAscent || t.actualBoundingBoxAscent || 10, desc = t.fontBoundingBoxDescent || t.actualBoundingBoxDescent || 3;
        m = new Int32Array([Math.round(asc * 64), Math.round(desc * 64), 0, Math.round(Math.max(w, mm) * 1.1 * 64)]);
        lines.set(css, m);
      }
      return m;
    },
    advance(css, sx, cp) {
      const key = css + "\u0000" + sx + "\u0000" + cp;
      let a = widths.get(key);
      if (a === undefined) { font(css); a = c.measureText(String.fromCodePoint(cp)).width * sx; widths.set(key, a); }
      return a;
    },
    glyph(css, sx, cp) {
      font(css);
      const s = String.fromCodePoint(cp), t = c.measureText(s);
      const size = parseFloat(css.replace(/^(italic |bold )*/, "")) || 12;
      const pad = Math.ceil(size / 2) + 2, w = Math.ceil(((t.actualBoundingBoxRight || t.width) + (t.actualBoundingBoxLeft || 0)) * sx) + 2 * pad, h = Math.ceil(size * 2) + 2 * pad;
      if (canvas.width < w) canvas.width = w;
      if (canvas.height < h) canvas.height = h;
      c.setTransform(1, 0, 0, 1, 0, 0);
      c.clearRect(0, 0, canvas.width, canvas.height);
      font(css);
      c.fillStyle = "#000"; // (the browser draws white text about a quarter heavier, for the eye; black's alpha is the coverage the desktop's Java gives)
      c.textBaseline = "alphabetic";
      const ox = pad + Math.ceil((t.actualBoundingBoxLeft || 0) * sx), oy = pad + Math.ceil(size * 1.3);
      c.setTransform(sx, 0, 0, 1, ox, oy);
      c.fillText(s, 0, 0);
      c.setTransform(1, 0, 0, 1, 0, 0);
      const d = c.getImageData(0, 0, w, h).data;
      let x0 = w, y0 = h, x1 = -1, y1 = -1;
      for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) if (d[(y * w + x) * 4 + 3]) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; }
      if (x1 < 0) { api.alpha = new Int8Array(0); return new Int32Array([0, 0, 0, 0]); }
      const gw = x1 - x0 + 1, gh = y1 - y0 + 1, a = new Int8Array(gw * gh);
      for (let y = 0; y < gh; y++) for (let x = 0; x < gw; x++) a[y * gw + x] = d[((y0 + y) * w + x0 + x) * 4 + 3];
      api.alpha = a;
      return new Int32Array([x0 - ox, y0 - oy, gw, gh]);
    },
    has(name) {
      const probe = "mmmmmmmmmmlli WW 0123";
      for (const generic of ["monospace", "serif"]) {
        font("72px " + generic); const base = c.measureText(probe).width;
        font("72px '" + name.replace(/'/g, "") + "', " + generic);
        if (c.measureText(probe).width !== base) return true;
      }
      return false;
    },
    register(data, name) {
      try {
        const face = new FontFace(name, data.buffer.slice(data.byteOffset, data.byteOffset + data.byteLength));
        self.fonts.add(face);
        face.load().catch(() => {});
        return face.status !== "error";
      } catch (e) { return false; }
    },
  };
  return api;
}
/**
 * The files the export left for later (WebLater; Java's side: WebLaterFiles, LaterFiles). The page fetches them while the
 * stack plays and writes them into the buffer a piece at a time (player.js laterChannel): header words state (0 empty, 1 a
 * piece is there, 2 the file could not be had), the file's index in the list, the piece's place in the file, its length, the
 * file's length; then the bytes. pump takes a piece when there is one (at each wait of the player and each frame), and tells
 * the page, which then writes the next. take gives a file to the player: one not here yet is asked for at once and waited for.
 */
function laterFiles(l) {
  const head = new Int32Array(l.buf, 0, 8), data = new Uint8Array(l.buf, 32);
  const list = l.files || [], index = new Map(), partial = new Map(), done = new Map(), failed = new Set();
  list.forEach((f, i) => index.set(f.stack + "\n" + f.path, i));
  function pump() {
    const state = Atomics.load(head, 0);
    if (state === 0) return false;
    const i = head[1];
    if (state === 1) {
      const at = head[2], n = head[3], total = head[4];
      let b = partial.get(i);
      if (!b || b.length !== total) { b = new Uint8Array(total); partial.set(i, b); }
      b.set(data.subarray(0, n), at);
      if (at + n >= total) { partial.delete(i); done.set(i, b); }
    } else { partial.delete(i); failed.add(i); }
    Atomics.store(head, 0, 0);
    self.postMessage({ kind: "laterTaken" });
    return true;
  }
  return {
    pump,
    /** the paths of a stack's later files ("\n" between), by its place beside the page */
    paths(stack) { return list.filter((f) => f.stack === stack).map((f) => f.path).join("\n"); },
    take(stack, path) {
      const i = index.get(stack + "\n" + path);
      if (i === undefined) return null;
      pump();
      if (!done.has(i) && !failed.has(i)) {
        self.postMessage({ kind: "laterNeed", index: i });
        // (the page reports a file it cannot get after its tries; ten minutes is only a last resort)
        const until = performance.now() + 600000;
        while (!done.has(i) && !failed.has(i) && performance.now() < until) if (!pump()) Atomics.wait(head, 0, 0, 1000);
      }
      const b = done.get(i);
      done.delete(i); // (the player keeps it from now on)
      return b ? new Int8Array(b.buffer, b.byteOffset, b.length) : null;
    },
  };
}

/** A file of the page as bytes (fresh: from the server, whatever the browser kept) */
async function fetchBytes(url, fresh) {
  const res = await fetch(url, fresh ? { cache: "reload" } : {});
  if (!res.ok) throw new Error("Cannot load " + url + " (" + res.status + ")");
  return new Uint8Array(await res.arrayBuffer());
}

/** {@code bytes} through the browser's own decompression ("gzip", "brotli") */
async function unpacked(bytes, format) {
  return new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream(format))).arrayBuffer());
}

/** The player as WebAssembly. Export for Web's players come compressed (tools/wasm-core/build.sh: Brotli, about a third smaller
 *  than a server's gzip; one built at the export with the stack's scripts: gzip, WebAotBuild.writeForPage; a classic
 *  program's compiled code comes in a file of its own, linkedPlayer); a server
 *  that unpacked one already (Content-Encoding) gives it as it is. The browser unpacks them (DecompressionStream; "brotli"
 *  in Firefox 147 and Safari 18.4 on), else unbrotli.js, loaded only then. */
async function playerBytes(bytes) {
  if (bytes[0] === 0 && bytes[1] === 0x61 && bytes[2] === 0x73 && bytes[3] === 0x6d) return bytes; // "\0asm"
  const unpack = (format) => unpacked(bytes, format);
  if (bytes[0] === 0x1f && bytes[1] === 0x8b && bytes[2] === 8) try { return await unpack("gzip"); } catch (err) { /* Brotli after all */ }
  let brotli = false;
  try { new DecompressionStream("brotli"); brotli = true; } catch (err) { /* (Chrome) */ }
  if (brotli) try { return await unpack("brotli"); } catch (err) { console.warn("The browser's Brotli failed: " + err); }
  if (!self.hzUnbrotli) importScripts("unbrotli.js");
  return self.hzUnbrotli.decode(bytes);
}

/** The player with a classic program's compiled PowerPC code in it: {@code add} (an export's compiled.bin: gzip) says which
 *  pieces of the player and which bytes of its own make the module (PpcWasmLink.Result.patch). Null when it is for another
 *  player: then nothing would be in its place */
async function linkedPlayer(player, add) {
  const p = add[0] === 0x1f && add[1] === 0x8b ? await unpacked(add, "gzip") : add;
  const v = new DataView(p.buffer, p.byteOffset, p.length), int = (at) => v.getInt32(at, true);
  if (p.length < 52 || int(0) !== 0x4c505a48 || int(4) !== 1 || int(40) !== player.length) return null; // ("HZPL")
  const hash = new Uint8Array(await crypto.subtle.digest("SHA-256", player));
  for (let i = 0; i < 32; i++) if (hash[i] !== p[8 + i]) return null;
  const module = new Uint8Array(int(44)), pieces = int(48);
  let added = 52 + 8 * pieces, n = 0;
  for (let i = 0, at = 52; i < pieces; i++, at += 8) {
    const from = int(at), length = int(at + 4);
    if (from >= 0) module.set(player.subarray(from, from + length), n);
    else { module.set(p.subarray(added, added + length), n); added += length; }
    n += length;
  }
  if (n !== module.length || added !== p.length) throw new Error("its pieces do not fit");
  return module;
}

/** The same for the start message: when the two files do not belong together (an export put over an older one, one of them
 *  still from the browser's cache) both come from the server again; when that does not help either, the player alone, which
 *  interprets the program's code */
async function withCompiled(player, m) {
  try {
    const r = await linkedPlayer(player, new Uint8Array(m.compiled.bytes))
      || await linkedPlayer(await playerBytes(await fetchBytes(m.wasm, true)), await fetchBytes(m.compiled.url, true));
    if (r) return r;
    console.warn("The compiled code is for another player than " + m.wasm + ": the program's code is interpreted");
  } catch (err) { console.warn("The compiled code cannot be used (" + err + "): the program's code is interpreted"); }
  return player;
}

/** The next record of the page's connections (rtc.js), null: nothing more (the page then wakes the player for the next one) */
self.hzRtcTake = () => {
  const { head, data } = self.hz.rtc, SIZE = data.length;
  let r = Atomics.load(head, 1);
  if (Atomics.load(head, 0) === r) { Atomics.store(head, 2, 0); if (Atomics.load(head, 0) === r) return null; }
  const at = r >>> 0, byte = (i) => data[(at + i) % SIZE] & 255, n = byte(0) | byte(1) << 8 | byte(2) << 16 | byte(3) << 24;
  const from = (at + 4) % SIZE, first = Math.min(n, SIZE - from), out = new Int8Array(n);
  out.set(data.subarray(from, from + first), 0);
  if (first < n) out.set(data.subarray(0, n - first), first);
  Atomics.store(head, 1, (r + ((n + 7) & ~3)) | 0);
  return out;
};

/** Whether this thread's stack, with so many handler levels on it, has room for one more (WebHandlerStack.room): a call with
 *  64 KB of arguments fails if not. In a browser that keeps the arguments elsewhere (Firefox: 1.6 MB of them fit) by the
 *  levels alone: its stack held somewhat over 60 of the heaviest (do and send in nested ifs). Only without JSPI: a suspended player calls JavaScript on
 *  another stack than its own. */
let stackFill = null, stackLevels = 0;
function stackRoom(depth) {
  if (!stackFill) { stackFill = new Array(8000).fill(0); if (stackTakes(new Array(200000).fill(0))) stackLevels = 56; }
  return stackLevels ? depth < stackLevels : stackTakes(stackFill);
}
function stackTakes(args) { try { stackCall.apply(null, args); return true; } catch (e) { return false; } }
function stackCall() { return arguments.length; }

/**
 * How the player waits (the functions WebHost.java imports as "hz") and how its main is run.
 *
 * With JSPI (WebAssembly.Suspending: Chrome 137, Safari 27, Firefox 153) the player is suspended at each wait and after each
 * frame, and this thread's event loop runs. Without that the browser frees neither the frames sent to the page nor the
 * canvases dropped as long as the player runs: Chrome kept 7 GB after 20 seconds of Tidewatch Stress and the tab died.
 * An older browser (or the page's ?jspi=0) sleeps in Atomics.wait as before; the same player.wasm runs both ways.
 *
 * JSPI allows no JavaScript between main and a wait, and TeaVM's runtime wraps main in a function of its own: the wasm
 * function itself is caught where the runtime wraps it (teavmJso.defineFunction).
 */
function waits(allowed) {
  const jspi = allowed && typeof WebAssembly.Suspending === "function" && typeof WebAssembly.promising === "function"
    && typeof Atomics.waitAsync === "function";
  const pump = () => { if (self.hz.later) self.hz.later.pump(); }; // (a piece of a file the page downloaded for later: laterFiles)
  if (!jspi) return {
    jspi,
    install(imports) {
      imports.hz = { wait(seen, ms) { pump(); Atomics.wait(self.hz.shared, 0, seen, ms); }, turn() {},
        fresh() { throw new Error("no new stack without JSPI"); } }; // (never called: WebHandlerStack.renews)
    },
    run(teavm, args) { teavm.exports.main(args); },
  };
  // one turn of the event loop: a message to itself (a timer would wait 4 ms after a few)
  const channel = new MessageChannel();
  let go = null;
  channel.port1.onmessage = () => { const f = go; go = null; if (f) f(); };
  const wasmOf = new WeakMap(); // TeaVM's wrapper → the wasm function
  let wrap = null, onNewStack = null;
  return {
    jspi,
    install(imports) {
      imports.hz = {
        wait: new WebAssembly.Suspending(async (seen, ms) => {
          pump();
          const w = Atomics.waitAsync(self.hz.shared, 0, seen, ms);
          if (w.async) await w.value;
        }),
        turn: new WebAssembly.Suspending(() => new Promise((done) => { go = done; channel.port2.postMessage(0); })),
        // the player's hz.run on a stack of its own, the caller waiting for its end (deep handler calls: WebHandlerStack.java).
        // Begun once the caller is suspended: Safari takes the caller's frames off the stack only then
        fresh: new WebAssembly.Suspending(() => Promise.resolve().then(onNewStack)),
      };
      wrap = imports.teavmJso.defineFunction;
      imports.teavmJso.defineFunction = (f, ...rest) => { const w = wrap(f, ...rest); wasmOf.set(w, f); return w; };
    },
    async run(teavm, args) {
      const deeper = teavm.instance.exports["hz.run"]; // (not in the classic player: no scripts)
      if (deeper) onNewStack = WebAssembly.promising(deeper);
      try { await WebAssembly.promising(wasmOf.get(teavm.exports.main))(args); }
      catch (e) { wrap(() => { throw e; })(); } // (a Java exception as the error TeaVM's wrapper makes of it)
    },
  };
}

self.onmessage = async (e) => {
  const m = e.data;
  if (m.kind !== "start") return;
  if (m.javaStacks) self.hzJavaStacks = true; // patch-runtime.py
  self.hz = {
    shared: new Int32Array(m.shared),
    text: new Uint16Array(m.text),
    // the microphone's ring (player.js writes it): header {written, rate, state, available}, then the samples
    mic: m.mic ? { header: new Int32Array(m.mic, 0, 4), data: new Int16Array(m.mic, 16) } : null,
    // start task "fetchURL" (WebHost net…, player.js net): the piece of a body the page put there, and its Content-Type
    net: m.net ? { type: new Uint16Array(m.net, 0, 256), data: new Int8Array(m.net, 512) } : null,
    // the connections with others (WebHost rtc…, rtc.js): the words the page keeps, and the ring of what happened there
    rtc: m.rtc ? { head: new Int32Array(m.rtc.buf, 0, m.rtc.head), data: new Int8Array(m.rtc.buf, m.rtc.head * 4), server: m.rtc.server } : null,
    canvas: null, ctx: null,
    stack: m.stack ? new Int8Array(m.stack) : null,
    name: m.name || "",
    /** the files the export left for later (laterFiles), or null */
    later: m.later ? laterFiles(m.later) : null,
    /** the player's own bindings for the stack's actions, kept by the page (INPUT-TOUCH-PWA-SPEC-ja.md §3.5) */
    playerActions: m.playerActions || "",
    /** the samples a second of the page's sound, for the reverb made here (WebHost.roomRate); 0: the page has none */
    audioRate: m.audioRate || 0,
    /** the games' save data the page keeps (IndexedDB hyperzebra-saves): key "<saveId>/<slot>" → the slot's JSON */
    saves: new Map((m.saves || []).map((s) => [s.key, s.json])),
    /** the other stacks of the work (the stacks it uses or goes to: Export for Web packs them beside it), [{name, bytes}] */
    others: (m.others || []).map((o) => ({ name: o.name, bytes: new Int8Array(o.bytes) })),
    /** what the page kept of its stacks (the player's saves, IndexedDB), [{name, fingerprint, bytes}] */
    // (with the stack's painted pictures, HzPaint: files of {path, bytes})
    /** the files the stack wrote or the user brought in on the page's visits before (player.js kept.docs), [{path, bytes}] */
    // (null bytes: a file kept as gone, the classic player's dropFile)
    docs: (m.docs || []).map((d) => ({ path: d.path, bytes: d.bytes == null ? null : new Int8Array(d.bytes) })),
    saved: (m.saved || []).map((o) => ({ name: o.name, fingerprint: o.fingerprint, bytes: new Int8Array(o.bytes),
      files: (o.files || []).map((f) => ({ path: f.path, bytes: new Int8Array(f.bytes) })) })),
    /** HyperZebra's language catalog the page chose (lang/<tag>.po), {tag, bytes}, or null (English) */
    catalog: m.catalog ? { tag: m.catalog.tag, bytes: new Int8Array(m.catalog.bytes) } : null,
    /** a canvas of the card's size (the Java side calls it when the stack's size is known, and again when it changes), drawn
     *  at the scale the page shows it (shared word 13): the card's coordinates stay, the canvas has the screen's pixels, so
     *  text and lines are drawn sharp at that size and pictures grow pixel by pixel (no smoothing) */
    cardW: 0, cardH: 0, scale: 1,
    scaleWanted() { const v = Atomics.load(self.hz.shared, SCALE); return v > 0 ? Math.min(16, v / 1000) : 1; },
    scaleChanged() { return self.hz.scaleWanted() !== self.hz.scale; },
    /** true once after the page asked for the card again (a frame it could not show): WebHost.redrawWanted draws it then */
    redrawAsked() {
      // a frame skipped while the page was behind (present): drawn again once the page has caught up. Without it the card
      // stayed as it was before the last change until something else was drawn (HyperPiece 2's palette Next arrow: the
      // palette's hilite and the next card came in one burst, the card's frame was the one skipped)
      if (self.hz.missed && self.hz.sent - Atomics.load(self.hz.shared, FRAMES_SHOWN) < 2) { self.hz.missed = false; return true; }
      const r = Atomics.load(self.hz.shared, REDRAW);
      if (r === (self.hz.redrawSeen | 0)) return false;
      self.hz.redrawSeen = r; return true;
    },
    /** the card's canvas lost its graphics (the browser threw them away: graphics memory, the page long hidden): it is not
     *  given back while this thread runs, and every frame failed, so the card stayed blank while the stack went on (CarChaser's
     *  race) until the card's size changed. WebHost makes a new canvas (resize) and draws the card again */
    lost: false, gen: 0,
    canvasLost() {
      if (self.hz.lost) return true;
      // the page saw an empty frame (player.js blankFrame: shared word 14 by CANVAS_LOST): lost without the context saying so
      const asked = Atomics.load(self.hz.shared, REDRAW) >>> 20;
      if (asked !== (self.hz.lostAsked | 0)) { self.hz.lostAsked = asked; self.hz.lost = true; return true; }
      const c = self.hz.canvas && self.hz.canvas.getContext("2d");
      return !!(c && c.isContextLost && c.isContextLost());
    },
    resize(w, h) {
      // (the page gives its canvas element this very size: player.js cardFit, the same rounding)
      const s = self.hz.scaleWanted(), W = Math.max(1, Math.round(w * s)), H = Math.max(1, Math.round(h * s));
      self.hz.cardW = w; self.hz.cardH = h; self.hz.scale = s;
      // (made again after its frames failed: the pictures' canvases are made again too, CanvasGfx.lost0)
      // A larger card's canvas made again after it failed is kept in memory from then on (cpuCard): with the pane hidden a
      // few minutes a graphics-card canvas made again came empty too, every frame, the page asking for a new one each second
      // for ever (MONOKLOCK at 4.4x: the card white until the pane was shown and the next card; at 1:1 it never failed)
      if (self.hz.canvas && self.hz.canvasLost()) { self.hz.gen++; self.hz.cpuCard = true; }
      self.hz.canvas = new OffscreenCanvas(W, H);
      self.hz.base = null; // (the layer over the 3D is made again for it: overLayer)
      self.hz.lost = false;
      // its graphics thrown away and given back empty: the card drawn again (redrawAsked)
      self.hz.canvas.addEventListener("contextrestored", () => { self.hz.missed = true; });
      // (read back often only at 1:1: a larger card's canvas is drawn on by the graphics card, read only for an effect)
      self.hz.ctx = self.hz.canvas.getContext("2d", { willReadFrequently: s === 1 || !!self.hz.cpuCard });
      self.hz.ctx.imageSmoothingEnabled = false;
      if (s !== 1) self.hz.ctx.setTransform(W / w, 0, 0, H / h, 0, 0);
      if (self.hz.g) self.hz.g.reset();
    },
    /** an image into x, y, w, h (card pixels) on the current canvas; at a scale its rectangle goes to whole screen pixels, so
     *  pictures side by side meet without a seam (Mosslight's 16-pixel tiles at 0.72 showed a grid of the card's background) */
    image(img, x, y, w, h, smooth) {
      const c = self.hz.ctx, m = c.getTransform();
      c.imageSmoothingEnabled = smooth;
      if (m.b === 0 && m.c === 0 && (m.a !== 1 || m.d !== 1)) {
        const x0 = Math.round(m.a * x + m.e), y0 = Math.round(m.d * y + m.f), x1 = Math.round(m.a * (x + w) + m.e), y1 = Math.round(m.d * (y + h) + m.f);
        if (x1 > x0 && y1 > y0) { c.save(); c.setTransform(1, 0, 0, 1, 0, 0); c.drawImage(img, x0, y0, x1 - x0, y1 - y0); c.restore(); }
      } else c.drawImage(img, x, y, w, h);
      c.imageSmoothingEnabled = false;
    },
    /** a canvas of its own (OffscreenGfx: a picture's text and lines decoded off the screen) */
    offscreen(w, h) {
      const canvas = new OffscreenCanvas(w, h), ctx = canvas.getContext("2d", { willReadFrequently: true });
      ctx.imageSmoothingEnabled = false;
      return { canvas, ctx };
    },
    /** the drawing helpers on that canvas from now on (null: the layer being drawn again, the card's canvas or the one over
     *  the 3D) */
    use(o) {
      self.hz.ctx = o ? o.ctx : self.hz.base || self.hz.canvas.getContext("2d");
      self.hz.g.reset();
    },
    /** The card's 3D space composed by the page (3D-BASIC-SPEC-ja.md §9; WebHost.overCanvas): a second canvas the card's size
     *  and scale for the layer over the 3D, made again with the card's canvas (gen); a third for the background's parts when
     *  the page applies the background's effects (WebHost.bgPartsCanvas). layer(1) draws on the one over the 3D from now on,
     *  layer(2) on the background's parts, layer(0) on the card's canvas again */
    over: null, bgParts: null, base: null,
    overLayer(which) {
      const key = which === 2 ? "bgParts" : "over";
      const c = self.hz.canvas, o = self.hz[key];
      if (o && o.gen === self.hz.gen && o.canvas.width === c.width && o.canvas.height === c.height) return o;
      const canvas = new OffscreenCanvas(c.width, c.height), ctx = canvas.getContext("2d");
      ctx.imageSmoothingEnabled = false;
      if (self.hz.scale !== 1) ctx.setTransform(c.width / self.hz.cardW, 0, 0, c.height / self.hz.cardH, 0, 0);
      self.hz[key] = { canvas, ctx, gen: self.hz.gen };
      return self.hz[key];
    },
    layer(which) {
      self.hz.base = which ? self.hz.overLayer(which === true ? 1 : which).ctx : null;
      self.hz.ctx = self.hz.base || self.hz.canvas.getContext("2d");
      self.hz.g.reset();
    },
    /** the 3D views of the frame being drawn: key, x, y, width, height each (canvas pixels; WebScene3d.post) */
    views: [],
    /** the frame being drawn has a 3D space drawn into the card's picture, not composed (WebScene3d.render: a transition, a
     *  frame that could not be told from its calls): the Apple app's portal stays open over it (native3d.js) */
    world: false,
    /** the frame drawn so far, to the page; the canvas keeps it (the next frame draws over it). The page counts the frames it
     *  showed (shared word 12): with two still on their way (the page held up: busy, hidden, a screen capture) this one waits
     *  up to 50 ms, then is skipped, and the card is drawn again once the page has caught up (redrawAsked: missed). A frame
     *  whose ImageBitmap the browser cannot make (out of graphics memory with frames piling up) is skipped too: it ended the
     *  player. */
    sent: 0,
    stackRoom,
    /** whole: the next frame draws every pixel again (the classic player's screen): the canvas is left empty, not given this
     *  frame back (a copy of the whole screen each frame) */
    present(whole) {
      if (self.hz.later) self.hz.later.pump(); // (a piece of a later file: taken at each frame too, a game that never waits)
      const sh = self.hz.shared, c = self.hz.canvas;
      let shown = Atomics.load(sh, FRAMES_SHOWN);
      if (self.hz.sent - shown >= 2) { Atomics.wait(sh, FRAMES_SHOWN, shown, 50); if (self.hz.sent - Atomics.load(sh, FRAMES_SHOWN) >= 2) { self.hz.missed = true; return; } }
      let b;
      if (self.hz.canvasLost()) { self.hz.missed = true; return; }
      try { b = c.transferToImageBitmap(); }
      catch (e) {
        // (seen in a long race with the page hidden: every later frame threw, the context not lost; a new canvas works)
        if (!self.hz.lostSeen) console.warn("A frame of the card could not be made, the card's canvas is made again: " + e);
        self.hz.lostSeen = true; self.hz.missed = true; self.hz.lost = true; return;
      }
      self.hz.missed = false;
      if (!whole) { const x = self.hz.ctx; x.save(); x.setTransform(1, 0, 0, 1, 0, 0); x.drawImage(b, 0, 0); x.restore(); } // (pixel for pixel, at any scale)
      self.hz.sent++;
      self.hz.views = [];
      const world = self.hz.world;
      self.hz.world = false;
      // a headset's right eye (the classic player's 3D build while the page shows both eyes: gpu3d.js right): the screen with
      // the 3D renderers' frames drawn from a little to the right; none when no frame is on it (the page shows b to both)
      let right = null;
      const g3 = self.hz.gpu3d;
      if (g3 && g3.ok && g3.stereo()) {
        try { right = g3.right(b); }
        catch (e) { if (!self.hz.rightFailed) console.warn("VR: the right eye's screen could not be made: " + e); self.hz.rightFailed = true; }
      }
      // the card's own size with it: the page maps the pointer to card pixels
      self.postMessage({ kind: "frame", bitmap: b, right, world, cardW: self.hz.cardW, cardH: self.hz.cardH }, right ? [b, right] : [b]);
    },
    /** A frame the page composes (3D-BASIC-SPEC-ja.md §9): the layer under the 3D (the card's canvas) and the one over it,
     *  when they were drawn this time (layers; else the page keeps those it has), and the 3D views to draw between them. Held
     *  back as present holds frames back. bgFilter, stackFilter: the background's and the stack's effects the page applies
     *  (SVG filter elements; PlayerHost.presentComposed), the background's parts then a layer of their own (bgParts) */
    presentComposed(layers, bgFilter, stackFilter) {
      if (self.hz.later) self.hz.later.pump();
      const sh = self.hz.shared, c = self.hz.canvas;
      let shown = Atomics.load(sh, FRAMES_SHOWN);
      if (self.hz.sent - shown >= 2) { Atomics.wait(sh, FRAMES_SHOWN, shown, 50); if (self.hz.sent - Atomics.load(sh, FRAMES_SHOWN) >= 2) { self.hz.missed = true; self.hz.views = []; return; } }
      if (self.hz.canvasLost()) { self.hz.missed = true; self.hz.views = []; return; }
      let b = null, o = null, p = null;
      if (layers) {
        const over = self.hz.overLayer(1), parts = bgFilter ? self.hz.overLayer(2) : null;
        try { b = c.transferToImageBitmap(); o = over.canvas.transferToImageBitmap(); if (parts) p = parts.canvas.transferToImageBitmap(); }
        catch (e) {
          if (!self.hz.lostSeen) console.warn("A frame of the card could not be made, the card's canvas is made again: " + e);
          self.hz.lostSeen = true; self.hz.missed = true; self.hz.lost = true; self.hz.views = []; return;
        }
        // (each canvas keeps its frame: the next draws over it)
        const kept = [[self.hz.canvas.getContext("2d"), b], [over.ctx, o]];
        if (p) kept.push([parts.ctx, p]);
        for (const [ctx, bm] of kept) { ctx.save(); ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.drawImage(bm, 0, 0); ctx.restore(); }
      }
      self.hz.missed = false;
      self.hz.sent++;
      const views = self.hz.views;
      self.hz.views = [];
      self.hz.world = false;
      self.postMessage({ kind: "frame", bitmap: b, over: o, bgParts: p, views, bgFilter: bgFilter || "", stackFilter: stackFilter || "",
        cardW: self.hz.cardW, cardH: self.hz.cardH }, b ? (p ? [b, o, p] : [b, o]) : []);
    },
  };
  self.hz.g = drawing();
  self.hz.glyphs = glyphs();
  self.hz.stats = !!m.stats; // (?stats=1: the numbers over the card, as showStats)
  self.hz.compose3d = m.compose3d !== false; // (the page composes the card's 3D: ?compose3d=0 in its address does not)
  self.hz.filterComposed = m.filterComposed === true; // (and applies the stack's and backgrounds' effects over it: player.js)
  self.hz.resize(m.width || 512, m.height || 342);
  // --log (the page's ?log): what the player prints (System.out/err reach the worker's console) also goes to the page
  if ((m.args || []).includes("--log")) for (const k of ["log", "info", "warn", "error", "debug"]) {
    const original = console[k].bind(console);
    console[k] = (...a) => { try { self.postMessage({ kind: "log", text: a.map(String).join(" ") }); } catch (e) {} original(...a); };
  }
  try {
    // player.wasm, or player-68k.wasm for a stack with 68K externals (the page names it: data-wasm, ?wasm=)
    // (the bytes the page downloaded with its progress bar, else the file)
    // the official extensions the page downloaded (Box2D…): compiled now, so the player instantiates one synchronously when
    // the stack first calls it (WebExtensions.java); none at all for a stack that declares none
    self.hzExtensions = {};
    for (const x of m.extensions || []) {
      try { self.hzExtensions[x.id] = await WebAssembly.compile(x.bytes); }
      catch (err) { console.warn("The extension " + x.id + " could not be compiled: " + err); }
    }
    let player = await playerBytes(m.wasmBytes ? new Uint8Array(m.wasmBytes) : await fetchBytes(m.wasm || "player.wasm"));
    if (m.compiled) player = await withCompiled(player, m);
    const how = waits(m.jspi !== false);
    self.hz.jspi = how.jspi;
    const teavm = await TeaVM.wasmGC.load(player, { installImports: how.install });
    self.postMessage({ kind: "loaded", jspi: how.jspi });
    await how.run(teavm, m.args || []);
    self.postMessage({ kind: "ended" });
  } catch (err) {
    self.postMessage({ kind: "error", text: String(err) + "\n" + (err && err.stack || "") });
  }
};
