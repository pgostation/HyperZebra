import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * The tile tool's view over the card (TileCardEdit): it draws the grid of the layer painted, the hits (solid red, platform
 * blue, a walkCost as a number), the layer's edge, the card's camera (the stage the card shows when played) and the sprite bounds, what the tool would
 * put under the pointer and the selection; and it takes the mouse and the keys.
 * <p>
 * Mouse: the tool's drag (pen, rectangle, fill, eraser, eyedropper, selection: drag inside it to move its cells); the right
 * button or Option: the eyedropper; Space-drag or the middle button: scroll the stage; the wheel scrolls (Shift: sideways),
 * Command (Control) with the wheel zooms round the pointer. Keys: B pen, U rectangle, F fill, E eraser, I eyedropper, S select,
 * X / Y mirror and Z turn (the selection, else the stamp), G grid, H hits, Delete empties the selection, 0 the card's view
 * again, = and - zoom, Esc drops the selection, then ends the tile tool.
 */
final class TileEditView extends JComponent {
	private static final long serialVersionUID = 1L;
	final OCard card;
	/** the stroke being made (pen, eraser), or null */
	private TileEdit.Change change;
	/** where the drag started and is now (cells), the pointer's cell, and the last cell the pen put at */
	private int[] downCell, dragCell, hoverCell, lastCell;
	/** the selection's cells being moved: how far (cells) */
	private boolean moving;
	/** scrolling the stage: where the pointer and the view were */
	private boolean panning, spaceDown;
	private Point panFrom;
	private double panX, panY;

	TileEditView(OCard card){
		this.card = card;
		setOpaque(false);
		setFocusable(true);
		setName("tileEditView");
		setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
		MouseAdapter m = new MouseAdapter(){
			@Override public void mousePressed(MouseEvent e){ requestFocusInWindow(); press(e); }
			@Override public void mouseDragged(MouseEvent e){ drag(e); }
			@Override public void mouseReleased(MouseEvent e){ release(e); }
			@Override public void mouseMoved(MouseEvent e){ hover(e); }
			@Override public void mouseExited(MouseEvent e){ hoverCell = null; repaint(); }
			@Override public void mouseWheelMoved(MouseWheelEvent e){ wheel(e); }
		};
		addMouseListener(m);
		addMouseMotionListener(m);
		addMouseWheelListener(m);
		key("B", () -> TileCardEdit.setTool(TileCardEdit.PEN));
		key("U", () -> TileCardEdit.setTool(TileCardEdit.RECT));
		key("F", () -> TileCardEdit.setTool(TileCardEdit.FILL));
		key("E", () -> TileCardEdit.setTool(TileCardEdit.ERASE));
		key("I", () -> TileCardEdit.setTool(TileCardEdit.PICK));
		key("S", () -> TileCardEdit.setTool(TileCardEdit.SELECT));
		key("X", () -> TileCardEdit.transform("h"));
		key("Y", () -> TileCardEdit.transform("v"));
		key("Z", () -> TileCardEdit.transform("z"));
		key("G", () -> { TileCardEdit.grid = !TileCardEdit.grid; TileCardEdit.changed(); });
		key("H", () -> { TileCardEdit.hits = !TileCardEdit.hits; TileCardEdit.changed(); });
		key("DELETE", TileCardEdit::clearSelection);
		key("BACK_SPACE", TileCardEdit::clearSelection);
		key("0", this::cardView);
		key("EQUALS", () -> zoomBy(1.25, getWidth()/2.0, getHeight()/2.0));
		key("MINUS", () -> zoomBy(0.8, getWidth()/2.0, getHeight()/2.0));
		key("ESCAPE", () -> {
			if(TileCardEdit.selection!=null){ TileCardEdit.selection = null; TileCardEdit.changed(); }
			else GIde.tileClosed();
		});
		key("pressed SPACE", () -> { spaceDown = true; setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR)); });
		key("released SPACE", () -> { spaceDown = false; if(!panning) setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR)); });
	}

	private void key(String stroke, Runnable r){
		getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(stroke), stroke);
		getActionMap().put(stroke, new AbstractAction(){
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent e){ r.run(); }
		});
	}

	// ------------------------------------------------------------------ the stage and the view

	private static double scale(){ return Host.get().scale(); }
	/** A view point as a stage point */
	double[] stage(double vx, double vy){
		double s = scale(), z = card.spriteZoom;
		return new double[]{vx/s/z + card.spriteScrollX, vy/s/z + card.spriteScrollY};
	}
	private int[] cellAt(MouseEvent e){
		OTileLayer l = TileCardEdit.layer;
		if(l==null) return null;
		double[] p = stage(e.getX(), e.getY());
		return TileLayers.cellAt(l, p[0], p[1]);
	}
	/** The card's own view again (as it is played) */
	private void cardView(){
		double[] k = TileCardEdit.cardView();
		card.spriteScrollX = k[0]; card.spriteScrollY = k[1]; card.spriteZoom = k[2];
		TileCardEdit.repaintCard();
	}
	private void scrollBy(double dx, double dy){
		card.spriteScrollX += dx; card.spriteScrollY += dy;
		TileCardEdit.repaintCard();
	}
	/** Zooms by f round a view point (that stage point stays under it) */
	void zoomBy(double f, double vx, double vy){
		double[] before = stage(vx, vy);
		double z = Math.max(0.1, Math.min(10, card.spriteZoom*f));
		card.spriteZoom = z;
		double[] after = stage(vx, vy);
		card.spriteScrollX += before[0]-after[0]; card.spriteScrollY += before[1]-after[1];
		TileCardEdit.repaintCard();
	}

	// ------------------------------------------------------------------ the mouse

	private void press(MouseEvent e){
		if(SwingUtilities.isMiddleMouseButton(e) || spaceDown && SwingUtilities.isLeftMouseButton(e)){
			panning = true; panFrom = e.getPoint(); panX = card.spriteScrollX; panY = card.spriteScrollY;
			setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
			return;
		}
		int[] c = cellAt(e);
		if(c==null){ java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		boolean pick = SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger() || (e.getModifiersEx() & InputEvent.ALT_DOWN_MASK)!=0;
		if(pick || TileCardEdit.tool==TileCardEdit.PICK){ pickAt(e); return; }
		downCell = c; dragCell = c; lastCell = null;
		switch(TileCardEdit.tool){
			case TileCardEdit.PEN: case TileCardEdit.ERASE:
				if(!TileCardEdit.paintable()){ downCell = null; return; }
				change = new TileEdit.Change(TileCardEdit.layer);
				paintAt(c);
				break;
			case TileCardEdit.FILL: {
				if(!TileCardEdit.paintable()){ downCell = null; return; }
				TileEdit.Change ch = new TileEdit.Change(TileCardEdit.layer);
				if(TileCardEdit.terrain!=null) TileEdit.fillTerrain(ch, TileCardEdit.terrain, c[0], c[1]);
				else TileEdit.fill(ch, TileCardEdit.stamp, c[0], c[1]);
				TileCardEdit.commit(ch);
				downCell = null;
				break;
			}
			case TileCardEdit.SELECT: {
				int[] s = TileCardEdit.selection;
				moving = s!=null && inside(s, c);
				if(!moving) TileCardEdit.selection = new int[]{c[0], c[1], c[0], c[1]};
				break;
			}
			default: break;
		}
		repaint();
	}

	private void drag(MouseEvent e){
		if(panning){
			double s = scale()*card.spriteZoom;
			card.spriteScrollX = panX - (e.getX()-panFrom.x)/s;
			card.spriteScrollY = panY - (e.getY()-panFrom.y)/s;
			TileCardEdit.repaintCard();
			return;
		}
		hoverCell = cellAt(e);
		if(downCell==null || hoverCell==null) { repaint(); return; }
		int[] c = hoverCell;
		switch(TileCardEdit.tool){
			case TileCardEdit.PEN: case TileCardEdit.ERASE:
				if(change!=null) line(lastCell!=null ? lastCell : c, c);
				break;
			case TileCardEdit.SELECT:
				if(!moving) TileCardEdit.selection = new int[]{downCell[0], downCell[1], c[0], c[1]};
				break;
			default: break;
		}
		dragCell = c;
		repaint();
	}

	private void release(MouseEvent e){
		if(panning){
			panning = false;
			setCursor(Cursor.getPredefinedCursor(spaceDown ? Cursor.MOVE_CURSOR : Cursor.CROSSHAIR_CURSOR));
			return;
		}
		if(downCell==null) return;
		int[] c = cellAt(e);
		if(c==null) c = dragCell;
		switch(TileCardEdit.tool){
			case TileCardEdit.PEN: case TileCardEdit.ERASE:
				TileCardEdit.commit(change);
				change = null;
				break;
			case TileCardEdit.RECT: {
				if(!TileCardEdit.paintable()) break;
				TileEdit.Change ch = new TileEdit.Change(TileCardEdit.layer);
				if(TileCardEdit.terrain!=null) TileEdit.paintTerrain(ch, TileCardEdit.terrain, downCell[0], downCell[1], c[0], c[1]);
				else TileEdit.rect(ch, TileCardEdit.stamp, downCell[0], downCell[1], c[0], c[1]);
				TileCardEdit.commit(ch);
				break;
			}
			case TileCardEdit.SELECT: {
				int[] s = TileCardEdit.selection;
				if(moving && s!=null && (c[0]!=downCell[0] || c[1]!=downCell[1])){
					if(TileCardEdit.paintable()){
						int dc = c[0]-downCell[0], dr = c[1]-downCell[1];
						TileEdit.Change ch = new TileEdit.Change(TileCardEdit.layer);
						TileEdit.move(ch, s[0], s[1], s[2], s[3], dc, dr);
						TileCardEdit.commit(ch);
						TileCardEdit.selection = new int[]{s[0]+dc, s[1]+dr, s[2]+dc, s[3]+dr};
					}
				}
				else if(s!=null) TileCardEdit.selection = new int[]{Math.min(s[0], s[2]), Math.min(s[1], s[3]), Math.max(s[0], s[2]), Math.max(s[1], s[3])};
				moving = false;
				TileCardEdit.changed();
				break;
			}
			default: break;
		}
		downCell = null; dragCell = null; lastCell = null;
		repaint();
	}

	/** A drag that was going on ends (the view goes away) */
	void endDrag(){
		if(change!=null){ TileCardEdit.commit(change); change = null; }
		downCell = null; panning = false;
	}

	private void hover(MouseEvent e){
		int[] c = cellAt(e);
		if(c==null ? hoverCell!=null : hoverCell==null || c[0]!=hoverCell[0] || c[1]!=hoverCell[1]){ hoverCell = c; repaint(); }
	}

	private void wheel(MouseWheelEvent e){
		double r = e.getPreciseWheelRotation();
		if((e.getModifiersEx() & (InputEvent.META_DOWN_MASK | InputEvent.CTRL_DOWN_MASK))!=0){ zoomBy(Math.pow(1.1, -r), e.getX(), e.getY()); return; }
		double step = 24/card.spriteZoom*r;
		if(e.isShiftDown()) scrollBy(step, 0); else scrollBy(0, step);
	}

	/** The eyedropper: the tile under the pointer becomes the stamp (the layer's own, else the front one there) */
	private void pickAt(MouseEvent e){
		double[] p = stage(e.getX(), e.getY());
		int v = TileEdit.pick(card, TileCardEdit.layer, p[0], p[1]);
		if(v==0){ java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		TileCardEdit.chooseStamp(TileEdit.Stamp.of(v));
	}

	/** The pen or the eraser at a cell */
	private void paintAt(int[] c){
		if(change==null) return;
		if(TileCardEdit.tool==TileCardEdit.ERASE) TileEdit.erase(change, c[0], c[1], c[0], c[1]);
		else if(TileCardEdit.terrain!=null) TileEdit.paintTerrain(change, TileCardEdit.terrain, c[0], c[1], c[0], c[1]);
		else TileEdit.stamp(change, TileCardEdit.stamp, c[0], c[1]);
		lastCell = c;
		change.flush();
	}
	/** The pen along the cells from a to b (a fast drag leaves no gaps) */
	private void line(int[] a, int[] b){
		int dx = Math.abs(b[0]-a[0]), dy = Math.abs(b[1]-a[1]), sx = a[0]<b[0] ? 1 : -1, sy = a[1]<b[1] ? 1 : -1, err = dx-dy;
		int x = a[0], y = a[1];
		int w = TileCardEdit.terrain==null && TileCardEdit.tool==TileCardEdit.PEN ? TileCardEdit.stamp.w : 1, h = TileCardEdit.terrain==null && TileCardEdit.tool==TileCardEdit.PEN ? TileCardEdit.stamp.h : 1;
		int[] last = lastCell;
		while(true){
			// (a stamp wider than a cell is put a whole stamp apart, as it is laid down)
			if(last==null || Math.abs(x-last[0])>=w || Math.abs(y-last[1])>=h || w==1 && h==1){
				if(last==null || x!=last[0] || y!=last[1]){ paintAt(new int[]{x, y}); last = lastCell; }
			}
			if(x==b[0] && y==b[1]) break;
			int e2 = 2*err;
			if(e2>-dy){ err -= dy; x += sx; }
			if(e2<dx){ err += dx; y += sy; }
		}
	}
	private static boolean inside(int[] s, int[] c){
		return c[0]>=Math.min(s[0], s[2]) && c[0]<=Math.max(s[0], s[2]) && c[1]>=Math.min(s[1], s[3]) && c[1]<=Math.max(s[1], s[3]);
	}

	// ------------------------------------------------------------------ drawing

	@Override protected void paintComponent(Graphics g0){
		java.awt.Rectangle want = Host.get().toPhysical(0, 0, card.stack.width, card.stack.height);
		if(!getBounds().equals(want)) setBounds(want);
		Graphics2D g = (Graphics2D)g0.create();
		try{
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
			double s = scale(), z = card.spriteZoom, k = s*z;
			g.scale(k, k);
			g.translate(-card.spriteScrollX, -card.spriteScrollY);
			float px = (float)(1/k);
			double vl = card.spriteScrollX, vt = card.spriteScrollY, vr = vl + card.stack.width/z, vb = vt + card.stack.height/z;
			OTileLayer l = TileCardEdit.layer;
			OTileset ts = l==null ? null : l.tileset();
			if(TileCardEdit.hits) drawHits(g, vl, vt, vr, vb, px);
			if(l!=null && ts!=null){
				double lr = l.originX + (double)l.cols*ts.tileW, lb = l.originY + (double)l.rows*ts.tileH;
				// the grid (when the cells are not too small to see)
				if(TileCardEdit.grid && ts.tileW*k>=5 && ts.tileH*k>=5){
					g.setColor(new Color(0, 0, 0, 40));
					g.setStroke(new BasicStroke(px));
					int c0 = Math.max(0, (int)Math.floor((vl-l.originX)/ts.tileW)), c1 = Math.min(l.cols, (int)Math.ceil((vr-l.originX)/ts.tileW));
					int r0 = Math.max(0, (int)Math.floor((vt-l.originY)/ts.tileH)), r1 = Math.min(l.rows, (int)Math.ceil((vb-l.originY)/ts.tileH));
					for(int c=c0; c<=c1; c++){ double x = l.originX + (double)c*ts.tileW; g.draw(new Line2D.Double(x, Math.max(vt, l.originY), x, Math.min(vb, lb))); }
					for(int r=r0; r<=r1; r++){ double y = l.originY + (double)r*ts.tileH; g.draw(new Line2D.Double(Math.max(vl, l.originX), y, Math.min(vr, lr), y)); }
				}
				// the layer's edge
				g.setColor(new Color(0x3070C0));
				g.setStroke(new BasicStroke(px*1.5f));
				g.draw(new Rectangle2D.Double(l.originX, l.originY, lr-l.originX, lb-l.originY));
				drawUnderPointer(g, l, ts, px);
				drawSelection(g, l, ts, px);
			}
			// the card's camera (what the card shows when played) and the sprite bounds
			double[] cv = TileCardEdit.cardView();
			g.setColor(new Color(0xE08000));
			g.setStroke(new BasicStroke(px*1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{6*px, 4*px}, 0));
			g.draw(new Rectangle2D.Double(cv[0], cv[1], card.stack.width/cv[2], card.stack.height/cv[2]));
			if(card.spriteBounds!=null){
				double[] b = card.spriteBounds;
				g.setColor(new Color(0x808080));
				g.setStroke(new BasicStroke(px, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{2*px, 3*px}, 0));
				g.draw(new Rectangle2D.Double(b[0], b[1], b[2]-b[0], b[3]-b[1]));
			}
		} finally { g.dispose(); }
	}

	/** solid tiles red, platform tiles blue along their tops (every layer the card shows, the hidden ones too) */
	private void drawHits(Graphics2D g, double vl, double vt, double vr, double vb, float px){
		for(OTileLayer l : TileLayers.shown(card)){
			OTileset ts = l.tileset();
			if(ts==null || !ts.anyGround()) continue;
			int c0 = Math.max(0, (int)Math.floor((vl-l.originX)/ts.tileW)), c1 = Math.min(l.cols-1, (int)Math.floor((vr-l.originX)/ts.tileW));
			int r0 = Math.max(0, (int)Math.floor((vt-l.originY)/ts.tileH)), r1 = Math.min(l.rows-1, (int)Math.floor((vb-l.originY)/ts.tileH));
			if((long)(c1-c0+1)*(r1-r0+1) > 250_000) continue; // (zoomed far out: too many to mark)
			for(int r=r0; r<=r1; r++) for(int c=c0; c<=c1; c++){
				int n = l.cell(c, r) & OTileLayer.TILE;
				if(n==0) continue;
				double x = l.originX + (double)c*ts.tileW, y = l.originY + (double)r*ts.tileH;
				if(ts.solid(n)){ g.setColor(new Color(255, 40, 40, 70)); g.fill(new Rectangle2D.Double(x, y, ts.tileW, ts.tileH)); }
				else if(ts.platform(n)){ g.setColor(new Color(40, 90, 255, 150)); g.fill(new Rectangle2D.Double(x, y, ts.tileW, Math.max(2*px, ts.tileH/5.0))); }
				float cost = ts.walkCost(n); //(walk2D, PATHFINDING-2D-SPEC-ja.md §9: 0 not walked on, though it is no wall)
				if(cost<0 || cost==1 || ts.solid(n)) continue;
				g.setColor(cost==0 ? new Color(150, 40, 220, 70) : new Color(255, 170, 0, 60));
				g.fill(new Rectangle2D.Double(x, y, ts.tileW, ts.tileH));
				costText(g, cost, x, y, ts.tileW, ts.tileH, px);
			}
		}
	}
	/** A walkCost in the middle of a cell, when the cell is big enough on the screen (px: a screen pixel there) */
	static void costText(Graphics2D g, float cost, double x, double y, double w, double h, float px){
		double size = Math.min(13*px, Math.min(w, h)*0.8);
		if(size < 7*px) return;
		String s = cost==Math.rint(cost) ? Integer.toString((int)cost) : Float.toString(Math.round(cost*100)/100f);
		java.awt.Font was = g.getFont();
		// (at 100 points: a font of a point or two has no widths to go by)
		java.awt.font.TextLayout text = new java.awt.font.TextLayout(s, new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 100), new java.awt.font.FontRenderContext(null, true, true));
		Rectangle2D b = text.getBounds();
		double k = Math.min(size/100, w*0.9/b.getWidth());
		java.awt.geom.AffineTransform at = java.awt.geom.AffineTransform.getTranslateInstance(x+w/2, y+h/2);
		at.scale(k, k);
		at.translate(-b.getCenterX(), -b.getCenterY());
		java.awt.Shape o = text.getOutline(at);
		g.setColor(new Color(255, 255, 255, 220));
		g.setStroke(new BasicStroke(3*px, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.draw(o);
		g.setColor(new Color(0x402060));
		g.fill(o);
		g.setFont(was);
	}

	/** What the tool would put at the pointer: the stamp, the rectangle being dragged, the eraser's cell */
	private void drawUnderPointer(Graphics2D g, OTileLayer l, OTileset ts, float px){
		int tool = TileCardEdit.tool;
		if(tool==TileCardEdit.RECT && downCell!=null && dragCell!=null){
			int c0 = Math.min(downCell[0], dragCell[0]), r0 = Math.min(downCell[1], dragCell[1]), c1 = Math.max(downCell[0], dragCell[0]), r1 = Math.max(downCell[1], dragCell[1]);
			if(TileCardEdit.terrain==null){
				java.awt.Composite was = g.getComposite();
				g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.6f));
				TileEdit.Stamp s = TileCardEdit.stamp;
				for(int r=r0; r<=r1; r++) for(int c=c0; c<=c1; c++){
					int v = s.at(Math.floorMod(c-c0, s.w), Math.floorMod(r-r0, s.h));
					if(v!=0) TileArt.draw(g, ts, v, l.originX + (double)c*ts.tileW, l.originY + (double)r*ts.tileH, ts.tileW, ts.tileH);
				}
				g.setComposite(was);
			}
			outline(g, l, ts, c0, r0, c1, r1, new Color(0x3070C0), px);
			return;
		}
		int[] c = hoverCell;
		if(c==null || downCell!=null && tool!=TileCardEdit.PEN && tool!=TileCardEdit.ERASE) return;
		if(tool==TileCardEdit.PEN && TileCardEdit.terrain==null){
			TileEdit.Stamp s = TileCardEdit.stamp;
			java.awt.Composite was = g.getComposite();
			g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.6f));
			for(int y=0; y<s.h; y++) for(int x=0; x<s.w; x++){
				int v = s.at(x, y);
				if(v!=0) TileArt.draw(g, ts, v, l.originX + (double)(c[0]+x)*ts.tileW, l.originY + (double)(c[1]+y)*ts.tileH, ts.tileW, ts.tileH);
			}
			g.setComposite(was);
			outline(g, l, ts, c[0], c[1], c[0]+s.w-1, c[1]+s.h-1, new Color(0x3070C0), px);
		}
		else if(tool==TileCardEdit.ERASE) outline(g, l, ts, c[0], c[1], c[0], c[1], new Color(0xD03030), px);
		else outline(g, l, ts, c[0], c[1], c[0], c[1], new Color(0x3070C0), px);
	}

	private void drawSelection(Graphics2D g, OTileLayer l, OTileset ts, float px){
		int[] s = TileCardEdit.selection;
		if(s==null) return;
		int dc = 0, dr = 0;
		if(moving && downCell!=null && dragCell!=null){ dc = dragCell[0]-downCell[0]; dr = dragCell[1]-downCell[1]; }
		int c0 = Math.min(s[0], s[2])+dc, r0 = Math.min(s[1], s[3])+dr, c1 = Math.max(s[0], s[2])+dc, r1 = Math.max(s[1], s[3])+dr;
		g.setColor(new Color(60, 120, 220, 40));
		g.fill(new Rectangle2D.Double(l.originX + (double)c0*ts.tileW, l.originY + (double)r0*ts.tileH, (double)(c1-c0+1)*ts.tileW, (double)(r1-r0+1)*ts.tileH));
		g.setColor(Color.WHITE);
		g.setStroke(new BasicStroke(px*1.5f));
		g.draw(rect(l, ts, c0, r0, c1, r1));
		g.setColor(Color.BLACK);
		g.setStroke(new BasicStroke(px*1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{4*px, 4*px}, 0));
		g.draw(rect(l, ts, c0, r0, c1, r1));
	}

	private static Rectangle2D rect(OTileLayer l, OTileset ts, int c0, int r0, int c1, int r1){
		return new Rectangle2D.Double(l.originX + (double)c0*ts.tileW, l.originY + (double)r0*ts.tileH, (double)(c1-c0+1)*ts.tileW, (double)(r1-r0+1)*ts.tileH);
	}
	private static void outline(Graphics2D g, OTileLayer l, OTileset ts, int c0, int r0, int c1, int r1, Color color, float px){
		g.setColor(color);
		g.setStroke(new BasicStroke(px*2));
		g.draw(rect(l, ts, c0, r0, c1, r1));
	}
}
