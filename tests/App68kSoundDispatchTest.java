import java.io.File;

/**
 * _SoundDispatch groups installed by extensions (Sound Manager 3.0's group 0 selector 4, which the Speech Manager's INIT
 * uses to hand over its group $C): the program installs its own dispatcher for group $C, calls a group $C selector and
 * checks that the dispatcher ran with the selector word in D0.W, the argument and the result space on the stack, and that
 * the installer popped its own arguments (it used to leave them, and the INIT returned into garbage). Also the MACE group
 * ($10): Exp1to3 and Comp3to1 take seven longs that the dispatcher pops (HyperCard's Audio palette froze on Save with
 * 3:1 compression when they stayed on the stack), Exp1to3 expands through MaceDecoder, and Comp3to1 into the samples
 * of a compressed 'snd ' Handle (the palette's APCompressSound) stores the sound uncompressed instead. Run with a display.
 */
public class App68kSoundDispatchTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                        // PEA -4(A5); _InitGraf
		a.w(0x4267,0x3f3c,0x000c);a.peaPc("dispatcher");  // CLR.W -(SP); MOVE.W #$C,-(SP); PEA dispatcher: InstallDispatch(group $C, routine)
		a.w(0x203c);a.l(0x00040000);a.w(0xa800);          // MOVE.L #$00040000,D0; _SoundDispatch
		a.w(0x3b5f,0xffb0);                               // MOVE.W (SP)+,-$50(A5): its result
		a.w(0x2b4f,0xffb2);                               // MOVE.L SP,-$4E(A5): the stack is back where it was
		a.w(0x4267,0x2f3c);a.l(0x12345678);               // CLR.W -(SP); MOVE.L #$12345678,-(SP): a group $C call with one long argument
		a.w(0x203c);a.l(0x0220000c);a.w(0xa800);          // MOVE.L #$0220000C,D0; _SoundDispatch (SpeakString's selector)
		a.w(0x3b5f,0xffb6);                               // MOVE.W (SP)+,-$4A(A5): the dispatcher's result
		a.w(0x2b4f,0xffb8);                               // MOVE.L SP,-$48(A5)
		a.w(0x2b4f,0xffd8);                               // MOVE.L SP,-$28(A5): before the MACE calls
		for(int selector:new int[]{0x00080010,0x00040010}){ // Exp1to3 then Comp3to1(inBuffer, outBuffer, cnt, inState, outState, numChannels, whichChannel)
			a.peaPc("packets");a.w(0x486d,0xfe40);        // PEA packets; PEA -$1C0(A5)
			a.w(0x2f3c);a.l(2);a.w(0x486d,0xfe80,0x486d,0xfe80); // MOVE.L #2,-(SP); PEA -$180(A5) twice
			a.w(0x2f3c);a.l(1);a.w(0x2f3c);a.l(1);        // numChannels 1, whichChannel 1
			a.w(0x203c);a.l(selector);a.w(0xa800);        // MOVE.L #selector,D0; _SoundDispatch
			a.w(0x2b4f,selector==0x00080010?0xffd0:0xffd4);} // MOVE.L SP,-$30(A5) / -$2C(A5)
		a.w(0x203c);a.l(86);a.w(0xa122,0x2b48,0xffe0);    // MOVE.L #86,D0; _NewHandle; MOVE.L A0,-$20(A5): a 'snd ' with a MACE 3:1 header, as APCompressSound builds it
		a.w(0x2250,0x32bc,0x0001,0x337c,0x0001,0x0002,0x337c,0x0005,0x0004); // MOVEA.L (A0),A1; format 1, 1 synth, sampledSynth
		a.w(0x237c);a.l(0x3a0);a.w(0x0006);               // init $3A0 (initMACE3 + initMono)
		a.w(0x337c,0x0001,0x000a,0x337c,0x8051,0x000c);   // one bufferCmd
		a.w(0x237c);a.l(0x14);a.w(0x0010);                // param2 = header offset 20
		a.w(0x237c);a.l(1);a.w(0x0018);                   // numChannels 1
		a.w(0x237c);a.l(0x56ee8ba3);a.w(0x001c);          // sampleRate
		a.w(0x137c,0x00fe,0x0028,0x137c,0x003c,0x0029,0x337c,0x0003,0x004c); // encode $FE, base note 60, compressionID 3
		a.peaPc("samples");a.w(0x4869,0x0054);            // PEA samples; PEA $54(A1): the header's samples
		a.w(0x2f3c);a.l(6);a.w(0x486d,0xfe80,0x486d,0xfe80,0x2f3c);a.l(1);a.w(0x2f3c);a.l(1);
		a.w(0x203c);a.l(0x00040010);a.w(0xa800);          // Comp3to1
		a.w(0x2b4f,0xffdc);                               // MOVE.L SP,-$24(A5)
		a.w(0x3b7c,0x1234,0xffa0);                        // MOVE.W #$1234,-$60(A5): done
		a.w(0xa9f4);                                      // ExitToShell
		a.label("dispatcher");                            // entered like the Sound Manager enters a group's routine: D0.W = selector, stack = return address, arguments, result space
		a.w(0x3b40,0xffbc);                               // MOVE.W D0,-$44(A5)
		a.w(0x205f);                                      // MOVEA.L (SP)+,A0: return address
		a.w(0x2b5f,0xffbe);                               // MOVE.L (SP)+,-$42(A5): the argument
		a.w(0x3ebc,0x0042);                               // MOVE.W #$42,(SP): the result
		a.w(0x4ed0);                                      // JMP (A0)
		a.label("packets");a.w(0x1b73,0xe4c2);            // two MACE 3:1 packets
		a.label("samples");a.w(0x8090,0xa0b0,0x7060);     // six 8-bit samples
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"SoundDispatchTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(60000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5-0x60)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		if((short)m.readWord(a5-0x50)!=0)throw new AssertionError("InstallDispatch returned "+(short)m.readWord(a5-0x50));
		if(m.readLong(a5-0x4e)!=m.readLong(a5-0x48))throw new AssertionError(String.format("stack after InstallDispatch $%X, after the call $%X",m.readLong(a5-0x4e),m.readLong(a5-0x48)));
		if(m.readWord(a5-0x44)!=0x0220)throw new AssertionError(String.format("the dispatcher saw D0.W=$%04X, not the selector $0220",m.readWord(a5-0x44)));
		if(m.readLong(a5-0x42)!=0x12345678)throw new AssertionError(String.format("the dispatcher saw the argument $%08X",m.readLong(a5-0x42)));
		if(m.readWord(a5-0x4a)!=0x42)throw new AssertionError(String.format("the caller got the result $%04X",m.readWord(a5-0x4a)));
		int before=m.readLong(a5-0x28);
		if(m.readLong(a5-0x30)!=before||m.readLong(a5-0x2c)!=before)throw new AssertionError(String.format("MACE calls left the stack at $%X / $%X, not $%X",m.readLong(a5-0x30),m.readLong(a5-0x2c),before));
		byte[] expected=MaceDecoder.decode3(new byte[]{0x1b,0x73,(byte)0xe4,(byte)0xc2},0,4,1);
		if(!java.util.Arrays.equals(m.readBytes(a5-0x1c0,12),expected))throw new AssertionError("Exp1to3 did not expand the packets");
		if(m.readLong(a5-0x24)!=before)throw new AssertionError("Comp3to1 into a 'snd ' left the stack off");
		byte[] snd=process.api.handleContents(m.readLong(a5-0x20));
		if(snd==null||snd.length!=20+22+6||(snd[40]&0xff)!=0||m.readLong(m.readLong(m.readLong(a5-0x20))+24)!=6||m.readLong(m.readLong(m.readLong(a5-0x20))+6)!=0xa0
			||!java.util.Arrays.equals(java.util.Arrays.copyOfRange(snd,42,48),new byte[]{(byte)0x80,(byte)0x90,(byte)0xa0,(byte)0xb0,0x70,0x60}))
			throw new AssertionError("the MACE 'snd ' was not stored uncompressed: "+(snd==null?null:java.util.HexFormat.of().formatHex(snd)));
		System.out.println("68K SoundDispatch installed-group and MACE test passed.");
		System.exit(0);
	}
}
