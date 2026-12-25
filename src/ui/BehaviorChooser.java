import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

/**
 * Shared behaviors in the user interface: the Behavior pop-up of Button, Field, Shape and Panel Info ("None", the stack's
 * behaviors, "New Behavior…") with a Script… button for the chosen one, and Objects > Behaviors…, the stack's list, where a
 * behavior is made, renamed, deleted or its script opened. A behavior's script is edited in the Script Editor like any other.
 */
final class BehaviorChooser {
	private BehaviorChooser(){}

	/** One entry of the pop-up: a behavior, none (null), or the "New Behavior…" item */
	static final class Item {
		final OBehavior behavior;
		final boolean makeNew;
		/** an id the stack has no definition for (shown so that it can be fixed; choosing it again changes nothing) */
		final int missingId;
		Item(OBehavior behavior, boolean makeNew){ this(behavior, makeNew, 0); }
		Item(OBehavior behavior, boolean makeNew, int missingId){ this.behavior = behavior; this.makeNew = makeNew; this.missingId = missingId; }
		@Override public String toString(){
			if(missingId!=0) return International.t("Missing behavior (id {0})", missingId);
			if(makeNew) return International.t("New Behavior…");
			return behavior==null ? International.t("None") : behavior.name;
		}
	}

	/** Whether behaviors may be made or changed here (the script level, a stack that can be modified) */
	static boolean editable(OStack stack){
		return stack!=null && !stack.cantModify && StackProtection.effectiveUserLevel()>=5;
	}

	static JComboBox<Item> create(OObject obj){
		JComboBox<Item> box = new JComboBox<Item>();
		fill(box, obj);
		box.setName("behavior");
		box.setToolTipText(International.t("A shared script: its handlers run after this object's own, with me as this object."));
		return box;
	}

	private static void fill(JComboBox<Item> box, OObject obj){
		box.removeAllItems();
		box.addItem(new Item(null, false));
		OStack stack = OBehavior.stackOf(obj);
		Item selected = null;
		if(stack!=null) for(OBehavior b : stack.behaviors){
			Item item = new Item(b, false);
			box.addItem(item);
			if(b.id==obj.behaviorId) selected = item;
		}
		if(selected==null && obj.behaviorId!=0){
			selected = new Item(null, false, obj.behaviorId);
			box.insertItemAt(selected, 1);
		}
		if(editable(stack)) box.addItem(new Item(null, true));
		box.setSelectedIndex(0);
		if(selected!=null) box.setSelectedItem(selected);
	}

	/** The row "Behavior: [pop-up] [Script…]", choosing applies at once (one undo step) */
	static JPanel row(OObject obj, int width){
		JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JLabel title = new JLabel(International.t("Behavior:"));
		row.add(title);
		JComponent[] parts = parts(obj, null);
		JComboBox<?> box = (JComboBox<?>)parts[0];
		JButton script = (JButton)parts[1];
		row.add(box);
		row.add(script);
		int room = width-title.getPreferredSize().width-script.getPreferredSize().width-4*((FlowLayout)row.getLayout()).getHgap()-4;
		box.setPreferredSize(new Dimension(Math.max(80, Math.min(box.getPreferredSize().width, room)), box.getPreferredSize().height));
		row.setPreferredSize(new Dimension(width, row.getPreferredSize().height+4));
		return row;
	}

	/**
	 * The pop-up of behaviors and the button that opens the chosen one's script, for a form to place: choosing applies at
	 * once (one undo step); {@code chosen} (may be null) runs after a choice, as the inspector shows the Script… button only
	 * with a behavior.
	 */
	static JComponent[] parts(OObject obj, Runnable chosen){
		JComboBox<Item> box = create(obj);
		JButton script = new JButton(PCARD.pc.intl.getDialogText("Script…"));
		script.setName("behaviorScript");
		script.setToolTipText(International.t("Behavior")+": "+PCARD.pc.intl.getDialogText("Script…"));
		OStack stack = OBehavior.stackOf(obj);
		box.setEnabled(editable(stack) || OBehavior.of(obj)!=null);
		script.setEnabled(OBehavior.of(obj)!=null && StackProtection.canOpenScripts());
		final boolean[] filling = {false};
		box.addActionListener(e -> {
			if(filling[0]) return;
			Object picked = box.getSelectedItem();
			if(!(picked instanceof Item)) return;
			Item item = (Item)picked;
			if(item.missingId!=0) return;
			OBehavior b = item.behavior;
			if(item.makeNew){
				b = askNew(stack);
				filling[0] = true;
				try{ fill(box, obj); }finally{ filling[0] = false; }
				if(b==null){ reselect(box, OBehavior.of(obj)); return; }
			}
			if(!editable(stack)){ reselect(box, OBehavior.of(obj)); return; }
			OBehavior before = OBehavior.of(obj);
			assign(obj, b);
			filling[0] = true;
			try{ reselect(box, b); }finally{ filling[0] = false; }
			script.setEnabled(b!=null && StackProtection.canOpenScripts());
			if(item.makeNew && b!=null) ScriptEditor.openScriptEditor(PCARD.pc, b);
			if(chosen!=null && before!=b) chosen.run();
		});
		script.addActionListener(e -> {
			OBehavior b = OBehavior.of(obj);
			if(b!=null) ScriptEditor.openScriptEditor(PCARD.pc, b);
		});
		return new JComponent[]{box, script};
	}

	private static void reselect(JComboBox<Item> box, OBehavior b){
		for(int i=0; i<box.getItemCount(); i++){
			Item it = box.getItemAt(i);
			if(!it.makeNew && it.behavior==b){ box.setSelectedIndex(i); return; }
		}
	}

	/** Gives obj the behavior (null: none) as one undo step */
	static void assign(OObject obj, OBehavior b){
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{ OBehavior.assign(obj, b); }
		finally{ AuthoringUndo.commit(before); }
	}

	/** Asks for a name and makes an empty behavior; null when cancelled or the name is taken (told) */
	static OBehavior askNew(OStack stack){
		if(!editable(stack)) return null;
		String name = ask(International.t("Name of the new behavior:"), uniqueName(stack, International.t("Behavior")));
		if(name==null) return null;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{ return OBehavior.create(stack, name, ""); }
		catch(xTalkException e){ tell(e.getMessage()); return null; }
		finally{ AuthoringUndo.commit(before); }
	}

	private static String uniqueName(OStack stack, String base){
		if(OBehavior.named(stack, base)==null) return base;
		for(int i=2; ; i++) if(OBehavior.named(stack, base+" "+i)==null) return base+" "+i;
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

	//---------------------------------------------------------------- Objects > Behaviors…

	private static JDialog window;

	/** The stack's behaviors: New…, Rename…, Delete, Script… (double-click opens the script too) */
	static void openWindow(Frame owner){
		if(PCARD.pc==null || PCARD.pc.stack==null) return;
		OStack[] shown = {PCARD.pc.stack}; //(another stack opened in the card window: its list)
		if(window!=null) window.dispose();
		JDialog d = new JDialog(owner, International.t("Behaviors"), false);
		window = d;
		DefaultListModel<OBehavior> model = new DefaultListModel<OBehavior>();
		JList<OBehavior> list = new JList<OBehavior>(model);
		list.setName("behaviors");
		list.setVisibleRowCount(8);
		list.setCellRenderer(new javax.swing.DefaultListCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public java.awt.Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus){
				OBehavior b = (OBehavior)value;
				int users = b.users().size();
				String count = users==0 ? International.t("not used") : users==1 ? International.t("1 object") : International.t("{0} objects", users);
				super.getListCellRendererComponent(l, b.name+"   · "+count, index, selected, focus);
				return this;
			}
		});
		JLabel empty = new JLabel();
		Runnable reload = () -> {
			OBehavior was = list.getSelectedValue();
			model.clear();
			if(shown[0]!=null) for(OBehavior b : shown[0].behaviors) model.addElement(b);
			if(was!=null && model.contains(was)) list.setSelectedValue(was, true);
			int missing = shown[0]==null ? 0 : OBehavior.missingUsers(shown[0]).size();
			empty.setText(missing==0 ? International.t("Choose a behavior in Button, Field, Shape or Panel Info.")
				: International.t("{0} objects have a behavior this stack does not define.", missing));
		};
		reload.run();
		JButton make = new JButton(International.t("New…"));
		JButton rename = new JButton(International.t("Rename…"));
		JButton delete = new JButton(PCARD.pc.intl.getText("Delete"));
		JButton script = new JButton(PCARD.pc.intl.getDialogText("Script…"));
		Runnable enable = () -> {
			boolean one = list.getSelectedValue()!=null, canEdit = editable(shown[0]);
			make.setEnabled(canEdit);
			rename.setEnabled(canEdit && one); delete.setEnabled(canEdit && one);
			script.setEnabled(one && StackProtection.canOpenScripts());
		};
		enable.run();
		list.addListSelectionListener(e -> enable.run());
		make.addActionListener(e -> {
			OBehavior b = askNew(shown[0]);
			reload.run();
			if(b!=null){ list.setSelectedValue(b, true); ScriptEditor.openScriptEditor(PCARD.pc, b); }
		});
		rename.addActionListener(e -> {
			OBehavior b = list.getSelectedValue();
			if(b==null) return;
			String name = ask(International.t("New name of the behavior:"), b.name);
			if(name==null) return;
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try{ b.rename(name); }
			catch(xTalkException ex){ tell(ex.getMessage()); }
			finally{ AuthoringUndo.commit(before); }
			reload.run();
			AuthDialog.refreshIfShowing();
		});
		delete.addActionListener(e -> {
			OBehavior b = list.getSelectedValue();
			if(b==null) return;
			List<OObject> users = b.users();
			if(!users.isEmpty()){
				//in use: nothing is deleted; the message names who has it
				try{ b.delete(); }catch(xTalkException ex){ tell(ex.getMessage()); }
				return;
			}
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try{ b.delete(); }
			catch(xTalkException ex){ tell(ex.getMessage()); }
			finally{ AuthoringUndo.commit(before); }
			reload.run();
		});
		script.addActionListener(e -> { OBehavior b = list.getSelectedValue(); if(b!=null) ScriptEditor.openScriptEditor(PCARD.pc, b); });
		list.addMouseListener(new java.awt.event.MouseAdapter(){
			@Override public void mouseClicked(java.awt.event.MouseEvent e){
				if(e.getClickCount()!=2) return;
				int i = list.locationToIndex(e.getPoint());
				if(i>=0 && list.getCellBounds(i,i).contains(e.getPoint()) && StackProtection.canOpenScripts()) ScriptEditor.openScriptEditor(PCARD.pc, model.get(i));
			}
		});
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		buttons.add(make); buttons.add(rename); buttons.add(delete); buttons.add(script);
		empty.setFont(empty.getFont().deriveFont(empty.getFont().getSize2D()-1f));
		empty.setForeground(java.awt.Color.GRAY);
		JPanel south = new JPanel(new BorderLayout(0, 6));
		south.add(empty, BorderLayout.NORTH);
		south.add(buttons, BorderLayout.SOUTH);
		JPanel content = new JPanel(new BorderLayout(0, 8));
		content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		content.add(new JScrollPane(list), BorderLayout.CENTER);
		content.add(south, BorderLayout.SOUTH);
		d.setContentPane(content);
		d.addWindowFocusListener(new java.awt.event.WindowAdapter(){
			@Override public void windowGainedFocus(java.awt.event.WindowEvent e){ reload.run(); }
		});
		ListFollower.follow(d, () -> { shown[0] = PCARD.pc.stack; return ListFollower.state(shown[0], editable(shown[0]), shown[0]==null ? null : shown[0].behaviors); },
			() -> { reload.run(); enable.run(); });
		d.pack();
		d.setMinimumSize(new Dimension(Math.max(360, d.getWidth()), 240));
		d.setLocationRelativeTo(owner);
		d.setVisible(true);
	}
}
