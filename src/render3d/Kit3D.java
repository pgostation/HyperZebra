/**
 * Building blocks for the made things of version 2 (furniture, props, nature, buildings, vehicles): boxes, cylinders, cones,
 * balls and tubes put at a place and turn into one mesh, each in a material slot (MeshBuilder3D.slot). Sizes are whole sizes in
 * metres. A thing's bottom is at y = 0 and its middle at x = z = 0 unless a maker says otherwise.
 */
final class Kit3D {
	final MeshBuilder3D b=new MeshBuilder3D();
	private static final float[] ONE={1,1,1};

	Kit3D slot(int s){ b.slot=s; return this; }

	/** a box from its centre and whole sizes */
	Kit3D box(float cx,float cy,float cz,float w,float h,float d){ b.box(cx,cy,cz,w/2,h/2,d/2); return this; }
	/** a box standing on y0 */
	Kit3D block(float cx,float y0,float cz,float w,float h,float d){ return box(cx,y0+h/2,cz,w,h,d); }
	/** a box turned about Y (degrees) */
	Kit3D box(float cx,float cy,float cz,float w,float h,float d,float turnY){
		return mesh(Primitives3D.box(w/2,h/2,d/2),new float[]{cx,cy,cz},Math3D.quatAxisAngle(0,1,0,turnY),ONE);
	}
	/** an upright cylinder from y0 to y0+h */
	Kit3D cylinder(float x,float y0,float z,float r,float h,int seg){
		return mesh(Primitives3D.cylinder(r,h/2,seg),new float[]{x,y0+h/2,z},Math3D.quatIdentity(),ONE);
	}
	/** a cone (or cut cone) from y0 up */
	Kit3D cone(float x,float y0,float z,float r,float top,float h,int seg){
		return mesh(Shapes3D.cone(r,top,h,seg),new float[]{x,y0+h/2,z},Math3D.quatIdentity(),ONE);
	}
	/** a ball, stretched by sx,sy,sz */
	Kit3D ball(float x,float y,float z,float r,float sx,float sy,float sz,int seg){
		return mesh(Primitives3D.sphere(r,seg,Math.max(4,seg/2)),new float[]{x,y,z},Math3D.quatIdentity(),new float[]{sx,sy,sz});
	}
	/** a rod (cylinder) from a to b */
	Kit3D rod(float[] a,float[] c,float r,int seg){ return rod(a,c,r,r,seg); }
	/** a rod that narrows from ra at a to rb at b */
	Kit3D rod(float[] a,float[] c,float ra,float rb,int seg){
		float dx=c[0]-a[0],dy=c[1]-a[1],dz=c[2]-a[2],len=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
		if(len<1e-6f)return this;
		Render3DScene.Mesh m=ra==rb?Primitives3D.cylinder(ra,len/2,seg):Shapes3D.cone(ra,rb,len,seg);
		return mesh(m,new float[]{(a[0]+c[0])/2,(a[1]+c[1])/2,(a[2]+c[2])/2},fromY(dx/len,dy/len,dz/len),ONE);
	}
	/** a ring lying flat (a torus) at height y */
	Kit3D ring(float x,float y,float z,float radius,float thickness,float[] turn){
		return mesh(Shapes3D.torus(radius,thickness,32,10),new float[]{x,y,z},turn==null?Math3D.quatIdentity():turn,ONE);
	}
	/** any mesh at a place, turned and stretched */
	Kit3D mesh(Render3DScene.Mesh m,float[] at,float[] turn,float[] scale){ b.add(m,Math3D.trs(at,turn,scale)); return this; }

	/** the turn that takes +Y to a unit direction */
	static float[] fromY(float dx,float dy,float dz){
		float dot=dy;
		if(dot>0.99999f)return Math3D.quatIdentity();
		if(dot<-0.99999f)return Math3D.quatAxisAngle(1,0,0,180);
		float ax=dz,ay=0,az=-dx; // Y × d
		float l=(float)Math.sqrt(ax*ax+az*az);
		return Math3D.quatAxisAngle(ax/l,ay,az/l,(float)Math.toDegrees(Math.acos(Math.max(-1,Math.min(1,dot)))));
	}

	Render3DScene.Mesh mesh(){ return b.mesh(); }
	Render3DScene.Mesh smooth(){ return b.meshSmoothed(); }

	/**
	 * A thing turned on a wheel about Y: its outline from the top or the bottom as radius, height pairs, smooth except at corners
	 * sharper than 40 degrees. The outside is to the right of the way the outline goes up (start at the bottom, come up outside).
	 */
	static Render3DScene.Mesh turned(int seg,float... rh){
		MeshBuilder3D b=new MeshBuilder3D();
		int n=rh.length/2;
		float[][] nrm=new float[n-1][];
		float all=0; float[] at=new float[n];
		for(int i=0;i+1<n;i++){
			float dr=rh[i*2+2]-rh[i*2],dh=rh[i*2+3]-rh[i*2+1],l=Math.max(1e-9f,(float)Math.sqrt(dr*dr+dh*dh));
			nrm[i]=new float[]{dh/l,-dr/l}; all+=l; at[i+1]=all;
		}
		for(int i=0;i+1<n;i++){
			float[] a=nrm[i],c=nrm[i];
			if(i>0&&nrm[i-1][0]*a[0]+nrm[i-1][1]*a[1]>0.77f)a=new float[]{a[0]+nrm[i-1][0],a[1]+nrm[i-1][1]};
			if(i+2<n&&nrm[i+1][0]*c[0]+nrm[i+1][1]*c[1]>0.77f)c=new float[]{c[0]+nrm[i+1][0],c[1]+nrm[i+1][1]};
			float la=(float)Math.sqrt(a[0]*a[0]+a[1]*a[1]),lc=(float)Math.sqrt(c[0]*c[0]+c[1]*c[1]);
			int p0=-1,p1=-1;
			for(int s=0;s<=seg;s++){
				double t=Math.PI*2*s/seg; float x=(float)Math.sin(t),z=(float)Math.cos(t);
				int q0=b.vertex(x*rh[i*2],rh[i*2+1],z*rh[i*2],x*a[0]/la,a[1]/la,z*a[0]/la,(float)s/seg,1-at[i]/all);
				int q1=b.vertex(x*rh[i*2+2],rh[i*2+3],z*rh[i*2+2],x*c[0]/lc,c[1]/lc,z*c[0]/lc,(float)s/seg,1-at[i+1]/all);
				if(s>0){
					if(rh[i*2]>0)b.triangle(p0,q0,q1);
					if(rh[i*2+2]>0)b.triangle(p0,q1,p1);
				}
				p0=q0; p1=q1;
			}
		}
		return b.mesh();
	}
	Kit3D turn(float x,float y,float z,int seg,float... rh){ return mesh(turned(seg,rh),new float[]{x,y,z},Math3D.quatIdentity(),ONE); }

	/** A bent round rod through points, each x,y,z,radius: one smooth skin, its ends closed */
	Kit3D bent(int sides,float[]... at){
		int n=at.length;
		int[][] ring=new int[n][sides+1];
		float[] side=null;
		for(int i=0;i<n;i++){
			float[] a=at[Math.max(0,i-1)],c=at[Math.min(n-1,i+1)];
			float[] d=Figure3D.unit(new float[]{c[0]-a[0],c[1]-a[1],c[2]-a[2]});
			if(side==null)side=Math.abs(d[0])<0.9f?new float[]{1,0,0}:new float[]{0,0,1};
			float[] v=Figure3D.unit(Figure3D.cross(d,side)),u=Figure3D.cross(v,d);
			side=u;
			for(int s=0;s<=sides;s++){
				double t=Math.PI*2*s/sides; float p=(float)Math.cos(t),q=(float)Math.sin(t);
				float nx=u[0]*p+v[0]*q,ny=u[1]*p+v[1]*q,nz=u[2]*p+v[2]*q,r=at[i][3];
				ring[i][s]=b.vertex(at[i][0]+nx*r,at[i][1]+ny*r,at[i][2]+nz*r,nx,ny,nz,(float)s/sides,1-(float)i/(n-1));
			}
			if(i==0||i==n-1){
				float w=i==0?-1:1;
				int m=b.vertex(at[i][0],at[i][1],at[i][2],d[0]*w,d[1]*w,d[2]*w,0.5f,0.5f);
				if(at[i][3]>1e-4f)for(int s=0;s<sides;s++)b.triangleFacing(m,ring[i][s],ring[i][s+1],d[0]*w,d[1]*w,d[2]*w);
			}
			if(i>0)for(int s=0;s<sides;s++){
				float[] f=b.normal(ring[i][s]);
				b.quad(ring[i-1][s],ring[i-1][s+1],ring[i][s+1],ring[i][s],f[0],f[1],f[2]);
			}
		}
		return this;
	}

	/** 3D value noise (-1..1) for lumpy things (rocks, crowns): the same everywhere for the same seed */
	static float noise3(long seed,float x,float y,float z){
		int x0=(int)Math.floor(x),y0=(int)Math.floor(y),z0=(int)Math.floor(z);
		float tx=s(x-x0),ty=s(y-y0),tz=s(z-z0);
		float v=0;
		for(int k=0;k<8;k++){
			int ix=x0+(k&1),iy=y0+(k>>1&1),iz=z0+(k>>2&1);
			float w=((k&1)==0?1-tx:tx)*((k>>1&1)==0?1-ty:ty)*((k>>2&1)==0?1-tz:tz);
			v+=w*(Recipe3D.hash(seed,ix,iy,iz)*2-1);
		}
		return v;
	}
	private static float s(float t){ return t*t*(3-2*t); }

	/** A lump: a geodesic ball pushed in and out by noise (rocks, bushes, tree crowns), stretched, normals made again */
	static Render3DScene.Mesh lump(long seed,float r,float bumpy,int detail,float sx,float sy,float sz){
		Render3DScene.Mesh g=Shapes3D.geosphere(1,detail);
		float[] p=g.positions.clone();
		for(int i=0;i<p.length;i+=3){
			float x=p[i],y=p[i+1],z=p[i+2];
			float n=noise3(seed,x*1.7f,y*1.7f,z*1.7f)*0.6f+noise3(seed+1,x*3.5f,y*3.5f,z*3.5f)*0.3f;
			float k=r*(1+bumpy*n);
			p[i]=x*k*sx; p[i+1]=y*k*sy; p[i+2]=z*k*sz;
		}
		return new Render3DScene.Mesh(p,Render3DScene.Mesh.computeNormals(p,g.indices),g.uvs,g.indices,null);
	}
}
