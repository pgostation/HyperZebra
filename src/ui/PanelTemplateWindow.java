import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

/**
 * Panel templates in the user interface: Panel Info > Save as Template… saves the panel under a name, and Objects > Panel
 * Templates… lists the stack's templates, where one is inserted into the card (the background while editing it), renamed or
 * deleted. Each is one undo step. The window keeps to a list and three buttons, as the Behaviors window does.
 */
final class PanelTemplateWindow {
	private PanelTemplateWindow(){}

	/** Whether templates may be saved, inserted or changed here (authoring, a stack that can be modified) */
	static boolean editable(OStack stack){
		return stack!=null && !stack.cantModify && StackProtection.effectiveUserLevel()>=4;
	}

	/** Panel Info > Save as Template…: asks for the name (the panel's, made unique), saves, then names what to look at */
	static void saveAsTemplate(OPanel panel){
		OStack stack = OBehavior.stackOf(panel);
		if(!editable(stack)) return;
		String name = ask(International.t("Name of the panel template:"), OPanelTemplate.uniqueName(stack, panel.name));
		if(name==null) return;
		OPanelTemplate.Registration done;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{ done = OPanelTemplate.register(panel, name); }
		catch(xTalkException e){ tell(e.getMessage()); return; }
		finally{ AuthoringUndo.commit(before); }
		if(window!=null && window.isShowing()) openWindow(PCARD.pc);
		String saved = International.t("Saved as panel template “{0}”. Insert it with Objects > Panel Templates….", done.template.name);
		if(done.notes.isEmpty()){ tell(saved); return; }
		StringBuilder text = new StringBuilder(saved).append("\n\n")
			.append(International.t("Check these places before reusing it:")).append('\n');
		for(String note : done.notes) text.append("• ").append(note).append('\n');
		new GScrollDialog(PCARD.pc, text.toString(), null, null, null, "OK");
	}

	private static String ask(String prompt, String initial){
		new GDialog(PCARD.pc, prompt, initial, PCARD.pc.intl.getDialogText("Cancel"), "OK", null);
		if(!"OK".equals(GDialog.clicked)) return null;
		String v = GDialog.inputText==null ? "" : GDialog.inputText.trim();
		return v.isEmpty() ? null : v;
	}

	private static void tell(String message){
		new GDialog(PCARD.pc, message, null, "OK", null, null);
	}

	/** Where Insert puts a panel: the background while it is being edited, else the card */
	static OCardBase destination(){
		OStack stack = PCARD.pc==null ? null : PCARD.pc.stack;
		if(stack==null || stack.curCard==null) return null;
		return HZ.editBackground ? stack.curCard.bg : stack.curCard;
	}

	/** Inserts the template as one undo step and opens the new panel's Info; null when it could not (told) */
	static OPanel insert(OPanelTemplate template){
		OCardBase dest = destination();
		if(dest==null) return null;
		OPanel panel;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			panel = template.insertInto(dest, null);
			//from the menu a copy that would lie exactly on another panel moves down and right, so that both can be seen
			for(int i=0; i<20 && coversAnother(panel); i++) panel.setTopLeft(panel.getLeft()+16, panel.getTop()+16);
		}
		catch(xTalkException e){ tell(e.getMessage()); return null; }
		finally{ AuthoringUndo.commit(before); }
		OCard.reloadCurrentCard();
		ShapeTool.refresh();
		AuthDialog.openAuthDialog(PCARD.pc, "panel", panel);
		return panel;
	}

	private static boolean coversAnother(OPanel panel){
		if(panel.members().isEmpty()) return false;
		for(OPanel other : panel.owner.panelList)
			if(other!=panel && !other.members().isEmpty() && other.getLeft()==panel.getLeft() && other.getTop()==panel.getTop()) return true;
		return false;
	}

	//---------------------------------------------------------------- Objects > Panel Templates…

	private static JDialog window;

	static void openWindow(Frame owner){
		if(PCARD.pc==null || PCARD.pc.stack==null) return;
		OStack[] shown = {PCARD.pc.stack}; //(another stack opened in the card window: its list)
		if(window!=null) window.dispose();
		JDialog d = new JDialog(owner, International.t("Panel Templates"), false);
		window = d;
		DefaultListModel<OPanelTemplate> model = new DefaultListModel<OPanelTemplate>();
		JList<OPanelTemplate> list = new JList<OPanelTemplate>(model);
		list.setName("panelTemplates");
		list.setVisibleRowCount(8);
		list.setCellRenderer(new javax.swing.DefaultListCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public java.awt.Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus){
				OPanelTemplate t = (OPanelTemplate)value;
				String count = t.memberCount==1 ? International.t("1 part") : International.t("{0} parts", t.memberCount);
				super.getListCellRendererComponent(l, t.name+"   · "+count, index, selected, focus);
				return this;
			}
		});
		JLabel hint = new JLabel();
		Runnable reload = () -> {
			OPanelTemplate was = list.getSelectedValue();
			model.clear();
			if(shown[0]!=null) for(OPanelTemplate t : shown[0].panelTemplates) model.addElement(t);
			if(was!=null && shown[0]!=null){
				OPanelTemplate now = OPanelTemplate.byId(shown[0], was.id);
				if(now!=null) list.setSelectedValue(now, true);
			}
			hint.setText(model.isEmpty() ? International.t("Save a panel as a template in Panel Info.")
				: HZ.editBackground ? International.t("Insert puts a copy on this background.") : International.t("Insert puts a copy on this card."));
		};
		reload.run();
		JButton insert = new JButton(International.t("Insert"));
		insert.setName("insertTemplate");
		JButton rename = new JButton(International.t("Rename…"));
		JButton delete = new JButton(PCARD.pc.intl.getText("Delete"));
		Runnable enable = () -> {
			boolean one = list.getSelectedValue()!=null, canEdit = editable(shown[0]);
			insert.setEnabled(canEdit && one); rename.setEnabled(canEdit && one); delete.setEnabled(canEdit && one);
		};
		enable.run();
		list.addListSelectionListener(e -> enable.run());
		insert.addActionListener(e -> { OPanelTemplate t = list.getSelectedValue(); if(t!=null) insert(t); });
		rename.addActionListener(e -> {
			OPanelTemplate t = list.getSelectedValue();
			if(t==null) return;
			String name = ask(International.t("New name of the panel template:"), t.name);
			if(name==null) return;
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try{ OPanelTemplate.rename(shown[0], t, name); }
			catch(xTalkException ex){ tell(ex.getMessage()); }
			finally{ AuthoringUndo.commit(before); }
			reload.run();
		});
		delete.addActionListener(e -> {
			OPanelTemplate t = list.getSelectedValue();
			if(t==null) return;
			//the panels inserted from it stay: they are ordinary panels
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try{ OPanelTemplate.delete(shown[0], t); }
			finally{ AuthoringUndo.commit(before); }
			reload.run();
		});
		list.addMouseListener(new java.awt.event.MouseAdapter(){
			@Override public void mouseClicked(java.awt.event.MouseEvent e){
				if(e.getClickCount()!=2 || !editable(shown[0])) return;
				int i = list.locationToIndex(e.getPoint());
				if(i>=0 && list.getCellBounds(i,i).contains(e.getPoint())) insert(model.get(i));
			}
		});
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		buttons.add(insert); buttons.add(rename); buttons.add(delete);
		hint.setFont(hint.getFont().deriveFont(hint.getFont().getSize2D()-1f));
		hint.setForeground(java.awt.Color.GRAY);
		JPanel south = new JPanel(new BorderLayout(0, 6));
		south.add(hint, BorderLayout.NORTH);
		south.add(buttons, BorderLayout.SOUTH);
		JPanel content = new JPanel(new BorderLayout(0, 8));
		content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		content.add(new JScrollPane(list), BorderLayout.CENTER);
		content.add(south, BorderLayout.SOUTH);
		d.setContentPane(content);
		d.addWindowFocusListener(new java.awt.event.WindowAdapter(){
			@Override public void windowGainedFocus(java.awt.event.WindowEvent e){ reload.run(); enable.run(); }
		});
		ListFollower.follow(d, () -> { shown[0] = PCARD.pc.stack; return ListFollower.state(shown[0], editable(shown[0]) ? HZ.editBackground ? "background" : "card" : "", shown[0]==null ? null : shown[0].panelTemplates); },
			() -> { reload.run(); enable.run(); });
		d.pack();
		d.setMinimumSize(new Dimension(Math.max(360, d.getWidth()), 240));
		d.setLocationRelativeTo(owner);
		d.setVisible(true);
	}
}
