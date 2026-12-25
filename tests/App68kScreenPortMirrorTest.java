import java.io.File;

/**
 * QuickDraw drawing through the screen (the Window Manager port) lands in the window covering each pixel and is mirrored
 * into the main device PixMap. The mirror is the window's own drawing, not the program writing the screen memory: under a
 * window it must leave M68kMemory.deviceWritten() false, or from then on every screen-port call re-adopted the device into
 * the windows and every trap published the windows back (MacBench 5's graphics playback, which draws everything through the
 * screen port, spent two thirds of its time there). Where no window covers the pixels the device is the screen the host
 * shows, so that part still counts as a screen write. The program opens a plainDBox at (60,60,260,360) and paints one
 * rectangle through GetCWMgrPort: inside the window (it must reach the window buffer and the device, deviceWritten stays
 * false), then in a second run outside every window (deviceWritten true). Run with a display.
 */
public class App68kScreenPortMirrorTest {
	static byte[] code1(int[] paint){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, plainDBox, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x303c,0xffff);a.label("spin");a.dbra(0,"spin"); // let the window come up
		a.w(0x486d,0xff58,0xaa48);            // PEA -168(A5); _GetCWMgrPort
		a.w(0x2f2d,0xff58,0xa873);            // SetPort(the Window Manager port)
		a.peaPc("paint");a.w(0xa8a2);         // PaintRect (global coordinates: the port is the whole screen)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Mirror");
		a.label("paint");a.w(paint[0],paint[1],paint[2],paint[3]);
		return a.assemble();
	}

	static MacApp68k launch(String name,int[] paint) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1(paint)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		Thread.sleep(1500);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		return process;
	}

	/** The device pixel at global (h,v) as RGB. */
	static int devicePixel(MacApp68k p,int h,int v) throws Exception {
		int[] frame=p.api.quickDraw().mainDeviceFrame();int depth=frame[2],row=frame[0]+(v-frame[4])*frame[1],x=h-frame[3];
		if(depth==32)return p.memory.readLong(row+x*4)&0xffffff;
		if(depth==16){int value=p.memory.readWord(row+x*2);return (value>>>10&31)*255/31<<16|(value>>>5&31)*255/31<<8|(value&31)*255/31;}
		int bit=x*depth,index=p.memory.readByte(row+(bit>>>3))>>>(8-depth-(bit&7))&((1<<depth)-1);return p.api.quickDraw().mainDevicePalette()[index];
	}

	public static void main(String[] args) throws Exception {
		MacApp68k covered=launch("ScreenPortMirrorApp",new int[]{100,100,120,140}); // global: inside the window's content
		WindowManager68k.Window w=covered.toolbox.windows.order.get(0);
		int inWindow=TestPixels.rgb(covered,w.record,50,50),outside=TestPixels.rgb(covered,w.record,150,150),device=devicePixel(covered,110,110);
		System.out.println("under the window: window pixel "+Integer.toHexString(inWindow)+", elsewhere "+Integer.toHexString(outside)+", device "+Integer.toHexString(device)+", deviceWritten "+covered.memory.deviceWritten());
		if(inWindow!=0)throw new AssertionError("PaintRect through the screen port did not reach the window covering it");
		if(outside!=0xffffff)throw new AssertionError("pixels of the window outside the painted rectangle changed");
		if(device!=0)throw new AssertionError("the screen-port drawing was not mirrored into the device PixMap");
		if(covered.memory.deviceWritten())throw new AssertionError("QuickDraw's mirror of a window's drawing counted as the program writing the screen");
		MacAppHost.of(covered.toolbox).listener().postQuit();

		MacApp68k uncovered=launch("ScreenPortMirrorApp2",new int[]{300,400,310,420}); // global: below the window, on the bare screen
		System.out.println("on the bare screen: device "+Integer.toHexString(devicePixel(uncovered,405,305))+", deviceWritten "+uncovered.memory.deviceWritten());
		if(devicePixel(uncovered,405,305)!=0)throw new AssertionError("PaintRect through the screen port did not reach the device");
		if(!uncovered.memory.deviceWritten())throw new AssertionError("drawing on the screen where no window is must count as a screen write");
		System.out.println("68K screen port mirror test passed.");
		System.exit(0);
	}
}
