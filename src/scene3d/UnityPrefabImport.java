import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A Unity prefab (.prefab, text form) as nodes of the 3D space and a template3D of them (ENGINE-ASSETS-SPEC-ja.md §4.2-§4.4, F2).
 * <ul>
 * <li>Transforms: Unity's left-handed axes made HyperZebra's right-handed ones (position z, rotation x and y turned the other
 * way); a GameObject is a node, its children in it.</li>
 * <li>MeshFilter: Unity's own meshes (Cube, Sphere, Cylinder, Capsule, Plane, Quad) as primitives; a mesh of an FBX as that
 * mesh alone (the model importer's name table says which; Unity's mirror of the file and its scale kept); an OBJ or glTF as
 * its whole file. MeshRenderer's materials (.mat) as the colour, finish and pictures of each slot.</li>
 * <li>ParticleSystem (and its renderer): an emitter3D turned so the system's z is its y (PARTICLE-3D-SPEC-ja.md §9)</li>
 * <li>Light, Camera, a trigger collider (a hidden trigger in the node), a script (its name on the node, engineScript3D); a
 * GameObject with none of them is an empty holder (a model of no size). Inactive GameObjects are hidden.</li>
 * <li>Nested prefabs and prefab variants: the prefab they come from, with the changes the instance makes to its objects
 * (position, rotation, scale, name, active, materials, light and collider values).</li>
 * </ul>
 */
final class UnityPrefabImport {
	static final String BUILTIN_MESH="0000000000000000e000000000000000",BUILTIN_EXTRA="0000000000000000f000000000000000";

	final EngineAssetImport.Run run;
	final EngineAssetImport.Choice choice;
	int depth;
	int skippedColliders,skippedOther,skippedMods;
	final java.util.TreeSet<String> left=new java.util.TreeSet<>();
	/** Nodes that are a whole model file themselves (they keep their half turn when their transform is put on them) */
	final java.util.Set<ONode3D> whole=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
	/** Sub-meshes already kept as assets: path|mesh → asset */
	final Map<String,String> subMeshes=new HashMap<>();
	/** A holder's model inside it (a model file in a GameObject with children) */
	final Map<ONode3D,ONode3D> innerModel=new java.util.IdentityHashMap<>();
	/** The Cinemachine components met (FOLLOW-CAMERA-3D-SPEC-ja.md §8): only said in the report, the cameras stay where they were saved */
	final java.util.Set<String> cinemachine=new java.util.LinkedHashSet<>();
	/** The Animators' state machines met (STATE-MACHINE-SPEC-ja.md §7): only said in the report, their clips are taken in */
	final java.util.Set<String> animators=new java.util.LinkedHashSet<>();
	/**
	 * A MonoBehaviour's Cinemachine class, or null: by the class Cinemachine 3 names (m_EditorClassIdentifier), its script's file
	 * when the project has it, else by the fields Cinemachine 2's and 3's cameras, brain and follow components save
	 */
	static String cinemachine(Map<String,Object> b,String script){
		if(b.get("m_EditorClassIdentifier") instanceof String id&&id.contains("Cinemachine"))return id.substring(id.lastIndexOf('.')+1).trim();
		if(script!=null&&script.contains("Cinemachine"))return script.substring(script.lastIndexOf('/')+1).replaceFirst("\\.cs$","");
		if(b.containsKey("m_Lens")&&(b.containsKey("m_Follow")||b.containsKey("m_LookAt")))return b.containsKey("m_Orbits")?"CinemachineFreeLook":"CinemachineVirtualCamera";
		if(b.containsKey("Lens")&&b.containsKey("Target")&&b.containsKey("Priority"))return "CinemachineCamera";
		if(b.containsKey("m_DefaultBlend")||b.containsKey("DefaultBlend")&&b.containsKey("UpdateMethod"))return "CinemachineBrain";
		if(b.containsKey("m_FollowOffset")||b.containsKey("FollowOffset")&&b.containsKey("TrackerSettings"))return "Cinemachine follow";
		return null;
	}
	/** The first camera made (a scene's view), and its Camera component */
	ONode3D firstCamera; UnityYaml.Document firstCameraDoc;
	/** The Tilemap components met: {GameObject name, the component's body, the Grid's cell size} */
	final List<Object[]> tilemaps=new ArrayList<>();

	UnityPrefabImport(EngineAssetImport.Run run,EngineAssetImport.Choice choice){ this.run=run; this.choice=choice; }

	/** Takes the prefab in: its nodes in the space (beside what came before) and a template of them; the root node */
	ONode3D read() throws IOException, xTalkException {
		int before=run.rep.nodes.size();
		List<ONode3D> roots=place(choice.entry.path,null,new ArrayList<>(),new HashMap<>());
		if(roots.isEmpty())throw new IOException("The prefab has no objects");
		ONode3D root=roots.get(0);
		// beside the models taken in before it
		root.position=new float[]{root.position[0]+run.rowX,root.position[1],root.position[2]};
		run.rowX+=2;
		root.changed();
		subEmitters();
		String name=EngineAssetImport.stem(choice.entry.path);
		OBehavior t=Scene3DTemplates.makeTree(uniqueTemplate(name),root);
		run.rep.taken.add(choice.entry.path+" → template3D \""+t.name+"\" ("+International.t("{0} nodes in the 3D space",run.rep.nodes.size()-before)+")");
		if(skippedColliders>0)run.rep.notes.add(International.t("{0}: {1} colliders that are not triggers were left (no physics yet)",choice.entry.path,skippedColliders));
		if(skippedMods>0)run.rep.notes.add(International.t("{0}: {1} changes to objects of nested prefabs were left",choice.entry.path,skippedMods));
		if(!left.isEmpty())run.rep.notes.add(International.t("{0}: not taken in: {1}",choice.entry.path,String.join(", ",left)));
		if(!cinemachine.isEmpty())run.rep.notes.add(International.t("{0}: Cinemachine is not taken in, the cameras stay where they were saved: {1}",choice.entry.path,String.join(", ",cinemachine)));
		if(!animators.isEmpty())run.rep.notes.add(International.t("{0}: the Animator states are not taken in, their clips are (a script sets the state and plays them): {1}",choice.entry.path,String.join("; ",animators)));
		return root;
	}
	/**
	 * Takes a scene (.unity) in: its objects in the card's (or background's) 3D space, its first camera as the space's
	 * view (a solid background colour as the sky), RenderSettings' fog and ambient light, its Tilemaps as maps on cards.
	 */
	void readScene() throws IOException, xTalkException {
		int before=run.rep.nodes.size();
		String path=choice.entry.path;
		List<ONode3D> roots=place(path,null,new ArrayList<>(),new HashMap<>());
		subEmitters();
		int made=run.rep.nodes.size()-before;
		if(made>0)run.rep.taken.add(path+" → "+International.t("{0} nodes in the 3D space",made));
		if(firstCamera!=null){
			Scene3DWorld.setProperty(run.into,"camera",firstCamera.name);
			if(firstCameraDoc!=null&&"2".equals(String.valueOf(firstCameraDoc.body.get("m_ClearFlags"))))
				Scene3DWorld.setProperty(run.into,"skycolor",rgb(firstCameraDoc.body.get("m_BackGroundColor")));
		}
		for(UnityYaml.Document d:UnityYaml.documents(EnginePackage.text(run.pkg.bytes(path))))if(d.classId==104)renderSettings(d.body);
		if(!tilemaps.isEmpty()){
			List<TileMaps.Map2D> maps=new ArrayList<>();
			for(Object[] t:tilemaps){
				@SuppressWarnings("unchecked")
				TileMaps.Map2D m=EngineMaps2D.unityTilemap(run,choice,(String)t[0],(Map<String,Object>)t[1],(double[])t[2]);
				if(m!=null)maps.add(m);
			}
			if(!maps.isEmpty())EngineImport2D.placeMaps(run,choice,path,maps,true);
		}
		if(made==0&&tilemaps.isEmpty()&&roots.isEmpty())throw new IOException("The scene has no objects");
		if(skippedColliders>0)run.rep.notes.add(International.t("{0}: {1} colliders that are not triggers were left (no physics yet)",path,skippedColliders));
		if(skippedMods>0)run.rep.notes.add(International.t("{0}: {1} changes to objects of nested prefabs were left",path,skippedMods));
		if(!left.isEmpty())run.rep.notes.add(International.t("{0}: not taken in: {1}",path,String.join(", ",left)));
		if(!cinemachine.isEmpty())run.rep.notes.add(International.t("{0}: Cinemachine is not taken in, the cameras stay where they were saved: {1}",path,String.join(", ",cinemachine)));
		if(!animators.isEmpty())run.rep.notes.add(International.t("{0}: the Animator states are not taken in, their clips are (a script sets the state and plays them): {1}",path,String.join("; ",animators)));
	}
	/** RenderSettings: fog (linear as it is; exponential as reaching about 95 % at 3/density) and the ambient light */
	private void renderSettings(Map<String,Object> b) throws xTalkException {
		if("1".equals(String.valueOf(b.get("m_Fog")))){
			int mode=(int)d(b.get("m_FogMode"),3);
			double near=0,far;
			if(mode==1){ near=d(b.get("m_LinearFogStart"),0); far=d(b.get("m_LinearFogEnd"),300); }
			else{ double dens=Math.max(1e-6,d(b.get("m_FogDensity"),0.01)); far=(mode==2?3:Math.sqrt(3))/dens; }
			if(far>near)Scene3DWorld.setProperty(run.into,"fog",rgb(b.get("m_FogColor"))+","+num(near)+","+num(far));
		}
		Object amb=b.get("m_AmbientSkyColor");
		if(amb!=null)Scene3DWorld.setProperty(run.into,"ambientcolor",rgb(amb));
		if(b.containsKey("m_AmbientIntensity"))Scene3DWorld.setProperty(run.into,"ambientintensity",num(d(b.get("m_AmbientIntensity"),1)));
	}
	private static String rgb(Object c){ return ch(UnityYaml.get(c,"r"))+","+ch(UnityYaml.get(c,"g"))+","+ch(UnityYaml.get(c,"b")); }

	private String uniqueTemplate(String name){
		String n=name;
		for(int i=2;Scene3DTemplates.find(run.st,n,false)!=null;i++)n=name+" "+i;
		return n;
	}

	/** A change a prefab instance makes to an object of its prefab */
	static final class Mod {
		final long target; final String path,value; final Map<String,Object> ref;
		Mod(long target,String path,String value,Map<String,Object> ref){ this.target=target; this.path=path; this.value=value; this.ref=ref; }
	}

	/**
	 * The objects of a prefab file under a node (null: the space), with the changes an instance makes to them; the nodes made
	 * at its top. {@code made} gets each of its transforms' nodes (by fileID), for the stripped objects of the file that uses it.
	 */
	@SuppressWarnings("unchecked")
	List<ONode3D> place(String path,ONode3D under,List<Mod> mods,Map<Long,ONode3D> made) throws IOException, xTalkException {
		if(++depth>8)throw new IOException("The prefab nests too deep: "+path);
		try{
			List<UnityYaml.Document> docs=UnityYaml.documents(EnginePackage.text(run.pkg.bytes(path)));
			Map<Long,UnityYaml.Document> byId=new HashMap<>();
			for(UnityYaml.Document d:docs)byId.put(d.fileId,d);
			for(Mod m:mods){
				UnityYaml.Document d=byId.get(m.target);
				if(d==null){ skippedMods++; continue; }
				set(d.body,m.path,m.value,m.ref);
			}
			Ctx c=new Ctx(path,byId,made);
			List<ONode3D> tops=new ArrayList<>();
			for(UnityYaml.Document d:docs){
				if(d.stripped)continue;
				if((d.classId==4||d.classId==224)&&id(UnityYaml.get(d.body,"m_Father"))==0){
					ONode3D n=c.node(d.fileId,under);
					if(n!=null)tops.add(n);
				}
				if(d.classId==1001&&id(UnityYaml.get(d.body,"m_Modification","m_TransformParent"))==0){
					List<ONode3D> in=c.instance(d,under);
					tops.addAll(in);
				}
			}
			return tops;
		}finally{ depth--; }
	}

	/** One prefab file being placed */
	final class Ctx {
		final String path; final Map<Long,UnityYaml.Document> byId; final Map<Long,ONode3D> made;
		/** The nodes of the prefab instances in this file, by instance fileID: their source's transforms by source fileID */
		final Map<Long,Map<Long,ONode3D>> instances=new HashMap<>();
		Ctx(String path,Map<Long,UnityYaml.Document> byId,Map<Long,ONode3D> made){ this.path=path; this.byId=byId; this.made=made; }

		/** The node of a transform of this file (made once; its father first) */
		ONode3D node(long transform,ONode3D top) throws IOException, xTalkException {
			if(made.containsKey(transform))return made.get(transform);
			UnityYaml.Document t=byId.get(transform);
			if(t==null)return null;
			if(t.stripped){
				// a stand-in for a transform of a nested prefab: that prefab placed, its node
				long inst=id(UnityYaml.get(t.body,"m_PrefabInstance"));
				long src=id(UnityYaml.get(t.body,"m_CorrespondingSourceObject"));
				UnityYaml.Document d=byId.get(inst);
				if(d==null)return null;
				if(!instances.containsKey(inst))instance(d,top);
				Map<Long,ONode3D> in=instances.get(inst);
				ONode3D n=in==null?null:in.containsKey(src)?in.get(src):in.get(-1L);
				made.put(transform,n);
				return n;
			}
			long father=id(UnityYaml.get(t.body,"m_Father"));
			ONode3D parent=father==0?top:node(father,top);
			UnityYaml.Document go=byId.get(id(UnityYaml.get(t.body,"m_GameObject")));
			ONode3D n=gameObject(this,go,t,parent);
			made.put(transform,n);
			Object kids=UnityYaml.get(t.body,"m_Children");
			if(kids instanceof List<?> l)for(Object k:l)node(id(k),top);
			return n;
		}

		/** A PrefabInstance of this file: its source placed under the transform it names, with its changes */
		@SuppressWarnings("unchecked")
		List<ONode3D> instance(UnityYaml.Document d,ONode3D top) throws IOException, xTalkException {
			instances.put(d.fileId,new HashMap<>());
			Object src=UnityYaml.get(d.body,"m_SourcePrefab");
			String guid=UnityYaml.text(src,"guid");
			String srcPath=guid==null?null:run.pkg.guids.get(guid);
			long parentT=id(UnityYaml.get(d.body,"m_Modification","m_TransformParent"));
			ONode3D parent=parentT==0?top:node(parentT,top);
			List<Mod> mods=new ArrayList<>();
			Object list=UnityYaml.get(d.body,"m_Modification","m_Modifications");
			if(list instanceof List<?> l)for(Object o:l){
				if(!(o instanceof Map<?,?> m))continue;
				Object tg=m.get("target");
				String tguid=UnityYaml.text(tg,"guid");
				if(tguid!=null&&!tguid.equals(guid)){ skippedMods++; continue; }
				Object ref=m.get("objectReference");
				mods.add(new Mod(id(tg),String.valueOf(m.get("propertyPath")),m.get("value")==null?"":String.valueOf(m.get("value")),ref instanceof Map<?,?> rm?(Map<String,Object>)rm:null));
			}
			if(srcPath==null){ left.add("prefab "+guid); return List.of(); }
			String lower=srcPath.toLowerCase(Locale.ROOT);
			Map<Long,ONode3D> in=instances.get(d.fileId);
			if(lower.endsWith(".prefab")){
				List<ONode3D> tops=place(srcPath,parent,mods,in);
				if(!tops.isEmpty())in.put(-1L,tops.get(0));
				return tops;
			}
			if(EngineAssetImport.GodotScene.isModelFile(lower)||lower.endsWith(".fbx")){
				// a model's own prefab: the whole file, its top transform changed as the instance says
				ONode3D n=wholeModel(srcPath,EngineAssetImport.stem(srcPath),parent,false);
				if(n==null)return List.of();
				Map<String,Object> t=new HashMap<>(),go=new HashMap<>();
				for(Mod m:mods){
					if(m.path.startsWith("m_Local"))set(t,m.path,m.value,m.ref);
					else if(m.path.equals("m_Name")||m.path.equals("m_IsActive"))go.put(m.path,m.value);
				}
				place(n,t,true);
				if(go.get("m_Name") instanceof String nm&&!nm.isEmpty())n.name=nm;
				// the model prefab's Animator given a controller by the instance
				for(Mod m:mods)if(m.path.equals("m_Controller")&&m.ref!=null)UnityAnimImport.apply(run,choice,n,UnityAnimImport.clipsOfController(run,UnityYaml.text(m.ref,"guid")));
				if("0".equals(go.get("m_IsActive")))n.setVisible(false);
				n.changed();
				in.put(-1L,n);
				return List.of(n);
			}
			left.add(srcPath.substring(srcPath.lastIndexOf('/')+1));
			return List.of();
		}
	}

	/** A GameObject and its components as a node under parent */
	@SuppressWarnings("unchecked")
	ONode3D gameObject(Ctx c,UnityYaml.Document go,UnityYaml.Document transform,ONode3D parent) throws IOException, xTalkException {
		String name=go==null?"GameObject":String.valueOf(go.body.getOrDefault("m_Name","GameObject"));
		List<UnityYaml.Document> comps=new ArrayList<>();
		Object cl=go==null?null:go.body.get("m_Component");
		if(cl instanceof List<?> l)for(Object o:l){
			long cid=id(UnityYaml.get(o,"component"));
			UnityYaml.Document d=c.byId.get(cid);
			if(d!=null)comps.add(d);
		}
		UnityYaml.Document filter=null,renderer=null,light=null,camera=null,ps=null,psr=null;
		List<String> clips=new ArrayList<>();
		UnityAnimImport.Machine machine=null;
		List<UnityYaml.Document> colliders=new ArrayList<>();
		String script=null;
		for(UnityYaml.Document d:comps){
			switch(d.classId){
				case 33: filter=d; break;            // MeshFilter
				case 23: renderer=d; break;          // MeshRenderer
				case 137: filter=filter==null?d:filter; renderer=d; break; // SkinnedMeshRenderer (its m_Mesh too)
				case 108: light=d; break;            // Light
				case 20: camera=d; break;            // Camera
				case 65: case 135: case 136: case 64: colliders.add(d); break; // Box, Sphere, Capsule, Mesh collider
				case 114:{                           // MonoBehaviour
					String g=UnityYaml.text(d.body,"m_Script","guid");
					String p=g==null?null:run.pkg.guids.get(g);
					String cm=cinemachine(d.body,p);
					if(cm!=null){ cinemachine.add(cm+" ("+name+")"); break; }
					if(p!=null&&script==null)script=p;
					break;
				}
				case 198: ps=d; break;               // ParticleSystem
				case 199: psr=d; break;              // ParticleSystemRenderer
				case 4: case 224: break;
				case 95:{                            // Animator
					String g=UnityYaml.text(d.body,"m_Controller","guid");
					clips.addAll(UnityAnimImport.clipsOfController(run,g));
					machine=UnityAnimImport.machineOf(run,g);
					String st=machine==null?UnityAnimImport.statesOfController(run,g):null;
					if(st!=null)animators.add(name+" ("+st+")");
					break;
				}
				case 111: clips.addAll(UnityAnimImport.clipsOfAnimation(run,d.body)); break;                                 // Animation (legacy)
				case 1839735485: tilemaps.add(new Object[]{name,d.body,gridCell(c,transform)}); break;                         // Tilemap
				case 483693784: case 156049354: break;                                                                        // TilemapRenderer, Grid
				default: if(d.type!=null&&!d.type.isEmpty())left.add(d.type);
			}
		}
		boolean hasKids=UnityYaml.get(transform.body,"m_Children") instanceof List<?> kl&&!kl.isEmpty();
		ONode3D n=null;
		Object meshRef=filter==null?null:UnityYaml.get(filter.body,"m_Mesh");
		if(meshRef!=null&&id(meshRef)!=0){
			n=meshNode(name,meshRef,parent,hasKids);
			if(n!=null&&renderer!=null)materials(n,UnityYaml.get(renderer.body,"m_Materials"),c);
		}
		if(n==null&&light!=null){ n=lightNode(name,light,parent); light=null; }
		if(n==null&&camera!=null){ n=cameraNode(name,camera,parent); camera=null; }
		boolean holder=false,selfEmitter=false;
		if(n==null&&ps!=null&&!hasKids&&colliders.isEmpty()){ n=particleSystem(c,name,ps,psr,parent); ps=null; selfEmitter=true; }
		if(n==null){
			// an empty GameObject: a holder of no size (a trigger alone: the trigger itself)
			UnityYaml.Document only=colliders.size()==1&&trigger(colliders.get(0))?colliders.get(0):null;
			n=run.world.addNode(ONode3D.MODEL,name);
			if(parent!=null)n.parentId=parent.id;
			if(only!=null){ colliderShape(n,only); colliders.clear(); }
			else{ n.primitive="box 0,0,0"; n.pickable=false; n.castsShadow=false; holder=true; }
		}
		place(n,transform.body,whole.contains(n));
		// Unity sends particles along the object's z; an emitter3D along its y, its discs and cones flat in x,z
		if(selfEmitter)n.rotation=Math3D.quatMul(n.rotation,Math3D.quatAxisAngle(1,0,0,-90));
		if(ps!=null){
			ONode3D e=particleSystem(c,name+" particles",ps,psr,n);
			e.rotation=Math3D.quatAxisAngle(1,0,0,-90);
			inside(e);
		}
		if(go!=null&&"0".equals(String.valueOf(go.body.get("m_IsActive"))))n.setVisible(false);
		if(script!=null)n.setUserProp("engineScript3D",script);
		if(light!=null)inside(lightNode(name+" light",light,n));
		if(camera!=null)inside(cameraNode(name+" camera",camera,n));
		for(UnityYaml.Document col:colliders){
			if(!trigger(col)){ skippedColliders++; continue; }
			ONode3D t=run.world.addNode(ONode3D.MODEL,holder?name:name+" trigger");
			t.parentId=n.id;
			colliderShape(t,col);
			inside(t);
		}
		n.changed();
		run.rep.nodes.add(n);
		if(!clips.isEmpty())UnityAnimImport.apply(run,choice,whole.contains(n)?n:innerModel.get(n),clips);
		if(machine!=null)states(n,whole.contains(n)?n:innerModel.get(n),machine);
		return n;
	}
	/**
	 * An Animator's states on the model its clips are on (else on its object's node; STATE-MACHINE-SPEC-ja.md §15): its
	 * states, the one it starts in (its clip playing), an enterState that plays each state's clip and sets the time after
	 * which it goes on by itself (an exit time without conditions) as its stateTimeout
	 */
	private void states(ONode3D n,ONode3D model,UnityAnimImport.Machine m){
		ONode3D on=model!=null?model:n;
		String where=choice.entry.path;
		if(on.stateRec!=null&&!on.stateRec.states.isEmpty()){
			run.rep.notes.add(International.t("{0}: the Animator {1} is not taken in: {2} has the states of another (its states: {3})",where,m.file(),on.getShortName(),String.join(", ",m.states())));
			return;
		}
		// (only the clips the model has now: those of a licence left out are not played)
		java.util.Set<String> has=new java.util.HashSet<>();
		try{
			byte[] glb=on.asset==null||on.asset.isEmpty()?null:Scene3DAssets.bytes(run.st,on.asset);
			if(glb!=null)has.addAll(GlbAnimations.read(glb).clipNames());
		}catch(RuntimeException e){ /* (no clips) */ }
		States.read(on,"states",String.join("\n",m.states()));
		if(!m.start().isEmpty()){
			States.read(on,"state",m.start());
			String first=m.timed().get(m.start());
			if(first!=null)States.read(on,"stateTimeout",first);
			String[] c=m.clips().get(m.start());
			if(c!=null&&has.contains(c[0])){ on.animation=c[0]; on.animationLooping=!c[1].isEmpty(); }
		}
		List<String> lines=new ArrayList<>();
		for(String st:m.states()){
			String[] c=m.clips().get(st);
			String t=m.timed().get(st);
			boolean play=c!=null&&has.contains(c[0]);
			if(!play&&t==null)continue;
			lines.add("    if param(1) is "+quoted(st)+" then");
			if(play)lines.add("      play animation "+quoted(c[0])+" of me"+(c[1].isEmpty()?"":" looping"));
			if(t!=null)lines.add("      set the stateTimeout of me to "+quoted(t));
			lines.add("    end if");
		}
		if(!lines.isEmpty()){
			List<String> script=on.scriptList==null?new ArrayList<>():new ArrayList<>(on.scriptList);
			if(!script.isEmpty()&&!script.get(script.size()-1).isBlank())script.add("");
			script.add("on enterState");
			script.add("  -- (the Animator's states: their clips, and the exit times as stateTimeouts: STATE-MACHINE-SPEC-ja.md §15)");
			script.add("  if the long name of the target is the long name of me then");
			script.addAll(lines);
			script.add("  end if");
			script.add("  pass enterState");
			script.add("end enterState");
			on.setScript(String.join("\n",script));
		}
		on.changed();
		run.rep.taken.add(International.t("{0}: the Animator {1} → the states of {2}: {3}; it starts in {4}; each state plays its clip as it comes",
			where,m.file(),on.getShortName(),String.join(", ",m.states()),m.start().isEmpty()?"-":m.start()));
		if(!m.timed().isEmpty()){
			List<String> said=new ArrayList<>();
			for(java.util.Map.Entry<String,String> e:m.timed().entrySet()){
				String[] v=e.getValue().split(",",2);
				said.add(International.t("{0} → {1} after {2} s",e.getKey(),v[1],v[0]));
			}
			run.rep.taken.add(International.t("{0}: the exit times of the Animator {1} → stateTimeouts: {2}",where,m.file(),String.join("; ",said)));
		}
		if(!m.left().isEmpty())run.rep.notes.add(International.t("{0}: the Animator {1}'s transitions on its parameters are not taken in (a script sets the state): {2}",where,m.file(),String.join("; ",m.left())));
	}
	private static String quoted(String s){ return "\""+s.replace("\"","\" & quote & \"")+"\""; }
	private void inside(ONode3D n){ n.changed(); run.rep.nodes.add(n); }
	/** The cell size of the Grid on a Tilemap's parent (1, 1 when there is none) */
	private double[] gridCell(Ctx c,UnityYaml.Document transform){
		UnityYaml.Document father=c.byId.get(id(UnityYaml.get(transform.body,"m_Father")));
		UnityYaml.Document go=father==null?null:c.byId.get(id(UnityYaml.get(father.body,"m_GameObject")));
		Object cl=go==null?null:go.body.get("m_Component");
		if(cl instanceof List<?> l)for(Object o:l){
			UnityYaml.Document d=c.byId.get(id(UnityYaml.get(o,"component")));
			if(d!=null&&d.classId==156049354){ double[] v=v3(d.body.get("m_CellSize"),1,1,0); return new double[]{v[0],v[1]}; }
		}
		return new double[]{1,1};
	}

	private static boolean trigger(UnityYaml.Document col){ return "1".equals(String.valueOf(col.body.get("m_IsTrigger"))); }

	/** A trigger collider as the node's shape: hidden, its centre as its place */
	private void colliderShape(ONode3D n,UnityYaml.Document col){
		double[] center=v3(col.body.get("m_Center"),0,0,0);
		switch(col.classId){
			case 65:{ double[] s=v3(col.body.get("m_Size"),1,1,1); n.primitive="box "+num(s[0]/2)+","+num(s[1]/2)+","+num(s[2]/2); break; }
			case 135: n.primitive="sphere "+num(d(col.body.get("m_Radius"),0.5))+",16,8"; break;
			case 136:{ double r=d(col.body.get("m_Radius"),0.5),h=d(col.body.get("m_Height"),2); n.primitive="capsule "+num(r)+","+num(Math.max(0,h/2-r))+",16,4"; break; }
			default: n.primitive="box 0.5,0.5,0.5";
		}
		n.trigger=true;
		n.position=new float[]{(float)center[0],(float)center[1],-(float)center[2]};
		n.setVisible(false);
	}

	/** A transform's local place, made HyperZebra's: z the other way, the rotation's x and y the other way */
	static void place(ONode3D n,Map<String,Object> t,boolean wholeModel){
		double[] p=v3(t.get("m_LocalPosition"),0,0,0),s=v3(t.get("m_LocalScale"),1,1,1);
		Object r=t.get("m_LocalRotation");
		double qx=d(UnityYaml.get(r,"x"),0),qy=d(UnityYaml.get(r,"y"),0),qz=d(UnityYaml.get(r,"z"),0),qw=d(UnityYaml.get(r,"w"),1);
		float[] q=Math3D.quatNormalize(new float[]{(float)-qx,(float)-qy,(float)qz,(float)qw});
		// a whole model file: Unity mirrors the file's x, HyperZebra its z: half a turn round Y between them
		if(wholeModel)q=Math3D.quatMul(q,Math3D.quatAxisAngle(0,1,0,180));
		n.position=new float[]{(float)p[0],(float)p[1],-(float)p[2]};
		n.rotation=q;
		n.scale=new float[]{(float)s[0],(float)s[1],(float)s[2]};
	}

	/** The node of a MeshFilter's mesh, or null when it cannot be had */
	ONode3D meshNode(String name,Object ref,ONode3D parent,boolean hasKids) throws IOException, xTalkException {
		String guid=UnityYaml.text(ref,"guid");
		long fid=id(ref);
		if(BUILTIN_MESH.equals(guid)){
			String prim=switch((int)fid){
				case 10202 -> "box 0.5,0.5,0.5";
				case 10207 -> "sphere 0.5,24,12";
				case 10206 -> "cylinder 0.5,1,24";
				case 10208 -> "capsule 0.5,0.5,24,6";
				case 10209 -> "plane 5,5,1,1";
				case 10210 -> "quad";
				default -> null;
			};
			if(prim==null){ left.add("mesh "+fid); return null; }
			ONode3D n=run.world.addNode(ONode3D.MODEL,name);
			if(parent!=null)n.parentId=parent.id;
			n.primitive=prim.equals("quad")?"plane 0.5,0.5,1,1":prim;
			if(prim.equals("quad")){
				// a Quad faces Unity's -Z, HyperZebra's +Z after the mirror; a plane faces +Y: in a node of its own, turned
				ONode3D q=n;
				q.rotation=Math3D.quatFromEuler(90,0,0);
				ONode3D holder=run.world.addNode(ONode3D.MODEL,name);
				if(parent!=null)holder.parentId=parent.id;
				holder.primitive="box 0,0,0"; holder.pickable=false; holder.castsShadow=false;
				q.parentId=holder.id; q.name=name+" quad";
				inside(q);
				return holder;
			}
			return n;
		}
		String path=guid==null?null:run.pkg.guids.get(guid);
		if(path==null){ left.add("mesh "+guid); return null; }
		String lower=path.toLowerCase(Locale.ROOT);
		run.usedByScenes.add(path);
		if(lower.endsWith(".fbx")){
			byte[] data=run.pkg.bytes(path);
			Meta meta=meta(path);
			List<String> names=FbxReader.meshNames(data);
			String mesh=meta.meshName(fid);
			if(mesh==null||!names.contains(mesh)){
				if(names.size()!=1&&fid!=4300000)run.rep.notes.add(International.t("{0}: Unity's mesh {1} not found, the first mesh used",path,Long.toString(fid)));
				mesh=names.isEmpty()?null:names.get(0);
			}
			if(mesh==null){ left.add(path); return null; }
			String key=path+"|"+mesh;
			String asset=subMeshes.get(key);
			if(asset==null){
				EngineAssetImport.Choice cv=run.coverFor(choice,path);
				if(AssetLicenses.classOf(cv.license).equals(AssetLicenses.NOT_TAKEN)){
					run.rep.left.add(path+" — "+International.t("its licence keeps it out of an open stack: {0}",cv.license));
					return null;
				}
				File f=run.pkg.file(path);
				File dir=f.getParentFile();
				GltfReader.Files beside=uri->{
					File x=new File(dir,uri).getCanonicalFile();
					if(!x.getPath().startsWith(run.pkg.root.getCanonicalPath()))return null;
					return x.isFile()?java.nio.file.Files.readAllBytes(x.toPath()):null;
				};
				byte[] glb=FbxReader.meshGlb(data,beside,mesh,true,meta.globalScale,meta.fileUnits);
				GltfReader.read(glb,null);
				asset=Scene3DAssets.store(run.st,glb);
				subMeshes.put(key,asset);
				run.ledger(AssetLedger.ref3d(asset),cv,path);
			}
			ONode3D n=run.world.addNode(ONode3D.MODEL,name);
			if(parent!=null)n.parentId=parent.id;
			n.asset=asset; n.fileName=path.substring(path.lastIndexOf('/')+1);
			return n;
		}
		if(EngineAssetImport.GodotScene.isModelFile(lower))return wholeModel(path,name,parent,hasKids);
		left.add(path.substring(path.lastIndexOf('/')+1));
		return null;
	}

	/**
	 * A whole model file as a node. In a mesh of a GameObject with children, the model is a node of its own inside a holder
	 * (its half turn would turn the children too); {@code inGameObject} false: the node itself (a model's prefab).
	 */
	ONode3D wholeModel(String path,String name,ONode3D parent,boolean hasKids) throws IOException, xTalkException {
		EngineAssetImport.Choice cv=run.coverFor(choice,path);
		if(AssetLicenses.classOf(cv.license).equals(AssetLicenses.NOT_TAKEN)){
			run.rep.left.add(path+" — "+International.t("its licence keeps it out of an open stack: {0}",cv.license));
			return null;
		}
		File f=run.pkg.file(path);
		if(f==null){ run.rep.notes.add(International.t("{0} is missing: drawn without it",path)); return null; }
		run.usedByScenes.add(path);
		ONode3D n=run.world.addNode(ONode3D.MODEL,name);
		if(parent!=null)n.parentId=parent.id;
		try{ n.useFile(f); }
		catch(xTalkException x){ run.world.removeNode(n); run.rep.left.add(path+" — "+x.getMessage()); return null; }
		run.ledger(AssetLedger.ref3d(n.asset),cv,path);
		if(hasKids){
			ONode3D holder=run.world.addNode(ONode3D.MODEL,name);
			if(parent!=null)holder.parentId=parent.id;
			holder.primitive="box 0,0,0"; holder.pickable=false; holder.castsShadow=false;
			n.parentId=holder.id; n.name=name+" model";
			n.rotation=Math3D.quatAxisAngle(0,1,0,180);
			inside(n);
			innerModel.put(holder,n);
			return holder;
		}
		whole.add(n);
		return n;
	}

	ONode3D lightNode(String name,UnityYaml.Document l,ONode3D parent){
		ONode3D n=run.world.addNode(ONode3D.LIGHT,name);
		if(parent!=null)n.parentId=parent.id;
		int type=(int)d(l.body.get("m_Type"),2);
		n.pointLight=type!=1;
		n.spotLight=type==0;
		Object c=l.body.get("m_Color");
		n.lightColor=0xff000000|ch(UnityYaml.get(c,"r"))<<16|ch(UnityYaml.get(c,"g"))<<8|ch(UnityYaml.get(c,"b"));
		n.intensity=(float)d(l.body.get("m_Intensity"),1);
		n.range=(float)d(l.body.get("m_Range"),10);
		if(n.spotLight){ n.outerCone=(float)Math.max(0.1,Math.min(90,d(l.body.get("m_SpotAngle"),30)/2)); n.innerCone=Math.min(n.innerCone,n.outerCone); }
		n.shadows=d(UnityYaml.get(l.body,"m_Shadows","m_Type"),0)!=0;
		if(type==3||type==4)left.add("Area light");
		return n;
	}
	ONode3D cameraNode(String name,UnityYaml.Document c,ONode3D parent){
		ONode3D n=run.world.addNode(ONode3D.CAMERA,name);
		if(firstCamera==null){ firstCamera=n; firstCameraDoc=c; }
		if(parent!=null)n.parentId=parent.id;
		n.fieldOfView=(float)Math.max(1,Math.min(179,d(c.body.get("field of view"),60)));
		n.near=(float)Math.max(0.001,d(c.body.get("near clip plane"),0.3));
		n.far=(float)d(c.body.get("far clip plane"),1000);
		if(d(c.body.get("orthographic"),0)==1){ n.orthographic=true; n.orthoHeight=(float)(2*d(c.body.get("orthographic size"),5)); }
		return n;
	}

	// ================================================================== materials (.mat, §4.3)

	/** A MeshRenderer's materials on the node: a primitive takes the first; a model each slot its own */
	void materials(ONode3D n,Object list,Ctx c) throws xTalkException {
		if(!(list instanceof List<?> l))return;
		for(int i=0;i<l.size();i++){
			Object ref=l.get(i);
			String guid=UnityYaml.text(ref,"guid");
			if(guid==null||BUILTIN_EXTRA.equals(guid)||id(ref)==0)continue;
			String path=run.pkg.guids.get(guid);
			if(path==null||!path.toLowerCase(Locale.ROOT).endsWith(".mat")){ continue; }
			run.usedByScenes.add(path);
			Map<String,String> props=material(path,n.name);
			if(props==null)continue;
			if(n.asset.isEmpty()){
				if(i>0)break;
				for(Map.Entry<String,String> e:props.entrySet())n.setProperty(e.getKey(),e.getValue());
			}else if(i<n.slotCount()){
				OMaterial3D m=n.materialObject(i,true);
				for(Map.Entry<String,String> e:props.entrySet())m.setProperty(e.getKey(),e.getValue());
			}
		}
	}

	private final Map<String,Map<String,String>> mats=new HashMap<>();

	/** A Unity material's colour, finish and pictures as HyperZebra's material properties (null: it cannot be read) */
	@SuppressWarnings("unchecked")
	Map<String,String> material(String path,String forNode){
		if(mats.containsKey(path))return mats.get(path);
		Map<String,String> out=new java.util.LinkedHashMap<>();
		try{
			List<UnityYaml.Document> docs=UnityYaml.documents(EnginePackage.text(run.pkg.bytes(path)));
			UnityYaml.Document m=null;
			for(UnityYaml.Document d:docs)if(d.classId==21||d.type.equals("Material"))m=d;
			if(m==null){ mats.put(path,null); return null; }
			Map<String,Object> tex=new HashMap<>(),floats=new HashMap<>(),colors=new HashMap<>();
			flatten(UnityYaml.get(m.body,"m_SavedProperties","m_TexEnvs"),tex);
			flatten(UnityYaml.get(m.body,"m_SavedProperties","m_Floats"),floats);
			flatten(UnityYaml.get(m.body,"m_SavedProperties","m_Colors"),colors);
			String shaderGuid=UnityYaml.text(m.body,"m_Shader","guid");
			long shaderId=id(UnityYaml.get(m.body,"m_Shader"));
			boolean standard=BUILTIN_EXTRA.equals(shaderGuid)&&(shaderId==46||shaderId==45);
			boolean unlit=BUILTIN_EXTRA.equals(shaderGuid)&&(shaderId==10752||shaderId==10755||shaderId==10750)
				||"650dd9526735d5b46b79224bc6e94025".equals(shaderGuid);
			boolean urp="933532a4fcc9baf4fa0491de14d08ed7".equals(shaderGuid)||"8d2bb70cbf9db8d4da26e15b26e74248".equals(shaderGuid);
			if(!standard&&!unlit&&!urp)run.rep.notes.add(International.t("{0}: the {1} of {2} drawn as plain colour",path,"shader",forNode));
			Object col=colors.containsKey("_BaseColor")?colors.get("_BaseColor"):colors.get("_Color");
			int alpha=255;
			if(col!=null){
				out.put("color",ch(UnityYaml.get(col,"r"))+","+ch(UnityYaml.get(col,"g"))+","+ch(UnityYaml.get(col,"b")));
				alpha=ch(UnityYaml.get(col,"a"));
			}
			if(floats.containsKey("_Metallic"))out.put("metallic",num(d(floats.get("_Metallic"),0)));
			Object smooth=floats.containsKey("_Smoothness")?floats.get("_Smoothness"):floats.get("_Glossiness");
			if(smooth!=null)out.put("roughness",num(Math.max(0,Math.min(1,1-d(smooth,0.5)))));
			double mode=d(floats.get("_Mode"),0),surface=d(floats.get("_Surface"),0),clip=d(floats.get("_AlphaClip"),0);
			if(mode==1||clip==1)out.put("cutout","true");
			if((mode==2||mode==3||surface==1)&&alpha<255)out.put("alpha",num(alpha/255.0));
			if(unlit)out.put("unlit","true");
			String main=texPath(tex.containsKey("_BaseMap")?tex.get("_BaseMap"):tex.get("_MainTex"));
			if(main!=null){ String t=run.texture(choice,main); if(t!=null)out.put("texture",t); }
			String nrm=texPath(tex.get("_BumpMap"));
			if(nrm!=null){ String t=run.texture(choice,nrm); if(t!=null)out.put("normaltexture",t); }
			String occ=texPath(tex.get("_OcclusionMap"));
			if(occ!=null){ String t=run.texture(choice,occ); if(t!=null)out.put("occlusiontexture",t); }
			String keywords=String.valueOf(m.body.get("m_ShaderKeywords"))+" "+String.valueOf(m.body.get("m_ValidKeywords"));
			Object em=colors.get("_EmissionColor");
			if(em!=null&&keywords.contains("_EMISSION")){
				int r=ch(UnityYaml.get(em,"r")),g=ch(UnityYaml.get(em,"g")),b=ch(UnityYaml.get(em,"b"));
				if(r+g+b>0)out.put("emissive",r+","+g+","+b);
				String et=texPath(tex.get("_EmissionMap"));
				if(et!=null){ String t=run.texture(choice,et); if(t!=null)out.put("emissivetexture",t); }
			}
			if(texPath(tex.get("_MetallicGlossMap"))!=null||texPath(tex.get("_SpecGlossMap"))!=null)
				run.rep.notes.add(International.t("{0}: {1}'s texture scale and extra maps were left out",path,forNode));
		}catch(IOException|RuntimeException e){
			run.rep.notes.add(path+": "+e.getMessage());
			mats.put(path,null);
			return null;
		}
		mats.put(path,out);
		return out;
	}
	/** Unity's lists of one-key maps (- _MainTex: {…}) as one map */
	@SuppressWarnings("unchecked")
	private static void flatten(Object list,Map<String,Object> into){
		if(list instanceof List<?> l)for(Object o:l)if(o instanceof Map<?,?> m)for(Map.Entry<?,?> e:m.entrySet())into.put(String.valueOf(e.getKey()),e.getValue());
		if(list instanceof Map<?,?> m)for(Map.Entry<?,?> e:m.entrySet())into.put(String.valueOf(e.getKey()),e.getValue());
	}
	private String texPath(Object env){
		if(env==null)return null;
		Object t=UnityYaml.get(env,"m_Texture");
		String g=UnityYaml.text(t,"guid");
		String p=g==null||id(t)==0?null:run.pkg.guids.get(g);
		if(p!=null)run.usedByScenes.add(p);
		return p;
	}

	// ================================================================== a model's .meta (ModelImporter)

	static final class Meta {
		float globalScale=1;
		boolean fileUnits=true;
		final Map<Long,String> meshes=new HashMap<>();
		String meshName(long fileId){ return meshes.get(fileId); }
	}
	Meta meta(String path){
		Meta m=new Meta();
		File f=run.pkg.file(path+".meta");
		if(f==null)return m;
		try{
			List<UnityYaml.Document> docs=UnityYaml.documents(EnginePackage.text(java.nio.file.Files.readAllBytes(f.toPath())));
			if(docs.isEmpty())return m;
			Map<String,Object> body=docs.get(0).body;
			Object mi=body.get("ModelImporter");
			@SuppressWarnings("unchecked") Map<String,Object> imp=mi instanceof Map<?,?> x?(Map<String,Object>)x:body;
			m.globalScale=(float)d(UnityYaml.get(imp,"meshes","globalScale"),1);
			m.fileUnits=!"0".equals(UnityYaml.text(imp,"meshes","useFileScale"));
			Object table=imp.get("internalIDToNameTable");
			if(table instanceof List<?> l)for(Object o:l){
				Object first=UnityYaml.get(o,"first");
				String nm=UnityYaml.text(o,"second");
				if(first instanceof Map<?,?> fm&&fm.get("43")!=null&&nm!=null)try{ m.meshes.put(Long.parseLong(String.valueOf(fm.get("43"))),nm); }catch(NumberFormatException e){ /* skip */ }
			}
			Object recycle=imp.get("fileIDToRecycleName");
			if(recycle instanceof Map<?,?> rm)for(Map.Entry<?,?> e:rm.entrySet())try{ m.meshes.putIfAbsent(Long.parseLong(String.valueOf(e.getKey())),String.valueOf(e.getValue())); }catch(NumberFormatException x){ /* skip */ }
		}catch(IOException|RuntimeException e){ /* the defaults */ }
		return m;
	}

	// ================================================================== values

	/** A propertyPath (m_LocalPosition.x, m_Materials.Array.data[0]) set in a document's body */
	@SuppressWarnings("unchecked")
	static void set(Map<String,Object> body,String path,String value,Map<String,Object> ref){
		String[] parts=path.split("\\.");
		Object at=body;
		for(int i=0;i<parts.length;i++){
			String p=parts[i];
			boolean last=i==parts.length-1;
			if(p.equals("Array")&&at instanceof List)continue;
			if(p.startsWith("data[")&&p.endsWith("]")&&at instanceof List<?>){
				List<Object> l=(List<Object>)at;
				int k;
				try{ k=Integer.parseInt(p.substring(5,p.length()-1)); }catch(NumberFormatException e){ return; }
				while(l.size()<=k)l.add(new java.util.LinkedHashMap<String,Object>());
				if(last){ l.set(k,ref!=null&&id(ref)!=0?ref:value); return; }
				at=l.get(k);
				continue;
			}
			if(!(at instanceof Map))return;
			Map<String,Object> m=(Map<String,Object>)at;
			if(last){ m.put(p,ref!=null&&id(ref)!=0?ref:value); return; }
			Object next=m.get(p);
			if(next==null||next instanceof String){ next=new java.util.LinkedHashMap<String,Object>(); m.put(p,next); }
			at=next;
		}
	}

	// ================================================================== ParticleSystem (PARTICLE-3D-SPEC-ja.md §9)

	/** Each ParticleSystem taken in: its emitter node and how many its bursts send (a sub-emitter's count) */
	private final Map<UnityYaml.Document,ONode3D> systems=new java.util.IdentityHashMap<>();
	private final Map<ONode3D,Integer> burstOf=new java.util.IdentityHashMap<>();
	/** Emitters whose collision sub-emitter is another system: {emitter node, that system's document} */
	private final List<Object[]> subs=new ArrayList<>();

	/** The sub-emitters at a hit, once all the systems are made: the emitter names the other; that one sends only when told */
	private void subEmitters(){
		for(Object[] x:subs){
			ONode3D n=(ONode3D)x[0],sub=systems.get((UnityYaml.Document)x[1]);
			if(sub==null||sub.emitter==null)continue;
			try{
				n.emitter.setProperty("subemitter",sub.name);
				n.emitter.setProperty("subemitcount",Integer.toString(Math.max(1,Math.min(100,burstOf.getOrDefault(sub,1)))));
				sub.emitter.setProperty("emitrate","0");
			}catch(xTalkException ignored){}
		}
		subs.clear();
	}

	/**
	 * A ParticleSystem (and its renderer) as an emitter3D: the main module (life, speed, size, colour, gravity, the most out,
	 * the space, looping, prewarm, play on awake), emission (the rate; bursts as a short run), the shape, the colour, size
	 * and rotation over life, noise as turbulence, collision, the collision sub-emitter, the texture sheet as a flipbook;
	 * the renderer's mode and its material's picture and blend. The emitter's y is the system's z (the caller turns it).
	 */
	private ONode3D particleSystem(Ctx c,String name,UnityYaml.Document ps,UnityYaml.Document psr,ONode3D parent) throws xTalkException {
		EngineParticles.Made md=new EngineParticles.Made();
		Map<String,Object> b=ps.body;
		Object init=b.get("InitialModule");
		double length=Math.max(0.01,d(b.get("lengthInSec"),5));
		boolean looping=!"0".equals(String.valueOf(b.get("looping")));
		double[] life=minMax(UnityYaml.get(init,"startLifetime"),5,md,"startLifetime");
		md.put("lifetime",EngineParticles.range(Math.max(0.01,life[0]),Math.max(0.01,life[1])));
		double[] speed=minMax(UnityYaml.get(init,"startSpeed"),5,md,"startSpeed");
		md.put("speed",EngineParticles.range(Math.min(speed[0],speed[1]),Math.max(speed[0],speed[1])));
		double[] size=minMax(UnityYaml.get(init,"startSize"),1,md,"startSize");
		if(Math.abs(size[0]-size[1])>1e-6)md.near.add("startSize");
		double size0=(size[0]+size[1])/2;
		double[] grav=minMax(UnityYaml.get(init,"gravityModifier"),0,md,"gravityModifier");
		md.put("gravity","0,"+num(-9.81*(grav[0]+grav[1])/2)+",0");
		md.put("maxParticles",num(Math.max(1,Math.min(Emitters3D.CARD_MAX,d(UnityYaml.get(init,"maxNumParticles"),1000)))));
		int space=(int)d(b.get("moveWithTransform"),0);
		md.put("space",space==0?"local":"world");
		if(space==2)md.near.add("customSimulationSpace");
		if(d(b.get("startDelay"),0)>0||d(UnityYaml.get(b,"startDelay","scalar"),0)>0)md.near.add("startDelay");
		if("0".equals(String.valueOf(b.get("playOnAwake"))))md.emitting=false;
		if("1".equals(String.valueOf(b.get("prewarm")))&&looping)md.put("prewarm",num(length));
		// emission: the rate, and bursts (one at the start of a run that does not loop: a short run of that many)
		Object em=b.get("EmissionModule");
		double rate=0; int bursts=0; boolean burstNear=false;
		if(!"0".equals(String.valueOf(UnityYaml.get(em,"enabled")))){
			Object r=UnityYaml.get(em,"rateOverTime");
			if(r==null)r=UnityYaml.get(em,"rate");
			double[] rr=minMax(r,10,md,"rateOverTime");
			rate=(rr[0]+rr[1])/2;
			if(d(UnityYaml.get(em,"rateOverDistance","scalar"),0)>0)md.near.add("rateOverDistance");
			if(UnityYaml.get(em,"m_Bursts") instanceof List<?> bl)for(Object bu:bl){
				double n=UnityYaml.get(bu,"countCurve")!=null?d(UnityYaml.get(bu,"countCurve","scalar"),30):(d(UnityYaml.get(bu,"minCount"),30)+d(UnityYaml.get(bu,"maxCount"),30))/2;
				bursts+=(int)Math.round(n);
				if(d(UnityYaml.get(bu,"time"),0)>0.05||d(UnityYaml.get(bu,"cycleCount"),1)>1)burstNear=true;
			}
		}
		if(bursts>0&&rate==0&&!looping){
			md.put("emitRate",num(bursts/0.05));
			md.put("duration","0.05");
			if(burstNear)md.near.add("m_Bursts");
		}else{
			if(bursts>0){ rate+=bursts/length; md.near.add("m_Bursts"); }
			md.put("emitRate",num(rate));
			if(!looping)md.put("duration",num(length));
		}
		// the shape (in the emitter's own space: its y is Unity's z, its z Unity's y)
		Object sh=b.get("ShapeModule");
		if(!"0".equals(String.valueOf(UnityYaml.get(sh,"enabled")))){
			int type=(int)d(UnityYaml.get(sh,"type"),4);
			double radius=UnityYaml.get(sh,"radius") instanceof Map?d(UnityYaml.get(sh,"radius","value"),1):d(UnityYaml.get(sh,"radius"),1);
			double thick=d(UnityYaml.get(sh,"radiusThickness"),1);
			double angle=Math.max(0,Math.min(90,d(UnityYaml.get(sh,"angle"),25)));
			double[] sc=UnityYaml.get(sh,"m_Scale")!=null?v3(UnityYaml.get(sh,"m_Scale"),1,1,1):new double[]{d(UnityYaml.get(sh,"boxX"),1),d(UnityYaml.get(sh,"boxY"),1),d(UnityYaml.get(sh,"boxZ"),1)};
			switch(type){
				case 0: case 1: md.put("emitShape",(type==1||thick==0?"shell ":"sphere ")+num(radius)); md.put("direction","outward"); md.put("spread","0"); break;
				case 2: case 3: md.put("emitShape",(type==3||thick==0?"shell ":"sphere ")+num(radius)); md.put("direction","0,1,0"); md.put("spread","90"); md.near.add("Hemisphere"); break;
				case 4: case 7: case 8: case 9: md.put("emitShape","cone "+num(angle)+","+num(radius)); md.put("direction","0,1,0"); if(type!=4)md.near.add("Cone"); break;
				case 5: case 15: case 16: md.put("emitShape","box "+num(sc[0])+","+num(sc[2])+","+num(sc[1])); md.put("direction","0,1,0"); md.put("spread","0"); if(type!=5)md.near.add("Box"); break;
				case 10: case 11: md.put("emitShape",(type==11||thick==0?"ring ":"disc ")+num(radius)); md.put("direction","outward"); md.put("spread","0"); break;
				case 12: md.put("emitShape","line "+num(-radius)+",0,0,"+num(radius)+",0,0"); md.put("direction","0,0,1"); md.put("spread","0"); break;
				case 17: md.put("emitShape","ring "+num(radius)); md.put("direction","outward"); md.put("spread","0"); md.near.add("Donut"); break;
				default: md.put("direction","0,1,0"); md.put("spread","0"); md.near.add("shape "+type);
			}
			if(d(UnityYaml.get(sh,"randomDirectionAmount"),0)>0||d(UnityYaml.get(sh,"sphericalDirectionAmount"),0)>0)md.near.add("randomDirection");
		}else{ md.put("direction","0,1,0"); md.put("spread","0"); }
		// colour: the start colour × the colour over life's ends
		double[] c0=gradientEnds(UnityYaml.get(init,"startColor"),md,"startColor");
		double[] cl={1,1,1,1,1,1,1,1};
		Object cm=b.get("ColorModule");
		if("1".equals(String.valueOf(UnityYaml.get(cm,"enabled"))))cl=gradientEnds(UnityYaml.get(cm,"gradient"),md,"colorOverLifetime");
		md.put("color",EngineParticles.rgb(c0[0]*cl[0],c0[1]*cl[1],c0[2]*cl[2])+","+EngineParticles.rgb(c0[4]*cl[4],c0[5]*cl[5],c0[6]*cl[6]));
		md.put("opacity",EngineParticles.range(Math.round(c0[3]*cl[3]*100),Math.round(c0[7]*cl[7]*100)));
		// size over life
		double[] se={1,1};
		Object sm=b.get("SizeModule");
		if("1".equals(String.valueOf(UnityYaml.get(sm,"enabled"))))se=curveEnds(UnityYaml.get(sm,"curve"),md,"sizeOverLifetime");
		// rotation over life (radians a second)
		Object rm=b.get("RotationModule");
		if("1".equals(String.valueOf(UnityYaml.get(rm,"enabled")))){
			double[] rr=minMax(UnityYaml.get(rm,"curve"),0.7853982,md,"rotationOverLifetime");
			md.put("spin",EngineParticles.range(Math.toDegrees(Math.min(rr[0],rr[1])),Math.toDegrees(Math.max(rr[0],rr[1]))));
		}
		Object nm=b.get("NoiseModule");
		if("1".equals(String.valueOf(UnityYaml.get(nm,"enabled")))){
			double[] st=minMax(UnityYaml.get(nm,"strength"),1,md,"noise");
			md.put("turbulence",num((st[0]+st[1])/2)+","+num(Math.max(0.01,d(UnityYaml.get(nm,"frequency"),0.5))));
			md.near.add("noise");
		}
		Object col=b.get("CollisionModule");
		boolean collides="1".equals(String.valueOf(UnityYaml.get(col,"enabled")));
		if(collides){
			boolean world=d(UnityYaml.get(col,"type"),0)==1;
			md.put("collide",world?"physics":"ground 0");
			if(!world)md.near.add("collision planes");
			double[] bo=minMax(UnityYaml.get(col,"m_Bounce"),1,md,"bounce");
			md.put("collideBounce",num(Math.max(0,Math.min(1,(bo[0]+bo[1])/2))));
			Object ll=UnityYaml.get(col,"m_LifetimeLoss");
			if(ll!=null){ double[] l=minMax(ll,0,md,"lifetimeLoss"); md.put("collideLife",num(Math.max(0,1-(l[0]+l[1])/2))); }
		}
		Object sub=b.get("SubModule");
		if("1".equals(String.valueOf(UnityYaml.get(sub,"enabled")))){
			UnityYaml.Document at=null;
			if(UnityYaml.get(sub,"subEmitters") instanceof List<?> sl){
				for(Object x:sl){
					UnityYaml.Document d=c.byId.get(id(UnityYaml.get(x,"emitter")));
					if(d==null)continue;
					if(d(UnityYaml.get(x,"type"),0)==1&&at==null)at=d; else md.near.add("subEmitters");
				}
			}else{
				// (older Unity: one field a kind)
				UnityYaml.Document d=c.byId.get(id(UnityYaml.get(sub,"subEmitterCollision")));
				if(d==null)d=c.byId.get(id(UnityYaml.get(sub,"subEmitterCollision0")));
				at=d;
				if(id(UnityYaml.get(sub,"subEmitterBirth"))!=0||id(UnityYaml.get(sub,"subEmitterDeath"))!=0||id(UnityYaml.get(sub,"subEmitterBirth0"))!=0||id(UnityYaml.get(sub,"subEmitterDeath0"))!=0)md.near.add("subEmitters");
			}
			if(at!=null){ if(!collides){ md.put("collide","ground 0"); md.near.add("collision"); } subs.add(new Object[]{null,at}); }
		}
		Object ts=b.get("UVModule");
		if("1".equals(String.valueOf(UnityYaml.get(ts,"enabled")))){
			int tx=(int)d(UnityYaml.get(ts,"tilesX"),1),ty=(int)d(UnityYaml.get(ts,"tilesY"),1);
			if(tx>1||ty>1)md.put("particleFrames",Math.min(64,tx)+","+Math.min(64,ty));
		}
		for(String mod:new String[]{"VelocityModule","ForceModule","ClampVelocityModule","InheritVelocityModule","ExternalForcesModule","ColorBySpeedModule","SizeBySpeedModule","RotationBySpeedModule","LightsModule","TrailModule","CustomDataModule"})
			if("1".equals(String.valueOf(UnityYaml.get(b.get(mod),"enabled"))))md.near.add(mod.replace("Module",""));
		// the renderer: billboard, stretched, flat, upright; its material's picture and blend
		boolean add=false;
		if(psr!=null){
			int mode=(int)d(psr.body.get("m_RenderMode"),0);
			switch(mode){
				case 1:{ md.put("facing","velocity"); double vs=d(psr.body.get("m_VelocityScale"),0); md.put("stretch",num(vs>0?vs:Math.max(0.05,d(psr.body.get("m_LengthScale"),2)*0.05))); md.near.add("stretch"); break; }
				case 2: md.put("facing","flat"); break;
				case 3: md.put("facing","up"); break;
				case 4: md.near.add("mesh particles"); break;
				default: break;
			}
			Object mats=psr.body.get("m_Materials");
			if(mats instanceof List<?> ml&&!ml.isEmpty()){
				String guid=UnityYaml.text(ml.get(0),"guid");
				String path=guid==null?null:run.pkg.guids.get(guid);
				if(path!=null&&path.toLowerCase(Locale.ROOT).endsWith(".mat")){
					run.usedByScenes.add(path);
					add=particleMaterial(path,md);
				}
			}
		}
		if(add)md.put("blend","add");
		md.put("size",EngineParticles.range(Math.max(0,size0*se[0]),Math.max(0,size0*se[1])));
		ONode3D n=EngineParticles.make(run,choice.entry.path,name,md,parent);
		if(!subs.isEmpty()&&subs.get(subs.size()-1)[0]==null)subs.get(subs.size()-1)[0]=n;
		systems.put(ps,n);
		burstOf.put(n,Math.max(1,bursts));
		return n;
	}

	/** A particle material: its picture as the particle; true when it adds (Unity's additive particle shaders, URP's _Blend 2) */
	private boolean particleMaterial(String path,EngineParticles.Made md){
		try{
			UnityYaml.Document m=null;
			for(UnityYaml.Document d:UnityYaml.documents(EnginePackage.text(run.pkg.bytes(path))))if(d.classId==21||d.type.equals("Material"))m=d;
			if(m==null)return false;
			Map<String,Object> tex=new HashMap<>(),floats=new HashMap<>();
			flatten(UnityYaml.get(m.body,"m_SavedProperties","m_TexEnvs"),tex);
			flatten(UnityYaml.get(m.body,"m_SavedProperties","m_Floats"),floats);
			String main=texPath(tex.containsKey("_BaseMap")?tex.get("_BaseMap"):tex.get("_MainTex"));
			if(main!=null){ String t=run.texture(choice,main); if(t!=null)md.put("particle",t); }
			String nameOf=String.valueOf(m.body.get("m_Name")).toLowerCase(Locale.ROOT);
			return d(floats.get("_Blend"),0)==2||d(floats.get("_DstBlend"),0)==1&&d(floats.get("_SrcBlend"),5)!=0||nameOf.contains("additive");
		}catch(IOException|RuntimeException e){ run.rep.notes.add(path+": "+e.getMessage()); return false; }
	}

	/** A MinMaxCurve's least and most: a constant, two constants; a curve (or two) by its multiplier, named as near */
	private static double[] minMax(Object curve,double otherwise,EngineParticles.Made md,String what){
		if(curve==null)return new double[]{otherwise,otherwise};
		if(!(curve instanceof Map))return new double[]{d(curve,otherwise),d(curve,otherwise)};
		int state=(int)d(UnityYaml.get(curve,"minMaxState"),0);
		double max=d(UnityYaml.get(curve,"scalar"),otherwise),min=d(UnityYaml.get(curve,"minScalar"),max);
		switch(state){
			case 3: return new double[]{min,max};
			case 1: case 2:{ md.near.add(what); double[] e=ends(UnityYaml.get(curve,"maxCurve")); return e==null?new double[]{max,max}:new double[]{max*Math.min(e[0],e[1]),max*Math.max(e[0],e[1])}; }
			default: return new double[]{max,max};
		}
	}
	/** A MinMaxCurve over life's value at the start and the end (a constant: both its value) */
	private static double[] curveEnds(Object curve,EngineParticles.Made md,String what){
		if(!(curve instanceof Map))return new double[]{1,1};
		int state=(int)d(UnityYaml.get(curve,"minMaxState"),1);
		double k=d(UnityYaml.get(curve,"scalar"),1);
		if(state==0)return new double[]{k,k};
		double[] e=ends(UnityYaml.get(curve,"maxCurve"));
		if(state!=1)md.near.add(what);
		return e==null?new double[]{k,k}:new double[]{k*e[0],k*e[1]};
	}
	/** An AnimationCurve's first and last key values */
	private static double[] ends(Object anim){
		Object keys=UnityYaml.get(anim,"m_Curve");
		if(!(keys instanceof List<?> l)||l.isEmpty())return null;
		if(l.size()>2)return new double[]{d(UnityYaml.get(l.get(0),"value"),1),d(UnityYaml.get(l.get(l.size()-1),"value"),1)};
		return new double[]{d(UnityYaml.get(l.get(0),"value"),1),d(UnityYaml.get(l.get(l.size()-1),"value"),1)};
	}
	/** A MinMaxGradient's colour at the start and the end: {r,g,b,a, r,g,b,a} (0-1) */
	private static double[] gradientEnds(Object g,EngineParticles.Made md,String what){
		if(!(g instanceof Map))return new double[]{1,1,1,1,1,1,1,1};
		int state=(int)d(UnityYaml.get(g,"minMaxState"),0);
		switch(state){
			case 0:{ double[] c=rgba(UnityYaml.get(g,"maxColor")); return new double[]{c[0],c[1],c[2],c[3],c[0],c[1],c[2],c[3]}; }
			case 2:{ md.near.add(what); double[] a=rgba(UnityYaml.get(g,"minColor")),b=rgba(UnityYaml.get(g,"maxColor")); double[] m={(a[0]+b[0])/2,(a[1]+b[1])/2,(a[2]+b[2])/2,(a[3]+b[3])/2}; return new double[]{m[0],m[1],m[2],m[3],m[0],m[1],m[2],m[3]}; }
			case 1: return gradient(UnityYaml.get(g,"maxGradient"),md,what);
			default: md.near.add(what); return gradient(UnityYaml.get(g,"maxGradient"),md,what);
		}
	}
	private static double[] gradient(Object gr,EngineParticles.Made md,String what){
		int nc=(int)Math.max(1,Math.min(8,d(UnityYaml.get(gr,"m_NumColorKeys"),2))),na=(int)Math.max(1,Math.min(8,d(UnityYaml.get(gr,"m_NumAlphaKeys"),2)));
		if(nc>2||na>2)md.near.add(what);
		double[] c0=rgba(UnityYaml.get(gr,"key0")),c1=rgba(UnityYaml.get(gr,"key"+(nc-1))),a1=rgba(UnityYaml.get(gr,"key"+(na-1)));
		return new double[]{c0[0],c0[1],c0[2],c0[3],c1[0],c1[1],c1[2],a1[3]};
	}
	private static double[] rgba(Object c){ return new double[]{d(UnityYaml.get(c,"r"),1),d(UnityYaml.get(c,"g"),1),d(UnityYaml.get(c,"b"),1),d(UnityYaml.get(c,"a"),1)}; }

	static long id(Object ref){
		Object f=ref instanceof Map<?,?> m?m.get("fileID"):ref;
		if(f==null)return 0;
		try{ return Long.parseLong(String.valueOf(f).trim()); }catch(NumberFormatException e){ return 0; }
	}
	static double d(Object o,double otherwise){
		if(o==null)return otherwise;
		try{ return Double.parseDouble(String.valueOf(o).trim()); }catch(NumberFormatException e){ return otherwise; }
	}
	static double[] v3(Object o,double x,double y,double z){ return new double[]{d(UnityYaml.get(o,"x"),x),d(UnityYaml.get(o,"y"),y),d(UnityYaml.get(o,"z"),z)}; }
	/** A Unity colour channel (0-1) as 0-255 */
	static int ch(Object o){ return (int)Math.round(Math.max(0,Math.min(1,d(o,1)))*255); }
	static String num(double v){ return GodotText.num(Math.round(v*10000)/10000.0); }
}
