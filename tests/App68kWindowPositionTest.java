import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * GetNewWindow must honour the extended 'WIND' template's positioning word (the word after the title): the ROM places
 * such a window on the main screen instead of leaving it at the template's bounds. Ultimate Spell's main window is
 * (40,40)-(440,600) with $300A (the alert position: centred, a third of the way down), which a real Mac centres on any
 * display - without it the window sat in the top-left corner of a large screen.
 *
 * Run with {@code -Dhz68k.screen=800x600}: the program opens WIND 128 ($300A), WIND 129 ($280A, centred) and WIND 130
 * (no positioning word, which must stay where the template says).
 */
public class App68kWindowPositionTest {
	static void word(ByteArrayOutputStream o,int v){o.write(v>>>8);o.write(v);}

	/** A 'WIND' template of (40,40)-(440,600), documentProc, visible, with the given title and positioning word (0: none). */
	static byte[] wind(String title,int positioning){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		word(o,40);word(o,40);word(o,440);word(o,600); // boundsRect
		word(o,0);                                     // procID: documentProc
		word(o,0x0100);                                // visible, filler
		word(o,0);                                     // goAwayFlag, filler
		word(o,0);word(o,0);                           // refCon
		byte[] t=title.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
		o.write(t.length);o.write(t,0,t.length);
		if(positioning!=0){if((o.size()&1)!=0)o.write(0);word(o,positioning);}
		return o.toByteArray();
	}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);        // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc); // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);        // CLR.L -(SP); _InitDialogs; _InitCursor
		for(int id=128;id<=130;id++)
			a.w(0x598f,0x3f3c,id,0x42a7,0x2f3c,0xffff,0xffff,0xa9bd,0x588f); // GetNewWindow(id,nil,-1), result dropped
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                      // TST.W (SP)+
		a.branch(0x60,"loop");
		return a.assemble();
	}

	static WindowManager68k.Window find(MacApp68k process,String title){
		for(WindowManager68k.Window w:process.toolbox.windows.order)if(title.equals(w.title))return w;
		throw new AssertionError("the application did not open the window \""+title+"\"");
	}

	static void waitFor(java.util.function.BooleanSupplier done,long millis) throws InterruptedException {
		long deadline=System.currentTimeMillis()+millis;while(!done.getAsBoolean()&&System.currentTimeMillis()<deadline)Thread.sleep(20);
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
	}

	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WindowPositionApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),128,null,0,wind("Alert",0x300a)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),129,null,0,wind("Centre",0x280a)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),130,null,0,wind("Plain",0)));
		rf.write();

		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<3))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<3)throw new AssertionError("the application did not open its windows: "+process.exitMessage);

		int[] screen=process.api.quickDraw().screenBounds();
		if(screen[3]!=800||screen[2]!=600)throw new AssertionError("run with -Dhz68k.screen=800x600; the screen is "+screen[3]+"x"+screen[2]);
		// 560x400 on an 800x600 screen: centred horizontally (120), and below the menu bar a third (80) or half (110) of the way down
		WindowManager68k.Window alert=find(process,"Alert");
		if(alert.left!=120||alert.top!=80)throw new AssertionError("$300A window at "+alert.left+","+alert.top+", wanted 120,80");
		WindowManager68k.Window centre=find(process,"Centre");
		if(centre.left!=120||centre.top!=110)throw new AssertionError("$280A window at "+centre.left+","+centre.top+", wanted 120,110");
		WindowManager68k.Window plain=find(process,"Plain");
		if(plain.left!=40||plain.top!=40)
			throw new AssertionError("a template without a positioning word moved: "+plain.left+","+plain.top);

		// The user drags a window past the screen's right edge (the display is larger than the program's screen): the program
		// keeps it at the edge, where it is entirely on its screen - HyperCard draws only the parts of its card window that lie
		// on a GDevice - while the native frame stays where it was dropped and points over it are shifted back
		MacAppHost host=MacAppHost.of(process);
		Thread.sleep(1000); // the window is shown and placed (its menu bar comes after it)
		host.injectWindowMove(plain.record,600,0);
		waitFor(()->plain.left==240,3000);
		if(plain.left!=240||plain.top!=40)throw new AssertionError("a window dragged 600 pixels right is at "+plain.left+","+plain.top+" for the program, wanted 240,40 (on its screen)");
		MacAppHost.HostWindow hw=host.window(plain.record);
		java.awt.Point shown=hw.canvas.getLocationOnScreen();
		java.awt.Point g=host.toGuest(new java.awt.Point(shown.x+10,shown.y+10));
		if(g.x!=250||g.y!=50)throw new AssertionError("a point 10,10 into the dragged window is "+g.x+","+g.y+" for the program, wanted 250,50");
		host.injectWindowMove(plain.record,-600,0);
		waitFor(()->plain.left==40,3000);
		if(plain.left!=40||hw.dispX!=0)throw new AssertionError("dragged back onto the screen, the window is at "+plain.left+" shown "+hw.dispX+" away");

		process.kill();Thread.sleep(300);
		System.out.println("68K window position test passed.");
		System.exit(0);
	}
}
