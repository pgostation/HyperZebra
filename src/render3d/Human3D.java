import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The human body preset (3D-MODELER-SPEC-ja.md §5.1–§5.3, version 3): figure/human@1, the body of recipes saved before
 * version 2 (Person3D makes that one, with the parameters, motions and poses here). One generator with a fixed skeleton
 * (VRM humanoid bone names, fingers 5 × 3 a hand) and a body whose vertex count depends only on its style, so every shape of
 * body takes the same motions, hand poses and expressions. Clothes are the body's own surface in the clothes' colour and a
 * little thicker (so nothing of the body pokes through and no skin is drawn under them); a skirt or a dress adds its hem.
 * Hair is the top of the head in the hair's colour, with the style's own pieces; hats and glasses follow the head.
 * Style toon adds an outline (the body made a little larger, turned inside out, drawn black: the "inverted hull").
 */
final class Human3D {
	private Human3D(){}

	private static Recipe3D.Param n(String name,float min,float max,float def,String unit){ return Recipe3D.Param.number(name,min,max,def,unit); }
	private static Recipe3D.Param k(String name,float def){ return Recipe3D.Param.number(name,0,1,def,""); }
	private static Recipe3D.Param c(String name,String... v){ return Recipe3D.Param.choice(name,v); }
	private static Recipe3D.Param col(String name,int rgb){ return Recipe3D.Param.colour(name,rgb); }

	static final String[] MOTIONS={"idle","walk","run","jump","sit","wave","point","pickup","fall","swim","dance","swing"};
	static final String[] HAND_POSES={"open","relaxed","grip","point","peace","thumbsup"};
	static final String[] EXPRESSIONS={"blink","smile","open","angry","surprised"};

	static void register(){
		Presets3D.register(new Presets3D.Info("figure/human",2,Presets3D.MAIN,"A person: body shape by numbers, clothes, hair; walks, runs, sits, waves","",r->r.version>=2?Person3D.human(r):human(r),
			c("face","natural","anime"), // (version 2: Anime3D)
			c("sex","male","female"), // (version 1 has one body for both)
			n("height",0.5f,2.4f,1.7f,"m"),n("heads",2,8.5f,7,""),k("age",0.5f),k("build",0.4f),k("muscle",0.4f),k("shoulders",0.5f),k("chest",0.4f),k("hips",0.5f),
			k("legs",0.5f),k("hands",0.5f),k("neck",0.5f),k("eyes",0.5f),
			col("skin",0xE8B896),col("eyecolor",0x4A3426),
			c("hair","short","long","ponytail","bun","spiky","none","twintails","bob"),col("haircolor",0x3A2A1E),
			c("top","tshirt","longsleeve","jacket","none","sailor","blazer","hoodie"),col("topcolor",0x3C78C8),col("tiecolor",0xC03040),
			c("bottom","trousers","shorts","skirt","dress","none"),col("bottomcolor",0x2C3448),
			c("shoes","shoes","boots","none"),col("shoecolor",0x3A3028),
			c("socks","none","ankle","knee"),col("sockcolor",0xF2F2F0), // (version 2)
			c("hat","none","cap","brim","beanie"),col("hatcolor",0xB43C3C),Recipe3D.Param.flag("glasses",false),
			c("style","smooth","lowpoly","toon"),n("outline",0,0.05f,0.008f,"m")));
	}

	/** Whether a figure's recipe asks for a cartoon's face: fewer steps of light, thinner lines */
	static boolean anime(Recipe3D r){ return r.version>=2&&r.kind.param("face")!=null&&r.text("face").equals("anime"); }
	/** how many steps of light a toon figure has, how wide its outline is */
	static int toonSteps(Recipe3D r){ return anime(r)?2:3; }
	static float outline(Recipe3D r){ return r.number("outline")*(anime(r)?0.3f:1); }

	/** A colour as a look (MaterialPresets3D's made looks) */
	static String look(String kind,int rgb){ return kind+" "+(rgb>>16&255)+","+(rgb>>8&255)+","+(rgb&255); }

	private static Presets3D.Made human(Recipe3D r){
		float H=r.number("height"),heads=r.number("heads");
		float f=Math.max(0,Math.min(1,(heads-2)/6f)); // 0: two heads tall (chibi), 1: eight
		float build=r.number("build"),g=0.75f+0.6f*build,mus=0.92f+0.2f*r.number("muscle");
		String style=r.text("style");
		boolean low=style.equals("lowpoly");
		int side=low?8:14,headSides=low?10:18,fingerSides=low?4:6;
		float hd=H/heads;
		float hipY=H*(0.27f+0.21f*f)*(0.9f+0.2f*r.number("legs"));
		float chinY=H-hd;
		float neckBase=chinY-hd*(0.12f+0.25f*r.number("neck"))*(0.55f+0.45f*f);
		float shY=neckBase-0.012f*H;
		float T=shY-hipY;
		float sw=H*(0.085f+0.045f*r.number("shoulders"))*(0.8f+0.2f*f)*(0.9f+0.15f*build);
		if(f<0.5f)sw=Math.max(sw,hd*0.42f); // (a big head: shoulders at least about as wide)
		float hw=H*(0.07f+0.035f*r.number("hips"))*(float)Math.sqrt(0.75f+0.6f*build);
		float ankleY=0.045f*H,kneeY=(hipY+ankleY)/2;
		float ua=H*0.165f*(0.7f+0.3f*f),la=H*0.145f*(0.7f+0.3f*f);
		float handL=H*0.105f*(0.85f+0.3f*r.number("hands"))*(0.75f+0.25f*f);
		float footL=0.15f*H*(0.8f+0.2f*f);

		// ---- the skeleton
		Figure3D.Rig rig=new Figure3D.Rig();
		rig.bone("hips",null,0,hipY,0);
		rig.bone("spine","hips",0,hipY+0.25f*T,0);
		rig.bone("chest","spine",0,hipY+0.55f*T,0);
		rig.bone("upperChest","chest",0,hipY+0.8f*T,0);
		rig.bone("neck","upperChest",0,neckBase,0);
		rig.bone("head","neck",0,chinY+0.08f*hd,0.01f*hd);
		float cy=chinY+0.5f*hd,cz=0.02f*hd;
		float headRx=0.41f*hd,headRz=0.45f*hd;
		float eyeY=cy-0.03f*hd,eyeX=0.17f*hd*(1+0.15f*(1-f));
		float age=r.number("age");
		float er=0.072f*hd*(0.7f+0.6f*r.number("eyes"))*(1+0.45f*(1-f))*(1+0.35f*Math.max(0,1-2*age));
		for(int s=0;s<2;s++){
			float sg=s==0?1:-1;
			String L=Figure3D.SIDES[s];
			rig.bone(L+"Eye","head",sg*eyeX,eyeY,cz+surfaceZ(headRz,eyeX,headRx,eyeY-cy,0.5f*hd)-er*0.45f);
			float[] dir={sg*(float)Math.sin(Math.toRadians(7)),-(float)Math.cos(Math.toRadians(7)),0};
			float[] shoulder={sg*sw,shY-0.01f*H,0};
			rig.bone(L+"Shoulder","upperChest",sg*sw*0.25f,shY,0);
			rig.bone(L+"UpperArm",L+"Shoulder",shoulder[0],shoulder[1],shoulder[2]);
			float[] elbow=Figure3D.add(shoulder,dir,ua);
			rig.bone(L+"LowerArm",L+"UpperArm",elbow[0],elbow[1],elbow[2]);
			float[] wrist=Figure3D.add(elbow,dir,la);
			rig.bone(L+"Hand",L+"LowerArm",wrist[0],wrist[1],wrist[2]);
			float pw=handL*0.42f;
			float[] knuckles=Figure3D.add(wrist,dir,handL*0.5f);
			String[] fingers={"Index","Middle","Ring","Little"};
			float[] across={0.36f,0.12f,-0.12f,-0.34f},len={0.42f,0.47f,0.44f,0.34f};
			for(int i=0;i<4;i++){
				float[] base={knuckles[0],knuckles[1],knuckles[2]+across[i]*pw};
				float l=len[i]*handL;
				String parent=L+"Hand";
				float[] at=base;
				String[] seg={"Proximal","Intermediate","Distal"};
				float[] part={0,0.45f,0.75f};
				for(int k=0;k<3;k++){
					float[] p=Figure3D.add(base,dir,l*part[k]);
					rig.bone(L+fingers[i]+seg[k],parent,p[0],p[1],p[2]);
					parent=L+fingers[i]+seg[k];
					at=p;
				}
			}
			// the thumb: from near the wrist toward the front and down
			float[] tdir=Figure3D.unit(new float[]{dir[0]*0.6f-sg*0.15f,dir[1]*0.6f,0.75f});
			float[] t0={wrist[0]-sg*0.12f*pw,wrist[1]-handL*0.1f,wrist[2]+0.3f*pw};
			float tl=handL*0.45f;
			rig.bone(L+"ThumbMetacarpal",L+"Hand",t0[0],t0[1],t0[2]);
			float[] t1=Figure3D.add(t0,tdir,tl*0.38f),t2=Figure3D.add(t0,tdir,tl*0.7f);
			rig.bone(L+"ThumbProximal",L+"ThumbMetacarpal",t1[0],t1[1],t1[2]);
			rig.bone(L+"ThumbDistal",L+"ThumbProximal",t2[0],t2[1],t2[2]);
			// the leg
			float lx=sg*hw*0.55f;
			rig.bone(L+"UpperLeg","hips",lx,hipY-0.02f*H,0);
			rig.bone(L+"LowerLeg",L+"UpperLeg",lx,kneeY,0.005f*H);
			rig.bone(L+"Foot",L+"LowerLeg",lx,ankleY,-0.005f*H);
			rig.bone(L+"Toes",L+"Foot",lx,0.015f*H,footL*0.62f);
		}

		// ---- materials (slot 1: the skin)
		String skin=look("skin",r.colour("skin"));
		Figure3D.Body body=new Figure3D.Body(rig,skin);
		String top=r.text("top"),bottom=r.text("bottom"),shoes=r.text("shoes"),hair=r.text("hair");
		if(hair.equals("twintails"))hair="ponytail"; else if(hair.equals("bob"))hair="short"; // (made for version 2)
		if(top.equals("sailor")||top.equals("hoodie"))top="longsleeve"; else if(top.equals("blazer"))top="jacket";
		boolean dress=bottom.equals("dress");
		int sSkin=0;
		int sTop=top.equals("none")?sSkin:body.slot(look(top.equals("jacket")?"cloth":"fabric",r.colour("topcolor")));
		int sBottom=bottom.equals("none")?sSkin:body.slot(look("fabric",r.colour("bottomcolor")));
		if(dress)sTop=sBottom;
		int sShoe=shoes.equals("none")?sSkin:body.slot(look("leather",r.colour("shoecolor")));
		int sHair=hair.equals("none")?sSkin:body.slot(look("hair",grey(r.colour("haircolor"),Math.max(0,(age-0.6f)/0.4f))));
		float cloth=0.006f*H,coat=top.equals("jacket")?0.014f*H:cloth;

		// ---- the torso: rings from the crotch to the top of the shoulders
		int hips=rig.of("hips"),spine=rig.of("spine"),chest=rig.of("chest"),upper=rig.of("upperChest"),neck=rig.of("neck"),head=rig.of("head");
		float waistW=hw*0.86f*(0.85f+0.3f*build),chestW=sw*0.74f*(0.92f+0.16f*r.number("chest"));
		boolean topOn=!top.equals("none"),bottomOn=!bottom.equals("none");
		float[][] torso={ // y, rx, rz, bone a, bone b, k, covered by: 0 bottom, 1 top
			{hipY-0.075f*H,hw*0.62f,hw*0.5f,hips,hips,0,0},
			{hipY,hw*1.03f,hw*0.74f,hips,hips,0,0},
			{hipY+0.22f*T,waistW,waistW*0.74f,hips,spine,0.5f,bottom.equals("trousers")||bottom.equals("shorts")||bottom.equals("skirt")?0:1},
			{hipY+0.45f*T,(waistW+chestW)/2,(waistW+chestW)/2*0.7f,spine,chest,0.5f,1},
			{hipY+0.65f*T,chestW,chestW*(0.6f+0.22f*r.number("chest")),chest,chest,0,1},
			{hipY+0.86f*T,sw*0.86f,sw*0.5f,chest,upper,0.6f,1},
			{shY+0.015f*H,sw*0.62f,sw*0.34f,upper,upper,0,1},
			{shY+0.035f*H,sw*0.3f,sw*0.24f,upper,neck,0.3f,1}};
		List<Figure3D.Ring> rs=new ArrayList<>();
		float[] ux={1,0,0},uz={0,0,1};
		for(int i=0;i<torso.length;i++){
			float[] t=torso[i];
			boolean byTop=t[6]==1;
			int slot=byTop?(topOn?sTop:(dress?sBottom:sSkin)):(bottomOn?sBottom:sSkin);
			float extra=slot==sSkin?0:(byTop?coat:cloth);
			rs.add(new Figure3D.Ring(new float[]{0,t[0],0},ux,uz,t[1]+extra,t[2]+extra,(int)t[3],(int)t[4],t[5],slot));
		}
		Figure3D.loft(body,rs,side,true,true);
		// the neck
		Figure3D.limb(body,new float[]{0,shY-0.01f*H,0},new float[]{0,chinY+0.1f*hd,0.02f*hd},hd*0.15f*(float)Math.pow(g,0.3),hd*0.14f,0,4,side,neck,upper,uz,i->sSkin,false,false,1.05f);

		// ---- the head, hair painted on it
		head(body,r,hd,cy,cz,headRx,headRz,headSides,head,neck,sSkin,sHair,hair);
		face(body,r,hd,cy,cz,headRx,headRz,eyeX,eyeY,er,head,sHair,low);
		hairPieces(body,r,hd,cy,cz,headRx,headRz,head,upper,sHair,hair,low);
		hats(body,r,hd,cy,cz,headRx,headRz,head,low);

		// ---- arms and hands
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s];
			float sg=s==0?1:-1;
			int sh=rig.of(L+"UpperArm"),el=rig.of(L+"LowerArm"),wr=rig.of(L+"Hand");
			float[] a0=rig.place(L+"UpperArm"),a1=rig.place(L+"LowerArm"),a2=rig.place(L+"Hand");
			float ru=0.029f*H*g*mus*(0.8f+0.3f*(1-f)),rl=0.023f*H*g*(0.8f+0.3f*(1-f)),rw=0.017f*H*(0.85f+0.25f*build)*(0.8f+0.3f*(1-f));
			boolean sleeveUp=topOn&&!dress,sleeveLow=sleeveUp&&!top.equals("tshirt");
			int sTopArm=sTop;
			float[] start=Figure3D.add(a0,new float[]{-sg,0.5f,0},ru*0.9f);
			Figure3D.limb(body,start,a1,ru*0.95f+(sleeveUp?coat:0),rl+(sleeveLow?coat:0),ru*0.15f*mus,5,side,sh,rig.of(L+"Shoulder"),uz,
				i->sleeveUp&&(sleeveLow||i<3)?sTopArm:sSkin,true,false,1);
			Figure3D.limb(body,a1,a2,rl+(sleeveLow?coat:0),rw+(sleeveLow?coat*0.6f:0),rl*0.12f,5,side,el,sh,uz,i->sleeveLow?sTopArm:sSkin,false,false,0.85f);
			hand(body,rig,L,sg,handL,fingerSides,low);
		}

		// ---- legs and feet
		boolean longLegs=bottom.equals("trousers"),shortLegs=bottom.equals("shorts");
		boolean boots=shoes.equals("boots");
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s];
			int ul=rig.of(L+"UpperLeg"),ll=rig.of(L+"LowerLeg"),ft=rig.of(L+"Foot"),toes=rig.of(L+"Toes");
			float[] h0=rig.place(L+"UpperLeg"),k0=rig.place(L+"LowerLeg"),f0=rig.place(L+"Foot");
			float rt=0.053f*H*g*(0.82f+0.18f*f),rk=0.032f*H*g*(0.85f+0.15f*f),ra=0.021f*H*(0.85f+0.25f*build);
			float[] hipTop={h0[0],h0[1]+0.05f*H,h0[2]};
			Figure3D.limb(body,hipTop,k0,rt+(longLegs||shortLegs?cloth:0),rk+(longLegs?cloth:0),rt*0.12f*mus,6,side,ul,hips,uz,
				i->longLegs||shortLegs&&i<4?sBottom:sSkin,false,false,1);
			Figure3D.limb(body,k0,f0,rk+(longLegs?cloth:0)+(boots?cloth*0.5f:0),ra+(longLegs?cloth:0)+(boots?cloth*1.5f:0),rk*0.3f*mus,6,side,ll,ul,uz,
				i->boots&&i>=3?sShoe:longLegs?sBottom:sSkin,false,false,1);
			foot(body,f0,footL,H,ft,toes,ll,side,shoes.equals("none")?sSkin:sShoe,shoes.equals("none")?0:cloth*0.8f);
		}
		if(bottom.equals("skirt")||dress)skirt(body,rig,hipY,T,hw,kneeY,sBottom,side);
		if(r.flag("glasses"))glasses(body,hd,eyeX,eyeY,er,cz,headRx,headRz,cy,head);

		// ---- an old body's stoop: the back bent forward above the waist, the head and arms with it
		if(age>0.55f)stoop(body,rig,hipY+0.4f*T,H,0.075f*H*(age-0.55f)/0.45f,shY);


		// ---- motions
		Map<String,Figure3D.Motion> motions=new LinkedHashMap<>();
		float[] lengths=new float[MOTIONS.length]; boolean[] loops=new boolean[MOTIONS.length];
		HumanMotions m=new HumanMotions(rig,H,hipY,kneeY,ankleY);
		int i=0;
		for(String name:MOTIONS){
			motions.put(name,m.motion(name));
			lengths[i]=m.length(name); loops[i]=m.loops(name); i++;
		}
		Presets3D.Made made=Figure3D.finish(body,motions,lengths,loops);
		made.handPoses=java.util.List.of(HAND_POSES);
		made.flat=low;
		// where a held thing goes: in the grip of the hand, its +Y forward (a sword's blade, a torch's flame)
		made.sockets=new LinkedHashMap<>();
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s];
			float sg=s==0?1:-1;
			float[] wrist=rig.place(L+"Hand");
			float[] dir=Figure3D.unit(Figure3D.sub(rig.place(L+"MiddleProximal"),wrist));
			float[] grip=Figure3D.add(Figure3D.add(new float[3],dir,handL*0.62f),new float[]{-sg,0,0},handL*0.42f*0.55f);
			made.sockets.put(L+"Hand",Math3D.trs(new float[]{grip[0],grip[1],grip[2]-0.08f*(H/1.7f)},Math3D.quatAxisAngle(1,0,0,90),new float[]{1,1,1}));
		}
		// how fast the walk and the run carry the figure (play animation "walk speed 1.4")
		float leg=hipY-ankleY;
		made.paces=new LinkedHashMap<>();
		made.paces.put("walk",4*leg*(float)Math.sin(Math.toRadians(26))/m.length("walk"));
		made.paces.put("run",4*leg*(float)Math.sin(Math.toRadians(42))*1.3f/m.length("run"));
		return made;
	}

	/** A colour toward grey by k (0 to 1): an old person's hair */
	static int grey(int rgb,float k){
		k=Math.max(0,Math.min(1,k));
		int r=rgb>>16&255,g=rgb>>8&255,b=rgb&255;
		return Math.round(r+(205-r)*k)<<16|Math.round(g+(205-g)*k)<<8|Math.round(b+(208-b)*k);
	}

	/** Bends the back forward: everything above y0 goes forward by up to `amount` at the top; arms and hands as their shoulders */
	private static void stoop(Figure3D.Body body,Figure3D.Rig rig,float y0,float top,float amount,float shoulderY){
		java.util.function.DoubleUnaryOperator at=y->y<=y0?0:amount*Math.pow((y-y0)/(top-y0),1.6);
		float arm=(float)at.applyAsDouble(shoulderY);
		boolean[] isArm=new boolean[rig.size()];
		for(int i=0;i<rig.size();i++){
			String n=rig.names.get(i);
			isArm[i]=n.contains("Arm")||n.contains("Hand")||n.contains("Thumb")||n.contains("Index")||n.contains("Middle")||n.contains("Ring")||n.contains("Little");
		}
		for(int v=0;v<body.mark();v++){
			float[] p=body.pos(v);
			int bone=body.boneOf(v);
			float dz=isArm[bone]?arm:(float)at.applyAsDouble(p[1]);
			if(dz!=0)body.b.setPosition(v,p[0],p[1],p[2]+dz);
		}
		for(int i=0;i<rig.size();i++){
			float[] p=rig.at.get(i);
			p[2]+=isArm[i]?arm:(float)at.applyAsDouble(p[1]);
		}
	}

	/** How far in front of the head's middle its surface is at a height and a width (an ellipsoid) */
	static float surfaceZ(float rz,float x,float rx,float dy,float ry){
		float q=1-(x*x)/(rx*rx)-(dy*dy)/(ry*ry);
		return rz*(float)Math.sqrt(Math.max(0.05f,q));
	}

	/** The head: an egg narrowing to the chin, the hair painted on its top (and back) above the hairline */
	private static void head(Figure3D.Body body,Recipe3D r,float hd,float cy,float cz,float rx,float rz,int sides,int head,int neck,int sSkin,int sHair,String hair){
		MeshBuilder3D b=body.b;
		int rings=12;
		boolean hasHair=!hair.equals("none");
		boolean longBack=hair.equals("long")||hair.equals("ponytail")||hair.equals("bun");
		int[][] vi=new int[rings+1][sides+1];
		boolean[][] isHair=new boolean[rings+1][sides+1];
		for(int k=0;k<=rings;k++){
			double a=Math.PI*k/rings; // 0 at the chin, π at the top
			float s=(float)Math.sin(a),y0=cy-(float)Math.cos(a)*0.5f*hd;
			float jaw=a<Math.PI/2?0.78f+0.22f*(float)(a/(Math.PI/2)):1; // narrower below
			for(int i=0;i<=sides;i++){
				double t=Math.PI*2*i/sides; // 0 at the front
				float y=y0;
				float sx=(float)Math.sin(t),cz2=(float)Math.cos(t);
				float x=sx*rx*s*jaw,z=cz+cz2*rz*s*(cz2>0?1:0.95f)+(a<Math.PI/2&&cz2>0?(float)(Math.PI/2-a)*0.04f*hd:0);
				float nx=sx*s/rx,ny=-(float)Math.cos(a)/(0.5f*hd),nz=cz2*s/rz;
				float l=(float)Math.sqrt(nx*nx+ny*ny+nz*nz); nx/=l; ny/=l; nz/=l;
				// the hairline: high at the front, low at the back
				float line=cz2>0?cy+0.24f*hd*cz2+0.06f*hd*(1-cz2):cy+0.06f*hd+(longBack?-0.48f:-0.32f)*hd*(-cz2);
				boolean h=hasHair&&y>=line-1e-4f;
				if(h){ float push=1.045f; x*=push; z=cz+(z-cz)*push; y=cy+(y-cy)*1.03f; }
				isHair[k][i]=h;
				vi[k][i]=b.vertex(x,y,z,nx,ny,nz,(float)i/sides,(float)k/rings);
				body.set(vi[k][i],head,k<2?neck:head,k<2?0.4f:0);
			}
		}
		for(int k=0;k<rings;k++)for(int i=0;i<sides;i++){
			int hairCorners=(isHair[k][i]?1:0)+(isHair[k][i+1]?1:0)+(isHair[k+1][i]?1:0)+(isHair[k+1][i+1]?1:0);
			b.slot=hairCorners>=2?sHair:sSkin;
			float[] p=b.position(vi[k][i]);
			b.quad(vi[k][i],vi[k][i+1],vi[k+1][i+1],vi[k+1][i],p[0],p[1]-cy,p[2]-cz);
		}
	}

	/** Eyes (white, iris, pupil), brows, nose, mouth and ears; the morph targets of the expressions */
	private static void face(Figure3D.Body body,Recipe3D r,float hd,float cy,float cz,float rx,float rz,float eyeX,float eyeY,float er,int head,int sHair,boolean low){
		MeshBuilder3D b=body.b;
		int sWhite=body.slot("figure/eye"),sIris=body.slot(look("plain",r.colour("eyecolor"))),sPupil=body.slot("figure/pupil"),sMouth=body.slot("figure/mouth");
		int seg=low?8:14;
		for(int s=-1;s<=1;s+=2){
			float x=s*eyeX,z=cz+surfaceZ(rz,eyeX,rx,eyeY-cy,0.5f*hd)-er*0.45f;
			int m0=body.mark();
			b.slot=sWhite; b.add(Primitives3D.sphere(er,seg,seg/2),Math3D.trs(new float[]{x,eyeY,z},Math3D.quatIdentity(),new float[]{1,1,0.6f}));
			b.slot=sIris; b.add(Primitives3D.sphere(er*0.62f,seg,seg/2),Math3D.trs(new float[]{x,eyeY-er*0.05f,z+er*0.42f},Math3D.quatIdentity(),new float[]{1,1.05f,0.35f}));
			b.slot=sPupil; b.add(Primitives3D.sphere(er*0.3f,seg,seg/2),Math3D.trs(new float[]{x,eyeY-er*0.05f,z+er*0.55f},Math3D.quatIdentity(),new float[]{1,1.05f,0.3f}));
			body.bind(m0,head,head,0);
			for(int v=m0;v<body.mark();v++){
				float[] p=body.pos(v);
				body.morph("blink",v,0,(eyeY-p[1])*0.88f,-0.15f*(p[2]-z));
				body.morph("surprised",v,(p[0]-x)*0.18f,(p[1]-eyeY)*0.22f,0);
				body.morph("smile",v,0,(eyeY-p[1])*0.35f+(p[1]<eyeY?er*0.15f:0),0);
				body.morph("angry",v,0,(p[1]>eyeY?-(p[1]-eyeY)*0.35f:0),0);
			}
			// the brow
			int m1=body.mark();
			float by=eyeY+er*1.55f,bz=cz+surfaceZ(rz,eyeX,rx,by-cy,0.5f*hd)+0.002f*hd;
			b.slot=sHair;
			b.add(Primitives3D.box(er*0.95f,er*0.16f,er*0.12f),Math3D.trs(new float[]{x,by,bz},Math3D.quatAxisAngle(0,0,1,s*-6),new float[]{1,1,1}));
			body.bind(m1,head,head,0);
			for(int v=m1;v<body.mark();v++){
				float[] p=body.pos(v);
				float inner=(p[0]-x)*-s/er; // 1 at the inner end
				body.morph("angry",v,0,-er*0.35f*Math.max(0,inner),0);
				body.morph("surprised",v,0,er*0.55f,0);
				body.morph("smile",v,0,er*0.12f,0);
			}
		}
		// the nose
		int m2=body.mark();
		float ny=cy-0.14f*hd,nz=cz+surfaceZ(rz,0,rx,ny-cy,0.5f*hd);
		b.slot=0;
		b.add(Shapes3D.cone(0.05f*hd,0.012f*hd,0.07f*hd,low?5:8),Math3D.trs(new float[]{0,ny,nz+0.02f*hd},Math3D.quatAxisAngle(1,0,0,80),new float[]{0.8f,1,0.7f}));
		body.bind(m2,head,head,0);
		// the mouth: a flat dark lens that opens, smiles and frowns
		int m3=body.mark();
		float my=cy-0.29f*hd,mw=0.11f*hd,mz=cz+surfaceZ(rz,0,rx,my-cy,0.5f*hd)-0.004f*hd;
		b.slot=sMouth;
		b.add(Primitives3D.sphere(1,low?10:16,8),Math3D.trs(new float[]{0,my,mz},Math3D.quatIdentity(),new float[]{mw,0.018f*hd,0.02f*hd}));
		body.bind(m3,head,head,0);
		for(int v=m3;v<body.mark();v++){
			float[] p=body.pos(v);
			float ax=(p[0])/mw,below=p[1]<my?1:0;
			body.morph("open",v,0,-0.06f*hd*below,0);
			body.morph("smile",v,ax*0.012f*hd,0.03f*hd*ax*ax-0.008f*hd*below,0);
			body.morph("angry",v,0,-0.018f*hd*ax*ax,0);
			body.morph("surprised",v,-ax*0.03f*hd,-0.045f*hd*below+0.01f*hd*(1-below),0);
		}
		// the ears
		int m4=body.mark();
		b.slot=0;
		for(int s=-1;s<=1;s+=2)b.add(Primitives3D.sphere(0.1f*hd,low?6:10,6),Math3D.trs(new float[]{s*rx*0.96f,cy-0.04f*hd,cz-0.02f*hd},Math3D.quatIdentity(),new float[]{0.35f,1,0.6f}));
		body.bind(m4,head,head,0);
	}

	/** The hair styles' own pieces (the cap is the head's painted top) */
	private static void hairPieces(Figure3D.Body body,Recipe3D r,float hd,float cy,float cz,float rx,float rz,int head,int upper,int sHair,String hair,boolean low){
		MeshBuilder3D b=body.b;
		b.slot=sHair;
		int seg=low?8:14;
		switch(hair){
			case "long":{ // a curtain down the back to the shoulders
				int m=body.mark();
				List<Figure3D.Ring> rs=new ArrayList<>();
				float top=cy+0.1f*hd,bottom=cy-0.95f*hd;
				for(int i=0;i<5;i++){
					float t=i/4f,y=top+(bottom-top)*t;
					rs.add(new Figure3D.Ring(new float[]{0,y,cz-rz*0.55f-t*0.05f*hd},new float[]{1,0,0},new float[]{0,0,1},rx*(1.05f-0.1f*t),rz*0.42f,head,upper,t*0.6f,sHair));
				}
				Figure3D.loft(body,rs,seg,true,true);
				body.bind(m,head,upper,0); // (re-weighted below: the lower part follows the back)
				for(int v=m;v<body.mark();v++){ float[] p=body.pos(v); float t=Math.max(0,Math.min(1,(top-p[1])/(top-bottom))); body.set(v,head,upper,t*0.7f); }
				break;
			}
			case "ponytail":{
				int m=body.mark();
				Figure3D.limb(body,new float[]{0,cy+0.15f*hd,cz-rz*1.02f},new float[]{0,cy-0.75f*hd,cz-rz*1.25f},0.11f*hd,0.03f*hd,0.03f*hd,6,seg,head,head,new float[]{1,0,0},i->sHair,true,true,1);
				for(int v=m;v<body.mark();v++){ float[] p=body.pos(v); float t=Math.max(0,Math.min(1,(cy+0.15f*hd-p[1])/(0.9f*hd))); body.set(v,head,upper,t*0.5f); }
				break;
			}
			case "bun":{
				int m=body.mark();
				b.add(Primitives3D.sphere(0.2f*hd,seg,seg/2),Math3D.trs(new float[]{0,cy+0.42f*hd,cz-rz*0.55f},Math3D.quatIdentity(),new float[]{1,0.9f,1}));
				body.bind(m,head,head,0);
				break;
			}
			case "spiky":{
				int m=body.mark();
				Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
				for(int i=0;i<12;i++){
					double a=Math.PI*2*i/12,el=0.35+0.45*rng.nextFloat();
					float[] d={(float)(Math.sin(a)*Math.cos(el)),(float)Math.sin(el),(float)(Math.cos(a)*Math.cos(el))*(Math.cos(a)>0?0.5f:1)};
					float[] at={d[0]*rx,cy+d[1]*0.5f*hd,cz+d[2]*rz};
					b.add(Shapes3D.cone(0.09f*hd,0,0.32f*hd,low?4:6),Math3D.trs(Figure3D.add(at,d,0.1f*hd),Kit3D.fromY(d[0],d[1],d[2]),new float[]{1,1,1}));
				}
				body.bind(m,head,head,0);
				break;
			}
			default: break;
		}
	}

	private static void hats(Figure3D.Body body,Recipe3D r,float hd,float cy,float cz,float rx,float rz,int head,boolean low){
		String hat=r.text("hat");
		if(hat.equals("none"))return;
		MeshBuilder3D b=body.b;
		b.slot=body.slot(look("cloth",r.colour("hatcolor")));
		int m=body.mark(),seg=low?10:20;
		float top=cy+0.5f*hd;
		switch(hat){
			case "cap":
				b.add(Shapes3D.hemisphere(1,seg),Math3D.trs(new float[]{0,cy+0.28f*hd,cz},Math3D.quatIdentity(),new float[]{rx*1.12f,0.5f*hd,rz*1.1f}));
				b.add(Primitives3D.cylinder(1,0.5f,seg),Math3D.trs(new float[]{0,cy+0.16f*hd,cz+rz*0.95f},Math3D.quatIdentity(),new float[]{rx*0.85f,0.02f*hd,rz*0.55f}));
				break;
			case "brim":
				b.add(Primitives3D.cylinder(1,0.5f,seg),Math3D.trs(new float[]{0,top+0.02f*hd,cz},Math3D.quatIdentity(),new float[]{rx*0.95f,0.4f*hd,rz*0.95f}));
				b.add(Primitives3D.cylinder(1,0.5f,seg),Math3D.trs(new float[]{0,cy+0.2f*hd,cz},Math3D.quatIdentity(),new float[]{rx*1.9f,0.02f*hd,rz*1.9f}));
				break;
			default: // beanie
				b.add(Shapes3D.hemisphere(1,seg),Math3D.trs(new float[]{0,cy+0.32f*hd,cz},Math3D.quatIdentity(),new float[]{rx*1.1f,0.56f*hd,rz*1.08f}));
		}
		body.bind(m,head,head,0);
	}

	private static void glasses(Figure3D.Body body,float hd,float eyeX,float eyeY,float er,float cz,float rx,float rz,float cy,int head){
		MeshBuilder3D b=body.b;
		b.slot=body.slot("plastic/black");
		int m=body.mark();
		float z=cz+surfaceZ(rz,eyeX,rx,eyeY-cy,0.5f*hd)+er*0.55f;
		float[] turn=Math3D.quatAxisAngle(1,0,0,90);
		for(int s=-1;s<=1;s+=2)b.add(Shapes3D.torus(er*1.15f,er*0.16f,20,6),Math3D.trs(new float[]{s*eyeX,eyeY,z},turn,new float[]{1,1,1}));
		b.add(Primitives3D.box(eyeX-er*1.15f,er*0.08f,er*0.08f),Math3D.trs(new float[]{0,eyeY+er*0.2f,z},Math3D.quatIdentity(),new float[]{1,1,1}));
		for(int s=-1;s<=1;s+=2)b.add(Primitives3D.box(er*0.06f,er*0.08f,rz*0.45f),Math3D.trs(new float[]{s*(eyeX+er*1.2f),eyeY+er*0.2f,z-rz*0.45f},Math3D.quatIdentity(),new float[]{1,1,1}));
		body.bind(m,head,head,0);
	}

	/** A hand: the palm and five fingers of three bones each */
	private static void hand(Figure3D.Body body,Figure3D.Rig rig,String L,float sg,float handL,int sides,boolean low){
		float[] wrist=rig.place(L+"Hand");
		float[] dir=Figure3D.unit(Figure3D.sub(rig.place(L+"MiddleProximal"),wrist));
		float pw=handL*0.42f;
		float[] palmEnd=Figure3D.add(wrist,dir,handL*0.5f);
		Figure3D.limb(body,wrist,palmEnd,pw*0.42f,pw*0.5f,0,3,low?6:8,rig.of(L+"Hand"),rig.of(L+"LowerArm"),new float[]{0,0,1},i->0,true,true,0.45f);
		String[] fingers={"Index","Middle","Ring","Little","Thumb"};
		float[] width={0.11f,0.115f,0.11f,0.095f,0.13f};
		for(int i=0;i<5;i++){
			String[] seg=i==4?new String[]{"ThumbMetacarpal","ThumbProximal","ThumbDistal"}:new String[]{fingers[i]+"Proximal",fingers[i]+"Intermediate",fingers[i]+"Distal"};
			float r0=width[i]*pw*1.6f;
			for(int k=0;k<3;k++){
				float[] a=rig.place(L+seg[k]);
				float[] c;
				if(k<2)c=rig.place(L+seg[k+1]);
				else{ float[] prev=rig.place(L+seg[1]); c=Figure3D.add(a,Figure3D.unit(Figure3D.sub(a,prev)),Figure3D.lengthOf(Figure3D.sub(a,prev))*0.85f); }
				int bone=rig.of(L+seg[k]),parent=k==0?rig.of(L+"Hand"):rig.of(L+seg[k-1]);
				float ra=r0*(1-0.12f*k),rb=r0*(1-0.12f*(k+1));
				Figure3D.limb(body,a,c,ra,rb,0,2,sides,bone,parent,new float[]{0,0,1},x->0,k==0,k==2,1);
			}
		}
	}

	/** A foot from the heel to the toes, the toes' own bone at the front; in its shoe's slot */
	private static void foot(Figure3D.Body body,float[] ankle,float footL,float H,int foot,int toes,int leg,int sides,int slot,float extra){
		float x=ankle[0];
		float[][] at={ // z, y, rx (across), ry (up), bone weight toward the toes
			{-0.035f*H,0.035f*H,0.028f*H,0.03f*H,0},
			{0.0f,0.032f*H,0.034f*H,0.032f*H,0},
			{footL*0.35f,0.022f*H,0.036f*H,0.022f*H,0.15f},
			{footL*0.62f,0.015f*H,0.035f*H,0.015f*H,0.6f},
			{footL*0.85f,0.012f*H,0.028f*H,0.011f*H,1}};
		List<Figure3D.Ring> rs=new ArrayList<>();
		for(float[] a:at)rs.add(new Figure3D.Ring(new float[]{x,a[1],a[0]},new float[]{1,0,0},new float[]{0,1,0},a[2]+extra,a[3]+extra,foot,toes,a[4],slot));
		Figure3D.loft(body,rs,sides,true,true);
	}

	/** A skirt's hem: a cone from the waist toward the knees, each vertex following its side's thigh a little */
	private static void skirt(Figure3D.Body body,Figure3D.Rig rig,float hipY,float T,float hw,float kneeY,int slot,int sides){
		MeshBuilder3D b=body.b;
		int rings=5,hips=rig.of("hips"),left=rig.of("leftUpperLeg"),right=rig.of("rightUpperLeg");
		float y0=hipY+0.2f*T,y1=kneeY+(hipY-kneeY)*0.15f;
		int[][] vi=new int[rings][sides+1];
		for(int k=0;k<rings;k++){
			float t=(float)k/(rings-1),y=y0+(y1-y0)*t,rad=hw*(1.06f+0.62f*t);
			for(int i=0;i<=sides;i++){
				double a=Math.PI*2*i/sides;
				float sx=(float)Math.sin(a),cz=(float)Math.cos(a);
				vi[k][i]=b.vertex(sx*rad,y,cz*rad*0.85f,sx,0.25f,cz,(float)i/sides,t);
				body.set(vi[k][i],hips,sx>=0?left:right,t*0.6f);
			}
		}
		b.slot=slot;
		for(int k=0;k+1<rings;k++)for(int i=0;i<sides;i++){
			float[] p=b.position(vi[k][i]);
			b.quad(vi[k][i],vi[k][i+1],vi[k+1][i+1],vi[k+1][i],p[0],0,p[2]);
			b.quad(vi[k][i],vi[k+1][i],vi[k+1][i+1],vi[k][i+1],-p[0],0,-p[2]); // (its inside too)
		}
	}

}
