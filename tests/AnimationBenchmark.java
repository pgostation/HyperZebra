import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import javax.swing.SwingUtilities;

/**
 * Card animation (timeline clip) frame cost in the desktop card window: opens a stack, goes to each card given, lets its
 * clips play and reports the frames painted per second and the event-thread time per frame (the animation timer's tick
 * plus the paint). A slow machine keeps up while that time stays well under a frame.
 * Run after build.sh with
 * java -Dhz.sandbox=allow -Dhz.launcher=false -Dhz.gamepad=false -cp build/classes:build/test-classes AnimationBenchmark
 *     "samples/Animation Stress Lab.hzb" [seconds] [card id...]
 * (default: 4 seconds on cards 200, 201 and 202). -Dbench.wall=true adds a wall-clock profile of the event thread.
 */
public class AnimationBenchmark {
    private static volatile int paints;
    private static volatile long paintNanos;

    private static final class CountingRepaintManager extends CardRepaintManager {
        @Override public void paintDirtyRegions() {
            paints++;
            long start = System.nanoTime();
            super.paintDirtyRegions();
            paintNanos += System.nanoTime() - start;
        }
    }

    public static void main(String[] args) throws Exception {
        Path source = Paths.get(args.length > 0 ? args[0] : "samples/Animation Stress Lab.hzb");
        int seconds = args.length > 1 ? Integer.parseInt(args[1]) : 4;
        String[] cards = args.length > 2 ? java.util.Arrays.copyOfRange(args, 2, args.length) : new String[]{"200", "201", "202"};
        Path temporary = Files.createTempDirectory("hz-animation-benchmark");
        Path stackPath = temporary.resolve(source.getFileName().toString());
        Files.copy(source, stackPath, StandardCopyOption.REPLACE_EXISTING);
        SwingUtilities.invokeAndWait(() -> javax.swing.RepaintManager.setCurrentManager(new CountingRepaintManager()));
        new Thread(() -> {
            try { PCARD.main(new String[]{stackPath.toString()}); }
            catch (Exception e) { e.printStackTrace(); }
        }, "animation-benchmark-startup").start();
        long deadline = System.currentTimeMillis() + 60_000;
        while (PCARD.pc == null || PCARD.pc.stack == null || PCARD.pc.stack.curCard == null || !TTalk.idle) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("stack startup timed out");
            Thread.sleep(50);
        }
        Thread.sleep(500);
        try {
            for (String id : cards) {
                String result = NavigationTest.run("go card id " + id + "\nsend \"resetLoad\" to this card\nsend \"playLoad\" to this card");
                if (result != null && result.startsWith("ERROR")) throw new AssertionError(result);
                Thread.sleep(1500); // warm-up
                paints = 0; paintNanos = 0;
                long start = System.nanoTime();
                WallProfile profile = WallProfile.start();
                Thread.sleep(seconds * 1000L);
                long wall = System.nanoTime() - start;
                long paintTime = paintNanos;
                int frames = paints;
                profile.stop();
                double busy = profile.busy() * wall;
                OCard card = PCARD.pc.stack.curCard;
                int parts = card.stacking().size() + (card.bg == null ? 0 : card.bg.stacking().size());
                System.out.printf("card %s (%d parts, %d clips): %5.1f frames/s, event thread %6.2f ms/frame (paint %6.2f ms), busy %4.0f%%%n",
                    id, parts, card.timelines.size(), frames / (wall / 1e9), frames == 0 ? 0 : busy / 1e6 / frames,
                    frames == 0 ? 0 : paintTime / 1e6 / frames, 100.0 * busy / wall);
                System.out.printf("  of the event thread: animation timer %.0f%%, paint %.0f%%, timeline values %.0f%%%n", 100 * profile.share("AnimationDesktop.pulse"),
                    100 * profile.share("paintDirtyRegions"), 100 * profile.share("TimelinePlayer.values"));
                if (Boolean.getBoolean("bench.wall")) profile.print();
            }
        } finally {
            for (Window window : Window.getWindows()) window.dispose();
        }
        System.exit(0);
    }

    /** Wall-clock samples of the event thread (JFR misses its short waits). */
    private static final class WallProfile {
        final java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        volatile boolean running = true;
        Thread sampler;
        int total;
        static WallProfile start() throws Exception {
            WallProfile p = new WallProfile();
            Thread[] edt = new Thread[1];
            SwingUtilities.invokeAndWait(() -> edt[0] = Thread.currentThread());
            int depth = Integer.getInteger("bench.depth", 6);
            p.sampler = new Thread(() -> {
                while (p.running) {
                    StackTraceElement[] st = edt[0].getStackTrace();
                    boolean waiting = st.length > 0 && st[0].getMethodName().equals("park") && java.util.Arrays.stream(st).limit(8).anyMatch(e -> e.getClassName().equals("java.awt.EventQueue") && e.getMethodName().equals("getNextEvent"));
                    if (waiting) p.idle++;
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    for (StackTraceElement e : st) {
                        String cls = e.getClassName();
                        String name = cls.substring(cls.lastIndexOf('.') + 1) + "." + e.getMethodName();
                        if (!waiting && seen.add(name)) for (String m : new String[]{"AnimationDesktop.pulse", "paintDirtyRegions", "TimelinePlayer.values"})
                            if (name.endsWith(m) && seen.add("#" + m)) p.inclusive.merge(m, 1, Integer::sum);
                    }
                    StringBuilder key = new StringBuilder();
                    int n = 0;
                    for (StackTraceElement e : st) {
                        String cls = e.getClassName();
                        if (n > 0 && (cls.startsWith("java.") || cls.startsWith("javax.") || cls.startsWith("jdk.") || cls.startsWith("sun."))) continue;
                        key.append(n == 0 ? "" : " < ").append(cls.substring(cls.lastIndexOf('.') + 1)).append('.').append(e.getMethodName()).append(':').append(e.getLineNumber());
                        if (++n >= depth) break;
                    }
                    p.counts.merge(key.toString(), 1, Integer::sum);
                    p.total++;
                    try { Thread.sleep(0, 500_000); } catch (InterruptedException e) { return; }
                }
            });
            p.sampler.setDaemon(true);
            p.sampler.start();
            return p;
        }
        final java.util.Map<String, Integer> inclusive = new java.util.HashMap<>();
        int idle;
        void stop() throws Exception { running = false; sampler.join(); }
        /** The share of the samples in which the event thread was working (not waiting for an event). */
        double busy() { return 1 - (double) idle / total; }
        /** The share of the busy samples with this method on the stack. */
        double share(String method) { return total == idle ? 0 : (double) inclusive.getOrDefault(method, 0) / (total - idle); }
        void print() {
            counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(30)
                .forEach(e -> System.out.printf("  %5.1f%% %s%n", 100.0 * e.getValue() / total, e.getKey()));
        }
    }
}
