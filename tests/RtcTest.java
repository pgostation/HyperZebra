import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/**
 * The WebRTC extension (Extensions.RTC, RTC-ja.md) on the JVM: the codecs and ciphers against known answers, DTLS and SCTP over a
 * network that loses, delays and doubles datagrams, two connections with each other, rooms through the signaling server
 * (late comers, large messages, the server gone and back) and by invitation codes, and the words and messages in a stack.
 *   RtcTest --web <folder> [port]   the stack of the browser check exported (tools/wasm-core/rtc-browser.cjs drives it in Chrome);
 *                                   with a port it joins the desktop's room there by itself, talks and answers (a browser nothing drives)
 *   RtcTest --peer <room> [port]    a member for that check: hosts the room, does what its input says, prints what it is told
 */
public class RtcTest {
	static int bad;
	static void ok(boolean b, String what) { if (!b || Boolean.getBoolean("hz.test.verbose")) System.out.println((b ? "ok   " : "FAIL ") + what); if (!b) bad++; }

	public static void main(String[] args) throws Exception {
		System.setProperty("hz.rtc.loopback", "true"); // (a computer on no network is enough)
		if (args.length >= 2 && args[0].equals("--web")) { web(Path.of(args[1]), args.length > 2 ? Integer.parseInt(args[2]) : 0); System.exit(0); }
		if (args.length >= 2 && args[0].equals("--peer")) { peer(args[1], args.length > 2 ? Integer.parseInt(args[2]) : 0); System.exit(0); }
		try {
			g722(); resample(); srtp(); stun(); lossy(); peers(); signal(); rooms(); words();
		} catch (Throwable t) { t.printStackTrace(); System.exit(1); }
		if (bad > 0) { System.out.println(bad + " failed"); System.exit(1); }
		System.out.println("RtcTest passed");
		System.exit(0);
	}

	// ---------------------------------------------------------------- codecs, ciphers, the network

	static double tone(short[] s, int from, int n, double hz, double rate) { double x=0,y=0; for (int i=0;i<n;i++){ double t=2*Math.PI*hz*i/rate; x+=s[from+i]*Math.cos(t); y+=s[from+i]*Math.sin(t);} return 2*Math.sqrt(x*x+y*y)/n; }
	static void g722() {
		for (double hz : new double[] {300, 1000, 3000, 5000, 6500}) {
			short[] in = new short[16000];
			for (int i = 0; i < in.length; i++) in[i] = (short) (8000 * Math.sin(2*Math.PI*hz*i/16000));
			byte[] c = new RtcG722().encode(in, 0, in.length);
			short[] out = new RtcG722().decode(c, 0, c.length);
			double g = tone(out, 4000, 8000, hz, 16000), e = 0, p = 0;
			// best delay
			double best = 1e18; int bd = 0;
			for (int d = 0; d < 40; d++) { e = 0; for (int i = 4000; i < 12000; i++) { double v = out[i+d]-in[i]; e += v*v; } if (e < best) { best = e; bd = d; } }
			for (int i = 4000; i < 12000; i++) p += in[i]*(double)in[i];
			ok(g > 7000 && g < 9000 && 10*Math.log10(p/best) > 12, "G.722 " + hz + " Hz: level " + Math.round(g) + ", SNR " + Math.round(10*Math.log10(p/best)) + " dB, delay " + bd);
		}
	}
	static void resample() {
		for (int[] r : new int[][] {{48000,16000},{16000,48000},{44100,16000}}) {
			RtcAudio.Resampler x = new RtcAudio.Resampler(r[0], r[1]);
			int n = r[0]/50, total = 0; float[] in = new float[n], out = new float[n*4+100]; short[] all = new short[r[1]*2];
			for (int k = 0; k < 50; k++) { for (int i = 0; i < n; i++) in[i] = (float)(0.5*Math.sin(2*Math.PI*1000*(k*n+i)/r[0])); int m = x.run(in, n, out); for (int i = 0; i < m; i++) all[total++] = (short)(out[i]*32767); }
			double g = tone(all, r[1]/4, r[1]/2, 1000, r[1]);
			ok(Math.abs(total - r[1]) < 200 && Math.abs(g - 16383) < 400, "resample " + r[0] + " -> " + r[1] + ": " + total + " samples, level " + Math.round(g));
		}
	}
	static byte[] hex(String s) { byte[] b = new byte[s.length()/2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2*i, 2*i+2), 16); return b; }
	static void srtp() throws Exception {
		// libsrtp's known answer (AES_CM_128_HMAC_SHA1_80)
		byte[] key = hex("E1F97A0D3E018BE0D64FA32C06DE4139"), salt = hex("0EC675AD498AFEEBB6960B3AABE6");
		byte[] plain = hex("800f1234decafbadcafebabeabababababababababababababababab");
		byte[] want = hex("800f1234decafbadcafebabe4e55dc4ce79978d88ca4d215949d2402b78d6acc99ea179b8dbb");
		byte[] got = new RtcSrtp(key, salt).protect(plain);
		ok(Arrays.equals(want, got), "SRTP as libsrtp's test vector");
		RtcSrtp r = new RtcSrtp(key, salt);
		ok(Arrays.equals(plain, r.unprotect(got, 0, got.length)) && r.unprotect(got, 0, got.length) == null, "SRTP opened, a replay is not");
		RtcSrtp s1 = new RtcSrtp(key, salt), s2 = new RtcSrtp(key, salt);
		int good = 0;
		for (int i = 0; i < 70000; i++) { byte[] p = plain.clone(); int n = 65000 + i & 0xffff; p[2] = (byte)(n>>8); p[3] = (byte) n; byte[] e = s1.protect(p); if (i % 7 == 3) continue; if (Arrays.equals(p, s2.unprotect(e, 0, e.length))) good++; }
		ok(good == 60000, "SRTP over the numbers' turn with losses: " + good);
	}
	// DTLS + SCTP over a simulated network: loss, reorder, duplicates
	static void lossy() throws Exception {
		for (double loss : new double[] {0, 0.1, 0.25}) {
			long seed = 7; Random rnd = new Random(seed);
			PriorityQueue<Object[]> net = new PriorityQueue<>((p, q) -> Long.compare((Long) p[0], (Long) q[0]));
			long[] now = {1000};
			RtcDtls.Identity ia = new RtcDtls.Identity(), ib = new RtcDtls.Identity();
			RtcDtls[] d = new RtcDtls[2]; RtcSctp[] s = new RtcSctp[2]; byte[][] keys = new byte[2][]; boolean[] open = new boolean[2]; String[] closed = new String[2];
			List<List<Integer>> got = List.of(new ArrayList<>(), new ArrayList<>()), fast = List.of(new ArrayList<>(), new ArrayList<>());
			for (int i = 0; i < 2; i++) {
				int me = i, other = 1 - i;
				RtcSctp.Listener sl = new RtcSctp.Listener() {
					public void send(byte[] p) { d[me].send(p, 0, p.length); }
					public void open() { open[me] = true; }
					public void message(int st, int pr, byte[] b) { int n = (b[0]&255)<<8|b[1]&255; boolean right = true; for (int k = 2; k < b.length; k++) if (b[k] != (byte)(n*7+k)) right = false; (st == 0 ? got : fast).get(me).add(right ? n : -1); }
					public void closed(String w) { closed[me] = "sctp " + w; }
				};
				d[i] = new RtcDtls(i == 0 ? ia : ib, i == 0, (i == 0 ? ib : ia).fingerprint(), new RtcDtls.Listener() {
					public void send(byte[] b, int n) { if (rnd.nextDouble() < loss) return; byte[] c = Arrays.copyOf(b, n); net.add(new Object[] {now[0] + 10 + rnd.nextInt(loss > 0 ? 15 : 1), other, c}); if (loss > 0 && rnd.nextDouble() < 0.05) net.add(new Object[] {now[0] + 40, other, c}); }
					public void connected(byte[] k) { keys[me] = k; s[me] = new RtcSctp(me == 0, sl); s[me].start(now[0]); }
					public void data(byte[] b, int o, int n) { if (s[me] != null) s[me].receive(b, o, n, now[0]); }
					public void closed(String w) { closed[me] = "dtls " + w; }
				});
			}
			d[0].start(now[0]);
			int sent = 0; long openAt = 0, doneAt = 0;
			for (; now[0] < 120000; now[0]++) {
				while (!net.isEmpty() && (Long) net.peek()[0] <= now[0]) { Object[] p = net.poll(); byte[] b = (byte[]) p[2]; d[(Integer) p[1]].receive(b, 0, b.length, now[0]); }
				if (now[0] % 20 == 0) for (int i = 0; i < 2; i++) { d[i].tick(now[0]); if (s[i] != null) s[i].tick(now[0]); }
				if (open[0] && open[1]) {
					if (openAt == 0) openAt = now[0];
					if (sent < 300 && now[0] % 5 == 0) { for (int i = 0; i < 2; i++) { byte[] m = new byte[2 + (sent * 97) % 16000]; m[0] = (byte)(sent>>8); m[1] = (byte) sent; for (int k = 2; k < m.length; k++) m[k] = (byte)(sent*7+k); s[i].send(0, 53, m, true); s[i].send(1, 53, Arrays.copyOf(m, Math.min(m.length, 900)), false); } sent++; }
					if (got.get(0).size() == 300 && got.get(1).size() == 300 && doneAt == 0) { doneAt = now[0]; }
					if (doneAt != 0 && now[0] > doneAt + 3000) break;
				}
			}
			boolean order = true;
			for (int i = 0; i < 2; i++) for (int k = 0; k < got.get(i).size(); k++) order &= got.get(i).get(k) == k;
			Set<Integer> f = new HashSet<>(fast.get(0));
			ok(doneAt != 0 && order && got.get(0).size() == 300 && keys[0] != null && Arrays.equals(keys[0], keys[1]) && closed[0] == null && closed[1] == null && !f.contains(-1) && f.size() == fast.get(0).size() && (loss > 0 ? f.size() > 130 && f.size() < 300 : f.size() == 300) && s[0].waiting() == 0 && s[1].waiting() == 0,
				"DTLS+SCTP, loss " + loss + ": open after " + (openAt - 1000) + " ms, all after " + (doneAt - openAt) + " ms, reliable " + got.get(0).size() + "/" + got.get(1).size() + ", fast " + fast.get(0).size() + " waiting " + s[0].waiting() + "," + s[1].waiting() + " closed " + Arrays.toString(closed));
		}
		// a wrong fingerprint is refused
		String[] why = new String[1]; RtcDtls[] d = new RtcDtls[2];
		RtcDtls.Identity x = new RtcDtls.Identity(), y = new RtcDtls.Identity();
		for (int i = 0; i < 2; i++) { int me = i; d[i] = new RtcDtls(i == 0 ? x : y, i == 0, x.fingerprint(), new RtcDtls.Listener() { public void send(byte[] b, int n) { later.add(() -> d[1-me].receive(b, 0, n, 5)); } public void connected(byte[] k) { why[0] = "CONNECTED"; } public void data(byte[] b, int o, int n) {} public void closed(String w) { if (why[0] == null) why[0] = w; } }); }
		d[0].start(1); while (!later.isEmpty()) later.poll().run();
		ok(why[0] != null && why[0].contains("not the one"), "another's certificate is refused: " + why[0]);
	}
	static final ArrayDeque<Runnable> later = new ArrayDeque<>();

	static final List<Float> heard = Collections.synchronizedList(new ArrayList<>());
	static void tone() {
		// devices: a 440 Hz tone as microphone, the loudspeaker collects
		RtcAudio.devices = new RtcAudio.Devices() {
			public RtcAudio.Input microphone() { return new RtcAudio.Input() { long n, t0 = System.nanoTime(); public int rate() { return 48000; } public boolean read(float[] to, int k) { for (int i = 0; i < k; i++) to[i] = (float)(0.3*Math.sin(2*Math.PI*440*(n++)/48000)); sleepTo(t0 + n*1000000000L/48000); return true; } public void close() {} }; }
			public RtcAudio.Output speaker() { return new RtcAudio.Output() { long n, t0 = System.nanoTime(); public int rate() { return 48000; } public void write(float[] f, int k) { for (int i = 0; i < k; i++) heard.add(f[i]); n += k; sleepTo(t0 + n*1000000000L/48000 - 60000000L); } public void close() {} }; }
		};
	}

	static void peers() throws Exception {
		tone();
		heard.clear();
		BlockingQueue<String> log = new LinkedBlockingQueue<>();
		RtcPeer[] p = new RtcPeer[2];
		RtcAudio[] au = new RtcAudio[2];
		ExecutorService ex = Executors.newSingleThreadExecutor();
		CountDownLatch open = new CountDownLatch(2);
		long[] bytes = new long[2]; int[] msgs = new int[2]; List<String> sdps = Collections.synchronizedList(new ArrayList<>());
		for (int i = 0; i < 2; i++) {
			int me = i;
			au[i] = new RtcAudio((g, m, f) -> p[me].say(g, m, f), (s, t) -> log.add("mic " + me + " " + s + " " + t));
			p[i] = new RtcPeer(i == 0, List.of(), au[i], new RtcPeer.Listener() {
				public void description(String t, String s) { sdps.add(s); ex.execute(() -> p[1-me].remote(t, s)); }
				public void candidate(String l) { ex.execute(() -> p[1-me].remoteCandidate(l)); }
				public void gathered() { log.add("gathered " + me); }
				public void state(String s) { log.add("state " + me + " " + s); }
				public void open() { log.add("open " + me); open.countDown(); }
				public void data(int c, byte[] b) { bytes[me] += b.length; msgs[me]++; }
				public void drained() {}
			});
		}
		long t = System.nanoTime();
		p[0].start();
		ScheduledExecutorService tick = Executors.newSingleThreadScheduledExecutor();
		tick.scheduleAtFixedRate(() -> { p[0].tick(); p[1].tick(); }, 20, 20, TimeUnit.MILLISECONDS);
		ok(open.await(8, TimeUnit.SECONDS), "two peers connect: " + (System.nanoTime() - t) / 1000000 + " ms " + log);
		log.clear();
		byte[] piece = new byte[16000];
		t = System.nanoTime();
		int n = 3000;
		for (int i = 0; i < n; ) { if (p[0].waiting() < 256 << 10) { p[0].send(0, piece); i++; } else Thread.sleep(1); }
		while (msgs[1] < n && System.nanoTime() - t < 30e9) Thread.sleep(2);
		double s = (System.nanoTime() - t) / 1e9;
		ok(bytes[1] == 16000L * n, "48 MB in " + String.format("%.2f", s) + " s = " + String.format("%.0f", bytes[1] / s / 1e6) + " MB/s");
		au[0].microphone("on", true);
		Thread.sleep(2500);
		au[0].microphone("off", false);
		short[] h = new short[heard.size()]; for (int i = 0; i < h.length; i++) h[i] = (short)(heard.get(i) * 32767);
		double g = h.length > 60000 ? tone(h, 30000, 24000, 440, 48000) : 0;
		ok(g > 8000 && g < 11500, "the voice arrives: level " + Math.round(g) + " of 9830, " + h.length + " samples, own level " + p[1].voice().level() + " " + log);
		p[0].close();
		Thread.sleep(300);
		ok(log.stream().anyMatch(x -> x.equals("state 1 failed") || x.equals("state 1 closed")), "the other hears the end: " + log);
		p[1].close(); tick.shutdown(); ex.shutdown();
		RtcSdp d = RtcSdp.parse("offer", sdps.get(0));
		d.candidates.add("candidate:1 1 udp 2130706431 192.168.1.5 50000 typ host");
		d.candidates.add("candidate:2 1 udp 2113937151 5d1c2f0e-8f7a-4a53-9c3e-0123456789ab.local 50001 typ host generation 0");
		d.candidates.add("candidate:3 1 udp 1677729535 2001:db8::7 50002 typ srflx raddr 0.0.0.0 rport 0");
		// Firefox's port 0 with a=bundle-only goes with the first section (its data channels never opened: taken for a refusal)
		RtcSdp firefox = RtcSdp.parse("offer", "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 109 9\r\na=mid:0\r\nm=application 0 UDP/DTLS/SCTP webrtc-datachannel\r\na=bundle-only\r\na=mid:1\r\nm=video 0 UDP/TLS/RTP/SAVPF 96\r\na=mid:2\r\n");
		ok(!firefox.media("application").refused && firefox.media("video").refused, "a=bundle-only is no refusal");
		String code = RtcSdp.code(d, 123456, 3, "たろう");
		RtcSdp.Code c = RtcSdp.decode("> こちら: " + code.substring(0, 50) + "\n " + code.substring(50) + " ");
		ok(c != null && c.name().equals("たろう") && c.guest() == 3 && c.invitation() == 123456 && c.sdp().fingerprint.equals(d.fingerprint) && c.sdp().candidates.size() == 3 && c.sdp().candidates.get(1).contains("5d1c2f0e-8f7a-4a53-9c3e-0123456789ab.local") && c.sdp().candidates.get(2).contains("2001:db8:0:0:0:0:0:7"), "invitation code of " + code.length() + " letters: " + code);
		ok(RtcSdp.decode(code.substring(0, code.length() - 3)) == null && RtcSdp.decode(code.substring(0, 60) + (code.charAt(60) == 'a' ? 'b' : 'a') + code.substring(61)) == null, "a code cut short or mistyped is refused");
	}
	static void sleepTo(long at) { long w = at - System.nanoTime(); if (w > 0) try { Thread.sleep(w / 1000000, (int)(w % 1000000)); } catch (InterruptedException e) {} }

	static void stun() throws Exception {
		// RFC 5769 2.1: a request with its username, MESSAGE-INTEGRITY and FINGERPRINT
		byte[] b = hex("000100582112a442b7e7a701bc34d686fa87dfae802200105354554e207465737420636c69656e74002400046e0001ff80290008932ff9b151263b36000600096576746a3a68367659202020000800149aeaa70cbfd8cb56781ef2b5b2d3f249c1b571a280280004e57a3bcf");
		RtcStun m = RtcStun.decode(b, 0, b.length);
		ok(m != null && m.is(RtcStun.BINDING, RtcStun.REQUEST) && m.text(RtcStun.USERNAME).equals("evtj:h6vY") && m.signedWith("VOkJxbRl1RmTxUk/WvJxBt".getBytes()) && !m.signedWith("VOkJxbRl1RmTxUk/WvJxBu".getBytes()), "STUN: RFC 5769's request");
		b = hex("0101003c2112a442b7e7a701bc34d686fa87dfae8022000b7465737420766563746f7220002000080001a147e112a643000800142b91f599fd9e90c38c7489f92af9ba53f06be7d780280004c07d4c96");
		m = RtcStun.decode(b, 0, b.length);
		ok(m != null && m.address(RtcStun.XOR_MAPPED_ADDRESS).equals(new java.net.InetSocketAddress("192.0.2.1", 32853)) && m.signedWith("VOkJxbRl1RmTxUk/WvJxBt".getBytes()), "STUN: RFC 5769's answer");
		byte[] again = new RtcStun(RtcStun.BINDING, RtcStun.SUCCESS, m.id).putAddress(RtcStun.XOR_MAPPED_ADDRESS, new java.net.InetSocketAddress("2001:db8::1", 7)).encode(new byte[] {1});
		m = RtcStun.decode(again, 0, again.length);
		ok(m != null && m.address(RtcStun.XOR_MAPPED_ADDRESS).equals(new java.net.InetSocketAddress("2001:db8::1", 7)) && m.signedWith(new byte[] {1}), "STUN: written and read again");
	}

	// ---------------------------------------------------------------- rooms

	static class One implements RtcRoom.Sink {
		final String n; final RtcRoom room; final RtcDesktop back = new RtcDesktop((v, d) -> true);
		final List<String> log = Collections.synchronizedList(new ArrayList<>());
		One(String n) { this.n = n; room = new RtcRoom(back, this); }
		void add(String s) { synchronized (log) { log.add(s.length() > 200 ? s.substring(0, 200) + "#" + s.length() : s); log.notifyAll(); } }
		public void message(String m, String... p) { add(m + " " + String.join("|", p)); }
		public void fast(String f, String m, String d) { add("fast " + f + "|" + m + "|" + d); }
		public void changed(String f, String k, String v) { add("changed " + f + "|" + k + "|" + v); }
		boolean wait(String start, int s) throws Exception { long end = System.nanoTime() + s * 1000000000L; synchronized (log) { while (log.stream().noneMatch(x -> x.startsWith(start))) { long w = (end - System.nanoTime()) / 1000000; if (w <= 0) return false; log.wait(w); } return true; } }
		String find(String start) { synchronized (log) { for (String x : log) if (x.startsWith(start)) return x; return null; } }
	}
	static boolean until(BooleanSupplier b, int s) throws Exception { long end = System.nanoTime() + s * 1000000000L; while (!b.getAsBoolean()) { if (System.nanoTime() > end) return false; Thread.sleep(5); } return true; }
	/** hz signal: its options, the pages it serves and what it does not */
	static void signal() throws Exception {
		java.io.PrintStream err = System.err;
		java.io.ByteArrayOutputStream told = new java.io.ByteArrayOutputStream();
		String[][] wrong = {{"--port", "abc"}, {"--port", "70000"}, {"--max", "1"}, {"--web", "/no/such/folder"}, {"--turn", "turn:x:3478"}, {"--turn", "http://x", "--turn-user", "u"},
			{"--turn", "turn:x:3478", "--turn-user", "u"}, {"--stun", "x"}, {"--keystore", "/no/such.p12"}, {"--nothere"}, {"--port"}};
		System.setErr(new java.io.PrintStream(told, true, "UTF-8"));
		try { for (String[] w : wrong) { told.reset(); int code = HzSignal.main(w); if (code != HzCli.USAGE || !told.toString("UTF-8").startsWith("hz signal: ")) { System.setErr(err); ok(false, "refused: " + String.join(" ", w) + ": " + code + " " + told); } } }
		finally { System.setErr(err); }
		ok(true, "hz signal: " + wrong.length + " wrong ways to call it are refused");
		Path dir = Files.createTempDirectory("hz-signal"), web = Files.createDirectories(dir.resolve("web").resolve("sub"));
		Files.writeString(dir.resolve("secret.txt"), "secret"); Files.writeString(web.resolve("a.js"), "1"); Files.writeString(web.getParent().resolve("index.html"), "<!DOCTYPE html>page"); Files.write(web.resolve("p.wasm"), new byte[300000]);
		Files.createSymbolicLink(web.resolve("out.txt"), dir.resolve("secret.txt"));
		for (boolean tls : new boolean[] {false, true}) {
			javax.net.ssl.SSLContext context = tls ? SelfSignedCertificate.context("test", List.of("localhost"), List.of(java.net.InetAddress.getLoopbackAddress())) : null;
			RtcSignalServer s = new RtcSignalServer(new RtcSignalServer.Options(java.net.InetAddress.getLoopbackAddress(), 0, context, web.getParent().toFile(), 4, List.of(), null));
			String how = tls ? " (https)" : "";
			try {
				ok(get(s, tls, "/").matches("(?s)HTTP/1.1 200 .*text/html.*<!DOCTYPE html>page"), "the folder's page" + how);
				ok(get(s, tls, "/sub/a.js").matches("(?s)HTTP/1.1 200 .*javascript.*"), "a script" + how);
				String wasm = get(s, tls, "/sub/p.wasm");
				ok(wasm.contains("application/wasm") && wasm.length() > 300000, "a large file whole" + how);
				for (String out : new String[] {"/../secret.txt", "/%2e%2e/secret.txt", "/..%2fsecret.txt", "/sub/..%5c..%5csecret.txt", "/sub/out.txt", "//" + dir + "/secret.txt", "/nothing", "/%00", "/%zz"}) {
					String r = get(s, tls, out);
					ok(!r.contains("secret\n") && !r.endsWith("secret") && r.matches("(?s)HTTP/1.1 4.*"), "not served: " + out + how + " " + r.lines().findFirst().orElse(""));
				}
			} finally { s.close(); }
		}
	}
	/** A request as it is written (no client tidies its path), and all that comes back */
	static String get(RtcSignalServer s, boolean tls, String path) throws Exception {
		javax.net.ssl.SSLContext any = javax.net.ssl.SSLContext.getInstance("TLS");
		any.init(null, new javax.net.ssl.TrustManager[] {new javax.net.ssl.X509TrustManager() {
			public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a) {}
			public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a) {}
			public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
		}}, null);
		try (java.net.Socket c = tls ? any.getSocketFactory().createSocket("127.0.0.1", s.port()) : new java.net.Socket("127.0.0.1", s.port())) {
			c.setSoTimeout(5000);
			c.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
			c.getOutputStream().flush();
			return new String(c.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1);
		}
	}
	static RtcSignalServer server(int port) throws Exception { return new RtcSignalServer(new RtcSignalServer.Options(null, port, null, null, 4, List.of(), null)); }
	static void rooms() throws Exception {
		RtcSignalServer sv = server(0);
		int port = sv.port();
		String url = "ws://127.0.0.1:" + port + "/rtc";
		One x = new One("x"), y = new One("y"), z = new One("z");
		x.room.set("score", "5");
		x.room.join("部屋", "太郎", url);
		ok(x.wait("rtcJoined 部屋", 5), "first joins " + x.log);
		y.room.join("部屋", "Hanako", url);
		ok(y.wait("rtcPeerJoined 1|太郎", 8) && x.wait("rtcPeerJoined 2|Hanako", 8), "second is connected " + x.log + y.log);
		ok(y.room.value(1, "SCORE").equals("5"), "a value set before");
		z.room.join("部屋", "", url);
		ok(z.wait("rtcPeerJoined 1", 8) && z.wait("rtcPeerJoined 2", 8) && x.wait("rtcPeerJoined 3", 8), "third, with both " + z.log);
		ok(x.room.me() == 1 && z.room.me() == 3 && z.room.host() == 1 && z.room.peers().equals(List.of(1, 2)), "ids");
		x.room.send("chat", "こんにちは", null, false);
		ok(y.wait("rtcMessage 1|chat|こんにちは", 3) && z.wait("rtcMessage 1|chat|こんにちは", 3), "to all");
		y.room.send("secret", "x", List.of(3), false);
		ok(z.wait("rtcMessage 2|secret|x", 3) && x.find("rtcMessage 2|secret") == null, "to one");
		StringBuilder big = new StringBuilder(); for (int i = 0; i < 900000; i++) big.append((char) ('a' + i % 26)); big.append("終");
		x.room.send("big", big.toString(), null, false); x.room.set("score", "7"); x.room.send("after", "", null, false);
		ok(y.wait("rtcMessage 1|after|", 10) && y.find("rtcMessage 1|big") != null && y.find("rtcMessage 1|big").endsWith("#" + ("rtcMessage 1|big|" + big).length()) && y.wait("changed 1|score|7", 3), "a large message whole and in order, a value: " + y.room.waiting(0));
		for (int i = 0; i < 20; i++) z.room.send("pos", i + ",0", null, true);
		ok(x.wait("fast 3|pos|", 3), "fast " + x.log.stream().filter(q -> q.startsWith("fast")).count());
		ok(until(() -> x.room.ping(2) >= 0, 4), "ping " + x.room.ping(2));
		x.room.leave();
		ok(y.wait("rtcPeerLeft 1|太郎", 3) && y.room.host() == 2 && z.wait("rtcPeerLeft 1", 3), "the first leaves; host is " + y.room.host());
		// the server goes: the others stay connected, and it comes again
		sv.close();
		ok(until(() -> y.room.state().equals("reconnecting"), 5), "server gone");
		y.room.send("still", "here", null, false);
		ok(z.wait("rtcMessage 2|still", 3), "they go on without it");
		sv = server(port);
		ok(until(() -> y.room.state().equals("joined") && z.room.state().equals("joined"), 20) && y.room.me() == 2 && z.room.me() == 3 && y.find("rtcPeerLeft 3") == null, "back at it as themselves: " + y.room.me() + " " + z.room.me() + y.log.subList(Math.max(0, y.log.size() - 3), y.log.size()));
		One w = new One("w"), v = new One("v"), u = new One("u");
		w.room.join("部屋", "w", url);
		ok(w.wait("rtcPeerJoined 2", 8) && w.wait("rtcPeerJoined 3", 8) && w.room.me() == 4, "another comes: " + w.room.me() + w.log);
		v.room.join("部屋", "v", url); v.wait("rtcJoined", 5);
		u.room.join("部屋", "u", url);
		ok(u.wait("rtcFailed roomFull", 5) && u.room.isOver(), "full: " + u.log);
		for (One o : List.of(y, z, w, v)) o.room.leave();
		sv.close();
		One q = new One("q");
		q.room.join("r", "q", "ws://127.0.0.1:" + port + "/rtc");
		ok(q.wait("rtcFailed noServer|127", 8), "no server: " + q.log);
		// invitations
		One h = new One("host");
		h.room.invite("Host");
		ok(h.wait("rtcInvitation ", 5), "invitation");
		String code = null; synchronized (h.log) { for (String s : h.log) if (s.startsWith("rtcInvitation ")) code = s.substring(14); }
		ok(code != null && code.startsWith("HZ1-"), "an invitation's code");
		h.room.leave();
		String[] inv = new String[2], rep = new String[2];
		One host = new One("H") { @Override public void message(String m, String... p) { super.message(m, p); if (m.equals("rtcInvitation")) { if (inv[0] == null) inv[0] = p[0]; else inv[1] = p[0]; } } };
		One guest = new One("G") { @Override public void message(String m, String... p) { super.message(m, p); if (m.equals("rtcReply")) rep[0] = p[0]; } };
		One guest2 = new One("G2") { @Override public void message(String m, String... p) { super.message(m, p); if (m.equals("rtcReply")) rep[1] = p[0]; } };
		host.room.invite("Host");
		until(() -> inv[0] != null, 5);
		guest.room.accept(RtcSdp.decode(inv[0]), "Guest");
		until(() -> rep[0] != null, 5);
		Thread.sleep(1500); // (a person carries the code)
		host.room.accept(RtcSdp.decode(rep[0]), "");
		ok(host.wait("rtcPeerJoined 2|Guest", 6) && guest.wait("rtcPeerJoined 1|Host", 6) && guest.room.me() == 2, "by codes: " + guest.log.subList(1, guest.log.size()));
		host.room.invite("Host"); until(() -> inv[1] != null, 5);
		guest2.room.accept(RtcSdp.decode(inv[1]), "G2"); until(() -> rep[1] != null, 5);
		host.room.accept(RtcSdp.decode(rep[1]), "");
		ok(host.wait("rtcPeerJoined 3|G2", 6) && guest2.room.me() == 3, "a second guest");
		host.room.send("all", "", null, false);
		ok(guest.wait("rtcMessage 1|all", 3) && guest2.wait("rtcMessage 1|all", 3), "to both");
		host.room.leave();
		ok(guest.wait("rtcLeft closed", 4) && guest.room.isOver(), "the host leaves: " + guest.log.get(guest.log.size() - 1));
	}

	// ---------------------------------------------------------------- the words in a stack

	static final String SCRIPT = """
		on rtcJoined room
		  global gLog
		  put "joined" && room & return after gLog
		end rtcJoined
		on rtcPeerJoined id, name
		  global gLog
		  put "in" && id && name && rtcGet(id, "color") & return after gLog
		end rtcPeerJoined
		on rtcPeerLeft id, name
		  global gLog
		  put "out" && id && name & return after gLog
		end rtcPeerLeft
		on rtcMessage id, name, data
		  global gLog
		  if name is "big" then put the length of data into data
		  if name is "busy" then
		    repeat with i = 1 to 2000
		      put i into x
		    end repeat
		    exit rtcMessage
		  end if
		  put "message" && id && name && data & return after gLog
		end rtcMessage
		on rtcChanged id, key, value
		  global gLog
		  put "changed" && id && key && value & return after gLog
		end rtcChanged
		on rtcFailed code, text
		  global gLog, gWhy
		  put text into gWhy
		  put "failed" && code & return after gLog
		end rtcFailed
		on rtcLeft why
		  global gLog
		  put "left" && why & return after gLog
		end rtcLeft
		on rtcInvitation code
		  global gCode
		  put code into gCode
		end rtcInvitation
		on rtcReply code
		  global gReply
		  put code into gReply
		end rtcReply
		function hzLarge
		  put "0123456789" into x
		  repeat 14 times
		    put x after x
		  end repeat
		  return x
		end hzLarge
		on trySend
		  global gWhy
		  rtcSend "chat", "x"
		  put the result into gWhy
		end trySend
		""";

	static PlayerSim sim;
	static String global(String name) { MemoryData g = TTalk.globalData; synchronized (g) { int i = g.nameList == null ? -1 : g.nameList.indexOf(name.toLowerCase(Locale.ROOT)); if (i < 0 && g.nameList != null) i = g.nameList.indexOf(name); return i < 0 ? "" : String.valueOf(g.valueList.get(i)); } }
	static String said(String line) { int d = sim.dialogs.size(); CorePlayerTest.msg(sim, line); return String.join("\n", sim.dialogs.subList(d, sim.dialogs.size())); }
	static String value(String expression) { CorePlayerTest.msg(sim, "global gValue, gLog, gWhy, gCode, gReply"); CorePlayerTest.msg(sim, "put " + expression + " into gValue"); return global("gValue"); }
	static boolean logged(String text, int seconds) throws Exception { return until(() -> { sim.turns(3); return global("gLog").contains(text); }, seconds); }

	static void words() throws Exception {
		Path folder = Files.createTempDirectory("hz-rtc").resolve("Rtc.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		// (clicks that come only while a message of the room is handled)
		java.util.ArrayDeque<int[]> meanwhile = new java.util.ArrayDeque<>();
		sim = PlayerSim.open(new PlayerSim() { @Override public int[] nextEvent() { return Rtc.telling && !meanwhile.isEmpty() ? meanwhile.poll() : super.nextEvent(); } }, folder.toString(), "en");
		OStack stack = HZ.stack();
		List<String> asked = Collections.synchronizedList(new ArrayList<>());
		boolean[] allow = {true};
		RtcWords.backendForTest = () -> new RtcDesktop((verb, detail) -> { asked.add(detail); return allow[0]; });
		// without a script the messages are nobody's, and no error
		String said = said("rtcHost \"Test Room\", \"Stack\", 0");
		ok(said.isEmpty() && Extensions.declares(stack, Extensions.RTC) && asked.equals(List.of("Test Room")), "rtcHost declares the extension and asks: " + said + stack.extensions + asked);
		ok(until(() -> { sim.turns(3); return value("rtcState()").equals("joined"); }, 5), "joined: " + value("rtcState()"));
		ok(sim.dialogs.isEmpty(), "a message without a handler is no error: " + sim.dialogs);
		stack.curCard.setScript(SCRIPT);
		CorePlayerTest.msg(sim, "global gLog, gValue, gWhy, gCode, gReply");
		CorePlayerTest.msg(sim, "put empty into gLog");
		String at = value("line 1 of rtcAddress()");
		ok(at.matches("[0-9.]+:[0-9]+"), "rtcAddress: " + at);
		One other = new One("other");
		other.room.set("color", "red");
		other.room.join("test room", "相手", RtcWords.address("127.0.0.1" + at.substring(at.indexOf(':'))));
		ok(logged("in 2 相手 red", 8), "another joins, with its value: " + global("gLog"));
		ok(value("rtcMe() & comma & rtcHostID() & comma & rtcPeers() & comma & rtcName(2) & comma & rtcName(\"me\")").equals("1,1,2,相手,Stack"), "functions: " + value("rtcMe() & comma & rtcHostID() & comma & rtcPeers() & comma & rtcName(2) & comma & rtcName(\"me\")"));
		CorePlayerTest.msg(sim, "rtcSend \"chat\", \"やあ\" & return & \"hi\"");
		ok(other.wait("rtcMessage 1|chat|やあ", 3), "rtcSend: " + other.log);
		CorePlayerTest.msg(sim, "rtcSendFast \"pos\", \"10,20\", 2");
		ok(other.wait("fast 1|pos|10,20", 3), "rtcSendFast: " + other.log);
		CorePlayerTest.msg(sim, "rtcSet \"score\", 7");
		ok(other.wait("changed 1|score|7", 3) && value("rtcGet(\"me\", \"score\")").equals("7"), "rtcSet");
		other.room.set("x", "1"); other.room.send("big", "x".repeat(200000), null, false); other.room.send("bye", "2", null, false);
		ok(logged("message 2 big 200000\nmessage 2 bye 2", 5) && global("gLog").contains("changed 2 x 1") && value("rtcGet(2, \"x\")").equals("1"), "messages in their order: " + global("gLog"));
		// a handler that asks again and again sees a new value before it ends
		CorePlayerTest.msg(sim, "put empty into gLog");
		// errors of a script
		ok(said("rtcSend").contains("rtcSend \"name\""), "usage"); 
		ok(said("get rtcPing(\"nobody\")").contains("nobody"), "an id that is none");
		ok(said("rtcSendFast \"pos\", \"" + "x".repeat(20000) + "\"").contains("16000"), "too large for fast");
		ok(said("rtcSet \"microphone\", \"on\"").contains("microphone"), "the microphone's value is its own");
		ok(value("rtcPing(99) & \"|\" & rtcGet(99, \"x\")").equals("|"), "one that is not there");
		// sound devices of this test: the microphone is refused, then given
		allow[0] = false;
		CorePlayerTest.msg(sim, "rtcMicrophone \"on\"");
		ok(logged("failed microphoneRefused", 3), "a refused microphone: " + global("gLog"));
		allow[0] = true;
		CorePlayerTest.msg(sim, "rtcMicrophone \"on\", \"headphones\"");
		ok(other.wait("changed 1|microphone|on", 3) && until(() -> { sim.turns(2); return Integer.parseInt(value("rtcLevel()")) > 60; }, 3) && until(() -> other.back.level(1) > 60, 3), "the voice goes out: " + value("rtcLevel()") + " " + other.back.level(1));
		CorePlayerTest.msg(sim, "rtcMicrophone \"mute\"");
		ok(other.wait("changed 1|microphone|mute", 3), "mute");
		CorePlayerTest.msg(sim, "rtcMicrophone \"off\"");
		ok(other.wait("changed 1|microphone|off", 3), "off");
		// a click while what another sent is handled is a click: it goes to the button when the handler has ended
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton button = (OButton) stack.curCard.partsList.get(stack.curCard.partsList.size() - 1);
		button.setScript("on mouseUp\n  global gClicks\n  add 1 to gClicks\nend mouseUp");
		CorePlayerTest.msg(sim, "global gClicks; put 0 into gClicks");
		for (int k = 1; k <= 8; k++) {
			for (int kind : new int[] {PlayerHost.DOWN, PlayerHost.UP}) meanwhile.add(new int[] {kind, button.left + button.width / 2, button.top + button.height / 2, 0, 0, 0, 1});
			other.room.send("busy", "", null, k % 2 == 0);
			String now = String.valueOf(k);
			until(() -> { sim.turns(2); return global("gClicks").equals(now); }, 3);
		}
		ok(global("gClicks").equals("8") && meanwhile.isEmpty() && !Rtc.telling, "clicks while messages are handled: " + global("gClicks") + " of 8");
		// going to another card keeps the room; the other leaves
		CorePlayerTest.msg(sim, "go next card");
		ok(value("rtcState()").equals("joined"), "another card, the same room");
		CorePlayerTest.msg(sim, "go prev card");
		other.room.leave();
		ok(logged("out 2 相手", 4), "the other leaves");
		CorePlayerTest.msg(sim, "rtcLeave");
		ok(logged("left left", 3) && value("rtcState() & rtcMe() & rtcPeers()").isEmpty(), "rtcLeave");
		CorePlayerTest.msg(sim, "trySend");
		ok(global("gWhy").equals("Not in a room"), "rtcSend in no room, the result: " + global("gWhy"));
		// no server there
		CorePlayerTest.msg(sim, "rtcJoin \"r\", \"me\", \"127.0.0.1:9\"");
		ok(logged("failed noServer", 15) && global("gWhy").contains("127.0.0.1:9"), "no server: " + global("gWhy"));
		CorePlayerTest.msg(sim, "put empty into gLog");
		ok(said("rtcJoin \"r\"").isEmpty() && logged("failed noServer", 3) && global("gWhy").contains("192.168.1.5:8747"), "no address on the desktop: refused, no script error: " + global("gWhy"));
		// the user does not allow it
		allow[0] = false;
		CorePlayerTest.msg(sim, "put empty into gLog");
		CorePlayerTest.msg(sim, "rtcJoin \"r\", \"me\", \"127.0.0.1:9\"");
		ok(logged("failed permissionDenied", 3) && value("rtcState()").isEmpty(), "not allowed: " + global("gLog"));
		allow[0] = true;
		// an invitation, from the scripts to another
		CorePlayerTest.msg(sim, "rtcInvite \"Stack\"");
		ok(until(() -> { sim.turns(2); return global("gCode").startsWith("HZ1-"); }, 6), "rtcInvitation");
		String[] reply = new String[1];
		One guest = new One("guest") { @Override public void message(String m, String... p) { super.message(m, p); if (m.equals("rtcReply")) reply[0] = p[0]; } };
		guest.room.accept(RtcSdp.decode(global("gCode")), "Guest");
		ok(until(() -> reply[0] != null, 6), "the guest's reply");
		CorePlayerTest.msg(sim, "rtcAccept \"" + reply[0] + "\"");
		ok(logged("in 2 Guest", 6), "connected by codes: " + global("gLog"));
		// the stack closes: the room is left
		OStack s = HZ.stack();
		Rtc.stackClosed(s);
		ok(guest.wait("rtcLeft closed", 4), "the stack closes: " + guest.log);
		guest.room.leave();
		// the web player without the extension declared
		Extensions.declareOnUse = false;
		try { Extensions.declare(stack, Extensions.RTC, false); ok(said("get rtcPeers()").contains(Extensions.RTC.shownName()), "undeclared in the web player"); }
		finally { Extensions.declareOnUse = true; }
		ok(Extensions.forWord("rtcJoin") == Extensions.RTC && Extensions.mentionedIn("on rtcPeerJoined id").contains(Extensions.RTC) && !Extensions.mentionedIn("rtcAnything").contains(Extensions.RTC), "the extension's words");
		ok(RtcWords.address("example.com").equals("ws://example.com:8747/rtc") && RtcWords.address("wss://a.example/x").equals("wss://a.example/x") && RtcWords.address("https://a.example").equals("wss://a.example/rtc") && RtcWords.address("[::1]:80").equals("ws://[::1]:80/rtc"), "addresses");
	}

	// ---------------------------------------------------------------- the browser check's two sides

	/** The stack of a browser nothing drives: it joins by itself, speaks, and answers what it is sent */
	static String auto(int port) {
		return """
			on openStack
			  rtcJoin "Lobby", "Auto", "127.0.0.1:%d"
			  rtcSet "color", "green"
			  rtcMicrophone "on", "headphones"
			end openStack
			on rtcMessage id, name, data
			  if name is "big" then
			    rtcSend "echo", the length of data & comma & rtcPing(id) & comma & rtcLevel(id)
			    rtcSend "large", hzLarge()
			  else if name is "pos" then rtcSendFast "echo", data
			  else rtcSend "echo", data
			end rtcMessage
			on rtcFailed code, text
			  rtcSend "failed", code && text
			end rtcFailed
			""".formatted(port) + SCRIPT.substring(SCRIPT.indexOf("function hzLarge"), SCRIPT.indexOf("on trySend"));
	}

	static void web(Path out, int port) throws Exception {
		Path dir = Files.createTempDirectory("hz-rtc-web");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), dir.resolve("Rtc.hzb"));
		PlayerSim.open(dir.resolve("Rtc.hzb").toString());
		OStack stack = HZ.stack();
		stack.setScript(port > 0 ? auto(port) : SCRIPT);
		Extensions.declare(stack, Extensions.RTC, true);
		stack.changed = true;
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		if (!stack.saveXML.saveStackNow()) throw new IllegalStateException("not saved");
		WebExport.export(stack, new java.io.File("build/wasm-core/web-player"), out.toFile());
		System.out.println("exported " + stack.width + "x" + stack.height);
	}

	/** Hosts the room on a free port ("port n"), then: send name text | fast name text | set key value | big n | mic on|off |
	 *  level id | accept code | join url room | leave */
	static void peer(String room, int port) throws Exception {
		tone();
		RtcSignalServer server = server(port);
		System.out.println("port " + server.port());
		One[] me = {peerOne()};
		me[0].room.join(room, "Java", "ws://127.0.0.1:" + server.port() + "/rtc");
		java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
		for (String line; (line = in.readLine()) != null; ) {
			String[] w = line.split(" ", 3);
			switch (w[0]) {
				case "send" -> me[0].room.send(w[1], w.length > 2 ? w[2] : "", null, false);
				case "fast" -> me[0].room.send(w[1], w[2], null, true);
				case "set" -> me[0].room.set(w[1], w[2]);
				case "big" -> me[0].room.send("big", "é".repeat(Integer.parseInt(w[1])), null, false);
				case "mic" -> me[0].room.microphone(w[1], true);
				case "level" -> System.out.println("level " + me[0].room.level(Integer.parseInt(w[1])) + " ping " + me[0].room.ping(Integer.parseInt(w[1])) + " waiting " + me[0].room.waiting(0));
				case "accept" -> { me[0].room.leave(); me[0] = peerOne(); me[0].room.accept(RtcSdp.decode(w[1]), "Java"); }
				case "invite" -> { me[0].room.leave(); me[0] = peerOne(); me[0].room.invite("Java"); }
				case "reply" -> me[0].room.accept(RtcSdp.decode(w[1]), "");
				case "server" -> { server.close(); if (w[1].equals("on")) server = server(server.port()); System.out.println("server " + w[1]); }
				case "leave" -> me[0].room.leave();
				default -> System.out.println("?");
			}
		}
	}
	static One peerOne() { return new One("peer") { @Override void add(String s) { super.add(s); System.out.println(s.replace("\n", "\\n")); } }; }
}
