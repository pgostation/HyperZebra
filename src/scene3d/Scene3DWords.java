/**
 * The 3D functions (3D-BASIC-SPEC-ja.md §4.4), called like an external after the stack's own handlers and externals:
 * <pre>
 *   clickNode3D()                      the long id of the node the last click on a scene hit (empty: none)
 *   clickPoint3D()   clickNormal3D()   where it hit, world x,y,z, and the face's normal there
 *   screenLoc3D(x,y,z [,scene])        a world point → card h,v (empty when behind the camera)
 *   ray3D(h,v [,scene])                a card point → the ray ox,oy,oz,dx,dy,dz
 *   rayCast3D(ox,oy,oz,dx,dy,dz [,scene])  the first hit: x,y,z,distance,long id of the node (empty: none)
 * </pre>
 * and the physics' (§14.1), where dx,dy,dz is how far as well as which way:
 * <pre>
 *   rayCastBody3D(ox,oy,oz,dx,dy,dz [,scene])        the first body: x,y,z,distance,nx,ny,nz,long id (empty: none)
 *   sphereCastBody3D(r,ox,oy,oz,dx,dy,dz [,scene])   the first body a ball moving so touches (the same)
 *   bodiesNear3D(x,y,z,r [,scene])                   the long ids of the bodies a ball there touches, one a line
 *   bodiesIn3D(x1,y1,z1,x2,y2,z2 [,scene])           those a box between two corners touches
 * </pre>
 * each with a last parameter groups after the scene ("" for the card's) to look only at the bodies in those collision groups
 * (the same text as collidesWith: all, none or group numbers).
 * scene: the name or number of a scene3D on this card or its background (the card's first scene when left out).
 * <p>
 * The presets' (3D-MODELER-SPEC-ja.md):
 * <pre>
 *   presets3D([layer or category])     the shape presets' ids, one a line (material, texture, sky: those presets')
 *   height3D(x,z [,model])             the ground's height under a world point (empty: no ground there)
 *   bounds3D(node)                     its world box and what is in it: x1,y1,z1,x2,y2,z2
 *   rooms3D(model)                     a dungeon's rooms: each one's middle on its floor, world x,y,z, one a line
 * </pre>
 * Walking (3D-RPG-SAMPLE-SPEC-ja.md §4.1):
 * <pre>
 *   walkPoint3D(x,y,z [,radius])       the point nearest it a walker that wide can stand on (empty: nowhere walkable)
 *   walkPath3D(model, x,y,z)           the points its walk there would turn at, x,y,z one a line (empty: none)
 *   distance3D(a, b)                   how far apart two places are (m): each a 3D node or x,y,z
 *   nodesNear3D(a, r [,nameStart])     the long ids of the models within r m of a (a 3D node, left out, or x,y,z), nearest
 *                                      first, one a line; only those whose name starts so when given
 * </pre>
 */
final class Scene3DWords {
	private Scene3DWords(){}

	/** The functions answered here (lower case); the script checker knows them too (ScriptLint) */
	static final java.util.Set<String> FUNCTIONS=java.util.Set.of("clicknode3d","clickpoint3d","clicknormal3d","screenloc3d","ray3d",
		"raycast3d","texturefromimagedata3d","raycastbody3d","spherecastbody3d","bodiesnear3d","bodiesin3d",
		"presets3d","height3d","bounds3d","rooms3d","walkpoint3d","walkpath3d","distance3d","nodesnear3d","shaders3d","cameravector3d");

	static boolean handles(String message,boolean isFunc){
		return isFunc&&FUNCTIONS.contains(message.toLowerCase(java.util.Locale.ROOT));
	}

	static String run(String message,String[] params) throws xTalkException {
		switch(message.toLowerCase(java.util.Locale.ROOT)){
			case "raycastbody3d": case "spherecastbody3d": case "bodiesnear3d": case "bodiesin3d": return physics(message,params);
			case "texturefromimagedata3d":
				if(params.length!=3)throw new xTalkException("Use textureFromImageData3D(data, width, height)");
				return Scene3DTextures.fromImageData(params[0],params[1],params[2]);
			case "presets3d": return Scene3DPresets.presets(params.length>0?params[0]:"");
			case "shaders3d": return StackShaders3D.list(HZ.stack()); // (the built-in shaders, then the stack's own: SHADER-SPEC-ja.md §5.2)
			case "height3d":{
				if(params.length<2)throw new xTalkException("Use height3D(x, z [, model])");
				ONode3D g=params.length>2&&!params[2].isBlank()?node(params[2]):null;
				if(params.length>2&&!params[2].isBlank()&&g==null)throw new xTalkException("No such model3D: {0}",params[2]);
				return Scene3DPresets.height(params[0],params[1],g);
			}
			case "bounds3d":{
				if(params.length<1)throw new xTalkException("Use bounds3D(model3D …)");
				ONode3D n=node(params[0]);
				if(n==null)throw new xTalkException("No such model3D: {0}",params[0]);
				return Scene3DPresets.bounds(n);
			}
			case "rooms3d":{
				if(params.length<1)throw new xTalkException("Use rooms3D(model3D …)");
				ONode3D n=node(params[0]);
				if(n==null)throw new xTalkException("No such model3D: {0}",params[0]);
				Presets3D.Made m=Scene3DPresets.made(n);
				if(m==null||m.rooms==null)return "";
				StringBuilder b=new StringBuilder();
				float[] w=n.world();
				for(float[] p:m.rooms){ if(b.length()>0)b.append('\n'); b.append(ONode3D.nums(Math3D.transformPoint(w,p[0],p[1],p[2]))); }
				return b.toString();
			}
			case "walkpoint3d":{
				if(params.length<3)throw new xTalkException("Use walkPoint3D(x, y, z [, radius])");
				float[] p=numbers("walkPoint3D",params,3);
				int used=numberParams(params,3);
				float r=used<params.length&&params[used]!=null&&!params[used].isBlank()?ONode3D.number("radius",params[used]):0.3f;
				OStack st=HZ.stack();
				Scene3DPart w=st==null||st.curCard==null?null:Scene3DWorld.shown(st.curCard);
				NavGrid3D g=w==null?null:Walk3D.grid(w,null);
				float[] at=g==null?null:g.nearestPoint(p[0],p[2],r);
				return at==null?"":ONode3D.nums(at);
			}
			case "walkpath3d":{
				if(params.length<2)throw new xTalkException("Use walkPath3D(model3D …, x, y, z)");
				ONode3D n=node(params[0]);
				if(n==null)throw new xTalkException("No such model3D: {0}",params[0]);
				String[] rest=java.util.Arrays.copyOfRange(params,1,params.length);
				float[] p=numbers("walkPath3D",rest,3);
				NavGrid3D g=n.part()==null?null:Walk3D.grid(n.part(),n);
				java.util.List<float[]> path=g==null?null:g.path(n.worldPosition(),p,n.walkRadius,null);
				if(path==null)return "";
				StringBuilder b=new StringBuilder();
				for(float[] q:path){ if(b.length()>0)b.append('\n'); b.append(ONode3D.nums(q)); }
				return b.toString();
			}
			case "distance3d":{
				java.util.List<float[]> at=new java.util.ArrayList<>();
				int i=0;
				while(i<params.length&&at.size()<2){
					String q=params[i]==null?"":params[i].trim();
					float[] v=ONode3D.numbers(q);
					if(v!=null&&v.length==3){ at.add(v); i++; continue; }
					if(v!=null&&v.length==1&&i+2<params.length){
						float[] x=ONode3D.numbers(q+","+params[i+1]+","+params[i+2]);
						if(x!=null&&x.length==3){ at.add(x); i+=3; continue; }
					}
					ONode3D n=node(q);
					if(n==null)throw new xTalkException("distance3D takes two 3D objects or points x,y,z: {0}",q);
					at.add(n.worldPosition()); i++;
				}
				if(at.size()!=2)throw new xTalkException("Use distance3D(a, b): each a 3D object or x,y,z");
				float[] a=at.get(0),b=at.get(1);
				float dx=a[0]-b[0],dy=a[1]-b[1],dz=a[2]-b[2];
				return ONode3D.num((float)Math.sqrt(dx*dx+dy*dy+dz*dz));
			}
			case "nodesnear3d":{
				// the place: a node (left out of the answer) or x,y,z; then the radius, then a name's start
				if(params.length<2)throw new xTalkException("Use nodesNear3D(a, radius [, nameStart]): a is a 3D object or x,y,z");
				float[] at; ONode3D self=null; int i;
				float[] v=ONode3D.numbers(params[0]==null?"":params[0].trim());
				if(v!=null&&v.length==3){ at=v; i=1; }
				else if(v!=null&&v.length==1&&params.length>=4&&ONode3D.numbers(params[0]+","+params[1]+","+params[2])!=null){ at=ONode3D.numbers(params[0]+","+params[1]+","+params[2]); i=3; }
				else{ self=node(params[0]); if(self==null)throw new xTalkException("nodesNear3D takes a 3D object or x,y,z: {0}",params[0]); at=self.worldPosition(); i=1; }
				if(i>=params.length)throw new xTalkException("Use nodesNear3D(a, radius [, nameStart])");
				float[] r=ONode3D.numbers(params[i].trim());
				if(r==null||r.length!=1||!(r[0]>=0))throw new xTalkException("nodesNear3D needs a radius in metres: {0}",params[i]);
				String start=i+1<params.length&&params[i+1]!=null?params[i+1].trim().toLowerCase(java.util.Locale.ROOT):"";
				java.util.List<ONode3D> found=new java.util.ArrayList<>();
				java.util.Map<ONode3D,Float> far=new java.util.IdentityHashMap<>();
				OStack st=HZ.stack();
				Scene3DPart w=self!=null?self.part():st==null||st.curCard==null?null:Scene3DWorld.shown(st.curCard);
				if(w!=null)for(ONode3D n:w.shownNodes()){
					if(n==self||n.kind!=ONode3D.MODEL||!n.isShown())continue;
					if(!start.isEmpty()&&!n.name.toLowerCase(java.util.Locale.ROOT).startsWith(start))continue;
					float[] p=n.worldPosition();
					float dx=p[0]-at[0],dy=p[1]-at[1],dz=p[2]-at[2],d=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
					if(d<=r[0]){ found.add(n); far.put(n,d); }
				}
				found.sort((a,b)->Float.compare(far.get(a),far.get(b)));
				StringBuilder sb=new StringBuilder();
				for(ONode3D n:found){ if(sb.length()>0)sb.append('\n'); sb.append(n.getLongId()); }
				return sb.toString();
			}
			case "clicknode3d": return Scene3DPart.clickNode==null?"":Scene3DPart.clickNode.getLongId();
			case "clickpoint3d": return Scene3DPart.clickPoint==null?"":ONode3D.nums(Scene3DPart.clickPoint);
			case "clicknormal3d": return Scene3DPart.clickNormal==null?"":ONode3D.nums(Scene3DPart.clickNormal);
			case "cameravector3d":{
				// a way on the picture (x right, y down: actionVector's) as a way along the ground, x,0,z, times the speed: walking
				// the way the stick is pushed as the camera sees it (FOLLOW-CAMERA-3D-SPEC-ja.md §3.2)
				float[] xy=numbers("cameraVector3D",params,2);
				int used=numberParams(params,2);
				float speed=1;
				if(used<params.length&&params[used]!=null&&!params[used].trim().isEmpty()){
					float[] sp=ONode3D.numbers(params[used]);
					if(sp!=null&&sp.length==1){ speed=sp[0]; used++; }
				}
				OShape scene;
				try{ scene=scene(java.util.Arrays.copyOfRange(params,used,params.length),0); }
				catch(xTalkException e){ if(used<params.length&&params[used]!=null&&!params[used].trim().isEmpty())throw e; scene=null; } // (no 3D: as a camera looking along -Z)
				ONode3D cam=scene==null?null:Scene3DPart.seenIn(scene.scene3d).camera();
				return ONode3D.nums(groundVector(cam==null?Math3D.quatIdentity():cam.worldRotation(),xy[0],xy[1],speed));
			}
			case "screenloc3d":{
				float[] p=numbers("screenLoc3D",params,3);
				OShape scene=scene(params,3);
				Render3DScene s=scene.scene3d.scene();
				int[] rr=view(scene); // (the main camera's rect in a card's space)
				float[] at=Pick3D.project(s.camera,p[0],p[1],p[2],Math.max(1,rr[2]-rr[0]),Math.max(1,rr[3]-rr[1]));
				return at==null?"":Math.round(scene.left+rr[0]+at[0])+","+Math.round(scene.top+rr[1]+at[1]);
			}
			case "ray3d":{
				float[] p=numbers("ray3D",params,2);
				OShape scene=scene(params,2);
				int[] rr=view(scene);
				Pick3D.Ray r=Pick3D.rayThrough(scene.scene3d.scene().camera,p[0]-scene.left-rr[0]+0.5f,p[1]-scene.top-rr[1]+0.5f,Math.max(1,rr[2]-rr[0]),Math.max(1,rr[3]-rr[1]));
				return ONode3D.nums(r.ox,r.oy,r.oz,r.dx,r.dy,r.dz);
			}
			case "raycast3d":{
				float[] p=numbers("rayCast3D",params,6);
				OShape scene=scene(params,6);
				Scene3DPart part=scene.scene3d;
				Render3DScene s=part.scene();
				java.util.List<ONode3D> shownNodes=part.shownNodes();
				Pick3D.Hit h=Pick3D.cast(s,new Pick3D.Ray(p[0],p[1],p[2],p[3],p[4],p[5]),n->{
					for(ONode3D o:shownNodes)if(o.renderNode==n)return o.pickable;
					return true;
				});
				ONode3D n=part.nodeOf(h);
				return n==null?"":ONode3D.nums(h.x,h.y,h.z,h.distance)+","+n.getLongId();
			}
		}
		return "";
	}

	/**
	 * A way on the picture (x to the right, y down) as a way along the ground for a camera turned by q, times speed: up the
	 * picture is where the camera looks across the ground (looking straight down, where its top points)
	 */
	static float[] groundVector(float[] q,double x,double y,double speed){
		float[] f=Math3D.rotate(q,new float[]{0,0,-1}),u=Math3D.rotate(q,new float[]{0,1,0});
		double fx=f[0],fz=f[2],l=Math.hypot(fx,fz);
		if(l<1e-3){ fx=u[0]; fz=u[2]; l=Math.hypot(fx,fz); }
		if(l<1e-9){ fx=0; fz=-1; l=1; }
		fx/=l; fz/=l;
		double rx=-fz,rz=fx; // (the picture's right, across the ground)
		double wx=(rx*x-fx*y)*speed,wz=(rz*x-fz*y)*speed;
		return new float[]{(float)wx+0f,0,(float)wz+0f};
	}

	/** A node of this card's 3D (its space, its background's, its scene3D parts) from a reference, name or id, or null */
	static ONode3D node(String ref){
		OStack st=HZ.stack();
		if(st==null||st.curCard==null)return null;
		String t=ref.trim();
		String lower=t.toLowerCase(java.util.Locale.ROOT);
		for(String w:new String[]{"card ","cd ","bkgnd ","background ","bg "})if(lower.startsWith(w)){ t=t.substring(w.length()).trim(); lower=t.toLowerCase(java.util.Locale.ROOT); break; }
		for(String w:new String[]{"model3d ","node3d ","camera3d ","light3d ","emitter3d "})if(lower.startsWith(w)){ t=t.substring(w.length()).trim(); lower=t.toLowerCase(java.util.Locale.ROOT); break; }
		int id=-1; String name=null;
		if(lower.startsWith("id ")){ // (a long id: "id 5 of card id 3001")
			String num=t.substring(3).trim();
			int sp=num.indexOf(' ');
			if(sp>0)num=num.substring(0,sp);
			try{ id=Integer.parseInt(num); }catch(NumberFormatException e){ return null; }
		}
		else name=t.length()>1&&t.startsWith("\"")&&t.endsWith("\"")?t.substring(1,t.length()-1):t;
		java.util.List<Scene3DPart> parts=new java.util.ArrayList<>();
		Scene3DPart w=Scene3DWorld.shown(st.curCard);
		if(w!=null)parts.add(w);
		for(OCardBase owner:new OCardBase[]{st.curCard,st.curCard.bg})if(owner!=null)for(OShape sh:owner.shapeList)if(sh.scene3d!=null&&!Scene3DWorld.is(sh))parts.add(sh.scene3d);
		for(Scene3DPart p:parts)for(ONode3D n:p.shownNodes())if(id>=0?n.id==id:n.name.equalsIgnoreCase(name))return n;
		return null;
	}

	/** the physics queries */
	private static String physics(String message,String[] params) throws xTalkException {
		String m=message.toLowerCase(java.util.Locale.ROOT);
		int count=switch(m){ case "raycastbody3d","bodiesin3d"->6; case "spherecastbody3d"->7; default->4; };
		String name=switch(m){ case "raycastbody3d"->"rayCastBody3D"; case "spherecastbody3d"->"sphereCastBody3D"; case "bodiesin3d"->"bodiesIn3D"; default->"bodiesNear3D"; };
		float[] p=numbers(name,params,count);
		OShape scene=scene(params,count);
		Physics3D w=ScenePhysics3D.worldOf(scene.scene3d);
		if(w==null)return "";
		int at=numberParams(params,count)+1; // (after the scene)
		long mask=at<params.length&&params[at]!=null?ONode3D.groupsOf(params[at]):-1L;
		switch(m){
			case "raycastbody3d","spherecastbody3d":{
				int o=m.equals("raycastbody3d")?0:1;
				if(o==1&&p[0]<=0)throw new xTalkException("sphereCastBody3D needs a radius above 0");
				double[] from={p[o],p[o+1],p[o+2]},travel={p[o+3],p[o+4],p[o+5]};
				Physics3D.Hit h=o==0?w.rayCast(from,travel,null,mask):w.sphereCast(p[0],from,travel,null,mask);
				ONode3D n=h==null?null:ScenePhysics3D.nodeOf(h.body);
				if(n==null)return "";
				double dist=h.fraction*Math.sqrt(travel[0]*travel[0]+travel[1]*travel[1]+travel[2]*travel[2]);
				return ONode3D.nums((float)h.point[0],(float)h.point[1],(float)h.point[2],(float)dist,(float)h.normal[0],(float)h.normal[1],(float)h.normal[2])
					+","+n.getLongId(); // (the id last: it may hold commas)
			}
			default:{
				java.util.List<Physics3D.Body> in;
				if(m.equals("bodiesnear3d")){
					if(p[3]<=0)throw new xTalkException("bodiesNear3D needs a radius above 0");
					in=w.touching(Physics3D.Shape.sphere(p[3]),new double[]{p[0],p[1],p[2]},null,mask);
				}else{
					double[] lo={Math.min(p[0],p[3]),Math.min(p[1],p[4]),Math.min(p[2],p[5])},hi={Math.max(p[0],p[3]),Math.max(p[1],p[4]),Math.max(p[2],p[5])};
					in=w.touching(Physics3D.Shape.box(Math.max(1e-3,hi[0]-lo[0]),Math.max(1e-3,hi[1]-lo[1]),Math.max(1e-3,hi[2]-lo[2])),
						new double[]{(lo[0]+hi[0])/2,(lo[1]+hi[1])/2,(lo[2]+hi[2])/2},null,mask);
				}
				StringBuilder b=new StringBuilder();
				for(Physics3D.Body body:in){
					ONode3D n=ScenePhysics3D.nodeOf(body);
					if(n==null)continue;
					if(b.length()>0)b.append('\n');
					b.append(n.getLongId());
				}
				return b.toString();
			}
		}
	}

	/** Where the scene's main camera draws, in the part (a card's space: its camera's rect) */
	private static int[] view(OShape scene){
		Scene3DPart p=scene.scene3d;
		return p.world?p.rectOf(p.camera()):new int[]{0,0,scene.width,scene.height};
	}

	/** count numbers from the parameters (one parameter "1,2,3" or separate ones) */
	private static float[] numbers(String fn,String[] params,int count) throws xTalkException {
		StringBuilder b=new StringBuilder();
		int used=0;
		for(String p:params){
			if(p==null)continue;
			if(ONode3D.numbers(b.length()==0?p:b+","+p)==null)break;
			if(b.length()>0)b.append(',');
			b.append(p.trim());
			used++;
			float[] v=ONode3D.numbers(b.toString());
			if(v!=null&&v.length>=count)break;
		}
		float[] v=ONode3D.numbers(b.toString());
		if(v==null||v.length!=count)throw new xTalkException("{0} needs {1} numbers",fn,count);
		return v;
	}

	/** the parameters that were numbers: as many as it took to make the count */
	private static int numberParams(String[] params,int numbers){
		int used=0,got=0;
		while(used<params.length&&got<numbers){
			float[] v=params[used]==null?null:ONode3D.numbers(params[used]);
			if(v==null)break;
			got+=v.length; used++;
		}
		return used;
	}

	/** The scene named by the parameter after the numbers, or the card's first */
	private static OShape scene(String[] params,int numbers) throws xTalkException {
		int used=numberParams(params,numbers);
		String name=used<params.length&&params[used]!=null?params[used].trim():"";
		OStack st=HZ.stack();
		if(st==null||st.curCard==null)throw new xTalkException("There is no scene3D on this card");
		if(name.isEmpty()){ // the card's 3D space when it has anything in it (3D-BASIC-SPEC-ja.md §4.4, 0.5)
			Scene3DPart w=Scene3DWorld.shown(st.curCard);
			if(w!=null&&!w.shownNodes().isEmpty())return w.shape;
		}
		for(OCardBase owner:new OCardBase[]{st.curCard,st.curCard.bg}){
			if(owner==null)continue;
			int number=0;
			for(OShape sh:owner.shapeList){
				if(sh.scene3d==null)continue;
				number++;
				if(name.isEmpty()||sh.name.equalsIgnoreCase(name)||name.equals(Integer.toString(number)))return sh;
			}
		}
		throw new xTalkException(name.isEmpty()?"There is no scene3D on this card":"No such scene3D: {0}",name);
	}
}
