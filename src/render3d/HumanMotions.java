/**
 * The human figure's built-in motions (3D-MODELER-SPEC-ja.md §5.2): made from numbers, not recorded, so they fit every body
 * Human3D makes (the steps' length and the hips' height come from the legs). They play on the spot; a script moves the
 * figure. Turns are degrees about the parent's x (forward swings are negative for legs and arms; leaning forward and bending
 * knees positive), y and z (raising the left arm sideways positive, the right negative).
 */
final class HumanMotions {
	private final float H,lt,ls;
	private final Figure3D.Rig rig;

	HumanMotions(Figure3D.Rig rig,float height,float hipY,float kneeY,float ankleY){
		this.rig=rig; H=height; lt=hipY-kneeY; ls=kneeY-ankleY;
	}

	float length(String name){
		switch(name){
			case "walk": return 1.1f;
			case "run": return 0.7f;
			case "idle": return 3;
			case "jump": return 1.2f;
			case "sit": return 1.2f;
			case "wave": return 1.6f;
			case "point": return 1;
			case "pickup": return 2;
			case "fall": return 1.2f;
			case "swim": return 1.6f;
			case "dance": return 2;
			case "swing": return 0.9f;
			default: return 1;
		}
	}
	boolean loops(String name){
		switch(name){ case "walk": case "run": case "idle": case "wave": case "swim": case "dance": return true; default: return false; }
	}

	Figure3D.Motion motion(String name){
		switch(name){
			case "walk": return (t,p)->{ relaxed(p); gait(p,t,26,40,22,12,4); ground(p); };
			case "run": return (t,p)->{
				relaxed(p); gait(p,t,42,85,40,85,10);
				p.add("spine",10,0,0);
				ground(p);
				p.hips[1]+=0.025f*H*Math.abs(Figure3D.sin(t*2+0.25f)); // (both feet off the ground between steps)
			};
			case "idle": return (t,p)->{
				relaxed(p);
				float b=Figure3D.sin(t);
				p.set("chest",1.5f*b,0,0); p.set("upperChest",1*b,0,0);
				p.set("leftUpperArm",-2,0,2+1.5f*b); p.set("rightUpperArm",-2,0,-2-1.5f*b);
				p.set("leftLowerArm",-8,0,0); p.set("rightLowerArm",-8,0,0);
				p.set("head",-2*b,6*Figure3D.sin(t*0.5f),0);
				p.hips[0]=0.004f*H*Figure3D.sin(t*0.5f);
			};
			case "jump": return (t,p)->{
				relaxed(p);
				float crouch=t<0.25f?Figure3D.ease(t/0.25f):t<0.38f?1-Figure3D.ease((t-0.25f)/0.13f):t<0.78f?0:t<0.88f?Figure3D.ease((t-0.78f)/0.1f)*0.8f:0.8f*(1-Figure3D.ease((t-0.88f)/0.12f));
				legs(p,-55*crouch,95*crouch);
				p.set("spine",25*crouch,0,0);
				float up=t<0.25f?-crouch:Figure3D.ease(Math.min(1,(t-0.25f)/0.15f));
				float arms=t<0.25f?30*crouch:-150*Math.max(0,Math.min(1,(t-0.25f)/0.15f))*(t<0.7f?1:1-Figure3D.ease((t-0.7f)/0.3f));
				p.set("leftUpperArm",arms,0,8); p.set("rightUpperArm",arms,0,-8);
				ground(p);
				if(t>0.32f&&t<0.8f){ float a=(t-0.32f)/0.48f; p.hips[1]+=0.32f*H*4*a*(1-a); }
				if(up<0)p.hips[2]=0;
			};
			case "sit": return (t,p)->{
				relaxed(p);
				float k=Figure3D.ease(t/0.7f);
				legs(p,-88*k,88*k);
				p.set("spine",-4*k,0,0);
				p.set("leftUpperArm",-30*k,0,4); p.set("rightUpperArm",-30*k,0,-4);
				p.set("leftLowerArm",-40*k,0,0); p.set("rightLowerArm",-40*k,0,0);
				p.hips[1]=-lt*k*0.98f; // the seat at the knees' height
				p.hips[2]=-0.03f*H*k;
			};
			case "wave": return (t,p)->{
				relaxed(p);
				p.set("rightUpperArm",0,0,-135);
				p.set("rightLowerArm",0,0,-25+28*Figure3D.sin(t*2));
				p.set("rightHand",0,0,0);
				open(p,"right");
				p.set("leftUpperArm",-2,0,2);
				p.set("head",0,-8,3);
			};
			case "point": return (t,p)->{
				relaxed(p);
				float k=Figure3D.ease(t/0.5f);
				p.set("rightUpperArm",-82*k,0,-6*k);
				p.set("rightLowerArm",-4*k,0,0);
				p.set("rightHand",0,0,0);
				curl(p,"right",k,new float[]{0,1,1,1},0.7f);
				p.set("head",0,-10*k,0);
			};
			case "pickup": return (t,p)->{
				relaxed(p);
				float d=t<0.45f?Figure3D.ease(t/0.45f):t<0.55f?1:1-Figure3D.ease((t-0.55f)/0.45f);
				legs(p,-70*d,110*d);
				p.set("spine",30*d,0,0); p.set("chest",15*d,0,0);
				p.set("rightUpperArm",-55*d,0,-4); p.set("rightLowerArm",-10*d,0,0);
				p.set("leftUpperArm",-20*d,0,6);
				float grip=t<0.45f?0:Figure3D.ease((t-0.45f)/0.1f);
				curl(p,"right",grip,new float[]{1,1,1,1},1);
				ground(p);
			};
			case "fall": return (t,p)->{
				relaxed(p);
				float k=Figure3D.ease(t/0.75f);
				p.set("hips",-84*k,0,0);
				p.set("leftUpperLeg",-12*k,0,0); p.set("rightUpperLeg",-4*k,0,0);
				p.set("leftLowerLeg",20*k,0,0); p.set("rightLowerLeg",8*k,0,0);
				float fl=t<0.5f?Figure3D.sin(t*3):0;
				p.set("leftUpperArm",-60*k,0,40*k+10*fl); p.set("rightUpperArm",-60*k,0,-40*k-10*fl);
				p.set("head",25*k,0,0);
				float hipY=lt+ls+0.045f*H;
				p.hips[1]=(0.09f*H-hipY)*k;
				p.hips[2]=-0.25f*H*k;
			};
			case "swim": return (t,p)->{
				relaxed(p);
				p.set("hips",84,0,0);
				for(int s=0;s<2;s++){
					String L=Figure3D.SIDES[s]; float sg=s==0?1:-1;
					float a=(float)(t+s*0.5f)%1f;
					p.set(L+"UpperArm",-360*a,0,sg*12);
					p.set(L+"LowerArm",a<0.5f?-25:-5,0,0);
					p.set(L+"UpperLeg",14*Figure3D.sin(t*3+s*0.5f),0,0);
					p.set(L+"LowerLeg",10+8*Figure3D.sin(t*3+s*0.5f+0.25f),0,0);
					p.set(L+"Foot",40,0,0);
					open(p,L);
				}
				p.set("head",-20,35*Math.max(0,Figure3D.sin(t)),0);
				p.set("spine",0,8*Figure3D.sin(t),0);
			};
			case "dance": return (t,p)->{
				relaxed(p);
				float beat=Figure3D.sin(t*4);
				float bend=8+8*Math.abs(beat);
				legs(p,-bend,bend*2);
				p.set("spine",0,12*Figure3D.sin(t),8*Figure3D.sin(t*2));
				p.set("leftUpperArm",-30-60*Math.max(0,Figure3D.sin(t*2)),0,30); p.set("rightUpperArm",-30-60*Math.max(0,-Figure3D.sin(t*2)),0,-30);
				p.set("leftLowerArm",-70,0,0); p.set("rightLowerArm",-70,0,0);
				p.set("head",0,15*Figure3D.sin(t*2),-6*beat);
				ground(p);
				p.hips[0]=0.03f*H*Figure3D.sin(t*2);
			};
			case "swing": return (t,p)->{ // a slash with the right hand (a sword in it, held by handPose grip)
				relaxed(p);
				float raise=t<0.4f?Figure3D.ease(t/0.4f):0,cut=t<0.4f?0:t<0.6f?Figure3D.ease((t-0.4f)/0.2f):1-Figure3D.ease((t-0.6f)/0.4f)*0.999f;
				float back=t<0.6f?1:1-Figure3D.ease((t-0.6f)/0.4f);
				float arm=t<0.4f?-150*raise:-150+130*cut;
				if(t>=0.6f)arm=-20*back+(-2)*(1-back);
				p.set("rightUpperArm",arm,0,-15*(t<0.6f?1:back));
				p.set("rightLowerArm",t<0.4f?-50*raise:-50+40*cut*back-10*(1-back),0,0);
				p.set("rightHand",t<0.4f?-30*raise:-30*(1-cut)+20*cut*back,0,0);
				p.set("spine",t<0.4f?-6*raise:-6+20*cut*back,t<0.4f?-15*raise:-15+30*cut*back,0);
				p.set("leftUpperArm",-15,0,10);
				legs(p,-10,15);
				p.set("rightUpperLeg",-25*(t<0.6f?Math.max(raise,cut):back),0,0);
				p.set("rightLowerLeg",20*(t<0.6f?Math.max(raise,cut):back),0,0);
				ground(p);
			};
			default: return (t,p)->relaxed(p);
		}
	}

	// ---- the pieces

	/** Fingers a little curled, arms a little bent: the rest of every motion */
	private static void relaxed(Figure3D.Pose p){
		for(String L:Figure3D.SIDES)curl(p,L,0.22f,new float[]{0.8f,1,1.1f,1.2f},0.3f);
		p.set("leftLowerArm",-6,0,0); p.set("rightLowerArm",-6,0,0);
	}
	private static void open(Figure3D.Pose p,String L){ curl(p,L,0,new float[]{1,1,1,1},0); }
	/** The fingers of a hand curled toward the palm (1: a fist), each finger by its own part, the thumb by its own */
	static void curl(Figure3D.Pose p,String L,float k,float[] each,float thumb){
		float sg=L.equals("left")?-1:1;
		String[] f={"Index","Middle","Ring","Little"};
		for(int i=0;i<4;i++){
			float c=k*each[i];
			p.set(L+f[i]+"Proximal",0,0,sg*80*c);
			p.set(L+f[i]+"Intermediate",0,0,sg*95*c);
			p.set(L+f[i]+"Distal",0,0,sg*60*c);
		}
		p.set(L+"ThumbMetacarpal",0,sg*30*thumb,sg*15*thumb);
		p.set(L+"ThumbProximal",0,sg*25*thumb,sg*20*thumb);
		p.set(L+"ThumbDistal",0,sg*30*thumb,sg*20*thumb);
	}
	/** Both legs: thighs forward by a, knees bent by k, feet kept flat */
	private static void legs(Figure3D.Pose p,float a,float k){
		for(String L:Figure3D.SIDES){ p.set(L+"UpperLeg",a,0,0); p.set(L+"LowerLeg",k,0,0); p.set(L+"Foot",-(a+k),0,0); }
	}
	/** A walking or running step: thighs swing ±a, the swinging knee bends up to k, arms swing ±arm with elbows bent by elbow */
	private static void gait(Figure3D.Pose p,float t,float a,float k,float arm,float elbow,float twist){
		for(int s=0;s<2;s++){
			String L=Figure3D.SIDES[s];
			float ph=t+s*0.5f;
			float thigh=-a*Figure3D.sin(ph);
			float knee=5+k*(float)Math.pow(Math.max(0,Figure3D.cos(ph+0.05f)),1.5);
			p.set(L+"UpperLeg",thigh,0,0);
			p.set(L+"LowerLeg",knee,0,0);
			float foot=-(thigh+knee)*0.6f+(Figure3D.sin(ph)<0?-8*Figure3D.sin(ph):0);
			p.set(L+"Foot",foot,0,0);
			p.set(L+"UpperArm",arm*Figure3D.sin(ph),0,(s==0?1:-1)*3);
			p.set(L+"LowerArm",-elbow-elbow*0.5f*Math.max(0,-Figure3D.sin(ph)),0,0);
		}
		p.set("spine",3,twist*Figure3D.sin(t),0);
		p.set("chest",0,-twist*1.5f*Figure3D.sin(t),0);
		p.set("head",0,twist*0.5f*Figure3D.sin(t),0);
	}
	/** The hips lowered (or raised) so the lowest ankle or toe is on the ground (where it is at rest) */
	private void ground(Figure3D.Pose p){ Figure3D.ground(rig,p,"leftFoot","rightFoot","leftToes","rightToes"); }
}
