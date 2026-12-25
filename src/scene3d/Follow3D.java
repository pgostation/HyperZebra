import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cameras that follow (FOLLOW-CAMERA-3D-SPEC-ja.md): {@code set the followTarget of camera3D "Eye" to "Hero"}. The camera's
 * follow… properties say how (ONode3D, kept with the stack); here each camera that follows is put where it should be, by its
 * sums (FollowView3D), at the same moment as what it follows: after the walkers and the physics at each poll
 * (Scene3DStepper.poll), and after the stepFrame handlers, tweens and sprites at each game step (GameLoop.tick), so what it
 * follows never shakes in the picture whatever the screen's rate.
 * <p>
 * It follows on the game clock: still while the card is edited or the game paused. Another card: the cameras start again (at
 * once where they should be) when they are shown. A script that places a following camera itself (its position, rotation,
 * lookAt, or a tween of those) sets it aside where it is ({@code the following} false); {@code following true} or a new
 * followTarget takes it up again from there.
 * <p>
 * Stage 2 (§3.3, §4.2): with followAvoid, five rays from the point it looks at find the walls (the shown models that do not
 * move, see {@link #walls}) and the camera comes in before them, what it follows hidden while it is nearer than 0.6 m; with
 * followControl the player turns it, by the right stick (look x, look y) and by a drag on the 3D space (more than 6 pixels:
 * no mouseUp then), back behind what it follows 2 s after, while that walks.
 */
final class Follow3D {
	private Follow3D(){}

	/** A camera that follows: its sums, when it last stepped (game clock), the card it was last on, set aside by a script */
	private static final class On {
		final FollowView3D view=new FollowView3D();
		long nanos;
		OCard card;
		boolean aside;
		/** another target (lagging toward it), following again from where the camera is: done at its next step */
		boolean retarget,resume;
		/** where it was put last, and its turn (degrees down, round) */
		float[] put;
		/** it did not step (set aside, or what it follows not there): the time since is not caught up, and it is put again */
		boolean away;
		float turnX,turnY;
		/** followControl: when the player last turned it (game clock), the followYaw it goes back to (NaN: not turned), how
		 *  fast what it follows goes (m/s across the ground) and where that was */
		long lookedAt=Long.MIN_VALUE;
		double yawRest=Double.NaN,speed;
		double[] atWas;
	}
	private static final Map<ONode3D,On> ON=new IdentityHashMap<>();
	/** how often a camera still settling looks again (nanos) */
	static final long PERIOD=16_000_000L;

	// ================================================================== the words (ONode3D's properties)

	/** Its followTarget was set: from nothing (it starts at once), to another (it lags there), to the same (it follows again) */
	static synchronized void targetSet(ONode3D cam,String was,String now){
		unhide(cam);
		if(now.isEmpty()){ ON.remove(cam); return; }
		On o=ON.get(cam);
		if(o==null||was.isEmpty()){ ON.remove(cam); return; }
		o.card=curCard();
		if(!was.equals(now))o.retarget=true;
		else if(o.aside)o.resume=true;
		o.aside=false;
	}
	/** set the following: false sets it aside where it is; true takes it up again from there */
	static synchronized void setFollowing(ONode3D cam,boolean on){
		On o=ON.get(cam);
		if(on){
			if(o!=null&&o.aside){ o.aside=false; o.resume=true; o.card=curCard(); }
			return;
		}
		if(cam.followTarget.isEmpty())return;
		if(o==null){ o=new On(); ON.put(cam,o); }
		o.aside=true; o.card=curCard();
	}
	/** A script placed it (its position, rotation, lookAt, or a tween of them): set aside, as a walker's walk stops */
	static void placed(ONode3D cam){ if(!cam.followTarget.isEmpty())setFollowing(cam,false); }
	static synchronized boolean following(ONode3D cam){
		if(cam.followTarget.isEmpty())return false;
		On o=ON.get(cam);
		return o==null||!o.aside;
	}

	/** A script reads its place: put where it is now first (as a walker is) */
	static void catchUp(ONode3D cam){
		if(cam.followTarget.isEmpty()||GameClock.stopped())return;
		OStack st=HZ.stack();
		OCard cd=st==null?null:st.curCard;
		if(cd==null)return;
		Scene3DPart p=cam.part();
		if(p==null||!shownOn(p,cd))return;
		synchronized(Follow3D.class){ step(cam,GameClock.now(),cd); }
	}

	/** Another card is shown: the cameras of the card left start again when it is shown again (those touched on this one keep
	 *  being set aside: an openCard that set one aside) */
	static synchronized void visit(OCard cd){
		ON.values().removeIf(o->o.card!=cd);
		hidden=Map.of(); turnsByPad=false; lookCam=null; looking=false;
		for(On o:ON.values()){ o.view.started=false; o.retarget=o.resume=false; }
	}
	/** The info window changed how it follows (the clock may stand still: the card edited): the camera put where it comes to
	 *  rest at once, so the picture shows the change */
	static synchronized void placeNow(ONode3D cam){
		if(cam.followTarget.isEmpty())return;
		On o=ON.get(cam);
		if(o!=null&&o.aside)return;
		double[] yaw={0};
		double[] at=whereIs(cam,yaw);
		if(at==null)return;
		FollowView3D v=new FollowView3D();
		settings(cam,v);
		v.spread=spread(cam,v,at);
		v.start(at,yaw[0]);
		double[] p=v.position(),r=v.rotation();
		cam.followPlace(new float[]{(float)p[0],(float)p[1],(float)p[2]},Math3D.quatFromEuler((float)r[0],(float)r[1],0));
		if(o!=null){ o.view.started=false; o.put=null; }
	}
	/** A stack closed */
	static synchronized void clear(){ ON.clear(); hidden=Map.of(); turnsByPad=false; lookCam=null; looking=false; }

	// ================================================================== following

	/** Puts the cameras that follow in the shown scenes; nanos until they look again (some still settling), -1: all at rest */
	static long poll(List<Scene3DPart> shown){
		OStack st=HZ.stack();
		OCard cd=st==null?null:st.curCard;
		if(cd==null||GameClock.stopped()||shown.isEmpty())return -1;
		List<ONode3D> cams=null;
		java.util.Set<ONode3D> seen=java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		for(Scene3DPart p:shown)for(ONode3D n:p.shownNodes()){
			if(n.kind!=ONode3D.CAMERA||n.followTarget.isEmpty()||!seen.add(n))continue;
			if(cams==null)cams=new ArrayList<>();
			cams.add(n);
		}
		boolean turns=false;
		if(cams!=null)for(ONode3D cam:cams)turns|=cam.followControl;
		turnsByPad=turns;
		if(cams==null)return -1;
		long now=GameClock.now();
		boolean busy=false;
		synchronized(Follow3D.class){
			for(ONode3D cam:cams)busy|=step(cam,now,cd);
		}
		return busy||turns?PERIOD:-1; // (one the player turns looks at the stick while it is shown)
	}
	/** After a game step (the stepFrame handlers, tweens and sprites have moved): the card's cameras that follow */
	static void afterStep(OCard cd){
		if(cd==null||GameClock.stopped())return;
		List<Scene3DPart> shown=Scene3DStepper.shown(cd);
		if(!shown.isEmpty())poll(shown);
	}

	/** One camera's step; whether it moved or has not come to rest */
	private static boolean step(ONode3D cam,long now,OCard cd){
		On o=ON.get(cam);
		if(o!=null&&o.aside){ o.away=true; unhide(cam); return false; }
		double[] yaw={0};
		double[] at=whereIs(cam,yaw);
		if(at==null){ if(o!=null)o.away=true; unhide(cam); return false; } // (not there yet, or gone: it waits, looking where it did)
		if(o==null){ o=new On(); ON.put(cam,o); }
		o.card=cd;
		FollowView3D v=o.view;
		// the clock of what moves it (FOLLOW-CAMERA-3D-SPEC-ja.md §7): a walker's place is worked out for each picture; a
		// body's at each physics step, and a script's or a tween's at each game step. The camera keeps to the same steps,
		// so what it follows stands still in the picture (a camera between the steps shows it go forward by 0 or 2 of them)
		long t=sourceTime(target(cam),now,cd);
		double dt=v.started&&!o.away?Math.max(0,t-o.nanos)/1e9:0;
		if(!v.started||o.away||t>o.nanos)o.nanos=t;
		control(cam,o,dt,at,t);
		settings(cam,v);
		v.steered=cam.followControl;
		v.turnHeld=cam.followControl&&o.lookedAt!=Long.MIN_VALUE&&t-o.lookedAt<BACK_AFTER; // (MIN_VALUE: never turned)
		v.targetWalks=o.speed>BACK_SPEED;
		v.spread=spread(cam,v,at); // (several: far enough to show them all, §3.6)
		if(o.resume&&v.started){
			float[] c=cam.worldPosition();
			v.resume(new double[]{c[0],c[1],c[2]},Walk3D.yawOf(cam.worldRotation()),at); // (its back, +Z: the way it stands from what it looks at)
		}
		else if(o.retarget&&v.started)v.retarget(at);
		o.resume=o.retarget=false;
		if(o.away){ o.away=false; o.put=null; } // (a script may have put the camera somewhere meanwhile)
		v.step(dt,at,yaw[0]);
		// walls (followAvoid, §4.2): in before them at once, back out slowly; what it follows hidden while the camera is that near
		ONode3D tn=target(cam);
		if(cam.followAvoid)v.wall(free(v,walls(cam,targets(cam))),dt);
		else v.noWall();
		if(cam.followAvoid&&tn!=null&&v.armNow()<HIDE_NEAR)hide(cam,tn);
		else unhide(cam);
		double[] p=v.position(),r=v.rotation();
		float[] pos={(float)p[0],(float)p[1],(float)p[2]};
		float tx=(float)r[0],ty=(float)r[1];
		boolean moved=o.put==null||!java.util.Arrays.equals(o.put,pos)||o.turnX!=tx||o.turnY!=ty;
		if(moved){
			o.put=pos; o.turnX=tx; o.turnY=ty;
			cam.followPlace(pos,Math3D.quatFromEuler(tx,ty,0));
		}
		return moved||!v.settled();
	}

	// ================================================================== the player turns it (followControl, §3.3)

	/** Whether a camera on the card shown takes the controller's right stick (the desktop's controller then does not move the
	 *  pointer with that stick: GamepadHost) */
	static volatile boolean turnsByPad;
	/** The pitch the player can turn it to (degrees down) */
	static final double PITCH_MIN=-20,PITCH_MAX=75;
	/** How long after the player's last turn it goes back behind (nanos), how fast (half the way in 0.6 s), and how fast what it
	 *  follows must go for that (m/s) */
	static final long BACK_AFTER=2_000_000_000L;
	static final double BACK_RATE=Math.log(2)/0.6,BACK_SPEED=0.3;

	/** One step's turn by the player: the right stick, and back behind what it follows a while after (followBehind) */
	private static void control(ONode3D cam,On o,double dt,double[] at,long t){
		if(o.atWas!=null&&dt>0)o.speed=Math.hypot(at[0]-o.atWas[0],at[2]-o.atWas[2])/dt;
		o.atWas=at.clone();
		if(!cam.followControl){ o.yawRest=Double.NaN; return; }
		double lx=InputActions.peek("look x"),ly=InputActions.peek("look y");
		if((lx!=0||ly!=0)&&dt>0){
			// (look x to the right turns the view to the right: the camera goes round the other way)
			turn(cam,o,-lx*cam.followTurnSpeed[0]*dt,ly*cam.followTurnSpeed[1]*dt);
			o.lookedAt=t;
		}
		if(cam.followBehind!=FollowView3D.NONE&&!Double.isNaN(o.yawRest)&&dt>0&&t-o.lookedAt>BACK_AFTER&&o.speed>BACK_SPEED){
			double d=FollowView3D.wrap(o.yawRest-cam.followYaw);
			if(Math.abs(d)<0.05){ cam.followYaw=(float)o.yawRest; o.yawRest=Double.NaN; }
			else cam.followYaw=(float)(cam.followYaw+d*(1-Math.exp(-dt*BACK_RATE)));
		}
	}
	/** The player turned it by degrees round and down (the pitch kept in -20 to 75, as far as it goes that way) */
	private static void turn(ONode3D cam,On o,double round,double down){
		if(Double.isNaN(o.yawRest))o.yawRest=cam.followYaw;
		cam.followYaw=(float)(cam.followYaw+round);
		double p=cam.followPitch,q=p+down;
		if(down>0&&q>PITCH_MAX)q=Math.max(p,PITCH_MAX);
		if(down<0&&q<PITCH_MIN)q=Math.min(p,PITCH_MIN);
		cam.followPitch=(float)q;
	}
	/** followControl or followYaw was set by a script: no going back to a turn before it */
	static synchronized void controlSet(ONode3D cam){
		On o=ON.get(cam);
		if(o!=null)o.yawRest=Double.NaN;
		if(!cam.followControl&&lookCam==cam){ lookCam=null; looking=false; }
	}

	/** A press that may turn a camera by a drag (§3.3): the camera, where the press was and was last, the width a drag across
	 *  turns it 180°, whether it has moved more than LOOK_SLOP pixels */
	private static ONode3D lookCam;
	private static int lookX0,lookY0,lookLastX,lookLastY,lookWidth;
	private static boolean looking;
	static final int LOOK_SLOP=6;

	/** A press on the card's 3D space or a scene3D part (what the press went to: a node, the card, the scene; a button, a field,
	 *  a sprite or a part put in the space: never), at a card point */
	static synchronized void lookPress(OObject target,int x,int y){
		lookCam=null; looking=false;
		Host h=Host.get();
		if(HZ.editMode!=0||h.authToolActive()||h.hasCardWindow()&&h.paintToolActive())return; // (the browse tool only)
		OCard cd=curCard();
		Scene3DPart p=null;
		if(target instanceof ONode3D n){
			p=n.part();
			if(p!=null&&p.world&&cd!=null){ Scene3DPart w=Scene3DWorld.shown(cd); if(w!=null)p=w; }
			else if(p!=null)p=Scene3DPart.seenIn(p);
		}else if(target instanceof OCard c)p=Scene3DWorld.shown(c);
		else if(target instanceof OShape s&&s.scene3d!=null)p=Scene3DPart.seenIn(s.scene3d);
		if(p==null)return;
		ONode3D cam=p.camera();
		if(cam==null||!cam.followControl||cam.followTarget.isEmpty()||!following(cam))return;
		lookCam=cam; lookX0=lookLastX=x; lookY0=lookLastY=y;
		lookWidth=Math.max(1,p.world&&cd!=null&&cd.stack!=null?cd.stack.width:p.shape.width);
	}
	/** The pointer moved while pressed: past LOOK_SLOP pixels from the press, a drag across the card turns the camera 180° */
	static synchronized void lookDrag(int x,int y){
		ONode3D cam=lookCam;
		if(cam==null)return;
		if(!looking){
			if(Math.hypot(x-lookX0,y-lookY0)<=LOOK_SLOP)return;
			looking=true;
		}
		int dx=x-lookLastX,dy=y-lookLastY;
		lookLastX=x; lookLastY=y;
		if(dx==0&&dy==0)return;
		On o=ON.get(cam);
		if(o==null){ o=new On(); o.card=curCard(); ON.put(cam,o); }
		double k=180.0/lookWidth;
		turn(cam,o,-dx*k*(cam.followTurnSpeed[0]<0?-1:1),dy*k*(cam.followTurnSpeed[1]<0?-1:1));
		o.lookedAt=GameClock.now();
		Scene3DPart p=cam.part();
		if(p!=null)p.repaint();
	}
	/** Let go: whether it was a drag that turned the camera (its mouseUp is not sent then) */
	static synchronized boolean lookRelease(int x,int y){
		if(lookCam==null)return false;
		lookDrag(x,y);
		boolean was=looking;
		lookCam=null; looking=false;
		return was;
	}
	/** Whether a press turns a camera now (a drag past LOOK_SLOP) */
	static synchronized boolean looking(){ return looking; }

	// ================================================================== walls (followAvoid, §4.2)

	/** What it follows is not drawn while a camera that follows comes nearer it than this (m) */
	static final double HIDE_NEAR=0.6;
	/** What a camera too near hides: the node it follows → that camera (copied on change: the screen reads it while it draws) */
	private static volatile Map<ONode3D,ONode3D> hidden=Map.of();
	private static void hide(ONode3D cam,ONode3D target){
		if(hidden.get(target)==cam)return;
		Map<ONode3D,ONode3D> m=new IdentityHashMap<>(hidden);
		m.put(target,cam); hidden=m;
	}
	private static void unhide(ONode3D cam){
		if(!hidden.containsValue(cam))return;
		Map<ONode3D,ONode3D> m=new IdentityHashMap<>(hidden);
		m.values().removeIf(c->c==cam); hidden=m;
	}
	/** Whether a node is drawn hidden from camera cam: it, or what it is in, is followed by cam from nearer than HIDE_NEAR */
	static boolean hidden(ONode3D n,ONode3D cam){
		Map<ONode3D,ONode3D> h=hidden;
		if(h.isEmpty()||cam==null)return false;
		for(int i=0;n!=null&&i<64;i++,n=n.parentNode())if(h.get(n)==cam)return true;
		return false;
	}

	/**
	 * How far the view from the point it looks at toward the camera is free, to followDistance: the nearest wall along the
	 * middle ray and four beside it, ARM_RADIUS round (a view 40 cm thick), each less that radius
	 */
	static double free(FollowView3D v,List<Render3DScene.Node> walls){
		double want=Math.max(0,v.distanceNow()),r=FollowView3D.ARM_RADIUS;
		if(walls.isEmpty()||want<=0)return want;
		double[] o=v.look,d=v.away(),right=v.right(),up=v.up();
		double best=ray(o,d,want+r,walls)-r;
		for(int k=0;k<4;k++){
			double sx=(k&1)==0?r:-r,sy=(k&2)==0?r:-r;
			double[] q={d[0]*want+right[0]*sx+up[0]*sy,d[1]*want+right[1]*sx+up[1]*sy,d[2]*want+right[2]*sx+up[2]*sy};
			best=Math.min(best,ray(o,q,want+r,walls)-r);
		}
		return best;
	}
	/** How far a ray from o along d meets the first wall, at most max */
	private static double ray(double[] o,double[] d,double max,List<Render3DScene.Node> walls){
		Pick3D.Ray ray=new Pick3D.Ray((float)o[0],(float)o[1],(float)o[2],(float)d[0],(float)d[1],(float)d[2]);
		float best=(float)max;
		for(Render3DScene.Node n:walls){
			Pick3D.Hit h=Pick3D.castNode(n,ray,best);
			if(h!=null&&h.distance<best)best=h.distance;
		}
		return best;
	}

	/**
	 * The walls a camera that follows comes in before (§4.2): the models shown in its scene with blocksCamera true, and with
	 * blocksCamera auto those that are not see-through, have a side of 1 m or more and do not move (no animation, not walking,
	 * no body but a static one; nor anything they are in). Never what it follows nor anything in that. A model not drawn yet
	 * (no mesh made) is not one until it is.
	 */
	static List<Render3DScene.Node> walls(ONode3D cam,ONode3D target){ return walls(cam,target==null?List.of():List.of(target)); }
	static List<Render3DScene.Node> walls(ONode3D cam,List<ONode3D> targets){
		Scene3DPart p=cam.part();
		if(p==null)return List.of();
		OCard cd=curCard();
		if(p.world&&cd!=null){ Scene3DPart w=Scene3DWorld.shown(cd); if(w!=null)p=w; }
		List<ONode3D> all=p.shownNodes();
		Map<Scene3DPart,Map<Integer,ONode3D>> ids=new IdentityHashMap<>();
		for(ONode3D n:all)ids.computeIfAbsent(n.part(),k->new java.util.HashMap<>()).put(n.id,n);
		List<Render3DScene.Node> out=new ArrayList<>();
		for(ONode3D n:all){
			if(n.kind!=ONode3D.MODEL||n.blocksCamera==ONode3D.BLOCKS_NO||!n.isShown())continue;
			Render3DScene.Node r=n.renderNode;
			Render3DScene.Mesh m=r.mesh;
			float[] w=r.world;
			if(m==null||w==null||m.triangleCount()==0)continue;
			boolean followed=false,moves=false;
			Map<Integer,ONode3D> mine=ids.get(n.part());
			ONode3D u=n;
			for(int i=0;u!=null&&i<64;i++){
				if(targets.contains(u)){ followed=true; break; }
				if(!u.animation.isEmpty()||!u.walkAnimation.isEmpty()||Walk3D.walking(u)||!"none".equals(u.physics)&&!"static".equals(u.physics))moves=true;
				u=u.parentId==0||mine==null?null:mine.get(u.parentId);
			}
			if(followed)continue;
			if(n.blocksCamera==ONode3D.BLOCKS_AUTO&&(moves||!solid(r)||longestSide(m,w)<1))continue;
			out.add(r);
		}
		return out;
	}
	/** Whether any of a node's materials is drawn solid (a model all see-through, as an exit's alpha 0 box, is no wall) */
	private static boolean solid(Render3DScene.Node r){
		int slots=Math.max(1,Math.max(r.mesh.slots.size(),r.overrides==null?0:r.overrides.length));
		for(int k=0;k<slots;k++)if(!Shading3D.blended(r.material(k)))return true;
		return false;
	}
	/** The longest side of a mesh's box in the world */
	private static double longestSide(Render3DScene.Mesh m,float[] w){
		float[] b=m.bounds();
		double lo0=Double.MAX_VALUE,lo1=Double.MAX_VALUE,lo2=Double.MAX_VALUE,hi0=-Double.MAX_VALUE,hi1=-Double.MAX_VALUE,hi2=-Double.MAX_VALUE;
		for(int c=0;c<8;c++){
			float[] q=Math3D.transformPoint(w,(c&1)==0?b[0]:b[3],(c&2)==0?b[1]:b[4],(c&4)==0?b[2]:b[5]);
			lo0=Math.min(lo0,q[0]); lo1=Math.min(lo1,q[1]); lo2=Math.min(lo2,q[2]);
			hi0=Math.max(hi0,q[0]); hi1=Math.max(hi1,q[1]); hi2=Math.max(hi2,q[2]);
		}
		return Math.max(hi0-lo0,Math.max(hi1-lo1,hi2-lo2));
	}

	/** The time on the game clock where what the camera follows stands now: see step */
	private static long sourceTime(ONode3D n,long now,OCard cd){
		if(n!=null&&n.kind==ONode3D.MODEL){
			if(Walk3D.walking(n)&&!"character".equals(n.physics))return now;
			long phys=ScenePhysics3D.stepTime(n);
			if(phys!=Long.MIN_VALUE&&phys<=now)return phys;
		}
		long step=GameLoop.stepTime(cd);
		return step!=Long.MIN_VALUE&&step<=now?step:now;
	}

	/**
	 * Where a camera that follows comes to rest with what it follows where it is now: the 3D editor's guides (§9), the point it
	 * looks at and where it stands then. at: where what it follows is (the middle of several). Null when that is not there.
	 */
	static FollowView3D resting(ONode3D cam,double[] at){
		double[] yaw={0};
		double[] w=whereIs(cam,yaw);
		if(w==null)return null;
		if(at!=null)System.arraycopy(w,0,at,0,3);
		FollowView3D v=new FollowView3D();
		settings(cam,v);
		v.heading=v.headingWant=yaw[0]; // (spread looks from where it turns)
		v.spread=spread(cam,v,w);
		v.start(w,yaw[0]);
		return v;
	}

	/** The camera's follow… properties into its sums */
	private static void settings(ONode3D cam,FollowView3D v){
		v.distance=cam.followDistance; v.pitch=cam.followPitch; v.yaw=cam.followYaw;
		v.offset[0]=cam.followOffset[0]; v.offset[1]=cam.followOffset[1]; v.offset[2]=cam.followOffset[2];
		v.behind=cam.followBehind;
		v.lagSide=cam.followLag[0]; v.lagUp=cam.followLag.length>1?cam.followLag[1]:cam.followLag[0];
		v.turnLag=cam.followTurnLag; v.lookAhead=cam.followLookAhead; v.deadzone=cam.followDeadzone;
		float[] b=cam.followBounds;
		if(b==null)v.bounds=null;
		else{
			if(v.bounds==null)v.bounds=new double[6];
			for(int i=0;i<6;i++)v.bounds[i]=b[i];
		}
	}

	/** Where what it follows is now (a walker put where its walk has taken it), and the way it faces; null when it is not there.
	 *  Several (one a line, §3.6): the middle of the box round those there now, facing as the first of them */
	static double[] whereIs(ONode3D cam,double[] yaw){
		String t=cam.followTarget;
		if(t.indexOf('\n')>=0){
			double[] lo=null,hi=null;
			boolean faced=false;
			for(String line:t.split("\n")){
				double[] y1={0};
				double[] at=whereOne(cam,line,y1);
				if(at==null)continue;
				if(!faced){ yaw[0]=y1[0]; faced=true; }
				if(lo==null){ lo=at.clone(); hi=at.clone(); }
				else for(int a=0;a<3;a++){ lo[a]=Math.min(lo[a],at[a]); hi[a]=Math.max(hi[a],at[a]); }
			}
			return lo==null?null:new double[]{(lo[0]+hi[0])/2,(lo[1]+hi[1])/2,(lo[2]+hi[2])/2};
		}
		return whereOne(cam,t,yaw);
	}
	private static double[] whereOne(ONode3D cam,String t,double[] yaw){
		float[] xyz=point(t);
		if(xyz!=null){ yaw[0]=0; return new double[]{xyz[0],xyz[1],xyz[2]}; }
		ONode3D n=named(cam,t);
		if(n==null)return null;
		if(n.kind==ONode3D.MODEL)Walk3D.catchUp(n);
		float[] w=n.world();
		yaw[0]=Math.hypot(w[8],w[10])<1e-6?0:Math.toDegrees(Math.atan2(w[8],w[10])); // (+Z turned: its front, as walk3D's)
		return new double[]{w[12],w[13],w[14]};
	}
	/** A followTarget that is a point x,y,z, else null */
	static float[] point(String t){
		if(t.indexOf(',')<0)return null;
		float[] f=ONode3D.numbers(t);
		return f!=null&&f.length==3?f:null;
	}
	/** The 3D object it follows (the first, when it follows several): in its own space, else the background's (a card's world)
	 *  or the card's (a background's) */
	static ONode3D target(ONode3D cam){
		String t=cam.followTarget;
		if(t.indexOf('\n')<0)return named(cam,t);
		for(String line:t.split("\n")){ ONode3D n=named(cam,line); if(n!=null)return n; }
		return null;
	}
	/** All the 3D objects it follows that are there now */
	static List<ONode3D> targets(ONode3D cam){
		String t=cam.followTarget;
		if(t.indexOf('\n')<0){ ONode3D n=named(cam,t); return n==null?List.of():List.of(n); }
		List<ONode3D> out=new ArrayList<>();
		for(String line:t.split("\n")){ ONode3D n=named(cam,line); if(n!=null&&!out.contains(n))out.add(n); }
		return out;
	}
	private static ONode3D named(ONode3D cam,String name){
		if(name.isEmpty()||point(name)!=null)return null;
		ONode3D n=cam.nodeNamed(name);
		Scene3DPart p=cam.part();
		if(n==null&&p!=null){
			Scene3DPart other=p.backgroundWorld();
			if(other==null&&p.world&&p.onBackground()&&HZ.stack()!=null&&HZ.stack().curCard!=null)other=Scene3DWorld.of(HZ.stack().curCard,false);
			if(other!=null)n=ONode3D.nodeNamedIn(other,name);
		}
		return n==cam?null:n;
	}

	// ================================================================== several to show (§3.6)

	/** How much of the picture's half the ones it shows may take, across and up (the rest a margin round them) */
	static final double FILL=0.85;
	/**
	 * Several it follows: how far the camera stands to show them all (their boxes, as the camera looks from where it turns
	 * now, round the point it looks at: at the middle of them), at least followDistance and at most its second number; NaN:
	 * one only, or a camera that does not draw in perspective
	 */
	static double spread(ONode3D cam,FollowView3D v,double[] middle){
		if(cam.followTarget.indexOf('\n')<0||cam.orthographic||middle==null)return Double.NaN;
		double tv=Math.tan(Math.toRadians(Math.max(1,Math.min(179,cam.fieldOfView)))/2)*FILL;
		double th=tv*aspect(cam);
		double y=Math.toRadians(v.cameraYaw());
		double rx=Math.cos(y),rz=-Math.sin(y),fx=-Math.sin(y),fz=-Math.cos(y);
		double[] look={middle[0]+rx*v.offset[0]+fx*v.offset[2],middle[1]+v.offset[1],middle[2]+rz*v.offset[0]+fz*v.offset[2]};
		double[] away=v.away(),right=v.right(),up=v.up();
		double need=0;
		for(String line:cam.followTarget.split("\n")){
			for(double[] q:corners(cam,line)){
				double dx=q[0]-look[0],dy=q[1]-look[1],dz=q[2]-look[2];
				double sx=dx*right[0]+dy*right[1]+dz*right[2],sy=dx*up[0]+dy*up[1]+dz*up[2],sz=dx*away[0]+dy*away[1]+dz*away[2];
				need=Math.max(need,Math.max(sz+Math.abs(sx)/th,sz+Math.abs(sy)/tv));
			}
		}
		double d=Math.max(cam.followDistance,need);
		return Float.isNaN(cam.followDistanceMax)?d:Math.min(d,cam.followDistanceMax);
	}
	/** The width of the picture over its height (the camera's rect, else the card's or the scene part's) */
	private static double aspect(ONode3D cam){
		if(cam.viewRect!=null)return Math.max(1,cam.viewRect[2]-cam.viewRect[0])/(double)Math.max(1,cam.viewRect[3]-cam.viewRect[1]);
		Scene3DPart p=cam.part();
		if(p==null)return 1;
		OStack st=HZ.stack();
		if(p.world&&st!=null&&st.width>0&&st.height>0)return st.width/(double)st.height;
		return p.shape.width>0&&p.shape.height>0?p.shape.width/(double)p.shape.height:1;
	}
	/** The corners of the box round one it follows (a model drawn: its mesh's; else its place) */
	private static List<double[]> corners(ONode3D cam,String line){
		float[] xyz=point(line);
		if(xyz!=null)return List.of(new double[]{xyz[0],xyz[1],xyz[2]});
		ONode3D n=named(cam,line);
		if(n==null)return List.of();
		Render3DScene.Node r=n.kind==ONode3D.MODEL?n.renderNode:null;
		float[] w=n.world();
		if(r==null||r.mesh==null||r.mesh.triangleCount()==0)return List.<double[]>of(new double[]{w[12],w[13],w[14]});
		float[] b=r.mesh.bounds();
		List<double[]> out=new ArrayList<>(8);
		for(int c=0;c<8;c++){
			float[] q=Math3D.transformPoint(w,(c&1)==0?b[0]:b[3],(c&2)==0?b[1]:b[4],(c&4)==0?b[2]:b[5]);
			out.add(new double[]{q[0],q[1],q[2]});
		}
		return out;
	}

	private static boolean shownOn(Scene3DPart p,OCard cd){
		for(Scene3DPart s:Scene3DStepper.shown(cd)){ if(s==p)return true; if(s.backgroundWorld()==p)return true; }
		return false;
	}
	private static OCard curCard(){ OStack st=HZ.stack(); return st==null?null:st.curCard; }
}
