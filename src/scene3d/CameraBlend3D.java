/**
 * {@code tween the camera of this card to "Shop" in 1.5 seconds} (FOLLOW-CAMERA-3D-SPEC-ja.md §3.4): the card's camera is the new
 * one at once, and the picture goes from what it showed to what that camera sees over the tween's time. Only the picture
 * mixes: both cameras go on with what they do (following, moving, a tween of their own). Tweens steps it (its curve, delay,
 * tweenDone, after); the scene mixes it in where it makes the camera it draws from (Scene3DPart.sceneMade), before a
 * timeline's camera, the viewOffset and a shake, so a click, screenLoc3D and ray3D answer for the picture shown.
 * <p>
 * The place goes in a line, the turn the near way round each of its angles (a level camera stays level on the way), the
 * field of view as a number. A perspective and an orthographic camera do not mix: the picture changes at once. Another change
 * on the way, or a change to the camera shown, goes from the picture as the tween starts (held still): to glide the camera
 * shown to a new place, the tween first, then the camera moved.
 */
final class CameraBlend3D {
	private CameraBlend3D(){}

	/** One change of camera: the part whose picture mixes; the camera it comes from, or the picture held still it comes from;
	 *  how far it has gone (0 to 1, past them for overshoot and elastic) */
	static final class Blend {
		final Scene3DPart part;
		final ONode3D was;
		final boolean midway;
		ONode3D from;
		Render3DScene.Camera still;
		volatile double k;
		Blend(Scene3DPart part,ONode3D was,Render3DScene.Camera still,boolean midway){ this.part=part; this.was=was; this.still=still; this.midway=midway; }
	}

	/** The part an object's camera property chooses for: a card's 3D space (the one it shows), a background's when the card shown
	 *  is on it, a scene3D part; null: none of those */
	static Scene3DPart partOf(OObject o){
		if(o instanceof OCard cd)return Scene3DWorld.shown(cd);
		if(o instanceof OBackground bg){
			OStack st=HZ.stack();
			OCard cd=st==null?null:st.curCard;
			return cd!=null&&cd.bg==bg?Scene3DWorld.shown(cd):Scene3DWorld.of(bg,false);
		}
		if(o instanceof OShape s&&s.scene3d!=null)return Scene3DPart.seenIn(s.scene3d);
		return null;
	}

	/**
	 * Before the camera property is set: what the picture comes from. from names the camera it comes from (null: what is shown
	 * now). Null when the object has no 3D whose camera it chooses.
	 */
	static Blend before(OObject o,String from) throws xTalkException {
		Scene3DPart p=partOf(o);
		if(p==null)return null;
		Blend b=new Blend(p,p.camera(),p.picture(),p.blend!=null);
		if(from!=null&&!from.isEmpty()){
			ONode3D f=null;
			for(ONode3D n:p.shownNodes())if(n.kind==ONode3D.CAMERA&&n.name.equalsIgnoreCase(from)){ f=n; break; }
			if(f==null)throw new xTalkException("No such camera: {0}",from);
			b.from=f;
		}
		return b;
	}
	/** The camera property is the new one: the picture starts to go there */
	static void begin(Blend b){
		if(b==null)return;
		if(b.from==null){
			ONode3D now=b.part.camera();
			if(!b.midway&&b.was!=null&&now!=b.was){ b.from=b.was; b.still=null; } // (from another camera: it goes on moving meanwhile)
			else if(b.still==null&&b.was!=null)b.still=pose(b.was);
		}else b.still=null;
		if(b.from==null&&b.still==null)return; // (nothing was shown: the new camera at once)
		b.k=0;
		b.part.blend=b;
		b.part.changedQuietly();
	}
	/** How far it has gone */
	static void at(Blend b,double k){
		if(b==null||b.part.blend!=b||b.k==k)return;
		b.k=k;
		b.part.changedQuietly();
	}
	/** It is over (at its end, stopped, or another set of the camera): the camera's own picture from now */
	static void end(Blend b){
		if(b==null||b.part.blend!=b)return;
		b.part.blend=null;
		b.part.changedQuietly();
	}

	/** The picture's camera c mixed with what the change of camera comes from (the scene, as it makes the camera it draws from) */
	static void mix(Blend b,Render3DScene.Camera c){
		if(b==null)return;
		Render3DScene.Camera f=b.still;
		if(f==null){
			if(b.from==null||b.from.part()==null)return; // (the camera it came from is gone)
			f=pose(b.from);
		}
		if(f.projection!=c.projection)return;
		double k=b.k;
		float[] p=new float[3];
		for(int i=0;i<3;i++)p[i]=(float)(f.position[i]+(c.position[i]-f.position[i])*k);
		c.position=p;
		c.rotation=turn(f.rotation,c.rotation,k);
		c.fieldOfView=(float)Math.max(0.01,Math.min(179.99,f.fieldOfView+(c.fieldOfView-f.fieldOfView)*k));
		c.height=(float)Math.max(1e-4,f.height+(c.height-f.height)*k);
	}
	/** A turn k of the way from a to b: each of its angles the near way round */
	static float[] turn(float[] a,float[] b,double k){
		float[] ea=Math3D.eulerFromQuat(a),eb=Math3D.eulerFromQuat(b);
		float[] e=new float[3];
		for(int i=0;i<3;i++)e[i]=(float)(ea[i]+FollowView3D.wrap(eb[i]-ea[i])*k);
		return Math3D.quatFromEuler(e[0],e[1],e[2]);
	}
	/** Where a camera node draws from */
	static Render3DScene.Camera pose(ONode3D n){
		Render3DScene.Camera c=new Render3DScene.Camera();
		c.position=n.worldPosition(); c.rotation=n.worldRotation();
		c.projection=n.orthographic?Render3DScene.Camera.ORTHOGRAPHIC:Render3DScene.Camera.PERSPECTIVE;
		c.fieldOfView=n.fieldOfView; c.near=n.near; c.far=n.far; c.height=n.orthoHeight;
		return c;
	}

	/** viewOffset (§3.5): the picture moved by x,y,z, turned by degrees x,y,z and widened by the field of view; the camera stays */
	static void offset(ONode3D cam,Render3DScene.Camera c){
		float[] o=cam.viewOffset;
		boolean any=false;
		for(float x:o)any|=x!=0;
		if(!any)return;
		c.position=new float[]{c.position[0]+o[0],c.position[1]+o[1],c.position[2]+o[2]};
		if(o[3]!=0||o[4]!=0||o[5]!=0){
			float[] e=Math3D.eulerFromQuat(c.rotation);
			c.rotation=Math3D.quatFromEuler(e[0]+o[3],e[1]+o[4],e[2]+o[5]);
		}
		if(c.projection==Render3DScene.Camera.PERSPECTIVE)c.fieldOfView=Math.max(1,Math.min(179,c.fieldOfView+o[6]));
	}
}
