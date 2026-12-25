import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Compiles hot blocks of HyperTalk to Java bytecode (hidden classes), which HotSpot then compiles to machine code. TTalk stays
 * the definition of the language: this only takes what it can show to be the same as the interpreter, and everything else
 * goes back to it.
 * <p>A block is what TTalk.doScript runs: a handler body, a repeat body, an if branch. One that was entered
 * {@link #THRESHOLD} times is compiled, the blocks in it as well, so a long loop gets its body compiled while it runs. Only an
 * object's own script is compiled (do and send texts are not).
 * <ul>
 * <li>Each block is a static method with the shape of TTalk.doScriptLines: the same Result, the same ret codes, one try/catch
 *     around it that ends in handleScriptError with the statement's line. Control flow (if, repeat, exit, next) is compiled.
 * <li>Any other statement runs as doScriptLines(line, line): the interpreter itself, with its debugger, speed limit and error
 *     handling, at about the speed it had.
 * <li>The fast statements (put into a variable or a chunk of one, get, add... to a variable, put before/after, return) compute
 *     only with pure helpers on the value strings the interpreter would have. Those give null for anything out of the ordinary
 *     (no such variable, text in arithmetic, an error); nothing has been changed by then, so the statement simply runs in the
 *     interpreter, which does what it always does, error message included.
 * <li>A function that is not in {@link #PURE_FUNCTIONS} is called as the interpreter calls it, and its statement goes on compiled.
 *     Such a call cannot be undone: if the interpreter has to finish that statement, TTalk.funcReplay gives it the calls
 *     already made (see {@link Sim#checkCallOrder}).
 * </ul>
 * <b>Values are strings, numbers only where the string cannot be told:</b> a value that passes through text expressions is the
 * string Evalution would have, as number to text and back is lossy by design (raw and formatted numbers, "13.0" as a real,
 * interned integer literals). But the string of a computed number follows from its double and whether it is a real
 * ({@link #norm}, {@link #rawText}), and it reads back as the same, so arithmetic, comparisons and the math functions work on
 * doubles ({@link Node#emitNumber}), which is how the interpreter computes as well, and a variable given a computed number holds
 * it in {@link Frame#numbers} and gets its string when anything else wants to see it ({@link #sync}, before every way out of
 * compiled code, and {@link #writeBack}).
 * <p><b>How an expression is read:</b> {@link Sim} runs the passes of Evalution2 over the words at compile time, in the same order
 * and with the same scans, giving a tree instead of a value. Whatever a pass would treat specially is rejected, and the
 * statement stays with the interpreter. Evaluation order does not matter as all the nodes are pure.
 * <p><b>What can invalidate it:</b> the script changing (OObject.jit is dropped), a handler on the message path taking over
 * put/add/... ({@link #pathClear}), a stack's externals changing, and the states in {@link #slow}: a compiled block checks
 * them before each statement and the interpreter takes over from there on.
 * <p>Settings: PCARD.talkJit (Preferences), -Dhz.talk.jit=false, -Dhz.talk.jitthreshold=N, -Dhz.talk.jittrace=true.
 * <p><b>Ahead of time (the web player):</b> Export for Web compiles every block of the stack's scripts with the same {@link Gen}
 * (TalkJitAot, on the desktop) into ordinary classes that TeaVM builds into the player's Wasm with the rest of the core. The
 * runtime here is the same: {@link #aotScript} registers a script's code by its text, and a script whose text, words and
 * constants are not exactly those it was compiled from runs in the interpreter ({@link Aot}). The player has no {@link #compiler}.
 */
final class TalkJit {
	private TalkJit(){}

	/** What separates a script line's words (through Platform.regex: TeaVM's engine refuses \p{N}) */
	private static final java.util.regex.Pattern NON_WORD = java.util.regex.Pattern.compile(Platform.get().regex("[^\\p{L}\\p{N}_]+"));

	private static final boolean FORCED_OFF = "false".equals(System.getProperty("hz.talk.jit"));
	/** Whether hot blocks are compiled and run compiled. */
	static volatile boolean enabled = !FORCED_OFF;
	static void setEnabled(boolean on){ enabled = on && !FORCED_OFF; }

	static final int THRESHOLD = Math.max(1, Integer.getInteger("hz.talk.jitthreshold", 30));
	static final boolean TRACE = Boolean.getBoolean("hz.talk.jittrace");
	/** Compiled methods over this many bytes continue in another method: HotSpot leaves methods above 8000 interpreted. */
	private static final int SEGMENT_BYTES = 5500;
	private static final int MAX_EXPRESSION_DEPTH = 40;

	/** Bumped when a script changes (its handlers with it), for {@link #pathClear}. */

	static volatile int compiled, failures;
	/** Calls compiled in place (Inline), counted as they are compiled; and the times their site held (for the tests) */
	static volatile int inlinedCalls, inlinedRuns;
	private static int failureReports;

	/** Generated classes implement this. */
	interface Code {
		Result run(Frame f) throws xTalkException;
		/** Ahead-of-time code (TalkJitAot): the code of entry {@code which} of the same script */
		default Code entry(int which){ return null; }
	}

	/** Compiles a block at run time: the desktop's (Gen to a hidden class, {@link #compileHidden}); null in the web player, which runs
	 *  only the code compiled when the stack was exported */
	interface Compiler { Code compile(ScriptCode sc, OObject object, int start, int end, MemoryData mem, boolean counted) throws Throwable; }
	static volatile Compiler compiler;
	private static volatile boolean compilerAsked;
	/** Sets the run-time compiler (null: none, as in the web player) instead of the UiHost's */
	static void useCompiler(Compiler c){ compiler = c; compilerAsked = true; }

	/** What is known of one script. */
	static final class ScriptCode {
		final ArrayList<String> scriptList;
		final Rsrc rsrc;
		final int xcmdGeneration;
		/** by first line */
		final Block[] blocks;
		/** The repeat statements that go on compiled (TTalk.compiledLoop), by first line */
		final Block[] loops;
		/** The variable names of its compiled code: a variable is a number in the code, {@link Frame#slots} finds it. */
		final ArrayList<String> names = new ArrayList<String>();
		final HashMap<String,Integer> nameIndex = new HashMap<String,Integer>();
		final ArrayList<Object> constants = new ArrayList<Object>();
		/** Ahead-of-time code of this script by {@link Aot#key}, or null (compiled at run time if at all) */
		HashMap<Long,Code> aotCodes;
		/** The string constants of ahead-of-time code, interned as ldc would give them (Gen.ldc) */
		String[] strings;
		/** It had ahead-of-time code that did not fit what is here (Aot.attach) */
		boolean aotRefused;
		/** By line, ahead of time: 0 not asked, 1 the interpreter read it as compiled code has it, 2 otherwise (readAs) */
		byte[] lineState;
		/** pathClear's last answer for this script's object */
		PathState path;
		/** By variable: 1 + where it was among the globals (TTalk.globalData) last time, while its variableVersion is this one;
		 *  each look checks the name there (globals are added at the end, and a removal changes the version) */
		int[] globalSlots;
		int globalSlotsVersion;

		ScriptCode(ArrayList<String> scriptList, Rsrc rsrc, int xcmdGeneration){
			this.scriptList = scriptList;
			this.rsrc = rsrc;
			this.xcmdGeneration = xcmdGeneration;
			blocks = new Block[scriptList.size()];
			loops = new Block[scriptList.size()];
		}

		private final HashMap<String,Boolean> notDeclared = new HashMap<String,Boolean>();
		private Boolean scriptLocals;

		/** Whether a line of the script starts with local (OpenXTalk: a variable of the script, which a handler of it that is
		 *  called changes for its caller too; or the handler's own, taken alike) */
		boolean anyLocalLine(){
			if(scriptLocals==null){
				boolean any = false;
				for(String line : scriptList){
					String t = line.stripLeading();
					if(t.length()>=5 && t.regionMatches(true, 0, "local", 0, 5) && (t.length()==5 || !Character.isLetterOrDigit(t.charAt(5)) && t.charAt(5)!='_')){ any = true; break; }
				}
				scriptLocals = any;
			}
			return scriptLocals;
		}

		/** Whether no line can make the word a variable through a fast statement, which adds nothing to the handler's set:
		 *  it never stands where ScriptEditor.checkWordsLine2 declares one, after into, to... (comments and quoted text count too). */
		boolean neverDeclared(String word){
			return notDeclared.computeIfAbsent(word, w -> {
				for(String line : scriptList){
					String[] words = NON_WORD.split(line.toLowerCase(Locale.ROOT));
					for(int i=1; i<words.length; i++){
						//(on name / function name: the handler's name is no variable)
						if(words[i].equals(w) && (VARIABLE_MAKERS.contains(words[i-1]) || DECLARING_LINES.contains(words[0]) && (i>1 || words[0].equals("global")))) return false;
					}
				}
				return true;
			});
		}

		int variable(String name){
			String lower = name.toLowerCase();
			Integer i = nameIndex.get(lower);
			if(i==null){ i = names.size(); names.add(lower); nameIndex.put(lower, i); }
			return i;
		}
	}

	private static final java.util.Set<String> VARIABLE_MAKERS = java.util.Set.of("into", "after", "before", "to", "from");
	/** Words of the language that are not in TTalk.commandSet */
	/** Words CommandExecStatement reads as statements of their own when no handler takes them (oxtWindowVerb, thrown) */
	private static final java.util.Set<String> VERB_STATEMENTS = java.util.Set.of("split", "filter", "combine", "modal", "modeless", "palette",
		"sheet", "drawer", "toplevel", "pulldown", "popup", "throw");
	private static final java.util.Set<String> NO_MESSAGES = java.util.Set.of("end", "on", "function", "exit", "next", "pass", "return", "repeat", "if", "version", "switch", "case", "default", "break", "local", "constant", "try", "catch", "finally");
	/** Parameters and the like */
	private static final java.util.Set<String> DECLARING_LINES = java.util.Set.of("on", "function", "global");

	/** One block's run count and code. */
	private static final class Block {
		final int end;
		int count;
		Code code;
		boolean failed;
		Block(int end){ this.end = end; }
	}

	private static final int[] NO_INTS = new int[0];
	private static final double[] NO_NUMBERS = new double[0];

	/** The state of a running handler that compiled code needs; one per MemoryData (a handler's call). */
	static final class Frame {
		final TTalk talk;
		final ScriptCode sc;
		final OObject object, target;
		final String message;
		final ArrayList<String> scriptList;
		final MemoryData mem;
		final String[] params;
		final int mode;
		/** Where each variable of {@link ScriptCode#names} is: 0 unknown, n>0 local n-1, n<0 global -n-1. */
		int[] slots;
		int version, globalVersion;
		/** The calls of the statement being run, for the interpreter if it has to finish it (TTalk.funcReplay): name, params, Result */
		ArrayList<Object[]> calls;
		/** A command whose arguments make calls: how many of {@link #calls} belong to the arguments it has computed so far */
		int callsMark;
		/** By line: the chunks of a repeat for each running in this frame (eachStart) */
		Object[] each;
		/** loneArgument's variable held a computed number just now; the arguments of the next call (rawCall) and of the command
		 *  (rawCommand) that are such numbers, unformatted: their bits go into the mask */
		boolean loneRaw;
		int callRaw, commandRaw;
		/** By variable: {@link #NUMBER} and the rest, and the number of one that has it. Only while compiled code runs: see {@link #sync}. */
		int[] tags = NO_INTS;
		double[] numbers = NO_NUMBERS;
		/** The variables with a tag */
		int[] tagged = NO_INTS;
		int taggedCount;
		/** The number {@link #parse} read */
		double number;
		/** {@link #slow} and {@link #pathClear} have been asked and nothing has happened since; functions: {@link #functionsClear} */
		boolean checked, functions;
		/** The constants' names (one, up, empty…: {@link #constantBit}) that are variables of the handler now; asked again when
		 *  mem.variableVersion is another one ({@link #constantsPlain}) */
		long constantNames;
		int constantNamesVersion = -1;
		/** {@link #tick} */
		int passes;
		/** A fast statement's Result is owed to TTalk.lastResult */
		boolean done;
		/** Where a counted loop goes on from (TTalk.compiledCount) */
		int loopFrom, loopTo;

		Frame(TTalk talk, ScriptCode sc, OObject object, OObject target, String message, MemoryData mem, String[] params, int mode){
			this.talk = talk;
			this.sc = sc;
			this.object = object;
			this.target = target;
			this.message = message;
			this.scriptList = sc.scriptList;
			this.mem = mem;
			this.params = params;
			this.mode = mode;
			slots = new int[Math.max(8, sc.names.size())];
			version = mem.variableVersion;
			globalVersion = TTalk.globalData.variableVersion;
		}

		boolean same(ScriptCode sc, OObject object, OObject target, String message, String[] params, int mode){
			return this.sc==sc && this.object==object && this.target==target && this.message==message && this.params==params && this.mode==mode;
		}
	}

	// ------------------------------------------------------------------ entering compiled code

	/** Runs the block if it is compiled; null: run it in the interpreter. */
	static Result enter(TTalk talk, OObject object, OObject target, String message, ArrayList<String> scriptList, int start, int end,
			MemoryData mem, String[] params, int mode) throws xTalkException {
		if(start>end || mem==null || mode!=0 || TTalk.evalDepth!=0) return null;
		ScriptCode sc = scriptCode(object, scriptList);
		Block block = sc.blocks[start];
		if(block==null || block.end!=end) sc.blocks[start] = block = new Block(end);
		return run(block, sc, talk, object, target, message, start, end, mem, params, mode, false, false, 0, 0);
	}

	/** The repeat statement from {@code line} to {@code endRepeat} as a block; see TTalk.compiledLoop */
	static Result enterLoop(TTalk talk, OObject object, OObject target, String message, ArrayList<String> scriptList, int line, int endRepeat,
			MemoryData mem, String[] params, int mode) throws xTalkException {
		if(mem==null || mode!=0 || TTalk.evalDepth!=0) return null;
		ScriptCode sc = scriptCode(object, scriptList);
		Block block = sc.loops[line];
		if(block==null || block.end!=endRepeat) sc.loops[line] = block = new Block(endRepeat);
		return run(block, sc, talk, object, target, message, line, endRepeat, mem, params, mode, true, false, 0, 0);
	}

	/** The rest of a repeat with or repeat n times; see TTalk.compiledCount */
	static Result enterCount(TTalk talk, OObject object, OObject target, String message, ArrayList<String> scriptList, int line, int endRepeat, int from, int to,
			MemoryData mem, String[] params, int mode) throws xTalkException {
		if(mem==null || mode!=0 || TTalk.evalDepth!=0) return null;
		ScriptCode sc = scriptCode(object, scriptList);
		Block block = sc.loops[line];
		if(block==null || block.end!=endRepeat) sc.loops[line] = block = new Block(endRepeat);
		return run(block, sc, talk, object, target, message, line, endRepeat, mem, params, mode, true, true, from, to);
	}

	private static ScriptCode scriptCode(OObject object, ArrayList<String> scriptList){
		//a behavior's script keeps its code per object that runs it (TTalk.BehaviorCode)
		OObject holder = TTalk.codeOf(object, scriptList);
		if(holder==null) holder = object;
		ScriptCode sc = holder.jit;
		OStack stack = HZ.stack();
		Rsrc rsrc = stack!=null ? stack.rsrc : null;
		if(sc==null || sc.scriptList!=scriptList || sc.blocks.length!=scriptList.size() || sc.rsrc!=rsrc || sc.xcmdGeneration!=Rsrc.xcmdGeneration){
			holder.jit = sc = new ScriptCode(scriptList, rsrc, Rsrc.xcmdGeneration);
			if(!AOT.isEmpty()) Aot.attach(sc, object);
		}
		return sc;
	}

	private static Result run(Block block, ScriptCode sc, TTalk talk, OObject object, OObject target, String message, int start, int end,
			MemoryData mem, String[] params, int mode, boolean loop, boolean counted, int from, int to) throws xTalkException {
		//the web player: a loop TalkWasmLoops has (or has not decided on yet) goes on in the interpreter, pass by pass, through it
		//the desktop too (TalkWasmJvm): a loop over arrays of pixels is TalkWasmLoops'
		if(loop && (sc.aotCodes!=null || TalkWasm.backend!=null) && TalkWasmLoops.taken(object, sc.scriptList, start)!=0) return null;
		Code code = block.code;
		if(code==null){
			if(block.failed) return null;
			if(sc.aotCodes!=null){ //compiled when the stack was exported: no run-time compiler, no threshold
				code = sc.aotCodes.get(Aot.key(counted, start, end));
				if(code==null){ block.failed = true; return null; }
				block.code = code;
			}
			else{
				if(!compilerAsked){ compilerAsked = true; if(compiler==null) compiler = UiHost.get().talkJitCompiler(); }
				if(compiler==null || ++block.count<THRESHOLD) return null;
				code = compile(sc, block, object, start, end, mem, counted);
				if(code==null) return null;
			}
		}
		if(slow(object)) return null;
		Frame frame = mem.jitFrame;
		if(frame==null || !frame.same(sc, object, target, message, params, mode))
			mem.jitFrame = frame = new Frame(talk, sc, object, target, message, mem, params, mode);
		frame.loopFrom = from;
		frame.loopTo = to;
		Result r = null;
		try{ r = code.run(frame); }
		finally{ sync(frame); }
		return r==NOTHING ? new Result() : r;
	}

	private static Code compile(ScriptCode sc, Block block, OObject object, int start, int end, MemoryData mem, boolean counted) {
		try{
			Code code = compiler.compile(sc, object, start, end, mem, counted);
			block.code = code;
			compiled++;
			return code;
		}catch(Throwable t){
			block.failed = true;
			failures++;
			if(failureReports++<10) System.err.println("[talk jit] cannot compile lines "+(start+1)+"-"+(end+1)+" (interpreted): "+t);
			if(TRACE) t.printStackTrace();
			return null;
		}
	}

	/** The desktop's {@link #compiler}: Gen's class as a hidden class of this package (only the desktop installs it: the web player
	 *  has no class definition at run time) */
	static Code compileHidden(ScriptCode sc, OObject object, int start, int end, MemoryData mem, boolean counted) throws Throwable {
		long t0 = System.nanoTime();
		Gen gen = new Gen(sc, object, mem);
		gen.goesOnAt = counted ? start : -1;
		byte[] bytes = gen.generate(start, end);
		Class<?> cls = Hidden.LOOKUP.defineHiddenClass(bytes, true).lookupClass();
		Code code = (Code)cls.getDeclaredConstructor().newInstance();
		if(TRACE) System.err.printf("[talk jit] %s lines %d-%d: %d bytes, %d fast, %d interpreted, %d us%n", object.getShortName(), start+1, end+1,
			bytes.length, gen.fastStatements, gen.slowStatements, (System.nanoTime()-t0)/1000);
		return code;
	}
	private static final class Hidden { static final java.lang.invoke.MethodHandles.Lookup LOOKUP = java.lang.invoke.MethodHandles.lookup(); }

	// ------------------------------------------------------------------ ahead of time (the web player)

	/** The scripts compiled when the stack was exported, by their text (OObject.setScript's lines joined by returns) */
	static final HashMap<String,Aot> AOT = new HashMap<String,Aot>();
	/** Development counters: scripts registered, scripts that took their code, scripts that ran interpreted because something differed */
	static int aotScripts, aotAttached, aotRefused;

	/** Called by the generated TalkAot classes (TalkAotIndex.install): a script's code, its text and its data in pieces (a class
	 *  file's string constant holds at most 65535 bytes) */
	static void aotScript(Code proto, String[] text, String[] data){
		AOT.put(String.join("", text), new Aot(proto, String.join("", data)));
		aotScripts++;
	}

	/**
	 * One script's ahead-of-time code. Its data (TalkJitAot writes it) holds what Gen took from the script at export and what it
	 * left in ScriptCode: the variable names in their order, the string constants, the entries (block, counted loop), the constants
	 * (global names, a statement's words, an if branch) as how to make them again here, and a print of every text whose words the
	 * code depends on. The code is used only if every print is the same here: the words depend on the stacks' externals too.
	 * Fields are length:text so any text fits.
	 */
	static final class Aot {
		final Code proto;
		final String data;
		/** The last check of the prints: for this current stack's resources and externals */
		private Rsrc checkedRsrc;
		private int checkedGeneration = -1;
		private boolean checkedSame;

		Aot(Code proto, String data){ this.proto = proto; this.data = data; }

		static long key(boolean counted, int start, int end){ return (counted ? 1L<<62 : 0) | ((long)start<<31) | end; }

		/** Gives a new ScriptCode the script's code, or leaves it to the interpreter (and to nothing else: the player has no compiler) */
		static void attach(ScriptCode sc, OObject object){
			Aot a = AOT.get(String.join("\n", sc.scriptList));
			if(a==null) return;
			boolean taken = false;
			try{ taken = a.apply(sc, object); }
			catch(xTalkException | RuntimeException e){ taken = false; }
			if(taken){ aotAttached++; return; }
			aotRefused++;
			sc.aotCodes = null;
			sc.strings = null;
			sc.constants.clear();
			sc.aotRefused = true;
		}

		private boolean apply(ScriptCode sc, OObject object) throws xTalkException {
			Fields r = new Fields(data);
			if(!r.next().equals("hzaot1")) return false;
			int names = r.number();
			if(!sc.names.isEmpty()) return false;
			for(int i=0; i<names; i++) if(sc.variable(r.next())!=i) return false;
			String[] strings = new String[r.number()];
			for(int i=0; i<strings.length; i++) strings[i] = r.next().intern(); //what ldc gives on the JVM: the interned string
			int entries = r.number();
			HashMap<Long,Code> codes = new HashMap<Long,Code>();
			for(int i=0; i<entries; i++){
				boolean counted = r.number()!=0;
				int start = r.number(), end = r.number();
				Code code = proto.entry(i);
				if(code==null) return false;
				codes.put(key(counted, start, end), code);
			}
			int constants = r.number();
			ArrayList<String[]> recipes = new ArrayList<String[]>();
			for(int i=0; i<constants; i++){
				String kind = r.next();
				int fields = kind.equals("N") || kind.equals("V") || kind.equals("I") ? r.number() : kind.equals("W") ? 2 : 3;
				String[] recipe = new String[fields+1];
				recipe[0] = kind;
				for(int k=1; k<=fields; k++) recipe[k] = r.next();
				recipes.add(recipe);
			}
			int checks = r.number();
			String[][] prints = new String[checks][];
			for(int i=0; i<checks; i++) prints[i] = new String[]{r.next(), r.next(), r.next()};
			if(!r.done()) return false;
			if(!samePrints(sc, prints)) return false;
			for(String[] recipe : recipes){
				Object constant = make(sc, object, recipe);
				if(constant==null) return false;
				sc.constants.add(constant);
			}
			sc.strings = strings;
			sc.aotCodes = codes;
			return true;
		}

		/** The words of each text Gen read are the same here (the tokenizer looks at the current stack's externals as well) */
		private boolean samePrints(ScriptCode sc, String[][] prints){
			if(checkedRsrc==sc.rsrc && checkedGeneration==sc.xcmdGeneration) return checkedSame;
			boolean same = true;
			for(String[] p : prints){
				String text = p[1].startsWith("L") ? lineAt(sc.scriptList, p[1]) : p[1].substring(1);
				if(text==null || !Long.toString(tokenPrint(text, p[0].equals("1"))).equals(p[2])){ same = false; break; }
			}
			checkedRsrc = sc.rsrc;
			checkedGeneration = sc.xcmdGeneration;
			checkedSame = same;
			return same;
		}

		private static String lineAt(ArrayList<String> script, String ref){
			int line = Integer.parseInt(ref.substring(1));
			return line>=0 && line<script.size() ? script.get(line) : null;
		}

		/** A constant of ScriptCode.constants made again as Gen made it: N names (global), W isCmd text (words), B line end ordinal (if branch) */
		private static Object make(ScriptCode sc, OObject object, String[] recipe) throws xTalkException {
			switch(recipe[0]){
			case "N": return Arrays.copyOfRange(recipe, 1, recipe.length);
			case "W": return words(recipe[2], recipe[1].equals("1"));
			case "V":{
				return words(recipe[2], recipe[1].equals("1"), new TreeSet<String>(Arrays.asList(recipe).subList(3, recipe.length)));
			}
			case "I": return InlineSite.read(recipe, new int[]{1});
			case "B":{
				int line = Integer.parseInt(recipe[1]), end = Integer.parseInt(recipe[2]), ordinal = Integer.parseInt(recipe[3]);
				if(line<0 || line>=sc.scriptList.size()) return null;
				Words w = words(sc.scriptList.get(line), true);
				ArrayList<TTalk.IfBranch> branches = new ArrayList<TTalk.IfBranch>();
				ifBranches(TTalk.cachedIfStructure(object, sc.scriptList, line, end, w.words, w.types), branches);
				return ordinal>=0 && ordinal<branches.size() ? branches.get(ordinal) : null;
			}
			default: return null;
			}
		}
	}

	/** The branches of an if, nested ones after the one they are in: how Gen counts a branch it keeps (Aot's B constants) */
	static void ifBranches(TTalk.IfStructure structure, ArrayList<TTalk.IfBranch> out){
		for(TTalk.IfBranch b : structure.branches){
			out.add(b);
			if(b.nested!=null) ifBranches(b.nested, out);
		}
	}

	/** The words of a text not yet run, as the interpreter reads them when no word of it is a variable yet */
	static Words words(String text, boolean isCmd){ return words(text, isCmd, new TreeSet<String>()); }
	/** The same when only these words are variables */
	private static Words words(String text, boolean isCmd, TreeSet<String> variables){
		Words w = new Words(new ArrayList<String>(), new ArrayList<TTalk.wordType>());
		TTalk.fullresolution(text, w.words, w.types, new TreeSet<String>(variables), isCmd);
		w.text = text;
		w.isCmd = isCmd;
		if(!variables.isEmpty()) w.variables = variables;
		return w;
	}

	/**
	 * What the code compiled from a text depends on in its words: its words and their kinds when none of them is a variable, the
	 * variables reading it declares, and the words when all the words the tokenizer asks about are variables. The same on the
	 * desktop when the stack is exported and in the player, or the player interprets the script.
	 */
	static long tokenPrint(String text, boolean isCmd){
		long h = 0xcbf29ce484222325L;
		TreeSet<String> declared = new TreeSet<String>();
		ArrayList<String> w = new ArrayList<String>();
		ArrayList<TTalk.wordType> t = new ArrayList<TTalk.wordType>();
		TTalk.fullresolution(text, w, t, declared, isCmd);
		h = print(h, w, t);
		for(String d : declared) h = print(h, d);
		h = print(h, "\u0001");
		ArrayList<String> w2 = new ArrayList<String>();
		ArrayList<TTalk.wordType> t2 = new ArrayList<TTalk.wordType>();
		TTalk.fullresolution(text, w2, t2, new TreeSet<String>(TTalk.variableCandidates(text, isCmd)), isCmd);
		return print(h, w2, t2);
	}
	private static long print(long h, ArrayList<String> words, ArrayList<TTalk.wordType> types){
		h = print(h, Integer.toString(words.size()));
		for(int i=0; i<words.size(); i++){
			h = print(h, words.get(i));
			h = print(h, types.get(i).name());
		}
		return h;
	}
	private static long print(long h, String s){
		for(int i=0; i<s.length(); i++){ h ^= s.charAt(i); h *= 0x100000001b3L; }
		h ^= 0xffff;
		return h*0x100000001b3L;
	}

	/** length:text fields */
	static final class Fields {
		private final String s;
		private int at;
		Fields(String s){ this.s = s; }
		String next(){
			int colon = s.indexOf(':', at);
			int n = Integer.parseInt(s.substring(at, colon));
			String v = s.substring(colon+1, colon+1+n);
			at = colon+1+n;
			return v;
		}
		int number(){ return Integer.parseInt(next()); }
		boolean done(){ return at==s.length(); }
		static void put(StringBuilder b, String v){ b.append(v.length()).append(':').append(v); }
		static void put(StringBuilder b, long v){ put(b, Long.toString(v)); }
	}

	// ------------------------------------------------------------------ guards

	/** The interpreter has to run the statements: an abort, the debugger, the speed limit, a numberFormat of the script. */
	private static boolean slow(OObject object){
		return !enabled || TTalk.stop || TTalk.tracemode!=0 || TTalk.hasCheckpoints(object) || TTalk.numFormat!=TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE ||
			StackSpeed.limited() || TTalk.abandonedThread();
	}
	/** Before a control line: compiled code goes on only when false. */
	static boolean slow(Frame f) throws xTalkException {
		if(f.checked) return false;
		if(slow(f.object)) return true;
		check(f);
		return false;
	}

	/** Before a fast statement: nothing in {@link #slow} and nobody takes over the command. */
	static boolean fast(Frame f) throws xTalkException { return f.checked || check(f); }

	/** All these change by what compiled code does not do itself, so the answer holds until it leaves ({@link #sync}) or {@link #tick} wants a new one. */
	private static boolean check(Frame f) throws xTalkException {
		if(slow(f.object)) return false;
		if(UiHost.get().xcmd68kHasSessionsHint()){
			sync(f);
			UiHost.get().xcmd68kPumpIfDue();
		}
		if(f.talk.sendPending() || !pathClear(f.sc, f.object)) return false;
		f.functions = f.sc.path.functionsClear;
		f.checked = true;
		return true;
	}

	/** Each pass of a compiled loop: every so often it asks again, for an abort or the debugger */
	static void tick(Frame f){
		if(--f.passes<0){
			f.passes = PASSES_CHECKED;
			f.checked = false;
		}
	}
	private static final int PASSES_CHECKED = 255;

	/** Before an expression that calls built-in functions directly: nobody takes over those either. */
	static boolean functionsClear(Frame f){
		if(f.checked) return f.functions;
		pathClear(f.sc, f.object);
		return f.sc.path.functionsClear;
	}

	private static final String[] COMMANDS = {"put", "get", "add", "subtract", "multiply", "divide"};
	/** A compiled set of a shape's property (Gen.planSetShape, setShape): no message is called that */
	static final String SET_SHAPE = "\u0001set shape";
	/** The properties planSetShape takes, and the ones whose value is a point or rectangle of items with commas between */
	private static final java.util.Set<String> SET_SHAPE_POINTS = java.util.Set.of("loc", "location", "topleft", "botright", "bottomright", "rect", "rectangle");
	private static final java.util.Set<String> SET_SHAPE_PROPERTIES = java.util.Set.of("loc", "location", "topleft", "botright", "bottomright", "rect", "rectangle",
		"left", "top", "right", "bottom", "width", "height", "opacity", "visible", "rotation", "path");
	private static final java.util.Set<String> SET_SHAPE_OWNERS = java.util.Set.of("card", "cd", "background", "bkgnd", "bg");
	/** Built-in functions without side effects: run directly, and again in the interpreter if need be (a second random is as good
	 *  as the first: Math.random, nothing a script can seed). */
	private static final java.util.Set<String> PURE_FUNCTIONS = java.util.Set.of("abs", "annuity", "atan", "average", "compound", "cos", "exp", "exp1", "exp2",
		"ln", "ln1", "log2", "max", "min", "random", "round", "sin", "sqrt", "sum", "tan", "trunc", "length", "offset", "chartonum", "numtochar");
	/** Built-in functions of text whose value follows from their arguments alone, nothing changed, nothing read but them: run
	 *  directly as PURE_FUNCTIONS are, but only as name(…) (the web player's JSONValue, replaceText, compress… were each a
	 *  message up the path with the rest of the statement in the interpreter). */
	private static final java.util.Set<String> TEXT_FUNCTIONS = java.util.Set.of("jsonvalue", "jsontoarray", "arraytojson", "replacetext", "textencode", "textdecode",
		"compress", "decompress", "base64encode", "base64decode", "md5digest", "sha1digest", "messagedigest", "binaryencode", "bytetonum",
		"numtobyte", "byteoffset");
	/** Called directly (PURE_FUNCTIONS or TEXT_FUNCTIONS) */
	private static boolean direct(String name){ return PURE_FUNCTIONS.contains(name) || TEXT_FUNCTIONS.contains(name); }
	/** the ticks and the like: functions of the "the" pass of evalProperties, which calls them without a message */
	private static final java.util.Set<String> CLOCK_FUNCTIONS = java.util.Set.of("ticks", "seconds", "secs", "milliseconds");
	/** Functions of the THE_FUNC pass that read the host and give text (no message either): the keysDown of a game's every tick */
	private static final java.util.Set<String> HOST_FUNCTIONS = java.util.Set.of("keysdown");
	private record PathState(OObject object, OStack stack, OCard card, int epoch, int xcmdGeneration, OStack[] using, boolean clear, boolean functionsClear) {}
	/** (Kept by ScriptCode.path, one per script: a handler that sends to another object's handler in a loop asked again at every call
	 *  with a single one) */
	private static final OStack[] NO_STACKS = new OStack[0];

	/** No handler on the message path and no XCMD catches the commands fast statements run (as CommandExecStatement looks). */
	private static boolean pathClear(ScriptCode sc, OObject object){
		PathState s = sc.path;
		OStack stack = HZ.stack();
		OCard card = stack==null ? null : stack.curCard;
		ArrayList<OStack> using = stack==null ? null : stack.usingStacks;
		if(s!=null && s.object==object && s.stack==stack && s.card==card && s.epoch==HZ.scriptEpoch && s.xcmdGeneration==Rsrc.xcmdGeneration && sameStacks(s.using, using))
			return s.clear;
		int epoch = HZ.scriptEpoch, generation = Rsrc.xcmdGeneration;
		boolean clear = true;
		for(int i=0; clear && i<COMMANDS.length; i++) clear = TTalk.commandHandlerKind(COMMANDS[i], object)==0;
		OStack[] copy = using==null || using.isEmpty() ? NO_STACKS : using.toArray(new OStack[0]);
		boolean functions = functionsClear(object, stack);
		sc.path = new PathState(object, stack, card, epoch, generation, copy, clear, functions);
		return clear;
	}

	/** The message of a function call goes along the path of commandHandlerKind when the running handler's stack is the current one
	 *  or in use by it; elsewhere it has a path of its own. */
	private static boolean functionsClear(OObject object, OStack stack){
		OObject owner = object;
		while(owner!=null && !(owner instanceof OStack)) owner = owner.parent;
		if(owner!=stack && (stack==null || stack.usingStacks==null || !stack.usingStacks.contains(owner))) return false;
		for(String name : PURE_FUNCTIONS){
			if(TTalk.commandHandlerKind(name, object)!=0 || UiHost.get().tXcmdExternalOwner(name, "function")!=null) return false;
		}
		for(String name : TEXT_FUNCTIONS){
			if(TTalk.commandHandlerKind(name, object)!=0 || UiHost.get().tXcmdExternalOwner(name, "function")!=null) return false;
		}
		return true;
	}

	private static boolean sameStacks(OStack[] a, ArrayList<OStack> b){
		int n = b==null ? 0 : b.size();
		if(a.length!=n) return false;
		for(int i=0; i<n; i++) if(a[i]!=b.get(i)) return false;
		return true;
	}

	// ------------------------------------------------------------------ the interpreter, called from compiled code

	/**
	 * Compiled code is about to leave, for the interpreter or for good: the variables get their strings, and whatever looks at
	 * them finds what the interpreter would have left (a handler it calls, the debugger, do, an XCMD). When it comes back to
	 * compiled code all this has been done again by whatever compiled code ran in between, so nothing is held then: a variable has
	 * a tag only in a stretch of compiled code without a way out, and two handlers never hold a global at the same time.
	 */
	static void sync(Frame f) throws xTalkException {
		f.checked = false;
		if(f.done){
			f.done = false;
			TTalk.lastResult = new Result();
		}
		int n = f.taggedCount;
		if(n==0) return;
		f.taggedCount = 0;
		int[] tags = f.tags, tagged = f.tagged;
		for(int i=0; i<n; i++){
			int v = tagged[i];
			if((tags[v]&DIRTY)!=0) writeBack(f, v, slot(f, v));
			tags[v] = 0;
		}
	}

	/** A statement of one line, in the interpreter. */
	static final java.util.concurrent.ConcurrentHashMap<String,long[]> PROF = new java.util.concurrent.ConcurrentHashMap<>();
	static final boolean PROFILING = Boolean.getBoolean("hz.talk.jitprofile");
	private static volatile boolean profileHooked;
	/** -Dhz.talk.jitprofile: the lines compiled code left to the interpreter, most time first, as the program quits */
	static void dumpProfile(){ PROF.entrySet().stream().sorted((a,b)->Long.compare(b.getValue()[1],a.getValue()[1])).limit(70).forEach(e->System.err.println("PROF "+e.getValue()[0]+" "+e.getValue()[1]/1000+"us "+e.getKey())); }
	static void prof(String kind, Frame f, int line, long t0){ if(!profileHooked){ profileHooked = true; Platform.get().atQuit(TalkJit::dumpProfile, "jit profile"); } long[] c = PROF.computeIfAbsent(kind+" "+f.scriptList.get(line).trim(), k->new long[2]); c[0]++; c[1]+=System.nanoTime()-t0; }
	static Result stmt(Frame f, int line) throws xTalkException {
		if(PROFILING){ long t0=System.nanoTime(); try{ return stmt0(f, line); } finally{ prof("stmt", f, line, t0); } }
		return stmt0(f, line);
	}
	static Result stmt0(Frame f, int line) throws xTalkException {
		sync(f);
		if(f.calls!=null){ TTalk.setCompiledCalls(f.calls); f.calls = null; }
		return f.talk.doScriptLines(f.object, f.target, f.message, f.scriptList, line, line, f.mem, f.params, f.mode);
	}

	/** A variable alone as an argument of a handler (Var LONE_ARG): its value, a computed number unformatted (f.loneRaw) */
	static String loneArgument(Frame f, int v) throws xTalkException {
		int s = slot(f, v);
		if(s==0) return null;
		see(f, v, s);
		String value = value(f, s);
		f.loneRaw = isRaw(f, v, s);
		return value;
	}
	static String rawCall(String value, Frame f, int bit){ if(f.loneRaw) f.callRaw |= bit; f.loneRaw = false; return value; }
	static String rawCommand(String value, Frame f, int bit){ if(f.loneRaw) f.commandRaw |= bit; f.loneRaw = false; return value; }
	static void commandStart(Frame f){ f.callsMark = 0; f.commandRaw = 0; f.callRaw = 0; }

	/** A command's argument computed (Plan.argTemps): the calls so far are those of the arguments it has */
	static void argumentDone(Frame f){ f.callsMark = f.calls==null ? 0 : f.calls.size(); }

	/**
	 * A command whose arguments make calls, finished in the interpreter: the arguments computed before the one that could not be
	 * (the first null) are given to it as they are (TTalk.setCompiledArguments, formatted and raw as {@link #arguments} gives
	 * them), and only the calls of the arguments after them are replayed, so no call is made twice and nothing is read again
	 * after a call that could have changed it.
	 */
	static Result stmtGiven(Frame f, int line, String[] values, int mask) throws xTalkException {
		int n = 0;
		while(n<values.length && values[n]!=null) n++;
		mask |= f.commandRaw;
		f.commandRaw = 0;
		if(n==0) return stmt(f, line);
		ArrayList<Object[]> calls = f.calls;
		if(calls!=null){
			calls.subList(0, Math.min(f.callsMark, calls.size())).clear();
			if(calls.isEmpty()) f.calls = null;
		}
		String[] given = Arrays.copyOf(values, n), raw = null;
		for(int i=0; i<n && i<31; i++){
			if((mask&(1<<i))==0) continue;
			String text = formatted(given[i]);
			if(!text.equals(given[i])){
				if(raw==null) raw = new String[n];
				raw[i] = given[i];
			}
			given[i] = text;
		}
		TTalk.setCompiledArguments(given, raw);
		try{ return stmt(f, line); }
		finally{ TTalk.setCompiledArguments(null, null); }
	}

	/** The rest of the block, in the interpreter. */
	static Result rest(Frame f, int line, int end) throws xTalkException {
		if(PROFILING){ long t0=System.nanoTime(); try{ return rest0(f, line, end); } finally{ prof("rest", f, line, t0); } }
		return rest0(f, line, end);
	}
	static Result rest0(Frame f, int line, int end) throws xTalkException {
		sync(f);
		return f.talk.doScriptLines(f.object, f.target, f.message, f.scriptList, line, end, f.mem, f.params, f.mode);
	}

	/** A block that is not to run compiled just now, as TTalk.doScript without looking for compiled code. */
	static Result block(Frame f, int start, int end) throws xTalkException {
		if(StackSpeed.limited()) StackSpeed.block();
		return rest(f, start, end);
	}

	/** The catch of doScriptLines: the error at statement {@code stmt}, and if the debugger goes on, the lines after {@code resume}. */
	static Result caught(Frame f, Throwable t, int stmt, int resume, int end) throws xTalkException {
		f.calls = null;
		sync(f);
		if(t instanceof xTalkException e) f.talk.handleScriptError(e, f.object, f.scriptList, stmt, f.mem, f.mode);
		else{
			if(!(t instanceof RuntimeException)) throw (Error)t;
			t.printStackTrace();
			String statement = stmt>=0 && stmt<f.scriptList.size() ? f.scriptList.get(stmt).trim() : "";
			f.talk.handleScriptError(new xTalkException("Cannot interpret {0}", statement), f.object, f.scriptList, stmt, f.mem, f.mode);
		}
		return resume<end ? rest(f, resume+1, end) : new Result();
	}

	static String eval(Frame f, int line, String text) throws xTalkException {
		sync(f);
		TTalk.setStatementSource(f.scriptList.get(line));
		TTalk.lexicalScope(f.mem, f.object, f.scriptList, line);
		if(f.calls==null) return TTalk.Evalution(text, f.mem, f.object, f.target);
		ArrayList<Object[]> calls = f.calls;
		f.calls = null;
		return TTalk.evalutionAfterCalls(text, f.mem, f.object, f.target, calls);
	}

	static boolean cond(Frame f, int line, String text, String context) throws xTalkException {
		return TTalk.conditionIsTrue(eval(f, line, text), context);
	}

	static Result inline(Frame f, int line, int constant) throws xTalkException {
		if(PROFILING){ long t0=System.nanoTime(); try{ return inline0(f, line, constant); } finally{ prof("inline", f, line, t0); } }
		return inline0(f, line, constant);
	}
	static Result inline0(Frame f, int line, int constant) throws xTalkException {
		sync(f);
		TTalk.setStatementSource(f.scriptList.get(line));
		if(f.calls!=null){ TTalk.setCompiledCalls(f.calls); f.calls = null; }
		return f.talk.runInlineBranch((TTalk.IfBranch)f.sc.constants.get(constant), f.object, f.target, f.message, f.mem, f.params);
	}

	/** repeat for each: the chunks (or keys) of the text, kept by the loop's line for its passes; how many */
	static int eachStart(Frame f, int line, String kind, String text) throws xTalkException {
		ArrayList<String> list;
		if("key".equals(kind)){
			list = new ArrayList<String>();
			if(!text.isEmpty()){
				TalkCollection collection = TalkCollection.decode(text);
				if(collection.isArray()) for(int n=1; n<=collection.items.size(); n++) list.add(Integer.toString(n));
				else list.addAll(collection.entries.keySet());
			}
		}
		else list = TTalk.eachChunks(kind, text);
		if(f.each==null || f.each.length<f.scriptList.size()) f.each = new Object[f.scriptList.size()];
		f.each[line] = list;
		return list.size();
	}

	/** The pass's chunk into the loop's variable (setVariable) */
	@SuppressWarnings("unchecked")
	static void eachSet(Frame f, int line, int i, int v) throws xTalkException {
		String value = ((ArrayList<String>)f.each[line]).get(i);
		store(f, v, slot(f, v), value);
	}

	static int bound(String value) throws xTalkException {
		try{ return value.trim().isEmpty() ? 0 : TTalk.wholeNumber(value); }
		catch(NumberFormatException e){ throw new xTalkException("repeat with requires integer bounds"); }
	}

	static int times(String value) throws xTalkException {
		try{ return value.trim().isEmpty() ? 0 : (int)Math.floor(Double.parseDouble(value.trim())); }
		catch(NumberFormatException e){ throw new xTalkException("The repeat count is not a number: {0}", value); }
	}

	/** Ahead-of-time code at a repeat in the web player: the interpreter runs the loop, which TalkWasmLoops then runs as Wasm (it
	 *  has it, or decides after the first passes); compiled code runs a loop it has given up */
	static boolean wasmLoop(Frame f, int line){ return TalkWasmLoops.taken(f.object, f.scriptList, line)!=0; }

	/** exit/pass name: as doScriptLines compares (the web build's WasmRewrite makes compareToIgnoreCase a static HzFast call in both) */
	static boolean isMessage(Frame f, String word){ return 0==word.compareToIgnoreCase(f.message); }

	/** The interpreter has read this line of the object's script (OObject.stringList, which keeps a line's words from its first
	 *  reading) as the words of constant {@code words}, up to X and VARIABLE: ahead-of-time code runs such a line (Gen.matchLines)
	 *  only then. Once read a line keeps its words until the script changes (and ScriptCode with it), so the answer is kept. */
	static boolean readAs(Frame f, int line, int words){
		ScriptCode sc = f.sc;
		byte[] state = sc.lineState;
		if(state==null) sc.lineState = state = new byte[sc.scriptList.size()];
		if(state[line]!=0) return state[line]==1;
		OObject o = TTalk.codeOf(f.object, f.scriptList);
		if(o==null || o.stringList==null || line>=o.stringList.length || o.stringList[line]==null) return false;
		Words w = (Words)sc.constants.get(words);
		ArrayList<String> read = o.stringList[line];
		ArrayList<TTalk.wordType> types = o.typeList[line];
		boolean same = read.size()==w.size() && types!=null && types.size()==w.size();
		for(int i=0; same && i<read.size(); i++){
			TTalk.wordType x = types.get(i), y = w.types.get(i);
			same = read.get(i).equals(w.get(i)) && (x==y || (x==TTalk.wordType.X || x==TTalk.wordType.VARIABLE) && (y==TTalk.wordType.X || y==TTalk.wordType.VARIABLE));
		}
		state[line] = (byte)(same ? 1 : 2);
		return same;
	}

	/** The Result of a statement that has none to speak of: compiled code changes a copy of it ({@link #own}) */
	static final Result NOTHING = new Result();

	static Result nothing(){ return NOTHING; }

	/** The end of a fast statement */
	static Result done(Frame f){
		f.done = true;
		return NOTHING;
	}

	/** The Result to give a ret */
	static Result own(Result r){ return r==NOTHING ? new Result() : r; }

	/** return value: a function hands a computed number on raw */
	static Result returned(Frame f, String value, boolean numeric){
		Result r = new Result();
		if(numeric){
			if(f.mem.isFunction){ r.theResult = value; r.numeric = true; }
			else r.theResult = formatted(value);
		}
		else r.theResult = value;
		r.ret = 3;
		return r;
	}

	static void noCalls(Frame f){ f.calls = null; f.callRaw = 0; }

	static Result fresh(){ return new Result(); }

	/** The value of a compiled condition: 1 true, 0 false, -1 not a boolean (the interpreter reports it). */
	static int truth(String value){
		if(value=="true") return 1;
		if(value=="false") return 0;
		if(value==null) return -1;
		if(value.equalsIgnoreCase("true")) return 1;
		return value.equalsIgnoreCase("false") ? 0 : -1;
	}

	// ------------------------------------------------------------------ variables

	private static int slot(Frame f, int v){
		MemoryData m = f.mem;
		int[] slots = f.slots;
		if(f.version!=m.variableVersion || f.globalVersion!=TTalk.globalData.variableVersion){
			f.version = m.variableVersion;
			f.globalVersion = TTalk.globalData.variableVersion;
			Arrays.fill(slots, 0);
		}
		if(v>=slots.length) f.slots = slots = Arrays.copyOf(slots, Math.max(v+8, f.sc.names.size()));
		int s = slots[v];
		if(s!=0) return s;
		return slots[v] = resolve(f, m, v);
	}

	/** Where TTalk.getVariable finds the variable. */
	private static int resolve(Frame f, MemoryData m, int v){
		String name = f.sc.names.get(v);
		if(m.namesInSet){
			int local = m.indexOfName(name);
			if(local>=0) return local+1;
			//every local is in treeset: none of that name, so a global if this handler declared it
			if(!m.seesGlobal(name)) return 0;
			MemoryData g = TTalk.globalData;
			int[] cache = f.sc.globalSlots;
			if(cache!=null && v<cache.length && f.sc.globalSlotsVersion==g.variableVersion){
				int i = cache[v];
				if(i>0 && i<=g.nameList.size() && name.equals(g.nameList.get(i-1))) return -i;
			}
			int s = resolve(m, name);
			if(s<0){
				if(cache==null || v>=cache.length || f.sc.globalSlotsVersion!=g.variableVersion){
					cache = f.sc.globalSlots = new int[Math.max(v+8, f.sc.names.size())];
					f.sc.globalSlotsVersion = g.variableVersion;
				}
				cache[v] = -s;
			}
			return s;
		}
		return resolve(m, name);
	}

	private static int resolve(MemoryData m, String name){
		if(m.namesInSet){ //the first look at each variable of each call: a handler has few, and its own first
			int local = m.indexOfName(name);
			if(local>=0) return local+1;
		}
		MemoryData g = TTalk.globalData;
		boolean seesGlobal = m.seesGlobal(name) && g.treeset.contains(name);
		if(!m.treeset.contains(name) && !seesGlobal) return 0;
		int local = m.indexOfName(name);
		if(local>=0) return local+1;
		if(!seesGlobal) return 0;
		int global = g.indexOfName(name);
		return global>=0 ? -global-1 : 0;
	}

	/** The collection in variable v as it is changed in place (ValueList/LiveNode); null when it holds none just now */
	private static LiveNode liveOf(Frame f, int v){
		int s = slot(f, v);
		if(s==0) return null;
		if(v<f.tags.length && (f.tags[v]&DIRTY)!=0) return null;//a number, held by the compiled code
		ArrayList<String> list = s>0 ? f.mem.valueList : TTalk.globalData.valueList;
		if(!(list instanceof ValueList)) return null;
		try{ return ((ValueList)list).live(s>0 ? s-1 : -s-1); }
		catch(xTalkException e){ return null; }
	}

	/** v[k] (TTalk.reduceCollections); null leaves it to the interpreter, which reports what is wrong */
	static String index1(Frame f, int v, String k){
		if(k==null) return null;
		LiveNode n = liveOf(f, v);
		if(n==null) return null;
		try{ return n.get(k); }catch(xTalkException e){ return null; }
	}

	/** v[k1][k2] */
	static String index2(Frame f, int v, String k1, String k2){
		if(k1==null || k2==null) return null;
		LiveNode n = liveOf(f, v);
		if(n==null) return null;
		try{
			LiveNode child = n.child(k1);
			return child==null ? null : child.get(k2);
		}catch(xTalkException e){ return null; }
	}

	/** An index's text as the 1-based position it is in an array, or -1: the text of a whole number from 1 */
	private static int position(String k){
		long i = smallInt(k);
		return i>=1 && i<=TalkCollection.MAX_SIZE ? (int)i : -1;
	}

	/** v[k] as a number (into Frame.number, its kind; -1: none), straight from an array of numbers when it holds a computed
	 *  number there (TalkNumbers), else as index1's text would read */
	static int indexNumber1(Frame f, int v, String k, boolean comparing){
		if(k==null) return -1;
		LiveNode n = liveOf(f, v);
		if(n==null) return -1;
		int i = position(k);
		if(i>0){
			double d = n.computedNumber(i);
			if(d==d) return cellNumber(f, d);
		}
		String s;
		try{ s = n.get(k); }catch(xTalkException e){ return -1; }
		return parse(f, s, comparing);
	}

	/** v[k1][k2] as a number */
	static int indexNumber2(Frame f, int v, String k1, String k2, boolean comparing){
		if(k1==null || k2==null) return -1;
		LiveNode n = liveOf(f, v);
		if(n==null) return -1;
		String s;
		try{
			LiveNode child = n.child(k1);
			if(child==null) return -1;
			int i = position(k2);
			if(i>0){
				double d = child.computedNumber(i);
				if(d==d) return cellNumber(f, d);
			}
			s = child.get(k2);
		}catch(xTalkException e){ return -1; }
		return parse(f, s, comparing);
	}

	/** A cell's number as parse reads its text, TalkNumbers.text(d): a whole one (at most 2^31-1) an integer, -0 too ("-0"),
	 *  any other a real ("0.5", "-.5", "1234567.25") */
	private static int cellNumber(Frame f, double d){
		f.number = d;
		return d==HzMath.rint(d) ? 0 : REAL;
	}

	/** put a computed number into v[k]: straight into an array of numbers (TalkNumbers.element, the cell of its text) */
	static boolean putIndexNumber1(Frame f, int v, String k, double value, int kind){
		if(k==null) return false;
		LiveNode n = liveOf(f, v);
		if(n==null) return false;
		int i = position(k);
		double e = i>0 ? TalkNumbers.element(value) : Double.NaN;
		if(e==e && n.putComputed(i, e)) return true;
		try{ n.put(k, formatted(rawText(value, kind))); return true; }catch(xTalkException x){ return false; }
	}

	/** put a computed number into v[k1][k2] */
	static boolean putIndexNumber2(Frame f, int v, String k1, String k2, double value, int kind){
		if(k1==null || k2==null) return false;
		LiveNode n = liveOf(f, v);
		if(n==null) return false;
		try{
			LiveNode child = n.child(k1);
			if(child==null) return false;
			int i = position(k2);
			double e = i>0 ? TalkNumbers.element(value) : Double.NaN;
			if(!(e==e && child.putComputed(i, e))) child.put(k2, formatted(rawText(value, kind)));
			n.touch();
			return true;
		}catch(xTalkException x){ return false; }
	}

	/** An inlined function's message still reaches the handler it was compiled from (InlineSite), the message watcher does not
	 *  want to list it, the recursion limit is not near and no breakpoint is in it */
	static boolean inlineClear(Frame f, int site){
		InlineSite s = (InlineSite)f.sc.constants.get(site);
		if(UiHost.get().messageWatcherShown() || ScriptDebugger.frameDepth()+s.depth()>=TTalk.MAX_HANDLER_DEPTH) return false;
		if(!s.clear(f.object)) return false;
		inlinedRuns++;
		return true;
	}
	/** An inlined function's value that is a computed number: its text is made only when something reads it (filled); an
	 *  element of an array of numbers and arithmetic take the number as it is */
	static final class Inlined extends Result {
		final double number;
		final int kind;
		/** return p, p a parameter given the number: raw only when the numberFormat changes its text (arguments) */
		final boolean param;
		Inlined(double number, int kind, boolean param){ this.number = number; this.kind = kind; this.param = param; }
		void fill(){
			String raw = rawText(number, kind);
			theResult = raw;
			numeric = !param || !formatted(raw).equals(raw);
		}
	}
	/** The call's Result with its text */
	static Result filled(Result r){
		if(r instanceof Inlined i && i.theResult==null) i.fill();
		return r;
	}
	static Result paramResult(double value, int kind){ return new Inlined(value, kind, true); }
	static Result numberResult(double value, int kind){ return new Inlined(value, kind, false); }
	/** A call's value as a number (Frame.number, its kind; -1: none) */
	static int callNumber(Frame f, Result r, boolean comparing){
		if(r instanceof Inlined i && i.theResult==null){
			f.number = i.number; //(raw text that a comparison reads as a number too, as Held's)
			return i.kind;
		}
		return parse(f, r.theResult, comparing);
	}
	/** put a call's value into v[k]: an inlined function's number straight into an array of numbers */
	static boolean putIndexCall1(Frame f, int v, String k, Result r){
		if(r instanceof Inlined i && i.theResult==null) return putIndexNumber1(f, v, k, i.number, i.kind);
		return putIndex1(f, v, k, shown(r));
	}
	static boolean putIndexCall2(Frame f, int v, String k1, String k2, Result r){
		if(r instanceof Inlined i && i.theResult==null) return putIndexNumber2(f, v, k1, k2, i.number, i.kind);
		return putIndex2(f, v, k1, k2, shown(r));
	}
	static Result textResult(String value){
		Result r = new Result();
		r.theResult = value;
		return r;
	}
	static Result copyResult(Result call){
		if(call instanceof Inlined i && i.theResult==null) return new Inlined(i.number, i.kind, i.param);
		Result r = new Result();
		r.theResult = call.theResult;
		r.numeric = call.numeric;
		return r;
	}

	/** A variable of the handler's own (not a global): what a handler that is called cannot change */
	static boolean isLocal(Frame f, int v){ return slot(f, v)>0; }

	/** isLocal, and no call can give it back changed either (an OpenXTalk stack's @ parameters): read before a call or after it,
	 *  the same value (Expression.ownVariables) */
	static boolean ownVariable(Frame f, int v){
		OStack stack = HZ.stack();
		return slot(f, v)>0 && (stack==null || !stack.oxtOrigin);
	}

	/** v[k] read in a statement with calls: on the list of the statement's calls (TTalk.replayedIndex) */
	static String recordIndex(String value, Frame f){
		if(value!=null){
			if(f.calls==null) f.calls = new ArrayList<Object[]>(2);
			f.calls.add(new Object[]{TTalk.INDEX_READ, null, value});
		}
		return value;
	}

	/** A variable alone read before a call (Read): on the list of the statement's calls with whether it is a computed number as
	 *  it is (TTalk.replayedRead); arith: read next to arithmetic */
	static String recordRead(String value, Frame f, int v, boolean arith){
		if(value!=null){
			if(f.calls==null) f.calls = new ArrayList<Object[]>(2);
			f.calls.add(new Object[]{TTalk.VALUE_READ, arith && isRaw(f, v, slot(f, v)) ? Boolean.TRUE : null, value});
		}
		return value;
	}

	/** put value into v[k] (TTalk.collectionPutCommand); false: nothing changed, the interpreter does it */
	static boolean putIndex1(Frame f, int v, String k, String value){
		if(k==null || value==null) return false;
		LiveNode n = liveOf(f, v);
		if(n==null) return false;
		try{ n.put(k, value); return true; }catch(xTalkException e){ return false; }
	}

	/** put value into v[k1][k2] */
	static boolean putIndex2(Frame f, int v, String k1, String k2, String value){
		if(k1==null || k2==null || value==null) return false;
		LiveNode n = liveOf(f, v);
		if(n==null) return false;
		try{
			LiveNode child = n.child(k1);
			if(child==null) return false;
			child.put(k2, value);
			n.touch();
			return true;
		}catch(xTalkException e){ return false; }
	}

	/**
	 * put value after|before v[k1] or v[k1][k2] (k2 null): the element's text with the value added, as collectionPutCommand.
	 * false leaves it to the interpreter: an element that is itself a collection, a k1 that is no collection yet, anything wrong.
	 */
	static boolean putIndexBeside(Frame f, int v, String k1, String k2, String value, boolean after){
		if(k1==null || value==null) return false;
		LiveNode n = liveOf(f, v);
		if(n==null) return false;
		try{
			LiveNode at = n;
			String key = TTalk.elementKey(k1);
			if(k2!=null){
				at = n.child(key);
				if(at==null) return false;
				key = TTalk.elementKey(k2);
			}
			String old = at.textElement(key);
			if(old==null) return false;
			at.put(key, after ? old+value : value+old);
			if(at!=n) n.touch();
			return true;
		}catch(xTalkException e){ return false; }
	}

	private static String value(Frame f, int s){
		return s>0 ? f.mem.valueList.get(s-1) : TTalk.globalData.valueList.get(-s-1);
	}

	/** Whether the variable in slot s holds a collection, told from its slot's text without encoding a live node (ValueList.peek) */
	private static boolean holdsCollection(Frame f, int s){
		if(s==0) return false;
		java.util.ArrayList<String> list = s>0 ? f.mem.valueList : TTalk.globalData.valueList;
		int i = s>0 ? s-1 : -s-1;
		return TalkCollection.isCollection(list instanceof ValueList ? ((ValueList)list).peek(i) : list.get(i));
	}

	/** Its string, if it is holding a number just now */
	private static void see(Frame f, int v, int s) throws xTalkException {
		if(v<f.tags.length && (f.tags[v]&DIRTY)!=0) writeBack(f, v, s);
	}

	/** A variable next to an arithmetic operator: as it is, a computed number with its precision. */
	static String arith(Frame f, int v) throws xTalkException {
		int s = slot(f, v);
		if(s==0) return null;
		see(f, v, s);
		String value = value(f, s);
		return TalkClosure.isToken(value) ? null : value; //a closure in an expression: the interpreter's error
	}

	/** A variable used as text: a computed number is formatted. */
	static String text(Frame f, int v) throws xTalkException {
		int s = slot(f, v);
		if(s==0) return null;
		see(f, v, s);
		String value = value(f, s);
		if(TalkClosure.isToken(value)) return null; //a closure as text: the interpreter's error
		return isRaw(f, v, s) ? TTalk.applyNumberFormat(value) : value;
	}

	/** A variable that is a whole expression: a computed number is left to the interpreter. */
	static String lone(Frame f, int v) throws xTalkException {
		int s = slot(f, v);
		if(s==0) return null;
		see(f, v, s);
		return isRaw(f, v, s) ? null : value(f, s);
	}

	private static boolean isRaw(Frame f, int v, int s){
		java.util.HashSet<String> raw = s>0 ? f.mem.rawNumbers : TTalk.globalData.rawNumbers;
		return raw!=null && !raw.isEmpty() && raw.contains(f.sc.names.get(v));
	}

	/** TTalk.setVariable */
	private static void store(Frame f, int v, int s, String value) throws xTalkException {
		if(v<f.tags.length && f.tags[v]!=0) f.tags[v] = LISTED;
		String name = f.sc.names.get(v);
		MemoryData m = f.mem, g = TTalk.globalData;
		if(s==0){ TTalk.setVariable(m, name, value); return; }
		if(s<0 && TalkClosure.isToken(value)) throw TalkClosure.storedIn(International.t("the global variable {0}", name)); //as TTalk.setGlobalVariable
		if(m.rawNumbers!=null) m.rawNumbers.remove(name);
		if(g.rawNumbers!=null && m.seesGlobal(name)) g.rawNumbers.remove(name);
		if(s>0) m.valueList.set(s-1, value);
		else g.valueList.set(-s-1, value);
	}

	/** TTalk.putComputedValue for a value that is the raw result of an arithmetic expression */
	private static void storeComputed(Frame f, int v, int s, String raw) throws xTalkException {
		String value = formatted(raw);
		if(raw.equals(value)){ store(f, v, s, value); return; }
		store(f, v, s, raw);
		String name = f.sc.names.get(v);
		MemoryData owner = s>0 ? f.mem : TTalk.globalData;
		if(owner.rawNumbers==null) owner.rawNumbers = new java.util.HashSet<String>();
		owner.rawNumbers.add(name);
	}

	/** Words the interpreter's put reads as an object, or as something else than a new variable, when they are no variable yet
	 *  (TTalk.getObjectHere on one word, and the words around it): the interpreter does those. */
	private static final java.util.Set<String> OBJECT_DESTINATIONS = java.util.Set.of("home", "marked", "pattern", "scroll", "tool", "movie",
		"picture", "part", "parts", "shape", "panel", "graphic", "group", "image", "player", "widget", "cards", "cds", "backgrounds", "bkgnds",
		"bgs", "buttons", "btns", "fields", "flds", "windows", "menus", "menuitems", "it", "variable", "watcher", "url", "file");

	/**
	 * put … into a word that is no variable yet: the interpreter's put finds no object in that one word and declares a local
	 * (TTalk.setVariable), which is what this does for a word of letters, digits and _ that names nothing else. Without it each
	 * local of a handler went through the interpreter once per call, so a handler called in a loop had every first put
	 * interpreted (the per-unit command of a game: 7 µs a call). The slot of the new local, or 0: the interpreter does it.
	 */
	private static int declared(Frame f, int v) throws xTalkException {
		String name = f.sc.names.get(v);
		MemoryData m = f.mem;
		if(!newLocalWord(name) || m.treeset.contains(name) || m.seesGlobal(name)) return 0;
		int before = m.variableVersion, at = m.nameList.size();
		//what TTalk.setVariable does for a lower case word of letters, digits and _ that is neither a local nor a global here
		if(m.rawNumbers!=null) m.rawNumbers.remove(name);
		m.nameList.add(name);
		m.valueList.add("");
		m.treeset.add(name);
		m.variableVersion++;
		if(f.constantNamesVersion==before){
			f.constantNames |= constantBit(name);
			f.constantNamesVersion = m.variableVersion;
		}
		//one more local at the end changes where no other variable is: the slots found so far stay (else each new local of a
		//handler had all of them looked up again)
		if(f.version==before && m.variableVersion==before+1 && m.nameList.size()==at+1 && name.equals(m.nameList.get(at)) &&
				f.globalVersion==TTalk.globalData.variableVersion){
			f.version = m.variableVersion;
			if(v>=f.slots.length) f.slots = Arrays.copyOf(f.slots, Math.max(v+8, f.sc.names.size()));
			return f.slots[v] = at+1;
		}
		return slot(f, v);
	}

	/**
	 * Variables named like a constant (put 5 into one, on fall x, down). The interpreter reads an if's or a repeat's expression, a
	 * one-line then or else and add … to anew each time, and there the word is the variable while the handler has one of that name
	 * (a parameter, a put before it; no global), else the constant (TalkWords.checkWordsLine2). Compiled code has the one or the
	 * other: each expression asks before it runs whether it is so now (Gen.steps), and is the interpreter's when not.
	 */
	static boolean constantsPlain(Frame f, int low, int high){
		MemoryData m = f.mem;
		if(f.constantNamesVersion!=m.variableVersion){
			long names = 0;
			for(String name : m.treeset) names |= constantBit(name);
			f.constantNames = names;
			f.constantNamesVersion = m.variableVersion;
		}
		long names = f.constantNames;
		return names==0 || ((int)names & low)==0 && ((int)(names>>>32) & high)==0;
	}

	private static volatile HashMap<String,Long> constantBits;
	/** The bit of a constant's name (in the order of TTalk.constantSet: the same where ahead-of-time code is made and runs), 0: no
	 *  constant. Any after the 63rd would share the last one, which only gives more to the interpreter. */
	static long constantBit(String name){
		HashMap<String,Long> bits = constantBits;
		if(bits==null){
			bits = new HashMap<String,Long>();
			for(String constant : TTalk.constantSet) bits.put(constant, 1L<<Math.min(bits.size(), 63));
			constantBits = bits;
		}
		Long bit = bits.get(name);
		return bit==null ? 0 : bit;
	}

	private static boolean newLocalWord(String name){
		if(name.isEmpty() || !plainVariable(name) || TTalk.OBJECT_WORDS.contains(name) || OBJECT_DESTINATIONS.contains(name) ||
			TTalk.isRelativeChunkSpecifier(name)) return false;
		for(int i=0; i<name.length(); i++){
			char c = name.charAt(i);
			if(!(c>='a' && c<='z' || c>='0' && c<='9' || c=='_')) return false;
		}
		return true;
	}

	/** put … into a variable, one that is not there yet too (declared); false: the interpreter does it. */
	static boolean assign(Frame f, int v, String value, boolean numeric) throws xTalkException {
		int s = slot(f, v);
		if(s==0 && !TalkCollection.isCollection(value)) s = declared(f, v);
		if(s==0 || TalkCollection.isCollection(value(f, s))) return false;
		if(numeric) storeComputed(f, v, s, value);
		else store(f, v, s, value);
		return true;
	}

	/** get: into it, which need not exist yet */
	static void getInto(Frame f, int v, String value, boolean numeric) throws xTalkException {
		int s = slot(f, v);
		if(!numeric){ store(f, v, s, value); return; }
		if(s==0){
			TTalk.setVariable(f.mem, "it", value);
			s = slot(f, v);
		}
		storeComputed(f, v, s, value);
	}

	/** The counter of repeat with */
	static void counter(Frame f, int v, int value) throws xTalkException {
		if(TTalk.numFormat!=TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE){
			sync(f);
			TTalk.setNumberVariable(f.mem, f.sc.names.get(v), Integer.toString(value));
			return;
		}
		int[] tags = f.tags;
		if(v<tags.length && (tags[v]&NUMBER)!=0){
			f.numbers[v] = value;
			tags[v] = NUMBER|DIRTY;
			return;
		}
		if(slot(f, v)==0) store(f, v, 0, Integer.toString(value));
		tag(f, v, value, NUMBER|DIRTY);
	}

	/** put … into a chunk of an existing variable (TTalk.setChunkVariable); false: not one. */
	static boolean putChunk(Frame f, int v, String mode, String first, String last, String value) throws xTalkException {
		if(first==null || !chunkNumber(first) || last!=null && !chunkNumber(last)) return false;
		String old = text(f, v);
		if(old==null || TalkCollection.isCollection(old)) return false;
		int start = Integer.parseInt(first);
		int end = last==null ? start : Integer.parseInt(last);
		store(f, v, slot(f, v), TTalk.replaceChunk(mode, start, end, value, old));
		return true;
	}

	/** put … after/before an existing variable (the interpreter runs put (dest) & hzputaftervalue into dest); false: not one. */
	static boolean append(Frame f, int v, int valueVariable, String value, boolean after) throws xTalkException {
		//an array or dictionary: the interpreter adds the element to its live node. Asked first without its text: text() encodes
		//the whole collection, which made building an array with put … after one element at a time quadratic (3,000: 55 ms)
		if(holdsCollection(f, slot(f, v))) return false;
		String old = text(f, v);
		if(old==null || TalkCollection.isCollection(old) || TalkCollection.isCollection(value)) return false;
		int s = slot(f, valueVariable);
		store(f, valueVariable, s, value);
		s = slot(f, v);
		if(s==0) return false;
		store(f, v, s, after ? old+value : value+old);
		return true;
	}

	// ------------------------------------------------------------------ numbers
	// The kind of a number, what the rest of it follows from: REAL as TTalk.isRealNumber says of its string; ODD it is not the
	// number comparisons see (blank is 0 only in arithmetic, "+3" is text there); PLAIN no ".0" although a real, which is only
	// 2147483648 made by integers. A variable's tag is its kind with NUMBER, DIRTY when the variable's string is not up to date.

	private static final int REAL = 1, ODD = 2, PLAIN = 4, KIND = 7, NUMBER = 8, DIRTY = 16;
	/** On the list of tagged variables, holding nothing */
	private static final int LISTED = 32;

	/** The kind of a computed number, as isRealNumber will find it in its string: an integer beyond 32 bits is a real, -0 is written alike for both */
	static int norm(double value, int real){
		if(real==0) return value>=-2147483648d && value<=2147483647d ? 0 : REAL|PLAIN;
		return value!=0 || 1/value>0 ? REAL : 0;
	}

	/** The kind of the result of integers or reals a and b, as isRealNumber(a) || isRealNumber(b) ? formatRealNumber : formatRawNumber */
	static int kind(double value, int a, int b){ return norm(value, (a|b)&REAL); }

	/** The raw string of a computed number */
	static String rawText(double value, int kind){
		if(kind==0 && value!=0) return wholeText((long)value);
		return (kind&(REAL|PLAIN))==REAL ? TTalk.formatRealNumber(value) : TTalk.formatRawNumber(value);
	}

	/** The kind of s as an operand; -1: the interpreter sees to that */
	private static int kindOf(String s){
		if(s.trim().isEmpty()) return ODD;
		if(infinitySign(s)) return -1;
		double value;
		try{ value = TTalk.parseNumber(s); }
		catch(NumberFormatException e){ return -1; }
		boolean real = TTalk.isRealNumber(s);
		if(!real && (value!=HzMath.rint(value) || Math.abs(value)>2147483648d)) return -1; //"0x1p-1": mod and the like count on it being an integer
		return (real ? REAL : 0)|(TTalk.mayBeNumber(s) ? 0 : ODD);
	}

	private static double valueOf(String s){ return s.trim().isEmpty() ? 0 : TTalk.parseNumber(s); }

	/** Reads text as a number into {@link Frame#number}: gives its kind or -1. comparing: only a number a comparison takes for one. */
	static int parse(Frame f, String s, boolean comparing){
		if(s==null) return -1;
		long whole = smallInt(s);
		if(whole!=NO_INT){
			f.number = whole;
			return 0;
		}
		if(comparing && !TTalk.mayBeNumber(s)) return -1;
		int kind = kindOf(s);
		if(kind<0) return -1;
		f.number = valueOf(s);
		return kind;
	}

	private static void tag(Frame f, int v, double value, int bits){
		int[] tags = f.tags;
		if(v>=tags.length){
			int n = Math.max(v+8, f.sc.names.size());
			f.tags = tags = Arrays.copyOf(tags, n);
			f.numbers = Arrays.copyOf(f.numbers, n);
		}
		if(tags[v]==0){
			if(f.taggedCount==f.tagged.length) f.tagged = Arrays.copyOf(f.tagged, f.taggedCount+8);
			f.tagged[f.taggedCount++] = v;
		}
		f.numbers[v] = value;
		tags[v] = bits;
	}

	/** The variable's number: where it is, {@link #numberOf}; gives its kind or -1 */
	static int numbered(Frame f, int v) throws xTalkException {
		int[] tags = f.tags;
		if(v<tags.length){
			int tag = tags[v];
			if((tag&NUMBER)!=0) return tag&KIND;
		}
		return load(f, v, false);
	}

	/** The same for a comparison */
	static int compared(Frame f, int v) throws xTalkException {
		int[] tags = f.tags;
		if(v<tags.length){
			int tag = tags[v];
			if((tag&NUMBER)!=0) return (tag&ODD)!=0 ? -1 : tag&KIND;
		}
		return load(f, v, true);
	}

	static double numberOf(Frame f, int v){ return f.numbers[v]; }

	private static int load(Frame f, int v, boolean comparing){
		int s = slot(f, v);
		if(s==0) return -1;
		int kind = parse(f, value(f, s), comparing);
		if(kind>=0) tag(f, v, f.number, kind|NUMBER);
		return kind;
	}

	/** The string of a variable holding a computed number */
	private static void writeBack(Frame f, int v, int s) throws xTalkException {
		int tag = f.tags[v];
		storeComputed(f, v, s, rawText(f.numbers[v], tag&KIND));
		f.tags[v] = tag&~DIRTY;
	}

	/** put … into an existing variable, a computed number */
	static boolean assignNumber(Frame f, int v, double value, int kind) throws xTalkException {
		int[] tags = f.tags;
		if(v<tags.length && (tags[v]&NUMBER)!=0){
			f.numbers[v] = value;
			tags[v] = kind|NUMBER|DIRTY;
			return true;
		}
		int s = slot(f, v);
		if(s==0) s = declared(f, v);
		if(s==0 || TalkCollection.isCollection(value(f, s))) return false;
		tag(f, v, value, kind|NUMBER|DIRTY);
		return true;
	}

	/** get: a computed number */
	static void getNumber(Frame f, int v, double value, int kind) throws xTalkException {
		if(slot(f, v)==0) TTalk.setVariable(f.mem, "it", "");
		tag(f, v, value, kind|NUMBER|DIRTY);
	}

	static Result returnedNumber(Frame f, double value, int kind){ return returned(f, rawText(value, kind), true); }

	/** put variable into variable: a computed number stays one */
	static boolean copy(Frame f, int to, int from) throws xTalkException {
		int tag = from<f.tags.length ? f.tags[from] : 0;
		if((tag&DIRTY)!=0) return assignNumber(f, to, f.numbers[from], tag&KIND);
		int s = slot(f, from);
		if(s==0) return false;
		boolean raw = isRaw(f, from, s);
		if(!assign(f, to, value(f, s), raw)) return false;
		if((tag&NUMBER)!=0 && !raw) tag(f, to, f.numbers[from], tag);
		return true;
	}

	/** return variable: a computed number stays one for a function; null: no such variable */
	static Result returnedVariable(Frame f, int v) throws xTalkException {
		int s = slot(f, v);
		if(s==0) return null;
		see(f, v, s);
		return returned(f, value(f, s), isRaw(f, v, s));
	}

	/** x mod y, y not 0 */
	static double modNumber(double x, double y, int a, int b){
		if(((a|b)&REAL)==0) return Math.copySign((double)((int)x%(int)y), x); //kind 0 is a 32-bit integer or -0; the sign of the remainder, -0 too, is that of x
		double value = HzMath.IEEEremainder(x, y);
		if(value<0) return value+y;
		return value==0 ? 0 : value;
	}

	/** x div y, y not 0 */
	static double divNumber(double x, double y){
		double value = x/y;
		return value<0 ? Math.ceil(value) : Math.floor(value);
	}

	static boolean isLess(double x, double y, int kinds){ return (kinds&REAL)==0 ? x<y : !TTalk.nearlyEqual(x, y) && x<y; }
	static boolean isLessOrSame(double x, double y, int kinds){ return (kinds&REAL)==0 ? x<=y : TTalk.nearlyEqual(x, y) || x<=y; }
	static boolean isMore(double x, double y, int kinds){ return (kinds&REAL)==0 ? x>y : !TTalk.nearlyEqual(x, y) && x>y; }
	static boolean isMoreOrSame(double x, double y, int kinds){ return (kinds&REAL)==0 ? x>=y : TTalk.nearlyEqual(x, y) || x>=y; }
	static boolean isSame(double x, double y, int kinds){ return (kinds&REAL)==0 ? x==y : TTalk.nearlyEqual(x, y); }
	static boolean isOther(double x, double y, int kinds){ return !isSame(x, y, kinds); }

	// The math functions of TUtil.callSystemFunction1, with the value numericFunctionValue makes of their text

	/** What TUtil.CallSystemFunction notes of any function */
	static void noteFunction(){ BuiltinCommandMessage.noteProperty(""); }

	static double fnSqrt(double v){ return Math.sqrt(v); }
	static double fnSin(double v){ return Math.sin(v); }
	static double fnCos(double v){ return Math.cos(v); }
	static double fnTan(double v){ return Math.tan(v); }
	static double fnAtan(double v){ return Math.atan(v); }
	static double fnExp(double v){ return Math.exp(v); }
	static double fnExp1(double v){ return Math.expm1(v); }
	static double fnExp2(double v){ return Math.pow(2, v); }
	static double fnLn(double v){ return Math.log(v); }
	static double fnLn1(double v){ return Math.log1p(v); }
	static double fnLog2(double v){ return SaneMath.log2(v); }
	static double fnAbs(double v){ return v-(int)v==0 ? (int)(v>0 ? v : -v) : v>0 ? v : -v; }
	static double fnTrunc(double v){ return int32(v<0 ? Math.ceil(v) : Math.floor(v)); }
	static double fnRound(double v){ return int32(HzMath.rint(v)); }
	/** computed: v's kind, if it is a computed number: of the math functions only this one takes the argument as text, formatted. NaN: the interpreter sees to it. */
	static double fnRandom(double v, int computed){
		if((computed&REAL)!=0){
			try{ v = Double.parseDouble(TTalk.applyNumberFormat(rawText(v, computed))); }
			catch(NumberFormatException e){ return Double.NaN; }
		}
		if(v!=v) return v;
		long n = (long)Math.floor(v);
		return n<1 ? 1 : 1+(long)(HzRandom.next()*n);
	}
	static double fnMax(double a, double b){ return whole(b>a ? b : a); }
	static double fnMin(double a, double b){ return whole(b<a ? b : a); }

	/** int32Saturated and saneIntegerOf; -0 goes as text gives it, as 0 */
	private static double int32(double value){
		if(value!=value) return -2147483648d;
		return Math.max(-2147483648d, Math.min(2147483647d, value))+0.0;
	}

	/** v-(int)v == 0 ? Integer.toString((int)v) : Double.toString(v) */
	private static double whole(double v){ return v-(int)v==0 ? (int)v : v; }

	/** The kind of an integer or real function's value; of abs, an integer when it is whole */
	static int realKind(double value){ return norm(value, 1); }
	static int integerKind(double value){ return norm(value, 0); }
	static int absKind(double value){ return norm(value, value==HzMath.rint(value) ? 0 : 1); }

	// ------------------------------------------------------------------ values (compiled expressions call these)
	// null in, null out. Each gives what the pass of Evalution2 gives; what it reports as an error is null here.

	private static final long NO_INT = Long.MIN_VALUE;

	/** An integer of at most 9 digits, as parseNumber reads it and isRealNumber does not take for a real ("-0" excluded: -0.0). */
	private static long smallInt(String s){
		int n = s.length();
		if(n==0 || n>10) return NO_INT;
		int i = 0;
		boolean minus = s.charAt(0)=='-';
		if(minus){ i = 1; if(n==1) return NO_INT; }
		if(n-i>9) return NO_INT;
		long value = 0;
		for(; i<n; i++){
			char c = s.charAt(i);
			if(c<'0' || c>'9') return NO_INT;
			value = value*10 + (c-'0');
		}
		if(minus){
			if(value==0) return NO_INT;
			return -value;
		}
		return value;
	}

	/** Small numbers are what most computed text is: arguments, indexes. None of these strings is the interned one, as of a
	 *  computed number (TTalk.isIntegerLiteralToken). */
	private static final String[] WHOLE_TEXTS = new String[1280];
	static {
		for(int i=0; i<WHOLE_TEXTS.length; i++){
			String text = Integer.toString(i-256);
			text.intern();
			WHOLE_TEXTS[i] = new String(text);
		}
	}

	private static String wholeText(long value){
		return value>=-256 && value<1024 ? WHOLE_TEXTS[(int)value+256] : Long.toString(value);
	}

	private static String blankZero(String s){ return s.trim().isEmpty() ? "0" : s; }

	private static boolean infinitySign(String s){ return s.equals("∞") || s.equals("�"); }

	static String add(String a, String b){
		if(a==null || b==null) return null;
		long x = smallInt(a), y = smallInt(b);
		if(x!=NO_INT && y!=NO_INT) return wholeText(x+y);
		return addSlow(a, b, false);
	}

	static String sub(String a, String b){
		if(a==null || b==null) return null;
		long x = smallInt(a), y = smallInt(b);
		if(x!=NO_INT && y!=NO_INT) return wholeText(x-y);
		return addSlow(a, b, true);
	}

	private static String addSlow(String a, String b, boolean minus){
		a = blankZero(a); b = blankZero(b);
		if(infinitySign(a) || infinitySign(b)) return null;
		try{
			double x = TTalk.parseNumber(a), y = TTalk.parseNumber(b);
			double value = minus ? x-y : x+y;
			return TTalk.isRealNumber(a) || TTalk.isRealNumber(b) ? TTalk.formatRealNumber(value) : TTalk.formatRawNumber(value);
		}catch(NumberFormatException e){ return null; }
	}

	static String mul(String a, String b){
		if(a==null || b==null) return null;
		long x = smallInt(a), y = smallInt(b);
		if(x!=NO_INT && y!=NO_INT){
			long value = x*y;
			if(value!=0 && Math.abs(value)<1_000_000_000_000_000L) return wholeText(value); //0 may be -0.0
		}
		a = blankZero(a); b = blankZero(b);
		if(infinitySign(a) || infinitySign(b)) return null;
		try{
			double value = TTalk.parseNumber(a)*TTalk.parseNumber(b);
			return TTalk.isRealNumber(a) || TTalk.isRealNumber(b) ? TTalk.formatRealNumber(value) : TTalk.formatRawNumber(value);
		}catch(NumberFormatException e){ return null; }
	}

	static String div(String a, String b){
		if(a==null || b==null) return null;
		a = blankZero(a); b = blankZero(b);
		if(infinitySign(a) || infinitySign(b)) return null;
		try{ return TTalk.formatRealNumber(TTalk.parseNumber(a)/TTalk.parseNumber(b)); }
		catch(NumberFormatException e){ return null; }
	}

	/** x div y */
	static String idiv(String a, String b){
		if(a==null || b==null) return null;
		a = blankZero(a); b = blankZero(b);
		if(infinitySign(a) || infinitySign(b)) return null;
		try{
			double y = TTalk.parseNumber(b);
			if(y==0) return null;
			double value = TTalk.parseNumber(a)/y;
			return TTalk.formatRawNumber(value<0 ? Math.ceil(value) : Math.floor(value));
		}catch(NumberFormatException e){ return null; }
	}

	static String mod(String a, String b){
		if(a==null || b==null) return null;
		long x = smallInt(a), y = smallInt(b);
		if(x!=NO_INT && y!=NO_INT && y!=0){
			long value = x%y;
			if(value!=0 || x>=0) return wholeText(value); //a negative x gives -0.0 when it divides evenly
		}
		a = blankZero(a); b = blankZero(b);
		if(infinitySign(a) || infinitySign(b)) return null;
		try{
			if(TTalk.parseNumber(b)==0) return null;
			return TTalk.hyperCardMod(a, b);
		}catch(NumberFormatException e){ return null; }
	}

	static String pow(String a, String b){
		if(a==null || b==null) return null;
		a = blankZero(a); b = blankZero(b);
		if(b.equals("∞")) return null;
		try{ return TTalk.formatRealNumber(Math.pow(TTalk.parseNumber(a), TTalk.parseNumber(b))); }
		catch(NumberFormatException e){ return null; }
	}

	static String neg(String s){
		if(s==null) return null;
		boolean empty = s.trim().isEmpty();
		try{
			double value = empty ? 0 : -1.0*(Double.valueOf(s));
			return TTalk.isRealNumber(s) ? TTalk.formatRealNumber(value) : TTalk.formatRawNumber(value);
		}catch(NumberFormatException e){ return null; }
	}

	/** applyNumberFormat under the default format */
	static String formatted(String s){
		if(s==null) return null;
		int n = s.length();
		if(n>=1 && n<=15){
			char c = s.charAt(0);
			int i = 0;
			if(c=='-'){ i = 1; if(n==1) return TTalk.applyNumberFormat(s); c = s.charAt(1); }
			if(c>'0' && c<='9' || c=='0' && n==1){
				for(i++; i<n; i++){
					c = s.charAt(i);
					if(c<'0' || c>'9') return TTalk.applyNumberFormat(s);
				}
				return s;
			}
		}
		return TTalk.applyNumberFormat(s);
	}

	static String cat(String a, String b){
		if(a==null || b==null || TalkCollection.isCollection(a) || TalkCollection.isCollection(b)) return null;
		return a+b;
	}

	/** a & b & c …, left to right: null where a cat of two would give null. A text made of the pieces that starts as a
	 *  collection would have been one on the way (each is a start of the whole): the interpreter sees to that.
	 *  Java's own + (one string made at once) is quicker here than a StringBuilder. */
	private static boolean piece(String p){ return p!=null && !TalkCollection.isCollection(p); }
	private static String whole(String text){ return TalkCollection.isCollection(text) ? null : text; }
	static String cat3(String a, String b, String c){
		return piece(a) && piece(b) && piece(c) ? whole(a+b+c) : null;
	}
	static String cat4(String a, String b, String c, String d){
		return piece(a) && piece(b) && piece(c) && piece(d) ? whole(a+b+c+d) : null;
	}
	static String cat5(String a, String b, String c, String d, String e){
		return piece(a) && piece(b) && piece(c) && piece(d) && piece(e) ? whole(a+b+c+d+e) : null;
	}
	static String cat6(String a, String b, String c, String d, String e, String f){
		return piece(a) && piece(b) && piece(c) && piece(d) && piece(e) && piece(f) ? whole(a+b+c+d+e+f) : null;
	}
	static String cat7(String a, String b, String c, String d, String e, String f, String g){
		return piece(a) && piece(b) && piece(c) && piece(d) && piece(e) && piece(f) && piece(g) ? whole(a+b+c+d+e+f+g) : null;
	}
	static String cat8(String a, String b, String c, String d, String e, String f, String g, String h){
		return piece(a) && piece(b) && piece(c) && piece(d) && piece(e) && piece(f) && piece(g) && piece(h) ? whole(a+b+c+d+e+f+g+h) : null;
	}

	/** && */
	static String cat2(String a, String b){
		if(a==null || b==null || TalkCollection.isCollection(a) || TalkCollection.isCollection(b)) return null;
		return a+" "+b;
	}

	private static String bool(boolean value){ return value ? "true" : "false"; }

	/** the number of elements of v (Sim.collections): of a variable holding a collection, else the interpreter's */
	static String elementCount(Frame f, int v) throws xTalkException {
		int s = slot(f, v);
		if(s==0) return null;
		see(f, v, s);
		LiveNode n = liveOf(f, v);
		return n==null ? null : Integer.toString(n.size());
	}
	/** the number of elements of a value (an element read): of a collection, else the interpreter's */
	static String elementCount(String value){
		if(value==null || !TalkCollection.isCollection(value)) return null;
		try{ return Integer.toString(TTalk.collectionSize(TalkCollection.decode(value))); }
		catch(xTalkException e){ return null; }
	}

	/** the keys of a value that is empty or a collection (Sim.collections), else the interpreter's */
	static String keysOf(String value){
		if(value==null || !value.isEmpty() && !TalkCollection.isCollection(value)) return null;
		try{ return TTalk.keysText(value); }catch(xTalkException e){ return null; } //(the interpreter's error)
	}
	/** left is [not] among the kind chunks of text (Sim.among) */
	static String among(String kind, String left, String text){ return amongable(left, text) ? bool(TTalk.amongText(kind, left, text)) : null; }
	static String notAmong(String kind, String left, String text){ return amongable(left, text) ? bool(!TTalk.amongText(kind, left, text)) : null; }
	/** (a collection there: the lines of a dictionary are its element "lines" to the interpreter, reduceCollections) */
	private static boolean amongable(String left, String text){ return left!=null && text!=null && !TalkCollection.isCollection(text); }

	/** x is a type, x is not a type (Sim.isA: type names TTalk.isAType knows for any value) */
	static String isA(String type, String value){
		if(value==null) return null;
		Boolean typed = TTalk.isAType(type, value);
		return typed==null ? null : bool(typed);
	}
	static String isNotA(String type, String value){
		if(value==null) return null;
		Boolean typed = TTalk.isAType(type, value);
		return typed==null ? null : bool(!typed);
	}

	/** op: 0 <, 1 <=, 2 >, 3 >= */
	private static String order(String a, String b, int op){
		if(a==null || b==null) return null;
		long x = smallInt(a), y = smallInt(b);
		if(x!=NO_INT && y!=NO_INT){
			switch(op){
			case 0: return bool(x<y);
			case 1: return bool(x<=y);
			case 2: return bool(x>y);
			default: return bool(x>=y);
			}
		}
		if(a.equals("")) a = "0";
		if(b.equals("")) b = "0";
		if(TTalk.mayBeNumber(a) && TTalk.mayBeNumber(b)){
			try{
				double p = TTalk.parseNumber(a), q = TTalk.parseNumber(b);
				boolean same = TTalk.nearlyEqual(p, q);
				switch(op){
				case 0: return bool(!same && p<q);
				case 1: return bool(same || p<=q);
				case 2: return bool(!same && p>q);
				default: return bool(same || p>=q);
				}
			}catch(NumberFormatException e){ /* text below */ }
		}
		int cmp = TTalk.compareText(a, b);
		switch(op){
		case 0: return bool(cmp<0);
		case 1: return bool(cmp<=0);
		case 2: return bool(cmp>0);
		default: return bool(cmp>=0);
		}
	}
	static String lt(String a, String b){ return order(a, b, 0); }
	static String le(String a, String b){ return order(a, b, 1); }
	static String gt(String a, String b){ return order(a, b, 2); }
	static String ge(String a, String b){ return order(a, b, 3); }

	private static boolean equal(String a, String b){
		long x = smallInt(a), y = smallInt(b);
		if(x!=NO_INT && y!=NO_INT) return x==y;
		if(TTalk.mayBeNumber(a) && TTalk.mayBeNumber(b)){
			try{ return TTalk.nearlyEqual(TTalk.parseNumber(a), TTalk.parseNumber(b)); }
			catch(NumberFormatException e){ /* text below */ }
		}
		return TTalk.sameText(a, b);
	}
	static String eq(String a, String b){ return a==null || b==null ? null : bool(equal(a, b)); }
	static String ne(String a, String b){ return a==null || b==null ? null : bool(!equal(a, b)); }

	/** a contains b */
	static String contains(String a, String b){ return a==null || b==null ? null : bool(TTalk.containsText(a, b)); }
	/** a is not in b */
	static String notIn(String a, String b){ return a==null || b==null ? null : bool(!TTalk.containsText(b, a)); }

	private static int logical(String s){
		if(s.equalsIgnoreCase("true")) return 1;
		return s.equalsIgnoreCase("false") ? 0 : -1;
	}
	static String and(String a, String b){
		if(a==null || b==null) return null;
		int x = logical(a), y = logical(b);
		return x<0 || y<0 ? null : bool(x==1 && y==1);
	}
	static String or(String a, String b){
		if(a==null || b==null) return null;
		int x = logical(a), y = logical(b);
		return x<0 || y<0 ? null : bool(x==1 || y==1);
	}
	static String not(String s){
		if(s==null) return null;
		int x = logical(s);
		return x<0 ? null : bool(x==0);
	}

	/** A number copy of a quoted number (see TTalk.isQuotedNumberLiteral): a value is not the literal's token */
	static String copy(String s){ return new String(s); }

	static String chunk(String mode, String first, String container){
		if(first==null || container==null || TalkCollection.isCollection(container)) return null;
		long n = smallInt(first);
		if(n==NO_INT) return null;
		//item n / char n of a short text with n from 1 (the mode is the compiled constant): what getChunk does for them
		if(n>=1 && container.length()<TTalk.CHUNK_INDEX_MIN_LENGTH){
			if(mode=="item"){
				String d = TTalk.itemDelimiter;
				if(container.isEmpty()) return "";
				if(d!=null && d.length()==1) return pastEnd(mode, n, container, TTalk.delimitedChunk(container, d.charAt(0), (int)n, (int)n));
				if(d==null || d.isEmpty()) return pastEnd(mode, n, container, TTalk.delimitedChunk(container, ',', (int)n, (int)n));
			}
			else if(mode=="char" || mode=="character") return n>container.length() ? pastEnd(mode, n, container, "") : container.substring((int)n-1, (int)n);
		}
		return pastEnd(mode, n, container, TTalk.getChunk(mode, first, null, container));
	}

	static String chunkRange(String mode, String first, String last, String container){
		if(first==null || last==null || container==null || TalkCollection.isCollection(container) || !chunkNumber(first) || !chunkNumber(last)) return null;
		return pastEnd(mode, smallInt(first), container, TTalk.getChunk(mode, first, last, container));
	}

	/** value, or null (the interpreter runs the statement, and gives the warning) when warnings are looked for and value is
	 *  empty because chunk n is past the end of a text that is not empty (TalkWarnings.chunkRead) */
	private static String pastEnd(String mode, long n, String container, String value){
		if(!TalkWarnings.enabled || !value.isEmpty() || container.isEmpty() || n<1) return value;
		return n>TTalk.getNumberOfChunk(mode+"s", container) ? null : value;
	}

	private static boolean chunkNumber(String s){ return smallInt(s)!=NO_INT; }

	/** the number of lines of value */
	static String count(String mode, String value){
		if(value==null || TalkCollection.isCollection(value)) return null;
		return Integer.toString(TTalk.getNumberOfChunk(mode, value));
	}

	/** the first|…|last chunk of value (evalRelativeChunkAt) */
	static String relative(String mode, String which, String value){
		if(value==null || TalkCollection.isCollection(value)) return null;
		int ordinal = TTalk.ordinalChunkNumber(which);
		if(which.equalsIgnoreCase("last") || which.equalsIgnoreCase("middle")){
			int chunk = TTalk.getNumberOfChunk(mode+"s", value);
			if(chunk<=0) return "";
			return TTalk.getChunk(mode, Integer.toString(which.equalsIgnoreCase("last") ? chunk : chunk/2+1), "", value);
		}
		return ordinal>0 ? pastEnd(mode, ordinal, value, TTalk.getChunk(mode, Integer.toString(ordinal), "", value)) : null;
	}

	/** The arguments as evalBracketsAndCalls passes them: computed numbers formatted (mask), their values noted for those who want them */
	private static void arguments(String[] values, int mask){
		String[] raw = null;
		for(int i=0; mask!=0 && i<values.length; i++, mask>>>=1){
			if((mask&1)==0) continue;
			String value = values[i], text = formatted(value);
			if(!text.equals(value)){
				if(raw==null) raw = new String[values.length];
				raw[i] = value;
			}
			values[i] = text;
		}
		TTalk.noteRawArgs(values, raw);
	}

	/** A built-in function of PURE_FUNCTIONS */
	static String function(Frame f, String name, String[] values, int mask){
		for(String v : values) if(v==null) return null;
		if(values.length==1 && (name=="max" || name=="min" || name=="sum" || name=="average") && TTalk.plainNumberItems(values[0], -1)==null) return null;
		try{
			arguments(values, mask);
			Result r = TUtil.CallSystemFunction(name, values, f.target, f.mem, true);
			if(r==null || r.theResult==null) return null;
			if(!TTalk.numericFuncSet.contains(name)) return r.theResult;
			return TTalk.isNumericFunctionResult(name, r.theResult) ? TTalk.numericFunctionValue(name, r.theResult) : null;
		}catch(xTalkException | RuntimeException e){ return null; }
	}

	/** In the mask of {@link #call}: a name of TTalk.numericFuncSet */
	private static final int NUMERIC_NAME = 1<<31;

	/** Any other function: the message goes along the path, as in evalBracketsAndCalls. Result.numeric: a computed number */
	static Result call(Frame f, int line, String name, String[] values, int mask) throws xTalkException {
		mask |= f.callRaw;
		f.callRaw = 0;
		sync(f);
		ScriptDebugger.atLine(f.mem, line);
		arguments(values, mask);
		Result r = f.talk.callFunction(name, values, f.object, f.target, f.mem);
		if(f.calls==null) f.calls = new ArrayList<Object[]>(2);
		f.calls.add(new Object[]{name, null, r});
		if(r!=null && r.ret==-1){
			f.calls = null;
			TTalk.exitingToHyperCard = true;
			throw new ExitToHyperCard();
		}
		Result value = new Result();
		value.theResult = "";
		if(r!=null && r.theResult!=null){
			if(r.numeric){ value.theResult = r.theResult; value.numeric = true; }
			else if(mask<0 && TTalk.isNumericFunctionResult(name, r.theResult)){ value.theResult = TTalk.numericFunctionValue(name, r.theResult); value.numeric = true; }
			else value.theResult = r.theResult;
		}
		return value;
	}

	/** A statement that is a message to whoever takes it; null: an argument has no value here, and nothing has happened */
	static Result command(Frame f, int line, String name, String[] values, int mask, int words) throws xTalkException {
		for(String v : values) if(v==null) return null;
		if(name.equals(SET_SHAPE)) return setShape(f, line, values, words);
		f.calls = null; //the arguments' calls, done with
		mask |= f.commandRaw;
		f.commandRaw = 0;
		sync(f);
		ScriptDebugger.atLine(f.mem, line);
		TTalk.setStatementSource(f.scriptList.get(line));
		TTalk.lexicalScope(f.mem, f.object, f.scriptList, line);
		arguments(values, mask);
		Words w = (Words)f.sc.constants.get(words);
		return f.talk.compiledCommand(name, values, f.object, f.target, f.mem, w.words, w.types);
	}

	/** set the property of shape id … to … (Gen.planSetShape): values[0] the id, then the values; null: the interpreter's */
	private static Result setShape(Frame f, int line, String[] values, int words) throws xTalkException {
		OStack stack = HZ.stack();
		if(stack==null || stack.oxtOrigin || TTalk.stop || f.talk.sendPending()) return null;
		if(TTalk.commandHandlerKind("set", f.object)!=0) return null; // (an on set handler takes it)
		Words w = (Words)f.sc.constants.get(words);
		SetShapeForm form = setShapeForm(w);
		if(form==null) return null;
		f.calls = null;
		f.commandRaw = 0;
		sync(f);
		ScriptDebugger.atLine(f.mem, line);
		TTalk.setStatementSource(f.scriptList.get(line));
		TTalk.lexicalScope(f.mem, f.object, f.scriptList, line);
		String param = values.length==2 ? values[1] : String.join(",", java.util.Arrays.asList(values).subList(1, values.length));
		Result r = f.talk.compiledSetShape(w.words, w.typeArray(), form.at, form.idWord, values[0], form.property, param, f.mem, f.object, f.target);
		if(r!=null) setShapeRuns++;
		return r;
	}
	/** Compiled sets that ran (for the tests) */
	static volatile int setShapeRuns;
	/** Where the words of a compiled set are (planSetShape read them so), by the statement's words */
	private record SetShapeForm(int at, int idWord, String property){}
	private static final java.util.Map<Words,SetShapeForm> SET_SHAPE_FORMS = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<Words,SetShapeForm>());
	private static SetShapeForm setShapeForm(Words w){
		SetShapeForm known = SET_SHAPE_FORMS.get(w);
		if(known!=null) return known;
		ArrayList<String> s = w.words;
		int n = s.size(), i = 1;
		if(i<n && s.get(i).equalsIgnoreCase("the")) i++;
		if(i+2>=n) return null;
		String property = s.get(i).toLowerCase(Locale.ROOT);
		i += 2; // (the property, of)
		int at = i;
		if(i<n && SET_SHAPE_OWNERS.contains(s.get(i).toLowerCase(Locale.ROOT))) i++;
		if(i+1>=n || !s.get(i).equalsIgnoreCase("shape") || !s.get(i+1).equalsIgnoreCase("id")) return null;
		SetShapeForm form = new SetShapeForm(at, i+1, property);
		SET_SHAPE_FORMS.put(w, form);
		return form;
	}

	/** The same as the one-line then/else statement of an if: an error goes through the handling of that line's own run (TTalk.runInlineBranch), on to the if */
	static Result inlineCommand(Frame f, int line, String name, String[] values, int mask, int words, int branch) throws xTalkException {
		ArrayList<String> lines = ((TTalk.IfBranch)f.sc.constants.get(branch)).inlineLines();
		try{ return command(f, line, name, values, mask, words); }
		catch(xTalkException e){ f.talk.handleScriptError(e, f.object, lines, 0, f.mem, 1); }
		catch(RuntimeException e){
			e.printStackTrace();
			f.talk.handleScriptError(new xTalkException("Cannot interpret {0}", lines.get(0).trim()), f.object, lines, 0, f.mem, 1);
		}
		return new Result();
	}

	/** global a, b */
	static void declare(Frame f, int names) throws xTalkException {
		if(f.taggedCount>0) sync(f); //a local of that name in a number was not the global
		MemoryData g = TTalk.globalData, m = f.mem;
		for(String name : (String[])f.sc.constants.get(names)){
			//a global there already: what declareGlobal does comes to this (planGlobal takes lower case variable words only)
			if(g.treeset.contains(name) && g.indexOfName(name)>=0){
				if(m.globals==null) m.globals = new TreeSet<String>();
				m.globals.add(name);
				TTalk.languageWordDeclared(m, name);
			}
			else TTalk.declareGlobal(m, name);
		}
	}

	/** A call's value used as text */
	static String shown(Result r){ return r.numeric ? formatted(r.theResult) : r.theResult; }

	/** The number of a call's value as an argument: the interpreter sees to one that a format would change */
	static String argument(Result r){
		if(!r.numeric) return r.theResult;
		String text = formatted(r.theResult);
		return text.equals(r.theResult) ? text : null;
	}

	/** put a call's value into a variable */
	static boolean assignCall(Frame f, int v, Result r) throws xTalkException { return assign(f, v, r.theResult, r.numeric); }
	static void getCall(Frame f, int v, Result r) throws xTalkException { getInto(f, v, r.theResult, r.numeric); }
	static Result returnedCall(Frame f, Result r){ return returned(f, r.theResult, r.numeric); }

	static boolean notVariable(Frame f, String word){ return !f.mem.treeset.contains(word); }

	/** the ticks */
	static String clock(Frame f, String name){
		try{
			Result r = TUtil.CallSystemFunction(name, new String[0], f.target, f.mem, true);
			if(r==null || r.theResult==null || !TTalk.isNumericFunctionResult(name, r.theResult)) return null;
			return TTalk.numericFunctionValue(name, r.theResult);
		}catch(xTalkException | RuntimeException e){ return null; }
	}

	/** the keysDown (HostText); null: the interpreter */
	static String hostText(Frame f, String name){
		try{
			Result r = TUtil.CallSystemFunction(name, new String[0], f.target, f.mem, true);
			return r==null ? null : r.theResult;
		}catch(xTalkException | RuntimeException e){ return null; }
	}

	/** the itemDelimiter and the like */
	static String property(Frame f, String name){
		try{ return TUtil.CallSystemFunction(name, null, f.target, f.mem, true).theResult; }
		catch(xTalkException | RuntimeException e){ return null; }
	}

	// ------------------------------------------------------------------ expression trees

	/** Not something this compiler takes: the statement stays with the interpreter. */
	static final class Reject extends Exception {
		private static final long serialVersionUID = 1L;
		Reject(String why){ super(why, null, false, TRACE); }
	}

	private abstract static class Node {
		/** a computed number: formatted when it becomes text */
		boolean numeric(){ return false; }
		int depth(){ return 1; }
		abstract void emit(Gen g, JitClassFile.Code c) throws Reject;
		/** The number registers from n on that {@link #emitNumber} and {@link #emitTruth} use */
		int registers(){ return 1; }
		/** Register n = its number and kind; to fail if it has none, with nothing changed. The stack is empty and nothing here
		 *  branches but to fail, as a register does not last over a label. comparing: as a comparison reads it. */
		void emitNumber(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing) throws Reject {
			c.var(JitClassFile.ALOAD, 0);
			emit(g, c);
			c.iconst(comparing ? 1 : 0);
			c.invokestatic(RT, "parse", "(L"+FRAME+";L"+STR+";Z)I");
			g.kindOrFail(c, fail, n);
			c.var(JitClassFile.ALOAD, 0);
			c.getfield(FRAME, "number", "D");
			c.var(JitClassFile.DSTORE, Gen.number(n));
		}
		/** The kind of register n = 1 or 0 by its value as a condition; to fail if it is no boolean. As {@link #emitNumber}. */
		void emitTruth(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n) throws Reject {
			emit(g, c);
			c.invokestatic(RT, "truth", "(L"+STR+";)I");
			g.kindOrFail(c, fail, n);
		}
		/** {@link #emitTruth} is worth trying before the strings: a comparison of numbers is in it */
		boolean truthByNumbers(){ return false; }
	}

	private static final class Lit extends Node {
		final String text;
		final boolean copy;
		/** As a number */
		final int kind;
		Lit(String text, boolean copy){
			this.text = text;
			this.copy = copy;
			kind = kindOf(text);
		}
		@Override void emit(Gen g, JitClassFile.Code c) throws Reject {
			g.ldc(c, text);
			if(copy) c.invokestatic(RT, "copy", "(L"+STR+";)L"+STR+";");
		}
		@Override void emitNumber(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing) throws Reject {
			if(kind<0 || comparing && (kind&ODD)!=0){
				super.emitNumber(g, c, fail, n, comparing);
				return;
			}
			c.dconst(valueOf(text));
			c.var(JitClassFile.DSTORE, Gen.number(n));
			c.iconst(kind);
			c.var(JitClassFile.ISTORE, Gen.kind(n));
		}
	}

	/** LONE_ARG: a variable alone as an argument of a handler's call or message, a computed number in it given unformatted
	 *  and noted as such (TTalk.noteRawArgs), as the interpreter's Evalution of the argument gives lastEvalRaw */
	private static final int LONE = 0, ARITH = 1, TEXT = 2, LONE_ARG = 3;

	private static final class Var extends Node {
		final int index;
		int use;
		Var(int index, int use){ this.index = index; this.use = use; }
		@Override void emit(Gen g, JitClassFile.Code c){
			c.var(JitClassFile.ALOAD, 0);
			c.iconst(index);
			c.invokestatic(RT, use==LONE ? "lone" : use==ARITH ? "arith" : use==LONE_ARG ? "loneArgument" : "text", "(L"+FRAME+";I)L"+STR+";");
		}
		@Override void emitNumber(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing) throws Reject {
			if(use==ARITH) emitHeld(g, c, fail, n, comparing);
			else super.emitNumber(g, c, fail, n, comparing);
		}
		/** The number as it is, a computed one with its precision */
		void emitHeld(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing){
			c.var(JitClassFile.ALOAD, 0);
			c.iconst(index);
			c.invokestatic(RT, comparing ? "compared" : "numbered", "(L"+FRAME+";I)I");
			g.kindOrFail(c, fail, n);
			c.var(JitClassFile.ALOAD, 0);
			c.iconst(index);
			c.invokestatic(RT, "numberOf", "(L"+FRAME+";I)D");
			c.var(JitClassFile.DSTORE, Gen.number(n));
		}
	}

	/** the number of elements of v: the size of the collection the variable holds (RT.elementCount), not its text */
	private static final class ElementCount extends Node {
		final int index;
		ElementCount(int index){ this.index = index; }
		@Override void emit(Gen g, JitClassFile.Code c){
			c.var(JitClassFile.ALOAD, 0);
			c.iconst(index);
			c.invokestatic(RT, "elementCount", "(L"+FRAME+";I)L"+STR+";");
		}
	}

	/** A variable alone as an operand before a call (TTalk.orderedOperands): its value goes on the statement's list of calls, for
	 *  the interpreter if it has to finish the statement (TTalk.replayedRead), as it would read the variable after the call */
	private static final class Read extends Node {
		final Var var;
		Read(Var var){ this.var = var; }
		@Override void emit(Gen g, JitClassFile.Code c){
			var.emit(g, c);
			c.var(JitClassFile.ALOAD, 0);
			c.iconst(var.index);
			c.iconst(var.use==ARITH ? 1 : 0);
			c.invokestatic(RT, "recordRead", "(L"+STR+";L"+FRAME+";IZ)L"+STR+";");
		}
	}

	/** (…) */
	private static final class Paren extends Node {
		final Node inner;
		Paren(Node inner){ this.inner = inner; }
		@Override boolean numeric(){ return inner.numeric(); }
		@Override int depth(){ return inner.depth(); }
		@Override void emit(Gen g, JitClassFile.Code c) throws Reject { inner.emit(g, c); }
		@Override int registers(){ return inner.registers(); }
		@Override void emitNumber(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing) throws Reject { inner.emitNumber(g, c, fail, n, comparing); }
		@Override void emitTruth(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n) throws Reject { inner.emitTruth(g, c, fail, n); }
		@Override boolean truthByNumbers(){ return inner.truthByNumbers(); }
	}

	/** v[k1] or v[k1][k2]: an element of the collection in a variable, read where it is (LiveNode) */
	private static final class Index extends Node {
		final int variable;
		final Node first, second;
		/** In an expression with calls: the value read goes on the statement's list of calls, for the interpreter if it has to
		 *  finish the statement (TTalk.replayedIndex), as it would read the element again after calls that may change it */
		boolean recorded;
		Index(int variable, Node first, Node second){ this.variable = variable; this.first = first; this.second = second; }
		@Override int depth(){ return 2 + Math.max(first.depth(), second==null ? 0 : 1+second.depth()); }
		@Override void emit(Gen g, JitClassFile.Code c) throws Reject {
			c.var(JitClassFile.ALOAD, 0);
			c.iconst(variable);
			first.emit(g, c);
			if(second==null) c.invokestatic(RT, "index1", "(L"+FRAME+";IL"+STR+";)L"+STR+";");
			else{
				second.emit(g, c);
				c.invokestatic(RT, "index2", "(L"+FRAME+";IL"+STR+";L"+STR+";)L"+STR+";");
			}
			if(recorded){
				c.var(JitClassFile.ALOAD, 0);
				c.invokestatic(RT, "recordIndex", "(L"+STR+";L"+FRAME+";)L"+STR+";");
			}
		}
		/** An element of an array of numbers is read as its number, without its text */
		@Override void emitNumber(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing) throws Reject {
			if(recorded){
				super.emitNumber(g, c, fail, n, comparing);
				return;
			}
			c.var(JitClassFile.ALOAD, 0);
			c.iconst(variable);
			first.emit(g, c);
			if(second!=null) second.emit(g, c);
			c.iconst(comparing ? 1 : 0);
			if(second==null) c.invokestatic(RT, "indexNumber1", "(L"+FRAME+";IL"+STR+";Z)I");
			else c.invokestatic(RT, "indexNumber2", "(L"+FRAME+";IL"+STR+";L"+STR+";Z)I");
			g.kindOrFail(c, fail, n);
			c.var(JitClassFile.ALOAD, 0);
			c.getfield(FRAME, "number", "D");
			c.var(JitClassFile.DSTORE, Gen.number(n));
		}
	}

	/** A helper of String arguments */
	private static class Call extends Node {
		final String method;
		final boolean numeric;
		final Node[] args;
		final String prefix;
		Call(String method, boolean numeric, String prefix, Node... args){ this.method = method; this.numeric = numeric; this.prefix = prefix; this.args = args; }
		@Override boolean numeric(){ return numeric; }
		@Override int depth(){
			int d = 1, k = prefix!=null ? 1 : 0;
			for(Node n : args){ d = Math.max(d, k+n.depth()); k++; }
			return d;
		}
		@Override void emit(Gen g, JitClassFile.Code c) throws Reject {
			StringBuilder descriptor = new StringBuilder("(");
			if(prefix!=null){ g.ldc(c, prefix); descriptor.append('L').append(STR).append(';'); }
			for(Node n : args){ n.emit(g, c); descriptor.append('L').append(STR).append(';'); }
			c.invokestatic(RT, method, descriptor.append(")L").append(STR).append(';').toString());
		}
	}

	/** a & b [& c …]: cat, cat3 … cat8 */
	private static final class Cat extends Call {
		static final int MAX = 8;
		Cat(Node... args){ super(args.length==2 ? "cat" : "cat"+args.length, false, null, args); }
		Cat with(Node next){
			Node[] more = Arrays.copyOf(args, args.length+1);
			more[args.length] = next;
			return new Cat(more);
		}
	}

	/** Arithmetic: on strings where the value goes on as text, on numbers where nothing can see them in between. */
	private static final class Arith extends Call {
		Arith(String method, Node... args){ super(method, true, null, args); }
		@Override int registers(){ return args.length==1 ? args[0].registers() : Math.max(args[0].registers(), 1+args[1].registers()); }
		@Override void emitNumber(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing) throws Reject {
			args[0].emitNumber(g, c, fail, n, false);
			int d = Gen.number(n), k = Gen.kind(n);
			if(args.length==1){ //neg: blank is +0 to it, what is more left to the interpreter
				c.var(JitClassFile.ILOAD, k);
				c.iconst(ODD);
				c.op(JitClassFile.IAND);
				c.jump(JitClassFile.IFNE, fail);
				c.var(JitClassFile.DLOAD, d);
				c.op(JitClassFile.DNEG);
				c.var(JitClassFile.DSTORE, d);
				c.var(JitClassFile.DLOAD, d);
				c.var(JitClassFile.ILOAD, k);
				c.op(JitClassFile.ICONST_0);
				c.invokestatic(RT, "kind", "(DII)I");
				c.var(JitClassFile.ISTORE, k);
				return;
			}
			args[1].emitNumber(g, c, fail, n+1, false);
			int d2 = Gen.number(n+1), k2 = Gen.kind(n+1);
			if(method=="mod" || method=="idiv"){
				c.var(JitClassFile.DLOAD, d2);
				c.op(JitClassFile.DCONST_0);
				c.op(JitClassFile.DCMPL);
				c.jump(JitClassFile.IFEQ, fail);
			}
			c.var(JitClassFile.DLOAD, d);
			c.var(JitClassFile.DLOAD, d2);
			switch(method){
			case "add": c.op(JitClassFile.DADD); break;
			case "sub": c.op(JitClassFile.DSUB); break;
			case "mul": c.op(JitClassFile.DMUL); break;
			case "div": c.op(JitClassFile.DDIV); break;
			case "pow": c.invokestatic("java/lang/Math", "pow", "(DD)D"); break;
			case "idiv": c.invokestatic(RT, "divNumber", "(DD)D"); break;
			default:
				c.var(JitClassFile.ILOAD, k);
				c.var(JitClassFile.ILOAD, k2);
				c.invokestatic(RT, "modNumber", "(DDII)D");
				break;
			}
			c.var(JitClassFile.DSTORE, d);
			c.var(JitClassFile.DLOAD, d);
			if(method=="div" || method=="pow"){
				c.op(JitClassFile.ICONST_0+1);
				c.invokestatic(RT, "norm", "(DI)I");
			}
			else if(method=="idiv"){
				c.op(JitClassFile.ICONST_0);
				c.invokestatic(RT, "norm", "(DI)I");
			}
			else{
				c.var(JitClassFile.ILOAD, k);
				c.var(JitClassFile.ILOAD, k2);
				c.invokestatic(RT, "kind", "(DII)I");
			}
			c.var(JitClassFile.ISTORE, k);
		}
	}

	/** A number of a comparison: worth trying only with what is a number more often than not */
	private static boolean comparesAsNumber(Node n){
		if(n.numeric()) return true;
		Node p = strip(n);
		if(p instanceof Var v) return v.use==ARITH;
		return p instanceof Lit l && l.kind>=0 && (l.kind&ODD)==0;
	}

	/** A comparison: on numbers if both sides turn out to be numbers a comparison reads as such, or else on strings */
	private static final class Compare extends Call {
		Compare(String method, Node a, Node b){ super(method, false, null, a, b); }
		@Override boolean truthByNumbers(){ return comparesAsNumber(args[0]) && comparesAsNumber(args[1]); }
		@Override int registers(){ return Math.max(args[0].registers(), 1+args[1].registers()); }
		@Override void emitTruth(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n) throws Reject {
			if(!truthByNumbers()){
				super.emitTruth(g, c, fail, n);
				return;
			}
			args[0].emitNumber(g, c, fail, n, true);
			args[1].emitNumber(g, c, fail, n+1, true);
			c.var(JitClassFile.DLOAD, Gen.number(n));
			c.var(JitClassFile.DLOAD, Gen.number(n+1));
			c.var(JitClassFile.ILOAD, Gen.kind(n));
			c.var(JitClassFile.ILOAD, Gen.kind(n+1));
			c.op(JitClassFile.IOR);
			String name;
			switch(method){
			case "lt": name = "isLess"; break;
			case "le": name = "isLessOrSame"; break;
			case "gt": name = "isMore"; break;
			case "ge": name = "isMoreOrSame"; break;
			case "eq": name = "isSame"; break;
			default: name = "isOther"; break;
			}
			c.invokestatic(RT, name, "(DDI)Z");
			c.var(JitClassFile.ISTORE, Gen.kind(n));
		}
	}

	/** and, or, not */
	private static final class Logic extends Call {
		Logic(String method, Node... args){ super(method, false, null, args); }
		@Override boolean truthByNumbers(){ return args[0].truthByNumbers() || args.length>1 && args[1].truthByNumbers(); }
		@Override int registers(){ return args.length==1 ? args[0].registers() : Math.max(args[0].registers(), 1+args[1].registers()); }
		@Override void emitTruth(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n) throws Reject {
			int k = Gen.kind(n);
			args[0].emitTruth(g, c, fail, n);
			if(args.length==1){
				c.var(JitClassFile.ILOAD, k);
				c.op(JitClassFile.ICONST_0+1);
				c.op(JitClassFile.IXOR);
			}
			else{ //both sides: one that is no boolean is an error whatever the other says
				args[1].emitTruth(g, c, fail, n+1);
				c.var(JitClassFile.ILOAD, k);
				c.var(JitClassFile.ILOAD, Gen.kind(n+1));
				c.op(method=="and" ? JitClassFile.IAND : JitClassFile.IOR);
			}
			c.var(JitClassFile.ISTORE, k);
		}
	}

	/** A value computed before the rest of the expression (an expression with calls goes in the interpreter's order) */
	private static final class Temp extends Node {
		final int slot;
		final Node inner;
		/** The value of a variable alone (Var LONE_ARG) as the argument with this bit of a call (rawCall) or of the command (rawCommand) */
		int rawBit;
		boolean rawCommand;
		Temp(int slot, Node inner){ this.slot = slot; this.inner = inner; }
		@Override boolean numeric(){ return inner.numeric(); }
		@Override void emit(Gen g, JitClassFile.Code c){ c.var(JitClassFile.ALOAD, slot); }
	}

	/** The value of a call: whether it is a computed number shows when it has been made */
	private static final class CallValue extends Node {
		final int slot;
		String use = "raw";
		CallValue(int slot){ this.slot = slot; }
		@Override void emit(Gen g, JitClassFile.Code c){
			c.var(JitClassFile.ALOAD, slot);
			c.invokestatic(RT, "filled", "(L"+RESULT+";)L"+RESULT+";");
			if(use.equals("raw")) c.getfield(RESULT, "theResult", "L"+STR+";");
			else c.invokestatic(RT, use, "(L"+RESULT+";)L"+STR+";");
		}
		/** An inlined function's number as it is (Inlined), no text on the way */
		@Override void emitNumber(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing) throws Reject {
			if(!use.equals("raw")){
				super.emitNumber(g, c, fail, n, comparing);
				return;
			}
			c.var(JitClassFile.ALOAD, 0);
			c.var(JitClassFile.ALOAD, slot);
			c.iconst(comparing ? 1 : 0);
			c.invokestatic(RT, "callNumber", "(L"+FRAME+";L"+RESULT+";Z)I");
			g.kindOrFail(c, fail, n);
			c.var(JitClassFile.ALOAD, 0);
			c.getfield(FRAME, "number", "D");
			c.var(JitClassFile.DSTORE, Gen.number(n));
		}
	}

	/** The functions of a number with a method here, by the method that gives the kind of the value */
	private static final java.util.Map<String,String> NUMBER_FUNCTIONS = java.util.Map.ofEntries(
		java.util.Map.entry("sqrt", "realKind"), java.util.Map.entry("sin", "realKind"), java.util.Map.entry("cos", "realKind"),
		java.util.Map.entry("tan", "realKind"), java.util.Map.entry("atan", "realKind"), java.util.Map.entry("exp", "realKind"),
		java.util.Map.entry("exp1", "realKind"), java.util.Map.entry("exp2", "realKind"), java.util.Map.entry("ln", "realKind"),
		java.util.Map.entry("ln1", "realKind"), java.util.Map.entry("log2", "realKind"), java.util.Map.entry("abs", "absKind"),
		java.util.Map.entry("trunc", "integerKind"), java.util.Map.entry("round", "integerKind"), java.util.Map.entry("random", "integerKind"));
	private static final java.util.Set<String> PAIR_FUNCTIONS = java.util.Set.of("max", "min");

	/** A built-in function called directly */
	private static final class Function extends Node {
		final String name;
		final Node[] args;
		final int mask;
		Function(String name, Node[] args, int mask){ this.name = name; this.args = args; this.mask = mask; }
		@Override boolean numeric(){ return TTalk.numericFuncSet.contains(name); }
		@Override int depth(){ return arrayDepth(args)+2; }
		boolean ofNumbers(){ return args.length==1 ? NUMBER_FUNCTIONS.containsKey(name) : args.length==2 && PAIR_FUNCTIONS.contains(name); }
		@Override int registers(){
			if(!ofNumbers()) return 1;
			return args.length==1 ? args[0].registers() : Math.max(args[0].registers(), 1+args[1].registers());
		}
		/** An argument as the function reads it: at full precision, also a variable holding a computed number */
		private void argument(Gen g, JitClassFile.Code c, JitClassFile.Label fail, Node arg, int n) throws Reject {
			if(arg instanceof Var v && v.use==LONE && name!="random") v.emitHeld(g, c, fail, n, false);
			else arg.emitNumber(g, c, fail, n, false);
		}
		@Override void emitNumber(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing) throws Reject {
			if(!ofNumbers()){
				super.emitNumber(g, c, fail, n, comparing);
				return;
			}
			argument(g, c, fail, args[0], n);
			int d = Gen.number(n);
			if(args.length==2){
				argument(g, c, fail, args[1], n+1);
				c.var(JitClassFile.DLOAD, d);
				c.var(JitClassFile.DLOAD, Gen.number(n+1));
				c.invokestatic(RT, name.equals("max") ? "fnMax" : "fnMin", "(DD)D");
			}
			else c.var(JitClassFile.DLOAD, d);
			if(name=="random"){
				if(args[0].numeric()) c.var(JitClassFile.ILOAD, Gen.kind(n));
				else c.op(JitClassFile.ICONST_0);
				c.invokestatic(RT, "fnRandom", "(DI)D");
				c.var(JitClassFile.DSTORE, d);
				c.var(JitClassFile.DLOAD, d);
				c.var(JitClassFile.DLOAD, d);
				c.op(JitClassFile.DCMPL);
				c.jump(JitClassFile.IFNE, fail);
			}
			else{
				if(args.length==1) c.invokestatic(RT, "fn"+Character.toUpperCase(name.charAt(0))+name.substring(1), "(D)D");
				c.var(JitClassFile.DSTORE, d);
			}
			c.invokestatic(RT, "noteFunction", "()V");
			c.var(JitClassFile.DLOAD, d);
			c.invokestatic(RT, args.length==2 ? "realKind" : NUMBER_FUNCTIONS.get(name), "(D)I");
			c.var(JitClassFile.ISTORE, Gen.kind(n));
		}
		@Override void emit(Gen g, JitClassFile.Code c) throws Reject {
			c.var(JitClassFile.ALOAD, 0);
			g.ldc(c, name);
			g.array(c, args);
			c.iconst(mask);
			c.invokestatic(RT, "function", "(L"+FRAME+";L"+STR+";[L"+STR+";I)L"+STR+";");
		}
	}

	private static int arrayDepth(Node[] args){
		int d = 1;
		for(Node n : args) d = Math.max(d, 3+n.depth());
		return d;
	}

	/** the itemDelimiter */
	private static final class Property extends Node {
		final String name;
		Property(String name){ this.name = name; }
		@Override void emit(Gen g, JitClassFile.Code c) throws Reject {
			c.var(JitClassFile.ALOAD, 0);
			g.ldc(c, name);
			c.invokestatic(RT, "property", "(L"+FRAME+";L"+STR+";)L"+STR+";");
		}
	}

	/** the ticks */
	private static final class Clock extends Node {
		final String name;
		Clock(String name){ this.name = name; }
		@Override boolean numeric(){ return true; }
		@Override void emit(Gen g, JitClassFile.Code c) throws Reject {
			c.var(JitClassFile.ALOAD, 0);
			g.ldc(c, name);
			c.invokestatic(RT, "clock", "(L"+FRAME+";L"+STR+";)L"+STR+";");
		}
	}

	/** the keysDown: the host's text, as the THE_FUNC pass gets it (TUtil.CallSystemFunction, no message) */
	private static final class HostText extends Node {
		final String name;
		HostText(String name){ this.name = name; }
		@Override void emit(Gen g, JitClassFile.Code c) throws Reject {
			c.var(JitClassFile.ALOAD, 0);
			g.ldc(c, name);
			c.invokestatic(RT, "hostText", "(L"+FRAME+";L"+STR+";)L"+STR+";");
		}
	}

	/** The tree under its brackets, if the expression's value comes out of it as a number: no text on the way */
	/** The arguments of a statement that is a message */
	private static final class Command extends Node {
		final String name;
		final Words words;
		final Node[] args;
		final int mask;
		Command(String name, Words words, Node[] args, int mask){ this.name = name; this.words = words; this.args = args; this.mask = mask; }
		@Override int depth(){ return arrayDepth(args)+4; }
		@Override void emit(Gen g, JitClassFile.Code c) throws Reject { throw new Reject("no value"); }
	}

	private static Node numberRoot(Node n){
		while(n instanceof Paren q) n = q.inner;
		return (n instanceof Arith || n instanceof Function f && f.ofNumbers() || n instanceof Held) && n.registers()<=Gen.NUMBER_REGISTERS ? n : null;
	}

	/** n is a (…), maybe in a Temp */
	private static boolean parenthesized(Node n){
		while(n instanceof Temp t) n = t.inner;
		return n instanceof Paren;
	}
	private static Node strip(Node n){
		while(true){
			if(n instanceof Paren q) n = q.inner;
			else if(n instanceof Temp t) n = t.inner;
			else return n;
		}
	}

	/** An operand of arithmetic: variables as they are */
	private static Node arithOperand(Node n){
		if(strip(n) instanceof Var v) v.use = ARITH;
		return n;
	}

	/** A value that becomes text: formatted if it is a computed number */
	private static Node textOperand(Node n){
		Node p = strip(n);
		if(p instanceof Var v){ v.use = TEXT; return n; }
		if(p instanceof CallValue v){ v.use = "shown"; return n; }
		return n.numeric() ? new Call("formatted", false, null, n) : n;
	}

	/** A computed number in a held register (Gen.heldNumber/heldKind, which last over labels): a parameter of an inlined
	 *  function given one, or the value of an inlined function whose returns are all computed numbers */
	private static final class Held extends Node {
		final int k;
		Held(int k){ this.k = k; }
		@Override boolean numeric(){ return true; }
		@Override void emit(Gen g, JitClassFile.Code c){
			c.var(JitClassFile.DLOAD, Gen.heldNumber(k));
			c.var(JitClassFile.ILOAD, Gen.heldKind(k));
			c.invokestatic(RT, "rawText", "(DI)L"+STR+";");
		}
		@Override void emitNumber(Gen g, JitClassFile.Code c, JitClassFile.Label fail, int n, boolean comparing){
			//(a comparison reads its raw text as a number too: formatRawNumber writes no exponent, mayBeNumber takes NaN and Infinity)
			c.var(JitClassFile.DLOAD, Gen.heldNumber(k));
			c.var(JitClassFile.DSTORE, Gen.number(n));
			c.var(JitClassFile.ILOAD, Gen.heldKind(k));
			c.var(JitClassFile.ISTORE, Gen.kind(n));
		}
	}

	/** -Dhz.talk.jit.inline=false: every call of a user function stays a message (as before 2026-11-15) */
	private static final boolean INLINE = !"false".equals(System.getProperty("hz.talk.jit.inline"));
	/** Inlined functions within inlined functions at most */
	private static final int INLINE_DEPTH = 3;
	/** Lines of an inlined function's body at most */
	private static final int INLINE_LINES = 16;

	/** What Inline.of found for the functions called from one object's scripts, for the scripts as they were at an epoch
	 *  (HZ.scriptEpoch). The object holds it (OObject.jitInlines): in a static map it kept closed stacks in memory. */
	static final class InlineCache {
		private final int epoch;
		private final HashMap<String,Inline> functions = new HashMap<String,Inline>();
		private InlineCache(int epoch){ this.epoch = epoch; }
	}

	/**
	 * A function whose body is nothing but return statements: "if condition then return value" lines and a last "return value"
	 * (blank lines and comments between). It has no variables but its parameters, no message of its own but other such
	 * functions and the built-in functions of PURE_FUNCTIONS, and changes nothing, so its call can be compiled into the
	 * statement that makes it (InlineStep) with the arguments as numbers or texts, no message, no variables, no MemoryData.
	 * Read as the interpreter reads it for a call: its lines tokenized with the parameters as the only variables, the one-line
	 * ifs as cachedIfStructure has them. The call's message must still reach this handler first when the code runs
	 * (InlineSite, by the text of its lines).
	 */
	private static final class Inline {
		final String name;
		final OObject owner;
		final String[] params;
		/** The handler line to the end line */
		final String[] lines;
		final ArrayList<Branch> branches = new ArrayList<Branch>();
		/** It can end without a return: its value is empty then */
		boolean fallsThrough = true;
		/** Whether it is compiled in place inside these inlined functions (Sim.inline, by their names) */
		final HashMap<String,Boolean> trials = new HashMap<String,Boolean>();
		/** cond: the condition's words (null for the last return); value: "return …" */
		record Branch(Words cond, Words value){}

		Inline(String name, OObject owner, String[] params, String[] lines){ this.name = name; this.owner = owner; this.params = params; this.lines = lines; }

		private static final Inline NONE = new Inline("", null, new String[0], new String[0]);

		static synchronized Inline of(OObject start, String name){
			if(start==null) return null;
			int epoch = HZ.scriptEpoch;
			InlineCache cache = start.jitInlines;
			if(cache==null || cache.epoch!=epoch) cache = start.jitInlines = new InlineCache(epoch);
			Inline known = cache.functions.get(name);
			if(known==null){
				try{ known = read(start, name); }
				catch(xTalkException | RuntimeException e){ known = null; }
				if(known==null) known = NONE;
				cache.functions.put(name, known);
			}
			return known==NONE ? null : known;
		}

		private static Inline read(OObject start, String name) throws xTalkException {
			if(start==null || TTalk.funcSet==null) return null;
			Object[] found = TTalk.staticHandler(start, name, true);
			if(found==null) return null;
			OObject owner = (OObject)found[0];
			HandlerEntry e = (HandlerEntry)found[1];
			String[] params = e.parameters;
			if(params==null || e.end-e.start>INLINE_LINES) return null;
			for(String p : params)
				if(TTalk.funcSet.contains(p) || TTalk.commandSet.contains(p) || TTalk.propertySet.contains(p) || SPECIAL_WORDS.contains(p)) return null;
			//a variable of the script (local or constant outside its handlers) named like a constant is no parameter either, but the
			//body would have it as the constant (see constantsPlain)
			TTalk.ScriptState state = TTalk.scriptState(owner);
			for(String n : state.locals) if(constantBit(n)!=0) return null;
			for(String n : state.constants.keySet()) if(constantBit(n)!=0) return null;
			ArrayList<String> script = e.script;
			String[] lines = new String[e.end-e.start+2];
			for(int k=0; k<lines.length; k++) lines[k] = script.get(e.start-1+k);
			Inline fn = new Inline(name.toLowerCase(Locale.ROOT), owner, params, lines);
			TreeSet<String> vars = new TreeSet<String>(Arrays.asList(params));
			for(int l=e.start; l<e.end; l++){
				Words w = tokens(script.get(l), vars, true);
				if(w.size()==0) continue;
				if(w.types.get(0)==TTalk.wordType.STRING) return null;
				String first = w.get(0);
				if(first.equalsIgnoreCase("return")){
					fn.branches.add(new Branch(null, w));
					fn.fallsThrough = false;
					return fn; //what follows is never reached
				}
				if(!first.equalsIgnoreCase("if")) return null;
				TTalk.IfStructure structure = TTalk.cachedIfStructure(owner, script, l, e.end-1, w.words, w.types);
				if(structure.branches.size()!=1 || structure.endLine!=l) return null;
				TTalk.IfBranch branch = structure.branches.get(0);
				if(branch.condition==null || branch.nested!=null || branch.inlineScript==null || branch.bodyStart>=0) return null;
				ArrayList<String> then = branch.inlineLines();
				if(then.size()!=1) return null;
				Words value = tokens(then.get(0), vars, true);
				if(value.size()==0 || value.types.get(0)==TTalk.wordType.STRING || !value.get(0).equalsIgnoreCase("return")) return null;
				Words cond = tokens(branch.condition, vars, false);
				if(cond.size()==0) return null;
				fn.branches.add(new Branch(cond, value));
			}
			return fn;
		}

		private static Words tokens(String text, TreeSet<String> vars, boolean isCmd){
			Words w = new Words(new ArrayList<String>(), new ArrayList<TTalk.wordType>());
			TTalk.fullresolution(text, w.words, w.types, new TreeSet<String>(vars), isCmd);
			return w;
		}
	}

	/** Where an inlined function's message goes: it must reach the handler of these lines first (by their text, so that the
	 *  ahead-of-time code of the web player holds as well), the functions inlined into it from that handler's object on.
	 *  Checked again when the stack, card, scripts or externals have changed. */
	static final class InlineSite {
		final String name;
		final String[] lines;
		final ArrayList<InlineSite> children = new ArrayList<InlineSite>();
		private OObject object, owner;
		private OStack stack;
		private OCard card;
		private int epoch = -1, generation = -1;
		private boolean valid;
		InlineSite(String name, String[] lines){ this.name = name; this.lines = lines; }

		int depth(){
			int d = 0;
			for(InlineSite c : children) d = Math.max(d, c.depth());
			return d+1;
		}
		boolean clear(OObject start){
			OStack s = HZ.stack();
			OCard c = s==null ? null : s.curCard;
			if(start!=object || s!=stack || c!=card || epoch!=HZ.scriptEpoch || generation!=Rsrc.xcmdGeneration){
				object = start; stack = s; card = c; epoch = HZ.scriptEpoch; generation = Rsrc.xcmdGeneration;
				valid = check(start);
			}
			return valid && !stopped();
		}
		private boolean check(OObject start){
			Object[] found = TTalk.staticHandler(start, name, true);
			if(found==null) return false;
			HandlerEntry e = (HandlerEntry)found[1];
			if(e.end-e.start+2!=lines.length) return false;
			for(int k=0; k<lines.length; k++) if(!lines[k].equals(e.script.get(e.start-1+k))) return false;
			owner = (OObject)found[0];
			for(InlineSite c : children) if(!c.check(owner)) return false;
			return true;
		}
		/** A breakpoint in it: the call is the debugger's */
		private boolean stopped(){
			if(owner.checkpoints!=null) return true;
			for(InlineSite c : children) if(c.stopped()) return true;
			return false;
		}
		/** Aot.make's I: name, lines, children, each the same */
		String[] recipe(){
			ArrayList<String> out = new ArrayList<String>();
			out.add("I");
			write(out);
			return out.toArray(new String[0]);
		}
		private void write(ArrayList<String> out){
			out.add(name);
			out.add(Integer.toString(lines.length));
			for(String l : lines) out.add(l);
			out.add(Integer.toString(children.size()));
			for(InlineSite c : children) c.write(out);
		}
		static InlineSite read(String[] recipe, int[] at){
			String name = recipe[at[0]++];
			String[] lines = new String[Integer.parseInt(recipe[at[0]++])];
			for(int k=0; k<lines.length; k++) lines[k] = recipe[at[0]++];
			InlineSite site = new InlineSite(name, lines);
			int n = Integer.parseInt(recipe[at[0]++]);
			for(int k=0; k<n; k++) site.children.add(read(recipe, at));
			return site;
		}
	}

	/** What is computed before the rest of an expression */
	private abstract static class Step {}
	/** An inlined function's call (Sim.inlined): its arguments into its parameters, the functions inlined into it, then its
	 *  branches in order, the value into the held number result or the Result in call temporary result */
	private static final class InlineStep extends Step {
		final InlineSite site;
		/** Of the expression itself (not inside another inlined function): it checks the site */
		final boolean top;
		final Node[] args, paramNodes;
		final int[] slots;
		final ArrayList<Step> inner;
		final Node[] conds, values;
		final boolean numbers;
		final int result;
		InlineStep(InlineSite site, boolean top, Node[] args, Node[] paramNodes, int[] slots, ArrayList<Step> inner, Node[] conds, Node[] values, boolean numbers, int result){
			this.site = site; this.top = top; this.args = args; this.paramNodes = paramNodes; this.slots = slots; this.inner = inner;
			this.conds = conds; this.values = values; this.numbers = numbers; this.result = result;
		}
		int depth(){
			int d = 4;
			for(Node n : args) d = Math.max(d, n.depth()+2);
			for(Node n : conds) if(n!=null) d = Math.max(d, n.depth()+2);
			for(Node n : values) d = Math.max(d, n.depth()+3);
			for(Step s : inner) d = Math.max(d, ((InlineStep)s).depth());
			return d;
		}
		int registers(){
			int r = 1;
			for(Node n : args) r = Math.max(r, n.registers());
			for(Node n : conds) if(n!=null) r = Math.max(r, n.registers());
			for(Node n : values) r = Math.max(r, n.registers());
			return r;
		}
	}
	private static final class ValueStep extends Step {
		final Temp temp;
		ValueStep(Temp temp){ this.temp = temp; }
	}
	private static final class CallStep extends Step {
		final int slot, mask;
		final String name;
		final Node[] args;
		CallStep(int slot, String name, Node[] args, int mask){ this.slot = slot; this.name = name; this.args = args; this.mask = mask; }
	}

	/** An expression's tree and what has to happen before it */
	private static final class Expression {
		final Node node;
		final ArrayList<Step> steps;
		final boolean functions;
		/** Function names that are read as functions only while the handler has no variable of that name (see Sim.ofFunctions) */
		final ArrayList<String> notVariables;
		/** Variables read before a call that has to come first for the interpreter: the handler's own ones only (else the
		 *  interpreter does the statement), which no call changes (Sim.checkCallOrder) */
		java.util.TreeSet<Integer> ownVariables = new java.util.TreeSet<Integer>();
		/** The constants it reads as constants ({@link #constantBit}), and its variables named like one: as compiled only while
		 *  the handler has no variable of the first and has the second ({@link #constantsPlain}) */
		long constants;
		java.util.TreeSet<Integer> constantVariables = new java.util.TreeSet<Integer>();
		Expression(Node node, ArrayList<Step> steps, boolean functions, ArrayList<String> notVariables){
			this.node = node;
			this.steps = steps;
			this.functions = functions;
			this.notVariables = notVariables;
		}
		Expression(Node node, Sim sim){
			this(node, sim.steps, sim.functions, sim.notVariables);
			ownVariables = sim.ownVariables;
			constants = sim.constants;
			constantVariables = sim.constantVariables;
		}
		Expression with(Node other){
			Expression e = new Expression(other, steps, functions, notVariables);
			e.ownVariables = ownVariables;
			e.constants = constants;
			e.constantVariables = constantVariables;
			return e;
		}
		int depth(){
			int d = node.depth();
			for(Step s : steps){
				if(s instanceof ValueStep v) d = Math.max(d, v.temp.inner.depth());
				else if(s instanceof InlineStep i) d = Math.max(d, i.depth());
				else d = Math.max(d, arrayDepth(((CallStep)s).args)+3);
			}
			return d;
		}
	}

	// ------------------------------------------------------------------ the passes of Evalution2, at compile time

	private static final java.util.Set<String> SPECIAL_WORDS = java.util.Set.of(
		"the", "of", "in", "to", "from", "by", "into", "before", "after", "at", "with", "for", "then", "else",
		"not", "and", "or", "is", "there", "contains", "within", "div", "mod",
		"char", "character", "chars", "characters", "word", "words", "item", "items", "line", "lines",
		"first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth", "last", "mid", "middle", "any",
		"next", "prev", "previous", "this", "number", "id", "me", "target", "selection", "msg", "message", "menu", "menuitem",
		"stack", "window", "url", "file", "data", "shaderparam", "box", "titlebar", "menubar", "hypercard", "round", "hzglobalme0",
		"foundline", "foundchunk", "foundtext", "foundfield", "selectedline", "selectedlines", "selectedchunk", "selectedfield", "selectedtext", "clipboard");

	private static boolean plainVariable(String word){
		if(word.isEmpty()) return false;
		char c = word.charAt(0);
		if(!Character.isLetter(c) && c!='_') return false;
		return !SPECIAL_WORDS.contains(word) && !TTalk.isCardWord(word) && !TTalk.isBackgroundWord(word) && !TTalk.isPartWord(word) && !TTalk.isBareGlobalProperty(word);
	}

	private static String constantValue(String word) throws Reject {
		switch(word){
		case "down": return "down";
		case "empty": return "";
		case "false": return "false";
		case "formfeed": return "\f";
		case "carriagereturn": return "\r";
		case "linefeed": return "\r";
		case "pi": return "3.14159265358979323846";
		case "quote": return "\"";
		case "return": case "cr": return "\n";
		case "colon": return ":";
		case "space": return " ";
		case "tab": return "\t";
		case "comma": return ",";
		case "true": return "true";
		case "up": return "up";
		case "zero": return "0";
		case "one": return "1";
		case "two": return "2";
		case "three": return "3";
		case "four": return "4";
		case "five": return "5";
		case "six": return "6";
		case "seven": return "7";
		case "eight": return "8";
		case "nine": return "9";
		case "ten": return "10";
		default: throw new Reject("constant "+word);
		}
	}

	/** One expression's words; the same scans as the passes, with a tree in place of the value of each word still in play. */
	private static final class Sim {
		final ScriptCode sc;
		final ArrayList<String> words;
		final TTalk.wordType[] types;
		final Node[] nodes;
		/** There are calls: everything goes in the order of the passes, and what comes before a call is computed before it */
		final boolean ordered;
		final ArrayList<Step> steps = new ArrayList<Step>();
		boolean functions;
		final ArrayList<String> notVariables = new ArrayList<String>();
		/** Expression.ownVariables */
		final java.util.TreeSet<Integer> ownVariables = new java.util.TreeSet<Integer>();
		/** Expression.constants, constantVariables */
		long constants;
		final java.util.TreeSet<Integer> constantVariables = new java.util.TreeSet<Integer>();
		private int values, calls, held;
		/** The values that have gone into calls made */
		private final java.util.HashSet<Temp> consumed = new java.util.HashSet<Temp>();
		/** Where the messages of calls start (the handler's object; an inlined function's own): functions whose body is only
		 *  return statements are compiled in place (Inline); null: none is */
		final OObject object;
		/** An inlined function's body: its parameters (what the arguments became), the expression it is in (its temporaries),
		 *  the names of the functions it is inside (no recursion) */
		final java.util.Map<String,Node> params;
		final Sim top;
		final java.util.Set<String> inside;
		/** Inlined calls of this expression: the sites checked before it runs */
		final ArrayList<InlineSite> sites = new ArrayList<InlineSite>();

		Sim(ScriptCode sc, ArrayList<String> words, TTalk.wordType[] types){ this(sc, words, types, null, null, null, null); }
		Sim(ScriptCode sc, ArrayList<String> words, TTalk.wordType[] types, OObject object){ this(sc, words, types, object, null, null, null); }

		private Sim(ScriptCode sc, ArrayList<String> words, TTalk.wordType[] types, OObject object, java.util.Map<String,Node> params, Sim top, java.util.Set<String> inside){
			this.sc = sc;
			this.words = new ArrayList<String>(words);
			this.types = types.clone();
			this.object = object;
			this.params = params;
			this.top = top==null ? this : top;
			this.inside = inside==null ? java.util.Set.of() : inside;
			nodes = new Node[types.length];
			boolean any = false;
			for(int i=1; i<types.length; i++)
				if(types[i]==TTalk.wordType.LFUNC && !direct(words.get(i-1)) && inline(words.get(i-1))==null) any = true;
			ordered = any;
		}

		/** The function of that name compiled in place, or null (see Inline): its lines read with these words as parameters
		 *  first, so that a call the expression makes stays a call when its function cannot be compiled in place after all */
		private Inline inline(String name){
			if(!INLINE || object==null || inside.size()>=INLINE_DEPTH || inside.contains(name)) return null;
			Inline fn = Inline.of(object, name);
			if(fn==null) return null;
			java.util.HashSet<String> chain = new java.util.HashSet<String>(inside);
			chain.add(fn.name);
			String key = String.join(",", new TreeSet<String>(chain));
			Boolean ok;
			synchronized(fn){ ok = fn.trials.get(key); }
			if(ok==null){
				java.util.HashMap<String,Node> map = new java.util.HashMap<String,Node>();
				Node[] paramNodes = new Node[fn.params.length];
				for(int k=0; k<paramNodes.length; k++) map.put(fn.params[k], paramNodes[k] = new Temp(Gen.VALUE_TEMP, new Lit("", false)));
				try{
					branches(fn, map, paramNodes, chain, new Sim(sc, new ArrayList<String>(), new TTalk.wordType[0]), new ArrayList<Step>(), new InlineSite(fn.name, fn.lines),
						new Node[fn.branches.size()], new Node[fn.branches.size()]);
					ok = true;
				}catch(Reject e){
					ok = false;
					if(TRACE) System.err.println("[talk jit] "+name+" stays a call: "+e.getMessage());
				}
				synchronized(fn){ fn.trials.put(key, ok); }
			}
			return ok ? fn : null;
		}

		/** The conditions and values of an inlined function's lines; true: every value is a computed number */
		private boolean branches(Inline fn, java.util.Map<String,Node> map, Node[] paramNodes, java.util.Set<String> chain, Sim top, ArrayList<Step> inner,
				InlineSite site, Node[] conds, Node[] values) throws Reject {
			boolean allNumbers = !fn.fallsThrough;
			for(int b=0; b<conds.length; b++){
				Inline.Branch branch = fn.branches.get(b);
				if(branch.cond()!=null){
					Sim cs = new Sim(sc, branch.cond().words, branch.cond().typeArray(), fn.owner, map, top, chain);
					if(cs.ordered) throw new Reject("a call in an inlined function");
					conds[b] = cs.eval(0, branch.cond().size()-1);
					inner.addAll(cs.steps);
					site.children.addAll(cs.sites);
					functions |= cs.functions;
				}
				if(branch.value().size()<2) values[b] = new Lit("", false); //return alone: empty
				else{
					Sim vs = new Sim(sc, branch.value().words, branch.value().typeArray(), fn.owner, map, top, chain);
					if(vs.ordered) throw new Reject("a call in an inlined function");
					values[b] = vs.eval(1, branch.value().size()-1);
					inner.addAll(vs.steps);
					site.children.addAll(vs.sites);
					functions |= vs.functions;
				}
				Node v = values[b];
				boolean param = false;
				for(Node pn : paramNodes) if(v==pn) param = true;
				//return (p): its own text, as a variable's in parentheses; left to the interpreter
				if(!param && strip(v)!=v) for(Node pn : paramNodes) if(strip(v)==pn) throw new Reject("a parameter in parentheses");
				//(a parameter's value is raw only when the numberFormat changes its text: a Result, Inlined)
				if(param || !v.numeric()) allNumbers = false;
			}
			return allNumbers;
		}

		Expression expression(int start, int end) throws Reject {
			return new Expression(eval(start, end), this);
		}

		/** A command's argument when there are calls: its value is computed before the next argument's calls are made, and
		 *  it is given as it is (TalkJit.stmtGiven), so a call after it changes nothing the interpreter would read again */
		Temp argument(Node n) throws Reject {
			Temp t;
			if(n instanceof Temp own && !steps.isEmpty() && steps.get(steps.size()-1) instanceof ValueStep last && last.temp==own) t = own;
			else{
				if(top.values==Gen.VALUE_TEMPS) throw new Reject("too many values");
				t = new Temp(Gen.VALUE_TEMP+top.values++, n);
				steps.add(new ValueStep(t));
			}
			consumed.add(t);
			return t;
		}

		private Node hoist(Node n) throws Reject {
			if(!ordered || strip(n) instanceof Lit) return n;
			if(top.values==Gen.VALUE_TEMPS) throw new Reject("too many values");
			Temp t = new Temp(Gen.VALUE_TEMP+top.values++, n);
			steps.add(new ValueStep(t));
			return t;
		}

		/** The number of the variable a word reads; the interpreter must read it as one now (Expression.constantVariables) */
		private int variable(String w){
			int v = sc.variable(w);
			if(constantBit(sc.names.get(v))!=0) constantVariables.add(v);
			return v;
		}

		private String word(int i){ return words.get(i); }
		private boolean is(int i, String w){ return word(i).equalsIgnoreCase(w); }
		private boolean value(int i){ return types[i]==TTalk.wordType.STRING; }
		private void nop(int from, int to){ for(int k=from; k<=to; k++){ types[k] = TTalk.wordType.NOP; nodes[k] = null; } }

		/** The tree of the value word i */
		private Node node(int i) throws Reject {
			if(!value(i)) throw new Reject("no value: "+word(i));
			Node n = nodes[i];
			if(n!=null) return n;
			String s = word(i);
			if(TTalk.literalNumber(s, false)) throw new Reject("literal "+s);
			return new Lit(s, false);
		}

		/** Evalution2 */
		Node eval(int start, int end) throws Reject {
			while(end>=start && types[end]==TTalk.wordType.NOP) end--;
			if(end<start) throw new Reject("nothing to evaluate");
			if(start==end && value(start)){
				Node n = nodes[start];
				if(n!=null) return n;
				String s = word(start);
				if(TTalk.literalNumber(s, false)) throw new Reject("literal "+s);
				return new Lit(s, TTalk.isQuotedNumberLiteral(s));
			}
			int[] ordered = TTalk.orderedOperands(words, types, start, end);
			if(ordered!=null) operands(ordered, start, end);
			collections(start, end);
			check(start, end);
			brackets(start, end);
			among(start, end);
			constantsAndVariables(start, end);
			properties(start, end);
			chunks(start, end);
			ofFunctions(start, end);
			for(int i=start; i<=end; i++){
				if(types[i]==TTalk.wordType.NOP || value(i) || types[i]==TTalk.wordType.OPERATOR || types[i]==TTalk.wordType.OPERATOR_SUB) continue;
				throw new Reject("word left: "+word(i));
			}
			unary(start, end);
			arithmetic(start, end);
			comparisons(start, end);
			logic(start, end);
			for(int i=start+1; i<=end; i++) if(types[i]!=TTalk.wordType.NOP) throw new Reject("left over: "+word(i));
			return node(start);
		}

		/**
		 * TTalk.evalOrderedOperands: the operands before a later operand's call, one after the other, each as words in parentheses
		 * are (brackets), so what they read is read before the calls after them. A variable alone is read as constantsAndVariables
		 * reads it in the whole expression; with calls its value goes on the statement's list of calls (Read), as an element's.
		 */
		private void operands(int[] ranges, int start, int end) throws Reject {
			for(int k=0; k<ranges.length; k+=2){
				int from = ranges[k], to = ranges[k+1];
				if(from==to && (types[from]==TTalk.wordType.X || types[from]==TTalk.wordType.VARIABLE) && plainVariable(word(from))){
					String w = word(from);
					if(params!=null){
						Node param = params.get(w.toLowerCase(Locale.ROOT));
						if(param==null) throw new Reject("not a parameter: "+w);
						nodes[from] = param;
					}
					else{
						Var v = new Var(variable(w), TTalk.nextToArithmetic(words, types, from, start, end) ? ARITH : TEXT);
						nodes[from] = ordered ? hoist(new Read(v)) : v;
					}
					types[from] = TTalk.wordType.STRING;
					continue;
				}
				Node value = new Paren(eval(from, to));
				types[from] = TTalk.wordType.STRING;
				nodes[from] = hoist(value);
				words.set(from, "(");
				nop(from+1, to);
			}
		}

		/** reduceCollections: v[k] and v[k1][k2] of a variable (the first pass of Evalution2); literals stay with the interpreter */
		private void collections(int start, int end) throws Reject {
			for(int i=start; i<=end; i++){
				TTalk.wordType t = types[i];
				if(t==TTalk.wordType.RCOLLECTION || t==TTalk.wordType.LDICTIONARY || t==TTalk.wordType.RDICTIONARY || t==TTalk.wordType.COLON) throw new Reject("collection");
				if(t!=TTalk.wordType.LCOLLECTION) continue;
				if(params!=null) throw new Reject("an index in an inlined function"); //(its variables are no caller's)
				int v = i-1;
				if(v<start || types[v]!=TTalk.wordType.X && types[v]!=TTalk.wordType.VARIABLE || !plainVariable(word(v)) ||
						TTalk.OBJECT_WORDS.contains(word(v))) throw new Reject("collection literal");
				if(v>start && types[v-1]!=TTalk.wordType.STRING && (is(v-1, "the") || is(v-1, "of")) && !keysOrAmongOf(v-1, start)) throw new Reject("the v[]");
				ArrayList<Node> keys = new ArrayList<Node>();
				int open = i, last;
				while(true){
					int close = collectionClose(open, end);
					if(close==open+1) throw new Reject("empty index");
					keys.add(textOperand(eval(open+1, close-1)));
					last = close;
					if(close+1<=end && types[close+1]==TTalk.wordType.LCOLLECTION){ open = close+1; continue; }
					break;
				}
				if(keys.size()>2) throw new Reject("index of an index of an index");
				Index index = new Index(variable(word(v)), keys.get(0), keys.size()>1 ? keys.get(1) : null);
				//read in this pass, before the calls (reduceCollections), and given again if the interpreter finishes the statement
				index.recorded = ordered;
				nodes[v] = hoist(index);
				types[v] = TTalk.wordType.STRING;
				nop(i, last);
				i = last;
			}
			//the number of elements of|in v (or v[k]): reduceCollections' count of a collection (RT.elementCount; anything else, as
			//a value with no elements, the interpreter's). (Of items: the chunk count of the other passes, as it was.)
			for(int i=start; i+3<=end; i++){
				if(value(i) || types[i]==TTalk.wordType.NOP || !is(i, "number")) continue;
				if(value(i+1) || !is(i+1, "of") || value(i+2) || !is(i+2, "elements") || value(i+3) || !(is(i+3, "of") || is(i+3, "in"))) continue;
				int base = i+4;
				if(base>end) continue;
				int after = base+1;
				while(after<=end && types[after]==TTalk.wordType.NOP) after++;
				if(after<=end && !(types[after]==TTalk.wordType.OPERATOR || types[after]==TTalk.wordType.RBRACKET || types[after]==TTalk.wordType.RFUNC ||
						types[after]==TTalk.wordType.COMMA || types[after]==TTalk.wordType.COMMA_FUNC)) continue;
				Node count;
				if(value(base)) count = new Call("elementCount", false, null, node(base));
				else{
					if(types[base]!=TTalk.wordType.X && types[base]!=TTalk.wordType.VARIABLE || !plainVariable(word(base))) throw new Reject("the number of elements of "+word(base));
					if(params!=null) throw new Reject("elements in an inlined function");
					if(ordered) throw new Reject("elements with calls");
					count = new ElementCount(variable(word(base)));
				}
				int first = i>start && !value(i-1) && is(i-1, "the") ? i-1 : i;
				nodes[first] = count;
				types[first] = TTalk.wordType.STRING;
				nop(first+1, after-1);
			}
			//the keys of v / of v[k]: reduceCollections' keys, one per line, of a value that is empty or a collection (RT.keysOf;
			//any other value, the interpreter's)
			for(int i=end-2; i>=start; i--){
				if(value(i) || types[i]==TTalk.wordType.NOP || !is(i, "keys")) continue;
				int of = i+1, base = i+2;
				if(value(of) || !is(of, "of")) continue;
				Node v;
				if(value(base)) v = node(base);
				else if(base==end || types[base+1]==TTalk.wordType.NOP || types[base+1]==TTalk.wordType.OPERATOR || types[base+1]==TTalk.wordType.RBRACKET ||
						types[base+1]==TTalk.wordType.COMMA || types[base+1]==TTalk.wordType.COMMA_FUNC){
					if(types[base]!=TTalk.wordType.X && types[base]!=TTalk.wordType.VARIABLE || !plainVariable(word(base))) throw new Reject("the keys of "+word(base));
					if(params!=null) throw new Reject("keys in an inlined function");
					if(ordered) throw new Reject("keys with calls");
					v = new Var(variable(word(base)), ARITH);
				}
				else continue;
				int first = i>start && !value(i-1) && is(i-1, "the") ? i-1 : i;
				nodes[first] = new Call("keysOf", false, null, v);
				types[first] = TTalk.wordType.STRING;
				nop(first+1, base);
				i = first;
			}
		}

		/** "of" of the keys of v[k] or is among the lines of v[k]: the element is read as anywhere (reduceCollections), what it
		 *  is a collection of is RT.keysOf's or RT.among's (a dictionary there: the interpreter's natural-language access) */
		private boolean keysOrAmongOf(int of, int start){
			if(!is(of, "of") || of-1<start || value(of-1)) return false;
			if(is(of-1, "keys")) return true;
			return amongChunk(of-1, start);
		}

		/** The chunk word of x is [not] among [the] lines … (TTalk.evalAmong's kinds) */
		private boolean amongChunk(int k, int start){
			if(value(k) || !AMONG_KINDS.contains(word(k).toLowerCase(Locale.ROOT))) return false;
			int a = k-1;
			if(a>=start && !value(a) && is(a, "the")) a--;
			return a>=start && !value(a) && is(a, "among");
		}
		private static final java.util.Set<String> AMONG_KINDS = java.util.Set.of("items", "lines", "words", "chars", "characters", "chs",
			"item", "line", "word", "char", "character");

		/** Words before the left side of among that make it longer than the word (TTalk.evalAmong's object phrases) */
		private static final java.util.Set<String> AMONG_OBJECT_WORDS = java.util.Set.of("of", "the", "panel", "group", "grp", "button", "btn",
			"field", "fld", "card", "cd", "bg", "bkgnd", "background", "shape", "graphic", "image", "img", "part", "model3d", "camera3d",
			"light3d", "emitter3d", "node3d", "scene3d");

		/** TTalk.evalAmong: x is [not] among the items|lines|words|chars of text, x one word or value (no chunk, property or object
		 *  phrase), with no calls in the expression; the left and the text each as Evalution gives them (TTalk.amongText) */
		private void among(int start, int end) throws Reject {
			for(int i=start+1; i<=end; i++){
				if(value(i) || types[i]==TTalk.wordType.NOP || !is(i, "is")) continue;
				int k = i+1;
				boolean negated = false;
				if(k<=end && !value(k) && is(k, "not")){ negated = true; k++; }
				if(k>end || value(k) || !is(k, "among")) continue;
				if(ordered) throw new Reject("among with calls");
				k++;
				if(k<=end && !value(k) && is(k, "the")) k++;
				if(k+1>end || value(k)) throw new Reject("among");
				String kind = word(k).toLowerCase(Locale.ROOT);
				switch(kind){
				case "items": kind = "item"; break;
				case "lines": kind = "line"; break;
				case "words": kind = "word"; break;
				case "chars": case "characters": case "chs": kind = "char"; break;
				case "item": case "line": case "word": case "char": case "character": break;
				default: throw new Reject("among "+kind);
				}
				if(value(k+1) || !is(k+1, "of")) throw new Reject("among without of");
				int from = k+2, to = from;
				while(to<=end && !(!value(to) && (is(to, "and") || is(to, "or")))) to++;
				to--;
				if(to<from) throw new Reject("among nothing");
				int j = i-1;
				for(; j>=start; j--) if(types[j]!=TTalk.wordType.NOP && types[j]!=TTalk.wordType.OPERATOR) break;
				if(j<start) throw new Reject("among without a left side");
				if(j-1>=start && !value(j-1) && types[j-1]!=TTalk.wordType.NOP && AMONG_OBJECT_WORDS.contains(word(j-1).toLowerCase(Locale.ROOT)))
					throw new Reject("among after "+word(j-1));
				Node left = eval(j, j);
				Node text = eval(from, to);
				nodes[j] = new Call(negated ? "notAmong" : "among", false, kind, left, text);
				types[j] = TTalk.wordType.STRING;
				nop(j+1, to);
				i = to;
			}
			for(int i=start; i<=end; i++) if(!value(i) && types[i]!=TTalk.wordType.NOP && is(i, "among")) throw new Reject("among left over");
		}

		private int collectionClose(int open, int end) throws Reject {
			int depth = 0;
			for(int k=open; k<=end; k++){
				if(types[k]==TTalk.wordType.LCOLLECTION) depth++;
				else if(types[k]==TTalk.wordType.RCOLLECTION && --depth==0) return k;
			}
			throw new Reject("no ]");
		}

		/** Only words whose passes are here */
		private void check(int start, int end) throws Reject {
			for(int i=start; i<=end; i++){
				String w = word(i);
				switch(types[i]){
				case NOP: case STRING: case CONST: case LBRACKET: case RBRACKET:
					break;
				case OPERATOR: case OPERATOR_SUB: case CHUNK: case OF_CHUNK:
					break;
				case X: case VARIABLE:
					//"of"/"to"/"in" of a chunk
					if(!plainVariable(w) && !w.equals("of") && !w.equals("to") && !w.equals("in") && !w.equals("the") && !w.equals("number") &&
							!w.equals("chars") && !w.equals("characters") && !w.equals("items") && !w.equals("words") && !w.equals("lines"))
						throw new Reject("word "+w);
					break;
				case FUNC: case USER_FUNC: case XFCN:
					if(i>start && types[i-1]==TTalk.wordType.THE_FUNC && (CLOCK_FUNCTIONS.contains(w) || HOST_FUNCTIONS.contains(w))) break;
					if(i==end || types[i+1]!=TTalk.wordType.LFUNC && !(PURE_FUNCTIONS.contains(w) && word(i+1).equals("of"))) throw new Reject("function "+w);
					break;
				case THE_FUNC: case OF_FUNC: case OF_PROP: case LFUNC: case RFUNC: case COMMA_FUNC: case COMMA:
					break;
				case PROPERTY:
					if(!w.equals("the") && !w.equals("number") && !w.equals("itemdelimiter") && !amongChunk(i, start)) throw new Reject("property "+w);
					break;
				default:
					throw new Reject("word type "+types[i]+" "+w);
				}
			}
		}

		private void brackets(int start, int end) throws Reject {
			for(int i=start; i<=end; i++){
				if(types[i]==TTalk.wordType.LFUNC && i==start){
					int close = close(i, end);
					types[i] = TTalk.wordType.LBRACKET;
					types[close] = TTalk.wordType.RBRACKET;
				}
				if(types[i]==TTalk.wordType.LBRACKET){
					int j = close(i, end);
					Node value = new Paren(eval(i+1, j-1));
					types[i] = TTalk.wordType.STRING;
					nodes[i] = hoist(value);
					words.set(i, "(");
					nop(i+1, j);
					i = j;
				}
				else if(types[i]==TTalk.wordType.LFUNC) i = call(i, start, end);
				else if(types[i]==TTalk.wordType.RBRACKET || types[i]==TTalk.wordType.RFUNC || types[i]==TTalk.wordType.COMMA || types[i]==TTalk.wordType.COMMA_FUNC)
					throw new Reject(word(i));
			}
		}

		/** The ) of the ( at i */
		private int close(int i, int end) throws Reject {
			int depth = 0;
			for(int j=i+1; j<=end; j++){
				if(types[j]==TTalk.wordType.LBRACKET || types[j]==TTalk.wordType.LFUNC) depth++;
				else if(types[j]==TTalk.wordType.RBRACKET || types[j]==TTalk.wordType.RFUNC){
					if(depth==0) return j;
					depth--;
				}
			}
			throw new Reject("no )");
		}

		/** name ( … ) with the ( at i: gives its last word */
		private int call(int i, int start, int end) throws Reject {
			String name = word(i-1);
			TTalk.wordType type = types[i-1];
			if(type!=TTalk.wordType.FUNC && type!=TTalk.wordType.USER_FUNC && type!=TTalk.wordType.XFCN) throw new Reject("call of "+name);
			if(name.equals("number") || name.equals("selectedbutton") || name.equals("matchtext") || name.equals("matchchunk") || name.equals("binarydecode") || name.equals("of")) throw new Reject("call of "+name);
			if(i-2>=start && (is(i-2, "the") || is(i-2, "of"))) throw new Reject("the "+name);
			int j = close(i, end);
			ArrayList<Node> args = new ArrayList<Node>();
			int mask = 0, mark = steps.size();
			if(j>i+1){
				int nest = 0, n = i+1;
				for(int m=i+1; m<=j; m++){
					if(types[m]==TTalk.wordType.LBRACKET || types[m]==TTalk.wordType.LFUNC) nest++;
					else if(m<j && (types[m]==TTalk.wordType.RBRACKET || types[m]==TTalk.wordType.RFUNC)) nest--;
					if(nest==0 && (types[m]==TTalk.wordType.COMMA_FUNC || types[m]==TTalk.wordType.COMMA) || m==j){
						if(n>m-1) throw new Reject("empty argument");
						Node value = eval(n, m-1);
						if(strip(value) instanceof CallValue v) v.use = "argument";
						else if(value.numeric()){
							if(args.size()>=31) throw new Reject("many arguments");
							mask |= 1<<args.size();
						}
						//a handler's call (CallStep, always with its arguments hoisted): a computed number in a variable goes as it is
						boolean lone = ordered && !direct(name) && value instanceof Var v && v.use==LONE && args.size()<31;
						if(lone) ((Var)value).use = LONE_ARG;
						Node arg = hoist(value);
						if(lone) ((Temp)arg).rawBit = 1<<args.size();
						args.add(arg);
						n = m+1;
					}
				}
			}
			Node[] arguments = args.toArray(new Node[0]);
			if(direct(name) && arguments.length>0){
				functions = true;
				//below a declaration of that name the interpreter has no such function (an inlined function's variables are its
				//parameters, none of which is named like a function: Inline.of)
				if(params==null && !sc.neverDeclared(name)) notVariables.add(name);
				nodes[i-1] = hoist(new Function(name, arguments, mask));
			}
			else{
				Inline fn = ordered ? null : inline(name);
				if(fn!=null){
					nodes[i-1] = inlined(fn, arguments);
					types[i-1] = TTalk.wordType.STRING;
					nop(i, j);
					return j;
				}
				if(!ordered) throw new Reject("call of "+name);
				if(params!=null) throw new Reject("a call in an inlined function");
				if(top.calls==Gen.CALL_TEMPS) throw new Reject("too many calls");
				checkCallOrder(name, mark, arguments);
				int slot = Gen.CALL_TEMP+top.calls++;
				steps.add(new CallStep(slot, name, arguments, mask));
				nodes[i-1] = new CallValue(slot);
			}
			types[i-1] = TTalk.wordType.STRING;
			nop(i, j);
			return j;
		}

		/**
		 * fn(arguments) compiled in place: the arguments go into its parameters as setParameters would put them (a computed number
		 * with its kind into held numbers, any other value as its text), its lines are read with those, and the value is what
		 * its return gives the call: a number held (every return a computed number), or a Result as the call's (InlineStep).
		 */
		private Node inlined(Inline fn, Node[] arguments) throws Reject {
			java.util.HashMap<String,Node> map = new java.util.HashMap<String,Node>();
			Node[] paramNodes = new Node[fn.params.length];
			int[] slots = new int[fn.params.length];
			for(int k=0; k<fn.params.length; k++){
				Node arg = k<arguments.length ? arguments[k] : null;
				if(arg!=null && arg.numeric()){
					if(top.held==Gen.HELD) throw new Reject("too many held numbers");
					slots[k] = top.held++;
					paramNodes[k] = new Held(slots[k]);
				}
				else{
					if(top.values==Gen.VALUE_TEMPS) throw new Reject("too many values");
					slots[k] = Gen.VALUE_TEMP+top.values++;
					paramNodes[k] = new Temp(slots[k], arg==null ? new Lit("", false) : arg);
				}
				map.put(fn.params[k], paramNodes[k]);
			}
			java.util.HashSet<String> chain = new java.util.HashSet<String>(inside);
			chain.add(fn.name);
			InlineSite site = new InlineSite(fn.name, fn.lines);
			ArrayList<Step> inner = new ArrayList<Step>();
			Node[] conds = new Node[fn.branches.size()], values = new Node[fn.branches.size()];
			boolean allNumbers = branches(fn, map, paramNodes, chain, top, inner, site, conds, values);
			sites.add(site);
			int result;
			Node value;
			if(allNumbers){
				if(top.held==Gen.HELD) throw new Reject("too many held numbers");
				result = top.held++;
				value = new Held(result);
			}
			else{
				if(top.calls==Gen.CALL_TEMPS) throw new Reject("too many calls");
				result = Gen.CALL_TEMP+top.calls++;
				value = new CallValue(result);
			}
			steps.add(new InlineStep(site, params==null, arguments, paramNodes, slots, inner, conds, values, allNumbers, result));
			return value;
		}

		/**
		 * If the interpreter has to finish the expression it evaluates it again, but for the calls already made (TTalk.funcReplay),
		 * whose arguments it skips. So what the call about to be made could change must not have been read in the expression
		 * outside the arguments: (a) + f() is left to the interpreter altogether. And a call's own arguments must not start with
		 * a call of the same name: the interpreter takes the first call on the list for the one it has reached.
		 */
		private void checkCallOrder(String name, int mark, Node[] arguments) throws Reject {
			boolean called = false;
			for(int k=0; k<steps.size(); k++){
				Step step = steps.get(k);
				if(step instanceof CallStep call){
					if(k>=mark){
						called = true;
						if(call.name.equals(name)) throw new Reject("nested call of "+name);
					}
				}
				else{
					Temp temp = ((ValueStep)step).temp;
					//an element read is given again as it was read (recordIndex), so a call after it cannot change it for the interpreter
					boolean reads = !(strip(temp) instanceof CallValue) && !(strip(temp) instanceof Index) && !(strip(temp) instanceof Read);
					if(reads && (k<mark ? !arguments(temp) : called)){
						//variables of the handler's own (checked as the statement starts) are the same before the call and after it,
						//and so is arithmetic on them: f(v, g(…)), f(g(…), x - 1) - but not with lines of local, whose script
						//variables a call of the same script changes
						java.util.TreeSet<Integer> read = new java.util.TreeSet<Integer>();
						if(params==null && !sc.anyLocalLine() && ownReads(temp.inner, read)){ ownVariables.addAll(read); continue; }
						throw new Reject("a value read before a call");
					}
				}
			}
			for(Node n : arguments) if(n instanceof Temp t) consumed.add(t);
		}

		private boolean arguments(Temp temp){ return consumed.contains(temp); }

		/** Whether the value reads nothing but variables (into {@code read}), and computes on them with nothing but arithmetic
		 *  (a computed number's text is the same whenever it is made); values made in steps of their own are checked there */
		private static boolean ownReads(Node n, java.util.TreeSet<Integer> read){
			if(n instanceof Var v){ read.add(v.index); return true; }
			if(n instanceof Lit || n instanceof Temp || n instanceof CallValue) return true;
			if(n instanceof Paren p) return ownReads(p.inner, read);
			if(n instanceof Arith a){
				for(Node x : a.args) if(!ownReads(x, read)) return false;
				return true;
			}
			return false;
		}

		private void properties(int start, int end) throws Reject {
			for(int i=end-1; i>=start; i--){
				if(types[i]==TTalk.wordType.PROPERTY && word(i)=="the" && word(i+1)=="itemdelimiter" && (i+2>end || !is(i+2, "of")) && (i+3>end || !is(i+3, "of"))){
					nodes[i] = new Property(word(i+1));
					types[i] = TTalk.wordType.STRING;
					nop(i+1, i+1);
				}
			}
			for(int i=start; i<=end; i++){
				if(types[i]!=TTalk.wordType.THE_FUNC) continue;
				if(i<end && HOST_FUNCTIONS.contains(word(i+1))){
					nodes[i] = new HostText(word(i+1));
					types[i] = TTalk.wordType.STRING;
					nop(i+1, i+1);
					continue;
				}
				if(i>end-1 || !CLOCK_FUNCTIONS.contains(word(i+1))) throw new Reject("the "+(i<end ? word(i+1) : ""));
				nodes[i] = new Clock(word(i+1));
				types[i] = TTalk.wordType.STRING;
				nop(i+1, i+1);
			}
		}

		private void ofFunctions(int start, int end) throws Reject {
			for(int i=end; i>=start; i--){
				if(types[i]!=TTalk.wordType.FUNC) continue;
				if(params!=null) throw new Reject("function of in an inlined function");
				if(i+2>end || !is(i+1, "of") || !value(i+2) || !PURE_FUNCTIONS.contains(word(i))) throw new Reject("function "+word(i));
				Node arg = node(i+2);
				int mask = 0;
				if(strip(arg) instanceof CallValue v) v.use = "argument";
				else if(strip(arg) instanceof Var v){ if(v.use==ARITH) throw new Reject("variable next to arithmetic as an argument"); }
				else if(arg.numeric()) mask = 1;
				functions = true;
				Node value = new Function(word(i), new Node[]{arg}, mask);
				int at = i;
				if(i-1>=start && is(i-1, "the") && !value(i-1)) at = i-1;
				//without "the" a declared variable of that name stands in the way (TTalk.lexicalScope). That is a question for the
				//running handler; and a fast statement reads nothing, so a word that could get there through one is left to the
				//interpreter altogether
				else{
					if(!sc.neverDeclared(word(i))) throw new Reject("function "+word(i)+" may be declared a variable");
					notVariables.add(word(i));
				}
				nodes[at] = hoist(value);
				types[at] = TTalk.wordType.STRING;
				nop(at+1, i+2);
				i = at;
			}
		}

		private void constantsAndVariables(int start, int end) throws Reject {
			for(int i=start; i<=end; i++){
				if(types[i]==TTalk.wordType.CONST){
					nodes[i] = new Lit(constantValue(word(i)), false);
					types[i] = TTalk.wordType.STRING;
					if(params==null) constants |= constantBit(word(i)); //(an inlined function has its parameters, nothing else)
				}
			}
			for(int i=start; i<=end; i++){
				if(types[i]!=TTalk.wordType.X && types[i]!=TTalk.wordType.VARIABLE) continue;
				String w = word(i);
				if(!plainVariable(w)) continue; //the word of a chunk
				if(params!=null){
					//an inlined function has its parameters, nothing else: any other word would be its name as text or a new local
					Node param = params.get(w.toLowerCase(Locale.ROOT));
					if(param==null) throw new Reject("not a parameter: "+w);
					nodes[i] = param;
					types[i] = TTalk.wordType.STRING;
					continue;
				}
				int use = start==end ? LONE : TTalk.nextToArithmetic(words, types, i, start, end) ? ARITH : TEXT;
				nodes[i] = new Var(variable(w), use);
				types[i] = TTalk.wordType.STRING;
			}
		}

		private boolean isChunkWord(int i){
			String s = word(i);
			return s=="char" || s=="character" || s=="item" || s=="word" || s=="line";
		}

		/** The container of a chunk from word {@code from} (evalChunks): what follows up to the first operator. */
		private int containerEnd(int from, int end){
			int k;
			for(k=from; k<=end; k++){
				TTalk.wordType t = types[k];
				if(t!=TTalk.wordType.NOP && t!=TTalk.wordType.STRING && t!=TTalk.wordType.X && t!=TTalk.wordType.VARIABLE) break;
			}
			return k;
		}

		private void chunks(int start, int end) throws Reject {
			for(int i=end; i>=start; i--){
				if(types[i]!=TTalk.wordType.CHUNK) continue;
				if(params!=null) throw new Reject("a chunk in an inlined function");
				if(TTalk.isRelativeChunkSpecifier(word(i)) && i<end && types[i+1]==TTalk.wordType.CHUNK) continue; //first of first word
				if(!isChunkWord(i)) throw new Reject("chunk "+word(i));
				if(i>start && TTalk.isRelativeChunkSpecifier(word(i-1))){
					relativeChunk(i, start, end);
					continue;
				}
				Node first = null, last = null;
				int j;
				for(j=i+2; j<end; j++){
					if(types[j]==TTalk.wordType.NOP) continue;
					if(types[j]==TTalk.wordType.CHUNK) throw new Reject("chunk in a chunk number");
					if(value(j) && nodes[j]==null && (is(j, "of") || is(j, "to"))) throw new Reject("literal of/to");
					if(!value(j) && is(j, "to")){
						first = eval(i+1, j-1);
						for(int k=j+1; k<end; k++){
							if(types[k]==TTalk.wordType.NOP) continue;
							if(types[k]==TTalk.wordType.CHUNK) throw new Reject("chunk in a chunk number");
							if(!value(k) && is(k, "of")){
								last = eval(j+1, k-1);
								j = k;
								break;
							}
						}
						if(last==null) throw new Reject("chunk to without of");
						break;
					}
					if(!value(j) && is(j, "of")){
						first = eval(i+1, j-1);
						break;
					}
				}
				if(first==null) throw new Reject("chunk without of");
				int k = containerEnd(j+2, end);
				int live = 0;
				for(int m=j+1; m<k; m++) if(types[m]!=TTalk.wordType.NOP) live++;
				if(live!=1 && !(live==2 && types[j+1]==TTalk.wordType.OPERATOR)) throw new Reject("chunk container");
				Node container = eval(j+1, k-1);
				//a computed number (a (…)) is text as the numberFormat writes it before the chunk: line 1 of (the number of
				//cards) under "0.00" is 6.00 (HC 2.4/J-2.3, probe A28: line of number; TTalk.evalChunks)
				if(parenthesized(container)) container = textOperand(container);
				nodes[i] = last==null ? new Call("chunk", false, word(i), first, container) : new Call("chunkRange", false, word(i), first, last, container);
				types[i] = TTalk.wordType.STRING;
				nop(i+1, k-1);
			}
			//the number of chars|items|words|lines of|in …
			for(int i=end; i>=start+2; i--){
				if(types[i]==TTalk.wordType.NOP || value(i)) continue;
				String s = word(i);
				if(s=="chars" || s=="characters" || s=="items" || s=="words" || s=="lines"){
					if(!(is(i-1, "of") && is(i-2, "number") && i+1<=end && (is(i+1, "of") || is(i+1, "in")))) throw new Reject("plural chunk");
					int k = containerEnd(i+2, end);
					if(k>end) k = end; else k--;
					int live = 0;
					for(int m=i+2; m<=k; m++) if(types[m]!=TTalk.wordType.NOP) live++;
					if(live!=1) throw new Reject("number of container");
					Node value = eval(i+2, k);
					int at = i-2;
					if(i-3>=start && is(i-3, "the")) at = i-3;
					nodes[at] = new Call("count", false, s, value);
					types[at] = TTalk.wordType.STRING;
					nop(at+1, k);
					i = at;
				}
			}
		}

		/** first word of x (evalRelativeChunkAt); i is the word */
		private void relativeChunk(int i, int start, int end) throws Reject {
			String which = word(i-1);
			if(which.equalsIgnoreCase("any")) throw new Reject("any");
			if(TTalk.isChunkNumberAt(words, types, i-1, start)) throw new Reject("chunk as a chunk number");
			int k = containerEnd(i+2, end);
			if(k>end) k = end; else k--;
			int live = 0;
			for(int m=i+2; m<=k; m++) if(types[m]!=TTalk.wordType.NOP) live++;
			if(live!=1 || !is(i+1, "of")) throw new Reject("relative chunk container");
			Node value = eval(i+2, k);
			int at = i-1;
			if(i-2>=start && is(i-2, "the")) at = i-2;
			nodes[at] = new Call("relative", false, word(i), new Lit(which, false), value);
			types[at] = TTalk.wordType.STRING;
			nop(at+1, k);
		}

		private void unary(int start, int end) throws Reject {
			for(int i=start; i<=end; i++){
				if(types[i]!=TTalk.wordType.OPERATOR) continue;
				String op = word(i);
				if(op=="-"){
					if(i==start || types[i-1]==TTalk.wordType.OPERATOR || types[i-1]==TTalk.wordType.OPERATOR_SUB){
						if(i>end-1) throw new Reject("- at the end");
						nodes[i] = new Arith("neg", arithOperand(node(i+1)));
						types[i] = TTalk.wordType.STRING;
						nop(i+1, i+1);
					}
				}
				else if(op=="not"){
					if(i==start || (types[i-1]!=TTalk.wordType.OPERATOR && types[i-1]!=TTalk.wordType.OPERATOR_SUB) ||
							is(i-1, "and") || is(i-1, "or") || is(i-1, "&")){
						if(i>end-1) throw new Reject("not at the end");
						nodes[i] = new Logic("not", node(i+1));
						types[i] = TTalk.wordType.STRING;
						nop(i+1, i+1);
					}
				}
				else if(op=="within" || op.equals("there")) throw new Reject(op);
			}
		}

		private int left(int i, int start) throws Reject {
			int j = i-1;
			for(; j>=start; j--) if(types[j]==TTalk.wordType.STRING || types[j]==TTalk.wordType.X) return j;
			throw new Reject("no left operand");
		}

		private void binary(int i, int j, int lastUsed, Node value){
			nodes[j] = value;
			types[j] = TTalk.wordType.STRING;
			nop(i, lastUsed);
		}

		private void arithmetic(int start, int end) throws Reject {
			for(int i=end; i>=start; i--){
				if(types[i]==TTalk.wordType.OPERATOR && word(i)=="^"){
					if(i>end-1) throw new Reject("^ at the end");
					int j = left(i, start);
					binary(i, j, i+1, new Arith("pow", arithOperand(node(j)), arithOperand(node(i+1))));
				}
			}
			for(int i=start; i<=end; i++){
				if(types[i]!=TTalk.wordType.OPERATOR) continue;
				String op = word(i);
				if(op=="*" || op=="/" || op=="div" || op=="mod"){
					if(i>end-1) throw new Reject(op+" at the end");
					int j = left(i, start);
					String helper = op=="*" ? "mul" : op=="/" ? "div" : op=="div" ? "idiv" : "mod";
					binary(i, j, i+1, new Arith(helper, arithOperand(node(j)), arithOperand(node(i+1))));
				}
			}
			for(int i=start; i<=end; i++){
				if(types[i]!=TTalk.wordType.OPERATOR) continue;
				String op = word(i);
				if(op=="+" || op=="-"){
					if(i>end-1) throw new Reject(op+" at the end");
					int j = left(i, start);
					binary(i, j, i+1, new Arith(op=="+" ? "add" : "sub", arithOperand(node(j)), arithOperand(node(i+1))));
				}
			}
			for(int i=start; i<=end; i++){
				if(types[i]==TTalk.wordType.OPERATOR && word(i)=="&"){
					if(i>end-1) throw new Reject("& at the end");
					int j = left(i, start);
					if(word(i+1)=="&"){
						if(i+2>end) throw new Reject("&& at the end");
						binary(i, j, i+2, new Call("cat2", false, null, textOperand(node(j)), textOperand(node(i+2))));
					}
					else{
						//a & b & c …: one string made at the end (catN) rather than one for each &
						Node left = node(j);
						Node right = textOperand(node(i+1));
						if(left instanceof Cat cat && cat.args.length<Cat.MAX) binary(i, j, i+1, cat.with(right));
						else binary(i, j, i+1, new Cat(textOperand(left), right));
					}
				}
			}
		}

		private boolean nextIs(int i, String w){ return !value(i) && is(i, w); }

		/** x is [not] a|an type (TTalk.isAType): the type names it knows for every value (no empty, which is an error); the
		 *  value as the comparison pass reads it, a variable's as it is held (a computed number unformatted) */
		private Node isA(int type, int j, boolean negated) throws Reject {
			if(value(type)) throw new Reject("is a value");
			String t = word(type).toLowerCase(Locale.ROOT);
			switch(t){
			case "number": case "integer": case "array": case "point": case "rect": case "rectangle": case "logical": case "bool": case "boolean": break;
			default: throw new Reject("is a "+t);
			}
			Node v = node(j);
			if(v instanceof Var var) var.use = ARITH;
			else if(v instanceof Read read) read.var.use = ARITH;
			else{
				Node in = v;
				while(in instanceof Paren q) in = q.inner;
				if(in instanceof Var || in instanceof Read) throw new Reject("is a of a variable in parentheses");
			}
			return new Call(negated ? "isNotA" : "isA", false, t, v);
		}

		private void comparisons(int start, int end) throws Reject {
			for(int i=start; i<=end; i++){
				if(types[i]!=TTalk.wordType.OPERATOR) continue;
				String op = word(i);
				if(op=="<" || op==">" || op=="≤" || op=="≥"){
					if(i>end-1) throw new Reject("comparison at the end");
					int at = i;
					boolean orEqual = op=="≤" || op=="≥";
					if(types[i+1]==TTalk.wordType.OPERATOR_SUB){
						if(i+1>end-1) throw new Reject("comparison at the end");
						if(op=="<" && word(i+1)==">") continue;
						if(word(i+1)!="=") throw new Reject("comparison "+word(i+1));
						orEqual = true;
						at = i+1;
					}
					int j = left(i, start);
					String helper = (op=="<" || op=="≤") ? (orEqual ? "le" : "lt") : (orEqual ? "ge" : "gt");
					binary(i, j, at+1, new Compare(helper, node(j), node(at+1)));
					i = at+1;
				}
				else if(op=="is"){
					if(i>end-1) continue;
					if(nextIs(i+1, "in")){
						if(i+1>end-1) throw new Reject("is in at the end");
						int j = left(i, start);
						binary(i, j, i+2, new Call("contains", false, null, textOperand(node(i+2)), textOperand(node(j))));
					}
					else if(nextIs(i+1, "a") || nextIs(i+1, "an")){
						if(i+2>end) throw new Reject("is a at the end");
						int j = left(i, start);
						binary(i, j, i+2, isA(i+2, j, false));
					}
					else if(nextIs(i+1, "no")){
						//is no integer = is not an integer (only before a type name: TTalk.isTypeNameForIsA)
						if(i+2>end || value(i+2) || !TTalk.isTypeNameForIsA(word(i+2))) throw new Reject("is no");
						int j = left(i, start);
						binary(i, j, i+2, isA(i+2, j, true));
					}
					else if(nextIs(i+1, "not")){
						if(i>end-2) continue;
						if(nextIs(i+2, "in")){
							if(i+2>end-1) throw new Reject("is not in at the end");
							int j = left(i, start);
							binary(i, j, i+3, new Call("notIn", false, null, textOperand(node(j)), textOperand(node(i+3))));
						}
						else if(nextIs(i+2, "a") || nextIs(i+2, "an")){
							if(i+3>end) throw new Reject("is not a at the end");
							int j = left(i, start);
							binary(i, j, i+3, isA(i+3, j, true));
						}
					}
				}
				else if(op=="contains"){
					if(i+1>end) throw new Reject("contains at the end");
					int j = left(i, start);
					binary(i, j, i+1, new Call("contains", false, null, textOperand(node(j)), textOperand(node(i+1))));
				}
			}
			for(int i=start; i<=end; i++){
				if(types[i]!=TTalk.wordType.OPERATOR) continue;
				String op = word(i);
				if(op=="≠"){
					if(i>end-1) throw new Reject("≠ at the end");
					int j = left(i, start);
					binary(i, j, i+1, new Compare("ne", node(j), node(i+1)));
				}
				else if(i+1<=end && !value(i+1) && (op.equals("is") && word(i+1).equals("not") || op.equals("<") && word(i+1).equals(">"))){
					if(i+2>end) throw new Reject("<> at the end");
					int j = left(i, start);
					binary(i, j, i+2, new Compare("ne", node(j), node(i+2)));
				}
				else if(op=="=" || op=="is"){
					if(i>end-1) throw new Reject("= at the end");
					int j = left(i, start);
					binary(i, j, i+1, new Compare("eq", node(j), node(i+1)));
				}
			}
		}

		private void logic(int start, int end) throws Reject {
			for(String op : new String[]{"and", "or"}){
				for(int i=start; i<=end; i++){
					if(types[i]==TTalk.wordType.OPERATOR && word(i)==op){
						if(i>end-1) throw new Reject(op+" at the end");
						int j = left(i, start);
						binary(i, j, i+1, new Logic(op, node(j), node(i+1)));
					}
				}
			}
		}
	}

	// ------------------------------------------------------------------ statements

	private static final String RT = "TalkJit", FRAME = "TalkJit$Frame", RESULT = "Result", STR = "java/lang/String";

	/** What a fast statement does with its value. */
	private enum Kind { PUT, GET, AFTER, BEFORE, CHUNK, INDEX, RETURN, COMMAND, GLOBAL }

	private static final class Plan {
		final Kind kind;
		final int variable, valueVariable;
		final Expression value;
		String mode;
		Node first, last;
		/** of a global statement */
		String[] names;
		/** A variable that has to be a local of the handler (no call can change it), or -1 */
		int local = -1;
		/** put … into v[k]: the value as a number, when it is one computed (no text on the way into an array of numbers) */
		Node number;
		/** put f(…) into v[k]: the call's value (an inlined function's number goes in as a number) */
		CallValue call;
		/** A command whose arguments make calls: each argument's value, computed in turn as the interpreter computes them
		 *  (CommandExecStatement: one argument after the other); those computed go to the interpreter if it has to finish */
		Temp[] argTemps;
		Plan(Kind kind, int variable, int valueVariable, Expression value){ this.kind = kind; this.variable = variable; this.valueVariable = valueVariable; this.value = value; }
	}

	/** The words of a line or an expression */
	static final class Words {
		final ArrayList<String> words;
		final ArrayList<TTalk.wordType> types;
		/** Ahead of time: the text these are the words of, and how it was read (Aot's W constants) */
		String text;
		boolean isCmd;
		/** Ahead of time: read with these words variables (Aot's V constants), or null: with none */
		TreeSet<String> variables;
		/** Ahead of time: read so only when they are, which the interpreter shows (TalkJit.readAs) */
		boolean dependent;
		/** Whether a word is a constant or a variable of that name depends on when the interpreter reads this line first (it keeps
		 *  the words then): a statement of these words is its own */
		boolean unsure;
		Words(ArrayList<String> words, ArrayList<TTalk.wordType> types){ this.words = words; this.types = types; }
		int size(){ return words.size(); }
		String get(int i){ return words.get(i); }
		TTalk.wordType[] typeArray(){ return types.toArray(new TTalk.wordType[0]); }
	}

	// ------------------------------------------------------------------ code generation

	static final class Gen {
		final ScriptCode sc;
		final OObject object;
		final ArrayList<String> script;
		final TreeSet<String> known;
		final JitClassFile cf;
		/** The generated class's name: TalkJitCode for a hidden class, one of its own ahead of time */
		final String className;
		final HashMap<Long,String> blockMethods = new HashMap<Long,String>();
		int methods, fastStatements, slowStatements;
		/** A repeat with or repeat n times line that goes on from Frame.loopFrom (TTalk.compiledCount), or -1 */
		int goesOnAt = -1;
		/**
		 * Ahead of time (TalkJitAot, Export for Web): nothing of the desktop's own run counts (the interpreter's words of the lines it
		 * has run, the variables a handler has made), the words of a text are taken only when they are the same whichever words
		 * are variables, every such text is noted ({@link #prints}), the constants are noted as how to make them again
		 * ({@link #recipes}) and the string constants come from ScriptCode.strings, interned in the player as ldc gives them here.
		 */
		final boolean aot;
		final ArrayList<String> aotStrings = new ArrayList<String>();
		private final HashMap<String,Integer> aotStringIndex = new HashMap<String,Integer>();
		/** By constant of ScriptCode.constants: N, W or B and the fields (see Aot.make) */
		final ArrayList<String[]> recipes = new ArrayList<String[]>();
		/** isCmd + text, by text read: the tokenPrint the player checks */
		final java.util.LinkedHashMap<String,Long> prints = new java.util.LinkedHashMap<String,Long>();

		Gen(ScriptCode sc, OObject object, MemoryData mem){ this(sc, object, mem, "TalkJitCode", false); }

		Gen(ScriptCode sc, OObject object, MemoryData mem, String className, boolean aot){
			this.sc = sc;
			this.object = object;
			this.className = className;
			this.aot = aot;
			cf = new JitClassFile(className, "java/lang/Object", "TalkJit$Code");
			script = sc.scriptList;
			known = mem==null ? new TreeSet<String>() : new TreeSet<String>(mem.treeset);
		}

		/** A constant of ScriptCode.constants that compiled code reads by its index */
		int constant(Object value, String... recipe){
			sc.constants.add(value);
			recipes.add(recipe);
			return sc.constants.size()-1;
		}

		byte[] generate(int start, int end) throws Reject {
			String entry = blockMethod(start, end);
			JitClassFile.Code init = cf.method(0x0001, "<init>", "()V");
			init.objectLocal(className);
			init.var(JitClassFile.ALOAD, 0);
			init.invokespecial("java/lang/Object", "<init>", "()V");
			init.op(JitClassFile.RETURN);
			if(!init.finish()) throw new Reject("<init>");
			JitClassFile.Code run = cf.method(0x0001, "run", "(L"+FRAME+";)L"+RESULT+";");
			run.objectLocal(className);
			run.objectLocal(FRAME);
			run.var(JitClassFile.ALOAD, 1);
			run.invokestatic(RT, "nothing", "()L"+RESULT+";");
			run.invokestatic(className, entry, BLOCK);
			run.op(JitClassFile.ARETURN);
			if(!run.finish()) throw new Reject("run");
			return cf.toBytes();
		}

		/**
		 * Ahead of time: the class of one script once its entries are made. An instance's field w is the entry run() runs; entry(i)
		 * gives the code of entry i; the static install() registers the script with TalkJit.aotScript (TalkAotIndex calls it).
		 */
		byte[] finishAot(String[] entryMethods, int[] entryStarts, String text, String data) throws Reject {
			cf.declareField(0x0012, "w", "I");
			JitClassFile.Code init = cf.method(0x0001, "<init>", "(I)V");
			init.objectLocal(className);
			init.intLocal();
			init.var(JitClassFile.ALOAD, 0);
			init.invokespecial("java/lang/Object", "<init>", "()V");
			init.var(JitClassFile.ALOAD, 0);
			init.var(JitClassFile.ILOAD, 1);
			init.putfield(className, "w", "I");
			init.op(JitClassFile.RETURN);
			if(!init.finish()) throw new Reject("<init>");
			JitClassFile.Code run = cf.method(0x0001, "run", "(L"+FRAME+";)L"+RESULT+";");
			run.objectLocal(className);
			run.objectLocal(FRAME);
			ArrayList<Integer> keys = new ArrayList<Integer>();
			for(int i=0; i<entryMethods.length; i++) if(entryMethods[i]!=null) keys.add(i);
			int[] keyArray = new int[keys.size()];
			JitClassFile.Label[] targets = new JitClassFile.Label[keys.size()];
			for(int i=0; i<keyArray.length; i++){ keyArray[i] = keys.get(i); targets[i] = run.label(); }
			JitClassFile.Label none = run.label();
			run.var(JitClassFile.ALOAD, 0);
			run.getfield(className, "w", "I");
			run.lookupswitch(keyArray, targets, none);
			for(int i=0; i<keyArray.length; i++){
				run.bind(targets[i]);
				Integer match = matchLines.get(entryStarts[keyArray[i]]);
				if(match!=null){
					//an entry at a line the interpreter has not read as these words: not entered (null: the interpreter runs the block)
					JitClassFile.Label go = run.label();
					run.var(JitClassFile.ALOAD, 1);
					run.iconst(entryStarts[keyArray[i]]);
					run.iconst(match);
					run.invokestatic(RT, "readAs", "(L"+FRAME+";II)Z");
					run.jump(JitClassFile.IFNE, go);
					run.op(JitClassFile.ACONST_NULL);
					run.op(JitClassFile.ARETURN);
					run.bind(go);
				}
				run.var(JitClassFile.ALOAD, 1);
				run.invokestatic(RT, "nothing", "()L"+RESULT+";");
				run.invokestatic(className, entryMethods[keyArray[i]], BLOCK);
				run.op(JitClassFile.ARETURN);
			}
			run.bind(none);
			run.op(JitClassFile.ACONST_NULL);
			run.op(JitClassFile.ARETURN);
			if(!run.finish()) throw new Reject("run");
			JitClassFile.Code entry = cf.method(0x0001, "entry", "(I)LTalkJit$Code;");
			entry.objectLocal(className);
			entry.intLocal();
			entry.op2(JitClassFile.NEW, cf.classRef(className));
			entry.op(JitClassFile.DUP);
			entry.var(JitClassFile.ILOAD, 1);
			entry.invokespecial(className, "<init>", "(I)V");
			entry.op(JitClassFile.ARETURN);
			if(!entry.finish()) throw new Reject("entry");
			JitClassFile.Code install = cf.method(0x0009, "install", "()V");
			install.op2(JitClassFile.NEW, cf.classRef(className));
			install.op(JitClassFile.DUP);
			install.iconst(-1);
			install.invokespecial(className, "<init>", "(I)V");
			pieces(install, text);
			pieces(install, data);
			install.invokestatic(RT, "aotScript", "(LTalkJit$Code;[L"+STR+";[L"+STR+";)V");
			install.op(JitClassFile.RETURN);
			if(!install.finish()) throw new Reject("install");
			return cf.toBytes();
		}

		/** A String[] of the text in pieces that fit a string constant (no surrogate pair split) */
		private void pieces(JitClassFile.Code c, String text) throws Reject {
			ArrayList<String> parts = new ArrayList<String>();
			for(int at=0; at<text.length() || parts.isEmpty();){
				int to = Math.min(text.length(), at+20000);
				if(to<text.length() && Character.isHighSurrogate(text.charAt(to-1))) to--;
				parts.add(text.substring(at, to));
				at = to;
				if(at>=text.length()) break;
			}
			c.maxStack = Math.max(c.maxStack, 8);
			c.iconst(parts.size());
			c.op2(JitClassFile.ANEWARRAY, cf.classRef(STR));
			for(int i=0; i<parts.size(); i++){
				int index = cf.string(parts.get(i));
				if(index<0) throw new Reject("piece");
				c.op(JitClassFile.DUP);
				c.iconst(i);
				c.ldc(index);
				c.op(JitClassFile.AASTORE);
			}
		}

		private static final String BLOCK = "(L"+FRAME+";L"+RESULT+";)L"+RESULT+";";
		private static final int F = 0, R = 1, STMT = 2, RESUME = 3, V = 4, A = 5, B = 6, T = 7, V2 = 8, CAUGHT = 9;
		static final int VALUE_TEMP = 10, VALUE_TEMPS = 12, CALL_TEMP = VALUE_TEMP+VALUE_TEMPS, CALL_TEMPS = 6;
		/** Numbers that last over labels (Held): a double and an int each, declared locals */
		static final int HELD = 8, HELD_FIRST = CALL_TEMP+CALL_TEMPS;
		static int heldNumber(int k){ return HELD_FIRST+3*k; }
		static int heldKind(int k){ return HELD_FIRST+3*k+2; }
		/** The registers of an expression on numbers: a double and an int each, scratch locals */
		static final int NUMBER_REGISTERS = 14, FIRST_REGISTER = HELD_FIRST+3*HELD;
		static int number(int n){ return FIRST_REGISTER+3*n; }
		static int kind(int n){ return FIRST_REGISTER+3*n+2; }

		/** Register n's kind = the int on the stack; to fail when it is -1 */
		void kindOrFail(JitClassFile.Code c, JitClassFile.Label fail, int n){
			c.var(JitClassFile.ISTORE, kind(n));
			c.var(JitClassFile.ILOAD, kind(n));
			c.jump(JitClassFile.IFLT, fail);
		}

		void array(JitClassFile.Code c, Node[] values) throws Reject {
			c.iconst(values.length);
			c.op2(JitClassFile.ANEWARRAY, cf.classRef(STR));
			for(int i=0; i<values.length; i++){
				c.op(JitClassFile.DUP);
				c.iconst(i);
				values[i].emit(this, c);
				c.op(JitClassFile.AASTORE);
			}
		}

		void ldc(JitClassFile.Code c, String s) throws Reject {
			if(aot){
				//f.sc.strings[i]: the player's String.intern() of the text (TeaVM's literals need not be the interned strings)
				Integer i = aotStringIndex.get(s);
				if(i==null){ i = aotStrings.size(); aotStrings.add(s); aotStringIndex.put(s, i); }
				c.var(JitClassFile.ALOAD, F);
				c.getfield(FRAME, "sc", "L"+SCRIPT_CODE+";");
				c.getfield(SCRIPT_CODE, "strings", "[L"+STR+";");
				c.iconst(i);
				c.op(JitClassFile.AALOAD);
				return;
			}
			int index = cf.string(s);
			if(index<0) throw new Reject("long text");
			c.ldc(index);
		}
		private static final String SCRIPT_CODE = "TalkJit$ScriptCode";

		/** The method of the block, made if need be. */
		String blockMethod(int start, int end) throws Reject {
			long key = ((long)start<<32)|end;
			String name = blockMethods.get(key);
			if(name==null){
				scopeLine = start;
				name = "b"+(methods++);
				blockMethods.put(key, name);
				new Method(name, start, end, true).generate(start);
			}
			return name;
		}

		/** Ahead of time: the method of a block that the interpreter may enter (TTalk.doScript, compiledLoop, compiledCount), or
		 *  null when Gen does not take it; what a refused block had made of the class is dropped */
		String entryMethod(boolean counted, int start, int end){
			long key = (counted ? 1L<<63 : 0) | ((long)start<<32) | end;
			String name = blockMethods.get(key);
			if(name!=null) return name;
			int methodCount = cf.methodCount(), constants = sc.constants.size(), was = methods;
			java.util.HashMap<Long,String> before = new java.util.HashMap<Long,String>(blockMethods);
			java.util.LinkedHashMap<String,Long> printsBefore = new java.util.LinkedHashMap<String,Long>(prints);
			java.util.HashMap<Integer,Integer> matchBefore = new java.util.HashMap<Integer,Integer>(matchLines);
			int saveGoesOnAt = goesOnAt;
			try{
				if(!counted) return blockMethod(start, end);
				goesOnAt = start;
				scopeLine = start;
				name = "c"+(methods++);
				blockMethods.put(key, name);
				new Method(name, start, end, true).generate(start);
				return name;
			}catch(Reject | RuntimeException e){
				if(TRACE) System.err.println("[talk aot] lines "+(start+1)+"-"+(end+1)+(counted ? " (counted)" : "")+" left to the interpreter: "+e);
				cf.dropMethods(methodCount);
				while(sc.constants.size()>constants){ sc.constants.remove(sc.constants.size()-1); recipes.remove(recipes.size()-1); }
				blockMethods.clear();
				blockMethods.putAll(before);
				prints.clear();
				prints.putAll(printsBefore);
				matchLines.clear();
				matchLines.putAll(matchBefore);
				methods = Math.max(methods, was);
				return null;
			}finally{
				goesOnAt = saveGoesOnAt;
			}
		}

		/** One generated method: a block or (segment) the part of one that did not fit into the method before. */
		private final class Method {
			final JitClassFile.Code c;
			final int start, end;
			final boolean entry;
			final JitClassFile.Label tryStart, tryEnd;
			boolean open = true;
			int statementLine;
			/** While the fast form of a one-line then/else is made: its IfBranch in ScriptCode.constants, or -1 */
			int inlineBranch = -1;

			Method(String name, int start, int end, boolean entry){
				this.start = start;
				this.end = end;
				this.entry = entry;
				c = cf.method(0x0008, name, BLOCK);
				tryStart = c.label();
				tryEnd = c.label();
			}

			void generate(int from) throws Reject {
				c.objectLocal(FRAME);
				c.objectLocal(RESULT);
				c.intLocal();
				c.intLocal();
				c.objectLocal(STR);
				c.intLocal();
				c.intLocal();
				c.intLocal();
				c.objectLocal(STR);
				c.objectLocal("java/lang/Throwable");
				for(int i=0; i<VALUE_TEMPS; i++) c.objectLocal(STR);
				for(int i=0; i<CALL_TEMPS; i++) c.objectLocal(RESULT);
				for(int i=0; i<HELD; i++){ c.doubleLocal(); c.intLocal(); }
				if(c.scratchLocals(3*NUMBER_REGISTERS)!=FIRST_REGISTER) throw new Reject("locals");
				for(int local : new int[]{STMT, RESUME, A, B, T}){ c.op(JitClassFile.ICONST_0); c.var(JitClassFile.ISTORE, local); }
				for(int i=0; i<HELD; i++){
					c.dconst(0); c.var(JitClassFile.DSTORE, heldNumber(i));
					c.op(JitClassFile.ICONST_0); c.var(JitClassFile.ISTORE, heldKind(i));
				}
				for(int local : new int[]{V, V2, CAUGHT}){ c.op(JitClassFile.ACONST_NULL); c.var(JitClassFile.ASTORE, local); }
				for(int i=0; i<VALUE_TEMPS+CALL_TEMPS; i++){ c.op(JitClassFile.ACONST_NULL); c.var(JitClassFile.ASTORE, VALUE_TEMP+i); }
				if(entry && start!=goesOnAt){
					//as doScriptLines starts: the block is entered only when it may run compiled
					JitClassFile.Label ok = c.label();
					guard(ok);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(start);
					c.iconst(end);
					c.invokestatic(RT, "block", "(L"+FRAME+";II)L"+RESULT+";");
					c.op(JitClassFile.ARETURN);
					c.bind(ok);
				}
				c.bind(tryStart);
				c.op(JitClassFile.NOP);
				int line = from;
				String next = null;
				int nextLine = -1;
				while(line<=end && open){
					if(c.pos()>SEGMENT_BYTES){
						next = "s"+(methods++);
						nextLine = line;
						break;
					}
					line = statement(line);
				}
				c.bind(tryEnd);
				if(open){
					if(next!=null){
						c.var(JitClassFile.ALOAD, F);
						c.var(JitClassFile.ALOAD, R);
						c.invokestatic(className, next, BLOCK);
					}
					else c.var(JitClassFile.ALOAD, R);
					c.op(JitClassFile.ARETURN);
				}
				JitClassFile.Label handler = c.label();
				if(aot) c.maxStack += 2; //f.sc.strings[i] takes two more than ldc
				c.handler(tryStart, tryEnd, handler, "xTalkException");
				c.handler(tryStart, tryEnd, handler, "java/lang/RuntimeException");
				c.bindHandler(handler);
				c.var(JitClassFile.ASTORE, CAUGHT);
				c.var(JitClassFile.ALOAD, F);
				c.var(JitClassFile.ALOAD, CAUGHT);
				c.var(JitClassFile.ILOAD, STMT);
				c.var(JitClassFile.ILOAD, RESUME);
				c.iconst(end);
				c.invokestatic(RT, "caught", "(L"+FRAME+";Ljava/lang/Throwable;III)L"+RESULT+";");
				c.op(JitClassFile.ARETURN);
				if(!c.finish()) throw new Reject("method too long");
				if(next!=null) new Method(next, start, end, false).generate(nextLine);
			}

			/** Jumps to {@code ok} unless the interpreter has to take over. */
			private void guard(JitClassFile.Label ok){
				c.var(JitClassFile.ALOAD, F);
				c.invokestatic(RT, "slow", "(L"+FRAME+";)Z");
				c.jump(JitClassFile.IFEQ, ok);
			}

			private void marks(int stmt, int resume){
				statementLine = stmt;
				c.iconst(stmt);
				c.var(JitClassFile.ISTORE, STMT);
				c.iconst(resume);
				c.var(JitClassFile.ISTORE, RESUME);
			}

			/** return rest(line, end): this block goes on in the interpreter. */
			private void restHere(int line){
				c.var(JitClassFile.ALOAD, F);
				c.iconst(line);
				c.iconst(end);
				c.invokestatic(RT, "rest", "(L"+FRAME+";II)L"+RESULT+";");
				c.op(JitClassFile.ARETURN);
			}

			/** A control line goes on compiled only when the interpreter need not stop at it. */
			private void controlLine(int line){
				JitClassFile.Label ok = c.label();
				guard(ok);
				restHere(line);
				c.bind(ok);
			}

			private void bailToInterpreter(int line) throws Reject {
				//ahead of time a block may start at a repeat (TTalk.compiledLoop): one that left it to the interpreter at once
				//would be entered again after the interpreter's first pass, and again
				if(aot && entry && line==start && TTalk.splitScriptWords(script.get(line)).length>0 && TTalk.splitScriptWords(script.get(line))[0].equalsIgnoreCase("repeat"))
					throw new Reject("a loop the interpreter runs");
				restHere(line);
				open = false;
			}

			/** Generates the statement at {@code line}; gives the line to go on with. */
			private int statement(int line) throws Reject {
				Words w = lineWords(line);
				if(w==null){
					if(line==goesOnAt) throw new Reject("repeat not read");
					bailToInterpreter(line);
					return line;
				}
				if(w.size()==0) return line+1;
				Integer match = aot ? matchLines.get(line) : null;
				if(match!=null && line!=goesOnAt){
					//not read by the interpreter as these words: it reads it (or has), with the rest of the block
					JitClassFile.Label ok = c.label();
					c.var(JitClassFile.ALOAD, F);
					c.iconst(line);
					c.iconst(match);
					c.invokestatic(RT, "readAs", "(L"+FRAME+";II)Z");
					c.jump(JitClassFile.IFNE, ok);
					restHere(line);
					c.bind(ok);
				}
				String first = w.get(0);
				if(first.equals("switch")){
					//the interpreter runs the switch (it picks the branch); each branch it enters is a block of its own, compiled
					int endSwitch;
					try{ endSwitch = TTalk.findEndSwitch(script, line, end); }
					catch(xTalkException e){
						if(line==goesOnAt) throw new Reject("switch");
						bailToInterpreter(line);
						return line;
					}
					marks(line, endSwitch);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(line);
					c.iconst(endSwitch);
					c.invokestatic(RT, "rest", "(L"+FRAME+";II)L"+RESULT+";");
					c.var(JitClassFile.ASTORE, R);
					endOnRet(true);
					return endSwitch+1;
				}
				if(first.equals("try") && w.size()==1){
					//the interpreter runs the try (it catches the errors); its parts are blocks of their own, compiled
					int endTry;
					try{ endTry = TTalk.findEndTry(script, line, end); }
					catch(xTalkException e){
						if(line==goesOnAt) throw new Reject("try");
						bailToInterpreter(line);
						return line;
					}
					marks(line, endTry);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(line);
					c.iconst(endTry);
					c.invokestatic(RT, "rest", "(L"+FRAME+";II)L"+RESULT+";");
					c.var(JitClassFile.ASTORE, R);
					endOnRet(true);
					return endTry+1;
				}
				if(first.equalsIgnoreCase("create") && w.size()>=2 && w.get(1).equalsIgnoreCase("closure")){
					//the interpreter makes the closure (TalkClosure); its body is not this block's: it runs when the closure is invoked
					int endClosure;
					try{ endClosure = TalkClosure.endLine(script, line, end); }
					catch(xTalkException e){
						if(line==goesOnAt) throw new Reject("closure");
						bailToInterpreter(line);
						return line;
					}
					marks(line, endClosure);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(line);
					c.iconst(endClosure);
					c.invokestatic(RT, "rest", "(L"+FRAME+";II)L"+RESULT+";");
					c.var(JitClassFile.ASTORE, R);
					endOnRet(true);
					return endClosure+1;
				}
				if(first.equals("catch") || first.equals("finally")) throw new Reject("try");
				if(first.equals("break")){ marks(line, line); controlLine(line); retEnd(5); return line+1; }
				if(first.equals("case") || first.equals("default")) throw new Reject("switch");
				if(first=="repeat") return repeat(line, w);
				if(first=="if") return ifStatement(line, w);
				if(first=="exit" || first=="next" || first=="pass"){ exitStatement(line, w); return line+1; }
				marks(line, line);
				Plan plan = w.unsure ? null : plan(w);
				if(plan==null){
					slowStatement(line, first=="return");
					return line+1;
				}
				fastStatements++;
				JitClassFile.Label slow = c.label(), next = c.label();
				fast(plan, slow);
				if(plan.kind==Kind.RETURN) c.op(JitClassFile.ARETURN);
				else{
					if(plan.kind!=Kind.COMMAND && plan.kind!=Kind.GLOBAL) done();
					c.jump(JitClassFile.GOTO, next);
				}
				c.bind(slow);
				if(plan.argTemps!=null) slowGiven(line, plan);
				else slowCall(line, plan.kind==Kind.RETURN);
				c.bind(next);
				return line+1;
			}

			private void done(){
				c.var(JitClassFile.ALOAD, F);
				c.invokestatic(RT, "done", "(L"+FRAME+";)L"+RESULT+";");
				c.var(JitClassFile.ASTORE, R);
			}

			private void slowStatement(int line, boolean control){
				marks(line, line);
				slowCall(line, control);
			}

			/** A command whose arguments make calls, in the interpreter: with the arguments computed so far (TalkJit.stmtGiven) */
			private void slowGiven(int line, Plan plan) throws Reject {
				slowStatements++;
				c.var(JitClassFile.ALOAD, F);
				c.iconst(line);
				array(c, plan.argTemps);
				c.iconst(((Command)plan.value.node).mask);
				c.invokestatic(RT, "stmtGiven", "(L"+FRAME+";I[L"+STR+";I)L"+RESULT+";");
				c.var(JitClassFile.ASTORE, R);
				endOnRet(false);
			}

			/** The statement in the interpreter. control: return, end... whose ret ends the block, as there. */
			private void slowCall(int line, boolean control){
				slowStatements++;
				c.var(JitClassFile.ALOAD, F);
				c.iconst(line);
				c.invokestatic(RT, "stmt", "(L"+FRAME+";I)L"+RESULT+";");
				c.var(JitClassFile.ASTORE, R);
				endOnRet(control);
			}

			private void endOnRet(boolean anyRet){
				JitClassFile.Label go = c.label();
				c.var(JitClassFile.ALOAD, R);
				c.getfield(RESULT, "ret", "I");
				if(anyRet) c.jump(JitClassFile.IFEQ, go);
				else{
					c.iconst(-1);
					c.jump(JitClassFile.IF_ICMPNE, go);
				}
				c.var(JitClassFile.ALOAD, R);
				c.op(JitClassFile.ARETURN);
				c.bind(go);
			}

			private void room(Expression e){
				c.maxStack = Math.max(c.maxStack, e.depth()*2+12);
			}

			/** What comes before the expression's tree; to fail if the interpreter has to evaluate the expression. */
			private void steps(Expression e, JitClassFile.Label fail) throws Reject {
				if(e.functions){
					c.var(JitClassFile.ALOAD, F);
					c.invokestatic(RT, "functionsClear", "(L"+FRAME+";)Z");
					c.jump(JitClassFile.IFEQ, fail);
				}
				for(String word : e.notVariables){
					c.var(JitClassFile.ALOAD, F);
					ldc(c, word);
					c.invokestatic(RT, "notVariable", "(L"+FRAME+";L"+STR+";)Z");
					c.jump(JitClassFile.IFEQ, fail);
				}
				if(e.constants!=0){
					c.var(JitClassFile.ALOAD, F);
					c.iconst((int)e.constants);
					c.iconst((int)(e.constants>>>32));
					c.invokestatic(RT, "constantsPlain", "(L"+FRAME+";II)Z");
					c.jump(JitClassFile.IFEQ, fail);
				}
				for(int v : e.constantVariables){
					c.var(JitClassFile.ALOAD, F);
					c.iconst(v);
					c.invokestatic(RT, "isLocal", "(L"+FRAME+";I)Z");
					c.jump(JitClassFile.IFEQ, fail);
				}
				for(int v : e.ownVariables){
					c.var(JitClassFile.ALOAD, F);
					c.iconst(v);
					c.invokestatic(RT, "ownVariable", "(L"+FRAME+";I)Z");
					c.jump(JitClassFile.IFEQ, fail);
				}
				if(e.steps.isEmpty()) return;
				noCalls();
				for(Step step : e.steps){
					if(step instanceof ValueStep v){
						v.temp.inner.emit(Gen.this, c);
						c.var(JitClassFile.ASTORE, v.temp.slot);
						c.var(JitClassFile.ALOAD, v.temp.slot);
						c.jump(JitClassFile.IFNULL, fail);
						if(v.temp.rawBit!=0){
							c.var(JitClassFile.ALOAD, v.temp.slot);
							c.var(JitClassFile.ALOAD, F);
							c.iconst(v.temp.rawBit);
							c.invokestatic(RT, v.temp.rawCommand ? "rawCommand" : "rawCall", "(L"+STR+";L"+FRAME+";I)L"+STR+";");
							c.op(JitClassFile.POP);
						}
						if(argumentTemps!=null && argumentTemps.contains(v.temp)){
							c.var(JitClassFile.ALOAD, F);
							c.invokestatic(RT, "argumentDone", "(L"+FRAME+";)V");
						}
					}
					else if(step instanceof InlineStep s) inline(s, fail);
					else{
						CallStep call = (CallStep)step;
						c.var(JitClassFile.ALOAD, F);
						c.iconst(statementLine);
						ldc(c, call.name);
						array(c, call.args);
						c.iconst(TTalk.numericFuncSet.contains(call.name) ? call.mask|NUMERIC_NAME : call.mask);
						c.invokestatic(RT, "call", "(L"+FRAME+";IL"+STR+";[L"+STR+";I)L"+RESULT+";");
						c.var(JitClassFile.ASTORE, call.slot);
					}
				}
			}

			/** The arguments of the command being compiled when they make calls (Plan.argTemps), else null */
			private java.util.Set<Temp> argumentTemps;

			private void noCalls(){
				c.var(JitClassFile.ALOAD, F);
				c.invokestatic(RT, "noCalls", "(L"+FRAME+";)V");
			}

			/** An inlined function's call (InlineStep); to fail, nothing changed, if anything is not as compiled */
			private void inline(InlineStep s, JitClassFile.Label fail) throws Reject {
				if(s.registers()>NUMBER_REGISTERS) throw new Reject("registers");
				inlinedCalls++;
				if(s.top){
					int site = constant(s.site, s.site.recipe());
					c.var(JitClassFile.ALOAD, F);
					c.iconst(site);
					c.invokestatic(RT, "inlineClear", "(L"+FRAME+";I)Z");
					c.jump(JitClassFile.IFEQ, fail);
				}
				for(int k=0; k<s.paramNodes.length; k++){
					Node arg = k<s.args.length ? s.args[k] : new Lit("", false);
					if(s.paramNodes[k] instanceof Held h){
						arg.emitNumber(Gen.this, c, fail, 0, false);
						c.var(JitClassFile.DLOAD, number(0));
						c.var(JitClassFile.DSTORE, heldNumber(h.k));
						c.var(JitClassFile.ILOAD, kind(0));
						c.var(JitClassFile.ISTORE, heldKind(h.k));
					}
					else{
						arg.emit(Gen.this, c);
						c.var(JitClassFile.ASTORE, s.slots[k]);
						c.var(JitClassFile.ALOAD, s.slots[k]);
						c.jump(JitClassFile.IFNULL, fail);
					}
				}
				for(int k=s.paramNodes.length; k<s.args.length; k++){ //an argument without its parameter: evaluated, then of no use
					s.args[k].emit(Gen.this, c);
					c.var(JitClassFile.ASTORE, V);
					c.var(JitClassFile.ALOAD, V);
					c.jump(JitClassFile.IFNULL, fail);
				}
				for(Step step : s.inner) inline((InlineStep)step, fail);
				JitClassFile.Label done = c.label();
				boolean open = true;
				for(int b=0; b<s.conds.length && open; b++){
					JitClassFile.Label next = null;
					if(s.conds[b]!=null){
						next = c.label();
						s.conds[b].emitTruth(Gen.this, c, fail, 0);
						c.var(JitClassFile.ILOAD, kind(0));
						c.jump(JitClassFile.IFEQ, next);
					}
					inlineValue(s, s.values[b], fail);
					c.jump(JitClassFile.GOTO, done);
					if(next!=null) c.bind(next);
					else open = false;
				}
				if(open){ //it ends without a return: empty
					ldc(c, "");
					c.invokestatic(RT, "textResult", "(L"+STR+";)L"+RESULT+";");
					c.var(JitClassFile.ASTORE, s.result);
				}
				c.bind(done);
			}

			/** An inlined function's value as its return gives it (returnedNumber, returnedVariable, returnedCall, returned) */
			private void inlineValue(InlineStep s, Node v, JitClassFile.Label fail) throws Reject {
				if(s.numbers){
					v.emitNumber(Gen.this, c, fail, 0, false);
					c.var(JitClassFile.DLOAD, number(0));
					c.var(JitClassFile.DSTORE, heldNumber(s.result));
					c.var(JitClassFile.ILOAD, kind(0));
					c.var(JitClassFile.ISTORE, heldKind(s.result));
					return;
				}
				boolean param = false;
				int given = -1;
				for(int k=0; k<s.paramNodes.length; k++) if(s.paramNodes[k]==v){ param = true; given = k; }
				Node arg = given>=0 && given<s.args.length ? strip(s.args[given]) : null;
				if(param && !(v instanceof Held) && arg instanceof Var av){
					//return p, p given a variable: that variable's value as its own return gives it, so a computed number
					//in it stays a number the caller formats (function f v / if abs(v) > 9 then return v: "1058517682", not ".0")
					c.var(JitClassFile.ALOAD, F);
					c.iconst(av.index);
					c.invokestatic(RT, "returnedVariable", "(L"+FRAME+";I)L"+RESULT+";");
					c.var(JitClassFile.ASTORE, s.result);
					c.var(JitClassFile.ALOAD, s.result);
					c.jump(JitClassFile.IFNULL, fail);
					return;
				}
				if(param && v instanceof Held h){ //a parameter given a computed number: raw only if its format differs (setParameters)
					c.var(JitClassFile.DLOAD, heldNumber(h.k));
					c.var(JitClassFile.ILOAD, heldKind(h.k));
					c.invokestatic(RT, "paramResult", "(DI)L"+RESULT+";");
				}
				else if(strip(v) instanceof CallValue call){
					c.var(JitClassFile.ALOAD, call.slot);
					c.invokestatic(RT, "copyResult", "(L"+RESULT+";)L"+RESULT+";");
				}
				else if(!param && v.numeric()){
					v.emitNumber(Gen.this, c, fail, 0, false);
					c.var(JitClassFile.DLOAD, number(0));
					c.var(JitClassFile.ILOAD, kind(0));
					c.invokestatic(RT, "numberResult", "(DI)L"+RESULT+";");
				}
				else{
					v.emit(Gen.this, c);
					c.var(JitClassFile.ASTORE, V);
					c.var(JitClassFile.ALOAD, V);
					c.jump(JitClassFile.IFNULL, fail);
					c.var(JitClassFile.ALOAD, V);
					c.invokestatic(RT, "textResult", "(L"+STR+";)L"+RESULT+";");
				}
				c.var(JitClassFile.ASTORE, s.result);
			}

			/** V = the tree's value; to fail on null. */
			private void valueInV(Node node, JitClassFile.Label fail) throws Reject {
				node.emit(Gen.this, c);
				c.var(JitClassFile.ASTORE, V);
				c.var(JitClassFile.ALOAD, V);
				c.jump(JitClassFile.IFNULL, fail);
			}

			/** Computes the plan's value and does the store; goes to slow when the interpreter has to do it after all. RETURN leaves the Result on the stack. */
			private void fast(Plan p, JitClassFile.Label slow) throws Reject {
				room(p.value);
				if(p.first!=null) c.maxStack = Math.max(c.maxStack, (p.first.depth()+(p.last==null ? 0 : p.last.depth()))*2+12);
				argumentTemps = null;
				if(p.kind==Kind.COMMAND){
					c.var(JitClassFile.ALOAD, F);
					c.invokestatic(RT, "commandStart", "(L"+FRAME+";)V");
				}
				if(p.argTemps!=null){
					//none computed yet, whatever an earlier statement left in these temporaries (slowGiven gives those before the first null)
					for(Temp t : p.argTemps){ c.op(JitClassFile.ACONST_NULL); c.var(JitClassFile.ASTORE, t.slot); }
					argumentTemps = java.util.Set.of(p.argTemps);
				}
				c.var(JitClassFile.ALOAD, F);
				c.invokestatic(RT, "fast", "(L"+FRAME+";)Z");
				c.jump(JitClassFile.IFEQ, slow);
				if(p.local>=0){
					c.var(JitClassFile.ALOAD, F);
					c.iconst(p.local);
					c.invokestatic(RT, "isLocal", "(L"+FRAME+";I)Z");
					c.jump(JitClassFile.IFEQ, slow);
				}
				steps(p.value, slow);
				Node node = p.value.node;
				if(p.kind==Kind.GLOBAL){
					String[] recipe = new String[p.names.length+1];
					recipe[0] = "N";
					System.arraycopy(p.names, 0, recipe, 1, p.names.length);
					int names = constant(p.names, recipe);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(names);
					c.invokestatic(RT, "declare", "(L"+FRAME+";I)V");
					nothing();
					return;
				}
				if(node instanceof Command m){
					int words = constant(m.words, recipe(m.words));
					c.var(JitClassFile.ALOAD, F);
					c.iconst(statementLine);
					ldc(c, m.name);
					c.iconst(m.args.length);
					c.op2(JitClassFile.ANEWARRAY, cf.classRef(STR));
					for(int i=0; i<m.args.length; i++){
						c.op(JitClassFile.DUP);
						c.iconst(i);
						m.args[i].emit(Gen.this, c);
						if(m.args[i] instanceof Var v && v.use==LONE_ARG){
							c.var(JitClassFile.ALOAD, F);
							c.iconst(1<<i);
							c.invokestatic(RT, "rawCommand", "(L"+STR+";L"+FRAME+";I)L"+STR+";");
						}
						c.op(JitClassFile.AASTORE);
					}
					c.iconst(m.mask);
					c.iconst(words);
					if(inlineBranch>=0){
						c.iconst(inlineBranch);
						c.invokestatic(RT, "inlineCommand", "(L"+FRAME+";IL"+STR+";[L"+STR+";III)L"+RESULT+";");
					}
					else c.invokestatic(RT, "command", "(L"+FRAME+";IL"+STR+";[L"+STR+";II)L"+RESULT+";");
					c.var(JitClassFile.ASTORE, CALL_TEMP);
					c.var(JitClassFile.ALOAD, CALL_TEMP);
					c.jump(JitClassFile.IFNULL, slow);
					c.var(JitClassFile.ALOAD, CALL_TEMP);
					c.var(JitClassFile.ASTORE, R);
					endOnRet(false);
					return;
				}
				Node number = p.kind==Kind.PUT || p.kind==Kind.GET || p.kind==Kind.RETURN ? numberRoot(node) : null;
				if(number!=null){
					number.emitNumber(Gen.this, c, slow, 0, false);
					c.var(JitClassFile.ALOAD, F);
					if(p.kind!=Kind.RETURN) c.iconst(p.variable);
					c.var(JitClassFile.DLOAD, number(0));
					c.var(JitClassFile.ILOAD, kind(0));
					switch(p.kind){
					case PUT:
						c.invokestatic(RT, "assignNumber", "(L"+FRAME+";IDI)Z");
						c.jump(JitClassFile.IFEQ, slow);
						break;
					case GET:
						c.invokestatic(RT, "getNumber", "(L"+FRAME+";IDI)V");
						break;
					default:
						c.invokestatic(RT, "returnedNumber", "(L"+FRAME+";DI)L"+RESULT+";");
						break;
					}
					if(!p.value.steps.isEmpty()) noCalls();
					return;
				}
				if(node instanceof Var v && v.use==LONE && p.kind!=Kind.CHUNK && p.kind!=Kind.INDEX && p.kind!=Kind.AFTER && p.kind!=Kind.BEFORE){
					c.var(JitClassFile.ALOAD, F);
					if(p.kind==Kind.RETURN){
						c.iconst(v.index);
						c.invokestatic(RT, "returnedVariable", "(L"+FRAME+";I)L"+RESULT+";");
						c.var(JitClassFile.ASTORE, CALL_TEMP);
						c.var(JitClassFile.ALOAD, CALL_TEMP);
						c.jump(JitClassFile.IFNULL, slow);
						c.var(JitClassFile.ALOAD, CALL_TEMP);
					}
					else{
						c.iconst(p.variable);
						c.iconst(v.index);
						c.invokestatic(RT, "copy", "(L"+FRAME+";II)Z");
						c.jump(JitClassFile.IFEQ, slow);
					}
					if(!p.value.steps.isEmpty()) noCalls();
					return;
				}
				boolean call = strip(node) instanceof CallValue;
				if(call && (p.kind==Kind.PUT || p.kind==Kind.GET || p.kind==Kind.RETURN)){
					c.var(JitClassFile.ALOAD, F);
					if(p.kind!=Kind.RETURN) c.iconst(p.variable);
					c.var(JitClassFile.ALOAD, ((CallValue)strip(node)).slot);
					c.invokestatic(RT, "filled", "(L"+RESULT+";)L"+RESULT+";");
					switch(p.kind){
					case PUT:
						c.invokestatic(RT, "assignCall", "(L"+FRAME+";IL"+RESULT+";)Z");
						c.jump(JitClassFile.IFEQ, slow);
						break;
					case GET:
						c.invokestatic(RT, "getCall", "(L"+FRAME+";IL"+RESULT+";)V");
						break;
					default:
						c.invokestatic(RT, "returnedCall", "(L"+FRAME+";L"+RESULT+";)L"+RESULT+";");
						break;
					}
					if(!p.value.steps.isEmpty()) noCalls();
					return;
				}
				if(p.kind==Kind.INDEX && p.call!=null){
					p.first.emit(Gen.this, c);
					c.var(JitClassFile.ASTORE, V2);
					c.var(JitClassFile.ALOAD, V2);
					c.jump(JitClassFile.IFNULL, slow);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(p.variable);
					c.var(JitClassFile.ALOAD, V2);
					if(p.last!=null) p.last.emit(Gen.this, c);
					c.var(JitClassFile.ALOAD, p.call.slot);
					if(p.last!=null) c.invokestatic(RT, "putIndexCall2", "(L"+FRAME+";IL"+STR+";L"+STR+";L"+RESULT+";)Z");
					else c.invokestatic(RT, "putIndexCall1", "(L"+FRAME+";IL"+STR+";L"+RESULT+";)Z");
					c.jump(JitClassFile.IFEQ, slow);
					if(!p.value.steps.isEmpty()) noCalls();
					return;
				}
				if(p.kind==Kind.INDEX && p.number!=null){
					//the keys first (a number register does not last over what they may branch to)
					p.first.emit(Gen.this, c);
					c.var(JitClassFile.ASTORE, V2);
					c.var(JitClassFile.ALOAD, V2);
					c.jump(JitClassFile.IFNULL, slow);
					if(p.last!=null){
						p.last.emit(Gen.this, c);
						c.var(JitClassFile.ASTORE, V);
						c.var(JitClassFile.ALOAD, V);
						c.jump(JitClassFile.IFNULL, slow);
					}
					p.number.emitNumber(Gen.this, c, slow, 0, false);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(p.variable);
					c.var(JitClassFile.ALOAD, V2);
					if(p.last!=null) c.var(JitClassFile.ALOAD, V);
					c.var(JitClassFile.DLOAD, number(0));
					c.var(JitClassFile.ILOAD, kind(0));
					if(p.last!=null) c.invokestatic(RT, "putIndexNumber2", "(L"+FRAME+";IL"+STR+";L"+STR+";DI)Z");
					else c.invokestatic(RT, "putIndexNumber1", "(L"+FRAME+";IL"+STR+";DI)Z");
					c.jump(JitClassFile.IFEQ, slow);
					if(!p.value.steps.isEmpty()) noCalls();
					return;
				}
				valueInV(node, slow);
				switch(p.kind){
				case PUT:
					c.var(JitClassFile.ALOAD, F);
					c.iconst(p.variable);
					c.var(JitClassFile.ALOAD, V);
					c.iconst(node.numeric() ? 1 : 0);
					c.invokestatic(RT, "assign", "(L"+FRAME+";IL"+STR+";Z)Z");
					c.jump(JitClassFile.IFEQ, slow);
					break;
				case GET:
					c.var(JitClassFile.ALOAD, F);
					c.iconst(p.variable);
					c.var(JitClassFile.ALOAD, V);
					c.iconst(node.numeric() ? 1 : 0);
					c.invokestatic(RT, "getInto", "(L"+FRAME+";IL"+STR+";Z)V");
					break;
				case RETURN:
					c.var(JitClassFile.ALOAD, F);
					c.var(JitClassFile.ALOAD, V);
					c.iconst(node.numeric() ? 1 : 0);
					c.invokestatic(RT, "returned", "(L"+FRAME+";L"+STR+";Z)L"+RESULT+";");
					break;
				case CHUNK:
					p.first.emit(Gen.this, c);
					c.var(JitClassFile.ASTORE, V2);
					c.var(JitClassFile.ALOAD, V2);
					c.jump(JitClassFile.IFNULL, slow);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(p.variable);
					ldc(c, p.mode);
					c.var(JitClassFile.ALOAD, V2);
					if(p.last!=null) p.last.emit(Gen.this, c);
					else c.op(JitClassFile.ACONST_NULL);
					c.var(JitClassFile.ALOAD, V);
					c.invokestatic(RT, "putChunk", "(L"+FRAME+";IL"+STR+";L"+STR+";L"+STR+";L"+STR+";)Z");
					c.jump(JitClassFile.IFEQ, slow);
					break;
				case INDEX:
					p.first.emit(Gen.this, c);
					c.var(JitClassFile.ASTORE, V2);
					c.var(JitClassFile.ALOAD, V2);
					c.jump(JitClassFile.IFNULL, slow);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(p.variable);
					c.var(JitClassFile.ALOAD, V2);
					if(p.mode!=null){
						//put … after|before v[k1] or v[k1][k2]
						if(p.last!=null) p.last.emit(Gen.this, c);
						else c.op(JitClassFile.ACONST_NULL);
						c.var(JitClassFile.ALOAD, V);
						c.iconst(p.mode.equals("after") ? 1 : 0);
						c.invokestatic(RT, "putIndexBeside", "(L"+FRAME+";IL"+STR+";L"+STR+";L"+STR+";Z)Z");
					}else if(p.last!=null){
						p.last.emit(Gen.this, c);
						c.var(JitClassFile.ALOAD, V);
						c.invokestatic(RT, "putIndex2", "(L"+FRAME+";IL"+STR+";L"+STR+";L"+STR+";)Z");
					}else{
						c.var(JitClassFile.ALOAD, V);
						c.invokestatic(RT, "putIndex1", "(L"+FRAME+";IL"+STR+";L"+STR+";)Z");
					}
					c.jump(JitClassFile.IFEQ, slow);
					break;
				default:
					c.var(JitClassFile.ALOAD, F);
					c.iconst(p.variable);
					c.iconst(p.valueVariable);
					c.var(JitClassFile.ALOAD, V);
					c.iconst(p.kind==Kind.AFTER ? 1 : 0);
					c.invokestatic(RT, "append", "(L"+FRAME+";IIL"+STR+";Z)Z");
					c.jump(JitClassFile.IFEQ, slow);
					break;
				}
				if(!p.value.steps.isEmpty()) noCalls();
			}

			private void exitStatement(int line, Words w) throws Reject {
				String first = w.get(0);
				marks(line, line);
				controlLine(line);
				boolean second = w.size()>=2;
				if(first=="next"){
					if(second && w.get(1).equalsIgnoreCase("repeat")){ retEnd(4); return; }
				}
				else if(first=="pass"){
					if(second) messageEnd(line, w.get(1), 1, false);
					else bailToInterpreter(line);
					return;
				}
				else if(second && w.get(1).equalsIgnoreCase("repeat")){ retEnd(2); return; }
				else if(second){ messageEnd(line, w.get(1), 3, true); return; }
				bailToInterpreter(line);
			}

			private void ownResult(){
				c.var(JitClassFile.ALOAD, R);
				c.invokestatic(RT, "own", "(L"+RESULT+";)L"+RESULT+";");
				c.var(JitClassFile.ASTORE, R);
			}

			private void retEnd(int ret){
				ownResult();
				c.var(JitClassFile.ALOAD, R);
				c.iconst(ret);
				c.putfield(RESULT, "ret", "I");
				c.var(JitClassFile.ALOAD, R);
				c.op(JitClassFile.ARETURN);
				open = false;
			}

			/** exit word / pass word: when word is the running message; otherwise the interpreter sees to it */
			private void messageEnd(int line, String word, int ret, boolean clear) throws Reject {
				JitClassFile.Label other = c.label();
				c.var(JitClassFile.ALOAD, F);
				ldc(c, word);
				c.invokestatic(RT, "isMessage", "(L"+FRAME+";L"+STR+";)Z");
				c.jump(JitClassFile.IFEQ, other);
				ownResult();
				c.var(JitClassFile.ALOAD, R);
				c.iconst(ret);
				c.putfield(RESULT, "ret", "I");
				if(clear){
					c.var(JitClassFile.ALOAD, R);
					ldc(c, "");
					c.putfield(RESULT, "theResult", "L"+STR+";");
				}
				c.var(JitClassFile.ALOAD, R);
				c.op(JitClassFile.ARETURN);
				c.bind(other);
				restHere(line);
				open = false;
			}

			// ---- if

			private int ifStatement(int line, Words w) throws Reject {
				marks(line, end);
				controlLine(line);
				TTalk.IfStructure structure;
				try{ structure = TTalk.cachedIfStructure(object, script, line, end, w.words, w.types); }
				catch(xTalkException e){
					bailToInterpreter(line);
					return line;
				}
				marks(line, structure.endLine);
				TTalk.IfStructure outer = topIf;
				topIf = structure;
				structure(line, structure);
				topIf = outer;
				endOnRet(true);
				return structure.endLine+1;
			}

			/** The if statement being compiled at its line (the branches Aot's B constants count) */
			TTalk.IfStructure topIf;

			/** A branch of the if at line as a constant */
			private int branchConstant(int line, TTalk.IfBranch branch) throws Reject {
				ArrayList<TTalk.IfBranch> all = new ArrayList<TTalk.IfBranch>();
				if(topIf!=null) ifBranches(topIf, all);
				int ordinal = all.indexOf(branch);
				if(aot && ordinal<0) throw new Reject("branch");
				return constant(branch, "B", Integer.toString(line), Integer.toString(end), Integer.toString(ordinal));
			}

			/** Leaves the statement's Result in R */
			private void structure(int line, TTalk.IfStructure structure) throws Reject {
				JitClassFile.Label done = c.label();
				boolean closed = false;
				for(TTalk.IfBranch branch : structure.branches){
					JitClassFile.Label taken = c.label(), skipped = c.label();
					if(branch.condition!=null) condition(line, branch.condition, "if", taken, skipped);
					else closed = true;
					c.bind(taken);
					body(line, branch);
					c.jump(JitClassFile.GOTO, done);
					c.bind(skipped);
					if(closed) break;
				}
				if(!closed) nothing();
				c.bind(done);
			}

			private void body(int line, TTalk.IfBranch branch) throws Reject {
				if(branch.nested!=null) structure(line, branch.nested);
				else if(branch.inlineScript!=null){
					if(branch.inlineScript.isEmpty()) nothing();
					else inline(line, branch);
				}
				else if(branch.bodyStart>=0 && branch.bodyStart<=branch.bodyEnd) callBlock(branch.bodyStart, branch.bodyEnd);
				else nothing();
			}

			private void nothing(){
				c.invokestatic(RT, "nothing", "()L"+RESULT+";");
				c.var(JitClassFile.ASTORE, R);
			}

			private void callBlock(int first, int last) throws Reject {
				String method = blockMethod(first, last);
				c.var(JitClassFile.ALOAD, F);
				c.invokestatic(RT, "nothing", "()L"+RESULT+";");
				c.invokestatic(className, method, BLOCK);
				c.var(JitClassFile.ASTORE, R);
			}

			private void inline(int line, TTalk.IfBranch branch) throws Reject {
				ArrayList<String> lines = branch.inlineLines();
				Words w = lines.size()==1 ? tokens(lines.get(0), true) : null;
				JitClassFile.Label slow = c.label(), next = c.label();
				if(w!=null && w.size()>0){
					String first = w.get(0);
					if((first=="exit" || first=="next") && w.size()>=2 && w.get(1).equalsIgnoreCase("repeat")){
						//a Result of its own, as the doScriptLines of the then part makes
						JitClassFile.Label ok = c.label();
						guard(ok);
						c.jump(JitClassFile.GOTO, slow);
						c.bind(ok);
						c.invokestatic(RT, "fresh", "()L"+RESULT+";");
						c.op(JitClassFile.DUP);
						c.iconst(first=="exit" ? 2 : 4);
						c.putfield(RESULT, "ret", "I");
						c.op(JitClassFile.ARETURN);
					}
					else if(first=="exit" && w.size()==2 && w.types.get(1)!=TTalk.wordType.STRING && !w.get(1).equalsIgnoreCase("to")){
						//if … then exit handler: the Result of the then part's own doScriptLines, when it is the running message
						JitClassFile.Label ok = c.label();
						guard(ok);
						c.jump(JitClassFile.GOTO, slow);
						c.bind(ok);
						c.var(JitClassFile.ALOAD, F);
						ldc(c, w.get(1));
						c.invokestatic(RT, "isMessage", "(L"+FRAME+";L"+STR+";)Z");
						c.jump(JitClassFile.IFEQ, slow);
						c.invokestatic(RT, "fresh", "()L"+RESULT+";");
						c.op(JitClassFile.DUP);
						c.iconst(3);
						c.putfield(RESULT, "ret", "I");
						c.op(JitClassFile.DUP);
						ldc(c, "");
						c.putfield(RESULT, "theResult", "L"+STR+";");
						c.op(JitClassFile.ARETURN);
					}
					else{
						Plan plan = first=="repeat" || first=="if" ? null : plan(w);
						if(plan!=null && plan.argTemps!=null) plan = null; //(its interpreter is runInlineBranch: no arguments given)
						//an error of a global is the one of a line of its own (runInlineBranch)
						if(plan!=null && plan.kind!=Kind.GLOBAL){
							fastStatements++;
							inlineBranch = branchConstant(line, branch);
							fast(plan, slow);
							inlineBranch = -1;
							if(plan.kind==Kind.RETURN) c.op(JitClassFile.ARETURN);
							else{
								if(plan.kind!=Kind.COMMAND) done();
								c.jump(JitClassFile.GOTO, next);
							}
						}
					}
				}
				c.bind(slow);
				int constant = branchConstant(line, branch);
				slowStatements++;
				c.var(JitClassFile.ALOAD, F);
				c.iconst(line);
				c.iconst(constant);
				c.invokestatic(RT, "inline", "(L"+FRAME+";II)L"+RESULT+";");
				c.var(JitClassFile.ASTORE, R);
				c.bind(next);
			}

			/** Goes to taken or skipped by the value of the expression text, as conditionIsTrue(Evalution(text)). */
			private void condition(int line, String text, String context, JitClassFile.Label taken, JitClassFile.Label skipped) throws Reject {
				Expression e = expression(text);
				JitClassFile.Label generic = c.label();
				if(e!=null){
					//again and again for repeat while, and after an else if the conditions before it may have run handlers
					c.var(JitClassFile.ALOAD, F);
					c.invokestatic(RT, "slow", "(L"+FRAME+";)Z");
					c.jump(JitClassFile.IFNE, generic);
					room(e);
					steps(e, generic);
					if(e.node.truthByNumbers() && e.node.registers()<=NUMBER_REGISTERS){
						JitClassFile.Label strings = c.label();
						e.node.emitTruth(Gen.this, c, strings, 0);
						if(!e.steps.isEmpty()) noCalls();
						c.var(JitClassFile.ILOAD, kind(0));
						c.jump(JitClassFile.IFNE, taken);
						c.jump(JitClassFile.GOTO, skipped);
						c.bind(strings);
					}
					textOperand(e.node).emit(Gen.this, c);
					c.invokestatic(RT, "truth", "(L"+STR+";)I");
					c.var(JitClassFile.ISTORE, T);
					c.var(JitClassFile.ILOAD, T);
					c.jump(JitClassFile.IFLT, generic);
					if(!e.steps.isEmpty()) noCalls();
					c.var(JitClassFile.ILOAD, T);
					c.jump(JitClassFile.IFNE, taken);
					c.jump(JitClassFile.GOTO, skipped);
				}
				c.bind(generic);
				c.var(JitClassFile.ALOAD, F);
				c.iconst(line);
				ldc(c, text);
				ldc(c, context);
				c.invokestatic(RT, "cond", "(L"+FRAME+";IL"+STR+";L"+STR+";)Z");
				c.jump(JitClassFile.IFNE, taken);
				c.jump(JitClassFile.GOTO, skipped);
			}

			/** V = the value of the expression text, as Evalution(text). */
			private void valueOf(int line, String text) throws Reject {
				Expression e = expression(text);
				JitClassFile.Label ok = c.label(), generic = c.label();
				if(e!=null){
					room(e);
					steps(e, generic);
					valueInV(textOperand(e.node), generic);
					if(!e.steps.isEmpty()) noCalls();
					c.jump(JitClassFile.GOTO, ok);
				}
				c.bind(generic);
				c.var(JitClassFile.ALOAD, F);
				c.iconst(line);
				ldc(c, text);
				c.invokestatic(RT, "eval", "(L"+FRAME+";IL"+STR+";)L"+STR+";");
				c.var(JitClassFile.ASTORE, V);
				c.bind(ok);
			}

			// ---- repeat

			/** Goes on from the Frame's count (TTalk.compiledCount): nothing of it may start again now */
			private void goOn(){
				c.var(JitClassFile.ALOAD, F);
				c.getfield(FRAME, "loopFrom", "I");
				c.var(JitClassFile.ISTORE, A);
				c.var(JitClassFile.ALOAD, F);
				c.getfield(FRAME, "loopTo", "I");
				c.var(JitClassFile.ISTORE, B);
			}

			private int repeat(int line, Words w) throws Reject {
				marks(line, line);
				if(line!=goesOnAt) controlLine(line);
				int endRepeat;
				try{ endRepeat = TTalk.findEndRepeat(object, script, line, end); }
				catch(xTalkException e){
					if(line==goesOnAt) throw new Reject("repeat");
					bailToInterpreter(line);
					return line;
				}
				marks(line, endRepeat);
				int size = w.size();
				ArrayList<String> s = w.words;
				JitClassFile.Label loop = c.label(), exit = c.label(), after = c.label();
				boolean each = size>=6 && s.get(1).equalsIgnoreCase("for") && s.get(2).equalsIgnoreCase("each");
				boolean with = size>1 && s.get(1).equalsIgnoreCase("with");
				if((aot || TalkWasm.backend!=null) && line!=goesOnAt && !each && (!with || withShape(s))){
					//the web player's Wasm loops first (wasmLoop): the whole repeat in the interpreter, which hands it to TalkWasmLoops
					JitClassFile.Label compiledLoop = c.label();
					c.var(JitClassFile.ALOAD, F);
					c.iconst(line);
					c.invokestatic(RT, "wasmLoop", "(L"+FRAME+";I)Z");
					c.jump(JitClassFile.IFEQ, compiledLoop);
					c.var(JitClassFile.ALOAD, F);
					c.iconst(line);
					c.iconst(endRepeat);
					c.invokestatic(RT, "rest", "(L"+FRAME+";II)L"+RESULT+";");
					c.var(JitClassFile.ASTORE, R);
					endOnRet(true);
					c.jump(JitClassFile.GOTO, after);
					c.bind(compiledLoop);
				}
				if(line==goesOnAt && (size<=1 || s.get(1).startsWith("--") || s.get(1).equalsIgnoreCase("forever") || s.get(1).equalsIgnoreCase("while") || s.get(1).equalsIgnoreCase("until")))
					throw new Reject("no count");
				if(size<=1 || s.get(1).startsWith("--") || s.get(1).equalsIgnoreCase("forever")){
					c.bind(loop);
					loopBody(line+1, endRepeat-1, exit);
					c.jump(JitClassFile.GOTO, loop);
				}
				else if(size>=6 && s.get(1).equalsIgnoreCase("for") && s.get(2).equalsIgnoreCase("each")){
					if(line==goesOnAt) throw new Reject("no count");
					if(!repeatEach(line, w, endRepeat, loop, exit)){
						bailToInterpreter(line);
						return line;
					}
				}
				else if(s.get(1).equalsIgnoreCase("with")){
					if(!repeatWith(line, w, endRepeat, loop, exit)){
						if(line==goesOnAt) throw new Reject("repeat with");
						bailToInterpreter(line);
						return line;
					}
				}
				else if(s.get(1).equalsIgnoreCase("while") || s.get(1).equalsIgnoreCase("until")){
					boolean until = s.get(1).equalsIgnoreCase("until");
					String prm = conditionText(w, 2);
					JitClassFile.Label run = c.label();
					c.bind(loop);
					//the end of the loop when the condition says so: Result stays as it is
					condition(line, prm, until ? "repeat until" : "repeat while", until ? exit : run, until ? run : exit);
					c.bind(run);
					loopBody(line+1, endRepeat-1, exit);
					c.jump(JitClassFile.GOTO, loop);
				}
				else{
					int next = 1;
					if(s.get(next).equalsIgnoreCase("for")) next++;
					StringBuilder prm = new StringBuilder();
					while(next<size && !s.get(next).startsWith("--") && !s.get(next).equalsIgnoreCase("times")){
						prm.append(' ').append(w.types.get(next)==TTalk.wordType.STRING ? "\""+s.get(next)+"\"" : s.get(next));
						next++;
					}
					if(line==goesOnAt) goOn();
					else{
						valueOf(line, prm.toString());
						c.var(JitClassFile.ALOAD, V);
						c.invokestatic(RT, "times", "(L"+STR+";)I");
						c.var(JitClassFile.ISTORE, B);
						c.op(JitClassFile.ICONST_0);
						c.var(JitClassFile.ISTORE, A);
					}
					c.bind(loop);
					c.var(JitClassFile.ILOAD, A);
					c.var(JitClassFile.ILOAD, B);
					c.jump(JitClassFile.IF_ICMPGE, exit);
					loopBody(line+1, endRepeat-1, exit);
					c.iinc(A, 1);
					c.jump(JitClassFile.GOTO, loop);
				}
				c.bind(exit);
				//as the end of the repeat in doScriptLines
				JitClassFile.Label go = c.label(), leave = c.label();
				c.var(JitClassFile.ALOAD, R);
				c.getfield(RESULT, "ret", "I");
				c.var(JitClassFile.ISTORE, T);
				c.var(JitClassFile.ILOAD, T);
				c.iconst(-1);
				c.jump(JitClassFile.IF_ICMPEQ, leave);
				c.var(JitClassFile.ILOAD, T);
				c.iconst(1);
				c.jump(JitClassFile.IF_ICMPEQ, leave);
				c.var(JitClassFile.ILOAD, T);
				c.iconst(3);
				c.jump(JitClassFile.IF_ICMPNE, go);
				c.bind(leave);
				c.var(JitClassFile.ALOAD, R);
				c.op(JitClassFile.ARETURN);
				c.bind(go);
				c.var(JitClassFile.ALOAD, R);
				c.op(JitClassFile.ICONST_0);
				c.putfield(RESULT, "ret", "I");
				c.bind(after);
				return endRepeat+1;
			}

			/** Runs the loop's body once; at a ret that ends the loop, to exit */
			private void loopBody(int first, int last, JitClassFile.Label exit) throws Reject {
				c.var(JitClassFile.ALOAD, F);
				c.invokestatic(RT, "tick", "(L"+FRAME+";)V");
				callBlock(first, last);
				JitClassFile.Label go = c.label();
				c.var(JitClassFile.ALOAD, R);
				c.getfield(RESULT, "ret", "I");
				c.var(JitClassFile.ISTORE, T);
				c.var(JitClassFile.ILOAD, T);
				c.jump(JitClassFile.IFEQ, go);
				c.var(JitClassFile.ILOAD, T);
				c.iconst(4);
				c.jump(JitClassFile.IF_ICMPNE, exit);
				c.var(JitClassFile.ALOAD, R);
				c.op(JitClassFile.ICONST_0);
				c.putfield(RESULT, "ret", "I");
				c.bind(go);
			}

			private String conditionText(Words w, int next){
				StringBuilder prm = new StringBuilder();
				for(; next<w.size() && !w.get(next).startsWith("--"); next++)
					prm.append(' ').append(w.types.get(next)==TTalk.wordType.STRING ? "\""+w.get(next)+"\"" : w.get(next));
				return prm.toString();
			}

			/** repeat with's words as repeatWith takes them (it gives up before it writes any code otherwise) */
			private boolean withShape(ArrayList<String> s){
				if(s.size()<7 || !s.get(3).equals("=")) return false;
				int separator = -1;
				boolean down = false;
				for(int next=4; next<s.size(); next++){
					if(s.get(next).equalsIgnoreCase("to")){ separator = next; break; }
					if(s.get(next).equalsIgnoreCase("down") && next+1<s.size() && s.get(next+1).equalsIgnoreCase("to")){ down = true; separator = next; break; }
				}
				return separator>4 && separator+(down ? 2 : 1)<s.size() && !s.get(2).isEmpty();
			}

			/**
			 * repeat for each line|word|item|char|key x in expr, as the interpreter's (doScriptLines): the text is evaluated once
			 * (combine of the same words), split by TTalk.eachChunks (or the array's keys) with the itemDelimiter of then, and
			 * each chunk put into x (setVariable) before each pass. false: the interpreter's form is another one.
			 */
			private boolean repeatEach(int line, Words w, int endRepeat, JitClassFile.Label loop, JitClassFile.Label exit) throws Reject {
				ArrayList<String> s = w.words;
				if(s.size()<7 || w.types.get(4)==TTalk.wordType.STRING) return false;
				String kind = s.get(3).toLowerCase(java.util.Locale.ROOT), name = s.get(4);
				boolean key = kind.equals("key");
				if(!key && !TTalk.isEachChunkKind(kind)) return false;
				if(!(s.get(5).equalsIgnoreCase("in") || s.get(5).equalsIgnoreCase("of"))) return false;
				if(name.equalsIgnoreCase("in") || name.equalsIgnoreCase("of") || !plainVariable(name) || !name.equals(name.toLowerCase(java.util.Locale.ROOT))) return false;
				for(int i=0; i<name.length(); i++){
					char ch = name.charAt(i);
					if(!(ch>='a' && ch<='z' || ch>='0' && ch<='9' || ch=='_')) return false;
				}
				try{ TTalk.checkVariableName(name); }catch(xTalkException e){ return false; }
				int last = TTalk.expressionEnd(s, w.types);
				if(last<=6) return false;
				valueOf(line, TTalk.combine(6, last, s, w.types));
				c.var(JitClassFile.ALOAD, F);
				c.iconst(line);
				ldc(c, key ? "key" : kind);
				c.var(JitClassFile.ALOAD, V);
				c.invokestatic(RT, "eachStart", "(L"+FRAME+";IL"+STR+";L"+STR+";)I");
				c.var(JitClassFile.ISTORE, B);
				c.op(JitClassFile.ICONST_0);
				c.var(JitClassFile.ISTORE, A);
				int variable = sc.variable(name);
				c.bind(loop);
				c.var(JitClassFile.ILOAD, A);
				c.var(JitClassFile.ILOAD, B);
				c.jump(JitClassFile.IF_ICMPGE, exit);
				c.var(JitClassFile.ALOAD, F);
				c.iconst(line);
				c.var(JitClassFile.ILOAD, A);
				c.iconst(variable);
				c.invokestatic(RT, "eachSet", "(L"+FRAME+";III)V");
				loopBody(line+1, endRepeat-1, exit);
				c.iinc(A, 1);
				c.jump(JitClassFile.GOTO, loop);
				return true;
			}

			private boolean repeatWith(int line, Words w, int endRepeat, JitClassFile.Label loop, JitClassFile.Label exit) throws Reject {
				ArrayList<String> s = w.words;
				if(s.size()<7 || !s.get(3).equals("=")) return false;
				boolean down = false;
				int separator = -1;
				for(int next=4; next<s.size(); next++){
					if(s.get(next).equalsIgnoreCase("to")){ separator = next; break; }
					if(s.get(next).equalsIgnoreCase("down") && next+1<s.size() && s.get(next+1).equalsIgnoreCase("to")){
						down = true;
						separator = next;
						break;
					}
				}
				if(separator<=4) return false;
				int rangeEndStart = separator+(down ? 2 : 1);
				if(rangeEndStart>=s.size()) return false;
				String name = s.get(2);
				if(name.isEmpty()) return false;
				if(line==goesOnAt) goOn();
				else{
					valueOf(line, TTalk.combine(4, separator, s, w.types));
					//both bounds are evaluated before they are read
					c.var(JitClassFile.ALOAD, V);
					c.var(JitClassFile.ASTORE, V2);
					valueOf(line, TTalk.combine(rangeEndStart, s.size(), s, w.types));
					c.var(JitClassFile.ALOAD, V2);
					c.invokestatic(RT, "bound", "(L"+STR+";)I");
					c.var(JitClassFile.ISTORE, A);
					c.var(JitClassFile.ALOAD, V);
					c.invokestatic(RT, "bound", "(L"+STR+";)I");
					c.var(JitClassFile.ISTORE, B);
				}
				int variable = sc.variable(name);
				c.bind(loop);
				c.var(JitClassFile.ILOAD, A);
				c.var(JitClassFile.ILOAD, B);
				c.jump(down ? JitClassFile.IF_ICMPLT : JitClassFile.IF_ICMPGT, exit);
				c.var(JitClassFile.ALOAD, F);
				c.iconst(variable);
				c.var(JitClassFile.ILOAD, A);
				c.invokestatic(RT, "counter", "(L"+FRAME+";II)V");
				loopBody(line+1, endRepeat-1, exit);
				c.iinc(A, down ? -1 : 1);
				c.jump(JitClassFile.GOTO, loop);
				return true;
			}
		}

		// ---- reading statements

		/** How to make a constant of these words again (Aot.make) */
		private static String[] recipe(Words w){
			if(w.variables==null) return new String[]{"W", w.isCmd ? "1" : "0", w.text};
			ArrayList<String> recipe = new ArrayList<String>(java.util.List.of("V", w.isCmd ? "1" : "0", w.text));
			recipe.addAll(w.variables);
			return recipe.toArray(new String[0]);
		}

		/** The words of the line as the interpreter has them, or would have them; null: not known. */
		@SuppressWarnings("unchecked")
		private Words lineWords(int line){
			OObject code = aot ? null : TTalk.codeOf(object, script);
			if(code!=null && code.stringList!=null && line<code.stringList.length && code.stringList[line]!=null)
				return new Words(code.stringList[line], code.typeList[line]);
			if(aot){
				//a line whose first reading declares a function's or property's name (put … into value), or whose words depend on
				//whether such a name is a variable yet (char 1 of value): compiled, but run compiled only once the interpreter has read
				//it with these words (TalkJit.readAs), as the JIT compiles such a line only from the interpreter's words
				String text = script.get(line);
				boolean declares = makesFunctionVariable(text);
				Words w = aotTokens(text, true, true);
				if(w==null) return null;
				w.unsure = unsure(text);
				if((declares || w.dependent) && !matchLines.containsKey(line)){
					matchLines.put(line, constant(w, recipe(w)));
				}
				return w;
			}
			if(makesFunctionVariable(script.get(line))) return null;
			Words w = tokens(script.get(line), true);
			if(w!=null) w.unsure = unsure(script.get(line));
			return w;
		}

		/** Ahead of time: lines compiled code runs only once the interpreter has read them as these words, by line: the constant
		 *  of the words (TalkJit.readAs); before, the rest of the block is the interpreter's (an entry at such a line: all of it) */
		final java.util.HashMap<Integer,Integer> matchLines = new java.util.HashMap<Integer,Integer>();

		/** Ahead of time: the words a line of the handler being compiled can make variables (its parameters, it, globals, what
		 *  fullresolution declares as it reads each line, again with those until nothing is added); a variable made by do is no
		 *  declaration. A handler's variables are its own (TTalk.lexicalScope: from its on or function line to the next one), so
		 *  a word another handler of the script uses as a variable (id, ln, part…) does not stop this one's lines being read
		 *  (show shape id n); the lines before the first handler count for every handler. */
		private final java.util.HashMap<Integer,TreeSet<String>> declarable = new java.util.HashMap<Integer,TreeSet<String>>();
		/** a line of the block being compiled (blockMethod, entryMethod): its handler's variables are the ones that count */
		private int scopeLine = -1;
		/** The handler scopeLine is in: its first line (-1: the whole script instead), its lines from, to; and where the script's
		 *  own lines before its handlers end */
		private int[] scope(){
			int first = 0, last = script.size(), key = -1;
			if(scopeLine>=0 && scopeLine<script.size()){
				first = scopeLine;
				while(first>0 && !startsHandler(script.get(first))) first--;
				if(startsHandler(script.get(first))){
					key = first;
					last = first+1;
					while(last<script.size() && !startsHandler(script.get(last))) last++;
				}else first = 0; // (before every handler: the whole script, as before)
			}
			int head = 0;
			if(key>=0) while(head<script.size() && !startsHandler(script.get(head))) head++;
			return new int[]{key, first, last, head};
		}
		private TreeSet<String> declarable(){
			int[] scope = scope();
			TreeSet<String> cached = declarable.get(scope[0]);
			if(cached!=null) return cached;
			ArrayList<String> lines = new ArrayList<String>(script.subList(0, scope[3])); // the script's own lines before its handlers
			lines.addAll(script.subList(scope[1], scope[2]));
			TreeSet<String> set = new TreeSet<String>();
			set.add("it");
			for(String line : lines){
				String[] w = TTalk.splitScriptWords(line);
				//(the name of a handler is no variable: its parameters are)
				if(w.length>0 && DECLARING_LINES.contains(w[0].toLowerCase(Locale.ROOT)))
					for(int i=w[0].equalsIgnoreCase("global") ? 1 : 2; i<w.length; i++) for(String name : w[i].split(",")) if(!name.isEmpty() && !name.startsWith("--")) set.add(name.toLowerCase(Locale.ROOT));
			}
			for(int pass=0; pass<4; pass++){
				int before = set.size();
				for(String line : lines){
					TreeSet<String> s = new TreeSet<String>(set);
					TTalk.fullresolution(line, new ArrayList<String>(), new ArrayList<TTalk.wordType>(), s, true);
					set.addAll(s);
				}
				if(set.size()==before) break;
			}
			declarable.put(scope[0], set);
			return set;
		}

		/**
		 * The constants' names the handler being compiled seems to have as variables (see constantsPlain): true, a parameter or a
		 * local or constant of the script, which is one on every line; false, a line of the handler makes it one (put 5 into one),
		 * so the lines read before that have the constant. TTalk.fullresolution does not tell: put 5 into one has the constant's word
		 * until one is a variable. Only a guess of what will be read, for the code to be the fast one: it asks when it runs.
		 */
		private final java.util.HashMap<Integer,HashMap<String,Boolean>> constantNames = new java.util.HashMap<Integer,HashMap<String,Boolean>>();
		private HashMap<String,Boolean> constantNames(){
			int[] scope = scope();
			HashMap<String,Boolean> names = constantNames.get(scope[0]);
			if(names!=null) return names;
			constantNames.put(scope[0], names = new HashMap<String,Boolean>());
			OObject code = TTalk.codeOf(object, script);
			if(code!=null && code.scriptList==script){
				TTalk.ScriptState state = TTalk.scriptState(code);
				for(String n : state.locals) if(constantBit(n)!=0) names.put(n, true);
				for(String n : state.constants.keySet()) if(constantBit(n)!=0) names.put(n, true);
			}
			for(int i=scope[1]; i<scope[2]; i++) constantNames(script.get(i), names);
			return names;
		}
		private static void constantNames(String line, HashMap<String,Boolean> names){
			if(startsHandler(line)){
				ArrayList<String> words = new ArrayList<String>();
				ArrayList<TTalk.wordType> types = new ArrayList<TTalk.wordType>();
				TTalk.fullresolution(line, words, types, new TreeSet<String>(), true);
				for(int i=0; i<words.size(); i++)
					if(types.get(i)==TTalk.wordType.VARIABLE && constantBit(words.get(i))!=0) names.putIfAbsent(words.get(i), true);
				return;
			}
			String text = TTalk.withoutComment(line).toLowerCase(Locale.ROOT);
			String[] w = NON_WORD.split(text.strip());
			if(w.length==0) return; //(a line of signs only)
			int first = w.length>1 && w[0].isEmpty() ? 1 : 0;
			if(w[first].equals("local") || w[first].equals("constant") || w[first].equals("global")){
				for(String part : text.substring(text.indexOf(w[first])+w[first].length()).split(",")){ //local up, down = 3
					String[] name = NON_WORD.split(part.strip());
					if(name.length>0 && constantBit(name[0])!=0) names.put(name[0], false);
				}
				return;
			}
			//the word after into, before, after, of there (char 1 of one), the to or from of add and subtract, multiply one by, repeat
			//with one, repeat for each item one. In a quoted text it is a variable only through do (put "back to one" into x)
			if(!java.util.Arrays.asList(w).contains("do")) w = NON_WORD.split(QUOTED.matcher(text).replaceAll(" \" ").strip());
			String verb = "";
			boolean destination = false;
			for(int i=0; i+1<w.length; i++){
				int at = -1;
				switch(w[i]){
				case "then": case "else": case "put": destination = false; verb = ""; break;
				case "add": case "subtract": case "repeat": destination = false; verb = w[i]; break;
				case "multiply": case "divide": at = i+1; break;
				case "into": case "before": case "after": destination = true; at = i+1; break;
				case "of": if(destination) at = i+1; break;
				case "to": if(verb.equals("add")){ destination = true; at = i+1; } break;
				case "from": if(verb.equals("subtract")){ destination = true; at = i+1; } break;
				case "with": if(verb.equals("repeat")) at = i+1; break;
				case "each": if(verb.equals("repeat")) at = i+2; break;
				default:
				}
				if(at>=0 && at<w.length && constantBit(w[at])!=0) names.put(w[at], false);
			}
		}
		private static final java.util.regex.Pattern QUOTED = java.util.regex.Pattern.compile("\"[^\"]*\"?");

		/** The words of the text to read as variables though a constant has the name: the interpreter's when the handler has them so */
		private TreeSet<String> namedLikeConstants(String text, boolean isCmd){
			TreeSet<String> set = new TreeSet<String>();
			for(String c : TTalk.variableCandidates(text, isCmd))
				if(constantBit(c)!=0 && (known.contains(c) || constantNames().containsKey(c))) set.add(c);
			return set;
		}

		/** Whether a line not read yet has a word that is a constant or a variable by when it is read first (Words.unsure) */
		private boolean unsure(String text){
			for(String c : namedLikeConstants(text, true)) if(constantNames().get(c)!=Boolean.TRUE) return true;
			return false;
		}

		/** TTalk.startsHandler's rule */
		private static boolean startsHandler(String line){
			String text = line.trim().toLowerCase(Locale.ROOT);
			return text.startsWith("on ") || text.startsWith("function ");
		}

		/**
		 * The first reading of a line adds the words it takes for variables to the handler's set (fullresolution), and the next lines
		 * read depend on that: after put 5 into random, random of 3 is no call. Compiled code does not read lines.
		 * For plain names that changes nothing, so only a line that makes a function's or property's name a variable, or a word
		 * of the language, goes to the interpreter when it has never run.
		 */
		private boolean makesFunctionVariable(String text){
			TreeSet<String> set = new TreeSet<String>(known);
			TTalk.fullresolution(text, new ArrayList<String>(), new ArrayList<TTalk.wordType>(), set, true);
			set.removeAll(known);
			for(String word : set){
				if(!plainVariable(word) || TTalk.funcSet.contains(word) || TTalk.propertySet.contains(word)) return true;
			}
			return false;
		}

		/** The words of a text not yet run. A word that is a variable or not by what the handler has declared so far: the
		 *  same either way, or the text is left alone. */
		private Words tokens(String text, boolean isCmd){
			if(aot) return aotTokens(text, isCmd);
			Words a = new Words(new ArrayList<String>(), new ArrayList<TTalk.wordType>());
			Words b = new Words(new ArrayList<String>(), new ArrayList<TTalk.wordType>());
			//(a word named like a constant: the code finds out when it runs, constantsPlain)
			TreeSet<String> named = namedLikeConstants(text, isCmd), all = new TreeSet<String>(known);
			all.addAll(named);
			TTalk.fullresolution(text, a.words, a.types, all, isCmd);
			TTalk.fullresolution(text, b.words, b.types, new TreeSet<String>(named), isCmd);
			if(a.size()!=b.size()) return null;
			for(int i=0; i<a.size(); i++){
				if(!a.get(i).equals(b.get(i))) return null;
				TTalk.wordType p = a.types.get(i), q = b.types.get(i);
				if(p!=q && !((p==TTalk.wordType.X || p==TTalk.wordType.VARIABLE) && (q==TTalk.wordType.X || q==TTalk.wordType.VARIABLE))) return null;
			}
			return a;
		}

		/**
		 * Words that read the same whichever of the words the tokenizer asks about are variables when the line is read, up to X
		 * and VARIABLE (compiled code finds out which a word is when it runs, as the interpreter does). A word counts only if a
		 * line of the script can declare it (ScriptCode.neverDeclared: after into, to, from…, a parameter, a global), the JIT's
		 * own rule for words it has not seen as variables (into, mod or put would read the line differently, but only a line that
		 * declares them makes them variables). With few such words every combination is read; with more, each word alone, all
		 * of them and all but one, with every combination of the declared function and property names.
		 */
		private static final int MAX_CANDIDATES = 8, MAX_DECLARED_NAMES = 6, MAX_PLAIN = 40;
		private Words aotTokens(String text, boolean isCmd){ return aotTokens(text, isCmd, false); }

		/** aotTokens; a whole line (dependentToo) whose words depend on a declared name being a variable gives them as read with all
		 *  such names variables (Words.variables), which the interpreter must have read too (lineWords, TalkJit.readAs) */
		private Words aotTokens(String text, boolean isCmd, boolean dependentToo){
			TreeSet<String> constantNamed = namedLikeConstants(text, isCmd); //(variables in every reading: the code asks when it runs)
			Words none = words(text, isCmd, constantNamed);
			ArrayList<String> plain = new ArrayList<String>(), named = new ArrayList<String>();
			TreeSet<String> declared = declarable();
			for(String c : TTalk.variableCandidates(text, isCmd)){
				if(!declared.contains(c.toLowerCase(Locale.ROOT)) || constantBit(c)!=0) continue;
				if(TTalk.funcSet.contains(c) || TTalk.propertySet.contains(c)) named.add(c);
				else plain.add(c);
			}
			if(named.size()>MAX_DECLARED_NAMES || plain.size()>MAX_PLAIN){ aotTrace(text, "too many words that may be variables"); return null; }
			ArrayList<TreeSet<String>> plainSets = new ArrayList<TreeSet<String>>();
			if(plain.size()+named.size()<=MAX_CANDIDATES){
				for(int mask=0; mask<(1<<plain.size()); mask++){
					TreeSet<String> set = new TreeSet<String>();
					for(int k=0; k<plain.size(); k++) if((mask&(1<<k))!=0) set.add(plain.get(k));
					plainSets.add(set);
				}
			}else{
				plainSets.add(new TreeSet<String>());
				plainSets.add(new TreeSet<String>(plain));
				for(String p : plain){
					TreeSet<String> one = new TreeSet<String>(), others = new TreeSet<String>(plain);
					one.add(p);
					others.remove(p);
					plainSets.add(one);
					plainSets.add(others);
				}
			}
			for(int mask=0; mask<(1<<named.size()); mask++){
				for(TreeSet<String> p : plainSets){
					if(mask==0 && p.isEmpty()) continue;
					TreeSet<String> set = new TreeSet<String>(p);
					for(int k=0; k<named.size(); k++) if((mask&(1<<k))!=0) set.add(named.get(k));
					set.addAll(constantNamed);
					Words a = new Words(new ArrayList<String>(), new ArrayList<TTalk.wordType>());
					TTalk.fullresolution(text, a.words, a.types, set, isCmd);
					boolean same = a.size()==none.size();
					for(int i=0; same && i<a.size(); i++){
						TTalk.wordType x = a.types.get(i), y = none.types.get(i);
						same = a.get(i).equals(none.get(i)) && (x==y || (x==TTalk.wordType.X || x==TTalk.wordType.VARIABLE) && (y==TTalk.wordType.X || y==TTalk.wordType.VARIABLE));
					}
					if(!same){
						if(dependentToo){
							TreeSet<String> all = new TreeSet<String>(plain);
							all.addAll(named);
							all.addAll(constantNamed);
							Words v = new Words(new ArrayList<String>(), new ArrayList<TTalk.wordType>());
							TTalk.fullresolution(text, v.words, v.types, new TreeSet<String>(all), isCmd);
							v.text = text;
							v.isCmd = isCmd;
							v.variables = all;
							v.dependent = true;
							prints.put((isCmd ? "1" : "0")+text, tokenPrint(text, isCmd));
							return v;
						}
						aotTrace(text, "reads differently when "+set+" are variables");
						return null;
					}
				}
			}
			prints.put((isCmd ? "1" : "0")+text, tokenPrint(text, isCmd));
			return none;
		}

		private static void aotTrace(String text, String why){ if(TRACE) System.err.println("[talk aot] not read: "+text.trim()+" ("+why+")"); }

		/** The tree of a whole expression text, or null */
		private Expression expression(String text){
			try{
				Words w = tokens(text, false);
				if(w==null || w.size()==0) return null;
				Expression e = new Sim(sc, w.words, w.typeArray(), object).expression(0, w.size()-1);
				return e.depth()>MAX_EXPRESSION_DEPTH ? null : e;
			}catch(Reject e){
				if(TRACE) System.err.println("[talk jit] left to the interpreter: "+text+" ("+e.getMessage()+")");
				return null;
			}
		}

		/** The fast form of a statement, or null */
		private Plan plan(Words w){
			Plan plan = readPlan(w);
			if(plan==null || plan.value.depth()>MAX_EXPRESSION_DEPTH) return null;
			if(plan.first!=null && plan.first.depth()+(plan.last==null ? 0 : plan.last.depth())>MAX_EXPRESSION_DEPTH) return null;
			return plan;
		}

		private Plan readPlan(Words w){
			try{
				String first = w.get(0);
				int last = w.size()-1;
				if(w.types.get(last)!=TTalk.wordType.STRING && w.get(last).equalsIgnoreCase("else")) return null;
				if(first=="put") return planPut(w);
				if(first=="return") return w.size()>=2 ? new Plan(Kind.RETURN, -1, -1, new Sim(sc, w.words, w.typeArray(), object).expression(1, w.size()-1)) : null;
				if(first=="get") return planGet(w);
				if(first=="add" || first=="subtract") return planAddSubtract(w, first=="add");
				if(first=="multiply" || first=="divide") return planMultiplyDivide(w, first=="multiply");
				if(first=="global") return planGlobal(w);
				if(first=="set") return planSetShape(w);
				return planCommand(w);
			}catch(Reject e){
				if(TRACE) System.err.println("[talk jit] left to the interpreter: "+w.words+" ("+e.getMessage()+")");
				return null;
			}
		}

		private Plan planGlobal(Words w) throws Reject {
			ArrayList<String> names = new ArrayList<String>();
			for(int i=1; i<w.size(); i++){
				String word = w.get(i);
				if(word.equals(",") && w.types.get(i)!=TTalk.wordType.STRING) continue;
				if(w.types.get(i)==TTalk.wordType.STRING || !plainVariable(word) || word.equalsIgnoreCase("me")) return null;
				if(!word.equals(word.toLowerCase(java.util.Locale.ROOT))) return null; //(RT.declare relies on it)
				names.add(word);
			}
			Plan plan = new Plan(Kind.GLOBAL, -1, -1, new Expression(new Lit("", false), new ArrayList<Step>(), false, new ArrayList<String>()));
			plan.names = names.toArray(new String[0]);
			return plan;
		}

		/**
		 * set [the] property of [card|bg] shape id expression to value[, value…]: a game's sprites moved each frame (set the loc
		 * of shape id gcSpr[i] to sx,sy). The id and the values are computed here; TalkJit.setShape does the rest of what the set
		 * branch of the interpreter does (TTalk.compiledSetShape), or gives the statement to the interpreter when anything is
		 * unusual (a set handler on the path, no such shape), so its expressions must have no calls (they may run twice).
		 * Command's name is SET_SHAPE; the arguments: the id, then the values.
		 */
		private Plan planSetShape(Words w) throws Reject {
			ArrayList<String> s = w.words;
			TTalk.wordType[] t = w.typeArray();
			int n = s.size(), i = 1;
			for(int k=0; k<n; k++) if(t[k]==TTalk.wordType.STRING && k<4) return null;
			if(i<n && s.get(i).equalsIgnoreCase("the")) i++;
			if(i>=n) return null;
			String property = s.get(i).toLowerCase(Locale.ROOT);
			if(!SET_SHAPE_PROPERTIES.contains(property)) return null;
			i++;
			if(i>=n || !s.get(i).equalsIgnoreCase("of")) return null;
			int at = ++i;
			if(i<n && SET_SHAPE_OWNERS.contains(s.get(i).toLowerCase(Locale.ROOT))) i++;
			if(i+2>=n || !s.get(i).equalsIgnoreCase("shape") || !s.get(i+1).equalsIgnoreCase("id")) return null;
			int idWord = i+1, from = i+2, to = -1, nest = 0;
			for(int k=from; k<n; k++){
				if(t[k]==TTalk.wordType.LFUNC || t[k]==TTalk.wordType.LBRACKET || t[k]==TTalk.wordType.LCOLLECTION) nest++;
				else if(t[k]==TTalk.wordType.RFUNC || t[k]==TTalk.wordType.RBRACKET || t[k]==TTalk.wordType.RCOLLECTION) nest--;
				else if(nest==0 && t[k]!=TTalk.wordType.STRING && s.get(k).equalsIgnoreCase("to")){ if(to>=0) return null; to = k; }
			}
			if(to<=from || to==n-1) return null;
			Sim sim = new Sim(sc, s, t, object);
			if(sim.ordered) return null;
			ArrayList<Node> args = new ArrayList<Node>();
			args.add(sim.eval(from, to-1));
			nest = 0;
			int start = to+1;
			for(int k=to+1; k<=n; k++){
				if(k<n && (t[k]==TTalk.wordType.LFUNC || t[k]==TTalk.wordType.LBRACKET || t[k]==TTalk.wordType.LCOLLECTION)) nest++;
				if(k<n && (t[k]==TTalk.wordType.RFUNC || t[k]==TTalk.wordType.RBRACKET || t[k]==TTalk.wordType.RCOLLECTION)) nest--;
				if(k<n && (t[k]!=TTalk.wordType.COMMA || nest!=0)) continue;
				if(k==n && args.size()>1 && !SET_SHAPE_POINTS.contains(property)) return null;
				if(k<n && !SET_SHAPE_POINTS.contains(property)) return null; // (a comma only between a point's items)
				if(start>k-1 || args.size()>8) return null;
				args.add(sim.eval(start, k-1));
				start = k+1;
			}
			if(!sim.steps.isEmpty()) return null;
			if(at<0 || idWord<at) return null;
			return new Plan(Kind.COMMAND, -1, -1, new Expression(new Command(SET_SHAPE, w, args.toArray(new Node[0]), 0), sim));
		}

		/** A word that can be nothing but a message: it goes up the message path as it is */
		private boolean messageWord(Words w){
			String first = w.get(0);
			TTalk.wordType type = w.types.get(0);
			if(type==TTalk.wordType.STRING || type==TTalk.wordType.CONST || type==TTalk.wordType.OPERATOR) return false;
			return plainVariable(first) && !NO_MESSAGES.contains(first) && !TTalk.commandSet.contains(first) && !TTalk.funcSet.contains(first) && !TTalk.propertySet.contains(first);
		}

		/** word a, b: as CommandExecStatement divides it. Arguments with calls are computed one after the other, each with its
		 *  calls, as the interpreter does (Plan.argTemps). */
		private Plan planCommand(Words w) throws Reject {
			if(!messageWord(w)) return null;
			ArrayList<String> s = w.words;
			TTalk.wordType[] t = w.typeArray();
			if(VERB_STATEMENTS.contains(s.get(0))) return null;
			if(s.size()>1 && t[1]==TTalk.wordType.OPERATOR && !s.get(1).equals("-") && !s.get(1).equals("not")) return null;
			Sim sim = new Sim(sc, s, t, object);
			ArrayList<Node> args = new ArrayList<Node>();
			ArrayList<Temp> temps = sim.ordered ? new ArrayList<Temp>() : null;
			int mask = 0, nest = 0, from = 1;
			for(int i=1; s.size()>1 && i<=s.size(); i++){
				if(i<s.size() && (t[i]==TTalk.wordType.LFUNC || t[i]==TTalk.wordType.LBRACKET)) nest++;
				if(i<s.size() && (t[i]==TTalk.wordType.RBRACKET || t[i]==TTalk.wordType.RFUNC)) nest--;
				if(i<s.size() && (t[i]!=TTalk.wordType.COMMA || nest!=0)) continue;
				if(args.size()>=31) return null;
				Node node;
				if(from>i-1) node = new Lit("", false);
				else{
					node = sim.eval(from, i-1);
					if(strip(node) instanceof CallValue v) v.use = "argument";
					if(node.numeric()) mask |= 1<<args.size();
					if(node instanceof Var v && v.use==LONE) v.use = LONE_ARG;
				}
				if(temps!=null){
					Temp temp = sim.argument(node);
					if(node instanceof Var v && v.use==LONE_ARG){ temp.rawBit = 1<<args.size(); temp.rawCommand = true; }
					temps.add(temp);
					node = temp;
				}
				args.add(node);
				from = i+1;
			}
			Node command = new Command(s.get(0), w, args.toArray(new Node[0]), mask);
			Plan plan = new Plan(Kind.COMMAND, -1, -1, new Expression(command, sim));
			if(temps!=null) plan.argTemps = temps.toArray(new Temp[0]);
			return plan;
		}

		/** A statement that reads its destination: one named like a constant must be a variable already (Expression.constantVariables) */
		private Plan named(Plan plan){
			if(constantBit(sc.names.get(plan.variable))!=0) plan.value.constantVariables.add(plan.variable);
			return plan;
		}

		private boolean destination(Words w, int i){
			TTalk.wordType t = w.types.get(i);
			return (t==TTalk.wordType.X || t==TTalk.wordType.VARIABLE) && plainVariable(w.get(i)) && !TTalk.OBJECT_WORDS.contains(w.get(i));
		}

		private Plan planPut(Words w) throws Reject {
			ArrayList<String> s = w.words;
			TTalk.wordType[] t = w.typeArray();
			if(s.size()<4 || t[1]!=TTalk.wordType.STRING && s.get(1).equalsIgnoreCase("url")) return null;
			int next = 2, depth = 0;
			String direction = null;
			for(; next<s.size(); next++){
				if(t[next]==TTalk.wordType.LBRACKET || t[next]==TTalk.wordType.LFUNC) depth++;
				else if((t[next]==TTalk.wordType.RBRACKET || t[next]==TTalk.wordType.RFUNC) && depth>0) depth--;
				String d = s.get(next);
				if(depth==0 && t[next]!=TTalk.wordType.STRING && (d.equalsIgnoreCase("into") || d.equalsIgnoreCase("before") || d.equalsIgnoreCase("after"))){
					direction = d.toLowerCase(Locale.ROOT);
					break;
				}
			}
			if(direction==null || next<2) return null;
			if(next+2<s.size() && t[next+2]==TTalk.wordType.LCOLLECTION) return planPutIndex(w, t, next, direction);
			if(next!=s.size()-2) return direction.equals("into") ? planPutChunk(w, t, next) : null;
			if(!destination(w, next+1)) return null;
			int variable = sc.variable(s.get(next+1));
			Expression value = new Sim(sc, s, t, object).expression(1, next-1);
			if(direction.equals("into")) return new Plan(Kind.PUT, variable, -1, value);
			return named(new Plan(direction.equals("after") ? Kind.AFTER : Kind.BEFORE, variable, sc.variable("hzputaftervalue"),
				value.with(textOperand(value.node))));
		}

		/** put value into|after|before v[k1] or v[k1][k2] (TTalk.collectionPutCommand on the variable's LiveNode). After and before
		 *  only with keys that are words or variables: the interpreter reads them twice there (the element's text, then where it goes) */
		private Plan planPutIndex(Words w, TTalk.wordType[] t, int into, String direction) throws Reject {
			boolean into0 = direction.equals("into");
			ArrayList<String> s = w.words;
			int dest = into+1, last = s.size()-1;
			if(!destination(w, dest)) return null;
			Sim sim = new Sim(sc, s, t, object);
			//the value first, then the keys, as collectionPutCommand evaluates them (the order of their calls and reads)
			Node raw = sim.eval(1, into-1);
			Node number = into0 && raw.numeric() ? numberRoot(raw) : null;
			CallValue call = into0 && strip(raw) instanceof CallValue v ? v : null;
			Node text = textOperand(raw);
			ArrayList<Node> keys = new ArrayList<Node>();
			int open = dest+1;
			while(open<=last){
				if(t[open]!=TTalk.wordType.LCOLLECTION) return null;
				int close = sim.collectionClose(open, last);
				if(close==open+1) return null;
				Node key = sim.eval(open+1, close-1);
				if(!into0 && !(strip(key) instanceof Lit || strip(key) instanceof Var)) return null;
				keys.add(textOperand(key));
				open = close+1;
			}
			if(keys.isEmpty() || keys.size()>2) return null;
			Plan plan = new Plan(Kind.INDEX, sc.variable(s.get(dest)), -1, new Expression(text, sim));
			plan.first = keys.get(0);
			plan.last = keys.size()>1 ? keys.get(1) : null;
			plan.number = number;
			plan.call = call;
			if(!into0) plan.mode = direction;
			return named(plan);
		}

		/** put value into char|word|item|line n [to m] of variable */
		private Plan planPutChunk(Words w, TTalk.wordType[] t, int into) throws Reject {
			ArrayList<String> s = w.words;
			int chunk = into+1, last = s.size()-1;
			if(t[chunk]!=TTalk.wordType.CHUNK || last-chunk<3 || !destination(w, last) || !s.get(last-1).equals("of")) return null;
			String mode = s.get(chunk);
			if(mode!="char" && mode!="character" && mode!="item" && mode!="word" && mode!="line") return null;
			int to = -1;
			for(int k=chunk+1; k<last-1; k++){
				String word = s.get(k);
				if(word.equalsIgnoreCase("of") || word.equalsIgnoreCase("any") || t[k]==TTalk.wordType.CHUNK) return null;
				if(word.equalsIgnoreCase("to")){
					if(to>=0 || t[k]==TTalk.wordType.STRING) return null;
					to = k;
				}
			}
			Sim value = new Sim(sc, s, t, object), number = new Sim(sc, s, t, object);
			if(value.ordered || number.ordered) return null;
			Node first = number.eval(chunk+1, (to>=0 ? to : last-1)-1);
			Node end = to>=0 ? number.eval(to+1, last-2) : null;
			Node text = textOperand(value.eval(1, into-1));
			if(!number.steps.isEmpty()) return null; //(an inlined call in the chunk's numbers: two Sims, one list of steps)
			number.notVariables.addAll(value.notVariables);
			Plan plan = new Plan(Kind.CHUNK, sc.variable(s.get(last)), -1, new Expression(text, value.steps, value.functions || number.functions, number.notVariables));
			plan.value.constants = value.constants|number.constants;
			plan.value.constantVariables.addAll(value.constantVariables);
			plan.value.constantVariables.addAll(number.constantVariables);
			plan.mode = mode;
			plan.first = first;
			plan.last = end;
			return named(plan);
		}

		private Plan planGet(Words w) throws Reject {
			ArrayList<String> s = w.words;
			TTalk.wordType[] t = w.typeArray();
			if(s.size()<2 || t[1]!=TTalk.wordType.STRING && s.get(1).equalsIgnoreCase("url")) return null;
			return new Plan(Kind.GET, sc.variable("it"), -1, new Sim(sc, s, t, object).expression(1, s.size()-1));
		}

		/** add v to dest / subtract v from dest: put ( dest ) + ( v ) into dest */
		private Plan planAddSubtract(Words w, boolean add) throws Reject {
			ArrayList<String> s = w.words;
			TTalk.wordType[] t = w.typeArray();
			int next = 1;
			for(; next<s.size(); next++){
				if(add ? s.get(next).equalsIgnoreCase("to") && t[next]!=TTalk.wordType.STRING && !TTalk.chunkRangeTo(s, t, next) : s.get(next).equalsIgnoreCase("from")) break;
			}
			if(next<2 || next!=s.size()-2 || !destination(w, next+1)) return null;
			Sim sim = new Sim(sc, s, t, object);
			Node operand = new Paren(sim.eval(1, next-1));
			int variable = sc.variable(s.get(next+1));
			Node value = new Arith(add ? "add" : "sub", new Var(variable, ARITH), arithOperand(operand));
			Plan plan = new Plan(Kind.PUT, variable, -1, new Expression(value, sim));
			//put ( dest ) + ( v ) into dest reads dest before the calls in v: the same value after them only if it is a local
			if(sim.ordered) plan.local = variable;
			return named(plan);
		}

		/** multiply dest by v: put ( v ) * dest into dest; divide dest by v: put ( dest ) / ( v ) into dest */
		private Plan planMultiplyDivide(Words w, boolean multiply) throws Reject {
			ArrayList<String> s = w.words;
			TTalk.wordType[] t = w.typeArray();
			if(s.size()<4 || !s.get(2).equalsIgnoreCase("by") || !destination(w, 1)) return null;
			Sim sim = new Sim(sc, s, t, object);
			Node operand = new Paren(sim.eval(3, s.size()-1));
			int variable = sc.variable(s.get(1));
			Node dest = new Var(variable, ARITH);
			Node value = multiply ? new Arith("mul", arithOperand(operand), dest) : new Arith("div", dest, arithOperand(operand));
			Plan plan = new Plan(Kind.PUT, variable, -1, new Expression(value, sim));
			//divide: put ( dest ) / ( v ) into dest reads dest first (multiply: put ( v ) * dest, after the calls)
			if(sim.ordered && !multiply) plan.local = variable;
			return named(plan);
		}
	}
}
