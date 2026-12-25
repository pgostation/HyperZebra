import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The tools that look at a stack's dialogues as a whole (DIALOGUE-SPEC-ja.md §10): the table of what is said (DialogueMap.lines:
 * the numbers, a face, a voice, the [ ], lines that go on, readings left out or kept), where each goes on (a choice's =&gt;, start
 * dialogue in a ! line, through the author's handlers, one the stack has not, what starts them), the picture of it (no two
 * boxes over one another, from left to right, what a click opens), and what the IDE shows while one goes on (its line, what it
 * waits for, its variables, one of them changed). -Dout=&lt;path.png&gt; keeps the picture.
 */
public class DialogueFlowTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void same(Object want, Object got, String what) { check(want.equals(got), what + ": " + got + " (not " + want + ")"); }
	private static PlayerSim sim;

	private static final String CARD = String.join("\n",
		"on openCard",
		"  start dialogue \"shop\" with 120",
		"end openCard",
		"",
		"dialogue \"shop\" price",
		"  店主 (Smile): ｜林檎《りんご》は {price} 枚だ。 [voice \"Bell\"]",
		"  & よく熟れている。",
		"  choose",
		"    - 買う [enabled if price < 100]",
		"      店主: まいど。",
		"      => thanks",
		"    - 値切る [once]",
		"      ! put price - 30 into price",
		"      ! haggled",
		"    - やめる [cancel]",
		"      => outside",
		"  end choose",
		"  : 店の奥で時計が鳴った。",
		"  ! if gNight then start dialogue \"closing\"",
		"  => shop with price",
		"end dialogue",
		"",
		"dialogue \"thanks\"",
		"  ! wait 2 seconds",
		"  店主: また来な。",
		"end dialogue",
		"",
		"dialogue \"closing\"",
		"  : もう店じまいだ。",
		"end dialogue",
		"",
		"dialogue \"angry\"",
		"  店主 (Angry): 帰ってくれ。",
		"end dialogue",
		"",
		"dialogue \"no way back\"",
		"  : 戻れない。",
		"end dialogue",
		"",
		"on haggled",
		"  -- (through a handler of a handler)",
		"  if the hilite of me then exit haggled",
		"  else gettingAngry",
		"end haggled",
		"",
		"on gettingAngry",
		"  start dialogue \"angry\"",
		"end gettingAngry",
		"",
		"on holdBack why",
		"  start dialogue why",
		"end holdBack",
		"",
		"on arrowKey",
		"  holdBack \"no way back\"",
		"end arrowKey");

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-dialogue-flow");
		Path folder = dir.resolve("Flow.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard cd = HZ.stack().curCard;
		CorePlayerTest.msg(sim, "create dialogue window");
		cd.setScript(CARD);
		OStack st = HZ.stack();
		String stackScript = String.join("\n", st.scriptList);
		st.setScript(stackScript + "\ndialogue \"outside\"\n  : 風が強い。\n  => \"by the sea\"\nend dialogue");
		DialogueMap map = DialogueMap.of(st);
		same(6, map.entries.size(), "the dialogues of the card and of the stack");
		table(map);
		flow(map, cd, st);
		picture(map, cd);
		running();
		System.out.println("DialogueFlowTest OK");
		System.exit(0);
	}

	private static void table(DialogueMap map) {
		List<String> got = new ArrayList<>();
		for (DialogueMap.Line l : map.lines(false)) if (l.in().name().equals("shop"))
			got.add(l.number() + (l.choice() ? "-" : ":") + l.name() + "/" + l.face() + "/" + l.text().replace("\n", "|") + "/" + l.voice() + "/" + l.when() + "/" + (l.line() + 1));
		same(List.of("1:店主/Smile/林檎は {price} 枚だ。|よく熟れている。/Bell//6", "2-//買う//[enabled if price < 100]/9", "3:店主//まいど。///10",
			"4-//値切る//[once]/12", "5-//やめる//[cancel]/15", "6://店の奥で時計が鳴った。///18"), got, "the lines of the shop");
		same("｜林檎《りんご》は {price} 枚だ。\nよく熟れている。", map.lines(true).stream().filter(l -> l.in().name().equals("shop")).findFirst().get().text(), "with the readings");
	}

	private static DialogueMap.Entry entry(DialogueMap map, String name) {
		for (DialogueMap.Entry e : map.entries) if (e.name().equals(name)) return e;
		throw new AssertionError("no dialogue " + name);
	}
	private static String goes(DialogueMap.Entry e) {
		StringBuilder b = new StringBuilder();
		for (DialogueMap.Spot s : e.spots) {
			b.append(b.length() == 0 ? "" : "; ").append(s.line + 1).append(s.choice ? " -" + s.text : "");
			for (DialogueMap.Link l : s.links) b.append(" > ").append(l.name()).append(l.to() == null ? "?" : "").append(l.through() == null ? "" : " by " + l.through());
		}
		return b.toString();
	}
	private static void flow(DialogueMap map, OCard cd, OStack st) {
		same("9 -買う > thanks; 12 -値切る > angry by haggled; 15 -やめる > outside; 19 > closing; 20 > shop", goes(entry(map, "shop")), "where the shop goes on");
		same(st, entry(map, "outside").object, "one of the stack's");
		check(goes(entry(map, "outside")).endsWith(" > by the sea?"), "a name the stack has no dialogue of: " + goes(entry(map, "outside")));
		same("", goes(entry(map, "thanks")), "one that ends");
		same("on openCard", entry(map, "shop").starts.get(0).handler(), "what starts the shop");
		same(2, entry(map, "shop").starts.get(0).line() + 1, "and its line");
		same("on arrowKey", entry(map, "no way back").starts.get(0).handler(), "one whose name is given to a handler that starts it");
		check(entry(map, "thanks").starts.isEmpty(), "one only a dialogue goes to");
	}

	private static void picture(DialogueMap map, OCard cd) throws Exception {
		DialogueFlowWindow.View v = new DialogueFlowWindow.View();
		v.show(map, null);
		same(6, v.boxes.size(), "a box each");
		for (DialogueFlowWindow.Box a : v.boxes) for (DialogueFlowWindow.Box b : v.boxes) check(a == b || !a.at.intersects(b.at), a.title + " lies over " + b.title);
		DialogueFlowWindow.Box shop = box(v, "shop"), thanks = box(v, "thanks"), angry = box(v, "angry"), alone = box(v, "no way back");
		check(thanks.at.x > shop.at.x + shop.at.width && angry.at.x == thanks.at.x, "those after it to the right of it");
		check(alone.at.x == shop.at.x && alone.at.y > shop.at.y + shop.at.height, "one that stands alone below");
		same("3", shop.count, "how many lines of talk the shop has");
		List<Object[]> opened = new ArrayList<>();
		Dimension d = v.getPreferredSize();
		v.setSize(d);
		BufferedImage im = new BufferedImage(d.width, d.height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = im.createGraphics();
		v.current(new Object[] {cd, entry(map, "thanks").script.first});
		v.paintComponent(g);
		g.dispose();
		if (System.getProperty("out") != null) javax.imageio.ImageIO.write(im, "png", new java.io.File(System.getProperty("out")));
		// a click: the name, what starts it, a choice; the same enlarged
		for (double zoom : new double[] {1, 1.6}) {
			v.zoom(zoom);
			same(5, line(v, shop, 0, cd), "its name opens its first line");
			same(2, line(v, shop, 1, cd), "on openCard opens the line that starts it");
			same(5, line(v, shop, 2, cd), "how it begins");
			same(12, line(v, shop, 4, cd), "the second choice");
			same(20, line(v, shop, 7, cd), "the last way on");
			check(v.at(new Point(1, 1)) == null, "beside the boxes: nothing");
		}
		v.only(HZ.stack());
		same(1, v.boxes.size(), "the stack's alone");
	}
	private static DialogueFlowWindow.Box box(DialogueFlowWindow.View v, String name) { for (DialogueFlowWindow.Box b : v.boxes) if (b.title.equals(name)) return b; throw new AssertionError("no box " + name); }
	/** The line of the script (from 1) a click on a row of a box opens */
	private static int line(DialogueFlowWindow.View v, DialogueFlowWindow.Box b, int row, OObject o) {
		double high = (b.at.height - 10) / 8.0; // (its rows: the name, what starts it, how it begins, three choices, two ways on)
		Object[] at = v.at(new Point((int) ((b.at.x + 30) * v.zoom), (int) ((b.at.y + 5 + high * (row + 0.5)) * v.zoom)));
		same(o, at[0], "whose script");
		return (Integer) at[1] + 1;
	}

	private static String state() {
		StringBuilder b = new StringBuilder();
		for (String[] r : Dialogues.state()) b.append(b.length() == 0 ? "" : "; ").append(r[0]).append("=").append(r[1]);
		return b.toString();
	}
	private static void running() {
		check(Dialogues.state().isEmpty() && Dialogues.here() == null, "none goes on");
		Reveals.instant = true;
		CorePlayerTest.msg(sim, "send \"openCard\" to this card");
		sim.turns(20);
		OCard cd = HZ.stack().curCard;
		check(state().startsWith("dialogue=shop; script=") && state().contains("; line=6: 店主 (Smile): ") && state().endsWith("; state=waiting for a press; price=120") || state().contains("; state=choosing; price=120"), "what it is at: " + state());
		same(4, Dialogues.here()[1], "its first line");
		same(cd, Dialogues.here()[0], "its card");
		Dialogues.setVariable("price", "90");
		check(state().endsWith("price=90"), "a variable changed: " + state());
		CorePlayerTest.msg(sim, "stop dialogue");
		CorePlayerTest.msg(sim, "start dialogue \"thanks\"");
		sim.turns(3);
		check(state().contains("line=24: ! wait 2 seconds; state=waiting (") && state().endsWith(" s)"), "it waits: " + state());
		CorePlayerTest.msg(sim, "stop dialogue");
		check(Dialogues.state().isEmpty(), "over");
	}
}
