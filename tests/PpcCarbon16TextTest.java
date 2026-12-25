import java.util.ArrayList;
import java.util.List;

/**
 * The CarbonLib 1.6 text additions (PpcAtsui, PpcTextension, PpcTextServices) called as a PowerPC Carbon program calls
 * them: ATSUI glyph info, glyph metrics and outlines through the program's callbacks, curve paths, tab stops, cursor
 * offsets and positions; MLTE lines, offsets and points, rectangles, typing state, the data filter and the UPPs; TSM's
 * active document and inline region; the Language Analysis Manager's private calls answering that nothing is installed.
 */
public final class PpcCarbon16TextTest {
	private PpcCarbon16TextTest(){}
	static final int INVALID_STYLE=-8791,INVALID_RANGE=-8792,UNIMP_ERR=-4,LA_ENVIRONMENT_NOT_FOUND=-6986,OUTSIDE_OF_FRAME=-22018,TSM_INVALID_DOC=-2505;

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("text16 glyphs",PpcCarbon16TextTest::glyphs);
		if(!Boolean.getBoolean("hz.portable68k"))PpcCarbonHarness.run("text16 outlines",PpcCarbon16TextTest::outlines);
		else TestSkip.part("text16 outlines (the browser's parts: its fonts give no glyph outlines)");
		PpcCarbonHarness.run("text16 tabs and cursors",PpcCarbon16TextTest::tabsAndCursors);
		PpcCarbonHarness.run("text16 mlte",PpcCarbon16TextTest::mlte);
		PpcCarbonHarness.run("text16 services",PpcCarbon16TextTest::services);
		System.exit(0);
	}

	static int longs(PpcCarbonHarness h,int... values) throws Exception {int p=h.alloc(4*Math.max(1,values.length));for(int i=0;i<values.length;i++)h.memory.writeLong(p+4*i,values[i]);return p;}
	static int unichars(PpcCarbonHarness h,String s) throws Exception {int p=h.alloc(2*s.length()+2);for(int i=0;i<s.length();i++)h.memory.writeWord(p+2*i,s.charAt(i));return p;}
	static void near(PpcCarbonHarness h,String what,double want,double got,double tolerance){h.check(what+": want "+want+" got "+got,Math.abs(want-got)<=tolerance);}
	static float f(PpcCarbonHarness h,int p) throws Exception {return Float.intBitsToFloat(h.readLong(p));}
	/** A style of {@code points} in the default font. */
	static int style(PpcCarbonHarness h,int points) throws Exception {
		int p=h.alloc(4);h.eq("ATSUCreateStyle",0,h.call("ATSUCreateStyle",p));int st=h.readLong(p);
		h.eq("ATSUSetAttributes size",0,h.call("ATSUSetAttributes",st,1,longs(h,262),longs(h,4),longs(h,longs(h,points<<16))));return st;
	}
	static int layout(PpcCarbonHarness h,String text,int style) throws Exception {
		int n=text.length(),lp=h.alloc(4);
		h.eq("ATSUCreateTextLayoutWithTextPtr",0,h.call("ATSUCreateTextLayoutWithTextPtr",unichars(h,text),0,n,n,1,longs(h,n),longs(h,style),lp));return h.readLong(lp);
	}
	/** ATSUOffsetToPosition's caret x (Fixed) at an offset. */
	static int caretX(PpcCarbonHarness h,int layout,int offset) throws Exception {int caret=h.alloc(16);h.eq("ATSUOffsetToPosition "+offset,0,h.call("ATSUOffsetToPosition",layout,offset,1,caret,0,h.alloc(2)));return h.readLong(caret);}

	static void glyphs(PpcCarbonHarness h) throws Exception {
		String text="Hello World";int n=text.length();int st=style(h,24),lay=layout(h,text,st);
		int size=h.alloc(4);
		h.eq("ATSUGetGlyphInfo size query",0,h.call("ATSUGetGlyphInfo",lay,0,n,size,0));h.eq("size of the info array",8+28*n,h.readLong(size));
		int info=h.alloc(h.readLong(size));
		h.eq("ATSUGetGlyphInfo",0,h.call("ATSUGetGlyphInfo",lay,0,n,size,info));
		h.eq("array layout",lay,h.readLong(info));h.eq("one glyph per character",n,h.readLong(info+4));
		int[] glyph=new int[n];float[] ideal=new float[n];
		for(int i=0;i<n;i++){int g=info+8+28*i;glyph[i]=h.readWord(g);ideal[i]=f(h,g+20);
			h.eq("charIndex "+i,i,h.readLong(g+8));h.eq("style "+i,st,h.readLong(g+12));h.check("idealX grows at "+i,i==0?ideal[i]==0:ideal[i]>ideal[i-1]);
			h.eq("screenX is idealX rounded at "+i,Math.round(ideal[i]),(short)h.readWord(g+24));}
		h.check("letters have glyphs",glyph[0]!=0&&glyph[0]!=0xffff);
		h.eq("both l's are one glyph",glyph[2],glyph[3]);h.check("H and e differ",glyph[0]!=glyph[1]);
		h.check("the space is white space",(h.readLong(info+8+28*5+4)&0x00040000)!=0);h.check("a letter is not",(h.readLong(info+8+4)&0x00040000)==0);
		near(h,"idealX agrees with ATSUOffsetToPosition",caretX(h,lay,6)/65536f,ideal[6],0.01);
		h.eq("too much asked",INVALID_RANGE,h.call("ATSUGetGlyphInfo",lay,0,n+1,size,0));
		// metrics through the glyph IDs of the info array (the stride is the ATSUGlyphInfo size)
		int ideals=h.alloc(24*n);
		h.eq("ATSUGlyphGetIdealMetrics",0,h.call("ATSUGlyphGetIdealMetrics",st,n,info+8,28,ideals));
		float advH=f(h,ideals),advL=f(h,ideals+24*2),advW=f(h,ideals+24*6);
		h.check("H advances ("+advH+")",advH>5&&advH<40);h.check("W is wider than l",advW>advL);near(h,"horizontal advance has no y",0f,f(h,ideals+4),0);
		near(h,"advances add up like the layout's",ideal[6]-ideal[0],advH+f(h,ideals+24)+2*advL+f(h,ideals+24*4)+f(h,ideals+24*5),3.0);
		int screen=h.alloc(40*n);
		h.eq("ATSUGlyphGetScreenMetrics",0,h.call("ATSUGlyphGetScreenMetrics",st,n,info+8,28,0,0,screen));
		h.check("H has an image",h.readLong(screen+16)>8&&h.readLong(screen+20)>4);h.check("its top is above the baseline",f(h,screen+12)<0);
		near(h,"device advance is the ideal one rounded",Math.round(advH),f(h,screen),0);
		h.eq("the space has no image",0,h.readLong(screen+40*5+20));
		// packed glyph IDs (stride 0)
		int ids=h.alloc(4);h.memory.writeWord(ids,glyph[6]);h.memory.writeWord(ids+2,glyph[2]);
		h.call("ATSUGlyphGetIdealMetrics",st,2,ids,0,ideals);near(h,"packed W",advW,f(h,ideals),0);near(h,"packed l",advL,f(h,ideals+24),0);
		h.eq("a bad style",INVALID_STYLE,h.call("ATSUGlyphGetIdealMetrics",h.alloc(8),1,ids,0,ideals));
		int type=h.alloc(2);h.eq("ATSUGetNativeCurveType",0,h.call("ATSUGetNativeCurveType",st,type));h.check("cubic or quadratic",h.readWord(type)==1||h.readWord(type)==2);
		// drawing the glyphs (moved) into a window
		int bounds=h.alloc(8);h.memory.writeWord(bounds,50);h.memory.writeWord(bounds+2,50);h.memory.writeWord(bounds+4,250);h.memory.writeWord(bounds+6,350);
		int w=h.alloc(4);h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0,bounds,w));int win=h.readLong(w);h.call("SetPortWindowPort",win);
		h.memory.writeLong(info+8+28*3+20,Float.floatToIntBits(ideal[3]+10));
		h.eq("ATSUDrawGlyphInfo",0,h.call("ATSUDrawGlyphInfo",info,Float.floatToIntBits(10f),Float.floatToIntBits(40f)));
		h.call("DisposeWindow",win);
	}

	static void outlines(PpcCarbonHarness h) throws Exception {
		int st=style(h,48),lay=layout(h,"OH",st);int size=h.alloc(4),info=h.alloc(8+28*2);h.memory.writeLong(size,8+28*2);
		h.eq("ATSUGetGlyphInfo",0,h.call("ATSUGetGlyphInfo",lay,0,2,size,info));int o=h.readWord(info+8),hh=h.readWord(info+8+28);
		List<String> calls=new ArrayList<String>();float[] last=new float[2];
		int data=h.alloc(4);
		int newPath=h.rt.nativeVector("QNewPath",(r,c)->{calls.add("new");h.eq("callback data",data,r.arg(0));r.ret(0);});
		int line=h.rt.nativeVector("QLine",(r,c)->{calls.add("line");h.eq("line data",data,r.arg(2));r.ret(0);});
		int curve=h.rt.nativeVector("QCurve",(r,c)->{calls.add("curve");last[0]=Float.intBitsToFloat(h.memory.readLong(r.arg(2)));last[1]=Float.intBitsToFloat(h.memory.readLong(r.arg(2)+4));h.eq("curve data",data,r.arg(3));r.ret(0);});
		int close=h.rt.nativeVector("QClose",(r,c)->{calls.add("close");r.ret(0);});
		int result=h.alloc(4);h.memory.writeLong(result,-1);
		h.eq("NewATSQuadraticCurveUPP is the routine",curve,h.call("NewATSQuadraticCurveUPP",curve));
		h.eq("ATSUGlyphGetQuadraticPaths O",0,h.call("ATSUGlyphGetQuadraticPaths",st,o,newPath,line,curve,close,data,result));
		h.eq("callback result",0,h.readLong(result));
		long paths=calls.stream().filter("new"::equals).count(),closes=calls.stream().filter("close"::equals).count(),curves=calls.stream().filter("curve"::equals).count();
		h.check("O has two contours ("+calls+")",paths>=2);h.eq("every contour closed",paths,closes);h.check("O is curves",curves>=4);
		h.eq("starts with a new path",calls.get(0),"new");h.eq("ends with a close",calls.get(calls.size()-1),"close");
		h.check("points are in points at 48 ("+last[0]+","+last[1]+")",Math.abs(last[0])<60&&Math.abs(last[1])<60);
		// cubic: H is lines only
		calls.clear();
		int move=h.rt.nativeVector("CMove",(r,c)->{calls.add("move");r.ret(0);}),lineTo=h.rt.nativeVector("CLine",(r,c)->{calls.add("line");r.ret(0);});
		int curveTo=h.rt.nativeVector("CCurve",(r,c)->{calls.add("curve");r.ret(0);}),closeC=h.rt.nativeVector("CClose",(r,c)->{calls.add("close");r.ret(0);});
		h.eq("ATSUGlyphGetCubicPaths H",0,h.call("ATSUGlyphGetCubicPaths",st,hh,move,lineTo,curveTo,closeC,data,result));
		h.check("H moves and closes ("+calls+")",calls.contains("move")&&calls.stream().filter("move"::equals).count()==calls.stream().filter("close"::equals).count());
		h.check("H has lines ("+calls+")",calls.contains("line"));
		calls.clear();h.call("ATSUGlyphGetCubicPaths",st,o,move,lineTo,curveTo,closeC,data,result);h.check("cubic O has curves",calls.contains("curve"));
		// a callback that stops the walk
		calls.clear();int stop=h.rt.nativeVector("CStop",(r,c)->{calls.add("line");r.ret(-123);});
		h.eq("stopped walk",0,h.call("ATSUGlyphGetCubicPaths",st,hh,move,stop,curveTo,closeC,data,result));h.eq("its result",-123,h.readLong(result));h.check("one line, then nothing ("+calls+")",calls.get(calls.size()-1).equals("line")&&calls.stream().filter("line"::equals).count()==1&&!calls.contains("close"));
		h.eq("a missing callback",-50,h.call("ATSUGlyphGetCubicPaths",st,hh,move,0,curveTo,closeC,data,result));
		// Invoke through the UPP calls the routine
		calls.clear();int pt=h.alloc(8);h.call("InvokeATSCubicMoveToUPP",pt,data,h.call("NewATSCubicMoveToUPP",move));h.eq("InvokeATSCubicMoveToUPP",List.of("move"),calls);
		// curve paths: the size, then the paths
		h.memory.writeLong(size,0);h.eq("ATSUGlyphGetCurvePaths size",0,h.call("ATSUGlyphGetCurvePaths",st,o,size,0));int bytes=h.readLong(size);h.check("some bytes",bytes>20);
		int cp=h.alloc(bytes);h.eq("too small",-8813,h.call("ATSUGlyphGetCurvePaths",st,o,longs(h,8),cp));
		h.eq("ATSUGlyphGetCurvePaths",0,h.call("ATSUGlyphGetCurvePaths",st,o,size,cp));
		int contours=h.readLong(cp);h.check("O: two contours or more",contours>=2);int vectors=h.readLong(cp+4);h.check("vectors",vectors>4);
		boolean offCurve=false;for(int i=0;i<(vectors+31)/32;i++)if(h.readLong(cp+8+4*i)!=0)offCurve=true;h.check("off-curve points marked",offCurve);
		int at=4;for(int k=0;k<contours;k++){int v=h.readLong(cp+at);at+=4+4*((v+31)/32)+8*v;}h.eq("contours fill the buffer",bytes,at);
	}

	static void tabsAndCursors(PpcCarbonHarness h) throws Exception {
		int st=style(h,12);
		String text="a\tb\tcc";int lay=layout(h,text,st);int tabs=h.alloc(12);
		h.memory.writeLong(tabs,200<<16);h.memory.writeWord(tabs+4,2);h.memory.writeLong(tabs+6,72<<16);h.memory.writeWord(tabs+10,0); // a right stop, a left one (unsorted)
		h.eq("ATSUSetTabArray",0,h.call("ATSUSetTabArray",lay,tabs,2));
		int out=h.alloc(12),count=h.alloc(4);h.eq("ATSUGetTabArray",0,h.call("ATSUGetTabArray",lay,2,out,count));h.eq("two tabs",2,h.readLong(count));
		h.eq("sorted: left first",72<<16,h.readLong(out));h.eq("its type",0,h.readWord(out+4));h.eq("then the right",200<<16,h.readLong(out+6));h.eq("right type",2,h.readWord(out+10));
		h.eq("a bad tab type",-8797,h.call("ATSUSetTabArray",lay,longs(h,10<<16,0x00090000),1));
		h.eq("text after the left tab starts at it",72<<16,caretX(h,lay,2));
		h.eq("text after the right tab ends at it",200<<16,caretX(h,lay,text.length()));
		h.eq("ATSUSetTabArray none",0,h.call("ATSUSetTabArray",lay,0,0));h.call("ATSUGetTabArray",lay,2,out,count);h.eq("cleared",0,h.readLong(count));
		h.check("a tab is narrow again",caretX(h,lay,2)<30<<16);
		// cursor positions: words snap, characters round-trip
		int words=layout(h,"ab cd ef",st);int main=h.alloc(16),second=h.alloc(16),split=h.alloc(2);
		h.eq("ATSUOffsetToCursorPosition by word",0,h.call("ATSUOffsetToCursorPosition",words,4,1,2,main,second,split));
		h.eq("inside a word: its start",caretX(h,words,3),h.readLong(main));
		h.call("ATSUOffsetToCursorPosition",words,4,1,0,main,second,split);h.eq("by character: the offset itself",caretX(h,words,4),h.readLong(main));
		for(int i=0;i<=8;i++){int x=caretX(h,words,i);int io=longs(h,0),lead=h.alloc(2),sec=h.alloc(4);
			h.eq("ATSUPositionToCursorOffset",0,h.call("ATSUPositionToCursorOffset",words,x+0x4000,0,0,io,lead,sec));h.eq("character round trip at "+i,i,h.readLong(io));}
		int x3=caretX(h,words,3),x4=caretX(h,words,4),x5=caretX(h,words,5);int io=longs(h,0);
		h.call("ATSUPositionToCursorOffset",words,x4-(x4-x3)/4,0,2,io,h.alloc(2),h.alloc(4));h.eq("by word: the nearer word boundary",3,h.readLong(io));
		h.memory.writeLong(io,0);h.call("ATSUPositionToCursorOffset",words,x5-0x2000,0,2,io,h.alloc(2),h.alloc(4));h.eq("by word: the end of the word",5,h.readLong(io));
		// a surrogate pair is one cursor step
		int pair=layout(h,"a😀b",st);
		h.call("ATSUOffsetToCursorPosition",pair,2,1,0,main,second,split);h.eq("inside a pair: before it",caretX(h,pair,1),h.readLong(main));
		h.eq("outside the text",INVALID_RANGE,h.call("ATSUOffsetToCursorPosition",pair,9,1,0,main,second,split));
		// the private glyph-vector layer answers unimpErr
		h.eq("ATSInitializeGlyphVector",UNIMP_ERR,h.call("ATSInitializeGlyphVector",10,1,h.alloc(64)));
		h.eq("ATSULayoutParagraph",UNIMP_ERR,h.call("ATSULayoutParagraph",lay,0));
		int group=h.alloc(4);h.eq("ATSUGetStyleGroup",0,h.call("ATSUGetStyleGroup",st,group));h.check("a group",h.readLong(group)!=0);
		h.eq("ATSUDisposeStyleGroup",0,h.call("ATSUDisposeStyleGroup",h.readLong(group)));h.eq("twice",-50,h.call("ATSUDisposeStyleGroup",h.readLong(group)));
		// Font Manager: a classic family's FOND and container
		int spec=h.alloc(80);int geneva=3;
		int err=h.call("FMGetFontContainerFromFontFamilyInstance",geneva,0,12,spec);h.check("container or no suitcase ("+err+")",err==0||err==-985);
		h.eq("an unknown family",-981,h.call("FMGetFontContainerFromFontFamilyInstance",12345,0,12,spec));
		h.eq("FMGetFontFamilyResource of an unknown family",-981,h.call("FMGetFontFamilyResource",12345,0,12,0,0,h.alloc(4)));
	}

	static void mlte(PpcCarbonHarness h) throws Exception {
		int bounds=h.alloc(8);h.memory.writeWord(bounds,50);h.memory.writeWord(bounds+2,50);h.memory.writeWord(bounds+4,350);h.memory.writeWord(bounds+6,450);
		int w=h.alloc(4);h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0,bounds,w));int win=h.readLong(w);
		int frame=h.alloc(8);h.memory.writeWord(frame,10);h.memory.writeWord(frame+2,10);h.memory.writeWord(frame+4,290);h.memory.writeWord(frame+6,390);
		int obj=h.alloc(4),fid=h.alloc(4);h.eq("TXNNewObject",0,h.call("TXNNewObject",0,win,frame,0,1,0x54455854,0,obj,fid,0));int txn=h.readLong(obj);
		String text="First line\rSecond line is longer\rThird";int data=unichars(h,text);
		h.eq("TXNSetData",0,h.call("TXNSetData",txn,0x75747874,data,2*text.length(),0,0x7fffffff));
		int count=h.alloc(4);h.eq("TXNGetLineCount",0,h.call("TXNGetLineCount",txn,count));h.eq("three lines",3,h.readLong(count));
		int width=h.alloc(4),height=h.alloc(4);int[] widths=new int[3];
		for(int i=0;i<3;i++){h.eq("TXNGetLineMetrics "+i,0,h.call("TXNGetLineMetrics",txn,i,width,height));widths[i]=h.readLong(width);h.check("line height "+i,h.readLong(height)>=(8<<16));}
		h.check("the second line is the longest",widths[1]>widths[0]&&widths[0]>widths[2]&&widths[2]>0);
		h.eq("no fourth line",-50,h.call("TXNGetLineMetrics",txn,3,width,height));
		// offsets and points
		int pt=h.alloc(4);
		for(int offset:new int[]{0,3,11,17,text.length()}){
			h.eq("TXNOffsetToPoint "+offset,0,h.call("TXNOffsetToPoint",txn,offset,pt));int p=h.readLong(pt);
			int back=h.alloc(4);h.eq("TXNPointToOffset "+offset,0,h.call("TXNPointToOffset",txn,p,back));h.eq("point round trip "+offset,offset,h.readLong(back));}
		h.call("TXNOffsetToPoint",txn,11,pt);int v11=(short)h.readWord(pt),h11=(short)h.readWord(pt+2);h.call("TXNOffsetToPoint",txn,0,pt);
		h.check("line 2 is below line 1",v11>(short)h.readWord(pt));h.eq("line starts share the left edge",(short)h.readWord(pt+2),h11);
		h.eq("a point outside the view",OUTSIDE_OF_FRAME,h.call("TXNPointToOffset",txn,(400<<16)|5,h.alloc(4)));
		// rectangles
		int view=h.alloc(8),dest=h.alloc(16),textRect=h.alloc(16);
		h.eq("TXNGetRectBounds",0,h.call("TXNGetRectBounds",txn,view,dest,textRect));
		h.eq("view top",10,(short)h.readWord(view));h.eq("destination right",390,h.readLong(dest+12));
		h.eq("text rect left",10,h.readLong(textRect+4));near(h,"text rect width is the longest line",(widths[1]+0x8000)>>16,h.readLong(textRect+12)-h.readLong(textRect+4),1);
		int lh=h.readLong(height)>>16;near(h,"text rect height is three lines",3*lh,h.readLong(textRect+8)-h.readLong(textRect),3);
		int nv=h.alloc(8);h.memory.writeWord(nv,20);h.memory.writeWord(nv+2,20);h.memory.writeWord(nv+4,200);h.memory.writeWord(nv+6,300);
		h.call("TXNSetViewRect",txn,nv);int got=h.alloc(8);h.call("TXNGetViewRect",txn,got);h.eq("TXNSetViewRect round trip",200,(short)h.readWord(got+4));
		h.eq("TXNSetRectBounds",0,h.call("TXNSetRectBounds",txn,0,longs(h,10,10,290,1000),0));h.call("TXNGetLineCount",txn,count);h.eq("a wide destination keeps three lines",3,h.readLong(count));
		h.call("TXNGetRectBounds",txn,0,dest,0);h.eq("destination right set",1000,h.readLong(dest+12));
		h.eq("TXNSetRectBounds narrow",0,h.call("TXNSetRectBounds",txn,0,longs(h,10,10,290,60),1));h.call("TXNGetLineCount",txn,count);h.check("a narrow destination wraps",h.readLong(count)>3);
		h.call("TXNRecalcTextLayout",txn);
		h.eq("TXNDrawInRectangle",0,h.call("TXNDrawInRectangle",txn,nv));
		// typing state, data filter and UPPs
		h.eq("not typing after TXNSetData",0,h.call("TXNIsTyping",txn));
		int filter=h.rt.nativeVector("Filter",(r,c)->r.ret(r.arg(0)+r.arg(1)));
		int upp=h.call("NewTXNIncomingDataFilterUPP",filter);h.eq("filter UPP",filter,upp);
		h.eq("TXNSetDataFilter",0,h.call("TXNSetDataFilter",txn,upp,0x1234));int u=h.alloc(4),rc=h.alloc(4);
		h.eq("TXNGetDataFilter",0,h.call("TXNGetDataFilter",txn,u,rc));h.eq("filter back",upp,h.readLong(u));h.eq("refCon back",0x1234,h.readLong(rc));
		h.eq("InvokeTXNIncomingDataFilterUPP",7,h.call("InvokeTXNIncomingDataFilterUPP",3,4,upp));h.call("DisposeTXNIncomingDataFilterUPP",upp);
		int mapper=h.rt.nativeVector("Mapper",(r,c)->r.ret(r.arg(0)*100+r.arg(1)));int mu=h.call("NewTXNActionKeyMapperUPP",mapper);h.check("a routine descriptor",h.rt.isRoutineDescriptor(mu));
		h.eq("InvokeTXNActionKeyMapperUPP",506,h.call("InvokeTXNActionKeyMapperUPP",5,6,mu));h.call("DisposeTXNActionKeyMapperUPP",mu);
		h.eq("no embedded objects",0,h.call("TXNCountElements",txn));
		h.eq("printing hooks",UNIMP_ERR,h.call("TXNBeginPrinting",txn,0));
		h.eq("a bad object",-50,h.call("TXNGetLineCount",h.alloc(16),count));
		h.call("TXNDeleteObject",txn);h.call("DisposeWindow",win);
	}

	static void services(PpcCarbonHarness h) throws Exception {
		h.eq("no active TSM document",0,h.call("TSMGetActiveDocument"));
		int id=h.alloc(4);h.eq("NewTSMDocument (a Carbon program needs no InitTSMAwareApplication)",0,h.call("NewTSMDocument",1,longs(h,0x75646f63),id,0)); // kUnicodeDocument
		int doc=h.readLong(id);h.eq("ActivateTSMDocument",0,h.call("ActivateTSMDocument",doc));
		h.eq("TSMGetActiveDocument",doc,h.call("TSMGetActiveDocument"));
		int rgn=h.call("NewRgn");h.eq("TSMSetInlineInputRegion",0,h.call("TSMSetInlineInputRegion",doc,0,rgn));
		h.eq("for a bad document",TSM_INVALID_DOC,h.call("TSMSetInlineInputRegion",0x1234,0,rgn));
		h.eq("DeactivateTSMDocument",0,h.call("DeactivateTSMDocument",doc));h.eq("none active again",0,h.call("TSMGetActiveDocument"));
		h.eq("TextServiceEventRef: no text service",0x80008001,h.call("TextServiceEventRef",0,0));
		h.eq("TSMGetDeadKeyState",0,h.call("TSMGetDeadKeyState",doc));
		// converters lock; private TEC calls answer unimpErr
		int info=h.alloc(4);h.eq("CreateTextToUnicodeInfoByEncoding",0,h.call("CreateTextToUnicodeInfoByEncoding",0,info));
		h.eq("LockTextToUnicodeInfo",0,h.call("LockTextToUnicodeInfo",h.readLong(info),1));h.eq("not a converter",-50,h.call("LockUnicodeToTextInfo",h.alloc(8),1));
		h.eq("UnicodeValidConversionLength",UNIMP_ERR,h.call("UnicodeValidConversionLength",0,0,0));
		// Language Analysis: nothing installed
		h.eq("LAOpenContext",LA_ENVIRONMENT_NOT_FOUND,h.call("LAOpenContext",0,h.alloc(4)));
		h.eq("LAGetEnvironmentProperty",LA_ENVIRONMENT_NOT_FOUND,h.call("LAGetEnvironmentProperty",0,0,0,0));
		h.eq("LAMorphemeAnalysisPriv",-50,h.call("LAMorphemeAnalysisPriv",0,0,0,0));
	}
}
