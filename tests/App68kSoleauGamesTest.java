import java.io.File;

/**
 * UltraHyperDisc Soleau Games (Nov 5 2026, Director 5 projectors). One program runs the three cases, then idles:
 * <ul>
 * <li>"teoffset": TEGetOffset below the last line is the end of the text, whatever h says: PrintOMatic Lite asks for the bottom
 * left of its page and takes the answer as the text that fit; 0 made it add empty pages for ever when an order form was printed.
 * On a line it still goes by h.</li>
 * <li>"transparent": CopyBits mode 36 between indexed PixMaps whose tables carry one ctSeed moves pixel values, stretched too:
 * Director draws stretched Background Transparent sprites into its stage buffer so; matched through the buffer's entries
 * Quarry's navy board came out pink.</li>
 * <li>"deviceseed": a PixMap whose table carries the device table's ctSeed is matched through the device: Ronnie's Resort's bright
 * green field box, drawn into that stage buffer, was the 'clut' 8 index of its colour.</li>
 * </ul>
 * Run with a display.
 */
public class App68kSoleauGamesTest {
	static final int TE=-240,BELOW=-242,TWO_LINES=-244,ON_LINE=-246,TABLE1=-250,TABLE2=-254,TABLE3=-258,PIX3=-262,DONE=-264,COPIED=-268,PAINTED=-272; // A5-relative

	/** A colour table of seven entries; the others are grey. */
	static void table(Mini68kAssembler a,int seed,int white,int navy,int third){
		a.l(seed);a.w(0,6);
		for(int i=0;i<7;i++){a.w(i);
			if(i==white)a.w(0xffff,0xffff,0xffff);else if(i==navy)a.w(0,0,0x5555);else if(i==third)a.w(0xffff,0xcccc,0xffff);else a.w(0x1000*i,0x1000*i,0x1000*i);}
	}
	/** A PixMap: baseAddr and pmTable are filled in at run time. */
	static void pixMap(Mini68kAssembler a,int size){
		a.l(0);a.w(0x8000|size);a.w(0,0,size,size);a.w(0,0);a.l(0);a.l(0x480000);a.l(0x480000);a.w(0,8,1,8);a.l(0);a.l(0);a.l(0);
	}
	static void stamp(Mini68kAssembler a,String pix,String bits,int table){
		a.leaPc(pix,0);a.peaPc(bits);a.w(0x209f);             // MOVE.L (SP)+,(A0): baseAddr
		a.w(0x43ed,table&0xffff,0x2149,0x002a);               // LEA table(A5),A1; MOVE.L A1,42(A0): pmTable
	}
	static void offset(Mini68kAssembler a,int result){        // pt in D0
		a.w(0x4267,0x2f00,0x2f2d,TE&0xffff,0xa83c,0x3b5f,result&0xffff); // CLR.W -(SP); MOVE.L D0,-(SP); MOVE.L TE(A5),-(SP); _TEGetOffset; MOVE.W (SP)+,result(A5)
	}
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x42a7,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa9bd,0x2057,0xa873); // GetNewWindow(128,nil,-1); MOVEA.L (SP),A0; SetPort (window stays on the stack as the argument)
		// teoffset
		a.w(0x42a7);a.peaPc("box");a.peaPc("box");a.w(0xa9d2,0x2b5f,TE&0xffff); // TENew(box,box)
		a.peaPc("text");a.w(0x2f3c,0,1,0x2f2d,TE&0xffff,0xa9cf);               // TESetText(text,1,te)
		a.w(0x203c,0x0100,0);offset(a,BELOW);                                   // (v 256, h 0)
		a.peaPc("text");a.w(0x2f3c,0,5,0x2f2d,TE&0xffff,0xa9cf);               // TESetText(text,5,te): two lines
		a.w(0x203c,0x0100,0);offset(a,TWO_LINES);
		a.w(0x206d,TE&0xffff,0x2050,0x7000,0x3028,0x0018,0x5240,0x4840);        // MOVEA.L TE(A5),A0; MOVEA.L (A0),A0; MOVEQ #0,D0; MOVE.W 24(A0),D0; ADDQ.W #1,D0; SWAP D0: the second line, h 0
		offset(a,ON_LINE);
		// transparent
		a.leaPc("table1",0);a.w(0x2b48,TABLE1&0xffff);a.leaPc("table2",0);a.w(0x2b48,TABLE2&0xffff);
		stamp(a,"source","sourceBits",TABLE1);stamp(a,"stage","stageBits",TABLE2);
		a.peaPc("source");a.peaPc("stage");a.peaPc("r4");a.peaPc("r8");a.w(0x3f3c,36,0x42a7,0xa8ec); // CopyBits(source,stage,r4,r8,transparent,nil)
		a.leaPc("stageBits",0);a.w(0x2b48,COPIED&0xffff);
		// deviceseed
		a.w(0x42a7,0xaa32,0x205f,0x2050,0x2068,0x0016,0x2050,0x2068,0x002a,0x2050,0x2010); // GetGDevice; down to gdPMap^^.pmTable^^; MOVE.L (A0),D0: ctSeed
		a.leaPc("table3",0);a.w(0x2080,0x2b48,TABLE3&0xffff);                  // MOVE.L D0,(A0); MOVE.L A0,TABLE3(A5)
		stamp(a,"pix3","bits3",TABLE3);
		a.leaPc("pix3",0);a.w(0x2b48,PIX3&0xffff);
		a.peaPc("port");a.w(0xaa00);                                            // OpenCPort(port)
		a.w(0x41ed,PIX3&0xffff,0x2f08,0xaa06);                                  // LEA PIX3(A5),A0; MOVE.L A0,-(SP); _SetPortPix
		a.peaPc("r8");a.w(0xa87b);                                              // ClipRect(r8)
		a.peaPc("navy");a.w(0xaa14);a.peaPc("r8");a.w(0xa8a2);                  // RGBForeColor(navy); PaintRect(r8)
		a.leaPc("bits3",0);a.w(0x2b48,PAINTED&0xffff);
		a.w(0x3b7c,1,DONE&0xffff);
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("box");a.w(0,0,200,300);
		a.label("r4");a.w(0,0,4,4);
		a.label("r8");a.w(0,0,8,8);
		a.label("navy");a.w(0,0,0x5555);
		a.label("text");a.w(0x6162,0x0d63,0x6400); // "ab\rcd"
		a.label("table1");table(a,0x123456,0,5,6);
		a.label("table2");table(a,0x123456,0,3,5);
		a.label("table3");table(a,0,0,1,2);
		a.label("source");pixMap(a,4);
		a.label("stage");pixMap(a,8);
		a.label("pix3");pixMap(a,8);
		a.label("sourceBits");for(int i=0;i<4;i++)a.w(0x0500,0x0500);
		a.label("stageBits");for(int i=0;i<32;i++)a.w(0x0707);
		a.label("bits3");for(int i=0;i<32;i++)a.w(0x0707);
		a.label("port");for(int i=0;i<54;i++)a.w(0);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.depth","8");
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"SoleauGamesApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),128,null,0,App68kUltraHyperGamesTest.wind(60,40,220,300,true)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,(byte)0x80,0,0x20,0,0,0,0x20,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;int a5=0;
		while(System.currentTimeMillis()<deadline&&!process.finished){if(process.toolbox!=null){a5=process.memory.readLong(0x904);if(a5!=0&&process.memory.readWord(a5+DONE)==1)break;}Thread.sleep(50);}
		if(a5==0||process.memory.readWord(a5+DONE)!=1)throw new AssertionError("the application did not finish: "+process.exitMessage);
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("teoffset")){
			int below=process.memory.readWord(a5+BELOW),two=process.memory.readWord(a5+TWO_LINES),line=process.memory.readWord(a5+ON_LINE);
			System.out.println("TEGetOffset: below one character "+below+", below two lines "+two+", second line h 0 "+line);
			if(below!=1||two!=5)throw new AssertionError("TEGetOffset below the last line should be teLength");
			if(line!=3)throw new AssertionError("TEGetOffset on the second line at h 0 should stay the start of that line");
		}
		if(only.isEmpty()||only.equals("transparent")){
			int stage=process.memory.readLong(a5+COPIED),painted=process.memory.readByte(stage),left=process.memory.readByte(stage+2);
			System.out.println("transparent into a table of one seed: source 5 -> "+painted+", background left "+left);
			if(painted!=5)throw new AssertionError("mode 36 between tables of one ctSeed should move the pixel value 5, got "+painted);
			if(left!=7)throw new AssertionError("mode 36 should leave the destination under white, got "+left);
		}
		if(only.isEmpty()||only.equals("deviceseed")){
			int value=process.memory.readByte(process.memory.readLong(a5+PAINTED));
			System.out.println("navy into a PixMap with the device table's seed: "+value);
			if(value!=241)throw new AssertionError("a table with the device's ctSeed should match through the device ('clut' 8 241), got "+value);
		}
		System.out.println("App68kSoleauGamesTest passed");
		System.exit(0);
	}
}
