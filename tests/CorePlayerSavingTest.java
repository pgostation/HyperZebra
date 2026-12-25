import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The browser player keeps a stack's changes (PlayerSaving, PlayerSim as the page): a change is written about a second later
 * (the stack's _stack.xml, its storage name and the fingerprint of the one it was given); opened again with what was kept,
 * the stack is as it was left; what was kept of another version of the stack (another fingerprint) is not used; a stack
 * that can't be modified keeps nothing until "save stack" with cantModify off (Mosslight RPG Engine's save slot); the page
 * asks for its changes when hidden (FLUSH); File > Save a Copy… gives an .hzb that opens with the changes. Opening a stack
 * is no change of it; of a stack open more than once (in use, gone to) the copy on the screen is written last, and a stack in
 * use is written before the stack using it is left.
 */
public class CorePlayerSavingTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String text(OStack st) { return st.curCard.fldList.get(0).getText(); }
	static void second(PlayerSim sim) { for (int i = 0; i < 30; i++) { sim.sleep(50_000_000L); sim.turns(1); } }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayersave");
		Path stack = dir.resolve("Keep.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		second(sim);
		check(sim.kept.isEmpty(), "opening a stack is no change of it (its resources read): " + sim.kept.size());
		String original = text(st);
		second(sim);
		check(sim.kept.isEmpty(), "nothing kept while nothing changed: " + sim.kept.size());

		// a change: kept about a second later
		CorePlayerTest.msg(sim, "put \"kept text\" into cd fld 1");
		check(text(st).equals("kept text"), "the change is made");
		second(sim);
		check(sim.kept.size() == 1, "the stack kept once: " + sim.kept.size());
		Object[] k = sim.kept.get(0);
		check(k[0].equals("Keep.hzb"), "under the stack's name: " + k[0]);
		String xml = new String((byte[]) k[2], java.nio.charset.StandardCharsets.UTF_8);
		check(xml.contains("kept text") && xml.contains("<stackfile>"), "its _stack.xml with the change");
		second(sim);
		check(sim.kept.size() == 1, "not kept again without a new change");

		// opened again with what was kept
		HeadlessStacks.saved.put((String) k[0], new HeadlessStacks.Saved((String) k[1], (byte[]) k[2]));
		PlayerSim again = PlayerSim.open(stack.toString());
		check(text(HZ.stack()).equals("kept text"), "opened again, the stack is as it was left: " + text(HZ.stack()));
		check(HeadlessStacks.originOf(HZ.stack()).restored, "it was read from what was kept");
		// what was kept of another version of the stack is not used (the copy open above written first: opening a stack writes
		// what an open copy of it has not, PlayerSaving.beforeOpen)
		OStack againStack = HZ.stack();
		CorePlayerTest.msg(again, "put \"of the copy before\" into cd fld 2");
		second(again);
		check(!StackXml.needsSave(againStack) && again.kept.size() > 0, "a player started anew keeps changes as the first one does: " + again.kept.size());
		HeadlessStacks.saved.put((String) k[0], new HeadlessStacks.Saved("1-0", (byte[]) k[2]));
		PlayerSim other = PlayerSim.open(stack.toString());
		check(text(HZ.stack()).equals(original), "another export starts afresh: " + text(HZ.stack()));
		second(other);
		other.kept.clear();
		HeadlessStacks.saved.clear();

		// can't modify: nothing kept, until the stack unlocks itself and saves (Mosslight RPG Engine's writeStack)
		OStack locked = HZ.stack();
		locked.cantModify = true;
		CorePlayerTest.msg(other, "put \"locked change\" into cd fld 1");
		second(other);
		check(other.kept.isEmpty(), "a stack that can't be modified keeps nothing by itself: " + other.kept.size());
		locked.cantModify = false;
		CorePlayerTest.msg(other, "save stack");
		check(other.kept.size() == 1 && new String((byte[]) other.kept.get(0)[2], java.nio.charset.StandardCharsets.UTF_8).contains("locked change"), "save stack keeps it now");

		// the page is hidden: kept at once
		CorePlayerTest.msg(other, "put \"before hiding\" into cd fld 1");
		other.events.add(new int[] {PlayerHost.FLUSH, 0, 0, 0, 0, 0, 0});
		other.turns(2);
		check(other.kept.size() == 2 && new String((byte[]) other.kept.get(1)[2], java.nio.charset.StandardCharsets.UTF_8).contains("before hiding"), "kept when the page is hidden");

		// copies of the stack opened before, still there, with changes of their own: the one on the screen is written last
		OStack[] copies = new OStack[6];
		for (int i = 0; i < copies.length; i++) {
			copies[i] = new OStack(null);
			copies[i].rsrc = new Rsrc(copies[i]);
			check(HeadlessStacks.open(copies[i], stack.toString(), true), "another copy opens");
			check(!StackXml.needsSave(copies[i]), "opened only, it has nothing to keep");
		}
		java.util.List<OStack> opened = HeadlessStacks.openedStacks();
		check(opened.subList(opened.size() - copies.length, opened.size()).equals(java.util.Arrays.asList(copies)), "the stacks in the order they were opened");
		CorePlayerTest.msg(other, "put \"on the screen\" into cd fld 1");
		for (OStack c : copies) c.changed = true;
		HZ.stack().changed = true; // (the autosave may have come within the message's turns)
		other.kept.clear();
		other.events.add(new int[] {PlayerHost.FLUSH, 0, 0, 0, 0, 0, 0});
		other.turns(2);
		check(other.kept.size() == copies.length + 1, "each copy with changes written: " + other.kept.size());
		check(new String((byte[]) other.kept.get(copies.length)[2], java.nio.charset.StandardCharsets.UTF_8).contains("on the screen"), "the one on the screen last");
		check(new String(HeadlessStacks.saved.get("Keep.hzb").xml, java.nio.charset.StandardCharsets.UTF_8).contains("on the screen"), "so it is what stays");

		// a large stack's autosave waits SPACING times its last write (here: as if it had taken a second)
		PlayerSaving.flush(other); // (what else is waiting is written first: this write's time is the one set below)
		int before = other.kept.size();
		PlayerSaving.lastWriteNanos = 1_000_000_000L;
		PlayerSaving.lastWriteEnd = other.nanoTime();
		CorePlayerTest.msg(other, "put \"spaced\" into cd fld 1");
		long set = other.nanoTime();
		while (other.nanoTime() - set < 15_000_000_000L) { other.sleep(50_000_000L); other.turns(1); }
		check(other.kept.size() == before, "not kept again within 20 times the last write's time: " + (other.kept.size() - before));
		while (other.nanoTime() - set < 25_000_000_000L) { other.sleep(50_000_000L); other.turns(1); }
		check(other.kept.size() == before + 1, "kept once that time has passed: " + (other.kept.size() - before));
		PlayerSaving.lastWriteNanos = 0;

		// File > Save a Copy…: an .hzb (mimetype first, stored) that opens with the change
		CorePlayerTest.msg(other, "doMenu \"Save a Copy…\"");
		check(other.downloads.size() == 1, "a copy offered for download: " + other.downloads.size());
		Object[] d = other.downloads.get(0);
		check(d[0].equals("Keep.hzb"), "named as the stack: " + d[0]);
		byte[] zip = (byte[]) d[1];
		check(new String(zip, 30, 8, java.nio.charset.StandardCharsets.US_ASCII).equals("mimetype"), "mimetype is the first entry");
		Path copy = dir.resolve("Copy.hzb");
		Files.write(copy, zip);
		StackSource src = StackSource.zip(zip, "Copy.hzb");
		check(new String(src.read("_stack.xml"), java.nio.charset.StandardCharsets.UTF_8).contains("spaced"), "the copy has the change");
		check(src.read("ICON_30001.png") != null || src.paths().iterator().hasNext(), "and the stack's other files");
		PlayerSim last = PlayerSim.open(copy.toString());
		check(text(HZ.stack()).equals("spaced"), "the copy opens with it: " + text(HZ.stack()));

		// a stack in use, changed and gone to at once (no idle turn between): read with what its copy in use had changed
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), dir.resolve("Library.hzb"));
		CorePlayerTest.msg(last, "start using stack \"Library\"");
		OStack library = null;
		for (OStack u : HZ.stack().usingStacks) if (HeadlessStacks.originOf(u) != null && HeadlessStacks.originOf(u).name.equals("Library.hzb")) library = u;
		check(library != null, "the library is in use");
		second(last);
		last.kept.clear();
		library.cdCacheList.get(0).fldList.get(0).setText("set by the library");
		library.cdCacheList.get(0).changed = true;
		CorePlayerTest.msg(last, "go stack \"Library\"");
		check(HeadlessStacks.originOf(HZ.stack()).name.equals("Library.hzb"), "gone to the library: " + HZ.stack().name);
		check(text(HZ.stack()).equals("set by the library"), "with what its copy in use had changed: " + text(HZ.stack()));
		second(last);
		check(new String(HeadlessStacks.saved.get("Library.hzb").xml, java.nio.charset.StandardCharsets.UTF_8).contains("set by the library"), "and it stays kept");
		// StackXml's UTF-8 writer: the bytes String.getBytes would give after XmlText.encodeControlChars, written in pieces
		for (String t : new String[] {"plain ascii", "日本語とemoji \uD83D\uDE00 end", "ctrl \u0001\u0007\u001F tab\tnl\ncr\r", "lone \uD83D x", "lone low \uDE00 y", "high at end \uD83D", "é\u00A0\u07FF\u0800\uFFFF"}) {
			StackXml.Utf8Out o = new StackXml.Utf8Out(4);
			for (int i = 0; i < t.length(); i += 3) o.write(t, i, Math.min(3, t.length() - i));
			byte[] want = XmlText.encodeControlChars(t).getBytes(java.nio.charset.StandardCharsets.UTF_8);
			check(java.util.Arrays.equals(o.toByteArray(), want), "UTF-8 of [" + t + "]");
		}
		System.out.println("CorePlayerSavingTest OK");
		System.exit(0);
	}
}
