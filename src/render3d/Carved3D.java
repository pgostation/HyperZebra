import java.util.ArrayList;
import java.util.List;

/**
 * What the carved animals share (3D-MODELER-SPEC-ja.md §19): a skeleton and a body being built, and the pieces put on a carved
 * surface - balls, tubes along a line, eyes, feathers and fins.
 */
abstract class Carved3D {
	static final float[] X={1,0,0};
	static float[] v(float x,float y,float z){ return new float[]{x,y,z}; }
	static float mix(float a,float b,float t){ return Sculpt3D.mix(a,b,t); }
	static float smooth(float a,float b,float x){ return Sculpt3D.smooth(a,b,x); }

	final boolean low;
	final Figure3D.Rig rig=new Figure3D.Rig();
	Figure3D.Body body;
	MeshBuilder3D b;
	Carved3D(boolean low){ this.low=low; }
	/** starts the body (slot 1's look) */
	final void begin(String look){ body=new Figure3D.Body(rig,look); b=body.b; }

	/** a ball stretched along the head's (or the world's) axes */
	final void ball(float[] at,float rx,float ry,float rz,float[] turn,int slot,int bone,int sides){
		int m0=body.mark(); b.slot=slot;
		b.add(Primitives3D.sphere(1,low?6:sides,low?4:Math.max(4,sides/2)),Math3D.trs(at,turn,v(rx,ry,rz)));
		body.bind(m0,bone,bone,0); b.slot=0;
	}
	/** a smooth line through places, n of them */
	static float[][] line(float[][] k,int n){
		float[][] out=new float[n][];
		for(int i=0;i<n;i++){
			float u=(float)i/(n-1)*(k.length-1); int s=Math.min(k.length-2,(int)u); u-=s;
			float[] a=k[Math.max(0,s-1)],p=k[s],c=k[s+1],d=k[Math.min(k.length-1,s+2)];
			out[i]=new float[3];
			for(int q=0;q<3;q++)out[i][q]=0.5f*(2*p[q]+(c[q]-a[q])*u+(2*a[q]-5*p[q]+4*c[q]-d[q])*u*u+(3*p[q]-a[q]-3*c[q]+d[q])*u*u*u);
		}
		return out;
	}
	interface Radius { float at(float t); }
	interface Share { void at(float t,int[] ab,float[] k); }
	/** a tube along places: its half width across `side` and its thickness, by the way along it */
	final void tube(float[][] p,float[] side,Radius wide,Radius deep,int sides,int slot,Share share,boolean capped){ tube(p,side,wide,deep,sides,slot,share,capped,2,slot); }
	/** (past `tip` along it another colour) */
	final void tube(float[][] p,float[] side,Radius wide,Radius deep,int sides,int slot,Share share,boolean capped,float tip,int slot2){
		List<Figure3D.Ring> rs=new ArrayList<>();
		int[] ab=new int[2]; float[] k=new float[1];
		for(int i=0;i<p.length;i++){
			float t=(float)i/(p.length-1);
			float[] d=Figure3D.sub(p[Math.min(p.length-1,i+1)],p[Math.max(0,i-1)]);
			float[][] ax=Figure3D.across(d,side);
			share.at(t,ab,k);
			rs.add(new Figure3D.Ring(p[i],ax[0],ax[1],wide.at(t),deep.at(t),ab[0],ab[1],k[0],t>=tip?slot2:slot));
		}
		Figure3D.loft(body,rs,low?Math.max(4,sides/2):sides,capped,true);
	}
	static Share one(int bone){ return (t,ab,k)->{ ab[0]=ab[1]=bone; k[0]=0; }; }
	final void vert(float[] c,float[] n,float e,int bone){ int q=b.vertex(c[0]+n[0]*e,c[1]+n[1]*e,c[2]+n[2]*e,n[0],n[1],n[2],0.5f,0.5f); body.set(q,bone,bone,0); }


	/**
	 * An eye that lies in the surface: a ball's front with a pupil (wide × high times a round one's), an iris up to `ring`
	 * (radians from its middle), a dark rim, a light; closing for "blink". c: the ball's middle, n: the way it looks
	 */
	final void eye(float[] c,float[] n,float e,int bone,int iris,float ring,float rim,float wide,float high){
		int pupil=body.slot("figure/pupil"),white=body.slot("figure/eye"),seg=low?8:14;
		float[] up=Figure3D.unit(Figure3D.sub(v(0,1,0),v(n[0]*n[1],n[1]*n[1],n[2]*n[1]))),side=Figure3D.cross(up,n);
		float[] rings={0.36f,ring,rim,1.25f}; int[] slot={pupil,iris,pupil,pupil};
		int m0=body.mark();
		vert(c,n,e,bone);
		for(int k=0;k<rings.length;k++)for(int i=0;i<seg;i++){
			double a=Math.PI*2*i/seg; float sn=(float)Math.sin(rings[k]),x=(float)Math.cos(a)*sn*(k==0?wide:1),y=(float)Math.sin(a)*sn*(k==0?high:1),z=(float)Math.sqrt(Math.max(0,1-x*x-y*y));
			vert(c,v(side[0]*x+up[0]*y+n[0]*z,side[1]*x+up[1]*y+n[1]*z,side[2]*x+up[2]*y+n[2]*z),e,bone);
		}
		for(int k=0;k<rings.length;k++)for(int i=0;i<seg;i++){
			int j=(i+1)%seg,a=m0+1+k*seg; b.slot=slot[k];
			if(k==0)b.triangle(m0,a+i,a+j);
			else{ int d=a-seg; b.triangle(d+i,a+i,a+j); b.triangle(d+i,a+j,d+j); }
		}
		int hl=body.mark();
		float hx=0.24f*(n[2]>0.6f?-1:1)*Math.signum(n[0]);
		for(int i=-1;i<6;i++){
			double a=Math.PI*2*i/6; float x=hx+(i<0?0:0.13f*(float)Math.cos(a)),y=0.34f+(i<0?0:0.13f*(float)Math.sin(a)),z=(float)Math.sqrt(1-x*x-y*y);
			vert(c,v(side[0]*x+up[0]*y+n[0]*z,side[1]*x+up[1]*y+n[1]*z,side[2]*x+up[2]*y+n[2]*z),e*1.03f,bone);
		}
		b.slot=white;
		for(int i=0;i<6;i++)b.triangle(hl,hl+1+i,hl+1+(i+1)%6);
		for(int q=m0;q<body.mark();q++){ // closed: down to a line
			float[] p=body.pos(q); float y=(p[0]-c[0])*up[0]+(p[1]-c[1])*up[1]+(p[2]-c[2])*up[2],to=-0.30f*e+0.06f*y,dn=q>=hl?-0.5f*e:0;
			body.morph("blink",q,up[0]*(to-y)+n[0]*dn,up[1]*(to-y)+n[1]*dn,up[2]*(to-y)+n[2]*dn);
		}
		b.slot=0;
	}

	/** A thin sheet between lines of places (rows from the root to the edge), `thick` at the root: a fin, seen from both sides */
	final void sheet(float[][][] p,float thick,int slot,Share share){
		int rows=p.length,n=p[0].length;
		int[] ab=new int[2]; float[] k=new float[1];
		for(int side=-1;side<=1;side+=2){
			int first=body.mark();
			for(int r=0;r<rows;r++)for(int i=0;i<n;i++){
				float[] c=p[r][i],m=Figure3D.unit(Figure3D.cross(Figure3D.sub(p[r][Math.min(n-1,i+1)],p[r][Math.max(0,i-1)]),Figure3D.sub(p[Math.min(rows-1,r+1)][i],p[Math.max(0,r-1)][i])));
				float t=(float)r/(rows-1),h=side*thick*(1-0.9f*t);
				int q=b.vertex(c[0]+m[0]*h,c[1]+m[1]*h,c[2]+m[2]*h,m[0]*side,m[1]*side,m[2]*side,(float)i/(n-1),t);
				share.at(t,ab,k); body.set(q,ab[0],ab[1],k[0]);
			}
			b.slot=slot;
			for(int r=0;r+1<rows;r++)for(int i=0;i+1<n;i++){
				int a=first+r*n+i,c=a+n;
				if(side>0){ b.triangle(a,a+1,c+1); b.triangle(a,c+1,c); } else { b.triangle(a,c+1,a+1); b.triangle(a,c,c+1); }
			}
		}
		b.slot=0;
	}
}
