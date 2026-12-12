/**
 * The made shapes beyond the five primitives (3D-MODELER-SPEC-ja.md §4.1): cone, torus, rounded box, wedge, stairs, arch,
 * prism, geodesic sphere, star, gem and tube. Like the primitives they are centred on the origin (their bounds' middle) and
 * stand along +Y. Sizes are whole sizes in metres (a width, not a half width).
 */
final class Shapes3D {
	private Shapes3D(){}

	private static final double TAU=Math.PI*2;

	/** A cone or a cut cone (topRadius > 0) of height h, with caps */
	static Render3DScene.Mesh cone(float radius,float topRadius,float h,int seg){
		seg=Math.max(3,seg);
		MeshBuilder3D b=new MeshBuilder3D();
		float y0=-h/2,y1=h/2;
		float slope=(radius-topRadius)/Math.max(1e-6f,h);
		float nl=(float)Math.sqrt(1+slope*slope);
		for(int i=0;i<=seg;i++){
			double t=TAU*i/seg; float s=(float)Math.sin(t),c=(float)Math.cos(t);
			b.vertex(s*radius,y0,c*radius,s/nl,slope/nl,c/nl,(float)i/seg,1);
			b.vertex(s*topRadius,y1,c*topRadius,s/nl,slope/nl,c/nl,(float)i/seg,0);
		}
		for(int i=0;i<seg;i++){ int a=i*2; b.quad(a,a+2,a+3,a+1,(float)Math.sin(TAU*(i+0.5)/seg),0,(float)Math.cos(TAU*(i+0.5)/seg)); }
		disc(b,y0,radius,seg,-1);
		if(topRadius>0)disc(b,y1,topRadius,seg,1);
		return b.mesh();
	}
	private static void disc(MeshBuilder3D b,float y,float r,int seg,int up){
		int c=b.vertex(0,y,0,0,up,0,0.5f,0.5f);
		int first=b.vertexCount();
		for(int i=0;i<=seg;i++){ double t=TAU*i/seg; b.vertex((float)Math.sin(t)*r,y,(float)Math.cos(t)*r,0,up,0,0.5f+0.5f*(float)Math.sin(t),0.5f-0.5f*(float)Math.cos(t)); }
		for(int i=0;i<seg;i++)b.triangleFacing(c,first+i,first+i+1,0,up,0);
	}

	/** A ring lying flat: radius to the middle of the tube, the tube's thickness (its diameter) */
	static Render3DScene.Mesh torus(float radius,float thickness,int seg,int sides){
		seg=Math.max(3,seg); sides=Math.max(3,sides);
		float r=thickness/2;
		MeshBuilder3D b=new MeshBuilder3D();
		for(int i=0;i<=seg;i++){
			double t=TAU*i/seg; float s=(float)Math.sin(t),c=(float)Math.cos(t);
			for(int j=0;j<=sides;j++){
				double u=TAU*j/sides; float cu=(float)Math.cos(u),su=(float)Math.sin(u);
				float nx=s*cu,ny=su,nz=c*cu;
				b.vertex(s*(radius+r*cu),r*su,c*(radius+r*cu),nx,ny,nz,(float)i/seg,(float)j/sides);
			}
		}
		int row=sides+1;
		for(int i=0;i<seg;i++)for(int j=0;j<sides;j++){
			int a=i*row+j,c=(i+1)*row+j;
			float[] pa=b.position(a);
			double t=TAU*(i+0.5)/seg,u=TAU*(j+0.5)/sides;
			float fx=(float)(Math.sin(t)*Math.cos(u)),fy=(float)Math.sin(u),fz=(float)(Math.cos(t)*Math.cos(u));
			b.quad(a,c,c+1,a+1,fx,fy,fz);
		}
		return b.mesh();
	}

	/** A box with rounded edges and corners (corner: their radius) */
	static Render3DScene.Mesh roundedBox(float w,float h,float d,float corner,int seg){
		float hx=w/2,hy=h/2,hz=d/2;
		float c=Math.max(0,Math.min(corner,Math.min(hx,Math.min(hy,hz))));
		seg=Math.max(1,Math.min(16,seg));
		MeshBuilder3D b=new MeshBuilder3D();
		float[][] faces={{1,0,0, 0,0,-1, 0,1,0},{-1,0,0, 0,0,1, 0,1,0},{0,1,0, 1,0,0, 0,0,-1},{0,-1,0, 1,0,0, 0,0,1},{0,0,1, 1,0,0, 0,1,0},{0,0,-1, -1,0,0, 0,1,0}};
		float[] half={hx,hy,hz};
		for(float[] f:faces){
			// the face's two directions: stops from edge to edge, close together over the rounded strips
			float ha=Math.abs(f[3])*hx+Math.abs(f[4])*hy+Math.abs(f[5])*hz,hb=Math.abs(f[6])*hx+Math.abs(f[7])*hy+Math.abs(f[8])*hz;
			float[] sa=stops(ha,c,seg),sb=stops(hb,c,seg);
			int[][] q=new int[sa.length][sb.length];
			for(int i=0;i<sa.length;i++)for(int j=0;j<sb.length;j++){
				float x=f[0]*half[0]+f[3]*sa[i]+f[6]*sb[j],y=f[1]*half[1]+f[4]*sa[i]+f[7]*sb[j],z=f[2]*half[2]+f[5]*sa[i]+f[8]*sb[j];
				float ix=Math.max(-(hx-c),Math.min(hx-c,x)),iy=Math.max(-(hy-c),Math.min(hy-c,y)),iz=Math.max(-(hz-c),Math.min(hz-c,z));
				float dx=x-ix,dy=y-iy,dz=z-iz,l=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
				float nx,ny,nz;
				if(l>1e-6f&&c>0){ nx=dx/l; ny=dy/l; nz=dz/l; x=ix+nx*c; y=iy+ny*c; z=iz+nz*c; } else { nx=f[0]; ny=f[1]; nz=f[2]; }
				q[i][j]=b.vertex(x,y,z,nx,ny,nz,(sa[i]+ha)/(2*ha),(hb-sb[j])/(2*hb));
			}
			for(int i=0;i+1<sa.length;i++)for(int j=0;j+1<sb.length;j++)b.quad(q[i][j],q[i+1][j],q[i+1][j+1],q[i][j+1],f[0],f[1],f[2]);
		}
		return b.mesh();
	}
	private static float[] stops(float half,float c,int seg){
		if(c<=0)return new float[]{-half,half};
		float[] s=new float[seg*2+2];
		for(int k=0;k<=seg;k++){
			float a=(float)(1-Math.cos(Math.PI/2*k/seg)); // close together near the edge
			s[k]=-half+c*a; s[s.length-1-k]=half-c*a;
		}
		return s;
	}

	/** A ramp: its high side at the back (-Z), its low edge at the front (+Z) */
	static Render3DScene.Mesh wedge(float w,float h,float d){
		MeshBuilder3D b=new MeshBuilder3D();
		float hx=w/2,hy=h/2,hz=d/2;
		b.rect(0,-hy,0,hx,0,0,0,0,hz,0,-1,0,0,0); // bottom
		b.rect(0,0,-hz,hx,0,0,0,hy,0,0,0,-1,0,0); // back
		float sl=(float)Math.sqrt(h*h+d*d),ny=d/sl,nz=h/sl;
		b.rect(0,0,0,hx,0,0,0,hy,-hz,0,ny,nz,0,0); // slope
		for(int side=-1;side<=1;side+=2){
			int a=b.vertex(side*hx,-hy,-hz,side,0,0,0,1),c=b.vertex(side*hx,-hy,hz,side,0,0,1,1),e=b.vertex(side*hx,hy,-hz,side,0,0,0,0);
			b.triangleFacing(a,c,e,side,0,0);
		}
		return b.mesh();
	}

	/** Steps going up toward the back (-Z): steps boxes, each as high as the last plus one step */
	static Render3DScene.Mesh stairs(float w,float h,float d,int steps){
		steps=Math.max(1,Math.min(64,steps));
		MeshBuilder3D b=new MeshBuilder3D();
		float sh=h/steps,sd=d/steps;
		for(int i=0;i<steps;i++){
			float top=-h/2+sh*(i+1);
			float zFront=d/2-sd*i,zBack=-d/2;
			b.box(0,(-h/2+top)/2,(zFront+zBack)/2,w/2,(top+h/2)/2,(zFront-zBack)/2,i>0?8:0);
		}
		return b.mesh();
	}

	/** An arch: two legs and a round top round an opening; thickness = the band's width, depth = through it */
	static Render3DScene.Mesh arch(float w,float h,float thickness,float depth,int seg){
		seg=Math.max(4,seg);
		float ro=w/2,ri=Math.max(0.01f,ro-thickness),y0=Math.max(0,h-ro),hz=depth/2,base=-h/2;
		// points round the opening, from the right foot over the top to the left foot: inner and outer
		int n=seg+3;
		float[][] in=new float[n][],out=new float[n][];
		in[0]=new float[]{ri,base}; out[0]=new float[]{ro,base};
		for(int k=0;k<=seg;k++){
			double t=Math.PI*k/seg;
			in[k+1]=new float[]{(float)Math.cos(t)*ri,base+y0+(float)Math.sin(t)*ri};
			out[k+1]=new float[]{(float)Math.cos(t)*ro,base+y0+(float)Math.sin(t)*ro};
		}
		in[n-1]=new float[]{-ri,base}; out[n-1]=new float[]{-ro,base};
		MeshBuilder3D b=new MeshBuilder3D();
		for(int f=-1;f<=1;f+=2){ // front and back
			for(int k=0;k+1<n;k++){
				int a=b.vertex(in[k][0],in[k][1],f*hz,0,0,f,0,0),c=b.vertex(in[k+1][0],in[k+1][1],f*hz,0,0,f,0,0);
				int e=b.vertex(out[k+1][0],out[k+1][1],f*hz,0,0,f,0,0),g=b.vertex(out[k][0],out[k][1],f*hz,0,0,f,0,0);
				b.quad(a,c,e,g,0,0,f);
			}
		}
		for(int side=0;side<2;side++){ // the inside of the opening and the outside
			float[][] pts=side==0?in:out;
			for(int k=0;k+1<n;k++){
				float dx=pts[k+1][0]-pts[k][0],dy=pts[k+1][1]-pts[k][1];
				// the outward way: across the path, away from the opening's middle for the outside, toward it for the inside
				float nx=dy,ny=-dx,l=(float)Math.sqrt(nx*nx+ny*ny); nx/=l; ny/=l;
				if(side==0){ nx=-nx; ny=-ny; }
				int a=b.vertex(pts[k][0],pts[k][1],hz,nx,ny,0,0,0),c=b.vertex(pts[k+1][0],pts[k+1][1],hz,nx,ny,0,0,0);
				int e=b.vertex(pts[k+1][0],pts[k+1][1],-hz,nx,ny,0,0,0),g=b.vertex(pts[k][0],pts[k][1],-hz,nx,ny,0,0,0);
				b.quad(a,c,e,g,nx,ny,0);
			}
		}
		for(int foot=0;foot<2;foot++){ // the feet
			float x0=foot==0?ri:-ro,x1=foot==0?ro:-ri;
			b.rect((x0+x1)/2,base,0,(x1-x0)/2,0,0,0,0,hz,0,-1,0,0,0);
		}
		return b.meshSmoothed();
	}

	/** An upright prism with flat sides */
	static Render3DScene.Mesh prism(float radius,float h,int sides){
		sides=Math.max(3,Math.min(64,sides));
		MeshBuilder3D b=new MeshBuilder3D();
		for(int i=0;i<sides;i++){
			double t0=TAU*i/sides,t1=TAU*(i+1)/sides,tm=(t0+t1)/2;
			float fx=(float)Math.sin(tm),fz=(float)Math.cos(tm);
			int a=b.vertex((float)Math.sin(t0)*radius,-h/2,(float)Math.cos(t0)*radius,fx,0,fz,(float)i/sides,1);
			int c=b.vertex((float)Math.sin(t1)*radius,-h/2,(float)Math.cos(t1)*radius,fx,0,fz,(float)(i+1)/sides,1);
			int e=b.vertex((float)Math.sin(t1)*radius,h/2,(float)Math.cos(t1)*radius,fx,0,fz,(float)(i+1)/sides,0);
			int g=b.vertex((float)Math.sin(t0)*radius,h/2,(float)Math.cos(t0)*radius,fx,0,fz,(float)i/sides,0);
			b.quad(a,c,e,g,fx,0,fz);
		}
		disc(b,-h/2,radius,sides,-1); disc(b,h/2,radius,sides,1);
		return b.mesh();
	}

	/** Half a sphere on its flat side, centred on its bounds (the flat side at -radius/2) */
	static Render3DScene.Mesh hemisphere(float radius,int seg){
		seg=Math.max(4,seg);
		int bands=Math.max(2,seg/4);
		MeshBuilder3D b=new MeshBuilder3D();
		float base=-radius/2;
		for(int s=0;s<=bands;s++){
			double phi=Math.PI/2*s/bands;
			for(int i=0;i<=seg;i++){
				double th=TAU*i/seg;
				float nx=(float)(Math.sin(phi)*Math.sin(th)),ny=(float)Math.cos(phi),nz=(float)(Math.sin(phi)*Math.cos(th));
				b.vertex(nx*radius,base+ny*radius,nz*radius,nx,ny,nz,(float)i/seg,(float)s/bands);
			}
		}
		int row=seg+1;
		for(int s=0;s<bands;s++)for(int i=0;i<seg;i++){
			int a=s*row+i,c=a+row;
			double phi=Math.PI/2*(s+0.5)/bands,th=TAU*(i+0.5)/seg;
			float fx=(float)(Math.sin(phi)*Math.sin(th)),fy=(float)Math.cos(phi),fz=(float)(Math.sin(phi)*Math.cos(th));
			if(s>0)b.triangleFacing(a,c,a+1,fx,fy,fz);
			b.triangleFacing(a+1,c,c+1,fx,fy,fz);
		}
		disc(b,base,radius,seg,-1);
		return b.mesh();
	}

	/** A sphere of near-equal triangles: an icosahedron split `detail` times */
	static Render3DScene.Mesh geosphere(float radius,int detail){
		detail=Math.max(0,Math.min(5,detail));
		float t=(float)((1+Math.sqrt(5))/2);
		float[][] v0={{-1,t,0},{1,t,0},{-1,-t,0},{1,-t,0},{0,-1,t},{0,1,t},{0,-1,-t},{0,1,-t},{t,0,-1},{t,0,1},{-t,0,-1},{-t,0,1}};
		int[][] f0={{0,11,5},{0,5,1},{0,1,7},{0,7,10},{0,10,11},{1,5,9},{5,11,4},{11,10,2},{10,7,6},{7,1,8},{3,9,4},{3,4,2},{3,2,6},{3,6,8},{3,8,9},{4,9,5},{2,4,11},{6,2,10},{8,6,7},{9,8,1}};
		java.util.List<float[]> verts=new java.util.ArrayList<>();
		for(float[] v:v0)verts.add(unit(v));
		java.util.List<int[]> faces=new java.util.ArrayList<>(java.util.List.of(f0));
		for(int d=0;d<detail;d++){
			java.util.Map<Long,Integer> mid=new java.util.HashMap<>();
			java.util.List<int[]> next=new java.util.ArrayList<>();
			for(int[] f:faces){
				int a=midpoint(verts,mid,f[0],f[1]),b=midpoint(verts,mid,f[1],f[2]),c=midpoint(verts,mid,f[2],f[0]);
				next.add(new int[]{f[0],a,c}); next.add(new int[]{f[1],b,a}); next.add(new int[]{f[2],c,b}); next.add(new int[]{a,b,c});
			}
			faces=next;
		}
		MeshBuilder3D b=new MeshBuilder3D();
		for(float[] v:verts)b.vertex(v[0]*radius,v[1]*radius,v[2]*radius,v[0],v[1],v[2],(float)(0.5+Math.atan2(v[0],v[2])/TAU),(float)(0.5-Math.asin(Math.max(-1,Math.min(1,v[1])))/Math.PI));
		for(int[] f:faces){
			float[] a=verts.get(f[0]),c=verts.get(f[1]),e=verts.get(f[2]);
			b.triangleFacing(f[0],f[1],f[2],a[0]+c[0]+e[0],a[1]+c[1]+e[1],a[2]+c[2]+e[2]);
		}
		return b.mesh();
	}
	private static float[] unit(float[] v){ float l=(float)Math.sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2]); return new float[]{v[0]/l,v[1]/l,v[2]/l}; }
	private static int midpoint(java.util.List<float[]> verts,java.util.Map<Long,Integer> mid,int a,int b){
		long key=Math.min(a,b)*1000003L+Math.max(a,b);
		Integer k=mid.get(key);
		if(k!=null)return k;
		float[] p=verts.get(a),q=verts.get(b);
		verts.add(unit(new float[]{(p[0]+q[0])/2,(p[1]+q[1])/2,(p[2]+q[2])/2}));
		mid.put(key,verts.size()-1);
		return verts.size()-1;
	}

	/** A star standing up, facing +Z: points, outer and inner radius, thickness */
	static Render3DScene.Mesh star(int points,float radius,float inner,float thickness){
		points=Math.max(3,Math.min(32,points));
		int n=points*2;
		float[][] pt=new float[n][];
		for(int i=0;i<n;i++){ double t=Math.PI*i/points; float r=(i&1)==0?radius:inner; pt[i]=new float[]{(float)Math.sin(t)*r,(float)Math.cos(t)*r}; }
		return extrude(pt,thickness);
	}
	/** A flat outline (points round it) made thick along Z, centred */
	static Render3DScene.Mesh extrude(float[][] pt,float thickness){
		int n=pt.length; float hz=thickness/2;
		MeshBuilder3D b=new MeshBuilder3D();
		float minX=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,minY=Float.MAX_VALUE,maxY=-Float.MAX_VALUE;
		for(float[] p:pt){ minX=Math.min(minX,p[0]); maxX=Math.max(maxX,p[0]); minY=Math.min(minY,p[1]); maxY=Math.max(maxY,p[1]); }
		float sx=Math.max(1e-6f,maxX-minX),sy=Math.max(1e-6f,maxY-minY);
		for(int f=-1;f<=1;f+=2){ // front and back: a fan from the middle (a star-shaped outline)
			int c=b.vertex(0,0,f*hz,0,0,f,(0-minX)/sx,(maxY-0)/sy);
			int first=b.vertexCount();
			for(float[] p:pt)b.vertex(p[0],p[1],f*hz,0,0,f,(p[0]-minX)/sx,(maxY-p[1])/sy);
			for(int i=0;i<n;i++)b.triangleFacing(c,first+i,first+(i+1)%n,0,0,f);
		}
		for(int i=0;i<n;i++){
			float[] p=pt[i],q=pt[(i+1)%n];
			float dx=q[0]-p[0],dy=q[1]-p[1],nx=dy,ny=-dx,l=(float)Math.sqrt(nx*nx+ny*ny); nx/=l; ny/=l;
			// outward: away from the middle
			if(nx*(p[0]+q[0])+ny*(p[1]+q[1])<0){ nx=-nx; ny=-ny; }
			int a=b.vertex(p[0],p[1],hz,nx,ny,0,0,0),c=b.vertex(q[0],q[1],hz,nx,ny,0,1,0),e=b.vertex(q[0],q[1],-hz,nx,ny,0,1,1),g=b.vertex(p[0],p[1],-hz,nx,ny,0,0,1);
			b.quad(a,c,e,g,nx,ny,0);
		}
		return b.mesh();
	}

	/** A cut gem: a flat table on top, the crown down to the girdle, the pavilion to a point (facets round it) */
	static Render3DScene.Mesh gem(float radius,float h,int facets){
		facets=Math.max(3,Math.min(64,facets));
		MeshBuilder3D b=new MeshBuilder3D();
		float top=h/2,girdle=h/2-h*0.3f,tip=-h/2,table=radius*0.55f;
		for(int i=0;i<facets;i++){
			double t0=TAU*i/facets,t1=TAU*(i+1)/facets,tm=(t0+t1)/2;
			float[] a=ring(t0,table,top),c=ring(t1,table,top),e=ring(t1,radius,girdle),g=ring(t0,radius,girdle);
			float fx=(float)Math.sin(tm),fz=(float)Math.cos(tm);
			// crown facet
			float[] nC=faceNormal(a,g,e);
			int ia=b.vertex(a[0],a[1],a[2],nC[0],nC[1],nC[2],0,0),ic=b.vertex(c[0],c[1],c[2],nC[0],nC[1],nC[2],1,0),ie=b.vertex(e[0],e[1],e[2],nC[0],nC[1],nC[2],1,1),ig=b.vertex(g[0],g[1],g[2],nC[0],nC[1],nC[2],0,1);
			b.quad(ia,ic,ie,ig,fx,0.5f,fz);
			// pavilion facet
			float[] nP=faceNormal(g,new float[]{0,tip,0},e);
			int pg=b.vertex(g[0],g[1],g[2],nP[0],nP[1],nP[2],0,0),pe=b.vertex(e[0],e[1],e[2],nP[0],nP[1],nP[2],1,0),pt=b.vertex(0,tip,0,nP[0],nP[1],nP[2],0.5f,1);
			b.triangleFacing(pg,pe,pt,fx,-0.5f,fz);
		}
		// the table
		int c=b.vertex(0,top,0,0,1,0,0.5f,0.5f),first=b.vertexCount();
		for(int i=0;i<=facets;i++){ float[] p=ring(TAU*i/facets,table,top); b.vertex(p[0],p[1],p[2],0,1,0,0.5f+p[0]/(2*table),0.5f-p[2]/(2*table)); }
		for(int i=0;i<facets;i++)b.triangleFacing(c,first+i,first+i+1,0,1,0);
		return b.mesh();
	}
	private static float[] ring(double t,float r,float y){ return new float[]{(float)Math.sin(t)*r,y,(float)Math.cos(t)*r}; }
	private static float[] faceNormal(float[] a,float[] b,float[] c){
		float ux=b[0]-a[0],uy=b[1]-a[1],uz=b[2]-a[2],vx=c[0]-a[0],vy=c[1]-a[1],vz=c[2]-a[2];
		float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx,l=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
		if(l==0)return new float[]{0,1,0};
		// outward: the same side as the points from the axis
		float mx=a[0]+b[0]+c[0],mz=a[2]+b[2]+c[2];
		if(nx*mx+nz*mz<0){ nx=-nx; ny=-ny; nz=-nz; }
		return new float[]{nx/l,ny/l,nz/l};
	}

	/** A pipe: outer radius, its wall's thickness, height */
	static Render3DScene.Mesh tube(float radius,float wall,float h,int seg){
		seg=Math.max(3,seg);
		float ri=Math.max(0.001f,radius-Math.max(0.001f,wall));
		MeshBuilder3D b=new MeshBuilder3D();
		for(int side=0;side<2;side++){
			float r=side==0?radius:ri,sgn=side==0?1:-1;
			int first=b.vertexCount();
			for(int i=0;i<=seg;i++){
				double t=TAU*i/seg; float s=(float)Math.sin(t),c=(float)Math.cos(t);
				b.vertex(s*r,-h/2,c*r,s*sgn,0,c*sgn,(float)i/seg,1);
				b.vertex(s*r,h/2,c*r,s*sgn,0,c*sgn,(float)i/seg,0);
			}
			for(int i=0;i<seg;i++){ int a=first+i*2; double tm=TAU*(i+0.5)/seg; b.quad(a,a+2,a+3,a+1,(float)Math.sin(tm)*sgn,0,(float)Math.cos(tm)*sgn); }
		}
		for(int end=-1;end<=1;end+=2){ // the rings at the ends
			int first=b.vertexCount();
			for(int i=0;i<=seg;i++){
				double t=TAU*i/seg; float s=(float)Math.sin(t),c=(float)Math.cos(t);
				b.vertex(s*radius,end*h/2,c*radius,0,end,0,0.5f+0.5f*s,0.5f-0.5f*c);
				b.vertex(s*ri,end*h/2,c*ri,0,end,0,0.5f+0.5f*s*ri/radius,0.5f-0.5f*c*ri/radius);
			}
			for(int i=0;i<seg;i++){ int a=first+i*2; b.quad(a,a+2,a+3,a+1,0,end,0); }
		}
		return b.mesh();
	}
}
