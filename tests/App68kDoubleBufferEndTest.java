import java.io.File;

/**
 * SndPlayDoubleBuffer ends at the buffer flagged dbLastBuffer, which Sound.h defines as 4 (dbBufferReady is 1): the doubleback
 * procedure refills two buffers, then hands back an empty one flagged dbBufferReady | dbLastBuffer, and the program waits
 * with SndChannelStatus until the channel is no longer busy - as SoundApp's MOD player does before SndDisposeChannel. The flag
 * was taken as 2, the stream ran on with empty buffers and SoundApp hung at the end of every module. Run with a display
 * (without a sound output the stream ends at once and the test only checks that the program gets through).
 */
public class App68kDoubleBufferEndTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                        // PEA -4(A5); _InitGraf
		a.w(0x4267,0x42ad,0xfff0,0x486d,0xfff0);          // CLR.W -(SP); CLR.L -$10(A5); PEA -$10(A5): SndNewChannel(&chan,
		a.w(0x3f3c,0x0005,0x2f3c,0x0000,0x0080,0x42a7);   //   sampledSynth, initMono, NIL)
		a.w(0xa807,0x3b5f,0xffee);                        // _SndNewChannel; MOVE.W (SP)+,-$12(A5)
		a.w(0x41ed,0xff00);                               // LEA -$100(A5),A0: SndDoubleBufferHeader
		a.w(0x30bc,0x0001,0x317c,0x0008,0x0002,0x4268,0x0004,0x4268,0x0006); // 1 channel, 8-bit, no compression
		a.w(0x217c,0x56ee,0x8ba3,0x0008);                 // 22254.5 Hz
		a.w(0x43ed,0xfe40,0x2149,0x000c);                 // dbhBufferPtr[0] = -$1C0(A5)
		a.w(0x43ed,0xfe90,0x2149,0x0010);                 // dbhBufferPtr[1] = -$170(A5)
		a.leaPc("doubleBack",1);a.w(0x2149,0x0014);       // dbhDoubleBack
		for(int buffer:new int[]{0xfe40,0xfe90})          // both buffers: 64 frames, dbBufferReady
			a.w(0x43ed,buffer,0x22bc,0x0000,0x0040,0x237c,0x0000,0x0001,0x0004);
		a.w(0x426d,0xffec);                               // CLR.W -$14(A5): doubleback calls
		a.w(0x4267,0x2f2d,0xfff0,0x486d,0xff00);          // CLR.W -(SP); MOVE.L chan,-(SP); PEA header
		a.w(0x203c,0x0020,0x0008,0xa800,0x3b5f,0xffea);   // SndPlayDoubleBuffer; MOVE.W (SP)+,-$16(A5)
		a.w(0x3e3c,0x012c);                               // MOVE.W #300,D7: at most 300 ticks
		a.label("wait");
		a.w(0x207c,0x0000,0x0001,0xa03b);                 // MOVEA.L #1,A0; _Delay
		a.w(0x4267,0x2f2d,0xfff0,0x3f3c,0x0018,0x486d,0xffa0); // CLR.W -(SP); MOVE.L chan,-(SP); MOVE.W #24,-(SP); PEA status
		a.w(0x203c,0x0010,0x0008,0xa800,0x544f);          // SndChannelStatus; ADDQ.W #2,SP
		a.w(0x4a2d,0xffac);                               // TST.B scChannelBusy (-$54(A5))
		a.branch(0x67,"done");
		a.w(0x5347);                                      // SUBQ.W #1,D7
		a.branch(0x66,"wait");
		a.w(0x3b7c,0x0bad,0xffb0);                        // MOVE.W #$0BAD,-$50(A5): still busy
		a.branch(0x60,"dispose");
		a.label("done");
		a.w(0x3b7c,0x1234,0xffb0);                        // MOVE.W #$1234,-$50(A5)
		a.label("dispose");
		a.w(0x4267,0x2f2d,0xfff0,0x3f3c,0x0100,0xa801,0x544f); // SndDisposeChannel(chan, TRUE)
		a.w(0xa9f4);                                      // ExitToShell
		a.label("doubleBack");                            // PROCEDURE doubleBack(chan, exhaustedBuffer)
		a.w(0x206f,0x0004,0x526d,0xffec,0x0c6d,0x0003,0xffec); // MOVEA.L 4(SP),A0; ADDQ.W #1,calls; CMPI.W #3,calls
		a.branch(0x6d,"more");
		a.w(0x4290,0x217c,0x0000,0x0005,0x0004);          // CLR.L numFrames(A0); flags = dbBufferReady | dbLastBuffer
		a.branch(0x60,"back");
		a.label("more");
		a.w(0x20bc,0x0000,0x0040,0x217c,0x0000,0x0001,0x0004); // 64 frames, dbBufferReady
		a.label("back");
		a.w(0x225f,0x504f,0x4ed1);                        // MOVEA.L (SP)+,A1; ADDQ.W #8,SP; JMP (A1)
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"DoubleBufferEndTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(20000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		System.out.println("SndNewChannel "+(short)m.readWord(a5-0x12)+", SndPlayDoubleBuffer "+(short)m.readWord(a5-0x16)+", doubleback calls "+m.readWord(a5-0x14)+", marker $"+Integer.toHexString(m.readWord(a5-0x50)));
		if(m.readWord(a5-0x12)!=0||m.readWord(a5-0x16)!=0)throw new AssertionError("the channel or the double buffer did not start");
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("the channel stayed busy after the buffer flagged dbLastBuffer (4)");
		System.out.println("68K double buffer end test passed.");
		System.exit(0);
	}
}
