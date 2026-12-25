/**
 * Behaviours the SampleMacPPCApp6 programs needed (Oct 27 2026), through InterfaceLib as PowerPC code calls it:
 * - a routine descriptor is a Ptr GetPtrSize knows (Public Address copies its LDEF/CDEF descriptors into 6-byte "fake"
 *   definition resources with GetPtrSize + SetHandleSize + BlockMove; with size 0 its list ran a bare JMP $0);
 * - the launch's Open Application event, suspended by its handler, keeps its attributes until AEResumeTheCurrentEvent
 *   (NewsWatcher 2.0: "An unexpected error occurred: -1701" at every start);
 * - the Serial glue works on a port the program opened and answers notOpenErr on one it did not (Pretzel 3.0b4 stopped at
 *   "Unexpected error, ID = -28" from SerReset after OpenDriver(".AIn") had succeeded);
 * - FlushFile on the refNum of an open resource file is noErr (Onslaught flushes its settings file so: Toolbox Code -51);
 * - a tab drawn with a host font is a blank about two spaces wide, as in Geneva (NetPresenz's log fields ran together).
 */
public final class PpcSampleApp6Test {
	private PpcSampleApp6Test(){}

	static int lib(PpcCarbonHarness h,String name,int... args) throws Exception {
		int tvector=h.rt.nativeSymbol("InterfaceLib",name,Pef.CLASS_TVECTOR,false);
		h.check(name+" is exported",tvector!=0);
		return h.rt.cpu.call(tvector,args,null);
	}
	static int fourcc(String s){return ResourceFile68k.fourcc(s);}

	static void routineDescriptors(PpcCarbonHarness h) throws Exception {
		int code=h.alloc(8),tvector=h.alloc(8);h.memory.writeLong(code,0x4e800020);h.memory.writeLong(tvector,code); // blr
		int rd=lib(h,"NewRoutineDescriptor",tvector,0x3bb0,1);
		h.eq("GetPtrSize of a routine descriptor (12-byte header + one 20-byte record)",32,lib(h,"GetPtrSize",rd));
		int fat=lib(h,"NewFatRoutineDescriptor",h.alloc(4),tvector,0x3bb0);
		h.eq("GetPtrSize of a fat routine descriptor",52,lib(h,"GetPtrSize",fat));
		// copied into a handle as Public Address does, the copy is the whole descriptor
		int handle=lib(h,"NewHandle",6);lib(h,"SetHandleSize",handle,lib(h,"GetPtrSize",rd));
		h.eq("the handle took the descriptor's size",32,lib(h,"GetHandleSize",handle));
		lib(h,"DisposeRoutineDescriptor",rd);lib(h,"DisposeRoutineDescriptor",fat);
	}

	static void suspendedLaunchEvent(PpcCarbonHarness h) throws Exception {
		Toolbox68k tb=h.rt.toolbox;M68kMemory memory=h.memory;
		// a 68K handler that keeps the event's descriptor and suspends it: MOVEA.L 12(SP),A0; LEA kept,A1; MOVE.L (A0)+,(A1)+;
		// MOVE.L (A0),(A1); MOVEA.L 12(SP),A0; SUBQ.L #2,SP; MOVE.L A0,-(SP); MOVE.L #$022B,D0; _Pack8; ADDQ.L #2,SP;
		// CLR.W 16(SP); MOVEA.L (SP)+,A0; LEA 12(SP),SP; JMP (A0)
		int kept=h.alloc(8),handler=h.alloc(64);
		byte[] code={0x20,0x6f,0x00,0x0c, 0x43,(byte)0xf9,(byte)(kept>>>24),(byte)(kept>>>16),(byte)(kept>>>8),(byte)kept, 0x22,(byte)0xd8, 0x22,(byte)0x90,
			0x20,0x6f,0x00,0x0c, 0x55,(byte)0x8f, 0x2f,0x08, 0x20,0x3c,0x00,0x00,0x02,0x2b, (byte)0xa8,0x16, 0x54,(byte)0x8f,
			0x42,0x6f,0x00,0x10, 0x20,0x5f, 0x4f,(byte)0xef,0x00,0x0c, 0x4e,(byte)0xd0};
		memory.load(handler,code);
		h.eq("AEInstallEventHandler",0,(short)lib(h,"AEInstallEventHandler",fourcc("aevt"),fourcc("oapp"),handler,0,0));
		// the launch's Open Application event as WaitNextEvent hands it over, then AEProcessAppleEvent
		EventManager68k.Event e=new EventManager68k.Event(EventManager68k.HIGH_LEVEL_EVT);tb.appleEvents.queued(e);
		int record=h.alloc(16);memory.writeWord(record,EventManager68k.HIGH_LEVEL_EVT);memory.writeLong(record+2,fourcc("aevt"));memory.writeLong(record+10,fourcc("oapp"));
		h.eq("AEProcessAppleEvent",0,(short)lib(h,"AEProcessAppleEvent",record));
		h.check("the handler kept the event",memory.readLong(kept)==fourcc("aevt")&&memory.readLong(kept+4)!=0);
		int type=h.alloc(4),data=h.alloc(4),actual=h.alloc(4);
		h.eq("the suspended event's class attribute after the handler returned",0,(short)lib(h,"AEGetAttributePtr",kept,fourcc("evcl"),fourcc("type"),type,data,4,actual));
		h.eq("its class",fourcc("aevt"),memory.readLong(data));
		// kAENoDispatch: the event has been handled; the Apple Event Manager disposes of it now
		h.eq("AEResumeTheCurrentEvent",0,(short)lib(h,"AEResumeTheCurrentEvent",kept,0,0,0));
		h.eq("after resuming, the event is gone",-1701,(short)lib(h,"AEGetAttributePtr",kept,fourcc("evcl"),fourcc("type"),type,data,4,actual));
	}

	static void serialGlue(PpcCarbonHarness h) throws Exception {
		M68kMemory memory=h.memory;
		int ref=h.alloc(4),count=h.alloc(4),status=h.alloc(8);
		h.eq("SerReset on a port not opened",-28,(short)lib(h,"SerReset",-6,0x0cc2));
		h.eq("OpenDriver(.AIn)",0,(short)lib(h,"OpenDriver",h.pstr(".AIn"),ref));
		int in=(short)memory.readWord(ref);h.eq("its refNum",-6,in);
		h.eq("OpenDriver(.AOut)",0,(short)lib(h,"OpenDriver",h.pstr(".AOut"),ref));
		h.eq("SerReset (9600 baud, 8N1)",0,(short)lib(h,"SerReset",in,0x0cc2));
		h.eq("SerSetBuf",0,(short)lib(h,"SerSetBuf",in,h.alloc(1024),1024));
		int shake=h.alloc(8);h.eq("SerHShake",0,(short)lib(h,"SerHShake",in,shake));
		memory.writeLong(count,99);h.eq("SerGetBuf",0,(short)lib(h,"SerGetBuf",in,count));h.eq("nothing waiting",0,memory.readLong(count));
		memory.writeLong(status,-1);h.eq("SerStatus",0,(short)lib(h,"SerStatus",in,status));h.eq("no errors, nothing pending",0,memory.readLong(status));
		h.eq("SerReset on port B, never opened",-28,(short)lib(h,"SerReset",-8,0x0cc2));
		lib(h,"CloseDriver",in);
		h.eq("SerReset after CloseDriver",-28,(short)lib(h,"SerReset",in,0x0cc2));
	}

	static void flushResourceFile(PpcCarbonHarness h) throws Exception {
		int pb=h.alloc(80);
		h.memory.writeWord(pb+24,lib(h,"CurResFile"));
		h.eq("FlushFile on the program's resource file",0,(short)lib(h,"PBFlushFileSync",pb));
		h.memory.writeWord(pb+24,0x3039);
		h.eq("FlushFile on a refNum nothing has open",-51,(short)lib(h,"PBFlushFileSync",pb));
	}

	static void tabGlyph(PpcCarbonHarness h) throws Exception {
		Toolbox68k tb=h.rt.toolbox;java.awt.Font geneva=Fonts68k.font(3,12,0);
		String shown=tb.decodeFor(geneva,"4:05 PM\t26.10.27".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
		h.eq("one character per byte still",16,shown.length());
		h.eq("the tab as a blank glyph","4:05 PM\u200226.10.27",shown);
		int tab=Fonts68k.width(geneva,shown)-Fonts68k.width(geneva,"4:05 PM26.10.27"),space=Fonts68k.width(geneva," ");
		h.check("a tab advances like two spaces of a proportional font (tab "+tab+", space "+space+")",tab>=space+1&&tab<=3*space);
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("RoutineDescriptorSize",PpcSampleApp6Test::routineDescriptors);
		PpcCarbonHarness.run("SuspendedLaunchEvent",PpcSampleApp6Test::suspendedLaunchEvent);
		PpcCarbonHarness.run("SerialGlue",PpcSampleApp6Test::serialGlue);
		PpcCarbonHarness.run("FlushResourceFile",PpcSampleApp6Test::flushResourceFile);
		PpcCarbonHarness.run("TabGlyph",PpcSampleApp6Test::tabGlyph);
		System.out.println("PpcSampleApp6Test passed");
		System.exit(0);
	}
}
