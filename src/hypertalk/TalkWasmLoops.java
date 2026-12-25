import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.TreeSet;

/**
 * Whole numeric repeat loops of the browser player as one Wasm function (TalkWasmStatements does single statements).
 * Entered from the interpreter's own loop drivers once a loop is hot (TTalk.compiledCount/compiledLoop, after a pass):
 * every variable is read ONCE as a number, the remaining passes run natively, and only the variables assigned are
 * written back through the interpreter's storage rules. No per-statement crossing of the JS boundary, no text.
 *
 * Accepted body: put/get/add/subtract/multiply/divide of numeric expressions (TalkWasmStatements' parser, plus bare copies
 * of a variable or a literal), if/else if/else with numeric comparisons joined by and/or, nested repeat with/n times/
 * while/until/forever, exit repeat, next repeat. Anything else rejects the whole loop before it runs.
 *
 * The module stores every variable into its memory at the start of each pass (a checkpoint). A guard failure inside a
 * pass (fraction where an integer is needed, overflow, -0, a real mod, a bound that is no 32-bit integer...) returns NaN:
 * the checkpoint is written back and the interpreter goes on from that pass (count loops: RESUME at the pass's counter;
 * while/until/forever have no state). As only variables change, running the failed pass again repeats no side effect.
 * A slice of work ends at a pass boundary so that input polling (statementTick) and user abort still happen.
 */
final class TalkWasmLoops {
    private TalkWasmLoops() {}
    static int compiled, executed, rejected, fallbacks, slices;
    static final int THRESHOLD = Math.max(1, Integer.getInteger("hz.talk.wasm.loopthreshold", 8));
    /** Statements per slice between input polls (~1 ms native), and the most one pass may take before it is interpreted */
    static final double SLICE = Integer.getInteger("hz.talk.wasm.loopslice", 250000), HARD = 20000000;
    /** compiledCount's answer "go on interpreting at pass resumeAt" */
    static final Result RESUME = new Result();
    /** -Dhz.talk.wasm.looptrace=true: says where a compiled loop gave the pass back to the interpreter */
    private static final boolean TRACE = Boolean.getBoolean("hz.talk.wasm.looptrace");
    static int resumeAt;
    /** io: 0 counter, 1 bound, 3 fuel, 4 undo log's byte offset, 5 its length in entries; then per variable number, real,
     *  format; per variable whether its text at entry is a whole number's own text (f0); per array of pixels its byte
     *  offset, rows, columns, first and last cell written (g0); per literal whether it is a whole number's text (l0) */
    private static final int HEAD = 6, MAX_VARS = 64, MAX_LINES = 400;
    /** Formats at or below TEXT: a variable holding text, char (code & 0xffff) of literal (code >> 16), code = TEXT - format */
    private static final double TEXT = -1000000;
    /** A pixel read from an array (real - 1 = ARGB, its text TalkPixels.pixelText), and item n of a pixel (its digits).
     *  A variable whose number is NaN and real >= 1 holds a canonical pixel's text (from an array, or at entry). */
    private static final double PIXEL = -3e9, ITEM = -3.5e9;
    /** A value read from an array of numbers (TalkNumbers), tag = NUMCELL - format: its text is literal tag-2's object, or
     *  (0, 1) TalkNumbers.text of the number */
    private static final double NUMCELL = -5e9;
    /** The kinds of arrays a loop works on: px[y][x] of pixels, x[i] of numbers, u[y][x] of numbers */
    static final int PIXELS = 0, VECTOR = 1, MATRIX = 2;
    private static final int WITH = 0, TIMES = 1, WHILE = 2, UNTIL = 3, FOREVER = 4;

    static final class Cache {
        final ArrayList<String> script;
        final Region[] lines;
        Cache(ArrayList<String> script) { this.script = script; lines = new Region[script.size()]; }
    }
    private static final class Region {
        final ArrayList<String> words;
        int count, cooldown, runs, bails, recompiles;
        boolean done;
        Plan plan;
        Region(ArrayList<String> words) { this.words = words; }
    }
    private static final class Plan {
        final TalkWasm.Code code;
        final String[] vars, literals, commands, functions, words;
        /** Written before anything reads it on every pass: its value at entry is never used, so it may be text then */
        final boolean[] writeFirst;
        /** Variables whose arrays of pixels the loop reads and writes as px[y][x] (TalkPixels) */
        final String[] grids;
        final int[] gridKinds;
        final boolean pixels;
        /** item n of is read: the itemDelimiter must be a comma */
        final boolean items;
        /** The loop's own counter (repeat with): set at the start of every pass */
        final String counter;
        final int f0, g0, l0;
        /** Variables (and arrays) that are globals an inlined handler declared, which the loop's handler does not see: read
         *  and written in TTalk.globalData under the name after the mark */
        final boolean[] global, gridGlobal;
        /** Globals of inlined handlers that are the loop's handler's own globals too: it must still see them so */
        final String[] seenGlobals;
        /** Handlers inlined into the loop, checked again at each entry; commands and functions of the scripts they are in */
        final CallGuard[] calls;
        final PathCheck[] paths;
        /** How deep inlined handlers go (the interpreter's recursion limit counts them) */
        final int depth;
        Plan(TalkWasm.Code code, Compiler c) {
            this.code = code;
            vars = c.vars.keySet().toArray(new String[0]);
            literals = c.literals.toArray(new String[0]);
            commands = c.commands.toArray(new String[0]);
            functions = c.functions.toArray(new String[0]);
            words = c.words.toArray(new String[0]);
            writeFirst = new boolean[vars.length];
            for (int j = 0; j < vars.length; j++) writeFirst[j] = c.writeFirst.contains(vars[j]);
            grids = c.grids.keySet().toArray(new String[0]);
            gridKinds = new int[grids.length];
            for (GridVar g : c.grids.values()) gridKinds[g.index] = g.kind;
            pixels = c.pixels;
            items = c.items;
            counter = c.topCounter;
            f0 = c.f0; g0 = c.g0; l0 = c.l0;
            global = new boolean[vars.length];
            for (int j = 0; j < vars.length; j++) global[j] = vars[j].charAt(0) == GLOBAL_MARK;
            gridGlobal = new boolean[grids.length];
            for (int j = 0; j < grids.length; j++) gridGlobal[j] = grids[j].charAt(0) == GLOBAL_MARK;
            seenGlobals = c.seenGlobals.toArray(new String[0]);
            calls = c.calls.toArray(new CallGuard[0]);
            paths = c.paths.toArray(new PathCheck[0]);
            depth = c.maxDepth;
        }
    }
    /** A handler call compiled into the loop: sent from start, it must still reach entry first */
    private static final class CallGuard {
        final OObject start; final String name; final boolean isFunc; final HandlerEntry entry;
        CallGuard(OObject start, String name, boolean isFunc, HandlerEntry entry) { this.start = start; this.name = name; this.isFunc = isFunc; this.entry = entry; }
    }
    /** Commands and functions statements of a script use, sent from its object: no handler or XCMD may catch them */
    private static final class PathCheck {
        final OObject start; final String[] commands, functions;
        PathCheck(OObject start, java.util.Collection<String> commands, java.util.Collection<String> functions) {
            this.start = start; this.commands = commands.toArray(new String[0]); this.functions = functions.toArray(new String[0]);
        }
    }
    /** Marks a variable name as a global of an inlined handler (no name has it) */
    static final char GLOBAL_MARK = '\u0001';
    /** The name of a variable of an inlined handler (params, locals, its value): unique in the loop, never read or written back */
    private static final char SCOPED_MARK = '\u0002';
    /** The format of an inlined handler's variable before anything is put into it (its value is unknown: the pass is the interpreter's) */
    private static final double UNSET = -500000;
    /** Inlined handlers within handlers at most, and lines of all of them together */
    private static final int MAX_DEPTH = 4;
    /** -Dhz.talk.wasm.inline=false: a loop with a call of a handler stays interpreted (as before 2026-11-15) */
    private static final boolean INLINE = !"false".equals(System.getProperty("hz.talk.wasm.inline"));

    static Result count(TTalk t, OObject object, ArrayList<String> script, int line, int endRepeat, int from, int to,
            MemoryData memory) throws xTalkException {
        return enter(t, object, script, line, endRepeat, from, to, true, memory);
    }
    /** Before a count loop's first pass: only a loop compiled already (no warm-up counting here). RESUME: interpret from resumeAt. */
    static Result start(TTalk t, OObject object, ArrayList<String> script, int line, int endRepeat, int from, int to,
            MemoryData memory) throws xTalkException {
        OObject code = TTalk.codeOf(object, script);
        if (code == null || code.wasmLoops == null || code.wasmLoops.script != script
                || line >= code.wasmLoops.lines.length) return null;
        Region region = code.wasmLoops.lines[line];
        if (region == null || !region.done || region.plan == null || code.stringList == null || region.words != code.stringList[line]) return null;
        return enter(t, object, script, line, endRepeat, from, to, true, memory);
    }
    static Result loop(TTalk t, OObject object, ArrayList<String> script, int line, int endRepeat, MemoryData memory)
            throws xTalkException {
        return enter(t, object, script, line, endRepeat, 0, 0, false, memory);
    }

    /**
     * Whether this loop is this compiler's: 1 it has the loop as Wasm, 0 it has given it up (or cannot run here), -1 not decided
     * yet (it decides after the interpreter's first passes). TalkJit's ahead-of-time code leaves a loop that is not 0 to the
     * interpreter, which runs it through here (TalkJit.wasmLoop).
     */
    static int taken(OObject object, ArrayList<String> script, int line) {
        OObject code = TTalk.codeOf(object, script);
        if (TalkWasm.backend == null || code == null || "false".equals(System.getProperty("hz.talk.wasm"))) return 0;
        if (code.stringList == null || line >= code.stringList.length || code.stringList[line] == null) return -1;
        Cache cache = code.wasmLoops;
        if (cache == null || cache.script != script || line >= cache.lines.length) return -1;
        Region region = cache.lines[line];
        if (region == null || region.words != code.stringList[line] || !region.done) return -1;
        return region.plan != null ? 1 : 0;
    }

    private static boolean slow(TTalk t, OObject object, MemoryData memory) {
        return TalkWasm.backend == null || TalkWasm.loopsOnly && !TalkJit.enabled || memory == null || TTalk.stop || TTalk.abandonedThread() || TTalk.tracemode != 0
                || "false".equals(System.getProperty("hz.talk.wasm")) || TTalk.hasCheckpoints(object)
                || StackSpeed.limited() || TTalk.numFormat != TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE
                || t.sendPending() || UiHost.get().xcmd68kHasSessions();
    }

    private static Result enter(TTalk t, OObject object, ArrayList<String> script, int line, int endRepeat, int from, int to,
            boolean counted, MemoryData memory) throws xTalkException {
        OObject code = TTalk.codeOf(object, script);
        if (code == null || slow(t, object, memory) || code.stringList == null || line >= code.stringList.length) return null;
        ArrayList<String> words = code.stringList[line];
        if (words == null) return null;
        Cache cache = code.wasmLoops;
        if (cache == null || cache.script != script || cache.lines.length != script.size()) code.wasmLoops = cache = new Cache(script);
        Region region = cache.lines[line];
        if (region == null || region.words != words) cache.lines[line] = region = new Region(words);
        if (!region.done) {
            if (++region.count < THRESHOLD) return null;
            region.done = true;
            Plan plan = null;
            try { plan = new Compiler(object, script, line, endRepeat, memory, counted).compile(); }
            catch (TalkWasmStatements.Reject | NumberFormatException | xTalkException | IndexOutOfBoundsException e) { plan = null; trace(line, e); }
            catch (RuntimeException e) { plan = null; trace(line, e); } // compilation unavailable (browser CSP)
            region.plan = plan;
            if (plan == null) rejected++; else compiled++;
        }
        Plan p = region.plan;
        if (p == null) return null;
        if (region.cooldown > 0) { region.cooldown--; return null; }
        int calls = callsClear(p);
        if (calls != 0) {
            // a handler was edited or another one comes first now: read the loop again later
            if (calls == 2 && ++region.recompiles <= 8) { region.done = false; region.count = 0; region.plan = null; }
            return null;
        }
        if (!pathClear(p, object)) return null;
        int n = p.vars.length;
        double[] io = new double[p.l0 + 2 * p.literals.length];
        String[] texts = new String[n];
        boolean[] raw = new boolean[n];
        if (!read(p, memory, io, texts, raw)) return null;
        Grids grids = null;
        if (p.grids.length > 0 && (grids = grids(p, memory, io)) == null) return null;
        io[0] = from; io[1] = to; io[3] = SLICE;
        region.runs++;
        boolean written = false;
        while (true) {
            int at = (int) io[0];
            double status;
            try { status = grids == null ? p.code.runMemory(io) : p.code.runShared(io); }
            catch (RuntimeException e) {
                if (grids != null) { evictAll(); region.plan = null; } // what the memory holds is not known: never again here
                fallbacks++; region.cooldown = 64; return written && counted ? resume(at) : null;
            }
            writeBack(p, memory, io, texts, raw);
            if (grids != null) written(p, grids, io);
            written = true;
            if (status == 0 || status == 1) { // the loop ended or exit repeat
                executed++;
                TTalk.lastResult = new Result();
                if (io[2] == 1) TTalk.lastResult.theResult = ""; // the last statement was a handler's
                Result r = new Result();
                r.ret = 0;
                return r;
            }
            if (status == 2) { // a slice ended at a pass boundary
                slices++;
                if (TTalk.statementTick != null) TTalk.statementTick.run();
                if (slow(t, object, memory) || callsClear(p) != 0 || !pathClear(p, object) || !read(p, memory, io, texts, raw)
                        || p.grids.length > 0 && (grids = grids(p, memory, io)) == null)
                    return counted ? resume((int) io[0]) : null;
                io[3] = SLICE;
                continue;
            }
            if (TRACE) System.err.println("TalkWasmLoops: fallback in the loop at line " + (line + 1) + " pass " + (int) io[0] + " " + java.util.Arrays.toString(p.vars) + " " + java.util.Arrays.toString(io));
            fallbacks++; region.bails++; region.cooldown = 64;
            if (region.bails >= 8 && region.bails * 4 > region.runs) region.plan = null; // mostly fails: leave it interpreted
            return counted ? resume((int) io[0]) : null;
        }
    }

    private static void trace(int line, Exception e) {
        if (!TRACE) return;
        StackTraceElement[] at = e.getStackTrace();
        int k = 0;
        while (k + 1 < at.length && at[k].getMethodName().equals("need")) k++;
        System.err.println("TalkWasmLoops: the loop at line " + (line + 1) + " stays interpreted: " + e + (k < at.length ? " at " + at[k] : ""));
    }
    private static Result resume(int pass) { resumeAt = pass; return RESUME; }

    /** No handler or XCMD of the path catches a command or function the loop uses */
    private static boolean pathClear(Plan p, OObject object) {
        if (!pathClear(object, p.commands, p.functions)) return false;
        for (PathCheck c : p.paths) if (!pathClear(c.start, c.commands, c.functions)) return false;
        return true;
    }
    private static boolean pathClear(OObject object, String[] commands, String[] functions) {
        for (String command : commands) if (TTalk.commandHandlerKind(command, object) != 0) return false;
        if (functions.length > 0) {
            for (OObject path = object; path != null; path = path.parent) if (path.scriptList == null) return false;
            OStack stack = HZ.stack();
            for (OObject path = stack == null ? null : stack.curCard; path != null; path = path.parent) if (path.scriptList == null) return false;
            for (String function : functions)
                if (TTalk.commandHandlerKind(function, object) != 0 || UiHost.get().tXcmdExternalOwner(function, "function") != null) return false;
        }
        return true;
    }
    /** Each inlined handler is still the one its message meets first, as it is now: 0 yes, 1 not now (the message watcher
     *  lists every message, the recursion limit), 2 no (a handler was edited, another one takes the message first) */
    private static int callsClear(Plan p) {
        if (p.calls.length == 0) return 0;
        if (UiHost.get().messageWatcherShown() || ScriptDebugger.frameDepth() + p.depth >= TTalk.MAX_HANDLER_DEPTH) return 1;
        for (CallGuard c : p.calls) {
            Object[] found = TTalk.staticHandler(c.start, c.name, c.isFunc);
            if (found == null || found[1] != c.entry) return 2;
        }
        return 0;
    }

    /** Plain decimal text only: a comparison does not read "", " 5", "+3", "1e3" as numbers the way arithmetic does */
    static boolean plain(String s) {
        int n = s.length(), i = s.startsWith("-") ? 1 : 0, digits = 0;
        boolean point = false;
        if (n > 400) return false;
        for (; i < n; i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') digits++;
            else if (c == '.' && !point && digits > 0 && i + 1 < n) point = true;
            else return false;
        }
        return digits > 0;
    }

    /** The text Integer.toString gives (no sign on 0, no leading zero, no space, point or +): what a whole number reads as */
    static boolean wholeText(String s) {
        int n = s.length(), i = n > 0 && s.charAt(0) == '-' ? 1 : 0;
        if (n == i || n - i > 10 || s.charAt(i) == '0' && (n > i + 1 || i == 1)) return false;
        for (int k = i; k < n; k++) { char c = s.charAt(k); if (c < '0' || c > '9') return false; }
        long v = Long.parseLong(s);
        return v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE;
    }

    // ---- arrays of pixels in the shared memory (TalkWasm.store): put there once, read back only when the interpreter reads ----
    /** Bytes for io at the start of the memory (any loop's io fits: the compiler checks) */
    static final int IO_BYTES = 1 << 20;
    private static final long LIMIT = 1L << 30;
    private static final ArrayList<TalkCells> resident = new ArrayList<>();
    private static long residentTop = IO_BYTES;

    /** Every array back into its cells, and out of the memory */
    static void evictAll() {
        for (TalkCells r : resident) {
            try { r.pull(); } catch (RuntimeException e) { r.wasmFirst = Integer.MAX_VALUE; r.wasmLast = -1; }
            r.base = -1; r.javaFirst = Integer.MAX_VALUE; r.javaLast = -1;
        }
        resident.clear();
        residentTop = IO_BYTES;
    }
    /** A new memory (a test's new engine): nothing is in it, and what was there is gone */
    static void forgetResident() {
        for (TalkCells r : resident) { r.base = -1; r.javaFirst = r.wasmFirst = Integer.MAX_VALUE; r.javaLast = r.wasmLast = -1; }
        resident.clear();
        residentTop = IO_BYTES;
    }
    /** These arrays in the memory, current (what the interpreter changed put there); false: they do not fit */
    private static boolean place(TalkCells[] gs) {
        long need = 0;
        for (TalkCells g : gs) if (g.base < 0) need += g.bytes();
        if (residentTop + need > LIMIT || resident.size() + gs.length > 32) {
            evictAll();
            need = 0;
            for (TalkCells g : gs) need += g.bytes();
            if (IO_BYTES + need > LIMIT) return false;
        }
        TalkWasm.Store store = TalkWasm.store;
        for (TalkCells g : gs) {
            if (g.base < 0) {
                store.ensure((int) (residentTop + g.bytes())); // first: a memory that cannot grow leaves the grid as it was
                g.base = (int) residentTop;
                residentTop += g.bytes();
                resident.add(g);
                g.putAll(store);
                g.javaFirst = Integer.MAX_VALUE; g.javaLast = -1;
            } else if (g.javaLast >= g.javaFirst) {
                g.putChanged(store, g.javaFirst, g.javaLast);
                g.javaFirst = Integer.MAX_VALUE; g.javaLast = -1;
            }
        }
        return true;
    }

    /** The arrays of a loop's variables (pixels or numbers) */
    private static final class Grids {
        final LiveNode[] nodes; final TalkCells[] grids;
        Grids(int n) { nodes = new LiveNode[n]; grids = new TalkCells[n]; }
    }
    private static Grids grids(Plan p, MemoryData memory, double[] io) {
        if (TalkWasm.store == null) return null;
        int n = p.grids.length;
        Grids s = new Grids(n);
        long log = 4096;
        for (int g = 0; g < n; g++) {
            LiveNode node;
            try { node = p.gridGlobal[g] ? TTalk.liveCollection(TTalk.globalData, p.grids[g].substring(1)) : TTalk.liveCollection(memory, p.grids[g]); }
            catch (xTalkException e) { return null; }
            if (node == null) return null;
            int kind = p.gridKinds[g];
            TalkCells grid = kind == PIXELS ? node.pixelGrid() : kind == VECTOR ? node.numVector() : node.numGrid();
            if (grid == null || !grid.plain()) return null;
            for (int k = 0; k < g; k++) if (s.grids[k] == grid) return null;
            s.nodes[g] = node; s.grids[g] = grid;
            log += (long) grid.length() * grid.logWords();
        }
        // no room (the desktop's heap: TalkWasmJvm's store): start from an empty memory next time
        try { if (!place(s.grids)) return null; } catch (IllegalStateException e) { evictAll(); return null; }
        for (int g = 0; g < n; g++) {
            TalkCells grid = s.grids[g];
            int rows, columns;
            if (grid instanceof TalkPixels.Grid px) { rows = px.h; columns = px.w; }
            else { TalkNumbers.Grid nm = (TalkNumbers.Grid) grid; rows = nm.h; columns = nm.w; }
            io[p.g0 + 5 * g] = grid.base; io[p.g0 + 5 * g + 1] = rows; io[p.g0 + 5 * g + 2] = columns;
            io[p.g0 + 5 * g + 3] = grid.length(); io[p.g0 + 5 * g + 4] = -1;
        }
        // the undo log of a pass given back: (word's address, its value before) for each word written since the pass began
        long at = residentTop;
        if (at + log * 8 > 2_000_000_000L) return null;
        try { TalkWasm.store.ensure((int) (at + log * 8)); } catch (IllegalStateException e) { evictAll(); return null; }
        io[4] = at; io[5] = log;
        return s;
    }
    /** After a run: the cells written stay in the memory until the interpreter reads them; the rows' text is made again then */
    private static void written(Plan p, Grids s, double[] io) {
        for (int g = 0; g < s.grids.length; g++) {
            TalkCells grid = s.grids[g];
            int first = (int) io[p.g0 + 5 * g + 3], last = (int) Math.min(io[p.g0 + 5 * g + 4], grid.length() - 1);
            if (last < first) continue;
            if (first < grid.wasmFirst) grid.wasmFirst = first;
            if (last > grid.wasmLast) grid.wasmLast = last;
            s.nodes[g].cellsWritten(first, last);
        }
    }

    private static boolean read(Plan p, MemoryData memory, double[] io, String[] texts, boolean[] raw) {
        for (String w : p.words) if (memory.treeset.contains(w) || memory.seesGlobal(w)) return false; // put 5 into pi / abs
        if (p.items && !",".equals(TTalk.itemDelimiter)) return false;
        for (int k = 0; k < p.literals.length; k++) {
            String lit = p.literals[k];
            io[p.l0 + 2 * k] = wholeText(lit) ? 1 : 0;
            // the tag of the literal's object in an array of numbers (put x into a[i] with x = 0), -1: no element text of a number
            int tag = TalkNumbers.number(lit) == TalkNumbers.number(lit) ? TalkNumbers.literalTag(lit) : -1;
            io[p.l0 + 2 * k + 1] = tag == 0 ? 1 : tag;
        }
        for (String name : p.seenGlobals) if (!memory.seesGlobal(name)) return false;
        for (int j = 0; j < p.vars.length; j++) {
            String name = p.vars[j];
            MemoryData owner = memory;
            if (p.global[j]) {
                name = name.substring(1);
                if (memory.seesGlobal(name)) return false; // the loop's handler sees it now: the same variable twice
                owner = TTalk.globalData;
            }
            else if (memory.notDeclared != null && memory.notDeclared.contains(name)) return false;
            String text = TTalk.getVariable(owner, name);
            if (text == null) { // an unset variable is its name: only one every pass sets before reading it may be unset
                if (!p.writeFirst[j] && !name.equals(p.counter)) return false;
                io[HEAD + 3 * j] = Double.NaN; io[HEAD + 3 * j + 1] = 0; io[HEAD + 3 * j + 2] = 0; io[p.f0 + j] = 0;
                texts[j] = null; raw[j] = false;
                continue;
            }
            io[p.f0 + j] = wholeText(text) ? 1 : 0;
            if (!plain(text)) {
                long pixel = p.pixels ? TalkPixels.canonical(text) : -1;
                if (pixel >= 0) { // a pixel's text: read by item n of, put into an array
                    io[HEAD + 3 * j] = Double.NaN; io[HEAD + 3 * j + 1] = pixel + 1; io[HEAD + 3 * j + 2] = 0;
                    texts[j] = text; raw[j] = false;
                    continue;
                }
                if (!p.writeFirst[j]) return false; // text stays interpreted
                io[HEAD + 3 * j] = Double.NaN; io[HEAD + 3 * j + 1] = 0; io[HEAD + 3 * j + 2] = 0;
                texts[j] = text; raw[j] = false;
                continue;
            }
            io[HEAD + 3 * j] = TTalk.parseNumber(text);
            io[HEAD + 3 * j + 1] = TTalk.isRealNumber(text) ? 1 : 0;
            io[HEAD + 3 * j + 2] = 0;
            texts[j] = text;
            raw[j] = TTalk.isRawNumberVariable(owner, name);
        }
        return true;
    }

    /** Formats: 0 unchanged, 1 computed integer form, 2 computed real form, 3 repeat counter, 4+k literal k, -1-k the text
     *  variable k had when the slice began (a bare copy) */
    private static void writeBack(Plan p, MemoryData mem, double[] io, String[] texts, boolean[] raw) throws xTalkException {
        for (int j = 0; j < p.vars.length; j++) {
            double format = io[HEAD + 3 * j + 2], value = io[HEAD + 3 * j];
            if (format == 0) continue;
            String name = p.vars[j];
            MemoryData memory = mem;
            if (p.global[j]) { name = name.substring(1); memory = TTalk.globalData; }
            if (format <= NUMCELL) {
                long tag = (long) (NUMCELL - format);
                TTalk.setVariable(memory, name, tag >= 2 ? TalkNumbers.literal((int) (tag - 2)) : TalkNumbers.text(value));
            }
            else if (format == PIXEL) TTalk.setVariable(memory, name, TalkPixels.pixelText((int) (long) (io[HEAD + 3 * j + 1] - 1)));
            else if (format == ITEM) TTalk.setVariable(memory, name, Integer.toString((int) value));
            else if (format == 1) TTalk.putNativeNumber(memory, name, TTalk.formatRawNumber(value));
            else if (format == 2) TTalk.putNativeNumber(memory, name, TTalk.formatRealNumber(value));
            else if (format == 3) TTalk.setNumberVariable(memory, name, Integer.toString((int) value));
            else if (format <= TEXT) { // char i of literal k
                long code = (long) (TEXT - format);
                String literal = p.literals[(int) (code >> 16)];
                int i = (int) (code & 0xffff);
                TTalk.setVariable(memory, name, literal.substring(i, i + 1));
            }
            else if (format >= 4) {
                String literal = p.literals[(int) format - 4];
                // a quoted number's value is a copy of its token (the token itself marks a quoted literal)
                TTalk.setVariable(memory, name, TTalk.isQuotedNumberLiteral(literal) ? new String(literal) : literal);
            } else {
                int k = (int) (-1 - format);
                if (texts[k] == null) continue; // (a copy of an unset variable: not possible, it is set before it is read)
                if (raw[k]) TTalk.putNativeNumber(memory, name, texts[k]); else TTalk.setVariable(memory, name, texts[k]);
            }
        }
    }

    // ---- the loop as a tree ----
    private interface Stmt {}
    private static final class Assign implements Stmt {
        final Var dest; final TalkWasmStatements.Node expression;
        Assign(Var dest, TalkWasmStatements.Node expression) { this.dest = dest; this.expression = expression; }
    }
    private static final class If implements Stmt {
        final ArrayList<Cond> conditions = new ArrayList<>(); // null: else
        final ArrayList<ArrayList<Stmt>> bodies = new ArrayList<>();
    }
    private static final class Loop implements Stmt {
        int kind; boolean down; Var counter; TalkWasmStatements.Node from, to; Cond condition; ArrayList<Stmt> body;
    }
    private static final class Jump implements Stmt {
        final boolean exit;
        Jump(boolean exit) { this.exit = exit; }
    }
    /** put char n of "literal" into v / get char n of "literal": a text value, written back as that one character */
    private static final class CharOf implements Stmt {
        final Var dest; final TalkWasmStatements.Node index; final String literal;
        CharOf(Var dest, TalkWasmStatements.Node index, String literal) { this.dest = dest; this.index = index; this.literal = literal; }
    }
    private interface Cond {}
    private static final class Compare implements Cond {
        final String op; final TalkWasmStatements.Node left, right;
        Compare(String op, TalkWasmStatements.Node left, TalkWasmStatements.Node right) { this.op = op; this.left = left; this.right = right; }
    }
    private static final class Logic implements Cond {
        final boolean and; final Cond left, right;
        Logic(boolean and, Cond left, Cond right) { this.and = and; this.left = left; this.right = right; }
    }
    /** put <pixel> into px[y][x]: a pixel value, a canonical literal, or r & "," & g & "," & b & "," & a */
    private static final class PutPixel implements Stmt {
        final GridVar grid; TalkWasmStatements.Node y, x, value; long constant = -1; TalkWasmStatements.Node[] parts;
        PutPixel(GridVar grid) { this.grid = grid; }
    }
    private static final class GridVar {
        final String name; final int index; final int kind; int base, rows, columns, tags;
        /** an array of numbers the loop puts numbers into: marked written once at the start of a run */
        boolean written;
        GridVar(String name, int index, int kind) { this.name = name; this.index = index; this.kind = kind; }
    }
    /** put <number> into x[i] / u[y][x] (and add/subtract/multiply/divide … to it): y null for a 1-D array */
    private static final class PutNum implements Stmt {
        final GridVar grid; final TalkWasmStatements.Node y, x, value;
        PutNum(GridVar grid, TalkWasmStatements.Node y, TalkWasmStatements.Node x, TalkWasmStatements.Node value) {
            this.grid = grid; this.y = y; this.x = x; this.value = value; grid.written = true;
        }
    }
    private static final class Var {
        final String name; final int index; TalkWasmStatements.Value v;
        /** A variable nothing in the loop changes: a local, 1 when its value at entry is a whole number within 32 bits with
         *  real flag 0 (TalkWasmStatements.Ints checks that once, at entry, not at every use); -1 when it may change */
        int wholeAtEntry = -1;
        /** A variable of an inlined handler: a wasm local only, set to UNSET at each call */
        boolean scoped;
        Var(String name, int index) { this.name = name; this.index = index; }
    }
    /** A handler inlined into the loop: a command statement (Inline) or a function call (Compiler.CallNode). Its parameters are
     *  its own variables, given the arguments as put … into would (what setParameters keeps of a computed number is what a
     *  variable keeps), or the argument's own variable when that is a variable the handler cannot change (alias) */
    private static final class Callee {
        final HandlerEntry entry; final OObject owner; final boolean isFunc;
        final ArrayList<TalkWasmStatements.Node> args;
        Var[] params; boolean[] alias;
        final ArrayList<Var> locals = new ArrayList<>();
        ArrayList<Stmt> body;
        /** A function's value (return puts it there) */
        Var ret;
        /** It puts something into a variable or array outside itself (globals): its call must not be in the middle of an expression */
        boolean impure;
        int end;
        Callee(HandlerEntry entry, OObject owner, boolean isFunc, ArrayList<TalkWasmStatements.Node> args) {
            this.entry = entry; this.owner = owner; this.isFunc = isFunc; this.args = args;
        }
    }
    private static final class Inline implements Stmt {
        final Callee callee;
        Inline(Callee callee) { this.callee = callee; }
    }
    /** return <value> (value null: exit <handler>): the end of the inlined handler */
    private static final class Return implements Stmt {
        final Callee callee; final Assign value;
        Return(Callee callee, Assign value) { this.callee = callee; this.value = value; }
    }
    /** global in an inlined handler: its names are known before its lines are read */
    private static final class Nop implements Stmt {}
    /** Parsing an inlined handler's lines: its object, its names */
    private static final class Scope {
        final Scope outer; final Callee callee;
        final java.util.HashMap<String, Var> names = new java.util.HashMap<>();
        final HashSet<String> globals = new HashSet<>(), commands = new HashSet<>(), functions = new HashSet<>(), words = new HashSet<>();
        /** For the tokenizer and unresolved words: its parameters, the variables its lines use, its globals */
        final MemoryData tokens = new MemoryData();
        int loopDepth;
        Scope(Scope outer, Callee callee) { this.outer = outer; this.callee = callee; }
    }
    private static final class Tokens {
        final ArrayList<String> w; final ArrayList<TTalk.wordType> t;
        Tokens(ArrayList<String> w, ArrayList<TTalk.wordType> t) { this.w = w; this.t = t; }
    }
    private static final class LoopLabels {
        final boolean top; final int breakLabel, nextLabel;
        LoopLabels(boolean top, int breakLabel, int nextLabel) { this.top = top; this.breakLabel = breakLabel; this.nextLabel = nextLabel; }
    }

    private static void need(boolean ok) { TalkWasmStatements.need(ok); }

    private static final class Compiler {
        /** The script being read: the loop's, or an inlined handler's (with memory its Scope.tokens) */
        OObject object;
        ArrayList<String> script;
        final int line, endRepeat;
        MemoryData memory;
        final OObject loopObject;
        final MemoryData loopMemory;
        final boolean counted;
        final LinkedHashMap<String, Var> vars = new LinkedHashMap<>();
        final ArrayList<Object[]> inputs = new ArrayList<>();
        final ArrayList<String> literals = new ArrayList<>();
        HashSet<String> commands = new HashSet<>(), functions = new HashSet<>(), words = new HashSet<>();
        final IdentityHashMap<TalkWasmStatements.Value, Var> byValue = new IdentityHashMap<>();
        final TalkWasmStatements.Emitter e = new TalkWasmStatements.Emitter(0);
        final ArrayList<Integer> labels = new ArrayList<>();
        ArrayList<LoopLabels> loops = new ArrayList<>();
        int statements, fuel, counter, bound, lastCall;
        final HashSet<String> read = new HashSet<>(), writeFirst = new HashSet<>();
        HashSet<String> touched, reads;
        boolean topLevel;
        final LinkedHashMap<String, GridVar> grids = new LinkedHashMap<>();
        /** Arrays are read or written (item n of, px[y][x], x[i]): the module has canon() and the undo log */
        boolean pixels;
        /** item n of is read */
        boolean items;
        int f0, g0, l0, logBase, logCap;
        String topCounter;
        /** Variables some statement puts a value into (not as a loop's counter), and the counters of the loops being emitted */
        final HashSet<String> assigned = new HashSet<>();
        /** The counters of every loop in the loop and the handlers inlined into it (they change, though no put sets them) */
        final HashSet<String> loopCounters = new HashSet<>();
        final ArrayList<String> counters = new ArrayList<>();
        // ---- inlined handlers ----
        Scope scope;
        int depth, maxDepth, scopedCount, calleeLines;
        /** Impure calls made so far (they may only be a whole put/get/return value, a whole argument, or a command) */
        int impure;
        /** Writes to variables or arrays outside the handler being read (Callee.impure) */
        int writes;
        boolean hasCalls;
        final ArrayList<Var> scopedVars = new ArrayList<>();
        final ArrayList<CallGuard> calls = new ArrayList<>();
        final ArrayList<PathCheck> paths = new ArrayList<>();
        final java.util.LinkedHashSet<String> seenGlobals = new java.util.LinkedHashSet<>();

        Compiler(OObject object, ArrayList<String> script, int line, int endRepeat, MemoryData memory, boolean counted) {
            this.object = object; this.script = script; this.line = line; this.endRepeat = endRepeat;
            this.memory = memory; this.counted = counted;
            loopObject = object; loopMemory = memory;
        }

        Plan compile() throws xTalkException {
            need(endRepeat - line <= MAX_LINES && endRepeat > line);
            touched = new HashSet<>();
            OObject holder = TTalk.codeOf(object, script);
            Loop top = header(new Tokens(holder.stringList[line], holder.typeList[line]), false);
            if (top.kind == WITH) topCounter = top.counter.name;
            read.addAll(touched);
            need(counted == (top.kind == WITH || top.kind == TIMES));
            topLevel = true;
            top.body = block(line + 1, endRepeat - 1);
            need(pixels || hasCalls || !TalkWasm.loopsOnly); // the desktop: TalkJit runs plain numeric loops as fast (but calls through the interpreter)
            markAssigned(top.body);
            need(vars.size() <= MAX_VARS && grids.size() <= 8 && (HEAD + 4 * MAX_VARS + 40 + 2 * statements) * 8 < IO_BYTES);
            for (String g : grids.keySet()) need(!vars.containsKey(g)); // an array of pixels is no number or text here
            for (String w : words) need(!vars.containsKey(w)); // put 5 into one in the loop: one is the constant only until then
            for (Var v : vars.values()) { v.v = e.local(); byValue.put(v.v, v); }
            for (Var v : scopedVars) { v.v = e.local(); byValue.put(v.v, v); }
            for (Object[] in : inputs) ((TalkWasmStatements.Input) in[0]).value = ((Var) in[1]).v;
            f0 = HEAD + 3 * vars.size(); g0 = f0 + vars.size(); l0 = g0 + 5 * grids.size();
            fuel = e.slots++; counter = e.slots++; bound = e.slots++; lastCall = e.slots++;
            TalkWasm.Bytes b = e.b;
            load(0, counter); load(1, bound); load(3, fuel);
            for (Var v : vars.values()) {
                load(HEAD + 3 * v.index, v.v.number); load(HEAD + 3 * v.index + 1, v.v.real); load(HEAD + 3 * v.index + 2, v.v.format);
            }
            if (top.counter != null) loopCounters.add(top.counter.name);
            for (Var v : vars.values()) {
                if (v.scoped || assigned.contains(v.name) || loopCounters.contains(v.name)) continue;
                v.wholeAtEntry = e.slots++;
                TalkWasmStatements.Value x = v.v;
                b.get(x.real).number(0).op(0x61);
                b.get(x.number).get(x.number).op(0x9d).op(0x61).op(0x71);
                b.get(x.number).number(TalkWasmStatements.Ints.MIN).op(0x66).op(0x71);
                b.get(x.number).number(TalkWasmStatements.Ints.MAX).op(0x65).op(0x71);
                b.op(0xb8).set(v.wholeAtEntry);
            }
            if (pixels) { logBase = e.slots++; logCap = e.slots++; load(4, logBase); load(5, logCap); }
            for (GridVar g : grids.values()) {
                g.base = e.slots++; g.rows = e.slots++; g.columns = e.slots++;
                load(g0 + 5 * g.index, g.base); load(g0 + 5 * g.index + 1, g.rows); load(g0 + 5 * g.index + 2, g.columns);
                if (g.kind != PIXELS) { g.tags = e.slots++; b.get(g.rows).get(g.columns).op(0xa2).number(8).op(0xa2).get(g.base).op(0xa0).set(g.tags); }
            }
            for (GridVar g : grids.values()) // the whole array counts as written (the interpreter reads it back once, when it reads it)
                if (g.written) {
                    int slot = g0 + 5 * g.index;
                    b.op(0x41).op(0).number(0).op(0x39).u(3).u((slot + 3) * 8);
                    b.op(0x41).op(0).number(1e18).op(0x39).u(3).u((slot + 4) * 8);
                }
            b.op(0x03).op(0x40); int topLabel = push();
            checkpoint();
            switch (top.kind) {
                case WITH: b.get(counter).get(bound).op(top.down ? 0x63 : 0x64); returnIf(0); break;
                case TIMES: b.get(counter).get(bound).op(0x66); returnIf(0); break;
                case WHILE: condition(top.condition); b.op(0x45); returnIf(0); break;
                case UNTIL: condition(top.condition); returnIf(0); break;
                default: break;
            }
            b.get(fuel).number(0).op(0x65); returnIf(2);
            charge();
            if (top.kind == WITH) { setCounter(top.counter, counter); cacheCells(top.counter, counter, top.body); }
            b.op(0x02).op(0x40); int next = push();
            loops.add(new LoopLabels(true, -1, next));
            if (top.kind == WITH) counters.add(top.counter.name);
            body(top.body);
            if (top.kind == WITH) counters.remove(counters.size() - 1);
            loops.remove(loops.size() - 1);
            b.op(0x0b); pop();
            if (top.kind == WITH || top.kind == TIMES) b.get(counter).number(top.down ? -1 : 1).op(0xa0).set(counter);
            br(topLabel);
            b.op(0x0b); pop();
            b.number(Double.NaN).op(0x0b);
            need((long) (l0 + 2 * literals.size()) * 8 <= IO_BYTES);
            TalkWasm.Bytes module = new TalkWasm.Bytes().data(new byte[]{0, 97, 115, 109, 1, 0, 0, 0});
            // types: run () -> f64, pow (f64 f64) -> f64, random () -> f64, canon (f64 f64 f64 i32) -> i32, undo () -> ();
            // functions 0 pow, 1 random, 2 run, 3 canon, 4 undo (the last two with pixels only)
            module.section(1, new TalkWasm.Bytes().u(5).op(0x60).u(0).u(1).op(0x7c).op(0x60).u(2).op(0x7c).op(0x7c).u(1).op(0x7c)
                    .op(0x60).u(0).u(1).op(0x7c).op(0x60).u(4).op(0x7c).op(0x7c).op(0x7c).op(0x7f).u(1).op(0x7f).op(0x60).u(0).u(0));
            // the memory is the one all loop modules share (env.mem): io from byte 0, then arrays of pixels (TalkWasm.Store)
            module.section(2, new TalkWasm.Bytes().u(3).text("math").text("pow").op(0).u(1).text("math").text("random").op(0).u(2)
                    .text("env").text("mem").op(2).op(0).u(1));
            module.section(3, pixels ? new TalkWasm.Bytes().u(3).u(0).u(3).u(4) : new TalkWasm.Bytes().u(1).u(0));
            if (pixels) module.section(6, new TalkWasm.Bytes().u(1).op(0x7f).op(1).op(0x41).op(0).op(0x0b)); // the log's length
            module.section(7, pixels ? new TalkWasm.Bytes().u(3).text("run").op(0).u(2).text("mem").op(2).u(0).text("undo").op(0).u(4)
                    : new TalkWasm.Bytes().u(2).text("run").op(0).u(2).text("mem").op(2).u(0));
            TalkWasm.Bytes code = new TalkWasm.Bytes().u(1).u(e.slots).op(0x7c).data(b.toByteArray());
            TalkWasm.Bytes bodies = new TalkWasm.Bytes().u(pixels ? 3 : 1).u(code.size()).data(code.toByteArray());
            if (pixels) {
                TalkWasm.Bytes canon = canonBody(), undo = undoBody();
                bodies.u(canon.size()).data(canon.toByteArray()).u(undo.size()).data(undo.toByteArray());
            }
            module.section(10, bodies);
            need(module.size() <= 65536);
            TalkWasm.Code compiled = TalkWasm.backend.compile(module.toByteArray());
            return compiled == null ? null : new Plan(compiled, this);
        }

        // ---- parsing ----
        Tokens tokens(int l) throws xTalkException {
            OObject code = TTalk.codeOf(object, script);
            if (code != null && code.stringList != null && l < code.stringList.length && code.stringList[l] != null) return new Tokens(code.stringList[l], code.typeList[l]);
            return tokenize(script.get(l), true); // not run yet: as the interpreter would split it now, without declaring anything
        }
        Tokens tokenize(String text, boolean command) throws xTalkException {
            MemoryData scratch = new MemoryData();
            scratch.treeset = new TreeSet<>(memory.treeset);
            scratch.notDeclared = memory.notDeclared;
            if (scope != null) scratch.globals = memory.globals;
            ArrayList<String> w = new ArrayList<>();
            ArrayList<TTalk.wordType> t = new ArrayList<>();
            TTalk.tokenize(text, w, t, scratch, command);
            return new Tokens(w, t);
        }
        Var var(String name) {
            name = name.toLowerCase(java.util.Locale.ROOT);
            if (scope != null) {
                need(name.equals("it") || TalkWasmStatements.variable(name));
                need(TTalk.funcSet == null || !TTalk.funcSet.contains(name));
                need(TTalk.propertySet == null || !TTalk.propertySet.contains(name));
                Var v = scope.names.get(name);
                if (v == null) {
                    if (scope.globals.contains(name)) v = globalVar(name);
                    else { v = scoped(name); scope.callee.locals.add(v); }
                    scope.names.put(name, v);
                }
                if (!v.scoped) { if (touched != null) touched.add(v.name); if (reads != null) reads.add(v.name); }
                return v;
            }
            if (touched != null) touched.add(name);
            need(name.equals("it") || TalkWasmStatements.variable(name));
            need(TTalk.funcSet == null || !TTalk.funcSet.contains(name));
            need(TTalk.propertySet == null || !TTalk.propertySet.contains(name));
            Var v = vars.get(name);
            if (v == null) vars.put(name, v = new Var(name, vars.size()));
            return v;
        }
        /** A global an inlined handler declared: the loop's handler's variable when it sees that global too, else its own */
        Var globalVar(String name) {
            if (loopMemory.seesGlobal(name)) {
                seenGlobals.add(name);
                Var v = vars.get(name);
                if (v == null) vars.put(name, v = new Var(name, vars.size()));
                return v;
            }
            String key = GLOBAL_MARK + name;
            Var v = vars.get(key);
            if (v == null) vars.put(key, v = new Var(key, vars.size()));
            return v;
        }
        Var scoped(String name) {
            Var v = new Var(SCOPED_MARK + scope.callee.entry.name + "#" + scopedCount++ + ":" + name, -1);
            v.scoped = true;
            scopedVars.add(v);
            return v;
        }
        /** An array's key among grids: its name, or (a global of an inlined handler the loop's handler does not see) marked */
        String gridKey(String name) {
            name = name.toLowerCase(java.util.Locale.ROOT);
            if (scope == null) return name;
            need(scope.globals.contains(name)); // an inlined handler's own (local) arrays: not here
            if (loopMemory.seesGlobal(name)) { seenGlobals.add(name); return name; }
            return GLOBAL_MARK + name;
        }
        // ---- arrays of pixels (TalkPixels): px[y][x], item n of a pixel, put … into px[y][x] ----
        boolean is(Tokens k, int i, String word) { return k.t.get(i) != TTalk.wordType.STRING && k.w.get(i).equals(word); }
        boolean is(TalkWasmStatements.Parser p, int i, String word) { return i < p.end && p.types.get(i) != TTalk.wordType.STRING && p.words.get(i).equals(word); }
        /** The array variable: its kind from what it holds now (a 2-D access: pixels, else numbers), checked again at entry */
        GridVar grid(String name, boolean twoD) {
            name = name.toLowerCase(java.util.Locale.ROOT);
            need(!name.equals("it") && TalkWasmStatements.variable(name));
            need(TTalk.funcSet == null || !TTalk.funcSet.contains(name));
            need(TTalk.propertySet == null || !TTalk.propertySet.contains(name));
            String key = gridKey(name);
            GridVar g = grids.get(key);
            if (g == null) {
                LiveNode node;
                try { node = key.charAt(0) == GLOBAL_MARK ? TTalk.liveCollection(TTalk.globalData, name) : TTalk.liveCollection(loopMemory, name); }
                catch (xTalkException ex) { throw new TalkWasmStatements.Reject(); }
                need(node != null);
                int kind = !twoD ? (node.numVector() != null ? VECTOR : -1)
                        : node.pixelGrid() != null ? PIXELS : node.numGrid() != null ? MATRIX : -1;
                need(kind >= 0);
                grids.put(key, g = new GridVar(key, grids.size(), kind));
                if (kind == PIXELS) items = true;
            }
            need((g.kind == VECTOR) == !twoD);
            pixels = true;
            return g;
        }
        /** A word naming an array variable: VARIABLE, or (in text the interpreter tokenizes again: an if's condition, a one-line
         *  branch) an unresolved word that is a variable of the handler or a global it declared */
        boolean arrayWord(String word, TTalk.wordType type) {
            if (type == TTalk.wordType.VARIABLE) return true;
            if (type != TTalk.wordType.X) return false;
            String name = word.toLowerCase(java.util.Locale.ROOT);
            return memory.treeset.contains(name) || memory.seesGlobal(name) && TTalk.globalData.treeset.contains(name);
        }
        /** The ] closing the [ at open, before end */
        int close(Tokens k, int open, int end) {
            int depth = 0;
            for (int i = open; i < end; i++) {
                if (is(k, i, "[")) depth++;
                else if (is(k, i, "]") && --depth == 0) return i;
            }
            throw new TalkWasmStatements.Reject();
        }
        /** The [ opening the ] at close, after from */
        int open(Tokens k, int from, int close) {
            int depth = 0;
            for (int i = close; i > from; i--) {
                if (is(k, i, "]")) depth++;
                else if (is(k, i, "[") && --depth == 0) return i;
            }
            throw new TalkWasmStatements.Reject();
        }
        TalkWasmStatements.Node sub(Tokens k, int from, int to) {
            need(from < to);
            TalkWasmStatements.Parser p = parser(k, from, to, false);
            TalkWasmStatements.Node n = p.parse();
            register(p);
            return n;
        }
        /** The parser's own atoms of loop modules */
        TalkWasmStatements.Node access(TalkWasmStatements.Parser p) {
            if (p.types.get(p.at) == TTalk.wordType.STRING) return null;
            Tokens k = new Tokens(p.words, p.types);
            TTalk.wordType type0 = p.types.get(p.at);
            if ((type0 == TTalk.wordType.USER_FUNC || type0 == TTalk.wordType.X) && is(p, p.at + 1, "(")
                    && (TTalk.funcSet == null || !TTalk.funcSet.contains(p.words.get(p.at).toLowerCase(java.util.Locale.ROOT))))
                return functionCall(p);
            if (p.types.get(p.at) == TTalk.wordType.X && !is(p, p.at + 1, "(") && !is(p, p.at + 1, "[")
                    && !(p.at + 1 < p.end && p.words.get(p.at + 1).equalsIgnoreCase("of"))) {
                // a condition's first word (if x = 3 then …): the tokenizer leaves it unresolved; the interpreter reads the variable
                String name = p.words.get(p.at).toLowerCase(java.util.Locale.ROOT);
                if (memory.treeset.contains(name) && TalkWasmStatements.variable(name)) { p.at++; return p.input(name); }
                return null;
            }
            if (p.words.get(p.at).equalsIgnoreCase("item") && p.types.get(p.at) == TTalk.wordType.CHUNK) {
                // item <1-4> of <variable> | of <array>[y][x]: the one pixel's component
                need(p.at + 3 < p.end + 1 && p.at + 2 < p.end && p.words.get(p.at + 2).equalsIgnoreCase("of") && p.types.get(p.at + 2) != TTalk.wordType.STRING);
                String index = p.words.get(p.at + 1).toLowerCase(java.util.Locale.ROOT);
                TTalk.wordType type = p.types.get(p.at + 1);
                int n = type == TTalk.wordType.STRING ? (index.matches("[1-4]") ? index.charAt(0) - '0' : 0)
                        : type == TTalk.wordType.CONST ? java.util.List.of("one", "two", "three", "four").indexOf(index) + 1 : 0;
                need(n >= 1);
                p.at += 3;
                need(p.at < p.end);
                TalkWasmStatements.Node base = element(p, k);
                if (base == null) {
                    String name = p.words.get(p.at).toLowerCase(java.util.Locale.ROOT);
                    need(p.types.get(p.at) == TTalk.wordType.VARIABLE && TalkWasmStatements.variable(name));
                    base = p.input(name);
                    p.at++;
                }
                pixels = true; items = true;
                return new Item(base, n);
            }
            return element(p, k);
        }
        /** <variable>[y][x], or null when the parser is at no such access */
        TalkWasmStatements.Node element(TalkWasmStatements.Parser p, Tokens k) {
            if (!arrayWord(p.words.get(p.at), p.types.get(p.at)) || !is(p, p.at + 1, "[")) return null;
            String name = p.words.get(p.at);
            int open1 = p.at + 1, close1 = close(k, open1, p.end);
            if (!is(p, close1 + 1, "[")) { // x[i]: an array of numbers
                GridVar g = grid(name, false);
                TalkWasmStatements.Node x = sub(k, open1 + 1, close1);
                p.at = close1 + 1;
                return new NumAt(g, null, x);
            }
            GridVar g = grid(name, true);
            int open2 = close1 + 1, close2 = close(k, open2, p.end);
            need(!is(p, close2 + 1, "["));
            TalkWasmStatements.Node y = sub(k, open1 + 1, close1), x = sub(k, open2 + 1, close2);
            p.at = close2 + 1;
            return g.kind == PIXELS ? new PixelAt(g, y, x) : new NumAt(g, y, x);
        }
        Stmt putPixel(Tokens k, int from, int to) {
            {
                int close = to - 1, open = open(k, from, close);
                if (!is(k, open - 1, "]")) { // put … into x[i]
                    need(open - 2 > from && arrayWord(k.w.get(open - 1), k.t.get(open - 1)) && is(k, open - 2, "into"));
                    GridVar g = grid(k.w.get(open - 1), false);
                    commands.add("put");
                    TalkWasmStatements.Node value = numValue(k, from + 1, open - 2);
                    return new PutNum(g, null, sub(k, open + 1, close), value);
                }
                int close1 = open - 1, open1 = open(k, from, close1);
                need(open1 - 2 > from && arrayWord(k.w.get(open1 - 1), k.t.get(open1 - 1)) && is(k, open1 - 2, "into"));
                LiveNode node;
                try { node = TTalk.liveCollection(memory, k.w.get(open1 - 1)); } catch (xTalkException ex) { throw new TalkWasmStatements.Reject(); }
                GridVar known = grids.get(gridKey(k.w.get(open1 - 1)));
                if (known != null ? known.kind == MATRIX : node != null && node.pixelGrid() == null && node.numGrid() != null) {
                    GridVar g = grid(k.w.get(open1 - 1), true);
                    commands.add("put");
                    TalkWasmStatements.Node value = numValue(k, from + 1, open1 - 2);
                    return new PutNum(g, sub(k, open1 + 1, close1), sub(k, open + 1, close), value);
                }
            }
            int close2 = to - 1, open2 = open(k, from, close2);
            need(open2 - 1 > from && is(k, open2 - 1, "]"));
            int close1 = open2 - 1, open1 = open(k, from, close1);
            need(open1 - 2 > from && k.t.get(open1 - 1) == TTalk.wordType.VARIABLE && is(k, open1 - 2, "into"));
            PutPixel s = new PutPixel(grid(k.w.get(open1 - 1), true));
            need(s.grid.kind == PIXELS);
            commands.add("put");
            int first = from + 1, last = open1 - 2;
            need(first < last);
            ArrayList<Integer> joins = new ArrayList<>();
            int depth = 0;
            for (int i = first; i < last; i++) {
                if (is(k, i, "(")) depth++; else if (is(k, i, ")")) depth--;
                else if (depth == 0 && is(k, i, "&")) joins.add(i);
                need(!is(k, i, "&&"));
            }
            if (!joins.isEmpty()) {
                // r & "," & g & "," & b & "," & a, also v & "," & v & "," & v & ",255", r & comma & …: each of the four
                // components one whole-number expression or literal digits, the commas from literals
                ArrayList<TalkWasmStatements.Node> parts = new ArrayList<>();
                TalkWasmStatements.Node part = null;
                StringBuilder digits = new StringBuilder();
                boolean any = false; // the current component has something
                int start = first;
                for (int piece = 0; piece <= joins.size(); piece++) {
                    int end = piece < joins.size() ? joins.get(piece) : last;
                    need(end > start);
                    String text = null;
                    if (end == start + 1 && k.t.get(start) == TTalk.wordType.STRING) text = k.w.get(start);
                    else if (end == start + 1 && k.t.get(start) == TTalk.wordType.CONST && k.w.get(start).equalsIgnoreCase("comma")) text = ",";
                    if (text != null) {
                        for (int i = 0; i < text.length(); i++) {
                            char ch = text.charAt(i);
                            if (ch == ',') {
                                need(any);
                                parts.add(part != null ? part : new TalkWasmStatements.Constant(digits.toString()));
                                part = null; digits.setLength(0); any = false;
                            } else {
                                need(ch >= '0' && ch <= '9' && part == null);
                                digits.append(ch); any = true;
                            }
                        }
                    } else {
                        need(!any);
                        part = expression(k, start, end); any = true;
                    }
                    start = end + 1;
                }
                need(any);
                parts.add(part != null ? part : new TalkWasmStatements.Constant(digits.toString()));
                need(parts.size() == 4);
                s.parts = parts.toArray(new TalkWasmStatements.Node[0]);
            } else {
                if (last == first + 1 && k.t.get(first) == TTalk.wordType.STRING) { s.constant = TalkPixels.canonical(k.w.get(first)); need(s.constant >= 0); }
                else {
                    s.value = expression(k, first, last);
                    need(s.value instanceof TalkWasmStatements.Input || s.value instanceof PixelAt);
                }
            }
            s.y = sub(k, open1 + 1, close1);
            s.x = sub(k, open2 + 1, close2);
            return s;
        }

        /** item n of a pixel: its red, green, blue or alpha, a whole number 0-255 whose text is its digits */
        final class Item implements TalkWasmStatements.Node {
            final TalkWasmStatements.Node base; final int n;
            Item(TalkWasmStatements.Node base, int n) { this.base = base; this.n = n; }
            public TalkWasmStatements.Value emit(TalkWasmStatements.Emitter em) {
                TalkWasm.Bytes b = e.b;
                TalkWasmStatements.Value v = base.emit(e);
                if (!(base instanceof PixelAt)) { b.get(v.number).get(v.number).op(0x61).get(v.real).number(1).op(0x63).op(0x72); e.bail(); } // no pixel's text
                TalkWasmStatements.Value out = e.local();
                b.get(v.real).number(1).op(0xa1).op(0xab);
                int shift = n == 1 ? 16 : n == 2 ? 8 : n == 3 ? 0 : 24;
                if (shift > 0) b.op(0x41).u(shift).op(0x76);
                if (n != 4) { b.op(0x41); sleb(b, 255); b.op(0x71); }
                b.op(0xb8).set(out.number).number(0).set(out.real).number(0).set(out.format);
                return out;
            }
        }
        /** The value put into an element of numbers: a number expression, a literal, a variable or another element (no text) */
        TalkWasmStatements.Node numValue(Tokens k, int from, int to) {
            need(from < to);
            for (int i = from; i < to; i++) need(!is(k, i, "&") && !is(k, i, "&&"));
            TalkWasmStatements.Node v = expression(k, from, to);
            if (v instanceof TalkWasmStatements.Constant c) need(c.text != null && TalkNumbers.number(c.text) == TalkNumbers.number(c.text));
            need(!(v instanceof PixelAt));
            return v;
        }
        /** x[i] / u[y][x] of an array of numbers: its number, real when it has a fraction, format NUMCELL - its tag */
        final class NumAt implements TalkWasmStatements.Node {
            final GridVar grid; final TalkWasmStatements.Node y, x;
            /** the value is copied (into a variable or an element): its tag is read too; else only its number counts */
            boolean tagged;
            NumAt(GridVar grid, TalkWasmStatements.Node y, TalkWasmStatements.Node x) { this.grid = grid; this.y = y; this.x = x; }
            public boolean computed() { return false; }
            public TalkWasmStatements.Value emit(TalkWasmStatements.Emitter em) {
                TalkWasm.Bytes b = e.b;
                TalkWasmStatements.Value out = e.local();
                int[] cached = cachedCell(grid, y, x);
                if (cached != null) b.get(cached[0]); // the address of x[i] for this pass of i's loop
                else { int i = cell(grid, y, x); b.get(i).number(8).op(0xa2).get(grid.base).op(0xa0); if (tagged) { cached = new int[]{-1, e.slots++}; b.get(i).number(4).op(0xa2).get(grid.tags).op(0xa0).set(cached[1]); } }
                b.op(0xab).op(0x2b).u(3).u(0).set(out.number);
                b.get(out.number).op(0x9d).get(out.number).op(0x62).op(0xb8).set(out.real);
                if (tagged) b.number(NUMCELL).get(cached[1]).op(0xab).op(0x28).u(2).u(0).op(0xb7).op(0xa1).set(out.format);
                else b.number(0).set(out.format);
                return out;
            }
        }
        /** Per pass of a repeat with c: for each 1-D array read or written as a[c] in its body (c set by nothing else), the
         *  bounds check and the element's addresses once, at the pass's start. A pass where c is out of an array's range (even
         *  for an access that would not run) is the interpreter's. */
        final java.util.HashMap<String, int[]> cellCache = new java.util.HashMap<>();
        void cacheCells(Var counter, int local, ArrayList<Stmt> body) {
            if (assigned.contains(counter.name)) return;
            java.util.LinkedHashSet<GridVar> used = new java.util.LinkedHashSet<>();
            for (Stmt st : body) usesOf(st, counter, used);
            for (GridVar g : used) {
                upTo(local, g.columns);
                int a = e.slots++, t = e.slots++;
                e.b.get(local).number(1).op(0xa1).set(t);
                e.b.get(t).number(8).op(0xa2).get(g.base).op(0xa0).set(a);
                e.b.get(t).number(4).op(0xa2).get(g.tags).op(0xa0).set(t);
                cellCache.put(g.index + ":" + counter.name, new int[]{a, t});
            }
        }
        boolean isCounter(TalkWasmStatements.Node n, Var counter) {
            return n instanceof TalkWasmStatements.Input in && byValue.get(in.value) == counter;
        }
        void usesOf(Object o, Var counter, java.util.Set<GridVar> used) {
            if (o == null) return;
            if (o instanceof NumAt n) { if (n.y == null && isCounter(n.x, counter)) used.add(n.grid); usesOf(n.y, counter, used); usesOf(n.x, counter, used); }
            else if (o instanceof PutNum p) { if (p.y == null && isCounter(p.x, counter)) used.add(p.grid); usesOf(p.y, counter, used); usesOf(p.x, counter, used); usesOf(p.value, counter, used); }
            else if (o instanceof TalkWasmStatements.Operation op) { usesOf(op.left, counter, used); usesOf(op.right, counter, used); }
            else if (o instanceof TalkWasmStatements.Function f) { for (TalkWasmStatements.Node a : f.arguments) usesOf(a, counter, used); }
            else if (o instanceof TalkWasmStatements.Random rn) usesOf(rn.argument, counter, used);
            else if (o instanceof Item it) usesOf(it.base, counter, used);
            else if (o instanceof PixelAt px) { usesOf(px.y, counter, used); usesOf(px.x, counter, used); }
            else if (o instanceof Assign a) usesOf(a.expression, counter, used);
            else if (o instanceof PutPixel pp) { usesOf(pp.y, counter, used); usesOf(pp.x, counter, used); usesOf(pp.value, counter, used); if (pp.parts != null) for (TalkWasmStatements.Node n : pp.parts) usesOf(n, counter, used); }
            else if (o instanceof CharOf co) usesOf(co.index, counter, used);
            else if (o instanceof If i) { for (Cond c : i.conditions) usesOf(c, counter, used); for (ArrayList<Stmt> b : i.bodies) for (Stmt st : b) usesOf(st, counter, used); }
            else if (o instanceof Loop l) { usesOf(l.from, counter, used); usesOf(l.to, counter, used); usesOf(l.condition, counter, used); if (l.body != null) for (Stmt st : l.body) usesOf(st, counter, used); }
            else if (o instanceof Compare c) { usesOf(c.left, counter, used); usesOf(c.right, counter, used); }
            else if (o instanceof Logic lg) { usesOf(lg.left, counter, used); usesOf(lg.right, counter, used); }
            else if (o instanceof Inline in) usesOf(in.callee, counter, used);
            else if (o instanceof CallNode cn) usesOf(cn.callee, counter, used);
            else if (o instanceof Callee c) { for (TalkWasmStatements.Node a : c.args) usesOf(a, counter, used); for (Stmt st : c.body) usesOf(st, counter, used); }
            else if (o instanceof Return r && r.value != null) usesOf(r.value, counter, used);
        }
        /** {address, tag address} of x[c] cached for this pass, or null */
        int[] cachedCell(GridVar g, TalkWasmStatements.Node y, TalkWasmStatements.Node x) {
            if (y != null || !(x instanceof TalkWasmStatements.Input in)) return null;
            Var v = byValue.get(in.value);
            if (v == null || !counters.contains(v.name) || assigned.contains(v.name)) return null;
            return cellCache.get(g.index + ":" + v.name);
        }
        /** The cell index (from 0, as an f64 local) of x[i] / u[y][x]: the keys read in order, each a whole number within the array */
        int cell(GridVar g, TalkWasmStatements.Node yNode, TalkWasmStatements.Node xNode) {
            int i = e.slots++;
            if (yNode == null) {
                int x = whole(xNode);
                upTo(x, g.columns);
                e.b.get(x).number(1).op(0xa1).set(i);
                return i;
            }
            int y = whole(yNode);
            upTo(y, g.rows);
            int x = whole(xNode);
            upTo(x, g.columns);
            e.b.get(y).number(1).op(0xa1).get(g.columns).op(0xa2).get(x).op(0xa0).number(1).op(0xa1).set(i);
            return i;
        }
        /** c = the number an element gets when the interpreter puts computed number x there: its numberFormat text read back
         *  (6 decimals, rounded as HzNumbers.format rounds: the exact binary value, ties to even; whole numbers as they are).
         *  A fraction past FRACTION or a whole number past 2^31 is the interpreter's pass. The product p = x * 1e6 rounds the
         *  same way as the exact one unless its fraction is exactly .5: then the product's own rounding error (Dekker's split
         *  of x, exact as 1e6 has 20 bits) decides. */
        void elementNumber(int x, int c) {
            TalkWasm.Bytes b = e.b;
            b.get(x).op(0x9d).get(x).op(0x61).op(0x04).op(0x40);
              b.get(x).op(0x99).number(TalkNumbers.WHOLE).op(0x64); e.bail();
              b.get(x).set(c);
            b.op(0x05);
              b.get(x).op(0x99).number(TalkNumbers.FRACTION).op(0x63).op(0x45); e.bail();
              int p = e.slots++, lo = e.slots++, hi = e.slots++, err = e.slots++;
              b.get(x).number(1e6).op(0xa2).set(p);
              b.get(p).op(0x9c).set(lo);
              b.get(p).get(lo).op(0xa1).number(0.5).op(0x61).op(0x04).op(0x7c);
                // err = exact(x * 1e6) - p: x = hi + low (26 bits each), each part times 1e6 exact
                b.get(x).number(134217729).op(0xa2).set(hi);
                b.get(hi).get(hi).get(x).op(0xa1).op(0xa1).set(hi);
                b.get(hi).number(1e6).op(0xa2).get(p).op(0xa1).get(x).get(hi).op(0xa1).number(1e6).op(0xa2).op(0xa0).set(err);
                // above the tie: lo + 1, below: lo, exactly on it: the even one
                b.get(lo).number(1).op(0xa0);
                b.get(lo);
                b.get(err).number(0).op(0x63);
                b.get(err).number(0).op(0x61).get(lo).number(0.5).op(0xa2).op(0x9c).number(2).op(0xa2).get(lo).op(0x61).op(0x71); // err = 0, lo even
                b.op(0x72).op(0x45).op(0x1b); // neither below the tie nor on it with lo even: lo + 1
              b.op(0x05);
                b.get(p).op(0x9e);
              b.op(0x0b);
              b.number(1e6).op(0xa3).get(x).op(0xa6).set(c); // x's sign: a negative number rounded to 0 is "-0"
            b.op(0x0b);
        }
        void putNum(PutNum s) {
            TalkWasm.Bytes b = e.b;
            int c = e.slots++, tag = e.slots++;
            TalkWasmStatements.Node n = s.value;
            if (n instanceof NumAt na) na.tagged = true;
            if (n instanceof TalkWasmStatements.Constant k) {
                double d = TalkNumbers.number(k.text);
                int t = TalkNumbers.literalTag(k.text);
                b.number(d).set(c).number(t == 0 ? 1 : t).set(tag);
            } else if (n instanceof NumAt) {
                TalkWasmStatements.Value v = n.emit(e);
                b.get(v.number).set(c).number(NUMCELL).get(v.format).op(0xa1).number(1).op(0xa5).set(tag); // tag 0 (its own cached text) is 1 elsewhere
            } else if (n instanceof Item) {
                TalkWasmStatements.Value v = n.emit(e);
                b.get(v.number).set(c).number(1).set(tag);
            } else if (n instanceof TalkWasmStatements.Input || n instanceof CallNode) {
                TalkWasmStatements.Value v = n instanceof TalkWasmStatements.Input in ? in.value : n.emit(e);
                // an element's value: its tag; computed (1, 2): the element text of it; a counter, item: its digits; literal k: its tag
                b.get(v.format).number(NUMCELL).op(0x65).op(0x04).op(0x40);
                  b.get(v.number).set(c).number(NUMCELL).get(v.format).op(0xa1).number(1).op(0xa5).set(tag);
                b.op(0x05);
                  b.get(v.format).number(1).op(0x61).get(v.format).number(2).op(0x61).op(0x72).op(0x04).op(0x40);
                    elementNumber(v.number, c); b.number(1).set(tag);
                  b.op(0x05);
                    b.get(v.format).number(3).op(0x61).get(v.format).number(ITEM).op(0x61).op(0x72).op(0x04).op(0x40);
                      b.get(v.number).set(c).number(1).set(tag);
                    b.op(0x05);
                      b.get(v.format).number(4).op(0x66).get(v.format).number(4 + 32768).op(0x63).op(0x71).op(0x45); e.bail(); // text, entry text, pixel
                      b.get(v.format).number(4).op(0xa1).op(0xaa).op(0x41).op(16).op(0x6c).op(0x2b).u(3).u(l0 * 8 + 8).set(tag);
                      b.get(tag).number(0).op(0x63); e.bail(); // a literal that is no element text of a number
                      b.get(v.number).set(c);
                    b.op(0x0b);
                  b.op(0x0b);
                b.op(0x0b);
            } else {
                TalkWasmStatements.Value v = n.emit(e);
                elementNumber(v.number, c);
                b.number(1).set(tag);
            }
            int a, ta;
            int[] cached = cachedCell(s.grid, s.y, s.x);
            if (cached != null) { a = cached[0]; ta = cached[1]; }
            else {
                int i = cell(s.grid, s.y, s.x);
                a = e.slots++; ta = e.slots++;
                b.get(i).number(8).op(0xa2).get(s.grid.base).op(0xa0).set(a);
                b.get(i).number(4).op(0xa2).get(s.grid.tags).op(0xa0).set(ta);
            }
            b.op(0x23).u(0).op(0x41).op(3).op(0x6a).op(0xb8).get(logCap).op(0x64); e.bail(); // the log is full: this pass is the interpreter's
            for (int k = 0; k < 3; k++) { // (address, word before) of both halves and the tag
                int word = k == 2 ? ta : a, off = k == 1 ? 4 : 0;
                logEntry(); b.get(word).op(0xab); if (off > 0) b.op(0x41).op(off).op(0x6a); b.op(0x36).u(2).u(0);
                logEntry(); b.get(word).op(0xab).op(0x28).u(2).u(off).op(0x36).u(2).u(4);
                b.op(0x23).u(0).op(0x41).op(1).op(0x6a).op(0x24).u(0);
            }
            b.get(a).op(0xab).get(c).op(0x39).u(3).u(0);
            b.get(ta).op(0xab).get(tag).op(0xaa).op(0x36).u(2).u(0);
        }
        /** px[y][x]: the pixel's text, as NaN and real = ARGB + 1 */
        final class PixelAt implements TalkWasmStatements.Node {
            final GridVar grid; final TalkWasmStatements.Node y, x;
            PixelAt(GridVar grid, TalkWasmStatements.Node y, TalkWasmStatements.Node x) { this.grid = grid; this.y = y; this.x = x; }
            public boolean computed() { return false; }
            public TalkWasmStatements.Value emit(TalkWasmStatements.Emitter em) {
                TalkWasm.Bytes b = e.b;
                int a = address(grid, y, x);
                TalkWasmStatements.Value out = e.local();
                b.number(Double.NaN).set(out.number);
                b.get(a).op(0xab).op(0x28).u(2).u(0).op(0xb8).number(1).op(0xa0).set(out.real);
                b.number(0).set(out.format);
                return out;
            }
        }
        /** A local holding the whole number a value's text is (Integer.toString's form, 0 to 2^31-1); else the pass is given back */
        int whole(TalkWasmStatements.Node n) {
            TalkWasm.Bytes b = e.b;
            int out = e.slots++;
            if (n instanceof TalkWasmStatements.Constant c) {
                need(c.text != null && wholeText(c.text) && c.number >= 0);
                b.number(c.number).set(out);
                return out;
            }
            need(!(n instanceof PixelAt));
            if (n instanceof NumAt) { // its text is its digits when it is a whole number 0…2^31-1 (not -0)
                TalkWasmStatements.Value v = n.emit(e);
                b.get(v.real).number(0).op(0x62).number(1).get(v.number).op(0xa6).number(0).op(0x63).op(0x72).get(v.number).number(0).op(0x63).op(0x72); e.bail();
                b.get(v.number).set(out);
                return out;
            }
            if (staticWhole(n)) { // y - 1, x + dx…: whole numbers of counters and literals (callers check the range, so no overflow matters)
                emitWhole(n);
                b.set(out);
                b.number(1).get(out).op(0xa6).number(0).op(0x63); e.bail(); // -0 (0 * -1): its text is "-0"
                return out;
            }
            if (n instanceof TalkWasmStatements.Operation && TalkWasmStatements.Ints.bound(n, this::staticWhole) != null) {
                // a whole-number expression as plain doubles (TalkWasmStatements.Ints); negative or -0: the pass goes back
                double[] r = TalkWasmStatements.Ints.emit(e, n, this::staticWhole, this::wholeAtEntry);
                b.get((int) r[2]).set(out);
                b.number(1).get(out).op(0xa6).number(0).op(0x63); e.bail();
                known.put(out, new double[]{Math.max(0, r[0]), r[1]});
                return out;
            }
            TalkWasmStatements.Value v = n.emit(e);
            if (n instanceof Item) { b.get(v.number).set(out); return out; }
            if (n instanceof TalkWasmStatements.Input && staticWhole(n)) {
                b.get(v.number).set(out); // the counter of a loop round it, set by nothing else: a whole number (format 3)
                return out;
            }
            // an integer computed here (kind 0: a 32-bit integer or -0, whose text is "-0") is its digits
            b.get(v.real).number(0).op(0x61).number(1).get(v.number).op(0xa6).number(0).op(0x64).op(0x71);
            if (n instanceof TalkWasmStatements.Input || n instanceof CallNode) {
                // a variable: computed integer (format 1), a counter, an item; else what its text is (canon)
                b.get(v.format).number(1).op(0x61).op(0x71);
                b.get(v.format).number(3).op(0x61).op(0x72).get(v.format).number(ITEM).op(0x61).op(0x72);
                // a value from an array of numbers: digits when whole (real 0) and not -0
                b.get(v.format).number(NUMCELL).op(0x65).get(v.real).number(0).op(0x61).op(0x71).number(1).get(v.number).op(0xa6).number(0).op(0x64).op(0x71).op(0x72);
                b.op(0x04).op(0x7c).get(v.number).op(0x05);
                b.get(v.number).get(v.real).get(v.format).op(0x41); sleb(b, byValue.get(v).index);
                b.op(0x10).u(3).op(0xb7).op(0x0b).set(out);
            } else {
                b.op(0x04).op(0x7c).get(v.number).op(0x05).number(-1).op(0x0b).set(out); // computed: its raw text
            }
            b.get(out).number(0).op(0x63); e.bail();
            return out;
        }
        /** A whole number whose text is its digits whatever happens: a counter of a loop round it that nothing else sets, a
         *  whole literal, and + - * of those (32-bit integers in the interpreter; a result outside 32 bits fails the range
         *  check of keys and components, so the difference there never shows) */
        boolean staticWhole(TalkWasmStatements.Node n) { return staticWhole(n, 0); }
        boolean staticWhole(TalkWasmStatements.Node n, int depth) {
            if (depth > 4) return false;
            if (n instanceof TalkWasmStatements.Input in) {
                Var var = byValue.get(in.value);
                return var != null && counters.contains(var.name) && !assigned.contains(var.name);
            }
            if (n instanceof TalkWasmStatements.Constant c) return c.text != null && wholeText(c.text) && Math.abs(c.number) < 1e9;
            if (n instanceof TalkWasmStatements.Operation o)
                return o.right != null && (o.operator.equals("+") || o.operator.equals("-") || o.operator.equals("*"))
                        && staticWhole(o.left, depth + 1) && staticWhole(o.right, depth + 1);
            return false;
        }
        void emitWhole(TalkWasmStatements.Node n) {
            TalkWasm.Bytes b = e.b;
            if (n instanceof TalkWasmStatements.Input in) { b.get(in.value.number); return; }
            if (n instanceof TalkWasmStatements.Constant c) { b.number(c.number); return; }
            TalkWasmStatements.Operation o = (TalkWasmStatements.Operation) n;
            emitWhole(o.left); emitWhole(o.right);
            b.op(o.operator.equals("+") ? 0xa0 : o.operator.equals("-") ? 0xa1 : 0xa2);
        }
        int wholeAtEntry(TalkWasmStatements.Node n) {
            Var v = n instanceof TalkWasmStatements.Input in ? byValue.get(in.value) : null;
            return v == null ? -1 : v.wholeAtEntry;
        }
        /** Locals whole() filled from a whole-number expression, with its bounds: a range check within them is left out */
        final java.util.HashMap<Integer, double[]> known = new java.util.HashMap<>();
        void range(int local, double low, double high) {
            double[] k = known.get(local);
            if (k != null && k[0] >= low && k[1] <= high) return;
            e.b.get(local).number(low).op(0x63).get(local).number(high).op(0x64).op(0x72); e.bail(); }
        void upTo(int local, int high) { e.b.get(local).number(1).op(0x63).get(local).get(high).op(0x64).op(0x72); e.bail(); }
        /** The byte address of px[y][x] (the keys read in order, each a whole number within the array) */
        int address(GridVar g, TalkWasmStatements.Node yNode, TalkWasmStatements.Node xNode) {
            int y = whole(yNode);
            upTo(y, g.rows);
            int x = whole(xNode);
            upTo(x, g.columns);
            int a = e.slots++;
            e.b.get(y).number(1).op(0xa1).get(g.columns).op(0xa2).get(x).op(0xa0).number(1).op(0xa1).number(4).op(0xa2).get(g.base).op(0xa0).set(a);
            return a;
        }
        /** The log's next entry's address (an i32) */
        void logEntry() { e.b.op(0x23).u(0).op(0x41).op(8).op(0x6c).get(logBase).op(0xab).op(0x6a); }
        void putPixel(PutPixel s) {
            TalkWasm.Bytes b = e.b;
            int packed = e.slots++;
            if (s.constant >= 0) b.number((double) s.constant).set(packed);
            else if (s.value != null) {
                TalkWasmStatements.Value v = s.value.emit(e);
                b.get(v.number).get(v.number).op(0x61).get(v.real).number(1).op(0x63).op(0x72); e.bail();
                b.get(v.real).number(1).op(0xa1).set(packed);
            } else {
                int[] c = new int[4];
                for (int i = 0; i < 4; i++) { c[i] = whole(s.parts[i]); range(c[i], 0, 255); }
                b.get(c[3]).number(16777216).op(0xa2).get(c[0]).number(65536).op(0xa2).op(0xa0)
                        .get(c[1]).number(256).op(0xa2).op(0xa0).get(c[2]).op(0xa0).set(packed); // ARGB
            }
            int a = address(s.grid, s.y, s.x);
            b.op(0x23).u(0).op(0xb8).get(logCap).op(0x66); e.bail(); // the log is full: this pass is the interpreter's
            logEntry(); b.get(a).op(0xab).op(0x36).u(2).u(0);
            logEntry(); b.get(a).op(0xab).op(0x28).u(2).u(0).op(0x36).u(2).u(4);
            b.op(0x23).u(0).op(0x41).op(1).op(0x6a).op(0x24).u(0);
            b.get(a).op(0xab).get(packed).op(0xab).op(0x36).u(2).u(0);
            // written: the whole array counts as written (the interpreter reads it back once, when it reads it)
            int slot = g0 + 5 * s.grid.index;
            b.op(0x41).op(0).number(0).op(0x39).u(3).u((slot + 3) * 8);
            b.op(0x41).op(0).number(1e18).op(0x39).u(3).u((slot + 4) * 8);
        }
        /** canon(number, real, format, variable) -> the whole number whose text the value has (wholeText), else -1. format 1 with
         *  real 0: computed, an integer's digits; 3 a counter, ITEM digits; 0 the variable's text at entry, -1-k variable k's,
         *  4+k literal k's (f0/l0 flags) */
        TalkWasm.Bytes canonBody() {
            TalkWasm.Bytes c = new TalkWasm.Bytes().u(0);
            c.get(2).number(1).op(0x61).op(0x04).op(0x7f);
              c.get(1).number(0).op(0x61);
            c.op(0x05);
              c.get(2).number(3).op(0x61).get(2).number(ITEM).op(0x61).op(0x72).op(0x04).op(0x7f);
                c.op(0x41).op(1);
              c.op(0x05);
                c.get(2).number(0).op(0x61).op(0x04).op(0x7f);
                  c.get(3).op(0x41).op(8).op(0x6c).op(0x2b).u(3).u(f0 * 8).number(0).op(0x62);
                c.op(0x05);
                  c.get(2).number(-1).op(0x65).get(2).number(-vars.size()).op(0x66).op(0x71).op(0x04).op(0x7f);
                    c.number(-1).get(2).op(0xa1).op(0xaa).op(0x41).op(8).op(0x6c).op(0x2b).u(3).u(f0 * 8).number(0).op(0x62);
                  c.op(0x05);
                    c.get(2).number(4).op(0x66).get(2).number(4 + literals.size()).op(0x63).op(0x71).op(0x04).op(0x7f);
                      c.get(2).number(4).op(0xa1).op(0xaa).op(0x41).op(16).op(0x6c).op(0x2b).u(3).u(l0 * 8).number(0).op(0x62);
                    c.op(0x05).op(0x41).op(0).op(0x0b);
                  c.op(0x0b);
                c.op(0x0b);
              c.op(0x0b);
            c.op(0x0b);
            c.get(0).get(0).op(0x9d).op(0x61).op(0x71);
            c.get(0).number(0).op(0x66).op(0x71);
            c.get(0).number(2147483647d).op(0x65).op(0x71);
            c.number(1).get(0).op(0xa6).number(0).op(0x64).op(0x71); // not -0
            c.op(0x04).op(0x7f).get(0).op(0xaa).op(0x05).op(0x41).op(0x7f).op(0x0b);
            c.op(0x0b);
            return c;
        }
        /** undo(): the cells written since the pass began get their values back, last first */
        TalkWasm.Bytes undoBody() {
            TalkWasm.Bytes c = new TalkWasm.Bytes().u(0);
            c.op(0x02).op(0x40).op(0x03).op(0x40);
            c.op(0x23).u(0).op(0x45).op(0x0d).u(1);
            c.op(0x23).u(0).op(0x41).op(1).op(0x6b).op(0x24).u(0);
            Runnable entry = () -> c.op(0x23).u(0).op(0x41).op(8).op(0x6c).op(0x41).op(0).op(0x2b).u(3).u(4 * 8).op(0xab).op(0x6a);
            entry.run(); c.op(0x28).u(2).u(0);
            entry.run(); c.op(0x28).u(2).u(4);
            c.op(0x36).u(2).u(0);
            c.op(0x0c).u(0);
            c.op(0x0b).op(0x0b).op(0x0b);
            return c;
        }

        TalkWasmStatements.Parser parser(Tokens k, int from, int to, boolean comparison) {
            for (int i = from; i < to; i++) {
                String w = k.w.get(i);
                if (k.t.get(i) == TTalk.wordType.STRING) need(plain(w)); // "1e3", " 5" compare as text
                else if (k.t.get(i) == TTalk.wordType.CONST) { words.add(w); need(!comparison || !w.equals("empty")); }
            }
            TalkWasmStatements.Parser p = new TalkWasmStatements.Parser(k.w, k.t, from, to);
            p.random = true;
            p.extra = this::access;
            return p;
        }
        void register(TalkWasmStatements.Parser p) {
            for (java.util.Map.Entry<String, TalkWasmStatements.Input> in : p.inputs.entrySet()) {
                Var v = var(in.getKey());
                if (reads != null && !v.scoped) reads.add(v.name);
                inputs.add(new Object[]{in.getValue(), v});
            }
            functions.addAll(p.functions);
            words.addAll(p.functions);
        }
        TalkWasmStatements.Node expression(Tokens k, int from, int to) {
            need(from < to);
            TalkWasmStatements.Parser p = parser(k, from, to, false);
            TalkWasmStatements.Node n = p.parse();
            register(p);
            return n;
        }
        /** Text the interpreter evaluates as a string of its own (Evalution(String)): tokenized again, as an expression */
        TalkWasmStatements.Node expression(String text) throws xTalkException {
            Tokens k = tokenize(text, false);
            return expression(k, 0, k.w.size());
        }
        Cond condition(String text) throws xTalkException {
            Tokens k = tokenize(text, false);
            need(!k.w.isEmpty());
            TalkWasmStatements.Parser p = parser(k, 0, k.w.size(), true);
            Cond c = or(p);
            need(p.at == k.w.size());
            register(p);
            return c;
        }
        Cond or(TalkWasmStatements.Parser p) {
            Cond c = and(p);
            while (p.is("or")) { p.at++; c = new Logic(false, c, and(p)); }
            return c;
        }
        Cond and(TalkWasmStatements.Parser p) {
            Cond c = relation(p);
            while (p.is("and")) { p.at++; c = new Logic(true, c, relation(p)); }
            return c;
        }
        Cond relation(TalkWasmStatements.Parser p) {
            if (p.is("(")) { // (a < b) and … : a condition in parentheses, otherwise an arithmetic one
                int at = p.at, depth = p.depth;
                try {
                    p.at++;
                    Cond c = or(p);
                    need(p.is(")"));
                    p.at++;
                    if (!p.is("=") && !p.is("<") && !p.is(">") && !p.is("is") && !p.is("≠") && !p.is("≤") && !p.is("≥")) return c;
                } catch (TalkWasmStatements.Reject r) { /* arithmetic in parentheses */ }
                p.at = at; p.depth = depth;
            }
            TalkWasmStatements.Node left = p.sum();
            String op = relop(p);
            TalkWasmStatements.Node right = p.sum();
            return new Compare(op, left, right);
        }
        String relop(TalkWasmStatements.Parser p) {
            if (p.is("=")) { p.at++; return "="; }
            if (p.is("≠")) { p.at++; return "<>"; }
            if (p.is("≤")) { p.at++; return "<="; }
            if (p.is("≥")) { p.at++; return ">="; }
            if (p.is("<")) {
                p.at++;
                if (p.is("=")) { p.at++; return "<="; }
                if (p.is(">")) { p.at++; return "<>"; }
                return "<";
            }
            if (p.is(">")) { p.at++; if (p.is("=")) { p.at++; return ">="; } return ">"; }
            if (p.is("is")) {
                p.at++;
                boolean not = p.is("not");
                if (not) p.at++;
                need(!p.is("in") && !p.is("a") && !p.is("an") && !p.is("within") && !p.is("no") && !p.is("among") && !p.is("not"));
                return not ? "<>" : "=";
            }
            throw new TalkWasmStatements.Reject();
        }

        /** The repeat line: the same reading as doScriptLines */
        Loop header(Tokens k, boolean nested) throws xTalkException {
            ArrayList<String> w = k.w;
            Loop loop = new Loop();
            need(!w.isEmpty() && w.get(0).equals("repeat"));
            for (int i = 1; i < w.size(); i++) need(!w.get(i).startsWith("--"));
            if (w.size() == 1 || w.size() == 2 && w.get(1).equalsIgnoreCase("forever")) { loop.kind = FOREVER; return loop; }
            String second = w.get(1).toLowerCase(java.util.Locale.ROOT);
            need(!second.equals("for") || w.size() < 3 || !w.get(2).equalsIgnoreCase("each"));
            if (second.equals("with")) {
                need(w.size() >= 7 && w.get(3).equals("="));
                int separator = -1;
                for (int next = 4; next < w.size(); next++) {
                    if (w.get(next).equalsIgnoreCase("to")) { separator = next; break; }
                    if (w.get(next).equalsIgnoreCase("down") && next + 1 < w.size() && w.get(next + 1).equalsIgnoreCase("to")) {
                        loop.down = true; separator = next; break;
                    }
                }
                need(separator > 4);
                int rangeEnd = separator + (loop.down ? 2 : 1);
                need(rangeEnd < w.size());
                loop.kind = WITH;
                loop.counter = var(w.get(2));
                if (!loop.counter.scoped && scope != null) writes++;
                if (nested) {
                    loop.from = expression(TTalk.combine(4, separator, w, k.t));
                    loop.to = expression(TTalk.combine(rangeEnd, w.size(), w, k.t));
                }
                return loop;
            }
            if (second.equals("while") || second.equals("until")) {
                loop.kind = second.equals("while") ? WHILE : UNTIL;
                loop.condition = condition(text(k, 2, w.size()));
                return loop;
            }
            loop.kind = TIMES;
            int next = 1;
            if (w.get(next).equalsIgnoreCase("for")) next++;
            int last = next;
            while (last < w.size() && !w.get(last).equalsIgnoreCase("times")) last++;
            need(last > next && (last == w.size() || last == w.size() - 1));
            if (nested) loop.from = expression(text(k, next, last));
            return loop;
        }
        /** repeat while's condition text as doScriptLines builds it (quoted words in quotes again) */
        String text(Tokens k, int from, int to) {
            StringBuilder s = new StringBuilder();
            for (int i = from; i < to; i++)
                s.append(' ').append(k.t.get(i) == TTalk.wordType.STRING ? "\"" + k.w.get(i) + "\"" : k.w.get(i));
            return s.toString();
        }

        ArrayList<Stmt> block(int first, int last) throws xTalkException {
            ArrayList<Stmt> out = new ArrayList<>();
            boolean top = topLevel;
            topLevel = false;
            for (int l = first; l <= last; l++) {
                if (top) { touched = new HashSet<>(); reads = new HashSet<>(); }
                int before = out.size();
                try { l = line(l, last, out); }
                finally {
                    if (top) { // the body's own statements in order: who is written before anything reads it
                        for (int i = before; i < out.size(); i++) {
                            Stmt s = out.get(i);
                            Var dest = s instanceof Assign a ? a.dest : s instanceof CharOf c ? c.dest : null;
                            if (dest != null) {
                                read.addAll(reads);
                                if (!read.contains(dest.name)) writeFirst.add(dest.name);
                                read.add(dest.name);
                            } else read.addAll(touched);
                        }
                        read.addAll(touched); // an if/loop writes only perhaps: what it touches counts as read
                        touched = null; reads = null;
                    }
                }
            }
            return out;
        }
        /** One line (a whole if or repeat structure); the last line it took */
        int line(int l, int last, ArrayList<Stmt> out) throws xTalkException {
            {
                Tokens k = tokens(l);
                if (k.w.isEmpty()) return l;
                need(++statements <= MAX_LINES);
                String w0 = k.w.get(0);
                need(k.t.get(0) != TTalk.wordType.STRING);
                if (w0.equals("repeat")) {
                    int end = TTalk.findEndRepeat(object, script, l, last);
                    need(end > l && end <= last);
                    int before = impure;
                    Loop loop = header(k, true);
                    need(impure == before);
                    if (scope != null) scope.loopDepth++;
                    try { loop.body = block(l + 1, end - 1); }
                    finally { if (scope != null) scope.loopDepth--; }
                    out.add(loop);
                    l = end;
                } else if (w0.equals("if")) {
                    TTalk.IfStructure s = TTalk.cachedIfStructure(object, script, l, last, k.w, k.t);
                    need(s.endLine >= l && s.endLine <= last && !s.branches.isEmpty());
                    If node = new If();
                    for (TTalk.IfBranch branch : s.branches) {
                        need(branch.nested == null);
                        int before = impure;
                        node.conditions.add(branch.condition == null ? null : condition(branch.condition));
                        need(impure == before);
                        ArrayList<Stmt> body;
                        if (branch.inlineScript != null) body = inline(branch);
                        else if (branch.bodyStart >= 0 && branch.bodyStart <= branch.bodyEnd) body = block(branch.bodyStart, branch.bodyEnd);
                        else body = new ArrayList<>();
                        node.bodies.add(body);
                    }
                    out.add(node);
                    l = s.endLine;
                } else out.add(statement(k, 0, k.w.size()));
            }
            return l;
        }
        ArrayList<Stmt> inline(TTalk.IfBranch branch) throws xTalkException {
            ArrayList<Stmt> out = new ArrayList<>();
            for (String text : branch.inlineLines()) {
                Tokens k = tokenize(text, true);
                if (k.w.isEmpty()) continue;
                need(++statements <= MAX_LINES);
                out.add(statement(k, 0, k.w.size()));
            }
            return out;
        }
        Stmt statement(Tokens k, int from, int to) {
            int before = impure;
            Stmt s = statement1(k, from, to);
            // an impure call: only the whole value put, got or returned, or a command (its arguments are checked as they are read)
            if (impure != before) need(s instanceof Assign a && a.expression instanceof CallNode
                    || s instanceof Return r && r.value != null && r.value.expression instanceof CallNode || s instanceof Inline);
            if (s instanceof Assign a ? !a.dest.scoped : s instanceof CharOf c ? !c.dest.scoped : s instanceof PutNum || s instanceof PutPixel) writes++;
            return s;
        }
        Stmt statement1(Tokens k, int from, int to) {
            ArrayList<String> w = k.w;
            ArrayList<TTalk.wordType> t = k.t;
            need(to > from && t.get(from) != TTalk.wordType.STRING);
            if (message(k, from, to)) return commandCall(k, from, to);
            need(to - from >= 2);
            need(t.get(to - 1) == TTalk.wordType.STRING || !w.get(to - 1).equalsIgnoreCase("else"));
            String command = w.get(from).toLowerCase(java.util.Locale.ROOT);
            switch (command) {
                case "exit": case "next":
                    if (command.equals("exit") && scope != null && to - from == 2 && t.get(from + 1) != TTalk.wordType.STRING
                            && w.get(from + 1).equalsIgnoreCase(scope.callee.entry.name)) return new Return(scope.callee, null);
                    need(to - from == 2 && w.get(from + 1).equalsIgnoreCase("repeat"));
                    need(scope == null || scope.loopDepth > 0);
                    return new Jump(command.equals("exit"));
                case "return": {
                    need(scope != null && scope.callee.isFunc);
                    return new Return(scope.callee, new Assign(scope.callee.ret, expression(k, from + 1, to)));
                }
                case "global": // its names were read before the handler's lines (prescan): they are what the tokens say
                    need(scope != null);
                    for (int i = from + 1; i < to; i++) need(t.get(i) != TTalk.wordType.STRING && (w.get(i).equals(",") || scope.globals.contains(w.get(i).toLowerCase(java.util.Locale.ROOT))));
                    return new Nop();
                case "put": {
                    if (to - from >= 6 && is(k, to - 1, "]")) return putPixel(k, from, to);
                    need(to - from >= 4 && w.get(to - 2).equals("into") && t.get(to - 2) != TTalk.wordType.STRING);
                    need(t.get(to - 1) == TTalk.wordType.VARIABLE);
                    Var dest = var(w.get(to - 1));
                    commands.add("put");
                    Stmt text = charOf(k, from + 1, to - 2, dest);
                    return text != null ? text : new Assign(dest, expression(k, from + 1, to - 2));
                }
                case "get": {
                    commands.add("get");
                    Var it = var("it");
                    Stmt text = charOf(k, from + 1, to, it);
                    return text != null ? text : new Assign(it, expression(k, from + 1, to));
                }
                default: break;
            }
            String separator, operator;
            switch (command) {
                case "add": separator = "to"; operator = "+"; break;
                case "subtract": separator = "from"; operator = "-"; break;
                case "multiply": separator = "by"; operator = "*"; break;
                case "divide": separator = "by"; operator = "/"; break;
                default: throw new TalkWasmStatements.Reject();
            }
            int join = -1;
            for (int i = from + 1; i < to; i++) if (w.get(i).equals(separator) && t.get(i) != TTalk.wordType.STRING) join = i;
            need(join > from + 1);
            {   // add v to x[i] / u[y][x], multiply x[i] by v: the element and its new value
                boolean last = command.equals("add") || command.equals("subtract");
                int dFrom = last ? join + 1 : from + 1, dTo = last ? to : join;
                if (dTo - dFrom >= 4 && is(k, dTo - 1, "]")) {
                    TalkWasmStatements.Parser dp = parser(k, dFrom, dTo, false);
                    TalkWasmStatements.Node target = access(dp);
                    need(target instanceof NumAt && dp.at == dTo);
                    register(dp);
                    NumAt at = (NumAt) target;
                    TalkWasmStatements.Parser op = parser(k, last ? from + 1 : join + 1, last ? join : to, false);
                    TalkWasmStatements.Node operand = op.parse();
                    register(op);
                    commands.add(command); commands.add("put");
                    return new PutNum(at.grid, at.y, at.x, new TalkWasmStatements.Operation(operator, at, operand));
                }
            }
            int dest = command.equals("add") || command.equals("subtract") ? to - 1 : from + 1;
            need(dest == from + 1 ? join == from + 2 : join == to - 2);
            need(t.get(dest) == TTalk.wordType.VARIABLE);
            Var d = var(w.get(dest));
            TalkWasmStatements.Parser p = parser(k, dest == from + 1 ? join + 1 : from + 1, dest == from + 1 ? to : join, false);
            TalkWasmStatements.Node operand = p.parse(), previous = p.input(w.get(dest).toLowerCase(java.util.Locale.ROOT));
            register(p);
            commands.add(command); commands.add("put"); // an arithmetic command may be rewritten as a put to a handler
            return new Assign(d, new TalkWasmStatements.Operation(operator, previous, operand));
        }

        // ---- calls of handlers, inlined ----
        /** A statement that is a message to a handler (not a built-in command, not an expression typed as a statement) */
        boolean message(Tokens k, int from, int to) {
            TTalk.wordType t0 = k.t.get(from);
            if (t0 != TTalk.wordType.X && t0 != TTalk.wordType.USER_CMD) return false;
            String c = k.w.get(from).toLowerCase(java.util.Locale.ROOT);
            if (TTalk.commandSet != null && TTalk.commandSet.contains(c) || !TalkWasmStatements.variable(c)) return false;
            switch (c) {
                case "global": case "do": case "send": case "pass": case "exit": case "next": case "return": case "if": case "else":
                case "end": case "repeat": case "then": case "on": case "function": case "switch": case "case": case "default": case "break": case "local": case "constant": case "try": case "catch": case "finally": return false;
                default: break;
            }
            // "x + 1" as a statement is an expression for the message box (CommandExec), not a message
            return to - from < 2 || k.t.get(from + 1) != TTalk.wordType.OPERATOR || k.w.get(from + 1).equals("-");
        }
        /** The variable an argument is when it is one (a bare name), else null */
        static String inputName(TalkWasmStatements.Parser p, TalkWasmStatements.Node n) {
            if (!(n instanceof TalkWasmStatements.Input)) return null;
            for (java.util.Map.Entry<String, TalkWasmStatements.Input> in : p.inputs.entrySet()) if (in.getValue() == n) return in.getKey();
            return null;
        }
        /** name a, b, …: the arguments split at the commas outside parentheses, as CommandExec splits them */
        Stmt commandCall(Tokens k, int from, int to) {
            ArrayList<TalkWasmStatements.Node> args = new ArrayList<>();
            ArrayList<String> names = new ArrayList<>();
            int start = from + 1, depth = 0;
            for (int i = from + 1; i <= to && to > from + 1; i++) {
                if (i < to && is(k, i, "(")) depth++;
                else if (i < to && is(k, i, ")")) depth--;
                if (i == to || depth == 0 && is(k, i, ",")) {
                    need(i > start); // an empty argument
                    int before = impure;
                    TalkWasmStatements.Parser p = parser(k, start, i, false);
                    TalkWasmStatements.Node n = p.parse();
                    register(p);
                    if (impure != before) need(n instanceof CallNode);
                    args.add(n); names.add(inputName(p, n));
                    start = i + 1;
                }
            }
            return new Inline(callee(k.w.get(from), false, args, names));
        }
        /** name(a, b, …) of a handler: the parser is at the name */
        TalkWasmStatements.Node functionCall(TalkWasmStatements.Parser p) {
            String name = p.words.get(p.at);
            p.at += 2;
            ArrayList<TalkWasmStatements.Node> args = new ArrayList<>();
            ArrayList<String> names = new ArrayList<>();
            if (!p.is(")")) {
                while (true) {
                    int before = impure;
                    TalkWasmStatements.Node a = p.sum();
                    if (impure != before) need(a instanceof CallNode); // a call that writes: a whole argument only
                    args.add(a); names.add(inputName(p, a));
                    if (!p.is(",")) break;
                    p.at++;
                }
            }
            need(p.is(")"));
            p.at++;
            Callee c = callee(name, true, args, names);
            if (c.impure) impure++;
            return new CallNode(c);
        }
        /** Whether a handler's lines may put something into its parameter: it follows into/after/before/to/from/with/of, or it is
         *  what multiply or divide changes (more than what really writes: such a parameter is only not shared) */
        boolean written(OObject owner, HandlerEntry entry, String param) throws xTalkException {
            for (int l = entry.start; l < entry.end; l++) {
                Tokens k = owner.stringList != null && l < owner.stringList.length && owner.stringList[l] != null
                        ? new Tokens(owner.stringList[l], owner.typeList[l]) : tokenize(owner.scriptList.get(l), true);
                for (int i = 0; i < k.w.size(); i++) {
                    if (k.t.get(i) == TTalk.wordType.STRING || !k.w.get(i).equalsIgnoreCase(param)) continue;
                    String before = i > 0 && k.t.get(i - 1) != TTalk.wordType.STRING ? k.w.get(i - 1).toLowerCase(java.util.Locale.ROOT) : "";
                    if (java.util.Set.of("into", "after", "before", "to", "from", "with", "of").contains(before)) return true;
                    if (i == 1 && (k.w.get(0).equalsIgnoreCase("multiply") || k.w.get(0).equalsIgnoreCase("divide"))) return true;
                }
            }
            return false;
        }
        /** The handler a message sent from here meets, read as a body of statements in a scope of its own */
        Callee callee(String name, boolean isFunc, ArrayList<TalkWasmStatements.Node> args, ArrayList<String> names) {
            need(INLINE && depth < MAX_DEPTH);
            OObject start = scope == null ? loopObject : scope.callee.owner;
            Object[] found = TTalk.staticHandler(start, name, isFunc);
            need(found != null);
            OObject owner = (OObject) found[0];
            HandlerEntry entry = (HandlerEntry) found[1];
            need(TTalk.stackOf(owner) == TTalk.stackOf(loopObject) && owner.stringList != null && owner.typeList != null);
            for (Scope s = scope; s != null; s = s.outer) need(s.callee.entry != entry); // recursion: not inlined
            String[] params = entry.parameters;
            need(params != null && args.size() >= params.length && entry.end > entry.start - 1 && entry.end <= owner.scriptList.size());
            calleeLines += entry.end - entry.start;
            need(calleeLines <= MAX_LINES);
            calls.add(new CallGuard(start, name, isFunc, entry));
            Callee c = new Callee(entry, owner, isFunc, args);
            Scope s = new Scope(scope, c);
            s.tokens.treeset = new TreeSet<>();
            s.tokens.nameList = new ArrayList<>();
            s.tokens.valueList = new ArrayList<>();
            for (int l = entry.start; l < entry.end; l++) { // the globals it declares, and the variables its lines were read with
                String text = owner.scriptList.get(l).trim();
                int comment = text.indexOf("--");
                if (comment >= 0) text = text.substring(0, comment);
                String[] words = text.split("[\\s,]+");
                if (words.length > 1 && words[0].equalsIgnoreCase("global"))
                    for (int i = 1; i < words.length; i++) if (!words[i].isEmpty()) s.globals.add(words[i].toLowerCase(java.util.Locale.ROOT));
                if (l < owner.stringList.length && owner.stringList[l] != null)
                    for (int i = 0; i < owner.stringList[l].size(); i++)
                        if (owner.typeList[l].get(i) == TTalk.wordType.VARIABLE) s.tokens.treeset.add(owner.stringList[l].get(i).toLowerCase(java.util.Locale.ROOT));
            }
            s.tokens.globals = new TreeSet<>(s.globals);
            c.params = new Var[params.length];
            c.alias = new boolean[params.length];
            try {
                for (int j = 0; j < params.length; j++) {
                    need(!s.globals.contains(params[j]));
                    s.tokens.treeset.add(params[j]);
                    Var a = names.get(j) == null ? null : var(names.get(j)); // (in the caller's scope)
                    boolean shared = a != null && (a.scoped || a.name.charAt(0) != GLOBAL_MARK && !loopMemory.seesGlobal(a.name)) && !written(owner, entry, params[j]);
                    Var v;
                    if (shared) { v = a; c.alias[j] = true; }
                    else { Scope outer = scope; scope = s; try { v = scoped(params[j]); } finally { scope = outer; } }
                    c.params[j] = v;
                    s.names.put(params[j], v);
                }
            } catch (xTalkException ex) { throw new TalkWasmStatements.Reject(); }
            Scope outerScope = scope;
            OObject outerObject = object;
            ArrayList<String> outerScript = script;
            MemoryData outerMemory = memory;
            HashSet<String> outerCommands = commands, outerFunctions = functions, outerWords = words;
            if (isFunc) { scope = s; try { c.ret = scoped("value"); } finally { scope = outerScope; } }
            int writesBefore = writes;
            scope = s; object = owner; script = owner.scriptList; memory = s.tokens;
            commands = s.commands; functions = s.functions; words = s.words;
            depth++;
            maxDepth = Math.max(maxDepth, depth);
            try { c.body = block(entry.start, entry.end - 1); }
            catch (xTalkException ex) { throw new TalkWasmStatements.Reject(); }
            finally {
                depth--;
                scope = outerScope; object = outerObject; script = outerScript; memory = outerMemory;
                commands = outerCommands; functions = outerFunctions; words = outerWords;
            }
            for (String w : s.words) need(!s.tokens.treeset.contains(w) && !s.globals.contains(w) && !s.names.containsKey(w)); // put 5 into pi in the handler
            if (owner == loopObject) { commands.addAll(s.commands); functions.addAll(s.functions); }
            else paths.add(new PathCheck(owner, s.commands, s.functions));
            markAssigned(c.body);
            c.impure = writes != writesBefore;
            hasCalls = true;
            return c;
        }
        /** A function call: the handler's statements, then its value */
        final class CallNode implements TalkWasmStatements.Node {
            final Callee callee;
            CallNode(Callee callee) { this.callee = callee; }
            public TalkWasmStatements.Value emit(TalkWasmStatements.Emitter em) { call(callee); return callee.ret.v; }
        }
        /** What the last statement left as the result, 1 a handler's (empty), 0 a put's: a local, into io[2] when the loop ends
         *  (TTalk.lastResult then) */
        void resultIs(int handler) { if (hasCalls) e.b.number(handler).set(lastCall); }
        void saveResult() { if (hasCalls) e.b.op(0x41).op(0).get(lastCall).op(0x39).u(3).u(16); }
        void unset(Var v) { e.b.number(Double.NaN).set(v.v.number).number(0).set(v.v.real).number(UNSET).set(v.v.format); }
        /** The inlined handler: its variables unset, the parameters given, its body in a block that return / exit leave */
        void call(Callee c) {
            TalkWasm.Bytes b = e.b;
            for (Var v : c.locals) unset(v);
            if (c.ret != null) unset(c.ret);
            for (int j = 0; j < c.args.size(); j++) {
                if (j >= c.params.length) c.args.get(j).emit(e); // evaluated, as the interpreter does, and not kept
                else if (!c.alias[j]) assign(new Assign(c.params[j], c.args.get(j)));
            }
            b.op(0x02).op(0x40); c.end = push();
            ArrayList<LoopLabels> outer = loops;
            loops = new ArrayList<>();
            try { body(c.body); } finally { loops = outer; }
            b.op(0x0b); pop();
            if (c.ret != null) { b.get(c.ret.v.format).number(UNSET).op(0x61); e.bail(); } // no return: its value is empty
        }

        /** char <numeric expression> of "<literal>" over the whole range, else null */
        Stmt charOf(Tokens k, int from, int to, Var dest) {
            if (to - from < 4 || k.t.get(from) != TTalk.wordType.CHUNK || !k.w.get(from).equals("char")) return null;
            need(k.t.get(to - 1) == TTalk.wordType.STRING && k.w.get(to - 2).equals("of") && k.t.get(to - 2) != TTalk.wordType.STRING);
            String literal = k.w.get(to - 1);
            need(!literal.isEmpty() && literal.length() <= 4096);
            for (int i = 0; i < literal.length(); i++) need(!Character.isSurrogate(literal.charAt(i)) && literal.charAt(i) != '\r' && literal.charAt(i) != '\n');
            int depth = 0;
            for (int i = from + 1; i < to - 2; i++) { // the index has no other chunk or of
                String w = k.w.get(i);
                if (k.t.get(i) == TTalk.wordType.STRING) continue;
                if (w.equals("(")) depth++; else if (w.equals(")")) depth--;
                need(k.t.get(i) != TTalk.wordType.CHUNK && (depth > 0 || !w.equals("of")));
            }
            TalkWasmStatements.Parser p = parser(new Tokens(k.w, k.t), from + 1, to - 2, false);
            TalkWasmStatements.Node index = p.parse();
            register(p);
            return new CharOf(dest, index, literal);
        }

        // ---- emitting ----
        int literal(String text) {
            for (int i = 0; i < literals.size(); i++) if (literals.get(i) == text) return i;
            literals.add(text);
            return literals.size() - 1;
        }
        void charOf(CharOf c) {
            TalkWasm.Bytes b = e.b;
            TalkWasmStatements.Value n = c.index.emit(e);
            // an integer 1…length (the interpreter's other cases: empty, rounding of a formatted real) stay interpreted
            b.get(n.real).number(0).op(0x62).get(n.number).number(1).op(0x63).op(0x72).get(n.number).number(c.literal.length()).op(0x64).op(0x72);
            b.get(n.number).get(n.number).op(0x62).op(0x72); // a text variable as the index
            e.bail();
            int k = literal(c.literal);
            need(k < 32768);
            TalkWasmStatements.Value d = c.dest.v;
            b.number(Double.NaN).set(d.number).number(0).set(d.real);
            b.number(TEXT - k * 65536.0 + 1).get(n.number).op(0xa1).set(d.format); // TEXT - (k<<16 | n-1)
        }
        int push() { labels.add(0); return labels.size() - 1; }
        void pop() { labels.remove(labels.size() - 1); }
        void br(int label) { e.b.op(0x0c).u(labels.size() - 1 - label); }
        void brIf(int label) { e.b.op(0x0d).u(labels.size() - 1 - label); }
        void returnIf(double status) { e.b.op(0x04).op(0x40); if (status <= 1) saveResult(); e.b.number(status).op(0x0f).op(0x0b); }
        void load(int slot, int local) { e.b.op(0x41).op(0).op(0x2b).u(3).u(slot * 8).set(local); }
        void store(int slot, int local) { e.b.op(0x41).op(0).get(local).op(0x39).u(3).u(slot * 8); }
        void checkpoint() {
            if (pixels) e.b.op(0x41).op(0).op(0x24).u(0); // a new pass: nothing to undo
            store(0, counter);
            for (Var v : vars.values()) {
                store(HEAD + 3 * v.index, v.v.number); store(HEAD + 3 * v.index + 1, v.v.real); store(HEAD + 3 * v.index + 2, v.v.format);
            }
        }
        void charge() { e.b.get(fuel).number(1).op(0xa1).set(fuel); }
        void setCounter(Var v, int local) { e.b.get(local).set(v.v.number).number(0).set(v.v.real).number(3).set(v.v.format); }
        /** A loop bound must be a whole 32-bit number, as wholeNumber/floor read the formatted text */
        void whole(int local) {
            e.b.get(local).op(0x9d).get(local).op(0x62).get(local).op(0x99).number(2147483647d).op(0x64).op(0x72);
            e.bail();
        }
        void body(ArrayList<Stmt> list) { for (Stmt s : list) statement(s); }
        void markAssigned(ArrayList<Stmt> list) {
            for (Stmt s : list) {
                if (s instanceof Assign a) assigned.add(a.dest.name);
                else if (s instanceof CharOf c) assigned.add(c.dest.name);
                else if (s instanceof If i) for (ArrayList<Stmt> b : i.bodies) markAssigned(b);
                else if (s instanceof Loop l) { if (l.counter != null) loopCounters.add(l.counter.name); markAssigned(l.body); }
                else if (s instanceof Return r && r.value != null) assigned.add(r.value.dest.name);
            }
        }
        void statement(Stmt s) {
            TalkWasm.Bytes b = e.b;
            if (s instanceof Assign a) { charge(); assign(a); resultIs(0); }
            else if (s instanceof If i) { charge(); branch(i, 0); }
            else if (s instanceof Loop l) loop(l);
            else if (s instanceof CharOf c) { charge(); charOf(c); resultIs(0); }
            else if (s instanceof PutPixel p) { charge(); putPixel(p); resultIs(0); }
            else if (s instanceof PutNum p) { charge(); putNum(p); resultIs(0); }
            else if (s instanceof Inline in) { charge(); call(in.callee); resultIs(1); }
            else if (s instanceof Return r) { if (r.value != null) { charge(); assign(r.value); } br(r.callee.end); }
            else if (s instanceof Nop) { }
            else {
                Jump j = (Jump) s;
                LoopLabels in = loops.get(loops.size() - 1);
                if (j.exit && in.top) { checkpoint(); saveResult(); b.number(1).op(0x0f); }
                else br(j.exit ? in.breakLabel : in.nextLabel);
            }
        }
        void branch(If i, int at) {
            if (at >= i.conditions.size()) return;
            Cond c = i.conditions.get(at);
            if (c == null) { body(i.bodies.get(at)); return; }
            condition(c);
            e.b.op(0x04).op(0x40); push();
            body(i.bodies.get(at));
            if (at + 1 < i.conditions.size()) { e.b.op(0x05); branch(i, at + 1); }
            e.b.op(0x0b); pop();
        }
        void assign(Assign a) {
            TalkWasm.Bytes b = e.b;
            TalkWasmStatements.Value d = a.dest.v;
            if (a.expression instanceof TalkWasmStatements.Input in) { // put x into y: y gets x's text as it is
                TalkWasmStatements.Value s = in.value;
                Var source = byValue.get(s);
                if (source.scoped) { b.get(s.format).number(UNSET).op(0x61); e.bail(); } // nothing put into it yet
                b.get(s.number).set(d.number).get(s.real).set(d.real);
                b.number(-1 - source.index).get(s.format).get(s.format).number(0).op(0x61).op(0x1b).set(d.format);
            } else if (a.expression instanceof TalkWasmStatements.Constant c) {
                need(c.text != null);
                int k = literals.indexOf(c.text);
                if (k < 0 || literals.get(k) != c.text) { literals.add(c.text); k = literals.size() - 1; }
                b.number(c.number).set(d.number).number(c.real ? 1 : 0).set(d.real).number(4 + k).set(d.format);
            } else if (a.expression instanceof NumAt na) { // put x[i] into v: v gets the element's text (its tag)
                na.tagged = true;
                TalkWasmStatements.Value v = a.expression.emit(e);
                b.get(v.number).set(d.number).get(v.real).set(d.real).get(v.format).set(d.format);
            } else if (a.expression instanceof CallNode) { // put f(x) into y: y gets the function's value as return put it (its format)
                TalkWasmStatements.Value v = a.expression.emit(e);
                b.get(v.number).set(d.number).get(v.real).set(d.real).get(v.format).set(d.format);
            } else if (a.expression instanceof PixelAt || a.expression instanceof Item) { // put px[y][x] into p / put item 1 of p into r
                TalkWasmStatements.Value v = a.expression.emit(e);
                b.get(v.number).set(d.number).get(v.real).set(d.real).number(a.expression instanceof Item ? ITEM : PIXEL).set(d.format);
            } else {
                TalkWasmStatements.Value v = a.expression.emit(e);
                b.get(v.number).set(d.number).get(v.real).set(d.real).get(v.format).number(1).op(0xa0).set(d.format);
            }
        }
        /** Leaves an i32: the interpreter's numeric comparison (nearlyEqual for =, and around < >) */
        void condition(Cond c) {
            TalkWasm.Bytes b = e.b;
            if (c instanceof Logic l) {
                condition(l.left); condition(l.right);
                b.op(l.and ? 0x71 : 0x72);
                return;
            }
            Compare k = (Compare) c;
            TalkWasmStatements.Value x = k.left.emit(e), y = k.right.emit(e);
            b.get(x.number).get(x.number).op(0x62).get(y.number).get(y.number).op(0x62).op(0x72); e.bail(); // text compares as text
            // same = x==y || |x-y| <= 4*ulp(max(|x|,|y|))
            b.get(x.number).get(y.number).op(0x61);
            b.get(x.number).get(y.number).op(0xa1).op(0x99);
            b.get(x.number).op(0x99).get(y.number).op(0x99).op(0xa5);
            b.op(0xbd).op(0x42); sleb(b, 0x7FF0000000000000L); b.op(0x83).op(0xbf);
            b.number(Math.scalb(1.0, -52)).op(0xa2).number(Double.MIN_VALUE).op(0xa5).number(4).op(0xa2);
            b.op(0x65).op(0x72);
            switch (k.op) {
                case "=": break;
                case "<>": b.op(0x45); break;
                case "<": b.op(0x45).get(x.number).get(y.number).op(0x63).op(0x71); break;
                case ">": b.op(0x45).get(x.number).get(y.number).op(0x64).op(0x71); break;
                case "<=": b.get(x.number).get(y.number).op(0x65).op(0x72); break;
                case ">=": b.get(x.number).get(y.number).op(0x66).op(0x72); break;
                default: throw new TalkWasmStatements.Reject();
            }
        }
        static void sleb(TalkWasm.Bytes b, long v) {
            while (true) {
                int byt = (int) (v & 0x7f);
                v >>= 7;
                boolean done = v == 0 && (byt & 0x40) == 0 || v == -1 && (byt & 0x40) != 0;
                b.op(done ? byt : byt | 0x80);
                if (done) return;
            }
        }
        void loop(Loop l) {
            TalkWasm.Bytes b = e.b;
            int c = e.slots++, end = e.slots++;
            if (l.kind == WITH) {
                TalkWasmStatements.Value from = l.from.emit(e);
                b.get(from.number).set(c); whole(c);
                TalkWasmStatements.Value to = l.to.emit(e);
                b.get(to.number).set(end); whole(end);
            } else if (l.kind == TIMES) {
                TalkWasmStatements.Value n = l.from.emit(e);
                b.get(n.number).set(end); whole(end);
                b.number(0).set(c);
            }
            b.op(0x02).op(0x40); int breakLabel = push();
            b.op(0x03).op(0x40); int topLabel = push();
            switch (l.kind) {
                case WITH: b.get(c).get(end).op(l.down ? 0x63 : 0x64); brIf(breakLabel); break;
                case TIMES: b.get(c).get(end).op(0x66); brIf(breakLabel); break;
                case WHILE: condition(l.condition); b.op(0x45); brIf(breakLabel); break;
                case UNTIL: condition(l.condition); brIf(breakLabel); break;
                default: break;
            }
            charge();
            b.get(fuel).number(-HARD).op(0x63); e.bail(); // one pass of the outer loop may not go on for ever natively
            if (l.kind == WITH) { setCounter(l.counter, c); cacheCells(l.counter, c, l.body); }
            b.op(0x02).op(0x40); int next = push();
            loops.add(new LoopLabels(false, breakLabel, next));
            if (l.kind == WITH) counters.add(l.counter.name);
            body(l.body);
            if (l.kind == WITH) counters.remove(counters.size() - 1);
            loops.remove(loops.size() - 1);
            b.op(0x0b); pop();
            if (l.kind == WITH || l.kind == TIMES) b.get(c).number(l.down ? -1 : 1).op(0xa0).set(c);
            br(topLabel);
            b.op(0x0b); pop();
            b.op(0x0b); pop();
        }
    }
}
