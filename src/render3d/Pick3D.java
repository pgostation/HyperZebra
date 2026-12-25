import java.util.Map;
import java.util.WeakHashMap;

/**
 * Hit tests with rays (3D-BASIC-SPEC-ja.md §5): a click becomes a ray from the camera through the point (later a VR
 * controller's ray), tested on the CPU against the triangles of the visible, pickable nodes - the same result in the desktop,
 * the browser, `hz test`, MCP clicks and replays, whatever draws the scene.
 * <p>
 * Each mesh gets a bounding-volume hierarchy in its own space (made once, kept while its triangles hold); a node's ray is
 * turned into that space, so moving a node costs nothing. A posed mesh (an animated model's, written in place each frame)
 * keeps its tree: only the boxes are measured again, and only when a ray comes near it (its bounds first). Cutout materials let rays through where the texture is
 * transparent, as they are drawn.
 */
final class Pick3D {
	private Pick3D(){}

	/** A ray: origin and unit direction, world space */
	static final class Ray {
		final float ox,oy,oz,dx,dy,dz;
		Ray(float ox,float oy,float oz,float dx,float dy,float dz){
			float l=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
			if(l==0){ dz=-1; l=1; }
			this.ox=ox; this.oy=oy; this.oz=oz; this.dx=dx/l; this.dy=dy/l; this.dz=dz/l;
		}
	}

	/** What a ray hit */
	static final class Hit {
		final Render3DScene.Node node;
		final float distance;
		/** World point and unit normal (facing the ray) */
		final float x,y,z,nx,ny,nz;
		final int triangle;
		Hit(Render3DScene.Node node,float distance,float x,float y,float z,float nx,float ny,float nz,int triangle){
			this.node=node; this.distance=distance; this.x=x; this.y=y; this.z=z; this.nx=nx; this.ny=ny; this.nz=nz; this.triangle=triangle;
		}
	}

	/**
	 * The ray from the scene's camera through a point of the view: px, py in pixels from its top left (pixel centres at
	 * +0.5), the view width x height
	 */
	static Ray rayThrough(Render3DScene.Camera cam,float px,float py,int width,int height){
		float aspect=(float)width/Math.max(1,height);
		float nx=px/width*2-1,ny=1-py/height*2;
		float[] world=Math3D.trs(cam.position,cam.rotation,new float[]{1,1,1});
		if(cam.projection==Render3DScene.Camera.ORTHOGRAPHIC){
			float h=cam.height/2,w=h*aspect;
			float[] o=Math3D.transformPoint(world,nx*w,ny*h,0);
			float[] d=Math3D.rotate(cam.rotation,new float[]{0,0,-1});
			return new Ray(o[0],o[1],o[2],d[0],d[1],d[2]);
		}
		float t=(float)Math.tan(Math.toRadians(cam.fieldOfView)/2);
		float[] d=Math3D.rotate(cam.rotation,new float[]{nx*t*aspect,ny*t,-1});
		return new Ray(cam.position[0],cam.position[1],cam.position[2],d[0],d[1],d[2]);
	}

	/** Where a world point falls in the view (pixels from its top left), or null behind the camera */
	static float[] project(Render3DScene.Camera cam,float x,float y,float z,int width,int height){
		float aspect=(float)width/Math.max(1,height);
		float[] vp=Math3D.mul(cam.projection(aspect),cam.view());
		float cx=vp[0]*x+vp[4]*y+vp[8]*z+vp[12],cy=vp[1]*x+vp[5]*y+vp[9]*z+vp[13],cw=vp[3]*x+vp[7]*y+vp[11]*z+vp[15];
		if(cw<=0)return null;
		return new float[]{(cx/cw+1)/2*width,(1-cy/cw)/2*height};
	}

	/** The nearest hit of the ray among the scene's visible nodes that pass the filter (null: all), or null */
	static Hit cast(Render3DScene scene,Ray ray,java.util.function.Predicate<Render3DScene.Node> pickable){
		Hit best=null;
		for(Render3DScene.Node node:scene.nodes){
			Render3DScene.Mesh mesh=node.mesh;
			if(!node.visible||!node.pickable||mesh==null||mesh.triangleCount()==0)continue;
			if(pickable!=null&&!pickable.test(node))continue;
			Hit h=castNode(node,ray,best!=null?best.distance:Float.MAX_VALUE);
			if(h!=null)best=h;
		}
		return best;
	}

	/** The ray against one node, nearer than maxDistance (world units) */
	static Hit castNode(Render3DScene.Node node,Ray ray,float maxDistance){
		// (read once: the picture's thread sets it again each frame - the plain mesh, then the one with its outline - and a tree
		// of one read against the triangles of the other runs past their end)
		Render3DScene.Mesh m=node.mesh;
		if(m==null)return null;
		Bvh bvh=tree(m);
		float[] best={maxDistance,-1,0,0};
		synchronized(bvh){
			if(bvh.version!=m.version){
				// posed since (an animated model, each frame): its bounds first; the boxes measured again only for a ray near it
				if(!Bvh.mayHit(m.bounds(),node.world,ray,maxDistance))return null;
				bvh.refit(m);
			}else if(!bvh.mayHit(node.world,ray,maxDistance))return null; // (most nodes: the ray passes by, no inverse or tree walk)
			float[] inv=Math3D.invert(node.world);
			if(inv==null)return null;
			// the ray in the mesh's space: the direction is not normalised, so t stays the world distance
			float[] o=Math3D.transformPoint(inv,ray.ox,ray.oy,ray.oz);
			float lx=inv[0]*ray.dx+inv[4]*ray.dy+inv[8]*ray.dz,ly=inv[1]*ray.dx+inv[5]*ray.dy+inv[9]*ray.dz,lz=inv[2]*ray.dx+inv[6]*ray.dy+inv[10]*ray.dz;
			bvh.cast(node,m,o[0],o[1],o[2],lx,ly,lz,best);
		}
		if(best[1]<0)return null;
		int tri=(int)best[1];
		float t=best[0];
		int a=m.indices[tri*3]*3,b=m.indices[tri*3+1]*3,c=m.indices[tri*3+2]*3;
		float[] p=m.positions;
		// the face normal in world space, turned to face the ray
		float ux=p[b]-p[a],uy=p[b+1]-p[a+1],uz=p[b+2]-p[a+2],vx=p[c]-p[a],vy=p[c+1]-p[a+1],vz=p[c+2]-p[a+2];
		float fx=uy*vz-uz*vy,fy=uz*vx-ux*vz,fz=ux*vy-uy*vx;
		float[] nm=Math3D.normalMatrix(node.world);
		float nx=nm[0]*fx+nm[4]*fy+nm[8]*fz,ny=nm[1]*fx+nm[5]*fy+nm[9]*fz,nz=nm[2]*fx+nm[6]*fy+nm[10]*fz;
		float nl=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
		if(nl>0){ nx/=nl; ny/=nl; nz/=nl; }
		if(nx*ray.dx+ny*ray.dy+nz*ray.dz>0){ nx=-nx; ny=-ny; nz=-nz; }
		return new Hit(node,t,ray.ox+ray.dx*t,ray.oy+ray.dy*t,ray.oz+ray.dz*t,nx,ny,nz,tri);
	}

	// ================================================================== the hierarchy

	/** By the mesh's positions array: meshes on the same geometry (ONode3D's primitives) share one tree. A tree keeps no
	 *  reference to its mesh (that would hold the weak key, the positions, for ever: every mesh ever cast at would stay) */
	private static final Map<float[],Bvh> TREES=new WeakHashMap<>();

	/** The mesh's tree, its boxes as the mesh is now */
	static Bvh bvh(Render3DScene.Mesh mesh){
		Bvh b=tree(mesh);
		synchronized(b){ if(b.version!=mesh.version)b.refit(mesh); }
		return b;
	}

	/** The mesh's tree as made over its triangles: its boxes may be from an earlier pose (version) of the same triangles */
	private static Bvh tree(Render3DScene.Mesh mesh){
		synchronized(TREES){
			Bvh b=TREES.get(mesh.positions);
			if(b==null||b.indices!=mesh.indices||b.triangles!=mesh.triangleCount()){ b=new Bvh(mesh); TREES.put(mesh.positions,b); }
			return b;
		}
	}

	/** A binary tree of boxes over the triangles, split at the middle of the longest side (up to 4 triangles a leaf) */
	static final class Bvh {
		/** the mesh's version its boxes were measured on */
		int version;
		/** the mesh's triangles the tree was made over (not the mesh: see TREES), and how many */
		private final int[] indices;
		private final int triangles;
		/** per node: min xyz, max xyz */
		private float[] box;
		/** per node: left child (or -1 for a leaf), right child / first triangle, count */
		private int[] link;
		private int[] order;
		private int count;

		/** The mesh's bounding sphere in its own space: centre and radius (radius -1: no triangles) */
		private float cx,cy,cz,radius=-1;

		/** False when the ray surely misses the mesh placed by world nearer than maxDistance: its bounding sphere, placed
		 *  (radius times the largest scale of an axis), is not met */
		boolean mayHit(float[] world,Ray ray,float maxDistance){
			return mayHit(cx,cy,cz,radius,world,ray,maxDistance);
		}

		/** The same with a mesh's bounds (min xyz, max xyz): the sphere round that box */
		static boolean mayHit(float[] bounds,float[] world,Ray ray,float maxDistance){
			if(bounds==null||bounds[0]>bounds[3])return false;
			float hx=(bounds[3]-bounds[0])/2,hy=(bounds[4]-bounds[1])/2,hz=(bounds[5]-bounds[2])/2;
			return mayHit(bounds[0]+hx,bounds[1]+hy,bounds[2]+hz,(float)Math.sqrt(hx*hx+hy*hy+hz*hz),world,ray,maxDistance);
		}

		private static boolean mayHit(float cx,float cy,float cz,float radius,float[] world,Ray ray,float maxDistance){
			if(radius<0)return false;
			float wx=world[0]*cx+world[4]*cy+world[8]*cz+world[12],wy=world[1]*cx+world[5]*cy+world[9]*cz+world[13],wz=world[2]*cx+world[6]*cy+world[10]*cz+world[14];
			float s0=world[0]*world[0]+world[1]*world[1]+world[2]*world[2],s1=world[4]*world[4]+world[5]*world[5]+world[6]*world[6],
				s2=world[8]*world[8]+world[9]*world[9]+world[10]*world[10];
			float r=radius*(float)Math.sqrt(Math.max(s0,Math.max(s1,s2)))*1.0001f+1e-5f;
			if(!(r<Float.MAX_VALUE))return true; // (NaN or huge: no shortcut)
			float vx=wx-ray.ox,vy=wy-ray.oy,vz=wz-ray.oz;
			float t=vx*ray.dx+vy*ray.dy+vz*ray.dz;
			if(t<-r||t-r>maxDistance)return false; // behind the ray's start, or farther than what was hit already
			float d2=vx*vx+vy*vy+vz*vz-t*t;
			return !(d2>r*r);
		}

		Bvh(Render3DScene.Mesh mesh){
			this.indices=mesh.indices; this.version=mesh.version;
			int n=mesh.triangleCount();
			triangles=n;
			order=new int[n];
			for(int i=0;i<n;i++)order[i]=i;
			float[] centre=new float[n*3];
			float[] p=mesh.positions;
			int[] ix=mesh.indices;
			for(int t=0;t<n;t++)for(int k=0;k<3;k++)centre[t*3+k]=(p[ix[t*3]*3+k]+p[ix[t*3+1]*3+k]+p[ix[t*3+2]*3+k])/3;
			box=new float[Math.max(1,2*n)*6];
			link=new int[Math.max(1,2*n)*3];
			build(mesh,0,n,centre);
			sphere();
		}

		private void sphere(){
			if(count==0||triangles==0){ radius=-1; return; }
			cx=(box[0]+box[3])/2; cy=(box[1]+box[4])/2; cz=(box[2]+box[5])/2;
			float hx=(box[3]-box[0])/2,hy=(box[4]-box[1])/2,hz=(box[5]-box[2])/2;
			radius=(float)Math.sqrt(hx*hx+hy*hy+hz*hz);
		}

		/** The same tree over the mesh as it is now (its triangles moved, as an animated model's are each frame): every box
		 *  measured again, from the leaves up (a node's children come after it), the split kept. A tree made for one pose is
		 *  looser for another, never wrong. */
		void refit(Render3DScene.Mesh mesh){
			float[] p=mesh.positions;
			int[] ix=mesh.indices;
			for(int node=count-1;node>=0;node--){
				int b=node*6,l=link[node*3];
				if(l<0){
					float minX=Float.MAX_VALUE,minY=Float.MAX_VALUE,minZ=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,maxY=-Float.MAX_VALUE,maxZ=-Float.MAX_VALUE;
					int first=link[node*3+1],end=first+link[node*3+2];
					for(int i=first;i<end;i++)for(int v=0;v<3;v++){
						int q=ix[order[i]*3+v]*3;
						float x=p[q],y=p[q+1],z=p[q+2];
						if(x<minX)minX=x; if(x>maxX)maxX=x;
						if(y<minY)minY=y; if(y>maxY)maxY=y;
						if(z<minZ)minZ=z; if(z>maxZ)maxZ=z;
					}
					box[b]=minX; box[b+1]=minY; box[b+2]=minZ; box[b+3]=maxX; box[b+4]=maxY; box[b+5]=maxZ;
				}else{
					int lb=l*6,rb=link[node*3+1]*6;
					for(int k=0;k<3;k++){
						box[b+k]=Math.min(box[lb+k],box[rb+k]);
						box[b+3+k]=Math.max(box[lb+3+k],box[rb+3+k]);
					}
				}
			}
			version=mesh.version;
			sphere();
		}

		private int build(Render3DScene.Mesh mesh,int from,int to,float[] centre){
			int node=count++;
			float[] p=mesh.positions;
			int[] ix=mesh.indices;
			float minX=Float.MAX_VALUE,minY=Float.MAX_VALUE,minZ=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,maxY=-Float.MAX_VALUE,maxZ=-Float.MAX_VALUE;
			for(int i=from;i<to;i++)for(int v=0;v<3;v++){
				int q=ix[order[i]*3+v]*3;
				minX=Math.min(minX,p[q]); minY=Math.min(minY,p[q+1]); minZ=Math.min(minZ,p[q+2]);
				maxX=Math.max(maxX,p[q]); maxY=Math.max(maxY,p[q+1]); maxZ=Math.max(maxZ,p[q+2]);
			}
			box[node*6]=minX; box[node*6+1]=minY; box[node*6+2]=minZ; box[node*6+3]=maxX; box[node*6+4]=maxY; box[node*6+5]=maxZ;
			if(to-from<=4){ link[node*3]=-1; link[node*3+1]=from; link[node*3+2]=to-from; return node; }
			int axis=maxX-minX>=maxY-minY&&maxX-minX>=maxZ-minZ?0:maxY-minY>=maxZ-minZ?1:2;
			float lo=Float.MAX_VALUE,hi=-Float.MAX_VALUE;
			for(int i=from;i<to;i++){ float c=centre[order[i]*3+axis]; lo=Math.min(lo,c); hi=Math.max(hi,c); }
			float mid=(lo+hi)/2;
			int i=from,j=to-1;
			while(i<=j){
				if(centre[order[i]*3+axis]<mid)i++;
				else{ int t=order[i]; order[i]=order[j]; order[j]=t; j--; }
			}
			if(i==from||i==to)i=(from+to)/2; // all centres alike: split by count
			int left=build(mesh,from,i,centre);
			int right=build(mesh,i,to,centre);
			link[node*3]=left; link[node*3+1]=right;
			return node;
		}

		/** best: [distance, triangle, ...] updated in place (node: one whose mesh this tree was made for) */
		void cast(Render3DScene.Node node,Render3DScene.Mesh mesh,float ox,float oy,float oz,float dx,float dy,float dz,float[] best){
			if(count==0||mesh.triangleCount()==0)return;
			float ix=1/dx,iy=1/dy,iz=1/dz;
			int[] stack=new int[64];
			int sp=0;
			stack[sp++]=0;
			while(sp>0){
				int n=stack[--sp];
				if(!slab(n,ox,oy,oz,ix,iy,iz,best[0]))continue;
				int l=link[n*3];
				if(l<0){
					int first=link[n*3+1],cnt=link[n*3+2];
					for(int k=first;k<first+cnt;k++)triangle(node,mesh,order[k],ox,oy,oz,dx,dy,dz,best);
				}else{
					if(sp+2>stack.length)stack=java.util.Arrays.copyOf(stack,stack.length*2);
					stack[sp++]=l; stack[sp++]=link[n*3+1];
				}
			}
		}

		private boolean slab(int n,float ox,float oy,float oz,float ix,float iy,float iz,float maxT){
			int b=n*6;
			float t1=(box[b]-ox)*ix,t2=(box[b+3]-ox)*ix;
			float tmin=Math.min(t1,t2),tmax=Math.max(t1,t2);
			t1=(box[b+1]-oy)*iy; t2=(box[b+4]-oy)*iy;
			tmin=Math.max(tmin,Math.min(t1,t2)); tmax=Math.min(tmax,Math.max(t1,t2));
			t1=(box[b+2]-oz)*iz; t2=(box[b+5]-oz)*iz;
			tmin=Math.max(tmin,Math.min(t1,t2)); tmax=Math.min(tmax,Math.max(t1,t2));
			// NaN from 0·∞ on an axis-parallel ray in the box's plane: treat as inside
			if(Float.isNaN(tmin)||Float.isNaN(tmax))return true;
			return tmax>=Math.max(tmin,0)&&tmin<=maxT;
		}

		/** Möller–Trumbore, both sides; a cutout texel that is not drawn is not hit */
		private void triangle(Render3DScene.Node node,Render3DScene.Mesh mesh,int t,float ox,float oy,float oz,float dx,float dy,float dz,float[] best){
			float[] p=mesh.positions;
			int a=mesh.indices[t*3],b=mesh.indices[t*3+1],c=mesh.indices[t*3+2];
			float ax=p[a*3],ay=p[a*3+1],az=p[a*3+2];
			float e1x=p[b*3]-ax,e1y=p[b*3+1]-ay,e1z=p[b*3+2]-az,e2x=p[c*3]-ax,e2y=p[c*3+1]-ay,e2z=p[c*3+2]-az;
			float px=dy*e2z-dz*e2y,py=dz*e2x-dx*e2z,pz=dx*e2y-dy*e2x;
			float det=e1x*px+e1y*py+e1z*pz;
			if(Math.abs(det)<1e-12f)return;
			float inv=1/det;
			float sx=ox-ax,sy=oy-ay,sz=oz-az;
			float u=(sx*px+sy*py+sz*pz)*inv;
			if(u<0||u>1)return;
			float qx=sy*e1z-sz*e1y,qy=sz*e1x-sx*e1z,qz=sx*e1y-sy*e1x;
			float v=(dx*qx+dy*qy+dz*qz)*inv;
			if(v<0||u+v>1)return;
			float dist=(e2x*qx+e2y*qy+e2z*qz)*inv;
			if(dist<=0||dist>=best[0])return;
			Render3DScene.Material m=node.material(mesh.triangleSlots[t]);
			if(m.cutout&&m.baseTexture!=null){
				float w=1-u-v;
				float tu=w*mesh.uvs[a*2]+u*mesh.uvs[b*2]+v*mesh.uvs[c*2],tv=w*mesh.uvs[a*2+1]+u*mesh.uvs[b*2+1]+v*mesh.uvs[c*2+1];
				float[] s=new float[4];
				SoftwareRenderer3D.sample(m.baseTexture,tu,tv,s);
				float alpha=s[3]*(m.baseColor.length>3?m.baseColor[3]:1);
				if(alpha<m.cutoff)return;
			}
			best[0]=dist; best[1]=t;
		}
	}
}
