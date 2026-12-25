import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * figure/human@2 (3D-MODELER-SPEC-ja.md §19): the person carved as smooth surfaces. Under it are Human3D's parameters, bone
 * names, motions, hand poses and expressions, so a script made for version 1 works on it; what is new is the body. It is
 * carved with the arms held out and the legs a little apart (Sculpt3D) and let down by its bones, so shoulders, hips and
 * knees are one skin that bends. Clothes are garments of their own with openings, hems and thickness, the body cut away
 * under them; the head is Head3D's. The nets are made once, round a person of ordinary shape, and fitted to every other
 * shape (Sculpt3D.refit): the same clothes, the same net.
 */
final class Person3D {
	private Person3D(){}

	/** How far the arms are held out and the legs apart while the body is carved (degrees) */
	private static final float ARMS=42,LEGS=6;
	private static final float[] X={1,0,0};
	private static float[] v(float x,float y,float z){ return new float[]{x,y,z}; }

	/** One person's sizes, their bones, and the limbs and lumps their body and clothes are made of */
	private static final class Shape {
		final float H,f,hd,hipY,chinY,neckBase,shY,T,sw,hw,ankleY,kneeY,ua,la,handL,footL,g,mus,build,age,child,k;
		/** a woman's proportions: 0 none of them (a man, a small child), 1 all */
		final float fem;
		/** how much of a grown woman's chest (none before about fourteen, nor on a doll) */
		final float bosom;
		final float stoopY,stoop;
		final Figure3D.Rig rig=new Figure3D.Rig();
		/** each bone as carved: its turn and place */
		final float[][] carved;
		final Map<String,float[]> at=new LinkedHashMap<>();
		final float[] headC;
		final float eyes;
		final Head3D.Look look;
		/** a cartoon's face ({@link Anime3D}): the neck thinner, the cloth without folds */
		final boolean anime;

		/** a cartoon's limbs: so much of a person's thickness */
		private float slim(float by){ return anime?by:1; }

		Shape(Recipe3D r,Head3D.Parts head){
			anime=head.anime;
			H=r.number("height"); float heads=r.number("heads");
			f=Math.max(0,Math.min(1,(heads-2)/6f));
			build=r.number("build"); g=0.75f+0.6f*build;
			age=r.number("age");
			child=Math.max(0,Math.min(1,Math.max((6.6f-heads)/3.6f,(0.32f-age)/0.32f*0.8f)));
			fem=r.text("sex").equals("female")?1-0.75f*child:0;
			bosom=fem*Sculpt3D.smooth(0.26f,0.42f,age)*(1-Sculpt3D.smooth(0.15f,0.55f,child))*slim(0.55f);
			mus=0.92f+0.2f*r.number("muscle")*(1-0.35f*fem);
			hd=H/heads;
			hipY=H*(0.27f+0.243f*f)*(0.9f+0.2f*r.number("legs"))*slim(1.05f);
			chinY=H-hd;
			neckBase=chinY-hd*(0.12f+0.25f*r.number("neck"))*(0.55f+0.45f*f);
			shY=neckBase-0.016f*H;
			T=shY-hipY;
			k=0.82f+0.18f*f; // (a short person of few heads: limbs as thick as a child's for their length)
			float w=H*(0.085f+0.045f*r.number("shoulders"))*(0.8f+0.2f*f)*(0.92f+0.13f*build)*(1-(anime?0.135f:0.215f)*fem)*slim(0.92f);
			if(f<0.5f)w=Math.max(w,hd*0.30f);
			sw=w;
			hw=H*(0.072f+0.035f*r.number("hips"))*(float)Math.sqrt(0.75f+0.6f*build)*(1.12f-0.12f*f)*(1+0.045f*fem)*slim(0.92f);
			ankleY=0.045f*H; kneeY=(hipY+ankleY)/2;
			ua=H*0.165f*(0.7f+0.3f*f); la=H*0.145f*(0.7f+0.3f*f);
			handL=H*0.105f*(0.85f+0.3f*r.number("hands"))*(0.75f+0.25f*f)*(1-0.06f*fem)*slim(0.92f);
			footL=0.15f*H*(0.8f+0.2f*f)*(1-0.06f*fem);
			stoopY=hipY+0.4f*T; stoop=age>0.55f?0.075f*H*(age-0.55f)/0.45f:0;
			eyes=(0.80f+0.40f*r.number("eyes"))*(1+(anime?0.12f:0.42f)*child)*(1+(anime?0:0.12f)*fem);
			look=new Head3D.Look(child,eyes,Math.max(0,Math.min(1,(age-0.62f)/0.33f)),fem,anime);

			// ---- the bones, as they are at rest
			bone("hips",null,0,hipY,0); bone("spine","hips",0,hipY+0.25f*T,0); bone("chest","spine",0,hipY+0.55f*T,0);
			bone("upperChest","chest",0,hipY+0.8f*T,0); bone("neck","upperChest",0,neckBase,-0.004f*H); bone("head","neck",0,chinY+0.08f*hd,0.01f*hd);
			headC=v(0,chinY+0.5f*hd,0.045f*hd+lean(chinY+0.3f*hd));
			for(int s=0;s<2;s++){
				float sg=s==0?1:-1; String L=Figure3D.SIDES[s];
				float[] e=look.eye(s,head);
				rig.bone(L+"Eye","head",headC[0]+e[0]*hd,headC[1]+e[1]*hd,headC[2]+e[2]*hd);
				float dz=lean(shY);
				float out=(float)Math.toRadians(anime?7:8.5f); // (a woman's arms: past her hips)
				if(fem>0)out=Math.max(out,Math.min(0.24f,(float)Math.asin(Math.max(0,Math.min(1,(hw*1.05f+0.030f*H-sw)/(ua+la))))));
				float[] dir=v(sg*(float)Math.sin(out),-(float)Math.cos(out),0),sh=v(sg*sw,shY-(0.012f+drop())*H,dz-0.004f*H);
				rig.bone(L+"Shoulder","upperChest",sg*sw*0.25f,shY,dz);
				rig.bone(L+"UpperArm",L+"Shoulder",sh[0],sh[1],sh[2]);
				float[] elbow=Figure3D.add(sh,dir,ua),wrist=Figure3D.add(elbow,dir,la);
				rig.bone(L+"LowerArm",L+"UpperArm",elbow[0],elbow[1],elbow[2]);
				rig.bone(L+"Hand",L+"LowerArm",wrist[0],wrist[1],wrist[2]);
				float pw=handL*0.42f;
				float[] knuckles=Figure3D.add(wrist,dir,handL*0.5f);
				String[] fingers={"Index","Middle","Ring","Little"},seg={"Proximal","Intermediate","Distal"};
				float[] across={0.36f,0.12f,-0.12f,-0.34f},len={0.42f,0.47f,0.44f,0.34f},part={0,0.45f,0.75f},back={0,0.02f,0,-0.05f};
				for(int i=0;i<4;i++){
					float[] base=Figure3D.add(v(knuckles[0],knuckles[1],knuckles[2]+across[i]*pw),dir,back[i]*handL);
					String parent=L+"Hand";
					for(int q=0;q<3;q++){
						float[] p=Figure3D.add(base,dir,len[i]*handL*part[q]);
						rig.bone(L+fingers[i]+seg[q],parent,p[0],p[1],p[2]);
						parent=L+fingers[i]+seg[q];
					}
				}
				float[] tdir=Figure3D.unit(v(dir[0]*0.7f-sg*0.18f,dir[1]*0.72f,0.66f));
				float[] t0=v(wrist[0]-sg*0.12f*pw,wrist[1]-handL*0.1f,wrist[2]+0.3f*pw);
				float tl=handL*0.45f;
				rig.bone(L+"ThumbMetacarpal",L+"Hand",t0[0],t0[1],t0[2]);
				float[] t1=Figure3D.add(t0,tdir,tl*0.38f),t2=Figure3D.add(t0,tdir,tl*0.7f);
				rig.bone(L+"ThumbProximal",L+"ThumbMetacarpal",t1[0],t1[1],t1[2]);
				rig.bone(L+"ThumbDistal",L+"ThumbProximal",t2[0],t2[1],t2[2]);
				float lx=sg*legX(),shin=anime?0:0.008f*H; // (the shins a little behind the thighs)
				rig.bone(L+"UpperLeg","hips",lx,hipY-0.02f*H,0);
				rig.bone(L+"LowerLeg",L+"UpperLeg",lx,kneeY,0.005f*H-shin*0.4f);
				rig.bone(L+"Foot",L+"LowerLeg",lx,ankleY,-0.005f*H-shin);
				rig.bone(L+"Toes",L+"Foot",lx,0.015f*H,footL*0.55f-shin);
			}
			// ---- as they are carved: the arms out, the legs apart, each about its first joint
			carved=new float[rig.size()][];
			for(int i=0;i<rig.size();i++){
				String n=rig.names.get(i);
				float sg=n.startsWith("left")?1:-1;
				boolean leg=n.contains("Leg")||n.endsWith("Foot")||n.contains("Toes"),arm=n.contains("Arm")||n.contains("Hand")||n.contains("Thumb")||n.contains("Index")||n.contains("Middle")||n.contains("Ring")||n.contains("Little");
				float[] p=rig.at.get(i);
				if(!leg&&!arm){ carved[i]=Math3D.trs(p,Math3D.quatIdentity(),v(1,1,1)); at.put(n,p); continue; }
				String L=sg>0?"left":"right";
				float[] o=rig.place(L+(leg?"UpperLeg":"UpperArm")),q=Math3D.quatAxisAngle(0,0,1,sg*(leg?LEGS:ARMS));
				float[] t=Figure3D.add(o,Math3D.rotate(q,Figure3D.sub(p,o)),1);
				carved[i]=Math3D.trs(t,q,v(1,1,1));
				at.put(n,t);
			}
		}
		private void bone(String n,String parent,float x,float y,float z){ rig.bone(n,parent,x,y,z+lean(y)); }
		/** how far an old back leans forward at a height */
		float lean(float y){ return stoop==0||y<=stoopY?0:stoop*(float)Math.pow((y-stoopY)/(H-stoopY),1.6); }
		int b(String n){ return rig.of(n); }
		/** a place in the trunk, leaning with it */
		float[] in(float x,float y,float z){ return v(x,y,z+lean(y)); }

		/** how far a leg is from the middle */
		float legX(){ return hw*0.58f*(anime?1:1-0.15f*fem); }
		float waistW(){ return Math.max(hw*0.86f,sw*0.64f)*(0.80f+0.32f*build)*(1-0.27f*fem)*slim(0.93f); }
		float chestW(){ return sw*0.83f*(0.95f+0.12f*build)*(1-0.075f*fem); }
		float chestD(){ return chestW()*(0.80f+0.10f*chest*(1-fem)-0.05f*fem); }
		/** the chest's two sides: a man's broad and flat; a woman's lower and rounder, as full as `chest` says */
		void breast(Sculpt3D.Blob b,int s,float cw,float cd,float wide,float tall,float deep,float soft,boolean cloth){
			float full=(0.0265f+0.019f*chest)*H*(0.85f+0.3f*build)*(cloth?1:0.86f),e=cloth?cw-chestW():0,w=bosom,flat=1-0.25f*fem; // (a girl's: slight)
			b.lump(in(s*cw*Sculpt3D.mix(0.44f,0.45f,w),hipY+Sculpt3D.mix(0.70f,0.70f,w)*T,cd*Sculpt3D.mix(0.42f,0.66f,w)),
				Sculpt3D.mix(cw*wide,full*1.06f+e,w),Sculpt3D.mix(tall*T,full*1.08f+e,w),Sculpt3D.mix(cd*deep*flat,full+e,w),soft+0.010f*H*w,b("chest"));
		}
		float chest;
		float armR(){ return slim(0.80f)*0.0262f*(1-0.19f*fem)*H*g*mus*(1.24f-0.24f*f); }
		float foreR(){ return slim(0.82f)*0.0235f*(1-0.16f*fem)*H*(0.45f+0.55f*g)*mus*(1.24f-0.24f*f); }
		float wristR(){ return slim(0.86f)*0.0158f*(1-0.10f*fem)*H*(0.88f+0.25f*build)*(1.24f-0.24f*f); }
		float thighR(){ return slim(0.84f)*0.0505f*(1-0.04f*fem)*H*(0.25f+0.75f*g)*k*(1.10f-0.10f*f); }
		float kneeR(){ return slim(0.82f)*0.0325f*(1-0.09f*fem)*H*(0.45f+0.55f*g)*k*(1.10f-0.10f*f); }
		float ankleR(){ return slim(0.86f)*0.0210f*(1-0.09f*fem)*H*(0.88f+0.25f*build)*(1.15f-0.15f*f); }
		float neckR(){ return Math.min(0.034f*H*(1.25f-0.25f*f),hd*0.235f)*(float)Math.pow(g,0.35)*(0.96f+0.06f*mus)*(1-0.12f*fem)*(anime?0.86f:1); }
		/** how far the shoulders slope down to the arms (a cartoon's are level) */
		float drop(){ return anime?0:0.014f; }
		/** how thick the shoulders' limbs are */
		float slab(){ return k*(1-0.20f*fem)*slim(0.90f); }

		/** The body: grown by `by` for a garment, `loose` for how smoothly cloth goes over it; legs grown by `legs` */
		Sculpt3D.Blob flesh(boolean cloth){
			Sculpt3D.Blob b=new Sculpt3D.Blob();
			float hipR=hw*1.02f,ww=waistW(),cw=chestW(),cd=chestD(),wd=ww*(0.62f+0.18f*build);
			int hips=b("hips"),spine=b("spine"),chestB=b("chest"),upper=b("upperChest"),neck=b("neck"),head=b("head");
			b.lump(in(0,hipY+0.012f*H,-0.004f*H),hipR,0.075f*H*(0.7f+0.3f*g),hw*0.64f,0,hips);
			for(int s=-1;s<=1;s+=2)b.lump(in(s*hw*0.44f,hipY-0.026f*H,-hw*0.34f),hw*0.50f,0.050f*H,hw*0.42f,0.03f*H,hips);
			b.lump(in(0,hipY+0.30f*T,0.004f*H+0.012f*H*Math.max(0,build-0.5f)*2),ww,0.30f*T,wd,0.05f*H,spine);
			b.lump(in(0,hipY+0.36f*T,0.03f*H*Math.max(0,build-0.3f)),ww*(0.5f+0.4f*build),0.22f*T,wd*0.8f,0.05f*H,spine);
			b.lump(in(0,hipY+0.66f*T,-0.004f*H),cw,0.31f*T,cd*0.92f,0.05f*H,chestB);
			for(int s=-1;s<=1;s+=2)breast(b,s,cw,cd,0.50f,0.115f,0.50f,0.035f*H,cloth);
			b.limb(in(-sw*0.30f,shY-0.040f*H,0.004f*H),in(sw*0.30f,shY-0.040f*H,0.004f*H),0.038f*H*slab(),0.038f*H*slab(),0.035f*H,upper);
			for(int s=-1;s<=1;s+=2){ // shoulders and the slope of the neck
				b.limb(in(s*sw*0.30f,shY-0.035f*H,-0.012f*H),in(s*sw*0.80f,shY-(0.026f+drop())*H,-0.008f*H),0.040f*H*slab(),0.031f*H*slab(),0.035f*H,upper);
				b.limb(in(s*neckR()*0.35f,neckBase+(anime?0.022f:0.010f-0.004f*fem)*H,-0.010f*H),in(s*sw*0.66f,shY-(0.006f+drop()*0.8f)*H,-0.012f*H),0.024f*H*slab(),0.017f*H*slab(),0.03f*H,upper);
			}
			float nr=neckR();
			b.limb(in(0,shY-0.01f*H,-0.008f*H),v(0,chinY+0.05f*hd,-0.02f*hd+lean(chinY)),nr*(anime?1.08f:1.03f),nr*0.95f,0.022f*H,neck);
			b.lump(headC,0.28f*hd,0.42f*hd,0.30f*hd,0,head); // (for the bones' shares: it is inside the head)
			for(int s=0;s<2;s++){
				String L=Figure3D.SIDES[s]; float sg=s==0?1:-1;
				float[] a0=at.get(L+"UpperArm"),a1=at.get(L+"LowerArm"),a2=at.get(L+"Hand"),d=Figure3D.unit(Figure3D.sub(a1,a0));
				int up=b(L+"UpperArm"),lo=b(L+"LowerArm"),hand=b(L+"Hand");
				float ru=armR(),rf=foreR(),rw=wristR();
				float[] n=v(-d[1]*sg,d[0]*sg,0); // (up and out from the arm)
				b.lump(Figure3D.add(Figure3D.add(a0,d,ru*0.35f),n,ru*0.10f),d,v(0,0,1),ru*1.9f,ru*1.14f,ru*1.13f,0.03f*H,up);
				b.limb(a0,a1,ru*1.02f,rf*0.98f,0.018f*H,up);
				b.lump(Figure3D.add(Figure3D.add(a0,d,ua*0.52f),v(0,0,1),ru*0.22f),d,v(0,0,1),ua*0.40f,ru*0.93f*mus,ru*0.92f,0.018f*H,up);
				b.lump(Figure3D.add(Figure3D.add(a1,d,la*0.24f),n,rf*0.06f),d,v(0,0,1),la*0.42f,rf*1.06f*mus,rf*0.99f,0.02f*H,lo);
				b.limb(a1,a2,rf*0.95f,rw,v(0,0,1),1.08f,0.88f,0.012f*H,lo);
				b.limb(a2,Figure3D.add(a2,d,handL*0.10f),rw*0.99f,rw*1.02f,v(0,0,1),1.10f,0.80f,0.010f*H,hand);
				float[] h0=at.get(L+"UpperLeg"),k0=at.get(L+"LowerLeg"),f0=at.get(L+"Foot"),dl=Figure3D.unit(Figure3D.sub(f0,h0));
				int ul=b(L+"UpperLeg"),ll=b(L+"LowerLeg"),ft=b(L+"Foot");
				float rt=thighR(),rk=kneeR(),ra=ankleR(),len=hipY-kneeY,shin=kneeY-ankleY;
				b.limb(Figure3D.add(h0,dl,0.01f*H),k0,rt,rk,0.022f*H,ul);
				b.lump(Figure3D.add(Figure3D.add(h0,dl,len*0.38f),v(0,0,1),rt*0.22f),dl,X,len*0.40f,rt*0.90f*mus,rt*0.86f*mus,0.02f*H,ul);
				b.limb(k0,f0,rk*0.95f,ra,0.016f*H,ll);
				b.lump(Figure3D.add(Figure3D.add(k0,dl,shin*0.27f),v(0,0,1),-rk*0.34f),dl,X,shin*0.30f,rk*0.95f*mus,rk*0.86f*mus,0.02f*H,ll);
				b.lump(Figure3D.add(k0,v(0,0,1),rk*0.42f),rk*0.62f,rk*0.80f,rk*0.62f,0.015f*H,ll);
				b.limb(f0,Figure3D.add(f0,dl,ankleY*0.6f),ra*0.98f,ra*1.05f,0.01f*H,ft);
			}
			return b;
		}
		/** A shirt's cloth: hanging from the chest to the hem, sleeves round the arms */
		Sculpt3D.Blob shirt(float ease,boolean longSleeves,float hem){ return shirt(ease,longSleeves,hem,false); }
		Sculpt3D.Blob shirt(float ease,boolean longSleeves,float hem,boolean fitted){
			Sculpt3D.Blob b=new Sculpt3D.Blob();
			int hips=b("hips"),spine=b("spine"),chestB=b("chest"),upper=b("upperChest");
			float cw=chestW()+ease,cd=chestD()*0.94f+ease,w=Math.max(waistW(),hw*1.05f+0.011f*H)+ease,ww=Math.max(waistW()+ease,(w+cw)*0.5f*(0.91f-0.15f*fem)*slim(0.94f));
			float wd=Math.max(hw*(0.80f-0.05f*fem)+0.009f*H,waistW()*(0.62f+0.18f*build)+0.03f*H*Math.max(0,build-0.4f))+ease,wm=Math.max(waistW()*(0.62f+0.18f*build)+0.03f*H*Math.max(0,build-0.3f)+ease,(wd+cd)*0.5f*(0.86f-0.12f*fem));
			// (never inside the trousers' legs, whatever the numbers)
			float leg=legX()+thighR()*1.05f+(0.003f+0.0065f*fem)*H+ease*0.6f;
			if(!anime){ w=Math.max(waistW(),hw*1.01f+0.007f*H)+ease; ww=Math.max(waistW()+ease,(w+cw)*0.5f*(0.90f-0.21f*fem)); leg=legX()+thighR()*1.02f+0.004f*fem*H+ease*0.5f; } // (what is under it is kept inside: Person3D.under)
			if(leg>w)w=leg+Math.min(0.008f*H,(leg-w)*2);
			if(!anime)wd=Math.max(hw*(0.70f-0.04f*fem)+0.007f*H,waistW()*(0.56f+0.24f*build)+0.03f*H*Math.max(0,build-0.4f))+ease; // (it hangs straight down from the chest: no belly but a stout one's)
			wd=Math.max(wd,anime?thighR()*1.12f+(0.022f+0.003f*fem)*H+ease*0.6f:thighR()*1.08f+(0.015f+0.003f*fem+(hem<hipY-0.03f*H?0.008f:0))*H+ease*0.6f); // (a long one: room for the thighs)
			if(fitted){ w=waistW()*1.02f+ease; ww=waistW()+ease; wd=waistW()*(0.62f+0.18f*build)+0.03f*H*Math.max(0,build-0.3f)+ease; wm=wd; }
			if(anime&&!fitted){ wd=Math.max(wd*0.90f,thighR()*1.12f+(0.017f+0.003f*fem)*H+ease*0.6f); wm=Math.max((wd+cd)*0.5f*(0.82f-0.10f*fem),waistW()*(0.62f+0.18f*build)+ease*0.7f); } // (no belly in the cloth)
			if(!anime&&!fitted)wm=Math.max(waistW()*(0.62f+0.18f*build)+0.03f*H*Math.max(0,build-0.3f)+ease*0.8f,(wd+cd)*0.5f*(0.80f-0.10f*fem));
			float y0=hem-(anime||fitted?0.01f:0.10f)*H,y1=hipY+(anime||fitted?0.30f-0.19f*fem:0.06f)*T,y2=hipY+0.62f*T,melt=anime||fitted?1:0.75f+0.7f*Math.max(0,build-0.5f),fore=anime||fitted?0:0.005f*H;
			b.band(in(0,y0,-0.010f*H),in(0,y1,-(0.004f+0.006f*fem)*H),w,wd,(0.05f+0.02f*fem)*H*melt,0,hips);
			if(!anime&&!fitted)b.band(in(0,Math.max(y0,hipY+0.17f*T),0),in(0,Math.max(y0,hipY+0.21f*T),0),Sculpt3D.mix(w,ww,0.42f),Sculpt3D.mix(wd,wm,0.42f),0.05f*H,(0.04f+0.07f*Math.max(0,build-0.5f))*H,hips);
			b.band(in(0,Math.max(y0,hipY+(anime||fitted?0.22f+0.02f*fem:0.34f+0.08f*fem)*T),fore),in(0,hipY+(0.44f+(anime||fitted?0.04f:0.06f)*fem)*T,fore),ww,wm,0.06f*H*melt,(0.05f+0.035f*fem)*H*melt,spine);
			b.lump(in(0,y2,-0.002f*H),cw*1.02f,0.33f*T,cd,0.05f*H,chestB);
			for(int s=-1;s<=1;s+=2)breast(b,s,cw,cd,0.52f,0.125f,0.52f,0.04f*H,true);
			float e=ease*0.9f;
			b.limb(in(-sw*0.30f,shY-0.040f*H,0.004f*H),in(sw*0.30f,shY-0.040f*H,0.004f*H),0.039f*H*slab()+e,0.039f*H*slab()+e,0.035f*H,upper);
			for(int s=-1;s<=1;s+=2){
				b.limb(in(s*sw*0.30f,shY-0.035f*H,-0.012f*H),in(s*sw*0.80f,shY-(0.026f+drop())*H,-0.008f*H),0.040f*H*slab()+e,0.031f*H*slab()+e,0.035f*H,upper);
				b.limb(in(s*neckR()*0.35f,neckBase+(anime?0.018f:0.007f)*H,-0.010f*H),in(s*sw*0.66f,shY-(0.006f+drop()*0.8f)*H,-0.012f*H),0.024f*H*slab()+e*0.7f,0.017f*H*slab()+e,0.03f*H,upper);
			}
			b.limb(in(0,shY-0.01f*H,-0.008f*H),v(0,chinY+0.05f*hd,-0.02f*hd+lean(chinY)),neckR()*1.08f+(anime?e:e*0.55f),neckR()*0.95f+(anime?e:e*0.55f),0.026f*H,b("neck"));
			for(int s=0;s<2;s++){
				String L=Figure3D.SIDES[s]; float sg=s==0?1:-1;
				float[] a0=at.get(L+"UpperArm"),a1=at.get(L+"LowerArm"),a2=at.get(L+"Hand"),d=Figure3D.unit(Figure3D.sub(a1,a0)),n=v(-d[1]*sg,d[0]*sg,0);
				int up=b(L+"UpperArm"),lo=b(L+"LowerArm");
				float ru=armR(),rf=foreR(),rw=wristR();
				b.lump(Figure3D.add(Figure3D.add(a0,d,ru*0.35f),n,ru*0.10f),d,v(0,0,1),ru*1.85f+ease,ru*1.12f+ease*0.8f,ru*1.12f+ease*0.8f,0.03f*H,up);
				if(longSleeves){
					b.limb(a0,a1,ru*1.12f+ease*1.1f,rf*1.10f+ease,0.02f*H,up);
					b.limb(a1,a2,rf*1.12f+ease,rw*1.12f+ease*0.95f,0.014f*H,lo);
				}else{
					b.limb(a0,Figure3D.add(a0,d,ua*0.75f),ru*1.08f+ease,ru*1.06f+ease*1.5f,0.02f*H,up);
					b.limb(a1,a2,rf*0.5f,rw*0.5f,0,-1); // (the same limbs in the same order as with long sleeves)
				}
			}
			return b;
		}
		/** Trousers' cloth: from the waist down round each leg */
		Sculpt3D.Blob trousers(boolean shorts){
			Sculpt3D.Blob b=new Sculpt3D.Blob();
			float e=0.007f*H,hipR=hw*1.02f+e,ww=Math.max(waistW(),hw*(0.88f-0.22f*fem))+e*0.8f,wd=Math.max(hw*(0.66f-0.10f*fem),waistW()*(0.70f+0.12f*build))+e;
			int hips=b("hips"),spine=b("spine");
			b.lump(in(0,hipY+0.010f*H,-0.004f*H),hipR,0.080f*H*(0.7f+0.3f*g),hw*0.65f+e,0,hips);
			for(int s=-1;s<=1;s+=2)b.lump(in(s*hw*0.44f,hipY-0.026f*H,-hw*0.34f),hw*0.50f+e,0.054f*H,hw*0.42f+e,0.035f*H,hips);
			b.band(in(0,hipY+0.05f*T,0),in(0,hipY+0.24f*T,0.012f*H*Math.max(0,build-0.5f)*2),ww,wd,0.03f*H,0.02f*H,hips);
			b.lump(in(0,hipY+0.34f*T,0),ww*0.97f,0.14f*T,wd*0.97f,0.04f*H,spine);
			for(int s=0;s<2;s++){
				String L=Figure3D.SIDES[s];
				float[] h0=at.get(L+"UpperLeg"),k0=at.get(L+"LowerLeg"),f0=at.get(L+"Foot"),dl=Figure3D.unit(Figure3D.sub(f0,h0));
				int ul=b(L+"UpperLeg"),ll=b(L+"LowerLeg");
				float rt=thighR(),rk=kneeR(),ra=ankleR(),len=hipY-kneeY;
				if(shorts){
					b.limb(Figure3D.add(h0,dl,0.01f*H),Figure3D.add(k0,dl,-len*0.15f),rt*1.06f+e,rt*0.96f+e*1.9f,0.018f*H,ul);
					b.limb(k0,f0,rk*0.4f,ra*0.4f,0,-1);
				}else{
					b.limb(Figure3D.add(h0,dl,0.01f*H),k0,rt*1.05f+e,rk*1.12f+e*1.1f,0.018f*H,ul);
					b.limb(k0,Figure3D.add(f0,dl,ankleY*0.5f),rk*1.12f+e*1.1f,Math.max(ra*1.45f,rk*0.96f)+e*1.0f,0.012f*H,ll);
				}
			}
			return b;
		}
		/** how far along an arm (from the shoulder) a place is, if it is near one: above 0 past `from` */
		float pastOnArm(float x,float y,float z,float from,float wide){
			float best=-1;
			for(int s=0;s<2;s++){
				String L=Figure3D.SIDES[s];
				float[] a0=at.get(L+"UpperArm"),a2=at.get(L+"Hand"),d=Figure3D.unit(Figure3D.sub(a2,a0));
				float px=x-a0[0],py=y-a0[1],pz=z-a0[2],t=px*d[0]+py*d[1]+pz*d[2];
				px-=d[0]*t; py-=d[1]*t; pz-=d[2]*t;
				best=Math.max(best,Math.min(t-from,wide-(float)Math.sqrt(px*px+py*py+pz*pz)));
			}
			return best;
		}
	}

	/** A low-poly arm: rings of eight places along it, close at the shoulder, so that its faces are few and long */
	private static Sculpt3D.Surface lowArm(Shape s,Sculpt3D.Blob f,String side,float from,float cell){
		float[] a0=s.at.get(side+"UpperArm"),d=Figure3D.unit(Figure3D.sub(s.at.get(side+"Hand"),a0));
		float end=s.ua+s.la+s.handL*0.06f,near=0.03f*s.H;
		int close=from<near?Math.max(1,Math.round((near-from)/(0.026f*s.H))):0,more=Math.max(1,Math.round((end-Math.max(from,near))/(0.046f*s.H)));
		float[] along=new float[close+more+1];
		for(int i=0;i<close;i++)along[i]=from+(near-from)*i/close;
		for(int i=0;i<=more;i++)along[close+i]=Math.max(from,near)+(end-Math.max(from,near))*i/more;
		return Sculpt3D.tube(f,a0,d,along,8,0.062f*s.H,cell);
	}
	/** The normals; a cartoon's follow only the large forms, so that its shadows are few and whole */
	private static Sculpt3D.Surface lit(Sculpt3D.Surface a,Shape s){ return s.anime?a.normals(0.022f*s.H).calm(12):a.normals(); }
	private static float chestOf(Recipe3D r){ return r.number("chest"); }

	// ================================================================== the nets

	private static final Map<String,Sculpt3D.Surface> NETS=new LinkedHashMap<>(16,0.75f,true){
		@Override protected boolean removeEldestEntry(Map.Entry<String,Sculpt3D.Surface> e){ return size()>48; }
	};
	private static Sculpt3D.Surface net(String key,java.util.function.Supplier<Sculpt3D.Surface> make){
		synchronized(NETS){
			Sculpt3D.Surface s=NETS.get(key);
			if(s==null){ s=make.get(); NETS.put(key,s); }
			return s;
		}
	}
	/** Folds in cloth: shallow waves where it hangs or bends (seen in its light more than in its shape) */
	private static Sculpt3D.Field folds(Sculpt3D.Field f,Shape s,float deep,boolean legs){
		if(s.anime)return f;
		float H=s.H,a=deep*H;
		return (x,y,z)->{
			float u=x/H,w=y/H,q=z/H,d=f.at(x,y,z);
			if(Math.abs(d)>0.04f*H)return d;
			float side=Math.signum(x);
			float n=legs?(float)(Math.sin(w*62+side*u*38+q*24)*Math.sin(w*23+1.3+q*40)):(float)(Math.sin(u*70+w*34+q*30)*Math.sin(w*27-side*u*16+0.6));
			return d-a*n;
		};
	}

	static Presets3D.Made human(Recipe3D r){
		String style=r.text("style");
		boolean low=style.equals("lowpoly");
		String top=r.text("top"),bottom=r.text("bottom"),shoes=r.text("shoes"),hair=r.text("hair"),hat=r.text("hat"),socks=r.text("socks");
		boolean dress=bottom.equals("dress"),sailor=top.equals("sailor")&&!dress,blazer=top.equals("blazer")&&!dress,hoodie=top.equals("hoodie")&&!dress,jacket=(top.equals("jacket")||blazer)&&!dress,trousers=bottom.equals("trousers"),shorts=bottom.equals("shorts"),boots=shoes.equals("boots");
		boolean shirtOn=!top.equals("none")&&!dress,longSleeves=shirtOn&&!top.equals("tshirt");
		Head3D.Parts head=Head3D.parts(hair,hat,r.flag("glasses"),r.seed,low,Human3D.anime(r));
		Shape s=new Shape(r,head);
		s.chest=chestOf(r);
		// the person the nets are made round
		Recipe3D plain=Recipe3D.defaults(r.kind);
		Shape s0=new Shape(plain,head);
		s0.chest=chestOf(plain);
		float H=s.H,H0=s0.H,big=low?2.0f:1;
		String key=top+"|"+bottom+"|"+shoes+"|"+socks+"|"+low+"|"+(s0.anime?"anime|":"");

		// ---- materials (slot 1: the skin)
		int skin=r.colour("skin");
		float age=r.number("age");
		int hairC=Human3D.grey(r.colour("haircolor"),Math.max(0,(age-0.6f)/0.4f));
		Figure3D.Body body=new Figure3D.Body(s.rig,Human3D.look("skin",skin));
		body.carved=s.carved;
		Model m=new Model(body,s);
		int topC=r.colour("topcolor"),bottomC=r.colour("bottomcolor"),shoeC=r.colour("shoecolor");

		int sock=socks.equals("none")?0:body.slot(Human3D.look("fabric",r.colour("sockcolor")));

		// ---- the skin that shows: the neck, the arms past the sleeves, the legs under a skirt or shorts
		float neckR=neckHole(s0,dress,jacket);
		float sleeve=dress||!shirtOn?0:longSleeves?s0.ua+s0.la*0.93f:s0.ua*0.60f;
		float legTop=trousers?-1:shorts?s0.kneeY+(s0.hipY-s0.kneeY)*0.36f:bottom.equals("none")?9:s0.hipY-(shirtOn&&!s0.anime?0.078f:0.045f)*H0; // (a skirt is close about the hips under a shirt)
		Sculpt3D.Blob f0=s0.flesh(false),f=s.flesh(false);
		float soft0=0.016f*H0;
		{
			Sculpt3D.Surface n=net(key+"arms",()->{
				float[] a=s0.at.get("leftUpperArm"),h=s0.at.get("leftHand");
				float c=0.0132f*H0*(low?1.5f:1);
				Sculpt3D.Surface one=null;
				for(int q=0;q<2;q++){
					float sg=q==0?1:-1,x0=a[0]-(dress?0.060f:0.02f)*H0,x1=h[0]+0.03f*H0; // (in a dress: on under its armholes)
					Sculpt3D.Surface t=low?lowArm(s0,f0,Figure3D.SIDES[q],sleeve==0?-0.055f*H0:sleeve-0.03f*H0,c)
						:Sculpt3D.net(f0,v(sg>0?x0:-x1,h[1]-0.05f*H0,-0.07f*H0),v(sg>0?x1:-x0,a[1]+0.07f*H0,0.07f*H0),c).even(1);
					t.drop((x,y,z)->sleeve==0?-pastShoulder(s0,x,y,z)-(0.012f+(dress?0.050f*Sculpt3D.smooth(-0.045f*H0,-0.075f*H0,y-s0.shY):0))*H0:-s0.pastOnArm(x,y,z,sleeve-0.020f*H0,0.075f*H0));
					t.drop((x,y,z)->s0.pastOnArm(x,y,z,s0.ua+s0.la+s0.handL*0.02f,0.075f*H0));
					t.tidy();
					one=one==null?t:join(one,t);
				}
				return one;
			});
			m.add(lit(Sculpt3D.refit(n,f0,f,f,n.cell,soft0),s),f,new int[]{0});
			Sculpt3D.Surface t=net(key+"skin",()->{
				Sculpt3D.Surface o=Sculpt3D.net(f0,v(-0.36f*H0,0,-0.13f*H0),v(0.36f*H0,s0.chinY+(s0.anime?0.22f:0.40f)*s0.hd,0.13f*H0),0.0145f*H0*big).even(1);
				boolean torso=!shirtOn&&!dress;
				float waist=bottom.equals("none")?-1:s0.hipY+0.20f*s0.T;
				o.drop((x,y,z)->pastShoulder(s0,x,y,z)-(torso?0.002f*H0:0.01f*H0));
				o.drop((x,y,z)->{
					float shown=Math.max(y-(s0.neckBase+0.03f*H0),neckR+0.012f*H0-neckAt(s0,x,y,z));
					if(torso)shown=Math.max(shown,y-waist);
					shown=Math.max(shown,legTop-y);
					if(low&&dress)shown=Math.max(shown,Math.min(Math.abs(x)-0.045f*H0,y-(s0.shY-0.14f*H0))); // (under the armholes)
					return -shown;
				});
				o.drop((x,y,z)->y-(s0.chinY+(s0.anime?0.17f:0.27f)*s0.hd)); // (its end is inside the head)
				o.drop((x,y,z)->0.030f*H0-y);
				if(sock>0)o.paint((x,y,z)->(socks.equals("knee")?s0.kneeY-0.034f*H0:0.092f*H0)-y,1);
				return o.tidy();
			});
			Sculpt3D.Surface o=lit(Sculpt3D.refit(t,f0,f,f,t.cell,soft0),s);
			if(sock>0){ // a sock stands off the skin, up to its edge
				boolean[] skinToo=new boolean[o.vc],on=new boolean[o.vc];
				for(int i=0;i<o.tc*3;i++)(o.slot[i/3]==0?skinToo:on)[o.tri[i]]=true;
				for(int i=0;i<o.vc;i++)if(on[i]&&!skinToo[i])for(int q=0;q<3;q++)o.p[i*3+q]+=o.n[i*3+q]*0.0028f*H;
			}
			m.add(o,f,new int[]{0,sock});
		}
		hands(m,s,low);
		feet(m,s,s0,key,shoes,shoeC,sock,trousers,low);
		float thick=0.0045f*H;

		// ---- trousers, shorts, a skirt
		if(trousers||shorts){
			int slot=body.slot(Human3D.look("fabric",bottomC)),belt=body.slot(Human3D.look("leather",Sculpt3D.shade(shoeC,0.75f)));
			Sculpt3D.Blob b0=s0.trousers(shorts),b=s.trousers(shorts);
			Sculpt3D.Field c0=b0,cloth=folds(b,s,shorts?0.0012f:0.0019f,true),over=over(s,top,bottom,jacket,hoodie,longSleeves,shirtOn);
			float hemOver=s.hipY-below(s,top,bottom,jacket)*H;
			Sculpt3D.Field c=over==null?cloth:(x,y,z)->under(cloth,over,x,y,z,hemOver,H);
			float end=shorts?s0.kneeY+(s0.hipY-s0.kneeY)*0.30f:boots?0.160f*H0:0.040f*H0; // (tucked into boots)
			Sculpt3D.Surface n=net(key+"trousers",()->{
				Sculpt3D.Surface o=Sculpt3D.net(c0,v(-0.24f*H0,0.0f,-0.14f*H0),v(0.24f*H0,s0.hipY+0.5f*s0.T,0.14f*H0),0.0200f*H0*big).even(2);
				o.drop((x,y,z)->end+(shorts||boots?0:0.30f*Math.max(0,z))-y);
				o.drop((x,y,z)->y-(s0.hipY+0.235f*s0.T));
				if(!shirtOn)o.paint((x,y,z)->y-(s0.hipY+0.165f*s0.T),1);
				return o.tidy();
			});
			m.add(lit(Sculpt3D.refit(n,b0,b,c,n.cell,soft0),s).hem(thick,null),b,new int[]{slot,belt});
		}
		if(bottom.equals("skirt")||dress)skirt(m,s,body.slot(Human3D.look("fabric",bottomC)),dress,low,over(s,top,bottom,jacket,hoodie,longSleeves,shirtOn&&!dress),s.hipY-below(s,top,bottom,jacket)*H);

		// ---- a shirt, a jacket over one, a dress's upper part
		if(shirtOn||dress){
			float ease=0.0085f,below=below(s,top,bottom,jacket),hem=shirtOn?s0.hipY-below*H0:s0.hipY+0.12f*s0.T;
			int col=dress?bottomC:topC;
			int slot=body.slot(Human3D.look(jacket?"cloth":"fabric",col)),trim=body.slot(Human3D.look(jacket?"cloth":"fabric",sailor?bottomC:Sculpt3D.shade(col,blazer?0.86f:0.80f)));
			if(jacket){ // the white shirt under it
				int white=body.slot(Human3D.look("fabric",0xECEBE6)),collar=body.slot(Human3D.look("fabric",0xD9D8D4));
				garment(m,s,s0,key+"inner",0.0075f,s0.hipY+0.05f*s0.T,s.hipY+0.05f*s.T,false,0,neckHole(s0,false,false),0,low,white,collar,thick,soft0);
			}
			garment(m,s,s0,key+"top"+(below<0?"high":below<0.03f?"":"low"),dress?0.0055f:jacket?0.0165f:hoodie?0.0140f:ease,hem,shirtOn?s.hipY-below*H:s.hipY+0.12f*s.T,longSleeves,sleeve,neckR,sailor?4:blazer?3:jacket?2:dress?1:0,low,slot,trim,thick*(jacket?1.6f:1),soft0);
			int tie=sailor||blazer?body.slot(Human3D.look("fabric",r.colour("tiecolor"))):0;
			float hemS=s.hipY-below*H;
			if(sailor)sailorCollar(m,s,s0,key,hem,hemS,ease,trim,body.slot(Human3D.look("fabric",0xF4F4F2)),tie,soft0,low);
			if(blazer)blazerCollar(m,s,s0,key,hem,hemS,trim,body.slot(Human3D.look("fabric",0xF4F4F2)),body.slot(Human3D.look("plain",0xD8B45A)),tie,bottom.equals("skirt"),soft0,low);
			if(hoodie)hood(m,s,s0,key,hem,hemS,trim,body.slot(Human3D.look("fabric",0xF0F0EE)),soft0,low);
		}

		// ---- the head
		headOn(m,s,head,r,skin,hairC,low);

		// ---- motions, as version 1's
		Map<String,Figure3D.Motion> motions=new LinkedHashMap<>();
		float[] lengths=new float[Human3D.MOTIONS.length]; boolean[] loops=new boolean[Human3D.MOTIONS.length];
		HumanMotions mo=new HumanMotions(s.rig,H,s.hipY,s.kneeY,s.ankleY);
		for(int i=0;i<lengths.length;i++){ String n=Human3D.MOTIONS[i]; motions.put(n,mo.motion(n)); lengths[i]=mo.length(n); loops[i]=mo.loops(n); }
		Presets3D.Made made=Figure3D.finish(body,motions,lengths,loops);
		made.handPoses=List.of(Human3D.HAND_POSES);
		made.flat=low;
		made.sockets=new LinkedHashMap<>();
		for(int q=0;q<2;q++){
			String L=Figure3D.SIDES[q]; float sg=q==0?1:-1;
			float[] dir=Figure3D.unit(Figure3D.sub(s.rig.place(L+"MiddleProximal"),s.rig.place(L+"Hand")));
			float[] grip=Figure3D.add(Figure3D.add(new float[3],dir,s.handL*0.62f),v(-sg,0,0),s.handL*0.42f*0.55f);
			made.sockets.put(L+"Hand",Math3D.trs(v(grip[0],grip[1],grip[2]-0.08f*(H/1.7f)),Math3D.quatAxisAngle(1,0,0,90),v(1,1,1)));
		}
		float leg=s.hipY-s.ankleY;
		made.paces=new LinkedHashMap<>();
		made.paces.put("walk",4*leg*(float)Math.sin(Math.toRadians(26))/mo.length("walk"));
		made.paces.put("run",4*leg*(float)Math.sin(Math.toRadians(42))*1.3f/mo.length("run"));
		return made;
	}

	/** how far below the hips a shirt or jacket ends (of a person 1 tall) */
	private static float below(Shape s,String top,String bottom,boolean jacket){
		return s.anime?bottom.equals("skirt")?-0.012f:jacket?0.034f:0.016f:jacket&&!bottom.equals("skirt")?0.045f:bottom.equals("skirt")&&!jacket?-0.026f:0.020f;
	}
	/** the cloth that hangs over trousers and a skirt, or null: none (a cartoon's fits as it is) */
	private static Sculpt3D.Field over(Shape s,String top,String bottom,boolean jacket,boolean hoodie,boolean longSleeves,boolean on){
		return !on||s.anime?null:s.shirt((jacket?0.0165f:hoodie?0.0140f:0.0085f)*s.H,longSleeves,s.hipY-below(s,top,bottom,jacket)*s.H);
	}
	/** cloth kept inside what hangs over it, down to that one's hem and freed below it */
	private static float under(Sculpt3D.Field cloth,Sculpt3D.Field over,float x,float y,float z,float hem,float H){
		float d=cloth.at(x,y,z);
		if(y<hem-0.035f*H||d>0.03f*H)return d;
		float in=over.at(x,Math.max(y,hem+0.002f*H),z)+(z>0?0.0095f:0.0045f)*H; // (before: room for a thigh that lifts)
		return in<=d?d:Sculpt3D.mix(in,d,Sculpt3D.smooth(hem,hem-0.035f*H,y));
	}

	private static Sculpt3D.Surface join(Sculpt3D.Surface a,Sculpt3D.Surface b){
		int m=a.vc;
		for(int i=0;i<b.vc;i++)a.vertex(b.p[i*3],b.p[i*3+1],b.p[i*3+2]);
		for(int t=0;t<b.tc;t++)a.triangle(m+b.tri[t*3],m+b.tri[t*3+1],m+b.tri[t*3+2],b.slot[t]);
		return a;
	}

	/** The surfaces gathered into the figure's mesh, each place with its bones */
	private static final class Model {
		final Figure3D.Body body; final Shape s;
		private final int[] bones=new int[4]; private final float[] weights=new float[4];
		Model(Figure3D.Body body,Shape s){ this.body=body; this.s=s; }
		int vertex(float x,float y,float z,float nx,float ny,float nz){
			return body.b.vertex(x,y,z,nx,ny,nz,(float)(Math.atan2(x,z)/(Math.PI*2))+0.5f,1-y/s.H);
		}
		int add(Sculpt3D.Surface a,Sculpt3D.Blob by,int[] slots){
			MeshBuilder3D b=body.b; int m=body.mark();
			for(int i=0;i<a.vc;i++){
				float x=a.p[i*3],y=a.p[i*3+1],z=a.p[i*3+2];
				int q=vertex(x,y,z,a.n[i*3],a.n[i*3+1],a.n[i*3+2]);
				if(by!=null){ Sculpt3D.weigh(by,x,y,z,0.013f*s.H,bones,weights); body.set(q,bones,weights); }
			}
			for(int t=0;t<a.tc;t++){ b.slot=slots[a.slot[t]]; b.triangle(m+a.tri[t*3],m+a.tri[t*3+1],m+a.tri[t*3+2]); }
			return m;
		}
		/** places since m, made as the bones are at rest, put as the bone is carved */
		void carve(int m,int bone){
			float[] at=s.rig.at.get(bone),w=Math3D.mul(s.carved[bone],Math3D.trs(v(-at[0],-at[1],-at[2]),Math3D.quatIdentity(),v(1,1,1)));
			for(int i=m;i<body.mark();i++){
				float[] p=body.pos(i),q=Math3D.transformPoint(w,p[0],p[1],p[2]),n=body.b.normal(i);
				body.b.setPosition(i,q[0],q[1],q[2]);
				body.b.setNormal(i,w[0]*n[0]+w[4]*n[1]+w[8]*n[2],w[1]*n[0]+w[5]*n[1]+w[9]*n[2],w[2]*n[0]+w[6]*n[1]+w[10]*n[2]);
			}
		}
	}

	// ================================================================== garments

	/** where a neckline lies ({@link #neckAt}): how far above the neck's foot it is at the sides */
	private static float neckHole(Shape s,boolean dress,boolean jacket){ return -(dress?-0.016f:s.anime?jacket?0.006f:0.012f:jacket?-0.004f:0)*s.H; }
	/** down from a plane that slopes from the nape to the front: a line of it goes round the neck like a collar */
	private static float neckAt(Shape s,float x,float y,float z){
		float dz=z-s.lean(y)+0.004f*s.H;
		if(!s.anime){ // close about the neck at the back and the sides, falling to the front
			// (a level line behind, a round one before: both cross the cloth's slope, so the edge is clean)
			float out=x/(s.neckR()+0.020f*s.H),front=Math.min(0.034f,-0.020f+0.044f*out*out);
			return (s.neckBase+Sculpt3D.mix(0.024f,front,Sculpt3D.smooth(-0.016f*s.H,0.016f*s.H,dz))*s.H-y)*0.9f;
		}
		// (and no wider than a little past the neck, whatever the shoulders do)
		return -Sculpt3D.melt(-(s.neckBase-0.62f*dz-y)*0.85f,-(Math.abs(x)-s.neckR()-0.024f*s.H)*0.9f,0.03f*s.H);
	}
	/** past the arm's hole of a garment without sleeves: above 0 on the arm's side */
	private static float pastShoulder(Shape s,float x,float y,float z){
		float dy=Math.max(-0.07f*s.H,Math.min(0.03f*s.H,y-s.shY));
		return Math.max(Math.min(Math.abs(x)-(s.sw*0.94f+dy*0.12f),y-(s.shY-0.095f*s.H)),s.pastOnArm(x,y,z,0.075f*s.H,0.058f*s.H));
	}
	/** the same for a dress's armhole: one round line */
	private static float armhole(Shape s,float x,float y,float z){
		float dy=Math.max(-0.07f*s.H,Math.min(0.03f*s.H,y-s.shY));
		float out=Math.abs(x)-(s.sw*(s.anime?0.94f:0.88f)+dy*0.12f),px=Math.abs(x)-(s.sw*0.90f+0.045f*s.H),py=y-(s.shY-(0.050f+0.6f*s.drop())*s.H);
		float a=Math.min(out,py),round=0.052f*s.H-(float)Math.sqrt(px*px+py*py);
		return Math.max(Math.max(a,round),s.pastOnArm(x,y,z,0.070f*s.H,0.075f*s.H));
	}
	/**
	 * A garment for the upper body. Kind 0: a shirt with a round neck and its band; 1: a dress's bodice, no sleeves; 2: a
	 * jacket, open down the front with lapels
	 */
	private static void garment(Model m,Shape s,Shape s0,String key,float ease,float hem0,float hem,boolean longSleeves,float sleeve,float neckR,int kind,boolean low,int slot,int trim,float thick,float soft0){
		float H0=s0.H;
		Sculpt3D.Blob b0=s0.shirt(ease*H0,longSleeves,hem0,kind==1),b=s.shirt(ease*s.H,longSleeves,hem,kind==1);
		Sculpt3D.Field c=folds(b,s,kind==1?0.0008f:kind==2?0.0022f:0.0018f,false);
		Sculpt3D.Surface n=net(key,()->{
			float reach=s0.at.get("leftHand")[0]+0.05f*H0;
			if(!longSleeves)reach=s0.at.get("leftLowerArm")[0]+0.02f*H0;
			float low0=Math.min(hem0,longSleeves?s0.at.get("leftHand")[1]:hem0)-0.05f*H0;
			Sculpt3D.Surface o=Sculpt3D.net(b0,v(-reach,low0,-0.16f*H0),v(reach,s0.neckBase+0.09f*H0,0.17f*H0),(s0.anime?0.0205f:0.0175f)*H0*(low?s0.anime?1.8f:2.1f:1)).even(2);
			o.drop((x,y,z)->hem0+(kind==1?0:0.008f*H0*(float)Math.cos(x/(0.09f*H0)))-y);
			o.drop((x,y,z)->sleeve==0?armhole(s0,x,y,z):s0.pastOnArm(x,y,z,sleeve,0.066f*H0));
			o.drop((x,y,z)->neckR-neckAt(s0,x,y,z));
			if(kind==3){ // a blazer: closed below its lapels
				o.drop((x,y,z)->Math.min(lapelGap(s0,y)-Math.abs(x),Math.min(y-lapelFoot(s0),z-0.02f*H0)));
				o.paint((x,y,z)->s0.pastOnArm(x,y,z,sleeve-0.022f*H0,0.066f*H0),1);
			}else if(kind==2){
				// open at the front: a gap that widens up to the lapels
				o.drop((x,y,z)->{
					float t=(y-hem0)/(s0.shY-hem0);
					float gap=(0.017f+0.008f*t+0.040f*Sculpt3D.smooth(0.42f,0.95f,t))*H0;
					return z<0.02f*H0?-0.05f*H0:gap-Math.abs(x);
				});
				o.paint((x,y,z)->{
					float t=(y-hem0)/(s0.shY-hem0);
					float gap=(0.017f+0.008f*t+0.040f*Sculpt3D.smooth(0.42f,0.95f,t))*H0,w=0.030f*H0*Sculpt3D.smooth(0.44f,0.62f,t);
					float lapel=z<0.0f?-0.05f*H0:w<=0.0005f*H0?-0.01f*H0:gap+w-Math.abs(x);
					return Math.max(lapel,neckR+0.016f*H0-neckAt(s0,x,y,z));
				},1);
				o.paint((x,y,z)->s0.pastOnArm(x,y,z,sleeve-0.022f*H0,0.066f*H0),1);
			}else{
				if(kind!=4)o.paint((x,y,z)->neckR+(kind==1?0.006f:0.0095f)*H0-neckAt(s0,x,y,z),1);
				if(kind!=1)o.paint((x,y,z)->s0.pastOnArm(x,y,z,sleeve-0.013f*H0,0.066f*H0),1);
			}
			return o.tidy();
		});
		Sculpt3D.Surface o=lit(Sculpt3D.refit(n,b0,b,c,n.cell,soft0),s);
		if(kind!=1){ // the neck's edge turned in as far as the neck: no outline of the far side seen through it
			boolean[] neck=new boolean[n.vc]; // (chosen on the net: the same edges on every body)
			for(int i=0;i<n.vc;i++){ float x=n.p[i*3],y=n.p[i*3+1],z=n.p[i*3+2]; neck[i]=y>s0.shY-0.055f*H0&&neckAt(s0,x,y,z)<neckR+0.012f*H0; }
			o.hemOn((kind==2||kind==3?ease-0.0065f:s.anime?ease+0.014f:ease+0.004f)*s.H,(v,w)->neck[v]&&neck[w]);
			o.hemOn(thick,(v,w)->v<neck.length&&w<neck.length&&!(neck[v]&&neck[w]));
		}else o.hem(thick,null);
		m.add(o,b,new int[]{slot,trim});
	}

	// ================================================================== collars, ties and a hood

	/** A piece of cloth laid on a garment: what of a shirt a little wider (`by`) lies where `in` is above 0; painted from 0 to 1 where `line` is within its width */
	private static void piece(Model m,Shape s,Shape s0,String key,float ease,float by,float hem0,float hem,Sculpt3D.Field in,Sculpt3D.Field line,float width,int slot,int slot2,float soft0,boolean low){
		float H0=s0.H;
		Sculpt3D.Blob b0=s0.shirt((ease+by)*H0,true,hem0),b=s.shirt((ease+by)*s.H,true,hem);
		Sculpt3D.Surface n=net(key,()->{
			Sculpt3D.Surface o=Sculpt3D.net(b0,v(-0.13f*H0,hem0,-0.16f*H0),v(0.13f*H0,s0.neckBase+0.09f*H0,0.17f*H0),0.0115f*H0*(low?1.8f:1)).even(1);
			o.drop((x,y,z)->-in.at(x,y,z));
			if(line!=null){ o.paint(line,1); o.paint((x,y,z)->line.at(x,y,z)-width,0); }
			return o.tidy();
		});
		m.add(lit(Sculpt3D.refit(n,b0,b,b,n.cell,soft0),s).hem(by*0.9f*s.H,null),b,new int[]{slot,slot2});
	}
	/** A small thing (a bow, a tie, a button) pinned to a garment's front at a height, leaning as the cloth does there; its sizes are of a person 1 tall */
	private static void pinned(Model m,Shape s,String key,Sculpt3D.Blob thing,float[] lo,float[] hi,float cell,Sculpt3D.Blob on,float x,float y,float off,int slot,boolean low){
		Sculpt3D.Surface n=net(key,()->Sculpt3D.net(thing,lo,hi,cell*(low?1.6f:1)).even(4).tidy().normals());
		float H=s.H,z=s.lean(y)+Sculpt3D.ray(on,in(s,x,y),0,0,1,0.3f*H);
		float[] g=Figure3D.unit(Sculpt3D.slope(on,x,y,z,0.02f*H)),q=Math3D.quatAxisAngle(1,0,0,(float)Math.toDegrees(-Math.atan2(g[1],Math.max(0.3f,g[2]))));
		Sculpt3D.Surface o=new Sculpt3D.Surface(); o.cell=cell*H; o.n=new float[n.vc*3];
		for(int i=0;i<n.vc;i++){
			float[] p=Math3D.rotate(q,v(n.p[i*3]*H,n.p[i*3+1]*H,(n.p[i*3+2]+off)*H)),w=Math3D.rotate(q,v(n.n[i*3],n.n[i*3+1],n.n[i*3+2]));
			o.vertex(x+p[0],y+p[1],z+p[2]);
			System.arraycopy(w,0,o.n,i*3,3);
		}
		for(int t=0;t<n.tc;t++)o.triangle(n.tri[t*3],n.tri[t*3+1],n.tri[t*3+2],0);
		int from=m.add(o,null,new int[]{slot}),bone=s.b(y>s.hipY+0.80f*s.T?"upperChest":"chest");
		for(int i=from;i<m.body.mark();i++)m.body.set(i,bone,bone,0);
	}
	private static float[] in(Shape s,float x,float y){ return v(x,y,s.lean(y)); }
	private static Sculpt3D.Blob bow(){
		Sculpt3D.Blob b=new Sculpt3D.Blob(); float[] up={0,1,0};
		b.lump(v(0,0,0.003f),0.0068f,0.0072f,0.0060f,0,0);
		for(int g=-1;g<=1;g+=2){
			b.limb(v(g*0.005f,0,0),v(g*0.028f,0.004f,0),0.0050f,0.0130f,up,1,0.42f,0.002f,0);
			b.limb(v(g*0.003f,-0.004f,-0.001f),v(g*0.015f,-0.044f,-0.001f),0.0040f,0.0084f,X,1,0.55f,0.002f,0);
		}
		return b;
	}
	private static Sculpt3D.Blob necktie(){
		Sculpt3D.Blob b=new Sculpt3D.Blob();
		b.limb(v(0,0.004f,0.002f),v(0,-0.008f,0.002f),0.0092f,0.0062f,X,1,0.60f,0,0);
		b.limb(v(0,-0.006f,0.001f),v(0,-0.100f,0),0.0062f,0.0128f,X,1,0.42f,0.002f,0);
		b.limb(v(0,-0.100f,0),v(0,-0.116f,0),0.0122f,0.0030f,X,1,0.42f,0.002f,0);
		return b;
	}
	private static Sculpt3D.Blob knob(){ Sculpt3D.Blob b=new Sculpt3D.Blob(); b.lump(v(0,0,0),0.0060f,0.0060f,0.0028f,0,0); return b; }

	/** A sailor's collar: a V before, a square behind, a white line along its edge; a bow where it meets */
	private static void sailorCollar(Model m,Shape s,Shape s0,String key,float hem0,float hem,float ease,int slot,int white,int tie,float soft0,boolean low){
		float H0=s0.H,foot=s0.shY-0.105f*H0,wide=s0.sw*0.86f,at=s0.neckR()+0.006f*H0,nr=neckHole(s0,false,false);
		Sculpt3D.Field edge=(x,y,z)->{ // how far in from its outer edge
			float t=Math.max(0,Math.min(1.1f,(y-foot)/(s0.shY-foot))),ax=Math.abs(x);
			float front=Sculpt3D.mix(0.020f*H0,wide,t)-ax,back=Math.min(wide-ax,y-(s0.shY-0.090f*H0));
			return Sculpt3D.mix(back,front,Sculpt3D.smooth(-0.012f*H0,0.012f*H0,z));
		};
		piece(m,s,s0,key+"sailor",ease,0.0050f,hem0,hem,(x,y,z)->{
			float t=Math.max(0,Math.min(1.1f,(y-foot)/(s0.shY-foot)));
			float inner=z<0?0.05f*H0:Math.min(Math.abs(x)-Sculpt3D.mix(0,at,t),y-foot);
			return Math.min(Math.min(edge.at(x,y,z),inner),neckAt(s0,x,y,z)-nr);
		},(x,y,z)->edge.at(x,y,z)-0.0065f*H0,0.0038f*H0,slot,white,soft0,low);
		pinned(m,s,"bow|"+low,bow(),v(-0.05f,-0.06f,-0.012f),v(0.05f,0.022f,0.016f),0.0036f,s.shirt((ease+0.005f)*s.H,true,hem),0,s.shY-0.104f*s.H,0.004f,tie,low);
	}
	/** where a blazer's lapels begin, and how far apart they are above */
	private static float lapelFoot(Shape s){ return s.shY-0.150f*s.H; }
	private static float lapelGap(Shape s,float y){ return Sculpt3D.mix(0,s.neckR()+0.010f*s.H,Math.max(0,Math.min(1.1f,(y-lapelFoot(s))/(s.shY-lapelFoot(s))))); }
	/** A blazer's lapels with their notch, its collar, buttons, the shirt's collar and a tie (with a skirt: a bow) */
	private static void blazerCollar(Model m,Shape s,Shape s0,String key,float hem0,float hem,int slot,int white,int brass,int tie,boolean ribbon,float soft0,boolean low){
		float H0=s0.H,foot=lapelFoot(s0),nr=neckHole(s0,false,true),ni=neckHole(s0,false,false);
		piece(m,s,s0,key+"lapel",0.0165f,0.0045f,hem0,hem,(x,y,z)->{
			float t=(y-foot)/(s0.shY-foot),ax=Math.abs(x),gap=lapelGap(s0,y),w=0.038f*Sculpt3D.smooth(-0.04f,0.60f,t)*H0,n=neckAt(s0,x,y,z);
			float front=Math.min(Math.min(ax-gap,gap+w-ax),y-foot);
			float notch=Math.max(gap+w*0.50f-ax,Math.abs(y-(foot+0.70f*(s0.shY-foot))-0.25f*(ax-gap))-0.0035f*H0);
			front=Math.min(front,notch);
			float behind=Sculpt3D.melt(nr+0.030f*H0-n,s0.neckR()+0.044f*H0-ax,0.012f*H0); // (round the neck, not out along the shoulders)
			return Math.min(Sculpt3D.mix(s0.anime?nr+0.030f*H0-n:behind,front,Sculpt3D.smooth(-0.016f*H0,0.012f*H0,z)),n-nr);
		},null,0,slot,slot,soft0,low);
		piece(m,s,s0,key+"collar",0.0075f,0.0050f,s0.hipY+0.05f*s0.T,s.hipY+0.05f*s.T,(x,y,z)->{
			float n=neckAt(s0,x,y,z)-ni,d=Math.min(n,0.024f*H0-n);
			return z<0?d:Math.min(d,Math.abs(x)-0.75f*n+0.0005f*H0);
		},null,0,white,white,soft0,low);
		Sculpt3D.Blob in=s.shirt(0.0125f*s.H,true,s.hipY+0.05f*s.T),out=s.shirt(0.0165f*s.H,true,hem);
		if(ribbon)pinned(m,s,"bow|"+low,bow(),v(-0.05f,-0.06f,-0.012f),v(0.05f,0.022f,0.016f),0.0036f,in,0,s.shY-0.020f*s.H,0.006f,tie,low);
		else pinned(m,s,"tie|"+low,necktie(),v(-0.02f,-0.125f,-0.012f),v(0.02f,0.018f,0.014f),0.0036f,in,0,s.shY-0.016f*s.H,0.006f,tie,low);
		for(int i=0;i<2;i++)pinned(m,s,"knob|"+low,knob(),v(-0.010f,-0.010f,-0.006f),v(0.010f,0.010f,0.006f),0.0024f,out,0,lapelFoot(s)-(0.003f+0.042f*i)*s.H,0.001f,brass,low);
	}
	private static Sculpt3D.Blob hoodOf(Shape s,Sculpt3D.Blob on){
		Sculpt3D.Blob b=new Sculpt3D.Blob(); float H=s.H,y=s.neckBase,n=s.neckR(); int up=s.b("upperChest");
		b.lump(s.in(0,y-0.012f*H,-n-0.026f*H),n+0.026f*H,0.040f*H,0.026f*H,0,up);
		b.lump(s.in(0,y-0.040f*H,-n-0.030f*H),n+0.006f*H,0.034f*H,0.020f*H,0.02f*H,up);
		for(int g=-1;g<=1;g+=2){
			float yf=y-0.040f*H,zf=Sculpt3D.ray(on,s.in(g*0.014f*H,yf,0),0,0,1,0.3f*H);
			float[] p0=s.in(g*(n+0.014f*H-s.drop()*0.45f*H),y+(0.004f-s.drop()*0.3f)*H,-0.030f*H),p1=s.in(g*(n+0.015f*H),y-0.010f*H,0.012f*H),p2=s.in(g*0.013f*H,yf,zf-0.001f*H);
			b.limb(p0,p1,0.021f*H,0.0200f*H,0.014f*H,up);
			b.limb(p1,p2,0.0195f*H,0.0130f*H,0.010f*H,up);
		}
		b.hollow(s.in(0,y+0.034f*H,-n-0.008f*H),n+0.010f*H,0.040f*H,0.026f*H,0.008f*H);
		return b;
	}
	/** A hood lying on the back, its strings, and a pocket across the front */
	private static void hood(Model m,Shape s,Shape s0,String key,float hem0,float hem,int slot,int white,float soft0,boolean low){
		float H0=s0.H; Sculpt3D.Blob on0=s0.shirt(0.014f*H0,true,hem0),on=s.shirt(0.014f*s.H,true,hem),h0=hoodOf(s0,on0),h=hoodOf(s,on);
		Sculpt3D.Surface n=net(key+"hood",()->Sculpt3D.net(h0,v(-0.12f*H0,s0.neckBase-0.12f*H0,-0.17f*H0),v(0.12f*H0,s0.neckBase+0.06f*H0,0.15f*H0),0.0125f*H0*(low?1.8f:1)).even(2).tidy());
		m.add(lit(Sculpt3D.refit(n,h0,h,h,n.cell,soft0),s),h,new int[]{slot});
		float bottom=hem0+0.028f*H0,top=bottom+0.062f*H0;
		piece(m,s,s0,key+"pocket",0.014f,0.0045f,hem0,hem,(x,y,z)->z<0.02f*H0?-0.05f*H0:Math.min(Math.min(y-bottom,top-y),0.064f*H0-0.55f*Math.max(0,y-bottom-0.012f*H0)-Math.abs(x)),null,0,slot,slot,soft0,low);
		Sculpt3D.Blob string=new Sculpt3D.Blob(); string.limb(v(0,0,0),v(0,-0.052f,0),0.0024f,0.0024f,0,0); string.lump(v(0,-0.054f,0),0.0034f,0.0050f,0.0034f,0.001f,0);
		for(int g=-1;g<=1;g+=2)pinned(m,s,"string|"+low,string,v(-0.006f,-0.063f,-0.006f),v(0.006f,0.006f,0.006f),0.0028f,on,g*0.016f*s.H,s.neckBase-0.050f*s.H,0.0035f,white,low);
	}

	/** A skirt: pleats opening toward the hem, going with the thighs */
	private static void skirt(Model m,Shape s,int slot,boolean dress,boolean low,Sculpt3D.Field over,float hem){
		MeshBuilder3D b=m.body.b; Figure3D.Body body=m.body;
		int cols=low?16:48,rows=low?5:9,hips=s.b("hips"),spine=s.b("spine"),left=s.b("leftUpperLeg"),right=s.b("rightUpperLeg");
		float deep=s.anime?0.080f:0.066f;
		float H=s.H,y0=s.hipY+(dress?0.24f:0.235f)*s.T,y1=s.kneeY+(s.hipY-s.kneeY)*(dress?0.02f:0.14f);
		float w0=Math.max(s.waistW(),s.hw*(0.86f-0.16f*s.fem))+0.010f*H,d0=Math.max(s.hw*(0.66f-0.06f*s.fem),s.waistW()*(0.70f+0.12f*s.build))+0.010f*H;
		float wh=s.hw*1.04f+0.012f*H,dh=s.hw*(0.86f-0.10f*s.fem)+0.012f*H,w1=s.hw*1.50f+0.022f*H,d1=s.hw*1.34f+0.022f*H;
		if(!s.anime){ w1=s.hw*(dress?1.40f:1.32f)+0.017f*H; d1=s.hw*(dress?1.14f:1.02f)+0.015f*H; }
		for(int in=0;in<2;in++){
			int first=body.mark();
			for(int k=0;k<rows;k++){
				float t=(float)k/(rows-1),y=y0+(y1-y0)*t,hipT=(y0-s.hipY)/(y0-y1);
				float rx,rz;
				if(t<hipT){ float q=Sculpt3D.smooth(0,hipT,t); rx=Sculpt3D.mix(w0,wh,q); rz=Sculpt3D.mix(d0,dh,q); }
				else{ float q=(t-hipT)/(1-hipT); rx=Sculpt3D.mix(wh,w1,q); rz=Sculpt3D.mix(dh,d1,q); }
				for(int i=0;i<=cols;i++){
					double a=Math.PI*2*i/cols;
					float sn=(float)Math.sin(a),cs=(float)Math.cos(a);
					float pleat=(low?0:deep)*Sculpt3D.smooth(hipT*0.6f,1,t)*(float)Math.sin(a*12+0.35*Math.sin(a*3));
					float rr=1+pleat-(in==1?0.004f*H/rx:0),slope=(w1-wh)/(y0-y1);
					float dp=12*(low?0:deep)*Sculpt3D.smooth(hipT*0.6f,1,t)*(float)Math.cos(a*12+0.35*Math.sin(a*3));
					// the normal: out, turned by the pleat's slope
					float nx=sn*rz-cs*dp*rx,nz=cs*rx+sn*dp*rz,l=(float)Math.sqrt(nx*nx+nz*nz),sg=in==1?-1:1;
					float loose=(low?0.085f:0.045f)*H; // (as far down as the next row)
					if(over!=null&&y>hem-loose){ // under the shirt as far as its hem, whatever the numbers
						float gap=((in==1?0.0075f:0.0045f)+(low?0.009f:0))*H,yy=Math.max(y,hem+0.002f*H),free=Sculpt3D.smooth(hem,hem-loose,y);
						float r1=rr;
						for(int g=0;g<30&&over.at(sn*rx*r1,yy,cs*rz*r1-0.003f*H)>-gap;g++)r1-=0.012f;
						rr=Sculpt3D.mix(r1,rr,free);
					}
					int q=m.vertex(sn*rx*rr,y,cs*rz*rr-0.003f*H,sg*nx/l,sg*slope,sg*nz/l);
					float side=Sculpt3D.smooth(-0.55f,0.55f,sn),go=Sculpt3D.smooth(hipT*0.5f,0.75f,t)*0.94f;
					body.set(q,new int[]{t<0.12f?spine:hips,left,right,0},new float[]{1-go,go*side,go*(1-side),0});
				}
			}
			b.slot=slot;
			for(int k=0;k+1<rows;k++)for(int i=0;i<cols;i++){
				int a=first+k*(cols+1)+i,c=a+cols+1;
				if(in==0){ b.triangle(a,c,c+1); b.triangle(a,c+1,a+1); } else { b.triangle(a,c+1,c); b.triangle(a,a+1,c+1); }
			}
		}
	}

	// ================================================================== hands and feet

	private static void hands(Model m,Shape s,boolean low){
		int sides=low?5:6,palm=low?6:10;
		for(int q=0;q<2;q++){
			String L=Figure3D.SIDES[q]; float sg=q==0?1:-1,hl=s.handL,pw=hl*0.42f,rw=s.wristR();
			int hand=s.b(L+"Hand"),start=m.body.mark();
			float[] w=s.rig.place(L+"Hand"),d=Figure3D.unit(Figure3D.sub(s.rig.place(L+"MiddleProximal"),w)),u=v(0,0,1),x=Figure3D.unit(Figure3D.cross(u,d)); // (x: toward the palm or the back)
			float[] inner=v(-sg,0,0);
			if(x[0]*inner[0]<0)x=v(-x[0],-x[1],-x[2]);
			// the palm: from the wrist to the knuckles; half its width and thickness, moved toward the thumb
			float[][] ring={{-0.14f,rw*0.95f/pw,rw*0.68f/pw,0},{-0.03f,rw*1.18f/pw,rw*0.92f/pw,0},{0.06f,rw*1.24f/pw,rw*0.94f/pw,0},{0.15f,0.43f,0.215f,0.02f},{0.28f,0.50f,0.205f,0.02f},{0.42f,0.515f,0.175f,0},{0.52f,0.49f,0.145f,-0.005f},{0.575f,0.42f,0.105f,-0.01f}};
			List<Figure3D.Ring> rs=new ArrayList<>();
			for(float[] a:ring){
				float[] c=Figure3D.add(Figure3D.add(w,d,a[0]*hl),u,a[3]*pw);
				rs.add(new Figure3D.Ring(c,u,x,a[1]*pw,a[2]*pw,hand,hand,0,0));
			}
			Figure3D.loft(m.body,rs,palm,false,true);
			String[] names={"Index","Middle","Ring","Little","Thumb"};
			float[] wide={0.118f,0.122f,0.116f,0.102f,0.140f};
			for(int i=0;i<5;i++){
				String[] seg=i==4?new String[]{"ThumbMetacarpal","ThumbProximal","ThumbDistal"}:new String[]{names[i]+"Proximal",names[i]+"Intermediate",names[i]+"Distal"};
				float[] p0=s.rig.place(L+seg[0]),p1=s.rig.place(L+seg[1]),p2=s.rig.place(L+seg[2]);
				float[] fd=Figure3D.unit(Figure3D.sub(p1,p0));
				float tip=Figure3D.lengthOf(Figure3D.sub(p2,p1))*(i==4?0.95f:0.88f),r=wide[i]*pw;
				int b0=s.b(L+seg[0]),b1=s.b(L+seg[1]),b2=s.b(L+seg[2]);
				float[][] ax=Figure3D.across(fd,u);
				List<Figure3D.Ring> f=new ArrayList<>();
				float back=i==4?0.05f*hl:0.05f*hl;
				Object[][] k={{Figure3D.add(p0,fd,-back),i==4?1.45f:0.95f,hand,b0,0.0f},{Figure3D.add(p0,fd,i==4?0.3f*r:0.4f*r),i==4?1.40f:1.04f,hand,b0,0.75f},{Figure3D.lerp(p0,p1,0.62f),i==4?1.08f:0.98f,b0,b1,0.06f},
					{p1,1.02f,b0,b1,0.5f},{Figure3D.lerp(p1,p2,0.5f),0.93f,b1,b2,0.06f},{p2,0.95f,b1,b2,0.5f},{Figure3D.add(p2,fd,tip*0.55f),0.88f,b2,b2,0f},{Figure3D.add(p2,fd,tip*0.88f),0.62f,b2,b2,0f},{Figure3D.add(p2,fd,tip),0.25f,b2,b2,0f}};
				for(Object[] a:k){ float rr=(Float)a[1]*r; f.add(new Figure3D.Ring((float[])a[0],ax[0],ax[1],rr,rr*0.92f,(Integer)a[2],(Integer)a[3],(Float)a[4],0)); }
				Figure3D.loft(m.body,f,sides,false,true);
			}
			m.carve(start,hand);
		}
	}

	/** how thick a shoe's sole is (of a person 1 tall) */
	private static final float SOLE=0.0175f;
	/** Shoes with soles, boots, or bare feet with toes */
	private static void feet(Model m,Shape s,Shape s0,String key,String shoes,int shoeC,int sock,boolean long_,boolean low){
		boolean bare=shoes.equals("none"),boots=shoes.equals("boots");
		int upper=bare?sock:m.body.slot(Human3D.look("leather",shoeC)),sole=bare?sock:m.body.slot(Human3D.look("plain",boots?Sculpt3D.shade(shoeC,0.45f):lum(shoeC)>150?0x8A7A66:0xE4E0D8));
		boolean laced=!bare&&!boots&&long_&&!low&&!s.anime;
		int lace=laced?m.body.slot(Human3D.look("fabric",Sculpt3D.blend(shoeC,0xFFFFFF,0.28f))):0;
		Sculpt3D.Blob b0=foot(s0,"left",bare,boots),b=foot(s,"left",bare,boots),r=foot(s,"right",bare,boots);
		float H0=s0.H,H=s.H;
		Sculpt3D.Field f0=ground(b0,H0,bare,s0.anime);
		Sculpt3D.Surface n=net(key+"foot",()->{
			float x=s0.rig.place("leftFoot")[0],c=(bare?0.0095f:s0.anime?0.0125f:0.0108f)*H0*(low?1.8f:1);
			Sculpt3D.Surface o=Sculpt3D.net(f0,v(x-0.055f*H0,-0.012f*H0,-0.065f*H0),v(x+0.055f*H0,(boots?0.215f:0.10f)*H0,0.155f*H0),c).even(2);
			if(!bare)o.paint((px,y,z)->(s0.anime?0.0125f:SOLE+0.0020f)*H0-y,1);
			o.drop((px,y,z)->y-(boots?0.185f+0.012f*(float)Math.cos((z)/(0.03f*H0)):bare?0.060f:(long_?0.072f:s0.anime?0.054f:0.051f)-(long_||s0.anime?0.10f:0.07f)*(z/H0))*H0);
			return o.tidy();
		});
		for(int q=0;q<2;q++){
			String L=Figure3D.SIDES[q];
			int start=m.body.mark();
			Sculpt3D.Surface a=n;
			if(q==1){ // the other foot: turned over
				a=new Sculpt3D.Surface(); a.cell=n.cell; a.field=n.field;
				for(int i=0;i<n.vc;i++)a.vertex(-n.p[i*3],n.p[i*3+1],n.p[i*3+2]);
				for(int t=0;t<n.tc;t++)a.triangle(n.tri[t*3],n.tri[t*3+2],n.tri[t*3+1],n.slot[t]);
			}
			Sculpt3D.Blob from=q==0?b0:foot(s0,"right",bare,boots),to=q==0?b:r;
			Sculpt3D.Surface o=Sculpt3D.refit(a,from,to,ground(to,H,bare,s.anime),n.cell*H/H0,0.012f*H0).normals();
			if(!bare)o.hem(0.005f*H,null);
			m.add(o,to,new int[]{upper,sole});
			if(laced)for(int k=0;k<4;k++){ // laces across the instep
				float z=(0.018f+0.0125f*k)*s.footL/0.15f,wide=(0.0125f+0.0012f*k)*H; int foot=s.b(L+"Foot");
				List<Figure3D.Ring> rs=new ArrayList<>();
				for(int i=0;i<5;i++){
					float x=s.rig.place(L+"Foot")[0]+(i-2)*0.5f*wide,y=0.02f*H+Sculpt3D.ray(to,v(x,0.02f*H,z+(i-2)*(k%2==0?1:-1)*0.0012f*H),0,1,0,0.1f*H)+0.0006f*H;
					rs.add(new Figure3D.Ring(v(x,y,z+(i-2)*(k%2==0?1:-1)*0.0012f*H),v(0,1,0),v(0,0,1),0.0016f*H,0.0021f*H,foot,foot,0,lace));
				}
				Figure3D.loft(m.body,rs,5,true,true);
			}
			if(!s.anime)for(int i=start;i<m.body.mark();i++){ float[] p=m.body.pos(i); m.body.b.setPosition(i,p[0],p[1],p[2]-0.008f*H); } // (under the shins: see the bones)
			m.carve(start,s.b(L+"Foot"));
		}
	}
	private static int lum(int c){ return ((c>>16&255)*3+(c>>8&255)*6+(c&255))/10; }
	/** flat underneath; a shoe's sole a little wider than what is above it */
	private static Sculpt3D.Field ground(Sculpt3D.Blob b,float H,boolean bare,boolean anime){
		float at=anime?0.0128f:SOLE;
		return (x,y,z)->{
			float d=b.at(x,y,z);
			if(!bare)d-=0.0028f*H*(1-Sculpt3D.smooth((at-0.0023f)*H,(at+0.0022f)*H,y));
			float g=0.0008f*H-y,k=0.009f*H;
			return -Sculpt3D.melt(-d,-g,k);
		};
	}
	private static Sculpt3D.Blob foot(Shape s,String L,boolean bare,boolean boots){
		Sculpt3D.Blob b=new Sculpt3D.Blob();
		float H=s.H,sg=L.equals("left")?1:-1,x=s.rig.place(L+"Foot")[0],l=s.footL/0.15f,w=(0.94f+0.12f*s.build)*(1.12f-0.12f*s.f)*H,e=bare?0:0.0035f*H; // (l: lengths, w: widths)
		int ft=s.b(L+"Foot"),toes=s.b(L+"Toes"),leg=s.b(L+"LowerLeg");
		float ra=s.ankleR();
		b.lump(v(x,0.024f*H,-0.024f*l),0.023f*w+e,0.027f*H+e,0.027f*l+e,0,ft);
		b.limb(v(x,0.022f*H,-0.020f*l),v(x+sg*0.002f*w,0.017f*H,0.055f*l),0.021f*w+e,0.019f*w+e,X,1.10f,0.95f,0.02f*H,ft);
		b.limb(v(x,0.050f*H,-0.004f*l),v(x-sg*0.002f*w,0.026f*H,0.058f*l),0.022f*w+e,0.014f*w+e,X,1.0f,0.95f,0.025f*H,ft);
		b.lump(v(x+sg*0.001f*w,0.016f*H,0.070f*l),0.0335f*w+e,0.018f*H+e,0.030f*l+e,0.02f*H,toes);
		if(bare){
			float[][] t={{-0.0215f,0.094f,0.0105f},{-0.0070f,0.0985f,0.0078f},{0.0055f,0.0955f,0.0074f},{0.0165f,0.0895f,0.0070f},{0.0262f,0.0805f,0.0066f}};
			for(float[] a:t)b.limb(v(x+sg*a[0]*w,0.013f*H,(a[1]-0.022f)*l),v(x+sg*a[0]*w,0.0085f*H,a[1]*l),a[2]*w*1.05f,a[2]*w,0.004f*H,toes);
		}else b.lump(v(x-sg*0.002f*w,0.0165f*H,0.090f*l),0.0275f*w+e,0.0175f*H+e,0.024f*l+e,0.02f*H,toes);
		b.limb(v(x,0.045f*H,-0.007f*H),v(x,0.085f*H,-0.006f*H),ra*(boots?1.45f:s.anime?1.10f:1.04f)+(boots||s.anime?1:0.6f)*e,ra*(boots?1.42f:s.anime?1.02f:1.0f)+(boots||s.anime?1:0.4f)*e,0.018f*H,boots?leg:ft);
		if(boots)b.limb(v(x,0.08f*H,-0.006f*H),v(x,0.22f*H,-0.008f*H),ra*1.40f+e,Math.max(ra*1.75f,s.kneeR()*1.22f)+e*1.6f,0.015f*H,leg);
		else b.limb(v(x,0.085f*H,-0.006f*H),v(x,0.10f*H,-0.006f*H),ra*0.98f+e,ra*0.98f+e,0.01f*H,leg);
		return b;
	}

	// ================================================================== the head put on

	/** z moved that way until the place is so far out of the back */
	private static float clear(Sculpt3D.Blob back,float x,float y,float z,float way,float keep,float H){
		for(int g=0;g<24;g++){ float d=back.at(x,y,z); if(d>=keep)break; z+=way*Math.max(0.002f*H,(keep-d)*0.8f); }
		return z;
	}
	private static void headOn(Model m,Shape s,Head3D.Parts h,Recipe3D r,int skin,int hairC,boolean low){
		Figure3D.Body body=m.body; MeshBuilder3D b=body.b;
		int iris=r.colour("eyecolor"),hatC=r.colour("hatcolor");
		int[] slots=new int[Head3D.SLOTS]; java.util.Arrays.fill(slots,-1);
		String[] looks=new String[Head3D.SLOTS];
		int lip=s.anime?Sculpt3D.blend(skin,0xB04848,0.30f):Sculpt3D.blend(skin,0xDC6058,0.26f-0.08f*s.look.child+0.24f*s.look.fem);
		looks[Head3D.LIP]=Human3D.look("skin",lip);
		looks[Head3D.HAIR]=Human3D.look("hair",hairC); looks[Head3D.HAIR_DARK]=Human3D.look("hair",Sculpt3D.shade(hairC,0.80f));
		looks[Head3D.WHITE]="figure/eye"; looks[Head3D.PUPIL]="figure/pupil"; looks[Head3D.MOUTH]="figure/mouth";
		looks[Head3D.IRIS]=Human3D.look("figure/iris",Sculpt3D.shade(iris,1.12f)); looks[Head3D.IRIS_DARK]=Human3D.look("figure/iris",Sculpt3D.shade(iris,0.45f));
		looks[Head3D.LASH]=Human3D.look("figure/iris",Sculpt3D.blend(Sculpt3D.shade(hairC,0.35f),0x18100C,0.5f));
		looks[Head3D.BROW]=Human3D.look("figure/brow",Sculpt3D.shade(hairC,0.82f+0.18f*s.look.fem));
		looks[Head3D.HAT]=Human3D.look("cloth",hatC); looks[Head3D.HAT2]=Human3D.look("cloth",Sculpt3D.shade(hatC,0.62f));
		if(s.anime){
			looks[Head3D.LIP]=Human3D.look("figure/brow",0xD8706A);
			looks[Head3D.IRIS]=Human3D.look("figure/iris",iris); looks[Head3D.IRIS_DARK]=Human3D.look("figure/iris",Sculpt3D.blend(Sculpt3D.shade(iris,0.42f),0x201838,0.25f));
			looks[Head3D.IRIS_LIGHT]=Human3D.look("figure/iris",Sculpt3D.blend(iris,0xFFFFFF,0.50f));
			looks[Head3D.SKIN_PLAIN]=Human3D.look("figure/skin",skin);
			looks[Head3D.HAIR_LIGHT]=Human3D.look("hair",Sculpt3D.blend(hairC,0xFFFFFF,0.34f));
			looks[Head3D.BROW]=Human3D.look("figure/brow",Sculpt3D.shade(hairC,0.62f));
		}
		looks[Head3D.GLASSES]="plastic/black"; looks[Head3D.TIE]=Human3D.look("fabric",r.colour("topcolor"));
		int head=s.b("head"),neck=s.b("neck"),upper=s.b("upperChest"),le=s.b("leftEye"),re=s.b("rightEye");
		float hd=s.hd; float[] c=s.headC;
		Head3D.Look look=s.look;
		int first=body.mark();
		// (hanging hair keeps clear of the back and the shoulders)
		Sculpt3D.Blob back=null;
		int ringOf=-1; float ringBy=0,ringWay=1;
		for(int i=0;i<h.vc;i++){
			float x=h.p[i*3],y=h.p[i*3+1],z=h.p[i*3+2],nx=h.n[i*3],ny=h.n[i*3+1],nz=h.n[i*3+2];
			float[] q; float hang=h.hang[i];
			if(h.with[i]!=0){
				float[] e=look.eye(h.with[i]-1,h);
				float sx=h.with[i]==1?h.ballX:-h.ballX;
				q=v(e[0]+(x-sx)*look.eyes,e[1]+(y-h.ballY)*look.eyes,e[2]+(z-h.ballZ)*look.eyes);
			}else{
				q=look.place(x,y,z);
				if(!s.anime&&hang==0&&z<0){ // the nape's hair drawn in to a thinner neck
					float in=(1-Sculpt3D.smooth(-0.34f,-0.20f,y))*(1-Sculpt3D.smooth(-0.12f,-0.02f,z)),by=1-in*(1-Math.min(1,s.neckR()/(hd*0.236f*(1+0.17f*look.child))));
					q[0]*=by; q[2]=-0.065f+(q[2]+0.065f)*by;
				}
				if(!look.anime&&(look.child>0||look.eyes!=1||look.old>0||look.fem>0)){ // the normal by the way the place beside it goes
					float[] n=Figure3D.unit(v(nx,ny,nz)),t=Figure3D.unit(Figure3D.cross(n,Math.abs(n[1])<0.9f?v(0,1,0):v(1,0,0))),u=Figure3D.cross(n,t);
					float e=0.004f;
					float[] a=look.place(x+t[0]*e,y+t[1]*e,z+t[2]*e),a2=look.place(x-t[0]*e,y-t[1]*e,z-t[2]*e),d=look.place(x+u[0]*e,y+u[1]*e,z+u[2]*e),d2=look.place(x-u[0]*e,y-u[1]*e,z-u[2]*e);
					float[] w=Figure3D.unit(Figure3D.cross(Figure3D.sub(a,a2),Figure3D.sub(d,d2)));
					if(w[0]*n[0]+w[1]*n[1]+w[2]*n[2]<0)w=v(-w[0],-w[1],-w[2]);
					nx=w[0]; ny=w[1]; nz=w[2];
				}
			}
			float X=c[0]+q[0]*hd,Y=c[1]+q[1]*hd,Z=c[2]+q[2]*hd;
			if(hang>0){
				Z+=(s.lean(Math.max(Y,0))-s.lean(c[1]))*hang; // (an old back: the hair goes down it)
				if(back==null)back=s.shirt((r.text("top").matches("jacket|blazer|hoodie")&&!s.anime?0.021f:0.014f)*s.H,true,s.hipY);
				float keep=0.012f*s.H+h.stand[i]*hd;
				float way=z>0.05f?1:-1;
				if(h.ring[i]<0)Z=clear(back,X,Y,Z,way,keep,s.H);
				else{ // a lock's ring as a whole, as far as the place of it that is deepest in (each on its own: a lock pressed flat into the next)
					if(h.ring[i]!=ringOf){
						ringOf=h.ring[i]; ringBy=0;
						float mid=0; int c0=0;
						for(int j=ringOf;j<h.vc&&h.ring[j]==ringOf;j++){ mid+=h.p[j*3+2]; c0++; }
						ringWay=mid/c0>0.05f?1:-1;
						float behind=Sculpt3D.smooth(-0.06f,-0.18f,mid/c0);
						for(int j=ringOf;j<h.vc&&h.ring[j]==ringOf;j++){
							float[] p=look.place(h.p[j*3],h.p[j*3+1],h.p[j*3+2]);
							float jx=c[0]+p[0]*hd,jy=c[1]+p[1]*hd,jz=c[2]+p[2]*hd+(s.lean(Math.max(c[1]+p[1]*hd,0))-s.lean(c[1]))*h.hang[j];
							// (from the collar down: beside the neck there is room)
							float near=Math.max(behind,1-Sculpt3D.smooth(s.neckBase-0.012f*s.H,s.neckBase+0.028f*s.H,jy));
							if(near>0)ringBy=Math.max(ringBy,near*Math.abs(clear(back,jx,jy,jz,ringWay,keep,s.H)-jz));
						}
					}
					Z+=ringWay*ringBy;
				}
			}
			int w=m.vertex(X,Y,Z,nx,ny,nz);
			if(h.with[i]!=0){ int e=h.with[i]==1?le:re; body.set(w,e,e,0); }
			else if(hang>0)body.set(w,new int[]{head,neck,upper,0},hang<0.5f?new float[]{1-hang*2,hang*2,0,0}:new float[]{0,2-hang*2,hang*2-1,0});
			else body.set(w,head,head,0);
		}
		for(int t=0;t<h.tc;t++){
			int sl=h.slot[t];
			if(sl==Head3D.SKIN)slots[sl]=0; else if(slots[sl]<0)slots[sl]=body.slot(looks[sl]);
			b.slot=slots[sl];
			b.triangle(first+h.tri[t*3],first+h.tri[t*3+1],first+h.tri[t*3+2]);
		}
		for(String name:Head3D.EXPRESSIONS){
			Map<Integer,float[]> mv=h.moves.get(name);
			if(mv!=null)for(Map.Entry<Integer,float[]> e:mv.entrySet()){
				int i=e.getKey(); float[] d=e.getValue();
				float[] p=look.place(h.p[i*3],h.p[i*3+1],h.p[i*3+2]),q=look.place(h.p[i*3]+d[0],h.p[i*3+1]+d[1],h.p[i*3+2]+d[2]);
				body.morph(name,first+i,(q[0]-p[0])*hd,(q[1]-p[1])*hd,(q[2]-p[2])*hd);
			}
		}
	}
}
