import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Takes the chosen files of a package (EnginePackage) into the stack (ENGINE-ASSETS-SPEC-ja.md §2, §4.4, F1): a model becomes a
 * model3D in the card's (or background's) 3D space, stood on the floor in a row; a picture an icon resource; a sound a sound
 * resource ({@code play "name"}); a Godot scene (.tscn) its nodes in the 3D space ({@link GodotScene}). Every asset kept is
 * written in the stack's ledger (AssetLedger) with the licence the author chose. An asset whose licence keeps it out (class E,
 * E10) or is still unknown is not taken in. The report says what was made, what was changed on the way and what was left.
 */
final class EngineAssetImport {
	private EngineAssetImport(){}

	private static final java.awt.font.FontRenderContext FRC=new java.awt.font.FontRenderContext(null,true,true);
	/** How wide Godot's own font (Open Sans SemiBold) draws a line of text: as wide as Arial Bold does, near enough (measured:
	 *  2 pixels off a line). Label3D here and the Controls of a whole Godot project (GodotProjectImport) are sized by it */
	static double godotTextWidth(String text,int size){
		if(text.isEmpty())return 0;
		return new java.awt.Font("Arial",java.awt.Font.BOLD,size).getStringBounds(text,FRC).getWidth();
	}

	/** How tall Godot's own font's line is (23 at 16 pixels) */
	static int godotLineHeight(int size){ return (int)Math.ceil(size*1.4); }

	/** A file to take in and the licence the author chose for it */
	static final class Choice {
		final EnginePackage.Entry entry;
		String license,origin="",author;
		Choice(EnginePackage.Entry e){ entry=e; license=e.license.license; author=e.author; }
	}

	static final class Report {
		final List<String> taken=new ArrayList<>(),notes=new ArrayList<>(),left=new ArrayList<>();
		/** The nodes made, for the author to find them */
		final List<ONode3D> nodes=new ArrayList<>();
		String text(){
			StringBuilder b=new StringBuilder();
			if(!taken.isEmpty()){ b.append(International.t("Taken in:")).append('\n'); for(String s:taken)b.append("  ").append(s).append('\n'); }
			if(!notes.isEmpty()){ b.append(International.t("Changed on the way:")).append('\n'); for(String s:notes)b.append("  ").append(s).append('\n'); }
			if(!left.isEmpty()){ b.append(International.t("Not taken in:")).append('\n'); for(String s:left)b.append("  ").append(s).append('\n'); }
			return b.toString().trim();
		}
		/** One line a thing: taken / changed / left, a tab, what */
		String tsv(){
			StringBuilder b=new StringBuilder();
			for(String s:taken)b.append("taken\t").append(s).append('\n');
			for(String s:notes)b.append("changed\t").append(s).append('\n');
			for(String s:left)b.append("left\t").append(s).append('\n');
			return b.toString();
		}
	}

	/** A choice for every entry, with the licences the package's documents say (the ones that cannot be taken in are reported) */
	static List<Choice> all(EnginePackage pkg){
		List<Choice> out=new ArrayList<>();
		for(EnginePackage.Entry e:pkg.entries)out.add(new Choice(e));
		return out;
	}

	/**
	 * The importAssets3D command: every file of the package at f into the current card's (or background's) 3D space; the
	 * licence given is for the files whose documents name none. The report, one line a thing (taken/changed/left, a tab, what).
	 */
	static String command(OStack st,File f,boolean background,String license) throws IOException { return command(st,f,background,license,false); }
	static String command(OStack st,File f,boolean background,String license,boolean baked) throws IOException {
		if(license!=null&&!license.isEmpty()&&AssetLicenses.classOf(license).equals(AssetLicenses.UNKNOWN))
			throw new IllegalArgumentException(International.t("Unknown licence: {0}",license));
		try(EnginePackage pkg=EnginePackage.open(f)){
			List<Choice> choices=all(pkg);
			if(license!=null&&!license.isEmpty())for(Choice c:choices)if(!c.entry.license.known())c.license=license;
			return run(pkg,choices,st.curCard,background,baked).tsv().trim();
		}
	}

	/** Takes them into the card's 3D space and resources (background: into its background's) */
	static Report run(EnginePackage pkg,List<Choice> choices,OCard card,boolean background){ return run(pkg,choices,card,background,false); }
	/** baked: tile maps drawn into card pictures (the tiles2D user properties), not tile layers */
	static Report run(EnginePackage pkg,List<Choice> choices,OCard card,boolean background,boolean baked){
		Report rep=new Report();
		OStack st=card.stack;
		OCardBase into=background&&card.bg!=null?card.bg:card;
		Run run=new Run(pkg,st,into,rep);
		run.baked=baked;
		// the scenes first: a file a scene uses comes in with it, not a second time on its own
		List<Choice> ordered=new ArrayList<>();
		for(Choice c:choices)if(first(c.entry.type))ordered.add(c);
		for(Choice c:choices)if(!first(c.entry.type))ordered.add(c);
		for(Choice c:ordered){
			EnginePackage.Entry e=c.entry;
			if(!first(e.type)&&run.usedByScenes.contains(e.path))continue; // (it came in with its scene, map or sprite)
			if(!e.takenIn()){ rep.left.add(e.path+" — "+International.t(e.notTaken)); continue; }
			String klass=AssetLicenses.classOf(c.license);
			if(klass.equals(AssetLicenses.NOT_TAKEN)){ rep.left.add(e.path+" — "+International.t("its licence keeps it out of an open stack: {0}",c.license)); continue; }
			if(klass.equals(AssetLicenses.UNKNOWN)){ rep.left.add(e.path+" — "+International.t("choose its licence first")); continue; }
			try{
				switch(e.type){
					case "model": run.model(c); break;
					case "texture": EngineImport2D.picture(run,c); break;
					case "sprite": EngineImport2D.aseprite(run,c); break;
					case "tilemap": EngineImport2D.tileMap(run,c); break;
					case "font": EngineImport2D.font(run,c); break;
					case "resource": EngineImport2D.godotResource(run,c); break;
					case "sound": run.sound(c); break;
					case "scene": if(e.path.toLowerCase(Locale.ROOT).endsWith(".unity"))new UnityPrefabImport(run,c).readScene(); else new GodotScene(run,c).read(); break;
					case "prefab": new UnityPrefabImport(run,c).read(); break;
					default: rep.left.add(e.path+" — "+International.t("This comes in a later version"));
				}
			}catch(IOException|xTalkException|RuntimeException x){
				rep.left.add(e.path+" — "+(x instanceof IllegalArgumentException?ModelError.text(x):String.valueOf(x.getMessage())));
			}
		}
		if(!rep.taken.isEmpty()){ into.changed=true; st.changed=true; }
		if((run.partsMade||run.picturesChanged)&&st.curCard!=null&&(into==st.curCard||into==st.curCard.bg)){
			OCard.reloadCurrentCard();
			UiHost.get().repaintCardPane();
		}
		return rep;
	}
	/** Files that bring others with them (scenes, prefabs, maps, Godot resources) go first */
	private static boolean first(String type){ return type.equals("scene")||type.equals("prefab")||type.equals("tilemap")||type.equals("resource"); }

	/** The ledger row of an asset made from a file of a package under a choice's licence */
	static void ledger(EnginePackage pkg,OStack st,String ref,Choice c,String path){
		AssetLedger l=AssetLedger.of(st,true);
		AssetLedger.Row r=new AssetLedger.Row();
		r.ref=ref;
		r.source=pkg.name+":"+path;
		r.origin=c.origin==null?"":c.origin;
		r.author=c.author==null?"":c.author;
		r.license=c.license;
		r.klass=AssetLicenses.classOf(c.license);
		String stem=stem(path);
		r.credit=AssetLicenses.credit(stem,r.author,c.license);
		EnginePackage.Entry own=pkg.entry(path);
		String doc=own!=null&&!own.licenseFile.isEmpty()?own.licenseFile:c.entry.licenseFile;
		l.put(r,doc==null||doc.isEmpty()?null:pkg.licenseTexts.get(doc));
	}

	/** The choice that covers another file a scene uses: its own licence when its documents say one, else the scene's */
	static Choice coverFor(EnginePackage pkg,Choice scene,String path){
		EnginePackage.Entry e=pkg.entry(path);
		if(e==null||!e.license.known()||e.license.license.equals(scene.entry.license.license))return scene;
		Choice c=new Choice(e);
		c.origin=scene.origin;
		return c;
	}

	/**
	 * A model file of a package the stack keeps as a scene's model is kept, its licence's row in the ledger (the game's scripts
	 * make it as it plays, GodotProjectImport, GODOT-INTEROP-SPEC-ja.md §9.6.1): its asset, or null (its licence keeps it out, it
	 * is missing or unreadable: said in the report)
	 */
	static String modelAsset(EnginePackage pkg,OStack st,Report rep,Choice scene,String file){
		Choice cv=coverFor(pkg,scene,file);
		if(AssetLicenses.classOf(cv.license).equals(AssetLicenses.NOT_TAKEN)){
			rep.left.add(file+" — "+International.t("its licence keeps it out of an open stack: {0}",cv.license));
			return null;
		}
		File f=pkg.file(file);
		if(f==null){ rep.notes.add(International.t("{0} is missing: drawn without it",file)); return null; }
		try{
			String asset=Scene3DAssets.importFile(st,f);
			ledger(pkg,st,AssetLedger.ref3d(asset),cv,file);
			return asset;
		}catch(IOException|IllegalArgumentException x){
			rep.left.add(file+" — "+(x instanceof IllegalArgumentException?ModelError.text(x):String.valueOf(x.getMessage())));
			return null;
		}
	}

	/** What one import works with */
	static final class Run {
		final EnginePackage pkg; final OStack st; final OCardBase into; final Report rep;
		final Scene3DPart world;
		/** Where the next loose model stands (x) */
		float rowX;
		/** The files the scenes taken in use (they are not taken in again on their own) */
		final java.util.Set<String> usedByScenes=new java.util.HashSet<>();
		/** Files of the package already kept as assets (a texture used twice) */
		final Map<String,String> kept;
		/** Where the next button the import makes goes; whether it made parts or pictures (the card is shown again) */
		final EngineImport2D.Row row=new EngineImport2D.Row();
		boolean partsMade,picturesChanged;
		/** whether a map's picture is already on the card (or background) taken into: the next map goes on a card of its own */
		boolean mapOnInto;
		/** Tile maps drawn into card pictures, not made tile layers (the import's choice; hz import --baked) */
		boolean baked;
		/** The tilesets made in this import, by their picture and grid (LDtk levels share them) */
		final Map<String,OTileset> tilesets2d;
		/** The icon a tileset picture of the package was made into: tilesets of one picture with other tile sizes share it */
		final Map<String,Integer> tilePictures;
		/** Where the cards a large map is cut into go (after the current card, then after each other) */
		int lastCardIndex=-1;
		Run(EnginePackage pkg,OStack st,OCardBase into,Report rep){ this(pkg,st,into,rep,null); }
		/**
		 * One for another card of the same import (a Godot project's scenes, GodotProjectImport): the textures, tilesets and
		 * tileset pictures the cards before made are used again, not made once a card
		 */
		Run(EnginePackage pkg,OStack st,OCardBase into,Report rep,Run before){
			this.pkg=pkg; this.st=st; this.into=into; this.rep=rep;
			this.world=Scene3DWorld.of(into,true);
			kept=before==null?new HashMap<>():before.kept;
			tilesets2d=before==null?new HashMap<>():before.tilesets2d;
			tilePictures=before==null?new HashMap<>():before.tilePictures;
		}

		/** The ledger row of an asset made from a file of the package under a choice's licence */
		void ledger(String ref,Choice c,String path){ EngineAssetImport.ledger(pkg,st,ref,c,path); }

		/** The choice that covers another file a scene uses: its own licence when its documents say one, else the scene's */
		Choice coverFor(Choice scene,String path){ return EngineAssetImport.coverFor(pkg,scene,path); }

		void model(Choice c) throws IOException, xTalkException {
			File f=pkg.file(c.entry.path);
			if(f==null)throw new IOException("Not in the package: "+c.entry.path);
			ONode3D n=world.addNode(ONode3D.MODEL,stem(c.entry.path));
			try{ n.useFile(f); }
			catch(xTalkException x){ world.removeNode(n); throw x; }
			// stood on the floor, the next one beside it
			Render3DScene.Mesh m=n.mesh();
			float[] b=m==null?new float[]{-0.5f,0,-0.5f,0.5f,1,0.5f}:m.bounds();
			float w=b[3]-b[0];
			n.position=new float[]{rowX-b[0],-b[1],0};
			rowX+=w+0.5f;
			n.changed();
			ledger(AssetLedger.ref3d(n.asset),c,c.entry.path);
			rep.taken.add(c.entry.path+" → model3D \""+n.name+"\"");
			rep.nodes.add(n);
		}

		void sound(Choice c) throws IOException {
			File f=pkg.file(c.entry.path);
			if(f==null)throw new IOException("Not in the package: "+c.entry.path);
			int id=MediaImport.addFile(st.rsrc,f,"SND",stem(c.entry.path),1000);
			ledger(AssetLedger.refResource("SND",id),c,c.entry.path);
			rep.taken.add(c.entry.path+" → sound \""+stem(c.entry.path)+"\"");
		}

		/** Another file a map or sprite uses: kept out (an error) when its licence keeps it out of an open stack */
		void coverLedger(Choice c,String path) throws IOException {
			Choice cv=coverFor(c,path);
			if(AssetLicenses.classOf(cv.license).equals(AssetLicenses.NOT_TAKEN))
				throw new IOException(path+" — "+International.t("its licence keeps it out of an open stack: {0}",cv.license));
		}

		/** A picture file of the package as a texture of the stack's assets/3d (kept once), or null when it cannot be */
		String texture(Choice cover,String path){
			if(kept.containsKey(path))return kept.get(path);
			File f=pkg.file(path);
			if(f==null){ rep.notes.add(International.t("{0} is missing: drawn without it",path)); kept.put(path,null); return null; }
			Choice cv=coverFor(cover,path);
			if(AssetLicenses.classOf(cv.license).equals(AssetLicenses.NOT_TAKEN)){
				rep.left.add(path+" — "+International.t("its licence keeps it out of an open stack: {0}",cv.license));
				kept.put(path,null); return null;
			}
			try{
				String t=Scene3DTextures.importedFile(st,f);
				kept.put(path,t);
				ledger(AssetLedger.ref3d(t),cv,path);
				return t;
			}catch(xTalkException x){
				rep.notes.add(path+": "+x.getMessage());
				kept.put(path,null); return null;
			}
		}
	}

	static String stem(String path){
		String n=path.substring(path.lastIndexOf('/')+1);
		int d=n.lastIndexOf('.');
		return d>0?n.substring(0,d):n;
	}

	// ================================================================== Godot scenes (ENGINE-ASSETS-SPEC-ja.md §4.4)

	/**
	 * A Godot .tscn (Godot 3 or 4) as nodes of the 3D space: Node3D and the bodies are folded into their children (their
	 * placement kept), MeshInstance3D and the CSG shapes become models (BoxMesh, SphereMesh, CylinderMesh, CapsuleMesh,
	 * PlaneMesh and QuadMesh as primitives; a glTF, OBJ, MagicaVoxel, STL or PLY mesh from its file), an instanced scene of a
	 * model file a model, an instanced .tscn its nodes, lights and cameras theirs, an Area3D's collision shapes triggers, and
	 * WorldEnvironment the space's sky colour and ambient light. StandardMaterial3D becomes the model's colour and finish.
	 * GPUParticles3D, CPUParticles3D (and Godot 3's Particles, CPUParticles) become emitter3D nodes (EngineParticles).
	 * Scripts are named on the node (engineScript3D), not taken in.
	 */
	static final class GodotScene {
		final Run run; final Choice choice;
		/** The project folder res:// is in (the folder of the nearest project.godot above the scene), as a package path */
		final String resRoot;
		int depth;
		final java.util.Set<String> open=new java.util.HashSet<>();
		int skippedBodies,skippedOther;
		final java.util.TreeSet<String> skippedTypes=new java.util.TreeSet<>();
		ONode3D camera;
		/** Only the 3D nodes and the tiles: the 2D nodes are made by the caller (a Godot project made into cards, GodotProjectImport) */
		boolean only3D;
		/** A whole Godot project's scene (GodotProjectImport): its clear colour, which Godot shows where the 3D draws nothing unless
		 *  an environment says otherwise (alpha 255); 0 for assets taken into a stack (the sky only from a background_color) */
		int clearColour=0;
		/** Whether a WorldEnvironment said what is behind the 3D (with clearColour) */
		boolean groundSaid;
		/** Label3D and Sprite3D made fields and buttons in the space (3D-BASIC-SPEC-ja.md §4.6), and the labels whose outline was left out */
		int boards;
		/** The icons made of Sprite3D pictures: picture (with its frame, flips and tint) → icon id */
		private final Map<String,Integer> boardIcons=new HashMap<>();
		/** What the scene's nodes became (GodotProjectImport: the game's scripts make them as it plays, GODOT-INTEROP-SPEC-ja.md
		 *  §9.6.1): a node's path in the scene ("." its root, "Player/Pivot") → its 3D object; a model file → the stack's model of it */
		final Map<String,Integer> idsByPath=new HashMap<>();
		final Map<String,String> modelAssets=new HashMap<>();
		/** Cameras that follow (FOLLOW-CAMERA-3D-SPEC-ja.md §8): a SpringArm3D's Camera3D, a Phantom Camera in its Simple or Third
		 *  Person mode; what each follows is found once its scene is made. The Phantom Camera of the highest priority is the view */
		private final List<Follow> follows=new ArrayList<>();
		private ONode3D pcamView; private double pcamPriority=Double.NEGATIVE_INFINITY;
		/** The cameras that follow, for the game's scripts (GodotProjectImport, §9.6.1): {camera3D id, where what it follows is
		 *  in the tree (herePath), the arm's, the arm's parent's, the arm's turn "x,y,z" (radians), spring_length, collision_mask};
		 *  null where there is none */
		final List<String[]> followLinks=new ArrayList<>();
		private static final class Follow {
			ONode3D cam; String target,what;
			/** a SpringArm3D: where it turns round (the world); a Phantom Camera: its follow_offset */
			float[] pivot,offset;
			/** the way from what it looks at to the camera (the arm's +Z, the world) */
			double[] z;
			double distance; boolean avoid,simple; float[] lag={0};
			ONode3D outside; // (the arm is its scene's root: what it follows is the node that instances the scene)
			String armHere,parentHere,turn; long mask;
		}

		GodotScene(Run run,Choice choice){
			this.run=run; this.choice=choice;
			String dir=choice.entry.path.contains("/")?choice.entry.path.substring(0,choice.entry.path.lastIndexOf('/')):"";
			String root="";
			for(String d=dir;;){
				if(run.pkg.file((d.isEmpty()?"":d+"/")+"project.godot")!=null){ root=d; break; }
				if(d.isEmpty())break;
				d=d.contains("/")?d.substring(0,d.lastIndexOf('/')):"";
			}
			resRoot=root;
		}

		/** A res:// (or relative) path as a package path */
		String path(String res,String from){
			if(res==null)return null;
			if(res.startsWith("res://"))return (resRoot.isEmpty()?"":resRoot+"/")+res.substring(6);
			if(res.startsWith("uid://"))return null;
			String dir=from.contains("/")?from.substring(0,from.lastIndexOf('/')+1):"";
			return dir+res;
		}

		/** The TileMapLayer nodes (and TileMap layers) met, in scene order */
		final List<EngineMaps2D.GodotLayer> layers2D=new ArrayList<>();

		/** A TileMapLayer (Godot 4.3) or the layers of a TileMap (4.0-4.2) as map layers; its TileSet a sub resource or a .tres */
		private void tileLayers(GodotText.Section s,String type,String name,Res res,double[] at) throws IOException {
			Object ts=s.props.get("tile_set");
			GodotText.Section set=res.subOf(ts);
			Map<String,GodotText.Section> subs=res.sub;
			Map<String,String> ext=res.ext;
			String file=res.scenePath;
			String setPath=res.extOf(ts);
			if(set==null&&setPath!=null){
				// a TileSet of its own file: its [resource] and its sub resources and external ones
				List<GodotText.Section> secs=GodotText.parse(EnginePackage.text(run.pkg.bytes(setPath)));
				subs=new HashMap<>(); ext=new HashMap<>();
				for(GodotText.Section x:secs){
					if(x.tag.equals("sub_resource"))subs.put(x.attr("id"),x);
					else if(x.tag.equals("ext_resource")){ String pth=path(x.attr("path"),setPath); ext.put(x.attr("id"),pth); }
					else if(x.tag.equals("resource"))set=x;
				}
				file=setPath;
				run.usedByScenes.add(setPath);
			}
			boolean shown=!Boolean.FALSE.equals(s.props.get("visible"));
			int tint=EngineMaps2D.times(EngineMaps2D.colour(s.props.get("modulate"),0xffffffff),EngineMaps2D.colour(s.props.get("self_modulate"),0xffffffff));
			double z=depthOf!=null&&depthOf.get(herePath)!=null?depthOf.get(herePath):s.props.get("z_index") instanceof Double d?d:0;
			boolean ySort=Boolean.TRUE.equals(s.props.get("y_sort_enabled"));
			if(type.equals("TileMapLayer")){
				EngineMaps2D.GodotLayer l=new EngineMaps2D.GodotLayer();
				l.name=name; l.cells=EngineMaps2D.cellsOfData(s.props.get("tile_map_data"));
				l.tileSet=set; l.setFile=file; l.setSubs=subs; l.setExt=ext; l.visible=shown;
				l.ox=at[0]; l.oy=at[1]; l.z=z; l.ySort=ySort; l.modulate=tint;
				l.ySortOrigin=s.props.get("y_sort_origin") instanceof Double d?d:0;
				l.lights=lights; l.lightMask=s.props.get("light_mask") instanceof Double lm?(int)(double)lm:1;
				double[][] pieces=piecesOf==null?null:piecesOf.get(herePath);
				if(pieces!=null&&ySort){ l.cuts=pieces[0]; l.depths=pieces[1]; }
				else if(pieces!=null&&pieces[1].length>0)l.z=pieces[1][0];
				layers2D.add(l);
				return;
			}
			if(s.props.get("tile_data")!=null&&!s.props.containsKey("layer_0/tile_data")){ skippedTypes.add("TileMap (Godot 3)"); return; }
			for(int k=0;k<64;k++){
				Object data=s.props.get("layer_"+k+"/tile_data");
				if(data==null)break;
				EngineMaps2D.GodotLayer l=new EngineMaps2D.GodotLayer();
				Object ln=s.props.get("layer_"+k+"/name");
				l.name=ln==null?name+" "+k:String.valueOf(ln);
				l.cells=EngineMaps2D.cellsOfTileData(data);
				l.tileSet=set; l.setFile=file; l.setSubs=subs; l.setExt=ext; l.visible=shown&&!Boolean.FALSE.equals(s.props.get("layer_"+k+"/enabled"));
				l.ox=at[0]; l.oy=at[1];
				l.z=z+(s.props.get("layer_"+k+"/z_index") instanceof Double d?d:0);
				l.ySort=ySort||Boolean.TRUE.equals(s.props.get("layer_"+k+"/y_sort_enabled"));
				l.modulate=EngineMaps2D.times(EngineMaps2D.colour(s.props.get("layer_"+k+"/modulate"),0xffffffff),tint);
				l.lights=lights; l.lightMask=s.props.get("light_mask") instanceof Double lm?(int)(double)lm:1;
				layers2D.add(l);
			}
		}

		void read() throws IOException, xTalkException {
			int before=run.rep.nodes.size();
			place(choice.entry.path,Math3D.identity(),null,"");
			if(!layers2D.isEmpty()){
				// (isometric, hexagonal and half-offset maps and tiles bigger than their cells: drawn as Godot draws them)
				String why=EngineMaps2D.godotDrawnWhy(layers2D);
				if(why!=null){
					List<String> notes=new ArrayList<>();
					List<EngineMaps2D.Drawn> drawn=EngineMaps2D.godotDrawn(run,layers2D,notes);
					for(String n:notes)run.rep.notes.add(choice.entry.path+": "+n);
					EngineImport2D.placeDrawn(run,choice,choice.entry.path,drawn,why);
				}else{
					TileMaps.Map2D m=EngineMaps2D.godotMap(run,choice,stem(choice.entry.path),layers2D,this::path);
					if(m!=null)EngineImport2D.placeMaps(run,choice,choice.entry.path,List.of(m),false);
				}
			}
			if(pcamView!=null)camera=pcamView;
			if(camera!=null)Scene3DWorld.setProperty(run.into,"camera",camera.name);
			int made=run.rep.nodes.size()-before;
			if(!only3D||made>0)run.rep.taken.add(choice.entry.path+" → "+International.t("{0} nodes in the 3D space",made));
			if(boards>0)run.rep.taken.add(choice.entry.path+" → "+boards+" Label3D and Sprite3D as fields and buttons in the 3D space");
			if(skippedBodies>0)run.rep.notes.add(International.t("{0}: {1} physics bodies kept only their place (no physics yet)",choice.entry.path,skippedBodies));
			if(!skippedTypes.isEmpty())run.rep.notes.add(International.t("{0}: not taken in: {1}",choice.entry.path,String.join(", ",skippedTypes)));
		}

		/** The scene file at that package path, placed by {@code base} under {@code parent} (null: the space) */
		/** Where the node being made is on the 2D stage (its position and its parents': the scene it instances starts there) */
		private double[] here2D={0,0};
		/** The path of the node being made from the main scene's root ("." the root; an instanced scene's nodes under the instancing node's) */
		private String herePath="";
		/** The depth of each tile layer by its node's path, when the caller knows Godot's drawing order (GodotProjectImport) */
		Map<String,Double> depthOf;
		/** A TileMapLayer's pieces by its node's path (GodotProjectImport: Godot's drawing order): {cuts, depths} (EngineMaps2D.GodotLayer) */
		Map<String,double[][]> piecesOf;
		/** The lights of the scene's own canvas, drawn into its maps (GodotProjectImport's GodotLights); null: none */
		EngineMaps2D.CanvasLights lights;

		private void place(String scenePath,float[] base,ONode3D parent,String rootName) throws IOException, xTalkException {
			double[] base2D=here2D;
			String basePath=herePath;
			if(++depth>8||!open.add(scenePath))throw new IOException("The scene instances itself: "+scenePath);
			try{
				List<GodotText.Section> secs=GodotText.parse(EnginePackage.text(run.pkg.bytes(scenePath)));
				Map<String,String> ext=new HashMap<>(); // id → package path
				Map<String,String> extType=new HashMap<>();
				Map<String,GodotText.Section> sub=new HashMap<>();
				for(GodotText.Section s:secs){
					if(s.tag.equals("ext_resource")){
						String id=s.attr("id");
						ext.put(id,path(s.attr("path"),scenePath));
						if(ext.get(id)!=null)run.usedByScenes.add(ext.get(id));
						extType.put(id,s.attr("type"));
					}else if(s.tag.equals("sub_resource"))sub.put(s.attr("id"),s);
				}
				Res res=new Res(scenePath,ext,extType,sub);
				// the nodes: their path in the scene → what each became (and its transform up to the nearest made node)
				Map<String,ONode3D> made=new HashMap<>();
				Map<String,float[]> toMade=new HashMap<>();
				Map<String,String> typeOf=new HashMap<>();
				Map<String,String> nameOf=new HashMap<>(),scriptOf=new HashMap<>();
				Map<String,double[]> at2D=new HashMap<>(); // (each node's place on the 2D stage)
				Map<String,ONode3D> own=new LinkedHashMap<>(); // (the nodes made of the scene's own nodes, in the order made)
				Map<String,String> parentOf=new HashMap<>();
				Map<String,GodotText.Section> armOf=new HashMap<>();
				int followsBefore=follows.size();
				for(GodotText.Section s:secs){
					if(!s.tag.equals("node"))continue;
					String name=s.attr("name");
					if(name==null)continue;
					String par=s.attr("parent");
					String me=par==null?"":par.equals(".")?name:par+"/"+name;
					String parentPath=par==null?null:par.equals(".")?"":par;
					ONode3D up=parentPath==null?parent:made.get(parentPath);
					float[] upMatrix=parentPath==null?base:toMade.getOrDefault(parentPath,Math3D.identity());
					float[] local=transform(s.props);
					float[] m=Math3D.mul(upMatrix,local);
					String type=s.attr("type");
					if(type==null)type="";
					typeOf.put(me,type);
					parentOf.put(me,parentPath);
					if(type.equals("SpringArm3D"))armOf.put(me,s);
					String parentType=parentPath==null?"":typeOf.getOrDefault(parentPath,"");
					// (2D: a node is at its parent's place plus its position; a CanvasLayer starts again at its offset; the root of
					// an instanced scene is where the instancing node is)
					double[] up2D=parentPath==null?base2D:at2D.getOrDefault(parentPath,base2D),own2D=vec2(s.props.get("position"),0,0);
					double[] me2D=type.equals("CanvasLayer")?vec2(s.props.get("offset"),0,0):par==null&&!rootName.isEmpty()?up2D:new double[]{up2D[0]+own2D[0],up2D[1]+own2D[1]};
					at2D.put(me,me2D);
					here2D=me2D;
					herePath=me.isEmpty()?(basePath.isEmpty()?".":basePath):basePath.isEmpty()||basePath.equals(".")?me:basePath+"/"+me;
					if(par==null&&!rootName.isEmpty())name=rootName;
					nameOf.put(me,name);
					Object script=s.props.get("script");
					String sp=script instanceof GodotText.Call c&&c.name.equals("ExtResource")?ext.get(c.first()):null;
					if(sp!=null)scriptOf.put(me,sp);
					// an Area3D's collision shape is the trigger: it takes the area's name and script
					boolean areaShape=(type.equals("CollisionShape3D")||type.equals("CollisionShape"))&&(parentType.equals("Area3D")||parentType.equals("Area"));
					String asName=areaShape?nameOf.getOrDefault(parentPath,name):name;
					if(areaShape&&sp==null)sp=scriptOf.get(parentPath);
					if(type.equals("TileMapLayer")||type.equals("TileMap")){ tileLayers(s,type,name,res,me2D); if(up!=null)made.put(me,up); toMade.put(me,m); continue; }
					boolean pcam=sp!=null&&sp.endsWith("/phantom_camera_3d.gd")&&!type.equals("Camera3D");
					ONode3D n=pcam?pcam(s,name,m,up,me,res):node(s,type,asName,m,up,res,parentType);
					if(n!=null&&n.kind==ONode3D.CAMERA&&parentType.equals("SpringArm3D")){
						String ap=parentOf.get(parentPath);
						arm(n,armOf.get(parentPath),Math3D.mul(up==null?Math3D.identity():up.world(),toMade.getOrDefault(parentPath,Math3D.identity())),ap,parent,
							hereOf(basePath,parentPath),ap==null?null:hereOf(basePath,ap));
					}
					if(n!=null){
						own.put(me,n);
						made.put(me,n);
						idsByPath.put(herePath,n.id);
						toMade.put(me,Math3D.identity());
						run.rep.nodes.add(n);
						if(sp!=null&&!pcam)n.setUserProp("engineScript3D",sp);
					}else{
						if(up!=null)made.put(me,up);
						toMade.put(me,m);
					}
				}
				// (the scene's root is what the arm is on only in a scene of a thing: one instanced, or a body; a level's root is not)
				boolean rootThing=!rootName.isEmpty()||parent!=null||typeOf.getOrDefault("","").contains("Body");
				for(int i=followsBefore;i<follows.size();i++)follow(follows.get(i),own,rootThing,basePath);
				follows.subList(followsBefore,follows.size()).clear();
			}finally{ open.remove(scenePath); depth--; here2D=base2D; herePath=basePath; }
		}

		/** The sub and external resources of a scene file */
		final class Res {
			final String scenePath; final Map<String,String> ext,extType; final Map<String,GodotText.Section> sub;
			Res(String scenePath,Map<String,String> ext,Map<String,String> extType,Map<String,GodotText.Section> sub){ this.scenePath=scenePath; this.ext=ext; this.extType=extType; this.sub=sub; }
			GodotText.Section subOf(Object v){ return v instanceof GodotText.Call c&&c.name.equals("SubResource")?sub.get(c.first()):null; }
			String extOf(Object v){ return v instanceof GodotText.Call c&&c.name.equals("ExtResource")?ext.get(c.first()):null; }
		}

		// ------------------------------------------------------------------------ cameras that follow (FOLLOW-CAMERA-3D-SPEC-ja.md §8)

		/**
		 * A SpringArm3D's Camera3D: a camera3D that follows what the arm is on, followDistance its spring_length, followAvoid when
		 * it meets anything (collision_mask), round and up as the arm is turned; no lag (the arm has none). Godot puts the camera
		 * at the arm's end each frame, so where it was saved under the arm does not count. ({@code armWorld}: the arm's matrix)
		 */
		private void arm(ONode3D cam,GodotText.Section arm,float[] armWorld,String target,ONode3D outside,String armHere,String parentHere){
			if(arm==null)return;
			Follow f=new Follow();
			f.cam=cam; f.what="SpringArm3D"; f.target=target; f.outside=target==null?outside:null;
			f.armHere=armHere; f.parentHere=parentHere;
			float[] local=transform(arm.props);
			f.turn=GodotText.num(Math.round(Math.asin(Math.max(-1,Math.min(1,-local[9]/Math.max(1e-9,len(local[8],local[9],local[10])))))*1e6)/1e6)+","
				+GodotText.num(Math.round(Math.atan2(local[8],local[10])*1e6)/1e6)+",0";
			f.mask=(long)number(arm.props.get("collision_mask"),1);
			f.pivot=new float[]{armWorld[12],armWorld[13],armWorld[14]};
			f.z=unit(armWorld[8],armWorld[9],armWorld[10]);
			f.distance=Math.max(0,number(arm.props.get("spring_length"),1));
			f.avoid=(long)number(arm.props.get("collision_mask"),1)!=0;
			follows.add(f);
		}

		/**
		 * A Phantom Camera (the addon's PhantomCamera3D, a Node3D): a camera3D where it is; in its Simple and Third Person follow
		 * modes one that follows its follow_target, its other modes said in the report. Its priority: the highest is the view.
		 */
		private ONode3D pcam(GodotText.Section s,String name,float[] m,ONode3D up,String me,Res res) throws xTalkException {
			ONode3D n=made(ONode3D.CAMERA,name,m,up,null);
			n.scale=new float[]{1,1,1};
			GodotText.Section lens=res.subOf(s.props.get("camera_3d_resource"));
			Map<String,Object> l=lens==null?Map.of():lens.props;
			n.fieldOfView=(float)Math.max(1,Math.min(179,number(l.get("fov"),75)));
			n.near=(float)Math.max(0.001,number(l.get("near"),0.05));
			n.far=(float)number(l.get("far"),4000);
			if(number(l.get("projection"),0)==1){ n.orthographic=true; n.orthoHeight=(float)number(l.get("size"),1); }
			n.changed();
			double priority=number(s.props.get("priority"),0);
			if(priority>pcamPriority){ pcamPriority=priority; pcamView=n; }
			int mode=(int)number(s.props.get("follow_mode"),0);
			if(mode==0)return n;
			String[] modes={"None","Glued","Simple","Group","Path","Framed","Third Person"};
			if(mode!=2&&mode!=6){
				run.rep.notes.add(International.t("{0}: {1}: Phantom Camera's {2} follow mode is not taken in: the camera stays where it was saved",
					choice.entry.path,name,mode>0&&mode<modes.length?modes[mode]:String.valueOf(mode)));
				return n;
			}
			float[] world=Math3D.mul(up==null?Math3D.identity():up.world(),m);
			Follow f=new Follow();
			f.cam=n; f.what="Phantom Camera ("+modes[mode]+")"; f.simple=mode==2;
			f.target=s.props.get("follow_target") instanceof GodotText.Call c&&c.name.equals("NodePath")?nodePath(me,c.first()):null;
			if(f.target==null){ run.rep.notes.add(International.t("{0}: {1}: what it follows is not in the scene: the camera stays where it was saved",choice.entry.path,name)); return n; }
			double[] o=vec(s.props.get("follow_offset"),0,0,0);
			f.offset=new float[]{(float)o[0],(float)o[1],(float)o[2]};
			f.z=unit(world[8],world[9],world[10]);
			f.distance=Math.max(0,number(s.props.get("spring_length"),1));
			f.avoid=!f.simple&&(long)number(s.props.get("collision_mask"),1)!=0;
			// (its damping, a smooth-damp over about that many seconds an axis: as followLag, what is left of the way after 1/60 s)
			if(Boolean.TRUE.equals(s.props.get("follow_damping"))){
				double[] d=vec(s.props.get("follow_damping_value"),0.1,0.1,0.1);
				double h=(lagOf(d[0])+lagOf(d[2]))/2,v=lagOf(d[1]);
				f.lag=Math.abs(h-v)<0.0005?new float[]{(float)h}:new float[]{(float)h,(float)v};
			}
			follows.add(f);
			return n;
		}
		private static double lagOf(double seconds){ return Math.round(Math.max(0,Math.min(0.99,Math.exp(-2/Math.max(0.0001,seconds)/60)))*1000)/1000.0; }
		private static double[] unit(double x,double y,double z){ double l=Math.sqrt(x*x+y*y+z*z); return l<1e-9?new double[]{0,0,1}:new double[]{x/l,y/l,z/l}; }

		/** Where a node of the scene being made is in the tree (herePath, as idsByPath has it) */
		private static String hereOf(String basePath,String me){
			return me.isEmpty()?(basePath.isEmpty()?".":basePath):basePath.isEmpty()||basePath.equals(".")?me:basePath+"/"+me;
		}

		/** A node path (../Player) from the node at path {@code from} as a path in the scene ("" its root); null: outside it */
		static String nodePath(String from,String p){
			if(p==null||p.isEmpty()||p.startsWith("/"))return null;
			List<String> at=new ArrayList<>(from.isEmpty()?List.of():List.of(from.split("/")));
			for(String w:p.split("/")){
				if(w.isEmpty()||w.equals("."))continue;
				if(w.equals("..")){ if(at.isEmpty())return null; at.remove(at.size()-1); }
				else at.add(w);
			}
			return String.join("/",at);
		}

		/**
		 * A camera that follows, once its scene is made: what it follows (the node made of that path, or the first model under
		 * it when it was folded away, as a CharacterBody3D is into its mesh), and the follow… properties that put the camera where
		 * Godot does at the start: the point it looks at, how far, round and up.
		 */
		private void follow(Follow f,Map<String,ONode3D> own,boolean rootThing,String basePath){
			ONode3D t=f.outside;
			String tMe=null;
			if(t==null&&f.target!=null){
				t=own.get(f.target);
				tMe=f.target;
				if(t==null||t==f.cam||t.kind!=ONode3D.MODEL)for(Map.Entry<String,ONode3D> e:own.entrySet()){
					if(e.getValue().kind!=ONode3D.MODEL)continue;
					if(f.target.isEmpty()?rootThing:e.getKey().startsWith(f.target+"/")){ t=e.getValue(); tMe=e.getKey(); break; }
				}
				if(t!=null&&t.kind!=ONode3D.MODEL)t=null;
			}
			if(t==null||t.name==null||t.name.isEmpty()){
				run.rep.notes.add(International.t("{0}: {1}: what it follows is not in the scene: the camera stays where it was saved",choice.entry.path,f.cam.name));
				return;
			}
			float[] tw=t.world();
			double[] at={tw[12],tw[13],tw[14]};
			double[] o=f.pivot!=null?new double[]{f.pivot[0]-at[0],f.pivot[1]-at[1],f.pivot[2]-at[2]}:new double[]{f.offset[0],f.offset[1],f.offset[2]};
			double[] z=f.z;
			double d=f.distance;
			if(f.simple){
				// (Simple: the camera at what it follows plus follow_offset, turned as it was put: as far as the offset goes the way
				// it looks, the rest of the offset where it looks)
				d=Math.max(0,o[0]*z[0]+o[1]*z[1]+o[2]*z[2]);
				o=new double[]{o[0]-d*z[0],o[1]-d*z[1],o[2]-d*z[2]};
			}
			double yaw=Math.toDegrees(Math.atan2(z[0],z[2])),pitch=Math.toDegrees(Math.asin(Math.max(-1,Math.min(1,z[1]))));
			if(Math.abs(z[0])<1e-6&&Math.abs(z[2])<1e-6)yaw=0;
			double y=Math.toRadians(yaw);
			ONode3D c=f.cam;
			c.followTarget=t.name;
			c.followDistance=(float)d;
			c.followPitch=(float)Math.round(pitch*10000)/10000f;
			c.followYaw=(float)Math.round(yaw*10000)/10000f;
			c.followOffset=new float[]{r4(o[0]*Math.cos(y)-o[2]*Math.sin(y)),r4(o[1]),r4(-o[0]*Math.sin(y)-o[2]*Math.cos(y))};
			c.followLag=f.lag.clone();
			c.followAvoid=f.avoid;
			// (where it starts: in the world, as Godot puts it)
			double[] look={at[0]+o[0],at[1]+o[1],at[2]+o[2]};
			c.parentId=0;
			c.position=new float[]{(float)(look[0]+d*z[0]),(float)(look[1]+d*z[1]),(float)(look[2]+d*z[2])};
			c.rotation=Math3D.quatMul(Math3D.quatAxisAngle(0,1,0,(float)yaw),Math3D.quatAxisAngle(1,0,0,(float)-pitch));
			c.scale=new float[]{1,1,1};
			c.changed();
			Follow3D.targetSet(c,"",c.followTarget);
			followLinks.add(new String[]{String.valueOf(c.id),tMe==null?null:hereOf(basePath,tMe),f.armHere,f.parentHere,f.turn,
				f.distance==Math.rint(f.distance)?String.valueOf((long)f.distance):GodotText.num(f.distance),String.valueOf(f.mask)});
			run.rep.notes.add(International.t("{0}: {1} became camera3D \"{2}\" following \"{3}\"",choice.entry.path,f.what,c.name,t.name));
		}
		private static float r4(double v){ return (float)(Math.round(v*10000)/10000.0); }

		/** What a node becomes, or null when it is folded into its children */
		private ONode3D node(GodotText.Section s,String type,String name,float[] m,ONode3D up,Res res,String parentType) throws IOException, xTalkException {
			Object instance=s.attrs.get("instance");
			if(instance!=null){
				String p=res.extOf(instance);
				if(p==null)return null;
				String lp=p.toLowerCase(Locale.ROOT);
				if(lp.endsWith(".tscn")){ place(p,m,up,name); return null; }
				if(isModelFile(lp))return modelFromFile(name,p,m,up,s.props,res);
				skippedTypes.add(p.substring(p.lastIndexOf('/')+1));
				return null;
			}
			switch(type){
				case "MeshInstance3D": case "MeshInstance":{
					Object mesh=s.props.get("mesh");
					String file=res.extOf(mesh);
					if(file!=null&&isModelFile(file.toLowerCase(Locale.ROOT)))return modelFromFile(name,file,m,up,s.props,res);
					GodotText.Section ms=res.subOf(mesh);
					if(ms==null){ skippedTypes.add(type+" ("+(file!=null?file.substring(file.lastIndexOf('/')+1):"no mesh")+")"); return null; }
					String[] prim=primitive(ms);
					if(prim==null){ skippedTypes.add(ms.attr("type")); return null; }
					ONode3D n=made(ONode3D.MODEL,name,m,up,prim[1]);
					shape(n,prim[0]);
					GodotText.Section mat=res.subOf(s.props.get("material_override"));
					if(mat==null)mat=res.subOf(s.props.get("surface_material_override/0"));
					if(mat==null)mat=res.subOf(ms.props.get("material"));
					if(mat!=null)material(n,mat,res);
					n.changed();
					return n;
				}
				case "CSGPolygon3D": case "CSGPolygon":{
					// (the depth mode: the extrude preset, along -Z from the node as Godot extrudes it; spin and path: not yet)
					double[] v=s.props.get("polygon") instanceof GodotText.Call c?c.numbers():new double[0];
					double depth=number(s.props.get("depth"),1);
					if((int)number(s.props.get("mode"),0)!=0||v.length<6||depth<0.001||depth>10){ skippedTypes.add(type+((int)number(s.props.get("mode"),0)==0?"":" (spin, path)")); return null; }
					StringBuilder o=new StringBuilder();
					for(int i=0;i+1<v.length;i+=2)o.append(o.length()==0?"":";").append(n(v[i])).append(',').append(n(v[i+1]));
					ONode3D n=made(ONode3D.MODEL,name,Math3D.mul(m,Math3D.trs(new float[]{0,0,(float)(-depth/2)},Math3D.quatIdentity(),new float[]{1,1,1})),up,null);
					shape(n,"recipe:shape/extrude outline "+o+", depth "+n(depth)+", smooth false");
					GodotText.Section mat=res.subOf(s.props.get("material"));
					if(mat!=null)material(n,mat,res);
					n.changed();
					return n;
				}
				case "Label3D":{
					String text=s.props.get("text") instanceof String t?t:"";
					if(!text.isEmpty())label3D(s.props,text,name,m,up);
					return null;
				}
				case "Sprite3D":{
					sprite3D(s.props,name,m,up,res);
					return null;
				}
				case "CSGBox3D": case "CSGBox": case "CSGSphere3D": case "CSGSphere": case "CSGCylinder3D": case "CSGCylinder": case "CSGTorus3D": case "CSGTorus":{
					String[] prim=csg(type,s.props);
					if(prim==null){ skippedTypes.add(type); return null; }
					ONode3D n=made(ONode3D.MODEL,name,m,up,null);
					shape(n,prim[0]);
					GodotText.Section mat=res.subOf(s.props.get("material"));
					if(mat!=null)material(n,mat,res);
					n.changed();
					return n;
				}
				case "DirectionalLight3D": case "DirectionalLight": case "OmniLight3D": case "OmniLight": case "SpotLight3D": case "SpotLight":{
					ONode3D n=made(ONode3D.LIGHT,name,m,up,null);
					n.pointLight=!type.startsWith("Directional");
					n.spotLight=type.startsWith("Spot");
					n.lightColor=colour(s.props.get("light_color"),0xffffffff);
					n.intensity=(float)number(s.props.get("light_energy"),1);
					n.shadows=Boolean.TRUE.equals(s.props.get("shadow_enabled"));
					if(type.startsWith("Omni"))n.range=(float)number(s.props.get("omni_range"),5);
					if(n.spotLight){ n.range=(float)number(s.props.get("spot_range"),5); n.outerCone=(float)Math.max(0.1,Math.min(90,number(s.props.get("spot_angle"),45))); n.innerCone=Math.min(n.innerCone,n.outerCone); }
					n.changed();
					return n;
				}
				case "Camera3D": case "Camera":{
					ONode3D n=made(ONode3D.CAMERA,name,m,up,null);
					n.fieldOfView=(float)Math.max(1,Math.min(179,number(s.props.get("fov"),type.equals("Camera")?70:75)));
					n.near=(float)Math.max(0.001,number(s.props.get("near"),0.05));
					n.far=(float)number(s.props.get("far"),type.equals("Camera")?100:4000);
					if(number(s.props.get("projection"),0)==1){ n.orthographic=true; n.orthoHeight=(float)number(s.props.get("size"),1); }
					n.changed();
					if(camera==null||Boolean.TRUE.equals(s.props.get("current")))camera=n;
					return n;
				}
				case "CollisionShape3D": case "CollisionShape":{
					if(!parentType.equals("Area3D")&&!parentType.equals("Area")){ return null; }
					GodotText.Section sh=res.subOf(s.props.get("shape"));
					String prim=sh==null?null:shape(sh);
					if(prim==null){ skippedTypes.add(sh==null?type:sh.attr("type")); return null; }
					ONode3D n=made(ONode3D.MODEL,name,m,up,null); // (named after its Area3D, which was folded into it)
					n.primitive=prim;
					n.trigger=true;
					n.setVisible(false);
					n.changed();
					return n;
				}
				case "WorldEnvironment":{
					GodotText.Section env=res.subOf(s.props.get("environment"));
					if(env!=null)environment(env,res);
					return null;
				}
				case "GPUParticles3D": case "Particles": case "CPUParticles3D": case "CPUParticles":{
					EngineParticles.Made md=particles(s,type,res);
					ONode3D n=EngineParticles.make(run,res.scenePath,name,md,up);
					float[][] trs=decompose(m);
					n.position=trs[0]; n.rotation=trs[1]; n.scale=trs[2];
					n.changed();
					return n;
				}
				case "StaticBody3D": case "StaticBody": case "RigidBody3D": case "RigidBody": case "RigidDynamicBody3D": case "CharacterBody3D": case "KinematicBody": case "AnimatableBody3D": case "VehicleBody3D":
					skippedBodies++;
					return null;
				case "Node3D": case "Spatial": case "Area3D": case "Area": case "Marker3D": case "Position3D": case "Node": case "": return null;
				case "SpringArm3D": return null; // (its Camera3D follows what it is on: arm())
				default:
					if(!only3D||type.endsWith("3D"))skippedTypes.add(type);
					return null;
			}
		}

		/**
		 * A Godot particle node's settings (§9): GPUParticles3D / Particles with a ParticleProcessMaterial / ParticlesMaterial,
		 * or CPUParticles3D / CPUParticles with the same settings on the node; its draw mesh's size, picture, flipbook and blend.
		 */
		private EngineParticles.Made particles(GodotText.Section s,String type,Res res){
			EngineParticles.Made md=new EngineParticles.Made();
			Map<String,Object> node=s.props;
			boolean cpu=type.startsWith("CPU"),godot3=!type.endsWith("3D");
			GodotText.Section pm=cpu?null:res.subOf(node.get("process_material"));
			Map<String,Object> p=cpu?node:pm==null?Map.of():pm.props;
			if(!cpu&&pm==null)md.near.add("process_material");
			if(pm!=null&&pm.attr("type")!=null&&!pm.attr("type").contains("ParticlesMaterial")&&!pm.attr("type").equals("ParticleProcessMaterial"))md.near.add(pm.attr("type"));
			double amount=Math.max(1,number(node.get("amount"),8)),life=Math.max(0.01,number(node.get("lifetime"),1));
			double explosive=Math.max(0,Math.min(1,number(node.get("explosiveness"),0)));
			boolean oneShot=Boolean.TRUE.equals(node.get("one_shot"));
			if(oneShot||explosive>=0.5){
				double d=Math.max(0.02,life*(1-explosive));
				md.put("emitRate",n(amount/d));
				md.put("duration",n(d));
				if(!oneShot)md.near.add("explosiveness");
			}else md.put("emitRate",n(amount/life));
			if(Boolean.FALSE.equals(node.get("emitting")))md.emitting=false;
			double lr=Math.max(0,Math.min(1,number(p.get("lifetime_randomness"),0)));
			md.put("lifetime",EngineParticles.range(life*(1-lr),life));
			md.put("maxParticles",n(Math.min(Emitters3D.CARD_MAX,Math.ceil(amount*1.5))));
			if(number(node.get("preprocess"),0)>0)md.put("prewarm",n(number(node.get("preprocess"),0)));
			// local coordinates: Godot 4's default is off, Godot 3's on
			md.put("space",Boolean.TRUE.equals(node.getOrDefault("local_coords",godot3))?"local":"world");
			// the emit shape (Godot 4: point, sphere, sphere surface, box, points, directed points, ring; Godot 3: point, sphere, box, points, directed points, ring)
			int shape=(int)number(p.get("emission_shape"),0);
			if(godot3&&shape>=2)shape++; // (Godot 3 had no sphere surface)
			double radius=number(p.get("emission_sphere_radius"),1);
			switch(shape){
				case 0: break;
				case 1: md.put("emitShape","sphere "+n(radius)); break;
				case 2: md.put("emitShape","shell "+n(radius)); break;
				case 3:{ double[] e=vec(p.get("emission_box_extents"),1,1,1); md.put("emitShape","box "+n(2*e[0])+","+n(2*e[1])+","+n(2*e[2])); break; }
				case 6:{
					md.put("emitShape","ring "+n(number(p.get("emission_ring_radius"),1)));
					double[] ax=vec(p.get("emission_ring_axis"),0,0,1);
					if(Math.abs(ax[1])<0.99||number(p.get("emission_ring_inner_radius"),0)>0||number(p.get("emission_ring_height"),1)>0.01)md.near.add("emission_ring");
					break;
				}
				default: md.near.add("emission_shape"); // (points from a picture or a mesh)
			}
			double[] dir=vec(p.get("direction"),1,0,0);
			if(dir[0]*dir[0]+dir[1]*dir[1]+dir[2]*dir[2]>1e-9)md.put("direction",EngineParticles.vec(dir));
			md.put("spread",n(Math.max(0,Math.min(180,number(p.get("spread"),45)))));
			md.put("gravity",EngineParticles.vec(vec(p.get("gravity"),0,-9.8,0)));
			// speeds: Godot 4 a min and a max, Godot 3 a value and how random it is
			double vMin,vMax;
			if(p.containsKey("initial_velocity_min")||p.containsKey("initial_velocity_max")){ vMin=number(p.get("initial_velocity_min"),0); vMax=number(p.get("initial_velocity_max"),0); }
			else{ double v=number(p.get("initial_velocity"),0),r=Math.max(0,Math.min(1,number(p.get("initial_velocity_random"),0))); vMin=v*(1-r); vMax=v; }
			md.put("speed",EngineParticles.range(Math.min(vMin,vMax),Math.max(vMin,vMax)));
			double damp=p.containsKey("damping_max")?(number(p.get("damping_min"),0)+number(p.get("damping_max"),0))/2:number(p.get("damping"),0);
			if(damp>0){ md.put("drag",n(EngineParticles.dragOf(damp,(vMin+vMax)/2))); md.near.add("damping"); }
			double aMin=p.containsKey("angular_velocity_min")?number(p.get("angular_velocity_min"),0):number(p.get("angular_velocity"),0);
			double aMax=p.containsKey("angular_velocity_max")?number(p.get("angular_velocity_max"),0):aMin;
			if(aMin!=0||aMax!=0)md.put("spin",EngineParticles.range(Math.min(aMin,aMax),Math.max(aMin,aMax)));
			if(Boolean.TRUE.equals(p.get("turbulence_enabled"))){
				double str=number(p.get("turbulence_noise_strength"),1)*Math.max(0,(number(p.get("turbulence_influence_min"),0.1)+number(p.get("turbulence_influence_max"),0.1))/2)*10;
				md.put("turbulence",n(str)+","+n(Math.max(0.01,number(p.get("turbulence_noise_scale"),9))/9));
				md.near.add("turbulence");
			}
			// the draw mesh: its size and its material's picture, flipbook and blend
			GodotText.Section mesh=res.subOf(node.get(cpu?"mesh":"draw_pass_1"));
			double base=1;
			GodotText.Section mat=res.subOf(node.get("material_override"));
			if(mesh!=null){
				String mt=String.valueOf(mesh.attr("type"));
				switch(mt){
					case "QuadMesh": case "PlaneMesh":{ double[] sz=vec2(mesh.props.get("size"),mt.equals("QuadMesh")?1:2,mt.equals("QuadMesh")?1:2); base=Math.max(sz[0],sz[1]); break; }
					case "SphereMesh": base=2*number(mesh.props.get("radius"),godot3?1:0.5); md.put("particle","circle"); md.near.add(mt); break;
					case "BoxMesh": base=vec(mesh.props.get("size"),godot3?2:1,1,1)[0]; md.put("particle","square"); md.near.add(mt); break;
					default: md.near.add(mt);
				}
				if(mat==null)mat=res.subOf(mesh.props.get("material"));
			}else if(res.extOf(node.get(cpu?"mesh":"draw_pass_1"))!=null)md.near.add("draw_pass_1");
			boolean add=false;
			if(mat!=null){
				Map<String,Object> mp=mat.props;
				String tex=res.extOf(mp.get("albedo_texture"));
				if(tex!=null){ String asset=run.texture(choice,tex); if(asset!=null)md.put("particle",asset); }
				int h=(int)number(mp.get("particles_anim_h_frames"),1),v=(int)number(mp.get("particles_anim_v_frames"),1);
				if(h>1||v>1)md.put("particleFrames",h+","+v);
				add=number(mp.get("blend_mode"),number(mp.get("params_blend_mode"),0))==1;
				double bb=number(mp.get("billboard_mode"),number(mp.get("params_billboard_mode"),0));
				if(bb==0)md.put("facing","flat");
				if(number(mp.get("shading_mode"),number(mp.get("flags_unshaded"),0)==1?0:1)==1&&!add)md.put("lit","true");
				int mc=colour(mp.get("albedo_color"),0xffffffff);
				if((mc&0xffffff)!=0xffffff)md.near.add("albedo_color");
			}
			if(add)md.put("blend","add");
			// size from start to end: the mesh's size × the scale × the scale curve's ends
			double sMin=p.containsKey("scale_min")?number(p.get("scale_min"),1):p.containsKey("scale_amount_min")?number(p.get("scale_amount_min"),1):number(p.get(cpu?"scale_amount":"scale"),1);
			double sMax=p.containsKey("scale_max")?number(p.get("scale_max"),1):p.containsKey("scale_amount_max")?number(p.get("scale_amount_max"),1):sMin;
			double scale=(sMin+sMax)/2;
			if(Math.abs(sMin-sMax)>1e-6)md.near.add("scale");
			double[] ends=null;
			Object sc=p.get(cpu?"scale_amount_curve":"scale_curve");
			GodotText.Section curve=res.subOf(sc);
			if(curve!=null&&!cpu)curve=res.subOf(curve.props.get("curve")); // (a CurveTexture holds the Curve)
			if(curve!=null)ends=EngineParticles.curveEnds(curve.props.get("_data"));
			if(ends==null)ends=new double[]{1,1};
			md.put("size",EngineParticles.range(Math.max(0,base*scale*ends[0]),Math.max(0,base*scale*ends[1])));
			// colour and opacity from start to end: the colour × the ramp's ends
			int c=colour(p.get("color"),0xffffffff);
			double r=((c>>16)&255)/255.0,g=((c>>8)&255)/255.0,b=(c&255)/255.0,a=((c>>>24)&255)/255.0;
			GodotText.Section ramp=res.subOf(p.get("color_ramp"));
			if(ramp!=null&&!cpu&&!"Gradient".equals(ramp.attr("type")))ramp=res.subOf(ramp.props.get("gradient")); // (a GradientTexture holds the Gradient)
			double[] ge=EngineParticles.gradientEnds(ramp);
			if(ge==null)ge=new double[]{1,1,1,1,1,1,1,1};
			if(ramp!=null&&ramp.props.get("offsets") instanceof GodotText.Call oc&&oc.args.size()>2)md.near.add("color_ramp");
			md.put("color",EngineParticles.rgb(r*ge[0],g*ge[1],b*ge[2])+","+EngineParticles.rgb(r*ge[4],g*ge[5],b*ge[6]));
			md.put("opacity",EngineParticles.range(Math.round(a*ge[3]*100),Math.round(a*ge[7]*100)));
			// collisions (Godot 4 GPU particles: with GPUParticlesCollision nodes, which are not taken in: the ground at 0)
			int cm=(int)number(p.get("collision_mode"),0);
			if(cm==1||cm==2){
				md.put("collide","ground 0");
				if(cm==1)md.put("collideBounce",n(Math.max(0,Math.min(1,number(p.get("collision_bounce"),0)))));
				else md.put("collideLife","0");
				md.near.add("collision");
			}
			// the sub-emitter: at a hit as HyperZebra's; at the end or all the time only named
			Object se=node.get("sub_emitter");
			int sm=(int)number(p.get("sub_emitter_mode"),0);
			if(se instanceof GodotText.Call sc2&&sc2.name.equals("NodePath")&&sm!=0){
				String sub=sc2.first();
				sub=sub.substring(sub.lastIndexOf('/')+1);
				if(sm==3&&!sub.isEmpty()){
					md.put("subEmitter",sub);
					md.put("subEmitCount",n(Math.max(1,Math.min(100,number(p.get("sub_emitter_amount_at_collision"),1)))));
					if(cm==0){ md.put("collide","ground 0"); md.near.add("collision"); }
				}else md.near.add("sub_emitter");
			}
			if(Boolean.TRUE.equals(node.get("trail_enabled")))md.near.add("trail");
			return md;
		}

		private ONode3D made(int kind,String name,float[] m,ONode3D up,String extraRotation) throws xTalkException {
			ONode3D n=run.world.addNode(kind,name);
			if(up!=null)n.parentId=up.id;
			float[][] trs=decompose(m);
			n.position=trs[0]; n.rotation=trs[1]; n.scale=trs[2];
			if("quad".equals(extraRotation))n.rotation=Math3D.quatMul(n.rotation,Math3D.quatFromEuler(90,0,0)); // a QuadMesh faces +Z; a plane faces +Y
			else if("flip".equals(extraRotation))n.rotation=Math3D.quatMul(n.rotation,Math3D.quatFromEuler(180,0,0)); // (upside down)
			return n;
		}

		/** A model's shape: a primitive's text, or "recipe:" and a preset's recipe (3D-MODELER-SPEC-ja.md §2) with the plain
		 *  material a primitive has (the scene's material goes over it) */
		private static void shape(ONode3D n,String what) throws xTalkException {
			if(!what.startsWith("recipe:")){ n.primitive=what; return; }
			Scene3DPresets.apply(n,what.substring(7));
			Scene3DPresets.lookInto(n,"");
		}

		/**
		 * A Godot Label3D as a field in the 3D space (3D-BASIC-SPEC-ja.md §4.6): its text at its font_size in Godot's own font's
		 * widths (or the field's own font's, where they are wider), its colour, alignment, billboard and the outline round its
		 * letters (the field's textOutlineWidth and textOutlineColor); the board scaled to Godot's pixel_size.
		 */
		private void label3D(Map<String,Object> p,String text,String name,float[] m,ONode3D up) throws xTalkException {
			OCardBase into=run.into;
			int size=(int)Math.max(1,Math.round(number(p.get("font_size"),32)));
			String[] lines=text.split("\n",-1);
			double widest=0;
			for(String l:lines)widest=Math.max(widest,godotTextWidth(l,size));
			// the field draws the text in its own font (no font of the stack: Geneva's stand-in), wider than Godot's in places:
			// the field is as wide as the wider, so its edges do not cut the letters off
			java.awt.Font own=OObject.stackFont("Geneva",0,size);
			java.awt.font.FontRenderContext frc=new java.awt.font.FontRenderContext(null,true,true);
			for(String l:lines) if(!l.isEmpty()) widest=Math.max(widest,own.getStringBounds(l,frc).getWidth());
			int ha=(int)number(p.get("horizontal_alignment"),1),va=(int)number(p.get("vertical_alignment"),1);
			// the outline round its letters (outline_size: Godot's whole stroke, 12 by default; black): the field's own outline,
			// half that past the letters. The field is wider and taller by it, so its edges do not cut the outline off
			int oc=colour(p.get("outline_modulate"),0xff000000);
			double outline=(oc>>>24)==0?0:Math.max(0,Math.min(200,number(p.get("outline_size"),12)))/2;
			int pad=(int)Math.ceil(outline);
			// one line: centred in the field whatever its alignment (the same look); left or right aligned lines with an outline
			// over the field's 3 pixels of margin get the wide margins (8), so the outline is not cut on that side
			int align=lines.length==1?1:ha%3;
			boolean wide=align!=1&&pad>2;
			int lh=godotLineHeight(size),top=wide?5:1,textH=lh*lines.length;
			int w=(int)Math.ceil(widest)+(wide?16:8)+2*pad,h=top+textH+3+pad;
			OField f=new OField(into,into.newPartId());
			into.partsList.add(f); into.fldList.add(f);
			f.setRect(0,0,w,h);
			f.style=1; f.enabled=true; f.dontWrap=true; f.wideMargins=wide;
			f.textSize=size; f.fixedLineHeight=true; f.textHeight=lh;
			f.textAlign=align;
			f.color=new java.awt.Color(colour(p.get("modulate"),0xffffffff),true);
			if(outline>0){ f.textOutlineWidth=(float)outline; f.textOutlineColor=new java.awt.Color(oc,true); }
			f.setName(name);
			f.setText(text);
			// where Godot draws the text round the node (centred by default; left, right, top and bottom alignments from the
			// node; y up), then the field's centre from its text's: the text starts its margin in, at the field's top margin
			double[] off=vec2(p.get("offset"),0,0);
			double tw=Math.ceil(widest);
			double cx=off[0]+(ha==0?tw/2:ha==2?-tw/2:0),cy=off[1]+(va==0?-textH/2.0:va==2?textH/2.0:0);
			int margin=wide?8:3;
			double dx=align==0?w/2.0-margin-tw/2:align==2?-(w/2.0-(wide?8:4)-tw/2):0;
			double ox=cx+dx,oy=cy-(h/2.0-top-textH/2.0);
			board(f,number(p.get("pixel_size"),0.005),ox,oy,m,up,p);
			run.partsMade=true;
		}

		/**
		 * A Godot Sprite3D as a picture button in the 3D space: its texture (its region or frame of hframes × vframes, flipped
		 * and tinted as the node says) as an icon of the stack, the board scaled to Godot's pixel_size
		 */
		private void sprite3D(Map<String,Object> p,String name,float[] m,ONode3D up,Res res) throws IOException, xTalkException {
			String file=res.extOf(p.get("texture"));
			File f=file==null?null:run.pkg.file(file);
			if(f==null){ skippedTypes.add("Sprite3D ("+(file==null?"no picture":file.substring(file.lastIndexOf('/')+1))+")"); return; }
			Choice cv=run.coverFor(choice,file);
			if(AssetLicenses.classOf(cv.license).equals(AssetLicenses.NOT_TAKEN)){
				run.rep.left.add(file+" — "+International.t("its licence keeps it out of an open stack: {0}",cv.license));
				return;
			}
			java.awt.image.BufferedImage img;
			try{ img=MediaFiles.readPicture(f); }
			catch(IOException x){ img=null; } // (an SVG: that sprite only)
			if(img==null){ skippedTypes.add("Sprite3D ("+file.substring(file.lastIndexOf('/')+1)+")"); return; }
			int x=0,y=0,w=img.getWidth(),h=img.getHeight();
			if(Boolean.TRUE.equals(p.get("region_enabled"))&&p.get("region_rect") instanceof GodotText.Call rc){
				double[] r=rc.numbers();
				if(r.length>=4){ x=(int)r[0]; y=(int)r[1]; w=(int)r[2]; h=(int)r[3]; }
			}else{
				int hf=(int)Math.max(1,number(p.get("hframes"),1)),vf=(int)Math.max(1,number(p.get("vframes"),1)),fr=(int)number(p.get("frame"),0);
				w/=hf; h/=vf; x=(fr%hf)*w; y=(fr/hf%vf)*h;
			}
			x=Math.max(0,Math.min(x,img.getWidth()-1)); y=Math.max(0,Math.min(y,img.getHeight()-1));
			w=Math.max(1,Math.min(w,img.getWidth()-x)); h=Math.max(1,Math.min(h,img.getHeight()-y));
			boolean fh=Boolean.TRUE.equals(p.get("flip_h")),fv=Boolean.TRUE.equals(p.get("flip_v"));
			int tint=colour(p.get("modulate"),0xffffffff);
			String key=file+"#"+x+","+y+","+w+","+h+(fh?"h":"")+(fv?"v":"")+"#"+Integer.toHexString(tint);
			Integer icon=boardIcons.get(key);
			if(icon==null){
				java.awt.image.BufferedImage pic=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_ARGB);
				for(int j=0;j<h;j++)for(int i=0;i<w;i++){
					int c=img.getRGB(x+(fh?w-1-i:i),y+(fv?h-1-j:j));
					if(tint!=0xffffffff){
						int a=(c>>>24)*(tint>>>24)/255,r=((c>>16)&255)*((tint>>16)&255)/255,g=((c>>8)&255)*((tint>>8)&255)/255,b=(c&255)*(tint&255)/255;
						c=a<<24|r<<16|g<<8|b;
					}
					pic.setRGB(i,j,c);
				}
				icon=EngineImport2D.icon(run,cv,file,stem(file),pic);
				boardIcons.put(key,icon);
			}
			OCardBase into=run.into;
			OButton b=new OButton(into,into.newPartId());
			b.name=name; b.style=1; b.showName=false; b.icon=icon; b.scaleIcon=true;
			b.left=0; b.top=0; b.width=w; b.height=h;
			into.partsList.add(b); into.btnList.add(b);
			// (centred on the node unless centered is false: then its top left there); offset in pixels, y up
			double[] off=vec2(p.get("offset"),0,0);
			boolean centred=!Boolean.FALSE.equals(p.get("centered"));
			board(b,number(p.get("pixel_size"),0.01),off[0]+(centred?0:w/2.0),off[1]+(centred?0:-h/2.0),m,up,p);
			run.partsMade=true;
		}

		/** A part made a board where the node is (its parent's place times its own), moved by (ox, oy) of its pixels, turned to
		 *  Godot's axis (Sprite3D) and billboard, its pixels pixelSize metres */
		private void board(OObject o,double pixelSize,double ox,double oy,float[] m,ONode3D up,Map<String,Object> p) throws xTalkException {
			float[] wm=up==null?m:Math3D.mul(up.world(),m);
			int axis=(int)number(p.get("axis"),2);
			if(axis==1)wm=Math3D.mul(wm,Math3D.trs(new float[]{0,0,0},Math3D.quatFromEuler(-90,0,0),new float[]{1,1,1})); // (facing up)
			else if(axis==0)wm=Math3D.mul(wm,Math3D.trs(new float[]{0,0,0},Math3D.quatFromEuler(0,90,0),new float[]{1,1,1})); // (facing +X)
			float[][] trs=decompose(wm);
			float px=(float)(ox*pixelSize),py=(float)(oy*pixelSize);
			float[] at={wm[0]*px+wm[4]*py+wm[12],wm[1]*px+wm[5]*py+wm[13],wm[2]*px+wm[6]*py+wm[14]};
			Scene3DPart w3=Scene3DWorld.of(run.into,true);
			float k=(float)(pixelSize*w3.settings("pixelspermeter").pixelsPerMeter);
			Part3DPlace q=new Part3DPlace();
			q.position=at; q.rotation=trs[1];
			q.scale=new float[]{trs[2][0]*k,trs[2][1]*k,trs[2][2]*k};
			q.billboard=number(p.get("billboard"),0)!=0;
			q.lit=Boolean.TRUE.equals(p.get("shaded"));
			o.place3d=q;
			Part3DPlace.changed(o,false);
			boards++;
		}

		private ONode3D modelFromFile(String name,String file,float[] m,ONode3D up,Map<String,Object> props,Res res) throws IOException, xTalkException {
			Choice cv=run.coverFor(choice,file);
			if(AssetLicenses.classOf(cv.license).equals(AssetLicenses.NOT_TAKEN)){
				run.rep.left.add(file+" — "+International.t("its licence keeps it out of an open stack: {0}",cv.license));
				return null;
			}
			File f=run.pkg.file(file);
			if(f==null){ run.rep.notes.add(International.t("{0} is missing: drawn without it",file)); return null; }
			ONode3D n=made(ONode3D.MODEL,name,m,up,null);
			try{ n.useFile(f); }
			catch(xTalkException x){ run.world.removeNode(n); run.rep.left.add(file+" — "+x.getMessage()); return null; }
			run.ledger(AssetLedger.ref3d(n.asset),cv,file);
			modelAssets.put(file,n.asset);
			GodotText.Section mat=res.subOf(props.get("material_override"));
			if(mat!=null){
				// a material over the whole model: its colour and finish on every slot
				ONode3D probe=new ONode3D(n.scene(),ONode3D.MODEL,0);
				material(probe,mat,res);
				for(int i=0;i<n.slotCount();i++){
					OMaterial3D om=n.materialObject(i,true);
					om.setProperty("color",((probe.color>>16)&255)+","+((probe.color>>8)&255)+","+(probe.color&255));
					om.setProperty("metallic",Float.toString(probe.metallic));
					om.setProperty("roughness",Float.toString(probe.roughness));
					if(!probe.texture.isEmpty())om.setProperty("texture",probe.texture);
				}
			}
			n.changed();
			return n;
		}

		/** A StandardMaterial3D / SpatialMaterial on a primitive model */
		private void material(ONode3D n,GodotText.Section mat,Res res){
			String t=mat.attr("type");
			if(t!=null&&!t.equals("StandardMaterial3D")&&!t.equals("SpatialMaterial")&&!t.equals("ORMMaterial3D")){
				run.rep.notes.add(International.t("{0}: the {1} of {2} drawn as plain colour",res.scenePath,t,n.name));
				return;
			}
			Map<String,Object> p=mat.props;
			int c=colour(p.get("albedo_color"),0xffffffff);
			n.color=c;
			n.metallic=(float)Math.max(0,Math.min(1,number(p.get("metallic"),0)));
			n.roughness=(float)Math.max(0,Math.min(1,number(p.get("roughness"),1)));
			boolean transparent=number(p.get("transparency"),0)>=1||Boolean.TRUE.equals(p.get("flags_transparent"));
			if(!transparent)n.color|=0xff000000;
			if(Boolean.TRUE.equals(p.get("emission_enabled")))n.emissive=colour(p.get("emission"),0xff000000);
			if(number(p.get("shading_mode"),1)==0||Boolean.TRUE.equals(p.get("flags_unshaded")))n.unlit=true;
			if(number(p.get("cull_mode"),number(p.get("params_cull_mode"),0))==2)n.doubleSided=true;
			if(number(p.get("texture_filter"),3)==0||number(p.get("texture_filter"),3)==2)n.textureSmooth=false;
			String tex=res.extOf(p.get("albedo_texture"));
			if(tex!=null){
				String asset=run.texture(choice,tex);
				if(asset!=null)n.texture=asset;
			}
			if(p.containsKey("uv1_scale")||p.containsKey("normal_texture")||p.containsKey("roughness_texture")||p.containsKey("metallic_texture"))
				run.rep.notes.add(International.t("{0}: {1}'s texture scale and extra maps were left out",res.scenePath,n.name));
		}

		private void environment(GodotText.Section env,Res res) throws xTalkException {
			Map<String,Object> p=env.props;
			if(clearColour!=0){
				// what Godot shows behind the 3D, by background_mode: 0 the clear colour, 1 the colour (black unless given), 2 the sky
				// (sky3D's gradient of its colours, its horizon as the sky colour), 3 the 2D canvas (the card's parts are over the 3D
				// anyway; the clear colour where it has none)
				int mode=(int)number(p.get("background_mode"),0), c;
				groundSaid=true;
				switch(mode){
					case 1: c=colour(p.get("background_color"),0xff000000); break;
					case 2: {
						int[] sky=skyColours(res.subOf(p.get("sky")),res);
						c=sky[1];
						Scene3DWorld.setProperty(run.into,"sky3d","gradient top "+rgb(sky[0])+", horizon "+rgb(sky[1])+", bottom "+rgb(sky[2]));
						break;
					}
					default: c=clearColour;
				}
				if(c!=0)Scene3DWorld.setProperty(run.into,"skycolor",rgb(c));
			}
			else if(p.containsKey("background_color")){
				int c=colour(p.get("background_color"),0xff000000);
				Scene3DWorld.setProperty(run.into,"skycolor",((c>>16)&255)+","+((c>>8)&255)+","+(c&255));
			}
			if(p.containsKey("ambient_light_color")){
				int c=colour(p.get("ambient_light_color"),0xff000000);
				Scene3DWorld.setProperty(run.into,"ambientcolor",((c>>16)&255)+","+((c>>8)&255)+","+(c&255));
			}
			if(p.containsKey("ambient_light_energy"))Scene3DWorld.setProperty(run.into,"ambientintensity",Double.toString(number(p.get("ambient_light_energy"),1)));
			// fog: Godot 4's exponential (about 95 % at 3/density), Godot 3's depth fog as it is
			if(Boolean.TRUE.equals(p.get("fog_enabled"))){
				Object fc=p.containsKey("fog_light_color")?p.get("fog_light_color"):p.get("fog_color");
				int c=colour(fc,0xffc4ccd6);
				double near,far;
				if(p.containsKey("fog_depth_begin")||p.containsKey("fog_depth_end")){ near=number(p.get("fog_depth_begin"),10); far=number(p.get("fog_depth_end"),100); }
				else{ near=0; far=3/Math.max(1e-6,number(p.get("fog_density"),0.01)); }
				if(far>near)Scene3DWorld.setProperty(run.into,"fog",((c>>16)&255)+","+((c>>8)&255)+","+(c&255)+","+n(near)+","+n(far));
			}
		}

		private static String rgb(int c){ return ((c>>16)&255)+","+((c>>8)&255)+","+(c&255); }

		/** A Godot Sky's top, horizon and bottom: its ProceduralSkyMaterial's (sky_top_color, sky_horizon_color, ground_bottom_color),
		 *  a PhysicalSkyMaterial's (rayleigh_color, the horizon, ground_color), with Godot's defaults; a panorama or a sky made
		 *  elsewhere: the procedural sky's defaults */
		private static int[] skyColours(GodotText.Section sky,Res res){
			int top=0xff62748c,hor=0xffa5a7ab,bottom=0xff332b22;
			GodotText.Section m=sky==null?null:res.subOf(sky.props.get("sky_material"));
			String t=m==null?null:m.attr("type");
			if("ProceduralSkyMaterial".equals(t))
				return new int[]{colour(m.props.get("sky_top_color"),top),colour(m.props.get("sky_horizon_color"),hor),colour(m.props.get("ground_bottom_color"),bottom)};
			if("PhysicalSkyMaterial".equals(t))
				return new int[]{colour(m.props.get("rayleigh_color"),0xff4d6799),hor,colour(m.props.get("ground_color"),0xff1a1209)};
			return new int[]{top,hor,bottom};
		}

		/** A Godot primitive mesh as HyperZebra's primitive text, and "quad" when it must be turned to face +Z */
		private static String[] primitive(GodotText.Section ms){
			String t=ms.attr("type");
			Map<String,Object> p=ms.props;
			if(t==null)return null;
			switch(t){
				case "BoxMesh":{ double[] v=vec(p.get("size"),1,1,1); return new String[]{"box "+n(v[0]/2)+","+n(v[1]/2)+","+n(v[2]/2),null}; }
				case "CubeMesh":{ double[] v=vec(p.get("size"),2,2,2); return new String[]{"box "+n(v[0]/2)+","+n(v[1]/2)+","+n(v[2]/2),null}; }
				case "SphereMesh":{
					double r=number(p.get("radius"),0.5);
					return new String[]{"sphere "+n(r)+","+(int)number(p.get("radial_segments"),24)+","+(int)number(p.get("rings"),12),null};
				}
				case "CylinderMesh":{
					double top=number(p.get("top_radius"),0.5),bottom=number(p.get("bottom_radius"),0.5),h=number(p.get("height"),2);
					int seg=(int)Math.max(3,Math.min(256,number(p.get("radial_segments"),64)));
					// (a cone or a cut one: the cone preset, turned over when it is wider at the top)
					if(Math.abs(top-bottom)>1e-6&&Math.max(top,bottom)>=0.01&&h>=0.01&&Math.max(top,bottom)<=100&&h<=100)
						return new String[]{"recipe:shape/cone radius "+n(Math.max(top,bottom))+", topradius "+n(Math.min(top,bottom))+", height "+n(h)+", segments "+seg,top>bottom?"flip":null};
					double r=(top+bottom)/2;
					return new String[]{"cylinder "+n(r)+","+n(h/2)+",24",null};
				}
				case "TorusMesh":{
					double in=number(p.get("inner_radius"),0.5),out=number(p.get("outer_radius"),1);
					if(out<in){ double x=in; in=out; out=x; }
					if(out-in<0.005||(in+out)/2>100)return null;
					int rings=(int)Math.max(3,Math.min(256,number(p.get("rings"),64))),sides=(int)Math.max(3,Math.min(128,number(p.get("ring_segments"),32)));
					return new String[]{"recipe:shape/torus radius "+n((in+out)/2)+", thickness "+n(out-in)+", segments "+rings+", sides "+sides,null};
				}
				case "PrismMesh":{
					// (a triangle across X and Y, its top at left_to_right of the width, as deep as the size's Z: the extrude preset)
					double[] v=vec(p.get("size"),1,1,1);
					double l2r=number(p.get("left_to_right"),0.5);
					if(v[2]<0.001||v[2]>10||v[0]<=0||v[1]<=0)return null;
					return new String[]{"recipe:shape/extrude outline "+n(-v[0]/2)+","+n(-v[1]/2)+";"+n(v[0]/2)+","+n(-v[1]/2)+";"+n(-v[0]/2+l2r*v[0])+","+n(v[1]/2)
						+", depth "+n(v[2])+", smooth false",null};
				}
				case "CapsuleMesh":{
					double r=number(p.get("radius"),0.5);
					double hh=p.containsKey("mid_height")?number(p.get("mid_height"),1)/2:Math.max(0,number(p.get("height"),2)/2-r);
					return new String[]{"capsule "+n(r)+","+n(hh)+",24,6",null};
				}
				case "PlaneMesh":{ double[] v=vec2(p.get("size"),2,2); return new String[]{"plane "+n(v[0]/2)+","+n(v[1]/2)+",1,1",null}; }
				case "QuadMesh":{ double[] v=vec2(p.get("size"),1,1); return new String[]{"plane "+n(v[0]/2)+","+n(v[1]/2)+",1,1","quad"}; }
				default: return null;
			}
		}
		private static String[] csg(String type,Map<String,Object> p){
			if(type.startsWith("CSGBox")){
				double[] v=p.containsKey("size")?vec(p.get("size"),2,2,2):new double[]{number(p.get("width"),2),number(p.get("height"),2),number(p.get("depth"),2)};
				return new String[]{"box "+n(v[0]/2)+","+n(v[1]/2)+","+n(v[2]/2)};
			}
			if(type.startsWith("CSGSphere"))return new String[]{"sphere "+n(number(p.get("radius"),0.5))+",24,12"};
			if(type.startsWith("CSGTorus")){
				double in=number(p.get("inner_radius"),0.5),out=number(p.get("outer_radius"),1);
				if(out<in){ double x=in; in=out; out=x; }
				if(out-in<0.005||(in+out)/2>100)return null;
				int sides=(int)Math.max(3,Math.min(256,number(p.get("sides"),8))),ring=(int)Math.max(3,Math.min(128,number(p.get("ring_sides"),6)));
				return new String[]{"recipe:shape/torus radius "+n((in+out)/2)+", thickness "+n(out-in)+", segments "+sides+", sides "+ring};
			}
			double r=number(p.get("radius"),0.5),h=number(p.get("height"),2);
			if(Boolean.TRUE.equals(p.get("cone"))&&r>=0.01&&r<=100&&h>=0.01&&h<=100)
				return new String[]{"recipe:shape/cone radius "+n(r)+", topradius 0, height "+n(h)+", segments "+(int)Math.max(3,Math.min(256,number(p.get("sides"),8)))};
			return new String[]{"cylinder "+n(r)+","+n(h/2)+",24"};
		}
		/** An Area3D's collision shape as a primitive (a trigger's volume) */
		private static String shape(GodotText.Section sh){
			String t=sh.attr("type");
			Map<String,Object> p=sh.props;
			if(t==null)return null;
			switch(t){
				case "BoxShape3D":{ double[] v=vec(p.get("size"),1,1,1); return "box "+n(v[0]/2)+","+n(v[1]/2)+","+n(v[2]/2); }
				case "BoxShape":{ double[] v=vec(p.get("extents"),1,1,1); return "box "+n(v[0])+","+n(v[1])+","+n(v[2]); }
				case "SphereShape3D": case "SphereShape": return "sphere "+n(number(p.get("radius"),t.endsWith("3D")?0.5:1))+",16,8";
				case "CapsuleShape3D":{ double r=number(p.get("radius"),0.5); return "capsule "+n(r)+","+n(Math.max(0,number(p.get("height"),2)/2-r))+",16,4"; }
				case "CylinderShape3D": return "cylinder "+n(number(p.get("radius"),0.5))+","+n(number(p.get("height"),2)/2)+",16";
				default: return null;
			}
		}

		/** A node's transform: transform = Transform3D(…) (rows of the basis, then the origin), else position/rotation/scale */
		static float[] transform(Map<String,Object> props){
			Object t=props.get("transform");
			if(t instanceof GodotText.Call c&&(c.name.equals("Transform3D")||c.name.equals("Transform"))&&c.args.size()==12){
				double[] a=c.numbers();
				float[] m=Math3D.identity();
				for(int r=0;r<3;r++)for(int col=0;col<3;col++)m[col*4+r]=(float)a[r*3+col];
				m[12]=(float)a[9]; m[13]=(float)a[10]; m[14]=(float)a[11];
				return m;
			}
			double[] pos=vec(props.get("position"),0,0,0),rot=vec(props.get("rotation"),0,0,0),scl=vec(props.get("scale"),1,1,1);
			if(props.containsKey("translation"))pos=vec(props.get("translation"),0,0,0); // Godot 3
			if(props.containsKey("rotation_degrees")){ double[] d=vec(props.get("rotation_degrees"),0,0,0); rot=new double[]{Math.toRadians(d[0]),Math.toRadians(d[1]),Math.toRadians(d[2])}; }
			// Godot's Euler order is YXZ: q = qY·qX·qZ
			float[] q=Math3D.quatMul(Math3D.quatAxisAngle(0,1,0,(float)Math.toDegrees(rot[1])),
				Math3D.quatMul(Math3D.quatAxisAngle(1,0,0,(float)Math.toDegrees(rot[0])),Math3D.quatAxisAngle(0,0,1,(float)Math.toDegrees(rot[2]))));
			if(props.get("quaternion") instanceof GodotText.Call qc&&qc.args.size()==4){ double[] v=qc.numbers(); q=Math3D.quatNormalize(new float[]{(float)v[0],(float)v[1],(float)v[2],(float)v[3]}); }
			return Math3D.trs(new float[]{(float)pos[0],(float)pos[1],(float)pos[2]},q,new float[]{(float)scl[0],(float)scl[1],(float)scl[2]});
		}

		/** A matrix as position, rotation and scale (a mirrored one: its x scale made negative) */
		static float[][] decompose(float[] m){
			float sx=len(m[0],m[1],m[2]),sy=len(m[4],m[5],m[6]),sz=len(m[8],m[9],m[10]);
			float det=m[0]*(m[5]*m[10]-m[9]*m[6])-m[4]*(m[1]*m[10]-m[9]*m[2])+m[8]*(m[1]*m[6]-m[5]*m[2]);
			if(det<0)sx=-sx;
			float ix=sx==0?0:1/sx,iy=sy==0?0:1/sy,iz=sz==0?0:1/sz;
			float[] q=Math3D.quatFromBasis(m[0]*ix,m[1]*ix,m[2]*ix,m[4]*iy,m[5]*iy,m[6]*iy,m[8]*iz,m[9]*iz,m[10]*iz);
			return new float[][]{{m[12],m[13],m[14]},q,{sx,sy,sz}};
		}
		private static float len(float x,float y,float z){ return (float)Math.sqrt(x*x+y*y+z*z); }

		static boolean isModelFile(String lower){
			return lower.endsWith(".glb")||lower.endsWith(".gltf")||lower.endsWith(".vrm")||lower.endsWith(".obj")||lower.endsWith(".fbx")||lower.endsWith(".vox")||lower.endsWith(".stl")||lower.endsWith(".ply");
		}
		static double number(Object v,double otherwise){ return v instanceof Double d?d:v instanceof Boolean b?(b?1:0):otherwise; }
		private static double[] vec(Object v,double x,double y,double z){
			if(v instanceof GodotText.Call c&&c.args.size()>=3){ double[] d=c.numbers(); return new double[]{d[0],d[1],d[2]}; }
			return new double[]{x,y,z};
		}
		private static double[] vec2(Object v,double x,double y){
			if(v instanceof GodotText.Call c&&c.args.size()>=2){ double[] d=c.numbers(); return new double[]{d[0],d[1]}; }
			return new double[]{x,y};
		}
		/** A Color(r, g, b[, a]) (0-1, as the editor shows it) as ARGB */
		static int colour(Object v,int otherwise){
			if(!(v instanceof GodotText.Call c)||c.args.size()<3)return otherwise;
			double[] d=c.numbers();
			int r=ch(d[0]),g=ch(d[1]),b=ch(d[2]),a=d.length>3?ch(d[3]):255;
			return a<<24|r<<16|g<<8|b;
		}
		private static int ch(double x){ return Double.isNaN(x)?0:(int)Math.round(Math.max(0,Math.min(1,x))*255); }
		private static String n(double d){ return GodotText.num(Math.round(d*10000)/10000.0); }
	}
}
