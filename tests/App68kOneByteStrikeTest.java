import java.io.File;

/**
 * Under a Japanese system a program's (or stack's) own Roman-script strike - FOND 132 with one NFNT, as ブレイヴパーソン's "biru
 * font" map tiles - is laid out one byte per glyph, Shift-JIS lead+trail pairs included, as on a real Japanese Mac OS 9 with
 * HyperCard J-2.3: TextEdit measures a centred line by the bytes' own widths (it read a pair as one kanji, which the strike took
 * for '?', so each pair measured one glyph short and the line sat half a glyph right), CharByte in the port's font says one-byte,
 * and decodeFor gives every byte back. A host font standing in for a Roman number keeps reading pairs as Japanese
 * (App68kRomanFontTextTest).
 */
public class App68kOneByteStrikeTest {
	static final int WIDTH_QD=-0x110,CHARBYTE=-0x112,TE=-0x120,LEFT=-0x124,RIGHT=-0x128,DONE=-0x142,PORT=-0x1f0;
	static int d(int offset){return offset&0xffff;}

	static byte[] program(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                  // PEA -4(A5); _InitGraf
		a.w(0x486d,d(PORT),0xa86f);                 // PEA PORT(A5); _OpenPort
		a.w(0xa9cc);                                // _TEInit
		a.w(0x3f3c,132,0xa887);                     // TextFont(132): the program's own strike
		a.w(0x3f3c,12,0xa88a);                      // TextSize(12)
		a.w(0x4267);a.peaPc("text");a.w(0x3f3c,0,0x3f3c,4,0xa886);a.w(0x3b5f,d(WIDTH_QD)); // TextWidth(text,0,4)
		a.w(0x4267);a.peaPc("text");a.w(0x3f3c,1,0x2f3c,0x8206,0x0010,0xa8b5);a.w(0x3b5f,d(CHARBYTE)); // CharByte(text,1)
		a.w(0x598f);a.peaPc("rect");a.peaPc("rect");a.w(0xa9d2);a.w(0x2b5f,d(TE)); // TENew(rect,rect)
		a.peaPc("text");a.w(0x2f3c,0,4,0x2f2d,d(TE),0xa9cf);   // TESetText(text,4,hTE)
		a.w(0x3f3c,1,0x2f2d,d(TE),0xa9df);                     // TESetAlignment(teCenter,hTE)
		a.w(0x2f2d,d(TE),0xa9d0);                              // TECalText(hTE)
		a.w(0x42a7,0x3f3c,0,0x2f2d,d(TE),0x3f3c,8,0xa83d);a.w(0x2b5f,d(LEFT));  // TEGetPoint(0,hTE)
		a.w(0x42a7,0x3f3c,4,0x2f2d,d(TE),0x3f3c,8,0xa83d);a.w(0x2b5f,d(RIGHT)); // TEGetPoint(4,hTE)
		a.w(0x3b7c,0x1234,d(DONE),0xa9f4);          // MOVE.W #$1234,DONE(A5); ExitToShell
		a.label("rect");a.w(0,0,40,100);
		a.label("text");a.w(0x4182,0xa042);         // "A", the Shift-JIS pair $82A0 (あ), "B"
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.language","Japanese");
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"OneByteStrikeTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,program()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		// 'A' 3 px, 'B' 4 px, every other byte the 2-px missing glyph
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FOND"),132,"biru font",0,InstalledFonts68kTest.fond(132,new int[][]{{12,0,3001}})));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("NFNT"),3001,null,0,InstalledFonts68kTest.nfnt()));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5+DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		Toolbox68k tb=process.toolbox;
		if(tb.encoding()!=StackTextEncoding.JAPANESE)throw new AssertionError("not a Japanese system: "+tb.encoding());

		int qd=(short)m.readWord(a5+WIDTH_QD),charByte=(short)m.readWord(a5+CHARBYTE);
		int left=(short)m.readWord(a5+LEFT+2),right=(short)m.readWord(a5+RIGHT+2);
		System.out.println("TextWidth "+qd+", CharByte(1) "+charByte+", TE centred line "+left+".."+right);
		if(qd!=11)throw new AssertionError("TextWidth of A,$82,$A0,B in the strike is "+qd+", not 3+2+2+4");
		if(charByte!=0)throw new AssertionError("CharByte in a one-byte strike is "+charByte+": $82 taken for a lead byte");
		if(right-left!=11)throw new AssertionError("TextEdit measured the line "+(right-left)+" px wide, the strike's bytes are 11");
		if(left!=(100-11)/2)throw new AssertionError("the centred line starts at "+left+", not "+(100-11)/2);

		java.awt.Font strike=tb.bitmapFont(132,12,0);
		if(strike==null||!Fonts68k.oneByteStrike(strike))throw new AssertionError("FOND 132 is not a one-byte strike: "+strike);
		byte[] all=new byte[256];for(int i=0;i<256;i++)all[i]=(byte)i;
		String s=tb.decodeFor(strike,all);
		if(s.length()!=256||!java.util.Arrays.equals(((BitmapFont68k)strike).encode(s),all))throw new AssertionError("decodeFor does not give every byte of the strike back: "+s.length()+" characters");
		if(tb.readsPairs(strike)||!tb.readsPairs(Fonts68k.font(4,9,0))||!tb.readsPairs(Fonts68k.font(0,12,0)))throw new AssertionError("readsPairs: only the strike is one byte per character");
		System.out.println("App68kOneByteStrikeTest passed");
		System.exit(0);
	}
}
