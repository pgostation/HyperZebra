import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Timer;

/**
 * Objects &gt; Dialogue Flow… (DIALOGUE-SPEC-ja.md §10): the stack's dialogues as one picture. A box is a dialogue - its name, how
 * many lines it has, what starts it, how it begins, its choices and where it goes on - and the lines between them are its ways
 * on to others; a dashed one goes through a handler of the author's. A click on a box or one of its lines opens the script
 * there. While the stack is played, the dialogue that goes on has a frame. {@link DialogueMap} reads the scripts.
 */
final class DialogueFlowWindow {
	private DialogueFlowWindow() {}

	private static JDialog window;
	private static View view;
	private static JComboBox<Object> where;
	private static JScrollPane scroll;
	private static Timer timer;
	private static OStack shown;
	private static boolean filling;

	static void openWindow(java.awt.Window owner) {
		if (!StackProtection.canOpenScripts()) { java.awt.Toolkit.getDefaultToolkit().beep(); return; } // (it shows what is in the scripts)
		if (window == null || window.getOwner() != owner) build(owner);
		refresh();
		window.setVisible(true);
		window.toFront();
		timer.start();
	}
	static boolean isOpen() { return window != null && window.isVisible(); }
	static View view() { return view; }

	private static void build(java.awt.Window owner) {
		if (window != null) window.dispose();
		window = new JDialog(owner, International.t("Dialogue Flow"), java.awt.Dialog.ModalityType.MODELESS);
		window.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);
		window.addWindowListener(new java.awt.event.WindowAdapter() {
			@Override public void windowActivated(java.awt.event.WindowEvent e) { refresh(); } // (a script was changed meanwhile)
		});
		view = new View();
		view.opens = (o, line) -> ScriptEditor.openScriptEditor(PCARD.pc, o, line);
		scroll = new JScrollPane(view);
		scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0x80808080, true)));
		scroll.getVerticalScrollBar().setUnitIncrement(24);
		scroll.getHorizontalScrollBar().setUnitIncrement(24);
		where = new JComboBox<>();
		where.setName("flowWhere");
		where.setRenderer(new javax.swing.DefaultListCellRenderer() {
			private static final long serialVersionUID = 1L;
			@Override public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> l, Object v, int i, boolean sel, boolean focus) {
				return super.getListCellRendererComponent(l, v instanceof OObject o ? label(o) : v, i, sel, focus);
			}
		});
		where.addActionListener(e -> { if (!filling) view.only(where.getSelectedItem() instanceof OObject o ? o : null); });
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
		bar.add(where);
		bar.add(zoom("−", "Smaller", 1 / 1.25));
		bar.add(zoom("+", "Larger", 1.25));
		JLabel note = new JLabel(International.t("A click opens the script there. Dashed: through a handler."));
		note.setForeground(Color.GRAY);
		bar.add(note);
		window.setLayout(new BorderLayout());
		window.add(bar, BorderLayout.NORTH);
		window.add(scroll, BorderLayout.CENTER);
		window.setSize(900, 620);
		window.setLocationRelativeTo(owner);
		if (timer != null) timer.stop();
		timer = new Timer(250, e -> tick());
	}
	private static JButton zoom(String text, String name, double by) {
		JButton b = new JButton(text);
		b.setFocusable(false);
		b.setToolTipText(International.t(name));
		b.getAccessibleContext().setAccessibleName(International.t(name));
		b.addActionListener(e -> view.zoom(view.zoom * by));
		return b;
	}
	/** The catalogs' texts (tools/i18n finds International.t calls): never called */
	@SuppressWarnings("unused")
	private static void labelsForCatalogs() { International.t("Smaller"); International.t("Larger"); }

	private static void tick() {
		if (!isOpen()) { timer.stop(); return; }
		if (HZ.stack() != shown) refresh();
		view.current(Dialogues.here());
	}

	/** Reads the stack's dialogues again (a script was saved, another stack opened) */
	static void refresh() {
		if (view == null) return;
		shown = HZ.stack();
		DialogueMap map = DialogueMap.of(StackProtection.canOpenScripts() ? shown : null);
		LinkedHashSet<OObject> objects = new LinkedHashSet<>();
		for (DialogueMap.Entry e : map.entries) objects.add(e.object);
		Object keep = where.getSelectedItem();
		filling = true;
		try {
			where.removeAllItems();
			where.addItem(International.t("The Whole Stack"));
			for (OObject o : objects) where.addItem(o);
			if (keep instanceof OObject && objects.contains(keep)) where.setSelectedItem(keep);
			where.setVisible(objects.size() > 1);
		}
		finally { filling = false; }
		view.show(map, where.getSelectedItem() instanceof OObject o ? o : null);
	}
	static void scriptSaved() { if (isOpen()) refresh(); }

	static String label(OObject o) {
		String s = ScriptIndex.label(o);
		return o instanceof OCardBase || o instanceof OStack || o.parent == null ? s : s + " — " + ScriptIndex.label(o.parent);
	}

	/** Takes an object and a line of its script (from 0) */
	interface Opens { void open(OObject o, int line); }

	// ------------------------------------------------------------------ the picture

	static final class Box {
		final DialogueMap.Entry entry;
		final String title, count, start, begins;
		/** x, y, width, height at zoom 1 */
		final Rectangle at = new Rectangle();
		int column;
		Box(DialogueMap.Entry e, int lines, String begins) {
			entry = e;
			title = e.name();
			count = lines == 0 ? "" : Integer.toString(lines);
			start = e.starts.isEmpty() ? "" : e.starts.get(0).handler() + (e.starts.size() > 1 ? "  +" + (e.starts.size() - 1) : "");
			this.begins = begins;
		}
	}

	static final class View extends JComponent {
		private static final long serialVersionUID = 1L;
		private static final int WIDE = 250, GAP = 70, DOWN = 22, PAD = 18, SINGLES = 4;

		Opens opens = (o, line) -> { };
		double zoom = 1;
		private DialogueMap map = DialogueMap.of(null);
		private OObject only;
		final List<Box> boxes = new ArrayList<>();
		private final Map<DialogueMap.Entry, Box> of = new HashMap<>();
		/** The names over the boxes of one object's script */
		private final List<Object[]> heads = new ArrayList<>();
		private int width, height;
		private Box over;
		private int overRow = -1;
		private Object[] now;

		View() {
			setName("dialogueFlow");
			setOpaque(true);
			setToolTipText("");
			MouseAdapter m = new MouseAdapter() {
				@Override public void mouseMoved(MouseEvent e) { over(e.getPoint()); }
				@Override public void mouseExited(MouseEvent e) { over(null); }
				@Override public void mouseClicked(MouseEvent e) {
					if (e.getButton() != MouseEvent.BUTTON1) return;
					Object[] at = at(e.getPoint());
					if (at != null) opens.open((OObject) at[0], (Integer) at[1]);
				}
				@Override public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
					if (e.isMetaDown() || e.isControlDown()) zoom(zoom * Math.pow(1.1, -e.getPreciseWheelRotation()));
					else if (getParent() != null) getParent().dispatchEvent(javax.swing.SwingUtilities.convertMouseEvent(View.this, e, getParent()));
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
			addMouseWheelListener(m);
		}
		@Override public javax.accessibility.AccessibleContext getAccessibleContext() {
			if (accessibleContext == null) accessibleContext = new AccessibleJComponent() {
				private static final long serialVersionUID = 1L;
				@Override public javax.accessibility.AccessibleRole getAccessibleRole() { return javax.accessibility.AccessibleRole.CANVAS; }
			};
			return accessibleContext;
		}
		void show(DialogueMap m, OObject only) { map = m; this.only = only; layOut(); }
		void only(OObject o) { only = o; layOut(); }
		void zoom(double z) { zoom = Math.max(0.4, Math.min(2.5, z)); fitSize(); }
		/** The object and the first line of the dialogue that goes on, or null */
		void current(Object[] at) {
			boolean same = at == null ? now == null : now != null && now[0] == at[0] && now[1].equals(at[1]);
			if (same) return;
			now = at;
			repaint();
		}
		private boolean isNow(Box b) { return now != null && now[0] == b.entry.object && now[1].equals(b.entry.script.first); }

		private static Font font() { Font f = javax.swing.UIManager.getFont("Label.font"); return f == null ? new Font(Font.DIALOG, Font.PLAIN, 13) : f; }
		private int rowHigh() { return getFontMetrics(font()).getHeight() + 4; }

		private void fitSize() {
			setPreferredSize(new Dimension((int) Math.ceil(width * zoom), (int) Math.ceil(height * zoom)));
			revalidate();
			repaint();
		}

		// ---- where the boxes are

		/** One script's dialogues under its name: those that lead to one another together, from left to right in the order they come
		 *  one after another; below them those that stand alone, side by side */
		private void layOut() {
			boxes.clear();
			of.clear();
			heads.clear();
			over = null;
			Map<DialogueMap.Entry, Integer> lines = new HashMap<>();
			Map<DialogueMap.Entry, String> begins = new HashMap<>();
			for (DialogueMap.Line l : map.lines(false)) if (!l.choice()) {
				lines.merge(l.in(), 1, Integer::sum);
				begins.putIfAbsent(l.in(), (l.name().isEmpty() ? "" : l.name() + ": ") + l.text().replace('\n', ' '));
			}
			Map<OObject, List<Box>> groups = new java.util.LinkedHashMap<>();
			for (DialogueMap.Entry e : map.entries) {
				if (only != null && e.object != only) continue;
				Box b = new Box(e, lines.getOrDefault(e, 0), begins.getOrDefault(e, ""));
				b.at.setSize(WIDE, rowHigh() * rows(b) + 10);
				boxes.add(b);
				of.put(e, b);
				groups.computeIfAbsent(e.object, k -> new ArrayList<>()).add(b);
			}
			int y = PAD;
			width = 300;
			for (Map.Entry<OObject, List<Box>> g : groups.entrySet()) {
				heads.add(new Object[] {label(g.getKey()), y});
				y = group(g.getValue(), y + rowHigh() + 6) + DOWN;
			}
			height = boxes.isEmpty() ? 200 : y;
			for (Box b : boxes) width = Math.max(width, b.at.x + b.at.width + GAP / 2);
			getAccessibleContext().setAccessibleName(International.t("Dialogue Flow"));
			getAccessibleContext().setAccessibleDescription(words());
			fitSize();
		}
		private static int rows(Box b) { return 1 + (b.start.isEmpty() ? 0 : 1) + (b.begins.isEmpty() ? 0 : 1) + b.entry.spots.size(); }

		private List<Box> next(Box b, List<Box> in) {
			List<Box> out = new ArrayList<>();
			for (DialogueMap.Spot s : b.entry.spots) for (DialogueMap.Link l : s.links) {
				Box t = l.to() == null ? null : of.get(l.to());
				if (t != null && t != b && in.contains(t) && !out.contains(t)) out.add(t);
			}
			return out;
		}
		private int group(List<Box> all, int top) {
			Map<Box, List<Box>> near = new HashMap<>();
			for (Box b : all) near.put(b, new ArrayList<>());
			for (Box b : all) for (Box t : next(b, all)) { near.get(b).add(t); near.get(t).add(b); }
			Set<Box> done = new HashSet<>();
			List<Box> alone = new ArrayList<>();
			int y = top;
			for (Box first : all) {
				if (near.get(first).isEmpty()) { alone.add(first); continue; }
				if (done.contains(first)) continue;
				List<Box> part = new ArrayList<>(List.of(first));
				done.add(first);
				for (int i = 0; i < part.size(); i++) for (Box t : near.get(part.get(i))) if (done.add(t)) part.add(t);
				part.sort(java.util.Comparator.comparingInt(all::indexOf));
				y = chain(part, y) + DOWN;
			}
			for (int i = 0; i < alone.size(); i += SINGLES) {
				int high = 0;
				for (int k = i; k < Math.min(alone.size(), i + SINGLES); k++) {
					alone.get(k).at.setLocation(PAD + (k - i) * (WIDE + DOWN), y);
					high = Math.max(high, alone.get(k).at.height);
				}
				y += high + DOWN;
			}
			return y - DOWN;
		}
		/** Those that lead to one another: each in the column after the last of those that lead to it (a way back makes none) */
		private int chain(List<Box> part, int top) {
			Set<Box> led = new HashSet<>();
			for (Box b : part) led.addAll(next(b, part));
			for (Box b : part) b.column = -1;
			for (Box b : part) if (!led.contains(b)) place(b, 0, part, new HashSet<>());
			for (Box b : part) if (b.column < 0) place(b, 0, part, new HashSet<>());
			int last = 0, bottom = top;
			for (Box b : part) last = Math.max(last, b.column);
			for (int c = 0; c <= last; c++) {
				int y = top;
				for (Box b : part) {
					if (b.column != c) continue;
					// beside the line that leads to it, when there is room
					int want = top;
					for (Box from : part) if (from.column == c - 1) {
						int at = leads(from, b);
						if (at >= 0) { want = from.at.y + at; break; }
					}
					b.at.setLocation(PAD + c * (WIDE + GAP), Math.max(y, c == 0 ? y : want));
					y = b.at.y + b.at.height + DOWN;
					bottom = Math.max(bottom, b.at.y + b.at.height);
				}
			}
			return bottom;
		}
		private void place(Box b, int column, List<Box> part, Set<Box> way) {
			if (column <= b.column || !way.add(b)) return;
			b.column = column;
			for (Box t : next(b, part)) if (!way.contains(t)) place(t, column + 1, part, way);
			way.remove(b);
		}
		/** How far down in a box its first line to another is, or -1 */
		private int leads(Box from, Box to) {
			for (int i = 0; i < from.entry.spots.size(); i++) for (DialogueMap.Link l : from.entry.spots.get(i).links) if (l.to() == to.entry) return spotY(from, i) - rowHigh();
			return -1;
		}
		/** The middle of a line of a box, from its top */
		private int spotY(Box b, int spot) { return 5 + rowHigh() * (rows(b) - b.entry.spots.size() + spot) + rowHigh() / 2; }

		// ---- the mouse

		private Box box(Point p) {
			if (p == null) return null;
			for (Box b : boxes) if (b.at.contains(p.x / zoom, p.y / zoom)) return b;
			return null;
		}
		/** The row of a box under a point: 0 the name, then what starts it and how it begins, then its lines */
		private int row(Box b, Point p) { return Math.max(0, Math.min(rows(b) - 1, (int) ((p.y / zoom - b.at.y - 5) / rowHigh()))); }
		/** What a click there opens: {the object, the line}; or null */
		Object[] at(Point p) {
			Box b = box(p);
			if (b == null) return null;
			int r = row(b, p), spot = r - (rows(b) - b.entry.spots.size());
			if (spot >= 0) return new Object[] {b.entry.object, b.entry.spots.get(spot).line};
			if (r == 1 && !b.start.isEmpty()) return new Object[] {b.entry.starts.get(0).object(), b.entry.starts.get(0).line()};
			return new Object[] {b.entry.object, b.entry.script.first};
		}
		private void over(Point p) {
			Box b = box(p);
			int r = b == null ? -1 : row(b, p);
			if (b == over && r == overRow) return;
			over = b;
			overRow = r;
			setCursor(Cursor.getPredefinedCursor(b == null ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
			repaint();
		}
		@Override public String getToolTipText(MouseEvent e) {
			Box b = box(e.getPoint());
			if (b == null) return null;
			int r = row(b, e.getPoint()), spot = r - (rows(b) - b.entry.spots.size());
			String s = spot >= 0 ? text(b.entry.spots.get(spot)) : r == 0 ? b.title : r == 1 && !b.start.isEmpty() ? starts(b) : b.begins;
			return s.length() > 160 ? s.substring(0, 160) + "…" : s;
		}
		private static String starts(Box b) {
			StringBuilder s = new StringBuilder();
			for (DialogueMap.Start t : b.entry.starts) s.append(s.length() == 0 ? "" : ", ").append(t.object() == b.entry.object ? "" : label(t.object()) + " ").append(t.handler());
			return s.toString();
		}
		/** A choice, or the way on as it reads in the box */
		private static String text(DialogueMap.Spot s) {
			if (s.choice) return s.text;
			StringBuilder b = new StringBuilder();
			for (DialogueMap.Link l : s.links) b.append(b.length() == 0 ? "→ " : ", ").append(l.name().isEmpty() ? "?" : l.name()).append(l.through() == null ? "" : " (" + l.through() + ")");
			return b.toString();
		}
		/** The whole picture in words, for a screen reader */
		private String words() {
			StringBuilder b = new StringBuilder();
			for (Box x : boxes) {
				b.append(x.title);
				for (DialogueMap.Spot s : x.entry.spots) {
					b.append("; ").append(text(s));
					if (s.choice) for (DialogueMap.Link l : s.links) b.append(" → ").append(l.name());
				}
				b.append(". ");
			}
			return b.toString();
		}

		// ---- drawing

		@Override public void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0.create();
			try {
				Color ground = javax.swing.UIManager.getColor("Panel.background");
				if (ground == null) ground = Color.WHITE;
				boolean dark = ground.getRed() * 0.299 + ground.getGreen() * 0.587 + ground.getBlue() * 0.114 < 128;
				g.setColor(ground);
				g.fillRect(0, 0, getWidth(), getHeight());
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
				g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
				Color ink = dark ? new Color(0xE6E6E8) : new Color(0x1D1D1F), soft = dark ? new Color(0xA0A0A6) : new Color(0x6E6E73);
				Font plain = font(), bold = plain.deriveFont(Font.BOLD);
				if (boxes.isEmpty()) {
					g.setFont(plain);
					g.setColor(soft);
					String s = International.t("This stack has no dialogues. They are written in scripts: dialogue \"name\" … end dialogue");
					g.drawString(s, 20, 40);
					return;
				}
				g.scale(zoom, zoom);
				for (Object[] h : heads) { g.setFont(bold.deriveFont(plain.getSize2D() + 1f)); g.setColor(ink); g.drawString((String) h[0], PAD, (Integer) h[1] + rowHigh() - 6); }
				for (Box b : boxes) lines(g, b, dark);
				for (Box b : boxes) box(g, b, dark, ink, soft, plain, bold);
			}
			finally { g.dispose(); }
		}
		private void lines(Graphics2D g, Box b, boolean dark) {
			for (int i = 0; i < b.entry.spots.size(); i++) for (DialogueMap.Link l : b.entry.spots.get(i).links) {
				Box t = l.to() == null ? null : of.get(l.to());
				if (t == null) continue;
				boolean lit = over == b || over == t;
				g.setColor(lit ? new Color(0x0A84FF) : dark ? new Color(0x7F8A99) : new Color(0x8A94A3));
				float wide = lit ? 2f : 1.4f;
				g.setStroke(l.through() == null ? new BasicStroke(wide, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
					: new BasicStroke(wide, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, new float[] {5f, 4f}, 0f));
				double x0 = b.at.x + b.at.width, y0 = b.at.y + spotY(b, i), x1 = t.at.x, y1 = t.at.y + 5 + rowHigh() / 2.0;
				Path2D.Double p = new Path2D.Double();
				p.moveTo(x0, y0);
				if (x1 > x0) {
					double k = Math.max(28, (x1 - x0) / 2);
					p.curveTo(x0 + k, y0, x1 - k, y1, x1 - 2, y1);
				}
				else {
					// back, or to one above or below: out to the right, along over the box, and in from its left
					double up = t.at.y - DOWN / 2.0, out = x0 + 14 + i * 4, left = x1 - 14;
					p.curveTo(out, y0, out, y0, out, y0 + (up > y0 ? 8 : -8));
					p.lineTo(out, up + (up > y0 ? -8 : 8));
					p.curveTo(out, up, out, up, out - 8, up);
					p.lineTo(left + 8, up);
					p.curveTo(left, up, left, up, left, up + 8);
					p.lineTo(left, y1 - 6);
					p.curveTo(left, y1, left, y1, x1 - 2, y1);
				}
				g.draw(p);
				g.setStroke(new BasicStroke(1f));
				Path2D.Double head = new Path2D.Double();
				head.moveTo(x1, y1); head.lineTo(x1 - 8, y1 - 4.5); head.lineTo(x1 - 8, y1 + 4.5); head.closePath();
				g.fill(head);
			}
		}
		private void box(Graphics2D g, Box b, boolean dark, Color ink, Color soft, Font plain, Font bold) {
			Rectangle r = b.at;
			int high = rowHigh();
			java.awt.geom.RoundRectangle2D.Double edge = new java.awt.geom.RoundRectangle2D.Double(r.x, r.y, r.width, r.height, 12, 12);
			g.setColor(dark ? new Color(0x2C2C2E) : Color.WHITE);
			g.fill(edge);
			java.awt.Shape clip = g.getClip();
			g.clip(edge);
			g.setColor(dark ? new Color(0x2F435E) : new Color(0xDFEAFA));
			g.fillRect(r.x, r.y, r.width, high + 5);
			if (over == b && overRow >= 0) { g.setColor(new Color(0x0A, 0x84, 0xFF, 36)); g.fillRect(r.x, overRow == 0 ? r.y : r.y + 5 + overRow * high, r.width, overRow == 0 ? high + 5 : high); }
			FontMetrics fm = g.getFontMetrics(plain);
			int y = r.y + 5 + high - 4 - fm.getDescent(), left = r.x + 10, room = r.width - 20;
			g.setFont(plain);
			g.setColor(soft);
			int count = b.count.isEmpty() ? 0 : fm.stringWidth(b.count) + 8;
			if (count > 0) g.drawString(b.count, r.x + r.width - 10 - fm.stringWidth(b.count), y);
			g.setFont(bold);
			g.setColor(ink);
			g.drawString(fit(b.title, g.getFontMetrics(), room - count), left, y);
			g.setFont(plain);
			if (!b.start.isEmpty()) { y += high; g.setColor(soft); g.drawString(fit(b.start, fm, room), left, y); }
			if (!b.begins.isEmpty()) { y += high; g.setColor(ink); g.drawString(fit(b.begins, fm, room), left, y); }
			for (DialogueMap.Spot s : b.entry.spots) {
				y += high;
				int in = Math.min(4, s.depth) * 12;
				boolean lost = false;
				for (DialogueMap.Link l : s.links) if (l.to() == null && !l.name().isEmpty()) lost = true;
				g.setColor(lost ? dark ? new Color(0xFF6961) : new Color(0xC62828) : s.choice ? dark ? new Color(0x8CBEFF) : new Color(0x0B57B7) : soft);
				if (s.choice) g.fill(new java.awt.geom.Ellipse2D.Double(left + in, y - fm.getAscent() / 2.0 - 1, 5, 5));
				g.drawString(fit(text(s), fm, room - in - (s.choice ? 11 : 0)), left + in + (s.choice ? 11 : 0), y);
			}
			g.setClip(clip);
			g.setColor(isNow(b) ? new Color(0xFF9F0A) : over == b ? new Color(0x0A84FF) : dark ? new Color(0x5A5A5F) : new Color(0xB9C1CC));
			g.setStroke(new BasicStroke(isNow(b) ? 3f : over == b ? 1.8f : 1f));
			g.draw(edge);
		}
		private static String fit(String s, FontMetrics fm, int room) {
			if (fm.stringWidth(s) <= room) return s;
			int n = s.length();
			while (n > 0 && fm.stringWidth(s.substring(0, n) + "…") > room) n--;
			if (n > 0 && Character.isHighSurrogate(s.charAt(n - 1))) n--;
			return s.substring(0, n) + "…";
		}
	}
}
