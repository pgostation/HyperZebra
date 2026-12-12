import java.util.ArrayList;
import java.util.List;

/**
 * Shapes the author makes from 2D (3D-MODELER-SPEC-ja.md §8.1, version 4): a lathe (an outline turned round the vertical
 * axis: a vase, a bottle, a pillar), an extrusion (outlines with holes given a thickness and maybe a bevel: a sign, a logo, a
 * key) and a height map (a picture's brightness as heights: ground or a relief). The outline's points (or the heights) are
 * copied into the recipe when it is made (Scene3DFromShape), so the shape or picture it came from can go and the model
 * stays.
 */
final class Author3D {
	private Author3D(){}

	private static Recipe3D.Param n(String name,float min,float max,float def,String unit){ return Recipe3D.Param.number(name,min,max,def,unit); }

	/** A vase's profile: out and up the outside, back down the inside to the floor */
	static final String VASE="0,0;0.12,0;0.18,0.08;0.2,0.2;0.15,0.36;0.09,0.46;0.1,0.55;0.085,0.55;0.075,0.46;0.135,0.36;0.185,0.2;0.165,0.09;0.11,0.025;0,0.025";

	static void register(){
		Presets3D.register(new Presets3D.Info("shape/lathe",Presets3D.MAIN,"An outline turned round the vertical axis: a vase, a bottle, a pillar","ceramic",Author3D::lathe,
			pointsWithDefault("profile",VASE),Recipe3D.Param.integer("segments",3,128,32),Recipe3D.Param.flag("caps",true),Recipe3D.Param.flag("smooth",true)));
		Presets3D.register(new Presets3D.Info("shape/extrude",Presets3D.MAIN,"Outlines (and their holes) given a thickness: a sign, a logo, a key","plastic/white",Author3D::extrude,
			contoursWithDefault("outline",star(5,0.3f,0.13f)),n("depth",0.001f,10,0.08f,"m"),n("bevel",0,0.5f,0,"m"),Recipe3D.Param.flag("smooth",true)));
		Presets3D.register(new Presets3D.Info("ground/heightmap",Presets3D.BACKGROUND,"Ground (or a relief) with a picture's brightness as its heights","ground/grass",Author3D::heightmap,
			Recipe3D.Param.data("heights"),n("width",0.05f,500,20,"m"),n("depth",0.05f,500,20,"m"),n("height",0,100,2,"m"),n("base",0,10,0,"m")));
	}
	private static Recipe3D.Param pointsWithDefault(String name,String def){ Recipe3D.Param p=Recipe3D.Param.points(name); p.defaultValue=def; return p; }
	private static Recipe3D.Param contoursWithDefault(String name,String def){ Recipe3D.Param p=Recipe3D.Param.contours(name); p.defaultValue=def; return p; }
	/** A star's outline */
	static String star(int points,float outer,float inner){
		StringBuilder b=new StringBuilder();
		for(int i=0;i<points*2;i++){
			double a=Math.PI/2+Math.PI*i/points;
			float r=i%2==0?outer:inner;
			if(b.length()>0)b.append(';');
			b.append(Recipe3D.num(Math.round((float)Math.cos(a)*r*1000)/1000f)).append(',').append(Recipe3D.num(Math.round((float)Math.sin(a)*r*1000)/1000f));
		}
		return b.toString();
	}

	// ================================================================== lathe

	private static Presets3D.Made lathe(Recipe3D r){
		float[][] p3=r.points("profile");
		List<float[]> pts=new ArrayList<>();
		for(float[] p:p3){ float[] q={Math.max(0,p[0]),p.length>2?p[2]:p[1]}; if(pts.isEmpty()||dist(pts.get(pts.size()-1),q)>1e-6f)pts.add(q); }
		if(pts.size()<2){ pts.clear(); pts.addAll(parse2(VASE)); }
		// closed to the axis at the ends (caps); the material on the left going round (counter-clockwise), else turned round
		boolean caps=r.flag("caps");
		List<float[]> loop=new ArrayList<>(pts);
		if(caps&&loop.get(0)[0]>1e-5f)loop.add(0,new float[]{0,loop.get(0)[1]});
		if(caps&&loop.get(loop.size()-1)[0]>1e-5f)loop.add(new float[]{0,loop.get(loop.size()-1)[1]});
		double area=0;
		for(int i=0;i<loop.size();i++){ float[] a=loop.get(i),b=loop.get((i+1)%loop.size()); area+=a[0]*b[1]-b[0]*a[1]; }
		if(area<0)java.util.Collections.reverse(loop);
		int seg=r.integer("segments");
		boolean smooth=r.flag("smooth");
		int n=loop.size();
		// each segment's outward normal in the profile's plane (x: away from the axis, y: up)
		float[][] sn=new float[n-1][];
		float total=0;
		float[] along=new float[n];
		for(int i=0;i+1<n;i++){
			float dx=loop.get(i+1)[0]-loop.get(i)[0],dy=loop.get(i+1)[1]-loop.get(i)[1];
			float l=(float)Math.hypot(dx,dy);
			sn[i]=l>0?new float[]{dy/l,-dx/l}:new float[]{1,0};
			total+=l; along[i+1]=total;
		}
		MeshBuilder3D b=new MeshBuilder3D();
		for(int i=0;i+1<n;i++){
			float[] a=loop.get(i),c=loop.get(i+1);
			if(a[0]<1e-6f&&c[0]<1e-6f)continue; // (along the axis)
			float[] na=normalAt(sn,i,true,smooth),nc=normalAt(sn,i,false,smooth);
			int ra=b.vertexCount();
			ring(b,a,na,seg,total>0?along[i]/total:0);
			int rc=b.vertexCount();
			ring(b,c,nc,seg,total>0?along[i+1]/total:1);
			for(int k=0;k<seg;k++){
				float mx=(a[0]+c[0])/2*(float)Math.cos(Math.PI*2*(k+0.5)/seg),mz=(a[0]+c[0])/2*(float)Math.sin(Math.PI*2*(k+0.5)/seg);
				float fx=sn[i][0]*mx/Math.max(1e-6f,(a[0]+c[0])/2),fz=sn[i][0]*mz/Math.max(1e-6f,(a[0]+c[0])/2),fy=sn[i][1];
				if(a[0]<1e-6f)b.triangleFacing(ra+k,rc+k+1,rc+k,fx,fy,fz);
				else if(c[0]<1e-6f)b.triangleFacing(ra+k,ra+k+1,rc+k,fx,fy,fz);
				else b.quad(ra+k,ra+k+1,rc+k+1,rc+k,fx,fy,fz);
			}
		}
		return new Presets3D.Made(b.mesh());
	}
	private static void ring(MeshBuilder3D b,float[] p,float[] nrm,int seg,float v){
		for(int k=0;k<=seg;k++){
			double t=Math.PI*2*k/seg;
			float c=(float)Math.cos(t),s=(float)Math.sin(t);
			b.vertex(p[0]*c,p[1],p[0]*s,nrm[0]*c,nrm[1],nrm[0]*s,(float)k/seg,1-v);
		}
	}
	/** A point's normal for segment i at its start or end: the two segments' average when they meet at under 40°, else its own */
	private static float[] normalAt(float[][] sn,int i,boolean start,boolean smooth){
		float[] own=sn[i];
		int j=start?i-1:i+1;
		if(!smooth||j<0||j>=sn.length)return own;
		float[] o=sn[j];
		if(own[0]*o[0]+own[1]*o[1]<Math.cos(Math.toRadians(40)))return own;
		float x=own[0]+o[0],y=own[1]+o[1],l=(float)Math.hypot(x,y);
		return l>0?new float[]{x/l,y/l}:own;
	}
	private static float dist(float[] a,float[] b){ return (float)Math.hypot(a[0]-b[0],a[1]-b[1]); }
	private static List<float[]> parse2(String t){
		List<float[]> out=new ArrayList<>();
		for(String g:t.split(";")){ String[] p=g.split(","); out.add(new float[]{Float.parseFloat(p[0]),Float.parseFloat(p[1])}); }
		return out;
	}

	// ================================================================== extrude

	private static Presets3D.Made extrude(Recipe3D r){
		float[][][] cs=r.contours("outline");
		if(cs.length==0){ float[][] s=parse2(star(5,0.3f,0.13f)).toArray(new float[0][]); cs=new float[][][]{s}; }
		float d=r.number("depth"),bevel=Math.min(r.number("bevel"),d/2*0.95f);
		boolean smooth=r.flag("smooth");
		// which outline is in which: an even depth of nesting is an outside (counter-clockwise), an odd one a hole (clockwise)
		int nc=cs.length;
		List<float[][]> loops=new ArrayList<>();
		for(float[][] c:cs)loops.add(clean(c));
		int[] depth=new int[nc],parent=new int[nc];
		for(int i=0;i<nc;i++){
			parent[i]=-1;
			double best=Double.MAX_VALUE;
			for(int j=0;j<nc;j++)if(j!=i&&loops.get(i).length>0&&inside(loops.get(i)[0],loops.get(j))){
				depth[i]++;
				double a=Math.abs(area(loops.get(j)));
				if(a<best){ best=a; parent[i]=j; }
			}
		}
		for(int i=0;i<nc;i++){
			boolean outer=depth[i]%2==0;
			if((area(loops.get(i))>0)!=outer)loops.set(i,reversed(loops.get(i)));
		}
		MeshBuilder3D b=new MeshBuilder3D();
		float zf=d/2,zb=-d/2;
		for(int i=0;i<nc;i++){
			if(depth[i]%2!=0||loops.get(i).length<3)continue;
			List<float[][]> holes=new ArrayList<>();
			for(int j=0;j<nc;j++)if(parent[j]==i&&depth[j]%2==1&&loops.get(j).length>=3)holes.add(loops.get(j));
			// the faces (inset by the bevel), front and back
			float[][] outerFace=bevel>0?inset(loops.get(i),bevel):loops.get(i);
			List<float[][]> holeFaces=new ArrayList<>();
			for(float[][] h:holes)holeFaces.add(bevel>0?inset(h,bevel):h);
			face(b,outerFace,holeFaces,zf,1);
			face(b,outerFace,holeFaces,zb,-1);
			// the sides (and the bevels' slopes)
			List<float[][]> all=new ArrayList<>(); all.add(loops.get(i)); all.addAll(holes);
			List<float[][]> allFace=new ArrayList<>(); allFace.add(outerFace); allFace.addAll(holeFaces);
			for(int k=0;k<all.size();k++){
				float[][] c=all.get(k),f=allFace.get(k);
				if(bevel>0){
					band(b,f,c,zf,zf-bevel,smooth,true);
					band(b,c,c,zf-bevel,zb+bevel,smooth,false);
					band(b,c,f,zb+bevel,zb,smooth,true);
				}else band(b,c,c,zf,zb,smooth,false);
			}
		}
		return new Presets3D.Made(b.mesh());
	}
	/** A flat face at height z of an outline and its holes, facing +z (side 1) or -z */
	private static void face(MeshBuilder3D b,float[][] outer,List<float[][]> holes,float z,int side){
		List<float[]> pts=new ArrayList<>();
		int[] tri=Polygons2D.triangulate(outer,holes,pts);
		int base=b.vertexCount();
		for(float[] p:pts)b.vertex(p[0],p[1],z,0,0,side,p[0],-p[1]);
		for(int t=0;t+2<tri.length;t+=3)b.triangleFacing(base+tri[t],base+tri[t+1],base+tri[t+2],0,0,side);
	}
	/**
	 * The side between two copies of an outline: `top` at z0, `bottom` at z1 (the same outline, or the bevel's inset one), its
	 * normals out from the outline (sloped for a bevel); smooth where neighbouring edges meet at under 40°
	 */
	private static void band(MeshBuilder3D b,float[][] top,float[][] bottom,float z0,float z1,boolean smooth,boolean slope){
		int n=bottom.length;
		float[][] en=new float[n][];
		for(int i=0;i<n;i++){
			float[] a=bottom[i],c=bottom[(i+1)%n];
			float dx=c[0]-a[0],dy=c[1]-a[1],l=(float)Math.hypot(dx,dy);
			en[i]=l>0?new float[]{dy/l,-dx/l}:new float[]{1,0};
		}
		float dz=Math.abs(z0-z1),zs=Math.signum(z0+z1); // (a bevel's slope leans toward its face)
		float u=0;
		for(int i=0;i<n;i++){
			int j=(i+1)%n;
			float[] na=edgeNormal(en,i,true,smooth),nb=edgeNormal(en,i,false,smooth);
			float len=(float)Math.hypot(bottom[j][0]-bottom[i][0],bottom[j][1]-bottom[i][1]);
			float k=slope?0.7071f:1,kz=slope?0.7071f*zs:0;
			int v0=b.vertex(top[i][0],top[i][1],z0,na[0]*k,na[1]*k,kz,u,z0);
			int v1=b.vertex(top[j][0],top[j][1],z0,nb[0]*k,nb[1]*k,kz,u+len,z0);
			int v2=b.vertex(bottom[j][0],bottom[j][1],z1,nb[0]*k,nb[1]*k,kz,u+len,z1);
			int v3=b.vertex(bottom[i][0],bottom[i][1],z1,na[0]*k,na[1]*k,kz,u,z1);
			b.quad(v0,v1,v2,v3,en[i][0]*k,en[i][1]*k,kz);
			u+=len;
		}
	}
	private static float[] edgeNormal(float[][] en,int i,boolean start,boolean smooth){
		int n=en.length;
		float[] own=en[i],o=en[start?(i-1+n)%n:(i+1)%n];
		if(!smooth||own[0]*o[0]+own[1]*o[1]<Math.cos(Math.toRadians(40)))return own;
		float x=own[0]+o[0],y=own[1]+o[1],l=(float)Math.hypot(x,y);
		return l>0?new float[]{x/l,y/l}:own;
	}
	/** An outline moved in from its edges by d (each corner along its mitre, at most 3·d) */
	static float[][] inset(float[][] c,float d){
		int n=c.length;
		float[][] out=new float[n][];
		for(int i=0;i<n;i++){
			float[] p=c[(i-1+n)%n],q=c[i],s=c[(i+1)%n];
			float[] n1=unitNormal(p,q),n2=unitNormal(q,s);
			float mx=n1[0]+n2[0],my=n1[1]+n2[1],ml=(float)Math.hypot(mx,my);
			if(ml<1e-6f){ mx=n1[0]; my=n1[1]; ml=1; }
			mx/=ml; my/=ml;
			float cos=mx*n1[0]+my*n1[1];
			float k=Math.min(3*d,d/Math.max(1e-3f,cos));
			out[i]=new float[]{q[0]-mx*k,q[1]-my*k}; // (the normal points out of the material: in is against it)
		}
		return out;
	}
	private static float[] unitNormal(float[] a,float[] b){
		float dx=b[0]-a[0],dy=b[1]-a[1],l=(float)Math.hypot(dx,dy);
		return l>0?new float[]{dy/l,-dx/l}:new float[]{0,0};
	}
	static double area(float[][] c){ double a=0; for(int i=0;i<c.length;i++){ float[] p=c[i],q=c[(i+1)%c.length]; a+=p[0]*q[1]-q[0]*p[1]; } return a/2; }
	static float[][] reversed(float[][] c){ float[][] o=new float[c.length][]; for(int i=0;i<c.length;i++)o[i]=c[c.length-1-i]; return o; }
	static boolean inside(float[] p,float[][] c){
		boolean in=false;
		for(int i=0,j=c.length-1;i<c.length;j=i++){
			if((c[i][1]>p[1])!=(c[j][1]>p[1])&&p[0]<(c[j][0]-c[i][0])*(p[1]-c[i][1])/(c[j][1]-c[i][1])+c[i][0])in=!in;
		}
		return in;
	}
	/** An outline without repeated points (nor its end repeating its start) */
	private static float[][] clean(float[][] c){
		List<float[]> o=new ArrayList<>();
		for(float[] p:c)if(o.isEmpty()||dist(o.get(o.size()-1),p)>1e-7f)o.add(p);
		while(o.size()>1&&dist(o.get(0),o.get(o.size()-1))<=1e-7f)o.remove(o.size()-1);
		return o.toArray(new float[0][]);
	}

	// ================================================================== height map

	/** A small hill: the heights a height map without a picture has */
	static byte[] hill(int res){
		byte[] h=new byte[res*res];
		for(int z=0;z<res;z++)for(int x=0;x<res;x++){
			double dx=(x-(res-1)/2.0)/(res/2.0),dz=(z-(res-1)/2.0)/(res/2.0);
			h[z*res+x]=(byte)Math.round(255*Math.max(0,Math.cos(Math.min(1,Math.sqrt(dx*dx+dz*dz))*Math.PI/2)));
		}
		return h;
	}
	private static Presets3D.Made heightmap(Recipe3D r){
		byte[] data=r.text("heights").isEmpty()?hill(16):r.data("heights");
		int res=(int)Math.floor(Math.sqrt(data.length));
		if(res<2){ data=hill(16); res=16; }
		float w=r.number("width"),dp=r.number("depth"),H=r.number("height"),base=r.number("base");
		float[] y=new float[res*res];
		for(int i=0;i<res*res;i++)y[i]=(data[i]&255)/255f*H;
		MeshBuilder3D b=new MeshBuilder3D();
		float sx=w/(res-1),sz=dp/(res-1);
		for(int z=0;z<res;z++)for(int x=0;x<res;x++){
			float hl=y[z*res+Math.max(0,x-1)],hr=y[z*res+Math.min(res-1,x+1)],hu=y[Math.max(0,z-1)*res+x],hd=y[Math.min(res-1,z+1)*res+x];
			float nx=-(hr-hl)/(sx*(Math.min(res-1,x+1)-Math.max(0,x-1))),nz=-(hd-hu)/(sz*(Math.min(res-1,z+1)-Math.max(0,z-1))),l=(float)Math.sqrt(nx*nx+1+nz*nz);
			b.vertex(-w/2+x*sx,y[z*res+x],-dp/2+z*sz,nx/l,1/l,nz/l,(float)x/(res-1),(float)z/(res-1));
		}
		for(int z=0;z+1<res;z++)for(int x=0;x+1<res;x++){
			int a=z*res+x;
			b.quad(a,a+1,a+res+1,a+res,0,1,0);
		}
		if(base>0){ // a relief: its sides down to the base and a bottom
			float bottom=-base;
			int[][] edges={{0,1,0},{res*(res-1),1,0},{0,res,1},{res-1,res,1}};
			float[][] out={{0,0,-1},{0,0,1},{-1,0,0},{1,0,0}};
			for(int e=0;e<4;e++){
				int start=edges[e][0],step=edges[e][1];
				for(int k=0;k+1<res;k++){
					int a=start+k*step,c=start+(k+1)*step;
					float[] pa=b.position(a),pc=b.position(c);
					int v0=b.vertex(pa[0],pa[1],pa[2],out[e][0],0,out[e][2],k,pa[1]);
					int v1=b.vertex(pc[0],pc[1],pc[2],out[e][0],0,out[e][2],k+1,pc[1]);
					int v2=b.vertex(pc[0],bottom,pc[2],out[e][0],0,out[e][2],k+1,bottom);
					int v3=b.vertex(pa[0],bottom,pa[2],out[e][0],0,out[e][2],k,bottom);
					b.quad(v0,v1,v2,v3,out[e][0],0,out[e][2]);
				}
			}
			b.rect(0,bottom,0,w/2,0,0,0,0,dp/2,0,-1,0,0,0);
		}
		Presets3D.Made m=new Presets3D.Made(b.mesh());
		if(Math.abs(w-dp)<1e-4f&&base==0){ // (height3D: a square grid of heights)
			m.heights=y.clone(); m.res=res-1; m.size=w;
		}
		return m;
	}
}
