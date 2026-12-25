import java.io.*;
import java.util.*;

/** Whole numeric loops as Wasm (TalkWasmLoops) against the interpreter: values, their text form and kind, errors, the
 *  result, fallbacks in the middle of a loop and slices. Needs Node for the real Wasm engine. */
public class TalkWasmLoopsTest {
    static int checks;
    static OCard card;
    static OBackground bg;
    static OField field;
    static final String[] GLOBALS = {"ga", "gb", "gc", "gd", "gcalls"};
    static void check(boolean ok, String text) { checks++; if (!ok) throw new AssertionError(text); }
    static final String HELPERS = "\nfunction bump\nglobal gCalls\nadd 1 to gCalls\nreturn gCalls\nend bump\nfunction sumOf a\nput 0 into s\nrepeat with i = 1 to the number of elements of a\nadd a[i] to s\nend repeat\nreturn s\nend sumOf";

    static String describe(String v) {
        if (v == null) return "null";
        // interned = the tokenizer's literal object (computed text is a new string); only strings pooled beforehand are asked,
        // so that asking does not pool the first run's object
        return v + (TTalk.isQuotedNumberLiteral(v) ? "/q" : "") + (POOLED.contains(v) && v.intern() == v ? "/i" : "");
    }
    static final HashSet<String> POOLED = new HashSet<>();
    static {
        for (int i = -2000; i <= 20000; i++) POOLED.add(new String(Integer.toString(i)).intern());
        for (String d : new String[]{"0.5", "2.25", "0.1", "2.50", "0.125", "1.25", "3.0"}) POOLED.add(new String(d).intern());
    }
    static String run(TalkWasm.Backend backend, String x, String y) throws Exception {
        TalkWasm.backend = backend; TTalk.stop = false; TTalk.exitingToHyperCard = false; TTalk.lastResult = null;
        TTalk.numFormat = TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE; TTalk.numberFormatPattern = TTalk.DEFAULT_NUMBER_FORMAT;
        TTalk.itemDelimiter = ",";
        for (String name : GLOBALS) TTalk.setGlobal(name, "0");
        if (TTalk.globalData.rawNumbers != null) TTalk.globalData.rawNumbers.clear();
        field.setText("");
        Result r = TTalk.talk.ReceiveMessage("drive", new String[]{x, y}, card, card, null, new Result(), false, false, false, 0);
        StringBuilder out = new StringBuilder(r.ret + ":" + r.numeric + ":" + r.theResult);
        for (String name : GLOBALS) {
            out.append('|').append(name).append('=').append(describe(TTalk.getVariable(TTalk.globalData, name)));
            out.append(TTalk.globalData.rawNumbers != null && TTalk.globalData.rawNumbers.contains(name) ? "/raw" : "");
        }
        Result last = TTalk.lastResult;
        out.append("|result=").append(last == null ? "null" : last.ret + "/" + last.theResult);
        return out.append("|field=").append(field.getText()).toString();
    }
    static void same(TalkWasm.Backend backend, String body, String x, String y, boolean nativeExpected) throws Exception {
        same(backend, body, x, y, nativeExpected, "");
    }
    /** handlers: more of the card's script (after drive) */
    static void same(TalkWasm.Backend backend, String body, String x, String y, boolean nativeExpected, String handlers) throws Exception {
        card.setScript("on drive x,y\nglobal gA,gB,gC,gD,gCalls\n" + body + "\nend drive" + HELPERS + handlers);
        String expected = run(null, x, y);
        int before = TalkWasmLoops.executed + TalkWasmLoops.fallbacks;
        card.setScript("on drive x,y\nglobal gA,gB,gC,gD,gCalls\n" + body + "\nend drive" + HELPERS + handlers); // fresh caches
        String actual = run(backend, x, y);
        check(expected.equals(actual), "loop execution differs\n" + body + "\nargs=" + x + "," + y + "\ninterpreter=" + expected + "\nwasm=       " + actual);
        if (nativeExpected) check(TalkWasmLoops.executed + TalkWasmLoops.fallbacks > before, "did not run the loop natively:\n" + body);
    }

    // ---- random loops ----
    static Random random;
    static String atom(String[] vars) {
        switch (random.nextInt(6)) {
            case 0: return Integer.toString(random.nextInt(9));
            case 1: return new String[]{"0.5", "2.25", "0.1", "3", "10", "-1"}[random.nextInt(6)];
            default: return vars[random.nextInt(vars.length)];
        }
    }
    static String expr(String[] vars, int depth) {
        if (depth == 0 || random.nextInt(3) == 0) return atom(vars);
        String a = expr(vars, depth - 1), b = expr(vars, depth - 1);
        switch (random.nextInt(9)) {
            case 0: return a + " + " + b;
            case 1: return a + " - " + b;
            case 2: return a + " * " + b;
            case 3: return "(" + a + ") / (" + b + ")";
            case 4: return "(" + a + ") div (" + b + ")";
            case 5: return "(" + a + ") mod (" + b + ")";
            case 6: return "round(" + a + ")";
            case 7: return "-(" + a + ")";
            default: return "(" + a + ")";
        }
    }
    static String cond(String[] vars) {
        String c = expr(vars, 1) + " " + new String[]{"=", "<", ">", "<=", ">=", "<>", "is", "is not", "≤", "≠"}[random.nextInt(10)] + " " + expr(vars, 1);
        if (random.nextInt(4) == 0) c = "(" + c + ") " + (random.nextBoolean() ? "and" : "or") + " " + expr(vars, 1) + " < " + atom(vars);
        return c;
    }
    static String stmt(String[] vars, int depth) {
        String v = vars[random.nextInt(vars.length)];
        switch (random.nextInt(depth > 0 ? 11 : 8)) {
            case 0: return "add " + expr(vars, 1) + " to " + v;
            case 1: return "subtract " + expr(vars, 1) + " from " + v;
            case 2: return "multiply " + v + " by " + atom(vars);
            case 3: return "divide " + v + " by " + atom(vars);
            case 4: return "put " + atom(vars) + " into " + v;
            case 5: return "get " + expr(vars, 2) + "\nput it into " + v;
            case 6: return "if " + cond(vars) + " then exit repeat";
            case 7: return "if " + cond(vars) + " then next repeat";
            case 8: return "if " + cond(vars) + " then\n" + stmt(vars, depth - 1) + "\nelse if " + cond(vars) + " then\n" + stmt(vars, depth - 1) + "\nelse\n" + stmt(vars, depth - 1) + "\nend if";
            case 9: return "repeat with j = " + random.nextInt(3) + " to " + random.nextInt(4) + "\n" + stmt(vars, depth - 1) + "\n" + stmt(vars, depth - 1) + "\nend repeat";
            default: return "put " + expr(vars, 2) + " into " + v;
        }
    }

    // ---- arrays of pixels (TalkPixels): px[y][x], item n of a pixel, put … into px[y][x] ----
    /** A w x h array of pixels built by the interpreter (rows put whole: the loop's array is promoted to numbers) */
    static String image(int w, int h) {
        return "put [] into px\nrepeat with yy = 1 to " + h + "\nput [] into row\nrepeat with xx = 1 to " + w
            + "\nput (xx*37) mod 256 & \",\" & (yy*53) mod 256 & \",\" & (xx*yy*7) mod 256 & \",\" & (200 + xx + yy) mod 256 into row[xx]\nend repeat\nput row into px[yy]\nend repeat\n";
    }
    static final String[] PIXEL_LOOPS = {
        // grayscale in place
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nput round((item 1 of p * 3 + item 2 of p * 6 + item 3 of p) / 10) into v\nput v & \",\" & v & \",\" & v & \",\" & item 4 of p into px[y][x]\nend repeat\nend repeat\nput px into gA\nput p into gB\nput v into gC",
        // invert, items read straight from the array
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput 255 - item 1 of px[y][x] & \",\" & 255 - item 2 of px[y][x] & \",\" & 255 - item 3 of px[y][x] & \",\" & item 4 of px[y][x] into px[y][x]\nend repeat\nend repeat\nput px into gA",
        // mirror into a second array
        "put px into q\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][W + 1 - x] into q[y][x]\nend repeat\nend repeat\nput q into gA\nput px into gB",
        // threshold with literals
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nif item 1 of p + item 2 of p > 255 then\nput \"255,255,255,255\" into px[y][x]\nelse\nput \"0,0,0,255\" into px[y][x]\nend if\nend repeat\nend repeat\nput px into gA\nput p into gB",
        // read only: sums
        "put 0 into t\nput 0 into u\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nadd item 2 of px[y][x] to t\nput item 4 of px[y][x] into a\nif a > u then put a into u\nend repeat\nend repeat\nput t into gA\nput u into gB\nput a into gC",
        // a pass given back after it wrote (the cell must be undone, or the interpreter reads its own pass's result)
        "put 0 into t\nput 0 into z\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nput (item 1 of p + 1) mod 256 & \",\" & item 2 of p & \",\" & item 3 of p & \",\" & item 4 of p into px[y][x]\nput item 1 of px[y][x] into r\nadd r to t\nif x = 3 and y = 2 then put t / (x - 3) into z\nend repeat\nend repeat\nput px into gA\nput t into gB\nput r into gC",
        // the same, the bail in the outer loop's pass
        "put 0 into t\nput 0 into z\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nput (item 1 of p + 7) mod 256 & \",\" & item 2 of p & \",\" & item 3 of p & \",\" & item 4 of p into px[y][x]\nend repeat\nadd item 1 of px[y][1] to t\nif y = 3 then put t / (y - 3) into z\nend repeat\nput px into gA\nput t into gB",
        // past the edge: px[y][x+1] is empty at the last column
        "put 0 into t\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nadd item 1 of px[y][x + 1] to t\nend repeat\nend repeat\nput t into gA",
        // a value that is no pixel: 300, a fraction, three components
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nput item 1 of p + 100 & \",\" & item 2 of p & \",\" & item 3 of p & \",\" & item 4 of p into px[y][x]\nend repeat\nend repeat\nput px into gA",
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nput item 1 of p / 2 & \",\" & item 2 of p & \",\" & item 3 of p & \",\" & item 4 of p into px[y][x]\nend repeat\nend repeat\nput px into gA",
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nput item 1 of p & \",\" & item 2 of p & \",\" & item 3 of p into px[y][x]\nend repeat\nend repeat\nput px into gA",
        // copies, pixels and items left in variables, a pixel variable at entry
        "put px[1][1] into p\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput p into px[y][x]\nput px[y][x] into p\nput p into p2\nput item 3 of p2 into c\nget item 2 of p\nend repeat\nend repeat\nput px into gA\nput p2 into gB\nput c into gC\nput it into gD",
        // whole numbers from literals, a counter, an entry value
        "put 255 into a\nput \"7\" into k\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput x & \",\" & k & \",\" & y & \",\" & a into px[y][x]\nput 0 & \",\" & 12 & \",\" & \"9\" & \",\" & x into px[y][1]\nend repeat\nend repeat\nput px into gA",
        "put \"007\" into k\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput x & \",\" & k & \",\" & y & \",\" & 255 into px[y][x]\nend repeat\nend repeat\nput px into gA",
        // a box blur reading neighbours from a copy
        "put px into src\nrepeat with y = 2 to H - 1\nrepeat with x = 2 to W - 1\nput 0 into s\nrepeat with dy = -1 to 1\nrepeat with dx = -1 to 1\nadd item 2 of src[y + dy][x + dx] to s\nend repeat\nend repeat\nput round(s / 9) into v\nput item 1 of src[y][x] & \",\" & v & \",\" & item 3 of src[y][x] & \",\" & 255 into px[y][x]\nend repeat\nend repeat\nput px into gA\nput s into gB",
        // a key that is no whole number's text, a key of 0
        "put 0 into t\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nadd item 1 of px[y][x / 1] to t\nend repeat\nend repeat\nput t into gA",
        "put 0 into t\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nadd item 1 of px[y][x - 1] to t\nend repeat\nend repeat\nput t into gA",
        // a cell that is text before the loop: left to the interpreter
        "put \"red\" into px[2][2]\nput 0 into t\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput 1 & \",\" & 2 & \",\" & 3 & \",\" & 4 into px[y][x]\nend repeat\nend repeat\nput px into gA",
        // an item delimiter of its own
        "set the itemDelimiter to \";\"\nput 0 into t\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nadd item 1 of px[y][x] to t\nend repeat\nend repeat\nput t into gA",
        // only the inner loop: the outer one does something else as well
        "put 0 into t\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nput item 3 of p & \",\" & item 1 of p & \",\" & item 2 of p & \",\" & item 4 of p into px[y][x]\nend repeat\nput y into card field 1\nend repeat\nput px into gA",
        // components and commas in one literal, comma, unquoted numbers; literal digits that are no whole number's text
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nput round(item 2 of p / 2) into v\nput v & \",\" & v & \",\" & v & \",255\" into px[y][x]\nif x = 2 then put \"9,\" & v & \",0,\" & y into px[y][x]\nif x = 3 then put v & comma & 1 & comma & 2 & comma & 3 into px[y][x]\nend repeat\nend repeat\nput px into gA",
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput \"1,\" & x & \",01,\" & y into px[y][x]\nend repeat\nend repeat\nput px into gA",
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput x & \",\" & x & \",\" & x & \",\" & x & \",\" & x into px[y][x]\nend repeat\nend repeat\nput px into gA",
        // a counter that a statement changes too (not only a whole number from the loop), and one read after its loop
        "put 0 into t\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nif x = 2 then put 2.5 into x\nadd item 1 of px[y][x] to t\nput x & \",1,2,3\" into px[y][1]\nend repeat\nadd item 2 of px[y][x - 1] to t\nend repeat\nput px into gA\nput t into gB",
        // the loop's variables unset when it starts (a handler's first run of it: the plan is there already)
        "put 0 into t\nrepeat with k = 1 to 3\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nput item 2 of p into g\nadd g to t\nput g & \",\" & g & \",\" & g & \",9\" into px[y][x]\nend repeat\nend repeat\nend repeat\nput px into gA\nput t into gB",
        // keys and components from counters and literals: -0, past the edges, products
        "put 0 into t\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput (x - 1) * 0 - 0 & \",\" & 0 * (0 - x) & \",\" & x * 2 & \",\" & y + x into px[y][x]\nadd item 3 of px[(y * 7) mod H + 1][x] to t\nend repeat\nend repeat\nput px into gA\nput t into gB",
        "put 0 into t\nrepeat with y = 2 to H - 1\nrepeat with x = 2 to W - 1\nadd item 2 of px[y - 1][x + 1] + item 1 of px[y + 1][x - 1] * 2 to t\nput t mod 256 & \",\" & y * x mod 256 & \",0,255\" into px[y][x]\nend repeat\nend repeat\nput px into gA\nput t into gB",
        // the interpreter changes cells between the compiled loop's runs (the module's copy is stale then)
        "put 0 into t\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nadd item 1 of p to t\nput item 2 of p & \",\" & item 1 of p & \",\" & item 3 of p & \",\" & item 4 of p into px[y][x]\nend repeat\nif y < H then put y & \",0,0,255\" into px[y + 1][1]\nend repeat\nput px into gA\nput t into gB",
        // the same loop on a new array each time round
        "put px into px0\nput 0 into t\nrepeat with k = 1 to 3\nput px0 into px\nrepeat with y = 1 to H\nrepeat with x = 1 to W\nput px[y][x] into p\nadd item 2 of p + k to t\nput (item 1 of p + k) mod 256 & \",\" & item 2 of p & \",\" & item 3 of p & \",\" & item 4 of p into px[y][x]\nend repeat\nend repeat\nput px into px0\nend repeat\nput px into gA\nput t into gB",
    };
    static void pixelLoops(TalkWasm.Backend backend) throws Exception {
        int[][] sizes = {{7, 5}, {1, 1}, {3, 9}, {40, 30}};
        for (int[] size : sizes)
            for (int i = 0; i < PIXEL_LOOPS.length; i++) {
                String body = image(size[0], size[1]) + PIXEL_LOOPS[i].replace("H", Integer.toString(size[1])).replace("W", Integer.toString(size[0]));
                boolean native_ = size[0] >= 3 && (i <= 7 || i == 11 || i == 12 || i == 14 || i == 19 || i == 20 || i >= 24) && !PIXEL_LOOPS[i].contains("0 * (0 - x)"); // -0 every pixel: the interpreter's
                same(backend, body, "1", "1", native_);
            }
        // random component expressions
        Random r = new Random(11);
        int ran = TalkWasmLoops.executed + TalkWasmLoops.fallbacks;
        String[] items = {"item 1 of p", "item 2 of p", "item 3 of p", "item 4 of p", "item 1 of px[y][x]", "item 3 of q[y][x]", "x", "y", "17", "255"};
        for (int k = 0; k < 160; k++) {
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
            String dest = r.nextBoolean() ? "px[y][x]" : "q[y][W + 1 - x]";
            String body = image(6, 4) + "put px into q\nput 0 into t\nrepeat with y = 1 to 4\nrepeat with x = 1 to 6\nput px[y][x] into p\nput "
                + parts + " into " + dest + "\nadd item " + (1 + r.nextInt(4)) + " of " + dest + " to t\nend repeat\nend repeat\nput px into gA\nput q into gB\nput t into gC\nput p into gD";
            same(backend, body.replace("W", "6"), "1", "1", false);
        }
        pixelRuns = TalkWasmLoops.executed + TalkWasmLoops.fallbacks - ran;
        check(pixelRuns >= 80, "random pixel loops ran natively only " + pixelRuns + " times");
        wholeExpressions(backend);
    }

    /** Whole-number expressions (TalkWasmStatements.Ints) as components and keys: + - * mod and negation of counters,
     *  literals and variables set before the loop (negative, -0, real, past 32 bits, text, a zero divisor) */
    static void wholeExpressions(TalkWasm.Backend backend) throws Exception {
        Random r = new Random(23);
        String[] leaves = {"x", "y", "f", "g", "0", "3", "256", "7", "2147483647", "65536"};
        String[] fs = {"5", "-7", "0", "-0", "2.5", "3000000000", "007", "abc", "1e3", "-2147483648", "256", "1"};
        int ran = TalkWasmLoops.executed + TalkWasmLoops.fallbacks;
        for (int k = 0; k < 200; k++) {
            StringBuilder parts = new StringBuilder();
            for (int c = 0; c < 4; c++) {
                String e = tree(r, leaves, 3);
                String wrapped = r.nextInt(5) == 0 ? e : "(" + e + ") mod " + (r.nextBoolean() ? "256" : r.nextBoolean() ? "g" : "-256");
                parts.append(c > 0 ? " & \",\" & " : "").append(wrapped);
            }
            String dest = r.nextInt(3) == 0 ? "px[y][(x + f) mod 6 + 1]" : "px[y][x]";
            String body = image(6, 4) + "put \"" + fs[r.nextInt(fs.length)] + "\" into f\nput \"" + fs[r.nextInt(fs.length)] + "\" into g\nput 0 into t\n"
                + "repeat with y = 1 to 4\nrepeat with x = 1 to 6\nput " + parts + " into " + dest + "\nadd item 1 of px[y][x] to t\nend repeat\nend repeat\n"
                + "put px into gA\nput t into gB\nput f into gC";
            same(backend, body, "1", "1", false);
        }
        int runs = TalkWasmLoops.executed + TalkWasmLoops.fallbacks - ran;
        check(runs >= 25, "whole-number expression loops ran natively only " + runs + " times");
    }
    static String tree(Random r, String[] leaves, int depth) {
        if (depth == 0 || r.nextInt(3) == 0) return leaves[r.nextInt(leaves.length)];
        String a = tree(r, leaves, depth - 1), b = tree(r, leaves, depth - 1);
        switch (r.nextInt(6)) {
            case 0: return "(" + a + " + " + b + ")";
            case 1: return "(" + a + " - " + b + ")";
            case 2: return "(" + a + " * " + b + ")";
            case 3: return "(" + a + " mod " + b + ")";
            case 4: return "(-" + a + ")";
            default: return "(0 - " + a + ")";
        }
    }
    static int pixelRuns;

    // ---- arrays of numbers (TalkNumbers): x[i], u[y][x] ----
    /** 1-D arrays x, vx (fractions, negatives, whole numbers), vy (literal 0 objects), w (quoted "0.5"), idx (keys) */
    static String vectors(int n) {
        return "put [] into x\nput [] into vx\nput [] into vy\nput [] into w\nput [] into idx\nrepeat with ii = 1 to " + n
            + "\nput (ii * 37) mod 101 / 4 into x[ii]\nput (ii mod 7) - 3 into vx[ii]\nput 0 into vy[ii]\nput \"0.5\" into w[ii]\nput (ii * 5) mod " + n + " + 1 into idx[ii]\nend repeat\n";
    }
    /** 2-D arrays u, v of rows */
    static String matrices(int w, int h) {
        return "put [] into u\nrepeat with yy = 1 to " + h + "\nput [] into row\nrepeat with xx = 1 to " + w
            + "\nput (xx * 13 + yy * 7) mod 17 / 8 into row[xx]\nend repeat\nput row into u[yy]\nend repeat\nput u into v\n";
    }
    static final String[] NUMBER_LOOPS = {
        // particles: move and bounce
        "repeat with i = 1 to N\nadd vx[i] to x[i]\nif x[i] > 20 or x[i] < 0 then put 0 - vx[i] into vx[i]\nend repeat\nput x into gA\nput vx into gB",
        // damping, products, quotients (6 decimals)
        "repeat with i = 1 to N\nmultiply vx[i] by 0.99\nput vx[i] * 0.5 + x[i] / 3 into x[i]\nend repeat\nput x into gA\nput vx into gB",
        // read only: a sum of squares
        "put 0 into s\nrepeat with i = 1 to N\nadd x[i] * x[i] - vx[i] to s\nend repeat\nput s into gA",
        // literals into elements, a literal element into a variable
        "repeat with i = 1 to N\nput 0 into vy[i]\nput 7 into vx[i]\nend repeat\nput vy[3] into gA\nput vx into gB\nput vx[2] into gC",
        // a quoted literal element copied, quoted literal put
        "repeat with i = 1 to N\nput w[i] into x[i]\nput \"2.25\" into vx[i]\nend repeat\nput x[1] into gA\nput vx[N] into gB\nput x into gC",
        // thirds again and again
        "repeat 3\nrepeat with i = 1 to N\nput x[i] / 3 into x[i]\nend repeat\nend repeat\nput x into gA",
        // near the last decimal's tie
        "repeat with i = 1 to N\nput i / 2000000 into x[i]\nput 0 - i / 2000000 into vx[i]\nend repeat\nput x into gA\nput vx into gB",
        // exact binary ties of the 6th decimal (odd/128), and decimal ones from repeated * 0.9
        "repeat with i = 1 to N\nput (2 * i + 1) / 128 into x[i]\nput 0 - (2 * i + 1) / 256 into vx[i]\nend repeat\nput x into gA\nput vx into gB",
        "repeat 12\nrepeat with i = 1 to N\nput (vx[i] + 2.35) * 0.9 into vx[i]\nadd 0.1 to x[i]\nend repeat\nend repeat\nput x into gA\nput vx into gB",
        // keys from an array
        "put 0 into s\nrepeat with i = 1 to N\nadd x[idx[i]] to s\nput i into vx[idx[i]]\nend repeat\nput s into gA\nput vx into gB",
        // growing past the end: the interpreter's
        "repeat with i = 1 to N\nput x[i] + 1 into x[i + 1]\nend repeat\nput x into gA",
        // past the fraction range, then whole numbers past 32 bits
        "repeat with i = 1 to N\nmultiply x[i] by 1000\nmultiply vx[i] by 100000\nend repeat\nput x into gA\nput vx into gB",
        "repeat with i = 1 to N\nput vx[i] * 1000000000 into vx[i]\nend repeat\nput vx into gA",
        // negatives below 1: "-.25"
        "repeat with i = 1 to N\nput x[i] - 25.25 into vx[i]\nput 0 - 1 / (i + 3) into x[i]\nend repeat\nput x into gA\nput vx into gB",
        // a variable from an element and back, -0
        "repeat with i = 1 to N\nput x[i] into t\nput vx[i] * 0 into vy[i]\nput t into vx[i]\nend repeat\nput t into gA\nput vy into gB\nput vx into gC",
        // a text element: no array of numbers
        "put \"abc\" into x[2]\nrepeat with i = 1 to N\nadd 1 to vx[i]\nput x[i] & \"\" into gD\nend repeat\nput vx into gA\nput x into gB",
        // round, abs, sqrt, min, max, mod, div
        "repeat with i = 1 to N\nput round(x[i] * 10) into vy[i]\nput abs(vx[i]) + sqrt(abs(x[i])) into w[i]\nput max(vx[i], 0) + min(x[i], 5) into x[i]\nput vy[i] mod 7 + vy[i] div 3 into vx[i]\nend repeat\nput x into gA\nput vx into gB\nput vy into gC\nput w into gD",
        // a 2-D grid: neighbours averaged into another array
        "repeat with y = 2 to H - 1\nrepeat with x = 2 to W - 1\nput (u[y - 1][x] + u[y + 1][x] + u[y][x - 1] + u[y][x + 1]) / 4 into v[y][x]\nend repeat\nend repeat\nput v into gA\nput u into gB",
        // in place, a copy through a variable, add to an element of a grid
        "repeat with y = 1 to H\nrepeat with x = 1 to W\nput u[y][x] into t\nadd t * 2 to v[y][x]\nput t into u[y][x]\nend repeat\nend repeat\nput v into gA\nput u into gB\nput t into gC",
        // a whole row replaced in the loop: the interpreter's
        "repeat with y = 1 to H\nput u[1] into v[y]\nend repeat\nput v into gA",
    };
    static void numberLoops(TalkWasm.Backend backend) throws Exception {
        int ran = TalkWasmLoops.executed + TalkWasmLoops.fallbacks;
        int[][] sizes = {{5, 3}, {40, 12}, {300, 2}};
        for (int[] size : sizes)
            for (int i = 0; i < NUMBER_LOOPS.length; i++) {
                String body = (NUMBER_LOOPS[i].contains("u[") ? matrices(size[1] + 2, size[0] % 7 + 3) : vectors(size[0]))
                    + NUMBER_LOOPS[i].replace("N", Integer.toString(size[0])).replace("W", Integer.toString(size[1] + 2)).replace("H", Integer.toString(size[0] % 7 + 3));
                same(backend, body, "1", "1", size[0] >= 40 && (i <= 3 || i == 7 || i == 8 || i == 9 || i == 13 || i == 17 || i == 18));
            }
        // a global array, passed on to a handler of the script
        same(backend, "global gX\n" + vectors(50) + "put x into gX\nrepeat with i = 1 to 50\nadd vx[i] / 2 to gX[i]\nend repeat\nput gX into gA\nput sumOf(gX) into gB", "1", "1", true);
        // random element expressions
        Random r = new Random(5);
        String[] atoms = {"x[i]", "vx[i]", "vy[i]", "w[i]", "x[idx[i]]", "i", "0.25", "3", "t"};
        for (int k = 0; k < 160; k++) {
            StringBuilder body = new StringBuilder(vectors(30)).append("put 1.5 into t\nrepeat with i = 1 to 30\n");
            for (int st = 0; st < 3; st++) {
                String a = atoms[r.nextInt(atoms.length)], b = atoms[r.nextInt(atoms.length)];
                String e;
                switch (r.nextInt(6)) {
                    case 0: e = a + " + " + b; break;
                    case 1: e = a + " * " + b + " - 1"; break;
                    case 2: e = a + " / (" + b + " + 7)"; break;
                    case 3: e = "round(" + a + " * 3) mod 5"; break;
                    case 4: e = "abs(" + a + ") - " + b; break;
                    default: e = a; break;
                }
                String dest = new String[]{"x[i]", "vx[i]", "vy[idx[i]]", "t"}[r.nextInt(4)];
                body.append(r.nextInt(5) == 0 && !dest.equals("t") ? "add " + e + " to " + dest : "put " + e + " into " + dest).append('\n');
            }
            body.append("end repeat\nput x into gA\nput vx into gB\nput vy into gC\nput t into gD");
            same(backend, body.toString(), "1", "1", false);
        }
        numberRuns = TalkWasmLoops.executed + TalkWasmLoops.fallbacks - ran;
        check(numberRuns >= 150, "loops over arrays of numbers ran natively only " + numberRuns + " times");
    }
    static int numberRuns;

    // ---- calls of handlers inlined into the loop ----
    static final String CALL_HANDLERS = "\nfunction sq v\nreturn v * v\nend sq"
        + "\nfunction clampv v, lo, hi\nif v < lo then return lo\nif v > hi then return hi\nreturn v\nend clampv"
        + "\nfunction len2 dx, dy\nreturn dx * dx + dy * dy\nend len2"
        + "\nfunction dist dx, dy\nreturn sqrt(len2(dx, dy))\nend dist"
        + "\nfunction half v\nreturn v / 2\nend half"
        + "\nfunction lit0\nreturn 0\nend lit0"
        + "\nfunction lit5\nreturn \"5\"\nend lit5"
        + "\nfunction same p\nreturn p\nend same"
        + "\nfunction inc p\nadd 1 to p\nreturn p\nend inc"
        + "\nfunction nothing p\nput p into q\nend nothing"
        + "\nfunction sumTo n\nput 0 into s\nrepeat with k = 1 to n\nif k > 50 then exit repeat\nadd k to s\nend repeat\nreturn s\nend sumTo"
        + "\nfunction getIt v\nget v * 3\nreturn it\nend getIt"
        + "\nfunction branchy v\nif v mod 3 = 0 then\nput v * 2 into r\nelse if v mod 3 = 1 then\nput v - 1 into r\nelse\nreturn 0.5\nend if\nreturn r\nend branchy"
        + "\nfunction fib n\nif n < 2 then return n\nreturn fib(n - 1) + fib(n - 2)\nend fib"
        + "\nfunction incA\nglobal gA\nadd 1 to gA\nreturn gA\nend incA"
        + "\nfunction readA\nglobal gA\nreturn gA * 2\nend readA"
        + "\nfunction cell a, i\nreturn a + i\nend cell"
        + "\nfunction elem i\nglobal gX\nreturn gX[i]\nend elem"
        + "\nfunction rnd n\nreturn random(n)\nend rnd"
        + "\nfunction diff2 a, b\nreturn a - b\nend diff2"
        + "\nfunction unsetLocal\nadd 1 to z\nreturn z\nend unsetLocal"
        + "\non moveIt i\nglobal gX, gV\nadd gV[i] to gX[i]\nif gX[i] < 0 or gX[i] > 20 then put 0 - gV[i] into gV[i]\nend moveIt"
        + "\non stepB\nglobal gB\nadd 2 to gB\nif gB > 30 then exit stepB\nadd 1 to gB\nend stepB"
        + "\non setC v\nglobal gC\nput v into gC\nend setC"
        + "\non passes v\nglobal gC\nadd v to gC\npass passes\nend passes"
        + "\non noArgs\nglobal gD\nadd 1 to gD\nend noArgs"
        + "\non nestedCmd v\nglobal gD\nput clampv(v, 2, 9) into t\nadd sq(t) to gD\nend nestedCmd"
        + "\nfunction shadow gA\nreturn gA + 1\nend shadow"
        + "\non initQ\nglobal q\nput 10 into q\nend initQ\non bumpQ\nglobal q\nadd 1 to q\nend bumpQ\nfunction getQ\nglobal q\nreturn q\nend getQ"
        + "\non beep\nglobal gD\nadd 1 to gD\nend beep";
    static final String[] CALL_LOOPS = {
        "put 0 into z\nrepeat with i = 1 to 30\nadd sq(i) to z\nend repeat\nput z into gA",
        "put 0 into z\nrepeat with i = 1 to 30\nadd clampv(i * 0.7, 3, 15) to z\nput clampv(i, 4, 9) into a\nend repeat\nput z into gA\nput a into gB",
        "put 0 into z\nrepeat with i = 1 to 30\nadd dist(i - 15, 7) to z\nend repeat\nput z into gA",
        "put 0 into z\nrepeat with i = 1 to 30\nput half(i) into a\nput half(i) * 2 into b\nadd a to z\nend repeat\nput a into gA\nput b into gB\nput z into gC",
        "repeat with i = 1 to 20\nput lit0() into a\nput lit5() into b\nput same(7) into c\nput same(\"8\") into d\nend repeat\nput a into gA\nput b into gB\nput c into gC\nput d into gD",
        "put 2.50 into w\nrepeat with i = 1 to 20\nput same(w) into a\nput same(i) into b\nput same(i / 4) into c\nput same(a + 1) into d\nend repeat\nput a into gA\nput b into gB\nput c into gC\nput d into gD",
        "put 0 into z\nrepeat with i = 1 to 20\nput inc(i) into a\nadd a to z\nend repeat\nput z into gA\nput i into gB",
        "put 0 into z\nrepeat with i = 1 to 20\nadd 1 to z\nput nothing(i) into a\nend repeat\nput z into gA\nput a into gB",
        "put 0 into z\nrepeat with i = 1 to 20\nadd sumTo(i * 3) to z\nend repeat\nput z into gA",
        "put 0 into z\nput 4 into it\nrepeat with i = 1 to 20\nadd getIt(i) to z\nend repeat\nput z into gA\nput it into gB",
        "put 0 into z\nrepeat with i = 1 to 20\nadd branchy(i) to z\nput branchy(i) into a\nend repeat\nput z into gA\nput a into gB",
        "put 0 into z\nrepeat with i = 1 to 12\nadd fib(i) to z\nend repeat\nput z into gA",
        "put 0 into gA\nrepeat with i = 1 to 20\nput incA() into z\nend repeat\nput z into gB",
        "put 0 into gA\nrepeat with i = 1 to 20\nput gA + incA() into z\nend repeat\nput z into gB",
        "put 3 into gA\nput 0 into z\nrepeat with i = 1 to 20\nadd readA() + i to z\nend repeat\nput z into gB",
        "put 0 into z\nrepeat with i = 1 to 20\nif sq(i) > 50 and clampv(i, 0, 10) = 10 then add 1 to z\nend repeat\nput z into gA",
        "put 0 into z\nrepeat with i = 1 to 20\nadd cell(i, 1) + cell(2, i) + diff2(i, 3) + diff2(3, i) to z\nend repeat\nput z into gA",
        "global gX\nput [] into gX\nrepeat with i = 1 to 20\nput i / 4 into gX[i]\nend repeat\nput 0 into z\nrepeat with i = 1 to 20\nadd elem(i) to z\nput elem(i) into a\nput elem(21 - i) into gX[i]\nend repeat\nput z into gA\nput a into gB\nput gX into gC",
        "put 0 into bad\nrepeat with i = 1 to 40\nput rnd(6) into r\nif r < 1 or r > 6 then add 1 to bad\nend repeat\nput bad into gA",
        "put 0 into z\nrepeat with i = 1 to 20\nput unsetLocal() into a\nadd 1 to z\nend repeat\nput a into gA\nput z into gB",
        "global gX, gV\nput [] into gX\nput [] into gV\nrepeat with i = 1 to 30\nput i mod 17 into gX[i]\nput (i mod 5) - 2.5 into gV[i]\nend repeat\nrepeat 6\nrepeat with i = 1 to 30\nmoveIt i\nend repeat\nend repeat\nput gX into gA\nput gV into gB",
        "global gX, gV\nput [] into gX\nput [] into gV\nrepeat with i = 1 to 30\nput i mod 17 into gX[i]\nput (i mod 5) - 2.5 into gV[i]\nend repeat\nrepeat with i = 1 to 30\nmoveIt 31 - i\nmoveIt (i mod 30) + 1\nend repeat\nput gX into gA\nput gV into gB",
        "put 0 into gB\nrepeat with i = 1 to 20\nstepB\nend repeat\nput the result into gC",
        "repeat with i = 1 to 20\nsetC i / 3\nend repeat\nput gC + 0 into gA",
        "repeat with i = 1 to 20\nsetC 7\nend repeat",
        "put 0 into gC\nrepeat with i = 1 to 20\npasses i\nend repeat",
        "put 0 into gD\nrepeat with i = 1 to 20\nnoArgs\nnestedCmd i\nend repeat",
        "put 0 into z\nrepeat with i = 1 to 20\nadd sq(sq(i mod 4)) + clampv(sq(i), 10, sq(5)) to z\nend repeat\nput z into gA",
        "put 0 into z\nrepeat with i = 1 to 20\nadd same(x) + same(y) to z\nput same(x) into a\nend repeat\nput z into gA\nput a into gB",
        "global gA\nput 5 into gA\nput 0 into z\nrepeat with i = 1 to 20\nput inc(gA) into gA\nend repeat\nput gA into gB",
        "put 0 into z\nrepeat with i = 1 to 20\nadd clampv(i, 3) to z\nend repeat\nput z into gA",
        "put 0 into z\nrepeat with i = 1 to 20\nadd diff2(i, 3, 4) to z\nend repeat\nput z into gA",
        "repeat with i = 1 to 20\nsetC i\nif i > 100 then add 1 to gA\nend repeat",
        "repeat with i = 1 to 20\nsetC i\nif i = 7 then exit repeat\nend repeat",
        "put 0 into gA\nrepeat with i = 1 to 20\nsetC incA()\nend repeat",
        "put 0 into gA\nrepeat with i = 1 to 20\nsetC incA() + 1\nend repeat",
        "put 0 into gD\nrepeat with i = 1 to 20\nif i mod 2 = 0 then setC i else noArgs\nend repeat",
        "put 0 into z\nrepeat with i = 1 to 20\nput shadow(i) into gA\nadd gA to z\nend repeat\nput z into gB",
        "initQ\nput 3 into q\nrepeat with i = 1 to 20\nbumpQ\nadd 1 to q\nend repeat\nput q into gA\nput getQ() into gB",
        "put 0 into gD\nrepeat with i = 1 to 20\nbeep\nend repeat",
        "put 0 into z\nrepeat with i = 1 to 20\nput sq(i) into it\nadd it to z\nend repeat\nput z into gA",
    };
    static void callLoops(TalkWasm.Backend backend) throws Exception {
        int ran = TalkWasmLoops.executed + TalkWasmLoops.fallbacks;
        for (int i = 0; i < CALL_LOOPS.length; i++) {
            boolean native_ = i <= 10 || i == 12 || i >= 14 && i <= 18 || i >= 20 && i <= 24 || i == 26 || i == 27 || i == 28;
            same(backend, CALL_LOOPS[i], "6", "2.5", native_, CALL_HANDLERS);
            same(backend, CALL_LOOPS[i], "abc", "-0", false, CALL_HANDLERS);
        }
        // handlers of the background and the stack, a nearer one of the same name, and one put in its place later
        bg.setScript("function sq v\nreturn v * v * v\nend sq\nfunction bgOnly v\nglobal gD\nadd v to gD\nreturn sq(v) + 1\nend bgOnly");
        HZ.stack().setScript("function stOnly v\nreturn v - 100\nend stOnly\nfunction bgOnly v\nreturn 0\nend bgOnly");
        same(backend, "put 0 into gD\nput 0 into z\nrepeat with i = 1 to 20\nadd sq(i) + stOnly(i) to z\nput bgOnly(i) into a\nend repeat\nput z into gA\nput a into gB", "1", "1", true, "");
        same(backend, "put 0 into gD\nput 0 into z\nrepeat with i = 1 to 20\nadd sq(i) + stOnly(i) to z\nput bgOnly(i) into a\nend repeat\nput z into gA\nput a into gB", "1", "1", true, CALL_HANDLERS);
        String loop = "on drive x,y\nglobal gA,gB,gC,gD,gCalls\nput 0 into z\nrepeat with i = 1 to 20\nadd stOnly(i) to z\nend repeat\nput z into gA\nend drive";
        card.setScript(loop);
        String first = run(backend, "1", "1");
        bg.setScript("function stOnly v\nreturn v + 1000\nend stOnly"); // now the background's comes first
        String second = run(backend, "1", "1");
        card.setScript(loop + "\n");
        String expected = run(null, "1", "1");
        check(second.equals(expected) && !second.equals(first), "an inlined handler stayed after a nearer one appeared\n" + first + "\n" + second + "\n" + expected);
        bg.setScript("function stOnly v\nreturn v + 2000\nend stOnly"); // the handler itself changes
        String third = run(backend, "1", "1");
        card.setScript(loop + "\n\n");
        check(third.equals(run(null, "1", "1")), "an edited handler was not read again\n" + third);
        bg.setScript(""); HZ.stack().setScript("");
        // random expressions of calls
        Random r = new Random(3);
        String[] atoms = {"i", "a", "b", "0.5", "3", "-2", "x"};
        String[] calls = {"sq(E)", "half(E)", "clampv(E, 1, 9)", "same(E)", "branchy(E)", "dist(E, E)", "cell(E, E)", "inc(E)", "getIt(E)", "readA()"};
        for (int k = 0; k < 150; k++) {
            StringBuilder body = new StringBuilder("put 1 into a\nput y into b\nput 0 into gA\nrepeat with i = 1 to 15\n");
            for (int st = 0; st < 3; st++) {
                String e = callExpr(r, atoms, calls, 2);
                String dest = new String[]{"a", "b", "gB", "gC"}[r.nextInt(4)];
                body.append(r.nextInt(4) == 0 ? "add " + e + " to " + dest : "put " + e + " into " + dest).append('\n');
            }
            if (r.nextInt(3) == 0) body.append("setC ").append(callExpr(r, atoms, calls, 1)).append('\n');
            body.append("end repeat\nput a into gA\nput b into gD");
            same(backend, body.toString(), new String[]{"4", "0.25", "-3"}[k % 3], "2", false, CALL_HANDLERS);
        }
        callRuns = TalkWasmLoops.executed + TalkWasmLoops.fallbacks - ran;
        check(callRuns >= 40, "loops with calls ran natively only " + callRuns + " times");
    }
    static int callRuns;
    static String callExpr(Random r, String[] atoms, String[] calls, int depth) {
        String a = depth <= 0 || r.nextInt(3) == 0 ? atoms[r.nextInt(atoms.length)] : calls[r.nextInt(calls.length)];
        while (a.contains("E")) a = a.replaceFirst("E", callExpr(r, atoms, calls, depth - 1));
        switch (r.nextInt(4)) {
            case 0: return a + " + " + atoms[r.nextInt(atoms.length)];
            case 1: return a + " * " + (depth > 0 ? callExpr(r, atoms, calls, depth - 1) : "2");
            default: return a;
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("hz.talk.wasm.loopthreshold", "1");
        System.setProperty("hz.talk.wasm.loopslice", "40"); // slices end often: abort/poll points between passes
        System.setProperty("hz.talk.wasm.statementthreshold", args.length > 0 && args[0].equals("--statements") ? "1" : "1000000000");
        Platform.set(new PortablePlatform()); Host.set(new HeadlessHost()); UiHost.set(new UiHost()); MenuNodes.set(new PlainMenus());
        HZ.setIntl(new International("en"));
        OStack stack = new OStack(null); HZ.setStack(stack); stack.rsrc = new Rsrc(stack); stack.setScript("");
        card = new OCard(stack); stack.curCard = card; bg = new OBackground(stack); bg.setScript(""); card.bg = bg; card.parent = bg; bg.parent = stack;
        field = new OField(card, 1); card.fldList.add(field); card.partsList.add(field);
        TalkPump.start(); TTalk.lockErrorDialogs = true; TTalk.errorDialogForTest = () -> 0;
        TalkWasmTest.NodeBackend node;
        try { node = new TalkWasmTest.NodeBackend(); } catch (IOException e) { TestSkip.whole("Node is required"); return; }
        PrintStream stdout = System.out, stderr = System.err;
        try (TalkWasmTest.NodeBackend backend = node; PrintStream quiet = new PrintStream(OutputStream.nullOutputStream())) {
            System.setOut(quiet); if (!Boolean.getBoolean("hz.talk.wasm.looptrace")) System.setErr(quiet);
            String[] fixed = {
                "put 0 into t\nrepeat with i = 1 to x\nadd i to t\nend repeat\nput t into gA\nput i into gB",
                "put 0 into z\nrepeat with i = 1 to 300\nput z + 0.25 into z\nend repeat\nput z into gA\nreturn z & \" done\"",
                "put 0 into z\nrepeat with i = x down to -3\nadd i * i to z\nend repeat\nput z into gA\nput i into gB",
                "put 0 into n\nrepeat 50 times\nadd 1 to n\nend repeat\nput n into gA",
                "put 0 into n\nrepeat for 7\nadd 2 to n\nend repeat\nput n into gA",
                "put 1 into a\nput 1 into b\nrepeat with i = 1 to 40\nput a + b into t\nput b into a\nput t into b\nend repeat\nput a into gA\nput b into gB\nput t into gC",
                "put 0 into z\nrepeat while z < 100\nadd 0.5 to z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat until z >= 10\nadd 1 to z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat forever\nadd 3 to z\nif z > 200 then exit repeat\nend repeat\nput z into gA",
                "put 0 into z\nput 0 into k\nrepeat with i = 1 to 100\nif i mod 3 = 0 then next repeat\nadd i to z\nif z > 1000 then exit repeat\nadd 1 to k\nend repeat\nput z into gA\nput k into gB\nput i into gC",
                "put 0 into z\nrepeat with i = 1 to 20\nif i mod 2 = 0 then\nadd i to z\nelse if i mod 3 = 0 then\nsubtract i from z\nelse\nmultiply z by 2\nend if\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 10\nrepeat with j = i down to 1\nadd j to z\nend repeat\nrepeat 2\nadd 1 to z\nend repeat\nend repeat\nput z into gA\nput j into gB",
                "put 0 into z\nrepeat with i = 1 to 30\nput 0.1 + 0.2 into a\nif a = 0.3 then add 1 to z\nif a > 0.3 then add 100 to z\nif a <> 0.3 then add 1000 to z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 30\nput i / 3 into a\nput a * 3 into b\nif b = i then add 1 to z\nend repeat\nput a into gA\nput b into gB\nput z into gC",
                "put 5 into a\nrepeat with i = 1 to 12\nput 0 into a\nput \"7\" into b\nput 2.50 into c\nput x into d\nend repeat\nput a into gA\nput b into gB\nput c into gC\nput d into gD",
                "put 0 into z\nrepeat with i = 1 to 12\nput 2^i into a\nput sqrt(a) + abs(-i) + trunc(i/7) + round(i/2) + min(i,5) + max(i,3) into b\nadd b to z\nend repeat\nput z into gA\nput a into gB",
                "put 0 into z\nrepeat with i = 1 to 12\nget i * 2\nadd it to z\nend repeat\nput z into gA\nput it into gB",
                "put 0 into z\nrepeat with i = 1 to 20\nput i into i\nadd 1 to z\nput 99 into i\nend repeat\nput i into gA\nput z into gB",
                "put 1 into z\nrepeat with i = 1 to 80\nmultiply z by 3\nend repeat\nput z into gA",
                "put 1 into z\nrepeat with i = 1 to 40\nput z * 7 into z\nend repeat\nput z into gA",
                "put 2147483640 into z\nrepeat with i = 1 to 20\nadd 1 to z\nend repeat\nput z into gA\nput z mod 7 into gB",
                "put 0 into z\nrepeat with i = 1 to 20\nput (i - 10) mod 3 into a\nput (i - 10) div 3 into b\nadd a + b to z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nput (i / 2) mod 3 into a\nadd a to z\nend repeat\nput z into gA",
                "put 10 into z\nrepeat with i = 1 to 20\nput z / (i - 8) into a\nend repeat\nput a into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nadd 1 to z\nput z / (i - 8) into a\nadd 1 to gCalls\nend repeat\nput a into gA",
                "put 0 into z\nrepeat with i = 1 to 15\nadd 1 to z\nif i = 9 then put \"abc\" into z\nend repeat\nput z into gA",
                "put 0 into z\nput 0 into n\nrepeat with i = 1 to 15\nadd 1 to n\nput bump() into z\nend repeat\nput z into gA\nput n into gB",
                "put 0 into z\nrepeat with i = 1 to 15\nadd 1 to z\nput z into card field 1\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 3 * x\nrepeat with j = 1 to i / 2\nadd 1 to z\nend repeat\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nrepeat i / 3\nadd 1 to z\nend repeat\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nif (i > 3) and (i < 9) or i = 15 then add 1 to z\nif i is not 4 and z is 2 then add 10 to z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nif i >= 5 and i ≤ 7 or i ≥ 18 then add 1 to z\nif i ≠ 2 then add 100 to z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nput i into a\nend repeat\nput a into gA\nput the result into gB",
                "put empty into z\nrepeat with i = 1 to 20\nadd i to z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nadd pi to z\nput z + empty into z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 2000\nput (z * 31 + i) mod 65521 into z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 300\nput 0 into w\nrepeat while w < 50\nadd 1 to w\nend repeat\nadd w to z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with py = 0 to 8\nrepeat with px = 0 to 8\nput px / 8 * 3 - 2 into cr\nput py / 8 * 2 - 1 into ci\nput 0 into a\nput 0 into b\nput 0 into k\nrepeat while k < 30 and a*a + b*b < 4\nput a*a - b*b + cr into t\nput 2*a*b + ci into b\nput t into a\nadd 1 to k\nend repeat\nadd k to z\nend repeat\nend repeat\nput z into gA\nput b into gB\nput t into gC",
                "put 0 into z\nrepeat with i = 1 to 20\nput (0 - i) * 0 into a\nput a * 5 into b\nput a + 0 into c\nput b / 3 into d\nend repeat\nput a into gA\nput b into gB\nput c into gC\nput d into gD",
                "put 0 into bad\nput 0 into s\nput 0 into t\nput 0 into u\nrepeat with i = 1 to 300\nput random of 5 into r\nif r < 1 or r > 5 then add 1 to bad\nadd r to s\nput random(i) into q\nif q < 1 or q > i then add 1 to bad\nadd random of 1 + 1 to t\nadd random(0) + random(-3) to u\nend repeat\nput bad into gA\nif s > 300 and s < 1500 then put 1 into gB\nput t into gC\nput u into gD",
                "put 0 into count\nrepeat 30\nrepeat 20\nget char (random of 5) of \"ABCDE\"\nput 1+10+100+100 into it\nend repeat\ndo \"get empty\"\nadd 1 to count\nend repeat\nput count into gA\nput it into gB",
                "put 0 into count\nrepeat 30\nrepeat 20\nput 1+10+100+100 into it\nget char (random of 5) of \"ABCDE\"\nend repeat\nif it is in \"ABCDE\" then add 1 to count\nend repeat\nput count into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nput char (random of 1) of \"ABCDE\" into a\nput char (i mod 5) + 1 of \"HELLO\" into b\nput b into c\nend repeat\nput a into gA\nput b into gB\nput c into gC",
                "put 0 into z\nrepeat with i = 1 to 20\nput char i of \"HELLO\" into b\nend repeat\nput b into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nput char 2 of \"HELLO\" into b\nput b + 1 into z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nput char 2 of \"HELLO\" into b\nif b = 3 then add 1 to z\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nput random(2.5) into b\nadd b to z\nend repeat\nif z >= 20 and z <= 60 then put 1 into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nput i into b\nif i > 10 then put char 3 of \"XYZW\" into b\nend repeat\nput b into gA",
                "put \"abc\" into a\nput 0 into z\nrepeat with i = 1 to 20\nput i * 2 into a\nadd a to z\nend repeat\nput a into gA\nput z into gB",
                "put \"abc\" into a\nput 0 into z\nrepeat with i = 1 to 20\nif i > 5 then put 1 into a\nadd 1 to z\nend repeat\nput a into gA\nput z into gB",
                "put \"abc\" into a\nput 0 into z\nrepeat with i = 1 to 20\nif i > 5 then put 1 into a\nadd a to z\nend repeat\nput a into gA\nput z into gB",
                "put \"abc\" into a\nput 0 into z\nrepeat with i = 1 to 20\nadd 1 to z\nif z > 10 then exit repeat\nput z into a\nend repeat\nput a into gA\nput z into gB",
                "put \"abc\" into a\nput 0 into z\nrepeat with i = 1 to 20\nput a + 1 into a\nend repeat\nput a into gA",
                "put 0 into z -- comment\nrepeat with i = 1 to 20 -- count\n-- a comment line\nadd i to z -- add\nend repeat\nput z into gA",
                "put 0 into z\nrepeat with i = 1 to 20\nadd i to z\nend repeat\nput z into gA\nput 0 into z\nrepeat with i = 1 to 20\nadd i*2 to z\nend repeat\nput z into gB",
            };
            for (String body : fixed) {
                same(backend, body, "6", "2", false);
                same(backend, body, "13", "0.5", false);
            }
            // a few that must really run natively
            same(backend, fixed[0], "500", "1", true);
            same(backend, fixed[1], "1", "1", true);
            same(backend, fixed[5], "1", "1", true);
            same(backend, fixed[9], "1", "1", true);
            same(backend, fixed[36], "1", "1", true);
            for (String body : fixed) if (body.contains("repeat 30\nrepeat 20") || body.contains("random of 5 into r")) { // HC速度計's script test
                int fell = TalkWasmLoops.fallbacks;
                same(backend, body, "1", "1", true);
                check(TalkWasmLoops.fallbacks == fell, "random/char loop fell back to the interpreter:\n" + body);
            }
            // values at entry: plain numbers only
            for (String value : new String[]{"007", "+3", "3.0", " 5", "", "1e3", "-0", "2147483648", "-2147483648", "1.23456789", "abc"})
                same(backend, "put x into z\nrepeat with i = 1 to 10\nadd 1 to z\nif z = 12 then add 100 to z\nend repeat\nput z into gA\nput x into gB", value, "2", false);
            // a user handler for add, a function, a variable named like a function or constant
            bg.setScript("on add a\nglobal gCalls\nadd 1 to gCalls\npass add\nend add");
            same(backend, fixed[0], "30", "1", false);
            bg.setScript("function sqrt a\nreturn a+7\nend sqrt");
            same(backend, fixed[15], "1", "1", false);
            bg.setScript("");
            same(backend, "put 3 into ten\nput 0 into z\nrepeat with i = 1 to 20\nadd ten to z\nend repeat\nput z into gA", "1", "1", false);
            // the variable is made in the loop, before the loop, by the loop, in some runs of it only
            for (String body : new String[]{
                    "put 0 into z\nrepeat with i = 1 to 20\nadd one to z\nif i > 14 then put 10 into one\nend repeat\nput z into gA",
                    "put 0 into z\nput 5 into two\nrepeat with i = 1 to 20\nif two > i then add two to z\nend repeat\nput z into gA",
                    "put 0 into z\nput 0 into two\nrepeat while two < 30\nadd 1 to two\nadd two to z\nend repeat\nput z into gA",
                    "put 0 into z\nrepeat 2\nrepeat with one = 3 to 20\nif one > 4 then add one to z\nend repeat\nend repeat\nput z into gA",
                    "put 0 into z\nrepeat with k = 1 to 3\nrepeat with i = 1 to 20\nadd one to z\nif k = 2 then put i into one\nif one > 8 then add 100 to z\nend repeat\nend repeat\nput z into gA",
                    // first in a condition, before = + and [
                    "put 0 into z\nput 5 into two\nrepeat with i = 1 to 20\nif two = i then add 100 to z\nif two + 1 < i then add two to z\nend repeat\nput z into gA",
                    "put 0 into z\nrepeat with i = 1 to 20\nif one = 1 then add 1 to z else add 100 to z\nif i > 14 then put 10 into one\nend repeat\nput z into gA",
                    "put 0 into z\nput 0 into two\nrepeat while two + 1 < 30\nadd 1 to two\nadd two to z\nend repeat\nput z into gA",
                    "put 0 into z\nput [] into one\nrepeat with i = 1 to 20\nput i * 3 into one[i]\nend repeat\nrepeat with i = 1 to 20\nif one[i] > 30 then add one[i] to z\nend repeat\nput z into gA"})
                same(backend, body, "1", "1", false);
            // the same in a function the loop calls, which the loop takes in
            same(backend, "put 0 into z\nrepeat with i = 1 to 8\nput steps(z) into z\nend repeat\nput z into gA", "1", "1", false,
                    "\nfunction steps v\nrepeat with k = 1 to 2\nadd one to v\nrepeat with one = 3 to 6\nadd 1 to v\nend repeat\nend repeat\nreturn v\nend steps");
            // add one to z was read first while one was the constant, put 10 into one while it was a variable
            String late = "on drive x,y\nglobal gA\nif x then put 3 into one\nput 0 into z\nrepeat with i = 1 to y\nadd one to z\nif y < 2 then exit repeat\nput 10 into one\nend repeat\nput z into gA\nend drive";
            String[] seen = new String[2];
            for (int k = 0; k < 2; k++) {
                card.setScript(late + HELPERS);
                run(null, "false", "1");
                run(null, "true", "20");
                for (int again = 0; again < 3; again++) seen[k] = run(k == 0 ? null : backend, "false", "20"); // (compiled in the first)
            }
            check(seen[0].equals(seen[1]) && seen[0].contains("ga=191"), "a variable named one after the constant\ninterpreter=" + seen[0] + "\nwasm=       " + seen[1]);
            // the statement before the loop already ran: a fallback goes on from the failing pass, not from the start
            same(backend, "add 1 to gCalls\nput 0 into z\nrepeat with i = 1 to 50\nadd i to z\nif i = 30 then put z / 0 into q\nend repeat\nput z into gA", "1", "1", false);
            pixelLoops(backend);
            numberLoops(backend);
            callLoops(backend);
            // random loops
            random = new Random(args.length > 1 ? Long.parseLong(args[1]) : 7);
            String[] vars = {"a", "b", "c", "i"};
            int n = 0;
            for (int k = 0; k < 600; k++) {
                StringBuilder body = new StringBuilder("put x into a\n" + (k % 7 == 0 ? "put \"txt\" into b\n" : "put y into b\n") + "put 1 into c\n");
                String head = new String[]{"repeat with i = 1 to 25", "repeat with i = 30 down to 7", "repeat 18", "repeat while c < 1000", "repeat until c > 500 or c < -500"}[k % 5];
                if (k % 5 >= 2) body.append("put 0 into i\nput 0 into w\n");
                body.append(head).append('\n');
                if (k % 5 >= 3) body.append("add 7 to c\nadd 1 to w\nif w > 40 then exit repeat\n"); // ends even past next repeat
                int count = 2 + random.nextInt(4);
                for (int s = 0; s < count; s++) body.append(stmt(vars, 2)).append('\n');
                body.append("end repeat\nput a into gA\nput b into gB\nput c into gC\nput i into gD");
                String x = new String[]{"3", "-2", "0.5", "17", "1.25"}[random.nextInt(5)], y = new String[]{"2", "7", "-3", "0.125"}[random.nextInt(4)];
                same(backend, body.toString(), x, y, false);
                n++;
            }
            System.setOut(stdout); System.setErr(stderr);
            System.out.println("TalkWasmLoopsTest: " + checks + " checks (" + n + " random loops); " + TalkWasmLoops.compiled + " loop modules, "
                    + TalkWasmLoops.rejected + " rejected, " + TalkWasmLoops.executed + " finished natively, " + TalkWasmLoops.fallbacks
                    + " fell back mid-loop, " + TalkWasmLoops.slices + " slices; random pixel loops ran natively " + pixelRuns + " times, loops over numbers " + numberRuns + ", loops with calls " + callRuns);
        } finally { System.setOut(stdout); System.setErr(stderr); TalkWasm.backend = null; }
    }
}
