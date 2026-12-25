import java.io.File;

/**
 * One address space for a launcher and the program it launches (MacApp68k.sharesAddressSpace, M68kMemory.launchPartition):
 * a Macintosh Common Lisp launcher ('CCL2' resource, as the Apple Dylan IDE) launches a program with LaunchApplication and
 * reads and writes that program's memory at the addresses it lives at - the Dylan IDE reads its Application Nub's runtime
 * globals that way. The child writes a magic long through ApplZone into its zone record; the launcher finds that record with
 * GetProcessInformation (processLocation), reads the magic there and answers with another one, which ends the child.
 * Low memory stays each program's own (CurApName, ApplZone).
 */
public class App68kSharedSpaceTest {
	/** 40 bytes above A5, 2048 below, one jump table entry. */
	static byte[] code0(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.l(40).l(2048).l(8).l(32);
		a.w(0x0000,0x3f3c,0x0001,0xa9f0);
		return a.assemble();
	}
	static void initToolbox(Mini68kAssembler a){a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);}
	static void waitNextEvent(Mini68kAssembler a){a.w(0x4267,0x3f3c,0xffff,0x486d,0xfd44,0x2f3c,0x0000,0x0001,0x42a7,0xa860,0x4a1f);} // WaitNextEvent(everyEvent, -700(A5), 1, nil)

	static byte[] launcherCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		initToolbox(a);
		// FSMakeFSSpec(0, 0, "SharedChild", -1024(A5))
		a.w(0x554f,0x4267,0x42a7);a.peaPc("name");a.w(0x486d,0xfc00,0x303c,0x0001,0xaa52,0x544f);
		// LaunchParamBlockRec at -900(A5): 'LC', extendedBlockLen 32, launchContinue + launchNoFileFlags, launchAppSpec, no parameters
		a.w(0x41ed,0xfc7c,0x4290,0x4268,0x0004,0x317c,0x4c43,0x0006,0x217c,0x0000,0x0020,0x0008,0x4268,0x000c,0x317c,0xc000,0x000e);
		a.w(0x43ed,0xfc00,0x2149,0x0010,0x42a8,0x0028);
		a.w(0xa9f2,0x3b40,0xfdb0);              // _LaunchApplication; D0 -> -592(A5)
		a.label("loop");
		waitNextEvent(a);
		// ProcessInfoRec at -800(A5): length 60, no name, no spec
		a.w(0x41ed,0xfce0,0x20bc,0x0000,0x003c,0x42a8,0x0004,0x42a8,0x0038);
		// GetProcessInformation(-880(A5) = the launched program's PSN, -800(A5))
		a.w(0x554f,0x486d,0xfc90,0x486d,0xfce0,0x3f3c,0x003a,0xa88f,0x3b5f,0xfdb2);
		a.w(0x206d,0xfcfc,0x2b48,0xfdac);       // processLocation -> A0, -596(A5)
		a.w(0x2b68,0x002c,0xfda8);              // its zone record's sparePtr -> -600(A5)
		a.w(0x0cad,0xc0de,0xface,0xfda8);a.branch(0x66,"loop"); // until the child's magic is there
		a.w(0x217c,0x600d,0xf00d,0x0030);       // answer in the child's allocPtr
		a.w(0xa9f4);
		a.label("name");a.pstr("SharedChild");
		return a.assemble();
	}
	static byte[] childCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		initToolbox(a);
		a.w(0x2078,0x02aa,0x217c,0xc0de,0xface,0x002c); // ApplZone->sparePtr := $C0DEFACE
		a.w(0x2b7c,0x5eed,0x1234,0xfff0);       // -16(A5) := $5EED1234
		a.label("loop");
		waitNextEvent(a);
		a.w(0x2078,0x02aa,0x0ca8,0x600d,0xf00d,0x0030);a.branch(0x66,"loop"); // until the launcher wrote ApplZone->allocPtr
		a.w(0xa9f4);
		return a.assemble();
	}
	static File app(File dir,String name,byte[] code,boolean lisp) throws Exception {
		File f=new File(dir,name);f.delete();ResourceFile68k rf=new ResourceFile68k(f);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,(byte)0x80,0,4,0,0,0,4,0,0}));
		if(lisp)rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CCL2"),0,null,0,new byte[4])); // an MCL saved application
		rf.write();
		byte[] info=new byte[16];System.arraycopy("APPLHZad".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,info,0,8);FinderInfo68k.write(f,info);
		return f;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-shared-space-test");dir.mkdirs();
		app(dir,"SharedChild",childCode(),false);
		File launcher=app(dir,"SharedLauncher",launcherCode(),true);
		MacApp68k p=MacApp68k.launch(launcher,null),c=null;
		for(long end=System.currentTimeMillis()+30000;!p.finished&&System.currentTimeMillis()<end;){ // the child runs until the launcher has answered
			if(c==null)for(MacApp68k a:MacApp68k.runningApplications())if(a!=p&&a.name.equals("SharedChild"))c=a;
			Thread.sleep(20);}
		if(!p.finished)throw new AssertionError("the launcher never read the launched program's magic through processLocation");
		M68kMemory pm=p.toolbox.memory;int pa5=pm.readLong(0x904);
		if((short)pm.readWord(pa5-592)!=0)throw new AssertionError("LaunchApplication: "+(short)pm.readWord(pa5-592));
		if((short)pm.readWord(pa5-590)!=0)throw new AssertionError("GetProcessInformation: "+(short)pm.readWord(pa5-590));
		if(c==null)throw new AssertionError("no SharedChild process");
		c.thread.join(30000);
		if(!c.finished)throw new AssertionError("the launched program never saw the launcher's answer in its own zone record");
		M68kMemory cm=c.memory;
		if(cm.raw()!=pm.raw())throw new AssertionError("the two programs do not share their bytes");
		int base=cm.partitionBase();
		if(base<pm.romBase()+M68kMemory.ROM_SIZE)throw new AssertionError(String.format("partition at $%X inside the launcher's memory",base));
		if(pm.readLong(pa5-596)!=base)throw new AssertionError(String.format("processLocation $%08X, partition $%08X",pm.readLong(pa5-596),base));
		if(cm.readLong(0x2aa)!=base||pm.readLong(0x2aa)!=Toolbox68k.APPL_ZONE)throw new AssertionError(String.format("ApplZone: launcher $%X, child $%X",pm.readLong(0x2aa),cm.readLong(0x2aa)));
		if(c.a5<base||pm.readLong(c.a5-16)!=0x5eed1234)throw new AssertionError(String.format("the child's A5 world ($%X) seen from the launcher: $%08X",c.a5,pm.readLong(c.a5-16)));
		String pn=new String(pm.readBytes(0x911,pm.readByte(0x910)),"ISO-8859-1"),cn=new String(cm.readBytes(0x911,cm.readByte(0x910)),"ISO-8859-1");
		if(!pn.equals("SharedLauncher")||!cn.equals("SharedChild"))throw new AssertionError("CurApName: \""+pn+"\" / \""+cn+"\" (low memory must stay each program's own)");
		System.out.println("68K shared address space launch test passed.");
		System.exit(0);
	}
}
