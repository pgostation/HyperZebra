import java.awt.Component;
import java.awt.Point;
import java.awt.event.MouseEvent;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * The desktop's input for parts put in the card's 3D space (3D-BASIC-SPEC-ja.md §4.6, 0.5). Such a part keeps its Swing view,
 * showing but behind the background's picture (PartViews.sinkBoards), so it can take the keyboard focus and typing; a press
 * on its board in the card's 3D space view is given to that view at the point of the part the ray hit, as if the part had
 * been pressed there: a button hilites and sends its own messages, a field takes the insertion point and the typing that
 * follows. The board's picture is taken again as the part changes.
 */
final class Board3DInput {
	private Board3DInput(){}

	/** The part a forwarded press went to, and the last point of it (card coordinates) */
	private static OObject pressed;
	private static int[] last;

	static boolean isBoard(OObject o){ return o!=null&&o.place3d!=null; }

	/** The view of a part that takes its mouse: a field's text (in its scroll pane), a button's control, a shape's view */
	static JComponent view(OObject o){
		if(o instanceof OField f){ if(f.fld!=null)return f.fld; return f.getComponent(); }
		if(o instanceof OButton b)return b.getComponent();
		if(o instanceof OShape s)return s.view;
		return null;
	}

	/** A press on a board (GShape over the 3D space): given to the part's view */
	static void press(MouseEvent e,OObject part,int cardX,int cardY){
		OCard cd=PCARD.pc.stack.curCard;
		int[] at=Scene3DWorld.boardPoint(cd,part,cardX,cardY);
		if(at==null)return;
		pressed=part; last=at;
		JComponent v=view(part);
		if(v instanceof JTextComponent t)follow(t,part);
		dispatch(e,part,at,MouseEvent.MOUSE_PRESSED);
	}
	/** A drag after it: where the ray meets the board's plane, also past its edge, at a slant or behind something in front of
	 *  it (a field's selection follows the pointer as on the screen, and scrolls past its edge) */
	static void drag(MouseEvent e,int cardX,int cardY){
		if(pressed==null)return;
		int[] at=Scene3DWorld.boardPlanePoint(PCARD.pc.stack.curCard,pressed,cardX,cardY);
		if(at!=null)last=at;
		dispatch(e,pressed,last,MouseEvent.MOUSE_DRAGGED);
	}

	/** The wheel over a scrolling field's board: its own scroll pane scrolls; false when the part has none */
	static boolean wheel(java.awt.event.MouseWheelEvent e,OObject part){
		JComponent v=view(part);
		JScrollPane sp=v==null?null:(JScrollPane)SwingUtilities.getAncestorOfClass(JScrollPane.class,v);
		if(sp==null)return false;
		java.awt.event.MouseWheelEvent m=new java.awt.event.MouseWheelEvent(sp,e.getID(),e.getWhen(),e.getModifiersEx(),1,1,0,0,0,false,
			e.getScrollType(),e.getScrollAmount(),e.getWheelRotation(),e.getPreciseWheelRotation());
		sp.dispatchEvent(m);
		repaintLater(part);
		return true;
	}
	/** The release: over the board at its point, else beside the part (a button let go outside does nothing) */
	static void release(MouseEvent e,int cardX,int cardY){
		OObject part=pressed;
		if(part==null)return;
		pressed=null;
		int[] at=Scene3DWorld.boardPoint(PCARD.pc.stack.curCard,part,cardX,cardY);
		int[] where=at!=null?at:new int[]{part.left-10000,part.top-10000};
		dispatch(e,part,where,MouseEvent.MOUSE_RELEASED);
		if(at!=null&&e.getClickCount()>0)dispatch(e,part,at,MouseEvent.MOUSE_CLICKED);
	}
	static boolean pressing(){ return pressed!=null; }
	/** the last point a press or drag gave the part (card coordinates; tests) */
	static int[] lastPoint(){ return last==null?null:last.clone(); }

	private static void dispatch(MouseEvent e,OObject part,int[] cardPoint,int id){
		JComponent v=view(part);
		PCARD pc=PCARD.pc;
		if(v==null||pc==null||pc.mainPane==null)return;
		java.awt.Rectangle r=Host.get().toPhysical(cardPoint[0],cardPoint[1],1,1);
		Point p=SwingUtilities.convertPoint(pc.mainPane,new Point(r.x,r.y),v);
		MouseEvent m=new MouseEvent(v,id,e.getWhen(),e.getModifiersEx(),p.x,p.y,e.getClickCount(),false,e.getButton());
		v.dispatchEvent(m);
		repaintLater(part);
	}

	/** The board's picture taken again (after the part has drawn its change) */
	static void repaintLater(OObject part){
		SwingUtilities.invokeLater(()->{
			OCard cd=Part3DPlace.cardOf(part);
			Scene3DPart w=cd==null?null:Scene3DWorld.of(cd,false);
			if(w!=null){ w.revision++; w.repaint(); }
		});
	}

	/** A field on a board: its typing, selection and focus redraw the board */
	private static void follow(JTextComponent t,OObject part){
		if(t.getClientProperty("hz.board3d")!=null)return;
		t.putClientProperty("hz.board3d",Boolean.TRUE);
		t.addCaretListener(ev->{ if(isBoard(part))repaintLater(part); });
		t.addFocusListener(new java.awt.event.FocusAdapter(){
			@Override public void focusGained(java.awt.event.FocusEvent ev){ if(isBoard(part))repaintLater(part); }
			@Override public void focusLost(java.awt.event.FocusEvent ev){ if(isBoard(part))repaintLater(part); }
		});
		t.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
			public void insertUpdate(javax.swing.event.DocumentEvent ev){ if(isBoard(part))repaintLater(part); }
			public void removeUpdate(javax.swing.event.DocumentEvent ev){ if(isBoard(part))repaintLater(part); }
			public void changedUpdate(javax.swing.event.DocumentEvent ev){}
		});
	}

	/** Whether a component is a view of a part put in the 3D space (kept behind the background's picture) */
	static boolean boardView(Component c){
		PCARD pc=PCARD.pc;
		if(pc==null||pc.stack==null||pc.stack.curCard==null)return false;
		for(OObject o:boards(pc.stack.curCard))for(JComponent v:PartViews.views3DOf(o))if(v==c)return true;
		return false;
	}
	static java.util.List<OObject> boards(OCard cd){
		java.util.List<OObject> out=new java.util.ArrayList<>();
		for(OCardBase layer:new OCardBase[]{cd.bg,cd}){
			if(layer==null)continue;
			if(layer.partsList!=null)for(OObject o:layer.partsList)if(o.place3d!=null)out.add(o);
			if(layer.shapeList!=null)for(OShape o:layer.shapeList)if(o.place3d!=null)out.add(o);
		}
		return out;
	}
}
