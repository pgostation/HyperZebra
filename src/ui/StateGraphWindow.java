import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.CubicCurve2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.QuadCurve2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;
import javax.swing.table.DefaultTableModel;

/**
 * An object's state graph (STATE-MACHINE-SPEC-ja.md §8, stage 2): its states as boxes, the lines of the stack's scripts
 * that set its state as arrows (StateGraph reads them), the state it is in now coloured while the game runs, and the arrow
 * it came by. Under it the arrows a row each; a double-click (on a row or an arrow) opens the script at its line. The graph
 * is read only: the scripts are where it is changed. Opened from the info window's State row and the Game Monitor.
 */
final class StateGraphWindow {
	private StateGraphWindow() {}

	private static final Map<OObject, JDialog> OPEN = new java.util.WeakHashMap<>();

	private static String t(String s) { return International.t(s); }

	/** Opens (or brings to the front) the graph of o */
	static void open(java.awt.Component near, OObject o) {
		JDialog has = OPEN.get(o);
		if (has != null && has.isDisplayable()) { has.setVisible(true); has.toFront(); return; }
		java.awt.Window owner = near == null ? PCARD.pc : javax.swing.SwingUtilities.getWindowAncestor(near);
		JDialog d = new JDialog(owner, International.t("States of {0}", GameStats.objectName(o)), java.awt.Dialog.ModalityType.MODELESS);
		d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
		Panel p = new Panel(o);
		d.add(p);
		d.addWindowListener(new java.awt.event.WindowAdapter() {
			@Override public void windowClosed(java.awt.event.WindowEvent e) { p.timer.stop(); OPEN.remove(o); }
		});
		d.setSize(Math.min(1100, Math.max(560, p.view.getPreferredSize().width + 40)), 620);
		d.setLocationRelativeTo(owner);
		OPEN.put(o, d);
		d.setVisible(true);
		p.timer.start();
	}

	/** The catalogs' texts (tools/i18n finds International.t calls): never called */
	@SuppressWarnings("unused")
	private static void labelsForCatalogs() {
		International.t("From"); International.t("To"); International.t("Where"); International.t("any state");
		International.t("Read Again"); International.t("Close");
	}

	/** The window's content: the graph, the arrows' rows, the notes, the buttons */
	static final class Panel extends JPanel {
		private static final long serialVersionUID = 1L;
		final OObject object;
		final View view = new View();
		final DefaultTableModel rows;
		final JTable table;
		final JLabel notes = new JLabel(" ");
		final Timer timer;
		/** The arrows' places a row each: {edge, place} */
		final List<Object[]> shown = new ArrayList<>();

		Panel(OObject o) {
			super(new BorderLayout());
			setName("stateGraphPanel");
			object = o;
			rows = new DefaultTableModel(new Object[] {t("From"), t("To"), t("Where")}, 0) {
				private static final long serialVersionUID = 1L;
				@Override public boolean isCellEditable(int r, int c) { return false; }
			};
			table = new JTable(rows);
			table.setName("stateGraphRows");
			table.getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
			table.getColumnModel().getColumn(0).setPreferredWidth(170);
			table.getColumnModel().getColumn(1).setPreferredWidth(110);
			table.getColumnModel().getColumn(2).setPreferredWidth(320);
			table.addMouseListener(new MouseAdapter() {
				@Override public void mouseClicked(MouseEvent e) {
					int r = table.rowAtPoint(e.getPoint());
					if (r >= 0 && r < shown.size()) view.choose((StateGraph.Edge) shown.get(r)[0]);
					if (e.getClickCount() == 2 && r >= 0 && r < shown.size()) openPlace((StateGraph.Place) shown.get(r)[1]);
				}
			});
			view.onState = name -> selectRows(e -> StateGraph.lower(e.to).equals(StateGraph.lower(name)) || e.from != null && StateGraph.lower(e.from).equals(StateGraph.lower(name)));
			view.onEdge = (edge, twice) -> {
				selectRows(e -> e == edge);
				if (twice && !edge.places.isEmpty()) openPlace(edge.places.get(0));
			};
			JScrollPane graph = new JScrollPane(view);
			graph.setBorder(BorderFactory.createEmptyBorder());
			JPanel south = new JPanel(new BorderLayout(4, 4));
			south.add(new JScrollPane(table), BorderLayout.CENTER);
			notes.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
			south.add(notes, BorderLayout.SOUTH);
			JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, graph, south);
			split.setResizeWeight(0.68);
			add(split, BorderLayout.CENTER);
			JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
			JButton again = new JButton(t("Read Again"));
			again.setToolTipText(t("Read the stack's scripts again (after you changed them)"));
			again.addActionListener(e -> read());
			JButton close = new JButton(t("Close"));
			close.addActionListener(e -> { java.awt.Window w = javax.swing.SwingUtilities.getWindowAncestor(this); if (w != null) w.dispose(); });
			buttons.add(again);
			buttons.add(close);
			add(buttons, BorderLayout.SOUTH);
			timer = new Timer(250, e -> follow());
			read();
		}

		/** Reads the scripts again: the boxes, the arrows, the rows, the notes */
		void read() {
			StateGraph.Graph g = StateGraph.of(object);
			view.setGraph(g);
			rows.setRowCount(0);
			shown.clear();
			for (StateGraph.Edge e : g.edges)
				for (StateGraph.Place p : e.places) {
					shown.add(new Object[] {e, p});
					rows.addRow(new Object[] {from(e), e.to, where(p)});
				}
			List<String> n = new ArrayList<>();
			if (!g.neverEntered.isEmpty()) n.add(International.t("No line enters: {0}", String.join(", ", g.neverEntered)));
			if (!g.unknown.isEmpty()) n.add(International.t("Not among its states: {0}", String.join(", ", g.unknown)));
			if (!g.unknownTo.isEmpty()) n.add(International.t("{0} lines set a state worked out as it runs (no arrow)", Integer.toString(g.unknownTo.size())));
			if (g.edges.isEmpty()) n.add(t("No line of the stack's scripts sets its state."));
			notes.setText(n.isEmpty() ? " " : "<html>" + String.join("<br>", n.stream().map(StateGraphWindow::html).toList()) + "</html>");
			follow();
		}

		/** The state it is in now (4 times a second) */
		void follow() {
			States.Rec r = object.stateRec;
			view.setNow(r == null ? "" : r.state, r == null ? "" : r.previous);
		}

		private void selectRows(java.util.function.Predicate<StateGraph.Edge> which) {
			table.clearSelection();
			int first = -1;
			for (int i = 0; i < shown.size(); i++) if (which.test((StateGraph.Edge) shown.get(i)[0])) { table.addRowSelectionInterval(i, i); if (first < 0) first = i; }
			if (first >= 0) table.scrollRectToVisible(table.getCellRect(first, 0, true));
		}
	}

	private static String html(String s) { return s.replace("&", "&amp;").replace("<", "&lt;"); }

	static String from(StateGraph.Edge e) {
		if (e.from != null) return e.from;
		return e.except.isEmpty() ? t("any state") : International.t("any state but {0}", String.join(", ", e.except));
	}
	static String where(StateGraph.Place p) {
		String at = International.t("{0}, line {1} of {2}", p.handler(), Integer.toString(p.line() + 1), GameStats.objectName(p.owner()));
		if (p.after() == null) return at;
		return p.after().isEmpty() ? International.t("{0}: by its stateTimeout", at) : International.t("{0}: by its stateTimeout, after {1} s", at, p.after());
	}
	static void openPlace(StateGraph.Place p) {
		ScriptEditor.openScriptEditor(PCARD.pc, p.owner(), p.line());
	}

	// ================================================================== the graph drawn

	/** The boxes in columns (a column a step from where they are first entered), the arrows between them */
	static final class View extends JComponent {
		private static final long serialVersionUID = 1L;
		static final int COLUMN = 150, ROW = 62, BOX_H = 30, LEFT = 96, TOP = 28;
		static final Color NOW = new Color(0x0A84FF), CAME = new Color(0x0A84FF), CHOSEN = new Color(0xFF9F0A), UNKNOWN = new Color(0xFF453A);
		StateGraph.Graph graph;
		final Map<String, Rectangle2D> boxes = new LinkedHashMap<>();
		Point2D any;
		final List<Shape> arrows = new ArrayList<>();
		String now = "", previous = "";
		StateGraph.Edge chosen;
		String chosenState;
		Consumer<String> onState;
		java.util.function.BiConsumer<StateGraph.Edge, Boolean> onEdge;

		/** An arrow as drawn: its edge, its path, where its head is and which way it points */
		record Shape(StateGraph.Edge edge, java.awt.Shape path, Point2D head, double angle) {}

		View() {
			setName("stateGraphView");
			setOpaque(true);
			setToolTipText("");
			addMouseListener(new MouseAdapter() {
				@Override public void mouseClicked(MouseEvent e) {
					String s = stateAt(e.getX(), e.getY());
					if (s != null) { chosenState = s; chosen = null; repaint(); if (onState != null) onState.accept(s); return; }
					Shape a = arrowAt(e.getX(), e.getY());
					if (a != null) { choose(a.edge); if (onEdge != null) onEdge.accept(a.edge, e.getClickCount() == 2); }
				}
			});
		}

		void choose(StateGraph.Edge e) { chosen = e; chosenState = null; repaint(); }

		void setNow(String state, String came) {
			if (state.equals(now) && came.equals(previous)) return;
			now = state;
			previous = came;
			repaint();
		}

		void setGraph(StateGraph.Graph g) {
			graph = g;
			chosen = null;
			chosenState = null;
			layOut();
			revalidate();
			repaint();
		}

		/** Columns: the states an arrow from any state enters first (else the first state), then a column a step on; a
		 *  state nothing reaches starts a column of its own way */
		private void layOut() {
			boxes.clear();
			arrows.clear();
			any = null;
			if (graph == null || graph.states.isEmpty()) { setPreferredSize(new Dimension(400, 160)); return; }
			Map<String, String> name = new LinkedHashMap<>();
			for (String s : graph.states) name.put(low(s), s);
			Map<String, List<String>> next = new HashMap<>();
			List<String> roots = new ArrayList<>();
			for (StateGraph.Edge e : graph.edges) {
				if (e.from == null) { if (!roots.contains(low(e.to))) roots.add(low(e.to)); }
				else next.computeIfAbsent(low(e.from), k -> new ArrayList<>()).add(low(e.to));
			}
			Map<String, Integer> column = new HashMap<>();
			List<List<String>> columns = new ArrayList<>();
			ArrayDeque<String> queue = new ArrayDeque<>();
			java.util.function.BiConsumer<String, Integer> put = (s, c) -> {
				column.put(s, c);
				while (columns.size() <= c) columns.add(new ArrayList<>());
				columns.get(c).add(s);
				queue.add(s);
			};
			for (String r : roots) if (!column.containsKey(r)) put.accept(r, 0);
			while (true) {
				while (!queue.isEmpty()) {
					String s = queue.poll();
					for (String n : next.getOrDefault(s, List.of())) if (!column.containsKey(n)) put.accept(n, column.get(s) + 1);
				}
				String left = null;
				for (String s : name.keySet()) if (!column.containsKey(s)) { left = s; break; }
				if (left == null) break;
				put.accept(left, 0);
			}
			// in a column, each box near the boxes it comes from (once over, by their rows)
			Map<String, Double> row = new HashMap<>();
			for (List<String> c : columns) for (int i = 0; i < c.size(); i++) row.put(c.get(i), (double) i);
			for (int ci = 1; ci < columns.size(); ci++) {
				List<String> c = columns.get(ci);
				Map<String, Double> want = new HashMap<>();
				for (String s : c) {
					double sum = 0; int n = 0;
					for (Map.Entry<String, List<String>> e : next.entrySet())
						if (e.getValue().contains(s) && column.getOrDefault(e.getKey(), -1) < ci) { sum += row.get(e.getKey()); n++; }
					want.put(s, n == 0 ? row.get(s) : sum / n);
				}
				c.sort(java.util.Comparator.comparingDouble(want::get));
				for (int i = 0; i < c.size(); i++) row.put(c.get(i), (double) i);
			}
			int most = 1;
			for (List<String> c : columns) most = Math.max(most, c.size());
			FontMetrics fm = getFontMetrics(boxFont());
			for (int ci = 0; ci < columns.size(); ci++) {
				List<String> c = columns.get(ci);
				double top = TOP + (most - c.size()) * ROW / 2.0;
				for (int i = 0; i < c.size(); i++) {
					String s = c.get(i);
					double w = Math.max(64, fm.stringWidth(name.get(s)) + 26);
					double cx = LEFT + ci * COLUMN + COLUMN / 2.0;
					boxes.put(s, new Rectangle2D.Double(cx - w / 2, top + i * ROW, w, BOX_H));
				}
			}
			if (graph.hasAny()) {
				double y = 0; int n = 0;
				for (String r : roots) { Rectangle2D b = boxes.get(r); if (b != null) { y += b.getCenterY(); n++; } }
				any = new Point2D.Double(34, n == 0 ? TOP + BOX_H / 2.0 : y / n);
			}
			int i = 0;
			for (StateGraph.Edge e : graph.edges) arrows.add(arrow(e, i++));
			setPreferredSize(new Dimension(LEFT + columns.size() * COLUMN + 30, TOP + most * ROW + 30));
		}

		private Shape arrow(StateGraph.Edge e, int index) {
			Rectangle2D to = boxes.get(low(e.to));
			if (e.from == null) {
				Point2D start = any;
				Point2D end = edgePoint(to, start);
				double mx = (start.getX() + end.getX()) / 2, my = (start.getY() + end.getY()) / 2;
				QuadCurve2D q = new QuadCurve2D.Double(start.getX(), start.getY(), mx, my - 0.0, end.getX(), end.getY());
				return new Shape(e, q, end, Math.atan2(end.getY() - my, end.getX() - mx));
			}
			Rectangle2D from = boxes.get(low(e.from));
			if (from == to) {
				// to itself: a loop over the box
				double x = from.getCenterX(), y = from.getY();
				CubicCurve2D c = new CubicCurve2D.Double(x - 14, y, x - 30, y - 30, x + 30, y - 30, x + 14, y);
				return new Shape(e, c, new Point2D.Double(x + 14, y), Math.atan2(30, -16));
			}
			Point2D a = new Point2D.Double(from.getCenterX(), from.getCenterY()), b = new Point2D.Double(to.getCenterX(), to.getCenterY());
			boolean straight = to.getX() > from.getMaxX() && to.getX() - from.getMaxX() < COLUMN && Math.abs(a.getY() - b.getY()) < ROW * 2.5
				&& !hasBack(e);
			double dx = b.getX() - a.getX(), dy = b.getY() - a.getY(), len = Math.max(1, Math.hypot(dx, dy));
			// curved: bent to its left, more for a long one, so that a → b and b → a do not lie on each other
			double bend = straight ? 0 : Math.min(70, 22 + len * 0.12);
			double cx = (a.getX() + b.getX()) / 2 - dy / len * bend, cy = (a.getY() + b.getY()) / 2 + dx / len * bend;
			Point2D control = new Point2D.Double(cx, cy);
			Point2D start = edgePoint(from, control), end = edgePoint(to, control);
			QuadCurve2D q = new QuadCurve2D.Double(start.getX(), start.getY(), cx, cy, end.getX(), end.getY());
			return new Shape(e, q, end, Math.atan2(end.getY() - cy, end.getX() - cx));
		}
		private boolean hasBack(StateGraph.Edge e) {
			for (StateGraph.Edge o : graph.edges) if (o.from != null && low(o.from).equals(low(e.to)) && low(o.to).equals(low(e.from))) return true;
			return false;
		}
		/** Where the line from the box's centre towards p leaves the box */
		private static Point2D edgePoint(Rectangle2D r, Point2D p) {
			double cx = r.getCenterX(), cy = r.getCenterY(), dx = p.getX() - cx, dy = p.getY() - cy;
			if (dx == 0 && dy == 0) return new Point2D.Double(cx, cy);
			double sx = dx == 0 ? Double.MAX_VALUE : (r.getWidth() / 2) / Math.abs(dx), sy = dy == 0 ? Double.MAX_VALUE : (r.getHeight() / 2) / Math.abs(dy);
			double s = Math.min(sx, sy);
			return new Point2D.Double(cx + dx * s, cy + dy * s);
		}

		private static Font boxFont() { return new Font(Font.SANS_SERIF, Font.PLAIN, 13); }
		private static String low(String s) { return s.toLowerCase(Locale.ROOT); }

		String stateAt(int x, int y) {
			for (Map.Entry<String, Rectangle2D> b : boxes.entrySet()) if (b.getValue().contains(x, y)) return graph.states.stream().filter(s -> low(s).equals(b.getKey())).findFirst().orElse(b.getKey());
			return null;
		}
		Shape arrowAt(int x, int y) {
			Shape best = null;
			double near = 6;
			for (Shape a : arrows) {
				java.awt.geom.PathIterator it = a.path.getPathIterator(null, 1.5);
				double[] c = new double[6];
				double lx = 0, ly = 0;
				while (!it.isDone()) {
					int k = it.currentSegment(c);
					if (k != java.awt.geom.PathIterator.SEG_MOVETO) {
						double d = Line2D.ptSegDist(lx, ly, c[0], c[1], x, y);
						if (d < near) { near = d; best = a; }
					}
					lx = c[0]; ly = c[1];
					it.next();
				}
			}
			return best;
		}

		@Override public String getToolTipText(MouseEvent e) {
			if (graph == null) return null;
			if (stateAt(e.getX(), e.getY()) != null) return null;
			Shape a = arrowAt(e.getX(), e.getY());
			if (a == null) return null;
			StringBuilder b = new StringBuilder("<html>").append(html(from(a.edge))).append(" → ").append(html(a.edge.to));
			for (StateGraph.Place p : a.edge.places) b.append("<br>").append(html(where(p)));
			return b.append("</html>").toString();
		}

		@Override protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0.create();
			try {
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
				Color bg = getBackground() == null ? Color.WHITE : getBackground();
				g.setColor(bg);
				g.fillRect(0, 0, getWidth(), getHeight());
				boolean dark = (bg.getRed() + bg.getGreen() + bg.getBlue()) / 3 < 110;
				Color ink = dark ? new Color(0xE5E5EA) : new Color(0x1C1C1E), faint = dark ? new Color(0x8E8E93) : new Color(0x8E8E93);
				Color fill = dark ? new Color(0x2C2C2E) : new Color(0xF2F2F7);
				if (graph == null || boxes.isEmpty()) {
					g.setColor(faint);
					g.drawString(t("No states"), 20, 40);
					return;
				}
				// the arrows under the boxes; the one it came into its state by in colour (from any state when no arrow from
				// the state before is there)
				boolean named = false;
				for (Shape a : arrows) if (a.edge.from != null && !now.isEmpty() && low(a.edge.to).equals(low(now)) && low(a.edge.from).equals(low(previous))) named = true;
				for (Shape a : arrows) {
					boolean came = !now.isEmpty() && low(a.edge.to).equals(low(now)) && (a.edge.from == null ? !named : low(a.edge.from).equals(low(previous)));
					boolean picked = a.edge == chosen || chosenState != null && (low(a.edge.to).equals(low(chosenState)) || a.edge.from != null && low(a.edge.from).equals(low(chosenState)));
					Color c = picked ? CHOSEN : came ? CAME : faint;
					g.setColor(c);
					float w = picked || came ? 2.2f : 1.2f;
					// (from any state: dashed; by the time alone, a stateTimeout's: dotted)
					g.setStroke(a.edge.from == null ? new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] {5f, 4f}, 0f)
						: a.edge.timed() ? new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] {1.5f, 3.5f}, 0f) : new BasicStroke(w));
					g.draw(a.path);
					head(g, a.head, a.angle);
				}
				if (any != null) {
					g.setColor(ink);
					g.fill(new Ellipse2D.Double(any.getX() - 6, any.getY() - 6, 12, 12));
					g.setFont(getFont() == null ? boxFont().deriveFont(11f) : getFont().deriveFont(11f));
					String label = t("any state");
					int lw = g.getFontMetrics().stringWidth(label);
					g.setColor(faint);
					g.drawString(label, (float) Math.max(2, any.getX() - lw / 2.0), (float) any.getY() + 22);
				}
				g.setFont(boxFont());
				FontMetrics fm = g.getFontMetrics();
				for (String s : graph.states) {
					Rectangle2D b = boxes.get(low(s));
					if (b == null) continue;
					RoundRectangle2D r = new RoundRectangle2D.Double(b.getX(), b.getY(), b.getWidth(), b.getHeight(), 14, 14);
					boolean isNow = !now.isEmpty() && low(s).equals(low(now));
					boolean never = graph.neverEntered.stream().anyMatch(n -> low(n).equals(low(s)));
					boolean unknown = graph.unknown.stream().anyMatch(n -> low(n).equals(low(s)));
					g.setColor(isNow ? NOW : fill);
					g.fill(r);
					g.setColor(unknown ? UNKNOWN : low(s).equals(chosenState == null ? "" : low(chosenState)) ? CHOSEN : isNow ? NOW.darker() : never ? faint : ink);
					g.setStroke(never && !isNow ? new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[] {4f, 3f}, 0f) : new BasicStroke(chosenState != null && low(s).equals(low(chosenState)) ? 2.4f : 1.3f));
					g.draw(r);
					g.setColor(isNow ? Color.WHITE : never ? faint : ink);
					g.drawString(s, (float) (b.getCenterX() - fm.stringWidth(s) / 2.0), (float) (b.getCenterY() + fm.getAscent() / 2.0 - 2));
				}
			} finally { g.dispose(); }
		}
		private static void head(Graphics2D g, Point2D at, double angle) {
			Path2D p = new Path2D.Double();
			double len = 9, spread = 0.42;
			p.moveTo(at.getX(), at.getY());
			p.lineTo(at.getX() - len * Math.cos(angle - spread), at.getY() - len * Math.sin(angle - spread));
			p.lineTo(at.getX() - len * Math.cos(angle + spread), at.getY() - len * Math.sin(angle + spread));
			p.closePath();
			g.setStroke(new BasicStroke(1f));
			g.fill(p);
		}

		/** (tests) the colour of the box of a state, as drawn now */
		java.awt.image.BufferedImage picture() {
			Dimension d = getPreferredSize();
			setSize(d);
			java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(d.width, d.height, java.awt.image.BufferedImage.TYPE_INT_RGB);
			Graphics2D g = img.createGraphics();
			paint(g);
			g.dispose();
			return img;
		}
	}
}
