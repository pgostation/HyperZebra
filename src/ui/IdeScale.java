import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.event.ContainerEvent;
import java.beans.PropertyChangeListener;
import java.util.prefs.Preferences;
import javax.swing.CellRendererPane;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenuBar;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;

/**
 * The size of the IDE's own interface (Tool > IDE Size): the text of its tabs, trees, lists, bars and inspector, and the row
 * heights that go with it, at 90–150%. Like {@link IdeTheme} it styles the IDE's subtree in the card window while the IDE is
 * shown (and what is added to it later: an editor's tab, the inspector's settings for another part) and puts the sizes back
 * when the IDE is left. Not scaled: the card itself (its parts and paint), HyperCard's tool buttons, the script text (it has
 * its own size: the script editor's Text Size menu) and menus.
 *
 * Each component keeps the font its code gave it ({@code Base}); a font the code sets later becomes the new base. A font the
 * code derived from the scaled one (bold of the same size) keeps the base size, so sizes never grow on top of each other.
 * Components whose font is inherited from their parent are left alone: they follow the parent.
 */
final class IdeScale {
	private IdeScale() {}

	/** The sizes offered in the menu (percent). */
	static final int[] CHOICES = {90, 100, 115, 130, 150};
	/** The menu's name for CHOICES[i]. */
	static String label(int i) {
		switch(i){
			case 0: return International.t("Small");
			case 1: return International.t("Standard");
			case 2: return International.t("Large");
			case 3: return International.t("Extra Large");
			default: return International.t("Largest");
		}
	}

	private static int percent = 100;
	private static boolean loaded;
	private static boolean installed;
	/** The IDE's root while it is shown. */
	private static JComponent ideRoot;
	private static final String BASE = "hz.ideScale.base";
	/** A component (and what is inside it) that keeps its own size. */
	static final String KEEP = "hz.ideScale.keep";

	private static Preferences prefs() {
		return GIde.usePrefs ? Preferences.userRoot().node("HyperZebra/IDE") : null;
	}

	static int percent() {
		if(!loaded){
			loaded = true;
			Preferences p = prefs();
			String forced = System.getProperty("hz.ide.size");
			try{
				int v = forced!=null ? Integer.parseInt(forced.trim()) : p!=null ? p.getInt("size", 100) : 100;
				percent = clamp(v);
			}catch(RuntimeException e){ percent = 100; }
		}
		return percent;
	}

	private static int clamp(int v) { return Math.max(75, Math.min(200, v)); }

	static float factor() { return percent()/100f; }

	/** {@code n} pixels at the IDE's size. */
	static int px(int n) { return Math.round(n*factor()); }

	/** The factor for drawing inside {@code c}: the IDE's size when {@code c} is scaled with the IDE, else 1. */
	static float factorFor(JComponent c) {
		return c!=null && c.getClientProperty(BASE)!=null ? factor() : 1f;
	}

	/** Tool > IDE Size: the IDE's text and rows at {@code p} percent (kept for the next launch). */
	static void setPercent(int p) {
		p = clamp(p);
		int old = percent();
		if(p==old) return;
		percent = p;
		Preferences pr = prefs();
		if(pr!=null) pr.putInt("size", p);
		if(ideRoot!=null){
			apply(ideRoot);
			ideRoot.revalidate();
			ideRoot.repaint();
		}
		GIde.sizeChanged(old, p);
	}

	/** The IDE is shown with {@code root} as its content. */
	static void attach(JComponent root) {
		install();
		ideRoot = root;
		apply(root);
	}

	/** The IDE is left: the editors and the classic window get their own sizes back. */
	static void detach() {
		if(ideRoot!=null) restore(ideRoot);
		ideRoot = null;
	}

	/** A component leaves the IDE (a hosted window's content given back): its own sizes again. */
	static void release(Component c) {
		if(c!=null) restore(c);
	}

	private static void install() {
		if(installed || java.awt.GraphicsEnvironment.isHeadless()) return;
		installed = true;
		Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
			if(e.getID()!=ContainerEvent.COMPONENT_ADDED || ideRoot==null) return;
			Component c = ((ContainerEvent)e).getChild();
			Container parent = ((ContainerEvent)e).getContainer();
			if(parent instanceof CellRendererPane) return;
			if(!SwingUtilities.isDescendingFrom(c, ideRoot) || insideKept(c)) return;
			apply(c);
		}, java.awt.AWTEvent.CONTAINER_EVENT_MASK);
	}

	private static final class Base {
		Font font;
		/** The font this class set last (to tell a font derived from it from a new one). */
		Font applied;
		int rowHeight = -1;
		boolean applying;
		PropertyChangeListener listener;
		int changes; long since;
	}

	/** The same size as {@code b} (Aqua's derived fonts round a size such as 19.5 to whole points). */
	private static boolean sameSize(Font a, Font b) {
		return Math.abs(a.getSize2D()-b.getSize2D())<0.01f || Math.round(a.getSize2D())==Math.round(b.getSize2D());
	}

	private static boolean kept(Component c) {
		if(c instanceof JMenuBar || c instanceof CellRendererPane) return true;
		if(c instanceof JComponent && ((JComponent)c).getClientProperty(KEEP)!=null) return true;
		String n = c.getClass().getSimpleName();
		if(n.equals("MyPanel") || n.equals("TBButton") || n.equals("CPButton") || n.equals("PatButton") || n.equals("GradButton")
			|| n.equals("TransButton") || n.equals("ScriptArea")) return true;
		return PCARD.pc!=null && c==PCARD.pc.mainPane;
	}

	private static boolean insideKept(Component c) {
		for(Component p = c.getParent(); p!=null && !(p instanceof java.awt.Window); p = p.getParent()) if(kept(p)) return true;
		return false;
	}

	/** {@code c} and what is in it at the IDE's size (it need not be in the IDE yet: the inspector's form before it is laid out). */
	static void apply(Component c) {
		if(kept(c)) return;
		if(c instanceof JComponent) applyOne((JComponent)c);
		if(c instanceof Container) for(Component k : ((Container)c).getComponents()) apply(k);
	}

	private static void restore(Component c) {
		if(c instanceof JComponent) restoreOne((JComponent)c);
		if(c instanceof Container) for(Component k : ((Container)c).getComponents()) restore(k);
	}

	private static void applyOne(JComponent c) {
		Base b = (Base)c.getClientProperty(BASE);
		if(b==null){
			b = new Base();
			b.font = c.isFontSet() ? c.getFont() : null;
			if(c instanceof JTree) b.rowHeight = ((JTree)c).getRowHeight();
			else if(c instanceof JTable) b.rowHeight = ((JTable)c).getRowHeight();
			else if(c instanceof JList) b.rowHeight = ((JList<?>)c).getFixedCellHeight();
			c.putClientProperty(BASE, b);
			Base own = b;
			b.listener = e -> {
				if(own.applying || c.getClientProperty(BASE)!=own) return;
				Font nf = (Font)e.getNewValue();
				long now = System.currentTimeMillis();
				if(now-own.since>1000){ own.since = now; own.changes = 0; }
				if(++own.changes>12) return; //a component that sets its font while it paints: left as its code sets it
				Container up = c.getParent();
				if(nf==null) own.font = null;
				else if(own.font==null && up!=null && up.getFont()!=null && sameSize(nf, up.getFont()))
					own.font = nf.deriveFont(nf.getSize2D()/factor()); //derived from the (scaled) font it inherited
				else if(own.applied!=null && own.font!=null && sameSize(nf, own.applied))
					own.font = nf.deriveFont(own.font.getSize2D()); //bold (or another family) of the scaled font: same base size
				else own.font = nf;
				SwingUtilities.invokeLater(() -> { if(c.getClientProperty(BASE)==own) set(c, own); });
			};
			c.addPropertyChangeListener("font", b.listener);
		}
		set(c, b);
	}

	private static void set(JComponent c, Base b) {
		float f = factor();
		b.applying = true;
		try{
			if(b.font!=null){
				Font scaled = f==1f ? b.font : b.font.deriveFont(b.font.getSize2D()*f);
				b.applied = scaled;
				if(!scaled.equals(c.getFont())) c.setFont(scaled);
			}
			if(b.rowHeight>0){
				int h = Math.round(b.rowHeight*f);
				if(c instanceof JTree) ((JTree)c).setRowHeight(h);
				else if(c instanceof JTable) ((JTable)c).setRowHeight(h);
				else if(c instanceof JList) ((JList<?>)c).setFixedCellHeight(h);
			}
		}finally{ b.applying = false; }
	}

	private static void restoreOne(JComponent c) {
		Object v = c.getClientProperty(BASE);
		if(!(v instanceof Base)) return;
		Base b = (Base)v;
		c.putClientProperty(BASE, null);
		c.removePropertyChangeListener("font", b.listener);
		if(b.font!=null && !b.font.equals(c.getFont())) c.setFont(b.font);
		if(b.rowHeight>0){
			if(c instanceof JTree) ((JTree)c).setRowHeight(b.rowHeight);
			else if(c instanceof JTable) ((JTable)c).setRowHeight(b.rowHeight);
			else if(c instanceof JList) ((JList<?>)c).setFixedCellHeight(b.rowHeight);
		}
	}

	private static boolean building;

	/**
	 * Runs {@code build} with the look and feel's fonts at the IDE's size: a form that measures its text while it is built
	 * (the inspector: which rows go one below the other, the labels' widths) is laid out for the size it is shown at. What it
	 * builds is taken as scaled already ({@link #adopt}) when it is put in the IDE.
	 */
	static void building(Runnable build) {
		float f = factor();
		if(f==1f || building){ build.run(); return; }
		javax.swing.UIDefaults laf = javax.swing.UIManager.getLookAndFeelDefaults();
		java.util.HashMap<Object, Object> old = new java.util.HashMap<>();
		for(Object key : new java.util.ArrayList<>(laf.keySet())){
			if(!(key instanceof String) || !((String)key).endsWith(".font")) continue;
			Object v = laf.get(key);
			if(!(v instanceof Font)) continue;
			old.put(key, v);
			Font font = (Font)v;
			laf.put(key, new javax.swing.plaf.FontUIResource(font.deriveFont(font.getSize2D()*f)));
		}
		building = true;
		try{ build.run(); }
		finally{
			building = false;
			for(java.util.Map.Entry<Object, Object> e : old.entrySet()) laf.put(e.getKey(), e.getValue());
		}
	}

	/** Whether a {@link #building} is running (what it builds has the IDE's size already). */
	static boolean isBuilding() { return building; }

	/** {@code c} was built at the IDE's size ({@link #building}): its fonts are kept as they are, their base is the 100% size. */
	static void adopt(Component c) {
		if(kept(c)) return;
		if(c instanceof JComponent && ((JComponent)c).getClientProperty(BASE)==null){
			JComponent j = (JComponent)c;
			Font now = j.isFontSet() ? j.getFont() : null;
			applyOne(j);
			Base b = (Base)j.getClientProperty(BASE);
			if(now!=null){
				Font base = now.deriveFont(now.getSize2D()/factor());
				b.font = now instanceof javax.swing.plaf.UIResource ? new javax.swing.plaf.FontUIResource(base) : base;
				b.applied = now;
				b.applying = true;
				try{ j.setFont(now); }finally{ b.applying = false; }
			}
		}
		if(c instanceof Container) for(Component k : ((Container)c).getComponents()) adopt(k);
	}
}
