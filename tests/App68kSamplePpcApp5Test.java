import java.io.File;
import java.nio.file.Files;

/**
 * Behaviours the SampleMacPPCApp5 programs needed (Oct 27 2026), in one program:
 * - the PPC Toolbox opens and closes ports of this machine; an asynchronous PPCInform waits until its port closes (tn3270's
 *   debugger port: "unable to open a port");
 * - InitMenus leaves the menu bar definition's data in MBSaveLoc (the Mercutio MDEF stopped on a NIL handle);
 * - HSetVol with a folder name and a directory ID makes that folder the default (Alpha restores its folder so); with directory 0,
 *   the folder of that name in the default directory (NASCAR Racing goes into its SOUND folder so);
 * - GetPictureFileHeader answers a PICT file's frame and its extended header (AntiAlias sized an empty window);
 * - a MIDI movie import component 'eat ' 'Midi' of manufacturer 'musi' is there (All Midi beeped and quit);
 * - SCSetInfo(scProgressProcType, -1) asks for the default progress proc (All JPEG read memory at $FFFFFFFF);
 * - SizeWindow and MoveWindow leave a zoomDocProc window's userState as the program wrote it (ChemDraw moves its window there);
 * - a window wholly left of and above the screen stays out of sight (Battle Planets' window at -1000,-1000);
 * - the virtual Extensions folder has an Internet Config Extension and Internet Config has its default file mappings (Anarchie).
 * Run with a display.
 */
public class App68kSamplePpcApp5Test {
	// A5-relative globals
	static final int DIR_BY_NAME=-0x1f4,OPEN_PB=-0x1f0,INFORM_PB=-0x1b0,VOL_PB=-0x168,FILE_PB=-0x120,FRAME=-0xc8,HEADER=-0xc0,WIN=-0x8c,FOUND=-0x88,CI=-0x84,
		SC_RESULT=-0x80,HEADER_ERR=-0x7c,OPEN_ERR=-0x7a,INFORM_ERR=-0x78,CLOSE_ERR=-0x76,DIR_BEFORE=-0x74,DIR_AFTER=-0x70,USER_AFTER_SIZE=-0x6c,
		USER_AFTER_MOVE=-0x64,FAR_WIN=-0x5c,DONE=-0x58,PICT_REF=-0x56,EVENT=-0x50;

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		// PPCOpen(OPEN_PB): serviceType realTime, portName = portRec; PPCInform async on that port; PPCClose
		a.w(0x41ed,OPEN_PB&0xffff,0x117c,0x0001,0x002c);a.leaPc("portRec",1);a.w(0x2149,0x002e);
		a.w(0x7001,0xa0dd,0x3b40,OPEN_ERR&0xffff);
		a.w(0x41ed,INFORM_PB&0xffff,0x316d,(OPEN_PB+38)&0xffff,0x0026,0x7003,0xa4dd,0x3b40,INFORM_ERR&0xffff);
		a.w(0x41ed,OPEN_PB&0xffff,0x7009,0xa0dd,0x3b40,CLOSE_ERR&0xffff);
		// PBHGetVol; PBHSetVol("Sub", its volume, its directory); PBHGetVol again
		a.w(0x41ed,VOL_PB&0xffff,0xa214,0x2b68,0x0030,DIR_BEFORE&0xffff);
		a.leaPc("subName",1);a.w(0x2149,0x0012,0x3168,0x0020,0x0016,0xa215);
		a.w(0x42a8,0x0012,0xa214,0x2b68,0x0030,DIR_AFTER&0xffff);
		// PBHSetVol(NIL, its volume, the program's folder); PBHSetVol("Sub", 0, 0); PBHGetVol
		a.w(0x216d,DIR_BEFORE&0xffff,0x0030,0x3168,0x0020,0x0016,0xa215);
		a.leaPc("subName",1);a.w(0x2149,0x0012,0x4268,0x0016,0x42a8,0x0030,0xa215);
		a.w(0x42a8,0x0012,0xa214,0x2b68,0x0030,DIR_BY_NAME&0xffff);
		// PBHOpen("P.pict" in the program's folder), GetPictureFileHeader(refNum, &frame, &header)
		a.w(0x41ed,FILE_PB&0xffff);a.leaPc("pictName",1);a.w(0x2149,0x0012,0x316d,(VOL_PB+32)&0xffff,0x0016,0x117c,0x0001,0x001b,0x216d,DIR_BEFORE&0xffff,0x0030,0xa200);
		a.w(0x3b68,0x0018,PICT_REF&0xffff);
		a.w(0x4267,0x3f2d,PICT_REF&0xffff,0x486d,FRAME&0xffff,0x486d,HEADER&0xffff,0x7028,0xaaa3,0x3b5f,HEADER_ERR&0xffff);
		// FindNextComponent(0, {'eat ', 'Midi', 'musi'})
		a.w(0x42a7,0x42a7);a.peaPc("desc");a.w(0x7004,0xa82a,0x2b5f,FOUND&0xffff);
		// OpenDefaultComponent('scdi', 'imag'); SCSetInfo(ci, scProgressProcType, (void *)-1)
		a.w(0x42a7,0x2f3c,0x7363,0x6469,0x2f3c,0x696d,0x6167,0x7021,0xa82a,0x2b5f,CI&0xffff);
		a.w(0x42a7,0x2f2d,CI&0xffff,0x2f3c,0x7072,0x6f67,0x2f3c,0xffff,0xffff,0x2f3c,0x0008,0x0016,0x7000,0xa82a,0x2b5f,SC_RESULT&0xffff);
		// a hidden zoomDocProc window; userState := 40,50-140,250; SizeWindow(180, 90); MoveWindow(70, 60): userState read after each
		a.w(0x598f,0x42a7);a.peaPc("zoomBounds");a.peaPc("zoomTitle");
		a.w(0x4267,0x3f3c,0x0008,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913,0x2b5f,WIN&0xffff);
		a.w(0x206d,WIN&0xffff,0x2068,0x0082,0x2050,0x20bc,0x0028,0x0032,0x217c,0x008c,0x00fa,0x0004);
		a.w(0x2f2d,WIN&0xffff,0x3f3c,180,0x3f3c,90,0x3f3c,0x0100,0xa91d);
		a.w(0x206d,WIN&0xffff,0x2068,0x0082,0x2050,0x2b50,USER_AFTER_SIZE&0xffff,0x2b68,0x0004,(USER_AFTER_SIZE+4)&0xffff);
		a.w(0x2f2d,WIN&0xffff,0x3f3c,70,0x3f3c,60,0x4267,0xa91b);
		a.w(0x206d,WIN&0xffff,0x2068,0x0082,0x2050,0x2b50,USER_AFTER_MOVE&0xffff,0x2b68,0x0004,(USER_AFTER_MOVE+4)&0xffff);
		// a visible window at -1000,-1000
		a.w(0x598f,0x42a7);a.peaPc("farBounds");a.peaPc("farTitle");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913,0x2b5f,FAR_WIN&0xffff);
		a.w(0x3b7c,0x0001,DONE&0xffff);       // MOVE.W #1,DONE(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,EVENT&0xffff,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f); // WaitNextEvent(everyEvent,&event,10,nil)
		a.branch(0x60,"loop");
		// PPCPortRec: nameScript, Str32 name, portKindSelector ppcByCreatorAndType at $24, creator and type
		a.label("portRec");
		byte[] rec=new byte[0x2e];byte[] name="HZ test port".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
		rec[2]=(byte)name.length;System.arraycopy(name,0,rec,3,name.length);rec[0x25]=1;
		System.arraycopy("HZtsHZpt".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1),0,rec,0x26,8);
		a.bytes(rec);
		a.label("subName");a.pstr("Sub");
		a.label("pictName");a.pstr("P.pict");
		a.label("desc");a.w(0x6561,0x7420,0x4d69,0x6469,0x6d75,0x7369,0,0,0,0);
		a.label("zoomBounds");a.w(60,60,160,260);
		a.label("zoomTitle");a.pstr("Zoom");
		a.label("farBounds");a.w(-1000,-1000,-800,-800);
		a.label("farTitle");a.pstr("Far");
		return a.assemble();
	}

	/** An extended version 2 PICT file: 512-byte header, frame 0,0-100,100, 144 dpi, source rectangle 0,0-200,200. */
	static byte[] pictureFile(){
		int[] words={0,0,0,100,100, 0x0011,0x02ff, 0x0c00,0xfffe,0x0000,0x0090,0x0000,0x0090,0x0000,0,0,200,200,0,0, 0x00ff};
		byte[] b=new byte[512+words.length*2];
		for(int i=0;i<words.length;i++){b[512+2*i]=(byte)(words[i]>>8);b[512+2*i+1]=(byte)words[i];}
		int size=words.length*2;b[512]=(byte)(size>>8);b[513]=(byte)size;
		return b;
	}

	static int s2(MacApp68k p,int at) throws Exception {return (short)p.memory.readWord(at);}

	public static void main(String[] args) throws Exception {
		Class.forName("PCARD");MacAppHost.virtualScreen=null;MacAppHost.screenScale=DisplayZoom.ONE;
		// Internet Config's default file mappings, which Anarchie 1.6 requires (a .hqx is BinHex text for StuffIt Expander)
		java.util.List<PpcInternetConfig.Entry> mappings=PpcInternetConfig.entries(PpcInternetConfig.defaults("Mapping"));
		PpcInternetConfig.Entry hqx=PpcInternetConfig.byFilename(mappings,"x.sit.hqx");
		if(mappings.size()<20||hqx==null||hqx.type!=0x54455854||hqx.creator!=0x53495478)throw new AssertionError("Internet Config's default mappings: "+mappings.size()+", .hqx "+(hqx==null?"missing":Integer.toHexString(hqx.type)));
		System.out.println("Internet Config default mappings: "+mappings.size()+" (.hqx '"+hqx.strings[3]+"')");

		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test-ppcapp5");dir.mkdirs();
		File sub=new File(dir,"Sub");sub.mkdirs();
		Files.write(new File(dir,"P.pict").toPath(),pictureFile());
		File file=new File(dir,"SamplePpcApp5App");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,(byte)0x80,0,0x20,0,0,0,0x10,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+15000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.memory.readWord(process.a5+DONE)!=1))Thread.sleep(50);
		if(process.finished||process.memory.readWord(process.a5+DONE)!=1)throw new AssertionError("the program did not get through: "+process.exitMessage);
		int a5=process.a5;

		if(process.memory.readLong(0xb5c)==0)throw new AssertionError("InitMenus left MBSaveLoc NIL");
		int openErr=s2(process,a5+OPEN_ERR),informErr=s2(process,a5+INFORM_ERR),closeErr=s2(process,a5+CLOSE_ERR),port=s2(process,a5+OPEN_PB+38),informResult=s2(process,a5+INFORM_PB+16);
		System.out.println("PPC Toolbox: PPCOpen "+openErr+" (port "+port+"), PPCInform "+informErr+", PPCClose "+closeErr+", the inform's ioResult "+informResult);
		if(openErr!=0||port<=0)throw new AssertionError("PPCOpen failed: "+openErr);
		if(informErr!=0||closeErr!=0)throw new AssertionError("PPCInform/PPCClose: "+informErr+"/"+closeErr);
		if(informResult!=-916)throw new AssertionError("a pending PPCInform should end with portClosedErr when its port closes: "+informResult);

		int before=process.memory.readLong(a5+DIR_BEFORE),after=process.memory.readLong(a5+DIR_AFTER);
		int expected=process.toolbox.files.directoryIdFor(sub),home=process.toolbox.files.directoryIdFor(dir);
		System.out.println("HSetVol(\"Sub\", dirID "+before+"): default directory "+after+" (Sub is "+expected+")");
		if(before!=home)throw new AssertionError("the default directory at launch is "+before+", not the program's folder "+home);
		if(after!=expected)throw new AssertionError("HSetVol with a folder name and a directory ID did not make that folder the default: "+after);
		int byName=process.memory.readLong(a5+DIR_BY_NAME);
		System.out.println("HSetVol(\"Sub\", 0, 0) from the program's folder: default directory "+byName);
		if(byName!=expected)throw new AssertionError("HSetVol with a folder name and no directory should make that folder in the default directory the default (NASCAR Racing): "+byName);

		int headerErr=s2(process,a5+HEADER_ERR);
		int[] frame={s2(process,a5+FRAME),s2(process,a5+FRAME+2),s2(process,a5+FRAME+4),s2(process,a5+FRAME+6)};
		int[] src={s2(process,a5+HEADER),s2(process,a5+HEADER+2),s2(process,a5+HEADER+4),s2(process,a5+HEADER+6)};
		int hRes=process.memory.readLong(a5+HEADER+8),version=s2(process,a5+HEADER+16);
		System.out.println("GetPictureFileHeader "+headerErr+": frame "+java.util.Arrays.toString(frame)+", srcRect "+java.util.Arrays.toString(src)+", hRes $"+Integer.toHexString(hRes)+", version "+version);
		if(headerErr!=0||frame[2]!=100||frame[3]!=100||src[2]!=200||src[3]!=200||hRes!=0x00900000||version!=-2)throw new AssertionError("GetPictureFileHeader answered wrongly");

		if(process.memory.readLong(a5+FOUND)==0)throw new AssertionError("no 'eat ' 'Midi' 'musi' movie import component");
		int ci=process.memory.readLong(a5+CI),scResult=process.memory.readLong(a5+SC_RESULT);
		System.out.println("Standard Compression instance $"+Integer.toHexString(ci)+": SCSetInfo(scProgressProcType, -1) -> "+scResult);
		if(ci==0||scResult!=0)throw new AssertionError("SCSetInfo with the default progress proc failed: "+scResult);

		int[] afterSize={s2(process,a5+USER_AFTER_SIZE),s2(process,a5+USER_AFTER_SIZE+2),s2(process,a5+USER_AFTER_SIZE+4),s2(process,a5+USER_AFTER_SIZE+6)};
		int[] afterMove={s2(process,a5+USER_AFTER_MOVE),s2(process,a5+USER_AFTER_MOVE+2),s2(process,a5+USER_AFTER_MOVE+4),s2(process,a5+USER_AFTER_MOVE+6)};
		System.out.println("userState after SizeWindow "+java.util.Arrays.toString(afterSize)+", after MoveWindow "+java.util.Arrays.toString(afterMove));
		int[] written={40,50,140,250};
		if(!java.util.Arrays.equals(afterSize,written)||!java.util.Arrays.equals(afterMove,written))throw new AssertionError("SizeWindow/MoveWindow rewrote the program's userState");

		Thread.sleep(1500);
		if(App68kOutOfSightWindowTest.shown(MacAppHost.of(process),process.memory.readLong(a5+FAR_WIN)))throw new AssertionError("a window at -1000,-1000 should stay out of sight");

		File stub=new File(new File(process.toolbox.files.systemFolder,"Extensions"),"Internet Config Extension");
		if(!stub.isFile()||!"INITICAp".equals(new String(FinderInfo68k.read(stub),0,8,java.nio.charset.StandardCharsets.ISO_8859_1)))throw new AssertionError("no Internet Config Extension in the Extensions folder");
		System.out.println("68K SampleMacPPCApp5 test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
