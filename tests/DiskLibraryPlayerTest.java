import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * DiskLibrary 1.0 (SampleHyperCardStacks3) in the browser player (Nov 11 2026). Its index and file lists are locked fields
 * shown by "select line n of fld …" (its idle keeps the selection); a file's info is typed into a field its mouseUp unlocks
 * ("set lockText of me to false" then "click at the clickLoc"); Add Disk walks the chosen volume with the GetDir XFCN (68K).
 * In the player: the selection of a locked field was not drawn; click at opened the field without an insertion point, so the
 * keys went to the file list's selection and replaced file names (typing changed a locked field); GetVInfo/GetDir found no
 * "Macintosh HD" (a "/" root was named "/" off macOS), the player's startup disk folder inside it took the walk back to the
 * top for ever (a volume root's directory ID), and the player's unpacked copy of the stack was listed as the disk's files.
 */
public class DiskLibraryPlayerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String run(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put empty into gOut");
		CorePlayerTest.msg(sim, "put " + expr + " into gOut");
		return CorePlayerTest.global("gOut");
	}
	static void click(PlayerSim sim, int x, int y) {
		sim.mouseX = x; sim.mouseY = y; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, x, y, 0, 0, 0, 1});
		sim.turns(3);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, x, y, 0, 0, 0, 1});
		sim.turns(20);
	}
	/** the highlight's pixels in a band of the field, y to y+h */
	static int hilited(PlayerSim sim, OField f, int y, int h) {
		int n = 0;
		for (int yy = Math.max(0, y); yy < y + h && yy < sim.image.getHeight(); yy++)
			for (int x = f.left; x < f.left + f.width - 16 && x < sim.image.getWidth(); x++) if (sim.image.getRGB(x, yy) == CardRenderer.HIGHLIGHT) n++;
		return n;
	}
	static void type(PlayerSim sim, String s) { for (char c : s.toCharArray()) sim.key(0, c); sim.turns(10); }

	public static void main(String[] args) throws Exception {
		fileManager();
		Path dir = Files.createTempDirectory("hzdisklib");
		Path stack = dir.resolve("DiskLibrary.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString(), "en");
		TTalk.lockErrorDialogs = true;
		OCard card = HZ.stack().curCard;
		HZ.stack().setScript("on errorDialog e\nglobal gErr\nput e into gErr\nend errorDialog");
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");
		OField list = null;
		for (OField f : card.fldList) if ("Log".equals(f.name)) list = f;
		check(list != null, "the Probe card has its Log field");
		CorePlayerTest.msg(sim, "set lockText of cd fld \"Log\" to true");
		CorePlayerTest.msg(sim, "set dontWrap of cd fld \"Log\" to true");
		CorePlayerTest.msg(sim, "put \"Doc 1\" & return & \"Doc 2\" & return & \"Doc 3\" into cd fld \"Log\"");
		list.setScript("on mouseUp\nglobal gLine\nput word 2 of the clickLine into gLine\nselect line gLine of me\nend mouseUp");

		// the info field: locked until its mouseUp unlocks it and clicks into it (DiskLibrary's FInfo)
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField info = card.fldList.get(card.fldList.size() - 1);
		CorePlayerTest.msg(sim, "set the rect of last cd fld to 300,200,460,240");
		CorePlayerTest.msg(sim, "set lockText of last cd fld to true");
		info.setScript("on mouseUp\nset lockText of me to false\nclick at the clickLoc\nend mouseUp\n"
			+ "on returnInField\nglobal gSaved\nput me into gSaved\nset lockText of me to true\nend returnInField");

		// the info field: its mouseUp unlocks it and clicks into it - the insertion point is there and the keys go into it (it
		// opened without one, and the keys went nowhere)
		click(sim, 380, 220);
		check(!info.enabled && TTalk.openField == info, "click at opened the unlocked field");
		check(HZ.clickField == info, "the selection is the info field's");
		type(sim, "five");
		check(info.getText().equals("five"), "typed into the info field: [" + info.getText() + "]");
		sim.key(13, 13);
		sim.turns(20);
		check(CorePlayerTest.global("gSaved").equals("five"), "Return: returnInField with the typed text: " + CorePlayerTest.global("gSaved"));

		// a click on line 2 of the locked list: selected by its mouseUp, and drawn so (HC hilites a locked field's selection)
		int lx = list.left + 8, ly2 = list.top + 2 + list.lineHeight() + list.lineHeight() / 2;
		sim.turns(5);
		int before = hilited(sim, list, list.top, list.height);
		click(sim, lx, ly2);
		check(CorePlayerTest.global("gLine").equals("2"), "the clicked line: " + CorePlayerTest.global("gLine"));
		sim.turns(5);
		int after = hilited(sim, list, list.top, list.height);
		check(after > 20 && before == 0, "the selected line of the locked field is hilited: " + before + " -> " + after);

		// typing now, the info field still the open one: nothing goes into the locked list (HyperCard's keyDown inserted at
		// the selection select gave it: DiskLibrary's file names were replaced), nor into the info field
		type(sim, "ZZ");
		check(list.getText().equals("Doc 1\nDoc 2\nDoc 3"), "typing with a locked field's selection: [" + list.getText() + "]");
		check(info.getText().equals("five"), "the info field is untouched: [" + info.getText() + "]");
		check(run(sim, "the selectedText").equals("Doc 2"), "the selection: " + run(sim, "the selectedText"));
		check(CorePlayerTest.global("gErr").isEmpty(), "no script error: " + CorePlayerTest.global("gErr"));
		System.out.println("DiskLibraryPlayerTest OK");
		System.exit(0);
	}

	/** The 68K File Manager's volumes as an external walks them */
	static void fileManager() throws Exception {
		// a "/" root is Macintosh HD (it was "/" off macOS: the browser player, Linux)
		List<File> volumes = new ArrayList<>(); List<String> names = new ArrayList<>();
		FileSystem68k.namingVolumes(volumes, names);
		if (File.separatorChar == '/') {
			int i = names.indexOf("Macintosh HD");
			check(i >= 0 && volumes.get(i).getPath().equals("/"), "the root is Macintosh HD: " + names + " " + volumes);
		}

		// a folder that is another volume's root is not listed in its enclosing volume (its directory ID is 2, its own root's:
		// walking into it went back to the top of the enclosing volume, DiskLibrary's GetDir until its stack ran over)
		Path top = Files.createTempDirectory("hzvolumes").toRealPath();
		File outer = top.toFile(), inner = new File(outer, "Boot Volume"), plain = new File(outer, "Folder");
		inner.mkdirs(); plain.mkdirs();
		Files.writeString(new File(inner, "a.txt").toPath(), "a");
		Files.writeString(new File(plain, "b.txt").toPath(), "b");
		FileManager68k fm = new FileManager68k(null, StackTextEncoding.ROMAN, List.of(outer, inner), List.of("Outer", "HyperZebra HD"));
		java.lang.reflect.Method entries = FileManager68k.class.getDeclaredMethod("volumeEntries", File.class);
		entries.setAccessible(true);
		File[] listed = (File[]) entries.invoke(fm, outer);
		List<String> listedNames = new ArrayList<>();
		for (File f : listed) listedNames.add(f.getName());
		check(listedNames.equals(List.of("Folder")) , "the outer volume lists its folder, not the inner volume: " + listedNames);
		check(((File[]) entries.invoke(fm, inner)).length == 1, "the inner volume lists its own file");

		// the 68K player's unpacked copy of a packed stack (_unpacked/X.hzb beside X.hzb) is not on the disk; another folder of
		// that name is
		File stacks = new File(outer, "stacks"), unpacked = new File(stacks, "_unpacked");
		new File(unpacked, "X.hzb").mkdirs();
		Files.writeString(new File(stacks, "X.hzb").toPath(), "zip");
		check(FileManager68k.hiddenFromCatalog(unpacked), "the player's _unpacked folder stays out of folder walks");
		File own = new File(outer, "mine/_unpacked");
		new File(own, "notes").mkdirs();
		check(!FileManager68k.hiddenFromCatalog(own), "a folder of the user's named _unpacked is listed");
	}
}
