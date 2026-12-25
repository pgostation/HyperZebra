import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * CarbonLib's text calls from a PowerPC program (see {@link PpcCarbonHarness}): ATSUI styles (attributes, features,
 * variations, handles, 'ustl' streams), text layouts (measuring, breaking, carets, cursor movement, runs, controls),
 * fonts through the Font Manager's iterators and ATSUI's name lookup, TEC encoding lists and sniffers, the Unicode
 * Converter's Pascal-string and script-run conversions, and MLTE's font menus, runs, find and action counts.
 */
public class PpcTextTest {
	static final int KATSU_NOT_SET=-8801,FM_ITERATION_COMPLETED=-980;

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("ATSUI styles",PpcTextTest::styles);
		PpcCarbonHarness.run("ATSUI layouts",PpcTextTest::layouts);
		PpcCarbonHarness.run("Fonts",PpcTextTest::fonts);
		PpcCarbonHarness.run("TEC",PpcTextTest::tec);
		PpcCarbonHarness.run("Unicode Converter",PpcTextTest::unicode);
		PpcCarbonHarness.run("MLTE",PpcTextTest::mlte);
		PpcCarbonHarness.run("MLTE RTF and scroll bar",PpcTextTest::mlteRtfAndScrollBar);
		PpcCarbonHarness.run("TETextBox in an indexed port",PpcTextTest::textBoxIndexed);
		System.exit(0);
	}

	static int longs(PpcCarbonHarness h,int... values) throws Exception {int p=h.alloc(4*Math.max(1,values.length));for(int i=0;i<values.length;i++)h.memory.writeLong(p+4*i,values[i]);return p;}
	static int words(PpcCarbonHarness h,int... values) throws Exception {int p=h.alloc(2*Math.max(1,values.length));for(int i=0;i<values.length;i++)h.memory.writeWord(p+2*i,values[i]);return p;}
	static int bytes(PpcCarbonHarness h,byte[] b) throws Exception {int p=h.alloc(b.length+2);h.memory.load(p,b);return p;}
	static int unichars(PpcCarbonHarness h,String s) throws Exception {int p=h.alloc(2*s.length()+2);for(int i=0;i<s.length();i++)h.memory.writeWord(p+2*i,s.charAt(i));return p;}
	static int newStyle(PpcCarbonHarness h) throws Exception {int p=h.alloc(4);h.eq("ATSUCreateStyle",0,h.call("ATSUCreateStyle",p));return h.readLong(p);}
	static int fourcc(String s){return s.charAt(0)<<24|s.charAt(1)<<16|s.charAt(2)<<8|s.charAt(3);}

	/**
	 * TETextBox into an 8-bit world (a dialog on an indexed or 1-bit screen goes the same way): its EraseRect flushes the staged
	 * Java2D surfaces, so the surface the text goes into must be taken after the erase - every static text item came out blank.
	 */
	static void textBoxIndexed(PpcCarbonHarness h) throws Exception {
		int rowBytes=128,height=40,buf=h.alloc(rowBytes*height);h.memory.fill(buf,rowBytes*height,0xff);int slot=h.alloc(4);
		int bounds=words(h,0,0,height,rowBytes);
		h.eq("NewGWorldFromPtr",0,(short)h.call("NewGWorldFromPtr",slot,8,bounds,0,0,0,buf,rowBytes));int gw=h.readLong(slot);
		h.call("SetGWorld",gw,0);
		byte[] text="Hello World".getBytes(StandardCharsets.US_ASCII);int box=words(h,8,4,30,124);
		h.call("TETextBox",bytes(h,text),text.length,box,0);
		int white=0,ink=0; // index 0 is white; the glyphs may be anti-aliased (greys) with no bitmap Chicago installed
		for(int y=8;y<30;y++)for(int x=4;x<124;x++){int v=h.memory.readByte(buf+y*rowBytes+x);if(v==0)white++;else ink++;}
		h.check("the box erased to white ("+white+")",white>1000);
		h.check("the text drawn ("+ink+" pixels)",ink>40&&ink<white);
		h.eq("outside the box untouched",0xff,h.memory.readByte(buf+2*rowBytes+2));
		h.call("DisposeGWorld",gw);
	}

	static void styles(PpcCarbonHarness h) throws Exception {
		int st=newStyle(h);
		int size=longs(h,18<<16),bold=h.alloc(2),color=words(h,0xffff,0,0x8000);h.memory.writeByte(bold,1);
		h.eq("ATSUSetAttributes",0,h.call("ATSUSetAttributes",st,3,longs(h,262,256,263),longs(h,4,1,6),longs(h,size,bold,color)));
		h.eq("a wrong size is refused",-8798,h.call("ATSUSetAttributes",st,1,longs(h,262),longs(h,2),longs(h,size)));
		h.eq("a layout tag is refused on a style",-8799,h.call("ATSUSetAttributes",st,1,longs(h,1),longs(h,4),longs(h,size)));
		int out=h.alloc(8),actual=h.alloc(4);
		h.eq("ATSUGetAttribute size",0,h.call("ATSUGetAttribute",st,262,4,out,actual));
		h.eq("size value",18<<16,h.readLong(out));h.eq("size length",4,h.readLong(actual));
		h.eq("ATSUGetAttribute colour",0,h.call("ATSUGetAttribute",st,263,6,out,actual));h.eq("colour green",0,h.readWord(out+2));h.eq("colour blue",0x8000,h.readWord(out+4));
		h.eq("an unset font is kATSUNotSetErr",KATSU_NOT_SET,h.call("ATSUGetAttribute",st,261,4,out,actual));
		int infos=h.alloc(80),count=h.alloc(4);h.eq("ATSUGetAllAttributes",0,h.call("ATSUGetAllAttributes",st,infos,10,count));h.eq("attribute count",3,h.readLong(count));
		h.eq("first tag",262,h.readLong(infos));h.eq("colour size",6,h.readLong(infos+20));
		// copies and comparisons
		int cp=h.alloc(4);h.eq("ATSUCreateAndCopyStyle",0,h.call("ATSUCreateAndCopyStyle",st,cp));int copy=h.readLong(cp);
		int cmp=h.alloc(2);h.call("ATSUCompareStyles",st,copy,cmp);h.eq("copies are equal",2,h.readWord(cmp));
		h.eq("ATSUClearAttributes",0,h.call("ATSUClearAttributes",copy,1,longs(h,256)));
		h.call("ATSUCompareStyles",st,copy,cmp);h.eq("the original contains the cleared copy",1,h.readWord(cmp));
		h.call("ATSUCompareStyles",copy,st,cmp);h.eq("the copy is contained",3,h.readWord(cmp));
		// features and variations
		h.eq("ATSUSetFontFeatures",0,h.call("ATSUSetFontFeatures",st,2,words(h,1,3),words(h,2,0)));
		h.eq("ATSUGetAllFontFeatures",0,h.call("ATSUGetAllFontFeatures",st,4,out,h.alloc(8),count));h.eq("feature count",2,h.readLong(count));h.eq("first feature type",1,h.readWord(out));
		h.eq("ATSUSetVariations",0,h.call("ATSUSetVariations",st,1,longs(h,fourcc("wght")),longs(h,0x18000)));
		h.eq("ATSUGetFontVariationValue",0,h.call("ATSUGetFontVariationValue",st,fourcc("wght"),out));h.eq("variation value",0x18000,h.readLong(out));
		// a handle round trip
		int handle=h.call("NewHandle",0);h.check("NewHandle",handle!=0);
		h.eq("ATSUCopyToHandle",0,h.call("ATSUCopyToHandle",st,handle));
		int pasted=newStyle(h);h.eq("ATSUPasteFromHandle",0,h.call("ATSUPasteFromHandle",pasted,handle));
		h.call("ATSUCompareStyles",st,pasted,cmp);h.eq("pasted style equals the original",2,h.readWord(cmp));
		// a 'ustl' stream round trip: two runs over two styles
		int runs=longs(h,5,0,3,1),styles=longs(h,st,copy),streamSize=h.alloc(4);
		h.eq("flatten size",0,h.call("ATSUFlattenStyleRunsToStream",fourcc("ustl"),0,2,runs,2,styles,0,0,streamSize));
		int n=h.readLong(streamSize),buf=h.alloc(n);
		h.eq("ATSUFlattenStyleRunsToStream",0,h.call("ATSUFlattenStyleRunsToStream",fourcc("ustl"),0,2,runs,2,styles,n,buf,streamSize));
		int outRuns=h.alloc(32),outStyles=h.alloc(16),nRuns=h.alloc(4),nStyles=h.alloc(4);
		h.eq("ATSUUnflattenStyleRunsFromStream",0,h.call("ATSUUnflattenStyleRunsFromStream",fourcc("ustl"),0,n,buf,4,4,outRuns,outStyles,nRuns,nStyles));
		h.eq("run count",2,h.readLong(nRuns));h.eq("style count",2,h.readLong(nStyles));h.eq("second run length",3,h.readLong(outRuns+8));h.eq("second run style",1,h.readLong(outRuns+12));
		h.call("ATSUCompareStyles",st,h.readLong(outStyles),cmp);h.eq("unflattened style 0",2,h.readWord(cmp));
		h.call("ATSUCompareStyles",copy,h.readLong(outStyles+4),cmp);h.eq("unflattened style 1",2,h.readWord(cmp));
		// clearing
		int empty=h.alloc(2);h.call("ATSUStyleIsEmpty",st,empty);h.eq("not empty",0,h.readByte(empty));
		h.eq("ATSUClearStyle",0,h.call("ATSUClearStyle",st));h.call("ATSUStyleIsEmpty",st,empty);h.eq("empty after ATSUClearStyle",1,h.readByte(empty));
		int ms=h.alloc(4);h.eq("ATSUCreateMemorySetting",0,h.call("ATSUCreateMemorySetting",0,0,ms));h.eq("ATSUSetCurrentMemorySetting",0,h.call("ATSUSetCurrentMemorySetting",h.readLong(ms)));
		h.eq("ATSUGetCurrentMemorySetting",h.readLong(ms),h.call("ATSUGetCurrentMemorySetting"));
		h.eq("ATSUDisposeStyle",0,h.call("ATSUDisposeStyle",copy));h.eq("a disposed style is invalid",-8791,h.call("ATSUDisposeStyle",copy));
	}

	static void layouts(PpcCarbonHarness h) throws Exception {
		int port=h.call("CreateNewPort");h.call("SetPort",port);
		String s="Hello world, this is ATSUI text";int n=s.length(),text=unichars(h,s);
		int st=newStyle(h);h.call("ATSUSetAttributes",st,1,longs(h,262),longs(h,4),longs(h,longs(h,12<<16)));
		int lp=h.alloc(4);h.eq("ATSUCreateTextLayoutWithTextPtr",0,h.call("ATSUCreateTextLayoutWithTextPtr",text,0,n,n,1,longs(h,n),longs(h,st),lp));int layout=h.readLong(lp);
		int before=h.alloc(4),after=h.alloc(4),ascent=h.alloc(4),descent=h.alloc(4);
		h.eq("ATSUMeasureText",0,h.call("ATSUMeasureText",layout,0,n,before,after,ascent,descent));int all=h.readLong(after);
		h.check("the text has a width",all>0);h.check("and an ascent",h.readLong(ascent)>0);
		h.call("ATSUMeasureText",layout,0,5,before,after,ascent,descent);int hello=h.readLong(after);
		h.check("a prefix is narrower ("+hello+" < "+all+")",hello>0&&hello<all);
		// a caret after "Hello" sits where the prefix ends; clicking there finds offset 5
		int caret=h.alloc(16),split=h.alloc(2);
		h.eq("ATSUOffsetToPosition",0,h.call("ATSUOffsetToPosition",layout,5,1,caret,0,split));h.eq("caret x",hello,h.readLong(caret));
		h.check("the caret has a height",h.readLong(caret+12)>h.readLong(caret+4));
		int off=longs(h,0),leading=h.alloc(2),secondary=h.alloc(4);
		h.eq("ATSUPositionToOffset",0,h.call("ATSUPositionToOffset",layout,hello+0x8000,0,off,leading,secondary));h.eq("offset at the caret",5,h.readLong(off));
		// line breaking at half the width lands after a space
		int brk=h.alloc(4);h.eq("ATSUBreakLine",0,h.call("ATSUBreakLine",layout,0,all/2,1,brk));int b=h.readLong(brk);
		h.check("break inside the text ("+b+")",b>0&&b<n);h.check("break after a space ("+b+")",s.charAt(b-1)==' ');
		int breaks=h.alloc(16),count=h.alloc(4);h.eq("ATSUGetSoftLineBreaks",0,h.call("ATSUGetSoftLineBreaks",layout,-1,-1,4,breaks,count));
		h.eq("one soft break",1,h.readLong(count));h.eq("the break",b,h.readLong(breaks));
		h.call("ATSUOffsetToPosition",layout,b+2,1,caret,0,split);h.check("the second line starts again at the left",h.readLong(caret)<all/2);
		h.eq("ATSUClearSoftLineBreaks",0,h.call("ATSUClearSoftLineBreaks",layout,-1,-1));h.call("ATSUGetSoftLineBreaks",layout,-1,-1,4,breaks,count);h.eq("no breaks left",0,h.readLong(count));
		h.eq("ATSUBatchBreakLines",0,h.call("ATSUBatchBreakLines",layout,-1,-1,all/3,count));h.check("batch breaks: "+h.readLong(count),h.readLong(count)>=2);
		h.call("ATSUClearSoftLineBreaks",layout,-1,-1);
		// cursor movement
		int to=h.alloc(4);
		h.call("ATSUNextCursorPosition",layout,0,0,to);h.eq("next character",1,h.readLong(to));
		h.call("ATSUNextCursorPosition",layout,0,2,to);h.eq("next word end",5,h.readLong(to));
		h.call("ATSUPreviousCursorPosition",layout,8,2,to);h.eq("previous word start",6,h.readLong(to));
		h.call("ATSULeftwardCursorPosition",layout,3,0,to);h.eq("leftward",2,h.readLong(to));
		// runs
		int rs=h.alloc(4),rStart=h.alloc(4),rLen=h.alloc(4);
		h.eq("ATSUGetRunStyle",0,h.call("ATSUGetRunStyle",layout,3,rs,rStart,rLen));h.eq("run style",st,h.readLong(rs));h.eq("run length",n,h.readLong(rLen));
		int bold=newStyle(h);int t=h.alloc(2);h.memory.writeByte(t,1);h.call("ATSUSetAttributes",bold,2,longs(h,262,256),longs(h,4,1),longs(h,longs(h,12<<16),t));
		h.eq("ATSUSetRunStyle",0,h.call("ATSUSetRunStyle",layout,bold,0,5));
		h.call("ATSUGetRunStyle",layout,3,rs,rStart,rLen);h.eq("new run style",bold,h.readLong(rs));h.eq("new run length",5,h.readLong(rLen));
		int common=newStyle(h);h.eq("ATSUGetContinuousAttributes",0,h.call("ATSUGetContinuousAttributes",layout,0,n,common));
		int out=h.alloc(8),actual=h.alloc(4);h.eq("the size is continuous",0,h.call("ATSUGetAttribute",common,262,4,out,actual));
		h.eq("bold is not",KATSU_NOT_SET,h.call("ATSUGetAttribute",common,256,1,out,actual));
		// controls
		h.eq("ATSUSetLayoutControls",0,h.call("ATSUSetLayoutControls",layout,2,longs(h,1,5),longs(h,4,4),longs(h,longs(h,all*2),longs(h,0x40000000))));
		h.eq("ATSUGetLayoutControl",0,h.call("ATSUGetLayoutControl",layout,1,4,out,actual));h.eq("line width",all*2,h.readLong(out));
		int infos=h.alloc(32);h.call("ATSUGetAllLayoutControls",layout,infos,4,count);h.eq("two controls",2,h.readLong(count));
		h.call("ATSUMeasureText",layout,0,n,before,after,ascent,descent);int now=h.readLong(after); // "Hello" is bold now
		h.call("ATSUOffsetToPosition",layout,0,1,caret,0,split);h.eq("flush right moves the first caret",2*all-now,h.readLong(caret));
		h.eq("ATSUClearLayoutControls",0,h.call("ATSUClearLayoutControls",layout,-1,0));h.eq("cleared",KATSU_NOT_SET,h.call("ATSUGetLayoutControl",layout,1,4,out,actual));
		// drawing, image bounds, glyph bounds
		h.eq("ATSUDrawText",0,h.call("ATSUDrawText",layout,0,n,10<<16,20<<16));
		int rect=h.alloc(8);h.eq("ATSUMeasureTextImage",0,h.call("ATSUMeasureTextImage",layout,0,n,10<<16,20<<16,rect));
		h.check("image rect",(short)h.readWord(rect+6)>(short)h.readWord(rect+2)&&(short)h.readWord(rect+4)>(short)h.readWord(rect));
		int traps=h.alloc(64);h.eq("ATSUGetGlyphBounds",0,h.call("ATSUGetGlyphBounds",layout,0,0,0,n,0,2,traps,count));h.eq("one trapezoid per style run",2,h.readLong(count));
		// editing the text
		h.eq("ATSUTextInserted",0,h.call("ATSUTextInserted",layout,5,2));int where=h.alloc(4),isHandle=h.alloc(2),o=h.alloc(4),len=h.alloc(4),total=h.alloc(4);
		h.call("ATSUGetTextLocation",layout,where,isHandle,o,len,total);h.eq("length after insertion",n+2,h.readLong(len));
		h.call("ATSUGetRunStyle",layout,6,rs,rStart,rLen);h.eq("inserted characters take the style before them",bold,h.readLong(rs));h.eq("the run grew",7,h.readLong(rLen));
		h.eq("ATSUTextDeleted",0,h.call("ATSUTextDeleted",layout,5,2));h.call("ATSUGetTextLocation",layout,where,isHandle,o,len,total);h.eq("length after deletion",n,h.readLong(len));
		int cp=h.alloc(4);h.eq("ATSUCreateAndCopyTextLayout",0,h.call("ATSUCreateAndCopyTextLayout",layout,cp));h.eq("ATSUDisposeTextLayout",0,h.call("ATSUDisposeTextLayout",h.readLong(cp)));
		h.eq("ATSUDisposeTextLayout",0,h.call("ATSUDisposeTextLayout",layout));
		// an MLTE text box wraps with ATSUI: measured only (kTXNDontDrawTextMask), the box grows to the text
		int box=h.alloc(8);h.call("SetRect",box,10,10,90,20);int options=longs(h,64,0,0,0,0);
		h.eq("TXNDrawUnicodeTextBox",0,h.call("TXNDrawUnicodeTextBox",text,n,box,st,options));
		h.check("wrapped to several lines (bottom "+(short)h.readWord(box+4)+")",(short)h.readWord(box+4)>10+3*(h.readLong(ascent)>>16));
		h.check("no wider than the box (right "+(short)h.readWord(box+6)+")",(short)h.readWord(box+6)<=90);
		h.eq("TXNDrawCFStringTextBox",0,h.call("TXNDrawCFStringTextBox",h.cfstr("Hi"),box,0,0));
	}

	static void fonts(PpcCarbonHarness h) throws Exception {
		int it=h.alloc(64),family=h.alloc(2);
		h.eq("FMCreateFontFamilyIterator",0,h.call("FMCreateFontFamilyIterator",0,0,0,it));
		int families=0,pick=-1;
		while(h.call("FMGetNextFontFamily",it,family)==0){families++;int f=(short)h.readWord(family);if(pick<0&&f!=0||f==20)pick=f;}
		h.eq("the iteration ends",FM_ITERATION_COMPLETED,h.call("FMGetNextFontFamily",it,family));
		h.check("families listed: "+families,families>5);
		h.eq("FMDisposeFontFamilyIterator",0,h.call("FMDisposeFontFamilyIterator",it));
		int name=h.alloc(256);h.eq("FMGetFontFamilyName",0,h.call("FMGetFontFamilyName",pick,name));String familyName=h.readP(name);
		h.check("a family name",!familyName.isEmpty());
		h.eq("FMGetFontFamilyFromName "+familyName,pick,(short)h.call("FMGetFontFamilyFromName",name));
		h.eq("an unknown name",-1,(short)h.call("FMGetFontFamilyFromName",h.pstr("No Such Font Anywhere")));
		int font=h.alloc(4),style=h.alloc(2);h.eq("FMGetFontFromFontFamilyInstance",0,h.call("FMGetFontFromFontFamilyInstance",pick,0,font,style));
		int fmFont=h.readLong(font);h.eq("the plain font is the family",pick,fmFont&0xffff);
		int back=h.alloc(2);h.eq("FMGetFontFamilyInstanceFromFont",0,h.call("FMGetFontFamilyInstanceFromFont",fmFont,back,style));h.eq("family back",pick,(short)h.readWord(back));
		// ATSUI finds the family's font by its name
		byte[] nb=familyName.getBytes(Charset.forName("x-MacRoman"));int id=h.alloc(4);
		h.eq("ATSUFindFontFromName "+familyName,0,h.call("ATSUFindFontFromName",bytes(h,nb),nb.length,1,1,-1,-1,id));h.eq("ATSUI font of "+familyName,fmFont,h.readLong(id));
		int nameBuf=h.alloc(256),nameLen=h.alloc(4),index=h.alloc(4);
		h.eq("ATSUFindFontName",0,h.call("ATSUFindFontName",fmFont,1,1,-1,-1,255,nameBuf,nameLen,index));
		h.eq("the family name back",familyName,new String(h.memory.readBytes(nameBuf,h.readLong(nameLen)),Charset.forName("x-MacRoman")));
		int names=h.alloc(4);h.call("ATSUCountFontNames",fmFont,names);h.check("names",h.readLong(names)>0);
		h.eq("an unknown font name",-8796,h.call("ATSUFindFontFromName",h.cstr("No Such Font"),12,1,1,-1,-1,id));
		// fonts: the font iterator and ATSUI agree
		int fit=h.alloc(64),fonts=0;h.eq("FMCreateFontIterator",0,h.call("FMCreateFontIterator",0,0,0,fit));
		while(h.call("FMGetNextFont",fit,font)==0)fonts++;h.call("FMDisposeFontIterator",fit);
		int count=h.alloc(4);h.eq("ATSUFontCount",0,h.call("ATSUFontCount",count));h.eq("ATSUI counts the Font Manager's fonts",fonts,h.readLong(count));
		h.check("at least a font per family",fonts>=families);
		int ids=h.alloc(4*fonts);h.eq("ATSUGetFontIDs",0,h.call("ATSUGetFontIDs",ids,fonts,count));
		int fondOut=h.alloc(4);h.eq("ATSUFONDtoFontID",0,h.call("ATSUFONDtoFontID",pick,0,fondOut));h.eq("FOND to font",fmFont,h.readLong(fondOut));
		// the instance iterator lists at least the plain style
		int iit=h.alloc(64),size=h.alloc(2);h.eq("FMCreateFontFamilyInstanceIterator",0,h.call("FMCreateFontFamilyInstanceIterator",pick,iit));
		h.eq("FMGetNextFontFamilyInstance",0,h.call("FMGetNextFontFamilyInstance",iit,font,style,size));h.eq("instance of the family",pick,h.readLong(font)&0xffff);
		h.call("FMDisposeFontFamilyInstanceIterator",iit);
		// technology filter: TrueType fonts only (the installed suitcases may have none)
		int filter=longs(h,0,1,fourcc("true"));h.eq("FMCreateFontIterator with a filter",0,h.call("FMCreateFontIterator",filter,0,0,fit));
		int format=h.alloc(4);while(h.call("FMGetNextFont",fit,font)==0){h.eq("FMGetFontFormat",0,h.call("FMGetFontFormat",h.readLong(font),format));h.eq("a TrueType font",fourcc("true"),h.readLong(format));}
		// a TrueType suitcase in the Fonts folder (Osaka, if installed) gives its tables
		if(h.call("FMGetFontFormat",16384,format)==0&&h.readLong(format)==fourcc("true")){
			int tsize=h.alloc(4);h.eq("FMGetFontTableDirectory",0,h.call("FMGetFontTableDirectory",16384,0,0,tsize));int dir=h.readLong(tsize);h.check("a table directory",dir>12&&(dir-12)%16==0);
			int buf=h.alloc(dir);h.call("FMGetFontTableDirectory",16384,dir,buf,size);h.eq("sfnt tables",(dir-12)/16,h.readWord(buf+4));
			h.eq("FMGetFontTable head",0,h.call("FMGetFontTable",16384,fourcc("head"),0,0,0,tsize));h.eq("head length",54,h.readLong(tsize));
			int head=h.alloc(64);h.call("FMGetFontTable",16384,fourcc("head"),12,4,head,size);h.eq("head magic",0x5f0f3cf5,h.readLong(head));
			int spec=h.alloc(80);h.eq("FMGetFontContainer",0,h.call("FMGetFontContainer",16384,spec));h.check("the suitcase's name",h.readByte(spec+6)>0);
			System.out.println("Fonts: Osaka's sfnt read ("+(dir-12)/16+" tables, suitcase \""+h.readP(spec+6)+"\")");
		}
		int enc=h.alloc(4);h.eq("FMGetFontFamilyTextEncoding",0,h.call("FMGetFontFamilyTextEncoding",16384,enc));h.eq("Osaka is Japanese",1,h.readLong(enc));
		h.check("FMGetGeneration",h.call("FMGetGeneration")>0);
		// ATS: the same families and fonts
		int ai=h.alloc(4),ref=h.alloc(4),atsFamilies=0,atsFonts=0;
		h.eq("ATSFontFamilyIteratorCreate",0,h.call("ATSFontFamilyIteratorCreate",0,0,0,0,ai));
		while(h.call("ATSFontFamilyIteratorNext",h.readLong(ai),ref)==0)atsFamilies++;h.eq("ATS families",families,atsFamilies);
		h.eq("ATSFontFamilyIteratorRelease",0,h.call("ATSFontFamilyIteratorRelease",ai));
		h.eq("ATSFontIteratorCreate",0,h.call("ATSFontIteratorCreate",0,0,0,0,ai));while(h.call("ATSFontIteratorNext",h.readLong(ai),ref)==0)atsFonts++;h.eq("ATS fonts",fonts,atsFonts);
		h.call("ATSFontIteratorRelease",ai);
		h.eq("ATSFontFamilyFindFromName",pick,h.call("ATSFontFamilyFindFromName",h.cfstr(familyName),0));
		h.eq("ATSFontFamilyFindFromQuickDrawName",pick,h.call("ATSFontFamilyFindFromQuickDrawName",name));
		int cf=h.alloc(4);h.eq("ATSFontFamilyGetName",0,h.call("ATSFontFamilyGetName",pick,0,cf));h.eq("ATS family name",familyName,h.text(h.readLong(cf)));
		h.eq("ATSFontGetName",0,h.call("ATSFontGetName",fmFont,0,cf));h.eq("ATSFontFindFromName",fmFont,h.call("ATSFontFindFromName",h.readLong(cf),0));
		h.eq("ATSFontGetPostScriptName",0,h.call("ATSFontGetPostScriptName",fmFont,0,cf));h.eq("ATSFontFindFromPostScriptName",fmFont,h.call("ATSFontFindFromPostScriptName",h.readLong(cf),0));
		int metrics=h.alloc(60);h.eq("ATSFontGetHorizontalMetrics",0,h.call("ATSFontGetHorizontalMetrics",fmFont,0,metrics));
		float asc=Float.intBitsToFloat(h.readLong(metrics+4)),desc=Float.intBitsToFloat(h.readLong(metrics+8));h.check("ascent "+asc+" descent "+desc,asc>0.3f&&asc<2f&&desc<0);
		h.check("ATSGetGeneration",h.call("ATSGetGeneration")>0);
		int layout=h.call("KBGetLayoutType",0);h.check("KBGetLayoutType",layout==fourcc("ANSI")||layout==fourcc("JIS "));
	}

	static void tec(PpcCarbonHarness h) throws Exception {
		int count=h.alloc(4);h.eq("TECCountAvailableTextEncodings",0,h.call("TECCountAvailableTextEncodings",count));int n=h.readLong(count);
		h.check("encodings: "+n,n>30);
		int list=h.alloc(4*n);h.eq("TECGetAvailableTextEncodings",0,h.call("TECGetAvailableTextEncodings",list,n,count));h.eq("all returned",n,h.readLong(count));
		h.eq("TECCountWebTextEncodings Japan",0,h.call("TECCountWebTextEncodings",14,count));h.check("Japanese web encodings",h.readLong(count)>=3);
		int web=h.alloc(64);h.call("TECGetWebTextEncodings",14,web,16,count);h.eq("Shift-JIS first",0x0a01,h.readLong(web));
		String japanese="日本語のテキストを判定します。ひらがなとカタカナ";
		int sniffer=h.alloc(4),candidates=longs(h,0x08000100,0x0a01,0x0920);
		h.eq("TECCreateSniffer",0,h.call("TECCreateSniffer",sniffer,candidates,3));
		int errs=h.alloc(12),features=h.alloc(12);
		for(Object[] c:new Object[][]{{"Shift_JIS",0x0a01},{"UTF-8",0x08000100},{"EUC-JP",0x0920}}){
			byte[] b=japanese.getBytes(Charset.forName((String)c[0]));int buf=bytes(h,b);int encodings=longs(h,0x08000100,0x0a01,0x0920);
			h.eq("TECSniffTextEncoding "+c[0],0,h.call("TECSniffTextEncoding",h.readLong(sniffer),buf,b.length,encodings,3,errs,100,features,1000));
			h.eq("sniffed "+c[0]+" (errors "+h.readLong(errs)+"/"+h.readLong(errs+4)+", features "+h.readLong(features)+"/"+h.readLong(features+4)+")",(int)(Integer)c[1],h.readLong(encodings));
			h.eq("no errors in the winner",0,h.readLong(errs));
		}
		h.eq("TECDisposeSniffer",0,h.call("TECDisposeSniffer",h.readLong(sniffer)));
		h.eq("TECCountAvailableSniffers",0,h.call("TECCountAvailableSniffers",count));h.check("sniffers",h.readLong(count)>=5);
		int name=h.alloc(64),len=h.alloc(4),region=h.alloc(2),actual=h.alloc(4);
		h.eq("GetTextEncodingName",0,h.call("GetTextEncodingName",0x08000100,0,0,0,64,len,region,actual,name));
		h.eq("UTF-8 full name","Unicode (UTF-8)",new String(h.memory.readBytes(name,h.readLong(len)),StandardCharsets.US_ASCII));
		int conv=h.alloc(4),handle=h.alloc(4);h.eq("TECCreateConverter",0,h.call("TECCreateConverter",conv,0x0a01,0x0920));
		h.eq("TECGetEncodingList",0,h.call("TECGetEncodingList",h.readLong(conv),count,handle));h.eq("through Unicode",3,h.readLong(count));
		int best=h.alloc(4),alt=h.alloc(4);h.eq("NearestMacTextEncodings",0,h.call("NearestMacTextEncodings",0x0920,best,alt));h.eq("EUC-JP -> MacJapanese",1,h.readLong(best));
		h.eq("ResolveDefaultTextEncoding",0x00020000,h.call("ResolveDefaultTextEncoding",0));
		h.call("TECCountDestinationTextEncodings",0x0a01,count);h.eq("destinations",n-1,h.readLong(count));
		// the converter keeps its context between calls, as MacSSH relies on: it feeds its terminal one byte at a time
		String text="日本語テキスト abc";
		h.eq("Shift-JIS byte by byte",text,feed(h,0x0a01,text.getBytes(java.nio.charset.Charset.forName("Shift_JIS")),false));
		h.eq("EUC-JP byte by byte",text,feed(h,0x0920,text.getBytes(java.nio.charset.Charset.forName("EUC-JP")),false));
		h.eq("ISO-2022-JP byte by byte (shift state kept)",text,feed(h,0x0820,text.getBytes(java.nio.charset.Charset.forName("ISO-2022-JP")),false));
		h.eq("UTF-8 byte by byte",text,feed(h,0x08000100,text.getBytes(StandardCharsets.UTF_8),false));
		// an incomplete character at the end stays in the converter until TECFlushText hands it over
		int cv=h.alloc(4);h.eq("TECCreateConverter SJIS",0,h.call("TECCreateConverter",cv,0x0a01,0x0100));
		int in=h.alloc(4),out=h.alloc(16),read=h.alloc(4),written=h.alloc(4);h.memory.writeByte(in,0x93);
		h.eq("a lone lead byte",0,h.call("TECConvertText",h.readLong(cv),in,1,read,out,16,written));
		h.eq("...is read",1,h.readLong(read));h.eq("...and nothing written yet",0,h.readLong(written));
		h.eq("TECFlushText",0,h.call("TECFlushText",h.readLong(cv),out,16,written));h.check("the flush hands it over",h.readLong(written)>0);
		h.memory.writeByte(in,'A');h.call("TECConvertText",h.readLong(cv),in,1,read,out,16,written);
		h.eq("after the flush the context is empty",2,h.readLong(written));h.eq("'A'",'A',h.readWord(out));
	}
	/** {@code bytes} of {@code encoding} converted to UTF-16 one byte per TECConvertText call. */
	static String feed(PpcCarbonHarness h,int encoding,byte[] bytes,boolean unused) throws Exception {
		int cv=h.alloc(4);h.eq("TECCreateConverter "+Integer.toHexString(encoding),0,h.call("TECCreateConverter",cv,encoding,0x0100));
		int in=h.alloc(4),out=h.alloc(64),read=h.alloc(4),written=h.alloc(4);StringBuilder sb=new StringBuilder();
		for(byte b:bytes){h.memory.writeByte(in,b&0xff);h.eq("TECConvertText",0,h.call("TECConvertText",h.readLong(cv),in,1,read,out,64,written));h.eq("each byte read",1,h.readLong(read));
			for(int i=0;i<h.readLong(written);i+=2)sb.append((char)h.readWord(out+i));}
		h.eq("TECDisposeConverter",0,h.call("TECDisposeConverter",h.readLong(cv)));
		return sb.toString();
	}

	static void unicode(PpcCarbonHarness h) throws Exception {
		int info=h.alloc(4);h.eq("CreateTextToUnicodeInfoByEncoding",0,h.call("CreateTextToUnicodeInfoByEncoding",0,info));
		byte[] roman="Café crème".getBytes(Charset.forName("x-MacRoman"));int p=h.alloc(256);h.memory.writeByte(p,roman.length);h.memory.load(p+1,roman);
		int out=h.alloc(64),len=h.alloc(4);
		h.eq("ConvertFromPStringToUnicode",0,h.call("ConvertFromPStringToUnicode",h.readLong(info),p,64,len,out));h.eq("UTF-16 length",2*roman.length,h.readLong(len));
		h.eq("é",0xe9,h.readWord(out+6));
		int back=h.alloc(4);h.eq("CreateUnicodeToTextInfoByEncoding",0,h.call("CreateUnicodeToTextInfoByEncoding",0,back));
		int str=h.alloc(256);h.eq("ConvertFromUnicodeToPString",0,h.call("ConvertFromUnicodeToPString",h.readLong(back),h.readLong(len),out,str));
		h.eq("round trip",new String(roman,Charset.forName("x-MacRoman")),new String(h.memory.readBytes(str+1,h.readByte(str)),Charset.forName("x-MacRoman")));
		// script runs: Roman first, Japanese for what Roman lacks
		int run=h.alloc(4);h.eq("CreateUnicodeToTextRunInfoByEncoding",0,h.call("CreateUnicodeToTextRunInfoByEncoding",2,longs(h,0,1),run));
		String mixed="ABC日本";int u=unichars(h,mixed),text=h.alloc(64),read=h.alloc(4),written=h.alloc(4),runs=h.alloc(60),runCount=h.alloc(4);
		h.eq("ConvertFromUnicodeToScriptCodeRun",0,h.call("ConvertFromUnicodeToScriptCodeRun",h.readLong(run),2*mixed.length(),u,0,0,0,0,0,64,read,written,text,10,runCount,runs));
		h.eq("two runs",2,h.readLong(runCount));h.eq("first script",0,h.readWord(runs+4));h.eq("second offset",3,h.readLong(runs+6));h.eq("second script",1,h.readWord(runs+10));
		h.eq("bytes",7,h.readLong(written));h.eq("all read",2*mixed.length(),h.readLong(read));
		// -1 mappings: one UnicodeMapping that only names the source's Unicode form (Internet Explorer 5 passes UTF-8 page
		// text as {UTF-8, 0, -1}); the targets are the installed scripts
		int utf8Run=h.alloc(4);h.eq("CreateUnicodeToTextRunInfo (-1)",0,h.call("CreateUnicodeToTextRunInfo",-1,longs(h,0x08000100,0,-1),utf8Run));
		byte[] utf8="Abcé".getBytes(StandardCharsets.UTF_8);int u8=bytes(h,utf8);
		h.eq("ConvertFromUnicodeToTextRun (UTF-8)",0,h.call("ConvertFromUnicodeToTextRun",h.readLong(utf8Run),utf8.length,u8,0,0,0,0,0,64,read,written,text,10,runCount,runs));
		h.eq("UTF-8 bytes read",utf8.length,h.readLong(read));h.eq("text bytes",4,h.readLong(written));h.eq("ASCII as is","Abc",new String(h.memory.readBytes(text,3),StandardCharsets.US_ASCII));
		int nMaps=h.alloc(4);h.eq("CountUnicodeMappings",0,h.call("CountUnicodeMappings",0,0,nMaps));h.check("mappings",h.readLong(nMaps)>20);
		int find=longs(h,0x100,0x0a01,0);h.call("CountUnicodeMappings",8,find,nMaps);h.eq("one Shift-JIS mapping",1,h.readLong(nMaps));
		int cf=h.cfstr("plain"),enc=h.alloc(4);
		h.eq("GetTextAndEncodingFromCFString",0,h.call("GetTextAndEncodingFromCFString",cf,text,64,len,enc));h.eq("text length",5,h.readLong(len));h.eq("text","plain",new String(h.memory.readBytes(text,5),StandardCharsets.US_ASCII));
	}

	static void mlte(PpcCarbonHarness h) throws Exception {
		h.eq("TXNInitTextension",0,h.call("TXNInitTextension",0,0,0));
		int menu=h.call("NewMenu",300,h.pstr("Font"));h.check("NewMenu",menu!=0);
		int fm=h.alloc(4);h.eq("TXNNewFontMenuObject",0,h.call("TXNNewFontMenuObject",menu,300,301,fm));
		int items=(short)h.call("CountMenuItems",menu);h.check("font menu items: "+items,items>5);
		int handle=h.alloc(4);h.eq("TXNGetFontMenuHandle",0,h.call("TXNGetFontMenuHandle",h.readLong(fm),handle));h.eq("the menu",menu,h.readLong(handle));
		h.eq("TXNPrepareFontMenu without an object",0,h.call("TXNPrepareFontMenu",0,h.readLong(fm)));
		int rect=h.alloc(8);h.call("SetRect",rect,40,40,440,340);
		int window=h.call("NewCWindow",0,rect,h.pstr("MLTE"),0,0,-1,0,0);
		if(window==0){TestSkip.part("MLTE: no window here: the object tests are not run");return;}
		int obj=h.alloc(4),frame=h.alloc(4);
		h.eq("TXNNewObject",0,h.call("TXNNewObject",0,window,0,0,1,fourcc("TEXT"),0,obj,frame,0));int txn=h.readLong(obj);
		String s="The quick brown fox jumps over the lazy dog";int u=unichars(h,s);
		h.eq("TXNSetData",0,h.call("TXNSetData",txn,fourcc("utxt"),u,2*s.length(),0,0x7fffffff));
		int start=h.alloc(4),end=h.alloc(4);int match=longs(h,h.cstr("LAZY"),4,0);
		h.eq("TXNFind (ignoring case)",0,h.call("TXNFind",txn,match,fourcc("TEXT"),1,0,0x7fffffff,0,0,start,end));h.eq("match start",s.indexOf("lazy"),h.readLong(start));h.eq("match end",s.indexOf("lazy")+4,h.readLong(end));
		h.eq("TXNFind (case)",-22008,h.call("TXNFind",txn,match,fourcc("TEXT"),0,0,0x7fffffff,0,0,start,end));
		int runs=h.alloc(4);h.eq("TXNCountRunsInRange",0,h.call("TXNCountRunsInRange",txn,0,0x7fffffff,runs));h.eq("one run",1,h.readLong(runs));
		// choosing a font from the menu sets the object's font, which the menu then checks
		int item=Math.min(items,3),str=h.alloc(256),num=h.alloc(2);h.call("GetMenuItemText",menu,item,str);h.call("GetFNum",str,num);
		h.eq("TXNDoFontMenuSelection",0,h.call("TXNDoFontMenuSelection",txn,h.readLong(fm),300,item));
		int attrs=longs(h,fourcc("font"),2,0,fourcc("size"),4,0),flags=h.alloc(4);
		h.eq("TXNGetContinuousTypeAttributes",0,h.call("TXNGetContinuousTypeAttributes",txn,flags,2,attrs));h.eq("the chosen font",(short)h.readWord(num),h.readLong(attrs+8));
		h.check("a size",h.readLong(attrs+20)>0);
		h.eq("TXNPrepareFontMenu",0,h.call("TXNPrepareFontMenu",txn,h.readLong(fm)));
		int mark=h.alloc(2);h.call("GetItemMark",menu,item,mark);h.check("the chosen font is checked",h.readWord(mark)!=0);
		int changes=h.alloc(4);h.eq("TXNGetActionChangeCount",0,h.call("TXNGetActionChangeCount",txn,3,changes));h.eq("text input + run changes",2,h.readLong(changes));
		h.eq("TXNClearActionChangeCount",0,h.call("TXNClearActionChangeCount",txn,3));h.call("TXNGetActionChangeCount",txn,3,changes);h.eq("cleared",0,h.readLong(changes));
		int attached=h.alloc(2);h.eq("TXNIsObjectAttachedToSpecificWindow",0,h.call("TXNIsObjectAttachedToSpecificWindow",txn,window,attached));h.eq("attached",1,h.readByte(attached));
		h.eq("TXNIsObjectAttachedToWindow",1,h.call("TXNIsObjectAttachedToWindow",txn)&0xff);
		h.eq("TXNRevert",0,h.call("TXNRevert",txn));h.eq("reverted to the unsaved (empty) text",0,h.call("TXNDataSize",txn));
		h.call("TXNDeleteObject",txn);h.eq("TXNDisposeFontMenuObject",0,h.call("TXNDisposeFontMenuObject",h.readLong(fm)));
	}

	/**
	 * Painter 8's VISE installer: an MLTE object with kTXNWantVScrollBarMask gets a scroll bar control along the frame's right
	 * edge (the view gives up its width) whose range follows the text; RTF documents read as their text, given to TXNSetData as
	 * 'RTF ' or pasted from a 'TEXT' scrap; TXNConvertFromPublicScrap (glue, not a trap) answers noErr; TXNPointToOffset gives
	 * offsets past 32767 in a long text (the installer compares the offset at the bottom of the view with TXNDataSize before
	 * it enables "Accept").
	 */
	static void mlteRtfAndScrollBar(PpcCarbonHarness h) throws Exception {
		h.eq("TXNInitTextension",0,h.call("TXNInitTextension",0,0,0));
		int rect=h.alloc(8);h.call("SetRect",rect,40,40,440,240);
		int window=h.call("NewCWindow",0,rect,h.pstr("RTF"),0,0,-1,0,0);
		if(window==0){TestSkip.part("MLTE RTF: no window here");return;}
		int frame=words(h,10,10,190,390),obj=h.alloc(4),fid=h.alloc(4);
		h.eq("TXNNewObject with a vertical scroll bar",0,h.call("TXNNewObject",0,window,frame,1<<3,1,fourcc("TEXT"),0,obj,fid,0));int txn=h.readLong(obj);
		int control=h.readLong(window+140);h.check("a scroll bar control in the window",control!=0); // WindowRecord.controlList
		int bounds=h.alloc(8);h.call("GetControlBounds",control,bounds);
		h.eq("scroll bar at the frame's right edge",390,(short)h.readWord(bounds+6));h.eq("scroll bar width",374,(short)h.readWord(bounds+2));
		int view=h.alloc(8);h.call("TXNGetViewRect",txn,view);h.eq("the view gives up the scroll bar",375,(short)h.readWord(view+6));
		byte[] rtf=("{\\rtf1\\mac\\ansicpg10000{\\fonttbl{\\f0 Times;}}{\\colortbl;\\red0\\green0\\blue0;}{\\info{\\title T}}"
			+"\\pard\\f0 line one\\par c\\'41t\\tab x\\par}").getBytes(StandardCharsets.ISO_8859_1);
		h.eq("TXNSetData 'RTF '",0,h.call("TXNSetData",txn,fourcc("RTF "),bytes(h,rtf),rtf.length,0,0x7fffffff));
		h.eq("the RTF document's text","line one\rcAt\tx\r",utext(h,txn));
		// the code page decides the escaped bytes (the record's own encoding may not have them: checked on the text alone)
		h.eq("Mac Roman escapes","caf\u00e9 \u00ae",PpcTextension.rtfText("{\\rtf1\\mac caf\\'8e \\'a8}".getBytes(StandardCharsets.ISO_8859_1)));
		h.eq("Windows escapes and Unicode","caf\u00e9 \u2014",PpcTextension.rtfText("{\\rtf1\\ansi\\ansicpg1252\\uc1 caf\\'e9 \\u8212?}".getBytes(StandardCharsets.ISO_8859_1)));
		int scrap=h.alloc(4);h.call("ClearCurrentScrap");h.call("GetCurrentScrap",scrap);
		byte[] pasted="{\\rtf1\\ansi pasted\\par}".getBytes(StandardCharsets.ISO_8859_1);
		h.eq("PutScrapFlavor",0,h.call("PutScrapFlavor",h.readLong(scrap),fourcc("TEXT"),0,pasted.length,bytes(h,pasted)));
		h.eq("TXNConvertFromPublicScrap",0,h.call("TXNConvertFromPublicScrap"));
		h.eq("TXNSetSelection",0,h.call("TXNSetSelection",txn,0,0x7fffffff));
		h.eq("TXNPaste",0,h.call("TXNPaste",txn));h.eq("an RTF scrap pastes as its text","pasted\r",utext(h,txn));
		h.eq("nothing to scroll",0,(short)h.call("GetControlMaximum",control));
		StringBuilder sb=new StringBuilder();for(int i=0;i<700;i++)sb.append("Line ").append(i).append(" of a licence longer than thirty-two thousand chars.\r");
		String big=sb.toString();h.check("longer than 32767: "+big.length(),big.length()>32767);
		h.eq("TXNSetData (long)",0,h.call("TXNSetData",txn,fourcc("utxt"),unichars(h,big),2*big.length(),0,0x7fffffff));
		int max=(short)h.call("GetControlMaximum",control);h.check("a scroll range: "+max,max>1000);
		h.eq("at the top",0,(short)h.call("GetControlValue",control));
		h.eq("TXNSetSelection (end)",0,h.call("TXNSetSelection",txn,big.length(),big.length()));h.call("TXNShowSelection",txn,0);
		h.eq("scrolled to the end",max,(short)h.call("GetControlValue",control));
		h.call("TXNGetViewRect",txn,view);int v=(short)h.readWord(view+4)-1,r=(short)h.readWord(view+6)-1,offset=h.alloc(4);
		h.eq("TXNPointToOffset",0,h.call("TXNPointToOffset",txn,v<<16|(r&0xffff),offset));
		h.check("the offset at the bottom of the view is the end: "+h.readLong(offset),h.readLong(offset)>=big.length()-1);
		h.call("TXNDeleteObject",txn);
	}
	static String utext(PpcCarbonHarness h,int txn) throws Exception {
		int slot=h.alloc(4);h.eq("TXNGetDataEncoded",0,h.call("TXNGetDataEncoded",txn,0,0x7fffffff,slot,fourcc("utxt")));
		int handle=h.readLong(slot),n=h.call("GetHandleSize",handle),p=h.readLong(handle);StringBuilder sb=new StringBuilder();
		for(int i=0;i+1<n;i+=2)sb.append((char)h.memory.readWord(p+i));return sb.toString();
	}
}
