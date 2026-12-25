import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The card's 3D composed by the page in the 68K player too (the Apple app's portal and WebXR's panel need the composed
 * layers): composed while the stack's externals have nothing on the screen, and composed with what an external drew over the
 * card in the layer over the 3D. Before 2026-12-08 the 68K player never composed (it asked whether externals could draw,
 * not whether they had): the Apple app showed the 3D black. Run with -Dhz.portable68k=true, as CorePlayer68kTest.
 */
public class CorePlayerCompose68kTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("  ok  " + what); }
	/** a frame drawn anew (a second on: drawn even if unchanged) */
	private static void frame(PlayerSim sim) { sim.now += 1_500_000_000L; sim.loop.markDirty(); sim.turns(3); }
	private static int pixel(BufferedImage b, int x, int y) { return b.getRGB(x, y) & 0xffffff; }

	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		Path dir = Files.createTempDirectory("hzcompose68k");
		Path folder = dir.resolve("Compose68k.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		byte[] code = CorePlayer68kTest.paintBox(); // paints 100,200,120,240 (top, left, bottom, right) black
		Files.write(folder.resolve("XFCN_68k_4_PaintBox.data"), code);
		Path xml = folder.resolve("_stack.xml");
		Files.writeString(xml, Files.readString(xml).replace("</stackfile>", "\t<externalcommand type=\"function\" platform=\"68k\" id=\"4\" size=\""
			+ code.length + "\" name=\"PaintBox\" file=\"XFCN_68k_4_PaintBox.data\"/>\n</stackfile>"));
		Externals68k.Runner.current = new PlayerExternals68k();
		HeadlessStacks.unpack = true;
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		sim.enableCompose();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "create camera3D \"Eye\"");
		CorePlayerTest.msg(sim, "set the position of camera3D \"Eye\" to 0,1.6,4");
		CorePlayerTest.msg(sim, "create model3D \"Box\"");
		CorePlayerTest.msg(sim, "set the primitive of model3D \"Box\" to \"box 0.5,0.5,0.5\"");
		CorePlayerTest.msg(sim, "set the position of model3D \"Box\" to 0,1,0");

		int composed = sim.composedFrames;
		frame(sim);
		check(sim.composedFrames > composed && sim.composedScreen != null, "the 3D is composed with no external drawing");
		check(pixel(sim.composedScreen, 220, 110) != 0, "nothing black there before the external draws: " + Integer.toHexString(pixel(sim.composedScreen, 220, 110)));
		int frames = sim.frames;
		sim.turns(5);
		check(sim.frames == frames, "an unchanged card is not drawn again: " + (sim.frames - frames));

		CorePlayerTest.msg(sim, "get PaintBox()");
		frame(sim);
		frame(sim); // (the first may find the external's new picture not yet taken)
		composed = sim.composedFrames;
		frame(sim);
		check(CardOverlay.drawn() != null, "the external drew on the card");
		check(sim.composedFrames > composed && sim.composedScreen != null, "still composed with the external's drawing");
		check(pixel(sim.composedScreen, 220, 110) == 0, "its drawing shows over the 3D: " + Integer.toHexString(pixel(sim.composedScreen, 220, 110)));
		check(pixel(sim.overImage, 220, 110) == 0 && (sim.overImage.getRGB(220, 110) >>> 24) == 255, "in the layer over the 3D");

		CorePlayerTest.msg(sim, "lock screen");
		CorePlayerTest.msg(sim, "unlock screen");
		frame(sim);
		check(CardOverlay.drawn() == null && sim.composedScreen != null && pixel(sim.composedScreen, 220, 110) != 0, "HyperCard's redraw takes it away, composed again");
		System.out.println("CorePlayerCompose68kTest: ok");
		System.exit(0);
	}
}
