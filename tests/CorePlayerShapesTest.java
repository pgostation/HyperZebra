import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Shapes and paint layers in the browser player (PlayerSim, CardRenderer through Java2DGfx): a shape is drawn as the desktop
 * draws it (an ellipse fills only its ellipse; a gradient runs across it; opacity fades it as a whole), takes a click only on
 * what it paints (the ellipse, not the corners of its rectangle) and gets mouseUp; a card's paint layers lie over its picture
 * with their blend mode, clip to the layer below (also a hidden one) and visibility, as PaintLayers.flatten.
 */
public class CorePlayerShapesTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayershapes");
		Path stack = dir.resolve("Shapes.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		OCard cd = st.curCard;
		st.setScript("on clearHit\nglobal gHit\nput empty into gHit\nend clearHit");
		cd.setScript("on mouseUp\nglobal gHit\nput \"card\" into gHit\nend mouseUp");
		if (cd.bg != null) cd.bg.setScript("");
		// hide what the card has, so the pixels below are the card's white
		for (OObject o : cd.stacking()) o.setVisible(false);
		if (cd.bg != null) for (OObject o : cd.bg.stacking()) o.setVisible(false);
		cd.showPict = false;
		if (cd.bg != null) cd.bg.showPict = false;

		// an ellipse, filled red, no stroke
		OShape oval = OShape.create(cd, 9001, "ellipse");
		oval.left = 100; oval.top = 100; oval.width = 80; oval.height = 40;
		oval.fillColor = java.awt.Color.RED; oval.strokeColor = null;
		oval.setScript("on mouseUp\nglobal gHit\nput \"oval\" into gHit\nend mouseUp");
		cd.shapeList.add(oval);
		java.awt.image.BufferedImage img = render(st);
		check(img.getRGB(140, 120) == 0xFFFF0000, "the ellipse is filled: " + hex(img.getRGB(140, 120)));
		check(img.getRGB(102, 102) == 0xFFFFFFFF, "not the corners of its rectangle: " + hex(img.getRGB(102, 102)));
		// a click on it, and one in its rectangle's corner
		CorePlayerTest.msg(sim, "clearHit");
		sim.click(140, 120);
		check(CorePlayerTest.global("gHit").equals("oval"), "a click on the ellipse goes to the shape: " + CorePlayerTest.global("gHit"));
		sim.click(102, 102);
		check(CorePlayerTest.global("gHit").equals("card"), "a click in the corner goes past it to the card: " + CorePlayerTest.global("gHit"));
		// a linear gradient, red to blue, left to right
		oval.gradientStart = java.awt.Color.RED; oval.gradientEnd = java.awt.Color.BLUE;
		oval.gradientX1 = 0; oval.gradientY1 = 0.5f; oval.gradientX2 = 1; oval.gradientY2 = 0.5f;
		img = render(st);
		int left = img.getRGB(110, 120), right = img.getRGB(170, 120);
		check(((left >> 16) & 0xFF) > 200 && (left & 0xFF) < 60 && ((right >> 16) & 0xFF) < 60 && (right & 0xFF) > 200, "the gradient runs across it: " + hex(left) + " " + hex(right));
		// opacity: half of solid red over white
		oval.gradientStart = null; oval.gradientEnd = null;
		oval.opacity = 0.5f;
		img = render(st);
		int half = img.getRGB(140, 120);
		check(((half >> 16) & 0xFF) == 0xFF && Math.abs(((half >> 8) & 0xFF) - 127) <= 2, "faded to half: " + hex(half));
		oval.opacity = 1;
		cd.shapeList.remove(oval);

		// paint layers: red square (20..40), then blue over 0..60 in Multiply
		java.io.File folder = st.file.getParentFile();
		write(folder, "BMAP_L_red.png", 20, 20, 20, 20, 0xFFFF0000);
		write(folder, "BMAP_L_blue.png", 0, 0, 60, 60, 0xFF0000FF);
		PaintLayer red = new PaintLayer("Red", null); red.fileName = "BMAP_L_red.png";
		PaintLayer blue = new PaintLayer("Blue", null); blue.fileName = "BMAP_L_blue.png"; blue.blend = HzLayers.MULTIPLY;
		cd.showPict = true;
		cd.layers.add(red); cd.layers.add(blue); cd.layerVersion++;
		img = render(st);
		check(img.getRGB(25, 25) == 0xFF000000, "blue multiplied over red is black: " + hex(img.getRGB(25, 25)));
		check(img.getRGB(50, 50) == 0xFF0000FF, "over nothing, Multiply shows the layer as it is: " + hex(img.getRGB(50, 50)));
		blue.clipToBelow = true; cd.layerVersion++;
		img = render(st);
		check(img.getRGB(25, 25) == 0xFF000000 && img.getRGB(50, 50) == 0xFFFFFFFF, "clipped to the red square below: " + hex(img.getRGB(50, 50)));
		red.visible = false; cd.layerVersion++;
		img = render(st);
		check(img.getRGB(25, 25) == 0xFF0000FF && img.getRGB(50, 50) == 0xFFFFFFFF, "a hidden layer below still clips: " + hex(img.getRGB(25, 25)) + " " + hex(img.getRGB(50, 50)));
		blue.visible = false; cd.layerVersion++;
		img = render(st);
		check(img.getRGB(25, 25) == 0xFFFFFFFF, "no visible layer: the card as it is");
		// a button drawn blended (blendingMode "blend", blendingLevel 50): half see-through, as on the desktop
		OButton glass = new OButton(cd, cd.newPartId());
		glass.left = 200; glass.top = 200; glass.width = 60; glass.height = 40;
		glass.style = 2; glass.showName = false;
		glass.bgColor = java.awt.Color.BLACK;
		cd.partsList.add(glass); cd.btnList.add(glass);
		img = render(st);
		check(img.getRGB(230, 220) == 0xFF000000, "an opaque black button: " + hex(img.getRGB(230, 220)));
		glass.blendMode = 1; glass.blendLevel = 50;
		img = render(st);
		int grey = img.getRGB(230, 220) & 0xFF;
		check(grey > 100 && grey < 155, "blended at 50: grey over the white card: " + hex(img.getRGB(230, 220)));
		blendedShapesAndSprites(sim, st, cd);
		System.out.println("CorePlayerShapesTest OK");
		System.exit(0);
	}

	/**
	 * A shape's and a sprite's blendingMode (add, multiply …: Godot's CanvasItemMaterial blend modes come in as these) drawn
	 * over what is under them, set and read by script, and kept in the stack's XML
	 */
	static void blendedShapesAndSprites(PlayerSim sim, OStack st, OCard cd) throws Exception {
		OShape under = OShape.create(cd, 9002, "rectangle");
		under.name = "Under"; under.left = 300; under.top = 100; under.width = 60; under.height = 40;
		under.fillColor = new java.awt.Color(0x404040); under.strokeColor = null;
		cd.shapeList.add(under);
		OShape glow = OShape.create(cd, 9003, "rectangle");
		glow.name = "Glow"; glow.left = 310; glow.top = 110; glow.width = 40; glow.height = 20;
		glow.fillColor = new java.awt.Color(0x204080); glow.strokeColor = null;
		cd.shapeList.add(glow);
		java.awt.image.BufferedImage img = render(st);
		check((img.getRGB(330, 120) & 0xFFFFFF) == 0x204080, "copy: the shape's own colour: " + hex(img.getRGB(330, 120)));
		CorePlayerTest.msg(sim, "set the blendingMode of card shape \"Glow\" to \"add\"");
		check(glow.blendMode == BlendModes.ADD, "set by script: " + glow.blendMode);
		CorePlayerTest.msg(sim, "global gMode; put the blendingMode of card shape \"Glow\" into gMode");
		check(CorePlayerTest.global("gMode").equals("add"), "read by script: " + CorePlayerTest.global("gMode"));
		img = render(st);
		check(near(img.getRGB(330, 120), 0x6080C0, 2), "added over the grey: " + hex(img.getRGB(330, 120)));
		check(near(img.getRGB(305, 105), 0x404040, 0), "the grey round it as it was: " + hex(img.getRGB(305, 105)));
		// a name in brackets before the card it is on: the of after them is the owner's, one inside them the name's
		CorePlayerTest.msg(sim, "put \"ow\" into gMode; set the opacity of card shape (\"Gl\" & gMode) of this card to 80");
		check(glow.opacity == 0.8f, "a name put together, of a card: " + glow.opacity);
		CorePlayerTest.msg(sim, "set the opacity of card shape (word 2 of \"a Glow b\") of card id " + cd.id + " to 90");
		check(glow.opacity == 0.9f, "a name with an of of its own: " + glow.opacity);
		glow.opacity = 0.5f;
		img = render(st);
		check(near(img.getRGB(330, 120), 0x506080, 3), "added at half its opacity: " + hex(img.getRGB(330, 120)));
		glow.opacity = 1;
		glow.blendMode = BlendModes.MULTIPLY; glow.fillColor = new java.awt.Color(0xFF8000);
		img = render(st);
		check(near(img.getRGB(330, 120), 0x402000, 2), "multiplied: " + hex(img.getRGB(330, 120)));
		// "blend" is the opacity's: not a shape's or a sprite's mode
		CorePlayerTest.msg(sim, "set the blendingMode of card shape \"Glow\" to \"blend\"");
		check(glow.blendMode == BlendModes.MULTIPLY, "blend refused: " + glow.blendMode);
		// a sprite over the parts, added
		cd.spriteLayer = 1000;
		OSprite dot = SpriteLayer.create(cd, "Spark");
		dot.x = 330; dot.y = 135; dot.w = 10; dot.h = 6; dot.fill = 0xFF204060; dot.changed();
		img = render(st);
		check((img.getRGB(330, 135) & 0xFFFFFF) == 0x204060, "a sprite's own colour: " + hex(img.getRGB(330, 135)));
		CorePlayerTest.msg(sim, "set the blendingMode of card sprite \"Spark\" to \"add\"");
		check(dot.blendMode == BlendModes.ADD, "the sprite's blendingMode set: " + dot.blendMode);
		img = render(st);
		check(near(img.getRGB(330, 135), 0x6080A0, 2), "the sprite added over the grey: " + hex(img.getRGB(330, 135)));
		dot.opacity = 50;
		img = render(st);
		check(near(img.getRGB(330, 135), 0x506070, 3), "added at half its opacity: " + hex(img.getRGB(330, 135)));
		// kept in the stack's XML (absent when copy)
		java.io.StringWriter out = new java.io.StringWriter();
		XmlOut w = StaxXml.out(out);
		glow.writeXML(w); w.close();
		check(out.toString().contains("blendingMode=\"multiply\""), "the shape's mode written: " + out);
		XmlIn r = StaxXml.in(new java.io.StringReader(out.toString())); r.nextTag();
		check(OShape.readXML(r, cd).blendMode == BlendModes.MULTIPLY, "and read back");
		cd.shapeList.remove(glow); cd.shapeList.remove(under); SpriteLayer.delete(dot);
	}
	static boolean near(int argb, int rgb, int d) {
		for (int k = 0; k < 24; k += 8) if (Math.abs(((argb >> k) & 0xFF) - ((rgb >> k) & 0xFF)) > d) return false;
		return true;
	}

	static java.awt.image.BufferedImage render(OStack st) {
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(st.width, st.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		CardRenderer.screen(new Java2DGfx(img), st);
		return img;
	}
	/** a card-sized transparent PNG with one rectangle of a colour */
	static void write(java.io.File folder, String name, int x, int y, int w, int h, int argb) throws Exception {
		OStack st = HZ.stack();
		java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(st.width, st.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int yy = y; yy < y + h; yy++) for (int xx = x; xx < x + w; xx++) b.setRGB(xx, yy, argb);
		javax.imageio.ImageIO.write(b, "png", new java.io.File(folder, name));
	}
	static String hex(int v) { return Integer.toHexString(v); }
}
