/**
 * The desktop's parts of TalkBinary (SwingUiHost calls them): OpenXTalk's encrypt and decrypt with javax.crypto, and image
 * file data read with ImageIO and PictureFile. The browser's player has neither (its UiHost: no ciphers, PNG/JPEG/BMP/PICT
 * through PlayerUiHost.decodeImageData).
 */
final class TalkCrypt {
	private TalkCrypt() {}

	/** OpenXTalk's encrypt and decrypt: with a password, OpenSSL's way (the key and iv from the password and a random salt by
	 *  EVP_BytesToKey with MD5; the result "Salted__" + salt + data); with a key, the key as given (the iv zero). Blowfish, AES, DES, 3DES. */
	static String crypt(boolean encrypt, String data, String cipherName, String secret, boolean password) throws java.security.GeneralSecurityException {
		String name = cipherName.trim().toLowerCase(java.util.Locale.ROOT);
		String algorithm, mode = "CBC";
		int keyLength, ivLength;
		if(name.startsWith("bf") || name.startsWith("blowfish")){ algorithm = "Blowfish"; keyLength = 16; ivLength = 8; }
		else if(name.startsWith("aes")){
			algorithm = "AES"; ivLength = 16;
			keyLength = name.contains("256") ? 32 : name.contains("192") ? 24 : 16;
		}
		else if(name.startsWith("des3") || name.startsWith("des-ede3") || name.startsWith("3des")){ algorithm = "DESede"; keyLength = 24; ivLength = 8; }
		else if(name.startsWith("des")){ algorithm = "DES"; keyLength = 8; ivLength = 8; }
		else throw new java.security.GeneralSecurityException("unknown cipher "+cipherName);
		if(name.endsWith("ecb")) mode = "ECB";
		byte[] input = TalkBinary.bytes(data), key, iv = new byte[ivLength], salt = null, payload = input;
		java.security.MessageDigest md5 = java.security.MessageDigest.getInstance("MD5");
		if(password){
			if(encrypt){ salt = new byte[8]; new java.security.SecureRandom().nextBytes(salt); }
			else{
				if(input.length < 16 || !new String(input, 0, 8, java.nio.charset.StandardCharsets.ISO_8859_1).equals("Salted__")) throw new java.security.GeneralSecurityException("bad data");
				salt = java.util.Arrays.copyOfRange(input, 8, 16);
				payload = java.util.Arrays.copyOfRange(input, 16, input.length);
			}
			byte[] derived = new byte[keyLength+ivLength];
			byte[] previous = new byte[0];
			for(int have=0; have<derived.length; ){
				md5.reset(); md5.update(previous); md5.update(TalkBinary.bytes(secret)); md5.update(salt);
				previous = md5.digest();
				int take = Math.min(previous.length, derived.length-have);
				System.arraycopy(previous, 0, derived, have, take);
				have += take;
			}
			key = java.util.Arrays.copyOfRange(derived, 0, keyLength);
			iv = java.util.Arrays.copyOfRange(derived, keyLength, keyLength+ivLength);
		}
		else key = java.util.Arrays.copyOf(TalkBinary.bytes(secret), keyLength);
		javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance(algorithm+"/"+mode+"/PKCS5Padding");
		javax.crypto.spec.SecretKeySpec spec = new javax.crypto.spec.SecretKeySpec(key, algorithm);
		if(mode.equals("ECB")) cipher.init(encrypt ? javax.crypto.Cipher.ENCRYPT_MODE : javax.crypto.Cipher.DECRYPT_MODE, spec);
		else cipher.init(encrypt ? javax.crypto.Cipher.ENCRYPT_MODE : javax.crypto.Cipher.DECRYPT_MODE, spec, new javax.crypto.spec.IvParameterSpec(iv));
		byte[] result = cipher.doFinal(payload);
		if(password && encrypt){
			byte[] withSalt = new byte[16+result.length];
			System.arraycopy("Salted__".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), 0, withSalt, 0, 8);
			System.arraycopy(salt, 0, withSalt, 8, 8);
			System.arraycopy(result, 0, withSalt, 16, result.length);
			result = withSalt;
		}
		return TalkBinary.string(result);
	}

	/** The picture in image file data (PNG, JPEG, GIF, BMP, TIFF, PICT), or null */
	static java.awt.image.BufferedImage image(byte[] b) {
		try {
			java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(b));
			if(img != null) return img;
		}catch(java.io.IOException | RuntimeException e){ /* try PICT */ }
		if(b.length > 512 + 10) {
			java.awt.image.BufferedImage img = PictureFile.loadPICT(java.util.Arrays.copyOfRange(b, 512, b.length));//a PICT file
			if(img != null) return img;
		}
		return b.length > 10 ? PictureFile.loadPICT(b) : null;//a PICT resource's data
	}
}
