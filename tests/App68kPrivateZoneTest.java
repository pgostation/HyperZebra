import java.io.File;

/**
 * FreeMem / MaxMem of a zone made with InitZone count only that zone: blocks made while it is the current zone reduce its
 * free space and DisposeHandle gives it back (Nisus Writer 4.03 sizes a scratch zone by allocating Handles in it and
 * shrinking it by FreeMem until that reports 0 - the application heap's megabytes made its size negative and it quit).
 * The program makes a 16 KB zone, reads FreeMem, NewHandle(1000), FreeMem, DisposeHandle, FreeMem, goes back to the
 * application zone and reads FreeMem again; the results are in its globals at A5-408.. . It also makes a Ptr in the zone
 * (it must lie inside it, PtrZone naming the zone) and offsets an empty region (its box moves). Run with a display.
 */
public class App68kPrivateZoneTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                       // segment header
		a.label("main");
		a.w(0xa01a,0x2b48,0xfe6c);                // _GetZone; MOVE.L A0,-404(A5)
		a.w(0x203c,0x0000,0x4000,0xa11e);         // MOVE.L #$4000,D0; _NewPtr
		a.w(0x2b48,0xfe70);                       // MOVE.L A0,-400(A5)
		a.w(0x43ed,0xfe78);                       // LEA -392(A5),A1: the InitZone parameter block
		a.w(0x2288);                              // MOVE.L A0,(A1): start
		a.w(0x2008,0x0680,0x0000,0x4000);         // MOVE.L A0,D0; ADDI.L #$4000,D0
		a.w(0x2340,0x0004);                       // MOVE.L D0,4(A1): limit
		a.w(0x337c,0x0003,0x0008);                // MOVE.W #3,8(A1): moreMasters
		a.w(0x42a9,0x000a);                       // CLR.L 10(A1): no grow-zone proc
		a.w(0x2049,0xa019);                       // MOVEA.L A1,A0; _InitZone
		a.w(0xa01c,0x2b40,0xfe68);                // _FreeMem; MOVE.L D0,-408(A5)
		a.w(0x203c,0x0000,0x03e8,0xa122);         // MOVE.L #1000,D0; _NewHandle
		a.w(0x2b48,0xfe64);                       // MOVE.L A0,-412(A5)
		a.w(0xa01c,0x2b40,0xfe60);                // _FreeMem; MOVE.L D0,-416(A5)
		a.w(0x206d,0xfe64,0xa023);                // MOVEA.L -412(A5),A0; _DisposeHandle
		a.w(0xa01c,0x2b40,0xfe5c);                // _FreeMem; MOVE.L D0,-420(A5)
		a.w(0x7014,0xa11e,0x2b48,0xfe50);         // MOVEQ #20,D0; _NewPtr; MOVE.L A0,-432(A5): a Ptr made in the private zone
		a.w(0xa148,0x2b48,0xfe4c);                // _PtrZone; MOVE.L A0,-436(A5)
		a.w(0x598f,0xa8d8,0x2b57,0xfe48);         // SUBQ.L #4,SP; _NewRgn; MOVE.L (SP),-440(A5): an empty region
		a.w(0x3f3c,0x0004,0x3f3c,0x010e,0xa8e0);  // OffsetRgn(rgn, 4, 270)
		a.w(0x206d,0xfe6c,0xa01b);                // MOVEA.L -404(A5),A0; _SetZone
		a.w(0xa01c,0x2b40,0xfe58);                // _FreeMem; MOVE.L D0,-424(A5)
		a.w(0x7001,0x2b40,0xfe54);                // MOVEQ #1,D0; MOVE.L D0,-428(A5): done
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);
		a.branch(0x60,"loop");
		return a.assemble();
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		MacApp68k process=MacApp68k.launch(buildApplication(new File(dir,"PrivateZoneApp")),null);
		boolean done=App68kSmokeTest.waitForLong(process,-428,20000);int a5=process.a5;
		if(!done)throw new AssertionError("the program did not finish: "+process.exitMessage);
		int empty=process.memory.readLong(a5-408),withHandle=process.memory.readLong(a5-416),disposed=process.memory.readLong(a5-420),applZone=process.memory.readLong(a5-424);
		System.out.println("FreeMem in the private zone: empty="+empty+" with a 1000-byte Handle="+withHandle+" after DisposeHandle="+disposed+"; application zone="+applZone);
		if(empty!=0x4000-52)throw new AssertionError("a fresh zone's free space is its size minus the 52-byte header: "+empty);
		if(withHandle!=empty-1012)throw new AssertionError("NewHandle(1000) takes 8+1000 rounded to 4, plus a master pointer, from the zone: "+withHandle);
		if(disposed!=empty)throw new AssertionError("DisposeHandle gives the space back: "+disposed);
		if(applZone<1000000)throw new AssertionError("back in the application zone FreeMem is the heap's again: "+applZone);
		// A Ptr made while the private zone is current lies inside it and PtrZone names it: Flash 4's Windows layer makes atoms
		// of (Ptr - zone) / 2 in its 2 KB atom zones
		int zone=process.memory.readLong(a5-400),pointer=process.memory.readLong(a5-432),ptrZone=process.memory.readLong(a5-436);
		System.out.println("NewPtr(20) in the zone at $"+Integer.toHexString(zone)+" -> $"+Integer.toHexString(pointer)+", PtrZone $"+Integer.toHexString(ptrZone));
		if(pointer<zone+52||pointer+20>zone+0x4000)throw new AssertionError("the Ptr lies in the zone's own memory: $"+Integer.toHexString(pointer));
		if(ptrZone!=zone)throw new AssertionError("PtrZone gives the private zone: $"+Integer.toHexString(ptrZone));
		// OffsetRgn moves an empty region's box too (PowerPlant's StEmptyVisRgn measures a SetOrigin by it)
		int data=process.memory.readLong(process.memory.readLong(a5-440));
		int top=(short)process.memory.readWord(data+2),left=(short)process.memory.readWord(data+4),bottom=(short)process.memory.readWord(data+6),right=(short)process.memory.readWord(data+8);
		if(top!=270||left!=4||bottom!=270||right!=4)throw new AssertionError("OffsetRgn(empty, 4, 270) box: "+top+","+left+","+bottom+","+right);
		System.out.println("68K private zone test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
