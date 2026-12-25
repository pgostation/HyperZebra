import java.awt.Graphics2D;
import java.awt.Point;
import java.util.IdentityHashMap;
import java.util.Map;
import javax.swing.JViewport;

/**
 * The table and outline fields (tableStyle, outlineStyle) in the frames of a visual effect: the card window's own component of
 * the field, with the nodes open and the rows selected and scrolled to as they are there. CardRenderer's drawing of them is the
 * browser player's: black triangles for the computer's own marks, no scroll bar, and the outline open to its outlineLevel.
 * The components of the card left are kept for as long as the effect plays: it is taken apart before the first frame.
 */
final class HostFieldLook {
	private HostFieldLook(){}

	/** The components of the card an effect goes away from, by their field (a background's shows another card by then) */
	private static final Map<OField,MyScrollPane> left = new IdentityHashMap<>();
	private static OCard leftCard;

	/** (PartViews.dropFieldViews) A field's card is being left: keeps its table or outline when a visual effect is to show it */
	static synchronized void keep(OField f){
		if(!(f.scrollPane instanceof FieldTable || f.scrollPane instanceof FieldOutline)) return;
		OCard source = source(f.card==null ? null : f.card.stack);
		if(source==null || f.card.stack.curCard!=source) return; //(not the next card, made again while the effect plays)
		if(source!=leftCard) forget();
		leftCard = source;
		left.put(f, f.scrollPane);
	}
	/** The effect is over */
	static synchronized void forget(){ left.clear(); leftCard = null; }

	private static OCard source(OStack stack){ return stack==null ? null : stack.animations.transitionSource(); }

	private static synchronized MyScrollPane shownOn(OField f, OCard card){
		return card!=null && card==leftCard && card==source(card.stack) ? left.get(f.viewOf!=null ? f.viewOf : f) : f.scrollPane;
	}

	/** (EDT) Draws the field whole, at 0, 0 in card pixels; false when the window has (or had) no table or outline of it */
	static boolean paint(Graphics2D g, OField f, OCard card){
		MyScrollPane pane = shownOn(f, card);
		if(!(pane instanceof FieldTable || pane instanceof FieldOutline) || pane.getWidth()<=0 || pane.getHeight()<=0) return false;
		if(!pane.isValid()) pane.validate(); //(one just put on the card)
		if(pane instanceof FieldTable table) heading(table);
		Graphics2D g2 = (Graphics2D)g.create();
		boolean capturing = HZ.capturingEffect;
		HZ.capturingEffect = true; //(parts hold their drawing back while the screen is locked: HZ.partsHeld)
		try{
			HostButtonLook.windowPixels(g2, f.width, f.height, pane.getWidth(), pane.getHeight());
			HostButtonLook.print(g2, pane, pane.getWidth(), pane.getHeight());
		}finally{
			HZ.capturingEffect = capturing;
			g2.dispose();
		}
		return true;
	}

	/** A table taken off the card has lost its heading row (JTable.removeNotify empties its place): puts it back */
	private static void heading(FieldTable table){
		JViewport place = table.getColumnHeader();
		if(table.isDisplayable() || place==null || place.getView()!=null) return;
		place.setView(table.table.getTableHeader());
		place.doLayout(); //(a component in no window is not validated)
		place.setViewPosition(new Point(table.getViewport().getViewPosition().x, 0));
	}
}
