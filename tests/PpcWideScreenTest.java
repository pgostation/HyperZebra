/**
 * A PowerPC program sees the whole width of a wide display at full colour: the 68K screen limits (rowBytes within 8191
 * for HyperCard's dissolve, width * depth below the word wrap for ClarisWorks, 1920 pixels at 32 bits) come from 68K
 * code keeping them in words, which PowerPC code does not. Only the PixMap format's own 14-bit rowBytes remains
 * (QuickDraw68k.PPC_MAX_SCREEN_ROW_BYTES: 4094 pixels at 32 bits). Run with {@code -Dhz68k.screen=2560x1440}.
 */
public class PpcWideScreenTest {
	public static void main(String[] args) throws Exception {
		java.awt.Rectangle host=MacAppHost.screenBounds();
		if(host.width!=2560)throw new AssertionError("run with -Dhz68k.screen=2560x1440 (host width "+host.width+")");
		if(QuickDraw68k.maxScreenWidth(32,true)!=4094||QuickDraw68k.maxScreenWidth(16,true)!=8190)throw new AssertionError("PowerPC screen limit: "+QuickDraw68k.maxScreenWidth(32,true));
		if(QuickDraw68k.maxScreenWidth(32)!=1920)throw new AssertionError("the 68K limit must stay 1920 pixels at 32 bits: "+QuickDraw68k.maxScreenWidth(32));
		QuickDraw68k.screenDepth=32;
		PpcCarbonHarness.run("WideScreen",h->{
			int[] frame=h.rt.app.api.quickDraw().mainDeviceFrame();
			System.out.println("PowerPC main device: depth "+frame[2]+" rowBytes "+frame[1]+" bounds "+frame[3]+","+frame[4]+","+frame[5]+","+frame[6]);
			h.eq("depth",32,frame[2]);
			h.eq("device right",2560,frame[5]);
			h.eq("rowBytes",2560*4,frame[1]);
			int has32=h.call("HasDepth",h.call("GetMainDevice"),32,1,1);
			h.eq("HasDepth(32)",0x85,has32&0xffff);
		});
		System.out.println("PowerPC wide screen test passed.");
		System.exit(0);
	}
}
