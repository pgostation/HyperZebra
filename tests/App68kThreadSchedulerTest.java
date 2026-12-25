import java.io.File;

/**
 * Thread Manager: a SetThreadScheduler proc decides who runs next. While its "stay" flag is set it answers the running thread's
 * ID, and neither YieldToAnyThread nor YieldToThread with the other thread suggested may switch then; with the flag clear it
 * answers kNoThreadID and the default round-robin runs the other thread. Cythera's TTaskMaster scheduler keeps its conversation
 * thread running this way: the VM switched anyway, the main thread's event loop took the *MORE* click and the game quit, and
 * the map thread closed the conversation on every frame. Run headless, in both switching modes.
 */
public class App68kThreadSchedulerTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                     // InitGraf
		a.w(0x426d,0xfe40,0x42ad,0xfe3c,0x426d,0xfe34,0x42ad,0xfe30);  // thread runs -448, main turns -452, stay flag -460, scheduler calls -464
		// NewThread(kCooperativeThread, thread, 0, 0, 0, VAR result(-444), VAR id(-440))
		a.w(0x4267,0x2f3c,0x0000,0x0001);a.peaPc("thread");a.w(0x42a7,0x42a7,0x42a7,0x486d,0xfe44,0x486d,0xfe48,0x303c,0x0e03,0xabf2,0x301f);
		a.w(0x4267);a.peaPc("sched");a.w(0x303c,0x0209,0xabf2,0x4a5f); // SetThreadScheduler(sched)
		a.w(0x3b7c,0x0001,0xfe34);                                     // stay
		for(int i=0;i<5;i++)a.w(0x4267,0x42a7,0x303c,0x0205,0xabf2,0x4a5f); // YieldToAnyThread
		a.w(0x3b6d,0xfe40,0xfe2e);                                     // thread runs so far -> -466
		for(int i=0;i<3;i++)a.w(0x4267,0x2f2d,0xfe48,0x303c,0x0205,0xabf2,0x4a5f); // YieldToThread(the thread)
		a.w(0x3b6d,0xfe40,0xfe2c);                                     // thread runs so far -> -468
		a.w(0x426d,0xfe34);                                            // the scheduler leaves the choice to the Thread Manager
		a.label("loop");
		a.w(0x4267,0x42a7,0x303c,0x0205,0xabf2,0x4a5f);               // YieldToAnyThread
		a.w(0x52ad,0xfe3c);                                            // main turns++
		a.w(0x0c6d,0x0003,0xfe40);a.branch(0x6c,"done");              // the thread ran three times
		a.w(0x0cad,0x0000,0x00c8,0xfe3c);a.branch(0x6d,"loop");       // at most 200 turns
		a.label("done");
		a.w(0x3b7c,0x1234,0xfe3a);                                     // done marker -454
		a.w(0xa9f4);
		a.label("thread");                                             // pascal void* thread(void* param)
		a.w(0x4e56,0x0000);
		a.label("tloop");
		a.w(0x526d,0xfe40);                                            // thread runs++
		a.w(0x4267,0x42a7,0x303c,0x0205,0xabf2,0x4a5f);               // YieldToAnyThread
		a.w(0x0c6d,0x0003,0xfe40);a.branch(0x6d,"tloop");
		a.w(0x42ae,0x000c);                                            // result 0
		a.w(0x4e5e,0x205f,0x588f,0x4ed0);                              // UNLK; return popping the parameter
		a.label("sched");                                              // pascal ThreadID sched(SchedulerInfoRecPtr info)
		a.w(0x4e56,0x0000,0x52ad,0xfe30,0x206e,0x0008);                // LINK; calls++; A0 = info
		a.w(0x4a6d,0xfe34,0x6708);                                     // stay flag clear: BEQ none
		a.w(0x2d68,0x0004,0x000c,0x6004);                              // result = info->CurrentThreadID; BRA out
		a.w(0x42ae,0x000c);                                            // none: result = kNoThreadID
		a.w(0x4e5e,0x205f,0x588f,0x4ed0);                              // out: UNLK; return popping the parameter
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"ThreadSchedulerApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(10000);
		if(!process.finished)throw new AssertionError("the program did not finish: "+process.exitMessage);
		int marker=process.memory.readWord(process.a5-454),runs=process.memory.readWord(process.a5-448),afterAny=process.memory.readWord(process.a5-466),
			afterSuggested=process.memory.readWord(process.a5-468),calls=process.memory.readLong(process.a5-464),turns=process.memory.readLong(process.a5-452);
		System.out.println("marker=$"+Integer.toHexString(marker)+" thread runs: kept "+afterAny+", suggested "+afterSuggested+", free "+runs+"; scheduler calls="+calls+" main turns="+turns);
		if(marker!=0x1234)throw new AssertionError("the program did not reach its end (marker $"+Integer.toHexString(marker)+"): "+process.exitMessage);
		if(calls<8)throw new AssertionError("the scheduler was asked only "+calls+" times");
		if(afterAny!=0)throw new AssertionError("YieldToAnyThread switched although the scheduler kept the running thread ("+afterAny+" thread runs)");
		if(afterSuggested!=0)throw new AssertionError("YieldToThread switched to the suggested thread although the scheduler kept the running one");
		if(runs<3)throw new AssertionError("with kNoThreadID from the scheduler the other thread never ran ("+runs+" runs in "+turns+" turns)");
		System.out.println("68K Thread Manager scheduler test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
