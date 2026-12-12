import java.util.EnumMap;

/**
 * A 3D camera moved by a timeline (VR-SPEC-ja.md §8.4): motions of POSITION3D (metres) and TURN3D (heading right of -z and
 * pitch up, degrees) whose target is a camera node of the 3D the card shows (Scene3DPanorama.shown). While a timeline plays
 * they replace where that camera draws from (live), and a VR export samples them at each frame's time (at). The node keeps
 * its own place; scripts and the 3D editor still move it.
 */
final class Camera3DTrack {
	private Camera3DTrack(){}

	static Timeline.Target target(ONode3D camera){ return new Timeline.Target(0,Timeline.NODE3D,camera.id); }

	/** The camera a card's 3D looks through (null: no 3D, or no camera node in it) */
	static ONode3D camera(OCard card){
		Scene3DPart p=Scene3DPanorama.shown(card);
		return p==null?null:p.camera();
	}
	/** The camera node a target names in a card's 3D, or null */
	static ONode3D find(OCard card,Timeline.Target target){
		Scene3DPart p=Scene3DPanorama.shown(card);
		if(p==null||!Timeline.NODE3D.equals(target.type()))return null;
		for(ONode3D n:p.shownNodes())if(n.id==target.id()&&n.kind==ONode3D.CAMERA)return n;
		return null;
	}
	/** Its name for the timeline editor */
	static String name(ONode3D camera){ return camera.name==null||camera.name.isEmpty()?"camera3D "+camera.id:camera.name; }

	/** A camera node's pose as keys take it: x, y, z (m), heading, pitch (degrees) */
	static double[] pose(ONode3D camera){
		float[] p=camera.worldPosition(),f=Math3D.rotate(camera.worldRotation(),new float[]{0,0,-1});
		double pitch=Math.toDegrees(Math.asin(Math.max(-1,Math.min(1,f[1]))));
		return new double[]{p[0],p[1],p[2],-Panorama3D.yawOf(camera.worldRotation()),Math.max(-90,Math.min(90,pitch))};
	}
	/** The turn for a heading (degrees right of looking along -z) and a pitch (degrees up); level, no roll */
	static float[] rotation(double heading,double pitch){
		return Math3D.quatMul(Math3D.quatAxisAngle(0,1,0,(float)-heading),Math3D.quatAxisAngle(1,0,0,(float)pitch));
	}

	/** The values a timeline gives this camera at us (its own card's motions: card 0 in a card timeline, cardId in a stack one) */
	static EnumMap<Timeline.Property,Timeline.Key> at(Show.Def def,int cardId,Timeline.Target camera,long us){
		EnumMap<Timeline.Property,Timeline.Key> out=new EnumMap<>(Timeline.Property.class);
		int want=def.stack()?cardId:0;
		for(Show.Motion m:def.motions()){
			if(m.card()!=want||!m.track().target().equals(camera)||!m.track().property().in3D())continue;
			out.put(m.track().property(),m.track().at(Math.max(0,us)));
		}
		return out;
	}

	/** Puts the values into the camera the renderer draws from; whether anything changed */
	static boolean apply(Render3DScene.Camera c,EnumMap<Timeline.Property,Timeline.Key> values){
		if(values==null)return false;
		boolean changed=false;
		Timeline.Key p=values.get(Timeline.Property.POSITION3D),t=values.get(Timeline.Property.TURN3D);
		if(p!=null){ c.position=new float[]{(float)p.x(),(float)p.y(),(float)p.z()}; changed=true; }
		if(t!=null){ c.rotation=rotation(t.x(),t.y()); changed=true; }
		return changed;
	}

	/**
	 * The card being drawn now when it is not the current card (CardRenderer.world): the card a visual effect goes away from,
	 * drawn each frame of the effect while the current card is already the next one. Its 3D is drawn from where its timeline
	 * left the camera, not from the camera node's own place.
	 */
	private static final ThreadLocal<OCard> DRAWING=new ThreadLocal<>();
	/** Draws with card as the card the camera's timeline values are taken for (null: the current card) */
	static void drawing(OCard card,Runnable draw){
		OCard was=DRAWING.get();
		DRAWING.set(card);
		try{ draw.run(); }finally{ if(was==null)DRAWING.remove(); else DRAWING.set(was); }
	}
	/** The card being drawn when it is not the current card (drawing), or null */
	static OCard drawnCard(){ return DRAWING.get(); }
	/** While a timeline of the card drawn plays: what it gives the camera of the 3D that card shows (null: nothing) */
	static EnumMap<Timeline.Property,Timeline.Key> liveValues(Scene3DPart part,ONode3D camera){
		OStack st=part.stackOf();
		if(st==null||st.animations==null)return null;
		OCard drawn=DRAWING.get();
		OCard card=drawn!=null&&drawn.stack==st?drawn:st.curCard;
		if(card==null)return null;
		EnumMap<Timeline.Property,Timeline.Key> v=st.animations.showValues(card,target(camera));
		return v==null||Scene3DPanorama.shown(card)!=part?null:v;
	}
	/** Where a playing timeline puts the camera the renderer draws from */
	static void live(Scene3DPart part,ONode3D camera,Render3DScene.Camera c){ apply(c,liveValues(part,camera)); }
	/** A number that changes when a playing timeline moves the camera of the card's 3D (the picture's and the frame's key) */
	static int liveKey(Scene3DPart part){
		ONode3D camera=part.camera();
		EnumMap<Timeline.Property,Timeline.Key> v=camera==null?null:liveValues(part,camera);
		int nodes=Node3DTrack.liveKey(part); // (other nodes and the look: MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2)
		return (v==null?0:v.hashCode())*31+nodes;
	}
	static int liveKey(OCard card){
		Scene3DPart part=Scene3DPanorama.shown(card);
		return part==null?0:liveKey(part);
	}
}
