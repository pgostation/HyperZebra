import java.io.File;

/**
 * A window run by the program's own WDEF (procID 128*16): the definition procedure computes the regions (a frame 8 pixels
 * around the content with a 20-pixel title band), draws the frame into the Window Manager port and answers hit tests.
 * The window must get a buffer covering the structure, the WDEF's wDraw must run when it is shown and its frame must be
 * visible in the host window's image. Run with a display.
 */
public class App68kWdefTest {
	static byte[] wdef(){return wdef(true);}
	/** {@code erase}: whether wDraw erases the structure before framing it (HyperCard's message box WDEF only frames and fills its title band). */
	static byte[] wdef(boolean erase){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4e56,0xfff0,0x2f02);                  // LINK A6,#-16; MOVE.L D2,-(SP)
		a.w(0x206e,0x000e,0x42ae,0x0014);            // A0 = window; result = 0
		// content rect at -8(A6) from portBits.bounds (-global) and portRect; structure rect at -16(A6)
		a.w(0x3228,0x0008,0x4441,0x3d41,0xfff8);     // top
		a.w(0x3428,0x000a,0x4442,0x3d42,0xfffa);     // left
		a.w(0xd268,0x0014,0x3d41,0xfffc);            // bottom = top + portRect.bottom
		a.w(0xd468,0x0016,0x3d42,0xfffe);            // right = left + portRect.right
		a.w(0x322e,0xfff8,0x0441,0x0014,0x3d41,0xfff0); // struc.top = content.top - 20
		a.w(0x322e,0xfffa,0x5141,0x3d41,0xfff2);     // struc.left = content.left - 8
		a.w(0x322e,0xfffc,0x5041,0x3d41,0xfff4);     // struc.bottom = content.bottom + 8
		a.w(0x322e,0xfffe,0x5041,0x3d41,0xfff6);     // struc.right = content.right + 8
		a.w(0x302e,0x000c,0x0c40,0x0002);a.branch(0x67,"calc"); // message 2: wCalcRgns
		a.w(0x4a40);a.branch(0x67,"draw");                      // message 0: wDraw
		a.w(0x0c40,0x0001);a.branch(0x67,"hit");                // message 1: wHit
		a.branch(0x60,"done");
		a.label("calc");
		a.w(0x2f28,0x0072);a.w(0x486e,0xfff0,0xa8df);            // RectRgn(strucRgn, struc)
		a.w(0x206e,0x000e,0x2f28,0x0076,0x486e,0xfff8,0xa8df);  // RectRgn(contRgn, content)
		a.branch(0x60,"done");
		a.label("draw");
		a.w(0x52ad,0xfe70);                                     // ADDQ.L #1,-400(A5): draws counted
		// like HyperCard's message box WDEF: draw through the classic WMgrPort ($9DE), taking its pen and background patterns
		// from the GrafPort record itself (pnPat at 58, bkPat at 32 - garbage if the port were a CGrafPort)
		a.w(0x2078,0x09de,0x2f08,0xa873);                       // SetPort(WMgrPort)
		a.w(0x2078,0x09de,0x4868,0x003a,0xa89d);                // PenPat(WMgrPort^.pnPat)
		a.w(0x2078,0x09de,0x4868,0x0020,0xa87c);                // BackPat(WMgrPort^.bkPat)
		if(erase)a.w(0x486e,0xfff0,0xa8a3);                     // EraseRect(struc)
		a.w(0x486e,0xfff0,0xa8a1);                              // FrameRect(struc)
		a.branch(0x60,"done");
		a.label("hit");
		a.w(0x322e,0x0008,0xb26e,0xfff0);a.branch(0x6d,"done"); // v < struc.top
		a.w(0xb26e,0xfff4);a.branch(0x6c,"done");               // v >= struc.bottom
		a.w(0x342e,0x000a,0xb46e,0xfff2);a.branch(0x6d,"done"); // h < struc.left
		a.w(0xb46e,0xfff6);a.branch(0x6c,"done");               // h >= struc.right
		a.w(0xb26e,0xfff8);a.branch(0x6d,"drag");               // v < content.top: the title band
		a.w(0x7001,0x2d40,0x0014);a.branch(0x60,"done");        // wInContent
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
		a.w(0x42ad,0xfe70);                   // draw counter
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0800,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(visible, procID 128*16, behind -1, goAway)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);
		a.w(0x2f2d,0xff5c,0x3f3c,0x00b4,0x3f3c,0x0096,0x3f3c,0x0100,0xa91b); // MoveWindow(window, 180, 150, front)
		a.w(0x3b7c,0x0001,0xfe5e);            // done flag
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f);
		a.branch(0x60,"loop");
		a.label("bounds");a.w(80,80,280,380);
		a.label("title");a.pstr("Custom");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"WdefApp");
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
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("no window");
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		System.out.println("custom="+w.custom+" frame "+w.frameLeft+","+w.frameTop+" "+w.frameWidth+"x"+w.frameHeight+" draws="+process.memory.readLong(process.a5-400));
		if(!w.custom)throw new AssertionError("the window is not run by the program's WDEF");
		if(w.frameLeft!=-8||w.frameTop!=-20||w.frameWidth!=316||w.frameHeight!=228)throw new AssertionError("wCalcRgns' structure region did not shape the frame");
		if(process.memory.readLong(process.a5-400)<1)throw new AssertionError("the WDEF's wDraw did not run");
		Thread.sleep(500);
		MacAppHost.HostWindow hw=MacAppHost.of(process).window(w.record);
		if(hw==null||hw.image==null)throw new AssertionError("no host image for the window");
		if(hw.imageWidth!=316||hw.imageHeight!=228)throw new AssertionError("the host window does not cover the structure: "+hw.imageWidth+"x"+hw.imageHeight);
		java.awt.Point at=hw.canvas.getLocationOnScreen();System.out.println("host window at "+at.x+","+at.y+" guest "+w.left+","+w.top);
		// the frame's host position follows the screen origin (a game-screen preference centres the screen on the display)
		if(w.left!=180||w.top!=150||at.x!=MacAppHost.of(process).hostX(172)||at.y!=MacAppHost.of(process).hostY(130))throw new AssertionError("MoveWindow did not move the custom window and its frame: host "+at.x+","+at.y+" (screen origin "+MacAppHost.of(process).hostX(0)+","+MacAppHost.of(process).hostY(0)+") guest "+w.left+","+w.top);
		int corner=hw.image.getRGB(0,0)&0xffffff,inside=hw.image.getRGB(8+50,20+50)&0xffffff,band=hw.image.getRGB(100,10)&0xffffff;
		System.out.println("pixels: frame corner="+Integer.toHexString(corner)+" content="+Integer.toHexString(inside)+" title band="+Integer.toHexString(band));
		if(corner!=0)throw new AssertionError("the WDEF's FrameRect did not reach the window's buffer");
		if(inside!=0xffffff||band!=0xffffff)throw new AssertionError("content or band pixels are not white");
		// the whole frame line is black and the whole title band white: the classic WMgrPort's own pnPat/bkPat are black/white
		for(int x=0;x<hw.imageWidth;x++){if((hw.image.getRGB(x,0)&0xffffff)!=0)throw new AssertionError("frame pixel "+x+",0 is not black: PenPat(WMgrPort^.pnPat) is not black");
			if(x>0&&x<hw.imageWidth-1)for(int y=1;y<20;y++)if((hw.image.getRGB(x,y)&0xffffff)!=0xffffff)throw new AssertionError("band pixel "+x+","+y+" is not white: BackPat(WMgrPort^.bkPat) is not white");}
		System.out.println("68K WDEF test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
