import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import javax.swing.Timer;

/**
 * The numbers over the desktop's card (the stack's showStats or the Game Monitor's check, SAVE-INSPECT-SPEC-ja.md §4.3):
 * GameStats.line at the card's top right, drawn after the card window's own painting (not into the card's picture: effects
 * and exports capture without it), and drawn again twice a second while shown.
 */
final class StatsOverlay {
	private StatsOverlay(){}

	private static Timer timer;
	private static final Font FONT = new Font(Font.MONOSPACED, Font.PLAIN, 12);

	/** Draws the line over the card window (MyPanel.paint, the card window only) */
	static void paint(Graphics g0){
		follow();
		if(!GameStats.showing() || HZ.capturingEffect) return;
		OStack st = HZ.stack();
		if(st == null) return;
		String line = GameStats.line(st.curCard);
		Graphics2D g = (Graphics2D) g0.create();
		try{
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.setFont(FONT);
			FontMetrics fm = g.getFontMetrics();
			Rectangle card = PCARD.toPhysical(0, 0, st.width, st.height);
			int w = fm.stringWidth(line) + 12, h = fm.getHeight() + 4;
			int x = card.x + card.width - w - 4, y = card.y + 4;
			g.setColor(new Color(0, 0, 0, 140));
			g.fillRoundRect(x, y, w, h, 8, 8);
			g.setColor(Color.WHITE);
			g.drawString(line, x + 6, y + 2 + fm.getAscent());
		}finally{ g.dispose(); }
	}

	/** The timer runs while the line is shown */
	static void follow(){
		boolean show = GameStats.showing();
		if(show && timer == null){
			timer = new Timer(500, e -> {
				if(!GameStats.showing()){ ((Timer) e.getSource()).stop(); timer = null; repaintCard(); return; }
				repaintCard();
			});
			timer.start();
		}
		if(!show && timer != null){ timer.stop(); timer = null; repaintCard(); }
	}
	private static void repaintCard(){
		PCARD pc = PCARD.pc;
		OStack st = HZ.stack();
		if(pc == null || pc.mainPane == null || st == null) return;
		Rectangle card = PCARD.toPhysical(0, 0, st.width, st.height);
		pc.mainPane.repaint(Math.max(card.x, card.x + card.width - 420), card.y, Math.min(card.width, 420), 30); // (the line's corner)
	}
}
