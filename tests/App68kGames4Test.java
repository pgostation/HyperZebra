import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;

/**
 * SampleMacGames4 sweep (Nov 4 2026):
 * <ul>
 * <li>A SuperCard standalone ('RUNT' resource) with Japanese text in its data fork - the project - runs under the Japanese System
 * although its resources are the English runtime's: MazeBrew's Help field drew its Shift-JIS as Mac Roman.</li>
 * <li>Next to explicit (and animated) palette entries, the tolerant ones get screen colours too: Yoot Tower's palette is 189
 * tolerant colours plus 48 explicit animated ones, and its tower scene was matched to the System colours.</li>
 * <li>AnimatePalette shows on the screen when the front window has the same palette: Yoot Tower animates its sky through the tower
 * window while its floating windows, with that palette too, are in front.</li>
 * <li>BeginUpdate leaves an offscreen port current (the ROM never changes the port; HZ switches to the window only from another
 * window's port, for Nisus Writer): Escape Velocity paints and draws its main menu into its offscreen OpenCPort between
 * BeginUpdate and EndUpdate and CopyBits it into the window - the menu was black.</li>
 * <li>A BitMap with an OpenPort port's baseAddr (0 here, the screen) but the Mac Plus screen's rowBytes 64 and bounds 512x342
 * is the screen on a larger one too: the Fool's Errand Prologue CopyBits its story pages there; they went over low memory.
 * This section launches a program and needs a display.</li>
 * </ul>
 */
public class App68kGames4Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-games4-test").toFile();
		System.setProperty("user.home",root.getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("supercard"))superCardStandalone(root);
		if(only.isEmpty()||only.equals("tolerant"))tolerantNextToExplicit();
		if(only.isEmpty()||only.equals("animate"))animateThroughSharedPalette();
		if(only.isEmpty()||only.equals("update"))beginUpdateKeepsOffscreenPort();
		if(only.isEmpty()||only.equals("screen"))compactScreenBitMap(root);
		System.out.println("App68kGames4Test passed");
		System.exit(0);
	}

	static final int TOP=0x00fff000;
	static M68kMemory memory;static Mac68kApi api;static M68kCpu cpu;static Toolbox68k tb;
	static void boot() throws Exception {
		memory=new M68kMemory();api=new Mac68kApi(memory);cpu=new M68kCpu(memory,0x1000,api);
		int portVar=memory.allocate(4,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x7400);
		tb=api.application();tb.initializeLowMemory();
	}
	/** SetDepth(main device, 8, colour): the screen of a VM no program hosts is 32-bit otherwise. */
	static void indexedScreen() throws Exception {
		cpu.a[7]=TOP-4;api.handle(cpu,0xaa2a,0x7402);int device=memory.readLong(TOP-4);
		cpu.a[7]=TOP-12;memory.writeWord(cpu.a[7],1);memory.writeWord(cpu.a[7]+2,1);memory.writeWord(cpu.a[7]+4,8);memory.writeLong(cpu.a[7]+6,device);
		cpu.d[0]=0x0a13;api.handle(cpu,0xaaa2,0x7404);check((short)memory.readWord(TOP-2)==0,"SetDepth 8 on the main device");
	}
	static int window(int[] bounds) throws Exception {int w=tb.windows.create(0,WindowManager68k.WINDOW_SIZE,bounds,"",false,1,-1,false,0,true);tb.windows.show(w,true);return w;}

	static void superCardStandalone(File root) throws Exception {
		String old=System.getProperty("hz68k.language"),oldUi=PCARD.language;
		try{
			PCARD.language="English";System.clearProperty("hz68k.language");
			// the project: binary records with card texts between them
			ByteArrayOutputStream project=new ByteArrayOutputStream();
			byte[] help=StackTextEncoding.JAPANESE.encode("まず、Newボタンを押してください。いきなり、迷路の世界へ入り込みます。");
			for(int i=0;i<12;i++){for(int b=0;b<200;b++)project.write((b*37+i)&255);project.write(help);}
			File japanese=new File(root,"MazeBrew"),english=new File(root,"Other Program"),noRunt=new File(root,"Data Program");
			Files.write(japanese.toPath(),project.toByteArray());Files.write(noRunt.toPath(),project.toByteArray());
			ByteArrayOutputStream roman=new ByteArrayOutputStream();
			for(int i=0;i<12;i++){for(int b=0;b<200;b++)roman.write((b*37+i)&255);roman.write("First press the New button. You enter the maze at once.".getBytes("US-ASCII"));}
			Files.write(english.toPath(),roman.toByteArray());
			for(File f:new File[]{japanese,english}){ResourceFile68k rf=new ResourceFile68k(f);
				rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("RUNT"),0,null,0,new byte[0]));
				rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR#"),128,null,0,new byte[]{0,2,4,'O','p','e','n',4,'Q','u','i','t'}));rf.write();}
			ResourceFile68k other=new ResourceFile68k(noRunt);
			other.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR#"),128,null,0,new byte[]{0,2,4,'O','p','e','n',4,'Q','u','i','t'}));other.write();
			check(Files.size(japanese.toPath())==project.size(),"the data fork is the project");
			check(Toolbox68k.applicationEncoding(ResourceFile68k.open(japanese))==StackTextEncoding.JAPANESE,"a SuperCard standalone with Japanese card texts: Japanese System");
			check(Toolbox68k.applicationEncoding(ResourceFile68k.open(english))==StackTextEncoding.ROMAN,"an English one: U.S. System");
			check(Toolbox68k.applicationEncoding(ResourceFile68k.open(noRunt))==StackTextEncoding.ROMAN,"Japanese data of a program that is no SuperCard standalone does not count");
		}finally{PCARD.language=oldUi;if(old==null)System.clearProperty("hz68k.language");else System.setProperty("hz68k.language",old);}
	}

	static void tolerantNextToExplicit() throws Exception {
		boot();indexedScreen();QuickDraw68k qd=api.quickDraw();
		int[] before=qd.mainDevicePalette().clone();
		int[] rgb=new int[8],usage=new int[8],tolerance=new int[8];
		rgb[0]=0xffffff;usage[0]=2;
		rgb[1]=0x123456;usage[1]=2;rgb[2]=0x654321;usage[2]=2;rgb[3]=0x13579b;usage[3]=2; // tolerant, not on the screen
		rgb[4]=0xff0000;usage[4]=2;  // tolerant, the System table has it
		rgb[5]=0x222222;usage[5]=0xc;rgb[6]=0x444444;usage[6]=0xc; // explicit + animated
		rgb[7]=0x010203;usage[7]=2;tolerance[7]=0x5000; // tolerant with room: some System colour is close enough
		check(qd.loadDeviceColors(rgb,usage,tolerance),"the palette changes the screen");
		int[] after=qd.mainDevicePalette();
		check(after[5]==0x222222&&after[6]==0x444444,"explicit entries at their own index");
		check(after[1]==0x123456&&after[2]==0x654321&&after[3]==0x13579b,"tolerant colours the screen lacks get slots: "+Integer.toHexString(after[1]));
		check(after[4]==before[4],"a tolerant colour the screen has takes no slot");
		check(after[7]==before[7],"nor one within its tolerance");
		check(after[0]==0xffffff&&after[255]==0,"white and black stay");
	}

	/** NewPalette(entries, srcColors, usage, tolerance) of a colour table with these colours. */
	static int palette(int[] colours,int usage) throws Exception {
		int table=colorTable(colours);
		cpu.a[7]=TOP-14;memory.writeWord(cpu.a[7],0);memory.writeWord(cpu.a[7]+2,usage);memory.writeLong(cpu.a[7]+4,table);memory.writeWord(cpu.a[7]+8,colours.length);
		api.handle(cpu,0xaa91,0x7410);int p=memory.readLong(TOP-4);check(p!=0,"NewPalette");return p;
	}
	static int colorTable(int[] colours) throws Exception {
		byte[] t=new byte[8+8*colours.length];t[6]=(byte)((colours.length-1)>>8);t[7]=(byte)(colours.length-1);
		for(int i=0;i<colours.length;i++){int at=8+8*i;t[at+1]=(byte)i;for(int c=0;c<3;c++){int v=colours[i]>>>(16-8*c)&255;t[at+2+2*c]=(byte)v;t[at+3+2*c]=(byte)v;}}
		return api.createHandle(t);
	}
	static void setPalette(int w,int p) throws Exception {cpu.a[7]=TOP-10;memory.writeWord(cpu.a[7],1);memory.writeLong(cpu.a[7]+2,p);memory.writeLong(cpu.a[7]+6,w);api.handle(cpu,0xaa95,0x7412);}

	static void animateThroughSharedPalette() throws Exception {
		boot();indexedScreen();QuickDraw68k qd=api.quickDraw();
		int[] colours=new int[16];for(int i=0;i<16;i++)colours[i]=0x101010*i;
		int tower=window(new int[]{60,60,260,360}),floater=window(new int[]{40,400,140,480});
		check(tb.windows.frontWindow()==floater,"the floating window is in front");
		int p=palette(colours,0xc); // animated + explicit
		setPalette(tower,p);setPalette(floater,p);
		check(qd.mainDevicePalette()[3]==0x303030,"the front window's palette is on the screen");
		int sky=colorTable(new int[]{0x6699ff,0x6699ff,0x6699ff,0x6699ff});
		// AnimatePalette(tower, sky, srcIndex 0, dstEntry 3, length 2)
		cpu.a[7]=TOP-14;memory.writeWord(cpu.a[7],2);memory.writeWord(cpu.a[7]+2,3);memory.writeWord(cpu.a[7]+4,0);memory.writeLong(cpu.a[7]+6,sky);memory.writeLong(cpu.a[7]+10,tower);
		api.handle(cpu,0xaa9a,0x7414);
		check(qd.mainDevicePalette()[3]==0x6699ff&&qd.mainDevicePalette()[4]==0x6699ff,"animating the tower window's palette recolours the screen: "+Integer.toHexString(qd.mainDevicePalette()[3]));
		int other=palette(new int[]{0,0x111111,0x222222,0x333333,0x444444},0xc),back=window(new int[]{300,60,400,200});
		setPalette(back,other);tb.windows.select(floater);
		cpu.a[7]=TOP-14;memory.writeWord(cpu.a[7],1);memory.writeWord(cpu.a[7]+2,4);memory.writeWord(cpu.a[7]+4,0);memory.writeLong(cpu.a[7]+6,colorTable(new int[]{0xff00ff}));memory.writeLong(cpu.a[7]+10,back);
		api.handle(cpu,0xaa9a,0x7416);
		check(qd.mainDevicePalette()[4]==0x6699ff,"a palette that is not the active one leaves the screen alone");
	}

	static void beginUpdateKeepsOffscreenPort() throws Exception {
		boot();
		int w=window(new int[]{60,60,260,360}),other=window(new int[]{300,60,400,200});
		int bounds=memory.allocate(8,2);memory.writeWord(bounds+4,100);memory.writeWord(bounds+6,100);int result=memory.allocate(4,2);
		cpu.a[7]=TOP-22;memory.writeLong(cpu.a[7],0);memory.writeLong(cpu.a[7]+4,0);memory.writeLong(cpu.a[7]+8,0);memory.writeLong(cpu.a[7]+12,bounds);memory.writeWord(cpu.a[7]+16,8);memory.writeLong(cpu.a[7]+18,result);
		cpu.d[0]=0;api.handle(cpu,0xab1d,0x7420);int world=memory.readLong(result);check(world!=0,"NewGWorld");
		cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],0);memory.writeLong(cpu.a[7]+4,world);cpu.d[0]=6;api.handle(cpu,0xab1d,0x7422); // SetGWorld(world, nil)
		check(api.currentQuickDrawPort()==world,"the offscreen is the port");
		tb.windows.invalidate(w,0,0,200,300);
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],w);api.handle(cpu,0xa922,0x7424); // BeginUpdate(w)
		check(api.currentQuickDrawPort()==world,"BeginUpdate leaves an offscreen port current: "+Integer.toHexString(api.currentQuickDrawPort()));
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],w);api.handle(cpu,0xa923,0x7426); // EndUpdate(w)
		check(api.currentQuickDrawPort()==world,"and EndUpdate too");
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],other);api.handle(cpu,0xa873,0x7428); // SetPort(other window)
		tb.windows.invalidate(w,0,0,200,300);
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],w);api.handle(cpu,0xa922,0x742a);
		check(api.currentQuickDrawPort()==w,"from another window's port the updated window becomes the port (Nisus Writer)");
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],w);api.handle(cpu,0xa923,0x742c);
		check(api.currentQuickDrawPort()==other,"EndUpdate gives that port back");
	}

	static byte[] screenCode1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		// visible window (60,60)-(260,360)
		a.w(0x598f,0x42a7);a.peaPc("back");a.peaPc("backTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, in front)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x486d,0xfe70,0xa86f);            // PEA -400(A5); _OpenPort: a port of its own, the current one
		// the Mac Plus screen: {port's baseAddr, 64, (0,0,342,512)} at -280(A5)
		a.w(0x2b6d,0xfe72,0xfee8);            // MOVE.L -398(A5),-280(A5)
		a.w(0x3b7c,0x0040,0xfeec);            // MOVE.W #64,-276(A5)
		a.w(0x42ad,0xfeee);                   // CLR.L -274(A5)
		a.w(0x2b7c,0x0156,0x0200,0xfef2);     // MOVE.L #$01560200,-270(A5)
		// a black 16x16 BitMap at -260(A5)
		a.leaPc("bits",0);                    // LEA bits(PC),A0
		a.w(0x2b48,0xfefc);                   // MOVE.L A0,-260(A5)
		a.w(0x3b7c,0x0002,0xff00);            // MOVE.W #2,-256(A5)
		a.w(0x42ad,0xff02);                   // CLR.L -254(A5)
		a.w(0x2b7c,0x0010,0x0010,0xff06);     // MOVE.L #$00100010,-250(A5)
		// CopyBits(bitmap, screen, (0,0,16,16), (100,100,116,116), srcCopy, nil)
		a.w(0x486d,0xfefc,0x486d,0xfee8);a.peaPc("rect");a.peaPc("target");
		a.w(0x4267,0x42a7,0xa8ec);            // CLR.W -(SP); CLR.L -(SP); _CopyBits
		a.w(0x7001,0x2b40,0xfe5c);            // MOVEQ #1,D0; MOVE.L D0,-420(A5): done
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("back");a.w(60,60,260,360);
		a.label("backTitle");a.pstr("Back");
		a.label("rect");a.w(0,0,16,16);
		a.label("target");a.w(100,100,116,116);
		a.label("bits");for(int i=0;i<16;i++)a.w(0xffff);
		return a.assemble();
	}

	static void compactScreenBitMap(File root) throws Exception {
		File app=new File(root,"CompactScreenApp");
		ResourceFile68k rf=new ResourceFile68k(app);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,screenCode1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(app,null);
		if(!App68kSmokeTest.waitForLong(process,-420,20000))throw new AssertionError("the program did not finish: "+process.exitMessage);
		Thread.sleep(1000);
		WindowManager68k.Window back=null;for(WindowManager68k.Window w:process.toolbox.windows.order)if("Back".equals(w.title))back=w;
		check(back!=null,"the window is up");
		// global (100,100)-(116,116) = window local (40,40)-(56,56)
		check(TestPixels.rgb(process,back.record,45,45)==0,"the copy landed on the screen, in the window: "+Integer.toHexString(TestPixels.rgb(process,back.record,45,45)));
		check(TestPixels.rgb(process,back.record,70,70)==0xffffff,"outside the rectangle the window stays white");
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("  ok  "+what);}
}
