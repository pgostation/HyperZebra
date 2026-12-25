import java.awt.Point;

/**
 * The pointer of a program that moves it, in the browser's classic player (ClassicVmHost.place and look), headless in a Carbon
 * program (PpcCarbonHarness; run with -Dhz.portable68k=true). A page cannot move the user's pointer: with the cursor shown the
 * program's place holds until the hand moves the mouse; with it hidden and put back again and again (Marathon, Wolfenstein 3D)
 * the movements add up from there, the page is asked to lock the pointer (mouseLook), and its place, which then counts on past
 * the screen's edges, stops at them for the program. The movement a program reads by itself (InputSprocket, ADB) is the hand's.
 */
public class ClassicPlayerMouseLookTest {
	public static void main(String[] args) throws Exception {
		final PlayerSim page=new ClassicPlayerQuickTimeTest.RealTime();
		PpcCarbonHarness.page=()->page;
		PpcCarbonHarness.run("MouseLook",h->{
			Toolbox68k tb=h.rt.toolbox;VmHost host=tb.host();int event=h.alloc(16);
			page.mouseX=100;page.mouseY=50;turn(h,event,5);
			h.eq("the page's pointer",new Point(100,50),mouse(h));
			// shown: a program that puts it on a dialog's button, say
			put(h,300,200);h.eq("put there",new Point(300,200),mouse(h));turn(h,event,5);h.eq("and it stays",new Point(300,200),mouse(h));
			page.mouseX=101;h.eq("the hand moved",new Point(101,50),mouse(h));
			h.check("no mouse look",!page.posts.contains("mouseLook: on"));
			// hidden and centred again at each step
			h.call("HideCursor");turn(h,event,30);
			for(int i=0;i<5;i++){
				put(h,320,240);h.eq("centred",new Point(320,240),mouse(h));
				page.mouseX+=7;page.mouseY-=3;h.eq("the step's movement",new Point(327,237),mouse(h));turn(h,event,2);
			}
			turn(h,event,5);h.check("the page locks the pointer",page.posts.contains("mouseLook: on"));
			page.mouseX=5000;h.eq("at the right edge",639,mouse(h).x);page.mouseX-=10;h.eq("and back at once",629,mouse(h).x);
			page.mouseY=-900;h.eq("at the top",0,mouse(h).y);page.mouseY+=12;h.eq("and back",12,mouse(h).y);
			h.eq("the hand's own place",new Point(4990,-888),host.rawPointerLocation());
			h.eq("no jump for the ADB mouse",new Point(4990,-888),host.handPointer());put(h,320,240);h.eq("nor after a warp",new Point(4990,-888),host.handPointer());
			// the cursor shown again: the page lets it go
			page.posts.clear();h.call("ShowCursor");turn(h,event,60);h.check("let go "+page.posts,page.posts.contains("mouseLook: "));
			page.mouseX=40;page.mouseY=60;h.eq("the page's again",new Point(40,60),mouse(h));
			// hidden, but the pointer left alone (a game that follows it): no lock
			turn(h,event,130);page.posts.clear();h.call("HideCursor");turn(h,event,40);page.mouseX=70;h.eq("followed",new Point(70,60),mouse(h));
			h.check("no lock "+page.posts,!page.posts.contains("mouseLook: on"));
			cursorDevice(h,page);sprocket(h,page);
		});
		System.out.println("Mouse look in the classic player: passed.");
		System.exit(0);
	}
	/** The Cursor Device Manager's records follow the hand: Marathon reads the pointer's place there and puts it back with MoveTo */
	static void cursorDevice(PpcCarbonHarness h,PlayerSim page) throws Exception {
		int event=h.alloc(16),device=h.alloc(4);
		h.eq("a device",0,in(h,"InterfaceLib","CursorDeviceNextDevice",device));int d=h.readLong(device),cursor=h.readLong(d+4);
		page.mouseX=200;page.mouseY=150;turn(h,event,3);
		h.eq("where",150<<16|200,h.readLong(cursor+16));h.eq("whereX",200<<16,h.readLong(cursor+8));
		in(h,"InterfaceLib","CursorDeviceMoveTo",d,320,240);h.eq("moved there",240<<16|320,h.readLong(cursor+16));
		page.mouseX=190;page.mouseY=155;turn(h,event,3);h.eq("the hand's step from there",245<<16|310,h.readLong(cursor+16));
		page.down=true;turn(h,event,3);h.eq("the button",1,h.readByte(d+27)&255);page.down=false;turn(h,event,3);h.eq("let go",0,h.readByte(d+27)&255);
	}
	/** InputSprocket with Quake's needs: its axes rest in the middle with the keyboard off, its movements (a delta with an axis's
	 *  label) are the mouse's, and the mouse button fires */
	static void sprocket(PpcCarbonHarness h,PlayerSim page) throws Exception {
		String[] kinds={"butn","axis","dlta","axis","dlta"},labels={"fire","ryax","ryax","rxax","rxax"};int event=h.alloc(16);
		int needs=h.alloc(92*5),elements=h.alloc(20),value=h.alloc(4);
		for(int i=0;i<5;i++){h.memory.load(needs+92*i,new byte[]{1,'n'});h.memory.writeLong(needs+92*i+68,ResourceFile68k.fourcc(kinds[i]));h.memory.writeLong(needs+92*i+72,ResourceFile68k.fourcc(labels[i]));}
		String lib="InputSprocketLib";
		h.eq("start",0,in(h,lib,"ISpStartup"));in(h,lib,"ISpDevices_ActivateClass",ResourceFile68k.fourcc("mous"));in(h,lib,"ISpDevices_DeactivateClass",ResourceFile68k.fourcc("keyd"));
		h.eq("elements",0,in(h,lib,"ISpElement_NewVirtualFromNeeds",5,needs,elements,0));
		h.eq("init",0,in(h,lib,"ISpInit",5,needs,elements,0,0,0,0,0));
		page.posts.clear();page.mouseX=100;page.mouseY=100;
		int[] v=new int[5];states(h,elements,value,v);
		h.eq("turning at rest",0x7fffffff,v[1]);h.eq("looking at rest",0x7fffffff,v[3]);
		page.mouseX=110;page.mouseY=96;states(h,elements,value,v);
		h.check("turned right "+v[2],v[2]>0);h.check("looked up "+v[4],v[4]<0);
		states(h,elements,value,v);h.eq("once",0,v[2]);h.eq("not fired",0,v[0]);
		page.down=true;states(h,elements,value,v);h.eq("fired",1,v[0]);page.down=false;states(h,elements,value,v);h.eq("let go",0,v[0]);
		for(int i=0;i<60;i++){states(h,elements,value,v);turn(h,event,1);}
		h.check("a game that reads the hand's movement: the page locks the pointer",page.posts.contains("mouseLook: on"));
		in(h,lib,"ISpShutdown");
	}
	static void states(PpcCarbonHarness h,int elements,int value,int[] v) throws Exception {
		for(int i=0;i<v.length;i++){h.eq("state",0,in(h,"InputSprocketLib","ISpElement_GetSimpleState",h.readLong(elements+4*i),value));v[i]=h.readLong(value);}
	}
	static int in(PpcCarbonHarness h,String lib,String name,int... args) throws Exception {return h.rt.cpu.call(h.rt.nativeSymbol(lib,name,Pef.CLASS_TVECTOR,false),args,null);}
	/** RawMouse and MTemp stored, CrsrNew set: the cursor's task moves it at the next tick (Inside Macintosh I-259) */
	static void put(PpcCarbonHarness h,int x,int y) throws Exception {
		h.memory.writeLong(0x828,y<<16|x);h.memory.writeLong(0x82c,y<<16|x);h.memory.writeByte(0x8ce,1);
		int event=h.alloc(16);for(int i=0;i<20&&h.memory.readByte(0x8ce)!=0;i++)h.call("WaitNextEvent",0,event,1,0);
	}
	static Point mouse(PpcCarbonHarness h) throws Exception {
		int event=h.alloc(16);h.call("WaitNextEvent",0,event,1,0);
		int p=h.alloc(4);h.call("GetGlobalMouse",p);return new Point(h.readWord(p+2)<<16>>16,h.readWord(p)<<16>>16);
	}
	static void turn(PpcCarbonHarness h,int event,int n) throws Exception {for(int i=0;i<n;i++)h.call("WaitNextEvent",0,event,1,0);}
}
