import java.awt.*;
import java.awt.event.*;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.undo.UndoManager;

public class TextEditor extends JFrame {
	/**
	 * 
	 */
	private static final long serialVersionUID = 1L;
	TextArea area;
	
	public TextEditor(Frame owner, OObject obj) {

		//frame: titled with what it edits ("内容 — フィールド id 1"; it had no title, and a field's Content… opens it too)
		setTitle(PCARD.pc.intl.getDialogText("Content…").replace("…", "")+" — "+ScriptIndex.label(obj));
		setBounds(owner.getX()+owner.getWidth()/2-160,owner.getY()+owner.getHeight()/2-160,320,320);
		getContentPane().setLayout(new BorderLayout());
		
		JScrollPane scrollpane = new JScrollPane();
		scrollpane.setName("JScrollPane");
		scrollpane.setBounds(0, 0, 320, 320);
		scrollpane.setPreferredSize(new Dimension(320, 320));
		scrollpane.getVerticalScrollBar().setValue(0);
		scrollpane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
		scrollpane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		this.add(scrollpane);

		String text = obj.getText();
		
		//area
		area = new TextArea(text);
		area.setObject(obj);
		area.setSize(320, 320);
		area.setMargin(new Insets(2,2,2,2));
		area.getPreferredSize();
		area.setOpaque(false);
		area.setCaretPosition(0);
		//scrollpane.add(area);
		scrollpane.setViewportView(area);
		
		area.setFont(new Font(PCARD.scriptFont, 0, PCARD.scriptFontSize));

		//menu (this window's own: with two open, the first one's Undo and Paste went to the second)
		new TEMenu(this);

		toFront();
		setVisible(true);

		area.requestFocus();
	}
}

class teListener implements DocumentListener
{
	TextArea area;
	
	teListener(TextArea inarea){
		area = inarea;
	}
	
	@Override
	public void changedUpdate(DocumentEvent e) {
		area.changedScript();
		
		OObject obj = area.object;
		if(obj != null){
			String text = area.getText();
			if(obj instanceof OField) ((OField)obj).preserveStylesForTextChange(text);
			obj.setText(text);
		}
	}
	@Override
	public void insertUpdate(DocumentEvent e) {
		changedUpdate(e);
	}
	@Override
	public void removeUpdate(DocumentEvent e) {
		changedUpdate(e);
	}
}

class TextArea extends JTextArea {
	/**
	 * 
	 */
	private static final long serialVersionUID = 1L;
	OObject object;
	//
	boolean saved = true;
	UndoManager undo = null;
	teListener teListener = null;
	
	public TextArea(String text) {
		super(text);
		undo = new UndoManager();
		getDocument().addUndoableEditListener(e -> { undo.addEdit(e.getEdit()); undoStatus(); });
		teListener = new teListener(this);
		getDocument().addDocumentListener(teListener);
	}
	
	boolean compareObject(OObject obj){
		return (obj==this.object);
	}
	
	void setObject(OObject obj){
		this.object = obj;
	}
	
	void changedScript(){
		saved = false;
	}

	/** The window's Undo and Redo items, enabled as what was typed can be taken back */
	JMenuItem undoMenu, redoMenu;
	void undoStatus(){
		if(undoMenu!=null) undoMenu.setEnabled(undo.canUndo());
		if(redoMenu!=null) redoMenu.setEnabled(undo.canRedo());
	}
}


class TEMenu {
	private final TextArea area;

	TEMenu(TextEditor window){
		area = window.area;
		JMenuBar mb = new JMenuBar();
		window.setJMenuBar(mb);
		int s = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

		JMenu m = new JMenu(PCARDFrame.pc.intl.getText("Edit"));
		mb.add(m);
		area.undoMenu = item(m, "Undo", KeyStroke.getKeyStroke(KeyEvent.VK_Z, s), e -> { if(area.undo.canUndo()) area.undo.undo(); area.undoStatus(); });
		area.redoMenu = item(m, "Redo", KeyStroke.getKeyStroke(KeyEvent.VK_Z, s | InputEvent.SHIFT_DOWN_MASK), e -> { if(area.undo.canRedo()) area.undo.redo(); area.undoStatus(); });
		m.addSeparator();
		item(m, "Cut", KeyStroke.getKeyStroke(KeyEvent.VK_X, s), e -> area.cut());
		item(m, "Copy", KeyStroke.getKeyStroke(KeyEvent.VK_C, s), e -> area.copy());
		item(m, "Paste", KeyStroke.getKeyStroke(KeyEvent.VK_V, s), e -> area.paste());
		item(m, "Select All", KeyStroke.getKeyStroke(KeyEvent.VK_A, s), e -> area.selectAll());
		area.undoStatus();

		m = new JMenu(PCARDFrame.pc.intl.getText("Style"));
		mb.add(m);
		JMenuItem font = new JMenuItem(PCARDFrame.pc.intl.getDialogText("Font…"));
		font.setActionCommand("Styled Font");
		font.addActionListener(e -> styledFont());
		m.add(font);
	}

	private static JMenuItem item(JMenu m, String name, KeyStroke key, ActionListener does){
		JMenuItem mi = new JMenuItem(PCARDFrame.pc.intl.getText(name));
		mi.setActionCommand(name); //(the command stays English in every language)
		mi.setAccelerator(key);
		mi.addActionListener(does);
		m.add(mi);
		return mi;
	}

	private void styledFont(){
		if(!(area.object instanceof OField)) return;
		OField field = (OField)area.object;
		int start = area.getSelectionStart();
		int end = area.getSelectionEnd();
		if(start==end) return;
		OField.TextStyleSpec current = field.textStyleAt(start);
		new GFontDialog(PCARD.pc, current.font, current.size, current.style, -1);
		field.applyTextStyle(start, end, GFontDialog.selectedFont,
			GFontDialog.selectedSize, GFontDialog.selectedStyle, current.color);
	}
}
