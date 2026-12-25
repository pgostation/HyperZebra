import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/**
 * 3D Scene Info (3D-BASIC-SPEC-ja.md §10): the scene's things in a list on the left (the scene itself first), the chosen
 * one's settings on the right. As in the other info windows every change goes to the card at once and Close ends it; Edit
 * > Undo takes back the whole visit. Settings go through the same properties scripts set (ONode3D, OMaterial3D,
 * Scene3DPart), so they are checked and saved the same way.
 */
final class Scene3DInfoPanel extends JPanel {
	final OShape shape;
	final Scene3DPart part;
	private final DefaultListModel<Object> items=new DefaultListModel<>();
	private final JList<Object> list=new JList<>(items);
	private final JPanel detail=new JPanel(new BorderLayout());
	private final JButton delete=new JButton(International.t("Delete"));
	private JButton duplicate;
	/** Script… was clicked: the window closes and the script editor opens for this object */
	OObject scriptOf;
	/** A change is being shown in the fields (no writing back) */
	private boolean filling;
	/** The scene through an editor camera, with handles to move, turn and size the chosen thing (0.2) */
	final Scene3DEditView view;
	final JToggleButton[] modes=new JToggleButton[3];

	/** The IDE's inspector: only the chosen thing's settings, no list or view (the card window is the view) */
	private final boolean compact;
	/** Told after a setting was written (the inspector: the card's 3D editing draws again) */
	private Runnable afterSet;
	/** The form shown on the right (the window): its rows wrap again when the window is sized */
	private Form shown;
	/** The right-hand pane's width in the window: wide enough for a model's rows, which wrap rather than scroll sideways */
	private static final int DETAIL_WIDTH=460;
	/** The window's height: as much of the screen as suits (fewer settings that need scrolling) */
	private static int windowHeight(){
		java.awt.Rectangle r=java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		return Math.max(400,Math.min(820,r.height-200));
	}

	Scene3DInfoPanel(OShape shape){ this(shape,false); }

	/**
	 * The settings of a node of a card's 3D space (null: the space's own), for the IDE's inspector: the info window's form
	 * without its list and view. {@code afterSet} runs after each change (the view drawn again).
	 */
	static JComponent inspector(OShape shape,ONode3D n,Runnable afterSet){
		Scene3DInfoPanel p=new Scene3DInfoPanel(shape,true);
		p.afterSet=afterSet;
		p.reloadList(n);
		return p;
	}

	private Scene3DInfoPanel(OShape shape,boolean compact){
		super(new BorderLayout(12,0));
		this.shape=shape; this.part=shape.scene3d;
		this.compact=compact;
		if(compact){
			view=null;
			list.addListSelectionListener(e->{ if(!e.getValueIsAdjusting())showDetail(); });
			add(detail,BorderLayout.CENTER);
			return;
		}
		list.setCellRenderer(new DefaultListCellRenderer(){
			@Override public java.awt.Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean sel,boolean focus){
				return super.getListCellRendererComponent(l,label(v),i,sel,focus);
			}
		});
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.addListSelectionListener(e->{ if(!e.getValueIsAdjusting())showDetail(); });
		list.getAccessibleContext().setAccessibleName(International.t("Things in the scene"));
		JScrollPane scroll=new JScrollPane(list);
		scroll.setPreferredSize(new Dimension(200,windowHeight()-40));
		JButton add=new JButton(International.t("Add")+" ▾");
		add.setToolTipText(International.t("Add a model, camera or light"));
		add.addActionListener(e->addMenu().show(add,0,add.getHeight()));
		delete.setToolTipText(International.t("Delete the chosen thing"));
		delete.addActionListener(e->deleteSelected());
		JPanel buttons=new JPanel(new FlowLayout(FlowLayout.LEFT,4,4));
		JButton duplicate=new JButton(International.t("Duplicate"));
		duplicate.setToolTipText(International.t("A copy of the chosen thing and what is in it"));
		duplicate.addActionListener(e->{
			if(list.getSelectedValue() instanceof ONode3D n){
				ONode3D c=n.duplicate();
				c.position[0]+=0.5f; c.changed(); // (beside it, to be seen)
				reloadList(c);
			}
		});
		this.duplicate=duplicate;
		buttons.add(add); buttons.add(duplicate); buttons.add(delete);
		JPanel left=new JPanel(new BorderLayout());
		left.add(scroll,BorderLayout.CENTER); left.add(buttons,BorderLayout.SOUTH);
		add(left,BorderLayout.WEST);
		view=new Scene3DEditView(part);
		view.setPreferredSize(new Dimension(520,windowHeight()));
		view.ed.onChoose=n->{ if(!filling){ list.setSelectedValue(n!=null?n:shape,true); } };
		view.ed.onChanged=this::showDetail;
		JPanel tools=new JPanel(new FlowLayout(FlowLayout.LEFT,4,2));
		ButtonGroup g=new ButtonGroup();
		String[] names={International.t("Move"),International.t("Turn"),International.t("Size")};
		String[] tips={International.t("Drag the arrows to move (W)"),International.t("Drag the rings to turn (E)"),International.t("Drag the boxes to size (R)")};
		for(int i=0;i<3;i++){
			int m=i;
			modes[i]=new JToggleButton(names[i],i==0);
			modes[i].setToolTipText(tips[i]);
			modes[i].addActionListener(e->view.setMode(m));
			g.add(modes[i]); tools.add(modes[i]);
		}
		view.ed.onMode=()->modes[view.ed.mode].setSelected(true);
		JButton frame=new JButton(International.t("Frame"));
		frame.setToolTipText(International.t("Look at the chosen thing (F)"));
		frame.addActionListener(e->view.frameChosen());
		tools.add(frame);
		JToggleButton through=new JToggleButton(International.t("Camera View"));
		through.setToolTipText(International.t("See the scene as its camera does (the card's view)"));
		through.addActionListener(e->{ view.ed.throughCamera=through.isSelected(); view.repaint(); });
		view.ed.onThroughCamera=()->through.setSelected(view.ed.throughCamera);
		tools.add(through);
				JPanel middle=new JPanel(new BorderLayout());
		middle.add(tools,BorderLayout.NORTH);
		middle.add(view,BorderLayout.CENTER);
		add(middle,BorderLayout.CENTER);
		detail.setPreferredSize(new Dimension(DETAIL_WIDTH,windowHeight()));
		detail.addComponentListener(new java.awt.event.ComponentAdapter(){
			@Override public void componentResized(java.awt.event.ComponentEvent e){
				if(shown!=null){ shown.wrap(detailRoom()); detail.revalidate(); detail.repaint(); }
			}
		});
		add(detail,BorderLayout.EAST);
		reloadList(shape);
	}

	private static String label(Object v){
		if(v instanceof OShape s)return International.t("Scene")+(s.name.isEmpty()?"":" “"+s.name+"”");
		if(v instanceof ONode3D n){
			String kind=kindLabel(n);
			int depth=0;
			for(ONode3D q=n.parentNode();q!=null&&depth<32;q=q.parentNode())depth++;
			return "    ".repeat(depth)+kind+"  "+(n.name.isEmpty()?"id "+n.id:n.name);
		}
		return String.valueOf(v);
	}

	private static String kindLabel(ONode3D n){
		return switch(n.kind){ case ONode3D.CAMERA->International.t("Camera"); case ONode3D.LIGHT->International.t("Light"); case ONode3D.EMITTER->International.t("Emitter"); default->International.t("Model"); };
	}

	private void addTree(ONode3D n,int depth){
		items.addElement(n);
		if(depth<32)for(ONode3D c:n.children())addTree(c,depth+1);
	}

	private void reloadList(Object select){
		filling=true;
		items.clear();
		items.addElement(shape);
		// as a tree: each node with what is in it after it, indented
		for(ONode3D n:part.nodes)if(n.parentNode()==null)addTree(n,0);
		filling=false;
		list.setSelectedValue(select!=null&&items.contains(select)?select:shape,true);
		if(list.getSelectedIndex()<0)list.setSelectedIndex(0);
	}

	// ================================================================== adding and deleting

	JPopupMenu addMenu(){
		JPopupMenu m=new JPopupMenu();
		for(int i=0;i<PRIMITIVES.length;i++){
			String label=primitiveLabel(i),primitive=PRIMITIVES[i]+" "+PRIMITIVE_SIZES[i];
			JMenuItem it=new JMenuItem(label);
			it.addActionListener(e->{
				ONode3D n=part.addNode(ONode3D.MODEL,label);
				try{ n.setProperty("primitive",primitive); }catch(xTalkException ex){}
				reloadList(n);
			});
			m.add(it);
		}
		// the presets (3D-MODELER-SPEC-ja.md): a sub-menu for each kind
		javax.swing.JMenu presets=new javax.swing.JMenu(International.t("Preset"));
		java.util.Map<String,javax.swing.JMenu> kinds=new java.util.LinkedHashMap<>();
		for(Presets3D.Info info:Presets3D.list()){
			javax.swing.JMenu sub=kinds.computeIfAbsent(info.category,k->{
				javax.swing.JMenu j=new javax.swing.JMenu(International.t(Scene3DPresets.categoryLabel(k)));
				presets.add(j); return j;
			});
			String label=International.t(Scene3DPresets.label(info.id));
			JMenuItem it=new JMenuItem(label);
			it.setToolTipText(International.t(info.look));
			it.addActionListener(e->{
				ONode3D n=part.addNode(ONode3D.MODEL,label);
				try{ Scene3DPresets.apply(n,info.id); }catch(xTalkException ex){ part.removeNode(n); return; }
				reloadList(n);
			});
			sub.add(it);
		}
		m.add(presets);
		JMenuItem file=new JMenuItem(International.t("Model File…"));
		file.addActionListener(e->{
			File f=chooseModel();
			if(f==null)return;
			ONode3D n=part.addNode(ONode3D.MODEL,baseName(f));
			if(!importInto(n,f)){ part.removeNode(n); return; }
			reloadList(n);
		});
		m.add(file);
		JMenuItem spatial=new JMenuItem(International.t("Spatial Photo or Video…"));
		spatial.setToolTipText(International.t("A board showing each eye its own picture in a headset"));
		spatial.addActionListener(e->{
			File f=chooseSpatial();
			if(f==null)return;
			spatialInto(part,f,part.scene().camera,null,this,this::reloadList);
		});
		m.add(spatial);
		m.addSeparator();
		JMenuItem cam=new JMenuItem(International.t("Camera"));
		cam.addActionListener(e->{
			ONode3D n=part.addNode(ONode3D.CAMERA,International.t("Camera"));
			float[][] v=part.defaultView(); // (where the view was: over the hills when there are some)
			n.position=v[0]; n.rotation=Math3D.quatLookAt(v[0],v[1]);
			reloadList(n);
		});
		m.add(cam);
		JMenuItem light=new JMenuItem(International.t("Light"));
		light.addActionListener(e->reloadList(part.addNode(ONode3D.LIGHT,International.t("Light"))));
		m.add(light);
		JMenuItem emitter=new JMenuItem(International.t("Emitter"));
		emitter.addActionListener(e->reloadList(part.addNode(ONode3D.EMITTER,International.t("Emitter"))));
		m.add(emitter);
		return m;
	}

	private void deleteSelected(){
		if(list.getSelectedValue() instanceof ONode3D n){
			int at=list.getSelectedIndex();
			part.removeNode(n);
			reloadList(null);
			list.setSelectedIndex(Math.min(at,items.size()-1));
		}
	}

	private File chooseModel(){
		JFileChooser c=new JFileChooser();
		c.setDialogTitle(International.t("Choose a 3D model"));
		c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(International.t("3D models (.glb, .gltf, .vrm, .obj, .fbx, .vox, .stl, .ply)"),"glb","gltf","vrm","obj","fbx","vox","stl","ply"));
		return c.showOpenDialog(this)==JFileChooser.APPROVE_OPTION?c.getSelectedFile():null;
	}
	private File choosePicture(){
		JFileChooser c=new JFileChooser();
		c.setDialogTitle(International.t("Choose a picture for the texture"));
		c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(International.t("Pictures (.png, .jpg, .bmp, .tga)"),"png","jpg","jpeg","bmp","tga"));
		return c.showOpenDialog(this)==JFileChooser.APPROVE_OPTION?c.getSelectedFile():null;
	}
	private File chooseSpatial(){
		JFileChooser c=new JFileChooser();
		c.setDialogTitle(International.t("Choose a spatial photo or video"));
		c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(International.t("Spatial photos and videos (.heic, .mov)"),"heic","heif","mov","mp4","m4v"));
		return c.showOpenDialog(this)==JFileChooser.APPROVE_OPTION?c.getSelectedFile():null;
	}
	/**
	 * A spatial photo or video the user chose made a board in the scene (SpatialBoard); done gets it, and is not called when
	 * it cannot be used (a message says why). A video is converted first (FFmpeg: a while), with a window showing how far.
	 */
	static void spatialInto(Scene3DPart part,File f,Render3DScene.Camera cam,float[] toward,java.awt.Component over,java.util.function.Consumer<ONode3D> done){
		Sandbox.trust(f);
		if(SpatialBoard.takesVideo(f)){ spatialVideoInto(part,f,cam,toward,over,done); return; }
		java.awt.Cursor was=over.getCursor();
		over.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
		ONode3D n=null;
		try{ n=SpatialBoard.add(part,f,cam,toward); }
		catch(java.io.IOException e){ cannotTakeIn(over,f,e); }
		finally{ over.setCursor(was); }
		if(n!=null)done.accept(n);
	}
	private static void cannotTakeIn(java.awt.Component over,File f,Exception e){
		JOptionPane.showMessageDialog(over,International.t("Cannot take in {0}:",f.getName())+"\n"+e.getMessage(),International.t("3D Scene Info"),JOptionPane.WARNING_MESSAGE);
	}
	/** A spatial video converted off the card's thread (a window with its progress and Stop), then its board added */
	private static void spatialVideoInto(Scene3DPart part,File f,Render3DScene.Camera cam,float[] toward,java.awt.Component over,java.util.function.Consumer<ONode3D> done){
		java.awt.Window parent=over instanceof java.awt.Window w?w:SwingUtilities.getWindowAncestor(over);
		JDialog dialog=new JDialog(parent,International.t("3D Scene Info"),java.awt.Dialog.ModalityType.APPLICATION_MODAL);
		dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
		JProgressBar bar=new JProgressBar(0,1000);
		bar.setStringPainted(true);
		bar.setPreferredSize(new java.awt.Dimension(340,22));
		JButton stop=new JButton(International.t("Stop"));
		java.util.concurrent.atomic.AtomicBoolean stopped=new java.util.concurrent.atomic.AtomicBoolean();
		Runnable stopIt=()->{ stopped.set(true); stop.setEnabled(false); };
		stop.addActionListener(e->stopIt.run());
		dialog.addWindowListener(new java.awt.event.WindowAdapter(){ @Override public void windowClosing(java.awt.event.WindowEvent e){ stopIt.run(); } });
		JPanel panel=new JPanel(new java.awt.BorderLayout(8,8));
		panel.setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
		panel.add(new JLabel(International.t("Converting the spatial video {0}…",f.getName())),java.awt.BorderLayout.NORTH);
		panel.add(bar,java.awt.BorderLayout.CENTER);
		JPanel actions=new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.TRAILING));
		actions.add(stop);
		panel.add(actions,java.awt.BorderLayout.SOUTH);
		dialog.setContentPane(panel);
		dialog.pack();
		dialog.setLocationRelativeTo(over);
		SwingWorker<SpatialBoard.Video,Void> worker=new SwingWorker<>(){
			@Override protected SpatialBoard.Video doInBackground() throws Exception {
				return SpatialBoard.convert(f,d->{ setProgress((int)Math.round(d*100)); return !stopped.get(); });
			}
			@Override protected void done(){
				dialog.dispose();
				SpatialBoard.Video v;
				try{ v=get(); }
				catch(java.util.concurrent.ExecutionException e){ if(!stopped.get())cannotTakeIn(over,f,e.getCause() instanceof Exception x?x:e); return; }
				catch(InterruptedException|java.util.concurrent.CancellationException e){ return; }
				ONode3D n=null;
				AuthoringUndo.Snapshot before=AuthoringUndo.capture();
				try{ n=SpatialBoard.addVideo(part,v,SpatialBoard.baseName(f),cam,toward); }
				catch(java.io.IOException e){ cannotTakeIn(over,f,e); }
				finally{ AuthoringUndo.commit(before); v.delete(); }
				if(n==null)return;
				if(part.shape.parent instanceof OCardBase cb)cb.changed=true;
				done.accept(n);
			}
		};
		worker.addPropertyChangeListener(e->{ if("progress".equals(e.getPropertyName()))bar.setValue((Integer)e.getNewValue()*10); });
		worker.execute();
		dialog.setVisible(true);
	}
	/** Sets a texture from a picture file the user chose (trusted); false with a message when it cannot be used */
	boolean textureInto(OObject m,File f){
		Sandbox.trust(f);
		try{
			if(m instanceof ONode3D n)n.setProperty("texture",f.getPath()); else ((OMaterial3D)m).setProperty("texture",f.getPath());
			return true;
		}catch(xTalkException e){
			JOptionPane.showMessageDialog(this,e.getMessage(),International.t("3D Scene Info"),JOptionPane.WARNING_MESSAGE);
			return false;
		}
	}
	/** How the info window names a texture value */
	static String textureLabel(String t){
		if(t==null||t.isEmpty()||t.equals("none"))return International.t("None");
		if(t.startsWith("checker "))return International.t("Checker");
		return International.t("Picture");
	}

	private static String baseName(File f){ String n=f.getName(); int dot=n.lastIndexOf('.'); return dot>0?n.substring(0,dot):n; }

	/** Takes the file into the model (a file the user chose is trusted); false with a message when it cannot be used */
	boolean importInto(ONode3D n,File f){
		Sandbox.trust(f);
		try{ n.setProperty("file",f.getPath()); return true; }
		catch(xTalkException e){
			JOptionPane.showMessageDialog(this,e.getMessage(),International.t("3D Scene Info"),JOptionPane.WARNING_MESSAGE);
			return false;
		}
	}

	// ================================================================== the right side

	private void showDetail(){
		if(filling)return;
		Object v=list.getSelectedValue();
		delete.setEnabled(v instanceof ONode3D);
		if(duplicate!=null)duplicate.setEnabled(v instanceof ONode3D);
		if(view!=null)view.choose(v instanceof ONode3D n?n:null);
		detail.removeAll();
		Form f=new Form();
		filling=true;
		try{
			if(v instanceof ONode3D n)nodeForm(f,n);
			else sceneForm(f);
		}finally{ filling=false; }
		if(compact)detail.add(f.panel,BorderLayout.CENTER); // (the inspector scrolls)
		else{
			// rows too wide for the pane go onto more lines: it scrolls only up and down
			f.wrap(detailRoom());
			shown=f;
			JScrollPane s=new JScrollPane(f.panel,ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
			s.setBorder(BorderFactory.createEmptyBorder());
			s.getVerticalScrollBar().setUnitIncrement(16);
			detail.add(s,BorderLayout.CENTER);
		}
		detail.revalidate(); detail.repaint();
	}

	/** The width the form's rows have in the window's right-hand pane (less the scroll bar) */
	private int detailRoom(){
		int w=detail.getWidth()>0?detail.getWidth():detail.getPreferredSize().width;
		return w-Math.max(15,UIManager.getInt("ScrollBar.width"))-4;
	}

	/** A form as wide as the pane it scrolls in (up and down only) */
	private static final class FormPanel extends JPanel implements Scrollable {
		FormPanel(){ super(new GridBagLayout()); }
		@Override public Dimension getPreferredScrollableViewportSize(){ return getPreferredSize(); }
		@Override public int getScrollableUnitIncrement(java.awt.Rectangle r,int o,int d){ return 16; }
		@Override public int getScrollableBlockIncrement(java.awt.Rectangle r,int o,int d){ return Math.max(16,r.height-32); }
		@Override public boolean getScrollableTracksViewportWidth(){ return true; }
		@Override public boolean getScrollableTracksViewportHeight(){ return false; }
	}

	/** Rows of a label and its fields */
	private final class Form {
		final JPanel panel=new FormPanel();
		int row;
		/** Each row's label, the panel holding its fields and the fields (the window: wrapped to the pane's width) */
		private final List<JLabel> labels=new ArrayList<>();
		private final List<JPanel> holders=new ArrayList<>();
		private final List<JComponent[]> fieldsOf=new ArrayList<>();
		/** A form inside this one (a material slot's rows), wrapped with it */
		Form nested;
		/**
		 * The inspector's widths: the form's room, the label column's most (a longer label wraps: one long label far down took
		 * 155 px from every row, and position boxes had 22 px, 0.96 showing as "0."), what is left for the values
		 */
		private final int room=GIde.inspectorWidth(),labelCap=room/3,valueRoom=room-labelCap-IdeScale.px(24);
		/** The inspector: the rows after the section heading being filled, folded and opened with it; whether it is open */
		private List<java.awt.Component> section;
		private boolean sectionOpen=true;
		private int headings;
		/** Puts a row's piece in the form (in the inspector, in the section being filled too) */
		void add(java.awt.Component c,GridBagConstraints g){
			panel.add(c,g);
			if(section!=null){ section.add(c); if(!sectionOpen)c.setVisible(false); }
		}
		/** Puts the fields of a row wider than {@code width} onto more lines, a long field or label cut to fit */
		void wrap(int width){
			if(compact||width<=0)return;
			int labelWidth=0;
			for(JLabel l:labels)if(l!=null)labelWidth=Math.max(labelWidth,l.getPreferredSize().width);
			int room=Math.max(120,width-labelWidth-12-8);
			for(int i=0;i<holders.size();i++){
				JPanel p=holders.get(i);
				JComponent[] fields=fieldsOf.get(i);
				p.removeAll();
				for(JComponent j:fields){
					Dimension d=j.getPreferredSize();
					// one thing wider than the room (a file name, a long text field): as wide as the room
					if(d.width>room&&(j instanceof JLabel||j instanceof JTextField||j instanceof JComboBox)){
						if(j instanceof JLabel l&&l.getToolTipText()==null)l.setToolTipText(l.getText());
						j.setPreferredSize(new Dimension(room,d.height));
						j.setMinimumSize(new Dimension(40,d.height));
					}
				}
				int total=0;
				for(JComponent j:fields)total+=j.getPreferredSize().width+4;
				JLabel name=labels.get(i);
				GridBagLayout grid=(GridBagLayout)panel.getLayout();
				GridBagConstraints at=name!=null?grid.getConstraints(name):null;
				if(total<=room){
					p.setLayout(new FlowLayout(FlowLayout.LEFT,4,0));
					for(JComponent j:fields)p.add(j);
					if(at!=null){ at.anchor=GridBagConstraints.LINE_END; at.insets=new Insets(3,4,3,8); grid.setConstraints(name,at); }
					continue;
				}
				p.setLayout(new javax.swing.BoxLayout(p,javax.swing.BoxLayout.Y_AXIS));
				JPanel line=null; int used=0;
				for(JComponent j:fields){
					int w=j.getPreferredSize().width+4;
					if(line==null||used+w>room){
						line=new JPanel(new FlowLayout(FlowLayout.LEFT,4,1));
						line.setAlignmentX(LEFT_ALIGNMENT);
						p.add(line); used=0;
					}
					line.add(j); used+=w;
				}
				// the label beside the first line, not the middle of them all
				if(at!=null){
					int first=((JPanel)p.getComponent(0)).getPreferredSize().height;
					at.anchor=GridBagConstraints.FIRST_LINE_END;
					at.insets=new Insets(3+Math.max(0,(first-name.getPreferredSize().height)/2),4,3,8);
					grid.setConstraints(name,at);
				}
			}
			if(nested!=null)nested.wrap(width);
		}
		void row(String label,JComponent... fields){
			GridBagConstraints c=new GridBagConstraints();
			c.gridx=0; c.gridy=row; c.anchor=GridBagConstraints.LINE_END; c.insets=new Insets(3,4,3,8);
			for(JComponent j:fields)if(label!=null&&j.getAccessibleContext().getAccessibleName()==null)j.getAccessibleContext().setAccessibleName(label);
			if(compact&&fields.length==3&&fields[0] instanceof JSpinner&&fields[1] instanceof JSpinner&&fields[2] instanceof JSpinner){
				// x, y, z in the inspector: the name on a line of its own and the three boxes as wide as the pane under it
				if(label!=null){
					GridBagConstraints lc=new GridBagConstraints();
					lc.gridx=0; lc.gridy=row++; lc.gridwidth=2; lc.anchor=GridBagConstraints.LINE_START; lc.insets=new Insets(4,8,0,4);
					add(new JLabel(label),lc);
				}
				JPanel grid=new JPanel(new java.awt.GridLayout(1,3,IdeScale.px(4),0));
				for(JComponent j:fields)grid.add(j);
				GridBagConstraints gc=new GridBagConstraints();
				gc.gridx=0; gc.gridy=row++; gc.gridwidth=2; gc.weightx=1; gc.fill=GridBagConstraints.HORIZONTAL; gc.insets=new Insets(2,8,4,4);
				add(grid,gc);
				return;
			}
			if(compact&&label==null&&fields.length==1&&fields[0] instanceof AbstractButton b&&!(b instanceof javax.swing.JToggleButton)
					&&b.getPreferredSize().width>valueRoom&&b.getPreferredSize().width<=room-IdeScale.px(12)){
				// a button with no name whose words are wider than the values' room: across the label column too (its "…" went
				// to a line of its own)
				GridBagConstraints bc=new GridBagConstraints();
				bc.gridx=0; bc.gridy=row++; bc.gridwidth=2; bc.anchor=GridBagConstraints.LINE_END; bc.insets=new Insets(3,4,3,4);
				add(b,bc);
				return;
			}
			JLabel name=label!=null?label(label):null;
			if(name!=null)add(name,c);
			JPanel p=compact?new Values(valueRoom):new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
			if(compact)fit(p,fields);
			else for(JComponent j:fields)p.add(j);
			if(!compact){ labels.add(name); holders.add(p); fieldsOf.add(fields.clone()); }
			c=new GridBagConstraints(); c.gridx=1; c.gridy=row; c.anchor=GridBagConstraints.LINE_START; c.weightx=1; c.fill=GridBagConstraints.HORIZONTAL;
			add(p,c);
			row++;
		}
		/** A row's name; in the inspector one wider than the label column wraps */
		private JLabel label(String text){
			JLabel l=new JLabel(text);
			if(compact&&l.getPreferredSize().width>labelCap){
				l=new JLabel("<html><div style='text-align:right;width:"+labelCap+"px'>"+escape(text)+"</div></html>",SwingConstants.RIGHT);
				l.setToolTipText(text);
				// (its lines at the column's width: words the HTML view cannot break kept it as wide as before)
				if(l.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey) instanceof javax.swing.text.View v&&l.getPreferredSize().width>labelCap+IdeScale.px(4)){
					// (a word with nowhere to break, a katakana one: broken where the column ends, it was cut off there)
					java.awt.FontMetrics fm=l.getFontMetrics(l.getFont());
					StringBuilder lines=new StringBuilder(),line=new StringBuilder();
					for(int ch:text.codePoints().toArray()){
						String one=new String(Character.toChars(ch));
						if(line.length()>0&&fm.stringWidth(line+one)>labelCap){ lines.append(escape(line.toString())).append("<br>"); line.setLength(0); }
						line.append(one);
					}
					l.setText("<html><div style='text-align:right'>"+lines+escape(line.toString())+"</div></html>");
				}
			}
			return l;
		}
		/**
		 * The inspector: a row's fields in the room the values have. A pop-up, a text, a label wider than it is as wide as it;
		 * a check box's or button's words wrap; fields that do not fit side by side go one under another, each as wide as it
		 * wants (they stretched across: a spinner the pane's width under a colour button)
		 */
		private void fit(JPanel p,JComponent[] fields){
			// a text, or a pop-up too wide, alone: as wide as the column (its words measured with the fonts it will have)
			if(fields.length==1&&(fields[0] instanceof JTextField||fields[0] instanceof JComboBox&&fields[0].getPreferredSize().width>valueRoom)){
				p.setLayout(new BorderLayout());
				p.setBorder(BorderFactory.createEmptyBorder(0,4,0,4));
				if(fields[0] instanceof JTextField t)t.setColumns(1);
				fields[0].setMinimumSize(new Dimension(IdeScale.px(30),fields[0].getPreferredSize().height));
				p.add(fields[0],BorderLayout.CENTER);
				return;
			}
			for(JComponent j:fields)narrowTo(j,valueRoom);
			int total=0;
			for(JComponent j:fields)total+=j.getPreferredSize().width+4;
			if(fields.length<2||total<=valueRoom){ for(JComponent j:fields)p.add(j); return; }
			p.setLayout(new javax.swing.BoxLayout(p,javax.swing.BoxLayout.Y_AXIS));
			JPanel line=null; int used=0;
			for(JComponent j:fields){
				int w=j.getPreferredSize().width+4;
				if(line==null||used+w>valueRoom){
					line=new JPanel(new FlowLayout(FlowLayout.LEFT,4,1));
					line.setAlignmentX(LEFT_ALIGNMENT);
					p.add(line); used=0;
				}
				line.add(j); used+=w;
			}
		}
		private void narrowTo(JComponent j,int w){
			Dimension d=j.getPreferredSize();
			if(d.width<=w)return;
			if(j instanceof AbstractButton b&&b.getText()!=null&&!b.getText().isEmpty()&&!b.getText().startsWith("<html>")){
				String words=b.getText();
				int text=Math.max(IdeScale.px(40),w-(d.width-b.getFontMetrics(b.getFont()).stringWidth(words))-IdeScale.px(4));
				if(b.getActionCommand()==null||b.getActionCommand().equals(words))b.setActionCommand(words);
				b.setText("<html><div style='width:"+text+"px'>"+escape(words)+"</div></html>");
				if(b.getToolTipText()==null)b.setToolTipText(words);
			}else if(j instanceof JComboBox||j instanceof JTextField||j instanceof JLabel){
				if(j instanceof JLabel l&&l.getToolTipText()==null)l.setToolTipText(l.getText());
				j.setPreferredSize(new Dimension(w,d.height));
				j.setMinimumSize(new Dimension(Math.min(w,IdeScale.px(40)),d.height));
			}
		}
		void heading(String text){ heading(text,true); }
		/**
		 * A section's heading. In the inspector the sections after the first fold (a box's form was 1200 px high, a car's 1400,
		 * physics and joints always there): a click on the heading folds or opens it, remembered for the session by its name;
		 * {@code openFirst}: open until then (Physics: while the model has physics)
		 */
		void heading(String text,boolean openFirst){
			GridBagConstraints c=new GridBagConstraints();
			c.gridx=0; c.gridy=row++; c.gridwidth=2; c.anchor=GridBagConstraints.LINE_START; c.insets=new Insets(10,4,2,4);
			if(!compact||headings++==0){
				JLabel l=new JLabel(text);
				l.setFont(l.getFont().deriveFont(java.awt.Font.BOLD));
				section=null; sectionOpen=true;
				panel.add(l,c);
				return;
			}
			fold(text,openFirst,c);
		}
		/** A section that folds in the inspector even as the form's first (a material slot's texture rows); a heading elsewhere */
		void fold(String text,boolean openFirst){
			if(!compact){ heading(text); return; }
			headings++;
			GridBagConstraints c=new GridBagConstraints();
			c.gridx=0; c.gridy=row++; c.gridwidth=2; c.anchor=GridBagConstraints.LINE_START;
			fold(text,openFirst,c);
		}
		private void fold(String text,boolean openFirst,GridBagConstraints c){
			boolean open=FOLDS.getOrDefault(text,openFirst);
			List<java.awt.Component> rows=new ArrayList<>();
			JButton fold=new JButton((open?"\u25be  ":"\u25b8  ")+text);
			fold.setName("fold:"+text);
			fold.setFont(fold.getFont().deriveFont(java.awt.Font.BOLD));
			fold.setBorderPainted(false); fold.setContentAreaFilled(false); fold.setFocusPainted(false);
			fold.setHorizontalAlignment(SwingConstants.LEFT);
			fold.setMargin(new Insets(0,0,0,0));
			fold.setBorder(BorderFactory.createEmptyBorder());
			fold.getAccessibleContext().setAccessibleName(text);
			fold.addActionListener(e->{
				boolean now=!FOLDS.getOrDefault(text,openFirst);
				FOLDS.put(text,now);
				fold.setText((now?"\u25be  ":"\u25b8  ")+text);
				for(java.awt.Component k:rows)k.setVisible(now);
				refit();
			});
			c.insets=new Insets(10,2,2,4);
			panel.add(fold,c);
			section=rows; sectionOpen=open;
		}
		void end(){
			GridBagConstraints c=new GridBagConstraints(); c.gridy=row; c.weighty=1;
			panel.add(Box.createGlue(),c);
		}
	}
	/** The inspector's row of values: never wider than the values' column (a wider one made the form's grid fall back to every
	 *  field's least size, or run past the pane's edge) */
	private static final class Values extends JPanel {
		private final int most;
		Values(int most){ super(new FlowLayout(FlowLayout.LEFT,4,0)); this.most=most; }
		@Override public Dimension getPreferredSize(){ Dimension d=super.getPreferredSize(); if(d.width>most)d.width=most; return d; }
		@Override public Dimension getMinimumSize(){ Dimension d=super.getMinimumSize(); if(d.width>most)d.width=most; return d; }
	}
	/** The inspector's sections folded (false) or open (true) by their headings, for the session */
	private static final java.util.Map<String,Boolean> FOLDS=new java.util.HashMap<>();
	private static String escape(String t){ return t.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;"); }
	/** A section folded or opened: the inspector's height follows (GIde.showInspector fixed it to the form's) */
	private void refit(){
		if(isPreferredSizeSet()){
			int w=getPreferredSize().width;
			setPreferredSize(null);
			setPreferredSize(new Dimension(w,getPreferredSize().height+10));
		}
		revalidate(); repaint();
	}

	/** Writes a property, as a script's `set` does; an error beeps and the field shows the value as it is */
	private void set(OObject obj,String property,String value){
		if(filling)return;
		undoable(undoKey(obj,property),()->{
			try{
				boolean done;
				if(obj==shape&&part.world&&Scene3DWorld.SETTINGS.contains(property)){ part.setSetting(property,value); done=true; } // (the card's own setting)
				else done=obj instanceof ONode3D n?n.setProperty(property,value)
					:obj instanceof OMaterial3D m?m.setProperty(property,value)
					:part.setProperty(property,value);
				if(!done&&obj==shape)TUtil.SetProperty(shape,property,value);
				if(obj instanceof ONode3D n&&n.kind==ONode3D.CAMERA&&property.startsWith("follow"))Follow3D.placeNow(n); // (the picture shows it at once)
				list.repaint();
				if(view!=null)view.repaint();
				if(afterSet!=null)afterSet.run();
			}catch(xTalkException e){
				java.awt.Toolkit.getDefaultToolkit().beep();
			}
		});
	}

	/**
	 * A change made in the inspector, one step to undo (the info window is one step as a whole: Scene3DInfoPanel.open). The
	 * changes of one field in a row (key: a spinner's arrows, typing a name) are one step; key null: a step of its own.
	 */
	private void undoable(Object key,Runnable change){
		if(!compact||undoing>0){ change.run(); return; }
		AuthoringUndo.Snapshot before=AuthoringUndo.capture();
		undoing++;
		try{ change.run(); }
		finally{
			undoing--;
			if(key!=null)AuthoringUndo.commitTyping(before,key); else AuthoringUndo.commit(before);
		}
	}
	private int undoing;
	private final java.util.Map<String,Object> undoKeys=new java.util.HashMap<>();
	/** The same object for the same property of the same thing (AuthoringUndo joins the changes of one field by ==) */
	private Object undoKey(OObject obj,String property){
		return undoKeys.computeIfAbsent(System.identityHashCode(obj)+" "+property,k->new Object());
	}

	private static JSpinner number(double value,double min,double max,double step){
		JSpinner s=new JSpinner(new SpinnerNumberModel(clamp(value,min,max),min,max,step));
		JSpinner.NumberEditor ed=new JSpinner.NumberEditor(s,"0.###");
		s.setEditor(ed);
		ed.getTextField().setColumns(5);
		return s;
	}
	private static double clamp(double v,double min,double max){ return Math.max(min,Math.min(max,Double.isFinite(v)?v:0)); }
	private static double value(JSpinner s){ return ((Number)s.getValue()).doubleValue(); }
	private static String n(double v){ return ONode3D.num(v); }

	/** Three spinners for x, y, z that write the property together */
	private JSpinner[] triple(OObject obj,String property,float[] v,double min,double max,double step){
		JSpinner[] s=new JSpinner[3];
		for(int i=0;i<3;i++){
			s[i]=number(Math.round(v[i]*10000)/10000.0+0.0,min,max,step);
			if(compact){ // (x, y and z side by side in the inspector)
				((JSpinner.DefaultEditor)s[i].getEditor()).getTextField().setColumns(2);
				s[i].setPreferredSize(new Dimension(IdeScale.px(40),s[i].getPreferredSize().height));
			}
		}
		String[] axis={"x","y","z"};
		for(int i=0;i<3;i++){
			s[i].setToolTipText(axis[i]);
			s[i].getAccessibleContext().setAccessibleName(property+" "+axis[i]);
			s[i].addChangeListener(e->set(obj,property,n(value(s[0]))+","+n(value(s[1]))+","+n(value(s[2]))));
		}
		return s;
	}
	private JCheckBox check(String text,OObject obj,String property,boolean on){
		JCheckBox c=new JCheckBox(text,on);
		c.addActionListener(e->set(obj,property,Boolean.toString(c.isSelected())));
		return c;
	}
	private ShapeInfoPanel.ColorButton colour(OObject obj,String property,int argb){
		ShapeInfoPanel.ColorButton b=new ShapeInfoPanel.ColorButton(new Color(argb&0xffffff));
		b.onChange=()->{ if(b.color!=null)set(obj,property,b.color.getRed()+","+b.color.getGreen()+","+b.color.getBlue()); };
		return b;
	}
	private static int rgb(String text){
		float[] v=ONode3D.numbers(text);
		if(v==null||v.length<3)return 0xffffff;
		return Math.round(v[0])<<16|Math.round(v[1])<<8|Math.round(v[2]);
	}
	private JSpinner spin(OObject obj,String property,double value,double min,double max,double step){
		JSpinner s=number(value,min,max,step);
		s.addChangeListener(e->set(obj,property,n(value(s))));
		return s;
	}
	private JTextField nameField(OObject obj){
		JTextField t=new JTextField(obj.name,16);
		t.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
			void go(){
				if(filling)return;
				undoable(t,()->{
					if(obj instanceof ONode3D n){ n.name=t.getText(); n.changed(); }
					else{ shape.name=t.getText(); shape.changed(); }
				});
				list.repaint();
				if(afterSet!=null)afterSet.run();
			}
			public void insertUpdate(javax.swing.event.DocumentEvent e){ go(); }
			public void removeUpdate(javax.swing.event.DocumentEvent e){ go(); }
			public void changedUpdate(javax.swing.event.DocumentEvent e){ go(); }
		});
		return t;
	}
	private JButton scriptButton(OObject obj){
		JButton b=new JButton(International.t("Script…"));
		b.addActionListener(e->{
			if(compact){ ScriptEditor.openScriptEditor(PCARD.pc,obj); return; } // (the inspector: no window of its own to close)
			scriptOf=obj; java.awt.Window w=SwingUtilities.getWindowAncestor(this); if(w!=null)w.dispose();
		});
		return b;
	}

	private void sceneForm(Form f){
		f.heading(part.world?International.t("3D Space"):International.t("Scene"));
		if(!(compact&&part.world))sceneRect(f);
		sceneLook(f);
	}

	/** The scene part's name and place (a card's 3D space spans the card: the inspector leaves them out) */
	private void sceneRect(Form f){
		f.row(International.t("Name:"),nameField(shape));
		JSpinner l=number(shape.left,-10000,10000,1),t=number(shape.top,-10000,10000,1),w=number(shape.width,1,10000,1),h=number(shape.height,1,10000,1);
		Runnable rect=()->{ if(!filling)undoable(undoKey(shape,"rect"),()->{ shape.setTopLeft((int)value(l),(int)value(t)); shape.setSize((int)value(w),(int)value(h)); part.changed(); }); };
		for(JSpinner s:new JSpinner[]{l,t,w,h})s.addChangeListener(e->rect.run());
		f.row(International.t("Left, top:"),l,t);
		f.row(International.t("Width, height:"),w,h);
		if(!part.world){
			// 0.1 to 0.4's part: its nodes and settings into the card's own 3D space (3D-BASIC-SPEC-ja.md §4.1.1)
			JButton move=new JButton(International.t("Move into the Card's 3D Space"));
			move.setToolTipText(International.t("The things in this scene go into the card's 3D space, and this part goes"));
			move.addActionListener(e->moveIntoCard());
			f.row("",move);
		}
	}

	private void sceneLook(Form f){
		List<String> cameras=new ArrayList<>();
		for(ONode3D n:part.nodes)if(n.kind==ONode3D.CAMERA)cameras.add(n.name);
		if(cameras.size()>1){
			JComboBox<String> cam=new JComboBox<>(cameras.toArray(new String[0]));
			ONode3D now=part.camera();
			if(now!=null)cam.setSelectedItem(now.name);
			cam.addActionListener(e->set(shape,"camera",String.valueOf(cam.getSelectedItem())));
			f.row(International.t("Camera:"),cam);
		}
		f.heading(International.t("Look"));
		{ // the sky (3D-MODELER-SPEC-ja.md §3.1): a named one, or none (the background colour)
			JComboBox<String> sky=new JComboBox<>();
			sky.addItem(International.t("None (the background colour)"));
			for(String[] look:Sky3D.LOOKS)if(!look[1].equals("none"))sky.addItem(International.t(look[0]));
			String nowSky=part.settings("sky3d").sky3d;
			int at=0;
			for(int i=0,k=1;i<Sky3D.LOOKS.length;i++){
				if(Sky3D.LOOKS[i][1].equals("none"))continue;
				Recipe3D lr=Sky3D.recipe(Sky3D.LOOKS[i][1],null);
				if(lr!=null&&lr.canonical().equals(nowSky))at=k;
				k++;
			}
			if(at==0&&!nowSky.isEmpty()&&!nowSky.equals("none")){ sky.addItem(International.t("Its own")); at=sky.getItemCount()-1; }
			sky.setSelectedIndex(at);
			sky.setToolTipText(International.t("The sky3D of the card: drawn behind everything, the sun lighting the scene"));
			sky.addActionListener(e->{
				int i=sky.getSelectedIndex();
				if(i==0){ set(shape,"sky3d","none"); return; }
				int k=0;
				for(String[] look:Sky3D.LOOKS){ if(look[1].equals("none"))continue; if(++k==i){ set(shape,"sky3d",look[1]); return; } }
			});
			f.row(International.t("Sky:"),sky);
		}
		f.row(International.t("Background:"),colour(shape,"backgroundcolor",part.backgroundColor),check(International.t("Transparent"),shape,"transparent",part.transparent));
		f.row(International.t("Ambient light:"),colour(shape,"ambientcolor",part.ambientColor),spin(shape,"ambientintensity",part.ambientIntensity,0,10,0.05));
		boolean fog=part.fogFar>part.fogNear;
		JCheckBox fogOn=new JCheckBox(International.t("Fog"),fog);
		ShapeInfoPanel.ColorButton fogColour=new ShapeInfoPanel.ColorButton(new Color(part.fogColor&0xffffff));
		JSpinner near=number(fog?part.fogNear:5,0,100000,0.5),far=number(fog?part.fogFar:30,0,100000,0.5);
		near.setToolTipText(International.t("Fog starts")); far.setToolTipText(International.t("Fog is full"));
		Runnable fogSet=()->{
			if(!fogOn.isSelected()){ set(shape,"fog",""); return; }
			Color c=fogColour.color!=null?fogColour.color:Color.WHITE;
			double a=value(near),b=Math.max(value(far),value(near)+0.01);
			set(shape,"fog",c.getRed()+","+c.getGreen()+","+c.getBlue()+","+n(a)+","+n(b));
		};
		fogOn.addActionListener(e->fogSet.run()); fogColour.onChange=fogSet;
		near.addChangeListener(e->fogSet.run()); far.addChangeListener(e->fogSet.run());
		f.row(null,fogOn,fogColour);
		f.row(International.t("Fog from, to:"),near,far);
		JComboBox<String> aa=new JComboBox<>(new String[]{International.t("Off"),"2","3","4"});
		aa.setSelectedIndex(Math.max(0,Math.min(3,part.antialias-1)));
		aa.addActionListener(e->set(shape,"antialias",Integer.toString(aa.getSelectedIndex()+1)));
		f.row(International.t("Antialias:"),aa);
		f.heading(International.t("Physics"));
		JSpinner[] g=triple(shape,"gravity",part.gravity,-1000,1000,0.1);
		for(JSpinner s1:g)s1.setToolTipText(International.t("Pull on falling models in m/s² (Earth: 0,-9.81,0)"));
		f.row(International.t("Gravity:"),g);
		if(!(compact&&part.world))f.row(null,scriptButton(shape));
		f.end();
	}

	private void nodeForm(Form f,ONode3D n){
		String kind=kindLabel(n);
		f.heading(kind+"  (id "+n.id+")");
		f.row(International.t("Name:"),nameField(n));
		// the node it is in (the scene, or another not inside this one): it stays where it is in the world
		java.util.List<Object> parents=new java.util.ArrayList<>();
		parents.add(International.t("(the scene)"));
		for(ONode3D o:part.nodes)if(!o.isOrIsInside(n))parents.add(o);
		JComboBox<Object> parent=new JComboBox<>(parents.toArray());
		parent.setRenderer(new DefaultListCellRenderer(){
			@Override public java.awt.Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean sel,boolean focus){
				return super.getListCellRendererComponent(l,v instanceof ONode3D o?label(o).trim():v,i,sel,focus);
			}
		});
		parent.setSelectedItem(n.parentNode()!=null?n.parentNode():parents.get(0));
		parent.addActionListener(e->{
			if(filling)return;
			undoable(null,()->{
				try{ n.setParentNode(parent.getSelectedItem() instanceof ONode3D o?o:null); }catch(xTalkException ex){ java.awt.Toolkit.getDefaultToolkit().beep(); }
			});
			reloadList(n);
		});
		f.row(International.t("Inside:"),parent);
		if(part.onBackground()&&!HZ.editingBackground()){
			// a background's scene: what this card has its own of (the background's elsewhere)
			String own=n.property("cardvalues");
			JLabel which=new JLabel(own.isEmpty()?International.t("The background's values"):International.t("This card's own: {0}",own.replace("\n",", ")));
			which.setToolTipText(International.t("Where it is, how it is turned and sized and whether it shows can differ on each card of the background"));
			JButton back=new JButton(International.t("Use the Background's"));
			back.setEnabled(!own.isEmpty());
			back.addActionListener(e->{ set(n,"cardvalues",""); showDetail(); });
			f.row(International.t("On this card:"),which,back);
		}
		if(StateRow.shown(n))f.row(International.t("State:"),StateRow.fields(n)); // (STATE-MACHINE-SPEC-ja.md §8)
		f.row(International.t("Position:"),triple(n,"position",n.position,-100000,100000,0.1));
		f.row(International.t("Rotation:"),triple(n,"rotation",Math3D.eulerFromQuat(n.rotation),-360,360,5));
		if(n.kind==ONode3D.MODEL)f.row(International.t("Scale:"),triple(n,"scale",n.scale,0.001,10000,0.1));
		f.row(null,check(International.t("Visible"),n,"visible",n.getVisible()),
			n.kind==ONode3D.MODEL?check(International.t("Can be clicked"),n,"pickable",n.pickable):new JLabel(),
			n.kind==ONode3D.MODEL?check(International.t("Casts a shadow"),n,"castsshadow",n.castsShadow):new JLabel());
		if(n.kind==ONode3D.MODEL){
			JCheckBox trig=check(International.t("Trigger"),n,"trigger",n.trigger);
			trig.setToolTipText(International.t("Models and cameras coming in and going out send enterTrigger3D and exitTrigger3D"));
			f.row(null,trig);
		}
		if(n.kind==ONode3D.MODEL)modelForm(f,n);
		else if(n.kind==ONode3D.CAMERA)cameraForm(f,n);
		else if(n.kind==ONode3D.LIGHT)lightForm(f,n);
		else if(n.kind==ONode3D.EMITTER)emitterForm(f,n);
		f.row(null,scriptButton(n));
		f.end();
	}

	private static final String[] PRIMITIVES={"box","sphere","plane","cylinder","capsule"};
	private static String primitiveLabel(int i){
		return switch(i){
			case 0->International.tc("3d","Box"); case 1->International.tc("3d","Sphere"); case 2->International.tc("3d","Plane");
			case 3->International.tc("3d","Cylinder"); default->International.tc("3d","Capsule");
		};
	}
	/** The sizes a primitive gets when it is chosen */
	private static final String[] PRIMITIVE_SIZES={"0.5,0.5,0.5","0.5,32,16","2,2,1,1","0.5,0.5,32","0.25,0.5,24,8"};
	private void modelForm(Form f,ONode3D n){
		// its template3D: the shared script of models made from it
		OBehavior t=OBehavior.of(n);
		if(t!=null&&t.isTemplate3D()){
			JButton script=new JButton(International.t("Template Script…"));
			script.addActionListener(e->{ scriptOf=t; java.awt.Window w=SwingUtilities.getWindowAncestor(this); if(w!=null)w.dispose(); });
			JButton off=new JButton(International.t("Detach"));
			off.setToolTipText(International.t("The model keeps its shape; the template's script no longer runs for it"));
			off.addActionListener(e->{ set(n,"template",""); showDetail(); });
			f.row(International.t("Template:"),new JLabel(t.name),script,off);
		}else{
			JButton make=new JButton(International.t("Make a Template"));
			make.setToolTipText(International.t("A template3D of this model: models made from it share its script"));
			make.addActionListener(e->{
				undoable(null,()->{
					try{ Scene3DTemplates.make(n.name.isEmpty()?"Template":n.name,n); }
					catch(xTalkException x){ JOptionPane.showMessageDialog(this,x.getMessage(),International.t("3D Scene Info"),JOptionPane.WARNING_MESSAGE); }
				});
				showDetail();
			});
			f.row(International.t("Template:"),make);
		}
		f.heading(International.t("Shape"));
		if(!n.asset.isEmpty()){
			JLabel file=new JLabel(n.fileName.isEmpty()?n.asset:n.fileName);
			String problem=n.property("modelproblem");
			if(problem!=null&&!problem.isEmpty()){ file.setText(file.getText()+" — "+problem); file.setForeground(new Color(0xc62828)); }
			JButton replace=new JButton(International.t("Replace…"));
			replace.addActionListener(e->{ File c=chooseModel(); if(c!=null)undoable(null,()->{ if(importInto(n,c))showDetail(); }); });
			f.row(International.t("File:"),file,replace);
			animationRows(f,n);
			figureRows(f,n);
		}else if(!n.recipe.isEmpty())presetRows(f,n);
		else if(!n.partKey.isEmpty()){
			ONode3D root=Scene3DPresets.root(n);
			JButton go=new JButton(root==null?"—":root.name.isEmpty()?root.getShortShortName():root.name);
			go.setToolTipText(International.t("Its sizes are the preset's: change them there"));
			if(root!=null)go.addActionListener(e->reloadList(root));
			f.row(International.t("Part of:"),go);
			if(n.isHinge()){
				JSpinner open=spin(n,"open",n.open,0,1,0.1);
				open.setToolTipText(International.t("0: shut, 1: wide open"));
				f.row(International.t("Open:"),open);
			}
		}else if(n.isScriptMesh()){
			ScriptMesh sm=n.scriptMesh();
			JLabel made=new JLabel(International.t("{0} vertices, {1} triangles",Integer.toString(sm.vertexCount()),Integer.toString(sm.triangleCount())));
			made.setToolTipText(International.t("Made by a script: its vertices and triangles properties"));
			JButton file=new JButton(International.t("Use a Model File…"));
			file.addActionListener(e->{ File c=chooseModel(); if(c!=null)undoable(null,()->{ if(importInto(n,c))showDetail(); }); });
			f.row(International.t("Mesh:"),made);
			f.row(null,file);
		}else{
			String[] words=n.primitive.trim().split("\\s+",2);
			JComboBox<String> kind=new JComboBox<>();
			for(int i=0;i<PRIMITIVES.length;i++)kind.addItem(primitiveLabel(i));
			int at=java.util.Arrays.asList(PRIMITIVES).indexOf(words[0].toLowerCase());
			kind.setSelectedIndex(Math.max(0,at));
			JTextField sizes=new JTextField(words.length>1?words[1]:"",12);
			sizes.setToolTipText(International.t("Sizes, as the primitive property takes them"));
			Runnable apply=()->set(n,"primitive",PRIMITIVES[kind.getSelectedIndex()]+(sizes.getText().isBlank()?"":" "+sizes.getText().trim()));
			kind.addActionListener(e->{ if(!filling){ sizes.setText(PRIMITIVE_SIZES[kind.getSelectedIndex()]); apply.run(); } });
			sizes.addActionListener(e->apply.run());
			sizes.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ apply.run(); } });
			JButton file=new JButton(International.t("Use a Model File…"));
			file.addActionListener(e->{ File c=chooseModel(); if(c!=null)undoable(null,()->{ if(importInto(n,c))showDetail(); }); });
			f.row(International.t("Primitive:"),kind,sizes);
			f.row(null,file);
		}
		// the material: the model's own (a primitive) or a slot of the file's
		int slots=n.slotCount();
		if(slots==0)return;
		f.heading(International.t("Material"));
		OObject target=n.asset.isEmpty()?n:n.materialObject(0,true);
		if(slots>1){
			String[] names=new String[slots];
			for(int i=0;i<slots;i++)names[i]=(i+1)+(n.slotName(i).isEmpty()?"":"  "+n.slotName(i));
			JComboBox<String> which=new JComboBox<>(names);
			JPanel holder=new JPanel(new BorderLayout());
			Runnable show=()->{
				holder.removeAll();
				Form g=new Form();
				boolean was=filling; filling=true;
				try{ materialRows(g,n.materialObject(which.getSelectedIndex(),true)); }finally{ filling=was; }
				f.nested=g;
				if(!compact)g.wrap(detailRoom());
				holder.add(g.panel); holder.revalidate(); holder.repaint();
			};
			which.addActionListener(e->show.run());
			f.row(International.t("Slot:"),which);
			show.run();
			GridBagConstraints c=new GridBagConstraints(); c.gridx=0; c.gridy=f.row++; c.gridwidth=2; c.fill=GridBagConstraints.HORIZONTAL;
			f.add(holder,c);
		}else materialRows(f,target);
		shaderRows(f,n,International.t("Shader:"));
		// in the way of a following camera (FOLLOW-CAMERA-3D-SPEC-ja.md §4.2)
		JComboBox<String> wall=new JComboBox<>(new String[]{International.t("A wall if it stands still"),International.t("Always a wall"),International.t("Never a wall")});
		wall.setSelectedIndex(Math.max(0,Math.min(2,n.blocksCamera)));
		wall.setToolTipText(International.t("Whether a following camera comes in before it"));
		wall.getAccessibleContext().setAccessibleName("blockscamera");
		wall.addActionListener(e->set(n,"blockscamera",ONode3D.BLOCKS_NAMES[wall.getSelectedIndex()]));
		f.row(International.t("For the camera:"),wall);
		physicsRows(f,n);
	}

	/**
	 * A preset's model (3D-MODELER-SPEC-ja.md §9): its preset, a field for each parameter (a number: a spinner; two choices or
	 * a yes/no: a check box or radio buttons; three or more: a pop-up; a colour: a colour button), its seed with a die that
	 * throws another, and Defaults. Every change sets the recipe at once.
	 */
	private void presetRows(Form f,ONode3D n){
		Recipe3D r=Presets3D.recipe(n.recipe,null);
		if(r==null)return;
		JLabel what=new JLabel(International.t(Scene3DPresets.label(r.kind.id))+"  ("+r.kind.id+")");
		what.setToolTipText(International.t(Presets3D.info(r.kind.id).look));
		f.row(International.t("Preset:"),what);
		java.util.Map<String,String> now=new java.util.LinkedHashMap<>();
		java.util.function.Consumer<java.util.Map<String,String>> change=m->{
			Recipe3D cur=Presets3D.recipe(n.recipe,null);
			if(cur!=null)set(n,"recipe",cur.with(m,null).canonical());
		};
		for(Recipe3D.Param p:r.kind.params){
			String label=International.t(paramLabel(p.name))+":";
			String v=r.text(p.name);
			now.put(p.name,v);
			switch(p.kind){
				case Recipe3D.NUMBER:{
					double step=p.max-p.min>20?0.5:p.max-p.min>2?0.1:0.01;
					JSpinner s=number(r.number(p.name),p.min,p.max,step);
					s.addChangeListener(e->change.accept(java.util.Map.of(p.name,n(value(s)))));
					if(!p.unit.isEmpty())f.row(label,s,new JLabel(p.unit)); else f.row(label,s);
					break;
				}
				case Recipe3D.INTEGER:{
					JSpinner s=new JSpinner(new javax.swing.SpinnerNumberModel(r.integer(p.name),(int)p.min,(int)p.max,1));
					s.addChangeListener(e->change.accept(java.util.Map.of(p.name,s.getValue().toString())));
					f.row(label,s);
					break;
				}
				case Recipe3D.BOOLEAN:{
					JCheckBox c=new JCheckBox("",r.flag(p.name));
					c.addActionListener(e->change.accept(java.util.Map.of(p.name,Boolean.toString(c.isSelected()))));
					f.row(label,c);
					break;
				}
				case Recipe3D.CONTOURS: case Recipe3D.DATA:{ // an outline or heights copied from a shape or a picture (§8.1)
					String what2=p.kind==Recipe3D.DATA?International.t("{0} × {0} heights",Integer.toString(v.isEmpty()?16:(int)Math.sqrt(java.util.Base64.getDecoder().decode(v).length)))
						:International.t("{0} outlines, {1} points",Integer.toString(v.isEmpty()?0:v.split("\\|").length),Integer.toString(v.isEmpty()?0:v.split("[;|]").length));
					JLabel l=new JLabel(what2);
					l.setToolTipText(International.t("Copied from a shape or a picture when the model was made (create model3D from extrude of …)"));
					f.row(label,l);
					break;
				}
				case Recipe3D.POINTS:{ // a path: points x,y,z separated by ; (a shape's line: pathFrom3D)
					if(!p.name.equals("path")){ // a lathe's profile: points x,y (from a shape)
						JTextField pts=new JTextField(v,24);
						pts.setToolTipText(International.t("Points x,y (metres) separated by semicolons"));
						pts.addActionListener(e->change.accept(java.util.Map.of(p.name,pts.getText())));
						f.row(label,pts);
						break;
					}
					JTextField pts=new JTextField(v,24);
					pts.setToolTipText(International.t("Points x,y,z (or x,z on the ground) separated by semicolons"));
					pts.addActionListener(e->set(n,"path3d",pts.getText()));
					JLabel from=new JLabel(n.pathFrom.isEmpty()?"":International.t("Follows the shape {0}",n.pathFrom));
					JButton draw=new JButton(International.t("Draw on the Ground"));
					draw.setToolTipText(International.t("In the card window: click the ground point by point"));
					draw.addActionListener(e->{
						java.awt.Window w=SwingUtilities.getWindowAncestor(this); if(w!=null)w.dispose();
						Scene3DCardEdit.start(n);
						if(Scene3DCardEdit.view()!=null)Scene3DCardEdit.view().ed.startPath(n);
					});
					f.row(label,pts);
					f.row(null,draw);
					if(!n.pathFrom.isEmpty())f.row(null,from);
					break;
				}
				case Recipe3D.COLOUR:{
					ShapeInfoPanel.ColorButton b=new ShapeInfoPanel.ColorButton(new Color(r.colour(p.name)));
					b.onChange=()->{ if(b.color!=null)change.accept(java.util.Map.of(p.name,b.color.getRed()+","+b.color.getGreen()+","+b.color.getBlue())); };
					f.row(label,b);
					break;
				}
				default:{ // a choice: radio buttons for two, a pop-up for three or more
					if(p.choices.length==2){
						ButtonGroup g=new ButtonGroup();
						JRadioButton[] bs=new JRadioButton[2];
						for(int i=0;i<2;i++){
							String c=p.choices[i];
							bs[i]=new JRadioButton(International.t(choiceLabel(c)),c.equalsIgnoreCase(v));
							g.add(bs[i]);
							bs[i].addActionListener(e->change.accept(java.util.Map.of(p.name,c)));
						}
						f.row(label,bs[0],bs[1]);
					}else{
						JComboBox<String> box=new JComboBox<>();
						for(String c:p.choices)box.addItem(International.t(choiceLabel(c)));
						box.setSelectedIndex(Math.max(0,java.util.Arrays.asList(p.choices).indexOf(v)));
						box.addActionListener(e->{ if(!filling)change.accept(java.util.Map.of(p.name,p.choices[box.getSelectedIndex()])); });
						f.row(label,box);
					}
				}
			}
		}
		JSpinner seed=new JSpinner(new javax.swing.SpinnerNumberModel((Long)r.seed,(Long)Long.MIN_VALUE,(Long)Long.MAX_VALUE,(Long)1L));
		((JSpinner.DefaultEditor)seed.getEditor()).getTextField().setColumns(8);
		seed.addChangeListener(e->set(n,"seed",seed.getValue().toString()));
		JButton die=new JButton("🎲");
		die.setToolTipText(International.t("Another seed: the same kind of thing, made differently"));
		die.getAccessibleContext().setAccessibleName(International.t("Another seed"));
		die.addActionListener(e->seed.setValue((long)(Math.random()*100000)));
		f.row(International.t("Seed:"),seed,die);
		JButton defaults=new JButton(International.t("Defaults"));
		defaults.addActionListener(e->{ set(n,"recipe",r.kind.id); showDetail(); });
		JButton others=new JButton(International.t("Variations…"));
		others.setToolTipText(International.t("Six other takes on it: another seed, the sizes a little changed"));
		others.addActionListener(e->variations(n));
		f.row(null,defaults,others);
		if(!n.orphanScripts.isEmpty()){
			JLabel kept=new JLabel(International.t("Scripts of parts no longer made are kept: its orphanScripts"));
			kept.setForeground(new Color(0xb26a00));
			f.row(null,kept);
		}
	}
	/** Six other takes on a preset's model as pictures: a click makes the model that one */
	private void variations(ONode3D n){
		Recipe3D r=Presets3D.recipe(n.recipe,null);
		if(r==null)return;
		java.util.List<Recipe3D> takes=Scene3DPresets.variations(r,6);
		javax.swing.JDialog d=new javax.swing.JDialog(SwingUtilities.getWindowAncestor(this),International.t("Variations"),java.awt.Dialog.ModalityType.MODELESS);
		JPanel grid=new JPanel(new java.awt.GridLayout(2,3,6,6));
		grid.setBorder(javax.swing.BorderFactory.createEmptyBorder(8,8,8,8));
		int size=120;
		for(int i=0;i<takes.size();i++){
			Recipe3D take=takes.get(i);
			int[] px=Scene3DPresets.thumbnail(take,size);
			java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(size,size,java.awt.image.BufferedImage.TYPE_INT_ARGB);
			img.setRGB(0,0,size,size,px,0,size);
			JButton b=new JButton(new javax.swing.ImageIcon(img));
			b.getAccessibleContext().setAccessibleName(International.t("Take {0}",Integer.toString(i+1)));
			b.setToolTipText(take.canonical());
			b.addActionListener(e->{ set(n,"recipe",take.canonical()); d.dispose(); showDetail(); });
			grid.add(b);
		}
		d.getContentPane().add(grid);
		d.pack();
		d.setLocationRelativeTo(this);
		d.setVisible(true);
	}

	/** A parameter's English name for people */
	private static String paramLabel(String name){
		switch(name){
			case "width": return "Width"; case "depth": return "Depth"; case "height": return "Height"; case "wall": return "Wall Thickness";
			case "ceiling": return "Ceiling"; case "outside": return "Walls Seen From Outside"; case "floor": return "Floor"; case "walls": return "Walls";
			case "lamp": return "Lamp"; case "door": return "Door"; case "doorwidth": return "Door Width"; case "doorheight": return "Door Height";
			case "windowwall": return "Windows On"; case "windows": return "Windows"; case "windowwidth": return "Window Width";
			case "windowheight": return "Window Height"; case "sill": return "Window Sill Height"; case "shape": return "Shape"; case "length": return "Length";
			case "ends": return "Closed Ends"; case "backdrop": return "Backdrop"; case "backheight": return "Backdrop Height"; case "look": return "Look";
			case "tile": return "Texture Every (m)"; case "size": return "Size"; case "resolution": return "Detail"; case "hills": return "Hills";
			case "octaves": return "Octaves"; case "roughness": return "Roughness"; case "flatx": return "Flat Place X"; case "flatz": return "Flat Place Z";
			case "flatradius": return "Flat Place Radius"; case "colours": return "Colours by Height"; case "waterlevel": return "Water Level";
			case "radius": return "Radius"; case "segments": return "Segments"; case "topradius": return "Top Radius"; case "thickness": return "Thickness";
			case "sides": return "Sides"; case "corner": return "Corner Radius"; case "steps": return "Steps"; case "detail": return "Detail";
			case "points": return "Points"; case "inner": return "Inner Radius"; case "facets": return "Facets";
			case "seatheight": return "Seat Height"; case "back": return "Back Height"; case "cushion": return "Cushion"; case "legs": return "Legs";
			case "drawers": return "Drawers"; case "seats": return "Seats"; case "arms": return "Arms"; case "headboard": return "Headboard";
			case "eyecolor": return "Eye Colour"; case "beakcolor": return "Beak Colour"; case "face": return "Face"; case "sex": return "Sex"; case "haircolor": return "Hair Colour"; case "topcolor": return "Top Colour"; case "tiecolor": return "Tie Colour";
			case "bottomcolor": return "Bottom Colour"; case "profile": return "Profile"; case "caps": return "Closed Ends";
			case "smooth": return "Smooth"; case "outline": return "Outline"; case "bevel": return "Bevel"; case "heights": return "Heights";
			case "base": return "Base Thickness"; case "shoecolor": return "Shoe Colour"; case "socks": return "Socks"; case "sockcolor": return "Sock Colour"; case "hatcolor": return "Hat Colour";
			case "heads": return "Heads Tall"; case "tailthick": return "Tail Thickness"; case "second": return "Second Colour";
			case "bottom": return "Bottom";
			case "shelves": return "Shelves"; case "books": return "Books"; case "brightness": return "Brightness"; case "folds": return "Folds";
			case "sink": return "Sink"; case "kind": return "Kind"; case "crown": return "Crown"; case "bumpy": return "Bumpiness"; case "flat": return "Flatness";
			case "blades": return "Blades"; case "petals": return "Petals"; case "color": return "Colour"; case "lit": return "Lit";
			case "floors": return "Floors"; case "floorheight": return "Floor Height"; case "roof": return "Roof"; case "pitch": return "Roof Pitch";
			case "lamps": return "Lamps"; case "roofcolor": return "Roof Colour"; case "top": return "Top"; case "awning": return "Awning";
			case "buildings": return "Buildings"; case "lowest": return "Lowest"; case "highest": return "Highest"; case "wallheight": return "Wall Height";
			case "towers": return "Towers"; case "roofs": return "Roofs"; case "tiers": return "Tiers"; case "tierheight": return "Tier Height";
			case "body": return "Body"; case "cars": return "Cars"; case "path": return "Path"; case "lanes": return "Lanes"; case "lanewidth": return "Lane Width";
			case "lines": return "Lines"; case "pavement": return "Pavement"; case "spacing": return "Spacing";
			case "rails": return "Rails"; case "gauge": return "Gauge";
			case "rooms": return "Rooms"; case "smallest": return "Smallest Room"; case "largest": return "Largest Room"; case "corridor": return "Corridor Width";
			case "blocksx": return "Blocks Across"; case "blocksz": return "Blocks Deep"; case "blocksize": return "Block Size"; case "perblock": return "Buildings a Block";
			case "trees": return "Trees";
		}
		return Character.toUpperCase(name.charAt(0))+name.substring(1);
	}
	private static String choiceLabel(String c){
		switch(c){
			case "l": return "L"; case "t": return "T"; case "suv": return "SUV";
			case "tshirt": return "T-Shirt"; case "sailor": return "Sailor Uniform"; case "blazer": return "Blazer"; case "hoodie": return "Hoodie"; case "ankle": return "Ankle"; case "knee": return "Knee-High"; case "longsleeve": return "Long Sleeves"; case "brim": return "Brimmed Hat"; case "side": return "Sideways";
			case "lowpoly": return "Low Poly"; case "male": return "Male"; case "female": return "Female"; case "anime": return "Anime"; case "twintails": return "Twintails"; case "bob": return "Bob";
			default: return Character.toUpperCase(c.charAt(0))+c.substring(1);
		}
	}

	private static final String[] PHYSICS={"none","static","dynamic","kinematic","character","cloth","soft"};
	private static final String[] COLLIDERS={"auto","box","sphere","capsule","hull","mesh"};
	/**
	 * The model's 3D physics (3D-BASIC-SPEC-ja.md §14): how it moves, the shape it collides as (its size as the primitives
	 * write it), its mass, friction, bounce and damping. The numbers are greyed while it has no physics.
	 */
	private void physicsRows(Form f,ONode3D n){
		f.heading(International.t("Physics"),!n.physics.equals("none")&&!n.physics.isEmpty());
		JComboBox<String> how=new JComboBox<>(new String[]{International.t("None"),International.tc("3d","Static"),
			International.tc("3d","Dynamic"),International.tc("3d","Kinematic"),International.tc("3d","Character"),International.tc("3d","Cloth"),
			International.tc("3d","Soft body")});
		how.setSelectedIndex(Math.max(0,java.util.Arrays.asList(PHYSICS).indexOf(n.physics)));
		how.setToolTipText(International.t("Dynamic falls; static stays; kinematic follows its script"));
		how.addActionListener(e->{ set(n,"physics",PHYSICS[how.getSelectedIndex()]); showDetail(); });
		f.row(International.t("Moves:"),how);
		boolean on=!"none".equals(n.physics),soft=ScenePhysics3D.isSoft(n);
		String c=n.collider==null?"auto":n.collider.trim();
		String word=c.split(" ",2)[0].toLowerCase(java.util.Locale.ROOT);
		int at=Math.max(0,java.util.Arrays.asList(COLLIDERS).indexOf(word));
		JComboBox<String> shapeOf=new JComboBox<>(new String[]{International.t("Its own shape"),International.tc("3d","Box"),
			International.tc("3d","Sphere"),International.tc("3d","Capsule"),International.tc("3d","Hull"),International.tc("3d","Mesh")});
		shapeOf.setSelectedIndex(at);
		shapeOf.setToolTipText(International.t("Its own shape: as drawn, or the hull of its points"));
		JTextField size=new JTextField(c.contains(" ")?c.substring(c.indexOf(' ')+1).trim():"",10);
		size.setToolTipText(International.t("Box: half sizes; sphere: radius; capsule: radius, half height"));
		size.getAccessibleContext().setAccessibleName(International.t("Collider size"));
		boolean sized=at>=1&&at<=3;
		size.setEnabled(on&&sized);
		shapeOf.addActionListener(e->{
			int i=shapeOf.getSelectedIndex();
			String w=COLLIDERS[i];
			// a box, sphere or capsule starts at the size the model is drawn at
			set(n,"collider",i>=1&&i<=3?w+" "+colliderSize(n,w):w);
			showDetail();
		});
		size.addActionListener(e->set(n,"collider",COLLIDERS[shapeOf.getSelectedIndex()]+" "+size.getText().trim()));
		size.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){
			if(size.isEnabled())set(n,"collider",COLLIDERS[shapeOf.getSelectedIndex()]+" "+size.getText().trim()); } });
		shapeOf.setEnabled(on&&!soft);
		if(soft)size.setEnabled(false);
		f.row(International.t("Collides as:"),shapeOf,size);
		JSpinner mass=spin(n,"mass",n.mass,0.001,100000,0.1),friction=spin(n,"friction",n.friction,0,10,0.05),
			bounce=spin(n,"bounce",n.bounce,0,1,0.05),damping=spin(n,"damping",n.damping,0,100,0.01);
		bounce.setToolTipText(International.t("0: no bounce, 1: bounces back as high"));
		damping.setToolTipText(International.t("How quickly it slows down by itself"));
		boolean moving="dynamic".equals(n.physics)||"character".equals(n.physics)||soft;
		mass.setEnabled(on&&moving); damping.setEnabled(on&&moving);
		friction.setEnabled(on); bounce.setEnabled(on&&!soft);
		f.row(International.t("Mass (kg):"),mass);
		f.row(International.t("Friction, bounce:"),friction,bounce);
		f.row(International.t("Damping:"),damping);
		JSpinner[] force=triple(n,"force",n.force,-1000000,1000000,1);
		for(JSpinner x:force){ x.setEnabled(on&&moving); x.setToolTipText(International.t("A push every moment, in newtons (world x,y,z)")); }
		f.row(International.t("Force:"),force);
		// its collision group and the groups it meets
		JSpinner group=spin(n,"collisiongroup",n.collisionGroup,1,32,1);
		group.getAccessibleContext().setAccessibleName("collisiongroup");
		group.setToolTipText(International.t("Its collision group (1-32)"));
		JTextField meets=new JTextField(ONode3D.groupsText(n.collidesWith),8);
		meets.getAccessibleContext().setAccessibleName("collideswith");
		meets.setToolTipText(International.t("Groups it collides with: all, none or numbers"));
		Runnable meetsSet=()->{ try{ ONode3D.groupsOf(meets.getText()); set(n,"collideswith",meets.getText().trim()); }catch(xTalkException x){ meets.setText(ONode3D.groupsText(n.collidesWith)); } };
		meets.addActionListener(e->meetsSet.run());
		meets.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ meetsSet.run(); } });
		group.setEnabled(on); meets.setEnabled(on);
		f.row(International.t("Group, meets:"),group,meets);
		// a character: the ledges it steps onto, the slopes it stands on
		if("character".equals(n.physics)){
			JSpinner step=spin(n,"stepheight",n.stepHeight,0,10,0.05),slope=spin(n,"maxslope",n.maxSlope,0,89,5);
			step.getAccessibleContext().setAccessibleName("stepheight"); slope.getAccessibleContext().setAccessibleName("maxslope");
			step.setToolTipText(International.t("The highest ledge it steps onto (m)"));
			slope.setToolTipText(International.t("The steepest slope it stands on (degrees)"));
			f.row(International.t("Step, slope:"),step,slope);
			JCheckBox turn=check(International.t("Turns the way it walks"),n,"turntowalk",n.turnToWalk);
			turn.setToolTipText(International.t("Its +Z turns toward its walk, at its turn speed"));
			f.row(null,turn);
		}
		// a cloth or a soft body: the points held where the node puts them, how little it stretches and bends, its volume, its thickness, the wind
		if(soft){
			JTextField pin=new JTextField(n.pinned,12);
			pin.getAccessibleContext().setAccessibleName("pinned");
			pin.setToolTipText(International.t("Held points: top, left, corners… or vertex numbers"));
			Runnable pinSet=()->{ if(Soft3D.pinnedTextOk(pin.getText()))set(n,"pinned",pin.getText().trim()); else pin.setText(n.pinned); };
			pin.addActionListener(e->pinSet.run());
			pin.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ pinSet.run(); } });
			f.row(International.t("Pinned:"),pin);
			JSpinner stiff=spin(n,"stiffness",n.stiffness,0,1,0.05),bend=spin(n,"bendstiffness",n.bendStiffness,0,1,0.05);
			stiff.getAccessibleContext().setAccessibleName("stiffness"); bend.getAccessibleContext().setAccessibleName("bendstiffness");
			stiff.setToolTipText(International.t("1: hardly stretches"));
			bend.setToolTipText(International.t("1: hardly bends"));
			f.row(International.t("Stiffness, bend:"),stiff,bend);
			if("soft".equals(n.physics)){
				JSpinner pressure=spin(n,"pressure",n.pressure,0,10,0.1);
				pressure.getAccessibleContext().setAccessibleName("pressure");
				pressure.setToolTipText(International.t("1 keeps its volume, 2 blows it up, 0 none"));
				f.row(International.t("Pressure:"),pressure);
			}
			JSpinner thick=spin(n,"thickness",n.thickness,0.001,1,0.01);
			thick.getAccessibleContext().setAccessibleName("thickness");
			thick.setToolTipText(International.t("How close things come to it (m)"));
			f.row(International.t("Thickness:"),thick);
			JSpinner[] wind=triple(n,"wind",n.wind,-1000,1000,0.5);
			for(JSpinner x:wind)x.setToolTipText(International.t("The wind on it (m/s, world x,y,z)"));
			f.row(International.t("Wind:"),wind);
		}
		// a joint: to another model (or the scene itself) at a point, about an axis
		JComboBox<String> joint=new JComboBox<>(new String[]{International.t("None"),International.tc("3d","Fixed"),International.tc("3d","Hinge"),
			International.tc("3d","Ball"),International.tc("3d","Slider"),International.tc("3d","Distance")});
		joint.setSelectedIndex(Math.max(0,java.util.Arrays.asList(JOINTS).indexOf(n.joint)));
		joint.setToolTipText(International.t("Joins it to another model or to the scene"));
		joint.addActionListener(e->{ set(n,"joint",JOINTS[joint.getSelectedIndex()]); showDetail(); });
		joint.setEnabled(on&&!soft);
		f.row(International.t("Joint:"),joint);
		if(!"none".equals(n.joint)){
			java.util.List<String> others=new java.util.ArrayList<>();
			others.add(International.t("(the scene)"));
			for(ONode3D o:part.shownNodes())if(o!=n&&o.kind==ONode3D.MODEL&&!o.name.isEmpty())others.add(o.name);
			JComboBox<String> to=new JComboBox<>(others.toArray(new String[0]));
			to.setSelectedItem(n.jointTo.isEmpty()?others.get(0):n.jointTo);
			to.addActionListener(e->set(n,"jointto",to.getSelectedIndex()==0?"":String.valueOf(to.getSelectedItem())));
			f.row(International.t("Joined to:"),to);
			float[] point=n.jointPoint!=null?n.jointPoint:n.worldPosition();
			f.row(International.t("Joint point:"),triple(n,"jointpoint",point,-100000,100000,0.1));
			if("hinge".equals(n.joint)||"slider".equals(n.joint)||"ball".equals(n.joint))
				f.row(International.t("Joint axis:"),triple(n,"jointaxis",n.jointAxis,-1,1,0.1));
			if("ball".equals(n.joint))ballRows(f,n);
			if("hinge".equals(n.joint)||"slider".equals(n.joint)||"distance".equals(n.joint)){
				boolean hinge="hinge".equals(n.joint);
				// limits: a hinge's angles (degrees), a slider's or a distance joint's metres
				JCheckBox limited=new JCheckBox(International.t("Limits"),n.jointLimits!=null);
				float[] l=n.jointLimits!=null?n.jointLimits:hinge?new float[]{-45,45}:new float[]{"distance".equals(n.joint)?0:-1,1};
				JSpinner lo=number(l[0],-100000,100000,hinge?5:0.1),hi=number(l[1],-100000,100000,hinge?5:0.1);
				lo.getAccessibleContext().setAccessibleName("jointlimits min"); hi.getAccessibleContext().setAccessibleName("jointlimits max");
				lo.setToolTipText(hinge?International.t("Degrees from where it was joined"):International.t("Metres from where it was joined"));
				Runnable limits=()->set(n,"jointlimits",limited.isSelected()?n(value(lo))+","+n(value(hi)):"");
				limited.addActionListener(e->{ limits.run(); lo.setEnabled(limited.isSelected()); hi.setEnabled(limited.isSelected()); });
				lo.addChangeListener(e->{ if(limited.isSelected())limits.run(); }); hi.addChangeListener(e->{ if(limited.isSelected())limits.run(); });
				lo.setEnabled(limited.isSelected()); hi.setEnabled(limited.isSelected());
				f.row(null,limited,lo,hi);
				// a motor: its speed and the most torque or force it uses
				JCheckBox driven=new JCheckBox(International.t("Motor"),n.jointMotor!=null);
				float[] m=n.jointMotor!=null?n.jointMotor:new float[]{hinge?90:1,hinge?10:100};
				JSpinner speed=number(m[0],-100000,100000,hinge?10:0.1),most=number(m[1],0,1000000,1);
				speed.getAccessibleContext().setAccessibleName("jointmotor speed"); most.getAccessibleContext().setAccessibleName("jointmotor most");
				speed.setToolTipText(hinge?International.t("Degrees a second"):International.t("Metres a second"));
				most.setToolTipText(hinge?International.t("The most torque it uses (N·m)"):International.t("The most force it uses (N)"));
				Runnable motor=()->set(n,"jointmotor",driven.isSelected()?n(value(speed))+","+n(value(most)):"");
				driven.addActionListener(e->{ motor.run(); speed.setEnabled(driven.isSelected()); most.setEnabled(driven.isSelected()); });
				speed.addChangeListener(e->{ if(driven.isSelected())motor.run(); }); most.addChangeListener(e->{ if(driven.isSelected())motor.run(); });
				speed.setEnabled(driven.isSelected()); most.setEnabled(driven.isSelected());
				f.row(null,driven,speed,most);
			}
			// a spring back to how it was joined; the force and torque that break it
			JCheckBox sprung=new JCheckBox(International.t("Spring"),n.jointSpring!=null);
			float[] sp=n.jointSpring!=null?n.jointSpring:new float[]{2,0.7f};
			JSpinner hz=number(sp[0],0.01,1000,0.5),ratio=number(sp[1],0,10,0.1);
			hz.getAccessibleContext().setAccessibleName("jointspring hertz"); ratio.getAccessibleContext().setAccessibleName("jointspring damping");
			hz.setToolTipText(International.t("How fast it springs back (times a second)"));
			ratio.setToolTipText(International.t("Damping: 0 bobs on, 1 settles at once"));
			Runnable spring=()->set(n,"jointspring",sprung.isSelected()?n(value(hz))+","+n(value(ratio)):"");
			sprung.addActionListener(e->{ spring.run(); hz.setEnabled(sprung.isSelected()); ratio.setEnabled(sprung.isSelected()); });
			hz.addChangeListener(e->{ if(sprung.isSelected())spring.run(); }); ratio.addChangeListener(e->{ if(sprung.isSelected())spring.run(); });
			hz.setEnabled(sprung.isSelected()); ratio.setEnabled(sprung.isSelected());
			f.row(null,sprung,hz,ratio);
			JCheckBox breaks=new JCheckBox(International.t("Breaks"),n.jointBreak!=null);
			float[] br=n.jointBreak!=null?n.jointBreak:new float[]{1000,0};
			JSpinner force2=number(br[0],0,1e9,100),torque2=number(br[1],0,1e9,100);
			force2.getAccessibleContext().setAccessibleName("jointbreak force"); torque2.getAccessibleContext().setAccessibleName("jointbreak torque");
			force2.setToolTipText(International.t("The force that breaks it (N; 0: never)"));
			torque2.setToolTipText(International.t("The torque that breaks it (N·m; 0: never)"));
			Runnable breaking=()->set(n,"jointbreak",breaks.isSelected()?n(value(force2))+","+n(value(torque2)):"");
			breaks.addActionListener(e->{ breaking.run(); force2.setEnabled(breaks.isSelected()); torque2.setEnabled(breaks.isSelected()); });
			force2.addChangeListener(e->{ if(breaks.isSelected())breaking.run(); }); torque2.addChangeListener(e->{ if(breaks.isSelected())breaking.run(); });
			force2.setEnabled(breaks.isSelected()); torque2.setEnabled(breaks.isSelected());
			f.row(null,breaks,force2,torque2);
		}
	}
	/** A ball joint: how far it leans (a cone) and twists (degrees), and a motor spinning it (degrees a second, world x,y,z) */
	private void ballRows(Form f,ONode3D n){
		float[] l=n.jointLimits;
		JCheckBox limited=new JCheckBox(International.t("Limits"),l!=null);
		float cone0=l==null?45:l.length==2?180:l[0];
		float[] tw=l==null?new float[]{-45,45}:l.length==2?l:l.length==3?new float[]{l[1],l[2]}:new float[]{-180,180};
		JSpinner cone=number(cone0,0,180,5),lo=number(tw[0],-180,180,5),hi=number(tw[1],-180,180,5);
		cone.getAccessibleContext().setAccessibleName("jointlimits cone");
		lo.getAccessibleContext().setAccessibleName("jointlimits min"); hi.getAccessibleContext().setAccessibleName("jointlimits max");
		cone.setToolTipText(International.t("How far it leans from its axis (degrees)"));
		lo.setToolTipText(International.t("Twist round its axis (degrees)")); hi.setToolTipText(International.t("Twist round its axis (degrees)"));
		Runnable limits=()->set(n,"jointlimits",limited.isSelected()?n(value(cone))+","+n(value(lo))+","+n(value(hi)):"");
		limited.addActionListener(e->{ limits.run(); for(JSpinner x:new JSpinner[]{cone,lo,hi})x.setEnabled(limited.isSelected()); });
		for(JSpinner x:new JSpinner[]{cone,lo,hi}){ x.addChangeListener(e->{ if(limited.isSelected())limits.run(); }); x.setEnabled(limited.isSelected()); }
		f.row(null,limited,cone,lo,hi);
		float[] m=n.jointMotor!=null&&n.jointMotor.length==4?n.jointMotor:new float[]{0,90,0,10};
		JCheckBox driven=new JCheckBox(International.t("Motor"),n.jointMotor!=null&&n.jointMotor.length==4);
		JSpinner[] spin=new JSpinner[]{number(m[0],-100000,100000,10),number(m[1],-100000,100000,10),number(m[2],-100000,100000,10)};
		JSpinner most=number(m[3],0,1000000,1);
		for(int i=0;i<3;i++){ spin[i].getAccessibleContext().setAccessibleName("jointmotor "+"xyz".charAt(i)); spin[i].setToolTipText(International.t("Degrees a second")); }
		most.getAccessibleContext().setAccessibleName("jointmotor most");
		most.setToolTipText(International.t("The most torque it uses (N·m)"));
		Runnable motor=()->set(n,"jointmotor",driven.isSelected()?n(value(spin[0]))+","+n(value(spin[1]))+","+n(value(spin[2]))+","+n(value(most)):"");
		JSpinner[] all={spin[0],spin[1],spin[2],most};
		driven.addActionListener(e->{ motor.run(); for(JSpinner x:all)x.setEnabled(driven.isSelected()); });
		for(JSpinner x:all){ x.addChangeListener(e->{ if(driven.isSelected())motor.run(); }); x.setEnabled(driven.isSelected()); }
		f.row(null,driven,spin[0],spin[1],spin[2],most);
	}
	private static final String[] JOINTS={"none","fixed","hinge","ball","slider","distance"};
	/** A collider's size from the model's primitive (its own numbers when it is that primitive) */
	private static String colliderSize(ONode3D n,String word){
		String[] pw=n.primitive.trim().split("\\s+",2);
		float[] v=ONode3D.numbers(pw.length>1?pw[1]:"");
		if(v==null)v=new float[0];
		boolean same=pw[0].equalsIgnoreCase(word);
		switch(word){
			case "sphere": return n(same&&v.length>0?v[0]:0.5);
			case "capsule": return same&&v.length>1?n(v[0])+","+n(v[1]):"0.25,0.5";
			default:
				if(same&&v.length>0){ float hx=v[0]; return n(hx)+","+n(v.length>1?v[1]:hx)+","+n(v.length>2?v[2]:hx); }
				return "0.5,0.5,0.5";
		}
	}
	/** A figure's face and hands (3D-MODELER-SPEC-ja.md §5): its expression and how much, its hand pose */
	private void figureRows(Form f,ONode3D n){
		Presets3D.Made fig=Scene3DFigures.figure(n);
		if(fig==null)return;
		java.util.Map<String,Float> now=Scene3DFigures.expression(fig,n.expression,null);
		String first=now==null||now.isEmpty()?"":now.keySet().iterator().next();
		if(fig.morphs!=null&&!fig.morphs.isEmpty()){
			JComboBox<String> face=new JComboBox<>();
			face.addItem(International.t("None"));
			for(String m:fig.morphs)face.addItem(International.t(Scene3DPresets.label(m)));
			face.setSelectedIndex(first.isEmpty()?0:fig.morphs.indexOf(first)+1);
			JSpinner much=number(first.isEmpty()?1:now.get(first),0,1,0.1);
			Runnable put=()->{ if(filling)return; int i=face.getSelectedIndex(); set(n,"expression",i==0?"":fig.morphs.get(i-1)+","+n(value(much))); };
			face.addActionListener(e->put.run());
			much.addChangeListener(e->put.run());
			f.row(International.t("Expression:"),face,much);
		}
		if(fig.handPoses!=null){
			JComboBox<String> hands=new JComboBox<>();
			hands.addItem(International.t("As the animation"));
			for(String h:fig.handPoses)hands.addItem(International.t(Scene3DPresets.label(h)));
			java.util.Map<String,String> hp=Scene3DFigures.handPose(fig,n.handPose,null);
			String both=hp==null||hp.isEmpty()?"":hp.values().iterator().next();
			hands.setSelectedIndex(both.isEmpty()?0:fig.handPoses.indexOf(both)+1);
			hands.addActionListener(e->{ if(filling)return; int i=hands.getSelectedIndex(); set(n,"handpose",i==0?"":fig.handPoses.get(i-1)); });
			f.row(International.t("Hands:"),hands);
		}
	}
	/** A model file's clips: the pose (at rest or a clip at a time), Play / Stop and looping (0.2) */
	private void animationRows(Form f,ONode3D n){
		java.util.List<String> clips=n.animationNames();
		if(clips.isEmpty())return;
		f.heading(International.t("Animation"));
		JComponent which;
		if(clips.size()==1){
			JCheckBox posed=new JCheckBox(clips.get(0),!n.animation.isEmpty());
			posed.addActionListener(e->{ set(n,"animation",posed.isSelected()?clips.get(0):""); showDetail(); });
			which=posed;
		}else{
			JComboBox<String> c=new JComboBox<>();
			c.addItem(International.t("At rest"));
			for(String name:clips)c.addItem(name);
			c.setSelectedIndex(n.animation.isEmpty()?0:Math.max(0,clips.indexOf(n.animation)+1));
			c.addActionListener(e->{ if(filling)return; set(n,"animation",c.getSelectedIndex()==0?"":clips.get(c.getSelectedIndex()-1)); showDetail(); });
			which=c;
		}
		f.row(International.t("Pose:"),which);
		if(n.animation.isEmpty())return;
		JSpinner time=number(n.clipTime(),0,Math.max(0.001,n.animationDuration()),0.05);
		time.setToolTipText(International.t("Seconds into the animation"));
		time.addChangeListener(e->set(n,"animationtime",n(value(time))));
		f.row(International.t("Time:"),time,new JLabel("/ "+n(n.animationDuration())));
		JButton play=new JButton(n.animationRunning()?International.t("Stop"):International.t("Play"));
		JCheckBox loop=check(International.t("Loop"),n,"animationlooping",n.animationLooping);
		javax.swing.Timer frames=new javax.swing.Timer(33,null);
		frames.addActionListener(e->{
			boolean on=n.animationRunning();
			boolean was=filling; filling=true;
			try{ time.setValue(clamp(n.clipTime(),0,Math.max(0.001,n.animationDuration()))); }finally{ filling=was; }
			if(view!=null)view.repaint();
			if(!on||!time.isShowing()){ frames.stop(); play.setText(International.t("Play")); }
		});
		play.addActionListener(e->{
			boolean on=!n.animationRunning();
			set(n,"animationplaying",Boolean.toString(on));
			play.setText(on?International.t("Stop"):International.t("Play"));
			if(on)frames.start(); else frames.stop();
		});
		if(n.animationRunning())frames.start();
		f.row(null,play,loop);
	}
	/**
	 * The shader (SHADER-SPEC-ja.md §12) of a model (every slot) or of one material slot: a pop-up of the shaders, then the
	 * chosen one's parameters as spinners and its colour. Choosing another shows its own rows.
	 */
	private void shaderRows(Form f,OObject obj,String label){
		java.util.function.Function<String,String> get=p->obj instanceof ONode3D n?n.property(p):((OMaterial3D)obj).property(p);
		OStack st=obj instanceof ONode3D n?n.stack():((OMaterial3D)obj).node().stack();
		String[] ids=Scene3DLook.shaders(st);
		String[] names=new String[ids.length+1];
		names[0]=obj instanceof ONode3D?International.t("The stack's"):International.t("The model's");
		for(int i=0;i<ids.length;i++)names[i+1]=Scene3DLook.isOwnShader(st,ids[i])?ids[i]:Look3DNames.shader(ids[i]);
		JComboBox<String> which=new JComboBox<>(names);
		String now=get.apply("shader");
		int at=-1;
		for(int i=0;i<ids.length;i++)if(ids[i].equalsIgnoreCase(now))at=i;
		boolean gone=!now.isEmpty()&&at<0;
		if(gone){ which.addItem(now); at=ids.length; } // (a name the stack has no shader of: kept, drawn as standard)
		int newAt=which.getItemCount();
		which.addItem(International.t("New Shader…"));
		which.setSelectedIndex(now.isEmpty()?0:1+at);
		which.setToolTipText(obj instanceof ONode3D?International.t("How the whole model is drawn"):International.t("How this slot is drawn"));
		which.addActionListener(e->{
			if(filling)return;
			int i=which.getSelectedIndex();
			if(i==newAt){
				// one of the stack's own, from a short example, chosen here and opened in the shader window (SHADER-SPEC-ja.md §5.1)
				String made=ShaderEditorWindow.copyOf(st,"standard");
				if(made!=null){ set(obj,"shader",made); ShaderEditorWindow.open(st,made); }
				showDetail();
				return;
			}
			if(i>ids.length)return;
			set(obj,"shader",i<=0?"":ids[i-1]); showDetail();
		});
		JButton edit=new JButton(International.t("Edit…"));
		edit.setToolTipText(Scene3DLook.isOwnShader(st,now)?International.t("Opens the stack's shader as text"):International.t("A built-in shader is copied into the stack first, and the copy chosen here"));
		edit.addActionListener(e->{
			String name=now;
			if(!Scene3DLook.isOwnShader(st,now)){
				// a built-in one (or none, or one given up): made the stack's, chosen here
				name=ShaderEditorWindow.copyOf(st,now.isEmpty()?"standard":now);
				if(name==null)return;
				set(obj,"shader",name);
			}
			ShaderEditorWindow.open(st,name);
			showDetail();
		});
		f.row(label,which,edit);
		if(now.isEmpty())return;
		String[] params=Scene3DLook.paramNames(st,now);
		float[][] ranges=Scene3DLook.paramRanges(st,now);
		float[] defaults=Scene3DLook.paramDefaults(st,now);
		float[] values=ONode3D.numbers(get.apply("shaderparams").replaceAll("[A-Za-z_][A-Za-z0-9_]*=",""));
		JSpinner[] spins=new JSpinner[params.length];
		Runnable write=()->{
			StringBuilder sb=new StringBuilder();
			for(int i=0;i<spins.length;i++){ if(i>0)sb.append(','); sb.append(params[i]).append('=').append(n(value(spins[i]))); }
			set(obj,"shaderparams",sb.toString());
		};
		boolean own=Scene3DLook.isOwnShader(st,now);
		for(int i=0;i<params.length;i++){
			double v=values!=null&&i<values.length?values[i]:defaults[i];
			spins[i]=number(v,ranges[i][0],ranges[i][1],ranges[i][2]);
			String shown=own?params[i]:Look3DNames.param(params[i]);
			spins[i].getAccessibleContext().setAccessibleName(shown);
			spins[i].addChangeListener(e->write.run());
			f.row(shown+":",spins[i]);
		}
		if(Scene3DLook.hasColour(st,now))f.row("shadow".equals(Scene3DLook.colourName(st,now))?International.t("Shadow colour:"):International.t("Shader colour:"),colour(obj,"shadercolor",rgb(get.apply("shadercolor"))));
	}

	private void materialRows(Form f,OObject m){
		String colour=m instanceof ONode3D n?n.property("color"):((OMaterial3D)m).property("color");
		java.util.function.Function<String,String> get=p->m instanceof ONode3D n?n.property(p):((OMaterial3D)m).property(p);
		f.row(International.t("Colour:"),colour(m,"color",rgb(colour)));
		f.row(International.t("Metallic:"),spin(m,"metallic",Double.parseDouble(get.apply("metallic")),0,1,0.05));
		f.row(International.t("Roughness:"),spin(m,"roughness",Double.parseDouble(get.apply("roughness")),0,1,0.05));
		f.row(International.t("Glow:"),colour(m,"emissive",rgb(get.apply("emissive"))));
		JSpinner opacity=spin(m,"alpha",Double.parseDouble(get.apply("alpha")),0,1,0.05);
		opacity.setToolTipText(International.t("Below 1 it is see-through"));
		f.row(International.t("Opacity:"),opacity);
		// the texture, highlight, sides and shader: a section of their own, folded in the inspector until one is set (the
		// material's rows were 500 px high)
		String texNow=get.apply("texture");
		float[] spNow=ONode3D.numbers(get.apply("specular"));
		boolean any=!texNow.isEmpty()&&!texNow.equals("none")||spNow!=null&&spNow.length==2||!get.apply("shader").isEmpty();
		for(String b:new String[]{"unlit","doublesided","flat"})any|=Boolean.parseBoolean(get.apply(b));
		f.fold(International.t("Texture and Shading"),any);
		// the texture: a picture, a checker, or none; smooth and repeat
		JLabel tex=new JLabel(textureLabel(get.apply("texture")));
		JButton pick=new JButton(International.t("Picture…")),chk=new JButton(International.t("Checker")),off=new JButton(International.t("None"));
		pick.addActionListener(e->{ File c=choosePicture(); if(c!=null)undoable(null,()->{ if(textureInto(m,c))showDetail(); }); });
		chk.addActionListener(e->{ set(m,"texture","checker 256,8,240,240,240,60,90,160"); showDetail(); });
		off.addActionListener(e->{ set(m,"texture",m instanceof ONode3D?"":"none"); showDetail(); });
		f.row(International.t("Texture:"),tex,pick,chk,off);
		f.row(null,check(International.t("Smooth"),m,"texturesmooth",Boolean.parseBoolean(get.apply("texturesmooth"))),
			check(International.t("Repeat"),m,"texturerepeat",Boolean.parseBoolean(get.apply("texturerepeat"))));
		// a Phong highlight (an MTL's Ks/Ns) in place of the metallic-roughness one
		float[] sp=ONode3D.numbers(get.apply("specular"));
		boolean phong=sp!=null&&sp.length==2;
		JCheckBox on=new JCheckBox(International.t("Highlight"),phong);
		on.setToolTipText(International.t("A Phong highlight: its strength (0 to 1) and shininess (1 to 1000)"));
		JSpinner strength=number(phong?sp[0]:0.5,0,1,0.05),shine=number(phong?sp[1]:32,1,1000,4);
		strength.setEnabled(phong); shine.setEnabled(phong);
		strength.getAccessibleContext().setAccessibleName(International.t("Highlight strength"));
		shine.getAccessibleContext().setAccessibleName(International.t("Highlight shininess"));
		Runnable writeSpec=()->set(m,"specular",on.isSelected()?n(value(strength))+","+n(value(shine)):"none");
		on.addActionListener(e->{ strength.setEnabled(on.isSelected()); shine.setEnabled(on.isSelected()); writeSpec.run(); });
		strength.addChangeListener(e->writeSpec.run()); shine.addChangeListener(e->writeSpec.run());
		f.row(International.t("Specular:"),on,strength,shine);
		f.row(null,check(International.t("Unlit"),m,"unlit",Boolean.parseBoolean(get.apply("unlit"))),
			check(International.t("Both sides"),m,"doublesided",Boolean.parseBoolean(get.apply("doublesided"))),
			check(International.t("Flat"),m,"flat",Boolean.parseBoolean(get.apply("flat"))));
		if(m instanceof OMaterial3D)shaderRows(f,m,International.t("Slot shader:"));
	}

	private void cameraForm(Form f,ONode3D n){
		f.heading(International.t("Camera"));
		JRadioButton persp=new JRadioButton(International.t("Perspective"),!n.orthographic),ortho=new JRadioButton(International.t("Orthographic"),n.orthographic);
		ButtonGroup g=new ButtonGroup(); g.add(persp); g.add(ortho);
		persp.addActionListener(e->set(n,"projection","perspective"));
		ortho.addActionListener(e->set(n,"projection","orthographic"));
		f.row(International.t("Projection:"),persp,ortho);
		f.row(International.t("Field of view:"),spin(n,"fieldofview",n.fieldOfView,1,179,1));
		f.row(International.t("View height:"),spin(n,"height",n.orthoHeight,0.01,100000,0.5));
		f.row(International.t("Near, far:"),spin(n,"near",n.near,0.001,1000,0.01),spin(n,"far",n.far,0.01,1000000,10));
		JButton use=new JButton(International.t("Look Through This Camera"));
		use.setEnabled(part.camera()!=n);
		use.addActionListener(e->{ set(shape,"camera",n.name); use.setEnabled(false); });
		JButton aim=new JButton(International.t("Point at the Middle"));
		aim.setToolTipText(International.t("Turn the camera toward 0,0,0"));
		aim.addActionListener(e->{ undoable(null,()->n.lookAt(new float[]{0,0,0})); showDetail(); });
		f.row(null,use,aim);
		followForm(f,n);
	}

	/** Several a camera follows (its followTarget's lines), as one choice of the pop-up: their names with commas */
	private record Several(String text){
		String lines(){ return text; }
		@Override public String toString(){ return text.replace("\n",", "); }
	}

	/** Following (FOLLOW-CAMERA-3D-SPEC-ja.md §9): what it follows, a way of showing it, and the follow… properties */
	private void followForm(Form f,ONode3D n){
		f.heading(International.t("Follow"));
		java.util.List<Object> targets=new java.util.ArrayList<>();
		targets.add(International.t("(nothing)"));
		Object chosen=targets.get(0);
		for(ONode3D o:part.nodes){
			if(o==n||o.kind==ONode3D.CAMERA||o.kind==ONode3D.LIGHT||o.name.isEmpty())continue;
			targets.add(o);
			if(o.name.equalsIgnoreCase(n.followTarget))chosen=o;
		}
		boolean several=n.followTarget.indexOf('\n')>=0;
		if(several){ chosen=new Several(n.followTarget); targets.add(chosen); } // (several, one a line: shown as one choice, §3.6)
		else if(chosen==targets.get(0)&&!n.followTarget.isEmpty()){ targets.add(n.followTarget); chosen=n.followTarget; } // (a point, or one elsewhere)
		JComboBox<Object> target=new JComboBox<>(targets.toArray());
		target.setRenderer(new DefaultListCellRenderer(){
			@Override public java.awt.Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean sel,boolean focus){
				return super.getListCellRendererComponent(l,v instanceof ONode3D o?label(o).trim():v,i,sel,focus);
			}
		});
		target.setSelectedItem(chosen);
		target.setToolTipText(International.t("The 3D object the camera follows"));
		target.addActionListener(e->{
			if(filling)return;
			Object v=target.getSelectedItem();
			set(n,"followtarget",v instanceof ONode3D o?o.name:v instanceof Several sv?sv.lines():v==targets.get(0)?"":String.valueOf(v));
			showDetail();
		});
		f.row(International.t("Follows:"),target);
		if(n.followTarget.isEmpty())return;
		// ways of showing it (§3.2): each sets several properties at once
		String[][] looks={
			{International.t("From above"),"followdistance","14","followpitch","50","followyaw","0","followoffset","0,0,0","followbehind","none","followavoid","false","followcontrol","false"},
			{International.t("From the side"),"followdistance","12","followpitch","20","followyaw","90","followoffset","0,1,0","followbehind","none","followavoid","false","followcontrol","false"},
			{International.t("From behind"),"followdistance","5","followpitch","20","followyaw","0","followoffset","0,1,0","followbehind","moving","followavoid","true","followcontrol","true"},
			{International.t("Over the shoulder"),"followdistance","2","followpitch","10","followyaw","0","followoffset","0.5,1.4,0","followbehind","moving","followavoid","true","followcontrol","true"}};
		JComboBox<String> look=new JComboBox<>();
		look.addItem(International.t("Choose…"));
		for(String[] l:looks)look.addItem(l[0]);
		look.setToolTipText(International.t("Sets the distance, the angles, the offset, walls and turning at once"));
		look.addActionListener(e->{
			int i=look.getSelectedIndex()-1;
			if(filling||i<0)return;
			undoable(null,()->{ for(int k=1;k<looks[i].length;k+=2)set(n,looks[i][k],looks[i][k+1]); });
			showDetail();
		});
		f.row(International.t("Show it:"),look);
		JSpinner dist=number(n.followDistance,0,100000,0.5);
		dist.addChangeListener(e->set(n,"followdistance",Float.isNaN(n.followDistanceMax)?n(value(dist)):n(value(dist))+","+n(Math.max(value(dist),n.followDistanceMax))));
		dist.getAccessibleContext().setAccessibleName("followdistance");
		f.row(International.t("Distance:"),dist);
		if(several){ // how far it may go to show them all (0: no limit)
			JSpinner most=number(Float.isNaN(n.followDistanceMax)?0:n.followDistanceMax,0,100000,1);
			most.addChangeListener(e->set(n,"followdistance",value(most)<=0?n(value(dist)):n(value(dist))+","+n(Math.max(value(dist),value(most)))));
			most.getAccessibleContext().setAccessibleName("followdistance max");
			most.setToolTipText(International.t("How far it may go back to show all it follows (0: as far as it needs)"));
			f.row(International.t("At most:"),most);
		}
		JSpinner pitch=spin(n,"followpitch",n.followPitch,-90,90,5),yaw=spin(n,"followyaw",n.followYaw,-360,360,15);
		pitch.setToolTipText(International.t("Looking down (0: level, 90: straight down)"));
		yaw.setToolTipText(International.t("Where it stands round (0: in front, +Z; 90: to the right, +X); behind it: off its back"));
		f.row(International.t("Down, round:"),pitch,yaw);
		JSpinner[] off=triple(n,"followoffset",n.followOffset,-100000,100000,0.1);
		off[0].setToolTipText(International.t("To the right, as the camera sees it")); off[1].setToolTipText(International.t("Upward"));
		off[2].setToolTipText(International.t("Away from the camera"));
		f.row(International.t("Looks at, off it:"),off);
		String[] ways=FollowView3D.BEHIND_NAMES;
		JComboBox<String> behind=new JComboBox<>(new String[]{International.t("Stays where it is set"),International.t("Behind the way it goes"),International.t("Behind the way it faces")});
		behind.setSelectedIndex(Math.max(0,Math.min(2,n.followBehind)));
		behind.addActionListener(e->{ set(n,"followbehind",ways[behind.getSelectedIndex()]); showDetail(); });
		f.row(International.t("Goes behind:"),behind);
		// walls and the player turning it (§3.3, §4.2)
		JCheckBox avoid=check(International.t("Comes in before walls"),n,"followavoid",n.followAvoid);
		avoid.setToolTipText(International.t("Standing models of 1 m or more that are not see-through"));
		JCheckBox control=new JCheckBox(International.t("The player turns it"),n.followControl);
		control.setToolTipText(International.t("The right stick or a drag on the 3D space"));
		control.addActionListener(e->{ set(n,"followcontrol",Boolean.toString(control.isSelected())); showDetail(); });
		f.row(null,avoid,control);
		if(n.followControl){
			JSpinner across=number(n.followTurnSpeed[0],-1000,1000,10),upDown=number(n.followTurnSpeed[1],-1000,1000,10);
			across.setToolTipText(International.t("Round, in degrees a second (below 0: the other way)"));
			upDown.setToolTipText(International.t("Up and down, in degrees a second"));
			across.getAccessibleContext().setAccessibleName("followturnspeed x");
			upDown.getAccessibleContext().setAccessibleName("followturnspeed y");
			javax.swing.event.ChangeListener speed=e->set(n,"followturnspeed",n(value(across))+","+n(value(upDown)));
			across.addChangeListener(speed); upDown.addChangeListener(speed);
			f.row(International.t("Turn speed:"),across,upDown);
		}
		JSpinner lag=spin(n,"followlag",n.followLag[0],0,0.99,0.01);
		lag.setToolTipText(International.t("0: at once; 0.9: half way in 0.11 seconds; 0.96: half way in 0.28 seconds"));
		if(n.followLag.length>1)lag.setEnabled(false); // (two lags, across and up: typed in a script)
		lag.getAccessibleContext().setAccessibleName("followlag");
		f.row(International.t("Lag:"),lag);
		if(n.followBehind!=FollowView3D.NONE)f.row(International.t("Turn lag:"),spin(n,"followturnlag",n.followTurnLag,0,0.99,0.01));
		JSpinner ahead=spin(n,"followlookahead",n.followLookAhead,0,10,0.1),dead=spin(n,"followdeadzone",n.followDeadzone,0,100000,0.1);
		ahead.setToolTipText(International.t("Looks ahead the way it goes by its speed times these seconds"));
		dead.setToolTipText(International.t("The camera does not move until it goes this far across"));
		f.row(International.t("Ahead, deadzone:"),ahead,dead);
		JTextField box=text(n,"followbounds");
		box.setToolTipText(International.t("x1,y1,z1,x2,y2,z2: where the point it looks at stays (an empty item: no limit that way)"));
		f.row(International.t("Bounds:"),box);
	}

	private void lightForm(Form f,ONode3D n){
		f.heading(International.t("Light"));
		JRadioButton sun=new JRadioButton(International.t("Directional"),!n.pointLight),point=new JRadioButton(International.t("Point"),n.pointLight&&!n.spotLight),
			spot=new JRadioButton(International.t("Spot"),n.spotLight);
		ButtonGroup g=new ButtonGroup(); g.add(sun); g.add(point); g.add(spot);
		sun.addActionListener(e->set(n,"lighttype","directional"));
		point.addActionListener(e->set(n,"lighttype","point"));
		spot.addActionListener(e->{ set(n,"lighttype","spot"); showDetail(); });
		f.row(International.t("Kind:"),sun,point,spot);
		if(n.spotLight)f.row(International.t("Cone (inner, outer):"),spin(n,"innerconeangle",n.innerCone,0,90,1),spin(n,"outerconeangle",n.outerCone,0.1,90,1));
		f.row(International.t("Colour:"),colour(n,"color",n.lightColor));
		f.row(International.t("Intensity:"),spin(n,"intensity",n.intensity,0,100000,0.1));
		f.row(International.t("Range:"),spin(n,"range",n.range,0,100000,1));
		JCheckBox casts=check(International.t("Casts shadows"),n,"shadows",n.shadows);
		casts.setToolTipText(International.t("Lights with this on cast shadows (a point light uses six of the sixteen shadow views)"));
		f.row(null,casts);
	}

	/** An emitter3D's particles (PARTICLE-3D-SPEC-ja.md §3.2): the settings scripts set, by the same properties */
	private void emitterForm(Form f,ONode3D n){
		Emitter3D em=n.emitter;
		f.heading(International.t("Particles"));
		java.util.List<String> presets=new java.util.ArrayList<>();
		presets.add("");
		presets.addAll(Emitter3D.PRESETS.keySet());
		JComboBox<String> preset=new JComboBox<>(presets.toArray(new String[0]));
		preset.setSelectedItem(em.preset);
		preset.setToolTipText(International.t("Sets every setting from a preset"));
		preset.addActionListener(e->{ if(filling||preset.getSelectedItem()==null||preset.getSelectedItem().equals(""))return; set(n,"preset",(String)preset.getSelectedItem()); showDetail(); });
		f.row(International.t("Preset:"),preset);
		f.row(null,check(International.t("Emitting"),n,"emitting",em.emitting),check(International.t("Lit"),n,"lit",em.lit));
		f.row(International.t("Per second:"),spin(n,"emitrate",em.emitRate,0,Emitters3D.CARD_MAX,1));
		f.row(International.t("Emit shape:"),text(n,"emitshape"));
		f.row(International.t("Lifetime:"),text(n,"lifetime"));
		f.row(International.t("Speed:"),text(n,"speed"));
		f.row(International.t("Spread:"),spin(n,"spread",em.spread,0,180,5));
		f.row(International.t("Size:"),text(n,"size"));
		f.row(International.t("Colour:"),text(n,"color"));
		f.row(International.t("Opacity:"),text(n,"opacity"));
		JComboBox<String> pic=new JComboBox<>(Particles3D.SHAPES);
		pic.setEditable(true); // (or a texture)
		pic.setSelectedItem(em.particle);
		pic.setToolTipText(International.t("A shape, or a texture as a model's"));
		pic.addActionListener(e->{ if(!filling&&pic.getSelectedItem()!=null)set(n,"particle",pic.getSelectedItem().toString()); });
		f.row(International.t("Picture:"),pic);
		String[] facings={"camera","velocity","flat","up"};
		JComboBox<String> facing=new JComboBox<>(new String[]{International.t("Toward the eye"),International.t("Along its motion"),International.t("Flat"),International.t("Upright")});
		facing.setSelectedIndex(Math.max(0,java.util.Arrays.asList(facings).indexOf(em.facing)));
		facing.addActionListener(e->set(n,"facing",facings[facing.getSelectedIndex()]));
		f.row(International.t("Facing:"),facing);
		JRadioButton over=new JRadioButton(International.t("Normal"),!em.blend.equals("add")),add=new JRadioButton(International.t("Add"),em.blend.equals("add"));
		ButtonGroup bg=new ButtonGroup(); bg.add(over); bg.add(add);
		over.addActionListener(e->set(n,"blend","normal"));
		add.addActionListener(e->set(n,"blend","add"));
		f.row(International.t("Blend:"),over,add);
		JRadioButton world=new JRadioButton(International.t("World"),!em.space.equals("local")),local=new JRadioButton(International.t("With the emitter"),em.space.equals("local"));
		ButtonGroup sg=new ButtonGroup(); sg.add(world); sg.add(local);
		world.addActionListener(e->set(n,"space","world"));
		local.addActionListener(e->set(n,"space","local"));
		f.row(International.t("Particles stay:"),world,local);
		f.row(International.t("Gravity:"),text(n,"gravity"));
		f.row(International.t("Drag:"),spin(n,"drag",em.drag,0,1,0.05));
		f.row(International.t("Wind:"),text(n,"wind"));
		f.row(International.t("Turbulence:"),text(n,"turbulence"));
		f.row(International.t("Most particles:"),spin(n,"maxparticles",em.maxParticles,1,Emitters3D.CARD_MAX,100));
		f.row(International.t("Prewarm:"),spin(n,"prewarm",em.prewarm,0,Emitters3D.MAX_PREWARM,0.5));
		// what they meet (§5.3): none, ground y or physics; how they bounce; the emitter that sends particles out where they hit
		JTextField collide=text(n,"collide");
		collide.setToolTipText(International.t("none, ground y or physics"));
		f.row(International.t("Collide:"),collide);
		f.row(International.t("Bounce:"),spin(n,"collidebounce",em.collideBounce,0,1,0.1));
		f.row(International.t("Life after a hit:"),spin(n,"collidelife",em.collideLife,0,10,0.1));
		JTextField sub=text(n,"subemitter");
		sub.setToolTipText(International.t("An emitter's name: its particles come out where these hit"));
		f.row(International.t("Sub-emitter:"),sub,text(n,"subemitcount"));
	}
	/** A property's value as text, set when typed (Return or leaving it); a value refused beeps and shows the one kept */
	private JTextField text(ONode3D n,String property){
		JTextField t=new JTextField(n.property(property),14);
		t.getAccessibleContext().setAccessibleName(property);
		Runnable go=()->{
			if(filling||t.getText().equals(n.property(property)))return;
			set(n,property,t.getText());
			t.setText(n.property(property));
		};
		t.addActionListener(e->go.run());
		t.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ go.run(); } });
		return t;
	}

	// ================================================================== files dropped on the card

	/**
	 * Model files (glTF, OBJ, MagicaVoxel, STL, PLY) dropped on the card window (a point of its main pane): when they land on a 3D scene part of the card, each
	 * becomes a model there, stood on the floor (y 0) where the pointer is (else at the middle). A spatial photo (.heic with
	 * both eyes: SpatialBoard) or video (.mov with two views) becomes a board toward the pointer, in front of the view (a
	 * video once converted). False when the drop is something
	 * else (the card window opens it as before).
	 */
	static boolean dropModels(List<File> files,java.awt.Point at){
		PCARD pc=PCARD.pc;
		if(pc==null||pc.stack==null||pc.stack.curCard==null||files.isEmpty()||pc.stack.cantModify)return false;
		for(File f:files){
			String n=f.getName().toLowerCase();
			if(!(n.endsWith(".glb")||n.endsWith(".gltf")||n.endsWith(".obj")||n.endsWith(".fbx")||n.endsWith(".vrm")||n.endsWith(".vox")||n.endsWith(".stl")||n.endsWith(".ply"))
				&&!SpatialBoard.takes(f)&&!(SpatialBoard.takesVideo(f)&&SpatialMedia.isSpatialVideo(f)))return false; // (any other movie: the player, as before)
		}
		int x=PCARD.toLogical(at.x),y=PCARD.toLogical(at.y);
		OShape scene=null;
		for(OCardBase owner:new OCardBase[]{pc.stack.curCard,pc.stack.curCard.bg}){
			if(owner==null||scene!=null)continue;
			for(int i=owner.shapeList.size()-1;i>=0;i--){
				OShape s=owner.shapeList.get(i);
				if(s.scene3d!=null&&s.isShown()&&x>=s.left&&y>=s.top&&x<s.left+s.width&&y<s.top+s.height){ scene=s; break; }
			}
		}
		// beside every scene3D part: into the card's 3D space (the background's while it is edited), 3D-BASIC-SPEC-ja.md §10
		OShape seen=scene;
		if(scene==null){
			OCard cd=pc.stack.curCard;
			OCardBase into=HZ.editingBackground()&&cd.bg!=null?cd.bg:cd;
			scene=Scene3DWorld.of(into,true).shape;
			seen=Scene3DWorld.of(cd,true).shape;
		}
		AuthoringUndo.Snapshot before=AuthoringUndo.capture();
		try{
			Render3DScene rs=seen.scene3d.scene();
			Pick3D.Ray ray=Pick3D.rayThrough(rs.camera,x-scene.left+0.5f,y-scene.top+0.5f,Math.max(1,scene.width),Math.max(1,scene.height));
			float[] place={0,0,0};
			if(ray.dy<-1e-4f){ float t=-ray.oy/ray.dy; place=new float[]{ray.ox+ray.dx*t,0,ray.oz+ray.dz*t}; }
			Scene3DInfoPanel helper=new Scene3DInfoPanel(scene);
			for(File f:files){
				if(SpatialBoard.takes(f)||SpatialBoard.takesVideo(f)){
					spatialInto(scene.scene3d,f,rs.camera,new float[]{ray.dx,ray.dy,ray.dz},pc,n->{});
					continue;
				}
				ONode3D n=scene.scene3d.addNode(ONode3D.MODEL,baseName(f));
				if(!helper.importInto(n,f)){ scene.scene3d.removeNode(n); continue; }
				// stood on the floor: its lowest point at y 0
				Render3DScene.Mesh m=n.mesh();
				float lift=m==null?0:-m.bounds()[1];
				n.position=new float[]{place[0],place[1]+lift,place[2]};
				n.changed();
			}
		}finally{ AuthoringUndo.commit(before); }
		if(Scene3DWorld.is(scene)&&scene.parent instanceof OCardBase cb)cb.changed=true;
		return true;
	}

	/** The part moved into the card's 3D space: the window closes; scripts that named it are listed */
	private void moveIntoCard(){
		String naming;
		AuthoringUndo.Snapshot before=AuthoringUndo.capture();
		try{ naming=Scene3DWorld.moveIn(shape); }
		catch(xTalkException e){ JOptionPane.showMessageDialog(this,e.getMessage()); return; }
		finally{ AuthoringUndo.commit(before); }
		java.awt.Window w=SwingUtilities.getWindowAncestor(this);
		if(w!=null)w.dispose();
		OCard.reloadCurrentCard();
		if(!naming.isEmpty())JOptionPane.showMessageDialog(PCARD.pc,International.t("These scripts still name the scene3D part, which is gone now:")+"\n"+naming);
	}

	// ================================================================== opening

	/** Opens 3D Scene Info for the scene part (modal, as Shape Info) */
	static void open(OShape shape){ open(shape,null); }
	/** … with a node chosen (the part list of the info window) */
	static void open(OShape shape,ONode3D choose){
		AuthoringUndo.Snapshot before=AuthoringUndo.capture();
		Scene3DInfoPanel panel=new Scene3DInfoPanel(shape);
		if(choose!=null)panel.list.setSelectedValue(choose,true);
		try{
			String close=International.t("Close");
			// (sizeable: a larger window shows more of the settings without scrolling)
			JOptionPane pane=new JOptionPane(panel,JOptionPane.PLAIN_MESSAGE,JOptionPane.DEFAULT_OPTION,null,new Object[]{close},close);
			javax.swing.JDialog d=pane.createDialog(PCARD.pc,Scene3DWorld.is(shape)?International.t("3D Space Info"):International.t("3D Scene Info"));
			d.setResizable(true);
			d.setVisible(true);
			d.dispose();
		}finally{ AuthoringUndo.commit(before); }
		if(panel.scriptOf!=null)ScriptEditor.openScriptEditor(PCARD.pc,panel.scriptOf);
	}
}
