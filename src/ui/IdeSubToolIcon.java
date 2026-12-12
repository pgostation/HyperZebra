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
 * a shape kind ("rectangle", "line", "ellipse", "regularPolygon", "polygon", "freehand", "bezier", "motionPath", "text");
 * the 3D tool "cube" and its sub-tools ("move3d", "turn3d", "size3d", "frame3d", "model3d", "camera3d", "light3d", "presets3d");
 * the tile tool "tiles" and its sub-tools ("tilepen", "tilerect", "tilefill", "tileerase", "tilepick", "tileselect", "tilegrid", "tilehits").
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
		Color ink = IdeTheme.adapt(c, new Color(0x202020)), paper = IdeTheme.adapt(c, Color.WHITE), grey = IdeTheme.adapt(c, new Color(0x9A9A9A)), face = IdeTheme.adapt(c, new Color(0xD8D8D8));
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
		// the 3D tool and its sub-tools
		case "cube": cube(g, ink, paper, grey, face, 3, 6, 10, 4); break;
		case "move3d": { //four arrows
			g.setStroke(new BasicStroke(1.3f)); g.drawLine(10, 3, 10, 17); g.drawLine(3, 10, 17, 10);
			arrowHead(g, 10, 2, 0, -1); arrowHead(g, 10, 18, 0, 1); arrowHead(g, 2, 10, -1, 0); arrowHead(g, 18, 10, 1, 0); break;
		}
		case "turn3d": { //a ring with an arrow
			g.setStroke(new BasicStroke(1.4f)); g.draw(new java.awt.geom.Arc2D.Float(3, 4, 14, 12, 60, 290, java.awt.geom.Arc2D.OPEN));
			arrowHead(g, 15.5f, 5.5f, 1, -0.2f); break;
		}
		case "size3d": { //a box and a bigger one from its corner
			g.setColor(grey); g.drawRect(2, 7, 10, 10); g.setColor(ink); g.drawRect(2, 3, 15, 14);
			g.fillRect(15, 1, 4, 4); g.fillRect(0, 15, 4, 4); break;
		}
		case "frame3d": { //corners round a dot
			g.setStroke(new BasicStroke(1.4f));
			g.draw(line(2, 7, 2, 3, 6, 3)); g.draw(line(14, 3, 18, 3, 18, 7)); g.draw(line(18, 13, 18, 17, 14, 17)); g.draw(line(6, 17, 2, 17, 2, 13));
			g.fill(new Ellipse2D.Float(7, 7, 6, 6)); break;
		}
		case "model3d": cube(g, ink, paper, grey, face, 1, 7, 9, 3); plus(g, ink, 15, 4); break;
		case "camera3d": { //a camera body and lens
			g.setColor(paper); g.fillRect(1, 7, 12, 9); g.setColor(ink); g.drawRect(1, 7, 12, 9);
			GeneralPath t = new GeneralPath(); t.moveTo(13, 10); t.lineTo(18, 7.5); t.lineTo(18, 15.5); t.lineTo(13, 13); t.closePath(); g.fill(t);
			g.draw(new Ellipse2D.Float(3, 2, 5, 5)); plus(g, ink, 15, 3); break;
		}
		case "light3d": { //a sun
			g.fill(new Ellipse2D.Float(5, 7, 8, 8));
			g.setStroke(new BasicStroke(1.2f));
			for(int i=0; i<8; i++){ double a = i*Math.PI/4; g.draw(new java.awt.geom.Line2D.Double(9+6*Math.cos(a), 11+6*Math.sin(a), 9+8*Math.cos(a), 11+8*Math.sin(a))); }
			plus(g, ink, 16, 3); break;
		}
		case "presets3d": { //a shelf of things
			g.drawLine(1, 17, 19, 17);
			cube(g, ink, paper, grey, face, 1, 10, 6, 2);
			g.setColor(paper); g.fill(new Ellipse2D.Float(10, 10, 7, 7)); g.setColor(ink); g.draw(new Ellipse2D.Float(10, 10, 7, 7));
			GeneralPath t = new GeneralPath(); t.moveTo(6, 2); t.lineTo(10, 8); t.lineTo(2, 8); t.closePath(); g.setColor(paper); g.fill(t); g.setColor(ink); g.draw(t); break;
		}
		// the tile tool and its sub-tools (a grid of tiles; what a drag does with them)
		case "tiles": { //a 2×2 block of tiles, one darker
			g.setColor(face); g.fillRect(2, 2, 8, 8); g.setColor(paper); g.fillRect(10, 2, 8, 8); g.fillRect(2, 10, 8, 8); g.setColor(grey); g.fillRect(10, 10, 8, 8);
			g.setColor(ink); g.drawRect(2, 2, 16, 16); g.drawLine(10, 2, 10, 18); g.drawLine(2, 10, 18, 10); break;
		}
		case "tilepen": { //a pen over a tile
			g.setColor(face); g.fillRect(2, 11, 7, 7); g.setColor(ink); g.drawRect(2, 11, 7, 7);
			GeneralPath p = new GeneralPath(); p.moveTo(9, 14); p.lineTo(17, 6); p.lineTo(19, 8); p.lineTo(11, 16); p.closePath();
			g.setColor(paper); g.fill(p); g.setColor(ink); g.draw(p); g.draw(line(9, 14, 8, 17, 11, 16)); break;
		}
		case "tilerect": { //a rectangle of tiles
			g.setColor(face); g.fillRect(2, 5, 16, 10); g.setColor(ink); g.drawRect(2, 5, 16, 10);
			g.setStroke(new BasicStroke(0.8f)); g.drawLine(7, 5, 7, 15); g.drawLine(13, 5, 13, 15); g.drawLine(2, 10, 18, 10); break;
		}
		case "tilefill": { //a bucket pouring
			GeneralPath p = new GeneralPath(); p.moveTo(4, 8); p.lineTo(11, 3); p.lineTo(17, 10); p.lineTo(10, 15); p.closePath();
			g.setColor(paper); g.fill(p); g.setColor(ink); g.draw(p);
			g.setColor(grey); g.fill(new Ellipse2D.Float(14, 13, 4, 5)); break;
		}
		case "tileerase": { //an eraser
			GeneralPath p = new GeneralPath(); p.moveTo(3, 13); p.lineTo(11, 5); p.lineTo(17, 11); p.lineTo(11, 17); p.lineTo(7, 17); p.closePath();
			g.setColor(paper); g.fill(p); g.setColor(ink); g.draw(p); g.draw(line(7, 9, 13, 15)); g.drawLine(11, 17, 18, 17); break;
		}
		case "tilepick": { //an eyedropper
			g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(line(4, 16, 12, 8)); g.draw(line(10, 6, 14, 10));
			g.fill(new Ellipse2D.Float(12, 2, 6, 6)); g.draw(line(4, 16, 3, 18)); break;
		}
		case "tileselect": { //a dashed rectangle over tiles
			g.setColor(face); g.fillRect(5, 6, 10, 8);
			dashed(g, ink, 3, 4, 14, 12); break;
		}
		case "tilegrid": { //a grid
			g.setStroke(new BasicStroke(1f));
			for(int i=0; i<4; i++){ g.drawLine(3+i*5, 3, 3+i*5, 18); g.drawLine(3, 3+i*5, 18, 3+i*5); }
			break;
		}
		case "tilehits": { //a red solid block and a blue platform over it
			g.setColor(new Color(0xD84040)); g.fillRect(3, 9, 14, 9); g.setColor(ink); g.drawRect(3, 9, 14, 9);
			g.setColor(new Color(0x3060E0)); g.fillRect(3, 3, 14, 3); break;
		}
		default: break;
		}
		g.dispose();
	}

	/** A cube seen from above and the side: front square at (x, y) of size w, its back d up and right. */
	private static void cube(Graphics2D g, Color ink, Color paper, Color grey, Color face, float x, float y, float w, float d) {
		GeneralPath top = new GeneralPath(); top.moveTo(x, y); top.lineTo(x+d, y-d); top.lineTo(x+w+d, y-d); top.lineTo(x+w, y); top.closePath();
		GeneralPath side = new GeneralPath(); side.moveTo(x+w, y); side.lineTo(x+w+d, y-d); side.lineTo(x+w+d, y+w-d); side.lineTo(x+w, y+w); side.closePath();
		g.setColor(paper); g.fill(new java.awt.geom.Rectangle2D.Float(x, y, w, w));
		g.setColor(grey); g.fill(side);
		g.setColor(face); g.fill(top);
		g.setColor(ink); g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.draw(new java.awt.geom.Rectangle2D.Float(x, y, w, w)); g.draw(top); g.draw(side);
	}
	/** A small plus (something new). */
	private static void plus(Graphics2D g, Color ink, float cx, float cy) {
		g.setColor(ink); g.setStroke(new BasicStroke(1.6f));
		g.draw(new java.awt.geom.Line2D.Float(cx-3, cy, cx+3, cy)); g.draw(new java.awt.geom.Line2D.Float(cx, cy-3, cx, cy+3));
		g.setStroke(new BasicStroke(1.2f));
	}
	/** A filled arrow head at (x, y) pointing (dx, dy). */
	private static void arrowHead(Graphics2D g, float x, float y, float dx, float dy) {
		float len = (float)Math.hypot(dx, dy); dx /= len; dy /= len;
		float bx = x-dx*4, by = y-dy*4, px = -dy*3, py = dx*3;
		GeneralPath t = new GeneralPath(); t.moveTo(x, y); t.lineTo(bx+px, by+py); t.lineTo(bx-px, by-py); t.closePath(); g.fill(t);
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
