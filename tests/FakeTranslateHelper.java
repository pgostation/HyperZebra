import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Stands in for hz-translate (native/translate/HZTranslate.swift) in tests: the same line protocol, with made-up
 * translations ("訳:" + the text) so a test runs on any computer. Every language pair is "installed", the Apple
 * Intelligence model "available", and the program language is English.
 */
public class FakeTranslateHelper {
	/** A text with this in it makes its whole batch fail, as a request macOS's translator times out on. */
	static final String CHOKE="CHOKE";
	public static void main(String[] args) throws Exception {
		BufferedReader in=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8));
		for(String line;(line=in.readLine())!=null;){
			Map<?,?> req=(Map<?,?>)TalkJson.parse(line);
			String id=String.valueOf(req.get("id")),op=String.valueOf(req.get("op"));
			Translation.Json reply=new Translation.Json();
			switch(op){
				case "status":reply.put("translation","installed").put("llm","available");break;
				case "languages":reply.put("languages",List.of("en","ja","fr"));break;
				case "detect":reply.put("language","en");break;
				case "translate":{
					if(((List<?>)req.get("texts")).stream().anyMatch(t->String.valueOf(t).contains(CHOKE))){reply.put("error","the translator choked");break;} // the whole batch fails
					java.util.ArrayList<String> out=new java.util.ArrayList<String>();
					for(Object t:(List<?>)req.get("texts"))out.add("訳:"+t);
					reply.put("texts",out);break;}
				default:reply.put("error","unknown op");
			}
			// the id goes in as a number, as the Swift helper echoes it
			String text=reply.text();
			System.out.println("{\"id\":"+id+","+text.substring(1));
			System.out.flush();
		}
	}
}
