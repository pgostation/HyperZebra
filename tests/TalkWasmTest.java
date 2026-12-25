import java.io.*;
import java.lang.reflect.Method;
import java.util.*;

/** Runs emitted binaries in a real Wasm engine, through the same function entry used by the web player. */
public class TalkWasmTest {
    static int checks;
    static Method execute;
    static void check(boolean value, String label) { checks++; if (!value) throw new AssertionError(label); }
    static final class NodeBackend implements TalkWasm.Backend, AutoCloseable {
        final Process node;
        final BufferedReader in;
        final PrintWriter out;
        /** -Dtalkwasm.jvm=true: the desktop's translator (TalkWasmJvm) instead of Node, the same checks */
        static final boolean JVM = Boolean.getBoolean("talkwasm.jvm");
        TalkWasm.Backend jvm;
        NodeBackend() throws IOException {
            if (JVM) { node = null; in = null; out = null; TalkWasmLoops.forgetResident(); jvm = TalkWasmJvm.testBackend(); return; }
            node = new ProcessBuilder("node", "tools/wasm-core/talkwasm-runner.cjs").redirectError(ProcessBuilder.Redirect.INHERIT).start();
            in = node.inputReader(); out = new PrintWriter(node.outputWriter(), true);
            TalkWasmLoops.forgetResident();
            TalkWasm.store = new TalkWasm.Store() { // the runner's shared memory
                public void ensure(int bytes) { ask("ensure " + bytes); }
                public void put(int[] cells, int from, int count, int address) {
                    java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(count * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                    for (int i = 0; i < count; i++) b.putInt(cells[from + i]);
                    ask("put " + address + " " + Base64.getEncoder().encodeToString(b.array()));
                }
                public void get(int[] cells, int from, int count, int address) {
                    String r = ask("get " + address + " " + count);
                    java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(r.equals("-") ? new byte[0] : Base64.getDecoder().decode(r)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                    for (int i = 0; i < count; i++) cells[from + i] = b.getInt();
                }
            };
        }
        String ask(String text) {
            out.println(text);
            try { String r = in.readLine(); if (r == null || r.startsWith("ERROR")) throw new AssertionError("Wasm engine: " + r); return r; }
            catch (IOException e) { throw new UncheckedIOException(e); }
        }
        public TalkWasm.Code compile(byte[] module) {
            if (jvm != null) {
                TalkWasm.Code code = jvm.compile(module);
                if (code == null && Boolean.getBoolean("talkwasm.jvmstrict")) throw new AssertionError("TalkWasmJvm did not translate a module");
                return code;
            }
            int id = Integer.parseInt(ask("compile " + Base64.getEncoder().encodeToString(module)));
            return new TalkWasm.Code() {
                int kind;
                public double run(double[] args) {
                    StringBuilder command = new StringBuilder("run " + id);
                    for (double a : args) command.append(' ').append(a);
                    String[] result = ask(command.toString()).split(" ");
                    kind = Integer.parseInt(result[1]);
                    return Double.parseDouble(result[0]);
                }
                public int kind() { return kind; }
                public double runMemory(double[] io) {
                    StringBuilder command = new StringBuilder("mem " + id);
                    for (double a : io) command.append(' ').append(a);
                    String[] result = ask(command.toString()).split(" ");
                    for (int i = 0; i < io.length; i++) io[i] = Double.parseDouble(result[i + 1]);
                    return Double.parseDouble(result[0]);
                }
                public double runShared(double[] io) {
                    StringBuilder command = new StringBuilder("shared " + id);
                    for (double a : io) command.append(' ').append(a);
                    String[] result = ask(command.toString()).split(" ");
                    for (int i = 0; i < io.length; i++) io[i] = Double.parseDouble(result[i + 1]);
                    return Double.parseDouble(result[0]);
                }
            };
        }
        public void close() { if (node != null) node.destroy(); }
    }
    static String run(OCard card, String expression) throws Exception {
        MemoryData m = new MemoryData(); m.treeset = new TreeSet<>(); m.nameList = new ArrayList<>(); m.valueList = new ValueList();
        TTalk.stop = false; TTalk.lastResult = null;
        Result r = (Result)execute.invoke(TTalk.talk, card, card, "test", "return " + expression, m, new String[0], 1);
        return r.ret + ":" + r.numeric + ":" + r.theResult;
    }
    static void same(NodeBackend backend, OCard card, String source, String expression, boolean mustCompile) throws Exception {
        card.setScript(source);
        TalkWasm.backend = null;
        String expected = run(card, expression);
        TalkWasm.backend = backend;
        int before = TalkWasm.executed;
        String actual = run(card, expression);
        check(expected.equals(actual), "different results for " + expression + "\n" + source + "\ninterpreter=" + expected + " Wasm=" + actual);
        if (mustCompile) check(TalkWasm.executed > before, "did not run Wasm: " + source);
    }
    static String rawRun(OCard card, String x, String y) throws Exception {
        TTalk.stop = false;
        Result r = TTalk.talk.ReceiveMessage("calc", new String[]{x,y}, card, card, null, new Result(), true, false, false, 0);
        return r.ret + ":" + r.numeric + ":" + r.theResult;
    }
    static void sameRaw(NodeBackend backend, OCard card, String body, String x, String y) throws Exception {
        card.setScript(function(body)); TalkWasm.backend = null;
        String expected = rawRun(card,x,y); TalkWasm.backend = backend;
        String actual = rawRun(card,x,y);
        check(expected.equals(actual), "raw result differs\n"+body+"\n"+expected+" vs "+actual);
    }
    static String function(String body) { return "function calc x,y\n" + body + "\nend calc"; }
    public static void main(String[] args) throws Exception {
        System.setProperty("hz.talk.wasm.statementthreshold", "1");
        Platform.set(new PortablePlatform()); Host.set(new HeadlessHost()); UiHost.set(new UiHost()); MenuNodes.set(new PlainMenus());
        HZ.setIntl(new International("en"));
        OStack stack = new OStack(null); HZ.setStack(stack);
        OCard card = new OCard(stack); stack.curCard = card;
        OBackground bg = new OBackground(stack); card.bg = bg; card.parent = bg; bg.parent = stack;
        stack.rsrc = new Rsrc(stack);
        stack.setScript(""); bg.setScript("");
        TalkPump.start();
        TTalk.errorDialogForTest = () -> 0; TTalk.lockErrorDialogs = true;
        execute = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
        execute.setAccessible(true);
        NodeBackend node;
        try { node = new NodeBackend(); }
        catch (IOException e) { TestSkip.whole("Node is required for the Wasm engine checks"); return; }
        try (NodeBackend backend = node) {
            same(backend, card, function("return x + y * 3"), "calc(4,5)", true);
            same(backend, card, function("return x"), "calc(4,5)", true);
            same(backend, card, function("return 7"), "calc(4,5)", true);
            same(backend, card, function("put x/2 into z\nreturn z+1"), "calc(4,5)", true);
            same(backend, card, function("put 0 into total\nrepeat with i=1 to x\nadd i to total\nend repeat\nreturn total"), "calc(100,5)", true);
            same(backend, card, function("put 0 into total\nrepeat with i=x down to 1\nadd i to total\nput 99 into i\nend repeat\nreturn total"), "calc(100,5)", true);
            same(backend, card, function("put 0 into total\nrepeat x times\nrepeat y times\nadd 2 to total\nend repeat\nend repeat\nreturn total"), "calc(20,5)", true);
            same(backend, card, function("if x < y then\nput x*2 into z\nelse\nput y+1 into z\nend if\nreturn z"), "calc(2,5)", true);
            same(backend, card, function("if x < y then\nreturn x*2\nend if\nreturn y"), "calc(8,5)", true);
            same(backend, card, function("repeat with x=1 to y\nput 100 into x\nend repeat\nreturn x"), "calc(9,0)", true);
            same(backend, card, function("repeat with x=1 to y\nput 100 into x\nend repeat\nreturn x"), "calc(9,2)", true);
            same(backend, card, function("return x/2"), "calc(-14,5) mod 2", true);
            same(backend, card, function("return -(x/2)"), "calc(14,5) mod 2", true);
            same(backend, card, function("put x/2 into z\nreturn z+1"), "calc(-16,5) mod 2", true);
            same(backend, card, function("put x/2 into z\nreturn z+1"), "calc(-16,5) & \"text\"", true);
            for (String body : new String[]{"return x+y", "return x/2", "return -x", "return 0", "return x-x", "return x/2-x/2",
                    "put x+y into z\nreturn z", "put x/2 into z\nreturn z", "put x/2 into z\nput z into w\nreturn w", "put x/2 into z\nreturn (z)", "add y to x\nreturn x", "subtract y from x\nreturn x",
                    "multiply x by y\nreturn x", "divide x by 2\nreturn x",
                    "put 0 into z\nrepeat with i=1 to x\nadd i to z\nend repeat\nreturn z"}) sameRaw(backend,card,body,"8","3");
            for (String name : new String[]{"the", "of", "in", "to", "with", "by", "and", "or", "not", "name", "length", "a", "an", "word", "char", "number", "abs"})
                sameRaw(backend,card,"put x+y into "+name+"\nreturn "+name,"8","3");
            Random random = new Random(20261113L);
            for (int n=0;n<400;n++) {
                int x = random.nextInt(100)-50, y = random.nextInt(100)-50;
                String body = "put x + y * " + (1+random.nextInt(20)) + " into z\n" +
                    "if z >= 0 then\nmultiply z by 2\nelse\nsubtract x from z\nend if\nreturn z";
                same(backend, card, function(body), "calc("+x+","+y+")", true);
            }
            // Rejection is at function granularity: even an unreachable unsupported branch stays interpreted.
            for (String body : new String[]{"global gWasm\nput 7 into gWasm\nreturn gWasm", "return x & y", "return abs(x)",
                    "put x into z\nif x > y then\nput 1 into z\nanswer z\nend if\nreturn z", "return unset",
                    "repeat while x > 0\nsubtract 1 from x\nend repeat\nreturn x"}) {
                int before = TalkWasm.executed;
                same(backend, card, function(body), "calc(1,2)", false);
                check(TalkWasm.executed == before, "unsupported function ran compiled");
            }
            // Runtime guard failures restart with the interpreter, with no visible changes to replay.
            for (String[] test : new String[][]{{"return x/2", "calc(3,2)"}, {"return x*x", "calc(100000,2)"},
                    {"return x", "calc(\"007\",2)"}, {"return x", "calc(\"text\",2)"}, {"return -x", "calc(0,2)"},
                    {"return x/0", "calc(1,2)"}, {"put 0 into z\nrepeat x times\nadd 1 to z\nend repeat\nreturn z", "calc(100001,2)"}}) {
                int before = TalkWasm.executed;
                same(backend, card, function(test[0]), test[1], false);
                check(TalkWasm.executed == before, "expected runtime fallback");
            }
            // Cache reuse, script replacement, command interception, disabled mode and custom numberFormat.
            card.setScript(function("return x+1")); TalkWasm.backend = backend;
            run(card, "calc(2,3)"); int count = TalkWasm.compiled;
            run(card, "calc(3,4)"); check(count == TalkWasm.compiled, "cached module recompiled");
            card.setScript(function("return x+2")); check(run(card,"calc(2,3)").endsWith(":4"), "edited script used old code");
            bg.setScript("on add amount\nglobal gWasm\nput amount into gWasm\nend add");
            int before = TalkWasm.executed;
            same(backend, card, function("put 0 into z\nadd 3 to z\nreturn z"), "calc(1,2)", false);
            check(TalkWasm.executed == before, "overridden command ran compiled"); bg.setScript("");
            System.setProperty("hz.talk.wasm", "false"); before = TalkWasm.executed;
            run(card,"calc(1,2)"); check(TalkWasm.executed == before,"disabled compiler ran"); System.clearProperty("hz.talk.wasm");
            TTalk.numFormat = TTalk.newNumberFormat("0.00"); TTalk.numberFormatPattern="0.00";
            before = TalkWasm.executed; same(backend,card,function("return x+1"),"calc(2,3)",false);
            check(TalkWasm.executed == before,"custom numberFormat ran compiled");
            System.out.println("TalkWasmTest: " + checks + " checks, " + TalkWasm.compiled + " modules, " + TalkWasm.executed + " compiled calls, " + TalkWasm.fallbacks + " runtime fallbacks");
        } finally { TalkWasm.backend = null; }
    }
}
