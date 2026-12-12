import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;

/**
 * Objects ▸ 3D Look… (SHADER-SPEC-ja.md §11): the stack's look of its 3D - a preset, then exposure, the filmic curve,
 * contrast, saturation, warmth, tint, vignette, the light from the sky and from the ground, and the shader models use when
 * they choose none, bloom (bright parts glow), the paper the picture is laid on, two-colour dots. Every change is applied at once and the card's 3D drawn again, so the author sees the whole card while
 * moving a slider. Revert puts back the look the window opened with; Standard the defaults.
 */
final class Look3DWindow extends JDialog {
	private static Look3DWindow window;

	static void open(){
		if(PCARD.pc==null||PCARD.pc.stack==null)return;
		if(window==null||!window.isDisplayable()||window.stack!=PCARD.pc.stack)window=new Look3DWindow(PCARD.pc.stack);
		window.setVisible(true);
		window.toFront();
	}

	private final OStack stack;
	private final String opened;
	private boolean filling;
	private final JComboBox<String> preset;
	private final JPanel rows=new JPanel(new GridBagLayout());
	private int row;
	private final java.util.List<Runnable> refreshers=new java.util.ArrayList<>();

	private Look3DWindow(OStack st){
		super(PCARD.pc,International.t("3D Look"),false);
		this.stack=st;
		this.opened=Scene3DLook.text(st);
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		rows.setBorder(BorderFactory.createEmptyBorder(10,12,6,12));

		String[] ids=Scene3DLook.presets();
		String[] names=new String[ids.length+1];
		for(int i=0;i<ids.length;i++)names[i]=Look3DNames.preset(ids[i]);
		names[ids.length]=International.t("Custom");
		preset=new JComboBox<>(names);
		preset.addActionListener(e->{
			if(filling)return;
			int i=preset.getSelectedIndex();
			if(i>=0&&i<ids.length){ Scene3DLook.preset(stack,ids[i]); refresh(); }
		});
		add(International.t("Look:"),preset,null);
		slider(International.t("Exposure:"),"exposure",-3,3,0.05,International.t("Brighter or darker, in stops"));
		JCheckBox filmic=new JCheckBox(International.t("Filmic"));
		filmic.setToolTipText(International.t("Bright places roll off instead of turning white"));
		filmic.addActionListener(e->change("toneMap",filmic.isSelected()?"filmic":"none"));
		refreshers.add(()->filmic.setSelected("filmic".equals(Scene3DLook.get(stack,"toneMap"))));
		add(International.t("Tone:"),filmic,null);
		slider(International.t("Contrast:"),"contrast",0.5,2,0.01,null);
		slider(International.t("Saturation:"),"saturation",0,2,0.01,International.t("0 is black and white"));
		slider(International.t("Warmth:"),"warmth",-1,1,0.01,International.t("Warmer to the right, cooler to the left"));
		colour(International.t("Tint:"),"tint");
		slider(International.t("Vignette:"),"vignette",0,1,0.01,International.t("Darker toward the corners"));
		colour(International.t("Light from the sky:"),"skyLight");
		colour(International.t("Light from the ground:"),"groundLight");
		String[] shaders=Scene3DLook.defaultShaders();
		String[] shaderNames=new String[shaders.length];
		for(int i=0;i<shaders.length;i++)shaderNames[i]=Look3DNames.shader(shaders[i]);
		JComboBox<String> shader=new JComboBox<>(shaderNames);
		shader.setToolTipText(International.t("For models that choose no shader of their own"));
		shader.addActionListener(e->{ int i=shader.getSelectedIndex(); if(i>=0)change("defaultShader",shaders[i]); });
		refreshers.add(()->shader.setSelectedIndex(Math.max(0,java.util.Arrays.asList(shaders).indexOf(Scene3DLook.get(stack,"defaultShader")))));
		add(International.t("Shader:"),shader,null);
		// bright parts glowing (bloom3D: strength,threshold,radius)
		part(International.t("Bloom:"),"bloom",0,0,4,0.05,0,International.t("How much the bright parts glow (0: none)"));
		part(International.t("Glows above:"),"bloom",1,0,1,0.01,0.7,International.t("How bright a part must be to glow"));
		part(International.t("Glow radius:"),"bloom",2,1,64,1,12,International.t("Card pixels the glow spreads"));
		// laid on paper (paper3D: strength,paper)
		part(International.t("Paper texture:"),"paper",0,0,1,0.01,0,International.t("How much the paper shows (0: none)"));
		String[] papers=Scene3DLook.papers();
		String[] paperNames=new String[papers.length];
		for(int i=0;i<papers.length;i++)paperNames[i]=Look3DNames.paper(papers[i]);
		JComboBox<String> paper=new JComboBox<>(paperNames);
		paper.addActionListener(e->{ int i=paper.getSelectedIndex(); if(i>=0)setItem("paper",1,papers[i],new String[]{"0.5",papers[0]}); });
		refreshers.add(()->{ String[] p=Scene3DLook.get(stack,"paper").split(","); paper.setSelectedIndex(Math.max(0,p.length>1?java.util.Arrays.asList(papers).indexOf(p[1].trim()):0)); });
		add(International.t("Paper:"),paper,null);
		// two-colour dots, as a card on a classic Mac
		String[] dithers=Scene3DLook.dithers();
		String[] ditherNames=new String[dithers.length];
		for(int i=0;i<dithers.length;i++)ditherNames[i]=Look3DNames.dither(dithers[i]);
		JComboBox<String> dither=new JComboBox<>(ditherNames);
		dither.setToolTipText(International.t("Draw the 3D in two colours of dots"));
		dither.addActionListener(e->{ int i=dither.getSelectedIndex(); if(i>=0)change("dither",dithers[i]); });
		refreshers.add(()->dither.setSelectedIndex(Math.max(0,java.util.Arrays.asList(dithers).indexOf(Scene3DLook.get(stack,"dither")))));
		add(International.t("Dots:"),dither,null);
		slider(International.t("Dot size:"),"ditherSize",1,8,1,International.t("Card pixels a dot"));
		colour(International.t("Ink:"),"ditherInk");
		colour(International.t("Dot paper:"),"ditherPaper");

		JButton standard=new JButton(International.t("Standard")),revert=new JButton(International.t("Revert")),close=new JButton(International.t("Close"));
		standard.setToolTipText(International.t("The look every new stack has"));
		revert.setToolTipText(International.t("The look when this window opened"));
		standard.addActionListener(e->{ Scene3DLook.preset(stack,"standard"); refresh(); });
		revert.addActionListener(e->{ Scene3DLook.restore(stack,opened); refresh(); });
		close.addActionListener(e->dispose());
		JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT));
		buttons.add(standard); buttons.add(revert); buttons.add(close);
		getRootPane().setDefaultButton(close);

		getContentPane().add(rows,BorderLayout.CENTER);
		getContentPane().add(buttons,BorderLayout.SOUTH);
		refresh();
		pack();
		setResizable(false);
		setLocationRelativeTo(PCARD.pc);
	}

	private void change(String key,String value){
		if(filling)return;
		String problem=Scene3DLook.change(stack,key,value);
		if(problem!=null)java.awt.Toolkit.getDefaultToolkit().beep();
		showPreset();
	}
	private void showPreset(){
		boolean was=filling; filling=true;
		try{
			int i=java.util.Arrays.asList(Scene3DLook.presets()).indexOf(Scene3DLook.presetOf(stack));
			preset.setSelectedIndex(i>=0?i:preset.getItemCount()-1);
		}finally{ filling=was; }
	}
	private void refresh(){
		boolean was=filling; filling=true;
		try{ for(Runnable r:refreshers)r.run(); }finally{ filling=was; }
		showPreset();
	}

	private void add(String label,JComponent c,JComponent after){
		GridBagConstraints g=new GridBagConstraints();
		g.gridy=row++; g.insets=new Insets(3,4,3,4); g.anchor=GridBagConstraints.EAST;
		g.gridx=0; rows.add(new JLabel(label),g);
		g.gridx=1; g.anchor=GridBagConstraints.WEST; g.fill=GridBagConstraints.HORIZONTAL; g.weightx=1;
		rows.add(c,g);
		if(after!=null){ g.gridx=2; g.weightx=0; g.fill=GridBagConstraints.NONE; rows.add(after,g); }
	}

	/** A slider over min..max in so many steps, its value beside it */
	private void slider(String label,String key,double min,double max,double step,String tip){
		int steps=(int)Math.round((max-min)/step);
		JSlider s=new JSlider(0,steps);
		JLabel value=new JLabel();
		value.setPreferredSize(new java.awt.Dimension(44,value.getPreferredSize().height));
		if(tip!=null)s.setToolTipText(tip);
		s.getAccessibleContext().setAccessibleName(label.replace(":",""));
		java.util.function.DoubleSupplier now=()->min+s.getValue()*step;
		s.addChangeListener(e->{
			value.setText(Look3D.num((float)(Math.round(now.getAsDouble()*100)/100.0)));
			change(key,Look3D.num((float)(Math.round(now.getAsDouble()*1000)/1000.0)));
		});
		refreshers.add(()->{
			double v;
			try{ v=Double.parseDouble(Scene3DLook.get(stack,key)); }catch(NumberFormatException e){ v=min; }
			s.setValue((int)Math.round((Math.max(min,Math.min(max,v))-min)/step));
			value.setText(Scene3DLook.get(stack,key));
		});
		add(label,s,value);
	}

	/** One item of a value that is a list (bloom3D, paper3D): a slider; the list is made whole from the defaults when empty */
	private void part(String label,String key,int index,double min,double max,double step,double def,String tip){
		int steps=(int)Math.round((max-min)/step);
		JSlider s=new JSlider(0,steps);
		JLabel value=new JLabel();
		value.setPreferredSize(new java.awt.Dimension(44,value.getPreferredSize().height));
		if(tip!=null)s.setToolTipText(tip);
		s.getAccessibleContext().setAccessibleName(label.replace(":",""));
		s.addChangeListener(e->{
			if(filling)return;
			double v=min+s.getValue()*step;
			value.setText(Look3D.num((float)(Math.round(v*100)/100.0)));
			String[] defaults=key.equals("bloom")?new String[]{"0.5","0.7","12"}:new String[]{"0.5","washi"};
			setItem(key,index,Look3D.num((float)(Math.round(v*1000)/1000.0)),defaults);
		});
		refreshers.add(()->{
			String[] p=Scene3DLook.get(stack,key).split(",");
			double v=def;
			if(index<p.length)try{ v=Double.parseDouble(p[index].trim()); }catch(NumberFormatException e){}
			s.setValue((int)Math.round((Math.max(min,Math.min(max,v))-min)/step));
			value.setText(Look3D.num((float)v));
		});
		add(label,s,value);
	}
	/** Sets one item of a list value (the others as they are, or the defaults); a first item of 0 turns it off */
	private void setItem(String key,int index,String item,String[] defaults){
		String now=Scene3DLook.get(stack,key);
		String[] p=now.isEmpty()?defaults.clone():now.split(",");
		if(p.length<defaults.length){ String[] q=defaults.clone(); System.arraycopy(p,0,q,0,p.length); p=q; }
		p[index]=item;
		change(key,index==0&&Double.parseDouble(item)==0?"":String.join(",",p));
	}

	private void colour(String label,String key){
		ShapeInfoPanel.ColorButton b=new ShapeInfoPanel.ColorButton(Color.WHITE);
		b.getAccessibleContext().setAccessibleName(label.replace(":",""));
		b.onChange=()->{ if(b.color!=null)change(key,b.color.getRed()+","+b.color.getGreen()+","+b.color.getBlue()); };
		refreshers.add(()->{
			String[] p=Scene3DLook.get(stack,key).split(",");
			try{ b.setColor(new Color(Integer.parseInt(p[0].trim()),Integer.parseInt(p[1].trim()),Integer.parseInt(p[2].trim()))); }
			catch(RuntimeException e){ b.setColor(Color.WHITE); }
		});
		add(label,b,null);
	}
}
