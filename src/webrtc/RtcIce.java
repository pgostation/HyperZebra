import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One connection's ICE agent (RFC 8445, trickled: RFC 8838): finds a way for datagrams to the other side - on the same network,
 * through the routers' address translation (STUN) or over a relay (TURN over UDP) - and keeps it open. One UDP socket carries
 * all (the media and the data are bundled).
 *
 * Everything is done holding {@link #lock}: the socket's thread, the ticks, the calls of the connection (RtcPeer).
 */
final class RtcIce {
	enum State { NEW, CHECKING, CONNECTED, DISCONNECTED, FAILED, CLOSED }
	interface Listener {
		/** a candidate of this side ("candidate:…"), to be sent to the other */
		void candidate(String line);
		/** all of them are known */
		void gathered();
		void state(State s);
		/** a datagram that is not STUN, from a way that was checked */
		void data(byte[] b, int off, int len);
	}
	/** A STUN or TURN server ("stun:host:port", "turn:host:port"; the user and password are a TURN server's) */
	record Server(boolean turn, String host, int port, String user, String password) {}

	final Object lock;
	private final Listener listener;
	private final List<Server> servers;
	final String ufrag, pwd;
	private boolean controlling;
	private final long tieBreaker;
	private String remoteUfrag, remotePwd;
	private DatagramSocket socket;
	private State state = State.NEW;
	private final SecureRandom random = new SecureRandom();

	/** a way to the other side: straight from the socket, or through the relay */
	private static final class Pair {
		final InetSocketAddress remote; final Relay relay;
		long priority, nextAt, lastHeard, checkedAt;
		int tries;
		boolean valid, nominated, asked;
		Pair(InetSocketAddress remote, Relay relay) { this.remote = remote; this.relay = relay; }
	}
	private final List<Pair> pairs = new ArrayList<>();
	private Pair selected;
	private long firstValidAt, connectedAt;
	/** the checks sent and not answered, by transaction id */
	private final Map<String, Object[]> checks = new HashMap<>();
	private static final int MAX_PAIRS = 60;
	/** silence on the way in use before the connection counts as interrupted, and as lost (ms) */
	private static final int DISCONNECTED_AFTER = 6000, FAILED_AFTER = 25000;

	RtcIce(Object lock, boolean controlling, List<Server> servers, Listener listener) {
		this.lock = lock; this.controlling = controlling; this.servers = servers; this.listener = listener;
		ufrag = word(6); pwd = word(24);
		tieBreaker = random.nextLong();
	}
	private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
	private String word(int n) { StringBuilder b = new StringBuilder(); for (int i = 0; i < n; i++) b.append(LETTERS.charAt(random.nextInt(64))); return b.toString(); }

	State state() { return state; }
	private void setState(State s) {
		if (state == s || state == State.CLOSED) return;
		state = s;
		listener.state(s);
	}

	// ---------------------------------------------------------------- this side's candidates

	private int gathering;
	private final Set<String> told = new HashSet<>();

	/** Opens the socket, tells this side's candidates (the servers' as they answer) */
	void start() throws SocketException {
		socket = new DatagramSocket(null);
		try { socket.setReceiveBufferSize(1 << 20); socket.setSendBufferSize(1 << 20); } catch (SocketException ignored) {}
		socket.bind(new InetSocketAddress(0));
		Thread t = new Thread(this::receive, "hz-rtc-" + socket.getLocalPort());
		t.setDaemon(true);
		t.start();
		List<InetAddress> own = ownAddresses();
		for (int i = 0; i < own.size(); i++) tell("host", 126, 65535 - i, own.get(i), socket.getLocalPort(), null);
		gathering = 1; // (ends below, or with the last server)
		for (Server s : servers) {
			gathering++;
			Thread look = new Thread(() -> askServer(s), "hz-rtc-server");
			look.setDaemon(true);
			look.start();
		}
		gathered();
	}
	private void gathered() { if (--gathering == 0) listener.gathered(); }

	/** This computer's addresses another can use: no loopback (but when there is nothing else, or -Dhz.rtc.loopback=true: tests) */
	static List<InetAddress> ownAddresses() {
		List<InetAddress> v4 = new ArrayList<>(), v6 = new ArrayList<>();
		try {
			for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
				try { if (!n.isUp() || n.isLoopback()) continue; } catch (SocketException e) { continue; }
				for (InetAddress a : Collections.list(n.getInetAddresses())) {
					if (a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress() || a.isMulticastAddress()) continue;
					if (a instanceof Inet4Address) v4.add(a);
					else if (a instanceof Inet6Address) v6.add(a);
				}
			}
		} catch (SocketException | NullPointerException ignored) {}
		List<InetAddress> out = new ArrayList<>(v4);
		for (int i = 0; i < v6.size() && i < 4; i++) out.add(v6.get(i));
		if (out.isEmpty() || Boolean.getBoolean("hz.rtc.loopback")) out.add(InetAddress.getLoopbackAddress());
		return out;
	}

	private void tell(String type, int preference, int local, InetAddress address, int port, InetSocketAddress base) {
		String ip = plain(address), key = type + ip + port;
		if (!told.add(key)) return;
		long priority = (long) preference << 24 | (long) (local & 0xffff) << 8 | 255;
		String line = "candidate:" + Integer.toUnsignedString((type + ip).hashCode()) + " 1 udp " + priority + " " + ip + " " + port + " typ " + type;
		if (base != null) line += " raddr " + plain(base.getAddress()) + " rport " + base.getPort();
		listener.candidate(line);
	}
	private static String plain(InetAddress a) { String s = a.getHostAddress(); int scope = s.indexOf('%'); return scope < 0 ? s : s.substring(0, scope); }

	/** a STUN server asked for this side's address outside, a TURN server for a relay */
	private void askServer(Server s) {
		InetSocketAddress at = null;
		try {
			// (the socket sends to IPv4 and IPv6; a name with both: IPv4, where the translation is)
			InetAddress[] all = InetAddress.getAllByName(s.host);
			for (InetAddress a : all) if (at == null || a instanceof Inet4Address && !(at.getAddress() instanceof Inet4Address)) at = new InetSocketAddress(a, s.port);
		} catch (UnknownHostException e) { /* (no such server: without it) */ }
		synchronized (lock) {
			if (state == State.CLOSED) return;
			if (at == null) { gathered(); return; }
			asks.add(s.turn ? new Relay(at, s.user, s.password) : new Ask(at));
		}
	}

	/** A request to a server, sent until it answers or the time is over */
	private class Ask {
		final InetSocketAddress server;
		byte[] id = transaction();
		long nextAt, startedAt = now();
		int tries;
		boolean over;
		Ask(InetSocketAddress server) { this.server = server; }
		void end() { if (!over) { over = true; gathered(); } }
		void tick(long now) {
			if (over || now < nextAt) return;
			if (tries >= 6) { end(); return; }
			nextAt = now + (250L << Math.min(3, tries++));
			raw(new RtcStun(RtcStun.BINDING, RtcStun.REQUEST, id).encode(null), server);
		}
		boolean take(RtcStun m) {
			if (!java.util.Arrays.equals(id, m.id)) return false;
			if (m.is(RtcStun.BINDING, RtcStun.SUCCESS) && !over) {
				InetSocketAddress mine = m.address(RtcStun.XOR_MAPPED_ADDRESS);
				if (mine == null) mine = m.address(RtcStun.MAPPED_ADDRESS);
				if (mine != null) reflexive(mine);
			}
			end();
			return true;
		}
	}
	private final List<Ask> asks = new ArrayList<>();
	private void reflexive(InetSocketAddress mine) {
		for (InetAddress a : ownAddresses()) if (a.equals(mine.getAddress())) return; // (no translation: the host candidate is it)
		InetAddress base = ownAddresses().get(0);
		tell("srflx", 100, 65535, mine.getAddress(), mine.getPort(), new InetSocketAddress(base, socket.getLocalPort()));
	}

	/** A TURN server's allocation (RFC 8656): an address of the server whose datagrams come here and go out from there */
	private final class Relay extends Ask {
		final String user, password;
		String realm, nonce;
		InetSocketAddress relayed;
		long refreshAt;
		final Map<InetAddress, Long> permissions = new HashMap<>();
		Relay(InetSocketAddress server, String user, String password) { super(server); this.user = user == null ? "" : user; this.password = password == null ? "" : password; }
		private byte[] key() { return realm == null ? null : RtcStun.turnKey(user, realm, password); }
		private RtcStun signed(RtcStun m) { if (realm != null) m.put(RtcStun.USERNAME, user).put(RtcStun.REALM, realm).put(RtcStun.NONCE, nonce); return m; }
		@Override void tick(long now) {
			if (relayed == null) {
				if (over || now < nextAt) return;
				if (tries >= 7) { end(); return; }
				nextAt = now + (250L << Math.min(3, tries++));
				raw(signed(new RtcStun(RtcStun.ALLOCATE, RtcStun.REQUEST, id).put(RtcStun.REQUESTED_TRANSPORT, new byte[] {17, 0, 0, 0})).encode(key()), server);
				return;
			}
			if (now >= refreshAt) {
				refreshAt = now + 5000; // (until it answers)
				raw(signed(new RtcStun(RtcStun.REFRESH, RtcStun.REQUEST, id = transaction()).putInt(RtcStun.LIFETIME, 600)).encode(key()), server);
			}
			for (Map.Entry<InetAddress, Long> p : permissions.entrySet()) if (now >= p.getValue()) { p.setValue(now + 2000); permit(p.getKey()); }
		}
		/** the server lets datagrams of this address come */
		private void permit(InetAddress peer) {
			raw(signed(new RtcStun(RtcStun.CREATE_PERMISSION, RtcStun.REQUEST, permitId(peer)).putAddress(RtcStun.XOR_PEER_ADDRESS, new InetSocketAddress(peer, 0))).encode(key()), server);
		}
		private final Map<String, InetAddress> permitIds = new HashMap<>();
		private byte[] permitId(InetAddress peer) { byte[] t = transaction(); permitIds.put(hex(t), peer); return t; }
		@Override boolean take(RtcStun m) {
			if (m.method == RtcStun.CREATE_PERMISSION) {
				InetAddress peer = permitIds.remove(hex(m.id));
				if (peer == null) return false;
				if (m.kind == RtcStun.SUCCESS) permissions.put(peer, now() + 240000);
				else if (m.errorCode() == 438) { nonce = m.text(RtcStun.NONCE); permissions.put(peer, now()); }
				return true;
			}
			if (!java.util.Arrays.equals(id, m.id)) return false;
			if (m.kind == RtcStun.ERROR) {
				int code = m.errorCode();
				if ((code == 401 || code == 438) && m.has(RtcStun.NONCE) && tries < 7) { // (it says its realm and nonce at the first request)
					if (m.has(RtcStun.REALM)) realm = m.text(RtcStun.REALM);
					nonce = m.text(RtcStun.NONCE);
					id = transaction();
					nextAt = refreshAt = 0;
					if (relayed == null) tick(now());
				}
				else end();
				return true;
			}
			if (key() != null && !m.signedWith(key())) return true;
			long life = Math.max(60, m.number(RtcStun.LIFETIME, 600));
			refreshAt = now() + life * 500;
			if (m.method == RtcStun.ALLOCATE && relayed == null) {
				relayed = m.address(RtcStun.XOR_RELAYED_ADDRESS);
				if (relayed != null) {
					InetSocketAddress mine = m.address(RtcStun.XOR_MAPPED_ADDRESS);
					if (mine != null) reflexive(mine);
					tell("relay", 0, 65535, relayed.getAddress(), relayed.getPort(), mine);
					for (InetSocketAddress r : remotes.keySet()) pair(r, this, remotes.get(r));
				}
				end();
			}
			return true;
		}
		void send(byte[] b, int off, int len, InetSocketAddress to) {
			byte[] data = new byte[len];
			System.arraycopy(b, off, data, 0, len);
			raw(new RtcStun(RtcStun.SEND, RtcStun.INDICATION, transaction()).putAddress(RtcStun.XOR_PEER_ADDRESS, to).put(RtcStun.DATA_ATTR, data).encode(null), server);
		}
		void free() { if (relayed != null) raw(signed(new RtcStun(RtcStun.REFRESH, RtcStun.REQUEST, transaction()).putInt(RtcStun.LIFETIME, 0)).encode(key()), server); }
	}

	// ---------------------------------------------------------------- the other side's

	/** the other side's addresses (its candidates, and those its checks came from) and their priorities */
	private final Map<InetSocketAddress, Long> remotes = new HashMap<>();

	void remote(String ufrag, String pwd) {
		remoteUfrag = ufrag; remotePwd = pwd;
		if (state == State.NEW) setState(State.CHECKING);
		for (Pair p : pairs) p.nextAt = 0;
	}
	/** A candidate of the other side ("candidate:… 1 udp 2113937151 192.168.1.5 50000 typ host …") */
	void remoteCandidate(String line) {
		String[] w = line.trim().replaceFirst("^a=", "").replaceFirst("^candidate:", "").split("\\s+");
		if (w.length < 6 || !w[1].equals("1") || !w[2].equalsIgnoreCase("udp")) return; // (TCP candidates: not here)
		long priority;
		int port;
		try { priority = Long.parseLong(w[3]); port = Integer.parseInt(w[5]); } catch (NumberFormatException e) { return; }
		if (port <= 0 || port > 65535) return;
		String host = w[4];
		if (host.toLowerCase(Locale.ROOT).endsWith(".local")) {
			// a browser that hides its address on the network behind a name: the system asks for it (mDNS)
			Thread t = new Thread(() -> {
				InetAddress a;
				try { a = InetAddress.getByName(host); } catch (UnknownHostException e) { return; } // (its own checks come here anyway)
				synchronized (lock) { addRemote(new InetSocketAddress(a, port), priority); }
			}, "hz-rtc-name");
			t.setDaemon(true);
			t.start();
			return;
		}
		if (!host.matches("[0-9.]+|[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*")) return; // (addresses only: no other name is looked up)
		try { addRemote(new InetSocketAddress(InetAddress.getByName(host), port), priority); } catch (UnknownHostException ignored) {}
	}
	private void addRemote(InetSocketAddress a, long priority) {
		if (state == State.CLOSED || a.getAddress().isAnyLocalAddress() || a.getAddress().isMulticastAddress() || a.getAddress().isLinkLocalAddress()) return;
		if (remotes.putIfAbsent(a, priority) != null) return;
		pair(a, null, priority);
		for (Ask k : asks) if (k instanceof Relay r && r.relayed != null) pair(a, r, priority);
	}
	private Pair pair(InetSocketAddress remote, Relay relay, long remotePriority) {
		for (Pair p : pairs) if (p.relay == relay && p.remote.equals(remote)) return p;
		if (pairs.size() >= MAX_PAIRS) return null;
		Pair p = new Pair(remote, relay);
		long mine = relay != null ? 65535L << 8 | 255 : 126L << 24 | 65535L << 8 | 255;
		long g = controlling ? mine : remotePriority, d = controlling ? remotePriority : mine;
		p.priority = (Math.min(g, d) << 32) + 2 * Math.max(g, d) + (g > d ? 1 : 0);
		if (relay != null) relay.permissions.putIfAbsent(remote.getAddress(), 0L);
		pairs.add(p);
		return p;
	}

	// ---------------------------------------------------------------- the checks

	private static long now() { return System.nanoTime() / 1000000; }
	private byte[] transaction() { byte[] t = new byte[12]; random.nextBytes(t); return t; }
	static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16)); return s.toString(); }

	/** every 20 ms */
	void tick() {
		if (state == State.CLOSED || socket == null) return;
		long now = now();
		for (Ask a : new ArrayList<>(asks)) a.tick(now);
		if (remotePwd == null) return;
		int sent = 0;
		for (Pair p : pairs) {
			if (p == selected || now < p.nextAt || sent >= 3) continue;
			if (selected != null && state == State.CONNECTED) continue; // (one way is enough while it works)
			// four a second at first, then every two seconds: the other side may begin much later (a code sent by mail)
			p.nextAt = now + (p.tries < 10 ? 250 : p.tries < 25 ? 600 : 2000);
			p.tries++;
			check(p, false);
			sent++;
		}
		if (checks.size() > 400) checks.clear(); // (answers that never came)
		if (selected == null) {
			Pair best = null;
			for (Pair p : pairs) if (p.valid && (best == null || p.priority > best.priority)) best = p;
			if (best != null && controlling) {
				if (firstValidAt == 0) firstValidAt = now;
				boolean top = true;
				for (Pair p : pairs) if (p.priority > best.priority && p.tries < 3) top = false;
				// the best way known once the better ones had their chance
				if ((top || now - firstValidAt > 300) && now >= nominateAt) { nominateAt = now + 200; best.asked = true; check(best, true); }
			}
			return;
		}
		if (now >= selected.nextAt) { selected.nextAt = now + (now - selected.lastHeard > 2500 ? 500 : 2000); check(selected, controlling); }
		long silent = now - selected.lastHeard;
		if (silent > FAILED_AFTER) setState(State.FAILED);
		else if (silent > DISCONNECTED_AFTER) {
			if (state == State.CONNECTED) { setState(State.DISCONNECTED); for (Pair p : pairs) { p.tries = 0; p.nextAt = 0; } }
			// another way that answers takes over
			for (Pair p : pairs) if (p != selected && p.valid && now - p.lastHeard < 1500) { select(p); break; }
		}
	}
	private long nominateAt;

	private void check(Pair p, boolean nominate) {
		RtcStun m = new RtcStun(RtcStun.BINDING, RtcStun.REQUEST, transaction())
			.put(RtcStun.USERNAME, remoteUfrag + ":" + ufrag)
			.putInt(RtcStun.PRIORITY, (int) (110L << 24 | 65535L << 8 | 255));
		if (controlling) { m.putLong(RtcStun.ICE_CONTROLLING, tieBreaker); if (nominate) m.put(RtcStun.USE_CANDIDATE, new byte[0]); }
		else m.putLong(RtcStun.ICE_CONTROLLED, tieBreaker);
		p.checkedAt = now();
		checks.put(hex(m.id), new Object[] {p, nominate});
		send(p, m.encode(remotePwd.getBytes(StandardCharsets.UTF_8)));
	}
	private void send(Pair p, byte[] b) { if (p.relay != null) p.relay.send(b, 0, b.length, p.remote); else raw(b, p.remote); }
	private void raw(byte[] b, InetSocketAddress to) {
		try { socket.send(new DatagramPacket(b, b.length, to)); } catch (IOException | IllegalArgumentException | SecurityException ignored) {} // (no route: the check just goes unanswered)
	}

	private void select(Pair p) {
		selected = p;
		p.nextAt = now() + 1000;
		if (connectedAt == 0) connectedAt = now();
		setState(State.CONNECTED);
	}

	/** A datagram to the other side by the way in use (before one is chosen: the best that answered); false: there is none */
	boolean send(byte[] b, int off, int len) {
		Pair p = selected;
		if (p == null) for (Pair q : pairs) if (q.valid && (p == null || q.priority > p.priority)) p = q;
		if (p == null || socket == null) return false;
		if (p.relay != null) { p.relay.send(b, off, len, p.remote); return true; }
		try { socket.send(new DatagramPacket(b, off, len, p.remote)); } catch (IOException | IllegalArgumentException e) { return false; }
		return true;
	}

	private void receive() {
		byte[] b = new byte[2048];
		DatagramPacket packet = new DatagramPacket(b, b.length);
		while (true) {
			try { packet.setLength(b.length); socket.receive(packet); }
			catch (IOException e) { if (socket.isClosed()) return; continue; } // (a port unreachable of some check)
			synchronized (lock) {
				if (state == State.CLOSED) return;
				try { took(b, 0, packet.getLength(), (InetSocketAddress) packet.getSocketAddress(), null); }
				catch (RuntimeException e) { System.err.println("WebRTC: " + e); } // (a datagram made to break it must not end the thread)
			}
		}
	}

	private void took(byte[] b, int off, int len, InetSocketAddress from, Relay relay) {
		if (!RtcStun.looksLike(b, off, len)) {
			Pair p = known(from, relay);
			if (p == null || !p.valid) return; // (not from a way that was checked)
			p.lastHeard = now();
			listener.data(b, off, len);
			return;
		}
		RtcStun m = RtcStun.decode(b, off, len);
		if (m == null) return;
		if (relay == null) for (Ask a : asks) {
			if (!a.server.equals(from)) continue;
			if (m.is(RtcStun.DATA, RtcStun.INDICATION) && a instanceof Relay r) {
				InetSocketAddress peer = m.address(RtcStun.XOR_PEER_ADDRESS);
				byte[] data = m.attributes.get(RtcStun.DATA_ATTR);
				if (peer != null && data != null) took(data, 0, data.length, peer, r);
				return;
			}
			if (a.take(m)) return;
		}
		if (m.method != RtcStun.BINDING) return;
		if (m.kind == RtcStun.REQUEST) { asked(m, from, relay); return; }
		Object[] check = checks.remove(hex(m.id));
		if (check == null) return;
		Pair p = (Pair) check[0];
		if (!p.remote.equals(from) || p.relay != relay || !m.signedWith(remotePwd.getBytes(StandardCharsets.UTF_8))) return;
		if (m.kind == RtcStun.ERROR) {
			if (m.errorCode() == 487) { controlling = !controlling; p.nextAt = 0; } // (both sides led: this one follows now)
			return;
		}
		p.valid = true;
		p.lastHeard = now();
		if (controlling ? (Boolean) check[1] && selected == null : p.nominated && selected != p) select(p);
		else if (p == selected && state == State.DISCONNECTED) setState(State.CONNECTED);
	}
	private Pair known(InetSocketAddress from, Relay relay) {
		for (Pair p : pairs) if (p.relay == relay && p.remote.equals(from)) return p;
		return null;
	}

	/** The other side's check: answered, and checked from here too */
	private void asked(RtcStun m, InetSocketAddress from, Relay relay) {
		String user = m.text(RtcStun.USERNAME);
		byte[] key = pwd.getBytes(StandardCharsets.UTF_8);
		if (user == null || !user.startsWith(ufrag + ":") || !m.signedWith(key)) return;
		boolean conflict = controlling ? m.has(RtcStun.ICE_CONTROLLING) : m.has(RtcStun.ICE_CONTROLLED);
		if (conflict) {
			long theirs = m.number(controlling ? RtcStun.ICE_CONTROLLING : RtcStun.ICE_CONTROLLED, 0);
			boolean larger = Long.compareUnsigned(tieBreaker, theirs) >= 0;
			if (larger == controlling) { reply(new RtcStun(RtcStun.BINDING, RtcStun.ERROR, m.id).putError(487, "Role Conflict").encode(key), from, relay); return; }
			controlling = !controlling;
		}
		reply(new RtcStun(RtcStun.BINDING, RtcStun.SUCCESS, m.id).putAddress(RtcStun.XOR_MAPPED_ADDRESS, from).encode(key), from, relay);
		Pair p = known(from, relay);
		if (p == null) {
			long priority = m.number(RtcStun.PRIORITY, 110L << 24) & 0xffffffffL;
			remotes.putIfAbsent(from, priority);
			p = pair(from, relay, priority);
			if (p == null) return;
		}
		if (p.valid) p.lastHeard = now();
		if (m.has(RtcStun.USE_CANDIDATE) && !controlling) {
			p.nominated = true;
			if (p.valid && selected != p) { select(p); return; }
		}
		if (!p.valid && remotePwd != null && now() - p.checkedAt > 50) { p.nextAt = now() + 250; check(p, false); }
	}
	private void reply(byte[] b, InetSocketAddress to, Relay relay) { if (relay != null) relay.send(b, 0, b.length, to); else raw(b, to); }

	void close() {
		if (state == State.CLOSED) return;
		for (Ask a : asks) if (a instanceof Relay r) r.free();
		state = State.CLOSED;
		if (socket != null) socket.close();
	}
}
