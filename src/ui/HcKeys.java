import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.AbstractAction;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * HyperCard's keyboard commands (HyperCard User's Guide 1988, chapter 7) that no item of HyperZebra's menus holds as its
 * accelerator, so that someone who used HyperCard finds the keys where they were:
 * <ul>
 * <li>Command-~ (the key needs no Shift: Command-`), Command-Esc: Back; on a JIS keyboard Command-^ (~ is Shift-^) too</li>
 * <li>Command-+ without Shift (Command-=, JIS Command-;): Bring Closer; with a paint tool Zoom In</li>
 * <li>Command-Left / Right: the first and last card, Command-Up: pop card, Command-Down: push card</li>
 * <li>Command-Delete: Delete Card (no part chosen, no paint tool)</li>
 * <li>the text keys (table 7-4): Command-&lt; &gt; the size, Command-Shift-&lt; &gt; the font, Command-Option-&lt; &gt; the
 * line height of the text being typed: the selected characters, else the field with the insertion point, the button or field
 * the button or field tool chose, or the Paint text</li>
 * <li>Text Style… (Command-T) as the dialog for the same text</li>
 * </ul>
 * Keys come here three ways. With the card window itself the focus owner, Swing runs no accelerator: GUI's listener sends
 * commandKeyDown (TTalk.callCommandKeyDown), and when the card passes it TTalk.commandKeyLeftThePath asks
 * {@link #keyLeftThePath}. With a component in the window the focus owner (the IDE's panes, a button that kept the focus),
 * the root pane's bindings ({@link #install}) do the same. A script's type … with commandKey comes through
 * ProgramsUI.commandKeyShortcut when no item has the key. The text keys come from the global key dispatcher
 * ({@link #textKey}): Command-Period stays the abort key while a script runs, and when nothing is there to change.
 */
final class HcKeys {
	private HcKeys(){}

	/** The arrow keys' names (keyHeld's) for the characters 28-31 */
	private static final String[] ARROWS = {"left", "right", "up", "down"};

	/** HyperCard's text sizes the size keys step through */
	static final int[] SIZES = {9,10,12,14,18,24,36,48,72};

	// ------------------------------------------------------------------ command keys no menu item holds

	/**
	 * The command key {@code ch} (commandKeyDown's parameter, the card passed it) when no menu item has it as its key: true
	 * when it was one of HyperCard's.
	 */
	static boolean commandKey(String ch){
		if(ch==null || ch.length()!=1 || PCARD.pc==null || PCARD.pc.stack==null) return false;
		//an arrow or Esc the game reads as an action: no card move with Command either, as for the key alone
		//(INPUT-TOUCH-PWA-SPEC-ja.md §3.7; Starwell's Command-Right went to its last card, the ending)
		String game = ch.charAt(0)==27 ? "escape" : ch.charAt(0)>=28 && ch.charAt(0)<=31 ? ARROWS[ch.charAt(0)-28] : null;
		if(game!=null && InputActions.gameKey(PCARD.pc.stack, PCARD.pc.stack.curCard, game)) return true;
		boolean painting = Host.get().paintToolActive();
		switch(ch.charAt(0)){
			case '`': case '~': case 27: return choose("Back");
			case '^': return choose(painting ? "Zoom In" : "Back");
			case '?': return choose("Help");
			case '=': case '+': case ';': return choose(painting ? "Zoom In" : "Bring Closer");
			case 28: return choose("First");
			case 29: return choose("Last");
			case 30: return script("pop card");
			case 31: return script("push card");
			case 8: case 127:
				//Command-Delete: the card (HyperCard's general tools); a chosen part or the painting keep Delete for themselves
				if(painting || partChosen()) return false;
				return choose("Delete Card");
			default: return false;
		}
	}

	/**
	 * A commandKeyDown from the keyboard that the card passed (TTalk.commandKeyLeftThePath): HyperCard's action for the key,
	 * unless an item of the menus has it as its key - the menu bar chose that item already (Command-= is Zoom In's with a
	 * paint tool).
	 */
	static void keyLeftThePath(String ch){
		if(ch==null || ch.isEmpty() || PCARD.pc==null) return;
		int code = KeyEvent.getExtendedKeyCodeForChar(Character.toUpperCase(ch.charAt(0)));
		for(JMenu m : shownMenus()){
			for(Component c : m.getPopupMenu().getComponents()){
				if(!(c instanceof JMenuItem) || c instanceof JMenu) continue;
				KeyStroke k = ((JMenuItem)c).getAccelerator();
				if(k!=null && k.getKeyCode()==code && ((JMenuItem)c).isEnabled()) return;
			}
		}
		commandKey(ch);
	}

	/** One of the keys {@link #commandKey} knows */
	static boolean isCommandKey(String ch){
		return ch!=null && ch.length()==1 && "`~^?=+;\u001b\u001c\u001d\u001e\u001f\b\u007f".indexOf(ch.charAt(0))>=0;
	}

	/** The button, field or shape tool has a part chosen on the card */
	static boolean partChosen(){
		if(AuthTool.tool instanceof ButtonTool) return ButtonGUI.gui!=null && ButtonGUI.gui.tgtOBtn!=null;
		if(AuthTool.tool instanceof FieldTool) return FieldGUI.gui!=null && FieldGUI.gui.tgtOFld!=null;
		if(AuthTool.tool instanceof ShapeTool) return ShapeEditor.active(ShapeEditor.selected);
		return false;
	}

	/** The menu item of that English name in the menus shown now (the paint menus first with a paint tool) */
	static JMenuItem findItem(String english){
		PCARD pc = PCARD.pc;
		if(pc==null) return null;
		String shown = pc.intl!=null ? pc.intl.getText(english) : english;
		for(JMenu m : shownMenus()){
			for(Component c : m.getPopupMenu().getComponents()){
				if(!(c instanceof JMenuItem) || c instanceof JMenu) continue;
				String t = ((JMenuItem)c).getText();
				if(t!=null && (t.equals(shown) || t.equalsIgnoreCase(english))) return (JMenuItem)c;
			}
		}
		return null;
	}

	/** The menus of the bar shown: the paint menus first with a paint tool, then the menus scripts see */
	private static java.util.List<JMenu> shownMenus(){
		PCARD pc = PCARD.pc;
		java.util.List<JMenu> menus = new java.util.ArrayList<JMenu>();
		if(Host.get().paintToolActive() && pc.paintMenu!=null && pc.paintMenu.mb!=null)
			for(int i=0; i<pc.paintMenu.mb.getComponentCount(); i++) if(pc.paintMenu.mb.getComponent(i) instanceof JMenu) menus.add((JMenu)pc.paintMenu.mb.getComponent(i));
		menus.addAll(SwingMenus.unwrapAll(TTalk.menuList()));
		return menus;
	}

	/** Chooses the menu item, as its own key does: from a script (type … with commandKey) as doMenu before the next line */
	private static boolean choose(String english){
		GMenu.updateAuthoringMenus();
		JMenuItem mi = findItem(english);
		if(mi==null || !mi.isEnabled()) return false;
		if(Thread.currentThread()==TTalk.talk){
			try{ TTalk.doScriptforMenu("doMenu "+TTalk.quoteLiteral(english)); }
			catch(xTalkException e){ System.out.println("commandKeyDown "+english+": "+e.getMessage()); }
		}
		else mi.doClick(0);
		return true;
	}

	private static boolean script(String line){
		try{ TTalk.doScriptforMenu(line); }
		catch(xTalkException e){ System.out.println(line+": "+e.getMessage()); }
		return true;
	}

	/**
	 * The root pane's bindings for those keys, for while a component of the card window has the focus (a field being typed
	 * into keeps its own Command-arrows and Command-Delete: the text component takes them first). Once per window.
	 */
	static void install(JRootPane root, int command){
		if(root==null || root.getClientProperty("hz.hcKeys")!=null) return;
		root.putClientProperty("hz.hcKeys", Boolean.TRUE);
		InputMap keys = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
		int shift = command|InputEvent.SHIFT_DOWN_MASK;
		bind(root, keys, "`", KeyStroke.getKeyStroke(KeyEvent.VK_BACK_QUOTE, command), KeyStroke.getKeyStroke(KeyEvent.VK_BACK_QUOTE, shift),
			KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, command));
		bind(root, keys, "^", KeyStroke.getKeyStroke(KeyEvent.VK_CIRCUMFLEX, command));
		//US: + is Shift-=; JIS: + is Shift-; and = is Shift--
		bind(root, keys, "=", KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, command), KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, shift), KeyStroke.getKeyStroke(KeyEvent.VK_SEMICOLON, command),
			KeyStroke.getKeyStroke(KeyEvent.VK_SEMICOLON, shift), KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, shift));
		bind(root, keys, "\u001c", KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, command));
		bind(root, keys, "\u001d", KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, command));
		bind(root, keys, "\u001e", KeyStroke.getKeyStroke(KeyEvent.VK_UP, command));
		bind(root, keys, "\u001f", KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, command));
	}

	private static void bind(JRootPane root, InputMap keys, String ch, KeyStroke... strokes){
		String name = "hz.hcKey."+(int)ch.charAt(0);
		for(KeyStroke k : strokes) keys.put(k, name);
		root.getActionMap().put(name, new AbstractAction(){
			private static final long serialVersionUID = 1L;
			public void actionPerformed(ActionEvent e){
				if(!TTalk.idle) return;
				//(a menu shown with Command-= and Bring Closer on it: the root pane, not the menu, runs this one)
				if(!commandKey(ch)) Toolkit.getDefaultToolkit().beep();
			}
		});
	}

	// ------------------------------------------------------------------ the text being typed

	/** What Text Style… and the text keys change */
	static final class Target {
		boolean paint;
		OButton button;
		OField field;
		/** the field being typed into, with its selection [start, end) (none: the whole field) */
		MyTextArea area;
		int start, end;
		boolean selection(){ return area!=null && end>start; }
	}

	/** The text the keys and Text Style… change now, or null */
	static Target target(){
		PCARD pc = PCARD.pc;
		if(pc==null || pc.stack==null || pc.stack.curCard==null) return null;
		Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getPermanentFocusOwner();
		Target t = new Target();
		if(pc.tool!=null && AuthTool.tool==null){
			//a paint tool: the Paint text, not a script editor or the IDE's text that has the focus
			if(focus instanceof javax.swing.text.JTextComponent && !(pc.tool instanceof TypeTool && ((TypeTool)pc.tool).area==focus)) return null;
			t.paint = true;
			return t;
		}
		if(focus instanceof javax.swing.text.JTextComponent && !(focus instanceof MyTextArea)) return null;
		if(AuthTool.tool instanceof ButtonTool){
			if(ButtonGUI.gui==null || ButtonGUI.gui.tgtOBtn==null) return null;
			t.button = ButtonGUI.gui.tgtOBtn;
			return t;
		}
		if(AuthTool.tool instanceof FieldTool){
			if(FieldGUI.gui==null || FieldGUI.gui.tgtOFld==null) return null;
			t.field = FieldGUI.gui.tgtOFld;
			return t;
		}
		if(AuthTool.tool!=null || !(focus instanceof MyTextArea)) return null;
		MyTextArea area = (MyTextArea)focus;
		if(area.fldData==null || area.fldData.card==null || area.fldData.card.stack!=pc.stack || !area.isEditable() || !area.isShowing()) return null;
		t.area = area;
		t.field = area.fldData;
		int length = area.getText().length();
		t.start = Math.max(0, Math.min(area.getSelectionStart(), length));
		t.end = Math.max(t.start, Math.min(area.getSelectionEnd(), length));
		return t;
	}

	/**
	 * Command-Period and Command-Comma with text to change and no script running (table 7-4): the size, with Shift the font,
	 * with Option the line height. False leaves the key to Command-Period's abort and trace.
	 */
	static boolean textKey(KeyEvent e){
		if(e.getID()!=KeyEvent.KEY_PRESSED) return false;
		int code = e.getKeyCode();
		if(code!=KeyEvent.VK_PERIOD && code!=KeyEvent.VK_COMMA) return false;
		int mods = e.getModifiersEx();
		boolean command = (mods&InputEvent.META_DOWN_MASK)!=0 || (!GMenu.isMacOSX() && (mods&InputEvent.CTRL_DOWN_MASK)!=0);
		if(!command || !TTalk.idle) return false;
		Target t = target();
		if(t==null) return false;
		int step = code==KeyEvent.VK_PERIOD ? 1 : -1;
		if((mods&InputEvent.ALT_DOWN_MASK)!=0) stepHeight(t, step);
		else if((mods&InputEvent.SHIFT_DOWN_MASK)!=0) stepFont(t, step);
		else stepSize(t, step);
		return true;
	}

	/** The next size of SIZES up or down from size (below 9 or past 72 one point at a time, 1 to 127) */
	static int nextSize(int size, int step){
		if(step>0){
			for(int s : SIZES) if(s>size) return s;
			return Math.min(127, size+1);
		}
		for(int i=SIZES.length-1; i>=0; i--) if(SIZES[i]<size) return SIZES[i];
		return Math.max(1, size-1);
	}

	/** The fonts in the order of the Font menu (HyperCard's next and previous font) */
	static java.util.List<String> fonts(){
		java.util.List<String> families = new java.util.ArrayList<String>();
		JMenu source = SwingMenus.unwrap(TTalk.fontMenu());
		for(int i=0; i<source.getItemCount(); i++){
			JMenuItem item = source.getItem(i);
			if(item!=null && item.getText()!=null && !item.getText().isEmpty()) families.add(item.getText());
		}
		return families;
	}

	/** The font after (step 1) or before (-1) font in fonts, round the end */
	static String nextFont(java.util.List<String> fonts, String font, int step){
		if(fonts.isEmpty()) return font;
		int at = -1;
		for(int i=0; i<fonts.size(); i++) if(fonts.get(i).equalsIgnoreCase(font==null ? "" : font)){ at = i; break; }
		if(at<0){
			//a font the menu does not list: from where it would be in the menu's order
			at = 0;
			while(at<fonts.size() && String.CASE_INSENSITIVE_ORDER.compare(fonts.get(at), font==null ? "" : font)<0) at++;
			return step>0 ? fonts.get(at % fonts.size()) : fonts.get((at-1+fonts.size()) % fonts.size());
		}
		return fonts.get(((at+step) % fonts.size() + fonts.size()) % fonts.size());
	}

	static void stepSize(Target t, int step){
		if(t.paint){
			PCARD.pc.textSize = nextSize(PCARD.pc.textSize, step);
			TypeTool.refreshLive();
			return;
		}
		if(t.selection()){
			restyle(t, spec -> spec.size = nextSize(spec.size, step));
			return;
		}
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			if(t.button!=null){ t.button.textSize = nextSize(t.button.textSize, step); t.button.setTextFont(t.button.textFont); }
			else wholeField(t.field, null, nextSize(t.field.textSize, step), -1);
		}finally{ AuthoringUndo.commit(before); }
	}

	static void stepFont(Target t, int step){
		java.util.List<String> fonts = fonts();
		if(t.paint){
			PCARD.pc.textFont = nextFont(fonts, PCARD.pc.textFont, step);
			TypeTool.refreshLive();
			return;
		}
		if(t.selection()){
			String to = nextFont(fonts, t.field.textStyleAt(t.start).font, step);
			restyle(t, spec -> spec.font = to);
			return;
		}
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			if(t.button!=null) t.button.setTextFont(nextFont(fonts, t.button.textFont, step));
			else wholeField(t.field, nextFont(fonts, t.field.textFont, step), -1, -1);
		}finally{ AuthoringUndo.commit(before); }
	}

	/** The line height (textHeight) one point more or less; the Paint text has none of its own */
	static void stepHeight(Target t, int step){
		if(t.paint){ Toolkit.getDefaultToolkit().beep(); return; }
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			if(t.button!=null){
				t.button.textHeight = Math.max(1, t.button.textHeight+step);
				t.button.setTextFont(t.button.textFont);
			}
			else{
				t.field.setTextHeight(Math.max(1, t.field.textHeight+step));
				if(t.area!=null) t.area.repaint();
			}
		}finally{ AuthoringUndo.commit(before); }
	}

	/** The selected characters restyled run by run, the selection kept */
	private static void restyle(Target t, java.util.function.Consumer<OField.TextStyleSpec> change){
		t.field.restyleText(t.start, t.end, change);
		t.area.repaint();
	}

	/** The whole field set as a script's set the textFont/textSize/textStyle of it does (runs stop overriding what is set):
	 *  null and -1 leave that one */
	private static void wholeField(OField f, String font, int size, int style){
		if(font!=null){ f.setTextFont(font); f.clearRunAttribute("font"); }
		if(size>0){ f.setTextSize(size); f.clearRunAttribute("size"); }
		if(style>=0){
			f.textStyle = style;
			UiHost.get().showFieldFont(f, f.textFont, style & 0x03, f.textSize*Host.get().scale());
			f.clearRunAttribute("style");
			f.refreshTable();
			if(f.parent instanceof OCardBase) ((OCardBase)f.parent).changed = true;
		}
		if(f.getComponent()!=null) f.getComponent().repaint();
	}

	// ------------------------------------------------------------------ Text Style…

	/** Edit > Text Style… (Command-T): the font dialog for the same text as the keys; a beep with none */
	static void textStyle(){
		if(!SwingUtilities.isEventDispatchThread()){
			try{ SwingUtilities.invokeAndWait(HcKeys::textStyle); }
			catch(Exception e){ e.printStackTrace(); }
			return;
		}
		Target t = target();
		PCARD pc = PCARD.pc;
		if(t==null){ Toolkit.getDefaultToolkit().beep(); return; }
		if(t.paint){
			new GFontDialog(PaintTool.owner!=null ? PaintTool.owner : pc, pc.textFont, pc.textSize, pc.textStyle, -1);
			pc.textFont = GFontDialog.selectedFont;
			pc.textSize = GFontDialog.selectedSize;
			pc.textStyle = GFontDialog.selectedStyle;
			TypeTool.refreshLive();
			return;
		}
		if(t.button!=null){
			OButton b = t.button;
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try{
				new GFontDialog(pc, b.textFont, b.textSize, b.textStyle, b.textAlign);
				b.textSize = GFontDialog.selectedSize;
				b.textStyle = GFontDialog.selectedStyle;
				b.textAlign = GFontDialog.selectedAlign;
				b.setTextFont(GFontDialog.selectedFont);
			}finally{ AuthoringUndo.commit(before); }
			return;
		}
		OField f = t.field;
		if(t.selection()){
			OField.TextStyleSpec now = f.textStyleAt(t.start);
			int align = f.textAlign;
			new GFontDialog(pc, now.font, now.size, now.style, align);
			//only what was changed in the dialog: the other runs of the selection keep their fonts, sizes and styles
			String font = GFontDialog.selectedFont;
			int size = GFontDialog.selectedSize, style = GFontDialog.selectedStyle;
			boolean fontChanged = font!=null && !font.equalsIgnoreCase(now.font), sizeChanged = size>0 && size!=now.size, styleChanged = style!=now.style;
			if(fontChanged || sizeChanged || styleChanged) restyle(t, spec -> {
				if(fontChanged) spec.font = font;
				if(sizeChanged) spec.size = size;
				if(styleChanged) spec.style = style;
			});
			if(GFontDialog.selectedAlign!=align){ f.textAlign = GFontDialog.selectedAlign; f.refreshTable(); t.area.repaint(); }
			t.area.requestFocusInWindow();
			return;
		}
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			String font = f.textFont;
			int size = f.textSize, style = f.textStyle, align = f.textAlign;
			new GFontDialog(pc, font, size, style, align);
			String nf = GFontDialog.selectedFont;
			wholeField(f, nf!=null && !nf.equalsIgnoreCase(font) ? nf : null, GFontDialog.selectedSize!=size ? GFontDialog.selectedSize : -1,
				GFontDialog.selectedStyle!=style ? GFontDialog.selectedStyle : -1);
			if(GFontDialog.selectedAlign!=align){ f.textAlign = GFontDialog.selectedAlign; f.refreshTable(); }
			if(f.parent instanceof OCardBase) ((OCardBase)f.parent).changed = true;
		}finally{ AuthoringUndo.commit(before); }
		if(t.area!=null) t.area.requestFocusInWindow();
	}
}
