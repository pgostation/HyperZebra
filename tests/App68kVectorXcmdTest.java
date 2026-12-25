import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * What the Vector freeware externals of XCMDs_vector (Oct 19 2026: PgColorX, PgSoundX, PgFlashX, CalendarPallete, Miko's XFCNs,
 * FileInfo, KeyScript/GetKeyScript, NewList, OxSetCCursor) need from the XCMD layer: Pack7 StringToNum taking the low four bits of
 * every character, ReturnToPas/ZeroToPas ending the string with a zero byte and EvalExpr answering as HyperCard does when an
 * expression cannot be evaluated (HC J-2.3 measured), HyperCard's own sampled sounds for externals, the KanjiTalk itl0's 12-hour
 * time, one keyboard script for the whole system, the user-defined and decomposed characters of MacJapanese, QuickTime's BMP
 * codec ('WRLE') and colour cursors ($8001). Headless.
 */
public class App68kVectorXcmdTest {
	private static final int TOP=0x00fff000;
	private static int pc=0x1000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-vector-xcmds").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			stringToNum(stack);
			pascalStringsEndWithZero(stack);
			evalExprFailures();
			hyperCardSounds();
			japaneseTime(App68kRinaldiXcmdTest.stackIn(new File(dir,"J"),"J"));
			keyScriptIsSystemWide(stack);
			macJapaneseCharacters();
			windowsBitmap();
			colorCursor();
		}finally{deleteTree(dir);}
		System.out.println("App68kVectorXcmdTest passed");
		System.exit(0);
	}

	/** Pack7 StringToNum checks no digits: a character counts as its low four bits after a leading sign (" 1" = 1, "2:" = 30). */
	static void stringToNum(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int text=memory.allocate(16,2);
		String[][] cases={{" 1","1"},{"2:","30"},{"9999","9999"},{"-12","-12"},{"+7","7"},{" 50","50"}};
		for(String[] c:cases){
			pascal(memory,text,c[0]);cpu.a[0]=text;cpu.d[0]=0;cpu.a[7]=TOP-2;memory.writeWord(cpu.a[7],1);call(api,cpu,0xa9ee);
			check(String.valueOf(cpu.d[0]).equals(c[1]),"StringToNum(\""+c[0]+"\") = "+cpu.d[0]+", expected "+c[1]);
		}
	}

	/** ReturnToPas (27) and ZeroToPas (8) write a zero byte after the Pascal string, as HyperCard J-2.3 does: "ab" = 02 61 62 00. */
	static void pascalStringsEndWithZero(OStack stack) throws Exception {
		for(int request:new int[]{27,8}){
			Mini68kAssembler a=new Mini68kAssembler(0);
			a.w(0x206f,0x0004);                       // A0 = paramPtr
			a.leaPc("src",1);a.w(0x2149,0x0050);      // inArgs[0] = src
			a.leaPc("dst",1);a.w(0x2149,0x0054);      // inArgs[1] = dst
			a.w(0x317c,request,0x004c,0x2268,0x0048,0x4e91);
			a.leaPc("dst",1);a.w(0x2011);              // D0 = the first four bytes of dst
			returnD0(a);
			a.label("src");a.w(request==27?0x6162:0x6162,request==27?0x0d63:0x6300,0x6400);
			a.label("dst");for(int i=0;i<8;i++)a.w(0x5a5a);
			int got=(int)Long.parseLong(run(stack,"Pas"+request,a.assemble()));
			int expected=request==27?0x02616200:0x03616263; // ReturnToPas stops at the return; ZeroToPas "abc" (its zero is at +4)
			check(got==expected,(request==27?"ReturnToPas":"ZeroToPas")+" wrote "+Integer.toHexString(got)+", expected "+Integer.toHexString(expected));
		}
		// ZeroToPas "abc": the byte after the string is zero too
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004);a.leaPc("src",1);a.w(0x2149,0x0050);a.leaPc("dst",1);a.w(0x2149,0x0054);
		a.w(0x317c,8,0x004c,0x2268,0x0048,0x4e91);
		a.leaPc("dst",1);a.w(0x2029,0x0002);        // D0 = bytes 2..5 of dst: "bc", the byte after the string, the next
		returnD0(a);
		a.label("src");a.w(0x6162,0x6300);
		a.label("dst");for(int i=0;i<8;i++)a.w(0x5a5a);
		int got=(int)Long.parseLong(run(stack,"PasZ",a.assemble()));
		check(got==0x6263005a,"ZeroToPas ends with a zero: "+Integer.toHexString(got));
	}

	/** EvalExpr of what HyperCard cannot evaluate (HC J-2.3 measured): words and card references are their own text with no
	 *  error (PgColorX's "cd buf"/"cd alpha"), a missing field or an unknown function fail. */
	static void evalExprFailures(){
		for(String literal:new String[]{"cd alpha","cd buf","cd 99","foo bar","1+"})
			check(literal.equals(HyperCard68kCallbacks.literalOnFailure(literal)),"EvalExpr \""+literal+"\" is its text");
		for(String failure:new String[]{"fld alpha","xyz(1)","card field 3","the short name of btn 9"})
			check(HyperCard68kCallbacks.literalOnFailure(failure)==null,"EvalExpr \""+failure+"\" fails");
	}

	/** HyperCard's own snd 128 "Harpsichord" (base note 67), 129 "Boing" (74) and 146 "flute" (57, looped) for externals: PgSoundX
	 *  loads them by name. Made from HyperZebra's copies of the samples as format 1 'snd ' resources. */
	static void hyperCardSounds(){
		if(!new File("resource","harpsichord.wav").isFile()){TestSkip.part("no resource folder: the HyperCard sounds are not checked");return;}
		ResourceFile68k f=HyperCardResources68k.build(StackTextEncoding.ROMAN);
		int[][] expected={{128,67},{129,74},{146,57}};String[] names={"Harpsichord","Boing","flute"};
		for(int i=0;i<expected.length;i++){
			ResourceFile68k.Resource r=f.get(ResourceFile68k.fourcc("snd "),expected[i][0]);
			check(r!=null&&names[i].equals(r.name),"snd "+expected[i][0]+" \""+names[i]+"\"");
			byte[] b=r.data();
			check(b.length>42&&(b[0]<<8|b[1]&255)==1,"snd "+expected[i][0]+" is a format 1 sound");
			int header=(b[16]&255)<<24|(b[17]&255)<<16|(b[18]&255)<<8|(b[19]&255);
			check((b[header+21]&255)==expected[i][1],"snd "+expected[i][0]+" base note "+(b[header+21]&255));
			check(r.storedLength()==b.length,"its size is the sound's, not the audio file's");
		}
		ResourceFile68k.Resource flute=f.get(ResourceFile68k.fourcc("snd "),146);byte[] b=flute.data();int header=20;
		int loopStart=(b[header+12]&255)<<24|(b[header+13]&255)<<16|(b[header+14]&255)<<8|(b[header+15]&255),loopEnd=(b[header+16]&255)<<24|(b[header+17]&255)<<16|(b[header+18]&255)<<8|(b[header+19]&255);
		check(loopStart==744&&loopEnd==1300,"flute loops 744-1300: "+loopStart+"-"+loopEnd);
		check(Mac68kResourceManager.isClassicResourceBytes("SND","SND_128.aiff"),"a stack's AIFF sound reaches externals");
	}

	/** IUTimeString on a KanjiTalk System: its itl0 has timeCycle 1, a 12-hour clock from 0:00 with " AM"/" PM" (FileInfo's sample,
	 *  made on a Japanese Mac, reads "11:49:35 PM"). */
	static void japaneseTime(OStack stack) throws Exception {
		stack.legacyTextEncoding=StackTextEncoding.JAPANESE;
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int result=memory.allocate(256,2);
		java.util.Calendar c=Toolbox68k.macCalendar();c.clear();c.set(1994,10,9,23,49,35);long evening=c.getTimeInMillis()/1000+2082844800L; // the Mac's local clock
		c.set(1994,10,9,12,5,0);long noon=c.getTimeInMillis()/1000+2082844800L;
		String[] got=new String[2];long[] times={evening,noon};
		for(int i=0;i<2;i++){
			int sp=TOP-64;memory.writeWord(sp,2);memory.writeLong(sp+2,result);memory.writeWord(sp+6,0x0100);memory.writeLong(sp+8,(int)times[i]);
			cpu.a[7]=sp;call(api,cpu,0xa9ed);got[i]=pascalAt(memory,result);
		}
		check("11:49:35 PM".equals(got[0]),"Japanese IUTimeString: "+got[0]);
		check("0:05:00 PM".equals(got[1]),"noon is 0:05 PM on KanjiTalk: "+got[1]);
	}

	/** KeyScript in one external's VM is what GetScriptManagerVariable(smKeyScript) answers in another's; a script that is not
	 *  installed (Arabic 4 on a Japanese System) changes nothing. */
	static void keyScriptIsSystemWide(OStack stack) throws Exception {
		int saved=Toolbox68k.keyScript;
		try{
			stack.legacyTextEncoding=StackTextEncoding.JAPANESE;
			keyScript(stack,0);check(keyScriptVariable(stack)==0,"KeyScript 0 seen by another VM");
			keyScript(stack,4);check(keyScriptVariable(stack)==0,"KeyScript 4 (not installed) changes nothing");
			keyScript(stack,1);check(keyScriptVariable(stack)==1,"KeyScript 1 seen by another VM");
			keyScript(stack,-17);check(keyScriptVariable(stack)==0,"smKeyRoman selects Roman");
			keyScript(stack,-4);check(keyScriptVariable(stack)==0,"smKeyNextKybd keeps the script");
		}finally{Toolbox68k.keyScript=saved;stack.legacyTextEncoding=StackTextEncoding.ROMAN;}
	}
	private static void keyScript(OStack stack,int code) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int sp=TOP-64;memory.writeLong(sp,0x80020004);memory.writeWord(sp+4,code);cpu.a[7]=sp;call(api,cpu,0xa8b5);
	}
	private static int keyScriptVariable(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int sp=TOP-64;memory.writeLong(sp,0x84020008);memory.writeWord(sp+4,22);memory.writeLong(sp+6,0x77777777);cpu.a[7]=sp;call(api,cpu,0xa8b5);
		return memory.readLong(cpu.a[7]);
	}

	/** MacJapanese: the user-defined characters F040-FCFC go back to their codes (Miko's numToJchar/jcharToNum), and a kana with a
	 *  combining dakuten, as macOS spells file names, is one character. */
	static void macJapaneseCharacters(){
		check(hex(MacJapaneseEncoder.encodeReplacing("")).equals("F040"),"U+E000 is F040: "+hex(MacJapaneseEncoder.encodeReplacing("")));
		String user=MacJapaneseDecoder.decode(new byte[]{(byte)0xFC,(byte)0xFC},0,2);
		check(hex(MacJapaneseEncoder.encodeReplacing(user)).equals("FCFC"),"FCFC round trip: "+hex(MacJapaneseEncoder.encodeReplacing(user)));
		check(hex(MacJapaneseEncoder.encodeReplacing("ガ")).equals("834B"),"decomposed ガ is 834B: "+hex(MacJapaneseEncoder.encodeReplacing("ガ")));
		check(hex(MacJapaneseEncoder.encodeReplacing("ぱ")).equals("82CF"),"decomposed ぱ is 82CF");
		check(hex(MacJapaneseEncoder.encodeReplacing("é")).equals("653F"),"a Latin letter with its accent stays two characters");
	}

	/** 'WRLE', QuickTime's BMP codec (PgColorX's "NumFont" picture font): stored rows bottom up, padded to four bytes, and RLE8. */
	static void windowsBitmap(){
		byte[] description=new byte[86];
		int[] stored=QuickTimeImage68k.windowsBitmap(description,new byte[]{(byte)0xff,0,0,0, 0,(byte)0xff,0,0},2,2,8);
		check(stored!=null&&(stored[0]&0xffffff)==0xffffff&&(stored[1]&0xffffff)==0&&(stored[2]&0xffffff)==0&&(stored[3]&0xffffff)==0xffffff,
			"stored rows bottom up: "+(stored==null?"null":Integer.toHexString(stored[0])+","+Integer.toHexString(stored[1])));
		byte[] rleDescription=java.util.Arrays.copyOf(description,98); // with its 'bmp ' extension: compression 1, RLE8
		rleDescription[89]=12;rleDescription[90]='b';rleDescription[91]='m';rleDescription[92]='p';rleDescription[93]=' ';rleDescription[97]=1;
		int[] rle=QuickTimeImage68k.windowsBitmap(rleDescription,new byte[]{2,(byte)0xff,0,0, 1,0,1,(byte)0xff,0,1},2,2,8);
		check(rle!=null&&(rle[0]&0xffffff)==0xffffff&&(rle[1]&0xffffff)==0&&(rle[2]&0xffffff)==0&&(rle[3]&0xffffff)==0,"RLE8 runs, bottom row first");
	}

	/** A colour cursor ('crsr' type $8001, as ResEdit makes them) shows its PixMap's colours (OxSetCCursor's were white only). */
	static void colorCursor() throws Exception {
		java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(16,16,java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for(int y=0;y<16;y++)for(int x=0;x<16;x++)image.setRGB(x,y,x<8?0xffff0000:0xff0000ff);
		byte[] crsr=HCResourceExport.crsr(image,0,0);
		check((crsr[0]&255)==0x80&&(crsr[1]&255)==0x01,"HyperZebra writes colour cursors as $8001");
		crsr[1]=1;java.awt.image.BufferedImage decoded=HCResource.decodeCrsr(crsr);
		check(decoded!=null&&(decoded.getRGB(2,2)&0xffffff)==0xff0000&&(decoded.getRGB(12,12)&0xffffff)==0x0000ff,"a $8001 cursor keeps its colours");
		// outside the mask a Mac XORs the colours that are not white with the screen: shown in their own colours (as on a white card),
		// white stays transparent (OxSetCCursor's crsr 132/133 have an empty mask and an empty 1-bit image: the pointer vanished)
		for(int y=0;y<16;y++)for(int x=0;x<16;x++)image.setRGB(x,y,x<8?0xffff0000:0xffffffff);
		byte[] maskless=HCResourceExport.crsr(image,0,0);java.util.Arrays.fill(maskless,20,84,(byte)0);
		java.awt.image.BufferedImage shown=HCResource.decodeCrsr(maskless);
		check(shown!=null&&(shown.getRGB(2,2)>>>24)==255&&(shown.getRGB(2,2)&0xffffff)==0xff0000,"a colour outside an empty mask shows");
		check((shown.getRGB(12,12)>>>24)==0,"white outside the mask is transparent");
	}

	// ------------------------------------------------------------------ helpers

	private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format("%02X",x&255));return s.toString();}
	private static Object[] vm(OStack stack) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox is set up
		return new Object[]{memory,api,cpu};
	}
	private static void call(Mac68kApi api,M68kCpu cpu,int trap) throws Exception {pc+=2;api.handle(cpu,trap,pc);}
	private static void returnD0(Mini68kAssembler a){
		a.w(0x206f,0x0004);
		a.w(0x2140,0x0050);
		a.leaPc("buf",1);a.w(0x2149,0x0054);
		a.w(0x317c,0x000d,0x004c);         // request 13 LongToStr (unsigned)
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);
		a.leaPc("buf",1);a.w(0x2149,0x0050);
		a.w(0x317c,0x0007,0x004c);         // request 7 PasToZero
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);a.w(0x2168,0x0070,0x0042); // returnValue = outArgs[0]
		a.w(0x4e75);
		a.label("buf");for(int i=0;i<128;i++)a.w(0);
	}
	private static String run(OStack stack,String name,byte[] code,String... params) throws Exception {
		File f=new File(stack.file.getParentFile(),"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),code);
		return Xcmd68k.execute(f,params,StackTextEncoding.ROMAN,stack);
	}
	private static void pascal(M68kMemory memory,int at,String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(at,b.length);memory.load(at+1,b);}
	private static String pascalAt(M68kMemory memory,int at) throws Exception {int n=memory.readByte(at);byte[] b=new byte[n];for(int i=0;i<n;i++)b[i]=(byte)memory.readByte(at+1+i);return new String(b,StandardCharsets.ISO_8859_1);}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
