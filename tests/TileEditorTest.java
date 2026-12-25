import java.awt.Component;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JComponent;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;

/**
 * The IDE's tile tool (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.5, TileCardEdit): chosen in the IDE's strip it lays a view over
 * the card with the tile pane on the right; a tileset and a layer made, a tile chosen in the palette, the pen, the rectangle,
 * the fill, the eraser and the eyedropper used with the mouse on the card, each drag one step to undo; the selection moved and
 * copied (the Edit menu), a terrain painted, the layer locked, a hidden layer still painted and seen, the stage scrolled and
 * zoomed in the editor and the card's own view put back after, the game clock still, Esc back to the tool before. Needs a display.
 */
public class TileEditorTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static OStack st;
	static OCard card;

	static void mouse(Component c, int id, int x, int y, int button, int mods) {
		c.dispatchEvent(new MouseEvent(c, id, System.currentTimeMillis(), mods, x, y, 1, button == MouseEvent.BUTTON3, button));
	}
	static void click(Component c, int x, int y) {
		mouse(c, MouseEvent.MOUSE_PRESSED, x, y, MouseEvent.BUTTON1, InputEvent.BUTTON1_DOWN_MASK);
		mouse(c, MouseEvent.MOUSE_RELEASED, x, y, MouseEvent.BUTTON1, 0);
	}
	static void drag(Component c, int x0, int y0, int x1, int y1) {
		mouse(c, MouseEvent.MOUSE_PRESSED, x0, y0, MouseEvent.BUTTON1, InputEvent.BUTTON1_DOWN_MASK);
		int steps = 6;
		for (int i = 1; i <= steps; i++) mouse(c, MouseEvent.MOUSE_DRAGGED, x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps, MouseEvent.BUTTON1, InputEvent.BUTTON1_DOWN_MASK);
		mouse(c, MouseEvent.MOUSE_RELEASED, x1, y1, MouseEvent.BUTTON1, 0);
	}
	/** Where a cell's middle is in the view (pixels) */
	static Point at(TileEditView v, OTileLayer l, int c, int r) {
		double[] rect = TileLayers.cellRect(l, c, r);
		double s = Host.get().scale(), z = card.spriteZoom;
		return new Point((int) Math.round(((rect[0] + rect[2]) / 2 - card.spriteScrollX) * z * s), (int) Math.round(((rect[1] + rect[3]) / 2 - card.spriteScrollY) * z * s));
	}
	static void key(JComponent c, String stroke) { c.getActionMap().get(stroke).actionPerformed(null); }

	static void setUp() throws Exception {
		IdeTest.setUp();
		st = PCARD.pc.stack;
		card = st.curCard;
		// the tileset's picture: a 4 x 4 grid of 16 x 16 tiles, each its own colour, next to the stack
		BufferedImage pic = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) pic.setRGB(x, y, 0xFF000000 | ((x / 16) * 60 << 16) | ((y / 16) * 60 << 8) | 0x40);
		javax.imageio.ImageIO.write(pic, "png", st.file.getParentFile().toPath().resolve("tiles.png").toFile());
	}

	static void chooseTool() {
		IdeTest.tool("Button");
		check(GIde.active, "the IDE");
		JToggleButton tile = IdeTest.find(PCARD.pc.getContentPane(), JToggleButton.class, "Tile");
		check(tile != null, "the tile tool in the strip");
		tile.doClick();
		check(GIde.toolTile && TileCardEdit.active(), "the tile tool chosen: the editing on the card");
		check(TileCardEdit.view().getParent() == PCARD.pc.mainPane, "its view over the card");
		Component pane = IdeTest.find(PCARD.pc.getContentPane(), JComponent.class, "ideTilePane");
		check(pane != null && pane.isShowing(), "the tile pane on the right");
		check(PCARD.pc.tool == null && AuthTool.tool == null, "the browse tool under the view");
		check(GameClock.editing(), "the game clock stands still while tiles are painted");
		check(IdeTest.find(PCARD.pc.getContentPane(), JToggleButton.class, "Tile:tilepen").isShowing(), "the tile tool's sub-tools");
	}

	static void tilesetAndLayer() throws Exception {
		check(TileCardEdit.newLayer("none") == null, "no layer without a tileset");
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		OTileset ts = TileLayers.createTileset(st, "Blocks", "tiles.png", 16, 16);
		AuthoringUndo.commit(before);
		TileCardEdit.chooseTileset(ts);
		check(TileLayers.tileCount(ts) == 16, "16 tiles in the picture: " + TileLayers.tileCount(ts));
		OTileLayer l = TileCardEdit.newLayer("Ground");
		check(l != null && card.tileLayers.contains(l) && TileCardEdit.layer == l, "a layer made and chosen");
		check(l.cols == 25 && l.rows == 18, "over the card: " + l.cols + "," + l.rows);
		check(TileLayers.editLayer == l, "the layer painted is the edited one");
		TilePane.refresh(true);
	}

	static void palette() {
		Component pal = IdeTest.find(PCARD.pc.getContentPane(), JComponent.class, "tilePalette");
		int z = Math.max(1, Math.min(4, (GIde.inspectorWidth() - 24) / 64));
		// tile 6: column 1, row 1
		mouse(pal, MouseEvent.MOUSE_PRESSED, 16 * z + 3, 16 * z + 3, MouseEvent.BUTTON1, InputEvent.BUTTON1_DOWN_MASK);
		mouse(pal, MouseEvent.MOUSE_RELEASED, 16 * z + 3, 16 * z + 3, MouseEvent.BUTTON1, 0);
		check(TileCardEdit.stamp.single() && TileCardEdit.stamp.tiles[0] == 6 && TileCardEdit.chosenTile == 6, "a tile chosen in the palette: " + TileCardEdit.stamp.tiles[0]);
	}

	static void penAndUndo() {
		TileEditView v = TileCardEdit.view();
		OTileLayer l = TileCardEdit.layer;
		key(v, "B");
		Point a = at(v, l, 1, 1), b = at(v, l, 5, 1);
		drag(v, a.x, a.y, b.x, b.y);
		for (int c = 1; c <= 5; c++) check(l.cell(c, 1) == 6, "the pen along the drag: " + c + " " + l.cell(c, 1));
		check(card.changed, "the card has a change");
		AuthoringUndoView.perform(false);
		check(l.cell(1, 1) == 0 && l.cell(5, 1) == 0, "the drag was one step: taken back");
		check(TileCardEdit.active(), "the editing goes on after the undo");
		AuthoringUndoView.perform(true);
		check(l.cell(3, 1) == 6, "done again");
	}

	static void rectFillEraserPick() {
		TileEditView v = TileCardEdit.view();
		OTileLayer l = TileCardEdit.layer;
		TileCardEdit.chooseStamp(TileEdit.Stamp.of(2));
		key(v, "U");
		check(TileCardEdit.tool == TileCardEdit.RECT, "U: the rectangle");
		Point a = at(v, l, 2, 4), b = at(v, l, 6, 6);
		drag(v, a.x, a.y, b.x, b.y);
		check(l.cell(2, 4) == 2 && l.cell(6, 6) == 2 && l.cell(7, 6) == 0, "a rectangle of tiles");
		key(v, "F");
		TileCardEdit.chooseStamp(TileEdit.Stamp.of(3));
		key(v, "F");
		Point in = at(v, l, 4, 5);
		click(v, in.x, in.y);
		check(l.cell(2, 4) == 3 && l.cell(6, 6) == 3 && l.cell(0, 0) == 0, "the fill: the joined cells of the same tile");
		key(v, "E");
		click(v, in.x, in.y);
		check(l.cell(4, 5) == 0, "the eraser");
		// the eyedropper with the right button: the tile under it becomes the stamp, the pen comes back
		Point p = at(v, l, 3, 1);
		mouse(v, MouseEvent.MOUSE_PRESSED, p.x, p.y, MouseEvent.BUTTON3, InputEvent.BUTTON3_DOWN_MASK);
		mouse(v, MouseEvent.MOUSE_RELEASED, p.x, p.y, MouseEvent.BUTTON3, 0);
		check(TileCardEdit.stamp.tiles[0] == 6 && TileCardEdit.tool == TileCardEdit.PEN, "picked with the right button");
	}

	static void selection() {
		TileEditView v = TileCardEdit.view();
		OTileLayer l = TileCardEdit.layer;
		key(v, "S");
		Point a = at(v, l, 1, 1), b = at(v, l, 2, 1);
		drag(v, a.x, a.y, b.x, b.y);
		check(java.util.Arrays.equals(TileCardEdit.selection, new int[]{1, 1, 2, 1}), "two cells chosen");
		// dragged inside: moved down two rows (one step)
		Point to = at(v, l, 1, 3);
		drag(v, a.x, a.y, to.x, to.y);
		check(l.cell(1, 1) == 0 && l.cell(1, 3) == 6 && l.cell(2, 3) == 6, "the chosen cells moved");
		check(java.util.Arrays.equals(TileCardEdit.selection, new int[]{1, 3, 2, 3}), "the selection follows");
		check(GMenuTake("Copy") && TileCardEdit.stamp.w == 2 && TileCardEdit.stamp.at(1, 0) == 6, "Copy: the selection is the stamp");
		key(v, "X");
		check(l.cell(1, 3) == (6 | OTileLayer.FLIP_H), "X mirrors the selection's cells");
		check(GMenuTake("Clear") && l.cell(1, 3) == 0 && l.cell(2, 3) == 0, "Clear empties them");
		check(GMenuTake("Paste") && TileCardEdit.tool == TileCardEdit.PEN && TileCardEdit.selection == null, "Paste: the pen with the stamp copied");
		AuthoringUndoView.perform(false);
		check(l.cell(2, 3) != 0, "Clear was one step");
	}
	static boolean GMenuTake(String english) { return TileCardEdit.menu(english); }

	static void terrainLockHidden() {
		TileEditView v = TileCardEdit.view();
		OTileLayer l = TileCardEdit.layer;
		OTileset ts = TileCardEdit.tileset;
		int[] tiles = new int[16];
		for (int i = 0; i < 16; i++) tiles[i] = i + 1;
		TileCardEdit.edit(() -> { ts.terrains = new java.util.ArrayList<>(java.util.List.of(new OTileset.Terrain("Grass", 16, tiles))); ts.changed(); });
		TileCardEdit.chooseTerrain(ts.terrain("Grass"));
		key(v, "U");
		Point a = at(v, l, 10, 10), b = at(v, l, 12, 10);
		drag(v, a.x, a.y, b.x, b.y);
		check(l.cell(10, 10) == 3 && l.cell(11, 10) == 11 && l.cell(12, 10) == 9, "a terrain painted: its edges from its neighbours");
		AuthoringUndoView.perform(false);
		check(ts.terrains.size() == 1 && l.cell(11, 10) == 0, "the painting taken back, the terrain kept");
		AuthoringUndoView.perform(false);
		check(ts.terrains.isEmpty(), "and the terrain made: one step each");
		AuthoringUndoView.perform(true);
		AuthoringUndoView.perform(true);
		TileCardEdit.chooseTerrain(null);
		// locked: nothing painted
		TileCardEdit.edit(() -> l.locked = true);
		key(v, "B");
		Point p = at(v, l, 20, 15);
		click(v, p.x, p.y);
		check(l.cell(20, 15) == 0, "a locked layer is not painted");
		TileCardEdit.edit(() -> l.locked = false);
		click(v, p.x, p.y);
		check(l.cell(20, 15) != 0, "unlocked");
		// hidden: still drawn (faint) while it is the one painted
		TileCardEdit.edit(() -> { l.setVisibleInternal(false); l.changedAll(); });
		check(!TileLayers.pieces(card, l).isEmpty(), "a hidden layer is drawn while it is painted");
		TileCardEdit.edit(() -> { l.setVisibleInternal(true); l.changedAll(); });
	}

	/** The tile's walkCost (walk2D, PATHFINDING-2D-SPEC-ja.md §9): typed in the pane, one step to undo, shown over the cells with the hits */
	static void walkCost() {
		TileEditView v = TileCardEdit.view();
		OTileLayer l = TileCardEdit.layer;
		OTileset ts = TileCardEdit.tileset;
		javax.swing.JTextField field = IdeTest.find(PCARD.pc.getContentPane(), javax.swing.JTextField.class, "tile:walkcost");
		check(field != null, "the Walk Cost of the tile chosen");
		palette(); // (tile 6 chosen again)
		check(TileCardEdit.chosenTile == 6 && field.isEnabled() && field.getText().equals("1"), "as usual at first: " + TileCardEdit.chosenTile + " " + field.isEnabled() + " " + field.getText());
		TileCardEdit.edit(() -> { for (int c = 0; c < 4; c++) l.setCell(c, 4, 6); l.changedAll(); });
		BufferedImage before = picture(v);
		field.setText("3"); field.postActionEvent();
		check(ts.walkCost(6) == 3 && ts.tileProperty(6, "walkcost").equals("3"), "typed: " + ts.walkCost(6));
		check(!IdeTest.find(PCARD.pc.getContentPane(), javax.swing.JTextArea.class, "tileOthers").getText().contains("walk"), "its own field, not among the others");
		Point p = at(v, l, 1, 4);
		int dark = differs(before, picture(v), p);
		check(dark > 20, "its number over the cell: " + dark);
		field.setText("dear"); field.postActionEvent();
		check(ts.walkCost(6) == 3 && field.getText().equals("3"), "not a number: as it was");
		field.setText("0"); field.postActionEvent();
		check(ts.walkCost(6) == 0 && differs(before, picture(v), p) > 60, "0: the cell is coloured");
		boolean hits = TileCardEdit.hits;
		key(v, "H");
		check(TileCardEdit.hits != hits && differs(before, picture(v), p) == 0, "with the hits off nothing is drawn there");
		key(v, "H");
		AuthoringUndoView.perform(false);
		check(ts.walkCost(6) == 3, "taken back: " + ts.walkCost(6));
	}
	static BufferedImage picture(TileEditView v) {
		BufferedImage i = new BufferedImage(v.getWidth(), v.getHeight(), BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = i.createGraphics(); v.paint(g); g.dispose();
		return i;
	}
	/** the pixels round a point (a cell of 16) two pictures differ in */
	static int differs(BufferedImage a, BufferedImage b, Point p) {
		int n = 0;
		for (int y = p.y - 6; y <= p.y + 6; y++) for (int x = p.x - 6; x <= p.x + 6; x++) if (a.getRGB(x, y) != b.getRGB(x, y)) n++;
		return n;
	}

	static void stageView() {
		TileEditView v = TileCardEdit.view();
		double x = card.spriteScrollX, z = card.spriteZoom;
		v.zoomBy(2, 0, 0);
		check(card.spriteZoom == z * 2, "zoomed in the editor");
		v.dispatchEvent(new java.awt.event.MouseWheelEvent(v, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), InputEvent.SHIFT_DOWN_MASK, 50, 50, 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 3));
		check(card.spriteScrollX > x, "Shift-wheel scrolls sideways: " + card.spriteScrollX);
	}

	static void shot(String name) throws Exception {
		if (System.getProperty("out") == null) return;
		javax.swing.JRootPane root = PCARD.pc.getRootPane();
		BufferedImage image = new BufferedImage(root.getWidth(), root.getHeight(), BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = image.createGraphics();
		root.paint(g);
		g.dispose();
		Files.createDirectories(Path.of(System.getProperty("out")));
		javax.imageio.ImageIO.write(image, "png", Path.of(System.getProperty("out"), name + ".png").toFile());
	}

	private static void shotOfView(String name) throws Exception {
		if (System.getProperty("out") != null) javax.imageio.ImageIO.write(picture(TileCardEdit.view()), "png", Path.of(System.getProperty("out"), name + ".png").toFile());
	}
	static void escape() {
		key(TileCardEdit.view(), "ESCAPE");
	}
	static void afterEscape() {
		check(!TileCardEdit.active() && !GIde.toolTile, "Esc ends the tile tool");
		check(card.spriteZoom == 1 && card.spriteScrollX == 0 && card.spriteScrollY == 0, "the card's own view put back: " + card.spriteZoom + " " + card.spriteScrollX);
		check(AuthTool.tool instanceof ButtonTool, "the tool before it again");
		check(TileLayers.editLayer == null, "no layer edited");
	}
	static void again() {
		IdeTest.find(PCARD.pc.getContentPane(), JToggleButton.class, "Tile").doClick();
		check(TileCardEdit.active() && card.spriteZoom == 2, "chosen again: the editor's own view of the card comes back");
		IdeTest.tool("Browse");
		check(!TileCardEdit.active() && !GIde.active && card.spriteZoom == 1, "Browse: the editing and the IDE end, the card's view back");
	}

	public static void main(String[] args) throws Exception {
		GIde.enabled = true;
		GIde.usePrefs = false;
		CompactColorChooserPanel.usePrefs = false;
		PCARD.autoPartTool = false;
		java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true);
		TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		try {
			SwingUtilities.invokeAndWait(() -> { try { setUp(); } catch (Exception e) { throw new RuntimeException(e); } });
			SwingUtilities.invokeAndWait(TileEditorTest::chooseTool);
			SwingUtilities.invokeAndWait(() -> { try { tilesetAndLayer(); } catch (Exception e) { throw new RuntimeException(e); } });
			SwingUtilities.invokeAndWait(TileEditorTest::palette);
			SwingUtilities.invokeAndWait(TileEditorTest::penAndUndo);
			SwingUtilities.invokeAndWait(TileEditorTest::rectFillEraserPick);
			SwingUtilities.invokeAndWait(TileEditorTest::selection);
			SwingUtilities.invokeAndWait(TileEditorTest::terrainLockHidden);
			SwingUtilities.invokeAndWait(TileEditorTest::walkCost);
			SwingUtilities.invokeAndWait(() -> { try { shot("tiles"); shotOfView("tiles-view"); } catch (Exception e) { throw new RuntimeException(e); } });
			SwingUtilities.invokeAndWait(TileEditorTest::stageView);
			SwingUtilities.invokeAndWait(TileEditorTest::escape);
			SwingUtilities.invokeAndWait(() -> {}); // the tool before comes back on a later turn
			SwingUtilities.invokeAndWait(TileEditorTest::afterEscape);
			SwingUtilities.invokeAndWait(TileEditorTest::again);
			System.out.println("Tile editor tests passed.");
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (java.awt.Window w : java.awt.Window.getWindows()) w.dispose(); });
		}
		System.exit(0);
	}
}
