import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Made figures in the 3D space (3D-MODELER-SPEC-ja.md §5, version 3): a preset model with a skeleton (figure/human,
 * figure/quadruped …) is posed like a glTF model with animations, and on top of its clip it takes an expression (morph
 * weights), hand poses (its finger bones), a gaze (head and eyes turned toward a point, the body not) and the things it holds
 * (a node attached at a bone follows that bone; a hand holding something closes on it).
 */
final class Scene3DFigures {
	private Scene3DFigures(){}

	/** A preset model's skeleton and clips, or null (not a figure) */
	static GltfAnimation rig(ONode3D n){
		if(n.recipe.isEmpty())return null;
		Presets3D.Made m=Scene3DPresets.made(n);
		return m==null?null:m.rig;
	}
	static Presets3D.Made figure(ONode3D n){
		if(n.recipe.isEmpty())return null;
		Presets3D.Made m=Scene3DPresets.made(n);
		return m==null||m.rig==null?null:m;
	}

	// ================================================================== expressions

	/** Japanese names of the expressions (the spec's examples) */
	private static final Map<String,String> EXPRESSION_WORDS=Map.of("まばたき","blink","笑う","smile","口","open","怒る","angry","驚く","surprised");

	/**
	 * An expression as morph weights: "smile,0.8" / "smile 0.8, blink 1" / "smile" (1); null when a name is not the figure's
	 * (the problem in problems[0])
	 */
	static Map<String,Float> expression(Presets3D.Made m,String text,String[] problem){
		Map<String,Float> out=new LinkedHashMap<>();
		if(text==null||text.isBlank())return out;
		String[] items=text.replace(',',' ').trim().split("\\s+");
		for(int i=0;i<items.length;i++){
			String name=items[i].toLowerCase(java.util.Locale.ROOT);
			name=EXPRESSION_WORDS.getOrDefault(name,name);
			float k=1;
			if(i+1<items.length){ try{ k=Float.parseFloat(items[i+1]); i++; }catch(NumberFormatException e){} }
			if(m.morphs==null||!m.morphs.contains(name)){ if(problem!=null)problem[0]=name; return null; }
			out.put(name,Math.max(0,Math.min(1,k)));
		}
		return out;
	}

	// ================================================================== hand poses

	/**
	 * Hand poses by side: "grip" (both), "grip,right", "point,left, open,right"; null when a word is no pose or side
	 * (problem[0])
	 */
	static Map<String,String> handPose(Presets3D.Made m,String text,String[] problem){
		Map<String,String> out=new LinkedHashMap<>();
		if(text==null||text.isBlank())return out;
		String[] items=text.replace(',',' ').trim().toLowerCase(java.util.Locale.ROOT).split("\\s+");
		String pose=null;
		boolean sided=false;
		for(String w:items){
			if(w.equals("left")||w.equals("right")||w.equals("both")){
				if(pose==null){ if(problem!=null)problem[0]=w; return null; }
				if(w.equals("both")){ out.put("left",pose); out.put("right",pose); } else out.put(w,pose);
				sided=true;
			}else{
				if(m.handPoses==null||!m.handPoses.contains(w)){ if(problem!=null)problem[0]=w; return null; }
				if(pose!=null&&!sided){ out.put("left",pose); out.put("right",pose); }
				pose=w; sided=false;
			}
		}
		if(pose!=null&&!sided){ out.put("left",pose); out.put("right",pose); }
		return out;
	}
	/** Each pose's curl of the four fingers (index to little) and the thumb's */
	private static float[] curlOf(String pose){
		switch(pose){
			case "open": return new float[]{0,0,0,0,0};
			case "grip": return new float[]{0.95f,1,1,1.02f,0.9f};
			case "point": return new float[]{0,1,1,1,0.8f};
			case "peace": return new float[]{0,0,1,1,0.8f};
			case "thumbsup": return new float[]{1,1,1,1,-0.2f};
			default: return new float[]{0.18f,0.22f,0.24f,0.26f,0.3f}; // relaxed
		}
	}

	// ================================================================== the adjustment

	/** What changes a figure's clip pose: its expression, hand poses, gaze, the hands that hold something */
	static GltfAnimation.Adjust adjust(ONode3D n,Presets3D.Made m,int clip,float time){
		Map<String,Float> ex=Expressions3D.current(n,m.morphs);
		Map<String,String> hands=handPose(m,n.handPose,null);
		if(hands==null)hands=new LinkedHashMap<>();
		for(ONode3D c:n.children())if(!c.attachBone.isEmpty()){
			String b=c.attachBone;
			for(String side:new String[]{"left","right"})if(b.equals(side+"Hand")||b.startsWith(side)&&b.contains("Hand"))hands.putIfAbsent(side,"grip");
		}
		if(clip<0&&m.handPoses!=null)for(String side:new String[]{"left","right"})hands.putIfAbsent(side,"relaxed"); // (at rest: not stiff)
		Map<String,String> hp=hands;
		float[] gaze=n.gaze==null?null:Math3D.transformPoint(Math3D.invert(n.world()),n.gaze[0],n.gaze[1],n.gaze[2]);
		if((ex==null||ex.isEmpty())&&hp.isEmpty()&&gaze==null)return null;
		List<String> bones=m.bones;
		GltfAnimation rig=m.rig;
		return (t,r,s,w)->{
			if(ex!=null&&w[0]!=null)for(Map.Entry<String,Float> e:ex.entrySet()){ int i=m.morphs.indexOf(e.getKey()); if(i>=0&&i<w[0].length)w[0][i]=e.getValue(); }
			for(Map.Entry<String,String> e:hp.entrySet()){
				Figure3D.Pose p=new Figure3D.Pose(m.skeleton);
				float[] c=curlOf(e.getValue());
				HumanMotions.curl(p,e.getKey(),1,new float[]{c[0],c[1],c[2],c[3]},c[4]);
				for(int b=0;b<bones.size();b++)if(p.turn[b]!=null){
					r[b+1]=Figure3D.turn(p.turn[b]);
				}
			}
			if(gaze!=null){
				int head=bones.indexOf("head");
				if(head>=0){
					// where the head is and how it is turned now (the clip's pose, before the gaze)
					float[][] world=rig.worldsOf(t,r,s);
					float[] hw=world[head+1];
					float[] inv=Math3D.invert(hw);
					float[] d=Math3D.transformPoint(inv,gaze[0],gaze[1],gaze[2]);
					float yaw=(float)Math.toDegrees(Math.atan2(d[0],d[2])),pitch=(float)-Math.toDegrees(Math.atan2(d[1],Math.hypot(d[0],d[2])));
					float hy=Math.max(-70,Math.min(70,yaw*0.8f)),hx=Math.max(-40,Math.min(40,pitch*0.7f));
					r[head+1]=Math3D.quatMul(r[head+1],Math3D.quatMul(Math3D.quatAxisAngle(0,1,0,hy),Math3D.quatAxisAngle(1,0,0,hx)));
					float ey=Math.max(-30,Math.min(30,yaw-hy)),exx=Math.max(-25,Math.min(25,pitch-hx));
					for(String side:new String[]{"leftEye","rightEye"}){
						int e=bones.indexOf(side);
						if(e>=0)r[e+1]=Math3D.quatMul(r[e+1],Math3D.quatMul(Math3D.quatAxisAngle(0,1,0,ey),Math3D.quatAxisAngle(1,0,0,exx)));
					}
				}
			}
		};
	}

	/** A bone's world matrix in the model (its clip pose now, adjusted), or null when the figure has no such bone */
	static float[] bone(ONode3D n,String name){
		Presets3D.Made m=figure(n);
		if(m==null)return null;
		int b=m.bones.indexOf(name);
		if(b<0)return null;
		int clip=n.animation.isEmpty()?-1:m.rig.clip(n.animation);
		float time=n.clipTime(Scene3DPart.poseTime());
		float[][] w=m.rig.worlds(clip,time,adjust(n,m,clip,time));
		float[] at=w[b+1];
		float[] socket=m.sockets==null?null:m.sockets.get(name);
		return socket==null?at:Math3D.mul(at,socket);
	}
	// ================================================================== toon: steps and an outline, for any model

	/** An outline's width (m) and colour (sRGB) from "0.01" / "0.01, 40,20,10"; null when the text is none */
	static float[] outline(String text){
		if(text==null||text.isBlank())return null;
		String[] p=text.replace(" ","").split(",");
		try{
			float w=Float.parseFloat(p[0]);
			if(!(w>0)||w>1)return null;
			if(p.length==1)return new float[]{w,0,0,0};
			if(p.length!=4)return null;
			return new float[]{w,clamp(p[1]),clamp(p[2]),clamp(p[3])};
		}catch(NumberFormatException e){ return null; }
	}
	private static int clamp(String v){ return Math.max(0,Math.min(255,Math.round(Float.parseFloat(v)))); }

	private static final Map<Integer,Render3DScene.Material> OUTLINES=new java.util.HashMap<>();
	/** The outline's material: its colour, unlit, its back faces culled (so only the far side of the shell shows) */
	static Render3DScene.Material outlineMaterial(int rgb){
		synchronized(OUTLINES){
			return OUTLINES.computeIfAbsent(rgb,k->{
				Render3DScene.Material m=new Render3DScene.Material();
				m.baseColor=new float[]{ONode3D.lin(rgb>>16),ONode3D.lin(rgb>>8),ONode3D.lin(rgb),1};
				m.unlit=true; m.noOutline=true;
				return m;
			});
		}
	}
	/**
	 * A mesh with its outline (the inverted hull: every vertex pushed out along its normal by the width, every triangle turned
	 * the other way, in a slot of its own): drawn on the far side of the model it shows as a rim round it, the same with every
	 * renderer, and it follows a pose because it is made from the posed mesh. Triangles whose material is leftOut have
	 * none (a figure's eyes and mouth, what is see-through).
	 */
	static Render3DScene.Mesh withOutline(Render3DScene.Mesh m,Render3DScene.Node r,float width,Render3DScene.Material look){
		int n=m.vertexCount(),t=m.triangleCount();
		float[] pos=java.util.Arrays.copyOf(m.positions,n*6),nrm=java.util.Arrays.copyOf(m.normals,n*6),uv=java.util.Arrays.copyOf(m.uvs,n*4);
		for(int v=0;v<n;v++){
			float nx=m.normals[v*3],ny=m.normals[v*3+1],nz=m.normals[v*3+2];
			pos[(n+v)*3]=m.positions[v*3]+nx*width; pos[(n+v)*3+1]=m.positions[v*3+1]+ny*width; pos[(n+v)*3+2]=m.positions[v*3+2]+nz*width;
			nrm[(n+v)*3]=-nx; nrm[(n+v)*3+1]=-ny; nrm[(n+v)*3+2]=-nz;
		}
		int slot=m.slots.size();
		int[] idx=new int[t*6],slots=new int[t*2];
		System.arraycopy(m.indices,0,idx,0,t*3);
		System.arraycopy(m.triangleSlots,0,slots,0,t);
		int k=t;
		for(int i=0;i<t;i++){
			if(leftOut(r.material(m.triangleSlots[i])))continue;
			idx[k*3]=n+m.indices[i*3]; idx[k*3+1]=n+m.indices[i*3+2]; idx[k*3+2]=n+m.indices[i*3+1];
			slots[k]=slot; k++;
		}
		Render3DScene.Mesh out=new Render3DScene.Mesh(pos,nrm,uv,java.util.Arrays.copyOf(idx,k*3),java.util.Arrays.copyOf(slots,k));
		out.slots.addAll(m.slots); out.slots.add(look);
		return out;
	}

	/** A material whose triangles have no outline: a figure's eyes and mouth, the sky, what is see-through (the shell would show
	 *  through it, all of it in the outline's colour; a model3D's alpha is in its colour alone) or cut out altogether */
	private static boolean leftOut(Render3DScene.Material mt){
		return mt!=null&&(mt.noOutline||mt.blend||mt.sky||mt.baseColor.length>3&&mt.baseColor[3]<(mt.cutout?mt.cutoff:1));
	}
	private static int slotCount(Render3DScene.Node r){ return Math.max(r.mesh.slots.size(),r.overrides==null?0:r.overrides.length); }
	/** Which slots of r's mesh withOutline leaves out, as their materials are now */
	static boolean[] outlineLeftOut(Render3DScene.Node r){
		boolean[] out=new boolean[slotCount(r)];
		for(int i=0;i<out.length;i++)out[i]=leftOut(r.material(i));
		return out;
	}
	/** Whether withOutline would still leave out the slots it did (outlineLeftOut then): asked each frame, nothing is made */
	static boolean outlineFits(Render3DScene.Node r,boolean[] was){
		if(was==null||was.length!=slotCount(r))return false;
		for(int i=0;i<was.length;i++)if(was[i]!=leftOut(r.material(i)))return false;
		return true;
	}

	/** The outline mesh made by withOutline from m brought to m's new pose in place (same arrays: the renderer refills its
	 *  buffers and no new mesh is made each frame, which kept every frame's copy in the GPU cache and the hit-test trees) */
	static void reposeOutline(Render3DScene.Mesh m,Render3DScene.Mesh out,float width){
		int n=m.vertexCount();
		float[] pos=out.positions,nrm=out.normals,mp=m.positions,mn=m.normals;
		System.arraycopy(mp,0,pos,0,n*3);
		System.arraycopy(mn,0,nrm,0,n*3);
		for(int v=0;v<n;v++){
			float nx=mn[v*3],ny=mn[v*3+1],nz=mn[v*3+2];
			pos[(n+v)*3]=mp[v*3]+nx*width; pos[(n+v)*3+1]=mp[v*3+1]+ny*width; pos[(n+v)*3+2]=mp[v*3+2]+nz*width;
			nrm[(n+v)*3]=-nx; nrm[(n+v)*3+1]=-ny; nrm[(n+v)*3+2]=-nz;
		}
		out.moved();
	}

	/** Whether a figure has a bone of that name */
	static boolean hasBone(ONode3D n,String name){
		Presets3D.Made m=figure(n);
		return m!=null&&m.bones.contains(name);
	}
}
