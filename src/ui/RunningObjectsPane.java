import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

/**
 * The IDE's right pane while the stack is played in the IDE (SAVE-INSPECT-SPEC-ja.md §5.1, GIde.play): "Running Objects" -
 * the card's objects (parts, sprites, the spawned ones in a group per template, 3D nodes, the global variables) and the
 * chosen one's properties followed 10 times a second (a value that changed is coloured for a moment; a value typed in is set
 * before the next step, the game going on) - and the Game Monitor as a second tab. Pause / Step are the monitor's; "Pick"
 * makes a click on the card choose what is under it (the game gets no click), and the chosen object has a frame on the card.
 */
final class RunningObjectsPane {
	private RunningObjectsPane(){}

	private static JPanel pane;
	private static JTabbedPane tabs;
	private static JPanel monitorTab;
	private static JTree tree;
	private static DefaultTreeModel treeModel;
	private static DefaultTableModel rows;
	private static JTable table;
	private static JLabel notice, gone;
	private static JButton another, pauseButton;
	private static JToggleButton pick, ground;
	/** What walk2D can go on, as last read (the ground button is down), null: not shown */
	private static Walk2D.Shown groundShown;
	private static boolean groundReading;
	private static Timer timer;
	/** The object chosen (or GLOBALS), its property names, the values read last and when each changed */
	private static Object chosen;
	private static List<String> names = List.of();
	private static String[] values = new String[0];
	private static final Map<String, Long> changedAt = new HashMap<>();
	private static String treeSignature = "";
	private static volatile boolean reading;
	private static long noticeUntil;
	static final String GLOBALS = "Global Variables";
	/** The dialogue that goes on (DIALOGUE-SPEC-ja.md §10), in the tree once one has */
	static final String DIALOGUE = "Dialogue";
	private static boolean dialogueSeen;
	private static List<String[]> dialogueRows = List.of();

	private static String t(String s){ return International.t(s); }

	/** The pane (made once) */
	static JComponent pane(){
		if(pane != null) return pane;
		pane = new JPanel(new BorderLayout());
		pane.setName("ideRunning");
		//(a narrow pane: the buttons take a second row, which a FlowLayout does not ask room for: Pick and Walkable were gone)
		JPanel bar = new JPanel(new WrapLayout(FlowLayout.LEFT, 4, 2));
		bar.addComponentListener(new java.awt.event.ComponentAdapter(){
			private int width = -1;
			@Override public void componentResized(java.awt.event.ComponentEvent e){ if(bar.getWidth()!=width){ width = bar.getWidth(); bar.revalidate(); } }
		});
		pauseButton = small("Pause", () -> { boolean p = !GameLoop.paused(); TTalk.runOnScriptThread(() -> GameLoop.setPaused(p)); });
		bar.add(pauseButton);
		bar.add(small("Step", GameLoop::stepOnce));
		pick = new JToggleButton(t("Pick"));
		pick.setName("runningPick");
		pick.setToolTipText(t("Click an object on the card to choose it (the game gets no click)"));
		pick.setFocusable(false);
		pick.addActionListener(e -> PickLayer.follow());
		bar.add(pick);
		ground = new JToggleButton(t("Walkable"));
		ground.setName("runningGround");
		ground.setToolTipText(t("Show where walk2D can go: closed cells red, a walkCost other than 1 as a number"));
		ground.setFocusable(false);
		ground.addActionListener(e -> { if(ground.isSelected()) readGround(); else groundShown = null; repaintCard(); });
		bar.add(ground);
		pane.add(bar, BorderLayout.NORTH);

		treeModel = new DefaultTreeModel(new DefaultMutableTreeNode());
		tree = new JTree(treeModel);
		tree.setName("runningTree");
		tree.setRootVisible(false);
		tree.setShowsRootHandles(true);
		tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
		tree.setCellRenderer(new DefaultTreeCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean exp, boolean leaf, int row, boolean focus){
				Object u = ((DefaultMutableTreeNode) value).getUserObject();
				String text = u instanceof OObject o ? label(o) : String.valueOf(u);
				super.getTreeCellRendererComponent(t, text, sel, exp, leaf, row, focus);
				setIcon(null);
				if(u instanceof OSprite s && s.spawned && !sel) setForeground(Color.GRAY);
				setFont(u instanceof String ? t.getFont().deriveFont(Font.BOLD) : t.getFont());
				return this;
			}
		});
		tree.addTreeSelectionListener(e -> {
			TreePath p = tree.getSelectionPath();
			Object u = p == null ? null : ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
			if(u instanceof OObject || GLOBALS.equals(u) || DIALOGUE.equals(u)) choose(u, false);
		});
		rows = new DefaultTableModel(new Object[]{t("Property"), t("Value")}, 0){
			private static final long serialVersionUID = 1L;
			@Override public boolean isCellEditable(int r, int c){ return c == 1 && !(chosen instanceof OObject o && !RunningObjects.alive(o)) && !(chosen == DIALOGUE && r < Dialogues.STATE_ROWS); }
			@Override public void setValueAt(Object v, int r, int c){
				super.setValueAt(v, r, c);
				if(c == 1) edited(r, String.valueOf(v));
			}
		};
		table = new JTable(rows);
		table.setName("runningTable");
		table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c){
				super.getTableCellRendererComponent(t, v, sel, focus, r, c);
				Long at = r < rows.getRowCount() ? changedAt.get(String.valueOf(rows.getValueAt(r, 0))) : null;
				boolean fresh = at != null && System.currentTimeMillis() - at < 600;
				if(!sel) setBackground(fresh ? new Color(0xFFF3B0) : t.getBackground());
				return this;
			}
		});
		gone = new JLabel(t("It is gone (deleted)."));
		gone.setForeground(new Color(0xC62828));
		another = new JButton(t("Choose Another of Its Template"));
		another.setFocusable(false);
		another.addActionListener(e -> {
			OStack st = HZ.stack();
			OObject o = RunningObjects.sameTemplate(chosen instanceof OObject c ? c : null, st == null ? null : st.curCard);
			if(o != null) choose(o, true);
		});
		JPanel goneRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		goneRow.add(gone); goneRow.add(another);
		goneRow.setVisible(false);
		goneRow.setName("runningGone");
		notice = new JLabel(" ");
		notice.setForeground(new Color(0x2E7D32));
		JPanel lower = new JPanel(new BorderLayout());
		lower.add(goneRow, BorderLayout.NORTH);
		lower.add(new JScrollPane(table), BorderLayout.CENTER);
		lower.add(notice, BorderLayout.SOUTH);
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(tree), lower);
		split.setResizeWeight(0.5);
		split.setBorder(null);

		tabs = new JTabbedPane();
		tabs.addTab(t("Running Objects"), split);
		monitorTab = new JPanel(new BorderLayout());
		tabs.addTab(t("Game Monitor"), monitorTab);
		tabs.addChangeListener(e -> monitorMoved());
		pane.add(tabs, BorderLayout.CENTER);
		pane.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
		timer = new Timer(100, e -> tick());
		return pane;
	}
	private static JButton small(String label, Runnable r){ JButton b = new JButton(t(label)); b.setFocusable(false); b.addActionListener(e -> r.run()); return b; }

	/** The catalogs' texts (tools/i18n finds International.t calls): never called */
	@SuppressWarnings("unused")
	private static void labelsForCatalogs(){
		International.t("Pick"); International.t("Click an object on the card to choose it (the game gets no click)"); International.t("Property"); International.t("Value");
		International.t("It is gone (deleted)."); International.t("Choose Another of Its Template"); International.t("Running Objects"); International.t("Global Variables");
		International.t("Card"); International.t("Background"); International.t("Sprites"); International.t("Spawned: {0}"); International.t("Tile Layers"); International.t("Emitters"); International.t("3D");
		International.t("Script changed: it runs from the next step"); International.t("{0} more");
		International.tc("dialogue", "Dialogue"); International.tc("dialogue", "Script"); International.tc("dialogue", "Line"); International.tc("dialogue", "State");
		International.tc("dialogue", "starting"); International.tc("dialogue", "running"); International.tc("dialogue", "waiting for a press");
		International.tc("dialogue", "showing the text"); International.tc("dialogue", "choosing"); International.tc("dialogue", "waiting");
		International.t("Walkable"); International.t("Show where walk2D can go: closed cells red, a walkCost other than 1 as a number");
	}

	/** Shown (the IDE plays) or hidden */
	static void shown(boolean on){
		pane();
		if(on){ treeSignature = ""; dialogueSeen = false; tick(); timer.start(); monitorMoved(); }
		else{
			timer.stop();
			pick.setSelected(false);
			PickLayer.follow();
			GameMonitorWindow.hostInTab(false);
			chosen = null;
			ground.setSelected(false);
			groundShown = null;
			repaintCard();
		}
	}
	static boolean isShown(){ return timer != null && timer.isRunning(); }

	/** The Game Monitor's content: in this pane's tab while that tab is in front (and its window is not open) */
	static void monitorMoved(){
		if(tabs == null) return;
		boolean front = isShown() && tabs.getSelectedComponent() == monitorTab;
		JComponent body = GameMonitorWindow.hostInTab(front);
		monitorTab.removeAll();
		if(body != null && front) monitorTab.add(body, BorderLayout.CENTER);
		else if(GameMonitorWindow.isOpen()) monitorTab.add(new JLabel(t("Game Monitor"), JLabel.CENTER), BorderLayout.CENTER);
		monitorTab.revalidate();
		monitorTab.repaint();
	}

	/** A script was saved in the editor while the game is played here */
	static void scriptSaved(OObject o){
		if(!isShown()) return;
		noticeUntil = System.currentTimeMillis() + 4000;
		notice.setText(t("Script changed: it runs from the next step"));
	}

	// ------------------------------------------------------------------ the tree and the table

	static String label(OObject o){
		if(o instanceof OTileCell c) return c.getShortName() + " · " + label(c.layer);
		String type = o.typeName();
		return type + (o.name != null && !o.name.isEmpty() ? " “" + o.name + "”" : " id " + o.id);
	}

	/** 10 times a second: the tree when the card's objects changed, the chosen object's values */
	static void tick(){
		OStack st = HZ.stack();
		OCard cd = st == null ? null : st.curCard;
		pauseButton.setText(t(GameLoop.paused() ? "Resume" : "Pause"));
		if(noticeUntil != 0 && System.currentTimeMillis() > noticeUntil){ noticeUntil = 0; notice.setText(" "); }
		refreshTree(cd);
		PickLayer.follow();
		if(ground.isSelected()) readGround();
		if(chosen == GLOBALS){ showGlobals(); return; }
		if(chosen == DIALOGUE){ showDialogue(); return; }
		if(!(chosen instanceof OObject o)) return;
		boolean alive = RunningObjects.alive(o);
		gone.getParent().setVisible(!alive);
		another.setVisible(!alive && RunningObjects.sameTemplate(o, cd) != null);
		if(!alive || reading || table.isEditing()) return;
		reading = true;
		List<String> want = names;
		RunningObjects.read(o, want, vals -> SwingUtilities.invokeLater(() -> { reading = false; if(chosen == o && names == want) showValues(vals); }));
		repaintCard();
	}

	private static void refreshTree(OCard cd){
		List<RunningObjects.Group> groups = RunningObjects.groups(cd);
		if(!Dialogues.none()) dialogueSeen = true;
		StringBuilder sig = new StringBuilder(cd == null ? "" : Integer.toString(cd.id)).append(dialogueSeen ? "d" : "");
		for(RunningObjects.Group g : groups){ sig.append('|').append(g.label).append(':').append(g.objects.size()); for(int i = 0; i < Math.min(3, g.objects.size()); i++) sig.append(',').append(System.identityHashCode(g.objects.get(i))); }
		if(sig.toString().equals(treeSignature)) return;
		treeSignature = sig.toString();
		DefaultMutableTreeNode root = new DefaultMutableTreeNode();
		for(RunningObjects.Group g : groups){
			String label = g.label.startsWith("Spawned: ") ? International.t("Spawned: {0}", g.label.substring(9)) + "  (" + g.objects.size() + ")" : t(g.label);
			DefaultMutableTreeNode n = new DefaultMutableTreeNode(label);
			int shown = Math.min(200, g.objects.size()); //(thousands of spawned sprites: the first ones)
			for(int i = 0; i < shown; i++) n.add(new DefaultMutableTreeNode(g.objects.get(i)));
			if(g.objects.size() > shown) n.add(new DefaultMutableTreeNode(International.t("{0} more", Integer.toString(g.objects.size() - shown))));
			root.add(n);
		}
		if(dialogueSeen) root.add(new DefaultMutableTreeNode(DIALOGUE){ private static final long serialVersionUID = 1L; @Override public String toString(){ return dt(DIALOGUE); } });
		root.add(new DefaultMutableTreeNode(GLOBALS){ private static final long serialVersionUID = 1L; @Override public String toString(){ return t(GLOBALS); } });
		Object keep = chosen;
		treeModel.setRoot(root);
		for(int i = 0; i < tree.getRowCount(); i++){
			TreePath p = tree.getPathForRow(i);
			if(p.getPathCount() == 2 && !((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject().toString().startsWith(International.t("Spawned: {0}", "").trim())) tree.expandRow(i);
		}
		if(keep != null) select(keep);
	}
	private static void select(Object o){
		DefaultMutableTreeNode root = (DefaultMutableTreeNode) treeModel.getRoot();
		for(java.util.Enumeration<?> e = root.depthFirstEnumeration(); e.hasMoreElements();){
			DefaultMutableTreeNode n = (DefaultMutableTreeNode) e.nextElement();
			if(n.getUserObject() == o){
				TreePath p = new TreePath(n.getPath());
				tree.setSelectionPath(p);
				tree.scrollPathToVisible(p);
				return;
			}
		}
	}

	/** Chooses an object (the tree, a pick on the card, another of a template) */
	static void choose(Object o, boolean inTree){
		pane();
		if(o == chosen) return;
		chosen = o;
		changedAt.clear();
		values = new String[0];
		rows.setRowCount(0);
		if(o instanceof OObject obj){
			names = RunningObjects.propertyNames(obj);
			for(String n : names) rows.addRow(new Object[]{n, ""});
		}
		else names = List.of();
		if(inTree) select(o);
		tick();
		repaintCard();
	}
	static Object chosen(){ return chosen; }

	private static void showValues(String[] vals){
		long now = System.currentTimeMillis();
		for(int i = 0; i < vals.length && i < rows.getRowCount(); i++){
			String v = vals[i] == null ? "" : vals[i];
			if(values.length == vals.length && !v.equals(values[i] == null ? "" : values[i])) changedAt.put(names.get(i), now);
			if(!v.equals(rows.getValueAt(i, 1))) setQuietly(i, v);
		}
		values = vals;
		table.repaint();
	}
	private static boolean quiet;
	private static void setQuietly(int r, String v){ quiet = true; try{ rows.setValueAt(v, r, 1); }finally{ quiet = false; } }

	private static void showGlobals(){
		if(table.isEditing()) return;
		List<String[]> g = RunningObjects.globals();
		if(rows.getRowCount() != g.size()){ quiet = true; try{ rows.setRowCount(0); for(String[] r : g) rows.addRow(new Object[]{r[0], r[1]}); }finally{ quiet = false; } return; }
		for(int i = 0; i < g.size(); i++){
			if(!g.get(i)[0].equals(rows.getValueAt(i, 0))) { quiet = true; try{ rows.setValueAt(g.get(i)[0], i, 0); }finally{ quiet = false; } }
			if(!g.get(i)[1].equals(rows.getValueAt(i, 1))){ changedAt.put(g.get(i)[0], System.currentTimeMillis()); setQuietly(i, g.get(i)[1]); }
		}
	}

	/** The dialogue that goes on: its name, whose script has it, its line, what it waits for; then its variables */
	private static void showDialogue(){
		if(reading || table.isEditing()) return;
		reading = true;
		TTalk.runOnScriptThread(() -> {
			List<String[]> now = Dialogues.state();
			SwingUtilities.invokeLater(() -> {
				reading = false;
				if(chosen != DIALOGUE || table.isEditing()) return;
				boolean same = now.size() == dialogueRows.size() && rows.getRowCount() == now.size();
				for(int i = 0; same && i < now.size(); i++) same = now.get(i)[0].equals(dialogueRows.get(i)[0]);
				if(!same){
					quiet = true;
					try{
						rows.setRowCount(0);
						if(now.isEmpty()) rows.addRow(new Object[]{dt(LABELS[0]), ""});
						for(int i = 0; i < now.size(); i++) rows.addRow(new Object[]{i < Dialogues.STATE_ROWS ? dt(LABELS[i]) : now.get(i)[0], value(now.get(i), i)});
					}finally{ quiet = false; }
				}
				else for(int i = 0; i < now.size(); i++) if(!now.get(i)[1].equals(dialogueRows.get(i)[1])){
					changedAt.put(String.valueOf(rows.getValueAt(i, 0)), System.currentTimeMillis());
					setQuietly(i, value(now.get(i), i));
				}
				dialogueRows = now;
				table.repaint();
			});
		});
	}
	private static String dt(String s){ return International.tc("dialogue", s); }
	private static final String[] LABELS = {"Dialogue", "Script", "Line", "State"};
	private static String value(String[] row, int i){
		if(i != Dialogues.STATE_ROWS - 1) return row[1];
		return row[1].startsWith("waiting (") ? dt("waiting") + row[1].substring("waiting".length()) : dt(row[1]);
	}

	/** A value typed into the table: set before the next step */
	private static void edited(int r, String value){
		if(quiet) return;
		String name = String.valueOf(rows.getValueAt(r, 0));
		if(chosen == GLOBALS){ RunningObjects.setGlobal(name, value); return; }
		if(chosen == DIALOGUE){ TTalk.runOnScriptThread(() -> Dialogues.setVariable(name, value)); return; }
		if(!(chosen instanceof OObject o)) return;
		RunningObjects.set(o, name, value, err -> { if(!err.isEmpty()) SwingUtilities.invokeLater(() -> { notice.setText(err); noticeUntil = System.currentTimeMillis() + 4000; }); });
	}

	// ------------------------------------------------------------------ on the card: the chosen object's frame, picking

	/** The ground of the card shown, read between two messages (it is made on the script thread) */
	private static void readGround(){
		if(groundReading) return;
		groundReading = true;
		TTalk.runOnScriptThread(() -> {
			OStack st = HZ.stack();
			Walk2D.Shown now = st == null ? null : Walk2D.shownGround(st.curCard);
			SwingUtilities.invokeLater(() -> {
				groundReading = false;
				if(!ground.isSelected() || now == groundShown) return;
				groundShown = now;
				repaintCard();
			});
		});
	}
	/** (tests) what is shown of the ground now */
	static Walk2D.Shown groundNow(){ return groundShown; }

	/** A copy of the window's Graphics that draws in points of the stage, on the card only */
	private static Graphics2D onStage(Graphics g0, OCard cd){
		OStack st = cd.stack;
		Rectangle card = PCARD.toPhysical(0, 0, st.width, st.height);
		Graphics2D g = (Graphics2D) g0.create();
		g.clipRect(card.x, card.y, card.width, card.height);
		g.translate(card.x, card.y);
		double k = Host.get().scale() * cd.spriteZoom;
		g.scale(k, k);
		g.translate(-cd.spriteScrollX, -cd.spriteScrollY);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		return g;
	}
	/** The closed cells red, how dear the others are when it is not 1, where one lands from above blue */
	private static void paintGround(Graphics g0, OCard cd, Walk2D.Shown m){
		Graphics2D g = onStage(g0, cd);
		try{
			Rectangle c = g.getClipBounds();
			if(c == null || c.isEmpty()) return;
			float px = (float) (1 / (Host.get().scale() * cd.spriteZoom));
			int c0 = Math.max(0, (int) Math.floor((c.x - m.left()) / m.cw())), c1 = Math.min(m.cols() - 1, (int) Math.floor((c.x + c.width - m.left()) / m.cw()));
			int r0 = Math.max(0, (int) Math.floor((c.y - m.top()) / m.ch())), r1 = Math.min(m.rows() - 1, (int) Math.floor((c.y + c.height - m.top()) / m.ch()));
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_OFF);
			for(int r = r0; r <= r1; r++) for(int i = c0; i <= c1; i++){
				int from = i;
				float cost = m.cost()[r * m.cols() + i];
				if(cost == 1) continue;
				while(i < c1 && m.cost()[r * m.cols() + i + 1] == cost) i++;
				g.setColor(cost == 0 ? new Color(255, 40, 40, 80) : new Color(255, 170, 0, 60));
				g.fill(new java.awt.geom.Rectangle2D.Double(m.left() + from * m.cw(), m.top() + r * m.ch(), (i + 1 - from) * m.cw(), m.ch()));
			}
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
			for(int r = r0; r <= r1; r++) for(int i = c0; i <= c1; i++){
				int k = r * m.cols() + i;
				double x = m.left() + i * m.cw(), y = m.top() + r * m.ch();
				if(m.cost()[k] != 0 && m.cost()[k] != 1) TileEditView.costText(g, m.cost()[k], x, y, m.cw(), m.ch(), px);
				if(m.edge() != null && m.edge()[k]){ g.setColor(new Color(40, 90, 255, 150)); g.fill(new java.awt.geom.Rectangle2D.Double(x, y, m.cw(), Math.max(2 * px, m.ch() / 5))); }
			}
		}finally{ g.dispose(); }
	}
	/** The way a sprite still has before it: a line from its middle through where it turns, a ring where it ends */
	private static void paintWay(Graphics g0, OCard cd, double[][] way){
		Graphics2D g = onStage(g0, cd);
		try{
			float px = (float) (1 / (Host.get().scale() * cd.spriteZoom));
			java.awt.geom.Path2D.Double line = new java.awt.geom.Path2D.Double();
			line.moveTo(way[0][0], way[0][1]);
			for(int i = 1; i < way.length; i++) line.lineTo(way[i][0], way[i][1]);
			double[] end = way[way.length - 1];
			java.awt.Shape ring = new java.awt.geom.Ellipse2D.Double(end[0] - 5 * px, end[1] - 5 * px, 10 * px, 10 * px);
			for(int i = 0; i < 2; i++){ // (white under it: seen on any picture)
				g.setColor(i == 0 ? new Color(255, 255, 255, 190) : new Color(0xFF, 0x2D, 0x95));
				g.setStroke(new BasicStroke((i == 0 ? 5f : 2.5f) * px, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.draw(line); g.draw(ring);
			}
		}finally{ g.dispose(); }
	}

	/** The chosen object's frame over the card (MyPanel.paint), a sprite's way when it walks by itself, and the ground when it is shown */
	static void paintSelection(Graphics g0){
		if(!isShown()) return;
		OCard cd = HZ.stack() == null ? null : HZ.stack().curCard;
		if(cd != null && groundShown != null) paintGround(g0, cd, groundShown);
		if(!(chosen instanceof OObject o)) return;
		double[][] way = cd != null && o instanceof OSprite sp && RunningObjects.alive(sp) ? Walk2D.ahead(sp) : null;
		if(way != null) paintWay(g0, cd, way);
		double[] b = RunningObjects.bounds(o);
		OStack st = HZ.stack();
		if(b == null || st == null) return;
		Rectangle r = PCARD.toPhysical((int) Math.floor(b[0]), (int) Math.floor(b[1]), (int) Math.ceil(b[2]), (int) Math.ceil(b[3]));
		Graphics2D g = (Graphics2D) g0.create();
		try{
			g.setColor(new Color(0xFF, 0x2D, 0x95));
			g.setStroke(new BasicStroke(2f));
			g.drawRect(r.x - 2, r.y - 2, r.width + 3, r.height + 3);
		}finally{ g.dispose(); }
	}
	private static void repaintCard(){ PCARD pc = PCARD.pc; if(pc != null && pc.mainPane != null) pc.mainPane.repaint(); }

	/** While Pick is down: a clear layer over the card takes the clicks (the game gets none) and chooses what is under them */
	static final class PickLayer extends JComponent {
		private static final long serialVersionUID = 1L;
		private static PickLayer layer;
		PickLayer(){
			setOpaque(false);
			setName("runningPickLayer");
			addMouseListener(new MouseAdapter(){
				@Override public void mousePressed(MouseEvent e){ pickAt(e.getX(), e.getY()); }
			});
		}
		static void follow(){
			PCARD pc = PCARD.pc;
			boolean want = pick != null && pick.isSelected() && isShown() && pc != null && pc.mainPane != null;
			if(want){
				if(layer == null) layer = new PickLayer();
				if(layer.getParent() != pc.mainPane){ pc.mainPane.add(layer, 0); }
				else if(pc.mainPane.getComponentZOrder(layer) != 0) pc.mainPane.setComponentZOrder(layer, 0);
				layer.setBounds(0, 0, pc.mainPane.getWidth(), pc.mainPane.getHeight());
			}else if(layer != null && layer.getParent() != null){
				java.awt.Container p = layer.getParent();
				p.remove(layer);
				p.repaint();
			}
		}
	}
	/** A click at (x, y) of the card window (physical): the object under it chosen */
	static void pickAt(int px, int py){
		OStack st = HZ.stack();
		if(st == null) return;
		double s = Host.get().scale();
		Rectangle card = PCARD.toPhysical(0, 0, st.width, st.height);
		OObject o = RunningObjects.at(st.curCard, (px - card.x) / s, (py - card.y) / s);
		if(o != null){ if(tabs.getSelectedIndex() != 0) tabs.setSelectedIndex(0); choose(o, true); }
	}

	/** (tests) the property rows now: {name, value} */
	static List<String[]> rowsNow(){
		List<String[]> out = new ArrayList<>();
		for(int i = 0; i < rows.getRowCount(); i++) out.add(new String[]{String.valueOf(rows.getValueAt(i, 0)), String.valueOf(rows.getValueAt(i, 1))});
		return out;
	}
	/** (tests) types a value into a row, as the user does */
	static void type(String property, String value){
		for(int i = 0; i < rows.getRowCount(); i++) if(property.equals(rows.getValueAt(i, 0))){ rows.setValueAt(value, i, 1); return; }
	}
}
