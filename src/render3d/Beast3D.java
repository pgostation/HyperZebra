import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The four-legged animals of version 2 (3D-MODELER-SPEC-ja.md §19): Animals3D's parameters, bone names and motions with a body
 * carved as one smooth surface (Sculpt3D) - ribs, a tucked or hanging belly, shoulders, thighs, a head with its own muzzle,
 * cheeks and jaw - and what makes each animal itself: a horse's mane and long face, a cow's broad wet muzzle and udder, a
 * sheep's wool, a pig's snout, a rabbit's haunches, a deer's antlers. The markings are painted on the surface itself along
 * smooth lines. The body faces +Z and stands on y = 0.
 */
final class Beast3D extends Carved3D {

	static Presets3D.Made make(Recipe3D r){ return new Beast3D(r).made(); }

	private final Recipe3D r;
	/** what it is: dog (also the general four-legged animal), cat, horse, cow, deer, sheep, pig, rabbit, bear */
	private final String is;
	private final float S,BL,legLen,ry,rx,cyB,hr,m,zb,zf,shin,pitch;
	private final Sculpt3D.Blob f=new Sculpt3D.Blob();
	private Sculpt3D.Field skin;
	private final float[] head;
	private final float[][] tail;
	private final int fur,second,hips,spine,chest,neck,hd;
	private final boolean hooves;

	private boolean is(String... n){ for(String x:n)if(x.equals(is))return true; return false; }
	/** a number for this animal: the first for any, then name, number … */
	private float by(float any,Object... o){ for(int i=0;i<o.length;i+=2)if(o[i].equals(is))return ((Number)o[i+1]).floatValue(); return any; }

	private Beast3D(Recipe3D r){
		super(r.text("style").equals("lowpoly"));
		this.r=r;
		String id=r.kind.id.substring(r.kind.id.indexOf('/')+1);
		is=id.equals("quadruped")?"dog":id;
		S=r.number("size"); BL=S*r.number("length"); legLen=S*r.number("legs");
		ry=(S-legLen)/1.5f; rx=ry*r.number("girth"); cyB=legLen+0.5f*ry;
		hr=S*r.number("head")*0.42f;
		m=(0.3f+2.2f*r.number("snout"))*by(1,"dog",0.82f);
		zb=-BL*0.34f; zf=BL*0.33f;
		hooves=r.text("feet").equals("hooves");
		shin=S*by(0.040f,"cat",0.046f,"horse",0.030f,"cow",0.040f,"deer",0.024f,"sheep",0.036f,"pig",0.052f,"rabbit",0.052f,"bear",0.082f)*(0.7f+0.3f*r.number("girth")/0.85f);
		pitch=by(14,"cat",6,"horse",48,"cow",38,"deer",32,"sheep",36,"pig",24,"rabbit",22,"bear",16);
		// ---- the skeleton: version 1's, the neck, the head and the tail as this animal carries them
		rig.bone("hips",null,0,cyB,zb); rig.bone("spine","hips",0,cyB,0); rig.bone("chest","spine",0,cyB,zf);
		float[] neck0=v(0,cyB+by(0.40f,"pig",0.2f,"bear",0.3f,"horse",0.35f)*ry,BL*0.42f);
		float ang=by(46,"cat",42,"horse",47,"cow",24,"deer",60,"sheep",42,"pig",6,"rabbit",44,"bear",14);
		float len=S*(0.08f+0.55f*r.number("neck"))*by(1,"dog",0.80f,"cat",0.80f,"cow",1.05f)+hr*by(0.25f,"pig",0.75f,"bear",0.6f,"cow",0.35f);
		float[] dir=v(0,(float)Math.sin(Math.toRadians(ang)),(float)Math.cos(Math.toRadians(ang)));
		head=Figure3D.add(neck0,dir,len);
		rig.bone("neck","chest",neck0[0],neck0[1],neck0[2]); rig.bone("head","neck",head[0],head[1],head[2]);
		tail=tailLine(S*r.number("tail"));
		rig.bone("tail1","hips",tail[0][0],tail[0][1],tail[0][2]); rig.bone("tail2","tail1",tail[1][0],tail[1][1],tail[1][2]); rig.bone("tail3","tail2",tail[2][0],tail[2][1],tail[2][2]);
		float legX=rx*by(0.58f,"rabbit",0.52f,"dog",0.60f);
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s]; float x=(s==0?1:-1)*legX;
			rig.bone(L+"FrontUpperLeg","chest",x,cyB,zf);
			rig.bone(L+"FrontLowerLeg",L+"FrontUpperLeg",x,legLen*0.6f,zf-0.03f*S);
			rig.bone(L+"FrontFoot",L+"FrontLowerLeg",x,legLen*0.12f,zf);
			rig.bone(L+"BackUpperLeg","hips",x,cyB,zb);
			rig.bone(L+"BackLowerLeg",L+"BackUpperLeg",x,legLen*0.6f,zb+0.06f*S);
			rig.bone(L+"BackFoot",L+"BackLowerLeg",x,legLen*0.25f,zb-0.07f*S);
		}
		hips=rig.of("hips"); spine=rig.of("spine"); chest=rig.of("chest"); neck=rig.of("neck"); hd=rig.of("head");
		fur=r.colour("fur"); second=r.colour("second");
		begin(Human3D.look("fur",fur));
	}

	/** a place of the head: units of its size, from the head's bone, along its own axes (z: the nose) */
	private float[] h(float x,float y,float z){
		float c=(float)Math.cos(Math.toRadians(pitch)),s=(float)Math.sin(Math.toRadians(pitch));
		return v(head[0]+x*hr,head[1]+(y*c-z*s)*hr,head[2]+(y*s+z*c)*hr);
	}
	/** a direction of the head */
	private float[] hv(float x,float y,float z){ float[] a=h(x,y,z); return Figure3D.unit(Figure3D.sub(a,head)); }
	private float[] headTurn(){ return Math3D.quatAxisAngle(1,0,0,pitch); }

	/** The tail's line: its root, two joints and its end */
	private float[][] tailLine(float len){
		float[] t0=v(0,cyB+by(0.42f,"horse",0.50f,"cow",0.55f,"pig",0.35f,"rabbit",0.0f,"bear",0.30f,"cat",0.42f,"deer",0.45f)*ry,-BL*by(0.485f,"horse",0.495f,"cow",0.50f,"rabbit",0.52f,"sheep",0.50f));
		float[][] ways;
		switch(is){
			case "horse": case "cow": ways=new float[][]{{0,-0.55f,-0.85f},{0,-1,-0.22f},{0,-1,-0.02f}}; break;
			case "cat": ways=new float[][]{{0,-0.05f,-1},{0,0.65f,-0.80f},{0,1,-0.45f}}; break;
			case "sheep": case "bear": ways=new float[][]{{0,-0.8f,-0.7f},{0,-1,-0.3f},{0,-1,-0.1f}}; break;
			case "deer": case "rabbit": ways=new float[][]{{0,0.5f,-1},{0,0.6f,-0.9f},{0,0.7f,-0.7f}}; break;
			default: ways=new float[][]{{0,0.45f,-1},{0,0.85f,-0.8f},{0,1,-0.35f}};
		}
		float[][] out=new float[4][]; out[0]=t0;
		for(int i=0;i<3;i++)out[i+1]=Figure3D.add(out[i],Figure3D.unit(ways[i]),len/3);
		return out;
	}

	// ================================================================== the body's shape

	private Sculpt3D.Blob barrel(float[] a,float[] c,float ra,float rb,float w,float d,float end,float k,int bone){ return f.add(new Sculpt3D.Limb(a,c,ra,rb,X,w,d,end,k,bone,false)); }

	private void trunk(){
		float tuck=by(0.55f,"cat",0.25f,"horse",0.28f,"cow",-0.12f,"deer",0.45f,"sheep",0.0f,"pig",-0.05f,"rabbit",0.0f,"bear",0.10f);
		float k=0.30f*ry,narrow=by(0.94f,"horse",0.98f,"cow",1.0f,"pig",1.0f,"dog",0.90f);
		// stations from the breast to the rump: along the body, how high its middle is, how big its section is
		float t=tuck,w=Math.max(0,tuck);
		float[][] at=is("rabbit")?new float[][]{{0.38f,-0.16f,0.52f},{0.30f,-0.14f,0.68f},{0.16f,-0.08f,0.84f},{0.02f,0.0f,0.96f},{-0.14f,0.06f,1.05f},{-0.27f,0.05f,1.05f},{-0.37f,0.0f,0.94f},{-0.44f,-0.07f,0.72f}}
			:new float[][]{{0.40f,-0.02f,0.74f},{0.31f,0.01f,0.93f},{0.17f,0.02f,1.0f},{0.03f,0.03f+0.02f*t,1-0.02f*w},{-0.10f,0.05f+0.11f*t,1-0.11f*t},{-0.22f,0.08f+0.17f*t,1-0.20f*t},{-0.33f,0.12f+0.10f*t,0.94f-0.10f*w},{-0.40f,0.13f+0.05f*t,0.83f-0.06f*w},{-0.45f,0.12f,0.60f}};
		for(int i=0;i+1<at.length;i++){
			float[] p=at[i],q=at[i+1]; float mid=(p[0]+q[0])/2;
			barrel(v(0,cyB+p[1]*ry,p[0]*BL),v(0,cyB+q[1]*ry,q[0]*BL),p[2],q[2],rx*narrow,ry*0.97f,0.07f*BL,0,mid>0.14f?chest:mid>-0.14f?spine:hips);
		}
		if(is("horse","cow","deer"))f.lump(v(0,cyB+0.70f*ry,0.27f*BL),rx*0.35f,ry*0.36f,0.15f*BL,k,chest); // the withers
		if(is("bear"))f.lump(v(0,cyB+0.72f*ry,0.24f*BL),rx*0.60f,ry*0.42f,0.17f*BL,0.4f*ry,chest); // the hump
		if(is("cow")){
			for(int s=-1;s<=1;s+=2)f.lump(v(s*rx*0.55f,cyB+0.62f*ry,-0.30f*BL),rx*0.28f,ry*0.24f,0.10f*BL,0.3f*ry,hips); // the hip bones
			f.lump(v(0,cyB-0.90f*ry,-0.23f*BL),rx*0.46f,ry*0.34f,0.10f*BL,0.10f*ry,hips); // the udder
			f.limb(v(0,cyB-0.55f*ry,0.44f*BL),h(0,-0.7f,-0.1f),0.16f*ry,0.10f*ry,v(1,0,0),0.6f,1.7f,0.3f*ry,neck); // the dewlap
		}
	}

	private void neckShape(){
		float[] n0=rig.place("neck");
		float nr=by(0.72f,"cat",0.62f,"horse",0.62f,"cow",0.66f,"deer",0.52f,"sheep",0.60f,"pig",0.86f,"rabbit",0.62f,"bear",0.86f)*ry;
		float hn=by(0.78f,"cat",0.74f,"horse",0.62f,"cow",0.70f,"deer",0.50f,"sheep",0.62f,"pig",0.88f,"rabbit",0.66f,"bear",1.02f)*hr;
		float flat=by(0.90f,"horse",0.62f,"cow",0.74f,"deer",0.76f,"pig",0.95f,"bear",0.98f);
		float[] to=h(0,-0.12f,by(-0.30f,"horse",0.0f,"cow",0.0f,"deer",-0.05f,"sheep",0.0f));
		float[] from=v(0,n0[1]-0.35f*ry,n0[2]-0.10f*BL),mid=Figure3D.add(Figure3D.lerp(n0,head,0.42f),v(0,-1,0),0.10f*ry);
		float mr=mix(nr,hn,0.62f);
		float g=Math.min(1.15f,0.55f+0.45f*rx/(ry*0.8f));
		f.limb(from,mid,nr,mr,X,flat*g,1,0.32f*ry,neck);
		f.limb(mid,to,mr,hn,X,flat,1,(is("rabbit","pig","bear")?0.35f:0.12f)*ry,neck);
	}

	private void legs(){
		float heavy=by(1,"horse",1.05f,"cow",0.95f,"deer",0.88f,"pig",1.08f,"bear",1.15f,"rabbit",1.0f,"cat",0.95f,"sheep",0.75f);
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s]; float sg=s==0?1:-1;
			// ---- the front leg: the shoulder's blade, the arm, the lower leg, the wrist
			int up=rig.of(L+"FrontUpperLeg"),lo=rig.of(L+"FrontLowerLeg"),ft=rig.of(L+"FrontFoot");
			float[] p0=rig.place(L+"FrontUpperLeg"),p1=rig.place(L+"FrontLowerLeg"),p2=rig.place(L+"FrontFoot");
			f.lump(v(p0[0]*1.05f,cyB+0.12f*ry,zf+0.01f*BL),v(0,1,0.25f),v(0,0,1),0.62f*ry*heavy,0.40f*ry*heavy,rx*0.42f,0.16f*ry,up);
			float a=Math.max(shin*1.45f,0.27f*ry*heavy);
			f.limb(v(p0[0],cyB-0.25f*ry,zf),p1,a,shin*by(1.28f,"horse",1.45f,"cow",1.35f,"bear",1.15f),v(0,0,1),1.12f,0.86f,0.14f*ry,up);
			f.limb(p1,p2,shin*by(1.18f,"horse",1.25f,"cow",1.2f,"deer",1.2f,"bear",1.05f),shin*0.98f,0.05f*ry,lo);
			f.lump(p1,shin*1.22f,shin*1.45f,shin*1.28f,0.5f*shin,lo);
			f.limb(p2,v(p2[0],shin*(hooves?1.6f:1.0f),p2[2]+0.01f*S),shin*0.98f,shin*(hooves?1.02f:1.08f),0.4f*shin,ft);
			if(hooves)f.lump(v(p2[0],Math.max(p2[1]*0.8f,shin*2.0f),p2[2]),shin*1.20f,shin*1.0f,shin*1.25f,0.6f*shin,ft); // the fetlock
			// ---- the hind leg: the thigh, the shank, the hock, the foot
			up=rig.of(L+"BackUpperLeg"); lo=rig.of(L+"BackLowerLeg"); ft=rig.of(L+"BackFoot");
			p0=rig.place(L+"BackUpperLeg"); p1=rig.place(L+"BackLowerLeg"); p2=rig.place(L+"BackFoot");
			float big=by(1,"rabbit",1.30f,"horse",1.08f,"pig",1.06f,"cat",1.05f);
			float[] th=Figure3D.lerp(p0,p1,0.40f),td=Figure3D.sub(p1,p0);
			f.lump(v(p0[0]*1.04f,mix(cyB,th[1],0.75f),th[2]-0.015f*S),td,v(0,0,1),0.66f*(p0[1]-p1[1])+0.10f*ry,0.50f*ry*heavy*big,rx*0.42f*big,0.16f*ry,up);
			f.limb(v(p0[0],th[1],th[2]),p1,0.30f*ry*heavy*big,Math.max(shin*1.55f,0.17f*ry*heavy),v(0,0,1),1.12f,0.86f,0.12f*ry,up);
			f.limb(p1,p2,Math.max(shin*1.50f,0.17f*ry*heavy),shin*1.06f,v(0,0,1),1.12f,0.9f,0.06f*ry,lo);
			f.lump(Figure3D.add(p2,v(0,0.2f,-1),shin*0.22f),shin*1.05f,shin*1.35f,shin*1.22f,0.5f*shin,ft); // the hock's point
			float gz=p2[2]+0.02f*S;
			f.limb(p2,v(p2[0],shin*(hooves?1.6f:1.0f),gz),shin*1.05f,shin*(hooves?1.02f:1.08f),0.5f*shin,ft);
			if(hooves)f.lump(v(p2[0],shin*2.2f,gz-0.002f*S),shin*1.20f,shin*1.0f,shin*1.25f,0.6f*shin,ft);
			if(!hooves){
				float q=shin*by(1.20f,"cat",1.15f,"bear",1.18f,"rabbit",1.05f);
				f.lump(v(p2[0],q*0.62f,gz+shin*(is("rabbit")?1.3f:0.55f)),q*1.02f,q*0.66f,q*(is("rabbit")?2.3f:1.35f),0.5f*shin,ft);
				float[] w=rig.place(L+"FrontFoot");
				f.lump(v(w[0],q*0.62f,w[2]+0.01f*S+shin*0.45f),q*1.05f,q*0.66f,q*1.30f,0.5f*shin,rig.of(L+"FrontFoot"));
			}
		}
	}

	private void tailShape(){
		float len=S*r.number("tail");
		if(len<=0.01f||is("horse","cow","pig","rabbit","dog","cat"))return;
		float tr=Math.max(0.006f,ry*0.25f*r.number("tailthick"))*by(1.55f,"cat",1.45f,"deer",1.7f,"sheep",1.6f,"bear",1.2f);
		float[][] p=line(tail,10);
		int[] bones={rig.of("tail1"),rig.of("tail2"),rig.of("tail3")};
		for(int i=0;i<9;i++){
			float t0=i/9f,t1=(i+1)/9f;
			f.limb(i==0?Figure3D.add(p[0],v(0,0,1),0.05f*BL):p[i],p[i+1],tr*thick(t0),tr*thick(t1),X,is("deer","sheep")?1.3f:1,is("deer","sheep")?0.8f:1,i==0?0.10f*ry:0,bones[i/3]);
		}
	}
	private float thick(float t){ return is("cat")?(1.15f-0.35f*t)*(t>0.97f?0.55f:1):(is("dog")?(float)(0.75f+0.55f*Math.sin(Math.PI*Math.min(1,t*1.05f))):1)*(1-0.75f*(float)Math.pow(smooth(0.60f,1,t),1.5)); }

	/** The head, in its own units; the muzzle's length is m */
	private void headShape(){
		switch(is){
			case "cat":
				hl(0,0.06f,-0.02f,1.0f,0.88f,0.95f,0.0f);
				both(0.50f,-0.22f,0.26f,0.46f,0.44f,0.46f,0.25f);
				hb(0,0.12f,0.62f,0,-0.12f,0.42f+m,0.30f,0.17f,1,1,0.25f);
				both(0.17f,-0.30f,0.34f+m,0.25f,0.20f,0.24f,0.10f);
				hl(0,-0.50f,0.24f+m,0.22f,0.15f,0.20f,0.16f);
				both(0.38f,0.36f,0.62f,0.28f,0.16f,0.20f,0.15f);
				break;
			case "horse":
				hl(0,0.08f,-0.02f,0.56f,0.60f,0.62f,0);
				hb(0,0.0f,0.20f,0,0.0f,0.20f+m,0.54f,0.31f,0.84f,1.08f,0.20f);
				both(0.24f,-0.40f,0.22f,0.24f,0.50f,0.54f,0.20f);
				hb(0,-0.42f,0.45f,0,-0.30f,0.18f+m,0.24f,0.18f,1,1,0.18f);
				hl(0,-0.06f,0.30f+m,0.36f,0.33f,0.30f,0.20f);
				hl(0,-0.30f,0.25f+m,0.24f,0.17f,0.22f,0.12f);
				both(0.40f,0.20f,0.36f,0.16f,0.13f,0.24f,0.14f);
				both(0.24f,0.04f,0.42f+m,0.12f,0.14f,0.15f,0.10f);
				break;
			case "cow":
				hl(0,0.10f,-0.04f,0.68f,0.62f,0.58f,0);
				hb(0,0.02f,0.25f,0,-0.04f,0.15f+m,0.58f,0.44f,1.0f,0.98f,0.22f);
				both(0.34f,-0.34f,0.25f,0.28f,0.40f,0.50f,0.22f);
				hb(0,-0.42f,0.45f,0,-0.34f,0.15f+m,0.28f,0.26f,1.1f,0.9f,0.18f);
				hl(0,-0.08f,0.34f+m,0.52f,0.36f,0.28f,0.18f);
				hl(0,-0.40f,0.26f+m,0.36f,0.18f,0.24f,0.12f);
				both(0.50f,0.24f,0.36f,0.17f,0.14f,0.24f,0.15f);
				break;
			case "deer":
				hl(0,0.06f,-0.02f,0.58f,0.56f,0.66f,0);
				hb(0,-0.02f,0.30f,0,-0.10f,0.32f+m,0.48f,0.215f,0.92f,1,0.22f);
				both(0.28f,-0.28f,0.18f,0.26f,0.34f,0.46f,0.2f);
				hb(0,-0.36f,0.35f,0,-0.24f,0.22f+m,0.22f,0.14f,1,1,0.15f);
				hl(0,-0.10f,0.36f+m,0.24f,0.21f,0.20f,0.12f);
				both(0.40f,0.18f,0.38f,0.17f,0.13f,0.22f,0.13f);
				break;
			case "sheep":
				hl(0,0.06f,-0.02f,0.62f,0.60f,0.62f,0);
				hb(0,0.06f,0.28f,0,-0.04f,0.30f+m,0.50f,0.29f,0.95f,1.08f,0.22f);
				both(0.30f,-0.32f,0.22f,0.26f,0.36f,0.44f,0.2f);
				hb(0,-0.38f,0.38f,0,-0.26f,0.24f+m,0.24f,0.18f,1,1,0.15f);
				hl(0,-0.10f,0.38f+m,0.29f,0.25f,0.20f,0.14f);
				both(0.42f,0.18f,0.38f,0.15f,0.12f,0.20f,0.12f);
				break;
			case "pig":
				hl(0,0.10f,-0.10f,0.88f,0.84f,0.86f,0);
				hb(0,-0.02f,0.30f,0,-0.06f,0.42f+m,0.68f,0.37f,1,0.98f,0.28f);
				both(0.48f,-0.42f,0.05f,0.46f,0.46f,0.52f,0.25f);
				hb(0,-0.48f,0.35f,0,-0.42f,0.20f+m,0.32f,0.19f,1.1f,0.9f,0.2f);
				hb(0,-0.06f,0.40f+m,0,-0.07f,0.52f+m,0.38f,0.44f,1.08f,0.92f,0.06f);
				both(0.42f,0.26f,0.42f,0.24f,0.14f,0.22f,0.15f);
				break;
			case "rabbit":
				hl(0,0.10f,-0.04f,0.76f,0.80f,0.88f,0);
				hb(0,0.0f,0.42f,0,-0.20f,0.42f+m,0.56f,0.30f,0.95f,1,0.25f);
				both(0.36f,-0.24f,0.36f,0.40f,0.40f,0.44f,0.22f);
				both(0.15f,-0.28f,0.40f+m,0.21f,0.18f,0.21f,0.10f);
				hl(0,-0.48f,0.28f+m,0.20f,0.14f,0.20f,0.14f);
				break;
			case "bear":
				hl(0,0.12f,-0.02f,1.0f,0.90f,0.95f,0);
				both(0.62f,-0.14f,-0.05f,0.50f,0.62f,0.55f,0.25f);
				hb(0,-0.14f,0.55f,0,-0.20f,0.34f+m,0.52f,0.32f,1,0.92f,0.22f);
				hb(0,-0.52f,0.30f,0,-0.46f,0.22f+m,0.32f,0.20f,1.05f,0.9f,0.18f);
				both(0.36f,0.36f,0.66f,0.26f,0.16f,0.20f,0.16f);
				break;
			default: // a dog
				hl(0,0.12f,0,0.86f,0.80f,0.96f,0);
				both(0.46f,-0.18f,0.24f,0.40f,0.44f,0.50f,0.25f);
				hb(0,-0.10f,0.50f,0,-0.15f,0.30f+m,0.52f,0.36f,0.98f,0.92f,0.16f);
				hb(0,-0.48f,0.30f,0,-0.44f,0.14f+m,0.32f,0.22f,1,0.95f,0.15f);
				both(0.15f,-0.25f,0.24f+m,0.23f,0.22f,0.30f,0.10f); // the lips
				both(0.33f,0.33f,0.62f,0.28f,0.17f,0.22f,0.16f); // the brows
		}
		for(int s=-1;s<=1;s+=2){ // (the eyes' hollows)
			float[] e=eyeAt(s,f);
			float q=eyeSize()*hr;
			f.hollow(Figure3D.add(e,eyeWay(s),q*0.55f),q*1.15f,q*0.95f,q*1.15f,q*0.9f);
		}
	}
	/** a lump of the head */
	private void hl(float x,float y,float z,float rx,float ry,float rz,float k){ f.lump(h(x,y,z),hv(0,0,1),X,rz*hr,rx*hr,ry*hr,k==0?0.25f*hr:k*hr,hd); }
	private void both(float x,float y,float z,float rx,float ry,float rz,float k){ hl(x,y,z,rx,ry,rz,k); hl(-x,y,z,rx,ry,rz,k); }
	private void hb(float x,float y,float z,float x1,float y1,float z1,float ra,float rb,float su,float sv,float k){ f.limb(h(x,y,z),h(x1,y1,z1),ra*hr,rb*hr,X,su,sv,k*hr,hd); }

	private float eyeSize(){ return by(0.195f,"cat",0.245f,"horse",0.150f,"cow",0.150f,"deer",0.175f,"sheep",0.130f,"pig",0.110f,"rabbit",0.215f,"bear",0.110f); }
	private float[] eyeWay(int s){
		float yaw=by(33,"cat",27,"horse",74,"cow",66,"deer",70,"sheep",66,"pig",50,"rabbit",74,"bear",27);
		double a=Math.toRadians(yaw);
		return hv(s*(float)Math.sin(a),0.10f,(float)Math.cos(a));
	}
	/** where an eye lies on the head: from its middle out */
	private float[] eyeAt(int s,Sculpt3D.Field g){
		float y=by(0.20f,"cat",0.12f,"horse",0.14f,"cow",0.16f,"deer",0.14f,"sheep",0.16f,"pig",0.20f,"rabbit",0.18f,"bear",0.20f),z=by(0.22f,"cat",0.20f,"horse",0.34f,"cow",0.36f,"deer",0.36f,"sheep",0.36f,"pig",0.38f,"rabbit",0.22f,"bear",0.25f);
		float x=by(0.14f,"cat",0.20f,"horse",0,"cow",0,"deer",0,"sheep",0,"pig",0.1f,"rabbit",0,"bear",0.15f);
		return on(g,h(s*x,y,z),eyeWay(s));
	}
	/** the surface seen from a place inside along a way */
	private float[] on(Sculpt3D.Field g,float[] c,float[] d){ float t=Sculpt3D.ray(g,c,d[0],d[1],d[2],3f*hr); return Figure3D.add(c,d,t); }

	// ================================================================== the coat

	/** noise from numbers at the corners of cells, -1 … 1 */
	private float noise(float x,float y,float z){
		int i=(int)Math.floor(x),j=(int)Math.floor(y),k=(int)Math.floor(z);
		float a=x-i,c=y-j,e=z-k; a=a*a*(3-2*a); c=c*c*(3-2*c); e=e*e*(3-2*e);
		float o=0;
		for(int q=0;q<8;q++)o+=hash(i+(q&1),j+(q>>1&1),k+(q>>2))*((q&1)==0?1-a:a)*((q>>1&1)==0?1-c:c)*((q>>2)==0?1-e:e);
		return o;
	}
	private float hash(int x,int y,int z){
		int n=x*374761393+y*668265263+z*1440662683+(int)(r.seed*1274126177L);
		n=(n^n>>>13)*1274126177; n^=n>>>16;
		return (n&0xFFFF)/32767.5f-1;
	}
	/** how near the nearest of scattered middles is (units of cells) */
	private float cells(float x,float y,float z){
		int i=(int)Math.floor(x),j=(int)Math.floor(y),k=(int)Math.floor(z);
		float best=9;
		for(int a=-1;a<=1;a++)for(int c=-1;c<=1;c++)for(int e=-1;e<=1;e++){
			float px=i+a+0.5f+0.38f*hash(i+a,j+c,k+e)-x,py=j+c+0.5f+0.38f*hash(i+a+57,j+c,k+e)-y,pz=k+e+0.5f+0.38f*hash(i+a,j+c+91,k+e)-z;
			best=Math.min(best,px*px+py*py+pz*pz);
		}
		return (float)Math.sqrt(best);
	}
	/** the head's own axes of a place (its units) */
	private float[] local(float x,float y,float z){
		float c=(float)Math.cos(Math.toRadians(pitch)),s=(float)Math.sin(Math.toRadians(pitch)),dy=(y-head[1])/hr,dz=(z-head[2])/hr;
		return v((x-head[0])/hr,dy*c+dz*s,dz*c-dy*s);
	}
	private boolean onHead(float[] q){ return q[2]>-1.1f&&q[2]<m+1.2f&&q[1]>-1.1f&&q[1]<1.3f&&Math.abs(q[0])<1.3f; }

	/** above 0 where a sheep's wool grows, in lengths of its body */
	private float wool(float x,float y,float z){
		float[] q=local(x,y,z);
		float face=Math.max(-0.35f-q[2]+0.0f*q[1],Math.min(q[1]-0.22f-0.55f*q[2],0.42f-q[2]))*hr; // (behind the ears, a cap on the brow)
		face=Math.max(face,(dist(q[0],q[1]+0.12f)-0.98f)*hr);
		return Math.min(face,y-(cyB-0.98f*ry)-0.0f*S);
	}

	private void paint(Sculpt3D.Surface s,int two,int more,String pattern,boolean headPart){
		if(is("sheep"))s.paint((x,y,z)->-wool(x,y,z),two);
		else if(pattern.equals("belly"))s.paint((x,y,z)->belly(x,y,z),two);
		else if(pattern.equals("patches"))s.paint((x,y,z)->{
			float u=1.15f/ry,n=noise(x*u+3,y*u,z*u+7)+0.35f*noise(x*u*2.3f,y*u*2.3f+5,z*u*2.3f);
			float limit=0.12f+Math.max(0,(legLen*0.75f-y)/legLen)*2; // (the legs stay plain)
			float[] q=local(x,y,z);
			if(onHead(q)){ float blaze=0.75f*(1-smooth(0.10f,0.26f,Math.abs(q[0])))*smooth(-0.1f,0.4f,q[1]+0.3f); n=mix(n,(q[1]>-0.35f?0.7f:-0.5f)-blaze*2,smooth(-0.5f,0.0f,q[2]))-smooth(0.4f+m*0.55f,0.5f+m*0.7f,q[2])*2; }
			return (n-limit)/u*0.6f;
		},two);
		else if(pattern.equals("spots"))s.paint((x,y,z)->{
			float u=2.4f/ry; float[] q=local(x,y,z);
			float d=0.34f-cells(x*u,y*u,z*u);
			d=Math.min(d,(y-(legLen+0.05f*ry))/ry*2);
			if(onHead(q)&&q[2]>0.1f)d=-0.3f;
			return d/u;
		},two);
		else if(is("horse"))s.paint((x,y,z)->Math.min(legLen*0.42f+0.03f*S*(float)Math.sin(z*40/S)-y,0.3f*S),two); // (a bay's dark legs)
		if(is("cow"))s.paint((x,y,z)->{ float[] q=local(x,y,z); float nose=onHead(q)?(q[2]-(0.24f+m)-0.10f*q[1])*hr:-1,ud=headPart?-1:0.36f*ry-(float)Math.hypot(Math.hypot(x*0.75f,(z+0.23f*BL)*0.9f*ry/(0.12f*BL)*0.36f),y-(cyB-1.13f*ry)); return Math.max(nose,Math.min(ud,cyB-0.90f*ry-y+0.02f*S)); },more);
		if(is("bear"))s.paint((x,y,z)->{ float[] q=local(x,y,z); return onHead(q)?(q[2]-0.72f-0.35f*q[1]-0.3f*Math.abs(q[0]))*hr:-1; },more);
		if(is("pig"))s.paint((x,y,z)->{ float[] q=local(x,y,z); return onHead(q)?(q[2]-(0.44f+m))*hr:-1; },more);
		if(is("horse"))s.paint((x,y,z)->{ float[] q=local(x,y,z); return onHead(q)?(q[2]-(0.10f+m)-0.15f*q[1])*hr:-1; },more);
	}
	/** the light underside: below a line along the body, the breast and throat, the muzzle's sides, the feet, the tail */
	private float belly(float x,float y,float z){
		float[] q=local(x,y,z);
		if(onHead(q)&&(q[2]>0.15f||is("cat")&&q[2]>0)){
			float w=q[2]>0.4f?0.05f:-0.05f;
			float side=-0.02f-q[1]-0.30f*Math.max(0,0.8f-q[2])+w;
			if(is("cat"))side=Math.max(side-0.10f,(q[2]-0.70f)*0.7f-Math.abs(q[0])*0.5f);
			return side*hr;
		}
		float line=cyB-0.40f*ry;
		// (up the breast and the throat toward the jaw)
		float up=smooth(0.30f*BL,0.48f*BL,z);
		line=mix(line,Math.min(cyB+0.35f*ry,cyB+0.1f*ry),up);
		float g=line-y+0.05f*ry*(float)Math.sin(z*9/ry);
		if(y>cyB+0.1f*ry&&z>0.36f*BL){ // the throat: the front of the neck
			float[] n0=rig.place("neck"); float t=Math.max(0,Math.min(1,(y-n0[1])/Math.max(0.01f,head[1]-n0[1])));
			float zn=mix(n0[2],head[2],t);
			g=(z-zn)-0.55f*mix(0.60f*ry,0.75f*hr,t)-Math.abs(x)*0.5f;
		}
		{ // the legs keep the coat's colour outside, light within; and the feet
			float sx=Math.abs(x),lx=Math.abs(rig.place("leftFrontFoot")[0]),in=lx-shin*(is("deer")?0.8f:0.45f)-sx;
			float near=Math.max(1-smooth(0.10f*BL,0.17f*BL,Math.abs(z-zf)),1-smooth(0.13f*BL,0.21f*BL,Math.abs(z-zb)));
			if(z>zf)near=Math.max(near*0.0f+1-smooth(0.05f*BL,0.10f*BL,z-zf),0);
			if(y<legLen*0.60f)near=1;
			g=Math.min(g,mix(0.5f*ry,in,near));
			g=Math.max(g,(is("deer","rabbit")?-0.1f:0.17f)*legLen-y);
		}
		if(is("deer")&&z<-0.40f*BL&&y>cyB-0.3f*ry)g=(-z-0.462f*BL)-0.10f*ry; // the white rump
		return g;
	}

	// ================================================================== nets

	private static float dist(float a,float c){ return (float)Math.hypot(a,c); }
	/** above 0 inside the lower part of a leg */
	private float inLeg(float x,float y,float z){
		float best=-1;
		for(String L:LEGS){
			float[] a=rig.place(L+"LowerLeg"),c=rig.place(L+"Foot");
			float t=Math.max(-0.2f,Math.min(1,(a[1]-y)/(a[1]-c[1])));
			float px=mix(a[0],c[0],t),pz=mix(a[2],c[2],t)+(y<c[1]?0.02f*S:0);
			best=Math.max(best,shin*(is("rabbit")?3.6f:2.7f)-dist(x-px,z-pz));
		}
		return Math.min(best,legLen*0.54f-y);
	}
	private static final String[] LEGS={"leftFront","rightFront","leftBack","rightBack"};

	private void add(Sculpt3D.Surface a,int[] slots){
		int first=body.mark();
		int[] bones=new int[4]; float[] weights=new float[4];
		for(int i=0;i<a.vc;i++){
			float x=a.p[i*3],y=a.p[i*3+1],z=a.p[i*3+2];
			int q=b.vertex(x,y,z,a.n[i*3],a.n[i*3+1],a.n[i*3+2],(float)(Math.atan2(x,y-cyB)/(Math.PI*2))+0.5f,z/BL+0.5f);
			Sculpt3D.weigh(f,x,y,z,y<legLen*0.62f?0.5f*shin:0.10f*ry,bones,weights);
			body.set(q,bones,weights);
		}
		for(int t=0;t<a.tc;t++){ b.slot=slots[a.slot[t]]; b.triangle(first+a.tri[t*3],first+a.tri[t*3+1],first+a.tri[t*3+2]); }
		b.slot=0;
	}

	private Presets3D.Made made(){
		trunk(); neckShape(); legs(); tailShape(); headShape();
		// the coat's own relief
		float u=is("sheep")?3.6f/ry:0;
		skin=!is("sheep")?(is("bear")?(x,y,z)->{ float d=f.at(x,y,z); return Math.abs(d)>0.2f*ry?d:d-0.016f*ry*noise(x*7/ry,y*4/ry,z*7/ry)*smooth(legLen*0.2f,legLen*0.6f,y); }:f)
			:(x,y,z)->{
				float d=f.at(x,y,z);
				if(Math.abs(d)>0.5f*ry)return d;
				float w=smooth(-0.04f*ry,0.10f*ry,wool(x,y,z));
				return w<=0?d:d-w*(0.03f*ry+0.17f*ry*Math.max(0,1-1.15f*cells(x*u,y*u,z*u)));
			};
		String pattern=r.text("pattern");
		int two=body.slot(Human3D.look("fur",second)),
			more=body.slot(is("cow")?Human3D.look("skin",0xE0A49A):is("pig")?Human3D.look("skin",second):is("horse")?Human3D.look("fur",Sculpt3D.blend(fur,second,0.6f)):Human3D.look("fur",Sculpt3D.blend(fur,0xD8B48C,0.45f)));
		int[] slots={0,two,more};
		// ---- three nets on one surface: the body, the head and the lower legs finer
		float cell=0.041f*S*(low?2.0f:1),fine=0.165f*hr*(low?1.9f:1),leg=Math.max(0.020f*S,shin*0.62f)*(low?1.6f:1);
		float cx=1.35f*rx+0.03f*S,top=Math.max(Math.max(S+0.25f*ry,head[1]+1.6f*hr),tail[3][1]+0.1f*S),back=Math.min(-0.62f*BL,Math.min(tail[2][2],tail[3][2])-0.12f*S),front=head[2]+(m+1.5f)*hr;
		float cut=by(-0.45f,"horse",-0.35f,"cow",-0.40f,"deer",-0.4f,"sheep",-0.55f,"pig",-0.4f,"rabbit",-0.5f);
		Sculpt3D.Field ahead=(x,y,z)->{ float[] q=local(x,y,z); return Math.min(q[2]-cut,1.6f-dist(q[0],q[1]))*hr; };
		Sculpt3D.Surface s=Sculpt3D.net(skin,v(-cx,legLen*0.30f,back),v(cx,top,front),cell).even(low?1:2);
		float over=0.35f*cell;
		s.drop((x,y,z)->ahead.at(x,y,z)-over);
		s.drop((x,y,z)->inLeg(x,y,z)-over*0.6f);
		paint(s,1,2,pattern,false);
		s.tidy().normals(cell*(is("sheep")?0.5f:0.6f));
		add(s,slots);
		s=Sculpt3D.net(skin,v(-1.7f*hr,head[1]-(m+1.5f)*hr,head[2]-1.9f*hr),v(1.7f*hr,head[1]+1.7f*hr,front),fine).even(2);
		s.drop((x,y,z)->-ahead.at(x,y,z));
		paint(s,1,2,pattern,true);
		s.tidy().normals(fine*0.6f);
		add(s,slots);
		for(int q=0;q<2;q++){
			String fb=q==0?"Front":"Back";
			float[] p=rig.place("left"+fb+"LowerLeg");
			float w=shin*(is("rabbit")?4.2f:3.2f);
			for(int g=0;g<2;g++){
				float x0=g==0?p[0]:-p[0];
				s=Sculpt3D.net(skin,v(x0-w,-0.02f*S,p[2]-w-(q==1?0.14f*S:0.02f*S)),v(x0+w,legLen*0.62f,p[2]+w+0.05f*S),leg).even(low?1:2);
				for(int k=0;k<s.vc;k++)s.p[k*3+1]=Math.max(0,s.p[k*3+1]); // (the sole is flat on the ground)
				s.drop((x,y,z)->-inLeg(x,y,z));
				paint(s,1,2,pattern,false);
				s.tidy().normals(leg*0.6f);
				add(s,slots);
			}
		}
		feet();
		face(two,more);
		ears(two);
		horns();
		if(!is("deer","sheep","bear"))tailParts(two);
		if(is("horse"))mane(two);
		return finish();
	}

	private Presets3D.Made finish(){
		Animals3D.FourLegs mo=new Animals3D.FourLegs(rig,S,legLen,ry);
		String[] names=Animals3D.FOUR_MOTIONS;
		Map<String,Figure3D.Motion> motions=new LinkedHashMap<>();
		float[] lengths=new float[names.length]; boolean[] loops=new boolean[names.length];
		for(int i=0;i<names.length;i++){ motions.put(names[i],mo.motion(names[i])); lengths[i]=mo.length(names[i]); loops[i]=mo.loops(names[i]); }
		Presets3D.Made made=Figure3D.finish(body,motions,lengths,loops);
		made.flat=low;
		made.paces=new LinkedHashMap<>();
		made.paces.put("walk",4*legLen*(float)Math.sin(Math.toRadians(22))/mo.length("walk"));
		made.paces.put("run",4*legLen*(float)Math.sin(Math.toRadians(40))*1.6f/mo.length("run"));
		made.sockets=new LinkedHashMap<>();
		made.sockets.put("spine",Math3D.trs(v(0,ry*1.02f,0),Math3D.quatIdentity(),v(1,1,1)));
		made.sockets.put("head",Math3D.trs(v(0,hr*0.95f,0),Math3D.quatIdentity(),v(1,1,1)));
		return made;
	}

	// ================================================================== what is put on

	private Share alongTail(){
		int a=rig.of("tail1"),c=rig.of("tail2"),d=rig.of("tail3");
		return (t,ab,k)->{ if(t<0.5f){ ab[0]=a; ab[1]=c; k[0]=smooth(0.15f,0.5f,t); } else { ab[0]=c; ab[1]=d; k[0]=smooth(0.5f,0.8f,t); } };
	}

	private void feet(){
		int dark=body.slot(hooves?Human3D.look("plain",is("pig")?0x6A4A42:0x2A2420):Human3D.look("plain",0x2C2622));
		boolean light=r.text("pattern").equals("belly")&&!is("deer","rabbit");
		int toe=light?body.slot(Human3D.look("fur",second)):0;
		for(String L:LEGS){
			boolean back=L.endsWith("Back");
			int ft=rig.of(L+"Foot");
			float[] p=rig.place(L+"Foot");
			float gz=p[2]+(back?0.02f:0.01f)*S;
			if(hooves){
				boolean cloven=!is("horse");
				for(int s=cloven?-1:0;s<=(cloven?1:0);s+=2){
					// a hoof: narrow at the top, leaning forward, flat under it
					float w=shin*(cloven?0.62f:1.18f),x=p[0]+s*shin*0.56f,hh=shin*1.75f;
					float[][] k={{1.0f,0.86f,0.98f,-0.02f},{0.72f,0.98f,1.12f,0.10f},{0.30f,1.12f,1.30f,0.30f},{0.0f,1.20f,1.40f,0.42f}};
					List<Figure3D.Ring> rs=new ArrayList<>();
					for(float[] a:k)rs.add(new Figure3D.Ring(v(x,a[0]*hh,gz+a[3]*shin),v(1,0,0),v(0,0,1),w*a[1],shin*a[2]*(cloven?1.0f:0.92f),ft,ft,0,dark));
					Figure3D.loft(body,rs,low?6:cloven?8:12,true,true);
					if(s==0)break;
				}
			}else{
				float q=shin*by(1.20f,"cat",1.15f,"bear",1.18f,"rabbit",1.05f),fz=gz+shin*(is("rabbit")&&back?2.9f:back?1.35f:1.25f);
				for(int i=0;i<4;i++){
					float a=(i-1.5f)/1.5f,x=p[0]+a*q*0.72f,z=fz-Math.abs(a)*q*0.30f;
					ball(v(x,q*0.38f,z),q*0.33f,q*0.40f,q*0.52f,Math3D.quatIdentity(),toe,ft,8);
					if(!is("cat","rabbit"))ball(v(x,q*0.24f,z+q*0.46f),q*0.10f,q*0.10f,q*(is("bear")?0.34f:0.20f),Math3D.quatAxisAngle(1,0,0,20),dark,ft,5);
				}
			}
		}
	}

	/** The eyes, the nose, the mouth's line */
	private void face(int two,int more){
		float e=eyeSize()*hr;
		int pupil=body.slot("figure/pupil");
		int irisC=is("cat")?0xA8B846:is("dog")?0x6E4218:is("deer","horse","cow")?0x34200F:is("sheep")?0xA08040:0x4A2C16;
		int iris=body.slot(Human3D.look("figure/iris",irisC));
		for(int s=0;s<2;s++){
			int sg=s==0?1:-1; String L=Figure3D.SIDES[s];
			float[] at=eyeAt(sg,skin),n=eyeWay(sg),c=Figure3D.add(at,n,-0.50f*e);
			int bone=rig.bone(L+"Eye","head",c[0],c[1],c[2]);
			boolean cat=is("cat"),sheep=is("sheep");
			eye(c,n,e,bone,iris,cat?0.95f:0.72f,cat?1.05f:0.86f,cat?0.42f:sheep?1.5f:1,cat?1.7f:sheep?0.6f:1);
		}
		for(int s=0;s<2;s++){ float sg=s==0?1:-1; float[] p=earRoot(sg); rig.bone(Figure3D.SIDES[s]+"Ear","head",p[0],p[1],p[2]); }
		// ---- the nose and the mouth
		float[] ht=headTurn();
		int line=body.slot(Human3D.look("figure/brow",Sculpt3D.shade(is("pig")?second:is("cow")?0xC08078:fur,is("pig","cow")?0.62f:0.34f)));
		int nose=is("cat","rabbit")?body.slot(Human3D.look("skin",0xD08A84)):body.slot("figure/nose");
		float tip;
		switch(is){
			case "horse": case "cow":
				for(int s=-1;s<=1;s+=2){
					float yaw=is("horse")?50:34;
					float[] d=hv(s*(float)Math.sin(Math.toRadians(yaw)),0.15f,(float)Math.cos(Math.toRadians(yaw))),p=on(skin,h(s*0.06f,is("horse")?0.02f:0.0f,0.25f+m),d);
					ball(p,(is("horse")?0.075f:0.080f)*hr,(is("horse")?0.105f:0.070f)*hr,0.055f*hr,Math3D.quatMul(ht,Math3D.quatAxisAngle(0,1,0,s*yaw)),body.slot(Human3D.look("figure/brow",0x2A1814)),hd,10);
				}
				break;
			case "pig":{
				float[] p=on(skin,h(0,-0.07f,0.30f+m),hv(0,0,1));
				for(int s=-1;s<=1;s+=2)ball(Figure3D.add(p,X,s*0.155f*hr),0.075f*hr,0.115f*hr,0.030f*hr,ht,body.slot(Human3D.look("figure/brow",Sculpt3D.shade(second,0.42f))),hd,10);
				break;
			}
			default:{
				float y=by(-0.05f,"cat",-0.13f,"deer",-0.02f,"sheep",0.02f,"rabbit",-0.16f,"bear",-0.04f),w=by(0.17f,"cat",0.105f,"deer",0.16f,"sheep",0.13f,"rabbit",0.10f,"bear",0.20f);
				float[] p=on(skin,h(0,y,0.10f+m),hv(0,0.12f,1));
				ball(p,w*hr,w*0.72f*hr,w*0.62f*hr,ht,nose,hd,12);
				if(is("dog","bear","deer"))for(int s=-1;s<=1;s+=2)ball(Figure3D.add(p,hv(s*0.72f,-0.10f,0.72f),w*0.70f*hr),w*0.20f*hr,w*0.16f*hr,w*0.12f*hr,ht,pupil,hd,6);
			}
		}
		float my=by(-0.36f,"cat",-0.39f,"horse",-0.24f,"cow",-0.30f,"deer",-0.22f,"sheep",-0.23f,"pig",-0.40f,"rabbit",-0.40f,"bear",-0.40f),far=by(0.62f,"cat",0.52f,"horse",0.55f*m,"cow",0.42f*m,"deer",0.45f*m,"sheep",0.45f*m,"pig",0.55f*m+0.1f,"rabbit",0.30f+0.5f*m,"bear",0.55f);
		int n=low?7:15;
		float[][] path=new float[n][];
		float z1=by(0.0f+m,"cat",0.12f+m,"rabbit",0.18f+m);
		for(int i=0;i<n;i++){
			float t=-1+2f*i/(n-1),a=Math.abs(t),yaw=(float)Math.toRadians(Math.min(88,130*a));
			float z=mix(z1,Math.min(far,z1-0.1f),smooth(0.3f,1,a)),y=my+by(0.03f,"cat",0.02f)*(float)Math.cos(a*7)*(1-a)+by(0.07f,"horse",0.02f,"cow",0.06f)*a*a;
			float[] d=hv(Math.signum(t)*(float)Math.sin(yaw),0,(float)Math.cos(yaw));
			path[i]=Figure3D.add(on(skin,h(0,y,z),d),d,0.002f*hr);
		}
		float lw=by(0.020f,"pig",0.013f,"horse",0.014f,"cow",0.018f)*hr;
		tube(path,v(0,1,0),t->lw*(1-0.6f*Math.abs(2*t-1)),t->lw*0.8f,5,line,one(hd),true);
		if(is("dog","cat","bear","rabbit")){ // from the nose down to the mouth
			float[][] q=new float[4][];
			float y0=by(-0.13f,"cat",-0.18f,"rabbit",-0.21f);
			for(int i=0;i<4;i++)q[i]=on(skin,h(0,mix(y0,my+0.02f,i/3f),0.1f+m),hv(0,0,1));
			tube(q,X,t->lw*0.8f,t->lw*0.8f,5,line,one(hd),true);
		}
	}
	// ---- ears

	private float[] earRoot(float sg){
		String ears=r.text("ears");
		float x=by(0.52f,"cat",0.56f,"horse",0.30f,"cow",0.54f,"deer",0.38f,"sheep",0.50f,"pig",0.52f,"rabbit",0.26f,"bear",0.66f),y=by(0.66f,"cat",0.62f,"horse",0.52f,"cow",0.34f,"deer",0.44f,"sheep",0.24f,"pig",0.70f,"rabbit",0.74f,"bear",0.70f),z=by(-0.20f,"cat",-0.05f,"horse",-0.16f,"cow",-0.14f,"rabbit",-0.32f,"pig",0.0f,"bear",-0.10f,"deer",-0.22f);
		if(ears.equals("down")&&is("dog")){ x=0.50f; y=0.50f; }
		else if(ears.equals("down")&&!is("pig")){ x*=1.05f; y*=0.95f; }
		return h(sg*x,y,z);
	}
	/** An ear: a cupped leaf along a line, its inside another colour */
	private void ears(int two){
		String ears=r.text("ears");
		boolean pale=is("cat","rabbit","dog","deer")&&r.text("pattern").equals("belly");
		int own=is("sheep")?two:0,ownC=is("sheep")?second:fur;
		int in=body.slot(Human3D.look("fur",is("pig")?second:Sculpt3D.blend(pale?second:ownC,is("cat","rabbit","pig","cow")?0xE8A8A0:0x6A4A3C,is("cat","rabbit")?0.55f:0.35f)));
		for(int s=0;s<2;s++){
			float sg=s==0?1:-1; int bone=rig.of(Figure3D.SIDES[s]+"Ear");
			float[] e0=earRoot(sg); float[][] k; float w,cup; float[] face; Radius shape;
			switch(ears){
				case "down": // out over its fold, then hanging by the cheek
					if(is("pig")){ k=new float[][]{e0,hp(e0,sg*0.22f,0.42f,0.06f),hp(e0,sg*0.42f,0.50f,0.44f),hp(e0,sg*0.50f,0.16f,0.88f)}; face=hv(-sg*0.05f,-0.75f,0.65f); w=0.44f; }
					else{ k=new float[][]{e0,hp(e0,sg*0.34f,0.07f,0.05f),hp(e0,sg*0.47f,-0.28f,0.13f),hp(e0,sg*0.43f,-0.92f,0.20f)}; face=hv(-sg*0.8f,-0.25f,-0.55f); w=0.40f; }
					cup=0.10f; shape=t->t<0.55f?mix(0.55f,1,smooth(0,0.55f,t)):(float)Math.sqrt(Math.max(0,1-Math.pow((t-0.55f)/0.46f,2.4))); break;
				case "side": k=new float[][]{e0,hp(e0,sg*0.30f,0.06f,-0.04f),hp(e0,sg*0.62f,0.04f,-0.02f),hp(e0,sg*0.98f,-0.10f,0.06f)}; face=hv(sg*0.1f,-0.35f,1); w=0.27f; cup=0.40f; shape=t->t<0.45f?mix(0.42f,1,smooth(0,0.45f,t)):(float)Math.pow(Math.max(0,1-Math.pow((t-0.45f)/0.56f,2)),0.62); break;
				case "round": k=new float[][]{e0,hp(e0,sg*0.10f,0.16f,0),hp(e0,sg*0.17f,0.30f,0),hp(e0,sg*0.22f,0.42f,0)}; face=hv(sg*0.35f,0,1); w=0.30f; cup=0.35f; shape=t->t<0.4f?mix(0.80f,1,smooth(0,0.4f,t)):(float)Math.sqrt(Math.max(0,1-Math.pow((t-0.4f)/0.61f,2.2))); break;
				case "long": k=new float[][]{e0,hp(e0,sg*0.06f,0.75f,-0.22f),hp(e0,sg*0.16f,1.55f,-0.50f),hp(e0,sg*0.26f,2.30f,-0.70f)}; face=hv(sg*0.55f,0.2f,1); w=0.27f; cup=0.75f; shape=t->t<0.5f?mix(0.50f,1,smooth(0,0.5f,t)):(float)Math.pow(Math.max(0,1-Math.pow((t-0.5f)/0.51f,2)),0.6); break;
				default: // up
					if(is("horse","deer","cow","sheep")){ float l=is("deer")?1.35f:1; k=new float[][]{e0,hp(e0,sg*0.07f*l,0.25f*l,0.02f),hp(e0,sg*0.13f*l*(is("deer")?2.0f:1),0.50f*l,0.05f),hp(e0,sg*0.12f*l*(is("deer")?3.0f:1),0.78f*l,0.12f)}; face=hv(sg*0.55f,0,1); w=is("deer")?0.24f:0.17f; cup=0.75f; shape=t->t<0.45f?mix(0.62f,1,smooth(0,0.45f,t)):(float)Math.pow(Math.max(0,1-Math.pow((t-0.45f)/0.56f,2)),0.7); }
					else{ k=new float[][]{e0,hp(e0,sg*0.07f,0.24f,0),hp(e0,sg*0.13f,0.50f,0.02f),hp(e0,sg*0.18f,0.80f,0.04f)}; face=hv(sg*0.35f,0,1); w=is("cat")?0.42f:0.36f; cup=0.32f; shape=t->(float)Math.pow(1-t,0.82f)*(1+0.12f*(float)Math.sin(Math.PI*t))+0.02f; }
			}
			ear(k,face,w*hr,cup,shape,own,in,bone,sg);
		}
	}
	private float[] hp(float[] o,float x,float y,float z){ float[] a=h(x,y,z); return v(o[0]+a[0]-head[0],o[1]+a[1]-head[1],o[2]+a[2]-head[2]); }
	private void ear(float[][] k,float[] face,float w,float cup,Radius shape,int out,int in,int bone,float sg){
		int rows=low?5:9,cols=low?4:8;
		float[][] p=line(k,rows);
		float[] back=Figure3D.unit(Figure3D.sub(p[0],p[1]));
		p[0]=Figure3D.add(p[0],back,0.12f*hr);
		float thick=0.05f*hr;
		int[] first=new int[2];
		for(int side=0;side<2;side++){
			first[side]=body.mark();
			float[][] at=new float[rows*(cols+1)][];
			for(int i=0;i<rows;i++){
				float t=(float)i/(rows-1);
				float[] d=Figure3D.unit(Figure3D.sub(p[Math.min(rows-1,i+1)],p[Math.max(0,i-1)]));
				float[] a=Figure3D.unit(Figure3D.cross(d,face)),n=Figure3D.cross(a,d);
				if(n[0]*face[0]+n[1]*face[1]+n[2]*face[2]<0)n=v(-n[0],-n[1],-n[2]);
				float ww=w*shape.at(t);
				for(int j=0;j<=cols;j++){
					float x=-1+2f*j/cols;
					// the rim comes round toward the face; the inside lies a little before the back
					double q=x*(0.35+1.15*cup); float r0=ww/(float)Math.max(0.25,Math.sin(0.35+1.15*cup));
					float px=r0*(float)Math.sin(q),pz=r0*(1-(float)Math.cos(q))-ww*cup*0.5f+(side==1?thick*(1-x*x)*Math.min(1,ww/(0.12f*hr)):-0.0f);
					at[i*(cols+1)+j]=Figure3D.add(Figure3D.add(p[i],a,px),n,pz);
				}
			}
			for(int i=0;i<rows;i++)for(int j=0;j<=cols;j++){
				float[] du=Figure3D.sub(at[Math.min(rows-1,i+1)*(cols+1)+j],at[Math.max(0,i-1)*(cols+1)+j]),dv=Figure3D.sub(at[i*(cols+1)+Math.min(cols,j+1)],at[i*(cols+1)+Math.max(0,j-1)]);
				float[] n=Figure3D.unit(Figure3D.cross(du,dv));
				float f0=n[0]*face[0]+n[1]*face[1]+n[2]*face[2];
				int mi=(i*(cols+1)+cols/2);
				if(Math.abs(f0)<0.2f){ float[] mu=Figure3D.sub(at[Math.min(rows-1,i+1)*(cols+1)+cols/2],at[Math.max(0,i-1)*(cols+1)+cols/2]),mv=Figure3D.sub(at[mi+1],at[mi-1]),mn=Figure3D.unit(Figure3D.cross(mu,mv)); f0=(mn[0]*face[0]+mn[1]*face[1]+mn[2]*face[2]); }
				if(f0<0==(side==1))n=v(-n[0],-n[1],-n[2]);
				float[] c=at[i*(cols+1)+j];
				int q=b.vertex(c[0],c[1],c[2],n[0],n[1],n[2],(float)j/cols,(float)i/(rows-1));
				float t=(float)i/(rows-1); body.set(q,bone,hd,i==0?1:t<0.2f?0.4f:0);
			}
			for(int i=0;i+1<rows;i++)for(int j=0;j<cols;j++){
				int a=first[side]+i*(cols+1)+j,c=a+cols+1;
				b.slot=side==0||j==0||j==cols-1?out:in;
				float[] n=b.normal(a),n2=b.normal(c+1);
				b.triangleFacing(a,a+1,c+1,n[0]+n2[0],n[1]+n2[1],n[2]+n2[2]); b.triangleFacing(a,c+1,c,n[0]+n2[0],n[1]+n2[1],n[2]+n2[2]);
			}
		}
		b.slot=0;
	}

	// ---- horns

	private void horns(){
		String horns=r.text("horns");
		if(horns.equals("none"))return;
		boolean antlers=horns.equals("antlers");
		int slot=body.slot(Human3D.look("plain",antlers?0x8A6A48:0xD8CDB4)),dark=body.slot(Human3D.look("plain",antlers?0xC8B090:0x4A4038));
		float y=by(0.62f,"horse",0.52f,"cow",0.52f,"deer",0.46f,"sheep",0.50f,"cat",0.70f,"rabbit",0.72f,"pig",0.74f,"bear",0.86f),x=by(0.34f,"cow",0.42f,"deer",0.22f,"horse",0.22f,"sheep",0.30f);
		for(int s=-1;s<=1;s+=2){
			float sg=s; float[] o=h(sg*x,y,-0.10f);
			if(!antlers){
				float[][] k=line(new float[][]{o,hp(o,sg*0.42f,0.06f,0.02f),hp(o,sg*0.72f,0.28f,0.14f),hp(o,sg*0.74f,0.68f,0.22f)},low?5:10);
				tube(k,v(0,0,1),t->hr*0.155f*(1-0.86f*t),t->hr*0.155f*(1-0.86f*t),10,slot,one(hd),false);
				tube(new float[][]{k[k.length-3],k[k.length-2],Figure3D.add(k[k.length-1],Figure3D.sub(k[k.length-1],k[k.length-2]),0.15f)},v(0,0,1),t->hr*0.060f*(1-0.9f*t),t->hr*0.060f*(1-0.9f*t),8,dark,one(hd),false);
			}else{
				// the beam: back and out, then round to the front; the tines stand up from it
				float[][] key={o,wp(o,sg*0.35f,0.60f,-0.30f),wp(o,sg*0.95f,1.30f,-0.42f),wp(o,sg*1.30f,2.00f,-0.10f),wp(o,sg*1.12f,2.65f,0.38f)};
				float[][] k=line(key,low?7:15);
				tube(k,v(0,0,1),t->hr*(0.115f-0.085f*t),t->hr*(0.115f-0.085f*t),8,slot,one(hd),false);
				ball(o,hr*0.15f,hr*0.09f,hr*0.15f,Math3D.quatIdentity(),slot,hd,8);
				float[][] tine={{0.10f,0.10f,0.30f,0.72f},{0.36f,0.05f,0.62f,0.42f},{0.58f,0.02f,0.86f,0.18f},{0.78f,-0.22f,0.62f,-0.05f}};
				for(float[] a:tine){
					float[] p=k[Math.round(a[0]*(k.length-1))],e=wp(p,sg*a[1],a[2],a[3]),c=wp(p,sg*a[1]*0.8f,a[2]*0.28f,a[3]*0.68f);
					tube(line(new float[][]{p,c,e},low?3:6),v(0,0,1),t->hr*0.068f*(1-0.85f*t),t->hr*0.068f*(1-0.85f*t),6,slot,one(hd),false);
				}
			}
		}
	}
	/** a place from another in the world's axes, units of the head */
	private float[] wp(float[] o,float x,float y,float z){ return v(o[0]+x*hr,o[1]+y*hr,o[2]+z*hr); }

	// ---- tails of hair, a pig's curl, a rabbit's puff; a horse's mane

	private void tailParts(int two){
		float len=S*r.number("tail");
		if(len<=0.01f)return;
		float tr=Math.max(0.006f,ry*0.25f*r.number("tailthick"));
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		float[] root=Figure3D.add(tail[0],v(0,0,1),0.03f*BL);
		switch(is){
			case "dog": case "cat":{
				float w=tr*by(1.55f,"cat",1.50f);
				boolean tipped=is("dog")&&r.text("pattern").equals("belly");
				float[][] k=line(new float[][]{Figure3D.add(tail[0],v(0,-0.2f,1),0.06f*BL),tail[0],tail[1],tail[2],tail[3]},low?8:19);
				tube(k,X,t->w*thick(t)*(t<0.15f?1.25f:1),t->w*thick(t)*(t<0.15f?1.25f:1),12,0,alongTail(),false,tipped?0.80f:2,two);
				break;
			}
			case "horse":{
				int slot=two;
				for(int i=0;i<(low?5:11);i++){
					double a=i*2.39996; float q=(float)Math.sqrt((i+0.3f)/11),x=(float)Math.cos(a)*q,z=(float)Math.sin(a)*q,e=1.0f+0.35f*rng.nextFloat();
					float[][] k={root,Figure3D.add(tail[0],v(x*0.5f,-0.25f,-1.1f+z*0.3f),0.10f*len),wide(tail[1],x,z,tr*1.7f),wide(tail[2],x,z,tr*2.6f),wide(Figure3D.lerp(tail[2],tail[3],e),x,z,tr*1.0f)};
					tube(line(k,low?5:9),X,t->tr*1.9f*(t<0.5f?mix(0.5f,1,smooth(0,0.5f,t)):1-0.9f*(float)Math.pow((t-0.5f)*2,2.2)),t->tr*1.1f*(1-0.8f*t*t),6,slot,alongTail(),true);
				}
				break;
			}
			case "cow":{
				float[][] k=line(new float[][]{root,tail[0],tail[1],tail[2],Figure3D.lerp(tail[2],tail[3],0.5f)},low?6:12);
				tube(k,X,t->tr*(1.2f-0.75f*t),t->tr*(1.2f-0.75f*t),8,0,alongTail(),true);
				int t3=rig.of("tail3");
				for(int i=0;i<5;i++){
					double a=i*2.39996; float x=(float)Math.cos(a),z=(float)Math.sin(a);
					float[] p=Figure3D.lerp(tail[2],tail[3],0.40f);
					float[][] q={p,wide(Figure3D.lerp(tail[2],tail[3],0.75f),x,z,tr*0.9f),wide(Figure3D.lerp(tail[2],tail[3],1.15f+0.1f*rng.nextFloat()),x,z,tr*0.3f)};
					tube(line(q,low?4:6),X,t->tr*0.85f*(float)(0.45+0.75*Math.sin(Math.PI*Math.min(1,t*0.95+0.05))),t->tr*0.6f*(float)(0.45+0.75*Math.sin(Math.PI*Math.min(1,t*0.95+0.05))),6,two,one(t3),true);
				}
				break;
			}
			case "pig":{
				int n=low?10:26; float[][] k=new float[n][];
				float R=len*0.24f,step=len*0.62f;
				for(int i=0;i<n;i++){
					float t=(float)i/(n-1); double a=Math.PI*2*1.6*t-Math.PI/2; float q=smooth(0,0.25f,t)*(1-0.35f*t);
					k[i]=v(R*q*(float)Math.cos(a),tail[0][1]+R*q*(float)Math.sin(a)+R*0.3f*q,tail[0][2]+0.03f*BL-0.03f*BL*2*Math.min(1,t*4)-step*t*0.8f);
				}
				tube(k,v(0,1,0),t->tr*(1.0f-0.6f*t),t->tr*(1.0f-0.6f*t),low?4:7,0,alongTail(),true);
				break;
			}
			default:{ // a rabbit's
				float q=Math.max(tr*1.5f,len*0.95f);
				int slot=two,t1=rig.of("tail1");
				ball(Figure3D.add(tail[0],v(0,0.35f,-0.5f),q*0.5f),q*0.95f,q*1.0f,q*0.95f,Math3D.quatIdentity(),slot,t1,14);
				for(int i=0;i<(low?0:9);i++){ double a=i*2.39996; float y=1-2*(i+0.5f)/9,w=(float)Math.sqrt(1-y*y); ball(Figure3D.add(Figure3D.add(tail[0],v(0,0.35f,-0.5f),q*0.5f),v((float)Math.cos(a)*w,y,(float)Math.sin(a)*w-0.2f),q*0.55f),q*0.5f,q*0.5f,q*0.5f,Math3D.quatIdentity(),slot,t1,8); }
			}
		}
	}
	private static float[] wide(float[] p,float x,float z,float q){ return v(p[0]+x*q,p[1],p[2]+z*q); }

	private void mane(int two){
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed*7+3);
		float[] a0=v(0,cyB+0.92f*ry,0.41f*BL),a1=h(0,0.62f,-0.28f);
		// one sheet of hair: from the far side of the crest over it and down the near side, rippled into locks with uneven ends
		int tufts=low?6:13,per=low?2:5,n=tufts*per+1,rows=low?5:8,first=body.mark();
		float[] ends=new float[tufts+1];
		for(int i=0;i<=tufts;i++)ends[i]=0.72f+0.45f*rng.nextFloat();
		float[] up=Figure3D.unit(v(0,0.75f,-0.65f));
		float[][] p=new float[n*rows][];
		for(int i=0;i<n;i++){
			float t=(float)i/(n-1),g=t*tufts; int tuft=Math.min(tufts-1,(int)g); g-=tuft;
			float[] top=on2(Figure3D.add(Figure3D.lerp(a0,a1,t),up,-0.30f*ry),up);
			float ripple=(float)Math.abs(Math.sin(Math.PI*(g+0.15*tuft))),point=(float)Math.pow(Math.sin(Math.PI*Math.min(0.97,Math.max(0.03,g))),0.55);
			float drop=ends[tuft]*mix(0.62f*ry,1.1f*hr,t)*smooth(-0.10f,0.30f,t);
			for(int q=0;q<rows;q++){
				float[] at;
				if(q==0)at=Figure3D.add(top,v(-0.035f*S,-0.030f*S,0),1);
				else if(q==1)at=Figure3D.add(top,up,0.020f*S+0.006f*S*ripple);
				else{
					float u=(q-1f)/(rows-2),y=top[1]-drop*u*mix(1,0.45f+0.55f*point,u*u),z=top[2]+0.10f*drop*u+(0.5f-g)*0.0f;
					float d=Sculpt3D.ray(skin,v(0,y,z),1,0,0,rx*1.6f);
					at=v(d+(0.006f+0.016f*ripple*(1-0.6f*u))*S,y,z);
				}
				p[i*rows+q]=at;
			}
		}
		for(int i=0;i<n;i++)for(int q=0;q<rows;q++){
			float[] du=Figure3D.sub(p[Math.min(n-1,i+1)*rows+q],p[Math.max(0,i-1)*rows+q]),dv=Figure3D.sub(p[i*rows+Math.min(rows-1,q+1)],p[i*rows+Math.max(0,q-1)]),c=p[i*rows+q];
			float[] k=Figure3D.unit(Figure3D.cross(dv,du));
			if(k[0]*(q==0?-1:q==1?0:1)+k[1]*(q<2?1:0.2f)<0)k=v(-k[0],-k[1],-k[2]);
			float t=(float)i/(n-1);
			int w=b.vertex(c[0],c[1],c[2],k[0],k[1],k[2],t,(float)q/rows);
			body.set(w,t>0.85f?hd:neck,t<0.2f?chest:neck,t<0.2f?0.6f-3*t:0);
		}
		b.slot=two;
		for(int i=0;i+1<n;i++)for(int q=0;q+1<rows;q++){
			int a=first+i*rows+q,c=a+rows; float[] k=b.normal(a),l=b.normal(c+1);
			b.triangleFacing(a,c,c+1,k[0]+l[0],k[1]+l[1],k[2]+l[2]); b.triangleFacing(a,c+1,a+1,k[0]+l[0],k[1]+l[1],k[2]+l[2]);
		}
		b.slot=0;
		// the forelock
		for(int i=-1;i<=1;i++){
			float[][] k=new float[5][];
			for(int q=0;q<5;q++){ float u=q/4f; float[] d=hv(i*0.10f+0.02f,1,0); k[q]=Figure3D.add(on(skin,h(i*0.05f+i*0.12f*u,0.05f,-0.24f+0.80f*u),hv(i*0.12f*u,1,0)),d,0.05f*hr*(1-0.6f*u)); }
			tube(line(k,low?4:7),X,q->hr*0.13f*(1.0f-0.85f*q*q),q->hr*0.05f*(1-0.6f*q),6,two,one(hd),true);
		}
	}
	private float[] on2(float[] c,float[] d){ float t=Sculpt3D.ray(skin,c,d[0],d[1],d[2],1.4f*ry); return Figure3D.add(c,d,t); }
}
