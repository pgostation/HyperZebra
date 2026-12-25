import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.TreeSet;

/** Direct pixel presentation: value isolation, no serialization/PNG, placement, alpha, clearing and invalid inputs. */
public class PixelOverlayTest {
	static MemoryData memory;
	static Method execute;
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static void run(String script) throws Exception {
		TTalk.stop = false;
		try { execute.invoke(TTalk.talk, null, null, "test", script, memory, new String[0], 1); }
		catch (InvocationTargetException e) {
			if (e.getCause() instanceof Exception ex) throw ex;
			throw e;
		}
	}
	static void rejected(String script) throws Exception {
		PixelOverlay old = PixelOverlay.current;
		try { run(script); throw new AssertionError("accepted: " + script); }
		catch (xTalkException expected) { check(PixelOverlay.current == old, "failed command preserves the previous frame"); }
	}
	public static void main(String[] args) throws Exception {
		TTalk.talk = new TTalk();
		Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true); init.invoke(TTalk.talk);
		execute = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
		execute.setAccessible(true);
		memory = new MemoryData(); memory.treeset = new TreeSet<>(); memory.nameList = new ArrayList<>(); memory.valueList = new ValueList();
		HZ.setStack(new OStack(null));
		UiHost.set(new SwingUiHost());
		run("put [[\"255,0,0,255\",\"0,0,255,128\"],[\"0,255,0,255\",\"0,0,0,0\"]] into px\nget px[1][1]\nput \"12,34,56,255\" into px[1][1]");
		LiveNode node = TTalk.liveCollection(memory, "px");
		Field encoded = LiveNode.class.getDeclaredField("encoded"); encoded.setAccessible(true);
		Field cache = TalkImage.class.getDeclaredField("nextCache"); cache.setAccessible(true);
		check(encoded.get(node) == null, "changed pixels have no encoded text");
		int cacheBefore = cache.getInt(null);
		run("import overlay from px at max(1, 2), 3 + 1 size 4,6");
		PixelOverlay frame = PixelOverlay.current;
		check(frame.x == 2 && frame.y == 4 && frame.width == 4 && frame.height == 6, "placement expressions and nested commas");
		check(frame.image.width == 2 && frame.image.height == 2, "no enlarged image");
		check(frame.image.argb[0] == 0xFF0C2238, "ARGB pixels preserved");
		check(encoded.get(node) == null, "presentation does not encode the array");
		check(cache.getInt(null) == cacheBefore && TalkImage.screenOverlayData.isEmpty(), "presentation does not generate PNG data");
		run("put \"99,88,77,255\" into px[1][1]");
		check(frame.image.argb[0] == 0xFF0C2238, "later script writes do not tear the displayed frame");
		BufferedImage image = new BufferedImage(12, 14, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics(); TalkImage.paintPixelOverlay(g); g.dispose();
		check(image.getRGB(1, 4) == 0 && image.getRGB(6, 4) == 0 && image.getRGB(2, 3) == 0 && image.getRGB(2, 10) == 0, "transparent outside the rectangle");
		check(image.getRGB(2, 4) == 0xFF0C2238, "native scaling places the first pixel");
		check(image.getRGB(5, 9) == 0, "source transparency is preserved");
		check((image.getRGB(5, 4) >>> 24) == 128, "partial alpha is preserved");
		run("import overlay from px at \"-1,2\" size \"2,2\"");
		check(PixelOverlay.current.x == -1, "a point expression and negative placement");
		rejected("import overlay from px at");
		rejected("import overlay from px size 0,2");
		rejected("import overlay from px size 16385,2");
		rejected("import overlay from px at \"NaN,0\"");
		rejected("import overlay from \"px\"");
		rejected("import overlay from px extra");
		rejected("set the screenOverlay to \"not an image\"");
		run("put \"not a pixel\" into px[1][1]");
		rejected("import overlay from px");
		run("put \"99,88,77,255\" into px[1][1]\nimport overlay from px");
		check(PixelOverlay.current.x == 0 && PixelOverlay.current.width == 2, "default placement and source size");
		check(TalkImage.image(TalkImage.screenOverlayData(), "test").getWidth() == 2, "property data is encoded only on explicit read");
		TalkImage.setScreenOverlay(""); check(PixelOverlay.current == null, "legacy clear also clears integer pixels");
		run("import overlay from px"); TalkImage.resetScreen(); check(PixelOverlay.current == null, "stack close resets integer pixels");
		UiHost.set(new UiHost()); run("import overlay from px at 1,2 size 4,4");
		check(PixelOverlay.current != null, "the core accepts the same command");
		run("set the screenOverlay to empty"); check(PixelOverlay.current == null, "core clearing");
		run("import overlay from px"); HZ.setStack(new OStack(null)); check(PixelOverlay.of(HZ.stack()) == null, "a frame does not leak into another stack");
		PixelOverlay.current = null;
		System.out.println("PixelOverlay tests passed.");
	}
}
