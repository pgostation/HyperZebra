import java.io.File;

/**
 * Document windows in a Kaleidoscope scheme's frame on a 640x480 game screen. JumpStart 1st Grade 2001 opens its window hidden
 * at 40,40 20x20, then moves and sizes it over the whole screen (title bar out of sight above it) and shows it: framed by the
 * scheme at NewWindow, the host put the drawn title bar on the display inside the frame round the game screen - two title bars.
 * A window created hidden is framed when it is first shown, so that one is a backdrop with no frame of its own, while one shown
 * at an ordinary size keeps the scheme's frame. Dragging such a frame (DragWindow, MacAppHost.moveWindow by the user) puts it
 * where the user dragged it: a displacement left from before (a late native move report) was added again at every step of
 * the drag and the window ran ahead of the pointer. Past the game screen's edge only the frame goes: the program keeps the window
 * on its screen, or HyperCard stops drawing a card in a Kaleidoscope frame, which it draws only where it lies on a GDevice.
 * Run with a display.
 */
public class App68kThemedBackdropTest {
	/** Two hidden noGrowDocProc windows: W0 moved and sized over the screen, W1 left as it is; both shown. */
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		int[] slots={0xff5c,0xff58};
		for(int i=0;i<2;i++){
			a.w(0x598f,0x42a7);a.peaPc("r"+i);a.peaPc("t"+i);
			a.w(0x3f3c,0x0000,0x3f3c,4,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(hidden, noGrowDocProc, behind -1, goAway false, refCon 0)
			a.w(0x2b5f,slots[i]);                 // MOVE.L (SP)+,slot(A5)
		}
		a.w(0x2f2d,slots[0],0x3f3c,0,0x3f3c,0,0x4267,0xa91b);              // MoveWindow(W0, 0, 0, false)
		a.w(0x2f2d,slots[0],0x3f3c,640,0x3f3c,480,0x3f3c,0x0100,0xa91d);   // SizeWindow(W0, 640, 480, true)
		a.w(0x2f2d,slots[0],0xa915,0x2f2d,slots[1],0xa915);                // ShowWindow(W0); ShowWindow(W1)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("r0");a.w(40,40,60,60);a.label("t0");a.pstr("Game");
		a.label("r1");a.w(100,100,200,300);a.label("t1");a.pstr("Doc");
		return a.assemble();
	}

	static WindowManager68k.Window find(MacApp68k process,String title){
		for(WindowManager68k.Window w:process.toolbox.windows.order)if(title.equals(w.title))return w;
		throw new AssertionError("the program did not open the window \""+title+"\"");
	}

	/** A step of the user's drag: the window's content to {@code left},{@code top} on the display. */
	static void drag(MacApp68k process,WindowManager68k.Window win,int left,int top) throws InterruptedException {
		java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
		process.toolbox.laterAtEvent(()->{try{process.toolbox.windows.move(win.record,left,top,true);}catch(M68kException e){throw new RuntimeException(e);}finally{done.countDown();}});
		if(!done.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("the program takes no events");
		Thread.sleep(500);
	}
	/** The frame's content is shown at that virtual place of the display. */
	static void framedAt(MacAppHost host,MacAppHost.HostWindow d,int left,int top) throws Exception {
		java.awt.Point[] at=new java.awt.Point[1];
		javax.swing.SwingUtilities.invokeAndWait(()->at[0]=d.canvas.getLocationOnScreen());
		java.awt.Point want=new java.awt.Point(host.screenRect.x+host.hostLen(left),host.screenRect.y+host.hostLen(top));
		if(!at[0].equals(want))throw new AssertionError("the frame is at "+at[0]+", wanted "+want);
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}

	static void run() throws Exception {
		Class.forName("PCARD");MacAppHost.wholeDisplayPreferred=false;MacAppHost.screenScale=DisplayZoom.ONE;MacAppHost.screenTopLeft=false;
		MacAppHost.virtualScreen=new java.awt.Rectangle(0,0,640,480);
		KaleidoscopeScheme68k.testScheme=new KaleidoscopeScheme68k(KaleidoscopeSchemeTest.k2Window(),null,"k2 window");
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"ThemedBackdrop");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		try{
			long deadline=System.currentTimeMillis()+10000;
			while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<2||!process.toolbox.windows.order.get(0).visible||!process.toolbox.windows.order.get(1).visible))Thread.sleep(50);
			if(process.toolbox==null||process.toolbox.windows.order.size()<2)throw new AssertionError("the program did not open its windows: "+process.exitMessage);
			Thread.sleep(1500);
			if(process.finished)throw new AssertionError("the program stopped: "+process.exitMessage);
			MacAppHost host=MacAppHost.of(process.toolbox);
			WindowManager68k.Window game=find(process,"Game"),doc=find(process,"Doc");

			MacAppHost.HostWindow g=host.window(game.record);
			System.out.println("Game: "+game.left+","+game.top+" "+game.width+"x"+game.height+" theme "+(game.theme!=null)+" custom "+game.custom+", host backdrop "+g.backdrop+" customFrame "+g.customFrame+" at "+g.contentLeft+","+g.contentTop);
			if(game.theme!=null||game.custom)throw new AssertionError("the window shown over the whole screen took the scheme's frame");
			if(!g.backdrop||g.customFrame)throw new AssertionError("the window shown over the whole screen is no backdrop for the host");
			if(game.left!=0||game.top!=0||g.contentLeft!=0||g.contentTop!=0)throw new AssertionError("the full-screen window was moved: program "+game.left+","+game.top+", host "+g.contentLeft+","+g.contentTop);
			java.awt.Rectangle[] bar=new java.awt.Rectangle[1];
			javax.swing.SwingUtilities.invokeAndWait(()->bar[0]=host.screenBarBounds());
			if(bar[0]==null)throw new AssertionError("no frame round the game screen");

			MacAppHost.HostWindow d=host.window(doc.record);
			System.out.println("Doc: "+doc.left+","+doc.top+" theme "+(doc.theme!=null)+" custom "+doc.custom+", host customFrame "+d.customFrame+" "+d.width+"x"+d.height);
			if(doc.theme==null||!doc.custom||!d.customFrame)throw new AssertionError("the window shown at an ordinary size lost the scheme's frame");
			if(d.width!=200+2+2||d.height!=100+20+2)throw new AssertionError("the host does not show the frame round the content: "+d.width+"x"+d.height);

			// the user drags the frame (DragWindow) while a displacement from before is still set: the frame goes where dragged
			int left=d.contentLeft+30,top=d.contentTop+20;
			d.dispX=50;d.dispY=40;
			host.moveWindow(doc.record,left,top,true);
			Thread.sleep(800);
			java.awt.Point[] at=new java.awt.Point[1];
			javax.swing.SwingUtilities.invokeAndWait(()->at[0]=d.canvas.getLocationOnScreen());
			java.awt.Point want=new java.awt.Point(host.screenRect.x+host.hostLen(left),host.screenRect.y+host.hostLen(top));
			System.out.println("dragged to "+left+","+top+": frame at "+at[0]+", wanted "+want+", displacement "+d.dispX+","+d.dispY);
			if(!at[0].equals(want)||d.dispX!=0||d.dispY!=0)throw new AssertionError("the dragged frame is not where the user put it: "+at[0]+", wanted "+want);

			// dragged past the screen's right edge (WindowManager68k.move, as DragWindow does at each step): the frame is there, the program's window at the edge
			int width=d.width;
			drag(process,doc,700,120);
			if(d.contentLeft!=640-width||d.contentTop!=120-20)throw new AssertionError("the program's window went off its screen: "+d.contentLeft+","+d.contentTop);
			int shownLeft=700-(doc.left-d.contentLeft);
			framedAt(host,d,shownLeft,100);
			if(doc.left-(d.contentLeft)!=2)throw new AssertionError("frame and window record parted: "+doc.left+", frame "+d.contentLeft);
			java.awt.Point[] canvas=new java.awt.Point[1];
			javax.swing.SwingUtilities.invokeAndWait(()->canvas[0]=d.canvas.getLocationOnScreen());
			java.awt.Point guest=host.toGuest(new java.awt.Point(canvas[0].x+host.hostLen(10),canvas[0].y+host.hostLen(10)));
			if(guest.x!=d.contentLeft+10||guest.y!=d.contentTop+10)throw new AssertionError("a point in the dragged frame is "+guest+" for the program, frame at "+d.contentLeft+","+d.contentTop);
			// the next step of the drag does not add the displacement again
			drag(process,doc,720,130);
			framedAt(host,d,720-2,110);
			// back on the screen: nothing is displaced any more
			drag(process,doc,50,60);
			framedAt(host,d,50-2,40);
			if(d.dispX!=0||d.dispY!=0||d.contentLeft!=48||d.contentTop!=40)throw new AssertionError("dragged back the window is at "+d.contentLeft+","+d.contentTop+" shown "+d.dispX+","+d.dispY+" away");
			System.out.println("68K themed backdrop test passed.");
		}finally{process.kill();KaleidoscopeScheme68k.testScheme=null;}
	}
}
