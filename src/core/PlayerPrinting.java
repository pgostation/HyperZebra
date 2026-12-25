/**
 * HyperTalk's printing in the web player (PrintCommands, through PlayerUiHost): the card drawn on a canvas of its own, finer
 * than the screen where the page can (PlayerHost.printCanvas), and the texts as they are; the page gathers the job's pages and
 * opens the browser's print dialog at its end (PlayerHost.printEnd). On paper a card point is a 72nd of an inch, as HyperCard
 * prints.
 */
final class PlayerPrinting {
	private PlayerPrinting() {}

	/** print card: the current card of the stack, or the rectangle of it, as a page; false with no card */
	static boolean card(PlayerHost host, java.awt.Rectangle rect) {
		OStack st = HZ.stack();
		if (st == null || st.curCard == null) return false;
		int w = Math.max(1, st.width), h = Math.max(1, st.height);
		Gfx g = host.printCanvas(w, h);
		g.setAlpha(1); g.setColor(0xFFFFFFFF); g.fillRect(0, 0, w, h);
		if (st.effects.active()) CardRenderer.screen(g, st); else CardRenderer.draw(g, st, true);
		double k = g.pixelScale();
		int[] px = host.printedPixels(g);
		int pw = (int) Math.round(w * k), ph = (int) Math.round(h * k);
		int x0 = 0, y0 = 0, x1 = pw, y1 = ph;
		if (rect != null) { // (print card from … to …: that part, at the paper's top left)
			x0 = clamp((int) Math.round(rect.x * k), pw); x1 = clamp((int) Math.round((rect.x + rect.width) * k), pw);
			y0 = clamp((int) Math.round(rect.y * k), ph); y1 = clamp((int) Math.round((rect.y + rect.height) * k), ph);
			if (x1 <= x0 || y1 <= y0) return false;
		}
		int[] out = new int[(x1 - x0) * (y1 - y0)];
		for (int y = y0, o = 0; y < y1; y++) for (int i = y * pw + x0, end = y * pw + x1; i < end; i++) out[o++] = px[i] | 0xFF000000;
		host.printPicture(out, x1 - x0, y1 - y0, (x1 - x0) / k, (y1 - y0) / k);
		return true;
	}
	private static int clamp(int v, int max) { return Math.max(0, Math.min(max, v)); }
}
