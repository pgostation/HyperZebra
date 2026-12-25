import java.util.LinkedHashMap;
import java.util.Map;

/**
 * figure/fish@2 (3D-MODELER-SPEC-ja.md §19): a body carved from the lips to the tail's root with gill covers and a mouth, a
 * darker back, a light belly or bands painted on it, and fins of thin sheets with rays. Parameters, bones and motions are
 * Animals3D's.
 */
final class Fish3D extends Carved3D {
	static Presets3D.Made make(Recipe3D r){ return new Fish3D(r).made(); }

	private final Recipe3D r;
	private final float L,H,W,cy;
	private final Sculpt3D.Blob f=new Sculpt3D.Blob();

	private Fish3D(Recipe3D r){
		super(r.text("style").equals("lowpoly"));
		this.r=r; L=r.number("length"); H=L*r.number("height"); W=H*r.number("width"); cy=H*0.55f;
		rig.bone("body",null,0,cy,L*0.15f); rig.bone("body1","body",0,cy,-L*0.05f); rig.bone("body2","body1",0,cy,-L*0.22f); rig.bone("tail","body2",0,cy,-L*0.36f);
		rig.bone("dorsal","body1",0,cy+H*0.45f,-L*0.02f);
		for(int s=0;s<2;s++)rig.bone(Figure3D.SIDES[s]+"Fin","body",(s==0?1:-1)*W*0.44f,cy-H*0.14f,L*0.17f);
		begin(Human3D.look("fur",r.colour("body")));
	}

	private Presets3D.Made made(){
		String pattern=r.text("pattern");
		int bodyC=r.colour("body"),second=body.slot(Human3D.look("fur",r.colour("second"))),back=body.slot(Human3D.look("fur",Sculpt3D.shade(bodyC,0.74f))),
			finC=body.slot(Human3D.look("fur",Sculpt3D.blend(r.colour("second"),bodyC,0.35f))),line=body.slot(Human3D.look("figure/brow",Sculpt3D.shade(bodyC,0.42f)));
		int b0=rig.of("body"),b1=rig.of("body1"),b2=rig.of("body2"),bt=rig.of("tail");
		// ---- the body: stations from the lips to the tail's root: along it, its middle's height, its half size
		float[][] at={{0.475f,-0.03f,0.20f},{0.43f,-0.02f,0.42f},{0.35f,0.0f,0.68f},{0.25f,0.02f,0.89f},{0.13f,0.02f,1.0f},{0.0f,0.01f,0.97f},{-0.12f,0.01f,0.80f},{-0.23f,0.01f,0.55f},{-0.32f,0.0f,0.33f},{-0.385f,0.0f,0.25f}};
		for(int i=0;i+1<at.length;i++){
			float[] p=at[i],q=at[i+1]; float mid=(p[0]+q[0])/2;
			f.add(new Sculpt3D.Limb(v(0,cy+p[1]*H,p[0]*L),v(0,cy+q[1]*H,q[0]*L),p[2],q[2],X,W*0.5f*(mid<-0.2f?0.8f:1),H*0.5f,0.03f*L,0,mid>0.1f?b0:mid>-0.12f?b1:mid>-0.28f?b2:bt,false));
		}
		float[] mouth=v(0,cy-0.05f*H,0.50f*L);
		for(int s=-1;s<=1;s+=2)f.lump(v(s*W*0.30f,cy-0.04f*H,0.245f*L),W*0.21f,H*0.27f,L*0.075f,0.05f*H,b0); // the gill covers
		f.lump(v(0,mouth[1]+0.030f*H,0.485f*L),W*0.17f,H*0.050f,L*0.022f,0.05f*H,b0); f.lump(v(0,mouth[1]-0.045f*H,0.475f*L),W*0.15f,H*0.045f,L*0.022f,0.05f*H,b0); // the lips
		float cell=(low?0.075f:0.034f)*Math.min(L,H*3.2f);
		cell=Math.min(cell,W*0.22f);
		Sculpt3D.Surface s=Sculpt3D.net(f,v(-0.62f*W,cy-0.62f*H,-0.46f*L),v(0.62f*W,cy+0.62f*H,0.56f*L),cell).even(low?1:2);
		s.paint((x,y,z)->y-(cy+0.22f*H+0.015f*H*(float)Math.sin(z*40/L)-0.30f*H*smooth(0.36f*L,0.52f*L,z)*0.4f-0.20f*H*smooth(-0.1f*L,-0.36f*L,z)),2);
		if(pattern.equals("belly"))s.paint((x,y,z)->cy-0.12f*H+0.012f*H*(float)Math.sin(z*34/L)+0.06f*H*smooth(0.3f*L,0.5f*L,z)-0.10f*H*smooth(-0.1f*L,-0.36f*L,z)-y,1);
		else if(pattern.equals("stripes"))s.paint((x,y,z)->{ // bands behind the gills, wider in the middle
			float best=-1,w=0.036f*L;
			for(float c:new float[]{0.155f,0.015f,-0.125f,-0.25f}){ float d=Math.abs(z-c*L+0.05f*L*(float)Math.pow((y-cy)/(0.5f*H),2)); best=Math.max(best,w*(1.15f-0.4f*Math.abs(y-cy)/(0.5f*H))*(c<-0.2f?0.7f:1)-d); }
			return best;
		},1);
		s.tidy().normals(cell*0.6f);
		int first=body.mark(); int[] bones=new int[4]; float[] weights=new float[4]; int[] slots={0,second,back};
		for(int i=0;i<s.vc;i++){
			int q=b.vertex(s.p[i*3],s.p[i*3+1],s.p[i*3+2],s.n[i*3],s.n[i*3+1],s.n[i*3+2],s.p[i*3+2]/L+0.5f,1-s.p[i*3+1]/(H*1.1f));
			along(s.p[i*3+2],bones,weights); body.set(q,bones,weights);
		}
		for(int t=0;t<s.tc;t++){ b.slot=slots[s.slot[t]]; b.triangle(first+s.tri[t*3],first+s.tri[t*3+1],first+s.tri[t*3+2]); }
		b.slot=0;
		// ---- the eyes, the mouth's line, the gills' edges
		int iris=body.slot(Human3D.look("figure/iris",0xD8B040));
		for(int q=0;q<2;q++){
			float sg=q==0?1:-1,e=0.080f*H; float[] n=Figure3D.unit(v(sg,0.08f,0.22f)),c0=v(0,cy+0.10f*H,0.355f*L);
			float[] c=Figure3D.add(c0,n,Sculpt3D.ray(f,c0,n[0],n[1],n[2],W)-0.50f*e);
			eye(c,n,e,rig.bone(Figure3D.SIDES[q]+"Eye","body",c[0],c[1],c[2]),iris,0.80f,0.95f,1.35f,1.35f);
			float[][] g=new float[low?5:10][];
			for(int i=0;i<g.length;i++){ float a=-1.15f+2.3f*i/(g.length-1); g[i]=side(sg,cy-0.03f*H+0.30f*H*(float)Math.sin(a),0.255f*L-0.085f*L*(float)Math.cos(a)); }
			tube(g,v(0,0,1),t->0.010f*H*(1-0.6f*Math.abs(2*t-1)),t->0.008f*H,5,line,one(b0),true);
		}
		float[][] m=new float[low?5:11][];
		for(int i=0;i<m.length;i++){
			float t=-1+2f*i/(m.length-1),yaw=(float)Math.toRadians(80*t); float[] c0=v(0,mouth[1]-0.012f*H+0.020f*H*t*t,0.42f*L);
			float dx=(float)Math.sin(yaw),dz=(float)Math.cos(yaw); m[i]=Figure3D.add(c0,v(dx,0,dz),Sculpt3D.ray(f,c0,dx,0,dz,0.3f*L)+0.001f*L);
		}
		tube(m,v(0,1,0),t->0.011f*H*(1-0.6f*Math.abs(2*t-1)),t->0.008f*H,5,line,one(b0),true);
		fins(finC,b0,b1,b2,bt);
		return finish();
	}
	private void along(float z,int[] ab,float[] w){
		float[] at={0.15f*L,-0.05f*L,-0.22f*L,-0.36f*L}; int[] bn={rig.of("body"),rig.of("body1"),rig.of("body2"),rig.of("tail")};
		java.util.Arrays.fill(ab,0); java.util.Arrays.fill(w,0);
		int i=0;
		while(i<3&&z<at[i+1])i++;
		ab[0]=bn[i]; w[0]=1;
		if(i<3&&z<at[i]){ float k=smooth(0,1,(at[i]-z)/(at[i]-at[i+1])); ab[1]=bn[i+1]; w[0]=1-k; w[1]=k; }
	}
	/** the side's surface at a height and a place along the body */
	private float[] side(float sg,float y,float z){ return v(sg*Sculpt3D.ray(f,v(0,y,z),sg,0,0,W),y,z); }

	/** One fin: from its root's line out to its edge's, its rays seen as ripples and its edge a little ragged */
	private void fin(float[][] root,float[][] edge,float thick,int slot,Share share){
		int n=low?6:17,rows=low?3:5;
		float[][] a=line(root,n),c=line(edge,n);
		float[] out=Figure3D.unit(Figure3D.cross(Figure3D.sub(a[n-1],a[0]),Figure3D.sub(c[n/2],a[n/2])));
		float[][][] p=new float[rows][n][];
		for(int q=0;q<rows;q++)for(int i=0;i<n;i++){
			float t=(float)q/(rows-1),k=low?0:(i%2==0?1:-1)*0.35f*thick*(0.4f+t);
			p[q][i]=Figure3D.add(Figure3D.lerp(a[i],c[i],t*(low?1:1-(i%2)*0.05f*t)),out,k);
		}
		sheet(p,thick,slot,share);
	}

	private void fins(int slot,int b0,int b1,int b2,int bt){
		float fins=r.number("fins"),tail=r.number("tail"),th=0.010f*H;
		float z0=-0.36f*L,h0=0.105f*H,len=0.20f*L*tail+0.02f*L,hh=0.52f*H*tail;
		// the tail: one crescent, its two points longer than its middle
		fin(new float[][]{v(0,cy-h0,z0),v(0,cy,z0-0.006f*L),v(0,cy+h0,z0)},
			new float[][]{v(0,cy-hh,z0-len),v(0,cy-hh*0.62f,z0-len*0.80f),v(0,cy,z0-len*0.50f),v(0,cy+hh*0.62f,z0-len*0.80f),v(0,cy+hh,z0-len)},th,slot,one(bt));
		if(fins<=0)return;
		int dor=rig.of("dorsal");
		float[] zs={0.17f,0.08f,-0.03f,-0.13f,-0.21f},up={0.10f,0.30f,0.26f,0.17f,0.10f},lean={-0.045f,-0.065f,-0.075f,-0.080f,-0.085f};
		float[][] a=new float[5][],c=new float[5][];
		for(int i=0;i<5;i++){ float y=top(zs[i]*L,1); a[i]=v(0,y-0.03f*H,zs[i]*L); c[i]=v(0,y+up[i]*H*fins,(zs[i]+lean[i])*L); }
		fin(a,c,th,slot,(t,ab,k)->{ ab[0]=dor; ab[1]=b1; k[0]=0.5f*(1-t); });
		// under the body: before the tail, and a pair below the breast
		float[] zu={-0.13f,-0.18f,-0.23f},du={0.17f,0.15f,0.08f};
		a=new float[3][]; c=new float[3][];
		for(int i=0;i<3;i++){ float y=top(zu[i]*L,-1); a[i]=v(0,y+0.03f*H,zu[i]*L); c[i]=v(0,y-du[i]*H*fins,(zu[i]-0.055f)*L); }
		fin(a,c,th,slot,one(b2));
		for(int s=0;s<2;s++){
			float sg=s==0?1:-1; int bone=rig.of(Figure3D.SIDES[s]+"Fin");
			float y=top(0.06f*L,-1);
			fin(new float[][]{v(sg*W*0.16f,y+0.05f*H,0.10f*L),v(sg*W*0.17f,y+0.05f*H,0.06f*L)},new float[][]{v(sg*(W*0.22f+0.05f*H*fins),y-0.13f*H*fins,0.055f*L),v(sg*(W*0.20f+0.03f*H*fins),y-0.10f*H*fins,-0.01f*L)},th,slot,one(b0));
			float[] o=side(sg,cy-0.14f*H,0.165f*L); float q=0.36f*H*fins;
			fin(new float[][]{v(o[0]-sg*0.02f*W,o[1]+0.055f*H,o[2]),v(o[0]-sg*0.02f*W,o[1]-0.055f*H,o[2]-0.01f*L)},
				new float[][]{v(o[0]+sg*q*0.50f,o[1]+0.10f*q,o[2]-q*0.85f),v(o[0]+sg*q*0.62f,o[1]-0.30f*q,o[2]-q*0.80f),v(o[0]+sg*q*0.52f,o[1]-0.58f*q,o[2]-q*0.45f)},th,slot,one(bone));
		}
	}
	/** the back's (1) or the belly's (-1) height at a place along the body */
	private float top(float z,int way){ return cy+way*Sculpt3D.ray(f,v(0,cy,z),0,way,0,0.8f*H); }

	private Presets3D.Made finish(){
		Map<String,Figure3D.Motion> motions=new LinkedHashMap<>();
		motions.put("swim",Animals3D::swim);
		motions.put("idle",(t,p)->{ Animals3D.swim(t*0.25f,p); p.set("leftFin",0,0,15*Figure3D.sin(t*3)); p.set("rightFin",0,0,-15*Figure3D.sin(t*3)); });
		Presets3D.Made made=Figure3D.finish(body,motions,new float[]{0.8f,3},new boolean[]{true,true});
		made.flat=low;
		made.paces=new LinkedHashMap<>();
		made.paces.put("swim",L*1.2f/0.8f);
		return made;
	}
}
