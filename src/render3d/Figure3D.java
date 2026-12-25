import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Made figures (3D-MODELER-SPEC-ja.md §5, version 3): a skeleton, a body built round it from lofted rings whose vertices are
 * each weighted to one or two bones, morph targets, and motions made as clips. The result is a {@link GltfAnimation} like a
 * skinned glTF model's, so playing, posing, picking and drawing (CPU skinning: software, desktop GPU, browser) are the ones
 * glTF models already have. Everything comes from the recipe: the same recipe, the same figure and the same motions.
 * <p>
 * Bones are placed in the bind pose (standing, arms hanging) by their world places; each bone's rest turn is none, so a
 * motion is a turn of a bone in its parent's axes. The body stands on y = 0 and faces +Z; its left is +X.
 */
final class Figure3D {
	// ================================================================== the skeleton

	/** Bones by name, each with its parent and its place in the bind pose */
	static final class Rig {
		final List<String> names=new ArrayList<>();
		final List<Integer> parents=new ArrayList<>();
		final List<float[]> at=new ArrayList<>();
		final Map<String,Integer> index=new LinkedHashMap<>();
		int bone(String name,String parent,float x,float y,float z){
			int p=parent==null?-1:index.get(parent);
			names.add(name); parents.add(p); at.add(new float[]{x,y,z});
			index.put(name,names.size()-1);
			return names.size()-1;
		}
		int of(String name){ Integer i=index.get(name); return i==null?0:i; }
		float[] place(String name){ return at.get(of(name)); }
		int size(){ return names.size(); }
	}

	// ================================================================== a body: vertices with their bones

	/** The mesh being built with each vertex's two bones and weights, and the morph targets */
	static final class Body {
		final MeshBuilder3D b=new MeshBuilder3D();
		final Rig rig;
		/** four bones and weights a vertex (a loft's take two) */
		private int[] j=new int[2048]; private float[] w=new float[2048];
		/** the bones as the body was carved (arms held out, legs apart: Sculpt3D), or null: as they are at rest */
		float[][] carved;
		/** turns of the bones at rest (a bird's folded wings), or null */
		float[][] restTurns;
		final Map<String,Map<Integer,float[]>> morphs=new LinkedHashMap<>();
		/** the material presets of the slots (slot 1 = index 0: the figure's own) */
		final List<String> looks=new ArrayList<>();
		Body(Rig rig,String own){ this.rig=rig; looks.add(own); }
		/** the slot of a material preset (added the first time) */
		int slot(String look){ int i=looks.indexOf(look); if(i<0){ looks.add(look); i=looks.size()-1; } return i; }
		int mark(){ return b.vertexCount(); }
		/** the vertices made since a mark move with bone a (weight 1-k) and bone c (weight k) */
		void bind(int mark,int a,int c,float k){
			for(int v=mark;v<b.vertexCount();v++)set(v,a,c,k);
		}
		void set(int v,int a,int c,float k){
			room(v);
			j[v*4]=a; j[v*4+1]=c; w[v*4]=1-k; w[v*4+1]=k;
			j[v*4+2]=j[v*4+3]=0; w[v*4+2]=w[v*4+3]=0;
		}
		private void room(int v){
			if(v*4+4>j.length){ j=java.util.Arrays.copyOf(j,Math.max(j.length*2,v*4+4)); w=java.util.Arrays.copyOf(w,Math.max(w.length*2,v*4+4)); }
		}
		/** a vertex's bones and weights, up to four */
		void set(int v,int[] bones,float[] weights){
			room(v);
			for(int q=0;q<4;q++){ j[v*4+q]=bones[q]; w[v*4+q]=weights[q]; }
		}
		/** a vertex's move in a morph target */
		void morph(String name,int v,float dx,float dy,float dz){
			morphs.computeIfAbsent(name,k->new LinkedHashMap<>()).put(v,new float[]{dx,dy,dz});
		}
		float[] pos(int v){ return b.position(v); }
		/** the first bone of a vertex */
		int boneOf(int v){ return j[v*4]; }
		/** vertex c takes vertex v's bones and weights */
		void copyWeights(int v,int c){ room(c); for(int q=0;q<4;q++){ j[c*4+q]=j[v*4+q]; w[c*4+q]=w[v*4+q]; } }
	}

	/** A ring of a loft: its middle, the two half axes across it, its bones and weight, and the slot of the band after it */
	static final class Ring {
		float[] c,u,v; float ru,rv; int a,b; float k; int slot;
		Ring(float[] c,float[] u,float[] v,float ru,float rv,int a,int b,float k,int slot){ this.c=c; this.u=u; this.v=v; this.ru=ru; this.rv=rv; this.a=a; this.b=b; this.k=k; this.slot=slot; }
	}
	/**
	 * Rings joined into a tube (sides vertices round each), closed at the ends that ask for it; a ring's vertices are its
	 * bones'. Returns the first vertex of each ring.
	 */
	static int[] loft(Body body,List<Ring> rings,int sides,boolean capStart,boolean capEnd){
		MeshBuilder3D b=body.b;
		int[] first=new int[rings.size()];
		for(int r=0;r<rings.size();r++){
			Ring g=rings.get(r);
			first[r]=b.vertexCount();
			for(int i=0;i<=sides;i++){
				double t=Math.PI*2*i/sides;
				float cs=(float)Math.cos(t),sn=(float)Math.sin(t);
				float x=g.c[0]+g.u[0]*g.ru*cs+g.v[0]*g.rv*sn,y=g.c[1]+g.u[1]*g.ru*cs+g.v[1]*g.rv*sn,z=g.c[2]+g.u[2]*g.ru*cs+g.v[2]*g.rv*sn;
				float nx=g.u[0]*cs/Math.max(1e-4f,g.ru)+g.v[0]*sn/Math.max(1e-4f,g.rv),ny=g.u[1]*cs/Math.max(1e-4f,g.ru)+g.v[1]*sn/Math.max(1e-4f,g.rv),nz=g.u[2]*cs/Math.max(1e-4f,g.ru)+g.v[2]*sn/Math.max(1e-4f,g.rv);
				float l=(float)Math.sqrt(nx*nx+ny*ny+nz*nz); if(l>0){ nx/=l; ny/=l; nz/=l; }
				int v=b.vertex(x,y,z,nx,ny,nz,(float)i/sides,(float)r/Math.max(1,rings.size()-1));
				body.set(v,g.a,g.b,g.k);
			}
		}
		for(int r=0;r+1<rings.size();r++){
			b.slot=rings.get(r).slot;
			for(int i=0;i<sides;i++){
				int a=first[r]+i,c=first[r+1]+i;
				float[] pa=b.position(a),pc=b.position(c+1);
				float[] mid=mid(rings.get(r).c,rings.get(r+1).c);
				b.quad(a,a+1,c+1,c,(pa[0]+pc[0])/2-mid[0],(pa[1]+pc[1])/2-mid[1],(pa[2]+pc[2])/2-mid[2]);
			}
		}
		if(capStart)cap(body,rings.get(0),first[0],sides,rings.size()>1?sub(rings.get(0).c,rings.get(1).c):new float[]{0,-1,0});
		if(capEnd){ int last=rings.size()-1; cap(body,rings.get(last),first[last],sides,last>0?sub(rings.get(last).c,rings.get(last-1).c):new float[]{0,1,0}); }
		return first;
	}
	private static void cap(Body body,Ring g,int first,int sides,float[] out){
		MeshBuilder3D b=body.b;
		float l=(float)Math.sqrt(out[0]*out[0]+out[1]*out[1]+out[2]*out[2]); if(l>0){ out[0]/=l; out[1]/=l; out[2]/=l; }
		b.slot=g.slot;
		int c=b.vertex(g.c[0],g.c[1],g.c[2],out[0],out[1],out[2],0.5f,0.5f);
		body.set(c,g.a,g.b,g.k);
		for(int i=0;i<sides;i++)b.triangleFacing(c,first+i,first+i+1,out[0],out[1],out[2]);
	}
	static float[] sub(float[] a,float[] b){ return new float[]{a[0]-b[0],a[1]-b[1],a[2]-b[2]}; }
	static float[] add(float[] a,float[] b,float k){ return new float[]{a[0]+b[0]*k,a[1]+b[1]*k,a[2]+b[2]*k}; }
	static float[] mid(float[] a,float[] b){ return new float[]{(a[0]+b[0])/2,(a[1]+b[1])/2,(a[2]+b[2])/2}; }
	static float[] lerp(float[] a,float[] b,float t){ return new float[]{a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t,a[2]+(b[2]-a[2])*t}; }
	static float[] unit(float[] a){ float l=(float)Math.sqrt(a[0]*a[0]+a[1]*a[1]+a[2]*a[2]); return l>0?new float[]{a[0]/l,a[1]/l,a[2]/l}:new float[]{0,1,0}; }
	static float lengthOf(float[] a){ return (float)Math.sqrt(a[0]*a[0]+a[1]*a[1]+a[2]*a[2]); }
	static float[] cross(float[] a,float[] b){ return new float[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]}; }
	/** two axes across a direction (the first as near `hint` as it can be) */
	static float[][] across(float[] dir,float[] hint){
		float[] d=unit(dir);
		float[] v=unit(cross(d,hint));
		if(Float.isNaN(v[0])||(v[0]==0&&v[1]==1&&v[2]==0&&Math.abs(d[1])>0.99f))v=unit(cross(d,new float[]{0,0,1}));
		float[] u=unit(cross(v,d));
		return new float[][]{u,v};
	}

	/**
	 * A limb from one place to another: rings along it with radii from ra to rb (and a bulge in the middle), its first rings
	 * shared with the parent bone (bent joints keep their skin), the slot each ring band takes
	 */
	static void limb(Body body,float[] from,float[] to,float ra,float rb,float bulge,int rings,int sides,int bone,int parent,float[] hint,
			java.util.function.IntUnaryOperator slotOf,boolean capStart,boolean capEnd,float flat){
		float[] d=sub(to,from);
		float[][] ax=across(d,hint);
		List<Ring> rs=new ArrayList<>();
		for(int i=0;i<rings;i++){
			float t=(float)i/(rings-1);
			float r=ra+(rb-ra)*t+bulge*(float)Math.sin(Math.PI*t);
			float k=parent<0?0:Math.max(0,0.5f-t*2.5f); // (the parent's share at the joint)
			rs.add(new Ring(lerp(from,to,t),ax[0],ax[1],r,r*flat,bone,parent<0?bone:parent,k,slotOf.applyAsInt(i)));
		}
		loft(body,rs,sides,capStart,capEnd);
	}

	// ================================================================== making the result

	/** The figure as a made thing: its mesh, slots, and its rig (nodes, skin, morph targets, clips) */
	static Presets3D.Made finish(Body body,Map<String,Motion> motions,float[] clipLength,boolean[] loops){
		Render3DScene.Mesh mesh=body.b.mesh();
		Rig rig=body.rig;
		GltfAnimation a=new GltfAnimation();
		// node 0: the mesh (its morph weights); nodes 1…: the bones
		GltfAnimation.Joint root=new GltfAnimation.Joint();
		root.weights=new float[body.morphs.size()];
		a.nodes.add(root); a.order.add(0);
		for(int i=0;i<rig.size();i++){
			GltfAnimation.Joint jt=new GltfAnimation.Joint();
			int p=rig.parents.get(i);
			float[] at=rig.at.get(i),pat=p<0?new float[3]:rig.at.get(p);
			jt.t=sub(at,pat);
			jt.parent=p<0?-1:p+1;
			if(body.restTurns!=null&&body.restTurns[i]!=null)jt.r=body.restTurns[i].clone();
			a.nodes.add(jt); a.order.add(i+1);
		}
		GltfAnimation.Skin skin=new GltfAnimation.Skin();
		skin.joints=new int[rig.size()];
		skin.inverseBind=new float[rig.size()][];
		for(int i=0;i<rig.size();i++){
			skin.joints[i]=i+1;
			float[] at=rig.at.get(i);
			skin.inverseBind[i]=Math3D.trs(new float[]{-at[0],-at[1],-at[2]},Math3D.quatIdentity(),new float[]{1,1,1});
			if(body.carved!=null)skin.inverseBind[i]=Math3D.invert(body.carved[i]);
		}
		a.skins.add(skin);
		GltfAnimation.Piece piece=new GltfAnimation.Piece();
		piece.node=0; piece.skin=0; piece.firstVertex=0; piece.count=mesh.vertexCount(); piece.firstTriangle=0; piece.endTriangle=mesh.triangleCount();
		piece.pos=mesh.positions.clone(); piece.nrm=mesh.normals.clone();
		int n=mesh.vertexCount();
		piece.influences=4;
		piece.joints=new int[n*4]; piece.jointWeights=new float[n*4];
		for(int v=0;v<n;v++){
			for(int q=0;q<4;q++){ piece.joints[v*4+q]=body.j[v*4+q]; piece.jointWeights[v*4+q]=body.w[v*4+q]; }
		}
		int mi=0;
		piece.dPos=new float[body.morphs.size()][]; piece.dNrm=new float[body.morphs.size()][]; piece.dTan=new float[body.morphs.size()][];
		List<String> morphNames=new ArrayList<>(body.morphs.keySet());
		for(Map<Integer,float[]> m:body.morphs.values()){
			float[] d=new float[n*3];
			for(Map.Entry<Integer,float[]> e:m.entrySet()){ int v=e.getKey(); d[v*3]=e.getValue()[0]; d[v*3+1]=e.getValue()[1]; d[v*3+2]=e.getValue()[2]; }
			piece.dPos[mi++]=d;
		}
		a.pieces.add(piece);
		if(body.carved!=null||body.restTurns!=null)a.pose(-1,0,mesh); // (the arms let down)
		// the motions, sampled into keys
		int ci=0;
		for(Map.Entry<String,Motion> e:motions.entrySet()){
			a.clips.add(clip(e.getKey(),e.getValue(),rig,clipLength[ci],loops[ci]));
			ci++;
		}
		Presets3D.Made made=new Presets3D.Made(mesh);
		for(int s=1;s<body.looks.size();s++)made.slotLooks.add(body.looks.get(s));
		made.rig=a;
		made.bones=new ArrayList<>(rig.names);
		made.skeleton=rig;
		made.ownLook=body.looks.get(0);
		made.morphs=morphNames;
		return made;
	}

	// ================================================================== motions

	/** A pose being made: each bone's turn (degrees about its parent's x, y, z, in that order) and the hips' move */
	static final class Pose {
		final float[][] turn;
		float[] hips={0,0,0};
		final Rig rig;
		Pose(Rig rig){ this.rig=rig; turn=new float[rig.size()][]; }
		void set(String bone,float x,float y,float z){ Integer i=rig.index.get(bone); if(i!=null)turn[i]=new float[]{x,y,z}; }
		void add(String bone,float x,float y,float z){ Integer i=rig.index.get(bone); if(i==null)return; float[] t=turn[i]; turn[i]=t==null?new float[]{x,y,z}:new float[]{t[0]+x,t[1]+y,t[2]+z}; }
	}
	/** A motion: the pose at a part of its length (0 to 1) */
	interface Motion { void pose(float t,Pose p); }

	/** A motion sampled every 1/24 s into a clip (rotations of the bones it turns, the hips' translation) */
	static GltfAnimation.Clip clip(String name,Motion m,Rig rig,float length,boolean loop){
		int keys=Math.max(2,Math.round(length*24)+1);
		float[] times=new float[keys];
		Pose[] poses=new Pose[keys];
		for(int k=0;k<keys;k++){
			float t=(float)k/(keys-1);
			times[k]=t*length;
			poses[k]=new Pose(rig);
			m.pose(loop&&k==keys-1?0:t,poses[k]);
		}
		GltfAnimation.Clip c=new GltfAnimation.Clip();
		c.name=name; c.duration=length;
		for(int b=0;b<rig.size();b++){
			boolean any=false;
			for(Pose p:poses)if(p.turn[b]!=null){ any=true; break; }
			if(!any)continue;
			GltfAnimation.Channel ch=new GltfAnimation.Channel();
			ch.node=b+1; ch.path=GltfAnimation.ROTATION; ch.interpolation=GltfAnimation.LINEAR; ch.width=4;
			ch.times=times; ch.values=new float[keys*4];
			for(int k=0;k<keys;k++){
				float[] e=poses[k].turn[b]==null?new float[3]:poses[k].turn[b];
				float[] q=Math3D.quatMul(Math3D.quatMul(Math3D.quatAxisAngle(0,0,1,e[2]),Math3D.quatAxisAngle(0,1,0,e[1])),Math3D.quatAxisAngle(1,0,0,e[0]));
				System.arraycopy(q,0,ch.values,k*4,4);
			}
			c.channels.add(ch);
		}
		GltfAnimation.Channel hp=new GltfAnimation.Channel();
		hp.node=1; hp.path=GltfAnimation.TRANSLATION; hp.interpolation=GltfAnimation.LINEAR; hp.width=3;
		hp.times=times; hp.values=new float[keys*3];
		float[] rest=rig.at.get(0);
		for(int k=0;k<keys;k++){ hp.values[k*3]=rest[0]+poses[k].hips[0]; hp.values[k*3+1]=rest[1]+poses[k].hips[1]; hp.values[k*3+2]=rest[2]+poses[k].hips[2]; }
		c.channels.add(hp);
		return c;
	}

	/** A pose's turn (degrees about x, then y, then z) as a quaternion */
	static float[] turn(float[] e){
		return Math3D.quatMul(Math3D.quatMul(Math3D.quatAxisAngle(0,0,1,e[2]),Math3D.quatAxisAngle(0,1,0,e[1])),Math3D.quatAxisAngle(1,0,0,e[0]));
	}

	/** Where each bone is in a pose (the model's space) */
	static float[][] places(Rig rig,Pose p){
		int n=rig.size();
		float[][] world=new float[n][];
		float[][] out=new float[n][];
		for(int i=0;i<n;i++){
			int par=rig.parents.get(i);
			float[] at=rig.at.get(i);
			float[] t=par<0?new float[]{at[0]+p.hips[0],at[1]+p.hips[1],at[2]+p.hips[2]}:sub(at,rig.at.get(par));
			float[] local=Math3D.trs(t,p.turn[i]==null?Math3D.quatIdentity():turn(p.turn[i]),new float[]{1,1,1});
			world[i]=par<0?local:Math3D.mul(world[par],local);
			out[i]=new float[]{world[i][12],world[i][13],world[i][14]};
		}
		return out;
	}
	/** Moves the hips up or down so the lowest of the feet is where it is at rest (on the ground) */
	static void ground(Rig rig,Pose p,String... feet){
		float[][] at=places(rig,p);
		float low=Float.MAX_VALUE;
		for(String f:feet){ int i=rig.of(f); low=Math.min(low,at[i][1]-rig.at.get(i)[1]); }
		if(low!=Float.MAX_VALUE)p.hips[1]-=low;
	}

	static float sin(double turns){ return (float)Math.sin(Math.PI*2*turns); }
	static float cos(double turns){ return (float)Math.cos(Math.PI*2*turns); }
	static float ease(float t){ t=Math.max(0,Math.min(1,t)); return t*t*(3-2*t); }

	/** A turn about an axis as the three degrees Pose takes (small turns: about one axis at a time) */
	static final String[] SIDES={"left","right"};
}
