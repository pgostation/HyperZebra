/**
 * Gathers the vertices and triangles of a made shape (Presets3D). Faces are given with the way they face: each triangle is
 * turned to face that way (counter-clockwise seen from it), so a shape's code need not keep the winding in mind. Texture
 * coordinates of boxes and walls are in metres over {@code uvMetres} (a texture repeats every so many metres), so the same
 * texture looks the same size on a big wall and a small one.
 */
final class MeshBuilder3D {
	private float[] p=new float[768],n=new float[768],uv=new float[512];
	private int[] idx=new int[768],tslot=new int[256];
	private int vc,ic;
	/** The material slot (0-based) the triangles added now are in (a chair's seat 0, its legs 1) */
	int slot;
	/** metres a texture's width covers on boxes and walls */
	float uvMetres=1;

	int vertex(float x,float y,float z,float nx,float ny,float nz,float u,float v){
		if((vc+1)*3>p.length){ p=java.util.Arrays.copyOf(p,p.length*2); n=java.util.Arrays.copyOf(n,n.length*2); }
		if((vc+1)*2>uv.length)uv=java.util.Arrays.copyOf(uv,uv.length*2);
		p[vc*3]=x; p[vc*3+1]=y; p[vc*3+2]=z; n[vc*3]=nx; n[vc*3+1]=ny; n[vc*3+2]=nz; uv[vc*2]=u; uv[vc*2+1]=v;
		return vc++;
	}
	int vertexCount(){ return vc; }
	float[] position(int i){ return new float[]{p[i*3],p[i*3+1],p[i*3+2]}; }
	void setPosition(int i,float x,float y,float z){ p[i*3]=x; p[i*3+1]=y; p[i*3+2]=z; }
	float[] normal(int i){ return new float[]{n[i*3],n[i*3+1],n[i*3+2]}; }
	void setNormal(int i,float x,float y,float z){ n[i*3]=x; n[i*3+1]=y; n[i*3+2]=z; }

	/** a triangle as it is (counter-clockwise seen from its front) */
	void triangle(int a,int b,int c){
		if(ic+3>idx.length)idx=java.util.Arrays.copyOf(idx,idx.length*2);
		if(ic/3>=tslot.length)tslot=java.util.Arrays.copyOf(tslot,tslot.length*2);
		tslot[ic/3]=slot;
		idx[ic++]=a; idx[ic++]=b; idx[ic++]=c;
	}
	/** a triangle turned to face along (fx,fy,fz) */
	void triangleFacing(int a,int b,int c,float fx,float fy,float fz){
		float ux=p[b*3]-p[a*3],uy=p[b*3+1]-p[a*3+1],uz=p[b*3+2]-p[a*3+2];
		float vx=p[c*3]-p[a*3],vy=p[c*3+1]-p[a*3+1],vz=p[c*3+2]-p[a*3+2];
		float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
		if(nx*fx+ny*fy+nz*fz<0)triangle(a,c,b); else triangle(a,b,c);
	}
	/** a four-cornered face (corners in order round it) facing along its normal */
	void quad(int a,int b,int c,int d,float fx,float fy,float fz){ triangleFacing(a,b,c,fx,fy,fz); triangleFacing(a,c,d,fx,fy,fz); }

	/** A flat rectangle: its centre, two half-edge vectors (along its u and v) and the way it faces; uv in metres from 0,0 */
	void rect(float cx,float cy,float cz,float ax,float ay,float az,float bx,float by,float bz,float fx,float fy,float fz,float u0,float v0){
		float la=(float)Math.sqrt(ax*ax+ay*ay+az*az)*2/uvMetres,lb=(float)Math.sqrt(bx*bx+by*by+bz*bz)*2/uvMetres;
		u0/=uvMetres; v0/=uvMetres;
		int i0=vertex(cx-ax-bx,cy-ay-by,cz-az-bz,fx,fy,fz,u0,v0+lb);
		int i1=vertex(cx+ax-bx,cy+ay-by,cz+az-bz,fx,fy,fz,u0+la,v0+lb);
		int i2=vertex(cx+ax+bx,cy+ay+by,cz+az+bz,fx,fy,fz,u0+la,v0);
		int i3=vertex(cx-ax+bx,cy-ay+by,cz-az+bz,fx,fy,fz,u0,v0);
		quad(i0,i1,i2,i3,fx,fy,fz);
	}
	/** An axis-aligned box from its centre and half sizes (faces whose bit is set in `skip` are left out: 1 +x, 2 -x, 4 +y, 8 -y, 16 +z, 32 -z) */
	void box(float cx,float cy,float cz,float hx,float hy,float hz,int skip){
		if((skip&1)==0)rect(cx+hx,cy,cz,0,0,-hz,0,hy,0,1,0,0,cz+hz,-cy-hy);
		if((skip&2)==0)rect(cx-hx,cy,cz,0,0,hz,0,hy,0,-1,0,0,-cz+hz,-cy-hy);
		if((skip&4)==0)rect(cx,cy+hy,cz,hx,0,0,0,0,-hz,0,1,0,cx-hx,cz-hz);
		if((skip&8)==0)rect(cx,cy-hy,cz,hx,0,0,0,0,hz,0,-1,0,cx-hx,-cz-hz);
		if((skip&16)==0)rect(cx,cy,cz+hz,hx,0,0,0,hy,0,0,0,1,cx-hx,-cy-hy);
		if((skip&32)==0)rect(cx,cy,cz-hz,-hx,0,0,0,hy,0,0,0,-1,-cx-hx,-cy-hy);
	}
	void box(float cx,float cy,float cz,float hx,float hy,float hz){ box(cx,cy,cz,hx,hy,hz,0); }

	/** Adds another mesh moved by a world matrix (column-major) */
	void add(Render3DScene.Mesh m,float[] world){
		int base=vc;
		for(int i=0;i<m.vertexCount();i++){
			float x=m.positions[i*3],y=m.positions[i*3+1],z=m.positions[i*3+2];
			float nx=m.normals[i*3],ny=m.normals[i*3+1],nz=m.normals[i*3+2];
			float wx=world[0]*x+world[4]*y+world[8]*z+world[12],wy=world[1]*x+world[5]*y+world[9]*z+world[13],wz=world[2]*x+world[6]*y+world[10]*z+world[14];
			float qx=world[0]*nx+world[4]*ny+world[8]*nz,qy=world[1]*nx+world[5]*ny+world[9]*nz,qz=world[2]*nx+world[6]*ny+world[10]*nz;
			float l=(float)Math.sqrt(qx*qx+qy*qy+qz*qz); if(l>0){ qx/=l; qy/=l; qz/=l; }
			vertex(wx,wy,wz,qx,qy,qz,m.uvs[i*2],m.uvs[i*2+1]);
		}
		for(int t=0;t+2<m.indices.length;t+=3)triangle(base+m.indices[t],base+m.indices[t+1],base+m.indices[t+2]);
	}

	boolean isEmpty(){ return ic==0; }
	Render3DScene.Mesh mesh(){
		return new Render3DScene.Mesh(java.util.Arrays.copyOf(p,vc*3),java.util.Arrays.copyOf(n,vc*3),java.util.Arrays.copyOf(uv,vc*2),java.util.Arrays.copyOf(idx,ic),slots());
	}
	/** each triangle's slot, or null when all are in slot 0 */
	private int[] slots(){
		int count=ic/3;
		for(int i=0;i<count;i++)if(tslot[i]!=0)return java.util.Arrays.copyOf(tslot,count);
		return null;
	}
	/** The mesh with normals made from the faces (smooth where the vertices are shared) */
	Render3DScene.Mesh meshSmoothed(){
		int[] t=java.util.Arrays.copyOf(idx,ic);
		float[] pos=java.util.Arrays.copyOf(p,vc*3);
		return new Render3DScene.Mesh(pos,Render3DScene.Mesh.computeNormals(pos,t),java.util.Arrays.copyOf(uv,vc*2),t,slots());
	}
}
