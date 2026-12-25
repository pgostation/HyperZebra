import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the user interface catalogs (lang/*.po, see lang/README.md and International) up to date. Run from the project
 * folder with tools/i18n/i18n.sh (it builds HyperZebra and this tool first):
 *
 * <pre>
 *   i18n.sh pot             writes lang/HyperZebra.pot, the template: every English text to translate
 *   i18n.sh update fr       makes or updates lang/fr.po from the template (keeps the translations; new texts come in
 *                           empty, texts no longer used move to the end as #~ entries)
 *   i18n.sh status          for each catalog: how much is translated, and mistakes ({0} missing in a translation...)
 * </pre>
 *
 * The texts of the template are those of the Japanese catalog (HyperZebra's developers keep it complete: a new text gets
 * its Japanese when it is written) and the literal texts the sources pass to intl.getText / getToolText (context "menu"; also
 * through the core's HZ.intl()),
 * intl.getDialogText, International.t, International.tc and new xTalkException. Texts passed through a class's own helper
 * (text("...")) are only found through the Japanese catalog.
 */
public class I18nTool {
	static final File LANG = new File("lang");
	static final File TEMPLATE = new File(LANG, "HyperZebra.pot");
	/** The catalog the template is made from. */
	static final String REFERENCE = "ja";

	public static void main(String[] args) throws Exception {
		if(args.length==0){ usage(); return; }
		switch(args[0]){
			case "pot": {
				String text = template();
				Files.writeString(TEMPLATE.toPath(), text, StandardCharsets.UTF_8);
				System.out.println("Wrote "+TEMPLATE+" ("+entries(text)+" texts)");
				break;
			}
			case "update": {
				if(args.length<2){ usage(); System.exit(2); }
				for(int i=1; i<args.length; i++) update(args[i]);
				break;
			}
			case "status": System.exit(status() ? 0 : 1); break;
			case "check-pot": {
				//テスト用: テンプレートが今のソースから作り直したものと同じか
				String now = template();
				String old = TEMPLATE.isFile() ? Files.readString(TEMPLATE.toPath(), StandardCharsets.UTF_8) : "";
				if(!now.equals(old)){ System.out.println(TEMPLATE+" is out of date: run tools/i18n/i18n.sh pot"); System.exit(1); }
				System.out.println(TEMPLATE+" is up to date");
				break;
			}
			default: usage(); System.exit(2);
		}
	}

	static void usage(){
		System.out.println("usage: i18n.sh pot | update <language tag>... | status | check-pot");
	}

	//---------------------------------------------------------------- 訳す文の一覧

	/** One text to translate: its context ("" for none), its English and where the sources use it. */
	static final class Text {
		final String context, english;
		final TreeSet<String> files = new TreeSet<String>();
		String comment;
		Text(String context, String english){ this.context = context; this.english = english; }
		String key(){ return International.Catalog.key(context, english); }
	}

	private static final String LITERAL = "\"((?:[^\"\\\\\\n]++|\\\\.)*+)\"";
	private static final Pattern MENU_CALL = Pattern.compile("intl\\s*(?:\\(\\s*\\))?\\s*\\.\\s*get(?:Tool)?Text\\(\\s*"+LITERAL+"\\s*\\)");
	private static final Pattern DIALOG_CALL = Pattern.compile("(?:intl\\s*(?:\\(\\s*\\))?\\s*\\.\\s*getDialogText|International\\s*\\.\\s*t|new\\s+xTalkException)\\(\\s*"+LITERAL+"\\s*[,)]");
	private static final Pattern CONTEXT_CALL = Pattern.compile("International\\s*\\.\\s*tc\\(\\s*"+LITERAL+"\\s*,\\s*"+LITERAL+"\\s*[,)]");
	private static final Pattern ANY_LITERAL = Pattern.compile(LITERAL);

	/** Every text: those of the reference catalog in its order, then those only the sources have (by file). */
	static Map<String,Text> texts() throws IOException{
		Map<String,Text> texts = new LinkedHashMap<String,Text>();
		File reference = new File(LANG, REFERENCE+".po");
		for(Map.Entry<String,String> e: readCatalog(reference, true).entries.entrySet()) add(texts, e.getKey());
		//ソースの文字列: 呼び出しで見つかる文と、カタログの文の出てくる場所
		Map<String,TreeSet<String>> literalFiles = new TreeMap<String,TreeSet<String>>();
		//src/ の下の分野ごとのフォルダ(src/README.md)を全部読む(Java 22用の src/ffm は除く)。並びはファイル名の順
		java.util.List<File> sources = new java.util.ArrayList<File>();
		java.nio.file.Path ffm = java.nio.file.Paths.get("src", "ffm");
		try(java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(java.nio.file.Paths.get("src"))){
			walk.filter(p -> p.toString().endsWith(".java") && !p.startsWith(ffm)).forEach(p -> sources.add(p.toFile()));
		}
		sources.sort(java.util.Comparator.comparing(File::getName));
		for(File f: sources){
			String src = Files.readString(f.toPath(), StandardCharsets.UTF_8);
			Matcher m = MENU_CALL.matcher(src);
			while(m.find()) add(texts, International.Catalog.key(International.MENU, unescape(m.group(1)))).files.add(f.getName());
			m = DIALOG_CALL.matcher(src);
			while(m.find()) add(texts, unescape(m.group(1))).files.add(f.getName());
			m = CONTEXT_CALL.matcher(src);
			while(m.find()) add(texts, International.Catalog.key(unescape(m.group(1)), unescape(m.group(2)))).files.add(f.getName());
			m = ANY_LITERAL.matcher(src);
			while(m.find()) literalFiles.computeIfAbsent(unescape(m.group(1)), k -> new TreeSet<String>()).add(f.getName());
		}
		for(Text t: texts.values()){
			TreeSet<String> files = literalFiles.get(t.english);
			if(files!=null && t.files.isEmpty()) t.files.addAll(files);
		}
		texts.values().removeIf(t -> t.english.isEmpty());
		return texts;
	}
	private static Text add(Map<String,Text> texts, String key){
		Text t = texts.get(key);
		if(t==null){
			int sep = key.indexOf(International.Catalog.CONTEXT_SEPARATOR);
			t = sep<0 ? new Text("", key) : new Text(key.substring(0, sep), key.substring(sep+1));
			texts.put(key, t);
		}
		return t;
	}

	/** A Java string literal's text. */
	static String unescape(String s){
		StringBuilder sb = new StringBuilder(s.length());
		for(int i=0; i<s.length(); i++){
			char c = s.charAt(i);
			if(c=='\\' && i+1<s.length()){
				char n = s.charAt(++i);
				switch(n){
					case 'n': sb.append('\n'); break;
					case 't': sb.append('\t'); break;
					case 'r': sb.append('\r'); break;
					case 'u': sb.append((char)Integer.parseInt(s.substring(i+1, i+5), 16)); i += 4; break;
					default: sb.append(n);
				}
			}
			else sb.append(c);
		}
		return sb.toString();
	}

	static String template() throws IOException{
		StringBuilder sb = new StringBuilder();
		sb.append("# HyperZebra user interface: the template of a translation.\n");
		sb.append("# Make a language with tools/i18n/i18n.sh update <tag> (or copy this file to lang/<tag>.po and set Language).\n");
		sb.append("# msgid is the English text shown; write its translation in msgstr. An empty msgstr is shown in English.\n");
		sb.append("# Keep {0}, {1}... and %1, %s, %d (the values put in the text) and \\n (line breaks); \"…\" closes a menu item that opens a dialog.\n");
		sb.append("# msgctxt \"menu\": menu items and tool names; no msgctxt: dialogs, panels and messages; \"help\": the help topics.\n");
		header(sb, "");
		for(Text t: texts().values()) entry(sb, t, "");
		return sb.toString();
	}

	private static void header(StringBuilder sb, String language){
		sb.append("msgid \"\"\nmsgstr \"\"\n");
		sb.append("\"Project-Id-Version: HyperZebra\\n\"\n");
		sb.append("\"Language: ").append(language).append("\\n\"\n");
		sb.append("\"MIME-Version: 1.0\\n\"\n");
		sb.append("\"Content-Type: text/plain; charset=UTF-8\\n\"\n");
		sb.append("\"Content-Transfer-Encoding: 8bit\\n\"\n\n");
	}

	private static void entry(StringBuilder sb, Text t, String translation){
		if(t.comment!=null) for(String c: t.comment.split("\n")) sb.append("#. ").append(c).append('\n');
		if(!t.files.isEmpty()) sb.append("#: ").append(String.join(" ", t.files)).append('\n');
		if(!t.context.isEmpty()) sb.append("msgctxt ").append(International.Catalog.quote(t.context)).append('\n');
		sb.append("msgid ").append(International.Catalog.quote(t.english)).append('\n');
		sb.append("msgstr ").append(International.Catalog.quote(translation)).append("\n\n");
	}

	private static int entries(String po){
		int n = 0, i = -1;
		while((i = po.indexOf("\nmsgid ", i+1))>=0) n++;
		return n-1; // the header
	}

	//---------------------------------------------------------------- 言語のカタログ

	static International.Catalog readCatalog(File f, boolean required) throws IOException{
		if(!f.isFile()){
			if(required) throw new IOException("There is no "+f);
			return new International.Catalog();
		}
		return International.Catalog.read(new StringReader(Files.readString(f.toPath(), StandardCharsets.UTF_8)));
	}

	/** Every entry of a .po file, translated or not (Catalog keeps only the translated ones): reads msgids itself. */
	static Map<String,String> allEntries(File f) throws IOException{
		Map<String,String> all = new LinkedHashMap<String,String>();
		if(!f.isFile()) return all;
		//未訳の項目を拾うため、空のmsgstrを仮の訳にした写しを読む
		String text = Files.readString(f.toPath(), StandardCharsets.UTF_8);
		StringBuilder marked = new StringBuilder();
		String[] lines = text.split("\n", -1);
		for(int i=0; i<lines.length; i++){
			String line = lines[i];
			if(line.startsWith("#~")) continue;
			boolean continued = i+1<lines.length && lines[i+1].trim().startsWith("\"");
			marked.append(line.trim().equals("msgstr \"\"") && !continued ? "msgstr \"\u0001\"" : line).append('\n');
		}
		International.Catalog c = International.Catalog.read(new StringReader(marked.toString()));
		for(Map.Entry<String,String> e: c.entries.entrySet()) all.put(e.getKey(), e.getValue());
		return all;
	}
	private static boolean untranslated(String value){ return value==null || value.equals("\u0001"); }

	static void update(String language) throws IOException{
		String tag = International.normalize(language);
		if(tag==null) throw new IOException("Not a language tag: "+language);
		if(tag.equals(International.SOURCE_LANGUAGE)){ System.out.println("English is the language of the texts themselves: it needs no catalog."); return; }
		File f = new File(LANG, tag+".po");
		Map<String,String> old = allEntries(f);
		Map<String,String> headerFields = readCatalog(f, false).header;
		StringBuilder sb = new StringBuilder();
		//ファイルの先頭のコメント(言語の説明)は残す
		if(f.isFile()){
			for(String line: Files.readString(f.toPath(), StandardCharsets.UTF_8).split("\n")){
				if(!line.startsWith("#")) break;
				sb.append(line).append('\n');
			}
		}
		else sb.append("# HyperZebra user interface: ").append(International.englishName(tag)).append(" (").append(International.displayName(tag)).append(")\n");
		header(sb, tag);
		if(headerFields.containsKey("X-Language-Name")){
			sb.setLength(sb.length()-1);
			sb.append("\"X-Language-Name: ").append(headerFields.get("X-Language-Name")).append("\\n\"\n\n");
		}
		int translated = 0, added = 0;
		Map<String,Text> texts = texts();
		for(Text t: texts.values()){
			String value = old.get(t.key());
			if(untranslated(value)){ value = ""; if(!old.containsKey(t.key())) added++; }
			else translated++;
			entry(sb, t, value);
		}
		int obsolete = 0;
		for(Map.Entry<String,String> e: old.entrySet()){
			if(texts.containsKey(e.getKey()) || untranslated(e.getValue())) continue;
			int sep = e.getKey().indexOf(International.Catalog.CONTEXT_SEPARATOR);
			if(obsolete++==0) sb.append("# Texts HyperZebra no longer shows (kept for their translations):\n\n");
			if(sep>=0) sb.append("#~ msgctxt ").append(International.Catalog.quote(e.getKey().substring(0, sep))).append('\n');
			sb.append(prefix("#~ msgid ", International.Catalog.quote(sep<0 ? e.getKey() : e.getKey().substring(sep+1))));
			sb.append(prefix("#~ msgstr ", International.Catalog.quote(e.getValue()))).append('\n');
		}
		Files.writeString(f.toPath(), sb.toString(), StandardCharsets.UTF_8);
		System.out.println("Wrote "+f+": "+translated+" of "+texts.size()+" texts translated, "+added+" new"+(obsolete>0 ? ", "+obsolete+" no longer used" : ""));
	}
	private static String prefix(String first, String quoted){
		StringBuilder sb = new StringBuilder();
		String[] lines = quoted.split("\n");
		for(int i=0; i<lines.length; i++) sb.append(i==0 ? first : "#~ ").append(lines[i]).append('\n');
		return sb.toString();
	}

	/** Prints the state of every catalog; false when one has a mistake. */
	static boolean status() throws IOException{
		Map<String,Text> texts = texts();
		boolean ok = true;
		File[] catalogs = LANG.listFiles((d, n) -> n.endsWith(".po"));
		if(catalogs==null) catalogs = new File[0];
		java.util.Arrays.sort(catalogs);
		for(File f: catalogs){
			String name = f.getName().substring(0, f.getName().length()-3);
			International.Catalog c = readCatalog(f, true);
			int translated = 0;
			List<String> problems = new ArrayList<String>();
			for(Text t: texts.values()){
				String value = c.entries.get(t.key());
				if(value==null) continue;
				translated++;
				for(String p: placeholders(t.english)) if(!value.contains(p)) problems.add(p+" missing: "+show(t)+" -> "+value);
			}
			int unused = 0;
			for(String key: c.entries.keySet()) if(!texts.containsKey(key)) unused++;
			System.out.println(name+" ("+International.displayName(name)+"): "+translated+" of "+texts.size()+" translated"+(unused>0 ? ", "+unused+" no longer used" : ""));
			for(String p: problems) System.out.println("  "+p);
			if(!problems.isEmpty()) ok = false;
		}
		//日本語の訳の無い文(開発者が日本語を書き忘れたもの)
		International.Catalog reference = readCatalog(new File(LANG, REFERENCE+".po"), true);
		List<String> missing = new ArrayList<String>();
		for(Text t: texts.values()) if(!reference.entries.containsKey(t.key())) missing.add(show(t)+"  ("+String.join(", ", t.files)+")");
		if(!missing.isEmpty()){
			System.out.println("Texts without a Japanese translation ("+missing.size()+"):");
			for(String m: missing) System.out.println("  "+m);
		}
		return ok;
	}
	private static String show(Text t){ return (t.context.isEmpty() ? "" : "["+t.context+"] ")+"\""+t.english.replace("\n", "\\n")+"\""; }

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\d+\\}|%\\d|%[sd]");
	static List<String> placeholders(String text){
		List<String> list = new ArrayList<String>();
		Matcher m = PLACEHOLDER.matcher(text);
		while(m.find()) if(!list.contains(m.group())) list.add(m.group());
		return list;
	}
}
