import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The head of figure/human@2 (3D-MODELER-SPEC-ja.md §19): a face carved as one surface with eyes that lie in it behind
 * lids, a mouth that opens, ears, hair as locks laid on the head, hats and glasses. It is made once for each set of hair,
 * hat and glasses at a grown-up's shape, in units of the head's height (the chin at -0.5, the crown at 0.5, the face to +z),
 * and {@link Look#place} makes it another person's: a child's (big eyes low in a round face), a woman's or an old one's, everything on
 * the head going with it. So every head has the same net, and the expressions are the same moves on each.
 */
final class Head3D {
	private Head3D(){}

	// the slots of a head's triangles
	static final int SKIN=0,LIP=1,HAIR=2,WHITE=3,IRIS=4,IRIS_DARK=5,PUPIL=6,MOUTH=7,LASH=8,BROW=9,HAT=10,HAT2=11,GLASSES=12,TIE=13,HAIR_DARK=14,IRIS_LIGHT=15,HAIR_LIGHT=16,SKIN_PLAIN=17,SLOTS=18;
	/** in the order version 1 makes them in, so an expression keeps its number */
	static final String[] EXPRESSIONS={"blink","surprised","smile","angry","open"};

	// where the eyes and the mouth are (units of the head)
	private static final float EX=0.152f,EY=-0.028f,EW=0.080f,HU=0.041f,HL=0.029f,TILT=0.006f,MY=-0.316f,MW=0.127f;
	/** an eyeball's radius */
	static final float BALL=0.118f;

	/** A head's parts gathered: places, normals, what each goes with, the expressions' moves */
	static final class Parts {
		float[] p=new float[9000],n=new float[9000];
		int[] tri=new int[18000],slot=new int[6000];
		/** 0: the head; 1, 2: the left and right eyeball */
		int[] with=new int[3000];
		/** how far a place hangs down the back (0: the head's, 1: the back's) */
		float[] hang=new float[3000];
		/** a hanging lock's ring this place is of (its first place; -1: none), which is moved whole, and how far the lock stands off the back */
		int[] ring=new int[3000];
		float[] stand=new float[3000];
		int vc,tc;
		final Map<String,Map<Integer,float[]>> moves=new LinkedHashMap<>();
		float ballX,ballY=EY,ballZ;
		/** a cartoon's head ({@link Anime3D}) */
		boolean anime;
		int vertex(float x,float y,float z,float nx,float ny,float nz){
			if((vc+1)*3>p.length){ p=java.util.Arrays.copyOf(p,p.length*2); n=java.util.Arrays.copyOf(n,n.length*2); with=java.util.Arrays.copyOf(with,with.length*2); hang=java.util.Arrays.copyOf(hang,hang.length*2); ring=java.util.Arrays.copyOf(ring,ring.length*2); stand=java.util.Arrays.copyOf(stand,stand.length*2); }
			ring[vc]=-1; stand[vc]=0;
			p[vc*3]=x; p[vc*3+1]=y; p[vc*3+2]=z; n[vc*3]=nx; n[vc*3+1]=ny; n[vc*3+2]=nz;
			return vc++;
		}
		void triangle(int a,int b,int c,int s){
			if((tc+1)*3>tri.length){ tri=java.util.Arrays.copyOf(tri,tri.length*2); slot=java.util.Arrays.copyOf(slot,slot.length*2); }
			tri[tc*3]=a; tri[tc*3+1]=b; tri[tc*3+2]=c; slot[tc++]=s;
		}
		/** a triangle turned to face as its places' normals do */
		void facing(int a,int b,int c,int s){
			float ux=p[b*3]-p[a*3],uy=p[b*3+1]-p[a*3+1],uz=p[b*3+2]-p[a*3+2],vx=p[c*3]-p[a*3],vy=p[c*3+1]-p[a*3+1],vz=p[c*3+2]-p[a*3+2];
			float x=uy*vz-uz*vy,y=uz*vx-ux*vz,z=ux*vy-uy*vx;
			float d=x*(n[a*3]+n[b*3]+n[c*3])+y*(n[a*3+1]+n[b*3+1]+n[c*3+1])+z*(n[a*3+2]+n[b*3+2]+n[c*3+2]);
			if(d<0)triangle(a,c,b,s); else triangle(a,b,c,s);
		}
		int add(Sculpt3D.Surface s,int[] slots){
			int m=vc;
			for(int v=0;v<s.vc;v++)vertex(s.p[v*3],s.p[v*3+1],s.p[v*3+2],s.n[v*3],s.n[v*3+1],s.n[v*3+2]);
			for(int t=0;t<s.tc;t++)triangle(m+s.tri[t*3],m+s.tri[t*3+1],m+s.tri[t*3+2],slots[s.slot[t]]);
			return m;
		}
		void move(String name,int v,float x,float y,float z){
			if(x==0&&y==0&&z==0)return;
			moves.computeIfAbsent(name,k->new LinkedHashMap<>()).put(v,new float[]{x,y,z});
		}
		/** the same shape on the other side */
		void mirror(int from,int fromTri){
			int m=vc,t=tc;
			for(int v=from;v<m;v++){ int w=vertex(-p[v*3],p[v*3+1],p[v*3+2],-n[v*3],n[v*3+1],n[v*3+2]); hang[w]=hang[v]; }
			for(int i=fromTri;i<t;i++)triangle(m+tri[i*3]-from,m+tri[i*3+2]-from,m+tri[i*3+1]-from,slot[i]);
		}
	}

	private static float[] v(float x,float y,float z){ return new float[]{x,y,z}; }

	// ================================================================== the carved face

	private static final Sculpt3D.Blob FACE=face(true),SKULL=face(false),PLAIN=plain();

	/** the head a cartoon's hair and hats lie on ({@link Anime3D}): not the natural face's jaw */
	private static Sculpt3D.Blob plain(){
		Sculpt3D.Blob b=new Sculpt3D.Blob();
		b.lump(v(0,0.105f,-0.055f),0.345f,0.39f,0.425f,0,0);
		b.lump(v(0,-0.10f,0.095f),0.275f,0.37f,0.275f,0.10f,0);
		for(int s=-1;s<=1;s+=2)b.limb(v(s*0.205f,-0.215f,0.02f),v(s*0.055f,-0.405f,0.225f),0.072f,0.066f,0.09f,0);
		b.lump(v(0,-0.418f,0.262f),0.070f,0.062f,0.066f,0.07f,0);
		return b;
	}

	private static Sculpt3D.Blob face(boolean features){
		Sculpt3D.Blob b=new Sculpt3D.Blob();
		b.lump(v(0,0.105f,-0.055f),0.345f,0.39f,0.425f,0,0);           // the skull
		b.lump(v(0,-0.095f,0.095f),0.266f,0.365f,0.275f,0.10f,0);          // the face's block
		for(int s=-1;s<=1;s+=2)b.limb(v(s*0.194f,-0.212f,0.02f),v(s*0.066f,-0.408f,0.236f),0.076f,0.066f,0.10f,0); // the jaw
		b.lump(v(0,-0.424f,0.288f),0.084f,0.058f,0.064f,0.09f,0);        // the chin
		b.lump(v(0,-0.392f,0.165f),0.120f,0.070f,0.125f,0.10f,0);          // under it, between the jaws
		if(!features)return b;
		for(int s=-1;s<=1;s+=2)b.limb(v(s*0.178f,-0.120f,0.212f),v(s*0.118f,-0.285f,0.196f),0.084f,0.094f,0.12f,0); // cheeks, down to the jaw in one
		b.limb(v(-0.15f,0.070f,0.285f),v(0.15f,0.070f,0.285f),0.055f,0.055f,0.06f,0);          // the brow
		for(int s=-1;s<=1;s+=2)b.hollow(v(s*(EX-0.004f),EY-0.004f,0.418f),0.088f,0.052f,0.062f,0.055f); // the eyes' hollows
		for(int s=-1;s<=1;s+=2)b.hollow(v(s*0.082f,EY-0.002f,0.402f),0.028f,0.036f,0.040f,0.035f);
		b.limb(v(0,0.045f,0.334f),v(0,-0.150f,0.402f),0.024f,0.034f,0.045f,0);                // the nose
		b.lump(v(0,-0.166f,0.412f),0.040f,0.034f,0.038f,0.035f,0);
		for(int s=-1;s<=1;s+=2)b.lump(v(s*0.040f,-0.178f,0.366f),0.027f,0.026f,0.036f,0.042f,0);
		b.lump(v(0,MY+0.002f,0.292f),0.112f,0.088f,0.076f,0.10f,0);      // the mouth's mound
		for(int s=-1;s<=1;s+=2)b.limb(v(s*0.074f,MY+0.008f,0.322f),v(s*0.014f,MY+0.016f,0.354f),0.009f,0.016f,0.022f,0); // the lips
		b.limb(v(-0.036f,MY-0.018f,0.347f),v(0.036f,MY-0.018f,0.347f),0.017f,0.017f,0.022f,0);
		b.groove(v(0,-0.222f,0.420f),v(0,-0.275f,0.402f),0.006f,0.011f,0.02f); // under the nose
		b.groove(v(-0.05f,-0.372f,0.375f),v(0.05f,-0.372f,0.375f),0.005f,0.018f,0.05f); // above the chin
		return b;
	}

	/** the face's surface in front of x, y */
	private static float front(float x,float y){
		float z=0.62f;
		for(int i=0;i<60;i++){ float d=FACE.at(x,y,z); if(Math.abs(d)<2e-4f)break; z-=d*0.8f; if(z<0)return 0; }
		return z;
	}

	/** the lids' edges at a part s (-1 the nose's side, 1 the temple's) of an eye */
	private static float upper(float s){ float a=Math.max(0,1-(float)Math.pow(Math.abs(s),2.3)); return EY+TILT*s+HU*(float)Math.pow(a,0.72)+0.004f*s*a; }
	private static float lower(float s){ float a=Math.max(0,1-(float)Math.pow(Math.abs(s),2.2)); return EY+TILT*s-HL*(float)Math.pow(a,0.8); }
	/** inside an eye's opening (above 0) */
	private static float opening(float x,float y,float z){
		if(z<0.12f)return -0.2f;
		float s=(Math.abs(x)-EX)/EW;
		if(Math.abs(s)>=1)return -(float)Math.hypot((Math.abs(s)-1)*EW,y-EY-TILT*Math.signum(s));
		return Math.min(upper(s)-y,y-lower(s));
	}
	/** the line the lips meet on */
	private static float meet(float x){ float a=x/MW; return MY+0.023f*a*a-0.003f*(1-a*a)*(float)Math.cos(a*6); }
	private static float lips(float x,float y,float z){
		if(z<0.2f)return -0.2f;
		float a=Math.abs(x)/(MW*0.98f);
		if(a>=1)return -(float)Math.hypot((a-1)*MW,y-meet(x));
		float k=Math.max(0.15f,(float)Math.pow(1-a*a,0.62)),bow=0.004f*(float)Math.exp(-x*x/0.0002f);
		return Math.min(meet(x)+0.025f*k-bow-y,y-(meet(x)-0.030f*k));
	}

	static final float DEG=(float)(Math.PI/180);
	private static final float[] MID={0,-0.02f,0.0f};

	private static void faceParts(Parts o,boolean hair,boolean low){
		// ---- eyeballs: as far forward as the lids let them
		// (its middle toward the temple as far as lets it come nearest to both corners)
		float bz=-1;
		for(int q=0;q<=12;q++){
			float cx=EX+q*0.004f,z=1;
			for(int i=-9;i<=10;i++){
				float t=i/8f*0.97f,x=EX+t*EW,c=Math.max(-0.99f,Math.min(0.99f,t));
				for(float y:new float[]{upper(c),lower(c)}){
					float r=BALL*BALL-(x-cx)*(x-cx)-(y-EY)*(y-EY);
					z=Math.min(z,front(x,y)-(float)Math.sqrt(Math.max(0,r)));
				}
			}
			if(z>bz){ bz=z; o.ballX=cx; }
		}
		o.ballZ=bz+0.003f;
		// ---- the skin: rays from the middle, close together at the front
		int cols=low?22:68,rows=low?16:47;
		float[] turn=new float[cols],height=new float[rows];
		for(int i=0;i<cols;i++){ float u=(i-cols/2f)/(cols/2f); turn[i]=(float)Math.PI*(low?0.46f*u+0.54f*u*u*u:0.36f*u+0.64f*u*u*u); }
		for(int k=0;k<rows;k++){
			float u=-1+2f*k/(rows-1);
			height[k]=k==0?-1.5708f:k==rows-1?1.5708f:(u*(0.60f+0.40f*u*u)*1.5708f-0.20f*(1-u*u));
		}
		Sculpt3D.Surface s=Sculpt3D.rays(FACE,MID,turn,height,0.75f,low?0.05f:0.018f);
		if(hair)s.drop((x,y,z)->y-hairline(x,z,false)-0.10f);
		if(!low){
			// (the net cut along the mouth and across its corners first: the lips keep their thin ends)
			s.paint((x,y,z)->z<0.2f||Math.abs(x)>MW*1.05f?-Math.abs(y-meet(x))-0.02f:y-meet(x),0);
			for(float q:new float[]{0.95f,0.84f,0.66f})s.paint((x,y,z)->z<0.2f?-0.1f:Math.min(Math.abs(x)-MW*q,0.045f-Math.abs(y-MY)),0);
			s.paint(Head3D::lips,1);
			// the lips part along the line they meet on: cut there, and the lower lip's places made its own
			s.cut((x,y,z)->{ float d=y-meet(x); return z<0.2f||Math.abs(x)>MW*0.985f?-Math.abs(d)-0.02f:Math.abs(d)<4e-5f?0:d; },false,1,2);
		}
		s.drop(Head3D::opening);
		if(!low)split(s);
		s.normals(low?0.007f:0.017f);
		{ // (away from the eyes, the nose and the mouth the skin's light is smoother than its shape)
			float[] fine=s.n; s.normals(0.040f); float[] mild=s.n;
			for(int i=0;i<s.vc;i++){ // (the nose's tip and wings: round, whatever the net's lines do there)
				float x=Math.abs(s.p[i*3]),y=s.p[i*3+1],k=low||s.p[i*3+2]<0.2f?0:(1-Sculpt3D.smooth(0.075f,0.105f,x))*Sculpt3D.smooth(-0.225f,-0.200f,y)*(1-Sculpt3D.smooth(-0.11f,-0.07f,y));
				float[] q=Figure3D.unit(v(Sculpt3D.mix(fine[i*3],mild[i*3],k),Sculpt3D.mix(fine[i*3+1],mild[i*3+1],k),Sculpt3D.mix(fine[i*3+2],mild[i*3+2],k)));
				System.arraycopy(q,0,fine,i*3,3);
			}
			s.normals(0.085f); float[] soft=s.n; s.n=fine;
			for(int i=0;i<s.vc;i++){
				float x=Math.abs(s.p[i*3]),y=s.p[i*3+1],k=Math.max(Sculpt3D.smooth(0.10f,0.19f,x)*Math.max(1-Sculpt3D.smooth(-0.14f,-0.08f,y),Sculpt3D.smooth(0.08f,0.14f,y)),Math.max(Sculpt3D.smooth(0.24f,0.29f,x),0.8f*(1-Sculpt3D.smooth(-0.40f,-0.36f,y))));
				float[] q=Figure3D.unit(v(Sculpt3D.mix(fine[i*3],soft[i*3],k),Sculpt3D.mix(fine[i*3+1],soft[i*3+1],k),Sculpt3D.mix(fine[i*3+2],soft[i*3+2],k)));
				// (and turned a little to the front and up: the light goes round the cheeks and the jaw without an edge)
				float to=low?0:Sculpt3D.smooth(-0.05f,0.16f,s.p[i*3+2]);
				q=Figure3D.unit(v(q[0],q[1]+0.20f*to,q[2]+0.24f*to));
				System.arraycopy(q,0,fine,i*3,3);
			}
		}
		int inner=s.vc;
		s.hem(0.055f,(x,y,z)->z>0.1f&&y>-0.12f&&y<0.09f?1:-1);
		if(!low)for(int i=inner;i<s.vc;i++){ s.n[i*3]=0; s.n[i*3+1]=-0.9f; s.n[i*3+2]=-0.43f; } // (the lids' inner side in the shade)
		int from=o.vc;
		o.add(s,new int[]{SKIN,LIP,LIP});
		faceMoves(o,from,o.vc);
		for(int side=0;side<2;side++)eyeball(o,side,low);
		for(int side=-1;side<=1;side+=2){
			lashes(o,side,low);
			brow(o,side,low);
		}
		mouth(o,low);
		ears(o,low);
	}
	/** Places on the lips' line used from above and below are made two (the mouth can open) */
	private static void split(Sculpt3D.Surface s){
		Map<Integer,Integer> twin=new LinkedHashMap<>();
		boolean[] below=new boolean[s.vc],above=new boolean[s.vc];
		for(int t=0;t<s.tc;t++)for(int i=0;i<3;i++){ int v=s.tri[t*3+i]; if(s.slot[t]==2)above[v]=true; else if(s.slot[t]==1)below[v]=true; }
		int n=s.vc;
		for(int v=0;v<n;v++)if(above[v]&&below[v]&&Math.abs(s.p[v*3])<MW*0.93f){ float m=meet(s.p[v*3]); s.p[v*3+1]=m+2e-5f; twin.put(v,s.vertex(s.p[v*3],m-2e-5f,s.p[v*3+2])); }
		for(int t=0;t<s.tc;t++)if(s.slot[t]==1)for(int i=0;i<3;i++){ Integer w=twin.get(s.tri[t*3+i]); if(w!=null)s.tri[t*3+i]=w; }
	}

	/** A lid's place closed: down to the lower lid, over the eyeball */
	private static float[] shut(float x,float y,float z,float ballX,float ballZ,float k){
		float s=(Math.abs(x)-EX)/EW;
		if(z<0.1f||Math.abs(s)>1.25f)return null;
		float t=Math.max(-0.999f,Math.min(0.999f,s)),u=upper(t),l=lower(t);
		float fall,ty;
		if(y>(u+l)/2){ fall=1-Sculpt3D.smooth(0,0.085f,y-u); ty=y+(l+0.003f-u)*fall*k; }
		else{ fall=1-Sculpt3D.smooth(0,0.05f,l-y); ty=y+0.004f*fall*k; }
		if(fall<=0)return null;
		float dx=Math.abs(x)-ballX,dy=ty-EY,q=(BALL+0.012f)*(BALL+0.012f)-dx*dx-dy*dy;
		float dz=q<=0||k<0.5f?0:Math.max(0,ballZ+(float)Math.sqrt(q)-z)*fall*k;
		return v(0,ty-y,dz);
	}
	private static void faceMoves(Parts o,int from,int to){
		for(int i=from;i<to;i++){
			float x=o.p[i*3],y=o.p[i*3+1],z=o.p[i*3+2];
			if(z<0.02f)continue;
			float[] b=shut(x,y,z,o.ballX,o.ballZ,1);
			if(b!=null)o.move("blink",i,b[0],b[1],b[2]);
			float ax=x/MW,lower=y<meet(x)-5e-6f?1:0,sg=Math.signum(x);
			// near the mouth: how much of its moves a place takes
			float near=(float)Math.exp(-(x*x)/(2*0.10f*0.10f)-(y-MY)*(y-MY)/(2*0.055f*0.055f));
			float corner=(float)Math.exp(-(Math.abs(x)-MW)*(Math.abs(x)-MW)/(2*0.045f*0.045f)-(y-MY)*(y-MY)/(2*0.045f*0.045f));
			float cheek=(float)Math.exp(-(Math.abs(x)-0.17f)*(Math.abs(x)-0.17f)/(2*0.06f*0.06f)-(y+0.15f)*(y+0.15f)/(2*0.05f*0.05f));
			// the smile: corners out and up, cheeks up, the lower lids with them
			float[] c=shut(x,y,z,o.ballX,o.ballZ,0);
			float lid=c==null?0:y<EY?0.010f*(1-Sculpt3D.smooth(0,0.05f,lower(clampS(x))-y)):-0.004f*(1-Sculpt3D.smooth(0,0.07f,y-upper(clampS(x))));
			o.move("smile",i,sg*0.022f*corner,0.030f*corner+0.012f*cheek+lid,-0.012f*corner+0.008f*cheek);
			// the jaw: down below the lips' line, all of the chin with it
			float jaw=lower*Sculpt3D.smooth(-0.02f,0.10f,z)*(1-Sculpt3D.smooth(0.6f,2.2f,Math.abs(ax))*0.75f)*(y<-0.34f?1:Math.max(near,Sculpt3D.smooth(-0.29f,-0.34f,y)));
			float up=(1-lower)*near*(1-Math.min(1,ax*ax));
			float gap=(1-Math.min(1,ax*ax*0.95f));
			o.move("open",i,0,-0.062f*jaw*(0.55f+0.45f*gap)+0.007f*up,-0.012f*jaw);
			o.move("surprised",i,-x*0.22f*near,-0.048f*jaw*(0.5f+0.5f*gap)+0.010f*up+browMove(x,y,0.022f,0.022f)+(c!=null&&y>EY?0.012f*(1-Sculpt3D.smooth(0,0.07f,y-upper(clampS(x)))):0),0.006f*near);
			float frown=c!=null&&y>EY?-(0.016f-0.010f*clampS(x))*(1-Sculpt3D.smooth(0,0.07f,y-upper(clampS(x)))):c!=null?0.004f:0;
			o.move("angry",i,0,-0.016f*corner+browMove(x,y,-0.022f,-0.002f)+frown,0);
		}
	}
	private static float clampS(float x){ return Math.max(-0.999f,Math.min(0.999f,(Math.abs(x)-EX)/EW)); }
	/** the brow's skin moved by in at the nose and out at the temple */
	private static float browMove(float x,float y,float in,float out){
		float a=Math.abs(x);
		float f=(float)Math.exp(-(y-0.085f)*(y-0.085f)/(2*0.035f*0.035f))*(1-Sculpt3D.smooth(0.22f,0.32f,a));
		return f*Sculpt3D.mix(in,out,Sculpt3D.smooth(0.05f,0.24f,a));
	}

	/** how far forward the white of an eye is: the ball's front, or more where the lids leave it behind */
	private static float white(Parts o,float x,float y){
		float dx=x-o.ballX,dy=y-EY,r=BALL*BALL*0.972f-dx*dx-dy*dy,f=front(x,y);
		return Math.min(f-0.005f,Math.max(o.ballZ+(float)Math.sqrt(Math.max(0,r)),f-0.008f-0.012f*(1-Sculpt3D.smooth(0.40f,0.75f,Math.abs(x-EX)/EW))));
	}
	/** a place of the iris: on the ball turned by c, s, before the white */
	private static int ball(Parts o,float sg,float x,float y,float z,float c,float s,float r){
		float a=x*c+z*s,b=z*c-x*s,px=sg*o.ballX+a*BALL*r,py=EY+y*BALL*r;
		return o.vertex(px,py,Math.max(o.ballZ+b*BALL*r,white(o,Math.abs(px),py)+0.0025f+BALL*(r-1)),a,y,b);
	}
	private static void eyeball(Parts o,int side,boolean low){
		float sg=side==0?1:-1;
		int seg=low?8:16;
		// rings from the front: angle from the way it looks (the pupil, the iris, its dark rim, the white)
		float iris=0.0440f/BALL;
		float[] ring={0.45f*iris,0.86f*iris,iris};
		int[] slots={PUPIL,IRIS,IRIS_DARK};
		float turn=-(float)Math.asin((o.ballX-EX)/BALL)*sg,tc=(float)Math.cos(turn),ts=(float)Math.sin(turn); // (it looks through the middle of the opening)
		// the white: round like the ball in the middle, at the corners just behind the lids whatever the ball does
		int cw=low?6:16,rw=low?3:6,g=o.vc;
		for(int i=0;i<=cw;i++)for(int k=0;k<=rw;k++){
			float t=-1.10f+2.20f*i/cw,e=Math.max(-0.985f,Math.min(0.985f,t)),x=EX+t*EW,lo=lower(e)-0.012f,y=lo+(upper(e)+0.012f-lo)*k/rw;
			float dx=x-o.ballX,dy=y-EY,z=white(o,x,y);
			float[] n=Figure3D.unit(v(sg*dx*0.45f,dy*0.45f,Math.max(0.05f,z-o.ballZ)));
			o.vertex(sg*x,y,z,n[0],n[1],n[2]);
		}
		for(int i=0;i<cw;i++)for(int k=0;k<rw;k++){ int a=g+i*(rw+1)+k,b=a+rw+1; o.facing(a,b,b+1,WHITE); o.facing(a,b+1,a+1,WHITE); }
		int m=o.vc,c=ball(o,sg,0,0,1,tc,ts,1);
		for(int k=0;k<ring.length;k++)for(int i=0;i<seg;i++){
			double a=Math.PI*2*i/seg;
			float sn=(float)Math.sin(ring[k]),x=sn*(float)Math.cos(a),y=sn*(float)Math.sin(a),z=(float)Math.cos(ring[k]);
			ball(o,sg,x,y,z,tc,ts,1);
		}
		for(int k=0;k<ring.length;k++)for(int i=0;i<seg;i++){
			int j=(i+1)%seg,a=c+1+k*seg;
			if(k==0)o.facing(c,a+i,a+j,slots[0]);
			else{ int b=a-seg; o.facing(b+i,b+j,a+j,slots[k]); o.facing(b+i,a+j,a+i,slots[k]); }
		}
		// the light in the eye: up and to the same side in both
		float hx=0.30f*iris*1.1f,hy=0.42f*iris*1.1f;
		int h=o.vc,hs=low?5:8;
		for(int i=-1;i<hs;i++){
			double a=Math.PI*2*i/hs;
			float x=hx+(i<0?0:0.21f*iris*(float)Math.cos(a)),y=hy+(i<0?0:0.21f*iris*(float)Math.sin(a)),z=(float)Math.sqrt(1-x*x-y*y);
			ball(o,sg,x,y,z,tc,ts,1.012f);
		}
		for(int i=0;i<hs;i++)o.facing(h,h+1+i,h+1+(i+1)%hs,WHITE);
		for(int i=m;i<o.vc;i++)o.with[i]=side+1;
	}

	/** The upper lid's dark edge, longer at the temple */
	private static void lashes(Parts o,int sg,boolean low){
		int seg=low?6:12;
		int m=o.vc;
		float[][] mv=new float[(seg+1)*2][];
		for(int i=0;i<=seg;i++){
			float s=-0.96f+2.08f*i/seg,t=Math.max(-0.97f,Math.min(0.97f,s));
			float x=EX+s*EW,y=upper(t)+(s>0.97f?(s-0.97f)*0.05f:0),w=0.0035f+0.0095f*Sculpt3D.smooth(-1,0.45f,s)-(s>0.85f?(s-0.85f)*0.040f:0);
			float z=front(EX+t*EW,upper(t))-Math.max(0,s-0.97f)*0.06f;
			for(int k=0;k<2;k++){
				float yy=y+(k==0?-0.0045f:w),zz=z+(k==0?0.0085f:0.0045f);
				int q=o.vertex(sg*x,yy,zz,sg*0.25f,0.1f,0.96f);
				float[] b=shut(EX+t*EW,upper(t),z,o.ballX,o.ballZ,1);
				if(b!=null){ o.move("blink",q,0,b[1]+(k==1?-0.002f:0.001f),b[2]); }
				o.move("surprised",q,0,0.012f,0); o.move("smile",q,0,-0.004f,0);
				o.move("angry",q,0,-(0.016f-0.010f*t),0);
			}
		}
		for(int i=0;i<seg;i++){ int a=m+i*2; o.facing(a,a+1,a+3,LASH); o.facing(a,a+3,a+2,LASH); }
	}

	private static void brow(Parts o,int sg,boolean low){
		int seg=low?5:12,m=o.vc;
		for(int i=0;i<=seg;i++){
			float t=(float)Math.pow((float)i/seg,1.5),x=0.058f+0.186f*t,y=0.080f+0.030f*(float)Math.sin(Math.PI*Math.pow(t,1.10)*0.78)-0.020f*t;
			float w=0.0200f*(t<0.12f?0.30f+0.70f*(float)Math.sqrt(1-(1-t/0.12f)*(1-t/0.12f)):1-0.86f*(float)Math.pow((t-0.12f)/0.88f,1.6));
			for(int k=0;k<3;k++){
				float yy=y+(k-1)*w,z=front(x,yy)+(k==1?0.011f:0.0015f);
				int q=o.vertex(sg*x,yy,z,sg*0.35f,(k-1)*0.6f,0.9f);
				o.move("angry",q,-sg*0.008f*(1-t),-0.030f+0.034f*t,0.004f); o.move("surprised",q,0,0.034f,-0.004f); o.move("smile",q,0,0.006f,0);
			}
		}
		for(int i=0;i<seg;i++)for(int k=0;k<2;k++){ int a=m+i*3+k; o.facing(a,a+1,a+4,BROW); o.facing(a,a+4,a+3,BROW); }
	}

	/** The line between the lips, and what is seen when they part: the dark, the upper teeth */
	private static void mouth(Parts o,boolean low){
		int seg=low?6:12,m=o.vc;
		for(int i=0;i<=seg;i++){
			float a=-1+2f*i/seg,x=a*MW*0.95f,y=meet(x),w=0.0032f*(1-a*a*0.75f),z=front(x,y)+0.0055f;
			for(int k=0;k<2;k++){
				int q=o.vertex(x,y+(k==0?-w*0.6f:w),z,0,0,1);
				float corner=(float)Math.exp(-(Math.abs(x)-MW)*(Math.abs(x)-MW)/(2*0.045f*0.045f)),gap=1-Math.min(1,a*a);
				o.move("smile",q,Math.signum(a)*0.022f*corner,0.030f*corner,-0.012f*corner);
				o.move("angry",q,0,-0.016f*corner,0);
				o.move("open",q,0,0.007f*gap,-0.012f*gap); o.move("surprised",q,-x*0.22f,0.010f*gap,-0.010f*gap);
			}
		}
		for(int i=0;i<seg;i++){ int a=m+i*2; o.facing(a,a+1,a+3,MOUTH); o.facing(a,a+3,a+2,MOUTH); }
		if(low)return;
		// the inside: a dark curtain behind the lips, let down as they part, with the upper teeth before it
		for(int part=0;part<2;part++){
			int q0=o.vc;
			float wide=part==0?0.99f:0.64f;
			for(int i=0;i<=8;i++){
				float a=-1+2f*i/8,x=a*MW*wide,y=meet(x),z=Math.min(front(x,y),front(x,y+0.014f))-(part==0?0.003f+0.049f*(float)Math.pow(1-a*a,0.35):0.026f+0.006f*a*a); // (the curtain is a bag held at the lips' corners: nothing is seen past it from the side)
				float gap=(float)Math.pow(Math.max(0,1-a*a*wide*wide),0.25);
				for(int k=0;k<2;k++){
					int q=o.vertex(x,y+(k==0?0.012f:-0.004f),z,0,0,1);
					float corner=(float)Math.exp(-(Math.abs(x)-MW)*(Math.abs(x)-MW)/(2*0.045f*0.045f));
					o.move("smile",q,Math.signum(a)*0.016f*corner,0.030f*corner,-0.012f*corner);
					o.move("angry",q,0,-0.016f*corner,0);
					if(k==1){
						o.move("open",q,0,part==0?-0.082f*gap:-0.006f,0);
						o.move("surprised",q,-x*(part==0?0.06f:0.22f),part==0?-0.080f*gap:-0.004f,0);
					}else o.move("surprised",q,-x*(part==0?0.06f:0.22f),0.008f,0);
				}
			}
			for(int i=0;i<8;i++){ int a=q0+i*2; o.facing(a,a+1,a+3,part==0?MOUTH:WHITE); o.facing(a,a+3,a+2,part==0?MOUTH:WHITE); }
		}
	}

	private static void ears(Parts o,boolean low){
		Sculpt3D.Blob b=new Sculpt3D.Blob();
		float x=0.360f,y=-0.030f,z=-0.055f;
		b.lump(v(x-0.006f,y,z),v(0.16f,1,-0.16f),v(1,0,-0.32f),0.112f,0.028f,0.068f,0,0);
		b.lump(v(x-0.034f,y-0.020f,z+0.012f),0.046f,0.086f,0.042f,0.03f,0); // (its root, into the head)
		b.hollow(v(x+0.038f,y+0.004f,z+0.014f),0.022f,0.052f,0.030f,0.020f);
		// the rim, from the front over the top and down the back to the lobe
		float[][] r={{x+0.002f,y+0.018f,z+0.054f},{x+0.010f,y+0.066f,z+0.046f},{x+0.018f,y+0.094f,z+0.014f},{x+0.024f,y+0.094f,z-0.026f},{x+0.026f,y+0.062f,z-0.058f},{x+0.022f,y+0.012f,z-0.066f},{x+0.010f,y-0.040f,z-0.052f},{x-0.002f,y-0.078f,z-0.022f}};
		r=curve(17,r); // (many short pieces: an even rim)
		for(int i=0;i+1<r.length;i++)b.limb(r[i],r[i+1],0.0135f,0.0135f,0.014f,0);
		b.lump(v(x-0.012f,y-0.080f,z+0.010f),0.022f,0.034f,0.030f,0.03f,0);
		float cell=low?0.05f:0.0125f;
		Sculpt3D.Surface s=Sculpt3D.net(b,v(x-0.09f,y-0.16f,z-0.13f),v(x+0.09f,y+0.15f,z+0.11f),cell).even(2);
		s.drop((px,py,pz)->-FACE.at(px,py,pz)-0.014f);
		s.tidy().normals(0.015f);
		int from=o.vc,t=o.tc;
		o.add(s,new int[]{SKIN});
		o.mirror(from,t);
	}

	/** a cartoon's ears ({@link Anime3D}): thinner, off the head */
	static void plainEars(Parts o,boolean low){
		Sculpt3D.Blob b=new Sculpt3D.Blob();
		float x=0.352f,y=-0.035f,z=-0.055f;
		b.lump(v(x,y,z),v(0.10f,1,-0.16f),v(1,0,-0.45f),0.108f,0.026f,0.062f,0,0);
		b.hollow(v(x+0.038f,y-0.002f,z+0.018f),0.026f,0.058f,0.032f,0.02f);
		// the rim, from the front over the top and down the back to the lobe
		float[][] r={{x+0.010f,y+0.020f,z+0.052f},{x+0.022f,y+0.078f,z+0.034f},{x+0.034f,y+0.104f,z-0.012f},{x+0.040f,y+0.070f,z-0.058f},{x+0.032f,y+0.005f,z-0.062f},{x+0.018f,y-0.055f,z-0.030f}};
		for(int i=0;i+1<r.length;i++)b.limb(r[i],r[i+1],0.014f,0.014f,0.012f,0);
		b.lump(v(x+0.012f,y-0.092f,z+0.012f),0.018f,0.028f,0.026f,0.02f,0);
		float cell=low?0.05f:0.021f;
		Sculpt3D.Surface s=Sculpt3D.net(b,v(x-0.05f,y-0.16f,z-0.13f),v(x+0.09f,y+0.15f,z+0.11f),cell).even(2);
		s.drop((px,py,pz)->0.338f-px);
		s.tidy().normals(0.011f);
		int from=o.vc,t=o.tc;
		o.add(s,new int[]{SKIN});
		o.mirror(from,t);
	}

	// ================================================================== hair

	/** The hairline's height round the head (from the forehead over the temples and ears to the nape) */
	static float line(float x,float z,boolean long_){
		float a=Math.abs((float)Math.atan2(x,z+0.02f))/DEG;
		return long_?Sculpt3D.keys(a,0,0.285f,38,0.275f,58,0.17f,74,0.0f,92,-0.02f,112,-0.10f,140,-0.30f,180,-0.34f)
			:Sculpt3D.keys(a,0,0.285f,38,0.275f,58,0.18f,72,0.0f,84,-0.06f,97,0.045f,114,-0.06f,140,-0.25f,180,-0.29f);
	}
	/** the same on the natural head: a sideburn before the ear, lower at the nape */
	private static float hairline(float x,float z,boolean long_){
		float a=Math.abs((float)Math.atan2(x,z+0.02f))/DEG;
		if(long_)return Sculpt3D.keys(a,0,0.285f,38,0.275f,58,0.17f,70,0.03f,81,-0.125f,88,-0.03f,95,0.045f,106,-0.09f,122,-0.28f,140,-0.345f,180,-0.375f);
		return 0.026f*Sculpt3D.smooth(122,136,a)*Math.abs((a/7.5f+1)%2-1)+Sculpt3D.keys(a,0,0.285f,38,0.275f,58,0.18f,72,0.0f,82,-0.105f,88,-0.06f,95,0.045f,106,-0.09f,122,-0.28f,140,-0.350f,180,-0.385f);
	}
	private static final float[] TOP={0,0.05f,-0.04f};
	static float plainSkull(float x,float y,float z){ return PLAIN.at(x,y,z); }
	/** the skull's surface along a way from TOP (degrees), and that far above it */
	private static float[] over(float turn,float height,float lift){ return over(SKULL,turn,height,lift); }
	static float[] plainOver(float turn,float height,float lift){ return over(PLAIN,turn,height,lift); }
	private static float[] over(Sculpt3D.Blob head,float turn,float height,float lift){
		float ch=(float)Math.cos(height*DEG),dx=(float)Math.sin(turn*DEG)*ch,dy=(float)Math.sin(height*DEG),dz=(float)Math.cos(turn*DEG)*ch;
		float t=Sculpt3D.ray(head,TOP,dx,dy,dz,0.8f)+lift;
		return v(TOP[0]+dx*t,TOP[1]+dy*t,TOP[2]+dz*t);
	}

	/** how far the hair that lies on the head stands off the skull at a height above the hairline (without its strands) */
	private static float lift(float e,float volume){ return 0.006f+volume*Sculpt3D.smooth(-0.01f,0.17f,e); }
	/** The hair that lies on the head */
	private static void cap(Parts o,boolean long_,float volume,float plain,boolean low){
		int cols=low?20:72,rows=low?8:21;
		float[] turn=new float[cols],height=new float[rows];
		for(int i=0;i<cols;i++)turn[i]=(float)(Math.PI*2*i/cols-Math.PI);
		for(int k=0;k<rows;k++)height[k]=k==rows-1?1.5708f:-1.12f+(1.5708f+1.12f)*(float)Math.pow((float)k/(rows-1),0.9);
		Sculpt3D.Field f=(x,y,z)->{
			float e=y-hairline(x,z,long_),side=Math.abs((float)Math.atan2(x,z+0.02f))/DEG-96;
			float lift=lift(e+0.040f*(float)Math.exp(-side*side/98),volume); // (as thick over the ears as beside them)
			float a=(float)Math.atan2(x,z+0.04f),r=(float)Math.sqrt(x*x+(z+0.04f)*(z+0.04f));
			float g=Math.min(1,r/0.2f)*Sculpt3D.smooth(0,0.08f,e)*(1-plain*(plain==1?1:Sculpt3D.smooth(-0.06f,0.10f,z)));
			lift+=g*(0.0085f*(float)Math.sin(a*13+y*3)+0.005f*(float)Math.sin(a*29-y*5));
			// (at the nape it goes on down the neck)
			return Sculpt3D.melt(SKULL.at(x,y,z),(float)Math.hypot(x,z+0.070f)-0.212f+Math.max(0,y+0.22f)*2,0.06f)-lift;
		};
		Sculpt3D.Surface s=Sculpt3D.rays(f,TOP,turn,height,0.75f,0.05f);
		s.drop((x,y,z)->hairline(x,z,long_)-y);
		s.tidy().normals(0.012f).hem(0.045f,null);
		o.add(s,new int[]{HAIR});
	}

	/** A lock: a flat, pointed strand along places, w wide and t thick, lying on what `out` faces away from */
	private static int lock(Parts o,float[][] path,float w,float t,float root,float tip,int slot,boolean low){
		int n=path.length,sides=low?4:6,m=o.vc;
		for(int i=0;i<n;i++){
			float u=(float)i/(n-1);
			float[] a=path[Math.max(0,i-1)],b=path[Math.min(n-1,i+1)],d=Figure3D.unit(Figure3D.sub(b,a));
			float[] out=Figure3D.unit(v(path[i][0]-TOP[0],Math.max(0,(path[i][1]-TOP[1]))*0.8f,path[i][2]-TOP[2]));
			float[] side=Figure3D.unit(Figure3D.cross(d,out)); out=Figure3D.cross(side,d);
			float k=root<0?u<0.5f?Sculpt3D.mix(-root,1,(float)Math.sqrt(1-(1-u*2)*(1-u*2))):Sculpt3D.mix(1,tip,(float)Math.pow(u*2-1,1.7)):tip<0?(u<0.35f?Sculpt3D.mix(root,1,Sculpt3D.smooth(0,0.35f,u)):1-(1+tip)*(float)Math.pow((u-0.35f)/0.65f,4)):u<0.35f?Sculpt3D.mix(root,1,Sculpt3D.smooth(0,0.35f,u)):Sculpt3D.mix(1,tip,(float)Math.pow((u-0.35f)/0.65f,1.5));
			for(int q=0;q<sides;q++){
				double g=Math.PI*2*q/sides;
				float cs=(float)Math.cos(g),sn=(float)Math.sin(g),rw=w*k,rt=t*(root<0&&u<0.5f?0.10f+0.90f*k:0.35f+0.65f*k)*(sn<0?0.5f:1);
				float nx=side[0]*cs*rt+out[0]*sn*rw,ny=side[1]*cs*rt+out[1]*sn*rw,nz=side[2]*cs*rt+out[2]*sn*rw,l=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
				o.vertex(path[i][0]+side[0]*cs*rw+out[0]*sn*rt,path[i][1]+side[1]*cs*rw+out[1]*sn*rt,path[i][2]+side[2]*cs*rw+out[2]*sn*rt,nx/l,ny/l,nz/l);
			}
		}
		for(int i=0;i+1<n;i++)for(int q=0;q<sides;q++){
			int j=(q+1)%sides,a=m+i*sides,b=a+sides;
			o.facing(a+q,a+j,b+j,slot); o.facing(a+q,b+j,b+q,slot);
		}
		// the tip closed
		int e=m+(n-1)*sides;
		for(int q=2;q<sides;q++)o.facing(e,e+q-1,e+q,slot);
		return m;
	}
	/** The hair a lock is laid on: its hairline and volume, and how far out it may come (under a hat) */
	private record Bed(boolean long_,float volume,float most){
		/** the skull's surface and so far above it, but no further than a hat lets it */
		float[] at(float turn,float height,float lift){ return over(turn,height,Math.min(lift,most-0.038f)); }
	}
	/**
	 * A lock lying on the head from one way to another (degrees). Its root is under the hair it lies on, the rest wholly over
	 * that hair's strands (a lock half in it shows as broken pieces), its tip lift1 off the skull
	 */
	private static void lay(Parts o,Bed on,float turn0,float h0,float turn1,float h1,float w,float t,float lift1,float tip,boolean low){
		int n=low?4:11;
		float[][] p=new float[n][];
		for(int i=0;i<n;i++){
			float u=(float)i/(n-1),e=u*u*0.4f+u*0.6f,turn=Sculpt3D.mix(turn0,turn1,e),h=Sculpt3D.mix(h0,h1,u);
			float[] s=over(turn,h,0);
			float over=lift(s[1]-hairline(s[0],s[2],on.long_),on.volume)+Sculpt3D.mix(-0.007f,0.003f,Sculpt3D.smooth(0,0.45f,u));
			p[i]=over(turn,h,Math.min(on.most-t,Sculpt3D.mix(over,Math.max(lift1,over*0.6f),Sculpt3D.smooth(0.55f,1,u))));
		}
		lock(o,p,w,t,-0.04f,tip,HAIR,low);
	}
	/** A smooth line through a few places, n of them */
	static float[][] curve(int n,float[]... k){
		float[][] out=new float[n][];
		for(int i=0;i<n;i++){
			float u=(float)i/(n-1)*(k.length-1); int s=Math.min(k.length-2,(int)u); u-=s;
			float[] a=k[Math.max(0,s-1)],b=k[s],c=k[s+1],d=k[Math.min(k.length-1,s+2)];
			out[i]=new float[3];
			for(int q=0;q<3;q++)out[i][q]=0.5f*(2*b[q]+(c[q]-a[q])*u+(2*a[q]-5*b[q]+4*c[q]-d[q])*u*u+(3*b[q]-a[q]-3*c[q]+d[q])*u*u*u);
		}
		return out;
	}

	/** a way from TOP (degrees) */
	private static float[] toward(float turn,float height){ float c=(float)Math.cos(height*DEG); return v((float)Math.sin(turn*DEG)*c,(float)Math.sin(height*DEG),(float)Math.cos(turn*DEG)*c); }
	/**
	 * Long hair: one sheet from the parting over the temples and the ears' tops, falling behind the shoulders to a round
	 * end; a few broad locks are pressed into it. It has an inner side (darker), so it is seen from below and the front too.
	 */
	private static void flow(Parts o,Bed on,boolean low){
		int half=low?8:31,top=low?4:12,rows=low?9:26,cols=half*2+1;
		// the locks side by side: four and a half on each side, their places close together where two meet
		float[] in7={0,0.035f,0.20f,0.42f,0.62f,0.82f,0.965f},qs=new float[half+1],fs=new float[half+1];
		for(int c=0;c<=half;c++){ fs[c]=c==half?0.5f:in7[c%7]; qs[c]=low?(float)c/half:(c/7+(c==half?0.5f:in7[c%7]))/4.5f; }
		float part=0.055f;
		float[][][] at=new float[cols][][];
		for(int c=0;c<cols;c++){
			float s=c<half?-1:1,q=qs[half-Math.abs(c-half)]; // (q: 0 the edge beside the face, 1 the middle of the back)
			float r=(float)Math.pow(q,0.85),px=part*(1-Sculpt3D.smooth(0.2f,0.9f,q)),pz=Sculpt3D.mix(0.318f,-0.16f,r);
			float[] d=Figure3D.unit(v(px-TOP[0]-s*0.003f,Sculpt3D.mix(0.232f,0.42f,Sculpt3D.smooth(0,0.45f,q)),pz-TOP[2]));
			float h0=(float)Math.asin(d[1])/DEG,t0=(float)Math.atan2(d[0],d[2])/DEG;
			float f1=s*Sculpt3D.mix(27,180,r),f2=s*Sculpt3D.mix(56,180,r),f3=s*Sculpt3D.mix(98,180,(float)Math.pow(q,0.95)),f4=Sculpt3D.mix(91,180,q)*DEG;
			float sn=s*(float)Math.sin(f4),cs=(float)Math.cos(f4);
			float len=Sculpt3D.mix(-1.02f,-1.52f,(float)Math.sin(q*Math.PI/2));
			// over the head: the way's directions, laid on the skull; then down
			float[] w1=toward(f1,Sculpt3D.mix(14,58,r)),w2=toward(f2,Sculpt3D.mix(0,36,r)),w3=toward(f3,Sculpt3D.mix(-5,14,r)); float full=Sculpt3D.smooth(0,0.22f,q);
			float[][] ways=curve(low?top:100,toward(t0,h0),w1,w2,w3); // (its places closer together at the parting)
			at[c]=new float[rows][];
			for(int k=0;k<top;k++){
				float u=low?(float)k/(top-1):(float)Math.pow((float)k/(top-1),1.45),w[]=Figure3D.unit(ways[Math.round(u*(ways.length-1))]);
				float turn=(float)Math.atan2(w[0],w[2])/DEG,height=(float)Math.asin(w[1])/DEG,lift=Sculpt3D.keys(u,0,0.022f,0.05f,Sculpt3D.mix(0.034f,0.044f,full),0.13f,Sculpt3D.mix(0.044f,0.062f,full),0.28f,Sculpt3D.mix(0.050f,0.068f,full),0.6f,0.062f,1,0.062f)+(low?0.020f:0);
				// (a hat presses it down as far as the hat goes: over the ears it is as full as without one)
				float[] free=over(turn,height,lift),in=on.at(turn,height,lift); float by=Sculpt3D.smooth(0.08f,0.125f,free[1]);
				at[c][k]=v(Sculpt3D.mix(free[0],in[0],by),Sculpt3D.mix(free[1],in[1],by),Sculpt3D.mix(free[2],in[2],by));
			}
			float[][] down=curve((rows-top)*4/3+1,at[c][top-2],at[c][top-1],v(sn*0.436f,-0.40f,-0.135f+cs*0.425f),v(sn*0.405f,-0.74f,Sculpt3D.mix(-0.33f,-0.25f,Sculpt3D.smooth(0,0.4f,q))+cs*0.35f),v(sn*0.300f,len,-0.35f+cs*0.23f));
			for(int k=top;k<rows;k++)at[c][k]=down[down.length-rows+k];
			for(int g=0;g<(low?0:14);g++){ // (it bends down behind the ears in a round way)
				float[][] was=at[c].clone();
				for(int k=1;k+1<rows;k++){ if(k<4&&g>=k)continue; float[] a=was[k-1],b=was[k],e=was[k+1]; at[c][k]=v((a[0]+2*b[0]+e[0])/4,(a[1]+2*b[1]+e[1])/4,(a[2]+2*b[2]+e[2])/4); }
			}
			if(on.most<1&&!low)for(int k=0;k<rows;k++){ // (under a hat it is thin: rounding must not take it into the head or the ears)
				float[] p=at[c][k]; float need=Sculpt3D.mix(0.050f,0.018f,Sculpt3D.smooth(0.08f,0.125f,p[1]))*Sculpt3D.smooth(-0.22f,-0.10f,p[1]);
				for(int g=0;g<4;g++){
					float far=need-SKULL.at(p[0],p[1],p[2]); if(far<=0||need==0)break;
					float[] g3=Figure3D.unit(Sculpt3D.slope(SKULL,p[0],p[1],p[2],0.01f));
					p=at[c][k]=v(p[0]+g3[0]*far,p[1]+g3[1]*far,p[2]+g3[2]*far);
				}
			}
		}
		int m=o.vc;
		for(int side=0;side<2;side++)for(int c=0;c<cols;c++)for(int k=0;k<rows;k++){
			int kn=Math.max(1,k); // (at the parting the strands meet: as the next)
			float[] a=at[Math.max(0,c-1)][kn],b=at[Math.min(cols-1,c+1)][kn],d=at[c][kn-1],e=at[c][Math.min(rows-1,kn+1)];
			float[] n=Figure3D.unit(Figure3D.cross(Figure3D.sub(b,a),Figure3D.sub(e,d)));
			float u=(float)k/(rows-1),q=qs[half-Math.abs(c-half)],across=2*fs[half-Math.abs(c-half)]-1;
			// (each lock is round across, and they meet in a crease)
			float deep=low||q==0?0:0.024f*(float)Math.pow(Math.abs(across),2.6)*Sculpt3D.smooth(0.03f,0.28f,u)*(1-0.5f*Sculpt3D.smooth(0.75f,1,u));
			float edge=Math.min(1,k/2f)*Math.min(1,q/0.05f)*Math.min(1,(1-u)*(rows-1)/2.5f),thick=0.012f+0.046f*(float)Math.sqrt(edge);
			float off=(side==0?1:-0.6f)*thick*0.5f-(side==0?deep*edge:0),sg=side==0?1:-1;
			int i=o.vertex(at[c][k][0]+n[0]*off,at[c][k][1]+n[1]*off,at[c][k][2]+n[2]*off,sg*n[0],sg*n[1],sg*n[2]);
			o.hang[i]=Sculpt3D.smooth(-0.15f,-0.75f,at[c][k][1]); o.stand[i]=side==0?0.05f:0;
		}
		int in=m+cols*rows;
		// (the light follows the furrows)
		float[] nn=new float[cols*rows*3];
		for(int c=0;c<cols;c++)for(int k=0;k<rows;k++){
			int a=m+Math.max(0,c-1)*rows+k,b=m+Math.min(cols-1,c+1)*rows+k,d=m+c*rows+Math.max(0,k-1),e=m+c*rows+Math.min(rows-1,k+1),i=m+c*rows+k;
			float[] n=Figure3D.unit(Figure3D.cross(v(o.p[e*3]-o.p[d*3],o.p[e*3+1]-o.p[d*3+1],o.p[e*3+2]-o.p[d*3+2]),v(o.p[b*3]-o.p[a*3],o.p[b*3+1]-o.p[a*3+1],o.p[b*3+2]-o.p[a*3+2])));
			if(n[0]*o.n[i*3]+n[1]*o.n[i*3+1]+n[2]*o.n[i*3+2]<0)n=v(-n[0],-n[1],-n[2]);
			System.arraycopy(n,0,nn,(c*rows+k)*3,3);
		}
		System.arraycopy(nn,0,o.n,m*3,nn.length);
		for(int c=0;c+1<cols;c++)for(int k=0;k+1<rows;k++){
			int a=m+c*rows+k,b=a+rows;
			int lk=Math.min(half-Math.abs(c-half),half-Math.abs(c+1-half)),sl=!low&&k>8&&(lk%7==6||(lk%7==0&&lk>0))?HAIR_DARK:HAIR;
			o.facing(a,b,b+1,sl); o.facing(a,b+1,a+1,sl);
			a+=in-m; b+=in-m;
			o.facing(a,b,b+1,HAIR_DARK); o.facing(a,b+1,a+1,HAIR_DARK);
		}
		// the edges closed: beside the face, along the end
		for(int k=0;k+1<rows;k++)for(int c=0;c<cols;c+=cols-1){ int a=m+c*rows+k,b=a+in-m; if(c==0){ o.triangle(a,a+1,b+1,HAIR); o.triangle(a,b+1,b,HAIR); }else{ o.triangle(a,b+1,a+1,HAIR); o.triangle(a,b,b+1,HAIR); } }
		for(int c=0;c+1<cols;c++){ int a=m+c*rows+rows-1,b=a+in-m; o.triangle(a,a+rows,b+rows,HAIR); o.triangle(a,b+rows,b,HAIR); }
	}

	private static void hair(Parts o,String style,boolean hat,long seed,boolean low){
		if(style.equals("none"))return;
		boolean spiky=style.equals("spiky")&&!hat;
		boolean back=style.equals("long")||style.equals("ponytail")||style.equals("bun");
		float volume=hat?0.030f:style.equals("long")?(low?0.028f:0.004f):style.equals("short")||style.equals("spiky")?0.052f:0.046f;
		cap(o,back,volume,style.equals("short")?0.9f:style.equals("long")?1:0,low);
		Recipe3D.Rng rng=new Recipe3D.Rng(seed);
		float up=hat?38:66; // (under a hat the locks start below it)
		Bed on=new Bed(back,volume,hat?0.056f:9);
		switch(style){
			case "short":
				// the fringe swept to one side (the sideburns and the points at the nape are the hairline's)
				for(int i=0;i<8;i++){
					float a=-58+16.5f*i;
					lay(o,on,a-22,up+(hat?0:8)-Math.abs(a)*0.12f,a+10,29-0.10f*Math.abs(a+6)+(i%2)*4-(Math.abs(a)>45?9:0),0.066f,0.021f,0.016f,0.10f,low);
				}
				break;
			case "spiky":
				if(spiky){
					for(int i=0;i<22;i++){
						float a=i*137.5f%360,h=18+62*(float)Math.sqrt((i+0.5f)/22);
						if((a<62||a>298)&&h<40)h=46;
						float len=0.17f+0.10f*rng.nextFloat();
						float[] p0=over(a,h,0.0f),p1=over(a,h+4,len*0.55f),p2=over(a+6-12*rng.nextFloat(),h+12,len);
						lock(o,curve(low?3:4,p0,p1,p2),0.085f,0.055f,1.0f,0.04f,HAIR,low);
					}
				}
				for(int i=0;i<6;i++){ float a=-50+20*i; lay(o,on,a*0.7f,up-6,a+(i%2==0?5:-5),20+(i%2)*7,0.056f,0.030f,0.036f,0.04f,low); }
				for(int s=-1;s<=1;s+=2){ lay(o,on,s*70,up-14,s*78,-6,0.050f,0.026f,0.030f,0.04f,low); lay(o,on,s*104,up-20,s*112,-18,0.066f,0.028f,0.034f,0.04f,low); }
				for(int i=0;i<4;i++){ float a=138+28*i; lay(o,on,a,up-24,a,-38+(i%2)*5,0.080f,0.030f,0.030f,0.04f,low); }
				break;
			case "long":
				flow(o,on,low);
				break;
			default:{ // ponytail, bun: drawn back, a light fringe
				for(int i=0;i<6;i++){ float a=-46+18*i; lay(o,on,a*0.8f-10,up,a+7,25-0.12f*Math.abs(a)+(i%2)*4,0.058f,0.026f,0.018f,0.10f,low); }
				for(int s=-1;s<=1;s+=2)lay(o,on,s*58,up-20,s*76,-22,0.026f,0.018f,0.018f,0.08f,low);
				if(style.equals("ponytail")){
					float[] at=over(180,30,0.05f);
					tie(o,at,v(0,0.35f,-1),0.060f,low);
					for(int i=0;i<7;i++){
						double g=Math.PI*2*i/6; float r=i==6?0:1,cx=(float)Math.cos(g)*r,sy=(float)Math.sin(g)*r;
						int m=o.vc;
						lock(o,curve(low?5:9,v(at[0]+cx*0.022f,at[1]+sy*0.02f,at[2]+0.02f),v(cx*0.050f,at[1]+0.035f+sy*0.035f,at[2]-0.10f),v(cx*0.075f,at[1]-0.17f+sy*0.02f,at[2]-0.185f-sy*0.055f),
							v(cx*0.075f,at[1]-0.50f,at[2]-0.165f-sy*0.055f),v(cx*0.045f,at[1]-0.80f-0.05f*rng.nextFloat(),at[2]-0.10f-sy*0.03f)),0.080f,0.064f,0.55f,-0.08f,i==6?HAIR_DARK:HAIR,low);
						hang(o,m,low,0);
					}
				}else{
					float[] at=over(180,48,0.10f);
					tie(o,over(180,47,0.030f),Figure3D.unit(Figure3D.sub(at,TOP)),0.105f,low);
					// coils wound into a ball
					float[] n=Figure3D.unit(Figure3D.sub(at,TOP)),u=v(1,0,0),w=Figure3D.cross(n,u);
					for(int i=0;i<3;i++){
						int c=low?10:18; float[][] ring=new float[c+1][];
						float rr=i==0?0.092f:i==1?0.060f:0.018f,hh=i==0?0.005f:i==1?0.052f:0.080f;
						for(int q=0;q<=c;q++){ double g=Math.PI*2*q/c; ring[q]=v(at[0]+(u[0]*(float)Math.cos(g)+w[0]*(float)Math.sin(g))*rr+n[0]*hh,at[1]+(u[1]*(float)Math.cos(g)+w[1]*(float)Math.sin(g))*rr+n[1]*hh,at[2]+(u[2]*(float)Math.cos(g)+w[2]*(float)Math.sin(g))*rr+n[2]*hh); }
						tube(o,ring,i==2?0.05f:0.056f,HAIR,low?5:8,n);
					}
				}
			}
		}
	}
	/** a round band along places */
	private static void tube(Parts o,float[][] path,float r,int slot,int sides,float[] up){
		int m=o.vc,n=path.length;
		for(int i=0;i<n;i++){
			float[] d=Figure3D.unit(Figure3D.sub(path[Math.min(n-1,i+1)],path[Math.max(0,i-1)]));
			if(i==0||i==n-1)d=Figure3D.unit(Figure3D.sub(path[1],path[n-2]));
			float[] s=Figure3D.unit(Figure3D.cross(d,up)),t=Figure3D.cross(s,d);
			for(int q=0;q<sides;q++){ double g=Math.PI*2*q/sides; float cs=(float)Math.cos(g),sn=(float)Math.sin(g);
				float nx=s[0]*cs+t[0]*sn,ny=s[1]*cs+t[1]*sn,nz=s[2]*cs+t[2]*sn;
				o.vertex(path[i][0]+nx*r,path[i][1]+ny*r,path[i][2]+nz*r,nx,ny,nz); }
		}
		for(int i=0;i+1<n;i++)for(int q=0;q<sides;q++){ int j=(q+1)%sides,a=m+i*sides,b=a+sides; o.facing(a+q,a+j,b+j,slot); o.facing(a+q,b+j,b+q,slot); }
	}
	static void tie(Parts o,float[] at,float[] way,float r,boolean low){
		float[] n=Figure3D.unit(way),u=v(1,0,0),w=Figure3D.unit(Figure3D.cross(n,u));
		int c=low?8:14; float[][] ring=new float[c+1][];
		for(int q=0;q<=c;q++){ double g=Math.PI*2*q/c; float cs=(float)Math.cos(g)*r,sn=(float)Math.sin(g)*r; ring[q]=v(at[0]+u[0]*cs+w[0]*sn,at[1]+u[1]*cs+w[1]*sn,at[2]+u[2]*cs+w[2]*sn); }
		tube(o,ring,0.020f,TIE,low?4:6,n);
	}
	/** what hangs below the head goes partly with the back */
	private static void hang(Parts o,int from,boolean low,int layer){
		int sides=low?4:6;
		for(int i=from;i<o.vc;i++){ o.hang[i]=Sculpt3D.smooth(-0.15f,-0.75f,o.p[i*3+1]); o.ring[i]=i-(i-from)%sides; o.stand[i]=layer*0.045f; }
	}

	// ================================================================== hats, glasses

	private static void hat(Parts o,String hat,boolean hair,boolean low){
		Sculpt3D.Blob head=o.anime?PLAIN:SKULL;
		if(hat.equals("none"))return;
		int cols=low?16:40;
		float[] turn=new float[cols];
		for(int i=0;i<cols;i++)turn[i]=(float)(Math.PI*2*i/cols-Math.PI);
		float lift=hair?0.062f:0.024f;
		int rows=low?6:11;
		float[] height=new float[rows];
		for(int k=0;k<rows;k++)height[k]=k==rows-1?1.5708f:0.10f+(1.5708f-0.10f)*k/(rows-1);
		if(hat.equals("brim")){
			// a crown with a dent, a band, a wide brim that dips a little at the front and back
			float rx=0.352f+lift*0.8f,rz=0.432f+lift*0.8f,y0=0.235f,cz=-0.055f;
			float[][] prof={{1.0f,0},{0.985f,0.075f},{0.94f,0.20f},{0.88f,0.315f},{0.80f,0.355f},{0.55f,0.335f},{0.25f,0.315f},{0.0f,0.31f}};
			int m=o.vc;
			for(int k=0;k<prof.length;k++)for(int i=0;i<cols;i++){
				float a=turn[i],r=prof[k][0],dent=k>=4?0.05f*(1-r)*(float)Math.cos(a)*(float)Math.cos(a):0;
				float s=(float)Math.sin(a),c=(float)Math.cos(a);
				float ny=k<3?0.12f:k==3?0.45f:1,h=k<3?1:k==3?0.9f:0.05f;
				float l=(float)Math.sqrt(ny*ny+h*h);
				o.vertex(s*rx*r,y0+prof[k][1]-dent,cz+c*rz*r,s*h/l,ny/l,c*h/l);
			}
			for(int k=0;k+1<prof.length;k++)for(int i=0;i<cols;i++){ int j=(i+1)%cols,a=m+k*cols,b=a+cols; o.facing(a+i,a+j,b+j,k==0?HAT2:HAT); o.facing(a+i,b+j,b+i,k==0?HAT2:HAT); }
			for(int under=0;under<2;under++){
				int q=o.vc;
				for(int k=0;k<4;k++)for(int i=0;i<cols;i++){
					float a=turn[i],s=(float)Math.sin(a),c=(float)Math.cos(a),u=k/3f,w=0.24f*u;
					float y=y0-0.004f+(under==0?0.008f:-0.008f)*(k==3?0.2f:1)+0.10f*u*u*s*s-0.055f*u*u*c*c;
					o.vertex(s*(rx*0.99f+w),y,cz+c*(rz*0.99f+w),0,under==0?1:-1,0);
				}
				for(int k=0;k<3;k++)for(int i=0;i<cols;i++){ int j=(i+1)%cols,a=q+k*cols,b=a+cols; o.facing(a+i,a+j,b+j,HAT); o.facing(a+i,b+j,b+i,HAT); }
			}
			return;
		}
		boolean beanie=hat.equals("beanie");
		float puff=beanie?0.045f:0.022f,edge=beanie?0.115f:0.155f;
		int panels=6;
		Sculpt3D.Field f=(x,y,z)->{
			float a=(float)Math.atan2(x,z+0.04f);
			float seam=beanie?0.005f*(float)Math.sin(a*22):-0.007f*(float)Math.exp(-Math.pow(Math.sin(a*panels/2.0),2)/0.012);
			float r=(float)Math.sqrt(x*x+(z+0.04f)*(z+0.04f));
			float k=lift+puff*Sculpt3D.smooth(edge,0.45f,y)+seam*Math.min(1,r/0.18f);
			if(beanie){ float c=y-(edge+0.055f); k+=0.030f*Sculpt3D.smooth(0.062f,0.048f,Math.abs(c)); }
			return head.at(x,y,z)-k;
		};
		Sculpt3D.Surface s=Sculpt3D.rays(f,TOP,turn,height,0.8f,0.05f);
		s.drop((x,y,z)->edge-y+(beanie?0:0.035f*(z>0?z:0)));
		if(beanie)s.paint((x,y,z)->edge+0.110f-y,1);
		s.tidy().normals(0.010f).hem(0.03f,null);
		o.add(s,new int[]{HAT,HAT2});
		if(beanie){ // a pompon
			Render3DScene.Mesh g=Kit3D.lump(5,0.095f,0.30f,low?1:2,1,0.9f,1);
			float[] at=over(head,180,86,lift+puff+0.055f);
			int m=o.vc;
			for(int i=0;i<g.vertexCount();i++)o.vertex(at[0]+g.positions[i*3],at[1]+g.positions[i*3+1],at[2]+g.positions[i*3+2],g.normals[i*3],g.normals[i*3+1],g.normals[i*3+2]);
			for(int t=0;t<g.triangleCount();t++)o.triangle(m+g.indices[t*3],m+g.indices[t*3+1],m+g.indices[t*3+2],HAT2);
			return;
		}
		// a cap's peak: curved down at the sides, thick; a button on top
		for(int under=0;under<2;under++){
			int q=o.vc,w=low?8:16;
			for(int k=0;k<=4;k++)for(int i=0;i<=w;i++){
				float a=(-66+132f*i/w)*DEG,u=k/4f,sn=(float)Math.sin(a),c=(float)Math.cos(a);
				float[] r=over(head,a/DEG,20,lift-0.012f);
				float len=0.27f*(float)Math.pow(Math.max(0,c*1.3f-0.30f),0.55)*u;
				float x=r[0]+sn*len*0.18f,z=r[2]+len,y=edge+0.018f-0.035f*Math.max(0,r[2])-0.12f*u*u*0.35f-0.55f*x*x*u;
				o.vertex(x,y+(under==0?0.008f:-0.008f)*(k==4?0:1),z,-x*0.9f,under==0?1:-1,0.15f);
			}
			for(int k=0;k<4;k++)for(int i=0;i<w;i++){ int a=q+k*(w+1)+i,b=a+w+1; o.facing(a,a+1,b+1,HAT2); o.facing(a,b+1,b,HAT2); }
		}
		int m=o.vc; float[] at=over(head,0,90,lift+puff);
		Render3DScene.Mesh g=Primitives3D.sphere(0.026f,8,5);
		for(int i=0;i<g.vertexCount();i++)o.vertex(at[0]+g.positions[i*3],at[1]+g.positions[i*3+1]*0.6f,at[2]+g.positions[i*3+2],g.normals[i*3],g.normals[i*3+1],g.normals[i*3+2]);
		for(int t=0;t<g.triangleCount();t++)o.triangle(m+g.indices[t*3],m+g.indices[t*3+1],m+g.indices[t*3+2],HAT2);
	}

	private static void glasses(Parts o,boolean low){
		float z0=front(0,0.0f)+0.012f;
		for(int s=-1;s<=1;s+=2){
			int c=low?10:22; float[][] ring=new float[c+1][];
			for(int q=0;q<=c;q++){
				double g=Math.PI*2*q/c; float cs=(float)Math.cos(g),sn=(float)Math.sin(g);
				float x=0.158f+0.112f*Math.signum(cs)*(float)Math.pow(Math.abs(cs),0.8),y=EY-0.012f+0.088f*Math.signum(sn)*(float)Math.pow(Math.abs(sn),0.8);
				ring[q]=v(s*x,y,z0-0.55f*(x-0.05f)*(x-0.05f)*1.6f+0.012f);
			}
			tube(o,ring,0.0085f,GLASSES,low?4:6,v(0,0,1));
			tube(o,new float[][]{v(s*0.268f,0.012f,z0-0.030f),v(s*0.325f,0.014f,z0-0.095f),v(s*0.372f,0.016f,0.06f),v(s*0.380f,0.012f,-0.07f),v(s*0.374f,-0.03f,-0.13f)},0.0080f,GLASSES,low?4:6,v(0,1,0));
		}
		tube(o,curve(5,v(-0.050f,-0.012f,z0+0.012f),v(0,0.004f,z0+0.020f),v(0.050f,-0.012f,z0+0.012f)),0.0080f,GLASSES,low?4:6,v(0,1,0));
	}

	// ================================================================== a person's own head

	private static final Map<String,Parts> CACHE=new LinkedHashMap<>(16,0.75f,true){
		@Override protected boolean removeEldestEntry(Map.Entry<String,Parts> e){ return size()>24; }
	};
	static Parts parts(String hair,String hat,boolean glasses,long seed,boolean low,boolean anime){
		if(!anime&&hair.equals("twintails"))hair="ponytail"; // (the cartoon's two: the nearest the natural head has)
		if(!anime&&hair.equals("bob"))hair="short";
		if(anime&&hair.equals("bun"))seed=1;
		if(!anime)
		if(!hair.equals("long")&&!hair.equals("ponytail")&&!hair.equals("spiky"))seed=1;
		String key=hair+"|"+hat+"|"+glasses+"|"+seed+"|"+low+(anime?"|anime":"");
		synchronized(CACHE){
			Parts o=CACHE.get(key);
			if(o!=null)return o;
			o=new Parts();
			if(anime){
				Anime3D.face(o,!hair.equals("none"),low);
				Anime3D.hair(o,hair,!hat.equals("none"),seed,low);
			}else{
				faceParts(o,!hair.equals("none"),low);
				hair(o,hair,!hat.equals("none"),seed,low);
			}
			hat(o,hat,!hair.equals("none"),low);
			if(glasses)glasses(o,low);
			CACHE.put(key,o);
			return o;
		}
	}

	/** What makes a head one person's: how far it is from a grown-up's shape */
	static final class Look {
		/** 0: a grown-up's head, 1: a small child's (or a doll's) */
		final float child;
		/** the eyes' size (1: a grown-up's) */
		final float eyes;
		/** 0: smooth, 1: old */
		final float old;
		/** 0: a man's face, 1: a woman's (a narrower jaw, a smaller nose and chin, a smooth brow, thin eyebrows, fuller lips) */
		final float fem;
		/** a cartoon's head: {@link Anime3D#place} */
		final boolean anime;
		Look(float child,float eyes,float old,float fem,boolean anime){ this.child=child; this.eyes=eyes; this.old=old; this.fem=fem; this.anime=anime; }
		/** Where a place of the grown-up head goes on this one */
		float[] place(float x,float y,float z){
			if(anime)return Anime3D.place(this,x,y,z);
			float c=child;
			if(z>0&&eyes!=1){ // the eyes bigger or smaller, what is round them giving way
				for(int s=-1;s<=1;s+=2){
					float dx=x-s*EX,dy=y-EY,d=dx*dx/(0.185f*0.185f)+dy*dy/(0.165f*0.165f);
					if(d<1){ float k=(eyes-1)*(1-d)*(1-d)*Sculpt3D.smooth(0.05f,0.2f,z); x+=dx*k; y+=dy*k; }
				}
			}
			if(fem>0&&z>-0.15f){
				float face=Sculpt3D.smooth(-0.15f,0.20f,z),a=Math.abs(x);
				float over=1-Sculpt3D.smooth(0.30f,0.40f,a); // (not the hair that hangs beside the face)
				float jaw=1-Sculpt3D.smooth(-0.46f,-0.10f,y);
				if(z>0.2f){
					float browY=0.088f,brow=(float)Math.exp(-(y-browY)*(y-browY)/(2*0.030f*0.030f))*(1-Sculpt3D.smooth(0.24f,0.30f,a));
					y+=fem*(brow*(-0.20f*(y-browY)+0.010f));
					float lip=(float)Math.exp(-(y-MY)*(y-MY)/(2*0.034f*0.034f)-x*x/(2*0.075f*0.075f)),wide=(float)Math.exp(-(y-MY)*(y-MY)/(2*0.05f*0.05f)-x*x/(2*0.14f*0.14f))*Sculpt3D.smooth(0.20f,0.30f,z);
					y+=fem*0.13f*(y-MY)*lip; z+=fem*0.010f*lip;
					x*=1-fem*0.15f*wide;
					z-=fem*0.012f*(float)Math.exp(-(y-0.07f)*(y-0.07f)/(2*0.04f*0.04f));
					float nose=(float)Math.exp(-(x*x)/(2*0.050f*0.050f)-(y+0.150f)*(y+0.150f)/(2*0.055f*0.055f));
					x*=1-fem*0.20f*nose; z-=fem*0.022f*nose;
				}
				x*=1-fem*0.20f*jaw*face*over;
				y+=fem*0.034f*(1-Sculpt3D.smooth(-0.50f,-0.34f,y))*face*over;
			}
			if(c>0){
				float face=Sculpt3D.smooth(-0.1f,0.25f,z);
				// the face low and small under a big forehead, the jaw round, the nose little
				float down=Sculpt3D.smooth(-0.46f,-0.10f,y)*(1-Sculpt3D.smooth(0.10f,0.46f,y));
				y-=0.085f*c*down*face;
				float low=1-Sculpt3D.smooth(-0.42f,-0.05f,y);
				x*=1+c*(0.17f+0.10f*low*(1-low)*4);
				z*=1+c*0.05f;
				float nose=(float)Math.exp(-(x*x)/(2*0.055f*0.055f)-(y+0.24f)*(y+0.24f)/(2*0.055f*0.055f));
				z-=0.045f*c*nose*face;
				float cheek=(float)Math.exp(-(Math.abs(x)-0.22f)*(Math.abs(x)-0.22f)/(2*0.08f*0.08f)-(y+0.26f)*(y+0.26f)/(2*0.09f*0.09f));
				x+=Math.signum(x)*0.030f*c*cheek*face; z+=0.020f*c*cheek*face;
			}
			if(old>0&&z>0.1f){ // the lines from the nose to the mouth, under the eyes, the cheeks fallen in
				float a=Math.abs(x);
				float t=Math.max(0,Math.min(1,(-0.195f-y)/0.13f)),lx=0.066f+0.052f*t;
				float fold=(float)Math.exp(-(a-lx)*(a-lx)/(2*0.011f*0.011f))*Sculpt3D.smooth(-0.35f,-0.30f,y)*(1-Sculpt3D.smooth(-0.20f,-0.17f,y));
				float bag=(float)Math.exp(-(y-(EY-0.062f+1.5f*(a-EX)*(a-EX)))*(y-(EY-0.062f+1.5f*(a-EX)*(a-EX)))/(2*0.009f*0.009f))*(1-Sculpt3D.smooth(0.05f,0.085f,Math.abs(a-EX)));
				float hollow=(float)Math.exp(-(a-0.21f)*(a-0.21f)/(2*0.05f*0.05f)-(y+0.24f)*(y+0.24f)/(2*0.07f*0.07f))*Sculpt3D.smooth(0.1f,0.2f,z);
				float brow=0;
				for(int i=0;i<3;i++){ float by=0.145f+0.042f*i; brow+=(float)Math.exp(-(y-by)*(y-by)/(2*0.007f*0.007f)); }
				z-=old*(0.018f*fold+0.012f*bag+0.028f*hollow+0.006f*brow*(1-Sculpt3D.smooth(0.12f,0.22f,a)));
				x-=Math.signum(x)*old*0.014f*hollow;
			}
			return v(x,y,z);
		}
		/** An eyeball's middle */
		float[] eye(int side,Parts o){
			if(anime)return Anime3D.eye(this,side,o);
			float[] f=place(EX,EY,0.35f);
			float ex=f[0]+(o.ballX-EX)*eyes;
			return v(side==0?ex:-ex,f[1],f[2]-0.35f+(o.ballZ+BALL)-BALL*eyes);
		}
	}
}
