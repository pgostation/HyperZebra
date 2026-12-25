/**
 * Vehicles, their version 2 (3D-MODELER-SPEC-ja.md §19): the bodies are carved from their side outline and their width
 * ({@link Shell}, on Sculpt3D's nets), the glass, the lamps and the wheel arches cut exactly along lines on them, and the
 * seams of doors laid on the skin. The parts' keys (wheel-1 ..., propeller, rotor, mast, car-1 ...), their spinning axes and
 * the first material slots are version 1's (Build3D, which still makes recipes saved as @1).
 */
final class Vehicle3D {
	private Vehicle3D(){}
	private static final float[] ONE={1,1,1},NONE={0,0,0};
	private static final float PI2=(float)(Math.PI*2);
	private static float sin(double a){ return (float)Math.sin(a); }
	private static float cos(double a){ return (float)Math.cos(a); }
	private static float mix(float a,float b,float t){ return a+(b-a)*t; }
	private static float clamp(float t){ return Math.max(0,Math.min(1,t)); }
	private static float ease(float a,float b,float t){ t=clamp((t-a)/(b-a)); return t*t*(3-2*t); }
	private static String paint(Recipe3D r){ return "paint/"+r.text("color"); }
	private static Presets3D.Made made(Kit3D k,String... looks){
		Presets3D.Made m=new Presets3D.Made(k.mesh());
		for(String l:looks)m.slotLooks.add(l);
		return m;
	}

	// ================================================================== a body from its side and its width

	interface Width { float at(float y,float z); }
	/** the distance to an outline of z,y points (below 0 inside) */
	static float outline(float[] p,float z,float y){
		float best=1e9f; boolean in=false; int n=p.length/2;
		for(int i=0,j=n-1;i<n;j=i++){
			float ax=p[j*2],ay=p[j*2+1],bx=p[i*2],by=p[i*2+1],dx=bx-ax,dy=by-ay;
			float t=clamp(((z-ax)*dx+(y-ay)*dy)/Math.max(1e-9f,dx*dx+dy*dy)),ex=z-ax-dx*t,ey=y-ay-dy*t;
			best=Math.min(best,ex*ex+ey*ey);
			if((ay>y)!=(by>y)&&z<(bx-ax)*(y-ay)/(by-ay)+ax)in=!in;
		}
		float d=(float)Math.sqrt(best);
		return in?-d:d;
	}
	/** An outline with its corners rounded: each corner point is cut twice (Chaikin) */
	private static float[] rounded(float[] p,int times){
		for(int k=0;k<times;k++){
			int n=p.length/2; float[] q=new float[n*4];
			for(int i=0;i<n;i++){
				int j=(i+1)%n;
				q[i*4]=mix(p[i*2],p[j*2],0.22f); q[i*4+1]=mix(p[i*2+1],p[j*2+1],0.22f);
				q[i*4+2]=mix(p[i*2],p[j*2],0.78f); q[i*4+3]=mix(p[i*2+1],p[j*2+1],0.78f);
			}
			p=q;
		}
		return p;
	}
	/** A body: what is inside the side outline and not wider than the width, the edge between them rounded by `round` */
	private static final class Shell {
		final float[] side; final Width half; final float round,cell; final Sculpt3D.Field field; Sculpt3D.Surface skin;
		Shell(float[] side,Width half,float round,float cell){
			this.side=side; this.half=half; this.round=round; this.cell=cell;
			field=(x,y,z)->{
				float a=outline(side,z,y)+round,b=Math.abs(x)-half.at(y,z)+round;
				float o=(float)Math.sqrt(Math.max(a,0)*Math.max(a,0)+Math.max(b,0)*Math.max(b,0));
				return Math.min(Math.max(a,b),0)+o-round;
			};
			float z0=1e9f,z1=-1e9f,y0=1e9f,y1=-1e9f,w=0;
			for(int i=0;i<side.length;i+=2){ z0=Math.min(z0,side[i]); z1=Math.max(z1,side[i]); y0=Math.min(y0,side[i+1]); y1=Math.max(y1,side[i+1]); }
			for(int i=0;i<=20;i++)for(int j=0;j<=8;j++)w=Math.max(w,half.at(mix(y0,y1,j/8f),mix(z0,z1,i/20f)));
			float e=cell*2;
			skin=Sculpt3D.net(field,new float[]{-w-e,y0-e,z0-e},new float[]{w+e,y1+e,z1+e},cell).even(2);
		}
		/** paints what is inside g (below 0) and still in slot 0 */
		Shell paint(int slot,Sculpt3D.Field g){ skin.cut((x,y,z)->-g.at(x,y,z),false,0,slot); return this; }
		/** a wheel arch: the sides are open round z0,y0; a dark well is put inside */
		Shell arch(Kit3D k,int dark,float z0,float y0,float r,float inside){
			skin.cut((x,y,z)->Math.min(r-(float)Math.hypot(z-z0,y-y0),Math.abs(x)-inside),true,-1,0);
			int was=k.b.slot; k.b.slot=dark; MeshBuilder3D b=k.b;
			int n=20;
			for(int s=-1;s<=1;s+=2){
				int m=b.vertex(s*inside,y0,z0,s,0,0,0,0),a0=-1,b0=-1,c0=-1;
				for(int i=0;i<=n;i++){
					double a=PI2*i/n; float dz=cos(a),dy=sin(a),y=y0+dy*r,z=z0+dz*r;
					float out=half.at(y,z)-round*0.35f;
					int p=b.vertex(s*inside,y,z,0,-dy,-dz,0,0),q=b.vertex(s*Math.max(inside,out),y,z,0,-dy,-dz,1,0),c=b.vertex(s*inside,y,z,s,0,0,0,0);
					if(i>0){ double t=PI2*(i-0.5)/n; b.quad(a0,b0,q,p,0,-sin(t),-cos(t)); b.triangleFacing(m,c0,c,s,0,0); }
					a0=p; b0=q; c0=c;
				}
			}
			k.b.slot=was;
			return this;
		}
		/** the skin's x at a place seen from the side */
		float reach(float y,float z){
			float lo=0,hi=half.at(y,z)+cell;
			if(field.at(0,y,z)>0)return 0;
			for(int i=0;i<18;i++){ float m=(lo+hi)/2; if(field.at(m,y,z)<0)lo=m; else hi=m; }
			return lo;
		}
		/** a seam: a thin line laid on both sides of the body through z,y points */
		void seam(Kit3D k,int slot,float wide,float... zy){
			int was=k.b.slot; k.b.slot=slot; MeshBuilder3D b=k.b;
			for(int s=-1;s<=1;s+=2)for(int i=0;i+3<zy.length;i+=2){
				float dz=zy[i+2]-zy[i],dy=zy[i+3]-zy[i+1],l=(float)Math.hypot(dz,dy),nz=-dy/l*wide/2,ny=dz/l*wide/2;
				int n=Math.max(1,Math.round(l/(cell*1.2f))),p0=-1,p1=-1;
				for(int j=0;j<=n;j++){
					float t=(float)j/n,z=zy[i]+dz*t,y=zy[i+1]+dy*t;
					float[] g=Sculpt3D.slope(field,reach(y,z),y,z,cell*0.3f);
					int q0=b.vertex(s*(reach(y+ny,z+nz)+wide*0.30f),y+ny,z+nz,s*g[0],g[1],g[2],0,t),q1=b.vertex(s*(reach(y-ny,z-nz)+wide*0.30f),y-ny,z-nz,s*g[0],g[1],g[2],1,t);
					if(j>0)b.quad(p0,p1,q1,q0,s,0,0);
					p0=q0; p1=q1;
				}
			}
			k.b.slot=was;
		}
		/** the skin with its slots into the kit */
		void into(Kit3D k){
			Sculpt3D.Surface s=skin; int was=k.b.slot,max=0;
			for(int t=0;t<s.tc;t++)max=Math.max(max,s.slot[t]);
			for(int q=0;q<=max;q++){
				int[] map=new int[s.vc]; k.b.slot=q;
				for(int t=0;t<s.tc;t++)if(s.slot[t]==q){
					int[] v=new int[3];
					for(int i=0;i<3;i++){
						int a=s.tri[t*3+i];
						if(map[a]==0){
							float x=s.p[a*3],y=s.p[a*3+1],z=s.p[a*3+2]; float[] n=Figure3D.unit(Sculpt3D.slope(field,x,y,z,cell*0.25f));
							map[a]=k.b.vertex(x,y,z,n[0],n[1],n[2],z*0.5f,y*0.5f)+1;
						}
						v[i]=map[a]-1;
					}
					k.b.triangle(v[0],v[1],v[2]);
				}
			}
			k.b.slot=was;
		}
	}
	/** inside a box (below 0), its corners rounded */
	private static float box(float a,float b,float ha,float hb,float r){
		float x=Math.abs(a)-ha+r,y=Math.abs(b)-hb+r;
		return (float)Math.hypot(Math.max(x,0),Math.max(y,0))+Math.min(Math.max(x,y),0)-r;
	}

	// ================================================================== wheels

	/** a wheel lying along X: tyre (slot 1: rubber), rim and spokes (slot 2: metal), dark behind the spokes (slot 1) */
	private static Render3DScene.Mesh wheel(float r,float w,int spokes){
		Kit3D k=new Kit3D();
		float h=w/2; float[] side=Math3D.quatAxisAngle(0,0,1,90);
		k.mesh(Kit3D.turned(28,r*0.64f,-h*0.80f,r*0.72f,-h*0.97f,r*0.86f,-h,r*0.965f,-h*0.80f,r,-h*0.40f,r,h*0.40f,r*0.965f,h*0.80f,r*0.86f,h,r*0.72f,h*0.97f,r*0.64f,h*0.80f),NONE,side,ONE);
		k.mesh(Kit3D.turned(20,0,-h*0.42f,r*0.62f,-h*0.42f,r*0.62f,h*0.42f,0,h*0.42f),NONE,side,ONE);
		k.slot(1);
		for(int s=-1;s<=1;s+=2){
			float[] t=Math3D.quatAxisAngle(0,0,1,s*-90);
			k.mesh(Kit3D.turned(24,r*0.56f,h*0.40f,r*0.61f,h*0.90f,r*0.655f,h*0.90f,r*0.66f,h*0.78f),NONE,t,ONE);
			k.mesh(Kit3D.turned(12,r*0.17f,h*0.44f,r*0.16f,h*0.72f,0,h*0.83f),NONE,t,ONE);
			for(int i=0;i<spokes;i++){
				double a=PI2*i/spokes;
				float[] turn=Math3D.quatAxisAngle(1,0,0,(float)Math.toDegrees(a));
				k.mesh(Primitives3D.box(h*0.12f,r*0.235f,r*(spokes>6?0.045f:0.075f)),new float[]{s*h*0.60f,cos(a)*r*0.36f,sin(a)*r*0.36f},turn,ONE);
			}
		}
		return k.mesh();
	}
	private static void wheels(Presets3D.Made m,float[][] at,float radius,float width,int spokes){
		String[] names={"Front Left Wheel","Front Right Wheel","Back Left Wheel","Back Right Wheel"};
		Render3DScene.Mesh wm=wheel(radius,width,spokes);
		for(int i=0;i<at.length;i++){
			Presets3D.Part p=new Presets3D.Part("wheel-"+(i+1),i<4?names[i]:"Wheel",i<4?0:i+1,null,at[i],new float[]{0,0,0},wm,"rubber",false);
			p.slotLooks.add("metal/silver");
			p.spinAxis='x';
			m.parts.add(p);
		}
	}
	/** a mirror on each side: an arm and its housing */
	private static void mirrors(Kit3D k,float x,float y,float z,float s,int slot){
		k.slot(slot);
		for(int i=-1;i<=1;i+=2)k.rod(new float[]{i*(x-0.05f*s),y-0.05f*s,z},new float[]{i*(x+0.09f*s),y,z},0.015f*s,6).ball(i*(x+0.13f*s),y+0.02f*s,z,0.085f*s,1.05f,0.72f,0.62f,12);
	}

	// ================================================================== cars

	static Presets3D.Made car(Recipe3D r){
		String kind=r.text("body");
		float l=r.number("length"),w=l*0.405f,wr=l*0.074f,u=l/4.4f;
		// the side as parts of the length: z from -0.5 (tail) to 0.5 (nose), heights over the ground
		float g=0.044f,belt,roof; float[] p; float a0,a1,b1,b0; // the windscreen's foot and top, the back window's top and foot
		float hood,nose=0.128f,deck,tail;
		switch(kind){
			case "hatchback": belt=0.200f; roof=0.325f; hood=0.182f; a0=0.225f; a1=0.075f; b1=-0.355f; b0=-0.470f; deck=0.215f; tail=-0.495f; break;
			case "wagon": belt=0.198f; roof=0.320f; hood=0.178f; a0=0.205f; a1=0.065f; b1=-0.415f; b0=-0.480f; deck=0.210f; tail=-0.498f; break;
			case "suv": g=0.062f; belt=0.235f; roof=0.390f; hood=0.222f; nose=0.150f; a0=0.200f; a1=0.085f; b1=-0.430f; b0=-0.482f; deck=0.245f; tail=-0.498f; break;
			case "pickup": g=0.062f; belt=0.225f; roof=0.360f; hood=0.212f; nose=0.150f; a0=0.205f; a1=0.095f; b1=-0.085f; b0=-0.115f; deck=0.215f; tail=-0.498f; break;
			case "sports": g=0.030f; belt=0.186f; roof=0.274f; hood=0.178f; nose=0.104f; a0=0.170f; a1=-0.010f; b1=-0.160f; b0=-0.390f; deck=0.190f; tail=-0.490f; break;
			default: belt=0.196f; roof=0.315f; hood=0.178f; a0=0.205f; a1=0.060f; b1=-0.195f; b0=-0.335f; deck=0.202f;
			tail=-0.490f;
		}
		boolean pickup=kind.equals("pickup");
		p=new float[]{-0.480f,g+0.012f, tail,g+0.055f, tail-0.004f,deck-0.045f, tail+0.012f,deck-0.006f, b0,pickup?deck:mix(deck,belt+0.012f,0.6f), b1,roof-0.008f, mix(b1,a1,0.45f),roof+0.006f, a1,roof-0.002f, a0,hood+0.012f, mix(a0,0.46f,0.6f),hood-0.008f, 0.466f,nose+0.034f, 0.499f,nose-0.012f, 0.500f,g+0.030f, 0.470f,g+0.002f, 0.36f,g-0.004f, -0.36f,g-0.004f};
		for(int i=0;i<p.length;i++)p[i]*=l;
		float[] side=rounded(p,2);
		float B=belt*l,R=roof*l,half=w/2;
		Width width=(y,z)->{
			float t=z/l,ends=1-0.13f*(float)Math.pow(clamp((Math.abs(t)-0.26f)/0.24f),2.2f);
			float up=y>B?(y-B)/(R-B):0,low=y<B*0.55f?(B*0.55f-y)/(B*0.55f):0;
			float waist=-0.012f*(float)Math.exp(-Math.pow((y-B*0.80f)/(B*0.10f),2)); // a crease under the windows
			float flare=0.016f*(float)Math.exp(-Math.pow((Math.abs(t)-0.315f)/0.075f,2))*(1-clamp(up*3));
			return half*(ends*(1-0.075f*low*low+waist+flare)-0.24f*(float)Math.pow(clamp(up),1.05f)-(up>0?0.035f*clamp(up*8):0));
		};
		Shell s=new Shell(side,width,0.13f*u,l*0.0160f);
		Kit3D k=new Kit3D();
		float wz=l*0.315f,ar=wr*1.16f,in=half-wr*1.05f;
		s.arch(k,4,wz,wr,ar,in).arch(k,4,-wz,wr,ar,in);
		// the glass: the sides between the pillars, the windscreen and the back window between their edges
		float y0=B+0.012f*l,y1=R-0.022f*l,rim=0.017f*l;
		float fs=(a0-a1)*l/((roof-hood-0.012f)*l),bs=(b1-b0)*l/((roof-belt)*l); // how far the screens lean, along z a height
		float A0=a0*l,B0=b0*l,H=hood*l+0.012f*l;
		Sculpt3D.Field sides=(x,y,z)->{
			float d=Math.max(y0-y,y-y1);
			d=Math.max(d,(z-(A0-(y-H)*fs)+0.040f*l)/(float)Math.sqrt(1+fs*fs));
			d=Math.max(d,((B0+(y-B)*bs)-z+(pickup?0.030f:0.034f)*l)/(float)Math.sqrt(1+bs*bs));
			// (the posts between the doors)
			for(float q:posts(kind))d=Math.max(d,0.0085f*l-Math.abs(z-q*l+(y-B)*0.12f));
			return Math.max(d,width.at(y,z)-0.055f*u-Math.abs(x));
		};
		Sculpt3D.Field screens=(x,y,z)->{
			float edge=Math.abs(x)-(width.at(y,z)-0.052f*l);
			float front=Math.max(Math.max(y0+0.002f*l-y,y-y1-0.006f*l),(A0-(y-H)*fs)-0.030f*l-z);
			float back=Math.max(Math.max((pickup?y0:B+0.022f*l)-y,y-y1-0.004f*l),z-(B0+(y-B)*bs)-0.030f*l);
			return Math.max(edge,Math.min(front,back));
		};
		s.paint(1,sides); s.paint(1,screens);
		// lamps, the grille and the lower intake, the number plates
		float ly=(nose+0.012f)*l,sill=g*l,ty=mix(g,deck,0.72f)*l;
		s.paint(2,(x,y,z)->z<0.3f*l?1:box(Math.abs(x)-half*0.66f,y-ly-(Math.abs(x)-half*0.66f)*0.10f,half*0.19f,0.0125f*l,0.010f*l));
		s.paint(3,(x,y,z)->z>-0.42f*l?1:box(Math.abs(x)-half*0.70f,y-ty,half*0.20f,0.0145f*l,0.008f*l));
		s.paint(4,(x,y,z)->z<0.3f*l?1:Math.min(box(x,y-ly+0.002f*l,half*0.38f,0.0125f*l,0.006f*l),box(x,y-sill-0.022f*l,half*0.62f,0.010f*l,0.008f*l)));
		s.paint(4,(x,y,z)->y-sill-0.007f*l); // the sills and the floor
		s.into(k);
		float lineW=0.0022f*l;
		float d0=0.150f*l,low=(g+0.022f)*l;
		float[] ps=posts(kind);
		s.seam(k,4,lineW,A0-0.045f*l,B-0.004f*l,d0,B*0.72f,d0,low+0.010f*l,d0-0.012f*l,low,ps[0]*l,low);
		s.seam(k,4,lineW,ps[0]*l,B+0.008f*l,ps[0]*l,low);
		if(ps.length>1&&!pickup)s.seam(k,4,lineW,ps[0]*l,low,-0.195f*l,low,-0.225f*l,B*0.62f,ps[1]*l-0.01f*l,B*0.86f,ps[1]*l-0.008f*l,B+0.006f*l);
		// inside, seen through the glass: a dark floor under the windows (it hides the wheel arches), seats, the wheel
		float i0=(pickup?b0+0.02f:Math.max(b0,b1-0.06f))*l,i1=(a0-0.035f)*l,iy=B-0.004f*l;
		k.slot(4).box(0,iy,(i0+i1)/2,half*1.52f,0.004f*l,i1-i0);
		for(int row=0;row<(pickup||kind.equals("sports")?1:2);row++)for(int x=-1;x<=1;x+=2)k.mesh(Shapes3D.roundedBox(w*0.27f,(R-B)*0.62f,0.035f*l,0.012f*l,2),new float[]{x*w*0.20f,B+(R-B)*0.28f,(ps[0]+0.005f-0.175f*row)*l},Math3D.quatAxisAngle(1,0,0,-10),ONE);
		k.mesh(Shapes3D.torus(0.036f*l,0.007f*l,18,6),new float[]{-w*0.20f,B+0.016f*l,(a0-0.105f)*l},Math3D.quatAxisAngle(1,0,0,65),ONE);
		// handles
		k.slot(5);
		for(int i=0;i<(kind.equals("sports")||pickup?1:2);i++)for(int x=-1;x<=1;x+=2){ float z=(i==0?ps[0]+0.030f:ps[1]+0.022f)*l,y=B*0.875f; k.box(x*(s.reach(y,z)+0.004f*l),y,z,0.006f*l,0.006f*l,0.036f*l); }
		k.slot(0);
		mirrors(k,s.reach(B+0.004f*l,A0-0.055f*l),B+0.018f*l,A0-0.050f*l,u,0);
		k.slot(6).box(0,(g+0.050f)*l,0.501f*l,0.075f*l,0.017f*l,0.004f*l).box(0,mix(g,deck,0.45f)*l,(tail-0.005f)*l,0.075f*l,0.017f*l,0.004f*l);
		k.slot(4).rod(new float[]{half*0.55f,(g+0.004f)*l,-0.44f*l},new float[]{half*0.55f,(g+0.004f)*l,-0.497f*l},0.007f*l,10);
		if(pickup){ // the bed: a dark floor with sides
			float z0=b0*l-0.012f*l,z1=tail*l+0.018f*l,yt=deck*l+0.004f*l,x=half*0.86f;
			k.slot(4).box(0,yt+0.001f*l,(z0+z1)/2,x*2,0.004f*l,z0-z1);
			k.slot(0);
			for(int i=-1;i<=1;i+=2)k.mesh(Shapes3D.roundedBox(0.030f*l,0.045f*l,z0-z1+0.025f*l,0.010f*l,2),new float[]{i*(x-0.006f*l),yt+0.016f*l,(z0+z1)/2},Math3D.quatIdentity(),ONE);
			k.mesh(Shapes3D.roundedBox(x*2,0.045f*l,0.024f*l,0.010f*l,2),new float[]{0,yt+0.016f*l,z1},Math3D.quatIdentity(),ONE);
		}
		if(kind.equals("sports")){ // a wing at the back
			k.slot(0).mesh(Shapes3D.roundedBox(w*0.80f,0.008f*l,0.040f*l,0.003f*l,2),new float[]{0,deck*l+0.036f*l,-0.455f*l},Math3D.quatAxisAngle(1,0,0,8),ONE);
			for(int i=-1;i<=1;i+=2)k.box(i*w*0.30f,deck*l+0.018f*l,-0.452f*l,0.007f*l,0.036f*l,0.022f*l);
		}
		if(kind.equals("wagon")||kind.equals("suv")){ // rails on the roof
			k.slot(5);
			for(int i=-1;i<=1;i+=2){ float x=w*0.31f,y=R+0.012f*l; k.bent(8,new float[]{i*x,R-0.006f*l,a1*l-0.03f*l,0.004f*l},new float[]{i*x,y,a1*l-0.06f*l,0.004f*l},new float[]{i*x,y,b1*l+0.06f*l,0.004f*l},new float[]{i*x,R-0.012f*l,b1*l+0.03f*l,0.004f*l}); }
		}
		Presets3D.Made m=made(k,"glass/tinted","light/headlight","light/tail","plastic/black","metal/chrome","paper");
		float wx=half-wr*0.40f;
		wheels(m,new float[][]{{-wx,wr,wz},{wx,wr,wz},{-wx,wr,-wz},{wx,wr,-wz}},wr,wr*0.66f,kind.equals("sports")?10:5);
		return m;
	}
	private static float[] posts(String kind){
		switch(kind){
			case "sports": return new float[]{-0.150f};
			case "pickup": return new float[]{-0.030f};
			case "hatchback": return new float[]{-0.080f,-0.270f};
			case "wagon": case "suv": return new float[]{-0.075f,-0.275f};
			default: return new float[]{-0.065f,-0.235f};
		}
	}

	// ================================================================== lorries, buses, trains

	static Presets3D.Made truck(Recipe3D r){
		float l=r.number("length"),w=Math.min(2.5f,l*0.33f),wr=Math.min(0.5f,l*0.066f),u=w/2.5f,cl=Math.min(2.0f*u+0.1f,l*0.30f),base=wr*0.95f,top=base+2.35f*u,front=l/2;
		Kit3D k=new Kit3D();
		float z0=front-cl;
		float[] p={z0,base*0.75f, z0,top-0.10f*u, z0+0.30f*u,top, front-0.62f*u,top, front-0.42f*u,top-0.14f*u, front-0.08f*u,base+1.05f*u, front,base+0.92f*u, front,base*0.62f, front-0.10f*u,base*0.55f};
		float half=w/2;
		Width width=(y,z)->half*(1-0.10f*clamp((y-base-1.0f*u)/(1.4f*u))-0.07f*(float)Math.pow(clamp((z-front+0.5f*u)/(0.5f*u)),2));
		Shell s=new Shell(rounded(p,2),width,0.12f*u,0.075f*u);
		float wz=front-cl*0.52f,ar=wr*1.18f,in=half-wr*0.95f;
		s.arch(k,3,wz,wr,ar,in);
		float gy=base+1.05f*u;
		s.paint(1,(x,y,z)->Math.max(Math.max(box(z-(front-cl*0.47f)+(y-gy)*0.10f,y-gy-0.46f*u,cl*0.29f,0.42f*u,0.08f*u),width.at(y,z)-0.10f*u-Math.abs(x)),z-(front-0.16f*u-(y-gy)*0.36f)+0.14f*u));
		s.paint(1,(x,y,z)->Math.max(box(x,y-gy-0.48f*u,half*0.80f,0.44f*u,0.10f*u),front-0.62f*u-z));
		s.paint(4,(x,y,z)->z<front-0.4f*u?1:box(Math.abs(x)-half*0.72f,y-base-0.34f*u,half*0.15f,0.10f*u,0.04f*u));
		s.paint(3,(x,y,z)->z<front-0.4f*u?1:Math.min(box(x,y-base-0.66f*u,half*0.62f,0.13f*u,0.04f*u),box(x,y-base-0.30f*u,half*0.46f,0.10f*u,0.04f*u)));
		s.paint(3,(x,y,z)->y-base*0.80f);
		s.into(k);
		k.slot(3).box(0,gy+0.01f*u,front-cl*0.52f,half*1.7f,0.03f*u,cl*0.80f);
		for(int x=-1;x<=1;x+=2)k.mesh(Shapes3D.roundedBox(0.55f*u,0.62f*u,0.14f*u,0.05f*u,2),new float[]{x*half*0.45f,gy+0.34f*u,front-cl*0.70f},Math3D.quatIdentity(),ONE);
		float dz0=wz+ar+0.02f*u,dz1=z0+0.12f*u;
		s.seam(k,3,0.014f*u,dz1,gy+0.92f*u,dz1,base*1.0f); s.seam(k,3,0.014f*u,Math.min(dz0,front-0.22f*u),gy-0.08f*u,Math.min(dz0,front-0.24f*u),base*1.0f);
		k.slot(5); for(int x=-1;x<=1;x+=2)k.box(x*(s.reach(gy-0.16f*u,z0+0.32f*u)+0.012f),gy-0.16f*u,z0+0.32f*u,0.02f*u,0.03f*u,0.16f*u);
		k.slot(3); for(int x=-1;x<=1;x+=2){ float mx=half+0.13f*u; k.bent(6,new float[]{x*half*0.93f,gy+0.80f*u,front-0.42f*u,0.014f*u},new float[]{x*mx,gy+0.84f*u,front-0.22f*u,0.014f*u},new float[]{x*mx,gy+0.22f*u,front-0.20f*u,0.014f*u}); k.mesh(Shapes3D.roundedBox(0.20f*u,0.42f*u,0.07f*u,0.03f*u,2),new float[]{x*mx,gy+0.50f*u,front-0.20f*u},Math3D.quatIdentity(),ONE); }
		k.box(0,base+0.02f*u,front+0.005f,w*0.97f,0.16f*u,0.06f*u); // the bumper
		// the frame and the cargo box with its ribs, doors at the back
		float bl=l-cl-0.18f*u,bz=-l/2+bl/2,by=base+0.45f*u,bh=2.45f*u;
		k.slot(3).box(-w*0.18f,base+0.25f*u,-cl*0.4f,0.09f*u,0.20f*u,l-cl*0.7f).box(w*0.18f,base+0.25f*u,-cl*0.4f,0.09f*u,0.20f*u,l-cl*0.7f).box(0,base+0.39f*u,bz,w*0.96f,0.10f*u,bl);
		k.slot(2).mesh(Shapes3D.roundedBox(w,bh,bl,0.05f*u,2),new float[]{0,by+bh/2,bz},Math3D.quatIdentity(),ONE);
		int ribs=Math.max(3,Math.round(bl/(0.55f*u)));
		for(int i=1;i<ribs;i++)for(int x=-1;x<=1;x+=2)k.box(x*(w/2+0.008f*u),by+bh/2,bz-bl/2+bl*i/ribs,0.022f*u,bh*0.93f,0.05f*u);
		k.slot(3).box(0,by+bh/2,-l/2-0.002f,0.014f*u,bh*0.94f,0.01f);
		k.slot(5);
		for(int x=-1;x<=1;x+=2){ k.rod(new float[]{x*w*0.13f,by+0.08f*u,-l/2-0.02f*u},new float[]{x*w*0.13f,by+bh-0.08f*u,-l/2-0.02f*u},0.016f*u,8).box(x*w*0.13f,by+bh*0.38f,-l/2-0.035f*u,0.20f*u,0.035f*u,0.02f*u); }
		k.slot(3).box(0,base+0.08f*u,-l/2+0.06f*u,w*0.92f,0.13f*u,0.07f*u);
		k.slot(6); for(int x=-1;x<=1;x+=2)k.box(x*w*0.38f,base+0.10f*u,-l/2+0.018f*u,0.30f*u,0.09f*u,0.03f*u);
		k.slot(5).mesh(Primitives3D.cylinder(0.24f*u,0.45f*u,18),new float[]{-w*0.32f,base+0.20f*u,front-cl-0.75f*u},Math3D.quatAxisAngle(1,0,0,90),ONE); // the tank
		k.slot(3); // side guards
		for(int x=-1;x<=1;x+=2)k.box(x*w*0.47f,base+0.12f*u,mix(front-cl-1.3f*u,-l/2+3.2f*wr+0.9f*u,0.5f),0.03f*u,0.12f*u,Math.max(0.1f,(front-cl-1.4f*u)-(-l/2+3.4f*wr+0.9f*u)));
		Presets3D.Made m=made(k,"glass/tinted","paint/silver","plastic/black","light/headlight","metal/chrome","light/tail");
		float wx=w/2-wr*0.36f,b1=-l/2+wr*1.75f,b2=b1+wr*2.25f;
		wheels(m,new float[][]{{-wx,wr,wz},{wx,wr,wz},{-wx,wr,b1},{wx,wr,b1},{-wx,wr,b2},{wx,wr,b2}},wr,wr*0.62f,8);
		return m;
	}
	static Presets3D.Made bus(Recipe3D r){
		float l=r.number("length"),w=2.5f,h=3,wr=0.5f,base=wr*0.6f,top=base+h,f=l/2,half=w/2;
		Kit3D k=new Kit3D();
		float[] p={-f+0.06f,base, -f,base+0.35f, -f,top-0.28f, -f+0.22f,top, f-0.42f,top, f-0.14f,top-0.22f, f,base+0.95f, f,base+0.12f, f-0.10f,base};
		Width width=(y,z)->half*(1-0.055f*(float)Math.pow(clamp((y-base-1.1f)/(h-1.1f)),1.6f)-0.07f*(float)Math.pow(clamp((Math.abs(z)-f+0.45f)/0.45f),2));
		Shell s=new Shell(rounded(p,2),width,0.21f,0.125f);
		float z1=f-2,z2=-f+2.5f,ar=wr*1.17f,in=half-0.5f;
		s.arch(k,2,z1,wr,ar,in).arch(k,2,z2,wr,ar,in);
		// the windows, evenly between the front door and the back; door panes on the left of the bus (its near side)
		float wy=base+1.72f,wh=0.50f,from=-f+0.45f,to=f-1.75f; int n=Math.max(2,Math.round((to-from)/1.45f)); float step=(to-from)/n;
		float door=f-1.08f;
		s.paint(1,(x,y,z)->{
			float zz=clamp((z-from)/(to-from)*0.99999f)*n; zz=(zz-(float)Math.floor(zz)-0.5f)*step;
			float a=z<from-0.05f||z>to+0.05f?0.2f:box(zz,y-wy,step*0.5f-0.075f,wh,0.10f);
			float b=x<0?box(z-door,y-wy,0.42f,wh,0.09f):box(z-door,y-base-1.17f,0.45f,1.07f,0.07f);
			return Math.max(Math.min(a,b),half*0.8f-Math.abs(x));
		});
		s.paint(1,(x,y,z)->z<f-0.5f?1:box(x,y-base-1.68f,half*0.84f,0.66f,0.16f));
		s.paint(1,(x,y,z)->z>-f+0.4f?1:box(x,y-base-2.0f,half*0.74f,0.38f,0.12f));
		s.paint(3,(x,y,z)->z<f-0.4f?1:box(Math.abs(x)-half*0.70f,y-base-0.52f,0.22f,0.095f,0.05f));
		s.paint(4,(x,y,z)->z>-f+0.4f?1:box(Math.abs(x)-half*0.78f,y-base-0.95f,0.10f,0.24f,0.04f));
		s.paint(2,(x,y,z)->z<f-0.4f?1:box(x,y-base-0.30f,half*0.45f,0.09f,0.04f));
		s.paint(2,(x,y,z)->z<f-0.4f?1:box(x,y-top+0.32f,half*0.62f,0.13f,0.05f)); // where it goes
		s.paint(2,(x,y,z)->y-base-0.05f);
		s.into(k);
		// inside: a floor under the windows that hides the wheel arches, seats in rows
		float iy=wy-wh-0.02f;
		k.slot(2).box(0,iy,(from-0.1f+to)/2,half*1.84f,0.03f,to-from+0.3f).box(0,base+0.12f,f-0.95f,half*1.84f,0.03f,1.5f).box(0,(base+iy)/2,to+0.1f,half*1.84f,iy-base,0.04f);
		for(float z=from+0.7f;z<to-0.3f;z+=0.95f)for(int x=-1;x<=1;x+=2)k.box(x*half*0.55f,iy+0.24f,z,0.85f,0.48f,0.10f);
		k.mesh(Shapes3D.torus(0.22f,0.03f,20,6),new float[]{-half*0.45f,iy+0.05f,f-0.55f},Math3D.quatAxisAngle(1,0,0,30),ONE);
		// the doors' middle bar, their seams, a band along the sides
		k.slot(2).box(s.reach(base+1.2f,door)+0.006f,base+1.17f,door,0.02f,2.14f,0.035f);
		s.seam(k,5,0.055f,from-0.1f,base+1.02f,to+0.02f,base+1.02f);
		for(int x=-1;x<=1;x+=2){ k.slot(2).bent(6,new float[]{x*half*0.80f,top-0.20f,f-0.25f,0.02f},new float[]{x*(half+0.10f),top-0.22f,f+0.14f,0.02f},new float[]{x*(half+0.12f),top-0.55f,f+0.16f,0.02f}); k.mesh(Shapes3D.roundedBox(0.20f,0.42f,0.08f,0.035f,2),new float[]{x*(half+0.12f),top-0.80f,f+0.16f},Math3D.quatIdentity(),ONE); }
		k.slot(0).mesh(Shapes3D.roundedBox(w*0.62f,0.20f,l*0.24f,0.08f,3),new float[]{0,top+0.05f,-l*0.12f},Math3D.quatIdentity(),ONE); // the cooler on the roof
				Presets3D.Made m=made(k,"glass/tinted","plastic/black","light/headlight","light/tail","paint/white");
		wheels(m,new float[][]{{-w/2+0.22f,wr,z1},{w/2-0.22f,wr,z1},{-w/2+0.22f,wr,z2},{w/2-0.22f,wr,z2}},wr,0.33f,8);
		return m;
	}
	static Presets3D.Made train(Recipe3D r){
		String kind=r.text("kind"); int cars=r.integer("cars");
		boolean bullet=kind.equals("bullet"),loco=kind.equals("locomotive");
		float cl=bullet?25:20,gap=0.8f;
		Presets3D.Made m=new Presets3D.Made(null);
		float total=cars*cl+(cars-1)*gap,z=total/2-cl/2;
		for(int c=0;c<cars;c++){
			Kit3D k=new Kit3D();
			if(loco&&c==0)engine(k,cl);
			else coach(k,cl,bullet,!loco&&c==0,!loco&&c==cars-1&&cars>1);
			Presets3D.Part p=new Presets3D.Part("car-"+(c+1),"Car",c+1,null,new float[]{0,0,z},NONE,k.mesh(),paint(r),false);
			for(String s:new String[]{"glass/tinted","plastic/black","light/headlight","light/tail","metal/silver",bullet?"paint/blue":"paint/"+(r.is("color","red")?"white":"red")})p.slotLooks.add(s);
			m.parts.add(p);
			z-=cl+gap;
		}
		return m;
	}
	/** a carriage: its cab at the front end (+Z), at the back end, or none */
	private static void coach(Kit3D k,float l,boolean bullet,boolean cabF,boolean cabB){
		float w=bullet?3.4f:2.9f,h=bullet?3.6f:3.7f,base=0.85f,f=l/2,half=w/2;
		// the side: flat ends, or a cab: a long low nose for the fast train
		java.util.ArrayList<Float> o=new java.util.ArrayList<>();
		float[] nose=bullet?new float[]{0,0.05f, 0.05f,0.45f, 0.9f,0.95f, 2.6f,1.45f, 4.4f,2.15f, 6.2f,2.62f, 8.0f,2.75f}:new float[]{0,0, 0,1.25f, 0.30f,2.50f, 0.75f,2.85f};
		float[] flat={0,0, 0,2.70f, 0.18f,h-base};
		float[] a=cabB?nose:flat,b=cabF?nose:flat;
		for(int i=0;i<a.length;i+=2){ o.add(-f+a[i]); o.add(base+a[i+1]); }
		for(int i=b.length-2;i>=0;i-=2){ o.add(f-b[i]); o.add(base+b[i+1]); }
		float[] p=new float[o.size()]; for(int i=0;i<p.length;i++)p[i]=o.get(i);
		Width width=(y,z)->{
			float e=1,up=clamp((y-base-1.9f)/(h-base-1.9f));
			for(int s=-1;s<=1;s+=2)if(s>0?cabF:cabB){ float d=f-z*s,len=bullet?7.5f:0.7f; if(d<len)e=bullet?0.12f+0.88f*(float)Math.sqrt(clamp(1-(float)Math.pow(1-Math.max(0,d)/len,2.2f))):1-0.10f*(float)Math.pow(1-Math.max(0,d)/len,2); }
			return half*e*(1-0.10f*up*up-(bullet?0.06f*(float)Math.pow(clamp((base+0.9f-y)/0.9f),2):0));
		};
		Shell s=new Shell(rounded(p,2),width,bullet?0.34f:0.20f,bullet?0.23f:0.20f);
		float wy=base+1.42f,wh=bullet?0.32f:0.45f;
		float zf=f-(cabF?(bullet?9.2f:1.9f):0.9f),zb=-f+(cabB?(bullet?9.2f:1.9f):0.9f);
		int doors=bullet?2:3; float[] dz=new float[doors];
		for(int i=0;i<doors;i++)dz[i]=bullet?(i==0?zf-0.35f:zb+0.35f):mix(zb+1.2f,zf-1.2f,i/(doors-1f));
		float dw=bullet?0.40f:0.62f,pitch=bullet?1.05f:1.55f;
		s.paint(1,(x,y,z)->{
			float d=1;
			for(int i=0;i+1<doors;i++){
				float hi=Math.max(dz[i],dz[i+1])-dw-0.25f,lo=Math.min(dz[i],dz[i+1])+dw+0.25f; if(z<lo-0.3f||z>hi+0.3f)continue;
				int n=Math.max(1,Math.round((hi-lo)/pitch)); float st=(hi-lo)/n,q=clamp((z-lo)/(hi-lo)*0.99999f)*n; q=(q-(float)Math.floor(q)-0.5f)*st;
				d=Math.min(d,box(q,y-wy,st*0.5f-(bullet?0.20f:0.07f),wh,0.12f));
			}
			for(float q:dz)d=Math.min(d,box(Math.abs(z-q)-(bullet?0:dw*0.5f),y-wy-0.02f,bullet?0.18f:dw*0.33f,wh*0.95f,0.07f));
			return Math.max(d,half*0.75f-Math.abs(x));
		});
		for(int e=-1;e<=1;e+=2)if(e>0?cabF:cabB){
			int q=e;
			if(bullet){
				s.paint(1,(x,y,z)->z*q<f-7.2f?1:Math.max(Math.max(base+1.58f-y,y-base-2.38f),Math.abs(x)-0.92f)); // the pilot's window
				s.paint(q>0?3:4,(x,y,z)->z*q<f-4f?1:box(Math.abs(x)-0.62f-0.10f*(f-z*q),y-base-0.92f-0.06f*(f-z*q),0.20f,0.13f,0.06f));
				s.paint(6,(x,y,z)->z*q<f-9f?1:Math.max(y-base-0.42f,-1));
			}else{
				s.paint(2,(x,y,z)->z*q<f-0.75f?1:box(x,y-wy-0.12f,half*0.86f,0.82f,0.18f));
				s.skin.cut((x,y,z)->z*q<f-0.75f?-1:-box(Math.abs(x)-half*0.44f,y-wy-0.10f,half*0.36f,0.55f,0.12f),false,2,1);
				s.paint(q>0?3:4,(x,y,z)->z*q<f-0.75f?1:box(Math.abs(x)-half*0.66f,y-base-0.42f,0.20f,0.10f,0.05f));
			}
		}
		s.into(k);
		if(bullet)s.seam(k,6,0.26f,zb-0.9f,base+0.72f,zf+0.9f,base+0.72f); else{ s.seam(k,6,0.22f,-f+0.35f,base+0.72f,f-0.35f,base+0.72f); s.seam(k,6,0.10f,-f+0.35f,base+2.12f,f-0.35f,base+2.12f); }
		for(float q:dz){ s.seam(k,2,0.03f,q-dw,base+0.12f,q-dw,base+2.05f); s.seam(k,2,0.03f,q+dw,base+0.12f,q+dw,base+2.05f); if(!bullet)s.seam(k,2,0.03f,q,base+0.12f,q,base+2.05f); }
		if(!cabF)k.slot(2).box(0,base+1.05f,f+0.10f,1.1f,2.0f,0.30f); if(!cabB)k.slot(2).box(0,base+1.05f,-f-0.10f,1.1f,2.0f,0.30f); // the gangways
		// under it: bogies with wheels, boxes between them; the coolers and, on every other car, the pantograph on the roof
		for(int q=-1;q<=1;q+=2)bogie(k,q*l*0.34f,0.43f);
		k.slot(2).block(0,0.42f,0,w*0.78f,0.5f,l*0.18f).block(0,0.42f,l*0.15f,w*0.7f,0.42f,l*0.06f);
		k.slot(5);
		for(int q=-1;q<=1;q+=2)if(!(q>0?cabF&&bullet:cabB&&bullet))k.mesh(Shapes3D.roundedBox(w*0.5f,0.28f,2.4f,0.08f,2),new float[]{0,h+0.06f,q*l*0.24f},Math3D.quatIdentity(),ONE);
		if(cabF&&!bullet){
			float y=h+0.05f; k.slot(2);
			for(int x=-1;x<=1;x+=2)k.rod(new float[]{x*0.5f,y,0.4f},new float[]{x*0.42f,y+0.62f,-0.55f},0.03f,6).rod(new float[]{x*0.42f,y+0.62f,-0.55f},new float[]{x*0.35f,y+1.15f,0.25f},0.025f,6);
			k.box(0,y+1.18f,0.25f,1.7f,0.05f,0.12f).box(0,y,0,1.3f,0.10f,1.3f);
		}
	}
	/** two axles of a carriage: wheels, axles and their frame */
	private static void bogie(Kit3D k,float z,float r){
		for(int a=-1;a<=1;a+=2){
			k.slot(5).rod(new float[]{-0.72f,r,z+a*1.05f},new float[]{0.72f,r,z+a*1.05f},0.08f,8);
			for(int x=-1;x<=1;x+=2)k.mesh(Kit3D.turned(24,0,-0.05f,r*0.2f,-0.09f,r*0.25f,-0.04f,r*0.8f,-0.03f,r*0.84f,-0.06f,r,-0.06f,r,0.05f,r*0.84f,0.06f,r*0.8f,0.03f,r*0.25f,0.04f,r*0.2f,0.09f,0,0.09f),new float[]{x*0.74f,r,z+a*1.05f},Math3D.quatAxisAngle(0,0,1,90),ONE);
		}
		k.slot(2);
		for(int x=-1;x<=1;x+=2){ k.box(x*0.92f,r+0.08f,z,0.10f,0.22f,2.6f); for(int a=-1;a<=1;a+=2)k.box(x*0.94f,r,z+a*1.05f,0.14f,0.26f,0.30f); }
		k.box(0,r+0.15f,z,1.7f,0.22f,0.5f);
	}
	/** a steam engine: boiler, smoke box, funnel, domes, cab, driving wheels with their rods */
	private static void engine(Kit3D k,float l){
		float f=l/2,by=2.35f,br=0.92f;
		float[] lie=Math3D.quatAxisAngle(1,0,0,90);
		float b0=-1.8f,b1=f-1.0f;
		k.slot(0).mesh(Kit3D.turned(36,0,b0,br*1.08f,b0,br*1.08f,b0+2.2f,br,b0+3.0f,br,b1-1.6f),new float[]{0,by,0},lie,ONE);
		for(int i=0;i<4;i++)k.slot(5).mesh(Kit3D.turned(36,br*1.002f,-0.04f,br*1.02f,-0.03f,br*1.02f,0.03f,br*1.002f,0.04f),new float[]{0,by,mix(b0+3.2f,b1-1.7f,i/3f)},lie,ONE);
		k.slot(2).mesh(Kit3D.turned(36,br*1.01f,b1-1.6f,br*1.03f,b1-1.55f,br*1.03f,b1-0.05f,br*0.98f,b1,br*0.80f,b1+0.03f,br*0.78f,b1+0.09f,br*0.4f,b1+0.17f,0,b1+0.2f),new float[]{0,by,0},lie,ONE);
		k.slot(5).ball(0,by,b1+0.22f,0.09f,1,1,1,10);
		k.slot(2).turn(0,by+br*0.9f,b1-0.85f,24,0.34f,0,0.27f,0.12f,0.24f,0.85f,0.27f,0.92f,0.33f,0.97f,0.33f,1.05f,0.22f,1.06f,0.20f,0.8f);
		k.slot(0).turn(0,by+br*0.9f,b1-3.4f,24,0.42f,0,0.36f,0.12f,0.35f,0.42f,0.26f,0.60f,0.10f,0.68f,0,0.69f); k.slot(5).turn(0,by+br*0.9f,b1-5.6f,24,0.42f,0,0.36f,0.12f,0.35f,0.42f,0.26f,0.60f,0.10f,0.68f,0,0.69f);
		k.slot(3).mesh(Kit3D.turned(20,0,0,0.20f,0,0.24f,0.12f,0.22f,0.13f,0,0.10f),new float[]{0,by+br+0.10f,b1-0.02f},lie,ONE);
		// the running board, the frame, the buffer beam and the cowcatcher
		k.slot(2).box(0,1.42f,1.0f,2.75f,0.08f,l-3.2f).box(0,1.0f,0.4f,1.0f,0.6f,l-2f);
		k.slot(6).box(0,1.15f,f-0.35f,2.7f,0.42f,0.16f);
		for(int x=-1;x<=1;x+=2)k.slot(5).mesh(Kit3D.turned(18,0.09f,0,0.09f,0.22f,0.22f,0.24f,0.22f,0.29f,0,0.32f),new float[]{x*0.85f,1.15f,f-0.30f},lie,ONE);
		// the cab
		float c0=-f+0.6f,c1=b0+0.1f,cw=1.42f;
		k.slot(0);
		for(int x=-1;x<=1;x+=2){ k.box(x*cw,1.95f,(c0+c1)/2,0.08f,1.15f,c1-c0).box(x*cw,3.42f,(c0+c1)/2,0.08f,0.35f,c1-c0); for(float q:new float[]{0,0.46f,1})k.box(x*cw,2.88f,mix(c0+0.08f,c1-0.08f,q),0.08f,0.75f,q==0.46f?0.12f:0.16f); k.slot(1).box(x*cw,2.88f,mix(c0,c1,0.73f),0.02f,0.74f,(c1-c0)*0.48f); k.slot(0); }
		k.box(0,2.3f,c1,cw*2,1.85f,0.08f).box(0,3.42f,c1,cw*2,0.35f,0.08f); for(int x=-1;x<=1;x+=2){ k.box(x*cw*0.92f,2.9f,c1,0.2f,0.8f,0.08f); k.slot(1).box(x*cw*0.6f,3.1f,c1+0.045f,0.62f,0.42f,0.02f); k.slot(0); }
		k.slot(2);
		int n=14,p0=-1,p1=-1,q0=-1,q1=-1;
		for(int i=0;i<=n;i++){ double a=mix(-0.62f,0.62f,(float)i/n); float x=sin(a)*2.75f,y=3.60f+(cos(a)-cos(0.62))*2.75f*0.9f; MeshBuilder3D b=k.b;
			int e0=b.vertex(x,y,c0-0.35f,sin(a),cos(a),0,0,0),e1=b.vertex(x,y,c1+0.25f,sin(a),cos(a),0,0,1),g0=b.vertex(x,y-0.05f,c0-0.35f,-sin(a),-cos(a),0,0,0),g1=b.vertex(x,y-0.05f,c1+0.25f,-sin(a),-cos(a),0,0,1);
			if(i>0){ b.quad(p0,e0,e1,p1,0,1,0); b.quad(q0,g0,g1,q1,0,-1,0); } p0=e0; p1=e1; q0=g0; q1=g1; }
		// the tender behind the cab is the next car's coupling: the driving wheels, the small ones, the rods and cylinders
		float wr=0.86f; float[] side=Math3D.quatAxisAngle(0,0,1,90);
		for(int i=0;i<3;i++){
			float z=2.6f-i*1.95f;
			for(int x=-1;x<=1;x+=2)driver(k,x,wr,z);
			k.slot(5).rod(new float[]{-0.75f,wr,z},new float[]{0.75f,wr,z},0.10f,8);
		}
		for(float z:new float[]{f-1.6f,f-3.0f,-f+2.0f})for(int x=-1;x<=1;x+=2){ driver(k,x,0.45f,z); }
		for(int x=-1;x<=1;x+=2){
			k.slot(5).box(x*1.02f,wr-0.32f,0.65f,0.07f,0.13f,4.2f).box(x*1.10f,mix(wr-0.32f,0.95f,0.5f),3.6f,0.07f,0.12f,3.2f);
			k.slot(0).mesh(Primitives3D.cylinder(0.36f,0.65f,20),new float[]{x*1.12f,0.95f,f-2.6f},lie,ONE);
			k.slot(5).mesh(Primitives3D.cylinder(0.37f,0.04f,20),new float[]{x*1.12f,0.95f,f-1.95f},lie,ONE).rod(new float[]{x*1.0f,by+0.55f,b0+0.4f},new float[]{x*1.0f,by+0.55f,b1-0.6f},0.03f,6);
		}
	}
	private static void driver(Kit3D k,int x,float r,float z){
		float[] side=Math3D.quatAxisAngle(0,0,1,90); float[] at={x*0.76f,r,z};
		k.slot(5).mesh(Kit3D.turned(32,r*0.88f,-0.07f,r*1.02f,-0.07f,r,0.06f,r*0.88f,0.06f,r*0.88f,-0.07f),at,side,ONE);
		k.slot(6).mesh(Kit3D.turned(28,r*0.78f,-0.05f,r*0.885f,-0.05f,r*0.885f,0.05f,r*0.78f,0.05f,r*0.78f,-0.05f),at,side,ONE).mesh(Primitives3D.cylinder(r*0.20f,0.09f,16),at,side,ONE);
		int n=r>0.6f?12:8;
		for(int i=0;i<n;i++){ double a=PI2*i/n; k.rod(at,new float[]{at[0],r+sin(a)*r*0.82f,z+cos(a)*r*0.82f},r*0.045f,r*0.032f,6); }
	}

	// ================================================================== a bicycle

	static Presets3D.Made bicycle(Recipe3D r){
		float s=r.number("size"),wr=0.34f*s;
		Kit3D k=new Kit3D();
		float[] bb={0,wr*0.86f,-0.02f*s},seat={0,wr*2.25f,-0.19f*s},head={0,wr*2.35f,0.37f*s},neck={0,wr*2.02f,0.405f*s},rear={0,wr,-0.46f*s},front={0,wr,0.56f*s};
		float t=0.017f*s;
		k.rod(bb,seat,t,12).rod(new float[]{0,wr*2.14f,-0.175f*s},new float[]{0,wr*2.26f,0.375f*s},t*0.95f,12).rod(bb,neck,t*1.15f,12).rod(neck,head,t*1.3f,12);
		for(int x=-1;x<=1;x+=2){
			float q=x*0.045f*s;
			k.bent(8,new float[]{x*0.02f*s,bb[1],bb[2],t*0.6f},new float[]{q,mix(bb[1],rear[1],0.5f),mix(bb[2],rear[2],0.4f),t*0.6f},new float[]{q*1.25f,rear[1],rear[2],t*0.5f});
			k.bent(8,new float[]{x*0.012f*s,wr*2.10f,-0.172f*s,t*0.5f},new float[]{q,wr*1.7f,-0.27f*s,t*0.5f},new float[]{q*1.25f,rear[1],rear[2],t*0.5f});
			k.bent(8,new float[]{0,neck[1]-0.005f*s,neck[2],t*0.9f},new float[]{q,neck[1]-0.03f*s,neck[2]+0.005f*s,t*0.85f},new float[]{q*1.05f,wr*1.5f,mix(neck[2],front[2],0.42f),t*0.72f},new float[]{q*1.05f,front[1],front[2],t*0.5f});
		}
		// slot 2 (black): saddle, grips, pedals; slot 3 (metal): the stem, the bar, the crank, the chain ring
		k.slot(1);
		float sy=wr*2.62f;
		k.mesh(saddle(s),new float[]{0,sy,-0.225f*s},Math3D.quatIdentity(),ONE);
		k.slot(2).rod(seat,new float[]{0,sy-0.01f*s,-0.212f*s},t*0.75f,10);
		float hy=wr*2.72f;
		k.rod(head,new float[]{0,hy-0.02f*s,0.35f*s},t*0.8f,10).rod(new float[]{0,hy-0.02f*s,0.35f*s},new float[]{0,hy,0.41f*s},t*0.8f,10);
		k.bent(10,new float[]{-0.28f*s,hy+0.03f*s,0.32f*s,t*0.62f},new float[]{-0.17f*s,hy+0.03f*s,0.37f*s,t*0.62f},new float[]{-0.08f*s,hy,0.41f*s,t*0.66f},new float[]{0.08f*s,hy,0.41f*s,t*0.66f},new float[]{0.17f*s,hy+0.03f*s,0.37f*s,t*0.62f},new float[]{0.28f*s,hy+0.03f*s,0.32f*s,t*0.62f});
		k.slot(1);
		for(int x=-1;x<=1;x+=2){ k.rod(new float[]{x*0.19f*s,hy+0.03f*s,0.361f*s},new float[]{x*0.29f*s,hy+0.03f*s,0.316f*s},t*0.95f,10); }
		k.slot(2);
		for(int x=-1;x<=1;x+=2)k.bent(6,new float[]{x*0.17f*s,hy+0.022f*s,0.385f*s,t*0.32f},new float[]{x*0.21f*s,hy+0.012f*s,0.405f*s,t*0.32f},new float[]{x*0.27f*s,hy+0.008f*s,0.375f*s,t*0.28f}); // the brake levers
		float[] side=Math3D.quatAxisAngle(0,0,1,90);
		k.mesh(Shapes3D.torus(0.085f*s,0.012f*s,32,6),new float[]{0.05f*s,bb[1],bb[2]},side,ONE).mesh(Primitives3D.cylinder(0.035f*s,0.07f*s,16),bb,side,ONE);
		for(int i=0;i<5;i++){ double a=PI2*i/5; k.rod(new float[]{0.05f*s,bb[1],bb[2]},new float[]{0.05f*s,bb[1]+sin(a)*0.085f*s,bb[2]+cos(a)*0.085f*s},0.006f*s,6); }
		for(int x=-1;x<=1;x+=2){ float cz=x*0.13f*s,cy=x*-0.09f*s; k.slot(2).rod(new float[]{x*0.075f*s,bb[1],bb[2]},new float[]{x*0.085f*s,bb[1]+cy,bb[2]+cz},0.012f*s,0.009f*s,8); k.slot(1).box(x*0.135f*s,bb[1]+cy,bb[2]+cz,0.09f*s,0.022f*s,0.065f*s); }
		// the chain: round the ring and the small wheel at the back
		float cr=0.030f*s;
		k.slot(1).rod(new float[]{0.05f*s,bb[1]+0.085f*s,bb[2]},new float[]{0.05f*s,rear[1]+cr,rear[2]},0.005f*s,4).rod(new float[]{0.05f*s,bb[1]-0.085f*s,bb[2]},new float[]{0.05f*s,rear[1]-cr,rear[2]},0.005f*s,4);
		Presets3D.Made m=made(k,"plastic/black","metal/chrome");
		Kit3D wk=new Kit3D();
		wk.mesh(Shapes3D.torus(wr-0.018f*s,0.034f*s,44,10),NONE,side,ONE);
		wk.slot(1).mesh(Shapes3D.torus(wr-0.042f*s,0.020f*s,44,8),NONE,side,ONE).mesh(Primitives3D.cylinder(0.022f*s,0.045f*s,14),NONE,side,ONE);
		for(int i=0;i<28;i++){ double a=PI2*i/28; float x=((i&1)*2-1)*0.034f*s; double b=a+((i>>1&1)*2-1)*0.24; wk.rod(new float[]{x,sin(b)*0.02f*s,cos(b)*0.02f*s},new float[]{0,sin(a)*(wr-0.045f*s),cos(a)*(wr-0.045f*s)},0.0016f*s,3); }
		Render3DScene.Mesh wm=wk.mesh();
		for(int i=0;i<2;i++){
			Presets3D.Part p=new Presets3D.Part("wheel-"+(i+1),i==0?"Front Wheel":"Back Wheel",0,null,i==0?front:rear,NONE,wm,"rubber",false);
			p.slotLooks.add("metal/silver"); p.spinAxis='x';
			m.parts.add(p);
		}
		return m;
	}
	private static Render3DScene.Mesh saddle(float s){
		MeshBuilder3D b=new MeshBuilder3D(); int n=12,m=14; int[][] g=new int[n+1][m+1];
		for(int i=0;i<=n;i++){
			float t=(float)i/n,z=mix(-0.13f,0.15f,t)*s,end=(float)Math.pow(Math.max(0,1-Math.pow(Math.abs(t*2-1),5)),0.5),w=mix(0.078f,0.020f,ease(0.15f,0.75f,t))*s*end,h=0.026f*s*end;
			for(int j=0;j<=m;j++){ double a=PI2*j/m; g[i][j]=b.vertex(cos(a)*w,sin(a)*h*(sin(a)<0?0.9f:0.7f)+0.012f*s*(t-0.5f)*(t-0.5f)*4,z,cos(a),sin(a),0,t,(float)j/m); }
			if(i>0)for(int j=0;j<m;j++){ double a=PI2*(j+0.5)/m; b.quad(g[i-1][j],g[i-1][j+1],g[i][j+1],g[i][j],cos(a),sin(a),0); }
		}
		return b.meshSmoothed();
	}

	// ================================================================== boats

	static Presets3D.Made boat(Recipe3D r){
		float l=r.number("length"),w=l*0.36f,h=l*0.16f; String kind=r.text("kind");
		if(kind.equals("rowing")){ w=l*0.30f; h=l*0.13f; }
		Kit3D k=new Kit3D(); MeshBuilder3D b=k.b;
		int n=26,m=14; float W=w/2,H=h;
		// sections from the stern to the stem: outside, over the gunwale, inside; the deck line rises to the bow
		int[][] out=new int[n+1][m+1],in=new int[n+1][m+1];
		for(int pass=0;pass<2;pass++)for(int i=0;i<=n;i++){
			float t=(float)i/n;
			for(int j=0;j<=m;j++){
				float[] q=hull(l,W,H,t,(float)j/m*2-1,pass==0?0:l*0.010f);
				int v=b.vertex(q[0],q[1],q[2],0,0,0,t*3,(float)j/m*2);
				(pass==0?out:in)[i][j]=v;
			}
		}
		for(int i=0;i<n;i++)for(int j=0;j<m;j++){
			float v=((j+0.5f)/m*2-1);
			b.slot=0; b.quad(out[i][j],out[i+1][j],out[i+1][j+1],out[i][j+1],v,-0.5f*(1-Math.abs(v))-0.05f,0.02f);
			b.slot=1; b.quad(in[i][j],in[i+1][j],in[i+1][j+1],in[i][j+1],-v,0.5f*(1-Math.abs(v))+0.05f,0);
		}
		b.slot=0;
		int c=b.vertex(0,H*0.5f,-l/2,0,0,-1,0,0); for(int j=0;j<m;j++)b.triangleFacing(c,out[0][j],out[0][j+1],0,0,-1);
		b.slot=1; int c1=b.vertex(0,H*0.5f,-l/2+l*0.010f,0,0,1,0,0); for(int j=0;j<m;j++)b.triangleFacing(c1,in[0][j],in[0][j+1],0,0,1);
		int c2=b.vertex(0,H*0.95f,-l/2,0,0,-1,0,0); b.slot=0; b.triangleFacing(c2,out[0][0],out[0][m],0,0,-1);
		Render3DScene.Mesh hull=b.meshSmoothed();
		k=slotted(hull);
		// the rail along the gunwale
		k.slot(2);
		for(int s=-1;s<=1;s+=2){ float[][] rail=new float[n+1][]; for(int i=0;i<=n;i++){ float[] q=hull(l,W,H,(float)i/n,s,0); rail[i]=new float[]{q[0]-s*l*0.004f,q[1],q[2],l*0.0095f}; } k.bent(8,rail); }
		float[] a0=hull(l,W,H,0,-1,0),a1=hull(l,W,H,0,1,0); k.rod(new float[]{a0[0],a0[1],a0[2]},new float[]{a1[0],a1[1],a1[2]},l*0.0095f,8);
		Presets3D.Made made;
		if(kind.equals("rowing")){
			k.slot(1);
			for(float t:new float[]{0.18f,0.45f,0.70f}){ float[] q=hull(l,W,H,t,1,0); k.box(0,H*0.66f,q[2],hullAt(l,W,H,t,H*0.62f)*1.92f,l*0.012f,l*0.055f); }
			for(int s=-1;s<=1;s+=2){
				float[] q=hull(l,W,H,0.55f,s,0); float ox=q[0],oy=q[1]+l*0.022f,oz=q[2];
				k.slot(3).rod(new float[]{ox,q[1],oz},new float[]{ox,oy+l*0.012f,oz},l*0.005f,8);
				float[] grip={s*W*0.18f,oy+l*0.035f,oz-l*0.10f},tip={ox+s*l*0.26f,oy-l*0.085f,oz+l*0.13f};
				k.slot(2).rod(grip,tip,l*0.0065f,10);
				float[] d=Figure3D.unit(new float[]{tip[0]-grip[0],tip[1]-grip[1],tip[2]-grip[2]});
				k.mesh(Primitives3D.sphere(1,14,8),new float[]{tip[0]+d[0]*l*0.05f,tip[1]+d[1]*l*0.05f,tip[2]+d[2]*l*0.05f},Kit3D.fromY(d[0],d[1],d[2]),new float[]{l*0.022f,l*0.075f,l*0.005f});
			}
			made=slots(k,"wood/planks","wood/dark","metal/iron");
		}else if(kind.equals("motor")){
			float dy=H*0.80f;
			deck(k,l,W,H,0.02f,0.52f,H*0.42f,1); deck(k,l,W,H,0.50f,0.985f,0,0);
			// the cabin: carved, with glass round it
			float cz=l*0.10f,base=H*0.88f;
			float[] p={cz-l*0.13f,base-H*0.02f, cz-l*0.13f,base+H*0.98f, cz-l*0.12f,base+H*1.12f, cz+l*0.02f,base+H*1.10f, cz+l*0.15f,base+H*0.32f, cz+l*0.27f,base+H*0.14f, cz+l*0.27f,base-H*0.02f};
			float cw=W*0.70f;
			Width width=(y,z)->cw*(1-0.16f*clamp((y-base)/(H*1.1f))-0.62f*(float)Math.pow(clamp((z-cz)/(l*0.27f)),1.8f));
			Shell s=new Shell(rounded(p,2),width,l*0.022f,l*0.0125f);
			s.paint(4,(x,y,z)->Math.max(Math.max(base+H*0.42f-y,y-base-H*0.94f),Math.max(cz-l*0.105f-z,0.006f*l-Math.abs(z-cz-l*0.030f))));
			s.into(k);
			k.slot(0).mesh(Shapes3D.roundedBox(cw*2.0f,l*0.010f,l*0.21f,l*0.004f,2),new float[]{0,base+H*1.14f,cz-l*0.065f},Math3D.quatIdentity(),ONE);
			k.slot(3); // a rail round the foredeck, a mast with a light
			float[][] rail=new float[17][];
			for(int i=0;i<=16;i++){ float u=i/16f*2-1,t=0.985f-Math.abs(u)*0.36f; float[] q=hull(l,W,H,t,u<0?-1:1,0); rail[i]=new float[]{q[0]*0.93f,q[1]+l*0.055f,q[2]-l*0.006f,l*0.0032f}; if(i%2==0)k.rod(new float[]{q[0]*0.93f,q[1],q[2]-l*0.006f},new float[]{rail[i][0],rail[i][1],rail[i][2]},l*0.0028f,6); }
			k.bent(6,rail); k.rod(new float[]{0,base+H*1.14f,cz-l*0.10f},new float[]{0,base+H*1.75f,cz-l*0.115f},l*0.004f,6);
			k.slot(5).mesh(Shapes3D.roundedBox(l*0.055f,l*0.075f,l*0.060f,l*0.014f,2),new float[]{0,H*1.12f,-l*0.525f},Math3D.quatIdentity(),ONE).box(0,H*0.55f,-l*0.525f,l*0.018f,l*0.13f,l*0.035f); // the outboard motor
			k.slot(1).box(0,H*0.68f,-l*0.40f,hullAt(l,W,H,0.07f,H*0.64f)*1.92f,l*0.012f,l*0.07f);
			made=slots(k,"wood/planks","wood/dark","metal/chrome","glass/tinted","plastic/black");
		}else{
			deck(k,l,W,H,0.02f,0.36f,H*0.45f,1); deck(k,l,W,H,0.34f,0.985f,0,1);
			// a low cabin with portholes, the rudder and its tiller
			float cz=l*0.055f;
			k.slot(0).mesh(Shapes3D.roundedBox(W*0.98f,H*0.62f,l*0.27f,l*0.022f,3),new float[]{0,H*1.08f,cz},Math3D.quatIdentity(),ONE);
			for(int s=-1;s<=1;s+=2)for(int i=0;i<3;i++){ float[] at={s*W*0.49f,H*1.16f,cz+(i-1)*l*0.075f}; k.slot(3).mesh(Shapes3D.torus(l*0.014f,l*0.0055f,18,6),at,Math3D.quatAxisAngle(0,0,1,90),ONE); k.slot(4).mesh(Primitives3D.cylinder(l*0.0135f,l*0.0012f,18),at,Math3D.quatAxisAngle(0,0,1,90),ONE); }
			k.slot(2).box(0,H*0.42f,-l*0.515f,l*0.012f,H*1.15f,l*0.05f).rod(new float[]{0,H*1.08f,-l*0.51f},new float[]{0,H*1.22f,-l*0.33f},l*0.006f,8);
			made=slots(k,"wood/planks","wood/dark","metal/brass","glass/tinted");
			Kit3D mk=new Kit3D();
			float mz=l*0.10f,top=H+l*1.10f,boom=H*1.62f;
			mk.bent(10,new float[]{0,H*0.6f,mz,l*0.0095f},new float[]{0,H+l*0.6f,mz,l*0.0085f},new float[]{0,top,mz,l*0.005f}).rod(new float[]{0,boom,mz},new float[]{0,boom,-l*0.40f},l*0.0065f,8);
			// (slot 3: the stays and the battens)
			mk.slot(2);
			float[] peak={0,top-l*0.02f,mz};
			mk.rod(peak,new float[]{0,H*1.32f,l*0.49f},l*0.0016f,4).rod(peak,new float[]{0,H*1.05f,-l*0.49f},l*0.0016f,4);
			for(int s=-1;s<=1;s+=2){ float[] q=hull(l,W,H,0.58f,s,0); mk.rod(new float[]{0,H+l*0.80f,mz},new float[]{q[0],q[1],q[2]},l*0.0016f,4); }
			mk.slot(1);
			sail(mk.b,new float[]{0,boom+l*0.012f,mz-l*0.012f},new float[]{0,boom+l*0.012f,-l*0.385f},new float[]{0,top-l*0.05f,mz-l*0.008f},l*0.055f,0.10f);
			sail(mk.b,new float[]{0,H*1.45f,l*0.470f},new float[]{l*0.03f,H*1.75f,l*0.06f},new float[]{0,H+l*0.86f,mz+l*0.055f},l*0.055f,-0.03f);
			Presets3D.Part p=new Presets3D.Part("mast","Mast",0,null,NONE,NONE,mk.mesh(),"wood/dark",false);
			p.slotLooks.add("fabric/white"); p.slotLooks.add("metal/silver");
			made.parts.add(p);
		}
		return made;
	}
	private static Presets3D.Made slots(Kit3D k,String... looks){ return made(k,looks); }
	/** a kit that begins with a mesh whose triangles keep their slots */
	private static Kit3D slotted(Render3DScene.Mesh m){
		Kit3D k=new Kit3D();
		for(int i=0;i<m.vertexCount();i++)k.b.vertex(m.positions[i*3],m.positions[i*3+1],m.positions[i*3+2],m.normals[i*3],m.normals[i*3+1],m.normals[i*3+2],m.uvs[i*2],m.uvs[i*2+1]);
		for(int t=0;t+2<m.indices.length;t+=3){ k.b.slot=m.triangleSlots==null?0:m.triangleSlots[t/3]; k.b.triangle(m.indices[t],m.indices[t+1],m.indices[t+2]); }
		return k;
	}
	/** a place on a boat's side: t from the stern (0) to the stem (1), v across from gunwale to gunwale (-1..1), `in` inside the skin */
	private static float[] hull(float l,float W,float H,float t,float v,float in){
		float bow=ease(0.42f,1,t),half=W*(0.80f+0.20f*(float)Math.sin(Math.PI*Math.min(1,0.18f+t*0.75f)))*(float)Math.pow(Math.max(0,1-Math.pow(clamp((t-0.42f)/0.58f),2.1f)),0.85f)-in;
		half=Math.max(half,0.0005f);
		float sheer=H*(1+0.32f*(float)Math.pow(clamp((t-0.35f)/0.65f),2)+0.05f*(1-t)*(1-t));
		float keel=H*0.85f*(float)Math.pow(clamp((t-0.66f)/0.34f),2.6f)+H*0.12f*(float)Math.pow(1-t,3)+in;
		float a=Math.abs(v),fine=mix(0.42f,0.95f,bow); // round amidships, a V at the bow
		float up=(float)Math.pow(a,mix(3.2f,1.35f,bow)),x=(float)Math.pow(a,fine)*(v<0?-1:1);
		return new float[]{x*half,mix(Math.min(keel,sheer),sheer,up),-l/2+in+t*(l*0.93f+l*0.07f*mix(0.2f,1,up)*1f)-in*2*t};
	}
	/** half the room inside a boat at a height */
	private static float hullAt(float l,float W,float H,float t,float y){
		float lo=0,hi=1;
		for(int q=0;q<14;q++){ float m=(lo+hi)/2; if(hull(l,W,H,t,m,l*0.006f)[1]<y)lo=m; else hi=m; }
		return hull(l,W,H,t,lo,l*0.006f)[0];
	}
	/** a deck between two places along the boat, `down` under the gunwale */
	private static void deck(Kit3D k,float l,float W,float H,float t0,float t1,float down,int slot){
		k.slot(slot); MeshBuilder3D b=k.b; int n=14; int[] was=null;
		for(int i=0;i<=n;i++){
			float t=mix(t0,t1,(float)i/n); float[] e=hull(l,W,H,t,1,l*0.006f);
			float y=down>0?H-down:e[1]-l*0.004f,x=e[0];
			if(down>0){ x=hullAt(l,W,H,t,y); }
			int[] v={b.vertex(-x,y,e[2],0,1,0,-x*4/l,e[2]*4/l),b.vertex(0,y+(down>0?0:l*0.008f),e[2],0,1,0,0,e[2]*4/l),b.vertex(x,y,e[2],0,1,0,x*4/l,e[2]*4/l)};
			if(was!=null)for(int s=0;s<2;s++)b.quad(was[s],was[s+1],v[s+1],v[s],0,1,0);
			was=v;
		}
		if(down>0){ // the bulkhead up to the next deck
			float[] a=b.position(was[0]),c=b.position(was[2]); float[] e=hull(l,W,H,t1-0.02f,1,l*0.006f);
			int p=b.vertex(a[0],a[1],a[2],0,0,-1,0,0),q=b.vertex(c[0],c[1],c[2],0,0,-1,1,0),s=b.vertex(e[0],e[1],a[2],0,0,-1,1,1),o=b.vertex(-e[0],e[1],a[2],0,0,-1,0,1);
			b.quad(p,q,s,o,0,0,-1);
		}
	}
	/** a sail between its tack, clew and head, full of wind to +X; both sides */
	private static void sail(MeshBuilder3D b,float[] tack,float[] clew,float[] head,float full,float roach){
		int n=12,m=8;
		for(int face=1;face>=-1;face-=2){
			int[][] g=new int[n+1][m+1];
			for(int i=0;i<=n;i++)for(int j=0;j<=m;j++){
				float t=(float)i/n,u=(float)j/m; float[] q=new float[3];
				float over=roach*(float)Math.sin(Math.PI*t);
				for(int c=0;c<3;c++){ float lu=mix(tack[c],head[c],t),le=mix(clew[c],head[c],t)+(clew[c]-tack[c])*over; q[c]=mix(lu,le,u); }
				q[0]+=full*(float)Math.sin(Math.PI*Math.pow(u,0.75))*(float)Math.sin(Math.PI*(0.12f+0.80f*t));
				g[i][j]=b.vertex(q[0]+face*0.0015f,q[1],q[2],face,0,0,u*2,t*4);
			}
			for(int i=0;i<=n;i++)for(int j=0;j<=m;j++){
				float[] a=b.position(g[Math.max(0,i-1)][j]),c=b.position(g[Math.min(n,i+1)][j]),d=b.position(g[i][Math.max(0,j-1)]),e=b.position(g[i][Math.min(m,j+1)]);
				float[] nn=Figure3D.cross(new float[]{c[0]-a[0],c[1]-a[1],c[2]-a[2]},new float[]{e[0]-d[0],e[1]-d[1],e[2]-d[2]});
				float q=Figure3D.lengthOf(nn); if(q<1e-9f)continue; float s=nn[0]*face<0?-1/q:1/q; b.setNormal(g[i][j],nn[0]*s,nn[1]*s,nn[2]*s);
			}
			for(int i=0;i<n;i++)for(int j=0;j<m;j++)b.quad(g[i][j],g[i][j+1],g[i+1][j+1],g[i+1][j],face,0,0);
		}
	}

	// ================================================================== flying things

	/** A wing or a fin: an aerofoil from root to tip (chords, thickness), its leading edge at `at`; along the way d, thick along `up` */
	private static void wing(Kit3D k,float[] root,float[] tip,float c0,float c1,float thick,float[] up){
		MeshBuilder3D b=k.b; int n=8,m=16; int[][] g=new int[n+2][m+1];
		for(int i=0;i<=n;i++){
			float t=(float)i/n,end=t>0.86f?(float)Math.sqrt(Math.max(0,1-Math.pow((t-0.86f)/0.14f,2)))*0.75f+0.25f:1,c=mix(c0,c1,t),cc=c*end;
			float[] o={mix(root[0],tip[0],t),mix(root[1],tip[1],t),mix(root[2],tip[2],t)-(c-cc)*0.4f};
			for(int j=0;j<=m;j++){
				double a=PI2*j/m; float x=(1+cos(a))/2; // 1 the trailing edge
				float y=thick*cc*2.6f*((float)Math.sqrt(x)*(1-x)*(1-x*0.15f))*(sin(a)<0?-0.65f:1)*(Math.abs(sin(a))<1e-4f?0:1);
				g[i][j]=b.vertex(o[0]+up[0]*y,o[1]+up[1]*y,o[2]-x*cc+up[2]*y,0,0,0,x,t);
			}
		}
		for(int i=0;i<=n;i++)for(int j=0;j<=m;j++){
			float[] a=b.position(g[Math.max(0,i-1)][j]),c=b.position(g[Math.min(n,i+1)][j]),d=b.position(g[i][(j+m-1)%m]),e=b.position(g[i][(j+1)%m]);
			float[] nn=Figure3D.cross(new float[]{c[0]-a[0],c[1]-a[1],c[2]-a[2]},new float[]{e[0]-d[0],e[1]-d[1],e[2]-d[2]});
			float q=Figure3D.lengthOf(nn); double an=PI2*j/m; float f=(nn[0]*up[0]+nn[1]*up[1]+nn[2]*up[2])*sin(an)-nn[2]*cos(an)*0.2f; if(q>1e-9f){ float s=f<0?-1/q:1/q; b.setNormal(g[i][j],nn[0]*s,nn[1]*s,nn[2]*s); }
		}
		for(int i=0;i<n;i++)for(int j=0;j<m;j++){ double a=PI2*(j+0.5)/m; float s=sin(a); b.quad(g[i][j],g[i][j+1],g[i+1][j+1],g[i+1][j],up[0]*s,up[1]*s,up[2]*s); }
		float[] d=Figure3D.unit(new float[]{tip[0]-root[0],tip[1]-root[1],tip[2]-root[2]});
		int c=b.vertex(tip[0],tip[1],tip[2]-c1*0.6f,d[0],d[1],d[2],0,0);
		for(int j=0;j<m;j++)b.triangleFacing(c,g[n][j],g[n][j+1],d[0],d[1],d[2]);
	}
	static Presets3D.Made plane(Recipe3D r){
		float l=r.number("length"),q=l*0.065f,cy=q*2.35f;
		Kit3D k=new Kit3D();
		// the fuselage, from the side, narrow at the tail; the canopy is glass between frames
		float[] p={0.440f,-0.62f, 0.468f,-0.30f, 0.470f,0.30f, 0.445f,0.66f, 0.27f,0.90f, 0.215f,0.98f, 0.155f,1.72f, 0.030f,1.86f, -0.060f,1.50f, -0.115f,1.02f, -0.30f,0.72f, -0.47f,0.52f, -0.50f,0.36f, -0.49f,0.12f, -0.30f,-0.42f, 0f,-0.92f, 0.25f,-1.0f};
		for(int i=0;i<p.length;i+=2){ p[i]*=l; p[i+1]=cy+p[i+1]*q; }
		Width width=(y,z)->{ float t=z/l,up=clamp((y-cy-q*0.85f)/(q*1.0f)); return q*(0.98f*(1-0.86f*(float)Math.pow(clamp((0.10f-t)/0.60f),1.35f))-0.22f*(float)Math.pow(clamp((t-0.36f)/0.11f),2))*(1-0.42f*up)-q*0.02f; };
		Shell s=new Shell(rounded(p,2),width,q*0.62f,q*0.165f);
		s.paint(1,(x,y,z)->{ float d=Math.max(cy+q*1.00f-y,Math.max(z-0.215f*l,-0.105f*l-z)); for(float f:new float[]{0.135f,0.020f})d=Math.max(d,0.0045f*l-Math.abs(z-f*l-(f>0.1f?-(y-cy-q)*0.30f:0))); return d; });
		s.paint(2,(x,y,z)->z<0.40f*l?1:box(Math.abs(x)-q*0.48f,y-cy+q*0.02f,q*0.22f,q*0.16f,q*0.08f));
		s.into(k);
		k.slot(0);
		float wy=cy-q*0.62f;
		for(int x=-1;x<=1;x+=2){
			wing(k,new float[]{x*q*0.55f,wy,l*0.175f},new float[]{x*l*0.55f,wy+l*0.030f,l*0.135f},l*0.190f,l*0.105f,0.135f,new float[]{0,1,0});
			wing(k,new float[]{x*q*0.12f,cy+q*0.42f,-l*0.375f},new float[]{x*l*0.185f,cy+q*0.46f,-l*0.415f},l*0.110f,l*0.062f,0.10f,new float[]{0,1,0});
		}
		wing(k,new float[]{0,cy+q*0.30f,-l*0.350f},new float[]{0,cy+q*2.75f,-l*0.440f},l*0.145f,l*0.070f,0.10f,new float[]{1,0,0});
		// (slot 4: the control surfaces' lines and a stripe) the gear: legs, spats' wheels, a tail wheel
		float gr=q*0.52f,gz=l*0.135f,gx=q*1.95f;
		k.slot(2);
		for(int x=-1;x<=1;x+=2){
			k.slot(0).bent(8,new float[]{x*gx*0.86f,wy+q*0.05f,gz,q*0.14f},new float[]{x*gx,gr*1.15f,gz,q*0.09f});
			k.mesh(Primitives3D.sphere(1,18,10),new float[]{x*gx,gr*1.12f,gz-q*0.12f},Math3D.quatIdentity(),new float[]{q*0.24f,gr*0.82f,q*1.02f});
			k.slot(2).mesh(Kit3D.turned(24,0,-q*0.13f,gr*0.7f,-q*0.14f,gr*0.95f,-q*0.09f,gr,0,gr*0.95f,q*0.09f,gr*0.7f,q*0.14f,0,q*0.13f),new float[]{x*gx,gr,gz},Math3D.quatAxisAngle(0,0,1,90),ONE);
		}
		k.slot(2).rod(new float[]{0,cy-q*0.02f,-l*0.445f},new float[]{0,cy-q*1.05f,-l*0.470f},q*0.07f,8).mesh(Kit3D.turned(16,0,-q*0.08f,q*0.20f,-q*0.08f,q*0.26f,0,q*0.20f,q*0.08f,0,q*0.08f),new float[]{0,cy-q*1.10f,-l*0.472f},Math3D.quatAxisAngle(0,0,1,90),ONE);
		for(int x=-1;x<=1;x+=2)for(int i=0;i<3;i++)k.rod(new float[]{x*q*0.62f,cy-q*0.42f,l*(0.385f-0.022f*i)},new float[]{x*q*1.05f,cy-q*0.55f,l*(0.365f-0.022f*i)},q*0.075f,8); // the exhausts
		s.seam(k,3,q*0.20f,0.435f*l,cy+q*0.30f,-0.42f*l,cy+q*0.34f);
		k.slot(4).ball(-l*0.548f,wy+l*0.030f,l*0.075f,q*0.13f,0.7f,0.7f,1.4f,8); k.slot(5).ball(l*0.548f,wy+l*0.030f,l*0.075f,q*0.13f,0.7f,0.7f,1.4f,8);
		Presets3D.Made m=made(k,"glass/tinted","plastic/black","paint/red","glow/green","light/tail");
		Kit3D pk=new Kit3D();
		pk.turn(0,0,0,24,0,-q*0.12f,q*0.52f,-q*0.12f,q*0.54f,q*0.05f,q*0.48f,q*0.40f,q*0.34f,q*0.72f,q*0.16f,q*0.94f,0,q*1.02f);
		pk.slot(1);
		for(int i=0;i<3;i++)blade(pk.b,PI2*i/3,q*0.30f,l*0.125f,q*0.36f,q*0.075f,q*0.15f);
		Presets3D.Part prop=new Presets3D.Part("propeller","Propeller",0,null,new float[]{0,cy-q*0.02f,l*0.475f},new float[]{90,0,0},pk.mesh(),"paint/red",false);
		prop.slotLooks.add("plastic/black"); prop.spinAxis='y';
		m.parts.add(prop);
		return m;
	}
	/** a propeller's blade in the XZ plane turning about Y: twisted, broadest in the middle, rounded at its tip */
	private static void blade(MeshBuilder3D b,double turn,float from,float to,float wide,float thick,float y){
		int n=8,m=8; int[][] g=new int[n+1][m+1]; float s=sin(turn),c=cos(turn);
		for(int i=0;i<=n;i++){
			float t=(float)i/n,rr=mix(from,to,t),w=wide/2*(0.55f+0.45f*(float)Math.sin(Math.PI*Math.min(1,t*1.1f+0.05f)))*(t>0.85f?(float)Math.sqrt(Math.max(0.02,1-Math.pow((t-0.85f)/0.15f,2))):1),h=thick*(1-0.65f*t),tw=mix(0.95f,0.28f,t);
			for(int j=0;j<=m;j++){ double a=PI2*j/m; float p=cos(a)*w,q=sin(a)*h,u=p*cos(tw)-q*sin(tw),v=p*sin(tw)+q*cos(tw); float nu=cos(a)*h*cos(tw)-sin(a)*w*sin(tw),nv=cos(a)*h*sin(tw)+sin(a)*w*cos(tw),l=(float)Math.hypot(nu,nv)+1e-9f; g[i][j]=b.vertex(s*rr+c*u,y+v,c*rr-s*u,c*nu/l,nv/l,-s*nu/l,t,(float)j/m); }
			if(i>0)for(int j=0;j<m;j++){ float[] f=b.normal(g[i][j]),e=b.normal(g[i][j+1]); b.quad(g[i-1][j],g[i-1][j+1],g[i][j+1],g[i][j],f[0]+e[0],f[1]+e[1],f[2]+e[2]); }
		}
	}
	static Presets3D.Made helicopter(Recipe3D r){
		float l=r.number("length"),s=l/9;
		Kit3D k=new Kit3D();
		// the cabin and the boom in one skin
		float[] p={3.05f,1.05f, 3.18f,1.35f, 2.75f,2.05f, 1.95f,2.62f, 0.9f,2.80f, -0.2f,2.78f, -0.85f,2.45f, -1.6f,2.22f, -4.9f,2.28f, -5.05f,2.12f, -4.9f,1.95f, -1.6f,1.62f, -0.9f,1.05f, 0f,0.62f, 1.6f,0.56f, 2.6f,0.74f};
		for(int i=0;i<p.length;i++)p[i]*=s;
		Width width=(y,z)->{ float t=z/s,w=t>0.4f?1.05f*(float)Math.sqrt(clamp(1-(float)Math.pow((t-0.4f)/2.95f,2.4f))):t>-2.0f?mix(0.26f,1.05f,ease(-2.0f,0.2f,t)):mix(0.13f,0.26f,clamp((t+5)/3)); return s*w*(1-0.20f*clamp((y/s-2.1f)/0.7f)-0.16f*clamp((1.1f-y/s)/0.55f)); };
		Shell sh=new Shell(rounded(p,2),width,0.42f*s,0.125f*s);
		// the glass: the whole nose over the belt, a frame down the middle; the side doors
		sh.paint(1,(x,y,z)->{ float t=z/s,yy=y/s; float nose=Math.max(Math.max(1.02f+0.10f*(3-t)-yy,yy-2.50f),1.50f-t),frame=0.045f-Math.abs(x/s); float door=Math.max(box(t-0.72f,yy-1.90f,0.62f,0.50f,0.16f),0.5f-Math.abs(x/s)); return s*Math.min(Math.max(nose,frame),door); });
		sh.paint(2,(x,y,z)->z/s<-0.7f||z/s>0.6f?1:s*Math.max(box((z/s)+0.55f,y/s-2.30f,0.26f,0.16f,0.05f),0.3f-Math.abs(x/s)));
		sh.into(k);
		sh.seam(k,2,0.022f*s,1.42f*s,2.42f*s,1.42f*s,0.86f*s,0.02f*s,0.86f*s,0.02f*s,2.42f*s);
		sh.seam(k,3,0.16f*s,1.36f*s,1.18f*s,-1.7f*s,1.72f*s,-4.75f*s,2.08f*s);
		k.slot(0);
		// the fin, the little wings on the boom, the engine's housing and the mast's
		wing(k,new float[]{0,2.05f*s,-4.45f*s},new float[]{0,3.35f*s,-5.15f*s},0.85f*s,0.45f*s,0.10f,new float[]{1,0,0});
		wing(k,new float[]{0,2.05f*s,-4.55f*s},new float[]{0,1.45f*s,-4.95f*s},0.65f*s,0.35f*s,0.10f,new float[]{1,0,0});
		for(int x=-1;x<=1;x+=2)wing(k,new float[]{x*0.1f*s,2.12f*s,-3.75f*s},new float[]{x*0.95f*s,2.12f*s,-3.85f*s},0.42f*s,0.32f*s,0.09f,new float[]{0,1,0});
		k.mesh(Primitives3D.sphere(1,24,12),new float[]{0,2.78f*s,0.45f*s},Math3D.quatIdentity(),new float[]{0.52f*s,0.34f*s,1.15f*s});
		k.slot(2).cylinder(0,2.95f*s,0.9f*s,0.10f*s,0.42f*s,14).rod(new float[]{0.22f*s,2.82f*s,-0.45f*s},new float[]{0.30f*s,2.90f*s,-0.95f*s},0.12f*s,14).rod(new float[]{-0.22f*s,2.82f*s,-0.45f*s},new float[]{-0.30f*s,2.90f*s,-0.95f*s},0.12f*s,14);
		// the skids
		for(int x=-1;x<=1;x+=2){
			float sx=x*1.02f*s;
			k.bent(10,new float[]{sx,0.30f*s,2.85f*s,0.05f*s},new float[]{sx,0.12f*s,2.60f*s,0.05f*s},new float[]{sx,0.05f*s,2.25f*s,0.05f*s},new float[]{sx,0.05f*s,-0.95f*s,0.05f*s});
			for(float z:new float[]{1.55f,-0.10f})k.bent(8,new float[]{x*0.35f*s,0.70f*s,z*s,0.045f*s},new float[]{x*0.78f*s,0.52f*s,z*s,0.045f*s},new float[]{sx,0.05f*s,z*s,0.045f*s});
		}
		k.slot(4).ball(0,0.62f*s,2.35f*s,0.11f*s,1,0.8f,1,12);
		Presets3D.Made m=made(k,"glass/tinted","plastic/black","paint/white","light/headlight");
		Kit3D rk=new Kit3D();
		rk.turn(0,-0.05f*s,0,18,0,0,0.20f*s,0,0.20f*s,0.10f*s,0.12f*s,0.20f*s,0,0.24f*s);
		for(int i=0;i<4;i++){ double a=PI2*i/4; rk.rod(new float[]{0,0.06f*s,0},new float[]{sin(a)*0.55f*s,0.06f*s,cos(a)*0.55f*s},0.045f*s,8); blade(rk.b,a,0.45f*s,l*0.48f,0.27f*s,0.028f*s,0.06f*s,0.10f); }
		Presets3D.Part q=new Presets3D.Part("rotor","Rotor",0,null,new float[]{0,3.36f*s,0.9f*s},NONE,rk.mesh(),"plastic/black",false);
		q.spinAxis='y'; m.parts.add(q);
		Kit3D tk=new Kit3D(),tb=new Kit3D();
		tb.turn(0,-0.06f*s,0,14,0,0,0.10f*s,0,0.10f*s,0.12f*s,0,0.14f*s);
		for(int i=0;i<3;i++)blade(tb.b,PI2*i/3,0.08f*s,0.72f*s,0.15f*s,0.02f*s,0,0.18f);
		tk.mesh(tb.mesh(),NONE,Math3D.quatAxisAngle(0,0,1,-90),ONE);
		Presets3D.Part tp=new Presets3D.Part("tailrotor","Tail Rotor",0,null,new float[]{0.22f*s,2.42f*s,-4.95f*s},NONE,tk.mesh(),"plastic/black",false);
		tp.spinAxis='x'; m.parts.add(tp);
		return m;
	}
	private static void blade(MeshBuilder3D b,double turn,float from,float to,float wide,float thick,float y,float twist){
		int n=6,m=8; int[][] g=new int[n+1][m+1]; float s=sin(turn),c=cos(turn),st=sin(twist),ct=cos(twist);
		for(int i=0;i<=n;i++){
			float t=(float)i/n,rr=mix(from,to,t),w=wide/2*(i==0?0.45f:i==n?0.8f:1),h=thick*(1-0.3f*t),yy=y-(to-from)*0.035f*t*t;
			for(int j=0;j<=m;j++){ double a=PI2*j/m; float p=cos(a)*w,q=sin(a)*h,nu=cos(a)*h,nv=sin(a)*w,l=(float)Math.hypot(nu,nv); g[i][j]=b.vertex(s*rr+c*(p*ct-q*st),yy+p*st+q*ct,c*rr-s*(p*ct-q*st),c*nu/l,nv/l,-s*nu/l,t,(float)j/m); }
			if(i>0)for(int j=0;j<m;j++){ float[] f=b.normal(g[i][j]),e=b.normal(g[i][j+1]); b.quad(g[i-1][j],g[i-1][j+1],g[i][j+1],g[i][j],f[0]+e[0],f[1]+e[1],f[2]+e[2]); }
		}
		int e=b.vertex(s*to,y-(to-from)*0.035f,c*to,s,0,c,1,0); for(int j=0;j<m;j++)b.triangleFacing(e,g[n][j],g[n][j+1],s,0,c);
	}
	static Presets3D.Made rocket(Recipe3D r){
		float h=r.number("height"),q=h*0.066f;
		Kit3D k=new Kit3D();
		float[] body=new float[2*13];
		for(int i=0;i<13;i++){ float t=i/12f; body[i*2]=q*(0.74f+0.30f*(float)Math.sin(Math.PI*(0.12f+0.62f*t))); body[i*2+1]=h*mix(0.085f,0.70f,t); }
		k.turn(0,0,0,40,body);
		float rt=body[24];
		k.slot(1);
		float[] nose=new float[2*12];
		for(int i=0;i<12;i++){ float t=i/11f; nose[i*2]=i==11?0:rt*(float)Math.pow(1-Math.pow(t,1.75),0.88); nose[i*2+1]=h*mix(0.70f,0.965f,t); }
		k.turn(0,0,0,40,nose); k.turn(0,h*0.955f,0,10,q*0.10f,0,q*0.05f,h*0.012f,q*0.03f,h*0.042f,0,h*0.045f);
		k.turn(0,0,0,40,body[4]*1.004f,body[5],body[4]*1.012f,body[5]+h*0.002f,body[6]*1.012f,body[7]-h*0.012f,body[6]*1.004f,body[7]-h*0.010f);
		// fins swept back with feet, on which it stands
		for(int i=0;i<4;i++){
			double a=Math.PI/2*i+Math.PI/4; float s=sin(a),c=cos(a); MeshBuilder3D b=k.b;
			float[] o={0.80f,0.285f, 1.35f,0.245f, 1.95f,0.155f, 2.25f,0.055f, 2.30f,0, 2.08f,0, 1.90f,0.045f, 1.50f,0.090f, 0.80f,0.105f}; int n=o.length/2;
			for(int f=-1;f<=1;f+=2){
				int[] v=new int[n]; for(int j=0;j<n;j++){ float e=q*o[j*2],th=q*0.075f*(1-0.55f*(o[j*2]-0.8f)/1.5f); v[j]=b.vertex(s*e+c*th*f,h*o[j*2+1],c*e-s*th*f,c*f,0,-s*f,o[j*2],o[j*2+1]); }
				int[][] t={{0,1,8},{1,7,8},{1,2,7},{2,6,7},{2,3,6},{3,5,6},{3,4,5}};
				for(int[] x:t)b.triangleFacing(v[x[0]],v[x[1]],v[x[2]],c*f,0,-s*f);
			}
			for(int j=0;j<n;j++){
				int e=(j+1)%n; float ax=q*o[j*2],ay=h*o[j*2+1],bx=q*o[e*2],by=h*o[e*2+1],nx=by-ay,ny=-(bx-ax),l=(float)Math.hypot(nx,ny); nx/=-l; ny/=-l;
				float t0=q*0.075f*(1-0.55f*(o[j*2]-0.8f)/1.5f),t1=q*0.075f*(1-0.55f*(o[e*2]-0.8f)/1.5f);
				int p0=b.vertex(s*ax+c*t0,ay,c*ax-s*t0,s*nx,ny,c*nx,0,0),p1=b.vertex(s*bx+c*t1,by,c*bx-s*t1,s*nx,ny,c*nx,1,0),p2=b.vertex(s*bx-c*t1,by,c*bx+s*t1,s*nx,ny,c*nx,1,1),p3=b.vertex(s*ax-c*t0,ay,c*ax+s*t0,s*nx,ny,c*nx,0,1);
				b.quad(p0,p1,p2,p3,s*nx,ny,c*nx);
			}
		}
		k.slot(2).turn(0,0,0,32,q*0.50f,h*0.025f,q*0.66f,h*0.022f,q*0.60f,h*0.045f,q*0.50f,h*0.066f,q*0.56f,h*0.075f,q*0.80f,h*0.086f);
		k.turn(0,0,0,32,q*0.45f,h*0.070f,q*0.62f,h*0.024f); 
		// round windows with rims
		for(int i=0;i<2;i++){
			float y=h*(0.585f-0.095f*i),o=k3(body,y),g=q*(i==0?0.34f:0.25f); float[] t=Math3D.quatAxisAngle(1,0,0,90);
			k.slot(3).mesh(Shapes3D.torus(g,g*0.32f,28,10),new float[]{0,y,o*0.985f},t,ONE); k.slot(4).mesh(Primitives3D.sphere(1,20,10),new float[]{0,y,o*0.965f},Math3D.quatIdentity(),new float[]{g,g,g*0.28f});
		}
		return made(k,"paint/red","plastic/black","metal/silver","glass/tinted");
	}
	/** the radius of a turned outline at a height */
	private static float k3(float[] rh,float y){ for(int i=0;i+3<rh.length;i+=2)if(y<=rh[i+3])return mix(rh[i],rh[i+2],clamp((y-rh[i+1])/(rh[i+3]-rh[i+1]))); return rh[rh.length-2]; }
}
