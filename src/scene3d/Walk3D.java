import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A model3D walking along a path (3D-RPG-SAMPLE-SPEC-ja.md §4.1-4.2, N1/N2): {@code walk3D model3D "Boy" to x,y,z} or
 * {@code … to model3D "Cat" [within d]}. Where it is and which way it faces depend only on the time since it set off on the
 * 3D clock (GameClock), so the same walk gives the same places on the desktop, in the browser and in a headless run, and
 * stands still while the card is edited. It goes at its walkSpeed along the floor (NavGrid3D: its height under it), turns
 * toward each leg at its turnSpeed (+Z is the model's front, as glTF's), and at the end turns to face what it walked to.
 * <p>
 * Each poll (Scene3DStepper) puts the walkers where they are now; a script reading a walker's place first puts it there
 * too. At the end it gets {@code walkEnd3D true} (false: the goal could not be reached; it went as near as it could).
 * Its walkAnimation plays (looping) while it walks, at the speed its walkStride says, and its idleAnimation when it stops.
 * <p>
 * A physics character (physics character) is not put anywhere: the physics moves it. Each poll its {@code walk} (the
 * character's velocity along the ground, 3D-BASIC-SPEC-ja.md §14.1) is pointed at the next point of the path, slowing near
 * the goal, and it is turned toward where it goes; it bumps into and pushes what the physics has. It ends when it is at the
 * goal, or with walkEnd3D false when it has not come nearer to its next point for {@link #STUCK} seconds.
 * <p>
 * Walking to another node, it follows it: every {@link #FOLLOW_CHECK} seconds, when that node has moved more than
 * {@link #FOLLOW_MOVE} m from where the path was made to, the path is made again from where the walker is (its clip goes on),
 * so a hero chases a drifting enemy and an enemy the hero (3D-RPG-SAMPLE-SPEC-ja.md §2.3).
 */
final class Walk3D {
	/** the walkers now, and each space's grid */
	private static final Map<ONode3D,Walk3D> WALKS=new IdentityHashMap<>();
	private static final Map<Scene3DPart,NavGrid3D> GRIDS=new IdentityHashMap<>();

	final ONode3D node;
	final NavGrid3D grid;
	/** the points it turns at (x,y,z) and how far along the path each is */
	final float[][] points;
	final float[] along;
	final float speed,turnSpeed;
	/** the way it faces when it sets off (degrees about Y) and at the end (NaN: the last leg's) */
	final float startYaw,endYaw;
	final long startNanos;
	/** it reached the goal (false: as near as it could get) */
	final boolean reached;
	private boolean ended;
	/** a physics character: the physics moves it; the point it heads for now, where it faces, the poll before, and the nearest it
	 *  has come to that point and when */
	final boolean character;
	private int next=1;
	private float yaw,best=Float.MAX_VALUE;
	private long lastNanos,bestNanos;
	/** seconds without coming nearer to the next point before a character's walk gives up */
	static final float STUCK=1.5f;
	/** how near a character must come to a point (m): a corner, the goal */
	static final float CORNER=0.2f,ARRIVE=0.08f;
	/** following a node: how often it looks (s) and how far the node must have moved (m) for a new path */
	static final float FOLLOW_CHECK=0.25f,FOLLOW_MOVE=0.3f;
	/** the node it walks to (null: a point), how near it stops, where that node was when the path was made, when it last looked */
	private ONode3D target;
	private float within;
	private float[] targetAt;
	private long lookedNanos;

	private Walk3D(ONode3D node,NavGrid3D grid,List<float[]> path,float endYaw,boolean reached){
		this.node=node; this.grid=grid;
		points=path.toArray(new float[0][]);
		along=new float[points.length];
		for(int i=1;i<points.length;i++)along[i]=along[i-1]+(float)Math.hypot(points[i][0]-points[i-1][0],points[i][2]-points[i-1][2]);
		speed=Math.max(0.01f,node.walkSpeed); turnSpeed=Math.max(1,node.turnSpeed);
		startYaw=yawOf(node.worldRotation());
		this.endYaw=endYaw; this.reached=reached;
		startNanos=GameClock.now();
		character="character".equals(node.physics);
		yaw=startYaw; lastNanos=bestNanos=startNanos;
	}

	// ================================================================== the words

	/**
	 * Sets the node walking to a point, or to another node (stopping within d of it and turning to it; d < 0: its own radius
	 * and a little); the result: empty, or "unreachable" when it can only go as near as it can
	 */
	static synchronized String start(ONode3D node,float[] to,ONode3D toward,float within) throws xTalkException {
		if(node.kind!=ONode3D.MODEL)throw new xTalkException("walk3D moves a model3D");
		if(!"none".equals(node.physics)&&!"kinematic".equals(node.physics)&&!"character".equals(node.physics))
			throw new xTalkException("walk3D moves a model3D without physics, a kinematic one or a character ({0})",node.physics);
		Scene3DPart part=node.part();
		NavGrid3D g=part==null?null:grid(part,node);
		if(g==null)throw new xTalkException("There is nowhere to walk: no model3D in this 3D space is walkable");
		WALKS.remove(node);
		Walk3D w=plan(node,g,to,toward,within);
		WALKS.put(node,w);
		Tweens.wasSet(node,"transform"); // (the walk places it from here on: TWEEN-SPEC-ja.md §5)
		node.walkStarted(w);
		w.update();
		return w.reached?"":"unreachable";
	}
	/** A walk from where the node is now (the path made, not started) */
	private static Walk3D plan(ONode3D node,NavGrid3D g,float[] to,ONode3D toward,float within) throws xTalkException {
		float[] from=node.worldPosition();
		float[] goal=toward!=null?toward.worldPosition():to;
		boolean[] reached={true};
		List<float[]> path=g.path(from,goal,node.walkRadius,reached);
		if(path==null)throw new xTalkException("This model3D is not standing near anything walkable");
		float endYaw=Float.NaN;
		if(toward!=null){
			float d=within>=0?within:node.walkRadius+0.5f;
			path=stopShort(path,goal,d);
			reached[0]=true;
			float[] last=path.get(path.size()-1);
			float dx=goal[0]-last[0],dz=goal[2]-last[2];
			if(Math.hypot(dx,dz)>1e-3)endYaw=(float)Math.toDegrees(Math.atan2(dx,dz));
			if(Math.hypot(dx,dz)>d+g.cell*1.5f)reached[0]=false;
		}
		Walk3D w=new Walk3D(node,g,path,endYaw,reached[0]);
		if(toward!=null){ w.target=toward; w.within=within; w.targetAt=goal; w.lookedNanos=w.startNanos; }
		return w;
	}
	/** Following a node that moved: a new path from here (the clip goes on); false when it cannot (it walks on as it was) */
	private boolean followOn(){
		long now=GameClock.now();
		if((now-lookedNanos)/1e9f<FOLLOW_CHECK)return false;
		lookedNanos=now;
		Scene3DPart p=target.part();
		if(p==null||!p.nodes.contains(target)||!target.isShown())return false; // (gone: it walks to where it was)
		float[] at=target.worldPosition();
		if(Math.hypot(at[0]-targetAt[0],at[2]-targetAt[2])<=FOLLOW_MOVE)return false;
		Walk3D w;
		synchronized(Walk3D.class){
			if(WALKS.get(node)!=this)return false;
			NavGrid3D g=grid(p,node);
			if(g==null)return false;
			try{ w=plan(node,g,null,target,within); }catch(xTalkException e){ return false; }
			if(character)w.yaw=yaw;
			WALKS.put(node,w);
		}
		ended=true; // (this one is done with: the new one goes on from here)
		node.walkStarted(w); // (the same clip goes on)
		w.update();
		return true;
	}

	/** Stops it where it is (no walkEnd3D) */
	static synchronized void stop(ONode3D node){
		Walk3D w=WALKS.remove(node);
		if(w!=null){ if(w.character)w.halt(); node.walkStopped(); }
	}
	static synchronized boolean walking(ONode3D node){ return WALKS.containsKey(node); }
	/** Puts it where its walk has taken it now (a script reads its place) */
	static void catchUp(ONode3D node){
		Walk3D w;
		synchronized(Walk3D.class){ w=WALKS.get(node); }
		if(w!=null&&!w.character)w.update(); // (a character is where the physics put it)
	}

	/** The path cut where it comes within d of the goal */
	private static List<float[]> stopShort(List<float[]> path,float[] goal,float d){
		if(Math.hypot(path.get(0)[0]-goal[0],path.get(0)[2]-goal[2])<=d)return new ArrayList<>(List.of(path.get(0)));
		List<float[]> out=new ArrayList<>();
		out.add(path.get(0));
		for(int i=1;i<path.size();i++){
			float[] a=path.get(i-1),b=path.get(i);
			if(Math.hypot(b[0]-goal[0],b[2]-goal[2])>d){ out.add(b); continue; }
			// where on a→b it first comes within d (the circle round the goal)
			float dx=b[0]-a[0],dz=b[2]-a[2],fx=a[0]-goal[0],fz=a[2]-goal[2];
			float qa=dx*dx+dz*dz,qb=2*(fx*dx+fz*dz),qc=fx*fx+fz*fz-d*d;
			float disc=qb*qb-4*qa*qc;
			float t=qa<1e-9f||disc<0?1:(float)((-qb-Math.sqrt(disc))/(2*qa));
			t=Math.max(0,Math.min(1,t));
			out.add(new float[]{a[0]+dx*t,a[1]+(b[1]-a[1])*t,a[2]+dz*t});
			break;
		}
		return out;
	}

	// ================================================================== the grid

	/** The space's grid, made again when its walkable models or obstacles moved or changed (not the walkers themselves) */
	static synchronized NavGrid3D grid(Scene3DPart part,ONode3D walker){
		List<ONode3D> floors=new ArrayList<>(),walls=new ArrayList<>();
		StringBuilder key=new StringBuilder();
		for(ONode3D n:part.shownNodes()){
			if(n.kind!=ONode3D.MODEL||!n.isShown())continue;
			if(!n.walkable&&!n.obstacle)continue;
			if(n==walker||WALKS.containsKey(n))continue; // (a walker does not get in its own way)
			Render3DScene.Mesh m=n.mesh();
			if(m==null)continue;
			(n.walkable?floors:walls).add(n);
			key.append(n.walkable?'f':'w').append(n.id).append(':').append(System.identityHashCode(m)).append('.').append(m.version);
			for(float f:n.world())key.append(',').append(f);
			key.append(';');
		}
		NavGrid3D g=GRIDS.get(part);
		if(g!=null&&g.key.equals(key.toString()))return g;
		if(floors.isEmpty()){ GRIDS.remove(part); return null; }
		NavGrid3D.Tris f=new NavGrid3D.Tris(),w=new NavGrid3D.Tris();
		for(ONode3D n:floors)add(f,n);
		for(ONode3D n:walls)add(w,n);
		g=NavGrid3D.build(f,w,key.toString());
		if(g==null)GRIDS.remove(part); else GRIDS.put(part,g);
		return g;
	}
	private static void add(NavGrid3D.Tris t,ONode3D n){
		Render3DScene.Mesh m=n.mesh();
		float[] w=n.world();
		for(int i=0;i+2<m.indices.length;i+=3)t.add(w,m.positions,m.indices[i],m.indices[i+1],m.indices[i+2]);
	}

	// ================================================================== moving

	/** Puts every walker in a shown space where it is now, and ends those that arrived; nanos until the next look, -1: none */
	static long poll(List<Scene3DPart> shown){
		List<Walk3D> now;
		synchronized(Walk3D.class){
			if(WALKS.isEmpty())return -1;
			now=new ArrayList<>(WALKS.values());
		}
		boolean any=false;
		for(Walk3D w:now){
			Scene3DPart p=w.node.part();
			if(p==null||!p.nodes.contains(w.node)){ synchronized(Walk3D.class){ WALKS.remove(w.node,w); } continue; } // (deleted)
			if(!shownIn(p,shown))continue; // (another card's: it goes on when the card is shown again)
			w.update();
			any=true;
		}
		return any?16_000_000L:-1;
	}
	private static boolean shownIn(Scene3DPart p,List<Scene3DPart> shown){
		for(Scene3DPart s:shown){ if(s==p)return true; Scene3DPart bg=s.backgroundWorld(); if(bg==p)return true; }
		return false;
	}

	/** Puts the node where the walk has taken it now; at the end: off the list, walkEnd3D */
	void update(){
		if(ended)return;
		if(target!=null&&followOn())return;
		if(character){ steer(); return; }
		float t=(GameClock.now()-startNanos)/1e9f;
		float[] at=placeAt(t);
		float[] yawDone=yawAt(t);
		node.walkPlace(at,yawDone[0]);
		if(yawDone[1]!=0)end(reached);
	}
	/** off the list, its idle clip, walkEnd3D */
	private void end(boolean got){
		ended=true;
		synchronized(Walk3D.class){ if(WALKS.get(node)==this)WALKS.remove(node); else return; }
		node.walkStopped();
		TTalk.sendLater("walkEnd3D "+got,node,1);
	}

	/** A physics character's step: its walk toward the next point (slower near the goal), turned toward it */
	private void steer(){
		long now=GameClock.now();
		float dt=Math.max(0,(now-lastNanos)/1e9f);
		lastNanos=now;
		float[] at=node.worldPosition();
		int last=points.length-1;
		while(next<last&&Math.hypot(points[next][0]-at[0],points[next][2]-at[2])<CORNER){ next++; best=Float.MAX_VALUE; bestNanos=now; }
		float[] to=points[Math.min(next,last)];
		float dx=to[0]-at[0],dz=to[2]-at[2],dist=(float)Math.hypot(dx,dz);
		boolean there=next>=last&&dist<ARRIVE;
		float want;
		if(there){
			halt();
			if(Float.isNaN(endYaw)){ end(reached); return; }
			want=endYaw;
		}else{
			float v=Math.min(speed,dist*3); // (slowing into the goal; full speed past the corners)
			if(next<last)v=speed;
			node.setWalkVelocity(dx/dist*v,dz/dist*v);
			want=(float)Math.toDegrees(Math.atan2(dx,dz));
			if(dist<best-0.05f){ best=dist; bestNanos=now; }
			else if((now-bestNanos)/1e9f>STUCK){ halt(); end(false); return; }
		}
		float diff=wrap(want-yaw),can=dt*turnSpeed;
		yaw=Math.abs(diff)<=can?want:yaw+Math.signum(diff)*can;
		node.walkTurn(yaw);
		if(there&&yaw==want)end(reached);
	}
	/** A character stops walking (the physics lets it come to rest) */
	void halt(){ node.setWalkVelocity(0,0); }

	/** Where it is t seconds after it set off: along the path at its walkSpeed, on the floor under it */
	float[] placeAt(float t){
		float total=along[along.length-1];
		float d=Math.max(0,Math.min(total,t*speed));
		if(points.length<2)return points[0].clone();
		int seg=0;
		while(seg<points.length-2&&along[seg+1]<d)seg++;
		float[] a=points[seg],b=points[seg+1];
		float len=along[seg+1]-along[seg],u=len>0?(d-along[seg])/len:1;
		float[] at={a[0]+(b[0]-a[0])*u,0,a[2]+(b[2]-a[2])*u};
		float y=grid.heightAt(at[0],at[2]);
		at[1]=Float.isNaN(y)?a[1]+(b[1]-a[1])*u:y;
		return at;
	}

	/**
	 * The way it faces t seconds after it set off, and whether it has done (walked the path and turned to its last way): from
	 * where it faced, turning at turnSpeed toward each leg's way from the moment the leg starts
	 */
	float[] yawAt(float t){
		float yaw=startYaw,clock=0;
		for(int i=0;i<points.length-1;i++){
			float legTime=(along[i+1]-along[i])/speed;
			float dx=points[i+1][0]-points[i][0],dz=points[i+1][2]-points[i][2];
			if(Math.hypot(dx,dz)>=1e-4){
				float want=(float)Math.toDegrees(Math.atan2(dx,dz));
				float span=Math.max(0,Math.min(t,clock+legTime)-clock);
				float diff=wrap(want-yaw),can=span*turnSpeed;
				yaw=Math.abs(diff)<=can?want:yaw+Math.signum(diff)*can;
			}
			if(t<clock+legTime)return new float[]{yaw,0};
			clock+=legTime;
		}
		// the path walked: the last turn (to what it walked to)
		if(Float.isNaN(endYaw))return new float[]{yaw,1};
		float diff=wrap(endYaw-yaw),span=t-clock;
		if(Math.abs(diff)<=span*turnSpeed)return new float[]{endYaw,1};
		return new float[]{yaw+Math.signum(diff)*span*turnSpeed,0};
	}
	static float wrap(float deg){ deg%=360; if(deg>180)deg-=360; if(deg<-180)deg+=360; return deg; }
	/** The way a rotation turns +Z, as degrees about Y */
	static float yawOf(float[] q){
		float[] f=Math3D.rotate(q,new float[]{0,0,1});
		return Math.hypot(f[0],f[2])<1e-6?0:(float)Math.toDegrees(Math.atan2(f[0],f[2]));
	}

	/** Forget the grids and walks of a stack that closed (and of spaces no longer shown) */
	static synchronized void clear(){ WALKS.clear(); GRIDS.clear(); }
}
