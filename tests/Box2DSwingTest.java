import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.ArrayList;
import javax.imageio.ImageIO;
import javax.swing.*;

/**
 * 2D physics on the desktop: the card window's own frames (AnimationDesktop's pacer) step the world, and the card window
 * draws the parts where their bodies are (EffectsPainter with the poses): a red ball dropped on a grey floor is drawn
 * resting on it, its saved rectangle unchanged; physics none draws it back in its place.
 */
public class Box2DSwingTest {
	private static PCARD frame;
	private static OStack stack;
	private static OCard card;
	private static OShape ball, floor;
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static void create() throws Exception {
		UiHost.set(new SwingUiHost()); Host.set(new SwingHost()); Platform.set(new JdkPlatform());
		frame = PCARD.pc = new PCARD(); HZ.setIntl(new International("en")); frame.intl = HZ.intl(); frame.setJMenuBar(new JMenuBar());
		stack = new OStack(frame); HZ.setStack(stack); stack.userLevel = 5; stack.createdByVersion = "3.0"; stack.scriptList = new ArrayList<>();
		stack.width = 320; stack.height = 200; stack.file = Files.createTempDirectory("box2d-swing").resolve("_stack.xml").toFile();
		card = AuthoringUndoTest.setup(stack); stack.cdCacheList.add(card); stack.cardIdList.add(card.id); card.bitmapName = ""; card.bg.bitmapName = "";
		BufferedImage backdrop = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
		card.bitmapName = "BMAP_" + card.id + ".png";
		ImageIO.write(backdrop, "png", new java.io.File(stack.file.getParentFile(), card.bitmapName));
		frame.toolbar = new GToolBar(frame);
		floor = OShape.create(card, 100, "rectangle");
		floor.left = 0; floor.top = 170; floor.width = 320; floor.height = 30; floor.fillColor = Color.GRAY; floor.strokeColor = null;
		ball = OShape.create(card, 101, "ellipse");
		ball.left = 140; ball.top = 20; ball.width = 40; ball.height = 40; ball.fillColor = Color.RED; ball.strokeColor = null;
		card.shapeList.add(floor); card.shapeList.add(ball);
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
	/** whether the pixel at card point x,y is red */
	private static boolean red(BufferedImage image, int x, int y) {
		int p = image.getRGB(Host.get().toPhysical(x), Host.get().toPhysical(y));
		return (p >> 16 & 255) > 200 && (p >> 8 & 255) < 60 && (p & 255) < 60;
	}

	public static void main(String[] args) throws Exception {
		try {
			WasmVm.install();
			SwingUtilities.invokeAndWait(() -> { try { create(); } catch (Exception e) { throw new RuntimeException(e); } });
			check(red(render(), 160, 40) && !red(render(), 160, 150), "the ball drawn in its place first");
			TUtil.SetProperty(floor, "physics", "static");
			TUtil.SetProperty(ball, "physics", "dynamic");
			Thread.sleep(2500); // the card window's frames step the world (60 a second)
			BufferedImage fallen = render();
			check(!red(fallen, 160, 40) && red(fallen, 160, 150), "the ball is drawn resting on the floor (its centre at 150)");
			check(ball.top == 20, "the saved rectangle stays");
			TUtil.SetProperty(ball, "physics", "none");
			BufferedImage reset = render();
			check(red(reset, 160, 40) && !red(reset, 160, 150), "physics none draws it back in its place");
			System.out.println("Box2DSwingTest OK");
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (stack != null) stack.animations.clear();
				for (Window window : Window.getWindows()) window.dispose();
			});
		}
		System.exit(0);
	}

}
