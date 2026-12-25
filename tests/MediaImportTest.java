import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** File icons survive staging, moving/deleting originals, .hzb/Web export and the WASM renderer. */
public class MediaImportTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-media-import");
		Path folder = dir.resolve("Images.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		TTalk.lockErrorDialogs = true;
		Rsrc work = stack.rsrc.workingCopy(Files.createDirectory(dir.resolve("staging")).toFile());
		BufferedImage original = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) original.setRGB(x, y, x < 32 ? 0xFFFF0000 : 0x800000FF);
		File png = dir.resolve("画像.png").toFile();
		ImageIO.write(original, "png", png);
		byte[] originalBytes = Files.readAllBytes(png.toPath());
		// A colour icon takes precedence over ICON, including one in a stack in use.
		OStack using = new OStack(null);
		using.file = dir.resolve("_stack.xml").toFile();
		using.rsrc = new Rsrc(using);
		using.rsrc.addResource(12000, "cicn", "existing colour", "colour.data");
		stack.usingStacks.add(using);
		Files.write(folder.resolve("ICON_12001.png"), new byte[]{1, 2, 3});
		work.addResource(12002, "ICON", "renumbered", "ICON_12001-2.png");
		stack.changed = false;
		int id = MediaImport.addIcon(work, png, 12000);
		check(id == 12001, "avoid colour icon in a stack in use");
		String name = work.getFileName1(id, "ICON");
		check(!name.equals("ICON_12001.png") && !name.equals("ICON_12001-2.png"), "preserve unregistered and renumbered files");
		check(!new File(folder.toFile(), name).exists() && work.dirty && !stack.changed, "staged until commit");
		check(Arrays.equals(originalBytes, Files.readAllBytes(png.toPath())), "original untouched");
		HzImage decoded = PngDecoder.decode(Files.readAllBytes(new File(work.getFilePathAll(id, "ICON")).toPath()));
		check(decoded != null && decoded.width == 64 && decoded.height == 32 && decoded.argb[40] == 0x800000FF, "WASM PNG decoder preserves size and alpha");

		BufferedImage rgb = new BufferedImage(64, 32, BufferedImage.TYPE_INT_RGB);
		java.awt.Graphics2D graphics = rgb.createGraphics();
		graphics.drawImage(original, 0, 0, null); graphics.dispose();
		for (String format : new String[]{"jpg", "gif", "bmp", "tiff"}) {
			File input = dir.resolve("photo." + format).toFile();
			check(ImageIO.write(rgb, format, input), "write fixture " + format);
			int imported = MediaImport.addIcon(work, input, 12100);
			byte[] bytes = Files.readAllBytes(new File(work.getFilePathAll(imported, "ICON")).toPath());
			check(work.getFileName1(imported, "ICON").endsWith(".png") && PngDecoder.decode(bytes) != null, format + " converted to browser-readable PNG");
			Files.delete(input.toPath());
		}
		File invalid = dir.resolve("broken.png").toFile();
		Files.write(invalid.toPath(), new byte[]{0, 1, 2});
		int count = work.rsrcIdMap.size();
		try { MediaImport.addIcon(work, invalid, 13000); throw new AssertionError("invalid image accepted"); }
		catch (java.io.IOException expected) { }
		check(work.rsrcIdMap.size() == count, "failed import adds no resource");
		// Encoded media storage does not reinterpret MP3/movie bytes as an image or a HyperCard sound.
		byte[] encoded = new byte[]{'I', 'D', '3', 0, 1, 2, 3};
		File mp3 = dir.resolve("音声.mp3").toFile();
		Files.write(mp3.toPath(), encoded);
		int audio = MediaImport.addFile(work, mp3, "TEST", 14000);
		String audioName = work.getFileName1(audio, "TEST");
		check(Arrays.equals(encoded, Files.readAllBytes(new File(work.getFilePathAll(audio, "TEST")).toPath())), "encoded bytes preserved");
		stack.rsrc.commit(work);
		stack.usingStacks.remove(using);
		Files.delete(png.toPath()); Files.delete(mp3.toPath());
		check(Arrays.equals(new byte[]{1, 2, 3}, Files.readAllBytes(folder.resolve("ICON_12001.png"))), "pre-existing file not overwritten");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OButton button = stack.curCard.btnList.get(0);
		button.setIcon(id);
		button.style = 1; button.showName = false; button.scaleIcon = true; button.setIconAspect(true);
		button.left = 100; button.top = 100; button.width = 40; button.height = 40;
		check(button.iconURI == null, "portable resource ID, no machine URI");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		File player = Files.createDirectory(dir.resolve("player")).toFile();
		for (String file : WebExport.PLAYER_FILES) Files.writeString(new File(player, file).toPath(), "<html lang=\"en\">test player</html>");
		File out = dir.resolve("web").toFile();
		WebExport.export(stack, player, out);
		File packed = new File(out, WebExport.stackFileName(stack));
		try (ZipFile zip = new ZipFile(packed)) {
			check(zip.getEntry(name) != null, "image packed in exported .hzb");
			check(Arrays.equals(encoded, zip.getInputStream(zip.getEntry(audioName)).readAllBytes()), "encoded media packed without conversion");
		}
		OStack reopened = new OStack(null); reopened.rsrc = new Rsrc(reopened); HZ.setStack(reopened);
		check(HeadlessStacks.open(reopened, packed.getPath(), false), "exported .hzb opens through the browser's StackSource");
		HzImage icon = HzImages.icon(reopened, id);
		check(icon != null && icon.width == 64 && icon.argb[40] == 0x800000FF, "embedded icon decodes after deleting source");
		CorePlayerTest.msg(sim, "go card id " + button.card.id);
		BufferedImage rendered = CoreScaledIconTest.render(reopened);
		check(rendered.getRGB(105, 120) == 0xFFFF0000, "exported icon rendered at scaled position by WASM CardRenderer");
		System.out.println("MediaImportTest OK");
	}
}
