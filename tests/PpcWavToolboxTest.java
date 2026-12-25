import java.io.File;
import java.nio.file.Files;

/**
 * Toolbox behaviour WAV 1.0.2 (Digital Harbor's OpenDoc word processor) depends on, checked from a headless PowerPC program
 * (tests/PpcCarbonHarness):
 * - an OpenDoc document (creator 'odtm', not an 'APPL') is not launched as the program its DocumentStub makes of it: the
 *   Finder gives it to OpenDoc™, and launched directly OpenDoc opened the document read-only (nothing could be typed);
 * - CreateObjSpecifier builds into its result last: WAV nests a specifier in the variable that holds its container, and
 *   emptying the result first lost the container (Bold on a word of the second paragraph styled the first one);
 * - PixelToChar past the end answers leadingEdge TRUE and inside the text widthRemaining -1 (WAV left the last character of
 *   each line out, and never wrapped a line at the right margin);
 * - FindWordBreaks at the end of the text answers an empty break there (Word Count hung on a trailing period).
 */
public class PpcWavToolboxTest {
	static final int LONG=0x6c6f6e67,NULL=0x6e756c6c,OBJ=0x6f626a20,CPAR=0x63706172,CHA=0x63686120,INDX=0x696e6478,
		FROM=0x66726f6d,WANT=0x77616e74,TYPE=0x74797065,SELD=0x73656c64,ANY=0x2a2a2a2a;

	public static void main(String[] args) throws Exception {
		openDocDocument();
		PpcCarbonHarness.run("WAV toolbox",h->{nestedSpecifier(h);pixelToChar(h);wordBreaks(h);});
		System.exit(0);
	}

	static void openDocDocument() throws Exception {
		File dir=Files.createTempDirectory("hz-opendoc").toFile();
		File doc=new File(dir,"WAV 1"),app=new File(dir,"OpenDoc");
		Files.write(doc.toPath(),new byte[16]);Files.write(app.toPath(),new byte[16]);
		FinderInfo68k.write(doc,new byte[]{'D','H','w','v','o','d','t','m',0,0,0,0,0,0,0,0});
		FinderInfo68k.write(app,new byte[]{'A','P','P','L','o','d','t','m',0,0,0,0,0,0,0,0});
		if(!MacApp68k.isOpenDocDocument(doc))throw new AssertionError("a 'DHwv' file of creator 'odtm' is an OpenDoc document");
		if(MacApp68k.isOpenDocDocument(app))throw new AssertionError("the OpenDoc 'APPL' itself is a program, not a document");
		doc.delete();app.delete();dir.delete();
	}

	static int longDesc(PpcCarbonHarness h,int value) throws Exception {
		int v=h.alloc(4),desc=h.alloc(8);h.memory.writeLong(v,value);h.eq("AECreateDesc",0,(short)h.call("AECreateDesc",LONG,v,4,desc));return desc;
	}

	/** characters 3 of paragraph 2, both specifiers built in the same variable as their container. */
	static void nestedSpecifier(PpcCarbonHarness h) throws Exception {
		int obj=h.alloc(8);h.eq("null container",0,(short)h.call("AECreateDesc",NULL,0,0,obj));
		h.eq("paragraph 2",0,(short)h.call("CreateObjSpecifier",CPAR,obj,INDX,longDesc(h,2),1,obj));
		h.eq("character 3 of it",0,(short)h.call("CreateObjSpecifier",CHA,obj,INDX,longDesc(h,3),1,obj));
		h.eq("an object specifier",OBJ,h.readLong(obj));
		int from=h.alloc(8);h.eq("its container",0,(short)h.call("AEGetParamDesc",obj,FROM,ANY,from));
		h.eq("the container is the paragraph's specifier",OBJ,h.readLong(from));
		int out=h.alloc(4),type=h.alloc(4),size=h.alloc(4);
		h.eq("want",0,(short)h.call("AEGetParamPtr",from,WANT,TYPE,type,out,4,size));h.eq("the container wants a paragraph",CPAR,h.readLong(out));
		h.eq("seld",0,(short)h.call("AEGetParamPtr",from,SELD,LONG,type,out,4,size));h.eq("paragraph 2",2,h.readLong(out));
		h.eq("seld of the characters",0,(short)h.call("AEGetParamPtr",obj,SELD,LONG,type,out,4,size));h.eq("character 3",3,h.readLong(out));
	}

	static void pixelToChar(PpcCarbonHarness h) throws Exception {
		int w=PpcCyberdogToolboxTest.window(h);h.call("SetPortWindowPort",w);
		int text=h.cstr("abc"),leading=h.alloc(2),remaining=h.alloc(4);
		int offset=(short)h.call("PixelToChar",text,3,0,1000<<16,leading,remaining,0,0x00010001,0x00010001);
		h.eq("past the end: the length",3,offset);h.check("past the end: leadingEdge TRUE",h.readByte(leading)!=0);
		h.check("past the end: the width left over",h.readLong(remaining)>0);
		h.call("PixelToChar",text,3,0,1<<16,leading,remaining,0,0x00010001,0x00010001);
		h.eq("inside the text: widthRemaining -1",0xffff0000L,h.readLong(remaining)&0xffffffffL);
		h.call("DisposeWindow",w);
	}

	static void wordBreaks(PpcCarbonHarness h) throws Exception {
		int text=h.cstr("dog."),offsets=h.alloc(12);
		h.call("FindWordBreaks",text,4,4,1,0,offsets,0);
		h.eq("at the end: starts there",4,(short)h.readWord(offsets));h.eq("at the end: ends there",4,(short)h.readWord(offsets+2));
		h.call("FindWordBreaks",text,4,1,1,0,offsets,0);
		h.eq("inside \"dog\": its start",0,(short)h.readWord(offsets));h.eq("inside \"dog\": its end",3,(short)h.readWord(offsets+2));
	}
}
