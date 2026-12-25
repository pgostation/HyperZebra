import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The card's 3D space composed by the browser's page (3D-BASIC-SPEC-ja.md §9; PlayerLoop.drawComposed, CardRenderer's
 * layers, FrameKey's 3D items): the card drawn as a layer under the 3D (its colour, the background's picture) and one over it
 * (the background's parts, the card's layer) with the 3D views between them shows the same pixels as the card drawn into one
 * picture - with a transparent sky over the background's picture, buttons and a field over the 3D, a background button, a
 * second camera's view in a rect. A frame where only the 3D moved draws no layer. Drawing over the 3D from what is under it
 * (a transparent button's inverted hilite) draws the card into one picture again; a part's or the card's own effects (worked
 * on their own drawing) are composed over the 3D. A background's or the stack's effects the browser draws itself (SVG steps:
 * VisualEffects.pageFilter) are handed to the page with the layers, the background's parts then a layer of their own, and
 * show as one picture shows them; with a screen effect (HyperZebra's own) they draw the card into one picture. PlayerSim
 * plays the page: its layers, the views drawn in Java and the filters worked out by SvgFilter (enableCompose).
 */
public class Compose3DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}

	/** The screen as the page shows it after a frame drawn with or without composing (a second on: drawn even if unchanged) */
	private static BufferedImage frame(PlayerSim sim, boolean compose) {
		sim.compose3d = compose;
		sim.now += 1_500_000_000L;
		sim.loop.markDirty();
		sim.turns(3);
		return copy(sim.shown());
	}
	private static BufferedImage copy(BufferedImage b) {
		BufferedImage c = new BufferedImage(b.getWidth(), b.getHeight(), BufferedImage.TYPE_INT_ARGB);
		c.getGraphics().drawImage(b, 0, 0, null);
		return c;
	}
	/** pixels whose colour differs by more than tolerance in a channel (alpha left out: the page's canvas is opaque) */
	private static int differing(BufferedImage a, BufferedImage b, int tolerance) {
		int n = 0;
		for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
			int p = a.getRGB(x, y), q = b.getRGB(x, y);
			for (int s = 0; s < 24; s += 8) if (Math.abs((p >> s & 255) - (q >> s & 255)) > tolerance) { n++; break; }
		}
		return n;
	}
	/** something drawn (not transparent) in the rect of a layer */
	private static boolean drawnIn(BufferedImage layer, int left, int top, int right, int bottom) {
		for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) if ((layer.getRGB(x, y) >>> 24) != 0) return true;
		return false;
	}
	private static boolean reddish(int rgb) { return (rgb >> 16 & 255) > 120 && (rgb >> 8 & 255) < 90 && (rgb & 255) < 90; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-compose3d");
		Path folder = dir.resolve("Compose.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		sim.enableCompose();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		// the background's picture: a black square, seen through the transparent sky
		msg(sim, "set the editBkgnd to true");
		msg(sim, "choose rectangle tool");
		msg(sim, "set the filled to true");
		msg(sim, "drag from 20,20 to 140,120");
		msg(sim, "choose browse tool");
		msg(sim, "set the editBkgnd to false");
		// the 3D space: a red box, a sky that lets the background's picture show, a second camera's view in a rect
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,1.6,4");
		msg(sim, "create model3D \"Box\"");
		msg(sim, "set the primitive of model3D \"Box\" to \"box 0.5,0.5,0.5\"");
		msg(sim, "set the color of model3D \"Box\" to 220,30,30");
		msg(sim, "set the position of model3D \"Box\" to 0,1,0");
		msg(sim, "set the skyColor of this card to empty");
		msg(sim, "create camera3D \"Mini\"");
		msg(sim, "set the position of camera3D \"Mini\" to 3,4,3");
		msg(sim, "lookAt camera3D \"Mini\" toward 0,1,0");
		msg(sim, "set the rect of camera3D \"Mini\" to 380,10,500,100");
		// over the 3D: a card button, a field with text, a background button
		msg(sim, "create button \"HUD\"");
		msg(sim, "set the style of button \"HUD\" to roundRect");
		msg(sim, "set the rect of button \"HUD\" to 220,150,320,190");
		msg(sim, "create field \"Note\"");
		msg(sim, "set the style of field \"Note\" to transparent");
		msg(sim, "set the rect of field \"Note\" to 200,90,330,130");
		msg(sim, "put \"over the 3D\" into field \"Note\"");
		msg(sim, "set the editBkgnd to true");
		msg(sim, "create button \"Bg\"");
		msg(sim, "set the rect of button \"Bg\" to 30,260,150,290");
		msg(sim, "set the editBkgnd to false");

		BufferedImage plain = frame(sim, false);
		check(sim.composedScreen == null, "drawn into one picture when not composing");
		int composed0 = sim.composedFrames;
		BufferedImage composed = frame(sim, true);
		check(sim.composedFrames == composed0 + 1 && sim.composedScreen != null, "the frame was composed: " + sim.composedFrames);
		int off = differing(plain, composed, 2);
		check(off == 0, "composed as the one picture shows it: " + off + " pixels differ");
		String[] at = fn(sim, "screenLoc3D(0,1,0)").split(",");
		int bx = Integer.parseInt(at[0].trim()), by = Integer.parseInt(at[1].trim());
		check(reddish(composed.getRGB(bx, by) & 0xffffff), "the box shows at " + bx + "," + by + ": " + Integer.toHexString(composed.getRGB(bx, by)));
		check((composed.getRGB(60, 60) & 0xffffff) == 0, "the background's picture shows through the sky: " + Integer.toHexString(composed.getRGB(60, 60)));
		check(!reddish(sim.image.getRGB(bx, by) & 0xffffff), "the card's own canvas is the layer under the 3D (no box in it)");

		// only the 3D moves (stepFrame, a frame at a time): no layer drawn, the same pixels as one picture of it
		msg(sim, "set the uX of this card to 0");
		msg(sim, "set the script of this card to \"on stepFrame dt\" & return & \"set the uX of this card to the uX of this card + 0.01\" & return & "
			+ "\"set the position of model3D \" & quote & \"Box\" & quote & \" to (the uX of this card),1,0\" & return & \"end stepFrame\"");
		frame(sim, true);
		int layersBefore = sim.composedFrames, only3d = sim.composed3dOnly;
		sim.turns(20);
		check(sim.composed3dOnly - only3d >= 5 && sim.composedFrames - layersBefore <= 1,
			"the 3D moving draws no layer: layers " + (sim.composedFrames - layersBefore) + ", 3D only " + (sim.composed3dOnly - only3d));
		msg(sim, "set the script of this card to \"on stepFrame dt\" & return & \"end stepFrame\""); // (stepFrames already queued still find it)
		msg(sim, "set the position of model3D \"Box\" to 0.4,1,0");
		BufferedImage moved = frame(sim, true);
		BufferedImage movedPlain = frame(sim, false);
		check(differing(moved, movedPlain, 2) == 0, "after the move: " + differing(moved, movedPlain, 2) + " pixels differ");
		frame(sim, true);

		// a transparent button's hilite inverts what is under it, the 3D too: one picture
		msg(sim, "set the style of button \"HUD\" to transparent");
		msg(sim, "set the hilite of button \"HUD\" to true");
		int before = sim.composedFrames;
		BufferedImage hilited = frame(sim, true);
		check(sim.composedScreen == null && sim.composedFrames == before, "an inverted hilite over the 3D is drawn into one picture");
		check(differing(hilited, frame(sim, false), 2) == 0, "the same as drawn without composing");
		msg(sim, "set the hilite of button \"HUD\" to false");
		frame(sim, true);
		check(sim.composedScreen != null, "composed again without the hilite");

		// a background layer filter has the 3D inside it: the page applies it over the background's picture, the 3D and the
		// background's parts (a layer of their own), as one picture shows it
		msg(sim, "set the effects of this background to \"blur 2\"");
		before = sim.composedFrames;
		BufferedImage bgFx = frame(sim, true);
		check(sim.composedScreen != null && sim.composedFrames == before + 1, "a background filter the page applies: composed");
		check(sim.bgFilter != null && sim.bgFilter.contains("feGaussianBlur") && sim.stackFilter == null, "the background's filter handed over: " + sim.bgFilter);
		check(drawnIn(sim.bgPartsImage, 30, 260, 150, 290) && !drawnIn(sim.overImage, 30, 260, 150, 290), "the background's button is in the layer of the background's parts alone");
		off = differing(bgFx, frame(sim, false), 3);
		check(off == 0, "the background's blur composed as one picture shows it: " + off + " pixels differ");
		// one with a screen effect (HyperZebra's own) is drawn into one picture
		msg(sim, "set the effects of this background to \"blur 2; rgbShift 4\"");
		frame(sim, true);
		check(sim.composedScreen == null, "a background filter with a screen effect is drawn into one picture");
		msg(sim, "set the effects of this background to empty");
		frame(sim, true);
		check(sim.composedScreen != null && sim.bgFilter == null, "composed again without it");

		// a part's own effects (an outline and a shadow worked on its own drawing) over the 3D: still composed, as one picture
		// shows it (before, any effect after the 3D drew the card into one picture: a music video's outlined lyrics read the 3D
		// back every frame)
		msg(sim, "set the effects of field \"Note\" to \"<filter><feMorphology in='SourceAlpha' operator='dilate' radius='2' result='thick'/>"
			+ "<feFlood flood-color='#1A1030'/><feComposite in2='thick' operator='in' result='edge'/>"
			+ "<feDropShadow in='edge' dx='2' dy='3' stdDeviation='2' flood-color='#000000' flood-opacity='0.55' result='shadow'/>"
			+ "<feMerge><feMergeNode in='shadow'/><feMergeNode in='SourceGraphic'/></feMerge></filter>\"");
		msg(sim, "set the rect of field \"Note\" to " + (bx - 40) + "," + (by - 20) + "," + (bx + 90) + "," + (by + 20));
		before = sim.composedFrames;
		BufferedImage outlined = frame(sim, true);
		check(sim.composedScreen != null && sim.composedFrames == before + 1, "a field's own effects over the 3D: composed");
		off = differing(outlined, frame(sim, false), 3);
		check(off == 0, "the outlined field over the 3D composed as one picture shows it: " + off + " pixels differ");
		// the card's own effects work on its layer alone (its picture and parts, over the 3D: the 3D is the background layer's):
		// composed, as one picture shows it (before, each such frame read the 3D back: a music video's chorus hits)
		msg(sim, "set the effects of this card to \"grayscale 100; rgbShift 6; vignette 60\"");
		before = sim.composedFrames;
		BufferedImage cardFx = frame(sim, true);
		check(sim.composedScreen != null && sim.composedFrames == before + 1, "the card's own effects over the 3D: composed");
		BufferedImage cardFxPlain = frame(sim, false);
		off = differing(cardFx, cardFxPlain, 3);
		check(off == 0, "the card's effects composed as one picture shows them: " + off + " pixels differ");
		check(reddish(cardFxPlain.getRGB(bx, by) & 0xffffff), "the card's effects leave the 3D as it is (grayscale on its layer only): "
			+ Integer.toHexString(cardFxPlain.getRGB(bx, by)));
		msg(sim, "set the effects of this card to empty");
		// the stack's effects take in the whole card, the 3D too: the page applies them over the composed layers, white under
		// them, as one picture shows them - with a strength under 100, and over the background's effects too
		msg(sim, "set the effects of this stack to \"grayscale 100; contrast 140\"");
		msg(sim, "set the effectStrength of this stack to 60");
		before = sim.composedFrames;
		BufferedImage stackFx = frame(sim, true);
		check(sim.composedScreen != null && sim.composedFrames == before + 1, "the stack's effects the page applies: composed");
		check(sim.stackFilter != null && sim.stackFilter.contains("feColorMatrix") && sim.stackFilter.contains("arithmetic"), "the stack's filter with its strength: " + sim.stackFilter);
		off = differing(stackFx, frame(sim, false), 3);
		check(off == 0, "the stack's effects composed as one picture shows them: " + off + " pixels differ");
		msg(sim, "set the effects of this background to \"blur 1.5; saturate 180\"");
		BufferedImage both = frame(sim, true);
		check(sim.composedScreen != null && sim.bgFilter != null && sim.stackFilter != null, "the background's and the stack's effects together: composed");
		off = differing(both, frame(sim, false), 3);
		check(off == 0, "both composed as one picture shows them: " + off + " pixels differ");
		msg(sim, "set the effects of this background to empty");
		// a screen effect (HyperZebra's own) among them: one picture
		msg(sim, "set the effects of this stack to \"grayscale 50; vignette 40\"");
		frame(sim, true);
		check(sim.composedScreen == null, "the stack's effects with a screen effect are drawn into one picture");
		msg(sim, "set the effects of this stack to empty");
		frame(sim, true);
		check(sim.composedScreen != null && sim.stackFilter == null, "composed again without them");
		System.out.println("Compose3DTest: OK");
	}
}
