import java.util.ArrayList;
import java.util.List;

/**
 * A glTF model's moving parts (3D-BASIC-SPEC-ja.md 0.2: glTF animation): its node tree at rest, the pieces of the flattened
 * mesh each node (or skin) moves, its skins, morph targets and animation clips. {@link #pose} puts a mesh into a clip's pose
 * at a time: node translation, rotation and scale (step, linear and cubic spline keys), skinning with four joints per
 * vertex for each JOINTS_n / WEIGHTS_n pair (JOINTS_0, JOINTS_1 …: eight or more) and morph target weights. Everything is done on the CPU, so the software renderer, the
 * desktop and browser graphics cards and the ray picking all see the same vertices.
 */
final class GltfAnimation {
	static final int TRANSLATION=0,ROTATION=1,SCALE=2,WEIGHTS=3;
	static final int STEP=0,LINEAR=1,CUBIC=2;

	/** A glTF node at rest */
	static final class Joint {
		int parent=-1;
		float[] t={0,0,0},r={0,0,0,1},s={1,1,1};
		/** The node's matrix when it gives one (then it cannot be animated) */
		float[] matrix;
		float[] weights;
	}
	/** A primitive placed in the flattened mesh: its vertices before they were put in the model's space */
	static final class Piece {
		int node,skin=-1,firstVertex,count,firstTriangle,endTriangle;
		float[] pos,nrm,tan;
		/** The file gave no normals: they are made from the faces again */
		boolean faceNormals;
		/** Morph targets: per target the differences (null when the target has none of that attribute) */
		float[][] dPos,dNrm,dTan;
		/** each vertex's joints and their weights, influences of them a vertex (four for each JOINTS_n the file gives) */
		int[] joints;
		float[] jointWeights;
		int influences=4;
	}
	static final class Skin {
		int[] joints;
		float[][] inverseBind;
	}
	static final class Channel {
		int node,path,interpolation;
		float[] times,values;
		/** Values per key (3, 4 or the number of morph targets) */
		int width;
	}
	static final class Clip {
		String name;
		float duration;
		final List<Channel> channels=new ArrayList<>();
	}

	final List<Joint> nodes=new ArrayList<>();
	/** The nodes in the order they were placed: a parent before what is in it */
	final List<Integer> order=new ArrayList<>();
	final List<Piece> pieces=new ArrayList<>();
	final List<Skin> skins=new ArrayList<>();
	final List<Clip> clips=new ArrayList<>();

	/** Whether the rest pose differs from the flattened mesh (skins or morph weights), so the mesh is posed once when read */
	boolean restNeedsPose(){
		for(Piece p:pieces){
			if(p.skin>=0)return true;
			float[] w=nodes.get(p.node).weights;
			if(w!=null)for(float x:w)if(x!=0)return true;
		}
		return false;
	}

	/** A clip by name (case ignored) or number from 1, or -1 */
	int clip(String ref){
		String r=ref.trim();
		for(int i=0;i<clips.size();i++)if(clips.get(i).name.equalsIgnoreCase(r))return i;
		if(!r.isEmpty()&&r.chars().allMatch(Character::isDigit)&&r.length()<9){ int i=Integer.parseInt(r)-1; if(i>=0&&i<clips.size())return i; }
		return -1;
	}

	/**
	 * A change to a pose after the clip's keys and before the matrices: a made figure's hand poses, its gaze and its
	 * expression (3D-MODELER-SPEC-ja.md §5). The arrays are each node's translation, rotation, scale and morph weights.
	 */
	interface Adjust { void adjust(float[][] t,float[][] r,float[][] s,float[][] w); }

	/** Puts out (a mesh with the same vertices as the model's) into a clip's pose at a time in seconds; clip -1: the rest pose */
	void pose(int clip,float time,Render3DScene.Mesh out){ pose(clip,time,out,null); }

	/** Each node's world matrix (in the model) in a clip's pose at a time, the adjustment made */
	float[][] worlds(int clip,float time,Adjust adjust){
		int n=nodes.size();
		float[][] t=new float[n][],r=new float[n][],s=new float[n][],w=new float[n][];
		boolean[] moved=new boolean[n];
		local(clip,time,adjust,t,r,s,w,moved);
		float[][] world=new float[n][];
		for(int i:order){
			Joint j=nodes.get(i);
			float[] local=j.matrix!=null&&!moved[i]?j.matrix:Math3D.trs(t[i],r[i],s[i]);
			world[i]=j.parent>=0&&world[j.parent]!=null?Math3D.mul(world[j.parent],local):local;
		}
		return world;
	}
	/** Each node's world matrix from its local translation, rotation and scale (an adjustment's arrays) */
	float[][] worldsOf(float[][] t,float[][] r,float[][] s){
		float[][] world=new float[nodes.size()][];
		for(int i:order){
			Joint j=nodes.get(i);
			float[] local=Math3D.trs(t[i],r[i],s[i]);
			world[i]=j.parent>=0&&world[j.parent]!=null?Math3D.mul(world[j.parent],local):local;
		}
		return world;
	}
	private void local(int clip,float time,Adjust adjust,float[][] t,float[][] r,float[][] s,float[][] w,boolean[] moved){
		int n=nodes.size();
		for(int i=0;i<n;i++){
			Joint j=nodes.get(i);
			t[i]=j.t.clone(); r[i]=j.r.clone(); s[i]=j.s.clone(); w[i]=j.weights==null?null:j.weights.clone();
		}
		if(clip>=0&&clip<clips.size()){
			for(Channel c:clips.get(clip).channels){
				if(c.node<0||c.node>=n)continue;
				float[] dest=switch(c.path){ case TRANSLATION->t[c.node]; case ROTATION->r[c.node]; case SCALE->s[c.node]; default->w[c.node]; };
				if(dest==null||dest.length!=c.width)continue;
				sample(c,time,dest);
				if(c.path==ROTATION)normalize(dest);
				if(c.path!=WEIGHTS)moved[c.node]=true;
			}
		}
		if(adjust!=null){ adjust.adjust(t,r,s,w); java.util.Arrays.fill(moved,true); }
	}

	/** The same with an adjustment of the pose (null: none) */
	void pose(int clip,float time,Render3DScene.Mesh out,Adjust adjust){
		int n=nodes.size();
		float[][] t=new float[n][],r=new float[n][],s=new float[n][],w=new float[n][];
		boolean[] moved=new boolean[n];
		local(clip,time,adjust,t,r,s,w,moved);
		poseLocal(t,r,s,w,moved,out);
	}

	/**
	 * Puts out into a pose between two (a change of clip blending, ONode3D.animationBlend): clip a at time ta, clip b at tb
	 * (-1: the rest pose), u of the way from a to b (0: a, 1: b). Each node's translation, scale and morph weights are mixed
	 * straight, its rotation along the shortest turn; the adjustment (a figure's hands, gaze, expression) is made after
	 */
	void pose(int a,float ta,int b,float tb,float u,Render3DScene.Mesh out,Adjust adjust){
		int n=nodes.size();
		float[][] t=new float[n][],r=new float[n][],s=new float[n][],w=new float[n][];
		float[][] t2=new float[n][],r2=new float[n][],s2=new float[n][],w2=new float[n][];
		boolean[] moved=new boolean[n],moved2=new boolean[n];
		local(a,ta,null,t,r,s,w,moved);
		local(b,tb,null,t2,r2,s2,w2,moved2);
		float k=Math.max(0,Math.min(1,u));
		float[] q=new float[4];
		for(int i=0;i<n;i++){
			for(int c=0;c<3;c++){ t2[i][c]=t[i][c]+(t2[i][c]-t[i][c])*k; s2[i][c]=s[i][c]+(s2[i][c]-s[i][c])*k; }
			slerp(r[i],0,r2[i],0,k,q);
			System.arraycopy(q,0,r2[i],0,4);
			if(w[i]!=null&&w2[i]!=null&&w[i].length==w2[i].length)for(int c=0;c<w2[i].length;c++)w2[i][c]=w[i][c]+(w2[i][c]-w[i][c])*k;
			moved2[i]|=moved[i];
		}
		if(adjust!=null){ adjust.adjust(t2,r2,s2,w2); java.util.Arrays.fill(moved2,true); }
		poseLocal(t2,r2,s2,w2,moved2,out);
	}

	/** Puts out into the pose of each node's local translation, rotation, scale and morph weights */
	private void poseLocal(float[][] t,float[][] r,float[][] s,float[][] w,boolean[] moved,Render3DScene.Mesh out){
		int n=nodes.size();
		float[][] world=new float[n][];
		for(int i:order){
			Joint j=nodes.get(i);
			float[] local=j.matrix!=null&&!moved[i]?j.matrix:Math3D.trs(t[i],r[i],s[i]);
			world[i]=j.parent>=0&&world[j.parent]!=null?Math3D.mul(world[j.parent],local):local;
		}
		float[][][] jointMatrices=new float[skins.size()][][];
		for(int k=0;k<skins.size();k++){
			Skin sk=skins.get(k);
			float[][] m=new float[sk.joints.length][];
			for(int i=0;i<m.length;i++){
				int jn=sk.joints[i];
				float[] jw=jn>=0&&jn<n&&world[jn]!=null?world[jn]:Math3D.identity();
				m[i]=Math3D.mul(jw,sk.inverseBind[i]);
			}
			jointMatrices[k]=m;
		}
		float[] P=out.positions,N=out.normals,T=out.tangents;
		for(Piece p:pieces){
			float[] weights=w[p.node];
			float[] wm=world[p.node]!=null?world[p.node]:Math3D.identity();
			float[] nm=Math3D.normalMatrix(wm);
			float[][] jm=p.skin>=0&&p.skin<jointMatrices.length?jointMatrices[p.skin]:null;
			float[] m=new float[16];
			for(int v=0;v<p.count;v++){
				float px=p.pos[v*3],py=p.pos[v*3+1],pz=p.pos[v*3+2];
				float nx=p.nrm[v*3],ny=p.nrm[v*3+1],nz=p.nrm[v*3+2];
				float tx=0,ty=0,tz=0;
				if(p.tan!=null){ tx=p.tan[v*4]; ty=p.tan[v*4+1]; tz=p.tan[v*4+2]; }
				if(weights!=null&&p.dPos!=null){
					for(int k=0;k<weights.length&&k<p.dPos.length;k++){
						float a=weights[k];
						if(a==0)continue;
						if(p.dPos[k]!=null){ px+=a*p.dPos[k][v*3]; py+=a*p.dPos[k][v*3+1]; pz+=a*p.dPos[k][v*3+2]; }
						if(p.dNrm[k]!=null){ nx+=a*p.dNrm[k][v*3]; ny+=a*p.dNrm[k][v*3+1]; nz+=a*p.dNrm[k][v*3+2]; }
						if(p.tan!=null&&p.dTan[k]!=null){ tx+=a*p.dTan[k][v*3]; ty+=a*p.dTan[k][v*3+1]; tz+=a*p.dTan[k][v*3+2]; }
					}
				}
				float[] a3,b3;
				if(jm!=null&&p.joints!=null){
					java.util.Arrays.fill(m,0);
					float total=0;
					int per=p.influences;
					for(int k=0;k<per;k++){
						float wt=p.jointWeights[v*per+k];
						int ji=p.joints[v*per+k];
						if(wt==0||ji<0||ji>=jm.length)continue;
						float[] j=jm[ji];
						for(int e=0;e<16;e++)m[e]+=wt*j[e];
						total+=wt;
					}
					if(total==0)m=wm.clone();
					else if(Math.abs(total-1)>1e-4f)for(int e=0;e<16;e++)m[e]/=total;
					a3=m; b3=m;
				}else{ a3=wm; b3=nm; }
				int o=p.firstVertex+v;
				P[o*3]=a3[0]*px+a3[4]*py+a3[8]*pz+a3[12];
				P[o*3+1]=a3[1]*px+a3[5]*py+a3[9]*pz+a3[13];
				P[o*3+2]=a3[2]*px+a3[6]*py+a3[10]*pz+a3[14];
				if(!p.faceNormals){
					float x=b3[0]*nx+b3[4]*ny+b3[8]*nz,y=b3[1]*nx+b3[5]*ny+b3[9]*nz,z=b3[2]*nx+b3[6]*ny+b3[10]*nz;
					float l=(float)Math.sqrt(x*x+y*y+z*z);
					if(l>0){ x/=l; y/=l; z/=l; } else { x=0; y=1; z=0; }
					N[o*3]=x; N[o*3+1]=y; N[o*3+2]=z;
				}
				if(p.tan!=null&&T!=null){
					float x=a3[0]*tx+a3[4]*ty+a3[8]*tz,y=a3[1]*tx+a3[5]*ty+a3[9]*tz,z=a3[2]*tx+a3[6]*ty+a3[10]*tz;
					float l=(float)Math.sqrt(x*x+y*y+z*z);
					if(l>0){ x/=l; y/=l; z/=l; }
					T[o*4]=x; T[o*4+1]=y; T[o*4+2]=z;
				}
			}
			if(p.faceNormals)faceNormals(out,p);
		}
		out.moved();
	}

	/** A channel's value at a time (before the first key: the first; after the last: the last) */
	static void sample(Channel c,float time,float[] out){
		float[] k=c.times;
		int w=c.width,keys=k.length;
		if(keys==0)return;
		boolean cubic=c.interpolation==CUBIC;
		int stride=cubic?w*3:w,valueAt=cubic?w:0;
		if(time<=k[0]||keys==1){ System.arraycopy(c.values,valueAt,out,0,w); return; }
		if(time>=k[keys-1]){ System.arraycopy(c.values,(keys-1)*stride+valueAt,out,0,w); return; }
		int lo=0,hi=keys-1;
		while(hi-lo>1){ int mid=(lo+hi)>>>1; if(k[mid]<=time)lo=mid; else hi=mid; }
		float t0=k[lo],t1=k[hi],dt=t1-t0,u=dt>0?(time-t0)/dt:0;
		if(c.interpolation==STEP){ System.arraycopy(c.values,lo*stride,out,0,w); return; }
		if(cubic){
			float u2=u*u,u3=u2*u;
			float h00=2*u3-3*u2+1,h10=u3-2*u2+u,h01=-2*u3+3*u2,h11=u3-u2;
			int a=lo*stride,b=hi*stride;
			for(int i=0;i<w;i++){
				float v0=c.values[a+w+i],out0=c.values[a+2*w+i],v1=c.values[b+w+i],in1=c.values[b+i];
				out[i]=h00*v0+h10*dt*out0+h01*v1+h11*dt*in1;
			}
			return;
		}
		int a=lo*w,b=hi*w;
		if(c.path==ROTATION){ slerp(c.values,a,c.values,b,u,out); return; }
		for(int i=0;i<w;i++)out[i]=c.values[a+i]+(c.values[b+i]-c.values[a+i])*u;
	}

	private static void slerp(float[] qa,int a,float[] qb,int b,float u,float[] out){
		float ax=qa[a],ay=qa[a+1],az=qa[a+2],aw=qa[a+3],bx=qb[b],by=qb[b+1],bz=qb[b+2],bw=qb[b+3];
		float d=ax*bx+ay*by+az*bz+aw*bw;
		if(d<0){ d=-d; bx=-bx; by=-by; bz=-bz; bw=-bw; }
		float s0,s1;
		if(d>0.9995f){ s0=1-u; s1=u; }
		else{
			double th=Math.acos(Math.min(1,d)),sn=Math.sin(th);
			s0=(float)(Math.sin((1-u)*th)/sn); s1=(float)(Math.sin(u*th)/sn);
		}
		out[0]=s0*ax+s1*bx; out[1]=s0*ay+s1*by; out[2]=s0*az+s1*bz; out[3]=s0*aw+s1*bw;
		normalize(out);
	}
	private static void normalize(float[] q){
		float l=(float)Math.sqrt(q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3]);
		if(l>0)for(int i=0;i<4;i++)q[i]/=l; else { q[0]=q[1]=q[2]=0; q[3]=1; }
	}

	private static void faceNormals(Render3DScene.Mesh m,Piece p){
		float[] pos=m.positions,nrm=m.normals;
		int[] idx=m.indices;
		for(int i=p.firstVertex;i<p.firstVertex+p.count;i++){ nrm[i*3]=0; nrm[i*3+1]=0; nrm[i*3+2]=0; }
		for(int t=p.firstTriangle;t<p.endTriangle;t++){
			int a=idx[t*3]*3,b=idx[t*3+1]*3,c=idx[t*3+2]*3;
			float ux=pos[b]-pos[a],uy=pos[b+1]-pos[a+1],uz=pos[b+2]-pos[a+2],vx=pos[c]-pos[a],vy=pos[c+1]-pos[a+1],vz=pos[c+2]-pos[a+2];
			float x=uy*vz-uz*vy,y=uz*vx-ux*vz,z=ux*vy-uy*vx;
			for(int v:new int[]{a,b,c}){ nrm[v]+=x; nrm[v+1]+=y; nrm[v+2]+=z; }
		}
		for(int i=p.firstVertex;i<p.firstVertex+p.count;i++){
			float x=nrm[i*3],y=nrm[i*3+1],z=nrm[i*3+2],l=(float)Math.sqrt(x*x+y*y+z*z);
			if(l>0){ nrm[i*3]=x/l; nrm[i*3+1]=y/l; nrm[i*3+2]=z/l; } else nrm[i*3+1]=1;
		}
	}
}
