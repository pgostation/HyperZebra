import java.io.File;
import java.util.HashSet;
import java.util.Set;

/**
 * CarbonLib 1.6's additions in the printing area, called as a Carbon program calls them: the Carbon Printing Manager's
 * Mac OS X 10.2 calls (destinations, printer list, collation, no-dialog documents, job tickets on page formats and print
 * settings, PrintingCore's mutexes, logging and CF helpers), Navigation Services' file previews ('pnot' written by
 * NavCreatePreview, read and drawn by the preview calls), the Data Browser's header descriptions, item data type and the
 * further UPP types, and the CoreFoundation additions (localization codes, user, search paths, Mac encodings).
 */
public final class PpcCarbon16PrintTest {
	private PpcCarbon16PrintTest(){}

	static final int NOT_IMPLEMENTED=-30873,INVALID_PRINTER=-30880,OUT_OF_SCOPE=-30871,KEY_NOT_FOUND=-9589,ITEM_LOCKED=-9586,TICKET_LOCKED=-9587,UNKNOWN_TYPE=-9591;
	static final String PS="com.apple.print.PrintSettings.";

	static int out(PpcCarbonHarness h) throws Exception {return h.alloc(8);}
	static int cfNumberType(PpcCarbonHarness h) throws Exception {return h.call("CFNumberGetTypeID");}
	static double number(PpcCarbonHarness h,int n) throws Exception {int p=h.alloc(8);h.call("CFNumberGetValue",n,13,p);return Double.longBitsToDouble(((long)h.readLong(p)<<32)|(h.readLong(p+4)&0xffffffffL));}
	static void writeDouble(PpcCarbonHarness h,int p,double v) throws Exception {long b=Double.doubleToLongBits(v);h.memory.writeLong(p,(int)(b>>>32));h.memory.writeLong(p+4,(int)b);}
	static double readDouble(PpcCarbonHarness h,int p) throws Exception {return Double.longBitsToDouble(((long)h.readLong(p)<<32)|(h.readLong(p+4)&0xffffffffL));}
	static File scratchDir(){File d=new File(System.getProperty("java.io.tmpdir"),"hz68k-test/carbon16-print");d.mkdirs();return d;}
	static int fileURL(PpcCarbonHarness h,File f) throws Exception {return h.call("CFURLCreateWithFileSystemPath",0,h.cfstr(f.getAbsolutePath()),0,0);} // kCFURLPOSIXPathStyle

	// ------------------------------------------------------------------ Printing Manager

	static void printing(PpcCarbonHarness h) throws Exception {
		int o=out(h);
		h.eq("PMCreateSession",0,h.call("PMCreateSession",o));int session=h.readLong(o);
		h.eq("PMCreatePageFormat",0,h.call("PMCreatePageFormat",o));int format=h.readLong(o);
		h.eq("PMCreatePrintSettings",0,h.call("PMCreatePrintSettings",o));int settings=h.readLong(o);
		h.eq("default page format",0,h.call("PMSessionDefaultPageFormat",session,format));
		h.eq("default print settings",0,h.call("PMSessionDefaultPrintSettings",session,settings));

		// destinations: the printer only
		h.eq("PMSessionGetDestinationType",0,h.call("PMSessionGetDestinationType",session,settings,o));h.eq("printer destination",1,h.readWord(o));
		h.eq("set printer destination",0,h.call("PMSessionSetDestination",session,settings,1,0,0));
		h.eq("file destination not available",NOT_IMPLEMENTED,h.call("PMSessionSetDestination",session,settings,2,h.cfstr("application/pdf"),0));
		h.eq("bad destination",-50,h.call("PMSessionSetDestination",session,settings,9,0,0));
		h.memory.writeLong(o,-1);h.eq("PMSessionCopyDestinationFormat",0,h.call("PMSessionCopyDestinationFormat",session,settings,o));h.eq("no format for the printer",0,h.readLong(o));
		h.memory.writeLong(o,-1);h.eq("PMSessionCopyDestinationLocation",0,h.call("PMSessionCopyDestinationLocation",session,settings,o));h.eq("no location for the printer",0,h.readLong(o));
		h.eq("PMSessionCopyOutputFormatList",0,h.call("PMSessionCopyOutputFormatList",session,1,o));int formats=h.readLong(o);
		h.eq("one output format",1,h.call("CFArrayGetCount",formats));h.eq("PICT",  "application/vnd.apple.printing-pict",h.text(h.call("CFArrayGetValueAtIndex",formats,0)));
		h.memory.writeLong(o,-1);h.eq("no file output",NOT_IMPLEMENTED,h.call("PMSessionCopyOutputFormatList",session,2,o));h.eq("cleared",0,h.readLong(o));
		h.eq("bad session",-30879,h.call("PMSessionGetDestinationType",settings,settings,o));

		// printers
		int index=out(h),current=out(h);
		h.eq("PMSessionCreatePrinterList",0,h.call("PMSessionCreatePrinterList",session,o,index,current));int printers=h.readLong(o);
		h.eq("one printer",1,h.call("CFArrayGetCount",printers));h.eq("its name","HyperZebra Printer",h.text(h.call("CFArrayGetValueAtIndex",printers,0)));
		h.eq("current index",0,h.readLong(index));int printer=h.readLong(current);
		int cur=out(h);h.call("PMSessionGetCurrentPrinter",session,cur);h.eq("the current printer",printer,h.readLong(cur));
		h.eq("PMSessionSetCurrentPrinter",0,h.call("PMSessionSetCurrentPrinter",session,h.cfstr("HyperZebra Printer")));
		h.eq("no such printer",INVALID_PRINTER,h.call("PMSessionSetCurrentPrinter",session,h.cfstr("LaserWriter")));
		h.eq("PMPrinterGetMakeAndModelName",0,h.call("PMPrinterGetMakeAndModelName",printer,o));h.eq("make and model","HyperZebra Printer",h.text(h.readLong(o)));
		h.eq("not a printer",INVALID_PRINTER,h.call("PMPrinterGetMakeAndModelName",format,o));
		h.eq("PMPrinterIsPostScriptCapable",0,h.call("PMPrinterIsPostScriptCapable",printer)&0xff);
		h.eq("PMSessionCreatePageFormatList",0,h.call("PMSessionCreatePageFormatList",session,printer,o));int list=h.readLong(o);
		h.eq("one paper",1,h.call("CFArrayGetCount",list));int listed=h.call("CFArrayGetValueAtIndex",list,0);
		int orient=out(h);h.eq("a real page format",0,h.call("PMGetOrientation",listed,orient));
		int rect=h.alloc(32);h.eq("its page",0,h.call("PMGetAdjustedPageRect",listed,rect));h.check("page has a size",readDouble(h,rect+16)>readDouble(h,rect));
		h.call("CFRelease",list);h.eq("released with the array",-30876,h.call("PMGetOrientation",listed,orient));

		// collation, paper rectangle, AppKit
		int b=out(h);h.eq("PMGetCollate",0,h.call("PMGetCollate",settings,b));h.eq("collates by default",1,h.readByte(b));
		h.eq("PMSetCollate",0,h.call("PMSetCollate",settings,0));h.call("PMGetCollate",settings,b);h.eq("collate off",0,h.readByte(b));
		h.eq("PMFlattenPrintSettings",0,h.call("PMFlattenPrintSettings",settings,o));int flat=h.readLong(o);
		h.eq("PMUnflattenPrintSettings",0,h.call("PMUnflattenPrintSettings",flat,o));int copy=h.readLong(o);h.call("PMGetCollate",copy,b);h.eq("flattened collate",0,h.readByte(b));
		h.eq("PMSetAdjustedPaperRect",NOT_IMPLEMENTED,h.call("PMSetAdjustedPaperRect",format,rect));
		h.eq("PMPrepareAppKitPrintDialog",NOT_IMPLEMENTED,h.call("PMPrepareAppKitPrintDialog",session,settings,format));
		h.eq("PMPrepareAppKitPageSetupDialog",NOT_IMPLEMENTED,h.call("PMPrepareAppKitPageSetupDialog",session,format));

		// a document without the status dialog
		h.eq("PMSessionBeginDocumentNoDialog",0,h.call("PMSessionBeginDocumentNoDialog",session,settings,format));
		h.eq("PMSessionBeginPageNoDialog",0,h.call("PMSessionBeginPageNoDialog",session,format,0));
		h.eq("graphics context",0,h.call("PMSessionGetGraphicsContext",session,0,o));h.check("a port",h.readLong(o)!=0);
		h.eq("PMSessionEndPageNoDialog",0,h.call("PMSessionEndPageNoDialog",session));
		h.eq("PMSessionEndDocumentNoDialog",0,h.call("PMSessionEndDocumentNoDialog",session));
		h.check("the page was printed",h.rt.toolbox.print.lastPrinted!=null&&h.rt.toolbox.print.lastPrinted.size()==1);
		h.eq("no document open",OUT_OF_SCOPE,h.call("PMSessionEndDocumentNoDialog",session));
		h.call("PMRelease",copy);h.call("PMRelease",session);
		tickets(h,format,settings);
	}

	static void tickets(PpcCarbonHarness h,int format,int settings) throws Exception {
		int o=out(h);
		h.call("PMSetCopies",settings,3,0);
		h.eq("copies from the settings' ticket",0,h.call("PMTicketGetTypedItem",settings,0,0,h.cfstr(PS+"PMCopies"),cfNumberType(h),o));h.eq("3 copies",3.0,number(h,h.readLong(o)));
		h.eq("key first",0,h.call("PMTicketGetTypedItem",settings,h.cfstr(PS+"PMCollate"),0,0,0,o));h.eq("collate false",0,h.call("CFBooleanGetValue",h.readLong(o))&0xff);
		h.eq("wrong type",UNKNOWN_TYPE,h.call("PMTicketGetTypedItem",settings,0,0,h.cfstr(PS+"PMCopies"),h.call("CFStringGetTypeID"),o));h.eq("cleared",0,h.readLong(o));
		h.eq("no such key",KEY_NOT_FOUND,h.call("PMTicketGetTypedItem",settings,0,0,h.cfstr("com.example.nothing"),0,o));
		h.eq("orientation from the format's ticket",0,h.call("PMTicketGetTypedItem",format,0,0,h.cfstr("com.apple.print.PageFormat.PMOrientation"),0,o));h.eq("portrait",1.0,number(h,h.readLong(o)));
		// items of a client
		int client=h.cfstr("com.example.test"),key=h.cfstr("com.example.test.Tray"),value=h.cfstr("upper");
		h.eq("AddItem",0,h.call("AddItem",settings,client,key,value,0));
		h.eq("SearchLeafForItem",0,h.call("SearchLeafForItem",settings,key,0,o));h.eq("the item","upper",h.text(h.readLong(o)));
		h.eq("the Printing Manager's items are locked",ITEM_LOCKED,h.call("AddItem",settings,client,h.cfstr(PS+"PMCopies"),value,0));
		h.eq("UpdateItem",0,h.call("UpdateItem",settings,client,key,h.cfstr("lower"),0));h.call("SearchLeafForItem",settings,key,0,o);h.eq("updated","lower",h.text(h.readLong(o)));
		h.eq("UpdateItem of a missing key",KEY_NOT_FOUND,h.call("UpdateItem",settings,client,h.cfstr("com.example.none"),value,0));
		h.eq("LockOrUnlockItem",0,h.call("LockOrUnlockItem",settings,client,key,1));
		h.eq("locked against others",ITEM_LOCKED,h.call("AddItem",settings,h.cfstr("com.example.other"),key,value,0));
		h.eq("the owner may",0,h.call("AddItem",settings,client,key,value,0));
		h.eq("PMTicketLock",0,h.call("PMTicketLock",settings));h.eq("ticket locked",TICKET_LOCKED,h.call("AddItem",settings,client,key,value,0));
		h.eq("PMTicketUnlock",0,h.call("PMTicketUnlock",settings));h.eq("unlocked",0,h.call("AddItem",settings,client,key,value,0));
		int arr=out(h),dict=out(h);
		h.eq("GetItemArrayAndDict",0,h.call("GetItemArrayAndDict",settings,key,0,arr,dict));h.eq("one item",1,h.call("CFArrayGetCount",h.readLong(arr)));
		h.eq("its client","com.example.test",h.text(h.call("CFDictionaryGetValue",h.readLong(dict),h.cfstr("com.apple.print.ticket.client"))));
		h.eq("RemoveMetaData",0,h.call("RemoveMetaData",h.readLong(dict)));h.eq("client gone",0,h.call("CFDictionaryGetValue",h.readLong(dict),h.cfstr("com.apple.print.ticket.client")));
		h.eq("KeyIsInternal",1,h.call("KeyIsInternal",h.cfstr("com.apple.print.ticket.type"))&0xff);h.eq("not internal",0,h.call("KeyIsInternal",key)&0xff);
		int built=h.call("BuildItemDictionary",client,key,value,1);h.eq("built item",value,h.call("CFDictionaryGetValue",built,key));
		h.eq("FindEnumTicketType",4,h.call("FindEnumTicketType",h.cfstr("com.apple.print.PageFormatTicket")));h.eq("of a ticket",5,h.call("FindEnumTicketType",settings));
		h.eq("unknown type",-1,h.call("FindEnumTicketType",h.cfstr("com.example.Ticket")));
		h.eq("CreateSubTicketKey","com.apple.print.PaperInfoTicket.2",h.text(h.call("CreateSubTicketKey",h.cfstr("com.apple.print.PaperInfoTicket"),2)));
		// a ticket as a CFDictionary with a sub-ticket
		int top=h.call("CFDictionaryCreateMutable",0,0,h.data("kCFTypeDictionaryKeyCallBacks"),h.data("kCFTypeDictionaryValueCallBacks"));
		int typeKey=h.cfstr("com.apple.print.ticket.type");h.call("CFDictionarySetValue",top,typeKey,h.cfstr("com.apple.print.JobTicket"));
		int paper=h.call("CFDictionaryCreateMutable",0,0,h.data("kCFTypeDictionaryKeyCallBacks"),h.data("kCFTypeDictionaryValueCallBacks"));
		h.call("CFDictionarySetValue",paper,typeKey,h.cfstr("com.apple.print.PaperInfoTicket"));h.call("CFDictionarySetValue",top,h.cfstr("com.apple.print.PaperInfoTicket"),paper);
		int paperName=h.cfstr("com.apple.print.PaperInfo.PMPaperName");
		h.eq("AddItem to the sub-ticket",0,h.call("AddItem",paper,client,paperName,h.cfstr("A4"),0));
		h.eq("not in the leaf",KEY_NOT_FOUND,h.call("SearchLeafForItem",top,paperName,0,o));
		h.eq("SearchNodeForItem",0,h.call("SearchNodeForItem",top,paperName,0,0,o));h.eq("found below","A4",h.text(h.readLong(o)));
		h.eq("FindSubDict",0,h.call("FindSubDict",top,h.cfstr("com.apple.print.PaperInfoTicket"),1,o));h.eq("the sub-ticket",paper,h.readLong(o));
		h.eq("FindAllSubTickets",0,h.call("FindAllSubTickets",top,0,o));h.eq("one sub-ticket",1,h.call("CFArrayGetCount",h.readLong(o)));
		h.call("CFDictionarySetValue",top,h.cfstr("com.example.Old"),h.cfstr("bare"));
		h.eq("UpdateOldTicket",0,h.call("UpdateOldTicket",top));
		int old=h.call("CFDictionaryGetValue",top,h.cfstr("com.example.Old"));h.eq("wrapped as an item",1,h.call("ValidItem",old)&0xff);h.eq("a bare value is no item",0,h.call("ValidItem",value)&0xff);
		h.eq("API version","00.20",h.text(h.call("CFDictionaryGetValue",top,h.cfstr("com.apple.print.ticket.APIVersion"))));
		// retain count
		h.eq("PMTicketSetRetainCount",0,h.call("PMTicketSetRetainCount",format,2));
		h.call("PMRelease",format);h.eq("still there",0,h.call("PMGetOrientation",format,o));h.call("PMRelease",format);h.eq("gone",-30876,h.call("PMGetOrientation",format,o));
		h.call("PMRelease",settings);
	}

	static void printingCore(PpcCarbonHarness h) throws Exception {
		int o=out(h);
		// mutexes
		h.eq("PMMutexCreate",0,h.call("PMMutexCreate",o));int m=h.readLong(o);
		h.eq("PMMutexLock",0,h.call("PMMutexLock",m));h.eq("recursive TryLock",0,h.call("PMMutexTryLock",m));
		h.eq("unlock",0,h.call("PMMutexUnlock",m));h.eq("unlock",0,h.call("PMMutexUnlock",m));h.eq("not locked",OUT_OF_SCOPE,h.call("PMMutexUnlock",m));
		h.eq("PMMutexRetain",0,h.call("PMMutexRetain",m));h.eq("release",0,h.call("PMMutexRelease",m));h.eq("release",0,h.call("PMMutexRelease",m));h.eq("gone",-50,h.call("PMMutexLock",m));
		h.check("PMThreadGetID",h.call("PMThreadGetID")!=0);
		h.eq("PMLogInit",0,h.call("PMLogInit"));h.eq("PMLogAdd",0,h.call("PMLogAdd",1,h.cstr("hello")));h.check("pmLogControls",h.data("pmLogControls")!=0);
		// CF helpers
		int rect=h.alloc(32);writeDouble(h,rect,1);writeDouble(h,rect+8,2);writeDouble(h,rect+16,300);writeDouble(h,rect+24,400.5);
		int a=h.call("PMCreateCFArrayFromPMRect",rect);h.eq("four numbers",4,h.call("CFArrayGetCount",a));
		int back=h.alloc(32);h.eq("PMCreatePMRectFromCFArray",0,h.call("PMCreatePMRectFromCFArray",a,back));h.eq("right",400.5,readDouble(h,back+24));h.eq("top",1.0,readDouble(h,back));
		int res=h.alloc(16);writeDouble(h,res,144);writeDouble(h,res+8,72);int ra=h.call("PMCreateCFArrayFromPMResolution",res);
		h.eq("PMCreatePMResolutionFromCFArray",0,h.call("PMCreatePMResolutionFromCFArray",ra,back));h.eq("hRes",144.0,readDouble(h,back));h.eq("vRes",72.0,readDouble(h,back+8));
		h.eq("not an array of numbers",-50,h.call("PMCreatePMRectFromCFArray",ra,back));
		h.eq("PMCreateCFNumberFromDouble",2.5,number(h,h.call("PMCreateCFNumberFromDouble",new int[]{0,0},new double[]{2.5})));
		h.eq("PMCreateCFNumberFromSInt32",-7.0,number(h,h.call("PMCreateCFNumberFromSInt32",-7)));
		h.eq("PMCreateCFStringFromCFIndex","42",h.text(h.call("PMCreateCFStringFromCFIndex",42)));
		h.eq("PMCreateCFStringFromCString","Letter",h.text(h.call("PMCreateCFStringFromCString",h.cstr("Letter"))));
		h.eq("PMCreateCFStringFromPString","A4",h.text(h.call("PMCreateCFStringFromPString",h.pstr("A4"))));
		int cs=h.call("PMCreateCStringFromCFString",h.cfstr("Legal"));h.eq("PMCreateCStringFromCFString","Legal",h.readC(cs));h.call("DisposePtr",cs);
		int strings=h.call("PMCreateCFArray");h.eq("empty",0,h.call("CFArrayGetCount",strings));h.call("CFArrayAppendValue",strings,h.cfstr("x"));h.eq("mutable",1,h.call("CFArrayGetCount",strings));
		h.eq("array of strings",1,h.call("PMCFTypeIsStringOrArrayOfStrings",strings)&0xff);h.eq("string",1,h.call("PMCFTypeIsStringOrArrayOfStrings",h.cfstr("y"))&0xff);
		h.eq("numbers are not",0,h.call("PMCFTypeIsStringOrArrayOfStrings",ra)&0xff);
		// files
		File plist=new File(scratchDir(),"ticket.plist"),data=new File(scratchDir(),"ticket.data");plist.delete();data.delete();
		int dict=h.call("CFDictionaryCreateMutable",0,0,h.data("kCFTypeDictionaryKeyCallBacks"),h.data("kCFTypeDictionaryValueCallBacks"));h.call("CFDictionarySetValue",dict,h.cfstr("rect"),a);
		h.eq("PMWriteCFPropertyListToFile",0,h.call("PMWriteCFPropertyListToFile",dict,fileURL(h,plist)));h.check("written",plist.isFile());
		h.eq("PMReadCFPropertyListFromFile",0,h.call("PMReadCFPropertyListFromFile",fileURL(h,plist),o));h.eq("same property list",1,h.call("CFEqual",dict,h.readLong(o))&0xff);
		int bytes=h.alloc(4);h.memory.writeLong(bytes,0x50726e74);int cfdata=h.call("CFDataCreate",0,bytes,4);
		h.eq("PMWriteCFDataToFile",0,h.call("PMWriteCFDataToFile",fileURL(h,data),cfdata));h.eq("file length",4,data.length());
		h.eq("PMReadCFDataFromFile",0,h.call("PMReadCFDataFromFile",fileURL(h,data),o));h.eq("same data",1,h.call("CFEqual",cfdata,h.readLong(o))&0xff);
		h.memory.writeLong(o,-1);h.eq("missing file",-43,h.call("PMReadCFDataFromFile",fileURL(h,new File(scratchDir(),"none")),o));h.eq("cleared",0,h.readLong(o));
		// preferences
		int app=h.readLong(h.data("kCFPreferencesCurrentApplication")),prefKey=h.cfstr("PMTestPapers");
		h.call("CFPreferencesSetAppValue",prefKey,strings,app);
		int prefs=h.call("PMCFPrefsCopyMutableArray",prefKey,app);h.eq("preference copied",1,h.call("CFArrayGetCount",prefs));h.call("CFArrayAppendValue",prefs,h.cfstr("z"));h.eq("a mutable copy",2,h.call("CFArrayGetCount",prefs));
		h.eq("no preference",0,h.call("PMCFPrefsCopyMutableArray",h.cfstr("PMTestNothing"),app));
		h.call("CFPreferencesSetAppValue",prefKey,0,app);
	}

	// ------------------------------------------------------------------ Navigation Services previews

	static void previews(PpcCarbonHarness h) throws Exception {
		File doc=new File(scratchDir(),"preview doc");doc.delete();new File(scratchDir(),"._preview doc").delete();
		java.nio.file.Files.write(doc.toPath(),new byte[]{1,2,3});
		int spec=h.alloc(80);h.rt.toolbox.files.writeFileSpec(spec,doc);int desc=h.alloc(8);
		h.eq("AECreateDesc",0,h.call("AECreateDesc",0x66737320,spec,70,desc));
		int o=out(h);
		h.eq("NavCreatePreviewReference",0,h.call("NavCreatePreviewReference",o));int preview=h.readLong(o);
		h.eq("NavSetupPreview",0,h.call("NavSetupPreview",preview,desc));h.eq("no preview yet",0,h.call("NavHasPreview",preview)&0xff);
		int area=h.alloc(8);h.call("SetRect",area,10,20,110,70); // left 10, top 20, right 110, bottom 70
		h.eq("NavSetPreviewArea",0,h.call("NavSetPreviewArea",preview,area));
		int got=h.alloc(8);h.eq("NavGetPreviewArea",0,h.call("NavGetPreviewArea",preview,got));h.eq("top",20,h.readWord(got));h.eq("right",110,h.readWord(got+6));
		h.eq("nothing to draw",-192,h.call("NavDrawPreview",preview));
		// a picture: version 1, frame (0,0)-(40,200), a filled rectangle
		byte[] pict={0,0, 0,0,0,0,0,40,0,(byte)200, 0x11,0x01, 0x34, 0,0,0,0,0,40,0,(byte)200, (byte)0xff};pict[1]=(byte)pict.length;
		int data=h.alloc(pict.length);h.memory.load(data,pict);
		h.eq("NavCreatePreview",0,h.call("NavCreatePreview",desc,0x50494354,data,pict.length));
		h.check("a 'pnot' in the resource fork",ResourceFile68k.open(doc).get(ResourceFile68k.fourcc("pnot"),0)!=null);
		h.eq("set up again",0,h.call("NavSetupPreview",preview,desc));h.eq("NavHasPreview",1,h.call("NavHasPreview",preview)&0xff);
		// drawn into a window
		int rect=h.alloc(8);h.call("SetRect",rect,50,50,250,250);h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0,rect,o));int window=h.readLong(o);
		h.call("ShowWindow",window);h.call("SetPortWindowPort",window);
		h.eq("NavDrawPreview",0,h.call("NavDrawPreview",preview));
		int pix=h.alloc(8);h.call("GetCPixel",60,45,pix);h.eq("the picture drawn in its area (black)",0,h.readWord(pix));
		h.call("GetCPixel",5,5,pix);h.eq("outside the area untouched (white)",0xffff,h.readWord(pix));
		int ev=h.alloc(16);h.memory.writeWord(ev,0);h.eq("a null event is not the preview's",0,h.call("NavHandlePreviewEvent",preview,ev)&0xff);
		h.eq("a new preview replaces the old",0,h.call("NavCreatePreview",desc,0x50494354,data,pict.length));
		h.eq("one picture resource",1,ResourceFile68k.open(doc).ofType(ResourceFile68k.fourcc("PICT")).size());
		h.eq("NavDisposePreviewReference",0,h.call("NavDisposePreviewReference",preview));h.eq("disposed",-50,h.call("NavDisposePreviewReference",preview));
		h.eq("no data for a document",-50,h.call("NavCreatePreview",desc,0x50494354,0,0));
		h.call("DisposeWindow",window);
	}

	// ------------------------------------------------------------------ Data Browser

	static final int LIST_VIEW=0x6c737476,TEXT=0x74657874,NAME=1024;
	static void dataBrowser(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;
		int rect=h.alloc(8);h.call("SetRect",rect,50,50,450,350);int o=out(h);
		h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0x1f,rect,o));int window=h.readLong(o);h.call("ShowWindow",window);h.call("SetPortWindowPort",window);
		h.call("SetRect",rect,10,10,310,210);h.eq("CreateDataBrowserControl",0,h.call("CreateDataBrowserControl",window,rect,LIST_VIEW,o));int browser=h.readLong(o);
		final Set<Integer> types=new HashSet<Integer>();
		int dataTv=rt.nativeVector("test16 itemData",(r,c)->{int ref=r.arg(3),property=r.arg(2);int t=r.allocate(4,4);
			try{if(h.call("GetDataBrowserItemDataType",ref,t)==0)types.add(h.memory.readLong(t));
				if(property==NAME){h.call("SetDataBrowserItemDataText",ref,h.cfstr("item "+r.arg(1)));r.ret(0);return;}}catch(Exception e){throw new RuntimeException(e);}
			r.ret(-4972);});
		int callbacks=h.alloc(44);h.call("InitDataBrowserCallbacks",callbacks);
		int dataUPP=h.call("NewDataBrowserGetSetItemDataUPP",dataTv);h.check("a routine descriptor",dataUPP!=0&&rt.isRoutineDescriptor(dataUPP));
		h.memory.writeLong(callbacks+4,dataUPP);h.eq("SetDataBrowserCallbacks",0,h.call("SetDataBrowserCallbacks",browser,callbacks));
		int col=h.alloc(64);h.memory.writeLong(col,NAME);h.memory.writeLong(col+4,TEXT);h.memory.writeLong(col+8,(1<<17)|(1<<18));
		int hd=col+12;h.memory.writeWord(hd+4,40);h.memory.writeWord(hd+6,400);h.memory.writeLong(hd+10,h.cfstr("Name"));h.memory.writeWord(hd+14,1);h.memory.writeWord(hd+26,1);
		h.eq("AddDataBrowserListViewColumn",0,h.call("AddDataBrowserListViewColumn",browser,col,-1));
		int desc=h.alloc(46);
		h.eq("GetDataBrowserListViewHeaderDesc",0,h.call("GetDataBrowserListViewHeaderDesc",browser,NAME,desc));
		h.eq("title","Name",h.text(h.readLong(desc+10)));h.eq("minimum",40,h.readWord(desc+4));h.eq("maximum",400,h.readWord(desc+6));h.eq("just",1,h.readWord(desc+26));
		h.memory.writeWord(desc+4,60);h.memory.writeLong(desc+10,h.cfstr("Title"));h.memory.writeWord(desc+14,2);h.memory.writeWord(desc+40,1);h.memory.writeLong(desc+42,0x1234);
		h.eq("SetDataBrowserListViewHeaderDesc",0,h.call("SetDataBrowserListViewHeaderDesc",browser,NAME,desc));
		int again=h.alloc(46);h.call("GetDataBrowserListViewHeaderDesc",browser,NAME,again);
		h.eq("new title","Title",h.text(h.readLong(again+10)));h.eq("new minimum",60,h.readWord(again+4));h.eq("initial order",2,h.readWord(again+14));h.eq("content type",1,h.readWord(again+40));h.eq("content",0x1234,h.readLong(again+42));
		h.eq("unknown column",-4972,h.call("GetDataBrowserListViewHeaderDesc",browser,999,again));
		h.memory.writeLong(again,1);h.eq("unknown version",-50,h.call("SetDataBrowserListViewHeaderDesc",browser,NAME,again));
		// item data types seen by the data callback
		int ids=h.alloc(8);h.memory.writeLong(ids,1);h.memory.writeLong(ids+4,2);
		h.eq("disclosure column",0,h.call("SetDataBrowserListViewDisclosureColumn",browser,NAME,1));
		h.eq("AddDataBrowserItems",0,h.call("AddDataBrowserItems",browser,0,2,ids,0));h.call("Draw1Control",browser);
		h.check("text type seen",types.contains(TEXT));h.check("container property seen as a check box",types.contains(0x63686278));
		h.eq("outside a callback",-50,h.call("GetDataBrowserItemDataType",h.alloc(16),o));
		// the further UPPs
		final int[] seen=new int[4];
		int cmpTv=rt.nativeVector("test16 compare",(r,c)->{seen[0]=r.arg(1);seen[1]=r.arg(2);r.ret(1);});
		int cmp=h.call("NewDataBrowserCompareUPP",cmpTv);h.eq("InvokeDataBrowserCompareUPP",1,h.call("InvokeDataBrowserCompareUPP",browser,5,6,NAME,cmp)&0xff);h.eq("items",5,seen[0]);h.eq("items",6,seen[1]);
		h.call("DisposeDataBrowserCompareUPP",cmp);
		int noteTv=rt.nativeVector("test16 notify",(r,c)->{seen[0]=r.arg(1);seen[1]=r.arg(2);seen[2]=r.arg(3);});
		int note=h.call("NewDataBrowserItemNotificationWithItemUPP",noteTv);h.call("InvokeDataBrowserItemNotificationWithItemUPP",browser,7,14,0x4444,note);
		h.eq("item",7,seen[0]);h.eq("message",14,seen[1]);h.eq("item data",0x4444,seen[2]);h.call("DisposeDataBrowserItemNotificationWithItemUPP",note);
		int helpTv=rt.nativeVector("test16 help",(r,c)->{seen[3]=r.arg(3);});
		int help=h.call("NewDataBrowserGetHelpContentUPP",helpTv);h.call("InvokeDataBrowserGetHelpContentUPP",browser,1,NAME,1,0,0,help);h.eq("HMContentRequest",1,seen[3]);h.call("DisposeDataBrowserGetHelpContentUPP",help);
		h.eq("InvokeDataBrowserGetSetItemDataUPP",-4972,h.call("InvokeDataBrowserGetSetItemDataUPP",browser,1,99,0,0,dataUPP));h.call("DisposeDataBrowserGetSetItemDataUPP",dataUPP);
		h.call("DisposeWindow",window);
	}

	// ------------------------------------------------------------------ CoreFoundation

	static void coreFoundation(PpcCarbonHarness h) throws Exception {
		int lang=h.alloc(4),region=h.alloc(4),script=h.alloc(4),enc=h.alloc(4);
		h.eq("Japanese",1,h.call("CFBundleGetLocalizationInfoForLocalization",h.cfstr("Japanese"),lang,region,script,enc)&0xff);
		h.eq("langJapanese",11,h.readLong(lang));h.eq("verJapan",14,h.readLong(region));h.eq("smJapanese",1,h.readLong(script));h.eq("MacJapanese",1,h.readLong(enc));
		h.call("CFBundleGetLocalizationInfoForLocalization",h.cfstr("en_GB"),lang,region,script,enc);h.eq("en_GB language",0,h.readLong(lang));h.eq("verBritain",2,h.readLong(region));
		h.call("CFBundleGetLocalizationInfoForLocalization",h.cfstr("zh-CN"),lang,region,script,enc);h.eq("Simplified Chinese",33,h.readLong(lang));h.eq("smSimpChinese",25,h.readLong(script));
		h.eq("unknown",0,h.call("CFBundleGetLocalizationInfoForLocalization",h.cfstr("Klingon"),lang,region,script,enc)&0xff);h.eq("no language",-1,h.readLong(lang));
		h.eq("from a region","ja_JP",h.text(h.call("CFBundleCopyLocalizationForLocalizationInfo",11,14,1,1)));
		h.eq("from a language","fr",h.text(h.call("CFBundleCopyLocalizationForLocalizationInfo",1,-1,-1,-1)));
		h.eq("from an encoding","ko",h.text(h.call("CFBundleCopyLocalizationForLocalizationInfo",-1,-1,-1,3)));
		h.eq("nothing",0,h.call("CFBundleCopyLocalizationForLocalizationInfo",-1,-1,-1,-1));
		h.eq("CFGetUserName: the owner name","HyperZebra",h.text(h.call("CFGetUserName")));
		int home=h.call("CFCopyHomeDirectoryURLForUser",0);h.check("a home",home!=0);
		h.eq("the startup disk",h.rt.toolbox.files.systemFolder.getParentFile().getCanonicalFile(),h.rt.libraries.coreFoundation.fileOf(h.rt.libraries.coreFoundation.url(home)).getCanonicalFile());
		h.eq("no other users",0,h.call("CFCopyHomeDirectoryURLForUser",h.cfstr("somebody else")));
		int lib=h.call("CFCopySearchPathForDirectoriesInDomains",5,8,1);h.eq("the System Folder for the system Library",1,h.call("CFArrayGetCount",lib));
		h.eq("nothing for developer folders",0,h.call("CFArrayGetCount",h.call("CFCopySearchPathForDirectoriesInDomains",6,0xffff,1)));
		h.eq("Shift-JIS",1,h.call("CFStringGetMostCompatibleMacStringEncoding",0x0a01));
		h.eq("Latin-1",0,h.call("CFStringGetMostCompatibleMacStringEncoding",0x0201));
		h.eq("cp1251",7,h.call("CFStringGetMostCompatibleMacStringEncoding",0x0502));
		h.eq("EUC-KR",3,h.call("CFStringGetMostCompatibleMacStringEncoding",0x0940));
		h.eq("UTF-8",0x100,h.call("CFStringGetMostCompatibleMacStringEncoding",0x08000100));
		h.eq("a Mac encoding stays",0x23,h.call("CFStringGetMostCompatibleMacStringEncoding",0x23));
		h.eq("unknown",-1,h.call("CFStringGetMostCompatibleMacStringEncoding",0x0bff));
		// CFBundleGetDataPointersForNames: the main bundle's data exports (the harness program has none: NULLs written)
		int names=h.call("CFArrayCreateMutable",0,0,h.data("kCFTypeArrayCallBacks"));h.call("CFArrayAppendValue",names,h.cfstr("nothing"));
		int table=h.alloc(4);h.memory.writeLong(table,-1);h.call("CFBundleGetDataPointersForNames",h.call("CFBundleGetMainBundle"),names,table);h.eq("missing symbol",0,h.readLong(table));
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("print16PM",PpcCarbon16PrintTest::printing);
		PpcCarbonHarness.run("print16Core",PpcCarbon16PrintTest::printingCore);
		PpcCarbonHarness.run("print16NavPreview",PpcCarbon16PrintTest::previews);
		PpcCarbonHarness.run("print16DataBrowser",PpcCarbon16PrintTest::dataBrowser);
		PpcCarbonHarness.run("print16CF",PpcCarbon16PrintTest::coreFoundation);
		System.exit(0);
	}
}
