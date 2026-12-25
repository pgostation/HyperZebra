import java.io.File;

/**
 * A custom-WDEF window shown over screen memory nothing ever drew (black on a direct-colour device) after the program drew
 * text on the Window Manager port elsewhere: the content must stay white. HyperCard's message box came up black around
 * its text: its WDEF only frames the structure (no erase), and the frame line's device writes made the host adopt the device
 * bytes of the same 32x32 tiles as the window's pixels - bytes that Java2D text on the screen port (the INIT icons at startup,
 * a WDEF title) had marked "written" across whole screen rows although it drew only a few columns. Run with a display.
 */
public class App68kWdefContentTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42ad,0xfe70);                   // draw counter
		// text on the screen through the colour Window Manager port (Java2D over the device), in rows the window will cover but columns it will not
		a.w(0x2078,0x0d2c,0x2f08,0xa873);     // SetPort(WMgrCPort)
		a.w(0x3f3c,0x0015,0xa887);            // TextFont(Helvetica): a host font, drawn with Java2D (an installed strike takes the QuickDraw mask path)
		a.w(0x3f3c,0x0014,0x3f3c,0x00c8,0xa893); // MoveTo(20, 200)
		a.peaPc("text");a.w(0xa884);          // DrawString
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0000,0x3f3c,0x0800,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(invisible, procID 128*16, behind -1, goAway)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);
		a.w(0x2f2d,0xff5c,0x3f3c,0x00b4,0x3f3c,0x0096,0x3f3c,0x0100,0xa91b); // MoveWindow(window, 180, 150, front)
		a.w(0x2f2d,0xff5c,0xa915);            // ShowWindow(window): the WDEF frames the structure on the screen
		a.w(0x3b7c,0x0001,0xfe5e);            // done flag
		a.label("loop"); // WaitNextEvent without sleeping: the scheduler polls (which adopt device writes) keep running
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x42a7,0x42a7,0xa860,0x4a5f);
		a.branch(0x60,"loop");
		a.label("bounds");a.w(80,80,280,380);
		a.label("title");a.pstr("Framed");
		a.label("text");a.pstr("Screen text");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
	}

	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WdefContentApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WDEF"),128,null,0,App68kWdefTest.wdef(false)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("no window");
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		if(!w.custom||process.memory.readLong(process.a5-400)<1)throw new AssertionError("the window is not run by the program's WDEF (draws="+process.memory.readLong(process.a5-400)+")");
		Thread.sleep(1000); // scheduler polls: device writes under the window get adopted there
		MacAppHost.HostWindow hw=MacAppHost.of(process).window(w.record);
		if(hw==null||hw.image==null)throw new AssertionError("no host image for the window");
		if(hw.imageWidth!=316||hw.imageHeight!=228)throw new AssertionError("the host window does not cover the structure: "+hw.imageWidth+"x"+hw.imageHeight);
		int corner=hw.image.getRGB(0,0)&0xffffff;int black=0,total=0;
		for(int y=21;y<hw.imageHeight-9;y++)for(int x=9;x<hw.imageWidth-9;x++){total++;if((hw.image.getRGB(x,y)&0xffffff)!=0xffffff)black++;}
		System.out.println("frame corner="+Integer.toHexString(corner)+" non-white content pixels="+black+"/"+total);
		if(corner!=0)throw new AssertionError("the WDEF's FrameRect did not reach the window's buffer");
		if(black!=0)throw new AssertionError(black+" content pixels are not white: never-drawn screen bytes were adopted as the window's pixels");
		System.out.println("68K WDEF content test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
