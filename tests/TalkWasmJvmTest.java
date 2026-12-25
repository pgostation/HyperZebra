import java.io.*;
import java.lang.reflect.Method;
import java.util.*;

/**
 * The desktop's pixel loops (TalkWasmJvm: the web player's loop modules as JVM code) as the desktop runs them: TalkJit compiles
 * the handler, its compiled code hands a repeat that TalkWasmLoops has to the interpreter (Gen's wasmLoop), which runs it as the
 * module. Every run against the interpreter alone (TalkJit off, hz.talk.wasm=false): the globals' text and kinds, the result.
 * Also: plain numeric loops stay TalkJit's (TalkWasm.loopsOnly), and the Settings switch for the JIT turns the modules off too.
 */
public class TalkWasmJvmTest {
    static int checks;
    static Method execute;
    static void check(boolean ok, String text) { checks++; if (!ok) throw new AssertionError(text); }
    static final String[] GLOBALS = {"ga", "gb", "gc", "gd"};

    static String run(OCard card, String script, int passes) throws Exception {
        card.setScript(script);
        StringBuilder out = new StringBuilder();
        for (int pass = 0; pass < passes; pass++) {
            MemoryData memory = new MemoryData();
            memory.treeset = new TreeSet<String>();
            memory.nameList = new ArrayList<String>();
            memory.valueList = new ValueList();
            TTalk.stop = false; TTalk.exitingToHyperCard = false; TTalk.lastResult = null;
            TTalk.itemDelimiter = ",";
            TTalk.numFormat = TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE; TTalk.numberFormatPattern = TTalk.DEFAULT_NUMBER_FORMAT;
            for (String g : GLOBALS) TTalk.setGlobal(g, "");
            if (TTalk.globalData.rawNumbers != null) TTalk.globalData.rawNumbers.clear();
            String value;
            try { value = ((Result) execute.invoke(TTalk.talk, card, card, "test", "return drive()", memory, new String[0], 1)).theResult; }
            catch (java.lang.reflect.InvocationTargetException e) { value = "thrown " + e.getCause(); }
            out.append(value).append('\n');
            for (String g : GLOBALS) {
                String v = TTalk.getVariable(TTalk.globalData, g);
                out.append(g).append('=').append(v).append(TTalk.globalData.rawNumbers != null && TTalk.globalData.rawNumbers.contains(g) ? "/raw" : "").append('\n');
            }
        }
        return out.toString();
    }

    /** body runs in function drive, called 4 times in a row (TalkJit compiles it at once: threshold 1) */
    static void same(OCard card, String body, boolean nativeExpected) throws Exception { same(card, body, nativeExpected, ""); }
    static void same(OCard card, String body, boolean nativeExpected, String handlers) throws Exception {
        String script = "function drive\nglobal gA,gB,gC,gD\n" + body + "\nreturn the number of lines of gA\nend drive" + handlers;
        TalkJit.setEnabled(false);
        System.setProperty("hz.talk.wasm", "false");
        String expected = run(card, script, 1);
        expected = expected + expected + expected + expected;
        TalkJit.setEnabled(true);
        System.setProperty("hz.talk.wasm", "true");
        int before = TalkWasmLoops.executed + TalkWasmLoops.fallbacks;
        String actual = run(card, script + "\n", 4); // a new script text: fresh caches
        check(expected.equals(actual), "differs from the interpreter\n" + body + "\n--- interpreter\n" + expected + "--- desktop\n" + actual);
        if (nativeExpected) check(TalkWasmLoops.executed + TalkWasmLoops.fallbacks > before, "the pixel loop did not run as a module:\n" + body);
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("hz.talk.jitthreshold", "1");
        System.setProperty("hz.talk.wasm.loopthreshold", "1");
        System.setProperty("hz.talk.wasm.loopslice", "300"); // slices end within an image: re-entry between passes
        PCARD.pc = new PCARD();
        HZ.setIntl(new International("English"));
        OStack stack = new OStack(PCARD.pc);
        HZ.setStack(stack);
        OCard card = AuthoringUndoTest.setup(stack);
        stack.cdCacheList.add(card); stack.cardIdList.add(card.id);
        card.parent = card.bg; card.bg.parent = stack;
        card.bg.setScript(""); stack.setScript("");
        Method init = TTalk.class.getDeclaredMethod("init");
        init.setAccessible(true);
        TTalk.talk = new TTalk();
        init.invoke(TTalk.talk);
        execute = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
        execute.setAccessible(true);
        TTalk.errorDialogForTest = () -> 0;
        TTalk.lockErrorDialogs = true;
        UiHost.get(); // SwingUiHost installs the backend
        check(TalkWasm.backend != null && TalkWasm.loopsOnly && TalkWasm.store != null, "the desktop backend is not installed");

        PrintStream out = System.out, err = System.err;
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        int jitBefore = TalkJit.compiled;
        try {
            System.setOut(quiet); System.setErr(quiet);
            int[][] sizes = {{7, 5}, {40, 30}};
            for (int[] size : sizes)
                for (int i = 0; i < TalkWasmLoopsTest.PIXEL_LOOPS.length; i++) {
                    String loop = TalkWasmLoopsTest.PIXEL_LOOPS[i];
                    String body = TalkWasmLoopsTest.image(size[0], size[1]) + loop.replace("H", Integer.toString(size[1])).replace("W", Integer.toString(size[0]));
                    same(card, body, false);
                }
            // the benchmark's filters (tools/runtime-benchmark/PixelStack.java): these must run as modules
            String gray = "repeat with y = 1 to 30\nrepeat with x = 1 to 40\nput px[y][x] into p\nput round((item 1 of p * 77 + item 2 of p * 150 + item 3 of p * 29) / 256) into v\nput v & \",\" & v & \",\" & v & \",\" & item 4 of p into px[y][x]\nend repeat\nend repeat\nput px into gA\nput v into gB";
            String blur = "put px into src\nget src[1][1]\nget px[1][1]\nrepeat with y = 2 to 29\nrepeat with x = 2 to 39\nput item 2 of src[y-1][x-1] + item 2 of src[y-1][x] + item 2 of src[y-1][x+1] + item 2 of src[y][x-1] + item 2 of src[y][x] + item 2 of src[y][x+1] + item 2 of src[y+1][x-1] + item 2 of src[y+1][x] + item 2 of src[y+1][x+1] into s\nput round(s / 9) into v\nput v & \",\" & v & \",\" & v & \",255\" into px[y][x]\nend repeat\nend repeat\nput px into gA\nput s into gB";
            String sum = "put 0 into s\nrepeat with y = 1 to 30\nrepeat with x = 1 to 40\nput px[y][x] into p\nadd item 1 of p + item 2 of p + item 3 of p to s\nend repeat\nend repeat\nput s into gA";
            for (String body : new String[]{gray, blur, sum}) same(card, TalkWasmLoopsTest.image(40, 30) + body, true);
            // arrays of numbers (TalkNumbers): TalkWasmLoopsTest's loops, and particles that must run as a module
            for (int i = 0; i < TalkWasmLoopsTest.NUMBER_LOOPS.length; i++) {
                String loop = TalkWasmLoopsTest.NUMBER_LOOPS[i];
                String body = (loop.contains("u[") ? TalkWasmLoopsTest.matrices(9, 6) : TalkWasmLoopsTest.vectors(60))
                    + loop.replace("N", "60").replace("W", "9").replace("H", "6");
                same(card, body, false);
            }
            same(card, TalkWasmLoopsTest.vectors(400) + "repeat with i = 1 to 400\nadd vx[i] to x[i]\nif x[i] > 20 or x[i] < 0 then put 0 - vx[i] into vx[i]\nmultiply vx[i] by 0.99\nend repeat\nput x into gA\nput vx into gB", true);
            same(card, TalkWasmLoopsTest.matrices(30, 20) + "repeat with y = 2 to 19\nrepeat with x = 2 to 29\nput (u[y - 1][x] + u[y + 1][x] + u[y][x - 1] + u[y][x + 1]) / 4 - v[y][x] into v[y][x]\nend repeat\nend repeat\nput v into gA", true);
            // random component expressions, as TalkWasmLoopsTest's
            Random r = new Random(23);
            String[] items = {"item 1 of p", "item 2 of p", "item 3 of p", "item 4 of p", "item 1 of px[y][x]", "item 3 of q[y][x]", "x", "y", "17", "255"};
            for (int k = 0; k < 60; k++) {
                StringBuilder parts = new StringBuilder();
                for (int c = 0; c < 4; c++) {
                    String a = items[r.nextInt(items.length)], b = items[r.nextInt(items.length)];
                    String e;
                    switch (r.nextInt(7)) {
                        case 0: e = a; break;
                        case 1: e = "(" + a + " + " + b + ") mod 256"; break;
                        case 2: e = "255 - " + a; break;
                        case 3: e = "round(" + a + " * 0.6)"; break;
                        case 4: e = "min(255, " + a + " + " + b + ")"; break;
                        case 5: e = "(" + a + " * " + b + ") div 256"; break;
                        default: e = a + " + " + r.nextInt(3); break;
                    }
                    parts.append(c > 0 ? " & \",\" & " : "").append(e);
                }
                String dest = r.nextBoolean() ? "px[y][x]" : "q[y][7 - x]";
                same(card, TalkWasmLoopsTest.image(6, 4) + "put px into q\nput 0 into t\nrepeat with y = 1 to 4\nrepeat with x = 1 to 6\nput px[y][x] into p\nput "
                        + parts + " into " + dest + "\nadd item " + (1 + r.nextInt(4)) + " of " + dest + " to t\nend repeat\nend repeat\nput px into gA\nput q into gB\nput t into gC\nput p into gD", false);
            }
            // calls of handlers: inlined into a module, also without arrays
            for (String loop : TalkWasmLoopsTest.CALL_LOOPS) same(card, loop, false, TalkWasmLoopsTest.CALL_HANDLERS);
            same(card, "put 0 into z\nrepeat with i = 1 to 300\nadd sq(i mod 10) + dist(i, 3) to z\nend repeat\nput z into gA", true, TalkWasmLoopsTest.CALL_HANDLERS);
            same(card, TalkWasmLoopsTest.CALL_LOOPS[20], true, TalkWasmLoopsTest.CALL_HANDLERS);
            // a plain numeric loop: TalkJit's (no module on the desktop)
            int modules = TalkWasmLoops.compiled;
            same(card, "put 0 into t\nrepeat with i = 1 to 500\nadd i * 3 mod 7 to t\nend repeat\nput t into gA", false);
            check(TalkWasmLoops.compiled == modules, "a numeric loop became a module on the desktop");
            // the JIT switched off in Settings: no module runs either
            TalkJit.setEnabled(false);
            int ran = TalkWasmLoops.executed + TalkWasmLoops.fallbacks;
            String script = "function drive\nglobal gA,gB,gC,gD\n" + TalkWasmLoopsTest.image(40, 30) + sum + "\nreturn 1\nend drive\n\n";
            run(card, script, 3);
            check(TalkWasmLoops.executed + TalkWasmLoops.fallbacks == ran, "a module ran with the JIT switched off");
            TalkJit.setEnabled(true);
        } finally { System.setOut(out); System.setErr(err); }
        check(TalkJit.compiled > jitBefore, "TalkJit compiled nothing");
        System.out.println("TalkWasmJvmTest: " + checks + " checks; " + TalkWasmLoops.compiled + " loop modules (" + TalkWasmJvm.compiled + " translated, "
                + TalkWasmJvm.rejected + " not), " + TalkWasmLoops.executed + " finished natively, " + TalkWasmLoops.fallbacks + " fell back, "
                + TalkWasmLoops.slices + " slices, " + (TalkJit.compiled - jitBefore) + " TalkJit blocks");
        System.exit(0);
    }
}
