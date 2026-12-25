import java.io.File;

/**
 * A custom WDEF window grown by the program itself: wHit answers wInGrow in the content's bottom-right corner, GrowWindow
 * tracks the mouse and sends the WDEF wGrow with the prospective content rectangle (drawn, erased, drawn ... erased), the
 * program then calls SizeWindow with the result. The WDEF's wCalcRgns also cuts a 20x20 notch out of the structure's
 * top-left corner, which the host window must take as its shape. Run with a display.
 */
public class App68kWdefGrowTest {
	static byte[] wdef(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4e56,0xffe8,0x2f02);                  // LINK A6,#-24; MOVE.L D2,-(SP)
		a.w(0x206e,0x000e,0x42ae,0x0014);            // A0 = window; result = 0
		a.w(0x3228,0x0008,0x4441,0x3d41,0xfff8);     // content top = -portBits.bounds.top
		a.w(0x3428,0x000a,0x4442,0x3d42,0xfffa);     // content left
		a.w(0xd268,0x0014,0x3d41,0xfffc);            // bottom = top + portRect.bottom
		a.w(0xd468,0x0016,0x3d42,0xfffe);            // right = left + portRect.right
		a.w(0x322e,0xfff8,0x0441,0x0014,0x3d41,0xfff0); // struc.top = content.top - 20
		a.w(0x322e,0xfffa,0x5141,0x3d41,0xfff2);     // struc.left = content.left - 8
		a.w(0x322e,0xfffc,0x5041,0x3d41,0xfff4);     // struc.bottom = content.bottom + 8
		a.w(0x322e,0xfffe,0x5041,0x3d41,0xfff6);     // struc.right = content.right + 8
		a.w(0x302e,0x000c,0x0c40,0x0002);a.branch(0x67,"calc"); // wCalcRgns
		a.w(0x4a40);a.branch(0x67,"draw");                      // wDraw
		a.w(0x0c40,0x0001);a.branch(0x67,"hit");                // wHit
		a.w(0x0c40,0x0005);a.branch(0x67,"grow");               // wGrow
		a.branch(0x60,"done");
		a.label("calc");
		a.w(0x2f28,0x0072,0x486e,0xfff0,0xa8df);                // RectRgn(strucRgn, struc)
		a.w(0x206e,0x000e,0x2f28,0x0076,0x486e,0xfff8,0xa8df);  // RectRgn(contRgn, content)
		a.w(0x598f,0xa8d8,0x241f);                              // D2 = NewRgn
		a.w(0x322e,0xfff0,0x3d41,0xffe8,0x0641,0x0014,0x3d41,0xffec); // notch top/bottom = struc.top .. +20
		a.w(0x322e,0xfff2,0x3d41,0xffea,0x0641,0x0014,0x3d41,0xffee); // notch left/right = struc.left .. +20
		a.w(0x2f02,0x486e,0xffe8,0xa8df);                       // RectRgn(D2, notch)
		a.w(0x206e,0x000e,0x2f28,0x0072,0x2f02,0x206e,0x000e,0x2f28,0x0072,0xa8e6); // DiffRgn(strucRgn, notch, strucRgn)
		a.w(0x2f02,0xa8d9);                                     // DisposeRgn(D2)
		a.branch(0x60,"done");
		a.label("draw");
		a.w(0x52ad,0xfe70,0x486e,0xfff0,0xa8a1);                // draws counted; FrameRect(struc)
		a.branch(0x60,"done");
		a.label("grow");
		a.w(0x52ad,0xfe74);                                     // wGrow calls counted at -396(A5)
		a.w(0x206e,0x0008,0x2b58,0xfe78,0x2b50,0xfe7c);         // the rect param copied to -392(A5)
		a.w(0x2f2e,0x0008,0xa8a1);                              // FrameRect(param): the grow outline
		a.branch(0x60,"done");
		a.label("hit");
		a.w(0x322e,0x0008,0xb26e,0xfff0);a.branch(0x6d,"done"); // v < struc.top
		a.w(0xb26e,0xfff4);a.branch(0x6c,"done");               // v >= struc.bottom
		a.w(0x342e,0x000a,0xb46e,0xfff2);a.branch(0x6d,"done"); // h < struc.left
		a.w(0xb46e,0xfff6);a.branch(0x6c,"done");               // h >= struc.right
		a.w(0xb26e,0xfff8);a.branch(0x6d,"drag");               // v < content.top: the title band
		a.w(0x302e,0xfffc,0x0440,0x0010,0xb240);a.branch(0x6d,"content"); // v < content.bottom-16
		a.w(0x302e,0xfffe,0x0440,0x0010,0xb440);a.branch(0x6d,"content"); // h < content.right-16
		a.w(0x7003,0x2d40,0x0014);a.branch(0x60,"done");        // wInGrow
		a.label("content");a.w(0x7001,0x2d40,0x0014);a.branch(0x60,"done"); // wInContent
		a.label("drag");a.w(0x7002,0x2d40,0x0014);              // wInDrag
		a.label("done");
		a.w(0x241f,0x4e5e,0x205f,0x4fef,0x000c,0x4ed0);         // restore D2; UNLK; return popping 12 bytes
		return a.assemble();
	}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42ad,0xfe70,0x42ad,0xfe74,0x42ad,0xfe84);
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0800,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(visible, procID 128*16, behind -1, goAway)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);
		a.w(0x3b7c,0x0001,0xfe5e);            // ready flag
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a1f);
		a.branch(0x67,"loop");
		a.w(0x0c6d,0x0001,0xff60);a.branch(0x66,"loop");        // mouseDown only
		a.w(0x558f,0x2f2d,0xff6a,0x486d,0xff58,0xa92c,0x301f);  // FindWindow(where, VAR win) -> D0
		a.w(0x0c40,0x0005);a.branch(0x66,"loop");               // inGrow
		a.w(0x598f,0x2f2d,0xff58,0x2f2d,0xff6a);a.peaPc("sizeRect");a.w(0xa92b); // GrowWindow(win, where, sizeRect)
		a.w(0x201f,0x2b40,0xfe84);                              // result -> -380(A5)
		a.branch(0x67,"finish");
		a.w(0x2f2d,0xff58,0x3f00,0x4840,0x3f00,0x3f3c,0x0100,0xa91d); // SizeWindow(win, width, height, true)
		a.label("finish");
		a.w(0x3b7c,0x0002,0xfe5e);
		a.branch(0x60,"loop");
		a.label("bounds");a.w(80,80,280,380);
		a.label("sizeRect");a.w(50,50,1000,1000);
		a.label("title");a.pstr("Grow");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WdefGrowApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WDEF"),128,null,0,wdef()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);Thread.sleep(500);
		if(!w.custom)throw new AssertionError("the window is not run by the program's WDEF");
		System.out.println("frame "+w.frameLeft+","+w.frameTop+" "+w.frameWidth+"x"+w.frameHeight+" shape="+(w.frameShape==null?"rect":w.frameShape.rects()));
		if(w.frameShape==null||w.frameShape.rects().size()!=2)throw new AssertionError("the notched structure region did not shape the frame");
		int[] notchBand=w.frameShape.rects().get(0);
		if(notchBand[0]!=0||notchBand[1]!=20||notchBand[2]!=20||notchBand[3]!=w.frameWidth)throw new AssertionError("frame shape's first band is wrong: "+java.util.Arrays.toString(notchBand));
		MacAppHost.HostWindow hw=MacAppHost.of(process).window(w.record);
		if(hw==null||hw.shape==null)throw new AssertionError("the host window has no shape");
		final java.awt.Shape[] applied=new java.awt.Shape[1];javax.swing.SwingUtilities.invokeAndWait(new Runnable(){@Override public void run(){applied[0]=hw.window.getShape();}});
		if(applied[0]==null)throw new AssertionError("the host window's shape was not applied");
		int sc=MacAppHost.of(process).scPct/100; // the host applies the shape in its own pixels (2x on an @2x screen preference)
		if(applied[0].contains(5*sc,5*sc)||!applied[0].contains(30*sc,5*sc)||!applied[0].contains(5*sc,30*sc))throw new AssertionError("the host shape does not have the notch");
		// grow from the content's bottom-right corner
		int x=w.left+w.width-8,y=w.top+w.height-8;
		MacAppHost.of(process).simulateMouse(x,y,true);Thread.sleep(400);
		MacAppHost.of(process).simulateMouse(x+20,y+10,true);Thread.sleep(300);
		MacAppHost.of(process).simulateMouse(x+50,y+30,true);Thread.sleep(300);
		MacAppHost.of(process).simulateMouse(x+50,y+30,false);
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&process.memory.readWord(process.a5-418)!=2)Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		int result=process.memory.readLong(process.a5-380),grows=process.memory.readLong(process.a5-396);
		int[] last={(short)process.memory.readWord(process.a5-392),(short)process.memory.readWord(process.a5-390),(short)process.memory.readWord(process.a5-388),(short)process.memory.readWord(process.a5-386)};
		System.out.println("GrowWindow result=$"+Integer.toHexString(result)+" wGrow calls="+grows+" last rect "+java.util.Arrays.toString(last)+" window now "+w.width+"x"+w.height+" frame "+w.frameWidth+"x"+w.frameHeight);
		if(result!=((230<<16)|350))throw new AssertionError("GrowWindow should report 350x230: $"+Integer.toHexString(result));
		if(grows<4||(grows&1)!=0)throw new AssertionError("wGrow must be called an even number of times (draw/erase), at least twice per size: "+grows);
		if(last[0]!=80||last[1]!=80||last[2]!=310||last[3]!=430)throw new AssertionError("the last wGrow rectangle is not the final content rect in global coordinates: "+java.util.Arrays.toString(last));
		if(w.width!=350||w.height!=230||w.frameWidth!=366||w.frameHeight!=258)throw new AssertionError("SizeWindow did not resize the custom window and its frame");
		Thread.sleep(300);
		if(hw.imageWidth!=366||hw.imageHeight!=258)throw new AssertionError("the host window does not cover the grown structure: "+hw.imageWidth+"x"+hw.imageHeight);
		System.out.println("68K WDEF grow test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
