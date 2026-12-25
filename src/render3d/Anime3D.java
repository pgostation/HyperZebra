import java.util.Map;

/**
 * The head of figure/human with "face anime" (3D-MODELER-SPEC-ja.md §19.2): a face drawn as a Japanese cartoon's - a small
 * pointed chin, tall eyes with an iris in tones behind lids that close to a line, a mouth that is a line until it opens -
 * and hair in large tufts with a band of light. It is a {@link Head3D.Parts} like the natural head (the same units, slots
 * and expressions), so the body, the clothes, the hats and the motions are the same. The light on it is smoother than its
 * shape ({@link #soft}): a toon light then falls in one clean shadow, not in patches.
 */
final class Anime3D {
	private Anime3D(){}

	/** an eye's middle, its half width, how far its lids are above and below */
	static final float EX=0.150f,EY=-0.120f,EW=0.096f,HU=0.088f,HL=0.076f;
	/** the mouth's height and half width */
	private static final float MY=-0.340f,MW=0.052f;
	/** how far behind the eye's front it turns */
	static final float DEEP=0.16f;
	private static final float BROW=0.052f;

	private static float[] v(float x,float y,float z){ return new float[]{x,y,z}; }

	private static final Sculpt3D.Blob FACE=face();
	private static Sculpt3D.Blob face(){
		Sculpt3D.Blob b=new Sculpt3D.Blob();
		b.lump(v(0,0.105f,-0.055f),0.345f,0.39f,0.425f,0,0);          // the skull (as the natural one: hats fit)
		b.lump(v(0,-0.13f,0.060f),0.295f,0.31f,0.285f,0.12f,0);
		for(int s=-1;s<=1;s+=2){
			b.limb(v(s*0.180f,-0.225f,0.05f),v(s*0.040f,-0.425f,0.185f),0.088f,0.052f,0.10f,0); // the jaw, to a point
			b.lump(v(s*0.145f,-0.245f,0.175f),0.100f,0.100f,0.100f,0.12f,0);  // cheeks
		}
		b.lump(v(0,-0.436f,0.215f),0.040f,0.040f,0.042f,0.06f,0);     // the chin
		for(int s=-1;s<=1;s+=2)b.hollow(v(s*(EX+0.01f),EY+0.01f,0.440f),0.120f,0.100f,0.085f,0.08f);
		b.limb(v(0,-0.140f,0.350f),v(0,-0.222f,0.372f),0.006f,0.013f,0.035f,0); // the nose: a point
		return b;
	}
	private static float front(float x,float y){
		float z=0.62f;
		for(int i=0;i<60;i++){ float d=FACE.at(x,y,z); if(Math.abs(d)<2e-4f)break; z-=d*0.8f; if(z<0)return 0; }
		return z;
	}
	/** the light's normal on the face: nearly flat before the cheeks, then quickly round, and a little upward - a shadow
	 *  stays at the side, and light from half a right angle (the skies' own sun) leaves the front clear */
	private static float[] soft(float x,float y,float z){
		float a=Math.abs(x)+0.085f*Sculpt3D.smooth(-0.16f,-0.42f,y)-0.022f*Sculpt3D.smooth(-0.02f,-0.12f,y)*(1-Sculpt3D.smooth(-0.16f,-0.30f,y)),turn=0.08f*a+0.42f*Sculpt3D.smooth(0.12f,0.36f,a);
		return Figure3D.unit(v(Math.signum(x)*turn,(y+0.10f)*0.08f+0.075f,Math.max(z,-0.1f)*0.8f+0.24f));
	}

	// ================================================================== the eyes' lines (s: -1 the nose's side, 1 the temple's)

	private static float upper(float s){ float a=Math.max(0,1-(float)Math.pow(Math.abs(s),2.6)); return EY+0.010f*s+HU*(float)Math.pow(a,0.62)+0.006f*s*a; }
	private static float lower(float s){ float a=Math.max(0,1-(float)Math.pow(Math.abs(s),2.8)); return EY+0.010f*s-HL*(float)Math.pow(a,0.70); }
	/** the line the lids meet on */
	private static float shut(float s){ return EY-0.018f-0.034f*(1-s*s)+0.012f*s; }
	private static float part(float x){ return Math.max(-0.999f,Math.min(0.999f,(Math.abs(x)-EX)/EW)); }
	private static float opening(float x,float y,float z){
		if(z<0.10f)return -0.2f;
		float s=(Math.abs(x)-EX)/EW;
		if(Math.abs(s)>=1)return -(float)Math.hypot((Math.abs(s)-1)*EW,y-EY-0.010f*Math.signum(s));
		return Math.min(upper(s)-y,y-lower(s));
	}
	private static final String[] LIDS={"blink","smile","surprised","angry"};
	private static float upperMove(String e,float t){
		switch(e){ case "blink": return shut(t)-upper(t); case "smile": return -0.010f*(1-t*t); case "surprised": return 0.012f*(1-t*t);
			default: return -(0.030f-0.022f*t)*(1-t*t*0.7f); }
	}
	private static float lowerMove(String e,float t){
		switch(e){ case "blink": return shut(t)-lower(t); case "smile": return 0.030f*(1-t*t); case "surprised": return -0.006f*(1-t*t); default: return 0.008f*(1-t*t); }
	}
	/** the skin near an eye going with its lids */
	private static void lids(Head3D.Parts o,int i){
		float x=o.p[i*3],y=o.p[i*3+1],z=o.p[i*3+2],s=(Math.abs(x)-EX)/EW;
		if(z<0.08f||Math.abs(s)>1.4f)return;
		float t=part(x),u=upper(t),l=lower(t),side=1-Sculpt3D.smooth(1.0f,1.4f,Math.abs(s));
		boolean up=y>(u+l)/2;
		float near=up?1-Sculpt3D.smooth(0,0.26f,y-u):1-Sculpt3D.smooth(0,0.10f,l-y);
		if(near*side<=0)return;
		for(String e:LIDS){
			float d=(up?upperMove(e,t):lowerMove(e,t))*near*side;
			if(e.equals("angry")||e.equals("surprised")||e.equals("blink")||e.equals("smile"))slide(o,e,i,0,d);
		}
	}
	/** A place moved over the face, as far before it as it was */
	private static void slide(Head3D.Parts o,String name,int i,float dx,float dy){
		if(Math.abs(dx)+Math.abs(dy)<1e-6f)return;
		float x=o.p[i*3],y=o.p[i*3+1];
		o.move(name,i,dx,dy,front(x+dx,y+dy)-front(x,y));
	}

	// ================================================================== the face

	static void face(Head3D.Parts o,boolean hair,boolean low){
		o.anime=true;
		o.ballX=EX; o.ballY=EY; o.ballZ=front(EX,EY)-DEEP;
		int cols=low?28:52,rows=low?22:44;
		float[] turn=new float[cols],height=new float[rows];
		for(int i=0;i<cols;i++){ float u=(i-cols/2f)/(cols/2f); turn[i]=(float)Math.PI*(0.42f*u+0.58f*u*u*u); }
		for(int k=0;k<rows;k++){ float u=-1+2f*k/(rows-1); height[k]=k==0?-1.5708f:k==rows-1?1.5708f:(u*(0.55f+0.45f*u*u)*1.5708f-0.30f*(1-u*u)); }
		Sculpt3D.Surface s=Sculpt3D.rays(FACE,v(0,-0.02f,0),turn,height,0.75f,low?0.04f:0.022f);
		if(hair)s.drop((x,y,z)->y-Head3D.line(x,z,false)-0.10f);
		s.drop(Anime3D::opening);
		s.paint((x,y,z)->z<0.1f?-0.1f:0.150f-(float)Math.hypot((Math.abs(x)-EX)*1.05f,y-EY),1); // (round the eyes: no outline seen through them)
		s.tidy().normals(0.01f);
		s.hem(0.035f,(x,y,z)->z>0.1f&&y>EY-0.16f&&y<EY+0.16f?1:-1);
		int from=o.vc;
		o.add(s,new int[]{Head3D.SKIN,Head3D.SKIN_PLAIN});
		for(int i=from;i<o.vc;i++){
			float x=o.p[i*3],y=o.p[i*3+1],z=o.p[i*3+2]; float[] n=soft(x,y,z);
			System.arraycopy(n,0,o.n,i*3,3);
			lids(o,i);
			if(z>0.05f){ // the chin going down with the mouth
				float jaw=Sculpt3D.smooth(MY,-0.42f,y)*Sculpt3D.smooth(0.05f,0.2f,z)*(1-Sculpt3D.smooth(0.10f,0.22f,Math.abs(x)));
				o.move("open",i,0,-0.026f*jaw,-0.004f*jaw); o.move("surprised",i,0,-0.018f*jaw,-0.003f*jaw);
			}
		}
		for(int side=0;side<2;side++)eye(o,side,low);
		mouth(o,low);
		Head3D.plainEars(o,low);
	}

	/** a flat piece before (or behind) the face: rows of places, joined */
	private interface Place { float[] at(float u,float w); }
	private static int sheet(Head3D.Parts o,int cols,int rows,Place f,float off,int slot){
		int m=o.vc;
		for(int i=0;i<=cols;i++)for(int k=0;k<=rows;k++){
			float[] p=f.at((float)i/cols,(float)k/rows); float z=front(p[0],p[1])+off; float[] n=soft(p[0],p[1],z);
			o.vertex(p[0],p[1],z,n[0],n[1],n[2]);
		}
		for(int i=0;i<cols;i++)for(int k=0;k<rows;k++){ int a=m+i*(rows+1)+k,b=a+rows+1; o.facing(a,b,b+1,slot); o.facing(a,b+1,a+1,slot); }
		return m;
	}

	private static void eye(Head3D.Parts o,int side,boolean low){
		float sg=side==0?1:-1;
		// ---- the white, a little behind the lids, in the lash's shadow at the top
		sheet(o,low?6:14,low?2:3,(u,w)->{ float s=-1.04f+2.08f*u,e=Math.max(-0.99f,Math.min(0.99f,s)),lo=lower(e)-0.010f; return v(sg*(EX+s*EW),lo+(upper(e)+0.010f-lo)*w,0); },-0.024f,Head3D.WHITE);
		// ---- the iris: tall, dark above and round it, light below; on the eye's bone
		float rx=0.066f,ry=0.086f,cx=EX-0.006f,cy=EY+0.004f;
		int seg=low?14:30,rings=low?3:7;
		Sculpt3D.Surface s=new Sculpt3D.Surface(); s.cell=0.012f; s.field=(x,y,z)->0;
		s.vertex(0,0,0);
		for(int k=1;k<=rings;k++)for(int i=0;i<seg;i++){ double a=Math.PI*2*i/seg; float r=(float)k/rings; s.vertex((float)Math.cos(a)*r*rx,(float)Math.sin(a)*r*ry,0); }
		for(int i=0;i<seg;i++){
			int j=(i+1)%seg;
			s.triangle(0,1+i,1+j,0);
			for(int k=1;k<rings;k++){ int a=1+(k-1)*seg,b=a+seg; s.triangle(a+i,b+i,b+j,0); s.triangle(a+i,b+j,a+j,0); }
		}
		// (x here is as seen: the lights are on the same side in both eyes)
		s.paint((x,y,z)->0.030f-(float)Math.hypot(x*0.95f,(y+0.050f)*1.15f),1);                                     // the light below
		s.paint((x,y,z)->Math.max((float)Math.hypot(x/rx,y/ry)-0.88f,(y-0.026f)/ry+0.25f*x*x/(rx*rx)),2);           // the rim, the dark above
		s.paint((x,y,z)->1-(float)Math.hypot(x/0.025f,(y-0.002f)/0.036f),3);                                        // the pupil
		s.paint((x,y,z)->1-(float)Math.hypot((x-0.024f)/0.017f,(y-0.040f)/0.022f),4);                               // the lights in it
		s.paint((x,y,z)->1-(float)Math.hypot((x+0.026f)/0.009f,(y+0.034f)/0.011f),4);
		s.tidy();
		int m=o.vc,t0=o.tc; int[] slots={Head3D.IRIS,Head3D.IRIS_LIGHT,Head3D.IRIS_DARK,Head3D.PUPIL,Head3D.WHITE};
		for(int i=0;i<s.vc;i++){
			float x=sg*cx+s.p[i*3],y=cy+s.p[i*3+1],z=front(sg*cx,cy)-0.013f-0.55f*s.p[i*3]*s.p[i*3]-0.35f*s.p[i*3+1]*s.p[i*3+1];
			// (never before the lids where the face turns away)
			z=Math.min(z,front(x,y)-0.007f); z=Math.max(z,front(x,y)-0.021f);
			float[] n=soft(x,y,z); int q=o.vertex(x,y,z,n[0],n[1],n[2]); o.with[q]=side+1;
		}
		for(int t=0;t<s.tc;t++)o.facing(m+s.tri[t*3],m+s.tri[t*3+1],m+s.tri[t*3+2],slots[s.slot[t]]);
		// ---- the lashes: thick above, to a flick at the temple; a thin line under the outer half
		int seg2=low?8:18;
		int a=sheet(o,seg2,1,(u,w)->{
			float s2=-0.97f+2.17f*u,e=Math.max(-0.97f,Math.min(0.97f,s2)),past=Math.max(0,s2-0.97f);
			float wide=(0.007f+0.021f*Sculpt3D.smooth(-1,0.55f,s2))*(1-0.85f*Sculpt3D.smooth(0.85f,1.2f,s2));
			return v(sg*(EX+s2*EW),upper(e)-0.10f*past+0.12f*past*w-0.005f+w*wide,0);
		},0.006f,Head3D.LASH);
		for(int i=a;i<o.vc;i++){ float t=part(o.p[i*3]); for(String e:LIDS)slide(o,e,i,0,upperMove(e,t)*(e.equals("blink")&&(i-a)%2==1?1.04f:1)); }
		a=sheet(o,low?4:9,1,(u,w)->{ float s2=0.05f+0.92f*u,wide=0.0065f*(float)Math.sin(Math.PI*(0.15f+0.75f*u)); return v(sg*(EX+s2*EW),lower(s2)-(1-w)*wide+0.001f,0); },0.0055f,Head3D.LASH);
		for(int i=a;i<o.vc;i++){ float t=part(o.p[i*3]); for(String e:LIDS)slide(o,e,i,0,lowerMove(e,t)); }
		// ---- the fold above the lid
		a=sheet(o,low?5:12,1,(u,w)->{ float s2=-0.62f+1.30f*u,wide=0.0050f*(float)Math.sin(Math.PI*(0.08f+0.86f*u)); return v(sg*(EX+s2*EW),upper(s2)+0.036f+0.006f*s2+w*wide,0); },0.0045f,Head3D.BROW);
		for(int i=a;i<o.vc;i++){ float t=part(o.p[i*3]); for(String e:LIDS)slide(o,e,i,0,upperMove(e,t)*(e.equals("blink")?0.62f:1)); }
		// ---- the eyebrow
		a=sheet(o,low?6:12,1,(u,w)->{
			float x=0.062f+0.180f*u,y=BROW+0.026f*(float)Math.sin(Math.PI*Math.pow(u,1.1)*0.80)-0.010f*u,wide=0.0155f*(u<0.15f?0.55f+3*u:1-0.85f*(float)Math.pow((u-0.15f)/0.85f,1.7));
			return v(sg*x,y+(w-0.5f)*wide,0);
		},0.006f,Head3D.BROW);
		for(int i=a;i<o.vc;i++){
			float u=((i-a)/2)/(float)(low?6:12);
			slide(o,"angry",i,-sg*0.010f*(1-u),-0.040f+0.052f*u); slide(o,"surprised",i,0,0.036f); slide(o,"smile",i,0,0.008f); slide(o,"blink",i,0,-0.006f);
		}
	}

	private static void mouth(Head3D.Parts o,boolean low){
		int seg=low?6:14;
		// ---- the inside: nothing until the mouth opens; the tongue in its lower part
		int a=sheet(o,seg,3,(u,w)->{ float q=-1+2*u; return v(q*MW,line(q),0); },0.0045f,Head3D.MOUTH);
		for(int t=o.tc-seg*6;t<o.tc;t++)if(((t-(o.tc-seg*6))/2)%3==0)o.slot[t]=Head3D.LIP;
		for(int i=a;i<o.vc;i++){
			int k=(i-a)%4; float q=-1+2f*((i-a)/4)/seg,w=1-k/3f,round=(float)Math.sqrt(Math.max(0,1-q*q));
			if(k==0)w=1; else w=k==1?0.58f:k==2?0.25f:0;
			opened(o,i,q,w*round);
		}
		// ---- the line
		a=sheet(o,seg,1,(u,w)->{ float q=-1+2*u; return v(q*MW*1.03f,line(q)+(w-0.5f)*0.0072f*(1-0.75f*q*q),0); },0.0065f,Head3D.LASH);
		for(int i=a;i<o.vc;i++)opened(o,i,-1+2f*((i-a)/2)/seg,0);
	}
	private static float line(float q){ return MY+0.0075f*q*q-0.003f*(float)Math.cos(q*5); }
	/** the mouth's moves at a part q across it, w: how far down with the lower lip */
	private static void opened(Head3D.Parts o,int i,float q,float w){
		float x=o.p[i*3];
		slide(o,"open",i,x*0.10f,0.012f*(1-q*q)-0.086f*w);
		slide(o,"surprised",i,-x*0.42f,0.014f*(1-q*q)-0.066f*w);
		slide(o,"smile",i,x*0.38f,0.016f*q*q-0.008f*(1-q*q)-0.004f*w);
		slide(o,"angry",i,x*0.05f,-0.018f*q*q+0.010f*(1-q*q));
	}

	// ================================================================== hair

	/** Tufts and the cap gathered, then lit and banded together */
	private static final class Hair {
		final Sculpt3D.Surface s=new Sculpt3D.Surface();
		final boolean low;
		/** how thick the tufts are (under a hat: thin) */
		final float thick;
		/** the places of tied tails: lit by their own shape */
		final java.util.BitSet own=new java.util.BitSet();
		/** how round a tuft's end is */
		float end=1.9f;
		/** whether the light is drawn on it (not under a hat) */
		boolean shine,tied;
		Hair(boolean low,float thick){ this.low=low; this.thick=thick; s.cell=0.03f; s.field=(x,y,z)->0; }
		/** A tuft: wide and thin, round outside, to a sharp point; root: how wide it starts */
		void tuft(float[][] path,float w,float t,float root,float full){
			int n=path.length,sides=low?5:8,m=s.vc; float[][] mid=path,across=new float[n][],away=new float[n][]; float[] wide=new float[n],high=new float[n];
			for(int i=0;i<n;i++){
				float u=(float)i/(n-1);
				float[] d=Figure3D.unit(Figure3D.sub(path[Math.min(n-1,i+1)],path[Math.max(0,i-1)]));
				float[] out=Figure3D.unit(v(path[i][0],Math.max(0,path[i][1]-0.05f)*0.9f,path[i][2]+0.04f));
				float[] side=Figure3D.unit(Figure3D.cross(d,out)); out=Figure3D.cross(side,d);
				float k=u<full?Sculpt3D.mix(root,1,Sculpt3D.smooth(0,full,u)):Math.max(0.015f,1-(float)Math.pow((u-full)/(1-full),end));
				across[i]=side; away[i]=out; wide[i]=w*k; high[i]=t*(0.25f+0.75f*k);
				for(int q=0;q<sides;q++){
					double g=Math.PI*2*q/sides; float cs=(float)Math.cos(g),sn=(float)Math.sin(g),rw=w*k,rt=t*(0.25f+0.75f*k)*(k<0.05f?0.2f:1)*(sn<0?0.35f:1);
					s.vertex(path[i][0]+side[0]*cs*rw+out[0]*sn*rt,path[i][1]+side[1]*cs*rw+out[1]*sn*rt,path[i][2]+side[2]*cs*rw+out[2]*sn*rt);
				}
			}
			for(int i=0;i+1<n;i++)for(int q=0;q<sides;q++){ int j=(q+1)%sides,a=m+i*sides,b=a+sides; s.triangle(a+q,b+j,a+j,0); s.triangle(a+q,b+q,b+j,0); }
			if(shine)light(mid,across,away,wide,high,tied);
		}
		/** The light on a tuft: a leaf across it, where it goes down past the crown's height (a tied tail: a little below its tie) */
		private void light(float[][] mid,float[][] across,float[][] away,float[] wide,float[] high,boolean tied){
			int n=mid.length;
			float a0=(float)Math.atan2(mid[n/2][0],mid[n/2][2]+0.04f),c=tied?mid[0][1]-0.36f:0.262f+0.016f*(float)Math.cos(a0*2);
			for(int i=0;i+1<n;i++){
				float drop=mid[i][1]-mid[i+1][1],len=Figure3D.lengthOf(Figure3D.sub(mid[i+1],mid[i]));
				if(mid[i][1]<c||mid[i+1][1]>=c||drop<0.45f*len)continue;
				float mark=i+(mid[i][1]-c)/drop,vary=Math.abs((a0*2.7f)%1),h=(tied?0.110f:0.050f+0.045f*vary)/len; // (some long, some short)
				int cols=low?4:8,m=s.vc;
				for(int q=0;q<=cols;q++)for(int k=0;k<3;k++){
					float r=-1+2f*q/cols,u=mark+h*(k==0?-0.42f*(1-r*r):k==1?0.15f*(1-r*r):(float)Math.pow(1-Math.abs(r),1.15));
					u=Math.max(0,Math.min(n-1.001f,u));
					int j=(int)u; float f=u-j; double g=Math.PI/2-r*1.12;
					float rw=Sculpt3D.mix(wide[j],wide[j+1],f)*(float)Math.cos(g),rt=Sculpt3D.mix(high[j],high[j+1],f)*(float)Math.sin(g)+0.0035f;
					float[] p=new float[3];
					for(int e=0;e<3;e++)p[e]=Sculpt3D.mix(mid[j][e],mid[j+1][e],f)+Sculpt3D.mix(across[j][e],across[j+1][e],f)*rw+Sculpt3D.mix(away[j][e],away[j+1][e],f)*rt;
					s.vertex(p[0],p[1],p[2]);
				}
				for(int q=0;q<cols;q++)for(int k=0;k<2;k++){ int a=m+q*3+k,b=a+3; leaf(a,b,b+1,away[i]); leaf(a,b+1,a+1,away[i]); }
				return;
			}
		}
		private void leaf(int a,int b,int c,float[] out){
			float[] g=Figure3D.cross(Figure3D.sub(s.at(b),s.at(a)),Figure3D.sub(s.at(c),s.at(a)));
			if(g[0]*out[0]+g[1]*out[1]+g[2]*out[2]<0)s.triangle(a,c,b,1); else s.triangle(a,b,c,1);
		}
		void lay(float w,float t,float... k){ // (turn, height, lift for each place)
			float[][] p=new float[k.length/3][];
			for(int i=0;i<p.length;i++)p[i]=Head3D.plainOver(k[i*3],k[i*3+1],k[i*3+2]);
			tuft(Head3D.curve(low?5:9,p),w,t*thick,0.75f,0.35f);
		}
		/** A tied tail's strand: narrow where it is tied */
		void tail(float w,float t,float[]... k){ int m=s.vc; tied=true; tuft(Head3D.curve(low?7:13,k),w,t*thick,0.38f,0.25f); tied=false; own.set(m,s.vc); }
		void hang(float w,float t,float[]... k){ tuft(Head3D.curve(low?7:13,k),w,t*thick,0.70f,0.40f); }
		void put(Head3D.Parts o){
			// normals: the shape's, more than half of them the head's own roundness
			float[] n=new float[s.vc*3];
			for(int t=0;t<s.tc;t++){
				int a=s.tri[t*3],b=s.tri[t*3+1],c=s.tri[t*3+2];
				float[] g=Figure3D.cross(Figure3D.sub(s.at(b),s.at(a)),Figure3D.sub(s.at(c),s.at(a)));
				for(int i=0;i<3;i++)for(int q=0;q<3;q++)n[s.tri[t*3+i]*3+q]+=g[q];
			}
			int m=o.vc;
			for(int i=0;i<s.vc;i++){
				float[] g=Figure3D.unit(v(n[i*3],n[i*3+1],n[i*3+2])),p=s.at(i),r=Figure3D.unit(v(p[0],p[1]>0?(p[1]-0.02f)*0.9f:0,p[2]+0.05f));
				float k=own.get(i)?0.10f:g[0]*r[0]+g[1]*r[1]+g[2]*r[2]<-0.2f?0.2f:0.62f; // (the underside keeps its own)
				g=Figure3D.unit(v(g[0]*(1-k)+r[0]*k,g[1]*(1-k)+r[1]*k,g[2]*(1-k)+r[2]*k));
				int q=o.vertex(p[0],p[1],p[2],g[0],g[1],g[2]);
				o.hang[q]=Sculpt3D.smooth(-0.20f,-0.75f,p[1]);
			}
			for(int t=0;t<s.tc;t++)o.triangle(m+s.tri[t*3],m+s.tri[t*3+1],m+s.tri[t*3+2],s.slot[t]==1?Head3D.HAIR_LIGHT:Head3D.HAIR);
		}
		private static float line(float x,float z,boolean drawn){
			float l=Head3D.line(x,z,drawn);
			return drawn?l-0.13f*Sculpt3D.smooth(0.02f,-0.16f,z)*Sculpt3D.smooth(-0.40f,-0.25f,z):l;
		}
		/** the hair on the skull, under the tufts */
		void cap(boolean drawn,float volume){
			int cols=low?20:40,rows=low?8:12;
			float[] turn=new float[cols],height=new float[rows];
			for(int i=0;i<cols;i++)turn[i]=(float)(Math.PI*2*i/cols-Math.PI);
			for(int k=0;k<rows;k++)height[k]=k==rows-1?1.5708f:-0.95f+(1.5708f+0.95f)*(float)Math.pow((float)k/(rows-1),0.9);
			Sculpt3D.Surface c=Sculpt3D.rays((x,y,z)->Head3D.plainSkull(x,y,z)-0.006f-volume*Sculpt3D.smooth(-0.01f,0.17f,y-line(x,z,drawn)),v(0,0.05f,-0.04f),turn,height,0.75f,0.05f);
			c.drop((x,y,z)->line(x,z,drawn)-y);
			c.tidy();
			int m=s.vc;
			for(int i=0;i<c.vc;i++)s.vertex(c.p[i*3],c.p[i*3+1],c.p[i*3+2]);
			for(int t=0;t<c.tc;t++)s.triangle(m+c.tri[t*3],m+c.tri[t*3+1],m+c.tri[t*3+2],0);
		}
	}

	static void hair(Head3D.Parts o,String style,boolean hat,long seed,boolean low){
		if(style.equals("none"))return;
		Hair h=new Hair(low,hat?0.45f:1); h.shine=!hat;
		Recipe3D.Rng rng=new Recipe3D.Rng(seed);
		boolean shortHair=style.equals("short")||style.equals("spiky"),drawn=style.equals("ponytail")||style.equals("bun")||style.equals("twintails");
		float top=hat?30:74,up=hat?0.004f:0.060f,puff=hat?0.022f:0.088f;
		h.cap(!shortHair,hat?0.010f:0.058f);
		// ---- the fringe
		if(shortHair){
			float[] at={-66,-46,-28,-9,8,27,47,67},tip={-14,-1,5,-6,7,-3,3,-13},lean={-3,9,7,8,-5,7,-6,3};
			for(int i=0;i<at.length;i++)
				h.lay(0.074f,0.042f,at[i]*0.45f-8,top,up,at[i]*0.75f-3,top*0.62f,puff+0.012f,at[i]+lean[i]*0.4f,24,puff+0.010f,at[i]+lean[i],tip[i],puff-0.022f);
		}else{
			float[] at={-60,-40,-21,-3,15,35,57},tip={-15,-4,1,-7,2,-3,-15},lean={-2,4,4,3,-4,-4,2};
			for(int i=0;i<at.length;i++)
				h.lay(0.082f,0.040f,at[i]*0.45f,top,up,at[i]*0.75f,top*0.62f,puff,at[i]+lean[i]*0.4f,24,puff,at[i]+lean[i],tip[i],puff-0.030f);
		}
		// ---- before the ears
		for(int s=-1;s<=1;s+=2){
			if(shortHair){
				h.lay(0.060f,0.036f,s*62,top*0.65f,up,s*72,30,puff,s*78,5,puff-0.02f,s*80,-26,0.034f);
				h.lay(0.070f,0.036f,s*82,top*0.65f,up,s*92,32,puff,s*98,4,puff-0.01f,s*102,-24,0.050f);
			}else{
				h.hang(0.060f,0.036f,Head3D.plainOver(s*58,top*0.7f,up),Head3D.plainOver(s*72,26,puff-0.012f),v(s*0.352f,-0.16f,0.145f),v(s*0.318f,-0.36f,0.175f),v(s*0.285f,-0.56f,0.165f));
				if(!drawn)h.hang(0.085f,0.040f,Head3D.plainOver(s*74,top*0.7f,up),Head3D.plainOver(s*90,22,puff),v(s*0.405f,-0.16f,0.02f),v(s*0.395f,-0.34f,0.05f),style.equals("bob")?v(s*0.330f,-0.47f,0.10f):v(s*0.385f,-0.72f,0.06f));
			}
		}
		switch(style){
			case "short": case "spiky":{
				boolean spiky=style.equals("spiky")&&!hat;
				// the sides and the back in rows, each tuft's end standing off
				h.end=1.25f;
				for(int row=0;row<(hat?1:3);row++){
					int n=row==0?10:row==1?9:6;
					for(int i=0;i<n;i++){
						float a=row<2?108+(row==1?-14:0)+(144f+(row==1?28:0))*i/(n-1):60*i+20,j=rng.nextFloat();
						float h0=row==0?48:row==1?70:86,h1=row==0?-56+14*j:row==1?2+20*j:24+18*j,off=(spiky?0.15f:0.088f)*(0.6f+0.8f*j);
						if(row==2&&(a<70||a>300)){ h1=52; off*=spiky?1.1f:0.7f; }
						if(hat)h0=28;
						float turn=(i%2==0?1:-1)*(5+6*j);
						h.lay(row==0?0.078f:0.086f,0.046f,a,h0,up,a+turn*0.3f,h0*0.6f+h1*0.4f,puff+0.010f,a+turn*0.7f,h0*0.25f+h1*0.75f,puff+off*0.25f,a+turn,h1,puff-0.045f+off);
					}
				}
				break;
			}
			case "bob":
				for(int row=0;row<2;row++)for(int i=0;i<(row==0?9:8);i++){
					float a=(row==0?100:110)+(row==0?20:20)*i,ex=(float)Math.sin(a*Head3D.DEG),ez=(float)Math.cos(a*Head3D.DEG),j=rng.nextFloat(),r=row==0?0:0.022f;
					h.hang(0.115f,0.045f,Head3D.plainOver(a,row==0?40:top*0.8f,up-0.01f),Head3D.plainOver(a,14,puff+r-0.008f),v(ex*(0.405f+r),-0.14f,ez*(0.40f+r)-0.05f),v(ex*(0.395f+r),-0.32f,ez*(0.37f+r)-0.05f),v(ex*0.330f,-0.47f-0.04f*j,ez*0.30f-0.04f));
				}
				break;
			case "long":
				for(int row=0;row<2;row++)for(int i=0;i<(row==0?9:8);i++){
					float a=(row==0?96:106)+(row==0?21:21)*i,ex=(float)Math.sin(a*Head3D.DEG),ez=(float)Math.cos(a*Head3D.DEG),j=rng.nextFloat(),r=row==0?0:0.022f;
					h.hang(0.130f,0.046f,Head3D.plainOver(a,row==0?40:top*0.8f,up-0.01f),Head3D.plainOver(a,12,puff+r-0.008f),v(ex*(0.405f+r),-0.24f,ez*(0.38f+r)-0.05f),v(ex*(0.415f+r),-0.66f,-0.10f+ez*(0.28f+r)),v(ex*0.400f,-1.02f,-0.13f+ez*0.24f),v(ex*0.350f,-1.26f-0.16f*j,-0.12f+ez*0.22f));
				}
				break;
			case "twintails":
				for(int s=-1;s<=1;s+=2){
					float[] at=Head3D.plainOver(s*116,24,0.075f);
					float[] from={174,-24,174,2,174,30,172,58,146,-28,84,2,70,40,50,66};
					for(int i=0;i<from.length;i+=2)swept(h,s*from[i],from[i+1],s*116,24,up);
					Head3D.tie(o,at,v(s*1f,0.25f,-0.45f),0.062f,low);
					for(int i=0;i<4;i++){
						double g=Math.PI*2*(i+0.25)/4; float r=1,cx=(float)Math.cos(g)*r,cz=(float)Math.sin(g)*r,j=rng.nextFloat();
						h.tail(0.108f,0.078f,v(at[0]+cx*0.015f,at[1]+0.01f,at[2]+cz*0.015f),v(at[0]+s*0.115f+cx*0.045f,at[1]+0.030f+cz*0.01f,at[2]-0.045f+cz*0.045f),v(at[0]+s*0.200f+cx*0.075f,at[1]-0.26f,at[2]-0.055f+cz*0.075f),
							v(at[0]+s*0.215f+cx*0.080f,at[1]-0.72f,at[2]-0.020f+cz*0.080f),v(at[0]+s*0.160f+cx*0.075f,at[1]-1.10f-0.30f*j,at[2]+0.010f+cz*0.075f));
					}
				}
				break;
			case "ponytail":{
				float[] at=Head3D.plainOver(180,40,0.075f);
				for(int i=0;i<9;i++){ float a=76+26f*i; swept(h,a,Math.abs(a-180)>80?4:-24,180,40,up); }
				for(int s=-1;s<=1;s++)h.lay(0.110f,0.024f,s*50,76,up+0.010f,180-s*50,72,up+0.012f,180-s*12,50,up+0.004f);
				Head3D.tie(o,at,v(0,0.55f,-1),0.066f,low);
				for(int i=0;i<5;i++){
					double g=Math.PI*2*(i+0.25)/5; float r=1,cx=(float)Math.cos(g)*r,sy=(float)Math.sin(g)*r,j=rng.nextFloat();
					h.tail(0.115f,0.080f,v(at[0]+cx*0.015f,at[1]+sy*0.015f,at[2]),v(cx*0.055f,at[1]+0.075f+sy*0.030f,at[2]-0.115f),v(cx*0.095f,at[1]-0.14f+sy*0.02f,at[2]-0.235f-sy*0.070f),v(cx*0.105f,at[1]-0.62f,at[2]-0.200f-sy*0.075f),v(cx*0.080f,at[1]-1.02f-0.28f*j,at[2]-0.110f-sy*0.060f));
				}
				break;
			}
			default:{ // a bun: a ball of tufts wound round
				float[] at=Head3D.plainOver(180,46,0.135f);
				Head3D.tie(o,Head3D.plainOver(180,46,0.055f),Figure3D.unit(Figure3D.sub(at,v(0,0.05f,-0.04f))),0.090f,low);
				Render3DScene.Mesh g=Primitives3D.sphere(0.135f,low?10:20,low?6:12);
				int m=h.s.vc;
				for(int i=0;i<g.vertexCount();i++)h.s.vertex(at[0]+g.positions[i*3],at[1]+g.positions[i*3+1],at[2]+g.positions[i*3+2]);
				for(int t=0;t<g.triangleCount();t++)h.s.triangle(m+g.indices[t*3],m+g.indices[t*3+1],m+g.indices[t*3+2],0);
			}
		}
		h.put(o);
	}

	/** hair combed over the skull to where it is tied */
	private static void swept(Hair h,float a,float y,float a1,float y1,float up){
		h.lay(0.082f,0.022f,a,y,up-0.012f,a+(a1-a)*0.40f,y+(y1-y)*0.40f,up+0.004f,a+(a1-a)*0.94f,y+(y1-y)*0.94f,up);
	}

	// ================================================================== a person's own head

	/** Where a place of the head goes on this person's (the eyes' size; a boy's longer jaw and lower eyes; a child's round face) */
	static float[] place(Head3D.Look l,float x,float y,float z){
		float boy=(1-l.fem)*(1-0.7f*l.child);
		if(z>0.05f){
			for(int s=-1;s<=1;s+=2){
				float dx=x-s*EX,dy=y-EY,d=(float)Math.sqrt(dx*dx/(EW*EW)+dy*dy/(HU*HU));
				if(d<2.2f){
					float k=(1-Sculpt3D.smooth(1.05f,2.2f,d))*Sculpt3D.smooth(0.05f,0.2f,z);
					x+=dx*(l.eyes*(1-0.06f*boy)-1)*k; y+=dy*(l.eyes*(1-0.30f*boy)-1)*k;
				}
			}
		}
		if(z>-0.2f){
			float face=Sculpt3D.smooth(-0.2f,0.1f,z)*(1-Sculpt3D.smooth(0.33f,0.42f,Math.abs(x)));
			float low=1-Sculpt3D.smooth(-0.46f,-0.14f,y);
			x*=1+(0.075f*boy+0.10f*l.child*4*low*(1-low))*low*face;
			y+=(-0.022f*boy+0.030f*l.child)*(1-Sculpt3D.smooth(-0.50f,-0.24f,y))*face;
			if(boy>0&&z>0.2f){ float b=(float)Math.exp(-(y-BROW-0.01f)*(y-BROW-0.01f)/(2*0.028f*0.028f)); y+=boy*b*(0.45f*(y-BROW-0.01f)-0.014f); }
		}
		return v(x,y,z);
	}
	static float[] eye(Head3D.Look l,int side,Head3D.Parts o){
		float[] f=place(l,o.ballX,o.ballY,o.ballZ+DEEP);
		return v(side==0?f[0]:-f[0],f[1],f[2]-DEEP*l.eyes);
	}
}
