import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;

/**
 * The launcher's icon for a converted stack (.hzb): the custom 'icl8'/'ICN#' kept as raw .data files gives the 32x32
 * image, the 'ics8'/'ics#' the 16x16 one; the custom icon (-16455) wins over other IDs; a bundle with only the small
 * icon still answers a large request (and vice versa); a bundle without icon files answers null. Headless.
 */
public class StackBundleIconTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-bundle-icon").toFile();
		File bundle=new File(dir,"Story.hzb");bundle.mkdir();
		Files.write(new File(bundle,"_stack.xml").toPath(),"<stack/>".getBytes());
		check(FinderIcons68k.ofStackBundle(bundle,32)==null,"no icon files: null");

		// small icon only: ics8 all palette index 5 (a red), ics# mask with the left half set
		byte[] ics8=new byte[256];java.util.Arrays.fill(ics8,(byte)5);
		byte[] ics=new byte[64];for(int y=0;y<16;y++)ics[32+y*2]=(byte)0xff;
		Files.write(new File(bundle,"ics8_-16455.data").toPath(),ics8);
		Files.write(new File(bundle,"ics#_-16455.data").toPath(),ics);
		BufferedImage small=FinderIcons68k.ofStackBundle(bundle,16);
		check(small!=null&&small.getWidth()==16,"ics8 gives a 16x16 image");
		check(small!=null&&(small.getRGB(0,0)>>>24)==0xff&&(small.getRGB(0,0)&0xffffff)==(MacSystemPalette.rgb(5)&0xffffff),"left half painted from the palette");
		check(small!=null&&(small.getRGB(15,0)>>>24)==0,"right half masked out by ics#");
		BufferedImage large=FinderIcons68k.ofStackBundle(bundle,32);
		check(large!=null&&large.getWidth()==16,"without icl8 the 32px request still gets the small icon");

		// the large icon appears: ID 128 first, then the custom one, which must win
		byte[] icl8=new byte[1024];java.util.Arrays.fill(icl8,(byte)9);
		byte[] icn=new byte[256];java.util.Arrays.fill(icn,128,256,(byte)0xff);
		Files.write(new File(bundle,"icl8_128.data").toPath(),icl8);
		Files.write(new File(bundle,"ICN#_128.data").toPath(),icn);
		byte[] custom=new byte[1024];java.util.Arrays.fill(custom,(byte)7);
		Files.write(new File(bundle,"icl8_-16455.data").toPath(),custom);
		Files.write(new File(bundle,"ICN#_-16455.data").toPath(),icn);
		new File(bundle,"icl8_-16455.data").setLastModified(System.currentTimeMillis()+5000); // a fresh cache key
		large=FinderIcons68k.ofStackBundle(bundle,32);
		check(large!=null&&large.getWidth()==32,"icl8 gives a 32x32 image");
		check(large!=null&&(large.getRGB(3,3)&0xffffff)==(MacSystemPalette.rgb(7)&0xffffff),"the custom icon -16455 wins over ID 128");
		small=FinderIcons68k.ofStackBundle(bundle,16);
		check(small!=null&&small.getWidth()==16,"the 16px request keeps the ics8");

		// a stack just converted from HyperCard is listed before the autosave first writes its .hzb file: the open working
		// folder stands in (an existing item, the HZ tag, the custom icon read from the folder)
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());
		File packed=new File(dir,"Fresh.hzb").getCanonicalFile(); // the launcher keeps canonical paths (LauncherStore.identity)
		File work=StackBundle.create(packed);
		Files.write(new File(work,"icl8_-16455.data").toPath(),custom);
		Files.write(new File(work,"ICN#_-16455.data").toPath(),icn);
		check(!packed.exists(),"the .hzb file is not written yet");
		check(new LauncherStore.Item(packed.getPath(),LauncherStore.KIND_STACK,0).exists(),"its history entry counts as existing");
		check(GLauncher.isHyperZebraStack(packed),"it is a HyperZebra stack (HZ tag)");
		check(StackBundle.iconFolder(packed).equals(work),"its icons come from the working folder");
		StackBundle.discard(work);
		check(!new LauncherStore.Item(packed.getPath(),LauncherStore.KIND_STACK,0).exists(),"discarded: missing again");

		if(failures>0){System.err.println(failures+" failure(s)");System.exit(1);}
		System.out.println("StackBundleIconTest passed");
	}
}
