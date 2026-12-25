import java.io.File;

/**
 * RndSeed ($156) starts at a random value in 1..2^31-2 on every launch, and InitGraf's qd.randSeed takes it: MacYahtzee seeds
 * Random() from RndSeed and rolled the same dice each time it was opened while the VM booted it at a fixed $12345678.
 * -Dhz68k.rndseed fixes the value for reproducible checks.
 */
public class App68kRndSeedTest {
	static final int RND_SEED=-0x110,RAND_SEED=-0x114,DONE=-0x142;
	static int d(int offset){return offset&0xffff;}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);               // PEA -4(A5); _InitGraf
		a.w(0x2b78,0x0156,d(RND_SEED));          // MOVE.L RndSeed,RND_SEED(A5)
		a.w(0x2055,0x2b68,0xff82,d(RAND_SEED));  // MOVEA.L (A5),A0; MOVE.L -126(A0),RAND_SEED(A5): qd.randSeed
		a.w(0x3b7c,0x1234,d(DONE),0xa9f4);       // MOVE.W #$1234,DONE(A5); ExitToShell
		return a.assemble();
	}

	static int[] run(File file) throws Exception {
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5+DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		return new int[]{m.readLong(a5+RND_SEED),m.readLong(a5+RAND_SEED)};
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"RndSeedTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		rf.write();
		int[] first=run(file),second=run(file);
		System.out.printf("RndSeed $%08X / $%08X, qd.randSeed $%08X / $%08X%n",first[0],second[0],first[1],second[1]);
		for(int[] r:new int[][]{first,second}){
			if(r[0]<=0)throw new AssertionError(String.format("RndSeed $%08X is outside 1..2^31-2",r[0]));
			if(r[1]!=r[0])throw new AssertionError(String.format("InitGraf's randSeed $%08X is not RndSeed $%08X",r[1],r[0]));
		}
		if(first[0]==second[0])throw new AssertionError("two launches started with the same RndSeed");
		System.setProperty("hz68k.rndseed","42");
		try{int[] fixed=run(file);if(fixed[0]!=42||fixed[1]!=42)throw new AssertionError(String.format("-Dhz68k.rndseed=42 gave $%08X",fixed[0]));}
		finally{System.clearProperty("hz68k.rndseed");}
		System.out.println("App68kRndSeedTest passed");
		System.exit(0);
	}
}
