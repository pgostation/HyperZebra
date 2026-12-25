import java.awt.Window;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.TreeSet;

/** Script speed features: collection caching, the finer wait clock and the milliseconds. */
public class ScriptSpeedTest {
    static int checks;
    static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }
    static String script(String source) throws Exception {
        MemoryData memory = new MemoryData(); memory.treeset = new TreeSet<>(); memory.nameList = new ArrayList<>(); memory.valueList = new ArrayList<>();
        Method method = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
        method.setAccessible(true); TTalk.stop = false;
        OCard card = PCARD.pc.stack.curCard;
        return ((Result)method.invoke(TTalk.talk, card, card, "test", source, memory, new String[0], 1)).theResult;
    }
    static void expect(String source, String value) throws Exception {
        String actual = script(source);
        check(value.equals(actual), source + ": expected [" + value + "], got [" + actual + "]");
    }
    public static void main(String[] args) throws Exception {
        try {
            PCARD.pc = new PCARD(); HZ.setIntl(new International("English"));
            OStack stack = new OStack(PCARD.pc); HZ.setStack(stack);
            OCard card = AuthoringUndoTest.setup(stack); stack.cdCacheList.add(card); stack.cardIdList.add(card.id);
            Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true); TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
            // arrays: element reads and writes stay correct through the decode cache, and copies stay independent
            expect("put [] into a\nrepeat with i=1 to 50\nput i*2 after a\nend repeat\nput a into b\nput 7 into a[3]\nput 99 into b[50]\nreturn a[3] & \",\" & b[3] & \",\" & a[50] & \",\" & b[50]", "7,6,100,99");
            expect("put {x: 1} into d\nput d into e\nset the y of e to 5\nreturn d[\"y\"] & \"|\" & e[\"y\"]", "|5");
            expect("put [1,2,3] into a\nput 0 into a[2]\nreturn a[1] & a[2] & a[3]", "103");
            // the milliseconds: finer than the ticks, same clock; waits are exact enough for 60 frames per second
            expect("put the milliseconds into t0\nput the milliseconds into t1\nreturn t1 >= t0", "true");
            // MC Tester's Try it! measures each loop with the long ticks (fractional ticks, on the same clock).
            expect("put the ticks into t0\nput the long ticks into t\nput the ticks into t1\nreturn t >= t0 and t < t1 + 1", "true");
            expect("put the long ticks into t0\nwait 2 ticks\nput the long ticks - t0 into elapsed\nreturn elapsed >= 1 and elapsed < 30", "true");
            expect("return the long ticks is a number", "true");
            Platform platform = Platform.get();
            try {
                Platform.set(new PortablePlatform() { @Override long nanoTime() { return 10 * TUtil.TICK_NANOS + 1_000_000L; } });
                expect("return the ticks", "10");
                expect("return the long ticks > 10 and the long ticks < 11", "true");
            } finally { Platform.set(platform); }
            long start = System.nanoTime();
            script("repeat 30\nput the milliseconds into f\nwait 16.667 milliseconds\nend repeat");
            double ms = (System.nanoTime() - start) / 1e6;
            // The upper bound is loose: an idle JVM without a window can oversleep by several ms on some hosts.
            check(ms >= 499 && ms < 1500, "30 waits of 16.667 ms take " + ms + " ms");
            start = System.nanoTime();
            script("put the milliseconds + 5 into t\nwait until the milliseconds > t");
            check((System.nanoTime() - start) / 1e6 < 50, "wait until returns promptly");
            System.out.println("Script speed tests passed (" + checks + " checks).");
        } finally {
            for (Window w : Window.getWindows()) w.dispose();
        }
        System.exit(0);
    }
}
