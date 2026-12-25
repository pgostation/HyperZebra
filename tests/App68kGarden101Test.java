import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden101-108 sweep (Nov 5 2026):
 * <ul>
 * <li>GetIconSuite keeps the resources' own Handles: AutoCat 2.0 detaches the 'ICN#' it gets from its suite and adds it to a
 * folder's Icon file ("error reading the AutoCat Preferences file: -192" with copies).</li>
 * <li>Files of a mounted disk image have the file numbers of their volume: Autoscore's installer compares its own with the
 * master disk's ("not a valid copy of your Autoscore master disk").</li>
 * <li>Host files keep their numbers from one session to the next, and a copy gets another: the installed Autoscore panel holds
 * its number as a key and its INIT compares at start-up ("Autoscore did not load").</li>
 * <li>Emulator opcode $FE04: selector 0 answers a 68K emulator version, others are declined (PowerFPU's installer and FPU
 * TimeTest stopped on "unsupported F-line").</li>
 * <li>QuickTime's release stage is final ($80): Avid VideoShop warned of a pre-release version.</li>
 * <li>User data lists work (NewUserData was missing: Avid VideoShop stopped at start-up).</li>
 * <li>An offscreen MDEF probe telling the pointer left the menu has the button up: AutoCAD R11's tear-off MDEF tracked for ever
 * ("Drawing editor" never reached the Command prompt, its palettes stayed blank).</li>
 * </ul>
 * The parts that launch programs: run with a display.
 */
public class App68kGarden101Test {
	static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden101-test").toFile();
		System.setProperty("user.home",root.getPath());System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		try{
			if(only.isEmpty()||only.equals("iconsuite"))iconSuiteHoldsResources();
			if(only.isEmpty()||only.equals("imageids"))imageFilesKeepTheirNumbers();
			if(only.isEmpty()||only.equals("filenumbers"))hostFileNumbersLast();
			if(only.isEmpty()||only.equals("fe04"))emulatorOpcode();
			if(only.isEmpty()||only.equals("qtstage"))check((QuickTime68k.VERSION&0xff00)==0x8000,"the native QuickTime's release stage is final");
			if(only.isEmpty()||only.equals("userdata"))userData();
			if(only.isEmpty()||only.equals("mdefleft"))mdefProbeLeavingHasButtonUp();
		}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.out.println("App68kGarden101Test passed");
		System.exit(0);
	}

	private static M68kMemory memory;private static M68kCpu cpu;private static Mac68kApi api;private static Toolbox68k tb;private static int pc=0x4600;
	private static void toolbox() throws Exception {
		if(api!=null)return;
		File directory=Files.createTempDirectory("hyperzebra-garden101-stack").toFile();OStack stack=new OStack(null);stack.file=new File(directory,"_stack.xml");
		memory=new M68kMemory();api=new Mac68kApi(memory,stack);cpu=new M68kCpu(memory,0x1000,api);tb=api.application();
		int portVar=memory.allocate(4,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,pc); // GetPort: the toolbox gets its CPU
	}

	/** Launches a program of the one CODE segment and answers its memory when it has ended. */
	static M68kMemory run(String name,byte[] code,ResourceFile68k.Resource... more) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		byte[] segment=new byte[4+code.length];segment[3]=1;System.arraycopy(code,0,segment,4,code.length);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,segment));
		for(ResourceFile68k.Resource r:more)rf.add(r);
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(20000);
		check(process.finished,name+" ends: "+process.exitMessage);
		return process.memory;
	}

	static void iconSuiteHoldsResources() throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4267,0x4878,0x0a7c,0x3f3c,0x0080,0x2f3c,0xffff,0xffff,0x303c,0x0501,0xabc9,0x544f); // GetIconSuite($A7C, 128, svAllAvailableData)
		a.w(0x4267,0x4878,0x0a80,0x2f38,0x0a7c,0x2f3c,0x4943,0x4e23,0x303c,0x0609,0xabc9,0x544f); // GetIconFromSuite($A80, suite, 'ICN#')
		a.w(0x2f38,0x0a80,0xa992,0x4267,0xa9af,0x31df,0x0a78,0x4e75);                             // DetachResource(icon); $A78 := ResError
		M68kMemory m=run("IconSuite",a.assemble(),new ResourceFile68k.Resource(ResourceFile68k.fourcc("ICN#"),128,null,0,new byte[256]));
		check(m.readLong(0xa80)!=0,"the suite has its 'ICN#'");
		check((short)m.readWord(0xa78)==0,"the member is the resource's Handle: DetachResource takes it (ResError "+(short)m.readWord(0xa78)+")");
	}

	static void imageFilesKeepTheirNumbers() throws Exception {
		toolbox();
		File image=new File(Files.createTempDirectory("hyperzebra-garden101-image").toFile(),"Test Disk.dsk");
		Files.write(image.toPath(),DiskImageTest.hfsVolume());
		DiskImages.Mounted mounted=DiskImages.mount(image,null);
		File hello=new File(mounted.folder,"Folder/Hello");
		check(hello.isFile(),"the image's file is there");
		check(DiskImages.fileIdOf(hello)==17,"its number on the volume is known: "+DiskImages.fileIdOf(hello));
		check(tb.files.fileManager.fileNumberFor(hello)==17,"the File Manager answers it");
	}

	static void hostFileNumbersLast() throws Exception {
		toolbox();
		File dir=Files.createTempDirectory("hyperzebra-garden101-files").toFile();
		File first=new File(dir,"first"),other=new File(dir,"other"),copy=new File(dir,"copy");
		Files.write(first.toPath(),new byte[8]);Files.write(other.toPath(),new byte[8]);Files.copy(first.toPath(),copy.toPath());
		int number=tb.files.fileManager.fileNumberFor(first);
		check(number>15&&number!=tb.files.fileManager.fileNumberFor(copy),"a copy has a number of its own");
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");
		M68kMemory m=new M68kMemory();Mac68kApi later=new Mac68kApi(m,stack);M68kCpu c=new M68kCpu(m,0x1000,later);
		int portVar=m.allocate(4,2);c.a[7]=TOP-4;m.writeLong(c.a[7],portVar);later.handle(c,0xa874,pc);
		later.application().files.fileManager.fileNumberFor(other); // another file met first, as in a later session
		check(later.application().files.fileManager.fileNumberFor(first)==number,"the number is the same in a later session");
	}

	static void emulatorOpcode() throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x7000,0xfe04,0x21c8,0x0a78);                     // MOVEQ #0,D0; $FE04; MOVE.L A0,$A78.W
		a.w(0x7013,0xfe04,0x6702,0x90c8,0x21c8,0x0a7c,0x4e75); // MOVEQ #$13,D0; $FE04; BEQ.S +2; SUBA.W A0,A0; MOVE.L A0,$A7C.W; RTS
		M68kMemory m=run("Emulator",a.assemble());
		int version=m.readLong(0xa78);
		check(version>0x2500,"selector 0 answers a version past the emulators PowerFPU knows: $"+Integer.toHexString(version));
		check(m.readLong(0xa7c)==0,"another selector is declined with Z clear");
	}

	private static int quickTime(int selector,int resultBytes) throws Exception {cpu.d[0]=selector;api.handle(cpu,0xaaaa,pc+=2);return resultBytes==2?(short)memory.readWord(cpu.a[7]):resultBytes==4?memory.readLong(cpu.a[7]):0;}
	/** Pushes the arguments as Pascal does (first one deepest), with room for the result below them. */
	private static void push(int resultBytes,Object... arguments) throws Exception {
		int sp=TOP-resultBytes;for(Object o:arguments)if(o instanceof Short)sp-=2;else sp-=4;
		cpu.a[7]=sp;int at=TOP-resultBytes;
		for(Object o:arguments){if(o instanceof Short){at-=2;memory.writeWord(at,(Short)o);}else{at-=4;memory.writeLong(at,(Integer)o);}}
	}
	private static int bytes(String s) throws Exception {return api.createHandle(s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));}
	private static String text(int h) throws Exception {return new String(api.handleContents(h),java.nio.charset.StandardCharsets.ISO_8859_1);}
	static void userData() throws Exception {
		toolbox();
		int abcd=ResourceFile68k.fourcc("abcd"),wxyz=ResourceFile68k.fourcc("wxyz"),var=memory.allocate(4,2),out=api.createHandle(new byte[0]);
		push(2,Integer.valueOf(var));check(quickTime(0x012f,2)==0,"NewUserData");int ud=memory.readLong(var);check(ud!=0,"makes a list");
		push(2,ud,bytes("first"),abcd);check(quickTime(0x009f,2)==0,"AddUserData");
		push(2,ud,bytes("other"),wxyz);quickTime(0x009f,2);
		push(2,ud,bytes("second"),abcd);quickTime(0x009f,2);
		push(2,ud,abcd);check(quickTime(0x014b,2)==2,"CountUserDataType counts one type");
		push(2,ud,out,abcd,2);check(quickTime(0x009e,2)==0&&"second".equals(text(out)),"GetUserData's index runs within the type");
		push(2,ud,out,abcd,3);check(quickTime(0x009e,2)==QTUserData68k.USER_DATA_ITEM_NOT_FOUND,"past the last: userDataItemNotFound");
		push(4,ud,0);check(quickTime(0x01a5,4)==abcd,"GetNextUserDataType starts at the first type");
		push(4,ud,abcd);check(quickTime(0x01a5,4)==wxyz,"goes on to the next");
		push(4,ud,wxyz);check(quickTime(0x01a5,4)==0,"and ends with 0");
		int tag=ResourceFile68k.fourcc("©nam");
		push(2,ud,bytes("title"),tag,1,Short.valueOf((short)0));check(quickTime(0x014c,2)==0,"AddUserDataText");
		push(2,ud,bytes("titre"),tag,1,Short.valueOf((short)1));quickTime(0x014c,2);
		push(2,ud,out,tag,1,Short.valueOf((short)1));check(quickTime(0x014d,2)==0&&"titre".equals(text(out)),"GetUserDataText finds the region's text");
		push(2,ud,tag);check(quickTime(0x014b,2)==1,"both regions are one item");
		push(2,ud,abcd,1);check(quickTime(0x00a0,2)==0,"RemoveUserData");
		push(2,ud,out,abcd,1);quickTime(0x009e,2);check("second".equals(text(out)),"the next item moved up");
		push(2,ud,out);check(quickTime(0x0132,2)==0,"PutUserDataIntoHandle");
		push(2,out,Integer.valueOf(var));check(quickTime(0x0131,2)==0,"NewUserDataFromHandle");int again=memory.readLong(var);
		push(2,again,wxyz);check(quickTime(0x014b,2)==1,"the items come back from the handle");
		int back=api.createHandle(new byte[0]);push(2,again,back,wxyz,1);quickTime(0x009e,2);check("other".equals(text(back)),"with their data");
		push(2,Integer.valueOf(ud));check(quickTime(0x0130,2)==0,"DisposeUserData");
	}

	/** An MDEF whose mChooseMsg keeps StillDown in $A7C, or in $A7E for the point left of the menu. */
	static void mdefProbeLeavingHasButtonUp() throws Exception {
		toolbox();
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x302f,0x0014,0x0c40,0x0001);a.branch(0x66,"done");     // MOVE.W message(SP),D0; CMPI.W #mChooseMsg,D0; BNE done
		a.w(0x4267,0xa973,0x301f,0x4a6f,0x0008);a.branch(0x6b,"left"); // StillDown to D0; TST.W hitPt(SP); BMI left
		a.w(0x31c0,0x0a7c);a.branch(0x60,"done");
		a.label("left");a.w(0x31c0,0x0a7e);
		a.label("done");a.w(0x205f,0x4fef,0x0012,0x4ed0);           // pop the 18 bytes of arguments and return
		int code=api.createHandle(a.assemble());
		int title=memory.allocate(8,2);memory.load(title,new byte[]{1,'P'});
		cpu.a[7]=TOP-10;memory.writeLong(cpu.a[7],title);memory.writeWord(cpu.a[7]+4,233);api.handle(cpu,0xa931,pc+=2); // NewMenu(233, "P")
		int menu=memory.readLong(TOP-4);
		memory.writeLong(memory.readLong(menu)+6,code); // menuProc: the MDEF
		memory.writeWord(0xa7c,0x7777);memory.writeWord(0xa7e,0x7777);
		java.lang.reflect.Method graphical=MenuManager68k.class.getDeclaredMethod("graphicalMdef",int.class,int.class,int[].class);graphical.setAccessible(true);
		graphical.invoke(tb.menus,menu,3,new int[]{40,30});
		check(memory.readByte(0xa7c)==1,"a probe over the menu stands for tracking: the button is down");
		check(memory.readByte(0xa7e)==0,"the probe telling the pointer left the menu has it up");
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok - "+what);}
}
