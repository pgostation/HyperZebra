import java.awt.event.MouseEvent;

import javax.swing.JList;
import javax.swing.ListModel;
import javax.swing.ListSelectionModel;

/**
 * A list of layers (the paint layers, a card's tile layers) whose chosen row is the layer drawn on. The row is chosen the same
 * way by a click, a drag, the arrow keys or typing: the list never shows one layer while another is drawn on. The small pictures
 * at the left of a row (the eye, the lock) are pressed without choosing the row.
 */
abstract class LayerRows<E> extends JList<E> {
	private static final long serialVersionUID = 1L;
	private final int picturesWidth;
	private boolean onPicture;

	LayerRows(ListModel<E> model, int picturesWidth){
		super(model);
		this.picturesWidth = picturesWidth;
		setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		addListSelectionListener(e -> { E row = getSelectedValue(); if(row!=null) chosen(row); });
	}

	/** The row is the chosen one now (also while the list is being filled: the owner knows) */
	abstract void chosen(E row);
	/** One of the pictures at the row's left was pressed, x from the list's left edge */
	abstract void picturePressed(E row, int x);

	@Override protected void processMouseEvent(MouseEvent e){
		if(e.getID()==MouseEvent.MOUSE_PRESSED){
			onPicture = false;
			int i = e.getX()<picturesWidth ? locationToIndex(e.getPoint()) : -1;
			if(i>=0 && getCellBounds(i, i).contains(e.getPoint())){
				onPicture = true;
				picturePressed(getModel().getElementAt(i), e.getX());
				return;
			}
		}
		if(onPicture && e.getID()!=MouseEvent.MOUSE_ENTERED && e.getID()!=MouseEvent.MOUSE_EXITED) return; //(its release and click)
		super.processMouseEvent(e);
	}
	@Override protected void processMouseMotionEvent(MouseEvent e){
		if(onPicture && e.getID()==MouseEvent.MOUSE_DRAGGED) return;
		super.processMouseMotionEvent(e);
	}
}
