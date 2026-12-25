import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Programs of a PowerMacintosh 6500's Mac OS 9.1 disk, run on that disk's own System Folder (Nov 8 2026):
 * <ul>
 * <li>Gestalt 'thds' carries bit 5 (Thread Manager 2.1.5 and later) and, on a Power Mac, ThreadsLib's bit 2 from the start: the
 * QuickTime MPEG Extension posted "did not load. It requires the ThreadManager extension" while QuickTime registered it.</li>
 * <li>FSVarsPtr ($BB8) points at a block whose length word is at least $B66: Disk First Aid 8.6 read address 0 and said it was
 * "incompatible with this version of Mac OS".</li>
 * <li>The native Internet Config component reports version 2.0.7: Internet Config 1.3's application refused 1.0.1 with "(-4)".</li>
 * <li>SoundLib's GetAlertBeepResID / SetAlertBeepResID (XPRAM $7C): SimpleSound jumped to their NIL TVectors.</li>
 * <li>OTOpenAppleTalkServices fails with kOTNotFoundErr, as with AppleTalk inactive: HP LaserJet Utility called the NIL import.</li>
 * <li>An alias to a volume that is not mounted (the Mac's old disk name) is looked for on the startup disk, the copied disk:
 * Photoshop 3.0 stopped with "Could not initialize Photoshop because File not found".</li>
 * <li>The Contextual Menu Extension's INIT and the Open Transport extension's libraries stay out: the INIT's trap patch called the
 * native ContextualMenu library, which called the trap (StackOverflowError in Sherlock 2, the Office 2001 programs, Script
 * Editor); OTATalkClientLib bound to private kernel functions that do not exist here.</li>
 * </ul>
 */
public class App68kPowerMac6500Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-pm6500-test").toFile();
		System.setProperty("user.home",root.getPath());
		System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("thds"))PpcCarbonHarness.run("qdappPm6500Thds",App68kPowerMac6500Test::threadManager);
		if(only.isEmpty()||only.equals("fsvars"))PpcCarbonHarness.run("qdappPm6500FsVars",App68kPowerMac6500Test::fsVars);
		if(only.isEmpty()||only.equals("icversion"))PpcCarbonHarness.run("qdappPm6500Ic",App68kPowerMac6500Test::internetConfigVersion);
		if(only.isEmpty()||only.equals("alertbeep"))PpcCarbonHarness.run("qdappPm6500Beep",App68kPowerMac6500Test::alertBeep);
		if(only.isEmpty()||only.equals("appletalk"))PpcCarbonHarness.run("qdappPm6500ATalk",App68kPowerMac6500Test::appleTalkServices);
		if(only.isEmpty()||only.equals("alias"))PpcCarbonHarness.run("qdappPm6500Alias",App68kPowerMac6500Test::oldDiskAlias);
		if(only.isEmpty()||only.equals("files"))extensionFiles(root);
		System.out.println("App68kPowerMac6500Test passed");
		System.exit(0);
	}

	static void threadManager(PpcCarbonHarness h) throws Exception {
		int out=h.alloc(4);
		h.eq("Gestalt thds",0,(short)h.call("Gestalt",0x74686473,out));
		int v=h.readLong(out);
		h.check("thds bits 0, 1 and 5 (Thread Manager 2.1.5): $"+Integer.toHexString(v),(v&0x23)==0x23);
		h.check("thds bit 2: ThreadsLib on a Power Mac: $"+Integer.toHexString(v),(v&0x04)!=0);
	}

	static void fsVars(PpcCarbonHarness h) throws Exception {
		int fsVars=h.readLong(0xbb8);
		h.check("FSVarsPtr is set",fsVars!=0);
		h.check("FSVars length at least $B66 (Disk First Aid 8.6): $"+Integer.toHexString(h.readWord(fsVars)),h.readWord(fsVars)>=0xb66);
	}

	static void internetConfigVersion(PpcCarbonHarness h) throws Exception {
		int ci=h.alloc(4);
		h.eq("OpenADefaultComponent PREF/ICAp",0,(short)h.call("OpenADefaultComponent",0x50524546,0x49434170,ci));
		h.eq("GetComponentVersion: Mac OS 9.1's Internet Config 2.0.7",0x00020007,h.call("GetComponentVersion",h.readLong(ci)));
		h.call("CloseComponent",h.readLong(ci));
	}

	static void alertBeep(PpcCarbonHarness h) throws Exception {
		int id=h.alloc(2);
		h.memory.writeWord(id,0x1234);h.eq("SetAlertBeepResID",0,(short)h.call("SetAlertBeepResID",id));
		h.memory.writeWord(id,0);h.eq("GetAlertBeepResID",0,(short)h.call("GetAlertBeepResID",id));
		h.eq("the ID comes back",0x1234,h.readWord(id));
	}

	static void appleTalkServices(PpcCarbonHarness h) throws Exception {
		h.call("InitOpenTransport");
		int cfig=h.call("OTCreateConfiguration",h.cstr("ddp"));
		int err=h.alloc(4);h.memory.writeLong(err,0);
		h.eq("no AppleTalk services provider",0,h.call("OTOpenAppleTalkServicesPriv",cfig,0,err,0));
		h.eq("kOTNotFoundErr",-3201,h.readLong(err));
		h.eq("OTATalkGetMyZone on no provider: kOTBadReferenceErr",-3153,h.call("OTATalkGetMyZone",0,0));
	}

	/** An alias record (IM: More Macintosh Toolbox, Alias Manager) made on another Mac: volume {@code volume}, the target's parent ID and name, and a full path record when {@code path} is given. */
	static byte[] alias(String volume,int kind,int parentId,String name,String path){
		byte[] p=path==null?new byte[0]:path.getBytes(StandardCharsets.ISO_8859_1);
		int size=0x96+(p.length>0?4+p.length+(p.length&1):0)+4;
		byte[] a=new byte[size];
		a[4]=(byte)(size>>8);a[5]=(byte)size;a[7]=2;a[9]=(byte)kind;
		byte[] v=volume.getBytes(StandardCharsets.ISO_8859_1);a[10]=(byte)v.length;System.arraycopy(v,0,a,11,v.length);
		a[0x26]=(byte)0xb7;a[0x27]=0x46;a[0x28]=(byte)0x9e;a[0x29]=0x4b;a[0x2a]='B';a[0x2b]='D';
		a[0x2e]=(byte)(parentId>>24);a[0x2f]=(byte)(parentId>>16);a[0x30]=(byte)(parentId>>8);a[0x31]=(byte)parentId;
		byte[] n=name.getBytes(StandardCharsets.ISO_8859_1);a[0x32]=(byte)n.length;System.arraycopy(n,0,a,0x33,n.length);
		a[0x82]=(byte)0xff;a[0x83]=(byte)0xff;a[0x84]=(byte)0xff;a[0x85]=(byte)0xff;
		int at=0x96;
		if(p.length>0){a[at+1]=2;a[at+2]=(byte)(p.length>>8);a[at+3]=(byte)p.length;System.arraycopy(p,0,a,at+4,p.length);at+=4+p.length+(p.length&1);}
		a[at]=(byte)0xff;a[at+1]=(byte)0xff;
		return a;
	}
	static int resolve(PpcCarbonHarness h,byte[] alias,int spec) throws Exception {
		int handle=h.call("NewHandle",alias.length);h.memory.load(h.readLong(handle),alias);
		int changed=h.alloc(2);
		return (short)h.call("ResolveAlias",0,handle,spec,changed);
	}
	static void oldDiskAlias(PpcCarbonHarness h) throws Exception {
		File boot=FileSystem68k.bootVolumeDirectory();
		File plugins=new File(new File(boot,"Old Program"),"Plug-ins");plugins.mkdirs();
		int spec=h.alloc(70);
		h.eq("a folder on the old disk's name, found on the startup disk",0,resolve(h,alias("hard drive",1,0x1f2,"Plug-ins","hard drive:Old Program:Plug-ins"),spec));
		h.eq("its name",plugins.getName(),h.readP(spec+6));
		h.eq("nothing of that name on the startup disk",-43,resolve(h,alias("hard drive",1,0x1f2,"Missing","hard drive:Old Program:Missing"),spec));
		h.eq("the old disk itself (a scratch disk): the startup disk",0,resolve(h,alias("hard drive",1,1,"hard drive",null),spec));
		h.eq("parent of a volume",1,h.readLong(spec+2));
	}

	static void extensionFiles(File root) throws Exception {
		File cm=new File(root,"Contextual Menu Extension");Files.write(cm.toPath(),new byte[0]);
		FinderInfo68k.write(cm,new byte[]{'I','N','I','T','c','m','n','u',0,0,0,0,0,0,0,0});
		if(!Extensions68k.isContextualMenuExtension(cm))throw new AssertionError("INIT/cmnu is the Contextual Menu Extension");
		File ot=new File(root,"Open Transport");Files.write(ot.toPath(),new byte[0]);
		FinderInfo68k.write(ot,new byte[]{'o','t','s','l','o','t','a','n',0,0,0,0,0,0,0,0});
		if(!PpcRuntime.isOpenTransportFile(ot))throw new AssertionError("otsl/otan is Open Transport's");
		File other=new File(root,"Other");Files.write(other.toPath(),new byte[0]);
		FinderInfo68k.write(other,new byte[]{'I','N','I','T','Q','D','3','D',0,0,0,0,0,0,0,0});
		if(Extensions68k.isContextualMenuExtension(other)||PpcRuntime.isOpenTransportFile(other))throw new AssertionError("another extension");
	}
}
