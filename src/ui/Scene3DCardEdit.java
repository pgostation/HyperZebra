import javax.swing.SwingUtilities;

/**
 * Editing the card's 3D space in the card window itself (3D-BASIC-SPEC-ja.md §10, 0.5): Objects ▸ Edit 3D Space puts the 3D
 * edit view ({@link Scene3DEditView}) over the card, seeing through the card's camera with the sky see-through, so the card
 * shows round what is edited. Click a model (or a camera's or light's mark) to choose it, drag its handles (W/E/R: move,
 * turn, size), Option-drag to orbit an editor's camera of its own (the card's camera is not moved), double-click for its info,
 * Esc (or the menu item again, or another card) to finish. While the background is edited, the background's 3D space is.
 * <p>
 * Objects ▸ New Model 3D / New Camera 3D / New Light 3D put one in the space (the background's while it is edited) in front of
 * the card's camera, and start editing with it chosen.
 */
final class Scene3DCardEdit {
	private Scene3DCardEdit(){}

	private static Scene3DEditView view;
	private static AuthoringUndo.Snapshot before;
	/** Set while start chooses the browse tool: that change is the 3D editing's, not the user's Browse (the IDE stays). */
	static boolean starting;

	/** The node chosen in the editing now, or null (the space itself, or no editing) */
	static ONode3D chosen(){ return active()?view.ed.chosen:null; }
	/** The space being edited, or null */
	static Scene3DPart world(){ return active()?view.ed.part:null; }

	/** The view while editing (tests) */
	static Scene3DEditView view(){ return view; }

	static boolean active(){
		if(view!=null&&view.getParent()==null)stop(); // (the card was built again: another card, a tool)
		return view!=null;
	}

	/** Objects ▸ Edit 3D Space */
	static void toggle(){ if(active())stop(); else start(null); }

	/** The space edited: the background's while it is edited, else the card's */
	static OCardBase owner(){
		PCARD pc=PCARD.pc;
		if(pc==null||pc.stack==null||pc.stack.curCard==null)return null;
		OCard cd=pc.stack.curCard;
		return HZ.editingBackground()&&cd.bg!=null?cd.bg:cd;
	}

	static void start(ONode3D choose){
		PCARD pc=PCARD.pc;
		OCardBase owner=owner();
		if(owner==null||pc.mainPane==null)return;
		if(active())stop();
		starting=true;
		try{ TBButtonListener.ChangeTool("Browse",null); } // (the part tools' frames and clicks are not over it)
		finally{ starting=false; }
		Scene3DPart world=Scene3DWorld.of(owner,true);
		before=AuthoringUndo.capture();
		Scene3DEditView v=new Scene3DEditView(world);
		v.ed.overCard=true;
		v.ed.throughCamera=true;
		v.ed.onClose=()->{ stop(); GIde.scene3DClosed(); };
		v.ed.onOpen=n->SwingUtilities.invokeLater(()->{ Scene3DInfoPanel.open(world.shape,n); if(view!=null)view.repaint(); GIde.scene3DChanged(); });
		v.ed.onChanged=()->{ owner.changed=true; world.changed(); GIde.scene3DChanged(); };
		v.ed.onChoose=n->GIde.scene3DChanged();
		v.ed.onMode=GIde::scene3DMode;
		java.awt.Rectangle r=Host.get().toPhysical(0,0,owner.stack.width,owner.stack.height);
		v.setBounds(r);
		view=v;
		pc.mainPane.add(v,0);
		if(choose!=null)v.choose(choose);
		pc.mainPane.revalidate();
		pc.mainPane.repaint();
		v.requestFocusInWindow();
		GIde.scene3DStarted();
	}

	/** Chooses a node (null: the space) in the editing now, as a click on it does (the IDE's part list) */
	static void choose(ONode3D n){
		if(!active())return;
		view.choose(n);
		GIde.scene3DChanged();
	}

	/** A change made beside the view (the IDE's inspector): the space is marked changed and drawn again */
	static void changedBeside(){
		if(!active())return;
		OCardBase owner=owner();
		if(owner!=null)owner.changed=true;
		view.ed.part.changed();
		view.repaint();
	}

	static void stop(){
		Scene3DEditView v=view;
		view=null;
		if(v!=null&&v.getParent()!=null){
			java.awt.Container p=v.getParent();
			p.remove(v);
			p.repaint();
		}
		if(before!=null){ AuthoringUndo.commit(before); before=null; }
		PCARD pc=PCARD.pc;
		if(pc!=null&&pc.stack!=null&&pc.stack.curCard!=null){
			Scene3DPart w=Scene3DWorld.of(pc.stack.curCard,false);
			if(w!=null)w.repaint();
		}
	}

	/** Objects ▸ New Model 3D / New Camera 3D / New Light 3D: one in front of the card's camera, chosen to edit */
	static void newNode(int kind){
		OCardBase owner=owner();
		if(owner==null)return;
		AuthoringUndo.Snapshot undo=AuthoringUndo.capture();
		ONode3D n=Scene3DWorld.newNode(owner,kind);
		AuthoringUndo.commit(undo);
		start(n);
	}
}
