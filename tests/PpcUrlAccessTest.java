import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * URL Access, Keychain and Internet Config for PowerPC programs (PpcUrlAccess) called as a Carbon program calls them,
 * against a small HTTP server on 127.0.0.1 started here (no internet needed): URLSimpleDownload into a Handle and into files
 * (a folder too), redirects, 404, unsupported schemes, POST with request properties, an upload, URLOpen with a notifier
 * (events on the emulation thread only) drained through URLIdle/URLGetBuffer, the properties, a Sandbox refusal; the
 * Keychain Manager with no keychain; ICParseURL, ICSetPref/ICGetPref, the 'GURL' event. Headless.
 */
public class PpcUrlAccessTest {
	static final byte[] BIG=new byte[100000];
	static volatile String lastUpload,lastEcho;

	public static void main(String[] args) throws Exception {
		for(int i=0;i<BIG.length;i++)BIG[i]=(byte)(i*7+i/251);
		HttpServer server=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);
		server.createContext("/hello.txt",ex->{byte[] b="Hello, URL Access!".getBytes(StandardCharsets.ISO_8859_1);
			ex.getResponseHeaders().add("Content-Type","text/plain; charset=us-ascii");ex.getResponseHeaders().add("X-Test","yes");
			ex.sendResponseHeaders(200,b.length);ex.getResponseBody().write(b);ex.close();});
		server.createContext("/big.bin",ex->{ex.getResponseHeaders().add("Content-Type","application/octet-stream");ex.getResponseHeaders().add("Last-Modified","Wed, 01 Jan 2020 00:00:00 GMT");
			ex.sendResponseHeaders(200,BIG.length);for(int i=0;i<BIG.length;i+=10000){ex.getResponseBody().write(BIG,i,10000);ex.getResponseBody().flush();}ex.close();});
		server.createContext("/missing",ex->{ex.sendResponseHeaders(404,-1);ex.close();});
		server.createContext("/redirect",ex->{ex.getResponseHeaders().add("Location","/hello.txt");ex.sendResponseHeaders(302,-1);ex.close();});
		server.createContext("/echo",ex->{byte[] body=ex.getRequestBody().readAllBytes();
			String s=ex.getRequestMethod()+" "+new String(body,StandardCharsets.ISO_8859_1)+" "+ex.getRequestHeaders().getFirst("X-Hz")+" "+ex.getRequestHeaders().getFirst("User-Agent");
			if(ex.getRequestMethod().equals("PUT"))lastUpload=new String(body,StandardCharsets.ISO_8859_1);else lastEcho=s;
			byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);ex.sendResponseHeaders(200,b.length);ex.getResponseBody().write(b);ex.close();});
		server.start();
		String base="http://127.0.0.1:"+server.getAddress().getPort();
		try{
			PpcCarbonHarness.run("URLAccess",h->{simple(h,base);async(h,base);errors(h,base);keychain(h);internetConfig(h);});
		}finally{server.stop(0);}
		System.exit(0);
	}

	static String handleText(PpcCarbonHarness h,int handle) throws Exception {
		int n=h.call("GetHandleSize",handle);return new String(h.memory.readBytes(h.readLong(handle),n),StandardCharsets.ISO_8859_1);
	}
	static File folder(){File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();return dir;}

	static void simple(PpcCarbonHarness h,String base) throws Exception {
		int vers=h.alloc(4);h.eq("URLGetURLAccessVersion",0,h.call("URLGetURLAccessVersion",vers));h.check("version 2.x",(h.readLong(vers)>>>24)==2);
		int handle=h.call("NewHandle",0);
		h.eq("URLSimpleDownload to a Handle",0,h.call("URLSimpleDownload",h.cstr(base+"/hello.txt"),0,handle,0,0,0));
		h.eq("handle data","Hello, URL Access!",handleText(h,handle));
		h.eq("URLSimpleDownload after a redirect",0,h.call("URLSimpleDownload",h.cstr(base+"/redirect"),0,handle,0,0,0));
		h.eq("redirected data","Hello, URL Access!",handleText(h,handle));
		// into a file
		File file=new File(folder(),"url-download.bin");file.delete();
		int spec=h.alloc(70);h.rt.libraries.makeFSSpec(file,spec);
		h.eq("URLSimpleDownload to a file",0,h.call("URLSimpleDownload",h.cstr(base+"/big.bin"),spec,0,0,0,0));
		h.check("file data",java.util.Arrays.equals(BIG,Files.readAllBytes(file.toPath())));
		h.eq("existing file without kURLReplaceExistingFlag",-30772,h.call("URLSimpleDownload",h.cstr(base+"/hello.txt"),spec,0,0,0,0));
		h.eq("kURLReplaceExistingFlag",0,h.call("URLSimpleDownload",h.cstr(base+"/hello.txt"),spec,0,1,0,0));
		h.eq("replaced file","Hello, URL Access!",new String(Files.readAllBytes(file.toPath()),StandardCharsets.ISO_8859_1));
		// into a folder: named after the URL, and the FSSpec names the file afterwards
		File dir=new File(folder(),"url-folder");dir.mkdirs();File inDir=new File(dir,"hello.txt");inDir.delete();
		int dirSpec=h.alloc(70);h.rt.libraries.makeFSSpec(dir,dirSpec);
		h.eq("URLSimpleDownload to a folder",0,h.call("URLSimpleDownload",h.cstr(base+"/hello.txt"),dirSpec,0,0,0,0));
		h.check("file in the folder",inDir.isFile()&&inDir.length()==18);
		h.eq("FSSpec names the file","hello.txt",h.readP(dirSpec+6));
		// POST with request properties (URLDownload on a reference)
		int slot=h.alloc(4);
		h.eq("URLNewReference",0,h.call("URLNewReference",h.cstr(base+"/echo"),slot));int ref=h.readLong(slot);
		h.eq("set method",0,h.call("URLSetProperty",ref,h.cstr("URLHTTPRequestMethod"),h.cstr("POST"),5));
		h.eq("set body",0,h.call("URLSetProperty",ref,h.cstr("URLHTTPRequestBody"),h.cstr("a=1"),3));
		h.eq("set header",0,h.call("URLSetProperty",ref,h.cstr("URLHTTPRequestHeader"),h.cstr("X-Hz: 42\r\n"),10));
		h.eq("set read-only property",-30780,h.call("URLSetProperty",ref,h.cstr("URLMIMEType"),h.cstr("x"),2));
		h.eq("URLDownload (POST)",0,h.call("URLDownload",ref,0,handle,0,0,0));
		h.check("POST echoed: "+handleText(h,handle),handleText(h,handle).startsWith("POST a=1 42 URLAccess/2.0"));
		int state=h.alloc(4);h.call("URLGetCurrentState",ref,state);
		h.check("state after URLDownload",h.readLong(state)==6||h.readLong(state)==9);
		h.eq("URLDisposeReference",0,h.call("URLDisposeReference",ref));
		h.eq("disposed reference",-30770,h.call("URLGetCurrentState",ref,state));
		// upload a file (http PUT)
		Files.write(file.toPath(),"uploaded bytes".getBytes(StandardCharsets.ISO_8859_1));
		h.eq("URLSimpleUpload",0,h.call("URLSimpleUpload",h.cstr(base+"/echo"),spec,0,0,0));
		h.eq("uploaded","uploaded bytes",lastUpload);
		// file: URLs of host files
		String classic=h.rt.toolbox.files.classicPath(file);
		StringBuilder url=new StringBuilder("file:///");for(String part:classic.split(":"))url.append(part.replace(" ","%20")).append('/');url.setLength(url.length()-1);
		h.eq("URLSimpleDownload of a file: URL "+url,0,h.call("URLSimpleDownload",h.cstr(url.toString()),0,handle,0,0,0));
		h.eq("file: data","uploaded bytes",handleText(h,handle));
		// the classic form: file:///<volume>/<folders>/<name>
		FileManager68k fm=h.rt.toolbox.files.fileManager;
		File target=new File(h.rt.toolbox.files.systemFile().getParentFile(),"hz-url-classic.txt");Files.write(target.toPath(),"classic".getBytes(StandardCharsets.ISO_8859_1));
		try{
			List<String> parts=new ArrayList<String>();File f=target.getCanonicalFile();
			while(f!=null&&!fm.volumeRoot(f)){parts.add(0,f.getName());f=f.getParentFile();}
			h.check("volume root found",f!=null);parts.add(0,fm.volumeNameOf(f));
			StringBuilder classicUrl=new StringBuilder("file://");for(String part:parts)classicUrl.append('/').append(part.replace(" ","%20"));
			h.eq("URLSimpleDownload of "+classicUrl,0,h.call("URLSimpleDownload",h.cstr(classicUrl.toString()),0,handle,0,0,0));
			h.eq("classic file: data","classic",handleText(h,handle));
		}finally{target.delete();}
	}

	static void async(PpcCarbonHarness h,String base) throws Exception {
		Thread emulation=Thread.currentThread();
		List<Integer> events=Collections.synchronizedList(new ArrayList<Integer>());List<String> wrongThreads=Collections.synchronizedList(new ArrayList<String>());
		int[] contexts={0};
		int notify=h.rt.nativeVector("testURLNotify",(r,c)->{ // (userContext, event, callbackInfo)
			if(Thread.currentThread()!=emulation)wrongThreads.add(Thread.currentThread().getName());
			contexts[0]=r.arg(0);events.add(r.arg(1));
			if(r.memory.readLong(r.arg(2)+4)==0)wrongThreads.add("no urlRef in URLCallbackInfo");
			r.ret(0);});
		int slot=h.alloc(4);h.eq("URLNewReference",0,h.call("URLNewReference",h.cstr(base+"/big.bin"),slot));int ref=h.readLong(slot);
		int state=h.alloc(4),buffer=h.alloc(4),size=h.alloc(4),available=h.alloc(4),error=h.alloc(4);
		h.call("URLGetCurrentState",ref,state);h.eq("state before URLOpen",0,h.readLong(state));
		h.eq("property not yet known",-30777,h.call("URLGetPropertySize",ref,h.cstr("URLResourceSize"),size));
		h.eq("URLOpen",0,h.call("URLOpen",ref,0,0,notify,-1,0x1234));
		h.eq("URLOpen twice",-30781,h.call("URLOpen",ref,0,0,notify,-1,0x1234));
		java.io.ByteArrayOutputStream got=new java.io.ByteArrayOutputStream();
		List<Integer> states=new ArrayList<Integer>();
		long deadline=System.currentTimeMillis()+20000;
		while(System.currentTimeMillis()<deadline){
			h.call("URLIdle");
			h.call("URLGetCurrentState",ref,state);int s=h.readLong(state);if(states.isEmpty()||states.get(states.size()-1)!=s)states.add(s);
			if(s==0x15){
				h.eq("URLGetDataAvailable",0,h.call("URLGetDataAvailable",ref,available));h.check("data available",h.readLong(available)>0);
				h.eq("URLGetBuffer",0,h.call("URLGetBuffer",ref,buffer,size));
				int p=h.readLong(buffer),n=h.readLong(size);got.write(h.memory.readBytes(p,n));
				h.eq("URLReleaseBuffer",0,h.call("URLReleaseBuffer",ref,p));
			}
			if(s==9||s==7)break;
			Thread.sleep(2);
		}
		h.call("URLGetError",ref,error);h.eq("URLGetError",0,h.readLong(error));
		h.eq("final state (states seen "+states+")",9,h.readLong(state));
		h.check("transaction complete state seen: "+states,states.contains(6));
		h.check("downloaded data ("+got.size()+" bytes)",java.util.Arrays.equals(BIG,got.toByteArray()));
		for(int i=0;i<3;i++)h.call("URLIdle");
		h.check("notifier on the emulation thread only: "+wrongThreads,wrongThreads.isEmpty());
		h.eq("userContext",0x1234,contexts[0]);
		for(int e:new int[]{1,4,5,0x15,6,9,30,32})h.check("event "+e+" delivered: "+events,events.contains(e));
		h.check("completed after transaction complete",events.indexOf(9)>events.lastIndexOf(0x15)&&events.indexOf(9)>events.indexOf(6));
		// properties
		h.eq("URLGetPropertySize resource size",0,h.call("URLGetPropertySize",ref,h.cstr("URLResourceSize"),size));h.eq("size of size",4,h.readLong(size));
		int value=h.alloc(1024);
		h.eq("URLGetProperty resource size",0,h.call("URLGetProperty",ref,h.cstr("URLResourceSize"),value,4));h.eq("resource size",BIG.length,h.readLong(value));
		h.eq("URLGetProperty MIME type",0,h.call("URLGetProperty",ref,h.cstr("URLMIMEType"),value,1024));h.eq("MIME type","application/octet-stream",h.readC(value));
		h.eq("URLGetProperty status",0,h.call("URLGetProperty",ref,h.cstr("URLStatusString"),value,1024));h.check("status: "+h.readC(value),h.readC(value).contains("200"));
		h.eq("URLGetProperty response header",0,h.call("URLGetProperty",ref,h.cstr("URLHTTPRespHeader"),value,1024));
		h.check("response header: "+h.readC(value),h.readC(value).toLowerCase().contains("content-type: application/octet-stream"));
		h.eq("URLGetProperty last modified",0,h.call("URLGetProperty",ref,h.cstr("URLLastModifiedTime"),value,4));
		h.eq("last modified (2020-01-01 in Mac seconds, local time)",FileManager68k.macDate(1577836800000L),h.readLong(value));
		h.eq("URLGetProperty URL",0,h.call("URLGetProperty",ref,h.cstr("URLString"),value,1024));h.eq("URL",base+"/big.bin",h.readC(value));
		h.eq("buffer too small",-30779,h.call("URLGetProperty",ref,h.cstr("URLString"),value,4));
		h.eq("unknown property",-30778,h.call("URLGetProperty",ref,h.cstr("URLNoSuchThing"),value,4));
		h.eq("URLGetProperty user agent",0,h.call("URLGetProperty",ref,h.cstr("URLHTTPUserAgent"),value,1024));h.check("user agent",h.readC(value).startsWith("URLAccess/2.0"));
		h.eq("URLDisposeReference",0,h.call("URLDisposeReference",ref));
		// a program that only calls WaitNextEvent and takes the data in its notifier
		java.io.ByteArrayOutputStream inNotifier=new java.io.ByteArrayOutputStream();List<Integer> wneEvents=Collections.synchronizedList(new ArrayList<Integer>());
		int[] refBox={0};int nb=h.alloc(4),ns=h.alloc(4);
		int drainer=h.rt.nativeVector("testURLDrainer",(r,c)->{
			int event=r.arg(1);wneEvents.add(event);
			if(Thread.currentThread()!=emulation)wrongThreads.add(Thread.currentThread().getName());
			if(event==0x15)try{
				h.call("URLGetBuffer",refBox[0],nb,ns);int p=h.readLong(nb);inNotifier.write(h.memory.readBytes(p,h.readLong(ns)));h.call("URLReleaseBuffer",refBox[0],p);
			}catch(Exception e){throw new RuntimeException(e);}
			r.ret(0);});
		h.eq("URLNewReference (WaitNextEvent)",0,h.call("URLNewReference",h.cstr(base+"/big.bin"),slot));refBox[0]=h.readLong(slot);
		h.eq("URLOpen (WaitNextEvent)",0,h.call("URLOpen",refBox[0],0,0,drainer,(1<<(0x15-1))|(1<<(9-1))|(1<<(7-1)),0));
		int eventRecord=h.alloc(16);deadline=System.currentTimeMillis()+20000;
		while(!wneEvents.contains(9)&&!wneEvents.contains(7)&&System.currentTimeMillis()<deadline)h.call("WaitNextEvent",0xffff,eventRecord,1,0);
		h.check("completed through WaitNextEvent: "+wneEvents.size()+" events",wneEvents.contains(9));
		h.check("data taken in the notifier ("+inNotifier.size()+" bytes)",java.util.Arrays.equals(BIG,inNotifier.toByteArray()));
		h.check("notifier on the emulation thread only: "+wrongThreads,wrongThreads.isEmpty());
		h.call("URLDisposeReference",refBox[0]);
		// an asynchronous 404, polled without a notifier; response header known after the error
		h.eq("URLNewReference 404",0,h.call("URLNewReference",h.cstr(base+"/missing"),slot));ref=h.readLong(slot);
		h.eq("URLOpen 404",0,h.call("URLOpen",ref,0,0,0,0,0));
		deadline=System.currentTimeMillis()+10000;
		do{h.call("URLIdle");h.call("URLGetCurrentState",ref,state);Thread.sleep(2);}while(h.readLong(state)!=7&&System.currentTimeMillis()<deadline);
		h.eq("404 state",7,h.readLong(state));h.call("URLGetError",ref,error);h.eq("404 error (fnfErr)",-43,h.readLong(error));
		h.eq("404 status known",0,h.call("URLGetProperty",ref,h.cstr("URLStatusString"),value,1024));h.check("404 status: "+h.readC(value),h.readC(value).contains("404"));
		h.call("URLDisposeReference",ref);
		// URLAbort on a download the program does not drain
		h.eq("URLNewReference abort",0,h.call("URLNewReference",h.cstr(base+"/big.bin"),slot));ref=h.readLong(slot);
		events.clear();
		h.eq("URLOpen abort",0,h.call("URLOpen",ref,0,0,notify,-1,0));
		h.eq("URLAbort",0,h.call("URLAbort",ref));
		deadline=System.currentTimeMillis()+10000;
		do{h.call("URLIdle");h.call("URLGetCurrentState",ref,state);Thread.sleep(2);}while(h.readLong(state)!=9&&System.currentTimeMillis()<deadline);
		h.eq("aborted state ends completed",9,h.readLong(state));
		h.check("abort events: "+events,events.contains(8)&&events.contains(9));
		h.call("URLGetError",ref,error);h.eq("abort error",-128,h.readLong(error));
		h.call("URLDisposeReference",ref);
	}

	static void errors(PpcCarbonHarness h,String base) throws Exception {
		int handle=h.call("NewHandle",0),slot=h.alloc(4);
		h.eq("404",-43,h.call("URLSimpleDownload",h.cstr(base+"/missing"),0,handle,0,0,0));
		h.eq("unsupported scheme (URLNewReference)",-30774,h.call("URLNewReference",h.cstr("gopher://example.com/"),slot));
		h.eq("unsupported scheme (URLSimpleDownload)",-30774,h.call("URLSimpleDownload",h.cstr("gopher://example.com/"),0,handle,0,0,0));
		h.eq("invalid URL",-30773,h.call("URLNewReference",h.cstr("no url here"),slot));
		h.eq("no destination",-50,h.call("URLSimpleDownload",h.cstr(base+"/hello.txt"),0,0,0,0,0));
		h.eq("invalid reference",-30770,h.call("URLAbort",0x1000));
		h.eq("connection refused",-3260,h.call("URLSimpleDownload",h.cstr("http://127.0.0.1:1/x"),0,handle,0,0,0));
		if(Sandbox.enabled){ // the Sandbox's no: kEACCESErr, before any connection
			String policy=System.getProperty("hz.sandbox");
			System.setProperty("hz.sandbox","ask");
			Sandbox.decider=r->r.subject!=null&&r.subject.startsWith("denied.invalid")?Sandbox.Answer.DENY:Sandbox.Answer.ALLOW_ONCE;
			try{h.eq("Sandbox refusal",-3212,h.call("URLSimpleDownload",h.cstr("http://denied.invalid/x"),0,handle,0,0,0));}
			finally{Sandbox.decider=null;if(policy==null)System.clearProperty("hz.sandbox");else System.setProperty("hz.sandbox",policy);}
		}else TestSkip.part("Sandbox confirmations are off in the preferences: the refusal is not tested");
		int type=h.alloc(4),creator=h.alloc(4);
		h.eq("URLGetFileInfo",0,h.call("URLGetFileInfo",h.pstr("readme.txt"),type,creator));h.eq("text type",PpcUrlAccess.fourcc("TEXT"),h.readLong(type));
	}

	static void keychain(PpcCarbonHarness h) throws Exception {
		int p=h.alloc(64);
		h.eq("KCGetKeychainManagerVersion(NULL) (KeychainManagerAvailable)",0,h.call("KCGetKeychainManagerVersion",0));
		h.eq("KCGetKeychainManagerVersion",0,h.call("KCGetKeychainManagerVersion",p));h.check("version 2",(h.readLong(p)>>>24)==2);
		h.eq("KCCountKeychains",0,h.call("KCCountKeychains")&0xffff);
		h.eq("KCGetStatus",-25307,h.call("KCGetStatus",0,p));
		h.eq("KCGetIndKeychain",-25294,h.call("KCGetIndKeychain",1,p));h.eq("no keychain ref",0,h.readLong(p));
		h.eq("KCGetDefaultKeychain",-25307,h.call("KCGetDefaultKeychain",p));
		h.eq("KCUnlock",-25307,h.call("KCUnlock",0,0));
		int actual=h.alloc(4),item=h.alloc(4),buf=h.alloc(64);h.memory.writeLong(actual,99);h.memory.writeLong(item,99);
		// Fetch 4.0.1's calls
		h.eq("kcfindinternetpassword",-25300,h.call("kcfindinternetpassword",h.cstr("ftp.example.com"),0,h.cstr("user"),21,PpcUrlAccess.fourcc("ftp "),0,64,buf,actual,item));
		h.eq("actual length cleared",0,h.readLong(actual));h.eq("item cleared",0,h.readLong(item));
		h.eq("kcaddinternetpassword",-25307,h.call("kcaddinternetpassword",h.cstr("ftp.example.com"),0,h.cstr("user"),21,PpcUrlAccess.fourcc("ftp "),0,6,h.cstr("secret"),item));
		h.eq("KCSetAttribute on no item",-25304,h.call("KCSetAttribute",0,p));
		h.eq("KCDeleteItem",-25304,h.call("KCDeleteItem",0));
		h.eq("KCFindGenericPassword",-25300,h.call("KCFindGenericPassword",h.pstr("svc"),h.pstr("acct"),64,buf,actual,item));
		h.eq("KCIsInteractionAllowed",1,h.call("KCIsInteractionAllowed")&0xff);
		// an item made in memory: attributes round-trip, but it cannot be added
		h.eq("KCNewItem",0,h.call("KCNewItem",PpcUrlAccess.fourcc("genp"),PpcUrlAccess.fourcc("HZts"),4,h.cstr("data"),item));int it=h.readLong(item);
		int attr=h.alloc(12);h.memory.writeLong(attr,PpcUrlAccess.fourcc("acct"));h.memory.writeLong(attr+4,5);h.memory.writeLong(attr+8,h.cstr("alice"));
		h.eq("KCSetAttribute",0,h.call("KCSetAttribute",it,attr));
		h.memory.writeLong(attr+4,64);h.memory.writeLong(attr+8,buf);
		h.eq("KCGetAttribute",0,h.call("KCGetAttribute",it,attr,actual));h.eq("attribute length",5,h.readLong(actual));
		h.eq("attribute","alice",new String(h.memory.readBytes(buf,5),StandardCharsets.ISO_8859_1));
		h.memory.writeLong(attr,PpcUrlAccess.fourcc("clas"));h.memory.writeLong(attr+4,64);
		h.eq("class attribute",0,h.call("KCGetAttribute",it,attr,actual));h.eq("class",PpcUrlAccess.fourcc("genp"),h.readLong(buf));
		h.eq("KCAddItem",-25307,h.call("KCAddItem",it));
		h.eq("KCReleaseItem",0,h.call("KCReleaseItem",item));h.eq("item ref cleared",0,h.readLong(item));
	}

	static void internetConfig(PpcCarbonHarness h) throws Exception {
		int instSlot=h.alloc(4);h.eq("ICStart",0,h.call("ICStart",instSlot,PpcUrlAccess.fourcc("HZts")));int inst=h.readLong(instSlot);
		int selStart=h.alloc(4),selEnd=h.alloc(4),url=h.call("NewHandle",0);
		String text="see http://example.com/x now";int data=h.cstr(text);
		h.memory.writeLong(selStart,10);h.memory.writeLong(selEnd,10);
		h.eq("ICParseURL",0,h.call("ICParseURL",inst,h.pstr(""),data,text.length(),selStart,selEnd,url));
		h.eq("URL","http://example.com/x",handleText(h,url));h.eq("selStart",4,h.readLong(selStart));h.eq("selEnd",24,h.readLong(selEnd));
		text="Mail joe@example.com.";data=h.cstr(text);h.memory.writeLong(selStart,8);h.memory.writeLong(selEnd,8);
		h.eq("ICParseURL with a hint",0,h.call("ICParseURL",inst,h.pstr("mailto"),data,text.length(),selStart,selEnd,url));
		h.eq("mailto URL","mailto:joe@example.com",handleText(h,url));h.eq("without the period",20,h.readLong(selEnd));
		text="see <URL:http://a.example/lo\rng> ok";data=h.cstr(text);h.memory.writeLong(selStart,12);h.memory.writeLong(selEnd,12);
		h.eq("ICParseURL in brackets",0,h.call("ICParseURL",inst,h.pstr(""),data,text.length(),selStart,selEnd,url));
		h.eq("bracketed URL","http://a.example/long",handleText(h,url));h.eq("bracket start",4,h.readLong(selStart));h.eq("bracket end",32,h.readLong(selEnd));
		text="plain words only";data=h.cstr(text);h.memory.writeLong(selStart,3);h.memory.writeLong(selEnd,3);
		h.eq("no URL (icNoURLErr)",-673,h.call("ICParseURL",inst,h.pstr(""),data,text.length(),selStart,selEnd,url));
		// preferences
		int size=h.alloc(4),attr=h.alloc(4),buf=h.alloc(64);
		h.memory.writeLong(size,64);h.eq("unknown preference",-666,h.call("ICGetPref",inst,h.pstr("HZNoSuchKey"),attr,buf,size));h.eq("size cleared",0,h.readLong(size));
		h.eq("ICSetPref",0,h.call("ICSetPref",inst,h.pstr("HZTestKey"),0,h.cstr("abc"),3));
		h.memory.writeLong(size,64);h.eq("ICGetPref",0,h.call("ICGetPref",inst,h.pstr("HZTestKey"),attr,buf,size));h.eq("size",3,h.readLong(size));h.eq("value","abc",h.readC(buf).substring(0,3));
		h.memory.writeLong(size,2);h.eq("icTruncatedErr",-670,h.call("ICGetPref",inst,h.pstr("HZTestKey"),attr,buf,size));h.eq("true size",3,h.readLong(size));
		h.memory.writeLong(size,64);h.eq("built-in RealName",0,h.call("ICGetPref",inst,h.pstr("RealName"),attr,buf,size));
		h.eq("ICCountPref",0,h.call("ICCountPref",inst,size));h.eq("count",1,h.readLong(size));
		h.eq("ICGetIndPref",0,h.call("ICGetIndPref",inst,1,buf));h.eq("key","HZTestKey",h.readP(buf));
		h.eq("ICDeletePref",0,h.call("ICDeletePref",inst,h.pstr("HZTestKey")));
		h.memory.writeLong(size,64);h.eq("deleted",-666,h.call("ICGetPref",inst,h.pstr("HZTestKey"),attr,buf,size));
		h.eq("ICBegin read-only",0,h.call("ICBegin",inst,1));
		h.eq("ICGetPerm",0,h.call("ICGetPerm",inst,buf));h.eq("perm",1,h.readByte(buf));
		h.eq("ICSetPref read-only",-667,h.call("ICSetPref",inst,h.pstr("HZTestKey"),0,h.cstr("x"),1));
		h.eq("ICEnd",0,h.call("ICEnd",inst));
		h.eq("ICGetConfigName",0,h.call("ICGetConfigName",inst,0,buf));h.check("config name",h.readP(buf).length()>0);
		h.eq("ICEditPreferences (no Internet control panel)",-43,h.call("ICEditPreferences",inst,h.pstr("")));
		// the 'GURL' event
		int urlH=h.call("NewHandle",0);h.eq("PtrToXHand",0,h.call("PtrToXHand",h.cstr("http://example.com/"),urlH,19));
		int event=h.alloc(8);
		h.eq("ICCreateGURLEvent",0,h.call("ICCreateGURLEvent",inst,PpcUrlAccess.fourcc("MOSS"),urlH,event));
		int type=h.alloc(4),actual=h.alloc(4);
		h.eq("direct object",0,h.call("AEGetParamPtr",event,0x2d2d2d2d,PpcUrlAccess.fourcc("TEXT"),type,buf,64,actual));
		h.eq("URL in the event","http://example.com/",new String(h.memory.readBytes(buf,h.readLong(actual)),StandardCharsets.ISO_8859_1));
		h.eq("event class",0,h.call("AEGetAttributePtr",event,PpcUrlAccess.fourcc("evcl"),PpcUrlAccess.fourcc("type"),type,buf,4,actual));h.eq("class GURL",PpcUrlAccess.fourcc("GURL"),h.readLong(buf));
		h.call("AEDisposeDesc",event);
	}
}
