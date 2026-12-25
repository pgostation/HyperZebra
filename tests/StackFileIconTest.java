import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * The Finder icon of a stack file (StackFileIcon): a converted stack's custom icon (icl8/ICN#/ics8/ics# -16455 .data
 * files) becomes an 'icns' -16455 with 16/32 pixel RGB + masks and PNGs up to 1024 pixels enlarged pixel for pixel, and
 * the classic members go into the fork too; a kept 'icns' -16455 gives its 32-bit and full large pictures; icon.png wins; a stack
 * without one gets no fork. On macOS the stack file written by StackBundle carries the fork and kHasCustomIcon, a file
 * without an icon gets one when its stack is opened (once), and a stack without an icon leaves the file alone.
 * Headless, in a scratch state folder.
 */
public class StackFileIconTest {
	private static int failures;
	private static final int CUSTOM = -16455;

	public static void main(String[] args) throws Exception {
		File state = Files.createTempDirectory("hz-fileicon-state").toFile();
		System.setProperty("hz.state.dir", state.getPath());
		File home = Files.createTempDirectory("hz-fileicon").toFile().getCanonicalFile();

		File plain = stackFolder(home, "Plain.hzb");
		check(StackFileIcon.resourceFork(plain)==null, "a stack without a custom icon: no fork");
		Files.write(new File(plain, "icl8_128.data").toPath(), new byte[1024]);
		check(StackFileIcon.resourceFork(plain)==null, "an icl8 of another ID is not the stack's icon");

		//a converted stack: icl8 all palette index 7 inside an ICN# mask of the top half, ics8 index 5
		File converted = stackFolder(home, "Converted.hzb");
		byte[] icl8 = new byte[1024]; java.util.Arrays.fill(icl8, (byte)7);
		byte[] icn = new byte[256]; java.util.Arrays.fill(icn, 128, 128+64, (byte)0xff);
		byte[] ics8 = new byte[256]; java.util.Arrays.fill(ics8, (byte)5);
		byte[] ics = new byte[64]; java.util.Arrays.fill(ics, 32, 64, (byte)0xff);
		Files.write(new File(converted, "icl8_-16455.data").toPath(), icl8);
		Files.write(new File(converted, "ICN#_-16455.data").toPath(), icn);
		Files.write(new File(converted, "ics8_-16455.data").toPath(), ics8);
		Files.write(new File(converted, "ics#_-16455.data").toPath(), ics);
		byte[] fork = StackFileIcon.resourceFork(converted);
		check(fork!=null, "a converted stack's custom icon gives a fork");
		byte[] icns = fork==null ? null : FinderIcons68k.byId(fork, ResourceFile68k.fourcc("icns"), CUSTOM);
		Map<Integer, byte[]> family = IconServices68k.parseFamily(icns);
		check(family!=null, "the fork holds an 'icns' -16455");
		if(family!=null){
			for(String t: new String[]{ "ICN#", "icl8", "ics#", "ics8", "is32", "s8mk", "il32", "l8mk", "ic11", "ic12", "ic07", "ic13", "ic08", "ic14", "ic09", "ic10" })
				check(family.containsKey(ResourceFile68k.fourcc(t)), "the family has '"+t+"'");
			check(java.util.Arrays.equals(family.get(ResourceFile68k.fourcc("icl8")), icl8), "the icl8 is the stack's own");
			int[] rgb32 = unpack(family.get(ResourceFile68k.fourcc("il32")), 32*32);
			byte[] mask32 = family.get(ResourceFile68k.fourcc("l8mk"));
			int red = MacSystemPalette.rgb(7)&0xffffff;
			check(rgb32!=null && rgb32[0]==red, "il32 unpacks to the icl8's colour");
			check(mask32!=null && mask32.length==1024 && (mask32[0]&0xff)==0xff && mask32[1023]==0, "l8mk follows the ICN# mask");
			int[] rgb16 = unpack(family.get(ResourceFile68k.fourcc("is32")), 16*16);
			check(rgb16!=null && rgb16[0]==(MacSystemPalette.rgb(5)&0xffffff), "is32 is the ics8, not the icl8 made small");
			BufferedImage big = ImageIO.read(new java.io.ByteArrayInputStream(family.get(ResourceFile68k.fourcc("ic10"))));
			check(big!=null && big.getWidth()==1024, "ic10 is 1024 pixels");
			//pixel for pixel: the mask edge (row 16 of 32) stays a hard edge at row 512
			check(big!=null && (big.getRGB(0, 511)>>>24)==0xff && (big.getRGB(0, 512)>>>24)==0, "enlarged without blurring the edge");
			System.out.println("icns of a classic icon: "+icns.length+" bytes");
		}
		check(fork!=null && java.util.Arrays.equals(FinderIcons68k.byId(fork, ResourceFile68k.fourcc("icl8"), CUSTOM), icl8), "the classic members are in the fork too");
		check(StackFileIcon.resourceFork(converted)==fork, "made once while the icon files are the same");

		//a kept 'icns' (Mac OS 8.5 and later): its 32-bit picture goes before the icl8, a 128x128 holding only the 32x32
		//icon is left out (the 32x32 enlarged instead), a full 128x128 one is the large icon
		Map<Integer, byte[]> keptMembers = new java.util.LinkedHashMap<Integer, byte[]>();
		keptMembers.put(ResourceFile68k.fourcc("il32"), planes(32*32, 0x123456));
		keptMembers.put(ResourceFile68k.fourcc("it32"), it32(0x00ff00));
		byte[] padded = new byte[128*128];
		for(int y = 48; y<80; y++) for(int x = 48; x<80; x++) padded[y*128+x] = (byte)0xff;
		keptMembers.put(ResourceFile68k.fourcc("t8mk"), padded);
		Files.write(new File(converted, "icns_-16455.data").toPath(), IconServices68k.buildFamily(keptMembers));
		family = family(StackFileIcon.resourceFork(converted));
		int[] kept32 = family==null ? null : unpack(family.get(ResourceFile68k.fourcc("il32")), 32*32);
		check(kept32!=null && kept32[0]==0x123456, "the kept il32 goes before the icl8");
		BufferedImage at128 = family==null ? null : ImageIO.read(new java.io.ByteArrayInputStream(family.get(ResourceFile68k.fourcc("ic07"))));
		check(at128!=null && (at128.getRGB(0, 0)&0xffffff)==0x123456, "a 128x128 holding only the 32x32 icon is left out");
		java.util.Arrays.fill(padded, (byte)0xff);
		Files.write(new File(converted, "icns_-16455.data").toPath(), IconServices68k.buildFamily(keptMembers));
		new File(converted, "icns_-16455.data").setLastModified(System.currentTimeMillis()+5000);
		family = family(StackFileIcon.resourceFork(converted));
		at128 = family==null ? null : ImageIO.read(new java.io.ByteArrayInputStream(family.get(ResourceFile68k.fourcc("ic07"))));
		check(at128!=null && (at128.getRGB(0, 0)&0xffffff)==0x00ff00, "a full 128x128 is the large icon");
		check(family!=null && java.util.Arrays.equals(family.get(ResourceFile68k.fourcc("icl8")), icl8), "the classic members stay the stack's own");

		//HyperZebra's own icon.png wins (as in the launcher)
		BufferedImage own = new BufferedImage(48, 48, BufferedImage.TYPE_INT_ARGB);
		for(int y = 0; y<48; y++) for(int x = 0; x<48; x++) own.setRGB(x, y, 0xff00ff00);
		ImageIO.write(own, "png", new File(converted, "icon.png"));
		fork = StackFileIcon.resourceFork(converted);
		family = fork==null ? null : IconServices68k.parseFamily(FinderIcons68k.byId(fork, ResourceFile68k.fourcc("icns"), CUSTOM));
		check(family!=null && family.containsKey(ResourceFile68k.fourcc("ic09")) && !family.containsKey(ResourceFile68k.fourcc("icl8")), "icon.png gives the family, without the classic members");
		int[] green = family==null ? null : unpack(family.get(ResourceFile68k.fourcc("il32")), 32*32);
		check(green!=null && green[16*32+16]==0x00ff00, "il32 is icon.png made small");
		check(fork!=null && FinderIcons68k.byId(fork, ResourceFile68k.fourcc("icl8"), CUSTOM)==null, "no classic icl8 beside icon.png");

		if(ResourceFile68k.nativeForks()){
			//the stack file written by StackBundle carries the icon
			File iconStack = new File(home, "Icon Stack.hzb");
			File folder = StackBundle.create(iconStack);
			Files.write(new File(folder, "_stack.xml").toPath(), "<stackfile/>".getBytes(StandardCharsets.UTF_8));
			Files.write(new File(folder, "icl8_-16455.data").toPath(), icl8);
			Files.write(new File(folder, "ICN#_-16455.data").toPath(), icn);
			check(StackBundle.sync(new File(folder, "_stack.xml"))==null && iconStack.isFile(), "the stack file is written");
			check(hasCustomIcon(iconStack), "the stack file is marked kHasCustomIcon");
			byte[] written = ResourceFile68k.readForkBytes(iconStack, null);
			check(written!=null && FinderIcons68k.byId(written, ResourceFile68k.fourcc("icns"), CUSTOM)!=null, "the stack file's fork holds the icns");
			check(StackBundle.isPacked(iconStack), "still a stack file");

			//a stack without an icon: no fork, no flag
			File plainStack = new File(home, "Plain Stack.hzb");
			StackBundle.packFolder(plain, plainStack);
			check(!hasCustomIcon(plainStack) && ResourceFile68k.nativeForkLength(plainStack)==0, "a stack without an icon gets none");

			//a stack file written before icons: opening it gives it the icon once, and the stamp follows the file
			File withIcon = stackFolder(home, "With Icon.hzb");
			Files.write(new File(withIcon, "icl8_-16455.data").toPath(), icl8);
			File old = new File(home, "Old.hzb");
			StackBundle.packFolder(withIcon, old);
			new ProcessBuilder("xattr", "-c", old.getPath()).inheritIO().start().waitFor(); //as an older HyperZebra wrote it
			old.setLastModified(System.currentTimeMillis()-60000);
			check(!hasCustomIcon(old) && ResourceFile68k.nativeForkLength(old)==0, "the old file has no icon");
			File oldFolder = StackBundle.open(old);
			check(hasCustomIcon(old), "opening it gives it the icon");
			long time = old.lastModified();
			//a HyperZebra that stopped: its working folder is used again only while its note of the file's stamp is right
			StackBundle.forgetAll();
			Files.write(new File(oldFolder, "note.txt").toPath(), new byte[]{1});
			File again = StackBundle.open(old);
			check(new File(again, "note.txt").isFile(), "the stamp noted after the icon matches the file (working folder kept)");
			check(old.lastModified()==time, "the next open does not write the icon again");
			StackBundle.forgetAll();
		}else{
			TestSkip.part("the stack file checks need native resource forks (macOS)");
		}

		if(failures>0){ System.err.println(failures+" failure(s)"); System.exit(1); }
		System.out.println("StackFileIconTest passed");
	}

	private static File stackFolder(File home, String name) throws Exception {
		File f = new File(home, name);
		f.mkdirs();
		Files.write(new File(f, "_stack.xml").toPath(), "<stackfile/>".getBytes(StandardCharsets.UTF_8));
		return f;
	}

	private static boolean hasCustomIcon(File f){
		byte[] info = FinderInfo68k.nativeFinderInfo(f);
		return info!=null && (info[8]&0x04)!=0;
	}

	private static Map<Integer, byte[]> family(byte[] fork){
		return fork==null ? null : IconServices68k.parseFamily(FinderIcons68k.byId(fork, ResourceFile68k.fourcc("icns"), CUSTOM));
	}

	/** 32-bit planes of one colour, packed in runs. */
	private static byte[] planes(int n, int rgb){
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		for(int c = 0; c<3; c++){
			int v = rgb>>(16-8*c)&0xff;
			for(int left = n; left>0; ){
				int k = Math.min(130, left);
				if(k<3){ out.write(k-1); for(int j = 0; j<k; j++) out.write(v); }
				else{ out.write(0x80+k-3); out.write(v); }
				left -= k;
			}
		}
		return out.toByteArray();
	}

	/** 'it32': four bytes of zero, then the 128x128 planes. */
	private static byte[] it32(int rgb){
		byte[] p = planes(128*128, rgb), b = new byte[4+p.length];
		System.arraycopy(p, 0, b, 4, p.length);
		return b;
	}

	/** The red, green and blue planes of 'il32'/'is32' (runs as 'icns' packs them) as RGB pixels, or null. */
	private static int[] unpack(byte[] b, int n){
		if(b==null) return null;
		int[] out = new int[n];
		int at = 0;
		for(int c = 0; c<3; c++){
			int i = 0;
			while(i<n && at<b.length){
				int k = b[at++]&0xff;
				if(k<0x80){ for(int j = 0; j<=k && i<n; j++) out[i++] |= (b[at++]&0xff)<<(16-8*c); }
				else{ int v = b[at++]&0xff; for(int j = 0; j<k-125 && i<n; j++) out[i++] |= v<<(16-8*c); }
			}
			if(i<n) return null;
		}
		return at==b.length ? out : null;
	}

	private static void check(boolean ok, String what){
		if(ok) System.out.println("ok: "+what);
		else{ failures++; System.err.println("FAIL: "+what); }
	}
}
