/*
 * HyperZebra's web player: the page's side of the "Calls & Network Play" extension (WebRTC, RTC-ja.md). The stack's scripts
 * and the room (RtcRoom, RtcPage) run in the player's worker; the RTCPeerConnections, the WebSocket to the signaling server,
 * the microphone and the others' voices are here, where the browser has them. The worker says what to do with messages
 * ({kind: "rtc", op: …}, {kind: "rtcData", …}); what happens goes back as records in a ring of shared memory, which the worker
 * reads when it wants (worker.js hzRtcTake): it never returns to its event loop, so no message could reach it.
 *
 * player.js loads this file at the first such message.
 */
"use strict";
(() => {
  // RtcPage's records: their kinds
  const SOCKET_OPEN = 1, SOCKET_TEXT = 2, SOCKET_CLOSED = 3, DESCRIPTION = 4, CANDIDATE = 5, GATHERED = 6, STATE = 7, OPEN = 8, DATA = 9, DRAINED = 10, MICROPHONE = 11, TICK = 12;
  // the shared words before the ring: written, read (bytes, going round), an event is on its way, the microphone's level,
  // then for each connection (its number & 63) the bytes that have left and its voice's level
  const WRITTEN = 0, READ = 1, TOLD = 2, MIC_LEVEL = 3, LINKS = 4;

  /** buf: the shared memory (head words, then the ring); wake: tells the worker that there is something to read */
  self.hzRtc = (buf, headWords, wake) => {
    const head = new Int32Array(buf, 0, headWords), ring = new Uint8Array(buf, headWords * 4), SIZE = ring.length;
    const utf8 = new TextEncoder();
    let waiting = [], waitingTimer = 0;

    function write(bytes) { // false: no room now
      const size = (bytes.length + 7) & ~3, w = Atomics.load(head, WRITTEN), r = Atomics.load(head, READ);
      if (((w - r) >>> 0) + size > SIZE) return false;
      let at = w >>> 0;
      const n = bytes.length, put = (b) => { ring[at % SIZE] = b; at++; };
      put(n & 255); put(n >> 8 & 255); put(n >> 16 & 255); put(n >>> 24);
      const from = at % SIZE, first = Math.min(n, SIZE - from);
      ring.set(bytes.subarray(0, first), from);
      if (first < n) ring.set(bytes.subarray(first), 0);
      Atomics.store(head, WRITTEN, (w + size) | 0);
      if (Atomics.exchange(head, TOLD, 1) === 0) wake();
      return true;
    }
    function flush() {
      waitingTimer = 0;
      let i = 0;
      while (i < waiting.length && write(waiting[i])) i++;
      waiting.splice(0, i);
      if (waiting.length && !waitingTimer) waitingTimer = setTimeout(flush, 5);
    }
    function record(kind, link, body) {
      const b = typeof body === "string" ? utf8.encode(body) : body || new Uint8Array(0), r = new Uint8Array(5 + b.length);
      r[0] = kind; r[1] = link >> 24; r[2] = link >> 16; r[3] = link >> 8; r[4] = link;
      r.set(b, 5);
      if (kind === TICK && waiting.length) return;
      if (waiting.length || !write(r)) { waiting.push(r); if (!waitingTimer) waitingTimer = setTimeout(flush, 5); }
    }

    // ---------------------------------------------------------------- the signaling server

    let socket = null;
    function connect(url) {
      disconnect();
      let s;
      try { s = new WebSocket(url); } catch (err) {
        record(SOCKET_CLOSED, 0, location.protocol === "https:" && /^ws:/.test(url) ? "insecure" : "");
        return;
      }
      socket = s;
      s.onopen = () => { if (socket === s) record(SOCKET_OPEN, 0); };
      s.onmessage = (e) => { if (socket === s && typeof e.data === "string") record(SOCKET_TEXT, 0, e.data); };
      s.onclose = () => { if (socket === s) { socket = null; record(SOCKET_CLOSED, 0, ""); } };
    }
    function disconnect() { const s = socket; socket = null; if (s) try { s.close(); } catch (e) {} }

    // ---------------------------------------------------------------- the connections

    const links = new Map();
    const slot = (link, what) => LINKS + 2 * (link & 63) + what;

    function open(m) {
      let ice = [];
      try { ice = JSON.parse(m.ice); } catch (e) {}
      let pc;
      try { pc = new RTCPeerConnection({ iceServers: ice, bundlePolicy: "max-bundle" }); }
      catch (err) { console.warn("WebRTC: " + err); try { pc = new RTCPeerConnection({ bundlePolicy: "max-bundle" }); } catch (e) { record(STATE, m.link, "failed"); return; } }
      const c = { link: m.link, pc, channels: [], opened: 0, given: 0, dropped: 0, remote: false, early: [], gathered: false, over: false, volume: 100, audio: null, voice: null, meter: null };
      links.set(m.link, c);
      Atomics.store(head, slot(m.link, 0), 0); Atomics.store(head, slot(m.link, 1), 0);
      // both channels are agreed on beforehand: 0 reliable and in order, 1 neither
      [{ negotiated: true, id: 0 }, { negotiated: true, id: 1, ordered: false, maxRetransmits: 0 }].forEach((how, i) => {
        const ch = pc.createDataChannel(i ? "hz-fast" : "hz", how);
        ch.binaryType = "arraybuffer";
        ch.onopen = () => { if (!c.over && ++c.opened === 2) record(OPEN, c.link); };
        ch.onmessage = (e) => {
          if (c.over || !(e.data instanceof ArrayBuffer)) return;
          const b = new Uint8Array(1 + e.data.byteLength);
          b[0] = i; b.set(new Uint8Array(e.data), 1);
          record(DATA, c.link, b);
        };
        ch.onclose = () => state(c, "failed");
        if (i === 0) { ch.bufferedAmountLowThreshold = 65536; ch.onbufferedamountlow = () => { gone(c); record(DRAINED, c.link); }; }
        c.channels.push(ch);
      });
      pc.onicecandidate = (e) => { if (!c.over && e.candidate && e.candidate.candidate) record(CANDIDATE, c.link, e.candidate.candidate); };
      pc.onicegatheringstatechange = () => { if (pc.iceGatheringState === "complete") gathered(c); };
      pc.onconnectionstatechange = () => state(c, pc.connectionState);
      pc.ontrack = (e) => hear(c, e);
      if (m.offer) { c.voice = pc.addTransceiver("audio", { direction: "sendrecv" }); speak(c); describe(c); }
    }
    function gathered(c) { if (c.gathered || c.over) return; c.gathered = true; record(GATHERED, c.link); }
    function state(c, s) {
      if (c.over || s === "new" || s === "connecting" || s === c.state) return;
      if (c.state === "failed" || c.state === "closed") return;
      // (before the first connection a failure is not the end: an invitation's reply may come much later - RtcRoom waits)
      if (s === "failed" && c.state === undefined && c.opened === 0) { record(STATE, c.link, s); return; }
      c.state = s;
      record(STATE, c.link, s);
    }
    async function describe(c) {
      try {
        await c.pc.setLocalDescription();
        if (c.over) return;
        const d = c.pc.localDescription;
        record(DESCRIPTION, c.link, d.type + "\n" + d.sdp);
        // (a STUN server that does not answer would keep "complete" for long; an invitation's code waits for it)
        setTimeout(() => gathered(c), 3000);
        if (c.pc.iceGatheringState === "complete") gathered(c);
      } catch (err) { if (!c.over) { console.warn("WebRTC: " + err); record(STATE, c.link, "failed"); } }
    }
    async function remote(m) {
      const c = links.get(m.link);
      if (!c) return;
      try {
        await c.pc.setRemoteDescription({ type: m.type, sdp: m.sdp });
        if (c.over) return;
        c.remote = true;
        for (const one of c.early.splice(0)) candidate(c, one);
        if (m.type === "offer") {
          c.voice = c.pc.getTransceivers().find((t) => t.receiver.track && t.receiver.track.kind === "audio") || null;
          if (c.voice) { c.voice.direction = "sendrecv"; speak(c); }
          await describe(c);
        }
      } catch (err) { if (!c.over) { console.warn("WebRTC: " + err); record(STATE, c.link, "failed"); } }
    }
    function candidate(c, line) {
      if (!c.remote) { c.early.push(line); return; }
      c.pc.addIceCandidate({ candidate: line, sdpMLineIndex: 0 }).catch(() => {}); // (one of a kind this browser does not know)
    }
    /** how many bytes have left: what was given but for what the channels still hold */
    function gone(c) { Atomics.store(head, slot(c.link, 0), (c.given - c.channels.reduce((n, ch) => n + (ch.bufferedAmount || 0), 0)) | 0); }
    function data(m) {
      const c = links.get(m.link);
      if (!c) return;
      c.given += m.data.byteLength;
      const ch = c.channels[m.channel];
      if (ch && ch.readyState === "open" && !(m.channel === 1 && ch.bufferedAmount > 65536)) try { ch.send(m.data); } catch (err) { console.warn("WebRTC: " + err); }
      gone(c);
    }
    function close(link) {
      const c = links.get(link);
      if (!c) return;
      links.delete(link);
      c.over = true;
      if (c.meter) { c.meter.end(); c.meter = null; }
      if (c.audio) { c.audio.pause(); c.audio.srcObject = null; c.audio.remove(); }
      // (what was sent last - this one leaves - goes out first)
      const last = c.channels[0] && c.channels[0].bufferedAmount ? 300 : 30;
      setTimeout(() => { try { c.pc.close(); } catch (e) {} }, last);
    }

    // ---------------------------------------------------------------- the sound

    let mic = null, micMode = "off", micAsked = 0, context = null;
    /** Measures a stream's loudness (its voice itself is played by an <audio>): null where the browser cannot */
    function meter(stream) {
      try {
        context = context || new AudioContext();
        if (context.state === "suspended") context.resume().catch(() => {});
        const source = context.createMediaStreamSource(stream), analyser = context.createAnalyser();
        analyser.fftSize = 1024;
        source.connect(analyser);
        return { analyser, end() { source.disconnect(); } };
      } catch (e) { return null; }
    }
    let samples = null;
    function loudness(m) {
      samples = samples || new Float32Array(1024);
      m.analyser.getFloatTimeDomainData(samples);
      let sum = 0;
      for (const v of samples) sum += v * v;
      // (it rises at once and falls in a third of a second: the gaps between syllables do not read as silence)
      return m.level = Math.max(percent(Math.sqrt(sum / samples.length)), (m.level || 0) - 30);
    }
    function speak(c) { if (c.voice && c.voice.sender) c.voice.sender.replaceTrack(mic ? mic.track : null).catch((err) => console.warn("WebRTC: " + err)); }
    function micEnd() {
      if (!mic) return;
      const m = mic;
      mic = null;
      for (const c of links.values()) speak(c);
      m.stream.getTracks().forEach((t) => t.stop());
      if (m.meter) m.meter.end();
      Atomics.store(head, MIC_LEVEL, 0);
    }
    async function microphone(m) {
      const asked = ++micAsked;
      micMode = m.mode;
      if (m.mode === "off") { micEnd(); record(MICROPHONE, 0, "off\n"); return; }
      if (mic && mic.headphones !== m.headphones) micEnd();
      if (!mic) {
        if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) { record(MICROPHONE, 0, "failed\ninsecure"); return; }
        let stream;
        try { stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: !m.headphones, noiseSuppression: true, autoGainControl: true } }); }
        catch (err) { if (asked === micAsked) { micMode = "off"; record(MICROPHONE, 0, (err && err.name === "NotAllowedError" ? "refused" : "failed") + "\n"); } return; }
        if (asked !== micAsked || over) { stream.getTracks().forEach((t) => t.stop()); return; }
        mic = { stream, track: stream.getAudioTracks()[0], headphones: m.headphones, meter: meter(stream) };
        const mine = mic;
        mine.track.onended = () => { if (mic === mine) { micEnd(); micMode = "off"; record(MICROPHONE, 0, "failed\n"); } };
        for (const c of links.values()) speak(c);
      }
      mic.track.enabled = micMode === "on";
      record(MICROPHONE, 0, micMode + "\n");
    }
    function hear(c, e) {
      if (c.over || e.track.kind !== "audio") return;
      c.audio = c.audio || new Audio();
      c.audio.autoplay = true;
      c.audio.srcObject = e.streams[0] || new MediaStream([e.track]);
      loud(c);
      if (c.meter) c.meter.end();
      c.meter = meter(c.audio.srcObject);
      c.audio.play().catch(() => { // (a page that was not touched yet may not sound: at the next touch)
        const again = () => { if (context) context.resume().catch(() => {}); removeEventListener("pointerup", again, true); removeEventListener("keydown", again, true); if (!c.over && c.audio) c.audio.play().catch(() => {}); };
        addEventListener("pointerup", again, true); addEventListener("keydown", again, true);
      });
    }
    function loud(c) { if (c.audio) { c.audio.volume = c.volume / 100; c.audio.muted = c.volume === 0; } }
    /** 0 to 100: 60 dB below full is 0 (as RtcAudio) */
    const percent = (v) => v <= 0.001 ? 0 : Math.round(Math.max(0, Math.min(100, (20 * Math.log10(v) + 60) * 100 / 60)));
    function levels() {
      if (context && context.state === "suspended" && navigator.userActivation && navigator.userActivation.hasBeenActive) context.resume().catch(() => {});
      Atomics.store(head, MIC_LEVEL, mic && mic.meter && micMode === "on" ? loudness(mic.meter) : 0);
      for (const c of links.values()) { Atomics.store(head, slot(c.link, 1), c.meter ? loudness(c.meter) : 0); gone(c); }
    }

    // ---------------------------------------------------------------- the worker's messages

    let ticking = 0, over = true, n = 0;
    function stop() {
      over = true;
      clearInterval(ticking); ticking = 0;
      micAsked++; micMode = "off"; micEnd();
      for (const link of [...links.keys()]) close(link);
      const s = socket; socket = null;
      if (s) setTimeout(() => { try { s.close(); } catch (e) {} }, 100); // (after the goodbye)
      waiting = [];
      if (context) { context.close().catch(() => {}); context = null; } // (a page has few of them)
    }
    addEventListener("pagehide", () => { if (!over) for (const c of links.values()) try { c.channels[0].send(new Uint8Array([7])); } catch (e) {} }); // (RtcRoom's BYE)
    return {
      message(m) {
        if (m.kind === "rtcData") { data(m); return; }
        const c = links.get(m.link);
        switch (m.op) {
          case "start": stop(); over = false; ticking = setInterval(() => { levels(); if (++n % 2 === 0) record(TICK, 0); }, 100); break;
          case "stop": stop(); break;
          case "connect": connect(m.url); break;
          case "text": if (socket && socket.readyState === WebSocket.OPEN) socket.send(m.text); break;
          case "disconnect": if (!over) disconnect(); break;
          case "open": open(m); break;
          case "remote": remote(m); break;
          case "candidate": if (c) candidate(c, m.candidate); break;
          case "close": close(m.link); break;
          case "microphone": microphone(m); break;
          case "volume": if (c) { c.volume = m.percent; loud(c); } break;
          default: break;
        }
      },
      /** (checks: the connections as they stand) */
      links, mic: () => ({ mode: micMode, on: !!mic }),
    };
  };
})();
