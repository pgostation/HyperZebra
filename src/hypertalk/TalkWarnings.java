import java.util.ArrayList;
import java.util.Locale;

/**
 * Warnings: what a script does that HyperCard does without a word, but that is most likely a mistake. The script goes on
 * exactly as before (the result, the values and the speed are those of HyperCard's rules); the warning is kept by the object
 * whose script line it is, for the Script Editor to mark the line, and handed to {@link #listener} (hz run --warnings, the MCP
 * server's results). LibreXTalk's host warnings (WRN-1) were the model.
 * <ul>
 * <li>{@link #GLOBAL}: a word with no value where the handler has no variable of that name, but a global variable has one
 *     (global was not written in this handler)
 * <li>{@link #SPELLING}: a word with no value that is one letter away from a variable of the handler that has one
 * <li>{@link #CHUNK}: a chunk past the end of its text read as empty (not when it is compared with empty, the usual test)
 * <li>{@link #DELETE}: delete of a chunk that is not in the text
 * <li>{@link #RESULT}: go to a card or stack that is not there, play of a sound that is not there, when the next lines of
 *     the handler do not look at the result
 * </ul>
 * Off in the web player and in hz run without --warnings; on in the desktop program unless Settings turns it off
 * (PCARD.runWarnings) and in the MCP server. The interpreter calls in only where HyperCard's rules already took the rare way
 * (no value, an empty chunk, nothing deleted, a result), so scripts run as fast with it on.
 */
final class TalkWarnings {
	private TalkWarnings(){}

	/** Whether warnings are looked for (see the class comment for who turns it on) */
	static volatile boolean enabled = false;

	static final String GLOBAL = "global", SPELLING = "spelling", CHUNK = "chunk", DELETE = "delete", RESULT = "result";
	/** The most warnings one object's script keeps (one a line and text, counted) */
	static final int MAX_PER_OBJECT = 64;

	/** One warning: a script line (or none, from the message box) and the text, counted each time the line gives it again */
	static final class Warning {
		/** whose script the line is (a behavior's definition for a behavior); null: the message box, a do text… */
		final OObject object;
		/** the line in object's script, from 0; -1 without object */
		final int line;
		final String kind;
		/** the English text with {0}… (lang/*.po translates it) and what goes in */
		final String template;
		final Object[] args;
		volatile int count = 1;

		Warning(OObject object, int line, String kind, String template, Object[] args){
			this.object = object;
			this.line = line;
			this.kind = kind;
			this.template = template;
			this.args = args;
		}
		/** The text in the language of the user interface */
		String text(){ return International.t(template, args); }
		/** The text in English (the command line, the MCP server) */
		String english(){ return International.format(template, args); }
		boolean same(Warning o){ return o.line==line && o.template.equals(template) && java.util.Arrays.equals(o.args, args); }
	}

	/** Hears every warning: first is false when its line gave the same one before (the count went up) */
	interface Listener { void warned(Warning w, boolean first); }
	static volatile Listener listener;

	//---------------------------------------------------------------- the kinds

	/**
	 * A word of an expression that is no variable with a value, so it is its own text (HyperCard's unquoted literal). Only when
	 * that looks like a mistake: a global variable of the name has a value, or a variable of the handler is one letter away.
	 */
	static void unsetWord(String word, MemoryData mem){
		if(!enabled || mem==null || !identifier(word)) return;
		String lower = word.toLowerCase(Locale.ROOT);
		word = TTalk.literalCase(word); //as it is written in the line (the words are lower case by now)
		MemoryData globals = TTalk.globalData;
		if(!mem.seesGlobal(lower) && globals!=null && globals.indexOfName(lower)>=0){
			warn(GLOBAL, "{0} is the text “{0}” here, as this handler has no variable {0}. To use the global variable {0}, write global {0} in the handler", word);
			return;
		}
		String near = nearName(lower, mem);
		if(near!=null) warn(SPELLING, "{0} has no value, so it is the text “{0}” here. Did you mean {1}?", word, near);
	}

	/**
	 * A chunk read as empty from a text that is not: a warning when there is no such chunk (start past the count), unless the
	 * value is compared with empty right there (if item 3 of x is empty, repeat until line i of v = empty).
	 * words[from..to] were the chunk expression (from is where its value goes); start..end the expression around it.
	 */
	static void chunkRead(String mode, String first, String text, ArrayList<String> words, TTalk.wordType[] types, int from, int to,
			int start, int end){
		if(!enabled || text==null || text.isEmpty()) return;
		int n = index(first);
		if(n<1) return;
		int count = TTalk.getNumberOfChunk(plural(mode), text);
		if(n<=count) return;
		if(words!=null && comparedWithEmpty(words, types, from, to, start, end)) return;
		warn(CHUNK, "There is no {0} {1}: the text has only {2}, so it reads as empty", singular(mode), n, count);
	}

	/** delete of a chunk that took nothing out of a text that is not empty */
	static void deleteNothing(String mode, int first, String text){
		if(!enabled || text==null || text.isEmpty() || first<1) return;
		int count = TTalk.getNumberOfChunk(plural(mode), text);
		if(first<=count) return;
		warn(DELETE, "There is no {0} {1}: the text has only {2}, so delete takes nothing out", singular(mode), first, count);
	}

	/** go left the card as it was: "No such card" / "No such stack." in the result, which the next lines do not read */
	static void goFailed(String destination, String result){
		if(!enabled || result==null || !result.startsWith("No such") || resultReadNext()) return;
		warn(RESULT, "There is no {0} to go to, so the card stays as it was (the result is “{1}”)", destination, result);
	}

	/** play found no sound: "Couldn't load sound" in the result, which the next lines do not read */
	static void playFailed(String sound, String result){
		if(!enabled || result==null || !result.startsWith("Couldn't load") || resultReadNext()) return;
		warn(RESULT, "There is no sound {0}, so nothing plays (the result is “{1}”)", sound, result);
	}

	/** A line of a dialogue whose [voice …] names no sound (a line of talk is no statement of a handler's frame: its place is given) */
	static void voiceFailed(OObject code, int line, String sound){
		warnAt(code, line, RESULT, "There is no sound {0}, so the line has no voice", sound);
	}

	//---------------------------------------------------------------- keeping and telling

	/** A warning at the line running now (the top handler's: ScriptDebugger's frame, as the debugger shows it) */
	static void warn(String kind, String template, Object... args){
		if(!enabled) return;
		OObject object = null;
		int line = -1;
		ScriptDebugger.Frame frame = ScriptDebugger.currentFrame();
		if(frame!=null && frame.code!=null && frame.line>=0 && frame.code.scriptList!=null && frame.line<frame.code.scriptList.size()){
			object = frame.code;
			line = frame.line;
		}
		warnAt(object, line, kind, template, args);
	}
	private static void warnAt(OObject object, int line, String kind, String template, Object... args){
		if(!enabled) return;
		Warning w = new Warning(object, line, kind, template, args);
		boolean first = true;
		if(object!=null){
			synchronized(TalkWarnings.class){
				ArrayList<Warning> list = object.runWarnings;
				if(list==null) object.runWarnings = list = new ArrayList<Warning>();
				Warning had = null;
				for(Warning o : list) if(o.same(w)){ had = o; break; }
				if(had!=null){ had.count++; w = had; first = false; }
				else if(list.size()<MAX_PER_OBJECT) list.add(w);
				else return;
			}
			if(first) UiHost.get().scriptEditorShowWarnings(object);
		}
		Listener l = listener;
		if(l!=null) l.warned(w, first);
	}

	/** The warnings the object's script has now (a copy), by line */
	static ArrayList<Warning> of(OObject object){
		ArrayList<Warning> copy = new ArrayList<Warning>();
		if(object==null) return copy;
		synchronized(TalkWarnings.class){
			if(object.runWarnings!=null) copy.addAll(object.runWarnings);
		}
		copy.sort((a, b) -> Integer.compare(a.line, b.line));
		return copy;
	}

	/** Forgets the object's warnings from line {@code from} on (0: all), as its script changed there */
	static void clear(OObject object, int from){
		if(object==null) return;
		synchronized(TalkWarnings.class){
			if(object.runWarnings==null) return;
			if(from<=0) object.runWarnings = null;
			else object.runWarnings.removeIf(w -> w.line>=from);
		}
	}

	//---------------------------------------------------------------- helpers

	private static boolean identifier(String word){
		if(word==null || word.length()<2) return false;
		char c0 = word.charAt(0);
		if(!(Character.isLetter(c0) || c0=='_')) return false;
		for(int i=1; i<word.length(); i++){
			char c = word.charAt(i);
			if(!(Character.isLetterOrDigit(c) || c=='_')) return false;
		}
		return true;
	}

	/** A variable of the handler (or a global it sees) with a value, one letter away from lower (two when it is long) */
	private static String nearName(String lower, MemoryData mem){
		if(lower.length()<4 || mem.nameList==null) return null;
		int most = lower.length()>=8 ? 2 : 1;
		String best = null;
		int bestDistance = most+1;
		ArrayList<String> names = new ArrayList<String>(mem.nameList);
		if(mem.globals!=null && TTalk.globalData!=null) for(String g : mem.globals) if(TTalk.globalData.indexOfName(g)>=0) names.add(g);
		for(String name : names){
			if(name==null || name.length()<4 || name.equals(lower) || Math.abs(name.length()-lower.length())>most) continue;
			int d = distance(lower, name, most);
			if(d<bestDistance){ bestDistance = d; best = name; }
		}
		return best;
	}

	/** Edits (insert, delete, change, swap of two letters side by side) from a to b; more than most: most+1 */
	static int distance(String a, String b, int most){
		int n = a.length(), m = b.length();
		int[][] d = new int[n+1][m+1];
		for(int i=0; i<=n; i++) d[i][0] = i;
		for(int j=0; j<=m; j++) d[0][j] = j;
		for(int i=1; i<=n; i++){
			int rowBest = Integer.MAX_VALUE;
			for(int j=1; j<=m; j++){
				int cost = a.charAt(i-1)==b.charAt(j-1) ? 0 : 1;
				int v = Math.min(Math.min(d[i-1][j]+1, d[i][j-1]+1), d[i-1][j-1]+cost);
				if(i>1 && j>1 && a.charAt(i-1)==b.charAt(j-2) && a.charAt(i-2)==b.charAt(j-1)) v = Math.min(v, d[i-2][j-2]+1);
				d[i][j] = v;
				rowBest = Math.min(rowBest, v);
			}
			if(rowBest>most) return most+1;
		}
		return Math.min(d[n][m], most+1);
	}

	/** A chunk number as written ("3", " 3 ", "3.0"); 0 for anything else */
	private static int index(String s){
		if(s==null) return 0;
		s = s.trim();
		if(s.endsWith(".0")) s = s.substring(0, s.length()-2);
		if(s.isEmpty() || s.length()>9) return 0;
		for(int i=0; i<s.length(); i++) if(s.charAt(i)<'0' || s.charAt(i)>'9') return 0;
		return Integer.parseInt(s);
	}

	private static String singular(String mode){
		String m = mode.toLowerCase(Locale.ROOT);
		if(m.startsWith("char")) return "char";
		if(m.endsWith("s")) m = m.substring(0, m.length()-1);
		return m;
	}

	private static String plural(String mode){
		String s = singular(mode);
		return s.equals("char") ? "chars" : s+"s";
	}

	/** The chunk's value is compared with empty: "is [not] empty", "= empty", "<> """, or empty first ("empty is …") */
	private static boolean comparedWithEmpty(ArrayList<String> words, TTalk.wordType[] types, int from, int to, int start, int end){
		int a = next(types, to+1, end);
		if(a>=0 && comparison(words, types, a)){
			int b = next(types, a+1, end);
			if(b>=0 && words.get(a).equalsIgnoreCase("is") && !isString(types, b) && words.get(b).equalsIgnoreCase("not")) b = next(types, b+1, end);
			if(b>=0 && emptyAt(words, types, b)) return true;
		}
		int p = previous(types, from-1, start);
		if(p>=0 && comparison(words, types, p)){
			int q = previous(types, p-1, start);
			if(q>=0 && !isString(types, p) && words.get(p).equalsIgnoreCase("not")) q = previous(types, q-1, start);
			if(q>=0 && emptyAt(words, types, q)) return true;
		}
		return false;
	}

	private static boolean comparison(ArrayList<String> words, TTalk.wordType[] types, int k){
		if(isString(types, k)) return false;
		String w = words.get(k);
		return w.equalsIgnoreCase("is") || w.equals("=") || w.equals("<>") || w.equals("≠") || w.equalsIgnoreCase("not");
	}

	private static boolean emptyAt(ArrayList<String> words, TTalk.wordType[] types, int k){
		String w = words.get(k);
		return isString(types, k) ? w.isEmpty() : w.equalsIgnoreCase("empty");
	}

	private static boolean isString(TTalk.wordType[] types, int k){ return types[k]==TTalk.wordType.STRING; }

	private static int next(TTalk.wordType[] types, int k, int end){
		while(k<=end && k<types.length && types[k]==TTalk.wordType.NOP) k++;
		return k<=end && k<types.length ? k : -1;
	}

	private static int previous(TTalk.wordType[] types, int k, int start){
		while(k>=start && k>=0 && types[k]==TTalk.wordType.NOP) k--;
		return k>=start && k>=0 ? k : -1;
	}

	/** The handler's next lines (three, up to its end) read the result: then a failure is the script's own business */
	private static boolean resultReadNext(){
		ScriptDebugger.Frame frame = ScriptDebugger.currentFrame();
		//no handler's line (the message box): the lines after it are not known, and the result is in front of whoever typed it
		if(frame==null || frame.code==null || frame.code.scriptList==null || frame.line<0) return true;
		ArrayList<String> lines = frame.code.scriptList;
		for(int i=frame.line; i<lines.size() && i<=frame.line+3; i++){
			String s = lines.get(i).toLowerCase(Locale.ROOT);
			int dash = s.indexOf("--");
			if(dash>=0) s = s.substring(0, dash);
			if(i>frame.line && s.trim().startsWith("end ")) break;
			if(i>frame.line && hasWord(s, "result")) return true;
		}
		return false;
	}

	/** word in s with no letter, digit or _ on either side (no regular expression: the web player's engine is not Java's) */
	private static boolean hasWord(String s, String word){
		for(int at = s.indexOf(word); at>=0; at = s.indexOf(word, at+1)){
			int after = at+word.length();
			boolean before = at==0 || !(Character.isLetterOrDigit(s.charAt(at-1)) || s.charAt(at-1)=='_');
			boolean behind = after>=s.length() || !(Character.isLetterOrDigit(s.charAt(after)) || s.charAt(after)=='_');
			if(before && behind) return true;
		}
		return false;
	}
}
