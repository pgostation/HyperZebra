import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The sealed files of a stack with a password (StackProtection): its _stack.xml (AES-GCM; a Private Access stack with a key
 * made from its password, else with a key HyperZebra itself can make) and its pictures (the stack's random content key);
 * and plain copies of them for the web player (WebExport), which opens no sealed file.
 */
final class StackSeal {
	private StackSeal(){}

	/** HyperCard ignores case and accents in passwords. */
	static String normalize(String password){
		if(password==null) return "";
		String s = Normalizer.normalize(password, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
		return Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
	}

	//---- Sealed _stack.xml ----

	static final byte[] MAGIC = "HZBLOCK1".getBytes(StandardCharsets.US_ASCII);
	static final int MODE_APP = 0, MODE_PASSWORD = 1;
	private static final int SALT = 16, IV = 12, ITERATIONS = 120000;
	static final SecureRandom random = new SecureRandom();

	static boolean isSealed(byte[] data){
		if(data==null || data.length<MAGIC.length+1+SALT+IV) return false;
		for(int i=0; i<MAGIC.length; i++) if(data[i]!=MAGIC[i]) return false;
		return true;
	}

	static boolean needsPassword(byte[] data){
		return isSealed(data) && data[MAGIC.length]==MODE_PASSWORD;
	}

	private static SecretKeySpec key(int mode, byte[] salt, String password) throws GeneralSecurityException {
		if(mode==MODE_PASSWORD){
			PBEKeySpec spec = new PBEKeySpec(normalize(password).toCharArray(), salt, ITERATIONS, 256);
			try {
				return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(), "AES");
			} finally {
				spec.clearPassword();
			}
		}
		MessageDigest sha = MessageDigest.getInstance("SHA-256");
		sha.update("HyperZebra sealed stack v1".getBytes(StandardCharsets.US_ASCII));
		sha.update(salt);
		return new SecretKeySpec(sha.digest(), "AES");
	}

	/** Seals XML bytes; with a password (Private Access) the key comes from it, otherwise from HyperZebra. */
	static byte[] seal(byte[] plain, String privatePassword) throws GeneralSecurityException {
		int mode = privatePassword!=null ? MODE_PASSWORD : MODE_APP;
		byte[] salt = new byte[SALT], iv = new byte[IV];
		random.nextBytes(salt);
		random.nextBytes(iv);
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, key(mode, salt, privatePassword), new GCMParameterSpec(128, iv));
		cipher.updateAAD(MAGIC);
		byte[] body = cipher.doFinal(plain);
		ByteArrayOutputStream out = new ByteArrayOutputStream(body.length+64);
		out.write(MAGIC, 0, MAGIC.length);
		out.write(mode);
		out.write(salt, 0, SALT);
		out.write(iv, 0, IV);
		out.write(body, 0, body.length);
		return out.toByteArray();
	}

	/** Opens sealed bytes; throws when the password is wrong or the data was changed. */
	static byte[] unseal(byte[] data, String password) throws GeneralSecurityException {
		int at = MAGIC.length;
		int mode = data[at++];
		byte[] salt = Arrays.copyOfRange(data, at, at+SALT); at += SALT;
		byte[] iv = Arrays.copyOfRange(data, at, at+IV); at += IV;
		if(mode==MODE_PASSWORD && password==null) throw new GeneralSecurityException("password needed");
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.DECRYPT_MODE, key(mode, salt, password), new GCMParameterSpec(128, iv));
		cipher.updateAAD(MAGIC);
		return cipher.doFinal(data, at, data.length-at);
	}

	/** Whether a stack's _stack.xml is written sealed, and with which password (null: HyperZebra's key). */
	static boolean sealsXml(OStack stack){
		return stack!=null && stack.getPasswordHash()!=0;
	}

	static String sealPassword(OStack stack){
		return stack.getPrivateAccess() && stack.unlockedPassword!=null ? stack.unlockedPassword : null;
	}

	/** A sealed picture (the stack's content key) */
	static final int MODE_CONTENT = 2;

	static byte[] sealContent(byte[] plain, byte[] key) throws GeneralSecurityException {
		byte[] salt = new byte[SALT], iv = new byte[IV];
		random.nextBytes(iv);
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
		cipher.updateAAD(MAGIC);
		byte[] body = cipher.doFinal(plain);
		ByteArrayOutputStream out = new ByteArrayOutputStream(body.length+64);
		out.write(MAGIC, 0, MAGIC.length);
		out.write(MODE_CONTENT);
		out.write(salt, 0, SALT);
		out.write(iv, 0, IV);
		out.write(body, 0, body.length);
		return out.toByteArray();
	}

	static byte[] unsealContent(byte[] data, byte[] key) throws GeneralSecurityException {
		if(!isSealed(data) || data[MAGIC.length]!=MODE_CONTENT) throw new GeneralSecurityException("not a sealed picture");
		int at = MAGIC.length+1+SALT;
		byte[] iv = Arrays.copyOfRange(data, at, at+IV); at += IV;
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
		cipher.updateAAD(MAGIC);
		return cipher.doFinal(data, at, data.length-at);
	}

	/**
	 * A copy of an open stack's folder made plain for the web player (WebExport), which opens no sealed file: the sealed
	 * _stack.xml (HyperZebra's key, or the Private Access password the stack was opened with) and sealed pictures (the
	 * stack's content key) are written unsealed, in place.
	 */
	static void unsealCopy(File folder, OStack stack) throws IOException { unsealCopy(folder, stack.contentKey, stack.unlockedPassword); }

	/** The same for a copy of a stack that is not open: its sealed _stack.xml opened first (HyperZebra's key, or the
	 *  password), its pictures with the content key that file holds. */
	static void unsealCopy(File folder) throws IOException {
		File xml = new File(folder, "_stack.xml");
		byte[] data = xml.isFile() ? Files.readAllBytes(xml.toPath()) : null;
		if (data == null || !isSealed(data)) return;
		if (needsPassword(data)) throw new IOException("The stack has Private Access: " + folder.getName());
		try { data = unseal(data, null); } catch (GeneralSecurityException e) { throw new IOException("The stack file could not be opened: " + folder.getName(), e); }
		Files.write(xml.toPath(), data);
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("<contentKey>\\s*([A-Za-z0-9+/=]+)\\s*</contentKey>").matcher(new String(data, StandardCharsets.UTF_8));
		unsealCopy(folder, m.find() ? java.util.Base64.getDecoder().decode(m.group(1)) : null, null);
	}

	private static void unsealCopy(File folder, byte[] contentKey, String password) throws IOException {
		java.util.List<Path> files;
		try (java.util.stream.Stream<Path> walk = Files.walk(folder.toPath())) { files = walk.filter(Files::isRegularFile).collect(java.util.stream.Collectors.toList()); }
		for (Path p : files) {
			byte[] head = new byte[MAGIC.length + 1];
			int n;
			try (java.io.InputStream in = Files.newInputStream(p)) { n = Platform.readNBytes(in, head, 0, head.length); }
			if (n < head.length || !Arrays.equals(Arrays.copyOf(head, MAGIC.length), MAGIC)) continue;
			byte[] data = Files.readAllBytes(p);
			if (!isSealed(data)) continue;
			try {
				byte[] plain;
				if (data[MAGIC.length] == MODE_CONTENT) {
					if (contentKey == null) throw new GeneralSecurityException("no content key");
					plain = unsealContent(data, contentKey);
				} else plain = unseal(data, data[MAGIC.length] == MODE_PASSWORD ? password : null);
				Files.write(p, plain);
			} catch (GeneralSecurityException e) {
				throw new IOException("The stack's protected file " + folder.toPath().relativize(p) + " could not be opened: " + e.getMessage(), e);
			}
		}
	}
}
