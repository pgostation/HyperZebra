import java.io.File;

/**
 * MacintoshGarden21-22 sweep (Nov 1 2026): Arnold (Amstrad CPC emulator, Carbon) plays its sound with Apple's
 * CarbonSndPlayDoubleBuffer. It opens the channel without a userRoutine, stores its callback into chan->callBack afterwards,
 * and from the callback queues the next bufferCmd/callBackCmd by writing them into the channel record's own queue
 * (qHead--, queue[qHead] = cmd) instead of calling SndDoCommand. The Sound Manager used neither, the callback chain stopped
 * after the first buffer, and the emulation (paced by those buffers) froze in its boot message.
 *
 * The program here does the same without sound: its callback re-queues a callBackCmd through the record twice; three runs
 * are expected.
 *
 * Also: Allocate on the refNum of a resource file the Resource Manager holds open is noErr (Arrange-It reserves room in its
 * temporary file through FSpOpenResFile's refNum; rfNumErr came up as "Not enough space on disk!").
 */
public class App68kGarden21Test {
	// A5-relative globals (negative), below the QuickDraw globals InitGraf puts at -4(A5)..-$CA(A5)
	private static final int CHAN=0x13e,COUNT=0x140,CMD=0x130,START=0x138,DONE=0x128,ERR=0x126;

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e);                                  // PEA -4(A5); _InitGraf
		a.w(0x426d,0x10000-COUNT);                                  // CLR.W count(A5)
		a.w(0x42ad,0x10000-CHAN);                                   // CLR.L chan(A5): the Sound Manager allocates the record
		a.w(0x4267);                                                // CLR.W -(SP): the OSErr
		a.w(0x486d,0x10000-CHAN);                                   // PEA chan(A5): VAR chan
		a.w(0x3f3c,0x0005);                                         // MOVE.W #sampledSynth,-(SP)
		a.w(0x42a7);                                                // CLR.L -(SP): init
		a.w(0x42a7);                                                // CLR.L -(SP): no userRoutine
		a.w(0xa807);                                                // _SndNewChannel
		a.w(0x3b5f,0x10000-ERR);                                    // MOVE.W (SP)+,err(A5)
		a.w(0x206d,0x10000-CHAN);                                   // MOVEA.L chan(A5),A0
		a.peaPc("callback");                                        // PEA callback(PC)
		a.w(0x215f,0x0008);                                         // MOVE.L (SP)+,8(A0): chan->callBack = callback

		a.w(0x41ed,0x10000-CMD);                                    // LEA cmd(A5),A0
		a.w(0x30bc,13,0x4268,0x0002,0x42a8,0x0004);                 // callBackCmd, param1 0, param2 0
		a.w(0x4267);                                                // CLR.W -(SP): the OSErr
		a.w(0x2f2d,0x10000-CHAN);                                   // MOVE.L chan(A5),-(SP)
		a.w(0x486d,0x10000-CMD);                                    // PEA cmd(A5)
		a.w(0x4267);                                                // CLR.W -(SP): noWait = false
		a.w(0xa803);                                                // _SndDoCommand
		a.w(0x544f);                                                // ADDQ.W #2,SP

		a.w(0x598f,0xa975,0x2b5f,0x10000-START);                    // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,start(A5)
		a.label("loop");
		a.w(0xa9b4);                                                // _SystemTask: the Sound Manager's callbacks run at the event loop
		a.w(0x0c6d,0x0003,0x10000-COUNT);                           // CMPI.W #3,count(A5)
		a.branch(0x6c,"done");                                      // BGE done
		a.w(0x598f,0xa975,0x201f);                                  // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,D0
		a.w(0x90ad,0x10000-START);                                  // SUB.L start(A5),D0
		a.w(0x0c80);a.l(300);                                       // CMP.L #300,D0: give up after five seconds
		a.branch(0x6d,"loop");                                      // BLT loop
		a.label("done");
		a.w(0x3b7c,0x1234,0x10000-DONE);                            // MOVE.W #$1234,done(A5)
		a.w(0xa9f4);                                                // _ExitToShell

		a.label("callback");                                        // pascal callback(SndChannelPtr chan, SndCommand *cmd)
		a.w(0x206f,0x0008);                                         // MOVEA.L 8(SP),A0: chan
		a.w(0x526d,0x10000-COUNT);                                  // ADDQ.W #1,count(A5)
		a.w(0x0c6d,0x0003,0x10000-COUNT);                           // CMPI.W #3,count(A5)
		a.branch(0x6c,"return");                                    // BGE return
		// CarbonSndPlayDoubleBuffer's InsertSndDoCommand
		a.w(0x3028,0x0020);                                         // MOVE.W 32(A0),D0: qHead
		a.w(0x0c40,0xffff);                                         // CMPI.W #-1,D0
		a.branch(0x66,"head");                                      // BNE head
		a.w(0x3028,0x0022);                                         // MOVE.W 34(A0),D0: qHead = qTail
		a.label("head");
		a.w(0x0c40,0x0001);                                         // CMPI.W #1,D0
		a.branch(0x6d,"wrap");                                      // BLT wrap
		a.w(0x5340);                                                // SUBQ.W #1,D0
		a.branch(0x60,"put");                                       // BRA put
		a.label("wrap");
		a.w(0x3028,0x0022);                                         // MOVE.W 34(A0),D0
		a.label("put");
		a.w(0x3140,0x0020);                                         // MOVE.W D0,32(A0)
		a.w(0x48c0,0xe788);                                         // EXT.L D0; LSL.L #3,D0
		a.w(0x43f0,0x0824);                                         // LEA 36(A0,D0.L),A1: queue[qHead]
		a.w(0x32fc,13,0x4259,0x4291);                               // callBackCmd, 0, 0
		a.label("return");
		a.w(0x205f);                                                // MOVEA.L (SP)+,A0: the return address
		a.w(0x508f);                                                // ADDQ.L #8,SP: its two arguments
		a.w(0x4ed0);                                                // JMP (A0)
		return a.assemble();
	}

	static void allocateOnResourceFile(PpcCarbonHarness h) throws Exception {
		int pb=h.alloc(80);
		h.memory.writeWord(pb+24,PpcSampleApp6Test.lib(h,"CurResFile"));h.memory.writeLong(pb+36,4096);
		h.eq("Allocate on the program's resource file",0,(short)PpcSampleApp6Test.lib(h,"PBAllocateSync",pb));
		h.eq("the space asked for is granted",4096,h.memory.readLong(pb+40));
		h.memory.writeWord(pb+24,0x3039);
		h.eq("Allocate on a refNum nothing has open",-51,(short)PpcSampleApp6Test.lib(h,"PBAllocateSync",pb));
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("AllocateOnResourceFile",App68kGarden21Test::allocateOnResourceFile);
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"Garden21Test");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(60000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		if((short)m.readWord(a5-ERR)!=0)throw new AssertionError("SndNewChannel returned "+(short)m.readWord(a5-ERR));
		int count=m.readWord(a5-COUNT);
		if(count==0)throw new AssertionError("the callback stored into chan->callBack after SndNewChannel never ran");
		if(count<3)throw new AssertionError("the callBackCmd the callback wrote into the channel record's queue ran "+(count-1)+" of 2 times");
		System.out.println("68K Garden21 test passed (callback ran "+count+" times).");
		System.exit(0);
	}
}
