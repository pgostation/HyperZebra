import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * What UDI's Ux:1999 externals (checked Oct 19 2026) need from the XCMD layer: a backslash that comes back as a backslash from a
 * Japanese external (Mac OS Japanese writes it $80, $5C being the yen sign), ExtToStr writing numbers as HyperCard does (UxMovie's
 * currRate "256.0"), MemErr after HandToHand and nilHandleErr from HLock(NIL) (UxReplace), no resource for an empty name
 * (UxAnswer's icon animation), FindFolder's error in D0 too (UxFindFolder), the submenu byte of AppendMenu read as a byte under
 * KanjiTalk (UxPop, UxPopDir), a long computation without traps let run (UxUniItem de-duplicating 2000 lines), HyperCard's own
 * icons kept as pictures given to externals as ICONs, and the short "#ID" names of long folders found again by HyperTalk
 * (UxAnswerQTFile's paths). Headless; the externals are assembled here.
 */
public class App68kUxXcmdTest {
	private static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-ux").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			backslashRoundTrip();
			extToStr(stack);
			handToHandMemErr(stack);
			emptyResourceName(new File(dir,"N"));
			findFolderErrorInD0(stack);
			submenuByteUnderKanjiTalk(new File(dir,"J"));
			longComputationWithoutTraps();
			hyperCardIconsFromPictures(new File(dir,"I"));
			shortHfsNamesInPaths(new File(dir,"P"));
		}finally{deleteTree(dir);}
		System.out.println("App68kUxXcmdTest passed");
		System.exit(0);
	}

	/** "\" goes to a Japanese external as $80 and comes back as "\" ($5C reads as the yen sign); CP932's full-width forms are Mac OS
	 *  Japanese's JIS ones, not "?". */
	static void backslashRoundTrip(){
		byte[] b=StackTextEncoding.JAPANESE.encodeReplacing("C:\\dir");
		check(b.length==6&&(b[2]&0xff)==0x80,"a backslash is $80 under KanjiTalk: "+hex(b));
		check(StackTextEncoding.JAPANESE.decode(b,0,b.length).equals("C:\\dir"),"and reads back as a backslash");
		byte[] y=StackTextEncoding.JAPANESE.encodeReplacing("\u00a5");
		check(y.length==1&&(y[0]&0xff)==0x5c,"the yen sign stays $5C");
		byte[] w=StackTextEncoding.JAPANESE.encodeReplacing("\uff5e\uff0d");
		check(w.length==4&&(w[0]&0xff)==0x81&&(w[1]&0xff)==0x60&&(w[2]&0xff)==0x81&&(w[3]&0xff)==0x7c,"full-width tilde and minus: "+hex(w));
	}

	/** ExtToStr (request 17) writes 256 as "256" and 0.5 as "0.5", as HyperTalk writes numbers. */
	static void extToStr(OStack stack) throws Exception {
		for(double value:new double[]{256,0.5}){
			Mini68kAssembler a=new Mini68kAssembler(0);
			a.w(0x206f,0x0004);a.leaPc("ext",1);a.w(0x2149,0x0050);     // inArgs[0] = &ext
			a.leaPc("pstr",1);a.w(0x2149,0x0054);                        // inArgs[1] = pstr
			a.w(0x317c,0x0011,0x004c,0x2268,0x0048,0x4e91);              // request 17 ExtToStr
			a.w(0x206f,0x0004);a.leaPc("pstr",1);a.w(0x2149,0x0050);    // inArgs[0] = pstr
			a.w(0x317c,0x0007,0x004c,0x2268,0x0048,0x4e91);              // request 7 PasToZero
			a.w(0x206f,0x0004,0x2168,0x0070,0x0042,0x4e75);              // returnValue = outArgs[0]
			a.label("ext");a.bytes(extended(value));
			a.label("pstr");for(int i=0;i<128;i++)a.w(0);
			String text=run(stack,"Ext",a.assemble());
			String expected=value==256?"256":"0.5";
			check(expected.equals(text),"ExtToStr("+value+") = "+text);
		}
	}

	/** _HandToHand leaves MemErr as its result (UxReplace checked MemError() after it and found an earlier HLock's -50); HLock(NIL)
	 *  is nilHandleErr. */
	static void handToHandMemErr(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		cpu.a[0]=0;api.handle(cpu,0xa029,0x1002); // HLock(NIL)
		check((short)cpu.d[0]==-109,"HLock(NIL) is nilHandleErr: "+(short)cpu.d[0]);
		memory.writeWord(0x220,-50);
		cpu.a[0]=api.createHandle(new byte[]{1,2,3});api.handle(cpu,0xa9e1,0x1004); // _HandToHand
		check(cpu.a[0]!=0&&(short)cpu.d[0]==0,"HandToHand copies");
		check((short)memory.readWord(0x220)==0,"HandToHand sets MemErr: "+(short)memory.readWord(0x220));
	}

	/** GetNamedResource with an empty name finds none, also where the stack's resources are unnamed (kept with an empty name). */
	static void emptyResourceName(File dir) throws Exception {
		OStack stack=App68kRinaldiXcmdTest.stackIn(dir,"N");
		Files.write(new File(dir,"ICON_8862.data").toPath(),new byte[128]);
		stack.rsrc.addResource(8862,"ICON","","ICON_8862.data");
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int name=memory.allocate(4,2);memory.writeByte(name,0);
		cpu.a[7]=TOP-12;memory.writeLong(cpu.a[7],name);memory.writeLong(cpu.a[7]+4,0x49434f4e);api.handle(cpu,0xa9a1,0x1006); // GetNamedResource('ICON', "")
		check(memory.readLong(TOP-4)==0,"no resource is named \"\"");
		cpu.a[7]=TOP-10;memory.writeWord(cpu.a[7],8862);memory.writeLong(cpu.a[7]+2,0x49434f4e);api.handle(cpu,0xa9a0,0x1008); // GetResource('ICON', 8862)
		check(memory.readLong(TOP-4)!=0,"the unnamed icon is there by ID");
	}

	/** FindFolder of an unknown type: fnfErr in D0 as on the stack (CompileIt! reads D0: UxFindFolder answered "" for "zzzz"). */
	static void findFolderErrorInD0(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int vref=memory.allocate(2,2),dirId=memory.allocate(4,2);
		cpu.a[7]=TOP-18;int sp=cpu.a[7];memory.writeLong(sp,dirId);memory.writeLong(sp+4,vref);memory.writeWord(sp+8,0);memory.writeLong(sp+10,0x7a7a7a7a);memory.writeWord(sp+14,0x8000);
		cpu.d[0]=0;api.handle(cpu,0xa823,0x100a);
		check((short)memory.readWord(TOP-2)==-43&&(short)cpu.d[0]==-43,"FindFolder('zzzz') = fnfErr on the stack and in D0: "+(short)cpu.d[0]);
	}

	/** AppendMenu under KanjiTalk: "/" $1B "!" $80 makes a hierarchical item with submenu ID $80 ($80 decoded first read as "\" = $5C). */
	static void submenuByteUnderKanjiTalk(File dir) throws Exception {
		OStack stack=App68kRinaldiXcmdTest.stackIn(dir,"J");stack.legacyTextEncoding=StackTextEncoding.JAPANESE;
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int title=memory.allocate(4,2);memory.writeByte(title,1);memory.writeByte(title+1,'P');
		cpu.a[7]=TOP-10;memory.writeLong(cpu.a[7],title);memory.writeWord(cpu.a[7]+4,300);api.handle(cpu,0xa931,0x100c); // NewMenu(300, "P")
		int menu=memory.readLong(TOP-4);check(menu!=0,"NewMenu");
		byte[] item={'S','u','b','/',0x1b,'!',(byte)0x80,';',(byte)0x82,(byte)0xa0,'^','1'}; // "Sub" with submenu $80; "あ" with icon 1
		int data=memory.allocate(item.length+2,2);memory.writeByte(data,item.length);memory.load(data+1,item);
		cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],data);memory.writeLong(cpu.a[7]+4,menu);api.handle(cpu,0xa933,0x100e); // AppendMenu
		int mark=memory.allocate(2,2);
		cpu.a[7]=TOP-10;memory.writeLong(cpu.a[7],mark);memory.writeWord(cpu.a[7]+4,1);memory.writeLong(cpu.a[7]+6,menu);api.handle(cpu,0xa943,0x1010); // GetItemMark(menu, 1, &mark)
		check(memory.readWord(mark)==0x80,"the submenu ID is the byte $80: $"+Integer.toHexString(memory.readWord(mark)));
		cpu.a[7]=TOP-10;memory.writeLong(cpu.a[7],mark);memory.writeWord(cpu.a[7]+4,1);memory.writeLong(cpu.a[7]+6,menu);api.handle(cpu,0xa84e,0x1012); // GetItemCmd(menu, 1, &cmd)
		check(memory.readWord(mark)==0x1b,"a hierarchical item: $"+Integer.toHexString(memory.readWord(mark)));
		int text=memory.allocate(256,2);
		cpu.a[7]=TOP-10;memory.writeLong(cpu.a[7],text);memory.writeWord(cpu.a[7]+4,2);memory.writeLong(cpu.a[7]+6,menu);api.handle(cpu,0xa946,0x1014); // GetMenuItemText(menu, 2, text)
		check(memory.readByte(text)==2&&memory.readByte(text+1)==0x82&&memory.readByte(text+2)==0xa0,"the Japanese item's text is its two bytes (no metacharacter in them)");
		cpu.a[7]=TOP-10;memory.writeLong(cpu.a[7],mark);memory.writeWord(cpu.a[7]+4,2);memory.writeLong(cpu.a[7]+6,menu);api.handle(cpu,0xa93f,0x1016); // GetItemIcon(menu, 2, &icon)
		check(memory.readWord(mark)==1,"the icon after the Japanese text: "+memory.readWord(mark));
	}

	/** 110 million instructions without a trap run to their end: a long computation, not a runaway loop (100 million used to be
	 *  the limit, and UxUniItem's de-duplication of 2000 lines was cut off with "instruction limit exceeded"). */
	static void longComputationWithoutTraps() throws Exception {
		byte[] loop=words(0x203c,0x0346,0x2c4c, // MOVE.L #55000140,D0
			0x5380,0x66fc,                        // loop: SUBQ.L #1,D0; BNE loop
			0x4e75);
		Xcmd68k.execute(loop,new String[0],StackTextEncoding.ROMAN);
	}

	/** HyperCard's own icons are pictures in a HyperZebra Home: an external gets them as one-bit ICONs (UxAnswer's icon 21573). */
	static void hyperCardIconsFromPictures(File dir) throws Exception {
		dir.mkdirs();
		BufferedImage image=new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB);
		for(int y=0;y<32;y++)for(int x=0;x<32;x++)image.setRGB(x,y,0xffffffff);
		image.setRGB(3,2,0xff000000);image.setRGB(31,31,0xff101010);image.setRGB(5,5,0x00000000);
		File png=new File(dir,"ICON_21573.png");javax.imageio.ImageIO.write(image,"png",png);
		byte[] bits=ResourceFile68k.Resource.iconBits(png);
		check(bits.length==128,"an ICON is 128 bytes");
		check((bits[2*4]&0x10)!=0&&(bits[31*4+3]&0x01)!=0,"dark pixels are black bits");
		check((bits[5*4]&0x04)==0&&(bits[0]&0xff)==0,"white and transparent pixels are white");
		check(Mac68kResourceManager.isClassicResourceBytes("ICON","ICON_21573.png"),"a picture ICON is handed to externals");
	}

	/** A path with the short HFS form of a long folder name ("…#6B", as externals build it from FSSpecs) finds the folder again. */
	static void shortHfsNamesInPaths(File dir) throws Exception {
		String longName="abcdefghijklmnopqrstuvwxyz0123456789ABCDEFGH";
		File folder=new File(dir,longName);folder.mkdirs();File file=new File(folder,"x.txt");Files.write(file.toPath(),"x".getBytes(StandardCharsets.US_ASCII));
		String shortName=FileManager68k.shortHfsName(StackTextEncoding.ROMAN,longName,0x6b);
		check(shortName.endsWith("#6B")&&shortName.length()<=31,"the short form: "+shortName);
		File expanded=TTalk.expandShortHfsNames(new File(new File(dir,shortName),"x.txt"));
		check(expanded!=null&&expanded.getCanonicalFile().equals(file.getCanonicalFile()),"found again: "+expanded);
		check(TTalk.expandShortHfsNames(new File(dir,"nothing#7F"))==null,"a name that stands for nothing stays unresolved");
	}

	// ------------------------------------------------------------------ helpers

	private static Object[] vm(OStack stack) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox set up
		return new Object[]{memory,api,cpu};
	}
	/** The 80-bit SANE extended of {@code value} (positive, normal). */
	private static byte[] extended(double value){
		long bits=Double.doubleToLongBits(value);int exponent=(int)((bits>>>52)&0x7ff)-1023+16383;long mantissa=(bits&0xfffffffffffffL)<<11|1L<<63;
		byte[] b=new byte[10];b[0]=(byte)(exponent>>8);b[1]=(byte)exponent;for(int i=0;i<8;i++)b[2+i]=(byte)(mantissa>>>(56-8*i));
		return b;
	}
	private static byte[] words(int... w){byte[] b=new byte[w.length*2];for(int i=0;i<w.length;i++){b[2*i]=(byte)(w[i]>>8);b[2*i+1]=(byte)w[i];}return b;}
	private static String run(OStack stack,String name,byte[] code,String... params) throws Exception {
		File f=new File(stack.file.getParentFile(),"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),code);
		return Xcmd68k.execute(f,params,StackTextEncoding.ROMAN,stack);
	}
	private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format("%02X ",x&0xff));return s.toString().trim();}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
