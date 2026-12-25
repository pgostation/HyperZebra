import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden826-830 sweep (Nov 4 2026):
 * <ul>
 * <li>The CLib glue's C-string File Manager calls of InterfaceLib (fsopen, create, fsrename, fsdelete, getvol ...) work: 80 Days
 * Demo opens its 80D.RSC with fsopen, got refNum 0 from the stand-in and stopped at "RESRC.C - 130: Seek error in recource
 * file".</li>
 * <li>A GWorld whose program has put a buffer of its own in the PixMap (baseAddr, rowBytes, bounds) is drawn there, without
 * the LockPixels that adopted it before: 3pm-slump (Director projector) makes a 1x1 16-bit world, points it at its 550x400
 * buffer and erases it - drawn from the world's 4-byte pixels with the record's rowBytes, the erase went over 440 KB of
 * the heap, IMLLib's TOC among it.</li>
 * <li>The Sound Manager takes the next command only once a callBackCmd's routine has run, so what the routine puts in front
 * of the waiting commands (Apple's CarbonSndPlayDoubleBuffer writes them into the channel record's queue) comes first:
 * 3pm-slump's own callBackCmd behind the double-buffer one reached the double-buffer routine before its next buffer and
 * crashed it.</li>
 * </ul>
 * The C glue and sound parts launch programs: run with a display.
 */
public class App68kGarden826Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden826-test").toFile();
		System.setProperty("user.home",root.getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("gworld"))programBufferInGWorld();
		if(only.isEmpty()||only.equals("cglue"))PpcCarbonHarness.run("CStringFileGlue",App68kGarden826Test::cStringFileGlue);
		if(only.isEmpty()||only.equals("callback"))callBackOrder();
		System.out.println("App68kGarden826Test passed");
		System.exit(0);
	}

	static final int TOP=0x00fff000;

	static void programBufferInGWorld() throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		int portVar=memory.allocate(4,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x7400);
		Toolbox68k tb=api.application();tb.initializeLowMemory();api.quickDraw().setPreferredScreenDepth(32);
		// NewGWorld(&gw, 16, {0,0,1,1}, NIL, NIL, 0)
		int gwVar=memory.allocate(4,2),one=memory.allocate(8,2);memory.writeWord(one+4,1);memory.writeWord(one+6,1);
		cpu.a[7]=TOP-24;memory.writeWord(cpu.a[7]+22,0);memory.writeLong(cpu.a[7]+18,gwVar);memory.writeWord(cpu.a[7]+16,16);memory.writeLong(cpu.a[7]+12,one);
		memory.writeLong(cpu.a[7]+8,0);memory.writeLong(cpu.a[7]+4,0);memory.writeLong(cpu.a[7],0);cpu.d[0]=0x00160000;api.handle(cpu,0xab1d,0x7400);
		int gw=memory.readLong(gwVar);check(gw!=0,"a 1x1 16-bit GWorld");
		int map=memory.readLong(memory.readLong(gw+2)),own=memory.readLong(map);
		// the program's 40x10 buffer in the record, as Director does it
		int buffer=memory.allocate(80*10,4);memory.fill(buffer,800,0);
		memory.writeLong(map,buffer);memory.writeWord(map+4,0x8000|80);memory.writeWord(map+6,0);memory.writeWord(map+8,0);memory.writeWord(map+10,10);memory.writeWord(map+12,40);
		int rect=memory.allocate(8,2);memory.writeWord(rect+4,10);memory.writeWord(rect+6,40);
		// SetGWorld(gw, NIL); its portRect and visRgn (SetPortBounds, SetPortVisibleRegion); ClipRect; EraseRect
		cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7]+4,gw);memory.writeLong(cpu.a[7],0);cpu.d[0]=0x00080006;api.handle(cpu,0xab1d,0x7400);
		memory.load(gw+16,new byte[]{0,0,0,0,0,10,0,40});
		cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7]+4,memory.readLong(gw+24));memory.writeLong(cpu.a[7],rect);api.handle(cpu,0xa8df,0x7400);
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],rect);api.handle(cpu,0xa87b,0x7400);
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],rect);api.handle(cpu,0xa8a3,0x7400);
		check(memory.readWord(buffer)==0x7fff&&memory.readWord(buffer+9*80+39*2)==0x7fff,"the erase went into the program's buffer: "
			+Integer.toHexString(memory.readWord(buffer))+" "+Integer.toHexString(memory.readWord(buffer+9*80+39*2)));
		check(memory.readLong(map)==buffer,"the record keeps the program's baseAddr");
		check(own!=buffer,"(the world had pixels of its own)");
	}

	static void cStringFileGlue(PpcCarbonHarness h) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");
		File data=new File(dir,"Glue826 Data"),made=new File(dir,"Glue826 New"),renamed=new File(dir,"Glue826 Renamed");
		made.delete();renamed.delete();Files.write(data.toPath(),"ABCDEF".getBytes("US-ASCII"));
		int ref=h.alloc(2),count=h.alloc(4),buf=h.alloc(16);
		h.eq("fsopen(\"Glue826 Data\", 0, &ref)",0,(short)PpcSampleApp6Test.lib(h,"fsopen",h.cstr("Glue826 Data"),0,ref));
		int refNum=(short)h.readWord(ref);h.check("fsopen gives a refNum",refNum!=0);
		h.memory.writeLong(count,6);
		h.eq("FSRead",0,(short)PpcSampleApp6Test.lib(h,"FSRead",refNum,count,buf));
		h.eq("the file's bytes",'A'<<24|'B'<<16|'C'<<8|'D',h.readLong(buf));
		h.eq("FSClose",0,(short)PpcSampleApp6Test.lib(h,"FSClose",refNum));
		h.eq("create(\"Glue826 New\", 0, 'HZtt', 'TEXT')",0,(short)PpcSampleApp6Test.lib(h,"create",h.cstr("Glue826 New"),0,0x485a7474,0x54455854));
		h.check("the host file is there",made.isFile());
		int info=h.alloc(16);
		h.eq("getfinfo",0,(short)PpcSampleApp6Test.lib(h,"getfinfo",h.cstr("Glue826 New"),0,info));
		h.eq("its type",0x54455854,h.readLong(info));h.eq("its creator",0x485a7474,h.readLong(info+4));
		h.eq("fsrename",0,(short)PpcSampleApp6Test.lib(h,"fsrename",h.cstr("Glue826 New"),0,h.cstr("Glue826 Renamed")));
		h.check("renamed on the host",renamed.isFile()&&!made.exists());
		h.eq("fsdelete",0,(short)PpcSampleApp6Test.lib(h,"fsdelete",h.cstr("Glue826 Renamed"),0));
		h.check("deleted on the host",!renamed.exists());
		h.eq("fsopen of a missing file",-43,(short)PpcSampleApp6Test.lib(h,"fsopen",h.cstr("Glue826 Missing"),0,ref));
		int name=h.alloc(64),vol=h.alloc(2);
		h.eq("getvol",0,(short)PpcSampleApp6Test.lib(h,"getvol",name,vol));
		h.check("getvol names the volume as a C string: "+h.readC(name),h.readC(name).length()>1&&h.readByte(name)>=0x20);
		data.delete();
	}

	// A5-relative globals (negative), below the QuickDraw globals InitGraf puts at -4(A5)..-$CA(A5)
	private static final int CHAN=0x13e,COUNT=0x140,CMD=0x130,START=0x138,DONE=0x128,ERR=0x126,LOG=0x158;

	/** Two callBackCmds queued; the first one's routine writes a third into the channel record's queue, in front of the second. */
	static byte[] callBackCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e);                                  // PEA -4(A5); _InitGraf
		a.w(0x426d,0x10000-COUNT);                                  // CLR.W count(A5)
		a.w(0x42ad,0x10000-CHAN);                                   // CLR.L chan(A5)
		a.w(0x4267,0x486d,0x10000-CHAN,0x3f3c,0x0005,0x42a7,0x42a7);// CLR.W -(SP); PEA chan(A5); MOVE.W #5,-(SP); CLR.L -(SP) x2
		a.w(0xa807);                                                // _SndNewChannel
		a.w(0x3b5f,0x10000-ERR);                                    // MOVE.W (SP)+,err(A5)
		a.w(0x206d,0x10000-CHAN);                                   // MOVEA.L chan(A5),A0
		a.peaPc("callback");a.w(0x215f,0x0008);                     // chan->callBack = callback
		for(int param1=1;param1<=2;param1++){
			a.w(0x41ed,0x10000-CMD);                                // LEA cmd(A5),A0
			a.w(0x30bc,13,0x317c,param1,0x0002,0x42a8,0x0004);      // callBackCmd, param1, param2 0
			a.w(0x4267,0x2f2d,0x10000-CHAN,0x486d,0x10000-CMD,0x4267);// CLR.W -(SP); MOVE.L chan(A5),-(SP); PEA cmd(A5); CLR.W -(SP)
			a.w(0xa803,0x544f);                                     // _SndDoCommand; ADDQ.W #2,SP
		}
		a.w(0x598f,0xa975,0x2b5f,0x10000-START);                    // start = TickCount
		a.label("loop");
		a.w(0xa9b4);                                                // _SystemTask
		a.w(0x0c6d,0x0003,0x10000-COUNT);                           // CMPI.W #3,count(A5)
		a.branch(0x6c,"done");
		a.w(0x598f,0xa975,0x201f,0x90ad,0x10000-START);             // D0 = TickCount - start
		a.w(0x0c80);a.l(300);a.branch(0x6d,"loop");                 // five seconds at most
		a.label("done");
		a.w(0x3b7c,0x1234,0x10000-DONE,0xa9f4);                     // done = $1234; _ExitToShell

		a.label("callback");                                        // pascal callback(SndChannelPtr chan, SndCommand *cmd)
		a.w(0x226f,0x0004,0x3229,0x0002);                           // MOVEA.L 4(SP),A1; MOVE.W 2(A1),D1: param1
		a.w(0x302d,0x10000-COUNT,0xd040);                           // MOVE.W count(A5),D0; ADD.W D0,D0
		a.w(0x43ed,0x10000-LOG,0x3381,0x0000);                      // LEA log(A5),A1; MOVE.W D1,0(A1,D0.W)
		a.w(0x526d,0x10000-COUNT);                                  // ADDQ.W #1,count(A5)
		a.w(0x0c41,0x0001);a.branch(0x66,"return");                 // only the first callBackCmd's routine queues more
		a.w(0x206f,0x0008);                                         // MOVEA.L 8(SP),A0: chan
		a.w(0x3028,0x0020,0x0c40,0xffff);a.branch(0x66,"head");     // qHead (-1: none waiting -> qTail)
		a.w(0x3028,0x0022);
		a.label("head");
		a.w(0x0c40,0x0001);a.branch(0x6d,"wrap");a.w(0x5340);a.branch(0x60,"put");
		a.label("wrap");
		a.w(0x3028,0x0022);
		a.label("put");
		a.w(0x3140,0x0020,0x48c0,0xe788,0x43f0,0x0824);              // qHead = D0; A1 = &queue[qHead]
		a.w(0x32fc,13,0x32fc,3,0x4291);                             // callBackCmd, param1 3, param2 0
		a.label("return");
		a.w(0x205f,0x508f,0x4ed0);                                  // pop the return address and both arguments
		return a.assemble();
	}

	static void callBackOrder() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"Garden826CallBack");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,callBackCode()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(60000);
		check(process.finished,"the program finished: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		check(m.readWord(a5-DONE)==0x1234,"it reached its end: "+process.exitMessage);
		check((short)m.readWord(a5-ERR)==0,"SndNewChannel");
		int count=m.readWord(a5-COUNT),first=m.readWord(a5-LOG),second=m.readWord(a5-LOG+2),third=m.readWord(a5-LOG+4);
		check(count==3,"three callBacks ran: "+count);
		check(first==1&&second==3&&third==2,"the one the first routine queued in front came before the second: "+first+" "+second+" "+third);
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok - "+what);}
}
