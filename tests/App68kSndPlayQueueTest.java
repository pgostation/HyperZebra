import java.io.File;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;

/**
 * An asynchronous SndPlay on a channel that is still playing waits in the channel's queue: the program plays a 0.5 s
 * sound and a 0.1 s sound with SndPlay(chan, h, true), each followed by a callBackCmd, and notes when each callback
 * comes. The second sound used to start at once on top of the first, so both callbacks came after 0.1 s - Smacker
 * (Warcraft II's Blizzard logo) paces its video by those callbacks and showed about one frame a second.
 *
 * Needs an audio output (sounds take no time without one): the test says so instead of failing.
 */
public class App68kSndPlayQueueTest {
	// A5-relative globals (negative), below the QuickDraw globals InitGraf puts at -4(A5)..-$CA(A5)
	private static final int CHAN=0x13e,FLAG=0x140,CMD=0x130,START=0x138,T1=0x134,DONE=0x128,ERR=0x126,H1=0x144,H2=0x148,T2=0x14c;

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                  // PEA -4(A5); _InitGraf
		a.w(0x426d,0x10000-FLAG);                                   // CLR.W flag(A5)
		a.w(0x42ad,0x10000-T1,0x42ad,0x10000-T2);                   // CLR.L t1(A5); CLR.L t2(A5)
		a.w(0x4267);                                                // CLR.W -(SP): the OSErr
		a.w(0x486d,0x10000-CHAN);                                   // PEA chan(A5): VAR chan
		a.w(0x3f3c,0x0005);                                         // MOVE.W #sampledSynth,-(SP)
		a.w(0x42a7);                                                // CLR.L -(SP): init
		a.peaPc("callback");                                        // PEA callback(PC): userRoutine
		a.w(0xa807);                                                // _SndNewChannel
		a.w(0x3b5f,0x10000-ERR);                                    // MOVE.W (SP)+,err(A5)
		for(int id:new int[]{128,129}){                             // GetResource('snd ', id)
			a.w(0x598f,0x2f3c);a.l(0x736e6420);a.w(0x3f3c,id,0xa9a0);
			a.w(0x2b5f,0x10000-(id==128?H1:H2));}                   // MOVE.L (SP)+,h(A5)

		a.w(0x558f,0xa975,0x2b5f,0x10000-START);                    // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,start(A5)
		play(a,H1);command(a,13,1,0);a.branch(0x61,"send");         // SndPlay(0.5 s, async); callBackCmd 1
		play(a,H2);command(a,13,2,0);a.branch(0x61,"send");         // SndPlay(0.1 s, async); callBackCmd 2

		a.label("loop");
		a.w(0xa9b4);                                                // _SystemTask: the Sound Manager's callbacks run at the event loop
		for(int bit:new int[]{1,2}){int at=bit==1?T1:T2;String skip="skip"+bit;
			a.w(0x4aad,0x10000-at);a.branch(0x66,skip);             // TST.L t(A5); BNE skip: already seen
			a.w(0x302d,0x10000-FLAG,0x0240,bit);a.branch(0x67,skip); // MOVE.W flag(A5),D0; ANDI.W #bit,D0; BEQ skip
			a.w(0x558f,0xa975,0x2b5f,0x10000-at);                   // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,t(A5)
			a.label(skip);}
		a.w(0x302d,0x10000-FLAG,0x0c40,0x0003);a.branch(0x67,"done"); // MOVE.W flag(A5),D0; CMPI.W #3,D0; BEQ done
		a.w(0x558f,0xa975,0x201f);                                  // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,D0
		a.w(0x90ad,0x10000-START);                                  // SUB.L start(A5),D0
		a.w(0x0c80);a.l(300);                                       // CMP.L #300,D0: give up after five seconds
		a.branch(0x6d,"loop");                                      // BLT loop
		a.label("done");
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
		a.w(0x2257);                                                // MOVEA.L (SP),A1: the command
		a.w(0x3029,0x0002);                                         // MOVE.W 2(A1),D0: its param1
		a.w(0x816d,0x10000-FLAG);                                   // OR.W D0,flag(A5)
		a.w(0x508f);                                                // ADDQ.L #8,SP: its two arguments
		a.w(0x4ed0);                                                // JMP (A0)
		return a.assemble();
	}

	/** SndPlay(chan, h(A5), true). */
	private static void play(Mini68kAssembler a,int handle){
		a.w(0x4267);                                                // CLR.W -(SP): the OSErr
		a.w(0x2f2d,0x10000-CHAN);                                   // MOVE.L chan(A5),-(SP)
		a.w(0x2f2d,0x10000-handle);                                 // MOVE.L h(A5),-(SP)
		a.w(0x3f3c,0x0100);                                         // MOVE.W #$0100,-(SP): async = true
		a.w(0xa805);                                                // _SndPlay
		a.w(0x3b5f,0x10000-ERR);                                    // MOVE.W (SP)+,err(A5)
	}

	/** Fills the command block at cmd(A5). */
	private static void command(Mini68kAssembler a,int kind,int param1,int param2){
		a.w(0x41ed,0x10000-CMD);                                    // LEA cmd(A5),A0
		a.w(0x30bc,kind);                                           // MOVE.W #kind,(A0)
		a.w(0x317c,param1&0xffff,0x0002);                           // MOVE.W #param1,2(A0)
		a.w(0x217c);a.l(param2);a.w(0x0004);                        // MOVE.L #param2,4(A0)
	}

	/** A format 1 'snd ' for the sampled synthesizer: one bufferCmd and a standard header of silence at 11025 Hz. */
	static byte[] sound(int frames){
		byte[] s=new byte[20+22+frames];
		int[] words={1,1,5,0,0,1,0x8051,0,0,20};                    // format 1, 1 modifier: sampledSynth, init 0; 1 command: bufferCmd, offset 20
		for(int i=0;i<words.length;i++){s[i*2]=(byte)(words[i]>>>8);s[i*2+1]=(byte)words[i];}
		putLong(s,24,frames);putLong(s,28,11025<<16);              // samplePtr 0, length, sampleRate
		s[40]=0;s[41]=60;                                           // encode 0 (standard), baseFrequency
		java.util.Arrays.fill(s,42,s.length,(byte)0x80);
		return s;
	}
	private static void putLong(byte[] b,int at,int v){b[at]=(byte)(v>>>24);b[at+1]=(byte)(v>>>16);b[at+2]=(byte)(v>>>8);b[at+3]=(byte)v;}

	public static void main(String[] args) throws Exception {
		AudioFormat format=new AudioFormat(22050,16,1,true,true);
		if(!AudioSystem.isLineSupported(new DataLine.Info(SourceDataLine.class,format))){
			TestSkip.whole("no audio output");System.exit(0);}

		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"SndPlayQueueTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("snd "),128,null,0,sound(11025/2)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("snd "),129,null,0,sound(11025/10)));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(60000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		if((short)m.readWord(a5-ERR)!=0)throw new AssertionError("a Sound Manager call returned "+(short)m.readWord(a5-ERR));
		if(m.readWord(a5-FLAG)!=3)throw new AssertionError("callbacks seen: "+m.readWord(a5-FLAG)+" (expected both, 3)");
		int start=m.readLong(a5-START),first=m.readLong(a5-T1)-start,second=m.readLong(a5-T2)-start;
		if(first<24)throw new AssertionError("the first callback came after "+first+" ticks: the 0.5 s sound was cut short or reported early");
		if(second<first+3)throw new AssertionError("the second callback came after "+second+" ticks (first "+first+"): the 0.1 s sound played on top of the first instead of after it");
		System.out.println("68K SndPlay queue test passed (callbacks after "+first+" and "+second+" ticks).");
		System.exit(0);
	}
}
