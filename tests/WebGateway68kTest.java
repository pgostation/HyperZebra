import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPOutputStream;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * The web gateway for the VM's old browsers (WebGateway68k): which connections it takes, then requests as an old browser sends
 * them, answered by an HTTPS server on the loopback interface (a new self-signed certificate for localhost, made with the JDK's
 * keytool) and, for hosts without HTTPS, by a plain HTTP server that stands in for port 80: links and redirects made http://,
 * headers left out, cookies, gzip, POST bodies, pictures untouched, the way back to plain HTTP, Bad Gateway, bytes that are not HTTP.
 */
public class WebGateway68kTest {
	static int checks;
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);checks++;}

	/** An HTTPS server on the loopback interface with a self-signed certificate for localhost, and a TLS context that trusts it. */
	static final class Https {
		final HttpsServer server;final SSLContext trust;
		Https(HttpsServer server,SSLContext trust){this.server=server;this.trust=trust;}
		int port(){return server.getAddress().getPort();}
	}
	static Https https() throws Exception {
		File dir=Files.createTempDirectory("hz-gateway").toFile();dir.deleteOnExit();
		File store=new File(dir,"localhost.p12");store.deleteOnExit();
		File keytool=new File(System.getProperty("java.home"),"bin/keytool"+(File.separatorChar=='\\'?".exe":""));
		Process p=new ProcessBuilder(keytool.getPath(),"-genkeypair","-alias","localhost","-keyalg","RSA","-keysize","2048","-dname","CN=localhost",
			"-ext","SAN=dns:localhost,ip:127.0.0.1","-validity","2","-storetype","PKCS12","-keystore",store.getPath(),"-storepass","gateway","-keypass","gateway")
			.redirectErrorStream(true).start();
		String said=new String(p.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
		if(p.waitFor()!=0)throw new AssertionError("keytool: "+said);
		char[] pass="gateway".toCharArray();
		KeyStore keys=KeyStore.getInstance("PKCS12");try(InputStream in=new FileInputStream(store)){keys.load(in,pass);}
		KeyManagerFactory kmf=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());kmf.init(keys,pass);
		SSLContext serverTls=SSLContext.getInstance("TLS");serverTls.init(kmf.getKeyManagers(),null,null);
		KeyStore trusted=KeyStore.getInstance("PKCS12");trusted.load(null,null);trusted.setCertificateEntry("localhost",keys.getCertificate("localhost"));
		TrustManagerFactory tmf=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tmf.init(trusted);
		SSLContext trust=SSLContext.getInstance("TLS");trust.init(null,tmf.getTrustManagers(),null);
		HttpsServer server=HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);
		server.setHttpsConfigurator(new HttpsConfigurator(serverTls));
		return new Https(server,trust);
	}

	/** What the HTTPS server last saw of a request, by header name (lower case). */
	static final Map<String,String> seen=new ConcurrentHashMap<String,String>();
	static final byte[] GIF="GIF89a https://not.a.link \u0000ÿ".getBytes(StandardCharsets.ISO_8859_1);
	/** An 8x8 PNG in quarters: opaque red, clear, half-transparent blue (blended onto white), opaque green (the JDK's GIF reader
	 *  misreads the smallest pictures, which other readers take as written). */
	static final byte[] LOGO=png(new int[]{0xffff0000,0x00000000,0x800000ff,0xff00ff00});
	/** The same without transparency (an RGB PNG). */
	static final byte[] PHOTO=png(new int[]{0xffff0000,0xff0000ff,0xffffff00,0xff00ff00},java.awt.image.BufferedImage.TYPE_INT_RGB);
	static byte[] png(int[] quarters){return png(quarters,java.awt.image.BufferedImage.TYPE_INT_ARGB);}
	static byte[] png(int[] quarters,int kind){
		try{
			java.awt.image.BufferedImage i=new java.awt.image.BufferedImage(8,8,kind);
			for(int y=0;y<8;y++)for(int x=0;x<8;x++)i.setRGB(x,y,quarters[(y/4)*2+x/4]);
			ByteArrayOutputStream o=new ByteArrayOutputStream();javax.imageio.ImageIO.write(i,"png",o);return o.toByteArray();
		}catch(java.io.IOException e){throw new AssertionError(e);}
	}

	static void reply(HttpExchange x,int code,String type,byte[] body,String... headers) throws java.io.IOException {
		for(int i=0;i+1<headers.length;i+=2)x.getResponseHeaders().add(headers[i],headers[i+1]);
		if(type!=null)x.getResponseHeaders().set("Content-Type",type);
		boolean none=body==null||x.getRequestMethod().equals("HEAD")||code==304;
		x.sendResponseHeaders(code,none?-1:body.length);
		if(!none)try(OutputStream o=x.getResponseBody()){o.write(body);}
		x.close();
	}
	static void site(HttpsServer server){
		server.createContext("/",x->{
			seen.clear();
			x.getRequestHeaders().forEach((k,v)->seen.put(k.toLowerCase(),String.join(",",v)));
			seen.put("method",x.getRequestMethod());
			byte[] posted=x.getRequestBody().readAllBytes();seen.put("body",new String(posted,StandardCharsets.ISO_8859_1));
			String path=x.getRequestURI().getRawPath()+(x.getRequestURI().getRawQuery()!=null?"?"+x.getRequestURI().getRawQuery():"");
			seen.put("path",path);
			switch(x.getRequestURI().getPath()){
				case "/page":
					reply(x,200,"text/html; charset=utf-8",("<a href=\"https://secure.test/next\">n</a><div data-u=\"https:\\/\\/secure.test\\/x\"></div>"
						+"<script>document.write('<b>ran</b>')</script><style>p{color:red}</style><noscript><i>no scripts</i></noscript>"
						+"<img src=\"HTTPS://img.test/a.gif\"> café https:no-slashes").getBytes(StandardCharsets.UTF_8),
						"Strict-Transport-Security","max-age=31536000","Content-Security-Policy","upgrade-insecure-requests",
						"Set-Cookie","id=1; Path=/; Secure; HttpOnly; SameSite=None","Set-Cookie","lang=ja; Path=/");
					break;
				case "/utf8":reply(x,200,"text/html",("<html><head><meta charset=\"utf-8\"></head><body>日本語 “q” café 🍣"
					+"<svg viewBox=\"0 0 1 1\"><title>icon</title></svg></body></html>").getBytes(StandardCharsets.UTF_8));break;
				case "/xhtml":reply(x,200,"application/xhtml+xml; charset=utf-8","<p>x</p>".getBytes(StandardCharsets.UTF_8));break;
				case "/moved":reply(x,301,"text/html","<a href=\"https://secure.test/new\">here</a>".getBytes(StandardCharsets.ISO_8859_1),"Location","https://secure.test/new");break;
				case "/moved308":reply(x,308,null,new byte[0],"Location","https://secure.test/new308");break;
				case "/gzip":{
					ByteArrayOutputStream z=new ByteArrayOutputStream();
					try(GZIPOutputStream g=new GZIPOutputStream(z)){g.write("a{background:url(https://secure.test/b.png)}".getBytes(StandardCharsets.ISO_8859_1));}
					reply(x,200,"text/css",z.toByteArray(),"Content-Encoding","gzip");break;
				}
				case "/image":reply(x,200,"image/gif",GIF);break;
				case "/logo.png":reply(x,200,"image/png",LOGO);break;
				case "/photo.png":reply(x,200,"image/png",PHOTO);break;
				case "/echo":reply(x,200,"text/plain",("got "+x.getRequestMethod()+" "+new String(posted,StandardCharsets.ISO_8859_1)).getBytes(StandardCharsets.ISO_8859_1));break;
				case "/same":reply(x,304,null,null,"ETag","\"v1\"");break;
				case "/down":reply(x,301,null,new byte[0],"Location","http://down.test/down");break;
				default:reply(x,404,"text/plain","not here".getBytes(StandardCharsets.ISO_8859_1));
			}
		});
	}

	static String exchange(int port,String name,String request) throws Exception {return exchange(port,name,request.getBytes(StandardCharsets.ISO_8859_1),null);}
	static String exchange(int port,String name,String request,StackTextEncoding system) throws Exception {return exchange(port,name,request.getBytes(StandardCharsets.ISO_8859_1),system);}
	/** A request through the gateway as the VM makes one: redirect, connect, register, send, read until the gateway closes. */
	static String exchange(int port,String name,byte[] request,StackTextEncoding system) throws Exception {
		InetAddress loopback=InetAddress.getLoopbackAddress();
		InetSocketAddress via=WebGateway68k.redirect(loopback,port);
		check(via!=null&&via.getPort()!=port,"the connection to port "+port+" goes to the gateway");
		try(Socket s=new Socket()){
			s.connect(via,5000);WebGateway68k.connected(s,name,loopback,port,system);
			s.setSoTimeout(30000);
			s.getOutputStream().write(request);s.getOutputStream().flush();
			return new String(s.getInputStream().readAllBytes(),StandardCharsets.ISO_8859_1);
		}
	}
	static String head(String response){int end=response.indexOf("\r\n\r\n");return end<0?response:response.substring(0,end+2);}
	static String body(String response){int end=response.indexOf("\r\n\r\n");return end<0?"":response.substring(end+4);}
	static String header(String response,String name){
		for(String l:head(response).split("\r\n"))if(l.regionMatches(true,0,name+":",0,name.length()+1))return l.substring(name.length()+1).trim();
		return null;
	}
	static int freePort() throws Exception {try(ServerSocket s=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){return s.getLocalPort();}}

	public static void main(String[] args) throws Exception {
		rules();
		Https h=https();site(h.server);h.server.start();
		HttpServer plain=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0); // the hosts' port 80
		plain.createContext("/",x->reply(x,200,"text/html",("plain "+x.getRequestURI().getPath()+" https://keep").getBytes(StandardCharsets.ISO_8859_1)));
		plain.start();
		ServerSocket echo=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
		Thread echoing=new Thread(()->{try(Socket s=echo.accept()){byte[] b=s.getInputStream().readNBytes(6);s.getOutputStream().write(b);s.getOutputStream().flush();}catch(Exception e){e.printStackTrace();}});
		echoing.setDaemon(true);echoing.start();
		int plainPort=plain.getAddress().getPort(),echoPort=echo.getLocalPort(),closedPort=freePort(),httpsPort=h.port();
		WebGateway68k.resetForTest();
		WebGateway68k.sslForTest=h.trust;
		WebGateway68k.interceptForTest=a->a.getAddress().isLoopbackAddress()&&(a.getPort()==plainPort||a.getPort()==echoPort||a.getPort()==closedPort);
		WebGateway68k.upstreamForTest=host->host.equals("secure.test")||host.equals("down.test")?"https://localhost:"+httpsPort
			:host.equals("nohttps.test")||host.equals("dead.test")?"https://localhost:"+closedPort:"https://unused.invalid";
		try{
			pages(plainPort);
			plainHosts(plainPort,closedPort);
			// not HTTP: the bytes pass through both ways
			String echoed=exchange(echoPort,null,"PING\r\n");
			check(echoed.equals("PING\r\n"),"bytes that are not HTTP pass through: "+echoed);
			// a connection the VM did not register is closed without an answer
			InetSocketAddress via=WebGateway68k.redirect(InetAddress.getLoopbackAddress(),plainPort);
			try(Socket s=new Socket()){
				s.connect(via,5000);s.setSoTimeout(20000);
				s.getOutputStream().write("GET /page HTTP/1.0\r\nHost: secure.test\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
				int got;try{got=s.getInputStream().read();}catch(java.net.SocketException e){got=-1;} // closed with the request unread: a reset
				check(got<0,"a stranger's connection to the gateway gets nothing");
			}
		}finally{
			WebGateway68k.interceptForTest=null;WebGateway68k.upstreamForTest=null;WebGateway68k.sslForTest=null;WebGateway68k.resetForTest();
			h.server.stop(0);plain.stop(0);echo.close();
		}
		System.out.println("web gateway: "+checks+" checks passed");
	}

	private static Https shared;private static HttpServer sharedPlain;
	/** For the VM's tests: the HTTPS site above for host secure.test, a plain server that stands in for its port 80, the gateway
	 *  set up to take connections to that server; returns the server's port. */
	static int startSite() throws Exception {
		shared=https();site(shared.server);shared.server.start();
		sharedPlain=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);
		sharedPlain.createContext("/",x->reply(x,200,"text/plain","plain".getBytes(StandardCharsets.ISO_8859_1)));sharedPlain.start();
		int port=sharedPlain.getAddress().getPort(),httpsPort=shared.port();
		WebGateway68k.resetForTest();WebGateway68k.sslForTest=shared.trust;
		WebGateway68k.interceptForTest=a->a.getAddress().isLoopbackAddress()&&a.getPort()==port;
		WebGateway68k.upstreamForTest=host->"https://localhost:"+httpsPort;
		return port;
	}
	static void stopSite(){
		WebGateway68k.interceptForTest=null;WebGateway68k.upstreamForTest=null;WebGateway68k.sslForTest=null;WebGateway68k.resetForTest();
		if(shared!=null)shared.server.stop(0);if(sharedPlain!=null)sharedPlain.stop(0);shared=null;sharedPlain=null;
	}

	/** Which connections go to the gateway, and the rewriting rules. */
	static void rules() throws Exception {
		InetAddress internet=InetAddress.getByAddress(new byte[]{93,(byte)184,(byte)215,14});
		check(WebGateway68k.redirect(internet,80)!=null,"port 80 on the internet: the gateway");
		check(WebGateway68k.redirect(internet,8080)==null&&WebGateway68k.redirect(internet,443)==null&&WebGateway68k.redirect(internet,21)==null,"other ports: direct");
		for(String local:new String[]{"127.0.0.1","192.168.1.10","10.0.0.2","172.16.5.5","169.254.1.1","100.64.0.1","0.0.0.0"})
			check(WebGateway68k.redirect(InetAddress.getByName(local),80)==null,local+":80 stays direct");
		check(new String(WebGateway68k.rewriteLinks("x https://a/ HTTPS://b https:\\/\\/c https:d http://e".getBytes(StandardCharsets.ISO_8859_1)),StandardCharsets.ISO_8859_1)
			.equals("x http://a/ HTTP://b http:\\/\\/c https:d http://e"),"links made http://");
		check(WebGateway68k.plainCookie("id=1; Path=/; Secure; HttpOnly; SameSite=None; Partitioned").equals("id=1; Path=/; HttpOnly"),"cookie without Secure/SameSite");
		check(WebGateway68k.uriPath("/a b|c/%41%zz").equals("/a%20b%7Cc/%41%25zz"),"path escaped: "+WebGateway68k.uriPath("/a b|c/%41%zz"));
		check(WebGateway68k.uriPath("/\u0093ú").equals("/%93%FA"),"Shift-JIS bytes in a path escaped");
		check(WebGateway68k.uriPath("*").equals("/"),"asterisk target");
		check(WebGateway68k.backToPlain("http://a.test/x?y","a.test","/x?y")&&WebGateway68k.backToPlain("http://a.test:80/","a.test","/")
			&&!WebGateway68k.backToPlain("http://a.test/other","a.test","/x")&&!WebGateway68k.backToPlain("https://a.test/x","a.test","/x"),"back to plain HTTP");
		check(WebGateway68k.headerName("content-type").equals("Content-Type")&&WebGateway68k.headerName("www-authenticate").equals("WWW-Authenticate"),"header names");
		check(new String(WebGateway68k.simplify(("<p>a<SCRIPT type=x>if(a<b)</script>b<style>p{}</style><noscript><b>n</b></noscript>"
			+"<svg><svg/><svg>z</svg></svg><template><template></template>t</template><link rel=\"stylesheet\" href=s.css><link rel=icon href=i>"
			+"<!-- <script>kept</script> --><scripts>c</p>").getBytes(StandardCharsets.ISO_8859_1)),StandardCharsets.ISO_8859_1)
			.equals("<p>ab<b>n</b><link rel=icon href=i><!-- <script>kept</script> --><scripts>c</p>"),"pages simplified");
		check(new String(WebGateway68k.simplify("<p>x<script>never closed".getBytes(StandardCharsets.ISO_8859_1)),StandardCharsets.ISO_8859_1).equals("<p>x"),"an unclosed script ends the page");
		check("UTF-8".equals(WebGateway68k.pageCharset("text/html; charset=utf-8",new byte[0]))&&"Shift_JIS".equals(WebGateway68k.pageCharset("text/html","<meta http-equiv=\"Content-Type\" content=\"text/html; charset=shift_jis\">".getBytes(StandardCharsets.ISO_8859_1)))
			&&"UTF-8".equals(WebGateway68k.pageCharset("text/html","café".getBytes(StandardCharsets.UTF_8)))&&WebGateway68k.pageCharset("text/html","plain".getBytes(StandardCharsets.ISO_8859_1))==null,"page charsets");
		check(WebGateway68k.withCharset("text/html; charset=UTF-8; q=1","Shift_JIS").equals("text/html; charset=Shift_JIS; q=1")&&WebGateway68k.withCharset("application/xhtml+xml",null).equals("text/html"),"Content-Type rewritten");
		check("Shift_JIS".equals(WebGateway68k.webCharset(StackTextEncoding.JAPANESE))&&"ISO-8859-1".equals(WebGateway68k.webCharset(StackTextEncoding.ROMAN))&&WebGateway68k.webCharset(null)==null,"system charsets");
		check(new String(WebGateway68k.encode("‘a’ — … ​€ あ",StandardCharsets.ISO_8859_1),StandardCharsets.ISO_8859_1).equals("'a' -- ... EUR ?"),"nearest ASCII");
		String[][] agents={{"MacWeb/2.0  libwww/2.17","n"},{"NCSA Mosaic for the Macintosh/2.0","n"},{"Mozilla/3.01 (Macintosh; I; PPC)","n"},{"Mozilla/4.03 (Macintosh; I; PPC)","n"},
			{"Mozilla/4.04 (Macintosh; I; PPC)","o"},{"Mozilla/4.7 [ja] (Macintosh; I; PPC)","o"},{"Mozilla/4.0 (compatible; MSIE 4.01; Mac_PowerPC)","n"},
			{"Mozilla/4.0 (compatible; MSIE 5.14; Mac_PowerPC)","y"},{"iCab/2.99 (Macintosh; I; 68K)","y"},{"Mozilla/5.0 (Macintosh; U; PPC Mac OS X; en)","y"}};
		for(String[] a:agents){WebGateway68k.Request q=new WebGateway68k.Request();q.headers.add(new String[]{"User-Agent",a[0]});check(WebGateway68k.pngSupport(q)==(a[1].equals("y")?WebGateway68k.PNG_ALL:a[1].equals("o")?WebGateway68k.PNG_OPAQUE:WebGateway68k.PNG_NONE),"PNG in pages for "+a[0]);}
		check(WebGateway68k.rewritable("text/html; charset=Shift_JIS")&&WebGateway68k.rewritable("application/x-javascript")&&!WebGateway68k.rewritable("image/gif")
			&&!WebGateway68k.rewritable(""),"what is rewritten");
	}

	/** Pages from the HTTPS server as an old browser asks for them. */
	static void pages(int port) throws Exception {
		String r=exchange(port,"secure.test","GET /page HTTP/1.0\r\nHost: secure.test\r\nUser-Agent: Mozilla/4.7 [ja] (Macintosh; I; PPC)\r\n"
			+"Accept-Encoding: gzip\r\nReferer: http://secure.test/start\r\nCookie: a=b\r\nConnection: Keep-Alive\r\n\r\n");
		check(r.startsWith("HTTP/1.0 200 OK\r\n"),"status line for an HTTP/1.0 browser: "+head(r));
		String b=body(r);
		check(b.contains("href=\"http://secure.test/next\"")&&b.contains("\"http:\\/\\/secure.test\\/x\"")&&b.contains("\"HTTP://img.test/a.gif\""),"links in the page made http://: "+b);
		check(!b.contains("<script")&&!b.contains("document.write")&&!b.contains("color:red")&&b.contains("<i>no scripts</i>")&&!b.contains("noscript"),"scripts and styles left out, noscript shown: "+b);
		check(b.contains("cafÃ©")&&b.contains("https:no-slashes"),"other text untouched");
		check(header(r,"Strict-Transport-Security")==null&&header(r,"Content-Security-Policy")==null,"no HSTS or CSP: "+head(r));
		check(head(r).contains("Set-Cookie: id=1; Path=/; HttpOnly\r\n")&&head(r).contains("Set-Cookie: lang=ja; Path=/\r\n"),"cookies kept, without Secure: "+head(r));
		check(String.valueOf(b.length()).equals(header(r,"Content-Length")),"Content-Length of the rewritten page");
		check("close".equals(header(r,"Connection")),"Connection: close");
		check("identity".equals(seen.get("accept-encoding")),"no content coding asked for: "+seen.get("accept-encoding"));
		check("Mozilla/4.7 [ja] (Macintosh; I; PPC)".equals(seen.get("user-agent")),"the browser's User-Agent sent on");
		check("https://secure.test/start".equals(seen.get("referer")),"Referer in https: "+seen.get("referer"));
		check("a=b".equals(seen.get("cookie")),"cookies sent on");
		check(seen.get("connection")==null||!seen.get("connection").contains("Keep-Alive"),"hop-by-hop headers not sent on");

		// charsets: a UTF-8 page for a browser on a Japanese system that does not read UTF-8 (MacWeb sends no Accept-Charset)
		r=exchange(port,"secure.test","GET /utf8 HTTP/1.0\r\nHost: secure.test\r\nUser-Agent: MacWeb/2.0\r\n\r\n",StackTextEncoding.JAPANESE);
		check("text/html; charset=Shift_JIS".equals(header(r,"Content-Type")),"Content-Type in Shift_JIS: "+header(r,"Content-Type"));
		String sjis=new String(body(r).getBytes(StandardCharsets.ISO_8859_1),"Shift_JIS");
		check(sjis.equals("<html><head><meta charset=\"Shift_JIS\"></head><body>日本語 “q” caf? ?</body></html>"),"page in Shift_JIS, meta changed, svg left out: "+sjis);
		r=exchange(port,"secure.test","GET /utf8 HTTP/1.0\r\nHost: secure.test\r\nUser-Agent: MacWeb/2.0\r\n\r\n",StackTextEncoding.ROMAN);
		check("text/html; charset=ISO-8859-1".equals(header(r,"Content-Type"))&&body(r).contains("??? \"q\" café ?</body>"),"on a Western system: ISO-8859-1, quotes made ASCII: "+body(r));
		r=exchange(port,"secure.test","GET /utf8 HTTP/1.0\r\nHost: secure.test\r\nAccept-Charset: iso-8859-1,*,utf-8\r\n\r\n",StackTextEncoding.JAPANESE);
		check("text/html".equals(header(r,"Content-Type"))&&new String(body(r).getBytes(StandardCharsets.ISO_8859_1),StandardCharsets.UTF_8).contains("日本語 “q” café 🍣</body>"),"a browser that reads UTF-8 gets it");
		r=exchange(port,"secure.test","GET /xhtml HTTP/1.0\r\nHost: secure.test\r\nUser-Agent: Mozilla/4.0 (compatible; MSIE 5.14; Mac_PowerPC)\r\n\r\n",StackTextEncoding.JAPANESE);
		check("text/html; charset=utf-8".equals(header(r,"Content-Type")),"XHTML as text/html, Internet Explorer 5 reads UTF-8: "+header(r,"Content-Type"));
		r=exchange(port,null,"GET /moved HTTP/1.1\r\nHost: secure.test:80\r\n\r\n");
		check(r.startsWith("HTTP/1.1 301 Moved Permanently\r\n")&&"http://secure.test/new".equals(header(r,"Location")),"redirect to http: "+head(r));
		check(body(r).contains("http://secure.test/new"),"redirect page's link");
		r=exchange(port,"secure.test","GET /moved308 HTTP/1.0\r\n\r\n");
		check(r.startsWith("HTTP/1.0 301 ")&&"http://secure.test/new308".equals(header(r,"Location")),"308 becomes 301, without a Host header (the looked-up name): "+head(r));
		r=exchange(port,"secure.test","GET http://secure.test/gzip HTTP/1.0\r\n\r\n");
		check(body(r).equals("a{background:url(http://secure.test/b.png)}")&&header(r,"Content-Encoding")==null,"gzip decoded and rewritten (absolute target): "+r);
		r=exchange(port,"secure.test","GET /image HTTP/1.0\r\nHost: secure.test\r\n\r\n");
		check(body(r).equals(new String(GIF,StandardCharsets.ISO_8859_1))&&String.valueOf(GIF.length).equals(header(r,"Content-Length")),"pictures untouched");
		// PNG pictures for browsers that show none in pages: GIF
		r=exchange(port,"secure.test","GET /logo.png HTTP/1.0\r\nHost: secure.test\r\nUser-Agent: MacWeb/2.0  libwww/2.17\r\nAccept: image/png\r\n\r\n");
		check("image/gif".equals(header(r,"Content-Type"))&&String.valueOf(body(r).length()).equals(header(r,"Content-Length")),"PNG as GIF for MacWeb: "+head(r));
		java.awt.image.BufferedImage gif=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(body(r).getBytes(StandardCharsets.ISO_8859_1)));
		check(gif!=null&&gif.getWidth()==8&&(gif.getRGB(7,0)>>>24)==0&&(gif.getRGB(0,0)&0xffffff)==0xff0000&&(gif.getRGB(7,7)&0xffffff)==0x00ff00,"the GIF: colours and transparent pixels");
		int blended=gif.getRGB(0,7);
		check((blended>>>24)==255&&(blended>>16&255)>100&&(blended&255)>200,"half-transparent blended onto white: "+Integer.toHexString(blended));
		r=exchange(port,"secure.test","GET /logo.png HTTP/1.0\r\nHost: secure.test\r\nUser-Agent: Mozilla/4.7 [ja] (Macintosh; I; PPC)\r\n\r\n");
		check("image/gif".equals(header(r,"Content-Type")),"Netscape 4.7: a PNG with transparency as GIF: "+head(r));
		r=exchange(port,"secure.test","GET /photo.png HTTP/1.0\r\nHost: secure.test\r\nUser-Agent: Mozilla/4.7 [ja] (Macintosh; I; PPC)\r\n\r\n");
		check("image/png".equals(header(r,"Content-Type"))&&body(r).equals(new String(PHOTO,StandardCharsets.ISO_8859_1)),"Netscape 4.7 gets an opaque PNG as it is");
		r=exchange(port,"secure.test","GET /logo.png HTTP/1.0\r\nHost: secure.test\r\nUser-Agent: Mozilla/4.0 (compatible; MSIE 5.14; Mac_PowerPC)\r\n\r\n");
		check("image/png".equals(header(r,"Content-Type"))&&body(r).equals(new String(LOGO,StandardCharsets.ISO_8859_1)),"Internet Explorer 5 gets the PNG with transparency");
		r=exchange(port,"secure.test","POST /echo HTTP/1.0\r\nHost: secure.test\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: 7\r\nOrigin: http://secure.test\r\n\r\nq=1&r=2");
		check(body(r).equals("got POST q=1&r=2")&&"https://secure.test".equals(seen.get("origin")),"POST body sent on: "+body(r));
		r=exchange(port,"secure.test","POST /echo HTTP/1.1\r\nHost: secure.test\r\nTransfer-Encoding: chunked\r\nExpect: 100-continue\r\n\r\n3\r\nabc\r\n2;x=y\r\nde\r\n0\r\n\r\n");
		check(r.startsWith("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK")&&r.endsWith("got POST abcde"),"chunked body after 100 Continue: "+r);
		r=exchange(port,"secure.test","HEAD /page HTTP/1.0\r\nHost: secure.test\r\n\r\n");
		check(r.startsWith("HTTP/1.0 200 OK")&&body(r).isEmpty()&&"HEAD".equals(seen.get("method")),"HEAD: no body");
		r=exchange(port,"secure.test","GET /same HTTP/1.0\r\nHost: secure.test\r\nIf-None-Match: \"v1\"\r\n\r\n");
		check(r.startsWith("HTTP/1.0 304 Not Modified")&&body(r).isEmpty()&&"\"v1\"".equals(seen.get("if-none-match")),"304");
		r=exchange(port,"secure.test","GET /a%20b/%93%FA?q=x y HTTP/1.0\r\nHost: secure.test\r\n\r\n");
		check(r.startsWith("HTTP/1.0 404")&&"/a%20b/%93%FA?q=x%20y".equals(seen.get("path")),"path as sent, escaped where it must be: "+seen.get("path"));
	}

	/** Hosts reached in plain HTTP, and the error page. */
	static void plainHosts(int port,int closedPort) throws Exception {
		String r=exchange(port,"nohttps.test","GET /x HTTP/1.0\r\nHost: nohttps.test\r\n\r\n");
		check(body(r).equals("plain /x https://keep"),"no HTTPS: the host's port 80, passed through unchanged: "+r);
		r=exchange(port,"down.test","GET /down HTTP/1.0\r\nHost: down.test\r\n\r\n");
		check(body(r).equals("plain /down https://keep"),"HTTPS that sends the browser back to plain HTTP: port 80 it is: "+r);
		seen.clear();
		r=exchange(port,"down.test","GET /other HTTP/1.0\r\nHost: down.test\r\n\r\n");
		check(body(r).equals("plain /other https://keep")&&seen.isEmpty(),"that host stays plain");
		r=exchange(closedPort,"dead.test","GET / HTTP/1.0\r\nHost: dead.test\r\n\r\n");
		check(r.startsWith("HTTP/1.0 502 Bad Gateway")&&body(r).contains("dead.test"),"neither HTTPS nor HTTP: Bad Gateway: "+r);
	}
}
