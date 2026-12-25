import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Textures and specular from scripts (3D-BASIC-SPEC-ja.md 0.3): the texture of a model as a checker, a picture file, image
 * data (url binfile, textureFromImageData3D), kept once under assets/3d; textureSmooth and textureRepeat; a material3D slot's
 * own texture and "none" over a file's; specular strength,shininess; the errors; saved and opened again.
 */
public class Texture3DTest {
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
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("answer:") || sim.posts.get(i).toLowerCase().contains("error")) return sim.posts.get(i);
		return null;
	}
	private static int pixel(PlayerSim sim, String point) {
		String[] xy = fn(sim, "screenLoc3D(" + point + ")").split(",");
		for (OShape s : HZ.stack().curCard.shapeList) if (s.scene3d != null)
			return s.scene3d.picture(s.width, s.height).getRGB(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
		throw new AssertionError("no scene");
	}
	private static long pictures(Path folder) throws Exception {
		Path a = folder.resolve("assets/3d");
		if (!Files.isDirectory(a)) return 0;
		try (var s = Files.list(a)) { return s.filter(p -> p.toString().endsWith(".png")).count(); }
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-texture3d");
		// a 2 x 2 picture: green at the top left, the rest white
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, 0xff00ff00); img.setRGB(1, 0, 0xffffffff); img.setRGB(0, 1, 0xffffffff); img.setRGB(1, 1, 0xffffffff);
		Path png = dir.resolve("green.png");
		javax.imageio.ImageIO.write(img, "png", png.toFile());

		Path folder = dir.resolve("Textures.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "set the rect of scene3D \"Stage\" to 0,0,320,240");
		msg(sim, "set the position of camera3D 1 to 0,0,4");
		msg(sim, "set the rotation of camera3D 1 to 0,0,0");
		msg(sim, "create model3D \"Crate\"");
		msg(sim, "set the primitive of model3D \"Crate\" to \"box 1,1,0.05\"");
		msg(sim, "set the unlit of model3D \"Crate\" to true");
		msg(sim, "set the color of model3D \"Crate\" to 255,255,255");

		// a checker: red top left, blue beside it
		msg(sim, "set the texture of model3D \"Crate\" to \"checker 4, 2, 255,0,0, 0,0,255\"");
		check(fn(sim, "the texture of model3D \"Crate\"").equals("checker 4,2,255,0,0,0,0,255"), "the checker as it is kept: " + fn(sim, "the texture of model3D \"Crate\""));
		msg(sim, "set the textureSmooth of model3D \"Crate\" to false");
		int tl = pixel(sim, "-0.5,0.5,0.05"), tr = pixel(sim, "0.5,0.5,0.05");
		check((tl >> 16 & 255) > 200 && (tl & 255) < 40 && (tr & 255) > 200 && (tr >> 16 & 255) < 40, "the checker drawn: " + Integer.toHexString(tl) + " " + Integer.toHexString(tr));
		check(fn(sim, "the textureSmooth of model3D \"Crate\"").equals("false") && fn(sim, "the textureRepeat of model3D \"Crate\"").equals("true"), "smooth and repeat");

		// a picture file: kept in the stack once
		msg(sim, "set the texture of model3D \"Crate\" to \"" + png + "\"");
		String asset = fn(sim, "the texture of model3D \"Crate\"");
		check(asset.matches("assets/3d/[0-9a-f]{64}\\.png") && Files.isRegularFile(folder.resolve(asset)), "the picture is kept in the stack: " + asset);
		int g = pixel(sim, "-0.5,0.5,0.05");
		check((g >> 8 & 255) > 200 && (g >> 16 & 255) < 40, "the picture drawn (green top left): " + Integer.toHexString(g));
		msg(sim, "create model3D \"Other\"");
		msg(sim, "set the position of model3D \"Other\" to 0,-3,0");
		ONode3D other = null;
		for (OShape sh : stack.curCard.shapeList) if (sh.scene3d != null) other = sh.scene3d.find(ONode3D.MODEL, "Other", false);
		other.setProperty("texture", TalkBinary.string(Files.readAllBytes(png))); // (image data, as url "binfile:…" gives it)
		check(fn(sim, "the texture of model3D \"Other\"").equals(asset) && pictures(folder) == 1, "image data of the same picture: the same file, once");
		// imageData: four bytes a pixel (unused, red, green, blue)
		msg(sim, "put numToByte(0) & numToByte(255) & numToByte(255) & numToByte(0) into d");
		msg(sim, "set the texture of model3D \"Other\" to textureFromImageData3D(d, 1, 1)");
		check(pictures(folder) == 2, "imageData made into a picture in the stack");
		String e = error(sim, "put textureFromImageData3D(d, 2, 2) into x");
		check(e != null, "imageData shorter than the size: " + e);
		e = error(sim, "set the texture of model3D \"Other\" to \"checker 4,9,0,0,0,1,1,1\"");
		check(e != null, "a checker with more squares than pixels: " + e);
		e = error(sim, "set the texture of model3D \"Other\" to \"nothing here\"");
		check(e != null, "not a picture, file or checker: " + e);
		msg(sim, "set the texture of model3D \"Other\" to empty");
		check(fn(sim, "the texture of model3D \"Other\"").isEmpty(), "empty: no texture");

		// a primitive's own material: its texture's transparent pixels as holes
		msg(sim, "set the cutout of model3D \"Other\" to true");
		check(fn(sim, "the cutout of model3D \"Other\"").equals("true"), "cutout on a primitive's own material");
		msg(sim, "set the cutout of model3D \"Other\" to false");

		// specular
		msg(sim, "set the specular of model3D \"Crate\" to 0.8,120");
		check(fn(sim, "the specular of model3D \"Crate\"").equals("0.8,120"), "specular strength,shininess");
		msg(sim, "set the specular of model3D \"Other\" to 0.5");
		check(fn(sim, "the specular of model3D \"Other\"").equals("0.5,32"), "the shininess left as it was");
		msg(sim, "set the specular of model3D \"Other\" to none");
		check(fn(sim, "the specular of model3D \"Other\"").isEmpty(), "none: the metallic-roughness highlight");

		// a model file's slot: its own texture, and none
		GltfTest.Made made = GltfTest.model(null, null);
		Path glb = dir.resolve("thing.glb");
		Files.write(glb, GltfTest.glb(made.json, made.bin));
		msg(sim, "create model3D \"Thing\" from file \"" + glb + "\"");
		check(fn(sim, "the textured of material3D 1 of model3D \"Thing\"").equals("true"), "the file's slot 1 has its own texture");
		msg(sim, "set the texture of material3D 1 of model3D \"Thing\" to none");
		check(fn(sim, "the textured of material3D 1 of model3D \"Thing\"").equals("false"), "none over the file's");
		msg(sim, "set the texture of material3D 2 of model3D \"Thing\" to \"checker 8,2,0,0,0,255,255,255\"");
		check(fn(sim, "the textured of material3D 2 of model3D \"Thing\"").equals("true"), "a checker on slot 2");
		msg(sim, "set the textureRepeat of material3D 2 of model3D \"Thing\" to false");
		msg(sim, "set the texture of material3D 1 of model3D \"Thing\" to empty");
		check(fn(sim, "the textured of material3D 1 of model3D \"Thing\"").equals("true"), "empty takes the change back");

		// saved and opened again
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + cardId);
		check(fn(sim, "the texture of model3D \"Crate\"").equals(asset) && fn(sim, "the textureSmooth of model3D \"Crate\"").equals("false"), "the texture and its flags come back");
		check(fn(sim, "the specular of model3D \"Crate\"").equals("0.8,120"), "the specular comes back");
		check(fn(sim, "the texture of material3D 2 of model3D \"Thing\"").startsWith("checker") && fn(sim, "the textureRepeat of material3D 2 of model3D \"Thing\"").equals("false"), "the slot's texture comes back");
		g = pixel(sim, "-0.5,0.5,0.05");
		check((g >> 8 & 255) > 150, "drawn from the stack's copy: " + Integer.toHexString(g));
		System.out.println("Texture3DTest ok");
	}
}
