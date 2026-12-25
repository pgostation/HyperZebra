import java.io.File;

/**
 * Bryce 2's way of showing its dialogs and pop-up palettes, and the two host details it depends on:
 * (1) ShowWindow with PaintWhite ($9DC) FALSE leaves the content alone - the window shows the screen that was under it, which
 * the program reads back through its port (Bryce darkens those pixels for its drop shadows; they were white boxes);
 * (2) 32-bit QuickDraw writes pixels as xRGB with a ZERO pad byte (Bryce's renderer marks finished pixels in that byte and
 * paints each pass's blocks with the pen: a pad of $FF stopped the render after the first, coarse pass);
 * (3) the window activated when it was the only one (Bryce's black backdrop) and later put behind others the program brought
 * in front with BringToFront stays behind when the OS activates it again. Run with a display.
 */
public class App68kPaintWhiteTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		// the "Front" window made first, invisible, in front (Bryce's palettes come up hidden during its splash screen)
		a.w(0x598f,0x42a7);a.peaPc("front");a.peaPc("frontTitle");
		a.w(0x3f3c,0x0000,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(invisible, plainDBox, behind -1)
		a.w(0x2b5f,0xff50);                   // MOVE.L (SP)+,-176(A5)
		// then the "Back" window, visible, at the back (Bryce's backdrop: GetNewWindow behind NIL) - the only visible window: painted red
		a.w(0x598f,0x42a7);a.peaPc("back");a.peaPc("backTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x42a7,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, plainDBox, behind NIL)
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54,0xa873);            // SetPort(back)
		a.w(0x2f3c,0x0000,0x00cd,0xa862);     // ForeColor(redColor)
		a.peaPc("all");a.w(0xa8a2);           // PaintRect(0,0,200,300)
		a.w(0x598f,0xa975,0x2b5f,0xff58);     // -168(A5) = TickCount
		a.label("wait");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.w(0x598f,0xa975,0x201f,0x90ad,0xff58,0x0c80,0x0000,0x003c); // TickCount - start < 60 ?
		a.branch(0x6d,"wait");                // BLT wait: one second for the host to activate Back
		// Front brought to front and shown with PaintWhite FALSE, as Bryce shows its palettes and dialogs (the host takes the
		// activation that follows BringToFront for the raise only, so Back stays the active window)
		a.w(0x2f2d,0xff50,0xa920);            // BringToFront(front)
		a.w(0x4278,0x09dc);                   // CLR.W PaintWhite
		a.w(0x2f2d,0xff50,0xa915);            // ShowWindow(front)
		a.w(0x31fc,0xffff,0x09dc);            // MOVE.W #-1,PaintWhite
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("back");a.w(100,100,300,400);
		a.label("backTitle");a.pstr("Back");
		a.label("front");a.w(150,150,250,350);
		a.label("frontTitle");a.pstr("Front");
		a.label("all");a.w(0,0,200,300);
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

	static MacAppHost.HostWindow window(MacApp68k process,String title){
		if(process.host==null)return null; // the toolbox is there a moment before the host
		for(MacAppHost.HostWindow hw:MacAppHost.of(process).windowsFrontToBack())if(title.equals(hw.title))return hw;
		return null;
	}
	/** The xRGB long at (x,y) of a 32-bit window buffer. */
	static int pixel(MacApp68k process,MacAppHost.HostWindow hw,int x,int y) throws Exception {return process.memory.readLong(hw.imageBase+y*hw.imageRowBytes+x*4);}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);} // the program's threads would keep the JVM up
	}
	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		final MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"PaintWhiteApp")),null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||window(process,"Front")==null||!window(process,"Front").visible))Thread.sleep(50);
		MacAppHost.HostWindow back=process.toolbox==null?null:window(process,"Back"),front=process.toolbox==null?null:window(process,"Front");
		if(back==null||front==null||!front.visible)throw new AssertionError("the application did not show its windows: "+process.exitMessage);
		Thread.sleep(1000); // past the host's half second of taking activations for echoes of its own restacking
		if(back.imageDepth!=32)throw new AssertionError("expected 32-bit window buffers, got "+back.imageDepth);
		int painted=pixel(process,back,10,10);
		if(painted!=0x00ff0000)throw new AssertionError(String.format("PaintRect red into a 32-bit buffer: $%08X, expected $00FF0000 (zero pad byte)",painted));
		// Front sits at 150,150 over Back (100,100 .. 400,300): its content took Back's red pixels instead of white
		int under=pixel(process,front,10,10)&0xffffff;
		if(under!=0xff0000)throw new AssertionError(String.format("ShowWindow with PaintWhite FALSE: the window should show the red window under it, got $%06X",under));
		// The OS activating Back again while the host still takes it for the active window keeps the program's stacking. Bryce's
		// backdrop was the active window (the only one shown) and stayed so: its palettes, custom-WDEF windows brought in front with
		// BringToFront, came up without taking the activation. That state is set here directly, then the OS activation arrives.
		final java.lang.reflect.Method osActivated=MacAppHost.class.getDeclaredMethod("osActivated",MacAppHost.HostWindow.class);osActivated.setAccessible(true);
		final java.lang.reflect.Field frontField=MacAppHost.class.getDeclaredField("frontWindow");frontField.setAccessible(true);
		final MacAppHost.HostWindow backWindow=back;
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){try{frontField.set(process.host,backWindow);osActivated.invoke(process.host,backWindow);}catch(Exception e){throw new RuntimeException(e);}}});
		Thread.sleep(300);
		java.util.List<MacAppHost.HostWindow> order=MacAppHost.of(process).windowsFrontToBack();
		if(order.indexOf(front)<0||order.indexOf(front)>order.indexOf(back))throw new AssertionError("an OS activation of the window behind must not raise it: "+App68kActivateOrderTest.order(order));
		System.out.println("68K PaintWhite test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
