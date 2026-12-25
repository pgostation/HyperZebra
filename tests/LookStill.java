import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * The looks check of GODOT-INTEROP-SPEC-ja.md §14 (G4), HyperZebra's half (tools/godot/looks.sh runs it; not a test of its own):
 * <pre>
 *   LookStill &lt;stack&gt; &lt;card id&gt; &lt;seconds&gt; &lt;out.png&gt;   the card that long after it is open and its openCard done, on the
 *                                                  player's clock (ScriptedMovie's host), as the player draws it; and
 *                                                  "NODE &lt;name&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt;" for each 3D node shown
 *   LookStill --cards &lt;stack&gt;                       the stack's card ids, one line
 *   LookStill --pair &lt;hz.png&gt; &lt;godot.png&gt; &lt;out.png&gt;  the two side by side (HyperZebra left, Godot right), a label over each
 * </pre>
 * Godot's half is tests/data/godot/look3d.gd: the same card after the same time on its physics clock.
 */
public class LookStill {
	public static void main(String[] a) throws Exception {
		if (a.length == 4 && a[0].equals("--pair")) { pair(new File(a[1]), new File(a[2]), new File(a[3])); return; }
		ScriptedMovie.MovieHost host = new ScriptedMovie.MovieHost();
		PlayerLoop loop = PlayerLoop.setUp(host, System.getProperty("hz.lang", "ja"));
		host.loop = loop;
		OStack stack = new OStack(null);
		stack.rsrc = new Rsrc(stack);
		HZ.setStack(stack);
		boolean list = a[0].equals("--cards");
		if (!HeadlessStacks.openPlayerStack(stack, list ? a[1] : a[0])) { System.out.println("cannot open the stack"); System.exit(3); }
		if (list) {
			StringBuilder s = new StringBuilder();
			for (int id : stack.cardIdList) s.append(s.length() > 0 ? "," : "").append(id);
			System.out.println(s);
			System.exit(0);
		}
		host.settle();
		host.type("go to card id " + a[1]);
		// (the clock from when the card is open and its openCard done: settle would run on while stepFrame keeps a 3D card busy)
		long limit = host.now + 20_000_000_000L;
		while (host.now < limit) {
			long s = loop.step();
			if (HZ.stack().curCard != null && String.valueOf(HZ.stack().curCard.id).equals(a[1]) && TTalk.idle && TTalk.messageList.isEmpty()) break;
			host.sleep(Math.max(1, Math.min(s, 16_000_000L)));
		}
		long end = host.now + (long) (Double.parseDouble(a[2]) * 1e9);
		while (host.now < end) { long s = loop.step(); host.sleep(Math.max(1, Math.min(s, 16_000_000L))); }
		loop.draw();
		ImageIO.write(host.image, "png", new File(a[3]));
		Scene3DPart p = Scene3DWorld.shown(HZ.stack().curCard);
		if (p != null) for (ONode3D n : p.shownNodes()) {
			float[] w = n.worldPosition();
			System.out.printf("NODE %s %.3f %.3f %.3f%n", n.name.replace(' ', '_'), w[0], w[1], w[2]);
		}
		System.exit(0);
	}

	static void pair(File hz, File godot, File out) throws Exception {
		BufferedImage l = hz.exists() ? ImageIO.read(hz) : null, r = godot.exists() ? ImageIO.read(godot) : null;
		int w = Math.max(l != null ? l.getWidth() : 0, r != null ? r.getWidth() : 0), h = Math.max(l != null ? l.getHeight() : 0, r != null ? r.getHeight() : 0);
		if (w == 0) { w = 512; h = 342; }
		BufferedImage im = new BufferedImage(w * 2 + 8, h + 18, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = im.createGraphics();
		g.setColor(Color.DARK_GRAY);
		g.fillRect(0, 0, im.getWidth(), im.getHeight());
		g.setColor(Color.WHITE);
		g.drawString("HyperZebra " + hz.getName() + (l == null ? " (none)" : ""), 4, 13);
		g.drawString("Godot " + godot.getName() + (r == null ? " (none)" : ""), w + 12, 13);
		if (l != null) g.drawImage(l, 0, 18, null);
		if (r != null) g.drawImage(r, w + 8, 18, null);
		g.dispose();
		ImageIO.write(im, "png", out);
	}
}
