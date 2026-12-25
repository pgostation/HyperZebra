import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.EllipticCurve;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * DTLS 1.2 (RFC 6347) as WebRTC uses it (RFC 8827): both sides show a certificate they made themselves, and each one's must be
 * the one whose fingerprint came with the connection's description. Only what every browser has: ECDHE on P-256 with ECDSA
 * or RSA signatures, AES-128-GCM, the extended master secret (required), and use_srtp, whose keys the voice takes
 * ({@link Listener#connected}: RFC 5764). Java's own DTLS engine has no use_srtp. The cryptography itself - the key
 * agreement, AES-GCM, the signatures, the hashes - is Java's.
 *
 * Everything is done holding the connection's lock (RtcPeer). Any mistake of the other side ends the connection.
 */
final class RtcDtls {
	interface Listener {
		void send(byte[] datagram, int length);
		/** The handshake is done: the SRTP keys and salts (client's key 16, server's key 16, client's salt 14, server's salt 14),
		 *  null when the other side does not do SRTP_AES128_CM_HMAC_SHA1_80 */
		void connected(byte[] srtp);
		void data(byte[] b, int off, int len);
		void closed(String why);
	}

	/** This side's certificate: made for one connection and forgotten with it */
	static final class Identity {
		final KeyPair keys; final byte[] certificate;
		Identity() throws GeneralSecurityException {
			KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
			g.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
			keys = g.generateKeyPair();
			certificate = SelfSignedCertificate.certificate(keys, "HyperZebra", List.of(), List.of()).getEncoded();
		}
		/** as an SDP line has it: "sha-256 AB:CD:…" */
		String fingerprint() throws GeneralSecurityException { return "sha-256 " + colons(MessageDigest.getInstance("SHA-256").digest(certificate)); }
	}
	static String colons(byte[] b) {
		StringBuilder s = new StringBuilder();
		for (byte x : b) { if (s.length() > 0) s.append(':'); s.append(String.format("%02X", x & 0xff)); }
		return s.toString();
	}

	private static final int VERSION = 0xfefd; // DTLS 1.2
	private static final int CCS = 20, ALERT = 21, HANDSHAKE = 22, DATA = 23;
	private static final int CLIENT_HELLO = 1, SERVER_HELLO = 2, HELLO_VERIFY = 3, CERTIFICATE = 11, SERVER_KEY = 12, CERTIFICATE_REQUEST = 13, HELLO_DONE = 14,
		CERTIFICATE_VERIFY = 15, CLIENT_KEY = 16, FINISHED = 20;
	private static final int ECDSA_GCM = 0xC02B, RSA_GCM = 0xC02F;
	private static final int MTU = 1200, MAX_MESSAGE = 32768;

	private final Identity me;
	private final boolean client;
	/** "sha-256 AB:CD…": what the other side's certificate must be */
	private final String expected;
	private final Listener listener;
	private final SecureRandom random = new SecureRandom();

	private boolean started, done, over;
	private byte[] clientRandom, serverRandom, cookie = new byte[0];
	private int cipher;
	private boolean srtp;
	private KeyPair ephemeral;
	private PublicKey peerKey;
	private byte[] peerPoint;
	private boolean certificateAsked, peerProved;
	private byte[] master;
	private final ByteArrayOutputStream transcript = new ByteArrayOutputStream();

	RtcDtls(Identity me, boolean client, String expectedFingerprint, Listener listener) { this.me = me; this.client = client; this.expected = expectedFingerprint; this.listener = listener; }

	boolean isConnected() { return done && !over; }

	private static final class Fatal extends Exception {
		private static final long serialVersionUID = 1L;
		final int alert;
		Fatal(int alert, String why) { super(why); this.alert = alert; }
	}

	// ---------------------------------------------------------------- the flights

	private int nextSend, nextReceive, sendEpoch;
	private final long[] sendSequence = new long[2];
	/** the last flight's messages as {epoch or -1 for ChangeCipherSpec, message}, sent again until the other side goes on */
	private final List<Object[]> flight = new ArrayList<>();
	private long againAt, waitFor = 600;
	private int repeats;

	void start(long now) {
		if (started || over) return;
		started = true;
		if (!client) return;
		clientRandom = new byte[32];
		random.nextBytes(clientRandom);
		try { clientHello(now); } catch (RuntimeException e) { fail(80, String.valueOf(e)); }
	}

	private void clientHello(long now) {
		transcript.reset();
		Out b = new Out();
		b.u16(VERSION).bytes(clientRandom).u8(0).u8(cookie.length).bytes(cookie);
		b.u16(4).u16(ECDSA_GCM).u16(RSA_GCM).u8(1).u8(0);
		Out x = new Out();
		x.u16(23).u16(0); // extended_master_secret
		x.u16(0xff01).u16(1).u8(0); // renegotiation_info
		x.u16(10).u16(4).u16(2).u16(23); // supported_groups: P-256
		x.u16(11).u16(2).u8(1).u8(0); // ec_point_formats
		x.u16(13).u16(8).u16(6).u16(0x0403).u16(0x0503).u16(0x0401); // signature_algorithms
		x.u16(14).u16(5).u16(2).u16(1).u8(0); // use_srtp: SRTP_AES128_CM_HMAC_SHA1_80, no MKI
		b.u16(x.size()).bytes(x.toByteArray());
		flight.clear();
		queue(CLIENT_HELLO, b);
		fly(now);
	}
	/** A handshake message of the flight being made, into the transcript too */
	private void queue(int type, Out body) {
		byte[] m = message(type, nextSend++, body.toByteArray());
		transcript.write(m, 0, m.length);
		flight.add(new Object[] {sendEpoch, m});
	}
	private static byte[] message(int type, int sequence, byte[] body) {
		return new Out().u8(type).u24(body.length).u16(sequence).u24(0).u24(body.length).bytes(body).toByteArray();
	}

	private void fly(long now) {
		ByteArrayOutputStream datagram = new ByteArrayOutputStream(MTU);
		for (Object[] f : flight) {
			int epoch = (Integer) f[0];
			if (epoch < 0) { record(datagram, CCS, 0, new byte[] {1}, 0, 1); continue; }
			byte[] m = (byte[]) f[1];
			int length = m.length - 12, at = 0;
			do {
				int n = Math.min(length - at, 1000);
				byte[] piece = new byte[12 + n];
				System.arraycopy(m, 0, piece, 0, 12);
				put24(piece, 6, at); put24(piece, 9, n);
				System.arraycopy(m, 12 + at, piece, 12, n);
				record(datagram, HANDSHAKE, epoch, piece, 0, piece.length);
				at += n;
			} while (at < length);
		}
		flush(datagram);
		againAt = now + waitFor;
	}
	private static void put24(byte[] b, int at, int v) { b[at] = (byte) (v >> 16); b[at + 1] = (byte) (v >> 8); b[at + 2] = (byte) v; }

	void tick(long now) {
		if (over || done || !started || flight.isEmpty() || now < againAt) return;
		if (++repeats > 12) { fail(0, "the other side does not answer"); return; }
		waitFor = Math.min(4000, waitFor * 3 / 2);
		fly(now);
	}

	// ---------------------------------------------------------------- records

	private byte[] sendKey, receiveKey, sendSalt, receiveSalt;

	/** A record into the datagram (sent first when it would grow past the MTU) */
	private void record(ByteArrayOutputStream datagram, int type, int epoch, byte[] b, int off, int len) {
		byte[] head = new byte[13], body;
		head[0] = (byte) type;
		head[1] = (byte) (VERSION >> 8); head[2] = (byte) VERSION;
		long sequence = sendSequence[epoch]++;
		head[4] = (byte) epoch;
		for (int i = 0; i < 6; i++) head[5 + i] = (byte) (sequence >> (40 - 8 * i));
		if (epoch == 0) body = Arrays.copyOfRange(b, off, off + len);
		else {
			byte[] nonce = new byte[12], aad = new byte[13];
			System.arraycopy(sendSalt, 0, nonce, 0, 4);
			System.arraycopy(head, 3, nonce, 4, 8);
			System.arraycopy(head, 3, aad, 0, 8);
			aad[8] = head[0]; aad[9] = head[1]; aad[10] = head[2]; aad[11] = (byte) (len >> 8); aad[12] = (byte) len;
			try {
				Cipher c = gcm(true, sendKey, nonce, aad);
				body = new byte[8 + len + 16];
				System.arraycopy(nonce, 4, body, 0, 8);
				c.doFinal(b, off, len, body, 8);
			} catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
		}
		head[11] = (byte) (body.length >> 8); head[12] = (byte) body.length;
		if (datagram.size() > 0 && datagram.size() + 13 + body.length > MTU) flush(datagram);
		datagram.write(head, 0, 13);
		datagram.write(body, 0, body.length);
	}
	private void flush(ByteArrayOutputStream datagram) {
		if (datagram.size() == 0) return;
		byte[] b = datagram.toByteArray();
		datagram.reset();
		listener.send(b, b.length);
	}
	private Cipher sealer, opener;
	private Cipher gcm(boolean seal, byte[] key, byte[] nonce, byte[] aad) throws GeneralSecurityException {
		Cipher c = seal ? sealer : opener;
		if (c == null) { c = Cipher.getInstance("AES/GCM/NoPadding"); if (seal) sealer = c; else opener = c; }
		c.init(seal ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
		c.updateAAD(aad);
		return c;
	}

	/** records of the next epoch that came before its keys */
	private final List<byte[]> early = new ArrayList<>();
	/** the newest record number of epoch 1 and which of the 64 before it came (replays are dropped) */
	private long newest = -1, window;

	void receive(byte[] b, int off, int len, long now) {
		int at = off, end = off + len;
		while (!over && at + 13 <= end) {
			int type = b[at] & 0xff, epoch = (b[at + 3] & 0xff) << 8 | b[at + 4] & 0xff, n = (b[at + 11] & 0xff) << 8 | b[at + 12] & 0xff;
			if ((b[at + 1] & 0xff) != 0xfe || at + 13 + n > end) return;
			long sequence = 0;
			for (int i = 0; i < 6; i++) sequence = sequence << 8 | b[at + 5 + i] & 0xff;
			try {
				if (epoch == 0) {
					if (!done) plain(type, b, at + 13, n, now);
					else if (type == HANDSHAKE && !flight.isEmpty() && n >= 12 && now >= againAt) fly(now); // (the other side repeats its flight: ours was lost)
				}
				else if (epoch == 1) {
					if (receiveKey == null) { if (early.size() < 16) early.add(Arrays.copyOfRange(b, at, at + 13 + n)); }
					else sealed(type, sequence, b, at, n, now);
				}
			} catch (Fatal f) { fail(f.alert, f.getMessage()); }
			catch (GeneralSecurityException | RuntimeException e) { fail(80, String.valueOf(e)); }
			at += 13 + n;
		}
	}
	private void plain(int type, byte[] b, int at, int n, long now) throws Fatal, GeneralSecurityException {
		if (type == HANDSHAKE) fragments(b, at, n, 0, now);
		else if (type == ALERT && n >= 2 && b[at] == 2) throw new Fatal(0, "the other side refused the connection (alert " + (b[at + 1] & 0xff) + ")");
	}
	private void sealed(int type, long sequence, byte[] b, int at, int n, long now) throws Fatal, GeneralSecurityException {
		if (n < 24 || sequence <= newest - 64 || sequence <= newest && (window >> (newest - sequence) & 1) != 0) return;
		byte[] nonce = new byte[12], aad = new byte[13];
		System.arraycopy(receiveSalt, 0, nonce, 0, 4);
		System.arraycopy(b, at + 13, nonce, 4, 8);
		System.arraycopy(b, at + 3, aad, 0, 8);
		aad[8] = (byte) type; aad[9] = b[at + 1]; aad[10] = b[at + 2]; aad[11] = (byte) (n - 24 >> 8); aad[12] = (byte) (n - 24);
		byte[] text;
		try { text = gcm(false, receiveKey, nonce, aad).doFinal(b, at + 21, n - 8); }
		catch (javax.crypto.BadPaddingException e) { return; } // (not the other side's: dropped)
		if (sequence > newest) { long by = sequence - newest; window = by >= 64 ? 1 : window << by | 1; newest = sequence; }
		else window |= 1L << (newest - sequence);
		if (type == HANDSHAKE) {
			if (done) { if (!client && now >= againAt) fly(now); } // (its Finished again: ours was lost)
			else fragments(text, 0, text.length, 1, now);
		}
		else if (type == DATA) { if (done) listener.data(text, 0, text.length); }
		else if (type == ALERT && text.length >= 2 && (text[0] == 2 || text[1] == 0)) { over = true; listener.closed(text[1] == 0 ? "" : "alert " + (text[1] & 0xff)); }
	}

	void send(byte[] b, int off, int len) {
		if (!done || over) return;
		ByteArrayOutputStream datagram = new ByteArrayOutputStream(len + 40);
		record(datagram, DATA, 1, b, off, len);
		flush(datagram);
	}
	/** Says goodbye (close_notify) */
	void close() { if (!over && done) alert(1, 0); over = true; }
	private void alert(int level, int what) {
		ByteArrayOutputStream datagram = new ByteArrayOutputStream(64);
		record(datagram, ALERT, sendEpoch, new byte[] {(byte) level, (byte) what}, 0, 2);
		flush(datagram);
	}
	private void fail(int alert, String why) {
		if (over) return;
		if (alert != 0) try { alert(2, alert); } catch (RuntimeException ignored) {}
		over = true;
		listener.closed(why);
	}

	// ---------------------------------------------------------------- handshake messages, put together and in order

	private static final class Partial { int type, epoch, length; byte[] body; boolean[] have; int missing; }
	private final Map<Integer, Partial> partial = new HashMap<>();

	private void fragments(byte[] b, int at, int n, int epoch, long now) throws Fatal, GeneralSecurityException {
		int end = at + n;
		while (at + 12 <= end) {
			int type = b[at] & 0xff, length = u24(b, at + 1), sequence = (b[at + 4] & 0xff) << 8 | b[at + 5] & 0xff, from = u24(b, at + 6), count = u24(b, at + 9);
			if (at + 12 + count > end || from + count > length || length > MAX_MESSAGE) return;
			if (sequence < nextReceive) { if (now >= againAt - waitFor / 2 && !flight.isEmpty()) { fly(now); } } // (it repeats what it sent: our answer was lost)
			else if (sequence < nextReceive + 12) {
				Partial p = partial.get(sequence);
				if (p == null || p.epoch != epoch) {
					p = new Partial();
					p.type = type; p.epoch = epoch; p.length = length; p.body = new byte[length]; p.have = new boolean[length]; p.missing = length;
					partial.put(sequence, p);
				}
				if (p.type == type && p.length == length) for (int i = 0; i < count; i++) if (!p.have[from + i]) { p.have[from + i] = true; p.body[from + i] = b[at + 12 + i]; p.missing--; }
			}
			at += 12 + count;
		}
		for (Partial p; !over && !done && (p = partial.get(nextReceive)) != null && p.missing == 0; ) {
			partial.remove(nextReceive);
			handle(p.type, nextReceive++, p.epoch, p.body, now);
		}
	}
	private static int u24(byte[] b, int at) { return (b[at] & 0xff) << 16 | (b[at + 1] & 0xff) << 8 | b[at + 2] & 0xff; }

	/** the message the other side must send next (an optional one skipped when it is not it) */
	private int expecting;

	private void handle(int type, int sequence, int epoch, byte[] body, long now) throws Fatal, GeneralSecurityException {
		if ((type == FINISHED) != (epoch == 1)) throw new Fatal(10, "a handshake message out of place");
		In in = new In(body);
		byte[] before = transcript.toByteArray();
		byte[] whole = message(type, sequence, body);
		if (type != HELLO_VERIFY) transcript.write(whole, 0, whole.length);
		if (client) {
			switch (type) {
				case HELLO_VERIFY:
					if (expecting != 0 || cookie.length > 0) throw unexpected(type);
					in.u16();
					cookie = in.bytes(in.u8());
					clientHello(now);
					return;
				case SERVER_HELLO: expect(type, 0, 1); serverHello(in); return;
				case CERTIFICATE: expect(type, 1, 2); certificate(in); return;
				case SERVER_KEY: expect(type, 2, 3); serverKey(in, body); return;
				case CERTIFICATE_REQUEST: expect(type, 3, 4); certificateAsked = true; return;
				case HELLO_DONE:
					expect(type, 4, 5); // (a server that asks for no certificate is not a WebRTC one)
					clientFlight(now);
					return;
				case FINISHED: expect(type, 5, 6); finished(before, in, false); complete(); return;
				default: throw unexpected(type);
			}
		}
		switch (type) {
			case CLIENT_HELLO: expect(type, 0, 1); started = true; readClientHello(in); serverFlight(now); return;
			case CERTIFICATE: expect(type, 1, 2); certificate(in); return;
			case CLIENT_KEY:
				expect(type, 2, 3);
				peerPoint = in.bytes(in.u8());
				secrets();
				return;
			case CERTIFICATE_VERIFY: {
				expect(type, 3, 4);
				int algorithm = in.u16();
				if (!verify(algorithm, in.bytes(in.u16()), before)) throw new Fatal(51, "the other side's signature is wrong");
				peerProved = true;
				return;
			}
			case FINISHED:
				expect(type, 4, 5);
				finished(before, in, true);
				flight.clear();
				flight.add(new Object[] {-1, null});
				sendEpoch = 1;
				queue(FINISHED, new Out().bytes(prf(master, "server finished", sha256(transcript.toByteArray()), 12)));
				waitFor = 600;
				fly(now);
				complete();
				return;
			default: throw unexpected(type);
		}
	}
	private void expect(int type, int step, int next) throws Fatal { if (expecting != step) throw unexpected(type); expecting = next; }
	private static Fatal unexpected(int type) { return new Fatal(10, "an unexpected handshake message (" + type + ")"); }

	private void serverHello(In in) throws Fatal {
		if (in.u16() != VERSION) throw new Fatal(70, "the other side does not speak DTLS 1.2");
		serverRandom = in.bytes(32);
		in.bytes(in.u8());
		cipher = in.u16();
		if (cipher != ECDSA_GCM && cipher != RSA_GCM || in.u8() != 0) throw new Fatal(47, "an unknown cipher");
		boolean extended = false;
		if (in.left() >= 2) for (In x = new In(in.bytes(in.u16())); x.left() >= 4; ) {
			int what = x.u16();
			In v = new In(x.bytes(x.u16()));
			if (what == 23) extended = true;
			if (what == 14) { v.u16(); srtp = v.u16() == 1; }
		}
		if (!extended) throw new Fatal(40, "the other side has no extended master secret");
	}
	private void readClientHello(In in) throws Fatal {
		if (in.u16() >> 8 != 0xfe) throw new Fatal(70, "not DTLS");
		clientRandom = in.bytes(32);
		in.bytes(in.u8());
		in.bytes(in.u8());
		for (In c = new In(in.bytes(in.u16())); c.left() >= 2; ) if (c.u16() == ECDSA_GCM) cipher = ECDSA_GCM;
		in.bytes(in.u8());
		boolean extended = false, curve = false, signs = false;
		if (in.left() >= 2) for (In x = new In(in.bytes(in.u16())); x.left() >= 4; ) {
			int what = x.u16();
			In v = new In(x.bytes(x.u16()));
			if (what == 23) extended = true;
			else if (what == 10) { v.u16(); while (v.left() >= 2) curve |= v.u16() == 23; }
			else if (what == 13) { v.u16(); while (v.left() >= 2) signs |= v.u16() == 0x0403; }
			else if (what == 14) { for (In p = new In(v.bytes(v.u16())); p.left() >= 2; ) srtp |= p.u16() == 1; }
		}
		if (cipher == 0 || !extended || !curve || !signs) throw new Fatal(40, "the other side's DTLS has nothing in common with this one's");
	}

	private void serverFlight(long now) throws GeneralSecurityException {
		serverRandom = new byte[32];
		random.nextBytes(serverRandom);
		flight.clear();
		Out b = new Out().u16(VERSION).bytes(serverRandom).u8(0).u16(cipher).u8(0);
		Out x = new Out().u16(23).u16(0).u16(0xff01).u16(1).u8(0).u16(11).u16(2).u8(1).u8(0);
		if (srtp) x.u16(14).u16(5).u16(2).u16(1).u8(0);
		queue(SERVER_HELLO, b.u16(x.size()).bytes(x.toByteArray()));
		queue(CERTIFICATE, ownCertificate());
		byte[] params = keyShare();
		Signature s = Signature.getInstance("SHA256withECDSA");
		s.initSign(me.keys.getPrivate());
		s.update(clientRandom); s.update(serverRandom); s.update(params);
		byte[] signature = s.sign();
		queue(SERVER_KEY, new Out().bytes(params).u16(0x0403).u16(signature.length).bytes(signature));
		queue(CERTIFICATE_REQUEST, new Out().u8(2).u8(64).u8(1).u16(6).u16(0x0403).u16(0x0503).u16(0x0401).u16(0));
		queue(HELLO_DONE, new Out());
		waitFor = 600;
		repeats = 0;
		fly(now);
	}
	private Out ownCertificate() { int n = me.certificate.length; return new Out().u24(n + 3).u24(n).bytes(me.certificate); }
	/** a new key of this side for the key agreement: named_curve, P-256, the point */
	private byte[] keyShare() throws GeneralSecurityException {
		byte[] point = newKey();
		return new Out().u8(3).u16(23).u8(point.length).bytes(point).toByteArray();
	}
	private byte[] newKey() throws GeneralSecurityException {
		KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
		g.initialize(new ECGenParameterSpec("secp256r1"), random);
		ephemeral = g.generateKeyPair();
		ECPoint w = ((ECPublicKey) ephemeral.getPublic()).getW();
		byte[] out = new byte[65];
		out[0] = 4;
		fixed(w.getAffineX(), out, 1); fixed(w.getAffineY(), out, 33);
		return out;
	}
	private static void fixed(BigInteger v, byte[] out, int at) {
		byte[] b = v.toByteArray();
		for (int i = 0; i < 32; i++) { int k = b.length - 32 + i; out[at + i] = k < 0 ? 0 : b[k]; }
	}

	private void certificate(In in) throws Fatal, GeneralSecurityException {
		In list = new In(in.bytes(in.u24()));
		if (list.left() < 3) throw new Fatal(42, "the other side shows no certificate");
		byte[] der = list.bytes(list.u24());
		int space = expected.indexOf(' ');
		String algorithm = expected.substring(0, Math.max(0, space)).toUpperCase(java.util.Locale.ROOT);
		if (!algorithm.equals("SHA-256") && !algorithm.equals("SHA-384") && !algorithm.equals("SHA-512")) throw new Fatal(42, "an unknown fingerprint: " + algorithm);
		byte[] is = colons(MessageDigest.getInstance(algorithm).digest(der)).getBytes(StandardCharsets.US_ASCII);
		if (!MessageDigest.isEqual(is, expected.substring(space + 1).trim().toUpperCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII)))
			throw new Fatal(42, "the other side's certificate is not the one it announced");
		peerKey = ((X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der))).getPublicKey();
	}
	private void serverKey(In in, byte[] body) throws Fatal, GeneralSecurityException {
		if (in.u8() != 3 || in.u16() != 23) throw new Fatal(47, "an unknown curve");
		peerPoint = in.bytes(in.u8());
		byte[] params = Arrays.copyOf(body, in.at);
		int algorithm = in.u16();
		byte[] signature = in.bytes(in.u16());
		if (!verify(algorithm, signature, clientRandom, serverRandom, params)) throw new Fatal(51, "the other side's signature is wrong");
		peerProved = true;
	}
	private boolean verify(int algorithm, byte[] signature, byte[]... parts) throws GeneralSecurityException {
		String name = switch (algorithm) { case 0x0403 -> "SHA256withECDSA"; case 0x0503 -> "SHA384withECDSA"; case 0x0401 -> "SHA256withRSA"; default -> null; };
		if (name == null || peerKey == null || name.endsWith("ECDSA") != (peerKey instanceof ECPublicKey)) return false;
		Signature s = Signature.getInstance(name);
		s.initVerify(peerKey);
		for (byte[] p : parts) s.update(p);
		try { return s.verify(signature); } catch (java.security.SignatureException e) { return false; }
	}

	private void clientFlight(long now) throws Fatal, GeneralSecurityException {
		if (!certificateAsked || !peerProved) throw new Fatal(40, "the other side left out a part of the handshake");
		flight.clear();
		queue(CERTIFICATE, ownCertificate());
		byte[] point = newKey();
		queue(CLIENT_KEY, new Out().u8(point.length).bytes(point));
		secrets();
		Signature s = Signature.getInstance("SHA256withECDSA");
		s.initSign(me.keys.getPrivate());
		s.update(transcript.toByteArray());
		byte[] signature = s.sign();
		queue(CERTIFICATE_VERIFY, new Out().u16(0x0403).u16(signature.length).bytes(signature));
		flight.add(new Object[] {-1, null});
		sendEpoch = 1;
		queue(FINISHED, new Out().bytes(prf(master, "client finished", sha256(transcript.toByteArray()), 12)));
		waitFor = 600;
		repeats = 0;
		fly(now);
		earlyOnes(now);
	}

	/** The master secret of the messages so far (RFC 7627) and the keys of epoch 1 */
	private void secrets() throws Fatal, GeneralSecurityException {
		KeyAgreement a = KeyAgreement.getInstance("ECDH");
		a.init(ephemeral.getPrivate());
		a.doPhase(point(peerPoint), true);
		master = prf(a.generateSecret(), "extended master secret", sha256(transcript.toByteArray()), 48);
		ephemeral = null;
		byte[] block = prf(master, "key expansion", join(serverRandom, clientRandom), 40);
		byte[] clientKey = Arrays.copyOfRange(block, 0, 16), serverKey = Arrays.copyOfRange(block, 16, 32), clientSalt = Arrays.copyOfRange(block, 32, 36), serverSalt = Arrays.copyOfRange(block, 36, 40);
		sendKey = client ? clientKey : serverKey; receiveKey = client ? serverKey : clientKey;
		sendSalt = client ? clientSalt : serverSalt; receiveSalt = client ? serverSalt : clientSalt;
	}
	/** The other side's point as a key, when it is a point of the curve */
	private static PublicKey point(byte[] b) throws Fatal, GeneralSecurityException {
		if (b.length != 65 || b[0] != 4) throw new Fatal(47, "a wrong key");
		AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
		params.init(new ECGenParameterSpec("secp256r1"));
		ECParameterSpec spec = params.getParameterSpec(ECParameterSpec.class);
		BigInteger x = new BigInteger(1, Arrays.copyOfRange(b, 1, 33)), y = new BigInteger(1, Arrays.copyOfRange(b, 33, 65));
		EllipticCurve c = spec.getCurve();
		BigInteger p = ((java.security.spec.ECFieldFp) c.getField()).getP();
		if (x.compareTo(p) >= 0 || y.compareTo(p) >= 0 || !y.multiply(y).mod(p).equals(x.multiply(x).add(c.getA()).multiply(x).add(c.getB()).mod(p))) throw new Fatal(47, "a key that is not on the curve");
		return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), spec));
	}

	/** The records of epoch 1 that came before its keys (the server: after the messages of epoch 0 are all in) */
	private void earlyOnes(long now) throws Fatal, GeneralSecurityException {
		List<byte[]> waiting = new ArrayList<>(early);
		early.clear();
		for (byte[] r : waiting) {
			long sequence = 0;
			for (int i = 0; i < 6; i++) sequence = sequence << 8 | r[5 + i] & 0xff;
			sealed(r[0] & 0xff, sequence, r, 0, r.length - 13, now);
		}
	}
	private void finished(byte[] before, In in, boolean byClient) throws Fatal, GeneralSecurityException {
		if (!peerProved) throw new Fatal(40, "the other side did not prove its certificate");
		byte[] want = prf(master, byClient ? "client finished" : "server finished", sha256(before), 12);
		if (!MessageDigest.isEqual(want, in.bytes(12))) throw new Fatal(51, "the handshake was changed on its way");
	}
	private void complete() {
		done = true;
		if (client) flight.clear(); // (the server keeps its last one: sent again when the client repeats)
		byte[] keys = null;
		if (srtp) try { keys = prf(master, "EXTRACTOR-dtls_srtp", join(clientRandom, serverRandom), 60); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
		listener.connected(keys);
	}

	// ---------------------------------------------------------------- arithmetic

	private static byte[] sha256(byte[] b) throws GeneralSecurityException { return MessageDigest.getInstance("SHA-256").digest(b); }
	private static byte[] join(byte[] a, byte[] b) { byte[] o = Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, o, a.length, b.length); return o; }
	/** TLS 1.2's pseudorandom function (P_SHA256) */
	static byte[] prf(byte[] secret, String label, byte[] seed, int length) throws GeneralSecurityException {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret, "HmacSHA256"));
		byte[] s = join(label.getBytes(StandardCharsets.US_ASCII), seed), a = s, out = new byte[length];
		for (int at = 0; at < length; ) {
			a = mac.doFinal(a);
			mac.update(a);
			byte[] piece = mac.doFinal(s);
			int n = Math.min(piece.length, length - at);
			System.arraycopy(piece, 0, out, at, n);
			at += n;
		}
		return out;
	}
	private static final class Out {
		private final ByteArrayOutputStream b = new ByteArrayOutputStream();
		Out u8(int v) { b.write(v); return this; }
		Out u16(int v) { return u8(v >> 8).u8(v); }
		Out u24(int v) { return u8(v >> 16).u16(v); }
		Out bytes(byte[] v) { b.write(v, 0, v.length); return this; }
		int size() { return b.size(); }
		byte[] toByteArray() { return b.toByteArray(); }
	}
	private static final class In {
		final byte[] b;
		int at;
		In(byte[] b) { this.b = b; }
		int left() { return b.length - at; }
		int u8() throws Fatal { if (at >= b.length) throw new Fatal(50, "a message cut short"); return b[at++] & 0xff; }
		int u16() throws Fatal { return u8() << 8 | u8(); }
		int u24() throws Fatal { return u8() << 16 | u16(); }
		byte[] bytes(int n) throws Fatal { if (n > left()) throw new Fatal(50, "a message cut short"); at += n; return Arrays.copyOfRange(b, at - n, at); }
	}
}
