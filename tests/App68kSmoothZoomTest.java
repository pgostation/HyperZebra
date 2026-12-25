import java.io.File;

/**
 * Smooth zoom (SmoothZoom) in a running 68K program: text drawn into an 8-bit GWorld goes into the GWorld's hi-res plane,
 * CopyBits carries those blocks into the window's plane, text drawn straight into the window is hi-res too, while a
 * PaintRect and a LineTo are scaled up from their 1x pixels (Bresenham: solid blocks; Scale2x+: the rectangle stays sharp and
 * the diagonal gets blended edges). ScrollRect moves the hi-res blocks along. The planes always stand for the 1x pixels.
 * The setting reaches the running program at once (the preference, its own launcher setting, back to the preference, off).
 * Run with a display; the planes are 2x whatever the zoom is (-Dhz68k.smoothscale, set before the VM starts).
 */
public class App68kSmoothZoomTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		a.w(0x4267,0x486d,0xff4c,0x3f3c,0x0008);a.peaPc("wbounds");a.w(0x42a7,0x42a7,0x42a7,0x7000,0xab1d,0x548f); // NewGWorld(&world(-180(A5)),8,&wbounds,nil,nil,0)
		a.branch(0x61,"draw");                // BSR draw
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x302d,0xff60,0x0c40,0x0003);a.branch(0x67,"key"); // event.what == keyDown
		a.branch(0x60,"loop");
		a.label("key");
		a.w(0x302d,0xff64,0x0240,0x00ff);     // MOVE.W message.low,D0; ANDI.W #$FF,D0
		a.w(0x0c40,0x0071);a.branch(0x67,"quit"); // 'q'
		a.w(0x0c40,0x0073);a.branch(0x67,"scroll"); // 's'
		a.w(0x0c40,0x0069);a.branch(0x67,"invert"); // 'i'
		a.w(0x0c40,0x0065);a.branch(0x67,"erase"); // 'e'
		a.w(0x0c40,0x0077);a.branch(0x67,"wipe"); // 'w'
		a.w(0x0c40,0x0064);a.branch(0x66,"loop"); // not 'd'
		a.branch(0x61,"draw");a.branch(0x60,"loop");
		a.label("scroll");                    // ScrollRect(&scrollArea,0,20,nil): the copied text moves 20 down
		a.peaPc("scrollArea");a.w(0x3f3c,0x0000,0x3f3c,0x0014,0x42a7,0xa8ef);
		a.branch(0x60,"loop");
		a.label("invert");                    // InvertRect(&irect): the scrolled text selected
		a.peaPc("irect");a.w(0xa8a4);
		a.branch(0x60,"loop");
		a.label("erase");                     // the GWorld's text erased with the same white, copied over the window's again
		a.w(0x2f2d,0xff4c,0x42a7,0x7006,0xab1d); // SetGWorld(world,nil)
		a.peaPc("wbounds");a.w(0xa8a3);       // EraseRect(wbounds)
		a.w(0x2f2d,0xff5c,0x42a7,0x7006,0xab1d); // SetGWorld(window,nil)
		a.w(0x202d,0xff4c,0x5480,0x2f00,0x202d,0xff5c,0x5480,0x2f00);
		a.peaPc("wbounds");a.peaPc("dbounds");a.w(0x3f3c,0x0000,0x42a7,0xa8ec);
		a.branch(0x60,"loop");
		a.label("wipe");                      // the GWorld's pixels cleared to index 0 (white) by the program's own loop, no QuickDraw, then copied over the window's
		a.w(0x206d,0xff4c,0x2068,0x0002,0x2050); // MOVEA.L world,A0; MOVEA.L portPixMap(A0),A0; MOVEA.L (A0),A0
		a.w(0x3228,0x0004,0x0241,0x3fff,0xc2fc,0x0028); // MOVE.W rowBytes(A0),D1; ANDI.W #$3FFF,D1; MULU.W #40,D1
		a.w(0x2250,0xe489,0x5341);            // MOVEA.L baseAddr(A0),A1; LSR.L #2,D1; SUBQ.W #1,D1
		a.w(0x4299,0x51c9,0xfffc);            // CLR.L (A1)+; DBF D1,*-2
		a.w(0x202d,0xff4c,0x5480,0x2f00,0x202d,0xff5c,0x5480,0x2f00);
		a.peaPc("wbounds");a.peaPc("dbounds");a.w(0x3f3c,0x0000,0x42a7,0xa8ec);
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);                          // ExitToShell
		a.label("draw");
		a.w(0x2f2d,0xff4c,0x42a7,0x7006,0xab1d); // SetGWorld(world,nil)
		a.peaPc("wbounds");a.w(0xa8a3);       // EraseRect(wbounds)
		a.w(0x3f3c,0x0018,0xa88a);            // TextSize(24)
		a.w(0x3f3c,0x0004,0x3f3c,0x0020,0xa893); // MoveTo(4,32)
		a.peaPc("hello");a.w(0xa884);        // DrawString
		a.w(0x2f2d,0xff5c,0x42a7,0x7006,0xab1d); // SetGWorld(window,nil)
		a.peaPc("content");a.w(0xa8a3);       // EraseRect(content)
		// CopyBits(&world->portBits,&window->portBits,&wbounds,&dbounds,srcCopy,nil)
		a.w(0x202d,0xff4c,0x5480,0x2f00,0x202d,0xff5c,0x5480,0x2f00);
		a.peaPc("wbounds");a.peaPc("dbounds");a.w(0x3f3c,0x0000,0x42a7,0xa8ec);
		a.peaPc("prect");a.w(0xa8a2);         // PaintRect(prect)
		a.w(0x3f3c,0x0050,0x3f3c,0x0050,0xa893,0x3f3c,0x0082,0x3f3c,0x0082,0xa891); // MoveTo(80,80); LineTo(130,130)
		a.w(0x3f3c,0x0018,0xa88a);            // TextSize(24)
		a.w(0x3f3c,0x0096,0x3f3c,0x00b4,0xa893); // MoveTo(150,180)
		a.peaPc("direct");a.w(0xa884);       // DrawString into the window itself
		a.w(0x4e75);                          // RTS
		a.label("bounds");a.w(60,60,260,360);
		a.label("content");a.w(0,0,200,300);
		a.label("wbounds");a.w(0,0,40,120);
		a.label("dbounds");a.w(10,10,50,130);
		a.label("prect");a.w(70,10,110,60);
		a.label("scrollArea");a.w(0,0,80,140);
		a.label("irect");a.w(30,10,70,130);
		a.label("title");a.pstr("Smooth zoom");
		a.label("hello");a.pstr("Hello");
		a.label("direct");a.pstr("Direct");
		return a.assemble();
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	private static int failures;
	private static void check(boolean ok,String what){System.out.println((ok?"ok   ":"FAIL ")+what);if(!ok)failures++;}

	/** Blocks in the buffer rectangle [x0,x1) x [y0,y1) whose hi-res pixels are not all one colour (detail beyond the 1x pixel). */
	static int detailed(SmoothZoom.Plane p,int x0,int y0,int x1,int y1){
		int n=0,s=p.s,stride=p.width*s;
		for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++){int c=p.hi[(y*s)*stride+x*s];boolean same=true;
			for(int j=0;j<s&&same;j++)for(int i=0;i<s;i++)if(p.hi[(y*s+j)*stride+x*s+i]!=c){same=false;break;}
			if(!same)n++;}
		return n;
	}
	/** Hi-res pixels of the rectangle that are neither black nor white. */
	static int blended(SmoothZoom.Plane p,int x0,int y0,int x1,int y1){
		int n=0,s=p.s,stride=p.width*s;
		for(int y=y0*s;y<y1*s;y++)for(int x=x0*s;x<x1*s;x++){int c=p.hi[y*stride+x]&0xffffff;if(c!=0&&c!=0xffffff)n++;}
		return n;
	}
	/** Whether every block of the rectangle is solid in the colour its 1x pixel has. */
	static boolean solid(SmoothZoom.Plane p,int x0,int y0,int x1,int y1){
		int s=p.s,stride=p.width*s;
		for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++){int c=p.snap[y*p.width+x];
			for(int j=0;j<s;j++)for(int i=0;i<s;i++)if(p.hi[(y*s+j)*stride+x*s+i]!=c)return false;}
		return true;
	}
	static int owned(SmoothZoom.Plane p,int x0,int y0,int x1,int y1){int n=0;for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++)if(p.own[y*p.width+x]!=0)n++;return n;}

	static SmoothZoom.Plane plane(MacApp68k process,int port) throws Exception {
		int[] px=process.api.quickDraw().windowPortPixels(port);
		return process.api.quickDraw().smooth.existing(process.memory.physical(px[0]));
	}
	/** Waits until the window's plane has hi-res blocks in the copied text (the program has drawn). */
	static SmoothZoom.Plane waitDrawn(MacApp68k process,int window,int x0,int y0,int x1,int y1) throws Exception {
		long deadline=System.currentTimeMillis()+10000;SmoothZoom.Plane p=null;
		while(System.currentTimeMillis()<deadline){p=plane(process,window);if(p!=null&&owned(p,x0,y0,x1,y1)>0)return p;Thread.sleep(50);}
		return p;
	}
	static boolean waitAlgorithm(SmoothZoom smooth,int algorithm) throws Exception {
		long deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&smooth.algorithm()!=algorithm)Thread.sleep(20);
		return smooth.algorithm()==algorithm;
	}
	static void press(MacApp68k process,int keyCode,char c){
		process.toolbox.events.postKey(EventManager68k.KEY_DOWN,keyCode,c,0);process.toolbox.events.postKey(EventManager68k.KEY_UP,keyCode,c,0);
	}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.smoothscale","2");
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
	}

	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=buildApplication(new File(dir,"SmoothZoomApp"));
		Class.forName("PCARD");Fonts68k.smoothText=false;
		MacAppHost.smoothZoom=SmoothZoom.BRESENHAM; // the preference (PCARD reads the user's; this test sets its own)
		MacApp68k process=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		SmoothZoom smooth=process.api.quickDraw().smooth;
		check(smooth.active()&&smooth.scale()==2&&smooth.algorithm()==SmoothZoom.BRESENHAM,"the smooth zoom is on: 2x planes, Bresenham");
		int window=process.toolbox.windows.order.get(0).record;
		SmoothZoom.Plane p=waitDrawn(process,window,10,10,130,50);
		check(p!=null,"the window's buffer has a plane");
		if(p==null)throw new AssertionError("no plane");
		Thread.sleep(500); // the drawing finishes (the window's text is drawn after the copy)
		int world=process.memory.readLong(process.cpu.a[5]-180);
		SmoothZoom.Plane gw=plane(process,world);
		check(gw!=null&&owned(gw,0,0,120,40)>0,"text drawn into the 8-bit GWorld went into its plane at 2x");
		int copied=detailed(p,10,10,130,50);
		check(copied>20,"CopyBits carried the hi-res text into the window ("+copied+" blocks with detail finer than a pixel)");
		check(p.snap[90*p.width+30]==0&&solid(p,12,72,58,108),"PaintRect is scaled up from its pixels: solid black blocks");
		int direct=detailed(p,150,150,300,190);
		check(direct>20,"text drawn straight into the window is hi-res ("+direct+" detailed blocks)");
		check(detailed(p,80,80,131,131)==0,"Bresenham keeps the 1x diagonal line as solid blocks");
		// the plane stands for the window's pixels as they are
		int[] px=process.api.quickDraw().windowPortPixels(window);int[] row=new int[px[2]];boolean same=true;
		int[] clut=px[4]<=8?process.api.quickDraw().mainDevicePalette():null;
		for(int y=0;y<px[3];y++){MacAppHost.readPixels(process.memory.raw(),px[0]+y*px[1],px[4],clut,px[2],row,0);for(int x=0;x<px[2];x++)if(row[x]!=p.snap[y*p.width+x]){same=false;break;}}
		check(same,"every block stands for its pixel's current colour");

		// ScrollRect: the copied text moves 20 pixels down, its hi-res blocks with it
		int before=detailed(p,10,30,130,70);
		press(process,1,'s');
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&detailed(p,10,30,130,70)<=before)Thread.sleep(50);
		Thread.sleep(300);
		int after=detailed(p,10,30,130,70);
		check(after>before&&after>=copied*3/4,"ScrollRect moved the hi-res text along ("+before+" -> "+after+" detailed blocks)");

		// InvertRect over the text: the 1x pixels and their hi-res blocks are inverted together, the glyphs stay smooth
		int white=p.snap[35*p.width+12];
		press(process,34,'i');
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&p.snap[35*p.width+12]==white)Thread.sleep(50);
		Thread.sleep(300);
		int inverted=detailed(p,10,30,130,70);
		check(p.snap[35*p.width+12]==(~white&0xffffff)&&inverted>=after*3/4,"InvertRect inverts the hi-res text with its pixels ("+inverted+" detailed blocks)");

		// the text erased with the same white it stood on: no hi-res glyph edges may stay where the 1x pixels kept their colour
		press(process,14,'e');
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&detailed(p,10,10,130,50)>0)Thread.sleep(50);
		int ghosts=detailed(p,10,10,130,50);
		check(ghosts==0,"background drawn again over hi-res text leaves no ghost edges ("+ghosts+" detailed blocks)");

		// the same with the program's own code wiping the GWorld (HyperCard's blitters clearing its offscreen card picture for a new stack)
		press(process,2,'d');
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&detailed(p,10,10,130,50)<=20)Thread.sleep(50);
		check(detailed(p,10,10,130,50)>20,"the text is drawn again");
		press(process,13,'w');
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&detailed(p,10,10,130,50)>0)Thread.sleep(50);
		ghosts=detailed(p,10,10,130,50);
		check(ghosts==0&&(gw==null||owned(gw,0,0,120,40)==0),"pixels the program itself writes white over hi-res text leave no ghost edges ("+ghosts+" detailed blocks)");

		// Scale2x+: the planes start again; the redraw puts the text back hi-res, the rectangle stays sharp, the diagonal gets blended edges
		MacAppHost.smoothZoom=SmoothZoom.SCALE2X;MacApp68k.smoothChangedAll(); // what the Mac application settings pop-up does
		waitAlgorithm(smooth,SmoothZoom.SCALE2X);
		press(process,2,'d');
		p=waitDrawn(process,window,10,10,130,50);Thread.sleep(500);
		check(p!=null&&p.algorithm==SmoothZoom.SCALE2X,"a new plane after the algorithm changed");
		check(p!=null&&solid(p,10,70,60,110),"Scale2x+ keeps the painted rectangle sharp");
		int edge=p==null?0:blended(p,78,78,133,133);
		check(edge>0,"Scale2x+ anti-aliases the 1x diagonal line ("+edge+" blended hi-res pixels)");
		check(p!=null&&detailed(p,10,10,130,50)>20,"the redrawn text is hi-res again");
		// the program's own setting wins over the preference, null follows it again, and off ends the planes
		process.smoothChanged(SmoothZoom.BICUBIC);
		check(waitAlgorithm(smooth,SmoothZoom.BICUBIC),"the program's own smooth zoom setting applies at once");
		process.smoothChanged(null);
		check(waitAlgorithm(smooth,SmoothZoom.SCALE2X),"without its own setting it follows the preference again");
		MacAppHost.smoothZoom=SmoothZoom.OFF;MacApp68k.smoothChangedAll();
		check(waitAlgorithm(smooth,SmoothZoom.OFF)&&!smooth.active()&&plane(process,window)==null,"off: no planes");
		press(process,12,'q');
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the application did not quit: "+process.exitMessage);
		if(failures>0){System.out.println(failures+" smooth zoom check(s) failed");System.exit(1);}
		System.out.println("68K smooth zoom test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
