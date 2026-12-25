import java.io.File;

/**
 * The CPU speed throttle (Toolbox68k.throttle): a program paced by its own loops runs at about Toolbox68k.mips
 * million instructions per second while it does something the user can see (here: polling Button), and a long
 * trap-free stretch afterwards runs at host speed. Run with a display.
 */
public class App68kSpeedTest {
	/** {@code outer} rounds of Button + a 65536-iteration DBRA loop, then {@code quiet} rounds of the bare loop. */
	static byte[] code1(int outer,int quiet){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0x363c,outer-1);a.label("outer");  // MOVE.W #outer-1,D3 (traps may clobber D0-D2)
		a.w(0x4267,0xa974,0x544f);            // CLR.W -(SP); _Button; ADDQ.W #2,SP
		a.w(0x303c,0xffff);a.label("spin");a.dbra(0,"spin");
		a.dbra(3,"outer");
		a.w(0x363c,quiet-1);a.label("quiet");  // MOVE.W #quiet-1,D3
		a.w(0x303c,0xffff);a.label("spin2");a.dbra(0,"spin2");
		a.dbra(3,"quiet");
		a.w(0x3b7c,0x1234,0xffb0);            // MOVE.W #$1234,-$50(A5): done
		a.w(0xa9f4);                          // ExitToShell
		return a.assemble();
	}

	static long run(String name,int outer,int quiet,int mips) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1(outer,quiet)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		Toolbox68k.mips=mips;
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(60000);
		// from the program's first instruction: start-up (the extensions' INITs of a System Folder with QuickTime and the like) is not the program's speed
		long took=(System.nanoTime()-process.codeStartedAt)/1_000_000L;
		if(process.codeStartedAt==0)throw new AssertionError(name+" did not start: "+process.exitMessage);
		if(!process.finished)throw new AssertionError(name+" did not finish: "+process.exitMessage);
		if(process.memory.readWord(process.a5-0x50)!=0x1234)throw new AssertionError(name+" did not reach the end: "+process.exitMessage);
		System.out.println(name+": exit="+process.exitMessage+" pc=$"+Integer.toHexString(process.cpu.pc)+" mips="+mips+" instructions="+process.cpu.instructions+" charged="+process.cpu.charged+" took "+took+" ms");
		return took;
	}

	public static void main(String[] args) throws Exception {
		// 400 x 65536 = 26 M instructions of visible work: ~3.4 s at 32 MIPS (a real 68040's 32 MIPS run Toolbox68k.WEIGHT times fewer of the VM's)
		run("SpeedWarmUp",400,1,0); // the interpreter's JIT warm-up would otherwise be measured as "unpaced"
		long fast=run("SpeedFast",400,1,0);
		long paced=run("SpeedPaced",400,1,32);
		long expected=(long)(400*65536L*Toolbox68k.WEIGHT/32000);
		if(paced<expected*0.85)throw new AssertionError("the throttle did not pace the program: "+paced+" ms for 26 M instructions at 32 MIPS (about "+expected+" ms)");
		if(paced<fast*2)throw new AssertionError("pacing made little difference: unpaced "+fast+" ms, paced "+paced+" ms");
		// 1000 x 65536 = 65 M trap-free instructions after a short visible phase: paced for 500 ms of virtual time only, then host speed
		long quiet=run("SpeedQuiet",1,1000,32);
		if(quiet>=1500)throw new AssertionError("a trap-free computation stayed paced: "+quiet+" ms");
		System.out.println("68K speed throttle test passed.");
		System.exit(0);
	}
}
