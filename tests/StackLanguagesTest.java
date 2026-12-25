import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.TreeSet;

/**
 * A stack's own translations (StackLanguages: Languages/<tag>.po in the stack folder): in HyperZebra's language the stack
 * shows its button names, pop-up choices, field lines (indent kept), table rows and column names, outline labels and
 * dialog texts translated, while its data stays as it is; "pt-BR" finds pt.po; English (no catalog) shows the stack as it
 * is; localizedText gives a script the text with {1}, {2}... in the language's order.
 */
public class StackLanguagesTest {
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}
	static void equal(String expected,String actual,String what){check(expected.equals(actual),what+" (expected ["+expected+"], got ["+actual+"])");}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}

	static void add(OCardBase owner,OObject part){
		owner.partsList.add(part);
		if(part instanceof OButton)owner.btnList.add((OButton)part);else owner.fldList.add((OField)part);
	}

	static String run(OObject target,String script) throws Exception {
		MemoryData m=new MemoryData();m.treeset=new TreeSet<>();m.nameList=new ArrayList<>();m.valueList=new ArrayList<>();
		Method ex=TTalk.class.getDeclaredMethod("doScript",OObject.class,OObject.class,String.class,String.class,MemoryData.class,String[].class,int.class);
		ex.setAccessible(true);
		return ((Result)ex.invoke(TTalk.talk,target,target,"test",script,m,new String[0],1)).theResult;
	}

	static void run() throws Exception {
		File dir=Files.createTempDirectory("hz-stack-languages").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());
		Method init=TTalk.class.getDeclaredMethod("init");init.setAccessible(true);TTalk.talk=new TTalk();init.invoke(TTalk.talk);

		File folder=new File(dir,"Tour.hzb");
		File languages=new File(folder,"Languages");
		check(languages.mkdirs(),"stack folder with a Languages folder made");
		Files.writeString(new File(languages,"fr.po").toPath(),String.join("\n",
			"# fr of Tour","msgid \"\"","msgstr \"\"","\"Content-Type: text/plain; charset=UTF-8\\n\"","",
			"msgid \"Start\"","msgstr \"Démarrer\"","",
			"msgid \"Red\"","msgstr \"Rouge\"","",
			"msgid \"Welcome aboard\"","msgstr \"Bienvenue à bord\"","",
			"msgid \"Indented line\"","msgstr \"Ligne en retrait\"","",
			"msgid \"Apple\\t120\"","msgstr \"Pomme\\t120\"","",
			"msgid \"Pear\"","msgstr \"Poire\"","",
			"msgid \"Item,Price\"","msgstr \"Article,Prix\"","",
			"msgid \"Shall we sail?\"","msgstr \"On met les voiles ?\"","",
			"msgid \"Not Yet\"","msgstr \"Pas encore\"","",
			"#, fuzzy","msgid \"Blue\"","msgstr \"Bleu\"","",
			"msgid \"{1} of {2} done\"","msgstr \"{2} : {1} faits\"","",
			"msgid \"Bat {1}\"","msgstr \"Chauve-souris {1}\"","",
			"msgid \"{1} attacks!\"","msgstr \"{1} attaque !\"","",
			"msgid \"[{1}]\"","msgstr \"[{1}]\"",""),StandardCharsets.UTF_8);
		Files.writeString(new File(languages,"pt.po").toPath(),String.join("\n",
			"msgid \"\"","msgstr \"\"","",
			"msgid \"Start\"","msgstr \"Iniciar\"",""),StandardCharsets.UTF_8);

		OStack stack=new OStack(null);
		stack.scriptList=new ArrayList<String>();
		stack.file=new File(folder,"_stack.xml");stack.path=stack.file.getPath();
		OCard card=new OCard(stack);
		card.id=1;
		card.bg=new OBackground(stack);
		card.bg.id=card.bgid=10;
		stack.bgCacheList.add(card.bg);
		stack.AddNewCard(card.id);
		OButton start=new OButton(card,2);start.name="Start";add(card,start);
		OButton popup=new OButton(card,3);popup.name="Colour";popup.style=8;popup.setText("Red\nBlue");add(card,popup);
		OField body=new OField(card,4);add(card,body);
		body.setText("Welcome aboard\n\tIndented line\nWhat the user typed");
		OField table=new OField(card,5);table.tableStyle=true;table.columnNames="Item,Price";add(card,table);
		table.setText("Apple\t120\nPear\t90");
		XMLwrite.writeOnce(stack);
		check(new File(folder,"_stack.xml").isFile(),"stack written");

		PCARD.language="fr";
		check(StackLanguages.has(stack),"French: the stack has a catalog");
		// the browser page's "Original" (hz.stack.languages=off): the stack as it is
		System.setProperty("hz.stack.languages","off");
		try{
			check(!StackLanguages.has(stack),"Original: no catalog used");
			equal("Start",StackTranslation.buttonName(start,start.name),"Original: the button's own name");
		}finally{System.clearProperty("hz.stack.languages");}
		equal("Démarrer",StackTranslation.buttonName(start,start.name),"a button shows its translated name");
		equal("Start",start.name,"its name stays (scripts find button \"Start\")");
		equal("Rouge",StackTranslation.popupItem(popup,"Red"),"a pop-up choice is translated");
		equal("Blue",StackTranslation.popupItem(popup,"Blue"),"a fuzzy entry is not used");
		StackTranslation.Shown shown=StackTranslation.field(body,body.getText());
		check(shown!=null,"the field has translated lines");
		equal("Bienvenue à bord\n\tLigne en retrait\nWhat the user typed",shown.text,"lines translated, the indent kept, other text as it is");
		equal("Welcome aboard\n\tIndented line\nWhat the user typed",body.getText(),"the field's own text stays");
		equal("Poire",StackTranslation.cell(table,"Pear"),"a table cell");
		equal("Pomme\t120",StackTranslation.cell(table,"Apple\t120"),"a table row as a whole");
		equal("Article,Prix",StackTranslation.cell(table,table.columnNames),"the column names as a whole");
		equal("Item,Price",table.columnNames,"the column names stay");
		StackTranslation.Dialog dialog=new StackTranslation.Dialog(stack);
		equal("On met les voiles ?",dialog.prompt("Shall we sail?"),"an answer prompt");
		equal("Pas encore",dialog.button("Not Yet"),"an answer button");
		equal("Démarrer",StackTranslation.dialogText(stack,"Start"),"a dialog title");

		equal("Démarrer",StackLanguages.localizedText(stack,"Start",new String[0]),"localizedText");
		equal("Ships : 3 faits",StackLanguages.localizedText(stack,"{1} of {2} done",new String[]{"3","Ships"}),"localizedText puts the values in the language's order");
		equal("Rouge\nUnknown",StackLanguages.localizedText(stack,"Red\nUnknown",null),"localizedText translates line by line");
		// a line put together at run time: the template's values have their own translations, two levels deep
		equal("Rouge attaque !",StackLanguages.lookup(stack,"Red attacks!"),"a value with a translation is translated");
		equal("Chauve-souris A attaque !",StackLanguages.lookup(stack,"Bat A attacks!"),"a value made by another template");
		equal("Nobody attaque !",StackLanguages.lookup(stack,"Nobody attacks!"),"a value without one stays");
		equal("[Chauve-souris B attaque !]",StackLanguages.lookup(stack,"[Bat B attacks!]"),"two levels deep");
		equal("　Chauve-souris C",StackLanguages.lookup(stack,"　Bat C"),"an indent of ideographic spaces is kept");
		equal("Not in the catalog 7",StackLanguages.localizedText(stack,"Not in the catalog {1}",new String[]{"7"}),"a text without translation, values put in");
		// the HyperTalk function (no stack here: the text itself)
		equal("3 of Ships done",run(null,"return localizedText(\"{1} of {2} done\", 3, \"Ships\")"),"localizedText from HyperTalk");
		try{run(null,"return localizedText()");check(false,"localizedText without a text is refused");}
		catch(java.lang.reflect.InvocationTargetException e){check(e.getCause() instanceof xTalkException,"localizedText without a text is refused");}

		// the displayLanguage: the tag of the language in use (not `the language`, HyperCard's script language)
		equal("fr",run(null,"return the displayLanguage"),"the displayLanguage in French");
		equal("English",run(null,"return the language"),"the language stays HyperCard's script language");

		PCARD.language="pt-BR";
		equal("pt-BR",run(null,"return the displayLanguage"),"the displayLanguage keeps the region");
		equal("Iniciar",StackTranslation.buttonName(start,start.name),"pt-BR finds pt.po");
		equal("Red",StackTranslation.popupItem(popup,"Red"),"what pt.po lacks stays");

		PCARD.language="en";
		equal("en",run(null,"return displayLanguage()"),"displayLanguage() as a call");
		PCARD.language="Japanese"; // an older setting's language name
		equal("ja",run(null,"return the displayLanguage"),"an older language name gives its tag");
		PCARD.language="en";
		check(!StackLanguages.has(stack),"English: no catalog");
		equal("Start",StackTranslation.buttonName(start,start.name),"English shows the stack as it is");
		check(StackTranslation.field(body,body.getText())==null,"no field line translated");
		equal("1 of 2 done",StackLanguages.localizedText(stack,"{1} of {2} done",new String[]{"1","2"}),"localizedText in English");

		OStack unsaved=new OStack(null);
		check(StackLanguages.entries(unsaved).isEmpty(),"a stack not saved yet has no catalogs");
	}
}
