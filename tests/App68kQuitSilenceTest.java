import java.io.File;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;

/**
 * A program that quits leaves no sound behind: it starts a 5 s sound with SndPlay(chan, h, true), queues a second one
 * behind it, waits a few ticks and calls ExitToShell without SndDisposeChannel (as most programs do). The Sound
 * Manager's shut-down used to stop only double buffers and synthesizers, so the sampled music went on playing in the
 * mixer after the program's windows had gone.
 *
 * Needs an audio output (without one the mixer ends every sound at once): the test says so instead of failing.
 */
public class App68kQuitSilenceTest {
	// A5-relative globals (negative), below the QuickDraw globals InitGraf puts at -4(A5)..-$CA(A5)
	private static final int CHAN=0x13e,START=0x138,DONE=0x128,ERR=0x126,H1=0x144;

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                  // PEA -4(A5); _InitGraf
		a.w(0x4267);                                                // CLR.W -(SP): the OSErr
		a.w(0x486d,0x10000-CHAN);                                   // PEA chan(A5): VAR chan
		a.w(0x3f3c,0x0005);                                         // MOVE.W #sampledSynth,-(SP)
		a.w(0x42a7);                                                // CLR.L -(SP): init
		a.w(0x42a7);                                                // CLR.L -(SP): no userRoutine
		a.w(0xa807);                                                // _SndNewChannel
		a.w(0x3b5f,0x10000-ERR);                                    // MOVE.W (SP)+,err(A5)
		a.w(0x598f,0x2f3c);a.l(0x736e6420);a.w(0x3f3c,128,0xa9a0);  // GetResource('snd ', 128)
		a.w(0x2b5f,0x10000-H1);                                     // MOVE.L (SP)+,h(A5)
		play(a);play(a);                                            // SndPlay twice: the second waits in the channel's queue

		a.w(0x558f,0xa975,0x2b5f,0x10000-START);                    // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,start(A5)
		a.label("loop");                                            // let the sound play for 10 ticks
		a.w(0xa9b4);                                                // _SystemTask
		a.w(0x558f,0xa975,0x201f);                                  // SUBQ.L #4,SP; _TickCount; MOVE.L (SP)+,D0
		a.w(0x90ad,0x10000-START);                                  // SUB.L start(A5),D0
		a.w(0x0c80);a.l(10);                                        // CMP.L #10,D0
		a.branch(0x6d,"loop");                                      // BLT loop
		a.w(0x3b7c,0x1234,0x10000-DONE);                            // MOVE.W #$1234,done(A5)
		a.w(0xa9f4);                                                // _ExitToShell: the channel is never disposed
		return a.assemble();
	}

	/** SndPlay(chan, h(A5), true). */
	private static void play(Mini68kAssembler a){
		a.w(0x4267);                                                // CLR.W -(SP): the OSErr
		a.w(0x2f2d,0x10000-CHAN);                                   // MOVE.L chan(A5),-(SP)
		a.w(0x2f2d,0x10000-H1);                                     // MOVE.L h(A5),-(SP)
		a.w(0x3f3c,0x0100);                                         // MOVE.W #$0100,-(SP): async = true
		a.w(0xa805);                                                // _SndPlay
		a.w(0x3b5f,0x10000-ERR);                                    // MOVE.W (SP)+,err(A5)
	}

	public static void main(String[] args) throws Exception {
		AudioFormat format=new AudioFormat(22050,16,1,true,true);
		if(!AudioSystem.isLineSupported(new DataLine.Info(SourceDataLine.class,format))){
			TestSkip.whole("no audio output");System.exit(0);}

		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"QuitSilenceTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("snd "),128,null,0,App68kSndPlayQueueTest.sound(11025*5)));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(60000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		if((short)m.readWord(a5-ERR)!=0)throw new AssertionError("a Sound Manager call returned "+(short)m.readWord(a5-ERR));
		SoundMixer68k mixer=SoundMixer68k.get();
		if(mixer.failed()){TestSkip.part("the audio output could not be opened: the silence after quitting is not checked");System.exit(0);}
		long deadline=System.currentTimeMillis()+500;
		while(mixer.voiceCount()>0&&System.currentTimeMillis()<deadline)Thread.sleep(10);
		if(mixer.voiceCount()!=0)throw new AssertionError(mixer.voiceCount()+" sound(s) still playing after the program quit");
		System.out.println("68K quit silence test passed.");
		System.exit(0);
	}
}
