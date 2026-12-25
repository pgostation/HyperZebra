import java.nio.file.Files;
import java.nio.file.Path;

/**
 * How the stack is shown in space (REALITYKIT-SPEC-ja.md §3): spaceStyles3D, defaultSpaceStyle3D and volumeSize3D of a stack
 * (checked, saved and read back), told to the host when they change; the spaceStyle3D: the card's ("window") until the host
 * says otherwise; set to a style not allowed or one the device can't show: no error, the result says why; one it can: asked
 * of the host; the host's change sends spaceStyleChanged3D to the card.
 */
public class SpaceStyleTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static boolean fails(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error")) return true;
		return false;
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	/** the host (the app's page) says what the device can show and what it shows */
	private static void shown(PlayerSim sim, String text) {
		sim.typed = text;
		sim.at(0, new int[]{PlayerHost.SPACE_STYLE, 0, 0, 0, 0, 0, text.length()});
		run(sim, 50_000_000L);
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-space");
		Path folder = dir.resolve("Space.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		stack.curCard.setScript(String.join("\n",
			"on spaceStyleChanged3D s", "  global gS", "  put s & \",\" after gS", "end spaceStyleChanged3D",
			"on trySpace s", "  global gR", "  set the spaceStyle3D to s", "  put the result into gR", "end trySpace"));
		CorePlayerTest.msg(sim, "put empty into gS");

		// the defaults: the card only
		check(fn(sim, "the spaceStyles3D of this stack").equals("window"), "default styles: " + fn(sim, "the spaceStyles3D of this stack"));
		check(fn(sim, "the defaultSpaceStyle3D of this stack").equals("window"), "default first");
		check(fn(sim, "the volumeSize3D of this stack").equals("1,1,1"), "default volume: " + fn(sim, "the volumeSize3D of this stack"));
		check(fn(sim, "the spaceStyle3D").equals("window"), "now: " + fn(sim, "the spaceStyle3D"));
		run(sim, 50_000_000L);
		check("window\nwindow\n1,1,1\n".equals(sim.spaceStylesTold), "told: " + sim.spaceStylesTold);

		// set: checked, plain, told again
		CorePlayerTest.msg(sim, "set the spaceStyles3D of this stack to \"Window, mixed ,full\"");
		CorePlayerTest.msg(sim, "set the defaultSpaceStyle3D of this stack to \"full\"");
		CorePlayerTest.msg(sim, "set the volumeSize3D of this stack to \"1.5,1,0.8\"");
		check(fn(sim, "the spaceStyles3D of this stack").equals("window,mixed,full"), "styles: " + fn(sim, "the spaceStyles3D of this stack"));
		check(fn(sim, "the defaultSpaceStyle3D of this stack").equals("full"), "first");
		check(fn(sim, "the volumeSize3D of this stack").equals("1.5,1,0.8"), "volume");
		check(fails(sim, "set the spaceStyles3D of this stack to \"window,room\""), "an unknown style refused");
		check(fails(sim, "set the volumeSize3D of this stack to \"big\""), "a volume that is no size refused");
		run(sim, 50_000_000L);
		check("window,mixed,full\nfull\n1.5,1,0.8\nset".equals(sim.spaceStylesTold), "told again: " + sim.spaceStylesTold);
		// a default not allowed: the first allowed
		CorePlayerTest.msg(sim, "set the defaultSpaceStyle3D of this stack to \"volume\"");
		check(fn(sim, "the defaultSpaceStyle3D of this stack").equals("window"), "a default not allowed: the first");
		CorePlayerTest.msg(sim, "set the defaultSpaceStyle3D of this stack to \"full\"");

		// the spaceStyle3D on a device that shows the card only: the result says why, nothing asked
		CorePlayerTest.msg(sim, "trySpace \"mixed\"");
		check(fn(sim, "gR").contains("can't show"), "device: " + fn(sim, "gR"));
		CorePlayerTest.msg(sim, "trySpace \"volume\"");
		check(fn(sim, "gR").contains("does not allow"), "not allowed: " + fn(sim, "gR"));
		check(sim.spaceRequests.isEmpty(), "nothing asked");
		// the Apple app on visionOS: asked; the app's change sends spaceStyleChanged3D
		shown(sim, "window,volume,mixed,progressive,full\nwindow");
		CorePlayerTest.msg(sim, "trySpace \"mixed\"");
		check(fn(sim, "gR").isEmpty() && sim.spaceRequests.equals(java.util.List.of("mixed")), "asked: " + sim.spaceRequests + " " + fn(sim, "gR"));
		check(fn(sim, "the spaceStyle3D").equals("window") && fn(sim, "gS").isEmpty(), "still the card until the app says");
		shown(sim, "\nmixed");
		check(fn(sim, "the spaceStyle3D").equals("mixed"), "now mixed");
		check(fn(sim, "gS").equals("mixed,"), "spaceStyleChanged3D: " + fn(sim, "gS"));
		shown(sim, "\nmixed");
		check(fn(sim, "gS").equals("mixed,"), "told once");
		shown(sim, "\nwindow");
		check(fn(sim, "gS").equals("mixed,window,"), "back: " + fn(sim, "gS"));
		check(!fails(sim, "spaceStyleChanged3D \"full\"") , "no handler: nothing (a quiet message)");
		// a card without a handler: the app's change must not stop the player (it was an unknown command that left TTalk.idle
		// false: the 3D stood still and nothing more ran as the space opened, 2026-12-04)
		CorePlayerTest.msg(sim, "go card 1");
		shown(sim, "\nfull");
		run(sim, 200_000_000L);
		check(TTalk.idle, "the player still runs after an unhandled spaceStyleChanged3D");
		check(fn(sim, "the spaceStyle3D").equals("full"), "and answers: " + fn(sim, "the spaceStyle3D"));

		// saved and read back
		check(XMLwrite.withoutAutosave(stack).saveStackNow(), "written");
		String xml = Files.readString(folder.resolve("_stack.xml"));
		check(xml.contains("<spaceStyles3D>window,mixed,full</spaceStyles3D>") && xml.contains("<defaultSpaceStyle3D>full</defaultSpaceStyle3D>")
			&& xml.contains("<volumeSize3D>1.5,1,0.8</volumeSize3D>"), "saved");
		PlayerSim again = PlayerSim.open(folder.toString());
		check(fn(again, "the spaceStyles3D of this stack").equals("window,mixed,full") && fn(again, "the volumeSize3D of this stack").equals("1.5,1,0.8"), "read back");
		// "Export for Apple Devices…" (AppleExport, §6): the bundle ID made of the name, and the template's project file with the
		// app's name, bundle ID and icon catalog put in
		check(AppleExport.suggestedBundleId("3D Feature Lab").equals("net.hyperzebra.stack.s3dfeaturelab"), "bundle id: " + AppleExport.suggestedBundleId("3D Feature Lab"));
		check(AppleExport.suggestedBundleId("日本語").equals("net.hyperzebra.stack.stack"), "bundle id of a name without letters");
		check(AppleExport.validBundleId("com.example.my-stack") && !AppleExport.validBundleId("mystack") && !AppleExport.validBundleId("com.example.my stack"), "valid ids");
		AppleExport.Settings set = new AppleExport.Settings();
		set.appName = "My \"Stack\""; set.bundleId = "com.example.mystack";
		Path pbx = Path.of("native/apple/HZPlayer.xcodeproj/project.pbxproj");
		if (Files.isRegularFile(pbx)) {
			String p = AppleExport.project(Files.readString(pbx), set, true);
			check(p.contains("HZ_DISPLAY_NAME = \"My \\\"Stack\\\"\";") && !p.contains("HZ_DISPLAY_NAME = HZPlayer;"), "name");
			check(p.contains("PRODUCT_BUNDLE_IDENTIFIER = com.example.mystack;") && !p.contains("net.hyperzebra.player"), "bundle id");
			check(p.split("ASSETCATALOG_COMPILER_APPICON_NAME = AppIcon;", -1).length == 3 && p.split("Assets.xcassets in Resources", -1).length == 3, "icon catalog");
		}
		Path catalog = dir.resolve("Assets.xcassets");
		check(AppleExport.writeIcons(stack, catalog) && Files.isRegularFile(catalog.resolve("AppIcon.appiconset/icon-1024.png"))
			&& Files.isRegularFile(catalog.resolve("AppIcon.solidimagestack/Front.solidimagestacklayer/Content.imageset/front.png")), "icons");
		System.out.println("SpaceStyleTest: ok");
		System.exit(0);
	}
}
