import java.io.File;

/**
 * A periodic extended Time Manager task the way SoundApp clocks its MIDI player: the task only DTInstalls a deferred task,
 * and the deferred task does the work (here 4 ms of it) and re-primes the task for 10 ms. The deferred task must run as the
 * timer interrupt ends (not at the next idle round), and with tmWakeUp set PrimeTime counts from the time the task was due,
 * not from now - so 20 periods take 200 ms, not 20 x (10 ms + the work + the idle wait). The main program waits with _Delay.
 * The music played 2.5 times too slow before. The deferred task also finds its own record in A0, where Bolo looks for it
 * (its globals are in dtReserved). Run with a display.
 */
public class App68kTimeManagerDriftTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0x41ed,0xffc0);                   // LEA -$40(A5),A0: TMTask (+22 count.w, +24 end.l, +26 deferred task.l)
		a.leaPc("task",1);a.w(0x2149,0x0006); // LEA task(PC),A1; MOVE.L A1,tmAddr(A0)
		a.w(0x42a8,0x000e,0x4268,0x0016);     // CLR.L tmWakeUp(A0); CLR.W 22(A0)
		a.w(0x43ed,0xff80,0x2149,0x001a);     // LEA -$80(A5),A1 (DeferredTask); MOVE.L A1,26(A0)
		a.w(0x337c,0x0007,0x0004,0x4269,0x0006); // MOVE.W #dtQType,qType(A1); CLR.W dtFlags(A1)
		a.leaPc("deferred",2);a.w(0x234a,0x0008,0x2348,0x000c); // MOVE.L A2,dtAddr(A1); MOVE.L A0,dtParm(A1)
		a.w(0xa458);                          // _InsXTime
		a.w(0xa193,0x2b40,0xffa0);            // _Microseconds; MOVE.L D0,-$60(A5): start
		a.w(0x41ed,0xffc0,0x700a,0xa05a);     // LEA -$40(A5),A0; MOVEQ #10,D0; _PrimeTime
		a.label("wait");
		a.w(0x207c,0x0000,0x0001,0xa03b);     // MOVEA.L #1,A0; _Delay (idle, as a program in WaitNextEvent)
		a.w(0x0c6d,0x0014,0xffd6);            // CMPI.W #20,-$2A(A5)
		a.branch(0x6d,"wait");                // BLT wait
		a.w(0x41ed,0xffc0,0xa059);            // LEA -$40(A5),A0; _RmvTime
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);     // MOVE.W #$1234,-$50(A5); _ExitToShell
		a.label("task");                      // Time Manager task (A1 = TMTask): defer the work
		a.w(0x2069,0x001a,0xa082,0x4e75);     // MOVEA.L 26(A1),A0; _DTInstall; RTS
		a.label("deferred");                  // deferred task (A1 = dtParm = TMTask)
		a.w(0x2349,0x0020,0x2348,0x0024);     // MOVE.L A1,32(A1); MOVE.L A0,36(A1): the registers it was called with
		a.w(0xa193,0x2400);                   // _Microseconds; MOVE.L D0,D2
		a.label("work");
		a.w(0xa193,0x9082,0x0c80,0x0000,0x0fa0); // _Microseconds; SUB.L D2,D0; CMPI.L #4000,D0
		a.branch(0x6d,"work");                // BLT work: 4 ms
		a.w(0x5269,0x0016,0x0c69,0x0014,0x0016); // ADDQ.W #1,22(A1); CMPI.W #20,22(A1)
		a.branch(0x6c,"done");                // BGE done
		a.w(0x2049,0x700a,0xa05a,0x4e75);     // MOVEA.L A1,A0; MOVEQ #10,D0; _PrimeTime; RTS
		a.label("done");
		a.w(0xa193,0x2340,0x0018,0x4e75);     // _Microseconds; MOVE.L D0,24(A1); RTS
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"TimerDriftApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(10000);
		if(!process.finished)throw new AssertionError("the periodic task stopped before 20 periods: "+process.exitMessage);
		int marker=process.memory.readWord(process.a5-0x50),count=process.memory.readWord(process.a5-0x2a);
		long elapsed=Integer.toUnsignedLong(process.memory.readLong(process.a5-0x28)-process.memory.readLong(process.a5-0x60));
		System.out.println("marker=$"+Integer.toHexString(marker)+" periods="+count+" elapsed="+elapsed+" us (200000 on a Mac)");
		int a1=process.memory.readLong(process.a5-0x40+32),a0=process.memory.readLong(process.a5-0x40+36);
		if(a1!=process.a5-0x40||a0!=process.a5-0x80)throw new AssertionError(String.format("the deferred task got A0=$%X A1=$%X, not its record $%X and its dtParm $%X",a0,a1,process.a5-0x80,process.a5-0x40));
		if(marker!=0x1234||count!=20)throw new AssertionError("the program did not finish its 20 periods");
		if(elapsed<195000)throw new AssertionError("20 periods of 10 ms took only "+elapsed+" us");
		if(elapsed>240000)throw new AssertionError("20 periods of 10 ms took "+elapsed+" us: the deferred task waited for the idle loop, or PrimeTime counted from now instead of tmWakeUp");
		System.out.println("68K Time Manager drift test passed.");
		System.exit(0);
	}
}
