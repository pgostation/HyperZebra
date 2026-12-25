import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * A card's 3D space as the desktop paints it (OShape.ShapeView) while a timeline flies its camera: the view keeps the
 * picture of its last drawing, and that picture is for the timeline's values where it is (Scene3DPart.revisionNow:
 * Camera3DTrack/Node3DTrack.liveKey) and the asynchronous renderer's frames (Scene3DPart.frameGeneration) as well as the
 * shape's revision. Before, only the revision counted, which scripts and the editors bump: the desktop showed a camera
 * flown by a stack timeline standing still until a script touched the scene (MUSIC-VIDEO-SAMPLE-SPEC-ja.md 段階 5).
 */
public class Scene3DViewLiveTest {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    private static int[] paint(OShape.ShapeView view) {
        BufferedImage img = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try { view.paint(g); } finally { g.dispose(); }
        return img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("hz-3d-view-live"), folder = root.resolve("Live.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
        PlayerSim sim = PlayerSim.open(folder.toString());
        OStack stack = HZ.stack();
        CorePlayerTest.msg(sim, "doMenu \"New Card\"");
        OCard card = stack.curCard;
        CorePlayerTest.msg(sim, "create model3D \"Box\"");
        Scene3DPart world = Scene3DWorld.of(card, true);
        ONode3D eye = world.addNode(ONode3D.CAMERA, "Eye");
        eye.position = new float[]{0, 0.5f, 6};
        Timeline.Target cam = Camera3DTrack.target(eye);
        // the camera slides 4 m to the right and turns away from the box in a second
        Show.Def fly = new Show.Def("Fly", false, Show.Start.MANUAL, null, false, 1000, null, List.of(), List.of(
            new Show.Motion(0, new Timeline.Track(cam, Timeline.Property.POSITION3D, List.of(
                new Timeline.Key(0, 0, 0.5, 6, Timeline.Curve.LINEAR), new Timeline.Key(1000, 4, 0.5, 6, Timeline.Curve.LINEAR)))),
            new Show.Motion(0, new Timeline.Track(cam, Timeline.Property.TURN3D, List.of(
                new Timeline.Key(0, 0, 0, Timeline.Curve.LINEAR), new Timeline.Key(1000, -60, 0, Timeline.Curve.LINEAR))))),
            List.of(), List.of());
        card.shows = List.of(fly);

        OShape shape = Scene3DWorld.shownShape(card);
        check(shape != null && shape.scene3d != null, "the card's 3D space has a shape");
        check(!shape.costly(), "a plain 3D space: its view keeps the picture of its last drawing (paintKept)");
        OShape.ShapeView view = new OShape.ShapeView(shape);
        int pad = shape.padding();
        view.setSize(stack.width + 2 * pad, stack.height + 2 * pad);

        AnimationSession session = stack.animations;
        session.previewShow(fly, card, 0);
        int[] first = paint(view), kept = paint(view), keptAgain = paint(view);
        check(Arrays.equals(first, kept) && Arrays.equals(kept, keptAgain), "drawn the same again at the same time");
        check(Arrays.stream(first).anyMatch(p -> p >>> 24 != 0), "the view paints the space");

        session.previewShow(fly, card, 1_000_000);
        int[] moved = paint(view);
        check(!Arrays.equals(first, moved), "the timeline moved the camera: the view is drawn anew, not the kept picture");
        int[] movedKept = paint(view);
        check(Arrays.equals(moved, movedKept), "and kept again while the camera stays");

        session.previewShow(fly, card, 0);
        check(Arrays.equals(first, paint(view)), "back at the start: the first picture");

        // an asynchronous renderer's new picture (a frame came back later): drawn anew, not the kept picture
        BufferedImage before = view.picture();
        Scene3DPart.frameGeneration++;
        check(view.picture() != before, "a new frame from the renderer: the view's picture is made again");

        session.previewShow(null, card, 0);
        System.out.println("Scene3DViewLiveTest: OK");
        System.exit(0);
    }
}
