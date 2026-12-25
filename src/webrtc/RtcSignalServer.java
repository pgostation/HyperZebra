import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The meeting place of the rooms (hz signal; rtcHost: in the program itself): those who name the same room learn of each other
 * here and pass each other their connection descriptions; nothing else goes through it. A WebSocket (RFC 6455) at any path,
 * JSON texts (RTC-ja.md has them all), and STUN at the same port's UDP, so that each side can learn its address outside.
 * With a folder it is a web server too: an exported stack and its meeting place at one address.
 */
final class RtcSignalServer {
	static final int MAX_TEXT = 256 << 10, MAX_CONNECTIONS = 2000, PER_ADDRESS = 64;
	/** how long one whose connection broke may come back as itself */
	private static final long GRACE = 20000;

	private final ServerSocket listening;
	private final DatagramSocket stun;
	private final File web;
	private final int most;
	private final List<Map<String, Object>> ice;
	/** rtcHost: the only room there is here (null: any) */
	private final String only;
	private volatile boolean closed;
	private final AtomicInteger connections = new AtomicInteger();
	private final Map<InetAddress, Integer> perAddress = new HashMap<>();
	private final SecureRandom random = new SecureRandom();

	private static final class Room { final Map<Integer, Member> members = new TreeMap<>(); int last; }
	private static final class Member { int id; String key, name; Link link; long goneAt; }
	private final Map<String, Room> rooms = new HashMap<>();

	/** What to serve: the address to listen at (null: all), the port (0: any), TLS, a folder of web pages (null: none), how many
	 *  fit in a room, further ICE servers to tell (a TURN relay), the only room (null: any) */
	record Options(InetAddress bind, int port, javax.net.ssl.SSLContext tls, File web, int most, List<Map<String, Object>> ice, String only) {}

	RtcSignalServer(Options o) throws IOException {
		web = o.web == null ? null : o.web.getCanonicalFile();
		most = Math.max(2, o.most); ice = o.ice; only = o.only;
		listening = o.tls == null ? new ServerSocket() : o.tls.getServerSocketFactory().createServerSocket();
		listening.setReuseAddress(true);
		listening.bind(new InetSocketAddress(o.bind, o.port), 64);
		DatagramSocket u = null;
		try { u = new DatagramSocket(new InetSocketAddress(o.bind, listening.getLocalPort())); } catch (IOException e) { System.err.println("WebRTC: no STUN at UDP port " + listening.getLocalPort() + ": " + e.getMessage()); }
		stun = u;
		thread("hz-signal", this::accept);
		if (stun != null) thread("hz-signal-stun", this::answerStun);
		thread("hz-signal-watch", this::watch);
	}
	private static void thread(String name, Runnable r) { Thread t = new Thread(r, name); t.setDaemon(true); t.start(); }
	int port() { return listening.getLocalPort(); }
	void close() {
		closed = true;
		try { listening.close(); } catch (IOException ignored) {}
		if (stun != null) stun.close();
		List<Link> all = new ArrayList<>();
		synchronized (rooms) { for (Room r : rooms.values()) for (Member m : r.members.values()) if (m.link != null) all.add(m.link); rooms.clear(); }
		for (Link l : all) l.close();
	}
	boolean isClosed() { return closed; }

	// ---------------------------------------------------------------- connections

	private void accept() {
		while (!closed) {
			Socket s;
			try { s = listening.accept(); }
			catch (IOException e) { if (closed) return; try { Thread.sleep(50); } catch (InterruptedException x) { return; } continue; }
			InetAddress from = s.getInetAddress();
			boolean room;
			synchronized (perAddress) {
				int n = perAddress.getOrDefault(from, 0);
				room = connections.get() < MAX_CONNECTIONS && (n < PER_ADDRESS || from.isLoopbackAddress());
				if (room) { perAddress.put(from, n + 1); connections.incrementAndGet(); }
			}
			if (!room) { try { s.close(); } catch (IOException ignored) {} continue; }
			thread("hz-signal-" + from.getHostAddress(), () -> {
				try (s) { s.setSoTimeout(15000); s.setTcpNoDelay(true); serve(s); }
				catch (IOException | RuntimeException ignored) {}
				finally { synchronized (perAddress) { connections.decrementAndGet(); if (perAddress.merge(from, -1, Integer::sum) <= 0) perAddress.remove(from); } }
			});
		}
	}

	/** A request's head: the lines up to the empty one (null: none came) */
	private static List<String> head(InputStream in) throws IOException {
		List<String> lines = new ArrayList<>();
		ByteArrayOutputStream line = new ByteArrayOutputStream();
		for (int n = 0, c; ; n++) {
			c = in.read();
			if (c < 0) return null;
			if (n > 16384) throw new IOException("too long");
			if (c == '\r') continue;
			if (c != '\n') { line.write(c); continue; }
			if (line.size() == 0) { if (lines.isEmpty()) continue; return lines; }
			lines.add(line.toString(StandardCharsets.ISO_8859_1));
			line.reset();
		}
	}
	private void serve(Socket s) throws IOException {
		InputStream in = new BufferedInputStream(s.getInputStream());
		OutputStream out = s.getOutputStream();
		while (!closed) {
			List<String> lines = head(in);
			if (lines == null) return;
			String[] first = lines.get(0).split(" ");
			if (first.length < 2) return;
			Map<String, String> h = new HashMap<>();
			for (String l : lines.subList(1, lines.size())) { int c = l.indexOf(':'); if (c > 0) h.merge(l.substring(0, c).trim().toLowerCase(Locale.ROOT), l.substring(c + 1).trim(), (a, b) -> a + "," + b); }
			String key = h.get("sec-websocket-key");
			if (h.getOrDefault("upgrade", "").equalsIgnoreCase("websocket") && key != null) {
				String accept;
				try { accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.ISO_8859_1))); }
				catch (GeneralSecurityException e) { throw new IOException(e); }
				out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
				out.flush();
				new Link(s, in, out).run();
				return;
			}
			boolean headOnly = first[0].equals("HEAD");
			if (h.containsKey("content-length") || h.containsKey("transfer-encoding") || !headOnly && !first[0].equals("GET")) { page(out, 405, "text/plain", "Method Not Allowed".getBytes(StandardCharsets.US_ASCII), false, false); return; }
			file(out, first[1], headOnly);
			if (h.getOrDefault("connection", "").equalsIgnoreCase("close")) return;
		}
	}

	// ---------------------------------------------------------------- web pages (hz signal --web)

	private static final Map<String, String> TYPES = Map.ofEntries(
		Map.entry("html", "text/html; charset=utf-8"), Map.entry("js", "text/javascript; charset=utf-8"), Map.entry("mjs", "text/javascript; charset=utf-8"),
		Map.entry("wasm", "application/wasm"), Map.entry("json", "application/json"), Map.entry("webmanifest", "application/manifest+json"), Map.entry("css", "text/css; charset=utf-8"),
		Map.entry("txt", "text/plain; charset=utf-8"), Map.entry("xml", "application/xml"), Map.entry("po", "text/plain; charset=utf-8"), Map.entry("png", "image/png"),
		Map.entry("jpg", "image/jpeg"), Map.entry("gif", "image/gif"), Map.entry("ico", "image/x-icon"), Map.entry("svg", "image/svg+xml"),
		Map.entry("mp3", "audio/mpeg"), Map.entry("wav", "audio/wav"), Map.entry("mp4", "video/mp4"), Map.entry("mid", "audio/midi"));

	private void file(OutputStream out, String target, boolean headOnly) throws IOException {
		byte[] none = "Not Found".getBytes(StandardCharsets.US_ASCII);
		if (web == null) { page(out, 404, "text/plain", "This is a signaling server of HyperZebra.".getBytes(StandardCharsets.US_ASCII), headOnly, true); return; }
		File f;
		try { f = new File(web, URLDecoder.decode(target.replaceFirst("[?#].*$", "").replace("+", "%2B"), StandardCharsets.UTF_8)).getCanonicalFile(); }
		catch (IllegalArgumentException | IOException e) { page(out, 404, "text/plain", none, headOnly, true); return; }
		if (f.isDirectory()) f = new File(f, "index.html");
		// nothing outside the folder (../ and symbolic links), nothing hidden
		if (!f.getPath().startsWith(web.getPath() + File.separator) || f.getPath().substring(web.getPath().length()).contains(File.separator + ".") || !f.isFile()) { page(out, 404, "text/plain", none, headOnly, true); return; }
		String name = f.getName();
		page(out, 200, TYPES.getOrDefault(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT), "application/octet-stream"), Files.readAllBytes(f.toPath()), headOnly, true);
	}
	private static void page(OutputStream out, int code, String type, byte[] body, boolean headOnly, boolean again) throws IOException {
		// (cross-origin isolation: the player's shared memory needs it)
		out.write(("HTTP/1.1 " + code + (code == 200 ? " OK" : code == 404 ? " Not Found" : " Method Not Allowed") + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
			+ "\r\nCache-Control: no-cache\r\nCross-Origin-Opener-Policy: same-origin\r\nCross-Origin-Embedder-Policy: require-corp\r\nX-Content-Type-Options: nosniff\r\nConnection: " + (again ? "keep-alive" : "close") + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
		if (!headOnly) out.write(body);
		out.flush();
	}

	// ---------------------------------------------------------------- one who is connected

	private final class Link {
		final Socket socket; final InputStream in; final OutputStream out;
		final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(512);
		Room room; String roomName; Member member;
		volatile boolean over;
		/** how much it may still send now (it grows with the time) */
		double allowance = 200;
		long allowedAt = System.nanoTime();
		Link(Socket socket, InputStream in, OutputStream out) { this.socket = socket; this.in = in; this.out = out; }

		void run() throws IOException {
			Thread writer = new Thread(this::write, "hz-signal-out");
			writer.setDaemon(true);
			writer.start();
			socket.setSoTimeout(40000); // (a ping goes out every 15 seconds)
			ByteArrayOutputStream text = new ByteArrayOutputStream();
			try {
				while (!over && !closed) {
					int a = byteIn(), b = byteIn(), op = a & 15;
					long n = b & 127;
					if (n == 126) n = byteIn() << 8 | byteIn();
					else if (n == 127) { n = 0; for (int i = 0; i < 8; i++) n = n << 8 | byteIn(); }
					if ((b & 128) == 0 || (a & 0x70) != 0 || n < 0 || n + text.size() > MAX_TEXT) return;
					byte[] mask = in.readNBytes(4), body = in.readNBytes((int) n);
					if (mask.length < 4 || body.length < n) return;
					for (int i = 0; i < body.length; i++) body[i] ^= mask[i & 3];
					if (op == 8) { frame(8, body.length > 2 ? java.util.Arrays.copyOf(body, 2) : body); return; }
					if (op == 9) { frame(10, body); continue; }
					if (op == 10) continue;
					if (op != 0 && op != 1) return;
					text.write(body, 0, body.length);
					if ((a & 128) == 0) continue;
					String whole = text.toString(StandardCharsets.UTF_8);
					text.reset();
					long now = System.nanoTime();
					allowance = Math.min(200, allowance + (now - allowedAt) / 1e9 * 50) - 1;
					allowedAt = now;
					if (allowance < 0) { refuse("tooFast", "Too many messages"); return; }
					Map<String, Object> m;
					try { m = HzJson.object(whole); } catch (RuntimeException e) { m = null; }
					if (m == null) { refuse("badRequest", "Not a message of a room"); return; }
					if (!take(this, m)) return;
				}
			} finally {
				gone(this);
				over = true;
				queue.offer(new byte[0]);
				try { writer.join(2000); } catch (InterruptedException ignored) {} // (what was said last goes out before the connection closes)
			}
		}
		private int byteIn() throws IOException { int c = in.read(); if (c < 0) throw new IOException("closed"); return c; }
		void send(Map<String, Object> m) { frame(1, HzJson.write(m, false).getBytes(StandardCharsets.UTF_8)); }
		private void frame(int op, byte[] body) {
			ByteArrayOutputStream b = new ByteArrayOutputStream(body.length + 10);
			b.write(128 | op);
			if (body.length < 126) b.write(body.length);
			else if (body.length < 65536) { b.write(126); b.write(body.length >> 8); b.write(body.length); }
			else { b.write(127); for (int i = 0; i < 8; i++) b.write((int) ((long) body.length >> (56 - 8 * i))); }
			b.write(body, 0, body.length);
			if (!queue.offer(b.toByteArray())) close(); // (it takes nothing)
		}
		private void refuse(String code, String text) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("t", "error"); m.put("code", code); m.put("text", text);
			send(m);
			frame(8, new byte[] {3, (byte) 0xe8});
		}
		private void write() {
			try {
				while (true) {
					byte[] b = queue.poll(15, java.util.concurrent.TimeUnit.SECONDS);
					if (b == null) b = new byte[] {(byte) 0x89, 0};
					if (b.length == 0) break;
					out.write(b);
					if (queue.isEmpty()) out.flush();
				}
			} catch (IOException | InterruptedException ignored) {}
			try { socket.close(); } catch (IOException ignored) {}
		}
		void close() { over = true; try { socket.close(); } catch (IOException ignored) {} }
	}

	// ---------------------------------------------------------------- the rooms

	private static String text(Map<String, Object> m, String key, int most) {
		String s = HzJson.text(m, key);
		if (s == null) return "";
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < s.length() && b.length() < most; i++) b.append(s.charAt(i) < ' ' ? ' ' : s.charAt(i));
		return b.toString().trim();
	}
	private static int number(Map<String, Object> m, String key) { return m.get(key) instanceof Number n ? n.intValue() : 0; }
	private static Map<String, Object> message(String t, Object... more) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("t", t);
		for (int i = 0; i < more.length; i += 2) m.put((String) more[i], more[i + 1]);
		return m;
	}

	/** false: the connection ends */
	private boolean take(Link l, Map<String, Object> m) {
		String t = text(m, "t", 20);
		synchronized (rooms) {
			if (t.equals("join")) {
				if (l.member != null) return true;
				String name = text(m, "room", 100);
				if (number(m, "v") != 1) { l.refuse("version", "This signaling server is for another version of HyperZebra"); return false; }
				if (name.isEmpty()) { l.refuse("badRequest", "The room has no name"); return false; }
				if (only != null && !only.equalsIgnoreCase(name)) { l.refuse("noRoom", "There is no such room here"); return false; }
				Room r = rooms.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> new Room());
				int id = number(m, "id");
				String key = text(m, "key", 64);
				Member me = id > 0 ? r.members.get(id) : null;
				if (me != null && !(key.length() > 8 && MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), me.key.getBytes(StandardCharsets.UTF_8)))) me = null;
				boolean again = me != null;
				if (me == null) {
					if (r.members.size() >= most) { if (r.members.isEmpty()) rooms.remove(name.toLowerCase(Locale.ROOT)); l.refuse("roomFull", "The room is full"); return false; }
					me = new Member();
					// (a server started anew: who was in the room keeps the number, so the connections go on)
					me.id = id > 0 && id < 1_000_000 && key.length() > 8 && !r.members.containsKey(id) ? id : r.last + 1;
					r.last = Math.max(r.last, me.id);
					byte[] secret = new byte[18];
					random.nextBytes(secret);
					me.key = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
					r.members.put(me.id, me);
				}
				else if (me.link != null && me.link != l) { me.link.member = null; me.link.close(); }
				me.name = text(m, "name", 64);
				me.link = l; me.goneAt = 0;
				l.room = r; l.roomName = name.toLowerCase(Locale.ROOT); l.member = me;
				List<Object> others = new ArrayList<>();
				for (Member o : r.members.values()) if (o != me) others.add(Map.of("id", o.id, "name", o.name));
				l.send(message("joined", "id", me.id, "key", me.key, "peers", others, "stun", stun == null ? 0 : port(), "ice", ice));
				if (!again) for (Member o : r.members.values()) if (o != me && o.link != null) o.link.send(message("peer", "id", me.id, "name", me.name));
				return true;
			}
			if (l.member == null) { l.refuse("badRequest", "Join a room first"); return false; }
			if (t.equals("signal")) {
				Member to = l.room.members.get(number(m, "to"));
				if (to != null && to.link != null && m.get("data") instanceof Map<?, ?> d) to.link.send(message("signal", "from", l.member.id, "data", d));
				return true;
			}
			if (t.equals("leave")) { remove(l.roomName, l.room, l.member); l.member = null; return false; }
			return true; // (pong, and what a later version may say)
		}
	}
	/** holding rooms */
	private void remove(String name, Room r, Member m) {
		if (r.members.remove(m.id) == null) return;
		for (Member o : r.members.values()) if (o.link != null) o.link.send(message("left", "id", m.id));
		if (r.members.isEmpty()) rooms.remove(name);
	}
	private void gone(Link l) { synchronized (rooms) { if (l.member != null && l.member.link == l) { l.member.link = null; l.member.goneAt = System.nanoTime() / 1000000; } } }
	private void watch() {
		while (!closed) {
			try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
			long now = System.nanoTime() / 1000000;
			synchronized (rooms) {
				for (Map.Entry<String, Room> e : new ArrayList<>(rooms.entrySet()))
					for (Member m : new ArrayList<>(e.getValue().members.values())) if (m.link == null && now - m.goneAt > GRACE) remove(e.getKey(), e.getValue(), m);
			}
		}
	}

	/** Tells each who asks its address as seen here (STUN) */
	private void answerStun() {
		byte[] b = new byte[600];
		while (!closed) {
			try {
				DatagramPacket p = new DatagramPacket(b, b.length);
				stun.receive(p);
				RtcStun m = RtcStun.decode(b, 0, p.getLength());
				if (m == null || !m.is(RtcStun.BINDING, RtcStun.REQUEST)) continue;
				byte[] a = new RtcStun(RtcStun.BINDING, RtcStun.SUCCESS, m.id).putAddress(RtcStun.XOR_MAPPED_ADDRESS, (InetSocketAddress) p.getSocketAddress()).encode(null);
				stun.send(new DatagramPacket(a, a.length, p.getSocketAddress()));
			} catch (IOException | RuntimeException e) { if (closed) return; }
		}
	}

	/** Where others on the network reach it: "192.168.1.5:8747", a line each */
	static String addresses(int port) {
		StringBuilder b = new StringBuilder();
		for (InetAddress a : RtcIce.ownAddresses()) {
			if (!(a instanceof java.net.Inet4Address) || a.isLoopbackAddress()) continue;
			if (b.length() > 0) b.append('\n');
			b.append(a.getHostAddress()).append(':').append(port);
		}
		return b.length() > 0 ? b.toString() : "127.0.0.1:" + port;
	}
}
