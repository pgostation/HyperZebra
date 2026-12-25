import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Relative/absolute links, moving a stack and its files, and portable Web export without changing the source. */
public class MediaLinkTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-media-link");
		Path folder = dir.resolve("Linked.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		TTalk.lockErrorDialogs = true;
		BufferedImage picture = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) picture.setRGB(x, y, x < 32 ? 0xFFFF0000 : 0x800000FF);
		Path source = dir.resolve("写真 & # 100%.png");
		ImageIO.write(picture, "png", source.toFile());
		URI relative = MediaFiles.reference(source.getFileName().toString());
		check(!relative.isAbsolute() && relative.getFragment() == null && relative.getPath().equals(source.getFileName().toString()), "raw filenames escaped as a path, not a fragment/percent escape");
		check(MediaFiles.localFile(stack, relative).equals(source.toFile()), "relative path beside stack");
		check(MediaFiles.reference(stack, source.toFile()).equals(relative), "browse beside the stack chooses a relative path");
		Path outside = Files.createTempDirectory("hz-outside-link").resolve("outside.png");
		ImageIO.write(picture, "png", outside.toFile());
		check(MediaFiles.reference(stack, outside.toFile()).isAbsolute(), "browse outside keeps an absolute file path");
		check(MediaFiles.localFile(stack, MediaFiles.reference(outside.toString())).equals(outside.toFile()), "absolute raw path");
		// A packed .hzb's work folder is not the base for linked files.
		Path packedPath = dir.resolve("Packed.hzb");
		File work = StackBundle.create(packedPath.toFile());
		OStack packedOwner = new OStack(null); packedOwner.file = new File(work, "_stack.xml");
		check(MediaFiles.localFile(packedOwner, relative).getCanonicalFile().equals(source.toFile().getCanonicalFile()), "packed stack resolves from the .hzb location");

		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OButton button = newButton(sim, stack);
		button.setIconURI(relative);
		button.style = 1; button.showName = false; button.scaleIcon = true;
		button.left = 100; button.top = 100; button.width = 40; button.height = 40;
		OButton duplicate = newButton(sim, stack); duplicate.setIconURI(source.toUri()); duplicate.setVisible(false);
		OButton missing = newButton(sim, stack); missing.setIconURI(MediaFiles.reference("missing.png")); missing.setVisible(false);
		// Preserve a resource whose ID happens to be the exporter's first choice.
		ImageIO.write(picture, "png", folder.resolve("existing.png").toFile());
		stack.rsrc.addResource(16000, "cicn", "existing", "existing.png");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		check(stack.saveXML.saveStackNow(), "source saved");
		byte[] originalXml = Files.readAllBytes(stack.file.toPath());
		int count = stack.rsrc.rsrcIdMap.size();
		File player = Files.createDirectory(dir.resolve("player")).toFile();
		for (String file : WebExport.PLAYER_FILES) Files.writeString(new File(player, file).toPath(), "<html lang=\"en\">test</html>");
		File out = dir.resolve("web").toFile();
		List<String> notes = WebExport.export(stack, player, out);
		check(notes.stream().anyMatch(n -> n.contains("missing.png")), "missing link reported");
		check(button.iconURI.equals(relative) && stack.rsrc.rsrcIdMap.size() == count
			&& java.util.Arrays.equals(originalXml, Files.readAllBytes(stack.file.toPath())), "export leaves source references, XML, resources intact");
		File exported = new File(out, WebExport.stackFileName(stack));
		try (ZipFile zip = new ZipFile(exported)) {
			String xml = new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), StandardCharsets.UTF_8);
			check(!xml.contains("missing.png") && !xml.contains("100%") && !xml.contains("file:"), "export replaces file paths with embedded references");
		}
		Files.delete(source); Files.delete(outside);
		OStack reopened = new OStack(null); reopened.rsrc = new Rsrc(reopened); HZ.setStack(reopened);
		check(HeadlessStacks.open(reopened, exported.toString(), false), "exported stack opens in WASM core");
		CorePlayerTest.msg(sim, "go card id " + button.card.id);
		OButton exportedButton = reopened.curCard.GetBtnbyId(button.id);
		OButton exportedDuplicate = reopened.curCard.GetBtnbyId(duplicate.id);
		OButton exportedMissing = reopened.curCard.GetBtnbyId(missing.id);
		check(exportedButton.icon > 16000 && exportedButton.iconURI == null, "link exported as a fresh resource ID without overriding cicn");
		check(exportedDuplicate.icon == exportedButton.icon, "same file copied once even with relative and absolute references");
		check(exportedMissing.icon == 0 && exportedMissing.iconURI == null, "missing link is empty in web copy");
		HzImage image = HzImages.icon(reopened, exportedButton.icon);
		check(image != null && image.argb[40] == 0x800000FF, "exported alpha survives removal of original");
		check(CoreScaledIconTest.render(reopened).getRGB(105, 120) == 0xFFFF0000, "exported linked image renders in WASM core");

		// Move the source stack together with its file, then reopen the unchanged relative URI.
		ImageIO.write(picture, "png", source.toFile());
		Path moved = Files.createDirectory(dir.resolve("moved"));
		Files.move(folder, moved.resolve("Linked.hzb")); Files.move(source, moved.resolve(source.getFileName()));
		OStack movedStack = new OStack(null); movedStack.rsrc = new Rsrc(movedStack); HZ.setStack(movedStack);
		check(HeadlessStacks.open(movedStack, moved.resolve("Linked.hzb").toString(), false), "moved original stack opens");
		CorePlayerTest.msg(sim, "go card id " + button.card.id);
		URI kept = movedStack.curCard.GetBtnbyId(button.id).iconURI;
		check(relative.equals(kept) && MediaFiles.readPicture(MediaFiles.localFile(movedStack, kept)).getWidth() == 64, "relative link survives save, reopen and move");
		System.out.println("MediaLinkTest OK");
	}

	static OButton newButton(PlayerSim sim, OStack stack) throws Exception {
		CorePlayerTest.msg(sim, "doMenu \"New Button\""); CorePlayerTest.msg(sim, "choose browse tool");
		return stack.curCard.btnList.get(stack.curCard.btnList.size() - 1);
	}
}
