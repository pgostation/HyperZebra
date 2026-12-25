import java.io.File;

/**
 * Toolbox behaviour Cyberdog 2.0 (OpenDoc) depends on, checked from a headless PowerPC program (tests/PpcCarbonHarness):
 * - text measuring leaves the width as a Fixed in the QuickDraw globals (thePort-172): Cyberdog's HTML layout reads it there,
 *   every style run of a line was drawn at the line's start;
 * - GetIconSuite takes the members' Handles from the chain as it is then: Cyberdog's editors file is in the chain only while
 *   it builds its suites, and PlotIconSuite found nothing later;
 * - FindControl goes by contrlOwner: Cyberdog builds controls in a hidden work window and points contrlOwner at their window;
 * - AESend to the program's own serial number (or signature) without waiting for the reply goes through the event queue -
 *   only kCurrentProcess is dispatched at once (Cyberdog's Quit closed its document under the menu command's own objects).
 */
public class PpcCyberdogToolboxTest {
	static final int ICN=0x49434e23,TEST=0x74657374;

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		final File icons=new File(dir,"CyberdogIcons");icons.delete();
		ResourceFile68k rf=new ResourceFile68k(icons);byte[] icn=new byte[256];for(int i=0;i<256;i++)icn[i]=(byte)i;
		rf.add(new ResourceFile68k.Resource(ICN,1234,null,0,icn));rf.write();
		PpcCarbonHarness.run("Cyberdog toolbox",h->{fontAdj(h);iconSuite(h,icons);controlOwner(h);selfSend(h);});
		System.exit(0);
	}

	static int window(PpcCarbonHarness h) throws Exception {
		int w=h.alloc(4),bounds=h.alloc(8);h.call("SetRect",bounds,50,50,250,200);
		h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0x1f,bounds,w));return h.readLong(w);
	}

	static void fontAdj(PpcCarbonHarness h) throws Exception {
		int g=h.rt.toolbox.api.quickDraw().globalsPointer();h.check("QuickDraw globals",g>172);
		int w=window(h);h.call("SetPortWindowPort",w);
		int text=h.cstr("Hello, world");
		int width=(short)h.call("TextWidth",text,0,12);h.check("a width",width>0);
		h.eq("fontAdj after TextWidth",width<<16,h.readLong(g-172));
		int numer=h.alloc(4),denom=h.alloc(4),info=h.alloc(8);h.memory.writeLong(numer,0x00010001);h.memory.writeLong(denom,0x00010001);
		int five=(short)h.call("StdTxMeas",5,text,numer,denom,info);
		h.eq("fontAdj after StdTxMeas",five<<16,h.readLong(g-172));
		h.call("DisposeWindow",w);
	}

	static void iconSuite(PpcCarbonHarness h,File icons) throws Exception {
		int ref=h.rt.toolbox.resources.openFile(icons);h.check("icon file open",ref>0);
		int s=h.alloc(4);h.eq("GetIconSuite",0,(short)h.call("GetIconSuite",s,1234,-1));
		h.call("CloseResFile",ref); // out of the chain before the suite is used
		int out=h.alloc(4);h.eq("GetIconFromSuite",0,(short)h.call("GetIconFromSuite",out,h.readLong(s),ICN));
		int handle=h.readLong(out);h.check("the ICN# member",handle!=0);
		h.eq("its data",0x7f,h.readByte(h.readLong(handle)+0x7f));
	}

	static void controlOwner(PpcCarbonHarness h) throws Exception {
		int work=window(h),target=window(h);
		int r=h.alloc(8);h.call("SetRect",r,10,10,26,110); // left, top, right, bottom: a vertical scroll bar
		int control=h.call("NewControl",work,r,h.pstr(""),1,0,0,10,16,0);h.check("NewControl",control!=0);
		int pt=(50<<16)|18,found=h.alloc(4);
		h.check("found in the window it was made in",(short)h.call("FindControl",pt,work,found)!=0&&h.readLong(found)==control);
		h.memory.writeLong(h.readLong(control)+4,target); // contrlOwner: moved for good
		h.check("found in its owner",(short)h.call("FindControl",pt,target,found)!=0&&h.readLong(found)==control);
		h.eq("not in the work window any more",0,(short)h.call("FindControl",pt,work,found));
		h.call("DisposeWindow",work);h.call("DisposeWindow",target);
	}

	static void selfSend(PpcCarbonHarness h) throws Exception {
		final int[] calls={0};
		int tv=h.rt.nativeVector("test AE handler",(rt,c)->{calls[0]++;rt.ret(0);});
		int upp=h.call("NewAEEventHandlerUPP",tv);
		h.eq("AEInstallEventHandler",0,(short)h.call("AEInstallEventHandler",TEST,TEST,upp,0,0));
		int psn=h.alloc(8);h.eq("GetCurrentProcess",0,(short)h.call("GetCurrentProcess",psn));
		h.check("a real serial number",h.readLong(psn+4)!=2);
		int address=h.alloc(8),event=h.alloc(8),reply=h.alloc(8);
		h.eq("AECreateDesc",0,(short)h.call("AECreateDesc",0x70736e20,psn,8,address));
		h.eq("AECreateAppleEvent",0,(short)h.call("AECreateAppleEvent",TEST,TEST,address,-1,0,event));
		h.eq("AESend to our own serial number",0,(short)h.call("AESend",event,reply,1,0,-1,0,0)); // kAENoReply
		h.eq("not handled inside AESend",0,calls[0]);
		int record=h.alloc(16);
		h.check("a high-level event queued",(h.call("GetNextEvent",0x0400,record)&0xff)!=0);
		h.eq("kHighLevelEvent",23,h.readWord(record));
		h.eq("AEProcessAppleEvent",0,(short)h.call("AEProcessAppleEvent",record));
		h.eq("handled from the queue",1,calls[0]);
		// kCurrentProcess is dispatched at once
		h.memory.writeLong(psn,0);h.memory.writeLong(psn+4,2);
		int current=h.alloc(8),event2=h.alloc(8);
		h.call("AECreateDesc",0x70736e20,psn,8,current);h.call("AECreateAppleEvent",TEST,TEST,current,-1,0,event2);
		h.eq("AESend to kCurrentProcess",0,(short)h.call("AESend",event2,reply,1,0,-1,0,0));
		h.eq("handled inside AESend",2,calls[0]);
	}
}
