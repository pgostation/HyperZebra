import java.io.File;
import java.nio.file.Files;

/**
 * Microsoft Word 2001 (Office 2001 for Mac) from the PowerMacintosh 6500's Mac OS 9.1 disk, up to its first document window
 * (Nov 8 2026):
 * <ul>
 * <li>A program starts with MenuList ($A1C) NIL, as a new process does until its InitMenus, whatever the INITs and the
 * system's own menus did before. Office's CFM init routine looks at MenuList: set, it took the Toolbox for initialized and started
 * its Windows layer itself; Word's _WlmStartup then could not register the same window classes again and stopped with "The
 * application was unable to start due to an error" (alert 17006).</li>
 * <li>Mac OS 8's System holds the Appearance Manager's CDEFs (2-12, 14-28, 61-63, as in Mac OS 9.1's System file): Word quit
 * without a word when GetResource('CDEF', 23) gave NIL.</li>
 * <li>GetFolderDescriptor (Folder Manager 2, _AliasDispatch $23): the descriptor of a folder type HyperZebra knows, or of one a
 * program added; badFolderDescErr for others. Word asked once its document window was up and stopped at the unknown selector.</li>
 * <li>'AINI' extensions run at start-up like INITs (Mac OS 8/9's Location Manager Extension), with what they need: Gestalt 'fold'
 * bit 1 (folder descriptors), the folder routing calls (_AliasDispatch $26/$22/$27) and _DispatchHelper ($A0EC), which their trap
 * dispatchers jump to through the OS trap table. Without the Location Manager's _ALMDispatch, Microsoft Database (through
 * WalkaboutLib) called the Unimplemented trap a little after Word's document window opened.</li>
 * <li>LMSetExpandMem sets ExpandMem ($2B6): a PowerPC INIT copies ExpandMem into a bigger block, sets it and disposes the old one;
 * ignored, everything kept reading the freed block (QuickTime VR's INIT then called a Component Manager pointer read from it).
 * The Location Manager's network modules get kOTNotSupportedErr from the Shared Library Manager's '!$fset' function 30.</li>
 * </ul>
 */
public class App68kOffice2001Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-office2001-test").toFile();
		System.setProperty("user.home",root.getPath());
		System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		// a failure ends the run at once: the launched programs' VM threads would keep it alive
		try{run(only,root);}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.out.println("App68kOffice2001Test passed");
		System.exit(0);
	}
	static void run(String only,File root) throws Exception {
		if(only.isEmpty()||only.equals("cdef"))PpcCarbonHarness.run("qdappOffice2001Cdef",App68kOffice2001Test::appearanceCdefs);
		if(only.isEmpty()||only.equals("folderdesc"))PpcCarbonHarness.run("qdappOffice2001Fold",App68kOffice2001Test::folderDescriptor);
		if(only.isEmpty()||only.equals("expandmem"))PpcCarbonHarness.run("qdappOffice2001Expand",App68kOffice2001Test::expandMem);
		if(only.isEmpty()||only.equals("aslm")){java.lang.reflect.Field f=OpenTransport68k.class.getDeclaredField("NAMES");f.setAccessible(true);
			if(((java.util.Map<?,?>)f.get(null)).get("!$fset/30")==null)throw new AssertionError("'!$fset' function 30 is unknown: the Location Manager Extension stops");}
		if(only.isEmpty()||only.equals("aini"))ainiAtStartup(root);
		if(only.isEmpty()||only.equals("menulist"))menuListAtLaunch(root); // last: it puts an INIT into the System Folder
	}

	static void appearanceCdefs(PpcCarbonHarness h) throws Exception {
		int cdef=0x43444546;
		for(int id:new int[]{0,1,2,12,14,23,24,28,61,62,63})h.check("CDEF "+id+" in the System",h.call("GetResource",cdef,id)!=0);
		h.eq("no CDEF 13 (none in Mac OS 9.1's System either)",0,h.call("GetResource",cdef,13));
		h.eq("no CDEF 29",0,h.call("GetResource",cdef,29));
	}

	static void expandMem(PpcCarbonHarness h) throws Exception {
		int old=h.call("LMGetExpandMem");h.check("ExpandMem is set",old!=0);
		int bigger=h.call("NewPtrClear",0x324);h.memory.copy(old,bigger,0x1e8);
		h.call("LMSetExpandMem",bigger);
		h.eq("LMGetExpandMem after LMSetExpandMem",bigger,h.call("LMGetExpandMem"));
		h.eq("$2B6",bigger,h.readLong(0x2b6));
		h.call("LMSetExpandMem",old);h.eq("set back",old,h.readLong(0x2b6));
	}

	static void folderDescriptor(PpcCarbonHarness h) throws Exception {
		int desc=h.alloc(96);
		h.eq("GetFolderDescriptor 'pref'",0,(short)h.call("GetFolderDescriptor",0x70726566,96,desc));
		h.eq("descSize",96,h.readLong(desc));
		h.eq("foldType",0x70726566,h.readLong(desc+4));
		h.eq("foldClass: kRelativeFolder",0x72656c66,h.readLong(desc+12));
		h.eq("foldLocation: the System Folder",0x6d616373,h.readLong(desc+16));
		h.eq("name","Preferences",h.readP(desc+32));
		h.eq("an unknown type: badFolderDescErr",-4270,(short)h.call("GetFolderDescriptor",0x7a7a7a7a,96,desc));
		// one a program added comes back as it was added
		h.eq("AddFolderDescriptor",0,(short)h.call("AddFolderDescriptor",0x485a7466,0,0x72656c66,0x70726566,0,0,h.pstr("HZ Test"),0));
		h.eq("GetFolderDescriptor of the added type",0,(short)h.call("GetFolderDescriptor",0x485a7466,96,desc));
		h.eq("its location",0x70726566,h.readLong(desc+16));
		h.eq("its name","HZ Test",h.readP(desc+32));
	}

	/**
	 * An 'AINI' code resource that calls its own selector 1 through _DispatchHelper (as the Location Manager's _ALMDispatch does:
	 * LEA table,A0; D0 = selector; MOVE.L $7B0,-(SP); RTS) - selector 1 sets Gestalt 'HZai' to 1 - and then routes file type
	 * 'HZft' from the System Folder to Preferences and reads the routing back into Gestalt 'HZrt'.
	 */
	static byte[] ainiCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.peaPc("back");a.leaPc("table",0);
		a.w(0x303c,0x0001);                     // MOVE.W #1,D0: no parameters, selector 1
		a.w(0x2f38,0x07b0,0x4e75);              // MOVE.L $7B0,-(SP) (_DispatchHelper); RTS
		a.label("back");
		a.w(0x4267,0x2f3c).l(0x485a6674).w(0x2f3c).l(0x6d616373).w(0x2f3c).l(0x70726566).w(0x42a7,0x4267); // AddFolderRouting('HZft','macs','pref',0,false)
		a.w(0x7026,0xa823,0x301f,0x4a40);a.branch(0x66,"done");
		a.w(0x518f,0x4267,0x2f3c).l(0x485a6674).w(0x2f3c).l(0x6d616373).w(0x486f,0x000a,0x486f,0x0012); // FindFolderRouting('HZft','macs',&to,&flags)
		a.w(0x7022,0xa823,0x301f,0x221f,0x588f,0x4a40);a.branch(0x66,"done");
		a.w(0x4267,0x2f3c).l(0x485a7274).w(0x2f01,0x303c,0x0401,0xabf1,0x544f); // NewGestaltValue('HZrt', routeToFolder)
		a.label("done");a.w(0x4e75);
		a.label("table");int table=a.here();a.w(0x0000,0x0001);int entries=a.here();a.w(0,0); // flags; selectors 0..1
		int sel0=a.here();a.w(0x4e75);
		int sel1=a.here();a.w(0x4267,0x2f3c).l(0x485a6169).w(0x2f3c).l(1).w(0x303c,0x0401,0xabf1,0x544f,0x4e75); // NewGestaltValue('HZai', 1)
		byte[] b=a.assemble();
		b[entries]=(byte)((sel0-table)>>8);b[entries+1]=(byte)(sel0-table);b[entries+2]=(byte)((sel1-table)>>8);b[entries+3]=(byte)(sel1-table);
		return b;
	}
	static void ainiAtStartup(File root) throws Exception {
		File extensions=new File(new File(FileSystem68k.bootVolumeDirectory(),"System Folder"),"Extensions");extensions.mkdirs();
		File aini=new File(extensions,"AINI Tester");ResourceFile68k rf=new ResourceFile68k(aini);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("AINI"),-32650,null,0,ainiCode()));
		rf.write();FinderInfo68k.write(aini,new byte[]{'A','I','N','I','H','Z','a','i',0,0,0,0,0,0,0,0});
		File app=App68kAppDiedEventTest.app(root,"AiniAtStartup",menuListCode(),0x5880);
		MacApp68k p=MacApp68k.launch(app,null);
		try{
			if(!App68kSmokeTest.waitForLong(p,-308,20000))throw new AssertionError("the program did not run: "+p.exitMessage);
			Integer fold=p.toolbox.gestaltValue(0x666f6c64);
			if(fold==null||(fold&2)==0)throw new AssertionError("Gestalt 'fold' without gestaltFolderDescSupport: "+fold);
			Integer ran=p.toolbox.gestaltValue(0x485a6169);
			if(ran==null||ran!=1)throw new AssertionError("the AINI's selector 1 did not run through _DispatchHelper: 'HZai' = "+ran);
			Integer routed=p.toolbox.gestaltValue(0x485a7274);
			if(routed==null||routed!=0x70726566)throw new AssertionError("FindFolderRouting after AddFolderRouting: 'HZrt' = "+(routed==null?"none":Integer.toHexString(routed)));
		}finally{p.requestQuit();}
	}

	/** A 68K program that keeps MenuList as it finds it at its first instruction (-300(A5)) and after its InitMenus (-304(A5)). */
	static byte[] menuListCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x2b78,0x0a1c,0xfed4);              // MOVE.L MenuList,-300(A5)
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850); // InitGraf ... InitMenus ... InitCursor
		a.w(0x2b78,0x0a1c,0xfed0);              // MOVE.L MenuList,-304(A5)
		a.w(0x2b7c,0x0000,0x0001,0xfecc);       // MOVE.L #1,-308(A5): done
		a.label("idle");
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xfe00,0x2f3c,0x0000,0x0001,0x42a7,0xa860,0x4a1f); // WaitNextEvent(everyEvent, -512(A5), 1, nil)
		a.branch(0x60,"idle");
		return a.assemble();
	}
	static void menuListAtLaunch(File root) throws Exception {
		// an extension whose INIT touches the menus at start-up, as Control Strip Extension's does on the 6500's disk
		File extensions=new File(new File(FileSystem68k.bootVolumeDirectory(),"System Folder"),"Extensions");extensions.mkdirs();
		File init=new File(extensions,"Menu Toucher");ResourceFile68k rf=new ResourceFile68k(init);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("INIT"),0,null,0,new byte[]{(byte)0xa9,0x30,0x4e,0x75})); // _InitMenus; RTS
		rf.write();FinderInfo68k.write(init,new byte[]{'I','N','I','T','H','Z','m','t',0,0,0,0,0,0,0,0});
		File app=App68kAppDiedEventTest.app(root,"MenuListAtLaunch",menuListCode(),0x5880);
		MacApp68k p=MacApp68k.launch(app,null);
		try{
			if(!App68kSmokeTest.waitForLong(p,-308,20000))throw new AssertionError("the program did not run: "+p.exitMessage);
			int before=p.memory.readLong(p.a5-300),after=p.memory.readLong(p.a5-304);
			if(before!=0)throw new AssertionError(String.format("MenuList at the program's first instruction: $%X, not NIL",before));
			if(after==0)throw new AssertionError("MenuList after InitMenus is NIL");
		}finally{p.requestQuit();}
	}
}
