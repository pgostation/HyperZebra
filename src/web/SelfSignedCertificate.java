import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * A TLS certificate this computer makes for itself (WebTestServer.startOnNetwork): a headset's browser runs WebXR only on an
 * https:// page (or localhost), and a page from another computer on the Wi-Fi is neither, so the test server speaks TLS with
 * this. No authority signed it: the browser warns once and the user goes on to the page. It names the addresses it is used
 * at (subjectAltName: the computer's network addresses, localhost), says it is for a server (extended key usage serverAuth),
 * and lasts under 398 days (Apple's browsers refuse longer ones). An EC P-256 key, SHA-256 with ECDSA; the DER is written
 * here (Java has no public API that makes a certificate), only the key, the signature and the parsing are Java's.
 */
final class SelfSignedCertificate {
	private SelfSignedCertificate(){}

	static final int DAYS = 300;

	/** An SSL context that presents a new certificate for these names and addresses */
	static SSLContext context(String commonName, List<String> dnsNames, List<InetAddress> addresses) throws GeneralSecurityException {
		KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
		g.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
		KeyPair pair = g.generateKeyPair();
		X509Certificate cert = certificate(pair, commonName, dnsNames, addresses);
		char[] pass = "hyperzebra".toCharArray();
		KeyStore ks = KeyStore.getInstance("PKCS12");
		try { ks.load(null, null); } catch (java.io.IOException e) { throw new GeneralSecurityException(e); }
		ks.setKeyEntry("hyperzebra", pair.getPrivate(), pass, new Certificate[]{cert});
		KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		kmf.init(ks, pass);
		SSLContext ctx = SSLContext.getInstance("TLS");
		ctx.init(kmf.getKeyManagers(), null, new SecureRandom());
		return ctx;
	}

	/** The certificate itself (signed with its own key) */
	static X509Certificate certificate(KeyPair pair, String commonName, List<String> dnsNames, List<InetAddress> addresses) throws GeneralSecurityException {
		byte[] ecdsaSha256 = seq(oid("1.2.840.10045.4.3.2"));
		byte[] name = seq(set(seq(oid("2.5.4.3"), tlv(0x0c, commonName.getBytes(StandardCharsets.UTF_8)))));
		ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
		byte[] validity = seq(utcTime(now.minusDays(1)), utcTime(now.plusDays(DAYS)));
		ByteArrayOutputStream alt = new ByteArrayOutputStream();
		for (String d : dnsNames) alt.writeBytes(tlv(0x82, d.getBytes(StandardCharsets.US_ASCII))); // dNSName [2]
		for (InetAddress a : addresses) alt.writeBytes(tlv(0x87, a.getAddress()));                     // iPAddress [7]
		byte[] extensions = seq(
			seq(oid("2.5.29.15"), tlv(0x01, new byte[]{(byte) 0xff}), tlv(0x04, tlv(0x03, new byte[]{7, (byte) 0x80}))), // keyUsage: digitalSignature (critical)
			seq(oid("2.5.29.37"), tlv(0x04, seq(oid("1.3.6.1.5.5.7.3.1")))),                                            // extKeyUsage: serverAuth
			seq(oid("2.5.29.17"), tlv(0x04, tlv(0x30, alt.toByteArray()))),                                             // subjectAltName
			seq(oid("2.5.29.19"), tlv(0x04, seq())));                                                                  // basicConstraints: not a CA
		byte[] serial = new byte[16];
		new SecureRandom().nextBytes(serial);
		serial[0] &= 0x7f; // (positive)
		byte[] tbs = seq(
			tlv(0xa0, tlv(0x02, new byte[]{2})), // version 3
			tlv(0x02, new BigInteger(1, serial).toByteArray()),
			ecdsaSha256, name, validity, name,
			pair.getPublic().getEncoded(), // SubjectPublicKeyInfo
			tlv(0xa3, extensions));
		Signature s = Signature.getInstance("SHA256withECDSA");
		s.initSign(pair.getPrivate());
		s.update(tbs);
		byte[] signature = s.sign(); // (DER: ECDSA-Sig-Value)
		byte[] bits = new byte[signature.length + 1];
		System.arraycopy(signature, 0, bits, 1, signature.length);
		byte[] der = seq(tbs, ecdsaSha256, tlv(0x03, bits));
		return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
	}

	// ================================================================== DER

	static byte[] tlv(int tag, byte[] value) {
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		o.write(tag);
		int n = value.length;
		if (n < 128) o.write(n);
		else {
			int bytes = n < 256 ? 1 : n < 65536 ? 2 : 3;
			o.write(0x80 | bytes);
			for (int i = bytes - 1; i >= 0; i--) o.write(n >>> (8 * i));
		}
		o.writeBytes(value);
		return o.toByteArray();
	}
	static byte[] seq(byte[]... parts) { return tlv(0x30, cat(parts)); }
	static byte[] set(byte[]... parts) { return tlv(0x31, cat(parts)); }
	private static byte[] cat(byte[]... parts) {
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		for (byte[] p : parts) o.writeBytes(p);
		return o.toByteArray();
	}
	static byte[] oid(String dotted) {
		String[] p = dotted.split("\\.");
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		o.write(Integer.parseInt(p[0]) * 40 + Integer.parseInt(p[1]));
		for (int i = 2; i < p.length; i++) {
			long v = Long.parseLong(p[i]);
			int groups = 1;
			for (long t = v >>> 7; t != 0; t >>>= 7) groups++;
			for (int k = groups - 1; k >= 0; k--) o.write((int) ((v >>> (7 * k)) & 0x7f) | (k > 0 ? 0x80 : 0));
		}
		return tlv(0x06, o.toByteArray());
	}
	private static byte[] utcTime(ZonedDateTime t) {
		return tlv(0x17, t.format(DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'")).getBytes(StandardCharsets.US_ASCII));
	}
}
