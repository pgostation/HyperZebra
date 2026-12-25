import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/**
 * Many animated shapes in the card window: drawn together in one software layer (EffectsPainter.paintBatch) they look as
 * drawn one by one; a fading shape's kept picture (ShapeView.picture) follows changes to the shape; a part faded out by a
 * timeline is left out with its effects (as CardRenderer.part leaves it out); a frame is drawn at one instant
 * (AnimationSession.paintFrame).
 */
public class AnimationBatchSwingTest {
    private static PCARD frame;
    private static OStack stack;
    private static OCard card;
    private static final List<OShape> shapes = new ArrayList<>();
    /** A button with a flood filter (it paints even round nothing) that the clip keeps at opacity 0 */
    private static OButton gone;
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    private static void create() throws Exception {
        UiHost.set(new SwingUiHost()); Host.set(new SwingHost()); Platform.set(new JdkPlatform());
        frame = PCARD.pc = new PCARD(); HZ.setIntl(new International("en")); frame.intl = HZ.intl(); frame.setJMenuBar(new JMenuBar());
        stack = new OStack(frame); HZ.setStack(stack); stack.userLevel = 5; stack.createdByVersion = "3.0"; stack.scriptList = new ArrayList<>();
        stack.width = 320; stack.height = 200; stack.file = Files.createTempDirectory("animation-batch").resolve("_stack.xml").toFile();
        card = AuthoringUndoTest.setup(stack); stack.cdCacheList.add(card); stack.cardIdList.add(card.id); card.bitmapName = ""; card.bg.bitmapName = "";
        frame.toolbar = new GToolBar(frame);
        OButton button = new OButton(card, 1); button.name = "Under"; button.left = 20; button.top = 20; button.width = 280; button.height = 160;
        button.style = 2; button.bgColor = new Color(30, 40, 60); button.showName = false;
        AuthoringUndoTest.add(card, button);
        gone = new OButton(card, 2); gone.name = "Gone"; gone.left = 200; gone.top = 120; gone.width = 60; gone.height = 40;
        gone.style = 2; gone.bgColor = Color.YELLOW; gone.showName = false;
        gone.effects = VisualEffects.parse("<filter><feFlood flood-color='#FF0000'/></filter>", 100);
        AuthoringUndoTest.add(card, gone);
        List<Timeline.Track> tracks = new ArrayList<>();
        tracks.add(TimelineTest.track(gone, Timeline.Property.OPACITY, TimelineTest.key(0, 0, 0), TimelineTest.key(1000, 0, 0)));
        Color[] colors = {Color.RED, Color.ORANGE, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.WHITE};
        for (int i = 0; i < 40; i++) {
            OShape shape = OShape.create(card, 100 + i, i % 3 == 0 ? "ellipse" : i % 3 == 1 ? "regularPolygon" : "rectangle");
            shape.left = 30 + i % 10 * 27; shape.top = 30 + i / 10 * 36; shape.width = 18; shape.height = 12;
            shape.fillColor = colors[i % colors.length]; shape.strokeColor = i % 2 == 0 ? Color.BLACK : null; shape.strokeWidth = 2;
            card.shapeList.add(shape);
            shapes.add(shape);
            tracks.add(TimelineTest.track(shape, Timeline.Property.ROTATION, TimelineTest.key(0, 0, 0), TimelineTest.key(1000, 360, 0)));
            tracks.add(TimelineTest.track(shape, Timeline.Property.OPACITY, TimelineTest.key(0, 100, 0), TimelineTest.key(1000, 20, 0)));
            tracks.add(TimelineTest.track(shape, Timeline.Property.SCALE, TimelineTest.key(0, 100, 100), TimelineTest.key(1000, 180, 140)));
        }
        card.timelines = List.of(new Timeline.Clip("Spin", 1000, 0, 1, Timeline.Trigger.SCRIPT, null, tracks));
        frame.mainPane = new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
        frame.mainPane.setPreferredSize(new Dimension(Host.get().toPhysical(stack.width), Host.get().toPhysical(stack.height)));
        frame.add(frame.mainPane); frame.pack(); frame.setLocation(80, 100); frame.setVisible(true); OCard.reloadCurrentCard();
    }

    private static BufferedImage render() throws Exception {
        BufferedImage image = new BufferedImage(frame.mainPane.getWidth(), frame.mainPane.getHeight(), BufferedImage.TYPE_INT_ARGB);
        SwingUtilities.invokeAndWait(() -> {
            Graphics2D g = image.createGraphics();
            try { frame.mainPane.paint(g); } finally { g.dispose(); }
        });
        return image;
    }
    /** The largest difference of one colour channel between two pictures, and how many pixels differ by more than 8. */
    private static int[] difference(BufferedImage a, BufferedImage b) {
        int most = 0, far = 0;
        for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
            int p = a.getRGB(x, y), q = b.getRGB(x, y), d = 0;
            for (int shift = 0; shift < 32; shift += 8) d = Math.max(d, Math.abs((p >>> shift & 255) - (q >>> shift & 255)));
            most = Math.max(most, d);
            if (d > 8) far++;
        }
        return new int[]{most, far};
    }

    public static void main(String[] args) throws Exception {
        try {
            SwingUtilities.invokeAndWait(() -> { try { create(); } catch (Exception e) { throw new RuntimeException(e); } });
            BufferedImage still = render();
            stack.animations.timeline(card, "Spin", "seek", 400);
            check(stack.animations.hasTimelinePose(card), "the clip poses the shapes");
            int original = EffectsPainter.batchMin;
            EffectsPainter.batchMin = Integer.MAX_VALUE;
            BufferedImage single = render();
            EffectsPainter.batchMin = original;
            BufferedImage batched = render();
            check(difference(still, single)[1] > 200, "the posed frame differs from the still card");
            int[] d = difference(single, batched);
            check(d[0] <= 3, "one layer looks as the shapes drawn one by one (largest difference " + d[0] + ", " + d[1] + " pixels)");

            // A fading shape's kept picture follows a change of the shape.
            OShape first = shapes.get(0);
            first.fillColor = new Color(0, 200, 0); first.strokeColor = null; first.updateView();
            EffectsPainter.batchMin = Integer.MAX_VALUE;
            BufferedImage changedSingle = render();
            EffectsPainter.batchMin = original;
            BufferedImage changedBatched = render();
            check(difference(batched, changedBatched)[1] > 20, "the changed shape is drawn changed");
            d = difference(changedSingle, changedBatched);
            check(d[0] <= 3, "and the same with and without the layer (" + d[0] + ")");

            // A part faded out by a timeline is left out with its effects, as the export and the browser leave it out
            // (CardRenderer.part): its flood filter shows nothing, with and without the card's own effects (which make every
            // part paint into a software layer, where each such part cost a picture and a draw of nothing every frame)
            for (VisualEffects cardFx : new VisualEffects[]{VisualEffects.NONE, VisualEffects.parse("grayscale 50", 100)}) {
                card.effects = cardFx;
                BufferedImage faded = render();
                VisualEffects flood = gone.effects;
                gone.effects = VisualEffects.NONE; // (at opacity 0 without effects the button draws nothing)
                BufferedImage without = render();
                gone.effects = flood;
                d = difference(faded, without);
                check(d[1] == 0, "a part at opacity 0 leaves the card as without it (card effects \"" + cardFx.text + "\": " + d[1] + " pixels, up to " + d[0] + ")");
            }
            card.effects = VisualEffects.NONE;

            // Every part of a frame is drawn at the frame's instant: the clock does not move while it is painted.
            stack.animations.timeline(card, "Spin", "play", 0);
            long[] seen = new long[2];
            stack.animations.paintFrame(() -> {
                seen[0] = Float.floatToIntBits(stack.animations.pose(shapes.get(5), card).alpha);
                try { Thread.sleep(30); } catch (InterruptedException e) { throw new RuntimeException(e); }
                seen[1] = Float.floatToIntBits(stack.animations.pose(shapes.get(5), card).alpha);
            });
            check(seen[0] == seen[1], "a frame's poses are taken at one instant");
            float before = stack.animations.pose(shapes.get(5), card).alpha;
            Thread.sleep(30);
            check(stack.animations.pose(shapes.get(5), card).alpha != before, "outside a frame the clock runs");
            System.out.println("AnimationBatchSwingTest OK");
        } finally {
            SwingUtilities.invokeAndWait(() -> { if (frame != null) frame.dispose(); });
        }
        System.exit(0);
    }
}
