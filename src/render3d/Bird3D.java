import java.util.LinkedHashMap;
import java.util.Map;

/**
 * figure/bird@2 (3D-MODELER-SPEC-ja.md §19): a body carved as one drop from the head to the tail's root, wings of feathers
 * that lie folded along the back when it stands or walks and open to fly, a fan of tail feathers, a beak in two halves,
 * feet with claws. Parameters, bones and motions are Animals3D's.
 */
final class Bird3D extends Carved3D {
	static Presets3D.Made make(Recipe3D r){ return new Bird3D(r).made(); }

	private final Recipe3D r;
	private final float L,R,cy,legH,wing,arm,hr;
	private final float[] hd;
	private final Sculpt3D.Blob f=new Sculpt3D.Blob();

	private Bird3D(Recipe3D r){
		super(r.text("style").equals("lowpoly"));
		this.r=r; L=r.number("size"); R=0.27f*L; hr=0.155f*L;
		legH=L*(0.12f+0.4f*r.number("legs")); cy=legH+R*0.8f;
		wing=L*r.number("wings")*0.5f-R*0.80f; arm=wing*0.40f;
		float nk=r.number("neck");
		rig.bone("hips",null,0,cy,0);
		rig.bone("neck","hips",0,cy+R*0.45f,L*0.24f);
		hd=v(0,cy+R*0.80f+L*0.34f*nk,L*0.36f+L*0.10f*nk);
		rig.bone("head","neck",hd[0],hd[1],hd[2]);
		rig.bone("tail","hips",0,cy+R*0.20f,-L*0.40f);
		for(int s=0;s<2;s++){
			String S=Figure3D.SIDES[s]; float sg=s==0?1:-1;
			rig.bone(S+"Wing","hips",sg*R*0.90f,cy+R*0.30f,L*0.17f);
			rig.bone(S+"WingTip",S+"Wing",sg*(R*0.90f+arm),cy+R*0.30f,L*0.17f);
			rig.bone(S+"UpperLeg","hips",sg*R*0.42f,cy-R*0.45f,-0.02f*L);
			rig.bone(S+"Foot",S+"UpperLeg",sg*R*0.42f,L*0.022f,0.02f*L);
		}
		begin(Human3D.look("fur",r.colour("body")));
	}

	/** the wing's turn when it lies along the back, as the three degrees of a pose */
	private float[] folded(int s){
		float sg=s==0?1:-1;
		float[] span=Figure3D.unit(v(-0.10f*sg,-0.13f,-1)),top=Figure3D.unit(v(0.92f*sg,0.40f,0)); // (where its length and its upper side go)
		float k=top[0]*span[0]+top[1]*span[1]+top[2]*span[2];
		top=Figure3D.unit(Figure3D.add(top,span,-k));
		float[] ex=v(span[0]*sg,span[1]*sg,span[2]*sg),ez=Figure3D.cross(ex,top);
		// R = Rz Ry Rx
		double y=Math.asin(Math.max(-1,Math.min(1,-ex[2]))),z=Math.atan2(ex[1],ex[0]),x=Math.atan2(top[2],ez[2]);
		return v((float)Math.toDegrees(x),(float)Math.toDegrees(y),(float)Math.toDegrees(z));
	}

	private Presets3D.Made made(){
		int hips=rig.of("hips"),neck=rig.of("neck"),head=rig.of("head"),tail=rig.of("tail");
		int belly=body.slot(Human3D.look("fur",r.colour("belly"))),wingC=body.slot(Human3D.look("fur",r.colour("wing"))),
			covert=body.slot(Human3D.look("fur",Sculpt3D.blend(r.colour("wing"),r.colour("body"),0.55f))),beakC=body.slot(Human3D.look("plain",r.colour("beakcolor")));
		// ---- the body, the neck, the head
		f.lump(v(0,cy,0.10f*L),v(0,0.35f,1),X,0.30f*L,R*0.95f,R*1.0f,0,hips);
		f.lump(v(0,cy+0.02f*R,-0.10f*L),v(0,-0.08f,1),X,0.30f*L,R*0.82f,R*0.80f,0.25f*R,hips);
		f.limb(v(0,cy+0.05f*R,-0.22f*L),v(0,cy+0.18f*R,-0.46f*L),0.52f*R,0.20f*R,X,1.1f,0.8f,0.35f*R,tail);
		f.limb(v(0,cy+0.25f*R,0.18f*L),v(0,hd[1]-0.3f*hr,hd[2]-0.15f*hr),0.68f*R,0.74f*hr,0.30f*R,neck);
		f.lump(hd,hr*0.96f,hr*0.94f,hr*1.06f,0.35f*hr,head);
		f.lump(Figure3D.add(hd,v(0,-0.12f,1),hr*0.62f),hr*0.50f,hr*0.46f,hr*0.50f,0.35f*hr,head);
		for(int s=0;s<2;s++){
			String S=Figure3D.SIDES[s]; float[] p=rig.place(S+"UpperLeg"); // (the feathered thighs)
			f.limb(p,v(p[0],mix(p[1],0.03f*L,0.38f),p[2]+0.005f*L),0.36f*R,0.12f*R,0.22f*R,rig.of(S+"UpperLeg"));
		}
		float cell=(low?0.075f:0.036f)*L;
		Sculpt3D.Surface s=Sculpt3D.net(f,v(-1.4f*R,0,-0.62f*L),v(1.4f*R,hd[1]+1.5f*hr,hd[2]+1.6f*hr),cell).even(low?1:2);
		// the breast and the belly, up to the throat
		s.paint((x,y,z)->{
			float line=cy-0.12f*R+smooth(0.10f*L,0.34f*L,z)*Math.max(0.5f*R,hd[1]-0.30f*hr-cy)-smooth(-0.1f*L,-0.45f*L,z)*0.05f*R;
			return Math.max(line-y,-0.2f*L)-Math.max(0,z<0?0:0)-0.25f*Math.abs(x)*smooth(0.2f*L,0.36f*L,z);
		},1);
		s.tidy().normals(cell*0.6f);
		int first=body.mark(); int[] bones=new int[4]; float[] weights=new float[4];
		for(int i=0;i<s.vc;i++){
			int q=b.vertex(s.p[i*3],s.p[i*3+1],s.p[i*3+2],s.n[i*3],s.n[i*3+1],s.n[i*3+2],(float)(Math.atan2(s.p[i*3],s.p[i*3+1]-cy)/(Math.PI*2))+0.5f,s.p[i*3+2]/L+0.5f);
			Sculpt3D.weigh(f,s.p[i*3],s.p[i*3+1],s.p[i*3+2],0.10f*R,bones,weights); body.set(q,bones,weights);
		}
		for(int t=0;t<s.tc;t++){ b.slot=s.slot[t]==1?belly:0; b.triangle(first+s.tri[t*3],first+s.tri[t*3+1],first+s.tri[t*3+2]); }
		b.slot=0;
		// ---- the beak: the upper half hooked a little over the lower one
		float beak=L*(0.06f+0.3f*r.number("beak"));
		float[] b0=Figure3D.add(hd,v(0,-0.14f,1),hr*0.90f),way=Figure3D.unit(v(0,-0.16f,1));
		float bw=Math.min(0.40f*hr,0.16f*hr+0.30f*beak);
		float[][] k=line(new float[][]{b0,Figure3D.add(Figure3D.add(b0,way,beak*0.45f),v(0,1,0),0.03f*beak),Figure3D.add(Figure3D.add(b0,way,beak),v(0,-1,0),0.10f*beak)},low?4:8);
		tube(k,X,t->bw*(float)Math.pow(1-t*0.97f,0.75),t->bw*0.78f*(float)Math.pow(1-t*0.97f,0.75),10,beakC,one(head),true);
		int under=body.slot(Human3D.look("plain",Sculpt3D.shade(r.colour("beakcolor"),0.72f)));
		k=line(new float[][]{Figure3D.add(b0,v(0,-1,0),bw*0.42f),Figure3D.add(Figure3D.add(b0,way,beak*0.45f),v(0,-1,0),bw*0.42f),Figure3D.add(Figure3D.add(b0,way,beak*0.84f),v(0,-1,0),bw*0.20f)},low?4:7);
		tube(k,X,t->bw*0.82f*(float)Math.pow(1-t*0.95f,0.8),t->bw*0.42f*(float)Math.pow(1-t*0.95f,0.8),8,under,one(head),true);
		// ---- the eyes
		int iris=body.slot(Human3D.look("figure/iris",0x3A2414));
		for(int q=0;q<2;q++){
			float sg=q==0?1:-1,e=0.19f*hr; float[] n=Figure3D.unit(v(sg*0.88f,0.16f,0.46f)),c0=Figure3D.add(hd,v(0,0.10f,0.18f),hr);
			float t=Sculpt3D.ray(f,c0,n[0],n[1],n[2],3*hr);
			float[] c=Figure3D.add(c0,n,t-0.45f*e);
			eye(c,n,e,rig.bone(Figure3D.SIDES[q]+"Eye","head",c[0],c[1],c[2]),iris,0.72f,0.86f,1.3f,1.3f);
		}
		for(int q=0;q<2;q++)wing(q,wingC,covert);
		// ---- the tail: a fan
		float tl=L*0.55f*r.number("tail");
		if(tl>0.005f){
			int n=low?5:9;
			for(int i=0;i<n;i++){
				float a=(i-(n-1)/2f)/((n-1)/2f),turn=(float)Math.toRadians(15*a),lift=-Math.abs(a)*0.012f*L;
				feather(v(a*0.05f*L,cy+0.20f*R+lift,-0.38f*L),v((float)Math.sin(turn),0.10f,-(float)Math.cos(turn)),v(0,1,0),tl*(1-0.10f*a*a)+0.08f*L,0.050f*L,tail,wingC);
			}
		}
		legs(beakC);
		return finish();
	}

	/** A feather: a flat blade from a root along a way, rounded at its end, its upper side toward `up` */
	private void feather(float[] at,float[] way,float[] up,float len,float w,int bone,int slot){ feather(at,way,up,len,w,bone,slot,0.05f); }
	/** (its end bent down by a part of its length: a wing's, so that it goes round the back when folded) */
	private void feather(float[] at,float[] way,float[] up,float len,float w,int bone,int slot,float bend){
		float[] d=Figure3D.unit(way);
		float[][] p=new float[low?4:6][];
		for(int i=0;i<p.length;i++){ float t=(float)i/(p.length-1); p[i]=Figure3D.add(Figure3D.add(at,d,len*(1-(1-t)*(1-t)*0.35f-0.65f*(1-t))),up,-bend*len*t*t); }
		float[] side=Figure3D.cross(d,up);
		tube(p,side,t->w*(t<0.6f?mix(0.55f,1,smooth(0,0.6f,t)):(float)Math.sqrt(Math.max(0.02,1-Math.pow((t-0.6f)/0.42f,2.4)))),t->0.0055f*L*(1-0.6f*t),low?4:6,slot,one(bone),true);
	}

	private void wing(int s,int slot,int covert){
		String S=Figure3D.SIDES[s]; float sg=s==0?1:-1;
		int in=rig.of(S+"Wing"),out=rig.of(S+"WingTip");
		float[] o=rig.place(S+"Wing"),up=v(0,1,0);
		float hand=wing*0.60f; // (where the arm's bones end; the longest feathers reach on to the tip)
		// the arm: thick at the shoulder, its front edge round
		float[][] k={v(o[0]-sg*0.06f*L,o[1],o[2]-0.02f*L),v(o[0]+sg*arm*0.5f,o[1]+0.012f*L,o[2]+0.012f*L),v(o[0]+sg*arm,o[1],o[2]),v(o[0]+sg*hand,o[1]-0.006f*L,o[2]-0.035f*L)};
		tube(line(k,low?5:10),v(0,0,1),t->L*mix(0.100f,0.030f,t)*(0.45f+0.55f*smooth(0,0.2f,t)),t->L*mix(0.036f,0.010f,t)*(0.6f+0.4f*smooth(0,0.2f,t)),low?6:10,covert,(t,ab,w)->{ ab[0]=in; ab[1]=out; w[0]=smooth(0.55f,0.78f,t); },true);
		int sec=low?4:7,pri=low?4:7;
		float chord=0.27f*L;
		for(int i=0;i<sec;i++){ // along the arm, pointing back
			float t=(i+0.2f)/sec,x=arm*(0.02f+0.98f*t);
			feather(v(o[0]+sg*x,o[1]-0.004f*L-0.0022f*L*i,o[2]-0.02f*L),v(sg*(0.10f+0.16f*t),-0.02f,-1),up,chord*(0.92f+0.06f*t),0.050f*L+0.14f*arm/sec,in,slot,0.24f);
		}
		for(int i=0;i<pri;i++){ // along the hand, fanned out to the tip
			float t=(i+0.5f)/pri,x=arm+(hand-arm)*t,a=(float)Math.toRadians(mix(12,72,(float)Math.pow(t,1.15)));
			float len=mix(chord,(wing-hand)/(float)Math.sin(Math.toRadians(70)),t);
			feather(v(o[0]+sg*x,o[1]-0.006f*L-0.0022f*L*(sec+i),o[2]-0.02f*L-0.03f*L*t),v(sg*(float)Math.sin(a),-0.01f,-(float)Math.cos(a)),up,len,mix(0.052f,0.036f,t)*L,out,slot);
		}
		int cov=low?4:9;
		for(int i=0;i<cov;i++){ // the short ones over their roots
			float t=(i+0.4f)/cov,x=hand*0.94f*t,a=(float)Math.toRadians(mix(8,40,t*t));
			feather(v(o[0]+sg*x,o[1]+0.016f*L*(1-t)+0.004f*L,o[2]-0.01f*L-0.03f*L*t*t),v(sg*(float)Math.sin(a),-0.07f,-(float)Math.cos(a)),up,mix(0.19f,0.12f,t)*L,0.046f*L,x<arm?in:out,covert,0.12f);
		}
	}

	private void legs(int slot){
		int claw=body.slot(Human3D.look("plain",Sculpt3D.shade(r.colour("beakcolor"),0.40f)));
		for(int s=0;s<2;s++){
			String S=Figure3D.SIDES[s]; float[] l0=rig.place(S+"UpperLeg"),f0=rig.place(S+"Foot");
			int ul=rig.of(S+"UpperLeg"),ft=rig.of(S+"Foot"); float w=0.017f*L;
			tube(line(new float[][]{v(l0[0],mix(l0[1],f0[1],0.25f),l0[2]),v(l0[0],mix(l0[1],f0[1],0.5f),l0[2]-0.008f*L),f0},low?4:7),X,t->w*(1.15f-0.35f*(float)Math.sin(Math.PI*t)),t->w*(1.15f-0.35f*(float)Math.sin(Math.PI*t)),6,slot,(t,ab,k)->{ ab[0]=ul; ab[1]=ft; k[0]=smooth(0.8f,1,t); },true);
			float[][] toe={{-0.42f,1,0.105f},{0,1,0.125f},{0.42f,1,0.105f},{0,-1,0.065f}};
			for(float[] a:toe){
				float[] d=Figure3D.unit(v(a[0],0,a[1])),e=Figure3D.add(v(f0[0],0.012f*L,f0[2]),d,a[2]*L);
				float[][] p=line(new float[][]{f0,Figure3D.add(v(f0[0],0.022f*L,f0[2]),d,a[2]*L*0.5f),e},low?3:6);
				tube(p,X,t->w*(0.92f-0.35f*t),t->w*(0.80f-0.35f*t),6,slot,one(ft),true);
				tube(line(new float[][]{e,Figure3D.add(Figure3D.add(e,d,0.018f*L),v(0,1,0),0.004f*L),v(e[0]+d[0]*0.034f*L,0.001f*L,e[2]+d[2]*0.034f*L)},low?3:4),X,t->w*0.50f*(1-0.9f*t),t->w*0.50f*(1-0.9f*t),5,claw,one(ft),false);
			}
		}
	}

	private Presets3D.Made finish(){
		float[][] fold={folded(0),folded(1)};
		body.restTurns=new float[rig.size()][];
		Map<String,Figure3D.Motion> motions=new LinkedHashMap<>();
		for(int s=0;s<2;s++)body.restTurns[rig.of(Figure3D.SIDES[s]+"Wing")]=Figure3D.turn(fold[s]);
		java.util.function.Consumer<Figure3D.Pose> rest=p->{ for(int s=0;s<2;s++)p.set(Figure3D.SIDES[s]+"Wing",fold[s][0],fold[s][1],fold[s][2]); };
		motions.put("idle",(t,p)->{
			rest.accept(p);
			p.set("neck",0,25*Figure3D.sin(t*0.5f),0); p.set("head",8*Math.max(0,Figure3D.sin(t*2)),15*Figure3D.sin(t*0.5f+0.2f),0);
			p.set("tail",6*Figure3D.sin(t*2),0,0);
		});
		motions.put("walk",(t,p)->{
			rest.accept(p);
			for(int s=0;s<2;s++){ String S=Figure3D.SIDES[s]; float a=-30*Figure3D.sin(t+s*0.5f); p.set(S+"UpperLeg",a,0,0); p.set(S+"Foot",-a+20*Math.max(0,Figure3D.cos(t+s*0.5f)),0,0); }
			p.set("neck",-12*Figure3D.sin(t*2),0,0); p.set("head",12*Figure3D.sin(t*2),0,0);
			p.hips[1]=-0.02f*L*Math.abs(Figure3D.sin(t));
		});
		Figure3D.Motion flap=(t,p)->{
			for(int s=0;s<2;s++){ String S=Figure3D.SIDES[s]; float sg=s==0?1:-1; p.set(S+"Wing",-8*Figure3D.cos(t*2),0,sg*(8+48*Figure3D.sin(t*2))); p.set(S+"WingTip",0,sg*14*Math.max(0,Figure3D.cos(t*2)),sg*28*Figure3D.sin(t*2-0.14f)); }
		};
		motions.put("fly",(t,p)->{
			flap.pose(t,p);
			for(String S:Figure3D.SIDES){ p.set(S+"UpperLeg",70,0,0); p.set(S+"Foot",40,0,0); }
			p.set("neck",-15,0,0); p.set("head",15,0,0);
			p.hips[1]=0.05f*L*Figure3D.sin(t*2+0.25f);
		});
		motions.put("flap",(t,p)->{ flap.pose(t,p); p.set("hips",-15,0,0); p.set("neck",-15,0,0); p.set("tail",15,0,0); });
		Presets3D.Made made=Figure3D.finish(body,motions,new float[]{3,0.6f,0.5f,0.6f},new boolean[]{true,true,true,true});
		made.flat=low;
		made.paces=new LinkedHashMap<>();
		made.paces.put("walk",2*legH*0.5f/0.6f);
		return made;
	}
}
