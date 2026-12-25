import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

import javax.swing.*;
import javax.swing.event.ListSelectionEvent;

public class GFontDialog extends JDialog implements ActionListener {
	/**
	 * 
	 */
	private static final long serialVersionUID = 1L;
	static String selectedFont="";
	static int selectedSize;
	static int selectedStyle;
	static int selectedAlign;
	static MyTextArea sampleArea;
	PCARDFrame owner;
	
	GFontDialog(PCARDFrame owner, String defaultFont, int defaultSize, int defaultStyle, int defaultAlign) {
		super(owner,true);
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		this.owner = owner;
		//what the dialog opens with is what it ends with unless something is chosen: also a size the list lacks (144, 200)
		selectedFont = defaultFont;
		selectedSize = defaultSize;
		selectedStyle = defaultStyle;
		selectedAlign = defaultAlign;
		getContentPane().setLayout(null);
		setTitle(PCARD.pc.intl.getDialogText("Font"));
		
		//サンプル表示
		if(International.uses("ja")){
			sampleArea = new MyTextArea("Sample Text\nこれはサンプルです");
		}else{
			sampleArea = new MyTextArea("Sample Text");
		}
		sampleArea.fldData = new OField(null, 0);
		sampleArea.fldData.width = 400;
		sampleArea.fldData.dontWrap = true;
		//MyTextArea#setBoundsはカード上のフィールド向けに表示倍率を掛ける。
		//このサンプルは倍率の掛からないダイアログ部品なので、Swing座標を直接指定する。
		//通常のsetBoundsを使うと2倍表示時に高さ192pxとなり、直下のリストへ重なる。
		setSampleBounds(sampleArea);
		sampleArea.setMargin(new Insets(0,0,0,0));
		sampleArea.setEditable(false);
		sampleArea.setFocusable(false);
		setStyleSample(defaultFont, defaultSize, defaultStyle, defaultAlign);
		getContentPane().add(sampleArea);

		//フォント用スクロール
		JScrollPane scrl = new JScrollPane();
		scrl.setBounds(4,96,192,156);
		scrl.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
		scrl.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		getContentPane().add(scrl);

		//フォントリスト
		//以前はMyTextArea(1行1エントリのプレーンテキスト)に自前でクリック位置→
		//行番号の計算・選択ハイライトの手描き・キャレット移動によるスクロール
		//追従を実装していたが、JTextAreaの既定のキャレット追従スクロール
		//(DefaultCaretのadjustVisibility)がJViewportのスクロールと絡んで
		//非同期に発火するため、スクロール後に新しく見える行の再描画が
		//行われず、リストの一部が白いまま残ってしまう不具合があった
		//(フォントサイズのリストで上半分が白くなって見えなくなる不具合)。
		//選択・スクロールを自前で再実装するのではなく、Swing標準のJListに
		//置き換えることで、この種の不具合が起きないようにする。
	    //macOS's hidden system families (".AppleSystemUIFont") are not for documents. As the Font menu (FontMenuOrder): the
	    //recent and usual fonts first, a line, then every family
	    java.util.List<String> families = new java.util.ArrayList<String>(new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER){{
	    	for(String n : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) if(!n.startsWith(".")) add(n);
	    }});
	    java.util.List<String> rows = new java.util.ArrayList<String>();
	    final java.util.Set<Integer> lineAbove = new java.util.HashSet<Integer>();
	    for(java.util.List<String> sec : FontMenuOrder.topSections(families, International.uses("ja"))){
	    	if(!rows.isEmpty()) lineAbove.add(rows.size());
	    	rows.addAll(sec);
	    }
	    if(!rows.isEmpty()) lineAbove.add(rows.size());
	    rows.addAll(families);
	    final String fontFamilyNames[] = rows.toArray(new String[0]);
		JList<String> fontList = new JList<String>(fontFamilyNames);
		fontList.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
		//フォーカスが外れているとLook&Feel次第では選択行がほとんど分からない
		//色になってしまうため、常にはっきり見えるようSystemColor.textHighlightを
		//明示しておく(以前の自前描画のリストと同じ見た目に揃える)。
		fontList.setSelectionBackground(SystemColor.textHighlight);
		fontList.setSelectionForeground(SystemColor.textHighlightText);
		fontList.setCellRenderer(new DefaultListCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus){
				JComponent c = (JComponent)super.getListCellRendererComponent(list, value, index, selected, focus);
				if(lineAbove.contains(index)) c.setBorder(BorderFactory.createCompoundBorder(
					BorderFactory.createMatteBorder(1, 0, 0, 0, Color.GRAY), c.getBorder()));
				return c;
			}
		});
		fontList.addListSelectionListener(this::fontSelectionChanged);
		scrl.setViewportView(fontList);

		//行選択: the first row of the font (the top part when it is there)
	    for(int i=0; i<fontFamilyNames.length;i++) {
	    	if(defaultFont.equalsIgnoreCase(fontFamilyNames[i])){
                fontList.setSelectedIndex(i);
                fontList.ensureIndexIsVisible(i);
                selectedFont = defaultFont; //(as it was written: "geneva" stays "geneva")
                break;
	    	}
	    }

		//サイズ用スクロール
		JScrollPane sizeScrl = new JScrollPane();
		sizeScrl.setBounds(200,96,54,156);
		sizeScrl.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
		sizeScrl.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		getContentPane().add(sizeScrl);

		//サイズリスト(フォントリストと同じ理由でJListにしてある)
	    final String sizeStrings[] = new String[defaultSize>127 ? 128 : 127];
	    for(int i=1; i<=127;i++) {
            sizeStrings[i-1] = String.valueOf(i);
	    }
	    if(defaultSize>127) sizeStrings[127] = String.valueOf(defaultSize);
	    JList<String> sizeList = new JList<String>(sizeStrings);
	    sizeList.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
	    sizeList.setSelectionBackground(SystemColor.textHighlight);
	    sizeList.setSelectionForeground(SystemColor.textHighlightText);
	    sizeList.addListSelectionListener(this::sizeSelectionChanged);
	    sizeScrl.setViewportView(sizeList);

		//行選択
	    int sizeRow = Math.min(defaultSize, sizeStrings.length)-1;
	    sizeList.setSelectedIndex(sizeRow);
	    sizeList.ensureIndexIsVisible(sizeRow);

		//パネル
	    JPanel stylePanel = new JPanel();
	    stylePanel.setBounds(254,96,140,156);
	    stylePanel.setLayout(new GridLayout(8,1));
	    getContentPane().add(stylePanel);
		
		//スタイル
	    JCheckBox check = new JCheckBox(PCARD.pc.intl.getDialogText("Bold"));
		check.setActionCommand("Bold");
		check.setSelected((defaultStyle&1)>0);
		check.addActionListener(this);
		stylePanel.add(check);
		
	    check = new JCheckBox(PCARD.pc.intl.getDialogText("Italic"));
		check.setActionCommand("Italic");
		check.setSelected((defaultStyle&2)>0);
		check.addActionListener(this);
		stylePanel.add(check);
		
	    check = new JCheckBox(PCARD.pc.intl.getDialogText("Underline"));
		check.setActionCommand("Underline");
		check.setSelected((defaultStyle&4)>0);
		check.addActionListener(this);
		stylePanel.add(check);
		
	    check = new JCheckBox(PCARD.pc.intl.getDialogText("Outline"));
		check.setActionCommand("Outline");
		check.setSelected((defaultStyle&8)>0);
		check.addActionListener(this);
		stylePanel.add(check);
		
	    check = new JCheckBox(PCARD.pc.intl.getDialogText("Shadow"));
		check.setActionCommand("Shadow");
		check.setSelected((defaultStyle&16)>0);
		check.addActionListener(this);
		stylePanel.add(check);
		
	    check = new JCheckBox(PCARD.pc.intl.getDialogText("Condensed"));
		check.setActionCommand("Condensed");
		check.setSelected((defaultStyle&32)>0);
		check.addActionListener(this);
		stylePanel.add(check);
		
	    check = new JCheckBox(PCARD.pc.intl.getDialogText("Extend"));
		check.setActionCommand("Extend");
		check.setSelected((defaultStyle&64)>0);
		check.addActionListener(this);
		stylePanel.add(check);

	    check = new JCheckBox(PCARD.pc.intl.getDialogText("Group"));
		check.setActionCommand("Group");
		check.setSelected((defaultStyle&128)>0);
		check.addActionListener(this);
		stylePanel.add(check);

		if(defaultAlign!=-1){
			//パネル
		    JPanel alignPanel = new JPanel();
		    alignPanel.setBounds(0,250,400,300);
		    alignPanel.setLayout(new FlowLayout());
		    getContentPane().add(alignPanel);
		    
		    ButtonGroup group = new ButtonGroup();
		    
		    JRadioButton radio = new JRadioButton(PCARD.pc.intl.getDialogText("Align Left"));
		    radio.setName("Align Left");
		    radio.setActionCommand("Align Left");
		    radio.setSelected(defaultAlign==0);
		    radio.addActionListener(this);
		    group.add(radio);
		    alignPanel.add(radio);
			
		    radio = new JRadioButton(PCARD.pc.intl.getDialogText("Align Center"));
		    radio.setName("Align Center");
		    radio.setActionCommand("Align Center");
		    radio.setSelected(defaultAlign==1);
		    radio.addActionListener(this);
		    group.add(radio);
		    alignPanel.add(radio);
			
		    radio = new JRadioButton(PCARD.pc.intl.getDialogText("Align Right"));
		    radio.setName("Align Right");
		    radio.setActionCommand("Align Right");
		    radio.setSelected(defaultAlign==2);
		    radio.addActionListener(this);
		    group.add(radio);
		    alignPanel.add(radio);
		}
	    
		DialogPlace.center(this, owner, 400, 320, 12);

		setResizable(false);
		setVisible(true);
		//a font chosen here becomes one of the recent fonts (of the Font menu too)
		if(selectedFont!=null && !selectedFont.equalsIgnoreCase(defaultFont)) FontMenuOrder.used(selectedFont);
	}

	static void setSampleBounds(MyTextArea area) {
		area.setBoundsRaw(0, 0, 400, 96);
	}

	@Override
	public void actionPerformed(ActionEvent e) {
		String name = e.getActionCommand();
		if(name.equals("Bold")){
			selectedStyle = (selectedStyle&(~1))|
				(((JCheckBox)e.getSource()).isSelected()?1:0);
		}
		else if(name.equals("Italic")){
			selectedStyle = (selectedStyle&(~2))|
				(((JCheckBox)e.getSource()).isSelected()?2:0);
		}
		else if(name.equals("Underline")){
			selectedStyle = (selectedStyle&(~4))|
				(((JCheckBox)e.getSource()).isSelected()?4:0);
		}
		else if(name.equals("Outline")){
			selectedStyle = (selectedStyle&(~8))|
				(((JCheckBox)e.getSource()).isSelected()?8:0);
		}
		else if(name.equals("Shadow")){
			selectedStyle = (selectedStyle&(~16))|
				(((JCheckBox)e.getSource()).isSelected()?16:0);
		}
		else if(name.equals("Condensed")){
			selectedStyle = (selectedStyle&(~32))|
				(((JCheckBox)e.getSource()).isSelected()?32:0);
		}
		else if(name.equals("Extend")){
			selectedStyle = (selectedStyle&(~64))|
				(((JCheckBox)e.getSource()).isSelected()?64:0);
		}
		else if(name.equals("Group")){
			selectedStyle = (selectedStyle&(~128))|
				(((JCheckBox)e.getSource()).isSelected()?128:0);
		}
		else if(name.equals("Align Left")){
			selectedAlign = 0;
		}
		else if(name.equals("Align Center")){
			selectedAlign = 1;
		}
		else if(name.equals("Align Right")){
			selectedAlign = 2;
		}
		setStyleSample(selectedFont, selectedSize, selectedStyle, selectedAlign);
	}
	
    private void fontSelectionChanged(ListSelectionEvent e) {
        @SuppressWarnings("unchecked")
        JList<String> list = (JList<String>)e.getSource();
        String value = list.getSelectedValue();
        if(value==null) return;
        selectedFont = value;
        setStyleSample(selectedFont, selectedSize, selectedStyle, selectedAlign);
    }

    private void sizeSelectionChanged(ListSelectionEvent e) {
        @SuppressWarnings("unchecked")
        JList<String> list = (JList<String>)e.getSource();
        String value = list.getSelectedValue();
        if(value==null) return;
        selectedSize = Integer.parseInt(value);
        setStyleSample(selectedFont, selectedSize, selectedStyle, selectedAlign);
    }

    private void setStyleSample(String font, int size, int style, int align){

		sampleArea.fldData.textFont = font;
		sampleArea.fldData.textSize = size;
		sampleArea.fldData.textStyle = style;
		sampleArea.fldData.textAlign = align;
		
		int javaStyle = Font.PLAIN;
		if((1&style)>0){
			javaStyle |= Font.BOLD;
		}
		if((2&style)>0){
			javaStyle |= Font.ITALIC;
		}
		Font ffont = new Font(font, javaStyle, size);
		sampleArea.setFont(ffont);
		
		if(owner.tool!=null && owner.tool.getClass() ==TypeTool.class){
			TypeTool tool = (TypeTool)owner.tool;
			if(tool.area!=null){
				tool.area.fldData.textFont = font;
				tool.area.fldData.textSize = size;
				tool.area.fldData.textStyle = style;
				tool.area.fldData.textAlign = align;
				tool.area.setFont(ffont);
			}
		}
    }

}
