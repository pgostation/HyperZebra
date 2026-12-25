/**
 * Editing a 3D scene on screen (3D-BASIC-SPEC-ja.md §10, 0.2; over the card window 0.5): the scene seen through an editor's
 * own camera, which orbits, pans and zooms without touching the scene, with handles to move, turn and size the chosen thing.
 * No Swing here: the desktop's 3D Scene Info and card window ({@link Scene3DEditView}) and the browser player's card window
 * (Scene3DCardEditCore) both drive it, each drawing what {@link #draw} paints with its own {@link Painter}.
 * <ul>
 * <li>Click a model to choose it (any model: also one that cannot be clicked in browse); cameras and lights show as marks to
 * click. Clicking nothing chooses the scene.</li>
 * <li>Move (W): drag an arrow to move along that axis, the square in the middle to move over the floor's plane.
 * Turn (E): drag a ring to turn about that axis. Size (R): drag an axis's box to size along it, the middle one for all.
 * Shift snaps: 0.1 m, 15°, 0.1.</li>
 * <li>Right drag or Option drag orbits, Shift with it pans, the wheel zooms; F frames the chosen thing. Seeing through the
 * scene's camera, each of them first takes the editor's own camera from where that one is.</li>
 * <li>A camera that follows (chosen, or the card's with the scene chosen; FOLLOW-CAMERA-3D-SPEC-ja.md §9): the point it looks
 * at when it has come to rest, the arm from there to where it stands then, and its followBounds box, whose faces have
 * handles to drag (an open side's, hollow, gives it an edge there; none along an axis open both ways). Shift snaps 0.1 m.</li>
 * <li>Drawing a path ({@link #startPath}: a road's, a fence's…, 3D-MODELER-SPEC-ja.md §6.1): each click on the ground adds a
 * point; a click on the last point, Return or Esc ends it. The path is the model's path3D, its points laid on the ground.</li>
 * </ul>
 */
final class Scene3DEditor {
	static final int MOVE=0,TURN=1,SIZE=2;

	/** What a host draws with: view pixels, ARGB colours */
	interface Painter {
		void color(int argb);
		/** Line width; dashed for the chosen model's box */
		void stroke(float width,boolean dashed);
		void line(int x1,int y1,int x2,int y2);
		void rect(int x,int y,int w,int h);
		void fillRect(int x,int y,int w,int h);
		void oval(int x,int y,int w,int h);
		void fillPolygon(int[] xs,int[] ys);
		void text(String s,int x,int y,float size);
		int textWidth(String s,float size);
		int textHeight(float size);
	}

	final Scene3DPart part;
	/** What is chosen: a node, or null (the scene) */
	ONode3D chosen;
	int mode=MOVE;
	/** The view's size in pixels (the host sets it) */
	int width=480,height=360;
	/** Told when the user chooses something (null: the scene) */
	java.util.function.Consumer<ONode3D> onChoose;
	/** Told when a drag changed the chosen node (at the release) */
	Runnable onChanged;
	/** Told when the mode changes (the buttons that show it) */
	Runnable onMode;
	/** Asks the host to draw the view again */
	Runnable repaint=()->{};
	/** Over the card window: the sky stays see-through, so the card shows */
	boolean overCard;
	/** Told at Esc (the card window's editing ends) */
	Runnable onClose;
	/** Told at a double click on a node (its info) */
	java.util.function.Consumer<ONode3D> onOpen;

	// the editor's camera: an orbit about target
	float[] target={0,0.5f,0};
	float yaw=0,pitch=15,distance=6;
	private final Render3DScene.Camera cam=new Render3DScene.Camera();

	/** Seeing through the scene's camera (what the card shows) instead of the editor's; orbiting, F and the wheel turn it off */
	boolean throughCamera;
	/** Told when the camera view turned off (orbiting, F, the wheel) or on again (View Through Card Camera) */
	Runnable onThroughCamera;
	/** Told when a drag of a handle or a path's drawing begins (the host keeps what was before it: one step to undo) */
	Runnable onBeginChange;

	Scene3DEditor(Scene3DPart part){
		this.part=part;
		// start where the scene's camera looks from
		ONode3D c=part.camera();
		if(c!=null)orbitFrom(c.position,c.rotation);
	}

	/** The editor's orbit put where a camera at pos, turned rot, is: what it looks at along its view, as far as it is */
	private void orbitFrom(float[] pos,float[] rot){
		float[] f=Math3D.rotate(rot,new float[]{0,0,-1});
		float d=Math.max(1,(float)Math.sqrt(pos[0]*pos[0]+pos[1]*pos[1]+pos[2]*pos[2]));
		float t=Math.max(1,-(pos[0]*f[0]+pos[1]*f[1]+pos[2]*f[2]));
		target=new float[]{pos[0]+f[0]*t,pos[1]+f[1]*t,pos[2]+f[2]*t};
		distance=t;
		yaw=(float)Math.toDegrees(Math.atan2(-f[0],-f[2]));
		pitch=(float)Math.toDegrees(Math.asin(Math.max(-1,Math.min(1,-f[1]))));
		if(d<0.01f)distance=6;
	}

	/**
	 * From the scene's camera to the editor's own, which starts where that camera is (the view does not jump): orbiting, F and
	 * the wheel move the editor's camera, and while the view was the scene's they changed nothing to be seen (F, the wheel).
	 */
	void leaveCameraView(){
		if(!throughCamera)return;
		Render3DScene.Camera c=camera();
		orbitFrom(c.position.clone(),c.rotation.clone());
		throughCamera=false;
		if(onThroughCamera!=null)onThroughCamera.run();
	}

	/**
	 * Objects ▸ View Through Card Camera: on, back to what the card shows (after orbiting, F or the wheel); off, the editor's
	 * own camera from there. The scene's camera is not moved either way.
	 */
	void setCameraView(boolean on){
		if(on==throughCamera)return;
		if(on){ throughCamera=true; if(onThroughCamera!=null)onThroughCamera.run(); }
		else leaveCameraView();
		repaint.run();
	}

	void setMode(int m){ mode=m; if(onMode!=null)onMode.run(); repaint.run(); }
	void choose(ONode3D n){ chosen=n; repaint.run(); }

	/** A key: W/E/R the mode, F frames, Esc ends; true when it was one */
	boolean key(char c,boolean escape){
		if(pathOf!=null&&(escape||c=='\n'||c=='\r')){ endPath(); return true; }
		if(escape){ if(onClose!=null)onClose.run(); return true; }
		switch(Character.toLowerCase(c)){
			case 'w': setMode(MOVE); return true;
			case 'e': setMode(TURN); return true;
			case 'r': setMode(SIZE); return true;
			case 'f': frameChosen(); return true;
		}
		return false;
	}
	/** The wheel: closer or further (the editor's camera: the scene's is left as it is) */
	void wheel(double rotation){
		leaveCameraView();
		distance=(float)Math.max(0.2,Math.min(10000,distance*Math.pow(1.1,rotation)));
		repaint.run();
	}

	/** The editor's camera looks at the chosen thing (or the middle) */
	void frameChosen(){
		leaveCameraView();
		if(chosen!=null){
			target=chosen.worldPosition();
			Render3DScene.Mesh m=chosen.mesh();
			if(m!=null){
				float[] b=m.bounds();
				float s=Math.max(chosen.scale[0],Math.max(chosen.scale[1],chosen.scale[2]));
				float r=(float)Math.sqrt((b[3]-b[0])*(b[3]-b[0])+(b[4]-b[1])*(b[4]-b[1])+(b[5]-b[2])*(b[5]-b[2]))/2*s;
				distance=Math.max(1,r*3);
			}
		}else{ target=new float[]{0,0.5f,0}; distance=6; }
		repaint.run();
	}

	Render3DScene.Camera camera(){
		ONode3D sc=throughCamera?part.camera():null;
		if(sc!=null){
			cam.position=sc.worldPosition(); cam.rotation=sc.worldRotation();
			cam.projection=sc.orthographic?Render3DScene.Camera.ORTHOGRAPHIC:Render3DScene.Camera.PERSPECTIVE;
			cam.fieldOfView=sc.fieldOfView; cam.near=sc.near; cam.far=sc.far; cam.height=sc.orthoHeight;
			return cam;
		}
		if(throughCamera){ // (no camera node: the scene's default view)
			Render3DScene.Camera d=part.scene().camera;
			cam.position=d.position.clone(); cam.rotation=d.rotation.clone(); cam.projection=d.projection;
			cam.fieldOfView=d.fieldOfView; cam.near=d.near; cam.far=d.far; cam.height=d.height;
			return cam;
		}
		double y=Math.toRadians(yaw),p=Math.toRadians(pitch);
		cam.position=new float[]{(float)(target[0]+distance*Math.cos(p)*Math.sin(y)),(float)(target[1]+distance*Math.sin(p)),(float)(target[2]+distance*Math.cos(p)*Math.cos(y))};
		cam.rotation=Math3D.quatLookAt(cam.position,target);
		cam.fieldOfView=50; cam.near=Math.max(0.01f,distance/1000); cam.far=Math.max(1000,distance*100);
		cam.projection=Render3DScene.Camera.PERSPECTIVE;
		return cam;
	}

	// ================================================================== drawing

	/** The scene through the editor's camera into px (w x h); false when nothing can draw it */
	boolean render(int w,int h,int[] px){
		Render3DScene scene=part.scene();
		Render3DScene.Camera kept=new Render3DScene.Camera();
		copy(scene.camera,kept);
		copy(camera(),scene.camera);
		boolean wasTransparent=(scene.background>>>24)==0;
		int background=scene.background;
		if(wasTransparent&&!overCard)scene.background=0xff3a3f47; // (a transparent scene: shown on a grey here; over the card: the card)
		Renderer3D r=Scene3DPart.renderer();
		boolean ok=false;
		try{ if(r!=null){ r.render(scene,w,h,px); ok=true; } }
		catch(RuntimeException e){ ok=false; }
		finally{ copy(kept,scene.camera); scene.background=background; }
		return ok;
	}
	private static void copy(Render3DScene.Camera a,Render3DScene.Camera b){
		b.position=a.position.clone(); b.rotation=a.rotation.clone(); b.projection=a.projection; b.fieldOfView=a.fieldOfView;
		b.near=a.near; b.far=a.far; b.height=a.height;
	}

	/** The marks, handles and hint over the picture */
	void draw(Painter g){
		camera();
		if(overCard){ g.color(0xc8ffa028); g.stroke(3,false); g.rect(1,1,width-3,height-3); }
		if(!overCard||!throughCamera)drawGrid(g);
		drawMarks(g);
		if(pathOf!=null){
			g.color(0xffffc020); g.stroke(3,false);
			for(int i=1;i<pathPoints.size();i++)line(g,pathPoints.get(i-1),pathPoints.get(i));
			for(float[] p:pathPoints){ float[] s=screen(p[0],p[1],p[2]); if(s!=null)g.fillRect(Math.round(s[0])-4,Math.round(s[1])-4,8,8); }
			String hint=International.t("Click the ground to add points · the last point again, Return or Esc: done");
			g.color(0x96000000); g.fillRect(4,4,g.textWidth(hint,12)+8,g.textHeight(12)+6); g.color(0xffffffff);
			g.text(hint,8,4+g.textHeight(12),12);
		}
		else{
			drawFollow(g);
			if(chosen!=null){ drawBox(g,chosen); drawHandles(g); }
		}
		String hint=throughCamera&&part.camera()!=null?International.t("Through the scene's camera: what the card shows")
			:International.t("Right-drag: orbit   Shift: pan   Wheel: zoom   W/E/R: move/turn/size   F: frame");
		if(overCard){
			hint=onOpen!=null?International.t("3D: W/E/R move/turn/size · Option-drag: view (with Shift: pan) · wheel: closer · F: frame · double-click: info · Esc: done")
				:International.t("3D: W/E/R move/turn/size · Option-drag: view (with Shift: pan) · wheel: closer · F: frame · Esc: done");
			// as many lines as the card needs, broken between the keys (a 400 px card cut it before "Esc: done")
			java.util.List<String> lines=hintLines(g,hint,11,width-24);
			int lh=g.textHeight(11)+2,w=0;
			for(String l:lines)w=Math.max(w,g.textWidth(l,11));
			g.color(0x96000000); g.fillRect(4,height-8-g.textHeight(11)-1-(lines.size()-1)*lh,w+8,g.textHeight(11)+4+(lines.size()-1)*lh);
			g.color(0xe6ffffff);
			for(int i=0;i<lines.size();i++)g.text(lines.get(i),8,height-8-(lines.size()-1-i)*lh,11);
			return;
		}
		g.color(0xaaffffff);
		g.text(hint,8,height-8,11);
	}
	/** A hint's keys as lines no wider than {@code most}, broken where its " · " or " / " separate them */
	static java.util.List<String> hintLines(Painter g,String hint,float size,int most){
		java.util.List<String> lines=new java.util.ArrayList<>();
		String sep=hint.contains(" · ")?" · ":" / ";
		java.util.List<String> pieces=new java.util.ArrayList<>();
		for(int from=0;;){ // (no regular expression: the browser's core draws this too)
			int at=hint.indexOf(sep,from);
			pieces.add(hint.substring(from,at<0?hint.length():at));
			if(at<0)break;
			from=at+sep.length();
		}
		String line="";
		for(String piece:pieces){
			String with=line.isEmpty()?piece:line+sep+piece;
			if(!line.isEmpty()&&g.textWidth(with,size)>most){ lines.add(line); line=piece; }
			else line=with;
		}
		if(!line.isEmpty())lines.add(line);
		return lines;
	}

	/** A world point on screen (view pixels), or null behind the camera */
	float[] screen(float x,float y,float z){ return Pick3D.project(cam,x,y,z,Math.max(1,width),Math.max(1,height)); }

	private void line(Painter g,float[] a,float[] b){
		float[] p=screen(a[0],a[1],a[2]),q=screen(b[0],b[1],b[2]);
		if(p!=null&&q!=null)g.line(Math.round(p[0]),Math.round(p[1]),Math.round(q[0]),Math.round(q[1]));
	}

	/** The floor's grid, 1 m apart over 10 m (faint) */
	private void drawGrid(Painter g){
		g.stroke(1,false);
		for(int i=-5;i<=5;i++){
			g.color(i==0?0x46ffffff:0x1cffffff);
			line(g,new float[]{i,0,-5},new float[]{i,0,5});
			line(g,new float[]{-5,0,i},new float[]{5,0,i});
		}
	}

	/** The camera the card looks through (a background's space: as the current card sees it), or null */
	private ONode3D cardCamera(){ Scene3DPart seen=Scene3DPart.seenIn(part); return seen!=null?seen.camera():null; }

	/** Cameras, lights and emitters as marks with their names; the card's camera says so */
	private void drawMarks(Painter g){
		for(ONode3D n:part.nodes){
			if(n.kind==ONode3D.MODEL)continue;
			float[] wp=n.worldPosition();
			float[] p=screen(wp[0],wp[1],wp[2]);
			if(p==null)continue;
			int x=Math.round(p[0]),y=Math.round(p[1]);
			int c=n.kind==ONode3D.CAMERA?0xff78c8ff:n.kind==ONode3D.EMITTER?0xffff9a3c:0xffffdc5a;
			g.color(n==chosen?0xffffffff:c);
			g.stroke(n==chosen?2.5f:1.5f,false);
			if(n.kind==ONode3D.CAMERA){ g.rect(x-7,y-5,14,10); g.line(x+7,y,x+11,y-4); g.line(x+7,y,x+11,y+4); }
			else if(n.kind==ONode3D.EMITTER){ // (an emitter3D: a diamond with sparks)
				g.line(x,y-7,x+7,y); g.line(x+7,y,x,y+7); g.line(x,y+7,x-7,y); g.line(x-7,y,x,y-7);
				for(int k=0;k<4;k++){ double a=k*Math.PI/2+Math.PI/4; g.line((int)(x+Math.cos(a)*7),(int)(y+Math.sin(a)*7),(int)(x+Math.cos(a)*10),(int)(y+Math.sin(a)*10)); }
			}
			else{ g.oval(x-6,y-6,12,12); for(int k=0;k<8;k++){ double a=k*Math.PI/4; g.line((int)(x+Math.cos(a)*8),(int)(y+Math.sin(a)*8),(int)(x+Math.cos(a)*11),(int)(y+Math.sin(a)*11)); } }
			float[] d=Math3D.rotate(n.worldRotation(),new float[]{0,0,-1});
			float len=Math.max(0.3f,distance*0.08f);
			line(g,wp,new float[]{wp[0]+d[0]*len,wp[1]+d[1]*len,wp[2]+d[2]*len});
			g.text(n==cardCamera()?n.name+" · "+International.t("the card's camera"):n.name,x+12,y+14,11);
		}
	}

	/** The chosen model's box */
	private void drawBox(Painter g,ONode3D n){
		Render3DScene.Mesh m=n.mesh();
		if(m==null)return;
		float[] b=m.bounds(),w=n.world();
		float[][] c=new float[8][];
		for(int i=0;i<8;i++)c[i]=Math3D.transformPoint(w,(i&1)==0?b[0]:b[3],(i&2)==0?b[1]:b[4],(i&4)==0?b[2]:b[5]);
		g.color(0x96ffffff);
		g.stroke(1,true);
		int[][] edges={{0,1},{2,3},{4,5},{6,7},{0,2},{1,3},{4,6},{5,7},{0,4},{1,5},{2,6},{3,7}};
		for(int[] e:edges)line(g,c[e[0]],c[e[1]]);
	}

	// ================================================================== a camera that follows (FOLLOW-CAMERA-3D-SPEC-ja.md §9)

	private static final int FOLLOW_COLOUR=0xffff7ad8;
	/** The handles of followBounds' faces: FACE + axis * 2 + (0 the low side, 1 the high) */
	private static final int FACE=10;

	/** The camera whose guides are drawn: the chosen one when it follows, the card's when the scene is chosen; else null */
	ONode3D guided(){
		ONode3D c=chosen!=null?chosen:part.camera();
		return c!=null&&c.kind==ONode3D.CAMERA&&!c.followTarget.isEmpty()?c:null;
	}

	/** Its followBounds as drawn: an open side a little beyond the point it looks at (both open: at it, flat) */
	private static float[] boundsDrawn(float[] b,double[] look){
		float[] d=new float[6];
		for(int a=0;a<3;a++){
			float lo=b[a],hi=b[a+3],at=(float)look[a];
			if(!Float.isNaN(lo)&&!Float.isNaN(hi)&&lo>hi){ float t=lo; lo=hi; hi=t; }
			d[a]=!Float.isNaN(lo)?lo:Float.isNaN(hi)?at:Math.min(at,hi)-2;
			d[a+3]=!Float.isNaN(hi)?hi:Float.isNaN(lo)?at:Math.max(at,lo)+2;
		}
		return d;
	}
	/** Whether a followBounds face is open (no edge that way) */
	private static boolean open(float[] b,int a,int side){ return Float.isNaN(b[a+3*side]); } // (both set when they are the other way round)
	/** Open both ways along an axis: drawn flat at the point it looks at, with no handles (they would be on that point) */
	private static boolean flat(float[] b,int a){ return open(b,a,0)&&open(b,a,1); }
	/** The middle of a face of the drawn box */
	private static float[] faceMiddle(float[] d,int a,int side){
		float[] m={(d[0]+d[3])/2,(d[1]+d[4])/2,(d[2]+d[5])/2};
		m[a]=d[a+3*side];
		return m;
	}

	private void drawFollow(Painter g){
		ONode3D cam=guided();
		if(cam==null)return;
		double[] at=new double[3];
		FollowView3D v=Follow3D.resting(cam,at);
		if(v==null)return;
		camera();
		float[] t={(float)at[0],(float)at[1],(float)at[2]},look={(float)v.look[0],(float)v.look[1],(float)v.look[2]};
		double[] p=v.position();
		float[] stand={(float)p[0],(float)p[1],(float)p[2]};
		g.color(0x96ff7ad8); g.stroke(1,false);
		line(g,t,look); // (followOffset)
		g.color(FOLLOW_COLOUR); g.stroke(1.5f,true);
		line(g,look,stand); // the arm
		float[] s=screen(look[0],look[1],look[2]);
		if(s!=null){ // the point it looks at: a cross in a ring
			int x=Math.round(s[0]),y=Math.round(s[1]);
			g.stroke(2,false); g.oval(x-6,y-6,12,12); g.line(x-9,y,x+9,y); g.line(x,y-9,x,y+9);
		}
		float[] e=screen(stand[0],stand[1],stand[2]);
		if(e!=null){ g.stroke(1.5f,false); g.oval(Math.round(e[0])-4,Math.round(e[1])-4,8,8); }
		if(cam.followBounds==null)return;
		float[] b=cam.followBounds,d=boundsDrawn(b,v.look);
		float[][] c=new float[8][];
		for(int i=0;i<8;i++)c[i]=new float[]{d[(i&1)==0?0:3],d[(i&2)==0?1:4],d[(i&4)==0?2:5]};
		int[][] edges={{0,1},{2,3},{4,5},{6,7},{0,2},{1,3},{4,6},{5,7},{0,4},{1,5},{2,6},{3,7}};
		for(int[] ed:edges){
			// an edge on an open face is dashed: nothing stops the point there
			boolean onOpen=false;
			for(int a=0;a<3;a++)for(int side=0;side<2;side++){
				float f=d[a+3*side];
				if(c[ed[0]][a]==f&&c[ed[1]][a]==f&&open(b,a,side)&&d[a]!=d[a+3])onOpen=true;
			}
			g.color(onOpen?0x78ff7ad8:0xc8ff7ad8); g.stroke(onOpen?1:1.5f,onOpen);
			line(g,c[ed[0]],c[ed[1]]);
		}
		for(int a=0;a<3;a++)for(int side=0;side<2;side++){
			if(flat(b,a))continue;
			float[] m=faceMiddle(d,a,side);
			float[] q=screen(m[0],m[1],m[2]);
			if(q==null)continue;
			int h=FACE+a*2+side;
			g.color(hot==h?0xffffffff:FOLLOW_COLOUR); g.stroke(hot==h?2.5f:1.5f,false);
			if(open(b,a,side))g.rect(Math.round(q[0])-4,Math.round(q[1])-4,8,8);
			else g.fillRect(Math.round(q[0])-4,Math.round(q[1])-4,9,9);
		}
	}

	/** The followBounds face handle at a view point (FACE…), or -1 */
	private int faceAt(int x,int y){
		ONode3D cam=guided();
		if(cam==null||cam.followBounds==null)return -1;
		FollowView3D v=Follow3D.resting(cam,null);
		if(v==null)return -1;
		camera();
		float[] b=cam.followBounds,d=boundsDrawn(b,v.look);
		int best=-1; double bestD=7;
		for(int a=0;a<3;a++)for(int side=0;side<2;side++){
			if(flat(b,a))continue;
			float[] m=faceMiddle(d,a,side);
			float[] q=screen(m[0],m[1],m[2]);
			if(q==null)continue;
			double dd=Math.hypot(q[0]-x,q[1]-y);
			if(dd<bestD){ bestD=dd; best=FACE+a*2+side; }
		}
		return best;
	}

	// a face being dragged: its camera, its followBounds before, the face's middle and value then
	private ONode3D faceCam;
	private float[] faceBounds,faceFrom;
	private float faceValue;

	private void startFace(int h){
		faceCam=guided();
		FollowView3D v=Follow3D.resting(faceCam,null);
		faceBounds=faceCam.followBounds.clone();
		float[] d=boundsDrawn(faceBounds,v!=null?v.look:new double[3]);
		int a=(h-FACE)/2,side=(h-FACE)%2;
		faceFrom=faceMiddle(d,a,side);
		faceValue=d[a+3*side];
		startAlong=alongLine(faceFrom,AXES[a],startX,startY);
	}
	private void dragFace(int x,int y,boolean shift){
		int a=(dragging-FACE)/2,side=(dragging-FACE)%2;
		float value=faceValue+alongLine(faceFrom,AXES[a],x,y)-startAlong;
		if(shift)value=Math.round(value*10)/10f;
		float[] b=faceBounds.clone();
		// (the low side's value is in the first three, unless the author wrote them the other way round)
		boolean swapped=!Float.isNaN(b[a])&&!Float.isNaN(b[a+3])&&b[a]>b[a+3];
		b[a+3*(side^(swapped?1:0))]=value;
		try{ if(faceCam.setProperty("followbounds",ONode3D.boundsText(b)))changed=true; }catch(xTalkException e){}
		repaint.run();
	}

	// ================================================================== handles

	private static final float[][] AXES={{1,0,0},{0,1,0},{0,0,1}};
	private static final int[] AXIS_COLOURS={0xffeb4646,0xff5ad25a,0xff508cff};
	/** The handle under the pointer or being dragged: 0-2 an axis, 3 the middle, -1 none */
	private int hot=-1;

	/** The handles' length in the world: about a sixth of the view at the chosen node's distance */
	float handleLength(){
		if(chosen==null)return 1;
		camera();
		float[] at=chosen.worldPosition();
		float dx=at[0]-cam.position[0],dy=at[1]-cam.position[1],dz=at[2]-cam.position[2];
		return (float)Math.max(0.05,Math.sqrt(dx*dx+dy*dy+dz*dz)*0.18);
	}
	private float[] axisEnd(int a,float len){
		float[] o=chosen.worldPosition(),d=axisDir(a);
		return new float[]{o[0]+d[0]*len,o[1]+d[1]*len,o[2]+d[2]*len};
	}
	/**
	 * A handle's direction in the world: the world's axes to move and turn; the chosen node's own to size, as its scale is
	 * along them (a box turned 90° grew in depth when its red handle, drawn along the world's X, was pulled)
	 */
	private float[] axisDir(int a){
		if(mode!=SIZE||chosen==null)return AXES[a];
		return Math3D.rotate(dragging>=0&&startRot!=null?startRot:chosen.worldRotation(),AXES[a]);
	}
	/** A ring about an axis, as world points */
	private float[][] ring(int a,float r){
		float[][] pts=new float[49][];
		float[] o=chosen.worldPosition();
		for(int i=0;i<=48;i++){
			double t=i*Math.PI*2/48;
			float c=(float)(Math.cos(t)*r),s=(float)(Math.sin(t)*r);
			pts[i]=a==0?new float[]{o[0],o[1]+c,o[2]+s}:a==1?new float[]{o[0]+c,o[1],o[2]+s}:new float[]{o[0]+c,o[1]+s,o[2]};
		}
		return pts;
	}

	private void drawHandles(Painter g){
		camera();
		float len=handleLength();
		float[] wp=chosen.worldPosition();
		float[] o=screen(wp[0],wp[1],wp[2]);
		if(o==null)return;
		for(int a=0;a<3;a++){
			g.color(hot==a?0xffffffff:AXIS_COLOURS[a]);
			g.stroke(hot==a?3.5f:2.2f,false);
			if(mode==TURN){
				float[][] pts=ring(a,len*0.8f);
				for(int i=0;i<48;i++)line(g,pts[i],pts[i+1]);
				continue;
			}
			float[] end=axisEnd(a,len);
			float[] e=screen(end[0],end[1],end[2]);
			if(e==null)continue;
			g.line(Math.round(o[0]),Math.round(o[1]),Math.round(e[0]),Math.round(e[1]));
			if(mode==MOVE){ // an arrow head
				double ang=Math.atan2(e[1]-o[1],e[0]-o[0]);
				int[] xs={Math.round(e[0]),(int)Math.round(e[0]-Math.cos(ang-0.4)*11),(int)Math.round(e[0]-Math.cos(ang+0.4)*11)};
				int[] ys={Math.round(e[1]),(int)Math.round(e[1]-Math.sin(ang-0.4)*11),(int)Math.round(e[1]-Math.sin(ang+0.4)*11)};
				g.fillPolygon(xs,ys);
			}else g.fillRect(Math.round(e[0])-5,Math.round(e[1])-5,10,10);
		}
		if(mode!=TURN){
			g.color(hot==3?0xffffffff:0xffffe678);
			g.stroke(2,false);
			g.rect(Math.round(o[0])-6,Math.round(o[1])-6,12,12);
		}
	}

	/** Which handle is at a view point (-1: none) */
	int handleAt(int x,int y){
		int face=faceAt(x,y);
		if(face>=0)return face;
		if(chosen==null)return -1;
		camera();
		float len=handleLength();
		float[] wp=chosen.worldPosition();
		float[] o=screen(wp[0],wp[1],wp[2]);
		if(o==null)return -1;
		if(mode!=TURN&&Math.abs(x-o[0])<=8&&Math.abs(y-o[1])<=8)return 3;
		int best=-1;double bestD=7;
		for(int a=0;a<3;a++){
			if(mode==TURN){
				float[][] pts=ring(a,len*0.8f);
				for(int i=0;i<48;i++){
					float[] p=screen(pts[i][0],pts[i][1],pts[i][2]),q=screen(pts[i+1][0],pts[i+1][1],pts[i+1][2]);
					if(p==null||q==null)continue;
					double d=segment(x,y,p,q);
					if(d<bestD){ bestD=d; best=a; }
				}
			}else{
				float[] e=axisEnd(a,len);
				float[] q=screen(e[0],e[1],e[2]);
				if(q==null)continue;
				double d=segment(x,y,o,q);
				if(d<bestD){ bestD=d; best=a; }
			}
		}
		return best;
	}
	private static double segment(double x,double y,float[] p,float[] q){
		double dx=q[0]-p[0],dy=q[1]-p[1],l=dx*dx+dy*dy;
		double t=l==0?0:Math.max(0,Math.min(1,((x-p[0])*dx+(y-p[1])*dy)/l));
		double cx=p[0]+t*dx-x,cy=p[1]+t*dy-y;
		return Math.sqrt(cx*cx+cy*cy);
	}

	// ================================================================== the pointer

	private int dragging=-1; // the handle, or 4 orbiting, 5 panning, FACE… a followBounds face
	private int lastX,lastY,startX,startY;
	private float[] startPos,startRot,startScale;
	private float startAlong;
	private boolean changed;

	void hover(int x,int y){
		if(dragging>=0)return;
		int h=handleAt(x,y);
		if(h!=hot){ hot=h; repaint.run(); }
	}

	// ================================================================== drawing a path on the ground

	/** The model whose path is being drawn, or null; the world points clicked so far */
	ONode3D pathOf;
	private final java.util.List<float[]> pathPoints=new java.util.ArrayList<>();

	/** Starts drawing a path for a model (a road, rail, fence, wall or river preset) */
	void startPath(ONode3D n){
		pathOf=n; pathPoints.clear(); chosen=n; hot=-1; dragging=-1;
		if(onBeginChange!=null)onBeginChange.run();
		repaint.run();
	}
	/** Ends it (the path stays as drawn; one point is not a path) */
	void endPath(){
		pathOf=null; pathPoints.clear();
		if(onChanged!=null)onChanged.run();
		repaint.run();
	}
	/** A click while drawing: a point on what is under it (not the path's own model), else on the ground plane y = 0 */
	private void pathClick(int x,int y){
		camera();
		Pick3D.Ray ray=Pick3D.rayThrough(cam,x+0.5f,y+0.5f,Math.max(1,width),Math.max(1,height));
		if(!pathPoints.isEmpty()){
			float[] last=pathPoints.get(pathPoints.size()-1);
			float[] s=screen(last[0],last[1],last[2]);
			if(s!=null&&Math.abs(s[0]-x)<=6&&Math.abs(s[1]-y)<=6){ endPath(); return; }
		}
		Render3DScene scene=part.scene();
		ONode3D own=pathOf;
		Pick3D.Hit hit=Pick3D.cast(scene,ray,nd->nd!=own.renderNode);
		float[] at=hit!=null?new float[]{hit.x,hit.y,hit.z}:onPlane(x,y,0);
		if(at==null)return;
		pathPoints.add(at);
		if(pathPoints.size()>=2){
			float[] inv=Math3D.invert(pathOf.world());
			if(inv==null)return;
			StringBuilder b=new StringBuilder();
			for(float[] p:pathPoints){
				float[] l=Math3D.transformPoint(inv,p[0],p[1],p[2]);
				if(b.length()>0)b.append('\n');
				b.append(ONode3D.nums(l[0],l[2])); // (x,z: laid on the ground)
			}
			set("path3d",b.toString());
		}
		repaint.run();
	}

	void press(int x,int y,boolean orbit,boolean shift){
		lastX=startX=x; lastY=startY=y; changed=false;
		if(pathOf!=null&&!orbit){ pathClick(x,y); return; }
		if(orbit){
			leaveCameraView();
			dragging=shift?5:4; return;
		}
		int h=handleAt(x,y);
		if(h>=FACE){
			if(onBeginChange!=null)onBeginChange.run();
			dragging=h; hot=h;
			startFace(h);
			return;
		}
		if(h>=0){
			if(onBeginChange!=null)onBeginChange.run();
			dragging=h; hot=h;
			startPos=chosen.worldPosition(); startRot=chosen.worldRotation(); startScale=chosen.scale.clone();
			startAlong=h<3?along(h,x,y):0;
			return;
		}
		// choose: a mark of a camera or light, else the nearest model under the point
		ONode3D pick=null;
		camera();
		for(ONode3D n:part.nodes){
			if(n.kind==ONode3D.MODEL)continue;
			float[] wp=n.worldPosition();
			float[] p=screen(wp[0],wp[1],wp[2]);
			if(p!=null&&Math.abs(p[0]-x)<=10&&Math.abs(p[1]-y)<=10)pick=n;
		}
		if(pick==null){
			Render3DScene scene=part.scene();
			Pick3D.Hit hit=Pick3D.cast(scene,Pick3D.rayThrough(cam,x+0.5f,y+0.5f,Math.max(1,width),Math.max(1,height)),null);
			pick=clicked(part.nodeOf(hit),chosen);
		}
		chosen=pick;
		hot=-1;
		dragging=-1;
		if(onChoose!=null)onChoose.accept(pick);
		repaint.run();
	}

	/**
	 * What a click on a model chooses (the model the ray hit): the outermost model it is placed in, the whole house and not
	 * its "2nd floor" or a wall, which moved off on its own; a click again on what is chosen, one model further in toward the
	 * one hit; with a model inside chosen, a click on another one at that level (beside it in the same model) that one.
	 * (Not out of a camera or light: a model held by one, a weapon on a camera, is chosen up to it.)
	 */
	static ONode3D clicked(ONode3D hit,ONode3D chosen){
		if(hit==null)return null;
		java.util.ArrayList<ONode3D> path=new java.util.ArrayList<>();
		for(ONode3D q=hit;q!=null&&q.kind==ONode3D.MODEL&&path.size()<64;q=q.parentNode())path.add(0,q);
		if(path.isEmpty())return hit;
		if(chosen!=null){
			int i=path.indexOf(chosen);
			if(i>=0)return path.get(Math.min(i+1,path.size()-1));
			for(ONode3D q:path)if(q.parentId==chosen.parentId&&q.part()==chosen.part())return q;
		}
		return path.get(0);
	}

	void drag(int x,int y,boolean shift){
		int dx=x-lastX,dy=y-lastY;
		lastX=x; lastY=y;
		if(dragging==4){ yaw-=dx*0.5f; pitch=Math.max(-89,Math.min(89,pitch+dy*0.5f)); repaint.run(); return; }
		if(dragging==5){
			camera();
			float k=distance*0.0025f;
			float[] right=Math3D.rotate(cam.rotation,new float[]{1,0,0}),up=Math3D.rotate(cam.rotation,new float[]{0,1,0});
			for(int i=0;i<3;i++)target[i]+=-right[i]*dx*k+up[i]*dy*k;
			repaint.run();
			return;
		}
		if(dragging>=FACE){ camera(); dragFace(x,y,shift); return; }
		if(dragging<0||chosen==null)return;
		camera();
		if(mode==MOVE){
			float[] p=startPos.clone();
			if(dragging<3){
				float d=along(dragging,x,y)-startAlong;
				if(shift)d=Math.round(d*10)/10f;
				for(int i=0;i<3;i++)p[i]+=AXES[dragging][i]*d;
			}else{ // over the horizontal plane through where it was
				float[] a=onPlane(startX,startY,startPos[1]),b=onPlane(x,y,startPos[1]);
				if(a==null||b==null)return;
				p[0]+=b[0]-a[0]; p[2]+=b[2]-a[2];
				if(shift){ p[0]=Math.round(p[0]*10)/10f; p[2]=Math.round(p[2]*10)/10f; }
			}
			chosen.setWorldPosition(p); changed=true; repaint.run();
		}else if(mode==TURN&&dragging<3){
			float[] o=screen(startPos[0],startPos[1],startPos[2]);
			if(o==null)return;
			double a0=Math.atan2(startY-o[1],startX-o[0]),a1=Math.atan2(y-o[1],x-o[0]);
			double deg=Math.toDegrees(a1-a0);
			// the screen turns clockwise (y down) the other way round from an axis pointing at the viewer
			float[] f=Math3D.rotate(cam.rotation,new float[]{0,0,-1});
			float facing=AXES[dragging][0]*f[0]+AXES[dragging][1]*f[1]+AXES[dragging][2]*f[2];
			if(facing<0)deg=-deg;
			if(shift)deg=Math.round(deg/15)*15;
			float[] q=Math3D.quatMul(Math3D.quatAxisAngle(AXES[dragging][0],AXES[dragging][1],AXES[dragging][2],(float)deg),startRot);
			chosen.setWorldRotation(Math3D.quatNormalize(q)); changed=true; repaint.run();
		}else if(mode==SIZE){
			float[] s=startScale.clone();
			if(dragging<3){
				float len=handleLength();
				float k=Math.max(0.01f,(len+along(dragging,x,y)-startAlong)/len);
				s[dragging]=startScale[dragging]*k;
				if(shift)s[dragging]=Math.max(0.1f,Math.round(s[dragging]*10)/10f);
			}else{
				float k=(float)Math.max(0.01,Math.pow(1.01,(x-startX)-(y-startY)));
				for(int i=0;i<3;i++){ s[i]=startScale[i]*k; if(shift)s[i]=Math.max(0.1f,Math.round(s[i]*10)/10f); }
			}
			set("scale",ONode3D.nums(s));
		}
	}

	void release(){
		boolean was=changed;
		dragging=-1; changed=false;
		if(was&&onChanged!=null)onChanged.run();
		repaint.run();
	}
	/** A drag is going on (the host keeps sending the pointer) */
	boolean dragging(){ return dragging>=0; }

	private void set(String property,String value){
		try{ if(chosen.setProperty(property,value))changed=true; }catch(xTalkException e){}
		repaint.run();
	}

	/** Where along a handle's axis through the chosen node's start the pointer's ray passes nearest (world units from its start) */
	private float along(int axis,int x,int y){ return alongLine(startPos,axisDir(axis),x,y); }
	/** Where along the line through o, the way a goes (a unit), the pointer's ray passes nearest (world units from o) */
	private float alongLine(float[] o,float[] a,int x,int y){
		Pick3D.Ray r=Pick3D.rayThrough(cam,x+0.5f,y+0.5f,Math.max(1,width),Math.max(1,height));
		float wx=o[0]-r.ox,wy=o[1]-r.oy,wz=o[2]-r.oz;
		float b=a[0]*r.dx+a[1]*r.dy+a[2]*r.dz,d=a[0]*wx+a[1]*wy+a[2]*wz,e=r.dx*wx+r.dy*wy+r.dz*wz;
		float den=1-b*b;
		if(Math.abs(den)<1e-6f)return 0; // looking along the axis
		return (b*e-d)/den;
	}

	/** Where the pointer's ray meets the horizontal plane at height y0 (null: it does not, or behind) */
	private float[] onPlane(int x,int y,float y0){
		Pick3D.Ray r=Pick3D.rayThrough(cam,x+0.5f,y+0.5f,Math.max(1,width),Math.max(1,height));
		if(Math.abs(r.dy)<1e-5f)return null;
		float t=(y0-r.oy)/r.dy;
		if(t<0)return null;
		return new float[]{r.ox+r.dx*t,y0,r.oz+r.dz*t};
	}
}
