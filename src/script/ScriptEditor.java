import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.MutableAttributeSet;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyleContext;

public class ScriptEditor extends JFrame implements IdeHostable {
	/**
	 * 
	 */
	private static final long serialVersionUID = 1L;

	// the single-window IDE (GIde) shows the editor as one of its tabs while it is up
	@Override public void setVisible(boolean visible){
		if(visible && GIde.showHosted(this)) return;
		if(!visible && GIde.isHosted(this)) GIde.unhost(this);
		super.setVisible(visible);
	}
	@Override public void toFront(){
		if(GIde.showHosted(this)) return;
		super.toFront();
	}
	@Override public void dispose(){
		GIde.unhost(this);
		super.dispose();
	}
	@Override public void superSetVisible(boolean visible){ super.setVisible(visible); }
	@Override public boolean belongsTo(OStack stack){ return stack!=null && stack.scriptEditor==this; }
	/** In the IDE each object's script is a tab of the IDE (the editor's own tab strip is hidden there). */
	@Override public JTabbedPane innerTabs(){ return tabs; }
	@Override public void closeInnerTab(java.awt.Component tab){ closeTab(tab); }
	/** Shown as a window or as a tab of the IDE. */
	boolean isOpen(){ return isVisible() || GIde.isHosted(this); }
	/** How many tabs have changes that are not saved into their objects. */
	int unsavedCount(){
		int n = 0;
		for(ScriptArea area : openAreas(tabs)) if(!area.saved && area.isEditable()) n++;
		return n;
	}
	/** The IDE's close question answered Don't Save: the changes are dropped and the editor does not ask about them again. */
	void dropUnsaved(){
		for(ScriptArea area : openAreas(tabs)) if(!area.saved && area.isEditable()) area.saved = true;
	}
	/** A tab of this editor has changes that are not saved into its object. */
	boolean hasUnsaved(){
		for(ScriptArea area : openAreas(tabs)) if(!area.saved && area.isEditable()) return true;
		return false;
	}
	//private OStack parent = null;
	static JTabbedPane tabPane = null;
	/** This editor's tabs (tabPane is the ones of the stack on show) */
	final JTabbedPane tabs;
	String FindStr = "";
	String ReplaceStr = "";
	/** 選択中の行・列と、直近の実行時エラーを常時表示するステータスバー */
	private JLabel errorStatus;
	private JLabel caretStatus;
	//static private ScriptArea area;
	
	/** The stack whose scripts this editor shows (each stack has its own editor) */
	final OStack stack;
	private final Frame owner;
	/** Back/forward and the scripts seen lately */
	final ScriptNavigation navigation = new ScriptNavigation(this);
	/** The workspace: every script of the stack, where the script is, where a message from it goes */
	final ScriptBrowser browser;
	final ScriptJumpBar jumpBar;
	final MessagePathPanel pathPanel;
	private final JSplitPane split;
	private int browserWidth = 270;

	public ScriptEditor(Frame owner){
		super();
		this.owner = owner;
		this.stack = PCARD.pc==null ? null : PCARD.pc.stack;
		boolean showList = ScriptWorkspace.pref("showList", true);
		boolean showPath = ScriptWorkspace.pref("showPath", true);

		//frame
		int w = showList ? 1010 : 730, h = showPath ? 672 : 640; //(the path is one row now: it was about 140 px)
		setBounds(owner.getX()+owner.getWidth()/2-w/2,owner.getY()+owner.getHeight()/2-h/2,w,h);
		setTitle(PCARD.pc.intl.getDialogText("Script Editor"));
		getContentPane().setLayout(new BorderLayout());
		setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
		addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosing(WindowEvent e) {
		    	maybeExit();
		    	if(!PCARD.pc.stack.scriptEditor.isOpen()){
		    		//maybeExitでキャンセルされなかったときだけ全タブを捨てる
		    		tabPane.removeAll();
		    		if(historyWindow!=null) historyWindow.setVisible(false);
		    	}
		    	draftsChanged(true);
		    	TTalk.tracemode=0;
		    	TTalk.stepflag = true;
			}

			@Override
			public void windowOpened(WindowEvent e){
				//area.checkIndentCall();
			}

			@Override
			public void windowActivated(WindowEvent e){
				//parts or scripts may have changed while another window was in front
				if(browser!=null && browser.isShowing()) browser.refresh();
				if(pathPanel!=null) pathPanel.scheduleUpdate();
			}
		});

		//tabpane
		tabPane = tabs = new JTabbedPane();

		//ハンドラポップアップ(選ぶとそのハンドラの先頭行にジャンプする)
		handlerPopup = new JComboBox<ScriptArea.HandlerEntry>();
		handlerPopup.setFocusable(false);
		handlerPopup.setPrototypeDisplayValue(new ScriptArea.HandlerEntry("function returnMessageText", 0));
		handlerPopup.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				if(updatingHandlerPopup) return;
				Object sel = handlerPopup.getSelectedItem();
				ScriptArea area = selectedArea();
				if(area==null || !(sel instanceof ScriptArea.HandlerEntry)) return;
				ScriptArea.HandlerEntry entry = (ScriptArea.HandlerEntry)sel;
				if(entry instanceof ScriptArea.NewHandler n){ area.writeHandler(n.message); return; }
				if(entry.line < 0) return;
				if(entry.line != area.caretLine()) navigation.leaving();
				area.jumpToHandler(entry.line);
				area.requestFocus();
			}
		});
		handlerPopup.setFont(ScriptWorkspace.font(12.5f, Font.PLAIN));
		handlerPopup.setToolTipText(International.t("Go to a handler, or write a new one (＋)"));

		//the workspace: the stack's scripts on the left, where this one is above it, where its messages go below
		jumpBar = new ScriptJumpBar(this, handlerPopup);
		pathPanel = new MessagePathPanel(this);
		browser = new ScriptBrowser(this);
		JPanel editorSide = new JPanel(new BorderLayout());
		editorSide.add(jumpBar, BorderLayout.NORTH);
		editorSide.add(tabPane, BorderLayout.CENTER);
		editorSide.add(pathPanel, BorderLayout.SOUTH);
		split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, browser, editorSide);
		split.setBorder(BorderFactory.createEmptyBorder());
		split.setDividerSize(5);
		split.setContinuousLayout(true);
		split.setResizeWeight(0);
		split.setDividerLocation(browserWidth);
		getContentPane().add(split, BorderLayout.CENTER);
		setBrowserVisible(showList);
		setPathVisible(showPath);

		tabPane.addChangeListener(e -> {
			ScriptArea area = selectedArea();
			refreshHandlerPopup();
			refreshStatus(area);
			navigation.selected(area);
			jumpBar.update(area);
			browser.revealCurrent();
			if(browser.mode==ScriptBrowser.HANDLERS) browser.rebuildRows();
			pathPanel.scriptSelected();
			if(historyWindow!=null && historyWindow.isVisible()) historyWindow.refresh();
		});
		refreshHandlerPopup();

		JPanel statusBar = new JPanel(new BorderLayout(8, 0));
		statusBar.setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(205, 205, 205)),
				BorderFactory.createEmptyBorder(3, 7, 3, 7)));
		errorStatus = new JLabel(" ");
		errorStatus.setForeground(new Color(170, 25, 25));
		errorStatus.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		errorStatus.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				ScriptArea area = selectedArea();
				if(area!=null){
					int line = area.errorLine>=0 ? area.errorLine :
							(area.diagnosticAtLine(area.caretLine())!=null ? area.caretLine() : area.nextDiagnosticLine());
					if(line<0) return;
					area.selectLine(line);
					area.requestFocusInWindow();
				}
			}
		});
		caretStatus = new JLabel(" ", SwingConstants.RIGHT);
		statusBar.add(errorStatus, BorderLayout.CENTER);
		statusBar.add(caretStatus, BorderLayout.EAST);
		getContentPane().add(statusBar, BorderLayout.SOUTH);
		refreshStatus(null);

		//menu
		menu = new SEMenu(this);
	}

	/** ハンドラポップアップ。項目はスクリプト中の on/function 行 */
	JComboBox<ScriptArea.HandlerEntry> handlerPopup = null;
	private boolean updatingHandlerPopup = false;
	/** 編集のたびに作り直さないよう少し待ってからポップアップを更新する */
	private Timer handlerPopupTimer = null;

	/** 選択中のタブのScriptArea。無ければnull */
	static ScriptArea selectedArea(){
		if(tabPane == null) return null;
		Component sel = tabPane.getSelectedComponent();
		if(!(sel instanceof JScrollPane)) return null;
		JViewport vp = ((JScrollPane)sel).getViewport();
		if(vp.getComponentCount()<1 || !(vp.getComponent(0) instanceof ScriptArea)) return null;
		return (ScriptArea)vp.getComponent(0);
	}

	/** スクリプトが編集されたときに呼ぶ。選択中のタブならポップアップを(少し遅らせて)作り直す */
	void scheduleHandlerPopupRefresh(ScriptArea area){
		if(area != selectedArea()) return;
		if(handlerPopupTimer == null){
			handlerPopupTimer = new Timer(200, e -> { refreshHandlerPopup(); scriptsChanged(false); });
			handlerPopupTimer.setRepeats(false);
		}
		handlerPopupTimer.restart();
	}

	/** 選択中のタブのスクリプトからポップアップの項目を作り直す */
	void refreshHandlerPopup(){
		if(handlerPopup == null) return;
		ScriptArea area = selectedArea();
		updatingHandlerPopup = true;
		try{
			handlerPopup.removeAllItems();
			ArrayList<ScriptArea.HandlerEntry> handlers = null;
			if(area != null) handlers = ScriptArea.listHandlers(area.getText());
			if(handlers == null || handlers.isEmpty())
				handlerPopup.addItem(new ScriptArea.HandlerEntry(PCARD.pc.intl.getDialogText("No Handlers"), -1));
			else for(ScriptArea.HandlerEntry h : handlers) handlerPopup.addItem(h);
			//then the object's usual messages it has no handler for: one chosen is written at the end (an empty script's pop-up
			//was a grey "No Handlers" with nothing to choose)
			java.util.List<String> fresh = new java.util.ArrayList<String>();
			if(area != null && area.isEditable()){
				java.util.Set<String> have = new java.util.HashSet<String>();
				if(handlers != null) for(ScriptArea.HandlerEntry h : handlers){ String[] w = h.label.trim().split("\\s+"); have.add(w[w.length-1].toLowerCase(java.util.Locale.ROOT)); }
				for(String m : ScriptArea.usualMessages(area.object)) if(!have.contains(m.toLowerCase(java.util.Locale.ROOT))) fresh.add(m);
			}
			for(String m : fresh) handlerPopup.addItem(new ScriptArea.NewHandler(m));
			handlerPopup.setEnabled(handlers != null && !handlers.isEmpty() || !fresh.isEmpty());
		} finally {
			updatingHandlerPopup = false;
		}
		syncHandlerPopupToCaret(area);
	}

	/** キャレットのある行を含むハンドラをポップアップで選択状態にする(ジャンプはしない) */
	void syncHandlerPopupToCaret(ScriptArea area){
		if(handlerPopup == null || area == null || area != selectedArea() || !handlerPopup.isEnabled()) return;
		int line = area.caretLine();
		int index = -1;
		for(int i=0; i<handlerPopup.getItemCount(); i++){
			if(handlerPopup.getItemAt(i) instanceof ScriptArea.NewHandler) break; //(the handlers to write come after)
			if(handlerPopup.getItemAt(i).line <= line) index = i;
			else break;
		}
		if(index < 0 || index == handlerPopup.getSelectedIndex()) return;
		updatingHandlerPopup = true;
		try{
			handlerPopup.setSelectedIndex(index);
		} finally {
			updatingHandlerPopup = false;
		}
	}

	/** 選択中タブのキャレット位置と実行時エラーをステータスバーへ反映する。 */
	void refreshStatus(ScriptArea area){
		if(caretStatus==null || errorStatus==null) return;
		if(area==null || area!=selectedArea()){
			caretStatus.setText(" ");
			errorStatus.setText(" ");
			errorStatus.setToolTipText(null);
			return;
		}
		int line = area.caretLine()+1;
		int column = area.caretColumn()+1;
		caretStatus.setText(International.t("Line {0}, Column {1}", line, column));
		errorStatus.setForeground(new Color(170, 25, 25));
		if(area.errorLine>=0){
			String message = area.errorMessage==null ? "" : area.errorMessage;
			errorStatus.setText(International.t("Error (line {0}): {1}", area.errorLine+1, message));
			errorStatus.setToolTipText(message);
		}else if(!area.diagnostics.isEmpty()){
			ScriptArea.ScriptDiagnostic atCaret = area.diagnosticAtLine(area.caretLine());
			ScriptArea.ScriptDiagnostic first = atCaret!=null ? atCaret : area.diagnostics.get(0);
			if(atCaret==null){
				//キャレットの行に指摘が無ければ、警告よりエラーを先に見せる
				for(ScriptArea.ScriptDiagnostic d : area.diagnostics) if(!d.warning){ first = d; break; }
			}
			int errors = area.errorCount();
			int warnings = area.diagnostics.size()-errors;
			String count = errors>0 && warnings>0 ? International.t("{0} syntax error(s), {1} warning(s)", errors, warnings)
					: errors>0 ? International.t("{0} syntax error(s)", errors) : warnings>0 ? International.t("{0} warning(s)", warnings) : "";
			errorStatus.setForeground(errors>0 ? new Color(170, 25, 25) : new Color(150, 95, 0));
			//件数 — 行: 指摘
			errorStatus.setText(International.tc("script", "{0} — {1}: {2}", count, first.line+1, first.message()));
			errorStatus.setToolTipText(first.messageWithFix());
		}else if(notice!=null && (noticeArea==null || noticeArea==area)){
			errorStatus.setForeground(new Color(30, 80, 160));
			errorStatus.setText(notice);
			errorStatus.setToolTipText(notice);
		}else{
			errorStatus.setText(" ");
			errorStatus.setToolTipText(null);
		}
	}
	
	/** Edit ▸ Complete: the candidates for the caret's place (ScriptCompletion), in a list under it */
	void complete(){
		ScriptArea area = selectedArea();
		ScriptCompletionPopup p = ScriptCompletionPopup.of(area);
		if(p!=null) p.complete();
	}

	/** Edit ▸ Show Parameters: the syntax being filled in, the current argument marked */
	void showParameters(){
		ScriptArea area = selectedArea();
		ScriptCompletionPopup p = ScriptCompletionPopup.of(area);
		if(p!=null) p.showParameters();
	}

	/** HyperTalk簡易リファレンスを開く。選択中の語(1行)かキャレット位置の単語がリファレンスにあれば、それで検索する */
	void showReference(){
		GScriptReference.show(this, lookupWord(selectedArea()));
	}

	Frame ownerFrame(){ return owner; }

	/** Shows or folds the script list (a short script needs only the script itself) */
	void setBrowserVisible(boolean visible){
		if(!visible && browser.isVisible() && split.getDividerLocation()>40) browserWidth = split.getDividerLocation();
		browser.setVisible(visible);
		split.setDividerSize(visible ? 5 : 0);
		if(visible){
			split.setDividerLocation(browserWidth);
			browser.refreshNow();
		}
		jumpBar.listToggle.setSelected(visible);
		if(showListItem!=null) showListItem.setSelected(visible);
		ScriptWorkspace.setPref("showList", visible);
		split.revalidate();
	}

	void setPathVisible(boolean visible){
		pathPanel.setVisible(visible);
		jumpBar.pathToggle.setSelected(visible);
		if(showPathItem!=null) showPathItem.setSelected(visible);
		ScriptWorkspace.setPref("showPath", visible);
		if(visible) SwingUtilities.invokeLater(pathPanel::update);
		pathPanel.getParent().revalidate();
	}

	JCheckBoxMenuItem showListItem, showPathItem;

	void navigationChanged(){
		if(jumpBar!=null) jumpBar.navigationChanged();
	}

	/** Shows the selected script in the list (by object), the list unfolded */
	void revealInList(){
		if(!browser.isVisible()) setBrowserVisible(true);
		if(browser.mode==ScriptBrowser.SEARCH) browser.setMode(ScriptBrowser.OBJECTS);
		if(browser.list.getSelectedValue()==null || browser.list.getSelectedValue().object!=(selectedArea()==null ? null : selectedArea().object)){
			browser.filter.setText("");
			browser.rebuildRows();
		}
		browser.revealCurrent();
		browser.list.requestFocusInWindow();
	}

	/** The back list and the scripts seen lately, for the Navigate menu and the back button's menu */
	void fillRecentMenu(JComponent menu){
		ArrayList<ScriptNavigation.Location> places = new ArrayList<ScriptNavigation.Location>();
		for(ScriptNavigation.Location l : navigation.back){
			if(places.size()>=12) break;
			if(ScriptWorkspaceSupport.exists(stack, l.object)) places.add(l);
		}
		if(!places.isEmpty()){
			for(ScriptNavigation.Location l : places){
				JMenuItem mi = new JMenuItem(ScriptIndex.label(l.object)+"  —  "+International.t("line {0}", l.line+1));
				mi.addActionListener(e -> {
					//back to that place: everything after it goes to the forward list
					while(!navigation.back.isEmpty() && navigation.back.peek()!=l) navigation.goBackQuietly();
					navigation.goBack();
				});
				menu.add(mi);
			}
		}
		ArrayList<OObject> recent = new ArrayList<OObject>();
		for(OObject o : navigation.recent) if(ScriptWorkspaceSupport.exists(stack, o)) recent.add(o);
		if(!recent.isEmpty()){
			if(!places.isEmpty()) menu.add(new JSeparator());
			JMenuItem head = new JMenuItem(International.t("Recent Scripts"));
			head.setEnabled(false);
			menu.add(head);
			for(OObject o : recent){
				JMenuItem mi = new JMenuItem(ScriptIndex.label(o)+"  ‹ "+(ScriptIndex.owner(o)==null ? "" : ScriptIndex.label(ScriptIndex.owner(o))));
				mi.addActionListener(e -> openIn(owner, o, -1, true, false, true));
				menu.add(mi);
			}
		}
		if(places.isEmpty() && recent.isEmpty()){
			JMenuItem none = new JMenuItem(International.t("No places yet"));
			none.setEnabled(false);
			menu.add(none);
		}
	}

	/**
	 * Jump to Definition (⌘-click, Navigate menu): the handler named by the word at the insertion point. In this script
	 * first, then along this script's message path, then anywhere in the stack; several → a menu to choose from.
	 */
	void jumpToDefinition(ScriptArea area){
		if(area==null) return;
		String word = lookupWord(area);
		if(word==null || word.isBlank()){ Toolkit.getDefaultToolkit().beep(); return; }
		word = word.strip();
		ArrayList<ScriptIndex.Handler> own = ScriptIndex.handlers(area.getText().split("\n", -1));
		ScriptIndex.Handler here = ScriptIndex.handlerAt(own, area.caretLine());
		for(ScriptIndex.Handler h : own){
			if(h.name.equalsIgnoreCase(word) && h!=here){
				navigation.leaving();
				area.jumpToHandler(h.line);
				return;
			}
		}
		ArrayList<ScriptIndex.Site> sites = ScriptIndex.definitions(ScriptIndex.snapshot(stack), area.object, word);
		sites.removeIf(s -> s.item.object==area.object);
		if(sites.isEmpty()){
			Toolkit.getDefaultToolkit().beep();
			errorStatus.setForeground(new Color(150, 95, 0));
			errorStatus.setText(International.t("No handler named “{0}” in this stack", word));
			return;
		}
		if(sites.size()==1){
			openSite(sites.get(0));
			return;
		}
		JPopupMenu menu = new JPopupMenu();
		for(ScriptIndex.Site s : sites){
			boolean onPath = ScriptIndex.onPathFrom(area.object, s.item.object);
			OObject own2 = ScriptIndex.owner(s.item.object);
			JMenuItem mi = new JMenuItem(ScriptIndex.label(s.item.object)+(own2==null || own2 instanceof OStack ? "" : "  ‹ "+ScriptIndex.label(own2))
					+"  —  "+s.handler.keyword()+" "+s.handler.name+(onPath ? "  ("+International.t("on this script's path")+")" : ""));
			mi.addActionListener(e -> openSite(s));
			menu.add(mi);
		}
		try{
			Rectangle r = area.modelToView2D(area.getCaretPosition()).getBounds();
			menu.show(area, r.x, r.y+r.height);
		}catch(BadLocationException e){
			menu.show(area, 0, 0);
		}
	}

	private void openSite(ScriptIndex.Site s){
		ScriptArea a = openIn(owner, s.item.object, -1, true, true, true);
		if(a!=null) a.jumpToHandler(s.handler.line);
	}

	private String caretHandler;

	/** The insertion point of a script moved: the history and, when it entered another handler, the message path follow */
	void caretMoved(ScriptArea area){
		if(area!=selectedArea()) return;
		navigation.seen(area);
		Object sel = handlerPopup==null ? null : handlerPopup.getSelectedItem();
		String now = sel==null ? null : sel.toString();
		if(now==null ? caretHandler!=null : !now.equals(caretHandler)){
			caretHandler = now;
			pathPanel.scheduleUpdate();
		}
	}

	/** A script was saved or its handlers changed: the list, the path and the tab titles follow */
	void scriptsChanged(boolean saved){
		if(saved) browser.refresh();
		else browser.scriptEdited(selectedArea());
		pathPanel.scheduleUpdate();
		refreshTabHeaders();
	}

	/** リファレンスで引く語: 選択中の短い文字列、またはキャレットのある(直前の)単語 */
	static String lookupWord(ScriptArea area){
		if(area==null) return null;
		String sel = area.getSelectedText();
		if(sel!=null && !sel.isBlank() && sel.indexOf('\n')<0 && sel.length()<=40) return sel.strip();
		String text = area.getText();
		int caret = Math.min(area.getCaretPosition(), text.length());
		int start = caret, end = caret;
		while(start>0 && Character.isLetterOrDigit(text.charAt(start-1))) start--;
		while(end<text.length() && Character.isLetterOrDigit(text.charAt(end))) end++;
		return start<end ? text.substring(start, end) : null;
	}

	/** Find in Stack: the script list in Search mode, unfolded, its field focused */
	void showFindInStack(){
		if(!browser.isVisible()) setBrowserVisible(true);
		browser.focusSearch(FindStr);
	}

	/** スタック内検索の1件: オブジェクトのスクリプトの line 行目(0始まり)、column 文字目 */
	static class StackMatch {
		final OObject object;
		final int line;
		final int column;
		final int length;
		final String lineText;
		StackMatch(OObject object, int line, int column, int length, String lineText){
			this.object = object;
			this.line = line;
			this.column = column;
			this.length = length;
			this.lineText = lineText;
		}
	}

	/**
	 * スタック内のすべてのスクリプト(スタック、bg とその部品、カードとその部品)から文字列を探す。
	 * エディタで開いているスクリプトは保存前の内容を見る。
	 * 大文字小文字は caseSensitive=false なら区別しない(エディタの検索と同じ)。
	 */
	static ArrayList<StackMatch> findInStack(OStack st, String needle, boolean caseSensitive){
		ArrayList<StackMatch> matches = new ArrayList<StackMatch>();
		if(st==null || needle==null || needle.isEmpty()) return matches;
		for(OObject obj : scriptedObjects(st)){
			String[] lines = scriptLinesOf(obj);
			for(int i=0; i<lines.length; i++){
				String hay = caseSensitive ? lines[i] : lines[i].toLowerCase();
				String key = caseSensitive ? needle : needle.toLowerCase();
				int from = 0;
				while(true){
					int at = hay.indexOf(key, from);
					if(at<0) break;
					matches.add(new StackMatch(obj, i, at, needle.length(), lines[i]));
					from = at + Math.max(1, key.length());
				}
			}
		}
		return matches;
	}

	/** 検索対象のオブジェクトを、スタック → 各bgとその部品 → 各カードとその部品 の順に並べる */
	static ArrayList<OObject> scriptedObjects(OStack st){
		ArrayList<OObject> list = new ArrayList<OObject>();
		list.add(st);
		list.addAll(st.behaviors); //the stack's shared behaviors, under the stack
		for(OBackground bg : st.backgroundsInOrder()){
			list.add(bg);
			addParts(list, bg);
		}
		ArrayList<OCard> cards = new ArrayList<OCard>();
		for(int i=0; i<st.cardIdList.size(); i++){
			OCard cd = st.GetCardbyId(st.cardIdList.get(i));
			if(cd!=null && !cards.contains(cd)) cards.add(cd);
		}
		//cardIdListに無いカード(テスト等)も落とさない
		for(OCard cd : st.cdCacheList) if(!cards.contains(cd)) cards.add(cd);
		for(OCard cd : cards){
			list.add(cd);
			addParts(list, cd);
		}
		return list;
	}

	private static void addParts(ArrayList<OObject> list, OCardBase owner){
		//partsListの順(重なり順)ではなく、ボタン → フィールド → シェイプの番号順で並べる
		if(owner.btnList!=null) list.addAll(owner.btnList);
		if(owner.fldList!=null) list.addAll(owner.fldList);
		if(owner.shapeList!=null) list.addAll(owner.shapeList);
		//パネルのスクリプト
		if(owner.panelList!=null) for(OPanel p : owner.panelList) if(!p.getScriptText().trim().isEmpty()) list.add(p);
	}

	/** 検索結果に出す名前: 部品は「部品 of カード/bg」まで(the long name のようにスタックのパスは付けない) */
	static String matchObjectName(OObject obj){
		if(obj instanceof OCardBase || obj.parent==null) return obj.getShortName();
		return obj.getShortName()+" of "+obj.parent.getShortName();
	}

	/** オブジェクトのスクリプトの各行。エディタで開いていれば未保存の内容 */
	static String[] scriptLinesOf(OObject obj){
		ScriptArea area = areaFor(obj);
		if(area!=null && area.isEditable()) return area.getText().split("\n", -1);
		if(obj.scriptList==null) return new String[0];
		return obj.scriptList.toArray(new String[0]);
	}

	/** 見つかった箇所をエディタで開き、その文字列を選択する(preview: 一覧から選んだだけならプレビューのタブで) */
	static void showMatch(StackMatch m){
		showMatch(m, false, true);
	}

	static void showMatch(StackMatch m, boolean preview, boolean focus){
		if(m==null || PCARD.pc==null) return;
		ScriptEditor editor = PCARD.pc.stack==null ? null : PCARD.pc.stack.scriptEditor;
		if(editor!=null && areaFor(m.object)==selectedArea() && selectedArea()!=null) editor.navigation.leaving();
		ScriptArea area = openIn(PCARD.pc, m.object, -1, true, preview, focus);
		if(area==null) return;
		String[] lines = area.getText().split("\n", -1);
		if(m.line>=lines.length) return;
		int start = 0;
		for(int i=0; i<m.line; i++) start += lines[i].length()+1;
		int from = Math.min(start + m.column, area.getText().length());
		int to = Math.min(from + m.length, area.getText().length());
		area.setSelectionStart(from);
		area.setSelectionEnd(to);
		area.centerLine(m.line);
		//the list keeps the focus: the found text stays visible as selected
		if(!focus) area.getCaret().setSelectionVisible(true);
	}

	/** 見せて前に出すがアクティブにはしない(autoRequestFocus を切っている間の setVisible/toFront はキーウインドウを変えない) */
	void raiseQuietly(){
		boolean auto = isAutoRequestFocus();
		setAutoRequestFocus(false);
		try{
			setVisible(true);
			toFront();
		} finally {
			setAutoRequestFocus(auto);
		}
	}

	public static void openScriptEditor(Frame owner, OObject obj) {
		openScriptEditor(owner, obj, -1);
	}
	
	public static void openScriptEditor(Frame owner, OObject obj, int line) {
		SwingUtilities.invokeLater(() -> openScriptEditor1(owner, obj, line));
	}

	private static void openScriptEditor1(Frame owner, OObject obj, int line) {
		openScriptEditor1(owner, obj, line, true);
	}

	/** activate: false はエディタを前に出して見せるだけで、フォーカスは今のウインドウに残す */
	private static void openScriptEditor1(Frame owner, OObject obj, int line, boolean activate) {
		openIn(owner, obj, line, activate, false, activate);
	}

	/** The tab of an open script, or null */
	static JScrollPane tabOf(ScriptArea area){
		Component c = area==null ? null : SwingUtilities.getAncestorOfClass(JScrollPane.class, area);
		return c instanceof JScrollPane && tabPane!=null && tabPane.indexOfComponent(c)>=0 ? (JScrollPane)c : null;
	}

	/** The script shown in the preview tab (opened from the list and not edited or kept), or null */
	static ScriptArea previewArea(){
		for(ScriptArea a : openAreas()) if(a.preview) return a;
		return null;
	}

	/** Keeps a preview tab as a tab of its own (it was edited, double-clicked, or opened to stay) */
	static void pin(ScriptArea area){
		if(area==null || !area.preview) return;
		area.preview = false;
		refreshTabHeaders();
	}

	/**
	 * Opens obj's script in the editor (making the editor when there is none), at line (0-based, -1: where it was).
	 * preview: in the preview tab, which the next preview takes over unless the script was edited or kept meanwhile (so
	 * looking through the list does not leave a tab per script); a script already in a tab of its own stays there.
	 * activate: brings the editor to the front as the key window; focus: puts the insertion point in the script.
	 * The card is never changed: reading a script must not send openCard and the like.
	 */
	static ScriptArea openIn(Frame owner, OObject obj, int line, boolean activate, boolean preview, boolean focus) {
		if(obj==null || PCARD.pc==null || PCARD.pc.stack==null) return null;
		ArrayList<String> scriptList = obj.scriptList==null ? new ArrayList<String>() : obj.scriptList;
		if(PCARD.pc.stack.scriptEditor == null) {
			PCARD.pc.stack.scriptEditor = new ScriptEditor(owner);
		}
		ScriptEditor editor = PCARD.pc.stack.scriptEditor;

		//2重オープンチェック
		for(int i=0; tabPane!=null && i<tabPane.getTabCount(); i++){
			if(!(tabPane.getComponentAt(i) instanceof JScrollPane)) continue;
			JScrollPane scrPane = (JScrollPane)tabPane.getComponentAt(i);
			if(scrPane.getViewport().getComponentCount()<1 || !(scrPane.getViewport().getComponent(0) instanceof ScriptArea)) continue;
			ScriptArea area = (ScriptArea)scrPane.getViewport().getComponent(0);
			if(area.compareObject(obj) && area.isEditable()==(obj.osaScript!=null)){
				//the scriptingLanguage changed since the tab was opened (AppleScript description ↔ HyperTalk): open it anew
				tabPane.remove(i);
				break;
			}
			if(area.compareObject(obj)==true){
				if(!preview) pin(area);
				if(line >= 0){
					//指定行にジャンプ
					String[] newAry = area.getText().split("\n");
					int selStart = 0;
					int selEnd = 0;
					for(int j=0; j<newAry.length; j++){
						if(line == j) {
							selEnd = selStart+newAry[j].length();
							break;
						}
						selStart += newAry[j].length()+1;
					}
					area.setSelectionStart(selStart);
					if(selEnd>0) area.setSelectionEnd(selEnd);
				}

				//先に正しいタブを選んでから見せることで、開き直したときに前回の
				//(今回開こうとしているのとは違う)スクリプトが一瞬表示されるのを防ぐ
				tabPane.setSelectedIndex(i);
				tabPane.setVisible(true);
				scrPane.setVisible(true);
				area.setVisible(true);
				show(editor, area, activate, focus);
				return area;
			}
		}

		//the preview tab is taken over when its script was not changed
		int insertAt = -1;
		if(preview){
			ScriptArea old = previewArea();
			JScrollPane oldTab = tabOf(old);
			if(old!=null && old.saved && oldTab!=null){
				insertAt = tabPane.indexOfComponent(oldTab);
				tabPane.remove(insertAt);
			}
			else if(old!=null) pin(old);
		}

		JScrollPane scrollpane = new JScrollPane();
		scrollpane.setName("JScrollPane");
		scrollpane.setPreferredSize(new Dimension(640, 480));
		scrollpane.getVerticalScrollBar().setValue(0);
		scrollpane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
		scrollpane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		scrollpane.setBorder(BorderFactory.createEmptyBorder());

		String text = "";
		for(int i=0; i<scriptList.size(); i++){
			text += scriptList.get(i);
			if(i<scriptList.size()-1) text += "\n";
		}
		//a compiled AppleScript (OSA) object script cannot be shown or edited: a read-only description instead (OsaScript)
		boolean osa = obj.osaScript!=null;
		if(osa) text = OsaScript.placeholder(obj);
		else if((obj.objectType.equals("button") || obj.objectType.equals("shape")) && text.length()==0){
			text = "on mouseUp\n  \nend mouseUp";
			line = 1;
		}

		//area
		ScriptArea area = new ScriptArea(editor, text);
		//an unsaved edit left by a crash comes back (unsaved): it is the one draft of this script
		ScriptHistory.Draft draft = osa ? null : editor.history().takeDraft(ScriptHistory.keyOf(obj));
		if(draft!=null && !draft.text.equals(text)){
			area.restoredDraft = true;
			preview = false;
		}
		area.preview = preview;
		area.checkIndentCall(true);
		area.setObject(obj);
		if(osa) area.setEditable(false);
		area.setMargin(new Insets(2,area.markerMargin(),2,2));
		area.getPreferredSize();
		area.setOpaque(false);
		area.setCaretPosition(0);
		scrollpane.setViewportView(area);

		if(insertAt>=0 && insertAt<=tabPane.getTabCount()) tabPane.insertTab(ScriptIndex.label(obj), null, scrollpane, null, insertAt);
		else tabPane.addTab(ScriptIndex.label(obj), scrollpane);
		tabPane.setTabComponentAt(tabPane.indexOfComponent(scrollpane), new TabHeader(scrollpane));
		refreshTabHeaders();

		if(line >= 0){
			//指定行にジャンプ
			String[] newAry = area.getText().split("\n");
			int selStart = 0;
			int selEnd = 0;
			for(int j=0; j<newAry.length; j++){
				if(line == j) {
					int spacing = 0;
					while(spacing<newAry[j].length() && (newAry[j].charAt(spacing)==' ' || newAry[j].charAt(spacing)=='　')) spacing++;
					selStart += spacing;
					selEnd = selStart+newAry[j].length()-spacing;
					break;
				}
				selStart += newAry[j].length()+1;
			}
			area.setSelectionStart(selStart);
			if(selEnd>0) area.setSelectionEnd(selEnd);
		}

		//先に新しいタブを選んでから見せることで、開き直したときに前回の
		//(今回開こうとしているのとは違う)スクリプトが一瞬表示されるのを防ぐ
		try{
			tabPane.setSelectedComponent(scrollpane);
		} catch(Exception e){
			System.out.println("Error: tabPane.setSelectedComponent(scrollpane);");
		}
		//addTab時点ではまだScriptAreaが無かったのでここで作り直す
		editor.refreshHandlerPopup();
		editor.jumpBar.update(area);
		if(area.restoredDraft){
			area.replaceAllText(draft.text);
			area.setCaretPosition(0);
		}
		show(editor, area, activate, focus);
		watchObjects();
		if(!editor.draftsRestored && !unparking) editor.restoreDrafts(owner, area);
		return area;
	}

	private static void show(ScriptEditor editor, ScriptArea area, boolean activate, boolean focus){
		if(!activate){
			editor.raiseQuietly();
			return;
		}
		if(GIde.showHosted(editor)){ if(focus) area.requestFocus(); return; } //a tab of the IDE
		if(!editor.isVisible() || !editor.isActive()){
			editor.toFront();
			try{
				editor.setVisible(true);
			} catch(Exception e){
				System.out.println("Error: PCARD.pc.stack.scriptEditor.setVisible(true);");
				SwingUtilities.invokeLater(() -> editor.setVisible(true));
			}
		}
		if(focus) area.requestFocus();
	}

	/** Answers the question asked when a stack with unsaved scripts is left (tests): 0 Save, 1 Don't Save, 2 Cancel. */
	static java.util.function.IntSupplier leaveAlertForTest = null;

	/**
	 * The stack on show is about to be left or closed, and then written: each unsaved script in its editor is saved or
	 * dropped as the user says, so what is saved goes to disk with the stack. Only the frontmost stack is live (HyperCard
	 * 2.x model, GStackWindow), so the editor cannot stay open with the stack left: it closes in stackClosed. Called on the
	 * script or quit thread (GDialog blocks it). false: Cancel, the stack stays.
	 */
	static boolean stackLeaving(OStack stack){
		ScriptEditor editor = stack==null ? null : stack.scriptEditor;
		if(editor==null) return true;
		ArrayList<ScriptArea> unsaved = new ArrayList<ScriptArea>();
		onEDT(() -> { for(ScriptArea area : openAreas(editor.tabs)) if(!area.saved && area.isEditable()) unsaved.add(area); });
		for(ScriptArea area : unsaved){
			int answer;
			if(leaveAlertForTest!=null) answer = leaveAlertForTest.getAsInt();
			else{
				onEDT(() -> {
					Component tab = SwingUtilities.getAncestorOfClass(JScrollPane.class, area);
					if(tab!=null && editor.tabs.indexOfComponent(tab)>=0) editor.tabs.setSelectedComponent(tab);
					editor.setVisible(true);
					editor.toFront();
				});
				String cancel = PCARD.pc.intl.getDialogText("Cancel");
				String dontSave = PCARD.pc.intl.getDialogText("Don't Save");
				String save = PCARD.pc.intl.getDialogText("Save");
				String name = area.object==null ? "" : area.object.getShortName();
				new GDialog(null, PCARD.pc.intl.getDialogText("Save changes to the script of “%1” before closing?").replace("%1", name),
						null, cancel, dontSave, save);
				answer = GDialog.clicked.equals(save) ? 0 : GDialog.clicked.equals(dontSave) ? 1 : 2;
			}
			if(answer==2) return false;
			boolean[] kept = {true};
			if(answer==0) onEDT(() -> kept[0] = saveScript(area));
			if(!kept[0]) return false;
		}
		return true;
	}

	/** The stack is closed or left: its editor goes, its tabs show objects of that stack (OStack.clean). */
	static void stackClosed(OStack stack){
		ScriptEditor editor = stack==null ? null : stack.scriptEditor;
		if(editor==null) return;
		Runnable close = () -> {
			if(tabPane==editor.tabs) tabPane = null;
			if(editor.historyWindow!=null) editor.historyWindow.dispose();
			editor.dispose();
			//what was not saved was dropped when the stack was left (Don't Save): it is no draft to bring back
			editor.draftsChanged(true);
		};
		if(SwingUtilities.isEventDispatchThread()) close.run();
		else SwingUtilities.invokeLater(close);
	}

	//---------------------------------------------------------------- a stack left for a window of its own

	/** The script tabs of a stack left for a window of its own (GStackWindow): they come back with it (StackParking). */
	static final class Parked {
		final ScriptHistory history;
		final ArrayList<String> keys = new ArrayList<String>();
		final ArrayList<Boolean> previews = new ArrayList<Boolean>();
		final ArrayList<Integer> carets = new ArrayList<Integer>();
		/** The keys of the tabs that had unsaved changes: drafts of the history until the stack comes back */
		final ArrayList<String> unsaved = new ArrayList<String>();
		String selected;
		/** The editor was open (a window, or tabs of the IDE): it opens again */
		boolean shown;
		Parked(ScriptHistory history){ this.history = history; }
	}

	/** Set while parked tabs are opened again: the drafts are this session's, not left by a crash (no restore, no notice) */
	private static boolean unparking;

	/**
	 * The stack is left for a window of its own, as HyperCard 2.x keeps a stack's script windows when another stack's window
	 * comes to the front: nothing is asked. Its tabs are noted and its unsaved scripts become drafts of its history (on disk
	 * too, so a crash keeps them); its editor then goes with the stack (stackClosed), and {@link #unpark} opens the same tabs
	 * with the same text when the stack comes back. Null: no editor.
	 */
	static Parked park(OStack stack){
		ScriptEditor editor = stack==null ? null : stack.scriptEditor;
		if(editor==null) return null;
		Parked[] out = new Parked[1];
		onEDT(() -> {
			if(editor.draftTimer!=null) editor.draftTimer.stop();
			Parked p = new Parked(editor.history());
			ScriptArea selected = null;
			Component front = editor.tabs.getSelectedComponent();
			if(front instanceof JScrollPane && ((JScrollPane)front).getViewport().getView() instanceof ScriptArea) selected = (ScriptArea)((JScrollPane)front).getViewport().getView();
			long now = System.currentTimeMillis();
			for(ScriptArea area : openAreas(editor.tabs)){
				if(area.object==null) continue;
				String key = ScriptHistory.keyOf(area.object);
				p.keys.add(key);
				p.previews.add(area.preview);
				p.carets.add(area.getCaretPosition());
				if(area==selected) p.selected = key;
				if(!area.saved && area.isEditable()){
					String base = area.savedText==null ? ScriptHistory.savedText(area.object) : area.savedText;
					p.history.keepDraft(new ScriptHistory.Draft(key, ScriptHistory.labelOf(area.object), base, area.getText(), now));
					p.unsaved.add(key);
					area.saved = true; //kept as a draft: the editor going with the stack asks nothing and drops nothing
				}
			}
			p.shown = editor.isOpen() || GIde.isRemembered(editor);
			p.history.flushPending();
			out[0] = p.keys.isEmpty() ? null : p;
		});
		return out[0];
	}

	/** The stack is back on show ({@code stack} is it, read again): its parked tabs open, the unsaved ones with their text. */
	static void unpark(OStack stack, Parked p){
		if(p==null || stack==null) return;
		Runnable r = () -> {
			if(PCARD.pc==null || PCARD.pc.stack!=stack) return; //gone on to another stack meanwhile: the drafts stay drafts
			if(!p.shown){ //the editor was closed: the drafts come back when it opens (restoreDrafts)
				return;
			}
			ScriptArea selected = null;
			unparking = true;
			try{
				for(int i=0; i<p.keys.size(); i++){
					OObject obj = ScriptHistory.find(stack, p.keys.get(i));
					if(obj==null) continue;
					ScriptArea area = openIn(PCARD.pc, obj, -1, false, p.previews.get(i), false);
					if(area==null) continue;
					area.restoredDraft = false; //this session's draft, not one from a crash
					int caret = Math.min(p.carets.get(i), area.getDocument().getLength());
					area.setCaretPosition(Math.max(0, caret));
					if(p.keys.get(i).equals(p.selected)) selected = area;
				}
			}finally{
				unparking = false;
			}
			ScriptEditor editor = stack.scriptEditor;
			if(editor==null) return;
			if(selected!=null){
				JScrollPane tab = tabOf(selected);
				if(tab!=null) editor.tabs.setSelectedComponent(tab);
				if(GIde.isHosted(editor)) GIde.showHosted(editor);
			}
			editor.restoreDrafts(PCARD.pc, null); //drafts of a crash, if any, as when the editor first opens
		};
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
	}

	/** The scripts of a parked stack with changes not saved (the drafts kept for it). */
	static int unsavedCount(Parked p){
		if(p==null) return 0;
		int n = 0;
		for(String key : p.unsaved) if(p.history.hasPending(key)) n++;
		return n;
	}

	/** The stack was not left after all (the other stack could not be opened): its tabs are unsaved again, not drafts. */
	static void cancelPark(OStack stack, Parked p){
		if(p==null || stack==null || stack.scriptEditor==null) return;
		ScriptEditor editor = stack.scriptEditor;
		onEDT(() -> {
			for(ScriptArea area : openAreas(editor.tabs)){
				if(area.object==null || !p.unsaved.contains(ScriptHistory.keyOf(area.object))) continue;
				p.history.dropPending(ScriptHistory.keyOf(area.object));
				area.syncSavedState();
			}
			editor.draftsChanged(true);
		});
	}

	private static void onEDT(Runnable r){
		if(SwingUtilities.isEventDispatchThread()){ r.run(); return; }
		try{ SwingUtilities.invokeAndWait(r); }
		catch(InterruptedException e){ Thread.currentThread().interrupt(); }
		catch(java.lang.reflect.InvocationTargetException e){ e.getCause().printStackTrace(); }
	}

	/** The sizes in Navigate > Text Size, and the bounds of Larger/Smaller Text and the ⌘-wheel. */
	static final int[] TEXT_SIZES = {9, 10, 11, 12, 13, 14, 16, 18, 20, 24, 28, 32};
	static final int MIN_TEXT_SIZE = 8, MAX_TEXT_SIZE = 48, DEFAULT_TEXT_SIZE = 12;

	/** At start-up: the script text size the user chose last time. */
	static void loadTextSize(){
		try{
			java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("HyperZebra/ScriptEditor");
			int v = p.getInt("textSize", 0);
			if(v>=MIN_TEXT_SIZE && v<=MAX_TEXT_SIZE) PCARD.scriptFontSize = v;
		}catch(RuntimeException e){}
	}

	/** The user chose a script text size (Text Size menu, ⌘-wheel): every open script shows it, and it is kept. */
	static void setTextSize(int size){
		size = Math.max(MIN_TEXT_SIZE, Math.min(MAX_TEXT_SIZE, size));
		PCARD.scriptFontSize = size;
		if(ScriptWorkspace.usePrefs){
			try{ java.util.prefs.Preferences.userRoot().node("HyperZebra/ScriptEditor").putInt("textSize", size); }catch(RuntimeException e){}
		}
		applyTextSize();
	}

	/** Every open script at PCARD.scriptFontSize (the scriptTextSize property set by a script too). */
	static void applyTextSize(){
		Runnable r = () -> { for(ScriptArea a : openAreas()) a.applyTextSize(); };
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
	}

	/** The open scripts checked again (a stack was exported for Godot: its lines that do not run there are marked now) */
	static void recheckAll(){
		Runnable r = () -> { for(ScriptArea a : openAreas()) a.scheduleCheckWords(); };
		if(SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
	}

	/** 開いている全タブのScriptArea */
	static ArrayList<ScriptArea> openAreas(){
		return openAreas(tabPane);
	}

	static ArrayList<ScriptArea> openAreas(JTabbedPane tabPane){
		ArrayList<ScriptArea> areas = new ArrayList<ScriptArea>();
		if(tabPane == null) return areas;
		for(int i=0; i<tabPane.getTabCount(); i++){
			if(!(tabPane.getComponentAt(i) instanceof JScrollPane)) continue;
			JViewport vp = ((JScrollPane)tabPane.getComponentAt(i)).getViewport();
			if(vp.getComponentCount()<1) continue;
			if(vp.getComponent(0) instanceof ScriptArea) areas.add((ScriptArea)vp.getComponent(0));
		}
		return areas;
	}

	static ScriptArea areaFor(OObject obj){
		for(ScriptArea area : openAreas()){
			if(area.compareObject(obj)) return area;
		}
		return null;
	}

	/**
	 * デバッガが文で止まった(またはトレース中に通過した)ときに、その行をエディタで示す。
	 * スクリプトスレッドから呼ばれるのでEDTに回す。
	 */
	static void showDebugLine(OObject obj, int line, boolean error){
		if(PCARD.pc==null || obj==null) return;
		SwingUtilities.invokeLater(new Runnable() {
			public void run() {
				for(ScriptArea area : openAreas()){
					if(area.debugLine>=0 && !area.compareObject(obj)) area.setDebugLine(-1, false);
				}
				ScriptArea area = areaFor(obj);
				ScriptEditor editor = PCARD.pc.stack==null ? null : PCARD.pc.stack.scriptEditor;
				if(area==null || editor==null || !editor.isOpen()){
					openScriptEditor1(PCARD.pc, obj, line);
					area = areaFor(obj);
				}
				else{
					//すでに開いているならタブと行を合わせるだけ(トレース中に毎文呼ばれるので軽くする)
					Component tab = SwingUtilities.getAncestorOfClass(JScrollPane.class, area);
					if(tab!=null && tabPane.getSelectedComponent()!=tab) tabPane.setSelectedComponent(tab);
					area.selectLine(line);
				}
				if(area!=null) area.setDebugLine(line, error);
				//HyperCard's debugger keys (Command-S Step, -I Step Into, -T Trace Into, -G Go, -A Abort) while it has the script
				//(not when Go came before this line was shown)
				if(ScriptDebugger.hasScript()) debuggerKeys(true);
			}
		});
	}

	/** A line of the object's script gave a warning while it ran (TalkWarnings): an open editor marks it at once */
	static void showRuntimeWarnings(OObject obj){
		if(obj==null) return;
		SwingUtilities.invokeLater(() -> {
			ScriptArea area = areaFor(obj);
			if(area!=null) area.refreshRunWarnings();
		});
	}

	/**
	 * 実行時エラーを、そのスクリプトを次に開いたときにも残る赤い行として表示する。
	 * エディタがすでに開いている場合だけ即時更新し、エラーダイアログの前面を奪わない。
	 */
	static void showRuntimeError(OObject obj){
		if(obj==null) return;
		SwingUtilities.invokeLater(new Runnable() {
			public void run() {
				ScriptArea area = areaFor(obj);
				if(area!=null) area.setRuntimeError(obj.lastErrorLine, obj.lastErrorMessage);
			}
		});
	}

	/** デバッガの現在行表示を消す */
	static void clearDebugLine(){
		if(PCARD.pc==null) return;
		SwingUtilities.invokeLater(new Runnable() {
			public void run() {
				for(ScriptArea area : openAreas()){
					if(area.debugLine>=0) area.setDebugLine(-1, false);
				}
				debuggerKeys(false);
			}
		});
	}

	static void maybeExit() {
		for(int i=0; i<tabPane.getTabCount(); i++){
			if(!(tabPane.getComponentAt(i) instanceof JScrollPane)){
				continue;
			}
			JScrollPane scrPane = (JScrollPane)tabPane.getComponentAt(i);
			if(scrPane.getViewport().getComponentCount()==0) return;
			ScriptArea area = (ScriptArea)scrPane.getViewport().getComponent(0);
			if(false == saveAlert(area)){
				return;//クローズキャンセル
			}
		}
		PCARD.pc.stack.scriptEditor.setVisible(false);
		//PCARD.pc.stack.scriptEditor.dispose();
		//PCARD.pc.stack.scriptEditor = null;
	}

	/** タブを1つ閉じる。未保存なら確認し、キャンセルされたら何もしない。最後のタブならウィンドウごと閉じる */
	static void closeTab(Component tabComponent){
		if(tabPane == null || tabComponent == null) return;
		int index = tabPane.indexOfComponent(tabComponent);
		if(index < 0) return;
		ScriptArea area = null;
		if(tabComponent instanceof JScrollPane){
			JViewport vp = ((JScrollPane)tabComponent).getViewport();
			if(vp.getComponentCount() > 0) area = (ScriptArea)vp.getComponent(0);
		}
		if(false == saveAlert(area)){
			return;//クローズキャンセル
		}
		tabPane.removeTabAt(index);
		if(area!=null && area.parent!=null) area.parent.draftsChanged(true);
		if(0 == tabPane.getTabCount()){
			maybeExit();
		} else {
			refreshTabHeaders();
			Component sel = tabPane.getSelectedComponent();
			if(sel instanceof JScrollPane){
				JViewport vp = ((JScrollPane)sel).getViewport();
				if(vp.getComponentCount() > 0) vp.getComponent(0).requestFocus();
			}
		}
	}

	/** 複数タブが開いているときだけ各タブに閉じるボタンを出す */
	static void refreshTabHeaders(){
		if(tabPane == null) return;
		boolean showClose = tabPane.getTabCount() > 1;
		//the title: the object; when two open scripts have the same one, its owner too (Button “OK” ‹ Card “Q”)
		HashMap<String,Integer> same = new HashMap<String,Integer>();
		ArrayList<ScriptArea> areas = new ArrayList<ScriptArea>();
		for(int i=0; i<tabPane.getTabCount(); i++){
			ScriptArea a = areaAt(i);
			areas.add(a);
			if(a!=null && a.object!=null) same.merge(ScriptIndex.label(a.object), 1, Integer::sum);
		}
		for(int i=0; i<tabPane.getTabCount(); i++){
			ScriptArea a = areas.get(i);
			if(a!=null && a.object!=null){
				String title = ScriptIndex.label(a.object);
				OObject own = ScriptIndex.owner(a.object);
				if(same.getOrDefault(title, 0)>1 && own!=null && !(own instanceof OStack)) title += "  ‹ "+ScriptIndex.label(own);
				if(!title.equals(tabPane.getTitleAt(i))) tabPane.setTitleAt(i, title);
				StringBuilder path = new StringBuilder();
				for(OObject o : ScriptIndex.ownerChain(a.object)){
					if(path.length()>0) path.append("  ›  ");
					path.append(o instanceof OStack ? o.name : ScriptIndex.label(o));
				}
				if(a.preview) path.append("  —  ").append(International.t("Preview: edit it or double-click the tab to keep it"));
				tabPane.setToolTipTextAt(i, path.toString());
			}
			Component h = tabPane.getTabComponentAt(i);
			if(h instanceof TabHeader){
				((TabHeader)h).setCloseVisible(showClose);
				((TabHeader)h).setState(a!=null && a.preview, a!=null && !a.saved);
			}
		}
	}

	/** The script of the i-th tab, or null */
	static ScriptArea areaAt(int i){
		if(tabPane==null || i<0 || i>=tabPane.getTabCount() || !(tabPane.getComponentAt(i) instanceof JScrollPane)) return null;
		JViewport vp = ((JScrollPane)tabPane.getComponentAt(i)).getViewport();
		return vp.getComponentCount()>0 && vp.getComponent(0) instanceof ScriptArea ? (ScriptArea)vp.getComponent(0) : null;
	}

	/** タブ見出し: タイトル + 閉じるボタン */
	static class TabHeader extends JPanel {
		private static final long serialVersionUID = 1L;
		private final JButton closeButton;

		TabHeader(final Component tabComponent){
			super(new FlowLayout(FlowLayout.LEFT, 0, 0));
			setOpaque(false);

			//タイトルは常にJTabbedPane側のものを表示する(setTitleAtに追従)
			JLabel label = new JLabel() {
				private static final long serialVersionUID = 1L;
				@Override
				public String getText() {
					if(tabPane == null) return "";
					int i = tabPane.indexOfComponent(tabComponent);
					return i >= 0 ? tabPane.getTitleAt(i) : "";
				}
			};
			label.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
			this.label = label;
			unsavedMark = new JLabel("●");
			unsavedMark.setForeground(new Color(40, 90, 190));
			unsavedMark.setFont(label.getFont().deriveFont(9f));
			unsavedMark.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 4));
			unsavedMark.setVisible(false);
			add(unsavedMark);
			add(label);

			//L&Fのボタン余白で"×"が"…"に省略されるので、文字ではなく自前で描く
			closeButton = new JButton() {
				private static final long serialVersionUID = 1L;
				private boolean hover = false;
				{
					addMouseListener(new MouseAdapter() {
						@Override
						public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
						@Override
						public void mouseExited(MouseEvent e) { hover = false; repaint(); }
					});
				}
				@Override
				protected void paintComponent(Graphics g) {
					Graphics2D g2 = (Graphics2D)g.create();
					g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
					int w = getWidth(), h = getHeight();
					if(hover){
						g2.setColor(new Color(0, 0, 0, 40));
						g2.fillRoundRect(1, 1, w-2, h-2, 6, 6);
					}
					g2.setColor(hover ? Color.BLACK : Color.DARK_GRAY);
					g2.setStroke(new BasicStroke(1.5f));
					int m = 5;
					g2.drawLine(m, m, w-m-1, h-m-1);
					g2.drawLine(w-m-1, m, m, h-m-1);
					g2.dispose();
				}
			};
			closeButton.setToolTipText(PCARD.pc.intl.getText("Close"));
			closeButton.setPreferredSize(new Dimension(16, 16));
			closeButton.setFocusable(false);
			closeButton.setBorderPainted(false);
			closeButton.setContentAreaFilled(false);
			closeButton.setOpaque(false);
			closeButton.addActionListener(new ActionListener() {
				public void actionPerformed(ActionEvent e) {
					closeTab(tabComponent);
				}
			});
			add(closeButton);

			//見出しをクリックしたらそのタブを選択する(ボタン以外の部分)
			MouseAdapter selectOnClick = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int i = tabPane.indexOfComponent(tabComponent);
					if(i >= 0) tabPane.setSelectedIndex(i);
				}
			};
			addMouseListener(selectOnClick);
			label.addMouseListener(selectOnClick);
			//double-click: keep a preview tab
			MouseAdapter keepOnDoubleClick = new MouseAdapter() {
				@Override
				public void mouseClicked(MouseEvent e) {
					if(e.getClickCount()==2 && tabComponent instanceof JScrollPane){
						JViewport vp = ((JScrollPane)tabComponent).getViewport();
						if(vp.getComponentCount()>0 && vp.getComponent(0) instanceof ScriptArea) pin((ScriptArea)vp.getComponent(0));
					}
				}
			};
			addMouseListener(keepOnDoubleClick);
			label.addMouseListener(keepOnDoubleClick);
		}

		private final JLabel label;
		private final JLabel unsavedMark;

		/** A preview tab has its title in italics; an unsaved script a dot before it */
		void setState(boolean preview, boolean unsaved){
			Font f = label.getFont().deriveFont(preview ? Font.ITALIC : Font.PLAIN);
			if(!f.equals(label.getFont())) label.setFont(f);
			label.setForeground(preview ? new Color(90, 90, 90) : UIManager.getColor("Label.foreground"));
			if(unsavedMark.isVisible()!=unsaved){ unsavedMark.setVisible(unsaved); revalidate(); }
			repaint();
		}

		void setCloseVisible(boolean visible){
			closeButton.setVisible(visible);
			revalidate();
			repaint();
		}
	}

	static boolean saveAlert(ScriptArea area){
		if(area == null || area.saved) {
			return true;
		}
		java.awt.Toolkit.getDefaultToolkit().beep();
		Object[] options = { PCARD.pc.intl.getDialogText("Save"),
				PCARD.pc.intl.getDialogText("Discard"),
				PCARD.pc.intl.getDialogText("Cancel") };
		int retValue = JOptionPane.showOptionDialog(PCARD.pc.stack.scriptEditor,
				PCARD.pc.intl.getDialogText("Script is not saved."),
				PCARD.pc.intl.getDialogText("Script Editor"),
				JOptionPane.YES_NO_CANCEL_OPTION,
				JOptionPane.WARNING_MESSAGE, null, options, options[0]);
		if(retValue==JOptionPane.YES_OPTION) {
			//保存する
			return saveScript(area);
		}else if(retValue==JOptionPane.NO_OPTION) {
			//保存しない
		}else {
			//キャンセル、またはダイアログの閉じるボタン(CLOSED_OPTION): 編集に戻る
			return false;
		}
		return true;
	}
	
	/** Tests: answers the question whether a script set elsewhere is replaced (true) by the tab's */
	static java.util.function.BooleanSupplier replaceAlertForTest;
	/** Tests: takes the message that a script's object is gone, instead of the dialog */
	static java.util.function.Consumer<String> goneAlertForTest;

	/**
	 * The tab's text into its object. The object's script may have been changed elsewhere while it was edited here (set the
	 * script of…, an undo of the parts, another editor): the user says whether the tab's text takes its place. An object
	 * deleted meanwhile has no script to save into. false: it was not saved, the tab keeps its unsaved text.
	 */
	static boolean saveScript(ScriptArea area){
		//the read-only description of a compiled AppleScript object script is never a script to save
		if(!area.isEditable()) return true;
		if(area.object!=null && area.parent!=null && !inStack(area.parent.stack, area.object)){
			String gone = International.t("{0} is no longer in the stack, so its script cannot be saved.", ScriptIndex.label(area.object));
			if(goneAlertForTest!=null) goneAlertForTest.accept(gone);
			else JOptionPane.showMessageDialog(dialogOwner(area), gone, PCARD.pc.intl.getDialogText("Script Editor"), JOptionPane.WARNING_MESSAGE);
			return false;
		}
		area.gone = 0;
		if(area.saved && area.changedOutside()){ area.followObject(); return true; } //(nothing edited here: the new script stays)
		if(area.changedOutside() && !area.getText().equals(ScriptHistory.savedText(area.object))){
			boolean replace;
			if(replaceAlertForTest!=null) replace = replaceAlertForTest.getAsBoolean();
			else{
				Object[] options = { International.t("Replace"), International.t("Cancel") };
				replace = JOptionPane.showOptionDialog(dialogOwner(area),
						International.t("The script of {0} was changed elsewhere while you were editing it. Replace it with the text in the editor?", ScriptIndex.label(area.object)),
						PCARD.pc.intl.getDialogText("Script Editor"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[1])==0;
			}
			if(!replace) return false;
		}
		String allStr = "";
		try {
			allStr = area.getDocument().getText(0, area.getDocument().getLength());
		} catch (BadLocationException e) {
			e.printStackTrace();
		}
		
		/*OObject obj = null;
		//カード(bg)を開いているなら、メモリ上にあるオブジェクトの情報を書き換える
		if(area.ParentId==0 || area.compareParent(PCARD.pc.stack.curCard)){
			obj = area.getObject(PCARD.pc.stack.curCard);
		} else {
			obj = area.getObjectOtherCard();
		}*/
		OObject obj = area.object;
		
		if(obj != null){
			//the code this save replaces is kept (the editor's automatic history)
			ScriptHistory.recordSave(area.parent!=null ? area.parent.stack : PCARD.pc.stack, obj, ScriptHistory.savedText(obj), allStr);
			obj.setScript(allStr);
			OStack.userEdit();
			area.setRuntimeError(-1, null);
			area.refreshRunWarnings(); //(a new script has none yet)
			area.tookScript();
			area.savedScript();
			ScriptFolder.scriptSaved(obj); //a linked scripts folder gets the text (another editor sees it)
			DialogueFlowWindow.scriptSaved();
			RunningObjectsPane.scriptSaved(obj); //(playing in the IDE: a notice that the change counts from the next step)
			if(area.parent!=null){
				area.parent.scriptsChanged(true);
				area.parent.draftsChanged(true);
				if(area.parent.historyWindow!=null) area.parent.historyWindow.refresh();
			}
			return true;
		} else {
			System.out.println("スクリプトの保存に失敗しました");
			return false;
		}
	}

	private static Component dialogOwner(ScriptArea area){
		return area.parent!=null && area.parent.isShowing() ? area.parent : PCARD.pc;
	}

	//---------------------------------------------------------------- what happens to the objects of the open scripts elsewhere

	/** Whether the object is (still) in the stack. Kinds of parts not known here count as there. */
	static boolean inStack(OStack stack, OObject obj){
		if(stack==null || obj==null || obj instanceof OStack) return true;
		try{
			if(obj instanceof OBehavior) return stack.behaviors.contains(obj);
			if(obj instanceof OCard){
				if(stack.cdCacheList==null || stack.cdCacheList.contains(obj)) return true;
				return stack.cardIdList.contains(obj.id);
			}
			if(obj instanceof OBackground){
				if(stack.bgCacheList==null) return true;
				for(OBackground bg : stack.bgCacheList) if(bg==obj || bg.id==obj.id) return true;
				return false;
			}
			if(!(obj.parent instanceof OCardBase)) return true;
			OCardBase owner = (OCardBase)obj.parent;
			if(!inStack(stack, owner)) return false;
			if(!(obj instanceof OButton || obj instanceof OField || obj instanceof OShape || obj instanceof OPanel)) return true;
			return AuthoringUndo.attached(obj) || owner.btnList!=null && owner.btnList.contains(obj) || owner.fldList!=null && owner.fldList.contains(obj);
		}catch(RuntimeException e){ return true; } //(the lists are being changed by the script that runs)
	}

	private static Timer objectWatch;

	/** While scripts are open, twice a second (their objects can be changed by any script that runs, undone, deleted) */
	private static void watchObjects(){
		if(objectWatch==null) objectWatch = new Timer(500, e -> { if(openAreas().isEmpty()) objectWatch.stop(); else followObjects(); });
		if(!objectWatch.isRunning()) objectWatch.start();
	}

	/** Open scripts without unsaved edits show their object's script as it is now, and close when the object is deleted. */
	static void followObjects(){
		for(ScriptArea area : openAreas()){
			if(area.object==null || area.parent==null) continue;
			if(inStack(area.parent.stack, area.object)){ area.gone = 0; area.followObject(); }
			//seen twice: a part sent back or brought closer is out of the list for a moment
			else if(++area.gone>=2 && area.saved) dropTab(area);
		}
	}

	/** Takes a tab away without a question and without giving the focus to another script (its object was deleted). */
	private static void dropTab(ScriptArea area){
		JScrollPane tab = tabOf(area);
		if(tab==null) return;
		tabPane.remove(tab);
		if(tabPane.getTabCount()==0) area.parent.setVisible(false); else refreshTabHeaders();
	}
	
	
	/** HyperCard's Enter in a script: it is saved and its tab closed (HyperCard closed the script's window) */
	void saveAndClose(ScriptArea area){
		if(area==null) return;
		if(area.isEditable() && !area.saved && !saveScript(area)) return;
		JScrollPane tab = tabOf(area);
		if(tab!=null) closeTab(tab);
	}

	/** What File ▸ Print Script prints: the selected lines' text, or the whole script without a selection (HyperCard's) */
	static String printText(String script, int start, int end){
		if(script==null) return "";
		start = Math.max(0, Math.min(start, script.length()));
		end = Math.max(start, Math.min(end, script.length()));
		return end>start ? script.substring(start, end) : script;
	}

	/** File ▸ Print Script… (HyperCard's Command-P): the script (or its selection) in the script font, the object above it */
	static void printScript(ScriptArea area){
		if(area==null) return;
		JTextArea paper = new JTextArea(printText(area.getText(), area.getSelectionStart(), area.getSelectionEnd()));
		paper.setFont(new Font(PCARD.scriptFont, Font.PLAIN, Math.min(12, Math.max(9, PCARD.scriptFontSize))));
		paper.setTabSize(2);
		String title = area.object==null ? "" : ScriptIndex.label(area.object);
		try{
			paper.print(new java.text.MessageFormat("'"+title.replace("'", "''")+"'"), new java.text.MessageFormat("{0}"), true, null, null, true);
		}catch(java.awt.print.PrinterException | HeadlessException | SecurityException e){
			Toolkit.getDefaultToolkit().beep();
			if(area.parent!=null) area.parent.notice(International.t("Could not print: {0}", String.valueOf(e.getMessage())));
		}
	}

	/** This editor's menus (the items whose keys the debugger takes while it has a script) */
	SEMenu menu;

	/** The debugger has a script (true) or no longer (false): its Debug items take HyperCard's keys or give them back */
	static void debuggerKeys(boolean on){
		for(Frame f : Frame.getFrames()) if(f instanceof ScriptEditor && ((ScriptEditor)f).menu!=null) ((ScriptEditor)f).menu.setDebugging(on);
	}

	/** File ▸ Save All: every unsaved script of this editor, kept in the history as one save that can be taken back whole */
	void saveAll(){
		ArrayList<ScriptArea> unsaved = new ArrayList<ScriptArea>();
		for(ScriptArea area : openAreas(tabs)) if(!area.saved && area.isEditable()) unsaved.add(area);
		if(unsaved.isEmpty()){ Toolkit.getDefaultToolkit().beep(); return; }
		int done = 0;
		ScriptHistory.beginBatch();
		try{
			for(ScriptArea area : unsaved) if(saveScript(area)) done++;
		}finally{
			ScriptHistory.endBatch();
		}
		if(done>1) notice(International.t("Saved {0} scripts", done));
		if(historyWindow!=null) historyWindow.refresh();
	}

	//---------------------------------------------------------------- changes and history

	/** The Changes and History window, while it is open */
	ScriptHistoryWindow historyWindow;

	/** The Changes and History window for the selected script (it follows the tab) */
	void showHistory(){
		if(historyWindow==null || !historyWindow.isDisplayable()) historyWindow = new ScriptHistoryWindow(this);
		historyWindow.refresh();
		historyWindow.setVisible(true);
		historyWindow.toFront();
	}

	ScriptHistory history(){
		return ScriptHistory.of(stack);
	}

	/** A short message in the status bar (it goes after a while, or when the script shows an error) */
	void notice(String text){
		notice = text;
		noticeArea = selectedArea();
		if(noticeTimer==null){
			noticeTimer = new Timer(12000, e -> { notice = null; refreshStatus(selectedArea()); });
			noticeTimer.setRepeats(false);
		}
		noticeTimer.restart();
		refreshStatus(selectedArea());
	}
	private String notice;
	private ScriptArea noticeArea;
	private Timer noticeTimer;

	/** Unsaved edits are written as drafts a moment after typing stops, at once when a script is saved or closed */
	Timer draftTimer;

	void draftsChanged(boolean now){
		if(now){
			if(draftTimer!=null) draftTimer.stop();
			writeDrafts();
			return;
		}
		if(draftTimer==null){
			draftTimer = new Timer(1500, e -> writeDrafts());
			draftTimer.setRepeats(false);
		}
		draftTimer.restart();
	}

	/** The unsaved scripts of this editor go to the draft file (no file when there are none) */
	void writeDrafts(){
		if(stack==null) return;
		ArrayList<ScriptHistory.Draft> drafts = new ArrayList<ScriptHistory.Draft>();
		long now = System.currentTimeMillis();
		if(isDisplayable()){
			for(ScriptArea area : openAreas(tabs)){
				if(area.saved || !area.isEditable() || area.object==null) continue;
				String base = area.savedText==null ? ScriptHistory.savedText(area.object) : area.savedText;
				drafts.add(new ScriptHistory.Draft(ScriptHistory.keyOf(area.object), ScriptHistory.labelOf(area.object), base, area.getText(), now));
			}
		}
		history().writeDrafts(drafts);
	}

	/** Drafts were looked for in this editor (the first script it opened) */
	private boolean draftsRestored;

	/**
	 * Unsaved edits left by a crash come back the first time the editor opens a script of the stack: each in its tab,
	 * unsaved, to be saved as usual (or not). A draft whose object is gone, or that is the saved script, is dropped.
	 */
	void restoreDrafts(Frame owner, ScriptArea selected){
		if(draftsRestored) return;
		draftsRestored = true;
		ScriptHistory h = history();
		int restored = selected!=null && selected.restoredDraft ? 1 : 0;
		for(ScriptHistory.Draft d : h.pending()){
			OObject obj = ScriptHistory.find(stack, d.key);
			if(obj==null || obj.osaScript!=null || d.text.equals(ScriptHistory.savedText(obj))){ h.dropPending(d.key); continue; }
			ScriptArea area = openIn(owner, obj, -1, false, false, false);
			if(area!=null && area.restoredDraft) restored++;
		}
		if(selected!=null){
			JScrollPane tab = tabOf(selected);
			if(tab!=null) tabs.setSelectedComponent(tab);
		}
		if(restored>0) notice(International.t("Restored {0} unsaved script(s) from last time — save them to use them", restored));
		draftsChanged(true);
	}

	/** デバッグメニューは常にメニューバーにあるので、ここではエディタを用意するだけ */
	static void setTracemode(){
		if(PCARD.pc==null || PCARD.pc.stack==null) return;
		if(PCARD.pc.stack.scriptEditor == null){
			SwingUtilities.invokeLater(new Runnable() {
				public void run() {
					if(PCARD.pc.stack!=null && PCARD.pc.stack.scriptEditor == null){
						PCARD.pc.stack.scriptEditor = new ScriptEditor(PCARD.pc);
					}
				}
			});
		}
	}
}

class seListener implements DocumentListener
{
	ScriptArea area;
	
	seListener(ScriptArea inarea){
		super();
		area = inarea;
	}
	
	public void changedUpdate(DocumentEvent e) {
		area.documentChanged(e);
	}
	public void insertUpdate(DocumentEvent e) {
		String changeStr = area.getText().substring(e.getOffset(), e.getOffset()+e.getLength());
		if(changeStr.equals("\n")){
			area.checkIndentCall();
		}
		if(changeStr.contains("\t")){
			if(changeStr.equals("\t")) area.typedTab = e.getOffset();
			area.documentChanged(e);
			area.checkIndentCall();
			return;
		}
		area.documentChanged(e);
		area.scheduleCheckWords();
		area.handlersMayHaveChanged();
	}
	public void removeUpdate(DocumentEvent e) {
		area.documentChanged(e);
		area.scheduleCheckWords();
		area.handlersMayHaveChanged();
	}
}

class ScriptArea extends JTextPane {
	/**
	 * 
	 */
	private static final long serialVersionUID = 1L;
	OObject object;
	//
	boolean saved = true;
	//UndoManager undo = null;
	ScriptEditor parent = null;
	/** Shown in the preview tab: the next script opened from the list takes the tab over unless this one was edited */
	boolean preview;
	//String ParentType;
	//int ParentId;
	//String ObjType;
	//int ObjId;
	seListener seListener = null;
	private static final int COLORING_DELAY_MILLIS = 120;
	private static final Color COLOR_STRING = new Color(0, 0, 16);
	private static final Color COLOR_COMMENT = new Color(0, 96, 0);
	private static final Color COLOR_XCMD = new Color(64, 0, 128);
	private static final Color COLOR_COMMAND = new Color(64, 0, 32);
	private static final Color COLOR_FUNCTION = new Color(16, 0, 8);
	private static final Color COLOR_VARIABLE = new Color(0, 64, 128);
	private static final Color COLOR_OBJECT = new Color(16, 0, 0);
	private static final Color COLOR_DEFAULT = new Color(0, 0, 0);
	private static final Color COLOR_OTHER = new Color(16, 16, 16);
	private static final Color COLOR_IF = new Color(128, 32, 0);
	private static final Color COLOR_HANDLER = new Color(128, 0, 0);
	private static final Color COLOR_REPEAT = new Color(128, 64, 0);
	private static final Color COLOR_PROPERTY = new Color(0, 32, 0);
	private final Timer checkWordsTimer;
	private volatile int checkWordsGeneration;
	private boolean checkWordsRunning;
	private boolean checkWordsPending;
	/** 左余白(チェックポイント、エラー印、行番号用) */
	static final int MARKER_MARGIN = 58;
	private static final Color COLOR_DEBUG_LINE = new Color(255, 236, 128);
	private static final Color COLOR_ERROR_LINE = new Color(255, 190, 190);
	private static final Color COLOR_CHECKPOINT = new Color(200, 40, 40);
	private static final Color COLOR_GUTTER = new Color(244, 244, 244);
	private static final Color COLOR_GUTTER_TEXT = new Color(115, 115, 115);
	private static final Color COLOR_CURRENT_LINE = new Color(238, 244, 252);
	private static final Color COLOR_STATIC_ERROR_LINE = new Color(255, 235, 235);
	private static final Color COLOR_WARNING_LINE = new Color(255, 248, 214);
	private static final Color COLOR_WARNING_MARK = new Color(214, 150, 0);
	/** デバッガが止まっている行(-1なら無し) */
	int debugLine = -1;
	boolean debugError = false;
	/** 最後に実行時エラーになった行。デバッガの再開後も編集/保存まで残す */
	int errorLine = -1;
	String errorMessage;
	/** 入力中のスクリプトを実行せずに見つけた構文エラー。EDT上でのみ差し替える。 */
	final ArrayList<ScriptDiagnostic> diagnostics = new ArrayList<ScriptDiagnostic>();

	static class ScriptDiagnostic {
		final int line;
		/** 英語の文面({0}… に args を入れる前)。表示するときに訳す */
		final String template;
		final Object[] args;
		/** 英語の文面(並べ替えと重複の判定に使う) */
		final String english;
		/** 実行すれば必ずエラーになるものではない指摘(見つからないコマンド名、重複したハンドラ) */
		final boolean warning;
		/** a warning the line gave while it ran (TalkWarnings), not one found in the text; null for those */
		final TalkWarnings.Warning running;

		ScriptDiagnostic(int line, String template, boolean warning, Object... args){
			this.line = line;
			this.template = template;
			this.args = args;
			this.english = International.format(template, args);
			this.warning = warning;
			this.running = null;
		}

		ScriptDiagnostic(TalkWarnings.Warning w){
			this.line = w.line;
			this.template = w.template;
			this.args = w.args;
			this.english = w.english();
			this.warning = true;
			this.running = w;
		}

		/** 使用中の言語の文面: 初心者向けの説明(ErrorHelp)があればその「何が」、無ければエラーそのものの文 */
		String message(){
			if(running!=null){
				int n = running.count;
				return n>1 ? International.t("While running ({1} times): {0}", running.text(), n) : International.t("While running: {0}", running.text());
			}
			ErrorHelp.Help help = ErrorHelp.of(template, args);
			return help!=null ? help.what : International.t(template, args);
		}

		/** 直し方(ErrorHelp)。無ければ null */
		String fix(){
			if(running!=null) return null;
			ErrorHelp.Help help = ErrorHelp.of(template, args);
			return help==null ? null : help.fix;
		}

		/** 文面と、あれば次の行に直し方 */
		String messageWithFix(){
			String fix = fix();
			return fix==null ? message() : message()+"\n"+International.t("How to fix: {0}", fix);
		}
	}
	
	public ScriptArea(ScriptEditor se, String text) {
		super();
		parent = se;
		//undo = new UndoManager();
		undobuf.add(text);
		
		setFont(new Font(PCARD.scriptFont, 0, PCARD.scriptFontSize));
		//the IDE went dark or light (or the editor left it): the words are coloured again in the colours for it
		addPropertyChangeListener(IdeTheme.DARK, e -> { scheduleCheckWords(); repaint(); });

		StyleContext scontext = new StyleContext();
		DefaultStyledDocument doc = new DefaultStyledDocument(scontext);
		setDocument(doc);

	    try{
	    	//no attributes of its own: the lines take the default style's family and size, which follow the editor's font
	    	//(a copy of the style put 12 pt into every character, and Text Size changed only the line numbers)
	    	doc.insertString(0, text, null);
	    }catch (BadLocationException e){
	    	e.printStackTrace();
	    }
		savedText = getText();

		//getDocument().addUndoableEditListener(undo);
	    //getDocument().addUndoableEditListener(new UndoableEditListener() {
			//public void undoableEditHappened(UndoableEditEvent e) {
				//行われた編集(文字の追加や削除)をUndoManagerに登録
				/*if (checkThreadCnt==0) {
					sub.addEdit(e.getEdit());
					sub.end();
					undo.addEdit(sub);
					sub = new UndoManager();
					sub.setLimit(10000);
				}
				else{
					sub.addEdit(e.getEdit());
				}*/
				
				/*
				 * javax.swing.undoではまったのでメモ。
					例えば、文字列の置換のような削除、挿入という複数の処理を１回で元に戻したい場合は
					UndoManagerを入れ子にする。
					
					UndoManagerを２つ用意して、基本はサブに追加する。一塊の処理が終わったらend()を呼んでメインに追加する。
					
					void undoableEditHappened(UndoableEditEvent e) {
					　　sub.addEdit(e.getEdit());
					　　if (!compound) {
					　　　　sub.end();
					　　　　main.addEdit(sub);
					　　　　sub = new UndoManager();
					　　}
					}
				 */
			//}
		//});
		
		addFocusListener(new SAFocusListener());
		seListener = new seListener(this);
		getDocument().addDocumentListener(seListener);
		ScriptCompletionPopup.install(this);
		//HyperCard's keys in a script (after the completion list's, which takes Return and Enter while it is up)
		addKeyListener(new KeyAdapter(){
			@Override public void keyPressed(KeyEvent e){ hcKey(e); }
		});
		//キャレットの移動に合わせてハンドラポップアップの選択を追従させる
		addCaretListener(e -> {
			if(parent != null){
				parent.syncHandlerPopupToCaret(this);
				parent.refreshStatus(this);
				parent.caretMoved(this);
			}
			repaint();
		});
		checkWordsTimer = new Timer(COLORING_DELAY_MILLIS, e -> startCheckWordsThread());
		checkWordsTimer.setRepeats(false);

		//左余白のクリックでチェックポイントを設定/解除
		addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				if(e.getX() >= getMargin().left || !SwingUtilities.isLeftMouseButton(e)) return;
				int line = lineAtY(e.getY());
				if(line>=0){
					toggleCheckpoint(line);
					e.consume();
				}
			}

			//⌘-click (Ctrl-click elsewhere) on a handler name: Jump to Definition
			@Override
			public void mouseClicked(MouseEvent e) {
				boolean mac = System.getProperty("os.name").toLowerCase().startsWith("mac os x");
				if(!SwingUtilities.isLeftMouseButton(e) || e.getClickCount()!=1 || e.getX() < getMargin().left) return;
				if(!(mac ? e.isMetaDown() : e.isControlDown()) || e.isShiftDown() || e.isAltDown()) return;
				int pos = viewToModel2D(e.getPoint());
				if(pos<0) return;
				setCaretPosition(pos);
				if(parent!=null) parent.jumpToDefinition(ScriptArea.this);
				e.consume();
			}
		});
		//⌘ (Ctrl elsewhere) with the wheel or a two-finger swipe: the text larger or smaller (Text Size in the menu); without
		//it the wheel scrolls as always (the scroll pane gets the event)
		addMouseWheelListener(e -> {
			boolean mac = System.getProperty("os.name").toLowerCase().startsWith("mac os x");
			if(mac ? e.isMetaDown() : e.isControlDown()){
				wheelZoom += e.getPreciseWheelRotation();
				if(Math.abs(wheelZoom)>=1){
					ScriptEditor.setTextSize(PCARD.scriptFontSize+(wheelZoom<0 ? 1 : -1));
					wheelZoom = 0;
				}
				e.consume();
				return;
			}
			JScrollPane sp = (JScrollPane)SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
			if(sp!=null) sp.dispatchEvent(SwingUtilities.convertMouseEvent(this, e, sp));
		});
		//空文字でも登録しておくと、行番号上にマウスを置いたとき動的tooltipが呼ばれる
		setToolTipText("");
	}

	private double wheelZoom;

	/**
	 * HyperCard's keys in the script itself: Enter (the keypad's; fn-Return on a laptop) saves the script and closes it,
	 * Option-Return (Alt-Enter elsewhere) breaks a long line with ¬, the statement going on on the next line. (Tab, which
	 * formats the script, is the document listener's.) While the debugger has a script, its Command keys (Command-A Abort…)
	 * go to the Debug items before the text's own bindings. true when the key was one of them.
	 */
	boolean hcKey(KeyEvent e){
		if(e.isConsumed() || e.getID()!=KeyEvent.KEY_PRESSED) return false;
		//the debugger's keys first: the text's own Command-A (select all) would come before the menu bar's Abort
		if(parent!=null && parent.menu!=null && parent.menu.debugging){
			KeyStroke k = KeyStroke.getKeyStrokeForEvent(e);
			for(JMenuItem mi : parent.menu.debugItems()){
				if(mi.isEnabled() && k.equals(mi.getAccelerator())){
					e.consume();
					mi.doClick(0);
					return true;
				}
			}
		}
		if(e.getKeyCode()!=KeyEvent.VK_ENTER) return false;
		ScriptCompletionPopup p = ScriptCompletionPopup.of(this);
		if(p!=null && p.inputMethodBusy()) return false;
		int mods = e.getModifiersEx() & (InputEvent.SHIFT_DOWN_MASK | InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.ALT_DOWN_MASK);
		if(e.getKeyLocation()==KeyEvent.KEY_LOCATION_NUMPAD && mods==0){
			e.consume();
			if(parent!=null) parent.saveAndClose(this);
			return true;
		}
		if(mods==InputEvent.ALT_DOWN_MASK){
			e.consume();
			if(!isEditable()){ Toolkit.getDefaultToolkit().beep(); return true; }
			replaceSelection("¬\n");
			checkIndentCall();
			return true;
		}
		return false;
	}

	/** The gutter's width (checkpoints, error marks, line numbers) for the text's size: four-digit line numbers fit. */
	int markerMargin(){
		Font f = getFont();
		if(f==null || f.getSize2D()<=12f) return MARKER_MARGIN;
		FontMetrics fm = getFontMetrics(f.deriveFont(Math.max(10.0f, f.getSize2D()-1.0f)));
		return Math.max(MARKER_MARGIN, 28+9+fm.stringWidth("0000"));
	}

	/** The script text at PCARD.scriptFontSize (Text Size, the scriptTextSize property): the gutter grows with it. */
	void applyTextSize(){
		Font f = new Font(PCARD.scriptFont, 0, PCARD.scriptFontSize);
		if(f.equals(getFont())) return;
		setFont(f);
		Insets m = getMargin();
		setMargin(new Insets(m.top, markerMargin(), m.bottom, m.right));
		revalidate();
		repaint();
	}

	//---------------------------------------------------------------- ハンドラポップアップ

	/** ハンドラポップアップの1項目: 表示名と先頭行(0始まり) */
	static class HandlerEntry {
		final String label;
		final int line;
		HandlerEntry(String label, int line){
			this.label = label;
			this.line = line;
		}
		@Override
		public String toString(){ return label; }
	}
	/** A handler the script does not have yet, offered in the handler pop-up ("＋ on openCard"): chosen, it is written */
	static final class NewHandler extends HandlerEntry {
		final String message;
		NewHandler(String message){ super("＋ on "+message, -2); this.message = message; }
	}

	/** The messages an object of its kind usually has handlers for, the most used first */
	static String[] usualMessages(OObject o){
		if(o instanceof OStack) return new String[]{"openStack", "closeStack", "openCard", "keyDown"};
		if(o instanceof OBackground) return new String[]{"openBackground", "closeBackground", "openCard", "closeCard"};
		if(o instanceof OCard) return new String[]{"openCard", "closeCard", "mouseUp", "keyDown", "idle"};
		if(o instanceof OField) return new String[]{"openField", "closeField", "returnInField", "mouseUp"};
		if(o instanceof OButton || o instanceof OShape || o instanceof ONode3D || o instanceof OSprite)
			return new String[]{"mouseUp", "mouseDown", "mouseEnter", "mouseLeave"};
		return new String[0];
	}

	/** Writes "on message … end message" at the end of the script, the caret on its empty line (one step to undo) */
	void writeHandler(String message){
		if(!isEditable()) return;
		String text = getText();
		String before = text.isEmpty() ? "" : text.endsWith("\n\n") ? "" : text.endsWith("\n") ? "\n" : "\n\n";
		String handler = "on "+message+"\n  \nend "+message;
		try{
			int at = getDocument().getLength();
			getDocument().insertString(at, before+handler, null);
			int body = at+before.length()+("on "+message+"\n  ").length();
			setCaretPosition(body);
			scrollToTop(at+before.length(), true);
		}catch(javax.swing.text.BadLocationException e){ return; }
		requestFocusInWindow();
	}

	/**
	 * スクリプト中のハンドラ定義行(on xxx / function xxx)を出現順に列挙する。
	 * 行頭の空白(全角含む)は無視し、ハンドラ名の後ろ(引数やコメント)は落とす。
	 */
	static ArrayList<HandlerEntry> listHandlers(String script){
		ArrayList<HandlerEntry> handlers = new ArrayList<HandlerEntry>();
		if(script == null) return handlers;
		String[] lines = script.split("\n", -1);
		for(int i=0; i<lines.length; i++){
			String[] words = lines[i].strip().split("[ \t　]+");
			if(words.length < 2 || words[1].isEmpty()) continue;
			String keyword;
			if(words[0].equalsIgnoreCase("on")) keyword = "on";
			else if(words[0].equalsIgnoreCase("function")) keyword = "function";
			else continue;
			String name = words[1];
			int comment = name.indexOf("--");
			if(comment == 0) continue;
			if(comment > 0) name = name.substring(0, comment);
			handlers.add(new HandlerEntry(keyword+" "+name, i));
		}
		return handlers;
	}

	/** ハンドラの先頭行を選択し、その行ができるだけ表示範囲の上端に来るようにスクロールする */
	void jumpToHandler(int line){
		selectLine(line);
		scrollToTop(getSelectionStart(), true);
	}

	/** Scrolls so that the line at pos is at the top; a script just opened is laid out first (then it is tried once more) */
	private void scrollToTop(int pos, boolean again){
		try{
			java.awt.geom.Rectangle2D at = modelToView2D(pos);
			Rectangle visible = getVisibleRect();
			if(at == null || visible.height <= 0){
				if(again) SwingUtilities.invokeLater(() -> scrollToTop(pos, false));
				return;
			}
			Rectangle r = at.getBounds();
			//現在位置より下のハンドラは行を上端へ、上のハンドラは行から1画面分を見せる
			scrollRectToVisible(new Rectangle(0, r.y, 1, visible.height));
			scrollRectToVisible(new Rectangle(0, r.y, 1, r.height));
		}catch(BadLocationException e){
		}
	}

	/** Puts the insertion point at the start of a line (0-based) and shows that line */
	void goToLine(int line){
		javax.swing.text.Element root = getDocument().getDefaultRootElement();
		if(line<0 || root.getElementCount()==0) return;
		line = Math.min(line, root.getElementCount()-1);
		setCaretPosition(root.getElement(line).getStartOffset());
		centerLine(line);
	}

	/** Scrolls so that a line (0-based) is about a third down the visible part */
	void centerLine(int line){
		centerLine(line, true);
	}

	private void centerLine(int line, boolean again){
		Rectangle r = lineBounds(line);
		Rectangle visible = getVisibleRect();
		if(r==null || visible.height<=0){
			if(again) SwingUtilities.invokeLater(() -> centerLine(line, false));
			return;
		}
		if(r.y>=visible.y && r.y+r.height<=visible.y+visible.height) return;
		int y = Math.max(0, r.y-visible.height/3);
		scrollRectToVisible(new Rectangle(0, y, 1, visible.height));
	}

	/** 編集でハンドラの一覧が変わったかもしれないのでポップアップを更新してもらう */
	void handlersMayHaveChanged(){
		if(parent != null) parent.scheduleHandlerPopupRefresh(this);
	}

	//---------------------------------------------------------------- デバッガ表示

	void setDebugLine(int line, boolean error){
		debugLine = line;
		debugError = error;
		repaint();
	}

	void setRuntimeError(int line, String message){
		errorLine = line;
		errorMessage = message;
		if(parent!=null) parent.refreshStatus(this);
		repaint();
	}

	void setDiagnostics(ArrayList<ScriptDiagnostic> found){
		lintDiagnostics.clear();
		for(ScriptDiagnostic d : found) if(d.running==null) lintDiagnostics.add(d);
		refreshRunWarnings();
	}

	/** The marks found in the text, and the warnings the object's lines gave while they ran (TalkWarnings), after them */
	private final ArrayList<ScriptDiagnostic> lintDiagnostics = new ArrayList<ScriptDiagnostic>();

	/** diagnostics again from the text's marks and the object's warnings now */
	void refreshRunWarnings(){
		diagnostics.clear();
		diagnostics.addAll(lintDiagnostics);
		int lines = getDocument().getDefaultRootElement().getElementCount();
		for(TalkWarnings.Warning w : TalkWarnings.of(object)) if(w.line>=0 && w.line<lines) diagnostics.add(new ScriptDiagnostic(w));
		if(parent!=null) parent.refreshStatus(this);
		repaint();
	}

	/**
	 * Script ▸ Check Syntax (HyperCard's Command-K): the script is checked at once (not after a pause in typing, as the marks
	 * are); the first error's line is selected and shown with a beep, its text in the status bar, or the status bar says
	 * there is none. The first error, or null.
	 */
	ScriptDiagnostic checkSyntax(){
		ScriptLint.Names names = ScriptLint.namesFor(object);
		if(names!=null) names.godot = GodotExportMenu.marksLines(ScriptLint.stackOf(object));
		ArrayList<ScriptDiagnostic> found = analyzeScript(getText(), names);
		setDiagnostics(found);
		ScriptDiagnostic first = null;
		for(ScriptDiagnostic d : found) if(!d.warning){ first = d; break; }
		if(first!=null){
			selectLine(first.line);
			centerLine(first.line);
			Toolkit.getDefaultToolkit().beep();
		}
		else if(parent!=null) parent.notice(International.t("No syntax errors"));
		return first;
	}

	/** その行の指摘(エラーを警告より先に並べてあるので、あればエラー) */
	ScriptDiagnostic diagnosticAtLine(int line){
		for(ScriptDiagnostic diagnostic : diagnostics) if(diagnostic.line==line) return diagnostic;
		return null;
	}

	int errorCount(){
		int n = 0;
		for(ScriptDiagnostic diagnostic : diagnostics) if(!diagnostic.warning) n++;
		return n;
	}

	int nextDiagnosticLine(){
		if(diagnostics.isEmpty()) return -1;
		int line = caretLine();
		for(ScriptDiagnostic diagnostic : diagnostics) if(diagnostic.line>line) return diagnostic.line;
		return diagnostics.get(0).line;
	}

	@Override
	public String getToolTipText(MouseEvent e){
		if(errorLine>=0 && lineAtY(e.getY())==errorLine){
			return errorMessage==null || errorMessage.isEmpty() ? International.t("Script Error") : errorMessage;
		}
		int hoverLine = lineAtY(e.getY());
		if(diagnosticAtLine(hoverLine)!=null){
			StringBuilder text = new StringBuilder();
			for(ScriptDiagnostic diagnostic : diagnostics){
				if(diagnostic.line!=hoverLine) continue;
				if(text.length()>0) text.append('\n');
				text.append(diagnostic.running!=null ? diagnostic.message()
						: International.t(diagnostic.warning ? "Warning: {0}" : "Error: {0}", diagnostic.messageWithFix()));
			}
			return text.toString();
		}
		if(e.getX()<getMargin().left){
			return International.t("Click to toggle checkpoint");
		}
		return null;
	}

	/** y座標にある行番号(0始まり)。行が無ければ-1 */
	int lineAtY(int y){
		int pos = viewToModel2D(new Point(getMargin().left+1, y));
		if(pos<0) return -1;
		return getDocument().getDefaultRootElement().getElementIndex(pos);
	}

	/** 行(0始まり)の先頭の空白を除いた部分を選択して表示範囲に入れる */
	void selectLine(int line){
		javax.swing.text.Element root = getDocument().getDefaultRootElement();
		if(line<0 || line>=root.getElementCount()) return;
		javax.swing.text.Element element = root.getElement(line);
		int start = element.getStartOffset();
		int end = Math.max(start, element.getEndOffset()-1);
		try{
			String text = getDocument().getText(start, end-start);
			int spacing = 0;
			while(spacing<text.length() && (text.charAt(spacing)==' ' || text.charAt(spacing)=='　')) spacing++;
			start += spacing;
		}catch(BadLocationException e){
		}
		setSelectionStart(start);
		setSelectionEnd(end);
	}

	/** キャレットのある行番号(0始まり) */
	int caretLine(){
		return getDocument().getDefaultRootElement().getElementIndex(getCaretPosition());
	}

	/** キャレットの行頭からの文字数(0始まり)。 */
	int caretColumn(){
		javax.swing.text.Element root = getDocument().getDefaultRootElement();
		javax.swing.text.Element line = root.getElement(caretLine());
		return line==null ? 0 : Math.max(0, getCaretPosition()-line.getStartOffset());
	}

	/** エディタ上の行番号のチェックポイントを設定/解除する */
	void toggleCheckpoint(int line){
		if(object==null || line<0) return;
		object.toggleCheckpoint(line);
		repaint();
	}

	void clearCheckpoints(){
		if(object==null) return;
		object.clearCheckpoints();
		repaint();
	}

	private Rectangle lineBounds(int line){
		javax.swing.text.Element root = getDocument().getDefaultRootElement();
		if(line<0 || line>=root.getElementCount()) return null;
		javax.swing.text.Element element = root.getElement(line);
		try{
			java.awt.geom.Rectangle2D start = modelToView2D(element.getStartOffset());
			java.awt.geom.Rectangle2D end = modelToView2D(Math.max(element.getStartOffset(), element.getEndOffset()-1));
			if(start==null) return null;
			int top = (int)start.getY();
			int bottom = end==null ? (int)(start.getY()+start.getHeight()) : (int)(end.getY()+end.getHeight());
			return new Rectangle(0, top, getWidth(), Math.max(1, bottom-top));
		}catch(BadLocationException e){
			return null;
		}
	}

	@Override
	protected void paintComponent(Graphics g) {
		//静的解析のエラー、現在行、実行時エラー/停止行の背景
		HashSet<Integer> diagnosticLines = new HashSet<Integer>();
		HashSet<Integer> errorLines = new HashSet<Integer>();
		for(ScriptDiagnostic diagnostic : diagnostics){
			diagnosticLines.add(diagnostic.line);
			if(!diagnostic.warning) errorLines.add(diagnostic.line);
		}
		for(int line : diagnosticLines){
			Rectangle r = lineBounds(line);
			g.setColor(IdeTheme.adapt(this, errorLines.contains(line) ? COLOR_STATIC_ERROR_LINE : COLOR_WARNING_LINE));
			if(r!=null) g.fillRect(getMargin().left, r.y, Math.max(0, r.width-getMargin().left), r.height);
		}
		Rectangle current = lineBounds(caretLine());
		if(current!=null && debugLine<0 && errorLine!=caretLine() && !diagnosticLines.contains(caretLine())){
			g.setColor(IdeTheme.adapt(this, COLOR_CURRENT_LINE));
			g.fillRect(getMargin().left, current.y, Math.max(0, current.width-getMargin().left), current.height);
		}
		int highlightedLine = debugLine>=0 ? debugLine : errorLine;
		if(highlightedLine>=0){
			Rectangle r = lineBounds(highlightedLine);
			if(r!=null){
				g.setColor(IdeTheme.adapt(this, (debugLine>=0 && !debugError) ? COLOR_DEBUG_LINE : COLOR_ERROR_LINE));
				g.fillRect(r.x, r.y, r.width, r.height);
			}
		}
		super.paintComponent(g);
		paintEmptyHint(g);

		//固定幅のガター: 行番号、チェックポイント、実行時エラー
		Graphics2D gutter = (Graphics2D)g.create();
		Rectangle clip = g.getClipBounds();
		gutter.setColor(IdeTheme.adapt(this, COLOR_GUTTER));
		gutter.fillRect(0, clip.y, getMargin().left-3, clip.height);
		gutter.setColor(IdeTheme.adapt(this, new Color(215, 215, 215)));
		gutter.drawLine(getMargin().left-4, clip.y, getMargin().left-4, clip.y+clip.height);
		gutter.setFont(getFont().deriveFont(Math.max(10.0f, getFont().getSize2D()-1.0f)));
		FontMetrics fm = gutter.getFontMetrics();
		javax.swing.text.Element root = getDocument().getDefaultRootElement();
		int firstVisible = root.getElementIndex(Math.max(0,
				viewToModel2D(new Point(getMargin().left+1, Math.max(0, clip.y)))));
		int lastVisible = root.getElementIndex(Math.max(0,
				viewToModel2D(new Point(getMargin().left+1, Math.max(0, clip.y+clip.height)))));
		for(int line=firstVisible; line<=lastVisible && line<root.getElementCount(); line++){
			Rectangle r = lineBounds(line);
			if(r==null || r.y+r.height<clip.y || r.y>clip.y+clip.height) continue;
			String number = Integer.toString(line+1);
			gutter.setColor(IdeTheme.adapt(this, line==caretLine() ? Color.DARK_GRAY : COLOR_GUTTER_TEXT));
			int baseline = r.y+(r.height-fm.getHeight())/2+fm.getAscent();
			gutter.drawString(number, getMargin().left-9-fm.stringWidth(number), baseline);
			if(line==errorLine || diagnosticLines.contains(line)){
				gutter.setColor(IdeTheme.adapt(this, line==errorLine || errorLines.contains(line) ? COLOR_CHECKPOINT : COLOR_WARNING_MARK));
				int[] xs = {3, 11, 3};
				int mid = r.y+r.height/2;
				int[] ys = {mid-5, mid, mid+5};
				gutter.fillPolygon(xs, ys, 3);
			}
		}
		gutter.dispose();

		//チェックポイントのマーク
		TreeSet<Integer> checkpoints = object==null ? null : object.checkpoints;
		if(checkpoints!=null && !checkpoints.isEmpty()){
			Graphics2D g2 = (Graphics2D)g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(IdeTheme.adapt(this, COLOR_CHECKPOINT));
			for(int line : new ArrayList<Integer>(checkpoints)){
				Rectangle r = lineBounds(line);
				if(r==null) continue;
				int d = Math.min(9, r.height-2);
				g2.fillOval(16, r.y+(r.height-d)/2, d, d);
			}
			g2.dispose();
		}
	}

	/** How Edit ▸ Complete's key reads in this OS (the empty script's hint). */
	static String completeKey() {
		boolean mac = System.getProperty("os.name").toLowerCase().startsWith("mac os x");
		return mac ? "⌥Esc" : "Ctrl+Space";
	}

	/**
	 * The lines an empty script shows in grey: what a script of this object is for, with a handler as an example, and the
	 * key that lists the messages to start one with (Edit ▸ Complete). Beginners met a blank page with nothing to say
	 * what to write (the handler pop-up is empty, completion only comes when asked).
	 */
	static String[] emptyHint(OObject object) {
		String what, message;
		if(object instanceof OStack){ what = International.t("No script yet. For example, this runs when the stack opens:"); message = "openStack"; }
		else if(object instanceof OCard || object instanceof OBackground){ what = International.t("No script yet. For example, this runs when the card opens:"); message = "openCard"; }
		else{ what = International.t("No script yet. For example, this runs when it is clicked:"); message = "mouseUp"; }
		return new String[]{
			what,
			"on "+message,
			"  answer \""+International.t("Hello!")+"\"",
			"end "+message,
			"",
			International.t("{0}: pick a message such as mouseUp or openCard to start with", completeKey())};
	}

	/** An empty script: {@link #emptyHint} in grey where the text goes. Not text: it goes with the first character typed. */
	private void paintEmptyHint(Graphics g) {
		if(getDocument().getLength()>0 || !isEditable()) return;
		Rectangle first = lineBounds(0);
		if(first==null) return;
		Graphics2D g2 = (Graphics2D)g.create();
		try{
			g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g2.setFont(getFont());
			g2.setColor(IdeTheme.adapt(this, new Color(150, 150, 150)));
			FontMetrics fm = g2.getFontMetrics();
			int x = getInsets().left+2, y = first.y+(first.height-fm.getHeight())/2+fm.getAscent();
			for(String line : emptyHint(object)){
				g2.drawString(line, x, y);
				y += Math.max(first.height, fm.getHeight());
			}
		}finally{ g2.dispose(); }
	}

	static boolean flag;

	void checkIndentCall(){ checkIndentCall(false); }

	/** {@code opening}: the script was just opened, and its indentation as shown is no change to save (HyperCard formats a
	 *  script when it shows it; a stored script without indentation asked to be saved when its stack was left or closed). */
	void checkIndentCall(boolean opening){
		SwingUtilities.invokeLater(new Runnable() {
			public void run() {
				if(flag==false){
					flag = true;
					boolean unchanged = opening && !restoredDraft && savedText!=null && getText().equals(savedText);
					checkIndent();
					if(unchanged) savedText = getText();
					else if(!opening) syncSavedState(); //(Tab in a script indented already changes nothing)
					scheduleCheckWords();
					flag = false;
				}
			}
		});
	}

	void scheduleCheckWords(){
		if(!SwingUtilities.isEventDispatchThread()){
			SwingUtilities.invokeLater(this::scheduleCheckWords);
			return;
		}
		checkWordsGeneration++;
		checkWordsTimer.restart();
	}

	private synchronized void startCheckWordsThread(){
		if(checkWordsRunning){
			checkWordsPending = true;
			return;
		}
		checkWordsRunning = true;
		checkWordsPending = false;
		checkWordsThread thread = new checkWordsThread(checkWordsGeneration);
		thread.setPriority(Thread.MIN_PRIORITY);
		thread.setDaemon(true);
		thread.start();
	}

	private void finishCheckWordsThread(){
		boolean restart;
		synchronized(this){
			checkWordsRunning = false;
			restart = checkWordsPending;
			checkWordsPending = false;
		}
		if(restart){
			SwingUtilities.invokeLater(this::startCheckWordsThread);
		}
	}

	class checkWordsThread extends Thread{
		private final int generation;

		checkWordsThread(int generation){
			this.generation = generation;
		}

		public void run(){
			try{
				checkWords(generation);
			}finally{
				finishCheckWordsThread();
			}
		}
	}

	/** Where a Tab was typed (HyperCard's Tab: the script is indented again), -1: none waits to be taken out */
	int typedTab = -1;

	void checkIndent(){
		String shown = getText(), script = shown;
		int start = getSelectionStart(), end = getSelectionEnd();

		//the Tab typed goes; tabs before a line's text are its old indentation (reindent takes them), others stay
		if(typedTab>=0 && typedTab<script.length() && script.charAt(typedTab)=='\t'){
			script = script.substring(0, typedTab)+script.substring(typedTab+1);
			if(start>typedTab) start--;
			if(end>typedTab) end--;
		}
		typedTab = -1;

		String newScript = reindent(script);
		start = indentedPosition(script, newScript, start);
		end = Math.max(start, indentedPosition(script, newScript, end));
		if(newScript.equals(shown)){ if(start!=getSelectionStart() || end!=getSelectionEnd()) select(start, end); return; }

		getDocument().removeDocumentListener(seListener);
		setText(newScript);
		getDocument().addDocumentListener(seListener);
		//the text as indented is the step Undo keeps; none when only its indentation was asked for and it had it already
		int last = undobuf.size()-1;
		if(undobuf.get(last).equals(shown)){
			if(last>0 && undobuf.get(last-1).equals(newScript)) undobuf.remove(last); else undobuf.set(last, newScript);
			keptApart = true;
		}
		select(start, end);
	}

	/** Where a position of a script is in the same script indented anew: at the same character of its line's text; one in
	 *  the spaces before it at the text's start (the end of a line of spaces only). */
	static int indentedPosition(String before, String after, int position){
		int line = 0, from = 0;
		for(int nl; (nl = before.indexOf('\n', from))>=0 && nl<position; from = nl+1) line++;
		int to = 0;
		for(int i=0; i<line; i++){
			int nl = after.indexOf('\n', to);
			if(nl<0) return after.length();
			to = nl+1;
		}
		int eol = after.indexOf('\n', to);
		if(eol<0) eol = after.length();
		int text = Math.max(0, position-from-spacesBefore(before, from));
		return Math.min(eol, to+spacesBefore(after, to)+text);
	}

	/** How many characters of indentation (spaces, Japanese spaces, tabs) a script has from {@code at} on */
	private static int spacesBefore(String script, int at){
		int i = at;
		while(i<script.length() && (script.charAt(i)==' ' || script.charAt(i)=='　' || script.charAt(i)=='\t')) i++;
		return i-at;
	}

	/**
	 * HyperCard's indentation of a whole script: two spaces per open block (handler, repeat, if…then, switch/case, try,
	 * closure); after a line it cannot place (an end that closes nothing, a statement outside a handler…) the rest keeps
	 * that line's level. Also used by the language server's formatting (HyperTalkLanguageServer).
	 */
	static String reindent(String script){
		//インデントを解析
		String newScript = "";
		String[] scrAry = (script+" ").split("\n");
		ArrayList<String> nestAry = new ArrayList<String>();
		int indent = 0;
		int nextIndent = 0;
		int i;
		String[] lastwords = null;
		int[] talk = DialogueLint.indents(Arrays.asList(scrAry)); //the lines of dialogues have their own levels (null: none)
		for(i=0; i<scrAry.length; i++){
			int spacing = spacesBefore(scrAry[i], 0);

			if(talk!=null && talk[i]>=0){
				for(int j=0; j<talk[i]; j++) { newScript += "  "; }
				newScript += scrAry[i].substring(spacing);
				if(i<scrAry.length-1) newScript += "\n";
				indent = nextIndent = 0;
				lastwords = null;
				continue;
			}
			ArrayList<String> stringList = new ArrayList<String>();
			ArrayList<TTalk.wordType> typeList  = new ArrayList<TTalk.wordType>();
			checkWordsLine(scrAry[i], stringList, typeList, true, false);
			for(int j=0; j<typeList.size(); j++){
				if(typeList.get(j)==TTalk.wordType.COMMENT){
					typeList.remove(j);
					stringList.remove(j);
					break;
				}
			}
			if(stringList.size()==0) stringList.add("");
			String[] words = new String[stringList.size()];
			stringList.toArray(words);
			
			//String[] words = scrAry[i].substring(spacing).split(" ");
			/*for(int j=0; j<words.length; j++){
				if(words[j].indexOf("--")==0){
					words[j] = "";
					if(j-1 >= 0) words[words.length-1] = words[j-1];
					else words[words.length-1] = "";
					break;
				}
				else if(words[j].indexOf("--")>=0){
					words[j] = words[j].substring(0,words[j].indexOf("--"));
					if(j-1 >= 0) words[words.length-1] = words[j-1];
					else words[words.length-1] = "";
					break;
				}
			}*/
			
			//ブロックの入れ子(on/command/function, repeat, if…then, switch/case, try)。行のインデントは閉じた後、次の行のは開いた後
			String[] w = words;
			boolean isPrivate = w.length>=3 && w[0].equalsIgnoreCase("private");
			if(isPrivate) w = java.util.Arrays.copyOfRange(w, 1, w.length);
			String first = w[0].toLowerCase(java.util.Locale.ROOT);
			String second = w.length>=2 ? w[1].toLowerCase(java.util.Locale.ROOT) : "";
			String last = w[w.length-1].toLowerCase(java.util.Locale.ROOT);
			boolean bad = false;
			String top = nestAry.isEmpty() ? "" : nestAry.get(nestAry.size()-1);
			if(first.equals("end")){
				//end switch of HyperCard's handler named switch (Earth 〜紅玉の森〜's on Switch id) closes the handler
				boolean endsSwitchHandler = second.equals("switch") && top.equals("on switch");
				if(!endsSwitchHandler && (second.equals("repeat") || second.equals("if") || second.equals("switch") || second.equals("try") || second.equals("closure"))){
					if(second.equals("switch") && top.equals("case")){ nestAry.remove(nestAry.size()-1); top = nestAry.isEmpty() ? "" : nestAry.get(nestAry.size()-1); }
					String expected = second.equals("if") ? "then" : second;
					if(top.equals(expected)) nestAry.remove(nestAry.size()-1); else bad = true;
				}
				else{
					String name = second.length()>0 ? second : (w.length>=3 ? w[2].toLowerCase(java.util.Locale.ROOT) : "");
					if(!name.isEmpty() && top.equals("on "+name)) nestAry.remove(nestAry.size()-1); else bad = true;
				}
			}
			else if(first.equals("else")){
				boolean afterSingleIf = lastwords!=null && (lastwords[0].equalsIgnoreCase("if")&&!lastwords[lastwords.length-1].equalsIgnoreCase("then")
					|| lastwords[0].equalsIgnoreCase("else")&&lastwords.length>=2&&lastwords[1].equalsIgnoreCase("if"));
				if(!afterSingleIf && top.equals("then")) nestAry.remove(nestAry.size()-1);
			}
			else if(first.equals("case") || first.equals("default")){
				if(top.equals("case")) nestAry.remove(nestAry.size()-1);
				else if(!top.equals("switch")) bad = true;
			}
			else if(first.equals("catch") || first.equals("finally")){
				if(!top.equals("try")) bad = true;
			}
			if(bad) break;
			int show = nestAry.size() - (first.equals("catch") || first.equals("finally") ? 1 : 0); //at the level of its try
			if((first.equals("on") || first.equals("function") || first.equals("command")) && w.length >= 2){
				if(!nestAry.isEmpty()) break;
				if(w[1].length()>0) nestAry.add("on "+w[1].toLowerCase(java.util.Locale.ROOT));
				else if(w.length >= 3 && w[2].length()>0) nestAry.add("on "+w[2].toLowerCase(java.util.Locale.ROOT));
				else break;
			}
			else if(first.equals("repeat")){
				if(nestAry.isEmpty()) break;
				nestAry.add("repeat");
			}
			else if(first.equals("switch") && TTalk.opensSwitchBlock(java.util.Arrays.asList(scrAry), i, scrAry.length-1)){
				//(otherwise a call of a handler named switch, as HyperCard reads it)
				if(nestAry.isEmpty()) break;
				nestAry.add("switch");
			}
			else if(first.equals("create") && second.equals("closure")){
				if(nestAry.isEmpty()) break;
				nestAry.add("closure"); //create closure … end closure (TalkClosure)
			}
			else if(first.equals("case") || first.equals("default")) nestAry.add("case");
			else if(first.equals("try")){
				if(nestAry.isEmpty()) break;
				nestAry.add("try");
			}
			else if(last.equals("then") || last.equals("else")){
				if(nestAry.isEmpty()) break;
				nestAry.add("then");
			}
			indent = show;
			nextIndent = nestAry.size();
			
			lastwords = words;
			
			for(int j=0; j<indent; j++) { newScript += "  "; }
			indent = nextIndent;
			
			newScript += scrAry[i].substring(spacing);
			if(i<scrAry.length-1) newScript += "\n";
		}
		
		for(; i<scrAry.length; i++){
			int spacing = spacesBefore(scrAry[i], 0);
			
			for(int j=0; j<(talk!=null && talk[i]>=0 ? talk[i] : indent); j++) { newScript += "  "; }
			
			newScript += scrAry[i].substring(spacing);
			if(i<scrAry.length-1) newScript += "\n";
		}
		//the " " put after the script for split() goes again: it ends the last line unless that line was only spaces (then
		//the indent loop dropped it with them). Left in, every script opened got a trailing space and showed as unsaved
		{
			String lastLine = scrAry[scrAry.length-1];
			int spacing = spacesBefore(lastLine, 0);
			if(spacing<lastLine.length() && newScript.endsWith(" ")) newScript = newScript.substring(0,newScript.length()-1);
		}
		return newScript;
	}

	@SuppressWarnings("unchecked")
	void checkWords(int generation){
		String sourceText = getText();
		ScriptLint.Names names = ScriptLint.namesFor(object);
		if(names!=null) names.godot = GodotExportMenu.marksLines(ScriptLint.stackOf(object));
		ArrayList<ScriptDiagnostic> foundDiagnostics = analyzeScript(sourceText, names);
		String text = sourceText;
		text = text.replace('\r','\n');
		text = text.toLowerCase();
		String[] scriptAry = text.split("\n");
		
		ArrayList<String>[] stringList = new ArrayList[scriptAry.length];
		ArrayList<TTalk.wordType>[] typeList = new ArrayList[scriptAry.length];
		StringBuilder handler = new StringBuilder("");
		TreeSet<String> varSet = new TreeSet<String>();
		
		//会話の台本(DIALOGUE-SPEC-ja.md §10): ! の行は ! の後だけを語に分け、ほかの行は語に分けない
		int[] lineStart = new int[scriptAry.length];
		for(int i=1; i<scriptAry.length; i++) lineStart[i] = lineStart[i-1]+scriptAry[i-1].length()+1;
		ArrayList<ColorSpan> talkSpans = new ArrayList<ColorSpan>();
		boolean[] talk = colorDialogues(sourceText, scriptAry, lineStart, talkSpans);

		//行の連結
		for(int i=scriptAry.length-2; i>=0; i--){
			if(scriptAry[i].length()==0 || talk[i]) continue;
			char c = scriptAry[i].charAt(scriptAry[i].length()-1);
			if(c=='~' || c=='ﾂ'){
				scriptAry[i] = scriptAry[i].substring(0,scriptAry[i].length()-1) + scriptAry[i+1];
				scriptAry[i+1] = "";
			}
		}
		
		//全ての行を解析
		for(int i=0; i<scriptAry.length; i++){
			stringList[i] = new ArrayList<String>();
			typeList[i]  = new ArrayList<TTalk.wordType>();
			checkWordsLine(scriptAry[i], stringList[i], typeList[i], true, true);
			TalkWords.checkWordsLine2(scriptAry[i], stringList[i], typeList[i], true, handler, varSet);
		}
		

		if(generation != checkWordsGeneration) return;

		ArrayList<ColorSpan> spans = new ArrayList<ColorSpan>(talkSpans);
		//文字に色を付ける位置と色をまとめる
		int start = 0;
		for(int i=0; i<scriptAry.length; i++){
			if(start<lineStart[i]) start = lineStart[i];
			for(int j=0; j<stringList[i].size(); j++){
				Color color;
				if(typeList[i].get(j)==TTalk.wordType.STRING || typeList[i].get(j)==TTalk.wordType.CONST){
					color = COLOR_STRING;
				}
				else if(typeList[i].get(j)==TTalk.wordType.COMMENT){
					color = COLOR_COMMENT;
				}
				else if(typeList[i].get(j)==TTalk.wordType.XCMD || typeList[i].get(j)==TTalk.wordType.XFCN){
					color = COLOR_XCMD;
				}
				else if(typeList[i].get(j)==TTalk.wordType.CMD || typeList[i].get(j)==TTalk.wordType.CMD_SUB || typeList[i].get(j)==TTalk.wordType.GLOBAL){
					color = COLOR_COMMAND;
				}
				else if(typeList[i].get(j)==TTalk.wordType.FUNC || typeList[i].get(j)==TTalk.wordType.OF_FUNC || typeList[i].get(j)==TTalk.wordType.THE_FUNC){
					color = COLOR_FUNCTION;
				}
				else if(typeList[i].get(j)==TTalk.wordType.VARIABLE){
					color = COLOR_VARIABLE;
				}
				else if(typeList[i].get(j)==TTalk.wordType.OBJECT || typeList[i].get(j)==TTalk.wordType.OF_OBJ){
					color = COLOR_OBJECT;
				}
				else if(typeList[i].get(j)==TTalk.wordType.CHUNK || typeList[i].get(j)==TTalk.wordType.OF_CHUNK){
					color = COLOR_DEFAULT;
				}
				else if(typeList[i].get(j)==TTalk.wordType.X){
					color = COLOR_OTHER;
				}
				else if(typeList[i].get(j)==TTalk.wordType.IF || typeList[i].get(j)==TTalk.wordType.THEN || typeList[i].get(j)==TTalk.wordType.ELSE || typeList[i].get(j)==TTalk.wordType.ENDIF ){
					color = COLOR_IF;
				}
				else if(typeList[i].get(j)==TTalk.wordType.ON_HAND || typeList[i].get(j)==TTalk.wordType.END_HAND || typeList[i].get(j)==TTalk.wordType.ON_FUNC || typeList[i].get(j)==TTalk.wordType.EXIT || typeList[i].get(j)==TTalk.wordType.PASS || typeList[i].get(j)==TTalk.wordType.RETURN ){
					color = COLOR_HANDLER;
				}
				else if(typeList[i].get(j)==TTalk.wordType.REPEAT || typeList[i].get(j)==TTalk.wordType.END_REPEAT || typeList[i].get(j)==TTalk.wordType.EXIT_REP || typeList[i].get(j)==TTalk.wordType.NEXT_REP ){
					color = COLOR_REPEAT;
				}
				else if(typeList[i].get(j)==TTalk.wordType.PROPERTY || typeList[i].get(j)==TTalk.wordType.OF_PROP ){
					color = COLOR_PROPERTY;
				}
				else{
					color = COLOR_DEFAULT;
				}
				color = oxtKeywordColor(stringList[i], typeList[i], j, color);
				if(start<0) start = 0;
				if(start>=text.length()) start = Math.max(0, text.length()-10);
				start = findColorTokenStart(text, stringList[i].get(j), start);
				int len = stringList[i].get(j).length();
				if(start+len>sourceText.length()) len = 0;
				if(len>0) spans.add(new ColorSpan(start, len, color));
				start += len;
			}
		}

		SwingUtilities.invokeLater(() -> applyAnalysis(sourceText, generation, spans, foundDiagnostics));
	}

	/**
	 * The colours of the script's dialogues: names, faces, {values}, [if …], the marks at the start of the lines. The lines
	 * of talk are emptied in {@code lines} (they have no words of HyperTalk), a ! line keeps what follows the !.
	 * @return which lines are talk
	 */
	private static boolean[] colorDialogues(String text, String[] lines, int[] lineStart, ArrayList<ColorSpan> spans){
		boolean[] talk = new boolean[lines.length];
		String[] source = text.replace('\r','\n').split("\n");
		if(source.length!=lines.length) return talk;
		for(DialogueScript d : DialogueScript.of(Arrays.asList(source))){
			for(int end : new int[]{d.first, d.last}) if(end==d.first || DialogueScript.isEnd(source[end])){
				talk[end] = true;
				lines[end] = "";
				spans.add(new ColorSpan(lineStart[end], source[end].length(), COLOR_HANDLER));
			}
			for(DialogueScript.Row r : d.rows){
				for(DialogueLint.Span s : DialogueLint.spans(source[r.line], r)) spans.add(new ColorSpan(lineStart[r.line]+s.from(), s.to()-s.from(), partColor(s.part())));
				if(r.kind==DialogueScript.Kind.RUN) lines[r.line] = lines[r.line].replaceFirst("!", " ");
				else if(r.kind!=DialogueScript.Kind.RUN_MORE){ talk[r.line] = true; lines[r.line] = ""; }
			}
		}
		return talk;
	}
	private static Color partColor(DialogueLint.Part part){
		switch(part){
			case NAME: return COLOR_HANDLER;
			case FACE: case VALUE: return COLOR_VARIABLE;
			case MARK: case TAG: return COLOR_IF;
			case JUMP: return COLOR_REPEAT;
			case COMMENT: return COLOR_COMMENT;
			default: return COLOR_DEFAULT;
		}
	}

	/** OpenXTalk's keywords (switch/case/default/break, try/catch/finally, command/private, local/constant) in the colour of
	 *  their kind, where the tokenizer, written for HyperTalk, left them as plain words. */
	private static Color oxtKeywordColor(ArrayList<String> words, ArrayList<TTalk.wordType> types, int j, Color color){
		TTalk.wordType type = types.get(j);
		if(type==TTalk.wordType.STRING || type==TTalk.wordType.COMMENT || type==TTalk.wordType.CONST) return color;
		String w = words.get(j).toLowerCase(java.util.Locale.ROOT);
		boolean first = j==0 || j==1 && words.get(0).equalsIgnoreCase("end") || j==1 && words.get(0).equalsIgnoreCase("private");
		String head = words.get(0).toLowerCase(java.util.Locale.ROOT);
		switch(w){
			case "switch": case "try": return j==0 || head.equals("end") ? COLOR_IF : color;
			case "case": case "default": case "break": case "catch": case "finally": case "throw": return j==0 ? COLOR_IF : color;
			case "command": return j==0 || j==1 && head.equals("private") ? COLOR_HANDLER : color;
			case "private": return j==0 && words.size()>1 ? COLOR_HANDLER : color;
			case "local": case "constant": return j==0 ? COLOR_COMMAND : color;
			default: return first && head.equals("end") && (w.equals("switch") || w.equals("try")) ? COLOR_IF : color;
		}
	}

	/**
	 * スクリプトを実行せずに行う構文解析。動的なメッセージ名やオブジェクトの存在は
	 * HyperTalkでは実行時まで確定しないため、ここでは文字列・括弧・ハンドラ・repeat・
	 * if/then/elseの構造だけを診断し、正しいカスタムコマンドを誤ってエラーにしない。
	 */
	static ArrayList<ScriptDiagnostic> analyzeScript(String source){
		return analyzeScript(source, null);
	}

	/**
	 * @param names スクリプトの外(同じスタック・使用中のスタック・Home)にあるハンドラと XCMD の名前。
	 *        null なら見つからないコマンド・関数の警告は出さない
	 */
	static ArrayList<ScriptDiagnostic> analyzeScript(String source, ScriptLint.Names names){
		ArrayList<ScriptDiagnostic> result = new ArrayList<ScriptDiagnostic>();
		String[] rawLines = (source==null ? "" : source).replace('\r', '\n').split("\n", -1);
		ArrayList<String> scriptLines = new ArrayList<String>(Arrays.asList(rawLines));
		TTalk.joinContinuationLines(scriptLines);
		//the dialogues (DIALOGUE-SPEC-ja.md §10): their ! lines and expressions are looked at as those of handlers
		ArrayList<String> written = new ArrayList<String>(scriptLines);
		List<DialogueScript> dialogues = DialogueLint.asHandlers(scriptLines);
		String[][] words = new String[rawLines.length][];
		//per line (a statement is one line once continuation lines are joined): a quote not closed, a ) with no (, a ( not closed
		boolean[] openString = new boolean[rawLines.length], strayClose = new boolean[rawLines.length], openParen = new boolean[rawLines.length];

		for(int line=0; line<rawLines.length; line++){
			String analysisLine = scriptLines.get(line);
			StringBuilder code = new StringBuilder(analysisLine.length());
			boolean inString = false;
			int depth = 0;
			for(int i=0; i<analysisLine.length(); i++){
				char c = analysisLine.charAt(i);
				if(c=='"'){
					if(!inString) code.append(" __string__ ");
					else code.append(' ');
					inString = !inString;
					continue;
				}
				if(!inString && c=='-' && i+1<analysisLine.length() && analysisLine.charAt(i+1)=='-') break;
				if(inString){
					code.append(' ');
					continue;
				}
				if(c=='=') code.append(" = ");
				else code.append(c);
				if(c=='(') depth++;
				else if(c==')'){
					if(depth==0) strayClose[line] = true;
					else depth--;
				}
			}
			openString[line] = inString;
			openParen[line] = depth>0;
			String trimmed = code.toString().strip();
			words[line] = trimmed.isEmpty() ? new String[0] : trimmed.toLowerCase().split("[ \\t　]+");
		}

		//the lines of handlers, from on to end: HyperCard never reads the others (stacks keep notes there)
		boolean[] inHandler = new boolean[rawLines.length];

		int[] ifScopeEnd = new int[rawLines.length];
		Arrays.fill(ifScopeEnd, rawLines.length-1);
		String handlerName = null;
		int handlerStart = -1;
		int openSwitches = 0; //switch lines of the handler without their end switch yet
		Deque<Integer> repeats = new ArrayDeque<Integer>();
		for(int line=0; line<words.length; line++){
			if(handlerName!=null) inHandler[line] = true;
			String[] w = TTalk.handlerKeywords(words[line]); //OpenXTalk's command / private headers read as on / function
			if(w.length==0) continue;
			//inside a handler only on and function open another: there "Command the result" calls a handler named command
			//(HyperBird) and "setProp ref, prop, v" one named setProp (Prism Isles); the runtime runs them as statements
			String head = words[line].length>1 && words[line][0].equals("private") ? words[line][1] : words[line][0];
			boolean handlerOpening = (w[0].equals("on") || w[0].equals("function"))
					&& (handlerName==null || head.equals("on") || head.equals("function"));
			boolean endRepeat = w[0].equals("end") && w.length>1 && w[1].equals("repeat");
			boolean endIf = w[0].equals("end") && w.length>1 && w[1].equals("if");
			boolean endOxtBlock = w[0].equals("end") && w.length>1 && (w[1].equals("switch") || w[1].equals("try") || w[1].equals("closure"));
			//HyperCard's handler named switch ends with end switch (Earth 〜紅玉の森〜's on Switch id, Train Set): when no
			//switch block is open there, it closes the handler
			if(endOxtBlock && w[1].equals("switch") && "switch".equals(handlerName) && openSwitches==0) endOxtBlock = false;
			boolean handlerClosing = w[0].equals("end") && !endRepeat && !endIf && !endOxtBlock;
			if(w[0].equals("switch")) openSwitches++;
			else if(endOxtBlock && w[1].equals("switch") && openSwitches>0) openSwitches--;

			if(handlerOpening){
				inHandler[line] = true;
				if(w.length<2){
					addDiagnostic(result, line, "Handler name is missing.");
					continue;
				}
				if(handlerName!=null){
					addDiagnostic(result, handlerStart, false, "Handler \"{0}\" is not closed with end {0}.", handlerName);
					while(!repeats.isEmpty()) addMissingRepeat(result, repeats.removeLast());
					for(int j=handlerStart; j<line; j++) ifScopeEnd[j]=line-1;
				}
				handlerName = w[1];
				handlerStart = line;
				openSwitches = 0;
				continue;
			}

			if(handlerName==null){
				//a line outside handlers: HyperCard never runs it; only a stray end is worth a word
				if(handlerClosing) addDiagnostic(result, line, true, "end has no matching handler.");
				continue;
			}

			int rp = repeatAt(w);
			if(rp>=0){
				repeats.push(line);
				String kind = rp+1<w.length ? w[rp+1] : "";
				if((kind.equals("while") || kind.equals("until")) && w.length<rp+3){
					addDiagnostic(result, line, false, "repeat {0} requires a condition.", kind);
				}
				if(kind.equals("with")){
					boolean hasEquals = w.length>rp+3 && w[rp+3].equals("=");
					boolean hasTo = false;
					//"1to" is 1 and to for the runtime as for HyperCard (poker's repeat with i = 1to 5)
					for(int i=rp+4; i<w.length; i++) if(w[i].equals("to") || NUMBER_THEN_TO.matcher(w[i]).matches()){ hasTo=true; break; }
					if(!hasEquals || !hasTo) addDiagnostic(result, line,
							"repeat with requires 'variable = start to end'.");
				}
			}
			else if(endRepeat){
				if(repeats.isEmpty()) addDiagnostic(result, line,
						"end repeat has no matching repeat.");
				else repeats.pop();
			}
			else if((w[0].equals("exit") || w[0].equals("next")) && w.length>1 && w[1].equals("repeat") && repeats.isEmpty()){
				addDiagnostic(result, line, false, "{0} repeat is outside a repeat block.", w[0]);
			}

			if(handlerClosing){
				String found = w.length>1 ? w[1] : "";
				if(found.isEmpty() || !found.equals(handlerName)) addDiagnostic(result, line,
						false, "Expected end {0}.", handlerName);
				while(!repeats.isEmpty()) addMissingRepeat(result, repeats.removeLast());
				for(int j=handlerStart; j<line; j++) ifScopeEnd[j]=line-1;
				handlerName = null;
				handlerStart = -1;
			}
		}
		if(handlerName!=null){
			addDiagnostic(result, handlerStart, false, "Handler \"{0}\" is not closed with end {0}.", handlerName);
			for(int j=handlerStart; j<rawLines.length; j++) ifScopeEnd[j]=rawLines.length-1;
		}
		while(!repeats.isEmpty()) addMissingRepeat(result, repeats.removeLast());

		//quotes and brackets, in handlers only
		for(int line=0; line<rawLines.length; line++){
			if(!inHandler[line]) continue;
			//the runtime reads a quote that is not closed as text up to the end of the line: likely a slip, not an error
			if(openString[line]) addDiagnostic(result, line, true, "String literal is not closed.");
			if(strayClose[line]) addDiagnostic(result, line, "Closing parenthesis has no matching opening parenthesis.");
			if(openParen[line]) addDiagnostic(result, line, "Opening parenthesis is not closed.");
		}

		//実行系と同じifパーサーを使うので、1行ifや「thenを次行に置く」構文も同じ判定になる。
		//ifの構造に含まれた行の印(どのifにも属さないelse / end ifを見つける)。壊れたifの範囲も含めて二重に報告しない
		boolean[] inIf = new boolean[words.length];
		for(int line=0; line<words.length; line++){
			//"if( p < 1700 ) then …" is an if too (DateTime, UnixCal): the runtime's words split at the bracket
			if(words[line].length==0 || !inHandler[line] || !(words[line][0].equals("if") || words[line][0].startsWith("if("))) continue;
			if(words[line].length>1 && words[line][0].equals("if") && words[line][1].equals("then")){
				addDiagnostic(result, line, "if statement requires a condition.");
			}
			int scopeEnd = Math.max(line, ifScopeEnd[line]);
			try{
				int endLine = TTalk.validateIfStructure(scriptLines, line, scopeEnd);
				for(int j=line; j<=endLine && j<inIf.length; j++) inIf[j] = true;
			}catch(xTalkException e){
				for(int j=line; j<=scopeEnd && j<inIf.length; j++) inIf[j] = true;
				//実行系の if の解析のエラー(「if文にはthenが必要です」「end ifが見つかりません」)を検査の文面にする
				String message = e.getMessage()==null ? "" : e.getMessage();
				addDiagnostic(result, line, message.contains("then") ? "if statement requires then." :
						message.contains("end if") ? "Multi-line if statement is not closed with end if." : "Invalid if structure.");
			}catch(RuntimeException e){
				for(int j=line; j<=scopeEnd && j<inIf.length; j++) inIf[j] = true;
				addDiagnostic(result, line, "Invalid if structure.");
			}
		}
		//どのifにも属さないelse / end if / then(実行すると「elseが分かりません」「endが不正な位置にあります」)
		for(int line=0; line<words.length; line++){
			String[] w = words[line];
			if(w.length==0 || inIf[line] || !inHandler[line]) continue;
			if(w[0].equals("else")) addDiagnostic(result, line, "else has no matching if.");
			else if(w[0].equals("then")) addDiagnostic(result, line, "then has no matching if.");
			else if(w[0].equals("end") && w.length>1 && w[1].equals("if")) addDiagnostic(result, line,
					"end if has no matching if.");
		}

		String last = rawLines.length==0 ? "" : rawLines[rawLines.length-1].stripTrailing();
		if(!last.isEmpty() && TTalk.isContinuationChar(last.charAt(last.length()-1))) addDiagnostic(result, Math.max(0, rawLines.length-1),
				"Continuation marker has no following line.");

		//文ごとの検査(引数・キーワードの欠落、ぶら下がった演算子、見つからないコマンド名…)。構造のエラーがある行は重ねない
		HashSet<Integer> structural = new HashSet<Integer>();
		for(ScriptDiagnostic d : result) structural.add(d.line);
		if(!dialogues.isEmpty() || names!=null && names.dialogues!=null) DialogueLint.check(dialogues, written, names, (line, warning, message, args) -> {
			if(!warning) structural.add(line);
			addDiagnostic(result, line, warning, message, args);
		});
		ScriptLint.check(scriptLines, names, (line, warning, message, args) -> {
			if(!warning && structural.contains(line)) return;
			addDiagnostic(result, line, warning, message, args);
		});
		if(names!=null && names.godot) godotLines(source, names, result, structural);
		//同じ行ではエラーを警告より先に
		result.sort((a,b) -> a.line!=b.line ? Integer.compare(a.line,b.line) :
				a.warning!=b.warning ? (a.warning ? 1 : -1) : a.english.compareTo(b.english));
		return result;
	}

	/**
	 * The lines that do not run in Godot (GODOT-INTEROP-SPEC-ja.md §7.7), as warnings: what GodotScriptCompiler cannot make
	 * (there a handler stops at the line and says so) and what it makes only in part. Lines with an error here are left
	 * to that error.
	 */
	private static void godotLines(String source, ScriptLint.Names names, ArrayList<ScriptDiagnostic> result, Set<Integer> structural){
		//(a built-in command a handler elsewhere in the stack takes first is that handler's: HZ.caught)
		HashSet<String> caught = new HashSet<String>();
		for(String c : names.commands) caught.add(c.toLowerCase(java.util.Locale.ROOT));
		caught.retainAll(GodotScriptCompiler.MESSAGE_COMMANDS);
		GodotScriptCompiler.Output out;
		try{ out = GodotScriptCompiler.compile(source==null ? "" : source, "HZButton", "", caught); }
		catch(RuntimeException e){ return; } //(the editor's own checks stay)
		for(GodotScriptCompiler.Problem p : out.problems){
			int line = p.line-1;
			if(line<0 || structural.contains(line)) continue;
			//(a line outside handlers, a second handler of the same name: HyperZebra does not run them either)
			if(p.what.startsWith("a line outside a handler") || p.what.startsWith("a second handler")) continue;
			if(p.kind.equals("unsupported")) addDiagnostic(result, line, true, "Does not run in Godot.");
			else if(p.kind.equals("approximated")) addDiagnostic(result, line, true, "Works only in part in Godot.");
		}
	}

	/** "1to": a number written against to, which the runtime reads as the number and to */
	private static final java.util.regex.Pattern NUMBER_THEN_TO = java.util.regex.Pattern.compile("[0-9.]+to");

	/**
	 * Where a repeat starts on a line (its words): at the start, or right after then or else when it is not closed on that
	 * line - "if c then repeat …" ⏎ … ⏎ end repeat and "else repeat …" run to their end repeat (HyperCard J-2.3, probes
	 * Aol If Then Repeat and E Syntax ThenRepeat; TTalk.openRepeatEnd). -1: none.
	 */
	private static int repeatAt(String[] w){
		if(w.length>0 && w[0].equals("repeat")) return 0;
		for(int k=0; k+1<w.length; k++){
			if(!(w[k].equals("then") || w[k].equals("else")) || !w[k+1].equals("repeat")) continue;
			for(int j=k+2; j<w.length; j++) if(w[j].equals("end") || w[j].equals("else")) return -1;
			return k+1;
		}
		return -1;
	}

	private static void addMissingRepeat(ArrayList<ScriptDiagnostic> result, int line){
		addDiagnostic(result, line, "repeat is not closed with end repeat.");
	}

	private static void addDiagnostic(ArrayList<ScriptDiagnostic> result, int line, String message){
		addDiagnostic(result, line, false, message);
	}

	/** message: the English text with {0}, {1}... for the args (translated when it is shown) */
	private static void addDiagnostic(ArrayList<ScriptDiagnostic> result, int line, boolean warning, String message, Object... args){
		ScriptDiagnostic diagnostic = new ScriptDiagnostic(Math.max(0, line), message, warning, args);
		for(ScriptDiagnostic existing : result){
			if(existing.line==line && existing.english.equals(diagnostic.english)) return;
		}
		result.add(diagnostic);
	}

	static int findColorTokenStart(String text, String token, int start){
		int searchStart = Math.max(0, Math.min(start, text.length()));
		int found = text.indexOf(token, searchStart);
		if(found >= searchStart && found-searchStart <= 64) return found;
		return searchStart;
	}

	private void applyAnalysis(String sourceText, int generation, ArrayList<ColorSpan> spans,
			ArrayList<ScriptDiagnostic> foundDiagnostics){
		if(generation != checkWordsGeneration || !sourceText.equals(getText())) return;
		DefaultStyledDocument document = (DefaultStyledDocument)getDocument();
		Map<Color, MutableAttributeSet> attributes = new HashMap<Color, MutableAttributeSet>();
		document.removeDocumentListener(seListener);
		try{
			for(ColorSpan span : spans){
				MutableAttributeSet attr = attributes.get(span.color);
				if(attr == null){
					attr = new SimpleAttributeSet();
					StyleConstants.setForeground(attr, IdeTheme.adapt(this, span.color)); //the IDE in dark mode: the colours for dark
					attributes.put(span.color, attr);
				}
				document.setCharacterAttributes(span.start, span.length, attr, false);
			}
		}finally{
			document.addDocumentListener(seListener);
		}
		setDiagnostics(foundDiagnostics);
	}

	private static class ColorSpan{
		final int start;
		final int length;
		final Color color;

		ColorSpan(int start, int length, Color color){
			this.start = start;
			this.length = length;
			this.color = color;
		}
	}

	
	// the tokenizer is the core's TalkWords (P1 S10)
	static void checkWordsLine(String script, ArrayList<String> stringList, ArrayList<TTalk.wordType> typeList, boolean isCmd, boolean isEditor) { TalkWords.checkWordsLine(script, stringList, typeList, isCmd, isEditor); }
	static boolean layerWordBeforePart(ArrayList<String> words, int i) { return TalkWords.layerWordBeforePart(words, i); }
	static boolean propertyOfObject(ArrayList<String> words, int i) { return TalkWords.propertyOfObject(words, i); }

	boolean compareObject(OObject obj){
		return (obj==this.object);
	}
	/*
		if(ObjType.equals(obj.objectType) && ObjId == obj.id){
			if(obj.parent != null){
				if(ParentType.equals(obj.parent.objectType) && ParentId == obj.parent.id){
					return true;
				}
			}else if(obj.objectType.equals("stack")){
				return true;//スタックごとにエディタウィンドウを持つので必ず一致
			}
		}
		return false;
	}*/
	
	//オブジェクトの親が一致するか
	/*boolean compareParent(OObject parent){
		if(ParentType!=null && ParentType.equals("background") && parent != null && parent.objectType.equals("card")){
			OCard cd = (OCard)parent;
			if(ParentId == cd.bg.id){
				return true;
			}
		} else {
			if(ParentType!=null && ParentType.equals(parent.objectType) && ParentId == parent.id){
				return true;
			}
		}
		return false;
	}*/
	
	void setObject(OObject obj){
		this.object = obj;
		tookScript();
		if(obj!=null) setRuntimeError(obj.lastErrorLine, obj.lastErrorMessage);
	}

	/** The object's script as this tab knows it (setScript makes a new list each time) */
	private ArrayList<String> known;
	/** The script the user was told about (it was set while the tab had unsaved edits) */
	private ArrayList<String> told;
	/** How often in a row the object was not found in the stack */
	int gone;

	/** The tab and its object have the same script now (opened, saved, read again) */
	void tookScript(){ known = object==null ? null : object.scriptList; }

	/** The object's script was set elsewhere since the tab took it */
	boolean changedOutside(){
		int epoch = HZ.scriptEpoch; //(read first: the lines of the list set before it are all there)
		ArrayList<String> now = object==null ? null : object.scriptList;
		if(now==known || now==null || object.osaScript!=null || !isEditable()) return false;
		if(String.join("\n", now).equals(known==null ? "" : String.join("\n", known))){ known = now; return false; }
		return true;
	}

	/** Without unsaved edits the tab shows the script set elsewhere (Undo brings the text before it back); with some they
	 *  stay, the user is told, and saving asks (ScriptEditor.saveScript). */
	void followObject(){
		if(!changedOutside()) return;
		if(!saved){
			if(told!=object.scriptList){
				told = object.scriptList;
				parent.notice(International.t("The script of {0} was changed elsewhere while you were editing it", ScriptIndex.label(object)));
			}
			return;
		}
		Rectangle view = getVisibleRect();
		int caret = getCaretPosition();
		boolean wasPreview = preview;
		preview = false; //(shown anew, not edited: a preview tab stays one)
		replaceAllText(reindent(ScriptHistory.savedText(object)));
		preview = wasPreview;
		setCaretPosition(Math.min(caret, getDocument().getLength()));
		scrollRectToVisible(view);
		tookScript();
		savedScript();
		setRuntimeError(object.lastErrorLine, object.lastErrorMessage);
		refreshRunWarnings();
		ScriptEditor.refreshTabHeaders();
		parent.scriptsChanged(true);
	}

	/*	ObjType = obj.objectType;
		ObjId = obj.id;
		if(obj.parent != null){
			ParentType = obj.parent.objectType;
			ParentId = obj.parent.id;
		}
	}*/
	
	/*OObject getObject(OCard parent){
		if(ObjType.equals("stack")) return parent.stack;
		if(ObjType.equals("background") && ObjId == parent.bgid) return parent.bg;
		if(ObjType.equals("card") && ObjId == parent.id) return parent;
		if(ParentType.equals("bg")){
			OBackground bg = parent.bg;
			if(bg == null){
				bg = PCARD.pc.stack.GetBackgroundbyId(ParentId);
			}
			if(ObjType.equals("field") && ParentId == parent.bgid) return bg.GetFldbyId(ObjId);
			if(ObjType.equals("button") && ParentId == parent.bgid) return bg.GetBtnbyId(ObjId);
		}else{
			if(ObjType.equals("field") && ParentId == parent.id) return parent.GetFldbyId(ObjId);
			if(ObjType.equals("button") && ParentId == parent.id) return parent.GetBtnbyId(ObjId);
		}
		return null;
	}*/

	/*OObject getObjectOtherCard(){
		if(ParentType.equals("card")){
			OCard card = PCARD.pc.stack.GetCardbyId(ParentId);
			return getObject(card);
		} else {
			OCard card = PCARD.pc.stack.GetCardofBackgroundbyId(ParentId);
			return getObject(card);
		}
	}*/
	
	void changedScript(){
		if(editDepth>0) return; //(the edit is not at its end)
		syncSavedState();
		if(!getText().equals(undobuf.get(undobuf.size()-1))){
			undobuf.add(getText());
			if(undobuf.size()>=2){
				//単語単位でundobufに登録する
				String str1 = undobuf.get(undobuf.size()-2);
				String str2 = undobuf.get(undobuf.size()-1);
				boolean wordflag = editCrossesWordBoundary(str1, str2);
				// Keep the initial state. Subsequent single-character edits in the
				// same word may replace the preceding snapshot, but a selection cut
				// (or paste) is always an independent undo operation.
				if(!wordflag && !keptApart && undobuf.size()>2){
					undobuf.remove(undobuf.size()-2);
				}
				keptApart = false;
			}
			if(undobuf.size()>32){
				undobuf.remove(0);
			}
			redobuf.clear();
			setCanUndo();
		}
	}

	/** 通常編集の共通処理。エラー行以前が変わったら行ずれを避けるため古い診断を消す。 */
	void documentChanged(DocumentEvent e){
		//the empty script's grey hint spans lines the edit does not repaint: all again when the script empties or stops being empty
		int length = getDocument().getLength();
		if(e!=null && (length==0 || (e.getType()==DocumentEvent.EventType.INSERT && length==e.getLength()))) repaint();
		if(e!=null && object!=null && object.runWarnings!=null){
			int first = getDocument().getDefaultRootElement().getElementIndex(Math.min(e.getOffset(), getDocument().getLength()));
			TalkWarnings.clear(object, first);
			refreshRunWarnings();
		}
		if(errorLine>=0 && e!=null){
			javax.swing.text.Element root = getDocument().getDefaultRootElement();
			int first = root.getElementIndex(Math.min(e.getOffset(), getDocument().getLength()));
			if(first<=errorLine){
				setRuntimeError(-1, null);
				if(object!=null){
					object.lastErrorLine = -1;
					object.lastErrorMessage = null;
				}
			}
		}
		changedScript();
		if(preview) ScriptEditor.pin(this);
		if(parent!=null) parent.refreshStatus(this);
	}

	static boolean editCrossesWordBoundary(String before, String after){
		if(before==null || after==null) return true;
		int prefix=0;
		int sharedLength=Math.min(before.length(), after.length());
		while(prefix<sharedLength && before.charAt(prefix)==after.charAt(prefix)) prefix++;

		int beforeEnd=before.length();
		int afterEnd=after.length();
		while(beforeEnd>prefix && afterEnd>prefix &&
				before.charAt(beforeEnd-1)==after.charAt(afterEnd-1)){
			beforeEnd--;
			afterEnd--;
		}

		int removedLength=beforeEnd-prefix;
		int insertedLength=afterEnd-prefix;
		if(removedLength>1 || insertedLength>1) return true;
		for(int i=prefix; i<beforeEnd; i++){
			if(Character.isWhitespace(before.charAt(i))) return true;
		}
		for(int i=prefix; i<afterEnd; i++){
			if(Character.isWhitespace(after.charAt(i))) return true;
		}
		return false;
	}
	
	/** The text as last saved (or opened): an undo or redo back to it is no change to save */
	String savedText;

	/** Saved or not by comparing the text with the saved one, so undo/redo (and typing it back) keep the mark right */
	void syncSavedState(){
		if(savedText!=null && getText().equals(savedText)){
			boolean was = saved;
			savedScript();
			if(!was && parent!=null){
				parent.draftsChanged(false);
				if(parent.historyWindow!=null && parent.historyWindow.isVisible()) parent.historyWindow.textChanged(this);
			}
			return;
		}
		if(saved){
			saved = false;
			SwingUtilities.invokeLater(ScriptEditor::refreshTabHeaders);
		}
		if(parent!=null){
			parent.getRootPane().putClientProperty("windowModified", Boolean.TRUE);
			parent.draftsChanged(false);
			if(parent.historyWindow!=null && parent.historyWindow.isVisible()) parent.historyWindow.textChanged(this);
		}
	}

	/** Its text is an unsaved edit brought back from the last session's drafts */
	boolean restoredDraft;

	/** The whole text replaced as one edit (Undo takes it back): a version taken from the history, a restored draft */
	void replaceAllText(String text){
		if(text==null || getText().equals(text)) return;
		replaceAsOneEdit(0, getDocument().getLength(), text);
		ScriptEditor.pin(this);
	}

	/** The document's text itself, its lines ended with a line feed as its offsets count them. JTextPane's writes the
	 *  system's line ends: with Windows' two characters every offset after the first line was off (indenting, Find). */
	@Override public String getText(){
		javax.swing.text.Document d = getDocument();
		if(d==null) return "";
		try{ return d.getText(0, d.getLength()); }catch(BadLocationException e){ return ""; }
	}

	/** Above 0 while an edit made of several document changes is under way: Undo keeps the text once, at its end */
	private int editDepth;
	/** The text Undo comes back to last was kept on its own (a replacement, an undo): typing after it does not take its place */
	private boolean keptApart;

	/** The selection's text goes and the new one comes in one undo step (they are two changes of the document). */
	@Override public void replaceSelection(String text){
		editDepth++;
		try{ super.replaceSelection(text); }
		finally{ editDepth--; }
		if(editDepth==0 && undobuf!=null) changedScript();
	}

	/** Characters start to end replaced as an undo step of its own; false: the script cannot be edited. */
	private boolean replaceAsOneEdit(int start, int end, String text){
		if(!isEditable()) return false;
		changedScript(); //(what was typed until now is a step of its own)
		keptApart = true;
		select(start, end);
		replaceSelection(text);
		keptApart = true;
		return true;
	}

	//---------------------------------------------------------------- find and replace (upper and lower case are the same)

	/** Where find is in text from {@code from} on, -1: nowhere (an empty find is nowhere) */
	static int indexOf(String text, String find, int from){
		if(find==null || find.isEmpty()) return -1;
		for(int i=Math.max(0, from); i+find.length()<=text.length(); i++) if(text.regionMatches(true, i, find, 0, find.length())) return i;
		return -1;
	}
	/** Where the last find that ends at {@code end} or before is, -1: nowhere */
	static int lastIndexOf(String text, String find, int end){
		if(find==null || find.isEmpty()) return -1;
		for(int i=Math.min(end, text.length())-find.length(); i>=0; i--) if(text.regionMatches(true, i, find, 0, find.length())) return i;
		return -1;
	}

	boolean findNext(String find){
		int at = indexOf(getText(), find, getSelectionEnd());
		if(at>=0) select(at, at+find.length());
		return at>=0;
	}
	boolean findPrev(String find){
		int at = lastIndexOf(getText(), find, getSelectionStart());
		if(at>=0) select(at, at+find.length());
		return at>=0;
	}

	/** The replacement Replace Next or Prev put in last, still selected: the next one goes past it (it may have the text
	 *  looked for in it: foo → foo2). Null: none. */
	private int[] replaced;
	private boolean replacementSelected(String by){
		return replaced!=null && replaced[0]==getSelectionStart() && replaced[1]==getSelectionEnd()
			&& getText().startsWith(by, replaced[0]) && by.length()==replaced[1]-replaced[0];
	}
	private boolean replaceAt(int at, String find, String by){
		if(at<0 || !replaceAsOneEdit(at, at+find.length(), by)) return false;
		select(at, at+by.length());
		replaced = new int[]{at, at+by.length()};
		return true;
	}

	/** The next find from the selection on (the selection itself may be it) replaced and selected; false: there is none. */
	boolean replaceNext(String find, String by){
		return replaceAt(indexOf(getText(), find, replacementSelected(by) ? getSelectionEnd() : getSelectionStart()), find, by);
	}
	boolean replacePrev(String find, String by){
		return replaceAt(lastIndexOf(getText(), find, replacementSelected(by) ? getSelectionStart() : getSelectionEnd()), find, by);
	}

	/** Every find in the script replaced in one undo step, the last one selected; how many. What a replacement puts in is
	 *  not looked through again. */
	int replaceAll(String find, String by){
		String text = getText();
		StringBuilder out = new StringBuilder(text.length()+64);
		int count = 0, from = 0, last = 0;
		for(int at; (at = indexOf(text, find, from))>=0; from = at+find.length()){
			out.append(text, from, at);
			last = out.length();
			out.append(by);
			count++;
		}
		if(count==0) return 0;
		out.append(text, from, text.length());
		if(!isEditable()) return 0;
		if(!out.toString().equals(text)) replaceAsOneEdit(0, text.length(), out.toString());
		select(last, last+by.length());
		return count;
	}

	void savedScript(){
		boolean was = saved;
		saved = true;
		savedText = getText();
		if(parent!=null) parent.getRootPane().putClientProperty("windowModified", Boolean.FALSE);
		if(!was) ScriptEditor.refreshTabHeaders();
	}

	void setCanUndo(){
		SEMenu.undoMenu.setEnabled(true);
	}
	
	ArrayList<String> undobuf = new ArrayList<String>();
	ArrayList<String> redobuf = new ArrayList<String>();
	
	void undoStatus(){
		//SEMenu.undoMenu.setEnabled(undo.canUndo());
		//SEMenu.redoMenu.setEnabled(undo.canRedo());
		SEMenu.undoMenu.setEnabled(undobuf.size()>1);
		SEMenu.redoMenu.setEnabled(redobuf.size()>0);
	}
	
	void undo(){
		if(undobuf.size()>1){
			String str1 = getText();
			String str2 = undobuf.get(undobuf.size()-2);
			int pos = getCaretPosition()+str2.length()-str1.length();
			redobuf.add(str1);
			getDocument().removeDocumentListener(seListener);
			setText(str2);
			undobuf.remove(undobuf.size()-1);
			keptApart = true;
			getDocument().addDocumentListener(seListener);
			undoStatus();
			syncSavedState();
			if(parent!=null) parent.refreshStatus(this);
			scheduleCheckWords();
			handlersMayHaveChanged();
			if(pos>=0 && pos<getText().length()){
				setCaretPosition(pos);
			}
		}
	}
	
	void redo(){
		if(redobuf.size()>0){
			int pos = getCaretPosition();
			String text = redobuf.remove(redobuf.size()-1);
			getDocument().removeDocumentListener(seListener);
			setText(text);
			undobuf.add(text); //(the text shown is the last one kept, as undo expects)
			keptApart = true;
			getDocument().addDocumentListener(seListener);
			undoStatus();
			syncSavedState();
			if(parent!=null) parent.refreshStatus(this);
			scheduleCheckWords();
			handlersMayHaveChanged();
			if(pos<getText().length()){
				setCaretPosition(pos);
			}
		}
	}
	
	
	class SAFocusListener implements FocusListener {
		public void focusGained(FocusEvent e) {
			if(saved) savedScript(); else changedScript();
			undoStatus();
		}
		public void focusLost(FocusEvent e) {
		}
	}
}


class SEMenu {

	/**
	 * 
	 */
	static JMenuItem undoMenu = null;
	static JMenuItem redoMenu = null;

	/** Navigate > Text Size: larger/smaller (⌘⌥= / ⌘⌥-, also ⌘ with the wheel), the usual size, and the sizes to pick. */
	private static JMenu textSizeMenu(int s_opt){
		JMenu sizes = new JMenu(International.t("Text Size"));
		JMenuItem mi;
		sizes.add(mi = new JMenuItem(International.t("Larger Text")));
		mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, s_opt));
		mi.addActionListener(e -> ScriptEditor.setTextSize(step(PCARD.scriptFontSize, +1)));
		sizes.add(mi = new JMenuItem(International.t("Smaller Text")));
		mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, s_opt));
		mi.addActionListener(e -> ScriptEditor.setTextSize(step(PCARD.scriptFontSize, -1)));
		sizes.add(mi = new JMenuItem(International.t("Default Text Size")));
		mi.addActionListener(e -> ScriptEditor.setTextSize(ScriptEditor.DEFAULT_TEXT_SIZE));
		sizes.addSeparator();
		ButtonGroup group = new ButtonGroup();
		ArrayList<JRadioButtonMenuItem> items = new ArrayList<>();
		for(int size : ScriptEditor.TEXT_SIZES){
			JRadioButtonMenuItem r = new JRadioButtonMenuItem(International.t("{0} pt", size));
			r.addActionListener(e -> ScriptEditor.setTextSize(size));
			group.add(r);
			sizes.add(r);
			items.add(r);
		}
		sizes.addMenuListener(new javax.swing.event.MenuListener(){
			public void menuSelected(javax.swing.event.MenuEvent e){
				group.clearSelection();
				for(int i=0; i<items.size(); i++) if(ScriptEditor.TEXT_SIZES[i]==PCARD.scriptFontSize) items.get(i).setSelected(true);
			}
			public void menuDeselected(javax.swing.event.MenuEvent e){}
			public void menuCanceled(javax.swing.event.MenuEvent e){}
		});
		return sizes;
	}

	/** The next size in the list up or down from {@code now} (one point beyond its ends). */
	private static int step(int now, int dir){
		int[] l = ScriptEditor.TEXT_SIZES;
		if(dir>0){ for(int v : l) if(v>now) return v; return now+1; }
		for(int i=l.length-1; i>=0; i--) if(l[i]<now) return l[i];
		return now-1;
	}
	
	public SEMenu(ScriptEditor scriptEditor){
		ActionListener listener=null;
		
		listener = new SEMenuListener();
		
    	// メニューバーの設定
		JMenuBar mb=new JMenuBar();
		scriptEditor.setJMenuBar(mb);
		
		JMenu m;
		JMenuItem mi;
		int s=InputEvent.CTRL_DOWN_MASK;
		if(System.getProperty("os.name").toLowerCase().startsWith("mac os x")){
			s = InputEvent.META_DOWN_MASK;
		}
		int s_opt = s | InputEvent.ALT_DOWN_MASK;
		int s_shift = s | InputEvent.SHIFT_DOWN_MASK;
		boolean mac = System.getProperty("os.name").toLowerCase().startsWith("mac os x");

	    // Fileメニュー
	    m=new JMenu(PCARD.pc.intl.getText("File"));
	    mb.add(m);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Close")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Save")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, s));mi.addActionListener(listener);
	    saveItem = mi;
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Save All")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, s_opt));
	    mi.addActionListener(e -> scriptEditor.saveAll());
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Changes and History…")));
	    mi.addActionListener(e -> scriptEditor.showHistory());
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Edit Scripts in Another Editor…")));
	    mi.addActionListener(e -> ScriptFolder.openInEditor(scriptEditor.stack, scriptEditor));
	    //an AI assistant's hz mcp works on the open stack, the user watching (LiveLink, LIVE-LINK-SPEC-ja.md): HyperZebra's
	    //setting, remembered; each assistant is still asked about once a session
	    final JCheckBoxMenuItem aiItem = new JCheckBoxMenuItem(PCARD.pc.intl.getText("Allow AI Assistant Connections"), LiveLink.isOn());
	    m.add(aiItem);
	    aiItem.addActionListener(e -> {
	    	boolean on = aiItem.isSelected();
	    	String failed = LiveLink.setAllowed(on);
	    	aiItem.setSelected(LiveLink.isOn());
	    	if(failed!=null) scriptEditor.notice(International.t("AI assistants cannot connect: {0}", failed));
	    	else scriptEditor.notice(on ? International.t("AI assistants may connect now (hz mcp --attach, or its attach_app tool); each is asked about once")
	    		: International.t("AI assistant connections are off"));
	    });
	    m.addMenuListener(new javax.swing.event.MenuListener(){
	    	public void menuSelected(javax.swing.event.MenuEvent e){ aiItem.setSelected(LiveLink.isOn()); }
	    	public void menuDeselected(javax.swing.event.MenuEvent e){}
	    	public void menuCanceled(javax.swing.event.MenuEvent e){}
	    });
	    m.addSeparator();
	    //HyperCard's Print Script (Command-P): the selection, or the whole script
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Print Script…")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_P, s));
	    mi.addActionListener(e -> ScriptEditor.printScript(ScriptEditor.selectedArea()));
	    if(!mac){
	    	//HyperCard's Quit HyperCard (Command-Q) is in the script editor's File menu too; on macOS the application menu has it.
	    	//As the card window's Quit: the stack closes (its unsaved scripts asked about) and the launcher comes back
	    	m.addSeparator();
	    	m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Quit")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q, s));
	    	mi.addActionListener(e -> PCARD.quitFromStackWindow());
	    }

	    // Editメニュー
	    m=new JMenu(PCARD.pc.intl.getText("Edit"));
	    mb.add(m);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Undo")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Z, s));mi.addActionListener(listener);
	    undoMenu = mi;
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Redo")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Z, s_shift));mi.addActionListener(listener);
	    redoMenu = mi;
	    m.addSeparator();
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Cut")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_X, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Copy")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Paste")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_V, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Select All")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_A, s));mi.addActionListener(listener);
	    selectAllItem = mi;
	    m.addSeparator();
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Find")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Find Next")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_G, s));mi.addActionListener(listener);
	    findNextItem = mi;
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Find Prev")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_G, s_shift));mi.addActionListener(listener);
	    //HyperCard 2.4's Enter 'Find' String (Command-E, the Mac's Use Selection for Find) and Find Selection (Command-H)
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Use Selection for Find")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_E, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Find Selection")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_H, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Find in Stack…")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F, s_shift));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Replace")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_R, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Replace Next")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_T, s));mi.addActionListener(listener);
	    replaceNextItem = mi;
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Replace Prev")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_T, s_shift));mi.addActionListener(listener);
	   

	    // Scriptメニュー
	    m=new JMenu(PCARD.pc.intl.getText("Script"));
	    mb.add(m);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Edit Card Script")));
	    mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_1, s_opt));
	    mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Edit Background Script")));
	    mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_2, s_opt));
	    mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Edit Stack Script")));
	    mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_3, s_opt));
	    mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Next Window")));
	    mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_L, s));
	    mi.addActionListener(listener); m.addSeparator();
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Comment")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Uncomment")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, s));mi.addActionListener(listener);
	    //日本語(JIS)キーボードでは = は Shift-「-」なので Command-= が VK_EQUALS にならない。Command-Shift-「-」と、
	    //US配列の = の位置にある「^」のキーでも外せるようにする
	    final JMenuItem uncommentItem = mi;
	    Action uncomment = new AbstractAction(){ private static final long serialVersionUID = 1L;
	    	public void actionPerformed(ActionEvent e){ uncommentItem.doClick(0); } };
	    InputMap keys = scriptEditor.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
	    keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, s_shift), "hzUncomment");
	    keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_CIRCUMFLEX, s), "hzUncomment");
	    scriptEditor.getRootPane().getActionMap().put("hzUncomment", uncomment);
	    m.addSeparator();
	    //Complete: called when wanted, never while typing. ⌥Esc on a Mac (Ctrl-Space is the input source switch there,
	    //but it works too where it is free), Ctrl-Space elsewhere; Show Parameters adds Shift
	    KeyStroke completeKey = mac ? KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, InputEvent.ALT_DOWN_MASK) : KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK);
	    KeyStroke paramsKey = mac ? KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK) : KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Complete")));mi.setAccelerator(completeKey);
	    mi.addActionListener(e -> scriptEditor.complete());
	    final JMenuItem completeItem = mi;
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Show Parameters")));mi.setAccelerator(paramsKey);
	    mi.addActionListener(e -> scriptEditor.showParameters());
	    final JMenuItem paramsItem = mi;
	    if(mac){
	    	keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK), "hzComplete");
	    	keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), "hzShowParameters");
	    	scriptEditor.getRootPane().getActionMap().put("hzComplete", new AbstractAction(){ private static final long serialVersionUID = 1L;
	    		public void actionPerformed(ActionEvent e){ completeItem.doClick(0); } });
	    	scriptEditor.getRootPane().getActionMap().put("hzShowParameters", new AbstractAction(){ private static final long serialVersionUID = 1L;
	    		public void actionPerformed(ActionEvent e){ paramsItem.doClick(0); } });
	    }
	    m.addSeparator();
	    //HyperCard's Check Syntax (Command-K; the HyperZebraTalk Reference that had the key moved to Command-Shift-K)
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Check Syntax")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_K, s));mi.addActionListener(listener);
	    m.addSeparator();
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Set Checkpoint")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_D, s));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Clear All Checkpoints")));mi.addActionListener(listener);

	    // Navigateメニュー: the workspace (list, path) and moving between scripts
	    m=new JMenu(PCARD.pc.intl.getText("Navigate"));
	    mb.add(m);
	    //Back to Card: in the IDE the card's tab, else the card window in front (the editor stays open)
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Back to Card")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, s));
	    mi.addActionListener(e -> { if(!GIde.showCard()){ PCARD.pc.toFront(); PCARD.pc.requestFocus(); } });
	    m.addSeparator();
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Back")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_OPEN_BRACKET, s));
	    mi.addActionListener(e -> scriptEditor.navigation.goBack());
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Forward")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_CLOSE_BRACKET, s));
	    mi.addActionListener(e -> scriptEditor.navigation.goForward());
	    final JMenu recentMenu = new JMenu(PCARD.pc.intl.getText("Recent Places"));
	    recentMenu.addMenuListener(new javax.swing.event.MenuListener(){
	    	public void menuSelected(javax.swing.event.MenuEvent e){ recentMenu.removeAll(); scriptEditor.fillRecentMenu(recentMenu); }
	    	public void menuDeselected(javax.swing.event.MenuEvent e){}
	    	public void menuCanceled(javax.swing.event.MenuEvent e){}
	    });
	    m.add(recentMenu);
	    m.addSeparator();
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Jump to Definition")));
	    mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_J, s | InputEvent.CTRL_DOWN_MASK));
	    mi.addActionListener(e -> scriptEditor.jumpToDefinition(ScriptEditor.selectedArea()));
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Reveal in Script List")));
	    mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_J, s_shift));
	    mi.addActionListener(e -> scriptEditor.revealInList());
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Filter Script List")));
	    mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_L, s_opt));
	    mi.addActionListener(e -> { if(!scriptEditor.browser.isVisible()) scriptEditor.setBrowserVisible(true); scriptEditor.browser.focusFilter(); });
	    m.addSeparator();
	    JCheckBoxMenuItem cb;
	    m.add(cb = new JCheckBoxMenuItem(PCARD.pc.intl.getText("Show Script List")));cb.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_0, s));
	    scriptEditor.showListItem = cb;
	    cb.setSelected(scriptEditor.browser.isVisible());
	    final JCheckBoxMenuItem listItem = cb;
	    cb.addActionListener(e -> scriptEditor.setBrowserVisible(listItem.isSelected()));
	    m.add(cb = new JCheckBoxMenuItem(PCARD.pc.intl.getText("Show Message Path")));cb.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_0, s_opt));
	    scriptEditor.showPathItem = cb;
	    cb.setSelected(scriptEditor.pathPanel.isVisible());
	    final JCheckBoxMenuItem pathItem = cb;
	    cb.addActionListener(e -> scriptEditor.setPathVisible(pathItem.isSelected()));
	    m.addSeparator();
	    m.add(textSizeMenu(s_opt));

	    // Debugメニュー
	    m=new JMenu(PCARD.pc.intl.getText("Debug"));
	    mb.add(m);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Step")));mi.addActionListener(listener);
	    stepItem = mi;
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Step Into")));mi.addActionListener(listener);
	    stepIntoItem = mi;
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Step Out")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_9, s));mi.addActionListener(listener);
	    m.addSeparator();
	    //HyperCard's Trace (no key: the called handlers are not shown) and Trace Into (Command-T in the debugger)
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Trace")));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Trace Into")));mi.addActionListener(listener);
	    traceIntoItem = mi;
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Run")));mi.addActionListener(listener);
	    runItem = mi;
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Abort")));mi.addActionListener(listener);
	    abortItem = mi;
	    m.addSeparator();
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Variable Watcher")));mi.addActionListener(listener);
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("Message Watcher")));mi.addActionListener(listener);
	    //the items' keys: HyperZebra's own until the debugger has a script, then HyperCard's (setDebugging)
	    editKeys = new KeyStroke[]{ saveItem.getAccelerator(), selectAllItem.getAccelerator(), findNextItem.getAccelerator(), replaceNextItem.getAccelerator() };
	    ownDebugKeys = new KeyStroke[]{ KeyStroke.getKeyStroke(KeyEvent.VK_7, s), KeyStroke.getKeyStroke(KeyEvent.VK_8, s),
	    		KeyStroke.getKeyStroke(KeyEvent.VK_5, s), KeyStroke.getKeyStroke(KeyEvent.VK_6, s), KeyStroke.getKeyStroke(KeyEvent.VK_PERIOD, s) };
	    hcDebugKeys = new KeyStroke[]{ KeyStroke.getKeyStroke(KeyEvent.VK_S, s), KeyStroke.getKeyStroke(KeyEvent.VK_I, s),
	    		KeyStroke.getKeyStroke(KeyEvent.VK_T, s), KeyStroke.getKeyStroke(KeyEvent.VK_G, s), KeyStroke.getKeyStroke(KeyEvent.VK_A, s) };
	    JMenuItem[] debugItems = debugItems();
	    for(int i=0; i<debugItems.length; i++){
	    	debugItems[i].setAccelerator(ownDebugKeys[i]);
	    	//HyperZebra's own keys go on working while the items show HyperCard's (the root pane: before the menu bar)
	    	final JMenuItem item = debugItems[i];
	    	keys.put(ownDebugKeys[i], "hzDebugKey"+i);
	    	scriptEditor.getRootPane().getActionMap().put("hzDebugKey"+i, new AbstractAction(){ private static final long serialVersionUID = 1L;
	    		@Override public boolean isEnabled(){ return debugging && item.isEnabled(); }
	    		public void actionPerformed(ActionEvent e){ item.doClick(0); } });
	    }

	    // Helpメニュー
	    m=new JMenu(PCARD.pc.intl.getText("Help"));
	    mb.add(m);
	    //Command-Shift-K: Command-K is HyperCard's Check Syntax (the Reference had it before; the Shift is all that changes)
	    m.add(mi = new JMenuItem(PCARD.pc.intl.getText("HyperZebraTalk Reference")));mi.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_K, s_shift));mi.addActionListener(listener);
	}

	/**
	 * The items whose Command keys HyperCard's debugger has. While it has a script (paused at a statement, stepping or
	 * tracing) HyperCard's only working menu is the Debugger menu, so Command-S, -I, -T, -G and -A are Step, Step Into, Trace
	 * Into, Go and Abort; in the editor otherwise they are Save, (nothing), Replace Next, Find Next and Select All, as in
	 * HyperCard's script editor. The debug items have HyperZebra's own keys (Command-7, 8, 5, 6, Period) then.
	 */
	JMenuItem saveItem, selectAllItem, findNextItem, replaceNextItem;
	JMenuItem stepItem, stepIntoItem, traceIntoItem, runItem, abortItem;
	private KeyStroke[] editKeys, ownDebugKeys, hcDebugKeys;
	/** The debug items have HyperCard's keys */
	boolean debugging;

	JMenuItem[] debugItems(){ return new JMenuItem[]{ stepItem, stepIntoItem, traceIntoItem, runItem, abortItem }; }

	/** The debugger has a script (the debug items take HyperCard's keys) or no longer (they give them back) */
	void setDebugging(boolean on){
		if(on==debugging) return;
		debugging = on;
		JMenuItem[] edit = { saveItem, selectAllItem, findNextItem, replaceNextItem };
		JMenuItem[] debug = debugItems();
		//(a key is never on two items at once: the native menu bar shows what the items have)
		if(on){
			for(JMenuItem mi : edit) mi.setAccelerator(null);
			for(int i=0; i<debug.length; i++) debug[i].setAccelerator(hcDebugKeys[i]);
		}else{
			for(int i=0; i<debug.length; i++) debug[i].setAccelerator(ownDebugKeys[i]);
			for(int i=0; i<edit.length; i++) edit[i].setAccelerator(editKeys[i]);
		}
	}
}

//メニュー動作
class SEMenuListener implements ActionListener {
	/** The lines a Comment/Uncomment works on: every line the selection touches, the insertion point's line without one
	 *  (a selection ending at the start of a line leaves that line out). Returns {start, end} without the last newline. */
	static int[] commentLineRange(String text, int start, int end){
		start = Math.max(0, Math.min(start, text.length()));
		end = Math.max(start, Math.min(end, text.length()));
		if(end>start && text.charAt(end-1)=='\n') end--;
		int lineStart = text.lastIndexOf('\n', start-1)+1;
		int lineEnd = text.indexOf('\n', end);
		if(lineEnd<0) lineEnd = text.length();
		return new int[]{lineStart, Math.max(lineStart, lineEnd)};
	}
	/** Puts "-- " after each line's indentation (blank lines stay blank when more than one line is commented). */
	static String commentLines(String lines){
		String[] ary = lines.split("\n", -1);
		StringBuilder out = new StringBuilder();
		for(int i=0; i<ary.length; i++){
			if(i>0) out.append('\n');
			String line = ary[i];
			int indent = indentOf(line);
			if(ary.length>1 && indent==line.length()){ out.append(line); continue; }
			out.append(line, 0, indent).append("-- ").append(line, indent, line.length());
		}
		return out.toString();
	}
	/** Takes the "--" (and one space after it) from the start of each commented line; other lines stay as they are. */
	static String uncommentLines(String lines){
		String[] ary = lines.split("\n", -1);
		StringBuilder out = new StringBuilder();
		for(int i=0; i<ary.length; i++){
			if(i>0) out.append('\n');
			String line = ary[i];
			int indent = indentOf(line);
			if(!line.startsWith("--", indent)){ out.append(line); continue; }
			int after = indent+2;
			if(after<line.length() && line.charAt(after)==' ') after++;
			out.append(line, 0, indent).append(line, after, line.length());
		}
		return out.toString();
	}
	private static int indentOf(String line){
		int i = 0;
		while(i<line.length() && (line.charAt(i)==' ' || line.charAt(i)=='\t' || line.charAt(i)=='　')) i++;
		return i;
	}

	public void actionPerformed (ActionEvent e) {
		String in_cmd = e.getActionCommand();
		String cmd = PCARD.pc.intl.getEngText(in_cmd);
		JTabbedPane tabpane = ScriptEditor.tabPane;
		JViewport vp = (JViewport)((JScrollPane)tabpane.getSelectedComponent()).getComponent(0);
		if(vp.getComponentCount()==0) return;
		ScriptArea area = (ScriptArea)vp.getComponent(0);
		if(cmd.equals("Cut")){
			area.cut();
		}
		if(cmd.equals("Copy")){
			area.copy();
		}
		if(cmd.equals("Paste")){
			area.paste();
		}
		if(cmd.equals("Select All")){
			area.selectAll();
		}
		if(cmd.equals("Undo")){
			area.undo();
			area.undoStatus();
		}
		if(cmd.equals("Redo")){
			area.redo();
			area.undoStatus();
		}
		if(cmd.equals("Find")){
			new FindDialog(area.parent);
			cmd = FindDialog.clicked;
		}
		if(cmd.equals("Use Selection for Find") || cmd.equals("Find Selection")){
			//HyperCard's Enter 'Find' String (Command-E) puts the selection into the find string; Find Selection (Command-H)
			//then finds its next occurrence
			String sel = area.getSelectedText();
			if(sel==null || sel.isEmpty()){
				java.awt.Toolkit.getDefaultToolkit().beep();
				return;
			}
			area.parent.FindStr = sel;
			if(cmd.equals("Use Selection for Find")) return;
			cmd = "Find Next";
		}
		if(cmd.equals("Find in Stack…")){
			String sel = area.getSelectedText();
			if(sel!=null && !sel.isEmpty() && sel.indexOf('\n')<0) area.parent.FindStr = sel;
			area.parent.showFindInStack();
			return;
		}
		if(cmd.equals("Find Next")){
			if(!area.findNext(area.parent.FindStr)) java.awt.Toolkit.getDefaultToolkit().beep();
		}
		if(cmd.equals("Find Prev")){
			if(!area.findPrev(area.parent.FindStr)) java.awt.Toolkit.getDefaultToolkit().beep();
		}
		if(cmd.equals("Replace")){
			new ReplaceDialog(area.parent);
			cmd = ReplaceDialog.clicked;
		}
		if(cmd.equals("Replace Next")){
			if(!area.replaceNext(area.parent.FindStr, area.parent.ReplaceStr)) java.awt.Toolkit.getDefaultToolkit().beep();
		}
		if(cmd.equals("Replace Prev")){
			if(!area.replacePrev(area.parent.FindStr, area.parent.ReplaceStr)) java.awt.Toolkit.getDefaultToolkit().beep();
		}
		if(cmd.equals("Replace All")){
			if(area.replaceAll(area.parent.FindStr, area.parent.ReplaceStr)==0) java.awt.Toolkit.getDefaultToolkit().beep();
		}
		if(cmd.equals("Close")){
			ScriptEditor.closeTab(tabpane.getSelectedComponent());
		}
		if(cmd.equals("Save")){
			ScriptEditor.saveScript(area);
		}

		{
			OObject obj = area.object;
			
			if(cmd.equals("Edit Card Script")){
				OCard cd = PCARD.pc.stack.curCard;
				if(obj.objectType.equals("card")) cd = (OCard)obj;
				else if(obj.parent!=null && obj.parent.objectType.equals("card")) cd = (OCard)obj.parent;
				ScriptEditor.openScriptEditor(PCARD.pc.stack.pcard, cd);
			}
			if(cmd.equals("Edit Background Script")){
				OBackground bg = PCARD.pc.stack.curCard.bg;
				if(obj.objectType.equals("background")) bg = (OBackground)obj;
				else if(obj.objectType.equals("card")) bg = ((OCard)obj).bg;
				else if(obj.parent!=null && obj.parent.objectType.equals("background")) bg = (OBackground)obj.parent;
				ScriptEditor.openScriptEditor(PCARD.pc.stack.pcard, bg);
			}
			if(cmd.equals("Edit Stack Script")){
				ScriptEditor.openScriptEditor(PCARD.pc.stack.pcard, PCARD.pc.stack);
			}
		}
		
		if(cmd.equals("Next Window")){
			PCARD.pc.stack.pcard.toFront();
		}
		if(cmd.equals("Comment") || cmd.equals("Uncomment")){
			//選択範囲が掛かる行全部(選択が無ければ挿入ポイントの行)を、行単位で置き換える(全体の setText だと Undo と表示位置が失われる)
			if(!area.isEditable()) return;
			String text = area.getText();
			int[] range = commentLineRange(text, area.getSelectionStart(), area.getSelectionEnd());
			String lines = text.substring(range[0], range[1]);
			String changed = cmd.equals("Comment") ? commentLines(lines) : uncommentLines(lines);
			if(changed.equals(lines)) return;
			area.select(range[0], range[1]);
			area.replaceSelection(changed);
			area.select(range[0], range[0]+changed.length());
		}
		if(cmd.equals("Set Checkpoint")){
			area.toggleCheckpoint(area.caretLine());
		}
		if(cmd.equals("Clear All Checkpoints")){
			area.clearCheckpoints();
		}
		if(cmd.equals("Step")){
			ScriptDebugger.stepOver();
		}
		if(cmd.equals("Step Into")){
			ScriptDebugger.stepInto();
		}
		if(cmd.equals("Step Out")){
			ScriptDebugger.stepOut();
		}
		if(cmd.equals("Trace")){
			ScriptDebugger.trace();
		}
		if(cmd.equals("Trace Into")){
			ScriptDebugger.traceInto();
		}
		if(cmd.equals("Go") || cmd.equals("Run") || cmd.equals("Abort")){
			if(cmd.equals("Abort")) ScriptDebugger.abort(); else ScriptDebugger.go();
			//the debugger lets the script go: Command-S, -G, -T, -A are the editor's again (a checkpoint takes them back)
			ScriptEditor.debuggerKeys(false);
		}
		if(cmd.equals("Check Syntax")){
			area.checkSyntax();
		}
		if(cmd.equals("Variable Watcher")){
			if(VariableWatcher.watcherWindow!=null){
				VariableWatcher.watcherWindow.setVisible(true);
				VariableWatcher.refresh();
			}
		}
		if(cmd.equals("HyperZebraTalk Reference")){
			area.parent.showReference();
			return;
		}
		if(cmd.equals("Message Watcher")){
			if(MessageWatcher.watcherWindow!=null){
				MessageWatcher.watcherWindow.setVisible(true);
				MessageWatcher.watcherWindow.setTable(TTalk.talk.messageRingArray, TTalk.talk.objectRingArray, TTalk.talk.ringCnt);
			}
		}
	}
}

class FindDialog extends JDialog implements ActionListener {
	/**
	 * 
	 */
	private static final long serialVersionUID = 1L;
	/** The command of the button that closed the dialog; "" when it was closed without one */
	static String clicked="";
	JTextField area;
	
	FindDialog(ScriptEditor owner) {
		super(owner,true);
		clicked = "";
		setTitle(PCARD.pc.intl.getDialogText("Find String"));
		getContentPane().setLayout(new BorderLayout());

		//パネルを追加する
		JPanel topPanel = new JPanel();
		//topPanel.setLayout(new FlowLayout(FlowLayout.LEFT));
		getContentPane().add("North",topPanel);
		JPanel btmPanel = new JPanel();
		btmPanel.setLayout(new FlowLayout(FlowLayout.RIGHT));
		getContentPane().add("South",btmPanel);

		String text = owner.FindStr;
		area = new JTextField(text);
		area.setPreferredSize(new Dimension(380, 28));
		//area.setSize(380, 20);
		//area.setMargin(new Insets(16,16,16,16));
		//area.setLineWrap(true);
		//area.setBorder(new LineBorder(Color.BLACK));
		topPanel.add(area);
		
		JButton btn1 = new JButton(PCARD.pc.intl.getDialogText("Find Prev"));
		btn1.setActionCommand("Find Prev"); //(the command stays English in every language)
		btn1.addActionListener(this);
		btmPanel.add(btn1);
		
		JButton btn2 = new JButton(PCARD.pc.intl.getDialogText("Find Next"));
		btn2.setActionCommand("Find Next"); //(the command stays English in every language)
		btn2.addActionListener(this);
		btmPanel.add(btn2);
		getRootPane().setDefaultButton(btn2);

		DialogPlace.center(this, owner, 400, area.getPreferredSize().height+80, 40);
		setResizable(false);
		setVisible(true);
	}
	
	public void actionPerformed(ActionEvent e) {
		clicked=e.getActionCommand();
		((ScriptEditor)getOwner()).FindStr = area.getText();
		this.dispose();
	}
}

class ReplaceDialog extends JDialog implements ActionListener {
	/**
	 * 
	 */
	private static final long serialVersionUID = 1L;
	/** The command of the button that closed the dialog; "" when it was closed without one */
	static String clicked="";
	JTextField area1;
	JTextField area2;
	
	ReplaceDialog(ScriptEditor owner) {
		super(owner,true);
		clicked = "";
		setTitle(PCARD.pc.intl.getDialogText("Replace String"));
		getContentPane().setLayout(new BorderLayout());

		//パネルを追加する
		JPanel topPanel = new JPanel();
		topPanel.setLayout(new FlowLayout(FlowLayout.CENTER));
		topPanel.setPreferredSize(new Dimension(380, 60));
		getContentPane().add("North",topPanel);
		JPanel btmPanel = new JPanel();
		btmPanel.setLayout(new FlowLayout(FlowLayout.RIGHT));
		getContentPane().add("South",btmPanel);

		String text1 = owner.FindStr;
		area1 = new JTextField(text1);
		area1.setPreferredSize(new Dimension(380, 28));
		//area1.setMargin(new Insets(8,16,8,16));
		//area1.setLineWrap(true);
		//area1.setBorder(new LineBorder(Color.BLACK));
		topPanel.add(area1);
		
		
		String text2 = owner.ReplaceStr;
		area2 = new JTextField(text2);
		area2.setPreferredSize(new Dimension(380, 28));
		//area2.setMargin(new Insets(8,16,8,16));
		//area2.setLineWrap(true);
		//area2.setBorder(new LineBorder(Color.BLACK));
		area2.transferFocus();
		topPanel.add(area2);
		topPanel.add(area1);

		//タブキーによる移動
        Set<KeyStroke> 
        strokes = new HashSet<KeyStroke>(Arrays.asList(KeyStroke.getKeyStroke("pressed TAB")));
        area1.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, strokes);
        strokes = new HashSet<KeyStroke>(Arrays.asList(KeyStroke.getKeyStroke("pressed TAB")));
        area2.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, strokes);
		
		JButton btn3 = new JButton(PCARD.pc.intl.getDialogText("Replace All"));
		btn3.setActionCommand("Replace All"); //(the command stays English in every language)
		btn3.addActionListener(this);
		btmPanel.add(btn3);
		
		JButton btn1 = new JButton(PCARD.pc.intl.getDialogText("Replace Prev"));
		btn1.setActionCommand("Replace Prev"); //(the command stays English in every language)
		btn1.addActionListener(this);
		btmPanel.add(btn1);
		
		JButton btn2 = new JButton(PCARD.pc.intl.getDialogText("Replace Next"));
		btn2.setActionCommand("Replace Next"); //(the command stays English in every language)
		btn2.addActionListener(this);
		btmPanel.add(btn2);
		getRootPane().setDefaultButton(btn2);

		DialogPlace.center(this, owner, 400, area1.getPreferredSize().height*2+110, 55);
		setResizable(false);
		setVisible(true);
	}
	
	public void actionPerformed(ActionEvent e) {
		clicked=e.getActionCommand();
		((ScriptEditor)getOwner()).FindStr = area1.getText();
		((ScriptEditor)getOwner()).ReplaceStr = area2.getText();
		this.dispose();
	}
}
