/**
 * The scheduler poll between two 68K instructions is the machine's interrupt: guest code it runs (deferred tasks, Time Manager
 * tasks, Open Transport notifiers reaching the Toolbox through 68K glue) must not change the interrupted code's registers or
 * condition codes. A loop keeps 42 in D0 and a count in D1 while every poll runs a routine that zeroes both; MacSSH died
 * while typing when a notifier changed D0 in the middle of QuickTime's _QuickTimeDispatch. Headless.
 */
public final class M68kPollRegistersTest {
	public static void main(String[] args) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);final M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x702a);                         // MOVEQ #42,D0
		a.w(0x223c).l(100000);               // MOVE.L #100000,D1 (many polls apart)
		a.label("loop");
		a.w(0x0c80).l(42);a.branch(0x66,"fail"); // CMPI.L #42,D0; BNE fail
		a.w(0x5381);a.branch(0x66,"loop");   // SUBQ.L #1,D1; BNE loop
		a.w(0x7e01,0x4e75);                  // MOVEQ #1,D7; RTS
		a.label("fail");
		a.w(0x7eff,0x4e75);                  // MOVEQ #-1,D7; RTS
		byte[] code=a.assemble();memory.load(0x10000,code);
		memory.load(0x11000,new byte[]{0x70,0x00,0x72,0x00,0x44,(byte)0xfc,0x00,0x04,0x4e,0x75}); // MOVEQ #0,D0; MOVEQ #0,D1; MOVE #4,CCR (Z); RTS
		final int[] polls={0};
		cpu.setScheduler(c->{polls[0]++;c.call(0x11000);});
		cpu.a[7]=0x00fff000;cpu.d[7]=0;
		cpu.call(0x10000);
		if(cpu.d[7]!=1)throw new AssertionError("the interrupted loop saw its registers change across a poll (D7="+cpu.d[7]+", "+polls[0]+" polls)");
		if(polls[0]<10)throw new AssertionError("the loop ran through too few polls: "+polls[0]);
		System.out.println("M68kPollRegistersTest passed ("+polls[0]+" polls)");
	}
}
