import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.TreeSet;

public class WebJsonTest {
	private static void equal(String expected, String actual, String label) {
		if(!expected.equals(actual)) throw new AssertionError(label+": expected "+expected+", got "+actual);
	}

	private static MemoryData memory() {
		MemoryData data=new MemoryData();
		data.treeset=new TreeSet<>();
		data.nameList=new ArrayList<>();
		data.valueList=new ArrayList<>();
		return data;
	}

	private static Result execute(String script) throws Exception {
		Method method=TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class,
			String.class, String.class, MemoryData.class, String[].class, int.class);
		method.setAccessible(true);
		return (Result)method.invoke(new TTalk(), null, null, "test", script, memory(), new String[0], 1);
	}

	private static void expectScriptError(String script, String label) throws Exception {
		try { execute(script); throw new AssertionError(label+": accepted invalid input"); }
		catch(InvocationTargetException e) {
			if(!(e.getCause() instanceof xTalkException)) throw e;
		}
	}

	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk=new TTalk();
		init.invoke(TTalk.talk);
		equal("Taro", TalkJson.value("{\"name\":\"Taro\",\"age\":20}", "name"), "JSON string");
		equal("20", TalkJson.value("{\"name\":\"Taro\",\"age\":20}", "age"), "JSON number");
		equal("true", TalkJson.value("{\"active\":true}", "active"), "JSON boolean");
		equal("", TalkJson.value("{\"city\":null}", "city"), "JSON null");
		equal("B", TalkJson.value("[\"A\",\"B\"]", "2"), "JSON array index");
		equal("音楽", TalkJson.value("{\"value\":\"\\u97f3\\u697d\"}", "value"), "JSON Unicode escape");
		equal("travel", TalkCollection.decode(TalkJson.value("{\"hobbies\":[\"music\",\"travel\"]}", "hobbies")).get("2"), "nested JSON array");
		String weather="{\"weather\":{\"temperature\":21.5,\"days\":[{\"name\":\"Mon\"},{\"name\":\"Tue\"}]},\"a.b\":\"dotted\"}";
		equal("21.5", TalkJson.value(weather, "weather.temperature"), "JSON path into an object");
		equal("Tue", TalkJson.value(weather, "weather.days.2.name"), "JSON path through an array (1-based)");
		equal("dotted", TalkJson.value(weather, "a.b"), "a key with a dot wins over the path");
		equal("", TalkJson.value(weather, "weather.days.9.name"), "JSON path past the end");
		equal("", TalkJson.value(weather, "weather.nothing.here"), "JSON path to a missing key");
		equal("Mon", TalkJson.value(TalkJson.value(weather, "weather"), "days.1.name"), "path through a returned collection");
		equal("20", TalkJson.object("{\"age\":20,\"name\":\"Taro\"}").get("age"), "JSON object members");
		try { TalkJson.value("{\"name\":}", "name"); throw new AssertionError("invalid JSON was accepted"); }
		catch(xTalkException expected) {}

		HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
		server.createContext("/data.txt", exchange -> {
			byte[] body="Hello, 世界".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=UTF-8");
			exchange.sendResponseHeaders(200,body.length);
			try(var out=exchange.getResponseBody()) { out.write(body); }
		});
		server.createContext("/person.json", exchange -> {
			byte[] body="{\"name\":\"Taro\",\"age\":20,\"hobbies\":[\"music\",\"travel\"]}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
			exchange.sendResponseHeaders(200,body.length);
			try(var out=exchange.getResponseBody()) { out.write(body); }
		});
		server.createContext("/redirect", exchange -> {
			exchange.getResponseHeaders().add("Location", "/person.json");
			exchange.sendResponseHeaders(302,-1);
			exchange.close();
		});
		server.createContext("/bytes.png", exchange -> {
			byte[] body={(byte)0x89,'P','N','G',13,10,26,10,0,(byte)255};
			exchange.getResponseHeaders().add("Content-Type", "image/png");
			exchange.sendResponseHeaders(200,body.length);
			try(var out=exchange.getResponseBody()) { out.write(body); }
		});
		server.createContext("/missing", exchange -> {
			exchange.sendResponseHeaders(404,-1);
			exchange.close();
		});
		server.createContext("/badredirect", exchange -> {
			exchange.getResponseHeaders().add("Location", "file:///etc/hosts");
			exchange.sendResponseHeaders(302,-1);
			exchange.close();
		});
		server.start();
		boolean originalSandbox=Sandbox.enabled;
		PCARD originalCard=PCARD.pc;
		try {
			Sandbox.enabled=false;
			PCARD.pc=new PCARD();
			OStack stack=new OStack(null);
			OCard card=new OCard(stack);
			card.id=1001;
			stack.curCard=card;
			HZ.setStack(stack);
			OField data=new OField(card,1); data.name="Data"; card.fldList.add(data); card.partsList.add(data);
			OField name=new OField(card,2); name.name="Name"; card.fldList.add(name); card.partsList.add(name);
			String base="http://127.0.0.1:"+server.getAddress().getPort();
			execute("put URL \""+base+"/data.txt\" into field \"Data\"");
			equal("Hello, 世界",data.getText(),"put URL into field");
			execute("get URL \""+base+"/person.json\"\nput JSONValue(it, \"name\") into field \"Name\"");
			equal("Taro",name.getText(),"get URL and JSONValue into field");
			equal("20",execute("get URL \""+base+"/redirect\"\nreturn JSONValue(it, \"age\")").theResult,"HTTP redirect and JSON number");
			equal("travel",execute("get URL \""+base+"/person.json\"\nput JSONValue(it, \"hobbies\") into hobbies\nreturn hobbies[2]").theResult,"JSON array becomes HyperTalk collection");
			equal("10,137,13,10,255",execute("get URL \""+base+"/bytes.png\"\nreturn the number of bytes in it & \",\" & byteToNum(byte 1 of it) & \",\" & byteToNum(byte 5 of it) & \",\" & byteToNum(byte 6 of it) & \",\" & byteToNum(last byte of it)").theResult,"a picture's bytes as binary data");
			expectScriptError("get URL \""+base+"/missing\"", "HTTP status error");
			expectScriptError("get URL \"ftp://127.0.0.1/data.txt\"", "non HTTP URL");
			expectScriptError("get URL \""+base+"/badredirect\"", "non HTTP redirect");
			Sandbox.enabled=true;
			Sandbox.decider=request -> Sandbox.Answer.DENY;
			expectScriptError("get URL \""+base+"/data.txt\"", "network permission denial");
			//file: and binfile: URLs (LiveCode) read local files only as the sandbox lets them
			expectScriptError("get URL \"file:///etc/hosts\"", "file URL permission denial");
			expectScriptError("get URL \"binfile:///etc/hosts\"", "binfile URL permission denial");
		}finally {
			Sandbox.decider=null;
			Sandbox.enabled=originalSandbox;
			PCARD.pc=originalCard;
			server.stop(0);
		}
		System.out.println("Web and JSON tests passed.");
	}
}
