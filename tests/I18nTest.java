import java.io.File;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The user interface languages (International, lang/*.po): the catalogs are well formed (no text twice, the values put in a
 * text kept by its translations), a language is found from its file alone (a catalog in the user's Languages folder),
 * regional catalogs fall back to their language, older settings ("Japanese") still work, and {0}... are replaced.
 * Headless; reads only lang/ and a temporary state folder.
 */
public class I18nTest {
	private static void check(boolean condition, String message){ if(!condition) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		File state = Files.createTempDirectory("hz-i18n").toFile();
		System.setProperty("hz.state.dir", state.getAbsolutePath());
		try{
			catalogsAreWellFormed();
			languages();
			shippedLanguages();
			scriptErrors();
			errorHelp();
			userCatalogs(state);
			templateIsUpToDate();
			System.out.println("I18nTest passed");
		}finally{
			deleteTree(state);
		}
	}

	/** Every shipped language is discoverable, complete and keeps executable examples unchanged. */
	static void shippedLanguages() throws Exception {
		String[] tags = {"es", "zh-Hans", "zh-Hant", "fr", "de", "pt", "ko", "it"};
		String[] fileMenus = {"Archivo", "文件", "檔案", "Fichier", "Datei", "Arquivo", "파일", "File"};
		International.Catalog reference;
		try(java.io.Reader reader = Files.newBufferedReader(new File("lang/ja.po").toPath(), StandardCharsets.UTF_8)){
			reference = International.Catalog.read(reader);
		}
		Pattern codeLine = Pattern.compile("(?m)^    .+$");
		for(int i=0; i<tags.length; i++){
			String tag = tags[i];
			check(International.availableLanguages().contains(tag), "shipped language appears in Settings: "+tag);
			International intl = new International(tag);
			check(fileMenus[i].equals(intl.getText("File")), tag+": File menu: "+intl.getText("File"));
			International.Catalog catalog;
			try(java.io.Reader reader = Files.newBufferedReader(new File("lang", tag+".po").toPath(), StandardCharsets.UTF_8)){
				catalog = International.Catalog.read(reader);
			}
			check(catalog.entries.keySet().equals(reference.entries.keySet()), tag+": all Japanese catalog entries are translated");
			String conditional = intl.getDialogText("An if statement requires then");
			check(conditional.contains("if") && conditional.contains("then"), tag+": script keywords in errors: "+conditional);
			String booleanError = intl.getDialogText("The condition for {0} requires true or false: {1}");
			check(booleanError.contains("true") && booleanError.contains("false"), tag+": boolean literals in errors: "+booleanError);
			for(String key: reference.entries.keySet()){
				if(!key.startsWith("help\u0004")) continue;
				Matcher lines = codeLine.matcher(key.substring(5));
				while(lines.find()) check(catalog.entries.get(key).contains(lines.group()), tag+": a help code example was changed: "+lines.group());
			}
		}
		java.util.Locale saved = java.util.Locale.getDefault();
		try{
			String[][] cases = {{"zh-CN", "zh-Hans"}, {"zh-SG", "zh-Hans"}, {"zh-TW", "zh-Hant"},
				{"zh-HK", "zh-Hant"}, {"zh-MO", "zh-Hant"}, {"zh-Hans-HK", "zh-Hans"}, {"zh-Hant-CN", "zh-Hant"}, {"zh", "zh-Hans"},
				{"fr-CA", "fr"}, {"pt-BR", "pt"}, {"en-US", "en"}};
			for(String[] c: cases){
				java.util.Locale.setDefault(java.util.Locale.forLanguageTag(c[0]));
				check(c[1].equals(International.defaultLanguage()), "OS language "+c[0]+": "+International.defaultLanguage());
				check(c[1].equals(International.chosenLanguage(c[0])), "saved/override language "+c[0]);
				check(new International(c[0]).getText("File").equals(new International(c[1]).getText("File")), "regional catalog lookup "+c[0]);
			}
		}finally{ java.util.Locale.setDefault(saved); }
	}

	/** Actual runtime errors, reordered arguments and interpreter decisions in a file-only third language. */
	static void scriptErrors() throws Exception {
		String savedLanguage = PCARD.language;
		TTalk savedTalk = TTalk.talk;
		TTalk.talk = new TTalk();
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		init.invoke(TTalk.talk);
		File fixture = new File(International.Catalog.userFolder(), "qaa.po");
		fixture.getParentFile().mkdirs();
		Files.writeString(fixture.toPath(), String.join("\n",
			"msgid \"\"", "msgstr \"\"", "\"Language: qaa\\n\"", "",
			"msgid \"A number is required here\"", "msgstr \"Un nombre est requis\"", "",
			"msgid \"Array index must be an integer of at least 1: {0}\"",
			"msgstr \"Indice invalide : {0}\"", "",
			"msgid \"No card with id {0}\"", "msgstr \"Carte introuvable : {0}\"", "",
			"msgid \"Invalid value for property {1} of {0}\"",
			"msgstr \"Propriété {1} invalide pour {0}\"", ""), StandardCharsets.UTF_8);
		International.Catalog.forgetLoaded();
		try{
			for(String language: List.of("en", "ja", "qaa", "qaa-CA")){
				PCARD.language = language;
				String expected = language.startsWith("qaa") ? "Indice invalide : zero" :
					language.equals("ja") ? "配列の添字には1以上の整数が必要です: zero" :
					"Array index must be an integer of at least 1: zero";
				try{ TalkCollection.arrayIndex("zero"); throw new AssertionError("invalid index accepted"); }
				catch(xTalkException e){ check(expected.equals(e.getMessage()), language+": "+e.getMessage()); }
				xTalkException numeric = new xTalkException("A number is required here");
				check(numeric.isNumericError() && new xTalkException(numeric).isNumericError(), language+": numeric error identity");
				check(new xTalkException(numeric).getMessage().equals(numeric.getMessage()), "propagation keeps the translation");
				String dialog = TTalk.scriptErrorText(numeric.getMessage(), "put 1 + abc into x", -1, null);
				check(dialog.contains(numeric.getMessage()) && dialog.contains("put 1 + abc into x"), language+": dialog includes details");
				xTalkException missing = new xTalkException("No card with id {0}", 42);
				check(missing.isMissingObject() && missing.sourceMessage().equals("No card with id 42"), "missing object identity");
				check(!new xTalkException("Cannot understand {0}", "number / ありません").isMissingObject(), "values do not identify errors");
				MemoryData memory = new MemoryData();
				memory.treeset = new java.util.TreeSet<>();
				memory.nameList = new java.util.ArrayList<>();
				memory.valueList = new java.util.ArrayList<>();
				check("9+-".equals(TTalk.evaluateValueText("value(\"9+-\")", memory, null, null)), language+": value of incomplete expression");
				try{
					TTalk.evaluateValueText("value(\"abc+1\")", memory, null, null);
					throw new AssertionError(language+": nonnumeric arithmetic was accepted");
				}catch(xTalkException e){ check(e.isNumericError(), language+": arithmetic retains its error identity"); }
				try{ TalkJson.parse("{"); throw new AssertionError("invalid JSON accepted"); }
				catch(xTalkException e){
					check(language.equals("ja") ? e.getMessage().contains("キーには文字列が必要です") :
						e.getMessage().contains("A key must be a string"), language+": JSON detail fallback: "+e.getMessage());
				}
			}
			PCARD.language = "qaa";
			check("Propriété width invalide pour Panel".equals(new xTalkException(
				"Invalid value for property {1} of {0}", "Panel", "width").getMessage()), "translated argument order");
			check(new xTalkException(new Exception((String)null)).getMessage()==null, "a Java exception can have no message");
		}finally{
			PCARD.language = savedLanguage;
			TTalk.talk = savedTalk;
			fixture.delete();
			International.Catalog.forgetLoaded();
		}
	}

	/** Beginner help for errors (ErrorHelp): plain Japanese for every entry, near-name suggestions, the dialog's layout,
	 *  and the Script Editor's problems. */
	static void errorHelp() throws Exception {
		String savedLanguage = PCARD.language;
		TTalk savedTalk = TTalk.talk;
		TTalk.talk = new TTalk();
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		init.invoke(TTalk.talk);
		try{
			check("go".equals(ErrorHelp.closest("gto", List.of("go", "get", "put"))), "gto → go");
			check("answer".equals(ErrorHelp.closest("ANSWR", List.of("answer", "ask"))), "answr → answer");
			check("visual".equals(ErrorHelp.closest("visaul", List.of("visual", "put"))), "swapped letters");
			check(ErrorHelp.closest("xyzzy", List.of("go", "put", "answer"))==null, "no near name");
			check(ErrorHelp.closest("go", List.of("go"))==null, "a known name is no typo");
			check(ErrorHelp.of("No such thing")==null, "errors without help keep their message");
			Pattern placeholder = Pattern.compile("\\{\\d+\\}");
			for(String language: List.of("en", "ja")){
				PCARD.language = language;
				International.Catalog.forgetLoaded();
				for(String template: ErrorHelp.templates()){
					for(Object[] args : new Object[][]{ {"x"}, {"x", "y"}, {"x", "y", "z"} }){
					ErrorHelp.Help h = ErrorHelp.of(template, args);
					check(h!=null && h.what!=null && !h.what.isEmpty() && h.fix!=null, language+": help for "+template);
					check(!placeholder.matcher(h.what).find() && !placeholder.matcher(h.fix).find(), language+": unfilled {n}: "+h.oneLine());
					if(language.equals("ja")){
						check(!h.what.matches("(?s).*[A-Za-z]{4,} [a-z]{3,} [a-z]{3,}.*") || h.what.contains("HyperTalk"), "ja: an English sentence left: "+h.what);
						check(h.what.length()<=45, "ja: what is one short sentence: "+h.what);
						for(String term: List.of("コンテナ", "演算子", "引数", "ハンドラ", "XCMD", "XFCN", "不正", "無効"))
							check(!h.oneLine().contains(term), "ja: no jargon ("+term+"): "+h.oneLine());
					}
					}
				}
			}
			PCARD.language = "ja";
			International.Catalog.forgetLoaded();
			ErrorHelp.Help put = ErrorHelp.of("put needs a value before into.");
			check("put と into の間に、入れるものがありません。".equals(put.what), "ja what: "+put.what);
			ErrorHelp.Help gto = ErrorHelp.runtimeHelp(new xTalkException("Cannot interpret {0}", "gto"));
			check(gto.fix.startsWith("「go」のつもりですか?"), "runtime suggestion: "+gto.fix);
			xTalkException numeric = new xTalkException("A number is required here");
			String dialog = TTalk.scriptErrorText(numeric.getMessage(), ErrorHelp.runtimeHelp(numeric), "put 1 + abc into x", -1, null);
			check(dialog.startsWith("ここには数が必要です") && dialog.contains("\n\n    put 1 + abc into x") &&
				dialog.contains("直し方: 値の中身を確かめましょう。\n前の行で") && dialog.contains("(例: answer x)。\n") && dialog.endsWith("("+numeric.getMessage()+")"), "dialog layout: "+dialog);
			check(TTalk.scriptErrorText(numeric.getMessage(), null, "x", -1, null).startsWith(International.t("Script Error")+": "), "no help: as before");
			ScriptLint.Names names = new ScriptLint.Names();
			ScriptArea.ScriptDiagnostic typo = null, op = null;
			for(ScriptArea.ScriptDiagnostic d : ScriptArea.analyzeScript("on mouseUp\n  answr \"hi\"\n  put 1 & into x\nend mouseUp", names)){
				if(d.line==1) typo = d;
				if(d.line==2) op = d;
			}
			check(typo!=null && typo.warning && typo.message().equals("「answr」という命令は、このスタックにも HyperZebraTalk にもありません。")
				&& "「answer」のつもりですか?".equals(typo.fix()), "lint typo: "+(typo==null ? null : typo.messageWithFix()));
			check(op!=null && !op.warning && op.messageWithFix().contains("\n直し方: "), "lint fix line: "+(op==null ? null : op.messageWithFix()));
			check(typo.english.contains("(typo?)"), "the English identity of a problem is unchanged");
			ScriptArea.ScriptDiagnostic noEndIf = ScriptArea.analyzeScript("on mouseUp\n  if x > 1 then\n    beep\nend mouseUp", names).get(0);
			check("この if に end if がありません。".equals(noEndIf.message()) && noEndIf.fix().contains("end if"), "if without end if: "+noEndIf.messageWithFix());
			ScriptArea.ScriptDiagnostic noEnd = ScriptArea.analyzeScript("on mouseUp\n  beep", names).get(0);
			check(noEnd.message().startsWith("on ") && noEnd.message().endsWith("がありません。"), "on without end: "+noEnd.messageWithFix());
			ErrorHelp.Help property = ErrorHelp.runtimeHelp(new xTalkException("Cannot understand property {1} of {0}", "card button 1", "visibel"));
			check(property.what.contains("「visibel」") && "「visible」のつもりですか?".equals(property.fix), "property suggestion: "+property.oneLine());
			ErrorHelp.Help menuItem = ErrorHelp.of("No such menu item: {0}", "Open Stak");
			check(menuItem.what.equals("「Open Stak」というメニュー項目はありません。"), "menu item: "+menuItem.what);
			check(ErrorHelp.templates().size()>=466, "help for the first 110 groups: "+ErrorHelp.templates().size());
			check(ErrorHelp.of("marked can only be set on cards").what.equals("marked はカードにしか設定できません。"), "marked");
			check(ErrorHelp.of("Invalid JSON (position {0}): {1}", "12", "missing comma").what.equals("JSON の文字の 12 文字目あたりに誤りがあります(missing comma)。"), "JSON");
			check(ErrorHelp.of("Behavior {0} is still used by {1}", "Drag", "button 1").what.equals("ビヘイビア「Drag」は、まだ button 1 が使っています。"), "behavior");
			check(ErrorHelp.of("Cannot set enabled on a field (use lockText)").fix.startsWith("文字を固定するには lockText"), "enabled on field");
			check(ErrorHelp.of("Missing closing bracket in collection").what.equals("[ か { が閉じていません。"), "collection");
			check(ErrorHelp.of("functionKey must be between 1 and 15: {0}", "20").what.equals("ファンクションキー 20 はありません。1〜15 を使います。"), "functionKey");
			check(ErrorHelp.of("Cannot understand read from file").what.equals("read で読むファイルの名前がありません。"), "reused read text");
			check(ErrorHelp.of("The number of menuMessages ({0}) differs from the number of menu items ({1})", "2", "3").what.equals("メニュー項目は 3 個ですが、menuMessages は 2 個です。"), "menuMessages order");
			check(ErrorHelp.of("lockText can only be set on fields").what.equals("lockText はフィールドにしか設定できません。"), "field-only property");
			check(ErrorHelp.of("textSize can only be set on buttons or fields").fix.equals("ボタンかフィールドに対して使います: set the textSize of field 1 to …"), "button-or-field property");
			check(ErrorHelp.of("Cannot set right on this object").what.equals("これの right は変えられません。"), "set right");
			check(ErrorHelp.of("Missing search text for find").fix.equals("探す文字を \"\" で囲んで書きます: find \"りんご\""), "find");
			check(ErrorHelp.of("A card cannot be used as a container").fix.endsWith("put x into field 1 of card 2"), "card container");
			check(ErrorHelp.of("Cannot understand answer").fix.equals("例: answer \"こんにちは\" with \"OK\""), "answer");
			check(ErrorHelp.of("Cannot find end repeat").what.equals("この repeat に end repeat がありません。"), "runtime end repeat");
			check(ErrorHelp.of("Cannot compare nonnumeric values: {0} and {1}", "abc", "5").what.equals("「abc」と「5」は数として比べられません。"), "compare");
			check(ErrorHelp.of("Variable name must start with a letter: {0}", "1score").what.equals("変数名「1score」が英字で始まっていません。"), "variable name");
			check(ErrorHelp.of("Cannot identify the card for {0}", "mark").fix.endsWith("mark card 3"), "card for mark");
			check(ErrorHelp.of("Cannot understand edit of").what.equals("of の後に何もありません。"), "reused text");
			check(ErrorHelp.of("This stack's scripts cannot be viewed (cantPeek)").fix.contains("「スタック保護」"), "cantPeek");
			check(ErrorHelp.of("Cannot find end if").what.equals("この if に end if がありません。"), "runtime end if");
			check(ErrorHelp.of("Missing to").fix.endsWith("drag from 10,10 to 100,100"), "drag");
			check(ErrorHelp.of("No such tool: \"{0}\"", "pencl").what.equals("「pencl」という道具はありません。"), "tool");
			check(ErrorHelp.of("The repeat count is not a number: {0}", "abc").what.equals("繰り返す回数「abc」が数ではありません。"), "repeat count");
			check(ErrorHelp.of("A rectangle is required here").fix.endsWith("10,10,110,40"), "rect");
			check(ErrorHelp.of("Invalid {0} operator", "*").what.equals("「*」の後に何もありません。"), "operator");
			check(ErrorHelp.of("There is no panel named {0}", "Score").fix.endsWith("create panel \"Score\""), "panel");
			ScriptArea.ScriptDiagnostic add = ScriptArea.analyzeScript("on mouseUp\n  add 1\nend mouseUp", names).get(0);
			check(add.message().equals("add には、to と足す先が必要です。") && add.fix().equals("例: add 1 to total"), "add: "+add.messageWithFix());
			ScriptArea.ScriptDiagnostic global = ScriptArea.analyzeScript("on mouseUp\n  global score lives\nend mouseUp", names).get(0);
			check(global.message().equals("global の後の名前は、コンマで区切ります。"), "global: "+global.messageWithFix());
			check(ErrorHelp.of("Cannot understand go").fix.contains("go to next card"), "go");
			check(ErrorHelp.of("and requires boolean values (true/false)").what.equals("and は true か false にだけ使えます。"), "and");
			ScriptArea.ScriptDiagnostic exit = ScriptArea.analyzeScript("on mouseUp\n  exit\nend mouseUp", names).get(0);
			check(exit.message().equals("exit の後に、何から抜けるかが書かれていません。") && exit.fix().endsWith("exit mouseup / exit to HyperCard"),
				"exit: "+exit.messageWithFix());
			ScriptArea.ScriptDiagnostic outside = ScriptArea.analyzeScript("on mouseUp\n  next repeat\nend mouseUp", names).get(0);
			check(outside.message().equals("next repeat が repeat の中にありません。"), "next repeat outside: "+outside.messageWithFix());
			ErrorHelp.Help color = ErrorHelp.of("Color must be specified as r,g,b");
			check(color.fix.contains("255,0,0"), "color: "+color.oneLine());
		}finally{
			PCARD.language = savedLanguage;
			TTalk.talk = savedTalk;
			International.Catalog.forgetLoaded();
		}
	}

	/** Every lang/*.po: readable, its Language header the file's name, no msgid twice in a context, placeholders kept. */
	static void catalogsAreWellFormed() throws Exception {
		File[] files = new File("lang").listFiles((d, n) -> n.endsWith(".po"));
		check(files!=null && files.length>0, "there are catalogs in lang/");
		//possessive: one step per run of plain characters, not per character (a long msgid overflowed the regex stack now and then)
		Pattern entry = Pattern.compile("(?m)^(?:msgctxt (\"(?:[^\"\\\\]++|\\\\.)*+\")\\n)?msgid (\"(?:[^\"\\\\]++|\\\\.)*+\"(?:\\n\"(?:[^\"\\\\]++|\\\\.)*+\")*)");
		Pattern placeholder = Pattern.compile("\\{\\d+\\}|%\\d|%[sd]");
		for(File f: files){
			String text = Files.readString(f.toPath(), StandardCharsets.UTF_8);
			International.Catalog c = International.Catalog.read(new StringReader(text));
			String tag = f.getName().substring(0, f.getName().length()-3);
			check(tag.equals(c.header.get("Language")), f+": the Language header is "+c.header.get("Language"));
			check(tag.equals(International.normalize(tag)), f+": the name is a language tag");
			Set<String> seen = new HashSet<String>();
			Matcher m = entry.matcher(text);
			while(m.find()){
				String key = (m.group(1)==null ? "" : m.group(1))+"\u0004"+m.group(2);
				check(seen.add(key), f+": a text is there twice: "+m.group(2));
			}
			for(java.util.Map.Entry<String,String> e: c.entries.entrySet()){
				Matcher p = placeholder.matcher(e.getKey().substring(e.getKey().indexOf('\u0004')+1));
				while(p.find()) check(e.getValue().contains(p.group()), f+": "+p.group()+" is missing in the translation of \""+e.getKey()+"\": "+e.getValue());
			}
		}
	}

	static void languages() throws Exception {
		List<String> available = International.availableLanguages();
		check(available.get(0).equals("en") && available.contains("ja"), "English first, Japanese there: "+available);
		check("ja".equals(International.normalize("Japanese")) && "en".equals(International.normalize("English")), "older settings");
		check("ja".equals(International.normalize("日本語")) && "pt-BR".equals(International.normalize("pt_BR")), "names and tags");
		check(International.normalize("")==null && International.normalize(null)==null, "no language");
		check("ja".equals(International.chosenLanguage("Japanese")), "a saved older setting is kept");
		check(International.sameLanguage("Japanese", "ja") && International.sameLanguage("pt-BR", "pt") && !International.sameLanguage("en", "ja"), "same language");
		check("Japanese".equals(International.englishName("ja")) && "English".equals(International.englishName("en")), "the systemLang names stay as before");
		check("日本語".equals(International.displayName("ja")) && "English".equals(International.displayName("en")), "pop-up names: "+International.displayName("ja"));
		check(List.of("zh-Hant-TW", "zh-Hant", "zh").equals(International.fallbackChain("zh-Hant-TW")), "fallback chain");

		International ja = new International("Japanese"), en = new International("en");
		check("ja".equals(ja.tag()), "an older name gives the tag");
		check("ファイル".equals(ja.getText("File")) && "File".equals(ja.getEngText("ファイル")), "menus: "+ja.getText("File"));
		check("File".equals(en.getText("File")) && "Cancel".equals(en.getDialogText("Cancel")), "English is the text itself");
		check("No such text".equals(ja.getDialogText("No such text")), "an untranslated text is shown in English");
		//同じ英語でも文脈が違えば別の訳(メニューの「消去」とダイアログの "delete")
		check(!ja.getText("Delete").equals(ja.getDialogText("Delete")), "contexts keep the same English apart");
		check("a 1 b two {x} {5} {".equals(International.format("a {0} b {1} {x} {5} {", 1, "two")), "placeholders");
		check("{0}".equals(International.format("{0}")), "no arguments: nothing replaced");
		boolean refused = false;
		try{ new International("?"); }catch(Exception e){ refused = true; }
		check(refused, "not a language");
	}

	/** A catalog in the user's Languages folder adds a language (with its regional form) and can replace built-in texts. */
	static void userCatalogs(File state) throws Exception {
		File folder = International.Catalog.userFolder();
		check(folder.getAbsolutePath().startsWith(state.getAbsolutePath()), "the user's folder is in the state folder: "+folder);
		folder.mkdirs();
		Files.writeString(new File(folder, "qaa.po").toPath(), String.join("\n",
			"msgid \"\"", "msgstr \"\"", "\"Language: qaa\\n\"", "\"X-Language-Name: Test language\\n\"", "",
			"# a comment", "msgctxt \"menu\"", "msgid \"File\"", "msgstr \"Fichier\"", "",
			"msgid \"Open \\\"{0}\\\"\"", "msgstr \"\"", "\"Ouvrir \"", "\"« {0} »\"", "",
			"#, fuzzy", "msgid \"Cancel\"", "msgstr \"Annulé\"", "",
			"msgid \"Untranslated\"", "msgstr \"\"", ""), StandardCharsets.UTF_8);
		Files.writeString(new File(folder, "qaa-CA.po").toPath(), String.join("\n",
			"msgid \"\"", "msgstr \"\"", "\"Language: qaa-CA\\n\"", "",
			"msgctxt \"menu\"", "msgid \"Edit\"", "msgstr \"Édition (CA)\"", ""), StandardCharsets.UTF_8);
		Files.writeString(new File(folder, "ja.po").toPath(), String.join("\n",
			"msgctxt \"menu\"", "msgid \"File\"", "msgstr \"ふぁいる\"", ""), StandardCharsets.UTF_8);
		International.Catalog.forgetLoaded();
		List<String> available = International.availableLanguages();
		check(available.contains("qaa") && available.contains("qaa-CA"), "a private-use file is enough for a language: "+available);
		International fixture = new International("qaa");
		check("Fichier".equals(fixture.getText("File")) && "File".equals(fixture.getEngText("Fichier")), "the user's catalog");
		check("Ouvrir « {0} »".equals(fixture.getDialogText("Open \"{0}\"")), "continued strings and escapes: "+fixture.getDialogText("Open \"{0}\""));
		check("Cancel".equals(fixture.getDialogText("Cancel")), "fuzzy entries are not used");
		check("Untranslated".equals(fixture.getDialogText("Untranslated")), "an empty translation is English");
		check("Test language".equals(International.displayName("qaa")), "pop-up name of a new language: "+International.displayName("qaa"));
		International ca = new International("qaa_CA");
		check("Édition (CA)".equals(ca.getText("Edit")) && "Fichier".equals(ca.getText("File")), "a regional catalog falls back to its language");
		International ja = new International("ja");
		check("ふぁいる".equals(ja.getText("File")) && "編集".equals(ja.getText("Edit")), "the user's catalog replaces single built-in texts");
		check("qaa".equals(International.chosenLanguage("qaa")) && !"qzz".equals(International.chosenLanguage("qzz")), "a saved language without a catalog is not kept");
		International.Catalog.forgetLoaded();
	}

	/** lang/HyperZebra.pot is what tools/i18n/i18n.sh pot makes now (test.sh compiles the tool; skipped without it). */
	static void templateIsUpToDate() throws Exception {
		Class<?> tool;
		try{ tool = Class.forName("I18nTool"); }catch(ClassNotFoundException e){ TestSkip.part("I18nTool not compiled: the template is not checked"); return; }
		java.lang.reflect.Method template = tool.getDeclaredMethod("template");
		template.setAccessible(true);
		String now = (String)template.invoke(null);
		String saved = Files.readString(new File("lang/HyperZebra.pot").toPath(), StandardCharsets.UTF_8);
		check(now.equals(saved), "lang/HyperZebra.pot is out of date: run tools/i18n/i18n.sh pot");
	}

	static void deleteTree(File f){
		File[] children = f.listFiles();
		if(children!=null) for(File c: children) deleteTree(c);
		f.delete();
	}
}
