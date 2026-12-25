import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden109-113 sweep (Nov 6 2026):
 * <ul>
 * <li>While an INIT runs, $914 holds a Ptr to its file's name, in the middle of CurApName's $FF fill (BackSplash II takes its
 * own name from there to find its file, and read through $FFFFFFFF).</li>
 * <li>_ServerDispatch answers an error instead of stopping the program: Server Sleuth then says AppleShare has to be running.</li>
 * <li>'raw ' QuickTime images keep their padded rows: Barcode Automator's 113-wide 1-bit ITF-14 picture came out as slanted noise.</li>
 * </ul>
 * PpcCarbonEventsTest has the sweep's third fix, kEventControlHit from TrackControl (Barcode Automator).
 * The INIT part launches a program: run with a display.
 */
public class App68kGarden109Test {
	private static final int DONE=0x128,NAME=0x12c,FILL=0x130;
	private static final int APPL_SCRATCH=0x0a78;

	/** The INIT: the first four bytes of the name $914 points at, and the long at $910, into ApplScratch. */
	static byte[] init(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x2078,0x0914);                                        // MOVEA.L $914,A0
		a.w(0x21d0,APPL_SCRATCH);                                  // MOVE.L (A0),ApplScratch
		a.w(0x21f8,0x0910,APPL_SCRATCH+4,0x4e75);                  // MOVE.L $910,ApplScratch+4; RTS
		return a.assemble();
	}

	/** The program: what the INIT left. */
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x2b78,APPL_SCRATCH,0x10000-NAME);                     // MOVE.L ApplScratch,name(A5)
		a.w(0x2b78,APPL_SCRATCH+4,0x10000-FILL);                   // MOVE.L ApplScratch+4,fill(A5)
		a.w(0x3b7c,0x1234,0x10000-DONE,0xa9f4);                    // MOVE.W #$1234,done(A5); _ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden109-test").toFile();
		System.setProperty("user.home",root.getPath());System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		try{
			if(only.isEmpty()||only.equals("initname"))initFindsItsName();
			if(only.isEmpty()||only.equals("serverdispatch"))serverDispatch();
			if(only.isEmpty()||only.equals("rawrows"))rawRowsKeepTheirPadding();
		}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.out.println("App68kGarden109Test passed");
		System.exit(0);
	}

	static void initFindsItsName() throws Exception {
		File extension=new File(Extensions68k.folder(),"G109 INIT");
		extension.getParentFile().mkdirs();
		Files.write(extension.toPath(),new byte[0]);
		ResourceFile68k fork=new ResourceFile68k(extension);fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("INIT"),0,null,0,init()));
		ResourceFile68k.writeForkBytes(extension,fork.serialize(),ResourceFile68k.Storage.NONE);
		FinderInfo68k.write(extension,new byte[]{'I','N','I','T','G','1','0','9',0,0,0,0,0,0,0,0});
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"Garden109Test");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(60000);
		if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
		M68kMemory m=process.memory;int a5=process.a5;
		check(m.readWord(a5-DONE)==0x1234,"the program reached its end");
		check(m.readLong(a5-NAME)==0x09473130,"$914 points at the INIT's file name: $"+Integer.toHexString(m.readLong(a5-NAME)));
		check(m.readLong(a5-FILL)==0xffffffff,"the rest stays the boot's $FF fill: $"+Integer.toHexString(m.readLong(a5-FILL)));
	}

	static void serverDispatch() throws Exception {
		File directory=Files.createTempDirectory("hyperzebra-garden109-stack").toFile();OStack stack=new OStack(null);stack.file=new File(directory,"_stack.xml");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		int block=memory.allocate(64,2);memory.fill(block,64,0);
		cpu.a[0]=block;cpu.a[7]=0x00fff000;cpu.d[0]=0;
		check(api.handle(cpu,0xa094,0x4600),"_ServerDispatch is answered");
		check((short)cpu.d[0]==-50,"with an error in D0: "+(short)cpu.d[0]);
		check((short)memory.readWord(block+16)==-50,"and in ioResult");
	}

	static void rawRowsKeepTheirPadding() throws Exception {
		byte[] description=new byte[86];description[3]=86;description[4]='r';description[5]='a';description[6]='w';description[7]=' ';
		description[33]=17;description[35]=2;description[83]=1;description[85]=1;
		int[] argb=QuickTimeImage68k.decode(description,new byte[]{0,0,0,0,(byte)0x80,0,0,0}); // 17 pixels in rows of 4 bytes
		check(argb!=null,"the image decodes");
		check((argb[17]&0xffffff)==0,"the second row starts at the fourth byte's end: $"+Integer.toHexString(argb[17]));
		check((argb[18]&0xffffff)==0xffffff&&(argb[0]&0xffffff)==0xffffff,"and nothing else is black");
	}

	static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);System.out.println("ok: "+what);}
}
