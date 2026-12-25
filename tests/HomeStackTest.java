import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * The Home stack made from a HyperCard Player distribution (HomeStack): when "home" is missing, the Player's Home is
 * converted - cards, scripts and every resource - into a folder stack that "start using" and "go home" can open. The
 * distribution is made up here: a "Home" stack (HCExport) with an XFCN and an icon in its resource fork, and a
 * "HyperCard Player" application whose icons, sounds, cursors and patterns Home borrows (not its code, dialogs or menus).
 */
public class HomeStackTest {
	static int failures;
	static void check(boolean ok, String what){ if(!ok){ failures++; System.out.println("FAIL: "+what); } }

	public static void main(String[] args) throws Exception {
		File dir = Files.createTempDirectory("hz-homestack").toFile();

		// no distribution beside an empty folder: nothing is made up
		File nowhere = new File(dir, "nowhere");
		check(!HomeStack.ensure(new File(dir, "missing"), nowhere) && !nowhere.exists(), "a missing source makes no folder");
		check(HomeStack.playerHome(dir)==null, "no distribution in an empty folder");

		// encoding follows the distribution's name
		check(HomeStack.encodingFor(new File("HyperCard Player 2.4.1/Home"))==StackTextEncoding.ROMAN, "US Player is Roman");
		check(HomeStack.encodingFor(new File("HyperCard Player J-2.4.1/Home"))==StackTextEncoding.JAPANESE, "J- Player is Japanese");
		check(HomeStack.encodingFor(new File("HyperCard Player J2.2/Home"))==StackTextEncoding.JAPANESE, "J2.2 Player is Japanese");

		File player = new File(dir, "HyperCard Player 2.4.1"); player.mkdirs();
		new File(dir, "HyperCard Player 1.0").mkdirs(); // a distribution without Home is passed over
		makeHome(new File(player, "Home"));
		makePlayer(new File(player, "HyperCard Player"));
		Files.write(new File(player, "Read Me").toPath(), "Read me".getBytes(StandardCharsets.US_ASCII));
		File source = HomeStack.playerHome(new File(dir, "nowhere"), dir);
		check(source!=null && source.equals(new File(player, "Home")), "the distribution's Home is found: "+source);
		if(source!=null){
			check(HomeStack.isStack(source), "the Player's Home is a stack: "+source);
			File app = HomeStack.playerApplication(source);
			check(app!=null && app.getName().startsWith("HyperCard"), "the Player application is found beside Home: "+app);
			check(HomeStack.playerApplication(new File(dir, "Home"))==null, "no application in an empty folder");
			File home = new File(dir, "home");
			long t0 = System.currentTimeMillis();
			check(HomeStack.ensure(source, home), "the Player's Home converts into a folder");
			System.out.println("HomeStackTest: converted "+source+" in "+(System.currentTimeMillis()-t0)+" ms");
			check(new File(home, "_stack.xml").isFile(), "_stack.xml is written");
			check(!new File(dir, "home.converting").exists(), "the scratch folder is gone");
			String xml = Files.readString(new File(home, "_stack.xml").toPath());
			check(xml.contains("<cardCount>") && xml.contains("<script>"), "the stack's cards and scripts are in the XML");
			check(xml.contains("<legacyTextEncoding>ROMAN</legacyTextEncoding>"), "a US Player's Home is converted as Roman text");
			// the standard Home resources every stack borrows: icons, patterns, sounds
			check(xml.contains("<pattern>"), "the pattern table is written");
			// card pictures were written before the XML
			int bitmaps = 0; for(File f: home.listFiles()) if(f.getName().startsWith("BMAP_") && f.length()>0) bitmaps++;
			check(bitmaps>0, "card/background pictures are written as BMAP_*.png");
			// the resources (from Home and the application) are registered in the XML and present as files
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("<media>\\s*<id>(-?\\d+)</id>\\s*<type>([^<]*)</type>\\s*<name>([^<]*)</name>\\s*<file>([^<]*)</file>").matcher(xml);
			java.util.Map<String,Integer> counts = new java.util.HashMap<String,Integer>();
			java.util.Set<String> ids = new java.util.HashSet<String>();
			java.util.Map<String,String> names = new java.util.HashMap<String,String>();
			int media = 0;
			while(m.find()){
				media++;
				counts.merge(m.group(2), 1, Integer::sum);
				ids.add(m.group(2)+m.group(1));
				names.put(m.group(2)+m.group(1), m.group(3));
				check(new File(home, m.group(4)).isFile(), "resource file exists: "+m.group(4));
			}
			check(media==10, "resources are registered in the XML ("+media+")");
			check(counts.getOrDefault("ICON",0)==5, "the standard icons come from the application ("+counts.get("ICON")+")");
			check(ids.contains("ICON1000") && ids.contains("ICON2002"), "ICON 1000 and 2002 are there");
			check("Home's own".equals(names.get("ICON1000")), "Home's own icon wins over the application's: "+names.get("ICON1000"));
			check(counts.getOrDefault("SND",0)==3, "the standard sounds come from the application ("+counts.get("SND")+")");
			check(counts.getOrDefault("CURS",0)==1, "cursors come from the application");
			check(counts.getOrDefault("PAT#",0)==1, "the pattern list comes from the application");
			check(xml.contains("<externalcommand") && new File(home, "XFCN_"+"").getParentFile().listFiles((d,n)->n.startsWith("XFCN_")).length==1, "Home's own external is kept");
			check(!counts.containsKey("CODE") && !counts.containsKey("DLOG") && !counts.containsKey("MENU"), "the application's code, dialogs and menus are left out");
			int cards = xml.split("<card>", -1).length-1;
			check(cards==3, "the cards are written ("+cards+")");
			check(xml.contains("go to card \"Last\""), "Home's stack script is kept");
			// a second ensure leaves the finished folder alone
			long stamp = new File(home, "_stack.xml").lastModified();
			check(HomeStack.ensure(source, home) && new File(home, "_stack.xml").lastModified()==stamp, "an existing folder is kept");
			System.out.println("HomeStackTest: "+cards+" cards, "+counts);
		}
		deleteTree(dir);
		if(failures>0){ System.out.println(failures+" failure(s)"); System.exit(1); }
		System.out.println("HomeStackTest passed");
	}
	/** A Home stack: three cards with a background picture, a stack script; ICON 1000 and an XFCN in its resource fork. */
	static void makeHome(File file) throws Exception {
		OStack s = new OStack(null);
		s.name = "Home"; s.width = 512; s.height = 342;
		s.legacyTextEncoding = StackTextEncoding.ROMAN;
		s.scriptList = new ArrayList<String>(Arrays.asList("on startUp", "  go to card \"Last\"", "end startUp"));
		OBackground bg = new OBackground(s);
		bg.id = 0x0902; s.bgCacheList.add(bg);
		bg.pict = new BufferedImage(s.width, s.height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = bg.pict.createGraphics();
		g.setColor(Color.WHITE); g.fillRect(0, 0, s.width, s.height); g.setColor(Color.BLACK); g.fillRect(0, 0, s.width, 30); g.dispose();
		String[] names = {"Home", "Stacks", "Last"};
		for(int i=0; i<names.length; i++){
			OCard card = new OCard(s);
			card.id = 0x0801+i; card.bgid = bg.id; card.name = names[i];
			s.cardIdList.add(card.id);
		}
		s.firstCard = 0x0801; s.firstBg = bg.id;
		Files.write(file.toPath(), HCExport.exportDataFork(s, StackTextEncoding.ROMAN));
		ResourceFile68k fork = new ResourceFile68k(file);
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ICON"), 1000, "Home's own", 0, icon(0x0F)));
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("XFCN"), 1, "Hello", 0, new byte[]{0x4E, 0x75})); // RTS
		fork.write();
		FinderInfo68k.write(file, Arrays.copyOf("STAKWILD".getBytes(StandardCharsets.US_ASCII), 16));
	}
	/** A HyperCard Player: a small 68K program whose resource fork also holds icons, sounds, a cursor, a pattern list, a dialog and a menu. */
	static void makePlayer(File file) throws Exception {
		ResourceFile68k fork = new ResourceFile68k(file);
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 0, null, 0, App68kSmokeTest.code0()));
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"), 1, "Main", 0, App68kSmokeTest.code1()));
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"), -1, null, 0, new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		int[] icons = {128, 129, 130, 1000, 2002};
		for(int id: icons) fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ICON"), id, "Icon "+id, 0, icon(id)));
		String[] sounds = {"Boing", "Harpsichord", "Silence"};
		for(int i=0; i<sounds.length; i++) fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("snd "), 8000+i, sounds[i], 0, sound(i)));
		byte[] cursor = new byte[68]; Arrays.fill(cursor, 0, 64, (byte)0xFF); cursor[65] = 8; cursor[67] = 8;
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CURS"), 128, "Busy", 0, cursor));
		byte[] patterns = new byte[2+8*2]; patterns[1] = 2; Arrays.fill(patterns, 2, 10, (byte)0xAA);
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("PAT#"), 0, null, 0, patterns));
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"), 128, null, 0, new byte[22]));
		fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("MENU"), 1, null, 0, new byte[16]));
		fork.write();
		FinderInfo68k.write(file, Arrays.copyOf("APPLWILD".getBytes(StandardCharsets.US_ASCII), 16));
	}
	/** A 32x32 1-bit icon with its mask, filled with a pattern from {@code seed}. */
	static byte[] icon(int seed){ byte[] b = new byte[256]; for(int i=0; i<128; i++) b[i] = (byte)(seed*31+i); Arrays.fill(b, 128, 256, (byte)0xFF); return b; }
	/** A format 1 'snd ': one sampled-sound bufferCmd and 64 bytes of 8-bit samples at 22 kHz. */
	static byte[] sound(int seed){
		ByteBuffer b = ByteBuffer.allocate(20+22+64);
		b.putShort((short)1).putShort((short)1).putShort((short)5).putInt(0x80).putShort((short)1).putShort((short)0x8051).putShort((short)0).putInt(20);
		b.putInt(0).putInt(64).putInt(0x56EE8BA3).putInt(0).putInt(0).put((byte)0).put((byte)60);
		for(int i=0; i<64; i++) b.put((byte)(128+(i%8<4 ? 40+seed : -40-seed)));
		return b.array();
	}
	static void deleteTree(File f){ File[] c=f.listFiles(); if(c!=null) for(File x:c) deleteTree(x); f.delete(); }
}
