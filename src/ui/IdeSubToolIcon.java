import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

import javax.swing.Icon;

/**
 * The IDE's sub-tool pictures for the part tools: the arrow, and each kind of button, field and shape a drag draws.
 * Line drawings in a 20×20 box, in the text colour (light or dark, as the IDE is shown).
 * Keys: "select"; "Button0"…"Button10" (OButton.style); "Field1"…"Field7" (OField.style, 6 table, 7 outline);
 * a shape kind ("rectangle", "line", "ellipse", "regularPolygon", "polygon", "freehand", "bezier", "motionPath", "text").
 */
final class IdeSubToolIcon implements Icon {
	static final int SIZE = 20, TILE = 26;
	private final String key;
	private final boolean selected;

	IdeSubToolIcon(String key, boolean selected) { this.key = key; this.selected = selected; }

	@Override public int getIconWidth() { return TILE; }
	@Override public int getIconHeight() { return TILE; }

	@Override public void paintIcon(Component c, Graphics g0, int x, int y) {
		Graphics2D g = (Graphics2D)g0.create();
		g.translate(x, y);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		//the tile the tool palette's buttons have (ClassicToolArt.icon): chosen = blue-grey
		boolean hover = c instanceof javax.swing.AbstractButton && ((javax.swing.AbstractButton)c).getModel().isRollover();
		RoundRectangle2D tile = new RoundRectangle2D.Double(.75, .75, 24.5, 24.5, 6, 6);
		g.setColor(IdeTheme.adapt(c, selected ? new Color(0xDFE9F0) : hover ? new Color(0xF9FBFC) : new Color(0xF3F3F0)));
		g.fill(tile);
		g.setColor(IdeTheme.adapt(c, selected ? new Color(0x8CA6B9) : new Color(0xC5C9CA)));
		g.setStroke(new BasicStroke(1));
		g.draw(tile);
		g.translate(3, 3);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		Color ink = IdeTheme.adapt(c, new Color(0x202020)), paper = IdeTheme.adapt(c, Color.WHITE), grey = IdeTheme.adapt(c, new Color(0x9A9A9A));
		g.setColor(ink);
		g.setStroke(new BasicStroke(1.2f));
		switch(key){
		case "select": arrow(g, ink, paper); break;
		// buttons: the style's outline, with a short "label" line where the name shows
		case "Button0": round(g, ink, paper, 2, 5, 16, 10, 8); label(g, 6, 10, 8); break;          //standard
		case "Button1": dashed(g, grey, 2, 5, 16, 10); label(g, 6, 10, 8); break;                    //transparent
		case "Button2": g.setColor(paper); g.fillRect(2, 5, 16, 10); g.setColor(grey); g.drawRect(2, 5, 16, 10); g.setColor(ink); label(g, 6, 10, 8); break; //opaque
		case "Button3": g.setColor(paper); g.fillRect(2, 5, 16, 10); g.setColor(ink); g.drawRect(2, 5, 16, 10); label(g, 6, 10, 8); break; //rectangle
		case "Button4": g.fillRect(4, 7, 16, 10); g.setColor(paper); g.fillRect(2, 5, 15, 10); g.setColor(ink); g.drawRect(2, 5, 15, 10); label(g, 6, 10, 7); break; //shadow
		case "Button5": round(g, ink, paper, 2, 5, 16, 10, 6); label(g, 6, 10, 8); break;          //round rect
		case "Button6": round(g, ink, paper, 1, 4, 18, 12, 9); g.setStroke(new BasicStroke(1f)); round(g, ink, null, 3, 6, 14, 8, 7); label(g, 6, 10, 8); break; //default
		case "Button7": g.setColor(paper); g.fill(new Ellipse2D.Float(2, 5, 16, 10)); g.setColor(ink); g.draw(new Ellipse2D.Float(2, 5, 16, 10)); label(g, 6, 10, 8); break; //oval
		case "Button8": { //popup: a box with the down triangle
			round(g, ink, paper, 1, 5, 18, 10, 4); label(g, 3, 10, 8);
			GeneralPath t = new GeneralPath(); t.moveTo(13, 8.5); t.lineTo(17, 8.5); t.lineTo(15, 11.5); t.closePath(); g.fill(t); break;
		}
		case "Button9": //check box
			g.setColor(paper); g.fillRect(2, 6, 8, 8); g.setColor(ink); g.drawRect(2, 6, 8, 8);
			g.setStroke(new BasicStroke(1.6f)); g.draw(line(3.5, 10, 5.5, 12.5, 9, 7)); g.setStroke(new BasicStroke(1.2f)); label(g, 12, 10, 6); break;
		case "Button10": //radio button
			g.setColor(paper); g.fill(new Ellipse2D.Float(2, 6, 8, 8)); g.setColor(ink); g.draw(new Ellipse2D.Float(2, 6, 8, 8));
			g.fill(new Ellipse2D.Float(4.5f, 8.5f, 3, 3)); label(g, 12, 10, 6); break;
		// fields: a box with lines of text
		case "Field1": dashed(g, grey, 2, 3, 16, 14); lines(g, 4, 6, 12, 3); break;                 //transparent
		case "Field2": g.setColor(paper); g.fillRect(2, 3, 16, 14); g.setColor(grey); g.drawRect(2, 3, 16, 14); g.setColor(ink); lines(g, 4, 6, 12, 3); break; //opaque
		case "Field3": box(g, ink, paper, 2, 3, 16, 14); lines(g, 4, 6, 12, 3); break;              //rectangle
		case "Field4": g.fillRect(4, 5, 16, 14); box(g, ink, paper, 2, 3, 15, 13); lines(g, 4, 6, 11, 3); break; //shadow
		case "Field5": box(g, ink, paper, 2, 3, 16, 14); lines(g, 4, 6, 9, 3); g.drawLine(14, 3, 14, 17); g.fillRect(15, 6, 2, 4); break; //scrolling
		case "Field6": box(g, ink, paper, 2, 3, 16, 14); g.drawLine(2, 7, 18, 7); g.drawLine(2, 12, 18, 12); g.drawLine(9, 3, 9, 17); break; //table
		case "Field7": { //outline view: a tree
			box(g, ink, paper, 2, 3, 16, 14);
			GeneralPath t = new GeneralPath(); t.moveTo(4, 6); t.lineTo(7, 6); t.lineTo(5.5, 8); t.closePath(); g.fill(t);
			g.drawLine(8, 7, 15, 7); g.drawLine(8, 10, 8, 14); g.drawLine(8, 11, 10, 11); g.drawLine(8, 14, 10, 14);
			g.drawLine(11, 11, 16, 11); g.drawLine(11, 14, 16, 14); break;
		}
		// shapes
		case "rectangle": g.draw(new java.awt.geom.Rectangle2D.Float(3, 5, 14, 10)); break;
		case "line": g.setStroke(new BasicStroke(1.5f)); g.draw(line(3, 16, 17, 4)); break;
		case "ellipse": g.draw(new Ellipse2D.Float(2.5f, 4.5f, 15, 11)); break;
		case "regularPolygon": { //a hexagon
			Path2D.Double p = new Path2D.Double();
			for(int i=0; i<6; i++){ double a = Math.PI/6+i*Math.PI/3, px = 10+7.5*Math.cos(a), py = 10+7.5*Math.sin(a); if(i==0) p.moveTo(px, py); else p.lineTo(px, py); }
			p.closePath(); g.draw(p); break;
		}
		case "polygon": { Path2D.Double p = new Path2D.Double(); p.moveTo(3, 15); p.lineTo(6, 4); p.lineTo(12, 9); p.lineTo(17, 5); p.lineTo(15, 16); p.closePath(); g.draw(p); break; }
		case "freehand": { Path2D.Double p = new Path2D.Double(); p.moveTo(3, 13); p.curveTo(5, 3, 8, 3, 9, 10); p.curveTo(10, 17, 14, 16, 17, 6); g.setStroke(new BasicStroke(1.4f)); g.draw(p); break; }
		case "bezier": {
			Path2D.Double p = new Path2D.Double(); p.moveTo(3, 15); p.curveTo(5, 3, 15, 17, 17, 5); g.draw(p);
			g.setColor(grey); g.setStroke(new BasicStroke(1f)); g.drawLine(3, 15, 5, 3); g.drawLine(17, 5, 15, 17);
			g.setColor(ink); g.fillRect(2, 14, 3, 3); g.fillRect(16, 4, 3, 3); break;
		}
		case "motionPath": {
			Path2D.Double p = new Path2D.Double(); p.moveTo(3, 15); p.curveTo(6, 4, 12, 4, 15, 12);
			g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{2, 2}, 0)); g.draw(p);
			g.setStroke(new BasicStroke(1.2f)); GeneralPath t = new GeneralPath(); t.moveTo(13, 13); t.lineTo(18, 15); t.lineTo(17, 9.5); t.closePath(); g.fill(t); break;
		}
		case "text": {
			g.setFont(new Font(Font.SERIF, Font.BOLD, 15));
			java.awt.FontMetrics fm = g.getFontMetrics();
			g.drawString("T", (SIZE-fm.stringWidth("T"))/2f, 15.5f); break;
		}
		default: break;
		}
		g.dispose();
	}

	private static void arrow(Graphics2D g, Color ink, Color paper) {
		GeneralPath p = new GeneralPath();
		p.moveTo(6, 2); p.lineTo(6, 16); p.lineTo(9.3, 12.8); p.lineTo(11.8, 18); p.lineTo(13.8, 17); p.lineTo(11.4, 12); p.lineTo(15.5, 12); p.closePath();
		g.setColor(paper); g.fill(p);
		g.setColor(ink); g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(p);
	}
	private static void round(Graphics2D g, Color ink, Color paper, float x, float y, float w, float h, float arc) {
		RoundRectangle2D r = new RoundRectangle2D.Float(x, y, w, h, arc, arc);
		if(paper!=null){ g.setColor(paper); g.fill(r); }
		g.setColor(ink); g.draw(r);
	}
	private static void box(Graphics2D g, Color ink, Color paper, int x, int y, int w, int h) {
		g.setColor(paper); g.fillRect(x, y, w, h); g.setColor(ink); g.drawRect(x, y, w, h);
	}
	private static void dashed(Graphics2D g, Color grey, int x, int y, int w, int h) {
		java.awt.Stroke s = g.getStroke(); Color ink = g.getColor();
		g.setColor(grey); g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{2, 2}, 0));
		g.drawRect(x, y, w, h);
		g.setStroke(s); g.setColor(ink);
	}
	/** The name a button shows: a short thick line. */
	private static void label(Graphics2D g, int x, int y, int w) { g.fillRect(x, y-1, w, 2); }
	/** Lines of text in a field. */
	private static void lines(Graphics2D g, int x, int y, int w, int n) { for(int i=0; i<n; i++) g.fillRect(x, y+i*4, i==n-1 ? w*2/3 : w, 1); }
	private static Path2D line(double... xy) {
		Path2D.Double p = new Path2D.Double(); p.moveTo(xy[0], xy[1]);
		for(int i=2; i+1<xy.length; i+=2) p.lineTo(xy[i], xy[i+1]);
		return p;
	}
}
