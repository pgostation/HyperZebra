import java.awt.Color;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.EventObject;

import javax.swing.AbstractAction;
import javax.swing.AbstractCellEditor;
import javax.swing.BorderFactory;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.table.TableCellEditor;

/**
 * Edits a table's text cell with its lines: Swing's own editor is a one-line field, which turns the returns of a value into
 * spaces as soon as the cell is opened. Return ends the edit (as before), Shift-Return and Option-Return put a new line in.
 */
class MultiLineCellEditor extends AbstractCellEditor implements TableCellEditor {
	private static final long serialVersionUID = 1L;
	final JTextArea area = new JTextArea();

	MultiLineCellEditor(){
		area.setBorder(BorderFactory.createLineBorder(Color.BLACK));
		area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "end-edit");
		area.getActionMap().put("end-edit", new AbstractAction(){
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent e){ stopCellEditing(); }
		});
		area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), "insert-break");
		area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.ALT_DOWN_MASK), "insert-break");
		//Tab is the table's (the next cell), as it is in a one-line field
		area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0), "none");
	}

	@Override public boolean isCellEditable(EventObject e){
		return !(e instanceof MouseEvent) || ((MouseEvent)e).getClickCount()>=2;
	}

	@Override public Object getCellEditorValue(){ return area.getText(); }

	@Override public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column){
		area.setFont(table.getFont());
		area.setText(value==null ? "" : value.toString());
		int height = area.getPreferredSize().height;
		if(height>table.getRowHeight(row)) table.setRowHeight(row, height); //all its lines show while it is edited
		return area;
	}
}
