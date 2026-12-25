import java.awt.*;
import java.awt.event.*;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import javax.swing.*;

/**
 * The Script Editor's workspace around the script tabs: the list of every script in the stack (by object, by handler, or
 * search results), the jump bar with where the script is and back/forward, and the path a message takes from the script
 * being edited. Reading a script never goes to its card: opening one must not send openCard and change the stack.
 */
final class ScriptWorkspace {
	private ScriptWorkspace(){}

	static final Color SELECTED_BACK = new Color(222, 233, 250);
	static final Color SELECTED_TEXT = new Color(22, 60, 140);
	static final Color DETAIL_TEXT = new Color(110, 110, 110);
	static final Color HEADER_TEXT = new Color(85, 85, 85);
	static final Color LINE = new Color(215, 215, 215);
	static final Color BAR_BACK = new Color(246, 246, 246);

	/** false (tests): the list and path switches are neither read from nor written to the user's preferences */
	static boolean usePrefs = true;

	private static java.util.prefs.Preferences prefs(){
		if(!usePrefs) return null;
		try{ return java.util.prefs.Preferences.userRoot().node("HyperZebra/ScriptEditor"); }
		catch(RuntimeException e){ return null; }
	}
	static boolean pref(String key, boolean def){
		java.util.prefs.Preferences p = prefs();
		try{ return p==null ? def : p.getBoolean(key, def); } catch(RuntimeException e){ return def; }
	}
	static void setPref(String key, boolean value){
		java.util.prefs.Preferences p = prefs();
		try{ if(p!=null) p.putBoolean(key, value); } catch(RuntimeException e){}
	}

	static Font font(float size, int style){
		Font base = UIManager.getFont("Label.font");
		if(base==null) base = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
		return base.deriveFont(style, size);
	}

	static String html(String s){
		if(s==null) return "";
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/** A flat on/off button for bars: a tinted rounded background while on */
	static JToggleButton flatToggle(String text){
		JToggleButton b = new JToggleButton(text){
			private static final long serialVersionUID = 1L;
			boolean hover;
			{
				addMouseListener(new MouseAdapter(){
					public void mouseEntered(MouseEvent e){ hover = true; repaint(); }
					public void mouseExited(MouseEvent e){ hover = false; repaint(); }
				});
			}
			@Override protected void paintComponent(Graphics g){
				Graphics2D g2 = (Graphics2D)g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				if(isSelected()){
					g2.setColor(IdeTheme.adapt(this, SELECTED_BACK));
					g2.fillRoundRect(0, 1, getWidth()-1, getHeight()-2, 8, 8);
					g2.setColor(IdeTheme.adapt(this, new Color(150, 175, 225)));
					g2.drawRoundRect(0, 1, getWidth()-1, getHeight()-3, 8, 8);
				}
				else if(hover){
					g2.setColor(IdeTheme.adapt(this, new Color(0, 0, 0, 22)));
					g2.fillRoundRect(0, 1, getWidth(), getHeight()-2, 8, 8);
				}
				g2.dispose();
				setForeground(IdeTheme.adapt(this, isSelected() ? SELECTED_TEXT : new Color(70, 70, 70)));
				super.paintComponent(g);
			}
		};
		b.setFocusable(false);
		b.setBorderPainted(false);
		b.setContentAreaFilled(false);
		b.setOpaque(false);
		b.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
		b.setFont(font(12f, Font.PLAIN));
		return b;
	}

	/** A flat button for bars: no bezel, a light hover */
	static JButton flatButton(String text){
		JButton b = new JButton(text){
			private static final long serialVersionUID = 1L;
			boolean hover;
			{
				addMouseListener(new MouseAdapter(){
					public void mouseEntered(MouseEvent e){ hover = true; repaint(); }
					public void mouseExited(MouseEvent e){ hover = false; repaint(); }
				});
			}
			@Override protected void paintComponent(Graphics g){
				if(hover && isEnabled()){
					Graphics2D g2 = (Graphics2D)g.create();
					g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
					g2.setColor(IdeTheme.adapt(this, new Color(0, 0, 0, 22)));
					g2.fillRoundRect(0, 1, getWidth(), getHeight()-2, 8, 8);
					g2.dispose();
				}
				super.paintComponent(g);
			}
		};
		b.setFocusable(false);
		b.setBorderPainted(false);
		b.setContentAreaFilled(false);
		b.setOpaque(false);
		b.setMargin(new Insets(1, 4, 1, 4));
		b.setBorder(BorderFactory.createEmptyBorder(2, 5, 2, 5));
		b.setFont(font(12.5f, Font.PLAIN));
		return b;
	}
}

//---------------------------------------------------------------------------------------------------------------- history

/** Back/forward through the places looked at, and the scripts seen lately (Navigate menu, jump bar). */
final class ScriptNavigation {
	static final class Location {
		final OObject object;
		final int line;
		Location(OObject object, int line){ this.object = object; this.line = line; }
		boolean same(Location o){ return o!=null && o.object==object && o.line==line; }
	}
	static final int MAX = 60, MAX_RECENT = 15;
	final ScriptEditor editor;
	final ArrayDeque<Location> back = new ArrayDeque<Location>();
	final ArrayDeque<Location> forward = new ArrayDeque<Location>();
	final ArrayList<OObject> recent = new ArrayList<OObject>();
	/** Where the selected script's insertion point is now */
	Location current;
	/** Going back or forward: the tab change that does is not a new place */
	boolean restoring;

	ScriptNavigation(ScriptEditor editor){ this.editor = editor; }

	/** The insertion point of the selected script moved (or another script was selected) */
	void seen(ScriptArea area){
		if(area==null || area.object==null) return;
		current = new Location(area.object, area.caretLine());
		recent.remove(area.object);
		recent.add(0, area.object);
		while(recent.size()>MAX_RECENT) recent.remove(recent.size()-1);
	}

	/** Another script became the selected one: the place left goes on the back list */
	void selected(ScriptArea area){
		if(area==null) return;
		if(!restoring && current!=null && current.object!=area.object) push(current);
		seen(area);
	}

	/** Called before jumping elsewhere in the same script (a handler, a definition, a search result) */
	void leaving(){
		if(!restoring && current!=null) push(current);
	}

	private void push(Location l){
		if(l.same(back.peek())) return;
		back.push(l);
		while(back.size()>MAX) back.removeLast();
		forward.clear();
		editor.navigationChanged();
	}

	boolean canGoBack(){ return pruned(back) && !back.isEmpty(); }
	boolean canGoForward(){ return pruned(forward) && !forward.isEmpty(); }

	/** Drops places whose object is no longer in the stack (deleted meanwhile) */
	private boolean pruned(ArrayDeque<Location> list){
		list.removeIf(l -> !ScriptWorkspaceSupport.exists(editor.stack, l.object));
		return true;
	}

	void goBack(){
		if(!canGoBack()){ Toolkit.getDefaultToolkit().beep(); return; }
		if(current!=null) forward.push(current);
		go(back.pop());
	}

	void goForward(){
		if(!canGoForward()){ Toolkit.getDefaultToolkit().beep(); return; }
		if(current!=null) back.push(current);
		go(forward.pop());
	}

	/** One place back without showing it (going back several places from the menu) */
	void goBackQuietly(){
		if(back.isEmpty()) return;
		if(current!=null) forward.push(current);
		current = back.pop();
	}

	private void go(Location l){
		restoring = true;
		try{
			ScriptArea area = ScriptEditor.openIn(editor.ownerFrame(), l.object, -1, true, true, true);
			if(area!=null){
				area.goToLine(l.line);
				seen(area);
			}
		}finally{
			restoring = false;
		}
		editor.navigationChanged();
	}
}

/** Small helpers shared by the workspace parts */
final class ScriptWorkspaceSupport {
	private ScriptWorkspaceSupport(){}

	/** obj is still an object of the stack (not deleted) */
	static boolean exists(OStack stack, OObject obj){
		if(obj==null || stack==null) return false;
		if(obj==stack) return true;
		if(obj instanceof OBackground) return stack.bgCacheList.contains(obj);
		if(obj instanceof OCard) return stack.cdCacheList.contains(obj);
		OObject own = obj.parent;
		if(!(own instanceof OCardBase) || !exists(stack, own)) return false;
		OCardBase base = (OCardBase)own;
		if(obj instanceof OPanel) return base.panelList!=null && base.panelList.contains(obj);
		if(obj instanceof OShape) return base.shapeList!=null && base.shapeList.contains(obj);
		return base.partsList!=null && base.partsList.contains(obj);
	}

	/** The handler at a script's insertion point (or its first one): its name and whether it is a function; null without one */
	static ScriptIndex.Handler handlerAtCaret(ScriptArea area){
		if(area==null) return null;
		ArrayList<ScriptIndex.Handler> handlers = ScriptIndex.handlers(area.getText().split("\n", -1));
		if(handlers.isEmpty()) return null;
		ScriptIndex.Handler at = ScriptIndex.handlerAt(handlers, area.caretLine());
		if(at!=null) return at;
		int line = area.caretLine();
		ScriptIndex.Handler before = null;
		for(ScriptIndex.Handler h : handlers) if(h.line<=line) before = h;
		return before!=null ? before : handlers.get(0);
	}
}

//---------------------------------------------------------------------------------------------------------------- the list

/** The left side of the Script Editor: every script of the stack by object, by handler, or found by a search */
class ScriptBrowser extends JPanel {
	private static final long serialVersionUID = 1L;
	static final int OBJECTS = 0, HANDLERS = 1, SEARCH = 2;
	static final int MAX_MATCHES = 3000;

	/** A row of the list: a heading, an object (or a handler site), or a found line */
	static final class Row {
		static final int HEADER = 0, ITEM = 1, MATCH = 2;
		final int kind;
		final int indent;
		final String title;
		final String detail;
		final OObject object;
		final int line;
		String badge;
		ScriptEditor.StackMatch match;
		Row(int kind, int indent, String title, String detail, OObject object, int line){
			this.kind = kind;
			this.indent = indent;
			this.title = title;
			this.detail = detail;
			this.object = object;
			this.line = line;
		}
	}

	final ScriptEditor editor;
	int mode = OBJECTS;
	final JToggleButton objectsButton, handlersButton, searchButton;
	final JTextField filter;
	final JLabel filterLabel;
	final JCheckBox allBox;
	final JCheckBox caseBox;
	final DefaultListModel<Row> model = new DefaultListModel<Row>();
	final JList<Row> list;
	final JLabel footer;
	ScriptIndex.Snapshot snapshot;
	private final Timer filterTimer;
	private final Timer refreshTimer;
	/** Selecting a row from code (following the selected tab) opens nothing */
	private boolean syncing;

	ScriptBrowser(ScriptEditor editor){
		super(new BorderLayout());
		this.editor = editor;
		setBackground(ScriptWorkspace.BAR_BACK);
		setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, ScriptWorkspace.LINE));

		JPanel top = new JPanel();
		top.setOpaque(false);
		top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
		top.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));

		JPanel modes = new JPanel(new GridLayout(1, 3, 4, 0));
		modes.setOpaque(false);
		objectsButton = modeButton(International.t("Objects"), OBJECTS);
		handlersButton = modeButton(International.t("Handlers"), HANDLERS);
		searchButton = modeButton(International.t("Search"), SEARCH);
		ButtonGroup group = new ButtonGroup();
		group.add(objectsButton); group.add(handlersButton); group.add(searchButton);
		objectsButton.setSelected(true);
		modes.add(objectsButton); modes.add(handlersButton); modes.add(searchButton);
		modes.setAlignmentX(LEFT_ALIGNMENT);
		modes.setMaximumSize(new Dimension(Integer.MAX_VALUE, modes.getPreferredSize().height));
		top.add(modes);
		top.add(Box.createVerticalStrut(8));

		filterLabel = new JLabel();
		filterLabel.setFont(ScriptWorkspace.font(11.5f, Font.PLAIN));
		filterLabel.setForeground(ScriptWorkspace.HEADER_TEXT);
		filterLabel.setAlignmentX(LEFT_ALIGNMENT);
		top.add(filterLabel);
		top.add(Box.createVerticalStrut(3));
		filter = new JTextField(){
			private static final long serialVersionUID = 1L;
			@Override protected void paintComponent(Graphics g){
				super.paintComponent(g);
				if(!getText().isEmpty()) return;
				String hint = placeholder();
				Graphics2D g2 = (Graphics2D)g.create();
				g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
				g2.setColor(IdeTheme.adapt(this, new Color(160, 160, 160)));
				g2.setFont(getFont());
				Insets in = getInsets();
				FontMetrics fm = g2.getFontMetrics();
				g2.drawString(hint, in.left+2, in.top+(getHeight()-in.top-in.bottom-fm.getHeight())/2+fm.getAscent());
				g2.dispose();
			}
		};
		filter.setAlignmentX(LEFT_ALIGNMENT);
		filter.setMaximumSize(new Dimension(Integer.MAX_VALUE, filter.getPreferredSize().height+4));
		top.add(filter);
		top.add(Box.createVerticalStrut(4));
		allBox = new JCheckBox(International.t("Include objects without scripts"));
		allBox.setOpaque(false);
		allBox.setFont(ScriptWorkspace.font(11.5f, Font.PLAIN));
		allBox.setFocusable(false);
		allBox.setAlignmentX(LEFT_ALIGNMENT);
		allBox.addActionListener(e -> rebuildRows());
		top.add(allBox);
		caseBox = new JCheckBox(International.t("Case Sensitive"));
		caseBox.setOpaque(false);
		caseBox.setFont(ScriptWorkspace.font(11.5f, Font.PLAIN));
		caseBox.setFocusable(false);
		caseBox.setAlignmentX(LEFT_ALIGNMENT);
		caseBox.addActionListener(e -> rebuildRows());
		top.add(caseBox);
		add(top, BorderLayout.NORTH);

		list = new JList<Row>(model){
			private static final long serialVersionUID = 1L;
			//rows as wide as the list: long names are cut short, never scrolled sideways
			@Override public boolean getScrollableTracksViewportWidth(){ return true; }
		};
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setSelectionModel(new SkipHeadings());
		list.setCellRenderer(new RowRenderer());
		list.setBackground(ScriptWorkspace.BAR_BACK);
		list.addListSelectionListener(e -> {
			if(e.getValueIsAdjusting() || syncing) return;
			openSelected(false);
		});
		list.addMouseListener(new MouseAdapter(){
			@Override public void mouseClicked(MouseEvent e){
				if(e.getClickCount()==2 && SwingUtilities.isLeftMouseButton(e)) openSelected(true);
			}
			@Override public void mousePressed(MouseEvent e){ if(e.isPopupTrigger()) rowMenu(e); }
			@Override public void mouseReleased(MouseEvent e){ if(e.isPopupTrigger()) rowMenu(e); }
		});
		list.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "hzOpenScript");
		list.getActionMap().put("hzOpenScript", new AbstractAction(){
			private static final long serialVersionUID = 1L;
			public void actionPerformed(ActionEvent e){ openSelected(true); }
		});
		ToolTipManager.sharedInstance().registerComponent(list);
		JScrollPane scroll = new JScrollPane(list, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, ScriptWorkspace.LINE));
		scroll.getViewport().setBackground(ScriptWorkspace.BAR_BACK);
		add(scroll, BorderLayout.CENTER);

		footer = new JLabel(" ");
		footer.setFont(ScriptWorkspace.font(11f, Font.PLAIN));
		footer.setForeground(ScriptWorkspace.DETAIL_TEXT);
		footer.setBorder(BorderFactory.createEmptyBorder(4, 9, 5, 8));
		add(footer, BorderLayout.SOUTH);

		filterTimer = new Timer(200, e -> rebuildRows());
		filterTimer.setRepeats(false);
		filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
			public void insertUpdate(javax.swing.event.DocumentEvent e){ filterTimer.restart(); }
			public void removeUpdate(javax.swing.event.DocumentEvent e){ filterTimer.restart(); }
			public void changedUpdate(javax.swing.event.DocumentEvent e){ filterTimer.restart(); }
		});
		filter.addActionListener(e -> { filterTimer.stop(); rebuildRows(); selectFirst(); });
		//down arrow from the field goes into the list
		filter.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "hzIntoList");
		filter.getActionMap().put("hzIntoList", new AbstractAction(){
			private static final long serialVersionUID = 1L;
			public void actionPerformed(ActionEvent e){ list.requestFocusInWindow(); if(list.getSelectedIndex()<0) selectFirst(); }
		});
		refreshTimer = new Timer(150, e -> refreshNow());
		refreshTimer.setRepeats(false);
		setMode(OBJECTS);
		setPreferredSize(new Dimension(270, 400));
		setMinimumSize(new Dimension(160, 100));
	}

	private JToggleButton modeButton(String text, int which){
		JToggleButton b = ScriptWorkspace.flatToggle(text);
		b.setBorder(BorderFactory.createEmptyBorder(3, 2, 3, 2));
		b.setToolTipText(text);
		b.addActionListener(e -> setMode(which));
		return b;
	}

	private String placeholder(){
		switch(mode){
		case HANDLERS: return "mouseUp, openCard…";
		case SEARCH: return International.t("Text in any script of the stack");
		default: return International.t("Name or script text");
		}
	}

	void setMode(int which){
		mode = which;
		(which==OBJECTS ? objectsButton : which==HANDLERS ? handlersButton : searchButton).setSelected(true);
		filterLabel.setText(which==OBJECTS ? International.t("Name or script text")
				: which==HANDLERS ? International.t("Handler name") : International.t("Find in Stack"));
		allBox.setVisible(which==OBJECTS);
		caseBox.setVisible(which==SEARCH);
		filter.repaint();
		rebuildRows();
		revealCurrent();
	}

	/** Reads the stack's scripts again soon (saved scripts, parts added or removed, the window brought back) */
	void refresh(){ refreshTimer.restart(); }

	void refreshNow(){
		refreshTimer.stop();
		try{
			snapshot = ScriptIndex.snapshot(editor.stack);
		}catch(java.util.ConcurrentModificationException | IndexOutOfBoundsException e){
			//a running script added or removed cards or parts meanwhile: read them again a moment later
			refreshTimer.restart();
			return;
		}
		rebuildRows();
		revealCurrent();
	}

	/** Search mode with text, the field focused (Find in Stack…) */
	void focusSearch(String text){
		if(text!=null && !text.isEmpty()) filter.setText(text);
		setMode(SEARCH);
		filter.requestFocusInWindow();
		filter.selectAll();
	}

	void focusFilter(){
		filter.requestFocusInWindow();
		filter.selectAll();
	}

	private void selectFirst(){
		for(int i=0; i<model.size(); i++){
			if(model.get(i).kind!=Row.HEADER){ list.setSelectedIndex(i); list.ensureIndexIsVisible(i); return; }
		}
	}

	/** Selects the row of the selected tab's script without opening anything */
	void revealCurrent(){
		ScriptArea area = ScriptEditor.selectedArea();
		reveal(area==null ? null : area.object);
	}

	void reveal(OObject obj){
		if(obj==null) return;
		Row sel = list.getSelectedValue();
		if(sel!=null && sel.object==obj) return;
		for(int i=0; i<model.size(); i++){
			Row r = model.get(i);
			if(r.object==obj && r.kind==Row.ITEM){
				syncing = true;
				try{
					list.setSelectedIndex(i);
					list.ensureIndexIsVisible(i);
				}finally{
					syncing = false;
				}
				return;
			}
		}
		syncing = true;
		try{ list.clearSelection(); }finally{ syncing = false; }
	}

	/** Opens the selected row's script: in the preview tab, or a tab of its own when kept (double-click, Return) */
	void openSelected(boolean keep){
		Row r = list.getSelectedValue();
		if(r==null || r.object==null) return;
		if(!ScriptWorkspaceSupport.exists(editor.stack, r.object)){ refresh(); return; }
		if(r.match!=null){
			ScriptEditor.showMatch(r.match, !keep, keep);
			return;
		}
		ScriptArea area = ScriptEditor.openIn(editor.ownerFrame(), r.object, -1, true, !keep, keep);
		if(area!=null && r.line>=0) area.jumpToHandler(r.line);
	}

	/** A row's menu: open it in a tab of its own; for a background, the cards on it (a shared background is listed once) */
	private void rowMenu(MouseEvent e){
		int index = list.locationToIndex(e.getPoint());
		if(index<0 || !list.getCellBounds(index, index).contains(e.getPoint())) return;
		Row r = model.get(index);
		if(r.object==null) return;
		list.setSelectedIndex(index);
		JPopupMenu menu = new JPopupMenu();
		JMenuItem keep = new JMenuItem(International.t("Open in a Tab of Its Own"));
		keep.addActionListener(a -> openSelected(true));
		menu.add(keep);
		OBackground bg = r.object instanceof OBackground ? (OBackground)r.object : null;
		if(bg!=null){
			JMenu cards = new JMenu(International.t("Cards on This Background"));
			int n = 0;
			for(OObject o : ScriptEditor.scriptedObjects(editor.stack)){
				if(!(o instanceof OCard) || ((OCard)o).getBg()!=bg) continue;
				if(++n>60){ JMenuItem more = new JMenuItem("…"); more.setEnabled(false); cards.add(more); break; }
				ScriptIndex.Item item = snapshot==null ? null : snapshot.item(o);
				int handlers = item==null ? 0 : item.handlers.size();
				JMenuItem mi = new JMenuItem(ScriptIndex.label(o)+(handlers>0 ? "  · "+handlers : ""));
				mi.addActionListener(a -> ScriptEditor.openIn(editor.ownerFrame(), o, -1, true, true, true));
				cards.add(mi);
			}
			if(n==0) cards.setEnabled(false);
			menu.add(cards);
		}
		menu.show(list, e.getX(), e.getY());
	}

	/** The list repainted: unsaved and error marks follow the open scripts */
	void marksChanged(){ list.repaint(); }

	/** A script was edited: its handlers are read again from the editor's text, so new and renamed ones show at once */
	void scriptEdited(ScriptArea area){
		if(snapshot!=null && area!=null && area.object!=null && snapshot.update(area.object)) rebuildRows();
		else marksChanged();
	}

	//------------------------------------------------------------ rows

	void rebuildRows(){
		if(snapshot==null) snapshot = ScriptIndex.snapshot(editor.stack);
		Row keep = list.getSelectedValue();
		ArrayList<Row> rows;
		String q = filter.getText().strip();
		switch(mode){
		case HANDLERS: rows = handlerRows(q); break;
		case SEARCH: rows = searchRows(q); break;
		default: rows = objectRows(q);
		}
		syncing = true;
		try{
			model.clear();
			for(Row r : rows) model.addElement(r);
			if(keep!=null){
				for(int i=0; i<model.size(); i++){
					Row r = model.get(i);
					if(r.kind!=Row.HEADER && r.object==keep.object && r.line==keep.line && r.kind==keep.kind){ list.setSelectedIndex(i); break; }
				}
			}
		}finally{
			syncing = false;
		}
	}

	private static boolean contains(String text, String q){
		return text!=null && text.toLowerCase(Locale.ROOT).contains(q);
	}

	private boolean hasOpenArea(OObject obj){ return ScriptEditor.areaFor(obj)!=null; }

	ArrayList<Row> objectRows(String query){
		ArrayList<Row> rows = new ArrayList<Row>();
		String q = query.toLowerCase(Locale.ROOT);
		boolean all = allBox.isSelected();
		int scripts = 0, handlers = 0;
		for(ScriptIndex.Group g : snapshot.groups){
			ArrayList<Row> items = new ArrayList<Row>();
			for(ScriptIndex.Item item : g.items){
				if(!all && !item.hasScript() && !hasOpenArea(item.object)) continue;
				String title = ScriptIndex.label(item.object);
				String detail = item.object instanceof OCardBase || item.object instanceof OStack ? detail(item.object) : partDetail(item.object);
				if(!q.isEmpty() && !contains(title, q) && !contains(detail, q) && !linesContain(item.lines, q)) continue;
				Row r = new Row(Row.ITEM, 1, title, detail, item.object, -1);
				r.badge = Integer.toString(item.handlers.size());
				items.add(r);
				if(item.hasScript()) scripts++;
				handlers += item.handlers.size();
			}
			if(items.isEmpty()) continue;
			String head = g.owner instanceof OStack ? International.tc("script", "Stack") : ScriptIndex.label(g.owner);
			rows.add(new Row(Row.HEADER, 0, head, null, g.owner, -1));
			rows.addAll(items);
		}
		if(rows.isEmpty()) rows.add(new Row(Row.HEADER, 0, q.isEmpty() ? International.t("No scripts in this stack yet") : International.t("Nothing matches"), null, null, -1));
		footer.setText(International.t("{0} scripts · {1} handlers", scripts, handlers));
		footer.setToolTipText(International.t("The number by each script is how many handlers it defines itself"));
		return rows;
	}

	private static boolean linesContain(String[] lines, String q){
		for(String l : lines) if(contains(l, q)) return true;
		return false;
	}

	/** Under its owner's heading: the part's id and the panel it is in */
	static String partDetail(OObject obj){
		String d = "id "+obj.id;
		OPanel panel = ScriptIndex.panelOf(obj);
		if(panel!=null) d += "  · "+International.t("in {0}", ScriptIndex.label(panel));
		return d;
	}

	/** The second line of an object row */
	String detail(OObject obj){
		if(obj instanceof OStack){
			OStack st = (OStack)obj;
			return International.t("{0} cards", st.cardIdList.size())+"  · "+International.t("{0} backgrounds", st.bgCacheList.size());
		}
		if(obj instanceof OBackground){
			Integer n = snapshot==null ? null : snapshot.cardsOnBackground.get(obj);
			return "id "+obj.id+"  · "+International.t("{0} cards", n==null ? 0 : n);
		}
		if(obj instanceof OCard){
			OBackground bg = ((OCard)obj).getBg();
			return "id "+obj.id+(bg==null ? "" : "  · "+ScriptIndex.label(bg));
		}
		return ScriptIndex.location(obj);
	}

	ArrayList<Row> handlerRows(String query){
		ArrayList<Row> rows = new ArrayList<Row>();
		String q = query.toLowerCase(Locale.ROOT);
		ScriptArea area = ScriptEditor.selectedArea();
		OObject from = area==null ? null : area.object;
		int names = 0;
		for(Map.Entry<String,ArrayList<ScriptIndex.Site>> e : snapshot.handlerSites.entrySet()){
			ArrayList<ScriptIndex.Site> sites = e.getValue();
			if(!q.isEmpty() && !e.getKey().contains(q)) continue;
			names++;
			ScriptIndex.Handler first = sites.get(0).handler;
			Row head = new Row(Row.HEADER, 0, first.name, null, null, -1);
			head.badge = Integer.toString(sites.size());
			rows.add(head);
			for(ScriptIndex.Site site : sites){
				OObject obj = site.item.object;
				StringBuilder d = new StringBuilder();
				d.append(site.handler.keyword()).append(" · ").append(International.t("line {0}", site.handler.line+1));
				if(site.handler.pass==ScriptIndex.PASS_ALWAYS) d.append(" · pass");
				else if(site.handler.pass==ScriptIndex.PASS_MAYBE) d.append(" · ").append(International.t("may pass"));
				if(from!=null && obj!=from && ScriptIndex.onPathFrom(from, obj)) d.append(" · ").append(International.t("on this script's path"));
				else if(obj==from) d.append(" · ").append(International.t("this script"));
				OObject own = ScriptIndex.owner(obj);
				String title = own==null || own instanceof OStack ? ScriptIndex.label(obj) : ScriptIndex.label(obj)+"  ‹ "+ScriptIndex.label(own);
				rows.add(new Row(Row.ITEM, 1, title, d.toString(), obj, site.handler.line));
			}
		}
		if(rows.isEmpty()) rows.add(new Row(Row.HEADER, 0, q.isEmpty() ? International.t("No handlers in this stack yet") : International.t("Nothing matches"), null, null, -1));
		footer.setText(International.t("{0} handler names", names));
		footer.setToolTipText(International.t("The number by each handler name is how many scripts define it"));
		return rows;
	}

	ArrayList<Row> searchRows(String query){
		ArrayList<Row> rows = new ArrayList<Row>();
		footer.setToolTipText(null);
		if(query.isEmpty()){
			rows.add(new Row(Row.HEADER, 0, International.t("Type text to find in every script"), null, null, -1));
			footer.setText(International.t("Unsaved changes are searched too"));
			return rows;
		}
		editor.FindStr = query;
		ArrayList<ScriptEditor.StackMatch> matches = ScriptEditor.findInStack(editor.stack, query, caseBox.isSelected());
		LinkedHashMap<OObject,ArrayList<ScriptEditor.StackMatch>> byObject = new LinkedHashMap<OObject,ArrayList<ScriptEditor.StackMatch>>();
		for(int i=0; i<matches.size() && i<MAX_MATCHES; i++){
			ScriptEditor.StackMatch m = matches.get(i);
			byObject.computeIfAbsent(m.object, k -> new ArrayList<ScriptEditor.StackMatch>()).add(m);
		}
		for(Map.Entry<OObject,ArrayList<ScriptEditor.StackMatch>> e : byObject.entrySet()){
			OObject obj = e.getKey();
			Row objRow = new Row(Row.ITEM, 0, ScriptIndex.label(obj), detail(obj), obj, -1);
			objRow.badge = Integer.toString(e.getValue().size());
			rows.add(objRow);
			ArrayList<ScriptIndex.Handler> handlers = ScriptIndex.handlers(ScriptEditor.scriptLinesOf(obj));
			ScriptIndex.Handler shown = null;
			boolean first = true;
			for(ScriptEditor.StackMatch m : e.getValue()){
				ScriptIndex.Handler h = ScriptIndex.handlerAt(handlers, m.line);
				if(first || h!=shown){
					rows.add(new Row(Row.HEADER, 1, h==null ? International.t("outside handlers") : h.keyword()+" "+h.name, null, null, -1));
					shown = h;
					first = false;
				}
				Row r = new Row(Row.MATCH, 2, matchHtml(m), null, obj, m.line);
				r.match = m;
				rows.add(r);
			}
		}
		if(matches.isEmpty()){
			rows.add(new Row(Row.HEADER, 0, International.t("Not found."), null, null, -1));
			footer.setText(International.t("Unsaved changes are searched too"));
		}
		else footer.setText(International.t("{0} found in {1} scripts", matches.size(), byObject.size())
				+(matches.size()>MAX_MATCHES ? "  "+International.t("(first {0} shown)", MAX_MATCHES) : ""));
		return rows;
	}

	/** A found line with the found text marked: line number, then the line without its indentation */
	static String matchHtml(ScriptEditor.StackMatch m){
		String line = m.lineText;
		int indent = 0;
		while(indent<line.length() && (line.charAt(indent)==' ' || line.charAt(indent)=='\t' || line.charAt(indent)=='\u3000')) indent++;
		int from = Math.max(indent, Math.min(m.column, line.length()));
		int to = Math.max(from, Math.min(m.column+m.length, line.length()));
		String before = line.substring(indent, from);
		if(before.length()>40) before = "…"+before.substring(before.length()-38);
		return "<html><nobr><font color=\"#888888\">"+(m.line+1)+"</font>&nbsp;&nbsp;"+ScriptWorkspace.html(before)
				+"<span style=\"background-color:#fff0a8\"><b>"+ScriptWorkspace.html(line.substring(from, to))+"</b></span>"
				+ScriptWorkspace.html(line.substring(to))+"</nobr></html>";
	}

	/** A heading is never the selected row: moving onto one goes on to the next row in that direction */
	private final class SkipHeadings extends DefaultListSelectionModel {
		private static final long serialVersionUID = 1L;
		SkipHeadings(){ setSelectionMode(SINGLE_SELECTION); }
		@Override public void setSelectionInterval(int a, int b){
			int row = b;
			if(row>=0 && row<model.size() && model.get(row).kind==Row.HEADER){
				int lead = getLeadSelectionIndex();
				int dir = row>=lead ? 1 : -1;
				int r = row;
				while(r>=0 && r<model.size() && model.get(r).kind==Row.HEADER) r += dir;
				if(r<0 || r>=model.size()){
					r = row;
					while(r>=0 && r<model.size() && model.get(r).kind==Row.HEADER) r -= dir;
				}
				if(r<0 || r>=model.size()) return;
				row = r;
			}
			super.setSelectionInterval(row, row);
		}
	}

	/** Two lines per object (name and where it is), a count, the unsaved and error marks */
	private final class RowRenderer extends JPanel implements ListCellRenderer<Row> {
		private static final long serialVersionUID = 1L;
		final JLabel title = new JLabel();
		final JLabel detail = new JLabel();
		final JLabel badge = new JLabel();
		final JLabel mark = new JLabel();
		RowRenderer(){
			super(new BorderLayout(4, 0));
			//(not a BoxLayout: in a renderer it keeps the sizes of the row painted before and cuts names short)
			JPanel text = new JPanel(new BorderLayout(0, 1));
			text.setOpaque(false);
			text.setMinimumSize(new Dimension(10, 10));
			text.add(title, BorderLayout.NORTH);
			text.add(detail, BorderLayout.CENTER);
			add(text, BorderLayout.CENTER);
			JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 3, 0));
			right.setOpaque(false);
			right.add(mark);
			right.add(badge);
			add(right, BorderLayout.EAST);
			detail.setFont(ScriptWorkspace.font(11f, Font.PLAIN));
			badge.setFont(ScriptWorkspace.font(11f, Font.PLAIN));
			mark.setFont(ScriptWorkspace.font(11f, Font.BOLD));
		}
		public Component getListCellRendererComponent(JList<? extends Row> l, Row r, int index, boolean selected, boolean focus){
			boolean header = r.kind==Row.HEADER;
			title.setText(r.title==null || r.title.isEmpty() ? " " : r.title);
			title.setFont(header ? ScriptWorkspace.font(11.5f, r.indent==0 ? Font.BOLD : Font.PLAIN)
					: r.kind==Row.MATCH ? new Font(PCARD.scriptFont, Font.PLAIN, 12) : ScriptWorkspace.font(13f, Font.PLAIN));
			title.setForeground(IdeTheme.adapt(l, header ? ScriptWorkspace.HEADER_TEXT : selected ? ScriptWorkspace.SELECTED_TEXT : Color.BLACK));
			detail.setVisible(r.detail!=null && !r.detail.isEmpty());
			detail.setText(r.detail==null ? "" : r.detail);
			detail.setForeground(IdeTheme.adapt(l, selected ? ScriptWorkspace.SELECTED_TEXT : ScriptWorkspace.DETAIL_TEXT));
			badge.setText(r.badge==null ? "" : r.badge);
			badge.setForeground(IdeTheme.adapt(l, header ? ScriptWorkspace.HEADER_TEXT : ScriptWorkspace.DETAIL_TEXT));
			String m = "";
			mark.setToolTipText(null);
			if(!header && r.kind==Row.ITEM && r.object!=null){
				ScriptArea area = ScriptEditor.areaFor(r.object);
				boolean unsaved = area!=null && !area.saved;
				boolean error = r.object.lastErrorLine>=0 || (area!=null && area.errorCount()>0);
				if(error){ m = "!"; mark.setForeground(IdeTheme.adapt(l, new Color(190, 30, 30))); }
				else if(unsaved){ m = "●"; mark.setForeground(IdeTheme.adapt(l, new Color(40, 90, 190))); }
				if(area!=null && unsaved && mode==OBJECTS) badge.setText(Integer.toString(ScriptArea.listHandlers(area.getText()).size()));
			}
			mark.setText(m);
			int left = 8+r.indent*12;
			int topPad = header ? (r.indent==0 && index>0 ? 9 : 4) : 4;
			setBorder(BorderFactory.createEmptyBorder(topPad, left, header ? 2 : 4, 8));
			setOpaque(true);
			setBackground(IdeTheme.adapt(l, selected && !header ? ScriptWorkspace.SELECTED_BACK : ScriptWorkspace.BAR_BACK));
			String tip = null;
			if(r.kind==Row.ITEM && r.object!=null){
				ScriptArea area = ScriptEditor.areaFor(r.object);
				if(r.object.lastErrorLine>=0) tip = International.t("Error (line {0}): {1}", r.object.lastErrorLine+1, r.object.lastErrorMessage==null ? "" : r.object.lastErrorMessage);
				else if(area!=null && !area.saved) tip = International.t("Not saved yet");
			}
			setToolTipText(tip);
			return this;
		}
	}
}

//---------------------------------------------------------------------------------------------------------------- jump bar

/** Above the script: back/forward, Stack ＞ Card “Q” ＞ Button “Answer” ＞ handler, and the workspace switches */
class ScriptJumpBar extends JPanel {
	private static final long serialVersionUID = 1L;
	final ScriptEditor editor;
	final JButton backButton, forwardButton;
	final JPanel crumbs;
	final JToggleButton listToggle, pathToggle;
	final JButton referenceButton;
	final JButton historyButton;

	ScriptJumpBar(ScriptEditor editor, JComponent handlerPopup){
		super(new BorderLayout(4, 0));
		this.editor = editor;
		setBackground(Color.WHITE);
		setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(0, 0, 1, 0, ScriptWorkspace.LINE),
				BorderFactory.createEmptyBorder(3, 4, 3, 6)));
		boolean mac = System.getProperty("os.name").toLowerCase().startsWith("mac os x");
		JPanel nav = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		nav.setOpaque(false);
		backButton = ScriptWorkspace.flatButton("‹");
		backButton.setFont(ScriptWorkspace.font(17f, Font.PLAIN));
		backButton.setToolTipText(International.t("Back")+" ("+(mac ? "⌘[" : "Ctrl+[")+")");
		backButton.addActionListener(e -> editor.navigation.goBack());
		forwardButton = ScriptWorkspace.flatButton("›");
		forwardButton.setFont(ScriptWorkspace.font(17f, Font.PLAIN));
		forwardButton.setToolTipText(International.t("Forward")+" ("+(mac ? "⌘]" : "Ctrl+]")+")");
		forwardButton.addActionListener(e -> editor.navigation.goForward());
		//the back button's menu (right-click, also while there is no place to go back to): the places on the back list and the
		//scripts seen lately
		backButton.addMouseListener(new MouseAdapter(){
			@Override public void mousePressed(MouseEvent e){ if(e.isPopupTrigger()) showHistory(e); }
			@Override public void mouseReleased(MouseEvent e){ if(e.isPopupTrigger()) showHistory(e); }
		});
		nav.add(backButton);
		nav.add(forwardButton);
		add(nav, BorderLayout.WEST);

		crumbs = new JPanel();
		crumbs.setLayout(new BoxLayout(crumbs, BoxLayout.X_AXIS));
		crumbs.setOpaque(false);
		handlerPopup.setMaximumSize(handlerPopup.getPreferredSize());
		handlerPopup.setMinimumSize(handlerPopup.getPreferredSize());
		handlerPopup.setAlignmentY(CENTER_ALIGNMENT);
		add(crumbs, BorderLayout.CENTER);
		this.handlerPopup = handlerPopup;

		JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
		right.setOpaque(false);
		listToggle = toggle(International.t("List"), International.t("Show Script List")+" ("+(mac ? "⌘0" : "Ctrl+0")+")");
		listToggle.addActionListener(e -> editor.setBrowserVisible(listToggle.isSelected()));
		pathToggle = toggle(International.t("Path"), International.t("Show Message Path"));
		pathToggle.addActionListener(e -> editor.setPathVisible(pathToggle.isSelected()));
		referenceButton = ScriptWorkspace.flatButton(PCARD.pc.intl.getDialogText("Reference"));
		referenceButton.setToolTipText(PCARD.pc.intl.getText("HyperZebraTalk Reference")+" ("+(mac ? "⇧⌘K" : "Ctrl+Shift+K")+")");
		referenceButton.addActionListener(e -> editor.showReference());
		historyButton = ScriptWorkspace.flatButton(International.t("Changes & History"));
		historyButton.setToolTipText(International.t("Compare with the saved code and earlier saves, and take a version back"));
		historyButton.addActionListener(e -> editor.showHistory());
		right.add(historyButton);
		right.add(listToggle);
		right.add(pathToggle);
		right.add(referenceButton);
		add(right, BorderLayout.EAST);
	}
	private final JComponent handlerPopup;

	private static JToggleButton toggle(String text, String tip){
		JToggleButton b = ScriptWorkspace.flatToggle(text);
		b.setToolTipText(tip);
		return b;
	}

	private void showHistory(MouseEvent e){
		JPopupMenu menu = new JPopupMenu();
		editor.fillRecentMenu(menu);
		menu.show(backButton, 0, backButton.getHeight());
	}

	/** The selected script's place: its owners from the stack down, then the handler pop-up */
	void update(ScriptArea area){
		crumbs.removeAll();
		if(area!=null && area.object!=null){
			ArrayList<OObject> chain = ScriptIndex.ownerChain(area.object);
			for(int i=0; i<chain.size(); i++){
				OObject o = chain.get(i);
				String text = o instanceof OStack ? (o.name==null || o.name.isEmpty() ? ScriptIndex.label(o) : o.name) : ScriptIndex.label(o);
				JButton b = ScriptWorkspace.flatButton(text);
				b.setMinimumSize(new Dimension(36, b.getPreferredSize().height));
				if(o==area.object){
					b.setFont(ScriptWorkspace.font(12.5f, Font.BOLD));
					b.setToolTipText(International.t("Reveal in Script List"));
					b.addActionListener(e -> editor.revealInList());
				}
				else{
					b.setToolTipText(International.t("Open the script of {0}", ScriptIndex.label(o)));
					b.addActionListener(e -> ScriptEditor.openIn(editor.ownerFrame(), o, -1, true, true, true));
				}
				crumbs.add(b);
				crumbs.add(separator());
			}
		}
		crumbs.add(handlerPopup);
		crumbs.add(Box.createHorizontalGlue());
		backButton.setEnabled(editor.navigation.canGoBack());
		forwardButton.setEnabled(editor.navigation.canGoForward());
		crumbs.revalidate();
		crumbs.repaint();
	}

	void navigationChanged(){
		backButton.setEnabled(editor.navigation.canGoBack());
		forwardButton.setEnabled(editor.navigation.canGoForward());
	}

	private static JLabel separator(){
		JLabel l = new JLabel("›");
		l.setForeground(new Color(150, 150, 150));
		l.setFont(ScriptWorkspace.font(13f, Font.PLAIN));
		l.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 1));
		return l;
	}
}

//---------------------------------------------------------------------------------------------------------------- message path

/** Below the script: where a message from the script being edited goes, predicted from the scripts or as it last ran */
class MessagePathPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	final ScriptEditor editor;
	final JLabel subject = new JLabel();
	final JComboBox<String> messageBox = new JComboBox<String>();
	final JToggleButton predictedButton, asRunButton;
	final JComboBox<EventItem> eventBox = new JComboBox<EventItem>();
	final JPanel steps = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
	final JLabel note = new JLabel();
	/** The message chosen in the pop-up instead of the handler at the insertion point (until another script is selected) */
	private String chosenMessage;
	private boolean updatingBox;
	private final Timer updateTimer;
	private int shownTraceVersion = -1;
	/** what the strip shows now, for tests */
	ArrayList<ScriptIndex.Step> shown = new ArrayList<ScriptIndex.Step>();

	static class EventItem {
		final MessagePathTrace.Event event;
		EventItem(MessagePathTrace.Event event){ this.event = event; }
		@Override public String toString(){
			if(event==null) return International.t("Latest");
			return new SimpleDateFormat("HH:mm:ss").format(new Date(event.time))+"  "+ScriptIndex.spelling(event)+" → "+ScriptIndex.label(event.target);
		}
	}

	/** The title; its tooltip says what the path shown is (that was a line of its own under the path) */
	private final JLabel title = new JLabel(International.t("Message Path"));

	/**
	 * One row under the script (it was three, about 140 px: a heading, stops 58 px high with a scroll bar, a line of
	 * explanation): the message to follow, the stops in a line, Predicted / As Run. A stop's state shows in how it is drawn
	 * (a handler: blue edge; where the message ends: filled; not reached: grey; an error: red) and in its tooltip in words;
	 * stops that do not fit grow narrower ("…"), no scroll bar.
	 */
	MessagePathPanel(ScriptEditor editor){
		super(new BorderLayout(8, 0));
		this.editor = editor;
		setBackground(ScriptWorkspace.BAR_BACK);
		setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(1, 0, 0, 0, ScriptWorkspace.LINE),
				BorderFactory.createEmptyBorder(4, 10, 4, 10)));

		JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		left.setOpaque(false);
		title.setFont(ScriptWorkspace.font(12f, Font.BOLD));
		left.add(title);
		subject.setFont(ScriptWorkspace.font(12f, Font.PLAIN));
		subject.setForeground(new Color(70, 70, 70));
		messageBox.setEditable(true);
		messageBox.setFont(ScriptWorkspace.font(12f, Font.PLAIN));
		messageBox.setPrototypeDisplayValue("mouseLeave"); //(a longer one scrolls in its box: the stops have the room)
		messageBox.setToolTipText(International.t("The message to follow (the handler at the insertion point unless you choose one)"));
		messageBox.addActionListener(e -> {
			if(updatingBox) return;
			Object v = messageBox.getEditor().getItem();
			String m = v==null ? "" : v.toString().strip();
			chosenMessage = m.isEmpty() ? null : m;
			update();
		});
		left.add(messageBox);
		eventBox.setFont(ScriptWorkspace.font(12f, Font.PLAIN));
		eventBox.setPrototypeDisplayValue(new EventItem(null){ @Override public String toString(){ return "00:00:00  closeBackground → Button"; } });
		eventBox.addActionListener(e -> { if(!updatingBox) update(); });
		left.add(eventBox);
		add(left, BorderLayout.WEST);

		JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
		right.setOpaque(false);
		predictedButton = segment(International.t("Predicted"));
		asRunButton = segment(International.t("As Run"));
		predictedButton.setToolTipText(International.t("The path the code being edited predicts"));
		asRunButton.setToolTipText(International.t("The path as the message really went"));
		ButtonGroup g = new ButtonGroup();
		g.add(predictedButton); g.add(asRunButton);
		predictedButton.setSelected(true);
		predictedButton.addActionListener(e -> update());
		asRunButton.addActionListener(e -> update());
		right.add(predictedButton);
		right.add(asRunButton);
		add(right, BorderLayout.EAST);

		steps.setLayout(new ShrinkRow());
		steps.setOpaque(false);
		add(steps, BorderLayout.CENTER);

		note.setFont(ScriptWorkspace.font(11f, Font.PLAIN));
		note.setForeground(ScriptWorkspace.DETAIL_TEXT);
		note.addPropertyChangeListener("text", e -> title.setToolTipText(note.getText()==null || note.getText().isBlank() ? null : note.getText()));

		updateTimer = new Timer(180, e -> update());
		updateTimer.setRepeats(false);
		MessagePathTrace.listener = () -> {
			if(isShowing() && asRunButton.isSelected() && MessagePathTrace.version()!=shownTraceVersion) update();
		};
	}

	/** The stops in a row at their width; when they do not fit, the stops (not the arrows) narrower */
	static final class ShrinkRow implements LayoutManager {
		static final int MIN_STOP = 34;
		/** The widest any of these widths may be for all to take {@code room} at most (the narrow ones as they are) */
		static int capFor(java.util.List<Integer> widths, int room){
			java.util.List<Integer> w = new ArrayList<Integer>(widths);
			java.util.Collections.sort(w);
			int left = Math.max(0, room), n = w.size();
			for(int i=0; i<n; i++){
				int each = left/(n-i);
				if(w.get(i) > each) return each;
				left -= w.get(i);
			}
			return Integer.MAX_VALUE;
		}
		@Override public void addLayoutComponent(String name, Component c){}
		@Override public void removeLayoutComponent(Component c){}
		@Override public Dimension preferredLayoutSize(Container p){
			int w = 0, h = 0;
			for(Component c : p.getComponents()){ Dimension d = c.getPreferredSize(); w += d.width; h = Math.max(h, d.height); }
			Insets in = p.getInsets();
			return new Dimension(w+in.left+in.right, h+in.top+in.bottom);
		}
		@Override public Dimension minimumLayoutSize(Container p){ return new Dimension(0, preferredLayoutSize(p).height); }
		@Override public void layoutContainer(Container p){
			Insets in = p.getInsets();
			int room = p.getWidth()-in.left-in.right, h = p.getHeight()-in.top-in.bottom;
			int fixed = 0, flexible = 0;
			for(Component c : p.getComponents()){ int w = c.getPreferredSize().width; if(c instanceof StepBox) flexible += w; else fixed += w; }
			// not enough room: first the stops the message does not reach (grey) narrower, then the others; of each the widest
			// first, to a width all can have (short ones such as "Stack" stay whole)
			int lowCap = Integer.MAX_VALUE, highCap = Integer.MAX_VALUE;
			if(flexible > room-fixed){
				java.util.List<Integer> low = new ArrayList<Integer>(), high = new ArrayList<Integer>();
				int highNeed = 0;
				for(Component c : p.getComponents()) if(c instanceof StepBox sb){
					int w = c.getPreferredSize().width;
					if(sb.step.state==ScriptIndex.NOT_REACHED) low.add(w); else { high.add(w); highNeed += w; }
				}
				int avail = Math.max(0, room-fixed);
				if(highNeed+low.size()*MIN_STOP <= avail) lowCap = capFor(low, avail-highNeed);
				else { lowCap = MIN_STOP; highCap = capFor(high, avail-low.size()*MIN_STOP); }
			}
			int x = in.left;
			for(Component c : p.getComponents()){
				Dimension d = c.getPreferredSize();
				int cap = c instanceof StepBox sb && sb.step.state==ScriptIndex.NOT_REACHED ? lowCap : highCap;
				int w = c instanceof StepBox ? Math.max(Math.min(d.width, MIN_STOP), Math.min(d.width, cap)) : Math.min(d.width, Math.max(0, room-x+in.left));
				c.setBounds(x, in.top+Math.max(0, (h-d.height)/2), w, Math.min(h, d.height));
				x += w;
			}
		}
	}

	private static JToggleButton segment(String text){
		return ScriptWorkspace.flatToggle(text);
	}

	/** Another script was selected: follow its handler at the insertion point again */
	void scriptSelected(){
		chosenMessage = null;
		scheduleUpdate();
	}

	void scheduleUpdate(){ if(isShowing()) updateTimer.restart(); }

	void update(){
		updateTimer.stop();
		ScriptArea area = ScriptEditor.selectedArea();
		OObject obj = area==null ? null : area.object;
		boolean asRun = asRunButton.isSelected();
		eventBox.setVisible(asRun);
		messageBox.setVisible(!asRun);
		ArrayList<ScriptIndex.Step> path;
		OObject target;
		String message;
		if(asRun){
			ArrayList<MessagePathTrace.Event> events = MessagePathTrace.recent();
			shownTraceVersion = MessagePathTrace.version();
			EventItem sel = (EventItem)eventBox.getSelectedItem();
			updatingBox = true;
			try{
				eventBox.removeAllItems();
				eventBox.addItem(new EventItem(null));
				for(MessagePathTrace.Event e : events) eventBox.addItem(new EventItem(e));
				MessagePathTrace.Event pick = null;
				if(sel!=null && sel.event!=null){
					for(int i=1; i<eventBox.getItemCount(); i++){
						MessagePathTrace.Event e = eventBox.getItemAt(i).event;
						if(e.serial==sel.event.serial && e.message.equals(sel.event.message)){ eventBox.setSelectedIndex(i); pick = e; break; }
					}
				}
				if(pick==null){
					eventBox.setSelectedIndex(0);
					//the latest run of a message that went through this script, else the latest of all
					for(MessagePathTrace.Event e : events){
						if(obj==null) break;
						for(MessagePathTrace.Visit v : e.visits) if(v.object==obj){ pick = e; break; }
						if(pick!=null) break;
					}
					if(pick==null && !events.isEmpty()) pick = events.get(0);
				}
				if(pick==null){
					eventBox.setVisible(false); //(only "Latest" in it: the room is the words')
					subject.setText(International.t("Nothing has run yet"));
					note.setText(International.t("Use the stack (click, go to a card…): each message's handlers are shown here in the order they ran."));
					showSteps(new ArrayList<ScriptIndex.Step>(), null);
					return;
				}
				path = ScriptIndex.fromRun(pick);
				target = pick.target;
				message = ScriptIndex.spelling(pick);
			}finally{
				updatingBox = false;
			}
			subject.setText(ScriptIndex.label(target)+" → "+message);
			note.setText(International.t("As it ran: the handlers that took the message, in order. Between them it went on without a handler."));
		}
		else{
			if(obj==null){
				showSteps(new ArrayList<ScriptIndex.Step>(), null);
				subject.setText(" ");
				note.setText(" ");
				return;
			}
			ScriptIndex.Handler at = ScriptWorkspaceSupport.handlerAtCaret(area);
			boolean function = false;
			if(chosenMessage!=null) message = chosenMessage;
			else if(at!=null){ message = at.name; function = at.function; }
			else message = ScriptIndex.defaultMessage(obj);
			if(chosenMessage!=null && at!=null && at.name.equalsIgnoreCase(chosenMessage)) function = at.function;
			fillMessageBox(area, message);
			target = obj;
			path = ScriptIndex.predict(obj, message, function);
			subject.setText(ScriptIndex.label(obj)+" → "+message);
			note.setText(International.t("Predicted from the code being edited. A conditional pass, send, do and what changes while it runs show in As Run."));
		}
		showSteps(path, target);
	}

	private void fillMessageBox(ScriptArea area, String message){
		updatingBox = true;
		try{
			messageBox.removeAllItems();
			java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<String>();
			for(ScriptIndex.Handler h : ScriptIndex.handlers(area.getText().split("\n", -1))) names.add(h.name);
			for(String m : new String[]{"mouseUp", "mouseDown", "mouseEnter", "mouseLeave", "openCard", "closeCard",
					"openBackground", "openStack", "closeStack", "keyDown", "returnInField", "idle"}) names.add(m);
			for(String n : names) messageBox.addItem(n);
			messageBox.getEditor().setItem(message);
			messageBox.setSelectedItem(message);
		}finally{
			updatingBox = false;
		}
	}

	private void showSteps(ArrayList<ScriptIndex.Step> path, OObject target){
		shown = path;
		steps.removeAll();
		ScriptArea area = ScriptEditor.selectedArea();
		OObject editing = area==null ? null : area.object;
		if(path.isEmpty() && note.getText()!=null && !note.getText().isBlank() && asRunButton.isSelected()){
			// nothing to show: why, in its place (nothing has run yet: use the stack)
			JLabel why = new JLabel(subject.getText()+" — "+note.getText());
			why.setFont(ScriptWorkspace.font(11.5f, Font.PLAIN));
			why.setForeground(ScriptWorkspace.DETAIL_TEXT);
			why.setToolTipText(note.getText());
			steps.add(why);
		}
		for(int i=0; i<path.size(); i++){
			if(i>0){
				JLabel arrow = new JLabel("→");
				arrow.setForeground(new Color(160, 160, 160));
				arrow.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
				arrow.setFont(ScriptWorkspace.font(12f, Font.PLAIN));
				steps.add(arrow);
			}
			steps.add(new StepBox(i+1, path.get(i), target, path.get(i).object!=null && path.get(i).object==editing));
		}
		steps.revalidate();
		steps.repaint();
	}

	/** One stop on one line: its number and object; what happens there in how it is drawn and in its tooltip; click to read
	 *  its handler */
	final class StepBox extends JLabel {
		private static final long serialVersionUID = 1L;
		final ScriptIndex.Step step;
		final Color border, fill;
		final boolean strong;
		StepBox(int number, ScriptIndex.Step step, OObject target, boolean editing){
			super();
			this.step = step;
			int s = step.state;
			boolean handler = s==ScriptIndex.DEFINED_PASS || s==ScriptIndex.DEFINED_MAYBE_PASS || s==ScriptIndex.DEFINED_ENDS
					|| s==ScriptIndex.RAN_PASSED || s==ScriptIndex.RAN_ENDED;
			boolean off = s==ScriptIndex.NOT_REACHED;
			boolean ends = s==ScriptIndex.DEFINED_ENDS || s==ScriptIndex.RAN_ENDED;
			border = s==ScriptIndex.RAN_ERROR ? new Color(200, 50, 50) : handler ? new Color(96, 132, 210) : new Color(200, 200, 200);
			fill = off ? new Color(250, 250, 250) : ends ? new Color(226, 235, 252) : Color.WHITE;
			strong = ends || editing;
			setText(ScriptIndex.label(step.object)); //(no ① ② …: the arrows say the order, and the room is the names')
			setFont(ScriptWorkspace.font(12f, editing ? Font.BOLD : Font.PLAIN));
			setForeground(off ? new Color(150, 150, 150) : handler ? new Color(40, 70, 150) : Color.BLACK);
			setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
			getAccessibleContext().setAccessibleDescription(ScriptIndex.stateText(step));
			StringBuilder tip = new StringBuilder("<html><b>").append(number).append(". ").append(ScriptWorkspace.html(ScriptIndex.label(step.object))).append("</b>");
			tip.append("<br>").append(ScriptWorkspace.html(ScriptIndex.stateText(step)));
			if(step.role!=null) tip.append("<br><i>").append(ScriptWorkspace.html(step.role)).append("</i>");
			if(step.object!=null){
				tip.append("<br>me: ").append(ScriptWorkspace.html(ScriptIndex.label(step.object)));
				tip.append("<br>the target: ").append(ScriptWorkspace.html(ScriptIndex.label(target)));
				if(step.handler!=null){
					tip.append("<br>").append(ScriptWorkspace.html(International.t("line {0}", step.handler.line+1))).append(": ")
							.append(step.handler.keyword()).append(' ').append(ScriptWorkspace.html(step.handler.name));
					if(step.handler.dynamic) tip.append("<br>").append(ScriptWorkspace.html(International.t("Sends messages with send or do")));
				}
				tip.append("<br><i>").append(ScriptWorkspace.html(International.t("Click to read its script"))).append("</i>");
				setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				addMouseListener(new MouseAdapter(){
					@Override public void mouseClicked(MouseEvent e){ open(); }
				});
			}
			tip.append("</html>");
			setToolTipText(tip.toString());
		}
		void open(){
			if(step.object==null || !ScriptWorkspaceSupport.exists(editor.stack, step.object)) return;
			ScriptArea area = ScriptEditor.openIn(editor.ownerFrame(), step.object, -1, true, true, true);
			if(area!=null && step.handler!=null) area.jumpToHandler(step.handler.line);
		}
		@Override protected void paintComponent(Graphics g){
			Graphics2D g2 = (Graphics2D)g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(IdeTheme.adapt(this, fill));
			g2.fillRoundRect(1, 1, getWidth()-3, getHeight()-3, 9, 9);
			g2.setColor(IdeTheme.adapt(this, border));
			g2.setStroke(new BasicStroke(strong ? 1.6f : 1f));
			g2.drawRoundRect(1, 1, getWidth()-3, getHeight()-3, 9, 9);
			g2.dispose();
			super.paintComponent(g);
		}
	}
}
