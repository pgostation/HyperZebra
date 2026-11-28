import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerEvent;
import java.beans.PropertyChangeListener;
import java.util.concurrent.TimeUnit;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenuBar;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JRootPane;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.UIResource;
import javax.swing.plaf.basic.BasicArrowButton;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicSeparatorUI;
import javax.swing.plaf.basic.BasicSpinnerUI;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.tree.DefaultTreeCellRenderer;

/**
 * The single-window IDE in dark mode (the system's appearance: macOS, Windows, GNOME). Java's Aqua look and feel draws its
 * controls light whatever the window's appearance, and HyperZebra ships no other look and feel, so the IDE's components
 * are styled here: every colour is mapped to its dark counterpart (its lightness turned over, its hue kept), which also
 * covers the colours the editors set themselves; the controls Aqua paints from its own light images (buttons, pop-ups,
 * scroll bars, tabs, dividers, spinners) get plain dark ones while dark. The card (and every paint canvas), the tool
 * buttons and the paint swatches stay as they are: they are the stack's and HyperCard's own look.
 * Everything is undone when the IDE goes light again or a component leaves it (an editor given back to its window).
 */
final class IdeTheme {
	private IdeTheme() {}

	/** Set on a component styled dark (Boolean.TRUE); a component that draws colours of its own listens to it. */
	static final String DARK = "hz.dark";
	/** A component's own colour for dark mode instead of the mapped one (its background). */
	static final String DARK_BACKGROUND = "hz.dark.background";
	private static final String ORIGINAL = "hz.ideTheme.original";

	/** The dark colours (marked {@link Dark}: never mapped again, wherever they are set). */
	static final Color SURFACE = dark(0x26272B), FIELD = dark(0x1D1E21), CONTROL = dark(0x3A3C42), CONTROL_PRESSED = dark(0x4C4F57),
		LINE = dark(0x4A4D55), TEXT = dark(0xE6E7EA), DIM_TEXT = dark(0x8C9099), ACCENT = dark(0x2F6FD0), TEXT_SELECTION = dark(0x3A5E8C);
	private static Color dark(int rgb) { return new Dark(new Color(rgb)); }

	// ------------------------------------------------------------------ the system's appearance

	private static volatile Boolean systemDark;
	private static volatile long lastAsked;
	private static volatile boolean asking;

	/** The property that decides it instead of the system: dark or light (tests, -Dhz.theme=light). */
	static String forced() { String f = System.getProperty("hz.theme"); return f!=null ? f : System.getProperty("hz.ide.theme"); }

	/** Whether the windows are dark now: -Dhz.theme=dark|light, else the system's appearance (as last read). */
	static boolean wantDark() {
		String forced = forced();
		if("dark".equalsIgnoreCase(forced)) return true;
		if("light".equalsIgnoreCase(forced)) return false;
		if(systemDark==null) systemDark = readSystemDark();
		return systemDark;
	}

	/** Reads the system's appearance again off the event thread (at most every few seconds); {@code changed} runs on the
	 *  event thread when it is not what it was. */
	static void recheck(Runnable changed) {
		if(forced()!=null || asking) return;
		long now = System.currentTimeMillis();
		if(now-lastAsked<4000) return;
		lastAsked = now;
		asking = true;
		Thread t = new Thread(() -> {
			try{
				boolean dark = readSystemDark();
				Boolean was = systemDark;
				systemDark = dark;
				if(was==null || was!=dark) SwingUtilities.invokeLater(changed);
			}finally{ asking = false; }
		}, "appearance");
		t.setDaemon(true);
		t.start();
	}

	private static boolean readSystemDark() {
		String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
		try{
			if(os.contains("mac")) return output("defaults", "read", "-g", "AppleInterfaceStyle").trim().equalsIgnoreCase("Dark");
			if(os.contains("win")) return output("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "/v", "AppsUseLightTheme").matches("(?s).*AppsUseLightTheme\\s+REG_DWORD\\s+0x0\\b.*");
			return output("gsettings", "get", "org.gnome.desktop.interface", "color-scheme").contains("dark");
		}catch(Exception e){ return false; }
	}

	private static String output(String... command) throws Exception {
		Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
		byte[] out = p.getInputStream().readAllBytes();
		if(!p.waitFor(3, TimeUnit.SECONDS)) p.destroyForcibly();
		return new String(out, java.nio.charset.StandardCharsets.UTF_8);
	}

	// ------------------------------------------------------------------ the windows that follow the appearance

	/** Set on the root pane of a window styled dark (Boolean.TRUE). */
	private static final String THEMED = "hz.theme.window";
	private static boolean dark;
	private static boolean installed;
	/** The IDE's root while it is shown in the card window (the card window is styled only then). */
	private static JComponent ideRoot;

	/**
	 * At start-up: HyperZebra's own windows (editors, info windows, settings, viewers) follow the system's appearance.
	 * Not styled: the card window outside the IDE, the stack's own windows (pictures, palettes, other card windows, answer and
	 * ask, the message box), the emulated Mac programs, HyperCard's floating palettes and the launcher (its own Light/Dark).
	 */
	static void install() {
		if(installed || java.awt.GraphicsEnvironment.isHeadless()) return;
		installed = true;
		dark = wantDark();
		Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
			if(e.getID()==ContainerEvent.COMPONENT_ADDED){
				//what is added to a styled window later (an editor's tab, the inspector's settings for another part) as it comes
				if(!dark) return;
				Component c = ((ContainerEvent)e).getChild();
				JRootPane rp = SwingUtilities.getRootPane(((ContainerEvent)e).getContainer());
				if(rp!=null && rp.getClientProperty(THEMED)==Boolean.TRUE && !insideSkipped(c)) style(c);
			}
			else if(e.getID()==java.awt.event.WindowEvent.WINDOW_OPENED){
				java.awt.Window w = ((java.awt.event.WindowEvent)e).getWindow();
				if(dark && themeable(w)) styleWindow(w);
			}
			else if(e.getID()==java.awt.event.WindowEvent.WINDOW_ACTIVATED) recheck(IdeTheme::followSystem);
		}, java.awt.AWTEvent.CONTAINER_EVENT_MASK | java.awt.AWTEvent.WINDOW_EVENT_MASK);
		//a change of the system's appearance while HyperZebra is in front (the Control Center, an automatic switch at dusk)
		javax.swing.Timer t = new javax.swing.Timer(5000, e -> { if(java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow()!=null) recheck(IdeTheme::followSystem); });
		t.start();
	}

	/** The system's appearance as last read: every window that follows it goes dark or light. */
	static void followSystem() { setDark(wantDark()); }

	/** Every window that follows the appearance dark or light. */
	static void setDark(boolean on) {
		install();
		dark = on;
		for(java.awt.Window w : java.awt.Window.getWindows()){
			JRootPane rp = w instanceof javax.swing.RootPaneContainer ? ((javax.swing.RootPaneContainer)w).getRootPane() : null;
			boolean themed = rp!=null && rp.getClientProperty(THEMED)==Boolean.TRUE;
			if(on && !themed && themeable(w)) styleWindow(w);
			else if(!on && themed) unstyleWindow(w);
		}
	}

	static boolean isDark() { return dark; }

	/** Whether a window follows the appearance (see {@link #install}). */
	static boolean themeable(java.awt.Window w) { return w.isDisplayable() && follows(w); }

	private static boolean follows(java.awt.Window w) {
		if(!(w instanceof javax.swing.RootPaneContainer)) return false;
		String n = w.getClass().getSimpleName();
		if(n.equals("PCARD")) return ideRoot!=null && ((PCARD)w).getContentPane()==ideRoot; //the card window: as the IDE only
		if(n.equals("GPictWindow") || n.equals("GStackWindow") || n.equals("GMsg") || n.equals("GDialog") || n.equals("GLauncher")
			|| n.equals("GVisualEffectWindow")) return false;
		for(java.awt.Window o = w.getOwner(); o!=null; o = o.getOwner()) if(o.getClass().getSimpleName().equals("GLauncher")) return false;
		Container content = ((javax.swing.RootPaneContainer)w).getContentPane();
		if(content!=null && content.getClass().getName().contains("MacAppHost")) return false; //an emulated program's window
		if(w instanceof javax.swing.JWindow){ //a pop-up of a styled window (script completion), not a floating palette
			java.awt.Window o = w.getOwner();
			JRootPane rp = o instanceof javax.swing.RootPaneContainer ? ((javax.swing.RootPaneContainer)o).getRootPane() : null;
			return rp!=null && rp.getClientProperty(THEMED)==Boolean.TRUE;
		}
		if(w instanceof java.awt.Frame && ((java.awt.Frame)w).isUndecorated()) return false;
		if(w instanceof java.awt.Dialog && ((java.awt.Dialog)w).isUndecorated()) return false;
		return true;
	}

	private static void styleWindow(java.awt.Window w) {
		JRootPane rp = ((javax.swing.RootPaneContainer)w).getRootPane();
		rp.putClientProperty(THEMED, Boolean.TRUE);
		style(rp);
		titleBar(w, true);
		rp.revalidate();
		rp.repaint();
	}

	private static void unstyleWindow(java.awt.Window w) {
		JRootPane rp = ((javax.swing.RootPaneContainer)w).getRootPane();
		rp.putClientProperty(THEMED, null);
		restore(rp);
		titleBar(w, false);
		rp.revalidate();
		rp.repaint();
	}

	/** The IDE is shown in the card window with {@code root} as its content: the window follows the appearance meanwhile. */
	static void attach(JRootPane rootPane, JComponent root) {
		install();
		ideRoot = root;
		java.awt.Window w = SwingUtilities.getWindowAncestor(rootPane);
		if(dark && w!=null) styleWindow(w);
	}

	/** The IDE is left: the card window is the classic one, light (its title bar too). */
	static void detach(JRootPane rootPane) {
		java.awt.Window w = SwingUtilities.getWindowAncestor(rootPane);
		if(w!=null && rootPane.getClientProperty(THEMED)==Boolean.TRUE) unstyleWindow(w);
		ideRoot = null;
	}

	/** For tests: the IDE (and the other windows) dark or light now, whatever the system's appearance. */
	static void setDark(JRootPane rootPane, boolean on) { setDark(on); }

	/** A component leaves a styled window for one that is not (a hosted window's content given back): light again. */
	static void release(Component c) {
		if(c!=null) restore(c);
	}

	/** A window the IDE hosted gets its content back: it stays dark when the window follows the appearance (the script
	 *  editor), else it is light again. */
	static void givenBack(java.awt.Window w, Component content) {
		if(dark && follows(w)) ((javax.swing.RootPaneContainer)w).getRootPane().putClientProperty(THEMED, Boolean.TRUE);
		else release(content);
	}

	private static java.lang.reflect.Method appearance;
	private static boolean noAppearance;

	/** macOS: the window's title bar dark or light (NativeWindowAppearanceMac; the JDK has no per-window appearance). Later on
	 *  the event thread, so that the window has its size (the IDE's) when it is looked for. */
	private static void titleBar(java.awt.Window w, boolean on) {
		if(noAppearance || !System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac")) return;
		SwingUtilities.invokeLater(() -> {
			String title = w instanceof java.awt.Frame ? ((java.awt.Frame)w).getTitle() : w instanceof java.awt.Dialog ? ((java.awt.Dialog)w).getTitle() : null;
			if(title==null || !w.isDisplayable()) return;
			try{
				if(appearance==null) appearance = Class.forName("NativeWindowAppearanceMac").getMethod("set", String.class, int.class, int.class, boolean.class);
				appearance.invoke(null, title, w.getWidth(), w.getHeight(), on);
			}catch(Throwable t){ noAppearance = true; } //(no FFM, another platform's build): the title bar stays as it is
		});
	}

	/** {@code light}, or its dark counterpart while {@code c} is styled dark (for colours a component paints itself). */
	static Color adapt(Component c, Color light) {
		if(light==null || light instanceof Dark || !(c instanceof JComponent) || ((JComponent)c).getClientProperty(DARK)!=Boolean.TRUE) return light;
		return new Dark(map(light));
	}

	/** A colour already made for dark mode (by {@link #adapt}): set on a styled component, it is kept as it is. */
	private static final class Dark extends Color {
		private static final long serialVersionUID = 1L;
		Dark(Color c) { super(c.getRed(), c.getGreen(), c.getBlue(), c.getAlpha()); }
	}

	/** The dark counterpart of a colour: its lightness turned over (to 10%–92%), its hue, saturation and alpha kept. */
	static Color map(Color c) {
		if(c==null || c instanceof Dark) return c; //made for dark already
		float[] hsl = hsl(c);
		float l = 0.10f+0.82f*(1-hsl[2]);
		Color m = fromHsl(hsl[0], hsl[1], l, c.getAlpha());
		return c instanceof UIResource ? new javax.swing.plaf.ColorUIResource(m) : m;
	}

	private static float[] hsl(Color c) {
		float r = c.getRed()/255f, g = c.getGreen()/255f, b = c.getBlue()/255f;
		float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), l = (max+min)/2, h = 0, s = 0;
		if(max!=min){
			float d = max-min;
			s = l>0.5f ? d/(2-max-min) : d/(max+min);
			if(max==r) h = (g-b)/d+(g<b ? 6 : 0); else if(max==g) h = (b-r)/d+2; else h = (r-g)/d+4;
			h /= 6;
		}
		return new float[]{h, s, l};
	}

	private static Color fromHsl(float h, float s, float l, int alpha) {
		float r, g, b;
		if(s==0) r = g = b = l;
		else{
			float q = l<0.5f ? l*(1+s) : l+s-l*s, p = 2*l-q;
			r = hue(p, q, h+1f/3); g = hue(p, q, h); b = hue(p, q, h-1f/3);
		}
		return new Color(Math.round(r*255), Math.round(g*255), Math.round(b*255), alpha);
	}

	private static float hue(float p, float q, float t) {
		if(t<0) t += 1; if(t>1) t -= 1;
		if(t<1f/6) return p+(q-p)*6*t;
		if(t<1f/2) return q;
		if(t<2f/3) return p+(q-p)*(2f/3-t)*6;
		return p;
	}

	/** What a component had before it was styled dark (to give back), and its listener for the colours set later. */
	private static final class Original {
		Color background, foreground, caret, selection, selectedText, treeText, treeBack;
		Border border;
		boolean swappedUI, opaque;
		PropertyChangeListener listener;
		boolean applying;
		/** Colours set again and again (a component that sets its colour while it paints): left as the code sets them. */
		int changes; long since;
	}

	/** Not styled: the stack's card and paint canvases, HyperCard's tool buttons and paint swatches, menus. */
	private static boolean skipped(Component c) {
		if(c instanceof JMenuBar) return true; //(the screen menu bar is the system's; in a window it stays as it is)
		String n = c.getClass().getSimpleName();
		if(n.equals("MyPanel") || n.equals("TBButton") || n.equals("CPButton") || n.equals("PatButton") || n.equals("GradButton") || n.equals("TransButton")) return true;
		if(c instanceof javax.swing.JComponent && ((javax.swing.JComponent)c).getClientProperty("hz.theme.skip")==Boolean.TRUE) return true; //(the IDE paint pane's colour and pattern grids)
		return PCARD.pc!=null && c==PCARD.pc.mainPane;
	}

	/** Whether {@code c} is in the card (a part added when a card is shown) or another component that is not styled. */
	private static boolean insideSkipped(Component c) {
		for(Component p = c.getParent(); p!=null && !(p instanceof java.awt.Window); p = p.getParent()) if(skipped(p)) return true;
		return false;
	}

	private static void style(Component c) {
		if(skipped(c)) return;
		if(c instanceof JComponent) styleOne((JComponent)c);
		if(c instanceof Container) for(Component k : ((Container)c).getComponents()) style(k);
		if(c instanceof JScrollPane){ // the scroll bars are children too, the corners not always
			JScrollPane sp = (JScrollPane)c;
			for(String corner : new String[]{JScrollPane.UPPER_RIGHT_CORNER, JScrollPane.LOWER_RIGHT_CORNER, JScrollPane.LOWER_LEFT_CORNER, JScrollPane.UPPER_LEFT_CORNER}){
				Component k = sp.getCorner(corner);
				if(k!=null) style(k);
			}
		}
	}

	private static void restore(Component c) {
		if(c instanceof JComponent) restoreOne((JComponent)c);
		if(c instanceof Container) for(Component k : ((Container)c).getComponents()) restore(k);
	}

	private static void styleOne(JComponent c) {
		if(c.getClientProperty(ORIGINAL)!=null) return;
		Original o = new Original();
		o.background = c.getBackground();
		o.foreground = c.getForeground();
		o.border = c.getBorder();
		o.opaque = c.isOpaque();
		c.putClientProperty(ORIGINAL, o);
		apply(c, o);
		o.listener = e -> {
			if(o.applying || c.getClientProperty(ORIGINAL)!=o || e.getNewValue() instanceof Dark) return;
			long now = System.currentTimeMillis();
			if(now-o.since>1000){ o.since = now; o.changes = 0; }
			if(++o.changes>12) return;
			switch(e.getPropertyName()){
				case "background": o.background = (Color)e.getNewValue(); break;
				case "foreground": o.foreground = (Color)e.getNewValue(); break;
				case "border": o.border = (Border)e.getNewValue(); break;
				case "UI": o.swappedUI = false; break; //Aqua's again (updateUI): its colours came with it
				default: return;
			}
			SwingUtilities.invokeLater(() -> { if(c.getClientProperty(ORIGINAL)==o) apply(c, o); });
		};
		for(String p : new String[]{"background", "foreground", "border", "UI"}) c.addPropertyChangeListener(p, o.listener);
		c.putClientProperty(DARK, Boolean.TRUE);
	}

	private static void apply(JComponent c, Original o) {
		o.applying = true;
		try{
			boolean aqua = c.getUI()!=null && c.getUI().getClass().getName().startsWith("com.apple.laf.");
			//the dark UI first: installing it puts the look and feel's (light) colours in, which the lines below replace
			if(aqua && swapUI(c)) o.swappedUI = true;
			Color own = (Color)c.getClientProperty(DARK_BACKGROUND);
			if(c instanceof javax.swing.text.JTextComponent) c.setBackground(o.background instanceof UIResource || o.background==null ? new javax.swing.plaf.ColorUIResource(FIELD) : map(o.background));
			else if(c instanceof JComboBox && (o.background instanceof UIResource || o.background==null)) c.setBackground(new javax.swing.plaf.ColorUIResource(CONTROL));
			else if(c instanceof JList || c instanceof JTree || c instanceof JTable) c.setBackground(o.background instanceof UIResource || o.background==null ? new javax.swing.plaf.ColorUIResource(FIELD) : map(o.background));
			else c.setBackground(own!=null ? own : o.background instanceof UIResource || o.background==null ? new javax.swing.plaf.ColorUIResource(SURFACE) : map(o.background));
			c.setForeground(o.foreground instanceof UIResource || o.foreground==null ? new javax.swing.plaf.ColorUIResource(TEXT) : map(o.foreground));
			if(o.border!=null) c.setBorder(darkBorder(c, o.border));
			if(c instanceof javax.swing.text.JTextComponent){
				javax.swing.text.JTextComponent t = (javax.swing.text.JTextComponent)c;
				if(o.caret==null){ o.caret = t.getCaretColor(); o.selection = t.getSelectionColor(); o.selectedText = t.getSelectedTextColor(); }
				t.setCaretColor(TEXT); t.setSelectionColor(TEXT_SELECTION); t.setSelectedTextColor(Color.WHITE);
			}
			if(c instanceof JTree && ((JTree)c).getCellRenderer() instanceof DefaultTreeCellRenderer){
				DefaultTreeCellRenderer r = (DefaultTreeCellRenderer)((JTree)c).getCellRenderer();
				if(o.treeText==null){ o.treeText = r.getTextNonSelectionColor(); o.treeBack = r.getBackgroundNonSelectionColor(); }
				r.setTextNonSelectionColor(TEXT); r.setBackgroundNonSelectionColor(FIELD);
			}
			if(c instanceof JTable && ((JTable)c).getTableHeader()!=null) style(((JTable)c).getTableHeader());
		}finally{ o.applying = false; }
	}

	private static void restoreOne(JComponent c) {
		Object v = c.getClientProperty(ORIGINAL);
		if(!(v instanceof Original)) return;
		Original o = (Original)v;
		c.putClientProperty(ORIGINAL, null);
		for(String p : new String[]{"background", "foreground", "border", "UI"}) c.removePropertyChangeListener(p, o.listener);
		if(o.swappedUI) c.updateUI();
		c.setBackground(o.background);
		c.setForeground(o.foreground);
		c.setBorder(o.border);
		c.setOpaque(o.opaque);
		if(c instanceof javax.swing.text.JTextComponent && o.caret!=null){
			javax.swing.text.JTextComponent t = (javax.swing.text.JTextComponent)c;
			t.setCaretColor(o.caret); t.setSelectionColor(o.selection); t.setSelectedTextColor(o.selectedText);
		}
		if(c instanceof JTree && o.treeText!=null && ((JTree)c).getCellRenderer() instanceof DefaultTreeCellRenderer){
			DefaultTreeCellRenderer r = (DefaultTreeCellRenderer)((JTree)c).getCellRenderer();
			r.setTextNonSelectionColor(o.treeText); r.setBackgroundNonSelectionColor(o.treeBack);
		}
		c.putClientProperty(DARK, null);
		c.repaint();
	}

	/** Aqua's light bezels become a dark line; borders with colours of their own get the dark colours. */
	private static Border darkBorder(JComponent c, Border b) {
		if(b instanceof CompoundBorder) return new CompoundBorder(darkBorder(c, ((CompoundBorder)b).getOutsideBorder()), darkBorder(c, ((CompoundBorder)b).getInsideBorder()));
		if(b==null || b instanceof EmptyBorder && !(b instanceof MatteBorder)) return b;
		if(b instanceof MatteBorder){
			MatteBorder m = (MatteBorder)b;
			if(m.getTileIcon()!=null) return b;
			Insets i = m.getBorderInsets();
			return BorderFactory.createMatteBorder(i.top, i.left, i.bottom, i.right, map(m.getMatteColor()));
		}
		if(b instanceof LineBorder) return new LineBorder(map(((LineBorder)b).getLineColor()), ((LineBorder)b).getThickness(), ((LineBorder)b).getRoundedCorners());
		if(b instanceof TitledBorder){
			TitledBorder t = (TitledBorder)b;
			TitledBorder n = new TitledBorder(darkBorder(c, t.getBorder()), t.getTitle(), t.getTitleJustification(), t.getTitlePosition(), t.getTitleFont(), TEXT);
			return n;
		}
		if(b instanceof UIResource){
			//Aqua's own: the same room, a dark line where it drew a bezel (buttons get theirs from their UI below)
			Insets i = b.getBorderInsets(c);
			if(c instanceof AbstractButton){
				//a margin of the button's own (a small − / + button): kept, so its text still fits; else a dark button's room
				Insets m = ((AbstractButton)c).getMargin();
				if(m!=null && !(m instanceof UIResource)) return new EmptyBorder(m.top+1, m.left+2, m.bottom+1, m.right+2);
				return new EmptyBorder(Math.min(i.top, 3), Math.min(i.left, 8), Math.min(i.bottom, 3), Math.min(i.right, 8));
			}
			if(c instanceof javax.swing.text.JTextComponent || c instanceof JScrollPane || c instanceof JSpinner || c instanceof JComboBox)
				return new CompoundBorder(new LineBorder(LINE), new EmptyBorder(Math.max(0, i.top-1), Math.max(0, i.left-1), Math.max(0, i.bottom-1), Math.max(0, i.right-1)));
			return new EmptyBorder(i);
		}
		return b;
	}

	/** A dark UI for the controls Aqua paints light; true when one was put in. */
	private static boolean swapUI(JComponent c) {
		if(c instanceof JPopupMenu){ ((JPopupMenu)c).setUI(new javax.swing.plaf.basic.BasicPopupMenuUI()); c.setBorder(new LineBorder(LINE)); return true; }
		if(c instanceof javax.swing.JMenu){ ((javax.swing.JMenu)c).setUI(new DarkMenuUI()); return true; }
		if(c instanceof javax.swing.JCheckBoxMenuItem){ ((javax.swing.JMenuItem)c).setUI(new DarkCheckItemUI()); return true; }
		if(c instanceof javax.swing.JRadioButtonMenuItem){ ((javax.swing.JMenuItem)c).setUI(new DarkRadioItemUI()); return true; }
		if(c instanceof javax.swing.JMenuItem){ ((javax.swing.JMenuItem)c).setUI(new DarkMenuItemUI()); return true; }
		if(c instanceof JCheckBox || c instanceof JRadioButton) return false; //Aqua's box and dot read on dark; the text is light
		if(c instanceof AbstractButton){
			AbstractButton b = (AbstractButton)c;
			if(!b.isContentAreaFilled() && !b.isBorderPainted()) return false; //a bare glyph (a tab's ×): its text colour is enough
			if(!(c instanceof JButton) && !(c instanceof JToggleButton)) return false;
			b.setUI(new DarkButtonUI());
			b.setOpaque(false);
			return true;
		}
		if(c instanceof JComboBox){ ((JComboBox<?>)c).setUI(new DarkComboUI()); return true; }
		if(c instanceof JScrollBar){ ((JScrollBar)c).setUI(new DarkScrollBarUI()); return true; }
		if(c instanceof JTabbedPane){ ((JTabbedPane)c).setUI(new DarkTabsUI()); return true; }
		if(c instanceof JSplitPane){
			JSplitPane sp = (JSplitPane)c;
			int size = sp.getDividerSize(), at = sp.getDividerLocation();
			sp.setUI(new DarkSplitUI());
			sp.setDividerSize(size);
			if(at>=0) sp.setDividerLocation(at);
			return true;
		}
		if(c instanceof JSpinner){ ((JSpinner)c).setUI(new DarkSpinnerUI()); return true; }
		if(c instanceof JSeparator){ ((JSeparator)c).setUI(new DarkSeparatorUI()); return true; }
		return false;
	}

	// ------------------------------------------------------------------ the dark controls

	/** Menu items of pop-up menus (the timeline's + Add, a list's context menu): the item under the pointer in the accent
	 *  colour, accelerators and disabled items dim. */
	static final class DarkMenuItemUI extends javax.swing.plaf.basic.BasicMenuItemUI {
		@Override protected void installDefaults() { super.installDefaults(); selectionBackground = ACCENT; selectionForeground = Color.WHITE;
			acceleratorForeground = DIM_TEXT; acceleratorSelectionForeground = Color.WHITE; disabledForeground = DIM_TEXT; menuItem.setBorder(new EmptyBorder(3, 6, 3, 10)); }
	}
	static final class DarkMenuUI extends javax.swing.plaf.basic.BasicMenuUI {
		@Override protected void installDefaults() { super.installDefaults(); selectionBackground = ACCENT; selectionForeground = Color.WHITE;
			acceleratorForeground = DIM_TEXT; acceleratorSelectionForeground = Color.WHITE; disabledForeground = DIM_TEXT; menuItem.setBorder(new EmptyBorder(3, 6, 3, 10)); }
	}
	static final class DarkCheckItemUI extends javax.swing.plaf.basic.BasicCheckBoxMenuItemUI {
		@Override protected void installDefaults() { super.installDefaults(); selectionBackground = ACCENT; selectionForeground = Color.WHITE;
			acceleratorForeground = DIM_TEXT; acceleratorSelectionForeground = Color.WHITE; disabledForeground = DIM_TEXT; menuItem.setBorder(new EmptyBorder(3, 6, 3, 10)); }
	}
	static final class DarkRadioItemUI extends javax.swing.plaf.basic.BasicRadioButtonMenuItemUI {
		@Override protected void installDefaults() { super.installDefaults(); selectionBackground = ACCENT; selectionForeground = Color.WHITE;
			acceleratorForeground = DIM_TEXT; acceleratorSelectionForeground = Color.WHITE; disabledForeground = DIM_TEXT; menuItem.setBorder(new EmptyBorder(3, 6, 3, 10)); }
	}

	private static Graphics2D smooth(Graphics g) {
		Graphics2D g2 = (Graphics2D)g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		return g2;
	}

	static final class DarkButtonUI extends BasicButtonUI {
		@Override public void paint(Graphics g, JComponent c) {
			AbstractButton b = (AbstractButton)c;
			javax.swing.ButtonModel m = b.getModel();
			if(b.isContentAreaFilled() || b.isBorderPainted()){
				Graphics2D g2 = smooth(g);
				Color fill = m.isPressed() && m.isArmed() ? CONTROL_PRESSED : m.isSelected() ? ACCENT : m.isRollover() ? CONTROL_PRESSED : CONTROL;
				g2.setColor(fill);
				g2.fillRoundRect(1, 1, c.getWidth()-2, c.getHeight()-2, 8, 8);
				g2.setColor(LINE);
				g2.setStroke(new BasicStroke(1f));
				g2.drawRoundRect(1, 1, c.getWidth()-3, c.getHeight()-3, 8, 8);
				g2.dispose();
			}
			super.paint(g, c);
		}
		@Override protected void paintButtonPressed(Graphics g, AbstractButton b) {}
		@Override protected void paintText(Graphics g, AbstractButton b, Rectangle r, String text) {
			g.setColor(b.isEnabled() ? TEXT : DIM_TEXT);
			BasicGraphicsUtils.drawStringUnderlineCharAt(b, (Graphics2D)g, text, b.getDisplayedMnemonicIndex(), r.x+getTextShiftOffset(), r.y+g.getFontMetrics().getAscent()+getTextShiftOffset());
		}
		@Override protected void paintFocus(Graphics g, AbstractButton b, Rectangle viewRect, Rectangle textRect, Rectangle iconRect) {}
		@Override public Dimension getPreferredSize(JComponent c) {
			Dimension d = super.getPreferredSize(c);
			return d==null ? null : new Dimension(d.width, Math.max(d.height, 22));
		}
	}

	private static JButton arrow(int direction) {
		BasicArrowButton a = new BasicArrowButton(direction, CONTROL, CONTROL, TEXT, CONTROL){
			private static final long serialVersionUID = 1L;
			@Override public void paint(Graphics g) {
				g.setColor(getModel().isPressed() ? CONTROL_PRESSED : CONTROL);
				g.fillRect(0, 0, getWidth(), getHeight());
				int s = Math.max(4, Math.min(getWidth(), getHeight())/3);
				paintTriangle(g, (getWidth()-s)/2, (getHeight()-s)/2, s, direction, isEnabled());
			}
		};
		a.setBorder(BorderFactory.createEmptyBorder());
		a.setFocusable(false);
		return a;
	}

	static final class DarkComboUI extends BasicComboBoxUI {
		@Override protected JButton createArrowButton() { return arrow(SwingConstants.SOUTH); }
		/** The value in the dark colours: no selection colour when focused (Aqua shows none either), and none of the look
		 *  and feel's light colours when disabled. */
		@SuppressWarnings("unchecked")
		@Override public void paintCurrentValue(Graphics g, Rectangle bounds, boolean hasFocus) {
			javax.swing.ListCellRenderer<Object> r = (javax.swing.ListCellRenderer<Object>)comboBox.getRenderer();
			Component c = r.getListCellRendererComponent(listBox, comboBox.getSelectedItem(), -1, false, false);
			c.setFont(comboBox.getFont());
			c.setForeground(comboBox.isEnabled() ? TEXT : DIM_TEXT);
			c.setBackground(CONTROL);
			if(c instanceof JComponent) ((JComponent)c).setOpaque(true);
			currentValuePane.paintComponent(g, c, comboBox, bounds.x, bounds.y, bounds.width, bounds.height, c instanceof javax.swing.JPanel);
		}
		@Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) {
			g.setColor(CONTROL);
			g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
		}
		@Override protected javax.swing.ListCellRenderer<Object> createRenderer() {
			return new javax.swing.plaf.basic.BasicComboBoxRenderer.UIResource(){
				private static final long serialVersionUID = 1L;
				@Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus) {
					super.getListCellRendererComponent(list, value, index, sel, focus);
					setBackground(sel && index>=0 ? ACCENT : index<0 ? CONTROL : FIELD);
					setForeground(TEXT);
					return this;
				}
			};
		}
		@Override public void installUI(JComponent c) {
			super.installUI(c);
			c.setBorder(new LineBorder(LINE));
			listBox.setBackground(FIELD);
			listBox.setForeground(TEXT);
			listBox.setSelectionBackground(ACCENT);
			listBox.setSelectionForeground(Color.WHITE);
		}
	}

	static final class DarkScrollBarUI extends BasicScrollBarUI {
		@Override protected void configureScrollBarColors() {
			thumbColor = new Color(0x5C, 0x60, 0x68); trackColor = SURFACE;
			thumbHighlightColor = thumbDarkShadowColor = thumbLightShadowColor = thumbColor;
			trackHighlightColor = trackColor;
		}
		@Override protected JButton createDecreaseButton(int orientation) { return none(); }
		@Override protected JButton createIncreaseButton(int orientation) { return none(); }
		private static JButton none() {
			JButton b = new JButton();
			Dimension z = new Dimension(0, 0);
			b.setPreferredSize(z); b.setMinimumSize(z); b.setMaximumSize(z);
			return b;
		}
		@Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) { g.setColor(SURFACE); g.fillRect(r.x, r.y, r.width, r.height); }
		@Override protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
			if(r.isEmpty() || !scrollbar.isEnabled()) return;
			Graphics2D g2 = smooth(g);
			g2.setColor(isThumbRollover() ? new Color(0x78, 0x7C, 0x85) : thumbColor);
			boolean v = scrollbar.getOrientation()==JScrollBar.VERTICAL;
			int pad = 3;
			if(v) g2.fillRoundRect(r.x+pad, r.y+2, r.width-2*pad, r.height-4, r.width-2*pad, r.width-2*pad);
			else g2.fillRoundRect(r.x+2, r.y+pad, r.width-4, r.height-2*pad, r.height-2*pad, r.height-2*pad);
			g2.dispose();
		}
	}

	static final class DarkTabsUI extends BasicTabbedPaneUI {
		@Override protected void installDefaults() {
			super.installDefaults();
			highlight = lightHighlight = shadow = darkShadow = LINE;
			focus = ACCENT;
			tabAreaInsets = new Insets(3, 6, 0, 6);
			contentBorderInsets = new Insets(1, 0, 0, 0);
		}
		@Override protected void paintTabBackground(Graphics g, int placement, int index, int x, int y, int w, int h, boolean selected) {
			g.setColor(selected ? CONTROL_PRESSED : CONTROL);
			g.fillRect(x, y, w, h);
		}
		@Override protected void paintTabBorder(Graphics g, int placement, int index, int x, int y, int w, int h, boolean selected) {
			g.setColor(LINE);
			g.drawRect(x, y, w-1, h);
			if(selected){ g.setColor(ACCENT); g.fillRect(x+1, y+h-2, w-2, 2); }
		}
		@Override protected void paintFocusIndicator(Graphics g, int placement, Rectangle[] rects, int index, Rectangle iconRect, Rectangle textRect, boolean selected) {}
		@Override protected void paintContentBorder(Graphics g, int placement, int selectedIndex) {
			Insets in = tabPane.getInsets();
			int y = in.top+calculateTabAreaHeight(placement, runCount, maxTabHeight);
			g.setColor(LINE);
			g.drawLine(in.left, y, tabPane.getWidth()-in.right, y);
		}
		@Override protected void paintText(Graphics g, int placement, java.awt.Font font, java.awt.FontMetrics metrics, int index, String title, Rectangle textRect, boolean selected) {
			g.setFont(font);
			g.setColor(tabPane.isEnabledAt(index) ? TEXT : DIM_TEXT);
			BasicGraphicsUtils.drawStringUnderlineCharAt(tabPane, (Graphics2D)g, title, -1, textRect.x, textRect.y+metrics.getAscent());
		}
	}

	static final class DarkSplitUI extends BasicSplitPaneUI {
		@Override public BasicSplitPaneDivider createDefaultDivider() {
			return new BasicSplitPaneDivider(this){
				private static final long serialVersionUID = 1L;
				@Override public void paint(Graphics g) {
					g.setColor(SURFACE);
					g.fillRect(0, 0, getWidth(), getHeight());
					g.setColor(LINE);
					if(orientation==JSplitPane.HORIZONTAL_SPLIT) g.drawLine(getWidth()/2, 0, getWidth()/2, getHeight());
					else g.drawLine(0, getHeight()/2, getWidth(), getHeight()/2);
					super.paint(g); //the one-touch arrows
				}
				@Override protected JButton createLeftOneTouchButton() { return oneTouch(orientation==JSplitPane.HORIZONTAL_SPLIT ? SwingConstants.WEST : SwingConstants.NORTH); }
				@Override protected JButton createRightOneTouchButton() { return oneTouch(orientation==JSplitPane.HORIZONTAL_SPLIT ? SwingConstants.EAST : SwingConstants.SOUTH); }
				private JButton oneTouch(int direction) {
					JButton b = new JButton(){
						private static final long serialVersionUID = 1L;
						@Override public void paint(Graphics g) {
							g.setColor(DIM_TEXT);
							int s = Math.min(getWidth(), getHeight())-1;
							int[] xs, ys;
							int x = (getWidth()-s)/2, y = (getHeight()-s)/2;
							switch(direction){
								case SwingConstants.WEST: xs = new int[]{x+s, x, x+s}; ys = new int[]{y, y+s/2, y+s}; break;
								case SwingConstants.EAST: xs = new int[]{x, x+s, x}; ys = new int[]{y, y+s/2, y+s}; break;
								case SwingConstants.NORTH: xs = new int[]{x, x+s/2, x+s}; ys = new int[]{y+s, y, y+s}; break;
								default: xs = new int[]{x, x+s/2, x+s}; ys = new int[]{y, y+s, y}; break;
							}
							g.fillPolygon(xs, ys, 3);
						}
					};
					b.setBorder(BorderFactory.createEmptyBorder());
					b.setFocusPainted(false);
					b.setRequestFocusEnabled(false);
					b.setCursor(java.awt.Cursor.getDefaultCursor());
					return b;
				}
			};
		}
		@Override public void installUI(JComponent c) {
			super.installUI(c);
			c.setBorder(null);
		}
	}

	static final class DarkSpinnerUI extends BasicSpinnerUI {
		@Override protected Component createNextButton() { Component b = arrow(SwingConstants.NORTH); installNextButtonListeners(b); return b; }
		@Override protected Component createPreviousButton() { Component b = arrow(SwingConstants.SOUTH); installPreviousButtonListeners(b); return b; }
		@Override public void installUI(JComponent c) {
			super.installUI(c);
			c.setBorder(new LineBorder(LINE));
		}
	}

	static final class DarkSeparatorUI extends BasicSeparatorUI {
		@Override public void paint(Graphics g, JComponent c) {
			g.setColor(LINE);
			Dimension s = c.getSize();
			if(((JSeparator)c).getOrientation()==SwingConstants.VERTICAL) g.drawLine(s.width/2, 2, s.width/2, s.height-3);
			else g.drawLine(0, s.height/2, s.width, s.height/2);
		}
	}

}
