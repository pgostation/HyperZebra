import java.io.File;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;

/**
 * Commands queued with SndDoCommand wait for the notes queued before them: the program queues a freqDurationCmd of
 * 0.6 s, a quietCmd and a callBackCmd on one channel and measures how long the callback takes. The quietCmd used to
 * run at once and cut the note, so nothing was heard and the callback came back immediately - that is how Loom ends
 * every tune (its notes, quietCmd, callBackCmd), and why its music stayed silent.
 *
 * Needs an audio output: without one the synthesizer has nothing to play into, notes take no time, and the test says
 * so instead of failing.
 */
public class App68kSoundQueueTest {
	// A5-relative globals (negative), below the QuickDraw globals InitGraf puts at -4(A5)..-$CA(A5)
	private static final int CHAN=0x13e,FLAG=0x140,CMD=0x130,START=0x138,END=0x134,DONE=0x128,ERR=0x126;

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                  // PEA -4(A5); _InitGraf
		a.w(0x426d,0x10000-FLAG);                                   // CLR.W flag(A5)
		a.w(0x4267);                                                // CLR.W -(SP): the OSErr
		a.w(0x486d,0x10000-CHAN);                                   // PEA chan(A5): VAR chan
		a.w(0x3f3c,0x0001);                                         // MOVE.W #squareWaveSynth,-(SP)
		a.w(0x42a7);                                                // CLR.L -(SP): init
		a.peaPc("callback");                                        // PEA callback(PC): userRoutine
		a.w(0xa807);                                                // _SndNewChannel
		a.w(0x3b5f,0x10000-ERR);                                    // MOVE.W (SP)+,err(A5)

		command(a,40,1200,69);a.branch(0x61,"send");        // freqDurationCmd: note 69 for 1200 half-milliseconds
		command(a,3,0,0);a.branch(0x61,"send");        // quietCmd behind it
		command(a,13,0,0);a.branch(0x61,"send");        // callBackCmd behind that

		a.w(0x558f,0xa975,0x2b5f,0x10000-START);                    // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,start(A5)
		a.label("loop");
		a.w(0xa9b4);                                                // _SystemTask: the Sound Manager's callbacks run at the event loop
		a.w(0x4a6d,0x10000-FLAG);                                   // TST.W flag(A5)
		a.branch(0x66,"done");                                      // BNE done
		a.w(0x558f,0xa975,0x201f);                                  // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,D0
		a.w(0x90ad,0x10000-START);                                  // SUB.L start(A5),D0
		a.w(0x0c80);a.l(300);                                       // CMP.L #300,D0: give up after five seconds
		a.branch(0x6d,"loop");                                      // BLT loop
		a.label("done");
		a.w(0x558f,0xa975,0x2b5f,0x10000-END);                      // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,end(A5)
		a.w(0x3b7c,0x1234,0x10000-DONE);                            // MOVE.W #$1234,done(A5)
		a.w(0xa9f4);                                                // _ExitToShell

		a.label("send");                                            // SndDoCommand(chan, cmd(A5), false)
		a.w(0x4267);                                                // CLR.W -(SP): the OSErr
		a.w(0x2f2d,0x10000-CHAN);                                   // MOVE.L chan(A5),-(SP)
		a.w(0x486d,0x10000-CMD);                                    // PEA cmd(A5)
		a.w(0x4267);                                                // CLR.W -(SP): noWait = false
		a.w(0xa803);                                                // _SndDoCommand
		a.w(0x301f);                                                // MOVE.W (SP)+,D0
		a.w(0x4e75);                                                // RTS

		a.label("callback");                                        // pascal callback(SndChannelPtr, SndCommand*)
		a.w(0x205f);                                                // MOVEA.L (SP)+,A0: the return address
		a.w(0x508f);                                                // ADDQ.L #8,SP: its two arguments
		a.w(0x3b7c,0x0001,0x10000-FLAG);                            // MOVE.W #1,flag(A5)
		a.w(0x4ed0);                                                // JMP (A0)
		return a.assemble();
	}

	/** Fills the command block at cmd(A5). */
	private static void command(Mini68kAssembler a,int kind,int param1,int param2){
		a.w(0x41ed,0x10000-CMD);                                    // LEA cmd(A5),A0
		a.w(0x30bc,kind);                                           // MOVE.W #kind,(A0)
		a.w(0x317c,param1&0xffff,0x0002);                           // MOVE.W #param1,2(A0)
		a.w(0x217c);a.l(param2);a.w(0x0004);                        // MOVE.L #param2,4(A0)
	}

	public static void main(String[] args) throws Exception {
		AudioFormat format=new AudioFormat(22050,16,1,true,true);
		if(!AudioSystem.isLineSupported(new DataLine.Info(SourceDataLine.class,format))){
			TestSkip.whole("no audio output");System.exit(0);}

		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"SoundQueueTest");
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
		if(m.readWord(a5-FLAG)==0)throw new AssertionError("the callback queued behind the note never ran");
		int ticks=m.readLong(a5-END)-m.readLong(a5-START);
		if(ticks<18)throw new AssertionError("the callback came back after "+ticks+" ticks: the quietCmd queued behind the 0.6 s note cut it instead of waiting");
		System.out.println("68K sound queue test passed ("+ticks+" ticks).");
		System.exit(0);
	}
}
