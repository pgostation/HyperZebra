import java.awt.image.BufferedImage;
import java.util.List;

/**
 * The Carbon Printing Manager (PpcPrinting) from a Carbon program: the session flow down to a captured page, the
 * non-session flow, dialog customization through an init procedure, flattening, old print records, page rects,
 * orientation and resolutions. Run with -Dhz68k.noprint=true -Dhz68k.noprintdialogs=true (pages are captured, not
 * printed; the dialogs confirm without showing).
 */
public final class PpcPrintingTest {
	static final int kPMLandscape=2,kPMPortrait=1,kPMCancel=128;

	/** A PMRect read back as {top, left, bottom, right}. */
	static double[] rect(PpcCarbonHarness h,int p) throws Exception {double[] r=new double[4];for(int i=0;i<4;i++)r[i]=dbl(h,p+8*i);return r;}
	static double dbl(PpcCarbonHarness h,int p) throws Exception {return Double.longBitsToDouble((long)h.readLong(p)<<32|h.readLong(p+4)&0xffffffffL);}
	static List<BufferedImage> printed(PpcCarbonHarness h){return h.rt.toolbox.print.lastPrinted;}
	static void clearPrinted(PpcCarbonHarness h){h.rt.toolbox.print.lastPrinted=null;}
	/** Draws a frame at (10,10)-(60,110) and a line in the current port. */
	static void draw(PpcCarbonHarness h,int port) throws Exception {
		h.call("SetPort",port);
		int r=h.alloc(8);h.call("SetRect",r,10,10,110,60);h.call("FrameRect",r);
		h.call("MoveTo",20,80);h.call("LineTo",100,80);
	}
	static void checkPage(PpcCarbonHarness h,BufferedImage page){
		h.eq("frame corner black",0,page.getRGB(10,10)&0xffffff);
		h.eq("frame side black",0,page.getRGB(10,40)&0xffffff);
		h.eq("line black",0,page.getRGB(50,80)&0xffffff);
		h.eq("inside white",0xffffff,page.getRGB(30,30)&0xffffff);
	}

	public static void main(String[] args) throws Exception {
		if(!Boolean.getBoolean("hz68k.noprintdialogs")||!Boolean.getBoolean("hz68k.noprint"))throw new AssertionError("run with -Dhz68k.noprint=true -Dhz68k.noprintdialogs=true");

		PpcCarbonHarness.run("PMSession",h->{
			int out=h.alloc(64);
			h.eq("PMCreateSession",0,h.call("PMCreateSession",out));int session=h.readLong(out);h.check("session",session!=0);
			h.eq("PMCreatePageFormat",0,h.call("PMCreatePageFormat",out));int format=h.readLong(out);
			h.eq("PMCreatePrintSettings",0,h.call("PMCreatePrintSettings",out));int settings=h.readLong(out);
			h.eq("default format",0,h.call("PMSessionDefaultPageFormat",session,format));
			h.eq("default settings",0,h.call("PMSessionDefaultPrintSettings",session,settings));
			h.eq("validate format",0,h.call("PMSessionValidatePageFormat",session,format,out));
			h.eq("validate settings",0,h.call("PMSessionValidatePrintSettings",session,settings,out));
			h.eq("bad session",-30879,h.call("PMSessionValidatePageFormat",format,format,out));
			h.eq("bad format",-30876,h.call("PMSessionValidatePageFormat",session,settings,out));
			// page and paper
			h.eq("adjusted page rect",0,h.call("PMGetAdjustedPageRect",format,out));double[] page=rect(h,out);
			h.eq("page top",0,(long)page[0]);h.eq("page left",0,(long)page[1]);h.check("page size "+page[2]+"x"+page[3],page[2]>100&&page[3]>100);
			h.eq("adjusted paper rect",0,h.call("PMGetAdjustedPaperRect",format,out));double[] paper=rect(h,out);
			h.check("paper encloses page",paper[0]<=0&&paper[1]<=0&&paper[2]>=page[2]&&paper[3]>=page[3]);
			h.eq("physical page size",0,h.call("PMGetPhysicalPageSize",format,out));double[] physical=rect(h,out);
			h.eq("resolution",0,h.call("PMGetResolution",format,out));double hRes=dbl(h,out),vRes=dbl(h,out+8);h.check("72 dpi",hRes==72&&vRes==72);
			h.eq("physical = adjusted at 72 dpi",(long)page[2],(long)physical[2]);
			// the printer
			h.eq("current printer",0,h.call("PMSessionGetCurrentPrinter",session,out));int printer=h.readLong(out);h.check("printer",printer!=0);
			h.eq("resolution count",0,h.call("PMPrinterGetPrinterResolutionCount",printer,out));int count=h.readLong(out);h.check("count "+count,count>=1);
			h.eq("first resolution",0,h.call("PMPrinterGetIndexedPrinterResolution",printer,1,out));h.eq("first is 72",72,(long)dbl(h,out));
			h.eq("out of range",-30877,h.call("PMPrinterGetIndexedPrinterResolution",printer,count+1,out));
			h.eq("max square",0,h.call("PMPrinterGetPrinterResolution",printer,0x6d617873,out));int max=(int)dbl(h,out);h.check("max "+max,max>=72);
			h.eq("driver creator",0,h.call("PMPrinterGetDriverCreator",printer,out));h.check("creator",h.readLong(out)!=0);
			h.eq("not PostScript",0,h.call("PMIsPostScriptDriver",out));h.eq("isPS",0,h.readByte(out));
			int vers=h.alloc(4+2+256+256);h.eq("release info",0,h.call("PMPrinterGetDriverReleaseInfo",printer,vers));h.eq("version 7",7,h.readByte(vers));h.eq("short version","7.0",h.readP(vers+6));
			// the document formats
			h.eq("QuickDraw format",0,h.call("PMSessionSetDocumentFormatGeneration",session,h.cfstr("com.apple.documentformat.default"),0,0));
			h.eq("PDF refused",-30873,h.call("PMSessionSetDocumentFormatGeneration",session,h.cfstr("application/pdf"),0,0));
			h.eq("sheets refused",-30873,h.call("PMSessionUseSheets",session,0,0));
			// session data
			int key=h.cfstr("key"),value=h.cfstr("value");
			h.eq("set data",0,h.call("PMSessionSetDataInSession",session,key,value));
			h.eq("get data",0,h.call("PMSessionGetDataFromSession",session,h.cfstr("key"),out));h.eq("data","value",h.text(h.readLong(out)));
			// the print dialog (confirmed by -Dhz68k.noprintdialogs), then two copies of one page
			h.eq("PMSetCopies",0,h.call("PMSetCopies",settings,2,0));
			h.eq("print dialog",0,h.call("PMSessionPrintDialog",session,settings,format,out));h.eq("accepted",1,h.readByte(out));
			h.eq("no session error",0,h.call("PMSessionError",session));
			h.eq("copies kept",0,h.call("PMGetCopies",settings,out));h.eq("copies",2,h.readLong(out));
			h.eq("page setup dialog",0,h.call("PMSessionPageSetupDialog",session,format,out));h.eq("setup accepted",1,h.readByte(out));
			clearPrinted(h);
			h.eq("no context before the document",-30871,h.call("PMSessionGetGraphicsContext",session,0,out));
			h.eq("begin document",0,h.call("PMSessionBeginDocument",session,settings,format));
			h.eq("begin page",0,h.call("PMSessionBeginPage",session,format,0));
			h.eq("graphics context",0,h.call("PMSessionGetGraphicsContext",session,h.cfstr("com.apple.graphicscontext.quickdraw"),out));int port=h.readLong(out);h.check("port",port!=0);
			h.eq("default context",0,h.call("PMSessionGetGraphicsContext",session,0,out));h.eq("same port",port,h.readLong(out));
			h.eq("no Core Graphics",-30873,h.call("PMSessionGetGraphicsContext",session,h.cfstr("com.apple.graphicscontext.coregraphics"),out));
			draw(h,port);
			h.eq("PostScript data (ignored)",0,h.call("PMSessionPostScriptData",session,h.cstr("%!"),2));
			h.eq("end page",0,h.call("PMSessionEndPage",session));
			h.eq("end document",0,h.call("PMSessionEndDocument",session));
			List<BufferedImage> pages=printed(h);h.check("pages captured",pages!=null);h.eq("one page",1,pages.size());
			h.eq("page width",(long)page[3],pages.get(0).getWidth());h.eq("page height",(long)page[2],pages.get(0).getHeight());
			checkPage(h,pages.get(0));
			// an abandoned document prints nothing
			clearPrinted(h);
			h.eq("begin document 2",0,h.call("PMSessionBeginDocument",session,settings,format));
			h.eq("begin page 2",0,h.call("PMSessionBeginPage",session,format,0));
			h.eq("set error",0,h.call("PMSessionSetError",session,kPMCancel));h.eq("session error",kPMCancel,h.call("PMSessionError",session));
			h.eq("end page 2 reports the abandon",kPMCancel,h.call("PMSessionEndPage",session));
			h.eq("end abandoned document",0,h.call("PMSessionEndDocument",session));
			h.check("nothing printed",printed(h)==null);
			h.eq("end without document",-30871,h.call("PMSessionEndDocument",session));
			// release
			h.eq("retain",0,h.call("PMRetain",format));h.eq("release 1",0,h.call("PMRelease",format));h.eq("still valid",0,h.call("PMGetAdjustedPageRect",format,out));
			h.eq("release format",0,h.call("PMRelease",format));h.eq("format gone",-30876,h.call("PMGetAdjustedPageRect",format,out));
			h.eq("release settings",0,h.call("PMRelease",settings));
			h.eq("release session",0,h.call("PMRelease",session));
			h.eq("session gone",-50,h.call("PMRelease",session));
		});

		PpcCarbonHarness.run("PMOldAPI",h->{
			int out=h.alloc(64);
			h.eq("PMBegin",0,h.call("PMBegin"));
			h.eq("PMNewPageFormat",0,h.call("PMNewPageFormat",out));int format=h.readLong(out);
			h.eq("PMNewPrintSettings",0,h.call("PMNewPrintSettings",out));int settings=h.readLong(out);
			h.eq("PMDefaultPageFormat",0,h.call("PMDefaultPageFormat",format));
			h.eq("PMDefaultPrintSettings",0,h.call("PMDefaultPrintSettings",settings));
			h.eq("PMValidatePageFormat",0,h.call("PMValidatePageFormat",format,out));
			h.eq("PMPageSetupDialog",0,h.call("PMPageSetupDialog",format,out));h.eq("setup accepted",1,h.readByte(out));
			h.eq("PMPrintDialog",0,h.call("PMPrintDialog",settings,format,out));h.eq("accepted",1,h.readByte(out));
			h.eq("PMError",0,h.call("PMError"));
			clearPrinted(h);
			h.eq("PMBeginDocument",0,h.call("PMBeginDocument",settings,format,out));int context=h.readLong(out);h.check("context",context!=0);
			h.eq("PMBeginPage",0,h.call("PMBeginPage",context,0));
			h.eq("PMGetGrafPtr",0,h.call("PMGetGrafPtr",context,out));int port=h.readLong(out);h.check("port",port!=0);
			draw(h,port);
			h.eq("PMEndPage",0,h.call("PMEndPage",context));
			h.eq("PMBeginPage 2",0,h.call("PMBeginPage",context,0));
			draw(h,port);
			h.eq("PMEndPage 2",0,h.call("PMEndPage",context));
			h.eq("PMEndDocument",0,h.call("PMEndDocument",context));
			List<BufferedImage> pages=printed(h);h.check("pages captured",pages!=null);h.eq("two pages",2,pages.size());
			checkPage(h,pages.get(0));checkPage(h,pages.get(1));
			// the dialog customization: the init procedure calls PMPrintDialogInit and appends an item
			final int[] seen=new int[4];
			int init=h.rt.newRoutineDescriptor(h.rt.nativeVector("TestPrintDialogInit",(r,c)->{
				try{int ps=r.arg(0),slot=r.arg(1);
					seen[0]=h.call("PMPrintDialogInit",ps,slot);int d=h.readLong(slot);
					int ref=h.alloc(4);seen[1]=h.call("PMGetDialogPtr",d,ref);int dialog=h.readLong(ref);seen[2]=dialog;
					int ditl=h.rt.toolbox.api.createHandle(new byte[]{0,0, 0,0,0,0, 0,10,0,10,0,30,0,100, (byte)0x88,2,'O','K'});
					h.call("AppendDITL",dialog,ditl,1);seen[3]=h.call("CountDITL",dialog);
					int proc=h.alloc(4);h.call("PMGetModalFilterProc",d,proc);h.check("standard filter",h.readLong(proc)!=0);
				}catch(Exception e){throw new RuntimeException(e);}
				r.ret(0);}),0x3c0,PpcRuntime.ISA_PPC);
			h.eq("PMPrintDialogMain",0,h.call("PMPrintDialogMain",settings,format,out,init));h.eq("main accepted",1,h.readByte(out));
			h.eq("PMPrintDialogInit",0,seen[0]);h.eq("PMGetDialogPtr",0,seen[1]);h.check("dialog",seen[2]!=0);h.eq("one appended item",1,(short)seen[3]);
			h.eq("PMSetError",0,h.call("PMSetError",kPMCancel));h.eq("PMError",kPMCancel,h.call("PMError"));h.call("PMSetError",0);
			h.eq("PMDisposePageFormat",0,h.call("PMDisposePageFormat",format));
			h.eq("PMDisposePrintSettings",0,h.call("PMDisposePrintSettings",settings));
			h.eq("PMEnd",0,h.call("PMEnd"));
		});

		PpcCarbonHarness.run("PMFlatten",h->{
			int out=h.alloc(64);
			h.call("PMCreateSession",out);int session=h.readLong(out);
			h.call("PMCreatePageFormat",out);int format=h.readLong(out);h.call("PMSessionDefaultPageFormat",session,format);
			h.call("PMCreatePrintSettings",out);int settings=h.readLong(out);h.call("PMSessionDefaultPrintSettings",session,settings);
			h.eq("portrait",0,h.call("PMGetOrientation",format,out));h.eq("orientation",kPMPortrait,h.readWord(out));
			h.call("PMGetAdjustedPageRect",format,out);double[] portrait=rect(h,out);
			// orientation, scale, extended data
			h.eq("PMSetOrientation",0,h.call("PMSetOrientation",format,kPMLandscape,0));
			h.eq("landscape",0,h.call("PMGetOrientation",format,out));h.eq("orientation",kPMLandscape,h.readWord(out));
			h.call("PMGetAdjustedPageRect",format,out);double[] landscape=rect(h,out);
			h.eq("landscape height",(long)portrait[3],(long)landscape[2]);h.eq("landscape width",(long)portrait[2],(long)landscape[3]);
			h.call("PMGetUnadjustedPageRect",format,out);double[] unadjusted=rect(h,out);h.eq("unadjusted stays portrait",(long)portrait[2],(long)unadjusted[2]);
			h.eq("orientation survives validation",0,h.call("PMSessionValidatePageFormat",session,format,out));
			h.call("PMGetOrientation",format,out);h.eq("still landscape",kPMLandscape,h.readWord(out));
			h.eq("PMSetScale",0,h.call("PMSetScale",new int[]{format,0,0},new double[]{50.0}));
			h.eq("PMGetScale",0,h.call("PMGetScale",format,out));h.check("scale 50",dbl(h,out)==50.0);
			int blob=h.cstr("abcdef");
			h.eq("set extended",0,h.call("PMSetPageFormatExtendedData",format,0x74657374,6,blob));
			// flatten and back
			h.eq("PMFlattenPageFormat",0,h.call("PMFlattenPageFormat",format,out));int flat=h.readLong(out);h.check("flat",flat!=0);
			h.eq("PMUnflattenPageFormat",0,h.call("PMUnflattenPageFormat",flat,out));int copy=h.readLong(out);h.check("new object",copy!=0&&copy!=format);
			h.call("PMGetOrientation",copy,out);h.eq("copy landscape",kPMLandscape,h.readWord(out));
			h.call("PMGetScale",copy,out);h.check("copy scale",dbl(h,out)==50.0);
			h.call("PMGetAdjustedPageRect",copy,out);double[] r=rect(h,out);h.eq("copy height",(long)landscape[2],(long)r[2]);h.eq("copy width",(long)landscape[3],(long)r[3]);
			int size=h.alloc(4);h.eq("extended size",0,h.call("PMGetPageFormatExtendedData",copy,0x74657374,size,0));h.eq("size",6,h.readLong(size));
			int buf=h.alloc(8);h.eq("extended data",0,h.call("PMGetPageFormatExtendedData",copy,0x74657374,size,buf));h.eq("data","abcdef",h.readC(buf));
			h.eq("missing extended",-30874,h.call("PMGetPageFormatExtendedData",copy,0x6e6f6e65,size,0));
			// print settings
			h.call("PMSetCopies",settings,3,0);h.call("PMSetFirstPage",settings,2,0);h.call("PMSetLastPage",settings,5,0);
			h.eq("PMSetJobName",0,h.call("PMSetJobName",settings,h.pstr("Report")));
			h.eq("PMSetPageRange",0,h.call("PMSetPageRange",settings,1,8));
			h.eq("PMFlattenPrintSettings",0,h.call("PMFlattenPrintSettings",settings,out));flat=h.readLong(out);
			h.eq("PMUnflattenPrintSettings",0,h.call("PMUnflattenPrintSettings",flat,out));int settings2=h.readLong(out);
			h.call("PMGetCopies",settings2,out);h.eq("copies",3,h.readLong(out));
			h.call("PMGetFirstPage",settings2,out);h.eq("first",2,h.readLong(out));
			h.call("PMGetLastPage",settings2,out);h.eq("last",5,h.readLong(out));
			int min=h.alloc(4),max=h.alloc(4);h.call("PMGetPageRange",settings2,min,max);h.eq("range min",1,h.readLong(min));h.eq("range max",8,h.readLong(max));
			int name=h.alloc(256);h.call("PMGetJobName",settings2,name);h.eq("job name","Report",h.readP(name));
			h.eq("PMGetJobNameCFString",0,h.call("PMGetJobNameCFString",settings2,out));h.eq("CF job name","Report",h.text(h.readLong(out)));
			h.call("PMSetLastPage",settings,-1,0);h.call("PMGetLastPage",settings,out);h.eq("all pages",9999,h.readLong(out));
			// old print records
			h.eq("PMSessionMakeOldPrintRecord",0,h.call("PMSessionMakeOldPrintRecord",session,settings2,copy,out));int old=h.readLong(out);
			h.eq("record size",120,h.call("GetHandleSize",old));int p=h.readLong(old);
			h.eq("iCopies",3,h.readWord(p+66));h.eq("iFstPage",2,h.readWord(p+62));
			int so=h.alloc(4),fo=h.alloc(4);
			h.eq("PMSessionConvertOldPrintRecord",0,h.call("PMSessionConvertOldPrintRecord",session,old,so,fo));
			h.call("PMGetCopies",h.readLong(so),out);h.eq("converted copies",3,h.readLong(out));
			h.call("PMGetOrientation",h.readLong(fo),out);h.eq("converted landscape",kPMLandscape,h.readWord(out));
			// resolution through PrGeneral setRsl
			h.call("PMSessionGetCurrentPrinter",session,out);int printer=h.readLong(out);
			h.call("PMPrinterGetPrinterResolution",printer,0x6d617873,out);int best=(int)dbl(h,out);
			if(best>=144){
				int res=h.alloc(16);long b=Double.doubleToLongBits(144);h.memory.writeLong(res,(int)(b>>>32));h.memory.writeLong(res+4,(int)b);h.memory.writeLong(res+8,(int)(b>>>32));h.memory.writeLong(res+12,(int)b);
				h.call("PMGetAdjustedPageRect",format,out);double[] before=rect(h,out);
				h.eq("PMSetResolution",0,h.call("PMSetResolution",format,res));
				h.call("PMGetResolution",format,out);h.check("144 dpi",dbl(h,out)==144);
				h.call("PMGetAdjustedPageRect",format,out);double[] after=rect(h,out);h.eq("still in points",(long)before[3],(long)after[3]);
				h.call("PMGetOrientation",format,out);h.eq("landscape kept",kPMLandscape,h.readWord(out));
				// the printing port is in the resolution's dots, the page rectangle in points: a program takes the resolution
				// as their ratio (Acrobat 5's GetResolutionFromPortBounds)
				h.eq("begin 144 dpi document",0,h.call("PMSessionBeginDocument",session,settings,format));h.eq("begin 144 dpi page",0,h.call("PMSessionBeginPage",session,format,0));
				h.call("PMSessionGetGraphicsContext",session,0,out);int port=h.readLong(out);int bounds=h.alloc(8);h.call("GetPortBounds",port,bounds);
				long portWidth=(short)h.readWord(bounds+6)-(short)h.readWord(bounds+2);h.eq("port in 144 dpi dots",Math.round((after[3]-after[1])*2),portWidth);
				h.call("PMSessionEndPage",session);h.call("PMSessionEndDocument",session);
			}else System.out.println("  (print resolution preference is 72 dpi: setRsl not tried)");
			for(int ref:new int[]{format,copy,h.readLong(fo)})h.eq("release format",0,h.call("PMRelease",ref));
			for(int ref:new int[]{settings,settings2,h.readLong(so)})h.eq("release settings",0,h.call("PMRelease",ref));
			h.eq("release session",0,h.call("PMRelease",session));
		});
		System.exit(0);
	}
}
