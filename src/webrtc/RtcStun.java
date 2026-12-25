import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * A STUN message (RFC 8489), with ICE's attributes (RFC 8445) and TURN's (RFC 8656): read from a datagram and written to one.
 * Addresses are the XOR forms. A message is signed with a key (MESSAGE-INTEGRITY: HMAC-SHA1) and ends with a FINGERPRINT.
 */
final class RtcStun {
	static final int COOKIE = 0x2112A442;
	/** methods */
	static final int BINDING = 0x001, ALLOCATE = 0x003, REFRESH = 0x004, SEND = 0x006, DATA = 0x007, CREATE_PERMISSION = 0x008;
	/** classes */
	static final int REQUEST = 0x000, INDICATION = 0x010, SUCCESS = 0x100, ERROR = 0x110;
	/** attributes */
	static final int MAPPED_ADDRESS = 0x0001, USERNAME = 0x0006, MESSAGE_INTEGRITY = 0x0008, ERROR_CODE = 0x0009, LIFETIME = 0x000D, XOR_PEER_ADDRESS = 0x0012,
		DATA_ATTR = 0x0013, REALM = 0x0014, NONCE = 0x0015, XOR_RELAYED_ADDRESS = 0x0016, REQUESTED_TRANSPORT = 0x0019, XOR_MAPPED_ADDRESS = 0x0020,
		PRIORITY = 0x0024, USE_CANDIDATE = 0x0025, FINGERPRINT = 0x8028, ICE_CONTROLLED = 0x8029, ICE_CONTROLLING = 0x802A;

	final int method, kind;
	final byte[] id;
	final Map<Integer, byte[]> attributes = new LinkedHashMap<>();
	/** a read message's bytes, and where its MESSAGE-INTEGRITY starts (-1: none) */
	private byte[] raw;
	private int integrityAt = -1;

	RtcStun(int method, int kind, byte[] id) { this.method = method; this.kind = kind; this.id = id; }

	boolean is(int method, int kind) { return this.method == method && this.kind == kind; }
	RtcStun put(int attribute, byte[] value) { attributes.put(attribute, value); return this; }
	RtcStun put(int attribute, String text) { return put(attribute, text.getBytes(StandardCharsets.UTF_8)); }
	RtcStun putInt(int attribute, int v) { return put(attribute, new byte[] {(byte) (v >> 24), (byte) (v >> 16), (byte) (v >> 8), (byte) v}); }
	RtcStun putLong(int attribute, long v) {
		byte[] b = new byte[8];
		for (int i = 0; i < 8; i++) b[i] = (byte) (v >> (56 - 8 * i));
		return put(attribute, b);
	}
	RtcStun putError(int code, String why) {
		byte[] t = why.getBytes(StandardCharsets.UTF_8), b = new byte[4 + t.length];
		b[2] = (byte) (code / 100); b[3] = (byte) (code % 100);
		System.arraycopy(t, 0, b, 4, t.length);
		return put(ERROR_CODE, b);
	}
	boolean has(int attribute) { return attributes.containsKey(attribute); }
	String text(int attribute) { byte[] b = attributes.get(attribute); return b == null ? null : new String(b, StandardCharsets.UTF_8); }
	long number(int attribute, long otherwise) {
		byte[] b = attributes.get(attribute);
		if (b == null || b.length != 4 && b.length != 8) return otherwise;
		long v = 0;
		for (byte x : b) v = v << 8 | x & 0xff;
		return v;
	}
	int errorCode() { byte[] b = attributes.get(ERROR_CODE); return b == null || b.length < 4 ? 0 : (b[2] & 7) * 100 + (b[3] & 0xff); }

	/** An address attribute, XORed with the cookie and the id */
	RtcStun putAddress(int attribute, InetSocketAddress a) {
		byte[] ip = a.getAddress().getAddress(), b = new byte[4 + ip.length];
		b[1] = (byte) (ip.length == 4 ? 1 : 2);
		int port = a.getPort() ^ COOKIE >>> 16;
		b[2] = (byte) (port >> 8); b[3] = (byte) port;
		for (int i = 0; i < ip.length; i++) b[4 + i] = (byte) (ip[i] ^ mask(i));
		return put(attribute, b);
	}
	private byte mask(int i) { return i < 4 ? (byte) (COOKIE >> (24 - 8 * i)) : id[i - 4]; }
	InetSocketAddress address(int attribute) {
		byte[] b = attributes.get(attribute);
		if (b == null || b.length != 8 && b.length != 20) return null;
		boolean plain = attribute == MAPPED_ADDRESS;
		int port = (b[2] & 0xff) << 8 | b[3] & 0xff;
		byte[] ip = new byte[b.length - 4];
		for (int i = 0; i < ip.length; i++) ip[i] = plain ? b[4 + i] : (byte) (b[4 + i] ^ mask(i));
		try { return new InetSocketAddress(InetAddress.getByAddress(ip), plain ? port : port ^ COOKIE >>> 16); }
		catch (UnknownHostException | IllegalArgumentException e) { return null; }
	}

	// ---------------------------------------------------------------- bytes

	/** The datagram: signed when there is a key, with a fingerprint at its end */
	byte[] encode(byte[] key) {
		ByteArrayOutputStream out = new ByteArrayOutputStream(160);
		int type = method & 0xf | (method & 0x70) << 1 | (method & 0xf80) << 2 | kind;
		put16(out, type); put16(out, 0); put16(out, COOKIE >>> 16); put16(out, COOKIE);
		out.write(id, 0, 12);
		for (Map.Entry<Integer, byte[]> e : attributes.entrySet()) attribute(out, e.getKey(), e.getValue());
		if (key != null) attribute(out, MESSAGE_INTEGRITY, hmac(key, withLength(out.toByteArray(), out.size() - 20 + 24), out.size()));
		CRC32 crc = new CRC32();
		crc.update(withLength(out.toByteArray(), out.size() - 20 + 8));
		long c = crc.getValue() ^ 0x5354554eL;
		attribute(out, FINGERPRINT, new byte[] {(byte) (c >> 24), (byte) (c >> 16), (byte) (c >> 8), (byte) c});
		return withLength(out.toByteArray(), out.size() - 20);
	}
	private static void put16(ByteArrayOutputStream out, int v) { out.write(v >> 8); out.write(v); }
	private static void attribute(ByteArrayOutputStream out, int type, byte[] value) {
		put16(out, type); put16(out, value.length);
		out.write(value, 0, value.length);
		for (int i = value.length; (i & 3) != 0; i++) out.write(0);
	}
	private static byte[] withLength(byte[] b, int length) { b[2] = (byte) (length >> 8); b[3] = (byte) length; return b; }
	private static byte[] hmac(byte[] key, byte[] data, int length) {
		try {
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(key.length == 0 ? new byte[1] : key, "HmacSHA1"));
			mac.update(data, 0, length);
			return mac.doFinal();
		} catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
	}

	/** Whether a datagram looks like STUN (its first byte is 0 to 3 and the cookie is there; DTLS starts at 20, RTP at 128) */
	static boolean looksLike(byte[] b, int off, int len) {
		return len >= 20 && (b[off] & 0xc0) == 0 && (b[off + 4] & 0xff) == 0x21 && (b[off + 5] & 0xff) == 0x12 && (b[off + 6] & 0xff) == 0xA4 && (b[off + 7] & 0xff) == 0x42;
	}

	/** The message in a datagram, or null when it is not a whole one */
	static RtcStun decode(byte[] b, int off, int len) {
		if (!looksLike(b, off, len)) return null;
		int type = (b[off] & 0xff) << 8 | b[off + 1] & 0xff, length = (b[off + 2] & 0xff) << 8 | b[off + 3] & 0xff;
		if (length + 20 > len || (length & 3) != 0) return null;
		byte[] id = new byte[12];
		System.arraycopy(b, off + 8, id, 0, 12);
		RtcStun m = new RtcStun(type & 0xf | type >> 1 & 0x70 | type >> 2 & 0xf80, type & 0x110, id);
		m.raw = new byte[length + 20];
		System.arraycopy(b, off, m.raw, 0, length + 20);
		for (int at = 20; at + 4 <= length + 20; ) {
			int t = (m.raw[at] & 0xff) << 8 | m.raw[at + 1] & 0xff, n = (m.raw[at + 2] & 0xff) << 8 | m.raw[at + 3] & 0xff;
			if (at + 4 + n > length + 20) return null;
			if (t == FINGERPRINT) {
				CRC32 crc = new CRC32();
				crc.update(m.raw, 0, at);
				long c = crc.getValue() ^ 0x5354554eL, got = 0;
				for (int i = 0; i < 4 && n == 4; i++) got = got << 8 | m.raw[at + 4 + i] & 0xff;
				if (c != got) return null;
				break;
			}
			byte[] v = new byte[n];
			System.arraycopy(m.raw, at + 4, v, 0, n);
			if (t == MESSAGE_INTEGRITY) { if (m.integrityAt < 0) { m.integrityAt = at; m.attributes.put(t, v); } }
			else if (m.integrityAt < 0) m.attributes.putIfAbsent(t, v); // (what follows the signature is not signed: not read)
			at += 4 + (n + 3 & ~3);
		}
		return m;
	}
	/** Whether a read message was signed with this key */
	boolean signedWith(byte[] key) {
		if (raw == null || integrityAt < 0) return false;
		byte[] b = raw.clone();
		withLength(b, integrityAt - 20 + 24);
		return MessageDigest.isEqual(hmac(key, b, integrityAt), attributes.get(MESSAGE_INTEGRITY));
	}
	/** TURN's long-term key: MD5 of user:realm:password */
	static byte[] turnKey(String user, String realm, String password) {
		try { return MessageDigest.getInstance("MD5").digest((user + ":" + realm + ":" + password).getBytes(StandardCharsets.UTF_8)); }
		catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
	}
}
