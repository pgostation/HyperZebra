import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import javax.imageio.ImageIO;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;

/**
 * The web gateway for the VM's old browsers. Netscape 4, Internet Explorer 5, iCab, MacWeb and the like speak plain HTTP and at
 * best SSL 3 or TLS 1.0, which today's sites refuse; most of them also send plain HTTP on to HTTPS. A TCP connection a VM program
 * opens to port 80 of a host on the internet ({@link MacTCP68k}, {@link OpenTransport}) is connected to this gateway instead. It
 * reads the program's HTTP request, fetches the page from the same host over HTTPS with the host's own TLS, and answers in plain
 * HTTP/1.x:
 * <ul>
 * <li>https:// in pages (HTML, CSS, scripts, XML) and in Location, Refresh and Link headers becomes http://, so the next request
 *  comes back here too;</li>
 * <li>pages are made for browsers older than scripts and style sheets ({@link #simplify}): script, style, template and svg
 *  elements and style sheet links are left out (today's scripts and CSS only break Netscape 4 and its kind, and older browsers
 *  show them as text), noscript's content is shown; XHTML is sent as text/html;</li>
 * <li>PNG pictures become GIF for a browser that shows none in pages (MacWeb, Mosaic, Netscape before 4.04, Internet Explorer
 *  before 5: {@link #pngSupport}; their Accept lists image/png as a type to save), and the ones with transparency for Netscape 4,
 *  which shows a PNG's alpha channel as the colours under it;</li>
 * <li>a UTF-8 page goes to a browser that does not say it reads UTF-8 in a charset it reads ({@link #targetCharset}): the first
 *  its Accept-Charset names, else its own language's (Shift_JIS for a Japanese browser, ISO-8859-1 for an English one, whatever
 *  the System), its meta charset changed to match;</li>
 * <li>what an old browser must not see or would get wrong is left out: HSTS, CSP, Alt-Svc, hop-by-hop headers, a gzip or deflate
 *  coding (decoded here; the request asks for none); Set-Cookie loses Secure, SameSite and Partitioned (the browser would keep
 *  such a cookie to itself over plain HTTP); 307 and 308 become 302 and 301;</li>
 * <li>a host without usable HTTPS (refused, no answer, a certificate that does not check out) or one whose HTTPS page sends the
 *  browser back to the same plain-HTTP address is reached as before: the request's bytes go to the address the program asked for
 *  and everything after that passes through unchanged. So does a connection that does not start with an HTTP request.</li>
 * </ul>
 * Local addresses (loopback, private and link-local networks) are never redirected, nor is any other port. The gateway listens on
 * the loopback interface and serves only the connections the VM registered ({@link #connected}): anything else that finds its port
 * is closed at once. -Dhz68k.webgateway=off turns it off, =links keeps pages as they are but for their links and charset;
 * -Dhz68k.tracegateway=true logs each request.
 */
final class WebGateway68k {
	private WebGateway68k(){}

	private static final String MODE=System.getProperty("hz68k.webgateway","on").trim().toLowerCase(Locale.ROOT);
	static final boolean ENABLED=!MODE.equals("off");
	/** Whether pages lose their scripts and style sheets ({@link #simplify}); -Dhz68k.webgateway=links keeps them. */
	static volatile boolean simplifyPages=!MODE.equals("links");
	static final boolean TRACE=Boolean.getBoolean("hz68k.tracegateway");
	private static final int HEADER_LIMIT=64*1024;
	/** Text up to this size is rewritten whole and sent with its length; the rest of a larger one passes through as it is. */
	private static final int REWRITE_LIMIT=32*1024*1024;
	private static final Pattern REQUEST_LINE=Pattern.compile("[A-Z]+ \\S.* HTTP/1\\.[0-9]");

	/** Tests: these addresses are redirected too (test servers listen on the loopback interface, never on port 80). */
	static volatile Predicate<InetSocketAddress> interceptForTest;
	/** Tests: where a host's HTTPS is ("https://localhost:port"), or null for https://host. */
	static volatile Function<String,String> upstreamForTest;
	/** Tests: the TLS context the gateway's client uses (one that trusts the test server's certificate). */
	static volatile SSLContext sslForTest;

	/** Where a redirected connection was meant to go. */
	private static final class Destination {
		final String name;final InetAddress address;final int port;final StackTextEncoding language;
		Destination(String name,InetAddress address,int port,StackTextEncoding language){this.name=name;this.address=address;this.port=port;this.language=language;}
	}
	/** Connections the VM opened to the gateway, by their local port (the gateway sees it as the remote one). */
	private static final Map<Integer,Destination> registered=new ConcurrentHashMap<Integer,Destination>();
	/** Host names by address, from the VM's name lookups: the name a request without a Host header is for. */
	private static final Map<String,String> names=Collections.synchronizedMap(new LinkedHashMap<String,String>(64,0.75f,true){
		private static final long serialVersionUID=1L;
		@Override protected boolean removeEldestEntry(Map.Entry<String,String> eldest){return size()>1024;}
	});
	/** Hosts reached in plain HTTP: no usable HTTPS, or their HTTPS pages send the browser back to plain HTTP. */
	private static final Set<String> plainHosts=ConcurrentHashMap.newKeySet();
	private static ServerSocket server;
	private static HttpClient client;

	// ------------------------------------------------------------------ what the VM's TCP calls

	/** The address a VM program's connection to target:port goes to instead (the gateway's), or null to connect as asked. */
	static InetSocketAddress redirect(InetAddress target,int port){
		if(!ENABLED||target==null)return null;
		Predicate<InetSocketAddress> test=interceptForTest;
		if(test==null||!test.test(new InetSocketAddress(target,port))){
			if(port!=80||MacTCP68k.mappedPort(port)!=port||local(target))return null;
		}
		try{return new InetSocketAddress(InetAddress.getLoopbackAddress(),server().getLocalPort());}
		catch(IOException e){if(TRACE)System.err.println("[gateway] cannot listen: "+e);return null;}
	}
	/** After a redirected connection is made: what it was for, and the language of the program that made it (the browser's; null:
	 *  pages keep their charset). The VM program still sees target:port as the other end. */
	static void connected(Socket s,String name,InetAddress target,int port,StackTextEncoding language){
		registered.put(s.getLocalPort(),new Destination(name!=null&&!name.isEmpty()?name:names.get(target.getHostAddress()),target,port,language));
	}
	static void connected(Socket s,String name,InetAddress target,int port){connected(s,name,target,port,null);}
	/** A name the VM looked up (MacTCP's DNR, Open Transport's InternetServices) and its addresses. */
	static void hostResolved(String name,String[] addresses){
		if(name==null||addresses==null)return;
		for(String a:addresses)if(a!=null)names.put(a,name);
	}
	/** Addresses that stay direct: this machine and the networks around it (servers there speak what they speak). */
	static boolean local(InetAddress a){
		if(a.isLoopbackAddress()||a.isSiteLocalAddress()||a.isLinkLocalAddress()||a.isAnyLocalAddress()||a.isMulticastAddress())return true;
		byte[] b=a.getAddress();
		if(b.length!=4)return (b[0]&0xfe)==0xfc; // IPv6 unique local
		int first=b[0]&255;
		return first==0||first>=240||first==100&&(b[1]&0xc0)==64; // "this network", reserved, carrier-grade NAT
	}

	/** Tests: forget the client and what was learnt about hosts. */
	static synchronized void resetForTest(){client=null;plainHosts.clear();registered.clear();}

	// ------------------------------------------------------------------ the gateway

	private static synchronized ServerSocket server() throws IOException {
		if(server!=null&&!server.isClosed())return server;
		final ServerSocket ss=new ServerSocket(0,50,InetAddress.getLoopbackAddress());
		server=ss;
		Thread t=new Thread(()->{
			while(!ss.isClosed()){
				try{final Socket c=ss.accept();Thread w=new Thread(()->serve(c),"Web gateway");w.setDaemon(true);w.start();}
				catch(IOException e){if(ss.isClosed())return;}
			}
		},"Web gateway listener");
		t.setDaemon(true);t.start();
		if(TRACE)System.err.println("[gateway] listening on port "+ss.getLocalPort());
		return ss;
	}

	private static void serve(Socket c){
		try(Socket client=c){
			Destination d=null;
			for(int i=0;i<500&&(d=registered.remove(client.getPort()))==null;i++)Thread.sleep(10); // connected() follows connect() at once
			if(d==null)return; // not one of the VM's connections
			ByteArrayOutputStream raw=new ByteArrayOutputStream();
			InputStream in=new Recording(client.getInputStream(),raw);
			OutputStream out=client.getOutputStream();
			Request r;
			client.setSoTimeout(15000); // a protocol where the server speaks first: after a quiet while, the bytes pass through
			try{r=Request.read(in,out);}catch(SocketTimeoutException e){r=null;}
			client.setSoTimeout(0);
			((Recording)in).stop();
			if(r==null){tunnel(raw.toByteArray(),client,client.getInputStream(),out,d,null);return;}
			handle(r,raw.toByteArray(),client,out,d);
		}catch(IOException e){if(TRACE)System.err.println("[gateway] "+e);}
		catch(InterruptedException e){Thread.currentThread().interrupt();}
	}

	private static void handle(Request r,byte[] raw,Socket client,OutputStream out,Destination d) throws IOException,InterruptedException {
		String host=r.host(d),path=r.path();
		if(host==null||plainHosts.contains(host)){
			if(TRACE)System.err.println("[gateway] "+r.method+" "+host+path+" in plain HTTP");
			tunnel(raw,client,client.getInputStream(),out,d,host==null?"":host);return;
		}
		HttpResponse<InputStream> response;
		try{response=fetch(r,host,path);}
		catch(HttpTimeoutException e){
			if(!(e instanceof HttpConnectTimeoutException)){error(out,r,504,"Gateway Timeout","https://"+host+" did not answer in time.");return;}
			plainHosts.add(host);tunnel(raw,client,client.getInputStream(),out,d,host);return;
		}catch(IOException|IllegalArgumentException e){
			if(TRACE)System.err.println("[gateway] https://"+host+path+" failed ("+e+"): plain HTTP");
			if(noHttps(e))plainHosts.add(host);
			tunnel(raw,client,client.getInputStream(),out,d,host);return;
		}
		if(response.statusCode()/100==3){
			String location=response.headers().firstValue("location").orElse(null);
			if(location!=null&&backToPlain(location,host,path)){ // the site's HTTPS sends the browser to the plain address: that one it is
				try{response.body().close();}catch(IOException ignored){}
				plainHosts.add(host);
				if(TRACE)System.err.println("[gateway] https://"+host+path+" sends back to plain HTTP");
				tunnel(raw,client,client.getInputStream(),out,d,host);return;
			}
		}
		answer(r,response,out,host,path,d.language);
	}

	/** The request to the host's HTTPS: the browser's headers but the hop-by-hop ones, no content coding, Referer and Origin in https. */
	private static HttpResponse<InputStream> fetch(Request r,String host,String path) throws IOException,InterruptedException {
		Function<String,String> test=upstreamForTest;String base=test!=null?test.apply(host):null;
		URI uri=URI.create((base!=null?base:"https://"+host)+uriPath(path));
		HttpRequest.Builder b=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60));
		for(String[] h:r.headers){
			String n=h[0].toLowerCase(Locale.ROOT);
			if(DROP_REQUEST.contains(n))continue;
			String v=n.equals("referer")||n.equals("origin")?httpsAgain(h[1]):h[1];
			try{b.header(h[0],v);}catch(IllegalArgumentException ignored){} // a header the client does not let a caller set
		}
		b.header("Accept-Encoding","identity");
		boolean body=r.body.length>0||r.header("Content-Length")!=null||r.header("Transfer-Encoding")!=null;
		b.method(r.method,body?HttpRequest.BodyPublishers.ofByteArray(r.body):HttpRequest.BodyPublishers.noBody());
		if(TRACE)System.err.println("[gateway] "+r.method+" "+uri+" for "+r.header("User-Agent")+(r.header("Accept-Charset")!=null?", charsets "+r.header("Accept-Charset"):"")+(r.headers("Accept")!=null?", accepts "+r.headers("Accept"):""));
		return client().send(b.build(),HttpResponse.BodyHandlers.ofInputStream());
	}

	private static void answer(Request r,HttpResponse<InputStream> response,OutputStream out,String host,String path,StackTextEncoding language) throws IOException {
		int code=response.statusCode();
		if(code==307)code=302;else if(code==308)code=301; // an HTTP/1.0 browser knows 301 and 302
		boolean noBody=r.method.equals("HEAD")||code/100==1||code==204||code==304;
		String type=response.headers().firstValue("content-type").orElse("");
		String coding=response.headers().firstValue("content-encoding").orElse("").trim().toLowerCase(Locale.ROOT);
		InputStream body=response.body();
		try{
			boolean decoded=false;
			if(!noBody&&(coding.equals("gzip")||coding.equals("x-gzip"))){body=new GZIPInputStream(body);decoded=true;}
			else if(!noBody&&coding.equals("deflate")){body=new InflaterInputStream(body);decoded=true;}
			boolean identity=coding.isEmpty()||coding.equals("identity")||decoded;
			byte[] text=null;boolean more=false;String newType=null;
			if(!noBody&&identity&&code!=206&&rewritable(type)){
				ByteArrayOutputStream o=new ByteArrayOutputStream();
				byte[] chunk=new byte[16384];int n;
				while(o.size()<REWRITE_LIMIT&&(n=body.read(chunk))>=0)o.write(chunk,0,n);
				more=o.size()>=REWRITE_LIMIT;
				text=o.toByteArray();
				boolean html=isHtml(type);
				if(html&&simplifyPages&&!more)text=simplify(text);
				text=rewriteLinks(text);
				if(html&&!more){
					String from=pageCharset(type,text),to=readsUtf8(r)?null:targetCharset(r,language);
					if(from!=null&&to!=null&&from.equalsIgnoreCase("UTF-8")){text=transcode(text,from,to);newType=withCharset(type,to);}
					else if(isXhtml(type))newType=withCharset(type,null);
				}
			}
			int png=pngSupport(r);
			if(!noBody&&text==null&&identity&&code==200&&png!=PNG_ALL&&type.toLowerCase(Locale.ROOT).trim().startsWith("image/png")){
				byte[] picture=body.readNBytes(PICTURE_LIMIT+1);
				byte[] gif=picture.length<=PICTURE_LIMIT?gif(picture,png==PNG_OPAQUE):null;
				text=gif!=null?gif:picture;more=picture.length>PICTURE_LIMIT;
				if(gif!=null)newType="image/gif";
			}
			StringBuilder h=new StringBuilder();
			h.append(r.http11()?"HTTP/1.1 ":"HTTP/1.0 ").append(code).append(' ').append(reason(code)).append("\r\n");
			for(Map.Entry<String,List<String>> e:response.headers().map().entrySet()){
				String n=e.getKey().toLowerCase(Locale.ROOT);
				if(n.startsWith(":")||DROP_RESPONSE.contains(n))continue;
				if(n.equals("content-encoding")&&decoded)continue;
				if(n.equals("content-length")&&(text!=null||decoded))continue;
				for(String v:e.getValue()){
					if(n.equals("location")||n.equals("content-location")||n.equals("refresh")||n.equals("link"))v=plainLinks(v);
					else if(n.equals("set-cookie"))v=plainCookie(v);
					else if(n.equals("content-type")&&newType!=null)v=newType;
					h.append(headerName(n)).append(": ").append(v).append("\r\n");
				}
			}
			if(text!=null&&!more)h.append("Content-Length: ").append(text.length).append("\r\n");
			h.append("Connection: close\r\n\r\n");
			out.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
			if(!noBody){if(text!=null)out.write(text);if(text==null||more)pump(body,out);}
			out.flush();
			if(TRACE)System.err.println("[gateway] "+code+" "+type+(newType!=null?" as "+newType:text!=null?" rewritten":"")+" for http://"+host+path);
		}finally{try{body.close();}catch(IOException ignored){}}
	}

	/** The bytes go where the program asked, and back: a plain-HTTP host, or something that is not HTTP. */
	private static void tunnel(byte[] prefix,Socket client,InputStream in,OutputStream out,Destination d,String host) throws IOException,InterruptedException {
		Socket up=new Socket();
		try{up.connect(new InetSocketAddress(d.address,d.port),30000);}
		catch(IOException e){
			up.close();
			if(host!=null&&!host.isEmpty())error(out,null,502,"Bad Gateway","Neither https://"+host+" nor http://"+host+" could be reached ("+e.getMessage()+").");
			return;
		}
		try(Socket u=up){
			OutputStream uo=u.getOutputStream();uo.write(prefix);uo.flush();
			final InputStream ui=u.getInputStream();
			Thread back=new Thread(()->{
				try{pump(ui,out);}catch(IOException ignored){}
				try{client.shutdownOutput();}catch(IOException ignored){}
			},"Web gateway pass-through");
			back.setDaemon(true);back.start();
			try{pump(in,uo);}catch(IOException ignored){}
			try{u.shutdownOutput();}catch(IOException ignored){}
			back.join();
		}
	}

	private static void error(OutputStream out,Request r,int code,String reason,String message) throws IOException {
		String page="<html><head><title>"+code+" "+reason+"</title></head><body><h1>"+reason+"</h1><p>"+html(message)
			+"</p><p><small>HyperZebra web gateway</small></p></body></html>";
		byte[] body=page.getBytes(StandardCharsets.ISO_8859_1);
		String head="HTTP/1.0 "+code+" "+reason+"\r\nContent-Type: text/html; charset=iso-8859-1\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n";
		out.write(head.getBytes(StandardCharsets.ISO_8859_1));
		if(r==null||!r.method.equals("HEAD"))out.write(body);
		out.flush();
	}

	private static synchronized HttpClient client(){
		if(client==null){
			HttpClient.Builder b=HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(15));
			SSLContext ssl=sslForTest;if(ssl!=null)b.sslContext(ssl);
			client=b.build();
		}
		return client;
	}

	// ------------------------------------------------------------------ the rules

	private static final Set<String> DROP_REQUEST=Set.of("host","connection","keep-alive","proxy-connection","proxy-authorization","te",
		"trailer","transfer-encoding","upgrade","content-length","expect","accept-encoding","upgrade-insecure-requests","date","via","warning","http2-settings");
	private static final Set<String> DROP_RESPONSE=Set.of("connection","keep-alive","proxy-connection","transfer-encoding","te","trailer",
		"upgrade","strict-transport-security","content-security-policy","content-security-policy-report-only","alt-svc","expect-ct",
		"public-key-pins","public-key-pins-report-only","nel","report-to");

	/** Pages whose https:// links are made http://: HTML, CSS, scripts, XML. Pictures and other data pass as they are. */
	static boolean rewritable(String contentType){
		String t=contentType.toLowerCase(Locale.ROOT);int semi=t.indexOf(';');if(semi>=0)t=t.substring(0,semi);t=t.trim();
		return t.equals("text/html")||t.equals("text/css")||t.equals("text/javascript")||t.equals("text/xml")||t.equals("text/x-component")
			||t.equals("application/javascript")||t.equals("application/x-javascript")||t.equals("application/ecmascript")
			||t.equals("application/xml")||t.equals("application/xhtml+xml")||t.equals("application/rss+xml")||t.equals("application/atom+xml");
	}
	static boolean isHtml(String contentType){String t=contentType.toLowerCase(Locale.ROOT).trim();return t.startsWith("text/html")||isXhtml(t);}
	static boolean isXhtml(String contentType){return contentType.toLowerCase(Locale.ROOT).trim().startsWith("application/xhtml+xml");}

	/**
	 * A page for browsers older than today's scripts and style sheets: script, style, template and svg elements are left out (a
	 * browser that predates them shows their text, Netscape 4 chokes on what they hold), so are style sheet links; noscript's tags
	 * go and their content stays (nothing runs). Comments are kept as they are. Tags are ASCII and '<' is never the second byte of
	 * a character in the encodings pages come in (UTF-8, Shift_JIS, EUC, Latin), so this works on the bytes.
	 */
	static byte[] simplify(byte[] b){
		ByteArrayOutputStream o=null;int last=0,i=0;
		while(i<b.length){
			if(b[i]!='<'){i++;continue;}
			if(starts(b,i,"<!--")){int end=find(b,i+4,"-->");i=end<0?b.length:end+3;continue;}
			int cut=-1;
			for(String e:DROPPED_ELEMENTS)if(tag(b,i,e)){cut=closeOf(b,i,e);break;}
			if(cut<0&&(tag(b,i,"noscript")||tag(b,i,"/noscript"))){int gt=indexOf(b,'>',i);cut=gt<0?b.length:gt+1;}
			if(cut<0&&tag(b,i,"link")){
				int gt=indexOf(b,'>',i);if(gt<0)break;
				if(STYLE_SHEET_LINK.matcher(new String(b,i,gt-i,StandardCharsets.ISO_8859_1)).find())cut=gt+1;
			}
			if(cut<0){i++;continue;}
			if(o==null)o=new ByteArrayOutputStream(b.length);
			o.write(b,last,i-last);last=i=cut;
		}
		if(o==null)return b;
		o.write(b,last,b.length-last);
		return o.toByteArray();
	}
	private static final String[] DROPPED_ELEMENTS={"script","style","template","svg"};
	private static final Pattern STYLE_SHEET_LINK=Pattern.compile("(?i)\\brel\\s*=\\s*[\"']?[^\"'>]*\\bstylesheet\\b");
	/** Whether a tag named {@code name} ("/name" for an end tag) starts at i: '<', the name in any case, then a space, '/' or '>'. */
	static boolean tag(byte[] b,int i,String name){
		int n=name.length();if(i+1+n>=b.length)return false;
		for(int k=0;k<n;k++)if(Character.toLowerCase((char)(b[i+1+k]&255))!=name.charAt(k))return false;
		int c=b[i+1+n]&255;return c==' '||c=='\t'||c=='\n'||c=='\r'||c=='\f'||c=='>'||c=='/';
	}
	/** Where the element that starts at i ends: after its end tag (nested ones of the same name counted; script and style hold
	 *  raw text, so only their end tag counts), after the tag itself if it closes itself, the end of the page if never. */
	static int closeOf(byte[] b,int i,String name){
		int gt=indexOf(b,'>',i);if(gt<0)return b.length;
		if(b[gt-1]=='/')return gt+1;
		boolean raw=name.equals("script")||name.equals("style");
		int depth=1;
		for(int j=gt+1;j<b.length;j++){
			if(b[j]!='<')continue;
			if(tag(b,j,"/"+name)){if(--depth==0){int e=indexOf(b,'>',j);return e<0?b.length:e+1;}}
			else if(!raw&&tag(b,j,name)){int e=indexOf(b,'>',j);if(e>0&&b[e-1]!='/')depth++;}
		}
		return b.length;
	}
	private static boolean starts(byte[] b,int i,String s){if(i+s.length()>b.length)return false;for(int k=0;k<s.length();k++)if(b[i+k]!=s.charAt(k))return false;return true;}
	private static int find(byte[] b,int from,String s){for(int i=from;i+s.length()<=b.length;i++)if(starts(b,i,s))return i;return -1;}
	private static int indexOf(byte[] b,int c,int from){for(int i=from;i<b.length;i++)if(b[i]==c)return i;return -1;}

	private static final int PICTURE_LIMIT=8*1024*1024;
	static final int PNG_NONE=0,PNG_OPAQUE=1,PNG_ALL=2;
	/** Which PNG pictures the browser shows in pages: all (Internet Explorer 5 on, iCab, Opera, the Mozilla/5 ones), opaque ones
	 *  (Netscape 4.04 to 4.8: it draws an alpha channel as the colours under it), or none (MacWeb, Mosaic, older Netscapes and
	 *  Internet Explorers, and any it does not know). */
	static int pngSupport(Request r){
		String agent=r.header("User-Agent");if(agent==null)return PNG_NONE;
		if(Pattern.compile("MSIE ([5-9]|1[0-9])").matcher(agent).find())return PNG_ALL;
		if(agent.contains("MSIE"))return PNG_NONE;
		if(agent.contains("iCab")||agent.contains("Opera")||agent.startsWith("Mozilla/5")||agent.contains("Gecko"))return PNG_ALL;
		Matcher m=Pattern.compile("^Mozilla/4\\.([0-9]+)").matcher(agent);
		return m.find()&&Integer.parseInt((m.group(1)+"0").substring(0,2))>=4?PNG_OPAQUE:PNG_NONE; // 4.04, 4.5, 4.7 (70); 4.03 is 3
	}
	/** A PNG picture as a GIF: transparent where the picture is less than half opaque, the rest blended onto white; its own colours
	 *  when there are no more than a GIF holds, else 6x7x6 levels with error diffusion. Null if it cannot be read or is huge, or
	 *  when onlyClear and the picture has no transparency. */
	static byte[] gif(byte[] png,boolean onlyClear){
		try{
			BufferedImage source=ImageIO.read(new ByteArrayInputStream(png));
			if(source==null||(long)source.getWidth()*source.getHeight()>16_000_000L)return null;
			if(onlyClear&&!source.getColorModel().hasAlpha())return null;
			int w=source.getWidth(),h=source.getHeight();
			int[] pixels=source.getRGB(0,0,w,h,null,0,w);
			boolean clear=false;
			for(int i=0;i<pixels.length;i++){
				int p=pixels[i],a=p>>>24;
				if(a<128){pixels[i]=-1;clear=true;continue;} // -1: transparent (an opaque colour never is: its top byte is 0)
				int r=(p>>16&255)*a/255+255-a,g=(p>>8&255)*a/255+255-a,b=(p&255)*a/255+255-a;
				pixels[i]=r<<16|g<<8|b;
			}
			int first=clear?1:0;
			byte[] reds=new byte[256],greens=new byte[256],blues=new byte[256],index=new byte[pixels.length];
			Map<Integer,Integer> colours=new HashMap<Integer,Integer>();
			for(int p:pixels){if(p!=-1&&!colours.containsKey(p)){if(first+colours.size()>=256){colours=null;break;}colours.put(p,first+colours.size());}}
			if(colours!=null){
				for(Map.Entry<Integer,Integer> e:colours.entrySet()){int c=e.getKey(),k=e.getValue();reds[k]=(byte)(c>>16);greens[k]=(byte)(c>>8);blues[k]=(byte)c;}
				for(int i=0;i<pixels.length;i++)index[i]=(byte)(pixels[i]==-1?0:colours.get(pixels[i]));
			}else{
				for(int r=0;r<6;r++)for(int g=0;g<7;g++)for(int b=0;b<6;b++){int k=first+(r*7+g)*6+b;reds[k]=(byte)(r*51);greens[k]=(byte)Math.round(g*42.5);blues[k]=(byte)(b*51);}
				float[][] error=new float[2][3*(w+2)];
				for(int y=0;y<h;y++){
					float[] here=error[y&1],next=error[(y+1)&1];java.util.Arrays.fill(next,0);
					for(int x=0;x<w;x++){
						int i=y*w+x,p=pixels[i];
						if(p==-1){index[i]=0;continue;}
						float r=clamp((p>>16&255)+here[3*(x+1)]),g=clamp((p>>8&255)+here[3*(x+1)+1]),b=clamp((p&255)+here[3*(x+1)+2]);
						int ri=Math.round(r/51f),gi=Math.round(g/42.5f),bi=Math.round(b/51f);
						index[i]=(byte)(first+(ri*7+gi)*6+bi);
						float[] e={r-ri*51f,g-gi*42.5f,b-bi*51f};
						for(int c=0;c<3;c++){
							here[3*(x+2)+c]+=e[c]*7/16;next[3*x+c]+=e[c]*3/16;next[3*(x+1)+c]+=e[c]*5/16;next[3*(x+2)+c]+=e[c]/16;
						}
					}
				}
			}
			java.awt.image.IndexColorModel model=clear?new java.awt.image.IndexColorModel(8,256,reds,greens,blues,0):new java.awt.image.IndexColorModel(8,256,reds,greens,blues);
			BufferedImage picture=new BufferedImage(w,h,BufferedImage.TYPE_BYTE_INDEXED,model);
			picture.getRaster().setDataElements(0,0,w,h,index);
			ByteArrayOutputStream out=new ByteArrayOutputStream();
			return ImageIO.write(picture,"gif",out)?out.toByteArray():null;
		}catch(IOException|RuntimeException e){return null;}
	}
	private static float clamp(float v){return v<0?0:v>255?255:v;}
	/** The charset for a browser that does not read UTF-8: the first one its Accept-Charset names that Java knows, else its language's. */
	static String targetCharset(Request r,StackTextEncoding language){
		String accept=r.header("Accept-Charset");
		if(accept!=null)for(String part:accept.split(",")){
			String name=part.split(";")[0].trim();
			if(name.isEmpty()||name.equals("*"))continue;
			try{return Charset.forName(name).name();}catch(RuntimeException e){}
		}
		return webCharset(language);
	}
	/** The charset web pages were written in for a browser in this language. */
	static String webCharset(StackTextEncoding language){
		if(language==null)return null;
		switch(language){
			case JAPANESE:return "Shift_JIS";
			case CENTRAL_EUROPE:case CROATIAN:case ROMANIAN:return "ISO-8859-2";
			case CYRILLIC:return "KOI8-R";
			case UKRAINIAN:return "KOI8-U";
			case GREEK:return "ISO-8859-7";
			case HEBREW:return "ISO-8859-8";
			case TURKISH:return "ISO-8859-9";
			case THAI:return "TIS-620";
			case ARABIC:return "windows-1256";
			case SIMPLIFIED_CHINESE:return "GB2312";
			case TRADITIONAL_CHINESE:return "Big5";
			case KOREAN:return "EUC-KR";
			default:return "ISO-8859-1";
		}
	}
	/** Whether the browser reads UTF-8: it says so in Accept-Charset (Netscape 4 does), or it is Internet Explorer 5 or later (which sends none). */
	static boolean readsUtf8(Request r){
		String accept=r.header("Accept-Charset");
		if(accept!=null&&accept.toLowerCase(Locale.ROOT).contains("utf-8"))return true;
		String agent=r.header("User-Agent");
		return agent!=null&&Pattern.compile("MSIE ([5-9]|1[0-9])").matcher(agent).find();
	}
	private static final Pattern CHARSET=Pattern.compile("(?i)charset\\s*=\\s*[\"']?([A-Za-z0-9._:-]+)");
	private static final Pattern META_CHARSET=Pattern.compile("(?i)(<meta\\b[^>]*?charset\\s*=\\s*[\"']?)([A-Za-z0-9._:-]+)");
	/** A page's charset: its Content-Type's, else a meta tag's in its first 4 KB, else UTF-8 if it holds UTF-8 beyond ASCII; null if none. */
	static String pageCharset(String contentType,byte[] page){
		Matcher m=CHARSET.matcher(contentType);if(m.find())return canonical(m.group(1));
		m=META_CHARSET.matcher(new String(page,0,Math.min(page.length,4096),StandardCharsets.ISO_8859_1));if(m.find())return canonical(m.group(2));
		boolean high=false;for(byte x:page)if(x<0){high=true;break;}
		if(!high)return null;
		try{StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(page));return "UTF-8";}
		catch(java.nio.charset.CharacterCodingException e){return null;}
	}
	private static String canonical(String name){try{return Charset.forName(name).name();}catch(RuntimeException e){return name;}}
	/** Content-Type with another charset (null: the one it has), XHTML as text/html. */
	static String withCharset(String contentType,String charset){
		String[] parts=contentType.split(";");StringBuilder s=new StringBuilder(isXhtml(parts[0])?"text/html":parts[0].trim());
		boolean set=false;
		for(int i=1;i<parts.length;i++){
			String p=parts[i].trim();if(p.isEmpty())continue;
			if(p.toLowerCase(Locale.ROOT).startsWith("charset")){if(charset!=null){s.append("; charset=").append(charset);set=true;continue;}}
			s.append("; ").append(p);
		}
		if(charset!=null&&!set)s.append("; charset=").append(charset);
		return s.toString();
	}
	/** The page in another charset, its meta charset changed: characters the charset lacks as their nearest ASCII, else '?'. */
	static byte[] transcode(byte[] page,String from,String to){
		Charset source=Charset.forName(from),target=Charset.forName(to);
		String text=new String(page,source);
		Matcher m=META_CHARSET.matcher(text);StringBuffer fixed=new StringBuffer(text.length());
		while(m.find())m.appendReplacement(fixed,Matcher.quoteReplacement(m.group(1)+to));
		m.appendTail(fixed);
		return encode(fixed.toString(),target);
	}
	static byte[] encode(String s,Charset charset){
		CharsetEncoder encoder=charset.newEncoder();
		StringBuilder out=new StringBuilder(s.length());
		for(int i=0;i<s.length();){
			int c=s.codePointAt(i);int n=Character.charCount(c);
			if(c<0x80){out.append((char)c);i+=n;continue;}
			String piece=s.substring(i,i+n);
			if(!encoder.canEncode(piece)){String near=NEAREST.get(c);piece=near!=null&&(near.isEmpty()||encoder.canEncode(near))?near:"?";}
			out.append(piece);i+=n;
		}
		return out.toString().getBytes(charset);
	}
	private static final Map<Integer,String> NEAREST=new HashMap<Integer,String>();
	static{
		Object[] pairs={"'",new int[]{0x2018,0x2019,0x201A,0x201B,0x2032,0x2039,0x203A},"\"",new int[]{0x201C,0x201D,0x201E,0x201F,0x2033,0x00AB,0x00BB},
			"-",new int[]{0x2010,0x2011,0x2012,0x2013,0x2212,0x00AD},"--",new int[]{0x2014,0x2015},"...",new int[]{0x2026},"*",new int[]{0x2022,0x2023,0x2043,0x00B7},
			" ",new int[]{0x00A0,0x2002,0x2003,0x2009,0x200A,0x202F,0x3000},"",new int[]{0x200B,0x200C,0x200D,0x2060,0xFEFF},
			"(TM)",new int[]{0x2122},"(C)",new int[]{0x00A9},"(R)",new int[]{0x00AE},"EUR",new int[]{0x20AC},"->",new int[]{0x2192},"<-",new int[]{0x2190},"x",new int[]{0x00D7}};
		for(int i=0;i<pairs.length;i+=2)for(int c:(int[])pairs[i+1])NEAREST.put(c,(String)pairs[i]);
	}

	/** https:// (any case) and its script-escaped form https:\/\/ become http://: the bytes of ASCII-based encodings, so no decoding. */
	static byte[] rewriteLinks(byte[] b){
		ByteArrayOutputStream o=null;int last=0;
		for(int i=0;i+7<b.length;i++){
			if((b[i]|0x20)!='h'||(b[i+1]|0x20)!='t'||(b[i+2]|0x20)!='t'||(b[i+3]|0x20)!='p'||(b[i+4]|0x20)!='s'||b[i+5]!=':')continue;
			boolean slashes=b[i+6]=='/'&&b[i+7]=='/'||b[i+6]=='\\'&&b[i+7]=='/';
			if(!slashes)continue;
			if(o==null)o=new ByteArrayOutputStream(b.length);
			o.write(b,last,i+4-last);last=i+5;i+=5;
		}
		if(o==null)return b;
		o.write(b,last,b.length-last);
		return o.toByteArray();
	}
	static String plainLinks(String s){return new String(rewriteLinks(s.getBytes(StandardCharsets.ISO_8859_1)),StandardCharsets.ISO_8859_1);}
	/** A cookie the browser may send back over plain HTTP (to the gateway, which sends it on over HTTPS). */
	static String plainCookie(String v){
		String[] parts=v.split(";");StringBuilder s=new StringBuilder(parts[0].trim());
		for(int i=1;i<parts.length;i++){
			String a=parts[i].trim(),l=a.toLowerCase(Locale.ROOT);
			if(a.isEmpty()||l.equals("secure")||l.equals("partitioned")||l.startsWith("samesite"))continue;
			s.append("; ").append(a);
		}
		return s.toString();
	}
	/** A Referer or Origin the browser made from a page it got here: in https again for the site (not for a plain-HTTP host). */
	static String httpsAgain(String v){
		if(!v.regionMatches(true,0,"http://",0,7))return v;
		int end=7;while(end<v.length()&&"/:?#".indexOf(v.charAt(end))<0)end++;
		String host=v.substring(7,end).toLowerCase(Locale.ROOT);
		if(plainHosts.contains(host)||host.equals("localhost")||host.endsWith(".local"))return v;
		if(host.matches("[0-9.]+"))try{if(local(InetAddress.getByName(host)))return v;}catch(IOException|RuntimeException e){return v;} // a literal: no lookup
		return "https://"+v.substring(7);
	}
	/** Whether the https page's Location is this very address in plain HTTP. */
	static boolean backToPlain(String location,String host,String path){
		if(!location.regionMatches(true,0,"http://",0,7))return false;
		int slash=location.indexOf('/',7);
		String h=(slash<0?location.substring(7):location.substring(7,slash)).toLowerCase(Locale.ROOT);
		if(h.endsWith(":80"))h=h.substring(0,h.length()-3);
		String p=slash<0?"/":location.substring(slash);
		return h.equals(host)&&p.equals(path);
	}
	/** The failures that say the host has no usable HTTPS (as against a page that failed on the way). */
	static boolean noHttps(Throwable e){
		for(Throwable t=e;t!=null;t=t.getCause())
			if(t instanceof ConnectException||t instanceof SSLException||t instanceof UnknownHostException||t instanceof NoRouteToHostException
				||t instanceof HttpConnectTimeoutException)return true;
		return false;
	}
	/** A request target as a URI path: bytes outside URI characters (Shift-JIS names, spaces, an old browser's |) %-escaped. */
	static String uriPath(String path){
		if(path.isEmpty()||path.charAt(0)!='/')path="/"+(path.equals("*")?"":path);
		StringBuilder s=new StringBuilder(path.length()+8);
		for(int i=0;i<path.length();i++){
			char c=path.charAt(i);
			boolean escape=c<=0x20||c>=0x7f||"\"<>\\^`{|}#".indexOf(c)>=0;
			if(c=='%'&&!(i+2<path.length()&&hex(path.charAt(i+1))&&hex(path.charAt(i+2))))escape=true;
			if(escape)s.append('%').append(Character.toUpperCase(Character.forDigit((c>>4)&15,16))).append(Character.toUpperCase(Character.forDigit(c&15,16)));
			else s.append(c);
		}
		return s.toString();
	}
	private static boolean hex(char c){return c>='0'&&c<='9'||c>='a'&&c<='f'||c>='A'&&c<='F';}
	private static final Map<String,String> HEADER_NAMES=Map.of("www-authenticate","WWW-Authenticate","etag","ETag","content-md5","Content-MD5","x-xss-protection","X-XSS-Protection");
	static String headerName(String lower){
		String known=HEADER_NAMES.get(lower);if(known!=null)return known;
		StringBuilder s=new StringBuilder(lower);boolean up=true;
		for(int i=0;i<s.length();i++){char c=s.charAt(i);if(up)s.setCharAt(i,Character.toUpperCase(c));up=c=='-';}
		return s.toString();
	}
	private static final Map<Integer,String> REASONS=new HashMap<Integer,String>();
	static{
		String[] r={"100","Continue","200","OK","201","Created","202","Accepted","203","Non-Authoritative Information","204","No Content",
			"205","Reset Content","206","Partial Content","300","Multiple Choices","301","Moved Permanently","302","Found","303","See Other",
			"304","Not Modified","400","Bad Request","401","Unauthorized","402","Payment Required","403","Forbidden","404","Not Found",
			"405","Method Not Allowed","406","Not Acceptable","407","Proxy Authentication Required","408","Request Timeout","409","Conflict",
			"410","Gone","411","Length Required","412","Precondition Failed","413","Payload Too Large","414","URI Too Long",
			"415","Unsupported Media Type","416","Range Not Satisfiable","417","Expectation Failed","418","I'm a teapot",
			"421","Misdirected Request","422","Unprocessable Content","425","Too Early","426","Upgrade Required","428","Precondition Required",
			"429","Too Many Requests","431","Request Header Fields Too Large","451","Unavailable For Legal Reasons",
			"500","Internal Server Error","501","Not Implemented","502","Bad Gateway","503","Service Unavailable","504","Gateway Timeout",
			"505","HTTP Version Not Supported"};
		for(int i=0;i<r.length;i+=2)REASONS.put(Integer.parseInt(r[i]),r[i+1]);
	}
	static String reason(int code){String s=REASONS.get(code);return s!=null?s:code<300?"OK":code<400?"Redirect":code<500?"Client Error":"Server Error";}
	private static String html(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");}

	static void pump(InputStream in,OutputStream out) throws IOException {
		byte[] chunk=new byte[16384];int n;
		while((n=in.read(chunk))>=0){if(n>0){out.write(chunk,0,n);if(in.available()==0)out.flush();}}
		out.flush();
	}

	// ------------------------------------------------------------------ the browser's request

	/** Every byte read from the browser, until the request is complete (what goes on unchanged when it is passed through). */
	private static final class Recording extends FilterInputStream {
		private ByteArrayOutputStream copy;
		Recording(InputStream in,ByteArrayOutputStream copy){super(in);this.copy=copy;}
		void stop(){copy=null;}
		@Override public int read() throws IOException {int b=super.read();if(b>=0&&copy!=null)copy.write(b);return b;}
		@Override public int read(byte[] b,int off,int len) throws IOException {int n=super.read(b,off,len);if(n>0&&copy!=null)copy.write(b,off,n);return n;}
	}

	static final class Request {
		String method,target,version;final List<String[]> headers=new ArrayList<String[]>();byte[] body=new byte[0];

		String header(String name){for(String[] h:headers)if(h[0].equalsIgnoreCase(name))return h[1];return null;}
		/** Every value of a header the browser may send more than once (libwww sends one Accept line per type), joined with commas. */
		String headers(String name){StringBuilder s=new StringBuilder();for(String[] h:headers)if(h[0].equalsIgnoreCase(name))s.append(s.length()>0?",":"").append(h[1]);return s.length()>0?s.toString():null;}
		boolean http11(){return !"HTTP/1.0".equals(version);}
		/** The host the request is for, lower case and without a port: the absolute target's, the Host header's, the looked-up name, the address. */
		String host(Destination d){
			String h=null;
			if(target.regionMatches(true,0,"http://",0,7)){int end=target.indexOf('/',7);h=end<0?target.substring(7):target.substring(7,end);}
			if(h==null||h.isEmpty())h=header("Host");
			if((h==null||h.trim().isEmpty())&&d!=null)h=d.name;
			if((h==null||h.trim().isEmpty())&&d!=null)h=d.address.getHostAddress();
			if(h==null)return null;
			h=h.trim().toLowerCase(Locale.ROOT);
			int colon=h.lastIndexOf(':');
			if(colon>0&&h.indexOf(':')==colon)h=h.substring(0,colon);
			if(h.isEmpty()||!h.matches("[a-z0-9._\\-]+"))return null;
			return h;
		}
		String path(){
			if(target.regionMatches(true,0,"http://",0,7)){int slash=target.indexOf('/',7);return slash<0?"/":target.substring(slash);}
			return target;
		}

		/** Reads a request (its head, then a body by Content-Length or chunks); null when the bytes are not an HTTP/1.x request. */
		static Request read(InputStream in,OutputStream out) throws IOException {
			int b=in.read();
			if(b<0)throw new java.io.EOFException("closed before a request");
			if(b<'A'||b>'Z')return null;
			ByteArrayOutputStream line=new ByteArrayOutputStream();line.write(b);
			List<String> lines=new ArrayList<String>();int size=1;
			while(true){
				b=in.read();if(b<0||++size>HEADER_LIMIT)return null;
				if(b!='\n'){line.write(b);continue;}
				String l=line.toString(StandardCharsets.ISO_8859_1);line.reset();
				if(l.endsWith("\r"))l=l.substring(0,l.length()-1);
				if(l.isEmpty())break;
				if(lines.isEmpty()&&!REQUEST_LINE.matcher(l).matches())return null;
				lines.add(l);
			}
			Request r=new Request();
			String first=lines.get(0);int a=first.indexOf(' '),z=first.lastIndexOf(' '); // a target with spaces in it (sent as typed)
			r.method=first.substring(0,a);r.target=first.substring(a+1,z).trim();r.version=first.substring(z+1);
			for(int i=1;i<lines.size();i++){
				String l=lines.get(i);
				if((l.startsWith(" ")||l.startsWith("\t"))&&!r.headers.isEmpty()){String[] h=r.headers.get(r.headers.size()-1);h[1]=h[1]+" "+l.trim();continue;}
				int colon=l.indexOf(':');if(colon<=0)continue;
				r.headers.add(new String[]{l.substring(0,colon).trim(),l.substring(colon+1).trim()});
			}
			String expect=r.header("Expect");
			if(expect!=null&&expect.equalsIgnoreCase("100-continue")&&r.http11()){out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));out.flush();}
			String coding=r.header("Transfer-Encoding"),length=r.header("Content-Length");
			if(coding!=null&&coding.toLowerCase(Locale.ROOT).contains("chunked"))r.body=chunks(in);
			else if(length!=null){
				int n;try{n=Integer.parseInt(length.trim());}catch(NumberFormatException e){return null;}
				if(n<0)return null;
				r.body=in.readNBytes(n);if(r.body.length<n)return null;
			}
			return r;
		}
		private static byte[] chunks(InputStream in) throws IOException {
			ByteArrayOutputStream body=new ByteArrayOutputStream();
			while(true){
				String size=line(in);int semi=size.indexOf(';');if(semi>=0)size=size.substring(0,semi);
				int n;try{n=Integer.parseInt(size.trim(),16);}catch(NumberFormatException e){throw new IOException("bad chunk size");}
				if(n==0){while(!line(in).isEmpty()){}return body.toByteArray();} // trailers
				byte[] chunk=in.readNBytes(n);if(chunk.length<n)throw new IOException("short chunk");
				body.write(chunk);line(in);
			}
		}
		private static String line(InputStream in) throws IOException {
			StringBuilder s=new StringBuilder();int b;
			while((b=in.read())>=0&&b!='\n'){if(b!='\r')s.append((char)b);if(s.length()>4096)throw new IOException("line too long");}
			if(b<0&&s.length()==0)throw new IOException("end of request");
			return s.toString();
		}
	}
}
