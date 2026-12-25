import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;

/**
 * The 3D scene part (3D-BASIC-SPEC-ja.md §4.1): a shape of kind "scene3d" carries one of these. The card is the stage, its
 * buttons and fields the HUD, and the scene's nodes ({@link ONode3D}: models, cameras, lights) the things on the stage. The
 * shape gives the part its rectangle, its place among the card's parts (drawing and clicks in that order), its script,
 * selection and saving; this holds the nodes and the scene's own settings, draws them through a {@link Renderer3D} and turns
 * a click into a ray that picks the node the message goes to.
 */
final class Scene3DPart {
	final OShape shape;
	final NodeList nodes=new NodeList();

	/** The nodes, telling how often they were added, removed or reordered (the lookup index is made again then); one added
	 *  at the end goes into the index as it is (making thousands of nodes made the index again for each) */
	final class NodeList extends ArrayList<ONode3D> {
		int mods(){ return modCount; }
		@Override public boolean add(ONode3D n){
			synchronized(Scene3DPart.this){
				int before=modCount;
				super.add(n);
				Index x=index;
				if(x!=null&&x.mods==before){ x.add(n); x.mods=modCount; }
				return true;
			}
		}
	}
	/** The `camera` property: the name of the camera the scene looks through (empty: its first camera) */
	String cameraName="";
	int ambientColor=0xffffffff;
	float ambientIntensity=0.25f;
	int backgroundColor=0xff1e2229;
	boolean transparent;
	int fogColor=0xffffffff;
	float fogNear=0,fogFar=0;
	/** The fog takes the sky's colour at the horizon (fog "sky,near,far", 3D-MODELER-SPEC-ja.md §3.1) */
	boolean fogSky;
	int antialias=2;
	/** Mouse messages go to the node under the pointer (false: to the scene itself; clickNode3D still says which node) */
	boolean clickNodes=true;
	/** stepFrame a second (Scene3DStepper); 0: none */
	float stepRate=60;
	/** what pulls the dynamic bodies (m/s², 3D-BASIC-SPEC-ja.md §14.1) */
	float[] gravity={0,-9.81f,0};
	/** The sky (3D-MODELER-SPEC-ja.md §3.1, Sky3D): its kind and values canonical, "image <picture>", "none" or empty (skyColor) */
	String sky3d="";
	/** The light that follows the sky's sun (its name; empty: none) */
	String sunLight3D="";
	/** Bumped by every change: the picture is drawn again */
	int revision;

	// ================================================================== a card's or background's world (Scene3DWorld, 0.5)

	/** This is the 3D space of a card or background (Scene3DWorld), not a scene3D part */
	boolean world;
	/** A world's settings set on it (a card's: over its background's; the others come from the background) */
	final java.util.TreeSet<String> own=new java.util.TreeSet<>();
	/** A world's pixels to a metre: how large the 2D parts put in it are (§3) */
	float pixelsPerMeter=100;

	/** The background's world a card's world draws with it, or null */
	Scene3DPart backgroundWorld(){
		return world&&shape.parent instanceof OCard cd?Scene3DWorld.of(cd.bg,false):null;
	}
	/** The nodes drawn and picked: a card's world has its background's too */
	java.util.List<ONode3D> shownNodes(){
		// a copy, taken under the part's lock: the screen draws from it on its own thread while a script adds and deletes
		Scene3DPart bg=backgroundWorld();
		ArrayList<ONode3D> own;
		synchronized(this){ own=new ArrayList<>(nodes); }
		if(bg==null||bg.nodes.isEmpty())return own;
		bg.sync();
		ArrayList<ONode3D> all;
		synchronized(bg){ all=new ArrayList<>(bg.nodes); }
		all.addAll(own);
		return all;
	}
	/** A card's world: the buttons, fields and shapes put in it (its background's first), drawn as boards (Part3DPlace, §4.6) */
	java.util.List<OObject> boards(){
		if(!world||!(shape.parent instanceof OCard cd))return java.util.List.of();
		java.util.List<OObject> out=new ArrayList<>();
		for(OCardBase layer:new OCardBase[]{cd.bg,cd}){
			if(layer==null)continue;
			// (isShown: hidden or in a hidden panel, it is neither drawn nor hit)
			if(layer.partsList!=null)for(OObject o:layer.partsList)if(o.place3d!=null&&o.isShown())out.add(o);
			if(layer.shapeList!=null)for(OShape o:layer.shapeList)if(o.place3d!=null&&o.scene3d==null&&o.isShown())out.add(o);
		}
		return out;
	}
	/** Anything to draw: nodes, or parts put in the space */
	boolean hasContent(){ return !shownNodes().isEmpty()||!boards().isEmpty(); }
	/**
	 * What scene() makes, one for each thread: the screen draws on its own thread while the script's (mouseWithin at
	 * every idle, clicks, rayCast3D) works out hits. One list for both was emptied and refilled under the other's feet:
	 * frames drawn with things missing (flicker) and ConcurrentModificationExceptions in Pick3D. The render nodes are
	 * shared: scene() only puts new values in their fields.
	 */
	private static final class Built {
		final Render3DScene scene=new Render3DScene();
		/** The boards' render nodes of the last scene() */
		final java.util.IdentityHashMap<Render3DScene.Node,OObject> boards=new java.util.IdentityHashMap<>();
		/** The scene as each other camera sees it (sceneFor) */
		final java.util.IdentityHashMap<ONode3D,Render3DScene> views=new java.util.IdentityHashMap<>();
		/** The sky's render node (round the main camera) and each other camera's */
		final Render3DScene.Node sky=new Render3DScene.Node();
		final java.util.IdentityHashMap<ONode3D,Render3DScene.Node> viewSkies=new java.util.IdentityHashMap<>();
	}
	private final ThreadLocal<Built> built=new ThreadLocal<>();
	private Built built(){ Built b=built.get(); if(b==null){ b=new Built(); built.set(b); } return b; }
	/** The scene scene() last made on this thread (not made again), or null: what the browser's renderer knows it by */
	Render3DScene builtScene(){ Built b=built.get(); return b==null?null:b.scene; }
	/** The part whose board a hit is on, or null */
	OObject boardOf(Pick3D.Hit h){ return h==null?null:built().boards.get(h.node); }

	/** Where a setting comes from: a card's world's own, else its background's when that has it set */
	Scene3DPart settings(String p){
		if(!world||own.contains(p))return this;
		Scene3DPart bg=backgroundWorld();
		return bg!=null&&bg.own.contains(p)?bg:this;
	}
	/** A world's setting as its card property reads it */
	String setting(String p){
		switch(p){
			case "skycolor": return transparent?"":ONode3D.colourText(backgroundColor);
			case "pixelspermeter": return ONode3D.num(pixelsPerMeter);
			case "camera": return cameraName;
		}
		return property(p);
	}
	/** Sets a world's setting (it becomes its own) */
	void setSetting(String p,String v) throws xTalkException {
		switch(p){
			case "skycolor":
				if(v.isEmpty()||v.equalsIgnoreCase("none"))transparent=true;
				else{ backgroundColor=ONode3D.colour(p,v); transparent=false; }
				own.add(p); changed(); return;
			case "pixelspermeter":{ float f=ONode3D.number(p,v); if(f<=0)throw new xTalkException("pixelsPerMeter must be more than 0"); pixelsPerMeter=f; own.add(p); changed(); return; }
			case "camera":
				if(!v.isEmpty()&&findShown(ONode3D.CAMERA,v)==null)throw new xTalkException("No such camera: {0}",v);
				cameraName=v; own.add(p); changed(); return;
		}
		setProperty(p,v);
		own.add(p);
	}
	private ONode3D findShown(int kind,String name){
		for(ONode3D n:shownNodes())if(n.kind==kind&&n.name.equalsIgnoreCase(name))return n;
		return null;
	}

	/** Draws the view that shows this scene again: a background's world is seen in the current card's */
	void repaint(){
		shape.repaintView();
		if(world&&onBackground()){
			OStack st=((OBackground)shape.parent).stack;
			OCard cd=st==null?null:st.curCard;
			if(cd!=null&&cd.bg==shape.parent){
				Scene3DPart w=Scene3DWorld.of(cd,false);
				if(w!=null)w.shape.repaintView();
				else UiHost.get().world3DChanged(cd);
			}
		}else if(world)UiHost.get().world3DChanged(shape.parent instanceof OCard cd?cd:null);
	}

	private BufferedImage picture;
	private int pictureRevision=-1;

	Scene3DPart(OShape shape){ this.shape=shape; }
	/** The stack it is in (null: none yet) */
	OStack stackOf(){
		OObject p=shape.parent;
		if(p instanceof OCardBase cb)return cb.stack;
		return null;
	}

	/** A new scene part with a camera looking at the middle and a sun */
	static OShape create(OCardBase owner,int id){
		OShape s=OShape.create(owner,id,"scene3d");
		s.width=320; s.height=240;
		s.fillColor=null; s.strokeColor=null;
		Scene3DPart p=new Scene3DPart(s);
		s.scene3d=p;
		ONode3D cam=p.addNode(ONode3D.CAMERA,"Camera");
		cam.position=new float[]{0,1.6f,5};
		cam.rotation=Math3D.quatLookAt(cam.position,new float[]{0,0.5f,0});
		p.addNode(ONode3D.LIGHT,"Sun").shadows=true; // (a new scene's sun casts shadows)
		return s;
	}

	/**
	 * Where the default view stands and what it looks at (no camera node; also where a camera added in the info window goes):
	 * 1.6 m up at 0,0,5 looking at 0,0.5,0, those heights over the hills when the space has hills there (a terrain's flat
	 * place is at the hills' height, metres above y = 0: the view was under the ground)
	 */
	float[][] defaultView(){
		float eye=Scene3DPresets.hillsUnder(this,0,5),look=Scene3DPresets.hillsUnder(this,0,0);
		return new float[][]{{0,Float.isNaN(eye)?1.6f:Math.max(1.6f,eye+1.6f),5},{0,Float.isNaN(look)?0.5f:Math.max(0.5f,look+0.5f),0}};
	}

	void changed(){
		if(spawning>0){ changedQuietly(); return; } // (spawn: what it makes never changes the stack)
		revision++;
		shape.changed();
		repaint();
	}
	/** More than 0 while spawn makes a 3D object (its nodes, a preset's parts, a template's tree): the stack is not changed */
	static int spawning;
	/** A spawned node changed: drawn again, the stack not changed (SPRITE-GAMELOOP-SPEC-ja.md §4.1) */
	void changedQuietly(){
		revision++;
		repaint();
	}

	ONode3D addNode(int kind,String name){
		ONode3D n=new ONode3D(shape,kind,newNodeId());
		n.name=name==null?"":name;
		synchronized(this){ nodes.add(n); }
		changed();
		return n;
	}

	void removeNode(ONode3D n){
		Scene3DVideo.close(n);
		// a preset's model or part: its parts go with it (3D-MODELER-SPEC-ja.md §2.3)
		if(!n.recipe.isEmpty()||!n.partKey.isEmpty())for(ONode3D c:n.children())if(!c.partKey.isEmpty())removeNode(c);
		if(!n.recipe.isEmpty())Scene3DPresets.dropBoards(n,java.util.Set.of()); // (its boards: buttons in the space)
		// an emitter's emitters (a group's: PARTICLE-3D-SPEC-ja.md §3.5) go with it
		if(n.kind==ONode3D.EMITTER)for(ONode3D c:n.children())if(c.kind==ONode3D.EMITTER){ removeNode(c); if(c.spawned)SpriteLayer.forgetSpawned(c); }
		removeNodeOnly(n);
	}
	/** Removes a node alone (what is in it stays, in its parent) */
	void removeNodeOnly(ONode3D n){
		// what was in it stays where it is in the world, in the removed node's parent
		for(ONode3D c:n.children()){ try{ c.setParentNode(n.parentNode()); }catch(xTalkException e){ c.parentId=0; } }
		boolean had;
		synchronized(this){ had=nodes.remove(n); }
		if(had){
			forgetCardValues(n);
			if(n==clickNode)clickNode=null;
			if(n.spawned)changedQuietly(); else changed();
		}
	}

	/** The highest node id the scene has given (kept with it: a deleted node's id is never given again, so values kept for
	 *  it elsewhere - a card's own values of a background's scene - never reach another node) */
	int lastNodeId;

	/** A new node id: one more than any the scene has given (or, while hz mcp does a 3D change again, the id it gave the
	 *  first time: GivenIds, when that one is above them) */
	int newNodeId(){
		int max=lastNodeId;
		for(ONode3D n:nodes)max=Math.max(max,n.id);
		Integer again=GivenIds.nodeAgain();
		lastNodeId=again!=null&&again>max?again:max+1;
		GivenIds.gaveNode(lastNodeId);
		return lastNodeId;
	}

	/** The node's number among the scene's nodes of its kind (from 1) */
	int numberOf(ONode3D node){
		int i=0;
		for(ONode3D n:nodes){ if(n.kind==node.kind)i++; if(n==node)return i; }
		return 0;
	}

	/** A node by name, number (among that kind) or id; kind -1: any (node3D). Through an index of the nodes (a script turning
	 *  each of thousands of nodes by name each frame looked through all of them for each one), as a search from the first
	 *  node finds: the first of that name (ignoring case), else the nth of that kind, else none. */
	synchronized ONode3D find(int kind,String ref,boolean byId){
		String r=ref.trim();
		Index x=index();
		if(byId){
			int id;
			try{ id=Integer.parseInt(r); }catch(NumberFormatException e){ return null; }
			java.util.List<ONode3D> same=x.byId.get(id);
			if(same!=null)for(ONode3D n:same)if(n.id==id&&(kind<0||n.kind==kind))return n;
			return null;
		}
		java.util.List<ONode3D> named=x.byName.get(nameKey(r));
		if(named!=null)for(ONode3D n:named){
			if(n.name!=n.indexedName){ index=null; return find(kind,ref,false); } // (renamed without being told: made again)
			if((kind<0||n.kind==kind)&&n.name.equalsIgnoreCase(r))return n;
		}
		if(!r.matches("[0-9]+")){
			// none of that name in the index: a search after all (a name written into a node without telling the part:
			// importers, the Info panel), the index made again when it finds one
			synchronized(this){ for(ONode3D n:nodes)if((kind<0||n.kind==kind)&&n.name.equalsIgnoreCase(r)){ index=null; return n; } }
			return null;
		}
		{
			java.util.List<ONode3D> list=kind<0?x.all:x.byKind.get(kind);
			int want;
			try{ want=Integer.parseInt(r); }catch(NumberFormatException e){ return null; }
			return list!=null&&want>=1&&want<=list.size()?list.get(want-1):null;
		}
	}

	/** The nodes by name, id and kind, in the nodes' order; made again when they are added, removed, reordered or renamed */
	private static final class Index {
		int mods;
		final java.util.HashMap<String,java.util.List<ONode3D>> byName=new java.util.HashMap<>();
		final java.util.HashMap<Integer,java.util.List<ONode3D>> byId=new java.util.HashMap<>(),byKind=new java.util.HashMap<>();
		java.util.List<ONode3D> all;
		/** n put after the others */
		void add(ONode3D n){
			all.add(n);
			n.indexedName=n.name;
			byName.computeIfAbsent(nameKey(n.name),k->new ArrayList<>(1)).add(n);
			byId.computeIfAbsent(n.id,k->new ArrayList<>(1)).add(n);
			byKind.computeIfAbsent(n.kind,k->new ArrayList<>()).add(n);
		}
	}
	private volatile Index index;
	private synchronized Index index(){
		Index x=index;
		if(x!=null&&x.mods==nodes.mods())return x;
		x=new Index();
		x.mods=nodes.mods();
		x.all=new ArrayList<>(nodes.size()+16);
		for(ONode3D n:nodes)x.add(n);
		index=x;
		return x;
	}
	/** A name as equalsIgnoreCase compares it: two names equal ignoring case have the same key */
	static String nameKey(String name){
		StringBuilder b=null;
		for(int i=0;i<name.length();i++){
			char c=name.charAt(i),k=Character.toLowerCase(Character.toUpperCase(c));
			if(k!=c&&b==null){ b=new StringBuilder(name.length()); b.append(name,0,i); }
			if(b!=null)b.append(k);
		}
		return b==null?name:b.toString();
	}

	/** The camera the scene looks through, or null (a default view then) */
	ONode3D camera(){
		ONode3D first=null;
		String want=settings("camera").cameraName;
		java.util.List<ONode3D> list=shownNodes();
		// (a card's world: its own cameras before its background's, as a card's parts come first. Under the part's lock, as
		// shownNodes copies them: the screen asks this while it draws, and a script adding a node meanwhile made the frame fail
		// with a ConcurrentModificationException)
		synchronized(this){ for(ONode3D n:nodes)if(n.kind==ONode3D.CAMERA){ first=n; break; } }
		for(ONode3D n:list)if(n.kind==ONode3D.CAMERA){
			if(first==null)first=n;
			if(!want.isEmpty()&&n.name.equalsIgnoreCase(want))return n;
		}
		return first;
	}

	// ================================================================== a background's scene: each card's own values (§8, 0.3)

	/** The card whose values are in the nodes' fields now (null: the background's own, or not a background's scene) */
	private OCard applied;
	/** Per node while a card's values are in: the background's own {position, rotation, scale, visible}, and what was shown */
	private final java.util.IdentityHashMap<ONode3D,Object[]> base=new java.util.IdentityHashMap<>(),shown=new java.util.IdentityHashMap<>();

	boolean onBackground(){ return shape.parent instanceof OBackground; }

	/** The card this background's scene is seen on now, or null */
	private OCard currentCard(){
		OBackground bg=(OBackground)shape.parent;
		OStack st=bg.stack;
		OCard cd=st==null?null:st.curCard;
		return cd!=null&&cd.bg==bg?cd:null;
	}

	/** Puts the current card's own values into the nodes (the background's kept aside): before the nodes are read or changed */
	void sync(){
		if(!onBackground())return;
		OCard cd=currentCard();
		if(cd==applied&&(cd!=null||base.isEmpty()))return;
		synchronized(this){
			for(ONode3D n:nodes){ Object[] b=base.get(n); if(b!=null)put(n,b); }
			base.clear(); shown.clear();
			applied=cd;
			for(ONode3D n:nodes){
				base.put(n,snap(n));
				java.util.Map<String,String> own=cd==null||cd.scene3dCard==null?null:cd.scene3dCard.node(shape.id,n.id);
				if(own!=null)for(java.util.Map.Entry<String,String> e:own.entrySet())if(!n.isShared(e.getKey()))n.setCardValue(e.getKey(),e.getValue());
				shown.put(n,snap(n));
			}
			revision++;
		}
	}

	/**
	 * A node changed: what of its position, rotation, scale and visible changed becomes this card's own value, or the
	 * background's while the background is edited (or for a shared property) - the card's own value of it then given up
	 */
	void nodeChanged(ONode3D n){
		if(n.name!=n.indexedName)index=null; // (renamed: the lookup index is made again)
		if(!onBackground())return;
		synchronized(this){
			Object[] now=snap(n),b=base.get(n),was=shown.get(n);
			if(b==null||was==null){ base.put(n,now); shown.put(n,snap(n)); return; } // a new node: the background's
			boolean background=applied==null||HZ.editingBackground();
			for(int k=0;k<4;k++){
				if(same(now[k],was[k]))continue;
				String p=Scene3DCardData.PROPERTIES[k];
				if(background||n.isShared(p)){
					b[k]=copy(now[k]);
					// (a shared property keeps the cards' own values hidden, as sharedText keeps a background field's)
					if(background&&!n.isShared(p)&&applied!=null&&applied.scene3dCard!=null&&applied.scene3dCard.remove(shape.id,n.id,p))applied.changed=true;
				}else{
					if(applied.scene3dCard==null)applied.scene3dCard=new Scene3DCardData();
					applied.scene3dCard.put(shape.id,n.id,p,text(k,now[k]));
					applied.changed=true;
				}
			}
			shown.put(n,now);
		}
	}

	/** The card's values put in again (sharedProperties changed) */
	void resync(){ OCard cd=applied; synchronized(this){ for(ONode3D n:nodes){ Object[] b=base.get(n); if(b!=null)put(n,b); } base.clear(); shown.clear(); applied=null; } if(cd!=null)sync(); changed(); }
	/** The background's own values back in the nodes, no card's put in (the nodes leave the part: Scene3DWorld.moveIn) */
	void restoreBase(){ synchronized(this){ for(ONode3D n:nodes){ Object[] b=base.get(n); if(b!=null)put(n,b); } base.clear(); shown.clear(); applied=null; } }
	/** This card shows the background's values of the node again */
	void clearCardValues(ONode3D n){
		if(applied==null||applied.scene3dCard==null)return;
		applied.scene3dCard.removeNode(shape.id,n.id);
		applied.changed=true;
		resync();
	}

	/** The background's own {position, rotation, scale, visible} of a node while a card's are shown (saving), or null */
	synchronized Object[] baseOf(ONode3D n){ return applied==null?null:base.get(n); }

	/** A node left the scene: its card values go with it on every card */
	void forgetCardValues(ONode3D n){
		synchronized(this){ base.remove(n); shown.remove(n); }
		if(!onBackground())return;
		OStack st=((OBackground)shape.parent).stack;
		if(st==null)return;
		if(st.cdCacheList!=null)for(OCard cd:st.cdCacheList)if(cd!=null&&cd.scene3dCard!=null&&cd.bg==shape.parent){ cd.scene3dCard.removeNode(shape.id,n.id); cd.changed=true; }
	}

	private static Object[] snap(ONode3D n){ return new Object[]{n.position.clone(),n.rotation.clone(),n.scale.clone(),n.getVisible()}; }
	private static void put(ONode3D n,Object[] v){ n.position=((float[])v[0]).clone(); n.rotation=((float[])v[1]).clone(); n.scale=((float[])v[2]).clone(); n.setVisibleInternal((Boolean)v[3]); }
	private static boolean same(Object a,Object b){ return a instanceof float[] x?java.util.Arrays.equals(x,(float[])b):a.equals(b); }
	private static Object copy(Object v){ return v instanceof float[] f?f.clone():v; }
	private static String text(int k,Object v){ return k==3?v.toString():ONode3D.exact((float[])v); }

	/** The revision with the current card's values in (the picture's key) */
	int revisionNow(){
		sync();
		Scene3DPart bg=backgroundWorld();
		int key=bg==null?revision:revision*31+bg.revisionNow();
		int live=Camera3DTrack.liveKey(this); // (a timeline moving the camera: VR-SPEC-ja.md §8.4)
		if(live!=0)key=key*31+live;
		CameraBlend3D.Blend bl=blend;
		if(bl!=null)key=key*31+Double.hashCode(bl.k);
		double[] sh=shakeNow();
		return sh==null?key:key*31+java.util.Arrays.hashCode(sh);
	}

	/** tween the camera (CameraBlend3D, FOLLOW-CAMERA-3D-SPEC-ja.md §3.4): the change of camera the picture is on its way through */
	volatile CameraBlend3D.Blend blend;
	/** The camera the picture is drawn from now, before a timeline's, the viewOffset and a shake (what a change of camera starts
	 *  from: worked out now, not the last picture drawn, which the screen may have drawn or not since a script moved the camera);
	 *  null: no camera node */
	Render3DScene.Camera picture(){
		ONode3D cam=camera();
		if(cam==null)return null;
		Render3DScene.Camera c=CameraBlend3D.pose(cam);
		CameraBlend3D.mix(blend,c);
		return c;
	}

	/** shake camera now (FOLLOW-CAMERA-3D-SPEC-ja.md §3.6): the offset of the card's sprite layer (x, y pixels and a turn) when
	 *  this is the 3D space the current card shows, else null */
	private double[] shakeNow(){
		if(!world)return null;
		OStack st=HZ.stack();
		OCard cd=st==null?null:st.curCard;
		if(cd==null||Scene3DWorld.shown(cd)!=this)return null;
		return CameraShake.offset(cd,false);
	}
	/**
	 * The camera turned a little so that the middle of the picture moves by the shake's x, y (card pixels, of a picture height
	 * pixels high) and turns by its degrees, as the sprites do: turned, not moved, so it never goes into a wall and leaves no
	 * edge bare (an orthographic camera moves across, as its picture does not change with a turn)
	 */
	static void shake(Render3DScene.Camera c,double[] o,double height){
		if(height<=0)return;
		float[] q=c.rotation;
		if(c.projection==Render3DScene.Camera.ORTHOGRAPHIC){
			double k=c.height/height;
			float[] right=Math3D.rotate(q,new float[]{1,0,0}),up=Math3D.rotate(q,new float[]{0,1,0});
			for(int i=0;i<3;i++)c.position[i]+=(float)(-right[i]*o[0]*k+up[i]*o[1]*k);
			c.position=c.position.clone();
			c.rotation=Math3D.quatNormalize(Math3D.quatMul(q,Math3D.quatFromEuler(0,0,(float)o[2])));
			return;
		}
		double f=height/2/Math.tan(Math.toRadians(c.fieldOfView)/2); // (pixels from the eye to the picture)
		float down=(float)Math.toDegrees(Math.atan(o[1]/f)),left=(float)Math.toDegrees(Math.atan(o[0]/f));
		c.rotation=Math3D.quatNormalize(Math3D.quatMul(q,Math3D.quatFromEuler(down,left,(float)o[2])));
	}

	// ================================================================== the sky (3D-MODELER-SPEC-ja.md §3.1)

	/** A script's sky3D value, checked: a Sky3D kind with its values, image <picture>, none, or empty */
	String skyValue(String v) throws xTalkException {
		if(v.isEmpty())return "";
		if(v.equalsIgnoreCase("none"))return "none";
		if(v.regionMatches(true,0,"image",0,5)&&(v.length()==5||Character.isWhitespace(v.charAt(5)))){
			OStack st=shape.parent instanceof OCardBase cb?cb.stack:null;
			String t=Scene3DTextures.canonical(st,v.substring(5).trim());
			if(!t.startsWith(Scene3DAssets.FOLDER))throw new xTalkException("A sky image is a picture: sky3D image <file or image data>");
			return "image "+t;
		}
		Recipe3D r=Sky3D.recipe(v,null);
		if(r==null)throw new xTalkException("No such sky: {0}. Use one of: {1}",Recipe3D.idOf(v),String.join(", ",Sky3D.kinds()));
		return r.canonical();
	}
	/** The sky this scene shows (a card's world: its own, else its background's), or null */
	Sky3D.Made skyMade(){
		String v=settings("sky3d").sky3d;
		if(v.isEmpty()||v.equals("none"))return null;
		if(v.startsWith("image ")){
			OStack st=shape.parent instanceof OCardBase cb?cb.stack:null;
			Render3DScene.Texture t=Scene3DTextures.texture(st,v.substring(6),true,true);
			if(t==null)return null;
			synchronized(SKY_PICTURES){ return SKY_PICTURES.computeIfAbsent(t,k->Sky3D.fromPicture(k.width,k.height,k.argb)); }
		}
		Recipe3D r=Sky3D.recipe(v,null);
		return r==null?null:Sky3D.made(r);
	}
	// (small kept-while-used maps: the sky's few pictures and materials)
	private static final java.util.Map<Render3DScene.Texture,Sky3D.Made> SKY_PICTURES=recent(8);
	private static final java.util.Map<Sky3D.Made,Render3DScene.Material> SKY_MATERIALS=recent(8);
	private static <K,V> java.util.Map<K,V> recent(int most){
		return new java.util.LinkedHashMap<K,V>(16,0.75f,true){ @Override protected boolean removeEldestEntry(java.util.Map.Entry<K,V> e){ return size()>most; } };
	}
	private static Render3DScene.Material skyMaterial(Sky3D.Made m){
		synchronized(SKY_MATERIALS){
			return SKY_MATERIALS.computeIfAbsent(m,k->{
				Render3DScene.Material mat=new Render3DScene.Material();
				mat.sky=true; mat.unlit=true; mat.doubleSided=true;
				mat.baseTexture=new Render3DScene.Texture(k.width,k.height,k.argb);
				return mat;
			});
		}
	}
	/** The sky's node round a camera: just inside its far plane, turned with nothing (the sky moves only as the camera looks) */
	private static void placeSky(Render3DScene.Node n,Sky3D.Made m,Render3DScene.Camera c){
		n.mesh=Sky3D.sphere(); n.overrides=new Render3DScene.Material[]{skyMaterial(m)};
		float r=Math.max(c.near*4,c.far*0.9f);
		n.world=Math3D.trs(c.position.clone(),Math3D.quatIdentity(),new float[]{r,r,r});
		n.visible=c.projection!=Render3DScene.Camera.ORTHOGRAPHIC; n.id=-2; n.castsShadow=false; n.pickable=false; n.sky=true;
	}

	// ================================================================== drawing

	/** The renderer's description of this scene, made afresh from the nodes */
	Render3DScene scene(){
		long pt=Prof3D.t();
		try{ return sceneMade(); }finally{ Prof3D.add(Prof3D.SCENE_BUILD,pt); }
	}
	private Render3DScene sceneMade(){
		sync();
		Built b=built();
		Render3DScene s=b.scene;
		Scene3DPart sky=settings("skycolor"),amb=settings("ambientcolor"),ambk=settings("ambientintensity"),fg=settings("fog");
		s.background=sky.transparent?0x00000000:sky.backgroundColor|0xff000000;
		float k=ambk.ambientIntensity;
		int ac=amb.ambientColor;
		s.ambient=new float[]{ONode3D.lin(ac>>16)*k,ONode3D.lin(ac>>8)*k,ONode3D.lin(ac)*k};
		s.fogColor=fg.fogColor&0xffffff; s.fogNear=fg.fogNear; s.fogFar=fg.fogFar;
		s.antialias=settings("antialias").antialias;
		OStack lst=stackOf();
		s.look=Node3DTrack.look(this,lst!=null?lst.look3D:Look3D.DEFAULT); // (the stack's look: SHADER-SPEC-ja.md §11, as a timeline changes it)
		Node3DTrack.prepare(this,shownNodes()); // (nodes a timeline moves: before any world place is worked out)
		s.time=(float)(GameClock.now()/1e9%100000);
		ONode3D cam=camera();
		Render3DScene.Camera c=s.camera;
		if(cam!=null){
			c.position=cam.worldPosition(); c.rotation=cam.worldRotation();
			c.projection=cam.orthographic?Render3DScene.Camera.ORTHOGRAPHIC:Render3DScene.Camera.PERSPECTIVE;
			c.fieldOfView=cam.fieldOfView; c.near=cam.near; c.far=cam.far; c.height=cam.orthoHeight;
			CameraBlend3D.mix(blend,c); // (a change of camera on its way: §3.4)
			Camera3DTrack.live(this,cam,c);
			CameraBlend3D.offset(cam,c); // (viewOffset: the picture only, §3.5)
			double[] sh=shakeNow();
			if(sh!=null)shake(c,sh,shape.height);
		}else{
			float[][] v=defaultView();
			c.position=v[0]; c.rotation=Math3D.quatLookAt(v[0],v[1]);
			c.projection=Render3DScene.Camera.PERSPECTIVE; c.fieldOfView=50; c.near=0.05f; c.far=1000;
		}
		s.lights.clear(); s.nodes.clear(); s.particles.clear();
		Sky3D.Made sk=skyMade();
		String sunName=sk==null||sk.sunToward==null?"":settings("sunlight3d").sunLight3D;
		if(sk!=null){
			placeSky(b.sky,sk,c);
			s.nodes.add(b.sky);
			// (no ambient colour of its own: the sky's)
			if(fg.fogSky)s.fogColor=sk.fog&0xffffff;
			if(world&&!amb.own.contains("ambientcolor")){ int a=NoiseTexture.mixColour(sk.ambient,0xC8C8C8,0.5f); s.ambient=new float[]{ONode3D.lin(a>>16)*k,ONode3D.lin(a>>8)*k,ONode3D.lin(a)*k}; }
		}
		java.util.List<ONode3D> drawn=shownNodes();
		ONode3D.inheritShaders(drawn); // (a model's shader reaches the nodes in it that chose none)
		for(ONode3D n:drawn){
			if(n.kind==ONode3D.LIGHT){
				if(!n.isShown())continue;
				Render3DScene.Light l=new Render3DScene.Light();
				l.type=n.spotLight?Render3DScene.Light.SPOT:n.pointLight?Render3DScene.Light.POINT:Render3DScene.Light.DIRECTIONAL;
				l.innerCone=(float)Math.toRadians(n.innerCone); l.outerCone=(float)Math.toRadians(n.outerCone);
				int lc=Node3DTrack.lightColour(n);
				l.color=new float[]{ONode3D.lin(lc>>16),ONode3D.lin(lc>>8),ONode3D.lin(lc)};
				l.intensity=Node3DTrack.intensity(n); l.range=n.range; l.shadows=n.shadows; // (every kind casts: Shading3D's shadow views)
				l.position=n.worldPosition();
				l.direction=Math3D.rotate(n.worldRotation(),new float[]{0,0,-1});
				if(!sunName.isEmpty()&&n.name.equalsIgnoreCase(sunName)&&!n.pointLight){ // the sky's sun (sunLight3D)
					l.direction=new float[]{-sk.sunToward[0],-sk.sunToward[1],-sk.sunToward[2]};
					l.color=sk.sunColor.clone(); l.intensity=Node3DTrack.intensity(n)*sk.sunIntensity;
				}
				s.lights.add(l);
			}else if(n.kind==ONode3D.MODEL){
				if((n.spin!=0||n.flow!=null||n.movingShader())&&!isPlaying(n))playing(n); // (a spinning wheel or moving water read from the stack: frames are due)
				if(!n.pathFrom.isEmpty())Scene3DPresets.followShape(n); // (a road following a line shape that was changed)
				if(!n.recipe.isEmpty()&&n.parentNode()==null&&n.recipe.startsWith("building/shop"))Scene3DPresets.followBoards(n); // (its sign: a button)
				n.updateMaterial();
				Render3DScene.Node r=n.renderNode;
				n.toRender(r); r.world=n.world(); r.visible=n.isShown()&&!Follow3D.hidden(n,cam); r.id=n.id; // (a camera that follows too near it: not drawn, FOLLOW-CAMERA-3D-SPEC-ja.md §4.2)
				r.castsShadow=n.castsShadow;
				s.nodes.add(r);
			}else if(n.kind==ONode3D.EMITTER){
				Render3DScene.Particles ps=n.emitter.toRender(); // (its particles in the world now: PARTICLE-3D-SPEC-ja.md §6.1)
				if(ps!=null)s.particles.add(ps);
			}
		}
		b.boards.clear();
		if(world){
			float ppm=settings("pixelspermeter").pixelsPerMeter;
			for(OObject o:boards()){
				Part3DPlace q=o.place3d;
				q.prepareMaterial();
				Render3DScene.Node r=q.node;
				r.mesh=q.mesh(o.width,o.height,ppm); r.world=q.world(o,ppm,c.rotation); r.visible=true; r.id=-1;
				r.overrides=null; r.castsShadow=q.castsShadow;
				s.nodes.add(r);
				b.boards.put(r,o);
			}
		}
		if(sk!=null&&sk.sunToward!=null&&sunName.isEmpty()){
			// a sky with a sun and no light named to follow it: its sun lights the scene unless a directional light of the
			// author's does (3D-MODELER-SPEC-ja.md §3.1: rooms bring lamps, which must not put out the sun)
			boolean directional=false;
			for(Render3DScene.Light l:s.lights)if(l.type==Render3DScene.Light.DIRECTIONAL)directional=true;
			if(!directional){
				Render3DScene.Light l=new Render3DScene.Light();
				l.type=Render3DScene.Light.DIRECTIONAL;
				l.direction=new float[]{-sk.sunToward[0],-sk.sunToward[1],-sk.sunToward[2]};
				l.color=sk.sunColor.clone(); l.intensity=Math.max(0.05f,sk.sunIntensity);
				s.lights.add(l);
			}
		}
		if(world&&s.lights.isEmpty()){
			// a card's world with no light of its own: a sun from above, as a new scene has (3D-BASIC-SPEC-ja.md §4.1)
			Render3DScene.Light l=new Render3DScene.Light();
			l.type=Render3DScene.Light.DIRECTIONAL;
			l.direction=Math3D.rotate(Math3D.quatFromEuler(-50,30,0),new float[]{0,0,-1});
			if(sk!=null&&sk.sunToward!=null){ // under a sky with a sun: from there
				l.direction=new float[]{-sk.sunToward[0],-sk.sunToward[1],-sk.sunToward[2]};
				l.color=sk.sunColor.clone(); l.intensity=Math.max(0.05f,sk.sunIntensity);
			}
			s.lights.add(l);
		}
		return s;
	}

	private static Renderer3D renderer;
	private static boolean rendererTried;
	private static String rendererProblem;

	/**
	 * The renderer scenes draw with: the graphics card's; without one, the software renderer where there is no screen
	 * (tests, `hz`, MCP) or when asked for (-Dhz.render3d=software); else none (the part shows why: 3D-BASIC-SPEC-ja.md D8)
	 */
	static synchronized Renderer3D renderer(){
		if(!rendererTried){
			rendererTried=true;
			boolean hosted=Renderer3D.GpuState.STATE.host!=null;
			renderer=Renderer3D.openGpu();
			if(renderer==null&&hosted)renderer=Renderer3D.software(); // the browser player: drawn in Java then
			else if(renderer==null){
				rendererProblem=Renderer3D.gpuUnavailableReason();
				if(java.awt.GraphicsEnvironment.isHeadless()||!Host.get().hasCardWindow()||"software".equalsIgnoreCase(System.getProperty("hz.render3d")))
					renderer=Renderer3D.software();
			}
		}
		return renderer;
	}

	/** The scenes can be handed over to where the screen is composed by the graphics card (Renderer3D.composes: the browser
	 *  player's page with WebGPU); asks for the renderer the first time */
	static boolean canCompose(){
		Renderer3D r=renderer();
		return r!=null&&r.composes();
	}

	/** What a renderer's failure says in the part (its message; without one, what it was) */
	private static String problemOf(RuntimeException e){
		return e.getMessage()!=null?e.getMessage():e.toString();
	}

	/** Forgets the renderer chosen (tests: another one is asked for next) */
	static synchronized void forgetRenderer(){
		if(renderer!=null)renderer.close();
		renderer=null; rendererTried=false; rendererProblem=null;
	}

	/** Bumped when an asynchronous renderer's pictures came back: every scene's picture is taken again */
	static int frameGeneration;
	private int pictureGeneration=-1;

	/** Called each frame of the player's loop: true when an asynchronous renderer has new pictures (the card is drawn again) */
	static boolean asyncTick(){
		Renderer3D r;
		synchronized(Scene3DPart.class){ r=rendererTried?renderer:null; }
		if(r==null||!r.asynchronous()||!r.newFrames())return false;
		frameGeneration++;
		return true;
	}

	// ================================================================== made ahead (the player's quiet time)

	/** The cards' worlds made ahead and the revision they had then */
	private static final java.util.Map<Scene3DPart,Integer> PREPARED=new java.util.WeakHashMap<>();
	/**
	 * While the player is quiet: the 3D of one more card of the stack (its textures, meshes and sky, all kept in their
	 * caches) made before it is gone to, so going there does not stop for it (a preset island's noise textures and meshes
	 * took ~0.4 s in the browser, on the card switch or in the middle of a visual effect). True when one was made.
	 */
	static boolean prepareAhead(OStack st){
		if(st==null||st.cdCacheList==null||st.curCard==null)return false;
		for(OCard cd:new ArrayList<>(st.cdCacheList)){
			if(cd==null||cd==st.curCard||cd.stack!=st)continue;
			OShape w=cd.world3d;
			Scene3DPart p=w==null?null:w.scene3d;
			if(p==null)continue;
			Integer done;
			synchronized(PREPARED){ done=PREPARED.get(p); }
			if(done!=null&&done==p.revision)continue;
			synchronized(PREPARED){ PREPARED.put(p,p.revision); }
			try{ p.prepare(); }catch(RuntimeException e){ /* (made when it is shown, as before) */ }
			renderer(); // (the browser's WebGPU started now, not at the card's first picture)
			return true;
		}
		return false;
	}
	/** What scene() would make that is kept: the sky, each model's textures and mesh (nothing is drawn) */
	private void prepare(){
		ArrayList<ONode3D> own;
		synchronized(this){ own=new ArrayList<>(nodes); }
		Sky3D.Made sk=skyMade();
		if(sk!=null)skyMaterial(sk);
		for(ONode3D n:own){
			if(n.kind!=ONode3D.MODEL)continue;
			n.updateMaterial();
			n.restMesh();
		}
	}

	// ================================================================== animations playing (0.2)

	private static final java.util.Set<ONode3D> PLAYING=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

	/** The 3D clock stopped or goes on again (GameClock): the clips playing are told (their end messages) and drawn again */
	static void clockChanged(boolean stopped){
		Scene3DVideo.clockChanged(stopped); // (the boards' videos stand still with it)
		ONode3D[] list;
		synchronized(PLAYING){ list=PLAYING.toArray(new ONode3D[0]); }
		for(ONode3D n:list){ n.clockChanged(stopped); Scene3DPart p=n.part(); if(p!=null)p.changed(); }
	}

	static boolean isPlaying(ONode3D n){ synchronized(PLAYING){ return PLAYING.contains(n); } }

	/** A node started playing a clip: frames are due (the desktop's card frames are started) */
	static void playing(ONode3D n){
		synchronized(PLAYING){ PLAYING.add(n); }
		OStack st=n.stack();
		if(st!=null)UiHost.get().animationChanged(st);
	}

	/**
	 * The time (GameClock) the models' poses are taken at. A frame has one for all there is of it: the pointer's look for what is
	 * under it (hitNow) and then the picture with each of its views (holdPoses … letPosesGo). Each took the clock's own before, and
	 * every figure was posed again for each - twice a frame in the browser's player, most of its work in a wood full of people.
	 * The clock's now otherwise, and where no picture was drawn lately (a headless run).
	 */
	static synchronized long poseTime(){
		long now=GameClock.now();
		return posesHeld&&now-posesAt>=0&&now-posesAt<=POSES_KEPT?posesAt:now;
	}
	private static final long POSES_KEPT=50_000_000L;
	private static long posesAt,picturedAt;
	private static boolean posesHeld,pictured;
	/** The poses of the next frame are those of now, when they are not held already */
	private static synchronized void holdPoses(boolean drawing){
		long now=GameClock.now();
		if(posesHeld&&now-posesAt>=0&&now-posesAt<=POSES_KEPT)return;
		posesAt=now; posesHeld=drawing||pictured&&now-picturedAt>=0&&now-picturedAt<=POSES_KEPT;
	}
	/** The frame was drawn: the next one's poses are later ones (a recording makes its frames with scene(), each at its time) */
	static synchronized void letPosesGo(){ posesHeld=false; pictured=true; picturedAt=GameClock.now(); }

	/**
	 * Called at each frame (the desktop's card frames, the player's loop): the scenes whose models move are drawn again. True
	 * while any of them plays. (The pose itself comes from the clock when the scene is drawn or clicked, so a headless run
	 * sees the same pose for the same time.)
	 */
	static boolean animateTick(){
		if(GameClock.stopped())return false; // (the card edited: the clips stand still)
		ONode3D[] list;
		synchronized(PLAYING){ if(PLAYING.isEmpty())return false; list=PLAYING.toArray(new ONode3D[0]); }
		java.util.Set<Scene3DPart> parts=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		boolean any=false;
		for(ONode3D n:list){
			Scene3DPart p=n.part();
			boolean still=p!=null&&p.nodes.contains(n)&&(n.animationRunning()||n.spin!=0||n.flow!=null||n.movingShader());
			boolean video=Scene3DVideo.isOpen(n); // (a board's video: its part drawn again when its picture changed, below)
			if(p!=null&&(still||!video))parts.add(p); // (the last frame of one that just ended too)
			if(still||video)any=true;
			else synchronized(PLAYING){ PLAYING.remove(n); }
		}
		parts.addAll(Scene3DVideo.tick());
		for(Scene3DPart p:parts){ p.revision++; p.repaint(); }
		return any;
	}

	/** The picture the part draws now at its own size (on the thread the card is drawn on; the scene3D's imageData), or null */
	BufferedImage drawnPicture(){
		BufferedImage[] out=new BufferedImage[1];
		int w=Math.max(1,shape.width),h=Math.max(1,shape.height);
		Host.get().runOnEDT(()->{
			BufferedImage p=picture(w,h);
			if(p!=null){ BufferedImage c=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB); c.getGraphics().drawImage(p,0,0,null); out[0]=c; }
		});
		return out[0];
	}

	/** The scene drawn at width x height pixels (kept until it changes), or null when nothing can draw it */
	BufferedImage picture(int w,int h){
		if(w<=0||h<=0)return null;
		int key=revisionNow();
		if(picture!=null&&picture.getWidth()==w&&picture.getHeight()==h&&pictureRevision==key&&pictureGeneration==frameGeneration)return picture;
		Renderer3D r=renderer();
		if(r==null)return null;
		BufferedImage img=picture!=null&&picture.getWidth()==w&&picture.getHeight()==h?picture:new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
		int[] px=((DataBufferInt)img.getRaster().getDataBuffer()).getData();
		long started=System.nanoTime();
		Render3DScene drawn;
		holdPoses(true);
		try{
			java.util.List<ONode3D> views=views();
			if(views.size()==1&&(views.get(0)==null||views.get(0).viewRect==null))r.render(drawn=scene(),w,h,px);
			else{ drawViews(r,views,w,h,px); drawn=scene(); }
		}catch(RuntimeException e){
			rendererProblem=problemOf(e);
			return null;
		}finally{ letPosesGo(); }
		int perCardPixel=Math.max(1,(int)Math.round(w/(double)Math.max(1,shape.width)));
		if(Post3D.any(drawn.look))Post3D.apply(drawn.look,px,w,h,perCardPixel); // (bloom3D, paper3D: in card pixels, the same for every renderer)
		if(drawn.look.dither!=Dither3D.NONE){ // (two-colour dots in whole card pixels: the same for every renderer)
			Dither3D.apply(drawn.look,px,w,h,drawn.look.ditherSize*perCardPixel);
		}
		long tris=0;
		for(Render3DScene.Node n:drawn.nodes)if(n.visible&&n.mesh!=null)tris+=n.mesh.triangleCount();
		drawStats=tris+","+(long)w*h+","+millis(System.nanoTime()-started);
		picture=img; pictureRevision=key; pictureGeneration=frameGeneration;
		return img;
	}

	/**
	 * The part's views handed over to be drawn where the screen is composed by the graphics card (Renderer3D.post: the
	 * browser player's page, 3D-BASIC-SPEC-ja.md §9), placed at the canvas's scale: the views drawViews draws, in its order
	 * and its rectangles (the part's place on the card added), each a picture at the scale the card's own picture of the part
	 * has (HzShapes: at least a card pixel a pixel, at most 4), so it looks as drawn into the card. False when the renderer
	 * cannot (the card draws the picture then).
	 */
	boolean composeViews(double scale){
		Renderer3D r=renderer();
		if(r==null||!r.composes())return false;
		OStack st=stackOf();
		if(st!=null&&st.look3D.dither!=Dither3D.NONE&&!r.composesDither())return false; // (dithered in Java: the card draws the picture)
		// (bloom3D and paper3D are done in Java too; a browser VR session, which never draws the Java picture, shows it without them)
		if(st!=null&&Post3D.any(st.look3D)&&!r.composesDither())return false;
		long started=System.nanoTime();
		long tris=0,pixels=0;
		double ps=Math.max(1,Math.min(4,scale));
		holdPoses(true);
		try{
			java.util.List<ONode3D> views=views();
			built().views.keySet().retainAll(views);
			for(ONode3D cam:views){
				int[] rr=rectOf(cam);
				int x=(int)Math.round((shape.left+rr[0])*scale),y=(int)Math.round((shape.top+rr[1])*scale);
				int w=(int)Math.round((rr[2]-rr[0])*scale),h=(int)Math.round((rr[3]-rr[1])*scale);
				int pw=(int)Math.round((rr[2]-rr[0])*ps),ph=(int)Math.round((rr[3]-rr[1])*ps);
				if(w<=0||h<=0||pw<=0||ph<=0)continue;
				Render3DScene s=sceneFor(cam);
				if(!r.post(s,x,y,w,h,pw,ph))return false;
				pixels+=(long)pw*ph;
				if(cam==views.get(0))for(Render3DScene.Node n:s.nodes)if(n.visible&&n.mesh!=null)tris+=n.mesh.triangleCount();
			}
		}catch(RuntimeException e){
			rendererProblem=problemOf(e);
			return false;
		}finally{ letPosesGo(); }
		drawStats=tris+","+pixels+","+millis(System.nanoTime()-started);
		return true;
	}

	/**
	 * The last picture's work (drawStats, HyperZebra's own: 3D-BASIC-SPEC-ja.md): "triangles,pixels,milliseconds" (the triangles of the
	 * nodes shown, the picture's pixels, the time drawing it took here: the graphics card's work and reading it back, or the
	 * software renderer's). "0,0,0" until a picture is drawn.
	 */
	private volatile String drawStats="0,0,0";
	private static String millis(long nanos){ long hundredths=Math.round(nanos/1e4); return hundredths/100+"."+(hundredths%100<10?"0":"")+hundredths%100; }

	// ================================================================== cameras with a rect (§4.2, 0.5)

	/** The cameras that draw, in drawing order (lower layer first): the main one (null: the default view), then a card's
	 *  world's other shown cameras that have a rect */
	java.util.List<ONode3D> views(){
		ONode3D main=camera();
		java.util.List<ONode3D> out=new ArrayList<>();
		out.add(main);
		if(world)for(ONode3D n:shownNodes())if(n.kind==ONode3D.CAMERA&&n!=main&&n.viewRect!=null&&n.isShown())out.add(n);
		if(out.size()>1)out.sort(java.util.Comparator.comparingInt(c->c==null?0:c.layer));
		return out;
	}
	/** Where a view draws in the card (left, top, right, bottom) */
	int[] rectOf(ONode3D cam){
		if(cam!=null&&cam.viewRect!=null)return cam.viewRect.clone();
		return new int[]{0,0,shape.width,shape.height};
	}
	/** The scene as a view sees it: the main one, else a copy looking through that camera (its own: the browser keeps one picture a scene) */
	Render3DScene sceneFor(ONode3D cam){
		Render3DScene base=scene();
		if(cam==null||cam==camera())return base;
		Render3DScene v=built().views.computeIfAbsent(cam,k->new Render3DScene());
		v.background=base.background; v.ambient=base.ambient.clone(); v.fogColor=base.fogColor; v.fogNear=base.fogNear; v.fogFar=base.fogFar;
		v.antialias=base.antialias; v.look=base.look; v.time=base.time;
		v.lights.clear(); v.lights.addAll(base.lights);
		v.nodes.clear(); v.nodes.addAll(base.nodes);
		v.particles.clear(); v.particles.addAll(base.particles); v.particleEye=null;
		Render3DScene.Camera c=v.camera;
		c.position=cam.worldPosition(); c.rotation=cam.worldRotation();
		c.projection=cam.orthographic?Render3DScene.Camera.ORTHOGRAPHIC:Render3DScene.Camera.PERSPECTIVE;
		c.fieldOfView=cam.fieldOfView; c.near=cam.near; c.far=cam.far; c.height=cam.orthoHeight;
		CameraBlend3D.offset(cam,c); // (its viewOffset: §3.5)
		// the sky round this camera, not the main one
		Built bt=built();
		int si=v.nodes.indexOf(bt.sky);
		if(si>=0){
			Render3DScene.Node own=bt.viewSkies.computeIfAbsent(cam,x->new Render3DScene.Node());
			Sky3D.Made sk=skyMade();
			if(sk!=null){ placeSky(own,sk,c); v.nodes.set(si,own); } else v.nodes.remove(si);
		}
		return v;
	}
	/** The scene seen from another place (MCP screenshot views): the same nodes and lights, the sky round that camera */
	Render3DScene sceneFrom(float[] position,float[] rotation,float fieldOfView){
		Render3DScene base=scene();
		Render3DScene v=new Render3DScene();
		v.background=base.background; v.ambient=base.ambient.clone(); v.fogColor=base.fogColor; v.fogNear=base.fogNear; v.fogFar=base.fogFar;
		v.antialias=base.antialias; v.look=base.look; v.time=base.time;
		v.lights.addAll(base.lights);
		v.camera.position=position.clone(); v.camera.rotation=rotation.clone(); v.camera.fieldOfView=fieldOfView;
		v.camera.near=Math.max(0.01f,base.camera.near); v.camera.far=Math.max(base.camera.far,1000);
		for(Render3DScene.Node n:base.nodes){
			if(n.sky){ Sky3D.Made sk=skyMade(); if(sk!=null){ Render3DScene.Node s=new Render3DScene.Node(); placeSky(s,sk,v.camera); v.nodes.add(s); } }
			else v.nodes.add(n);
		}
		v.particles.addAll(base.particles);
		return v;
	}

	/** Each view drawn into its rect over the ones under it (the space outside every rect see-through) */
	private void drawViews(Renderer3D r,java.util.List<ONode3D> views,int w,int h,int[] px){
		built().views.keySet().retainAll(views);
		double sx=w/(double)Math.max(1,shape.width),sy=h/(double)Math.max(1,shape.height);
		boolean filled=false; // px holds this frame's pixels everywhere
		for(ONode3D cam:views){
			int[] rr=rectOf(cam);
			int x0=Math.max(0,(int)Math.round(rr[0]*sx)),y0=Math.max(0,(int)Math.round(rr[1]*sy));
			int x1=Math.min(w,(int)Math.round(rr[2]*sx)),y1=Math.min(h,(int)Math.round(rr[3]*sy));
			int bw=x1-x0,bh=y1-y0;
			if(bw<=0||bh<=0)continue;
			// (the rect's own size gives the view its shape; a part of it off the card is cut, not squeezed)
			int fullW=(int)Math.round((rr[2]-rr[0])*sx),fullH=(int)Math.round((rr[3]-rr[1])*sy);
			if(!filled&&x0==0&&y0==0&&bw==w&&bh==h&&fullW==w&&fullH==h){
				// the bottom view covers the whole picture (a full-card main camera under a map): drawn straight in, no copy
				r.render(sceneFor(cam),w,h,px);
				filled=true;
				continue;
			}
			if(!filled){ java.util.Arrays.fill(px,0,w*h,0); filled=true; }
			int[] buf=viewBuffer(bw*bh);
			if(fullW!=bw||fullH!=bh){
				int[] whole=new int[Math.max(1,fullW)*Math.max(1,fullH)];
				r.render(sceneFor(cam),Math.max(1,fullW),Math.max(1,fullH),whole);
				int ox=x0-(int)Math.round(rr[0]*sx),oy=y0-(int)Math.round(rr[1]*sy);
				for(int y=0;y<bh;y++)System.arraycopy(whole,(y+oy)*fullW+ox,buf,y*bw,bw);
			}else r.render(sceneFor(cam),bw,bh,buf);
			long bt=Prof3D.t();
			for(int y=0;y<bh;y++){
				int i=(y0+y)*w+x0,j=y*bw;
				for(int x=0;x<bw;x++,i++,j++){
					int src=buf[j],a=src>>>24;
					if(a==0)continue;
					if(a==255){ px[i]=src; continue; }
					px[i]=over(src,px[i]);
				}
			}
			Prof3D.add(Prof3D.VIEW_BLEND,bt);
		}
		if(!filled)java.util.Arrays.fill(px,0,w*h,0);
	}
	/** A view's pixels, kept between frames (a view's picture is copied out of it each frame) */
	private int[] viewPixels;
	private int[] viewBuffer(int n){
		if(viewPixels==null||viewPixels.length<n)viewPixels=new int[n];
		return viewPixels;
	}
	private static int over(int s,int d){
		int sa=s>>>24,da=d>>>24;
		if(da==255){ // (over an opaque pixel: the same sums as below with da 255)
			int k=255-sa;
			return 0xff000000|(((s>>16)&255)*sa+((d>>16)&255)*k)/255<<16|(((s>>8)&255)*sa+((d>>8)&255)*k)/255<<8|((s&255)*sa+(d&255)*k)/255;
		}
		int oa=sa+da*(255-sa)/255;
		if(oa==0)return 0;
		int r=(((s>>16)&255)*sa+((d>>16)&255)*da*(255-sa)/255)/oa,g=(((s>>8)&255)*sa+((d>>8)&255)*da*(255-sa)/255)/oa,b=((s&255)*sa+(d&255)*da*(255-sa)/255)/oa;
		return oa<<24|r<<16|g<<8|b;
	}
	/** The view a card point is in (the front one), or -1 when it is in none; at[0..1] the point in that view, at[2..3] its size */
	private ONode3D viewAt(double x,double y,double[] at,boolean[] found){
		java.util.List<ONode3D> views=views();
		for(int i=views.size()-1;i>=0;i--){
			ONode3D cam=views.get(i);
			int[] rr=rectOf(cam);
			if(x>=rr[0]&&y>=rr[1]&&x<rr[2]&&y<rr[3]){
				at[0]=x-rr[0]; at[1]=y-rr[1]; at[2]=rr[2]-rr[0]; at[3]=rr[3]-rr[1];
				found[0]=true;
				return cam;
			}
		}
		found[0]=false;
		return null;
	}

	/** Draws the part into g (shape coordinates: 0,0 to width,height); sharp at the drawing's scale */
	void paint(Graphics2D g){
		long pp=Prof3D.t();
		try{ paintNow(g); }finally{ Prof3D.add(Prof3D.PART_PAINT,pp); if(Prof3D.paintFrames)Prof3D.frame(); }
	}
	private void paintNow(Graphics2D g){
		if(world)UiHost.get().boards3DPictures(this);
		int w=shape.width,h=shape.height;
		double scale=Math.max(1,Math.min(3,Math.abs(g.getTransform().getScaleX())));
		int pw=(int)Math.round(w*scale),ph=(int)Math.round(h*scale);
		BufferedImage img=picture(pw,ph);
		if(img!=null){
			Graphics2D g2=(Graphics2D)g.create();
			g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			long pt=Prof3D.t();
			g2.drawImage(img,0,0,w,h,null);
			g2.dispose();
			Prof3D.add(Prof3D.PAINT,pt);
			return;
		}
		// nothing can draw 3D here: say why in the part's rectangle
		g.setColor(new Color(0x30,0x34,0x3c));
		g.fillRect(0,0,w,h);
		g.setColor(new Color(0xd8,0xdc,0xe4));
		g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));
		String text=rendererProblem!=null?rendererProblem:International.t("3D cannot be drawn here.");
		java.awt.FontMetrics fm=g.getFontMetrics();
		int y=Math.max(fm.getAscent()+4,h/2-fm.getHeight());
		for(String line:wrap(text,fm,w-16)){ g.drawString(line,8,y); y+=fm.getHeight(); }
	}
	private static java.util.List<String> wrap(String text,java.awt.FontMetrics fm,int width){
		java.util.List<String> lines=new ArrayList<>();
		StringBuilder line=new StringBuilder();
		for(String word:text.split(" ")){
			if(line.length()>0&&fm.stringWidth(line+" "+word)>width){ lines.add(line.toString()); line.setLength(0); }
			if(line.length()>0)line.append(' ');
			line.append(word);
		}
		if(line.length()>0)lines.add(line.toString());
		return lines;
	}

	// ================================================================== clicks (§5)

	/** The last click on a scene: its node, the world point and normal (null when the click hit no node) */
	static ONode3D clickNode;
	static float[] clickPoint,clickNormal;

	/** The node under a point of the part (shape coordinates), or null */
	/**
	 * A VR pointer's ray in the world (PlayerHost.RAY: a headset's controller, hand or gaze in the browser), or null when the
	 * mouse is the pointer. While it is there every click and pointer test of a scene goes along it, not through a card point.
	 */
	static volatile Pick3D.Ray pointerRay;
	/** What a VR pointer points at: the node (or a part put in the space) in the scene the headset shows, else that scene or the card */
	static OObject pointerTarget(OCard cd,int x,int y){
		Scene3DPart p=Scene3DPanorama.shownOrNull();
		if(p==null)return null;
		if(p.world)return Scene3DWorld.targetAt(cd,x,y);
		return pointTarget(p.shape,x,y);
	}

	/** The ray through a card point (a card's world: through the front camera whose rect has it; null when none has) */
	Pick3D.Ray rayAt(double x,double y){
		Pick3D.Ray vr=pointerRay;
		if(vr!=null)return vr;
		if(!world)return Pick3D.rayThrough(scene().camera,(float)x,(float)y,Math.max(1,shape.width),Math.max(1,shape.height));
		double[] at=new double[4]; boolean[] found={false};
		ONode3D cam=viewAt(x,y,at,found);
		if(!found[0])return null;
		return Pick3D.rayThrough(sceneFor(cam).camera,(float)at[0],(float)at[1],(int)Math.max(1,at[2]),(int)Math.max(1,at[3]));
	}

	/** The last hit test without a VR ray (the pointer asks again and again where it rests): its point, what it was made on,
	 *  what it found */
	private double hitX=Double.NaN,hitY;
	private int hitRevision;
	private Object hitCard;
	private Pick3D.Hit lastHit;

	Pick3D.Hit hit(double x,double y){
		if(pointerRay==null){
			int rev=revisionNow();
			OStack st=HZ.stack();
			Object card=st==null?null:st.curCard;
			synchronized(this){ if(x==hitX&&y==hitY&&rev==hitRevision&&card==hitCard)return lastHit; }
			Pick3D.Hit h=hitNow(x,y);
			synchronized(this){ hitX=x; hitY=y; hitRevision=rev; hitCard=card; lastHit=h; }
			return h;
		}
		return hitNow(x,y);
	}
	private Pick3D.Hit hitNow(double x,double y){
		holdPoses(false);
		Render3DScene s=scene();
		Pick3D.Ray ray=pointerRay; // (a VR pointer's, else through the point)
		if(ray==null&&world){
			// through the front camera whose rect the point is in (none: nothing is hit)
			double[] at=new double[4]; boolean[] found={false};
			ONode3D cam=viewAt(x,y,at,found);
			if(!found[0])return null;
			ray=Pick3D.rayThrough(sceneFor(cam).camera,(float)at[0],(float)at[1],(int)Math.max(1,at[2]),(int)Math.max(1,at[3]));
		}else if(ray==null)ray=Pick3D.rayThrough(s.camera,(float)x,(float)y,Math.max(1,shape.width),Math.max(1,shape.height));
		// (whether each render node is pickable, looked up once - the first node with it decides, as a search from the first
		// did: a search of every node for each one made a test of N nodes cost N²)
		java.util.IdentityHashMap<Render3DScene.Node,Boolean> pick=new java.util.IdentityHashMap<>();
		boolean any=false;
		for(ONode3D o:shownNodes())if(o.renderNode!=null&&pick.putIfAbsent(o.renderNode,o.pickable)==null&&!o.pickable)any=true;
		java.util.Map<Render3DScene.Node,OObject> boards=built().boards;
		return Pick3D.cast(s,ray,!any?null:n->boards.containsKey(n)||pick.getOrDefault(n,Boolean.TRUE));
	}
	ONode3D nodeOf(Pick3D.Hit h){
		if(h==null)return null;
		for(ONode3D o:shownNodes())if(o.renderNode==h.node)return o;
		return null;
	}

	/** The scene a click on this one is worked out in: a background's world is seen through the current card's */
	static Scene3DPart seenIn(Scene3DPart p){
		if(!p.world||!p.onBackground())return p;
		OStack st=((OBackground)p.shape.parent).stack;
		OCard cd=st==null?null:st.curCard;
		Scene3DPart w=cd==null||cd.bg!=p.shape.parent?null:Scene3DWorld.of(cd,true);
		return w==null?p:w;
	}
	/** What a world's click goes to when it hits no node: the card */
	private static OObject missed(Scene3DPart p){
		if(!p.world)return p.shape;
		OObject owner=p.shape.parent;
		if(owner instanceof OBackground bg){ OStack st=bg.stack; return st!=null&&st.curCard!=null?st.curCard:bg; }
		return owner;
	}

	/**
	 * What a click at a card point goes to when it falls on this scene part: the node under it (remembered for clickNode3D,
	 * clickPoint3D and clickNormal3D), else the scene itself
	 */
	static OObject clickTarget(OShape scene,int cardX,int cardY){
		Scene3DPart p=scene.scene3d;
		if(p==null)return scene;
		p=seenIn(p);
		Pick3D.Hit h=p.hit(cardX-p.shape.left+0.5,cardY-p.shape.top+0.5);
		ONode3D n=p.nodeOf(h);
		clickNode=n;
		clickPoint=h==null?null:new float[]{h.x,h.y,h.z};
		clickNormal=h==null?null:new float[]{h.nx,h.ny,h.nz};
		if(n==null&&p.world&&p.boardOf(h)!=null)return p.boardOf(h); // a part put in the space (§4.6)
		return n!=null&&(p.clickNodes||p.world)?n:missed(p); // (clickNodes false: the scene gets them, as an image showing a picture would)
	}

	/** A click went to target (a part or node HeadlessPointer.partAt found): remembers what it hit when that is a scene */
	static void noteClick(OObject target,int cardX,int cardY){
		OShape scene=target instanceof ONode3D n?n.scene():target instanceof OShape s&&s.scene3d!=null?s:null;
		if(scene!=null)clickTarget(scene,cardX,cardY);
	}

	/** The node under a card point (no click remembered): for mouseEnter / mouseLeave */
	static OObject pointTarget(OShape scene,int cardX,int cardY){
		Scene3DPart p=scene.scene3d;
		if(p==null)return scene;
		p=seenIn(p);
		Pick3D.Hit h=p.hit(cardX-p.shape.left+0.5,cardY-p.shape.top+0.5);
		ONode3D n=p.nodeOf(h);
		if(n==null&&p.world&&p.boardOf(h)!=null)return p.boardOf(h);
		return n!=null&&(p.clickNodes||p.world)?n:missed(p); // (clickNodes false: the scene gets them, as an image showing a picture would)
	}

	// ================================================================== the scene's properties (§4.1)

	String property(String p){
		switch(p){
			case "camera": ONode3D c=camera(); return c==null?"":c.name;
			case "ambientcolor": return ONode3D.colourText(ambientColor);
			case "ambientintensity": return ONode3D.num(ambientIntensity);
			case "backgroundcolor": return ONode3D.colourText(backgroundColor);
			case "transparent": return Boolean.toString(transparent);
			case "fog": return fogFar>fogNear?(fogSky?"sky":ONode3D.colourText(fogColor))+","+ONode3D.num(fogNear)+","+ONode3D.num(fogFar):"";
			case "antialias": return Integer.toString(antialias);
			case "sky3d": return sky3d;
			case "sunlight3d": return sunLight3D;
			case "steprate": return ONode3D.num(stepRate);
			case "gravity": return ONode3D.nums(gravity);
			case "clicknodes": return Boolean.toString(clickNodes);
			case "renderer":{ Renderer3D r=renderer(); return r==null?"none":r.name(); } // what draws the scenes here (read only)
			case "drawstats": return drawStats; // the last picture's triangles, pixels and milliseconds (read only)
			case "nodes":{
				StringBuilder b=new StringBuilder();
				for(ONode3D n:nodes){ if(b.length()>0)b.append('\n'); b.append(n.getShortShortName()); }
				return b.toString();
			}
		}
		return null;
	}

	boolean setProperty(String p,String value) throws xTalkException {
		String v=value.trim();
		switch(p){
			case "camera":
				if(!v.isEmpty()&&find(ONode3D.CAMERA,v,false)==null)throw new xTalkException("No such camera: {0}",v);
				cameraName=v; changed(); return true;
			case "ambientcolor": ambientColor=ONode3D.colour(p,v); changed(); return true;
			case "ambientintensity": ambientIntensity=Math.max(0,ONode3D.number(p,v)); changed(); return true;
			case "backgroundcolor": backgroundColor=ONode3D.colour(p,v); changed(); return true;
			case "transparent": transparent=ONode3D.bool(p,v); changed(); return true;
			case "fog":{
				if(v.isEmpty()||v.equalsIgnoreCase("none")){ fogNear=fogFar=0; fogSky=false; changed(); return true; }
				if(v.regionMatches(true,0,"sky",0,3)){ // the sky's colour: sky,near,far
					float[] f=ONode3D.numbers(p,v.substring(3).replaceFirst("^\\s*,",""),2);
					fogSky=true; fogNear=f[0]; fogFar=f[1]; changed(); return true;
				}
				fogSky=false;
				float[] f=ONode3D.numbers(p,v,5);
				fogColor=0xff000000|Math.max(0,Math.min(255,Math.round(f[0])))<<16|Math.max(0,Math.min(255,Math.round(f[1])))<<8|Math.max(0,Math.min(255,Math.round(f[2])));
				fogNear=f[3]; fogFar=f[4]; changed(); return true;
			}
			case "clicknodes": clickNodes=ONode3D.bool(p,v); changed(); return true;
			case "sky3d": sky3d=skyValue(v); changed(); return true;
			case "sunlight3d": sunLight3D=v; changed(); return true;
			case "gravity": gravity=ONode3D.numbers(p,v,3); changed(); return true;
			case "steprate":{ float r=ONode3D.number(p,v); if(r<0||r>1000)throw new xTalkException("stepRate must be 0 to 1000"); stepRate=r; changed(); return true; }
			case "antialias":{ int a=Math.round(ONode3D.number(p,v)); if(a<1||a>4)throw new xTalkException("antialias must be 1 to 4"); antialias=a; changed(); return true; }
			case "renderer": throw new xTalkException("renderer cannot be set");
		}
		return false;
	}

	// ================================================================== saving (inside the shape's element)

	void writeXML(XmlOut w) throws XmlException {
		w.writeStartElement("scene3d");
		w.writeAttribute("camera",cameraName);
		w.writeAttribute("ambient",String.format("#%08X",ambientColor));
		w.writeAttribute("ambientIntensity",ONode3D.num(ambientIntensity));
		w.writeAttribute("background",String.format("#%08X",backgroundColor));
		if(transparent)w.writeAttribute("transparent","true");
		if(fogFar>fogNear){ w.writeAttribute("fog",String.format("#%08X",fogColor)); w.writeAttribute("fogNear",ONode3D.num(fogNear)); w.writeAttribute("fogFar",ONode3D.num(fogFar)); if(fogSky)w.writeAttribute("fogSky","true"); }
		w.writeAttribute("antialias",Integer.toString(antialias));
		if(stepRate!=60)w.writeAttribute("stepRate",ONode3D.num(stepRate));
		if(gravity[0]!=0||gravity[1]!=-9.81f||gravity[2]!=0)w.writeAttribute("gravity",ONode3D.nums(gravity));
		if(!clickNodes)w.writeAttribute("clickNodes","false");
		if(!sky3d.isEmpty())w.writeAttribute("sky3d",sky3d);
		if(!sunLight3D.isEmpty())w.writeAttribute("sunLight3D",sunLight3D);
		if(world&&!own.isEmpty())w.writeAttribute("own",String.join(",",own));
		if(world&&pixelsPerMeter!=100)w.writeAttribute("pixelsPerMeter",ONode3D.num(pixelsPerMeter));
		int top=lastNodeId; for(ONode3D n:nodes)top=Math.max(top,n.id);
		if(top>0)w.writeAttribute("lastNodeId",Integer.toString(top));
		for(ONode3D n:nodes)if(!n.spawned)n.writeXML(w); // (spawned ones are not kept)
		w.writeEndElement();
	}

	/** The part as its saved XML (an undo step keeps it: AuthoringUndo), and back, a new part of that shape */
	static String xmlOf(Scene3DPart p){
		try{
			java.io.StringWriter text=new java.io.StringWriter();
			XmlOut w=Platform.get().xmlOut(text);
			p.writeXML(w);
			w.close();
			return text.toString();
		}catch(Exception e){ throw new IllegalStateException(e); }
	}
	static Scene3DPart fromXml(String xml,OShape shape,boolean world){
		try{
			XmlIn r=Platform.get().xmlIn(new java.io.StringReader(xml));
			try{
				while(r.hasNext())if(r.next()==XmlIn.START_ELEMENT&&r.getLocalName().equals("scene3d")){
					Scene3DPart p=readXML(r,shape);
					p.world=world;
					return p;
				}
			}finally{ r.close(); }
		}catch(Exception e){ throw new IllegalStateException(e); }
		throw new IllegalStateException("no scene3d");
	}

	static Scene3DPart readXML(XmlIn r,OShape shape){
		Scene3DPart p=new Scene3DPart(shape);
		p.cameraName=attr(r,"camera","");
		p.ambientColor=argb(attr(r,"ambient","#FFFFFFFF"),0xffffffff);
		p.ambientIntensity=decimal(attr(r,"ambientIntensity","0.25"),0.25f);
		p.backgroundColor=argb(attr(r,"background","#FF1E2229"),0xff1e2229);
		p.transparent="true".equals(r.getAttributeValue(null,"transparent"));
		p.fogColor=argb(attr(r,"fog","#FFFFFFFF"),0xffffffff);
		p.fogNear=decimal(attr(r,"fogNear","0"),0); p.fogFar=decimal(attr(r,"fogFar","0"),0);
		p.fogSky="true".equals(r.getAttributeValue(null,"fogSky"));
		p.antialias=Math.max(1,Math.min(4,(int)decimal(attr(r,"antialias","2"),2)));
		p.stepRate=Math.max(0,Math.min(1000,decimal(attr(r,"stepRate","60"),60)));
		{ float[] g=ONode3D.numbers(attr(r,"gravity","")); if(g!=null&&g.length==3)p.gravity=g; }
		p.clickNodes=!"false".equals(r.getAttributeValue(null,"clickNodes"));
		{ String sk=attr(r,"sky3d",""); p.sky3d=sk.equals("none")||sk.startsWith("image "+Scene3DAssets.FOLDER)&&!sk.contains("..")?sk:Sky3D.recipe(sk,null)!=null?Sky3D.recipe(sk,null).canonical():""; }
		p.sunLight3D=attr(r,"sunLight3D","");
		p.lastNodeId=Math.max(0,(int)decimal(attr(r,"lastNodeId","0"),0));
		for(String o:attr(r,"own","").split(","))if(!o.isBlank())p.own.add(o.trim());
		float ppm=decimal(attr(r,"pixelsPerMeter","100"),100); p.pixelsPerMeter=ppm>0?ppm:100;
		try{
			while(r.hasNext()){
				int e=r.next();
				if(e==XmlIn.START_ELEMENT&&r.getLocalName().equals("node3d"))p.nodes.add(ONode3D.readXML(r,shape));
				else if(e==XmlIn.END_ELEMENT&&r.getLocalName().equals("scene3d"))break;
			}
		}catch(Exception ignored){}
		return p;
	}
	private static String attr(XmlIn r,String key,String fallback){ String v=r.getAttributeValue(null,key); return v==null?fallback:v; }
	private static float decimal(String s,float fallback){ try{ float f=Float.parseFloat(s); return Float.isFinite(f)?f:fallback; }catch(Exception e){ return fallback; } }
	private static int argb(String s,int fallback){ Color c=OShape.color(s); return c==null?fallback:c.getRGB(); }
}
