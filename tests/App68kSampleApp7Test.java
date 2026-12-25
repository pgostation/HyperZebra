import java.io.File;

/**
 * Behaviours the SampleMacPPCApp7 programs needed (Oct 28 2026), in one program:
 * - the Resource Manager's Toolbox routines leave the condition codes showing ResErr: `_Get1Resource; BNE.S fail` (the FORTRAN 1.1a2
 *   updater took every successful load for a failure and quit at once);
 * - Gestalt('a/ux') on a system without A/UX answers gestaltUnknownErr, -5550 (MacHTTP 2.2 accepts only that, and quit at once);
 * - GetCTable(33), the 1-bit gray table (JPEGView: "Couldn't find system color tables!").
 * Run with a display.
 */
public class App68kSampleApp7Test {
	// A5-relative globals
	static final int FLAG_MISSING=-0x10,FLAG_FOUND=-0x0e,AUX_ERR=-0x0c,GRAY=-0x0a,DONE=-0x06,EVENT=-0x50;

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		// ReleaseResource of a handle that is no resource (resNotFound): the condition codes after the trap; Get1Resource('CODE', 1) (this program's)
		a.w(0x2f3c,0x0000,0x0001,0xa9a3,0x40c0,0x3b40,FLAG_MISSING&0xffff);
		a.w(0x42a7,0x2f3c,0x434f,0x4445,0x3f3c,1,0xa81f,0x40c0,0x3b40,FLAG_FOUND&0xffff,0x588f);
		// Gestalt('a/ux', ...): D0 = the result code
		a.w(0x203c,0x612f,0x7578,0xa1ad,0x3b40,AUX_ERR&0xffff);
		// GetCTable(33): the handle
		a.w(0x42a7,0x3f3c,33,0xaa18,0x2b5f,GRAY&0xffff);
		a.w(0x3b7c,0x0001,DONE&0xffff);       // MOVE.W #1,DONE(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,EVENT&0xffff,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f); // WaitNextEvent(everyEvent,&event,10,nil)
		a.branch(0x60,"loop");
		return a.assemble();
	}

	static int s2(MacApp68k p,int at) throws Exception {return (short)p.memory.readWord(at);}

	public static void main(String[] args) throws Exception {
		Class.forName("PCARD");MacAppHost.virtualScreen=null;MacAppHost.screenScale=DisplayZoom.ONE;
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test-app7");dir.mkdirs();
		File file=new File(dir,"SampleApp7App");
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

		int missing=s2(process,a5+FLAG_MISSING),found=s2(process,a5+FLAG_FOUND);
		System.out.println("Condition codes after ReleaseResource of a non-resource: missing $"+Integer.toHexString(missing&0xff)+", found $"+Integer.toHexString(found&0xff));
		if((missing&4)!=0)throw new AssertionError("ReleaseResource of a non-resource left Z set (ResErr is resNotFound)");
		if((found&4)==0)throw new AssertionError("Get1Resource of an existing resource left Z clear (ResErr is noErr)");

		int auxErr=s2(process,a5+AUX_ERR);
		System.out.println("Gestalt('a/ux') -> "+auxErr);
		if(auxErr!=-5550)throw new AssertionError("Gestalt('a/ux') should answer gestaltUnknownErr (-5550), not "+auxErr);

		if(process.memory.readLong(a5+GRAY)==0)throw new AssertionError("GetCTable(33), the 1-bit gray table, returned NIL");
		System.out.println("68K SampleMacPPCApp7 test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
