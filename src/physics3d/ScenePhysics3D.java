import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The physics of the 3D scenes shown on the card (3D-BASIC-SPEC-ja.md §14): one Physics3D world per scene (a scene3D window,
 * the card's 3D space), made from its nodes whose {@code physics} is static, dynamic or kinematic, stepped 60 times a second
 * on the clock stepFrame uses (Scene3DStepper.poll, the script's thread), its bodies' places written back into the nodes.
 * A scene that is no longer shown is forgotten: coming back, its bodies start again from where the nodes are, at rest.
 */
final class ScenePhysics3D {
	static final double DT=1/60.0;
	static final long PERIOD=Math.round(1e9/60);

	private static final Map<Scene3DPart,ScenePhysics3D> WORLDS=new IdentityHashMap<>();

	final Physics3D world=new Physics3D();
	private final Map<ONode3D,Physics3D.Body> bodyOf=new IdentityHashMap<>();
	private final Map<ONode3D,String> shapeOf=new IdentityHashMap<>();
	/** where each body last put its node (world position, rotation): a node found elsewhere was moved by a script */
	private final Map<ONode3D,float[]> placed=new IdentityHashMap<>();
	private long due;

	/** The body of a node in a shown scene, or null */
	static synchronized Physics3D.Body bodyOf(ONode3D n){
		for(ScenePhysics3D s:WORLDS.values()){ Physics3D.Body b=s.bodyOf.get(n); if(b!=null)return b; }
		return null;
	}
	/**
	 * The time on the 3D clock the bodies of a node's scene stand at (its last step), or Long.MIN_VALUE when the node has no
	 * moving body: a camera that follows it keeps to the steps, so it never shakes between them (Follow3D)
	 */
	static synchronized long stepTime(ONode3D n){
		if("static".equals(n.physics))return Long.MIN_VALUE;
		for(ScenePhysics3D s:WORLDS.values())if(s.bodyOf.containsKey(n))return s.due-PERIOD;
		return Long.MIN_VALUE;
	}
	/** The cloth or soft body of a node in a shown scene, or null */
	static synchronized Soft3D softOf(ONode3D n){
		for(ScenePhysics3D s:WORLDS.values()){ Soft3D b=s.softOf.get(n); if(b!=null)return b; }
		return null;
	}

	/** cloths and soft bodies (Soft3D) by node, what each was made from, each mesh vertex's particle, and the steps last drawn */
	private final Map<ONode3D,Soft3D> softOf=new IdentityHashMap<>();
	private final Map<ONode3D,String> softKey=new IdentityHashMap<>();
	private final Map<ONode3D,int[]> softVertices=new IdentityHashMap<>();
	private final Map<ONode3D,Integer> softDrawn=new IdentityHashMap<>();
	/** nodes whose mesh cannot be a cloth (none, or too many points), by what it was made from: not tried again until that changes */
	private final Map<ONode3D,String> softRefused=new IdentityHashMap<>();
	static boolean isSoft(ONode3D n){ return "cloth".equals(n.physics)||"soft".equals(n.physics); }

	/**
	 * Asking a scene's physics (3D-BASIC-SPEC-ja.md §14.1): its world with the bodies as the nodes are now (made for the
	 * asking when it has not stepped yet), or null when it has none
	 */
	static synchronized Physics3D worldOf(Scene3DPart p){
		ScenePhysics3D s=WORLDS.get(p);
		if(s==null){
			if(!hasBodies(p))return null;
			s=new ScenePhysics3D();
			s.due=GameClock.now(); // (the 3D clock, as poll's)
			if(!s.sync(p))return null;
			WORLDS.put(p,s);
			return s.world;
		}
		return s.sync(p)?s.world:null;
	}
	/** the node of a body */
	static ONode3D nodeOf(Physics3D.Body b){ return b!=null&&b.owner instanceof ONode3D n?n:null; }

	/** Steps the shown scenes that have bodies; how long until the next step is due (nanos), or -1 when none has any */
	static synchronized long poll(List<Scene3DPart> shown,long now){
		// a scene no longer shown: its cloths back at rest (coming back, they start again from the nodes)
		for(Map.Entry<Scene3DPart,ScenePhysics3D> e:WORLDS.entrySet())if(!shown.contains(e.getKey()))for(ONode3D n:e.getValue().softOf.keySet())n.setSoftShape(null,null);
		WORLDS.keySet().retainAll(shown);
		long soonest=-1;
		for(Scene3DPart p:shown){
			ScenePhysics3D s=WORLDS.get(p);
			if(s==null){
				if(!hasBodies(p))continue;
				s=new ScenePhysics3D();
				s.due=now;
				WORLDS.put(p,s);
			}
			if(!s.sync(p)){ WORLDS.remove(p); continue; }
			if(now-s.due>=0){
				int n=(int)Math.min(Scene3DStepper.MAX_CATCH_UP,(now-s.due)/PERIOD+1);
				float[] g=p.settings("gravity").gravity;
				s.world.gravity=new double[]{g[0],g[1],g[2]};
				for(int i=0;i<n;i++){ s.turnToWalk(DT); s.world.step(DT); }
				s.due+=(long)n*PERIOD;
				if(now-s.due>=0)s.due=now+PERIOD;
				s.writeBack(p);
				if(s.writeSofts())p.changed();
				s.tell();
				s.broken();
			}
			long left=Math.max(0,s.due-now);
			soonest=soonest<0?left:Math.min(soonest,left);
		}
		return soonest;
	}

	private static boolean hasBodies(Scene3DPart p){
		for(ONode3D n:p.shownNodes())if(n.kind==ONode3D.MODEL&&!"none".equals(n.physics))return true;
		return false;
	}

	/** Bodies for the nodes as they are now (made, changed, moved by a script, taken away); false when none is left */
	private boolean sync(Scene3DPart p){
		List<ONode3D> want=new ArrayList<>(),softs=new ArrayList<>();
		for(ONode3D n:p.shownNodes())if(n.kind==ONode3D.MODEL&&!"none".equals(n.physics)&&n.isShown()){
			if(!isSoft(n))want.add(n);
			else if(!(n.scene()!=null&&n.scene().parent instanceof OBackground))softs.add(n); // (a background's cloth stays at rest: it moves for no card)
		}
		syncSofts(softs);
		// gone
		for(ONode3D n:new ArrayList<>(bodyOf.keySet()))if(!want.contains(n)){ world.remove(bodyOf.remove(n)); shapeOf.remove(n); placed.remove(n); }
		for(ONode3D n:want){
			int type=typeOf(n,p);
			Render3DScene.Mesh mesh=n.collider.contains("auto")||n.collider.contains("hull")||n.collider.contains("mesh")?n.mesh():null;
			float[] ws=worldScale(n);
			String key=n.collider+"|"+n.primitive+"|"+n.asset+"|"+(mesh==null?0:System.identityHashCode(mesh)+"."+mesh.version)+"|"+ws[0]+","+ws[1]+","+ws[2]
				+"|"+type+"|"+n.physics;
			Physics3D.Body b=bodyOf.get(n);
			if(b!=null&&!key.equals(shapeOf.get(n))){ world.remove(b); bodyOf.remove(n); b=null; }
			if(b==null){
				List<Physics3D.Part> parts=partsOf(n);
				if(parts.isEmpty())continue;
				if(parts.size()==1&&isZero(parts.get(0).offset))b=world.add(parts.get(0).shape,type);
				else{ b=world.add(null,type); b.parts=parts; b.shape=parts.get(0).shape; b.update(); }
				b.owner=n;
				bodyOf.put(n,b); shapeOf.put(n,key);
				place(b,n);
				for(int k=0;k<3;k++){ b.velocity[k]=n.velocity[k]; b.spin[k]=Math.toRadians(n.angularVelocity[k]); }
			}else{
				float[] was=placed.get(n);
				float[] now=pose(n);
				if(was==null||moved(was,now)){ place(b,n); b.wake(); }
			}
			if(b.type!=type){ b.type=type; b.wake(); }
			b.character="character".equals(n.physics)&&type==Physics3D.DYNAMIC;
			if(b.character){ for(int k=0;k<3;k++)b.walk[k]=n.walk[k]; b.stepHeight=n.stepHeight; b.maxSlope=Math.toRadians(n.maxSlope); }
			b.groups=1L<<(Math.max(1,Math.min(32,n.collisionGroup))-1);
			b.meets=n.collidesWith==-1?-1L:n.collidesWith&0xffffffffL;
			b.mass=Math.max(1e-4,n.mass); b.friction=Math.max(0,n.friction); b.bounce=Math.max(0,Math.min(1,n.bounce)); b.damping=Math.max(0,n.damping);
			b.force=new double[]{n.force[0],n.force[1],n.force[2]};
			b.torque=new double[]{n.torque[0],n.torque[1],n.torque[2]};
			b.update();
		}
		joints(p);
		return !bodyOf.isEmpty()||!softOf.isEmpty();
	}

	/** Cloths and soft bodies for the nodes as they are now (made again when the mesh, the scale or what is pinned changes) */
	private void syncSofts(List<ONode3D> want){
		softRefused.keySet().retainAll(want);
		for(ONode3D n:new ArrayList<>(softOf.keySet()))if(!want.contains(n)){
			world.softs.remove(softOf.remove(n)); softKey.remove(n); softVertices.remove(n); softDrawn.remove(n);
			n.setSoftShape(null,null);
		}
		for(ONode3D n:want){
			Render3DScene.Mesh m=n.restMesh();
			String key=n.physics+"|"+n.pinned+"|"+(m==null?0:System.identityHashCode(m)+"."+m.version)+"|"+n.scale[0]+","+n.scale[1]+","+n.scale[2];
			Soft3D s=softOf.get(n);
			if(s!=null&&!key.equals(softKey.get(n))){ world.softs.remove(s); softOf.remove(n); softVertices.remove(n); softDrawn.remove(n); n.setSoftShape(null,null); s=null; }
			double[] pose=matrixOf(n);
			if(s==null){
				if(key.equals(softRefused.get(n)))continue;
				int[][] made=new int[1][];
				s=softOf(n,m,pose,made);
				if(s==null){ softRefused.put(n,key); continue; }
				softRefused.remove(n);
				s.self.owner=n;
				world.softs.add(s);
				softOf.put(n,s); softKey.put(n,key); softVertices.put(n,made[0]);
			}else s.place(pose);
			boolean changed=s.mass!=Math.max(1e-4,n.mass)||s.stiffness!=n.stiffness||s.bendStiffness!=n.bendStiffness||s.pressure!=n.pressure
				||s.thickness!=n.thickness||s.wind[0]!=n.wind[0]||s.wind[1]!=n.wind[1]||s.wind[2]!=n.wind[2];
			s.mass=Math.max(1e-4,n.mass); s.stiffness=n.stiffness; s.bendStiffness=n.bendStiffness; s.pressure=n.pressure; s.thickness=n.thickness;
			s.friction=Math.max(0,n.friction); s.damping=Math.max(0,n.damping); s.bounce=Math.max(0,Math.min(1,n.bounce));
			s.wind=new double[]{n.wind[0],n.wind[1],n.wind[2]};
			s.force=new double[]{n.force[0],n.force[1],n.force[2]};
			s.groups=1L<<(Math.max(1,Math.min(32,n.collisionGroup))-1);
			s.meets=n.collidesWith==-1?-1L:n.collidesWith&0xffffffffL;
			if(changed)s.wake();
		}
	}
	/** a node's world matrix (column-major) */
	private static double[] matrixOf(ONode3D n){
		float[] w=n.world();
		double[] m=new double[16];
		for(int k=0;k<16;k++)m[k]=w[k];
		return m;
	}
	/** A node's mesh as a cloth or soft body: its vertices welded where they meet (made[0]: each vertex's particle); null when it has none or too many */
	private static Soft3D softOf(ONode3D n,Render3DScene.Mesh m,double[] pose,int[][] made){
		if(m==null||m.positions.length<9)return null;
		int nv=m.positions.length/3;
		float[] b=m.bounds();
		double size=Math.max(1e-6,Math.max(b[3]-b[0],Math.max(b[4]-b[1],b[5]-b[2])));
		double eps=size*1e-5;
		java.util.LinkedHashMap<String,Integer> at=new java.util.LinkedHashMap<>();
		int[] map=new int[nv];
		List<double[]> pts=new ArrayList<>();
		for(int v=0;v<nv;v++){
			double x=m.positions[3*v],y=m.positions[3*v+1],z=m.positions[3*v+2];
			String k=Math.round(x/eps)+","+Math.round(y/eps)+","+Math.round(z/eps);
			Integer i=at.get(k);
			if(i==null){ i=pts.size(); at.put(k,i); pts.add(new double[]{x,y,z}); }
			map[v]=i;
		}
		if(pts.size()>Soft3D.MAX_PARTICLES||pts.size()<3)return null;
		int[] idx=m.indices;
		boolean mirrored=(n.scale[0]<0)^(n.scale[1]<0)^(n.scale[2]<0);
		List<Integer> tris=new ArrayList<>();
		for(int t=0;t+2<idx.length;t+=3){
			int a=map[idx[t]],c=map[idx[t+1]],d=map[idx[t+2]];
			if(a==c||c==d||a==d)continue;
			tris.add(a); if(mirrored){ tris.add(d); tris.add(c); } else { tris.add(c); tris.add(d); }
		}
		if(tris.isEmpty())return null;
		int[] tr=new int[tris.size()];
		for(int i=0;i<tr.length;i++)tr[i]=tris.get(i);
		// closed: every edge in two triangles (a soft body keeps the volume only of a closed mesh)
		boolean closed="soft".equals(n.physics);
		if(closed){
			Map<Long,Integer> uses=new java.util.HashMap<>();
			for(int t=0;t+2<tr.length;t+=3)for(int k=0;k<3;k++){ int a=tr[t+k],c=tr[t+(k+1)%3]; uses.merge((long)Math.min(a,c)<<32|Math.max(a,c),1,Integer::sum); }
			for(int u:uses.values())if(u!=2){ closed=false; break; }
		}
		double[][] rest=pts.toArray(new double[0][]);
		double[] world=new double[3*rest.length];
		for(int i=0;i<rest.length;i++)System.arraycopy(Soft3D.transform(pose,rest[i]),0,world,3*i,3);
		made[0]=map;
		return new Soft3D(rest,tr,closed,Soft3D.pinnedOf(n.pinned,world,rest.length,map),pose);
	}
	private static boolean isZero(double[] v){ return v[0]==0&&v[1]==0&&v[2]==0; }

	/** Joints as the nodes say (§14.1), made again when one changes: to the node named, or to the scene */
	private final Map<ONode3D,Physics3D.Joint> jointOf=new IdentityHashMap<>();
	private final Map<ONode3D,String> jointKey=new IdentityHashMap<>();
	private void joints(Scene3DPart p){
		for(ONode3D n:new ArrayList<>(jointOf.keySet())){
			Physics3D.Body b=bodyOf.get(n);
			Physics3D.Joint j=jointOf.get(n);
			if(b==null||"none".equals(n.joint)||j.b!=b||!world.joints.contains(j)){ world.joints.remove(j); jointOf.remove(n); jointKey.remove(n); }
		}
		for(Map.Entry<ONode3D,Physics3D.Body> e:bodyOf.entrySet()){
			ONode3D n=e.getKey();
			if("none".equals(n.joint))continue;
			ONode3D to=n.jointTo.isEmpty()?null:n.nodeNamed(n.jointTo);
			Physics3D.Body a=to==null?null:bodyOf.get(to);
			String key=n.joint+"|"+(a==null?"world":a.id)+"|"+(n.jointPoint==null?"":ONode3D.nums(n.jointPoint))+"|"+ONode3D.nums(n.jointAxis)+"|"+e.getValue().id;
			if(key.equals(jointKey.get(n))){ tune(jointOf.get(n),n); continue; }
			Physics3D.Joint old=jointOf.remove(n);
			if(old!=null)world.joints.remove(old);
			int type=switch(n.joint){ case "fixed"->Physics3D.FIXED; case "hinge"->Physics3D.HINGE; case "ball"->Physics3D.BALL; case "slider"->Physics3D.SLIDER; default->Physics3D.DISTANCE; };
			Physics3D.Body b=e.getValue();
			double[] at=n.jointPoint==null?b.position.clone():new double[]{n.jointPoint[0],n.jointPoint[1],n.jointPoint[2]};
			Physics3D.Joint made=world.join(type,a,b,at,new double[]{n.jointAxis[0],n.jointAxis[1],n.jointAxis[2]});
			tune(made,n);
			jointOf.put(n,made);
			jointKey.put(n,key);
		}
	}
	/**
	 * A joint's limits, motor, spring and breaking as the node says, in place (they change while it moves): a hinge's and a
	 * ball joint's in degrees. A ball joint's limits are its cone (one number), its twist (min,max) or both (cone,min,max);
	 * its motor is a spin x,y,z and the most torque.
	 */
	private static void tune(Physics3D.Joint j,ONode3D n){
		if(j==null)return;
		boolean ball=j.type==Physics3D.BALL,moves=j.type==Physics3D.HINGE||j.type==Physics3D.SLIDER||j.type==Physics3D.DISTANCE;
		double unit=j.type==Physics3D.HINGE||ball?Math.PI/180:1;
		float[] l=n.jointLimits;
		double cone=Double.NaN;
		if(l!=null&&ball&&l.length!=2)cone=l[0]*unit;
		float[] twist=l==null?null:l.length==2?l:l.length==3&&ball?new float[]{l[1],l[2]}:null;
		j.cone=cone;
		if(twist!=null&&(moves||ball))j.setLimits(twist[0]*unit,twist[1]*unit); else if(j.limited)j.clearLimits();
		float[] m=n.jointMotor;
		boolean was=j.drives();
		if(m!=null&&m.length==2&&moves){
			if(!j.motorOn||j.motorSpeed!=m[0]*unit||j.motorMax!=m[1]){ j.b.wake(); if(j.a!=null)j.a.wake(); }
			j.setMotor(m[0]*unit,m[1]);
		}else if(m!=null&&m.length==4&&ball){
			j.setSpinMotor(new double[]{m[0]*unit,m[1]*unit,m[2]*unit},m[3]);
			if(!was&&j.drives()){ j.b.wake(); if(j.a!=null)j.a.wake(); }
		}else if(j.motorOn||j.spinMotor!=null)j.clearMotor();
		float[] sp=n.jointSpring;
		if(sp==null)j.setSpring(0,0);
		else{ if(j.springHertz!=sp[0]){ j.b.wake(); if(j.a!=null)j.a.wake(); } j.setSpring(sp[0],sp[1]); }
		j.breakForce=n.jointBreak==null?0:n.jointBreak[0];
		j.breakTorque=n.jointBreak==null?0:n.jointBreak[1];
	}

	/** Joints that broke: the node's joint is none from then on, and it is told (breakJoint3D) */
	private void broken(){
		if(world.broken.isEmpty())return;
		List<Physics3D.Joint> gone=new ArrayList<>(world.broken);
		world.broken.clear();
		for(Physics3D.Joint j:gone){
			for(Map.Entry<ONode3D,Physics3D.Joint> e:new ArrayList<>(jointOf.entrySet())){
				if(e.getValue()!=j)continue;
				ONode3D n=e.getKey();
				jointOf.remove(n); jointKey.remove(n);
				n.joint="none"; n.changed();
				TTalk.CallMessage("breakJoint3D",new String[0],n);
			}
		}
	}

	/** a background's node moves for no card (its places are each card's own): static or kinematic only */
	private static int typeOf(ONode3D n,Scene3DPart p){
		int t="static".equals(n.physics)?Physics3D.STATIC:"kinematic".equals(n.physics)?Physics3D.KINEMATIC:Physics3D.DYNAMIC; // (a character too)
		if(t==Physics3D.DYNAMIC&&n.scene()!=null&&n.scene().parent instanceof OBackground)t=Physics3D.STATIC;
		return t;
	}
	private static float[] pose(ONode3D n){ float[] w=n.worldPosition(),q=n.worldRotation(); return new float[]{w[0],w[1],w[2],q[0],q[1],q[2],q[3]}; }
	private static boolean moved(float[] a,float[] b){ for(int i=0;i<7;i++)if(Math.abs(a[i]-b[i])>1e-4f)return true; return false; }
	private void place(Physics3D.Body b,ONode3D n){
		float[] w=pose(n);
		b.position=new double[]{w[0],w[1],w[2]};
		b.rotation=new double[]{w[3],w[4],w[5],w[6]};
		placed.put(n,w);
	}

	/**
	 * The characters with turnToWalk turned toward the way their walk goes (+Z ahead, as walk3D's walkers), by at most their
	 * turnSpeed in dt seconds, upright (FOLLOW-CAMERA-3D-SPEC-ja.md §3.1); standing still, they keep the way they face
	 */
	private void turnToWalk(double dt){
		for(Map.Entry<ONode3D,Physics3D.Body> e:bodyOf.entrySet()){
			ONode3D n=e.getKey();
			Physics3D.Body b=e.getValue();
			if(!n.turnToWalk||!b.character)continue;
			double wx=b.walk[0],wz=b.walk[2];
			if(Math.hypot(wx,wz)<1e-3)continue;
			double[] q=b.rotation;
			// (+Z turned by q, across the ground)
			double fx=2*(q[0]*q[2]+q[3]*q[1]),fz=1-2*(q[0]*q[0]+q[1]*q[1]);
			double now=Math.hypot(fx,fz)<1e-9?0:Math.atan2(fx,fz),want=Math.atan2(wx,wz);
			double diff=Math.IEEEremainder(want-now,2*Math.PI),most=Math.toRadians(Math.max(0,n.turnSpeed))*dt;
			double y=now+Math.max(-most,Math.min(most,diff));
			if(Math.abs(y-now)<1e-9&&Math.abs(q[0])<1e-9&&Math.abs(q[2])<1e-9)continue;
			b.rotation=new double[]{0,Math.sin(y/2),0,Math.cos(y/2)};
			b.wake();
		}
	}

	/** The bodies' places into their nodes (only those that moved), one redraw for the scene */
	private void writeBack(Scene3DPart p){
		boolean any=false;
		for(Map.Entry<ONode3D,Physics3D.Body> e:bodyOf.entrySet()){
			Physics3D.Body b=e.getValue();
			if(b.type==Physics3D.STATIC)continue;
			ONode3D n=e.getKey();
			float[] was=placed.get(n);
			float[] now={(float)b.position[0],(float)b.position[1],(float)b.position[2],(float)b.rotation[0],(float)b.rotation[1],(float)b.rotation[2],(float)b.rotation[3]};
			if(was!=null&&!moved(was,now))continue; // (asleep, or not moved this step)
			n.setWorldPose(new float[]{(float)b.position[0],(float)b.position[1],(float)b.position[2]},
				new float[]{(float)b.rotation[0],(float)b.rotation[1],(float)b.rotation[2],(float)b.rotation[3]});
			placed.put(n,pose(n));
			any=true;
		}
		if(any)p.changed();
	}

	/** each cloth's (and soft body's) particles into its node's mesh, in the node, when they moved */
	private boolean writeSofts(){
		boolean any=false;
		for(Map.Entry<ONode3D,Soft3D> e:softOf.entrySet()){
			ONode3D n=e.getKey(); Soft3D s=e.getValue();
			Integer drawn=softDrawn.get(n);
			if(drawn!=null&&drawn==s.steps)continue;
			softDrawn.put(n,s.steps);
			any=true;
			int[] map=softVertices.get(n);
			float[] w=n.world(),inv=Math3D.invert(w);
			if(inv==null)continue;
			double[] wn=s.normals();
			float[] pos=new float[3*map.length],nor=new float[3*map.length];
			for(int v=0;v<map.length;v++){
				int i=3*map[v];
				float[] l=Math3D.transformPoint(inv,(float)s.x[i],(float)s.x[i+1],(float)s.x[i+2]);
				pos[3*v]=l[0]; pos[3*v+1]=l[1]; pos[3*v+2]=l[2];
				// a normal into the node: by the transpose of its matrix
				double nx=wn[i],ny=wn[i+1],nz=wn[i+2];
				double lx=w[0]*nx+w[1]*ny+w[2]*nz,ly=w[4]*nx+w[5]*ny+w[6]*nz,lz=w[8]*nx+w[9]*ny+w[10]*nz;
				double len=Math.sqrt(lx*lx+ly*ly+lz*lz);
				if(len>0){ lx/=len; ly/=len; lz/=len; } else ly=1;
				nor[3*v]=(float)lx; nor[3*v+1]=(float)ly; nor[3*v+2]=(float)lz;
			}
			n.setSoftShape(pos,nor);
		}
		return any;
	}

	/**
	 * collide3D / endCollide3D to both nodes of each pair that began or stopped touching. Each node's long name is made once
	 * here: a pile of bodies coming to rest begins and ends hundreds of touches a step, most of them among the same bodies.
	 */
	private void tell(){
		if(world.began.isEmpty()&&world.ended.isEmpty())return;
		Map<ONode3D,String> names=new IdentityHashMap<>();
		for(Physics3D.Body[] pair:world.began)send("collide3D",pair,names);
		for(Physics3D.Body[] pair:world.ended)send("endCollide3D",pair,names);
		world.began.clear(); world.ended.clear();
	}
	private static void send(String message,Physics3D.Body[] pair,Map<ONode3D,String> names){
		if(!(pair[0].owner instanceof ONode3D a)||!(pair[1].owner instanceof ONode3D b))return;
		TTalk.CallMessage(message,new String[]{names.computeIfAbsent(b,ONode3D::getLongName)},a);
		TTalk.CallMessage(message,new String[]{names.computeIfAbsent(a,ONode3D::getLongName)},b);
	}

	/**
	 * A node's collider (3D-BASIC-SPEC-ja.md §14.1), its scale in the world applied (worldScale): auto takes the primitive's own (box, sphere, capsule)
	 * or the hull of its points; box hx,hy,hz / sphere r / capsule r,halfHeight as the primitives write them; hull.
	 */
	/**
	 * A node's scale in the world, which its collider takes (§14.1): along each of its own axes its own scale times the nodes'
	 * over it (the length of its world matrix's axis), its own sign. Its own exactly when the nodes over it are not scaled; else
	 * five figures, so a parent turning does not make the collider again for a last digit.
	 */
	static float[] worldScale(ONode3D n){
		float[] s=n.scale,w=n.world(),out=new float[3];
		for(int k=0;k<3;k++){
			double l=Math.sqrt((double)w[4*k]*w[4*k]+(double)w[4*k+1]*w[4*k+1]+(double)w[4*k+2]*w[4*k+2]),own=Math.abs(s[k]);
			double v=Math.abs(l-own)<=1e-4*Math.max(own,1e-6)?own:fiveFigures(l);
			out[k]=(float)(s[k]<0?-v:v);
		}
		return out;
	}
	private static double fiveFigures(double v){
		if(v<=0||Double.isNaN(v)||Double.isInfinite(v))return 0;
		double q=Math.pow(10,Math.floor(Math.log10(v))-4);
		return Math.round(v/q)*q;
	}

	/** A node's collider as its parts: one, or several separated by ";", each "… at x,y,z" in the node (§14.1) */
	static List<Physics3D.Part> partsOf(ONode3D n){
		List<Physics3D.Part> out=new ArrayList<>();
		float[] ws=worldScale(n);
		String all=n.collider==null?"auto":n.collider;
		for(String piece:all.split(";")){
			String c=piece.trim();
			if(c.isEmpty())continue;
			double[] off=new double[3];
			int at=c.toLowerCase(java.util.Locale.ROOT).indexOf(" at ");
			if(at>0){
				float[] o=ONode3D.numbers(c.substring(at+4).trim());
				if(o!=null&&o.length==3)off=new double[]{o[0]*ws[0],o[1]*ws[1],o[2]*ws[2]};
				c=c.substring(0,at).trim();
			}
			String word=c.split("\\s+",2)[0].toLowerCase(java.util.Locale.ROOT);
			if(word.equals("auto")&&"character".equals(n.physics)&&!n.primitive.trim().toLowerCase(java.util.Locale.ROOT).startsWith("capsule")){
				// a character's own: an upright capsule round its shape
				Physics3D.Part body=standing(n);
				if(body!=null){ out.add(new Physics3D.Part(body.shape,sumOf(off,body.offset))); continue; }
			}
			if(word.equals("mesh")&&isStatic(n)){
				Physics3D.Shape m=meshOf(n);
				if(m!=null){ out.add(new Physics3D.Part(m,off)); continue; }
			}
			Physics3D.Shape s=shapeOf(n,c);
			if(s!=null)out.add(new Physics3D.Part(s,off));
		}
		return out;
	}

	static Physics3D.Shape shapeOf(ONode3D n){ return shapeOf(n,n.collider); }
	static Physics3D.Shape shapeOf(ONode3D n,String colliderText){
		float[] s=worldScale(n);
		float sxz=Math.max(Math.abs(s[0]),Math.abs(s[2])),smax=Math.max(sxz,Math.abs(s[1]));
		String c=colliderText==null?"auto":colliderText.trim();
		String word=c.split("\\s+",2)[0].toLowerCase(java.util.Locale.ROOT);
		float[] v=ONode3D.numbers(c.contains(" ")?c.substring(c.indexOf(' ')+1):"");
		if(v==null)v=new float[0];
		if(word.equals("auto")){
			if(!n.asset.isEmpty()||n.isScriptMesh())return hull(n);
			String[] pw=n.primitive.trim().split("\\s+",2);
			word=pw[0].toLowerCase(java.util.Locale.ROOT);
			v=ONode3D.numbers(pw.length>1?pw[1]:"");
			if(v==null)v=new float[0];
			if(word.equals("plane")||word.equals("cylinder"))return hull(n);
		}
		switch(word){
			case "sphere": return Physics3D.Shape.sphere((v.length>0?v[0]:0.5f)*smax);
			case "capsule":{
				float r=(v.length>0?v[0]:0.25f)*sxz,half=(v.length>1?v[1]:0.5f)*Math.abs(s[1]);
				return Physics3D.Shape.capsule(r,2*(half+r));
			}
			case "hull": case "mesh": return hull(n); // (a mesh only for static ground: else its hull)
			default:{ // box
				float hx=v.length>0?v[0]:0.5f,hy=v.length>1?v[1]:hx,hz=v.length>2?v[2]:hx;
				return Physics3D.Shape.box(2*hx*Math.abs(s[0]),2*hy*Math.abs(s[1]),2*hz*Math.abs(s[2]));
			}
		}
	}
	private static double[] sumOf(double[] a,double[] b){ return new double[]{a[0]+b[0],a[1]+b[1],a[2]+b[2]}; }
	/** static ground: static, or a background's node (every body there stands still) */
	private static boolean isStatic(ONode3D n){
		return "static".equals(n.physics)||(n.scene()!=null&&n.scene().parent instanceof OBackground);
	}
	/** a node's triangles (scaled) as a mesh collider, or null */
	private static Physics3D.Shape meshOf(ONode3D n){
		Render3DScene.Mesh m=n.mesh();
		if(m==null||m.positions.length<9)return null;
		float[] ws=worldScale(n);
		double[][] pts=new double[m.positions.length/3][];
		for(int i=0;i<pts.length;i++)pts[i]=new double[]{m.positions[3*i]*ws[0],m.positions[3*i+1]*ws[1],m.positions[3*i+2]*ws[2]};
		int[] idx=m.indices;
		int count=idx==null?pts.length/3:idx.length/3;
		boolean mirrored=(ws[0]<0)^(ws[1]<0)^(ws[2]<0); // (a mirroring scale turns its triangles round)
		int[][] tris=new int[count][];
		for(int t=0;t<count;t++){
			int a=idx==null?3*t:idx[3*t],b=idx==null?3*t+1:idx[3*t+1],c=idx==null?3*t+2:idx[3*t+2];
			tris[t]=mirrored?new int[]{a,c,b}:new int[]{a,b,c};
		}
		return Physics3D.Shape.mesh(pts,tris);
	}
	/** an upright capsule round a node's shape (a character), at the middle of its box */
	private static Physics3D.Part standing(ONode3D n){
		Render3DScene.Mesh m=n.mesh();
		if(m==null||m.positions.length<3)return null;
		float[] ws=worldScale(n);
		double[] lo={1e30,1e30,1e30},hi={-1e30,-1e30,-1e30};
		for(int i=0;i+2<m.positions.length;i+=3)for(int k=0;k<3;k++){ double v=m.positions[i+k]*ws[k]; lo[k]=Math.min(lo[k],v); hi[k]=Math.max(hi[k],v); }
		double r=Math.max(0.01,Math.max(hi[0]-lo[0],hi[2]-lo[2])/2),h=Math.max(2*r,hi[1]-lo[1]);
		return new Physics3D.Part(Physics3D.Shape.capsule(r,h),new double[]{(lo[0]+hi[0])/2,(lo[1]+hi[1])/2,(lo[2]+hi[2])/2});
	}
	private static Physics3D.Shape hull(ONode3D n){
		Render3DScene.Mesh m=n.mesh();
		float[] ws=worldScale(n);
		if(m==null||m.positions.length<12)return Physics3D.Shape.box(Math.abs(ws[0]),Math.abs(ws[1]),Math.abs(ws[2]));
		List<double[]> pts=new ArrayList<>();
		for(int i=0;i+2<m.positions.length;i+=3)pts.add(new double[]{m.positions[i]*ws[0],m.positions[i+1]*ws[1],m.positions[i+2]*ws[2]});
		Physics3D.Shape h=Physics3D.Shape.hull(pts);
		if(h!=null)return h;
		// flat (a plane): its points again 10 cm behind it (below a floor), so nothing fast passes through a sheet of no thickness
		double[] lo={1e30,1e30,1e30},hi={-1e30,-1e30,-1e30};
		for(double[] p:pts)for(int k=0;k<3;k++){ lo[k]=Math.min(lo[k],p[k]); hi[k]=Math.max(hi[k],p[k]); }
		int thin=0;
		for(int k=1;k<3;k++)if(hi[k]-lo[k]<hi[thin]-lo[thin])thin=k;
		List<double[]> thick=new ArrayList<>(pts);
		for(double[] p:pts){ double[] q=p.clone(); q[thin]-=0.1; thick.add(q); }
		h=Physics3D.Shape.hull(thick);
		return h!=null?h:Physics3D.Shape.box(Math.max(0.01,hi[0]-lo[0]),Math.max(0.01,hi[1]-lo[1]),Math.max(0.01,hi[2]-lo[2]));
	}
}
