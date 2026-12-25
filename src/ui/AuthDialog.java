import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

//情報ダイアログに関するコード

//   ツールそのものの機能はGUI.javaのButtonGUIなどにあります



public class AuthDialog extends JDialog
{
		/**
	 * 
	 */
	private static final long serialVersionUID = 1L;
	static AuthDialog authDialog;
	static OObject object;
	/** The right side of the window: the settings of the object shown (the part list is on the left, PartNavigator). */
	static JPanel body;

	private AuthDialog(Frame owner, String type, OObject obj) {
		super(owner,false);
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		
		addWindowListener(new WindowAdapter() {
			public void windowClosing(WindowEvent e) {
				authDialog = null;
			}
		});
	}
	
	static void openAuthDialog(Frame owner, String type, OObject obj) {
		//the IDE's inspector: the form is built with its text at the IDE's size (Tool > IDE Size), so that it measures its rows
		//for the size it is shown at
		if(GIde.hostsInspector()){ IdeScale.building(() -> buildAuthDialog(owner, type, obj)); return; }
		buildAuthDialog(owner, type, obj);
	}

	private static void buildAuthDialog(Frame owner, String type, OObject obj) {
		if(PCARD.pc.stack==null || PCARD.pc.stack.curCard==null){
			return;
		}
		
		boolean newOpen = false;
		if(authDialog==null){
			newOpen = true;
			authDialog = new AuthDialog(owner, type, obj);
		}
		else{
			authDialog.getContentPane().removeAll();
		}
		
		object = obj;

		//右側(設定)は幅wのパネルを縦に並べる。左側は部品一覧(PartNavigator)
		body = new JPanel(new FlowLayout());

		JLabel label;
		JTextField jfield;
		JCheckBox check;
		JComboBox popup;
		JButton jbtn;
		JPanel actionPanel=null;

		//2列のチェックボックスが切れない幅にする(「アイコンの縦横比を維持」は320幅の半分に収まらない)
		//the IDE's inspector is a narrow pane: a narrower form, its check boxes one to a row (GIde.showInspector)
		int w=GIde.hostsInspector() ? GIde.inspectorWidth() : 320;
		int h=480;
		authDialog.setTitle(PCARD.pc.intl.getDialogText(
				type.equals("button") ? "Button Info" : type.equals("field") ? "Field Info" : type.equals("panel") ? "Panel Info" : type.equals("card") ? "Card Info"
				: type.equals("background") ? "Background Info" : "Stack Info"));
		if(type.equals("shape")) authDialog.setTitle(International.tc("shape","Shape Info"));
		
		//button, field, shape: one form, laid out alike for the three (InspectorForm)
		if(type.equals("button") || type.equals("field") || type.equals("shape")){
			body.add(partForm(obj, w));
		}

		//card
		if(type.equals("card")){
			OCard ocard = (OCard)obj;
			AuthCardListener cardlistener = new AuthCardListener();
			
			//パネルを追加する
			{
				JPanel namePanel = new JPanel(new BorderLayout(px(6), 0)); //the field takes what the label leaves
				namePanel.setBorder(javax.swing.BorderFactory.createEmptyBorder(2, px(4), 2, px(4)));
				body.add(namePanel);
				
				label = new JLabel(PCARD.pc.intl.getDialogText("Card Name:"));
				namePanel.add(label, BorderLayout.WEST);
				jfield = new JTextField(ocard.name);
				jfield.setName("name");
				AuthTextListener listener = new AuthTextListener(jfield);
				jfield.getDocument().addDocumentListener(listener);
				namePanel.add(jfield, BorderLayout.CENTER);
				
				namePanel.setPreferredSize(new Dimension(w, jfield.getPreferredSize().height+4));
			}
			
			//パネルを追加する
			{
				JPanel infoPanel = new JPanel();
				infoPanel.setLayout(new FlowLayout(FlowLayout.LEFT));
				body.add(infoPanel);
				
				String typeStr = "";
				typeStr = PCARD.pc.intl.getDialogText("Card ");
				label = new JLabel(typeStr+PCARD.pc.intl.getDialogText("ID: ")+ocard.id);
				label.setPreferredSize(new Dimension(w-10, label.getPreferredSize().height));
				infoPanel.add(label);
				label = new JLabel(typeStr+PCARD.pc.intl.getDialogText("Number: ")+ocard.stack.GetNumberof(ocard) 
						+ " / " + (ocard.stack.GetCardListSize()));
				label.setPreferredSize(new Dimension(w-10, label.getPreferredSize().height));
				infoPanel.add(label);
				
				infoPanel.setPreferredSize(new Dimension(w, px(24*2)));
			}
			
			//パネルを追加する
			{
				JPanel propPanel = new JPanel();
				propPanel.setLayout(new GridLayout(4,1));
				body.add(propPanel);
		
				check = new JCheckBox(PCARD.pc.intl.getDialogText("Show picture"));
				check.setSelected(ocard.showPict);
				check.addActionListener(cardlistener);
				propPanel.add(check);
				check = new JCheckBox(PCARD.pc.intl.getDialogText("Marked"));
				check.setSelected(ocard.marked);
				check.addActionListener(cardlistener);
				propPanel.add(check);
				check = new JCheckBox(PCARD.pc.intl.getDialogText("Don't search"));
				check.setSelected(ocard.dontSearch);
				check.addActionListener(cardlistener);
				propPanel.add(check);
				check = new JCheckBox(PCARD.pc.intl.getDialogText("Can't delete"));
				check.setSelected(ocard.cantDelete);
				check.addActionListener(cardlistener);
				propPanel.add(check);
				
				propPanel.setPreferredSize(new Dimension(w, check.getPreferredSize().height*4));
			}
			
			//パネルを追加する
			{
				JPanel buttonPanel = new JPanel();
				actionPanel=buttonPanel;
				buttonPanel.setLayout(new GridLayout(2,2,4,4));
				body.add(buttonPanel);
	
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Script…"));
				jbtn.setEnabled(StackProtection.effectiveUserLevel()>=5); //スクリプトはユーザーレベル5(スクリプト)だけ(cantPeekはピークだけを止める)
				jbtn.addActionListener(cardlistener);
				buttonPanel.add(jbtn);
				buttonPanel.add(new JLabel());
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Button List…"));
				jbtn.addActionListener(cardlistener);
				buttonPanel.add(jbtn);
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Field List…"));
				jbtn.addActionListener(cardlistener);
				buttonPanel.add(jbtn);
				
				buttonPanel.setPreferredSize(new Dimension(w, jbtn.getPreferredSize().height*2+12));
			}
		}

		//background
		if(type.equals("background")){
			OBackground obkgnd = (OBackground)obj;
			AuthBgListener bglistener = new AuthBgListener();
			
			//パネルを追加する
			{
				JPanel namePanel = new JPanel(new BorderLayout(px(6), 0)); //the field takes what the label leaves
				namePanel.setBorder(javax.swing.BorderFactory.createEmptyBorder(2, px(4), 2, px(4)));
				body.add(namePanel);
				
				label = new JLabel(PCARD.pc.intl.getDialogText("Background Name:"));
				namePanel.add(label, BorderLayout.WEST);
				jfield = new JTextField(obkgnd.name);
				jfield.setName("name");
				AuthTextListener listener = new AuthTextListener(jfield);
				jfield.getDocument().addDocumentListener(listener);
				namePanel.add(jfield, BorderLayout.CENTER);
				
				namePanel.setPreferredSize(new Dimension(w, jfield.getPreferredSize().height+4));
			}
			
			//パネルを追加する
			{
				JPanel infoPanel = new JPanel();
				infoPanel.setLayout(new FlowLayout(FlowLayout.LEFT));
				body.add(infoPanel);
				
				String typeStr = "";
				typeStr = PCARD.pc.intl.getDialogText("Background ");
				label = new JLabel(typeStr+PCARD.pc.intl.getDialogText("ID: ")+obkgnd.id);
				label.setPreferredSize(new Dimension(w-10, label.getPreferredSize().height));
				infoPanel.add(label);
				label = new JLabel(typeStr+PCARD.pc.intl.getDialogText("Number: ")+obkgnd.stack.GetNumberof(obkgnd) 
						+ " / " + (obkgnd.stack.GetBgListSize()));
				label.setPreferredSize(new Dimension(w-10, label.getPreferredSize().height));
				infoPanel.add(label);
				
				infoPanel.setPreferredSize(new Dimension(w, px(24*2)));
			}
			
			//パネルを追加する
			{
				JPanel propPanel = new JPanel();
				propPanel.setLayout(new GridLayout(3,1));
				body.add(propPanel);
		
				check = new JCheckBox(PCARD.pc.intl.getDialogText("Show picture"));
				check.setSelected(obkgnd.showPict);
				check.addActionListener(bglistener);
				propPanel.add(check);
				check = new JCheckBox(PCARD.pc.intl.getDialogText("Don't search"));
				check.setSelected(obkgnd.dontSearch);
				check.addActionListener(bglistener);
				propPanel.add(check);
				check = new JCheckBox(PCARD.pc.intl.getDialogText("Can't delete"));
				check.setSelected(obkgnd.cantDelete);
				check.addActionListener(bglistener);
				propPanel.add(check);
				
				propPanel.setPreferredSize(new Dimension(w, check.getPreferredSize().height*3));
			}
			
			//パネルを追加する
			{
				JPanel buttonPanel = new JPanel();
				actionPanel=buttonPanel;
				buttonPanel.setLayout(new GridLayout(2,2,4,4));
				body.add(buttonPanel);
	
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Script…"));
				jbtn.setEnabled(StackProtection.effectiveUserLevel()>=5); //スクリプトはユーザーレベル5(スクリプト)だけ(cantPeekはピークだけを止める)
				jbtn.addActionListener(bglistener);
				buttonPanel.add(jbtn);
				buttonPanel.add(new JLabel());
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Button List…"));
				jbtn.addActionListener(bglistener);
				buttonPanel.add(jbtn);
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Field List…"));
				jbtn.addActionListener(bglistener);
				buttonPanel.add(jbtn);
				
				buttonPanel.setPreferredSize(new Dimension(w, jbtn.getPreferredSize().height*2+12));
			}
		}

		//stack
		if(type.equals("stack")){
			OStack ostack = (OStack)obj;
			AuthStackListener stacklistener = new AuthStackListener();
			
			//パネルを追加する
			{
				JPanel namePanel = new JPanel(new BorderLayout(px(6), 0)); //the field takes what the label leaves
				namePanel.setBorder(javax.swing.BorderFactory.createEmptyBorder(2, px(4), 2, px(4)));
				body.add(namePanel);
				
				label = new JLabel(PCARD.pc.intl.getDialogText("Stack Name:"));
				namePanel.add(label, BorderLayout.WEST);
				//the name is the file's: it is changed once it is typed (Return, or leaving the field), not letter by letter
				JTextField stackName = jfield = new JTextField(ostack.name);
				jfield.setName("name");
				jfield.addActionListener(e -> renameStack(ostack, stackName));
				jfield.addFocusListener(new java.awt.event.FocusAdapter(){
					@Override public void focusLost(java.awt.event.FocusEvent e){ if(!e.isTemporary()) renameStack(ostack, stackName); }
				});
				namePanel.add(jfield, BorderLayout.CENTER);
				
				namePanel.setPreferredSize(new Dimension(w, jfield.getPreferredSize().height+4));
			}
			
			//パネルを追加する
			{
				JPanel infoPanel = new JPanel();
				infoPanel.setLayout(new FlowLayout(FlowLayout.LEFT));
				body.add(infoPanel);
				
				JTextArea area = new JTextArea();
				area.setName("stackPath");
				area.setLineWrap(true);
				infoPanel.add(area);
				showPath(area, ostack, w);
			}
			
			//パネルを追加する
			{
				JPanel buttonPanel = new JPanel();
				actionPanel=buttonPanel;
				buttonPanel.setLayout(new GridLayout(1,2));
				body.add(buttonPanel);
	
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Script…"));
				jbtn.setEnabled(StackProtection.effectiveUserLevel()>=5); //スクリプトはユーザーレベル5(スクリプト)だけ(cantPeekはピークだけを止める)
				jbtn.addActionListener(stacklistener);
				buttonPanel.add(jbtn);
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Size…"));
				jbtn.addActionListener(stacklistener);
				buttonPanel.add(jbtn);
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Card List…"));
				jbtn.addActionListener(stacklistener);
				buttonPanel.add(jbtn);
				
				buttonPanel.setPreferredSize(new Dimension(w, px(24+8)));
			}
		}

		//panel: a panel's info, as a button's (name, number and id, visible, contents, data, script)
		if(type.equals("panel")){
			OPanel opanel = (OPanel)obj;
			opanel.getLeft(); //the rectangle round the members, where the window opens beside
			AuthPanelListener panellistener = new AuthPanelListener();
			{
				JPanel namePanel = new JPanel(new BorderLayout(px(6), 0)); //the field takes what the label leaves
				namePanel.setBorder(javax.swing.BorderFactory.createEmptyBorder(2, px(4), 2, px(4)));
				body.add(namePanel);
				label = new JLabel(PCARD.pc.intl.getDialogText("Panel Name:"));
				namePanel.add(label, BorderLayout.WEST);
				jfield = new JTextField(opanel.name);
				jfield.setName("name");
				jfield.getDocument().addDocumentListener(new AuthTextListener(jfield));
				namePanel.add(jfield, BorderLayout.CENTER);
				namePanel.setPreferredSize(new Dimension(w, jfield.getPreferredSize().height+4));
			}
			{
				JPanel infoPanel = new JPanel();
				infoPanel.setLayout(new FlowLayout(FlowLayout.LEFT));
				body.add(infoPanel);
				String typeStr = opanel.parent.objectType.equals("card") ? PCARD.pc.intl.getDialogText("Card panel ") : PCARD.pc.intl.getDialogText("Background panel ");
				label = new JLabel(typeStr+PCARD.pc.intl.getDialogText("ID: ")+opanel.id);
				label.setPreferredSize(new Dimension(w-10, label.getPreferredSize().height));
				infoPanel.add(label);
				label = new JLabel(typeStr+PCARD.pc.intl.getDialogText("Number: ")+opanel.getNumber());
				label.setPreferredSize(new Dimension(w-10, label.getPreferredSize().height));
				infoPanel.add(label);
				infoPanel.setPreferredSize(new Dimension(w, px(24*2)));
			}
			body.add(BehaviorChooser.row(opanel, w));
			addPanelMembers(opanel, w);
			{
				JPanel propPanel = new JPanel();
				propPanel.setLayout(new GridLayout(1,1));
				body.add(propPanel);
				check = new JCheckBox(PCARD.pc.intl.getDialogText("Visible"));
				check.setSelected(opanel.getVisible());
				check.addActionListener(panellistener);
				propPanel.add(check);
				propPanel.setPreferredSize(new Dimension(w, check.getPreferredSize().height));
			}
			{
				JPanel buttonPanel = new JPanel();
				actionPanel=buttonPanel;
				buttonPanel.setLayout(new GridLayout(2,2,4,4));
				body.add(buttonPanel);
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Script…"));
				jbtn.setEnabled(StackProtection.effectiveUserLevel()>=5);
				jbtn.addActionListener(panellistener);
				buttonPanel.add(jbtn);
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Content…"));
				jbtn.addActionListener(panellistener);
				buttonPanel.add(jbtn);
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Data…"));
				jbtn.addActionListener(panellistener);
				buttonPanel.add(jbtn);
				jbtn = new JButton(PCARD.pc.intl.getDialogText("Delete Panel"));
				jbtn.addActionListener(panellistener);
				buttonPanel.add(jbtn);
				jbtn = new JButton(International.t("Save as Template…"));
				jbtn.setName("saveTemplate");
				jbtn.setEnabled(PanelTemplateWindow.editable(OBehavior.stackOf(opanel)));
				jbtn.addActionListener(e -> PanelTemplateWindow.saveAsTemplate(opanel));
				buttonPanel.add(jbtn);
				buttonPanel.setPreferredSize(new Dimension(w, jbtn.getPreferredSize().height*2+12));
			}
		}

		// Appearance actions share the existing two-column grid with Font, Script and the other actions
		// (a button's, field's or shape's are in its form, partForm).
		if(actionPanel!=null){
			// One entry, Timeline…: from Card Info the card's timelines, from a part's Info the same with that part chosen.
			// The card's own (older) animations open from the Timeline editor's Card Animations….
			if(Timeline.Target.supports(obj) || obj instanceof OCard){
				JButton timeline = new JButton(International.t("Timeline…"));
				timeline.setName("showTimeline");
				timeline.addActionListener(e -> TimelineEditor.open(authDialog,obj,false));
				actionPanel.add(timeline);
			}
			if(obj instanceof OStack stack) {
				JButton timeline=new JButton(International.t("Timeline…"));
				timeline.setName("stackTimeline");
				timeline.setEnabled(!stack.cantModify&&StackProtection.effectiveUserLevel()>=4);
				timeline.addActionListener(e->TimelineEditor.open(authDialog,stack,true));
				actionPanel.add(timeline);
                JButton pixels=new JButton(International.t("Pixel Effects…"));
                pixels.setName("pixelEffects");
                pixels.setEnabled(!stack.cantModify&&StackProtection.effectiveUserLevel()>=4);
                pixels.addActionListener(e->PixelEffectDialog.open(authDialog,stack));
                actionPanel.add(pixels);
                JButton space=new JButton(International.t("Space Display…"));
                space.setName("spaceDisplay");
                space.setEnabled(!stack.cantModify&&StackProtection.effectiveUserLevel()>=4);
                space.addActionListener(e->SpaceStyleDialog.open(authDialog,stack));
                actionPanel.add(space);
			}
			if(!(obj instanceof OStack)){
				JButton effects=new JButton(International.t("Appearance Effects")+"…");
				effects.setName("appearanceEffects");
				effects.addActionListener(e -> EffectsDialog.open(authDialog,obj));
				actionPanel.add(effects);
			}
			//two to a row as the part forms have them, a button too wide for half the width on a row of its own: in the IDE's
			//narrower inspector the 2-column grid cut long names ("フィールドリス…"); the empty cell beside Script… goes
			java.util.List<JButton> buttons=new java.util.ArrayList<>();
			for(java.awt.Component c:actionPanel.getComponents())if(c instanceof JButton b)buttons.add(b);
			actionPanel.removeAll();
			actionPanel.setLayout(new BorderLayout());
			JPanel grid=InspectorForm.actionGrid(buttons,w);
			actionPanel.add(grid,BorderLayout.CENTER);
			grid.setSize(w,Short.MAX_VALUE);grid.doLayout();
			actionPanel.setPreferredSize(new Dimension(w,grid.getPreferredSize().height));
		}

		//the state it is in and the states it may take (STATE-MACHINE-SPEC-ja.md §8)
		if(StateRow.shown(obj)) body.add(StateRow.row(obj, w));

		//閉じるボタン: 情報ウィンドウの変更はその場でカードに反映され、取り消しは「編集」＞「取り消し」(シェイプ情報と同じ)
		//(IDEのインスペクタに出すときは閉じるボタンなし: 選択に合わせて中身が変わる)
		if(!GIde.hostsInspector()){
			JPanel closePanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
			jbtn = new JButton(PCARD.pc.intl.getDialogText("Close"));
			jbtn.addActionListener(e -> closeAuthDialog());
			closePanel.add(jbtn);
			closePanel.setPreferredSize(new Dimension(w, jbtn.getPreferredSize().height+10));
			body.add(closePanel);
			authDialog.getRootPane().setDefaultButton(jbtn);
			authDialog.getRootPane().registerKeyboardAction(e -> closeAuthDialog(),
					javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
		}
		//各パネルは幅wで縦に並ぶ(FlowLayout): その高さの合計に合わせる
		{
			java.awt.FlowLayout flow = (java.awt.FlowLayout)body.getLayout();
			int contentHeight = flow.getVgap();
			for(java.awt.Component c : body.getComponents()) contentHeight += c.getPreferredSize().height + flow.getVgap();
			body.setPreferredSize(new Dimension(w+2*flow.getHgap(), contentHeight));
			//左で探して右で編集: 部品一覧(畳める)と設定
			if(GIde.hostsInspector()){ GIde.showInspector(body); return; } //the IDE: the settings go to its inspector, its tree lists the parts
			java.awt.Container content = authDialog.getContentPane();
			content.setLayout(new BorderLayout());
			content.add(PartNavigator.create(obj), BorderLayout.WEST);
			content.add(body, BorderLayout.CENTER);
			authDialog.pack();
			h = authDialog.getHeight();
		}

		if(newOpen){
			//obj.left/obj.widthは論理座標。owner.getWidth()等は実(物理)座標なので、
			//比較・加算の前にscale()倍して単位を揃える。
			int scaledLeft = PCARD.toPhysical(obj.left);
			int scaledWidth = PCARD.toPhysicalLength(obj.left, obj.width);
			int left = 0;
			if(scaledLeft+scaledWidth/2 > owner.getWidth()/2){
				left = owner.getX() +scaledLeft +PCARD.pc.toolbar.getTWidth() -authDialog.getWidth();
			}
			else{
				left = owner.getX() +scaledLeft +PCARD.pc.toolbar.getTWidth() +scaledWidth;
			}
			authDialog.setLocation(left, owner.getY()+owner.getHeight()/2-h/2);
		}
		
		authDialog.getContentPane().revalidate();
		authDialog.getContentPane().repaint();
		authDialog.setVisible(true);
	}

	/** The info window shows this object again, built anew (the part list was folded or unfolded). */
	static void rebuild(){
		if(authDialog==null || object==null) return;
		openAuthDialog(PCARD.pc, object.objectType, object);
	}

	/** A part chosen on the card while the info window is open: the window shows it (it follows the selection). */
	static void followSelection(OObject part){
		if(authDialog==null || part==null || part==object || !(authDialog.isVisible() || GIde.inspectorShows())) return;
		openAuthDialog(PCARD.pc, part.objectType, part);
	}

	/** A part chosen or moved on the card: an open info window shows it as it is now (as the button and field tools do). */
	static void showSelection(OObject part){
		if(authDialog==null || part==null || !(authDialog.isVisible() || GIde.inspectorShows())) return;
		openAuthDialog(PCARD.pc, part.objectType, part);
	}

	/**
	 * A row chosen in the part list: the window shows it. With a part tool chosen the part is selected on the card too (its
	 * tool chosen when it is of another kind), so the selection frame shows where it is; a hidden part has no frame.
	 */
	static void showFromList(OObject obj){
		if(authDialog==null || obj==null || PCARD.pc.stack==null || PCARD.pc.stack.curCard==null) return;
		OCard card = PCARD.pc.stack.curCard;
		boolean onCard = obj==card || obj==card.bg || obj.parent==card || obj.parent==card.bg;
		if(!onCard){ rebuild(); return; } //the card changed since the list was made
		boolean part = obj instanceof OButton || obj instanceof OField || obj instanceof OShape;
		String kind = PartToolSwitch.toolKind();
		boolean select = part && kind!=null && !(obj.parent==card && HZ.editBackground);
		if(select && !obj.objectType.equals(kind)) TBButtonListener.ChangeTool(PartToolSwitch.toolName(obj), null);
		openAuthDialog(PCARD.pc, obj.objectType, obj);
		if(!select) return;
		if(obj instanceof OShape) ShapeTool.select((OShape)obj);
		else PartToolSwitch.select(obj);
	}

	/**
	 * A button's, field's or shape's settings, in the same order for the three (InspectorForm): what the part is; its name,
	 * style (a shape's kind), position, size and Visible; Color; Options; Panel & Behavior; then the buttons that open its
	 * other editors, Script… first. Changes go to the card at once and Edit > Undo takes them back, as everywhere in the info
	 * windows.
	 */
	private static JPanel partForm(OObject part, int width){
		InspectorForm form = new InspectorForm(width, "partHeader");
		OButton btn = part instanceof OButton ? (OButton)part : null;
		OField fld = part instanceof OField ? (OField)part : null;
		OShape shape = part instanceof OShape ? (OShape)part : null;
		AuthButtonListener btnlistener = btn!=null ? new AuthButtonListener() : null;
		JCheckBox multiplelinesbtn = new JCheckBox(PCARD.pc.intl.getDialogText("Multiple lines"));
		JCheckBox fixedlineheightbtn = new JCheckBox(PCARD.pc.intl.getDialogText("Fixed line height"));
		AuthFieldListener fldlistener = fld!=null ? new AuthFieldListener(multiplelinesbtn, fixedlineheightbtn) : null;
		ActionListener listener = btn!=null ? btnlistener : fldlistener;

		form.full(InspectorForm.header(part));

		//name, style, place and size
		form.row(InspectorForm.label(PCARD.pc.intl.getDialogText("Name:")), nameField(part));
		if(btn!=null){
			JComboBox<String> popup = new JComboBox<>(new String[]{
					PCARD.pc.intl.getDialogText("Standard"),
					PCARD.pc.intl.getDialogText("Transparent"),
					PCARD.pc.intl.getDialogText("Opaque"),
					PCARD.pc.intl.getDialogText("Rectangle"),
					PCARD.pc.intl.getDialogText("Shadow"),
					PCARD.pc.intl.getDialogText("RoundRect"),
					PCARD.pc.intl.getDialogText("Default"),
					PCARD.pc.intl.getDialogText("Oval"),
					PCARD.pc.intl.getDialogText("Popup"),
					PCARD.pc.intl.getDialogText("CheckBox"),
					PCARD.pc.intl.getDialogText("Radio")});
			popup.setSelectedIndex(btn.style);
			popup.setName("style");
			popup.setMaximumRowCount(17);
			popup.addActionListener(btnlistener);
			form.row(InspectorForm.label(PCARD.pc.intl.getDialogText("Style:")), popup);
		}
		if(fld!=null){
			JComboBox<String> popup = new JComboBox<>(new String[]{
					PCARD.pc.intl.getDialogText("Transparent"),
					PCARD.pc.intl.getDialogText("Opaque"),
					PCARD.pc.intl.getDialogText("Rectangle"),
					PCARD.pc.intl.getDialogText("Shadow"),
					PCARD.pc.intl.getDialogText("Scroll"),
					//表: テキストの行とタブ区切りの項目を表として表示する(tableStyle)
					PCARD.pc.intl.getDialogText("Table"),
					//アウトライン: JSONまたはタブで字下げしたテキストを開閉できる木として表示する(outlineStyle)
					PCARD.pc.intl.getDialogText("Outline view")});
			popup.setSelectedIndex(fld.tableStyle ? 5 : fld.outlineStyle ? 6 : Math.max(0, fld.style-1));
			popup.setName("style");
			popup.setMaximumRowCount(17);
			popup.addActionListener(fldlistener);
			form.row(InspectorForm.label(PCARD.pc.intl.getDialogText("Style:")), popup);
		}
		if(shape!=null){
			//a shape's kind is fixed once drawn (Edit Points… changes its outline)
			JLabel kind = new JLabel(ShapeInfoPanel.kindName(shape.kind));
			kind.setName("shapeKind");
			form.row(International.t("Kind"), kind);
		}
		javax.swing.JSpinner left = spinner(part.left, -32768), top = spinner(part.top, -32768);
		javax.swing.JSpinner wide = spinner(part.width, 1), high = spinner(part.height, 1);
		left.setName("left"); top.setName("top"); wide.setName("width"); high.setName("height");
		form.row(International.tc("shape", "Position"), InspectorForm.pair(left, International.t("Left"), top, International.tc("shape", "Top")));
		form.row(International.tc("shape", "Size"), InspectorForm.pair(wide, International.tc("shape", "Width"), high, International.tc("shape", "Height")));
		javax.swing.event.ChangeListener moved = e -> {
			//only the number changed is written: the others may be from before the part was dragged or a script moved it
			Object box = e.getSource();
			int l = box==left ? (Integer)left.getValue() : part.left, t = box==top ? (Integer)top.getValue() : part.top;
			int w = box==wide ? (Integer)wide.getValue() : part.width, h = box==high ? (Integer)high.getValue() : part.height;
			if(l==part.left && t==part.top && w==part.width && h==part.height) return;
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try{ setBounds(part, l, t, w, h); }
			finally{ AuthoringUndo.commit(before); }
		};
		for(javax.swing.JSpinner sp : new javax.swing.JSpinner[]{left, top, wide, high}) sp.addChangeListener(moved);
		JCheckBox visible = new JCheckBox(PCARD.pc.intl.getDialogText("Visible"));
		visible.setName("visible");
		visible.setSelected(part.getVisible());
		visible.addActionListener(e -> {
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try{
				part.setVisible(visible.isSelected());
				((OCardBase)part.parent).changed = true;
				if(part instanceof OShape) ShapeTool.refresh();
				else PartToolSwitch.select(part);
			}finally{ AuthoringUndo.commit(before); }
			PartNavigator.refreshLabels();
		});
		form.row(null, visible);

		//colours: one row each, a swatch and (where there can be none) its None box, as a shape's fill and stroke
		form.heading(International.tc("shape", "Color"), "colorRows");
		if(btn!=null || fld!=null){
			Color text = btn!=null ? btn.color : fld.color, back = btn!=null ? btn.bgColor : fld.bgColor;
			//text and background on one row: the swatches are small
			JLabel backLabel = new JLabel(International.tc("inspector", "Background"));
			backLabel.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, px(8), 0, 0));
			form.row(International.tc("inspector", "Text"), swatch(new AuthColorButton(text, part, 0)), backLabel, swatch(new AuthColorButton(back, part, 1)));
		}
		if(fld!=null){
			//the outline round the letters (textOutlineWidth, textOutlineColor): its colour, and pixels past the letters (0: none)
			AuthColorButton outline = swatch(new AuthColorButton(fld.textOutlineColor!=null ? fld.textOutlineColor : Color.BLACK, fld, 3));
			javax.swing.JSpinner outlineWidth = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel((double)fld.textOutlineWidth, 0.0, 100.0, 0.5));
			outlineWidth.setName("fieldTextOutlineWidth");
			outlineWidth.setToolTipText(International.t("Pixels the outline reaches past the letters (0: none)"));
			((javax.swing.JSpinner.DefaultEditor)outlineWidth.getEditor()).getTextField().setColumns(3);
			outline.widthSpinner = outlineWidth;
			outlineWidth.addChangeListener(e -> {
				float v = ((Number)outlineWidth.getValue()).floatValue();
				if(v==fld.textOutlineWidth) return;
				AuthoringUndo.Snapshot before = AuthoringUndo.capture();
				try{
					fld.setTextOutline(v, null);
					((OCardBase)fld.parent).changed = true;
				}finally{ AuthoringUndo.commit(before); }
			});
			form.row(International.tc("inspector", "Text Outline"), outline, outlineWidth);
		}
		if(btn!=null){
			//None: the button is inverted when hilited, as in HyperCard
			AuthColorButton hilite = swatch(new AuthColorButton(btn.hiliteColor!=null ? btn.hiliteColor : AuthColorButton.DEFAULT_HILITE, btn, 2));
			JCheckBox none = new JCheckBox(International.t("None"));
			none.setName("hiliteNone");
			none.setSelected(btn.hiliteColor==null);
			none.setToolTipText(PCARD.pc.intl.getDialogText("Off: the button is inverted when hilited, as in HyperCard"));
			hilite.hiliteNone = none;
			none.addActionListener(e -> {
				AuthoringUndo.Snapshot before = AuthoringUndo.capture();
				try{
					btn.setHiliteColor(none.isSelected() ? null : hilite.color);
					((OCardBase)btn.parent).changed = true;
				}finally{ AuthoringUndo.commit(before); }
			});
			form.row(International.tc("inspector", "Hilite"), hilite, none);
		}
		if(shape!=null){
			JCheckBox noFill = new JCheckBox(International.t("None")), noStroke = new JCheckBox(International.t("None"));
			ShapeColorButton fill = swatch(new ShapeColorButton(shape, true, noFill)), stroke = swatch(new ShapeColorButton(shape, false, noStroke));
			noFill.setName("shapeNoFill"); noStroke.setName("shapeNoStroke");
			noFill.setSelected(shape.fillColor==null && shape.gradientStart==null && shape.texturePng==null);
			noStroke.setSelected(shape.strokeColor==null || shape.strokeWidth<=0);
			noFill.addActionListener(e -> fill.applyNone(noFill.isSelected()));
			noStroke.addActionListener(e -> stroke.applyNone(noStroke.isSelected()));
			javax.swing.JSpinner lineWidth = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel((double)Math.max(0, shape.strokeWidth), 0.0, 200.0, 0.5));
			lineWidth.setName("shapeStrokeWidth");
			lineWidth.setToolTipText(International.tc("shape stroke", "Width"));
			((javax.swing.JSpinner.DefaultEditor)lineWidth.getEditor()).getTextField().setColumns(3);
			lineWidth.addChangeListener(e -> {
				float v = ((Number)lineWidth.getValue()).floatValue();
				if(v==shape.strokeWidth) return;
				AuthoringUndo.Snapshot before = AuthoringUndo.capture();
				try{
					shape.strokeWidth = v;
					if(v>0 && shape.strokeColor==null){ shape.strokeColor = stroke.color; noStroke.setSelected(false); }
					shape.changed();
					shape.repaintView();
					ShapeTool.refresh();
				} finally { AuthoringUndo.commit(before); }
			});
			//a gradient or an image fill: the swatch replaces it with one colour (as Shape Info's swatch); it says so
			if(shape.gradientStart!=null || shape.texturePng!=null)
				fill.setToolTipText(International.t("The fill is a gradient or an image: a colour picked here replaces it (Shape Info edits it)"));
			form.row(International.tc("shape", "Fill"), fill, noFill);
			form.row(International.tc("shape", "Stroke"), stroke, noStroke);
			form.row(International.tc("shape stroke", "Width"), lineWidth);
		}

		//options: two to a row across the width (one to a row would make the pane scroll)
		if(btn!=null || fld!=null){
			form.heading(International.tc("inspector", "Options"), "optionRows");
			java.util.List<JCheckBox> checks = new java.util.ArrayList<>();
			if(btn!=null){
				JComboBox<String> family = new JComboBox<>(new String[]{
						PCARD.pc.intl.getDialogText("None"),"1","2","3",
						"4","5","6","7","8","9","10","11","12","13","14","15","16"});
				family.setSelectedIndex(btn.group);
				family.setName("family");
				family.setMaximumRowCount(17);
				family.addActionListener(btnlistener);
				form.row(InspectorForm.label(PCARD.pc.intl.getDialogText("Family:")), family);
				checks.add(check("Show Name", btn.showName));
				checks.add(check("Enabled", btn.enabled));
				checks.add(check("Auto Hilite", btn.getAutoHilite()));
				if(btn.parent instanceof OBackground) checks.add(check("Shared Hilite", btn.sharedHilite));
				checks.add(check("Scale Icon", btn.getScaleIcon()));
				checks.add(check("Preserve Icon Aspect", btn.getIconAspect()));
			}
			else{
				//"Lock text"だと翻訳表にも判定側(actionPerformed)にも無いキーになり、チェックしても何も起きなかった
				checks.add(check("Locked text", fld.enabled));
				checks.add(check("Don't wrap", fld.dontWrap));
				checks.add(check("Auto select", fld.autoSelect));
				//入力できる行数ではなく、リスト(自動的に選択)で選べる行数の設定
				multiplelinesbtn.setToolTipText(PCARD.pc.intl.getDialogText("Lets more than one line be selected in a list field (Auto select, table or outline). It does not limit typing."));
				multiplelinesbtn.setEnabled(fld.autoSelect || fld.tableStyle || fld.outlineStyle);
				multiplelinesbtn.setSelected(fld.multipleLines);
				checks.add(multiplelinesbtn);
				checks.add(check("Wide margins", fld.wideMargins));
				fixedlineheightbtn.setSelected(fld.fixedLineHeight);
				checks.add(fixedlineheightbtn);
				checks.add(check("Show lines", fld.showLines));
				checks.add(check("Auto tab", fld.autoTab));
				checks.add(check("Don't search", fld.dontSearch));
				//チェックボックスのラベルも翻訳表も"Shared text"("Shared Text"では一致しない)
				if(fld.parent instanceof OBackground) checks.add(check("Shared text", fld.sharedText));
			}
			for(JCheckBox c : checks) c.addActionListener(listener);
			form.checks(checks);
		}

		//the panel it is in and its behavior: the button beside each is there only when there is something to open
		form.heading(International.tc("inspector", "Panel & Behavior"), "linkRows");
		{
			JComboBox<PanelChooser.Item> box = PanelChooser.create(part);
			box.setName("panel");
			box.addActionListener(e -> {
				OPanel was = part.panel();
				AuthoringUndo.Snapshot before = AuthoringUndo.capture();
				try{ part.setPanel(PanelChooser.selected(box)); }
				finally{ AuthoringUndo.commit(before); }
				if(was!=part.panel()) SwingUtilities.invokeLater(AuthDialog::refreshIfShowing);
			});
			form.row(InspectorForm.label(PCARD.pc.intl.getDialogText("Panel:")), box);
			if(part.panel()!=null){
				//back to the panel (a member's info opened from the panel's member list replaces Panel Info in this window)
				JButton info = new JButton(International.t("Panel Info…"));
				info.addActionListener(e -> {
					OPanel p = part.panel();
					if(p!=null) openAuthDialog(PCARD.pc, "panel", p);
				});
				form.row(null, info);
			}
		}
		{
			javax.swing.JComponent[] behavior = BehaviorChooser.parts(part, () -> SwingUtilities.invokeLater(AuthDialog::refreshIfShowing));
			form.row(InspectorForm.label(International.t("Behavior:")), behavior[0]);
			if(OBehavior.of(part)!=null) form.row(null, behavior[1]);
		}

		//the part's other editors, Script… first
		JButton jbtn = new JButton(PCARD.pc.intl.getDialogText("Script…"));
		jbtn.setName("partScript");
		jbtn.setEnabled(StackProtection.effectiveUserLevel()>=5); //スクリプトはユーザーレベル5(スクリプト)だけ(cantPeekはピークだけを止める)
		if(shape!=null) jbtn.addActionListener(e -> ScriptEditor.openScriptEditor(PCARD.pc, shape));
		else jbtn.addActionListener(listener);
		form.action(jbtn);
		if(btn!=null){
			jbtn = new JButton(PCARD.pc.intl.getDialogText("Content…"));
			jbtn.addActionListener(btnlistener);
			form.action(jbtn);
		}
		else if(fld!=null){
			//the field's text (this card's, for a background field), as a button's Content… has it: without this the text was
			//typed only in Browse, which beginners did not find. TextEditor keeps the field's styles where the text stays
			jbtn = new JButton(PCARD.pc.intl.getDialogText("Content…"));
			jbtn.setName("fieldContent");
			OField contentOf = fld;
			jbtn.addActionListener(e -> new TextEditor(PCARD.pc, contentOf));
			form.action(jbtn);
		}
		if(btn!=null || fld!=null){
			jbtn = new JButton(PCARD.pc.intl.getDialogText("Font…"));
			jbtn.addActionListener(listener);
			form.action(jbtn);
		}
		if(btn!=null){
			jbtn = new JButton(PCARD.pc.intl.getDialogText("Icon…"));
			jbtn.setName("buttonIcon");
			jbtn.addActionListener(btnlistener);
			//the IDE: an icon chosen but not saved yet (it becomes the button's with Save Stack)
			Integer pending = GIde.provisionalIconOf(btn);
			if(pending!=null){
				jbtn.setText(PCARD.pc.intl.getDialogText("Icon…")+" ("+International.t("#{0} on save", pending)+")");
				jbtn.setToolTipText(International.t("The icon is assigned when the stack is saved"));
			}
			form.action(jbtn);
			jbtn = new JButton(PCARD.pc.intl.getDialogText("Effect…")); //視覚効果の確認(GVisualEffectWindow)
			jbtn.addActionListener(btnlistener);
			form.action(jbtn);
		}
		if(shape!=null){
			jbtn = new JButton(International.t("Fill & Effects…"));
			jbtn.setName("shapeInfo");
			jbtn.setToolTipText(International.t("Opens Shape Info with all of the shape's settings."));
			jbtn.addActionListener(e -> {
				ShapeEditor.open(shape);
				if(authDialog!=null && object==shape && ShapeEditor.active(shape)) openAuthDialog(PCARD.pc, "shape", shape);
			});
			form.action(jbtn);
			jbtn = new JButton(International.tc("shape", "Edit Points…"));
			jbtn.addActionListener(e -> {
				AuthoringUndo.Snapshot before = AuthoringUndo.capture();
				try{ ShapeEditor.editBezier(shape); ShapeTool.refresh(); }
				finally{ AuthoringUndo.commit(before); }
				if(authDialog!=null && object==shape) openAuthDialog(PCARD.pc, "shape", shape);
			});
			form.action(jbtn);
		}
		// One entry, Timeline…: the card's timelines with this part chosen.
		if(Timeline.Target.supports(part)){
			JButton timeline = new JButton(International.t("Timeline…"));
			timeline.setName("showTimeline");
			timeline.addActionListener(e -> TimelineEditor.open(authDialog, part, false));
			form.action(timeline);
		}
		JButton effects = new JButton(International.t("Appearance Effects")+"…");
		effects.setName("appearanceEffects");
		effects.addActionListener(e -> EffectsDialog.open(authDialog, part));
		form.action(effects);
		return form.finish();
	}

	/** The part's name, changed as it is typed (one undo step for a run of typing). */
	private static JTextField nameField(OObject part){
		JTextField name = new JTextField(part.name);
		name.setName("name");
		name.setColumns(8);
		name.getDocument().addDocumentListener(new DocumentListener(){
			public void insertUpdate(DocumentEvent e){ apply(); }
			public void removeUpdate(DocumentEvent e){ apply(); }
			public void changedUpdate(DocumentEvent e){ apply(); }
			private void apply(){
				AuthoringUndo.Snapshot before = AuthoringUndo.capture();
				try{
					if(part instanceof OButton) ((OButton)part).setName(name.getText());
					else part.name = name.getText();
					((OCardBase)part.parent).changed = true;
				}finally{ AuthoringUndo.commitTyping(before, name); }
				PartNavigator.refreshLabels();
			}
		});
		name.addFocusListener(new java.awt.event.FocusAdapter(){
			@Override public void focusLost(java.awt.event.FocusEvent e){ AuthoringUndo.endTyping(name); }
		});
		return name;
	}

	/** A colour swatch of the tool palette's size. */
	private static <T extends CPButton> T swatch(T k){
		Dimension d = new Dimension(px(GToolBar.BUTTON_SIZE), px(GToolBar.BUTTON_SIZE));
		k.setPreferredSize(d); k.setMinimumSize(d);
		return k;
	}

	/** An option's check box; its text is the dialog text the listeners know it by. */
	private static JCheckBox check(String text, boolean on){
		JCheckBox c = new JCheckBox(PCARD.pc.intl.getDialogText(text));
		c.setSelected(on);
		return c;
	}

	/** A height fixed in pixels at the size the form is built at (the IDE's inspector follows Tool > IDE Size). */
	private static int px(int n){ return IdeScale.isBuilding() ? IdeScale.px(n) : n; }

	/** Moves and sizes the part whose place and size were typed: that part alone, also when it is in a panel. */
	static void setBounds(OObject part, int l, int t, int w, int h){
		if(part instanceof OShape s){
			s.setSize(w, h); s.setTopLeft(l, t);
			((OCardBase)s.parent).changed = true;
			s.repaintView(); ShapeTool.refresh();
			return;
		}
		if(l!=part.left || t!=part.top){
			if(part instanceof OButton) ((OButton)part).setTopLeft(l, t); else ((OField)part).setTopLeft(l, t);
		}
		if(w!=part.width || h!=part.height){
			if(part instanceof OButton) ((OButton)part).setRect(l, t, l+w, t+h); else ((OField)part).setRect(l, t, l+w, t+h);
		}
		ButtonGUI.drawSelectBorder(null);
	}

	private static javax.swing.JSpinner spinner(int value, int min){
		javax.swing.JSpinner sp = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(Math.max(min, value), min, 32767, 1));
		((javax.swing.JSpinner.DefaultEditor)sp.getEditor()).getTextField().setColumns(4);
		return sp;
	}

	/** Builds the open info window again (a behavior renamed in Objects > Behaviors… shows its new name there) */
	static void refreshIfShowing(){
		if(authDialog==null || object==null) return;
		OObject o = object;
		openAuthDialog(PCARD.pc, o.objectType, o);
	}

	/** A node of the card's 3D space chosen in the part list: this window closes, 3D Space Info opens with it chosen */
	static void openNode3D(OShape world, ONode3D node){
		closeAuthDialog();
		SwingUtilities.invokeLater(() -> Scene3DInfoPanel.open(world, node));
	}

	private static void closeAuthDialog(){
		GIde.clearInspector();
		if(authDialog==null) return;
		authDialog.dispose();
		authDialog = null;
	}

	/**
	 * Panel Info: the buttons, fields and shapes in the panel, so that a panel made by Import SVG shows the shapes it holds.
	 * Selecting a shape selects it on the card (with the Shape tool); double-click or Info… opens the member's own info;
	 * Remove from Panel takes it out (it stays on the card).
	 */
	private static void addPanelMembers(OPanel panel, int width){
		java.util.ArrayList<OObject> members=panel.members();
		JPanel box=new JPanel(new BorderLayout(0,4));
		JLabel title=new JLabel(International.t("Members ({0})", members.size()));
		title.setToolTipText(International.t("Choose the panel in Button, Field or Shape Info to put a part into it."));
		box.add(title, BorderLayout.NORTH);
		javax.swing.DefaultListModel<OObject> model=new javax.swing.DefaultListModel<OObject>();
		for(OObject part : members) model.addElement(part);
		javax.swing.JList<OObject> list=new javax.swing.JList<OObject>(model);
		list.setName("members");
		list.setVisibleRowCount(Math.max(3, Math.min(8, members.size())));
		list.setCellRenderer(new javax.swing.DefaultListCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> l, Object value, int index, boolean selected, boolean focus){
				super.getListCellRendererComponent(l, PanelChooser.memberLabel((OObject)value), index, selected, focus);
				if(!selected && !((OObject)value).getVisible()) setForeground(Color.GRAY); //hidden on its own
				return this;
			}
		});
		javax.swing.JScrollPane scroll=new javax.swing.JScrollPane(list);
		box.add(scroll, BorderLayout.CENTER);
		JPanel south=new JPanel(new BorderLayout(0,2));
		JLabel hint=new JLabel(International.t("Double-click a member to open its info."));
		hint.setFont(hint.getFont().deriveFont(hint.getFont().getSize2D()-1f));
		hint.setForeground(Color.GRAY);
		south.add(hint, BorderLayout.NORTH);
		JPanel buttons=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
		JButton info=new JButton(International.t("Info…"));
		JButton remove=new JButton(International.t("Remove from Panel"));
		info.setEnabled(false); remove.setEnabled(false);
		buttons.add(info); buttons.add(remove);
		south.add(buttons, BorderLayout.SOUTH);
		box.add(south, BorderLayout.SOUTH);
		list.addListSelectionListener(e -> {
			OObject part=list.getSelectedValue();
			info.setEnabled(part!=null); remove.setEnabled(part!=null);
			if(!e.getValueIsAdjusting() && part instanceof OShape && ShapeTool.active()) ShapeTool.select((OShape)part);
		});
		list.addMouseListener(new java.awt.event.MouseAdapter(){
			@Override public void mouseClicked(java.awt.event.MouseEvent e){
				if(e.getClickCount()==2 && SwingUtilities.isLeftMouseButton(e)){
					int i=list.locationToIndex(e.getPoint());
					if(i>=0 && list.getCellBounds(i,i).contains(e.getPoint())) openMemberInfo(panel, model.get(i));
				}
			}
		});
		info.addActionListener(e -> { if(list.getSelectedValue()!=null) openMemberInfo(panel, list.getSelectedValue()); });
		remove.addActionListener(e -> {
			OObject part=list.getSelectedValue();
			if(part==null) return;
			AuthoringUndo.Snapshot before=AuthoringUndo.capture();
			try{ part.setPanel(null); }
			finally{ AuthoringUndo.commit(before); }
			ShapeTool.refresh();
			openAuthDialog(PCARD.pc, "panel", panel);
		});
		int rowHeight=list.getFixedCellHeight()>0 ? list.getFixedCellHeight() : new JLabel("Xg").getPreferredSize().height+2;
		scroll.setPreferredSize(new Dimension(width, rowHeight*list.getVisibleRowCount()+6));
		box.setPreferredSize(new Dimension(width, box.getPreferredSize().height));
		body.add(box);
	}

	/** A member's own info from Panel Info: Shape Info (then back to Panel Info), or Button or Field Info in this window. */
	static void openMemberInfo(OPanel panel, OObject part){
		if(part instanceof OShape){
			OShape shape=(OShape)part;
			if(ShapeTool.active()) ShapeTool.select(shape);
			if(ShapeEditor.open(shape) && authDialog!=null && object==panel && panel.owner.panelList.contains(panel))
				openAuthDialog(PCARD.pc, "panel", panel); //the member may have been renamed or taken out
		}
		else if(part instanceof OButton) openAuthDialog(PCARD.pc, "button", part);
		else if(part instanceof OField) openAuthDialog(PCARD.pc, "field", part);
	}

	
	static class AuthButtonListener implements ActionListener
	{
		public void actionPerformed(ActionEvent e) {
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try {

			String in_cmd = e.getActionCommand();
			if(in_cmd.equals("comboBoxChanged")){
				in_cmd = ((JComboBox)e.getSource()).getName();
			}
			String cmd = PCARD.pc.intl.getDialogEngText(in_cmd);
			
			if(cmd.equals("style")){
				if(object.objectType.equals("button")){
					((OButton)object).style = ((JComboBox)e.getSource()).getSelectedIndex();
					
					OCard.reloadCurrentCard();
				}
			}
			else if(cmd.equals("family")){
				if(object.objectType.equals("button")){
					if(((OButton)object).group >= 1 && ((OButton)object).radio!=null){
						PartViews.btnGroup[((OButton)object).group-1].remove(((OButton)object).radio);
					}
					((OButton)object).group = ((JComboBox)e.getSource()).getSelectedIndex();
					if(((OButton)object).group >= 1 && ((OButton)object).radio!=null){
						PartViews.btnGroup[((OButton)object).group-1].add(((OButton)object).radio);
					}
				}
			}
			else if(cmd.equals("Show Name")){
				if(object.objectType.equals("button")){
					((OButton)object).setShowName(((JCheckBox)e.getSource()).isSelected());
				}
			}
			else if(cmd.equals("Enabled")){
				if(object.objectType.equals("button")){
					((OButton)object).setEnabled(((JCheckBox)e.getSource()).isSelected());
				}
			}
			else if(cmd.equals("Visible")){
				if(object.objectType.equals("button")){
					((OButton)object).setVisible(((JCheckBox)e.getSource()).isSelected());
				}
			}
			else if(cmd.equals("Auto Hilite")){
				if(object.objectType.equals("button")){
					((OButton)object).setAutoHilite(((JCheckBox)e.getSource()).isSelected());
				}
			}
			else if(cmd.equals("Hilite Color")){
				if(object instanceof OButton){
					JCheckBox box = (JCheckBox)e.getSource();
					AuthColorButton swatch = (AuthColorButton)box.getClientProperty(AuthColorButton.class);
					((OButton)object).setHiliteColor(box.isSelected() && swatch!=null ? swatch.color : null);
				}
			}
			else if(cmd.equals("Shared Hilite")){
				if(object.objectType.equals("button")){
					((OButton)object).sharedHilite = ((JCheckBox)e.getSource()).isSelected();
				}
			}
			else if(cmd.equals("Preserve Icon Aspect")){
				if(object instanceof OButton) ((OButton)object).setIconAspect(((JCheckBox)e.getSource()).isSelected());
			}
			else if(cmd.equals("Scale Icon")){
				if(object.objectType.equals("button")){
					((OButton)object).setScaleIcon(((JCheckBox)e.getSource()).isSelected());
				}
			}
			else if(cmd.equals("Font…")){
				new GFontDialog(PCARD.pc, ((OButton)object).textFont, ((OButton)object).textSize, ((OButton)object).textStyle, ((OButton)object).textAlign);
				((OButton)object).textSize = GFontDialog.selectedSize;
				((OButton)object).textStyle = GFontDialog.selectedStyle;
				((OButton)object).textAlign = GFontDialog.selectedAlign;
				((OButton)object).setTextFont(GFontDialog.selectedFont);
			}
			else if(cmd.equals("Icon…")){
				new ResEdit(PCARD.pc, "ICON", object);
			}
			else if(cmd.equals("LinkTo…")){
				
			}
			else if(cmd.equals("Effect…")){
				GVisualEffectWindow.open(authDialog);
				return; //見るだけ: スタックは変わらない
			}
			else if(cmd.equals("Script…")){
				ScriptEditor.openScriptEditor(PCARD.pc, object);
			}
			else if(cmd.equals("Content…")){
				new TextEditor(PCARD.pc, object);
			}
			else{
				System.out.println("AuthTool AuthButtonListener actionPerformed Error!!");
			}
			
			if(object.getClass()==OStack.class){
				((OStack)object).changed = true;
			}
			else if(object.getClass()==OCard.class || object.getClass()==OBackground.class){
				((OCardBase)object).changed = true;
			}
			else if(object.getClass()==OButton.class || object.getClass()==OField.class){
				((OCardBase)object.parent).changed = true;
			}

		} finally { AuthoringUndo.commit(before); }
	}
	}

	static class AuthFieldListener implements ActionListener
	{
		JCheckBox multiplelinesbtn;
		JCheckBox fixedlineheightbtn;
		
		AuthFieldListener(JCheckBox multiplelinesbtn, JCheckBox fixedlineheightbtn){
			this.multiplelinesbtn = multiplelinesbtn;
			this.fixedlineheightbtn = fixedlineheightbtn;
		}

		public void actionPerformed(ActionEvent e) {
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try {

			String in_cmd = e.getActionCommand();
			if(in_cmd.equals("comboBoxChanged")){
				in_cmd = ((JComboBox)e.getSource()).getName();
			}
			String cmd = PCARD.pc.intl.getDialogEngText(in_cmd);
			
			if(cmd.equals("style")){
				if(object.objectType.equals("field")){
					//透明・不透明・長方形・シャドウ・スクロール・表・アウトライン(表とアウトラインの枠はスクロールと同じ)
					OField f = (OField)object;
					f.setStyleIndex(((JComboBox)e.getSource()).getSelectedIndex());
					multiplelinesbtn.setEnabled(f.autoSelect || f.tableStyle || f.outlineStyle);
					OCard.reloadCurrentCard();
				}
			}
			else if(cmd.equals("Visible")){
				if(object.objectType.equals("field")){
					((OField)object).setVisible(((JCheckBox)e.getSource()).isSelected());
				}
			}
			else if(cmd.equals("Locked text")){
				if(object.objectType.equals("field")){
					((OField)object).enabled = ((JCheckBox)e.getSource()).isSelected();
					//テキストの編集可否へ即座に反映する
					((OField)object).updateTextEditable();
				}
			}
			else if(cmd.equals("Don't wrap")){
				if(object.objectType.equals("field")){
					((OField)object).dontWrap = ((JCheckBox)e.getSource()).isSelected();
				}
			}
			else if(cmd.equals("Auto select")){
				if(object.objectType.equals("field")){
					((OField)object).autoSelect = ((JCheckBox)e.getSource()).isSelected();
					multiplelinesbtn.setEnabled(((OField)object).autoSelect || ((OField)object).tableStyle || ((OField)object).outlineStyle);
					if(((OField)object).autoSelect){
						//a list's lines are all as high (HyperCard's Field Info): the field too, not only the box
						fixedlineheightbtn.setEnabled(false);
						fixedlineheightbtn.setSelected(true);
						((OField)object).fixedLineHeight = true;
						if(((OField)object).fld!=null) ((OField)object).fld.repaint();
					}else{
						fixedlineheightbtn.setEnabled(true);
					}
				}
			}
			else if(cmd.equals("Multiple lines")){
				if(object.objectType.equals("field")){
					((OField)object).multipleLines = ((JCheckBox)e.getSource()).isSelected();
					((OField)object).refreshTable();
				}
			}
			else if(cmd.equals("Wide margins")){
				if(object.objectType.equals("field")){
					((OField)object).setWideMargins(((JCheckBox)e.getSource()).isSelected());
				}
			}
			else if(cmd.equals("Fixed line height")){
				if(object.objectType.equals("field")){
					((OField)object).fixedLineHeight = ((JCheckBox)e.getSource()).isSelected();
					if(((OField)object).fld!=null) ((OField)object).fld.repaint();
				}
			}
			else if(cmd.equals("Show lines")){
				if(object.objectType.equals("field")){
					((OField)object).showLines = ((JCheckBox)e.getSource()).isSelected();
					if(((OField)object).fld!=null) ((OField)object).fld.repaint();
				}
			}
			else if(cmd.equals("Auto tab")){
				if(object.objectType.equals("field")){
					((OField)object).autoTab = ((JCheckBox)e.getSource()).isSelected();
				}
			}
			else if(cmd.equals("Don't search")){
				if(object.objectType.equals("field")){
					((OField)object).dontSearch = ((JCheckBox)e.getSource()).isSelected();
				}
			}
			//チェックボックスのラベルも翻訳表も"Shared text"なので、
			//"Shared Text"(大文字T)では一致せず、こちらも無反応だった
			else if(cmd.equals("Shared text")){
				if(object.objectType.equals("field")){
					((OField)object).sharedText = ((JCheckBox)e.getSource()).isSelected();
				}
			}
			else if(cmd.equals("Font…")){
				new GFontDialog(PCARD.pc, ((OField)object).textFont, ((OField)object).textSize, ((OField)object).textStyle, ((OField)object).textAlign);
				((OField)object).textSize = GFontDialog.selectedSize;
				((OField)object).textStyle = GFontDialog.selectedStyle;
				((OField)object).textAlign = GFontDialog.selectedAlign;
				((OField)object).setTextFont(GFontDialog.selectedFont);
			}
			else if(cmd.equals("Script…")){
				ScriptEditor.openScriptEditor(PCARD.pc, object);
			}
			else{
				System.out.println("AuthTool AuthFieldListener actionPerformed Error!!");
			}
			
			if(((OField)object).getComponent()!=null){
				((OField)object).getComponent().paintImmediately(((OField)object).getComponent().getBounds());
			}

		} finally { AuthoringUndo.commit(before); }
	}
	}

	/** A change to a card, a background or the stack by its info window: a step to undo, and saved with the stack. */
	private static void edit(OObject o, Runnable change) {
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			change.run();
			markChanged(o);
		}finally{ AuthoringUndo.commit(before); }
	}

	/** Where the stack is, in Stack Info */
	private static void showPath(JTextArea area, OStack stack, int w) {
		area.setPreferredSize(null);
		area.setText(PCARD.pc.intl.getDialogText("Stack Path: ")+StackBundle.host(stack.file).getPath());
		//as high as the path's lines need at this width (a long one was cut off, a short one left a gap)
		area.setSize(w-10, Short.MAX_VALUE);
		int pathHeight = area.getPreferredSize().height;
		area.setPreferredSize(new Dimension(w-10, pathHeight));
		((JPanel)area.getParent()).setPreferredSize(new Dimension(w, pathHeight+10));
		area.getParent().revalidate();
	}

	/** The name typed into Stack Info: the stack and its file have it from now on (a step to undo), or the user is told why not. */
	private static void renameStack(OStack stack, JTextField typed) {
		if(stack!=PCARD.pc.stack || typed.getText().trim().equals(stack.name)) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		String problem = StackRename.rename(stack, typed.getText());
		AuthoringUndo.commit(before);
		typed.setText(stack.name);
		if(problem!=null) new GDialog(PCARD.pc, problem, null, "OK", null, null);
		//the path under the name, in place: the field may have been left by a click on a button beside it
		else for(java.awt.Component row : typed.getParent().getParent().getComponents())
			if(row instanceof JPanel p && p.getComponentCount()==1 && p.getComponent(0) instanceof JTextArea area && "stackPath".equals(area.getName()))
				showPath(area, stack, p.getPreferredSize().width);
	}

	/** The next save writes this card, background or stack (a part is marked by what changes it). */
	private static void markChanged(OObject o) {
		if(o instanceof OStack st) st.changed = true;
		else if(o instanceof OCardBase cdbase) cdbase.changed = true;
	}

	static class AuthCardListener implements ActionListener
	{
		public void actionPerformed(ActionEvent e) {
			String in_cmd = e.getActionCommand();
			if(in_cmd.equals("comboBoxChanged")){
				in_cmd = ((JComboBox)e.getSource()).getName();
			}
			String cmd = PCARD.pc.intl.getDialogEngText(in_cmd);
			
			OCard card = (OCard)object;
			if(cmd.equals("Show picture")) edit(card, () -> card.showPict = ((JCheckBox)e.getSource()).isSelected());
			else if(cmd.equals("Don't search")) edit(card, () -> card.dontSearch = ((JCheckBox)e.getSource()).isSelected());
			else if(cmd.equals("Can't delete")) edit(card, () -> card.cantDelete = ((JCheckBox)e.getSource()).isSelected());
			else if(cmd.equals("Marked")) edit(card, () -> card.marked = ((JCheckBox)e.getSource()).isSelected());
			else if(cmd.equals("Script…")){
				ScriptEditor.openScriptEditor(PCARD.pc, object);
			}
			else if(cmd.equals("Button List…")){
				showPartList((OCard)object, true);
				return; //the part chosen there may be inspected now (object is no longer the card)
			}
			else if(cmd.equals("Field List…")){
				showPartList((OCard)object, false);
				return;
			}
			else{
				System.out.println("AuthTool AuthCardListener actionPerformed Error!!");
			}
			
			if(((OCard)object).label!=null){
				((OCard)object).label.paintImmediately(((OCard)object).label.getBounds());
			}
		}
	}

	static class AuthBgListener implements ActionListener
	{
		public void actionPerformed(ActionEvent e) {
			String in_cmd = e.getActionCommand();
			if(in_cmd.equals("comboBoxChanged")){
				in_cmd = ((JComboBox)e.getSource()).getName();
			}
			String cmd = PCARD.pc.intl.getDialogEngText(in_cmd);
			
			OBackground bg = (OBackground)object;
			if(cmd.equals("Show picture")) edit(bg, () -> bg.showPict = ((JCheckBox)e.getSource()).isSelected());
			else if(cmd.equals("Can't delete")) edit(bg, () -> bg.cantDelete = ((JCheckBox)e.getSource()).isSelected());
			else if(cmd.equals("Don't search")) edit(bg, () -> bg.dontSearch = ((JCheckBox)e.getSource()).isSelected());
			else if(cmd.equals("Script…")){
				ScriptEditor.openScriptEditor(PCARD.pc, object);
			}
			else if(cmd.equals("Button List…")){
				showPartList((OBackground)object, true);
				return; //the part chosen there may be inspected now (object is no longer the background)
			}
			else if(cmd.equals("Field List…")){
				showPartList((OBackground)object, false);
				return;
			}
			else{
				System.out.println("AuthTool AuthBgListener actionPerformed Error!!");
			}
			
			if(((OBackground)object).label!=null){
				((OBackground)object).label.paintImmediately(((OBackground)object).label.getBounds());
			}
		}
	}

	/** Button List… / Field List…: the parts in order; one chosen is selected (in the IDE) or its Info shown (it was text only). */
	private static void showPartList(OCardBase owner, boolean buttons) {
		String[] lines = buildPartListText(owner, buttons, PCARD.pc.intl).split("\n");
		java.util.List<OObject> parts = new java.util.ArrayList<>(buttons ? owner.btnList : owner.fldList);
		chooseFromList(lines[0], java.util.Arrays.asList(lines).subList(1, lines.length), at -> {
			if(at<0 || at>=parts.size()) return;
			OObject part = parts.get(at);
			if(!GIde.pickPart(part)) showFromList(part);
		});
	}

	/** Stack Info's Card List…: the cards in order (number, id, name); the one chosen is gone to. */
	static java.util.List<String> cardListRows(OStack stack, International intl) {
		java.util.List<String> rows = new java.util.ArrayList<>();
		for(int i=0; i<stack.cardIdList.size(); i++){
			int id = stack.cardIdList.get(i);
			OCard card = stack.GetCardbyId(id);
			String name = card==null || card.name==null || card.name.isEmpty() ? intl.getDialogText("(no name)")
				: "\"" + card.name.replace('\r', ' ').replace('\n', ' ') + "\"";
			rows.add((i+1)+".  "+intl.getDialogText("ID: ")+id+"  "+intl.getDialogText("Name: ")+name);
		}
		return rows;
	}

	/**
	 * A list to choose from (the Info windows' Button List…, Field List…, Card List…): a double-click, or a row and OK,
	 * runs {@code chosen} with its index; Cancel or Esc nothing. {@code title} heads it ("Buttons: 3").
	 */
	static void chooseFromList(String title, java.util.List<String> rows, java.util.function.IntConsumer chosen) {
		java.awt.Window owner = authDialog!=null && authDialog.isShowing() ? authDialog : PCARD.pc;
		JDialog d = new JDialog(owner, title, java.awt.Dialog.ModalityType.APPLICATION_MODAL);
		d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
		d.setName("partListDialog");
		javax.swing.JList<String> list = new javax.swing.JList<>(rows.toArray(new String[0]));
		list.setName("partList");
		list.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
		if(!rows.isEmpty()) list.setSelectedIndex(0);
		list.setVisibleRowCount(Math.max(4, Math.min(14, rows.size())));
		Runnable choose = () -> {
			int at = list.getSelectedIndex();
			d.dispose();
			if(at>=0) chosen.accept(at);
		};
		list.addMouseListener(new java.awt.event.MouseAdapter(){
			@Override public void mouseClicked(java.awt.event.MouseEvent e){
				if(e.getClickCount()==2 && list.locationToIndex(e.getPoint())>=0) choose.run();
			}
		});
		JPanel content = new JPanel(new BorderLayout(0, 8));
		content.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));
		content.add(new JLabel(title), BorderLayout.NORTH);
		javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(list);
		scroll.setPreferredSize(new Dimension(320, scroll.getPreferredSize().height));
		content.add(scroll, BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
		JButton cancel = new JButton(PCARD.pc.intl.getDialogText("Cancel"));
		cancel.addActionListener(e -> d.dispose());
		JButton ok = new JButton("OK");
		ok.setName("partListOK");
		ok.setEnabled(!rows.isEmpty());
		ok.addActionListener(e -> choose.run());
		buttons.add(cancel); buttons.add(ok);
		content.add(buttons, BorderLayout.SOUTH);
		d.setContentPane(content);
		d.getRootPane().setDefaultButton(ok);
		d.getRootPane().registerKeyboardAction(e -> d.dispose(),
			javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
		d.pack();
		d.setLocationRelativeTo(owner);
		d.setVisible(true);
	}

	static String buildPartListText(OCardBase owner, boolean buttons, International intl) {
		StringBuilder text = new StringBuilder();
		int count = buttons ? owner.btnList.size() : owner.fldList.size();
		text.append(intl.getDialogText(buttons ? "Buttons: " : "Fields: "))
			.append(count).append('\n');

		for(int i=0; i<count; i++){
			OObject part = buttons ? owner.btnList.get(i) : owner.fldList.get(i);
			String partName = part.name;
			if(partName == null || partName.length() == 0){
				partName = intl.getDialogText("(no name)");
			}
			else{
				partName = "\"" + partName.replace('\r', ' ').replace('\n', ' ') + "\"";
			}
			text.append(i+1).append(".  ")
				.append(intl.getDialogText("ID: ")).append(part.id).append("  ")
				.append(intl.getDialogText("Name: ")).append(partName).append('\n');
		}
		return text.toString();
	}
	
	static class AuthPanelListener implements ActionListener
	{
		public void actionPerformed(ActionEvent e) {
			if(!(object instanceof OPanel)) return;
			OPanel panel = (OPanel)object;
			String cmd = PCARD.pc.intl.getDialogEngText(e.getActionCommand());
			if(cmd.equals("Script…")){
				ScriptEditor.openScriptEditor(PCARD.pc, panel);
				return;
			}
			if(cmd.equals("Content…")){
				new TextEditor(PCARD.pc, panel);
				return;
			}
			if(cmd.equals("Data…")){
				PanelDataDialog.show(panel);
				return;
			}
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			try{
				if(cmd.equals("Visible")) panel.setVisible(((JCheckBox)e.getSource()).isSelected());
				else if(cmd.equals("Delete Panel")){
					panel.owner.deletePanel(panel);
					closeAuthDialog();
				}
			}finally{ AuthoringUndo.commit(before); }
			ShapeTool.refresh();
		}
	}

	static class AuthStackListener implements ActionListener
	{
		public void actionPerformed(ActionEvent e) {
			String in_cmd = e.getActionCommand();
			if(in_cmd.equals("comboBoxChanged")){
				in_cmd = ((JComboBox)e.getSource()).getName();
			}
			String cmd = PCARD.pc.intl.getDialogEngText(in_cmd);

			if(cmd.equals("Script…")){
				ScriptEditor.openScriptEditor(PCARD.pc, object);
			}
			else if(cmd.equals("Size…")){
				new SizeDialog(AuthDialog.authDialog);
			}
			else if(cmd.equals("Card List…")){
				//the cards as Button List… has the parts (it was a debugging dump in English); the one chosen is gone to
				OStack stack = PCARD.pc.stack;
				java.util.List<String> rows = cardListRows(stack, PCARD.pc.intl);
				java.util.List<Integer> ids = new java.util.ArrayList<>(stack.cardIdList);
				chooseFromList(PCARD.pc.intl.getDialogText("Card List…").replace("…", ""), rows, at -> {
					try{ TTalk.doScriptforMenu("go to card id "+ids.get(at)); }catch(xTalkException ex){}
				});
			}
			else{
				System.out.println("AuthTool AuthStackListener actionPerformed Error!!");
			}
		}
	}
	
	static class AuthTextListener implements DocumentListener
	{
		JTextField jfield;
		
		public AuthTextListener(JTextField fld){
			jfield = fld;
			fld.addFocusListener(new java.awt.event.FocusAdapter(){
				@Override public void focusLost(java.awt.event.FocusEvent e){ AuthoringUndo.endTyping(fld); }
			});
		}
		
		public void changedUpdate(DocumentEvent e) {
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try {

			if(jfield.getName().equals("name")){
				if(object.objectType.equals("button")){
					((OButton)object).setName(jfield.getText());
				}else{
					object.name = jfield.getText();
					markChanged(object);
				}
				if(object instanceof OPanel){
					((OPanel)object).owner.changed = true;
					ShapeTool.refresh(); //the panel's tag round a selected shape
				}
			}

		} finally { AuthoringUndo.commitTyping(before, jfield); }
	}

		public void insertUpdate(DocumentEvent e) {
			changedUpdate(e);
		}

		public void removeUpdate(DocumentEvent e) {
			changedUpdate(e);
		}
	}
	

	static class SizeDialog extends JDialog implements ActionListener {
		private static final long serialVersionUID = 1L;
		JTextField widthField;
		JTextField heightField;
		JButton defaultButton;
		
		SizeDialog(JDialog owner) {
			super(owner, true);
			setDefaultCloseOperation(DISPOSE_ON_CLOSE);
			getContentPane().setLayout(new BorderLayout());

			//パネルを追加する
			JPanel topPanel = new JPanel();
			topPanel.setLayout(new GridLayout(2,1));
			topPanel.setPreferredSize(new Dimension(200,80));
			getContentPane().add("Center",topPanel);
			
			{
				JPanel panel = new JPanel();
				panel.setLayout(new FlowLayout());
				//panel.setPreferredSize(new Dimension(320,32));
				
				JLabel label = new JLabel(PCARD.pc.intl.getDialogText("Width:"));
				label.setPreferredSize(new Dimension(64, label.getPreferredSize().height));
				panel.add(label);
				
				JTextField area1 = new JTextField(""+PCARD.pc.stack.width);
				area1.setPreferredSize(new Dimension(64, area1.getPreferredSize().height));
				panel.add(area1);
				widthField = area1;
				topPanel.add(panel);
			}
			{
				JPanel panel = new JPanel();
				//panel.setPreferredSize(new Dimension(320,32));
				
				JLabel label = new JLabel(PCARD.pc.intl.getDialogText("Height:"));
				label.setPreferredSize(new Dimension(64, label.getPreferredSize().height));
				panel.add(label);
				JTextField area2 = new JTextField(""+PCARD.pc.stack.height);
				area2.setPreferredSize(new Dimension(64, area2.getPreferredSize().height));
				panel.add(area2);
				heightField = area2;
				topPanel.add(panel);
			}
			
			//パネルを追加する
			JPanel btmPanel = new JPanel();
			getContentPane().add("South",btmPanel);

			{
				JButton btn1 = DialogPlace.cancelButton();
				btn1.addActionListener(this);
				btmPanel.add(btn1);
				DialogPlace.escape(this, btn1);
			}
			
			{
				JButton btn2 = new JButton("OK");
				btn2.addActionListener(this);
				btmPanel.add(btn2);
				getRootPane().setDefaultButton(btn2);
				defaultButton = btn2;
			}

			DialogPlace.center(this, owner, 240, 160, -40); //(in the IDE the info window is hidden: over the card window)
			setUndecorated(true);//タイトルバー非表示
			
			SwingUtilities.invokeLater(new Runnable() {
				public void run() {
					if(defaultButton!=null) defaultButton.requestFocus();
				}
			});
			
			setVisible(true);
			
		}
		
		/** A card's size the program can draw (65536 × 65536 counted as 0 points, an int's overflow, and was taken) */
		static boolean usable(int width, int height){
			return width>32 && height>32 && width<=8192 && height<=8192 && (long)width*height < 4000L*3000;
		}

		public void actionPerformed(ActionEvent e) {
			if(e.getActionCommand().equals("OK")){
				int width = 0;
				int height = 0;
				try{
					width = Integer.valueOf(widthField.getText().trim());
					height = Integer.valueOf(heightField.getText().trim());
				}catch(Exception e2){
					
				}
				if(!usable(width, height)){
		    		new GDialog(PCARD.pc, PCARD.pc.intl.getDialogText("Illegal size.")
		    				,null,"OK",null,null);
		    		return; //(what was typed stays, to be put right)
				}
				else
				{
					final int w = width, h = height;
					edit(PCARD.pc.stack, () -> { PCARD.pc.stack.width = w; PCARD.pc.stack.height = h; });
					PCARD.pc.stack.windowNominal = null; //the window shows the whole card at its new size
					//width/heightは論理座標。2倍拡大モード中はウインドウ・mainPaneを
					//scale()倍しないとサイズが合わない。ツールバー幅・メニューバー高さ
					//なども込みで正しく計算してくれる既存のsetNewBounds()を使う
					//(以前は物理座標をそのまま使っていたため、拡大モードで
					//ウインドウが2倍サイズにならなかった)。
					PCARD.pc.setNewBounds();
				}
			}
			this.dispose();
		}
	}
}

class AuthColorButton extends CPButton
{
	private static final long serialVersionUID = 3564756897317769905L;

	/** the swatch's colour before a button has a hiliteColor */
	static final Color DEFAULT_HILITE = new Color(204, 204, 255);

	int type; //0 text, 1 background, 2 hilite (button), 3 the outline round a field's letters
	OObject obj;
	/** type 3: the outline's width, made 2 when a colour is chosen for no outline */
	javax.swing.JSpinner widthSpinner;
	/** type 2: the hilite colour's None box, unticked when a colour is chosen */
	JCheckBox hiliteNone;
	
	AuthColorButton(Color in_color, OObject obj, int type){
		super(in_color,0,0,false);
		this.obj = obj;
		this.type = type;
	}
	
	@Override
	String dialogTitle(){
		if(type==2) return PCARDFrame.pc.intl.getDialogText("Hilite Color");
		if(type==3) return International.tc("inspector", "Text Outline");
		return PCARDFrame.pc.intl.getToolText(type==0 ? "Text Color" : "Background Color");
	}

	@Override
	public void makeIcon(Color col){
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try {

		super.makeIcon(col);
		
		if(obj.getClass()==OButton.class){
			if(type==0) ((OButton)obj).setColor(col);
			if(type==1) ((OButton)obj).setBgColor(col);
			if(type==2){
				((OButton)obj).setHiliteColor(col);
				if(hiliteNone!=null) hiliteNone.setSelected(false);
			}
		}
		else if(obj.getClass()==OField.class){
			if(type==0) ((OField)obj).setColor(col);
			if(type==1) ((OField)obj).setBgColor(col);
			if(type==3){
				OField f = (OField)obj;
				f.setTextOutline(f.textOutlineWidth>0 ? f.textOutlineWidth : 2, col);
				if(widthSpinner!=null) widthSpinner.setValue((double)f.textOutlineWidth);
				if(f.parent instanceof OCardBase cb) cb.changed = true;
			}
		}
		OCard.reloadCurrentCard();

		} finally { AuthoringUndo.commit(before); }
	}
}


/** A shape's fill or stroke swatch in the inspector: the colour chosen goes to the shape at once (one undo step each). */
class ShapeColorButton extends CPButton
{
	private static final long serialVersionUID = 1L;
	final OShape shape;
	final boolean fill;
	final JCheckBox none;

	ShapeColorButton(OShape shape, boolean fill, JCheckBox none){
		super(fill ? (shape.fillColor!=null ? shape.fillColor : shape.gradientStart!=null ? shape.gradientStart : Color.WHITE)
			: (shape.strokeColor!=null ? shape.strokeColor : Color.BLACK), 0, 0, false);
		this.shape = shape;
		this.fill = fill;
		this.none = none;
		setName(fill ? "shapeFill" : "shapeStroke");
		setToolTipText(International.tc("shape", fill ? "Fill" : "Stroke"));
	}

	@Override
	String dialogTitle(){ return International.tc("shape", fill ? "Fill" : "Stroke"); }

	@Override
	public void makeIcon(Color col){
		super.makeIcon(col);
		if(shape==null) return; //(CPButton's constructor)
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			if(fill){
				shape.fillColor = col;
				shape.gradientStart = null; shape.gradientEnd = null; //one colour: a plain fill, as Shape Info's swatch
				if(shape.texturePng!=null) shape.setTexture(null);
			}
			else{
				shape.strokeColor = col;
				if(shape.strokeWidth<=0) shape.strokeWidth = 1;
			}
			if(none!=null) none.setSelected(false);
			shape.changed();
			shape.repaintView();
			ShapeTool.refresh();
		} finally { AuthoringUndo.commit(before); }
	}

	/** None ticked: no fill (or no line); unticked: the swatch's colour again. */
	void applyNone(boolean on){
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			if(fill){
				if(on){ shape.fillColor = null; shape.gradientStart = null; shape.gradientEnd = null; if(shape.texturePng!=null) shape.setTexture(null); }
				else shape.fillColor = color;
			}
			else{
				shape.strokeColor = on ? null : color;
				if(!on && shape.strokeWidth<=0) shape.strokeWidth = 1;
			}
			shape.changed();
			shape.repaintView();
			ShapeTool.refresh();
		} finally { AuthoringUndo.commit(before); }
	}
}
