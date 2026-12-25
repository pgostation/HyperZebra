import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What importing the AOL HyperCard-forum stacks (XCMDs_AOL, Oct 24 2026) needs from the import and the externals' resources:
 * one resource that is no font (PowerPalettes' size-0 'FONT' 384 holds 68K code) or that is cut short leaves only itself out
 * (all the resources after it were lost);
 * resource attributes survive the import, the .hzb and the HyperCard export and reach GetResAttrs (SendAppleEvent installs its
 * coercion 'PROC' only when it is resSysHeap); resources an external adds to a stack that was closed before it returned (ReadCat's
 * InstallRC: push card, go to stack, AddResource, pop card) reach the stack file; HyperCard's own 'WILD' 0 and CURS "Hand"
 * (DevStack's NewMenu, LockCursor's `lockCursor "hand"`) are in the HyperCard resources; and an English stack with plain ASCII
 * text is Roman when its font table, resource fork or HyperCard version says so. Headless; every fixture is made here.
 */
public class App68kAolImportTest {
	private static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-aol-import").toFile().getCanonicalFile();
		try{
			badResourcesAreSkipped(new File(dir,"fonts"));
			attributesAreKept(new File(dir,"attrs"));
			colorizeHcPdatStaysPdat(new File(dir,"pdat"));
			standInOfAClosedStack(dir);
			hyperCardResources();
			englishAsciiStacks();
		}finally{deleteTree(dir);}
		System.out.println("App68kAolImportTest passed");
		System.exit(0);
	}

	/** A size-0 'FONT' with code in it, an 'NFNT' whose header asks for a huge strike and a cut 'CURS' are left out; the rest is read. */
	static void badResourcesAreSkipped(File dir) throws Exception {
		OStack stack=stackIn(dir);
		ResourceFile68k f=new ResourceFile68k(null);
		byte[] code=new byte[64];for(int i=0;i<code.length;i+=2){code[i]=0x4e;code[i+1]=(byte)(i==0?0x56:0x71);} // LINK, NOPs
		code[14]=0x2e;code[15]=(byte)0x9f;code[24]=0x50;code[25]=0x10; // read as a font: fRectHeight 11935 x rowWords 20496
		f.add(new ResourceFile68k.Resource(fourcc("FONT"),384,"Geneva",0,code));
		f.add(new ResourceFile68k.Resource(fourcc("FONT"),393,"",0,tinyFont()));
		byte[] huge=Arrays.copyOf(tinyFont(),40);huge[14]=(byte)0x7f;huge[15]=(byte)0xff;huge[24]=(byte)0x7f;huge[25]=(byte)0xff; // fRectHeight/rowWords 32767
		f.add(new ResourceFile68k.Resource(fourcc("NFNT"),1000,"Broken",0,huge));
		f.add(new ResourceFile68k.Resource(fourcc("CURS"),2000,"cut",0,new byte[]{0,5,0})); // the hot spot lies past its end
		f.add(new ResourceFile68k.Resource(fourcc("TEXT"),128,"After",0,"still here".getBytes(StandardCharsets.US_ASCII)));
		check(HCResource.readResourceFork(f.serialize(),stack),"a fork with resources that are no fonts is read");
		Rsrc.rsrcClass name=stack.rsrc.getResource1(384,"font");
		check(name!=null&&"Geneva".equals(name.name)&&name.optionInfo==null,"the size-0 FONT 384 only names its family: "+(name==null?null:name.filename));
		check(!new File(dir,"FONT_384.png").exists(),"no picture is made of FONT 384's code");
		check(stack.rsrc.getResource1(393,"font")!=null&&new File(dir,"FONT_393.png").isFile(),"the real strike FONT 393 is read");
		check(stack.rsrc.getResource1(1000,"font")==null,"an NFNT whose strike lies outside it is left out");
		check(stack.rsrc.getResource1(2000,"CURS")==null,"a cut CURS is left out");
		Rsrc.rsrcClass text=stack.rsrc.getResource1(128,"TEXT");
		check(text!=null&&"still here".equals(new String(Files.readAllBytes(new File(dir,text.filename).toPath()),StandardCharsets.US_ASCII)),"the resources after a damaged one are read");
	}

	/** ColorizeHC's 'Pdat' pictures are kept as 'Pdat' (はいぱあすとりっぷぽーかー: kept as PICT, GetNamedResource 'Pdat' found none). */
	static void colorizeHcPdatStaysPdat(File dir) throws Exception {
		OStack stack=stackIn(dir);
		ResourceFile68k f=new ResourceFile68k(null);
		byte[] picture={0,10,0,0,0,0,0,8,0,16,0x11,1,(byte)0xff};
		f.add(new ResourceFile68k.Resource(fourcc("Pdat"),310,"SS0",0,picture));
		f.add(new ResourceFile68k.Resource(fourcc("PICT"),310,"Title",0,picture));
		check(HCResource.readResourceFork(f.serialize(),stack),"the fork is read");
		Rsrc.rsrcClass pdat=stack.rsrc.getResource1(310,"Pdat"),pict=stack.rsrc.getResource1(310,"PICT");
		check(pdat!=null&&"SS0".equals(pdat.name),"Pdat 310 stays a Pdat");
		check(pict!=null&&"Title".equals(pict.name),"PICT 310 is not replaced by the Pdat of the same ID");
		check(Arrays.equals(picture,Files.readAllBytes(new File(dir,pdat.filename).toPath())),"the Pdat's bytes are kept as they are");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		int name=TOP-0x100;memory.writeByte(name,3);for(int i=0;i<3;i++)memory.writeByte(name+1+i,"SS0".charAt(i));
		cpu.a[7]=TOP-12;memory.writeLong(cpu.a[7],name);memory.writeLong(cpu.a[7]+4,fourcc("Pdat"));memory.writeLong(cpu.a[7]+8,0);
		api.handle(cpu,0xa9a1,0x2000); // GetNamedResource('Pdat',"SS0"), as ColorizeHC loads its pictures
		int h=memory.readLong(TOP-4);
		check(h!=0&&memory.readWord(memory.readLong(h))==10,"GetNamedResource finds Pdat \"SS0\" with its own bytes");
	}

	/** 'FONT' 393: characters A and B, one row word, two rows (Inside Macintosh: Text, 4-66). */
	private static byte[] tinyFont(){
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		int[] header={0x9000,'A','B',3,0,0,3,2,11,2,0,0,1}; // fontType first last widMax kernMax nDescent fRectWidth fRectHeight owTLoc ascent descent leading rowWords
		for(int v:header){out.write(v>>8);out.write(v);}
		out.write(0xe0);out.write(0x00);out.write(0xa0);out.write(0x00);  // the strike: 2 rows x 1 word
		for(int v:new int[]{0,3,6,6}){out.write(v>>8);out.write(v);}     // locations of A, B, the missing glyph, the end
		for(int i=0;i<4;i++){out.write(0);out.write(i<2?4:0xff);}          // offset/width
		return out.toByteArray();
	}

	/** Resource attributes from the HyperCard file reach GetResAttrs, the .hzb (written only when set), SetResAttrs and the export. */
	static void attributesAreKept(File dir) throws Exception {
		OStack stack=stackIn(dir);
		ResourceFile68k f=new ResourceFile68k(null);
		f.add(new ResourceFile68k.Resource(fourcc("PROC"),7910,"CSPTTEXTtarg;makeTargetID",0x50,new byte[]{0x4e,0x75}));
		f.add(new ResourceFile68k.Resource(fourcc("XCMD"),123,"SendAppleEvent",0x20,new byte[]{0x4e,0x75}));
		f.add(new ResourceFile68k.Resource(fourcc("ICON"),128,"plain",0,new byte[128]));
		f.add(new ResourceFile68k.Resource(fourcc("snd "),9,"beep",0x30,new byte[]{0,1,0,1,0,5}));
		check(HCResource.readResourceFork(f.serialize(),stack),"the fork is read");
		check(stack.rsrc.getResource1(7910,"PROC").attributes==0x50,"PROC 7910 keeps resSysHeap+resLocked: "+stack.rsrc.getResource1(7910,"PROC").attributes);
		check(stack.rsrc.getResource1(9,"SND").attributes==0x30,"a 'snd ' keeps its attributes");
		check(stack.rsrc.getResource1(128,"ICON").attributes==0,"an ICON without attributes has none");
		Rsrc.xcmdClass xcmd=stack.rsrc.getExternal("XCMD",123);
		check(xcmd!=null&&xcmd.attributes==0x20,"the XCMD keeps resPurgeable");
		// GetResAttrs in an external's VM
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		int h=getResource(memory,api,cpu,"PROC",7910);
		check(h!=0,"GetResource finds the PROC");
		check(getResAttrs(memory,api,cpu,h)==0x50,"GetResAttrs gives resSysHeap+resLocked: "+getResAttrs(memory,api,cpu,h));
		// SetResAttrs of the external goes into the stack
		cpu.a[7]=TOP-6;memory.writeWord(cpu.a[7],0x58);memory.writeLong(cpu.a[7]+2,h);api.handle(cpu,0xa9a7,0x2010);
		api.application().resources.storeStackFiles();
		check(stack.rsrc.getResource1(7910,"PROC").attributes==0x58,"SetResAttrs reaches the stack: "+stack.rsrc.getResource1(7910,"PROC").attributes);
		// the stack's XML: written only when set, read back; a <media> without them reads as before
		StringWriter xml=new StringWriter();
		XmlOut w=StaxXml.out(xml);
		w.writeStartElement("r");stack.rsrc.writeXML(w);stack.rsrc.writeXcmdXML(w);w.writeEndElement();w.close();
		String text=xml.toString();
		check(text.contains("<attrs>88</attrs>")&&text.contains("attrs=\"32\""),"the attributes are in the stack's XML: "+text);
		check(!text.split("<id>128</id>")[1].split("</media>")[0].contains("attrs"),"an ICON without attributes writes none");
		Rsrc back=new Rsrc(stack);
		XmlIn r=StaxXml.in(new StringReader(text));
		while(r.hasNext()){int e=r.next();if(e!=XmlIn.START_ELEMENT)continue;
			if(r.getLocalName().equals("media"))r=back.readXML(r);else if(r.getLocalName().equals("externalcommand"))r=back.readXCMDXML(r);}
		check(back.getResource1(7910,"PROC").attributes==0x58&&back.getResource1(128,"ICON").attributes==0&&back.getExternal("XCMD",123).attributes==0x20,"the attributes are read back from the XML");
		// and written into the map of an exported HyperCard stack
		byte[] fork=HCResourceExport.build(stack,StackTextEncoding.ROMAN).fork;
		ResourceFile68k exported=new ResourceFile68k(null);exported.parse(fork);
		check(exported.get(fourcc("PROC"),7910).attributes==0x58&&exported.get(fourcc("XCMD"),123).attributes==0x20,"the export keeps the attributes");
	}

	/**
	 * An external adds a resource to the stand-in of a stack that is closed when it returns (ReadCat's InstallRC goes to the stack,
	 * AddResource, then "pop card"s away before returning): the stack is read again and the resource stored and saved there.
	 */
	static void standInOfAClosedStack(File dir) throws Exception {
		File packed=new File(dir,"Other.hzb");
		File folder=StackBundle.create(packed);
		OStack other=StackSavingTest.stack(folder);
		XMLwrite writer=XMLwrite.withoutAutosave(other);other.saveXML=writer;
		check(writer.saveStackNow()&&StackBundle.isPacked(packed),"the other stack file is written");
		StackBundle.forgetAll();
		StackFile68k.Shadow s=StackFile68k.make(packed.getCanonicalFile(),"Other","test");
		check(s!=null,"a stand-in is made for the stack");
		ResourceFile68k fork=new ResourceFile68k(s.file);fork.parse(ResourceFile68k.readForkBytes(s.file,null));
		fork.add(new ResourceFile68k.Resource(fourcc("XFCN"),32,"ReadCat",0x30,new byte[]{0x4e,0x75}));
		fork.add(new ResourceFile68k.Resource(fourcc("DLOG"),18367,"",0,new byte[24]));
		fork.write();
		s.stack.rsrc=null; // closed while the external ran (OStack.clean: its resources are gone)
		check(StackFile68k.sync(s,"test"),"what the external added is stored although the stack was closed");
		StackBundle.forgetAll();
		String xml=new String(StackSavingTest.entry(packed,"_stack.xml"),StandardCharsets.UTF_8);
		check(StackSavingTest.entry(packed,"XFCN_68k_32_ReadCat.data").length==2&&xml.contains("name=\"ReadCat\""),"the XFCN is in the stack file");
		check(StackSavingTest.entry(packed,"DLOG_18367.data").length==24&&xml.contains("<type>DLOG</type>"),"so is the DLOG");
		check(xml.contains("attrs=\"48\""),"with its attributes");
		StackFile68k.discard(s);
	}

	/** HyperCard's 'WILD' 0 (Drazga's NewMenu keeps its menus there) and its cursors by name, the pictures HyperZebra's own. */
	static void hyperCardResources() throws Exception {
		OStack stack=stackIn(Files.createTempDirectory("hz-aol-hc").toFile());
		try{
			M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
			int wild=getResource(memory,api,cpu,"WILD",0);
			check(wild!=0,"GetResource('WILD',0) finds HyperCard's owner resource");
			int p=memory.readLong(wild);
			check(memory.readWord(p)!=0xffff&&memory.readByte(p)>0,"it is a Pascal string, not NewMenu's $FFFF mark");
			int[] ids={128,129,130,131};String[] names={"hand","Checkpoint","HBARMOVER","VBarMover"};
			for(int i=0;i<ids.length;i++){
				int name=memory.allocate(32,2);byte[] b=names[i].getBytes(StandardCharsets.US_ASCII);memory.writeByte(name,b.length);memory.load(name+1,b);
				cpu.a[7]=TOP-12;memory.writeLong(cpu.a[7],name);memory.writeLong(cpu.a[7]+4,fourcc("CURS"));memory.writeLong(cpu.a[7]+8,0);
				api.handle(cpu,0xa9a1,0x3000+i*2); // GetNamedResource
				int h=memory.readLong(TOP-4);
				check(h!=0,"GetNamedResource('CURS',\""+names[i]+"\") finds HyperCard's cursor");
				int at=memory.readLong(h);
				boolean any=false,masked=true;
				for(int k=0;k<32;k++){int data=memory.readByte(at+k),mask=memory.readByte(at+32+k);if(data!=0)any=true;if((data&~mask)!=0)masked=false;}
				check(any&&masked,"cursor "+names[i]+" has a picture inside its mask");
				int v=memory.readWord(at+64),hh=memory.readWord(at+66);
				check(v<16&&hh<16,"its hot spot lies on it");
			}
			int hand=memory.readLong(getResource(memory,api,cpu,"CURS",128));
			check(memory.readWord(hand+64)==0&&memory.readWord(hand+66)==5,"the hand points with its finger tip");
		}finally{deleteTree(stack.file.getParentFile());}
	}

	/** English stacks whose text is plain ASCII are Roman when something says so; Japanese ones keep what says Japanese. */
	static void englishAsciiStacks() throws Exception {
		List<String> script=Arrays.asList("on mouseUp","  go next","end mouseUp");
		// HyperCard RTF: New York, Helvetica, Courier only
		byte[] romanFonts=StackEncodingDetectorTest.stack(StackTextEncoding.ROMAN,script,"Home");
		OStack withFonts=fontStack(script,new int[]{2,21,22},new String[]{"New York","Helvetica","Courier"});
		byte[] fonts=HCExport.exportDataFork(withFonts,StackTextEncoding.ROMAN);
		check(StackEncodingDetector.detect(fonts,null,null,"HyperCard RTF",StackTextEncoding.JAPANESE)==StackTextEncoding.ROMAN,"Roman fonts only: Roman");
		OStack osaka=fontStack(script,new int[]{0,16384},new String[]{"Chicago","Osaka"});
		check(StackEncodingDetector.detect(HCExport.exportDataFork(osaka,StackTextEncoding.JAPANESE),null,null,"x",StackTextEncoding.ROMAN)==StackTextEncoding.JAPANESE,"Osaka in the font table: Japanese");
		check(StackEncodingDetector.romanFontsOnly(Arrays.asList(0,3,21))&&!StackEncodingDetector.romanFontsOnly(Arrays.asList(3,16384))&&!StackEncodingDetector.romanFontsOnly(new ArrayList<Integer>()),"romanFontsOnly");
		// a Japanese file name still decides before the fonts
		check(StackEncodingDetector.detect(fonts,null,null,"らくがき帳",StackTextEncoding.ROMAN)==StackTextEncoding.JAPANESE,"a Japanese file name decides first");
		// no font table: the resource fork's names (a Japanese resource stack's PICT names)
		ResourceFile68k jp=new ResourceFile68k(null);
		jp.add(new ResourceFile68k.Resource(fourcc("PICT"),128,StackTextEncoding.ROMAN.decode(StackTextEncoding.JAPANESE.encode("背景"),0,4),0,new byte[12]));
		jp.add(new ResourceFile68k.Resource(fourcc("snd "),129,StackTextEncoding.ROMAN.decode(StackTextEncoding.JAPANESE.encode("ばくはつ"),0,8),0,new byte[6]));
		check(StackEncodingDetector.detect(romanFonts,jp.serialize(),null,"Res",StackTextEncoding.ROMAN)==StackTextEncoding.JAPANESE,"Japanese resource names: Japanese");
		// an English 'vers' ("©" in the long version string, region US)
		ResourceFile68k en=new ResourceFile68k(null);
		en.add(new ResourceFile68k.Resource(fourcc("vers"),1,"",0,vers(0,"1.1","1.1 © 1993 Example Software")));
		en.add(new ResourceFile68k.Resource(fourcc("STR "),128,"",0,pstring("Usage: “xDemo <type>, <text>”")));
		check(StackEncodingDetector.detect(romanFonts,en.serialize(),null,"xDemo",StackTextEncoding.JAPANESE)==StackTextEncoding.ROMAN,"an English resource fork: Roman");
		// a Japanese 'vers' whose only text is "©" ($FD in Mac Japanese): its region decides
		ResourceFile68k region=new ResourceFile68k(null);
		byte[] v=vers(14,"0.1","Ver. 0.1 x2003 Team");v[6+1+3+1+9]=(byte)0xfd;
		region.add(new ResourceFile68k.Resource(fourcc("vers"),1,"",0,v));
		check(StackEncodingDetector.detect(romanFonts,region.serialize(),null,"engine",StackTextEncoding.ROMAN)==StackTextEncoding.JAPANESE,"a Japanese 'vers' region: Japanese");
		// the HyperCard that last changed the stack: 1.x (AOL's SysTask, reg_exp.XFCNs) Roman, 2.2.1 Japanese
		byte[] old=romanFonts.clone();putInt(old,0x6C,0x01258000);
		check(StackEncodingDetector.detect(old,null,null,"SysTask",StackTextEncoding.JAPANESE)==StackTextEncoding.ROMAN,"a HyperCard 1.2.5 stack: Roman");
		byte[] j221=romanFonts.clone();putInt(j221,0x6C,0x02218000);
		check(StackEncodingDetector.detect(j221,null,null,"x",StackTextEncoding.ROMAN)==StackTextEncoding.JAPANESE,"a HyperCard 2.2.1 stack: Japanese");
		// nothing at all: the caller's language still decides
		check(StackEncodingDetector.detect(romanFonts,null,null,"Home",StackTextEncoding.JAPANESE)==StackTextEncoding.JAPANESE,"no sign at all: the fallback");
		check(StackEncodingDetector.detect(romanFonts,null,null,"Home",StackTextEncoding.ROMAN)==StackTextEncoding.ROMAN,"no sign at all: the fallback (Roman)");
	}

	private static OStack fontStack(List<String> script,int[] ids,String[] names){
		OStack s=new OStack(null);
		s.name="Test";s.width=512;s.height=342;s.legacyTextEncoding=StackTextEncoding.ROMAN;s.scriptList=new ArrayList<String>(script);
		OBackground bg=new OBackground(s);bg.id=0x0902;s.bgCacheList.add(bg);
		OCard card=new OCard(s);card.id=0x0801;card.bgid=bg.id;card.name="Home";s.cardIdList.add(card.id);
		s.firstCard=0x0801;s.firstBg=bg.id;
		for(int i=0;i<ids.length;i++)s.fontList.add(s.new fontClass(ids[i],names[i]));
		return s;
	}
	private static byte[] vers(int region,String shortVersion,String longVersion){
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		out.write(1);out.write(0x10);out.write(0x80);out.write(0);out.write(region>>8);out.write(region);
		byte[] a=StackTextEncoding.ROMAN.encodeReplacing(shortVersion),b=StackTextEncoding.ROMAN.encodeReplacing(longVersion);
		out.write(a.length);out.write(a,0,a.length);out.write(b.length);out.write(b,0,b.length);
		return out.toByteArray();
	}
	private static byte[] pstring(String s){byte[] b=StackTextEncoding.ROMAN.encodeReplacing(s);byte[] out=new byte[b.length+1];out[0]=(byte)b.length;System.arraycopy(b,0,out,1,b.length);return out;}
	private static void putInt(byte[] b,int at,int v){b[at]=(byte)(v>>24);b[at+1]=(byte)(v>>16);b[at+2]=(byte)(v>>8);b[at+3]=(byte)v;}

	private static int getResource(M68kMemory memory,Mac68kApi api,M68kCpu cpu,String type,int id) throws Exception {
		cpu.a[7]=TOP-10;memory.writeWord(cpu.a[7],id);memory.writeLong(cpu.a[7]+2,fourcc(type));memory.writeLong(cpu.a[7]+6,0);
		api.handle(cpu,0xa9a0,0x2000);
		return memory.readLong(TOP-4);
	}
	private static int getResAttrs(M68kMemory memory,Mac68kApi api,M68kCpu cpu,int h) throws Exception {
		cpu.a[7]=TOP-6;memory.writeLong(cpu.a[7],h);memory.writeWord(cpu.a[7]+4,0);
		api.handle(cpu,0xa9a6,0x2002);
		return memory.readWord(TOP-2);
	}
	private static OStack stackIn(File dir){
		dir.mkdirs();
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();stack.name=dir.getName();
		stack.legacyTextEncoding=StackTextEncoding.ROMAN;stack.width=16;stack.height=8;
		return stack;
	}
	private static int fourcc(String s){return ResourceFile68k.fourcc(s);}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
