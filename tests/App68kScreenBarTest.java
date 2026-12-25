import java.io.File;

/**
 * The window frame round a full-screen program's game screen (MacAppHost.updateScreenBar): a program with a window covering its
 * whole 640x480 game screen (Woden's backdrop) gets a Platinum document window frame round the screen (no Kaleidoscope in the
 * test's System Folder), and dragging it moves the screen - every
 * native window goes along while the program's window records stay where they were and points still read the same for it.
 * A program with only ordinary windows on its game screen (iTunes) gets no bar, nor does a full-screen window on the display
 * itself. Run with a display.
 */
public class App68kScreenBarTest {
	/** Opens one visible window per {top,left,bottom,right,procID} and waits for events. */
	static byte[] code1(int[][] windows){return code1(windows,null);}
	/** {@code growLast} {left,top,width,height}: the last window is then moved and sized there (MoveWindow, SizeWindow). */
	static byte[] code1(int[][] windows,int[] growLast){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		for(int i=0;i<windows.length;i++){
			a.w(0x598f,0x42a7);a.peaPc("r"+i);a.peaPc("t"+i);
			a.w(0x3f3c,0x0100,0x3f3c,windows[i][4],0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, procID, behind -1, goAway false, refCon 0)
			a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		}
		if(growLast!=null){
			a.w(0x2f2d,0xff5c,0x3f3c,growLast[0],0x3f3c,growLast[1],0x4267,0xa91b);            // MoveWindow(w, h, v, false)
			a.w(0x2f2d,0xff5c,0x3f3c,growLast[2],0x3f3c,growLast[3],0x3f3c,0x0100,0xa91d);     // SizeWindow(w, width, height, true)
		}
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		for(int i=0;i<windows.length;i++){a.label("r"+i);a.w(windows[i][0],windows[i][1],windows[i][2],windows[i][3]);a.label("t"+i);a.pstr("W"+i);}
		return a.assemble();
	}

	static MacApp68k launch(String name,int[][] windows) throws Exception {return launch(name,windows,null);}
	static MacApp68k launch(String name,int[][] windows,int[] growLast) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1(windows,growLast)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<windows.length))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<windows.length)throw new AssertionError(name+" did not open its windows: "+process.exitMessage);
		Thread.sleep(1500);
		if(process.finished)throw new AssertionError(name+" stopped: "+process.exitMessage);
		return process;
	}

	static java.awt.Rectangle bar(final MacAppHost host) throws Exception {
		final java.awt.Rectangle[] r=new java.awt.Rectangle[1];
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){r[0]=host.screenBarBounds();}});return r[0];
	}
	static java.awt.Point content(final MacAppHost host,int record) throws Exception {
		final MacAppHost.HostWindow hw=host.window(record);final java.awt.Point[] p=new java.awt.Point[1];
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){p[0]=hw.canvas.getLocationOnScreen();}});return p[0];
	}

	static final int[][] FULL_SCREEN={{0,0,480,640,2},{60,40,260,340,0}}; // a backdrop over the whole screen and a game window
	static final int[][] ORDINARY={{60,40,260,340,0},{100,300,300,600,0}};

	public static void main(String[] args) throws Exception {
		Class.forName("PCARD");MacAppHost.wholeDisplayPreferred=false;MacAppHost.screenScale=DisplayZoom.ONE;
		MacAppHost.screenTopLeft=false; // centred whatever the place setting (macOS keeps the real one whatever user.home is)
		MacAppHost.virtualScreen=new java.awt.Rectangle(0,0,640,480);

		MacApp68k game=launch("ScreenBarGame",FULL_SCREEN);MacAppHost host=MacAppHost.of(game.toolbox);
		java.awt.Rectangle b=bar(host),screen=host.screenRect;
		System.out.println("full-screen program: screen "+screen+", bar "+b);
		if(b==null)throw new AssertionError("a program covering its game screen got no title bar");
		int[] o=host.screenBarOutsets();
		if(o[0]!=host.hostLen(22)||o[1]!=host.hostLen(6)||o[2]!=host.hostLen(6)||o[3]!=host.hostLen(6))throw new AssertionError("the frame is not Platinum's document window frame (22/6/6/6): "+java.util.Arrays.toString(o));
		if(b.x!=screen.x-o[1]||b.width!=screen.width+o[1]+o[3]||b.y+b.height!=screen.y||b.height!=o[0])throw new AssertionError("the title bar "+b+" is not right above the screen "+screen);
		// the place setting changed while the program runs: the screen goes to the display's top left (its frame still on the
		// display) and back to the centre
		java.awt.Rectangle place=MacAppHost.usableAreaAround(screen);
		MacAppHost.screenTopLeft=true;host.reposition(game);Thread.sleep(1000);
		java.awt.Rectangle tl=bar(host);System.out.println("top left: screen "+host.screenRect+", bar "+tl+", usable "+place);
		if(tl==null||tl.x!=place.x||tl.y!=place.y||host.screenRect.x!=place.x+o[1]||host.screenRect.y!=place.y+o[0])throw new AssertionError("the screen did not go to the top left: bar "+tl+", screen "+host.screenRect);
		MacAppHost.screenTopLeft=false;host.reposition(game);Thread.sleep(1000);
		System.out.println("centre again: screen "+host.screenRect);
		if(!host.screenRect.equals(screen))throw new AssertionError("the screen did not come back to the centre: "+host.screenRect+", was "+screen);
		WindowManager68k.Window doc=game.toolbox.windows.order.get(0).title.equals("W1")?game.toolbox.windows.order.get(0):game.toolbox.windows.order.get(1);
		int left=doc.left,top=doc.top;java.awt.Point before=content(host,doc.record);
		// a drag that stays on the display: up and to the left as far as there is room, at most 100 pixels
		java.awt.Rectangle usable=MacAppHost.usableAreaAround(screen);
		final int dx=-Math.min(100,b.x-usable.x),dy=-Math.min(100,b.y-usable.y);
		if(dx==0&&dy==0)throw new AssertionError("no room to move the screen on this display: "+usable);
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){host.dragScreenBar(dx,dy);}});
		Thread.sleep(1000); // past the settle pass and any late move report of the native windows
		java.awt.Point after=content(host,doc.record);java.awt.Rectangle b2=bar(host);
		System.out.println("dragged by "+dx+","+dy+": window content "+before+" -> "+after+", bar "+b2);
		if(after.x-before.x!=dx||after.y-before.y!=dy)throw new AssertionError("the window did not move with the screen: "+before+" -> "+after);
		if(b2==null||b2.x-b.x!=dx||b2.y-b.y!=dy)throw new AssertionError("the bar did not move with the screen: "+b+" -> "+b2);
		if(doc.left!=left||doc.top!=top)throw new AssertionError("moving the screen moved the window for the program: "+left+","+top+" -> "+doc.left+","+doc.top);
		java.awt.Point guest=host.toGuest(new java.awt.Point(after.x+host.hostLen(10),after.y+host.hostLen(10)));
		if(guest.x!=left+10||guest.y!=top+10)throw new AssertionError("a point 10,10 into the window reads as "+guest+" for the program");
		// far off the display: the screen stops at its edge with the bar still on it
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){host.dragScreenBar(-100000,-100000);}});
		java.awt.Rectangle b3=bar(host);System.out.println("dragged far off: bar "+b3+", usable "+usable);
		if(b3==null||b3.x!=usable.x||b3.y!=usable.y)throw new AssertionError("the screen was not kept on the display: title bar "+b3);
		game.kill();Thread.sleep(500);

		MacApp68k ordinary=launch("ScreenBarWindows",ORDINARY);
		java.awt.Rectangle ob=bar(MacAppHost.of(ordinary.toolbox));System.out.println("ordinary windows: bar "+ob);
		if(ob!=null)throw new AssertionError("a program with ordinary windows on its game screen got a title bar");
		ordinary.kill();Thread.sleep(500);

		// a document window grown over the whole screen keeps its own title bar: no frame round the screen. ClarisWorks' paint
		// window at its largest, 640x460 on a 640x480 screen at 2x, sat right under the screen's top - the native title bar
		// fewer program pixels high than the menu bar - and the frame came up outside it.
		MacAppHost.screenScale=DisplayZoom.UP_TO_200;
		MacApp68k grownApp=launch("ScreenBarGrown",new int[][]{{60,40,260,340,8}},new int[]{0,16,640,464});
		MacAppHost gh=MacAppHost.of(grownApp.toolbox);MacAppHost.HostWindow grown=gh.window(grownApp.toolbox.windows.order.get(0).record);
		java.awt.Rectangle gb=bar(gh);
		System.out.println("document window grown to "+grown.contentLeft+","+grown.contentTop+" "+grown.width+"x"+grown.height+" at "+gh.screenRect+": bar "+gb);
		if(grown.contentTop>20||grown.width<640)System.out.println("  (the window does not reach over the screen at this zoom on this display: checks nothing)");
		if(gb!=null)throw new AssertionError("a document window grown over the game screen brought up the frame round the screen");
		grownApp.kill();Thread.sleep(500);MacAppHost.screenScale=DisplayZoom.ONE;

		MacAppHost.virtualScreen=null; // the display: the screen is not the host's to move
		java.awt.Rectangle whole=MacAppHost.screenBounds();
		MacApp68k display=launch("ScreenBarDisplay",new int[][]{{0,0,whole.height,whole.width,2}});
		java.awt.Rectangle db=bar(MacAppHost.of(display.toolbox));System.out.println("full-screen program on the display: bar "+db);
		if(db!=null)throw new AssertionError("a full-screen program on the display got a title bar");
		display.kill();Thread.sleep(500);

		System.out.println("68K screen title bar test passed.");
		System.exit(0);
	}
}
