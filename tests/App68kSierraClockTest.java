import java.io.File;

/**
 * Sierra's Macintosh SCI interpreter makes the time of day from Time as (Time - $19BFCC00) / 43200 with a 16-bit DIVU,
 * which overflows from May 2007 on and leaves every script timer counting seconds stuck (Quest for Glory I never went on
 * from its character selection). A program carrying that code gets its own clock whole 28-year cycles back
 * (MacApp68k.ownClockShift) - Time and ReadDateTime agree, the divide fits again - and any other program keeps the
 * VM clock; an explicit -Dhz68k.yearshift leaves the clock alone.
 */
public class App68kSierraClockTest {
	static final int SECS=-0x110,TIME=-0x114,QUOTIENT=-0x118,DONE=-0x142;
	static int d(int offset){return offset&0xffff;}

	static byte[] code1(boolean sierra){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x41ed,d(SECS),0xa039);              // LEA SECS(A5),A0; _ReadDateTime
		a.w(0x2b78,0x020c,d(TIME));              // MOVE.L Time,TIME(A5)
		if(sierra)a.w(0x2038,0x020c,0x0480,0x19bf,0xcc00,0x80fc,0xa8c0,0x2b40,d(QUOTIENT)); // MOVE.L Time,D0; SUBI.L #$19BFCC00,D0; DIVU.W #43200,D0; MOVE.L D0,QUOTIENT(A5)
		a.w(0x3b7c,0x1234,d(DONE),0xa9f4);       // MOVE.W #$1234,DONE(A5); ExitToShell
		return a.assemble();
	}

	static File app(File dir,String name,boolean sierra) throws Exception {
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1(sierra)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		rf.write();return file;
	}

	/** Time, ReadDateTime's seconds and the program's DIVU result (unsigned). */
	static long[] run(File file) throws Exception {
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5+DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		return new long[]{m.readLong(a5+TIME)&0xffffffffL,m.readLong(a5+SECS)&0xffffffffL,m.readLong(a5+QUOTIENT)&0xffffffffL};
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		long base=0x19BFCC00L,now=Toolbox68k.macNow();
		if(now-base<65536L*43200L)throw new AssertionError("the VM clock is before May 2007: nothing to test");

		long[] sierra=run(app(dir,"SierraClockTest",true));
		long shift=now-sierra[0];
		System.out.printf("VM clock %d, Sierra program's Time %d (%.1f years back), ReadDateTime %d, DIVU $%08X%n",now,sierra[0],shift/(365.2425*86400),sierra[1],sierra[2]);
		if(Math.abs(sierra[1]-sierra[0])>1)throw new AssertionError("ReadDateTime "+sierra[1]+" and Time "+sierra[0]+" must agree");
		if(sierra[0]-base>=65536L*43200L)throw new AssertionError("the Sierra program's Time "+sierra[0]+" still overflows its divide");
		long cycles=Math.round((double)shift/Toolbox68k.CLOCK_CYCLE_SECONDS);
		if(cycles<1||Math.abs(shift-cycles*Toolbox68k.CLOCK_CYCLE_SECONDS)>2)throw new AssertionError("the shift must be whole 28-year cycles, not "+shift+" s");
		long t=sierra[0]-base;if(sierra[2]!=((t%43200)<<16|t/43200))throw new AssertionError(String.format("DIVU gave $%08X, not quotient %d remainder %d",sierra[2],t/43200,t%43200));

		long[] plain=run(app(dir,"PlainClockTest",false));
		if(Math.abs(plain[0]-Toolbox68k.macNow())>2)throw new AssertionError("a program without the Sierra code keeps the VM clock: "+plain[0]+" vs "+Toolbox68k.macNow());

		System.setProperty("hz68k.yearshift","0");
		try{long[] explicit=run(app(dir,"SierraClockTest",true));if(Math.abs(explicit[0]-Toolbox68k.macNow())>2)throw new AssertionError("-Dhz68k.yearshift=0 must leave the Sierra program on the VM clock");}
		finally{System.clearProperty("hz68k.yearshift");}
		System.out.println("App68kSierraClockTest passed");
		System.exit(0);
	}
}
