import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Models made by presets (3D-MODELER-SPEC-ja.md §2): a model's `recipe` property, and the nodes its parts become. Setting a
 * recipe makes the model's mesh from it (Presets3D) and makes, moves or removes the nodes of its parts (a room's floor and
 * walls, its doors and windows): each part node keeps its part's key (partKey) and takes its mesh from the model's recipe,
 * so only the recipe is saved (M1). What the author gave a part node - its script, its material, whether it is shown, nodes
 * put inside it - stays when the recipe changes (§2.3); a part the new recipe no longer has goes, and its script is kept
 * in the model's orphanScripts.
 */
final class Scene3DPresets {
	private Scene3DPresets(){}

	/** The recipe text a script's value stands for, checked (canonical: every parameter and the seed) */
	static Recipe3D read(String text) throws xTalkException {
		List<String> problems=new ArrayList<>();
		Recipe3D r=Presets3D.recipe(text,problems);
		if(r==null){
			List<String> ids=new ArrayList<>();
			for(Presets3D.Info i:Presets3D.list())ids.add(i.id);
			throw new xTalkException("No such preset: {0}. Use one of: {1}",Recipe3D.idOf(text),String.join(", ",ids));
		}
		return r;
	}

	/** Makes a model what the recipe makes (its first recipe, or another preset: with the preset's material too) */
	static void apply(ONode3D n,String text) throws xTalkException {
		if(n.kind!=ONode3D.MODEL)throw new xTalkException("Only a model3D has a recipe");
		Recipe3D r=onGround(n,read(text));
		Recipe3D old=n.recipe.isEmpty()?null:Presets3D.recipe(n.recipe,null);
		boolean newLook=old==null||!old.kind.id.equals(r.kind.id)||!Presets3D.materialFor(old).equals(Presets3D.materialFor(r));
		n.setRecipeInternal(r.canonical());
		Presets3D.Made made=Presets3D.made(r);
		if(newLook){
			lookInto(n,Presets3D.materialFor(r));
			// water moves (§3.3): a lake slowly, a river along its path
			n.flow=r.kind.id.equals("ground/water")?new float[]{0.02f,0.012f}:r.kind.id.equals("road/river")?new float[]{0,0.12f}:null;
			if(n.flow!=null)Scene3DPart.playing(n);
			if(made.texture!=null){ n.texture="preset"; n.color=0xffffffff; }
			else if(n.texture.equals("preset"))n.texture="";
		}
		if(made.rig!=null&&r.kind.param("style")!=null){ // a figure's style: lowpoly faces; toon steps and an outline
			boolean newStyle=old==null||!old.kind.id.equals(r.kind.id)||!old.text("style").equals(r.text("style"))||Human3D.anime(old)!=Human3D.anime(r);
			boolean toon=r.text("style").equals("toon");
			if(newStyle){ n.flat=made.flat; n.toonSteps=toon?Human3D.toonSteps(r):0; }
			if(newStyle||toon&&!old.text("outline").equals(r.text("outline")))n.outline=toon&&r.number("outline")>0?ONode3D.num(Human3D.outline(r))+", 0,0,0":"";
		}
		syncParts(n,made,old==null?null:Presets3D.made(old));
		n.changed();
	}

	// ================================================================== paths (3D-MODELER-SPEC-ja.md §6.1)

	/**
	 * A recipe whose path has points without a height (x,z): the path made finer (a point every 2 m) and each point put on the
	 * ground under it (the ground models of the node's 3D space, not the node itself; none: y = 0)
	 */
	static Recipe3D onGround(ONode3D n,Recipe3D r){
		Recipe3D.Param path=r.kind.param("path");
		if(path==null||path.kind!=Recipe3D.POINTS||!r.flatPoints("path"))return r;
		float[][] p=r.points("path");
		// corners rounded on the ground's plan first, then points every 2 m on the ground
		if(r.kind.param("corner")!=null)p=Build3D.rounded(p,r.number("corner"));
		java.util.List<float[]> fine=new ArrayList<>();
		for(int i=0;i<p.length;i++){
			if(i>0){
				float dx=p[i][0]-p[i-1][0],dz=p[i][2]-p[i-1][2];
				int steps=(int)Math.min(200,Math.ceil(Math.sqrt(dx*dx+dz*dz)/2));
				for(int k=1;k<steps;k++)fine.add(new float[]{p[i-1][0]+dx*k/steps,0,p[i-1][2]+dz*k/steps});
			}
			fine.add(new float[]{p[i][0],0,p[i][2]});
		}
		float[] w=n.world(),inv=Math3D.invert(w);
		StringBuilder b=new StringBuilder();
		for(float[] q:fine){
			float[] wp=Math3D.transformPoint(w,q[0],0,q[2]);
			float h=groundHeight(n.part(),wp[0],wp[2],n);
			float y=0;
			if(!Float.isNaN(h)&&inv!=null)y=Math3D.transformPoint(inv,wp[0],h,wp[2])[1];
			if(b.length()>0)b.append(';');
			b.append(ONode3D.nums(q[0],y,q[2]));
		}
		return r.with(java.util.Map.of("path",b.toString()),null);
	}
	/** The height of the ground models of a 3D space under a world point, or NaN (not counting `except` and what is in it) */
	static float groundHeight(Scene3DPart part,float x,float z,ONode3D except){
		if(part==null)return Float.NaN;
		float best=Float.NaN;
		for(ONode3D g:part.shownNodes()){
			if(g.kind!=ONode3D.MODEL||g.recipe.isEmpty()||except!=null&&g.isOrIsInside(except))continue;
			Recipe3D gr=Presets3D.recipe(g.recipe,null);
			if(gr==null||!gr.kind.id.startsWith("ground/"))continue;
			Presets3D.Made m=Presets3D.made(gr);
			float[] inv=Math3D.invert(g.world());
			if(inv==null)continue;
			float[] lp=Math3D.transformPoint(inv,x,0,z);
			float h;
			if(m.heights!=null)h=m.heightAt(lp[0],lp[2]);
			else{ float[] bb=m.mesh.bounds(); h=lp[0]<bb[0]||lp[0]>bb[3]||lp[2]<bb[2]||lp[2]>bb[5]?Float.NaN:bb[4]; }
			if(Float.isNaN(h))continue;
			float wy=Math3D.transformPoint(g.world(),lp[0],h,lp[2])[1];
			if(Float.isNaN(best)||wy>best)best=wy;
		}
		return best;
	}

	/**
	 * The path of a line shape (pathFrom3D): a shape put in the 3D space (space3D world) gives its line where it is; a shape on the
	 * card's screen is read as a map seen from above (the card's middle at x = z = 0, pixelsPerMeter pixels a metre) and laid on
	 * the ground. The points are in the node's own space. Null when the shape is not there.
	 */
	static String pathOf(ONode3D n,OShape sh){
		Scene3DPart part=n.part();
		if(part==null||sh==null)return null;
		float ppm=part.world?part.settings("pixelspermeter").pixelsPerMeter:100;
		java.util.List<float[]> line=flatLine(sh.geometry().getPathIterator(null));
		float[] inv=Math3D.invert(n.world());
		if(inv==null)return null;
		StringBuilder b=new StringBuilder();
		float[] board=sh.place3d!=null?sh.place3d.world(sh,ppm,null):null;
		OStack st=n.stack();
		float cw=st==null?512:st.width,ch=st==null?342:st.height;
		int count=0;
		for(float[] pt:line){
			if(count>=Recipe3D.MAX_POINTS)break;
			float px=pt[0],py=pt[1];
			if(sh.rotation!=0){ // the shape turned about its rect's middle
				double a=Math.toRadians(sh.rotation),cx=sh.width/2.0,cy=sh.height/2.0;
				double x=px-cx,y=py-cy;
				px=(float)(cx+x*Math.cos(a)-y*Math.sin(a)); py=(float)(cy+x*Math.sin(a)+y*Math.cos(a));
			}
			if(b.length()>0)b.append(';');
			if(board!=null){
				float[] wp=Math3D.transformPoint(board,(px-sh.width/2f)/ppm,-(py-sh.height/2f)/ppm,0);
				float[] lp=Math3D.transformPoint(inv,wp[0],wp[1],wp[2]);
				b.append(ONode3D.nums(lp[0],lp[1],lp[2]));
			}else{
				float wx=(sh.left+px-cw/2)/ppm,wz=(sh.top+py-ch/2)/ppm;
				float[] lp=Math3D.transformPoint(inv,wx,0,wz);
				b.append(ONode3D.nums(lp[0],lp[2])); // (x,z: on the ground)
			}
			count++;
		}
		return count<2?null:b.toString();
	}
	/**
	 * The first stroke of a path as points: curves cut into 16 straight pieces each (no java.awt.geom.FlatteningPathIterator:
	 * the browser player's class library has none)
	 */
	static java.util.List<float[]> flatLine(java.awt.geom.PathIterator it){
		java.util.List<float[]> out=new ArrayList<>();
		double[] c=new double[6];
		double x=0,y=0;
		while(!it.isDone()){
			int type=it.currentSegment(c);
			it.next();
			switch(type){
				case java.awt.geom.PathIterator.SEG_MOVETO:
					if(!out.isEmpty())return out; // (the first stroke only)
					x=c[0]; y=c[1]; out.add(new float[]{(float)x,(float)y}); break;
				case java.awt.geom.PathIterator.SEG_LINETO:
					x=c[0]; y=c[1]; out.add(new float[]{(float)x,(float)y}); break;
				case java.awt.geom.PathIterator.SEG_QUADTO:
					for(int k=1;k<=16;k++){ double t=k/16.0,u=1-t; out.add(new float[]{(float)(u*u*x+2*u*t*c[0]+t*t*c[2]),(float)(u*u*y+2*u*t*c[1]+t*t*c[3])}); }
					x=c[2]; y=c[3]; break;
				case java.awt.geom.PathIterator.SEG_CUBICTO:
					for(int k=1;k<=16;k++){ double t=k/16.0,u=1-t;
						out.add(new float[]{(float)(u*u*u*x+3*u*u*t*c[0]+3*u*t*t*c[2]+t*t*t*c[4]),(float)(u*u*u*y+3*u*u*t*c[1]+3*u*t*t*c[3]+t*t*t*c[5])}); }
					x=c[4]; y=c[5]; break;
				default: break; // (a close: the line is not drawn back to its start)
			}
		}
		return out;
	}

	/** What the shape a node follows looks like now (its path changes when this does) */
	static String shapeKey(OShape sh){
		Part3DPlace q=sh.place3d;
		return sh.kind+"|"+sh.pathData+"|"+sh.left+","+sh.top+","+sh.width+","+sh.height+","+sh.rotation+"|"
			+(q==null?"":java.util.Arrays.toString(q.position)+java.util.Arrays.toString(q.rotation)+java.util.Arrays.toString(q.scale));
	}
	/** The shape a pathFrom3D names: in the node's card or background (a name, a number, "id n", or shape "name") */
	static OShape shapeNamed(ONode3D n,String ref){
		Scene3DPart part=n.part();
		if(part==null||!(part.shape.parent instanceof OCardBase owner))return null;
		String t=ref.trim();
		String lower=t.toLowerCase(java.util.Locale.ROOT);
		for(String w:new String[]{"card ","cd ","bkgnd ","bg ","background "})if(lower.startsWith(w)){ t=t.substring(w.length()).trim(); lower=t.toLowerCase(java.util.Locale.ROOT); }
		for(String w:new String[]{"shape ","graphic "})if(lower.startsWith(w)){ t=t.substring(w.length()).trim(); lower=t.toLowerCase(java.util.Locale.ROOT); }
		java.util.List<OCardBase> owners=new ArrayList<>();
		owners.add(owner);
		if(owner instanceof OCard cd&&cd.bg!=null)owners.add(cd.bg);
		for(OCardBase o:owners){
			java.util.List<OShape> shapes=new ArrayList<>();
			for(OShape s:o.shapeList)if(s.scene3d==null)shapes.add(s);
			if(lower.startsWith("id ")){ try{ int id=Integer.parseInt(t.substring(3).trim()); for(OShape s:shapes)if(s.id==id)return s; }catch(NumberFormatException e){ return null; } continue; }
			String name=t.length()>1&&t.startsWith("\"")&&t.endsWith("\"")?t.substring(1,t.length()-1):t;
			for(OShape s:shapes)if(s.name!=null&&s.name.equalsIgnoreCase(name))return s;
			if(name.matches("\\d+")){ int k=Integer.parseInt(name); if(k>=1&&k<=shapes.size())return shapes.get(k-1); }
		}
		return null;
	}
	/** Makes a node's path follow its shape again when the shape changed (each time the scene is made) */
	static void followShape(ONode3D n){
		if(n.pathFrom.isEmpty()||n.recipe.isEmpty())return;
		OShape sh=shapeNamed(n,n.pathFrom);
		if(sh==null){ // the shape went: the path stays as it was last (§6.1)
			n.pathFrom=""; return;
		}
		String key=shapeKey(sh);
		if(key.equals(n.pathFromKey))return;
		n.pathFromKey=key;
		String pts=pathOf(n,sh);
		if(pts==null)return;
		Recipe3D r=Presets3D.recipe(n.recipe,null);
		if(r==null||r.kind.param("path")==null)return;
		Recipe3D nr=onGround(n,r.with(java.util.Map.of("path",pts),null));
		if(nr.canonical().equals(n.recipe))return;
		n.setRecipeInternal(nr.canonical());
		n.presetMesh=null;
	}

	/** A material preset's values into a model's own material */
	static void lookInto(ONode3D n,String preset){
		MaterialPresets3D.Look l=MaterialPresets3D.look(preset);
		if(l==null){ n.color=0xffcccccc; n.metallic=0; n.roughness=0.8f; n.emissive=0xff000000; n.texture=""; n.normalTexture=""; return; }
		n.color=Math.round(l.alpha*255)<<24|l.tint();
		n.metallic=l.metallic; n.roughness=l.roughness; n.emissive=0xff000000|l.emissive;
		String t=l.textureValue();
		n.texture=t; n.normalTexture=l.bumps?t:"";
		n.occlusionTexture=""; n.unlit=false; n.specular=-1; n.doubleSided=l.doubleSided; n.cutout=l.cutout;
		n.roughnessTexture=l.bumps?t:"";
	}

	/** The nodes of a made model's parts, made, moved or removed to match it */
	static void syncParts(ONode3D root,Presets3D.Made made){ syncParts(root,made,null); }
	/**
	 * The same, the recipe before known (was): a part kept whose material the new recipe changes (a house's walls plaster →
	 * brick, its roof red → grey) takes the new material, as the model itself does in apply
	 */
	static void syncParts(ONode3D root,Presets3D.Made made,Presets3D.Made was){
		Scene3DPart p=root.part();
		if(p==null)return;
		Map<String,ONode3D> have=new LinkedHashMap<>();
		collect(root,root,have);
		Map<String,ONode3D> made2=new LinkedHashMap<>();
		java.util.Set<String> boards=new java.util.HashSet<>();
		for(Presets3D.Part part:made.parts){
			if(part.board!=null){ boards.add(part.key); board(root,part); continue; }
			ONode3D under=part.under==null?root:made2.get(part.under);
			if(under==null)under=root;
			ONode3D node=have.remove(part.key);
			if(node!=null&&(node.kind==ONode3D.LIGHT)!=(part.light>0)){ p.removeNodeOnly(node); node=null; }
			if(node==null){
				String name=International.tc("3d part",part.name)+(part.number>0?" "+part.number:"");
				node=p.addNode(part.light>0?ONode3D.LIGHT:ONode3D.MODEL,name);
				node.partKey=part.key;
				node.parentId=under.id;
				if(part.light>0){
					node.pointLight=true; node.intensity=part.light;
					float[] c=ONode3D.numbers(part.material);
					if(c!=null&&c.length==3)node.lightColor=0xff000000|Math.round(c[0])<<16|Math.round(c[1])<<8|Math.round(c[2]);
				}else{
					lookInto(node,part.material);
					if(part.material.equals("glass"))node.castsShadow=false;
				}
			}else{
				if(node.parentId!=under.id)node.parentId=under.id;
				Presets3D.Part before=was==null?null:was.part(part.key);
				if(before!=null&&part.light<=0&&!before.material.equals(part.material)){
					lookInto(node,part.material);
					if(part.material.equals("glass"))node.castsShadow=false;
					else if(before.material.equals("glass"))node.castsShadow=true;
				}
			}
			if(part.light>0&&node.intensity!=part.light&&node.intensity==node.presetIntensity)node.intensity=part.light; // (not one the author changed)
			if(part.light>0)node.presetIntensity=part.light;
			node.position=part.position.clone();
			node.rotation=part.hinge?Math3D.quatMul(Math3D.quatFromEuler(part.rotation[0],part.rotation[1],part.rotation[2]),part.hingeTurn(node.open))
				:Math3D.quatFromEuler(part.rotation[0],part.rotation[1],part.rotation[2]);
			node.presetMesh=null;
			made2.put(part.key,node);
		}
		// parts no longer made: gone, their scripts kept with the model; what the author put in them stays, in the model
		for(ONode3D gone:have.values()){
			String s=gone.scriptList==null?"":String.join("\n",gone.scriptList);
			if(!s.isBlank())root.orphanScripts=(root.orphanScripts.isEmpty()?"":root.orphanScripts+"\n")+"-- "+gone.name+"\n"+s;
		}
		for(ONode3D gone:have.values()){
			for(ONode3D c:gone.children())if(c.partKey.isEmpty()){ c.parentId=root.id; }
			p.removeNodeOnly(gone);
		}
		root.presetMesh=null;
		dropBoards(root,boards);
	}

	// ================================================================== boards: buttons in the 3D space (a shop's sign)

	/** The buttons a model's boards are (in the card or background its 3D space is), by their part keys */
	static java.util.Map<String,OButton> boardsOf(ONode3D root){
		java.util.Map<String,OButton> out=new LinkedHashMap<>();
		Scene3DPart p=root.part();
		if(p==null||!(p.shape.parent instanceof OCardBase owner)||owner.btnList==null)return out;
		String mine=root.id+":";
		for(OButton b:owner.btnList){
			String v=b.userProp("preset3d");
			if(v!=null&&v.startsWith(mine))out.put(v.substring(mine.length()),b);
		}
		return out;
	}
	/** A board part as its button: made the first time (its text then the board's name), put where the part is now */
	private static void board(ONode3D root,Presets3D.Part part){
		Scene3DPart p=root.part();
		if(p==null||!(p.shape.parent instanceof OCardBase owner))return;
		OButton b=boardsOf(root).get(part.key);
		boolean made=false;
		if(b==null){
			b=new OButton(owner,owner.newPartId());
			owner.partsList.add(b); owner.btnList.add(b);
			b.setName(International.tc("3d part",part.name));
			b.style=2; b.textSize=28;
			b.setUserProp("preset3d",root.id+":"+part.key);
			made=true;
		}
		float ppm=p.settings("pixelspermeter").pixelsPerMeter;
		b.setRect(0,0,Math.max(4,Math.round(part.board[0]*ppm)),Math.max(4,Math.round(part.board[1]*ppm)));
		placeBoard(root,part,b);
		owner.changed=true;
		if(made)OCard.reloadCurrentCard();
	}
	/** A board's button put where its part is in the world now (the model may have moved) */
	private static void placeBoard(ONode3D root,Presets3D.Part part,OButton b){
		float[] w=Math3D.mul(root.world(),Math3D.trs(part.position,Math3D.quatFromEuler(part.rotation[0],part.rotation[1],part.rotation[2]),new float[]{1,1,1}));
		if(b.place3d==null){ try{ Part3DPlace.setProperty(b,"space3d","world"); }catch(xTalkException e){ return; } }
		b.place3d.position=new float[]{w[12],w[13],w[14]};
		b.place3d.rotation=root.worldRotation();
		if(part.rotation[0]!=0||part.rotation[1]!=0||part.rotation[2]!=0)b.place3d.rotation=Math3D.quatMul(b.place3d.rotation,Math3D.quatFromEuler(part.rotation[0],part.rotation[1],part.rotation[2]));
	}
	/** The boards the recipe no longer makes go (all of them: a model no longer a preset's, or deleted) */
	static void dropBoards(ONode3D root,java.util.Set<String> keep){
		java.util.Map<String,OButton> have=boardsOf(root);
		boolean any=false;
		for(java.util.Map.Entry<String,OButton> e:have.entrySet()){
			if(keep.contains(e.getKey()))continue;
			OButton b=e.getValue();
			if(b.parent instanceof OCardBase owner){ owner.partsList.remove(b); owner.btnList.remove(b); owner.changed=true; any=true; }
		}
		if(any)OCard.reloadCurrentCard();
	}
	/** Puts a model's boards where it is now (each time the scene is made: the model may have been moved or turned) */
	static void followBoards(ONode3D root){
		Presets3D.Made m=made(root);
		if(m==null)return;
		java.util.Map<String,OButton> have=null;
		for(Presets3D.Part part:m.parts){
			if(part.board==null)continue;
			if(have==null)have=boardsOf(root);
			OButton b=have.get(part.key);
			if(b!=null)placeBoard(root,part,b);
		}
	}
	private static void collect(ONode3D root,ONode3D n,Map<String,ONode3D> into){
		for(ONode3D c:n.children()){
			if(c.partKey.isEmpty())continue;
			into.putIfAbsent(c.partKey,c);
			collect(root,c,into);
		}
	}

	/** The model whose recipe a part node's mesh comes from (it, or the nearest node it is in that has a recipe), or null */
	static ONode3D root(ONode3D n){
		ONode3D q=n;
		for(int guard=0;q!=null&&guard<64;guard++){ if(!q.recipe.isEmpty())return q; if(q.partKey.isEmpty())return null; q=q.parentNode(); }
		return null;
	}
	/** What a node's recipe (or its root's) makes, or null */
	static Presets3D.Made made(ONode3D n){
		ONode3D root=root(n);
		if(root==null)return null;
		Recipe3D r=Presets3D.recipe(root.recipe,null);
		return r==null?null:Presets3D.made(r);
	}
	/** The material presets of the other slots of the mesh a node draws (empty: one slot, its own material) */
	static List<String> slotLooks(ONode3D n){
		Presets3D.Made m=made(n);
		if(m==null)return List.of();
		if(!n.recipe.isEmpty())return m.slotLooks;
		Presets3D.Part part=m.part(n.partKey);
		return part==null?List.of():part.slotLooks;
	}
	/** A material preset as the renderer's material (one for each preset, shared) */
	static Render3DScene.Material lookMaterial(String preset){
		synchronized(LOOKS){
			return LOOKS.computeIfAbsent(preset,k->{
				Render3DScene.Material m=new Render3DScene.Material();
				MaterialPresets3D.Look l=MaterialPresets3D.look(k);
				int c=l==null?0xcccccc:l.tint();
				m.baseColor=new float[]{ONode3D.lin(c>>16),ONode3D.lin(c>>8),ONode3D.lin(c),l==null?1:l.alpha};
				m.roughness=0.8f;
				if(l!=null){
					m.metallic=l.metallic; m.roughness=l.roughness;
					m.emissive=new float[]{ONode3D.lin(l.emissive>>16),ONode3D.lin(l.emissive>>8),ONode3D.lin(l.emissive)};
					String t=l.textureValue();
					if(!t.isEmpty()){
						m.baseTexture=Scene3DTextures.texture(null,t,true,true);
						if(l.bumps){ m.normalTexture=Scene3DTextures.texture(null,t,true,true,NoiseTexture.NORMAL); m.metallicRoughnessTexture=Scene3DTextures.texture(null,t,true,true,NoiseTexture.ROUGHNESS); }
					}
					m.doubleSided=l.doubleSided; m.cutout=l.cutout; m.unlit=l.unlit;
				}
				m.blend=m.baseColor[3]<1;
				m.noOutline=k.startsWith("figure/");
				return m;
			});
		}
	}
	private static final Map<String,Render3DScene.Material> LOOKS=new java.util.HashMap<>();

	/** The made mesh a node draws (its recipe's own, or its part's), or null; and the text it is made from */
	static Render3DScene.Mesh meshOf(ONode3D n){
		Presets3D.Made m=made(n);
		if(m==null)return null;
		if(!n.recipe.isEmpty())return m.mesh;
		Presets3D.Part part=m.part(n.partKey);
		return part==null?null:part.mesh;
	}
	static String meshKey(ONode3D n){
		ONode3D root=root(n);
		return root==null?"":root.recipe+"|"+n.partKey;
	}
	/** The texture a recipe makes for its model (texture "preset"), or null */
	static Render3DScene.Texture presetTexture(ONode3D n,boolean smooth,boolean repeat){
		Presets3D.Made m=made(n);
		if(m==null||m.texture==null)return null;
		synchronized(TEXTURES){
			String key=root(n).recipe+"|"+smooth+"|"+repeat;
			Render3DScene.Texture t=TEXTURES.get(key);
			if(t==null){ t=new Render3DScene.Texture(m.textureSize,m.textureSize,m.texture); t.smooth=smooth; t.repeat=repeat; TEXTURES.put(key,t); }
			return t;
		}
	}
	private static final Map<String,Render3DScene.Texture> TEXTURES=new LinkedHashMap<String,Render3DScene.Texture>(16,0.75f,true){
		@Override protected boolean removeEldestEntry(Map.Entry<String,Render3DScene.Texture> e){ return size()>16; }
	};

	// ================================================================== pictures of the presets (the shelf, §9)

	/** A small picture of what a preset makes with its defaults (size × size ARGB, see-through round it), drawn in software */
	static int[] thumbnail(String id,int size){
		Presets3D.Info info=Presets3D.info(id);
		if(info==null)return new int[size*size];
		return thumbnail(Recipe3D.defaults(info.kind),size);
	}
	/** The same for a recipe of its own (the variations window) */
	static int[] thumbnail(Recipe3D r,int size){
		Presets3D.Made made=Presets3D.made(r);
		Render3DScene s=new Render3DScene();
		s.background=0x00000000;
		s.ambient=new float[]{0.35f,0.35f,0.38f};
		Render3DScene.Light sun=new Render3DScene.Light();
		sun.direction=Math3D.rotate(Math3D.quatFromEuler(-50,35,0),new float[]{0,0,-1});
		s.lights.add(sun);
		float[] box=null;
		if(made.mesh!=null){
			Render3DScene.Node n=new Render3DScene.Node();
			n.mesh=made.mesh; n.overrides=slots(material(Presets3D.materialFor(r),made),made.slotLooks);
			s.nodes.add(n); box=grow(box,made.mesh,n.world);
		}
		java.util.Map<String,float[]> worlds=new java.util.HashMap<>();
		for(Presets3D.Part p:made.parts){
			float[] parent=p.under==null?Math3D.identity():worlds.getOrDefault(p.under,Math3D.identity());
			float[] w=Math3D.mul(parent,Math3D.trs(p.position,Math3D.quatFromEuler(p.rotation[0],p.rotation[1],p.rotation[2]),new float[]{1,1,1}));
			worlds.put(p.key,w);
			if(p.mesh==null||p.key.equals("ceiling")||p.key.equals("lamp"))continue; // (a room seen from above: no ceiling)
			Render3DScene.Node n=new Render3DScene.Node();
			n.mesh=p.mesh; n.world=w; n.overrides=slots(material(p.material,null),p.slotLooks);
			s.nodes.add(n); box=grow(box,p.mesh,w);
		}
		if(box==null)return new int[size*size];
		float cx=(box[0]+box[3])/2,cy=(box[1]+box[4])/2,cz=(box[2]+box[5])/2;
		float rad=(float)Math.sqrt((box[3]-box[0])*(box[3]-box[0])+(box[4]-box[1])*(box[4]-box[1])+(box[5]-box[2])*(box[5]-box[2]))/2;
		Render3DScene.Camera c=s.camera;
		c.fieldOfView=35;
		float dist=Math.max(0.004f,rad)/(float)Math.sin(Math.toRadians(c.fieldOfView/2))*1.02f;
		float[] way=Math3D.rotate(Math3D.quatFromEuler(-30,30,0),new float[]{0,0,1});
		c.position=new float[]{cx+way[0]*dist,cy+way[1]*dist,cz+way[2]*dist};
		c.rotation=Math3D.quatLookAt(c.position,new float[]{cx,cy,cz});
		c.near=dist/100; c.far=dist*4;
		int[] out=new int[size*size];
		new SoftwareRenderer3D().render(s,size,size,out);
		return out;
	}
	private static Render3DScene.Material[] slots(Render3DScene.Material first,List<String> others){
		Render3DScene.Material[] m=new Render3DScene.Material[1+others.size()];
		m[0]=first;
		for(int i=0;i<others.size();i++)m[i+1]=lookMaterial(others.get(i));
		return m;
	}
	private static Render3DScene.Material material(String preset,Presets3D.Made made){
		Render3DScene.Material m=new Render3DScene.Material();
		MaterialPresets3D.Look l=MaterialPresets3D.look(preset);
		int c=l==null?0xcccccc:l.tint();
		m.baseColor=new float[]{ONode3D.lin(c>>16),ONode3D.lin(c>>8),ONode3D.lin(c),l==null?1:l.alpha};
		if(l!=null){
			m.metallic=l.metallic; m.roughness=l.roughness;
			m.emissive=new float[]{ONode3D.lin(l.emissive>>16),ONode3D.lin(l.emissive>>8),ONode3D.lin(l.emissive)};
			String t=l.textureValue();
			if(!t.isEmpty())m.baseTexture=Scene3DTextures.texture(null,t,true,true);
		}
		if(l!=null){ m.doubleSided=l.doubleSided; m.cutout=l.cutout; }
		if(made!=null&&made.texture!=null){ m.baseColor=new float[]{1,1,1,1}; m.baseTexture=new Render3DScene.Texture(made.textureSize,made.textureSize,made.texture); }
		m.blend=m.baseColor[3]<1;
		return m;
	}
	private static float[] grow(float[] box,Render3DScene.Mesh m,float[] w){
		float[] b=m.bounds();
		for(int i=0;i<8;i++){
			float[] p=Math3D.transformPoint(w,(i&1)==0?b[0]:b[3],(i&2)==0?b[1]:b[4],(i&4)==0?b[2]:b[5]);
			box=grow(box,p);
		}
		return box;
	}

	/**
	 * Other takes on a recipe (§9 Variations): another seed, and its sizes each a little more or less (up to 15%, within their
	 * ranges); its path and its choices stay
	 */
	static java.util.List<Recipe3D> variations(Recipe3D r,int count){
		java.util.List<Recipe3D> out=new ArrayList<>();
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed*7919+count);
		for(int i=0;i<count;i++){
			java.util.Map<String,String> ch=new java.util.HashMap<>();
			for(Recipe3D.Param p:r.kind.params){
				if(p.kind!=Recipe3D.NUMBER)continue;
				float v=r.number(p.name);
				if(v==0)continue;
				ch.put(p.name,Recipe3D.num(Math.round(v*rng.range(0.85f,1.15f)*1000)/1000f));
			}
			out.add(r.with(ch,r.seed+i+1));
		}
		return out;
	}

	/** A preset's model put in a card's (or background's) 3D space: a room or the ground at the middle, a shape in front of the camera */
	static ONode3D place(OCardBase owner,String id) throws xTalkException {
		Presets3D.Info info=Presets3D.info(id);
		if(info==null)throw new xTalkException("No such preset: {0}",id);
		ONode3D n=Scene3DWorld.newNode(owner,ONode3D.MODEL);
		n.name=International.t(label(id));
		apply(n,id);
		if(info.layer.equals(Presets3D.BACKGROUND))n.position=new float[]{0,0,0};
		else Scene3DWorld.standInView(owner,n); // (standing on the floor, seen whole: it is not the box newNode measured)
		n.changed();
		owner.changed=true;
		return n;
	}
	/** A kind of preset's English name for people (the shelf's and the Add menu's headings) */
	static String categoryLabel(String category){
		switch(category){
			case "room": return "Rooms"; case "ground": return "Ground"; case "shape": return "Shapes"; case "building": return "Buildings";
			case "vehicle": return "Vehicles"; case "furniture": return "Furniture"; case "prop": return "Small Things"; case "nature": return "Nature";
			case "town": return "Town"; case "road": return "Roads and Fences"; case "figure": return "People and Animals";
		}
		return category;
	}

	/** A preset's English name for people ("room/openings" → "Room With Openings"): translated by International */
	static String label(String id){
		String last=id.substring(id.indexOf('/')+1);
		switch(id){
			case "room/box": return "Room";
			case "room/openings": return "Room With Door and Windows";
			case "room/corridor": return "Corridor";
			case "room/stage": return "Stage";
			case "ground/plane": return "Flat Ground";
			case "ground/terrain": return "Hills";
			case "ground/island": return "Island";
			case "ground/water": return "Water";
			case "shape/roundbox": return "Rounded Box";
			case "shape/geosphere": return "Geodesic Sphere";
			case "furniture/floorlamp": return "Floor Lamp";
			case "furniture/tv": return "Television";
			case "furniture/counter": return "Kitchen Counter";
			case "furniture/dresser": return "Chest of Drawers";
			case "prop/flowerpot": return "Flower Pot";
			case "prop/chest": return "Treasure Chest";
			case "town/streetlight": return "Street Light";
			case "town/trafficlight": return "Traffic Lights";
			case "town/mailbox": return "Post Box";
			case "town/vending": return "Vending Machine";
			case "town/trashcan": return "Rubbish Bin";
			case "town/pole": return "Utility Pole";
			case "building/block": return "Town Block";
			case "road/street": return "Street";
			case "road/path": return "Footpath";
			case "road/rail": return "Railway";
			case "road/wall": return "Garden Wall";
			case "road/network": return "Street Grid";
			case "town/district": return "Town District";
			case "figure/human": return "Person";
			case "shape/lathe": return "Turned Outline";
			case "shape/extrude": return "Extruded Outline";
			case "ground/heightmap": return "Height Map";
			case "figure/quadruped": return "Four-Legged Animal";
			case "thumbsup": return "Thumbs Up";
		}
		return Character.toUpperCase(last.charAt(0))+last.substring(1);
	}

	// ================================================================== functions

	/** presets3D([layer or category]): the presets' ids, one a line */
	static String presets(String filter){
		String f=filter==null?"":filter.trim().toLowerCase(java.util.Locale.ROOT);
		StringBuilder b=new StringBuilder();
		for(Presets3D.Info i:Presets3D.list()){
			if(!f.isEmpty()&&!i.layer.equals(f)&&!i.category.equals(f))continue;
			if(b.length()>0)b.append('\n');
			b.append(i.id);
		}
		if(f.equals("material")||f.equals("materials"))return String.join("\n",MaterialPresets3D.ids());
		if(f.equals("texture")||f.equals("textures"))return String.join("\n",NoiseTexture.presets());
		if(f.equals("sky"))return String.join("\n",Sky3D.kinds());
		return b.toString();
	}

	/** height3D(x, z [, model]): the ground's height under a world point (the first ground model of the card's 3D space), empty off every ground */
	static String height(String xs,String zs,ONode3D model) throws xTalkException {
		float x=ONode3D.number("x",xs),z=ONode3D.number("z",zs);
		List<ONode3D> grounds=new ArrayList<>();
		if(model!=null)grounds.add(model);
		else{
			Scene3DPart w=shownWorld();
			if(w!=null)for(ONode3D n:w.shownNodes())if(!n.recipe.isEmpty()&&made(n)!=null&&made(n).heights!=null)grounds.add(n);
		}
		for(ONode3D g:grounds){
			Presets3D.Made m=made(g);
			if(m==null)continue;
			float[] inv=Math3D.invert(g.world());
			if(inv==null)continue;
			if(m.heights==null){ // a flat ground: its plane (a plane preset, a room's floor)
				float[] b=g.restMesh()==null?null:g.restMesh().bounds();
				if(b==null)continue;
				float[] lp=Math3D.transformPoint(inv,x,0,z);
				if(lp[0]<b[0]||lp[0]>b[3]||lp[2]<b[2]||lp[2]>b[5])continue;
				float[] wp=Math3D.transformPoint(g.world(),lp[0],b[4],lp[2]);
				return ONode3D.num(wp[1]);
			}
			float[] lp=Math3D.transformPoint(inv,x,0,z);
			float h=m.heightAt(lp[0],lp[2]);
			if(Float.isNaN(h))continue;
			float[] wp=Math3D.transformPoint(g.world(),lp[0],h,lp[2]);
			return ONode3D.num(wp[1]);
		}
		return "";
	}
	/**
	 * The height of the hills (a ground with heights: terrain, island, height map) under a world point in a 3D space, the
	 * highest where several are; NaN off them all. The default view stands on it (Scene3DPart.scene)
	 */
	static float hillsUnder(Scene3DPart w,float x,float z){
		float best=Float.NaN;
		if(w==null)return best;
		for(ONode3D g:w.shownNodes()){
			if(g.recipe.isEmpty())continue;
			Presets3D.Made m=made(g);
			if(m==null||m.heights==null)continue;
			float[] inv=Math3D.invert(g.world());
			if(inv==null)continue;
			float[] lp=Math3D.transformPoint(inv,x,0,z);
			float h=m.heightAt(lp[0],lp[2]);
			if(Float.isNaN(h))continue;
			float y=Math3D.transformPoint(g.world(),lp[0],h,lp[2])[1];
			if(Float.isNaN(best)||y>best)best=y;
		}
		return best;
	}
	private static Scene3DPart shownWorld(){
		OStack st=HZ.stack();
		return st==null||st.curCard==null?null:Scene3DWorld.shown(st.curCard);
	}

	/** bounds3D(node): its world bounds and what is in it, x1,y1,z1,x2,y2,z2 (empty: nothing to measure) */
	static String bounds(ONode3D n){
		float[] b=worldBounds(n);
		return b==null?"":ONode3D.nums(b[0],b[1],b[2],b[3],b[4],b[5]);
	}
	static float[] worldBounds(ONode3D n){
		float[] out=null;
		Render3DScene.Mesh m=n.kind==ONode3D.MODEL?n.restMesh():null;
		if(m!=null&&m.vertexCount()>0){
			float[] b=m.bounds(),w=n.world();
			for(int c=0;c<8;c++){
				float[] p=Math3D.transformPoint(w,(c&1)==0?b[0]:b[3],(c&2)==0?b[1]:b[4],(c&4)==0?b[2]:b[5]);
				out=grow(out,p);
			}
		}
		for(ONode3D c:n.children()){
			float[] cb=worldBounds(c);
			if(cb!=null){ out=grow(out,new float[]{cb[0],cb[1],cb[2]}); out=grow(out,new float[]{cb[3],cb[4],cb[5]}); }
		}
		return out;
	}
	private static float[] grow(float[] b,float[] p){
		if(b==null)return new float[]{p[0],p[1],p[2],p[0],p[1],p[2]};
		for(int k=0;k<3;k++){ b[k]=Math.min(b[k],p[k]); b[k+3]=Math.max(b[k+3],p[k]); }
		return b;
	}
}
