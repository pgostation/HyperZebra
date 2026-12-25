import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.Map;

/**
 * Translating a program ahead (the launcher's "Resource Translation…", Translation.Ahead) with FakeTranslateHelper: the
 * program's resource strings (dialog, window title, a long string list sent in several batches at once) all reach the
 * cache without the program running, the progress counts down to 0, and a second run has nothing left to send.
 */
public class App68kTranslateAheadTest {
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}

	static void run() throws Exception {
		File dir=java.nio.file.Files.createTempDirectory("hz-ahead").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());
		System.setProperty("hz.translate.helper",App68kTranslationTest.fakeHelper(dir).getPath());
		System.setProperty("hz.translate.nocache","true");
		System.setProperty("hz68k.translate","ja");
		File app=App68kTranslationTest.buildApplication(new File(dir,"Ahead App"));
		ResourceFile68k rf=ResourceFile68k.open(app);
		ByteArrayOutputStream list=new ByteArrayOutputStream();
		int n=300;
		list.write(n>>8);list.write(n);
		for(int i=0;i<n;i++){byte[] p=App68kDialogTest.pstr(i==100 ? "The translator will "+FakeTranslateHelper.CHOKE+" on this." : "Message number "+words(i)+" for the user.");list.write(p);}
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR#"),128,null,0,list.toByteArray()));
		// the same text as a menu item and in a string list; texts that differ only in their numbers
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("MENU"),128,null,0,ResourceTranslationTest.menu("Gadgets","Shared words here")));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR#"),129,null,0,ResourceTranslationTest.strings("Shared words here","16 Colors","256 Colors","2 Colors")));
		rf.write();

		Translation.Ahead ahead=VMTranslation.ahead(app);
		check("en".equals(ahead.from)&&"ja".equals(ahead.to),"the program's language was found (en -> ja)");
		check(ahead.sent>=n&&ahead.texts>=ahead.sent,"the texts were sent: "+ahead.sent+" of "+ahead.texts);
		check(ahead.translator.maxInFlight>1,"several batches go at once");
		Map<String,String> cache=Translation.cache("en","ja",Translation.ENGINE_TRANSLATION);
		long until=System.currentTimeMillis()+60_000;
		while(ahead.translator.waiting()>0&&System.currentTimeMillis()<until)Thread.sleep(50);
		check(ahead.translator.waiting()==0,"every text came back");
		check(ahead.translator.failures.get()==1,"a failed batch was tried again in halves: only the text the translator choked on failed ("+ahead.translator.failures.get()+")");
		check(cache.containsKey("T\tMessage number "+words(101)+" for the user."),"the text sent next to it is in the cache");
		check(("訳:"+App68kTranslationTest.QUESTION).equals(cache.get("U\t"+App68kTranslationTest.QUESTION)),"a dialog's static text is in the cache");
		check(("訳:Message number "+words(n-1)+" for the user.").equals(cache.get("T\tMessage number "+words(n-1)+" for the user.")),"the string list's last entry is in the cache");

		check(cache.containsKey("M\tShared words here")!=cache.containsKey("T\tShared words here"),"a text in a menu and a string list was translated once");
		check("訳:Shared words here".equals(ahead.translator.cached(Translation.Kind.TEXT,"Shared words here"))&&"訳:Shared words here".equals(ahead.translator.cached(Translation.Kind.MENU,"Shared words here")),"both take that translation");
		int colors=0;for(String c:new String[]{"16 Colors","256 Colors","2 Colors"})if(cache.containsKey("T\t"+c))colors++;
		check(colors==1,"of texts differing only in numbers one was sent ("+colors+")");
		check("訳:256 Colors".equals(ahead.translator.cached(Translation.Kind.TEXT,"256 Colors"))&&"訳:2 Colors".equals(ahead.translator.cached(Translation.Kind.TEXT,"2 Colors")),"the others take its translation with their numbers");

		Translation.Ahead again=VMTranslation.ahead(app);
		check(again.sent==1,"a second run sends only what failed ("+again.sent+")");
	}

	/** A number in words, so the entries are not number templates of each other. */
	static String words(int i){
		String[] w={"zero","one","two","three","four","five","six","seven","eight","nine"};
		StringBuilder b=new StringBuilder();
		for(char c:String.valueOf(i).toCharArray())b.append(b.length()>0?"-":"").append(w[c-'0']);
		return b.toString();
	}
}
