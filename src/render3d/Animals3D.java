import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Animal bases (3D-MODELER-SPEC-ja.md §5.4, version 3): one four-legged generator whose numbers make a dog, a cat, a horse, a
 * cow, a deer, a sheep, a pig, a rabbit or a bear (each a preset of its own: the same bones and motions with other values),
 * a bird and a fish. The makers here are version 1's (recipes saved before version 2 keep them); Beast3D, Bird3D and Fish3D
 * make version 2 with the parameters and motions here. Built like the human (Figure3D: a skeleton, lofted rings weighted to the bones, motions made from
 * numbers); the body faces +Z and stands on y = 0.
 */
final class Animals3D {
	private Animals3D(){}

	static final String[] FOUR_MOTIONS={"idle","walk","run","sit","lie","jump"};
	static final String[] BIRD_MOTIONS={"idle","walk","fly","flap"};
	static final String[] FISH_MOTIONS={"swim","idle"};

	/** One animal's values of the four-legged base */
	private static final class Animal {
		final String id,what;
		final float size,length,girth,legs,neck,head,snout,tail,tailThick;
		final String ears,feet,pattern,horns;
		final int fur,second;
		Animal(String id,String what,float size,float length,float girth,float legs,float neck,float head,float snout,float tail,float tailThick,
				String ears,String feet,String pattern,String horns,int fur,int second){
			this.id=id; this.what=what; this.size=size; this.length=length; this.girth=girth; this.legs=legs; this.neck=neck; this.head=head;
			this.snout=snout; this.tail=tail; this.tailThick=tailThick; this.ears=ears; this.feet=feet; this.pattern=pattern; this.horns=horns;
			this.fur=fur; this.second=second;
		}
	}
	private static final Animal[] ANIMALS={
		new Animal("quadruped","A four-legged animal: body, legs, neck, head, ears and tail by numbers; walks, runs, sits, lies down",0.55f,1.15f,0.85f,0.55f,0.4f,0.3f,0.5f,0.55f,0.25f,"up","paws","belly","none",0xA0703C,0xEEDDC4),
		new Animal("dog","A dog: walks, runs, sits, lies down, jumps",0.55f,1.15f,0.85f,0.55f,0.4f,0.3f,0.5f,0.55f,0.25f,"down","paws","belly","none",0xA0703C,0xEEDDC4),
		new Animal("cat","A cat",0.28f,1.3f,0.8f,0.52f,0.25f,0.36f,0.12f,1.1f,0.2f,"up","paws","belly","none",0x8C847A,0xE8E4DC),
		new Animal("horse","A horse",1.6f,1.3f,0.75f,0.6f,0.75f,0.3f,0.75f,0.6f,0.3f,"up","hooves","plain","none",0x7A4A2A,0x2A1C14),
		new Animal("cow","A cow with patches",1.4f,1.45f,0.95f,0.5f,0.35f,0.32f,0.5f,0.6f,0.15f,"side","hooves","patches","horns",0xF2F0EA,0x1E1E1E),
		new Animal("deer","A deer with antlers",1.1f,1.2f,0.75f,0.62f,0.6f,0.28f,0.5f,0.15f,0.3f,"up","hooves","belly","antlers",0xA0683A,0xF0E2CC),
		new Animal("sheep","A woolly sheep",0.8f,1.15f,1.15f,0.42f,0.3f,0.3f,0.35f,0.15f,0.3f,"side","hooves","plain","none",0xF0EDE2,0x2E2A28),
		new Animal("pig","A pig with a curly tail",0.7f,1.35f,1.1f,0.36f,0.1f,0.36f,0.3f,0.2f,0.15f,"down","hooves","plain","none",0xF0B4A8,0xE09A8E),
		new Animal("rabbit","A rabbit with long ears",0.25f,1.05f,0.95f,0.38f,0.1f,0.42f,0.12f,0.12f,0.8f,"long","paws","belly","none",0xB8A890,0xF4F0E8),
		new Animal("bear","A bear",1.0f,1.5f,1.15f,0.45f,0.25f,0.32f,0.35f,0.08f,0.6f,"round","paws","plain","none",0x5A3A22,0x3A2414)};

	private static Recipe3D.Param n(String name,float min,float max,float def,String unit){ return Recipe3D.Param.number(name,min,max,def,unit); }
	/** A choice with its default first */
	private static Recipe3D.Param c(String name,String def,String... v){
		List<String> l=new ArrayList<>(); l.add(def); for(String x:v)if(!x.equals(def))l.add(x);
		return Recipe3D.Param.choice(name,l.toArray(new String[0]));
	}
	private static Recipe3D.Param col(String name,int rgb){ return Recipe3D.Param.colour(name,rgb); }
	private static Recipe3D.Param[] style(){ return new Recipe3D.Param[]{Recipe3D.Param.choice("style","smooth","lowpoly","toon"),n("outline",0,0.05f,0.006f,"m")}; }
	private static Recipe3D.Param[] join(Recipe3D.Param[] a,Recipe3D.Param... b){
		Recipe3D.Param[] out=java.util.Arrays.copyOf(a,a.length+b.length); System.arraycopy(b,0,out,a.length,b.length); return out;
	}

	static void register(){
		for(Animal a:ANIMALS){
			Recipe3D.Param[] p={n("size",0.08f,3,a.size,"m"),n("length",0.6f,2,a.length,""),n("girth",0.5f,1.6f,a.girth,""),n("legs",0.2f,0.8f,a.legs,""),
				n("neck",0,1,a.neck,""),n("head",0.15f,0.6f,a.head,""),n("snout",0,1,a.snout,""),n("tail",0,1.5f,a.tail,""),n("tailthick",0.05f,1,a.tailThick,""),
				c("ears",a.ears,"up","down","side","round","long"),c("feet",a.feet,"paws","hooves"),c("pattern",a.pattern,"plain","belly","patches","spots"),
				c("horns",a.horns,"none","horns","antlers"),col("fur",a.fur),col("second",a.second)};
			Presets3D.register(new Presets3D.Info("figure/"+a.id,2,Presets3D.MAIN,a.what,"",r->r.version>=2?Beast3D.make(r):quadruped(r),join(p,style())));
		}
		Presets3D.register(new Presets3D.Info("figure/bird",2,Presets3D.MAIN,"A bird: flies, flaps its wings, walks","",r->r.version>=2?Bird3D.make(r):bird(r),join(new Recipe3D.Param[]{
			n("size",0.06f,1.5f,0.25f,"m"),n("wings",1,4,2.2f,""),n("beak",0,1,0.35f,""),n("tail",0,1.5f,0.6f,""),n("legs",0,1,0.4f,""),n("neck",0,1,0.3f,""),
			col("body",0x3C6EB4),col("wing",0x284C80),col("belly",0xE8E0D0),col("beakcolor",0xF0A828)},style())));
		Presets3D.register(new Presets3D.Info("figure/fish",2,Presets3D.MAIN,"A fish: swims","",r->r.version>=2?Fish3D.make(r):fish(r),join(new Recipe3D.Param[]{
			n("length",0.05f,3,0.35f,"m"),n("height",0.1f,0.7f,0.3f,""),n("width",0.15f,1,0.45f,""),n("fins",0,1.5f,1,""),n("tail",0.3f,1.5f,1,""),
			col("body",0xE07828),col("second",0xF4E8D8),Recipe3D.Param.choice("pattern","belly","plain","stripes")},style())));
	}

	private static String fur(int rgb){ return Human3D.look("fur",rgb); }
	private static float[] v(float x,float y,float z){ return new float[]{x,y,z}; }

	// ================================================================== four legs

	private static Presets3D.Made quadruped(Recipe3D r){
		float S=r.number("size"),BL=S*r.number("length"),legLen=S*r.number("legs");
		float ry=(S-legLen)/1.5f,rx=ry*r.number("girth"),cyB=legLen+0.5f*ry;
		boolean low=r.text("style").equals("lowpoly");
		int side=low?8:14;
		String ears=r.text("ears"),feet=r.text("feet"),pattern=r.text("pattern"),horns=r.text("horns");
		boolean woolly=r.kind.id.equals("figure/sheep");
		float hr=S*r.number("head")*0.42f;
		// ---- the skeleton (the body along z, the head at +z)
		Figure3D.Rig rig=new Figure3D.Rig();
		float zb=-BL*0.34f,zf=BL*0.33f;
		rig.bone("hips",null,0,cyB,zb);
		rig.bone("spine","hips",0,cyB,0);
		rig.bone("chest","spine",0,cyB,zf);
		float[] neck0=v(0,cyB+0.45f*ry,BL*0.48f);
		float neckLen=S*(0.08f+0.55f*r.number("neck"));
		float[] neckDir=Figure3D.unit(v(0,0.8f,0.6f));
		float[] head=Figure3D.add(neck0,neckDir,neckLen);
		head[2]+=hr*0.3f;
		rig.bone("neck","chest",neck0[0],neck0[1],neck0[2]);
		rig.bone("head","neck",head[0],head[1],head[2]);
		float tailLen=S*r.number("tail");
		float[] tail0=v(0,cyB+0.35f*ry,-BL*0.5f);
		boolean hangs=r.kind.id.equals("figure/horse")||r.kind.id.equals("figure/cow");
		float[] tailDir=Figure3D.unit(hangs?v(0,-1,-0.35f):v(0,0.25f,-1));
		boolean curly=r.kind.id.equals("figure/pig");
		rig.bone("tail1","hips",tail0[0],tail0[1],tail0[2]);
		float[] t1=Figure3D.add(tail0,tailDir,tailLen/3),t2=Figure3D.add(tail0,tailDir,tailLen*2/3);
		rig.bone("tail2","tail1",t1[0],t1[1],t1[2]);
		rig.bone("tail3","tail2",t2[0],t2[1],t2[2]);
		float legX=rx*0.58f;
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s]; float sg=s==0?1:-1;
			float x=sg*legX;
			rig.bone(L+"FrontUpperLeg","chest",x,cyB,zf);
			rig.bone(L+"FrontLowerLeg",L+"FrontUpperLeg",x,legLen*0.6f,zf-0.03f*S);
			rig.bone(L+"FrontFoot",L+"FrontLowerLeg",x,legLen*0.12f,zf);
			rig.bone(L+"BackUpperLeg","hips",x,cyB,zb);
			rig.bone(L+"BackLowerLeg",L+"BackUpperLeg",x,legLen*0.6f,zb+0.06f*S);
			rig.bone(L+"BackFoot",L+"BackLowerLeg",x,legLen*0.25f,zb-0.07f*S);
			rig.bone(L+"Eye","head",sg*hr*0.55f,head[1]+hr*0.25f,head[2]+hr*0.7f);
			rig.bone(L+"Ear","head",sg*hr*0.6f,head[1]+hr*0.75f,head[2]-hr*0.1f);
		}
		Figure3D.Body body=new Figure3D.Body(rig,fur(r.colour("fur")));
		int sFur=0,sSecond=body.slot(fur(r.colour("second")));
		int hips=rig.of("hips"),spine=rig.of("spine"),chest=rig.of("chest"),neck=rig.of("neck"),hd=rig.of("head");
		// ---- the body: rings from the rump to the chest
		float[][] prof={{-0.5f,0.55f,0.6f},{-0.4f,0.92f,0.95f},{-0.2f,1,1},{0,0.95f,0.94f},{0.22f,1,1},{0.42f,0.92f,0.95f},{0.5f,0.6f,0.65f}};
		List<Figure3D.Ring> rs=new ArrayList<>();
		float wool=woolly?1.12f:1;
		for(float[] p:prof){
			float z=p[0]*BL;
			int a=z<zb?hips:z<0?hips:spine,b=z<zb?hips:z<0?spine:z<zf?chest:chest;
			float k=z<zb?0:z<0?(z-zb)/(-zb):z<zf?z/zf:0;
			rs.add(new Figure3D.Ring(v(0,cyB+(p[0]>0.3f?0.06f*ry:0),z),v(1,0,0),v(0,1,0),rx*p[1]*wool,ry*p[2]*wool,a,b,k,sFur));
		}
		Figure3D.loft(body,rs,side+2,true,true);
		if(woolly){ // lumps of wool
			int m=body.mark();
			Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
			for(int i=0;i<40;i++){
				double a=rng.nextFloat()*Math.PI*2; float z=(rng.nextFloat()-0.5f)*BL*0.85f;
				if(Math.sin(a)<-0.6)continue;
				float[] at=v((float)Math.cos(a)*rx*1.05f,cyB+(float)Math.sin(a)*ry*1.05f,z);
				body.b.add(Primitives3D.sphere(ry*0.32f,low?6:8,low?4:6),Math3D.trs(at,Math3D.quatIdentity(),v(1,1,1)));
				int from=m; m=body.mark();
				body.bind(from,z<zb?hips:z<0?spine:chest,z<zb?hips:z<0?spine:chest,0);
			}
		}
		// patterns: the belly lighter, patches, spots
		MeshBuilder3D b=body.b;
		if(pattern.equals("belly")){
			int m=body.mark(); b.slot=sSecond;
			b.add(Primitives3D.sphere(1,side+2,side/2+1),Math3D.trs(v(0,cyB-ry*0.46f,BL*0.05f),Math3D.quatIdentity(),v(rx*0.8f,ry*0.5f,BL*0.4f)));
			body.bind(m,spine,spine,0);
		}else if(pattern.equals("patches")||pattern.equals("spots")){
			boolean big=pattern.equals("patches");
			Recipe3D.Rng rng=new Recipe3D.Rng(r.seed*31+7);
			b.slot=sSecond;
			for(int i=0;i<(big?7:22);i++){
				double a=rng.nextFloat()*Math.PI*2; float z=(rng.nextFloat()-0.5f)*BL*0.8f;
				float sz=(big?0.45f+0.3f*rng.nextFloat():0.12f)*ry;
				float[] at=v((float)Math.cos(a)*rx*0.84f,cyB+(float)Math.sin(a)*ry*0.84f,z);
				int m=body.mark();
				b.add(Primitives3D.sphere(sz,low?6:10,low?4:6),Math3D.trs(at,Math3D.quatIdentity(),v(1,1,big?1.4f:1)));
				body.bind(m,z<zb?hips:z<0?spine:chest,z<zb?hips:z<0?spine:chest,0);
			}
		}
		b.slot=sFur;
		// ---- the neck and the head
		Figure3D.limb(body,Figure3D.add(neck0,neckDir,-ry*0.5f),head,ry*0.5f*wool,hr*0.75f,0,4,side,neck,chest,v(1,0,0),i->sFur,false,false,1.1f);
		int m=body.mark();
		b.add(Primitives3D.sphere(hr,side+2,side/2+2),Math3D.trs(head,Math3D.quatIdentity(),v(0.95f,0.9f,1.05f)));
		body.bind(m,hd,hd,0);
		float snoutLen=hr*(0.3f+2.2f*r.number("snout"));
		float[] snoutEnd=Figure3D.add(head,Figure3D.unit(v(0,-0.35f,1)),hr*0.5f+snoutLen);
		Figure3D.limb(body,Figure3D.add(head,v(0,-0.2f,1),hr*0.3f),snoutEnd,hr*0.62f,hr*(curly?0.45f:0.36f),0,3,side,hd,hd,v(1,0,0),i->sFur,false,true,0.85f);
		// the nose and the eyes
		m=body.mark();
		int sNose=body.slot("figure/nose");
		b.slot=sNose;
		b.add(Primitives3D.sphere(hr*(curly?0.36f:0.2f),low?6:10,6),Math3D.trs(Figure3D.add(snoutEnd,v(0,0.05f,1),hr*0.05f),Math3D.quatIdentity(),v(1,curly?0.85f:0.75f,curly?0.3f:0.7f)));
		body.bind(m,hd,hd,0);
		int sEye=body.slot("figure/pupil");
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s];
			float[] e=rig.place(L+"Eye");
			m=body.mark(); b.slot=sEye;
			b.add(Primitives3D.sphere(hr*0.17f,low?6:10,6),Math3D.trs(e,Math3D.quatIdentity(),v(1,1,0.8f)));
			body.bind(m,rig.of(L+"Eye"),rig.of(L+"Eye"),0);
			for(int vtx=m;vtx<body.mark();vtx++){ float[] p=body.pos(vtx); body.morph("blink",vtx,0,(e[1]-p[1])*0.9f,0); }
		}
		b.slot=sFur;
		// the ears
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s]; float sg=s==0?1:-1;
			int ear=rig.of(L+"Ear");
			float[] e0=rig.place(L+"Ear");
			float[] tip;
			float w;
			switch(ears){
				case "down": tip=Figure3D.add(e0,Figure3D.unit(v(sg*0.6f,-1,0.1f)),hr*1.1f); w=hr*0.38f; break;
				case "side": tip=Figure3D.add(e0,Figure3D.unit(v(sg,0.1f,-0.2f)),hr*0.9f); w=hr*0.3f; break;
				case "round": tip=Figure3D.add(e0,Figure3D.unit(v(sg*0.3f,1,0)),hr*0.35f); w=hr*0.3f; break;
				case "long": tip=Figure3D.add(e0,Figure3D.unit(v(sg*0.15f,1,-0.25f)),hr*2.6f); w=hr*0.34f; break;
				default: tip=Figure3D.add(e0,Figure3D.unit(v(sg*0.3f,1,0.05f)),hr*0.85f); w=hr*0.32f; // up
			}
			Figure3D.limb(body,e0,tip,w,ears.equals("round")?w*0.8f:w*0.15f,w*0.25f,3,low?5:8,ear,hd,v(0,0,1),i->sFur,true,true,0.35f);
		}
		// horns or antlers
		if(!horns.equals("none")){
			int sHorn=body.slot(horns.equals("antlers")?"nature/bark":"ceramic");
			b.slot=sHorn;
			for(int s=0;s<2;s++){
				float sg=s==0?1:-1;
				float[] h0=v(sg*hr*0.4f,head[1]+hr*0.8f,head[2]-hr*0.05f);
				if(horns.equals("horns")){
					float[] h1=Figure3D.add(h0,Figure3D.unit(v(sg,0.7f,0.15f)),hr*0.7f);
					Figure3D.limb(body,h0,h1,hr*0.14f,hr*0.03f,0,3,low?5:8,hd,hd,v(0,0,1),i->sHorn,false,true,1);
				}else{
					float[] h1=Figure3D.add(h0,Figure3D.unit(v(sg*0.6f,1,-0.25f)),hr*2.2f);
					Figure3D.limb(body,h0,h1,hr*0.09f,hr*0.05f,0,3,low?5:6,hd,hd,v(0,0,1),i->sHorn,false,true,1);
					for(int k=1;k<=3;k++){
						float[] a=Figure3D.lerp(h0,h1,0.3f+0.22f*k);
						float[] t=Figure3D.add(a,Figure3D.unit(v(sg*0.2f,0.9f,0.6f)),hr*0.8f*(1.1f-0.2f*k));
						Figure3D.limb(body,a,t,hr*0.06f,hr*0.02f,0,2,low?4:6,hd,hd,v(1,0,0),i->sHorn,false,true,1);
					}
				}
			}
			b.slot=sFur;
		}
		// ---- the tail
		if(tailLen>0.01f){
			float tr=Math.max(0.006f,ry*0.25f*r.number("tailthick"));
			int t1i=rig.of("tail1"),t2i=rig.of("tail2"),t3i=rig.of("tail3");
			if(curly){ // a pig's curl
				m=body.mark();
				b.add(Shapes3D.torus(tailLen*0.35f,tr*0.6f,low?8:14,low?4:6),Math3D.trs(Figure3D.add(tail0,tailDir,tailLen*0.3f),Math3D.quatAxisAngle(0,1,0,90),v(1,1,1)));
				body.bind(m,t1i,t2i,0.5f);
			}else{
				Figure3D.limb(body,Figure3D.add(tail0,tailDir,-tr),t1,tr*1.1f,tr*0.9f,0,3,low?5:8,t1i,hips,v(1,0,0),i->sFur,true,false,1);
				Figure3D.limb(body,t1,t2,tr*0.9f,tr*0.75f,0,3,low?5:8,t2i,t1i,v(1,0,0),i->sFur,false,false,1);
				float[] end=Figure3D.add(t2,tailDir,tailLen/3);
				Figure3D.limb(body,t2,end,tr*0.75f,r.kind.id.equals("figure/horse")?tr*1.4f:r.kind.id.equals("figure/rabbit")?tr*0.9f:tr*0.3f,
					r.kind.id.equals("figure/rabbit")?tr*0.6f:0,3,low?5:8,t3i,t2i,v(1,0,0),i->r.kind.id.equals("figure/rabbit")?sSecond:sFur,false,true,1);
			}
		}
		// ---- the legs
		boolean hooves=feet.equals("hooves");
		int sHoof=hooves?body.slot("plastic/black"):sFur;
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s];
			for(String fb:new String[]{"Front","Back"}){
				boolean front=fb.equals("Front");
				int up=rig.of(L+fb+"UpperLeg"),lo=rig.of(L+fb+"LowerLeg"),ft=rig.of(L+fb+"Foot");
				float[] p0=rig.place(L+fb+"UpperLeg"),p1=rig.place(L+fb+"LowerLeg"),p2=rig.place(L+fb+"Foot");
				float[] top=v(p0[0],p0[1]+ry*0.35f,p0[2]+(front?0:-0.02f*S));
				float thigh=(front?0.36f:0.44f)*rx*Math.min(1.3f,1/Math.max(0.6f,r.number("girth")))*(woolly?0.6f:1);
				float shin=Math.max(0.012f,S*0.045f*(hooves?0.85f:1.1f));
				Figure3D.limb(body,top,p1,thigh,shin*1.25f,thigh*0.15f,4,side,up,front?chest:hips,v(0,0,1),i->sFur,false,false,1);
				Figure3D.limb(body,p1,p2,shin*1.25f,shin,0,3,side,lo,up,v(0,0,1),i->sFur,false,false,1);
				float[] ground=v(p2[0],shin*0.7f,p2[2]+(front?0.01f:0.02f)*S);
				Figure3D.limb(body,p2,ground,shin,shin*(hooves?1.05f:1.15f),0,3,side,ft,lo,v(0,0,1),i->hooves&&i>0?sHoof:sFur,false,false,1);
				m=body.mark(); b.slot=hooves?sHoof:sFur;
				b.add(Primitives3D.sphere(1,side,side/2),Math3D.trs(v(ground[0],shin*0.6f,ground[2]+shin*(hooves?0.1f:0.45f)),Math3D.quatIdentity(),v(shin*1.15f,shin*0.6f,shin*(hooves?1.2f:1.7f))));
				body.bind(m,ft,ft,0);
				b.slot=sFur;
			}
		}
		// ---- motions
		FourLegs mo=new FourLegs(rig,S,legLen,ry);
		Map<String,Figure3D.Motion> motions=new LinkedHashMap<>();
		float[] lengths=new float[FOUR_MOTIONS.length]; boolean[] loops=new boolean[FOUR_MOTIONS.length];
		for(int i=0;i<FOUR_MOTIONS.length;i++){ motions.put(FOUR_MOTIONS[i],mo.motion(FOUR_MOTIONS[i])); lengths[i]=mo.length(FOUR_MOTIONS[i]); loops[i]=mo.loops(FOUR_MOTIONS[i]); }
		Presets3D.Made made=Figure3D.finish(body,motions,lengths,loops);
		made.flat=low;
		made.paces=new LinkedHashMap<>();
		made.paces.put("walk",4*legLen*(float)Math.sin(Math.toRadians(22))/mo.length("walk"));
		made.paces.put("run",4*legLen*(float)Math.sin(Math.toRadians(40))*1.6f/mo.length("run"));
		made.sockets=new LinkedHashMap<>();
		made.sockets.put("spine",Math3D.trs(v(0,ry*1.02f,0),Math3D.quatIdentity(),v(1,1,1))); // (a rider or a saddle: on the back)
		made.sockets.put("head",Math3D.trs(v(0,hr,0),Math3D.quatIdentity(),v(1,1,1)));
		return made;
	}

	/** The four-legged motions (the same for every animal: the timing follows the size) */
	static final class FourLegs {
		final Figure3D.Rig rig; final float S,legLen,ry,beat;
		FourLegs(Figure3D.Rig rig,float S,float legLen,float ry){ this.rig=rig; this.S=S; this.legLen=legLen; this.ry=ry; beat=(float)Math.sqrt(Math.max(0.1f,S)/0.55f); }
		float length(String n){
			switch(n){
				case "walk": return 0.9f*Math.min(2,Math.max(0.6f,beat));
				case "run": return 0.48f*Math.min(2,Math.max(0.6f,beat));
				case "idle": return 3;
				case "sit": return 1.2f;
				case "lie": return 1.6f;
				default: return 1.1f; // jump
			}
		}
		boolean loops(String n){ return n.equals("walk")||n.equals("run")||n.equals("idle"); }
		private static final String[] FEET={"leftFrontFoot","rightFrontFoot","leftBackFoot","rightBackFoot"};
		private void leg(Figure3D.Pose p,String L,String fb,float upper,float lower,float foot){
			p.set(L+fb+"UpperLeg",upper,0,0); p.set(L+fb+"LowerLeg",lower,0,0); p.set(L+fb+"Foot",foot,0,0);
		}
		Figure3D.Motion motion(String n){
			switch(n){
				case "walk": return (t,p)->{
					float[] ph={0.25f,0.75f,0,0.5f}; // left front, right front, left back, right back
					for(int i=0;i<4;i++){
						String L=i%2==0?"left":"right",fb=i<2?"Front":"Back";
						float a=t+ph[i],up=-22*Figure3D.sin(a),lift=(float)Math.pow(Math.max(0,Figure3D.cos(a+0.05f)),1.5);
						float lo=(i<2?35:30)*lift;
						leg(p,L,fb,up,lo,-(up+lo)*0.7f);
					}
					p.set("head",3*Figure3D.sin(t*2),4*Figure3D.sin(t),0);
					p.set("tail1",0,12*Figure3D.sin(t),0); p.set("tail2",0,10*Figure3D.sin(t-0.1f),0);
					Figure3D.ground(rig,p,FEET);
				};
				case "run": return (t,p)->{
					float[] ph={0,0.08f,0.5f,0.58f};
					for(int i=0;i<4;i++){
						String L=i%2==0?"left":"right",fb=i<2?"Front":"Back";
						float a=t+ph[i],up=-40*Figure3D.sin(a),lift=(float)Math.pow(Math.max(0,Figure3D.cos(a+0.05f)),1.2);
						float lo=70*lift;
						leg(p,L,fb,up,lo,-(up+lo)*0.6f);
					}
					p.set("spine",8*Figure3D.sin(t),0,0); p.set("chest",-6*Figure3D.sin(t),0,0);
					p.set("head",-6*Figure3D.sin(t),0,0);
					p.set("tail1",10*Figure3D.sin(t),0,0);
					Figure3D.ground(rig,p,FEET);
					p.hips[1]+=0.06f*S*Math.max(0,Figure3D.sin(t*2+0.25f));
				};
				case "sit": return (t,p)->{ // the hind legs folded, the rump down, the front legs straight
					float k=Figure3D.ease(t/0.7f);
					sitPose(p,-36*k,sitFold()*k);
					Figure3D.ground(rig,p,FEET);
				};
				case "lie": return (t,p)->{
					float k=Figure3D.ease(t/0.8f);
					for(String L:Figure3D.SIDES){
						leg(p,L,"Front",-80*k,10*k,70*k);
						leg(p,L,"Back",-65*k,140*k,-75*k);
					}
					p.set("neck",-10*k,0,0); p.set("head",15*k,0,0);
					p.set("tail1",15*k,25*k,0);
					p.hips[1]=-(legLen+0.5f*ry-ry*0.98f)*k;
				};
				case "jump": return (t,p)->{
					float crouch=t<0.3f?Figure3D.ease(t/0.3f):t<0.4f?1-Figure3D.ease((t-0.3f)/0.1f):t<0.82f?0:t<0.9f?Figure3D.ease((t-0.82f)/0.08f)*0.6f:0.6f*(1-Figure3D.ease((t-0.9f)/0.1f));
					float air=t>0.35f&&t<0.85f?(t-0.35f)/0.5f:-1;
					for(String L:Figure3D.SIDES){
						float stretch=air<0?0:(float)Math.sin(Math.PI*air);
						leg(p,L,"Front",-25*crouch-45*stretch,50*crouch+10*stretch,-25*crouch);
						leg(p,L,"Back",-30*crouch+45*stretch,60*crouch-5*stretch,-30*crouch);
					}
					p.set("hips",air<0?0:-14*(float)Math.cos(Math.PI*air),0,0);
					p.set("tail1",air<0?0:-20,0,0);
					Figure3D.ground(rig,p,FEET);
					if(air>=0)p.hips[1]+=0.7f*S*4*air*(1-air);
				};
				default: return (t,p)->{ // idle: breathing, a look round, the tail
					p.set("chest",1.2f*Figure3D.sin(t*2),0,0);
					p.set("neck",0,10*Figure3D.sin(t*0.5f),0);
					p.set("head",2*Figure3D.sin(t),8*Figure3D.sin(t*0.5f),0);
					p.set("tail1",0,20*Figure3D.sin(t*3),0); p.set("tail2",0,15*Figure3D.sin(t*3-0.1f),0);
					p.set("leftEar",0,0,6*Math.max(0,Figure3D.sin(t*2))); p.set("rightEar",0,0,-6*Math.max(0,Figure3D.sin(t*2+0.3f)));
				};
			}
		}
		/** How far a sitting animal folds its hind legs (0 to 1.2) so the hind feet and the front feet are both on the ground */
		private float foldMemo=Float.NaN;
		private float sitFold(){
			if(!Float.isNaN(foldMemo))return foldMemo;
			float best=1,err=Float.MAX_VALUE;
			for(float f=0;f<=1.2f;f+=0.02f){
				Figure3D.Pose p=new Figure3D.Pose(rig);
				sitPose(p,-36,f);
				Figure3D.ground(rig,p,"leftFrontFoot");
				float[][] at=Figure3D.places(rig,p);
				int hind=rig.of("leftBackFoot");
				float e=Math.abs(at[hind][1]-rig.at.get(hind)[1]);
				if(e<err){ err=e; best=f; }
			}
			return foldMemo=best;
		}
		/** Sitting: the body leant back by pitch (negative: the nose up), the hind legs folded by fold */
		private void sitPose(Figure3D.Pose p,float pitch,float fold){
			p.set("hips",pitch,0,0);
			for(String L:Figure3D.SIDES){
				leg(p,L,"Front",-pitch,0,0);
				leg(p,L,"Back",-60*fold,130*fold,-(pitch-60*fold+130*fold));
			}
			p.set("neck",-pitch*0.3f,0,0); p.set("head",-pitch*0.4f,0,0);
			p.set("tail1",-pitch*0.6f,20*Math.min(1,fold),0);
		}
	}

	// ================================================================== a bird

	/** version 1 had two parameters called beak, so its length and its colour could not be set: every saved one has these */
	private static final int BEAK=0xF0A828;
	private static Presets3D.Made bird(Recipe3D r){
		float L=r.number("size");
		boolean low=r.text("style").equals("lowpoly");
		int side=low?8:12;
		float legH=L*(0.12f+0.4f*r.number("legs")),R=0.27f*L,cy=legH+R*0.8f;
		float span=L*r.number("wings")*0.5f;
		Figure3D.Rig rig=new Figure3D.Rig();
		rig.bone("hips",null,0,cy,0);
		float[] n0=v(0,cy+R*0.5f,L*0.3f);
		float[] hd=v(0,cy+R*0.9f+L*0.25f*r.number("neck"),L*0.42f+L*0.1f*r.number("neck"));
		rig.bone("neck","hips",n0[0],n0[1],n0[2]);
		rig.bone("head","neck",hd[0],hd[1],hd[2]);
		rig.bone("tail","hips",0,cy+R*0.2f,-L*0.4f);
		for(int s=0;s<2;s++){
			String S=Figure3D.SIDES[s]; float sg=s==0?1:-1;
			rig.bone(S+"Wing","hips",sg*R*0.75f,cy+R*0.45f,L*0.12f);
			rig.bone(S+"WingTip",S+"Wing",sg*(R*0.75f+span*0.5f),cy+R*0.45f,L*0.05f);
			rig.bone(S+"UpperLeg","hips",sg*R*0.4f,cy-R*0.5f,0);
			rig.bone(S+"Foot",S+"UpperLeg",sg*R*0.4f,L*0.03f,0.01f*L);
			rig.bone(S+"Eye","head",sg*L*0.1f,hd[1]+L*0.03f,hd[2]+L*0.07f);
		}
		Figure3D.Body body=new Figure3D.Body(rig,fur(r.colour("body")));
		int sBody=0,sWing=body.slot(fur(r.colour("wing"))),sBelly=body.slot(fur(r.colour("belly"))),sBeak=body.slot(Human3D.look("plain",BEAK));
		int hips=rig.of("hips"),neck=rig.of("neck"),head=rig.of("head"),tail=rig.of("tail");
		MeshBuilder3D b=body.b;
		// the body: an egg along z
		int m=body.mark();
		b.slot=sBody;
		b.add(Primitives3D.sphere(1,side+4,side/2+3),Math3D.trs(v(0,cy,0),Math3D.quatAxisAngle(1,0,0,-12),v(R*0.95f,R,L*0.5f)));
		body.bind(m,hips,hips,0);
		m=body.mark(); b.slot=sBelly;
		b.add(Primitives3D.sphere(1,side+2,side/2+2),Math3D.trs(v(0,cy-R*0.28f,L*0.06f),Math3D.quatAxisAngle(1,0,0,-12),v(R*0.82f,R*0.78f,L*0.4f)));
		body.bind(m,hips,hips,0);
		// the neck and the head, the beak and the eyes
		b.slot=sBody;
		Figure3D.limb(body,Figure3D.add(n0,v(0,-1,-0.3f),R*0.3f),hd,R*0.55f,L*0.12f,0,3,side,neck,hips,v(1,0,0),i->sBody,false,false,1);
		m=body.mark();
		b.add(Primitives3D.sphere(L*0.15f,side+2,side/2+2),Math3D.trs(hd,Math3D.quatIdentity(),v(0.95f,1,1.05f)));
		body.bind(m,head,head,0);
		float beak=L*0.06f;
		Figure3D.limb(body,Figure3D.add(hd,v(0,-0.2f,1),L*0.12f),Figure3D.add(hd,Figure3D.unit(v(0,-0.25f,1)),L*0.13f+beak),L*0.05f,L*0.004f,0,3,low?5:8,head,head,v(1,0,0),i->sBeak,true,true,0.75f);
		int sEye=body.slot("figure/pupil");
		for(int s=0;s<2;s++){
			String S=Figure3D.SIDES[s];
			float[] e=rig.place(S+"Eye");
			m=body.mark(); b.slot=sEye;
			b.add(Primitives3D.sphere(L*0.028f,low?6:8,5),Math3D.trs(e,Math3D.quatIdentity(),v(1,1,1)));
			body.bind(m,rig.of(S+"Eye"),rig.of(S+"Eye"),0);
			for(int vtx=m;vtx<body.mark();vtx++){ float[] p=body.pos(vtx); body.morph("blink",vtx,0,(e[1]-p[1])*0.9f,0); }
		}
		// the wings: flat, from the shoulder to the tip
		for(int s=0;s<2;s++){
			String S=Figure3D.SIDES[s]; float sg=s==0?1:-1;
			float[] w0=rig.place(S+"Wing"),w1=rig.place(S+"WingTip");
			float[] tip=v(sg*(R*0.75f+span),cy+R*0.4f,-L*0.12f);
			Figure3D.limb(body,Figure3D.add(w0,v(-sg,0,0),R*0.2f),w1,L*0.26f,L*0.22f,L*0.03f,4,side,rig.of(S+"Wing"),hips,v(0,0,1),i->sWing,true,false,0.12f);
			Figure3D.limb(body,w1,tip,L*0.22f,L*0.05f,0,4,side,rig.of(S+"WingTip"),rig.of(S+"Wing"),v(0,0,1),i->sWing,false,true,0.12f);
		}
		// the tail: a flat fan
		float tl=L*0.5f*r.number("tail");
		if(tl>0.005f)Figure3D.limb(body,v(0,cy+R*0.15f,-L*0.35f),v(0,cy+R*0.35f,-L*0.4f-tl),L*0.1f,L*0.16f,0,3,side,tail,hips,v(1,0,0),i->sWing,true,true,0.12f);
		// the legs and the feet
		for(int s=0;s<2;s++){
			String S=Figure3D.SIDES[s];
			float[] l0=rig.place(S+"UpperLeg"),f0=rig.place(S+"Foot");
			int ul=rig.of(S+"UpperLeg"),ft=rig.of(S+"Foot");
			Figure3D.limb(body,l0,f0,L*0.025f,L*0.018f,0,3,low?5:6,ul,hips,v(0,0,1),i->sBeak,false,false,1);
			for(int k=-1;k<=1;k++){
				float[] toe=v(f0[0]+k*L*0.05f,L*0.008f,f0[2]+L*0.09f*(k==0?1.1f:0.8f));
				Figure3D.limb(body,f0,toe,L*0.014f,L*0.008f,0,2,low?4:5,ft,ft,v(0,1,0),i->sBeak,false,true,1);
			}
			Figure3D.limb(body,f0,v(f0[0],L*0.008f,f0[2]-L*0.05f),L*0.012f,L*0.007f,0,2,low?4:5,ft,ft,v(0,1,0),i->sBeak,false,true,1);
		}
		Map<String,Figure3D.Motion> motions=new LinkedHashMap<>();
		motions.put("idle",(t,p)->{
			p.set("neck",0,25*Figure3D.sin(t*0.5f),0); p.set("head",8*Math.max(0,Figure3D.sin(t*2)),15*Figure3D.sin(t*0.5f+0.2f),0);
			p.set("tail",6*Figure3D.sin(t*2),0,0);
			for(String S:Figure3D.SIDES)p.set(S+"Wing",0,0,(S.equals("left")?-1:1)*12);
		});
		motions.put("walk",(t,p)->{
			for(int s=0;s<2;s++){ String S=Figure3D.SIDES[s]; float a=-30*Figure3D.sin(t+s*0.5f); p.set(S+"UpperLeg",a,0,0); p.set(S+"Foot",-a+20*Math.max(0,Figure3D.cos(t+s*0.5f)),0,0); p.set(S+"Wing",0,0,(s==0?-1:1)*12); }
			p.set("neck",-12*Figure3D.sin(t*2),0,0); p.set("head",12*Figure3D.sin(t*2),0,0);
			p.hips[1]=-0.02f*L*Math.abs(Figure3D.sin(t));
		});
		Figure3D.Motion flap=(t,p)->{
			for(int s=0;s<2;s++){ String S=Figure3D.SIDES[s]; float sg=s==0?1:-1; p.set(S+"Wing",0,0,sg*55*Figure3D.sin(t*2)); p.set(S+"WingTip",0,0,sg*25*Figure3D.sin(t*2-0.12f)); }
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

	// ================================================================== a fish

	/** A fish's stroke: a wave from the head to the tail (both versions') */
	static void swim(float t,Figure3D.Pose p){
		p.set("body",0,4*Figure3D.sin(t),0);
		p.set("body1",0,8*Figure3D.sin(t-0.15f),0);
		p.set("body2",0,14*Figure3D.sin(t-0.3f),0);
		p.set("tail",0,24*Figure3D.sin(t-0.45f),0);
		p.set("leftFin",0,0,20*Figure3D.sin(t*2)); p.set("rightFin",0,0,-20*Figure3D.sin(t*2));
		p.set("dorsal",0,0,5*Figure3D.sin(t-0.2f));
	}

	private static Presets3D.Made fish(Recipe3D r){
		float L=r.number("length"),H=L*r.number("height"),W=H*r.number("width");
		boolean low=r.text("style").equals("lowpoly");
		int side=low?8:14;
		float cy=H*0.55f;
		Figure3D.Rig rig=new Figure3D.Rig();
		rig.bone("body",null,0,cy,L*0.15f);
		rig.bone("body1","body",0,cy,-L*0.05f);
		rig.bone("body2","body1",0,cy,-L*0.22f);
		rig.bone("tail","body2",0,cy,-L*0.36f);
		rig.bone("dorsal","body1",0,cy+H*0.45f,-L*0.02f);
		for(int s=0;s<2;s++){
			String S=Figure3D.SIDES[s]; float sg=s==0?1:-1;
			rig.bone(S+"Fin","body",sg*W*0.45f,cy-H*0.15f,L*0.15f);
			rig.bone(S+"Eye","body",sg*W*0.36f,cy+H*0.12f,L*0.36f);
		}
		Figure3D.Body body=new Figure3D.Body(rig,fur(r.colour("body")));
		int sBody=0,sSecond=body.slot(fur(r.colour("second")));
		int b0=rig.of("body"),b1=rig.of("body1"),b2=rig.of("body2"),bt=rig.of("tail");
		// the body: rings from the nose to the tail's root
		float[][] prof={{0.5f,0.05f},{0.46f,0.45f},{0.36f,0.82f},{0.2f,1},{0.0f,0.96f},{-0.15f,0.75f},{-0.28f,0.45f},{-0.37f,0.18f}};
		String pattern=r.text("pattern");
		List<Figure3D.Ring> rs=new ArrayList<>();
		for(int i=0;i<prof.length;i++){
			float z=prof[i][0]*L,h=prof[i][1]*H*0.5f;
			int a,c; float k;
			if(z>L*0.15f){ a=b0; c=b0; k=0; }
			else if(z>-L*0.05f){ a=b0; c=b1; k=(L*0.15f-z)/(L*0.2f); }
			else if(z>-L*0.22f){ a=b1; c=b2; k=(-L*0.05f-z)/(L*0.17f); }
			else { a=b2; c=bt; k=Math.min(1,(-L*0.22f-z)/(L*0.14f)); }
			int slot=pattern.equals("stripes")&&i%2==1?sSecond:sBody;
			rs.add(new Figure3D.Ring(v(0,cy,z),v(1,0,0),v(0,1,0),Math.max(0.001f,h*W/H),Math.max(0.001f,h),a,c,k,slot));
		}
		Figure3D.loft(body,rs,side+2,true,true);
		MeshBuilder3D b=body.b;
		if(pattern.equals("belly")){
			int m=body.mark(); b.slot=sSecond;
			b.add(Primitives3D.sphere(1,side+2,side/2+2),Math3D.trs(v(0,cy-H*0.2f,L*0.05f),Math3D.quatIdentity(),v(W*0.42f,H*0.32f,L*0.36f)));
			body.bind(m,b0,b1,0.4f);
		}
		// the eyes
		int sWhite=body.slot("figure/eye"),sEye=body.slot("figure/pupil");
		for(int s=0;s<2;s++){
			String S=Figure3D.SIDES[s]; float sg=s==0?1:-1;
			float[] e=rig.place(S+"Eye");
			int m=body.mark();
			b.slot=sWhite; b.add(Primitives3D.sphere(H*0.09f,low?6:10,6),Math3D.trs(e,Math3D.quatIdentity(),v(0.5f,1,1)));
			b.slot=sEye; b.add(Primitives3D.sphere(H*0.055f,low?6:8,5),Math3D.trs(Figure3D.add(e,v(sg,0,0),H*0.03f),Math3D.quatIdentity(),v(0.5f,1,1)));
			body.bind(m,b0,b0,0);
		}
		// fins: the tail (forked), the dorsal fin, the side fins; flat
		float fins=r.number("fins"),tail=r.number("tail");
		float[] root=v(0,cy,-L*0.36f);
		for(int s=-1;s<=1;s+=2){
			float[] tip=v(0,cy+s*H*0.5f*tail,-L*(0.36f+0.2f*tail));
			Figure3D.limb(body,root,tip,H*0.12f,H*0.06f*tail,H*0.04f,3,side,bt,b2,v(0,1,0),i->sSecond,true,true,0.08f);
		}
		if(fins>0){
			int dor=rig.of("dorsal");
			float[] d0=v(0,cy+H*0.4f,L*0.08f),d1=v(0,cy+H*(0.45f+0.35f*fins),-L*0.12f);
			Figure3D.limb(body,d0,d1,L*0.1f,L*0.02f,L*0.03f,3,side,dor,b1,v(0,1,0),i->sSecond,true,true,0.08f);
			for(int s=0;s<2;s++){
				String S=Figure3D.SIDES[s]; float sg=s==0?1:-1;
				float[] f0=rig.place(S+"Fin");
				float[] f1=Figure3D.add(f0,Figure3D.unit(v(sg,-0.4f,-0.8f)),H*0.4f*fins);
				Figure3D.limb(body,f0,f1,H*0.1f,H*0.04f,0,3,low?5:8,rig.of(S+"Fin"),b0,v(0,1,0),i->sSecond,true,true,0.1f);
			}
		}
		Map<String,Figure3D.Motion> motions=new LinkedHashMap<>();
		motions.put("swim",Animals3D::swim);
		motions.put("idle",(t,p)->{ swim(t*0.25f,p); p.set("leftFin",0,0,15*Figure3D.sin(t*3)); p.set("rightFin",0,0,-15*Figure3D.sin(t*3)); });
		Presets3D.Made made=Figure3D.finish(body,motions,new float[]{0.8f,3},new boolean[]{true,true});
		made.flat=low;
		made.paces=new LinkedHashMap<>();
		made.paces.put("swim",L*1.2f/0.8f);
		return made;
	}
}
