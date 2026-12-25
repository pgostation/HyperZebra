import java.awt.*;
import java.awt.event.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;

import javax.swing.*;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/**
 * Changes and History: the selected script's code in the editor compared with its saved code, or with a version an
 * earlier save replaced (ScriptHistory). Take This Version puts a version into the editor, unsaved, to be saved as
 * usual (the code it replaces is kept by that save in turn). A version replaced by a Save All of several scripts can be
 * taken back for all of them at once. The window follows the editor's selected tab.
 */
final class ScriptHistoryWindow extends JDialog {
	private static final long serialVersionUID = 1L;
	private static final Color REMOVED_BACK = new Color(255, 226, 226);
	private static final Color REMOVED_TEXT = new Color(150, 20, 20);
	private static final Color ADDED_BACK = new Color(220, 246, 222);
	private static final Color ADDED_TEXT = new Color(20, 105, 35);
	private static final Color FOLD_TEXT = new Color(130, 130, 130);
	private static final int CONTEXT = 3;

	/** A row of the list: the saved code, or a kept version */
	static final class Row {
		final ScriptHistory.Version version;
		final String title, detail;
		Row(ScriptHistory.Version version, String title, String detail){
			this.version = version; this.title = title; this.detail = detail;
		}
		@Override public String toString(){ return title; }
	}

	final ScriptEditor editor;
	private final JLabel scriptLabel = new JLabel(" ");
	private final DefaultListModel<Row> rows = new DefaultListModel<Row>();
	final JList<Row> list = new JList<Row>(rows);
	private final JLabel compareLabel = new JLabel(" ");
	private final JLabel countLabel = new JLabel(" ");
	final JTextPane diffPane = new JTextPane();
	final JButton takeButton, takeAllButton;
	/** The script shown (the editor's selected one when last refreshed) */
	ScriptArea shown;
	private String savedText = "";
	private boolean filling;
	private final Timer textTimer;

	ScriptHistoryWindow(ScriptEditor editor){
		super(editor, International.t("Changes and History"), false);
		this.editor = editor;
		setDefaultCloseOperation(HIDE_ON_CLOSE);
		JPanel content = new JPanel(new BorderLayout());
		content.setBackground(Color.WHITE);
		setContentPane(content);

		JPanel head = new JPanel(new BorderLayout(0, 2));
		head.setBackground(Color.WHITE);
		head.setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(0, 0, 1, 0, ScriptWorkspace.LINE),
				BorderFactory.createEmptyBorder(8, 12, 8, 12)));
		scriptLabel.setFont(ScriptWorkspace.font(14f, Font.BOLD));
		head.add(scriptLabel, BorderLayout.NORTH);
		JLabel hint = new JLabel(International.t("Each save keeps the code it replaces. Compare it, and take a version back into the editor."));
		hint.setFont(ScriptWorkspace.font(11.5f, Font.PLAIN));
		hint.setForeground(ScriptWorkspace.DETAIL_TEXT);
		head.add(hint, BorderLayout.SOUTH);
		content.add(head, BorderLayout.NORTH);

		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setCellRenderer(new RowRenderer());
		list.addListSelectionListener(e -> { if(!e.getValueIsAdjusting() && !filling) showDiff(); });
		list.addMouseListener(new MouseAdapter(){
			@Override public void mouseClicked(MouseEvent e){
				if(e.getClickCount()==2 && takeButton.isEnabled()) takeVersion();
			}
		});
		JScrollPane listScroll = new JScrollPane(list);
		listScroll.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, ScriptWorkspace.LINE));
		listScroll.setPreferredSize(new Dimension(270, 300));

		JPanel right = new JPanel(new BorderLayout());
		right.setBackground(Color.WHITE);
		JPanel compareBar = new JPanel(new BorderLayout(8, 0));
		compareBar.setBackground(ScriptWorkspace.BAR_BACK);
		compareBar.setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(0, 0, 1, 0, ScriptWorkspace.LINE),
				BorderFactory.createEmptyBorder(4, 10, 4, 10)));
		compareLabel.setFont(ScriptWorkspace.font(12f, Font.PLAIN));
		countLabel.setFont(ScriptWorkspace.font(12f, Font.PLAIN));
		compareBar.add(compareLabel, BorderLayout.CENTER);
		compareBar.add(countLabel, BorderLayout.EAST);
		right.add(compareBar, BorderLayout.NORTH);
		diffPane.setEditable(false);
		diffPane.setFont(new Font(PCARD.scriptFont, Font.PLAIN, PCARD.scriptFontSize));
		diffPane.setMargin(new Insets(4, 6, 4, 6));
		JScrollPane diffScroll = new JScrollPane(diffPane);
		diffScroll.setBorder(BorderFactory.createEmptyBorder());
		right.add(diffScroll, BorderLayout.CENTER);

		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listScroll, right);
		split.setBorder(BorderFactory.createEmptyBorder());
		split.setDividerSize(5);
		split.setResizeWeight(0);
		content.add(split, BorderLayout.CENTER);

		JPanel buttons = new JPanel(new BorderLayout());
		buttons.setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(1, 0, 0, 0, ScriptWorkspace.LINE),
				BorderFactory.createEmptyBorder(6, 10, 6, 10)));
		JPanel take = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		take.setOpaque(false);
		takeButton = new JButton(International.t("Take This Version"));
		takeButton.setToolTipText(International.t("Put this version into the editor. It is not saved: save it to use it"));
		takeButton.addActionListener(e -> takeVersion());
		takeAllButton = new JButton(" ");
		takeAllButton.addActionListener(e -> takeWholeSave());
		take.add(takeButton);
		take.add(takeAllButton);
		buttons.add(take, BorderLayout.WEST);
		JButton close = new JButton(PCARD.pc.intl.getDialogText("Close"));
		close.addActionListener(e -> setVisible(false));
		JPanel closeSide = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
		closeSide.setOpaque(false);
		closeSide.add(close);
		buttons.add(closeSide, BorderLayout.EAST);
		content.add(buttons, BorderLayout.SOUTH);

		getRootPane().registerKeyboardAction(e -> setVisible(false), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
		textTimer = new Timer(300, e -> showDiff());
		textTimer.setRepeats(false);

		setSize(860, 560);
		setLocationRelativeTo(DialogPlace.over(editor));
	}

	/** The selected script again: its versions and the comparison (the selected row stays when it is still there) */
	void refresh(){
		ScriptArea area = ScriptEditor.selectedArea();
		if(area!=null && area.parent!=editor) area = null;
		boolean same = area==shown;
		ScriptHistory.Version keep = same ? selectedVersion() : null;
		boolean keepSaved = same && list.getSelectedIndex()==0;
		shown = area;
		filling = true;
		try{
			rows.clear();
			if(area==null || area.object==null){
				scriptLabel.setText(International.t("Open a script to see its changes and history"));
				savedText = "";
			}else{
				scriptLabel.setText(ScriptHistory.labelOf(area.object));
				savedText = ScriptHistory.savedText(area.object);
				String key = ScriptHistory.keyOf(area.object);
				ScriptHistory h = editor.history();
				ScriptHistory.Save last = h.lastSaveOf(key);
				rows.addElement(new Row(null, International.t("Saved code (running now)"),
						last==null ? International.t("No saves recorded yet") : savedDetail(last)));
				for(ScriptHistory.Version v : h.versionsOf(key)) rows.addElement(new Row(v, title(v), detail(v)));
			}
			int select = 0;
			if(keep!=null){
				for(int i=1; i<rows.size(); i++) if(rows.get(i).version.save==keep.save) select = i;
			}else if(!keepSaved && area!=null && area.saved && rows.size()>1) select = 1; //nothing unsaved: the last change is what to see
			if(!rows.isEmpty()) list.setSelectedIndex(select);
		}finally{
			filling = false;
		}
		showDiff();
	}

	/** The shown script was edited: the comparison follows a moment later */
	void textChanged(ScriptArea area){
		if(area==shown) textTimer.restart();
	}

	ScriptHistory.Version selectedVersion(){
		Row r = list.getSelectedValue();
		return r==null ? null : r.version;
	}

	private static String title(ScriptHistory.Version v){
		if(v.savedAt>0) return International.t("Saved {0}", when(v.savedAt));
		return International.t("From before {0}", when(v.save.time));
	}

	private static String detail(ScriptHistory.Version v){
		int n = v.save.changes.size();
		if(v.save.all && n>1) return International.t("Replaced {0} by Save All of {1} scripts", when(v.save.time), n);
		return International.t("Replaced {0}", when(v.save.time));
	}

	private static String savedDetail(ScriptHistory.Save s){
		int n = s.changes.size();
		if(s.all && n>1) return International.t("Saved {0} by Save All of {1} scripts", when(s.time), n);
		return International.t("Saved {0}", when(s.time));
	}

	/** 14:32 today, 11/16 14:32 on another day of this year, 2025/11/16 14:32 before */
	static String when(long millis){
		LocalDateTime t = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault());
		LocalDate today = LocalDate.now();
		String pattern = t.toLocalDate().equals(today) ? "HH:mm" : t.getYear()==today.getYear() ? "M/d HH:mm" : "yyyy/M/d HH:mm";
		return t.format(DateTimeFormatter.ofPattern(pattern));
	}

	/** The selected row compared with the code in the editor */
	void showDiff(){
		textTimer.stop();
		Row row = list.getSelectedValue();
		ScriptArea area = shown;
		StyledDocument doc = diffPane.getStyledDocument();
		try{ doc.remove(0, doc.getLength()); }catch(BadLocationException e){}
		boolean editable = area!=null && area.isEditable() && area.isDisplayable();
		if(area==null || row==null){
			compareLabel.setText(" ");
			countLabel.setText(" ");
			takeButton.setEnabled(false);
			takeAllButton.setVisible(false);
			return;
		}
		String old = row.version==null ? savedText : row.version.text;
		String now = area.getText();
		compareLabel.setText(International.t("{0} → the code in the editor", row.title)
				+ (area.saved ? "" : "  "+International.t("(not saved)")));
		ArrayList<ScriptHistory.DiffLine> d = ScriptHistory.diff(old, now);
		int[] c = ScriptHistory.counts(d);
		countLabel.setText(c[0]==0 && c[1]==0 ? " " : "<html><span style='color:#14692a'>+"+c[0]+"</span>&nbsp;&nbsp;<span style='color:#961414'>−"+c[1]+"</span></html>");
		if(c[0]==0 && c[1]==0) append(doc, International.t("No differences"), FOLD_TEXT, null, true);
		else render(doc, d);
		diffPane.setCaretPosition(0);
		takeButton.setEnabled(editable && !old.equals(now));
		ScriptHistory.Save save = row.version==null ? null : row.version.save;
		boolean whole = editable && save!=null && save.all && save.changes.size()>1;
		takeAllButton.setVisible(whole);
		if(whole){
			takeAllButton.setText(International.t("Take Back the Whole Save ({0} scripts)", save.changes.size()));
			takeAllButton.setToolTipText(International.t("Put every script of the Save All of {0} back as it was before it. They are not saved: Save All to use them", when(save.time)));
		}
	}

	private void render(StyledDocument doc, ArrayList<ScriptHistory.DiffLine> d){
		boolean[] near = new boolean[d.size()];
		for(int i=0; i<d.size(); i++){
			if(d.get(i).kind==ScriptHistory.SAME) continue;
			for(int j=Math.max(0, i-CONTEXT); j<=Math.min(d.size()-1, i+CONTEXT); j++) near[j] = true;
		}
		int i = 0;
		while(i<d.size()){
			ScriptHistory.DiffLine l = d.get(i);
			if(l.kind==ScriptHistory.SAME && !near[i]){
				int j = i;
				while(j<d.size() && d.get(j).kind==ScriptHistory.SAME && !near[j]) j++;
				append(doc, "    ⋯ "+International.t("{0} unchanged line(s)", j-i)+" ⋯", FOLD_TEXT, null, true);
				i = j;
				continue;
			}
			int number = l.kind==ScriptHistory.REMOVED ? l.oldLine : l.newLine;
			String no = String.format("%4d ", number+1);
			switch(l.kind){
			case ScriptHistory.REMOVED: append(doc, no+"− "+l.text, REMOVED_TEXT, REMOVED_BACK, false); break;
			case ScriptHistory.ADDED: append(doc, no+"+ "+l.text, ADDED_TEXT, ADDED_BACK, false); break;
			default: append(doc, no+"  "+l.text, Color.DARK_GRAY, null, false); break;
			}
			i++;
		}
	}

	private static void append(StyledDocument doc, String line, Color fg, Color bg, boolean italic){
		SimpleAttributeSet a = new SimpleAttributeSet();
		StyleConstants.setForeground(a, fg);
		if(bg!=null) StyleConstants.setBackground(a, bg);
		StyleConstants.setItalic(a, italic);
		try{
			if(doc.getLength()>0) doc.insertString(doc.getLength(), "\n", null);
			doc.insertString(doc.getLength(), line.isEmpty() ? " " : line, a);
		}catch(BadLocationException e){}
	}

	/** Take This Version: the selected version into the editor, unsaved */
	void takeVersion(){
		Row row = list.getSelectedValue();
		ScriptArea area = shown;
		if(row==null || area==null || !area.isEditable()) return;
		String text = row.version==null ? savedText : row.version.text;
		area.replaceAllText(text);
		editor.notice(International.t("The version is in the editor, not saved yet. Save to use it"));
		showDiff();
		area.requestFocus();
	}

	/** The whole Save All undone in the editor: each of its scripts as it was before it, unsaved */
	void takeWholeSave(){
		ScriptHistory.Version v = selectedVersion();
		if(v==null) return;
		ScriptArea back = shown;
		int taken = 0, gone = 0;
		for(ScriptHistory.Change c : v.save.changes){
			OObject obj = ScriptHistory.find(editor.stack, c.key);
			if(obj==null || obj.osaScript!=null){ gone++; continue; }
			ScriptArea a = ScriptEditor.areaFor(obj);
			if(a==null) a = ScriptEditor.openIn(PCARD.pc, obj, -1, false, false, false);
			if(a==null){ gone++; continue; }
			a.replaceAllText(c.before);
			taken++;
		}
		JScrollPane tab = ScriptEditor.tabOf(back);
		if(tab!=null) editor.tabs.setSelectedComponent(tab);
		String msg = International.t("{0} script(s) are in the editor as before {1}, not saved yet. Save All to use them", taken, when(v.save.time));
		if(gone>0) msg += "  "+International.t("({0} skipped: the object is gone)", gone);
		editor.notice(msg);
		refresh();
	}

	private static final class RowRenderer extends JPanel implements ListCellRenderer<Row> {
		private static final long serialVersionUID = 1L;
		private final JLabel title = new JLabel(), detail = new JLabel();
		RowRenderer(){
			super(new BorderLayout(0, 1));
			setBorder(BorderFactory.createCompoundBorder(
					BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(236, 236, 236)),
					BorderFactory.createEmptyBorder(6, 10, 6, 8)));
			title.setFont(ScriptWorkspace.font(12.5f, Font.PLAIN));
			detail.setFont(ScriptWorkspace.font(11f, Font.PLAIN));
			add(title, BorderLayout.NORTH);
			add(detail, BorderLayout.SOUTH);
		}
		@Override public Component getListCellRendererComponent(JList<? extends Row> list, Row value, int index, boolean selected, boolean focus){
			title.setText(value.title);
			title.setFont(ScriptWorkspace.font(12.5f, value.version==null ? Font.BOLD : Font.PLAIN));
			detail.setText(value.detail);
			setBackground(selected ? ScriptWorkspace.SELECTED_BACK : Color.WHITE);
			title.setForeground(selected ? ScriptWorkspace.SELECTED_TEXT : Color.BLACK);
			detail.setForeground(ScriptWorkspace.DETAIL_TEXT);
			return this;
		}
	}
}
