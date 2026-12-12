import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

import javax.swing.Icon;

/**
 * The small pictures before the IDE's tab titles, so the card tab and a card's script tab ("Card" and "Card id 2385")
 * are told apart at a glance: the card is a filled card shape, a script a page of lines.
 */
final class IdeTabIcon implements Icon {
	static final int W = 14, H = 12;
	private final boolean script;

	IdeTabIcon(boolean script) { this.script = script; }

	@Override public int getIconWidth() { return W; }
	@Override public int getIconHeight() { return H; }

	@Override public void paintIcon(Component c, Graphics g0, int x, int y) {
		Graphics2D g = (Graphics2D)g0.create();
		g.translate(x, y);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new BasicStroke(1f));
		Color ink = IdeTheme.adapt(c, new Color(0x4A4F55));
		if(script){
			//a page with a folded corner and lines of text, the second one indented (a handler's body)
			g.setColor(IdeTheme.adapt(c, Color.WHITE));
			g.fillRect(2, 0, 10, 12);
			g.setColor(ink);
			g.drawPolyline(new int[]{9, 2, 2, 12, 12, 9, 9}, new int[]{0, 0, 11, 11, 3, 0, 3}, 7);
			g.drawLine(9, 3, 12, 3);
			g.drawLine(4, 4, 7, 4);
			g.drawLine(6, 6, 10, 6);
			g.drawLine(4, 8, 8, 8);
		}else{
			//a card: a landscape rectangle with a picture-like band
			g.setColor(IdeTheme.adapt(c, new Color(0x6C8CA6)));
			g.fillRoundRect(0, 1, 14, 10, 3, 3);
			g.setColor(IdeTheme.adapt(c, Color.WHITE));
			g.fillRect(2, 3, 10, 6);
			g.setColor(IdeTheme.adapt(c, new Color(0x6C8CA6)));
			g.fillRect(3, 6, 3, 2);
			g.fillRect(7, 5, 4, 3);
		}
		g.dispose();
	}
}
