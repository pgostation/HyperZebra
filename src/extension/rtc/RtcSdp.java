import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A connection's description (SDP, RFC 8866, as JSEP has it): read for what a connection of ours needs, written for the
 * desktop's connections, and packed into an invitation code (rtcInvite) that a person can send by mail or chat, from which the
 * other side writes an equal description.
 */
final class RtcSdp {
	/** a section: "audio" or "application", its mid, and what it offers */
	static final class Media {
		String kind = "", mid = "", protocol = "", direction = "sendrecv";
		final List<String> formats = new ArrayList<>();
		/** "111 opus/48000/2" */
		final List<String> maps = new ArrayList<>();
		long ssrc;
		boolean refused;
		/** the payload number of a codec ("G722/8000"), -1: not there */
		int payload(String codec) {
			for (String m : maps) {
				int space = m.indexOf(' ');
				if (space > 0 && m.substring(space + 1).toUpperCase(Locale.ROOT).startsWith(codec.toUpperCase(Locale.ROOT)))
					try { return Integer.parseInt(m.substring(0, space)); } catch (NumberFormatException e) { return -1; }
			}
			// (the numbers every side knows)
			if (codec.equalsIgnoreCase("G722/8000") && formats.contains("9")) return 9;
			if (codec.equalsIgnoreCase("PCMU/8000") && formats.contains("0")) return 0;
			return -1;
		}
	}
	final String type;
	String ufrag = "", pwd = "", fingerprint = "", setup = "";
	final List<Media> media = new ArrayList<>();
	final List<String> candidates = new ArrayList<>();

	RtcSdp(String type) { this.type = type; }

	static RtcSdp parse(String type, String sdp) {
		RtcSdp d = new RtcSdp(type);
		Media m = null;
		for (String raw : sdp.split("\n")) {
			String line = raw.trim();
			if (line.startsWith("m=")) {
				m = new Media();
				String[] w = line.substring(2).split(" +");
				m.kind = w[0];
				m.refused = w.length > 1 && w[1].equals("0"); // (but for a=bundle-only below)
				if (w.length > 2) m.protocol = w[2];
				for (int i = 3; i < w.length; i++) m.formats.add(w[i]);
				d.media.add(m);
			}
			if (!line.startsWith("a=")) continue;
			int colon = line.indexOf(':');
			String name = colon < 0 ? line.substring(2) : line.substring(2, colon), value = colon < 0 ? "" : line.substring(colon + 1).trim();
			switch (name) { // (bundled: the first section's are everyone's)
				case "ice-ufrag": if (d.ufrag.isEmpty()) d.ufrag = value; break;
				case "ice-pwd": if (d.pwd.isEmpty()) d.pwd = value; break;
				case "fingerprint": if (d.fingerprint.isEmpty() || value.toLowerCase(Locale.ROOT).startsWith("sha-256 ") && !d.fingerprint.toLowerCase(Locale.ROOT).startsWith("sha-256 ")) d.fingerprint = value; break;
				case "setup": if (d.setup.isEmpty()) d.setup = value; break;
				case "candidate": if (!d.candidates.contains(line.substring(2))) d.candidates.add(line.substring(2)); break;
				case "mid": if (m != null) m.mid = value; break;
				case "bundle-only": if (m != null) m.refused = false; break; // (Firefox: port 0 as it goes with the first section, no refusal)
				case "rtpmap": if (m != null) m.maps.add(value); break;
				case "sendrecv": case "sendonly": case "recvonly": case "inactive": if (m != null) m.direction = name; break;
				case "ssrc": if (m != null && m.ssrc == 0) try { m.ssrc = Long.parseLong(value.split(" ")[0]); } catch (NumberFormatException ignored) {} break;
				default: break;
			}
		}
		return d;
	}
	Media media(String kind) { for (Media m : media) if (m.kind.equals(kind)) return m; return null; }

	/** The description as a text */
	String write() {
		StringBuilder b = new StringBuilder("v=0\r\no=- 4611686018427387904 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\na=group:BUNDLE");
		for (Media m : media) if (!m.refused) b.append(' ').append(m.mid);
		b.append("\r\na=msid-semantic: WMS hz\r\n");
		boolean first = true;
		for (Media m : media) {
			b.append("m=").append(m.kind).append(m.refused ? " 0 " : " 9 ").append(m.protocol).append(' ').append(String.join(" ", m.formats)).append("\r\nc=IN IP4 0.0.0.0\r\n");
			if (m.refused) { b.append("a=mid:").append(m.mid).append("\r\na=inactive\r\n"); continue; }
			if (m.kind.equals("audio")) b.append("a=rtcp:9 IN IP4 0.0.0.0\r\n");
			if (first) for (String c : candidates) b.append("a=").append(c).append("\r\n");
			first = false;
			b.append("a=ice-ufrag:").append(ufrag).append("\r\na=ice-pwd:").append(pwd).append("\r\na=ice-options:trickle\r\na=fingerprint:").append(fingerprint)
				.append("\r\na=setup:").append(setup).append("\r\na=mid:").append(m.mid).append("\r\n");
			if (m.kind.equals("audio")) {
				b.append("a=").append(m.direction).append("\r\na=msid:hz voice\r\na=rtcp-mux\r\n");
				for (String map : m.maps) b.append("a=rtpmap:").append(map).append("\r\n");
				for (String map : m.maps) if (map.contains("opus/")) b.append("a=fmtp:").append(map, 0, map.indexOf(' ')).append(" minptime=10;useinbandfec=1\r\n");
				if (m.ssrc != 0) b.append("a=ssrc:").append(m.ssrc).append(" cname:hz\r\na=ssrc:").append(m.ssrc).append(" msid:hz voice\r\n");
			}
			else b.append("a=sctp-port:5000\r\na=max-message-size:262144\r\n");
		}
		return b.toString();
	}

	static Media voice(String mid, long ssrc, String... maps) {
		Media m = new Media();
		m.kind = "audio"; m.mid = mid; m.protocol = "UDP/TLS/RTP/SAVPF"; m.ssrc = ssrc;
		for (String map : maps) { m.maps.add(map); m.formats.add(map.substring(0, map.indexOf(' '))); }
		return m;
	}
	static Media channels(String mid) {
		Media m = new Media();
		m.kind = "application"; m.mid = mid; m.protocol = "UDP/DTLS/SCTP"; m.formats.add("webrtc-datachannel");
		return m;
	}

	// ---------------------------------------------------------------- invitation codes

	/** What a code says besides the description: which invitation, the maker's name, and the number it gives the guest */
	record Code(RtcSdp sdp, int invitation, int guest, String name) {}
	private static final String MARK = "HZ1-";
	private static final String[] CODECS = {"opus/48000/2", "G722/8000", "PCMU/8000"};

	/**
	 * The code of a description whose candidates are all known. In bytes: the kind (offer, answer; who begins DTLS), the
	 * invitation and the guest's number, the fragment, the password, the fingerprint (SHA-256), the voice's source number, the
	 * payload numbers of Opus, G.722 and PCMU, the candidates (UDP ones) and the name; in the letters of URLs.
	 */
	static String code(RtcSdp d, int invitation, int guest, String name) {
		Bytes b = new Bytes();
		b.put(d.type.equals("offer") ? 1 : d.setup.equals("passive") ? 3 : 2);
		b.put32(invitation); b.put(guest);
		b.text(d.ufrag); b.text(d.pwd);
		String hex = d.fingerprint.substring(d.fingerprint.indexOf(' ') + 1).replace(":", "").trim();
		for (int i = 0; i < 32; i++) b.put(Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16));
		Media voice = d.media("audio");
		b.put32(voice == null ? 0 : (int) voice.ssrc);
		for (String codec : CODECS) b.put(voice == null ? 255 : voice.payload(codec) & 255);
		List<byte[]> all = new ArrayList<>();
		for (String c : d.candidates) { byte[] one = candidate(c); if (one != null && all.size() < 12) all.add(one); }
		b.put(all.size());
		for (byte[] c : all) b.put(c);
		b.text(name.length() > 40 ? name.substring(0, 40) : name);
		int sum = 0;
		for (int i = 0; i < b.n; i++) sum = sum * 31 + b.b[i] & 0xffff;
		b.put(sum >> 8); b.put(sum);
		return MARK + letters(b.b, b.n);
	}
	private static byte[] candidate(String line) {
		String[] w = line.replaceFirst("^candidate:", "").split(" +");
		if (w.length < 8 || !w[2].equalsIgnoreCase("udp") || !w[1].equals("1")) return null;
		int type = List.of("host", "srflx", "prflx", "relay").indexOf(w[7]), port;
		try { port = Integer.parseInt(w[5]); } catch (NumberFormatException e) { return null; }
		Bytes b = new Bytes();
		String at = w[4].toLowerCase(Locale.ROOT);
		if (type < 0) return null;
		if (at.endsWith(".local")) {
			String id = at.substring(0, at.length() - 6).replace("-", "");
			if (!id.matches("[0-9a-f]{32}")) return null;
			b.put(type | 8);
			for (int i = 0; i < 32; i += 2) b.put(Integer.parseInt(id.substring(i, i + 2), 16));
		}
		else if (at.matches("[0-9]+(\\.[0-9]+){3}")) { b.put(type); for (String n : at.split("\\.")) b.put(Integer.parseInt(n)); }
		else if (at.indexOf(':') >= 0) { b.put(type | 4); int[] groups = v6(at); if (groups == null) return null; for (int g : groups) { b.put(g >> 8); b.put(g); } }
		else return null;
		b.put(port >> 8); b.put(port);
		return java.util.Arrays.copyOf(b.b, b.n);
	}
	private static int[] v6(String at) {
		int[] out = new int[8];
		int gap = at.indexOf("::");
		String[] head = (gap < 0 ? at : at.substring(0, gap)).split(":"), tail = gap < 0 ? new String[0] : at.substring(gap + 2).split(":");
		try {
			int n = 0;
			for (String h : head) if (!h.isEmpty()) out[n++] = Integer.parseInt(h, 16);
			if (gap < 0) return n == 8 ? out : null;
			int k = 0;
			for (String t : tail) if (!t.isEmpty()) k++;
			n = 8 - k;
			for (String t : tail) if (!t.isEmpty()) out[n++] = Integer.parseInt(t, 16);
			return out;
		} catch (RuntimeException e) { return null; }
	}

	/** The code read (spaces and line ends in it do not matter), null when it is none or was cut short */
	static Code decode(String text) {
		StringBuilder t = new StringBuilder();
		for (int i = 0; i < text.length(); i++) if (text.charAt(i) > ' ') t.append(text.charAt(i));
		int at = t.indexOf(MARK);
		if (at < 0) return null;
		byte[] all = bytes(t.substring(at + MARK.length()));
		if (all == null || all.length < 60) return null;
		int sum = 0;
		for (int i = 0; i < all.length - 2; i++) sum = sum * 31 + all[i] & 0xffff;
		if ((all[all.length - 2] & 0xff) << 8 != (sum & 0xff00) || (all[all.length - 1] & 0xff) != (sum & 0xff)) return null;
		Bytes b = new Bytes();
		b.b = all; b.n = all.length - 2;
		try {
			int kind = b.get();
			if (kind < 1 || kind > 3) return null;
			RtcSdp d = new RtcSdp(kind == 1 ? "offer" : "answer");
			d.setup = kind == 1 ? "actpass" : kind == 2 ? "active" : "passive";
			int invitation = b.get32(), guest = b.get();
			d.ufrag = b.text(); d.pwd = b.text();
			if (!d.ufrag.matches("[A-Za-z0-9+/=_-]{4,256}") || !d.pwd.matches("[A-Za-z0-9+/=_-]{22,256}")) return null; // (they go into an SDP line as they are)
			StringBuilder f = new StringBuilder("sha-256 ");
			for (int i = 0; i < 32; i++) { if (i > 0) f.append(':'); int v = b.get(); f.append("0123456789ABCDEF".charAt(v >> 4)).append("0123456789ABCDEF".charAt(v & 15)); }
			d.fingerprint = f.toString();
			long ssrc = b.get32() & 0xffffffffL;
			List<String> maps = new ArrayList<>();
			for (String codec : CODECS) { int p = b.get(); if (p != 255) maps.add(p + " " + codec); }
			if (!maps.isEmpty()) d.media.add(voice("0", ssrc, maps.toArray(new String[0])));
			d.media.add(channels(maps.isEmpty() ? "0" : "1"));
			int n = b.get();
			for (int i = 0; i < n; i++) {
				int type = b.get();
				StringBuilder a = new StringBuilder();
				if ((type & 8) != 0) { for (int k = 0; k < 16; k++) { if (k == 4 || k == 6 || k == 8 || k == 10) a.append('-'); int v = b.get(); a.append("0123456789abcdef".charAt(v >> 4)).append("0123456789abcdef".charAt(v & 15)); } a.append(".local"); }
				else if ((type & 4) != 0) for (int k = 0; k < 8; k++) { if (k > 0) a.append(':'); a.append(Integer.toHexString(b.get() << 8 | b.get())); }
				else for (int k = 0; k < 4; k++) { if (k > 0) a.append('.'); a.append(b.get()); }
				int port = b.get() << 8 | b.get(), what = type & 3;
				long priority = (new long[] {126, 100, 110, 0}[what] << 24) + ((65535 - i) << 8) + 255;
				String line = "candidate:" + (i + 1) + " 1 udp " + priority + " " + a + " " + port + " typ " + List.of("host", "srflx", "prflx", "relay").get(what);
				d.candidates.add(what == 0 ? line : line + " raddr 0.0.0.0 rport 9");
			}
			String name = b.text();
			return new Code(d, invitation, guest, name);
		} catch (RuntimeException e) { return null; }
	}

	private static final class Bytes {
		byte[] b = new byte[512];
		int n, at;
		void put(int v) { if (n == b.length) b = java.util.Arrays.copyOf(b, 2 * n); b[n++] = (byte) v; }
		void put(byte[] v) { for (byte x : v) put(x); }
		void put32(int v) { put(v >> 24); put(v >> 16); put(v >> 8); put(v); }
		void text(String s) { byte[] v = s.getBytes(StandardCharsets.UTF_8); int len = Math.min(255, v.length); put(len); for (int i = 0; i < len; i++) put(v[i]); }
		int get() { if (at >= n) throw new IndexOutOfBoundsException(); return b[at++] & 0xff; }
		int get32() { return get() << 24 | get() << 16 | get() << 8 | get(); }
		String text() { int len = get(); if (at + len > n) throw new IndexOutOfBoundsException(); at += len; return new String(b, at - len, len, StandardCharsets.UTF_8); }
	}
	private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
	private static String letters(byte[] b, int n) {
		StringBuilder s = new StringBuilder();
		for (int i = 0; i < n; i += 3) {
			int v = (b[i] & 0xff) << 16 | (i + 1 < n ? (b[i + 1] & 0xff) << 8 : 0) | (i + 2 < n ? b[i + 2] & 0xff : 0);
			s.append(LETTERS.charAt(v >> 18)).append(LETTERS.charAt(v >> 12 & 63));
			if (i + 1 < n) s.append(LETTERS.charAt(v >> 6 & 63));
			if (i + 2 < n) s.append(LETTERS.charAt(v & 63));
		}
		return s.toString();
	}
	private static byte[] bytes(String s) {
		int end = 0;
		while (end < s.length() && LETTERS.indexOf(s.charAt(end)) >= 0) end++;
		byte[] out = new byte[end * 3 / 4];
		int v = 0, bits = 0, n = 0;
		for (int i = 0; i < end; i++) {
			v = v << 6 | LETTERS.indexOf(s.charAt(i));
			bits += 6;
			if (bits >= 8) { bits -= 8; if (n < out.length) out[n++] = (byte) (v >> bits); }
		}
		return out;
	}
}
