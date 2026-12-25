import java.awt.Color;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;

/** End-to-end display benchmark: HyperTalk that moves and changes parts on a visible card, timed until the
 * resulting painting has finished. Builds its own stack at start-up (see {@link #buildSpeedStack}): an ICON card with
 * ten icon buttons and a FIELD card with four fields, laid out like a HyperCard speed meter stack; shapes are added
 * to the ICON card.
 * Run after build.sh with
 * java -Dhz.sandbox=allow -Dhz.launcher=false -cp build/classes:build/test-classes HyperCardDisplayBenchmark [case | profile case]
 */
public class HyperCardDisplayBenchmark {
    private static int paints;
    private static long paintNanos;

    /** Counts the frames Swing actually paints, to tell coalesced updates from painted ones. */
    private static final class CountingRepaintManager extends CardRepaintManager {
        @Override public void paintDirtyRegions() {
            paints++;
            long start = System.nanoTime();
            super.paintDirtyRegions();
            paintNanos += System.nanoTime() - start;
        }
    }

    /** Waits until the EDT has run everything queued, including the last merged frame. */
    private static void drain() throws Exception {
        for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> {});
        while (RepaintManager.currentManager(null) instanceof CardRepaintManager m && m.hasPendingFrame()) Thread.sleep(1);
        for (int i = 0; i < 3; i++) SwingUtilities.invokeAndWait(() -> {});
    }

    private static void go(String card) throws Exception {
        String result = NavigationTest.run("lock messages\ngo card \"" + card + "\"\nunlock messages");
        if (result != null && result.startsWith("ERROR")) throw new AssertionError(result);
        drain();
    }

    /** name -> {card, script, operations per run} */
    static Map<String, String[]> cases() {
        Map<String, String[]> cases = new LinkedHashMap<>();
        cases.put("card navigation", new String[]{"ICON",
                "repeat 50\ngo cd 2\ngo cd 3\nend repeat", "100"});
        cases.put("icon change", new String[]{"ICON",
                "repeat with c = 0 to 19\nget 2000 + c mod 10\nrepeat with b = 1 to 10\n"
                + "set icon of cd btn b to it\nend repeat\nend repeat", "200"});
        cases.put("button move", new String[]{"ICON",
                "put the loc of cd btn 1 into p\nrepeat with x = 1 to 200\n"
                + "set the loc of cd btn 1 to item 1 of p + x mod 40, item 2 of p\nend repeat\n"
                + "set the loc of cd btn 1 to p", "200"});
        cases.put("button resize", new String[]{"ICON",
                "put the rect of cd btn 1 into r\nrepeat with x = 1 to 200\n"
                + "set the rect of cd btn 1 to item 1 of r, item 2 of r, item 3 of r + x mod 20, item 4 of r\n"
                + "end repeat\nset the rect of cd btn 1 to r", "200"});
        cases.put("button hide/show", new String[]{"ICON",
                "repeat 100\nhide cd btn 2\nshow cd btn 2\nend repeat", "200"});
        cases.put("field text", new String[]{"FIELD",
                "repeat with i = 1 to 50\nrepeat with f = 1 to 4\n"
                + "put \"ABCDEFG\" & i * f into cd fld f\nend repeat\nend repeat", "200"});
        cases.put("field long text", new String[]{"FIELD",
                "put empty into t\nrepeat 40\nput \"The quick brown fox jumps over the lazy dog. \" after t\nend repeat\n"
                + "repeat with i = 1 to 100\nput i && t into cd fld 1\nend repeat", "100"});
        cases.put("field move", new String[]{"FIELD",
                "put the loc of cd fld 1 into p\nrepeat with x = 1 to 200\n"
                + "set the loc of cd fld 1 to item 1 of p + x mod 40, item 2 of p\nend repeat\n"
                + "set the loc of cd fld 1 to p", "200"});
        cases.put("field resize", new String[]{"FIELD",
                "put the rect of cd fld 1 into r\nrepeat with x = 1 to 200\n"
                + "set the rect of cd fld 1 to item 1 of r, item 2 of r, item 3 of r + x mod 20, item 4 of r\n"
                + "end repeat\nset the rect of cd fld 1 to r", "200"});
        cases.put("button move locked", new String[]{"ICON",
                "lock screen\nput the loc of cd btn 1 into p\nrepeat with x = 1 to 200\n"
                + "set the loc of cd btn 1 to item 1 of p + x mod 40, item 2 of p\nend repeat\n"
                + "set the loc of cd btn 1 to p\nunlock screen", "200"});
        cases.put("field move locked", new String[]{"FIELD",
                "lock screen\nput the loc of cd fld 1 into p\nrepeat with x = 1 to 200\n"
                + "set the loc of cd fld 1 to item 1 of p + x mod 40, item 2 of p\nend repeat\n"
                + "set the loc of cd fld 1 to p\nunlock screen", "200"});
        cases.put("field text locked", new String[]{"FIELD",
                "lock screen\nrepeat with i = 1 to 50\nrepeat with f = 1 to 4\n"
                + "put \"ABCDEFG\" & i * f into cd fld f\nend repeat\nend repeat\nunlock screen", "200"});
        cases.put("navigation locked", new String[]{"ICON",
                "lock screen\nrepeat 50\ngo cd 2\ngo cd 3\nend repeat\nunlock screen", "100"});
        cases.put("script only", new String[]{"ICON",
                "repeat with x = 1 to 200\nget item 1 of the loc of cd btn 1 + x mod 40\nend repeat", "200"});
        cases.put("shape move", new String[]{"ICON",
                "repeat with x = 1 to 200\nset the loc of card shape \"Box\" to 100 + x mod 60, 200\nend repeat", "200"});
        cases.put("shape resize", new String[]{"ICON",
                "repeat with x = 1 to 200\nset the width of card shape \"Box\" to 60 + x mod 40\nend repeat", "200"});
        cases.put("shape rotate", new String[]{"ICON",
                "repeat with x = 1 to 200\nset the rotation of card shape \"Box\" to x mod 90\nend repeat\n"
                + "set the rotation of card shape \"Box\" to 0", "200"});
        cases.put("path shape move", new String[]{"ICON",
                "repeat with x = 1 to 200\nset the loc of card shape \"Path\" to 300 + x mod 60, 220\nend repeat", "200"});
        cases.put("lock/unlock frame", new String[]{"ICON",
                "put the loc of cd btn 1 into p\nrepeat with x = 1 to 100\nlock screen\nset the loc of cd btn 1 to item 1 of p + x mod 40, item 2 of p\n"
                + "set the loc of cd btn 2 to item 1 of p + 90 + x mod 40, item 2 of p\nunlock screen\nend repeat\n"
                + "set the loc of cd btn 1 to p\nset the loc of cd btn 2 to item 1 of p + 90, item 2 of p", "100"});
        cases.put("move anim", new String[]{"ICON",
                "put the loc of cd btn 1 into p\nrepeat with x = 1 to 60\nset the loc of cd btn 1 to item 1 of p + x mod 40, item 2 of p\nwait 1 tick\nend repeat\n"
                + "set the loc of cd btn 1 to p", "60"});
        cases.put("full anim", new String[]{"ICON",
                "repeat with x = 1 to 30\nhide card picture\nwait 1 tick\nshow card picture\nwait 1 tick\nend repeat", "60"});
        cases.put("flip anim", new String[]{"ICON",
                "repeat with x = 1 to 30\ngo cd 2\nwait 1 tick\ngo cd 3\nwait 1 tick\nend repeat", "60"});
        cases.put("paint line", new String[]{"FIELD",
                "choose line tool\nrepeat with i = 1 to 50\ndrag from 20,20 + i * 4 to 480,300 - i * 4\nend repeat\nchoose browse tool", "50"});
        cases.put("paint oval", new String[]{"FIELD",
                "choose oval tool\nrepeat with i = 1 to 50\ndrag from 20 + i,20 to 300,200 + i\nend repeat\nchoose browse tool", "50"});
        cases.put("paint filled rect", new String[]{"FIELD",
                "choose rectangle tool\nset the filled to true\nset the pattern to 12\nrepeat with i = 1 to 50\ndrag from 20 + i,20 to 200 + i,120\nend repeat\n"
                + "set the filled to false\nchoose browse tool", "50"});
        cases.put("paint brush", new String[]{"FIELD",
                "choose brush tool\nrepeat with i = 1 to 50\ndrag from 20,20 + i * 4 to 480,300 - i * 4\nend repeat\nchoose browse tool", "50"});
        cases.put("paint pencil", new String[]{"FIELD",
                "choose pencil tool\nrepeat with i = 1 to 50\ndrag from 20,20 + i * 4 to 100,20 + i * 4\nend repeat\nchoose browse tool", "50"});
        cases.put("paint locked", new String[]{"FIELD",
                "lock screen\nchoose line tool\nrepeat with i = 1 to 50\ndrag from 20,20 + i * 4 to 480,300 - i * 4\nend repeat\nchoose browse tool\nunlock screen", "50"});
        cases.put("paint frames", new String[]{"FIELD",
                "choose line tool\nrepeat with f = 1 to 10\nlock screen\nrepeat with i = 1 to 20\ndrag from 20 + f,20 + i * 4 to 480 - f,300 - i * 4\nend repeat\nunlock screen\nend repeat\nchoose browse tool", "200"});
        cases.put("paint bucket", new String[]{"FIELD",
                "choose bucket tool\nrepeat with i = 1 to 20\nset the pattern to 10 + i mod 4\nclick at 400,330\nend repeat\nchoose browse tool", "20"});
        cases.put("choose tool cycle", new String[]{"FIELD",
                "repeat 20\nchoose line tool\nchoose browse tool\nend repeat", "20"});
        cases.put("choose paint cycle", new String[]{"FIELD",
                "repeat with i = 1 to 20\nchoose line tool\ndrag from 20,20 + i to 300,200\nchoose browse tool\nend repeat", "20"});
        return cases;
    }

    private static void addShapes(OCard card) {
        OShape box = OShape.create(card, 90001, "rectangle");
        box.name = "Box";
        box.left = 70; box.top = 170; box.width = 80; box.height = 55;
        box.fillColor = Color.RED;
        card.shapeList.add(box);
        PCARD.runOnEDT(box::build);
        OShape path = OShape.create(card, 90002, "bezier");
        path.name = "Path";
        StringBuilder data = new StringBuilder("M 0,50");
        for (int i = 1; i <= 80; i++) data.append(" L ").append(i * 2).append(',').append(50 + (i % 5) * 4);
        path.pathData = data.toString();
        path.left = 250; path.top = 170; path.width = 160; path.height = 100;
        card.shapeList.add(path);
        PCARD.runOnEDT(path::build);
    }

    /** -Dbench.pictures=true: a full picture on the background and a transparent one on every card, as an imported stack has. */
    private static void addPictures() throws Exception {
        java.io.File dir = PCARD.pc.stack.file.getParentFile();
        java.util.Random random = new java.util.Random(1);
        int w = PCARD.pc.stack.width, h = PCARD.pc.stack.height;
        java.awt.image.BufferedImage bg = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.image.BufferedImage card = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            bg.setRGB(x, y, random.nextInt(3) == 0 ? 0xFF000000 : 0xFFFFFFFF);
            card.setRGB(x, y, x % 7 == 0 || y % 5 == 0 ? 0xFF000000 : 0x00FFFFFF);
        }
        javax.imageio.ImageIO.write(bg, "png", new java.io.File(dir, "BMAP_9001.png"));
        javax.imageio.ImageIO.write(card, "png", new java.io.File(dir, "BMAP_9002.png"));
        PCARD.pc.stack.curCard.bg.bitmapName = "BMAP_9001.png";
        for (int id : PCARD.pc.stack.cardIdList) {
            OCard c = PCARD.pc.stack.GetCardbyId(id);
            if (c != null) c.bitmapName = "BMAP_9002.png";
        }
        go("FIELD");
        go("ICON");
    }

    /** Best of runs: the script's time per operation, and until its last frame has been painted. */
    private static double measure(String name, String[] c, int runs) throws Exception {
        go(c[0]);
        int operations = Integer.parseInt(c[2]);
        String warm = NavigationTest.run(c[1]);
        if (warm != null && warm.startsWith("ERROR")) throw new AssertionError(name + ": " + warm);
        drain();
        long best = Long.MAX_VALUE, bestPainted = Long.MAX_VALUE;
        int bestPaints = 0;
        long bestPaintNanos = 0;
        for (int i = 0; i < runs; i++) {
            go(c[0]);
            paints = 0;
            paintNanos = 0;
            long start = System.nanoTime();
            NavigationTest.run(c[1]);
            long script = System.nanoTime() - start;
            drain();
            long painted = System.nanoTime() - start;
            if (script < best) { best = script; bestPaints = paints; bestPaintNanos = paintNanos; }
            bestPainted = Math.min(bestPainted, painted);
        }
        double perOperation = best / (double) operations / 1000.0;
        System.out.printf("%-18s %7.1f µs/op (%6.1f ms until painted)  frames %3d/%d, %4.0f µs/frame%n", name, perOperation,
                bestPainted / 1e6, bestPaints, operations, bestPaints == 0 ? 0.0 : bestPaintNanos / 1000.0 / bestPaints);
        return perOperation;
    }

    /** Wall-clock sampling of the script thread and the EDT (JFR does not see their sub-millisecond waits). */
    private static void wallProfile(String[] c, int depth) throws Exception {
        Thread script = Thread.currentThread();
        Thread[] edt = new Thread[1];
        SwingUtilities.invokeAndWait(() -> edt[0] = Thread.currentThread());
        java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        int[] total = new int[1];
        volatile_running = true;
        Thread sampler = new Thread(() -> {
            while (volatile_running) {
                for (Thread t : new Thread[]{script, edt[0]}) {
                    StackTraceElement[] st = t.getStackTrace();
                    StringBuilder key = new StringBuilder(t == script ? "S " : "E ").append(t.getState()).append(' ');
                    int n = 0;
                    for (StackTraceElement e : st) {
                        String cls = e.getClassName();
                        if (n > 0 && (cls.startsWith("java.") || cls.startsWith("javax.") || cls.startsWith("jdk.") || cls.startsWith("sun."))) continue;
                        key.append(n == 0 ? "" : " < ").append(cls.substring(cls.lastIndexOf('.') + 1)).append('.').append(e.getMethodName())
                           .append(':').append(e.getLineNumber());
                        if (++n >= depth) break;
                    }
                    synchronized (counts) { counts.merge(key.toString(), 1, Integer::sum); if (t == script) total[0]++; }
                }
                try { Thread.sleep(0, 300_000); } catch (InterruptedException e) { return; }
            }
        });
        sampler.setDaemon(true);
        sampler.start();
        long until = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < until) {
            if (c[0] != null) go(c[0]);
            NavigationTest.run(c[1]);
            drain();
        }
        volatile_running = false;
        sampler.join();
        counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(45)
            .forEach(e -> System.out.printf("%5.1f%% %s%n", 100.0 * e.getValue() / total[0], e.getKey()));
    }
    private static volatile boolean volatile_running;

    /** The benchmark's stack, made through HyperTalk from the start-up stack: cards Start, ICON (ten transparent buttons
     * showing icons 2000-2009, which are written into the stack) and FIELD (four fields). */
    private static void buildSpeedStack(Path stack) throws Exception {
        TTalk.errorDialogForTest = () -> 0;
        TTalk.lockErrorDialogs = true;
        String created = NavigationTest.run("create stack \"" + stack + "\"\nreturn the result");
        if (!"".equals(created == null ? "" : created) || !"Speed.hzb".equals(PCARD.pc.stack.file.getParentFile().getName()))
            throw new AssertionError("could not create the benchmark stack: " + created);
        stack = PCARD.pc.stack.file.getParentFile().toPath(); // the working folder of the packed stack file
        for (int i = 0; i < 10; i++) {
            java.awt.image.BufferedImage icon = new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = icon.createGraphics();
            g.setColor(Color.BLACK);
            g.drawRect(1, 1, 29, 29);
            g.fillOval(4 + i, 4 + i, 24 - 2 * i, 24 - 2 * i);
            g.dispose();
            javax.imageio.ImageIO.write(icon, "png", stack.resolve("ICON_" + (2000 + i) + ".png").toFile());
            PCARD.pc.stack.rsrc.addResource(2000 + i, "ICON", "Speed " + i, "ICON_" + (2000 + i) + ".png");
        }
        // one script per card: a new card becomes "this card" for the next script, not the rest of the same one
        String[] steps = {
            "set the name of this card to \"Start\"\ndoMenu \"New Card\"",
            "set the name of this card to \"ICON\"\nrepeat with b = 1 to 10\ncreate button\nput (b - 1) mod 5 into c\nput (b - 1) div 5 into r\n"
                + "set the rect of last cd btn to 40 + c * 90, 40 + r * 70, 104 + c * 90, 96 + r * 70\n"
                + "set the style of last cd btn to transparent\nset the showName of last cd btn to false\n"
                + "set the icon of last cd btn to 1999 + b\nend repeat\ndoMenu \"New Card\"",
            "set the name of this card to \"FIELD\"\nrepeat with f = 1 to 4\ncreate field\n"
                + "set the rect of last cd fld to 30 + ((f - 1) mod 2) * 230, 30 + ((f - 1) div 2) * 150, 250 + ((f - 1) mod 2) * 230, 160 + ((f - 1) div 2) * 150\n"
                + "set the style of last cd fld to rectangle\nput \"Field\" && f into cd fld f\nend repeat\nchoose browse tool"};
        for (String step : steps) {
            String result = NavigationTest.run(step);
            if (result != null && result.startsWith("ERROR")) throw new AssertionError("building the benchmark stack: " + result);
            NavigationTest.waitIdle();
        }
        String counts = NavigationTest.run("put the number of cd flds into f\ngo cd \"ICON\"\n"
            + "return the number of cards & \",\" & the short name of this card & \",\" & the number of cd btns & \",\" & f");
        if (!"3,ICON,10,4".equals(counts)) throw new AssertionError("the benchmark stack was not built: " + counts);
        drain();
    }

    public static void main(String[] args) throws Exception {
        // navstack <stack.hzb>: "go next" through another stack (lock messages, so its card scripts do not run)
        boolean navstack = args.length > 1 && args[0].equals("navstack");
        Path source = navstack ? Paths.get(args[1]) : TestData.file("HyperTalk Probe.hzb").toPath();
        if (!Files.isDirectory(source)) {
            System.out.println("HyperCardDisplayBenchmark skipped: " + source + " is not available");
            return;
        }
        Path temporary = Files.createTempDirectory("hz-display-benchmark");
        Path stackPath = temporary.resolve("Stack.hzb");
        try (var files = Files.walk(source)) {
            files.forEach(path -> {
                try {
                    Path output = stackPath.resolve(source.relativize(path).toString());
                    if (Files.isDirectory(path)) Files.createDirectories(output);
                    else Files.copy(path, output, StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception e) { throw new RuntimeException(e); }
            });
        }
        SwingUtilities.invokeAndWait(() -> RepaintManager.setCurrentManager(new CountingRepaintManager()));
        new Thread(() -> {
            try { PCARD.main(new String[]{stackPath.toString()}); }
            catch (Exception e) { e.printStackTrace(); }
        }, "display-benchmark-startup").start();
        long deadline = System.currentTimeMillis() + 60_000;
        while (PCARD.pc == null || PCARD.pc.stack == null || PCARD.pc.stack.curCard == null || !TTalk.idle) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("stack startup timed out");
            Thread.sleep(50);
        }
        drain();
        try {
            if (!navstack) buildSpeedStack(temporary.resolve("Speed.hzb"));
            if (navstack) {
                int cards = PCARD.pc.stack.cardIdList.size();
                int steps = Math.min(60, cards);
                String script = "lock messages\nrepeat " + steps + "\ngo next\nend repeat\nunlock messages";
                if (args.length > 2 && args[2].equals("wall")) {
                    wallProfile(new String[]{null, script}, args.length > 3 ? Integer.parseInt(args[3]) : 8);
                    for (Window window : Window.getWindows()) window.dispose();
                    System.exit(0);
                }
                NavigationTest.run(script);
                drain();
                long best = Long.MAX_VALUE;
                for (int i = 0; i < 5; i++) {
                    long start = System.nanoTime();
                    NavigationTest.run(script);
                    drain();
                    best = Math.min(best, System.nanoTime() - start);
                }
                System.out.printf("go next through %s (%d cards): %.0f µs per card%n", source.getFileName(), cards, best / 1000.0 / steps);
                for (Window window : Window.getWindows()) window.dispose();
                System.exit(0);
            }
            go("ICON");
            addShapes(PCARD.pc.stack.curCard);
            if (Boolean.getBoolean("bench.pictures")) addPictures();
            if (Boolean.getBoolean("bench.addcolor")) {
                java.awt.image.BufferedImage colour = new java.awt.image.BufferedImage(PCARD.pc.stack.width, PCARD.pc.stack.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < colour.getHeight(); y++) for (int x = 0; x < colour.getWidth(); x++) colour.setRGB(x, y, 0xFF000000 | (x * 0x10101 & 0xFF00FF) | (y << 8));
                PCARD.pc.stack.addColor = colour;
            }
            Map<String, String[]> cases = cases();
            if (args.length > 1 && args[0].equals("wallprofile")) {
                String[] c = cases.get(args[1]);
                if (c == null) throw new AssertionError("no case " + args[1]);
                wallProfile(c, args.length > 2 ? Integer.parseInt(args[2]) : 12);
                for (Window window : Window.getWindows()) window.dispose();
                System.exit(0);
            }
            if (args.length > 1 && args[0].equals("profile")) {
                String[] c = cases.get(args[1]);
                if (c == null) throw new AssertionError("no case " + args[1]);
                long until = System.currentTimeMillis() + 20_000;
                while (System.currentTimeMillis() < until) {
                    go(c[0]);
                    NavigationTest.run(c[1]);
                    drain();
                }
                for (Window window : Window.getWindows()) window.dispose();
                System.exit(0);
            }
            double sum = 0;
            int count = 0;
            for (Map.Entry<String, String[]> c : cases.entrySet()) {
                if (args.length > 0 && !c.getKey().equals(args[0])) continue;
                sum += Math.log(measure(c.getKey(), c.getValue(), 5));
                count++;
            }
            if (count > 1) System.out.printf("geometric mean %.1f µs/op%n", Math.exp(sum / count));
        } finally {
            for (Window window : Window.getWindows()) window.dispose();
        }
        System.exit(0);
    }
}
