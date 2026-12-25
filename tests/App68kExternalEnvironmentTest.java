import java.io.File;
import java.nio.file.Files;

/**
 * What an external (XCMD/XFCN) sees of HyperCard's world in its VM, as found with SampleHyperCardStacks4's Cosmic Osmo and
 * Spelunx (MacroMind's PlayMovie XCMD runs the "MacroMind Player" file's code in an A5 world of its own): CurJTOffset is
 * HyperCard's 32, SysEnvirons names the System Folder, TopMapHndl leads to a real resource map, the host's Finder info is read,
 * and a stack converted from a HyperCard file has its externals working in the folder of that file. Headless.
 */
public class App68kExternalEnvironmentTest {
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

	private static String run(File dir,String name,Mini68kAssembler a,OStack stack) throws Exception {
		File f=new File(dir,"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),a.assemble());
		return Xcmd68k.execute(f,new String[0],StackTextEncoding.ROMAN,stack);
	}

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-xenv").toFile();

		// CurJTOffset ($934) is HyperCard's: the Player builds its jump table at A5+CurJTOffset and its CODE headers count from there
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x42a7,0xa975,0x588f);         // CLR.L -(SP); _TickCount; ADDQ.L #4,SP (the Toolbox sets up low memory at the first trap)
		a.w(0x7000,0x3038,0x0934);         // MOVEQ #0,D0; MOVE.W $934.W,D0
		returnD0(a);
		assertEquals("32",run(dir,"JT",a,null),"CurJTOffset in an external's VM");

		// SysEnvirons' sysVRefNum is the System Folder's working directory, not -1 (= the stack's folder: Cosmic Osmo's SysDir
		// XFCN answered "CO.Intro.hzb:" for the System Folder)
		a=new Mini68kAssembler(0);
		a.leaPc("rec",0);a.w(0x7001,0xa090); // LEA rec(PC),A0; MOVEQ #1,D0; _SysEnvirons
		a.leaPc("rec",0);a.w(0x3028,0x000e,0x48c0); // MOVE.W sysVRefNum(A0),D0; EXT.L D0
		returnD0(a);
		a.label("rec");for(int i=0;i<8;i++)a.w(0);
		String sysVRefNum=run(dir,"Env",a,null);
		assertTrue(!sysVRefNum.equals("-1")&&!sysVRefNum.equals("0"),"sysVRefNum names the System Folder: "+sysVRefNum);

		// TopMapHndl leads to a map that carries its file's refNum at +20 (PlayMovie: UseResFile((**TopMapHndl).refNum))
		a=new Mini68kAssembler(0);
		a.w(0x4267,0xa994,0x548f);         // CLR.W -(SP); _CurResFile; ADDQ.L #2,SP
		a.w(0x2278,0x0a50,0x2251,0x7000,0x3029,0x0014); // MOVEA.L $A50.W,A1; MOVEA.L (A1),A1; MOVEQ #0,D0; MOVE.W 20(A1),D0
		returnD0(a);
		String top=run(dir,"Top",a,null);
		assertTrue(Integer.parseInt(top)>0,"the top resource map's refNum: "+top);

		// the host's Finder info: GetFInfo answers the type (PlayMovie takes only 'VWMD' files)
		File stackFolder=new File(dir,"stack");stackFolder.mkdirs();
		File typed=new File(stackFolder,"typed");Files.write(typed.toPath(),new byte[0]);
		FinderInfo68k.write(typed,new byte[]{'V','W','M','D','M','M','D','R',0,0,0,0,0,0,0,0});
		OStack stack=new OStack(null);stack.file=new File(stackFolder,"_stack.xml");stack.legacyTextEncoding=StackTextEncoding.ROMAN;
		a=new Mini68kAssembler(0);
		a.leaPc("pb",0);a.leaPc("name",1);a.w(0x2149,0x0012,0x4268,0x0016,0x4228,0x001a,0x4268,0x001c); // ioNamePtr, vRefNum 0, version 0, index 0
		a.w(0xa00c);                       // _GetFileInfo
		a.leaPc("pb",0);a.w(0x2028,0x0020); // MOVE.L fdType(A0),D0
		returnD0(a);
		a.label("pb");for(int i=0;i<64;i++)a.w(0);
		a.label("name");a.pstr("typed");
		assertEquals(Integer.toString(ResourceFile68k.fourcc("VWMD")),run(stackFolder,"Type",a,stack),"GetFInfo of a host file with Finder info");

		// GetXResInfo names the file the external came from: a stack in use (Spelunx's launcher calls the game stack's HyperTint,
		// which then looks its pictures up through that refNum), not the stack the VM was made for
		File usedFolder=new File(dir,"used");usedFolder.mkdirs();
		OStack used=new OStack(null);used.file=new File(usedFolder,"_stack.xml");used.legacyTextEncoding=StackTextEncoding.ROMAN;
		OStack host=new OStack(null);host.file=new File(new File(dir,"host"),"_stack.xml");host.file.getParentFile().mkdirs();host.legacyTextEncoding=StackTextEncoding.ROMAN;
		host.usingStacks.add(used);
		a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004);a.leaPc("resFile",1);a.w(0x2149,0x0050,0x42a8,0x0054,0x42a8,0x0058,0x42a8,0x005c); // inArgs = &resFile, nil, nil, nil
		a.w(0x317c,0x0028,0x004c,0x2268,0x0048,0x4e91); // request 40 GetXResInfo
		a.w(0x4267,0xa994,0x321f);         // CLR.W -(SP); _CurResFile; MOVE.W (SP)+,D1
		a.leaPc("resFile",1);a.w(0x3011,0x9041,0x48c0); // MOVE.W (A1),D0; SUB.W D1,D0; EXT.L D0
		returnD0(a);
		a.label("resFile");a.w(0,0);
		assertTrue(!run(usedFolder,"XRes",a,host).equals("0"),"GetXResInfo of a stack in use's external is that stack's file");

		// a stack converted from a HyperCard file: its externals work in the HyperCard file's folder ("CO.Intro.hzb" beside "CO.Intro")
		File hzb=new File(dir,"Conv.hzb");hzb.mkdirs();
		byte[] raw=new byte[16];raw[4]='S';raw[5]='T';raw[6]='A';raw[7]='K';Files.write(new File(dir,"Conv").toPath(),raw);
		assertEquals(dir.getAbsoluteFile(),FileManager68k.convertedFrom(hzb).getAbsoluteFile(),"a conversion's externals use the stack file's folder");
		File plain=new File(dir,"Native.hzb");plain.mkdirs();
		assertEquals(plain,FileManager68k.convertedFrom(plain),"a stack made in HyperZebra keeps its own folder");

		// an external window's properties and messages go out with classic line endings (Macbeth's OWindow parses its "objects"
		// line by line: with LF the whole definition ran into one Str255 and overwrote the stack). HyperTalk's return ('\n') is
		// CR there and its lineFeed ('\r') stays LF, as HyperCard passes it (Rinaldi's RestoreCtrlChars keeps an LF in HC J-2.3)
		java.lang.reflect.Method m=XWindows68k.class.getDeclaredMethod("classicLines",String.class);m.setAccessible(true);
		assertEquals("a\rb\rc",m.invoke(null,"a\nb\nc"),"classic line endings");
		assertEquals("a\rb\n\rc",m.invoke(null,"a\nb\r\nc"),"a lineFeed before a return stays LF");
		System.out.println("App68kExternalEnvironmentTest OK");
		System.exit(0);
	}

	private static void assertEquals(Object expected,Object actual,String what){if(expected==null?actual!=null:!expected.equals(actual))throw new AssertionError(what+": expected "+expected+", got "+actual);}
	private static void assertTrue(boolean condition,String what){if(!condition)throw new AssertionError(what);}
}
