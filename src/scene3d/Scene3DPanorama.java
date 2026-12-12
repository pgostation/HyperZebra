/**
 * 360° pictures of the card's 3D space (VR-SPEC-ja.md §2): {@code export panorama3D to file <path> [at <width>] [stereo]}
 * writes an equirectangular PNG seen from the main camera (Panorama3D); shown() is the 3D the card shows.
 */
final class Scene3DPanorama {
	private Scene3DPanorama(){}

	static final int DEFAULT_WIDTH=2048;
	/** how far apart the eyes of a stereo picture are (m) */
	static final double EYES=0.064;

	/** The 3D the card shows: its own 3D space when it has anything in it, else its (or its background's) first scene3D window */
	static Scene3DPart shown() throws xTalkException {
		OStack st=HZ.stack();
		Scene3DPart p=st==null?null:shown(st.curCard);
		if(p==null)throw new xTalkException("There is no 3D on this card");
		return p;
	}
	/** The 3D a card shows (as shown()), or null */
	static Scene3DPart shown(OCard card){
		if(card==null)return null;
		Scene3DPart w=Scene3DWorld.shown(card);
		if(w!=null&&!w.shownNodes().isEmpty())return w;
		for(OCardBase owner:new OCardBase[]{card,card.bg}){
			java.util.ArrayList<OShape> shapes=owner==null?null:owner.shapeList;
			if(shapes==null)continue; //(a card of a stack closed meanwhile has none: OCardBase.clean)
			//a copy: the EDT asks for every frame (Camera3DTrack.liveKey) while the script thread adds shapes (3D Mix Bug Hunt
			//opened: ConcurrentModificationException), as OCardBase.stacking
			for(Object o:shapes.toArray())if(o instanceof OShape sh&&sh.scene3d!=null)return sh.scene3d;
		}
		return null;
	}

	/** shown(), or null where there is no 3D (VR: the scene a headset shows, WebScene3d) */
	static Scene3DPart shownOrNull(){
		try{ return shown(); }catch(xTalkException e){ return null; }
	}

	/** width x width/2 ARGB of a scene seen all round from its main camera (stereo: width x width, the left eye's above the right's) */
	static int[] picture(Scene3DPart part,int width) throws xTalkException { return picture(part,width,false); }
	static int[] picture(Scene3DPart part,int width,boolean stereo) throws xTalkException {
		int[][] out=new int[1][]; String[] problem=new String[1];
		// (on the thread the card is drawn on: a renderer is used from one thread at a time)
		Host.get().runOnEDT(()->{
			Renderer3D r=Scene3DPart.renderer();
			if(r==null){ problem[0]=String.valueOf(Renderer3D.gpuUnavailableReason()); return; }
			try{ out[0]=stereo?Panorama3D.renderStereo(r,part.scene(),width,EYES):Panorama3D.render(r,part.scene(),width); }
			catch(RuntimeException e){ problem[0]=String.valueOf(e.getMessage()); }
		});
		if(out[0]==null)throw new xTalkException("Nothing here can draw 3D: {0}",problem[0]);
		return out[0];
	}
	static int widthOf(int asked){ return Math.max(Panorama3D.MIN_WIDTH,Math.min(Panorama3D.MAX_WIDTH,asked&~3)); }

	/** the PNG of the picture */
	static byte[] png(Scene3DPart part,int width) throws xTalkException { return png(part,width,false); }
	static byte[] png(Scene3DPart part,int width,boolean stereo) throws xTalkException {
		int w=widthOf(width);
		return HzPng.encode(new HzImage(w,stereo?w:w/2,picture(part,w,stereo)));
	}
}
