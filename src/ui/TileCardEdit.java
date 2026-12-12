import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * The IDE's tile tool (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.5): the tile layers of the card (of the background while it is
 * edited) painted in the card itself. {@link TileEditView} lies over the card, the browse tool under it (as the 3D tool's
 * Scene3DCardEdit), and the stage is seen through a view of the editor's own: scrolled and zoomed here, the card's own scroll
 * and zoom put back when the editing ends. The tool, the layer, the tileset and what the pen puts (a stamp of tiles or a
 * terrain) are chosen here, in the IDE's tile pane ({@link TilePane}) and with keys in the view. What the tools do to the
 * cells is {@link TileEdit}'s; a drag is one step to undo.
 */
final class TileCardEdit {
	private TileCardEdit(){}

	static final int PEN = 0, RECT = 1, FILL = 2, ERASE = 3, PICK = 4, SELECT = 5;
	static final String[] TOOL_KEYS = {"tilepen", "tilerect", "tilefill", "tileerase", "tilepick", "tileselect"};

	private static TileEditView view;
	/** Set while start chooses the browse tool: that change is the tile tool's, not the user's Browse (the IDE stays) */
	static boolean starting;
	static int tool = PEN;
	/** the grid lines, and the hits (solid red, platform blue) drawn over the card */
	static boolean grid = true, hits = true;
	/** the layer painted, the tileset the palette shows */
	static OTileLayer layer;
	static OTileset tileset;
	/** what the pen, the rectangle and the fill put: a terrain when one is chosen, else the stamp */
	static TileEdit.Stamp stamp = TileEdit.Stamp.of(1);
	static OTileset.Terrain terrain;
	/** the tile whose properties the pane shows (the stamp's first) */
	static int chosenTile = 1;
	/** the selection: column, row, column, row (null: none) */
	static int[] selection;

	/** The card's own view while it is edited (put back at the end), and the editor's view of each card */
	private static OCard viewOf;
	private static double keptX, keptY, keptZ = 1;
	private static final java.util.Map<OCard, double[]> EDITOR_VIEWS = new java.util.WeakHashMap<>();

	static TileEditView view(){ return view; }
	/** The card or background the editing started for (the background edited, or no more: it starts again) */
	static OCardBase startedFor;

	static boolean active(){
		if(view!=null && view.getParent()==null) stop(); // (the card was built again: another card, a tool, an undo)
		return view!=null;
	}

	/** The card or background whose layers are painted: the background while it is edited */
	static OCardBase owner(){
		PCARD pc = PCARD.pc;
		if(pc==null || pc.stack==null || pc.stack.curCard==null) return null;
		OCard cd = pc.stack.curCard;
		return HZ.editingBackground() && cd.bg!=null ? cd.bg : cd;
	}
	static OCard card(){ PCARD pc = PCARD.pc; return pc==null || pc.stack==null ? null : pc.stack.curCard; }

	/** The owner's layers, the backmost first (as they are drawn: by depth, then as listed) */
	static List<OTileLayer> layers(){
		OCardBase o = owner();
		List<OTileLayer> out = new ArrayList<>(o==null ? List.of() : o.tileLayers);
		out.sort(java.util.Comparator.comparingDouble(l -> l.depth));
		return out;
	}

	/** The view kept by the card while it is edited (column of the card's own view): left, top, zoom */
	static double[] cardView(){ return new double[]{keptX, keptY, keptZ}; }

	static void start(){
		PCARD pc = PCARD.pc;
		OCardBase owner = owner();
		OCard cd = card();
		if(owner==null || cd==null || pc.mainPane==null) return;
		if(active()) stop();
		startedFor = owner;
		starting = true;
		try{ TBButtonListener.ChangeTool("Browse", null); } // (the part tools' frames and clicks are not over it)
		finally{ starting = false; }
		// the card's view kept; the editor's own view of this card, if it had one
		viewOf = cd; keptX = cd.spriteScrollX; keptY = cd.spriteScrollY; keptZ = cd.spriteZoom;
		double[] mine = EDITOR_VIEWS.get(cd);
		if(mine!=null){ cd.spriteScrollX = mine[0]; cd.spriteScrollY = mine[1]; cd.spriteZoom = mine[2]; }
		List<OTileLayer> ls = layers();
		if(layer==null || !ls.contains(layer)) layer = ls.isEmpty() ? null : ls.get(ls.size()-1);
		if(layer!=null && layer.tileset()!=null) tileset = layer.tileset();
		if(tileset==null || !pc.stack.tilesets2d.contains(tileset)) tileset = pc.stack.tilesets2d.isEmpty() ? null : pc.stack.tilesets2d.get(0);
		if(terrain!=null && (tileset==null || !tileset.terrains.contains(terrain))) terrain = null;
		selection = null;
		TileLayers.editLayer = layer;
		TileLayers.dimOthers = true;
		TileLayers.editing = true;
		TileEditView v = new TileEditView(cd);
		v.setBounds(Host.get().toPhysical(0, 0, cd.stack.width, cd.stack.height));
		view = v;
		pc.mainPane.add(v, 0);
		pc.mainPane.revalidate();
		pc.mainPane.repaint();
		v.requestFocusInWindow();
		GIde.tileStarted();
	}

	static void stop(){
		TileEditView v = view;
		view = null;
		if(v!=null && v.getParent()!=null){
			java.awt.Container p = v.getParent();
			p.remove(v);
			p.repaint();
		}
		if(v!=null) v.endDrag();
		TileLayers.editLayer = null;
		TileLayers.editing = false;
		OCard cd = viewOf;
		viewOf = null;
		if(cd!=null){
			EDITOR_VIEWS.put(cd, new double[]{cd.spriteScrollX, cd.spriteScrollY, cd.spriteZoom});
			cd.spriteScrollX = keptX; cd.spriteScrollY = keptY; cd.spriteZoom = keptZ;
			repaintCard();
		}
	}

	/** The card shown again (its sprite layer and tile layers) */
	static void repaintCard(){
		OCard cd = card();
		if(cd!=null && cd.stack!=null) UiHost.get().spritesChanged(cd, 0, 0, cd.stack.width, cd.stack.height);
		if(view!=null) view.repaint();
	}

	/** Something chosen changed: the view, the IDE's strip and the tile pane follow */
	static void changed(){
		if(view!=null) view.repaint();
		GIde.tileChanged();
	}

	static void setTool(int t){
		tool = t;
		if(t!=SELECT) selection = null;
		changed();
	}

	static void chooseLayer(OTileLayer l){
		layer = l;
		if(active()) TileLayers.editLayer = l;
		if(l!=null && l.tileset()!=null && l.tileset()!=tileset) chooseTileset(l.tileset());
		selection = null;
		repaintCard();
		changed();
	}

	static void chooseTileset(OTileset t){
		if(t==tileset) return;
		tileset = t;
		terrain = null;
		stamp = TileEdit.Stamp.of(1);
		chosenTile = 1;
		changed();
	}

	/** The stamp chosen in the palette (or picked, or copied): the pen puts it */
	static void chooseStamp(TileEdit.Stamp s){
		stamp = s;
		terrain = null;
		int first = 0;
		for(int v : s.tiles) if(v!=0){ first = v & OTileLayer.TILE; break; }
		if(first!=0) chosenTile = first;
		if(tool==ERASE || tool==PICK || tool==SELECT) tool = PEN;
		selection = null;
		changed();
	}

	static void chooseTerrain(OTileset.Terrain t){
		terrain = t;
		if(t!=null && (tool==ERASE || tool==PICK || tool==SELECT)) tool = PEN;
		changed();
	}

	// ------------------------------------------------------------------ a step done

	/** A stroke ended: drawn, and one step to undo when it changed a cell */
	static void commit(TileEdit.Change ch){
		if(ch==null) return;
		ch.flush();
		if(ch.isEmpty()) return;
		OStack.userEdit();
		AuthoringUndo.commitStep(ch);
		GIde.tileChanged();
	}

	/** Whether the layer can be painted now (it is locked: a beep) */
	static boolean paintable(){
		if(layer==null || layer.tileset()==null){ java.awt.Toolkit.getDefaultToolkit().beep(); return false; }
		if(layer.locked){ java.awt.Toolkit.getDefaultToolkit().beep(); return false; }
		return true;
	}

	// ------------------------------------------------------------------ the selection (the Edit menu, keys)

	/** The Edit menu while the tile tool is on: Cut, Copy, Paste, Clear (Delete) and Select All act on the tiles; true: taken */
	static boolean menu(String english){
		if(!active() || !GIde.cardTabShown()) return false;
		String c = english.trim().toLowerCase(java.util.Locale.ROOT);
		Runnable r;
		switch(c){
			case "copy": r = () -> copySelection(false); break;
			case "cut": r = () -> copySelection(true); break;
			case "paste": r = TileCardEdit::paste; break;
			case "clear": case "delete": r = TileCardEdit::clearSelection; break;
			case "select all": r = TileCardEdit::selectAll; break;
			default: return false;
		}
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
		return true;
	}

	/** The selection becomes the stamp (cut: and its cells are emptied, one step) */
	static void copySelection(boolean cut){
		if(layer==null || selection==null){ java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		TileEdit.Stamp s = TileEdit.copy(layer, selection[0], selection[1], selection[2], selection[3]);
		if(cut){
			if(!paintable()) return;
			TileEdit.Change ch = new TileEdit.Change(layer);
			TileEdit.erase(ch, selection[0], selection[1], selection[2], selection[3]);
			commit(ch);
		}
		stamp = s;
		terrain = null;
		changed();
	}
	/** Paste: the pen with the stamp copied last */
	static void paste(){ selection = null; terrain = null; setTool(PEN); }
	static void clearSelection(){
		if(layer==null || selection==null || !paintable()) return;
		TileEdit.Change ch = new TileEdit.Change(layer);
		TileEdit.erase(ch, selection[0], selection[1], selection[2], selection[3]);
		commit(ch);
	}
	static void selectAll(){
		if(layer==null) return;
		tool = SELECT;
		selection = new int[]{0, 0, Math.max(0, layer.cols-1), Math.max(0, layer.rows-1)};
		changed();
	}
	/** X, Y, Z: the selection's cells mirrored or turned in place, else the stamp */
	static void transform(String how){
		if(selection!=null && layer!=null){
			if(!paintable()) return;
			int w = Math.abs(selection[2]-selection[0])+1, h = Math.abs(selection[3]-selection[1])+1;
			if(how.equals("z") && w!=h){ java.awt.Toolkit.getDefaultToolkit().beep(); return; } // (turning in place: a square only)
			TileEdit.Change ch = new TileEdit.Change(layer);
			TileEdit.flip(ch, selection[0], selection[1], selection[2], selection[3], how);
			commit(ch);
			return;
		}
		stamp = how.equals("h") ? stamp.flippedH() : how.equals("v") ? stamp.flippedV() : stamp.rotated();
		changed();
	}

	// ------------------------------------------------------------------ layers (each one step to undo)

	/** A new layer of the owner over the stage (the sprite bounds, else the card), painted next */
	static OTileLayer newLayer(String name){
		OCardBase o = owner();
		OCard cd = card();
		if(o==null || cd==null) return null;
		OTileset ts = tileset!=null ? tileset : PCARD.pc.stack.tilesets2d.isEmpty() ? null : PCARD.pc.stack.tilesets2d.get(0);
		if(ts==null){ java.awt.Toolkit.getDefaultToolkit().beep(); return null; }
		double w = cd.stack.width, h = cd.stack.height;
		if(cd.spriteBounds!=null){ w = Math.max(w, cd.spriteBounds[2]); h = Math.max(h, cd.spriteBounds[3]); }
		int cols = (int)Math.ceil(w/ts.tileW), rows = (int)Math.ceil(h/ts.tileH);
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		OTileLayer l;
		try{ l = TileLayers.create(o, name, ts, cols, rows); }
		catch(xTalkException e){ java.awt.Toolkit.getDefaultToolkit().beep(); return null; }
		List<OTileLayer> ls = layers();
		double top = 0;
		for(OTileLayer x : ls) if(x!=l) top = Math.max(top, x.depth);
		if(ls.size()>1) l.depth = top;
		AuthoringUndo.commit(before);
		OStack.userEdit();
		chooseLayer(l);
		return l;
	}
	static void deleteLayer(OTileLayer l){
		if(l==null) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		TileLayers.delete(l);
		AuthoringUndo.commit(before);
		OStack.userEdit();
		List<OTileLayer> ls = layers();
		chooseLayer(ls.isEmpty() ? null : ls.get(ls.size()-1));
	}
	/** One place nearer the front (dir 1) or the back (-1): the two change places and depths */
	static void moveLayer(OTileLayer l, int dir){
		List<OTileLayer> ls = layers();
		int i = ls.indexOf(l), j = i+dir;
		if(i<0 || j<0 || j>=ls.size()) return;
		OTileLayer other = ls.get(j);
		OCardBase o = owner();
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		double d = l.depth; l.depth = other.depth; other.depth = d;
		java.util.ArrayList<OTileLayer> list = new java.util.ArrayList<>(o.tileLayers);
		int a = list.indexOf(l), b = list.indexOf(other);
		list.set(a, other); list.set(b, l); // (with the same depth, the order in the list decides)
		o.tileLayers = list;
		o.changed = true;
		l.changedAll(); other.changedAll();
		AuthoringUndo.commit(before);
		OStack.userEdit();
		changed();
	}
	/** A setting of a layer or a tileset changed through the pane: one step to undo */
	static void edit(Runnable change){
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		change.run();
		AuthoringUndo.commit(before);
		OStack.userEdit();
		repaintCard();
		changed();
	}
}
