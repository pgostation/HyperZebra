import java.io.File;

/**
 * Under a Japanese system a Roman-script font (Monaco, Times ...; not 0/1/3, which are Osaka) draws its one-byte characters
 * with its own glyphs, as KanjiTalk does: MacYahtzee's dice pips are DrawChar($A5) in Monaco 9 and showed as the half-width
 * katakana "･" (a one-pixel dot) instead of the bullet. A valid Shift-JIS pair still reads as Japanese, and the system font
 * keeps reading every byte as Japanese. CharWidth measures what is drawn.
 */
public class App68kRomanFontTextTest {
	static final int WIDTH_BULLET=-0x110,DONE=-0x142,PORT=-0x1f0;
	static int d(int offset){return offset&0xffff;}

	static byte[] program(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                  // PEA -4(A5); _InitGraf
		a.w(0x486d,d(PORT),0xa86f);                 // PEA PORT(A5); _OpenPort: TextFont needs a port
		a.w(0x3f3c,0x0004,0xa887);                  // MOVE.W #4,-(SP); _TextFont: Monaco
		a.w(0x3f3c,0x0009,0xa88a);                  // MOVE.W #9,-(SP); _TextSize
		a.w(0x4267,0x3f3c,0x00a5,0xa88d);           // CLR.W -(SP); MOVE.W #$A5,-(SP); _CharWidth
		a.w(0x3b5f,d(WIDTH_BULLET));                // MOVE.W (SP)+,WIDTH_BULLET(A5)
		a.w(0x3b7c,0x1234,d(DONE),0xa9f4);          // MOVE.W #$1234,DONE(A5); ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.language","Japanese");
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"RomanFontTextTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,program()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5+DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		Toolbox68k tb=process.toolbox;
		if(tb.encoding()!=StackTextEncoding.JAPANESE)throw new AssertionError("not a Japanese system: "+tb.encoding());

		java.awt.Font monaco=Fonts68k.font(4,9,0),times=Fonts68k.font(20,12,1),system=Fonts68k.font(0,12,0);
		expect(tb.decodeFor(monaco,new byte[]{(byte)0xa5}),"\u2022","$A5 in Monaco");
		expect(tb.decodeFor(times,new byte[]{'(',(byte)0xa9,')',' ','1','9','8','7'}),"(\u00a9) 1987","$A9 in Times Bold");
		expect(tb.decodeFor(monaco,new byte[]{'C',':','\\','x'}),"C:\\x","$5C in Monaco");
		expect(tb.decodeFor(monaco,new byte[]{'a',(byte)0x82,(byte)0xa0,(byte)0xa5,'b'}),"a\u3042\u2022b","a Shift-JIS pair beside a bullet in Monaco");
		expect(tb.decodeFor(monaco,new byte[]{(byte)0x8e,' '}),"\u00e9 ","a lead byte without a trail byte in Monaco");
		expect(tb.decodeFor(system,new byte[]{(byte)0xa5}),tb.decode(new byte[]{(byte)0xa5}),"$A5 in the system font (Osaka's)");
		if(!tb.decodeFor(system,new byte[]{(byte)0xa5}).equals("\uff65"))throw new AssertionError("the system font's $A5 is not the half-width katakana middle dot");
		if(Fonts68k.romanScript(Fonts68k.font(3,12,0))||Fonts68k.romanScript(Fonts68k.font(16384,12,0)))throw new AssertionError("Geneva/Osaka taken for Roman fonts");

		int measured=m.readWord(a5+WIDTH_BULLET),expected=Fonts68k.width(monaco,"\u2022");
		System.out.println("CharWidth($A5) in Monaco 9: "+measured+" (\u2022 "+expected+")");
		if(measured!=expected)throw new AssertionError("CharWidth($A5) in Monaco 9 is "+measured+", the bullet is "+expected);
		System.out.println("App68kRomanFontTextTest passed");
		System.exit(0);
	}
	static void expect(String got,String want,String what){
		if(!got.equals(want))throw new AssertionError(what+": \""+got+"\" instead of \""+want+"\"");
	}
}
