// The card's picture is shown pixel for pixel: the canvas's size on the page (player.html fit, player.js cardFit) is the
// size the worker draws at that scale (worker.js resize), at any window size and devicePixelRatio. The page's own code and
// the worker's, run in Node with stand-ins for the browser; CardFitTest runs it (no browser: cardfit-browser.cjs has one).
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm');
const web = path.join(__dirname, 'web'), read = (f) => fs.readFileSync(path.join(web, f), 'utf8');
let checks = 0;
function check(ok, message) { checks++; if (!ok) throw Error(message); }

// player.js: HyperZebraPlayer.cardFit
const page = { console, location: { pathname: '/', search: '' } }; page.self = page;
vm.runInNewContext(read('player.js'), page, { filename: 'player.js' });
const { cardFit } = page.HyperZebraPlayer;

// worker.js: hz.resize, after the page's start message
const context = () => ({ setTransform() {}, imageSmoothingEnabled: false });
const worker = { console, Atomics, Int32Array, Uint16Array, Int8Array, Map, importScripts() {}, postMessage() {},
  OffscreenCanvas: class { constructor(w, h) { this.width = w; this.height = h; } getContext() { return context(); } addEventListener() {} } };
worker.self = worker;
vm.runInNewContext(read('worker.js'), worker, { filename: 'worker.js' });
const shared = new SharedArrayBuffer(1 << 20), words = new Int32Array(shared), SCALE = 13;
Promise.resolve(worker.onmessage({ data: { kind: 'start', shared, text: new SharedArrayBuffer(1024), width: 1, height: 1 } })).catch(() => {}); // (no player.wasm here: only hz is wanted)
const setScale = (s) => { words[SCALE] = Math.max(100, Math.min(16000, Math.round(s * 1000))); }; // (player.js setScale)
check(/const v = Math\.max\(100, Math\.min\(16000, Math\.round\(s \* 1000\)\)\);/.test(read('player.js')), 'setScale rounds as this check does');
function drawn(w, h) { worker.hz.resize(w, h); return [worker.hz.canvas.width, worker.hz.canvas.height]; }

// the screen's rows a size in CSS pixels covers, from a place with any fraction: the browser keeps sizes in 1/64 pixels and
// puts both edges on whole pixels of the screen
function rows(css, ratio) {
  const size = Math.floor(css * ratio * 64 + 1e-6) / 64, seen = new Set();
  for (let k = 0; k < 64; k++) seen.add(Math.round(k / 64 + size) - Math.round(k / 64));
  return [...seen];
}
function fits(w, h, width, height, ratio, what) {
  const [W, H] = drawn(w, h), across = rows(width, ratio), down = rows(height, ratio);
  check(across.length === 1 && across[0] === W, what + ': ' + W + ' columns drawn, shown in ' + across);
  check(down.length === 1 && down[0] === H, what + ': ' + H + ' rows drawn, shown in ' + down);
}

const cards = [[1024, 680], [512, 342], [640, 480], [1040, 740], [1920, 1080], [640, 400], [333, 777]];
const ratios = [1, 1.1, 1.100000023841858, 1.25, 1.5, 1.75, 2, 2.625, 3];
for (const [w, h] of cards) for (const ratio of ratios) for (let k = 250; k <= 2600; k += 7) {
  const scale = k / 1000 + 0.0003, size = cardFit(w, h, scale, ratio), what = w + 'x' + h + ' at ' + scale + ', ratio ' + ratio;
  setScale(size.scale);
  fits(w, h, size.width, size.height, ratio, what);
  check(size.width <= w * scale + 1 / ratio && size.height <= h * scale + 1 / ratio, what + ': no larger than the room');
  check(size.width > w * scale - 3 - w / 1000 && size.height > h * scale - 3 - h / 1000, what + ': no smaller than it need be');
}
for (const ratio of ratios) for (const s of [1, 2]) { // (its own size, twice it: exactly)
  const size = cardFit(1024, 680, s, ratio);
  check(Math.abs(size.width - 1024 * s) < 1 && Math.abs(size.height - 680 * s) < 1, 'at ' + s + ', ratio ' + ratio);
  if (ratio === 1 || ratio === 2) check(size.width === 1024 * s && size.height === 680 * s && size.scale === s * ratio, 'whole at ' + s);
}
{ // larger than the worker draws (16 screen pixels a card pixel), smaller than a tenth: the window's size all the same
  const big = cardFit(64, 48, 8, 3), small = cardFit(1024, 680, 0.25, 0.25);
  check(big.scale === 16 && big.width === 512 && big.height === 384, 'past the largest scale: ' + JSON.stringify(big));
  check(small.scale === 0.1 && small.width === 256 && small.height === 170, 'under the smallest: ' + JSON.stringify(small));
}

// the page's own fit(), in the windows the cut lines were seen in
const html = read('player.html'), from = html.indexOf('  function fit() {'), to = html.indexOf('  const refit = ', from);
check(from > 0 && to > from, 'player.html has fit()');
function fitted(w, h, innerWidth, innerHeight, devicePixelRatio) {
  const card = { style: {} }, pad = { active: () => false, layout() {}, reserve: () => ({ w: 0, h: 0 }) };
  const window = { innerWidth, innerHeight, devicePixelRatio, hzPlayer: { setScale } };
  new Function('card', 'cardW', 'cardH', 'fitting', 'fitQueued', 'bar', 'msgbox', 'status', 'actionPad', 'pad', 'window', 'document', 'HyperZebraPlayer',
    html.slice(from, to) + '\nfit();')(card, w, h, true, true, { hidden: false, offsetHeight: 28, classList: { contains: () => false } },
    { style: {} }, { textContent: '' }, pad, pad, window, { documentElement: { clientWidth: innerWidth } }, page.HyperZebraPlayer);
  return [parseFloat(card.style.width), parseFloat(card.style.height)];
}
for (const ratio of [1, 1.25, 1.5, 2, 3]) for (const [iw, ih] of [[1024, 768], [1280, 900], [1058, 800], [2200, 1500], [800, 600], [390, 844]])
  fits(1024, 680, ...fitted(1024, 680, iw, ih, ratio), ratio, 'a window of ' + iw + 'x' + ih + ', ratio ' + ratio);

// what was wrong: the two sizes rounded apart (the window of 1024 x 768: 658 rows shown in 657)
setScale(990 / 1024);
let cut = false;
try { fits(1024, 680, 990, Math.round(680 * 990 / 1024), 1, 'before'); } catch (e) { cut = /658 rows drawn, shown in 657/.test(e.message); }
check(cut, 'the check sees a row left out');
console.log('The card\'s canvas is shown pixel for pixel: ' + checks + ' checks passed');
process.exit(0);
