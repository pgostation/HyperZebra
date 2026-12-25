import java.io.File;

/**
 * A shaped window: the program's WDEF answers wCalcRgns with BitMapToRegion of a 32x16 bitmap holding a cross (the way
 * Kingyo2's goldfish bowl converts its mask picture), so the structure region has three bands and the host window must take
 * that outline. The program installs its menu bar after creating the window, which rebuilds the host window as a frame: the
 * shape must survive the rebuild. Run with a display; the argument "windows" runs the in-window menu bar of Windows and Linux,
 * whose strip leaves the outline while the program is in the background.
 */
public class App68kWdefShapeTest {
	static byte[] wdef(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4e56,0xffe8,0x2f02);                  // LINK A6,#-24; MOVE.L D2,-(SP)
		a.w(0x206e,0x000e,0x42ae,0x0014);            // A0 = window; result = 0
		a.w(0x3228,0x0008,0x4441,0x3d41,0xfff8);     // content top = -portBits.bounds.top
		a.w(0x3428,0x000a,0x4442,0x3d42,0xfffa);     // content left
		a.w(0x302e,0x000c,0x0c40,0x0002);a.branch(0x67,"calc"); // message 2: wCalcRgns
		a.w(0x4a40);a.branch(0x67,"draw");                      // message 0: wDraw
		a.w(0x0c40,0x0001);a.branch(0x67,"hit");                // message 1: wHit
		a.branch(0x60,"done");
		a.label("calc");
		// BitMap at -24(A6): baseAddr = bits(PC), rowBytes 4, bounds (0,0,16,32)
		a.leaPc("bits",1);a.w(0x2d49,0xffe8);
		a.w(0x3d7c,0x0004,0xffec,0x426e,0xffee,0x426e,0xfff0,0x3d7c,0x0010,0xfff2,0x3d7c,0x0020,0xfff4);
		a.w(0x2f28,0x0072,0x486e,0xffe8,0xa8d7,0x548f);         // BitMapToRegion(strucRgn, &bitmap); drop the OSErr
		a.w(0x206e,0x000e,0x2f28,0x0072,0x3f2e,0xfffa,0x3f2e,0xfff8,0xa8e0); // OffsetRgn(strucRgn, content.left, content.top)
		a.w(0x206e,0x000e,0x2f28,0x0072,0x2f28,0x0076,0xa8dc);  // CopyRgn(strucRgn, contRgn)
		a.branch(0x60,"done");
		a.label("draw");
		a.w(0x52ad,0xfe70);                                     // ADDQ.L #1,-400(A5): draws counted
		a.branch(0x60,"done");
		a.label("hit");
		a.w(0x7001,0x2d40,0x0014);                              // wInContent
		a.label("done");
		a.w(0x241f,0x4e5e,0x205f,0x4fef,0x000c,0x4ed0);         // restore D2; UNLK; return popping 12 bytes
		a.label("bits");
		for(int row=0;row<16;row++)a.l(row>=4&&row<12?0xffffffff:0x00ffff00); // a cross: full rows 4-11, the middle 16 columns elsewhere
		return a.assemble();
	}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42ad,0xfe70);                   // draw counter
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0800,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, procID 128*16, behind -1, no goAway)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);
		// the menu bar comes after the window (Kingyo2's order): the host rebuilds the bare window as a frame
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(1,"File")
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54);a.peaPc("items");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff54,0x4267,0xa935);     // InsertMenu(menu,0)
		a.w(0xa937);                          // DrawMenuBar
		a.w(0x3b7c,0x0001,0xfe5e);            // done flag
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f);
		a.branch(0x60,"loop");
		a.label("bounds");a.w(80,80,96,112);
		a.label("title");a.pstr("Shaped");
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("Quit/Q");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		if(args.length>0&&args[0].equals("windows"))System.setProperty("os.name","Windows 10"); // the in-window menu bar of Windows and Linux
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WdefShapeApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WDEF"),128,null,0,wdef()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		final MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("no window");
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);Thread.sleep(800);
		if(!w.custom)throw new AssertionError("the window is not run by the program's WDEF");
		System.out.println("frame "+w.frameLeft+","+w.frameTop+" "+w.frameWidth+"x"+w.frameHeight+" shape="+(w.frameShape==null?"rect":w.frameShape.rects())+" draws="+process.memory.readLong(process.a5-400));
		if(w.frameLeft!=0||w.frameTop!=0||w.frameWidth!=32||w.frameHeight!=16)throw new AssertionError("the bitmap's region did not set the frame geometry");
		if(w.frameShape==null||w.frameShape.rects().size()!=3)throw new AssertionError("BitMapToRegion did not give the structure region the cross shape");
		int[] top=w.frameShape.rects().get(0),middle=w.frameShape.rects().get(1);
		if(top[0]!=0||top[1]!=8||top[2]!=4||top[3]!=24)throw new AssertionError("first band of the cross is wrong: "+java.util.Arrays.toString(top));
		if(middle[0]!=4||middle[1]!=0||middle[2]!=12||middle[3]!=32)throw new AssertionError("middle band of the cross is wrong: "+java.util.Arrays.toString(middle));
		if(!w.frameShape.contains(16,2)||w.frameShape.contains(2,2))throw new AssertionError("the frame shape (relative to the frame) is not the cross"); // the region was offset onto the window: the frame starts at the window
		final MacAppHost.HostWindow hw=MacAppHost.of(process).window(w.record);
		if(hw==null||hw.shape==null)throw new AssertionError("the host window has no shape");
		if(hw.frame==null)throw new AssertionError("the menu bar did not rebuild the window as a frame (the test would not cover the rebuild)");
		final java.awt.Shape[] applied=new java.awt.Shape[1];final java.awt.Point[] at=new java.awt.Point[1];
		javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){applied[0]=hw.window.getShape();at[0]=javax.swing.SwingUtilities.convertPoint(hw.canvas,0,0,hw.window);}});
		if(applied[0]==null)throw new AssertionError("the host window's shape was lost when the window was rebuilt as a frame");
		int sc=MacAppHost.of(process).scPct/100; // the host applies the shape in its own pixels (2x on an @2x screen preference)
		// the outline follows the canvas: below the menu bar where the bar sits inside the window (Windows, Linux), else at the window's top-left
		int dx=at[0].x,dy=at[0].y;
		if(applied[0].contains(dx+2*sc,dy+2*sc)||!applied[0].contains(dx+16*sc,dy+2*sc)||!applied[0].contains(dx+2*sc,dy+8*sc)||applied[0].contains(dx+2*sc,dy+14*sc))throw new AssertionError("the host shape is not the cross over the canvas (canvas at "+dx+","+dy+")");
		if(dy>0&&!applied[0].contains(2,dy/2))throw new AssertionError("the shape cuts off the menu bar inside the window");
		if(dy>0&&!GMenu.isMacOSX()){
			// in the background the in-window menu bar is left out of the outline (the canvas stays where it is)
			final java.awt.Shape[] back=new java.awt.Shape[2];final java.awt.Point[] moved=new java.awt.Point[1];
			javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){
				MacAppHost.of(process).setProgramActive(false);back[0]=hw.window.getShape();moved[0]=javax.swing.SwingUtilities.convertPoint(hw.canvas,0,0,hw.window);
				MacAppHost.of(process).setProgramActive(true);back[1]=hw.window.getShape();}});
			if(back[0]==null||back[0].contains(2,dy/2))throw new AssertionError("the menu bar of a shaped window still shows in the background");
			if(!moved[0].equals(at[0])||!back[0].contains(dx+16*sc,dy+2*sc)||back[0].contains(dx+2*sc,dy+2*sc))throw new AssertionError("the background outline is not the cross over the unmoved canvas");
			if(back[1]==null||!back[1].contains(2,dy/2))throw new AssertionError("the menu bar did not come back with the program in front");
		}
		System.out.println("canvas at "+dx+","+dy+" in the window");
		System.out.println("68K WDEF shape test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
