import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsConfiguration;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.text.AttributedCharacterIterator;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JWindow;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * The completion list and the argument hint of a ScriptArea (ScriptCompletion decides what is in them). Called when
 * wanted (Edit ▸ Complete, ⌥Esc or Ctrl-Space; Show Parameters), never while typing on its own. The list follows the
 * typing until the caret leaves the word; the hint follows the statement until the line changes or Esc. Neither window
 * takes the focus, so an input method keeps working in the script: while text is being composed (Japanese input), Return,
 * Tab and the arrow keys are the input method's and never choose a candidate.
 */
final class ScriptCompletionPopup {
	private static final String KEY = "hz.completion";

	private final ScriptArea area;
	private JWindow listWindow, hintWindow;
	private JList<ScriptCompletion.Item> list;
	private DefaultListModel<ScriptCompletion.Item> model;
	private JLabel footer, hintLabel;
	private ScriptCompletion.Result result;
	private ScriptCompletion.Scope scope;
	/** the line and the start of the word the list was called for: moving off them closes it */
	private int sessionLine = -1, sessionStart = -1;
	private boolean listOn, hintOn;
	/** text being composed by an input method; set from its events */
	private boolean composing;
	/** an input method just committed text: the Return that did it is not a choice */
	private boolean justCommitted;
	private final Timer refreshTimer;

	private ScriptCompletionPopup(ScriptArea area){
		this.area = area;
		refreshTimer = new Timer(40, e -> refresh());
		refreshTimer.setRepeats(false);
	}

	/** Puts the completion on a script area (its keys, the input method's state, losing the focus) */
	static void install(ScriptArea area){
		ScriptCompletionPopup p = new ScriptCompletionPopup(area);
		area.putClientProperty(KEY, p);
		area.addKeyListener(new KeyAdapter(){
			@Override public void keyPressed(KeyEvent e){ p.keyPressed(e); }
		});
		area.addInputMethodListener(new InputMethodListener(){
			public void inputMethodTextChanged(InputMethodEvent e){
				AttributedCharacterIterator t = e.getText();
				int length = t==null ? 0 : t.getEndIndex()-t.getBeginIndex();
				boolean was = p.composing;
				p.composing = length>e.getCommittedCharacterCount();
				if(was && !p.composing){
					p.justCommitted = true;
					SwingUtilities.invokeLater(() -> p.justCommitted = false);
				}
			}
			public void caretPositionChanged(InputMethodEvent e){}
		});
		area.addFocusListener(new FocusAdapter(){
			@Override public void focusLost(FocusEvent e){
				//a menu or a click in the list keeps it (temporary); another window or field closes it
				if(!e.isTemporary()) p.close();
			}
		});
		area.addCaretListener(e -> p.schedule());
		area.getDocument().addDocumentListener(new DocumentListener(){
			public void insertUpdate(DocumentEvent e){ p.schedule(); }
			public void removeUpdate(DocumentEvent e){ p.schedule(); }
			public void changedUpdate(DocumentEvent e){}
		});
	}

	/** The input method is composing text, or its Return just committed some (the key is the input method's) */
	boolean inputMethodBusy(){ return composing || justCommitted; }

	static ScriptCompletionPopup of(ScriptArea area){
		if(area==null) return null;
		Object p = area.getClientProperty(KEY);
		return p instanceof ScriptCompletionPopup ? (ScriptCompletionPopup)p : null;
	}

	//---------------------------------------------------------------- calls

	/** Edit ▸ Complete: the list (and the hint) for the caret */
	void complete(){
		if(!area.isEditable()){ java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		scope = new CachedScope(area.object==null ? ScriptCompletion.NO_SCOPE : new ScriptCompletionScope(area.object));
		ScriptCompletion.Result r = compute();
		if(r.items.isEmpty()){
			listOn = false;
			hideList();
			if(r.hint!=null){ hintOn = true; result = r; startSession(r); showHint(r.hint); }
			else flashMessage(International.t("No completions"));
			return;
		}
		listOn = true;
		hintOn = r.hint!=null;
		startSession(r);
		show(r);
	}

	/** Edit ▸ Show Parameters: only the hint */
	void showParameters(){
		scope = new CachedScope(area.object==null ? ScriptCompletion.NO_SCOPE : new ScriptCompletionScope(area.object));
		ScriptCompletion.Result r = compute();
		if(r.hint==null){ flashMessage(International.t("No parameters here")); return; }
		hintOn = true;
		startSession(r);
		result = r;
		showHint(r.hint);
	}

	boolean isShowing(){ return listOn || hintOn; }

	void close(){
		listOn = false;
		hintOn = false;
		refreshTimer.stop();
		hideList();
		if(hintWindow!=null) hintWindow.setVisible(false);
	}

	private void startSession(ScriptCompletion.Result r){
		sessionLine = area.caretLine();
		sessionStart = r.replaceStart;
	}

	private ScriptCompletion.Result compute(){
		int caret = area.getSelectionStart();
		return ScriptCompletion.complete(area.getText(), caret, scope);
	}

	private void schedule(){
		if(isShowing()) refreshTimer.restart();
	}

	/** After typing or moving: follow, or close when the caret left the line (the list: left the word) */
	private void refresh(){
		if(!isShowing()) return;
		if(!area.isShowing() || area.caretLine()!=sessionLine){ close(); return; }
		ScriptCompletion.Result r = compute();
		if(listOn){
			if(area.getSelectionStart()<sessionStart || r.items.isEmpty() || r.replaceStart!=sessionStart){
				listOn = false;
				hideList();
			}
		}
		if(hintOn && r.hint==null){
			hintOn = false;
			if(hintWindow!=null) hintWindow.setVisible(false);
		}
		if(!isShowing()) return;
		result = r;
		if(listOn) show(r);
		else if(hintOn) showHint(r.hint);
	}

	//---------------------------------------------------------------- keys

	private void keyPressed(KeyEvent e){
		if(!isShowing() || e.isConsumed()) return;
		//the input method's keys while it composes, and the Return that commits its text
		if(composing || justCommitted) return;
		int code = e.getKeyCode();
		if(code==KeyEvent.VK_ESCAPE && !e.isAltDown()){
			close();
			e.consume();
			return;
		}
		if(!listOn) return;
		if(e.isMetaDown() || e.isControlDown() || e.isAltDown()) return;
		int n = model.getSize();
		int i = list.getSelectedIndex();
		int page = Math.max(1, list.getVisibleRowCount()-1);
		switch(code){
		case KeyEvent.VK_DOWN: select(i+1<n ? i+1 : 0); e.consume(); break;
		case KeyEvent.VK_UP: select(i>0 ? i-1 : n-1); e.consume(); break;
		case KeyEvent.VK_PAGE_DOWN: select(Math.min(n-1, i+page)); e.consume(); break;
		case KeyEvent.VK_PAGE_UP: select(Math.max(0, i-page)); e.consume(); break;
		case KeyEvent.VK_ENTER:
		case KeyEvent.VK_TAB:
			if(e.isShiftDown()) return;
			accept(list.getSelectedValue());
			e.consume();
			break;
		default: break;
		}
	}

	private void select(int i){
		if(i<0 || i>=model.getSize()) return;
		list.setSelectedIndex(i);
		list.ensureIndexIsVisible(i);
	}

	/** Puts the item in place of the typed part; a template's first placeholder is selected for typing over */
	void accept(ScriptCompletion.Item item){
		if(item==null || result==null) return;
		int start = result.replaceStart;
		int end = Math.max(area.getSelectionEnd(), Math.min(result.replaceEnd, area.getText().length()));
		String text = item.insert;
		listOn = false;
		hideList();
		area.select(start, end);
		area.replaceSelection(text);
		int[] ph = item.template ? HyperTalkReference.firstPlaceholder(text) : null;
		if(ph!=null) area.select(start+ph[0], start+ph[1]);
		else if(text.contains("\n\n")) area.setCaretPosition(start+text.indexOf('\n')+1);
		else area.setCaretPosition(start+text.length());
		if(text.indexOf('\n')>=0) area.checkIndentCall();
		//a syntax with arguments: its hint goes on showing
		SwingUtilities.invokeLater(() -> {
			ScriptCompletion.Result r = compute();
			if(r.hint!=null && area.caretLine()==sessionLine){ hintOn = true; result = r; showHint(r.hint); }
			else{ hintOn = false; if(hintWindow!=null) hintWindow.setVisible(false); }
		});
	}

	/** For tests: the items shown, and choosing one */
	ScriptCompletion.Result result(){ return result; }
	boolean listShowing(){ return listOn && listWindow!=null && listWindow.isVisible(); }
	boolean hintShowing(){ return hintOn && hintWindow!=null && hintWindow.isVisible(); }
	String hintText(){ return hintLabel==null ? "" : hintLabel.getText(); }
	ScriptCompletion.Item selectedItem(){ return list==null ? null : list.getSelectedValue(); }
	JWindow listWindow(){ return listWindow; }

	//---------------------------------------------------------------- windows

	private void build(){
		Window owner = SwingUtilities.getWindowAncestor(area);
		listWindow = new JWindow(owner);
		listWindow.setFocusableWindowState(false);
		model = new DefaultListModel<ScriptCompletion.Item>();
		list = new JList<ScriptCompletion.Item>(model);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setFocusable(false);
		list.setCellRenderer(new ItemRenderer());
		list.setVisibleRowCount(10);
		list.addMouseListener(new MouseAdapter(){
			@Override public void mouseClicked(MouseEvent e){
				int i = list.locationToIndex(e.getPoint());
				if(i<0) return;
				list.setSelectedIndex(i);
				if(e.getClickCount()==2) accept(model.get(i));
			}
		});
		list.addListSelectionListener(e -> updateFooter());
		JScrollPane scroll = new JScrollPane(list, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createEmptyBorder());
		footer = new JLabel(" ");
		footer.setFont(area.getFont().deriveFont(Font.PLAIN, Math.max(10f, area.getFont().getSize2D()-2f)));
		footer.setForeground(new Color(95, 95, 95));
		footer.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(215, 215, 215)),
				BorderFactory.createEmptyBorder(3, 6, 3, 6)));
		JPanel panel = new JPanel(new BorderLayout());
		panel.setBorder(BorderFactory.createLineBorder(new Color(165, 165, 165)));
		panel.add(scroll, BorderLayout.CENTER);
		panel.add(footer, BorderLayout.SOUTH);
		listWindow.setContentPane(panel);

		hintWindow = new JWindow(owner);
		hintWindow.setFocusableWindowState(false);
		hintLabel = new JLabel();
		hintLabel.setOpaque(true);
		hintLabel.setBackground(new Color(255, 253, 232));
		hintLabel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(200, 190, 140)),
				BorderFactory.createEmptyBorder(3, 7, 3, 7)));
		hintWindow.setContentPane(hintLabel);
		hintLabel.addMouseListener(new MouseAdapter(){
			@Override public void mouseClicked(MouseEvent e){ hintOn = false; hintWindow.setVisible(false); }
		});
		if(owner!=null) owner.addComponentListener(new ComponentAdapter(){
			@Override public void componentMoved(ComponentEvent e){ close(); }
			@Override public void componentResized(ComponentEvent e){ close(); }
		});
	}

	private void show(ScriptCompletion.Result r){
		if(listWindow==null) build();
		ScriptCompletion.Item was = list.getSelectedValue();
		result = r;
		model.clear();
		for(ScriptCompletion.Item i : r.items) model.addElement(i);
		int sel = 0;
		if(was!=null) for(int k=0; k<model.getSize(); k++) if(model.get(k).insert.equals(was.insert)){ sel = k; break; }
		list.setSelectedIndex(sel);
		list.ensureIndexIsVisible(sel);
		updateFooter();
		Rectangle line = caretRect(r.replaceStart);
		if(line==null){ close(); return; }
		int rowH = Math.max(16, area.getFontMetrics(area.getFont()).getHeight()+4);
		list.setFixedCellHeight(rowH);
		int rows = Math.min(10, model.getSize());
		int width = Math.max(380, Math.min(620, preferredWidth()+40));
		int height = rows*rowH+footer.getPreferredSize().height+4;
		Rectangle screen = screenBounds();
		int x = Math.min(line.x-4, screen.x+screen.width-width);
		int y = line.y+line.height+2;
		if(y+height>screen.y+screen.height) y = line.y-height-2-(hintOn ? hintHeight() : 0);
		listWindow.setBounds(Math.max(screen.x, x), y, width, height);
		listWindow.validate();
		if(!listWindow.isVisible()) listWindow.setVisible(true);
		if(hintOn && r.hint!=null) showHint(r.hint);
		else if(hintWindow!=null) hintWindow.setVisible(false);
	}

	private int preferredWidth(){
		int w = 0;
		java.awt.FontMetrics fm = area.getFontMetrics(area.getFont());
		for(int k=0; k<Math.min(model.getSize(), 200); k++){
			ScriptCompletion.Item i = model.get(k);
			w = Math.max(w, fm.stringWidth(firstLine(i.label))+Math.min(220, fm.stringWidth(i.detail)*85/100));
		}
		return w;
	}

	private void hideList(){
		if(listWindow!=null) listWindow.setVisible(false);
	}

	private void updateFooter(){
		if(footer==null) return;
		ScriptCompletion.Item i = list.getSelectedValue();
		String detail = i==null ? "" : i.detail;
		footer.setText(detail.isEmpty() ? International.t("Return insert   esc close") : detail);
		footer.setToolTipText(detail.isEmpty() ? null : detail);
	}

	private void showHint(ScriptCompletion.Hint h){
		if(h==null) return;
		if(hintWindow==null) build();
		hintLabel.setFont(area.getFont());
		String font = area.getFont().getFamily();
		StringBuilder b = new StringBuilder("<html><span style='font-family:\"").append(escape(font)).append("\"'>");
		if(h.start>=0 && h.end<=h.text.length() && h.start<h.end){
			b.append(syntaxHtml(h.text.substring(0, h.start))).append("<b><u>").append(escape(h.text.substring(h.start, h.end)))
				.append("</u></b>").append(syntaxHtml(h.text.substring(h.end)));
		}
		else b.append(syntaxHtml(h.text));
		b.append("</span>");
		if(!h.detail.isEmpty()) b.append("<br><span style='color:#6b6b6b;font-size:92%'>").append(escape(h.detail)).append("</span>");
		b.append("</html>");
		hintLabel.setText(b.toString());
		Dimension d = hintLabel.getPreferredSize();
		Rectangle line = caretRect(area.getSelectionStart());
		if(line==null) return;
		Rectangle screen = screenBounds();
		int width = Math.min(d.width, Math.max(200, screen.width-40));
		int x = Math.max(screen.x, Math.min(line.x-8, screen.x+screen.width-width));
		int y = line.y-d.height-3;
		//no room above (the first line of the screen): below, under the list if it is there
		if(y<screen.y) y = line.y+line.height+3+(listShowing() ? listWindow.getHeight()+2 : 0);
		hintWindow.setBounds(x, y, width, d.height);
		hintWindow.validate();
		if(!hintWindow.isVisible()) hintWindow.setVisible(true);
		hintWindow.repaint();
	}

	private int hintHeight(){ return hintLabel==null ? 0 : hintLabel.getPreferredSize().height+3; }

	/** A short note where the list would be ("No completions"), gone after a moment */
	private void flashMessage(String text){
		if(hintWindow==null) build();
		ScriptCompletion.Hint h = new ScriptCompletion.Hint(text, -1, -1, "");
		hintOn = false;
		showHint(h);
		Timer t = new Timer(1400, e -> { if(!hintOn && hintWindow!=null) hintWindow.setVisible(false); });
		t.setRepeats(false);
		t.start();
	}

	/** The rectangle of the text position on the screen */
	private Rectangle caretRect(int pos){
		try{
			Rectangle2D r = area.modelToView2D(Math.max(0, Math.min(pos, area.getDocument().getLength())));
			if(r==null) return null;
			Point p = new Point((int)r.getX(), (int)r.getY());
			SwingUtilities.convertPointToScreen(p, area);
			return new Rectangle(p.x, p.y, Math.max(1, (int)r.getWidth()), Math.max(1, (int)r.getHeight()));
		}catch(javax.swing.text.BadLocationException | java.awt.IllegalComponentStateException e){
			return null;
		}
	}

	private Rectangle screenBounds(){
		GraphicsConfiguration gc = area.getGraphicsConfiguration();
		if(gc==null) return new Rectangle(0, 0, 4000, 3000);
		Rectangle b = gc.getBounds();
		java.awt.Insets in = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc);
		return new Rectangle(b.x+in.left, b.y+in.top, b.width-in.left-in.right, b.height-in.top-in.bottom);
	}

	//---------------------------------------------------------------- drawing

	static String escape(String s){
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}

	/** A syntax with its placeholders and optional brackets quieter */
	static String syntaxHtml(String s){
		StringBuilder b = new StringBuilder();
		int i = 0;
		while(i<s.length()){
			char c = s.charAt(i);
			int close = c=='<' ? s.indexOf('>', i) : -1;
			if(close>i){
				b.append("<span style='color:#8a5a00'>").append(escape(s.substring(i, close+1))).append("</span>");
				i = close+1;
				continue;
			}
			if(c=='[' || c==']' || c=='|'){
				b.append("<span style='color:#9a9a9a'>").append(c).append("</span>");
				i++;
				continue;
			}
			b.append(escape(String.valueOf(c)));
			i++;
		}
		return b.toString();
	}

	private static String firstLine(String s){
		int n = s.indexOf('\n');
		return n<0 ? s : s.substring(0, n)+" …";
	}

	private static final Color[] KIND_COLORS = {
		new Color(0, 100, 160), new Color(120, 70, 0), new Color(0, 110, 40), new Color(150, 0, 0), new Color(110, 60, 150),
		new Color(150, 0, 60), new Color(60, 60, 60), new Color(90, 90, 90), new Color(150, 40, 0), new Color(0, 90, 120)
	};
	private static final String[] KIND_MARKS = {"x", "s", "p", "h", "o", "c", "ƒ", "k", "m", "\""};

	/** One row: a small kind mark, the text to insert (placeholders quieter), the explanation on the right */
	private final class ItemRenderer extends JPanel implements ListCellRenderer<ScriptCompletion.Item> {
		private static final long serialVersionUID = 1L;
		private final JLabel mark = new JLabel(), text = new JLabel(), detail = new JLabel();
		ItemRenderer(){
			super(new BorderLayout(6, 0));
			setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 6));
			mark.setHorizontalAlignment(JLabel.CENTER);
			mark.setPreferredSize(new Dimension(14, 10));
			detail.setForeground(new Color(120, 120, 120));
			add(mark, BorderLayout.WEST);
			add(text, BorderLayout.CENTER);
			add(detail, BorderLayout.EAST);
		}
		public Component getListCellRendererComponent(JList<? extends ScriptCompletion.Item> l, ScriptCompletion.Item item,
				int index, boolean selected, boolean focus){
			Font f = area.getFont();
			text.setFont(f);
			mark.setFont(f.deriveFont(Font.BOLD, Math.max(9f, f.getSize2D()-2f)));
			detail.setFont(f.deriveFont(Font.PLAIN, Math.max(9f, f.getSize2D()-2f)));
			int kind = Math.max(0, Math.min(KIND_MARKS.length-1, item.kind));
			mark.setText(KIND_MARKS[kind]);
			Color bg = selected ? l.getSelectionBackground() : l.getBackground();
			Color fg = selected ? l.getSelectionForeground() : l.getForeground();
			setBackground(bg);
			mark.setForeground(selected ? fg : KIND_COLORS[kind]);
			text.setForeground(fg);
			detail.setForeground(selected ? fg : new Color(120, 120, 120));
			String label = firstLine(item.label);
			text.setText(selected || label.indexOf('<')<0 ? label : "<html>"+syntaxHtml(label).replace(" ", "&nbsp;")+"</html>");
			String d = item.detail;
			if(d.length()>48) d = d.substring(0, 46)+"…";
			detail.setText(d);
			if(item.preferred) text.setFont(f.deriveFont(Font.BOLD));
			return this;
		}
	}

	/** The scope read once per call: the stack's handlers and objects stay the same while the list is open */
	private static final class CachedScope implements ScriptCompletion.Scope {
		private final ScriptCompletion.Scope scope;
		private final java.util.HashMap<String,java.util.List<ScriptCompletion.ObjectRef>> objects = new java.util.HashMap<>();
		private final java.util.HashMap<String,java.util.List<ScriptCompletion.ObjectRef>> handling = new java.util.HashMap<>();
		private java.util.List<ScriptCompletion.HandlerInfo> handlers;
		private java.util.List<String> commands, functions;
		CachedScope(ScriptCompletion.Scope scope){ this.scope = scope; }
		public java.util.List<ScriptCompletion.ObjectRef> objects(String kind){ return objects.computeIfAbsent(kind, scope::objects); }
		public java.util.List<ScriptCompletion.HandlerInfo> handlers(){ if(handlers==null) handlers = scope.handlers(); return handlers; }
		public java.util.List<ScriptCompletion.ObjectRef> handlersOf(String m){ return handling.computeIfAbsent(m.toLowerCase(java.util.Locale.ROOT), scope::handlersOf); }
		public java.util.List<String> externals(boolean fn){
			if(fn){ if(functions==null) functions = scope.externals(true); return functions; }
			if(commands==null) commands = scope.externals(false);
			return commands;
		}
	}
}
