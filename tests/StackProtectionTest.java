import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

/**
 * Stack protection (StackProtection, Protect Stack): HyperCard's password hash, Private Access header encryption on
 * import and export, the sealed _stack.xml of a .hzb with a password, and the user level limit.
 * Run headless with -Dhz.sandbox=allow.
 */
public class StackProtectionTest {
	static int failures = 0;

	public static void main(String[] args) throws Exception {
		testHyperCardHash();
		testAskPassword();
		testHeaderRoundTrip();
		testSealing();
		testPasswordStackImport();
		testExportPrivateAccess();
		testUserLevelLimit();
		if(failures>0){ System.err.println(failures+" failure(s)"); System.exit(1); }
		System.out.println("StackProtectionTest: all passed");
		System.exit(0);
	}

	static void check(boolean ok, String name){
		if(!ok){ failures++; System.err.println("FAIL: "+name); }
	}

	/** Hashes real HyperCard stacks store, and the passwords that give them. */
	static void testHyperCardHash(){
		check(StackProtection.passwordHash("waldo", StackTextEncoding.ROMAN)==0xd03ab9b1, "waldo");
		check(StackProtection.passwordHash("joid", StackTextEncoding.ROMAN)==0x2b4c7360, "joid");
		check(StackProtection.passwordHash("1595", StackTextEncoding.ROMAN)==0x0b3dc38a, "1595");
		check(StackProtection.checkPassword(0xd03ab9b1, "WALDO", StackTextEncoding.ROMAN), "case is ignored");
		check(StackProtection.checkPassword(0xd03ab9b1, "wáldo", StackTextEncoding.ROMAN), "accents are ignored");
		check(!StackProtection.checkPassword(0xd03ab9b1, "wald", StackTextEncoding.ROMAN), "a wrong password is refused");
		check(!StackProtection.checkPassword(0, "", StackTextEncoding.ROMAN), "no password: nothing to check");
		//HyperCard's own quirk: a first hash starting 0xFC makes the second hash 'Bill' (the M.J.DASH stack's hash)
		check(StackProtection.passwordHash("ms", StackTextEncoding.ROMAN)==0x42696C6C, "'Bill' quirk");
	}

	/** it after ask password, as VM HyperCard J-2.3 gives it (typed into its dialog, Nov 3 2026): the first hash, unsigned. */
	static void testAskPassword(){
		String a = "abcdefghij";
		String[][] measured = {{"a","3154153256"}, {"abc","1759091948"}, {"ABC","1759091948"}, {"waldo","1911620571"},
			{"hello world","1370423658"}, {"abcdefghijklmnopqrstuvwxyz","1859875168"}, {"0123456789".repeat(4),"4223719353"},
			{a.repeat(10),"622288798"}, {"","1114205292"}, {"1595","1055444741"}, {"joid","486785248"},
			{a.repeat(26),"2138556498"}}; //260 characters: the one-byte length wraps, the hash of "abcd"
		for(String[] m : measured) check(TTalk.encryptPassword(m[0]).equals(m[1]), "ask password \""+m[0]+"\" = "+m[1]+" (got "+TTalk.encryptPassword(m[0])+")");
		check(TTalk.askPasswordText(a.repeat(10)).equals(a.repeat(10)), "ask password clear keeps 100 characters");
		check(TTalk.askPasswordText(a.repeat(26)).equals("abcd"), "ask password clear: 260 characters come back as 4");
		check(TTalk.askPasswordText("x".repeat(255)).length()==255 && TTalk.askPasswordText("x".repeat(256)).isEmpty(), "255 kept, 256 wraps to empty");
	}

	static byte[] fakeStak(int passwordHash, boolean privateAccess){
		byte[] d = new byte[0x600];
		d[4]='S'; d[5]='T'; d[6]='A'; d[7]='K';
		for(int i=0x18; i<0x44; i++) d[i]=(byte)i;
		d[0x44]=(byte)(passwordHash>>24); d[0x45]=(byte)(passwordHash>>16); d[0x46]=(byte)(passwordHash>>8); d[0x47]=(byte)passwordHash;
		d[0x49]=2;
		if(privateAccess) d[0x4C]=(byte)(StackProtection.FLAG_PRIVATE_ACCESS>>8);
		return d;
	}

	static void testHeaderRoundTrip(){
		byte[] plain = fakeStak(StackProtection.passwordHash("Secret", StackTextEncoding.ROMAN), true);
		byte[] enc = plain.clone();
		StackProtection.xorHeader(enc, 0, StackProtection.hash(StackProtection.passwordBytes("secret", StackTextEncoding.ROMAN)));
		check(!java.util.Arrays.equals(plain, enc), "header is encrypted");
		check(enc[0x4C]==plain[0x4C], "flags stay readable");
		byte[] wrong = enc.clone();
		check(!StackProtection.decryptHeader(wrong, 0, "secrets", StackTextEncoding.ROMAN), "wrong password does not decrypt");
		check(java.util.Arrays.equals(wrong, enc), "wrong password leaves the header as it was");
		check(StackProtection.decryptHeader(enc, 0, "SECRET", StackTextEncoding.ROMAN), "right password decrypts");
		check(java.util.Arrays.equals(plain, enc), "decrypted header is the original");
	}

	static void testSealing() throws Exception {
		byte[] xml = "<stackfile><stack><script>on mouseUp secret</script></stack></stackfile>".getBytes(StandardCharsets.UTF_8);
		byte[] app = StackSeal.seal(xml, null);
		check(StackSeal.isSealed(app) && !StackSeal.needsPassword(app), "app-key seal");
		check(indexOf(app, "secret".getBytes(StandardCharsets.UTF_8))<0, "sealed text is not readable");
		check(java.util.Arrays.equals(xml, StackSeal.unseal(app, null)), "app-key unseal");
		byte[] pw = StackSeal.seal(xml, "Pass");
		check(StackSeal.needsPassword(pw), "private seal needs the password");
		check(java.util.Arrays.equals(xml, StackSeal.unseal(pw, "PASS")), "password unseal ignores case");
		boolean refused = false;
		try { StackSeal.unseal(pw, "nope"); } catch(java.security.GeneralSecurityException e){ refused = true; }
		check(refused, "wrong password cannot unseal");
		check(!StackSeal.isSealed(xml), "plain XML is not sealed");
	}

	static OStack importDataFork(byte[] data, File folder){
		OStack stack = new OStack(null);
		stack.file = new File(folder, "_stack.xml");
		stack.path = stack.file.getPath();
		stack.scriptList = new ArrayList<String>();
		stack.legacyTextEncoding = StackTextEncoding.ROMAN;
		HCData.setCurrentEncoding(StackTextEncoding.ROMAN);
		try {
			return HCData.readDataFork(new DataInputStream(new ByteArrayInputStream(data)), stack) ? stack : null;
		} finally {
			HCData.setCurrentEncoding(StackTextEncoding.JAPANESE);
		}
	}

	/**
	 * A HyperCard 2 stack data fork made here: a background and two cards with pictures, a stack script, the password
	 * "waldo" (whose hash, 0xd03ab9b1, a real stack stores) and the user level limit 1, written by HCExport.
	 */
	static byte[] passwordStack() throws Exception {
		OStack s = new OStack(null);
		s.name = "Waldo"; s.width = 512; s.height = 342;
		s.legacyTextEncoding = StackTextEncoding.ROMAN;
		s.scriptList = new ArrayList<String>(java.util.Arrays.asList("on openStack", "  go card 2", "end openStack"));
		OBackground bg = new OBackground(s);
		bg.id = 0x0902; s.bgCacheList.add(bg);
		bg.pict = new java.awt.image.BufferedImage(s.width, s.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = bg.pict.createGraphics();
		g.setColor(java.awt.Color.WHITE); g.fillRect(0, 0, s.width, s.height); g.setColor(java.awt.Color.BLACK); g.fillRect(20, 20, 120, 40); g.dispose();
		for(int i=0; i<2; i++){
			OCard card = new OCard(s);
			card.id = 0x0801+i; card.bgid = bg.id; card.name = "Card "+(i+1);
			card.pict = new java.awt.image.BufferedImage(s.width, s.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			for(int x=100; x<200; x++) for(int y=100+40*i; y<120+40*i; y++) card.pict.setRGB(x, y, (x+y)%2==0 ? 0xFF000000 : 0xFFFFFFFF);
			s.cardIdList.add(card.id);
		}
		s.firstCard = 0x0801; s.firstBg = bg.id;
		s.setPassword("waldo");
		s.userLevel = 1;
		check(s.getPasswordHash()==0xd03ab9b1, "the made-up stack has waldo's hash");
		return HCExport.exportDataFork(s, StackTextEncoding.ROMAN);
	}

	/** The stack above (password "waldo", user level 1) as it is, and made Private Access the way HyperCard does it. */
	static void testPasswordStackImport() throws Exception {
		byte[] data = passwordStack();
		OStack plain = importDataFork(data, Files.createTempDirectory("hz-protect-plain").toFile());
		check(plain!=null, "the stack imports");
		if(plain==null) return;
		check(plain.userLevel==1, "user level limit is imported");
		check(plain.getPasswordHash()==0xd03ab9b1, "password hash is imported");
		check(!plain.getPrivateAccess(), "the stack is not private");
		check(plain.cardIdList.size()==2 && plain.scriptList.contains("on openStack"), "cards and the stack script are imported");

		//Private Access: flag bit 13 and the header XORed with the first hash of the password
		byte[] priv = data.clone();
		priv[0x4C] |= (byte)(StackProtection.FLAG_PRIVATE_ACCESS>>8);
		StackProtection.xorHeader(priv, 0, StackProtection.hash(StackProtection.passwordBytes("waldo", StackTextEncoding.ROMAN)));
		StackProtection.promptHook = message -> null;
		HCConvert.cancelled = false;
		check(importDataFork(priv, Files.createTempDirectory("hz-protect-cancel").toFile())==null, "cancelled password: no import");
		check(HCConvert.cancelled, "cancel is reported");
		StackProtection.promptHook = message -> "Waldo";
		OStack opened = importDataFork(priv, Files.createTempDirectory("hz-protect-priv").toFile());
		StackProtection.promptHook = null;
		check(opened!=null, "private stack imports with its password");
		check(opened!=null && opened.getPrivateAccess(), "private access is imported");
		check(opened!=null && opened.cardIdList.equals(plain.cardIdList), "decrypted header finds the same cards");
		check(opened!=null && opened.firstCard==plain.firstCard, "decrypted first card");
		check(opened!=null && "Waldo".equals(opened.unlockedPassword), "password kept for sealing");

		//the .hzb: _stack.xml sealed with the password, scripts not readable, opens with the password only
		XMLwrite.writeOnce(opened);
		byte[] file = Files.readAllBytes(opened.file.toPath());
		check(StackSeal.needsPassword(file), "private .hzb is sealed with the password");
		check(indexOf(file, "<stackfile".getBytes(StandardCharsets.UTF_8))<0, "sealed _stack.xml is not plain XML");
		OStack again = new OStack(null);
		StackProtection.promptHook = message -> "wrong";
		check(XMLRead.readXmlBytes(opened.file.getPath(), again)==null && XMLRead.lockedOut, "wrong password: not opened");
		StackProtection.promptHook = message -> "WALDO";
		byte[] xml = XMLRead.readXmlBytes(opened.file.getPath(), again);
		StackProtection.promptHook = null;
		check(xml!=null && indexOf(xml, "<stackfile".getBytes(StandardCharsets.UTF_8))>=0, "right password: plain XML");

		//a stack with only a password: sealed with HyperZebra's key, opens without asking
		XMLwrite.writeOnce(plain);
		byte[] plainFile = Files.readAllBytes(plain.file.toPath());
		check(StackSeal.isSealed(plainFile) && !StackSeal.needsPassword(plainFile), "password-only .hzb sealed without password");
		StackProtection.promptHook = message -> { failures++; System.err.println("FAIL: asked for a password: "+message); return null; };
		byte[] plainXml = XMLRead.readXmlBytes(plain.file.getPath(), new OStack(null));
		StackProtection.promptHook = null;
		check(plainXml!=null && indexOf(plainXml, "<password>".getBytes(StandardCharsets.UTF_8))>=0, "password-only .hzb opens");

		testSealedPictures(plain, plainXml);

		//No Password (Protect Stack): plain XML and plain pictures again
		GProtectStackDialog.applyTo(plain, false, false, false, false, false, 1, "");
		XMLwrite.writeOnce(plain);
		check(!StackSeal.isSealed(Files.readAllBytes(plain.file.toPath())), "no password: plain XML");
		for(File f : StackProtection.pictureFiles(plain)) check(javax.imageio.ImageIO.read(f)!=null, "no password: plain picture "+f.getName());
		//a new password seals them again
		GProtectStackDialog.applyTo(plain, false, false, false, false, false, 1, "again");
		XMLwrite.writeOnce(plain);
		for(File f : StackProtection.pictureFiles(plain)) check(StackSeal.isSealed(Files.readAllBytes(f.toPath())), "new password: sealed picture "+f.getName());
		check(StackProtection.readImage(StackProtection.pictureFiles(plain).get(0))!=null, "new password: picture still readable");
	}

	/** The card pictures of a stack with a password are sealed with the key inside its sealed _stack.xml. */
	static void testSealedPictures(OStack stack, byte[] xml) throws Exception {
		for(Thread t : HCData.threadList.toArray(new Thread[0])) HCData.startIfNew(t); //ふだんはカードを開いたときに変換される
		check(HCData.waitForPictures(60000), "pictures converted");
		java.util.List<File> pictures = StackProtection.pictureFiles(stack);
		check(pictures.size()>=3, "the background and both cards have picture files ("+pictures.size()+")");
		for(File f : pictures){
			byte[] data = Files.readAllBytes(f.toPath());
			check(StackSeal.isSealed(data), "picture sealed: "+f.getName());
			check(indexOf(data, new byte[]{(byte)0x89,'P','N','G'})<0, "no PNG signature: "+f.getName());
			check(javax.imageio.ImageIO.read(f)==null, "not readable as an image: "+f.getName());
			check(StackProtection.readImage(f)!=null, "readable with the stack's key: "+f.getName());
		}
		//as after a restart: the key is known only from the _stack.xml
		File folder = StackProtection.folderOf(stack);
		StackProtection.registerContentKey(folder, null);
		check(StackProtection.readImage(pictures.get(0))==null, "without the key the picture does not open");
		String text = new String(xml, StandardCharsets.UTF_8);
		int a = text.indexOf("<contentKey>"), b = text.indexOf("</contentKey>");
		check(a>=0 && b>a, "the key is in the sealed _stack.xml");
		byte[] key = java.util.Base64.getDecoder().decode(text.substring(a+12, b).trim());
		check(java.util.Arrays.equals(key, stack.contentKey), "same key");
		StackProtection.registerContentKey(folder, key);
		check(StackProtection.readImage(pictures.get(0))!=null, "key from the XML opens the picture");
	}

	static void testExportPrivateAccess() throws Exception {
		OStack stack = importDataFork(passwordStack(), Files.createTempDirectory("hz-protect-exp").toFile());
		if(stack==null){ check(false, "export source imports"); return; }
		stack.setPassword("Kiwi");
		stack.setPrivateAccess(true);
		byte[] out = HCExport.exportDataFork(stack, StackTextEncoding.ROMAN);
		check(StackProtection.isPrivateAccess(out, 0), "export keeps private access");
		byte[] copy = out.clone();
		check(StackProtection.decryptHeader(copy, 0, "kiwi", StackTextEncoding.ROMAN), "exported header decrypts with the password");
		long sum = 0;
		for(int i=0; i<0x600; i+=4) sum += ((copy[i]&0xFFL)<<24)|((copy[i+1]&0xFFL)<<16)|((copy[i+2]&0xFFL)<<8)|(copy[i+3]&0xFFL);
		check((sum & 0xFFFFFFFFL)==0, "checksum holds on the decrypted header");
		StackProtection.promptHook = message -> "KIWI";
		OStack back = importDataFork(out, Files.createTempDirectory("hz-protect-back").toFile());
		StackProtection.promptHook = null;
		check(back!=null && back.getPasswordHash()==StackProtection.passwordHash("kiwi", StackTextEncoding.ROMAN), "re-import: password");
		check(back!=null && back.userLevel==1, "re-import: user level");
	}

	static void testUserLevelLimit(){
		OStack s = new OStack(null);
		s.userLevel = 0;
		check(StackProtection.stackLimit(s)==5, "0 means no limit");
		s.userLevel = 2;
		check(StackProtection.stackLimit(s)==2, "limit 2");
		check(StackProtection.levelForTool("browse")==1 && StackProtection.levelForTool("Pencil")==3
			&& StackProtection.levelForTool("Button")==4, "tool levels");
	}

	static int indexOf(byte[] data, byte[] pattern){
		outer: for(int i=0; i+pattern.length<=data.length; i++){
			for(int j=0; j<pattern.length; j++) if(data[i+j]!=pattern[j]) continue outer;
			return i;
		}
		return -1;
	}
}
