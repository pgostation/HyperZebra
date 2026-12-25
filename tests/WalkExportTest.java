/**
 * The 2D way finding for OpenXTalk (WalkExport, PATHFINDING-2D-SPEC-ja.md §8): the walk2D and stop walk2D lines made comments -
 * at the start, after then and else, one that goes on in the next line - and what stays as it was; cellPath and cellReach put
 * into the stack's script once, when a script asks for them. The cells they give in OpenXTalk itself: tools/oxt-export/walk2d-check.sh.
 */
public class WalkExportTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void line(String hz, String oxt, int walks) {
		int[] n = new int[3];
		String now = WalkExport.rewrite(hz, n);
		check(now.equals(oxt), hz + "\n  became   " + now + "\n  expected " + oxt);
		check(n[0] == walks, "counted: " + hz + " " + n[0]);
	}

	public static void main(String[] args) throws Exception {
		String note = "-- (walk2D is not carried to OpenXTalk) ";
		line("  walk2D sprite \"Cat\" to 10,20 at speed 80 -- home", "  " + note + "walk2D sprite \"Cat\" to 10,20 at speed 80 -- home", 1);
		line("stop walk2D me", note + "stop walk2D me", 1);
		line("if x then walk2D me to p", "if x then get empty " + note + "walk2D me to p", 1);
		line("if x then walk2D me to p else beep", "if x then get empty else beep " + note + "walk2D me to p", 1);
		line("if x then walk2D me to p else stop walk2D me -- so", "if x then get empty else get empty -- so " + note + "walk2D me to p " + note + "stop walk2D me", 2);
		line("else walk2D me to sprite \"Hero\" within 20", "else get empty " + note + "walk2D me to sprite \"Hero\" within 20", 1);
		line("walk2D me ¬\n  to 5,6\nbeep", note + "walk2D me to 5,6\nbeep", 1);
		for (String same : new String[] {"-- walk2D me to 1,2", "put \"walk2D me\" into x", "stop music", "on walkEnd2D there", "set the walkSpeed of me to 50", "put walkPath2D(me, 1, 2) into p",
			"put cellPath(m, 0, 0, 3, 3) into p", "repeat while the walking of me", ""}) line(same, same, 0);

		OStack st = new OStack(null);
		OBackground bg = new OBackground(st);
		bg.id = 2;
		st.bgCacheList.add(bg);
		OCard cd = new OCard(st);
		cd.id = 3; cd.bgid = bg.id; cd.bg = bg;
		st.cdCacheList.add(cd);
		st.setScript("on openStack\n  beep\nend openStack");
		cd.setScript("on mouseUp\n  walk2D me to 1,2\n  put walkPoint2D(1,2) into p\nend mouseUp");
		int[] n = WalkExport.toScripts(st);
		check(n[0] == 1 && n[1] == 1 && n[2] == 0, "counts " + n[0] + " " + n[1] + " " + n[2]);
		check(!String.join("\n", st.scriptList).contains("function cellPath"), "no functions where none is asked for");
		check(cd.scriptList.get(1).equals("  " + note + "walk2D me to 1,2"), "the card's line: " + cd.scriptList.get(1));
		cd.setScript("on mouseUp\n  put cellReach(m, 1, 2, 3) into p\nend mouseUp");
		n = WalkExport.toScripts(st);
		String own = String.join("\n", st.scriptList);
		check(n[2] == 1 && own.startsWith("on openStack") && own.contains("\nfunction cellPath\n") && own.contains("\nfunction cellReach\n"), "the functions in the stack's script");
		// HyperCard's export says how many lines stop there (both cellPath functions' own names are no calls)
		cd.setScript("on mouseUp\n  walk2D me to 1,2\n  put walkPoint2D(1,2) into p\n  put cellReach(m, 1, 2, 3) into p\n  beep\nend mouseUp");
		check(WalkExport.lines(java.util.List.of(cd)) == 3 && String.join("\n", cd.scriptList).contains("\n  walk2D me to 1,2\n"), "the lines counted, left as they are: " + WalkExport.lines(java.util.List.of(cd)));
		System.out.println("WalkExportTest: OK");
		System.exit(0);
	}
}
