import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;

import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * The IDE paint pane's palettes, one at a time under a row of tabs: foreground colour, background colour,
 * pattern, fill (gradient / texture) and transparency. Each tab shows what is chosen now (the tool palette's
 * five buttons), and the chosen tab's palette stays open below it. Cells grow with the pane's width.
 *
 * Colours: a click picks (the tool palette's buttons, the pattern pictures and live Type text follow).
 * Patterns: click chooses, double-click or right-click opens the pattern editor.
 * Fill and transparency are the tool palette's own pop-up contents (GToolOptions), kept open here.
 *
 * The colour and pattern grids are marked {@link #NO_THEME}: IdeTheme leaves them as they are.
 */
class IdePaintSwatches extends JPanel {
	private static final long serialVersionUID = 1L;
	static final String NO_THEME = "hz.theme.skip";
	static final int FORE = 0, BACK = 1, PATTERN = 2, FILL = 3, TRANSPARENCY = 4;
	static final int COLOR_COLUMNS = 16, PATTERN_COLUMNS = 10, PATTERN_ROWS = 4, GAP = 1;
	private static final int TAB_COUNT = 5;
	private static final String[] TAB_TIPS = {"Foreground Color", "Background Color", "Pattern", "Gradient", "Transparency"};

	/** The tab shown (kept while the program runs). */
	static int tab = FORE;

	private final int[] colors;
	private final Tabs tabs = new Tabs();
	private final JPanel content = new JPanel(new BorderLayout());
	//what was drawn last: refreshIfChanged() repaints only when something moved on elsewhere
	private String shown = "";
	private String shownOptions = "";

	IdePaintSwatches(){
		super(new BorderLayout(0, 6));
		setOpaque(false);
		setBorder(javax.swing.BorderFactory.createEmptyBorder(6, 6, 6, 6));
		int[] mac = MacSystemPalette.colors256();
		colors = new int[mac.length];
		for(int i=0; i<mac.length; i++) colors[i] = mac[mac.length-1-i]; //white to black, as GColorDialog shows them
		content.setOpaque(false);
		add(tabs, BorderLayout.NORTH);
		add(content, BorderLayout.CENTER);
	}

	/** Shows {@code which} tab (the Shift key's pattern palette, a click on a tab). */
	void showTab(int which){
		tab = which;
		build();
	}

	/** Builds the chosen tab's palette (when the pane is shown: the fill and transparency choices are read then). */
	void build(){
		content.removeAll();
		chooser = null;
		PCARD pc = PCARD.pc;
		Component c = null;
		switch(tab){
		case FORE: case BACK: c = colorPage(tab==BACK); break;
		case PATTERN: c = skip(new PatternGrid()); break;
		case FILL: if(pc.grad!=null) c = popupBody(GToolOptions.buildGradientOptions(pc.grad)); break;
		case TRANSPARENCY: c = popupBody(GToolOptions.build("Transparency")); break;
		}
		if(c!=null) content.add(c, BorderLayout.NORTH);
		shownOptions = optionsKey();
		tabs.repaint();
		revalidate();
		repaint();
	}

	/** Repaints (or rebuilds the fill and transparency pages) when the choices changed elsewhere: the tool palette, a script, the eyedropper. */
	void refreshIfChanged(){
		PCARD pc = PCARD.pc;
		String now = (pc.fore==null ? "" : pc.fore.color.getRGB()) + "/" + (pc.back==null ? "" : pc.back.color.getRGB()) + "/"
			+ (pc.pat==null ? -1 : pc.pat.pattern) + "/" + CPButton.recentColors.hashCode() + "/" + optionsKey()
			+ "/" + (pc.grad==null ? "" : pc.grad.angle) + "/" + PaintTool.alpha;
		syncChooser(); //(always: the colour may have come back to what the key last saw while the chooser showed another)
		if(now.equals(shown)) return;
		shown = now;
		//the fill page shows its choice as it was built (its cells are picked with a press, the angle dial is not in the key)
		if(tab==FILL && !optionsKey().equals(shownOptions)) build();
		else{ tabs.repaint(); content.repaint(); }
		if(tab==BACK || tab==TRANSPARENCY) for(Component k : content.getComponents()) sync(k);
	}

	/** The wheel or the sliders show a colour picked elsewhere (the eyedropper, a script, the tool palette). */
	private Color chooserShows;
	private void syncChooser(){
		if(chooser==null || (tab!=FORE && tab!=BACK)) return;
		CPButton b = chooserBack ? PCARD.pc.back : PCARD.pc.fore;
		if(b==null || b.color.equals(chooserShows)) return;
		chooserShows = b.color;
		if(b.color.equals(chooser.getColor())) return;
		settingChooser = true;
		try{ chooser.setColor(b.color); } finally { settingChooser = false; }
	}

	private static String optionsKey(){
		PCARD pc = PCARD.pc;
		return pc.grad==null ? "" : pc.grad.kind() + ":" + PaintTexture.currentName;
	}

	private int laidOutWidth = -1;
	/** The cells follow the width: when it changed, every panel inside forgets its size and the pane is laid out again. */
	@Override public void doLayout(){
		super.doLayout();
		if(getWidth()==laidOutWidth) return;
		laidOutWidth = getWidth();
		invalidateTree(this);
		SwingUtilities.invokeLater(() -> { revalidate(); repaint(); });
	}
	private static void invalidateTree(Component c){
		c.invalidate();
		if(c instanceof java.awt.Container) for(Component k : ((java.awt.Container)c).getComponents()) invalidateTree(k);
	}

	private int inner(){ return Math.max(0, getWidth()-getInsets().left-getInsets().right); }

	private static <T extends JComponent> T skip(T c){ c.putClientProperty(NO_THEME, Boolean.TRUE); return c; }

	/** The settings panel of one of the tool palette's pop-ups, taken out of it (its cells hide the pop-up, which is never shown). */
	private static Component popupBody(JPopupMenu popup){
		if(popup==null || popup.getComponentCount()==0) return null;
		Component body = popup.getComponent(0);
		popup.remove(body);
		return body;
	}

	// ------------------------------------------------------------------ the tabs

	/** The tab's short name (written out for the catalogs). */
	private static String label(int i){
		switch(i){
		case FORE: return International.tc("paint tab", "Foreground");
		case BACK: return International.tc("paint tab", "Background");
		case PATTERN: return International.tc("paint tab", "Pattern");
		case FILL: return International.tc("paint tab", "Fill");
		default: return International.tc("paint tab", "Transparency");
		}
	}

	private final class Tabs extends JComponent {
		private static final long serialVersionUID = 1L;
		static final int HEIGHT = 42;
		Tabs(){
			setToolTipText("");
			addMouseListener(new MouseAdapter(){
				@Override public void mousePressed(MouseEvent e){
					int i = at(e.getX());
					if(i>=0 && i!=tab) showTab(i);
				}
			});
		}
		int at(int x){
			if(getWidth()<=0) return -1;
			int i = x*TAB_COUNT/getWidth();
			return i<0 || i>=TAB_COUNT ? -1 : i;
		}
		@Override public Dimension getPreferredSize(){ return new Dimension(TAB_COUNT*40, HEIGHT); }
		@Override public String getToolTipText(MouseEvent e){
			int i = at(e.getX());
			return i<0 ? null : PCARD.pc.intl.getToolText(TAB_TIPS[i]);
		}
		@Override protected void paintComponent(Graphics g0){
			Graphics2D g = (Graphics2D)g0.create();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			Color text = IdeTheme.adapt(this, new Color(0x202020)), dim = IdeTheme.adapt(this, new Color(0x707070));
			Color selectedFill = IdeTheme.adapt(this, new Color(0xD6E2F5)), line = IdeTheme.adapt(this, new Color(0xB8B8B8));
			int n = TAB_COUNT;
			g.setColor(line);
			g.fillRect(0, getHeight()-1, getWidth(), 1);
			for(int i=0; i<n; i++){
				int x0 = i*getWidth()/n, x1 = (i+1)*getWidth()/n, w = x1-x0;
				if(i==tab){
					g.setColor(selectedFill);
					g.fillRoundRect(x0+1, 0, w-2, getHeight()+6, 8, 8);
					g.setColor(new Color(0x3478F6));
					g.fillRect(x0+1, getHeight()-3, w-2, 3);
				}
				drawIcon(g, i, x0+(w-22)/2, 4, 22, 16);
				String label = label(i);
				Font f = getFont().deriveFont(Font.PLAIN, 10.5f); //(not bold when chosen: the colour and the line show it, and the label keeps its room)
				FontMetrics fm = g.getFontMetrics(f);
				while(fm.stringWidth(label)>w-4 && f.getSize2D()>7f){ f = f.deriveFont(f.getSize2D()-0.5f); fm = g.getFontMetrics(f); }
				g.setFont(f);
				g.setColor(i==tab ? text : dim);
				java.awt.Shape clip = g.getClip();
				g.clipRect(x0+1, 0, w-2, getHeight()); //(a narrow pane: a label too long stays in its own tab)
				g.drawString(label, x0+Math.max(1, (w-fm.stringWidth(label))/2), getHeight()-7);
				g.setClip(clip);
			}
			g.dispose();
		}
		/** What each tab has chosen now, as the tool palette's buttons show it. */
		private void drawIcon(Graphics2D g, int i, int x, int y, int w, int h){
			PCARD pc = PCARD.pc;
			switch(i){
			case FORE: case BACK: {
				CPButton b = i==FORE ? pc.fore : pc.back;
				PatButton.paintTiled(g, null, x, y, w, h);
				if(b!=null){ g.setColor(b.color); g.fillRect(x, y, w, h); }
				break;
			}
			case PATTERN:
				if(pc.pat!=null) PatButton.paintTiled(g, pc.pat.colorized(pc.pat.pattern), x, y, w, h);
				break;
			case FILL: {
				Icon icon = pc.grad==null ? null : pc.grad.getIcon();
				if(icon!=null && pc.grad.use){
					BufferedImage bi = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
					Graphics bg = bi.getGraphics(); icon.paintIcon(null, bg, 0, 0); bg.dispose();
					g.drawImage(bi, x, y, w, h, null);
				}
				else if(pc.pat!=null) PatButton.paintTiled(g, pc.pat.colorized(pc.pat.pattern), x, y, w, h); //off: colour / pattern
				break;
			}
			case TRANSPARENCY: {
				String v = (100-PaintTool.alpha)+"%";
				g.setColor(IdeTheme.adapt(this, Color.WHITE));
				g.fillRect(x, y, w, h);
				g.setFont(getFont().deriveFont(Font.PLAIN, 10f));
				FontMetrics fm = g.getFontMetrics();
				g.setColor(IdeTheme.adapt(this, Color.BLACK));
				g.drawString(v, x+(w-fm.stringWidth(v))/2, y+(h+fm.getAscent()-fm.getDescent())/2);
				break;
			}
			}
			g.setColor(new Color(0x808080));
			g.drawRect(x, y, w-1, h-1);
		}
	}

	// ------------------------------------------------------------------ colours

	/** The Oklab or RGB page's chooser (null on the Mac colours page or another tab), and which colour it sets. */
	private javax.swing.JColorChooser chooser;
	private boolean chooserBack, settingChooser;
	/** A colour dragged in the wheel or the sliders becomes a recent colour once it rests a moment. */
	private javax.swing.Timer recentTimer;

	private JPanel colorPage(boolean back){
		JPanel page = new JPanel(new BorderLayout(0, 4));
		page.setOpaque(false);
		//the kind of palette, as the colour dialog's switch: the one chosen stays (here, in the dialog, next time)
		int kind = CompactColorChooserPanel.page();
		SegmentedSwitch kinds = new SegmentedSwitch(new String[]{"Oklab", "RGB", International.t("Mac System Colors")}, i -> {
			CompactColorChooserPanel.setPage(i);
			build();
		});
		kinds.setName("colorKind");
		kinds.setSelected(kind);
		JPanel top = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
		top.setOpaque(false);
		top.add(kinds);
		page.add(top, BorderLayout.NORTH);
		JPanel grids = new JPanel(new BorderLayout(0, 3));
		grids.setOpaque(false);
		chooser = null;
		if(kind==2) grids.add(skip(new ColorGrid(back)), BorderLayout.CENTER);
		else grids.add(chooserFor(back, kind==0 ? new OklabColorChooserPanel(true) : new RgbColorChooserPanel(true)), BorderLayout.CENTER);
		grids.add(skip(new RecentRow(back)), BorderLayout.SOUTH);
		page.add(grids, BorderLayout.CENTER);
		//one line (a FlowLayout wrapped the button under the box in a narrow pane, under the layers)
		JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setOpaque(false);
		if(back){
			JCheckBox clear = new JCheckBox(PCARD.pc.intl.getToolText("Transparent"));
			clear.setName("transparent");
			clear.setFocusable(false);
			clear.setSelected(PCARD.pc.back!=null && PCARD.pc.back.color.getAlpha()==0);
			clear.addActionListener(e -> {
				CPButton b = PCARD.pc.back;
				if(b==null) return;
				Color c = b.color;
				b.makeIcon(new Color(c.getRed(), c.getGreen(), c.getBlue(), clear.isSelected() ? 0 : 0xFF));
				tabs.repaint();
			});
			row.add(clear, BorderLayout.WEST);
		}
		JButton more = new JButton(PCARD.pc.intl.getToolText("Other Colors…"));
		more.setFocusable(false);
		more.addActionListener(e -> { CPButton b = back ? PCARD.pc.back : PCARD.pc.fore; if(b!=null) b.openColorDialog(); });
		row.add(more, back ? BorderLayout.EAST : BorderLayout.WEST);
		page.add(row, BorderLayout.SOUTH);
		return page;
	}

	/** A chooser with only {@code panel} (no tabs, no preview): what it is set to is the colour, as it moves. */
	private Component chooserFor(boolean back, javax.swing.colorchooser.AbstractColorChooserPanel panel){
		CPButton target = back ? PCARD.pc.back : PCARD.pc.fore;
		javax.swing.JColorChooser c = new javax.swing.JColorChooser(target!=null ? target.color : Color.BLACK);
		c.setChooserPanels(new javax.swing.colorchooser.AbstractColorChooserPanel[]{panel});
		c.setPreviewPanel(new JPanel());
		c.setName("colorChooser");
		c.getSelectionModel().addChangeListener(e -> {
			if(settingChooser) return;
			CPButton b = back ? PCARD.pc.back : PCARD.pc.fore;
			if(b==null) return;
			Color col = c.getColor();
			if(col.equals(b.color)) return;
			b.makeIcon(col);
			chooserShows = col;
			tabs.repaint();
			if(recentTimer==null){ recentTimer = new javax.swing.Timer(900, ev -> { CPButton t = chooserBack ? PCARD.pc.back : PCARD.pc.fore; if(t!=null) CPButton.rememberRecent(t.color); content.repaint(); }); recentTimer.setRepeats(false); }
			recentTimer.restart();
		});
		chooser = c;
		chooserBack = back;
		return c;
	}

	/** The background's Transparent box and the transparency slider follow a change made elsewhere. */
	private static void sync(Component c){
		if(c instanceof JCheckBox && "transparent".equals(c.getName())){
			boolean clear = PCARD.pc.back!=null && PCARD.pc.back.color.getAlpha()==0;
			if(((JCheckBox)c).isSelected()!=clear) ((JCheckBox)c).setSelected(clear);
		}
		if(c instanceof javax.swing.JSlider && "slider".equals(c.getName())){
			javax.swing.JSlider s = (javax.swing.JSlider)c;
			int v = Math.min(s.getMaximum(), 100-PaintTool.alpha);
			if(!s.getValueIsAdjusting() && s.getValue()!=v) s.setValue(v);
		}
		if(c instanceof java.awt.Container) for(Component k : ((java.awt.Container)c).getComponents()) sync(k);
	}

	private void pick(Color col, boolean back){
		PCARD pc = PCARD.pc;
		CPButton target = back ? pc.back : pc.fore;
		if(target==null) return;
		if(back && target.color!=null && target.color.getAlpha()==0) col = new Color(col.getRed(), col.getGreen(), col.getBlue(), 0); //a see-through background stays see-through
		CPButton.rememberRecent(col);
		target.makeIcon(col);
		tabs.repaint();
		content.repaint();
	}

	private static boolean same(Color a, int rgb){ return a!=null && (a.getRGB()&0xFFFFFF)==(rgb&0xFFFFFF); }

	/** The chosen cell: a thick black frame with a white inner line. */
	private static void mark(Graphics2D g, int x, int y, int w, int h){
		g.setColor(Color.WHITE);
		g.drawRect(x+1, y+1, w-3, h-3);
		g.setColor(Color.BLACK);
		g.setStroke(new BasicStroke(2));
		g.drawRect(x, y, w-1, h-1);
		g.setStroke(new BasicStroke(1));
	}

	/** Cell size for {@code columns} across the pane's inside width. */
	private int cell(int columns, int min){ return Math.max(min, (inner()-GAP)/columns - GAP); }

	private final class ColorGrid extends JComponent {
		private static final long serialVersionUID = 1L;
		final boolean back;
		private int rows(){ return colors.length/COLOR_COLUMNS; }
		ColorGrid(boolean back){
			this.back = back;
			setToolTipText("");
			addMouseListener(new MouseAdapter(){
				@Override public void mousePressed(MouseEvent e){
					int i = at(e.getX(), e.getY());
					if(i>=0) pick(new Color(colors[i]), back);
				}
			});
		}
		int at(int x, int y){
			int s = cell(COLOR_COLUMNS, 6)+GAP;
			int col = (x-GAP)/s, row = (y-GAP)/s;
			if(x<GAP || y<GAP || col>=COLOR_COLUMNS || row>=rows()) return -1;
			return row*COLOR_COLUMNS+col;
		}
		@Override public Dimension getPreferredSize(){
			int s = cell(COLOR_COLUMNS, 6)+GAP;
			return new Dimension(COLOR_COLUMNS*s+GAP, rows()*s+GAP);
		}
		@Override public String getToolTipText(MouseEvent e){
			int i = at(e.getX(), e.getY());
			return i<0 ? null : String.format("#%06X", colors[i]&0xFFFFFF);
		}
		@Override protected void paintComponent(Graphics g0){
			Graphics2D g = (Graphics2D)g0;
			CPButton b = back ? PCARD.pc.back : PCARD.pc.fore;
			int c = cell(COLOR_COLUMNS, 6), s = c+GAP;
			int chosen = -1;
			for(int i=0; i<colors.length; i++){
				g.setColor(new Color(colors[i]));
				g.fillRect(GAP+(i%COLOR_COLUMNS)*s, GAP+(i/COLOR_COLUMNS)*s, c, c);
				if(chosen<0 && b!=null && same(b.color, colors[i])) chosen = i;
			}
			if(chosen>=0) mark(g, GAP+(chosen%COLOR_COLUMNS)*s-1, GAP+(chosen/COLOR_COLUMNS)*s-1, c+2, c+2);
		}
	}

	private final class RecentRow extends JComponent {
		private static final long serialVersionUID = 1L;
		RecentRow(boolean back){
			addMouseListener(new MouseAdapter(){
				@Override public void mousePressed(MouseEvent e){
					int s = cell(CPButton.RECENT_MAX, 6)+GAP;
					int i = (e.getX()-GAP)/s;
					if(e.getX()>=GAP && i<CPButton.recentColors.size()) pick(CPButton.recentColors.get(i), back);
				}
			});
		}
		@Override public Dimension getPreferredSize(){ return new Dimension(inner(), cell(CPButton.RECENT_MAX, 6)+2*GAP); }
		@Override protected void paintComponent(Graphics g){
			int c = cell(CPButton.RECENT_MAX, 6), s = c+GAP;
			for(int i=0; i<CPButton.RECENT_MAX; i++){
				int x = GAP+i*s;
				if(i<CPButton.recentColors.size()){ g.setColor(CPButton.recentColors.get(i)); g.fillRect(x, GAP, c, c); }
				else{ g.setColor(new Color(0x80808080, true)); g.drawRect(x, GAP, c-1, c-1); }
			}
		}
	}

	// ------------------------------------------------------------------ patterns

	private final class PatternGrid extends JComponent {
		private static final long serialVersionUID = 1L;
		PatternGrid(){
			setToolTipText(International.t("Double-click or right-click to edit the pattern"));
			addMouseListener(new MouseAdapter(){
				@Override public void mousePressed(MouseEvent e){
					PatButton pat = PCARD.pc.pat;
					if(pat==null) return;
					int s = cell(PATTERN_COLUMNS, 8)+GAP;
					int col = (e.getX()-GAP)/s, row = (e.getY()-GAP)/s;
					if(e.getX()<GAP || e.getY()<GAP || col>=PATTERN_COLUMNS || row>=PATTERN_ROWS) return;
					int index = indexAt(col, row);
					pat.select(index);
					repaint();
					tabs.repaint();
					if(e.getClickCount()>=2 || SwingUtilities.isRightMouseButton(e)) new PatternEditor(pat, index).showEditor();
				}
			});
		}
		/** HyperCard's palette is 4 across and 10 down (pattern 1 top left, 11 at the top of the 2nd column); here it lies on its side. */
		private int indexAt(int col, int row){ return row*PatButton.ROWS+col; }
		@Override public Dimension getPreferredSize(){
			int s = cell(PATTERN_COLUMNS, 8)+GAP;
			return new Dimension(PATTERN_COLUMNS*s+GAP, PATTERN_ROWS*s+GAP);
		}
		@Override protected void paintComponent(Graphics g0){
			Graphics2D g = (Graphics2D)g0;
			PatButton pat = PCARD.pc.pat;
			if(pat==null) return;
			int c = cell(PATTERN_COLUMNS, 8), s = c+GAP;
			g.setColor(Color.BLACK);
			g.fillRect(0, 0, PATTERN_COLUMNS*s+GAP, PATTERN_ROWS*s+GAP);
			for(int row=0; row<PATTERN_ROWS; row++)
				for(int col=0; col<PATTERN_COLUMNS; col++)
					PatButton.paintTiled(g, pat.colorized(indexAt(col, row)), GAP+col*s, GAP+row*s, c, c);
			int sel = pat.pattern, col = sel%PatButton.ROWS, row = sel/PatButton.ROWS;
			if(row<PATTERN_ROWS) mark(g, col*s-1, row*s-1, c+4, c+4);
		}
	}
}
