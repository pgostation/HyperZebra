/**
 * CarbonLib 1.6's Window Manager additions (PpcCarbon) inside a real Carbon program: Unicode titles kept in sync with the
 * Pascal title, the system property store apart from the program's, window order backwards, classes and their available
 * attributes, window shade through the WM* layer (and CollapseWindow agreeing with it), process hide/show and latent
 * visibility, drag regions, activate events through CurActivate, path-select clicks, title double-clicks and the stored
 * per-window flags.
 */
public final class PpcCarbon16WindowTest {
	private PpcCarbon16WindowTest(){}

	static int ostype(String s){return s.charAt(0)<<24|s.charAt(1)<<16|s.charAt(2)<<8|s.charAt(3);}
	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {int r=h.alloc(8);h.call("SetRect",r,left,top,right,bottom);return r;}
	static int window(PpcCarbonHarness h,int cls,int attributes,int top,int left) throws Exception {
		int out=h.alloc(4);h.eq("CreateNewWindow",0,h.call("CreateNewWindow",cls,attributes,rect(h,top,left,top+200,left+300),out));return h.readLong(out);}
	static int uni(PpcCarbonHarness h,String s) throws Exception {int p=h.alloc(2*s.length()+2);for(int i=0;i<s.length();i++)h.memory.writeWord(p+2*i,s.charAt(i));return p;}
	static String readUni(PpcCarbonHarness h,int p,int n) throws Exception {StringBuilder sb=new StringBuilder();for(int i=0;i<n;i++)sb.append((char)h.readWord(p+2*i));return sb.toString();}
	static byte[] pascal(PpcCarbonHarness h,int w) throws Exception {int p=h.alloc(256);h.call("GetWTitle",w,p);return h.memory.readBytes(p+1,h.readByte(p));}
	/** A region's bounding box {top, left, bottom, right}. */
	static int[] box(PpcCarbonHarness h,int rgn) throws Exception {int d=h.readLong(rgn);int[] r=new int[4];for(int i=0;i<4;i++)r[i]=(short)h.readWord(d+2+2*i);return r;}
	static int[] portRect(PpcCarbonHarness h,int w) throws Exception {int r=h.alloc(8);h.call("GetWindowPortBounds",w,r);int[] b=new int[4];for(int i=0;i<4;i++)b[i]=(short)h.readWord(r+2*i);return b;}
	static String unicodeTitle(PpcCarbonHarness h,int w) throws Exception {int buf=h.alloc(512),n=h.alloc(4);h.eq("GetWindowUnicodeTitle",0,h.call("GetWindowUnicodeTitle",w,255,n,buf));return readUni(h,buf,h.readLong(n));}

	static void titles(PpcCarbonHarness h) throws Exception {
		int w=window(h,6,0x1f,60,60);
		String t="Café ☃ 日本";
		h.eq("SetWindowUnicodeTitle",0,h.call("SetWindowUnicodeTitle",w,t.length(),uni(h,t)));
		h.eq("WindowHasUnicodeTitle",1,h.call("WindowHasUnicodeTitle",w)&0xff);
		h.eq("GetWindowTitleLength",t.length(),h.call("GetWindowTitleLength",w));
		h.eq("Unicode title round trip",t,unicodeTitle(h,w));
		int buf=h.alloc(64),n=h.alloc(4);h.memory.fill(buf,64,0);h.call("GetWindowUnicodeTitle",w,3,n,buf);
		h.eq("short buffer: full length reported",t.length(),h.readLong(n));h.eq("short buffer: what fits",t.substring(0,3),readUni(h,buf,3));
		h.check("buffer not written past its length",h.readWord(buf+6)==0);
		h.eq("the Pascal title is the same text in the program's encoding",new String(h.rt.libraries.textServices.systemBytes(t),"ISO-8859-1"),new String(pascal(h,w),"ISO-8859-1"));
		h.check("Pascal title starts as the ASCII part",new String(pascal(h,w),"ISO-8859-1").startsWith("Caf"));
		int cf=h.alloc(4);h.call("CopyWindowTitleAsCFString",w,cf);h.eq("CopyWindowTitleAsCFString gives the Unicode title",t,h.text(h.readLong(cf)));
		// a SetWTitle drops the Unicode title; the Pascal one is the title then
		h.call("SetWTitle",w,h.pstr("Plain"));
		h.eq("SetWTitle drops the Unicode title",0,h.call("WindowHasUnicodeTitle",w)&0xff);
		h.eq("Unicode title follows SetWTitle","Plain",unicodeTitle(h,w));
		h.eq("title length follows SetWTitle",5,h.call("GetWindowTitleLength",w));
		// (chars, count) order accepted too
		h.eq("SetWindowUnicodeTitle (chars, count)",0,h.call("SetWindowUnicodeTitle",w,uni(h,"Hello"),5));
		h.eq("Pascal title synced","Hello",new String(pascal(h,w),"ISO-8859-1"));
		// a CFString title keeps what the Pascal title cannot hold
		String jp="日本語 ☃";int s=h.call("CFStringCreateWithCharacters",0,uni(h,jp),jp.length());
		h.eq("SetWindowTitleWithCFString",0,h.call("SetWindowTitleWithCFString",w,s));
		h.call("CopyWindowTitleAsCFString",w,cf);h.eq("CFString title round trip",jp,h.text(h.readLong(cf)));
		h.eq("WindowHasUnicodeTitle after a CFString title",1,h.call("WindowHasUnicodeTitle",w)&0xff);
		h.eq("no such window",-5600,h.call("SetWindowUnicodeTitle",0x12340,1,uni(h,"x")));
	}

	static void systemProperties(PpcCarbonHarness h) throws Exception {
		int w=window(h,6,0,70,70);int creator=ostype("hzTS"),tag=ostype("prop");
		int data=h.alloc(8);h.memory.writeLong(data,0x11223344);h.memory.writeLong(data+4,0x55667788);
		h.eq("SetWindowSystemProperty",0,h.call("SetWindowSystemProperty",w,creator,tag,8,data));
		int size=h.alloc(4),buf=h.alloc(8);
		h.eq("the program's store does not have it",-5604,h.call("GetWindowProperty",w,creator,tag,8,size,buf));
		h.eq("GetWindowSystemPropertySize",0,h.call("GetWindowSystemPropertySize",w,creator,tag,size));h.eq("size",8,h.readLong(size));
		h.eq("GetWindowSystemProperty",0,h.call("GetWindowSystemProperty",w,creator,tag,8,size,buf));h.eq("value",0x55667788,h.readLong(buf+4));
		int app=h.alloc(4);h.memory.writeLong(app,0x7f);
		h.eq("SetWindowProperty (same key)",0,h.call("SetWindowProperty",w,creator,tag,4,app));
		h.call("GetWindowSystemProperty",w,creator,tag,8,size,buf);h.eq("system value unchanged by the program's",0x11223344,h.readLong(buf));
		h.eq("program's size",0,h.call("GetWindowPropertySize",w,creator,tag,size));h.eq("program's value size",4,h.readLong(size));
		int attr=h.alloc(4);
		h.eq("ChangeWindowSystemPropertyAttributes",0,h.call("ChangeWindowSystemPropertyAttributes",w,creator,tag,3,0));
		h.eq("GetWindowSystemPropertyAttributes",0,h.call("GetWindowSystemPropertyAttributes",w,creator,tag,attr));h.eq("attributes",3,h.readLong(attr));
		h.call("ChangeWindowSystemPropertyAttributes",w,creator,tag,0,1);h.call("GetWindowSystemPropertyAttributes",w,creator,tag,attr);h.eq("attribute cleared",2,h.readLong(attr));
		h.call("GetWindowPropertyAttributes",w,creator,tag,attr);h.eq("the program's attributes apart",0,h.readLong(attr));
		h.eq("RemoveWindowSystemProperty",0,h.call("RemoveWindowSystemProperty",w,creator,tag));
		h.eq("gone",-5604,h.call("GetWindowSystemProperty",w,creator,tag,8,size,buf));h.eq("actual size cleared",0,h.readLong(size));
		h.eq("removed twice",-5604,h.call("RemoveWindowSystemProperty",w,creator,tag));
		h.eq("attributes of a missing property",-5604,h.call("GetWindowSystemPropertyAttributes",w,creator,tag,attr));
		h.eq("the program's property still there",0,h.call("GetWindowProperty",w,creator,tag,4,size,buf));h.eq("program's value",0x7f,h.readLong(buf));
	}

	static void orderAndClasses(PpcCarbonHarness h) throws Exception {
		int a=window(h,6,0,80,80),b=window(h,6,0,90,90),sheet=window(h,11,0,100,100);
		int first=h.call("GetWindowList");
		h.eq("first window has no previous",0,h.call("GetPreviousWindow",first));
		for(int w=first;w!=0;w=h.call("GetNextWindow",w)){int next=h.call("GetNextWindow",w);if(next!=0)h.eq("GetPreviousWindow undoes GetNextWindow",w,h.call("GetPreviousWindow",next));}
		h.eq("newer window in front: previous of a",b,h.call("GetPreviousWindow",a));
		h.eq("unknown window",0,h.call("GetPreviousWindow",0x12340));
		h.eq("IsValidWindowClass document",1,h.call("IsValidWindowClass",6)&0xff);
		h.eq("IsValidWindowClass sheet alert",1,h.call("IsValidWindowClass",15)&0xff);
		h.eq("IsValidWindowClass 7",0,h.call("IsValidWindowClass",7)&0xff);
		h.eq("IsValidWindowClass 0",0,h.call("IsValidWindowClass",0)&0xff);
		h.eq("IsValidWindowClass all classes",0,h.call("IsValidWindowClass",-1)&0xff);
		h.eq("document attributes: standard document set",0x1f,h.call("GetAvailableWindowAttributes",6)&0x3f);
		h.eq("floating: side title bar too",0x3f,h.call("GetAvailableWindowAttributes",5)&0x3f);
		h.eq("alert: no title bar boxes",0,h.call("GetAvailableWindowAttributes",1)&0x3f);
		h.check("alert: Carbon attributes",(h.call("GetAvailableWindowAttributes",1)&(1<<25))!=0);
		h.eq("movable modal: resizable only",0x10,h.call("GetAvailableWindowAttributes",4)&0x3f);
		h.eq("overlay: opaque for events",1<<18,h.call("GetAvailableWindowAttributes",14)&(1<<18));
		h.eq("unknown class",0,h.call("GetAvailableWindowAttributes",99));
		int cls=h.alloc(4);
		h.eq("GetWindowVisualClass",0,h.call("GetWindowVisualClass",sheet,cls));h.eq("a sheet looks like a movable modal dialog",4,h.readLong(cls));
		h.call("GetWindowVisualClass",a,cls);h.eq("document drawn as a document",6,h.readLong(cls));
		int psn=h.alloc(8),own=h.alloc(8);h.call("GetCurrentProcess",own);
		h.eq("GetWindowProcess",0,h.call("GetWindowProcess",a,psn));h.eq("this process (low)",h.readLong(own+4),h.readLong(psn+4));h.eq("this process (high)",h.readLong(own),h.readLong(psn));
		h.memory.writeLong(psn,-1);h.eq("GetWindowProcess of no window",-5600,h.call("GetWindowProcess",0x12340,psn));h.eq("psn cleared",0,h.readLong(psn));
		h.eq("GetWindowStructurePort is the Window Manager port",h.readLong(0xd2c),h.call("GetWindowStructurePort",a));
		h.eq("SetDesktopWindow",0,h.call("SetDesktopWindow",b));h.eq("GetDesktopWindow",b,h.call("GetDesktopWindow"));h.call("SetDesktopWindow",0);h.eq("desktop window cleared",0,h.call("GetDesktopWindow"));
		// per-window flags that are stored
		h.eq("buffering off by default",0,h.call("IsWindowBufferingEnabled",a)&0xff);
		h.eq("EnableWindowBuffering",0,h.call("EnableWindowBuffering",a));h.eq("buffering on",1,h.call("IsWindowBufferingEnabled",a)&0xff);
		h.call("DisableWindowBuffering",a);h.eq("buffering off",0,h.call("IsWindowBufferingEnabled",a)&0xff);
		int t=h.alloc(24);h.eq("GetWindowTransform",0,h.call("GetWindowTransform",a,t));h.eq("identity a",Float.floatToRawIntBits(1f),h.readLong(t));h.eq("identity b",0,h.readLong(t+4));
		h.memory.writeLong(t,Float.floatToRawIntBits(2f));h.memory.writeLong(t+16,Float.floatToRawIntBits(5f));h.eq("SetWindowTransform",0,h.call("SetWindowTransform",a,t));
		int t2=h.alloc(24);h.call("GetWindowTransform",a,t2);h.eq("transform kept a",Float.floatToRawIntBits(2f),h.readLong(t2));h.eq("transform kept tx",Float.floatToRawIntBits(5f),h.readLong(t2+16));
	}

	static void windowShade(PpcCarbonHarness h) throws Exception {
		int w=window(h,6,0x1f,120,120),plain=window(h,6,0,130,130);
		h.call("ShowWindow",w);
		int f=h.alloc(4);h.eq("WMGetWindowFeatures",0,h.call("WMGetWindowFeatures",w,f));
		h.eq("features: grow, zoom, collapse, region, title bar",0x57,h.readLong(f)&0x7f);
		h.call("WMGetWindowFeatures",plain,f);h.eq("no collapse box: no window shade",0,h.readLong(f)&4);
		h.eq("WMIsWindowCollapsable",1,h.call("WMIsWindowCollapsable",w)&0xff);
		h.eq("WMIsWindowCollapsable (no box)",0,h.call("WMIsWindowCollapsable",plain)&0xff);
		int[] before=portRect(h,w);
		h.eq("WMCollapseWindow",0,h.call("WMCollapseWindow",w,1));
		h.eq("WMIsWindowCollapsed",1,h.call("WMIsWindowCollapsed",w)&0xff);
		h.eq("CollapseWindow's IsWindowCollapsed agrees",1,h.call("IsWindowCollapsed",w)&0xff);
		int rgn=h.call("NewRgn");
		h.eq("WMGetWindowRegion content",0,h.call("WMGetWindowRegion",w,33,rgn));h.eq("content empty while shaded",1,h.call("EmptyRgn",rgn)&0xff);
		h.check("content shrunk under the title bar",portRect(h,w)[2]-portRect(h,w)[0]<=1);
		h.call("WMGetWindowRegion",w,32,rgn);h.eq("structure still there",0,h.call("EmptyRgn",rgn)&0xff);
		h.eq("WMCollapseWindow (expand)",0,h.call("WMCollapseWindow",w,0));
		h.eq("expanded",0,h.call("WMIsWindowCollapsed",w)&0xff);
		h.eq("height restored",before[2]-before[0],portRect(h,w)[2]-portRect(h,w)[0]);
		h.eq("width kept",before[3]-before[1],portRect(h,w)[3]-portRect(h,w)[1]);
		h.eq("no window shade without the collapse attribute",-5615,h.call("WMCollapseWindow",plain,1));
		h.eq("invalid window",-5600,h.call("WMCollapseWindow",0x12340,1));
		h.eq("CollapseWindow (Carbon)",0,h.call("CollapseWindow",w,1));h.eq("WM layer sees it",1,h.call("WMIsWindowCollapsed",w)&0xff);
		h.eq("WMCollapseAllWindows expand",0,h.call("WMCollapseAllWindows",0));h.eq("all expanded",0,h.call("IsWindowCollapsed",w)&0xff);
		h.eq("height restored again",before[2]-before[0],portRect(h,w)[2]-portRect(h,w)[0]);
		// title double-click: as the setting says
		h.eq("default double-click action collapses",1,h.call("GetWindowDoubleClickAction"));
		h.eq("DoubleClickWindowTitle",0,h.call("DoubleClickWindowTitle",w));h.eq("double-click shaded",1,h.call("WMIsWindowCollapsed",w)&0xff);
		h.call("DoubleClickWindowTitle",w);h.eq("double-click again expands",0,h.call("WMIsWindowCollapsed",w)&0xff);
		h.eq("SetWindowDoubleClickAction none",0,h.call("SetWindowDoubleClickAction",0));h.call("DoubleClickWindowTitle",w);h.eq("no action",0,h.call("WMIsWindowCollapsed",w)&0xff);
		h.eq("bad action",-50,h.call("SetWindowDoubleClickAction",9));h.call("SetWindowDoubleClickAction",1);
		// regions of the title bar
		h.call("WMGetWindowRegion",w,0,rgn);int[] bar=box(h,rgn);int content=h.call("NewRgn");h.call("WMGetWindowRegion",w,33,content);int[] c=box(h,content);
		h.check("title bar above the content",bar[2]==c[0]&&bar[0]<c[0]);
		h.call("WMGetWindowRegion",w,7,rgn);int[] shade=box(h,rgn);h.check("collapse box in the title bar, right end",shade[0]>=bar[0]&&shade[2]<=bar[2]&&shade[3]<=bar[3]&&shade[1]>(bar[1]+bar[3])/2);
		h.call("WMGetWindowRegion",w,2,rgn);int[] close=box(h,rgn);h.check("close box at the left end",close[1]<(bar[1]+bar[3])/2&&close[2]>close[0]);
		h.call("WMGetWindowRegion",w,6,rgn);int[] grow=box(h,rgn);h.eq("grow box bottom-right",c[2],grow[2]);h.eq("grow box right",c[3],grow[3]);
		h.eq("unknown region code",-30593,h.call("WMGetWindowRegion",w,77,rgn));
		// GetWindowRegion answers as WMGetWindowRegion: kWindowUpdateRgn is the pending update, not the whole window (DragThing takes
		// it out of its clip before drawing a dock cell, and drew nothing when it came back as the structure)
		h.eq("GetWindowRegion content",0,h.call("GetWindowRegion",w,33,rgn));h.check("GetWindowRegion content as WMGetWindowRegion's",java.util.Arrays.equals(c,box(h,rgn)));
		h.call("BeginUpdate",w);h.call("EndUpdate",w);
		h.eq("GetWindowRegion update",0,h.call("GetWindowRegion",w,34,rgn));h.eq("no update pending: empty update region",1,h.call("EmptyRgn",rgn)&0xff);
		// drag region: the title bar, or what SetDragRegion gave
		h.eq("GetDragRegion",0,h.call("GetDragRegion",w,rgn));h.check("drag region is the title bar",java.util.Arrays.equals(bar,box(h,rgn)));
		int custom=h.call("NewRgn");h.call("SetRectRgn",custom,c[1],c[0]-10,c[1]+40,c[0]);
		h.eq("SetDragRegion",0,h.call("SetDragRegion",w,custom));h.call("GetDragRegion",w,rgn);
		h.check("custom drag region back",java.util.Arrays.equals(new int[]{c[0]-10,c[1],c[0],c[1]+40},box(h,rgn)));
		h.call("SetDragRegion",w,0);h.call("GetDragRegion",w,rgn);h.check("title bar again",java.util.Arrays.equals(bar,box(h,rgn)));
		// Command-click in the title: a path-select event; a plain click is not
		int ev=h.alloc(4);h.eq("CreateEvent",0,h.call("CreateEvent",new int[]{0,ostype("mous"),1,0,0,0,ev},new double[]{0}));int e=h.readLong(ev);
		int pt=h.alloc(4);h.memory.writeWord(pt,(bar[0]+bar[2])/2);h.memory.writeWord(pt+2,(bar[1]+bar[3])/2);
		h.call("SetEventParameter",e,ostype("mloc"),ostype("QDpt"),4,pt);
		int mods=h.alloc(4);h.memory.writeLong(mods,0x100);h.call("SetEventParameter",e,ostype("kmod"),ostype("magn"),4,mods);
		h.eq("IsWindowPathSelectEvent (Command-click in the title)",1,h.call("IsWindowPathSelectEvent",w,e)&0xff);
		h.memory.writeLong(mods,0);h.call("SetEventParameter",e,ostype("kmod"),ostype("magn"),4,mods);
		h.eq("a plain click is not",0,h.call("IsWindowPathSelectEvent",w,e)&0xff);
		h.memory.writeLong(mods,0x100);h.call("SetEventParameter",e,ostype("kmod"),ostype("magn"),4,mods);
		h.memory.writeWord(pt,(c[0]+c[2])/2);h.call("SetEventParameter",e,ostype("mloc"),ostype("QDpt"),4,pt);
		h.eq("a Command-click in the content is not",0,h.call("IsWindowPathSelectEvent",w,e)&0xff);
		h.call("ReleaseEvent",e);
		// GlobalFindWindow
		int found=h.alloc(4);int where=((c[0]+c[2])/2)<<16|((c[1]+c[3])/2)&0xffff;
		h.eq("GlobalFindWindow in the content",3,(short)h.call("GlobalFindWindow",where,found));h.eq("the window",w,h.readLong(found));
		h.call("HideWindow",w);
	}

	static void activation(PpcCarbonHarness h) throws Exception {
		int w=window(h,6,0,140,140);int ev=h.alloc(16);
		h.memory.writeLong(0xa64,0);h.memory.writeLong(0xa68,0);
		h.eq("PostWindowActivateEvent",0,h.call("PostWindowActivateEvent",w,1));
		h.eq("GetNextWindowActivateEvent",1,h.call("GetNextWindowActivateEvent",ev)&0xff);
		h.eq("activateEvt",8,h.readWord(ev));h.eq("message: the window",w,h.readLong(ev+2));h.eq("activeFlag",1,h.readWord(ev+14)&1);
		h.eq("taken",0,h.call("GetNextWindowActivateEvent",ev)&0xff);h.eq("null event",0,h.readWord(ev));
		h.call("PostWindowActivateEvent",w,0);h.eq("deactivate",1,h.call("GetNextWindowActivateEvent",ev)&0xff);h.eq("activeFlag off",0,h.readWord(ev+14)&1);
		h.eq("no such window",-5600,h.call("PostWindowActivateEvent",0x12340,1));
	}

	static void processVisibility(PpcCarbonHarness h) throws Exception {
		int a=window(h,6,0,150,150),b=window(h,6,0,160,160),hidden=window(h,6,0,170,170);
		h.call("ShowWindow",a);h.call("ShowWindow",b);
		int current=h.alloc(8);h.memory.writeLong(current,0);h.memory.writeLong(current+4,2); // kCurrentProcess
		int own=h.alloc(8);h.call("GetCurrentProcess",own);
		int other=h.alloc(8);h.memory.writeLong(other,0);h.memory.writeLong(other+4,0x7777);
		h.eq("IsProcessVisible (kCurrentProcess)",1,h.call("IsProcessVisible",current)&0xff);
		h.eq("IsProcessVisible (own number)",1,h.call("IsProcessVisible",own)&0xff);
		h.eq("IsProcessVisible (another process)",0,h.call("IsProcessVisible",other)&0xff);
		h.eq("ShowHideProcess another process",-600,(short)h.call("ShowHideProcess",other,0));
		int latent=h.alloc(4);
		h.eq("not latent while shown",0,h.call("IsWindowLatentVisible",a,latent)&0xff);
		h.eq("ShowHideProcess hide",0,(short)h.call("ShowHideProcess",own,0));
		h.eq("process hidden",0,h.call("IsProcessVisible",current)&0xff);
		h.eq("window a hidden",0,h.call("IsWindowVisible",a)&0xff);h.eq("window b hidden",0,h.call("IsWindowVisible",b)&0xff);
		h.eq("IsWindowLatentVisible",1,h.call("IsWindowLatentVisible",a,latent)&0xff);h.eq("hidden with the process",8,h.readLong(latent));
		h.eq("a window that was hidden anyway is not latent",0,h.call("IsWindowLatentVisible",hidden,latent)&0xff);h.eq("latent cleared",0,h.readLong(latent));
		h.eq("ShowHideProcess show",0,(short)h.call("ShowHideProcess",current,1));
		h.eq("process visible",1,h.call("IsProcessVisible",current)&0xff);
		h.eq("window a back",1,h.call("IsWindowVisible",a)&0xff);h.eq("window b back",1,h.call("IsWindowVisible",b)&0xff);
		h.eq("the hidden one stays hidden",0,h.call("IsWindowVisible",hidden)&0xff);
		h.eq("HideProcessWindows",0,h.call("HideProcessWindows",current));h.eq("hidden by HideProcessWindows",0,h.call("IsWindowVisible",a)&0xff);
		h.eq("ShowProcessWindows",0,h.call("ShowProcessWindows",current));h.eq("shown by ShowProcessWindows",1,h.call("IsWindowVisible",a)&0xff);
		h.call("HideProcessWindows",current);
		h.eq("BringProcessWindowsToFront",0,h.call("BringProcessWindowsToFront",current));h.eq("brought back",1,h.call("IsWindowVisible",b)&0xff);
		h.eq("HideProcessWindows another process",-600,h.call("HideProcessWindows",other));
		h.call("HideWindow",a);h.call("HideWindow",b);
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("window16 titles",PpcCarbon16WindowTest::titles);
		PpcCarbonHarness.run("window16 system properties",PpcCarbon16WindowTest::systemProperties);
		PpcCarbonHarness.run("window16 order and classes",PpcCarbon16WindowTest::orderAndClasses);
		PpcCarbonHarness.run("window16 window shade",PpcCarbon16WindowTest::windowShade);
		PpcCarbonHarness.run("window16 activation",PpcCarbon16WindowTest::activation);
		PpcCarbonHarness.run("window16 process visibility",PpcCarbon16WindowTest::processVisibility);
		System.exit(0);
	}
}
