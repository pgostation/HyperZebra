import java.io.File;

/**
 * Thread Manager: a thread's switch-out procedure sees the thread as the switch left it. The thread notes a wakeup that came in
 * (GUSI's fWakeup, set by an Open Transport notifier inside the thread's last call) and then stops itself; its switch-out
 * procedure asks GetThreadState for its own state, finds it stopped and readies itself with SetThreadReadyGivenTaskRef, as
 * GUSI's switcher does (MacSSH) - the main thread's next YieldToAnyThread must then resume it. Before, the VM answered
 * "running" there and ignored the readying, and the thread slept for good. Run headless, in both switching modes.
 */
public class App68kThreadSwitcherTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                     // InitGraf
		a.w(0x3b7c,0xffff,0xfe42,0x426d,0xfe40,0x42ad,0xfe3c,0x426d,0xfe38,0x426d,0xfe36); // state seen -446 = -1, resumed -448, turns -452, wakeup -456, readied -458
		// NewThread(kCooperativeThread, thread, 0, 0, 0, VAR result(-444), VAR id(-440))
		a.w(0x4267,0x2f3c,0x0000,0x0001);a.peaPc("thread");a.w(0x42a7,0x42a7,0x42a7,0x486d,0xfe44,0x486d,0xfe48,0x303c,0x0e03,0xabf2,0x301f);
		// SetThreadSwitcher(id, outProc, 0, FALSE = switch-out)
		a.w(0x4267,0x2f2d,0xfe48);a.peaPc("outproc");a.w(0x42a7,0x4227,0x303c,0x070a,0xabf2,0x301f);
		a.label("loop");
		a.w(0x4267,0x42a7,0x303c,0x0205,0xabf2,0x4a5f);               // YieldToAnyThread
		a.w(0x52ad,0xfe3c);                                            // turns++
		a.w(0x4a6d,0xfe40);a.branch(0x66,"done");                     // the thread resumed
		a.w(0x0cad,0x0000,0x00c8,0xfe3c);a.branch(0x6d,"loop");       // at most 200 turns
		a.label("done");
		a.w(0x3b7c,0x1234,0xfe3a);                                     // done marker -454
		a.w(0xa9f4);
		a.label("thread");                                             // pascal void* thread(void* param)
		a.w(0x4e56,0x0000);
		a.w(0x3b7c,0x0001,0xfe38);                                     // a wakeup came in before it stops
		a.w(0x4267,0x2f3c,0x0000,0x0001,0x3f3c,0x0001,0x42a7,0x303c,0x0508,0xabf2,0x4a5f); // SetThreadState(kCurrentThreadID, kStoppedThreadState, kNoThreadID)
		a.w(0x3b7c,0x0001,0xfe40);                                     // resumed
		a.w(0x42ae,0x000c);                                            // result 0
		a.w(0x4e5e,0x205f,0x588f,0x4ed0);                              // UNLK; return popping the parameter
		a.label("outproc");                                            // pascal void outProc(ThreadID id, void* param)
		a.w(0x4e56,0x0000);
		a.w(0x4267,0x2f2e,0x000c,0x486d,0xfe42,0x303c,0x0407,0xabf2,0x4a5f); // GetThreadState(id, VAR -446)
		a.w(0x0c6d,0x0001,0xfe42);a.branch(0x66,"out");               // not stopped: nothing to do
		a.w(0x4a6d,0xfe38);a.branch(0x67,"out");                      // no wakeup pending
		a.w(0x4267,0x2f3c,0x0000,0x0001,0x2f2e,0x000c,0x303c,0x0410,0xabf2,0x4a5f); // SetThreadReadyGivenTaskRef(task, id)
		a.w(0x3b7c,0x0001,0xfe36);                                     // readied
		a.label("out");
		a.w(0x4e5e,0x205f,0x508f,0x4ed0);                              // UNLK; return popping both parameters
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"ThreadSwitcherApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(10000);
		if(!process.finished)throw new AssertionError("the program did not finish: "+process.exitMessage);
		int marker=process.memory.readWord(process.a5-454),seen=(short)process.memory.readWord(process.a5-446),resumed=process.memory.readWord(process.a5-448),
			readied=process.memory.readWord(process.a5-458),turns=process.memory.readLong(process.a5-452);
		System.out.println("marker=$"+Integer.toHexString(marker)+" state seen="+seen+" readied="+readied+" resumed="+resumed+" main turns="+turns);
		if(marker!=0x1234)throw new AssertionError("the program did not reach its end (marker $"+Integer.toHexString(marker)+"): "+process.exitMessage);
		if(seen!=1)throw new AssertionError("the switch-out procedure saw its stopping thread in state "+seen+", not stopped (1)");
		if(readied!=1)throw new AssertionError("the switch-out procedure did not ready its thread");
		if(resumed!=1)throw new AssertionError("the thread readied in its switch-out procedure never resumed ("+turns+" turns)");
		System.out.println("68K Thread Manager switcher test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
