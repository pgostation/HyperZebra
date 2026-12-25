import java.io.File;
import java.util.HashSet;
import java.util.Set;

/**
 * The "always anti-alias text in 68K applications" preference (Fonts68k.smoothText): text drawn into an 8-bit
 * GWorld goes through the mask path of HostQuickDraw68k.drawText, which is 1-bit by default and blends coverage
 * when the preference is on. The application draws a string into an 8-bit GWorld on launch and again on every
 * 'd' key; the test counts the distinct palette indices in the GWorld. Run with a display.
 */
public class App68kSmoothTextTest {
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
		a.w(0x0c40,0x0064);a.branch(0x66,"loop"); // not 'd'
		a.branch(0x61,"draw");a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);                          // ExitToShell
		a.label("draw");
		a.w(0x2f2d,0xff4c,0x42a7,0x7006,0xab1d); // SetGWorld(world,nil)
		a.peaPc("wbounds");a.w(0xa8a3);       // EraseRect(wbounds)
		a.w(0x3f3c,0x0018,0xa88a);            // TextSize(24)
		a.w(0x3f3c,0x0004,0x3f3c,0x0020,0xa893); // MoveTo(4,32)
		a.peaPc("hello");a.w(0xa884);        // DrawString
		a.w(0x2f2d,0xff5c,0x42a7,0x7006,0xab1d); // SetGWorld(window,nil)
		a.w(0x4e75);                          // RTS
		a.label("bounds");a.w(60,60,260,360);
		a.label("wbounds");a.w(0,0,40,120);
		a.label("title");a.pstr("Smooth");
		a.label("hello");a.pstr("Hello");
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

	/** Distinct 8-bit pixel values of the GWorld the application keeps at -180(A5). */
	static Set<Integer> worldValues(MacApp68k process) throws Exception {
		int world=process.memory.readLong(process.cpu.a[5]-180);
		Set<Integer> values=new HashSet<Integer>();if(world==0)return values;
		int[] px=process.api.quickDraw().windowPortPixels(world);byte[] raw=process.memory.raw();
		for(int y=0;y<px[3];y++)for(int x=0;x<px[2];x++)values.add(raw[px[0]+y*px[1]+x]&0xff);
		return values;
	}

	static Set<Integer> waitFor(MacApp68k process,boolean smooth) throws Exception {
		long deadline=System.currentTimeMillis()+10000;Set<Integer> values=worldValues(process);
		while(System.currentTimeMillis()<deadline&&!(values.contains(255)&&(values.size()>2)==smooth)){Thread.sleep(50);values=worldValues(process);}
		return values;
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
	}

	/** Key down + up, so a second press is not folded into an autoKey event. */
	static void press(MacApp68k process,int keyCode,char c){
		process.toolbox.events.postKey(EventManager68k.KEY_DOWN,keyCode,c,0);process.toolbox.events.postKey(EventManager68k.KEY_UP,keyCode,c,0);
	}

	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=buildApplication(new File(dir,"SmoothTextApp"));
		// PCARD's static initializer ORs in the user's "Anti-alias text" preference: load it first, or a machine where that
		// preference is on turns smoothing back on during launch and the plain-text half of the test fails
		Class.forName("PCARD");
		Fonts68k.smoothText=false;
		MacApp68k process=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		Set<Integer> plain=waitFor(process,false);
		System.out.println("1-bit text in the 8-bit GWorld: palette indices "+plain);
		if(!plain.contains(255))throw new AssertionError("DrawString did not draw into the GWorld");
		if(plain.size()!=2)throw new AssertionError("text drawn without the preference should only use black and white: "+plain);
		Fonts68k.smoothText=true;
		press(process,2,'d');
		Set<Integer> smooth=waitFor(process,true);
		System.out.println("anti-aliased text in the 8-bit GWorld: palette indices "+smooth);
		if(smooth.size()<=2)throw new AssertionError("the preference should blend grey levels into the GWorld: "+smooth);
		Fonts68k.smoothText=false;
		press(process,2,'d');
		Set<Integer> again=waitFor(process,false);
		if(again.size()!=2)throw new AssertionError("turning the preference off applies to the next drawing: "+again);
		press(process,12,'q');
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the application did not quit: "+process.exitMessage);
		System.out.println("68K smooth text test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
