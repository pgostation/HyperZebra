import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * post <data> to URL <url> [with headers <headers>] and get URL <url> with headers <headers> (WebRequest, ScriptWeb) against a
 * local server that says what it was sent: the data's bytes and Content-Type (text, JSON, a dictionary, a form, binary data, text
 * already encoded, another charset), the headers and which are refused, what a redirect goes on with, a server's error with what it
 * says, no server, a refused host; interpreted and compiled. And what the script check says of the forms. The task's forms
 * (start task … sending) are in ScriptTasksTest, on the desktop and in the browser player. Headless.
 */
public class WebRequestTest {
	private static void check(boolean ok, String message) { if(!ok) throw new AssertionError(message); }
	private static void equal(String expected, String actual, String label) {
		if(!expected.equals(actual)) throw new AssertionError(label+": expected ["+expected+"], got ["+actual+"]");
	}

	private static String run(String script) throws Exception {
		Method method=TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class,
			String.class, String.class, MemoryData.class, String[].class, int.class);
		method.setAccessible(true);
		MemoryData data=new MemoryData();
		data.treeset=new TreeSet<>();
		data.nameList=new ArrayList<>();
		data.valueList=new ValueList();
		try{ return ((Result)method.invoke(TTalk.talk, null, null, "test", script, data, new String[0], 1)).theResult; }
		catch(InvocationTargetException e){ throw e.getCause() instanceof Exception ex ? ex : e; }
	}
	/** The error's text in English, without its values */
	private static String error(String script) throws Exception {
		try{ run(script); }
		catch(xTalkException e){ return e.getMessage(); }
		throw new AssertionError("accepted: "+script);
	}

	// ---- the server ----
	static volatile String seen="";
	/** What arrived: the method and the path, the headers asked about, the data's bytes (readable ones as they are) */
	private static String describe(HttpExchange x, byte[] body) {
		StringBuilder b=new StringBuilder(x.getRequestMethod()).append(' ').append(x.getRequestURI().getPath());
		for(String h : new String[]{"Content-Type", "X-Key", "Authorization"}) {
			List<String> v=x.getRequestHeaders().get(h);
			if(v!=null) b.append('|').append(h).append('=').append(String.join(" AND ", v));
		}
		b.append("|");
		for(byte c : body) { if(c>=32 && c<127) b.append((char)c); else b.append(String.format("<%02x>", c&0xff)); }
		return b.toString();
	}
	private static HttpServer server(String[] elsewhere) throws Exception {
		HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
		server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> { Thread t=new Thread(r, "test server"); t.setDaemon(true); return t; }));
		server.createContext("/", x -> {
			byte[] body=x.getRequestBody().readAllBytes();
			seen=describe(x, body);
			String path=x.getRequestURI().getPath(), answer=seen, type="text/plain; charset=UTF-8";
			int status=200;
			switch(path){
				case "/refuse": status=422; answer="{\"error\":\"名前がありません\"}"; type="application/json"; break;
				case "/picture-error": status=500; answer="\u0001"; type="image/png"; break;
				case "/undecodable": status=500; answer="x"; type="text/plain; charset=no-such-charset"; break;
				case "/nothing": x.sendResponseHeaders(204, -1); x.close(); return;
				case "/301": case "/302": case "/303": case "/307": case "/308":
				case "/away301": case "/away307":
					x.getResponseHeaders().add("Location", (path.startsWith("/away") ? elsewhere[0] : "")+"/echo");
					x.sendResponseHeaders(Integer.parseInt(path.substring(path.length()-3)), -1); x.close(); return;
				default:
			}
			byte[] out=answer.getBytes(StandardCharsets.UTF_8);
			x.getResponseHeaders().add("Content-Type", type);
			x.sendResponseHeaders(status, out.length);
			try(var o=x.getResponseBody()){ o.write(out); }
		});
		server.start();
		return server;
	}

	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk=new TTalk();
		init.invoke(TTalk.talk);
		PCARD.language="en";
		requests();
		String[] elsewhere=new String[1];
		HttpServer server=server(elsewhere), other=server(elsewhere);
		elsewhere[0]="http://127.0.0.1:"+other.getAddress().getPort();
		String base="http://127.0.0.1:"+server.getAddress().getPort();
		boolean sandbox=Sandbox.enabled, jit=TalkJit.enabled;
		try{
			for(boolean on : new boolean[]{false, true}){
				Sandbox.enabled=false;
				TalkJit.enabled=on;
				posting(base, on ? " (compiled)" : " (interpreted)");
			}
			refusing(base);
		}finally{
			Sandbox.enabled=sandbox;
			Sandbox.decider=null;
			TalkJit.enabled=jit;
			server.stop(0); other.stop(0);
		}
		checking();
		System.out.println("WebRequestTest passed.");
		System.exit(0);
	}

	// ---- the request alone ----
	private static WebRequest make(String method, String headers, String data) throws xTalkException { return WebRequest.make("http://x/", method, headers, data, 1000); }
	private static String refused(String method, String headers, String data) {
		try{ make(method, headers, data); }
		catch(xTalkException e){ return e.getMessage(); }
		throw new AssertionError("accepted: "+method+" ["+headers+"] ["+data+"]");
	}
	private static String type(String data) throws xTalkException { return make(null, null, data).header("Content-Type"); }
	private static String hex(byte[] b) { StringBuilder s=new StringBuilder(); for(byte c : b) s.append(String.format("%02x", c&0xff)); return s.toString(); }

	private static void requests() throws Exception {
		// the method
		equal("POST", make(null, null, "").method, "data, even empty, makes it POST");
		equal("GET", make("", null, null).method, "no data: GET");
		for(String m : new String[]{"get", "Delete", " PATCH "}) equal(m.trim().toUpperCase(), make(m, null, null).method, "method "+m);
		check(refused("CONNECT", null, "").contains("GET, POST, PUT, PATCH or DELETE"), "another method");
		check(refused("GET", null, "x").contains("sends no data"), "GET with data");
		check(make("POST", null, null).body==null && make("POST", null, "").body.length==0, "no data and empty data");
		// the type the data says
		equal(WebRequest.FORM, type("name=Taro&age=20"), "a form");
		equal(WebRequest.FORM, type(""), "nothing");
		equal(WebRequest.JSON, type(" {\"a\": [1, 2]}"), "a JSON object");
		equal(WebRequest.JSON, type("[1,2]"), "a JSON array");
		equal(WebRequest.FORM, type("[not json"), "no JSON");
		equal(WebRequest.BINARY, type("a\0b"), "binary data");
		equal("text/plain", make(null, "content-type: text/plain", "{}").header("Content-Type"), "the script's own type");
		check(make(null, "content-type: text/plain", "{}").headers.size()==1, "one Content-Type");
		// the bytes
		equal("e9809f0a", hex(make(null, null, "速\n").body), "text goes as UTF-8, a return as a line feed");
		equal(hex("速い".getBytes(Charset.forName("Shift_JIS"))), hex(make(null, "Content-Type: text/plain; charset=\"Shift_JIS\"", "速い").body), "the charset named");
		check(refused(null, "Content-Type: text/plain; charset=nope", "a").contains("nope"), "an unknown charset");
		equal("e9809f", hex(make(null, null, TalkBinary.string("速".getBytes(StandardCharsets.UTF_8))).body), "text encoded already goes as it is");
		equal("c3a9", hex(make(null, null, "é").body), "a Latin letter is text");
		byte[] all=new byte[256];
		for(int i=0; i<256; i++) all[i]=(byte)i;
		for(String t : new String[]{"image/png", "application/octet-stream", "multipart/form-data; boundary=x", "audio/wav"})
			equal(hex(all), hex(make(null, "Content-Type: "+t, TalkBinary.string(all)).body), "every byte as "+t);
		// the headers
		WebRequest h=make(null, "X-Key: a:b \n\nAccept:text/html\r\nx-key: c", null);
		equal("x-key: c\nAccept: text/html", h.headerLines(), "lines: a name once, the last value, blank lines left out");
		equal("X-Empty: ", make(null, "X-Empty:", null).headerLines(), "an empty value");
		for(String own : new String[]{"Host", "content-length", "Transfer-Encoding", "Connection", "Upgrade", "Expect", "Accept-Encoding"})
			check(refused(null, own+": x", null).contains("itself"), "refused: "+own);
		for(String bad : new String[]{"X Key: a", "Ключ: a", "a/b: c"}) check(refused(null, bad, null).contains("not the name of a header"), "no name: "+bad);
		String secret="sécret";
		for(String bad : new String[]{"X-Key: "+secret, "X-Key: a\u0001"+secret}) {
			String said=refused(null, bad, null);
			check(said.contains("X-Key") && !said.contains("cret"), "the value is not shown: "+said);
		}
		String said=refused(null, "X-Ok: 1\nBearer "+secret, null);
		check(said.contains("2") && !said.contains("cret"), "a line without a colon, by its number: "+said);
		check(refused(null, ": x", null).contains("1"), "no name at all");
		// the limit: characters, then bytes
		check(make(null, null, "x".repeat(1000)).body.length==1000, "as much as may go");
		check(refused(null, null, "x".repeat(1001)).contains("1000"), "one more character");
		check(refused(null, null, "速".repeat(400)).contains("1000"), "more bytes than characters");
		// what goes on to a redirect's address
		WebRequest p=make("POST", "Authorization: k\nX-Key: k\nAccept: a/b\nContent-Type: t/x", "d");
		for(int s : new int[]{301, 302, 303}) {
			WebRequest r=p.redirected(s, "http://x/2", true);
			check(r.method.equals("GET") && r.body==null && r.url.equals("http://x/2"), s+" after POST is a GET");
			equal("Authorization: k\nX-Key: k\nAccept: a/b", r.headerLines(), s+" on the same server");
		}
		for(int s : new int[]{307, 308}) {
			WebRequest r=p.redirected(s, "http://x/2", true);
			check(r.method.equals("POST") && r.body.length==1 && r.headers.size()==4, s+" is the same again");
			equal("Accept: a/b\nContent-Type: t/x", p.redirected(s, "http://y/", false).headerLines(), s+" to another server: no key");
		}
		check(make("PUT", null, "d").redirected(302, "http://x/2", true).method.equals("PUT"), "302 leaves PUT as it is");
		check(make("PUT", null, "d").redirected(303, "http://x/2", true).method.equals("GET"), "303 after PUT is a GET");
	}

	// ---- the statements ----
	private static void posting(String base, String how) throws Exception {
		String u="put \""+base+"\" into base\n", form="|Content-Type=application/x-www-form-urlencoded|";
		equal("POST /echo"+form+"name=Taro&age=20/", run(u+"post \"name=Taro&age=20\" to URL \""+base+"/echo\"\nreturn it & \"/\" & the result"), "a form"+how);
		equal("POST /echo"+form+"a+b", run(u+"put \"/ec\" into p\npost \"a\" & \"+b\" to url base & p & \"ho\"\nreturn it"), "data and address of parts"+how);
		equal("POST /echo"+form+"to URL", run(u+"put \"to URL\" into x\npost x to URL (base & \"/echo\")\nreturn it"), "the words in quotes"+how);
		equal("POST /echo|Content-Type=application/json|{\"a\":1}", run(u+"post \"{\" & quote & \"a\" & quote & \":1}\" to URL base & \"/echo\"\nreturn it"), "JSON text"+how);
		equal("POST /echo|Content-Type=application/json|{\"name\":\"Taro\",\"tags\":[\"a\",\"b\"]}", run(u+"post {name: \"Taro\", tags: [\"a\", \"b\"]} to URL base & \"/echo\"\nreturn it"), "a dictionary as JSON"+how);
		equal("POST /echo|Content-Type=application/json|{\"to\":1}", run(u+"put {to: 1} into d\npost d to URL base & \"/echo\"\nreturn it"), "a dictionary in a variable"+how);
		equal("POST /echo"+form+"name=T+%26+J&city=%E6%9D%B1", run(u+"post {name: \"T & J\", city: \"東\"} to URL base & \"/echo\" with headers \"Content-Type: application/x-www-form-urlencoded\"\nreturn it"), "a dictionary as a form"+how);
		equal("POST /echo|Content-Type=text/plain|X-Key=k:1|<e9><80><9f>", run(u+"put \"Content-Type: text/plain\" & return & \"X-Key: k:1\" into h\npost \"速\" to URL base & \"/echo\" with headers h\nreturn it"), "header lines"+how);
		equal("POST /echo|Content-Type=text/plain|X-Key=k1|x", run(u+"put {} into h\nput \"k1\" into h[\"X-Key\"]\nput \"text/plain\" into h[\"Content-Type\"]\npost \"x\" to URL base & \"/echo\" with headers h\nreturn it"), "headers in a dictionary"+how);
		equal("POST /echo|Content-Type=text/plain|X-Key=k1|x", run(u+"post \"x\" to URL base & \"/echo\" with headers [\"Content-Type: text/plain\", \"X-Key: \" & \"k\" & 1]\nreturn it"), "headers in an array"+how);
		equal("/", run(u+"post \"x\" to URL base & \"/nothing\"\nreturn it & \"/\" & the result"), "an empty answer"+how);
		equal("GET /echo|Authorization=Bearer k1|", run(u+"put \"k1\" into k\nget URL base & \"/echo\" with headers \"Authorization: Bearer \" & k\nreturn it"), "get URL with headers"+how);
		equal("GET /echo|", run(u+"get URL (base & \"/echo\")\nreturn it"), "get URL as before"+how);

		// a server's error: the result says it, it is what the server answered
		equal("Could not fetch URL (HTTP 422)/{\"error\":\"名前がありません\"}", run(u+"post \"x\" to URL base & \"/refuse\"\nreturn the result & \"/\" & it"), "an HTTP error"+how);
		equal("Could not fetch URL (HTTP 500)/", run(u+"put 5 into it\npost \"x\" to URL base & \"/undecodable\"\nreturn the result & \"/\" & it"), "an error that cannot be read"+how);
		equal("true", run(u+"post \"x\" to URL base & \"/refuse\"\npost \"x\" to URL base & \"/echo\"\nreturn the result is empty"), "the result is empty again"+how);
		equal("true/", run("post \"x\" to URL \"http://127.0.0.1:1/\"\nreturn (the result begins with \"Could not fetch URL\") & \"/\" & it"), "no server"+how);
		check(error(u+"get URL base & \"/refuse\" with headers \"X-Key: 1\"").contains("422"), "get URL with headers: a script error, as get URL"+how);

		// redirects
		for(String s : new String[]{"301", "302", "303"})
			equal("GET /echo|X-Key=1|", run(u+"post \"x\" to URL base & \"/"+s+"\" with headers \"X-Key: 1\"\nreturn it"), s+how);
		for(String s : new String[]{"307", "308"})
			equal("POST /echo|Content-Type=application/x-www-form-urlencoded|X-Key=1|x", run(u+"post \"x\" to URL base & \"/"+s+"\" with headers \"X-Key: 1\"\nreturn it"), s+how);
		equal("GET /echo|", run(u+"post \"x\" to URL base & \"/away301\" with headers \"Authorization: k\" & return & \"X-Key: 1\"\nreturn it"), "another server gets no key"+how);
		equal("POST /echo"+form+"x", run(u+"post \"x\" to URL base & \"/away307\" with headers \"Authorization: k\" & return & \"X-Key: 1\"\nreturn it"), "another server gets the data, no key"+how);
		equal("GET /echo|", run(u+"get URL base & \"/away301\" with headers \"Authorization: k\"\nreturn it"), "get URL: no key either"+how);

		// what is wrong at once is a script error, and nothing is sent
		seen="";
		for(String bad : new String[]{"post \"x\"", "post \"x\" to URL", "post to URL \""+base+"/echo\"", "post \"x\" to URL \""+base+"/echo\" with headers",
				"post \"x\" to URL \"file:///etc/hosts\"", "post \"x\" to URL \"ftp://127.0.0.1/\"", "post \"x\" to URL \"http://a:b@127.0.0.1/\"",
				"post \"x\" to URL \""+base+"/echo\" with headers \"no colon\"", "post \"x\" to URL \""+base+"/echo\" with headers \"Host: x\"",
				"get URL \""+base+"/echo\" with headers", "get URL \""+base+"/echo\" with headers \"Host: x\""}) error(bad);
		equal("", seen, "nothing was sent"+how);
		System.setProperty("hz.task.maxSend", "10");
		try{ check(error("post \"12345678901\" to URL \""+base+"/echo\"").contains("10"), "too much data"+how); }
		finally{ System.clearProperty("hz.task.maxSend"); }
		equal("", seen, "nor then"+how);

		// post stays a word a script may use (a handler named post: ScriptTasksTest)
		equal("3", run("put 3 into post\nreturn post"), "a variable named post"+how);
	}

	private static void refusing(String base) throws Exception {
		Sandbox.enabled=true;
		List<String> asked=new ArrayList<>();
		Sandbox.decider=r -> { asked.add(r.subject); return r.subject!=null && r.subject.startsWith("localhost") ? Sandbox.Answer.DENY : Sandbox.Answer.ALLOW_ONCE; };
		seen="";
		check(error("post \"x\" to URL \""+base.replace("127.0.0.1", "localhost")+"/echo\"").contains("localhost"), "a host the user refuses is a script error");
		equal("", seen, "nothing was sent to it");
		equal("true", run("post \"x\" to URL \""+base+"/echo\"\nreturn it begins with \"POST\""), "a host allowed");
		check(asked.size()==2 && asked.get(1).startsWith("127.0.0.1"), "asked for each: "+asked);
	}

	// ---- the script check ----
	private static List<String> said(String body) {
		List<String> found=new ArrayList<>();
		ScriptLint.check(new ArrayList<>(List.of("on mouseUp", "global u, d, h", body, "end mouseUp")), new ScriptLint.Names(), (line, warning, message, args) -> found.add((warning ? "warning: " : "error: ")+International.format(message, args)));
		return found;
	}
	private static void checking() {
		for(String good : new String[]{"post d to URL u", "post \"a=1\" to URL \"https://example.com/?q=\" & d", "post {a: 1} to URL u with headers h",
				"get URL \"https://example.com/?q=\" & d with headers \"X-Key: \" & h", "get URL u with headers {Accept: \"text/html\"}",
				"start task \"fetchURL\" with u sending d", "start task \"fetchURL\" with u sending {a: 1} using \"PUT\" with headers h notifying me for this card",
				"start task \"fetchURL\" with u with headers h using \"DELETE\"", "start task \"fetchURL\" with \"https://example.com/?q=\" & d using \"GET\""})
			check(said(good).isEmpty(), "nothing to say of: "+good+" "+said(good));
		for(String bad : new String[]{"post d to URL", "post to URL u", "start task \"fetchURL\" with u sending", "start task \"fetchURL\" with u sending using \"PUT\"",
				"start task \"fetchURL\" with u with headers notifying me"})
			check(said(bad).size()==1 && said(bad).get(0).startsWith("error: "), "an error: "+bad+" "+said(bad));
	}
}
