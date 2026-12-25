import java.io.File;

/**
 * Windows and dialogs a program opens partly beyond the screen it sees (a position saved on a larger display, a
 * layout for a taller one) end up on the usable display area instead of sticking out of it: the host moves the native
 * frame onto the display and the Window Manager's record follows, as after a drag. A window the program parks
 * entirely off-screen is left there. The screen programs see is the display's usable area (no macOS menu bar, no
 * Dock) under a classic menu-bar band, so screenBits.bounds-relative layouts stay clear of the Dock as well.
 * The program opens "Corner" (bottom-right, sticking out right and below), "High" (a document window whose title
 * bar would sit under the host menu bar) and "Parked" (a plain box at -3000,-3000: bare windows entirely off the display
 * are left alone, titled ones macOS would drag partly onto the display anyway) and "Full" (content at 0,0 over the menu bar,
 * title bar above the screen: the "full-screen window" trick; the program keeps that position - Chirac Attack hit-tests
 * GLOBAL click points against its buttons - while the native frame is shown on the display and points over it are
 * shifted back). Run with a display.
 */
public class App68kOnScreenTest {
	static byte[] code1(int[] corner){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		for(String name:new String[]{"corner","high","parked","full"}){
			a.w(0x598f,0x42a7);a.peaPc(name);a.peaPc(name+"Title");
			a.w(0x3f3c,0x0100,0x3f3c,name.equals("parked")?0x0002:0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, documentProc / plainDBox for the parked one, behind -1, goAway false, refCon 0)
			a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		}
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("corner");a.w(corner[0],corner[1],corner[2],corner[3]);
		a.label("cornerTitle");a.pstr("Corner");
		a.label("high");a.w(21,40,221,340);   // content right under the classic menu bar
		a.label("highTitle");a.pstr("High");
		a.label("parked");a.w(-3000,-3000,-2800,-2700);
		a.label("parkedTitle");a.pstr("Parked");
		a.label("full");a.w(0,0,200,300);
		a.label("fullTitle");a.pstr("Full");
		return a.assemble();
	}

	static File buildApplication(File file,int[] corner) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1(corner)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	static WindowManager68k.Window find(MacApp68k p,String title){for(WindowManager68k.Window w:p.toolbox.windows.order)if(title.equals(w.title))return w;throw new AssertionError("window "+title+" not found");}

	/** The native frame's bounds on the display (EDT). */
	static java.awt.Rectangle hostFrame(MacApp68k p,int record) throws Exception {
		final MacAppHost.HostWindow hw=MacAppHost.of(p.toolbox).window(record);final java.awt.Rectangle[] r=new java.awt.Rectangle[1];
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){r[0]=hw.window.getBounds();}});return r[0];
	}

	/** MoveWindow as the program calls it (on its own thread, at its next event); waits for the host to place the frame. */
	static void moveByProgram(MacApp68k p,final int record,final int left,final int top) throws Exception {
		final WindowManager68k wm=p.toolbox.windows;p.toolbox.laterAtEvent(new Runnable(){@Override public void run(){try{wm.move(record,left,top);}catch(M68kCpuException e){throw new RuntimeException(e);}}});
		Thread.sleep(800);
	}

	public static void main(String[] args) throws Exception {
		Class.forName("PCARD");MacAppHost.virtualScreen=null;MacAppHost.screenScale=DisplayZoom.ONE; // the display, whatever game screen the preferences name
		MacAppHost.wholeDisplayPreferred=false;run("display up to the largest screen of the time");
		MacAppHost.wholeDisplayPreferred=true;run("whole display");MacAppHost.wholeDisplayPreferred=false;
		MacAppHost.virtualScreen=new java.awt.Rectangle(0,0,800,600);MacAppHost.screenScale=DisplayZoom.ONE_OR_TWO; // a magnified game screen centred on the display (or at its origin when it does not fit)
		run("game screen");
		MacAppHost.virtualScreen=new java.awt.Rectangle(0,0,640,480);MacAppHost.screenScale=DisplayZoom.UP_TO_150; // as large as fits, up to 150%: not a whole magnification
		run("game screen up to 150%");
		System.out.println("68K on-screen window test passed.");
		System.exit(0);
	}

	static void run(String label) throws Exception {
		java.awt.Rectangle screen=MacAppHost.screenBounds(),usable=MacAppHost.usableDisplayBounds();
		System.out.println(label+": screen programs see "+screen+", usable display area "+usable);
		int wantWidth=usable.width,wantHeight=usable.height+MacAppHost.hiddenMenuBand(); // the band lies under the macOS menu bar, on the display elsewhere
		if(!MacAppHost.wholeDisplayPreferred){wantWidth=Math.min(wantWidth,MacAppHost.ERA_SCREEN_WIDTH);wantHeight=Math.min(wantHeight,MacAppHost.ERA_SCREEN_HEIGHT);}
		if(MacAppHost.virtualScreen==null&&(screen.width!=wantWidth||screen.height!=wantHeight))
			throw new AssertionError("the screen programs see must be the usable display area plus the menu bar band under the macOS menu bar"+(MacAppHost.wholeDisplayPreferred?"":", no larger than 1152x870")+": "+screen);
		// bottom-right corner: 100 pixels of a 300x200 window would be off the right edge, 50 off the bottom
		int[] corner={screen.height-150,screen.width-200,screen.height+50,screen.width+100};
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"OnScreenApp"),corner),null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<4))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<4)throw new AssertionError("the application did not open its windows: "+process.exitMessage);
		Thread.sleep(1500);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		MacAppHost host=MacAppHost.of(process.toolbox);
		java.awt.Rectangle allowed=MacAppHost.usableAreaAround(host.screenRect).intersection(host.screenRect); // the screen's part of the usable display
		WindowManager68k.Window c=find(process,"Corner"),h=find(process,"High"),parked=find(process,"Parked");
		java.awt.Rectangle cf=hostFrame(process,c.record),hf=hostFrame(process,h.record);
		System.out.println("Corner: record "+c.left+","+c.top+" "+c.width+"x"+c.height+" host frame "+cf);
		System.out.println("High: record "+h.left+","+h.top+" host frame "+hf);
		System.out.println("Parked: record "+parked.left+","+parked.top);
		if(c.width!=300||c.height!=200)throw new AssertionError("the corner window changed size");
		if(c.left+c.width>screen.width||c.top+c.height>screen.height)throw new AssertionError("the corner window still sticks out of the screen the program sees");
		if(c.left<0||c.top<MacAppHost.MENU_BAR_HEIGHT)throw new AssertionError("the corner window was moved off the other edge");
		if(!allowed.contains(cf))throw new AssertionError("the corner window's native frame "+cf+" is not within "+allowed);
		if(!allowed.contains(hf))throw new AssertionError("the high window's native frame "+hf+" is not within "+allowed);
		if(h.top<MacAppHost.MENU_BAR_HEIGHT||h.left!=40)throw new AssertionError("the high window's record does not follow its frame: "+h.left+","+h.top);
		// the content, not the frame: a Windows frame has borders on the left, right and bottom as well
		final MacAppHost.HostWindow hw=host.window(h.record);final java.awt.Point[] hc=new java.awt.Point[1];
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){hc[0]=hw.canvas.getLocationOnScreen();}});
		if(hc[0].x!=host.hostX(h.left)||hc[0].y!=host.hostY(h.top))throw new AssertionError("the high window's record and native frame disagree: content at "+hc[0]);
		if(parked.left!=-3000||parked.top!=-3000)throw new AssertionError("a bare window parked off-screen on purpose was moved");
		WindowManager68k.Window full=find(process,"Full");java.awt.Rectangle ff=hostFrame(process,full.record);
		System.out.println("Full: record "+full.left+","+full.top+" host frame "+ff);
		if(full.left!=0||full.top!=0)throw new AssertionError("a window laid over the menu bar was moved for the program: "+full.left+","+full.top);
		if(!allowed.contains(ff))throw new AssertionError("the full window's native frame "+ff+" is not within "+allowed);
		final MacAppHost.HostWindow fw=host.window(full.record);final java.awt.Point[] at=new java.awt.Point[1];
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){at[0]=fw.canvas.getLocationOnScreen();}});
		java.awt.Point guest=host.toGuest(new java.awt.Point(at[0].x+host.hostLen(10),at[0].y+host.hostLen(10)));
		if(guest.x!=10||guest.y!=10)throw new AssertionError("a point 10,10 into the full window reads as "+guest+" for the program");
		// The program moves a window back where the host had taken it from (何かon林檎 hangs its balloon over the screen's right
		// edge and hides a helper window below the screen, and put them back at every event while the host kept moving them
		// on): the place is the program's choice. Partly beyond the screen it stays there; wholly beyond, it is out of sight.
		moveByProgram(process,c.record,corner[1],corner[0]);
		final MacAppHost.HostWindow cw0=host.window(c.record);final java.awt.Point[] cc=new java.awt.Point[1];
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){cc[0]=cw0.canvas.getLocationOnScreen();}});
		if(c.left!=corner[1]||c.top!=corner[0]||cc[0].x!=host.hostX(corner[1])||cc[0].y!=host.hostY(corner[0]))
			throw new AssertionError("a window the program put back over the screen's edge was moved again: record "+c.left+","+c.top+", content at "+cc[0]);
		moveByProgram(process,c.record,40,screen.height+100);
		if(!cw0.window.isVisible()||c.top+c.height>screen.height)throw new AssertionError("a window first moved wholly below the screen was not brought onto it: record "+c.left+","+c.top);
		moveByProgram(process,c.record,40,screen.height+100);
		if(cw0.window.isVisible()||c.top!=screen.height+100)throw new AssertionError("a window the program put back below the screen is still shown, record "+c.left+","+c.top);
		moveByProgram(process,c.record,60,100);
		if(!cw0.window.isVisible()||c.left!=60||c.top!=100)throw new AssertionError("a window moved back onto the screen did not show again: record "+c.left+","+c.top);
		if(MacAppHost.virtualScreen!=null){ // the zoom setting changes while the program runs: the windows follow at once
			int before=host.scPct,oldChoice=MacAppHost.screenScale;
			MacAppHost.screenScale=before==100?DisplayZoom.UP_TO_150:DisplayZoom.ONE;MacApp68k.zoomChangedAll();Thread.sleep(800);
			if(host.scPct==before)throw new AssertionError("the magnification stayed "+before+"% after the zoom setting changed");
			final MacAppHost.HostWindow hw2=host.window(h.record);final java.awt.Point[] hc2=new java.awt.Point[1];
			javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){hc2[0]=hw2.canvas.getLocationOnScreen();}});
			if(hc2[0].x!=host.hostX(h.left)||hc2[0].y!=host.hostY(h.top))throw new AssertionError("after the zoom changed the high window is not at its position: content at "+hc2[0]+", expected "+host.hostX(h.left)+","+host.hostY(h.top));
			int expectW=host.hostLen(h.width);final int[] cw=new int[1];
			javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){cw[0]=hw2.canvas.getWidth();}});
			if(cw[0]!=expectW)throw new AssertionError("after the zoom changed the high window is "+cw[0]+" wide, expected "+expectW);
			System.out.println("Zoom changed live: "+before+"% -> "+host.scPct+"%");
			MacAppHost.screenScale=oldChoice;
		}
		process.kill();Thread.sleep(500);
	}
}
