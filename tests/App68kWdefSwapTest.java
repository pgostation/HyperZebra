import java.io.File;

/**
 * A standard window (noGrowDocProc) opened hidden whose windowDefProc the program replaces with a definition of its own before
 * ShowWindow, as Apple's Movie XCMD 1.2 does for its "borderLess" movie windows (Wings -翼の軌跡-'s portrait came up with a
 * host title bar): from ShowWindow on the window is run by that WDEF - its regions shape the frame and the host window is bare.
 * Run with a display.
 */
public class App68kWdefSwapTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42ad,0xfe70);                   // draw counter
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0000,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(invisible, noGrowDocProc, behind -1, goAway)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);
		a.w(0x598f,0x2f3c,0x5744,0x4546,0x3f3c,0x0080,0xa9a0,0x201f); // D0 = GetResource('WDEF', 128)
		a.w(0x206d,0xff5c,0x2140,0x007e);     // window^.windowDefProc = D0
		a.w(0x2f2d,0xff5c,0x3f3c,0x00b4,0x3f3c,0x0096,0x3f3c,0x0100,0xa91b); // MoveWindow(window, 180, 150, front)
		a.w(0x2f2d,0xff5c,0xa915);            // ShowWindow(window)
		a.w(0x3b7c,0x0001,0xfe5e);            // done flag
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f);
		a.branch(0x60,"loop");
		a.label("bounds");a.w(80,80,280,380);
		a.label("title");a.pstr("Swapped");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WdefSwapApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WDEF"),128,null,0,App68kWdefTest.wdef()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("no window");
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		System.out.println("custom="+w.custom+" frame "+w.frameLeft+","+w.frameTop+" "+w.frameWidth+"x"+w.frameHeight+" draws="+process.memory.readLong(process.a5-400));
		if(!w.custom)throw new AssertionError("the window is not run by the definition the program put in windowDefProc");
		if(w.frameLeft!=-8||w.frameTop!=-20||w.frameWidth!=316||w.frameHeight!=228)throw new AssertionError("wCalcRgns' structure region did not shape the frame");
		if(process.memory.readLong(process.a5-400)<1)throw new AssertionError("the WDEF's wDraw did not run");
		Thread.sleep(500);
		MacAppHost.HostWindow hw=MacAppHost.of(process).window(w.record);
		if(hw==null||hw.image==null)throw new AssertionError("no host image for the window");
		System.out.println("host customFrame="+hw.customFrame+" decorated="+hw.decorated+" image "+hw.imageWidth+"x"+hw.imageHeight);
		if(!hw.customFrame||hw.decorated)throw new AssertionError("the host window kept its native frame");
		if(hw.imageWidth!=316||hw.imageHeight!=228)throw new AssertionError("the host window does not cover the structure: "+hw.imageWidth+"x"+hw.imageHeight);
		java.awt.Point at=hw.canvas.getLocationOnScreen();
		if(at.x!=MacAppHost.of(process).hostX(172)||at.y!=MacAppHost.of(process).hostY(130))throw new AssertionError("the bare window is not where the structure is: host "+at.x+","+at.y);
		if((hw.image.getRGB(0,0)&0xffffff)!=0)throw new AssertionError("the WDEF's FrameRect did not reach the window's buffer");
		System.out.println("68K swapped WDEF test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
