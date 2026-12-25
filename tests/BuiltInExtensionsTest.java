import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The built-in official extensions (Extensions.TIMELINE, Extensions.PIXELS; EXTENSIONS-ja.md) in the player's loop on the JVM
 * (PlayerSim): their words belong to them (forWord, mentionedIn) and their data marks a stack file (dataIn); on the desktop a
 * word declares the extension in a stack that lacks it; in the web player (declareOnUse off) an undeclared one's words are
 * errors naming it and its players do nothing (Timelines.NO_CARD / NO_STACK); a pixel effect has its program only with the
 * extension; Export for Web's WebExtensionSet installs only the ones given (WebAotBuild.extensionSet).
 */
public class BuiltInExtensionsTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** What the player said (dialogs and posts) while the line ran */
	private static String said(PlayerSim sim, String line) {
		int dialogs = sim.dialogs.size(), posts = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		return String.join("\n", sim.dialogs.subList(dialogs, sim.dialogs.size())) + "\n" + String.join("\n", sim.posts.subList(posts, sim.posts.size()));
	}

	public static void main(String[] args) throws Exception {
		// ---- the words and the data
		check(Extensions.forWord("imageToArray") == Extensions.PIXELS && Extensions.forWord("screenFilter") == Extensions.PIXELS, "pixel words");
		check(Extensions.forWord("animation") == Extensions.TIMELINE && Extensions.forWord("animationLoc") == Extensions.TIMELINE, "timeline words");
		check(Extensions.forWord("rayCastBody2D") == Extensions.BOX2D && Extensions.forWord("put") == null, "other words");
		check(Extensions.mentionedIn("on mouseUp\n  animation play \"intro\"\nend mouseUp").equals(java.util.Set.of(Extensions.TIMELINE)), "animation play mentions Timelines");
		check(Extensions.mentionedIn("-- an animation of the logo").isEmpty(), "the word animation alone is not the command");
		check(Extensions.mentionedIn("import overlay from px at 0,0").contains(Extensions.PIXELS), "import overlay mentions Pixel Editing");
		check(Extensions.mentionedIn("import paint from px").contains(Extensions.PIXELS), "import paint from an array mentions Pixel Editing");
		check(!Extensions.mentionedIn("import paint from file \"a.png\"").contains(Extensions.PIXELS), "import paint from file is HyperCard's");
		check(Extensions.dataIn("<stack><shows><show name=\"a\"/></shows></stack>").contains(Extensions.TIMELINE), "shows are Timelines data");
		check(Extensions.dataIn("<stack><pixelEffects><pixelEffect/></pixelEffects></stack>").equals(java.util.Set.of(Extensions.PIXELS)), "pixel effects are Pixel Editing data");
		check(Extensions.has(Extensions.TIMELINE) && Extensions.has(Extensions.PIXELS), "a JVM run has the built-in ones");

		Path root = Files.createTempDirectory("hz-builtin-ext"), folder = root.resolve("Extensions.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		check(!Extensions.declares(stack, Extensions.PIXELS) && !Extensions.declares(stack, Extensions.TIMELINE), "the test stack declares neither");

		// ---- the desktop: a use declares it
		String out = said(sim, "set the screenFilter to empty");
		check(Extensions.declares(stack, Extensions.PIXELS), "a pixel word declares Pixel Editing: " + stack.extensions + " " + out);
		check(Extensions.enabled(stack, Extensions.TIMELINE), "the desktop plays an undeclared stack's timelines");
		check(Timelines.card(stack) instanceof TimelinePlayer, "the desktop's card player is the extension's");

		// ---- the web player: undeclared ones are refused and do nothing
		Extensions.declareOnUse = false;
		try {
			Extensions.declare(stack, Extensions.PIXELS, false);
			out = said(sim, "set the screenFilter to empty");
			check(out.contains(Extensions.PIXELS.shownName()), "undeclared in the web player: an error naming Pixel Editing: " + out);
			out = said(sim, "animation play \"none\"");
			check(out.contains(Extensions.TIMELINE.shownName()), "undeclared in the web player: an error naming Animation & Timelines: " + out);
			check(!Extensions.enabled(stack, Extensions.TIMELINE), "undeclared: not enabled");
			check(Timelines.card(stack) == Timelines.NO_CARD && Timelines.stack(stack) == Timelines.NO_STACK, "undeclared: players that do nothing");
			Extensions.declare(stack, Extensions.TIMELINE, true);
			check(Timelines.card(stack) instanceof TimelinePlayer && Timelines.stack(stack) instanceof ShowPlayer, "declared: the extension's players");
			out = said(sim, "animation play \"none\"");
			check(!out.contains(Extensions.TIMELINE.shownName()) && !out.isBlank(), "declared: the command runs (no such timeline): " + out);
			// a newer version than this HyperZebra speaks
			stack.extensions = List.of("timeline/9");
			out = said(sim, "animation play \"none\"");
			check(out.contains("9"), "a newer version is refused: " + out);
		} finally {
			Extensions.declareOnUse = true;
		}

		// ---- a pixel effect has its program with the extension; its text is kept
		PixelEffects.Definition def = PixelEffects.Definition.compile("Gray", false, "put (r + g + b) / 3 into r");
		check(def.script() != null && def.source().startsWith("put"), "a pixel effect's program: " + def);

		// ---- the web player's set of built-in extensions, as Export for Web makes it
		byte[] onlyTimeline = WebAotBuild.extensionSet(List.of(Extensions.TIMELINE));
		String text = new String(onlyTimeline, java.nio.charset.StandardCharsets.ISO_8859_1);
		check(text.contains("TimelineExtension") && !text.contains("PixelExtension") && text.contains("chooseBuiltIns"), "WebExtensionSet installs only Timelines");
		Class<?> set = new ClassLoader(BuiltInExtensionsTest.class.getClassLoader()) {
			Class<?> define() { return defineClass(WebAotBuild.EXTENSION_SET, onlyTimeline, 0, onlyTimeline.length); }
		}.define();
		check(java.lang.reflect.Modifier.isStatic(set.getDeclaredMethod("install").getModifiers()), "WebExtensionSet.install() is a static method");
		check(!new String(WebAotBuild.extensionSet(List.of()), java.nio.charset.StandardCharsets.ISO_8859_1).contains("Extension\u0001"), "an empty set installs none");

		System.out.println("BuiltInExtensionsTest: OK");
		System.exit(0);
	}
}
