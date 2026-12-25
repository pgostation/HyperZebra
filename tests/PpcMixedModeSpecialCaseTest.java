/**
 * Mixed Mode's special case for GetNextEvent filters (kSpecialCaseGNEFilterProc, procInfo $BF), both ways: PowerPC code
 * passing an event on to a 68K jGNEFilter (A1 = the event, the Boolean result as the word at 4(SP)), and a 68K caller of a
 * PowerPC filter through its routine descriptor ((EventRecord *, Boolean *) in r3/r4). The fat INITs Aaron 1.3.1 and
 * Cinema 1.0 install such a filter: every program's WaitNextEvent stopped with "special case 11 is not supported".
 * Also InterfaceLib's SndDispVersion, which no 3.x header declares (BigEye called it at start-up and jumped to address 0).
 */
public final class PpcMixedModeSpecialCaseTest {
	private PpcMixedModeSpecialCaseTest(){}
	static final int GNE_FILTER_PROC_INFO=0xbf;

	static void words(PpcCarbonHarness h,int at,int... w) throws Exception {for(int i=0;i<w.length;i++)h.memory.writeWord(at+2*i,w[i]);}
	static void longs(PpcCarbonHarness h,int at,int... l) throws Exception {for(int i=0;i<l.length;i++)h.memory.writeLong(at+4*i,l[i]);}

	static void gneFilter(PpcCarbonHarness h) throws Exception {
		int event=h.alloc(16),result=h.alloc(4),seen=h.alloc(4);
		// a 68K filter: MOVE.L A1,seen; MOVE.B #1,4(SP); RTS
		int filter68=h.alloc(16);
		words(h,filter68,0x23c9,seen>>>16,seen&0xffff,0x1f7c,0x0001,0x0004,0x4e75);
		h.rt.callUniversal(filter68,GNE_FILTER_PROC_INFO,new int[]{event,result});
		h.eq("the 68K filter's A1",event,h.readLong(seen));
		h.eq("its result word as the Boolean",1,h.readByte(result));

		// a PowerPC filter: li r0,1; stb r0,0(r4); lis r5,seen2@h; ori r5,r5,seen2@l; stw r3,0(r5); blr
		int seen2=h.alloc(4),code=h.alloc(32),tvector=h.alloc(8);
		longs(h,code,0x38000001,0x98040000,0x3ca00000|(seen2>>>16),0x60a50000|(seen2&0xffff),0x90650000,0x4e800020);
		longs(h,tvector,code,0);
		int rd=h.rt.newRoutineDescriptor(tvector,GNE_FILTER_PROC_INFO,1);
		// its 68K caller: LEA event,A1; CLR.W -(SP); MOVEA.L #rd,A0; JSR (A0); MOVE.W (SP)+,D0; MOVE.W D0,out; RTS
		int out=h.alloc(4),caller=h.alloc(40);
		words(h,caller,0x43f9,event>>>16,event&0xffff,0x4267,0x207c,rd>>>16,rd&0xffff,0x4e90,0x301f,0x33c0,out>>>16,out&0xffff,0x4e75);
		h.rt.callUniversal(caller,0,new int[0]);
		h.eq("the PowerPC filter's r3 (the event)",event,h.readLong(seen2));
		h.eq("the result word it set through r4",0x0100,h.readWord(out));
	}

	static void sndDispVersion(PpcCarbonHarness h) throws Exception {
		int tvector=h.rt.nativeSymbol("InterfaceLib","SndDispVersion",Pef.CLASS_TVECTOR,false);
		h.check("SndDispVersion is exported",tvector!=0);
		h.eq("SndDispVersion(4)",0x03648000,h.rt.cpu.call(tvector,new int[]{4},null));
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("GNEFilter",PpcMixedModeSpecialCaseTest::gneFilter);
		PpcCarbonHarness.run("SndDispVersion",PpcMixedModeSpecialCaseTest::sndDispVersion);
		System.exit(0);
	}
}
