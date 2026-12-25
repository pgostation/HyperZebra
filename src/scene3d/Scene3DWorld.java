import java.util.ArrayList;

/**
 * The 3D space of a card or background (3D-BASIC-SPEC-ja.md §4.1, D10, 0.5): models, cameras and lights are put on the card
 * itself, seen in the card window over the background's picture (§9). Each card and background holds one, made when first
 * needed and saved only when it has nodes or settings of its own.
 * <p>
 * A world is kept as a shape of kind scene3d that is not among the owner's parts (OCardBase.world3d): it spans the card, has
 * no script and no part number, and lends the scene part's nodes, drawing, ray picking, card values and saving. A node's
 * messages go through it (nothing there) to the card, a background's on through the card to the background (as its buttons).
 * The card's world draws the background's nodes too ({@link Scene3DPart#shownNodes}), with the card's own settings over the
 * background's.
 */
final class Scene3DWorld {
	private Scene3DWorld(){}

	/** The id of a world's shape (the parts' shapes have ids from 1) */
	static final int ID=0;

	/** The card's or background's world, made when create is true; else null when it has none */
	static Scene3DPart of(OCardBase owner,boolean create){
		if(owner==null)return null;
		OShape s=owner.world3d;
		if(s==null){
			if(!create)return null;
			s=make(owner);
			owner.world3d=s;
		}
		fit(s);
		return s.scene3d;
	}

	private static OShape make(OCardBase owner){
		OShape s=OShape.create(owner,ID,"scene3d");
		s.fillColor=null; s.strokeColor=null;
		Scene3DPart p=new Scene3DPart(s);
		p.world=true;
		p.transparent=true; // (no sky colour: the background's picture shows where nothing is drawn)
		s.scene3d=p;
		fit(s);
		return s;
	}

	/** A world spans the card */
	private static void fit(OShape s){
		OStack st=s.parent instanceof OCardBase cb?cb.stack:null;
		int w=st==null?512:Math.max(1,st.width),h=st==null?342:Math.max(1,st.height);
		s.left=0; s.top=0;
		if(s.width!=w||s.height!=h){ s.width=w; s.height=h; }
	}

	/** Whether the shape is a world (not a scene3D part of the card) */
	static boolean is(OShape s){ return s!=null&&s.scene3d!=null&&s.scene3d.world; }

	/** The world the card shows (its own, with its background's nodes drawn in it), made when the card or its background has nodes */
	static Scene3DPart shown(OCard cd){
		if(cd==null)return null;
		Scene3DPart own=of(cd,false),bg=of(cd.bg,false);
		boolean any=own!=null&&!own.nodes.isEmpty()||bg!=null&&!bg.nodes.isEmpty()||hasBoards(cd)||hasBoards(cd.bg);
		return any?of(cd,true):own;
	}

	private static boolean hasBoards(OCardBase layer){
		if(layer==null)return false;
		if(layer.partsList!=null)for(OObject o:layer.partsList)if(o.place3d!=null)return true;
		if(layer.shapeList!=null)for(OShape o:layer.shapeList)if(o.place3d!=null)return true;
		return false;
	}

	/** The world shape the current card shows (for its view), or null when there is nothing in 3D */
	static OShape shownShape(OCard cd){
		Scene3DPart p=shown(cd);
		return p==null||!p.hasContent()?null:p.shape;
	}

	/** The node, or the part put in the space, under a card point of the current card's world; null: nothing there */
	static OObject targetAt(OCard cd,int x,int y){
		lastBoardPoint=null;
		Scene3DPart p=shown(cd);
		if(p==null||!p.hasContent())return null;
		Pick3D.Hit h=p.hit(x+0.5,y+0.5);
		ONode3D n=p.nodeOf(h);
		if(n!=null)return n.isShown()?n:null;
		OObject board=p.boardOf(h);
		if(board==null)return null;
		Part3DPlace q=board.place3d;
		int[] at=q.rectPoint(board,q.node.world,h.x,h.y,h.z,p.settings("pixelspermeter").pixelsPerMeter);
		if(at==null)return null;
		lastBoardPoint=at;
		return board;
	}
	/** Where in its rect (card coordinates) the last targetAt hit a part put in the space; null when it hit none */
	static int[] lastBoardPoint;

	/** Where a card point is on the plane of a part's board, as a point of its rect (also off the board: a drag that goes past
	 *  it); the point itself for a part on the screen or when the plane is not met */
	static int[] boardPlanePoint(OCard cd,OObject board,int x,int y){
		if(board==null||board.place3d==null)return new int[]{x,y};
		Scene3DPart p=shown(cd);
		if(p==null)return new int[]{x,y};
		p.scene(); // (the boards' places now)
		int[] at=board.place3d.planePoint(board,board.place3d.node.world,p.rayAt(x+0.5,y+0.5),p.settings("pixelspermeter").pixelsPerMeter);
		return at!=null?at:new int[]{x,y};
	}

	/** The point of a part put in the space that a card point is over now, or null (the release of a press on it) */
	static int[] boardPoint(OCard cd,OObject board,int x,int y){
		return targetAt(cd,x,y)==board?lastBoardPoint:null;
	}

	/** Whether a card point is in the rect of a part put in the space (where its view lies, unseen) */
	static boolean boardRectAt(OCard cd,int x,int y){
		if(cd==null)return false;
		for(OCardBase layer:new OCardBase[]{cd,cd.bg}){
			if(layer==null)continue;
			if(layer.partsList!=null)for(OObject o:layer.partsList)if(o.place3d!=null&&x>=o.left&&y>=o.top&&x<o.left+o.width&&y<o.top+o.height)return true;
			if(layer.shapeList!=null)for(OShape o:layer.shapeList)if(o.place3d!=null&&x>=o.left&&y>=o.top&&x<o.left+o.width&&y<o.top+o.height)return true;
		}
		return false;
	}

	/** The node of the current card's world under a card point, or null */
	static ONode3D nodeAt(OCard cd,int x,int y){
		return targetAt(cd,x,y) instanceof ONode3D n?n:null;
	}

	// ================================================================== the settings, as properties of the card or background (§4.1)

	static final java.util.Set<String> SETTINGS=java.util.Set.of("camera","ambientcolor","ambientintensity","skycolor","fog",
		"antialias","steprate","pixelspermeter","gravity","sky3d","sunlight3d");

	/** A card's or background's 3D setting, or null when the name is not one: the card's own, else its background's */
	static String property(OCardBase owner,String p){
		if(p.equals("nodes")){ Scene3DPart own=of(owner,false); return own==null?"":own.property("nodes"); } // its own nodes, one a line
		if(p.equals("drawstats")){ Scene3DPart own=of(owner,false); return own==null?"0,0,0":own.property("drawstats"); } // its last picture's work
		if(!SETTINGS.contains(p))return null;
		Scene3DPart own=of(owner,false);
		if(own!=null&&own.own.contains(p))return own.setting(p);
		if(owner instanceof OCard cd){
			Scene3DPart bg=of(cd.bg,false);
			if(bg!=null&&bg.own.contains(p))return bg.setting(p);
		}
		return (own!=null?own:of(owner,true)).setting(p);
	}

	/** Sets it; false when the name is not a 3D setting. Empty takes the card's own value away (the background's shows again). */
	static boolean setProperty(OCardBase owner,String p,String value) throws xTalkException {
		if(!SETTINGS.contains(p))return false;
		Scene3DPart w=of(owner,true);
		String v=value.trim();
		if(v.isEmpty()&&owner instanceof OCard&&!p.equals("skycolor")&&!p.equals("fog")&&!p.equals("camera")){ w.own.remove(p); w.changed(); return true; }
		w.setSetting(p,v);
		return true;
	}

	// ================================================================== Objects ▸ New Model 3D / Camera 3D / Light 3D (§10)

	/** A new model, camera or light in the space, 3 m in front of the card's camera (a model above the floor); named Model,
	 *  Model 2, … */
	static ONode3D newNode(OCardBase owner,int kind){ return newNode(owner,kind,null); }
	/**
	 * view: where the 3D editor looks from now, its own camera (a new camera goes there); null: the card's camera. A new
	 * camera is put where the view is looked from, the card's lens kept: the first one becomes the card's camera, and the card
	 * showed what it did (it went 3 m ahead, and the card's view jumped forward)
	 */
	static ONode3D newNode(OCardBase owner,int kind,Render3DScene.Camera view){
		Scene3DPart world=of(owner,true);
		Scene3DPart shown=owner instanceof OCard cd?of(cd,true):world;
		String base=kind==ONode3D.CAMERA?"Camera":kind==ONode3D.LIGHT?"Light":kind==ONode3D.EMITTER?"Emitter":"Model";
		// (the card's view before the node is there: a first camera is the card's from then on, and the scene built again
		// looked through it, not yet put anywhere)
		Render3DScene.Camera c=copyOf(shown.scene().camera);
		ONode3D n=world.addNode(kind,freeName(world,kind,base));
		float[] f=Math3D.rotate(c.rotation,new float[]{0,0,-1});
		float[] at={c.position[0]+f[0]*3,c.position[1]+f[1]*3,c.position[2]+f[2]*3};
		if(kind==ONode3D.MODEL)at[1]=Math.max(at[1],0.25f);
		n.position=at;
		if(kind==ONode3D.CAMERA){
			Render3DScene.Camera from=view!=null?view:c;
			n.position=from.position.clone(); n.rotation=from.rotation.clone();
			n.orthographic=c.projection==Render3DScene.Camera.ORTHOGRAPHIC; n.fieldOfView=c.fieldOfView; n.near=c.near; n.far=c.far; n.orthoHeight=c.height;
		}
		if(kind==ONode3D.LIGHT)n.position=new float[]{at[0],at[1]+2,at[2]};
		n.changed();
		if(kind==ONode3D.MODEL)standInView(owner,n);
		owner.changed=true;
		return n;
	}
	private static Render3DScene.Camera copyOf(Render3DScene.Camera a){
		Render3DScene.Camera b=new Render3DScene.Camera();
		b.position=a.position.clone(); b.rotation=a.rotation.clone(); b.projection=a.projection; b.fieldOfView=a.fieldOfView;
		b.near=a.near; b.far=a.far; b.height=a.height;
		return b;
	}
	private static boolean taken(Scene3DPart p,String name){
		for(ONode3D n:p.nodes)if(n.name.equalsIgnoreCase(name))return true;
		return false;
	}
	/** A name no node of the space has: base, else base 2, base 3… (a pasted "Model 2" becomes "Model 3", not "Model 2 2") */
	static String freeName(Scene3DPart world,int kind,String base){
		String name=base;
		if(world.find(kind,name,false)==null&&!taken(world,name))return name;
		java.util.regex.Matcher m=java.util.regex.Pattern.compile("^(.*\\S) +\\d+$").matcher(base);
		if(m.matches())base=m.group(1);
		for(int i=2;;i++){
			name=base+" "+i;
			if(world.find(kind,name,false)==null&&!taken(world,name))return name;
		}
	}

	/**
	 * A new model (Objects ▸ New Model 3D, a preset from the shelf) put where the card's camera sees it whole, standing on
	 * what is under it (the ground, a floor, a table; height 0 where there is nothing). It used to go 3 m ahead of the camera
	 * at about its height: every model floated a metre up and a big one (a car, a house) filled the card. The place is looked
	 * for along the camera's view over the ground: seen whole with a margin, about a third of the view across or high, a
	 * little below the middle. Nothing seen whole (the camera looks up at the sky): on the ground ahead all the same.
	 */
	static void standInView(OCardBase owner,ONode3D n){
		float[] b=Scene3DPresets.worldBounds(n);
		if(b==null)return;
		Scene3DPart shown=owner instanceof OCard cd?of(cd,true):of(owner,true);
		Render3DScene scene=shown.scene();
		Render3DScene.Camera cam=scene.camera;
		int w=owner.stack!=null&&owner.stack.width>0?owner.stack.width:640,h=owner.stack!=null&&owner.stack.height>0?owner.stack.height:480;
		float[] wp=n.worldPosition();
		float rx=(b[3]-b[0])/2,ry=(b[4]-b[1])/2,rz=(b[5]-b[2])/2;
		float offX=(b[0]+b[3])/2-wp[0],offZ=(b[2]+b[5])/2-wp[2],below=wp[1]-b[1];
		// along the ground the way the camera looks (looking straight down: the way the top of the view is)
		float[] f=Math3D.rotate(cam.rotation,new float[]{0,0,-1});
		double hx=f[0],hz=f[2],hl=Math.hypot(hx,hz);
		if(hl<0.05){ float[] up=Math3D.rotate(cam.rotation,new float[]{0,1,0}); hx=up[0]; hz=up[2]; hl=Math.hypot(hx,hz); }
		if(hl<1e-6){ hx=0; hz=-1; hl=1; }
		hx/=hl; hz/=hl;
		java.util.Set<Render3DScene.Node> own=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		ownRenderNodes(n,own,0);
		double best=Double.MAX_VALUE;
		float[] place=null;
		float mx=w*0.06f,my=h*0.06f;
		for(double d=0.5;d<=400;d*=1.06){
			float cx=(float)(cam.position[0]+hx*d),cz=(float)(cam.position[2]+hz*d);
			float g=groundAt(scene,cx,cz,cam.position[1],own);
			float x1=Float.MAX_VALUE,y1=Float.MAX_VALUE,x2=-Float.MAX_VALUE,y2=-Float.MAX_VALUE;
			boolean seen=true;
			for(int k=0;k<8&&seen;k++){
				float[] p=Pick3D.project(cam,cx+((k&1)==0?-rx:rx),g+((k&2)==0?0:2*ry),cz+((k&4)==0?-rz:rz),w,h);
				seen=p!=null&&p[0]>=mx&&p[0]<=w-mx&&p[1]>=my&&p[1]<=h-my;
				if(seen){ x1=Math.min(x1,p[0]); x2=Math.max(x2,p[0]); y1=Math.min(y1,p[1]); y2=Math.max(y2,p[1]); }
			}
			if(!seen)continue;
			double fill=Math.max(1e-3,Math.max((x2-x1)/w,(y2-y1)/h)); // (how much of the view it takes, across or high)
			double up=1-(y1+y2)/h; // (its middle: -1 the bottom of the view, 1 the top)
			double score=Math.abs(Math.log(fill/0.35))+Math.abs(up+0.15);
			if(score<best){ best=score; place=new float[]{cx,g,cz}; }
		}
		if(place==null){
			double tanY=Math.tan(Math.toRadians(Math.max(1,Math.min(170,cam.fieldOfView))/2));
			double far=Math.max(1,Math.sqrt(rx*rx+ry*ry+rz*rz)/(tanY*0.35));
			float cx=(float)(cam.position[0]+hx*far),cz=(float)(cam.position[2]+hz*far);
			place=new float[]{cx,groundAt(scene,cx,cz,cam.position[1],own),cz};
		}
		n.setWorldPosition(new float[]{place[0]-offX,place[1]+below,place[2]-offZ});
		n.changed();
	}
	private static void ownRenderNodes(ONode3D n,java.util.Set<Render3DScene.Node> into,int depth){
		into.add(n.renderNode);
		if(depth<64)for(ONode3D c:n.children())ownRenderNodes(c,into,depth+1);
	}
	/** The height of what is under x, z, looked for down from the camera's height, then from high up; 0 where nothing is */
	private static float groundAt(Render3DScene scene,float x,float z,float from,java.util.Set<Render3DScene.Node> skip){
		java.util.function.Predicate<Render3DScene.Node> keep=nd->!skip.contains(nd);
		Pick3D.Hit hit=Pick3D.cast(scene,new Pick3D.Ray(x,from,z,0,-1,0),keep);
		if(hit==null)hit=Pick3D.cast(scene,new Pick3D.Ray(x,from+1000,z,0,-1,0),keep);
		return hit!=null?hit.y:0;
	}

	// ================================================================== a scene3D part moved into the space (§4.1.1, 0.5)

	/**
	 * Moves a scene3D part's nodes and settings into its card's (a background's part: its background's) 3D space, and takes the
	 * part away: the nodes keep their places, names, scripts and materials (their ids too unless the space already uses them),
	 * the part's rect becomes its camera's rect when it did not fill the card, its sky and light become the space's settings
	 * where the space has none of its own, its script goes to the top of the card's (background's) script after a comment line,
	 * and a background's part's values for each card move with its nodes. Returns the scripts that still name the part
	 * (scene3D "x" in them no longer finds anything), one long name a line; empty when none do.
	 */
	static String moveIn(OShape window) throws xTalkException {
		Scene3DPart from=window.scene3d;
		if(from==null||from.world)throw new xTalkException("Only a scene3D part can be moved into the card's 3D space");
		if(!(window.parent instanceof OCardBase owner))throw new xTalkException("The scene3D is on no card");
		Scene3DPart to=of(owner,true);
		from.restoreBase(); // (a background's part: its own values in the nodes, not a card's)
		boolean empty=to.nodes.isEmpty();
		// the ids: kept when free
		java.util.Map<Integer,Integer> ids=new java.util.HashMap<>();
		java.util.Set<Integer> used=new java.util.HashSet<>();
		for(ONode3D n:to.nodes)used.add(n.id);
		for(ONode3D n:from.nodes){
			int id=n.id;
			if(used.contains(id)||id<=to.lastNodeId&&!empty)id=to.newNodeId();
			else to.lastNodeId=Math.max(to.lastNodeId,id);
			used.add(id);
			ids.put(n.id,id);
		}
		ONode3D main=from.camera();
		for(ONode3D n:new ArrayList<>(from.nodes)){
			n.parent=to.shape;
			n.id=ids.get(n.id);
			if(n.parentId!=0)n.parentId=ids.getOrDefault(n.parentId,0);
			synchronized(to){ to.nodes.add(n); }
		}
		synchronized(from){ from.nodes.clear(); }
		to.lastNodeId=Math.max(to.lastNodeId,maxId(to));
		// the camera: where the part was, unless it filled the card; the space's camera when it had none
		OStack st=owner.stack;
		int cw=st==null?window.width:st.width,ch=st==null?window.height:st.height;
		boolean filled=window.left<=0&&window.top<=0&&window.left+window.width>=cw&&window.top+window.height>=ch;
		if(main!=null){
			if(!filled||!empty){ main.viewRect=new int[]{window.left,window.top,window.left+window.width,window.top+window.height}; if(!empty)main.layer=1; }
			if(empty&&!to.own.contains("camera")){ to.cameraName=main.name; if(!main.name.isEmpty())to.own.add("camera"); }
		}
		// the settings the space has none of its own of
		if(!to.own.contains("skycolor")&&!from.transparent){ to.backgroundColor=from.backgroundColor; to.transparent=false; to.own.add("skycolor"); }
		if(!to.own.contains("ambientcolor")){ to.ambientColor=from.ambientColor; to.own.add("ambientcolor"); }
		if(!to.own.contains("ambientintensity")){ to.ambientIntensity=from.ambientIntensity; to.own.add("ambientintensity"); }
		if(!to.own.contains("fog")&&from.fogFar>from.fogNear){ to.fogColor=from.fogColor; to.fogNear=from.fogNear; to.fogFar=from.fogFar; to.own.add("fog"); }
		if(!to.own.contains("antialias")&&from.antialias!=2){ to.antialias=from.antialias; to.own.add("antialias"); }
		if(!to.own.contains("gravity")&&(from.gravity[0]!=0||from.gravity[1]!=-9.81f||from.gravity[2]!=0)){ to.gravity=from.gravity.clone(); to.own.add("gravity"); }
		if(!to.own.contains("steprate")&&from.stepRate!=60){ to.stepRate=from.stepRate; to.own.add("steprate"); }
		// a background's part: each card's values of its nodes, now of the space's
		if(owner instanceof OBackground bg&&st!=null){
			for(int cid:new ArrayList<>(st.cardIdList)){
				OCard cd;
				try{ cd=OCard.getOCard(st,cid,true); }catch(xTalkException e){ continue; }
				if(cd==null||cd.bgid!=bg.id||cd.scene3dCard==null)continue;
				java.util.TreeMap<Integer,java.util.TreeMap<String,String>> was=cd.scene3dCard.values.remove(window.id);
				if(was==null)continue;
				for(java.util.Map.Entry<Integer,java.util.TreeMap<String,String>> e:was.entrySet()){
					Integer id=ids.get(e.getKey());
					if(id==null)continue;
					for(java.util.Map.Entry<String,String> p:e.getValue().entrySet())cd.scene3dCard.put(ID,id,p.getKey(),p.getValue());
				}
				cd.changed=true;
			}
		}
		// the part's script: to the top of the card's (background's)
		String script=window.scriptList==null?"":String.join("\n",window.scriptList);
		if(!script.isBlank()){
			String ownerScript=owner.scriptList==null?"":String.join("\n",owner.scriptList);
			String moved="-- (moved from "+window.getShortName()+" into the 3D space)\n"+script;
			owner.setScript(ownerScript.isBlank()?moved:moved+"\n\n"+ownerScript);
		}
		String name=window.name;
		owner.shapeList.remove(window);
		owner.changed=true;
		to.revision++;
		to.changed();
		return scriptsNaming(st,name,window.id);
	}
	private static int maxId(Scene3DPart p){ int m=0; for(ONode3D n:p.nodes)m=Math.max(m,n.id); return m; }

	/** The scripts of the stack's loaded objects that name a scene3D part (by its name or id) */
	private static String scriptsNaming(OStack st,String name,int id){
		if(st==null)return "";
		StringBuilder out=new StringBuilder();
		java.util.List<OObject> all=new ArrayList<>();
		all.add(st);
		for(OBackground bg:st.bgCacheList)if(bg!=null)collect(bg,all);
		for(OCard cd:st.cdCacheList)if(cd!=null)collect(cd,all);
		String byName=name==null||name.isEmpty()?null:("scene3d \""+name+"\"").toLowerCase(java.util.Locale.ROOT);
		String byId=("scene3d id "+id).toLowerCase(java.util.Locale.ROOT);
		for(OObject o:all){
			if(o.scriptList==null)continue;
			String t=String.join("\n",o.scriptList).toLowerCase(java.util.Locale.ROOT);
			if(byName!=null&&t.contains(byName)||t.contains(byId+"\n")||t.contains(byId+" ")){ if(out.length()>0)out.append('\n'); out.append(o.getLongName()); }
		}
		return out.toString();
	}
	private static void collect(OCardBase cb,java.util.List<OObject> all){
		all.add(cb);
		if(cb.partsList!=null)all.addAll(cb.partsList);
		if(cb.shapeList!=null)all.addAll(cb.shapeList);
		Scene3DPart w=of(cb,false);
		if(w!=null)all.addAll(w.nodes);
	}

	// ================================================================== saving (inside the card's or background's element)

	static void writeXML(OCardBase owner,XmlOut w) throws XmlException {
		OShape s=owner.world3d;
		if(s==null||s.scene3d==null)return;
		Scene3DPart p=s.scene3d;
		if(p.nodes.isEmpty()&&p.own.isEmpty()&&p.lastNodeId==0)return;
		XmlOut o=new LinedXmlOut(w); // (one child a line: its nodes are JSON in the git text form)
		o.writeStartElement("world3d");
		p.writeXML(o);
		o.writeEndElement();
		w.writeCharacters("\n\t\t");
	}

	static void readXML(XmlIn r,OCardBase owner){
		OShape s=make(owner);
		try{
			while(r.hasNext()){
				int e=r.next();
				if(e==XmlIn.START_ELEMENT&&r.getLocalName().equals("scene3d")){
					Scene3DPart p=Scene3DPart.readXML(r,s);
					p.world=true;
					s.scene3d=p;
				}
				else if(e==XmlIn.END_ELEMENT&&r.getLocalName().equals("world3d"))break;
			}
		}catch(Exception ignored){}
		owner.world3d=s;
		fit(s);
	}
}
