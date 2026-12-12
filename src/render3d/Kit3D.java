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
