import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.DefaultTableModel;

/**
 * Go > Game Monitor… (SAVE-INSPECT-SPEC-ja.md §4.2): what the game's frames cost while it runs (GameStats). On top a bar for
 * each of the last 300 steps, coloured by phase, with the 16.7 ms line (a click shows that step's phases); the counts; the
 * handlers, most time first (a double-click opens the script at the handler). Pause / Step (one step of the paused game),
 * Reset, the sound channels with their volume, how loud each is now and what plays on it (SOUND-MIXER-SPEC-ja.md §9), "Show over the card" (the numbers over the card, as the stack's showStats), 3D Details… (Prof3D's table), Export…
 * (TSV). Counting runs only while the window is open. A second tab, States (STATE-MACHINE-SPEC-ja.md §8): the objects with a
 * state on the card, each with its state and seconds (a double-click shows its graph), and the last 20 changes with the line
 * that made each (a double-click opens it).
 */
final class GameMonitorWindow {
	private GameMonitorWindow(){}

	private static JDialog window;
	private static Graph graph;
	private static JLabel counts, chosen;
	private static DefaultTableModel rows, channels;
	private static JTable table, channelTable;
	private static JScrollPane channelPane;
	private static JButton pause;
	private static JCheckBox overlay;
	private static Timer timer;
	private static List<GameStats.Row> shownRows = List.of();

	static final Color[] COLORS = {new Color(0x8E8E93), new Color(0x0A84FF), new Color(0x30D158), new Color(0xFF9F0A),
		new Color(0xBF5AF2), new Color(0x64D2FF), new Color(0xFF453A)};

	private static String t(String s){ return International.t(s); }

	/** The window's content: in the window, or in the IDE's tab while it plays (RunningObjectsPane) */
	private static JPanel body;
	private static JButton closeButton;
	/** Where the content is shown now (the window, the IDE's tab): counting while any is */
	private static boolean inWindow, inTab;

	static void openWindow(java.awt.Window owner){
		if(window == null || window.getOwner() != owner) buildWindow(owner);
		if(body.getParent() != window.getContentPane()){ window.getContentPane().add(body, BorderLayout.CENTER); RunningObjectsPane.monitorMoved(); }
		inWindow = true;
		closeButton.setVisible(true);
		follow();
		refresh();
		window.setVisible(true);
		window.toFront();
	}
	static boolean isOpen(){ return window != null && window.isVisible(); }

	/** The content in the IDE's tab (shown: true), or taken out of it; null when the window has it */
	static JComponent hostInTab(boolean shown){
		body();
		if(isOpen()) { inTab = false; follow(); return null; }
		inTab = shown;
		closeButton.setVisible(false); //(the IDE's tab: the pane stays)
		follow();
		if(shown) refresh();
		return body;
	}
	private static void follow(){
		boolean on = inWindow || inTab;
		if(on != GameStats.monitorOpen()) GameStats.monitor(on);
		if(on) timer.start(); else timer.stop();
	}

	private static void buildWindow(java.awt.Window owner){
		body();
		if(window != null) window.dispose();
		window = new JDialog(owner, t("Game Monitor"), java.awt.Dialog.ModalityType.MODELESS);
		window.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);
		window.addComponentListener(new java.awt.event.ComponentAdapter(){
			@Override public void componentHidden(java.awt.event.ComponentEvent e){ closed(); }
		});
		window.setLayout(new BorderLayout());
		window.setSize(760, 560);
		window.setLocationRelativeTo(owner);
	}

	private static JPanel body(){
		if(body != null) return body;
		body = new JPanel(new BorderLayout());
		body.setName("gameMonitorBody");
		graph = new Graph();
		counts = new JLabel(" ");
		chosen = new JLabel(" ");
		JPanel top = new JPanel(new BorderLayout(4, 4));
		top.add(graph, BorderLayout.CENTER);
		JPanel labels = new JPanel(new BorderLayout());
		labels.add(counts, BorderLayout.NORTH);
		labels.add(chosen, BorderLayout.CENTER);
		labels.add(channelList(), BorderLayout.SOUTH);
		top.add(labels, BorderLayout.SOUTH);
		top.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));

		rows = new DefaultTableModel(new Object[]{t("Object"), t("Handler"), t("Calls"), t("Total ms"), t("Own ms"), t("Average ms"), t("Longest ms")}, 0){
			private static final long serialVersionUID = 1L;
			@Override public boolean isCellEditable(int r, int c){ return false; }
		};
		table = new JTable(rows);
		table.setAutoCreateRowSorter(false);
		table.addMouseListener(new MouseAdapter(){
			@Override public void mouseClicked(MouseEvent e){ if(e.getClickCount() == 2) openHandler(table.rowAtPoint(e.getPoint())); }
		});
		JPanel bottom = new JPanel(new BorderLayout(4, 4));
		bottom.add(new JScrollPane(table), BorderLayout.CENTER);
		JLabel note = new JLabel(t("Handlers run inside a loop the compiler made one (Wasm loops) are not counted."));
		note.setFont(note.getFont().deriveFont(note.getFont().getSize2D() - 1f));
		note.setForeground(Color.GRAY);
		bottom.add(note, BorderLayout.SOUTH);
		bottom.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));

		javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
		tabs.setName("monitorTabs");
		tabs.addTab(t("Handlers"), bottom);
		tabs.addTab(t("States"), statesTab());
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, tabs);
		split.setResizeWeight(0.45);
		body.add(split, BorderLayout.CENTER);

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		pause = button("Pause", GameMonitorWindow::togglePause);
		buttons.add(pause);
		buttons.add(button("Step", GameLoop::stepOnce));
		buttons.add(button("Reset", () -> { GameStats.reset(); refresh(); }));
		overlay = new JCheckBox(t("Show over the card"));
		overlay.setSelected(GameStats.monitorShows());
		overlay.addActionListener(e -> { GameStats.monitorShows(overlay.isSelected()); StatsOverlay.follow(); });
		buttons.add(overlay);
		buttons.add(button("3D Details…", GameMonitorWindow::details3D));
		buttons.add(button("Export…", GameMonitorWindow::export));
		closeButton = button("Close", () -> { if(window != null) window.setVisible(false); });
		closeButton.setName("monitorClose");
		buttons.add(closeButton);
		JPanel south = new JPanel(new BorderLayout());
		south.add(buttons, BorderLayout.CENTER);
		body.add(south, BorderLayout.SOUTH);
		timer = new Timer(250, e -> refresh());
		return body;
	}
	// ================================================================== the States tab

	private static DefaultTableModel stateRows, changeRows;
	private static JTable stateTable, changeTable;
	private static List<OObject> shownStates = List.of();
	private static List<States.Change> shownChanges = List.of();

	private static JComponent statesTab(){
		stateRows = new DefaultTableModel(new Object[]{t("Object"), t("State"), t("Seconds"), t("Previous State"), t("Next by Time")}, 0){
			private static final long serialVersionUID = 1L;
			@Override public boolean isCellEditable(int r, int c){ return false; }
		};
		stateTable = new JTable(stateRows);
		stateTable.setName("monitorStates");
		stateTable.setToolTipText(t("Double-click to see its state graph"));
		stateTable.addMouseListener(new MouseAdapter(){
			@Override public void mouseClicked(MouseEvent e){
				int r = stateTable.rowAtPoint(e.getPoint());
				if(e.getClickCount() == 2 && r >= 0 && r < shownStates.size()) StateGraphWindow.open(stateTable, shownStates.get(r));
			}
		});
		changeRows = new DefaultTableModel(new Object[]{t("Time"), t("Object"), t("State Change"), t("Script Line")}, 0){
			private static final long serialVersionUID = 1L;
			@Override public boolean isCellEditable(int r, int c){ return false; }
		};
		changeTable = new JTable(changeRows);
		changeTable.setName("monitorStateChanges");
		changeTable.setToolTipText(t("Double-click to open the script at the line"));
		changeTable.getColumnModel().getColumn(0).setPreferredWidth(90);
		changeTable.getColumnModel().getColumn(1).setPreferredWidth(170);
		changeTable.getColumnModel().getColumn(2).setPreferredWidth(150);
		changeTable.getColumnModel().getColumn(3).setPreferredWidth(260);
		changeTable.addMouseListener(new MouseAdapter(){
			@Override public void mouseClicked(MouseEvent e){
				int r = changeTable.rowAtPoint(e.getPoint());
				if(e.getClickCount() != 2 || r < 0 || r >= shownChanges.size()) return;
				States.Change c = shownChanges.get(shownChanges.size() - 1 - r);
				if(c.code() != null) ScriptEditor.openScriptEditor(PCARD.pc, c.code(), c.line());
			}
		});
		JPanel changes = new JPanel(new BorderLayout());
		JLabel last = new JLabel(International.t("The last {0} changes, the newest first", Integer.toString(States.RECENT_MOST)));
		last.setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 2));
		changes.add(last, BorderLayout.NORTH);
		changes.add(new JScrollPane(changeTable), BorderLayout.CENTER);
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(stateTable), changes);
		split.setResizeWeight(0.5);
		split.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
		return split;
	}

	/** The States tab's rows now */
	private static void showStates(){
		List<OObject> now = States.shownNow();
		if(now.size() > 200) now = now.subList(0, 200); //(hundreds of spawned ones: the first)
		int keep = stateTable.getSelectedRow();
		if(stateRows.getRowCount() != now.size()) stateRows.setRowCount(now.size());
		for(int i = 0; i < now.size(); i++){
			OObject o = now.get(i);
			States.Rec r = o.stateRec;
			String next = r == null || r.after < 0 ? "" : International.t("{0} in {1} s", r.then.isEmpty() ? "–" : r.then, String.format(java.util.Locale.ROOT, "%.2f", Math.max(0, r.after - States.time(o, r))));
			Object[] cells = {GameStats.objectName(o), r == null ? "" : r.state, r == null ? "" : String.format(java.util.Locale.ROOT, "%.2f", States.time(o, r)), r == null ? "" : r.previous, next};
			for(int c = 0; c < cells.length; c++) if(!cells[c].equals(stateRows.getValueAt(i, c))) stateRows.setValueAt(cells[c], i, c);
		}
		shownStates = now;
		if(keep >= 0 && keep < stateRows.getRowCount()) stateTable.setRowSelectionInterval(keep, keep);
		List<States.Change> changes = States.recent();
		if(!changes.equals(shownChanges)){
			java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat("HH:mm:ss.SSS");
			changeRows.setRowCount(0);
			for(int i = changes.size() - 1; i >= 0; i--){
				States.Change c = changes.get(i);
				String line = c.timed() ? t("(its stateTimeout)") : c.code() == null ? t("(not a script)") : International.t("line {0} of {1}", Integer.toString(c.line() + 1), GameStats.objectName(c.code()));
				changeRows.addRow(new Object[]{clock.format(new java.util.Date(c.at())), GameStats.objectName(c.object()), (c.from().isEmpty() ? "–" : c.from()) + " → " + (c.to().isEmpty() ? "–" : c.to()), line});
			}
			shownChanges = changes;
		}
	}

	/** (tests) the States tab's rows: {object, state, seconds, previous, next by time}, then {time, object, change, line} */
	static List<String[]> stateRowsNow(boolean changes){
		DefaultTableModel m = changes ? changeRows : stateRows;
		List<String[]> out = new java.util.ArrayList<>();
		if(m == null) return out;
		for(int i = 0; i < m.getRowCount(); i++){
			String[] r = new String[m.getColumnCount()];
			for(int c = 0; c < r.length; c++) r[c] = String.valueOf(m.getValueAt(i, c));
			out.add(r);
		}
		return out;
	}

	/** The sound channels, a row each; not there while none is used */
	private static JComponent channelList(){
		channels = new DefaultTableModel(new Object[]{t("Sound Channel"), t("Volume"), t("Loudness"), t("Playing")}, 0){
			private static final long serialVersionUID = 1L;
			@Override public boolean isCellEditable(int r, int c){ return false; }
		};
		channelTable = new JTable(channels);
		channelTable.setName("monitorChannels");
		channelTable.setFocusable(false);
		channelTable.setRowSelectionAllowed(false);
		int[] widths = {150, 90, 170, 330};
		for(int i = 0; i < widths.length; i++) channelTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
		channelTable.getColumnModel().getColumn(2).setCellRenderer(new Meter());
		channelPane = new JScrollPane(channelTable);
		channelPane.setBorder(BorderFactory.createEmptyBorder(6, 0, 4, 0));
		channelPane.setVisible(false);
		return channelPane;
	}
	private static void showChannels(){
		List<SoundChannels.Shown> now = SoundChannels.shown();
		if(channels.getRowCount() != now.size()){
			channels.setRowCount(now.size());
			channelTable.setPreferredScrollableViewportSize(new Dimension(600, channelTable.getRowHeight() * Math.min(now.size(), 5)));
			channelPane.setVisible(!now.isEmpty());
			body.revalidate();
		}
		for(int i = 0; i < now.size(); i++){
			SoundChannels.Shown s = now.get(i);
			String volume = Long.toString(Math.round(s.channel().volume)), sounds = Integer.toString(s.playing().size());
			Object[] cells = {s.channel().name, s.channel().muted ? International.t("{0} (muted)", volume) : volume, s.loudest(),
				s.playing().isEmpty() ? sounds : sounds + ": " + String.join(", ", s.playing())};
			for(int c = 0; c < cells.length; c++) if(!cells[c].equals(channels.getValueAt(i, c))) channels.setValueAt(cells[c], i, c);
		}
	}
	/** How loud a channel was since the last look: a bar over 48 dB, with its number; red where the sound is cut off (over 0 dB) */
	private static final class Meter extends javax.swing.table.DefaultTableCellRenderer {
		private static final long serialVersionUID = 1L;
		private double db;
		@Override protected void setValue(Object v){
			double loudest = v instanceof Double d ? d : 0;
			db = loudest > 0 ? 20 * Math.log10(loudest) : Double.NEGATIVE_INFINITY;
			setHorizontalAlignment(RIGHT);
			setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 10)); // (clear of the next column)
			setText(loudest < 0 ? "–" : db < -48 ? "" : Math.round(db) + " dB");
		}
		@Override protected void paintComponent(Graphics g){
			super.paintComponent(g);
			int room = getWidth() - getFontMetrics(getFont()).stringWidth("-48 dB") - 20, h = getHeight();
			if(room <= 0) return;
			g.setColor(new Color(0x808080 | 0x40000000, true));
			g.fillRect(3, h / 2 - 3, room, 6);
			g.setColor(db > 0 ? new Color(0xFF453A) : new Color(0x30D158));
			g.fillRect(3, h / 2 - 3, (int) Math.round(room * Math.max(0, Math.min(1, (db + 48) / 48))), 6);
		}
	}

	private static JButton button(String label, Runnable r){ JButton b = new JButton(t(label)); b.addActionListener(e -> r.run()); return b; }

	/** The catalogs' texts (tools/i18n finds International.t calls): never called */
	@SuppressWarnings("unused")
	private static void labelsForCatalogs(){
		International.t("Game Monitor"); International.t("Object"); International.t("Handler"); International.t("Calls"); International.t("Total ms");
		International.t("Own ms"); International.t("Average ms"); International.t("Longest ms"); International.t("Pause"); International.t("Resume");
		International.t("Step"); International.t("Reset"); International.t("Show over the card"); International.t("3D Details…"); International.t("Export…");
		International.t("Close"); International.t("Input"); International.t("stepFrame"); International.t("Sprites"); International.t("Physics");
		International.t("Touches"); International.t("Offscreen"); International.t("Drawing");
		International.t("Sound Channel"); International.t("Volume"); International.t("Loudness"); International.t("Playing");
		International.t("Click a bar to see that step."); International.t("Handlers run inside a loop the compiler made one (Wasm loops) are not counted.");
		International.t("Handlers"); International.t("States"); International.t("State"); International.t("Seconds"); International.t("Previous State");
		International.t("Time"); International.t("State Change"); International.t("Script Line"); International.t("(not a script)");
		International.t("Next by Time"); International.t("(its stateTimeout)");
	}

	private static void closed(){
		inWindow = false;
		follow();
		RunningObjectsPane.monitorMoved(); //(the IDE's tab may take the content back)
	}

	private static void togglePause(){
		boolean p = !GameLoop.paused();
		TTalk.runOnScriptThread(() -> GameLoop.setPaused(p));
	}

	/** The window's values now (4 times a second while it is open) */
	static void refresh(){
		if(body == null) return;
		pause.setText(t(GameLoop.paused() ? "Resume" : "Pause"));
		OStack st = HZ.stack();
		OCard cd = st == null ? null : st.curCard;
		double[] ft = GameStats.frameTimes();
		int[] sp = GameStats.sprites(cd);
		Runtime r = Runtime.getRuntime();
		long used = (r.totalMemory() - r.freeMemory()) >> 20;
		counts.setText(International.t("{0} fps · average {1} ms · longest {2} ms · over 16.7 ms: {3} · sprites {4} (spawned {5}) · 3D nodes {6} · memory {7} MB",
			Integer.toString(GameStats.fps()), one(ft[0]), one(ft[1]), Integer.toString((int) ft[2]), Integer.toString(sp[0]), Integer.toString(sp[1]),
			Integer.toString(GameStats.nodes(cd)), Long.toString(used))
			+ International.t(" · particles {0}", Integer.toString(Emitters.particles(cd))) // (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.4)
			+ (Emitters3D.particles() > 0 ? International.t(" · 3D particles {0}", Integer.toString(Emitters3D.particles())) : "") // (PARTICLE-3D-SPEC-ja.md)
			+ (Tweens.count() > 0 ? International.t(" · tweens {0}", Integer.toString(Tweens.count())) : "") // (TWEEN-SPEC-ja.md §10 stage 2)
			+ (Walk2D.count() > 0 ? International.t(" · walkers {0} (most cells searched in a step: {1})", Integer.toString(Walk2D.count()), Integer.toString(Walk2D.searched())) : "")); // (PATHFINDING-2D-SPEC-ja.md §9)
		graph.steps = GameStats.steps();
		graph.repaint();
		showChosen();
		showChannels();
		showStates();
		List<GameStats.Row> now = GameStats.handlerRows();
		int keep = table.getSelectedRow();
		rows.setRowCount(0);
		for(GameStats.Row h : now)
			rows.addRow(new Object[]{GameStats.objectName(h.object), h.handler, h.calls, GameStats.ms(h.total / 1e6), GameStats.ms(h.own / 1e6),
				GameStats.ms(h.calls == 0 ? 0 : h.total / 1e6 / h.calls), GameStats.ms(h.longest / 1e6)});
		shownRows = now;
		if(keep >= 0 && keep < rows.getRowCount()) table.setRowSelectionInterval(keep, keep);
	}
	private static String one(double v){ return Long.toString(Math.round(v * 10) / 10) + "." + Math.round(v * 10) % 10; }

	private static void showChosen(){
		float[][] s = graph.steps;
		int i = graph.chosen;
		if(i < 0 || s == null || s.length == 0){ chosen.setText(t("Click a bar to see that step.")); return; }
		i = Math.min(i, s.length - 1);
		StringBuilder b = new StringBuilder("<html>");
		double total = 0;
		for(int p = 0; p < GameStats.PHASES; p++){
			total += s[i][p];
			b.append("<font color='#").append(String.format("%06X", COLORS[p].getRGB() & 0xFFFFFF)).append("'>■</font> ")
				.append(t(GameStats.PHASE_NAMES[p])).append(' ').append(GameStats.ms(s[i][p])).append("&nbsp;&nbsp; ");
		}
		b.append("= ").append(GameStats.ms(total)).append(" ms");
		chosen.setText(b.toString());
	}

	private static void openHandler(int row){
		if(row < 0 || row >= shownRows.size()) return;
		GameStats.Row r = shownRows.get(row);
		int line = -1;
		if(r.object.scriptList != null)
			for(int i = 0; i < r.object.scriptList.size(); i++){
				String[] w = r.object.scriptList.get(i).trim().split("\\s+");
				if(w.length >= 2 && (w[0].equalsIgnoreCase("on") || w[0].equalsIgnoreCase("function")) && w[1].equalsIgnoreCase(r.handler)){ line = i; break; }
			}
		ScriptEditor.openScriptEditor(PCARD.pc, r.object, line);
	}

	private static void details3D(){
		boolean was = Prof3D.ON;
		if(!was){ Prof3D.reset(); Prof3D.ON = true; }
		JTextArea area = new JTextArea(Prof3D.report(), 20, 90);
		area.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12));
		area.setEditable(false);
		JDialog d = new JDialog(SwingUtilities.getWindowAncestor(body), t("3D Details…").replace("…", ""), java.awt.Dialog.ModalityType.MODELESS);
		d.add(new JScrollPane(area));
		Timer tm = new Timer(1000, e -> area.setText(Prof3D.report()));
		d.addWindowListener(new java.awt.event.WindowAdapter(){
			@Override public void windowClosed(java.awt.event.WindowEvent e){ tm.stop(); if(!was) Prof3D.ON = false; }
		});
		d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
		d.pack();
		d.setLocationRelativeTo(body);
		d.setVisible(true);
		tm.start();
	}

	private static void export(){
		JFileChooser c = new JFileChooser();
		OStack st = HZ.stack();
		c.setSelectedFile(new File((st == null ? "Game" : st.name) + " - monitor.tsv"));
		if(c.showSaveDialog(body) != JFileChooser.APPROVE_OPTION) return;
		try{ Files.write(c.getSelectedFile().toPath(), GameStats.tsv(st == null ? null : st.curCard).getBytes(StandardCharsets.UTF_8)); }
		catch(Exception e){ JOptionPane.showMessageDialog(body, e.getMessage()); }
	}

	/** The bars of the last steps: one per step, its phases stacked, the 16.7 ms line */
	static final class Graph extends JComponent {
		private static final long serialVersionUID = 1L;
		float[][] steps = new float[0][];
		int chosen = -1;
		Graph(){
			setPreferredSize(new Dimension(600, 180));
			addMouseListener(new MouseAdapter(){
				@Override public void mousePressed(MouseEvent e){
					if(steps.length == 0) return;
					double w = Math.max(1.0, getWidth() / (double) GameStats.RING);
					int i = (int) ((e.getX() - (getWidth() - steps.length * w)) / w);
					chosen = i >= 0 && i < steps.length ? i : -1;
					showChosen();
					repaint();
				}
			});
		}
		@Override protected void paintComponent(Graphics g0){
			Graphics2D g = (Graphics2D) g0.create();
			try{
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				int w = getWidth(), h = getHeight();
				g.setColor(getBackground() == null ? Color.WHITE : getBackground().brighter());
				g.fillRect(0, 0, w, h);
				double most = 33.4;
				for(float[] s : steps){ double t = 0; for(float f : s) t += f; most = Math.max(most, t * 1.1); }
				double bw = Math.max(1.0, w / (double) GameStats.RING);
				double x0 = w - steps.length * bw;
				for(int i = 0; i < steps.length; i++){
					double y = h;
					for(int p = 0; p < GameStats.PHASES; p++){
						double ph = steps[i][p] / most * h;
						if(ph <= 0) continue;
						g.setColor(COLORS[p]);
						g.fill(new java.awt.geom.Rectangle2D.Double(x0 + i * bw, y - ph, Math.max(1, bw - (bw > 2 ? 1 : 0)), ph));
						y -= ph;
					}
					if(i == chosen){ g.setColor(Color.BLACK); g.draw(new java.awt.geom.Rectangle2D.Double(x0 + i * bw, 0, Math.max(1, bw - 1), h - 1)); }
				}
				int line = (int) Math.round(h - 1000.0 / 60 / most * h);
				g.setColor(new Color(0xFF453A));
				g.setStroke(new java.awt.BasicStroke(1f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_MITER, 1f, new float[]{4f, 3f}, 0f));
				g.drawLine(0, line, w, line);
				g.drawString("16.7 ms", 4, Math.max(12, line - 3));
			}finally{ g.dispose(); }
		}
	}
}
