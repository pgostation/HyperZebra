import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * HyperZebra's own rigid-body physics for 3D scenes (3D-BASIC-SPEC-ja.md §14): spheres, capsules and convex polyhedra (boxes
 * too), contacts with friction and bounce, stacking by sequential impulses with warm starting, sleeping groups. Plain Java in
 * the core: the desktop and the browser (TeaVM) give the same results. Metres, kilograms, seconds, radians inside.
 * <p>
 * A world steps at a fixed dt; bodies, contacts and messages are kept in the order they were made (no hash order), so the
 * same script gives the same motion.
 */
final class Physics3D {
	static final int STATIC=0,DYNAMIC=1,KINEMATIC=2;

	static final double SLOP=0.01,BAUMGARTE=0.2,BOUNCE_SPEED=1.0,SLEEP_SPEED=0.05,SLEEP_TURN=0.05,SLEEP_TIME=0.5;
	static final int ITERATIONS=10,MAX_POINTS=4;

	final List<Body> bodies=new ArrayList<>();
	final List<Joint> joints=new ArrayList<>();
	/** cloths and soft bodies (Soft3D), stepped after the bodies */
	final List<Soft3D> softs=new ArrayList<>();
	double[] gravity={0,-9.81,0};
	private int nextId=1;
	/** Pairs touching after the last step, by key, in the order found */
	private Map<Key,Manifold> manifolds=new HashMap<>();
	private List<Manifold> touching=new ArrayList<>();
	/** Pairs that began and ended touching since the owner last read (and cleared) these lists (bodies a,b) */
	final List<Body[]> began=new ArrayList<>(),ended=new ArrayList<>();

	// ================================================================== shapes

	static final class Shape {
		static final int SPHERE=0,CAPSULE=1,HULL=2,MESH=3;
		final int kind;
		/** sphere and capsule radius; capsule: half the length of its middle segment, along Y */
		double radius,halfHeight;
		/** hull: points, faces (outward normal, offset, point loop) and the distinct edge directions */
		double[][] points;
		double[][] faceNormals;
		double[] faceOffsets;
		int[][] faces;
		int[][] edges;
		double[][] edgeDirs;
		/** half extents of the local bounding box (inertia of a hull) */
		double[] half=new double[3];
		/** a mesh (static ground only, may be concave, one-sided: a triangle stops what comes at its front, the side its
		 *  points run counter-clockwise from): its points, triangles, their normals and a tree of boxes round them */
		double[][] verts;
		int[][] tris;
		double[][] triNormals;
		Tree tree;
		/** the points where the body is now (kept while it stays put) */
		private double[][] worldVerts;
		private double[] worldPose;
		Shape(int kind){ this.kind=kind; }

		static Shape sphere(double r){ Shape s=new Shape(SPHERE); s.radius=Math.max(1e-4,r); s.half=new double[]{s.radius,s.radius,s.radius}; return s; }
		/** a capsule along Y: radius, full height (end to end) */
		static Shape capsule(double r,double height){
			Shape s=new Shape(CAPSULE); s.radius=Math.max(1e-4,r); s.halfHeight=Math.max(0,height/2-s.radius);
			s.half=new double[]{s.radius,s.halfHeight+s.radius,s.radius}; return s;
		}
		static Shape box(double w,double h,double d){
			double x=Math.max(1e-4,w/2),y=Math.max(1e-4,h/2),z=Math.max(1e-4,d/2);
			List<double[]> pts=new ArrayList<>();
			for(int i=0;i<8;i++)pts.add(new double[]{(i&1)==0?-x:x,(i&2)==0?-y:y,(i&4)==0?-z:z});
			return hull(pts);
		}
		/** the convex hull of up to 64 points (more are thinned evenly); null when they are all on one plane or fewer than 4 */
		static Shape hull(List<double[]> given){
			List<double[]> pts=new ArrayList<>();
			int step=Math.max(1,(given.size()+63)/64);
			for(int i=0;i<given.size();i+=step){
				double[] p=given.get(i);
				boolean dup=false;
				for(double[] q:pts)if(dist2(p,q)<1e-10){ dup=true; break; }
				if(!dup)pts.add(p.clone());
			}
			int n=pts.size();
			if(n<4)return null;
			double[] lo={1e30,1e30,1e30},hi={-1e30,-1e30,-1e30};
			for(double[] p:pts)for(int k=0;k<3;k++){ lo[k]=Math.min(lo[k],p[k]); hi[k]=Math.max(hi[k],p[k]); }
			double size=Math.max(hi[0]-lo[0],Math.max(hi[1]-lo[1],hi[2]-lo[2]));
			double eps=Math.max(1e-7,size*1e-6);
			List<double[]> normals=new ArrayList<>();
			List<Double> offsets=new ArrayList<>();
			for(int i=0;i<n;i++)for(int j=i+1;j<n;j++)for(int k=j+1;k<n;k++){
				double[] nn=cross(sub(pts.get(j),pts.get(i)),sub(pts.get(k),pts.get(i)));
				double len=len(nn);
				if(len<eps*eps)continue;
				scale(nn,1/len);
				double d=dot(nn,pts.get(i));
				boolean above=false,below=false;
				for(double[] p:pts){ double s=dot(nn,p)-d; if(s>eps)above=true; else if(s<-eps)below=true; if(above&&below)break; }
				if(above&&below)continue;
				if(above){ scale(nn,-1); d=-d; }
				boolean seen=false;
				for(int f=0;f<normals.size();f++)if(dot(normals.get(f),nn)>1-1e-9&&Math.abs(offsets.get(f)-d)<eps){ seen=true; break; }
				if(!seen){ normals.add(nn); offsets.add(d); }
			}
			if(normals.size()<4)return null;
			Shape s=new Shape(HULL);
			s.points=pts.toArray(new double[0][]);
			s.faceNormals=normals.toArray(new double[0][]);
			s.faceOffsets=new double[offsets.size()];
			s.faces=new int[normals.size()][];
			List<int[]> edges=new ArrayList<>();
			for(int f=0;f<normals.size();f++){
				double[] nn=normals.get(f); double d=offsets.get(f);
				s.faceOffsets[f]=d;
				List<Integer> on=new ArrayList<>();
				double[] c=new double[3];
				for(int i=0;i<n;i++)if(Math.abs(dot(nn,pts.get(i))-d)<=eps){ on.add(i); add(c,pts.get(i)); }
				scale(c,1.0/on.size());
				double[] u=sub(pts.get(on.get(0)),c); normalize(u);
				double[] w=cross(nn,u);
				final double[] cc=c;
				on.sort((a,b)->Double.compare(angle(pts.get(a),cc,u,w),angle(pts.get(b),cc,u,w)));
				int[] loop=new int[on.size()];
				for(int i=0;i<loop.length;i++)loop[i]=on.get(i);
				s.faces[f]=loop;
				for(int i=0;i<loop.length;i++){
					int a=loop[i],b=loop[(i+1)%loop.length];
					int lo2=Math.min(a,b),hi2=Math.max(a,b);
					boolean seen=false;
					for(int[] e:edges)if(e[0]==lo2&&e[1]==hi2){ seen=true; break; }
					if(!seen)edges.add(new int[]{lo2,hi2});
				}
			}
			s.edges=edges.toArray(new int[0][]);
			List<double[]> dirs=new ArrayList<>();
			for(int[] e:edges){
				double[] dir=sub(pts.get(e[1]),pts.get(e[0])); normalize(dir);
				boolean seen=false;
				for(double[] o:dirs)if(Math.abs(dot(o,dir))>1-1e-6){ seen=true; break; }
				if(!seen)dirs.add(dir);
			}
			s.edgeDirs=dirs.toArray(new double[0][]);
			for(double[] p:pts)for(int k=0;k<3;k++)s.half[k]=Math.max(s.half[k],Math.abs(p[k]));
			return s;
		}
		private static double angle(double[] p,double[] c,double[] u,double[] w){ double[] r=sub(p,c); return Math.atan2(dot(r,w),dot(r,u)); }

		/** a triangle mesh (points x,y,z…; triangles as point indices, counter-clockwise from the front); null when it has none */
		static Shape mesh(double[][] points,int[][] triangles){
			List<int[]> keep=new ArrayList<>();
			List<double[]> normals=new ArrayList<>();
			for(int[] t:triangles){
				if(t[0]<0||t[1]<0||t[2]<0||t[0]>=points.length||t[1]>=points.length||t[2]>=points.length)continue;
				double[] n=cross(sub(points[t[1]],points[t[0]]),sub(points[t[2]],points[t[0]]));
				double l=len(n);
				if(l<1e-12)continue;
				keep.add(t.clone()); normals.add(scaled(n,1/l));
			}
			if(keep.isEmpty())return null;
			Shape s=new Shape(MESH);
			s.verts=points; s.tris=keep.toArray(new int[0][]); s.triNormals=normals.toArray(new double[0][]);
			s.tree=new Tree(s.verts,s.tris);
			for(int k=0;k<3;k++)s.half[k]=Math.max(Math.abs(s.tree.lo[0][k]),Math.abs(s.tree.hi[0][k]));
			return s;
		}
		/** a triangle's three points in the world (the body where it is now) */
		double[][] worldTriangle(Body b,int t){
			double[] pose={b.position[0],b.position[1],b.position[2],b.rotation[0],b.rotation[1],b.rotation[2],b.rotation[3]};
			if(worldVerts==null||!java.util.Arrays.equals(pose,worldPose)){
				worldVerts=new double[verts.length][];
				worldPose=pose;
			}
			double[][] out=new double[3][];
			for(int i=0;i<3;i++){
				int v=tris[t][i];
				if(worldVerts[v]==null)worldVerts[v]=toWorld(b,verts[v]);
				out[i]=worldVerts[v];
			}
			return out;
		}
	}

	/** A tree of boxes round a mesh's triangles (local), for finding the few near a body or a ray */
	static final class Tree {
		final double[][] lo,hi;
		/** per node: the first triangle (in order) and how many (a leaf), or -1 and the index of its second child */
		final int[] first,count;
		final int[] order;
		private int used;
		Tree(double[][] v,int[][] tris){
			int n=tris.length;
			order=new int[n];
			for(int i=0;i<n;i++)order[i]=i;
			double[][] c=new double[n][];
			for(int i=0;i<n;i++){ c[i]=new double[3]; for(int k=0;k<3;k++)c[i][k]=(v[tris[i][0]][k]+v[tris[i][1]][k]+v[tris[i][2]][k])/3; }
			int nodes=Math.max(1,2*n);
			lo=new double[nodes][]; hi=new double[nodes][]; first=new int[nodes]; count=new int[nodes];
			build(v,tris,c,0,n);
		}
		private int build(double[][] v,int[][] tris,double[][] c,int from,int to){
			int node=used++;
			double[] l={1e30,1e30,1e30},h={-1e30,-1e30,-1e30};
			for(int i=from;i<to;i++)for(int p:tris[order[i]])for(int k=0;k<3;k++){ l[k]=Math.min(l[k],v[p][k]); h[k]=Math.max(h[k],v[p][k]); }
			lo[node]=l; hi[node]=h;
			if(to-from<=4){ first[node]=from; count[node]=to-from; return node; }
			int axis=0;
			for(int k=1;k<3;k++)if(h[k]-l[k]>h[axis]-l[axis])axis=k;
			final int ax=axis;
			Integer[] part=new Integer[to-from];
			for(int i=from;i<to;i++)part[i-from]=order[i];
			java.util.Arrays.sort(part,(x,y)->Double.compare(c[x][ax],c[y][ax]));
			for(int i=from;i<to;i++)order[i]=part[i-from];
			int mid=(from+to)/2;
			count[node]=-1;
			build(v,tris,c,from,mid);
			first[node]=build(v,tris,c,mid,to);
			return node;
		}
		/** the triangles whose boxes meet a box (local) */
		void near(double[] l,double[] h,List<Integer> out){ near(0,l,h,out); }
		private void near(int node,double[] l,double[] h,List<Integer> out){
			for(int k=0;k<3;k++)if(hi[node][k]<l[k]||lo[node][k]>h[k])return;
			if(count[node]>=0){ for(int i=0;i<count[node];i++)out.add(order[first[node]+i]); return; }
			near(node+1,l,h,out); near(first[node],l,h,out);
		}
		/** the triangles whose boxes a segment o→o+d (local) may cross */
		void along(double[] o,double[] d,List<Integer> out){ along(0,o,d,out); }
		private void along(int node,double[] o,double[] d,List<Integer> out){
			double t0=0,t1=1;
			for(int k=0;k<3;k++){
				if(Math.abs(d[k])<1e-15){ if(o[k]<lo[node][k]||o[k]>hi[node][k])return; continue; }
				double a=(lo[node][k]-o[k])/d[k],b=(hi[node][k]-o[k])/d[k];
				t0=Math.max(t0,Math.min(a,b)); t1=Math.min(t1,Math.max(a,b));
				if(t0>t1)return;
			}
			if(count[node]>=0){ for(int i=0;i<count[node];i++)out.add(order[first[node]+i]); return; }
			along(node+1,o,d,out); along(first[node],o,d,out);
		}
	}

	// ================================================================== bodies

	static final class Body {
		final int id;
		int type=DYNAMIC;
		Shape shape;
		double[] position=new double[3],rotation={0,0,0,1},velocity=new double[3],spin=new double[3];
		double mass=1,friction=0.5,bounce=0,damping=0.05;
		double invMass;
		double[] invInertia=new double[3];
		boolean awake=true;
		double still;
		/** what it stands for (a node) */
		Object owner;
		// per step
		double[][] invWorldInertia=new double[3][3];
		double[] lo=new double[3],hi=new double[3];
		double[][] worldPoints;
		/** what {@link #worldFaces} made from the worldPoints it names: a hull's face normals and offsets and its edge directions
		 *  turned into the world, and the middle of its points (each pair of hulls asked for them again before) */
		double[][] worldNormals,worldEdges;
		double[] worldOffsets,worldCentre;
		private double[][] facesFrom;
		/** several shapes, each at an offset in the body (null: the one shape at its centre) */
		List<Part> parts;
		/** a force (N) and a torque (N·m) acting every step, in the world's directions */
		double[] force=new double[3],torque=new double[3];
		/** which groups it is in (bits: group 1 is bit 0) and which it meets: two bodies touch when each meets the other's */
		long groups=1,meets=-1L;
		/** a character (§14.1): stays upright, walks at walk (m/s, along the ground) by its feet's grip, slides along walls,
		 *  steps up onto ledges up to stepHeight, stands on slopes up to maxSlope (radians); grounded after each step */
		boolean character;
		double[] walk=new double[3];
		double stepHeight=0.3,maxSlope=Math.toRadians(45);
		boolean grounded;
		Body(int id){ this.id=id; }

		List<Part> parts(){
			if(parts!=null&&!parts.isEmpty())return parts;
			List<Part> one=new ArrayList<>(1);
			one.add(new Part(shape,new double[3]));
			return one;
		}

		/** mass properties from the shapes: call after setting them, the mass and the type (the box round all the parts) */
		void update(){
			if(type!=DYNAMIC||(shape==null&&parts==null)||mass<=0){ invMass=0; invInertia=new double[3]; return; }
			invMass=1/mass;
			if(character){ invInertia=new double[3]; return; } // (never tips over)
			double[] I;
			List<Part> ps=parts();
			if(ps.size()==1&&ps.get(0).shape.kind==Shape.SPHERE&&len(ps.get(0).offset)==0){
				double v=0.4*mass*ps.get(0).shape.radius*ps.get(0).shape.radius; I=new double[]{v,v,v};
			}else{
				double[] h=new double[3];
				for(Part pt:ps)for(int k=0;k<3;k++)h[k]=Math.max(h[k],Math.abs(pt.offset[k])+pt.shape.half[k]);
				double x=2*h[0],y=2*h[1],z=2*h[2];
				I=new double[]{mass*(y*y+z*z)/12,mass*(x*x+z*z)/12,mass*(x*x+y*y)/12};
			}
			for(int k=0;k<3;k++)invInertia[k]=I[k]>0?1/I[k]:0;
		}
		/** the smallest half size of its shapes: a step longer than half of it may pass through a thin wall */
		double smallest(){
			double m=1e30;
			for(Part pt:parts())for(int k=0;k<3;k++)m=Math.min(m,pt.shape.half[k]);
			return Math.max(1e-3,m);
		}
		boolean moves(){ return type==DYNAMIC&&awake; }
		boolean meets(Body o){ return (meets&o.groups)!=0&&(o.meets&groups)!=0; }
		void wake(){ if(type==DYNAMIC&&!awake){ awake=true; still=0; } }
	}

	/** One shape of a body, at an offset from its centre (in the body) */
	static final class Part {
		final Shape shape;
		final double[] offset;
		Part(Shape shape,double[] offset){ this.shape=shape; this.offset=offset; }
	}

	Body add(Shape shape,int type){
		Body b=new Body(nextId++);
		b.shape=shape; b.type=type; b.update();
		bodies.add(b);
		return b;
	}
	void remove(Body b){
		bodies.remove(b);
		joints.removeIf(j->j.a==b||j.b==b);
		List<Manifold> keep=new ArrayList<>();
		for(Manifold m:touching){ if(m.a==b||m.b==b){ manifolds.remove(m.key); ended.add(new Body[]{m.a,m.b}); } else keep.add(m); }
		touching=keep;
	}

	/** Bodies touching b now */
	List<Body> touchingOf(Body b){
		List<Body> out=new ArrayList<>();
		for(Manifold m:touching){ if(m.a==b)out.add(m.b); else if(m.b==b)out.add(m.a); }
		return out;
	}

	/** A turning impulse (N·m·s, world axes) */
	static void turn(Body b,double[] impulse){
		if(b.type!=DYNAMIC||b.invMass==0)return;
		b.wake();
		b.invWorldInertia=worldInertia(b);
		add(b.spin,mul(b.invWorldInertia,impulse));
	}

	/** An impulse (N·s) at a world point (null: the centre) */
	static void push(Body b,double[] impulse,double[] at){
		if(b.type!=DYNAMIC||b.invMass==0)return;
		b.wake();
		for(int k=0;k<3;k++)b.velocity[k]+=impulse[k]*b.invMass;
		if(at!=null){
			b.invWorldInertia=worldInertia(b);
			double[] dw=mul(b.invWorldInertia,cross(sub(at,b.position),impulse));
			add(b.spin,dw);
		}
	}

	// ================================================================== the step

	/**
	 * Advances dt: in several smaller steps when something would move more than half its own size in one (up to 16), so
	 * a fast thing does not pass through a thin wall
	 */
	void step(double dt){
		// a force or a torque keeps its body awake
		for(Body b:bodies)if(b.type==DYNAMIC&&(len(b.force)>0||len(b.torque)>0))b.wake();
		for(Joint j:joints)if(j.drives()){ j.b.wake(); if(j.a!=null)j.a.wake(); } // (a running motor too)
		for(Body b:bodies)if(b.character&&walking(b))b.wake(); // (and a walking character)
		double most=0;
		for(Body b:bodies)if(b.moves())most=Math.max(most,len(b.velocity)*dt/b.smallest());
		int n=(int)Math.max(1,Math.min(64,Math.ceil(most/0.5)));
		for(int i=0;i<n;i++)stepOnce(dt/n);
		if(!softs.isEmpty()){ freshen(); Soft3D.stepAll(this,softs,dt); }
	}

	private void stepOnce(double dt){
		for(Body b:bodies){
			b.invWorldInertia=worldInertia(b);
			b.worldPoints=null;
			bounds(b);
		}
		// forces
		for(Body b:bodies){
			if(!b.moves())continue;
			for(int k=0;k<3;k++)b.velocity[k]+=(gravity[k]+b.force[k]*b.invMass)*dt;
			// a character in the air still steers towards its walk (a little)
			if(b.character&&!b.grounded){ double f=Math.min(1,dt*3); b.velocity[0]+=(b.walk[0]-b.velocity[0])*f; b.velocity[2]+=(b.walk[2]-b.velocity[2])*f; }
			if(b.torque[0]!=0||b.torque[1]!=0||b.torque[2]!=0)add(b.spin,scaled(mul(b.invWorldInertia,b.torque),dt));
			double f=1/(1+dt*b.damping);
			scale(b.velocity,f); scale(b.spin,f);
		}
		// contacts: the pairs whose boxes overlap, in the order of the bodies (as every pair was tried before: a body woken here
		// moves for the pairs after it)
		List<Manifold> found=new ArrayList<>(touching.size()+16);
		Map<Key,Manifold> byKey=new HashMap<>(Math.max(16,touching.size()*2));
		for(long pair:overlappingPairs()){
			Body a=bodies.get((int)(pair>>>32)),b=bodies.get((int)pair);
			if(a.type!=DYNAMIC&&b.type!=DYNAMIC)continue;
			if(!a.moves()&&!b.moves()&&!(a.type==KINEMATIC||b.type==KINEMATIC))continue;
			if(!a.meets(b)||jointedNoCollide(a,b))continue;
			boolean touched=false;
			for(Manifold m:collideParts(a,b)){
				Manifold old=manifolds.get(m.key);
				if(old!=null)m.warmFrom(old);
				found.add(m); byKey.put(m.key,m);
				touched=true;
			}
			// a moving body touching a sleeping one wakes it
			if(touched&&a.moves())b.wake();
			if(touched&&b.moves())a.wake();
		}
		// pairs that kept touching while both slept stay as they were
		java.util.Set<Body> inWorld=null;
		for(Manifold m:touching){
			if(byKey.containsKey(m.key)||m.a.moves()||m.b.moves())continue;
			if(inWorld==null){ inWorld=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()); inWorld.addAll(bodies); }
			if(inWorld.contains(m.a)&&inWorld.contains(m.b)){ found.add(m); byKey.put(m.key,m); }
		}
		// characters on their ground
		for(Body b:bodies)if(b.character)b.grounded=false;
		for(Manifold m:found){
			if(m.b.character&&m.normal[1]>=Math.cos(m.b.maxSlope)-1e-9)m.b.grounded=true;
			if(m.a.character&&-m.normal[1]>=Math.cos(m.a.maxSlope)-1e-9)m.a.grounded=true;
		}
		// touches begin and end per pair of bodies (whichever of their parts)
		java.util.LinkedHashMap<Long,Manifold> nowPairs=new java.util.LinkedHashMap<>(),wasPairs=new java.util.LinkedHashMap<>();
		for(Manifold m:found)nowPairs.putIfAbsent(m.pair,m);
		for(Manifold m:touching)wasPairs.putIfAbsent(m.pair,m);
		for(Manifold m:nowPairs.values())if(!wasPairs.containsKey(m.pair))began.add(new Body[]{m.a,m.b});
		for(Manifold m:wasPairs.values())if(!nowPairs.containsKey(m.pair))ended.add(new Body[]{m.a,m.b});
		// solve: contacts and joints together
		List<Manifold> active=new ArrayList<>();
		for(Manifold m:found)if(m.a.moves()||m.b.moves()){ m.prepare(dt); m.warmStart(); active.add(m); }
		List<Joint> moving=new ArrayList<>();
		for(Joint j:joints){
			if(j.b.moves()||(j.a!=null&&j.a.moves())){ if(j.a!=null)j.a.wake(); j.b.wake(); }
			if(j.b.moves()||(j.a!=null&&j.a.moves())){ j.prepare(dt); j.warmStart(); moving.add(j); }
		}
		for(int it=0;it<ITERATIONS;it++){
			for(Joint j:moving)j.solve();
			for(Manifold m:active)m.solve();
		}
		// integrate
		for(Body b:bodies){
			if(b.type==STATIC)continue;
			if(b.type==DYNAMIC&&!b.awake)continue;
			for(int k=0;k<3;k++)b.position[k]+=b.velocity[k]*dt;
			double[] q=b.rotation,w=b.spin;
			double[] dq={w[0]*q[3]+w[1]*q[2]-w[2]*q[1], -w[0]*q[2]+w[1]*q[3]+w[2]*q[0], w[0]*q[1]-w[1]*q[0]+w[2]*q[3], -w[0]*q[0]-w[1]*q[1]-w[2]*q[2]};
			for(int k=0;k<4;k++)q[k]+=0.5*dt*dq[k];
			double l=Math.sqrt(q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3]);
			for(int k=0;k<4;k++)q[k]/=l;
		}
		stepUp(found);
		for(Joint j:moving)if(j.overLimit()){ joints.remove(j); broken.add(j); }
		sleep(found,dt);
		manifolds=byKey; touching=found;
	}

	/** the places in bodies by the low x of their boxes, as the last step left them (a pile keeps its order from step to step) */
	private int[] sweep=new int[0];

	/**
	 * The pairs of bodies whose boxes overlap ({@link #overlap(Body,Body)}), each as (i&lt;&lt;32)|j with i&lt;j their places in
	 * bodies, in that order. Sweep and prune along x on last step's order (an insertion sort), so a pile of hundreds of bodies
	 * does not try every pair against every other. A box with NaN in it is tried against every other, as before.
	 */
	long[] overlappingPairs(){
		int n=bodies.size();
		if(sweep.length!=n){ sweep=new int[n]; for(int i=0;i<n;i++)sweep[i]=i; } // (any order of 0…n-1 will do to start from)
		int[] live=new int[n],odd=new int[n];
		int c=0,o=0;
		for(int k=0;k<n;k++){
			int i=sweep[k];
			Body b=bodies.get(i);
			boolean nan=false;
			for(int a=0;a<3;a++)if(Double.isNaN(b.lo[a])||Double.isNaN(b.hi[a]))nan=true;
			if(nan)odd[o++]=i; else live[c++]=i;
		}
		for(int k=1;k<c;k++){
			int v=live[k]; double x=bodies.get(v).lo[0];
			int j=k-1;
			while(j>=0&&bodies.get(live[j]).lo[0]>x){ live[j+1]=live[j]; j--; }
			live[j+1]=v;
		}
		System.arraycopy(live,0,sweep,0,c);
		System.arraycopy(odd,0,sweep,c,o);
		long[] out=new long[Math.max(16,2*n)];
		int count=0;
		for(int k=0;k<c;k++){
			int i=live[k];
			Body a=bodies.get(i);
			for(int q=k+1;q<c;q++){
				int j=live[q];
				Body b=bodies.get(j);
				if(b.lo[0]>a.hi[0])break; // (and every body after it)
				if(!overlap(a,b))continue;
				if(count==out.length)out=java.util.Arrays.copyOf(out,2*count);
				out[count++]=i<j?((long)i<<32)|j:((long)j<<32)|i;
			}
		}
		if(o>0){
			boolean[] isOdd=new boolean[n];
			for(int k=0;k<o;k++)isOdd[odd[k]]=true;
			for(int k=0;k<o;k++){
				int i=odd[k];
				for(int j=0;j<n;j++){
					if(j==i||isOdd[j]&&j<i)continue; // (two odd ones once)
					if(!overlap(bodies.get(i),bodies.get(j)))continue;
					if(count==out.length)out=java.util.Arrays.copyOf(out,2*count);
					out[count++]=i<j?((long)i<<32)|j:((long)j<<32)|i;
				}
			}
		}
		java.util.Arrays.sort(out,0,count);
		return java.util.Arrays.copyOf(out,count);
	}

	/** Joints that broke since the owner last read (and cleared) this list */
	final List<Joint> broken=new ArrayList<>();

	private static boolean walking(Body b){ return b.walk[0]!=0||b.walk[2]!=0; }

	/** A walking character against a low ledge climbs onto it (when there is ground there no higher than its stepHeight) */
	private void stepUp(List<Manifold> found){
		for(Body b:bodies){
			if(!b.character||!b.moves()||!b.grounded||!walking(b)||b.stepHeight<=0)continue;
			double[] dir={b.walk[0],0,b.walk[2]}; normalize(dir);
			double feet=b.lo[1]+0.02,cos=Math.cos(b.maxSlope);
			boolean blocked=false;
			for(Manifold m:found){
				if(m.a!=b&&m.b!=b)continue;
				double[] up=m.b==b?m.normal:scaled(m.normal,-1);
				if(up[1]>=cos-1e-9||dot(up,dir)>-0.3)continue;
				for(int i=0;i<m.count;i++)if(m.points[i][1]-feet<=b.stepHeight)blocked=true;
			}
			if(!blocked)continue;
			double reach=Math.max(b.hi[0]-b.lo[0],b.hi[2]-b.lo[2])/2+0.05;
			double[] from={b.position[0]+dir[0]*reach,feet+b.stepHeight+0.01,b.position[2]+dir[2]*reach};
			Hit h=rayCast(from,new double[]{0,-(b.stepHeight+0.01),0},b);
			if(h==null||h.normal[1]<cos||h.point[1]-feet<0.005)continue;
			b.position[1]+=h.point[1]-feet+0.005;
			if(b.velocity[1]<0)b.velocity[1]=0;
		}
	}

	// ================================================================== asking the world

	/** What a query found: the body, the world point and normal there, how far along (0 to 1) */
	static final class Hit {
		final Body body; final double[] point,normal; final double fraction;
		Hit(Body body,double[] point,double[] normal,double fraction){ this.body=body; this.point=point; this.normal=normal; this.fraction=fraction; }
	}

	/** where everything is now (a script may have moved bodies since the last step) */
	private void freshen(){
		for(Body b:bodies){ b.worldPoints=null; bounds(b); }
	}

	/** The first body a segment from o along travel (its length is how far) enters, skipping one body (null: none) */
	Hit rayCast(double[] o,double[] travel,Body skip){ return rayCast(o,travel,skip,-1L); }
	/** the same, looking only at the bodies in the groups of the mask (bit 0 = group 1) */
	Hit rayCast(double[] o,double[] travel,Body skip,long mask){
		freshen();
		Hit best=null;
		for(Body b:bodies){
			if(b==skip||(b.groups&mask)==0)continue;
			if(!segmentBox(o,travel,b.lo,b.hi))continue;
			for(Part pt:b.parts()){
				Hit h=rayShape(proxy(b,pt),o,travel);
				if(h!=null&&(best==null||h.fraction<best.fraction))best=new Hit(b,h.point,h.normal,h.fraction);
			}
		}
		for(Soft3D s:softs){
			if(s.self==skip||(s.groups&mask)==0)continue;
			Hit h=s.rayCast(o,travel);
			if(h!=null&&(best==null||h.fraction<best.fraction))best=h;
		}
		return best;
	}

	/** where everything is now, once before many {@link #rayCastStatic} (a script may have moved a static body) */
	void freshenForQueries(){ freshen(); }
	/**
	 * The first static body (ground, walls, buildings; meshes too) a segment from o along travel enters, or null: for 3D
	 * particles (PARTICLE-3D-SPEC-ja.md §5.3), many a step, so the bounds are not freshened here (freshenForQueries once a
	 * step); moving and soft bodies are left out (particles never meet them).
	 */
	Hit rayCastStatic(double[] o,double[] travel){
		Hit best=null;
		for(Body b:bodies){
			if(b.type!=STATIC||b.lo==null||!segmentBox(o,travel,b.lo,b.hi))continue;
			for(Part pt:b.parts()){
				Hit h=rayShape(proxy(b,pt),o,travel);
				if(h!=null&&(best==null||h.fraction<best.fraction))best=new Hit(b,h.point,h.normal,h.fraction);
			}
		}
		return best;
	}

	/** The first body a ball of radius r moving from o along travel touches (bodies it starts in are left out), or null */
	Hit sphereCast(double r,double[] o,double[] travel,Body skip){ return sphereCast(r,o,travel,skip,-1L); }
	Hit sphereCast(double r,double[] o,double[] travel,Body skip,long mask){
		freshen();
		List<Body> inStart=new ArrayList<>(touching(Shape.sphere(r),o,skip,mask));
		for(Body b:bodies)if((b.groups&mask)==0&&!inStart.contains(b))inStart.add(b); // (bodies of other groups: as if not there)
		for(Soft3D s:softs)if((s.groups&mask)==0&&!inStart.contains(s.self))inStart.add(s.self);
		double l=len(travel);
		int n=(int)Math.max(1,Math.min(4096,Math.ceil(l/(r*0.5))));
		double before=0;
		for(int i=1;i<=n;i++){
			double t=(double)i/n;
			if(touchAt(r,o,travel,t,skip,inStart)==null){ before=t; continue; }
			double lo=before,hi=t;
			for(int k=0;k<14;k++){ double mid=(lo+hi)/2; if(touchAt(r,o,travel,mid,skip,inStart)==null)lo=mid; else hi=mid; }
			Object[] hit=touchAt(r,o,travel,hi,skip,inStart);
			Manifold m=(Manifold)hit[1];
			return new Hit((Body)hit[0],m.points[0].clone(),m.normal.clone(),hi);
		}
		return null;
	}
	private Object[] touchAt(double r,double[] o,double[] travel,double t,Body skip,List<Body> leave){
		Body ball=probe(Shape.sphere(r),sumv(o,scaled(travel,t)));
		for(Body b:bodies){
			if(b==skip||leave.contains(b)||!overlap(b,ball))continue;
			List<Manifold> ms=collideParts(b,ball);
			if(!ms.isEmpty())return new Object[]{b,ms.get(0)};
		}
		for(Soft3D s:softs){
			if(s.self==skip||leave.contains(s.self)||!s.touches(ball))continue;
			// its particle nearest the ball's centre
			int near=0; double nd=1e30;
			for(int i=0;i<s.count;i++){ double d=dist2(ball.position,new double[]{s.x[3*i],s.x[3*i+1],s.x[3*i+2]}); if(d<nd){ nd=d; near=i; } }
			double[] p={s.x[3*near],s.x[3*near+1],s.x[3*near+2]};
			Manifold m=new Manifold(s.self,ball);
			m.normal=sub(ball.position,p); normalize(m.normal);
			if(len(m.normal)==0)m.normal=new double[]{0,1,0};
			m.add(p,0);
			return new Object[]{s.self,m};
		}
		return null;
	}

	/** The bodies a ball (a sphere) or a box (box: a box shape) at a place touches, in the order they were made */
	List<Body> touching(Shape shape,double[] at,Body skip){ return touching(shape,at,skip,-1L); }
	List<Body> touching(Shape shape,double[] at,Body skip,long mask){
		freshen();
		Body q=probe(shape,at);
		List<Body> out=new ArrayList<>();
		for(Body b:bodies)if(b!=skip&&(b.groups&mask)!=0&&overlap(b,q)&&!collideParts(b,q).isEmpty())out.add(b);
		bounds(q);
		for(Soft3D s:softs){
			if(s.self==skip||(s.groups&mask)==0)continue;
			boolean apart=false;
			for(int k=0;k<3;k++)if(q.hi[k]<s.lo[k]||q.lo[k]>s.hi[k])apart=true;
			if(!apart&&s.touches(q))out.add(s.self);
		}
		return out;
	}
	private static Body probe(Shape shape,double[] at){
		Body q=new Body(0);
		q.shape=shape; q.type=STATIC; q.position=at.clone();
		bounds(q);
		return q;
	}

	private static boolean segmentBox(double[] o,double[] d,double[] lo,double[] hi){
		double t0=0,t1=1;
		for(int k=0;k<3;k++){
			if(Math.abs(d[k])<1e-15){ if(o[k]<lo[k]||o[k]>hi[k])return false; continue; }
			double a=(lo[k]-o[k])/d[k],c=(hi[k]-o[k])/d[k];
			t0=Math.max(t0,Math.min(a,c)); t1=Math.min(t1,Math.max(a,c));
			if(t0>t1)return false;
		}
		return true;
	}

	/** a segment against one shape where it is (a part's proxy): where it enters it, or null (also when it starts inside) */
	static Hit rayShape(Body q,double[] o,double[] travel){
		Shape s=q.shape;
		double[] lo=inverseRotate(q.rotation,sub(o,q.position)),ld=inverseRotate(q.rotation,travel);
		double best=2; double[] bn=null;
		switch(s.kind){
			case Shape.SPHERE,Shape.CAPSULE->{
				// the middle (a capsule's side), then the end balls
				double r=s.radius,h=s.halfHeight;
				if(h>0){
					double a=ld[0]*ld[0]+ld[2]*ld[2],b=lo[0]*ld[0]+lo[2]*ld[2],c=lo[0]*lo[0]+lo[2]*lo[2]-r*r;
					if(c<0&&Math.abs(lo[1])<=h)return null; // (inside)
					if(a>1e-18){
						double disc=b*b-a*c;
						if(disc>=0){
							double t=(-b-Math.sqrt(disc))/a;
							double y=lo[1]+ld[1]*t;
							if(t>=0&&t<=1&&Math.abs(y)<=h){ best=t; bn=new double[]{lo[0]+ld[0]*t,0,lo[2]+ld[2]*t}; }
						}
					}
				}
				for(int end=-1;end<=1;end+=2){
					double[] c={0,end*h,0};
					double[] oc=sub(lo,c);
					double a=dot(ld,ld),b=dot(oc,ld),cc=dot(oc,oc)-r*r;
					if(cc<0)return null; // (inside)
					double disc=b*b-a*cc;
					if(a<1e-18||disc<0)continue;
					double t=(-b-Math.sqrt(disc))/a;
					if(t>=0&&t<=1&&t<best){ best=t; bn=sub(sumv(lo,scaled(ld,t)),c); }
				}
			}
			case Shape.HULL->{
				double enter=-1e30,exit=1e30; double[] en=null;
				for(int f=0;f<s.faceNormals.length;f++){
					double[] fn=s.faceNormals[f];
					double denom=dot(fn,ld),dist=s.faceOffsets[f]-dot(fn,lo);
					if(Math.abs(denom)<1e-15){ if(dist<0)return null; continue; }
					double t=dist/denom;
					if(denom<0){ if(t>enter){ enter=t; en=fn; } }
					else exit=Math.min(exit,t);
				}
				if(enter>exit||en==null||enter<0||enter>1)return null; // (missed, inside, or not reached)
				best=enter; bn=en.clone();
			}
			case Shape.MESH->{
				List<Integer> near=new ArrayList<>();
				s.tree.along(lo,ld,near);
				for(int t:near){
					double[] n=s.triNormals[t];
					if(dot(n,ld)>=0)continue; // (from behind)
					double[] p0=s.verts[s.tris[t][0]],p1=s.verts[s.tris[t][1]],p2=s.verts[s.tris[t][2]];
					double[] e1=sub(p1,p0),e2=sub(p2,p0),pv=cross(ld,e2);
					double det=dot(e1,pv);
					if(Math.abs(det)<1e-18)continue;
					double[] tv=sub(lo,p0);
					double u=dot(tv,pv)/det;
					if(u<0||u>1)continue;
					double[] qv=cross(tv,e1);
					double v=dot(ld,qv)/det;
					if(v<0||u+v>1)continue;
					double tt=dot(e2,qv)/det;
					if(tt>=0&&tt<=1&&tt<best){ best=tt; bn=n.clone(); }
				}
			}
			default->{}
		}
		if(bn==null||best>1)return null;
		normalize(bn);
		return new Hit(null,sumv(o,scaled(travel,best)),rotate(q.rotation,bn),best);
	}

	/** Groups of dynamic bodies touching each other sleep together when all have been slow for SLEEP_TIME */
	private void sleep(List<Manifold> found,double dt){
		int n=bodies.size();
		Map<Body,Integer> index=new HashMap<>();
		for(int i=0;i<n;i++)index.put(bodies.get(i),i);
		int[] parent=new int[n];
		for(int i=0;i<n;i++)parent[i]=i;
		List<Body[]> links=new ArrayList<>();
		for(Manifold m:found)links.add(new Body[]{m.a,m.b});
		for(Joint j:joints)if(j.a!=null)links.add(new Body[]{j.a,j.b});
		for(Body[] l:links){
			if(l[0].type!=DYNAMIC||l[1].type!=DYNAMIC)continue;
			int x=find(parent,index.get(l[0])),y=find(parent,index.get(l[1]));
			if(x!=y)parent[Math.max(x,y)]=Math.min(x,y);
		}
		for(Body b:bodies){
			if(!b.moves())continue;
			if(len(b.velocity)<SLEEP_SPEED&&len(b.spin)<SLEEP_TURN&&len(b.force)==0&&len(b.torque)==0&&!driven(b))b.still+=dt; else b.still=0;
		}
		boolean[] restless=new boolean[n];
		for(int i=0;i<n;i++){ Body b=bodies.get(i); if(b.moves()&&b.still<SLEEP_TIME)restless[find(parent,i)]=true; }
		for(int i=0;i<n;i++){
			Body b=bodies.get(i);
			if(!b.moves()||restless[find(parent,i)])continue;
			b.awake=false; b.velocity=new double[3]; b.spin=new double[3];
		}
	}
	/** a body a running motor turns or moves (it does not sleep) */
	private boolean driven(Body b){
		if(b.character&&walking(b))return true;
		for(Joint j:joints)if(j.drives()&&(j.b==b||j.a==b))return true;
		return false;
	}
	private static int find(int[] p,int i){ while(p[i]!=i){ p[i]=p[p[i]]; i=p[i]; } return i; }

	// ================================================================== joints

	static final int FIXED=1,HINGE=2,BALL=3,SLIDER=4,DISTANCE=5;

	/**
	 * Joins b to a (null: the world) at a world point, with an axis for a hinge and a slider (world). Taken as they are now:
	 * the point stays together, a fixed or hinged pair keeps how they are turned (but for the hinge's axis), a slider moves
	 * along its axis only, a distance joint keeps the distance between the point and b's place.
	 */
	Joint join(int type,Body a,Body b,double[] point,double[] axis){
		Joint j=new Joint(type,a,b,point,axis==null?new double[]{0,1,0}:axis);
		joints.add(j);
		b.wake(); if(a!=null)a.wake();
		return j;
	}
	private boolean jointedNoCollide(Body a,Body b){
		for(Joint j:joints)if((j.a==a&&j.b==b)||(j.a==b&&j.b==a))return true;
		return false;
	}

	static final class Joint {
		final int type;
		final Body a,b;
		/** the point in a's frame (the world's when a is null) and in b's; the axis in a's frame */
		final double[] localA,localB,axisA;
		/** b turned against a as joined (a's inverse rotation times b's) */
		final double[] rest;
		final double length;
		// impulses kept from the last step (warm start)
		private double[] pointImpulse=new double[3],turnImpulse=new double[3];
		private final double[] rowImpulse=new double[2];
		private double lengthImpulse;
		/** limits (a hinge: radians round its axis; a slider: metres along it; a distance joint: the length) and a motor
		 *  (radians or metres a second, at most this torque or force) */
		boolean limited,motorOn;
		double lower,upper,motorSpeed,motorMax;
		private double lowerImpulse,upperImpulse,motorImpulse,dt;
		void setLimits(double lo,double hi){ limited=true; lower=Math.min(lo,hi); upper=Math.max(lo,hi); }
		void clearLimits(){ limited=false; lowerImpulse=upperImpulse=0; }
		void setMotor(double speed,double max){ motorOn=true; motorSpeed=speed; motorMax=Math.max(0,max); }
		void clearMotor(){ motorOn=false; motorImpulse=0; spinMotor=null; }
		/** a ball joint: how far b's axis may lean from a's (radians; NaN: as far as it likes); its twist uses the limits */
		double cone=Double.NaN;
		/** a ball joint's motor: the spin it aims at (radians a second, in a's frame), at most motorMax N·m */
		double[] spinMotor;
		void setSpinMotor(double[] spin,double max){ spinMotor=spin.clone(); motorMax=Math.max(0,max); motorOn=false; }
		/** a spring (hertz, damping ratio) pulling it back to how it was joined along the way it may move: a hinge's angle, a
		 *  slider's travel, a distance joint's length, a ball or fixed joint's turn (0 hertz: none) */
		double springHertz,springDamping;
		void setSpring(double hertz,double damping){ springHertz=Math.max(0,hertz); springDamping=Math.max(0,damping); }
		/** the force (N) and torque (N·m) that break it (0: never) */
		double breakForce,breakTorque;
		/** whether a motor drives it (keeps its bodies awake) */
		boolean drives(){
			if(spinMotor!=null)return motorMax>0&&len(spinMotor)>0;
			return motorOn&&motorMax>0&&motorSpeed!=0;
		}
		/** b's axis (a ball joint's twist axis) in b's frame */
		private double[] axisB;
		private double coneImpulse;
		private final double[] springImpulse=new double[3],spinImpulse=new double[3];
		// prepared
		private double[] ra,rb,pa,pb,hingeAxis,t1,t2;
		private double[][] ka;
		private double beta;

		Joint(int type,Body a,Body b,double[] point,double[] axis){
			this.type=type; this.a=a; this.b=b;
			localA=a==null?point.clone():inverseRotate(a.rotation,sub(point,a.position));
			localB=type==DISTANCE?new double[3]:inverseRotate(b.rotation,sub(point,b.position));
			double[] ax=axis.clone(); normalize(ax);
			axisA=a==null?ax:inverseRotate(a.rotation,ax);
			double[] qa=a==null?new double[]{0,0,0,1}:a.rotation;
			rest=quatMul(conj(qa),b.rotation);
			axisB=inverseRotate(b.rotation,ax);
			length=type==DISTANCE?len(sub(b.position,point)):0;
		}
		private double[] qa(){ return a==null?new double[]{0,0,0,1}:a.rotation; }
		private double invMassA(){ return a==null||!a.moves()?0:a.invMass; }
		private double[][] invIA(){ return a==null||!a.moves()?new double[3][3]:a.invWorldInertia; }
		private double invMassB(){ return b.moves()?b.invMass:0; }
		private double[][] invIB(){ return b.moves()?b.invWorldInertia:new double[3][3]; }
		private double[] velA(double[] r){ return a==null?new double[3]:sumv(a.velocity,cross(a.spin,r)); }
		private double[] velB(double[] r){ return sumv(b.velocity,cross(b.spin,r)); }
		private double[] spinA(){ return a==null?new double[3]:a.spin; }

		void prepare(double dt){
			this.dt=dt;
			beta=0.2/dt;
			pa=a==null?localA.clone():toWorld(a,localA);
			pb=toWorld(b,localB);
			ra=a==null?new double[3]:sub(pa,a.position);
			rb=sub(pb,b.position);
			hingeAxis=rotate(qa(),axisA);
			t1=perpendicular(hingeAxis); t2=cross(hingeAxis,t1);
			// the point's 3x3 mass: (mA+mB)·1 - [ra]IA[ra] - [rb]IB[rb]
			double[][] k=new double[3][3];
			double m=invMassA()+invMassB();
			for(int i=0;i<3;i++)k[i][i]=m;
			addSkewTerm(k,ra,invIA()); addSkewTerm(k,rb,invIB());
			ka=k;
		}
		void warmStart(){
			// (a limit's push of the last step only while it is still against the limit: else it would push back off it)
			lowerImpulse=0; upperImpulse=0; // (limits start afresh each step: they are speculative)
			coneImpulse=0; java.util.Arrays.fill(springImpulse,0); java.util.Arrays.fill(spinImpulse,0);
			if(type!=DISTANCE&&type!=SLIDER)applyPoint(pointImpulse);
			if(type==FIXED||type==SLIDER)applyTurn(turnImpulse);
			if(type==HINGE){ applyTurn(scaled(t1,rowImpulse[0])); applyTurn(scaled(t2,rowImpulse[1])); }
			if(type==SLIDER){ applyLinear(t1,rowImpulse[0]); applyLinear(t2,rowImpulse[1]); }
			if(type==DISTANCE){ double[] n=sub(pb,pa); normalize(n); applyLinear(n,lengthImpulse+lowerImpulse-upperImpulse+motorImpulse); }
			if(type==HINGE)applyTurn(scaled(hingeAxis,motorImpulse+lowerImpulse-upperImpulse));
			if(type==SLIDER)applyLinear(hingeAxis,motorImpulse+lowerImpulse-upperImpulse);
		}
		/** a hinge's angle round its axis since it was joined (radians, -π to π) */
		double angle(){
			double[] e=quatMul(quatMul(conj(qa()),b.rotation),conj(rest));
			return 2*Math.atan2(dot(new double[]{e[0],e[1],e[2]},axisA),e[3]);
		}
		/** a slider's travel along its axis since it was joined (metres) */
		double travel(){ return dot(hingeAxis,sub(pb,pa)); }
		/** a limit and a motor along one direction: angular (a hinge) or at the points (a slider, a distance joint) */
		private void limitsAndMotor(double[] dir,boolean angular,double now){
			double k=angular?dot(dir,mul(sum3(invIA(),invIB()),dir)):linearMass(dir);
			if(k<1e-12)return;
			java.util.function.DoubleSupplier speed=()->angular?dot(dir,sub(b.spin,spinA())):dot(dir,sub(velB(rb),velA(ra)));
			java.util.function.DoubleConsumer push=l->{ if(angular)applyTurn(scaled(dir,l)); else applyLinear(dir,l); };
			if(motorOn){
				double lambda=(motorSpeed-speed.getAsDouble())/k;
				double max=motorMax*dt,was=motorImpulse;
				motorImpulse=Math.max(-max,Math.min(max,motorImpulse+lambda));
				push.accept(motorImpulse-was);
			}
			// limits as speeds: towards a limit no faster than reaches it this step (no overshoot, so nothing to push back
			// later); past it, a little back
			if(limited){
				double gap=now-lower,least=gap>=0?-gap/dt:-beta*gap*0.5;
				double lambda=(least-speed.getAsDouble())/k;
				double was=lowerImpulse;
				lowerImpulse=Math.max(0,lowerImpulse+lambda);
				push.accept(lowerImpulse-was);
				gap=upper-now;
				double most=gap>=0?gap/dt:beta*gap*0.5;
				lambda=(speed.getAsDouble()-most)/k;
				was=upperImpulse;
				upperImpulse=Math.max(0,upperImpulse+lambda);
				push.accept(-(upperImpulse-was));
			}
		}
		void solve(){
			// the point stays together (fixed, hinge, ball)
			if(type==FIXED||type==HINGE||type==BALL){
				double[] cdot=sub(velB(rb),velA(ra));
				double[] err=sub(pb,pa);
				double[] rhs=new double[3];
				for(int i=0;i<3;i++)rhs[i]=-(cdot[i]+beta*err[i]);
				double[] imp=solve3(ka,rhs);
				add(pointImpulse,imp);
				applyPoint(imp);
			}
			// how they are turned (fixed, slider: all of it; hinge: but for its axis)
			double[] werr=turnError();
			if(type==SLIDER||(type==FIXED&&springHertz<=0)){
				double[] cdot=sub(b.spin,spinA());
				double[][] k=sum3(invIA(),invIB());
				double[] rhs=new double[3];
				for(int i=0;i<3;i++)rhs[i]=-(cdot[i]+beta*werr[i]);
				double[] imp=solve3(k,rhs);
				add(turnImpulse,imp);
				applyTurn(imp);
			}
			if(type==HINGE){
				for(int r=0;r<2;r++){
					double[] t=r==0?t1:t2;
					double cdot=dot(t,sub(b.spin,spinA()));
					double k=dot(t,mul(sum3(invIA(),invIB()),t));
					if(k<1e-12)continue;
					double lambda=-(cdot+beta*dot(t,werr))/k;
					rowImpulse[r]+=lambda;
					applyTurn(scaled(t,lambda));
				}
				if(limited||motorOn)limitsAndMotor(hingeAxis,true,angle());
			}
			// a slider: no sideways movement of the point
			if(type==SLIDER){
				double[] d=sub(pb,pa);
				for(int r=0;r<2;r++){
					double[] t=r==0?t1:t2;
					double lambda=-(dot(t,sub(velB(rb),velA(ra)))+beta*dot(t,d))/linearMass(t);
					rowImpulse[r]+=lambda;
					applyLinear(t,lambda);
				}
				if(limited||motorOn)limitsAndMotor(hingeAxis,false,travel());
			}
			// a ball joint: how far it leans (cone), how far it twists (limits), a motor spinning it
			if(type==BALL){
				double[] wa=rotate(qa(),axisA),wb=rotate(b.rotation,axisB);
				if(!Double.isNaN(cone)){
					double[] n=cross(wa,wb);
					double l=len(n);
					if(l>1e-9){
						scale(n,1/l);
						double lean=Math.atan2(l,dot(wa,wb));
						double k=dot(n,mul(sum3(invIA(),invIB()),n));
						if(k>1e-12){
							double gap=cone-lean,most=gap>=0?gap/dt:beta*gap*0.5;
							double lambda=(dot(n,sub(b.spin,spinA()))-most)/k;
							double was=coneImpulse;
							coneImpulse=Math.max(0,coneImpulse+lambda);
							applyTurn(scaled(n,-(coneImpulse-was)));
						}
					}
				}
				if(limited){ double[] tw=sumv(wa,wb); normalize(tw); limitsAndMotor(tw,true,angle()); }
				if(spinMotor!=null&&motorMax>0){
					double[] target=rotate(qa(),spinMotor);
					double[] imp=solve3(sum3(invIA(),invIB()),sub(target,sub(b.spin,spinA())));
					double[] acc=sumv(spinImpulse,imp);
					double l=len(acc),max=motorMax*dt;
					if(l>max)acc=scaled(acc,max/l);
					applyTurn(sub(acc,spinImpulse));
					System.arraycopy(acc,0,spinImpulse,0,3);
				}
			}
			if(springHertz>0)spring();
			// a distance joint: the distance stays
			if(type==DISTANCE){
				double[] d=sub(pb,pa);
				double l=len(d);
				if(l<1e-9)return;
				double[] n=scaled(d,1/l);
				// limits: a rope (free between them); without: the length it was joined at
				if(limited||motorOn)limitsAndMotor(n,false,l);
				if(!limited&&springHertz<=0){
					double lambda=-(dot(n,sub(velB(rb),velA(ra)))+beta*(l-length))/linearMass(n);
					lengthImpulse+=lambda;
					applyLinear(n,lambda);
				}
			}
		}
		/** a soft pull back to how it was joined (Box2D's soft step: a stiffness and damping from hertz and a ratio) */
		private void spring(){
			double w=2*Math.PI*springHertz,z=springDamping,h=dt;
			double a1=2*z+h*w,bias=w/a1,a2=h*w*a1,a3=1/(1+a2),massScale=a2*a3,impulseScale=a3;
			if(type==HINGE||type==SLIDER||type==DISTANCE){
				boolean angular=type==HINGE;
				double[] dir; double c;
				if(type==DISTANCE){ dir=sub(pb,pa); double l=len(dir); if(l<1e-9)return; dir=scaled(dir,1/l); c=l-length; }
				else{ dir=hingeAxis; c=angular?angle():travel(); }
				double k=angular?dot(dir,mul(sum3(invIA(),invIB()),dir)):linearMass(dir);
				if(k<1e-12)return;
				double cdot=angular?dot(dir,sub(b.spin,spinA())):dot(dir,sub(velB(rb),velA(ra)));
				double lambda=-massScale*(cdot+bias*c)/k-impulseScale*springImpulse[0];
				springImpulse[0]+=lambda;
				if(angular)applyTurn(scaled(dir,lambda)); else applyLinear(dir,lambda);
				return;
			}
			// a ball or fixed joint: its whole turn, axis by axis
			double[] e=turnError();
			for(int i=0;i<3;i++){
				double[] dir=new double[3]; dir[i]=1;
				double k=dot(dir,mul(sum3(invIA(),invIB()),dir));
				if(k<1e-12)continue;
				double lambda=-massScale*(sub(b.spin,spinA())[i]+bias*e[i])/k-impulseScale*springImpulse[i];
				springImpulse[i]+=lambda;
				applyTurn(scaled(dir,lambda));
			}
		}
		/** whether this step's force or torque was more than breaks it */
		boolean overLimit(){
			if(breakForce<=0&&breakTorque<=0)return false;
			double f=0,t=0;
			switch(type){
				case FIXED->{ f=len(pointImpulse); t=springHertz>0?len(springImpulse):len(turnImpulse); }
				case HINGE->{ f=len(pointImpulse); t=Math.hypot(rowImpulse[0],rowImpulse[1]); }
				case BALL->f=len(pointImpulse);
				case SLIDER->{ f=Math.hypot(rowImpulse[0],rowImpulse[1]); t=len(turnImpulse); }
				case DISTANCE->f=Math.abs(lengthImpulse)+lowerImpulse+upperImpulse+Math.abs(springImpulse[0]);
				default->{}
			}
			return (breakForce>0&&f/dt>breakForce)||(breakTorque>0&&t/dt>breakTorque);
		}
		/** how far b is turned from where it was joined, as a rotation vector (world); a hinge's own axis left out */
		private double[] turnError(){
			double[] now=quatMul(conj(qa()),b.rotation);
			double[] e=quatMul(now,conj(rest)); // (in a's frame)
			double sgn=e[3]<0?-1:1;
			double[] v=rotate(qa(),new double[]{2*sgn*e[0],2*sgn*e[1],2*sgn*e[2]});
			if(type==HINGE){ double along=dot(v,hingeAxis); v=sub(v,scaled(hingeAxis,along)); }
			return v;
		}
		private double linearMass(double[] n){
			double k=invMassA()+invMassB();
			double[] ca=cross(ra,n),cb=cross(rb,n);
			k+=dot(ca,mul(invIA(),ca))+dot(cb,mul(invIB(),cb));
			return Math.max(1e-12,k);
		}
		private void applyPoint(double[] p){
			if(a!=null&&a.moves()){ for(int k=0;k<3;k++)a.velocity[k]-=p[k]*a.invMass; double[] dw=mul(a.invWorldInertia,cross(ra,p)); for(int k=0;k<3;k++)a.spin[k]-=dw[k]; }
			if(b.moves()){ for(int k=0;k<3;k++)b.velocity[k]+=p[k]*b.invMass; add(b.spin,mul(b.invWorldInertia,cross(rb,p))); }
		}
		private void applyLinear(double[] n,double lambda){ applyPoint(scaled(n,lambda)); }
		private void applyTurn(double[] l){
			if(a!=null&&a.moves()){ double[] dw=mul(a.invWorldInertia,l); for(int k=0;k<3;k++)a.spin[k]-=dw[k]; }
			if(b.moves())add(b.spin,mul(b.invWorldInertia,l));
		}
	}

	/** k += -[r]·I·[r] (the point mass term of r against a world inverse inertia) */
	private static void addSkewTerm(double[][] k,double[] r,double[][] I){
		double[][] s={{0,-r[2],r[1]},{r[2],0,-r[0]},{-r[1],r[0],0}};
		for(int i=0;i<3;i++)for(int j=0;j<3;j++){
			double v=0;
			for(int x=0;x<3;x++)for(int y=0;y<3;y++)v+=s[i][x]*I[x][y]*s[y][j];
			k[i][j]-=v;
		}
	}
	private static double[][] sum3(double[][] a,double[][] b){
		double[][] o=new double[3][3];
		for(int i=0;i<3;i++)for(int j=0;j<3;j++)o[i][j]=a[i][j]+b[i][j];
		return o;
	}
	/** x with k·x = r (a 3x3 system; 0 where it has no answer) */
	static double[] solve3(double[][] k,double[] r){
		double a=k[0][0],b=k[0][1],c=k[0][2],d=k[1][0],e=k[1][1],f=k[1][2],g=k[2][0],h=k[2][1],i=k[2][2];
		double det=a*(e*i-f*h)-b*(d*i-f*g)+c*(d*h-e*g);
		if(Math.abs(det)<1e-18)return new double[3];
		double[][] inv={{(e*i-f*h)/det,(c*h-b*i)/det,(b*f-c*e)/det},{(f*g-d*i)/det,(a*i-c*g)/det,(c*d-a*f)/det},{(d*h-e*g)/det,(b*g-a*h)/det,(a*e-b*d)/det}};
		return mul(inv,r);
	}
	static double[] quatMul(double[] a,double[] b){
		return new double[]{a[3]*b[0]+a[0]*b[3]+a[1]*b[2]-a[2]*b[1],a[3]*b[1]-a[0]*b[2]+a[1]*b[3]+a[2]*b[0],
			a[3]*b[2]+a[0]*b[1]-a[1]*b[0]+a[2]*b[3],a[3]*b[3]-a[0]*b[0]-a[1]*b[1]-a[2]*b[2]};
	}
	static double[] conj(double[] q){ return new double[]{-q[0],-q[1],-q[2],q[3]}; }
	static double[] inverseRotate(double[] q,double[] v){ return rotate(conj(q),v); }

	// ================================================================== geometry of a body in the world

	static double[][] worldInertia(Body b){
		double[][] R=rotationMatrix(b.rotation);
		double[][] out=new double[3][3];
		for(int i=0;i<3;i++)for(int j=0;j<3;j++){
			double s=0;
			for(int k=0;k<3;k++)s+=R[i][k]*b.invInertia[k]*R[j][k];
			out[i][j]=s;
		}
		return out;
	}
	private static void bounds(Body b){
		for(int k=0;k<3;k++){ b.lo[k]=1e30; b.hi[k]=-1e30; }
		for(Part pt:b.parts())partBounds(proxy(b,pt),b.lo,b.hi);
		for(int k=0;k<3;k++){ b.lo[k]-=0.02; b.hi[k]+=0.02; }
	}
	/** widens lo,hi round one shape where it is (a part's proxy) */
	private static void partBounds(Body q,double[] lo,double[] hi){
		Shape s=q.shape;
		if(s.kind==Shape.HULL){
			for(double[] p:worldPoints(q))for(int k=0;k<3;k++){ lo[k]=Math.min(lo[k],p[k]); hi[k]=Math.max(hi[k],p[k]); }
		}else if(s.kind==Shape.MESH){
			for(int i=0;i<8;i++){
				double[] c={(i&1)==0?s.tree.lo[0][0]:s.tree.hi[0][0],(i&2)==0?s.tree.lo[0][1]:s.tree.hi[0][1],(i&4)==0?s.tree.lo[0][2]:s.tree.hi[0][2]};
				double[] p=toWorld(q,c);
				for(int k=0;k<3;k++){ lo[k]=Math.min(lo[k],p[k]); hi[k]=Math.max(hi[k],p[k]); }
			}
		}else{
			double[] a=capsuleEnd(q,1),c=capsuleEnd(q,-1);
			for(int k=0;k<3;k++){ lo[k]=Math.min(lo[k],Math.min(a[k],c[k])-s.radius); hi[k]=Math.max(hi[k],Math.max(a[k],c[k])+s.radius); }
		}
	}
	/** A part as a body of its own (the shape where it is in the world), for the shape-to-shape tests */
	static Body proxy(Body b,Part pt){
		if(b.parts==null||b.parts.isEmpty())return b;
		Body q=new Body(b.id);
		q.shape=pt.shape; q.rotation=b.rotation;
		q.position=sumv(b.position,rotate(b.rotation,pt.offset));
		return q;
	}
	/** The contacts of two bodies, one set per pair of their parts that touch */
	static List<Manifold> collideParts(Body a,Body b){
		List<Manifold> out=new ArrayList<>();
		List<Part> pa=a.parts(),pb=b.parts();
		for(int i=0;i<pa.size();i++)for(int j=0;j<pb.size();j++){
			boolean meshA=pa.get(i).shape.kind==Shape.MESH,meshB=pb.get(j).shape.kind==Shape.MESH;
			if(meshA&&meshB)continue;
			if(meshA||meshB){
				// a mesh: a set of contacts per triangle touched (normal from the mesh), turned to run from a to b
				Body mesh=meshA?proxy(a,pa.get(i)):proxy(b,pb.get(j)),other=meshA?proxy(b,pb.get(j)):proxy(a,pa.get(i));
				for(Object[] hit:meshContacts(mesh,other)){
					int t=(Integer)hit[0]; Manifold m=(Manifold)hit[1];
					Manifold r=new Manifold(a,b,meshA?t:i,meshA?j:t);
					r.normal=meshA?m.normal:scaled(m.normal,-1);
					for(int k=0;k<m.count;k++)r.add(m.points[k],m.depth[k]);
					out.add(r);
				}
				continue;
			}
			Manifold m=collide(proxy(a,pa.get(i)),proxy(b,pb.get(j)));
			if(m==null||m.count==0)continue;
			// the contact belongs to the bodies themselves (their centres, their velocities)
			Manifold r=new Manifold(a,b,i,j);
			r.normal=m.normal;
			for(int k=0;k<m.count;k++)r.add(m.points[k],m.depth[k]);
			out.add(r);
		}
		return out;
	}
	private static boolean overlap(Body a,Body b){
		for(int k=0;k<3;k++)if(a.hi[k]<b.lo[k]||b.hi[k]<a.lo[k])return false;
		return true;
	}
	static double[][] worldPoints(Body b){
		if(b.worldPoints!=null)return b.worldPoints;
		double[][] p=b.shape.points,out=new double[p.length][];
		for(int i=0;i<p.length;i++)out[i]=toWorld(b,p[i]);
		b.worldPoints=out;
		return out;
	}
	/**
	 * A hull's faces and edges where it is now, made once for its worldPoints (the same pose): the normals and offsets of its
	 * faces, its edge directions and the middle of its points. The arrays are shared: read them, do not keep them in a contact.
	 */
	private static void worldFaces(Body b){
		double[][] wp=worldPoints(b);
		if(b.facesFrom==wp)return;
		Shape s=b.shape;
		int nf=s.faceNormals.length;
		double[][] fn=new double[nf][];
		double[] fd=new double[nf];
		for(int f=0;f<nf;f++){ fn[f]=rotate(b.rotation,s.faceNormals[f]); fd[f]=dot(fn[f],wp[s.faces[f][0]]); }
		double[][] ed=new double[s.edgeDirs.length][];
		for(int e=0;e<ed.length;e++)ed[e]=rotate(b.rotation,s.edgeDirs[e]);
		b.worldNormals=fn; b.worldOffsets=fd; b.worldEdges=ed; b.worldCentre=centre(wp);
		b.facesFrom=wp;
	}
	static double[] toWorld(Body b,double[] local){ double[] r=rotate(b.rotation,local); add(r,b.position); return r; }
	/** a capsule's (or sphere's) segment end: +1 top, -1 bottom */
	private static double[] capsuleEnd(Body b,int sign){ return toWorld(b,new double[]{0,sign*b.shape.halfHeight,0}); }

	// ================================================================== contacts

	/** Which contact: the pair of bodies and which of their parts (or a mesh's triangle) */
	static final class Key {
		final long pair; final int a,b;
		Key(long pair,int a,int b){ this.pair=pair; this.a=a; this.b=b; }
		@Override public boolean equals(Object o){ return o instanceof Key k&&k.pair==pair&&k.a==a&&k.b==b; }
		@Override public int hashCode(){ return Long.hashCode(pair)*31*31+a*31+b; }
	}

	/** The contact points of a pair this step (normal from a to b) */
	static final class Manifold {
		final Body a,b;
		final Key key;
		double[] normal;
		int count;
		final double[][] points=new double[MAX_POINTS][];
		final double[] depth=new double[MAX_POINTS];
		final double[] normalImpulse=new double[MAX_POINTS],t1Impulse=new double[MAX_POINTS],t2Impulse=new double[MAX_POINTS];
		// prepared
		private double[] t1,t2;
		private final double[][] ra=new double[MAX_POINTS][],rb=new double[MAX_POINTS][];
		private final double[] massN=new double[MAX_POINTS],massT1=new double[MAX_POINTS],massT2=new double[MAX_POINTS],bias=new double[MAX_POINTS];
		private double friction;
		/** a character's walk along this contact (the tangent speeds the friction aims at), and whether it is its ground */
		private double target1,target2;
		/** how much of each body's mass inverse this contact uses: 0 makes a character hold its ground against a body pushing it sideways */
		private double sa=1,sb=1;
		/** the pair of bodies (whichever parts) */
		final long pair;
		Manifold(Body a,Body b){ this(a,b,0,0); }
		Manifold(Body a,Body b,int partA,int partB){
			this.a=a; this.b=b;
			pair=((long)Math.min(a.id,b.id)<<26)|Math.max(a.id,b.id);
			key=new Key(pair,partA,partB);
		}

		void add(double[] p,double d){
			if(count<MAX_POINTS){ points[count]=p; depth[count]=d; count++; }
		}
		void warmFrom(Manifold old){
			for(int i=0;i<count;i++){
				int best=-1; double bd=0.05*0.05;
				for(int j=0;j<old.count;j++){ double d=dist2(points[i],old.points[j]); if(d<bd){ bd=d; best=j; } }
				if(best>=0){ normalImpulse[i]=old.normalImpulse[best]; t1Impulse[i]=old.t1Impulse[best]; t2Impulse[i]=old.t2Impulse[best]; }
			}
		}
		void prepare(double dt){
			friction=Math.sqrt(Math.max(0,a.friction)*Math.max(0,b.friction));
			double e=Math.max(a.bounce,b.bounce);
			t1=perpendicular(normal); t2=cross(normal,t1);
			target1=target2=0;
			sa=sb=1;
			Body ch=b.character?b:a.character?a:null;
			if(ch!=null){
				// a character grips its ground (at its walk) and slides along walls
				double sign=ch==b?1:-1;
				double[] up=scaled(normal,sign);
				if(up[1]>=Math.cos(ch.maxSlope)-1e-9){
					friction=2;
					double[] w=sub(ch.walk,scaled(up,dot(up,ch.walk)));
					target1=sign*dot(w,t1); target2=sign*dot(w,t2);
				}else{
					friction=0;
					// a moving body against its side or head does not shove it (it shoves the body): as Box2D's kinematic movers
					Body other=ch==b?a:b;
					if(!other.character&&other.moves()&&other.invMass>0){ if(ch==a)sa=0; else sb=0; }
				}
			}
			for(int i=0;i<count;i++){
				ra[i]=sub(points[i],a.position); rb[i]=sub(points[i],b.position);
				massN[i]=1/Math.max(1e-12,effectiveMass(normal,i));
				massT1[i]=1/Math.max(1e-12,effectiveMass(t1,i));
				massT2[i]=1/Math.max(1e-12,effectiveMass(t2,i));
				relativeVelocity(i);
				double vn=dvx*normal[0]+dvy*normal[1]+dvz*normal[2];
				bias[i]=BAUMGARTE/dt*Math.max(0,depth[i]-SLOP);
				if(vn<-BOUNCE_SPEED)bias[i]=Math.max(bias[i],-e*vn);
			}
		}
		// The solver's arithmetic below runs ITERATIONS times per contact point a step, so it is written out on numbers instead
		// of small arrays; each sum, product and cross product is the same as dot, mul, cross, sumv and sub do it, in the same
		// order, so the motion is the same to the last bit.

		/** 1 / the effective mass along axis at point i: a's and b's mass inverses and turning (sa, sb of them) */
		private double effectiveMass(double[] axis,int i){
			double k=a.invMass*sa+b.invMass*sb;
			double[] r=ra[i],q=rb[i];
			double ax=axis[0],ay=axis[1],az=axis[2];
			double cax=r[1]*az-r[2]*ay,cay=r[2]*ax-r[0]*az,caz=r[0]*ay-r[1]*ax;
			double cbx=q[1]*az-q[2]*ay,cby=q[2]*ax-q[0]*az,cbz=q[0]*ay-q[1]*ax;
			double[][] A=a.invWorldInertia,B=b.invWorldInertia;
			double ia0=A[0][0]*cax+A[0][1]*cay+A[0][2]*caz,ia1=A[1][0]*cax+A[1][1]*cay+A[1][2]*caz,ia2=A[2][0]*cax+A[2][1]*cay+A[2][2]*caz;
			double ib0=B[0][0]*cbx+B[0][1]*cby+B[0][2]*cbz,ib1=B[1][0]*cbx+B[1][1]*cby+B[1][2]*cbz,ib2=B[2][0]*cbx+B[2][1]*cby+B[2][2]*cbz;
			k+=sa*(cax*ia0+cay*ia1+caz*ia2)+sb*(cbx*ib0+cby*ib1+cbz*ib2);
			return k;
		}
		/** b's velocity at point i less a's, into dvx, dvy, dvz */
		private double dvx,dvy,dvz;
		private void relativeVelocity(int i){
			double[] r=ra[i],q=rb[i],wa=a.spin,wb=b.spin,va=a.velocity,vb=b.velocity;
			double ax=va[0]+(wa[1]*r[2]-wa[2]*r[1]),ay=va[1]+(wa[2]*r[0]-wa[0]*r[2]),az=va[2]+(wa[0]*r[1]-wa[1]*r[0]);
			double bx=vb[0]+(wb[1]*q[2]-wb[2]*q[1]),by=vb[1]+(wb[2]*q[0]-wb[0]*q[2]),bz=vb[2]+(wb[0]*q[1]-wb[1]*q[0]);
			dvx=bx-ax; dvy=by-ay; dvz=bz-az;
		}
		/** the impulse px, py, pz at point i: taken from a, given to b */
		private void apply(double px,double py,double pz,int i){
			if(a.moves()&&sa>0){
				double m=a.invMass;
				double[] v=a.velocity;
				v[0]-=px*m; v[1]-=py*m; v[2]-=pz*m;
				double[] r=ra[i];
				double cx=r[1]*pz-r[2]*py,cy=r[2]*px-r[0]*pz,cz=r[0]*py-r[1]*px;
				double[][] I=a.invWorldInertia;
				double[] w=a.spin;
				w[0]-=I[0][0]*cx+I[0][1]*cy+I[0][2]*cz;
				w[1]-=I[1][0]*cx+I[1][1]*cy+I[1][2]*cz;
				w[2]-=I[2][0]*cx+I[2][1]*cy+I[2][2]*cz;
			}
			if(b.moves()&&sb>0){
				double m=b.invMass;
				double[] v=b.velocity;
				v[0]+=px*m; v[1]+=py*m; v[2]+=pz*m;
				double[] r=rb[i];
				double cx=r[1]*pz-r[2]*py,cy=r[2]*px-r[0]*pz,cz=r[0]*py-r[1]*px;
				double[][] I=b.invWorldInertia;
				double[] w=b.spin;
				w[0]+=I[0][0]*cx+I[0][1]*cy+I[0][2]*cz;
				w[1]+=I[1][0]*cx+I[1][1]*cy+I[1][2]*cz;
				w[2]+=I[2][0]*cx+I[2][1]*cy+I[2][2]*cz;
			}
		}
		void warmStart(){
			for(int i=0;i<count;i++){
				double N=normalImpulse[i],T1=t1Impulse[i],T2=t2Impulse[i];
				apply(normal[0]*N+t1[0]*T1+t2[0]*T2,normal[1]*N+t1[1]*T1+t2[1]*T2,normal[2]*N+t1[2]*T1+t2[2]*T2,i);
			}
		}
		void solve(){
			for(int i=0;i<count;i++){
				relativeVelocity(i);
				// friction, held by the normal impulse of the last pass
				double limit=friction*normalImpulse[i];
				double l1=-((dvx*t1[0]+dvy*t1[1]+dvz*t1[2])-target1)*massT1[i],n1=Math.max(-limit,Math.min(limit,t1Impulse[i]+l1));
				l1=n1-t1Impulse[i]; t1Impulse[i]=n1;
				double l2=-((dvx*t2[0]+dvy*t2[1]+dvz*t2[2])-target2)*massT2[i],n2=Math.max(-limit,Math.min(limit,t2Impulse[i]+l2));
				l2=n2-t2Impulse[i]; t2Impulse[i]=n2;
				apply(t1[0]*l1+t2[0]*l2,t1[1]*l1+t2[1]*l2,t1[2]*l1+t2[2]*l2,i);
				// the normal
				relativeVelocity(i);
				double vn=dvx*normal[0]+dvy*normal[1]+dvz*normal[2];
				double lambda=(bias[i]-vn)*massN[i];
				double acc=Math.max(0,normalImpulse[i]+lambda);
				lambda=acc-normalImpulse[i]; normalImpulse[i]=acc;
				apply(normal[0]*lambda,normal[1]*lambda,normal[2]*lambda,i);
			}
		}
	}

	/** The contact of two bodies, normal from the first to the second (as given), or null */
	static Manifold collide(Body a,Body b){
		int ka=a.shape.kind,kb=b.shape.kind;
		boolean ra=ka!=Shape.HULL,rb=kb!=Shape.HULL;
		if(ra&&rb)return roundRound(a,b);
		if(!ra&&!rb)return hullHull(a,b);
		if(ra){ Manifold m=roundHull(a,b,false); return m; }
		return roundHull(b,a,true);
	}

	/** sphere / capsule against sphere / capsule: closest points of their segments */
	private static Manifold roundRound(Body a,Body b){
		double[] a0=capsuleEnd(a,-1),a1=capsuleEnd(a,1),b0=capsuleEnd(b,-1),b1=capsuleEnd(b,1);
		double r=a.shape.radius+b.shape.radius;
		Manifold m=new Manifold(a,b);
		List<double[][]> pairs=new ArrayList<>();
		pairs.add(closestSegments(a0,a1,b0,b1));
		// side by side capsules: their ends too, for two points to stand on
		if(a.shape.halfHeight>0&&b.shape.halfHeight>0){
			pairs.add(new double[][]{a0,closestOnSegment(b0,b1,a0)});
			pairs.add(new double[][]{a1,closestOnSegment(b0,b1,a1)});
		}
		for(double[][] pq:pairs){
			double[] d=sub(pq[1],pq[0]);
			double l=len(d);
			if(l>=r)continue;
			double[] nrm=l>1e-9?scaled(d,1/l):new double[]{0,1,0};
			if(m.normal==null)m.normal=nrm;
			else if(dot(m.normal,nrm)<0.9)continue;
			double[] p=sumv(pq[0],scaled(nrm,a.shape.radius-(r-l)/2));
			boolean near=false;
			for(int i=0;i<m.count;i++)if(dist2(m.points[i],p)<1e-4)near=true;
			if(!near)m.add(p,r-l);
		}
		return m.count==0?null:m;
	}

	/** a sphere or capsule (round) against a hull; flip: the round body is the second of the pair */
	private static Manifold roundHull(Body round,Body hull,boolean flip){
		double r=round.shape.radius;
		List<double[]> centres=new ArrayList<>();
		if(round.shape.halfHeight>0){ centres.add(capsuleEnd(round,-1)); centres.add(capsuleEnd(round,1)); }
		else centres.add(round.position.clone());
		Manifold m=flip?new Manifold(hull,round):new Manifold(round,hull);
		worldFaces(hull);
		double[][] wp=hull.worldPoints;
		Shape s=hull.shape;
		int nf=s.faces.length;
		double[][] fn=hull.worldNormals;double[] fd=hull.worldOffsets; // (shared: nrm is copied before a contact keeps it)
		for(double[] c:centres){
			double best=-1e30; int bf=0;
			for(int f=0;f<nf;f++){ double sep=dot(fn[f],c)-fd[f]; if(sep>best){ best=sep; bf=f; } }
			double[] q; double[] nrm; double depth;
			if(best<=0){ // the centre is inside: out through the nearest face
				nrm=fn[bf]; depth=r-best; q=sumv(c,scaled(nrm,-best));
			}else{
				q=null; double bd=1e30;
				for(int f=0;f<nf;f++){
					if(dot(fn[f],c)-fd[f]<=0)continue;
					double[] p=closestOnPolygon(c,wp,s.faces[f],fn[f],fd[f]);
					double d=dist2(p,c);
					if(d<bd){ bd=d; q=p; }
				}
				double l=Math.sqrt(bd);
				if(q==null||l>=r)continue;
				nrm=l>1e-9?scaled(sub(c,q),1/l):fn[bf]; depth=r-l;
			}
			// the normal from the pair's first body to its second; the point between the surfaces
			double[] n2=flip?nrm.clone():scaled(nrm,-1);
			if(m.normal==null)m.normal=n2;
			m.add(sumv(q,scaled(nrm,-depth/2)),depth);
		}
		return m.count==0?null:m;
	}

	/** two hulls: separating axes (face normals, edge crossings) by their projections, then the incident face clipped */
	private static Manifold hullHull(Body a,Body b){
		worldFaces(a); worldFaces(b);
		double[][] pa=a.worldPoints,pb=b.worldPoints;
		double[] ca=a.worldCentre,cb=b.worldCentre,ab=sub(cb,ca);
		double bestOverlap=1e30; double[] bestAxis=null; int kind=-1,bestFace=-1;
		// faces of a, faces of b
		for(int side=0;side<2;side++){
			Body h=side==0?a:b;
			double[][] normals=h.worldNormals;
			for(int f=0;f<normals.length;f++){
				double[] ax=normals[f];
				if(side==1)ax=scaled(ax,-1);
				double ov=overlap(pa,pb,ax);
				if(ov<0)return null;
				if(ov<bestOverlap-1e-9){ bestOverlap=ov; bestAxis=ax; kind=side; bestFace=f; }
			}
		}
		// edges: only when clearly better than a face (keeps resting contacts on faces)
		double faceOverlap=bestOverlap;
		for(double[] da:a.worldEdges)for(double[] db:b.worldEdges){
			double[] ax=cross(da,db);
			double l=len(ax);
			if(l<1e-6)continue;
			scale(ax,1/l);
			if(dot(ax,ab)<0)scale(ax,-1);
			double ov=overlap(pa,pb,ax);
			if(ov<0)return null;
			if(ov<bestOverlap&&ov<faceOverlap*0.95-0.005){ bestOverlap=ov; bestAxis=ax; kind=2; }
		}
		if(bestAxis==null)return null;
		Manifold m=new Manifold(a,b);
		if(kind==2){
			// the edges that reach furthest along the axis: closest points between them
			double[][] ea=supportEdge(a,pa,bestAxis),eb=supportEdge(b,pb,scaled(bestAxis,-1));
			double[][] pq=closestSegments(ea[0],ea[1],eb[0],eb[1]);
			m.normal=bestAxis;
			m.add(scaled(sumv(pq[0],pq[1]),0.5),bestOverlap);
			return m;
		}
		// the reference face (on a with kind 0, on b with kind 1) and the other's face most against it
		Body ref=kind==0?a:b,inc=kind==0?b:a;
		double[][] pr=kind==0?pa:pb,pi=kind==0?pb:pa;
		double[] rn=ref.worldNormals[bestFace]; // (shared: copied below before the contact keeps it)
		int[] rface=ref.shape.faces[bestFace];
		double rd=dot(rn,pr[rface[0]]);
		int incFace=0; double most=1e30;
		for(int f=0;f<inc.worldNormals.length;f++){
			double d=dot(inc.worldNormals[f],rn);
			if(d<most){ most=d; incFace=f; }
		}
		List<double[]> poly=new ArrayList<>();
		for(int v:inc.shape.faces[incFace])poly.add(pi[v].clone());
		for(int i=0;i<rface.length&&!poly.isEmpty();i++){
			double[] p0=pr[rface[i]],p1=pr[rface[(i+1)%rface.length]];
			double[] side=cross(sub(p1,p0),rn); normalize(side);
			poly=clip(poly,side,dot(side,p0));
		}
		List<double[]> pts=new ArrayList<>();List<Double> deps=new ArrayList<>();
		for(double[] p:poly){
			double sep=dot(rn,p)-rd;
			if(sep>0.005)continue;
			pts.add(sumv(p,scaled(rn,-sep/2))); deps.add(-sep);
		}
		if(pts.isEmpty())return null;
		m.normal=kind==0?rn.clone():scaled(rn,-1);
		for(int i:reduce(pts,deps,rn))m.add(pts.get(i),Math.max(0,deps.get(i)));
		return m;
	}

	/** how far two point sets overlap along an axis (negative: apart), the first's far side against the second's near side */
	private static double overlap(double[][] pa,double[][] pb,double[] ax){
		double maxA=-1e30,minB=1e30,minA=1e30,maxB=-1e30;
		for(double[] p:pa){ double d=dot(p,ax); maxA=Math.max(maxA,d); minA=Math.min(minA,d); }
		for(double[] p:pb){ double d=dot(p,ax); minB=Math.min(minB,d); maxB=Math.max(maxB,d); }
		if(maxB<minA||maxA<minB)return -1;
		return maxA-minB;
	}
	private static double[][] supportEdge(Body h,double[][] w,double[] ax){
		double best=-1e30; int[] be=h.shape.edges[0];
		for(int[] e:h.shape.edges){ double d=dot(w[e[0]],ax)+dot(w[e[1]],ax); if(d>best){ best=d; be=e; } }
		return new double[][]{w[be[0]],w[be[1]]};
	}
	/** Sutherland-Hodgman: the part of a polygon on the inner side (dot ≤ d) of a plane */
	private static List<double[]> clip(List<double[]> poly,double[] n,double d){
		List<double[]> out=new ArrayList<>();
		int c=poly.size();
		for(int i=0;i<c;i++){
			double[] p=poly.get(i),q=poly.get((i+1)%c);
			double sp=dot(n,p)-d,sq=dot(n,q)-d;
			if(sp<=0)out.add(p);
			if((sp<0)!=(sq<0)&&sp!=sq){
				double t=sp/(sp-sq);
				out.add(new double[]{p[0]+(q[0]-p[0])*t,p[1]+(q[1]-p[1])*t,p[2]+(q[2]-p[2])*t});
			}
		}
		return out;
	}
	/** at most MAX_POINTS of the points: the deepest, the furthest from it, then the widest spread */
	private static List<Integer> reduce(List<double[]> pts,List<Double> deps,double[] n){
		List<Integer> keep=new ArrayList<>();
		if(pts.size()<=MAX_POINTS){ for(int i=0;i<pts.size();i++)keep.add(i); return keep; }
		int first=0;
		for(int i=1;i<pts.size();i++)if(deps.get(i)>deps.get(first))first=i;
		keep.add(first);
		int second=-1; double far=-1;
		for(int i=0;i<pts.size();i++){ double d=dist2(pts.get(i),pts.get(first)); if(d>far){ far=d; second=i; } }
		keep.add(second);
		int third=-1; double area=-1e30;
		for(int i=0;i<pts.size();i++){
			if(keep.contains(i))continue;
			double ar=dot(cross(sub(pts.get(second),pts.get(first)),sub(pts.get(i),pts.get(first))),n);
			if(ar>area){ area=ar; third=i; }
		}
		if(third>=0)keep.add(third);
		int fourth=-1; area=1e30;
		for(int i=0;i<pts.size();i++){
			if(keep.contains(i))continue;
			double ar=dot(cross(sub(pts.get(second),pts.get(first)),sub(pts.get(i),pts.get(first))),n);
			if(ar<area){ area=ar; fourth=i; }
		}
		if(fourth>=0&&area<0)keep.add(fourth);
		return keep;
	}

	// ================================================================== meshes

	/** The triangles of a mesh body that touch another shape (a part's proxy): {triangle, contacts with the normal from the mesh} */
	static List<Object[]> meshContacts(Body mesh,Body other){
		List<Object[]> out=new ArrayList<>();
		double[] lo={1e30,1e30,1e30},hi={-1e30,-1e30,-1e30};
		partBounds(other,lo,hi);
		// the box round the other, in the mesh's own frame
		double[] llo={1e30,1e30,1e30},lhi={-1e30,-1e30,-1e30};
		for(int i=0;i<8;i++){
			double[] c={(i&1)==0?lo[0]:hi[0],(i&2)==0?lo[1]:hi[1],(i&4)==0?lo[2]:hi[2]};
			double[] p=inverseRotate(mesh.rotation,sub(c,mesh.position));
			for(int k=0;k<3;k++){ llo[k]=Math.min(llo[k],p[k]-0.02); lhi[k]=Math.max(lhi[k],p[k]+0.02); }
		}
		List<Integer> near=new ArrayList<>();
		mesh.shape.tree.near(llo,lhi,near);
		java.util.Collections.sort(near); // (the same order every time)
		for(int t:near){
			double[][] tri=mesh.shape.worldTriangle(mesh,t);
			double[] n=rotate(mesh.rotation,mesh.shape.triNormals[t]);
			Manifold m=other.shape.kind==Shape.HULL?triangleHull(tri,n,other):triangleRound(tri,n,other);
			if(m!=null&&m.count>0)out.add(new Object[]{t,m});
		}
		return out;
	}

	/** a sphere or capsule against one triangle (only from its front) */
	private static Manifold triangleRound(double[][] tri,double[] n,Body round){
		double r=round.shape.radius;
		List<double[]> centres=new ArrayList<>();
		if(round.shape.halfHeight>0){ centres.add(capsuleEnd(round,-1)); centres.add(capsuleEnd(round,1)); }
		else centres.add(round.position.clone());
		Manifold m=new Manifold(round,round);
		double d0=dot(n,tri[0]);
		for(double[] c:centres){
			double above=dot(n,c)-d0;
			if(above<-r||above>r)continue; // (behind it, or clear of it)
			double[] q=closestOnTriangle(tri,n,c);
			double[] d=sub(c,q);
			double l=len(d);
			double[] nrm; double depth;
			if(above<=1e-9){ nrm=n; depth=r-above; if(!insideTriangle(tri,n,c))continue; }
			else{ if(l>=r)continue; nrm=scaled(d,1/Math.max(1e-12,l)); depth=r-l; }
			if(m.normal==null)m.normal=nrm;
			m.add(sumv(c,scaled(nrm,-(r-depth/2))),depth);
		}
		return m.count==0?null:m;
	}

	/** a convex hull against one triangle (only from its front): its face against the triangle, clipped by its sides */
	private static Manifold triangleHull(double[][] tri,double[] n,Body hull){
		double[][] w=worldPoints(hull);
		double d0=dot(n,tri[0]);
		double min=1e30,max=-1e30;
		for(double[] p:w){ double d=dot(n,p)-d0; min=Math.min(min,d); max=Math.max(max,d); }
		if(min>0.005)return null; // (clear of it)
		if(dot(n,hull.position)-d0<0)return null; // (behind it)
		// apart along another axis: the triangle's edges in its plane, the hull's faces, the edges crossed
		List<double[]> axes=new ArrayList<>();
		for(int i=0;i<3;i++)axes.add(cross(sub(tri[(i+1)%3],tri[i]),n));
		for(double[] fn:hull.shape.faceNormals)axes.add(rotate(hull.rotation,fn));
		for(int i=0;i<3;i++){
			double[] e=sub(tri[(i+1)%3],tri[i]);
			for(double[] de:hull.shape.edgeDirs)axes.add(cross(e,rotate(hull.rotation,de)));
		}
		for(double[] ax:axes){
			double l=len(ax);
			if(l<1e-9)continue;
			double[] u=scaled(ax,1/l);
			double tmin=1e30,tmax=-1e30,hmin=1e30,hmax=-1e30;
			for(double[] p:tri){ double d=dot(u,p); tmin=Math.min(tmin,d); tmax=Math.max(tmax,d); }
			for(double[] p:w){ double d=dot(u,p); hmin=Math.min(hmin,d); hmax=Math.max(hmax,d); }
			if(tmax<hmin-1e-9||hmax<tmin-1e-9)return null;
		}
		// the hull's face most against the triangle, cut to the triangle's sides
		int inc=0; double most=1e30;
		for(int f=0;f<hull.shape.faceNormals.length;f++){ double d=dot(rotate(hull.rotation,hull.shape.faceNormals[f]),n); if(d<most){ most=d; inc=f; } }
		List<double[]> poly=new ArrayList<>();
		for(int v:hull.shape.faces[inc])poly.add(w[v].clone());
		for(int i=0;i<3&&!poly.isEmpty();i++){
			double[] p0=tri[i],p1=tri[(i+1)%3];
			double[] side=cross(sub(p1,p0),n); normalize(side);
			poly=clip(poly,side,dot(side,p0));
		}
		List<double[]> pts=new ArrayList<>();List<Double> deps=new ArrayList<>();
		for(double[] p:poly){
			double sep=dot(n,p)-d0;
			if(sep>0.005)continue;
			pts.add(sumv(p,scaled(n,-sep/2))); deps.add(-sep);
		}
		// a corner or an edge of it over the triangle (its face reaching past the triangle's sides)
		if(pts.isEmpty())for(double[] p:w){
			double sep=dot(n,p)-d0;
			if(sep>0.005||!insideTriangle(tri,n,p))continue;
			pts.add(sumv(p,scaled(n,-sep/2))); deps.add(-sep);
		}
		if(pts.isEmpty())return null;
		Manifold m=new Manifold(hull,hull);
		m.normal=n;
		for(int i:reduce(pts,deps,n))m.add(pts.get(i),Math.max(0,deps.get(i)));
		return m;
	}
	private static boolean insideTriangle(double[][] t,double[] n,double[] p){
		for(int i=0;i<3;i++)if(dot(cross(sub(t[(i+1)%3],t[i]),sub(p,t[i])),n)<-1e-9)return false;
		return true;
	}
	static double[] closestOnTriangle(double[][] t,double[] n,double[] p){
		double[] q=sub(p,scaled(n,dot(n,p)-dot(n,t[0])));
		if(insideTriangle(t,n,q))return q;
		double[] best=null; double bd=1e30;
		for(int i=0;i<3;i++){ double[] c=closestOnSegment(t[i],t[(i+1)%3],p); double d=dist2(c,p); if(d<bd){ bd=d; best=c; } }
		return best;
	}

	// ================================================================== small geometry

	private static double[] closestOnPolygon(double[] c,double[][] w,int[] face,double[] n,double d){
		double[] p=sumv(c,scaled(n,-(dot(n,c)-d)));
		boolean inside=true;
		for(int i=0;i<face.length;i++){
			double[] a=w[face[i]],b=w[face[(i+1)%face.length]];
			if(dot(cross(sub(b,a),sub(p,a)),n)<0){ inside=false; break; }
		}
		if(inside)return p;
		double[] best=null; double bd=1e30;
		for(int i=0;i<face.length;i++){
			double[] q=closestOnSegment(w[face[i]],w[face[(i+1)%face.length]],c);
			double dd=dist2(q,c);
			if(dd<bd){ bd=dd; best=q; }
		}
		return best;
	}
	static double[] closestOnSegment(double[] a,double[] b,double[] p){
		double[] ab=sub(b,a);
		double l=dot(ab,ab);
		double t=l<1e-18?0:Math.max(0,Math.min(1,dot(sub(p,a),ab)/l));
		return sumv(a,scaled(ab,t));
	}
	/** the closest points of segments p0p1 and q0q1 */
	static double[][] closestSegments(double[] p0,double[] p1,double[] q0,double[] q1){
		double[] d1=sub(p1,p0),d2=sub(q1,q0),r=sub(p0,q0);
		double a=dot(d1,d1),e=dot(d2,d2),f=dot(d2,r);
		double s,t;
		if(a<1e-18&&e<1e-18){ s=0; t=0; }
		else if(a<1e-18){ s=0; t=Math.max(0,Math.min(1,f/e)); }
		else{
			double c=dot(d1,r);
			if(e<1e-18){ t=0; s=Math.max(0,Math.min(1,-c/a)); }
			else{
				double b=dot(d1,d2),den=a*e-b*b;
				s=den>1e-18?Math.max(0,Math.min(1,(b*f-c*e)/den)):0;
				t=(b*s+f)/e;
				if(t<0){ t=0; s=Math.max(0,Math.min(1,-c/a)); }
				else if(t>1){ t=1; s=Math.max(0,Math.min(1,(b-c)/a)); }
			}
		}
		return new double[][]{sumv(p0,scaled(d1,s)),sumv(q0,scaled(d2,t))};
	}
	private static double[] centre(double[][] ps){ double[] c=new double[3]; for(double[] p:ps)add(c,p); scale(c,1.0/ps.length); return c; }
	static double[] perpendicular(double[] n){
		double[] t=Math.abs(n[0])<0.57?new double[]{1,0,0}:new double[]{0,1,0};
		double[] p=cross(n,t); normalize(p); return p;
	}
	static double[][] rotationMatrix(double[] q){
		double x=q[0],y=q[1],z=q[2],w=q[3];
		return new double[][]{
			{1-2*(y*y+z*z),2*(x*y-w*z),2*(x*z+w*y)},
			{2*(x*y+w*z),1-2*(x*x+z*z),2*(y*z-w*x)},
			{2*(x*z-w*y),2*(y*z+w*x),1-2*(x*x+y*y)}};
	}
	static double[] rotate(double[] q,double[] v){
		double x=q[0],y=q[1],z=q[2],w=q[3];
		double cx=y*v[2]-z*v[1],cy=z*v[0]-x*v[2],cz=x*v[1]-y*v[0];
		double c2x=y*cz-z*cy,c2y=z*cx-x*cz,c2z=x*cy-y*cx;
		return new double[]{v[0]+2*(w*cx+c2x),v[1]+2*(w*cy+c2y),v[2]+2*(w*cz+c2z)};
	}
	static double[] mul(double[][] m,double[] v){ return new double[]{m[0][0]*v[0]+m[0][1]*v[1]+m[0][2]*v[2],m[1][0]*v[0]+m[1][1]*v[1]+m[1][2]*v[2],m[2][0]*v[0]+m[2][1]*v[1]+m[2][2]*v[2]}; }
	static double dot(double[] a,double[] b){ return a[0]*b[0]+a[1]*b[1]+a[2]*b[2]; }
	static double[] cross(double[] a,double[] b){ return new double[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]}; }
	static double[] sub(double[] a,double[] b){ return new double[]{a[0]-b[0],a[1]-b[1],a[2]-b[2]}; }
	static double[] sumv(double[] a,double[] b){ return new double[]{a[0]+b[0],a[1]+b[1],a[2]+b[2]}; }
	static double[] scaled(double[] a,double s){ return new double[]{a[0]*s,a[1]*s,a[2]*s}; }
	static void add(double[] a,double[] b){ a[0]+=b[0]; a[1]+=b[1]; a[2]+=b[2]; }
	static void scale(double[] a,double s){ a[0]*=s; a[1]*=s; a[2]*=s; }
	static double len(double[] a){ return Math.sqrt(dot(a,a)); }
	static double dist2(double[] a,double[] b){ double x=a[0]-b[0],y=a[1]-b[1],z=a[2]-b[2]; return x*x+y*y+z*z; }
	static void normalize(double[] a){ double l=len(a); if(l>1e-18)scale(a,1/l); }
}
