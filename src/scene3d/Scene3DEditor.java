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
 * <li>Right drag or Option drag orbits, Shift with it pans, the wheel zooms; F frames the chosen thing.</li>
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

	/** Seeing through the scene's camera (what the card shows) instead of the editor's; orbiting turns it off */
	boolean throughCamera;
	/** Told when orbiting turned the camera view off */
	Runnable onThroughCamera;

	Scene3DEditor(Scene3DPart part){
		this.part=part;
		// start where the scene's camera looks from
		ONode3D c=part.camera();
		if(c!=null){
			float[] f=Math3D.rotate(c.rotation,new float[]{0,0,-1});
			float d=Math.max(1,(float)Math.sqrt(c.position[0]*c.position[0]+c.position[1]*c.position[1]+c.position[2]*c.position[2]));
			float t=Math.max(1,-(c.position[0]*f[0]+c.position[1]*f[1]+c.position[2]*f[2]));
			target=new float[]{c.position[0]+f[0]*t,c.position[1]+f[1]*t,c.position[2]+f[2]*t};
			distance=t;
			yaw=(float)Math.toDegrees(Math.atan2(-f[0],-f[2]));
			pitch=(float)Math.toDegrees(Math.asin(Math.max(-1,Math.min(1,-f[1]))));
			if(d<0.01f)distance=6;
		}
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
	/** The wheel: closer or further */
	void wheel(double rotation){ distance=(float)Math.max(0.2,Math.min(10000,distance*Math.pow(1.1,rotation))); repaint.run(); }

	/** The editor's camera looks at the chosen thing (or the middle) */
	void frameChosen(){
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
		else if(chosen!=null){ drawBox(g,chosen); drawHandles(g); }
		String hint=throughCamera&&part.camera()!=null?International.t("Through the scene's camera: what the card shows")
			:International.t("Right-drag: orbit   Shift: pan   Wheel: zoom   W/E/R: move/turn/size   F: frame");
		if(overCard)hint=onOpen!=null?International.t("3D: W/E/R move/turn/size · Option-drag: view · double-click: info · Esc: done")
			:International.t("3D: W/E/R move/turn/size · Option-drag: view · Esc: done");
		if(overCard){ g.color(0x96000000); g.fillRect(4,height-8-g.textHeight(11)-1,g.textWidth(hint,11)+8,g.textHeight(11)+4); g.color(0xe6ffffff); }
		else g.color(0xaaffffff);
		g.text(hint,8,height-8,11);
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

	/** Cameras, lights and emitters as marks with their names */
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
			g.text(n.name,x+12,y+14,11);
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
		float[] o=chosen.worldPosition();
		return new float[]{o[0]+AXES[a][0]*len,o[1]+AXES[a][1]*len,o[2]+AXES[a][2]*len};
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

	private int dragging=-1; // the handle, or 4 orbiting, 5 panning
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
			if(throughCamera){ throughCamera=false; if(onThroughCamera!=null)onThroughCamera.run(); }
			dragging=shift?5:4; return;
		}
		int h=handleAt(x,y);
		if(h>=0){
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
			pick=part.nodeOf(hit);
		}
		chosen=pick;
		hot=-1;
		dragging=-1;
		if(onChoose!=null)onChoose.accept(pick);
		repaint.run();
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

	/** Where along an axis through the chosen node's start the pointer's ray passes nearest (world units from its start) */
	private float along(int axis,int x,int y){
		Pick3D.Ray r=Pick3D.rayThrough(cam,x+0.5f,y+0.5f,Math.max(1,width),Math.max(1,height));
		float[] a=AXES[axis];
		float[] o=startPos;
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
