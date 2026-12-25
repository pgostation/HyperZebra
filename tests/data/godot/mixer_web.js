// Kept in the page before Godot's own code (tools/godot/mixer.sh web): what it sends to the speakers is recorded too, and
// hzHeard() tells how loud the last half second of it was: dB of each of the tones of 200, 630, 2000 and 6300 Hz, and of the whole
(() => {
  const real = AudioNode.prototype.connect, recorders = new Map();
  let heard = [], rate = 0;
  function recorder(c) {
    let p = recorders.get(c);
    if (!p) {
      p = c.createScriptProcessor(4096, 2, 2);
      recorders.set(c, p);
      rate = c.sampleRate;
      p.onaudioprocess = (e) => { heard.push(e.inputBuffer.getChannelData(0).slice()); if (heard.length > 200) heard.shift(); };
      real.call(p, c.destination);
    }
    return p;
  }
  AudioNode.prototype.connect = function (d, ...a) {
    return d instanceof AudioDestinationNode ? (real.call(this, recorder(this.context)), d) : real.call(this, d, ...a);
  };
  const db = (v) => (20 * Math.log10(Math.max(1e-6, v))).toFixed(1);
  window.hzHeard = () => {
    const x = [];
    for (const b of heard.slice(-6)) x.push(...b);
    if (!x.length) return '';
    const n = Math.floor(x.length * 10 / rate) * Math.floor(rate / 10), out = [];
    for (const f of [200, 630, 2000, 6300]) {
      let c = 0, s = 0;
      for (let i = 0; i < n; i++) { const a = 2 * Math.PI * f * i / rate; c += x[i] * Math.cos(a); s += x[i] * Math.sin(a); }
      out.push(db(2 * Math.hypot(c, s) / n));
    }
    let q = 0;
    for (const v of x) q += v * v;
    out.push(db(Math.sqrt(q / x.length)));
    return out.join(' ');
  };
})();
