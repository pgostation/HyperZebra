import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.sound.midi.MidiMessage;
import javax.sound.midi.Receiver;

/**
 * The native MIDI Manager (group 4 of _SoundDispatch, MidiManager68k): a program signs in, adds an output, an input and a
 * time port, starts the clock with a periodic wake-up, writes a note-on packet, and waits for its read hook to see MIDI
 * arriving from the host. The note must reach the host output (the Modem Port, wired to the program's port on the first
 * write, as PatchBay would), the wake-up must be called repeatedly, and a message injected at the host's Modem Port input
 * must reach the read hook as a packet (the port wired from the driver's 'Ain ' port on arrival). Run with a display.
 */
public class App68kMidiManagerTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                        // PEA -4(A5); _InitGraf
		a.w(0x598f,0x7004,0xa800,0x2b5f,0xff00);          // SUBQ.L #4,SP; MOVEQ #4,D0 (MIDIVersion); _SoundDispatch; MOVE.L (SP)+,-$100(A5)
		a.w(0x4267,0x2f3c,0x5465,0x7374,0x42a7,0x42a7);a.peaPc("name"); // CLR.W -(SP); 'Test'; refCon 0; icon nil; PEA name
		a.w(0x203c);a.l(0x00040004);a.w(0xa800,0x3b5f,0xfefc); // MIDISignIn -> -$104(A5)
		// output port 'Out ': MIDIPortParams built at -$1C0(A5)
		a.w(0x41ed,0xfe40);                               // LEA -$1C0(A5),A0
		a.w(0x20bc,0x4f75,0x7420);                        // portID 'Out '
		a.w(0x317c,0x0002,0x0004,0x4268,0x0006,0x42a8,0x0008,0x42a8,0x000c,0x42a8,0x0010); // type 2, timeBase 0, offset 0, readHook 0, refCon 0
		a.w(0x4268,0x0014,0x42a8,0x0016,0x4268,0x001a);   // initClock: sync 0, curTime 0, format 0
		a.w(0x217c,0x034f,0x7574,0x001c);                 // name "\pOut"
		a.w(0x4267,0x2f3c,0x5465,0x7374,0x4267,0x486d,0xfefa,0x486d,0xfe40); // CLR.W; 'Test'; bufSize 0; PEA -$106(A5) (refnum); PEA params
		a.w(0x203c);a.l(0x001c0004);a.w(0xa800,0x321f);   // MIDIAddPort; pop the result
		// input port 'In  ' with the read hook, offsetTime = midiGetEverything
		a.w(0x41ed,0xfe40,0x20bc,0x496e,0x2020,0x317c,0x0001,0x0004,0x217c,0x7fff,0xffff,0x0008);
		a.leaPc("hook",1);a.w(0x2149,0x000c);             // LEA hook(PC),A1; MOVE.L A1,12(A0)
		a.w(0x217c,0x0249,0x6e20,0x001c);                 // name "\pIn"
		a.w(0x4267,0x2f3c,0x5465,0x7374,0x3f3c,0x0100,0x486d,0xfef8,0x486d,0xfe40); // bufSize 256; PEA -$108(A5)
		a.w(0x203c);a.l(0x001c0004);a.w(0xa800,0x321f);
		// time port 'Time'
		a.w(0x41ed,0xfe40,0x20bc,0x5469,0x6d65,0x317c,0x0000,0x0004,0x42a8,0x0008,0x42a8,0x000c);
		a.w(0x217c,0x0454,0x696d,0x001c,0x117c,0x0065,0x0020); // name "\pTime"
		a.w(0x4267,0x2f3c,0x5465,0x7374,0x4267,0x486d,0xfef6,0x486d,0xfe40); // PEA -$10A(A5)
		a.w(0x203c);a.l(0x001c0004);a.w(0xa800,0x321f);
		a.w(0x3f2d,0xfef6,0x203c);a.l(0x00600004);a.w(0xa800); // MIDIStartTime(time)
		a.w(0x3f2d,0xfef6,0x42a7,0x4878,0x0005);a.leaPc("wake",0);a.w(0x2f08); // refnum, time 0, period 5, proc
		a.w(0x203c);a.l(0x00480004);a.w(0xa800);          // MIDIWakeUp
		// the packet: flags $80 (stamp with the current time), len 9 = header + 3, note on
		a.w(0x1b7c,0x0080,0xfe80,0x1b7c,0x0009,0xfe81,0x42ad,0xfe82,0x1b7c,0x0090,0xfe86,0x1b7c,0x003c,0xfe87,0x1b7c,0x0064,0xfe88);
		a.w(0x4267,0x3f2d,0xfefa,0x486d,0xfe80,0x203c);a.l(0x006c0004);a.w(0xa800,0x3b5f,0xfee0); // MIDIWritePacket(out, packet) -> -$120(A5)
		a.w(0x363c,0x0258);                               // MOVE.W #600,D3: up to 10 s
		a.label("loop");
		a.w(0x307c,0x0001,0xa03b);                        // Delay 1 tick (the timers and the MIDI Manager run meanwhile)
		a.w(0x0c6d,0x0003,0xfef4);a.branch(0x6d,"cont");  // fewer than 3 wake-ups yet: keep waiting
		a.w(0x4a6d,0xfef2);a.branch(0x66,"done");         // the read hook ran: done
		a.label("cont");a.dbra(3,"loop");
		a.label("done");
		a.w(0x3b7c,0x1234,0xfede);                        // MOVE.W #$1234,-$122(A5)
		a.w(0x2f3c,0x5465,0x7374,0x203c);a.l(0x00080004);a.w(0xa800); // MIDISignOut('Test')
		a.w(0xa9f4);                                      // ExitToShell
		a.label("hook");                                  // pascal short hook(packet, refCon): copies 16 bytes of the packet to -$140(A5), counts, answers midiMorePacket
		a.w(0x206f,0x0008,0x43ed,0xfec0,0x700f);
		a.label("copy");a.w(0x12d8);a.dbra(0,"copy");
		a.w(0x526d,0xfef2,0x3f7c,0x0001,0x000c,0x205f,0x508f,0x4ed0);
		a.label("wake");                                  // pascal void wake(curTime, refCon): counts
		a.w(0x526d,0xfef4,0x205f,0x508f,0x4ed0);
		a.label("name");a.pstr("MIDI Test");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"MidiManagerTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		final List<byte[]> sent=new ArrayList<byte[]>();
		MidiHost68k.testReceiver=new Receiver(){@Override public void send(MidiMessage m,long t){synchronized(sent){sent.add(m.getMessage());}}@Override public void close(){}};
		MacApp68k process=MacApp68k.launch(file,null);
		// once the input port exists, MIDI arrives at the host's Modem Port input
		long deadline=System.currentTimeMillis()+15000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.memory==null||process.a5==0||process.memory.readWord(process.a5-0x108)==0))Thread.sleep(20);
		Thread.sleep(200);
		MidiHost68k.inject(MidiHost68k.MODEM,new byte[]{(byte)0x91,0x40,0x50});
		process.thread.join(20000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-0x122)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		if(m.readLong(a5-0x100)!=MidiManager68k.VERSION)throw new AssertionError(String.format("MIDIVersion $%08X",m.readLong(a5-0x100)));
		if((short)m.readWord(a5-0x104)!=0)throw new AssertionError("MIDISignIn returned "+(short)m.readWord(a5-0x104));
		int out=m.readWord(a5-0x106),in=m.readWord(a5-0x108),time=m.readWord(a5-0x10a);
		if(out==0||in==0||time==0||out==in||in==time)throw new AssertionError("port refNums "+out+" "+in+" "+time);
		if((short)m.readWord(a5-0x120)!=0)throw new AssertionError("MIDIWritePacket returned "+(short)m.readWord(a5-0x120));
		synchronized(sent){ // the note, then the all-notes-off the manager sends when the program quits
			List<byte[]> notes=new ArrayList<byte[]>();for(byte[] b:sent)if((b[0]&0xf0)!=0xb0)notes.add(b);
			if(notes.size()!=1||notes.get(0).length!=3||(notes.get(0)[0]&0xff)!=0x90||notes.get(0)[1]!=0x3c||notes.get(0)[2]!=0x64)throw new AssertionError("the host output got "+notes.size()+" message(s)"+(notes.isEmpty()?"":": "+MidiHost68k.hex(notes.get(0))));
		}
		int wakes=m.readWord(a5-0x10c),hooks=m.readWord(a5-0x10e);
		if(wakes<3)throw new AssertionError("the wake-up ran "+wakes+" time(s)");
		if(hooks!=1)throw new AssertionError("the read hook ran "+hooks+" time(s)");
		if(m.readByte(a5-0x140)!=0||m.readByte(a5-0x13f)!=9||m.readByte(a5-0x13a)!=0x91||m.readByte(a5-0x139)!=0x40||m.readByte(a5-0x138)!=0x50)
			throw new AssertionError(String.format("the read hook saw flags $%02X len %d data %02X %02X %02X",m.readByte(a5-0x140),m.readByte(a5-0x13f),m.readByte(a5-0x13a),m.readByte(a5-0x139),m.readByte(a5-0x138)));
		System.out.println("68K MIDI Manager test passed ("+wakes+" wake-ups).");
		System.exit(0);
	}
}
