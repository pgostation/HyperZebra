import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Resource Translation with AI Chat (LlmTranslation) on a computer without a translator: a program's texts are collected
 * (nothing is sent), split into parts with a request and JSON for the chat; answers pasted back - in a code block with
 * the chat's words around it, several parts at once, as a list - are kept in the cache (numbers shared out to texts
 * that differ only in them); answers that cannot go into the resources (a lost ^0, characters Shift-JIS lacks, too long)
 * are not kept and the text is asked again with a note; the translated resources are written from them.
 */
public class LlmTranslationTest {
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}

	static void run() throws Exception {
		File dir=java.nio.file.Files.createTempDirectory("hz-llm").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());
		System.setProperty("hz.translate.helper","none"); // no translator: the chat does it all
		System.setProperty("hz.translate.nocache","true");
		System.setProperty("hz68k.translate","ja");
		System.setProperty("hz68k.language","English");
		PCARD.language="en";
		check(Translation.unavailableReason()!=null,"no translator on this computer");

		File app=App68kTranslationTest.buildApplication(new File(dir,"Chat App"));
		ResourceFile68k rf=ResourceFile68k.open(app);
		int n=400;
		String[] list=new String[n];
		for(int i=0;i<n;i++)list[i]="Message number "+App68kTranslateAheadTest.words(i)+" for the user.";
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR#"),128,null,0,ResourceTranslationTest.strings(list)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("MENU"),128,null,0,ResourceTranslationTest.menu("Gadgets","Polish the widget","Paint everything blue")));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR#"),129,null,0,ResourceTranslationTest.strings("Remove ^0 from the shelf?","16 Colors","256 Colors","Bake a nice cake","Water the garden plants")));
		rf.write();

		LlmTranslation s=LlmTranslation.start(app,false);
		check("en".equals(s.ahead.from)&&"ja".equals(s.ahead.to),"the language was found without a detector (en -> ja)");
		check(!s.stack,"a program");
		check(s.items.size()>=n+6,"its texts were collected: "+s.items.size());
		check(s.ahead.translator.waiting()==s.items.size(),"nothing was sent (all waiting for the chat)");
		LlmTranslation.Item colors=null;int colorItems=0;
		for(LlmTranslation.Item it:s.items)if(it.text.endsWith(" Colors")){colors=it;colorItems++;}
		check(colorItems==1,"of texts differing only in numbers one is asked");

		List<List<LlmTranslation.Item>> parts=s.parts(LlmTranslation.SMALL);
		check(parts.size()>=3,"a long program goes in parts: "+parts.size());
		int total=0;for(List<LlmTranslation.Item> p:parts){total+=p.size();check(s.json(p).length()<=LlmTranslation.SMALL+400,"a part is about the size chosen");}
		check(total==s.items.size(),"every text is in one part");
		check(s.parts(LlmTranslation.LARGE).size()<parts.size(),"larger parts, fewer of them");

		String request=s.request(parts.get(0),1,parts.size());
		check(request.contains("from English into Japanese")&&request.contains("part 1 of "+parts.size()),"the request says the languages and the part");
		check(request.contains("Shift_JIS")&&request.contains("^0"),"the request gives the rules of the resources");
		Object json=TalkJson.parse(LlmTranslation.jsonParts(request.substring(request.indexOf("```json"))).get(0));
		List<?> texts=(List<?>)((Map<?,?>)json).get("texts");
		check(texts.size()==parts.get(0).size(),"its JSON lists the part's texts ("+texts.size()+")");

		// part 1 answered in a code block, with the chat's words and a trailing comma
		StringBuilder answer=new StringBuilder("Sure! Here are the translations {as asked}:\n```json\n{\n");
		for(LlmTranslation.Item it:parts.get(0))answer.append("  \"").append(it.id).append("\": \"訳:").append(it.text.replace("\"","\\\"")).append("\",\n");
		answer.append("}\n```\nLet me know if you need anything else.");
		LlmTranslation.Result r=s.apply(answer.toString());
		check(r.kept==parts.get(0).size()&&r.problems.isEmpty()&&r.unknown==0,"part 1 was kept: "+r.kept);
		check(s.left(parts.get(0)).isEmpty(),"part 1 is done");
		LlmTranslation.Item first=parts.get(0).get(0);
		check(("訳:"+first.text).equals(s.ahead.translator.cached(first.kind,first.text)),"its translations are in the cache");
		check(s.apply(answer.toString()).kept==0,"the same answer again keeps nothing new");
		check(s.apply("I cannot help with that.").noJson,"an answer without JSON is told");

		// the other parts pasted together, one as {"translations": [...]} - and some answers that cannot be used
		LlmTranslation.Item remove=null,bake=null,water=null;
		for(LlmTranslation.Item it:s.items){if(it.text.startsWith("Remove"))remove=it;if(it.text.startsWith("Bake"))bake=it;if(it.text.startsWith("Water"))water=it;}
		StringBuilder both=new StringBuilder();
		for(int p=1;p<parts.size();p++){
			both.append(p%2==0?"{\"translations\": [":"```json\n{");
			boolean firstOne=true;
			for(LlmTranslation.Item it:parts.get(p)){
				String t="訳:"+it.text;
				if(it==remove)t="棚から外しますか?";
				else if(it==bake)t="ケーキを焼く 🎂";
				else if(it==water)t="水".repeat(200);
				both.append(firstOne?"":",").append(p%2==0?"{\"id\": "+it.id+", \"translation\": \""+t+"\"}":"\""+it.id+"\": \""+t+"\"");
				firstOne=false;
			}
			both.append(p%2==0?"]}\n":"}\n```\n");
		}
		both.append("{\"99999\": \"?\"}");
		r=s.apply(both.toString());
		check(r.problems.size()==3,"three answers were not kept: "+r.problems);
		check(r.unknown==1,"an id that was not asked is told");
		check(r.kept==s.items.size()-parts.get(0).size()-3,"the rest was kept: "+r.kept);
		check(!s.allDone()&&s.doneCount()==s.items.size()-3,"three texts are left");
		check(("訳:"+colors.text).equals(s.ahead.translator.cached(Translation.Kind.TEXT,colors.text)),"the number text is translated");
		String other=colors.text.startsWith("16")?"256 Colors":"16 Colors";
		check(("訳:"+other).equals(s.ahead.translator.cached(Translation.Kind.TEXT,other)),"the text that differs only in its number takes it");
		List<LlmTranslation.Item> rest=new ArrayList<LlmTranslation.Item>();
		for(List<LlmTranslation.Item> p:parts)rest.addAll(s.left(p));
		check(rest.size()==3,"they are asked again");
		String again=s.json(rest);
		check(again.contains("\"note\": ")&&again.contains("Shift_JIS")&&again.contains("255 bytes"),"with what was wrong");
		r=s.apply("{\""+remove.id+"\": \"^0 を棚から外しますか?\", \""+bake.id+"\": \"ケーキを焼く\", \""+water.id+"\": \"庭の植物に水をやる\"}");
		check(r.kept==3&&s.allDone(),"answered again: every text is translated");

		LlmTranslation.Finished f=s.finish();
		check(f.built!=null&&f.built.file!=null&&f.built.file.isFile(),"the translated resources were written: "+(f.built==null?null:f.built.file));
		check(f.built.texts>=n,"with the chat's translations: "+f.built.texts+" texts in "+f.built.resources+" resources");
		ResourceFile68k out=ResourceFile68k.openDataFork(f.built.file);
		List<String> menu=ResourceTranslationTest.texts(out.get(ResourceFile68k.fourcc("MENU"),128),StackTextEncoding.JAPANESE);
		check(menu.contains("訳:Polish the widget"),"the menu is translated: "+menu);

		LlmTranslation next=LlmTranslation.start(app,false);
		check(next.items.isEmpty(),"run again: nothing is left to translate");
		LlmTranslation all=LlmTranslation.start(app,true);
		check(all.items.size()==s.items.size(),"with \"also texts translated already\" everything is asked anew ("+all.items.size()+")");

		// what the answer can look like
		Map<String,String> m=LlmTranslation.parseAnswer("[{\"id\": \"1\", \"text\": \"a {b} c\"}, {\"id\": 2, \"translated\": \"d\"}] and {\"3\": {\"translation\": \"e\"}}");
		check("a {b} c".equals(m.get("1"))&&"d".equals(m.get("2"))&&"e".equals(m.get("3")),"lists, braces in strings and nested translations are read: "+m);
	}
}
