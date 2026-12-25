import java.io.File;

/**
 * UltraHyperDisc "other" sweep (Nov 6 2026), ｼｽﾃﾑｿﾌﾄｴﾃﾞｨﾀ 2.0: its documents are set in Nagahama, a 'FOND' in the Japanese range
 * (16638) in the program's own resources with one-byte 'NFNT's only. AppendResMenu must list the resource chain's own 'FOND' (the
 * program looks the document's font up in its Font menu, "font not found" otherwise), and the strike's two-byte codes are the script
 * system font's: read as Roman bytes every kanji came out as half-width kana and the missing-character box. The TSM half of that
 * sweep is in App68kTsmTest. Run with a display.
 */
public class App68kUltraHyperOtherTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42a7,0x3f3c,0x00c8);a.peaPc("title");a.w(0xa931,0x2b5f,0xff38); // NewMenu(200, "F") -> -200(A5)
		a.w(0x2f2d,0xff38,0x2f3c,0x464f,0x4e54,0xa94d);                       // AppendResMenu(menu, 'FONT')
		a.w(0x2f2d,0xff38,0x4267,0xa935);                                     // InsertMenu(menu, 0)
		a.w(0x7001,0x2b40,0xff5c);                                            // done -> -164(A5)
		a.label("loop");a.w(0xa9b4);a.branch(0x60,"loop");
		a.label("title");a.pstr("F");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=new File(dir,"UltraHyperOtherApp");
		ResourceFile68k rf=new ResourceFile68k(app);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FOND"),16638,"Test Kana",0,InstalledFonts68kTest.fond(16638,new int[][]{{12,0,3001}})));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FOND"),3000,"Test Roman",0,InstalledFonts68kTest.fond(3000,new int[][]{{12,0,3001}})));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("NFNT"),3001,null,0,InstalledFonts68kTest.nfnt()));
		rf.write();
		MacApp68k p=MacApp68k.launch(app,null);
		boolean done=App68kSmokeTest.waitForLong(p,-164,20000);
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		if(!done)throw new AssertionError("the program did not get past AppendResMenu");
		String menus=p.toolbox.menus.describeMenus();
		if(!menus.contains("\"Test Kana\""))throw new AssertionError("AppendResMenu 'FONT' should list the program's own 'FOND':\n"+menus);
		if(Fonts68k.numberOf("Test Kana")!=16638)throw new AssertionError("GetFNum of the program's family: "+Fonts68k.numberOf("Test Kana"));
		byte[] nichi={(byte)0x93,(byte)0xfa},hon={(byte)0x96,0x7b}; // 日, 本: the trail byte of the second is ASCII
		BitmapFont68k kana=p.toolbox.bitmapFont(16638,12,0),roman=p.toolbox.bitmapFont(3000,12,0);
		if(kana==null||roman==null)throw new AssertionError("no strikes");
		if(!kana.twoByte())throw new AssertionError("a one-byte strike of a Japanese family reads Shift-JIS");
		if(roman.twoByte()||roman.codes(nichi).length!=2)throw new AssertionError("a Roman family's strike stays one-byte");
		if(kana.codes(hon).length!=1||kana.width(hon)!=12)throw new AssertionError("a kanji in a one-byte Japanese strike is one full-width character, got width "+kana.width(hon));
		if(kana.width(new byte[]{'A'})!=roman.width(new byte[]{'A'}))throw new AssertionError("one-byte codes keep the strike's own glyphs");
		if(ink(kana.mask(nichi))==0||java.util.Arrays.equals(pixels(kana.mask(nichi)),pixels(kana.mask(hon))))throw new AssertionError("the kanji should have glyphs of their own, not the missing-character box");
		System.out.println("App68kUltraHyperOtherTest passed");
		System.exit(0);
	}
	static int[] pixels(java.awt.image.BufferedImage i){return i.getRGB(0,0,i.getWidth(),i.getHeight(),null,0,i.getWidth());}
	static int ink(java.awt.image.BufferedImage i){int n=0;for(int v:pixels(i))if((v>>>24)!=0)n++;return n;}
}
