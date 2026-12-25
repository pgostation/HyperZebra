import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;

/**
 * What the externals of Dartmouth XCMD's 4.0.3 (SampleHyperCardStacks2, checked Oct 18 2026) need from the XCMD layer: the
 * System file has a file control block (SystemFolder XFCN: "Error -51"), HyperCard's dialogs are found by name (Password:
 * DLOG "Ask", "Error -192"), IULDateString takes its DateForm as a Pascal byte (ConvertDate's "long date" came out abbreviated),
 * a dot date is year.month.day (KanjiTalk's short date: "26.10.18" was month 26), key-ups are posted only when SysEvtMask asks
 * for them (Password's filter took the key-up of the Return that closed the previous dialog and ended at once), CurrentA5 names
 * the external's A5 world (screenBits for dialog placement: TDWindow's window went to -10,0), styled field text goes through
 * GetFieldTE/SetFieldTE records with their runs, the driver's draft text calls print (TextStream: nothing came out), a kept VM
 * handed to another stack takes that stack's resources (RInstall after Install's pop card: "Error -192"), a closed stack's
 * externals stay callable for its handler still running (ResInStack: "isresourceがわかりません"), and an external's menu in
 * HyperCard's bar follows its MenuHandle (MenuHandler's Mark). Headless; the externals and stacks are made here.
 */
public class App68kDartmouthXcmdTest {
	private static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		// a short prefix: the folder's name (prefix + up to 20 random digits) stays within HFS's 31 bytes, so the path an external
		// builds folder by folder is the long name (a 32-byte name comes back in its short "#ID" form and the comparison failed now and then)
		File dir=Files.createTempDirectory("hz-dm").toFile().getCanonicalFile();
		try{
			OStack stack=stackIn(new File(dir,"A"),"A");
			systemFileControlBlock(stack);
			externalStackPathIsTheLongName(dir);
			scriptOpenFilesInFcbTable(dir);
			hyperCardDialogsByName(stack);
			longDateForm(stack);
			dotDates();
			keyUpsMasked(stack);
			currentA5(stack);
			styledFieldText(stack);
			draftPrinting(stack);
			handedOnVmUsesNewStack(dir);
			closedStackExternals(dir);
			externalMenuFollowsHandle();
		}finally{deleteTree(dir);}
		System.out.println("App68kDartmouthXcmdTest passed");
		System.exit(0);
	}

	static OStack stackIn(File dir,String name){
		dir.mkdirs();
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();stack.name=name;
		stack.legacyTextEncoding=StackTextEncoding.ROMAN;stack.width=16;stack.height=8;
		return stack;
	}

	/** An external's VM for {@code stack}, its Toolbox set up (low memory, the resource chain) by a first trap. */
	private static Object[] vm(OStack stack) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount
		return new Object[]{memory,api,cpu};
	}

	/** PBGetFCBInfo of SysMap names "System" in the System Folder: SystemFolder finds the folder through it. */
	static void systemFileControlBlock(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int sysRef=(short)memory.readWord(0xa58);
		int pb=memory.allocate(128,2),name=memory.allocate(64,2);memory.fill(pb,128,0);
		memory.writeLong(pb+18,name);memory.writeWord(pb+24,sysRef);
		cpu.a[0]=pb;cpu.d[0]=8;api.handle(cpu,0xa260,0x1002); // PBGetFCBInfo
		check(memory.readWord(pb+16)==0,"PBGetFCBInfo of the System file's refNum: "+(short)memory.readWord(pb+16));
		check("System".equals(pascal(memory,name)),"the System file's name: "+pascal(memory,name));
		int parent=memory.readLong(pb+58),vRef=(short)memory.readWord(pb+52);
		int cat=memory.allocate(128,2),folder=memory.allocate(64,2);memory.fill(cat,128,0);
		memory.writeLong(cat+18,folder);memory.writeWord(cat+22,vRef);memory.writeWord(cat+28,-1);memory.writeLong(cat+48,parent);
		cpu.a[0]=cat;cpu.d[0]=9;api.handle(cpu,0xa260,0x1004); // PBGetCatInfo of its parent
		check(memory.readWord(cat+16)==0&&"System Folder".equals(pascal(memory,folder)),"the System file's folder: "+pascal(memory,folder));
	}

	/**
	 * The path an external builds for its stack - PBGetFCBInfo of the stack's resource file, then PBGetCatInfo up to the root, as
	 * ResInStack and IsResource do - is the one `the long name` names, volume first, so Install... knows its own stack ("Replace?").
	 * The stack's folder used to be a volume of its own there ("Long Name:Probe") while the long name was ":private:var:...".
	 */
	static void externalStackPathIsTheLongName(File dir) throws Exception {
		File folder=new File(dir,"Long Name");
		OStack stack=stackIn(new File(folder,"Probe.hzb"),"Probe");
		String longName=TTalk.macStackPath(stack.file.getPath());
		check(longName.equals(FileSystem68k.macPathOf(new File(folder,"Probe")))&&!longName.startsWith(":")&&longName.endsWith(":Long Name:Probe"),"the long name names the stack by its volume, without .hzb: "+longName);
		File home=new File(System.getProperty("user.home"));
		if(home.isDirectory())check("Home:Stacks:Game".equals(FileSystem68k.macPathOf(new File(home,"Stacks/Game"))),"a stack in the home folder is on \"Home\" (a path that fits a Str63 as on a Mac): "+FileSystem68k.macPathOf(new File(home,"Stacks/Game")));
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		cpu.a[7]=TOP-2;memory.writeWord(cpu.a[7],0);api.handle(cpu,0xa994,0x1010); // CurResFile: the stack's
		int ref=(short)memory.readWord(cpu.a[7]);
		int pb=memory.allocate(128,2),name=memory.allocate(256,2);memory.fill(pb,128,0);
		memory.writeLong(pb+18,name);memory.writeWord(pb+24,ref);
		cpu.a[0]=pb;cpu.d[0]=8;api.handle(cpu,0xa260,0x1012); // PBGetFCBInfo
		check(memory.readWord(pb+16)==0,"PBGetFCBInfo of the stack's resource file "+ref+": "+(short)memory.readWord(pb+16));
		String path=pascal(memory,name);int vRef=(short)memory.readWord(pb+52),parent=memory.readLong(pb+58);
		check("Probe".equals(path),"the stack's resource file is named as the stack, without .hzb: "+path);
		for(int depth=0;parent!=1;depth++){
			check(depth<64,"the folders end at the volume's root: "+path);
			memory.fill(pb,128,0);memory.writeLong(pb+18,name);memory.writeWord(pb+22,vRef);memory.writeWord(pb+28,-1);memory.writeLong(pb+48,parent);
			cpu.a[0]=pb;cpu.d[0]=9;api.handle(cpu,0xa260,0x1014); // PBGetCatInfo of the folder (ioFDirIndex -1)
			check(memory.readWord(pb+16)==0,"PBGetCatInfo of folder "+parent+" above "+path+": "+(short)memory.readWord(pb+16));
			path=pascal(memory,name)+":"+path;parent=memory.readLong(pb+100);
		}
		check(longName.equals(path),"the external's path for its stack is the long name: "+path+" (long name "+longName+")");
		// a full pathname taken off the long name finds its file whatever ioDirID holds, even a folder since deleted
		File gone=new File(folder,"Gone"),notes=new File(folder,"Notes");gone.mkdirs();Files.write(notes.toPath(),new byte[]{1,2,3});
		int err=catInfo(memory,api,cpu,pb,name,FileSystem68k.macPathOf(gone)+":",0);
		check(err==0,"PBGetCatInfo of a folder by the long name's form: "+err);int goneId=memory.readLong(pb+48);
		deleteTree(gone);
		check(catInfo(memory,api,cpu,pb,name,path.substring(0,path.lastIndexOf(':')+1)+"Notes",goneId)==0,"a full pathname with a deleted folder's ioDirID still finds the file");
		check(memory.readLong(pb+54)==3,"and it is that file: "+memory.readLong(pb+54));
		check(FileSystem68k.macPathOf(notes).equals(TTalk.scriptPath(notes)),"answer file hands the script the same form: "+TTalk.scriptPath(notes));
	}
	/**
	 * A file a script holds open (open file) is one of HyperCard's open forks: indexed PBGetFCBInfo lists it, its folders lead to
	 * the path HyperTalk names it by, and a closed one is gone. Import/Export Tools' OpenFiles XFCN (Nov 13 2026) did not see it,
	 * so the stack never closed its text file before reading it again and the first record was not imported.
	 */
	static void scriptOpenFilesInFcbTable(File dir) throws Exception {
		File folder=new File(dir,"Texts");folder.mkdirs();
		File text=new File(folder,"in2.txt");Files.write(text.toPath(),"a\tb\r".getBytes(StandardCharsets.ISO_8859_1));
		OStack stack=stackIn(new File(dir,"IE.hzb"),"IE");
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		OpenFile open=new OpenFile();open.path=text.getPath();open.raf=new java.io.RandomAccessFile(text,"rw");
		TTalk.openFileList.add(open);
		try{
			List<String> listed=fcbPaths(memory,api,cpu);
			check(listed.contains(TTalk.scriptPath(text)),"the script's open file is in the FCB table as "+TTalk.scriptPath(text)+": "+listed);
		}finally{TTalk.openFileList.remove(open);open.raf.close();}
		List<String> after=fcbPaths(memory,api,cpu);
		check(!after.contains(TTalk.scriptPath(text)),"closed, it is not: "+after);
	}
	/** Every open fork's full path, as OpenFiles builds it: indexed PBGetFCBInfo (any volume), then PBGetCatInfo up to the root */
	private static List<String> fcbPaths(M68kMemory memory,Mac68kApi api,M68kCpu cpu) throws Exception {
		List<String> out=new ArrayList<String>();
		int pb=memory.allocate(128,2),name=memory.allocate(256,2);
		for(int index=1;index<200;index++){
			memory.fill(pb,128,0);memory.writeLong(pb+18,name);memory.writeWord(pb+28,index);
			cpu.a[0]=pb;cpu.d[0]=8;api.handle(cpu,0xa260,0x1020); // PBGetFCBInfo, ioFCBIndx
			if(memory.readWord(pb+16)!=0)break;
			String path=pascal(memory,name);int vRef=(short)memory.readWord(pb+52),parent=memory.readLong(pb+58);
			int cat=memory.allocate(128,2);
			for(int depth=0;parent!=1&&depth<64;depth++){
				memory.fill(cat,128,0);memory.writeLong(cat+18,name);memory.writeWord(cat+22,vRef);memory.writeWord(cat+28,-1);memory.writeLong(cat+48,parent);
				cpu.a[0]=cat;cpu.d[0]=9;api.handle(cpu,0xa260,0x1022); // PBGetCatInfo of the folder
				if(memory.readWord(cat+16)!=0)break;
				path=pascal(memory,name)+":"+path;parent=memory.readLong(cat+100);
			}
			out.add(path);
		}
		return out;
	}
	/** PBGetCatInfo of {@code path} (ioFDirIndex 0, vRefNum 0) with {@code dirId} in ioDirID; its result code. */
	private static int catInfo(M68kMemory memory,Mac68kApi api,M68kCpu cpu,int pb,int name,String path,int dirId) throws Exception {
		byte[] b=path.getBytes(StandardCharsets.ISO_8859_1);
		memory.fill(pb,128,0);memory.writeByte(name,b.length);memory.load(name+1,b);
		memory.writeLong(pb+18,name);memory.writeLong(pb+48,dirId);
		cpu.a[0]=pb;cpu.d[0]=9;api.handle(cpu,0xa260,0x1016);
		return (short)memory.readWord(pb+16);
	}

	/** GetNamedResource('DLOG', 'Ask') finds HyperCard's ask dialog (ID 134, as in HyperCard 2.4). */
	static void hyperCardDialogsByName(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		for(String[] d:new String[][]{{"Ask","134"},{"Answer","135"}}){
			int h=namedResource(memory,api,cpu,"DLOG",d[0]);
			check(h!=0,"DLOG \""+d[0]+"\" is found by name");
			int id=memory.allocate(2,2),type=memory.allocate(4,2),name=memory.allocate(256,2);
			cpu.a[7]=TOP-16;memory.writeLong(cpu.a[7],name);memory.writeLong(cpu.a[7]+4,type);memory.writeLong(cpu.a[7]+8,id);memory.writeLong(cpu.a[7]+12,h);
			api.handle(cpu,0xa9a8,0x1006); // GetResInfo
			check(Integer.toString((short)memory.readWord(id)).equals(d[1]),"DLOG \""+d[0]+"\" has HyperCard's ID: "+(short)memory.readWord(id));
		}
	}

	private static int namedResource(M68kMemory memory,Mac68kApi api,M68kCpu cpu,String type,String name) throws Exception {
		int n=memory.allocate(256,2);byte[] b=name.getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(n,b.length);memory.load(n+1,b);
		cpu.a[7]=TOP-12;memory.writeLong(cpu.a[7],n);memory.writeLong(cpu.a[7]+4,ResourceFile68k.fourcc(type));memory.writeLong(cpu.a[7]+8,0);
		api.handle(cpu,0xa9a1,0x1008); // GetNamedResource
		return memory.readLong(cpu.a[7]);
	}

	/** IULDateString(VAR dateTime, longFlag, VAR result, intlParam) with longFlag pushed by Pascal (MOVE.B: the high byte). */
	static void longDateForm(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		long seconds=java.time.LocalDate.of(1959,5,14).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()+2_082_844_800L;
		int dateTime=memory.allocate(8,2);memory.writeLong(dateTime,(int)(seconds>>32));memory.writeLong(dateTime+4,(int)seconds);
		String[] expected={"5/14/59","Thursday, May 14, 1959","Thu, May 14, 1959"};
		for(int form=0;form<3;form++){
			int result=memory.allocate(256,2);
			cpu.a[7]=TOP-16;memory.writeWord(cpu.a[7],0x0014);memory.writeLong(cpu.a[7]+2,0);memory.writeLong(cpu.a[7]+6,result);memory.writeWord(cpu.a[7]+10,form<<8|0x55);memory.writeLong(cpu.a[7]+12,dateTime);
			api.handle(cpu,0xa9ed,0x100a); // _Pack6
			check(expected[form].equals(pascal(memory,result)),"IULDateString form "+form+": "+pascal(memory,result));
		}
	}

	/** String2Date: a dot date is year.month.day (HyperCard J's `the date` "26.10.18"), slashes stay month/day/year. */
	static void dotDates(){
		check(Arrays.equals(slice(Toolbox68k.parseDate("26.10.18")),new int[]{2026,10,18}),"26.10.18 is 18 October 2026: "+Arrays.toString(Toolbox68k.parseDate("26.10.18")));
		check(Arrays.equals(slice(Toolbox68k.parseDate("10/18/26")),new int[]{2026,10,18}),"10/18/26 is 18 October 2026");
		check(Arrays.equals(slice(Toolbox68k.parseDate("10.18.26")),new int[]{2026,10,18}),"10.18.26 cannot be y.m.d: m.d.y");
		check(Arrays.equals(slice(Toolbox68k.parseDate("95.12.23")),new int[]{1995,12,23}),"95.12.23 is 23 December 1995");
	}
	private static int[] slice(int[] r){return r==null?null:Arrays.copyOfRange(r,1,4);}

	/** SysEvtMask starts as every event but key-up; PostEvent of a type it leaves out answers evtNotEnb. */
	static void keyUpsMasked(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		check(memory.readWord(0x144)==0xffef,"SysEvtMask is everyEvent - keyUpMask: $"+Integer.toHexString(memory.readWord(0x144)));
		cpu.a[0]=4;cpu.d[0]=0x240d;api.handle(cpu,0xa02f,0x100c); // PostEvent(keyUp)
		check(cpu.d[0]==1,"a key-up is not posted: "+cpu.d[0]);
		cpu.a[0]=3;cpu.d[0]=0x240d;api.handle(cpu,0xa02f,0x100e); // PostEvent(keyDown)
		check(cpu.d[0]==0,"a key-down is posted: "+cpu.d[0]);
		memory.writeWord(0x144,0xffff); // SetEventMask(everyEvent): DeleteResFork does this to see its button's key-up
		cpu.a[0]=4;cpu.d[0]=0x240d;api.handle(cpu,0xa02f,0x1010);
		check(cpu.d[0]==0,"a key-up is posted once SysEvtMask asks for it: "+cpu.d[0]);
	}

	/** CurrentA5 is the A5 world an external runs with, and screenBits through it is the screen. */
	static void currentA5(OStack stack) throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x2038,0x0904,0x908d);         // MOVE.L $904.W,D0; SUB.L A5,D0
		returnD0(a);
		check("0".equals(run(stack,"CurA5",a)),"CurrentA5 = A5 in an external");
		a=new Mini68kAssembler(0);
		a.w(0x2078,0x0904,0x2050);         // MOVEA.L $904.W,A0; MOVEA.L (A0),A0: the QuickDraw globals (thePort's address)
		a.w(0x7000,0x3028,0xff92);         // MOVEQ #0,D0; MOVE.W -110(A0),D0: screenBits.bounds.right
		returnD0(a);
		String right=run(stack,"Screen",a);
		check(Integer.parseInt(right)>0,"screenBits through CurrentA5 is the screen: right "+right);
	}

	/** A styled TextEdit record for a field keeps its runs: GetFieldTE gives them, SetFieldTE reads them back. */
	static void styledFieldText(OStack stack) throws Exception {
		Object[] v=vm(stack);Mac68kApi api=(Mac68kApi)v[1];
		TextEdit68k te=api.application().textEdit;
		byte[] text="Type some styled text".getBytes(StandardCharsets.ISO_8859_1);
		List<int[]> runs=new ArrayList<int[]>();
		runs.add(new int[]{0,3,0,12});runs.add(new int[]{5,3,2,12});runs.add(new int[]{10,3,4,12});runs.add(new int[]{17,20,16,18});
		int h=te.createForStyledField(10,10,100,300,runs,text);
		List<int[]> back=te.styleRunsOf(h);
		check(back!=null&&back.size()==runs.size(),"the runs come back: "+(back==null?null:back.size()));
		for(int i=0;i<runs.size();i++)check(Arrays.equals(runs.get(i),back.get(i)),"run "+i+": "+Arrays.toString(back.get(i)));
		check(Arrays.equals(text,te.textOf(h)),"the styled record's text");
		check(te.styleRunsOf(te.createForField(10,10,100,300,3,12,0,text))==null,"a plain field's record has no runs");
	}

	/** PrCtlCall's draft text (iPrIOCtl lines, iPrDevCtl line feeds and lPrDocClose) makes a printed page. */
	static void draftPrinting(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int line=memory.allocate(64,2);byte[] b="TEXTSTREAM DRAFT LINE".getBytes(StandardCharsets.ISO_8859_1);memory.load(line,b);
		prCtl(memory,api,cpu,7,0x00010000,0);   // lPrReset
		prCtl(memory,api,cpu,7,0x00040000,0);   // lPrPageOpen
		for(int i=0;i<3;i++){
			prCtl(memory,api,cpu,5,line,b.length); // the line
			prCtl(memory,api,cpu,7,0x00030000,0); // carriage return
			prCtl(memory,api,cpu,7,0x0003ffff,0); // line feed (1/6 inch)
		}
		prCtl(memory,api,cpu,7,0x00020000,0);   // lPrPageEnd
		prCtl(memory,api,cpu,7,0x00050000,0);   // lPrDocClose
		List<BufferedImage> pages=api.application().print.lastPrinted;
		check(pages!=null&&pages.size()==1,"one page printed: "+(pages==null?null:pages.size()));
		BufferedImage page=pages.get(0);int ink=0;
		for(int y=0;y<page.getHeight()/4;y++)for(int x=0;x<page.getWidth();x++)if((page.getRGB(x,y)&0xff)<128)ink++;
		check(ink>200,"the lines are on the page: "+ink+" dark pixels");
	}
	private static void prCtl(M68kMemory memory,Mac68kApi api,M68kCpu cpu,int which,int l1,int l2) throws Exception {
		cpu.a[7]=TOP-18;memory.writeLong(cpu.a[7],0xa0000e00);memory.writeLong(cpu.a[7]+4,0);memory.writeLong(cpu.a[7]+8,l2);memory.writeLong(cpu.a[7]+12,l1);memory.writeWord(cpu.a[7]+16,which);
		api.handle(cpu,0xa8fd,0x1012); // _PrGlue: PrCtlCall
	}

	/** A VM handed to another stack (Xcmd68k.stackClosing) looks resources up in that stack, not in the one that closed. */
	static void handedOnVmUsesNewStack(File dir) throws Exception {
		OStack a=stackIn(new File(dir,"handA"),"handA"),b=stackIn(new File(dir,"handB"),"handB");
		Files.write(new File(a.file.getParentFile(),"ICON_128.data").toPath(),new byte[128]);a.rsrc.addResource(128,"ICON","inA","ICON_128.data");
		Files.write(new File(b.file.getParentFile(),"ICON_129.data").toPath(),new byte[128]);b.rsrc.addResource(129,"ICON","inB","ICON_129.data");
		Object[] v=vm(a);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		check(namedResource(memory,api,cpu,"ICON","inA")!=0,"the VM's own stack's ICON");
		api.rebindToStack(b);
		check(namedResource(memory,api,cpu,"ICON","inB")!=0,"after the hand-over the new stack's ICON is found");
		check(namedResource(memory,api,cpu,"ICON","inA")==0,"the closed stack's resources are gone from the chain");
	}

	/** A closed stack's externals stay with it for a handler of it still running (HyperCard keeps its resource fork in the path). */
	static void closedStackExternals(File dir) throws Exception {
		OStack a=stackIn(new File(dir,"closed"),"closed");
		a.rsrc.addXcmd(new Rsrc.xcmdClass("7508","function","IsResource","XFCN_68k_7508_IsResource.data","mac68k","10"));
		check(TXcmd.has68kExternal(a,"IsResource","function"),"the stack's XFCN");
		PCARD saved=PCARD.pc;
		try{
			PCARD.pc=new PCARD();HZ.setStack(stackIn(new File(dir,"current"),"current"));
			a.clean();
		}finally{PCARD.pc=saved;}
		check(a.rsrc==null,"clean() lets the resources go");
		check(TXcmd.has68kExternal(a,"isresource","function"),"the closed stack's XFCN is still found for its running handler");
	}

	/** An external's menu already in HyperCard's bar takes CheckItem/DisableItem and new items from its MenuHandle's state. */
	static void externalMenuFollowsHandle() throws Exception {
		java.lang.reflect.Method update=ExternalMenusUI.class.getDeclaredMethod("updateExternalMenu",JMenu.class,MenuModel68k.class);update.setAccessible(true);
		JMenu menu=new JMenu("Example");menu.add(new JMenuItem("Check"));menu.add(new JMenuItem("Test"));
		((JMenuItem)menu.getPopupMenu().getComponent(1)).putClientProperty("menuMessage","doTest");
		MenuModel68k model=menuModel(new String[]{"Check","Test"},new boolean[]{true,false},new boolean[]{true,false});
		update.invoke(null,menu,model);
		JMenuItem check=(JMenuItem)menu.getPopupMenu().getComponent(0),test=(JMenuItem)menu.getPopupMenu().getComponent(1);
		check(check instanceof JCheckBoxMenuItem&&((JCheckBoxMenuItem)check).isSelected(),"CheckItem shows in the bar");
		check(!test.isEnabled()&&"doTest".equals(test.getClientProperty("menuMessage")),"DisableItem shows, the script's menu message stays");
		update.invoke(null,menu,menuModel(new String[]{"Check","Test"},new boolean[]{true,true},new boolean[]{false,false}));
		check=(JMenuItem)menu.getPopupMenu().getComponent(0);
		check(!(check instanceof JCheckBoxMenuItem&&((JCheckBoxMenuItem)check).isSelected())&&((JMenuItem)menu.getPopupMenu().getComponent(1)).isEnabled(),"unchecked and enabled again");
		update.invoke(null,menu,menuModel(new String[]{"Check","Test","More"},new boolean[]{true,true,true},new boolean[]{false,false,false}));
		check(menu.getPopupMenu().getComponentCount()==3&&"More".equals(((JMenuItem)menu.getPopupMenu().getComponent(2)).getText()),"an appended item shows");
	}
	private static MenuModel68k menuModel(String[] texts,boolean[] enabled,boolean[] checked){
		MenuModel68k model=new MenuModel68k(200,"Example",true);
		for(int i=0;i<texts.length;i++){ItemModel68k item=new ItemModel68k();item.text=texts[i];item.enabled=enabled[i];item.checked=checked[i];model.items.add(item);}
		return model;
	}

	// ------------------------------------------------------------------ helpers

	/** Puts D0 as a decimal string into the external's return value (NumToStr, then PasToZero) and returns. */
	private static void returnD0(Mini68kAssembler a){
		a.w(0x206f,0x0004);                // MOVEA.L 4(SP),A0: paramPtr
		a.w(0x2140,0x0050);                // MOVE.L D0,inArgs[0](A0)
		a.leaPc("buf",1);a.w(0x2149,0x0054); // inArgs[1] = buf
		a.w(0x317c,0x000e,0x004c);         // request 14 NumToStr
		a.w(0x2268,0x0048,0x4e91);         // JSR (entryPoint)
		a.w(0x206f,0x0004);
		a.leaPc("buf",1);a.w(0x2149,0x0050); // inArgs[0] = buf
		a.w(0x317c,0x0007,0x004c);         // request 7 PasToZero
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);a.w(0x2168,0x0070,0x0042); // returnValue = outArgs[0]
		a.w(0x4e75);
		a.label("buf");for(int i=0;i<128;i++)a.w(0);
	}
	private static String run(OStack stack,String name,Mini68kAssembler a) throws Exception {
		File f=new File(stack.file.getParentFile(),"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),a.assemble());
		return Xcmd68k.execute(f,new String[0],StackTextEncoding.ROMAN,stack);
	}
	private static String pascal(M68kMemory memory,int p) throws Exception {int n=memory.readByte(p);return new String(memory.readBytes(p+1,n),StandardCharsets.ISO_8859_1);}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
