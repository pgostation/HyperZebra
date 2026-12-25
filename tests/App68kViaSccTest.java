import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.sound.midi.MidiMessage;
import javax.sound.midi.Receiver;

/**
 * The VIAs and the SCC a program drives itself (MacIo68k), as 1989 MIDI sequencers do (Opcode Vision 1.02): the program
 * puts a timer handler in Via2DT (VIA2 Timer 2, VBase + $2000 as on a Mac II) and a transmit handler in Lvl2DT (SCC
 * channel A = the modem port), starts the timer, primes the SCC with the first MIDI byte and lets its transmit interrupt
 * send the rest. It waits with its interrupt mask at 7 and opens it for a few instructions only, as Vision's player loop
 * does: the interrupts must come in when the mask is lowered, not only at the scheduler's polls (which nearly always land
 * in the masked part). The timer handler must run repeatedly and the bytes must reach the host's Modem Port as MIDI
 * messages (running status and a real-time byte included), and MIDI arriving at the host's Modem Port input must reach the
 * program's receive handler byte by byte. Run with a display.
 */
public class App68kViaSccTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                        // PEA -4(A5); _InitGraf
		// MacBench polls the unprogrammed VIA1 T1 low byte for negative/positive/negative
		// transitions while calibrating its clock. This must finish before any timer writes.
		a.w(0x2278,0x01d4);                               // MOVEA.L VBase,A1
		a.label("t1negative");a.w(0x4a29,0x0800);a.branch(0x6a,"t1negative");
		a.label("t1positive");a.w(0x4a29,0x0800);a.branch(0x6b,"t1positive");
		a.label("t1negativeAgain");a.w(0x4a29,0x0800);a.branch(0x6a,"t1negativeAgain");
		a.leaPc("via",0);a.w(0x21c8,0x0d84);              // MOVE.L A0,$D84.W: Via2DT[5], VIA2 Timer 2
		a.leaPc("scctx",0);a.w(0x21c8,0x01c2);            // MOVE.L A0,$1C2.W: Lvl2DT[4], channel A transmit buffer empty
		a.leaPc("sccrx",0);a.w(0x21c8,0x01ca);            // MOVE.L A0,$1CA.W: Lvl2DT[6], channel A receive character available
		a.w(0x2278,0x01d4,0xd3fc);a.l(0x2000);            // MOVEA.L VBase,A1; ADDA.L #$2000,A1 (VIA2)
		a.w(0x137c,0x000f,0x1000,0x137c,0x0003,0x1200);   // T2 = $030F (783 ticks, 1 ms): low latch, then high starts it
		a.w(0x137c,0x00a0,0x1c00);                        // IER: set T2
		a.w(0x2278,0x01dc);                               // MOVEA.L SCCWr,A1
		a.w(0x137c,0x0009,0x0002,0x137c,0x000a,0x0002);   // WR9 = MIE | NV
		a.w(0x137c,0x0001,0x0002,0x137c,0x0012,0x0002);   // WR1 = Tx interrupt enable, Rx interrupt on all characters
		a.leaPc("msg",0);a.w(0x1358,0x0006,0x2b48,0xfef0); // MOVE.B (A0)+,6(A1): first byte out; MOVE.L A0,-$110(A5)
		a.w(0x363c,0x4e20);                               // MOVE.W #20000,D3: up to about 2 s
		a.label("loop");
		a.w(0x007c,0x0700,0x383c,0x0bb8);                 // ORI.W #$700,SR; MOVE.W #3000,D4
		a.label("spin");a.dbra(4,"spin");                 // masked: the polls land here
		a.w(0x027c,0xf8ff,0x4e71);                        // ANDI.W #$F8FF,SR; NOP: the only open window
		a.w(0x0c6d,0x0032,0xfefe);a.branch(0x6d,"cont");  // fewer than 50 timer interrupts yet
		a.w(0x4a6d,0xfefc);a.branch(0x67,"cont");         // the SCC handler has not sent everything yet
		a.w(0x0c6d,0x0003,0xfefa);a.branch(0x6c,"done");  // three bytes received: done
		a.label("cont");a.dbra(3,"loop");
		a.label("done");
		a.w(0x2278,0x01d4,0x137c,0x0020,0x3c00);          // IER of VIA2: clear T2
		a.w(0x3b7c,0x1234,0xfede);                        // MOVE.W #$1234,-$122(A5)
		a.w(0xa9f4);                                      // ExitToShell
		a.label("via");                                   // A1 = VIA2: reading T2 low clears the flag; reload; count
		a.w(0x4a29,0x1000,0x137c,0x000f,0x1000,0x137c,0x0003,0x1200,0x526d,0xfefe,0x4e75);
		a.label("scctx");                                 // next byte, or reset the Tx interrupt and flag the end
		a.w(0x2278,0x01dc,0x206d,0xfef0,0x1018);a.branch(0x67,"sccend");
		a.w(0x1340,0x0006,0x2b48,0xfef0,0x4e75);
		a.label("sccend");a.w(0x137c,0x0028,0x0002,0x3b7c,0x0001,0xfefc,0x4e75);
		a.label("sccrx");                                 // read the byte (clears the interrupt) into -$130(A5)[count]
		a.w(0x2078,0x01d8,0x1028,0x0006,0x322d,0xfefa,0x41ed,0xfed0,0x1180,0x1000,0x526d,0xfefa,0x4e75);
		a.label("msg");a.w(0x903c,0x643e,0x10f8,0x803c,0x4000); // note on, running-status note on, clock, note off, end
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		// MacBench's 68K timing glue reads the Power Mac time base into A0:D0 with FE09.
		M68kMemory clockMemory=new M68kMemory();M68kCpu clockCpu=new M68kCpu(clockMemory,0x1000);
		clockMemory.writeWord(0x1000,0xfe09);clockCpu.pc=0x1000;clockCpu.sr=0x2015;clockCpu.a[7]=0x8000;clockCpu.d[1]=0x12345678;
		clockCpu.step();long before=((long)clockCpu.a[0]<<32)|(clockCpu.d[0]&0xffffffffL);
		long hostBefore=System.nanoTime();Thread.sleep(10);clockCpu.pc=0x1000;clockCpu.step();long hostAfter=System.nanoTime();
		long after=((long)clockCpu.a[0]<<32)|(clockCpu.d[0]&0xffffffffL);
		long expected=(hostAfter-hostBefore)/1000*(PpcCpu.TIME_BASE_HZ/1_000_000);
		if(after<=before||Math.abs((after-before)-expected)>PpcCpu.TIME_BASE_HZ/100)
			throw new AssertionError("FE09 did not advance at the PowerPC time-base rate");
		if(clockCpu.sr!=0x2015||clockCpu.a[7]!=0x8000||clockCpu.d[1]!=0x12345678||clockCpu.pc!=0x1002)
			throw new AssertionError("FE09 changed unrelated registers or consumed extra words");
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"ViaSccTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		final List<byte[]> sent=new ArrayList<byte[]>();
		MidiHost68k.testReceiver=new Receiver(){@Override public void send(MidiMessage m,long t){synchronized(sent){sent.add(m.getMessage());}}@Override public void close(){}};
		MacApp68k process=MacApp68k.launch(file,null);
		// once the program has enabled its receive interrupt, MIDI arrives at the host's Modem Port input
		long deadline=System.currentTimeMillis()+15000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.memory==null||process.a5==0||process.memory.readLong(process.a5-0x110)==0))Thread.sleep(20);
		Thread.sleep(100);
		MidiHost68k.inject(MidiHost68k.MODEM,new byte[]{(byte)0x91,0x40,0x50});
		process.thread.join(20000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-0x122)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		int ticks=m.readWord(a5-0x102),sccDone=m.readWord(a5-0x104);
		if(ticks<50)throw new AssertionError("the VIA2 timer handler ran "+ticks+" time(s)");
		if(sccDone!=1)throw new AssertionError("the SCC transmit handler did not reach the end of the message");
		int received=m.readWord(a5-0x106);
		if(received!=3||m.readByte(a5-0x130)!=0x91||m.readByte(a5-0x12f)!=0x40||m.readByte(a5-0x12e)!=0x50)
			throw new AssertionError(String.format("the SCC receive handler got %d byte(s): %02X %02X %02X",received,m.readByte(a5-0x130),m.readByte(a5-0x12f),m.readByte(a5-0x12e)));
		String[] want={"90 3C 64","90 3E 10","F8","80 3C 40"};
		synchronized(sent){
			List<String> got=new ArrayList<String>();for(byte[] b:sent)if((b[0]&0xf0)!=0xb0)got.add(MidiHost68k.hex(b)); // all-notes-off at quit aside
			if(!got.equals(java.util.Arrays.asList(want)))throw new AssertionError("the host output got "+got);
		}
		System.out.println("68K VIA/SCC test passed ("+ticks+" timer interrupts).");
		System.exit(0);
	}
}
