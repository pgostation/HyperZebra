import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * スクリプトエディタの文単位の静的検査。ScriptArea.analyzeScript(ブロック構造の検査)から呼ばれ、
 * ハンドラの中の文を1つずつ見て、実行すれば必ずエラーになる書き方(引数やキーワードの欠落、
 * 前後に式の無い演算子、exit/pass の名前違い、どの if にも属さない else …)をエラーとして、
 * スタックのどこにも定義の見つからないコマンド・関数(打ち間違い)と同名ハンドラの重複を警告として報告する。
 * HyperTalk ではメッセージの行き先が実行時まで決まらないので、正しいスクリプトを誤ってエラーにしないことを優先し、
 * 判断のつかない文(コレクションの [] {} を含む文など)は式の検査を省く。
 */
final class ScriptLint {
	private ScriptLint(){}

	/** message: the English text with {0}, {1}... for the args (translated when it is shown, International.t) */
	interface Sink {
		void report(int line, boolean warning, String message, Object... args);
	}

	/** 編集中のスクリプトの外(スタック・使用中のスタック・Home)で定義されている名前。すべて小文字。 */
	static final class Names {
		/** on ハンドラと XCMD */
		final Set<String> commands = new HashSet<String>();
		/** function ハンドラと XFCN */
		final Set<String> functions = new HashSet<String>();
		/** スタックの操作名(INPUT-TOUCH-PWA-SPEC-ja.md §3.6、小文字)。null: 調べない */
		Set<String> actions;
		/** Godot で動かない行にも印を付ける(Godot 用に書き出したスタック: GODOT-INTEROP-SPEC-ja.md §7.7) */
		boolean godot;
		/** The script's stack came from OpenXTalk (OStack.oxtOrigin): word -1 of x counts from the end there, as in LiveCode, so
		 *  a negative chunk number is not reported */
		boolean oxt;
		/** Commands an on handler on the script's message path takes without passing them on (its owners, the stacks in use,
		 *  Home; takenOnPath): HyperZebra's own command of that name never gets them, so its form is not checked */
		final Set<String> takenOnPath = new HashSet<String>();
		/** The sound channels the other scripts play on (playedChannels), null: not known, so not checked */
		Set<String> channels;
		/** The dialogues the other scripts have and start (lower case; "": one worked out as it runs: DialogueLint), null: not known */
		Set<String> dialogues, startedDialogues;
		/** How many choices the window of this script's dialogues has buttons for, -1: not known */
		int dialogueChoices = -1;
		/** The cameras that follow (lower case: a camera3D with a followTarget, or one a script gives one), null: not known */
		Set<String> followers;
		/** The stack's scripts as the state graph reads them (STATE-MACHINE-SPEC-ja.md §8), with the script's owner and stack;
		 *  null: states are not checked (a HyperCard or OpenXTalk stack, no stack) */
		StateGraph.Read states;
		OObject owner;
		OStack stack;
	}

	/**
	 * The commands the on handlers after obj on its message path take and keep (no pass of their own name): obj's card (for
	 * a background part, those of its background's cards), background and stack, the stack's shared behaviors, then the
	 * other stacks given (in use, Home). 築地より鯛を込めて's card says TYPE alone for its stack's on TYPE; a handler that
	 * passes the message hands the same words on to HyperZebra's command.
	 */
	static void takenOnPath(OObject obj, List<OStack> stacks, Set<String> out){
		OStack stack = stackOf(obj);
		if(stack!=null){
			HashSet<OObject> path = new HashSet<OObject>();
			for(OObject o = obj.ownerObject(); o!=null && path.add(o); o = o.ownerObject()){}
			OBackground bg = !(obj instanceof OCardBase) && obj.parent instanceof OBackground ? (OBackground)obj.parent : null;
			for(java.util.Map.Entry<OObject,Set<String>> e : stackNames(stack).taken.entrySet()){
				OObject o = e.getKey();
				if(o!=obj && (path.contains(o) || stack.behaviors.contains(o) || (bg!=null && o instanceof OCard && ((OCard)o).getBg()==bg)))
					out.addAll(e.getValue());
			}
		}
		if(stacks!=null) for(OStack s : stacks){
			if(s==null || s==stack) continue;
			Set<String> taken = stackNames(s).taken.get(s);
			if(taken!=null) out.addAll(taken);
		}
	}

	/** The on handlers of a script that never pass their message on (lower case) */
	static void takenHandlers(List<String> script, Set<String> out){
		if(script==null) return;
		String handler = null;
		boolean passes = false;
		for(String line : new ArrayList<String>(script)){
			String[] w = TTalk.handlerKeywords(TTalk.splitScriptWords(withoutComment(line).toLowerCase(Locale.ROOT)));
			if(w.length<2) continue;
			if(w[0].equals("on") || w[0].equals("function")){
				handler = w[0].equals("on") ? w[1] : null;
				passes = false;
				continue;
			}
			if(handler==null) continue;
			if(w[0].equals("end") && w[1].equals(handler)){
				if(!passes) out.add(handler);
				handler = null;
				continue;
			}
			for(int i=0; i+1<w.length && !passes; i++) if(w[i].equals("pass") && w[i+1].equals(handler)) passes = true;
		}
	}

	/** A line without its -- comment (a -- in quotes is text) */
	private static String withoutComment(String line){
		boolean quoted = false;
		for(int i=0; i+1<line.length(); i++){
			char c = line.charAt(i);
			if(c=='"') quoted = !quoted;
			else if(!quoted && c=='-' && line.charAt(i+1)=='-') return line.substring(0, i);
		}
		return line;
	}

	/** スタックごとのハンドラ名の一覧。入力のたびに全カードを読み直さないよう少しの間使い回す */
	private static final class StackNames {
		final long time;
		/** オブジェクトごとの on / function の名前(編集中のオブジェクトの保存前の分を外せるように) */
		final HashMap<OObject,Set<String>[]> handlers;
		final Names externals;
		/** per object: its on handlers that never pass their message on (takenOnPath) */
		final HashMap<OObject,Set<String>> taken = new HashMap<OObject,Set<String>>();
		/** per object: the sound channels it plays on (playedChannels) */
		final HashMap<OObject,Set<String>> channels = new HashMap<OObject,Set<String>>();
		/** per object: the dialogues its script has, and those it starts (DialogueLint) */
		final HashMap<OObject,Set<String>> dialogues = new HashMap<OObject,Set<String>>(), startedDialogues = new HashMap<OObject,Set<String>>();
		/** per object: the cameras it is (a camera3D that follows) or gives a followTarget (followers) */
		final HashMap<OObject,Set<String>> followers = new HashMap<OObject,Set<String>>();
		/** the scripts as the state graph reads them */
		StateGraph.Read states;
		StackNames(long time, HashMap<OObject,Set<String>[]> handlers, Names externals){
			this.time = time;
			this.handlers = handlers;
			this.externals = externals;
		}
	}

	private static final long NAMES_REFRESH_MILLIS = 3000;
	/** (its maps' keys are the stack's own objects: PerStack) */
	private static final PerStack<StackNames> stackNames = new PerStack<StackNames>();

	/** The stack an object's script belongs to, or null */
	static OStack stackOf(OObject obj){
		for(OObject o = obj; o!=null; o = o.ownerObject()){
			if(o instanceof OStack) return (OStack)o;
			if(o instanceof OCardBase) return ((OCardBase)o).stack;
		}
		return null;
	}

	/**
	 * obj のスクリプトから呼べるスクリプト外の名前: 同じスタックのすべてのスクリプト、使用中のスタック(start using)、
	 * Home のハンドラと、それらの XCMD/XFCN。obj 自身の保存済みスクリプトは含めない(編集中の内容で判断する)。
	 * スタックに属さないスクリプト(メッセージボックスなど)や、読めなかったときは null(警告を出さない)。
	 */
	static Names namesFor(OObject obj){
		OStack stack = stackOf(obj);
		if(stack==null) return null;
		ArrayList<OStack> stacks = new ArrayList<OStack>();
		stacks.add(stack);
		try{
			if(stack.usingStacks!=null) for(OStack s : new ArrayList<OStack>(stack.usingStacks)) if(s!=null && !stacks.contains(s)) stacks.add(s);
			OStack open = HZ.stack();
			if(open!=null && open.usingStacks!=null)
				for(OStack s : new ArrayList<OStack>(open.usingStacks)) if(s!=null && !stacks.contains(s)) stacks.add(s);
			if(HZ.home!=null && !stacks.contains(HZ.home)) stacks.add(HZ.home);
			Names names = new Names();
			names.oxt = stack.oxtOrigin;
			names.actions = new HashSet<String>(InputActions.of(stack).keySet());
			names.channels = new HashSet<String>();
			names.dialogues = new HashSet<String>();
			names.startedDialogues = new HashSet<String>();
			names.dialogueChoices = DialogueLint.choices(obj);
			names.followers = new HashSet<String>();
			for(OStack s : stacks){
				StackNames sn = stackNames(s);
				names.commands.addAll(sn.externals.commands);
				names.functions.addAll(sn.externals.functions);
				for(java.util.Map.Entry<OObject,Set<String>[]> e : sn.handlers.entrySet()){
					if(e.getKey()==obj) continue;
					names.commands.addAll(e.getValue()[0]);
					names.functions.addAll(e.getValue()[1]);
				}
				for(java.util.Map.Entry<OObject,Set<String>> e : sn.channels.entrySet()) if(e.getKey()!=obj) names.channels.addAll(e.getValue());
				for(java.util.Map.Entry<OObject,Set<String>> e : sn.dialogues.entrySet()) if(e.getKey()!=obj) names.dialogues.addAll(e.getValue());
				for(java.util.Map.Entry<OObject,Set<String>> e : sn.startedDialogues.entrySet()) if(e.getKey()!=obj) names.startedDialogues.addAll(e.getValue());
				for(java.util.Map.Entry<OObject,Set<String>> e : sn.followers.entrySet()) if(e.getKey()!=obj) names.followers.addAll(e.getValue());
			}
			takenOnPath(obj, stacks, names.takenOnPath);
			names.states = stackNames(stack).states;
			names.owner = obj;
			names.stack = stack;
			return names;
		}catch(RuntimeException e){
			//スクリプトの実行中にカードが増減したなど。この回は警告を出さない
			return null;
		}
	}

	private static StackNames stackNames(OStack stack){
		long now = System.currentTimeMillis();
		StackNames cached = stackNames.get(stack);
		if(cached!=null && now-cached.time<NAMES_REFRESH_MILLIS) return cached;
		HashMap<OObject,Set<String>[]> handlers = new HashMap<OObject,Set<String>[]>();
		HashMap<OObject,Set<String>> taken = new HashMap<OObject,Set<String>>();
		HashMap<OObject,Set<String>> channels = new HashMap<OObject,Set<String>>();
		ArrayList<OObject> objects = new ArrayList<OObject>();
		objects.add(stack);
		for(OBackground bg : stack.backgroundsInOrder()){ objects.add(bg); addParts(objects, bg); }
		for(OCard cd : new ArrayList<OCard>(stack.cdCacheList)){ if(cd.stack==stack){ objects.add(cd); addParts(objects, cd); } }
		objects.addAll(stack.behaviors); //shared behaviors (OBehavior): their handlers answer messages on the paths of the objects that have them
		for(OObject o : objects){
			ArrayList<String> script = o.scriptList;
			if(script==null || script.isEmpty()) continue;
			@SuppressWarnings("unchecked")
			Set<String>[] sets = new Set[]{ new HashSet<String>(), new HashSet<String>() };
			for(String line : new ArrayList<String>(script)) addHandlerName(line, sets);
			if(!sets[0].isEmpty() || !sets[1].isEmpty()) handlers.put(o, sets);
			if(!sets[0].isEmpty()){
				HashSet<String> kept = new HashSet<String>();
				takenHandlers(script, kept);
				if(!kept.isEmpty()) taken.put(o, kept);
			}
		}
		ArrayList<OObject> players = new ArrayList<OObject>(objects);
		for(OBackground bg : stack.backgroundsInOrder()) addGameParts(players, bg);
		for(OCard cd : new ArrayList<OCard>(stack.cdCacheList)) if(cd.stack==stack) addGameParts(players, cd);
		HashMap<OObject,Set<String>> dialogues = new HashMap<OObject,Set<String>>(), startedDialogues = new HashMap<OObject,Set<String>>();
		HashMap<OObject,Set<String>> followers = new HashMap<OObject,Set<String>>();
		for(OObject o : players){
			HashSet<String> has = new HashSet<String>(), starts = new HashSet<String>();
			DialogueLint.names(o.scriptList, has);
			DialogueLint.started(o.scriptList, starts);
			if(!has.isEmpty()) dialogues.put(o, has);
			if(!starts.isEmpty()) startedDialogues.put(o, starts);
			HashSet<String> on = new HashSet<String>();
			playedChannels(o.scriptList, on);
			if(!on.isEmpty()) channels.put(o, on);
			HashSet<String> follow = new HashSet<String>();
			if(o instanceof ONode3D && ((ONode3D)o).kind==ONode3D.CAMERA && !((ONode3D)o).followTarget.isEmpty() && ((ONode3D)o).name!=null)
				follow.add(((ONode3D)o).name.toLowerCase(Locale.ROOT));
			followers(o.scriptList, follow);
			if(!follow.isEmpty()) followers.put(o, follow);
		}
		if(!StackExtensions.declared(stack).isEmpty()) channels.put(new OObject(){}, new HashSet<String>(Arrays.asList(""))); //(an extension plays what it likes)
		Names externals = new Names();
		//the words of the stack's third-party extensions (.hzext): they answer at the end of the message path
		Set<String>[] extensionWords = StackExtensions.words(stack);
		externals.commands.addAll(extensionWords[0]);
		externals.functions.addAll(extensionWords[1]);
		if(stack.rsrc!=null){
			for(Rsrc.xcmdClass x : stack.rsrc.getXcmdResources()){
				if(x.name==null) continue;
				String name = x.name.toLowerCase(Locale.ROOT);
				if("function".equals(x.type)) externals.functions.add(name);
				else externals.commands.add(name);
			}
		}
		StackNames sn = new StackNames(now, handlers, externals);
		sn.taken.putAll(taken);
		sn.channels.putAll(channels);
		sn.dialogues.putAll(dialogues);
		sn.startedDialogues.putAll(startedDialogues);
		sn.followers.putAll(followers);
		StackCompat compat = stack.compat();
		if(!compat.hyperCard() && compat!=StackCompat.OXT) sn.states = new StateGraph.Read(stack);
		stackNames.put(stack, sn);
		return sn;
	}

	private static void addParts(ArrayList<OObject> list, OCardBase owner){
		if(owner.btnList!=null) list.addAll(owner.btnList);
		if(owner.fldList!=null) list.addAll(owner.fldList);
		if(owner.shapeList!=null) list.addAll(owner.shapeList);
		if(owner.panelList!=null) for(OPanel p : owner.panelList) if(!p.getScriptText().trim().isEmpty()) list.add(p);
	}

	/** The sprites, layers, emitters and 3D nodes of a card or a background: they have scripts too */
	private static void addGameParts(ArrayList<OObject> list, OCardBase owner){
		list.addAll(new ArrayList<OObject>(owner.sprites));
		if(owner.tileLayers!=null) list.addAll(new ArrayList<OObject>(owner.tileLayers));
		if(owner.pictureLayers!=null) list.addAll(new ArrayList<OObject>(owner.pictureLayers));
		if(owner.emitters!=null) list.addAll(new ArrayList<OObject>(owner.emitters));
		Scene3DPart world = Scene3DWorld.of(owner, false);
		if(world!=null) list.addAll(new ArrayList<OObject>(world.nodes));
	}

	//---------------------------------------------------------------- cameras that follow (FOLLOW-CAMERA-3D-SPEC-ja.md §9)

	/** The cameras (lower case) a script gives something to follow: set the followTarget of camera3D "Eye" to … (not empty) */
	static void followers(List<String> script, Set<String> out){
		if(script==null) return;
		for(String line : new ArrayList<String>(script)){
			if(line==null || line.toLowerCase(Locale.ROOT).indexOf("followtarget")<0) continue;
			ArrayList<Tok> t = tokenize(line);
			for(int i=0; i+5<t.size(); i++){
				if(!t.get(i).is("followtarget") || !t.get(i+1).is("of") || !t.get(i+2).is("camera3d")) continue;
				int to = t.get(i+4).is("to") ? i+4 : -1;
				if(to<0 || i==0 || !(t.get(i-1).is("the") || t.get(i-1).is("set"))) continue;
				Tok v = t.get(to+1);
				if(v.is("empty") || v.kind==STRING && v.text.isEmpty()) continue;
				if(t.get(i+3).kind==STRING || t.get(i+3).kind==WORD) out.add(t.get(i+3).text.trim().toLowerCase(Locale.ROOT));
			}
		}
	}

	/** set the position (or rotation) of camera3D "Eye" to … where that camera follows: following stops there (Follow3D.placed) */
	private static String placesFollower(List<Tok> t, Set<String> followers){
		int p = t.size()>1 && t.get(1).is("the") ? 2 : 1;
		if(p+4>=t.size() || !(t.get(p).is("position") || t.get(p).is("rotation")) || !t.get(p+1).is("of") || !t.get(p+2).is("camera3d")) return null;
		Tok name = t.get(p+3);
		if(name.kind!=STRING || !followers.contains(name.text.trim().toLowerCase(Locale.ROOT))) return null;
		return name.text;
	}

	//---------------------------------------------------------------- sound channels (SOUND-MIXER-SPEC-ja.md §9)

	private static boolean mentionsChannel(String text){
		for(int i=0; i+12<=text.length(); i++) if(text.regionMatches(true, i, "soundchannel", 0, 12)) return true;
		return false;
	}

	/**
	 * The names (lower case) of the sound channels a script plays on: play … on soundChannel "Music", set the soundChannel
	 * to "Music". "" when it names one as it runs (a variable, a line it makes for do), which may be any.
	 */
	static void playedChannels(List<String> script, Set<String> out){
		if(script==null) return;
		for(String line : new ArrayList<String>(script)){
			if(!mentionsChannel(line)) continue;
			ArrayList<Tok> t = tokenize(line);
			boolean stop = false;
			for(int i=0; i<t.size(); i++){
				Tok w = t.get(i);
				if(w.is("play")) stop = i+1<t.size() && t.get(i+1).is("stop");
				if(w.kind==STRING && mentionsChannel(w.text)) out.add("");
				if(!w.is("soundchannel") || i==0) continue;
				int name = t.get(i-1).is("on") && !stop ? i+1 : i+1<t.size() && t.get(i+1).is("to") && (t.get(i-1).is("the") || t.get(i-1).is("set")) ? i+2 : t.size();
				if(name>=t.size() || t.get(name).kind==NUMBER) continue;
				out.add(literal(t, name) ? t.get(name).text.trim().toLowerCase(Locale.ROOT) : "");
			}
		}
	}
	/** Whether the string at i is the whole value, not the start of one ("Music" & n) */
	private static boolean literal(List<Tok> t, int i){
		return i<t.size() && t.get(i).kind==STRING && (i+1>=t.size() || t.get(i+1).kind!=OPERATOR);
	}
	private static final Set<String> CHANNEL_VALUES = new HashSet<String>(Arrays.asList("volume", "muted", "muffle", "reverb", "reverbsize"));
	/** set (or tween) the volume of soundChannel "Musik", and no script plays on one of that name */
	private static void unusedChannel(List<Tok> t, int line, Set<String> played, Sink sink){
		for(int i=3; i<t.size(); i++){
			if(!t.get(i-1).is("soundchannel") || !t.get(i-2).is("of") || !CHANNEL_VALUES.contains(t.get(i-3).text) || !literal(t, i)) continue;
			int set = i-4;
			if(set>=0 && t.get(set).is("the")) set--;
			if(set<0 || !(t.get(set).is("set") || t.get(set).is("tween"))) continue;
			String name = t.get(i).text.trim();
			if(!name.isEmpty() && !name.matches("[-+]?[0-9]+(\\.[0-9]*)?") && !played.contains(name.toLowerCase(Locale.ROOT)))
				sink.report(line, true, "No script of this stack plays on soundChannel “{0}”: setting its {1} changes nothing. Check the name", name, t.get(i-3).raw==null ? t.get(i-3).text : t.get(i-3).raw);
		}
	}

	private static void addHandlerName(String line, Set<String>[] sets){
		String s = line.strip();
		boolean on = s.regionMatches(true, 0, "on ", 0, 3) || s.regionMatches(true, 0, "on\t", 0, 3);
		boolean fn = !on && (s.regionMatches(true, 0, "function ", 0, 9) || s.regionMatches(true, 0, "function\t", 0, 9));
		if(!on && !fn) return;
		String rest = s.substring(on ? 3 : 9).strip();
		int end = 0;
		while(end<rest.length() && isWordChar(rest.charAt(end))) end++;
		if(end>0) sets[on ? 0 : 1].add(rest.substring(0, end).toLowerCase(Locale.ROOT));
	}

	//---------------------------------------------------------------- 字句

	static final char WORD='w', NUMBER='n', STRING='s', OPERATOR='o', OPEN='(', CLOSE=')', COMMA=',', OTHER='?';

	static final class Tok {
		final String text;
		final char kind;
		/** 空白を挟まずに ( が続く語(関数呼び出しの形) */
		boolean call;
		/** a word as the script writes it (text is in lower case), for quoting the script back; null: text */
		String raw;
		Tok(String text, char kind){ this.text = text; this.kind = kind; }
		boolean is(String word){ return kind==WORD && text.equals(word); }
		@Override public String toString(){ return text; }
	}

	private static boolean isWordChar(char c){
		if(c>=0x80) return !(c=='≠' || c=='≤' || c=='≥' || c=='¬' || c=='÷' || c=='　' || c=='“' || c=='”');
		return Character.isLetterOrDigit(c) || c=='_';
	}

	/** 1行(継続記号で結合済み)を字句に分ける。コメント以降は捨てる。閉じていない文字列は行末まで。 */
	static ArrayList<Tok> tokenize(String line){
		ArrayList<Tok> toks = new ArrayList<Tok>();
		int n = line.length();
		int i = 0;
		while(i<n){
			char c = line.charAt(i);
			if(c==' ' || c=='\t' || c=='　'){ i++; continue; }
			if(c=='-' && i+1<n && line.charAt(i+1)=='-') break;
			if(c=='"'){
				int end = line.indexOf('"', i+1);
				if(end<0) end = n;
				toks.add(new Tok(line.substring(Math.min(n, i+1), end), STRING));
				i = end+1;
				continue;
			}
			if(Character.isDigit(c) || (c=='.' && i+1<n && Character.isDigit(line.charAt(i+1)))){
				//実行系と同じく、数字の直後の文字は別の語(「1to」は 1 と to)
				int j = i;
				while(j<n && (Character.isDigit(line.charAt(j)) || line.charAt(j)=='.')) j++;
				toks.add(new Tok(line.substring(i, j), NUMBER));
				i = j;
				continue;
			}
			if(isWordChar(c)){
				int j = i;
				while(j<n && isWordChar(line.charAt(j))) j++;
				Tok t = new Tok(line.substring(i, j).toLowerCase(Locale.ROOT), WORD);
				t.raw = line.substring(i, j);
				t.call = j<n && line.charAt(j)=='(';
				toks.add(t);
				i = j;
				continue;
			}
			switch(c){
			case '(': toks.add(new Tok("(", OPEN)); i++; continue;
			case ')': toks.add(new Tok(")", CLOSE)); i++; continue;
			case ',': toks.add(new Tok(",", COMMA)); i++; continue;
			case '&':
				if(i+1<n && line.charAt(i+1)=='&'){ toks.add(new Tok("&&", OPERATOR)); i+=2; }
				else{ toks.add(new Tok("&", OPERATOR)); i++; }
				continue;
			case '<':
				if(i+1<n && (line.charAt(i+1)=='=' || line.charAt(i+1)=='>')){ toks.add(new Tok(line.substring(i, i+2), OPERATOR)); i+=2; }
				else{ toks.add(new Tok("<", OPERATOR)); i++; }
				continue;
			case '>':
				if(i+1<n && line.charAt(i+1)=='='){ toks.add(new Tok(">=", OPERATOR)); i+=2; }
				else{ toks.add(new Tok(">", OPERATOR)); i++; }
				continue;
			case '+': case '-': case '*': case '/': case '^': case '=': case '≠': case '≤': case '≥': case '÷':
				toks.add(new Tok(String.valueOf(c), OPERATOR)); i++; continue;
			default:
				toks.add(new Tok(String.valueOf(c), OTHER)); i++;
			}
		}
		//実行系は < = や < > を空白を挟んでも1つの比較演算子として扱う
		for(int k=toks.size()-2; k>=0; k--){
			Tok a = toks.get(k), b = toks.get(k+1);
			if(a.kind!=OPERATOR || b.kind!=OPERATOR) continue;
			if((a.text.equals("<") && (b.text.equals("=") || b.text.equals(">"))) || (a.text.equals(">") && b.text.equals("="))){
				toks.set(k, new Tok(a.text+b.text, OPERATOR));
				toks.remove(k+1);
			}
		}
		return toks;
	}

	//---------------------------------------------------------------- 名前の表

	/** 関数呼び出しの形でも関数ではない語(オブジェクト・チャンクの指定、キーワード)。TTalk.fullresolution と同じ。 */
	private static final Set<String> NOT_CALLS = new HashSet<String>(Arrays.asList(
		"cd", "card", "bg", "bkgnd", "background", "btn", "button", "fld", "field", "stack", "char", "character",
		"item", "word", "line", "window", "id", "of", "the", "and", "or", "not", "is", "in", "to", "into", "after",
		"before", "then", "else", "with", "from", "by", "at", "for", "if", "return", "put", "get", "set", "div", "mod",
		"contains", "within", "part", "shape", "menu", "menuitem", "chars", "characters", "items", "words", "lines",
		"number", "me", "this", "url", "file", "picture", "movie", "panel", "while", "until", "times", "repeat",
		"a", "an", "there", "no", "exit", "pass", "next", "send", "do", "go"));

	/** ここで式が区切られるキーワード: 直前・直後に演算子があれば式が欠けている。
	 *  from・to・by なども区切りだが、古いスタックでは変数名にも使われている(シムレストランの from)ので含めない */
	private static final Set<String> BOUNDARIES = new HashSet<String>(Arrays.asList("into", "then", "else", "of"));

	/** 左右に式が要る語の演算子(単項にならない) */
	private static final Set<String> WORD_BINARY = new HashSet<String>(Arrays.asList("and", "or", "mod", "div"));

	/** HyperTalk's keywords: statements HyperZebra runs itself, never sent along the message path to a handler of that name */
	private static final Set<String> KEYWORDS = new HashSet<String>(Arrays.asList(
		"do", "else", "end", "exit", "function", "global", "if", "next", "on", "pass", "repeat", "return", "send", "then"));

	private static final Set<String> CONTROL_WORDS = new HashSet<String>(Arrays.asList(
		"on", "function", "end", "if", "then", "else", "repeat", "exit", "next", "pass", "return", "global"));

	/** 引数なしでは実行時に「…が分かりません」になるコマンド */
	private static final Set<String> NEEDS_ARGUMENT = new HashSet<String>(Arrays.asList(
		"add", "answer", "ask", "choose", "click", "close", "convert", "create", "delete", "disable", "divide", "do",
		"domenu", "drag", "edit", "enable", "find", "get", "go", "hide", "lock", "multiply", "open", "play", "pop",
		"put", "read", "select", "send", "set", "show", "sort", "subtract", "throw", "type", "unlock", "visual", "wait", "write",
		"global"));

	/** ハンドラの無いときに HyperCard(HyperZebra)自身が受け取るメッセージ・コマンド(TUtil.CallSystemMessage) */
	private static final Set<String> SYSTEM_COMMANDS = new HashSet<String>(Arrays.asList(
		"arrowkey", "closebackground", "closecard", "closefield", "closemovie", "closepalette", "closestack",
		"commandkeydown", "controlkey", "deletebackground", "deletebutton", "deletecard", "deletefield", "domenu",
		"enterinfield", "enterkey", "functionkey", "idle", "keydown", "mousedoubleclick", "mousedown",
		"mousedowninmovie", "mousedowninpicture", "mouseenter", "mouseleave", "mousestilldown", "mouseup",
		"mouseupinmovie", "mouseupinpicture", "mousewithin", "newbackground", "newbutton", "newcard", "newfield", "newpanel", "deletepanel",
		"newstack", "openbackground", "opencard", "openmovie", "openpalette", "openstack", "palette", "picture",
		"returninfield", "returnkey", "sorttable", "startup", "tabkey", "resumestack", "suspendstack", "resume",
		"suspend", "quit", "openfield", "exitfield", "addcolor", "movie", "help", "dial", "flash", "about", "beep",
		"push", "pop", "reset", "print", "request", "reply", "mark", "unmark", "import", "export", "feather", "grow",
		"shrink", "rewind", "pause", "start", "stop", "debug", "save", "copy", "pop", "exitfield"));

	/** TUtil.CallSystemFunction が受け付ける名前のうち TTalk.funcSet に無いもの(関数の形で呼べる) */
	private static final Set<String> EXTRA_FUNCTIONS = TUtil.EXTRA_FUNCTIONS;

	private static volatile Set<String> knownFunctions;
	private static volatile Set<String> knownCommands;

	/**
	 * Only the names HyperZebra answers as functions (name(…)): TTalk's table (when TTalk was set up), the extra ones, 3D and 2D
	 * physics, and the names before "(" in the reference's syntax; not the properties and commands builtinFunctions adds.
	 * (GodotScriptCompiler: a call of one the Godot runtime does not have is a line not made into GDScript.)
	 */
	static Set<String> functionNames(){
		Set<String> set = new HashSet<String>(EXTRA_FUNCTIONS);
		set.addAll(Scene3DWords.FUNCTIONS);
		set.addAll(Physics2D.FUNCTIONS);
		set.addAll(Walk2DWords.FUNCTIONS);
		for(String f : Rtc.FUNCTIONS) set.add(f.toLowerCase(Locale.ROOT));
		if(TTalk.funcSet!=null) set.addAll(TTalk.funcSet);
		for(HyperTalkReference.Entry e : HyperTalkReference.entries()){
			String s = e.syntax;
			for(int i=s.indexOf('('); i>0; i=s.indexOf('(', i+1)){
				int j = i;
				while(j>0 && isWordChar(s.charAt(j-1))) j--;
				if(j<i) set.add(s.substring(j, i).toLowerCase(Locale.ROOT));
			}
		}
		return set;
	}

	/** 組み込みの関数名。TTalk の表とリファレンスから作る(TTalk.init の前なら表の分は無い) */
	static Set<String> builtinFunctions(){
		Set<String> set = knownFunctions;
		if(set!=null) return set;
		set = new HashSet<String>(EXTRA_FUNCTIONS);
		set.addAll(Scene3DWords.FUNCTIONS); // rayCast3D(), bodiesNear3D() …: answered by the 3D words, not in TTalk.funcSet
		set.addAll(Walk2DWords.FUNCTIONS); // walkPath2D(), cellPath() …: the 2D way finding's (PATHFINDING-2D-SPEC-ja.md)
		set.addAll(Physics2D.FUNCTIONS); // rayCastBody2D(), bodies2D() …: the 2D physics' (BOX2D-ja.md)
		for(String f : Rtc.FUNCTIONS) set.add(f.toLowerCase(Locale.ROOT)); // rtcPeers(), rtcGet() …: the WebRTC extension's (RTC-ja.md)
		if(TTalk.funcSet!=null) set.addAll(TTalk.funcSet);
		if(TTalk.propertySet!=null) set.addAll(TTalk.propertySet);
		for(HyperTalkReference.Entry e : HyperTalkReference.entries()){
			String s = e.syntax;
			for(int i=s.indexOf('('); i>0; i=s.indexOf('(', i+1)){
				int j = i;
				while(j>0 && isWordChar(s.charAt(j-1))) j--;
				if(j<i) set.add(s.substring(j, i).toLowerCase(Locale.ROOT));
			}
			String key = e.key.toLowerCase(Locale.ROOT);
			if(key.startsWith("the ")) key = key.substring(4);
			if(key.indexOf(' ')<0) set.add(key);
		}
		if(TTalk.funcSet!=null) knownFunctions = set;
		return set;
	}

	/** 組み込みのコマンド名 */
	static Set<String> builtinCommands(){
		Set<String> set = knownCommands;
		if(set!=null) return set;
		set = new HashSet<String>(SYSTEM_COMMANDS);
		set.addAll(NEEDS_ARGUMENT);
		set.addAll(Physics2D.COMMANDS); // release2D, blast2D …: the 2D physics' (grab2D and push2D are in TTalk.commandSet)
		for(String c : Rtc.COMMANDS) set.add(c.toLowerCase(Locale.ROOT)); // rtcJoin, rtcSend …
		if(TTalk.commandSet!=null) set.addAll(TTalk.commandSet);
		for(HyperTalkReference.Entry e : HyperTalkReference.entries()){
			if(!e.in("cmd") && !e.in("msg")) continue;
			String key = e.key.toLowerCase(Locale.ROOT);
			int sp = key.indexOf(' ');
			set.add(sp<0 ? key : key.substring(0, sp));
		}
		if(TTalk.commandSet!=null) knownCommands = set;
		return set;
	}

	//---------------------------------------------------------------- 検査

	/**
	 * @param lines 継続記号を結合した行(TTalk.joinContinuationLines の結果)
	 * @param names スクリプトの外の名前。null なら未知のコマンド・関数は報告しない
	 */
	private static final java.util.regex.Pattern ACTION_CALL = java.util.regex.Pattern.compile("(?i)\\baction(held|pressed|released|axis|vector)\\s*\\(\\s*\"([^\"]*)\"");

	static void check(List<String> lines, Names names, Sink sink){
		ArrayList<ArrayList<Tok>> toks = new ArrayList<ArrayList<Tok>>(lines.size());
		for(String line : lines) toks.add(tokenize(line==null ? "" : line));
		//OpenXTalk's "private command|function name": the handler is the one after private (visibility is not checked)
		for(ArrayList<Tok> t : toks) if(t.size()>=3 && t.get(0).is("private") && (t.get(1).is("on") || t.get(1).is("command") || t.get(1).is("function"))) t.remove(0);

		//actionHeld("名前") などの操作名: スタックに無い名前(打ち間違い)を警告(actionVector は 名前 x / 名前 y)
		if(names!=null && names.actions!=null) for(int line=0; line<lines.size(); line++){
			String text = lines.get(line);
			if(text==null || text.indexOf('(')<0) continue;
			int dash = text.indexOf("--");
			if(dash>=0) text = text.substring(0, dash); // (a comment: not code; a "--" in a string is rare in such a line)
			java.util.regex.Matcher m = ACTION_CALL.matcher(text);
			while(m.find()){
				String name = InputActions.key(m.group(2));
				boolean vector = m.group(1).equalsIgnoreCase("vector");
				boolean known = vector ? names.actions.contains(name+" x") && names.actions.contains(name+" y") : names.actions.contains(name);
				if(!known) sink.report(line, true, "There is no action \"{0}\" in this stack (Objects > Actions…)", m.group(2).trim());
			}
		}

		//このスクリプトのハンドラ(未知の名前の判定と重複の検査)
		String[] headers = handlerHeaders(toks);
		Set<String> ownCommands = new HashSet<String>();
		Set<String> ownFunctions = new HashSet<String>();
		HashMap<String,Integer> firstDefinition = new HashMap<String,Integer>();
		for(int line=0; line<toks.size(); line++){
			if(headers[line]==null) continue;
			boolean on = !toks.get(line).get(0).is("function");
			(on ? ownCommands : ownFunctions).add(headers[line]);
			//the name as the runtime keeps it (TTalk.splitScriptWords): OpenXTalk's undo.Store and undo.Push are two handlers
			String name = rawHandlerName(lines.get(line));
			if(name==null) name = headers[line];
			Integer first = firstDefinition.putIfAbsent((on ? "on " : "function ")+name, line);
			if(first!=null){
				sink.report(line, true, "Handler \"{0}\" is already defined on line {1}; this one is never called.", name, first+1);
			}
		}

		//start task function f: f must be a function of this script that a task can run (TaskFunction's check, with its line)
		Set<String> checkedTaskFunctions = new HashSet<String>();
		for(int line=0; line<toks.size(); line++){
			ArrayList<Tok> t = toks.get(line);
			int k = 0;
			while(k+3<t.size() && !(t.get(k).is("start") && t.get(k+1).is("task") && t.get(k+2).is("function"))) k++;
			if(k+3>=t.size() || t.get(k+3).kind!=WORD) continue;
			String name = t.get(k+3).text;
			if(!ownFunctions.contains(name)){
				sink.report(line, false, "start task function {0}: there is no function {0} in this script", name);
				continue;
			}
			if(!checkedTaskFunctions.add(name)) continue;
			try{ TaskFunction.parse(lines, name); }
			catch(TaskFunction.Problem p){
				int at = p.line>0 ? p.line-1 : line;
				//the start fails (an error there); the function's line is fine for an ordinary call (a warning there)
				sink.report(line, false, at!=line ? "The function {0} cannot run as a task (line {1})" : "The function {0} cannot run as a task: {1}",
					name, at!=line ? (Object)p.line : p.getMessage());
				if(at!=line) sink.report(at, true, "The function {0} cannot run as a task: {1}", name, p.getMessage());
			}
		}

		//create closure … end closure (TalkClosure): the form, the names, and the body's lines as a closure can run them - the
		//same check as when the closure is made (an error there: the create fails at that line)
		for(int line=0; line<toks.size(); line++){
			ArrayList<Tok> t = toks.get(line);
			if(t.size()<2 || !t.get(0).is("create") || !t.get(1).is("closure")) continue;
			try{
				int end = TalkClosure.endLine(lines, line, lines.size()-1);
				TalkClosure.Template tp = TalkClosure.read(lines, line, end);
				if(tp.problem!=null) sink.report(tp.problem.line, false, tp.problem.template(), tp.problem.templateArgs());
			}catch(xTalkException e){
				sink.report(line, false, e.template(), e.templateArgs());
			}
		}

		if(names!=null && names.states!=null) states(lines, names, sink);

		//word -1 of x … counts from the end only in a stack from OpenXTalk (a script outside a stack: the stack in use)
		boolean oxt = names!=null ? names.oxt : currentStackIsOxt();
		String handler = null;
		int ifs = 0; //the if … then (and switch) blocks open at this line; -1: from here on not every run of the handler gets this far
		int repeats = 0; //the repeats open at this line
		Set<String> played = null; //the sound channels played on, "" among them: not known (null: not asked yet)
		Set<String> followers = null; //the cameras that follow, those this script gives a followTarget among them (null: not asked yet)
		for(int line=0; line<toks.size(); line++){
			ArrayList<Tok> t = toks.get(line);
			if(t.isEmpty()) continue;
			Tok first = t.get(0);
			if(headers[line]!=null) ifs = repeats = 0;
			else if(first.is("repeat")) repeats++;
			else if(first.is("end") && t.size()>1 && t.get(1).is("repeat")) repeats = Math.max(0, repeats-1);
			if(headers[line]==null && ifs>=0){
				Tok last = t.get(t.size()-1);
				if(findTopAny(t, 0, "exit", "pass", "return", "next", "wait", "waitframe")>=0 || first.is("if") && findTop(t, 1, "then")<0) ifs = -1;
				else if((first.is("if") || first.is("then")) && last.is("then") || first.is("switch")) ifs++;
				else if(first.is("end") && t.size()>1 && (t.get(1).is("if") || t.get(1).is("switch"))) ifs = Math.max(0, ifs-1);
				else if(ifs==0 && "stepframe".equalsIgnoreCase(handler) && first.is("walk2d") && !ownCommands.contains("walk2d"))
					sink.report(line, true, "walk2D here looks for its way again at every step. Send it once (mouseDown, openCard): it goes on by itself, and follows a sprite that moves");
				else if(ifs==0 && repeats==0 && "stepframe".equalsIgnoreCase(handler) && first.is("play") && t.size()>1 && !t.get(1).is("stop") && clause(t, 1, "on", "soundchannel")>0
					&& findTop(t, 1, "looping")<0 && !ownCommands.contains("play"))
					sink.report(line, true, "play here starts the sound again at every step. Play it once, when something happens (mouseDown, a touch), or looping");
				else if(ifs==0 && repeats==0 && "stepframe".equalsIgnoreCase(handler) && first.is("set") && t.size()>4 && t.get(1).is("the") && t.get(2).is("state") && t.get(3).is("of")
					&& names!=null && names.states!=null)
					sink.report(line, true, "Setting the state here enters it again at every step: its stateTime goes back to 0 each time. Set it when something happens (in an if or a case)");
				else if(ifs==0 && repeats==0 && "stepframe".equalsIgnoreCase(handler) && first.is("set") && names!=null && names.followers!=null){
					if(followers==null){ followers = new HashSet<String>(names.followers); followers(lines, followers); }
					String cam = placesFollower(t, followers);
					if(cam!=null) sink.report(line, true, "camera3D \"{0}\" follows (followTarget): setting its place here stops the following at every step. Leave it to followDistance, followYaw and followPitch, or set its followTarget to empty first", cam);
				}
			}
			if(headers[line]!=null || first.is("on") || first.is("function")){
				handler = headers[line];
				continue;
			}
			if(first.is("end")){
				if(t.size()>1 && handler!=null && t.get(1).text.equals(handler)) handler = null;
				continue;
			}
			//ハンドラの外の行は HyperCard では実行されない(メモ書きに使われる)ので見ない
			if(handler==null) continue;
			Context cx = new Context(line, handler, names, ownCommands, ownFunctions, sink);
			cx.controlLine(t);
			if(!oxt) negativeChunks(t, line, sink);
			urlAddressParts(t, line, sink);
			withoutEffect(t, line, oxt, sink);
			if(names!=null && names.channels!=null && mentionsChannel(lines.get(line))){
				if(played==null){ played = new HashSet<String>(names.channels); playedChannels(lines, played); }
				if(!played.contains("")) unusedChannel(t, line, played, sink);
			}
		}
	}

	//---------------------------------------------------------------- states (STATE-MACHINE-SPEC-ja.md §8)

	/**
	 * A state set or compared that is not among the object's states (set the states of …, or its states as they are), and
	 * a name in a set the states line that no line of the stack's scripts sets a state to.
	 */
	private static void states(List<String> lines, Names names, Sink sink){
		List<StateGraph.Handler> own = StateGraph.read(lines);
		Set<String> everSet = StateGraph.namesSet(names.states);
		HashSet<String> said = new HashSet<String>();
		for(StateGraph.Handler h : own) for(StateGraph.Rec r : h.recs){
			if((r.kind==StateGraph.SET || r.kind==StateGraph.TIMEOUT) && everSet!=null){ if(r.name==null) everSet = null; else everSet.add(StateGraph.lower(r.name)); }
		}
		for(StateGraph.Handler h : own) for(StateGraph.Rec r : h.recs){
			if((r.kind==StateGraph.SET || r.kind==StateGraph.TIMEOUT || r.kind==StateGraph.COMPARE) && r.name!=null && !r.name.isEmpty()){
				Set<String> known = StateGraph.statesOf(names.stack, names.owner, r.ref, h.name, names.states);
				if(known==null) known = ownStates(own, r.ref);
				if(known!=null && !known.contains(StateGraph.lower(r.name)) && said.add(r.line+":"+StateGraph.lower(r.name)))
					sink.report(r.line, true, "There is no state \"{0}\" among its states ({1})", r.name, String.join(", ", known));
			}
			else if(r.kind==StateGraph.STATES && r.name!=null && everSet!=null){
				for(String n : r.name.split("\n"))
					if(!n.isEmpty() && !everSet.contains(StateGraph.lower(n)) && said.add(r.line+":"+StateGraph.lower(n)))
						sink.report(r.line, true, "No line of this stack's scripts sets the state \"{0}\"", n);
			}
		}
	}
	/** The names this script's own set the states line gives ref (lower case), or null */
	private static Set<String> ownStates(List<StateGraph.Handler> own, String ref){
		for(StateGraph.Handler h : own) for(StateGraph.Rec r : h.recs)
			if(r.kind==StateGraph.STATES && r.ref.equals(ref)){
				if(r.name==null) return null;
				Set<String> out = new java.util.LinkedHashSet<String>();
				for(String n : r.name.split("\n")) if(!n.isEmpty()) out.add(StateGraph.lower(n));
				return out;
			}
		return null;
	}

	private static final Set<String> CHUNK_WORDS = new HashSet<String>(Arrays.asList(
		"char", "chars", "character", "characters", "word", "words", "line", "lines", "item", "items"));
	private static final Set<String> FIELD_WORDS = new HashSet<String>(Arrays.asList("field", "fld", "fields", "flds"));
	/** OpenXTalk objects HyperZebra has none of: setting their properties goes on without effect (TTalk's set) */
	private static final Set<String> MISSING_OXT_OBJECTS = new HashSet<String>(Arrays.asList("player", "audioclip", "videoclip", "widget"));

	/**
	 * Lines HyperZebra accepts and runs without any effect, so that a script brought from HyperCard or OpenXTalk goes on
	 * (TTalk): a warning says that nothing happens. insert the script of … into back/front (OpenXTalk; the message path is
	 * fixed), set … of a player, audioclip, videoclip or widget (OpenXTalk objects HyperZebra has none of), set the
	 * backgroundColor of a chunk of a field (a run's background colour is not drawn), set … of a menuItem of HyperCard's
	 * Font, Style, Paint, Options or Patterns menu (HyperZebra's menu bar has none of them).
	 */
	private static void withoutEffect(List<Tok> t, int line, boolean oxt, Sink sink){
		if(t.isEmpty()) return;
		Tok first = t.get(0);
		if(oxt && first.is("insert") && !(t.size()>1 && t.get(1).is("panel")) && findTop(t, 1, "into")>0 && findTopAny(t, 1, "back", "front")>0){
			sink.report(line, true, "insert … into back or front does nothing in HyperZebra: the message path is fixed. Give the objects a behavior, or start using a stack");
			return;
		}
		if(!first.is("set")) return;
		int to = -1; //the last "to": a chunk's range (line 3 to 4 of fld …) has one before it
		for(int at = findTop(t, 1, "to"); at>=0; at = findTop(t, at+1, "to")) to = at;
		if(to<0) return;
		int prop = t.size()>1 && t.get(1).is("the") ? 2 : 1;
		if(prop>=to || t.get(prop).kind!=WORD) return;
		String property = t.get(prop).text;
		boolean chunk = false, field = false;
		for(int i=prop+1; i<to; i++){
			Tok w = t.get(i);
			if(w.kind!=WORD) continue;
			if(oxt && MISSING_OXT_OBJECTS.contains(w.text)){
				sink.report(line, true, "HyperZebra has no {0} objects: setting the {1} of one does nothing", w.text, property);
				return;
			}
			if(w.is("menu") && i+1<to && t.get(i+1).kind==STRING && TTalk.isHyperCardOnlyMenu(t.get(i+1).text)){
				sink.report(line, true, "HyperZebra has no {0} menu (it is HyperCard's): setting the {1} of its items does nothing", t.get(i+1).text, property);
				return;
			}
			if(CHUNK_WORDS.contains(w.text)) chunk = true;
			if(FIELD_WORDS.contains(w.text)) field = true;
		}
		if(chunk && field && (property.equals("backgroundcolor") || property.equals("backcolor")))
			sink.report(line, true, "Text in a field has no background colour of its own in HyperZebra: setting the {0} of part of a field's text does nothing. The field's own backgroundColor colours all of it", property);
	}

	/**
	 * The handler each line opens (its name as the tokens give it), or null. on and function always open one; OpenXTalk's
	 * command only outside a handler: inside one, "Command the result" calls a handler named command (HyperBird), and the
	 * runtime runs that line as a statement (setProp and getProp are no headers here at all: Prism Isles calls a handler
	 * of its own named setProp).
	 */
	static String[] handlerHeaders(List<ArrayList<Tok>> toks){
		String[] out = new String[toks.size()];
		String open = null;
		for(int line=0; line<toks.size(); line++){
			ArrayList<Tok> t = toks.get(line);
			if(t.isEmpty()) continue;
			Tok first = t.get(0);
			if(first.is("end")){
				if(open!=null && t.size()>1 && t.get(1).text.equals(open)) open = null;
				continue;
			}
			if(!(first.is("on") || first.is("function") || (open==null && first.is("command")))) continue;
			open = t.size()>1 && t.get(1).kind==WORD ? t.get(1).text : null;
			out[line] = open;
		}
		return out;
	}

	/** A handler line's name as the runtime keeps it (TTalk.splitScriptWords, what is after -- dropped), lower case */
	private static String rawHandlerName(String line){
		String[] w = TTalk.handlerKeywords(TTalk.splitScriptWords(line));
		if(w.length<2) return null;
		String name = w[1];
		int dash = name.indexOf("--");
		if(dash>=0) name = name.substring(0, dash);
		return name.isEmpty() ? null : name.toLowerCase(Locale.ROOT);
	}

	private static boolean currentStackIsOxt(){
		try{
			OStack s = HZ.stack();
			return s!=null && s.oxtOrigin;
		}catch(RuntimeException e){
			return false;
		}
	}

	//---------------------------------------------------------------- 負のチャンク番号

	/** The chunks whose negative numbers are HyperCard's ordinal codes, with the plural the number of … takes */
	private static final java.util.Map<String,String> CHUNK_PLURALS = java.util.Map.of(
		"char", "chars", "character", "characters", "word", "words", "item", "items", "line", "lines");

	/** Words that end the container after of/in when it is quoted back in a suggestion */
	private static final Set<String> CONTAINER_ENDS = new HashSet<String>(Arrays.asList(
		"into", "after", "before", "then", "else", "is", "contains", "and", "or", "mod", "div", "to", "with", "from", "by",
		"for", "at", "are", "as", "until", "while"));

	/**
	 * A negative number written in a chunk: word -1 of x, line -2 of x, char 1 to -2 of x, item -3 to -1 of x. HyperZebraTalk
	 * reads it as HyperCard J-2.3 does, as an ordinal code (TTalk.ordinalCode: -1 the whole text, -2 the last, -3 the middle,
	 * -4 any; none below that), not as LiveCode's count from the end, which only stacks from OpenXTalk get (OStack.oxtOrigin).
	 * A warning says what the chunk is and gives the line that counts from the end. Only a number written as it is (a minus
	 * and digits, then of/in/to) is reported: -n, 1 - k and a 3D position's -9 are values, not chunk numbers.
	 */
	private static void negativeChunks(List<Tok> t, int line, Sink sink){
		for(int i=0; i<t.size(); i++){
			Tok w = t.get(i);
			if(w.kind!=WORD || !CHUNK_PLURALS.containsKey(w.text)) continue;
			int startAt = i+1;
			Integer start = negativeLiteral(t, startAt);
			int afterStart = start!=null ? startAt+2 : chunkNumberEnd(t, startAt);
			if(afterStart<0 || afterStart>=t.size()) continue;
			Tok b = t.get(afterStart);
			Integer end = null;
			int endAt = -1, ofAt;
			if(b.is("of") || b.is("in")){
				if(start==null) continue;
				ofAt = afterStart;
			}
			else if(b.is("to")){
				endAt = afterStart+1;
				end = negativeLiteral(t, endAt);
				if(start==null && end==null) continue;
				ofAt = end!=null ? endAt+2 : chunkNumberEnd(t, endAt);
				if(ofAt<0 || ofAt>=t.size() || !(t.get(ofAt).is("of") || t.get(ofAt).is("in"))) continue;
			}
			else continue;
			if(ofAt+1<t.size() && t.get(ofAt+1).is("menu")) continue; //item -1 of menu "File": a menu's items, not a chunk of text
			String chunk = w.text, plural = CHUNK_PLURALS.get(chunk);
			String container = quote(t, ofAt+1);
			String count = "(the number of "+plural+" of "+container+")";
			if(endAt<0){
				int k = -start;
				if(k==1) sink.report(line, true, "{0} -1 is the whole text in HyperZebraTalk, not the last {0}: as in HyperCard, a negative number is an ordinal code, not a count from the end. For the last {0} write: {1}",
					chunk, "the last "+chunk+" of "+container);
				else if(k==2) sink.report(line, true, "{0} -2 is the last {0} in HyperZebraTalk, not the one before it: as in HyperCard, a negative number is an ordinal code, not a count from the end. To count from the end write: {1}",
					chunk, chunk+" "+fromEnd(count, k)+" of "+container);
				else sink.report(line, true, "{0} {1} is not a count from the end in HyperZebraTalk: as in HyperCard, a negative number is an ordinal code (-1 the whole text, -2 the last {0}, -3 the middle {0}, -4 any {0}, others none). To count from the end write: {2}",
					chunk, start, chunk+" "+fromEnd(count, k)+" of "+container);
				continue;
			}
			String startText = start!=null ? Integer.toString(start) : quote(t, startAt, afterStart);
			String endText = end!=null ? Integer.toString(end) : quote(t, endAt, ofAt);
			String suggestion = chunk+" "+(start!=null ? fromEnd(count, -start) : startText)+" to "+(end!=null ? fromEnd(count, -end) : endText)+" of "+container;
			if(start!=null) sink.report(line, true, "{0} {1} to {2} does not count from the end in HyperZebraTalk: as in HyperCard, {1} is an ordinal code, and a range cannot start with one (it reads as empty). To count from the end write: {3}",
				chunk, startText, endText, suggestion);
			else sink.report(line, true, "{0} {1} to {2} ends before it starts in HyperZebraTalk: as in HyperCard, {2} is an ordinal code, not a count from the end. To count from the end write: {3}",
				chunk, startText, endText, suggestion);
		}
	}

	/** Commands that take all that follows URL as the address, and the words before a URL that is written to */
	private static final Set<String> WHOLE_ADDRESS = new HashSet<String>(Arrays.asList("open", "load", "unload", "into", "after", "before"));
	/** Constants that are no part of an address: URL "https://example.com/" & return is the page and a return */
	private static final Set<String> NO_ADDRESS_PARTS = new HashSet<String>(Arrays.asList("return", "cr", "space", "tab", "linefeed", "lf",
		"quote", "comma", "empty", "formfeed", "url"));

	/**
	 * put URL "https://example.com/?q=" & word into page: URL takes only the text after it (TTalk.reduceUrls), so word is added
	 * to the page and not to the address. Reported when the text ends as an address that goes on (: / = ? &).
	 */
	private static void urlAddressParts(List<Tok> t, int line, Sink sink){
		for(int i=0; i+3<t.size(); i++){
			if(!t.get(i).is("url") || i>0 && t.get(i-1).kind==WORD && WHOLE_ADDRESS.contains(t.get(i-1).text)) continue;
			//post … to URL …, get URL … with headers …: all of it is the address
			if(i>1 && t.get(i-1).is("to") && t.get(0).is("post") || withHeaders(t, i)) continue;
			Tok address = t.get(i+1), and = t.get(i+2), part = t.get(i+3);
			if(address.kind!=STRING || and.kind!=OPERATOR || !and.text.equals("&") || address.text.isEmpty()) continue;
			if(":/=?&".indexOf(address.text.charAt(address.text.length()-1))<0 || part.kind==WORD && NO_ADDRESS_PARTS.contains(part.text)) continue;
			sink.report(line, true, "URL takes only {0} as the address here: what follows & is added to the text it reads. Put an address made of parts in parentheses: URL ({0} & …)",
				"\""+address.text+"\"");
		}
	}

	/** with headers follows t[from] */
	private static boolean withHeaders(List<Tok> t, int from){
		for(int i=from+1; i+1<t.size(); i++) if(t.get(i).is("with") && t.get(i+1).is("headers")) return true;
		return false;
	}

	/** -k counted from the end as LiveCode counts it: the k-th chunk from the last (count is "(the number of … of …)") */
	private static String fromEnd(String count, int k){
		return k==1 ? count : count+" - "+(k-1);
	}

	/** The negative whole number written at t[at] (a minus, then digits), or null */
	private static Integer negativeLiteral(List<Tok> t, int at){
		if(at+1>=t.size() || !t.get(at).text.equals("-") || t.get(at).kind!=OPERATOR) return null;
		Tok n = t.get(at+1);
		if(n.kind!=NUMBER || n.text.indexOf('.')>=0 || n.text.length()>9) return null;
		int v = Integer.parseInt(n.text);
		return v>0 ? -v : null;
	}

	/** Where a chunk's number written as an expression ends: the of/in/to after it outside parentheses, or -1 (not a chunk) */
	private static int chunkNumberEnd(List<Tok> t, int from){
		int depth = 0;
		for(int i=from; i<t.size() && i<from+16; i++){
			Tok x = t.get(i);
			if(x.kind==OPEN) depth++;
			else if(x.kind==CLOSE){ if(--depth<0) return -1; }
			else if(depth==0){
				if(x.is("of") || x.is("in") || x.is("to")) return i>from ? i : -1;
				if(x.kind==COMMA || x.is("into") || x.is("then") || x.is("else")) return -1;
			}
		}
		return -1;
	}

	/** The container after of/in as the script writes it (up to what ends it), or … when it is long */
	private static String quote(List<Tok> t, int from){
		int depth = 0, i = from;
		for(; i<t.size(); i++){
			Tok x = t.get(i);
			if(x.kind==OPEN) depth++;
			else if(x.kind==CLOSE){ if(depth==0) break; depth--; }
			else if(depth==0 && (x.kind==COMMA || x.kind==OPERATOR || x.kind==OTHER || (x.kind==WORD && CONTAINER_ENDS.contains(x.text)))) break;
		}
		return i>from && i-from<=10 && depth==0 ? quote(t, from, i) : "…";
	}

	/** t[from, to) as the script writes it */
	private static String quote(List<Tok> t, int from, int to){
		StringBuilder sb = new StringBuilder();
		Tok prev = null;
		for(int i=from; i<to; i++){
			Tok x = t.get(i);
			if(prev!=null && prev.kind!=OPEN && x.kind!=CLOSE && x.kind!=COMMA && !(x.kind==OPEN && prev.call)) sb.append(' ');
			sb.append(x.kind==STRING ? "\""+x.text+"\"" : x.raw!=null ? x.raw : x.text);
			prev = x;
		}
		return sb.toString();
	}

	private static final class Context {
		final int line;
		final String handler;
		final Names names;
		final Set<String> ownCommands, ownFunctions;
		final Sink sink;
		boolean reported;

		Context(int line, String handler, Names names, Set<String> ownCommands, Set<String> ownFunctions, Sink sink){
			this.line = line;
			this.handler = handler;
			this.names = names;
			this.ownCommands = ownCommands;
			this.ownFunctions = ownFunctions;
			this.sink = sink;
		}

		void error(String message, Object... args){
			if(reported) return; //1行に1つ(最初の原因だけ)
			reported = true;
			sink.report(line, false, message, args);
		}

		void warning(String message, Object... args){
			sink.report(line, true, message, args);
		}

		/** if/else/repeat の行を文と式に分ける */
		void controlLine(List<Tok> t){
			if(t.isEmpty()) return;
			Tok first = t.get(0);
			if(first.is("if")){
				int then = findTop(t, 1, "then");
				List<Tok> condition = t.subList(1, then<0 ? t.size() : then);
				if(!condition.isEmpty()) expression(condition);
				if(then>=0) branch(t.subList(then+1, t.size()));
				return;
			}
			if(first.is("else")){
				List<Tok> rest = t.subList(1, t.size());
				if(!rest.isEmpty() && rest.get(0).is("if")) controlLine(rest);
				else statement(rest);
				return;
			}
			if(first.is("then")){
				branch(t.subList(1, t.size()));
				return;
			}
			if(first.is("repeat")){
				repeat(t);
				return;
			}
			statement(t);
		}

		/** then の後: 「文 [else 文]」 */
		private void branch(List<Tok> t){
			if(t.isEmpty()) return;
			if(t.get(0).is("if")){ controlLine(t); return; }
			int elseAt = findTop(t, 0, "else");
			statement(elseAt<0 ? t : t.subList(0, elseAt));
			if(elseAt>=0) controlLine(t.subList(elseAt, t.size()));
		}

		private void repeat(List<Tok> t){
			if(t.size()<2) return;
			Tok kw = t.get(1);
			if(kw.is("while") || kw.is("until")){
				if(t.size()>2) expression(t.subList(2, t.size()));
			}
			else if(kw.is("with")){
				int eq = -1;
				for(int i=2; i<t.size(); i++) if(t.get(i).text.equals("=")){ eq = i; break; }
				int to = findTop(t, eq<0 ? 2 : eq+1, "to");
				if(eq>0 && to>eq+1){
					int startEnd = to;
					if(t.get(to-1).is("down")) startEnd = to-1;
					if(startEnd>eq+1) expression(t.subList(eq+1, startEnd));
					if(to+1<t.size()) expression(t.subList(to+1, t.size()));
					else error("repeat with has no end value after to.");
				}
			}
			else if(kw.is("for") && t.size()>2 && t.get(2).is("each")){
				//repeat for each item x in … (HyperZebra)
			}
			else if(!kw.is("forever")){
				int from = kw.is("for") ? 2 : 1;
				int end = t.size();
				if(t.get(end-1).is("times")) end--;
				if(end>from) expression(t.subList(from, end));
				else error("repeat needs a count.");
			}
		}

		void statement(List<Tok> t){
			if(t.isEmpty()) return;
			Tok cmd = t.get(0);
			if(cmd.kind!=WORD){
				warning("A statement must start with a command; this line is only a value.");
				return;
			}
			String c = cmd.text;
			int n = t.size();
			if(n==1 && NEEDS_ARGUMENT.contains(c) && !stackHandles(c)){
				error("{0} needs more words.", c);
				return;
			}
			switch(c){
			case "switch": case "case": case "default": case "break": case "try": case "catch": case "finally": case "throw":
			case "local": case "constant":
				return; //OpenXTalk's blocks and declarations, run as written
			case "if": case "else": case "then":
				controlLine(t);
				return;
			case "repeat":
				//"if c then repeat …" / "else repeat …": a repeat that runs to its end repeat on the lines below (HyperCard
				//J-2.3, probes Aol If Then Repeat and E Syntax ThenRepeat; TTalk.openRepeatEnd). analyzeScript pairs it with
				//its end repeat
				repeat(t);
				return;
			case "exit":
				if(n>=2 && t.get(1).is("repeat")) return;
				//exit to top: LiveCode's exit to HyperCard (the runtime takes both)
				if(n>=3 && t.get(1).is("to") && (t.get(2).is("hypercard") || t.get(2).is("top"))) return;
				if(n>=2 && t.get(1).text.equals(handler)) return;
				error("exit must be followed by repeat, {0} or to HyperCard.", handler);
				return;
			case "pass":
				if(n>=2 && t.get(1).text.equals(handler)) return;
				error("pass must name this handler: pass {0}.", handler);
				return;
			case "next":
				if(n>=2 && t.get(1).is("repeat")) return;
				error("next must be next repeat.");
				return;
			case "global":
				//global (the value of nameOfListVar): the global its value names (First Person Demo); global (cdname) declares
				//cdname (HyperCard J-2.3, probe B17 Global Paren): the runtime skips the brackets
				if(n>=3 && t.get(1).kind==OPEN && t.get(2).is("the")) return;
				t = new ArrayList<Tok>(t);
				t.removeIf(w -> w.kind==OPEN || w.kind==CLOSE);
				n = t.size();
				for(int i=1; i<n; i++){
					Tok w = t.get(i);
					boolean nameSlot = (i%2)==1;
					//global "name" も実行系では通る
					if(nameSlot ? (w.kind!=WORD && w.kind!=STRING) : w.kind!=COMMA){
						error("global expects variable names separated by commas.");
						return;
					}
				}
				return;
			case "end": case "on": case "function":
				return;
			}

			boolean builtin = builtinCommands().contains(c) && !stackHandles(c);
			if(builtin) grammar(c, t);
			else if(names!=null && !isKnownCommand(c)){
				warning("No handler, XCMD or built-in command named \"{0}\" was found (typo?).", c, nearCommand(c));
			}
			if(!reported) expression(t.subList(1, n));
		}

		/**
		 * A handler of this script or one on its message path that keeps the message (Names.takenOnPath) takes command c
		 * before HyperZebra does: c is then that handler's call, with whatever it takes (築地より鯛を込めて: TYPE alone, its
		 * stack's on TYPE). Not for the keywords: do, send, global … are never sent as messages (the runtime says "Cannot
		 * understand do").
		 */
		private boolean stackHandles(String c){
			if(KEYWORDS.contains(c)) return false;
			return ownCommands.contains(c) || (names!=null && names.takenOnPath.contains(c));
		}

		private boolean isKnownCommand(String c){
			return ownCommands.contains(c) || names.commands.contains(c) || builtinCommands().contains(c) || CONTROL_WORDS.contains(c);
		}

		/** 打ち間違いと思われるときの正しい名前の候補(ErrorHelp の「〜のつもりですか?」)、無ければ null */
		private String nearCommand(String c){
			HashSet<String> all = new HashSet<String>(builtinCommands());
			all.addAll(ownCommands);
			if(names!=null) all.addAll(names.commands);
			return ErrorHelp.closest(c, all);
		}

		private String nearFunction(String f){
			HashSet<String> all = new HashSet<String>(builtinFunctions());
			all.addAll(ownFunctions);
			if(names!=null) all.addAll(names.functions);
			return ErrorHelp.closest(f, all);
		}

		private boolean isKnownFunction(String f){
			return ownFunctions.contains(f) || (names!=null && names.functions.contains(f)) || builtinFunctions().contains(f);
		}

		/** into, after or before used as a variable: it runs here, but HyperCard says "Expected a valid variable name" */
		private void keywordVariable(Tok w){
			warning("{0} is a keyword: HyperZebra reads it as a variable name here, but HyperCard does not accept it. Use another name.",
					w.raw!=null ? w.raw : w.text);
		}

		/** 組み込みコマンドごとの必須キーワード */
		private void grammar(String c, List<Tok> t){
			int n = t.size();
			switch(c){
			case "put": {
				int dest = findTopAny(t, 1, "into", "after", "before");
				if(dest==1){
					//put before into eDrafts: a variable named before (Mosslight's applyMapSettings). A handler runs it so;
					//HyperCard J-2.3 does not compile the name (probes Z Kw Before/After/Into, Dec 12 2026)
					int next = findTopAny(t, 2, "into", "after", "before");
					if(next>=2 && next<n-1){
						keywordVariable(t.get(1));
						break;
					}
					//into/after/before ごとに別の文(日本語の文面はその語を含まないので {0} にしない)
					error(t.get(1).is("into") ? "put needs a value before into." :
							t.get(1).is("after") ? "put needs a value before after." : "put needs a value before before.");
				}
				else if(dest>0 && dest==n-1) error("put … {0} needs a container.", t.get(dest).text);
				//put eDrafts into before: the same variable written
				else if(dest>0 && dest==n-2 && (t.get(n-1).is("into") || t.get(n-1).is("after") || t.get(n-1).is("before")))
					keywordVariable(t.get(n-1));
				break;
			}
			case "set": {
				int to = findTop(t, 1, "to");
				if(to<0) error("set needs to: set [the] property [of object] to value.");
				else if(to==1 || (to==2 && t.get(1).is("the"))) error("set needs a property name.");
				else if(to==n-1) error("set … to needs a value.");
				break;
			}
			case "add": keyword(t, "to", "add needs the form: add value to container."); break;
			case "subtract": keyword(t, "from", "subtract needs the form: subtract value from container."); break;
			case "multiply": keyword(t, "by", "multiply needs the form: multiply container by value."); break;
			case "divide": keyword(t, "by", "divide needs the form: divide container by value."); break;
			case "wait":
				if((t.get(1).is("until") || t.get(1).is("while")) && n==2)
					error("wait {0} needs a condition.", t.get(1).text);
				break;
			case "advance":
				//advance dialogue [with choice <n>] (DIALOGUE-SPEC-ja.md §3.3)
				if(!t.get(1).is("dialogue") || n>2 && (n<5 || !t.get(2).is("with") || !t.get(3).is("choice")))
					error("Use advance dialogue, or advance dialogue with choice <number or text>");
				break;
			case "start":
				if(n>1 && t.get(1).is("dialogue")){
					if(n<3 || t.get(2).is("with") || t.get(2).is("in") || t.get(n-1).is("with")) error("Use start dialogue \"name\" [with <values>] [in panel \"name\"]");
					break;
				}
				//start task <kind> with <input> [notifying <object>] [for this card] (HyperZebra, ScriptTasks)
				if(n>1 && t.get(1).is("task")){
					if(n>2 && t.get(2).is("function")){
						//start task function <name> with <list> …: the function itself is checked in check() (TaskFunction)
						if(n<4 || t.get(3).kind!=WORD || n<6 || !t.get(4).is("with"))
							error("start task function needs the form: start task function <name> with <list> [notifying <object>] [for this card].");
					}
					else{
						int with = findTop(t, 3, "with");
						int notifying = with<0 ? -1 : findTop(t, with+1, "notifying");
						boolean forCard = n>=4 && t.get(n-3).is("for") && t.get(n-2).is("this") && t.get(n-1).is("card");
						int end = forCard ? n-4 : n-1;
						if(with<0 || with>=end || notifying==with+1) error("start task needs the form: start task <kind> with <input> [notifying <object>] [for this card].");
						else if(notifying>0 && notifying>=end) error("start task … notifying needs an object.");
						else{
							//[sending <data>] [using <method>] [with headers <headers>]: each has a value
							int last = notifying>0 ? notifying-1 : end;
							int[] at = {clause(t, with+1, "sending", null), clause(t, with+1, "using", null), clause(t, with+1, "with", "headers")};
							for(int i=0; i<3; i++){
								if(at[i]<0 || at[i]>last) continue;
								int from = at[i]+(i==2 ? 2 : 1);
								boolean next = from<=last && (from==at[0] || from==at[1] || from==at[2]);
								if(from>last || next){ error("start task: {0} needs a value", i==0 ? "sending" : i==1 ? "using" : "with headers"); break; }
							}
						}
					}
				}
				break;
			case "tween": {
				//tween the loc of sprite "Boy" to 320,200 in 0.5 seconds [with easing "easeOut"] … (TWEEN-SPEC-ja.md §3): the form
				//the line has anyway, whatever its values - a time with its unit, a curve that is there
				boolean timed = false, unit = false;
				for(int in = findTop(t, 2, "in"); in>=0; in = findTop(t, in+1, "in")){
					timed = true;
					if(findTopAny(t, in+2, TweenWords.UNITS)>0) unit = true;
				}
				if(!timed && t.get(1).is("the")) error("Use tween the <property> of <object> to <value> in <time> seconds");
				else if(!timed) error("Use tween <name> from <value> to <value> in <time> seconds");
				else if(!unit) error("tween needs a unit for its time: in 0.5 seconds, in 30 ticks");
				else{
					int with = clause(t, 2, "with", "easing");
					if(with>0 && with+2<n && t.get(with+2).kind==STRING && (with+3==n || TweenWords.OPTIONS.contains(t.get(with+3).text.toLowerCase(Locale.ROOT)))
							&& Easing.named(t.get(with+2).text)==null)
						error("No such easing: {0}. Use one of: {1}", t.get(with+2).text, Easing.words());
				}
				break;
			}
			case "play": {
				//play "Cave" on soundChannel "Music" looping with fade 2 seconds (PlayWords, SOUND-MIXER-SPEC-ja.md §3)
				int on = clause(t, 0, "on", "soundchannel"), fade = clause(t, 0, "with", "fade");
				if(on==1 || fade==1 || on>0 && (on+2>=n || on+2==fade || on+3==n && t.get(on+2).is("looping")))
					error("Use play <sound> on soundChannel <name> [looping] [with fade <time> seconds]");
				else if(fade>0 && findTopAny(t, fade+3, TweenWords.UNITS)<0) error("with fade needs a unit for its time: with fade 2 seconds, with fade 30 ticks");
				break;
			}
			case "walk2d": {
				//walk2D sprite "Cat" to x,y | cell c,r | sprite "Hero" [within d] [at speed s] (PATHFINDING-2D-SPEC-ja.md §3.1)
				int to = findTop(t, 2, "to"), within = to<0 ? -1 : findTop(t, to+2, "within"), speed = to<0 ? -1 : clause(t, to+2, "at", "speed");
				if(to<0 || to==n-1 || within==n-1 || speed>0 && speed+2>=n) error("Use walk2D <sprite> to <x,y, cell c,r or a sprite> [within d] [at speed s]");
				break;
			}
			case "post": {
				//post <data> to URL <url> [with headers <headers>] (OpenXTalk); a handler or an XCMD named post takes its own arguments
				int to = -1;
				for(int i=1; i+1<n; i++) if(t.get(i).is("to") && t.get(i+1).is("url")) to = i;
				if(to==1 || to==n-2) error("Cannot understand post: post <data> to URL <url> [with headers <headers>]");
				break;
			}
			case "invoke":
				//invoke closure <variable> [with <arguments>] [into <variable>] (HyperZebra, TalkClosure)
				if(n>1 && t.get(1).is("closure")){
					int into = findTop(t, 3, "into");
					boolean with = n>3 && t.get(3).is("with");
					if(n<3 || t.get(2).kind!=WORD || (n>3 && !with && into!=3) || (with && (n==4 || into==4)) || (into>=0 && into!=n-2))
						error("invoke closure needs the form: invoke closure <variable> [with <arguments>] [into <variable>]");
				}
				break;
			case "send": {
				int to = findTop(t, 1, "to");
				if(to==1) error("send needs a message.");
				else if(to==n-1) error("send … to needs an object.");
				break;
			}
			}
		}

		/** message: the whole message of the command (one for each command, so that a language can word the form its own way) */
		private void keyword(List<Tok> t, String kw, String message){
			int at = findTop(t, 1, kw);
			if(at<0 || at==1 || at==t.size()-1) error(message);
		}

		/** 演算子の前後の式・括弧の対応・関数名を見る。t はコマンド語を除いた部分 */
		void expression(List<Tok> t){
			for(Tok x : t) if(x.kind==OTHER) return; //[] {} : などを含む式(コレクション)は見ない
			int depth = 0;
			for(int i=0; i<t.size() && !reported; i++){
				Tok x = t.get(i);
				Tok prev = i>0 ? t.get(i-1) : null;
				Tok next = i+1<t.size() ? t.get(i+1) : null;
				if(x.kind==OPEN){
					depth++;
					//"reslist ()": a function called with a space before its empty parentheses (ResGenie) runs as reslist()
					if(next!=null && next.kind==CLOSE && (prev==null || !prev.call && prev.kind!=WORD)){
						error("Empty parentheses.");
					}
					continue;
				}
				if(x.kind==CLOSE){ depth--; continue; }
				if(x.kind==WORD && x.call && !NOT_CALLS.contains(x.text)){
					if(names!=null && !isKnownFunction(x.text)){
						warning("No function handler, XFCN or built-in function named \"{0}\" was found (typo?).", x.text, nearFunction(x.text));
					}
					continue;
				}
				boolean symbol = x.kind==OPERATOR;
				boolean wordOp = x.kind==WORD && WORD_BINARY.contains(x.text);
				if(!symbol && !wordOp) continue;
				boolean unary = x.text.equals("-") || x.text.equals("+");
				if(!unary && !endsOperand(prev)){
					error("Operator {0} has no value before it.", x.text);
					break;
				}
				if(!startsOperand(next)){
					error("Operator {0} has no value after it.", x.text);
					break;
				}
			}
		}

		private static boolean endsOperand(Tok t){
			if(t==null) return false;
			switch(t.kind){
			case NUMBER: case STRING: case CLOSE: return true;
			case WORD: return !BOUNDARIES.contains(t.text) && !WORD_BINARY.contains(t.text) && !t.text.equals("not")
					&& !t.text.equals("the") && !t.text.equals("is");
			default: return false;
			}
		}

		private static boolean startsOperand(Tok t){
			if(t==null) return false;
			switch(t.kind){
			case NUMBER: case STRING: case OPEN: return true;
			case OPERATOR: return t.text.equals("-") || t.text.equals("+");
			case WORD: return !BOUNDARIES.contains(t.text) && !WORD_BINARY.contains(t.text);
			default: return false;
			}
		}
	}

	/** 括弧の外にある最初の語 word の位置。無ければ -1 */
	static int findTop(List<Tok> t, int from, String word){
		int depth = 0;
		for(int i=Math.max(0, from); i<t.size(); i++){
			Tok x = t.get(i);
			if(x.kind==OPEN) depth++;
			else if(x.kind==CLOSE) depth--;
			else if(depth<=0 && x.is(word)) return i;
		}
		return -1;
	}

	/** The first word (and next after it, unless null) outside brackets after the operand that begins at from, or -1 */
	private static int clause(List<Tok> t, int from, String word, String next){
		int depth = 0;
		for(int i=from; i<t.size(); i++){
			Tok x = t.get(i);
			if(x.kind==OPEN) depth++;
			else if(x.kind==CLOSE) depth--;
			else if(depth==0 && i>from && x.is(word) && (next==null || i+1<t.size() && t.get(i+1).is(next))) return i;
		}
		return -1;
	}

	static int findTopAny(List<Tok> t, int from, String... words){
		int best = -1;
		for(String w : words){
			int at = findTop(t, from, w);
			if(at>=0 && (best<0 || at<best)) best = at;
		}
		return best;
	}
}
