/**
 * Growing things and small things, their version 2 (3D-MODELER-SPEC-ja.md §19): crowns with leaves of their own instead of
 * bare lumps, firs with boughs, palms with feathered leaves, petals that curl. The kinds, parameters and first material slots
 * are version 1's (Decor3D still makes that one for recipes saved as @1); new slots come after them. A tree stays under about
 * 4,000 triangles, so a wood of them can be drawn.
 */
final class Nature3D {
	private Nature3D(){}
	private static final float[] ONE={1,1,1};
	private static final float PI2=(float)(Math.PI*2);

	private static Presets3D.Made made(Kit3D k,String... looks){
		Presets3D.Made m=new Presets3D.Made(k.mesh());
		for(String l:looks)m.slotLooks.add(l);
		return m;
	}
	private static float sin(double a){ return (float)Math.sin(a); }
	private static float cos(double a){ return (float)Math.cos(a); }

	// ================================================================== leaves

	/** a leaf: a pointed blade folded a little along its middle, at `at` along the way d, facing about n */
	private static void leaf(MeshBuilder3D b,float[] at,float[] d,float[] n,float len,float wide,float u,float v){
		float[] s=Figure3D.unit(Figure3D.cross(d,n));
		float mx=at[0]+d[0]*len*0.45f,my=at[1]+d[1]*len*0.45f,mz=at[2]+d[2]*len*0.45f,f=wide*0.25f;
		int a=b.vertex(at[0],at[1],at[2],n[0],n[1],n[2],u,v);
		int l=b.vertex(mx-s[0]*wide/2+n[0]*f,my-s[1]*wide/2+n[1]*f,mz-s[2]*wide/2+n[2]*f,n[0],n[1],n[2],u,v+0.02f);
		int r=b.vertex(mx+s[0]*wide/2+n[0]*f,my+s[1]*wide/2+n[1]*f,mz+s[2]*wide/2+n[2]*f,n[0],n[1],n[2],u+0.02f,v+0.02f);
		int t=b.vertex(at[0]+d[0]*len-n[0]*len*0.12f,at[1]+d[1]*len-n[1]*len*0.12f,at[2]+d[2]*len-n[2]*len*0.12f,n[0],n[1],n[2],u+0.02f,v);
		b.triangleFacing(a,r,t,n[0],n[1],n[2]); b.triangleFacing(a,t,l,n[0],n[1],n[2]);
	}

	/** A crown: lumps {x,y,z,radius}, leaves standing out all over what is seen of them */
	private static void crown(Kit3D k,long seed,float[][] lumps,float flat,int leaves,float leaf,Recipe3D.Rng rng){
		float area=0;
		for(int i=0;i<lumps.length;i++){
			float[] c=lumps[i];
			k.mesh(Kit3D.lump(seed+i,c[3]*0.94f,0.28f,lumps.length>3?1:2,1,flat,1),new float[]{c[0],c[1],c[2]},Math3D.quatIdentity(),ONE);
			area+=c[3]*c[3];
		}
		for(int i=0;i<lumps.length;i++){
			float[] c=lumps[i];
			int n=Math.round(leaves*c[3]*c[3]/area);
			for(int j=0;j<n;j++){
				// even over the ball (a sunflower's spiral)
				float y=1-2*(j+0.5f)/n,q=(float)Math.sqrt(Math.max(0,1-y*y)); double a=j*2.39996f+i;
				float[] o=Figure3D.unit(new float[]{sin(a)*q,y/flat,cos(a)*q});
				float x=c[0]+sin(a)*q*c[3],yy=c[1]+y*flat*c[3],z=c[2]+cos(a)*q*c[3];
				boolean in=false;
				for(int m=0;m<lumps.length&&!in;m++)if(m!=i){ float dx=x-lumps[m][0],dy=(yy-lumps[m][1])/flat,dz=z-lumps[m][2]; in=dx*dx+dy*dy+dz*dz<lumps[m][3]*lumps[m][3]*0.8f; }
				if(in)continue;
				// lying outward and down, like shingles
				float[] t=Figure3D.unit(new float[]{o[0]*0.75f+rng.range(-0.6f,0.6f),o[1]*0.75f+rng.range(-0.75f,0.25f),o[2]*0.75f+rng.range(-0.6f,0.6f)});
				float[] face=Figure3D.unit(new float[]{o[0]+t[0]*-0.3f,o[1]+0.45f,o[2]+t[2]*-0.3f});
				float s=leaf*rng.range(0.75f,1.25f);
				leaf(k.b,new float[]{x-o[0]*c[3]*0.10f,yy-o[1]*c[3]*0.10f,z-o[2]*c[3]*0.10f},t,face,s,s*0.62f,rng.nextFloat(),rng.nextFloat());
			}
		}
	}

	// ================================================================== trees

	static Presets3D.Made tree(Recipe3D r){
		float h=r.number("height"),crown=r.number("crown"),tr=h*0.035f;
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		switch(r.text("kind")){
			case "conifer":{
				roots(k,tr*1.1f,h*0.05f,rng);
				k.bent(9,new float[]{0,0,0,tr*1.15f},new float[]{0,h*0.3f,0,tr*0.85f},new float[]{0,h*0.96f,0,tr*0.12f});
				k.slot(1);
				int tiers=9+rng.nextInt(3);
				for(int i=0;i<tiers;i++){
					float t=(float)i/(tiers-1),y=h*mix(0.17f,0.93f,(float)Math.pow(t,0.9f));
					float rad=h*0.25f*crown*((float)Math.pow(1-t,0.85f)*0.94f+0.06f)*rng.range(0.92f,1.08f);
					boughs(k.b,y,rad,h*0.125f*(1-0.45f*t),Math.max(5,Math.round(12-6*t)),rng);
				}
				k.cone(0,h*0.90f,0,h*0.022f*crown,0,h*0.10f,6);
				return made(k,"nature/pine");
			}
			case "palm":{
				float lean=rng.range(0.05f,0.18f),dir=rng.range(0,PI2);
				int seg=16;
				float[][] at=new float[seg*2+1][];
				for(int i=0;i<at.length;i++){
					float t=(float)i/(at.length-1),ring=(i&1)==0?1.10f:0.92f; // (the scars of the old leaves)
					at[i]=new float[]{sin(dir)*lean*h*t*t,h*0.97f*t,cos(dir)*lean*h*t*t,tr*(0.62f+0.75f*(float)Math.pow(1-t,3))*(i==0?1.15f:ring)};
				}
				k.bent(10,at);
				float[] top=at[at.length-1];
				k.slot(1);
				int fronds=13+rng.nextInt(4);
				for(int f=0;f<fronds;f++){
					double a=f*2.39996f+rng.range(-0.15f,0.15f);
					feather(k.b,top,sin(a),cos(a),h*0.40f*crown*rng.range(0.9f,1.1f),mix(1.05f,-0.05f,(float)f/(fronds-1)),h*0.10f*crown);
				}
				k.slot(2);
				int nuts=3+rng.nextInt(3);
				for(int i=0;i<nuts;i++){ double a=PI2*i/nuts+0.4f; k.ball(top[0]+sin(a)*tr*1.0f,top[1]-tr*0.7f,top[2]+cos(a)*tr*1.0f,tr*0.62f,1,1.15f,1,10); }
				return made(k,"nature/palm","wood/dark");
			}
			case "bare":{
				roots(k,tr*1.1f,h*0.06f,rng);
				branch(k,new float[]{0,0,0},new float[]{0,1,0},h*0.40f,tr*1.05f,5,rng);
				return made(k);
			}
			default:{
				float top=h*0.52f,bx=rng.range(-0.03f,0.03f)*h,bz=rng.range(-0.03f,0.03f)*h;
				roots(k,tr*1.15f,h*0.07f,rng);
				k.bent(10,new float[]{0,0,0,tr*1.35f},new float[]{0,h*0.05f,0,tr*1.05f},new float[]{bx*0.8f,top*0.5f,bz*0.8f,tr*0.85f},new float[]{0,top*0.8f,0,tr*0.80f},new float[]{0,top*1.25f,0,tr*0.45f});
				int limbs=4+rng.nextInt(3);
				float cr=h*0.27f*crown;
				float[][] lumps=new float[limbs+2][];
				lumps[0]=new float[]{0,top+cr*0.95f,0,cr*0.82f};
				lumps[1]=new float[]{rng.range(-0.2f,0.2f)*cr,top+cr*1.55f,rng.range(-0.2f,0.2f)*cr,cr*0.60f};
				float a0=rng.range(0,PI2);
				for(int i=0;i<limbs;i++){
					double a=a0+PI2*i/limbs+rng.range(-0.3f,0.3f);
					float d=cr*rng.range(0.66f,0.86f),y=top+cr*rng.range(0.40f,0.95f);
					float[] e={sin(a)*d,y,cos(a)*d};
					k.bent(6,new float[]{0,top*rng.range(0.72f,0.9f),0,tr*0.48f},new float[]{e[0]*0.45f,top*0.9f+(y-top*0.9f)*0.35f,e[2]*0.45f,tr*0.34f},new float[]{e[0],e[1],e[2],tr*0.14f});
					lumps[i+2]=new float[]{e[0],e[1],e[2],cr*rng.range(0.50f,0.64f)};
				}
				k.slot(1);
				crown(k,r.seed,lumps,0.86f,1150,h*0.050f*(0.6f+0.4f*crown),rng);
				return made(k,"nature/leaves");
			}
		}
	}
	private static float mix(float a,float b,float t){ return a+(b-a)*t; }

	/** the roots' beginnings round a trunk's foot */
	private static void roots(Kit3D k,float r,float high,Recipe3D.Rng rng){
		int n=4+rng.nextInt(2); float a0=rng.range(0,PI2);
		for(int i=0;i<n;i++){
			double a=a0+PI2*i/n+rng.range(-0.25f,0.25f);
			k.bent(6,new float[]{sin(a)*r*0.45f,high,cos(a)*r*0.45f,r*0.42f},new float[]{sin(a)*r*1.0f,high*0.32f,cos(a)*r*1.0f,r*0.42f},new float[]{sin(a)*r*2.0f,-r*0.05f,cos(a)*r*2.0f,r*0.16f});
		}
	}
	/** a fir's boughs round the trunk at one height: each droops and has side twigs, so that the edge is jagged */
	private static void boughs(MeshBuilder3D b,float y,float rad,float deep,int n,Recipe3D.Rng rng){
		float a0=rng.range(0,PI2);
		for(int i=0;i<n;i++){
			double a=a0+PI2*(i+rng.range(-0.18f,0.18f))/n;
			float sx=sin(a),cz=cos(a),len=rad*rng.range(0.88f,1.1f),half=Math.min(len*0.55f,PI2*rad/n*0.62f);
			int[] prev=null;
			float[] along={0,0.35f,0.62f,0.80f,1},wide={0.10f,1.0f,0.62f,0.70f,0};
			for(int j=0;j<along.length;j++){
				float t=along[j],d=len*t,yy=y-deep*(0.15f*t+0.75f*t*t),w=half*wide[j],drop=w*0.55f;
				float ny=0.8f,nr=0.6f;
				int[] q={b.vertex(sx*d-cz*w,yy-drop,cz*d+sx*w,sx*nr*0.7f-cz*0.55f,ny*0.8f,cz*nr*0.7f+sx*0.55f,(float)i/n,t),
					b.vertex(sx*d,yy,cz*d,sx*nr,ny,cz*nr,(float)i/n+0.05f,t),
					b.vertex(sx*d+cz*w,yy-drop,cz*d-sx*w,sx*nr*0.7f+cz*0.55f,ny*0.8f,cz*nr*0.7f-sx*0.55f,(float)i/n+0.1f,t)};
				if(prev!=null)for(int s=0;s<2;s++)b.quad(prev[s],prev[s+1],q[s+1],q[s],0,1,0);
				prev=q;
			}
		}
	}
	/** a palm's leaf: its rib arching out, narrow leaflets hanging from both sides */
	private static void feather(MeshBuilder3D b,float[] at,float dx,float dz,float len,float lift,float width){
		int n=15; float[] was=null;
		for(int i=0;i<=n;i++){
			float t=(float)i/n;
			float d=len*(t-0.12f*t*t*(1+lift)),y=at[1]+len*(0.62f*lift*t+0.12f*t-(0.55f+0.35f*lift)*t*t);
			float[] p={at[0]+dx*d,y,at[2]+dz*d};
			if(was!=null){
				float rw=width*0.07f*(1.1f-t);
				int a=b.vertex(was[0]-dz*rw,was[1],was[2]+dx*rw,0,1,0,0.4f,t),c=b.vertex(was[0]+dz*rw,was[1],was[2]-dx*rw,0,1,0,0.6f,t);
				int e=b.vertex(p[0]+dz*rw,p[1],p[2]-dx*rw,0,1,0,0.6f,t),f=b.vertex(p[0]-dz*rw,p[1],p[2]+dx*rw,0,1,0,0.4f,t);
				b.quad(a,c,e,f,0,1,0);
				float l=width*1.9f*(float)Math.sin(Math.PI*Math.min(1,0.14f+0.84f*t))+width*0.12f;
				float fx=p[0]-was[0],fy=p[1]-was[1],fz=p[2]-was[2];
				for(int s=-1;s<=1;s+=2){
					float ox=dz*s,oz=-dx*s;
					float[] w=Figure3D.unit(new float[]{ox*0.80f+dx*0.62f,-0.42f,oz*0.80f+dz*0.62f});
					float[] nn=Figure3D.unit(new float[]{ox*0.40f,0.9f,oz*0.40f});
					int g=b.vertex(was[0],was[1],was[2],nn[0],nn[1],nn[2],0.5f,t),m=b.vertex(was[0]+fx*0.85f,was[1]+fy*0.85f,was[2]+fz*0.85f,nn[0],nn[1],nn[2],0.5f,t);
					int o=b.vertex(was[0]+w[0]*l,was[1]+w[1]*l-l*0.10f,was[2]+w[2]*l,nn[0],nn[1],nn[2],s<0?0:1,t);
					b.triangleFacing(g,m,o,nn[0],nn[1],nn[2]);
				}
			}
			was=p;
		}
	}
	private static void branch(Kit3D k,float[] from,float[] way,float len,float r,int depth,Recipe3D.Rng rng){
		float bend=len*0.10f;
		float[] mid={from[0]+way[0]*len*0.5f+rng.range(-bend,bend),from[1]+way[1]*len*0.5f,from[2]+way[2]*len*0.5f+rng.range(-bend,bend)};
		float[] to={from[0]+way[0]*len,from[1]+way[1]*len,from[2]+way[2]*len};
		k.bent(depth>3?9:depth>1?6:4,new float[]{from[0],from[1],from[2],r},new float[]{mid[0],mid[1],mid[2],r*0.82f},new float[]{to[0],to[1],to[2],depth==0?r*0.15f:r*0.66f});
		if(depth==0)return;
		int n=depth>3?3:2+(rng.nextFloat()<0.35f?1:0); float a0=rng.range(0,PI2);
		for(int i=0;i<n;i++){
			double a=a0+PI2*i/n+rng.range(-0.4f,0.4f); float o=rng.range(0.45f,0.85f);
			float[] w=Figure3D.unit(new float[]{way[0]+sin(a)*o,way[1]+0.18f,way[2]+cos(a)*o});
			branch(k,to,w,len*rng.range(0.58f,0.78f),r*0.64f,depth-1,rng);
		}
	}

	static Presets3D.Made bush(Recipe3D r){
		float s=r.number("size"),q=s/2;
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		int n=6; float[][] lumps=new float[n+1][];
		lumps[0]=new float[]{0,q*0.62f,0,q*0.66f};
		float a0=rng.range(0,PI2);
		for(int i=0;i<n;i++){ double a=a0+PI2*i/n+rng.range(-0.3f,0.3f); float rr=q*rng.range(0.36f,0.48f),d=q*0.92f-rr; lumps[i+1]=new float[]{sin(a)*d,rr*0.72f+q*rng.range(0,0.22f),cos(a)*d,rr}; }
		crown(k,r.seed,lumps,0.88f,900,s*0.10f,rng);
		return made(k);
	}

	// ================================================================== flowers, mushrooms, stumps, clouds

	/** a petal or a long leaf: a sheet from `at` going out along (dx,dz), rising by `rise` at its start and curling down by `curl` */
	private static void petal(MeshBuilder3D b,float[] at,float dx,float dz,float len,float wide,float rise,float curl,float cup,float broad){
		int n=6; int[][] g=new int[n+1][3];
		for(int i=0;i<=n;i++){
			float t=(float)i/n,w=wide/2*(float)Math.sqrt(Math.max(0,Math.sin(Math.PI*Math.pow(0.06f+0.94f*t,broad)))),y=at[1]+len*(rise*t-curl*t*t),d=len*t*(1-0.15f*curl*t);
			float slope=rise-2*curl*t;
			for(int s=-1;s<=1;s++){
				float[] nn=Figure3D.unit(new float[]{-dx*slope-dz*s*cup,1,-dz*slope+dx*s*cup});
				g[i][s+1]=b.vertex(at[0]+dx*d+dz*w*s,y+Math.abs(s)*w*cup,at[2]+dz*d-dx*w*s,nn[0],nn[1],nn[2],(s+1)/2f,t);
			}
			if(i>0)for(int s=0;s<2;s++)b.quad(g[i-1][s],g[i-1][s+1],g[i][s+1],g[i][s],-dx*slope,1,-dz*slope);
		}
	}
	static Presets3D.Made flower(Recipe3D r){
		float h=r.number("height"); int petals=r.integer("petals");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		float bend=h*0.05f;
		float[][] stem=new float[11][];
		for(int i=0;i<stem.length;i++){ float t=i/10f; stem[i]=new float[]{bend*sin(Math.PI*t),h*0.975f*t,0,h*(0.016f-0.004f*t)}; }
		k.bent(8,stem);
		k.turn(0,h*0.955f,0,10,0,0,h*0.02f,h*0.004f,h*0.034f,h*0.026f,h*0.03f,h*0.034f,0,h*0.036f); // the green cup under the petals
		float a0=rng.range(0,PI2);
		for(int i=0;i<3;i++){ double a=a0+PI2*i/3; petal(k.b,new float[]{bend*sin(Math.PI*(0.04f+0.15f*i)),h*(0.04f+0.15f*i),0},sin(a),cos(a),h*(0.34f-0.05f*i),h*0.085f,1.0f,0.85f,0.35f,0.75f); }
		k.slot(1);
		float c=Math.min(1.25f,6.5f/petals)*0.12f*h;
		for(int row=0;row<2;row++)for(int p=0;p<petals;p++){
			double a=PI2*(p+0.5f*row)/petals;
			petal(k.b,new float[]{sin(a)*h*0.018f,h*(0.985f+0.006f*row),cos(a)*h*0.018f},sin(a),cos(a),h*(row==0?0.185f:0.145f)*rng.range(0.95f,1.05f),c*(row==0?1:0.85f),row==0?0.38f:0.75f,row==0?0.42f:0.45f,0.22f,1.35f);
		}
		k.slot(2).turn(0,h*0.985f,0,16,0,0,h*0.034f,h*0.004f,h*0.042f,h*0.016f,h*0.034f,h*0.030f,h*0.016f,h*0.037f,0,h*0.038f);
		for(int i=0;i<18;i++){ float q=h*0.036f*(float)Math.sqrt((i+0.5f)/18); double a=i*2.39996; k.ball(sin(a)*q,h*1.024f-q*q/h*6,cos(a)*q,h*0.0065f,1,1,1,5); }
		return made(k,"nature/petals-"+r.text("color"),"plastic/yellow");
	}
	static Presets3D.Made mushroom(Recipe3D r){
		float h=r.number("height");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		k.turn(0,0,0,24,0,0,h*0.13f,0,h*0.165f,h*0.05f,h*0.15f,h*0.13f,h*0.105f,h*0.25f,h*0.09f,h*0.45f,h*0.085f,h*0.72f);
		k.turn(0,h*0.52f,0,24,h*0.088f,-h*0.02f,h*0.17f,-h*0.085f,h*0.178f,-h*0.075f,h*0.12f,h*0.0f,h*0.088f,h*0.02f); // the ring round the stem
		// under the cap: the gills
		int gills=36;
		k.turn(0,h*0.70f,0,32,h*0.08f,0,h*0.385f,-h*0.055f);
		for(int i=0;i<gills;i++){
			double a=PI2*i/gills; float s=sin(a),c=cos(a),w=h*0.004f;
			MeshBuilder3D b=k.b;
			for(int q=-1;q<=1;q+=2){
				int p0=b.vertex(s*h*0.085f+c*w*q,h*0.70f,c*h*0.085f-s*w*q,c*q,0,-s*q,0,0),p1=b.vertex(s*h*0.38f+c*w*q,h*0.645f,c*h*0.38f-s*w*q,c*q,0,-s*q,1,0),p2=b.vertex(s*h*0.24f,h*0.625f,c*h*0.24f,c*q,-0.5f,-s*q,0.5f,1);
				b.triangleFacing(p0,p1,p2,c*q,0,-s*q);
			}
		}
		float[] cap={0.385f,0.645f, 0.405f,0.648f, 0.413f,0.665f, 0.405f,0.71f, 0.37f,0.79f, 0.31f,0.87f, 0.225f,0.94f, 0.12f,0.985f, 0,1.0f};
		float[] o=new float[cap.length];
		for(int i=0;i<o.length;i++)o[i]=cap[i]*h;
		k.slot(1).turn(0,0,0,32,o);
		// the white flecks, lying on the cap
		k.slot(2);
		for(int i=0;i<15;i++){
			float t=0.04f+0.86f*(float)Math.pow((i+0.5f)/15,0.75f); double a=i*2.39996+rng.range(-0.25f,0.25f);
			float at=(1-t)*(cap.length/2-3)+2; int j=Math.min(cap.length/2-2,(int)at); float f=at-j;
			float rr=mix(cap[j*2],cap[j*2+2],f)*h,y=mix(cap[j*2+1],cap[j*2+3],f)*h;
			float dr=(cap[j*2+3]-cap[j*2+1]),dy=-(cap[j*2+2]-cap[j*2]),l=(float)Math.hypot(dr,dy);
			float s=h*rng.range(0.020f,0.038f);
			k.mesh(Primitives3D.sphere(1,10,5),new float[]{sin(a)*rr,y,cos(a)*rr},Kit3D.fromY(sin(a)*dr/l,dy/l,cos(a)*dr/l),new float[]{s,s*0.35f,s*rng.range(0.8f,1.1f)});
		}
		return made(k,"nature/mushroom","paper");
	}
	static Presets3D.Made stump(Recipe3D r){
		float rad=r.number("radius"),h=r.number("height");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		int seg=40,rows=7; int[][] g=new int[rows+1][seg+1];
		int toes=5+rng.nextInt(2); float a0=rng.range(0,PI2);
		float[][] top=new float[seg+1][];
		for(int i=0;i<=rows;i++)for(int s=0;s<=seg;s++){
			double a=PI2*(s%seg)/seg; float t=(float)i/rows;
			float foot=(1-t)*(1-t)*(1-t),toe=(float)Math.pow(0.5+0.5*Math.cos((a-a0)*toes),2);
			float q=rad*(1+0.10f*(1-t)+foot*(0.12f+0.62f*toe)+0.045f*Kit3D.noise3(r.seed,sin(a)*2.2f,t*0.8f,cos(a)*2.2f)+0.02f*Kit3D.noise3(r.seed+1,sin(a)*7,t,cos(a)*7));
			float y=h*t+(i==rows?h*0.03f*Kit3D.noise3(r.seed+2,sin(a),0,cos(a)):0);
			g[i][s]=k.b.vertex(sin(a)*q,y,cos(a)*q,sin(a),0.1f,cos(a),3f*s/seg,1-t);
			if(i==rows)top[s]=new float[]{sin(a)*q,y,cos(a)*q};
			if(i>0&&s>0)k.b.quad(g[i-1][s-1],g[i-1][s],g[i][s],g[i][s-1],sin(a),0.1f,cos(a));
		}
		// the cut top: rings of light and dark wood
		int rings=7;
		for(int i=0;i<rings;i++){
			k.slot(1);
			float in=(float)i/rings,out=(float)(i+1)/rings,line=0.028f;
			ringOf(k.b,top,h,in,out-line);
			k.slot(2);
			ringOf(k.b,top,h,out-line,out);
		}
		return made(k,"wood/light","wood/dark");
	}
	private static void ringOf(MeshBuilder3D b,float[][] top,float h,float in,float out){
		int p0=-1,p1=-1;
		for(int s=0;s<top.length;s++){
			int a=b.vertex(top[s][0]*in,h+(top[s][1]-h)*in,top[s][2]*in,0,1,0,top[s][0]*in*0.5f,top[s][2]*in*0.5f),c=b.vertex(top[s][0]*out,h+(top[s][1]-h)*out,top[s][2]*out,0,1,0,top[s][0]*out*0.5f,top[s][2]*out*0.5f);
			if(s>0)b.quad(p0,p1,c,a,0,1,0);
			p0=a; p1=c;
		}
	}
	/** a cloud: round puffs melted into one, its underside flatter */
	static Presets3D.Made cloud(Recipe3D r){
		float s=r.number("size"); int n=r.integer("puffs");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		// the big ones along the middle, smaller ones on them and at the ends
		for(int i=0;i<n;i++){
			float u=n==1?0:(i+0.5f)/n*2-1,big=(1-0.55f*u*u)*rng.range(0.85f,1.15f);
			float x=u*s*0.36f,z=rng.range(-0.10f,0.10f)*s,rr=s*0.17f*big;
			puff(k,r.seed+i*7,x,rr*0.55f,z,rr);
			for(int j=0;j<3;j++){
				double a=rng.range(0,PI2); float e=rng.range(0.15f,1.1f),q=rr*rng.range(0.42f,0.62f);
				puff(k,r.seed+i*7+j+1,x+sin(a)*cos(e)*rr*0.82f,rr*0.55f+sin(e)*rr*0.70f,z+cos(a)*cos(e)*rr*0.82f,q);
			}
		}
		return made(k);
	}
	private static void puff(Kit3D k,long seed,float x,float y,float z,float r){
		Render3DScene.Mesh m=Kit3D.lump(seed,r,0.16f,2,1,0.86f,1);
		float[] p=m.positions;
		for(int i=1;i<p.length;i+=3)if(p[i]<-r*0.25f)p[i]=-r*0.25f+(p[i]+r*0.25f)*0.25f;
		k.mesh(new Render3DScene.Mesh(p,m.normals,m.uvs,m.indices,null),new float[]{x,y,z},Math3D.quatIdentity(),ONE);
	}
	static Presets3D.Made flowerpot(Recipe3D r){
		float s=r.number("size");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		k.turn(0,0,0,32,0,0,s*0.33f,0,s*0.35f,s*0.02f,s*0.455f,s*0.60f,s*0.50f,s*0.60f,s*0.515f,s*0.62f,s*0.52f,s*0.78f,s*0.505f,s*0.80f,s*0.47f,s*0.80f,s*0.45f,s*0.78f,s*0.44f,s*0.66f);
		k.slot(1).turn(0,s*0.70f,0,24,s*0.455f,0,s*0.25f,s*0.02f,0,s*0.03f);
		k.slot(2);
		for(int row=0;row<4;row++){
			int n=9-row;
			for(int i=0;i<n;i++){
				double a=PI2*(i+0.5f*row)/n+rng.range(-0.15f,0.15f);
				petal(k.b,new float[]{sin(a)*s*0.05f,s*0.70f,cos(a)*s*0.05f},sin(a),cos(a),s*(0.78f-0.13f*row)*rng.range(0.9f,1.1f),s*0.21f,1.15f+0.75f*row,1.0f+0.30f*row,0.3f,0.85f);
			}
		}
		return made(k,"ground/dirt","nature/leaves");
	}

	// ================================================================== small things

	static Presets3D.Made plate(Recipe3D r){
		float q=r.number("radius");
		return made(new Kit3D().turn(0,0,0,48,0,q*0.03f,q*0.50f,q*0.03f,q*0.52f,0,q*0.57f,0,q*0.60f,q*0.03f,q*0.76f,q*0.09f,q*0.98f,q*0.135f,q,q*0.15f,q*0.985f,q*0.162f,q*0.76f,q*0.125f,q*0.66f,q*0.085f,q*0.56f,q*0.065f,0,q*0.06f));
	}
	static Presets3D.Made coin(Recipe3D r){
		float q=r.number("radius"),t=q*0.15f;
		Kit3D k=new Kit3D();
		k.turn(0,0,0,48,0,t*0.22f,q*0.84f,t*0.22f,q*0.86f,t*0.02f,q*0.97f,0,q,t*0.1f,q,t*0.9f,q*0.97f,t,q*0.86f,t*0.98f,q*0.84f,t*0.78f,0,t*0.78f);
		for(int s=0;s<2;s++)k.mesh(Shapes3D.star(5,q*0.58f,q*0.25f,t*0.40f),new float[]{0,s==0?t*0.78f:t*0.22f,0},Math3D.quatAxisAngle(1,0,0,s==0?-90:90),ONE);
		return made(k);
	}
	static Presets3D.Made bottle(Recipe3D r){
		float h=r.number("height"),q=r.number("radius");
		Kit3D k=new Kit3D();
		k.turn(0,0,0,32,0,h*0.02f,q*0.75f,0,q*0.94f,h*0.008f,q,h*0.03f,q,h*0.52f,q*0.96f,h*0.58f,q*0.80f,h*0.645f,q*0.55f,h*0.70f,q*0.40f,h*0.75f,q*0.35f,h*0.80f,q*0.33f,h*0.93f,q*0.42f,h*0.935f,q*0.42f,h*0.965f,q*0.33f,h*0.97f);
		k.slot(1).turn(0,0,0,32,q*1.008f,h*0.16f,q*1.012f,h*0.162f,q*1.012f,h*0.44f,q*1.008f,h*0.442f);
		k.slot(2).turn(0,0,0,20,q*0.30f,h*0.90f,q*0.30f,h*0.985f,q*0.36f,h*0.985f,q*0.37f,h*0.99f,q*0.35f,h,0,h);
		return made(k,"paper","wood/light");
	}
	static Presets3D.Made book(Recipe3D r){
		float w=r.number("width"),h=r.number("height"),t=r.number("thickness"),c=Math.min(0.003f,t*0.12f),round=Math.min(t*0.35f,w*0.08f);
		Kit3D k=new Kit3D();
		k.block(0,0,0,w,c,h).block(0,t-c,0,w,c,h);
		// the spine: rounded, with raised bands
		spine(k.b,-w/2,t,h/2,round,0);
		for(int i=0;i<4;i++)spine2(k.b,-w/2,t,h*(-0.32f+0.21f*i),h*0.012f,round+c*0.8f);
		k.slot(1).block(c,c,0,w-c*3.5f,t-c*2,h-c*3);
		return made(k,"paper");
	}
	private static void spine(MeshBuilder3D b,float x,float t,float hz,float round,float mid){ spine2(b,x,t,mid,hz,round); }
	private static void spine2(MeshBuilder3D b,float x,float t,float cz,float hz,float round){
		int n=8,p0=-1,p1=-1,e0=b.vertex(x,t/2,cz+hz,0,0,1,0,0),e1=b.vertex(x,t/2,cz-hz,0,0,-1,0,0);
		float lx=0,ly=0;
		for(int i=0;i<=n;i++){
			double a=Math.PI*i/n; float ox=x-sin(a)*round,oy=t/2-cos(a)*t/2;
			int q0=b.vertex(ox,oy,cz+hz,-sin(a),-cos(a),0,(float)i/n,0),q1=b.vertex(ox,oy,cz-hz,-sin(a),-cos(a),0,(float)i/n,1);
			if(i>0){
				b.quad(p0,q0,q1,p1,-1,0,0);
				int a0=b.vertex(lx,ly,cz+hz,0,0,1,0,0),a1=b.vertex(ox,oy,cz+hz,0,0,1,0,0),c0=b.vertex(lx,ly,cz-hz,0,0,-1,0,0),c1=b.vertex(ox,oy,cz-hz,0,0,-1,0,0);
				b.triangleFacing(e0,a0,a1,0,0,1); b.triangleFacing(e1,c0,c1,0,0,-1);
			}
			p0=q0; p1=q1; lx=ox; ly=oy;
		}
	}
	static Presets3D.Made sword(Recipe3D r){
		float l=r.number("length");
		Kit3D k=new Kit3D();
		// the blade: a flat lozenge with a hollow down its middle, narrowing to the point
		MeshBuilder3D b=k.b;
		float[] ys={0.215f,0.45f,0.72f,0.88f,0.94f,1.0f},ws={0.027f,0.024f,0.0215f,0.0185f,0.0135f,0};
		for(int s=-1;s<=1;s+=2)for(int x=-1;x<=1;x+=2){
			float[] n=Figure3D.unit(new float[]{x*0.22f,0,s}),g=Figure3D.unit(new float[]{-x*0.35f,0,s});
			int e0=-1,f0=-1,c0=-1,h0=-1;
			for(int i=0;i<ys.length;i++){
				float y=ys[i]*l,w=ws[i]*l,t=l*0.0055f*(i==ys.length-1?0:1),full=i>=3?0.05f:0.34f;
				int e=b.vertex(x*w,y,0,n[0],n[1],n[2],x,ys[i]),f=b.vertex(x*w*full,y,s*t,n[0],n[1],n[2],x*full,ys[i]);
				int hh=b.vertex(x*w*full,y,s*t,g[0],g[1],g[2],x*full,ys[i]),c=b.vertex(0,y,s*t*(i>=3?1:0.5f),g[0],g[1],g[2],0,ys[i]);
				if(i>0){ b.quad(e0,e,f,f0,n[0],n[1],n[2]); b.quad(h0,hh,c,c0,0,0,s); }
				e0=e; f0=f; c0=c; h0=hh;
			}
		}
		k.slot(1).bent(10,new float[]{-l*0.115f,l*0.222f,0,l*0.011f},new float[]{-l*0.06f,l*0.205f,0,l*0.0125f},new float[]{0,l*0.200f,0,l*0.016f},new float[]{l*0.06f,l*0.205f,0,l*0.0125f},new float[]{l*0.115f,l*0.222f,0,l*0.011f});
		for(int x=-1;x<=1;x+=2)k.ball(x*l*0.118f,l*0.224f,0,l*0.0155f,1,1,1,12);
		k.turn(0,0,0,16,0,-l*0.031f,l*0.012f,-l*0.029f,l*0.027f,-l*0.014f,l*0.030f,0,l*0.027f,l*0.012f,l*0.016f,l*0.024f,l*0.014f,l*0.030f);
		float[] grip=new float[2*27];
		for(int i=0;i<27;i++){ float t=(float)i/26; grip[i*2]=l*((i&1)==0?0.0145f:0.0165f)*(1+0.14f*sin(Math.PI*t)); grip[i*2+1]=l*(0.024f+0.164f*t); }
		k.slot(2).turn(0,0,0,14,grip);
		return made(k,"metal/brass","fabric/leather");
	}
	static Presets3D.Made staff(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		float[][] at=new float[13][];
		for(int i=0;i<at.length;i++){ float t=(float)i/(at.length-1),w=0.010f*sin(t*9)*(1-t*0.5f); at[i]=new float[]{w,h*0.97f*t,0.008f*sin(t*7+1),0.019f+0.006f*t+0.0025f*sin(t*31)}; }
		k.bent(10,at);
		// four roots grown round the gem
		for(int i=0;i<4;i++){
			double a=PI2*i/4+0.4f; float s=sin(a),c=cos(a);
			k.bent(7,new float[]{s*0.012f,h*0.95f,c*0.012f,0.012f},new float[]{s*0.052f,h+0.005f,c*0.052f,0.011f},new float[]{s*0.066f,h+0.055f,c*0.066f,0.009f},new float[]{s*0.048f,h+0.105f,c*0.048f,0.006f},new float[]{s*0.030f,h+0.125f,c*0.030f,0.002f});
		}
		k.slot(1).mesh(Shapes3D.gem(0.05f,0.08f,8),new float[]{0,h+0.05f,0},Math3D.quatAxisAngle(1,0,0,180),ONE);
		return made(k,"glow/blue");
	}
	static Presets3D.Made candle(Recipe3D r){
		float h=r.number("height"),q=0.012f+h*0.05f;
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		k.turn(0,0,0,28,0,0,q*0.98f,0,q,h*0.01f,q,h*0.955f,q*1.02f,h*0.98f,q*0.95f,h,q*0.80f,h*0.995f,q*0.45f,h*0.965f,0,h*0.96f);
		for(int i=0;i<6;i++){ // drops run down
			double a=PI2*i/6+rng.range(-0.3f,0.3f); float len=h*rng.range(0.08f,0.38f),d=q*rng.range(0.13f,0.2f),s=sin(a)*q*0.97f,c=cos(a)*q*0.97f;
			k.bent(7,new float[]{s,h*0.985f,c,d*0.7f},new float[]{s,h*0.985f-len*0.5f,c,d*0.75f},new float[]{s,h*0.985f-len*0.9f,c,d*1.15f},new float[]{s,h*0.985f-len-d,c,d*0.3f});
		}
		k.slot(1).turn(0,h+0.006f,0,14,0,0,0.0045f,0.003f,0.0075f,0.010f,0.0068f,0.018f,0.0035f,0.028f,0.0012f,0.036f,0,0.041f);
		k.slot(2).bent(6,new float[]{0,h*0.955f,0,0.0012f},new float[]{0.0005f,h+0.004f,0,0.0011f},new float[]{0.002f,h+0.012f,0,0.0009f});
		Presets3D.Made m=made(k,"glow/warm","plastic/black");
		m.light("light",null,new float[]{0,h+0.05f,0},r.number("brightness"),0xFFC070);
		return m;
	}
	static Presets3D.Made mailbox(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		float top=h*0.85f;
		k.turn(0,0,0,36,0,0,0.215f,0,0.22f,0.01f,0.22f,h*0.09f,0.205f,h*0.105f,0.20f,h*0.12f,0.20f,top,0.225f,top+0.005f,0.235f,top+0.015f,0.235f,top+0.045f,0.225f,top+0.055f,0.21f,top+0.07f,0.17f,top+0.11f,0.10f,top+0.14f,0.03f,top+0.15f,0.025f,top+0.17f,0,top+0.175f);
		k.mesh(Shapes3D.roundedBox(0.25f,0.075f,0.06f,0.02f,2),new float[]{0,h*0.72f,0.185f},Math3D.quatIdentity(),ONE); // the hood of the slot
		k.slot(1).box(0,h*0.70f+0.004f,0.205f,0.2f,0.025f,0.03f);
		k.slot(2).box(0,h*0.50f,0.197f,0.13f,0.13f,0.012f); // the notice with the times
		k.slot(1).box(0,h*0.36f,0.199f,0.16f,0.006f,0.006f).box(0,h*0.17f,0.199f,0.16f,0.006f,0.006f).ball(0.05f,h*0.27f,0.198f,0.010f,1,1,1,8);
		return made(k,"plastic/black","paper");
	}
	static Presets3D.Made hydrant(Recipe3D r){
		Kit3D k=new Kit3D();
		k.turn(0,0,0,28,0,0,0.15f,0,0.155f,0.01f,0.155f,0.045f,0.145f,0.055f,0.115f,0.06f,0.105f,0.08f,0.10f,0.12f,0.098f,0.46f,0.105f,0.50f,0.13f,0.51f,0.135f,0.52f,0.135f,0.55f,0.125f,0.56f,0.115f,0.57f,0.11f,0.60f,0.09f,0.65f,0.055f,0.685f,0.035f,0.69f,0.035f,0.72f,0,0.725f);
		for(int i=0;i<6;i++){ double a=PI2*i/6; k.cylinder(sin(a)*0.134f,0.055f,cos(a)*0.134f,0.012f,0.012f,6).cylinder(sin(a)*0.122f,0.56f,cos(a)*0.122f,0.010f,0.012f,6); }
		float[][] way={{1,0},{-1,0},{0,1}};
		for(int i=0;i<3;i++){
			float q=i<2?0.042f:0.056f,o=0.09f;
			k.mesh(Kit3D.turned(20,q*0.85f,0,q*0.85f,0.045f,q*1.25f,0.05f,q*1.25f,0.065f,q,0.068f,q,0.085f,q*0.8f,0.095f,q*0.35f,0.098f,q*0.35f,0.115f,0,0.116f),new float[]{way[i][0]*o,0.4f,way[i][1]*o},Kit3D.fromY(way[i][0],0,way[i][1]),ONE);
		}
		return made(k);
	}
	static Presets3D.Made trashcan(Recipe3D r){
		Kit3D k=new Kit3D();
		k.turn(0,0,0,32,0,0,0.235f,0,0.24f,0.01f,0.24f,0.05f,0.25f,0.06f,0.255f,0.79f,0.262f,0.80f);
		for(int i=0;i<16;i++){ double a=PI2*i/16; k.box(sin(a)*0.255f,0.42f,cos(a)*0.255f,0.022f,0.64f,0.016f,(float)Math.toDegrees(a)); }
		k.slot(1).turn(0,0.80f,0,32,0.262f,0,0.275f,0.005f,0.278f,0.035f,0.27f,0.05f,0.24f,0.085f,0.16f,0.115f,0.05f,0.125f,0,0.126f);
		k.box(0,0.865f,0.215f,0.20f,0.075f,0.06f);
		return made(k,"plastic/black");
	}
	static Presets3D.Made temple(Recipe3D r){
		int tiers=r.integer("tiers"); float s=r.number("size"),th=r.number("tierheight");
		Kit3D k=new Kit3D(); k.b.uvMetres=2;
		k.slot(2).block(0,0,0,s*1.42f,0.3f,s*1.42f).block(0,0.3f,0,s*1.28f,0.3f,s*1.28f);
		for(int i=0;i<3;i++)k.block(0,0,s*(0.71f)+0.15f*(3-i),s*0.34f,0.15f*(i+1),0.32f);
		float y=0.6f;
		for(int i=0;i<tiers;i++){
			float w=s*(1-0.12f*i),wall=th*0.62f,p=Math.max(0.10f,s*0.022f);
			k.slot(4).block(0,y,0,w*0.80f,wall,w*0.80f); // plaster between the posts
			k.slot(0);
			for(int side=0;side<4;side++){
				float c=side==0?1:side==2?-1:0,q=side==1?1:side==3?-1:0; // the way it faces: (q, c)
				for(int j=0;j<=4;j++){ float u=(j/4f-0.5f)*w*0.80f; k.block(q*w*0.40f+c*u,y,c*w*0.40f+q*u,p*1.6f,wall,p*1.6f); }
				for(float f:new float[]{0.03f,0.62f,0.94f})k.box(q*w*0.405f,y+wall*f,c*w*0.405f,Math.abs(c)*w*0.84f+Math.abs(q)*p,p,Math.abs(q)*w*0.84f+Math.abs(c)*p);
				// a door in the middle, windows beside it
				float dw=w*0.17f;
				k.box(q*w*0.402f,y+wall*0.31f,c*w*0.402f,Math.abs(c)*dw+Math.abs(q)*0.06f,wall*0.6f,Math.abs(q)*dw+Math.abs(c)*0.06f);
				// a railing round the upper floors
				if(i>0){
					float e=w*0.50f;
					k.box(q*e,y+th*0.16f,c*e,Math.abs(c)*e*2+p*0.6f,p*0.6f,Math.abs(q)*e*2+p*0.6f);
					for(int j=0;j<8;j++){ float u=(j/8f-0.5f)*e*2; k.block(q*e+c*u,y,c*e+q*u,p*0.6f,th*0.16f,p*0.6f); }
				}
			}
			if(i>0)k.block(0,y-0.02f,0,w*1.03f,0.08f,w*1.03f);
			y+=wall;
			roof(k,y,w*0.42f,w*0.68f,i==tiers-1?0:w*0.36f,th*(i==tiers-1?0.75f:0.42f));
			y+=th*0.38f;
		}
		float t=y+th*0.33f;
		k.slot(3).turn(0,t,0,14,0.02f*s,0,0.045f*s,0.02f*s,0.045f*s,0.04f*s,0.018f*s,0.055f*s,0.012f*s,0.08f*s,0.009f*s,th*1.0f,0,th*1.2f);
		for(int i=0;i<6;i++)k.turn(0,t+0.10f*s+i*th*0.10f,0,14,0.010f*s,0,0.030f*s*(1-0.08f*i),0.004f*s,0.030f*s*(1-0.08f*i),0.010f*s,0.010f*s,0.014f*s);
		return made(k,"roof/slate","stone/concrete","metal/gold","interior/plaster");
	}
	/** a tiled roof on four sides, sagging, its corners turned up: from `out` at the eaves in to `in` at the top; boards under it */
	private static void roof(Kit3D k,float y,float wall,float out,float in,float high){
		int n=8,m=12; MeshBuilder3D b=k.b;
		for(int side=0;side<4;side++){
			float c=side==0?1:side==2?-1:0,q=side==1?1:side==3?-1:0;
			int[][] g=new int[n+1][m+1],u=new int[2][m+1];
			for(int i=0;i<=n;i++)for(int j=0;j<=m;j++){
				float t=(float)i/n,v=(float)j/m*2-1,e=out+(in-out)*t;
				float yy=y+high*(float)Math.pow(t,1.45f)+out*0.13f*(float)Math.pow(Math.abs(v),4)*(1-t)*(1-t)-high*0.10f;
				float x=q*e+c*e*v,z=c*e-q*e*v;
				g[i][j]=b.vertex(x,yy,z,q*0.45f,0.9f,c*0.45f,(e*v)/2,t*out/2);
				if(i==0)u[0][j]=b.vertex(x,yy-0.10f,z,q,0,c,e*v/2,0);
			}
			k.slot(1);
			for(int i=0;i<n;i++)for(int j=0;j<m;j++)b.quad(g[i][j],g[i][j+1],g[i+1][j+1],g[i+1][j],q*0.4f,1,c*0.4f);
			k.slot(0);
			for(int j=0;j<=m;j++){
				float[] a=b.position(u[0][j]); float v=(float)j/m*2-1;
				int top=b.vertex(b.position(g[0][j])[0],b.position(g[0][j])[1],b.position(g[0][j])[2],q,0,c,0,0),low=b.vertex(a[0],a[1],a[2],q,0,c,0,0.1f),d=b.vertex(a[0],a[1],a[2],0,-1,0,v,0);
				u[1][j]=b.vertex(q*wall+c*wall*v,y-0.02f,c*wall-q*wall*v,0,-1,0,v,1);
				if(j>0){ b.quad(top-4,top,low,low-4,q,0,c); b.quad(d-4,d,u[1][j],u[1][j-1],0,-1,0); }
			}
			// a ridge down to the corner
			k.slot(1);
			float[][] r=new float[n+1][];
			for(int i=0;i<=n;i++){ float[] p=b.position(g[i][m]); r[i]=new float[]{p[0],p[1]+out*0.006f,p[2],out*0.022f}; }
			k.bent(6,r);
		}
	}
}
