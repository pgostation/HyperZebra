/**
 * Video memory goes on past the last row of the screen, as on a real Mac: a program drawing straight to the screen from its
 * window's global position writes past the bottom when the window hangs over the edge, and those bytes must not land in
 * whatever the heap put behind the screen. Revenge of Monsters centres its 640x480 window below the menu bar on a 640x480
 * screen; its dissolve wrote 20 rows past the screen into its own PowerPC globals (the next block) and then, through the
 * clobbered screen pointer, into JCrsrTask - the program died right after its logo. Checked for the screen made at start-up
 * and for the one a display mode switch (DrawSprocket reserve) makes. Runs headless.
 */
public class PpcScreenMemorySlackTest {
	/** Rows past the visible screen that must still be the screen's own memory (the menu bar plus a title bar, rounded up). */
	static final int ROWS=48;

	static void checkSlack(PpcCarbonHarness h,String what) throws Exception {
		int[] f=h.rt.app.api.quickDraw().mainDeviceFrame();
		h.check(what+": a main device",f!=null);
		int base=f[0],rowBytes=f[1],height=f[6]-f[4];
		System.out.println(what+": "+(f[5]-f[3])+"x"+height+" depth "+f[2]+" rowBytes "+rowBytes+" base $"+Integer.toHexString(base));
		int block=h.memory.blockContaining(base);
		h.check(what+": the pixels are a heap block",block!=-1);
		int last=base+rowBytes*(height+ROWS)-1;
		h.eq(what+": "+ROWS+" rows past the screen belong to the screen's block",block,h.memory.blockContaining(last));
	}

	static int dsp(PpcCarbonHarness h,String name,int... args) throws Exception {return h.rt.cpu.call(h.rt.nativeSymbol("DrawSprocketLib",name,Pef.CLASS_TVECTOR,false),args,null);}

	public static void main(String[] args) throws Exception {
		QuickDraw68k.screenDepth=8;
		Class.forName("PCARD");MacAppHost.virtualScreen=null;MacAppHost.wholeDisplayPreferred=false;MacAppHost.screenScale=DisplayZoom.ONE; // the era screen, whatever game screen the preferences (java.util.prefs, outside user.home) name
		PpcCarbonHarness.run("ScreenSlack",h->{
			checkSlack(h,"start-up screen");
			h.eq("startup",0,dsp(h,"DSpStartup"));
			int attrs=h.alloc(72),out=h.alloc(4);
			h.rt.memory.writeLong(attrs,60<<16);h.rt.memory.writeLong(attrs+4,640);h.rt.memory.writeLong(attrs+8,480);
			h.rt.memory.writeLong(attrs+36,0x3f);h.rt.memory.writeLong(attrs+44,8);
			h.eq("find best",0,dsp(h,"DSpFindBestContext",attrs,out));
			int ctx=h.readLong(out);
			h.eq("reserve",0,dsp(h,"DSpContext_Reserve",ctx,attrs));
			checkSlack(h,"640x480 game screen");
			h.eq("shutdown",0,dsp(h,"DSpShutdown"));
		});
		System.out.println("PowerPC screen memory slack test passed.");
		System.exit(0);
	}
}
