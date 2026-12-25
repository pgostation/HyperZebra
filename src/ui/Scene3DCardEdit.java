import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.SwingUtilities;

/**
 * Editing the card's 3D space in the card window itself (3D-BASIC-SPEC-ja.md §10, 0.5): Objects ▸ Edit 3D Space puts the 3D
 * edit view ({@link Scene3DEditView}) over the card, seeing through the card's camera with the sky see-through, so the card
 * shows round what is edited. Click a model (or a camera's or light's mark) to choose it, drag its handles (W/E/R: move,
 * turn, size), Option-drag to orbit an editor's camera of its own (the card's camera is not moved), double-click for its info,
 * Esc (or the menu item again, or another card) to finish. While the background is edited, the background's 3D space is.
 * <p>
 * Delete (Backspace, Edit ▸ Delete) deletes the chosen thing; Edit ▸ Cut, Copy and Paste work on it; the arrows move it
 * 10 cm (Shift: 1 m) along the ground across and into the view, Option-↑ ↓ up and down. Each drag, delete, paste and run of
 * arrow keys is one step to undo, and Undo keeps the editing going on the space as it was made again.
 * <p>
 * Objects ▸ New Model 3D / New Camera 3D / New Light 3D put one in the space (the background's while it is edited) in front of
 * the card's camera, and start editing with it chosen.
 */
final class Scene3DCardEdit {
	private Scene3DCardEdit(){}

	private static Scene3DEditView view;
	/** What was before the drag of a handle or the path being drawn: one step to undo when it ends (Scene3DEditor.onChanged) */
	private static AuthoringUndo.Snapshot pending;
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
	/** A handle is being dragged (Undo waits for its end) */
	static boolean dragging(){ return view!=null&&view.ed.dragging(); }

	/** Objects ▸ Edit 3D Space */
	static void toggle(){ if(active())stop(); else start(null); }

	/**
	 * The card's own drawing of the space, under the edit view: hidden while the editor looks from a camera of its own (its
	 * picture has the sky see-through, and the card's 3D from the card's camera showed through it: everything twice)
	 */
	private static void cardsOwn3D(Scene3DPart world,boolean shown){
		if(world==null||world.shape==null||world.shape.view==null)return;
		boolean on=shown&&world.shape.isShown(); // (back: as the space's own visible says)
		if(world.shape.view.isVisible()!=on){
			world.shape.view.setVisible(on);
			if(world.shape.view.getParent()!=null)world.shape.view.getParent().repaint();
		}
	}

	/** Seeing through the card's camera (what the card shows): the check of Objects ▸ View Through Card Camera */
	static boolean cameraView(){ return active()&&view.ed.throughCamera; }
	/** Objects ▸ View Through Card Camera: back to what the card shows after orbiting, F or the wheel (or away from it) */
	static void toggleCameraView(){
		if(!active())return;
		view.ed.setCameraView(!view.ed.throughCamera);
	}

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
		pending=null;
		Scene3DEditView v=new Scene3DEditView(world);
		v.ed.overCard=true;
		v.ed.throughCamera=true;
		v.ed.onClose=()->{ stop(); GIde.scene3DClosed(); };
		// (in the IDE the inspector beside the card shows what is chosen: no info window over it, which held the IDE until it
		// was closed; a double-click is two clicks there, the second one further in)
		v.ed.onOpen=GIde.active?null:n->SwingUtilities.invokeLater(()->{ Scene3DInfoPanel.open(world.shape,n); if(view!=null)view.repaint(); GIde.scene3DChanged(); });
		v.ed.onBeginChange=()->pending=AuthoringUndo.capture();
		v.ed.onChanged=()->{
			owner.changed=true; world.changed();
			if(v.ed.pathOf!=null)return; // (a path's clicks: one step when it ends)
			AuthoringUndo.Snapshot b=pending;
			pending=null;
			AuthoringUndo.commit(b); // (the drag: one step)
			GIde.scene3DChanged();
		};
		v.ed.onChoose=n->{ AuthoringUndo.endTyping(NUDGING); GIde.scene3DChanged(); };
		v.ed.onMode=GIde::scene3DMode;
		v.ed.onThroughCamera=()->cardsOwn3D(world,v.ed.throughCamera);
		v.hostKey=Scene3DCardEdit::key;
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
		if(view.ed.chosen!=n)AuthoringUndo.endTyping(NUDGING);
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
		if(v!=null)cardsOwn3D(v.ed.part,true);
		AuthoringUndo.Snapshot b=pending;
		pending=null;
		AuthoringUndo.commit(b); // (a path left half drawn: what was drawn is a step)
		if(v!=null&&v.getParent()!=null){
			java.awt.Container p=v.getParent();
			p.remove(v);
			p.repaint();
		}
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
		Scene3DWorld.of(owner,true); // (the card's space first: the step's snapshot holds it, so Undo takes the new one away)
		// (a camera: from where the editor looks now, its own camera)
		Render3DScene.Camera from=active()&&!view.ed.throughCamera?view.camera():null;
		AuthoringUndo.Snapshot undo=AuthoringUndo.capture();
		ONode3D n=Scene3DWorld.newNode(owner,kind,from);
		AuthoringUndo.commit(undo);
		edit(owner,n);
	}
	/** Something new in owner's space chosen to edit: already editing this space, it goes on, its view as it was (it started
	 *  again through the card's camera); else the editing starts */
	static void edit(OCardBase owner,ONode3D n){
		if(active()&&view.ed.part==Scene3DWorld.of(owner,false))choose(n);
		else start(n);
	}

	// ------------------------------------------------------------------ Delete, Cut, Copy, Paste, the arrows

	/** The keys of the view: Delete and Backspace delete, the arrows move (Command keys stay the menus') */
	private static boolean key(KeyEvent e){
		if(view==null||view.ed.pathOf!=null)return false; // (drawing a path: Return and Esc end it)
		if((e.getModifiersEx()&(InputEvent.META_DOWN_MASK|InputEvent.CTRL_DOWN_MASK))!=0)return false;
		boolean option=(e.getModifiersEx()&InputEvent.ALT_DOWN_MASK)!=0;
		switch(e.getKeyCode()){
			case KeyEvent.VK_DELETE: case KeyEvent.VK_BACK_SPACE:
				if(option)return false;
				deleteChosen();
				return true;
			case KeyEvent.VK_LEFT: case KeyEvent.VK_RIGHT: case KeyEvent.VK_UP: case KeyEvent.VK_DOWN:
				nudge(e.getKeyCode(),e.isShiftDown(),option);
				return true;
		}
		return false;
	}

	/**
	 * Edit ▸ Cut, Copy, Paste, Delete (Clear) while the 3D space is edited: the chosen thing's (a text field with the keyboard,
	 * the inspector's, keeps its own). False when they are not the 3D editing's.
	 */
	static boolean menu(String english){
		if(!active())return false;
		java.awt.Component focus=java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		if(focus instanceof javax.swing.text.JTextComponent)return false;
		Runnable r;
		switch(english.trim().toLowerCase(java.util.Locale.ROOT)){
			case "copy": r=()->copyChosen(false); break;
			case "cut": r=()->copyChosen(true); break;
			case "paste": r=Scene3DCardEdit::paste; break;
			case "clear": case "delete": r=Scene3DCardEdit::deleteChosen; break;
			default: return false;
		}
		if(SwingUtilities.isEventDispatchThread())r.run(); else SwingUtilities.invokeLater(r);
		return true;
	}

	/** Deletes the chosen thing (what is in it stays, in its place, as the info window's Delete does): one step to undo */
	static void deleteChosen(){
		ONode3D n=chosen();
		if(n==null||n.part()==null){ java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		AuthoringUndo.Snapshot b=AuthoringUndo.capture();
		Scene3DPart p=n.part();
		removeWithInside(p,n);
		if(p.shape.parent instanceof OCardBase cb)cb.changed=true;
		AuthoringUndo.commit(b);
		view.choose(null);
		GIde.scene3DChanged();
	}

	/**
	 * A node and every node in it, however deep: what a click chooses is the whole house, and Delete takes the house (a
	 * script's delete, and the info window's, take the node alone: what was in it stays in its place)
	 */
	private static void removeWithInside(Scene3DPart p,ONode3D n){
		for(ONode3D c:n.children())removeWithInside(p,c);
		p.removeNode(n);
	}

	/** Copy (cut: and delete) the chosen thing: Paste puts a copy of it in the space edited then, on this card or another */
	static void copyChosen(boolean cut){
		ONode3D n=chosen();
		if(n==null||!(n.scene().parent instanceof OCardBase from)){ java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		OShape holder=OShape.create(from,0,"scene3d");
		Scene3DPart p=new Scene3DPart(holder);
		p.world=true;
		holder.scene3d=p;
		ONode3D c=n.copyTo(p,0);
		c.setWorldPosition(n.worldPosition()); // (taken out of what it was in: where it was in the world)
		c.setWorldRotation(n.worldRotation());
		// (as it was when copied, with its model files, for every stack that runs beside this one)
		String xml=Scene3DPart.xmlOf(p);
		SharedClipboard.scene=new SharedClipboard.Scene(new java.lang.ref.WeakReference<>(from.stack),xml,Scene3DAssets.filesFor(from.stack,xml));
		if(cut)deleteChosen();
	}

	/** Paste: a copy of what was copied, in the space edited, chosen (beside one where it would be on top of it): one step */
	static void paste(){
		Scene3DPart into=world();
		SharedClipboard.Scene copied=SharedClipboard.scene;
		if(into==null||copied==null||!(into.shape.parent instanceof OCardBase on)){ java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		AuthoringUndo.Snapshot b=AuthoringUndo.capture();
		OStack st=on.stack;
		if(st!=null&&st!=copied.stack().get())Scene3DAssets.putFiles(st,copied.files()); // (its model files, into this stack's folder)
		Scene3DPart clip=Scene3DPart.fromXml(copied.xml(),OShape.create(on,0,"scene3d"),true); // (a scene of its own, on no card)
		ONode3D first=null;
		for(ONode3D r:new java.util.ArrayList<>(clip.nodes)){
			if(r.parentNode()!=null)continue;
			String name=Scene3DWorld.freeName(into,r.kind,r.name); // (before the copy is there to take it)
			ONode3D c=r.copyTo(into,0);
			c.name=name;
			float[] at=c.worldPosition();
			while(onTopOfAnother(into,c,at))at[0]+=0.5f;
			c.setWorldPosition(at);
			if(first==null)first=c;
		}
		on.changed=true;
		into.changed();
		AuthoringUndo.commit(b);
		view.choose(first);
		GIde.scene3DChanged();
	}
	private static boolean onTopOfAnother(Scene3DPart p,ONode3D c,float[] at){
		for(ONode3D o:p.nodes){
			if(o==c||o.isOrIsInside(c)||o.kind!=c.kind||o.parentNode()!=null)continue;
			float[] w=o.worldPosition();
			if(Math.abs(w[0]-at[0])<0.01f&&Math.abs(w[1]-at[1])<0.01f&&Math.abs(w[2]-at[2])<0.01f)return true;
		}
		return false;
	}

	/** The arrows in a row are one step to undo (AuthoringUndo's typing in one field): this is their field */
	private static final Object NUDGING=new Object();

	/**
	 * An arrow: the chosen thing 10 cm (Shift: 1 m) along the world's axis nearest to across the view (← →) or into it (↑ ↓);
	 * with Option, ↑ ↓ move it up and down.
	 */
	static void nudge(int code,boolean shift,boolean option){
		ONode3D n=chosen();
		if(n==null){ java.awt.Toolkit.getDefaultToolkit().beep(); return; }
		float step=shift?1f:0.1f;
		float[] move=new float[3];
		if(option&&(code==KeyEvent.VK_UP||code==KeyEvent.VK_DOWN))move[1]=code==KeyEvent.VK_UP?step:-step;
		else{
			Render3DScene.Camera cam=view.camera();
			boolean across=code==KeyEvent.VK_LEFT||code==KeyEvent.VK_RIGHT;
			float[] way=Math3D.rotate(cam.rotation,across?new float[]{1,0,0}:new float[]{0,0,-1});
			if(!across&&Math.abs(way[0])+Math.abs(way[2])<0.05f)way=Math3D.rotate(cam.rotation,new float[]{0,1,0}); // (seen from above)
			int axis=Math.abs(way[0])>=Math.abs(way[2])?0:2;
			float sign=Math.signum(way[axis])*(code==KeyEvent.VK_LEFT||code==KeyEvent.VK_DOWN?-1:1);
			move[axis]=sign*step;
		}
		AuthoringUndo.Snapshot b=AuthoringUndo.capture();
		float[] p=n.worldPosition();
		n.setWorldPosition(new float[]{p[0]+move[0],p[1]+move[1],p[2]+move[2]});
		if(n.part()!=null&&n.part().shape.parent instanceof OCardBase cb)cb.changed=true;
		view.ed.part.changed();
		AuthoringUndo.commitTyping(b,NUDGING);
		view.repaint();
		GIde.scene3DChanged();
	}

	// ------------------------------------------------------------------ Undo and Redo while editing

	/** How the editing was before an Undo or Redo: the space is made again from the step's copy, its nodes new objects */
	record Paused(int ownerId,boolean background,int chosen,java.util.Set<Integer> ids,int mode,boolean through,float[] target,float yaw,float pitch,float distance){}

	/** Before an Undo or Redo: the editing ends for now (null: there was none) */
	static Paused pauseForUndo(){
		if(!active())return null;
		Scene3DEditor ed=view.ed;
		OCardBase o=owner();
		java.util.Set<Integer> ids=new java.util.HashSet<>();
		for(ONode3D n:ed.part.nodes)ids.add(n.id);
		Paused p=new Paused(o==null?-1:o.id,o instanceof OBackground,ed.chosen==null?-1:ed.chosen.id,ids,ed.mode,ed.throughCamera,
			ed.target.clone(),ed.yaw,ed.pitch,ed.distance);
		stop();
		return p;
	}

	/**
	 * After it: the editing again, on the space as it is now, seen as before, the same thing chosen when it is still there, else
	 * one that is there again (Undo of a Delete, Redo of a New Model 3D)
	 */
	static void resumeAfterUndo(Paused p){
		if(p==null)return;
		OCardBase o=owner();
		if(o==null||o.id!=p.ownerId()||(o instanceof OBackground)!=p.background()){ GIde.scene3DClosed(); return; } // (another card)
		ONode3D n=null;
		Scene3DPart in=Scene3DWorld.of(o,false);
		if(in!=null&&p.chosen()>=0)for(ONode3D c:in.nodes)if(c.id==p.chosen()){ n=c; break; }
		if(n==null&&in!=null)for(ONode3D c:in.nodes)if(!p.ids().contains(c.id)&&c.parentNode()==null){ n=c; break; } // (one back again: a deleted one, a Redo's new one)
		start(n);
		if(view==null)return;
		Scene3DEditor ed=view.ed;
		ed.throughCamera=p.through();
		ed.target=p.target(); ed.yaw=p.yaw(); ed.pitch=p.pitch(); ed.distance=p.distance();
		cardsOwn3D(ed.part,ed.throughCamera);
		view.setMode(p.mode());
		view.repaint();
	}
}
