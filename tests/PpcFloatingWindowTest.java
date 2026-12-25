/**
 * The Appearance Manager's floating windows (WDEF 66 kWindowFloat*Proc, WDEF 67 kWindowFloatSide*Proc) and what DragThing 4.5's
 * docks need around them, in a headless Carbon program: a Platinum utility frame drawn by the Window Manager (title bar
 * stripes, close and zoom boxes) with FindWindow parts to match; Set/GetWindowStandardState and ZoomWindow on a window whose
 * definition keeps no WStateData; ShowWindow highlighting the window it brings up in front, and DisposeWindow/HideWindow
 * handing the highlight to the window behind (ShowHide leaving it alone); FetchFontInfo (FontDispatch $14) filling in
 * the FontInfo; Unique1ID moving on when asked again for the same type.
 */
public final class PpcFloatingWindowTest {
	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("FloatingWindow",PpcFloatingWindowTest::floating);
		System.exit(0);
	}

	static PpcCarbonHarness h;

	static void floating(PpcCarbonHarness harness) throws Exception {
		h=harness;int out=h.alloc(8);

		// ---- Gestalt on Mac OS 9.2.2: the 8.5 Window/Menu/Control Managers, floating windows (8.6, 'wind' bit 2) and the
		// Appearance Manager outside compatibility mode (Amadeus II 3.2.3 and Alsoft's Directory Optimization Grapher refused)
		h.eq("Gestalt wind",0,h.call("Gestalt",0x77696e64,out));h.eq("wind: present + floating windows",5,h.readLong(out));
		h.eq("Gestalt menu",0,h.call("Gestalt",0x6d656e75,out));h.eq("menu: present",1,h.readLong(out));
		h.eq("Gestalt cntl",0,h.call("Gestalt",0x636e746c,out));h.eq("cntl: present",1,h.readLong(out));
		h.eq("Gestalt appr",0,h.call("Gestalt",0x61707072,out));h.eq("appr: present, not in compatibility mode",1,h.readLong(out));
		h.eq("InitFloatingWindows",0,h.call("InitFloatingWindows"));

		// ---- a top title bar floater (kWindowFloatFullZoomProc 1068 without close box bit, goAway on)
		int dock=h.call("NewCWindow",0,r(100,100,140,300),h.pstr("Dock"),1,1068,-1,1,0);h.check("NewCWindow 1068",dock!=0);
		h.call("GetWindowBounds",dock,32,out);
		h.eq("structure top: a 14-pixel utility title bar",86,(short)h.readWord(out));h.eq("structure left",98,(short)h.readWord(out+2));
		h.eq("structure bottom",142,(short)h.readWord(out+4));h.eq("structure right",302,(short)h.readWord(out+6));
		h.call("GetWindowBounds",dock,33,out);h.eq("content top",100,(short)h.readWord(out));
		h.check("shown in front, it is highlighted",h.call("IsWindowHilited",dock)!=0);
		h.eq("pinstripe in the title bar",0x888888,pixel(dock,150,90));
		h.eq("the frame's outline",0x000000,pixel(dock,150,86));
		h.eq("FindWindow: title bar drags",4,findWindow(92,150,dock));
		h.eq("FindWindow: close box",6,findWindow(92,104,dock));
		h.eq("FindWindow: zoom box (not in the standard state: zoom out)",8,findWindow(92,295,dock));
		h.eq("FindWindow: content",3,findWindow(120,150,dock));

		// ---- standard state and zoom without a WStateData
		h.check("the definition keeps no dataHandle",h.memory.readLong(dock+130)==0);
		h.call("SetWindowStandardState",dock,r(50,20,70,120));h.call("GetWindowStandardState",dock,out);
		h.eq("standard state kept",20,(short)h.readWord(out+2));
		h.call("ZoomWindow",dock,8,0);h.call("GetWindowBounds",dock,33,out);
		h.eq("zoomed out: top",50,(short)h.readWord(out));h.eq("left",20,(short)h.readWord(out+2));h.eq("bottom",70,(short)h.readWord(out+4));h.eq("right",120,(short)h.readWord(out+6));
		h.eq("in the standard state the zoom box zooms in",7,findWindow(42,115,dock));
		h.call("ZoomWindow",dock,7,0);h.call("GetWindowBounds",dock,33,out);
		h.eq("zoomed back in: the user state",100,(short)h.readWord(out));h.eq("user state width",200,(short)h.readWord(out+6)-(short)h.readWord(out+2));

		// ---- a side title bar floater: the bar on the left
		int side=h.call("NewCWindow",0,r(300,300,340,500),h.pstr(""),1,1084,-1,1,0);
		h.call("GetWindowBounds",side,32,out);h.eq("side structure left",286,(short)h.readWord(out+2));h.eq("side structure top",298,(short)h.readWord(out));
		h.check("the new front window takes the highlight",h.call("IsWindowHilited",side)!=0&&h.call("IsWindowHilited",dock)==0);
		h.call("ShowHide",side,0);h.check("ShowHide leaves the highlight alone",h.call("IsWindowHilited",side)!=0&&h.call("IsWindowHilited",dock)==0);
		h.call("ShowHide",side,1);
		h.call("HideWindow",side);h.check("HideWindow hands it to the window behind",h.call("IsWindowHilited",side)==0&&h.call("IsWindowHilited",dock)!=0);
		h.call("ShowWindow",side);h.call("SelectWindow",side);
		h.call("DisposeWindow",side);h.check("so does DisposeWindow",h.call("IsWindowHilited",dock)!=0);

		// ---- System 7.5's floatProc (WDEF 124, procID 1985) is drawn as the same utility window: a 14-pixel title bar and a
		// thin frame, also when the program calls the window's defProc Handle itself (Flash 4 sizes its tool palette by it)
		int palette=h.call("NewCWindow",0,r(200,600,400,650),h.pstr("Tools"),1,1985,-1,1,0);h.check("NewCWindow 1985",palette!=0);
		h.call("GetWindowBounds",palette,32,out);
		h.eq("floatProc structure top",186,(short)h.readWord(out));h.eq("floatProc structure left",598,(short)h.readWord(out+2));
		h.eq("floatProc structure right",652,(short)h.readWord(out+6));
		int defProc=h.memory.readLong(palette+126),strucRgn=h.memory.readLong(palette+114);
		h.memory.writeLong(h.memory.readLong(strucRgn)+2,0);h.memory.writeLong(h.memory.readLong(strucRgn)+6,0);
		h.rt.toolbox.windows.standardWdef(1985&15,palette,2,0); // what the defProc's stub runs for wCalcRgns
		int box=h.memory.readLong(strucRgn)+2;
		h.eq("wCalcRgns through the defProc: structure left",598,(short)h.readWord(box+2));h.eq("structure top",186,(short)h.readWord(box));
		h.check("the defProc Handle is set",defProc!=0);
		h.call("DisposeWindow",palette);

		// ---- FetchFontInfo: FontDispatch $14 fills the record and returns noErr
		int info=h.alloc(8);h.memory.fill(info,8,0);
		h.eq("FetchFontInfo",0,(short)h.call("FetchFontInfo",0,12,0,info));
		h.check("ascent and descent filled in ("+(short)h.readWord(info)+","+(short)h.readWord(info+2)+")",(short)h.readWord(info)>=8&&(short)h.readWord(info+2)>0);
		int small=h.alloc(8);h.eq("FetchFontInfo 9",0,(short)h.call("FetchFontInfo",0,9,0,small));
		h.check("a smaller size, a smaller ascent",(short)h.readWord(small)<(short)h.readWord(info));

		// ---- Unique1ID asked again (nothing added in between) moves on
		int dockType=0x446f636b,a=(short)h.call("Unique1ID",dockType),b=(short)h.call("Unique1ID",dockType);
		h.check("Unique1ID >= 128 ("+a+")",a>=128);h.check("asked again, another ID ("+a+", "+b+")",b!=a&&b>=128);
		h.call("DisposeWindow",dock);
	}

	static int r(int top,int left,int bottom,int right) throws Exception {int q=h.alloc(8);h.call("SetRect",q,left,top,right,bottom);return q;}
	/** FindWindow's part code at a global point, checking the window it names. */
	static int findWindow(int v,int hh,int expected) throws Exception {
		int w=h.alloc(4);int part=(short)h.call("FindWindow",(v<<16)|(hh&0xffff),w);h.eq("FindWindow window at "+hh+","+v,expected,h.readLong(w));return part;
	}
	/** The window buffer's pixel (it covers the frame) at a global point. */
	static int pixel(int window,int x,int y) throws Exception {
		int[] px=h.rt.toolbox.api.quickDraw().colorPortPixels(window);h.check("a 32-bit window buffer",px!=null&&px[6]==32);
		h.call("GetWindowBounds",window,33,h.alloc(8));int b=h.alloc(8);h.call("GetWindowBounds",window,33,b);
		int localX=x-(short)h.readWord(b+2),localY=y-(short)h.readWord(b); // global -> local (the port's origin is 0,0)
		return h.memory.readLong(px[0]+(localY-px[4])*px[1]+(localX-px[5])*4)&0xffffff;
	}
}
