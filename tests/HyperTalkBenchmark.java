import java.awt.Window;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

/** Interpreter microbenchmarks; run after build.sh with
 * java -Dhz.sandbox=allow -Dhz.launcher=false -cp build/classes:build/test-classes HyperTalkBenchmark [case | profile [case] | numeric [case]]
 * ("profile" runs one case, or all of them, for 20 seconds without printing: attach a profiler such as JFR;
 * "numeric" runs the long number loops).
 * Each case runs as a handler of the card script, as stack code does, so the per-object caches apply.
 */
public class HyperTalkBenchmark {
    private static final int ITERATIONS = 5000;
    private static final String N = Integer.toString(ITERATIONS);

    /** The card script used by the handler-call cases. */
    private static final String CARD_SCRIPT = String.join("\n",
            "function double x",
            "  return x * 2",
            "end double",
            "on bump",
            "  global gCount",
            "  add 1 to gCount",
            "end bump",
            "function classify n",
            "  if n < 10 then",
            "    return \"small\"",
            "  else if n < 100 then",
            "    return \"medium\"",
            "  else",
            "    return \"large\"",
            "  end if",
            "end classify",
            "function recursiveFib n",
            "  if n < 2 then return n",
            "  return recursiveFib(n - 1) + recursiveFib(n - 2)",
            "end recursiveFib");

    /** Runs a case the way stacks run code: as a handler of the card script. */
    private static Result executeHandler(Method method, String body) throws Exception {
        OCard card = PCARD.pc.stack.curCard;
        String script = CARD_SCRIPT + "\nfunction runCase\n" + body + "\nend runCase";
        if (!script.equals(String.join("\n", card.scriptList))) card.setScript(script);
        return execute(method, "return runCase()");
    }

    private static Result execute(Method method, String script) throws Exception {
        MemoryData memory = new MemoryData();
        memory.treeset = new TreeSet<>();
        memory.nameList = new ArrayList<>();
        memory.valueList = new ArrayList<>();
        TTalk.stop = false;
        OCard card = PCARD.pc.stack.curCard;
        return (Result) method.invoke(TTalk.talk, card, card, "benchmark", script,
                memory, new String[0], 1);
    }

    private static double measure(Method method, String name, String script, String expected) throws Exception {
        for (int i = 0; i < 3; i++) {
            Result result = executeHandler(method, script);
            if (!expected.equals(result.theResult)) throw new AssertionError(name + ": " + result.theResult);
        }
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 10; i++) {
            long start = System.nanoTime();
            Result result = executeHandler(method, script);
            long elapsed = System.nanoTime() - start;
            if (!expected.equals(result.theResult)) throw new AssertionError(name + ": " + result.theResult);
            best = Math.min(best, elapsed);
        }
        double perIteration = best / (double) ITERATIONS;
        System.out.printf("%-14s %9.3f ms/run %9.0f ns/iteration%n", name, best / 1_000_000.0, perIteration);
        return perIteration;
    }

    /** name -> {handler body, expected result} */
    static Map<String, String[]> cases() {
        Map<String, String[]> cases = new LinkedHashMap<>();
        String loop = "repeat with i = 1 to " + N + "\n";
        cases.put("arithmetic", new String[]{"put 0 into total\n" + loop
                + "add i to total\nend repeat\nreturn total", "12502500"});
        cases.put("assignment", new String[]{"put 0 into value\n" + loop
                + "put i into value\nend repeat\nreturn value", N});
        cases.put("expression", new String[]{"put 0 into total\n" + loop
                + "put total + i into total\nend repeat\nreturn total", "12502500"});
        StringBuilder manyLocals = new StringBuilder();
        for (int i = 0; i < 80; i++) manyLocals.append("put 1 into v").append(i).append('\n');
        manyLocals.append(loop).append("add v79 to v78\nend repeat\nreturn v78");
        cases.put("80 locals", new String[]{manyLocals.toString(), Integer.toString(ITERATIONS + 1)});
        cases.put("inline if", new String[]{"put 0 into total\n" + loop
                + "if i mod 2 = 0 then add 1 to total\nend repeat\nreturn total", "2500"});
        cases.put("block if", new String[]{"put 0 into a\nput 0 into b\n" + loop
                + "if i mod 3 = 0 then\nadd 1 to a\nelse if i mod 3 = 1 then\nadd 1 to b\nelse\nnext repeat\n"
                + "end if\nend repeat\nreturn a & \",\" & b", "1666,1667"});
        cases.put("repeat while", new String[]{"put 0 into i\nrepeat while i < " + N
                + "\nadd 1 to i\nend repeat\nreturn i", N});
        cases.put("nested repeat", new String[]{"put 0 into total\nrepeat with i = 1 to 50\n"
                + "repeat with j = 1 to 100\nadd 1 to total\nend repeat\nend repeat\nreturn total", N});
        cases.put("put after", new String[]{"put empty into s\n" + loop
                + "put \"ab\" after s\nend repeat\nreturn length(s)", Integer.toString(2 * ITERATIONS)});
        cases.put("concat", new String[]{"put empty into s\n" + loop
                + "put s & \"x\" into s\nend repeat\nreturn the number of chars of s", N});
        cases.put("item read", new String[]{"put \"a,b,c,d,e,f,g,h,i,j\" into list\nput 0 into n\n" + loop
                + "put item (i mod 10) + 1 of list into x\nif x is \"c\" then add 1 to n\nend repeat\nreturn n", "500"});
        cases.put("word/char", new String[]{"put \"alpha beta gamma delta\" into s\nput 0 into n\n" + loop
                + "put char 1 of word 3 of s into x\nif x = \"g\" then add 1 to n\nend repeat\nreturn n", N});
        cases.put("line read", new String[]{"put empty into t\nrepeat with i = 1 to 500\n"
                + "put i & return after t\nend repeat\nput 0 into total\n" + loop
                + "add line (i mod 500) + 1 of t to total\nend repeat\nreturn total", "1252500"});
        cases.put("lines of text", new String[]{"put empty into t\nrepeat with i = 1 to " + N
                + "\nput \"line \" & i & return after t\nend repeat\nput 0 into n\n"
                + "repeat with i = 1 to the number of lines of t\nif word 2 of line i of t is i then add 1 to n\n"
                + "end repeat\nreturn n", N});
        StringBuilder globals = new StringBuilder("global");
        for (int i = 0; i < 100; i++) globals.append(i == 0 ? " g" : ", g").append(i);
        cases.put("100 globals", new String[]{globals + "\nput 0 into g99\n" + loop
                + "add 1 to g99\nend repeat\nreturn g99", N});
        cases.put("put into item", new String[]{"put \"0,0,0,0,0\" into list\n" + loop
                + "put i into item (i mod 5) + 1 of list\nend repeat\nreturn list", "5000,4996,4997,4998,4999"});
        cases.put("builtin fn", new String[]{"put 0 into total\n" + loop
                + "put total + abs(-1) + max(i, 3) - trunc(i / 1) into total\nend repeat\nreturn total",
                Integer.toString(ITERATIONS + 3)});
        cases.put("user function", new String[]{"put 0 into total\n" + loop
                + "put total + double(i) into total\nend repeat\nreturn total", "25005000"});
        cases.put("user command", new String[]{"global gCount\nput 0 into gCount\n" + loop
                + "bump\nend repeat\nreturn gCount", N});
        cases.put("one-line cmd", new String[]{"global gCount\nput 0 into gCount\n" + loop
                + "if i > 0 then bump\nend repeat\nreturn gCount", N});
        cases.put("fn with if", new String[]{"put 0 into n\n" + loop
                + "if classify(i) is \"medium\" then add 1 to n\nend repeat\nreturn n", "90"});
        cases.put("the property", new String[]{"put 0 into n\n" + loop
                + "if the itemDelimiter is \",\" then add 1 to n\nend repeat\nreturn n", N});
        cases.put("string cmp", new String[]{"put 0 into n\nput \"hello world\" into s\n" + loop
                + "if s contains \"wor\" and s is not \"x\" then add 1 to n\nend repeat\nreturn n", N});
        cases.put("do", new String[]{"put 0 into total\n" + loop
                + "do \"add 1 to total\"\nend repeat\nreturn total", N});
        cases.put("field", new String[]{"put 0 into total\n" + loop
                + "put i into card field 1\nadd card field 1 to total\nend repeat\nreturn total", "12502500"});
        return cases;
    }

    /** name -> handler body; each runs the loop {@value #NUMERIC_ITERATIONS} times: what numbers cost once the JIT has them.
     *  The value goes to the output, so that a run with -Dhz.talk.jit=false can be compared with it. */
    static Map<String, String> numericCases() {
        Map<String, String> cases = new LinkedHashMap<>();
        String loop = "repeat with i = 1 to " + NUMERIC_ITERATIONS + "\n";
        cases.put("lcg", "put 1 into x\n" + loop + "put (x * 17 + 31) mod 65536 into x\nend repeat\nreturn x");
        cases.put("sum", "put 0 into total\n" + loop + "add i to total\nend repeat\nreturn total");
        cases.put("branches", "put 0 into a\nput 0 into b\n" + loop
                + "if i mod 3 = 0 then\nadd 1 to a\nelse\nadd 2 to b\nend if\nend repeat\nreturn a & \",\" & b");
        cases.put("fibonacci", "put 0 into a\nput 1 into b\n" + loop
                + "put (a + b) mod 1000000 into t\nput b into a\nput t into b\nend repeat\nreturn a");
        cases.put("collatz", "put 0 into steps\n" + loop + "put i into n\nrepeat while n > 1\n"
                + "if n mod 2 = 0 then\nput n div 2 into n\nelse\nput 3 * n + 1 into n\nend if\nadd 1 to steps\n"
                + "if steps mod 1024 = 0 then exit repeat\nend repeat\nend repeat\nreturn steps");
        cases.put("real", "put 0.5 into x\nput 0 into y\n" + loop
                + "put x * 1.0000001 + 0.25 into x\nput y + x / 3 into y\nend repeat\nreturn y");
        cases.put("sqrt", "put 0 into total\n" + loop + "add sqrt(i) to total\nend repeat\nreturn total");
        cases.put("sin+trunc", "put 0 into total\n" + loop + "add trunc(sin(i) * 100) to total\nend repeat\nreturn total");
        cases.put("mandelbrot", "put 0 into inside\nput -0.75 into cx\nput 0.1 into cy\nput 0 into zx\nput 0 into zy\n" + loop
                + "put zx * zx - zy * zy + cx into t\nput 2 * zx * zy + cy into zy\nput t into zx\n"
                + "if zx * zx + zy * zy > 4 then\nadd 1 to inside\nput 0 into zx\nput 0 into zy\nend if\nend repeat\nreturn inside");
        cases.put("recursion", "return recursiveFib(23)");
        cases.put("text mix", "put empty into s\n" + loop + "put i mod 10 into item 2 of s\nend repeat\nreturn s");
        return cases;
    }

    private static final int NUMERIC_ITERATIONS = 200000;

    private static void runNumeric(Method method, String only) throws Exception {
        for (Map.Entry<String, String> c : numericCases().entrySet()) {
            if (only != null && !c.getKey().equals(only)) continue;
            String value = null;
            long best = Long.MAX_VALUE;
            for (int i = 0; i < Integer.getInteger("bench.runs", 12); i++) {
                long start = System.nanoTime();
                Result result = executeHandler(method, c.getValue());
                long elapsed = System.nanoTime() - start;
                if (value != null && !value.equals(result.theResult)) throw new AssertionError(c.getKey() + ": " + value + " then " + result.theResult);
                value = result.theResult;
                if (i >= 4) best = Math.min(best, elapsed);
            }
            System.out.printf("%-12s %10.1f ns/iteration   %s%n", c.getKey(), best / (double) NUMERIC_ITERATIONS, value);
        }
    }

    public static void main(String[] args) throws Exception {
        try {
            PCARD.pc = new PCARD();
            HZ.setIntl(new International("English"));
            OStack stack = new OStack(PCARD.pc);
            HZ.setStack(stack);
            OCard card = AuthoringUndoTest.setup(stack);
            stack.cdCacheList.add(card);
            stack.cardIdList.add(card.id);
            card.parent = card.bg;
            card.bg.parent = stack;
            card.bg.setScript("");
            stack.setScript("");
            card.setScript(CARD_SCRIPT);
            OField field = new OField(card, 2);
            AuthoringUndoTest.add(card, field);
            Method init = TTalk.class.getDeclaredMethod("init");
            init.setAccessible(true);
            TTalk.talk = new TTalk();
            init.invoke(TTalk.talk);
            Method execute = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class,
                    String.class, String.class, MemoryData.class, String[].class, int.class);
            execute.setAccessible(true);

            String lateVariable = "repeat with i = 1 to 2\nput delayed into result\n"
                    + "if i = 1 then do \"put 42 into delayed\"\nend repeat\nreturn result";
            if (!"42".equals(execute(execute, lateVariable).theResult))
                throw new AssertionError("a newly declared variable must invalidate cached token types");

            if (args.length > 0 && args[0].equals("numeric")) {
                runNumeric(execute, args.length > 1 ? args[1] : null);
                System.exit(0);
            }
            Map<String, String[]> cases = cases();
            if (args.length > 0 && args[0].equals("profile")) {
                long until = System.currentTimeMillis() + 20_000;
                while (System.currentTimeMillis() < until) {
                    for (Map.Entry<String, String[]> c : cases.entrySet()) {
                        if (args.length > 1 && !c.getKey().equals(args[1])) continue;
                        Result result = executeHandler(execute, c.getValue()[0]);
                        if (!c.getValue()[1].equals(result.theResult))
                            throw new AssertionError(c.getKey() + ": " + result.theResult);
                    }
                }
                return;
            }
            // Warm every case up first: the interpreter is one large call graph, and a case measured
            // while the JIT is still compiling it for the others is measured at interpreter speed.
            for (int round = 0; round < 3; round++) {
                for (Map.Entry<String, String[]> c : cases.entrySet()) {
                    if (args.length > 0 && !c.getKey().equals(args[0])) continue;
                    executeHandler(execute, c.getValue()[0]);
                }
            }
            double sum = 0;
            for (Map.Entry<String, String[]> c : cases.entrySet()) {
                if (args.length > 0 && !c.getKey().equals(args[0])) continue;
                sum += Math.log(measure(execute, c.getKey(), c.getValue()[0], c.getValue()[1]));
            }
            if (args.length == 0) System.out.printf("geometric mean %.0f ns/iteration%n", Math.exp(sum / cases.size()));

            card.setScript(CARD_SCRIPT);
            if (!"4".equals(execute(execute,
                    "put \"1.5\" into total\nadd \"2.5\" to total\nreturn total").theResult))
                throw new AssertionError("add must retain numeric string conversion");
            String previousPattern = TTalk.numberFormatPattern;
            java.text.DecimalFormat previousFormat = TTalk.numFormat;
            try {
                if (!"3.00".equals(execute(execute,
                        "set numberFormat to \"0.00\"\nput 1 into total\nadd 2 to total\nreturn total").theResult))
                    throw new AssertionError("add must retain numberFormat");
            } finally {
                TTalk.numberFormatPattern = previousPattern;
                TTalk.numFormat = previousFormat;
            }
        } finally {
            for (Window window : Window.getWindows()) window.dispose();
        }
        System.exit(0);
    }
}
