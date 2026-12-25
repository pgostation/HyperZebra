import java.io.File;

/**
 * A program that makes sound by writing the compact Mac's sound buffer itself (SoundBase $266, VIA1 port B bit 7 = sound
 * off, port A bits 0-2 = volume), as MacinTalk 1 does, is paced to the playback: it turns the sound on and writes one
 * second of samples (60 buffers of 370 words, no trap in between) as fast as it can, then ten seconds' worth of silence,
 * then ten seconds' worth of samples with the sound turned off again. Only the first part may take real time; silence and
 * samples nobody hears run at full speed (games write the buffer every loop). Also checks TimeDBRA ($D00), which counted
 * delay loops read, and that SoundBase points at the playing buffer. The signal is a faint 11 kHz square (one step of 256)
 * at the lowest volume, so the test makes no noise to speak of. Timing is checked only when the host has an audio output.
 * Run with a display.
 */
public class App68kSoundBufferTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                        // PEA -4(A5); _InitGraf
		a.w(0x3b78,0x0d00,0xfefe);                        // MOVE.W TimeDBRA,-$102(A5)
		a.w(0x2b78,0x0266,0xfee4);                        // MOVE.L SoundBase,-$11C(A5)
		a.w(0x2278,0x01d4,0x0891,0x0007);                 // MOVEA.L VBase,A1; BCLR #7,(A1): sound on
		a.w(0x137c,0x0048,0x1e00);                        // MOVE.B #$48,$1E00(A1): port A, volume 0
		a.w(0x42a7,0xa975,0x2b5f,0xfefa);                 // CLR.L -(SP); _TickCount; MOVE.L (SP)+,-$106(A5)
		a.w(0x1e3c,0x0080,0x7c01,0x383c,59);a.branch(0x61,"frames");   // D7 = $80, D6 = 1: 60 buffers of $80/$81
		a.w(0x42a7,0xa975,0x2b5f,0xfef6);                 // ticks -> -$10A(A5)
		a.w(0x1e3c,0x0080,0x7c00,0x383c,599);a.branch(0x61,"frames");  // D6 = 0: 600 buffers of silence
		a.w(0x42a7,0xa975,0x2b5f,0xfef2);                 // ticks -> -$10E(A5)
		a.w(0x2278,0x01d4,0x08d1,0x0007);                 // BSET #7,(A1): sound off
		a.w(0x7c01,0x383c,599);a.branch(0x61,"frames");   // 600 buffers of $80/$81 nobody hears
		a.w(0x42a7,0xa975,0x2b5f,0xfeea);                 // ticks -> -$116(A5)
		a.w(0x3b7c,0x1234,0xfede);                        // MOVE.W #$1234,-$122(A5)
		a.w(0xa9f4);                                      // ExitToShell
		a.label("frames");                                // D4+1 buffers: D7 ^= D6 into each word's high byte
		a.w(0x2678,0x0266,0x363c,369);                    // MOVEA.L SoundBase,A3; MOVE.W #369,D3
		a.label("word");
		a.w(0x1687,0x548b,0xbd07);a.dbra(3,"word");       // MOVE.B D7,(A3); ADDQ.L #2,A3; EOR.B D6,D7
		a.dbra(4,"frames");
		a.w(0x4e75);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"SoundBufferTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(40000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-0x122)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		int timeDbra=m.readWord(a5-0x102);
		if(timeDbra<1000)throw new AssertionError("TimeDBRA is "+timeDbra+": a counted 1 ms delay loop runs through at once");
		int soundBase=m.readLong(a5-0x11c);
		if(soundBase==0||(soundBase&1)!=0)throw new AssertionError("SoundBase is $"+Integer.toHexString(soundBase));
		int ascBase=m.readLong(0xcc0);
		if(ascBase==0||(ascBase&1)!=0)throw new AssertionError("ASCBase ($CC0) is $"+Integer.toHexString(ascBase)+": a program that fills the Apple Sound Chip's FIFOs wrote 2 KB of low memory (trap table, vectors)"); // 3D Demo
		int t0=m.readLong(a5-0x106),t1=m.readLong(a5-0x10a),t2=m.readLong(a5-0x10e),t3=m.readLong(a5-0x116);
		int sound=t1-t0,silence=t2-t1,off=t3-t2;
		System.out.println("ticks: one second of samples "+sound+", ten seconds of silence "+silence+", ten seconds with the sound off "+off);
		if(silence>100)throw new AssertionError("ten seconds' worth of silence took "+silence+" ticks: silence must not be paced (beyond the half second that ends the stream)");
		if(off>30)throw new AssertionError("samples written with the sound off took "+off+" ticks");
		if(SoundMixer68k.get().failed())TestSkip.part("no audio output on this host: the pacing of audible samples is not checked");
		else if(sound<40)throw new AssertionError("one second of samples took "+sound+" ticks: the writer was not paced to the playback");
		System.out.println("68K sound buffer test passed.");
		System.exit(0);
	}
}
