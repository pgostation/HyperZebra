import java.io.File;

/**
 * Time Manager task-active flag: PrimeTime sets bit 15 of TMTask.qType and the expiry clears it, also
 * for a task without a tmAddr. Some animation externals delay between frames with
 * InsXTime/PrimeTime and spins on BitTst(qType,0) until the bit clears - without it the stack hung
 * on its title card. Run with a display.
 */
public class App68kTimeManagerTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0x41ed,0xffc0,0x42a8,0x0006,0xa458); // LEA -$40(A5),A0 (TMTask); CLR.L tmAddr(A0); _InsXTime
		a.w(0x41ed,0xffc0,0x203c,0x0000,0x000a,0xa05a); // LEA -$40(A5),A0; MOVE.L #10,D0 (10 ms); _PrimeTime
		a.w(0x4227,0x486d,0xffc4,0x42a7,0xa85d,0x4a1f); // CLR.B -(SP); PEA qType; CLR.L -(SP); _BitTst; TST.B (SP)+
		a.branch(0x67,"fail");                // the active bit must be set right after PrimeTime
		a.label("loop");
		a.w(0x4227,0x486d,0xffc4,0x42a7,0xa85d,0x4a1f); // BitTst(qType,0) as Terazza spins
		a.branch(0x66,"loop");
		a.w(0x41ed,0xffc0,0xa059);            // LEA -$40(A5),A0; _RmvTime
		// RmvTime returns the unexpired time in tmCount: HyperCard's effects time a frame with a 600 s microsecond task
		a.w(0x41ed,0xffc0,0xa058);            // LEA -$40(A5),A0; _InsTime
		a.w(0x41ed,0xffc0,0x203c,0xdc3c,0xba00,0xa05a); // MOVE.L #-600000000,D0 (microseconds); _PrimeTime
		a.w(0x303c,0xffff);a.label("spin2");a.dbra(0,"spin2"); // a frame's worth of work
		a.w(0x41ed,0xffc0,0xa059);            // _RmvTime
		a.w(0x2b68,0x000a,0xffac);            // MOVE.L tmCount(A0),-$54(A5)
		a.w(0x3b7c,0x1234,0xffb0);            // MOVE.W #$1234,-$50(A5): done
		a.w(0xa9f4);                          // ExitToShell
		a.label("fail");
		a.w(0x3b7c,0x0bad,0xffb0,0xa9f4);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"TimerApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(10000);
		if(!process.finished)throw new AssertionError("the program still spins on the task-active bit: "+process.exitMessage);
		int marker=process.memory.readWord(process.a5-0x50);
		System.out.println("marker=$"+Integer.toHexString(marker)+" qType=$"+Integer.toHexString(process.memory.readWord(process.a5-0x3c))+" instructions="+process.cpu.instructions);
		if(marker!=0x1234)throw new AssertionError("the task-active bit was not set by PrimeTime (marker $"+Integer.toHexString(marker)+")");
		if((process.memory.readWord(process.a5-0x3c)&0x8000)!=0)throw new AssertionError("the task-active bit is still set after expiry");
		int remaining=process.memory.readLong(process.a5-0x54);
		System.out.println("RmvTime remainder of a 600 s task: "+remaining+" us (elapsed "+(600000000L+remaining)+" us)");
		if(remaining>=0||remaining<=-600000000)throw new AssertionError("RmvTime should leave the unexpired time in tmCount (negative microseconds, less than the primed 600 s)");
		System.out.println("68K Time Manager test passed.");
		System.exit(0);
	}
}
