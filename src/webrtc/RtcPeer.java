import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * One connection of the desktop's (as a browser's RTCPeerConnection): a way through the network (RtcIce), locked (RtcDtls),
 * with the two data channels (RtcSctp) and the voice (RtcSrtp, RtcAudio) in it. Everything of it is done holding one lock;
 * what it tells is told holding it (RtcDesktop puts it in a queue).
 */
final class RtcPeer implements RtcIce.Listener {
	interface Listener {
		void description(String type, String sdp);
		void candidate(String line);
		void gathered();
		void state(String state);
		void open();
		void data(int channel, byte[] data);
		void drained();
	}
	private final Object lock = new Object();
	private final Listener listener;
	private final boolean offer;
	private final RtcIce ice;
	private final RtcDtls.Identity me;
	private RtcDtls dtls;
	private RtcSctp sctp;
	private RtcSrtp sealer, opener;
	private RtcSdp remote;
	private boolean dtlsClient, over, connected, full;
	private final long ssrc;
	private final RtcAudio.Voice voice;
	private final RtcAudio audio;

	RtcPeer(boolean offer, List<RtcIce.Server> servers, RtcAudio audio, Listener listener) throws IOException {
		this.offer = offer; this.listener = listener; this.audio = audio;
		try { me = new RtcDtls.Identity(); } catch (GeneralSecurityException e) { throw new IOException(e); }
		ssrc = new SecureRandom().nextInt() & 0xffffffffL | 1;
		voice = audio == null ? null : audio.voice();
		ice = new RtcIce(lock, offer, servers, this);
	}
	/** Makes the offer (the candidates follow) */
	void start() throws IOException {
		synchronized (lock) {
			if (!offer || over) return;
			RtcSdp d = mine("offer", "actpass");
			d.media.add(RtcSdp.voice("0", ssrc, "9 G722/8000", "0 PCMU/8000"));
			d.media.add(RtcSdp.channels("1"));
			listener.description("offer", d.write());
			ice.start();
		}
	}
	private RtcSdp mine(String type, String setup) {
		RtcSdp d = new RtcSdp(type);
		d.ufrag = ice.ufrag; d.pwd = ice.pwd; d.setup = setup;
		try { d.fingerprint = me.fingerprint(); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
		return d;
	}

	private int wide = -1, narrow = -1;

	void remote(String type, String sdp) {
		synchronized (lock) {
			if (over || remote != null || type.equals("offer") == offer) return;
			RtcSdp d = RtcSdp.parse(type, sdp);
			if (d.ufrag.isEmpty() || d.pwd.isEmpty() || d.fingerprint.isEmpty() || d.media("application") == null || d.media("application").refused) { listener.state("failed"); return; }
			remote = d;
			RtcSdp.Media sound = d.media("audio");
			if (sound != null && !sound.refused) { wide = sound.payload("G722/8000"); narrow = sound.payload("PCMU/8000"); }
			if (!offer) {
				dtlsClient = !d.setup.equals("active");
				RtcSdp a = mine("answer", dtlsClient ? "active" : "passive");
				boolean one = false;
				for (RtcSdp.Media m : d.media) {
					if (m.kind.equals("audio") && !one && (wide >= 0 || narrow >= 0) && !m.refused) {
						one = true;
						RtcSdp.Media v = wide < 0 ? RtcSdp.voice(m.mid, ssrc, narrow + " PCMU/8000") : narrow < 0 ? RtcSdp.voice(m.mid, ssrc, wide + " G722/8000") : RtcSdp.voice(m.mid, ssrc, wide + " G722/8000", narrow + " PCMU/8000");
						v.protocol = m.protocol;
						a.media.add(v);
					}
					else if (m.kind.equals("application") && !m.refused) { RtcSdp.Media c = RtcSdp.channels(m.mid); c.protocol = m.protocol; a.media.add(c); }
					else { RtcSdp.Media no = new RtcSdp.Media(); no.kind = m.kind; no.mid = m.mid; no.protocol = m.protocol; no.formats.addAll(m.formats.isEmpty() ? List.of("0") : m.formats); no.refused = true; a.media.add(no); } // (a picture, say: not here yet)
				}
				listener.description("answer", a.write());
				try { ice.start(); } catch (IOException e) { listener.state("failed"); return; }
			}
			else dtlsClient = d.setup.equals("passive");
			dtls = new RtcDtls(me, dtlsClient, d.fingerprint, locked);
			ice.remote(d.ufrag, d.pwd);
			for (String c : d.candidates) ice.remoteCandidate(c);
		}
	}
	/** a candidate of the other side */
	void remoteCandidate(String line) { synchronized (lock) { if (!over && line.toLowerCase(Locale.ROOT).contains("candidate:")) ice.remoteCandidate(line); } }

	void send(int channel, byte[] data) {
		synchronized (lock) {
			if (over || sctp == null) return;
			sctp.send(channel, 53, data, channel == RtcBackend.RELIABLE); // (53: binary)
			if (sctp.waiting() > 64 << 10) full = true;
		}
	}
	long waiting() { synchronized (lock) { return sctp == null ? 0 : sctp.waiting(); } }
	RtcAudio.Voice voice() { return voice; }

	void close() {
		synchronized (lock) {
			if (over) return;
			over = true;
			if (sctp != null) sctp.close();
			if (dtls != null) dtls.close();
			ice.close();
			if (voice != null) audio.remove(voice);
		}
	}
	private void failed() { if (over) return; close(); listener.state("failed"); }

	private static long now() { return System.nanoTime() / 1000000; }
	/** every 20 ms */
	void tick() {
		synchronized (lock) {
			if (over) return;
			long now = now();
			ice.tick();
			if (dtls != null) { if (ice.state() == RtcIce.State.CONNECTED) dtls.start(now); dtls.tick(now); }
			if (sctp != null) { sctp.tick(now); roomAgain(); }
			if (sealer != null && now >= reportAt) { reportAt = now + 2500; report(); }
		}
	}
	private void roomAgain() { if (full && sctp != null && sctp.waiting() < 32 << 10) { full = false; listener.drained(); } }

	// ---------------------------------------------------------------- the layers' calls (holding the lock)

	@Override public void candidate(String line) { if (!over) listener.candidate(line); }
	@Override public void gathered() { if (!over) listener.gathered(); }
	@Override public void state(RtcIce.State s) {
		if (over) return;
		switch (s) {
			case CONNECTED: if (dtls != null) dtls.start(now()); if (connected) listener.state("connected"); break;
			case DISCONNECTED: if (connected) listener.state("disconnected"); break;
			case FAILED: failed(); break;
			default: break;
		}
	}
	@Override public void data(byte[] b, int off, int len) {
		if (over || len < 1 || dtls == null) return;
		int first = b[off] & 0xff;
		if (first >= 20 && first < 64) { dtls.receive(b, off, len, now()); return; }
		if (first >= 128 && first < 192 && opener != null && len > 12) {
			int type = b[off + 1] & 0xff;
			if (type >= 192 && type < 224) return; // (the other's reports on the voice: nothing here depends on them)
			try { heard(opener.unprotect(b, off, len)); } catch (GeneralSecurityException e) { failed(); }
		}
	}
	private final RtcDtls.Listener locked = new RtcDtls.Listener() {
		@Override public void send(byte[] datagram, int length) { ice.send(datagram, 0, length); }
		@Override public void connected(byte[] keys) {
			if (over) return;
			if (keys != null) try {
				RtcSrtp client = new RtcSrtp(Arrays.copyOfRange(keys, 0, 16), Arrays.copyOfRange(keys, 32, 46)), server = new RtcSrtp(Arrays.copyOfRange(keys, 16, 32), Arrays.copyOfRange(keys, 46, 60));
				sealer = dtlsClient ? client : server;
				opener = dtlsClient ? server : client;
				reportAt = now() + 1000;
			} catch (GeneralSecurityException e) { failed(); return; }
			connected = true;
			listener.state("connected");
			sctp = new RtcSctp(dtlsClient, channels);
			sctp.start(now());
		}
		@Override public void data(byte[] b, int off, int len) { if (sctp != null && !over) { sctp.receive(b, off, len, now()); roomAgain(); } }
		@Override public void closed(String why) { if (!over && !why.isEmpty()) System.err.println("WebRTC: " + why); failed(); }
	};
	private final RtcSctp.Listener channels = new RtcSctp.Listener() {
		@Override public void send(byte[] packet) { dtls.send(packet, 0, packet.length); }
		@Override public void open() { listener.open(); }
		@Override public void message(int stream, int protocol, byte[] data) { if (protocol == 53 && (stream == 0 || stream == 1)) listener.data(stream, data); }
		@Override public void closed(String why) { failed(); }
	};

	// ---------------------------------------------------------------- the voice

	private int number = new SecureRandom().nextInt() & 0x7fff, heardFrom, highest = -1, rounds, lost, received, firstNumber;
	private long reportAt, lastFrame = -2, packets, octets, clock;

	private static void put32(byte[] b, int at, long v) { b[at] = (byte) (v >> 24); b[at + 1] = (byte) (v >> 16); b[at + 2] = (byte) (v >> 8); b[at + 3] = (byte) v; }

	/** A frame of this side's microphone, sent when the other takes it */
	void say(byte[] g722, byte[] muLaw, long frame) {
		synchronized (lock) {
			if (over || sealer == null || wide < 0 && narrow < 0) return;
			byte[] voice = wide >= 0 ? g722 : muLaw, p = new byte[12 + voice.length];
			p[0] = (byte) 0x80;
			p[1] = (byte) ((wide >= 0 ? wide : narrow) | (frame != lastFrame + 1 ? 0x80 : 0)); // (the first after a silence is marked)
			if (frame < lastFrame) clock += (lastFrame + 1) * 160;
			lastFrame = frame;
			number = number + 1 & 0xffff;
			p[2] = (byte) (number >> 8); p[3] = (byte) number;
			put32(p, 4, clock + frame * 160);
			put32(p, 8, ssrc);
			System.arraycopy(voice, 0, p, 12, voice.length);
			packets++; octets += voice.length;
			try { byte[] sealed = sealer.protect(p); ice.send(sealed, 0, sealed.length); } catch (GeneralSecurityException e) { failed(); }
		}
	}
	private void heard(byte[] p) {
		if (p == null || voice == null) return;
		int payload = p[1] & 0x7f, at = RtcSrtp.payloadAt(p, 0, p.length), end = p.length;
		if ((p[0] & 0x20) != 0) end -= p[end - 1] & 0xff;
		if (at < 0 || end <= at || payload != wide && payload != narrow) return;
		int n = (p[2] & 0xff) << 8 | p[3] & 0xff;
		heardFrom = (p[8] & 0xff) << 24 | (p[9] & 0xff) << 16 | (p[10] & 0xff) << 8 | p[11] & 0xff;
		if (highest < 0) { highest = firstNumber = n; }
		else if ((n - highest & 0xffff) < 0x8000) { if (n < highest) rounds++; highest = n; }
		received++;
		voice.receive(n, payload == wide, p, at, end - at);
	}
	/** What went out and what came in (RTCP): every side has it, and a browser expects it */
	private void report() {
		boolean sent = packets > 0, came = highest >= 0;
		int blocks = came ? 1 : 0, head = (sent ? 28 : 8) + 24 * blocks;
		byte[] name = "hz".getBytes(java.nio.charset.StandardCharsets.US_ASCII), p = new byte[head + 16];
		p[0] = (byte) (0x80 | blocks); p[1] = (byte) (sent ? 200 : 201);
		p[3] = (byte) (head / 4 - 1);
		put32(p, 4, ssrc);
		int at = 8;
		if (sent) {
			long ms = System.currentTimeMillis();
			put32(p, 8, ms / 1000 + 2208988800L); put32(p, 12, (ms % 1000 << 32) / 1000);
			put32(p, 16, clock + lastFrame * 160); put32(p, 20, packets); put32(p, 24, octets);
			at = 28;
		}
		if (came) {
			put32(p, at, heardFrom);
			lost = Math.max(0, rounds * 65536 + highest - firstNumber + 1 - received);
			put32(p, at + 4, Math.min(lost, 0x7fffff)); // (the share lost since the last report: left 0)
			put32(p, at + 8, rounds * 65536L + highest);
		}
		p[head] = (byte) 0x81; p[head + 1] = (byte) 202; p[head + 3] = 3; // SDES: the name
		put32(p, head + 4, ssrc);
		p[head + 8] = 1; p[head + 9] = (byte) name.length;
		System.arraycopy(name, 0, p, head + 10, name.length);
		try { byte[] sealed = sealer.protectControl(p); ice.send(sealed, 0, sealed.length); } catch (GeneralSecurityException e) { failed(); }
	}
}
