import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * A cloth or a soft body of the 3D physics (3D-BASIC-SPEC-ja.md §14.1): the points of a node's mesh as particles, held at
 * their edges' lengths (stretch) and across the edges two triangles share (bend), a soft body also at its volume (pressure);
 * pushed out of the world's bodies, pushing them back; slowed by the air and blown by the wind. Pinned particles go where the
 * node puts them (the node's place moves them). Stepped in small steps (XPBD) after the rigid bodies, in the world's
 * directions; plain Java (the browser gives the same).
 */
final class Soft3D {
	/** small steps a step, constraint passes a small step */
	static final int SUBSTEPS=10,PASSES=2;
	/** the most particles (welded points) a cloth or soft body has */
	static final int MAX_PARTICLES=4096;
	/** half the air's density: how hard the air pushes a moving sheet (N·s²/m⁴) */
	static final double AIR=0.6;
	/** how much of a stretching (and a swelling) speed a small step takes away: cloth does not ring like a spring */
	static final double INNER_DAMPING=0.15;

	/** a soft body (closed: keeps its volume) or a cloth */
	final boolean closed;
	final int count;
	/** positions, positions before the small step, velocities (3 a particle, world) */
	final double[] x,prev,v;
	/** each particle's point in the node (its mesh's own coordinates) */
	final double[][] rest;
	final boolean[] pinned;
	/** triangles by particle */
	final int[] tris;
	private final int[] ea,eb,ba,bb;
	private final double[] elen,blen;
	private double restVolume;
	/** tethers: each free particle's nearest pinned one and how far from it it was at rest (none: -1) */
	private int[] tether;
	private double[] tetherLength;
	/** the whole mass (kg), how little it stretches and bends (0-1), the volume it keeps (times its own; 0: none), how
	 *  thick it is to what it meets (m), friction, damping (1/s), the wind (m/s) and a force on the whole (N) */
	double mass=1,stiffness=1,bendStiffness=0.2,pressure=1,thickness=0.02,friction=0.5,damping=0.05;
	double[] wind=new double[3],force=new double[3];
	long groups=1,meets=-1L;
	/** the node's world matrix (column-major 4×4) now and at the last step: pinned particles move from one to the other */
	private double[] pose,lastPose;
	/** stands for it in collide3D and in what the world is asked (rayCastBody3D …): its owner is the node */
	final Physics3D.Body self=new Physics3D.Body(0);
	boolean awake=true;
	private double still;
	/** how many steps it has moved (its owner redraws it when this changed) */
	int steps;
	final double[] lo=new double[3],hi=new double[3];
	/** the bodies it touched at the last step */
	private final LinkedHashSet<Physics3D.Body> touched=new LinkedHashSet<>();

	/** points: each particle's place in the node; triangles by particle; pose: the node's world matrix */
	Soft3D(double[][] points,int[] triangles,boolean closed,boolean[] pinned,double[] pose){
		this.closed=closed;
		count=points.length;
		rest=points;
		tris=triangles;
		this.pinned=pinned;
		x=new double[3*count]; prev=new double[3*count]; v=new double[3*count];
		this.pose=pose.clone(); lastPose=pose.clone();
		for(int i=0;i<count;i++){ double[] p=transform(pose,rest[i]); System.arraycopy(p,0,x,3*i,3); }
		System.arraycopy(x,0,prev,0,x.length);
		restAt=x.clone();
		self.type=Physics3D.KINEMATIC;
		// stretch: every edge; bend: across every edge two triangles share (their far corners)
		Map<Long,int[]> edges=new LinkedHashMap<>();
		for(int t=0;t+2<tris.length;t+=3)for(int k=0;k<3;k++){
			int a=tris[t+k],b=tris[t+(k+1)%3],o=tris[t+(k+2)%3];
			if(a==b)continue;
			long key=(long)Math.min(a,b)<<32|Math.max(a,b);
			int[] e=edges.get(key);
			if(e==null)edges.put(key,new int[]{Math.min(a,b),Math.max(a,b),o,-1});
			else if(e[3]<0&&e[2]!=o)e[3]=o;
		}
		List<int[]> bends=new ArrayList<>();
		for(int[] e:edges.values())if(e[3]>=0&&e[2]!=e[3])bends.add(new int[]{e[2],e[3]});
		int ne=edges.size();
		ea=new int[ne]; eb=new int[ne]; elen=new double[ne];
		int i=0;
		for(int[] e:edges.values()){ ea[i]=e[0]; eb[i]=e[1]; elen[i]=dist(x,e[0],e[1]); i++; }
		ba=new int[bends.size()]; bb=new int[bends.size()]; blen=new double[bends.size()];
		for(i=0;i<bends.size();i++){ ba[i]=bends.get(i)[0]; bb[i]=bends.get(i)[1]; blen[i]=dist(x,ba[i],bb[i]); }
		restVolume=volume();
		tethers();
		bounds(0);
	}

	/** each free particle tied to the pinned particle nearest it at rest (and the pinned ones change only with the node) */
	private void tethers(){
		tether=new int[count]; tetherLength=new double[count];
		java.util.Arrays.fill(tether,-1);
		List<Integer> pins=new ArrayList<>();
		for(int i=0;i<count;i++)if(pinned[i])pins.add(i);
		if(pins.isEmpty())return;
		double[] r=new double[3*count];
		for(int i=0;i<count;i++){ double[] p=transform(pose,rest[i]); System.arraycopy(p,0,r,3*i,3); }
		for(int i=0;i<count;i++){
			if(pinned[i])continue;
			int best=-1; double bd=1e300;
			for(int j:pins){ double d=dist(r,i,j); if(d<bd){ bd=d; best=j; } }
			tether[i]=best; tetherLength[i]=bd;
		}
	}
	/** a free particle no further from its pinned one than its rest distance (and a little: less stiff cloth, more) */
	private void holdTethers(){
		double slack=1.01+0.2*(1-Math.max(0,Math.min(1,stiffness)));
		for(int i=0;i<count;i++){
			int j=tether[i];
			if(j<0)continue;
			int a=3*i,b=3*j;
			double dx=x[a]-x[b],dy=x[a+1]-x[b+1],dz=x[a+2]-x[b+2];
			double d=Math.sqrt(dx*dx+dy*dy+dz*dz),most=tetherLength[i]*slack;
			if(d<=most||d<1e-12)continue;
			double c=most/d;
			x[a]=x[b]+dx*c; x[a+1]=x[b+1]+dy*c; x[a+2]=x[b+2]+dz*c;
		}
	}

	/** The node's world matrix now (a script moved it: its pinned particles follow, and it wakes) */
	void place(double[] m){
		for(int k=0;k<16;k++)if(Math.abs(m[k]-pose[k])>1e-6){ pose=m.clone(); wake(); return; }
	}
	void wake(){ if(!awake){ awake=true; still=0; } }
	/** puts every particle back where the node's mesh is, at rest */
	void reset(){
		for(int i=0;i<count;i++){ double[] p=transform(pose,rest[i]); System.arraycopy(p,0,x,3*i,3); }
		System.arraycopy(x,0,prev,0,x.length);
		java.util.Arrays.fill(v,0);
		lastPose=pose.clone();
		wake();
	}

	/** an impulse (N·s) spread over the particles that are free */
	void push(double[] impulse){
		int free=0;
		for(boolean p:pinned)if(!p)free++;
		if(free==0)return;
		double each=1/(Math.max(1e-6,mass)/count*free); // (each free particle: impulse/free over its mass)
		for(int i=0;i<count;i++)if(!pinned[i])for(int k=0;k<3;k++)v[3*i+k]+=impulse[k]*each;
		wake();
	}

	// ================================================================== the step

	/** the most small steps a step (fast things: more, so nothing passes through in one) */
	static final int MAX_SUBSTEPS=40;

	// one step's working values (stepAll)
	private double h,pm,wInv,fs,fb,r,grow;
	private boolean pinnedAny,keepsVolume,blown;
	private final List<Physics3D.Body> near=new ArrayList<>();
	private LinkedHashSet<Physics3D.Body> now;
	/** how it bounces things back off it (0-1: the node's bounce; a pinned sheet a trampoline) */
	double bounce;
	/** whether it meets itself (a cloth folding over: on by default for a cloth) */
	boolean selfContact=true;

	/**
	 * Steps a world's cloths and soft bodies together, after its bodies: their small steps side by side, so they meet one
	 * another (and a cloth itself); the bodies near any of them go along with the small steps; more small steps when something
	 * moves fast (up to MAX_SUBSTEPS), so it does not pass through a cloth in one.
	 */
	static void stepAll(Physics3D world,List<Soft3D> softs,double dt){
		List<Soft3D> active=new ArrayList<>();
		for(Soft3D s:softs)if(s.wants(world))active.add(s);
		if(active.isEmpty())return;
		// one asleep near one that moves wakes (they would meet)
		boolean more=true;
		while(more){
			more=false;
			for(Soft3D s:softs){
				if(active.contains(s))continue;
				for(Soft3D a:active)if(s.meetsSoft(a)&&s.boxesSoft(a,0.1)){ s.wake(); active.add(s); more=true; break; }
			}
		}
		// the bodies near any of them, each followed once through the small steps
		java.util.LinkedHashMap<Physics3D.Body,double[]> track=new java.util.LinkedHashMap<>();
		double fastest=0,thinnest=1e9;
		for(Soft3D s:active){
			s.begin(world,dt);
			fastest=Math.max(fastest,s.speed());
			thinnest=Math.min(thinnest,s.r);
			for(Physics3D.Body b:s.near)if(!track.containsKey(b)){
				track.put(b,b.type==Physics3D.STATIC||(b.type==Physics3D.DYNAMIC&&!b.awake)?b.position.clone():Physics3D.sub(b.position,Physics3D.scaled(b.velocity,dt)));
				if(b.type!=Physics3D.STATIC)fastest=Math.max(fastest,Physics3D.len(b.velocity));
			}
		}
		int n=(int)Math.max(SUBSTEPS,Math.min(MAX_SUBSTEPS,Math.ceil(fastest*dt/(thinnest*1.5))));
		double h=dt/n;
		for(Soft3D s:active){ s.h=h; s.sideRef=s.x.clone(); }
		java.util.Map<Physics3D.Body,double[]> was=new java.util.IdentityHashMap<>();
		for(int sub=0;sub<n;sub++){
			double f=(sub+1.0)/n;
			for(Map.Entry<Physics3D.Body,double[]> e:track.entrySet()){
				Physics3D.Body b=e.getKey();
				was.put(b,e.getValue().clone());
				if(b.type==Physics3D.KINEMATIC||b.moves())for(int k=0;k<3;k++)e.getValue()[k]+=b.velocity[k]*h;
			}
			for(Soft3D s:active){ s.integrate(world.gravity,f); s.constrain(); }
			for(Soft3D s:active)for(Physics3D.Body b:s.near)s.collide(b,track.get(b),was.get(b),s.r,h,s.pm,s.now);
			// (every other small step and the last: a sheet moves less than its thickness in two of them)
			if((sub%2==1||sub==n-1)&&(active.size()>1||active.get(0).selfContact&&!active.get(0).closed)){
				softContacts(active);
				for(Soft3D s:active)System.arraycopy(s.x,0,s.sideRef,0,s.x.length);
			}
			for(Soft3D s:active)s.hold(track);
			for(Soft3D s:active)s.endSubstep();
		}
		for(Map.Entry<Physics3D.Body,double[]> e:track.entrySet())if(e.getKey().moves())e.getKey().position=e.getValue();
		for(Soft3D s:active)s.end(world,dt);
	}

	/** whether it steps this time (awake, blown, or a body moving near) */
	private boolean wants(Physics3D world){
		blown=Physics3D.len(wind)>0||Physics3D.len(force)>0;
		if(!awake&&!blown&&!bodiesMoveNear(world))return false;
		awake=true;
		return true;
	}
	private void begin(Physics3D world,double dt){
		steps++;
		pm=Math.max(1e-6,mass)/count; wInv=1/pm;
		fs=fraction(stiffness); fb=fraction(bendStiffness);
		r=Math.max(1e-3,thickness);
		near.clear();
		bounds(r+speed()*dt+0.05);
		for(Physics3D.Body b:world.bodies)if(meets(b)&&boxes(b))near.add(b);
		now=new LinkedHashSet<>();
		keepsVolume=closed&&pressure>0&&restVolume!=0;
		// a soft body blown up past its own volume stretches its skin to hold it (else the skin and the volume fight)
		grow=keepsVolume&&pressure>1?Math.cbrt(pressure):1;
		pinnedAny=false;
		for(boolean pn:pinned)pinnedAny|=pn;
	}
	/** a small step's forces and moves (f: how far through the step: pinned particles go where the node is then) */
	private void integrate(double[] g,double f){
		air(h,wInv);
		double damp=1/(1+h*damping);
		for(int i=0;i<count;i++){
			int o=3*i;
			if(pinned[i]){
				double[] a=transform(lastPose,rest[i]),b=transform(pose,rest[i]);
				for(int k=0;k<3;k++){ prev[o+k]=x[o+k]; x[o+k]=a[k]+(b[k]-a[k])*f; }
				continue;
			}
			for(int k=0;k<3;k++){
				v[o+k]=(v[o+k]+(g[k]+force[k]/mass)*h)*damp;
				prev[o+k]=x[o+k];
				x[o+k]+=v[o+k]*h;
			}
		}
	}
	private void constrain(){
		for(int pass=0;pass<PASSES;pass++){
			for(int e=0;e<ea.length;e++)hold(ea[e],eb[e],elen[e]*grow,fs);
			for(int e=0;e<ba.length;e++)hold(ba[e],bb[e],blen[e]*grow,fb);
			if(keepsVolume)keepVolume();
		}
		holdTethers();
	}
	/** a pinned sheet (or a soft body's volume) holds what presses on it: its shape again, and a moving body still in it moved
	 *  out and stopped there (the sheet is as heavy as what holds it; bounce: thrown back), then the particles out of it again */
	private void hold(Map<Physics3D.Body,double[]> track){
		if(!pinnedAny&&!keepsVolume)return;
		for(int e=0;e<ea.length;e++)hold(ea[e],eb[e],elen[e]*grow,fs);
		if(keepsVolume)keepVolume();
		holdTethers();
		for(Physics3D.Body b:near){
			if(!b.moves()||b.invMass<=0)continue;
			double[] at=track.get(b);
			if(heldOut(b,at,r))collide(b,at,at,r,h,pm,now);
		}
	}
	private void endSubstep(){
		for(int i=0;i<3*count;i++)v[i]=(x[i]-prev[i])/h;
		for(int i=0;i<count;i++)if(pinned[i])for(int k=0;k<3;k++)v[3*i+k]=0;
		innerDamping();
	}
	private void end(Physics3D world,double dt){
		lastPose=pose.clone();
		bounds(r);
		// touches that began and ended (collide3D, endCollide3D)
		for(Physics3D.Body b:now)if(!touched.contains(b))world.began.add(new Physics3D.Body[]{self,b});
		for(Physics3D.Body b:touched)if(!now.contains(b)&&(world.bodies.contains(b)||isSoftSelf(world,b)))world.ended.add(new Physics3D.Body[]{self,b});
		touched.clear(); touched.addAll(now);
		// still for a while: asleep (until the node moves, the wind blows or a body moves near)
		if(!blown&&speed()<Physics3D.SLEEP_SPEED){ still+=dt; if(still>=Physics3D.SLEEP_TIME*2){ awake=false; java.util.Arrays.fill(v,0); } }
		else still=0;
	}
	private static boolean isSoftSelf(Physics3D world,Physics3D.Body b){
		for(Soft3D s:world.softs)if(s.self==b)return true;
		return false;
	}

	// ================================================================== cloth against cloth (and itself)

	boolean meetsSoft(Soft3D o){ return (meets&o.groups)!=0&&(o.meets&groups)!=0; }
	private boolean boxesSoft(Soft3D o,double widen){
		for(int k=0;k<3;k++)if(hi[k]+widen<o.lo[k]||lo[k]-widen>o.hi[k])return false;
		return true;
	}

	/**
	 * Points against triangles: each particle kept out of the other cloths' (and soft bodies') triangles and, for a cloth, its
	 * own triangles that are not round it - as far as both thicknesses, on the side it came from (so a sheet does not pass
	 * through another). Each triangle, widened by the reach, is entered in the cells of a grid it covers; a particle looks in
	 * its own cell (a flat hash of ints: no objects made in the small steps).
	 */
	static void softContacts(List<Soft3D> softs){
		double cell=0,reachMost=0;
		for(Soft3D s:softs){ cell=Math.max(cell,2*s.r); reachMost=Math.max(reachMost,2*s.r); }
		for(Soft3D s:softs)cell=Math.max(cell,s.meanEdge()*0.75);
		double inv=1/cell;
		int total=0;
		for(Soft3D s:softs)total+=s.tris.length/3;
		Grid g=GRID;
		g.clear(total*64);
		int[] firstTri=new int[softs.size()+1];
		for(int si=0;si<softs.size();si++){
			Soft3D s=softs.get(si);
			firstTri[si+1]=firstTri[si]+s.tris.length/3;
			double[] x=s.x;
			for(int t=0,tt=0;t+2<s.tris.length;t+=3,tt++){
				int a=3*s.tris[t],b=3*s.tris[t+1],c=3*s.tris[t+2];
				int x0=(int)Math.floor((Math.min(x[a],Math.min(x[b],x[c]))-reachMost)*inv),x1=(int)Math.floor((Math.max(x[a],Math.max(x[b],x[c]))+reachMost)*inv);
				int y0=(int)Math.floor((Math.min(x[a+1],Math.min(x[b+1],x[c+1]))-reachMost)*inv),y1=(int)Math.floor((Math.max(x[a+1],Math.max(x[b+1],x[c+1]))+reachMost)*inv);
				int z0=(int)Math.floor((Math.min(x[a+2],Math.min(x[b+2],x[c+2]))-reachMost)*inv),z1=(int)Math.floor((Math.max(x[a+2],Math.max(x[b+2],x[c+2]))+reachMost)*inv);
				if((long)(x1-x0+1)*(y1-y0+1)*(z1-z0+1)>64)continue; // (a stretched-out triangle: left out)
				for(int i=x0;i<=x1;i++)for(int j=y0;j<=y1;j++)for(int k=z0;k<=z1;k++)g.add(key(i,j,k),firstTri[si]+tt);
			}
		}
		for(int si=0;si<softs.size();si++){
			Soft3D s=softs.get(si);
			for(int i=0;i<s.count;i++){
				int o=3*i;
				long k=key((int)Math.floor(s.x[o]*inv),(int)Math.floor(s.x[o+1]*inv),(int)Math.floor(s.x[o+2]*inv));
				for(int e=g.head[g.slot(k)];e>=0;e=g.next[e]){
					if(g.keys[e]!=k)continue;
					int tri=g.items[e],oi=0;
					while(firstTri[oi+1]<=tri)oi++;
					Soft3D o2=softs.get(oi);
					int t=3*(tri-firstTri[oi]);
					if(o2==s){ if(s.closed||!s.selfContact||s.aroundIt(i,t))continue; }
					else if(!s.meetsSoft(o2))continue;
					pointTriangle(s,i,o2,t);
				}
			}
		}
	}
	private static long key(int a,int b,int c){ return ((long)(a&0x1fffff)<<42)|((long)(b&0x1fffff)<<21)|(c&0x1fffff); }

	/** a hash of cells to triangles in int arrays, used again each small step */
	private static final class Grid {
		int[] head=new int[1024],next=new int[4096],items=new int[4096];
		long[] keys=new long[4096];
		int used,mask=1023;
		void clear(int expected){
			int cap=Integer.highestOneBit(Math.max(1024,expected))*2;
			if(head.length!=cap){ head=new int[cap]; }
			mask=cap-1;
			java.util.Arrays.fill(head,-1);
			used=0;
		}
		int slot(long k){ long h=k*0x9E3779B97F4A7C15L; return (int)(h>>>40)&mask; }
		void add(long k,int item){
			if(used==items.length){ int n=used*2; next=java.util.Arrays.copyOf(next,n); items=java.util.Arrays.copyOf(items,n); keys=java.util.Arrays.copyOf(keys,n); }
			int sl=slot(k);
			keys[used]=k; items[used]=item; next[used]=head[sl]; head[sl]=used; used++;
		}
	}
	private static final Grid GRID=new Grid();

	/** one particle out of one triangle (of another or of the same; t: its first index in tris) */
	private static void pointTriangle(Soft3D s,int i,Soft3D o,int t){
		int ia=o.tris[t],ib=o.tris[t+1],ic=o.tris[t+2];
		if(o==s&&(ia==i||ib==i||ic==i))return;
		double[] x=s.x,y=o.x;
		int pi=3*i,a=3*ia,b=3*ib,c=3*ic;
		double abx=y[b]-y[a],aby=y[b+1]-y[a+1],abz=y[b+2]-y[a+2],acx=y[c]-y[a],acy=y[c+1]-y[a+1],acz=y[c+2]-y[a+2];
		double nx=aby*acz-abz*acy,ny=abz*acx-abx*acz,nz=abx*acy-aby*acx;
		double nl=Math.sqrt(nx*nx+ny*ny+nz*nz);
		if(nl<1e-12)return;
		nx/=nl; ny/=nl; nz/=nl;
		double reach=s.r+o.r;
		double apx=x[pi]-y[a],apy=x[pi+1]-y[a+1],apz=x[pi+2]-y[a+2];
		double now=apx*nx+apy*ny+apz*nz;
		if(now>=reach*2||now<=-reach*2)return;
		// which side it was on before this small step
		double before=(s.sideRef[pi]-o.sideRef[a])*nx+(s.sideRef[pi+1]-o.sideRef[a+1])*ny+(s.sideRef[pi+2]-o.sideRef[a+2])*nz;
		double side=before!=0?Math.signum(before):now>=0?1:-1;
		if(side*now>=reach)return;
		// over the triangle (its projection inside), as its weights
		double px=apx-now*nx,py=apy-now*ny,pz=apz-now*nz;
		double d00=abx*abx+aby*aby+abz*abz,d01=abx*acx+aby*acy+abz*acz,d11=acx*acx+acy*acy+acz*acz;
		double d20=px*abx+py*aby+pz*abz,d21=px*acx+py*acy+pz*acz;
		double den=d00*d11-d01*d01;
		if(Math.abs(den)<1e-18)return;
		double bv=(d11*d20-d01*d21)/den,bw=(d00*d21-d01*d20)/den,bu=1-bv-bw;
		if(bu<0||bv<0||bw<0)return; // (beside the triangle, not over it: its neighbour's)
		double wp=s.pinned[i]?0:s.wInv,wa=o.pinned[ia]?0:o.wInv,wb=o.pinned[ib]?0:o.wInv,wc=o.pinned[ic]?0:o.wInv;
		double sum=wp+wa*bu*bu+wb*bv*bv+wc*bw*bw;
		if(sum<1e-12)return;
		double lambda=(reach-side*now)/sum; // (how far apart they must go, shared by their masses)
		double dx=nx*side,dy=ny*side,dz=nz*side;
		x[pi]+=lambda*wp*dx; x[pi+1]+=lambda*wp*dy; x[pi+2]+=lambda*wp*dz;
		double ka=lambda*wa*bu,kb=lambda*wb*bv,kc=lambda*wc*bw;
		y[a]-=ka*dx; y[a+1]-=ka*dy; y[a+2]-=ka*dz;
		y[b]-=kb*dx; y[b+1]-=kb*dy; y[b+2]-=kb*dz;
		y[c]-=kc*dx; y[c+1]-=kc*dy; y[c+2]-=kc*dz;
		// friction: how far the particle slid over the triangle since the last check, taken back as far as friction holds
		double[] sr=s.sideRef,or=o.sideRef;
		double sx=(x[pi]-sr[pi])-(bu*(y[a]-or[a])+bv*(y[b]-or[b])+bw*(y[c]-or[c]));
		double sy=(x[pi+1]-sr[pi+1])-(bu*(y[a+1]-or[a+1])+bv*(y[b+1]-or[b+1])+bw*(y[c+1]-or[c+1]));
		double sz=(x[pi+2]-sr[pi+2])-(bu*(y[a+2]-or[a+2])+bv*(y[b+2]-or[b+2])+bw*(y[c+2]-or[c+2]));
		double sn=sx*dx+sy*dy+sz*dz;
		sx-=sn*dx; sy-=sn*dy; sz-=sn*dz;
		double sl=Math.sqrt(sx*sx+sy*sy+sz*sz);
		double mu=Math.sqrt(Math.max(0,s.friction)*Math.max(0,o.friction));
		if(sl>1e-12&&mu>0){
			double take=Math.min(1,mu*(reach-side*now)/sl)/sum;
			x[pi]-=sx*take*wp; x[pi+1]-=sy*take*wp; x[pi+2]-=sz*take*wp;
			double ta=take*wa*bu,tb=take*wb*bv,tc=take*wc*bw;
			y[a]+=sx*ta; y[a+1]+=sy*ta; y[a+2]+=sz*ta;
			y[b]+=sx*tb; y[b+1]+=sy*tb; y[b+2]+=sz*tb;
			y[c]+=sx*tc; y[c+1]+=sy*tc; y[c+2]+=sz*tc;
		}
		if(o!=s){ s.now.add(o.self); o.now.add(s.self); }
	}
	/** the weights of a point on a triangle */
	private static double[] barycentric(double[][] t,double[] p){
		double[] v0=Physics3D.sub(t[1],t[0]),v1=Physics3D.sub(t[2],t[0]),v2=Physics3D.sub(p,t[0]);
		double d00=Physics3D.dot(v0,v0),d01=Physics3D.dot(v0,v1),d11=Physics3D.dot(v1,v1),d20=Physics3D.dot(v2,v0),d21=Physics3D.dot(v2,v1);
		double den=d00*d11-d01*d01;
		if(Math.abs(den)<1e-18)return new double[]{1/3.0,1/3.0,1/3.0};
		double v=(d11*d20-d01*d21)/den,w=(d00*d21-d01*d20)/den;
		return new double[]{1-v-w,v,w};
	}
	/** whether a triangle is round a particle at rest (touches it, or near enough that a flat sheet would push itself apart) */
	private boolean aroundIt(int i,int t){
		double most=(2*r)*(2*r)*2.25;
		for(int c=0;c<3;c++){
			int j=tris[t+c];
			double dx=restAt[3*i]-restAt[3*j],dy=restAt[3*i+1]-restAt[3*j+1],dz=restAt[3*i+2]-restAt[3*j+2];
			if(dx*dx+dy*dy+dz*dz<most)return true;
		}
		return false;
	}
	/** the particles where they were made (in the world then) */
	private double[] restAt;
	/** where the particles were at the last contact check (the side of another sheet each was on) */
	private double[] sideRef;
	private double meanEdge(){
		double sum=0;
		for(double l:elen)sum+=l;
		return elen.length==0?0:sum/elen.length;
	}

	/** how much of a constraint's error a pass takes back, from 0-1 stiffness (1: all of it) */
	private static double fraction(double s){
		s=Math.max(0,Math.min(1,s));
		if(s>=1)return 1;
		if(s<=0)return 0;
		double c=50*((1-s)/s)*((1-s)/s);
		return 1/(1+c);
	}

	/** two particles at length l (taking back f of the difference) */
	private void hold(int i,int j,double l,double f){
		if(f<=0)return;
		boolean pi=pinned[i],pj=pinned[j];
		if(pi&&pj)return;
		int a=3*i,b=3*j;
		double dx=x[b]-x[a],dy=x[b+1]-x[a+1],dz=x[b+2]-x[a+2];
		double d=Math.sqrt(dx*dx+dy*dy+dz*dz);
		if(d<1e-12)return;
		double c=(d-l)/d*f;
		double sa=pi?0:pj?1:0.5,sb=pj?0:pi?1:0.5;
		x[a]+=dx*c*sa; x[a+1]+=dy*c*sa; x[a+2]+=dz*c*sa;
		x[b]-=dx*c*sb; x[b+1]-=dy*c*sb; x[b+2]-=dz*c*sb;
	}

	/** takes away part of each edge's stretching speed (and a soft body's swelling speed): moving as a whole is left as it is */
	private void innerDamping(){
		for(int e=0;e<ea.length;e++){
			int i=ea[e],j=eb[e];
			boolean pi=pinned[i],pj=pinned[j];
			if(pi&&pj)continue;
			int a=3*i,b=3*j;
			double dx=x[b]-x[a],dy=x[b+1]-x[a+1],dz=x[b+2]-x[a+2];
			double d=Math.sqrt(dx*dx+dy*dy+dz*dz);
			if(d<1e-12)continue;
			dx/=d; dy/=d; dz/=d;
			double rel=(v[b]-v[a])*dx+(v[b+1]-v[a+1])*dy+(v[b+2]-v[a+2])*dz;
			double c=rel*INNER_DAMPING;
			double sa=pi?0:pj?1:0.5,sb=pj?0:pi?1:0.5;
			v[a]+=dx*c*sa; v[a+1]+=dy*c*sa; v[a+2]+=dz*c*sa;
			v[b]-=dx*c*sb; v[b+1]-=dy*c*sb; v[b+2]-=dz*c*sb;
		}
		if(!closed||pressure<=0)return;
		double[] grad=new double[3*count];
		for(int t=0;t+2<tris.length;t+=3){
			int a=3*tris[t],b=3*tris[t+1],d=3*tris[t+2];
			addCross(grad,a,x,b,d); addCross(grad,b,x,d,a); addCross(grad,d,x,a,b);
		}
		double rate=0,sum=0;
		for(int i=0;i<count;i++)if(!pinned[i]){ int o=3*i; for(int k=0;k<3;k++){ rate+=grad[o+k]*v[o+k]; sum+=grad[o+k]*grad[o+k]; } }
		if(sum<1e-18)return;
		double c=rate/sum*INNER_DAMPING;
		for(int i=0;i<count;i++)if(!pinned[i]){ int o=3*i; for(int k=0;k<3;k++)v[o+k]-=grad[o+k]*c; }
	}

	/** the volume inside (a closed mesh, its triangles counter-clockwise from outside) */
	double volume(){
		double vol=0;
		for(int t=0;t+2<tris.length;t+=3){
			int a=3*tris[t],b=3*tris[t+1],c=3*tris[t+2];
			vol+=x[a]*(x[b+1]*x[c+2]-x[b+2]*x[c+1])+x[a+1]*(x[b+2]*x[c]-x[b]*x[c+2])+x[a+2]*(x[b]*x[c+1]-x[b+1]*x[c]);
		}
		return vol/6;
	}
	private void keepVolume(){
		double c=volume()-pressure*restVolume;
		double[] grad=new double[3*count];
		for(int t=0;t+2<tris.length;t+=3){
			int a=3*tris[t],b=3*tris[t+1],d=3*tris[t+2];
			// ∂V/∂a = (b × c)/6 and so round
			addCross(grad,a,x,b,d); addCross(grad,b,x,d,a); addCross(grad,d,x,a,b);
		}
		double sum=0;
		for(int i=0;i<count;i++)if(!pinned[i]){ int o=3*i; sum+=grad[o]*grad[o]+grad[o+1]*grad[o+1]+grad[o+2]*grad[o+2]; }
		if(sum<1e-18)return;
		double lambda=-c/sum;
		for(int i=0;i<count;i++)if(!pinned[i]){ int o=3*i; for(int k=0;k<3;k++)x[o+k]+=lambda*grad[o+k]; }
	}
	private static void addCross(double[] out,int at,double[] p,int b,int c){
		out[at]+=(p[b+1]*p[c+2]-p[b+2]*p[c+1])/6;
		out[at+1]+=(p[b+2]*p[c]-p[b]*p[c+2])/6;
		out[at+2]+=(p[b]*p[c+1]-p[b+1]*p[c])/6;
	}

	/** the air against each triangle as it moves (and the wind) */
	private void air(double h,double w){
		for(int t=0;t+2<tris.length;t+=3){
			int a=3*tris[t],b=3*tris[t+1],c=3*tris[t+2];
			double ux=x[b]-x[a],uy=x[b+1]-x[a+1],uz=x[b+2]-x[a+2],vx=x[c]-x[a],vy=x[c+1]-x[a+1],vz=x[c+2]-x[a+2];
			double nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
			double l=Math.sqrt(nx*nx+ny*ny+nz*nz);
			if(l<1e-12)continue;
			double area=l/2; nx/=l; ny/=l; nz/=l;
			double rx=wind[0]-(v[a]+v[b]+v[c])/3,ry=wind[1]-(v[a+1]+v[b+1]+v[c+1])/3,rz=wind[2]-(v[a+2]+v[b+2]+v[c+2])/3;
			double along=rx*nx+ry*ny+rz*nz;
			double f=AIR*area*along*Math.abs(along)/3*w*h;
			// (at most the change that brings the triangle to the air's speed across it)
			double most=Math.abs(along)/3;
			if(Math.abs(f)>most)f=Math.signum(f)*most;
			for(int p:new int[]{tris[t],tris[t+1],tris[t+2]}){
				if(pinned[p])continue;
				int o=3*p;
				v[o]+=nx*f; v[o+1]+=ny*f; v[o+2]+=nz*f;
			}
		}
	}

	// ================================================================== what it meets

	boolean meets(Physics3D.Body b){ return b!=self&&(meets&b.groups)!=0&&(b.meets&groups)!=0; }
	private boolean boxes(Physics3D.Body b){
		for(int k=0;k<3;k++)if(b.hi[k]<lo[k]||b.lo[k]>hi[k])return false;
		return true;
	}
	private boolean bodiesMoveNear(Physics3D world){
		for(Physics3D.Body b:world.bodies)if(b.moves()&&Physics3D.len(b.velocity)+Physics3D.len(b.spin)>Physics3D.SLEEP_SPEED&&meets(b)&&boxes(b))return true;
		return false;
	}

	/** a moving body that particles a pinned sheet holds are still in: moved out by the deepest, its speed at them taken away */
	private boolean heldOut(Physics3D.Body b,double[] place,double r){
		double[] best=null;
		for(Physics3D.Part pt:b.parts()){
			Physics3D.Body q=new Physics3D.Body(b.id);
			q.shape=pt.shape; q.rotation=b.rotation;
			q.position=Physics3D.sumv(place,Physics3D.rotate(b.rotation,pt.offset));
			for(int i=0;i<count;i++){
				if(pinned[i])continue;
				double[] out=pushOut(q,new double[]{x[3*i],x[3*i+1],x[3*i+2]},r);
				if(out!=null&&out[3]>r*0.25&&(best==null||out[3]>best[3]))best=out;
			}
		}
		if(best==null)return false;
		double[] n={best[0],best[1],best[2]};
		for(int k=0;k<3;k++)place[k]-=n[k]*best[3];
		double into=Physics3D.dot(b.velocity,n);
		double back=1+Math.max(0,Math.min(1,bounce)); // (bounce: thrown back as a trampoline throws)
		if(into>0)for(int k=0;k<3;k++)b.velocity[k]-=n[k]*into*back;
		return true;
	}

	/** each free particle out of a body at a place (its friction, and the body pushed back); was: the body's place a small step before */
	private void collide(Physics3D.Body b,double[] place,double[] was,double r,double h,double pm,LinkedHashSet<Physics3D.Body> now){
		for(Physics3D.Part pt:b.parts()){
			Physics3D.Body q=new Physics3D.Body(b.id);
			q.shape=pt.shape; q.rotation=b.rotation;
			double[] off=Physics3D.rotate(b.rotation,pt.offset);
			q.position=Physics3D.sumv(place,off);
			double[] before=Physics3D.sumv(was,off);
			// a ball or a capsule also against the triangles: it does not slip between the points of a coarse cloth
			if(pt.shape.kind==Physics3D.Shape.SPHERE||pt.shape.kind==Physics3D.Shape.CAPSULE)ballTriangles(b,q,before,r,h,pm,now);
			for(int i=0;i<count;i++){
				if(pinned[i])continue;
				int o=3*i;
				double[] p={x[o],x[o+1],x[o+2]};
				// a particle leaves a hull by the face it came in at (where it was against where the body was)
				double[] out=pushOut(q,p,r,new double[]{prev[o]-before[0],prev[o+1]-before[1],prev[o+2]-before[2]});
				if(out==null)continue;
				double nx=out[0],ny=out[1],nz=out[2],d=out[3];
				double[] fix={nx*d,ny*d,nz*d};
				// friction: the particle's slide over the body this small step, taken back as far as friction holds
				double[] vb=Physics3D.sumv(b.velocity,Physics3D.cross(b.spin,Physics3D.sub(p,place)));
				double sx=x[o]+fix[0]-prev[o]-vb[0]*h,sy=x[o+1]+fix[1]-prev[o+1]-vb[1]*h,sz=x[o+2]+fix[2]-prev[o+2]-vb[2]*h;
				double sn=sx*nx+sy*ny+sz*nz;
				sx-=sn*nx; sy-=sn*ny; sz-=sn*nz;
				double sl=Math.sqrt(sx*sx+sy*sy+sz*sz);
				double mu=Math.sqrt(Math.max(0,friction)*Math.max(0,b.friction));
				if(sl>1e-12){
					double take=Math.min(1,mu*d/sl);
					fix[0]-=sx*take; fix[1]-=sy*take; fix[2]-=sz*take;
				}
				for(int k=0;k<3;k++)x[o+k]+=fix[k];
				now.add(b);
				if(b.type!=Physics3D.DYNAMIC||b.invMass<=0||(!b.awake&&d<r*0.5))continue; // (asleep: only a real push wakes it)
				// the body pushed back as much as the particle was pushed, but never so much that it moves away from the
				// particle: the sheet's give stops what comes at it, it does not throw it back (a taut sheet is as heavy as
				// what holds it)
				// (how fast the body comes at the particle: the particle's own jitter between the body and its neighbours,
				// coming back at the body, is left out; its moving away is not)
				double[] n={nx,ny,nz},vi={v[o],v[o+1],v[o+2]};
				double away=Math.max(0,Physics3D.dot(vi,n));
				double[] rel=Physics3D.sub(vb,Physics3D.scaled(n,away));
				double approach=Physics3D.dot(rel,n);
				if(approach<=0)continue;
				double[] rn=Physics3D.cross(Physics3D.sub(p,place),n);
				double wb=b.invMass+Physics3D.dot(rn,Physics3D.mul(b.invWorldInertia,rn));
				double fn=Physics3D.dot(fix,n);
				double jn=Math.min(Math.max(0,fn)*pm/h,approach/wb);
				double[] j=Physics3D.scaled(n,jn);
				// and its slide over the particle held back as far as friction holds (no further than to stop it)
				double[] slide=Physics3D.sub(rel,Physics3D.scaled(n,approach));
				double sv=Physics3D.len(slide);
				if(sv>1e-9){
					double jt=Math.min(mu*jn,sv/wb);
					Physics3D.add(j,Physics3D.scaled(slide,jt/sv));
				}
				Physics3D.push(b,Physics3D.scaled(j,-1),p);
			}
		}
	}

	/**
	 * A ball (or capsule: the point of its middle line nearest each triangle) against the cloth's triangles: a triangle it is
	 * in moves away on the side the ball came from (its corners by how near the ball is to each), and the ball is pushed back
	 * as by the particles (never away faster than it came)
	 */
	private void ballTriangles(Physics3D.Body b,Physics3D.Body q,double[] wasAt,double r,double h,double pm,LinkedHashSet<Physics3D.Body> now){
		Physics3D.Shape sh=q.shape;
		double reach=sh.radius+r;
		double[] e0,e1,w0,w1;
		if(sh.halfHeight>0){
			e0=Physics3D.toWorld(q,new double[]{0,-sh.halfHeight,0}); e1=Physics3D.toWorld(q,new double[]{0,sh.halfHeight,0});
			double[] up=Physics3D.rotate(q.rotation,new double[]{0,sh.halfHeight,0});
			w0=Physics3D.sub(wasAt,up); w1=Physics3D.sumv(wasAt,up);
		}else{ e0=e1=q.position; w0=w1=wasAt; }
		double[] lo={Math.min(e0[0],e1[0])-reach,Math.min(e0[1],e1[1])-reach,Math.min(e0[2],e1[2])-reach},hi={Math.max(e0[0],e1[0])+reach,Math.max(e0[1],e1[1])+reach,Math.max(e0[2],e1[2])+reach};
		for(int t=0;t+2<tris.length;t+=3){
			int ia=tris[t],ib=tris[t+1],ic=tris[t+2];
			boolean out=false;
			for(int k=0;k<3&&!out;k++){
				double mn=Math.min(x[3*ia+k],Math.min(x[3*ib+k],x[3*ic+k])),mx=Math.max(x[3*ia+k],Math.max(x[3*ib+k],x[3*ic+k]));
				if(mx<lo[k]||mn>hi[k])out=true;
			}
			if(out)continue;
			double[][] tri={{x[3*ia],x[3*ia+1],x[3*ia+2]},{x[3*ib],x[3*ib+1],x[3*ib+2]},{x[3*ic],x[3*ic+1],x[3*ic+2]}};
			double[] n=Physics3D.cross(Physics3D.sub(tri[1],tri[0]),Physics3D.sub(tri[2],tri[0]));
			double nl=Physics3D.len(n);
			if(nl<1e-12)continue;
			Physics3D.scale(n,1/nl);
			// the ball's centre: on its middle line, the point nearest the triangle's plane (and where it was then)
			double s0=Physics3D.dot(Physics3D.sub(e0,tri[0]),n),s1=Physics3D.dot(Physics3D.sub(e1,tri[0]),n);
			double u=sh.halfHeight>0?(Math.abs(s0)<=Math.abs(s1)?0:1):0;
			if(sh.halfHeight>0&&s0*s1<0)u=s0/(s0-s1);
			double[] c=Physics3D.sumv(e0,Physics3D.scaled(Physics3D.sub(e1,e0),u)),cw=Physics3D.sumv(w0,Physics3D.scaled(Physics3D.sub(w1,w0),u));
			double[] pa={prev[3*ia],prev[3*ia+1],prev[3*ia+2]};
			double before=Physics3D.dot(Physics3D.sub(cw,pa),n),nowS=Physics3D.dot(Physics3D.sub(c,tri[0]),n);
			double side=before!=0?Math.signum(before):nowS>=0?1:-1;
			if(side*nowS>=reach)continue;
			double[] cp=Physics3D.closestOnTriangle(tri,n,c);
			double[] d=Physics3D.sub(c,cp);
			double dl=Physics3D.len(d),along=Physics3D.dot(d,n);
			double depth; double[] dir;
			if(dl<1e-9||Math.abs(along)>dl*0.999){ depth=reach-side*nowS; dir=Physics3D.scaled(n,side); }
			else{ if(dl>=reach||side*nowS<0)continue; depth=reach-dl; dir=Physics3D.scaled(d,1/dl); }
			// (only a ball getting in between the points: a cloth lying on it touches with its points, and its flat triangles'
			// middles are always a little nearer a round body than their corners - pushing those would make it slide off)
			depth-=r;
			if(depth<=0)continue;
			double[] bary=barycentric(tri,cp);
			double wa=pinned[ia]?0:1,wb=pinned[ib]?0:1,wc=pinned[ic]?0:1;
			double sum=wa*bary[0]*bary[0]+wb*bary[1]*bary[1]+wc*bary[2]*bary[2];
			if(sum<1e-9)continue;
			double lambda=depth/sum;
			for(int k=0;k<3;k++){
				x[3*ia+k]-=lambda*wa*bary[0]*dir[k];
				x[3*ib+k]-=lambda*wb*bary[1]*dir[k];
				x[3*ic+k]-=lambda*wc*bary[2]*dir[k];
			}
			now.add(b);
			// the ball pushed back by the triangle's share of the cloth, no faster than it came at it
			if(b.type!=Physics3D.DYNAMIC||b.invMass<=0||!b.awake)continue;
			double approach=-Physics3D.dot(b.velocity,dir);
			if(approach<=0)continue;
			double j=Math.min(depth*pm*3/h,approach/b.invMass);
			Physics3D.push(b,Physics3D.scaled(dir,j),cp);
		}
	}

	/** how a point of radius r gets out of a shape where it is: normal x,y,z and how far, or null when it is not in it */
	static double[] pushOut(Physics3D.Body q,double[] p,double r){ return pushOut(q,p,r,null); }
	/** the same; from: where it came from, from the shape's centre then (a hull: out by the face it came in at), or null */
	static double[] pushOut(Physics3D.Body q,double[] p,double r,double[] from){
		Physics3D.Shape s=q.shape;
		switch(s.kind){
			case Physics3D.Shape.SPHERE: case Physics3D.Shape.CAPSULE:{
				double[] c=s.halfHeight>0?Physics3D.closestOnSegment(Physics3D.toWorld(q,new double[]{0,-s.halfHeight,0}),Physics3D.toWorld(q,new double[]{0,s.halfHeight,0}),p):q.position;
				double[] d=Physics3D.sub(p,c);
				double l=Physics3D.len(d),reach=s.radius+r;
				if(l>=reach)return null;
				return l>1e-12?new double[]{d[0]/l,d[1]/l,d[2]/l,reach-l}:new double[]{0,1,0,reach};
			}
			case Physics3D.Shape.HULL:{
				double[] lp=Physics3D.inverseRotate(q.rotation,Physics3D.sub(p,q.position));
				int best=-1; double most=-1e30;
				for(int f=0;f<s.faceNormals.length;f++){
					double d=Physics3D.dot(s.faceNormals[f],lp)-s.faceOffsets[f];
					if(d>=r)return null;
					if(d>most){ most=d; best=f; }
				}
				if(from!=null){
					// the face it was furthest out of before (when it was out of one)
					double[] lf=Physics3D.inverseRotate(q.rotation,from);
					int came=-1; double out=-r;
					for(int f=0;f<s.faceNormals.length;f++){ double d=Physics3D.dot(s.faceNormals[f],lf)-s.faceOffsets[f]; if(d>out){ out=d; came=f; } }
					if(came>=0){ best=came; most=Physics3D.dot(s.faceNormals[came],lp)-s.faceOffsets[came]; }
				}
				double[] n=Physics3D.rotate(q.rotation,s.faceNormals[best]);
				return new double[]{n[0],n[1],n[2],r-most};
			}
			default:{ // a mesh (static ground, one-sided)
				double[] lp=Physics3D.inverseRotate(q.rotation,Physics3D.sub(p,q.position));
				List<Integer> near=new ArrayList<>();
				s.tree.near(new double[]{lp[0]-r,lp[1]-r,lp[2]-r},new double[]{lp[0]+r,lp[1]+r,lp[2]+r},near);
				double[] best=null;
				for(int t:near){
					double[][] tri={s.verts[s.tris[t][0]],s.verts[s.tris[t][1]],s.verts[s.tris[t][2]]};
					double[] n=s.triNormals[t];
					double side=Physics3D.dot(Physics3D.sub(lp,tri[0]),n);
					if(side>=r||side<-Math.max(r,0.05))continue;
					double[] c=Physics3D.closestOnTriangle(tri,n,lp);
					double[] d=Physics3D.sub(lp,c);
					double l=Physics3D.len(d);
					double[] dir; double depth;
					if(l<1e-9||Math.abs(Physics3D.dot(d,n))>l*0.999){ dir=n; depth=r-side; } // (over the triangle itself)
					else{ if(side<0||l>=r)continue; dir=Physics3D.scaled(d,1/l); depth=r-l; } // (beside an edge or a corner)
					if(best==null||depth>best[3]){ double[] wd=Physics3D.rotate(q.rotation,dir); best=new double[]{wd[0],wd[1],wd[2],depth}; }
				}
				return best;
			}
		}
	}

	/** the first triangle a segment from o along travel meets (either side), as a hit of self, or null */
	Physics3D.Hit rayCast(double[] o,double[] travel){
		if(!segmentMeetsBox(o,travel))return null;
		Physics3D.Hit best=null;
		for(int t=0;t+2<tris.length;t+=3){
			double[] a={x[3*tris[t]],x[3*tris[t]+1],x[3*tris[t]+2]},b={x[3*tris[t+1]],x[3*tris[t+1]+1],x[3*tris[t+1]+2]},c={x[3*tris[t+2]],x[3*tris[t+2]+1],x[3*tris[t+2]+2]};
			double[] e1=Physics3D.sub(b,a),e2=Physics3D.sub(c,a),pv=Physics3D.cross(travel,e2);
			double det=Physics3D.dot(e1,pv);
			if(Math.abs(det)<1e-15)continue;
			double[] tv=Physics3D.sub(o,a);
			double u=Physics3D.dot(tv,pv)/det;
			if(u<0||u>1)continue;
			double[] qv=Physics3D.cross(tv,e1);
			double vv=Physics3D.dot(travel,qv)/det;
			if(vv<0||u+vv>1)continue;
			double f=Physics3D.dot(e2,qv)/det;
			if(f<0||f>1||(best!=null&&f>=best.fraction))continue;
			double[] n=Physics3D.cross(e1,e2); Physics3D.normalize(n);
			if(Physics3D.dot(n,travel)>0)Physics3D.scale(n,-1); // (facing the ray)
			best=new Physics3D.Hit(self,Physics3D.sumv(o,Physics3D.scaled(travel,f)),n,f);
		}
		return best;
	}
	private boolean segmentMeetsBox(double[] o,double[] d){
		double t0=0,t1=1;
		for(int k=0;k<3;k++){
			if(Math.abs(d[k])<1e-15){ if(o[k]<lo[k]||o[k]>hi[k])return false; continue; }
			double a=(lo[k]-o[k])/d[k],b=(hi[k]-o[k])/d[k];
			t0=Math.max(t0,Math.min(a,b)); t1=Math.min(t1,Math.max(a,b));
			if(t0>t1)return false;
		}
		return true;
	}
	/** whether any of its particles (with its thickness) is in a shape there (a query's ball or box) */
	boolean touches(Physics3D.Body probe){
		for(int i=0;i<count;i++){
			double[] p={x[3*i],x[3*i+1],x[3*i+2]};
			if(pushOut(probe,p,Math.max(1e-3,thickness))!=null)return true;
		}
		return false;
	}

	// ================================================================== helpers

	/** the particles' box, widened */
	void bounds(double widen){
		for(int k=0;k<3;k++){ lo[k]=1e30; hi[k]=-1e30; }
		for(int i=0;i<count;i++)for(int k=0;k<3;k++){ double p=x[3*i+k]; lo[k]=Math.min(lo[k],p); hi[k]=Math.max(hi[k],p); }
		for(int k=0;k<3;k++){ lo[k]-=widen; hi[k]+=widen; }
	}
	private double speed(){
		double most=0;
		for(int i=0;i<count;i++){ int o=3*i; most=Math.max(most,v[o]*v[o]+v[o+1]*v[o+1]+v[o+2]*v[o+2]); }
		return Math.sqrt(most);
	}
	private static double dist(double[] p,int i,int j){
		double dx=p[3*j]-p[3*i],dy=p[3*j+1]-p[3*i+1],dz=p[3*j+2]-p[3*i+2];
		return Math.sqrt(dx*dx+dy*dy+dz*dz);
	}
	/** a point through a column-major 4×4 matrix */
	static double[] transform(double[] m,double[] p){
		return new double[]{m[0]*p[0]+m[4]*p[1]+m[8]*p[2]+m[12],m[1]*p[0]+m[5]*p[1]+m[9]*p[2]+m[13],m[2]*p[0]+m[6]*p[1]+m[10]*p[2]+m[14]};
	}

	/** area-weighted normals per particle, in the world */
	double[] normals(){
		double[] n=new double[3*count];
		for(int t=0;t+2<tris.length;t+=3){
			int a=3*tris[t],b=3*tris[t+1],c=3*tris[t+2];
			double ux=x[b]-x[a],uy=x[b+1]-x[a+1],uz=x[b+2]-x[a+2],vx=x[c]-x[a],vy=x[c+1]-x[a+1],vz=x[c+2]-x[a+2];
			double nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
			for(int o:new int[]{a,b,c}){ n[o]+=nx; n[o+1]+=ny; n[o+2]+=nz; }
		}
		for(int i=0;i<count;i++){
			int o=3*i;
			double l=Math.sqrt(n[o]*n[o]+n[o+1]*n[o+1]+n[o+2]*n[o+2]);
			if(l>0){ n[o]/=l; n[o+1]/=l; n[o+2]/=l; } else n[o+1]=1;
		}
		return n;
	}

	/**
	 * Which particles are pinned (§14.1): items separated by commas, each one or more words that must all hold (top, bottom,
	 * left, right, front, back: the particles at that side; corners: those at a side along every way it has size) or a vertex
	 * number of the mesh (from 1). world: each particle in the world; vertexToParticle: the mesh's vertices' particles.
	 */
	static boolean[] pinnedOf(String text,double[] world,int count,int[] vertexToParticle){
		boolean[] out=new boolean[count];
		if(text==null||text.trim().isEmpty()||text.trim().equalsIgnoreCase("none"))return out;
		double[] lo={1e30,1e30,1e30},hi={-1e30,-1e30,-1e30};
		for(int i=0;i<count;i++)for(int k=0;k<3;k++){ lo[k]=Math.min(lo[k],world[3*i+k]); hi[k]=Math.max(hi[k],world[3*i+k]); }
		double size=Math.max(hi[0]-lo[0],Math.max(hi[1]-lo[1],hi[2]-lo[2]));
		double tol=Math.max(1e-5,size*0.01);
		for(String item:text.split(",")){
			String t=item.trim().toLowerCase(java.util.Locale.ROOT);
			if(t.isEmpty())continue;
			if(t.matches("\\d+")){
				int vtx=Integer.parseInt(t)-1;
				if(vtx>=0&&vtx<vertexToParticle.length)out[vertexToParticle[vtx]]=true;
				continue;
			}
			boolean[] all=new boolean[count];
			java.util.Arrays.fill(all,true);
			for(String word:t.split("\\s+")){
				for(int i=0;i<count;i++){
					if(!all[i])continue;
					double px=world[3*i],py=world[3*i+1],pz=world[3*i+2];
					boolean ok=switch(word){
						case "top"->py>=hi[1]-tol;
						case "bottom"->py<=lo[1]+tol;
						case "left"->px<=lo[0]+tol;
						case "right"->px>=hi[0]-tol;
						case "front"->pz>=hi[2]-tol;
						case "back"->pz<=lo[2]+tol;
						case "corners","corner"->{
							boolean c=true;
							for(int k=0;k<3;k++){
								if(hi[k]-lo[k]<=tol)continue;
								double q=world[3*i+k];
								if(q>lo[k]+tol&&q<hi[k]-tol)c=false;
							}
							yield c;
						}
						default->false;
					};
					all[i]=ok;
				}
			}
			for(int i=0;i<count;i++)if(all[i])out[i]=true;
		}
		return out;
	}
	/** whether a pinned text is made of the words and numbers pinnedOf knows */
	static boolean pinnedTextOk(String text){
		if(text==null)return true;
		for(String item:text.split(",")){
			String t=item.trim().toLowerCase(java.util.Locale.ROOT);
			if(t.isEmpty()||t.equals("none")||t.matches("\\d+"))continue;
			for(String word:t.split("\\s+"))
				if(!word.matches("top|bottom|left|right|front|back|corners|corner"))return false;
		}
		return true;
	}
}
