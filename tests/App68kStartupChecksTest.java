import java.io.File;

/**
 * The answers programs check while they start and end at when they are wrong (found with the sample programs that did not start, Dec 16,
 * 2026). Run with a display.
 * <ul>
 * <li>CurApName of a file whose name is longer than 31 bytes is the short form the file opens by (UlSp opens its own file so).</li>
 * <li>CloseResFile(0) with the System file current leaves the program's file current (Solitaire of Champions).</li>
 * <li>Gestalt gives the address of a "function" whose block now starts with a Handle, rather than run it (Pictoid's WDEF Demo); 'icmp' has the
 *     version bits CompressPicture needs (MooVer 1.3).</li>
 * <li>GetCodecInfo knows the compressors drawn here (Big Brother 1.1: 'jpeg'); MaxMem sets A0.</li>
 * <li>NewGWorld takes depth 24 for 32 (ELFDUST EFFECT 2.6.2).</li>
 * <li>JScrnSize ($810) gives the screen's size and takes its arguments (Switcher).</li>
 * <li>Open finds a driver whose DCE the program wrote into the unit table itself (ramBunctious 1.6.2).</li>
 * <li>The 24-bit heap whose headers are kept as a chain (Excel 1.0): they lead from the first block to bkLim, zcbFree counts the free
 *     ones, and a part of the last free block that the program took for itself is not given out again.</li>
 * <li>The texts that ask for a screen depth: 1 bit, and Shift-JIS ones for 256 colours.</li>
 * </ul>
 */
public class App68kStartupChecksTest {
	private static final int DONE=-0x80,CUR_AFTER=-0x7e,OWN_REF=-0x7c,REG_ERR=-0x7a,REG_BLOCK=-0x78,REG_VALUE=-0x74,ICMP=-0x70,GROW=-0x6c,CODEC_ERR=-0x68,
		GWORLD_ERR=-0x66,GWORLD=-0x64,DEPTH=-0x60,SCREEN_H=-0x5e,SCREEN_V=-0x5c,OPEN_ERR=-0x5a,OPEN_REF=-0x58,STACK=-0x54,CODEC=-0xd0,PB=-0x120,DCE=-0x124;
	static int d(int offset){return offset&0xffff;}
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                    // PEA -4(A5); _InitGraf
		a.w(0x2b4f,d(STACK));                                         // MOVE.L A7,STACK(A5)
		a.w(0x4267,0xa998,0x4267,0xa99a,0x4267,0xa994,0x3b5f,d(CUR_AFTER)); // UseResFile(0); CloseResFile(0); CurResFile
		a.w(0x4267,0x4878,0x0910,0xa997,0x3b5f,d(OWN_REF));           // OpenResFile(CurApName)
		a.w(0x7010,0xa122,0x2408,0x7010,0xa11e,0x2b48,d(REG_BLOCK),0x2082); // NewHandle(16); NewPtr(16) with the Handle as its first long
		a.w(0x203c).l(0x487a5473).w(0xa3ad,0x3b40,d(REG_ERR));        // NewGestalt('HzTs', the block)
		a.w(0x203c).l(0x487a5473).w(0xa1ad,0x2b48,d(REG_VALUE));      // Gestalt('HzTs')
		a.w(0x203c).l(0x69636d70).w(0xa1ad,0x2b48,d(ICMP));           // Gestalt('icmp')
		a.w(0x207c).l(0x12345678).w(0xa11d,0x2b48,d(GROW));           // MOVEA.L #$12345678,A0; _MaxMem
		a.w(0x4267,0x486d,d(CODEC),0x2f3c).l(0x6a706567).w(0x42a7,0x7003,0xaaa3,0x3b5f,d(CODEC_ERR)); // GetCodecInfo(CODEC, 'jpeg', anyCodec)
		a.w(0x41ed,0xffe0,0x4298,0x30fc,0x0010,0x30bc,0x0020);        // bounds (0,0,16,32) at -$20(A5)
		a.w(0x4267,0x486d,d(GWORLD),0x3f3c,0x0018,0x486d,0xffe0,0x42a7,0x42a7,0x42a7,0x203c).l(0x00160000).w(0xab1d,0x3b5f,d(GWORLD_ERR)); // NewGWorld(depth 24)
		a.w(0x202d,d(GWORLD),0x670e,0x2040,0x2068,0x0002,0x2050,0x3b68,0x0020,d(DEPTH)); // its PixMap's pixelSize
		a.w(0x486d,d(SCREEN_H),0x486d,d(SCREEN_V),0x2078,0x0810,0x4e90); // JScrnSize(h, v)
		// a DCE for the driver below, its Handle written into the last slot of the unit table; then Open ".HzTest"
		a.w(0x7028,0xa322,0x2b48,d(DCE),0x2250);a.leaPc("driver",0).w(0x2288); // NewHandle(40),CLEAR; dCtlDriver = the driver's address
		a.w(0x3378,0x01d2,0x0018,0x4669,0x0018);                      // dCtlRefNum = not (UnitNtryCnt - 1) ...
		a.w(0x5269,0x0018);                                           // ... = -UnitNtryCnt
		a.w(0x7000,0x3038,0x01d2,0x5380,0xe588,0x2278,0x011c,0x23ad,d(DCE),0x0800); // MOVE.L DCE(A5),0(A1,D0.L)
		a.w(0x41ed,d(PB),0x7027,0x4258,0x51c8,0xfffc);                // clear the parameter block
		a.w(0x41ed,d(PB));a.leaPc("name",1).w(0x2149,0x0012,0xa000,0x3b40,d(OPEN_ERR),0x3b68,0x0018,d(OPEN_REF)); // PBOpen
		a.w(0x200f,0x90ad,d(STACK),0x2b40,d(STACK));                  // A7 - STACK: 0 when every call took what it was given
		a.w(0x3b7c,0x1234,d(DONE),0xa9f4);
		a.label("name");a.w(0x072e,0x487a,0x5465,0x7374);             // ".HzTest"
		a.label("driver");a.w(0x0000,0,0,0,0x001a,0x001a,0x001a,0x001a,0x001a,0x072e,0x487a,0x5465,0x7374); // DRVR header, its routines at $1A
		a.w(0x7000,0x4e75);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		screenTexts();heapChain();
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test-startup");dir.mkdirs();
		File file=new File(dir,"A Program With a Name Longer Than 31 Bytes");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x00,0x40,0,0,0x00,0x40,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		check(m.readWord(a5+DONE)==0x1234,"did not reach the end: "+process.exitMessage);
		check(m.readLong(a5+STACK)==0,"a call left "+-m.readLong(a5+STACK)+" bytes on the stack");
		int own=m.readWord(0x900);
		check(m.readByte(0x910)<=31,"CurApName has "+m.readByte(0x910)+" bytes");
		check(m.readWord(a5+OWN_REF)==own,"OpenResFile(CurApName) gave "+(short)m.readWord(a5+OWN_REF)+", the program's file is "+own);
		check(m.readWord(a5+CUR_AFTER)==own,"after CloseResFile(0) the current file is "+m.readWord(a5+CUR_AFTER)+", not the program's "+own);
		check(m.readWord(a5+REG_ERR)==0&&m.readLong(a5+REG_VALUE)==m.readLong(a5+REG_BLOCK),"Gestalt of a block that starts with a Handle gave $"+Integer.toHexString(m.readLong(a5+REG_VALUE)));
		check((m.readLong(a5+ICMP)&0x10)!=0,"Gestalt 'icmp' gave "+m.readLong(a5+ICMP));
		check(m.readLong(a5+GROW)==0,"MaxMem left A0 = $"+Integer.toHexString(m.readLong(a5+GROW)));
		check(m.readWord(a5+CODEC_ERR)==0&&m.readByte(a5+CODEC)==12&&m.readByte(a5+CODEC+1)=='P',"GetCodecInfo('jpeg') gave "+(short)m.readWord(a5+CODEC_ERR));
		check(m.readWord(a5+GWORLD_ERR)==0&&m.readWord(a5+DEPTH)==32,"NewGWorld(24) gave "+(short)m.readWord(a5+GWORLD_ERR)+", depth "+m.readWord(a5+DEPTH));
		check(m.readWord(a5+SCREEN_H)>=512&&m.readWord(a5+SCREEN_V)>=342,"JScrnSize gave "+m.readWord(a5+SCREEN_H)+"x"+m.readWord(a5+SCREEN_V));
		check(m.readWord(a5+OPEN_ERR)==0&&(short)m.readWord(a5+OPEN_REF)==-m.readWord(0x1d2),"Open(\".HzTest\") gave "+(short)m.readWord(a5+OPEN_ERR)+", reference number "+(short)m.readWord(a5+OPEN_REF));
		System.out.println("68K start-up checks test passed.");
		System.exit(0);
	}

	private static void screenTexts() throws Exception {
		check(IndexedScreenText.findOneBit("StarRunner requires a B&W screen setting to run. Please set one of the monitors to 1-bit color and run it again.".getBytes("US-ASCII"))!=null,"a request for 1-bit colour was not found");
		check(IndexedScreenText.findOneBit("Please set your monitor to 1-bit color or 256 colors.".getBytes("US-ASCII"))==null,"1 bit as one choice of several was taken for a request");
		check(IndexedScreenText.findOneBit("It looks best when you set the monitor to black and white mode.".getBytes("US-ASCII"))==null,"advice was taken for a request");
		check(IndexedScreenText.find("このアプリケーションは256色で動きます。".getBytes("MS932"))!=null,"「256色で動きます」 was not found");
		check(IndexedScreenText.find("8bitカラーモードでのみ動作します。".getBytes("MS932"))!=null,"「8bitカラーモードでのみ」 was not found");
	}

	private static final int ZONE=0x2000,LIMIT=0x40000;
	private static void heapChain() throws Exception {
		M68kMemory m=new M68kMemory(M68kMemory.SIZE,ZONE+64);m.headerZone=ZONE;
		m.chainHeap(LIMIT);int end=m.zoneLimit();m.startHeapChain();
		walk(m,end);
		int first=m.allocate(100,2),second=m.allocate(2000,2),third=m.allocate(51,2);m.writeHeapChain();walk(m,end);
		check(first>ZONE&&third<end,"the blocks are not in the zone");
		m.free(second);m.writeHeapChain();int free=walk(m,end);
		// the program takes the last 4096 bytes of the zone: a shorter free block, then a block of its own
		int last=lastHeader(m,end),length=m.readLong(last)&0xffffff,taken=4096;
		m.writeLong(last,length-taken);m.writeLong(last+length-taken,0x40000000|taken);m.writeLong(last+length-taken+4,ZONE);m.writeLong(ZONE+12,m.readLong(ZONE+12)-taken);
		m.readHeapChain();
		int big=m.allocateInZone(length-taken-64);check(big!=0&&big+length-taken-64<=end-taken,"a block was laid over the program's own");
		check(m.allocateInZone(taken-64)==0,"the program's own block was given out");
		m.writeHeapChain();check(walk(m,end)<free-taken,"zcbFree does not count the program's own block");
		check(m.readLong(end-taken)==(0x40000000|taken),"the program's own header was overwritten");
		int outside=m.allocate(200000,2);check(outside>end,"a big block of the host lies in the zone");
	}
	/** The free bytes of the chain from the zone's first block to {@code end}, which must be zcbFree. */
	private static int walk(M68kMemory m,int end) throws Exception {
		int free=0,at=ZONE+52;
		for(int n=0;at<end;n++){int header=m.readLong(at),length=header&0xffffff;check(length>=4&&n<1000,"no header at $"+Integer.toHexString(at));if(header>>>30==0)free+=length;at+=length;}
		check(at==end,"the headers end at $"+Integer.toHexString(at)+", bkLim is $"+Integer.toHexString(end));
		check(m.readLong(ZONE+12)==free,"zcbFree is "+m.readLong(ZONE+12)+", the chain has "+free+" free");
		return free;
	}
	private static int lastHeader(M68kMemory m,int end) throws Exception {int at=ZONE+52;while(at+(m.readLong(at)&0xffffff)<end)at+=m.readLong(at)&0xffffff;return at;}

	private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
