import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * The stack's own shaders written as text (SHADER-SPEC-ja.md §5.1, §5.3, H2): a list of them, the chosen one's text, and its
 * problems (an error, then warnings) with their lines - a click on one goes to its line. Every change that makes a shader is
 * applied at once (StackShaders3D.create: what chose it draws the new one, the card's 3D drawn again); one with an error is
 * not, and the problems say why. Such a text is kept while the window is open (another shader chosen and this one again), and
 * closing the window or the stack asks about it. Delete is a step of the card's Undo. New makes one from a starting text or a copy of a built-in one; Revert puts back the text the
 * shader had when it was opened here.
 */
final class ShaderEditorWindow extends JDialog implements IdeHostable, UnappliedEdits {
	// the single-window IDE (GIde) shows it in the strip below the card (the card's 3D it draws stays in view), or as a tab
	@Override public void setVisible(boolean visible){
		if(visible&&GIde.showHosted(this))return;
		if(!visible&&GIde.isHosted(this))GIde.unhost(this);
		super.setVisible(visible);
	}
	@Override public void toFront(){ if(GIde.showHosted(this))return; super.toFront(); }
	@Override public void superSetVisible(boolean visible){ super.setVisible(visible); }
	@Override public void dispose(){
		if(apply.isRunning()){ apply.stop(); applyNow(); } // (closed by its tab's close box: the last typing still made)
		GIde.unhost(this);
		super.dispose();
	}
	@Override public boolean belongsTo(OStack s){ return s==stack; }
	@Override public boolean dockable(){ return true; }
	@Override public boolean dockFirst(){ return true; }
	@Override public int dockHeight(){ return 320; }

	private static ShaderEditorWindow window;

	/** Opens the window on the stack's shader of that name (null: the first) */
	static void open(OStack st,String name){
		if(st==null)return;
		if(window!=null&&window.isDisplayable()&&window.stack!=st)window.dispose(); // (another stack's)
		if(window==null||!window.isDisplayable()||window.stack!=st)window=new ShaderEditorWindow(st);
		window.fillList(name);
		window.setVisible(true);
		window.toFront();
	}
	/** Objects menu: the current stack's */
	static void open(){ if(PCARD.pc!=null&&PCARD.pc.stack!=null)open(PCARD.pc.stack,null); }

	/** The user has typed in the stack's shader of that name here and it is not applied yet (an AI assistant's change waits: LiveLinkTools) */
	static boolean editingUnapplied(OStack st,String name){
		ShaderEditorWindow w=window;
		return w!=null&&w.isDisplayable()&&w.stack==st&&w.editing!=null&&name!=null&&w.editing.equalsIgnoreCase(name.trim())&&w.apply.isRunning();
	}
	/** The stack's shaders were changed elsewhere (an AI assistant over the live link): the list as the stack has them, and the text of the one shown */
	static void changedElsewhere(OStack st){
		ShaderEditorWindow w=window;
		if(w==null||!w.isDisplayable()||w.stack!=st||w.apply.isRunning())return;
		w.fillList(w.editing);
	}

	/**
	 * A copy of a built-in shader made in the stack (its text with another name: "toon copy"), its name; null when it could
	 * not be made (told). The standard shader gives the short example ("shader"); a name the stack has no shader of (one given
	 * up) is made again from it.
	 */
	static String copyOf(OStack st,String shader){
		String from=shader==null||shader.isBlank()?"standard":shader.trim();
		int id=Shaders3D.id(from);
		// (standard has nothing to copy: the short example, "shader")
		String name=id==0?StackShaders3D.of(st).unusedName(International.t("shader")):id>0?StackShaders3D.of(st).unusedName(International.t("{0} copy",from)):from;
		try{ return StackShaders3D.create(st,name,StackShaders3D.builtInText(id>0?from:"",name)); }
		catch(xTalkException e){ new GDialog(PCARD.pc,e.getMessage(),null,"OK",null,null); return null; }
	}

	private final OStack stack;
	private final DefaultListModel<String> names=new DefaultListModel<>();
	private final JList<String> list=new JList<>(names);
	private final JTextArea text=new JTextArea(18,52);
	private final DefaultListModel<ShaderText3D.Problem> problems=new DefaultListModel<>();
	private final JList<ShaderText3D.Problem> problemList=new JList<>(problems);
	private final JLabel state=new JLabel(" ");
	private final JButton delete=new JButton(International.t("Delete")),revert=new JButton(International.t("Revert"));
	/** the text each shader had when it was first opened here (Revert) */
	private final Map<String,String> opened=new HashMap<>();
	private String editing;
	/** the text of the shader shown as the stack has it (or as it was last made from the one here) */
	private String applied;
	/** the texts that make no shader (an error), by the shader's name: they are not in the stack */
	private final Map<String,String> drafts=new HashMap<>();
	private static String key(String name){ return name.toLowerCase(java.util.Locale.ROOT); }
	private boolean filling;
	/** What was typed in the text shown (Command-Z, Shift-Command-Z); another shader's text starts anew */
	private final javax.swing.undo.UndoManager typed=new javax.swing.undo.UndoManager();
	private javax.swing.undo.CompoundEdit reverting;
	private final Timer apply=new Timer(300,e->applyNow());

	private ShaderEditorWindow(OStack st){
		super(PCARD.pc,International.t("Shaders"),false);
		this.stack=st;
		setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
		addWindowListener(new java.awt.event.WindowAdapter(){
			@Override public void windowClosing(java.awt.event.WindowEvent e){ requestClose(); }
		});
		apply.setRepeats(false);

		// ---- left: the stack's shaders, New from a built-in one, Delete
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.getAccessibleContext().setAccessibleName(International.t("The stack's shaders"));
		list.addListSelectionListener(e->{ if(!filling&&!e.getValueIsAdjusting())show(list.getSelectedValue()); });
		String[] builtIn=Shaders3D.NAMES.clone();
		String[] from=new String[builtIn.length];
		for(int i=0;i<builtIn.length;i++)from[i]=i==0?International.t("A short example"):Look3DNames.shader(builtIn[i]);
		JComboBox<String> start=new JComboBox<>(from);
		start.setToolTipText(International.t("What the new shader starts from: a copy of a built-in one, or a short example"));
		JButton make=new JButton(International.t("New"));
		make.addActionListener(e->{
			String made=copyOf(stack,builtIn[Math.max(0,start.getSelectedIndex())]);
			if(made!=null)fillList(made);
		});
		delete.setToolTipText(International.t("Models that chose it are drawn as if they chose none until one of its name is made again"));
		delete.addActionListener(e->{
			if(editing!=null)deleteShader(editing);
		});
		JPanel newRow=new JPanel(new FlowLayout(FlowLayout.LEFT,4,2));
		newRow.add(start); newRow.add(make);
		JPanel left=new JPanel(new BorderLayout(0,4));
		left.add(new JLabel(International.t("The stack's shaders:")),BorderLayout.NORTH);
		left.add(new JScrollPane(list),BorderLayout.CENTER);
		JPanel leftButtons=new JPanel(new BorderLayout());
		leftButtons.add(newRow,BorderLayout.NORTH);
		JPanel del=new JPanel(new FlowLayout(FlowLayout.LEFT,4,2));
		del.add(delete);
		leftButtons.add(del,BorderLayout.SOUTH);
		left.add(leftButtons,BorderLayout.SOUTH);
		left.setBorder(BorderFactory.createEmptyBorder(8,10,4,4));
		left.setPreferredSize(new Dimension(230,0));

		// ---- right: the text with its line numbers, its problems below
		Font code=new Font(PCARD.scriptFont==null||PCARD.scriptFont.isEmpty()?Font.MONOSPACED:PCARD.scriptFont,Font.PLAIN,Math.max(11,PCARD.scriptFontSize));
		text.setFont(code);
		text.setTabSize(2);
		text.setMargin(new java.awt.Insets(2,6,2,4));
		text.getAccessibleContext().setAccessibleName(International.t("Shader text"));
		text.getDocument().addDocumentListener(new DocumentListener(){
			public void insertUpdate(DocumentEvent e){ edited(); }
			public void removeUpdate(DocumentEvent e){ edited(); }
			public void changedUpdate(DocumentEvent e){}
		});
		text.getDocument().addUndoableEditListener(e->{
			if(filling)return;
			if(reverting!=null)reverting.addEdit(e.getEdit()); else typed.addEdit(e.getEdit());
		});
		int command=java.awt.GraphicsEnvironment.isHeadless()?java.awt.event.InputEvent.CTRL_DOWN_MASK:java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		key("undoTyping",KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_Z,command),()->{ if(typed.canUndo())typed.undo(); });
		key("redoTyping",KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_Z,command|java.awt.event.InputEvent.SHIFT_DOWN_MASK),()->{ if(typed.canRedo())typed.redo(); });
		JScrollPane textScroll=new JScrollPane(text);
		textScroll.setRowHeaderView(new LineNumbers(text));
		problemList.setVisibleRowCount(4);
		problemList.getAccessibleContext().setAccessibleName(International.t("Problems"));
		problemList.setCellRenderer((l,p,i,sel,focus)->{
			JLabel c=new JLabel((p.warning?"⚠ ":"✖ ")+International.t("Line {0}: {1}",String.valueOf(p.line),p.message));
			c.setOpaque(true);
			c.setBorder(BorderFactory.createEmptyBorder(1,4,1,4));
			c.setBackground(sel?l.getSelectionBackground():l.getBackground());
			c.setForeground(sel?l.getSelectionForeground():p.warning?l.getForeground():new Color(0xC0,0x20,0x20));
			return c;
		});
		problemList.addListSelectionListener(e->{
			ShaderText3D.Problem p=problemList.getSelectedValue();
			if(p==null||e.getValueIsAdjusting())return;
			try{ text.setCaretPosition(text.getLineStartOffset(Math.max(0,Math.min(text.getLineCount()-1,p.line-1)))); }
			catch(javax.swing.text.BadLocationException x){}
			text.requestFocusInWindow();
		});
		JPanel right=new JPanel(new BorderLayout(0,4));
		JSplitPane textAndProblems=new JSplitPane(JSplitPane.VERTICAL_SPLIT,textScroll,new JScrollPane(problemList));
		textAndProblems.setResizeWeight(0.85);
		textAndProblems.setBorder(null);
		right.add(textAndProblems,BorderLayout.CENTER);
		right.add(state,BorderLayout.SOUTH);
		right.setBorder(BorderFactory.createEmptyBorder(8,4,4,10));

		JSplitPane both=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,left,right);
		both.setBorder(null);
		getContentPane().add(both,BorderLayout.CENTER);

		JButton close=new JButton(International.t("Close"));
		revert.setToolTipText(International.t("The text the shader had when it was opened here"));
		revert.addActionListener(e->{
			String was=editing==null?null:opened.get(editing.toLowerCase(java.util.Locale.ROOT));
			if(was==null||was.equals(text.getText()))return;
			reverting=new javax.swing.undo.CompoundEdit();
			try{ text.setText(was); }finally{ reverting.end(); typed.addEdit(reverting); reverting=null; } // (one Undo)
			applyNow();
		});
		close.addActionListener(e->requestClose());
		JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT));
		buttons.add(revert); buttons.add(close);
		getContentPane().add(buttons,BorderLayout.SOUTH);
		getRootPane().setDefaultButton(close);
		// (a script may have made or given up shaders while it was behind)
		addWindowFocusListener(new java.awt.event.WindowAdapter(){
			@Override public void windowGainedFocus(java.awt.event.WindowEvent e){ refreshList(); }
		});
		// (in the IDE it is never the window with the focus)
		ListFollower.follow(this,list,()->StackShaders3D.of(stack).entries().stream().map(StackShaders3D.Entry::name).toList(),()->{ if(!apply.isRunning())refreshList(); });
		pack();
		setLocationRelativeTo(PCARD.pc);
	}

	private void key(String name,KeyStroke stroke,Runnable does){
		text.getInputMap().put(stroke,name);
		text.getActionMap().put(name,new javax.swing.AbstractAction(){
			@Override public void actionPerformed(java.awt.event.ActionEvent e){ does.run(); }
		});
	}

	/** The list again, that shader chosen (null: the one being edited, else the first) */
	private void fillList(String select){
		filling=true;
		try{
			names.clear();
			for(StackShaders3D.Entry e:StackShaders3D.of(stack).entries())names.addElement(e.name());
			String want=select!=null?select:editing;
			int at=-1;
			for(int i=0;i<names.size();i++)if(names.get(i).equalsIgnoreCase(want==null?"":want))at=i;
			if(at<0&&!names.isEmpty())at=0;
			list.setSelectedIndex(at);
		}finally{ filling=false; }
		show(list.getSelectedValue());
	}
	/** Made or given up elsewhere: the list as the stack has it, the text kept */
	private void refreshList(){
		java.util.List<String> now=new java.util.ArrayList<>();
		for(StackShaders3D.Entry e:StackShaders3D.of(stack).entries())now.add(e.name());
		java.util.List<String> shown=new java.util.ArrayList<>();
		for(int i=0;i<names.size();i++)shown.add(names.get(i));
		if(!now.equals(shown))fillList(editing!=null&&now.stream().anyMatch(n->n.equalsIgnoreCase(editing))?editing:null);
	}

	private void show(String name){
		keepDraft();
		StackShaders3D.Entry e=name==null?null:StackShaders3D.of(stack).get(name);
		editing=e==null?null:e.name();
		applied=e==null?null:e.text;
		String draft=e==null?null:drafts.get(key(e.name()));
		filling=true;
		try{ text.setText(e==null?"":draft!=null?draft:e.text); text.setCaretPosition(0); }finally{ filling=false; }
		typed.discardAllEdits();
		text.setEnabled(e!=null);
		delete.setEnabled(e!=null);
		revert.setEnabled(e!=null);
		if(e!=null)opened.putIfAbsent(e.name().toLowerCase(java.util.Locale.ROOT),e.text);
		lint();
		if(e!=null&&draft==null&&e.error!=null&&e.graph()!=null)state.setText(International.t("This text is from a later HyperZebra: drawn with the shader saved with it"));
		else if(e==null)state.setText(International.t("Make a shader with New. Models choose it by its name in their info."));
	}

	private void edited(){ if(!filling&&editing!=null)apply.restart(); }

	/** The typing is made into the shader now; a text with an error is kept for when its shader is chosen again */
	private void keepDraft(){
		if(apply.isRunning()){ apply.stop(); applyNow(); }
		if(editing==null)return;
		if(text.getText().equals(applied))drafts.remove(key(editing)); else drafts.put(key(editing),text.getText());
	}
	/** The stack's shaders whose text here has an error, so is not in the stack */
	private List<String> notApplied(){
		keepDraft();
		List<String> list=new java.util.ArrayList<>();
		for(StackShaders3D.Entry e:StackShaders3D.of(stack).entries())if(drafts.containsKey(key(e.name())))list.add(e.name());
		return list;
	}
	@Override public String unapplied(){
		StringBuilder s=new StringBuilder();
		for(String n:notApplied())s.append(s.length()>0?"\n":"").append(n).append(" — ").append(International.t("Not applied: the text has an error"));
		return s.length()==0?null:s.toString();
	}
	/** What has an error can't be: the first of them is shown */
	@Override public boolean applyEdits(){
		List<String> left=notApplied();
		if(left.isEmpty())return true;
		fillList(left.get(0));
		return false;
	}
	/** The texts as the stack has them */
	@Override public void dropEdits(){
		apply.stop();
		drafts.clear();
		if(editing==null)return;
		filling=true;
		try{ text.setText(applied); }finally{ filling=false; }
		typed.discardAllEdits();
		show(editing);
	}
	/** Close, the close box, the tab's close box: asked first when a text has an error (it goes with the window) */
	private void requestClose(){
		String edits=unapplied();
		if(edits!=null){
			if(UnappliedQuestion.ask(getContentPane().isShowing()?getContentPane():text,getTitle(),edits,false,true)!=UnappliedQuestion.DONT_APPLY){ applyEdits(); return; }
			dropEdits();
		}
		dispose();
	}

	/** The shader given up, one step of the card's Undo */
	private void deleteShader(String name){
		keepDraft();
		StackShaders3D all=StackShaders3D.of(stack);
		StackShaders3D.Entry e=all.get(name);
		if(e==null)return;
		ShaderGraph3D graph=e.graph();
		int at=all.entries().indexOf(e);
		try{ StackShaders3D.delete(stack,name); }
		catch(xTalkException x){ new GDialog(PCARD.pc,x.getMessage(),null,"OK",null,null); return; }
		AuthoringUndo.commitStep(new AuthoringUndo.Step(){
			@Override public void undo(){
				if(!all.putBack(e,at,graph))return;
				again(e.name());
			}
			@Override public void redo(){
				if(all.get(e.name())!=e)return;
				all.remove(e.name());
				again(null);
			}
			private void again(String shown){
				stack.changed=true;
				Scene3DLook.redraw(stack);
				if(window!=null&&window.isDisplayable()&&window.stack==stack)window.fillList(shown);
			}
		});
		editing=null;
		fillList(null);
	}

	/** Its problems as the text is now; true when it has no error */
	private boolean lint(){
		problems.clear();
		boolean ok=true;
		if(editing==null){ state.setText(" "); return false; }
		List<ShaderText3D.Problem> found=ShaderText3D.lint(text.getText());
		for(ShaderText3D.Problem p:found){ problems.addElement(p); if(!p.warning)ok=false; }
		state.setText(ok?International.t("Applied"):International.t("Not applied: the text has an error"));
		return ok;
	}
	/** The text made into the shader (when it has no error): what chose it draws the new one */
	private void applyNow(){
		if(editing==null||!lint())return;
		String now=text.getText();
		StackShaders3D.Entry e=StackShaders3D.of(stack).get(editing);
		if(e!=null&&now.equals(e.text)&&e.error==null){ applied=now; return; }
		try{ StackShaders3D.create(stack,editing,now); applied=now; }
		catch(xTalkException x){ state.setText(x.getMessage()); }
	}

	/** The line numbers beside the text */
	private static final class LineNumbers extends JComponent {
		private final JTextArea area;
		LineNumbers(JTextArea area){
			this.area=area;
			setFont(area.getFont());
			area.getDocument().addDocumentListener(new DocumentListener(){
				public void insertUpdate(DocumentEvent e){ changed(); }
				public void removeUpdate(DocumentEvent e){ changed(); }
				public void changedUpdate(DocumentEvent e){}
			});
		}
		private void changed(){ revalidate(); repaint(); }
		@Override public Dimension getPreferredSize(){
			FontMetrics fm=getFontMetrics(getFont());
			int digits=Math.max(2,String.valueOf(area.getLineCount()).length());
			return new Dimension(fm.charWidth('0')*digits+12,area.getPreferredSize().height);
		}
		@Override protected void paintComponent(Graphics g){
			Rectangle clip=g.getClipBounds();
			Color bg=UIManager.getColor("Panel.background");
			g.setColor(bg==null?new Color(0xF2F2F2):bg);
			g.fillRect(clip.x,clip.y,clip.width,clip.height);
			g.setColor(Color.GRAY);
			g.setFont(getFont());
			FontMetrics fm=g.getFontMetrics();
			int h=fm.getHeight(),top=area.getInsets().top;
			int first=Math.max(0,(clip.y-top)/h),last=Math.min(area.getLineCount()-1,(clip.y+clip.height-top)/h+1);
			for(int i=first;i<=last;i++){
				String n=String.valueOf(i+1);
				g.drawString(n,getWidth()-6-fm.stringWidth(n),top+i*h+fm.getAscent());
			}
		}
	}
}
