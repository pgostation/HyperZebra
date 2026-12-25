/**
 * A game that reserves a DrawSprocket context switches the display mode: the screen the program sees becomes the context's
 * size (main device bounds and PixMap, screenBits, GrayRgn, the Window Manager port) and is the former one again after the
 * release. Every program has a screen of its own, so nothing else changes. A context of one page has no back buffer: what
 * DSpContext_GetBackBuffer gives is the display itself, and SwapBuffers leaves it as it is (Weekend Warrior draws there and
 * never swaps: its screen stayed black). Runs headless: a PowerPC program calls DrawSprocketLib itself.
 */
public class PpcDrawSprocketScreenTest {
	static int dsp(PpcCarbonHarness h,String name,int... args) throws Exception {return h.rt.cpu.call(h.rt.nativeSymbol("DrawSprocketLib",name,Pef.CLASS_TVECTOR,false),args,null);}

	/** {top, left, bottom, right} of the main device, then rowBytes, depth. */
	static int[] device(PpcCarbonHarness h) throws Exception {
		int[] f=h.rt.app.api.quickDraw().mainDeviceFrame();
		return new int[]{f[4],f[3],f[6],f[5],f[1],f[2]};
	}
	static int[] rect(PpcCarbonHarness h,int p) throws Exception {return new int[]{(short)h.readWord(p),(short)h.readWord(p+2),(short)h.readWord(p+4),(short)h.readWord(p+6)};}
	static void sameRect(PpcCarbonHarness h,String what,int[] want,int[] got){for(int i=0;i<4;i++)h.eq(what+"["+i+"]",want[i],got[i]);}

	/** The context reserved again with one page, then with two: where its back buffer is, and what SwapBuffers does. */
	static void pages(PpcCarbonHarness h,int ctx,int attrs) throws Exception {
		int out=h.alloc(4),r=h.alloc(8),color=h.alloc(6);h.memory.writeWord(r+4,20);h.memory.writeWord(r+6,20);h.memory.writeWord(color,0xffff);
		for(int pages=1;pages<=2;pages++){
			h.eq("release before "+pages,0,dsp(h,"DSpContext_Release",ctx));
			h.memory.writeLong(attrs+48,pages);h.eq("reserve with pages "+pages,0,dsp(h,"DSpContext_Reserve",ctx,attrs));
			h.eq("active",0,dsp(h,"DSpContext_SetState",ctx,0));
			h.eq("front",0,dsp(h,"DSpContext_GetFrontBuffer",ctx,out));int front=h.readLong(out);
			h.eq("back",0,dsp(h,"DSpContext_GetBackBuffer",ctx,0,out));int back=h.readLong(out);
			h.eq("the display is the back buffer of "+pages,pages==1,front==back);
			h.call("SetPort",back);h.call("RGBForeColor",color);h.call("PaintRect",r);
			h.eq("drawn on the display before the swap, pages "+pages,pages==1,red(h,front));
			h.eq("swap",0,dsp(h,"DSpContext_SwapBuffers",ctx,0,0));
			h.check("on the display after the swap, pages "+pages,red(h,front));
		}
	}
	static boolean red(PpcCarbonHarness h,int port) throws Exception {
		int color=h.alloc(6);h.call("SetPort",port);h.call("GetCPixel",5,5,color);return h.readWord(color)==0xffff&&h.readWord(color+2)==0&&h.readWord(color+4)==0;
	}

	public static void main(String[] args) throws Exception {
		QuickDraw68k.screenDepth=32;
		Class.forName("PCARD");MacAppHost.virtualScreen=null;MacAppHost.wholeDisplayPreferred=false;MacAppHost.screenScale=DisplayZoom.ONE; // the era screen, whatever game screen the preferences (java.util.prefs, outside user.home) name
		PpcCarbonHarness.run("DspScreen",h->{
			int[] full=device(h);
			int fullW=full[3]-full[1],fullH=full[2]-full[0];
			System.out.println("full screen "+fullW+"x"+fullH+" depth "+full[5]);
			h.check("a screen larger than 640x480",fullW>640&&fullH>480);
			String former=h.rt.app.screenSizeOverride;

			h.eq("startup",0,dsp(h,"DSpStartup"));
			int attrs=h.alloc(72),out=h.alloc(4);
			h.rt.memory.writeLong(attrs,60<<16);h.rt.memory.writeLong(attrs+4,640);h.rt.memory.writeLong(attrs+8,480);
			h.rt.memory.writeLong(attrs+36,0x3f);h.rt.memory.writeLong(attrs+44,32);
			h.eq("find best",0,dsp(h,"DSpFindBestContext",attrs,out));
			int ctx=h.readLong(out);
			h.eq("reserve",0,dsp(h,"DSpContext_Reserve",ctx,attrs));

			int[] game=device(h);
			System.out.println("game screen "+(game[3]-game[1])+"x"+(game[2]-game[0])+" rowBytes "+game[4]+" depth "+game[5]);
			h.eq("device width",640,game[3]-game[1]);h.eq("device height",480,game[2]-game[0]);
			h.eq("depth",32,game[5]);h.eq("rowBytes",640*4,game[4]);
			h.eq("screen setting","640x480",h.rt.app.screenSizeOverride);
			int[] bounds=h.rt.app.api.quickDraw().screenBounds();
			sameRect(h,"screenBounds",new int[]{0,0,480,640},bounds);
			// the program's own views of the screen
			int gd=h.call("GetMainDevice");
			sameRect(h,"gdRect",new int[]{0,0,480,640},rect(h,h.readLong(gd)+34));
			int gray=h.readLong(h.readLong(0x9ee))+2;
			h.eq("GrayRgn right",640,(short)h.readWord(gray+6));h.eq("GrayRgn bottom",480,(short)h.readWord(gray+4));
			int wmgr=h.readLong(0xd2c);
			sameRect(h,"WMgrCPort.portRect",new int[]{0,0,480,640},rect(h,wmgr+16));
			// the front buffer fills the screen: the context's window is where the screen is
			h.eq("state",0,dsp(h,"DSpContext_SetState",ctx,0));
			// a window of the program as big as the context does not cover the front buffer (Age of Empires II's event window)
			int front=h.alloc(4);h.eq("front buffer",0,dsp(h,"DSpContext_GetFrontBuffer",ctx,front));
			int r=h.alloc(8);h.memory.writeWord(r,0);h.memory.writeWord(r+2,0);h.memory.writeWord(r+4,480);h.memory.writeWord(r+6,640);
			int own=h.call("NewCWindow",0,r,h.pstr("Game"),1,2,-1,0,0);h.eq("in front at first",own,h.call("FrontWindow"));
			h.eq("front buffer again",0,dsp(h,"DSpContext_GetFrontBuffer",ctx,front));
			h.eq("the context is on top",h.readLong(front),h.call("FrontWindow"));
			h.call("DisposeWindow",own);
			h.memory.writeWord(r+4,100);h.memory.writeWord(r+6,100);
			int small=h.call("NewCWindow",0,r,h.pstr("Dialog"),1,2,-1,0,0);
			h.eq("front buffer with a small window",0,dsp(h,"DSpContext_GetFrontBuffer",ctx,front));
			h.eq("a smaller window stays in front",small,h.call("FrontWindow"));
			h.call("DisposeWindow",small);

			h.eq("release",0,dsp(h,"DSpContext_Release",ctx));
			int[] back=device(h);
			h.eq("restored width",fullW,back[3]-back[1]);h.eq("restored height",fullH,back[2]-back[0]);
			h.eq("restored depth",32,back[5]);
			h.eq("restored setting",former,h.rt.app.screenSizeOverride);
			int grayAfter=h.readLong(h.readLong(0x9ee))+2;
			h.eq("GrayRgn right restored",fullW,(short)h.readWord(grayAfter+6));
			sameRect(h,"WMgrCPort.portRect restored",new int[]{0,0,fullH,fullW},rect(h,h.readLong(0xd2c)+16));

			// a second switch to another size works the same
			h.rt.memory.writeLong(attrs+4,800);h.rt.memory.writeLong(attrs+8,600);
			h.eq("find best 800",0,dsp(h,"DSpFindBestContext",attrs,out));
			ctx=h.readLong(out);
			h.eq("reserve 800",0,dsp(h,"DSpContext_Reserve",ctx,attrs));
			int[] g2=device(h);h.eq("800 width",800,g2[3]-g2[1]);h.eq("600 height",600,g2[2]-g2[0]);
			pages(h,ctx,attrs);
			h.eq("shutdown",0,dsp(h,"DSpShutdown")); // the display comes back as it was
			int[] end=device(h);h.eq("shutdown width",fullW,end[3]-end[1]);h.eq("shutdown height",fullH,end[2]-end[0]);
		});
		System.out.println("PowerPC DrawSprocket screen test passed.");
		System.exit(0);
	}
}
