import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The HTML Rendering Library and Apple Help as CarbonLib 1.6 exports them (PpcHtmlRendering): a page from HRGoToPtr drawn
 * into a GWorld (pixels change, scroll bar, rendered size, title, BASE URL), pages and images from the VM's files, URL and
 * FSSpec/FSRef utilities, the program's callbacks (new URL, URL to FSSpec, was visited; the Carbon TVECTOR UPPs), a link
 * click through HRIsHREvent, network URLs not fetched, and Apple Help's kAHInternalErr.
 */
public final class PpcCarbon16HtmlTest {
	private PpcCarbon16HtmlTest(){}
	static final int HT32=0x68743332,PARAM_ERR=-50,FNF_ERR=-43,HR_URL_NOT_HANDLED_ERR=-5363,K_AH_INTERNAL_ERR=-10790;

	static int rect(PpcCarbonHarness h,int t,int l,int b,int r) throws Exception {int p=h.alloc(8);h.memory.writeWord(p,t);h.memory.writeWord(p+2,l);h.memory.writeWord(p+4,b);h.memory.writeWord(p+6,r);return p;}
	static String handleText(PpcCarbonHarness h,int handle) throws Exception {return h.readC(h.readLong(handle));}
	static int[] pixels(PpcCarbonHarness h,int gw,int width,int height) throws Exception {
		int pm=h.call("GetGWorldPixMap",gw);int base=h.call("GetPixBaseAddr",pm),rowBytes=h.call("GetPixRowBytes",pm)&0x3fff;
		int[] px=new int[width*height];for(int y=0;y<height;y++)for(int x=0;x<width;x++)px[y*width+x]=h.readLong(base+y*rowBytes+4*x)&0xffffff;return px;
	}
	static String page(int paragraphs){
		StringBuilder sb=new StringBuilder("<html><head><title>Probe Page</title><base href=\"file://localhost/Vol/Docs/index.html\"></head><body><h1>Hello</h1><p><a href=\"next.html\">next</a></p>");
		for(int i=0;i<paragraphs;i++)sb.append("<p>Paragraph ").append(i).append(" with some words to wrap across the rendering rect.</p>");
		return sb.append("<a name=\"bottom\">The end</a></body></html>").toString();
	}

	static void gworld(PpcCarbonHarness h) throws Exception {
		int ver=h.alloc(4);h.eq("HRGetHTMLRenderingLibVersion",0,h.call("HRGetHTMLRenderingLibVersion",ver));h.eq("version 1.1 final",0x01108000,h.readLong(ver));
		int out=h.alloc(4);h.memory.writeLong(out,-1);
		h.eq("unknown renderer type",PARAM_ERR,h.call("HRNewReference",out,0x68746d6c,0));h.eq("no reference",0,h.readLong(out));
		int gwp=h.alloc(4);h.eq("NewGWorld",0,(short)h.call("NewGWorld",gwp,32,rect(h,0,0,200,300),0,0,0));int gw=h.readLong(gwp);
		h.eq("HRNewReference",0,h.call("HRNewReference",out,HT32,gw));int hr=h.readLong(out);h.check("reference",hr!=0);
		h.eq("HRSetRenderingRect",0,h.call("HRSetRenderingRect",hr,rect(h,0,0,200,300)));
		h.eq("HRSetScrollbarState",0,h.call("HRSetScrollbarState",hr,2,2));h.eq("bad scroll bar state",PARAM_ERR,h.call("HRSetScrollbarState",hr,7,2));
		int[] before=pixels(h,gw,300,200);
		byte[] html=page(30).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);int buf=h.alloc(html.length);h.memory.load(buf,html);
		h.eq("HRGoToPtr",0,h.call("HRGoToPtr",hr,buf,html.length,0,0));
		int title=h.alloc(256);h.eq("HRGetTitle",0,h.call("HRGetTitle",hr,title));h.eq("title",new String("Probe Page"),h.readP(title));
		int cfTitle=h.alloc(4);h.eq("HRGetTitleAsCFString",0,h.call("HRGetTitleAsCFString",hr,cfTitle));h.eq("CF title","Probe Page",h.text(h.readLong(cfTitle)));
		int handle=h.call("NewHandle",0);
		h.eq("HRGetBaseURL",0,h.call("HRGetBaseURL",hr,handle));h.eq("BASE tag","file://localhost/Vol/Docs/index.html",handleText(h,handle));
		int cfBase=h.alloc(4);h.call("HRGetBaseURLAsCFString",hr,cfBase);h.eq("CF base","file://localhost/Vol/Docs/index.html",h.text(h.readLong(cfBase)));
		h.eq("HRGetRootURL",0,h.call("HRGetRootURL",hr,handle));h.eq("root = base folder","file://localhost/Vol/Docs/",handleText(h,handle));
		h.eq("HRGetHTMLURL",0,h.call("HRGetHTMLURL",hr,handle));h.eq("a page from memory has no URL","",handleText(h,handle));
		int cfUrl=h.alloc(4);h.eq("HRGetHTMLURLAsCFURL without a URL",FNF_ERR,h.call("HRGetHTMLURLAsCFURL",hr,cfUrl));h.eq("NULL",0,h.readLong(cfUrl));
		int spec=h.alloc(80);h.eq("HRGetHTMLFile without a file",FNF_ERR,h.call("HRGetHTMLFile",hr,spec));
		int height=h.alloc(4),width=h.alloc(4);h.eq("HRGetRenderedImageSize32",0,h.call("HRGetRenderedImageSize32",hr,height,width));
		h.eq("laid out beside the vertical scroll bar",300-16,h.readLong(width));h.check("taller than the rect: "+h.readLong(height),h.readLong(height)>200);
		int pt=h.alloc(4);h.call("HRGetRenderedImageSize",hr,pt);h.eq("Point v = height",h.readLong(height),h.readWord(pt));h.eq("Point h = width",284,h.readWord(pt+2));
		h.eq("HRDrawInPort",0,h.call("HRDrawInPort",hr,0,gw));
		int[] first=pixels(h,gw,300,200);
		int changed=0,dark=0;for(int i=0;i<first.length;i++){if(first[i]!=before[i])changed++;if((first[i]&0xff)<0x60&&(first[i]>>8&0xff)<0x60)dark++;}
		h.check("pixels changed: "+changed,changed>1000);h.check("text drawn: "+dark,dark>100);
		boolean white=false;for(int y=0;y<200;y++)if(first[y*300+100]==0xffffff)white=true;h.check("white page",white);
		h.check("scroll bar drawn at the right edge",first[100*300+292]!=0xffffff||first[100*300+299]!=0xffffff);
		// scrolling: clamped location written back, the picture moves
		h.memory.writeWord(pt,30000);h.memory.writeWord(pt+2,0);h.eq("HRScrollToLocation",0,h.call("HRScrollToLocation",hr,pt));
		h.eq("clamped to the end",h.readLong(height)-200,h.readWord(pt));h.eq("no horizontal scrolling",0,h.readWord(pt+2));
		h.call("HRDrawInPort",hr,0,gw);int[] scrolled=pixels(h,gw,300,200);
		int moved=0;for(int i=0;i<first.length;i++)if(first[i]!=scrolled[i])moved++;h.check("scrolled picture differs: "+moved,moved>500);
		h.eq("HRScrollToImageLocation32",0,h.call("HRScrollToImageLocation32",hr,0,0));
		h.eq("HRGoToAnchor",0,h.call("HRGoToAnchor",hr,h.cstr("bottom")));h.eq("no such anchor",PARAM_ERR,h.call("HRGoToAnchor",hr,h.cstr("nowhere")));
		h.eq("HRGoToAnchorCFString",0,h.call("HRGoToAnchorCFString",hr,h.cfstr("bottom")));
		// switches
		h.eq("HRSetDrawBorder",0,h.call("HRSetDrawBorder",hr,1));h.call("HRDrawInPort",hr,0,gw);h.eq("border pixel",0,pixels(h,gw,300,200)[100*300]);
		h.eq("HRSetScrollbarState off",0,h.call("HRSetScrollbarState",hr,1,1));h.call("HRGetRenderedImageSize32",hr,height,width);h.eq("no scroll bar: wider",298,h.readLong(width));
		for(String n:new String[]{"HRActivate","HRDeactivate"})h.eq(n,0,h.call(n,hr));
		h.eq("HRForceQuickdraw",0,h.call("HRForceQuickdraw",hr,1));h.eq("HRSetGrowboxCutout",0,h.call("HRSetGrowboxCutout",hr,1));
		h.eq("HRSetEmbeddingControl",0,h.call("HRSetEmbeddingControl",hr,0));h.eq("HRSetGrafPtr",0,h.call("HRSetGrafPtr",hr,gw));
		// CFData
		int data=h.call("CFDataCreate",0,buf,html.length);h.eq("HRGoToData",0,h.call("HRGoToData",hr,data));h.call("HRGetTitle",hr,title);h.eq("title from CFData","Probe Page",h.readP(title));
		h.eq("HRFreeMemory",0,h.call("HRFreeMemory",100000));h.call("HRScreenConfigurationChanged");
		h.eq("HRDisposeReference",0,h.call("HRDisposeReference",hr));h.eq("disposed twice",PARAM_ERR,h.call("HRDisposeReference",hr));
		h.eq("HRDraw on a disposed reference",PARAM_ERR,h.call("HRDraw",hr,0));
		h.call("DisposeGWorld",gw);
	}

	static void files(PpcCarbonHarness h,File dir) throws Exception {
		java.awt.image.BufferedImage dot=new java.awt.image.BufferedImage(40,40,java.awt.image.BufferedImage.TYPE_INT_RGB);
		for(int y=0;y<40;y++)for(int x=0;x<40;x++)dot.setRGB(x,y,0xff0000);javax.imageio.ImageIO.write(dot,"png",new File(dir,"HtmlTestDot.png"));
		java.nio.file.Files.write(new File(dir,"HtmlTestPage.html").toPath(),("<html><head><title>Main</title></head><body style=\"background: url(http://example.invalid/bg.gif)\">"
			+"<a href=\"HtmlTestOther.html\"><img src=\"HtmlTestDot.png\" width=\"100\" height=\"100\" border=\"0\"></a><p><a href=\"http://example.invalid/\">web</a></p></body></html>").getBytes("ISO-8859-1"));
		java.nio.file.Files.write(new File(dir,"HtmlTestOther.html").toPath(),"<html><head><title>Other</title></head><body>Other page</body></html>".getBytes("ISO-8859-1"));
		int spec=h.alloc(80);h.eq("FSMakeFSSpec",0,(short)h.call("FSMakeFSSpec",0,0,h.pstr(":HtmlTestPage.html"),spec));
		// callbacks: new URL (Pascal UPP through a routine descriptor), was visited (Carbon TVector), URL to FSSpec (declines)
		final List<String> news=new ArrayList<String>(),visits=new ArrayList<String>(),lookups=new ArrayList<String>();
		int newTv=h.rt.nativeVector("TestHRNewURL",(r,c)->{news.add(r.cString(r.arg(0))+" add="+(r.arg(2)&0xff)+" ref="+r.arg(3));r.ret(0);});
		int visitTv=h.rt.nativeVector("TestHRWasVisited",(r,c)->{PpcCoreFoundation cf=r.libraries.coreFoundation;String u=cf.url(r.arg(0)).absolute();visits.add(u);r.ret(u.endsWith("HtmlTestOther.html")?1:0);});
		int specTv=h.rt.nativeVector("TestHRURLToFSSpec",(r,c)->{lookups.add(r.cString(r.arg(1))+" type="+(r.arg(3)&0xffff));r.ret(-43);});
		int newUpp=h.call("NewHRNewURLUPP",newTv);h.check("a routine descriptor",h.rt.isRoutineDescriptor(newUpp));
		int visitUpp=h.call("NewHRWasCFURLVisitedUPP",visitTv);h.eq("TVECTOR UPP is the routine",visitTv,visitUpp);
		int specUpp=h.call("NewHRURLToFSSpecUPP",specTv);
		int w=h.alloc(4);int bounds=rect(h,60,60,360,460);
		h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0x1f,bounds,w));int win=h.readLong(w);h.call("ShowWindow",win);h.call("SelectWindow",win);
		int out=h.alloc(4);h.eq("HRNewReferenceInWindow",0,h.call("HRNewReferenceInWindow",out,HT32,win));int hr=h.readLong(out);
		h.call("HRSetRenderingRect",hr,rect(h,0,0,300,400));
		h.call("HRRegisterNewURLUPP",newUpp,hr,1234);h.call("HRRegisterWasCFURLVisitedUPP",visitUpp,hr,0);h.call("HRRegisterURLToFSSpecUPP",specUpp,hr,0);
		h.eq("HRGoToFile",0,h.call("HRGoToFile",hr,spec,1,0));
		int handle=h.call("NewHandle",0);h.call("HRGetHTMLURL",hr,handle);String url=handleText(h,handle);
		h.check("file URL: "+url,url.startsWith("file://localhost/")&&url.endsWith("/HtmlTestPage.html"));
		h.eq("new URL callback",url+" add=1 ref=1234",news.get(0));
		h.check("URL to FSSpec asked for the page and the image: "+lookups,lookups.contains(url+" type=1")&&lookups.contains("HtmlTestDot.png type=2"));
		String other=url.substring(0,url.lastIndexOf('/')+1)+"HtmlTestOther.html";
		h.check("was visited asked for the links: "+visits,visits.contains(other)&&visits.contains("http://example.invalid/"));
		int title=h.alloc(256);h.call("HRGetTitle",hr,title);h.eq("title","Main",h.readP(title));
		h.call("HRGetRootURL",hr,handle);h.eq("root URL",url.substring(0,url.lastIndexOf('/')+1),handleText(h,handle));
		int back=h.alloc(80);h.eq("HRGetHTMLFile",0,h.call("HRGetHTMLFile",hr,back));h.eq("its name","HtmlTestPage.html",h.readP(back+6));
		int fsref=h.alloc(80);h.eq("HRGetHTMLFileAsFSRef",0,h.call("HRGetHTMLFileAsFSRef",hr,fsref));
		int cfUrl=h.alloc(4);h.eq("HRGetHTMLURLAsCFURL",0,h.call("HRGetHTMLURLAsCFURL",hr,cfUrl));h.eq("CFURL",url,h.text(h.call("CFURLGetString",h.readLong(cfUrl))));
		// the image was loaded and drawn (red), into an offscreen copy
		int gwp=h.alloc(4);h.call("NewGWorld",gwp,32,rect(h,0,0,300,400),0,0,0);int gw=h.readLong(gwp);
		h.eq("HRDrawInPort",0,h.call("HRDrawInPort",hr,0,gw));int[] px=pixels(h,gw,400,300);
		int red=0;for(int p:px)if(p==0xff0000)red++;h.check("local image drawn: "+red,red>=100*100/2);
		h.eq("HRDraw into the window",0,h.call("HRDraw",hr,0));
		// a click on the image link goes to the other page through the new URL callback
		news.clear();
		h.call("SetPortWindowPort",win);int where=h.alloc(4);h.memory.writeWord(where,40);h.memory.writeWord(where+2,40);h.call("LocalToGlobal",where);
		int ev=h.alloc(16);h.memory.writeWord(ev,1);h.memory.writeLong(ev+10,h.readLong(where));
		h.eq("HRIsHREvent takes the click",1,h.call("HRIsHREvent",ev)&0xff);
		h.eq("clicked link reported",other+" add=1 ref=1234",news.isEmpty()?"(none)":news.get(0));
		h.call("HRGetTitle",hr,title);h.eq("now on the other page","Other",h.readP(title));
		h.memory.writeWord(ev,2);h.eq("not a mouse-down",0,h.call("HRIsHREvent",ev)&0xff);
		h.memory.writeWord(ev,1);h.memory.writeWord(where,5);h.memory.writeWord(where+2,5);h.memory.writeLong(ev+10,0x00050005);h.eq("outside the window",0,h.call("HRIsHREvent",ev)&0xff);
		// network URLs are reported, not fetched
		news.clear();h.eq("http not fetched",HR_URL_NOT_HANDLED_ERR,h.call("HRGoToURL",hr,h.cstr("http://example.invalid/page.html"),1,0));
		h.eq("but reported","http://example.invalid/page.html add=1 ref=1234",news.get(0));
		h.call("HRGetTitle",hr,title);h.eq("page unchanged","Other",h.readP(title));
		h.eq("missing file",FNF_ERR,h.call("HRGoToURL",hr,h.cstr("NoSuchPage.html"),0,0));
		// a callback that refuses stops the navigation
		int refuseTv=h.rt.nativeVector("TestHRRefuse",(r,c)->r.ret(-128));h.call("HRRegisterNewURLUPP",refuseTv,hr,0);
		h.eq("refused by the program",-128,h.call("HRGoToURL",hr,h.cstr("HtmlTestPage.html"),0,0));
		h.call("HRUnregisterNewURLUPP",hr);news.clear();lookups.clear();h.call("HRUnregisterURLToFSSpecUPP",hr);h.call("HRUnregisterWasCFURLVisitedUPP",hr);
		h.eq("HRGoToURL relative",0,h.call("HRGoToURL",hr,h.cstr("HtmlTestPage.html"),0,1));h.check("unregistered callbacks quiet",news.isEmpty()&&lookups.isEmpty());
		// FSRef / CFURL navigation
		h.eq("HRGoToFSRef",0,h.call("HRGoToFSRef",hr,fsref,0,0));h.call("HRGetTitle",hr,title);h.eq("FSRef page","Main",h.readP(title));
		int cfOther=h.call("CFURLCreateWithString",0,h.cfstr(other),0);h.eq("HRGoToCFURL",0,h.call("HRGoToCFURL",hr,cfOther,0,0));h.call("HRGetTitle",hr,title);h.eq("CFURL page","Other",h.readP(title));
		// utilities
		h.eq("HRUtilGetURLFromFSSpec",0,h.call("HRUtilGetURLFromFSSpec",spec,handle));h.eq("URL of the spec",url,handleText(h,handle));
		int spec2=h.alloc(80);h.eq("HRUtilGetFSSpecFromURL",0,h.call("HRUtilGetFSSpecFromURL",h.cstr(url),h.cstr("HtmlTestOther.html"),spec2));h.eq("spec name","HtmlTestOther.html",h.readP(spec2+6));
		h.eq("same folder",h.readLong(spec+2),h.readLong(spec2+2));
		h.eq("HRUtilGetFSSpecFromURL not there yet",FNF_ERR,h.call("HRUtilGetFSSpecFromURL",h.cstr(url),h.cstr("Nope.html"),spec2));h.eq("spec still made","Nope.html",h.readP(spec2+6));
		h.eq("HRUtilGetFSSpecFromURL http",PARAM_ERR,h.call("HRUtilGetFSSpecFromURL",h.cstr("http://example.invalid/"),h.cstr("a.html"),spec2));
		h.eq("HRUtilCreateFullURL",0,h.call("HRUtilCreateFullURL",h.cstr("file://localhost/a/b/c.html"),h.cstr("../d.html#x"),handle));h.eq("resolved","file://localhost/a/d.html#x",handleText(h,handle));
		h.call("HRUtilCreateFullURL",h.cstr("http://host/a/b.html?q=1"),h.cstr("/top.html"),handle);h.eq("absolute path","http://host/top.html",handleText(h,handle));
		h.call("HRUtilCreateFullURL",h.cstr("http://host/a/b.html"),h.cstr("mailto:x@y"),handle);h.eq("absolute link","mailto:x@y",handleText(h,handle));
		int cfOut=h.alloc(4);h.eq("HRUtilCreateFullCFURL",0,h.call("HRUtilCreateFullCFURL",h.cfstr(url),h.cfstr("HtmlTestOther.html"),cfOut));h.eq("CF resolved",other,h.text(h.call("CFURLGetString",h.readLong(cfOut))));
		int ref2=h.alloc(80);h.eq("HRUtilGetFSRefFromURL",0,h.call("HRUtilGetFSRefFromURL",h.cfstr(url),h.cfstr("HtmlTestOther.html"),ref2));
		h.eq("HRUtilGetURLFromFSRef",0,h.call("HRUtilGetURLFromFSRef",ref2,cfOut));h.eq("FSRef round trip",other,h.text(h.call("CFURLGetString",h.readLong(cfOut))));
		h.eq("HRUtilGetFSRefFromURL missing",FNF_ERR,h.call("HRUtilGetFSRefFromURL",h.cfstr(url),h.cfstr("Nope.html"),ref2));
		// Invoke for the Carbon UPPs
		visits.clear();h.eq("InvokeHRWasCFURLVisitedUPP",1,h.call("InvokeHRWasCFURLVisitedUPP",cfOther,0,visitUpp)&0xff);h.eq("called",1,visits.size());
		final int[] got=new int[3];
		int cfNewTv=h.rt.nativeVector("TestHRNewCFURL",(r,c)->{got[0]=r.arg(2)&0xff;got[1]=r.arg(3);r.ret(7);});
		h.eq("NewHRNewCFURLUPP",cfNewTv,h.call("NewHRNewCFURLUPP",cfNewTv));h.eq("InvokeHRNewCFURLUPP",7,h.call("InvokeHRNewCFURLUPP",cfOther,0,1,99,cfNewTv));h.eq("addToHistory",1,got[0]);h.eq("refCon",99,got[1]);
		int toRefTv=h.rt.nativeVector("TestHRURLToFSRef",(r,c)->{got[2]=r.arg(3)&0xffff;r.libraries.carbon.writeFSRef(r.arg(2),new File(dir,"HtmlTestOther.html"));r.ret(0);});
		h.eq("NewHRURLToFSRefUPP",toRefTv,h.call("NewHRURLToFSRefUPP",toRefTv));
		h.eq("InvokeHRURLToFSRefUPP",0,h.call("InvokeHRURLToFSRefUPP",h.cfstr(url),h.cfstr("x.html"),ref2,2,0,toRefTv));h.eq("source type",2,got[2]);
		// a URL-to-FSRef callback that maps a made-up scheme to a local file
		h.call("HRRegisterURLToFSRefUPP",toRefTv,hr,0);
		h.eq("custom scheme mapped by the program",0,h.call("HRGoToURL",hr,h.cstr("help:other"),0,0));h.call("HRGetTitle",hr,title);h.eq("mapped page","Other",h.readP(title));
		h.call("HRUnregisterURLToFSRefUPP",hr);
		h.eq("same URL again: nothing to load",0,h.call("HRGoToURL",hr,h.cstr("help:other"),0,0));
		h.eq("unmapped custom scheme (forced reload)",HR_URL_NOT_HANDLED_ERR,h.call("HRGoToURL",hr,h.cstr("help:other"),0,1));
		for(String n:new String[]{"DisposeHRNewCFURLUPP","DisposeHRURLToFSRefUPP","DisposeHRWasCFURLVisitedUPP"})h.call(n,visitTv);
		h.eq("HRDisposeReference",0,h.call("HRDisposeReference",hr));
		h.call("DisposeGWorld",gw);h.call("DisposeWindow",win);
	}

	static void appleHelp(PpcCarbonHarness h) throws Exception {
		int book=h.cfstr("Some Help");
		h.eq("AHSearch",K_AH_INTERNAL_ERR,h.call("AHSearch",book,h.cfstr("printing")));
		h.eq("AHGotoMainTOC",K_AH_INTERNAL_ERR,h.call("AHGotoMainTOC",0));
		h.eq("AHGotoPage",K_AH_INTERNAL_ERR,h.call("AHGotoPage",book,h.cfstr("index.html"),0));
		h.eq("AHLookupAnchor",K_AH_INTERNAL_ERR,h.call("AHLookupAnchor",book,h.cfstr("anchor")));
		h.eq("AHGotoApplicationHelp",K_AH_INTERNAL_ERR,h.call("AHGotoApplicationHelp"));
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		try{
			PpcCarbonHarness.run("html-rendering",h->{gworld(h);files(h,dir);appleHelp(h);});
		}finally{for(String n:new String[]{"HtmlTestDot.png","HtmlTestPage.html","HtmlTestOther.html"})new File(dir,n).delete();}
		System.exit(0);
	}
}
