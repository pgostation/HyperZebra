import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * One direction of SRTP (RFC 3711) with AES_CM_128_HMAC_SHA1_80, the profile every browser has: the voice's packets and their
 * reports sealed with the keys DTLS agreed on (RtcDtls). Used by one thread at a time.
 */
final class RtcSrtp {
	private final SecretKeySpec key, controlKey;
	private final byte[] salt, controlSalt;
	private final Mac mac, controlMac;
	private final Cipher cipher;
	private static final int TAG = 10;

	/** a source's packet count (how often its 16-bit numbers went round) and which of the last 64 came */
	private static final class Source { long newest = -1, window; }
	private final Map<Integer, Source> sources = new HashMap<>();
	private int controlIndex;

	RtcSrtp(byte[] masterKey, byte[] masterSalt) throws GeneralSecurityException {
		cipher = Cipher.getInstance("AES/CTR/NoPadding");
		key = new SecretKeySpec(derive(masterKey, masterSalt, 0, 16), "AES");
		mac = mac(derive(masterKey, masterSalt, 1, 20));
		salt = derive(masterKey, masterSalt, 2, 14);
		controlKey = new SecretKeySpec(derive(masterKey, masterSalt, 3, 16), "AES");
		controlMac = mac(derive(masterKey, masterSalt, 4, 20));
		controlSalt = derive(masterKey, masterSalt, 5, 14);
	}
	private static Mac mac(byte[] k) throws GeneralSecurityException { Mac m = Mac.getInstance("HmacSHA1"); m.init(new SecretKeySpec(k, "HmacSHA1")); return m; }
	private byte[] derive(byte[] masterKey, byte[] masterSalt, int label, int length) throws GeneralSecurityException {
		byte[] iv = Arrays.copyOf(masterSalt, 16);
		iv[7] ^= (byte) label;
		cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(masterKey, "AES"), new IvParameterSpec(iv));
		return cipher.doFinal(new byte[length]);
	}
	private void crypt(SecretKeySpec k, byte[] s, int ssrc, long index, byte[] b, int off, int len) throws GeneralSecurityException {
		byte[] iv = Arrays.copyOf(s, 16);
		for (int i = 0; i < 4; i++) iv[4 + i] ^= (byte) (ssrc >> (24 - 8 * i));
		for (int i = 0; i < 6; i++) iv[8 + i] ^= (byte) (index >> (40 - 8 * i));
		cipher.init(Cipher.ENCRYPT_MODE, k, new IvParameterSpec(iv));
		cipher.doFinal(b, off, len, b, off);
	}
	private byte[] tag(byte[] b, int off, int len, int rollover) {
		mac.update(b, off, len);
		mac.update(new byte[] {(byte) (rollover >> 24), (byte) (rollover >> 16), (byte) (rollover >> 8), (byte) rollover});
		return mac.doFinal();
	}
	private static int s32(byte[] b, int at) { return (b[at] & 0xff) << 24 | (b[at + 1] & 0xff) << 16 | (b[at + 2] & 0xff) << 8 | b[at + 3] & 0xff; }

	/** Where an RTP packet's payload starts (after the contributing sources and the header extension), -1: not a packet */
	static int payloadAt(byte[] b, int off, int len) {
		if (len < 12 || (b[off] & 0xc0) != 0x80) return -1;
		int at = 12 + 4 * (b[off] & 15);
		if ((b[off] & 0x10) != 0) { if (at + 4 > len) return -1; at += 4 + 4 * ((b[off + at + 2] & 0xff) << 8 | b[off + at + 3] & 0xff); }
		return at > len ? -1 : at;
	}

	/** An RTP packet sealed (a new array) */
	byte[] protect(byte[] packet) throws GeneralSecurityException {
		int ssrc = s32(packet, 8), number = (packet[2] & 0xff) << 8 | packet[3] & 0xff, at = payloadAt(packet, 0, packet.length);
		Source s = sources.computeIfAbsent(ssrc, k -> new Source());
		long index = index(s, number);
		if (index > s.newest) s.newest = index;
		byte[] out = Arrays.copyOf(packet, packet.length + TAG);
		crypt(key, salt, ssrc, index, out, at, packet.length - at);
		System.arraycopy(tag(out, 0, packet.length, (int) (index >> 16)), 0, out, packet.length, TAG);
		return out;
	}
	/** The packet's place in the whole stream: the one nearest to the newest so far */
	private static long index(Source s, int number) {
		if (s.newest < 0) return number;
		long round = s.newest >> 16, guess = round << 16 | number;
		if (guess - s.newest > 32768 && round > 0) guess -= 65536;
		else if (s.newest - guess > 32768) guess += 65536;
		return guess;
	}
	/** An RTP packet opened (a new array), null when it is not the other side's or came before */
	byte[] unprotect(byte[] b, int off, int len) throws GeneralSecurityException {
		int n = len - TAG, at = payloadAt(b, off, n);
		if (at < 0) return null;
		int ssrc = s32(b, off + 8), number = (b[off + 2] & 0xff) << 8 | b[off + 3] & 0xff;
		Source s = sources.get(ssrc);
		boolean known = s != null;
		if (!known) s = new Source();
		long index = index(s, number);
		if (known && (index <= s.newest - 64 || index <= s.newest && (s.window >> (s.newest - index) & 1) != 0)) return null;
		if (!MessageDigest.isEqual(Arrays.copyOf(tag(b, off, n, (int) (index >> 16)), TAG), Arrays.copyOfRange(b, off + n, off + len))) return null;
		if (!known) { if (sources.size() > 32) return null; sources.put(ssrc, s); }
		if (index > s.newest) { long by = index - s.newest; s.window = s.newest < 0 || by >= 64 ? 1 : s.window << by | 1; s.newest = index; }
		else s.window |= 1L << (s.newest - index);
		byte[] out = Arrays.copyOfRange(b, off, off + n);
		crypt(key, salt, ssrc, index, out, at, n - at);
		return out;
	}
	/** An RTCP packet sealed (a new array) */
	byte[] protectControl(byte[] packet) throws GeneralSecurityException {
		int index = controlIndex = controlIndex + 1 & 0x7fffffff, n = packet.length;
		byte[] out = Arrays.copyOf(packet, n + 4 + TAG);
		crypt(controlKey, controlSalt, s32(packet, 4), index, out, 8, n - 8);
		int e = index | 0x80000000;
		out[n] = (byte) (e >> 24); out[n + 1] = (byte) (e >> 16); out[n + 2] = (byte) (e >> 8); out[n + 3] = (byte) e;
		controlMac.update(out, 0, n + 4);
		System.arraycopy(controlMac.doFinal(), 0, out, n + 4, TAG);
		return out;
	}
}
