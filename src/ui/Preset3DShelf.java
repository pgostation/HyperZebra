import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.image.BufferedImage;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;

/**
 * The 3D shelf (3D-MODELER-SPEC-ja.md §9): Objects ▸ 3D Presets…. The presets as pictures, in the order a scene is built:
 * the background (the sky, rooms, the ground), then the main things (shapes). A click puts one in the card's 3D space (the
 * background's while the background is edited) and starts editing it there; a sky button sets the card's sky. The pictures
 * are drawn in software the first time the shelf opens and kept.
 */
final class Preset3DShelf extends JDialog implements IdeHostable {
	// the single-window IDE (GIde) shows it in the strip below the card (the card it puts things in stays in view)
	@Override public void setVisible(boolean visible){
		if(visible&&GIde.showHosted(this))return;
		if(!visible&&GIde.isHosted(this))GIde.unhost(this);
		super.setVisible(visible);
	}
	@Override public void toFront(){ if(GIde.showHosted(this))return; super.toFront(); }
	@Override public void superSetVisible(boolean visible){ super.setVisible(visible); }
	@Override public void dispose(){ GIde.unhost(this); super.dispose(); }
	@Override public boolean belongsTo(OStack s){ return true; } // (it puts things in the stack in the card window)
	@Override public boolean dockable(){ return true; }
	@Override public boolean dockFirst(){ return true; }
	@Override public void hostedShown(){ hintText(); }

	private static Preset3DShelf shelf;
	private static final java.util.Map<String,ImageIcon> ICONS=new java.util.concurrent.ConcurrentHashMap<>();
	private static final int THUMB=88;

	static void open(){
		if(shelf==null||!shelf.isDisplayable())shelf=new Preset3DShelf();
		shelf.ownPresets();
		shelf.hintText();
		shelf.setVisible(true);
		shelf.toFront();
	}

	private Preset3DShelf(){
		super(PCARD.pc,International.t("3D Presets"),false);
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		JTabbedPane tabs=new JTabbedPane();
		JPanel back=column();
		back.add(heading(International.t("Sky")));
		JPanel skies=new JPanel(new GridLayout(0,4,4,4)); // (rows of four: as wide as the window, not one long row)
		skies.setBorder(BorderFactory.createEmptyBorder(2,8,4,8));
		skies.setAlignmentX(LEFT_ALIGNMENT);
		for(String[] look:Sky3D.LOOKS){
			JButton b=new JButton(International.t(look[0]));
			b.addActionListener(e->setSky(look[1]));
			skies.add(b);
		}
		back.add(skies);
		section(back,Presets3D.BACKGROUND,"room",International.t("Rooms"));
		section(back,Presets3D.BACKGROUND,"ground",International.t("Ground"));
		tabs.addTab(International.t("Background"),scroll(back));
		JPanel main=column();
		main.add(own);
		section(main,Presets3D.MAIN,"building",International.t("Buildings"));
		section(main,Presets3D.MAIN,"vehicle",International.t("Vehicles"));
		section(main,Presets3D.MAIN,"figure",International.t("People and Animals"));
		section(main,Presets3D.MAIN,"shape",International.t("Shapes"));
		tabs.addTab(International.t("Main Things"),scroll(main));
		JPanel decor=column();
		section(decor,Presets3D.DECOR,"furniture",International.t("Furniture"));
		section(decor,Presets3D.DECOR,"prop",International.t("Small Things"));
		section(decor,Presets3D.DECOR,"nature",International.t("Nature"));
		section(decor,Presets3D.DECOR,"town",International.t("Town"));
		section(decor,Presets3D.DECOR,"road",International.t("Roads and Fences"));
		tabs.addTab(International.t("Decoration"),scroll(decor));
		getContentPane().add(tabs,BorderLayout.CENTER);
		hint.setBorder(BorderFactory.createEmptyBorder(4,8,6,8));
		getContentPane().add(hint,BorderLayout.SOUTH);
		setSize(new Dimension(560,520));
		setLocationRelativeTo(PCARD.pc);
	}

	/** (words that wrap: the strip below the card in the IDE is narrower than the window, and a label was cut) */
	private final javax.swing.JTextArea hint=new javax.swing.JTextArea();
	{
		hint.setEditable(false); hint.setFocusable(false); hint.setOpaque(false);
		hint.setLineWrap(true); hint.setWrapStyleWord(true);
		hint.setFont(javax.swing.UIManager.getFont("Label.font"));
	}
	/** What changes the sizes of what is put: the inspector in the IDE, its info window in the card window */
	void hintText(){
		hint.setText(GIde.active?International.t("Click one to put it in the card's 3D space. The inspector changes its sizes.")
			:International.t("Click one to put it in the card's 3D space. Its info window changes its sizes."));
	}

	/** The stack's own presets (§8.3): its template3Ds made from a preset's model, at the top of the main things */
	private final JPanel own=column();
	void ownPresets(){
		own.removeAll();
		OStack st=HZ.stack();
		JPanel grid=new JPanel(new GridLayout(0,5,4,4));
		grid.setBorder(BorderFactory.createEmptyBorder(2,8,4,8));
		grid.setAlignmentX(LEFT_ALIGNMENT);
		int count=0;
		if(st!=null)for(OBehavior t:st.behaviors){
			String recipe=Scene3DTemplates.recipeOf(t);
			if(recipe==null)continue;
			Recipe3D r=Presets3D.recipe(recipe,null);
			if(r==null)continue;
			JButton b=new JButton(t.name);
			b.setVerticalTextPosition(SwingConstants.BOTTOM); b.setHorizontalTextPosition(SwingConstants.CENTER);
			b.setToolTipText(International.t("Made from {0}",International.t(Scene3DPresets.label(r.kind.id))));
			b.setIcon(icon("template|"+r.canonical(),b,()->Scene3DPresets.thumbnail(r,THUMB)));
			b.setPreferredSize(new Dimension(THUMB+16,THUMB+30));
			b.setFont(b.getFont().deriveFont(10f));
			b.addActionListener(e->putTemplate(t));
			grid.add(b);
			count++;
		}
		if(count>0){ own.add(heading(International.t("This Stack"))); own.add(grid); }
		own.revalidate(); own.repaint();
	}
	private static void putTemplate(OBehavior t){
		OCardBase owner=Scene3DCardEdit.owner();
		if(owner==null)return;
		Scene3DWorld.of(owner,true); // (the card's space first: the step's snapshot holds it, so Undo takes back what is put in it)
		AuthoringUndo.Snapshot undo=AuthoringUndo.capture();
		try{
			ONode3D n=Scene3DTemplates.instantiate(t,Scene3DWorld.of(owner,true).shape,"");
			if(!n.recipe.isEmpty())Scene3DPresets.apply(n,n.recipe); // (its parts)
			Scene3DWorld.standInView(owner,n); // (not where the template's model was: in the card's view, on the floor)
			owner.changed=true;
			AuthoringUndo.commit(undo);
			Scene3DCardEdit.edit(owner,n);
		}catch(xTalkException e){
			java.awt.Toolkit.getDefaultToolkit().beep();
		}
	}

	private static JPanel column(){ JPanel p=new JPanel(); p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS)); return p; }
	private static JScrollPane scroll(JPanel p){
		JPanel top=new WidthOfView(); top.add(p,BorderLayout.NORTH);
		JScrollPane s=new JScrollPane(top,JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		s.getVerticalScrollBar().setUnitIncrement(16); s.setBorder(null);
		return s;
	}
	/** A page as wide as the scroll pane's view (it scrolls only down) */
	private static final class WidthOfView extends JPanel implements javax.swing.Scrollable {
		WidthOfView(){ super(new BorderLayout()); }
		@Override public Dimension getPreferredScrollableViewportSize(){ return getPreferredSize(); }
		@Override public int getScrollableUnitIncrement(java.awt.Rectangle r,int o,int d){ return 16; }
		@Override public int getScrollableBlockIncrement(java.awt.Rectangle r,int o,int d){ return r.height; }
		@Override public boolean getScrollableTracksViewportWidth(){ return true; }
		@Override public boolean getScrollableTracksViewportHeight(){ return false; }
	}
	private static JLabel heading(String text){
		JLabel l=new JLabel(text);
		l.setFont(l.getFont().deriveFont(java.awt.Font.BOLD));
		l.setBorder(BorderFactory.createEmptyBorder(10,8,2,8));
		l.setAlignmentX(LEFT_ALIGNMENT);
		return l;
	}

	/** A heading and a grid of the presets of one category */
	private void section(JPanel into,String layer,String category,String title){
		into.add(heading(title));
		JPanel grid=new JPanel(new GridLayout(0,5,4,4));
		grid.setBorder(BorderFactory.createEmptyBorder(2,8,4,8));
		grid.setAlignmentX(LEFT_ALIGNMENT);
		List<Presets3D.Info> list=Presets3D.list();
		for(Presets3D.Info info:list){
			if(!info.layer.equals(layer)||!info.category.equals(category))continue;
			JButton b=new JButton(International.t(Scene3DPresets.label(info.id)));
			b.setVerticalTextPosition(SwingConstants.BOTTOM); b.setHorizontalTextPosition(SwingConstants.CENTER);
			b.setToolTipText(International.t(info.look));
			b.getAccessibleContext().setAccessibleDescription(International.t(info.look));
			b.setIcon(icon(info.id,b));
			b.setPreferredSize(new Dimension(THUMB+16,THUMB+30));
			b.setFont(b.getFont().deriveFont(10f));
			b.addActionListener(e->put(info.id));
			grid.add(b);
		}
		into.add(grid);
	}

	/** The picture of a preset (drawn in the background the first time; a blank square meanwhile) */
	private static ImageIcon icon(String id,JButton b){ return icon(id,b,()->Scene3DPresets.thumbnail(id,THUMB)); }
	private static ImageIcon icon(String id,JButton b,java.util.function.Supplier<int[]> draw){
		ImageIcon known=ICONS.get(id);
		if(known!=null)return known;
		new SwingWorker<ImageIcon,Void>(){
			@Override protected ImageIcon doInBackground(){
				int[] px=draw.get();
				BufferedImage img=new BufferedImage(THUMB,THUMB,BufferedImage.TYPE_INT_ARGB);
				img.setRGB(0,0,THUMB,THUMB,px,0,THUMB);
				return new ImageIcon(img);
			}
			@Override protected void done(){
				try{ ImageIcon i=get(); ICONS.put(id,i); b.setIcon(i); }catch(Exception ignored){}
			}
		}.execute();
		BufferedImage blank=new BufferedImage(THUMB,THUMB,BufferedImage.TYPE_INT_ARGB);
		return new ImageIcon(blank);
	}

	private static void put(String id){
		OCardBase owner=Scene3DCardEdit.owner();
		if(owner==null)return;
		Scene3DWorld.of(owner,true); // (the card's space first: the step's snapshot holds it, so Undo takes back what is put in it)
		AuthoringUndo.Snapshot undo=AuthoringUndo.capture();
		try{
			ONode3D n=Scene3DPresets.place(owner,id);
			AuthoringUndo.commit(undo);
			Scene3DCardEdit.edit(owner,n);
		}catch(xTalkException e){
			java.awt.Toolkit.getDefaultToolkit().beep();
		}
	}
	private static void setSky(String value){
		OCardBase owner=Scene3DCardEdit.owner();
		if(owner==null)return;
		Scene3DWorld.of(owner,true); // (the card's space first: the step's snapshot holds it, so Undo takes back what is put in it)
		AuthoringUndo.Snapshot undo=AuthoringUndo.capture();
		try{
			Scene3DWorld.setProperty(owner,"sky3d",value);
			owner.changed=true;
			AuthoringUndo.commit(undo);
		}catch(xTalkException e){
			java.awt.Toolkit.getDefaultToolkit().beep();
		}
	}
}
