import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The shape presets (3D-MODELER-SPEC-ja.md §3–§4): what a recipe (Recipe3D) of a model makes. A preset makes one mesh, or
 * a model with named parts (a room's floor, walls, doors…): {@link Made}. The parts are their own model3D nodes under the
 * model (M6); each keeps its part's key, and its mesh is made again from the model's recipe, so only the model's recipe is
 * saved. Every preset is HyperZebra's own code (M4), the same from the same recipe (M2).
 * <p>
 * Shapes ("shape/…") are centred on their bounds like the primitives; rooms and grounds stand on y = 0 with their middle at
 * the origin. Sizes are whole sizes in metres. North is -Z (glTF's forward), east +X.
 */
final class Presets3D {
	private Presets3D(){}

	static final String BACKGROUND="background",MAIN="main",DECOR="decor";

	/** What the list of presets shows of one */
	static final class Info {
		final String id,layer,category,look;
		final Recipe3D.Kind kind;
		/** the material preset (MaterialPresets3D) the made model starts with ("" none: white) */
		final String material;
		private final Maker maker;
		Info(String id,String layer,String look,String material,Maker maker,Recipe3D.Param... params){ this(id,1,layer,look,material,maker,params); }
		/** a preset at its newest version (M3): the maker still makes the older ones (Recipe3D.version), so a saved recipe
		 *  keeps the shape it was saved with */
		Info(String id,int version,String layer,String look,String material,Maker maker,Recipe3D.Param... params){
			this.id=id; this.layer=layer; this.category=id.substring(0,id.indexOf('/')); this.look=look; this.material=material; this.maker=maker;
			this.kind=new Recipe3D.Kind(id,version,params);
		}
	}
	interface Maker { Made make(Recipe3D r); }

	/** A part of a made model: its own node under the model (or under another part) */
	static final class Part {
		/** stays the same when the recipe changes; the node keeps it (partKey) */
		final String key;
		/** its name in English (the node is named by the user's language: International) and a number after it, or 0 */
		final String name; final int number;
		/** the key of the part it is under, or null: under the model */
		final String under;
		final float[] position; final float[] rotation;
		final Render3DScene.Mesh mesh;
		final String material;
		/** a door: turns about its own Y by `open` (0 to 1: up to 95°) */
		final boolean hinge;
		/** a hinge's axis and how far it turns when wide open: a door about Y by -95°, a chest's lid about X by -100° */
		float[] hingeAxis={0,1,0}; float hingeAngle=-95;
		/** the turn about the hinge when it is open as much as `open` (0 to 1) */
		float[] hingeTurn(float open){ return Math3D.quatAxisAngle(hingeAxis[0],hingeAxis[1],hingeAxis[2],hingeAngle*open); }
		/** a light, not a model (mesh null): a point light of this strength (its colour: material's text as r,g,b) */
		float light;
		/** the material presets of the mesh's other slots: slot 2 (index 1) first */
		final List<String> slotLooks=new ArrayList<>();
		/** a board (width, height in metres): not a node but a button put in the 3D space (space3D world), so its text can be
		 *  changed and it can be clicked like a button (a shop's sign); null: none */
		float[] board;
		/** a wheel or a propeller: the axis it spins about ('x', 'y' or 'z'; 0: none) when the node's spin is set */
		char spinAxis;
		Part(String key,String name,int number,String under,float[] position,float[] rotation,Render3DScene.Mesh mesh,String material,boolean hinge){
			this.key=key; this.name=name; this.number=number; this.under=under; this.position=position; this.rotation=rotation; this.mesh=mesh; this.material=material; this.hinge=hinge;
		}
	}

	/** What a recipe makes */
	static final class Made {
		/** the model's own mesh (null: it is only its parts') */
		final Render3DScene.Mesh mesh;
		/** the material presets of the mesh's other slots (slot 2 first; slot 1 is the preset's own material) */
		final List<String> slotLooks=new ArrayList<>();
		final List<Part> parts=new ArrayList<>();
		/** a texture the preset makes for the model (a terrain's colours by height), or null: texture "preset" */
		int[] texture; int textureSize;
		/** a dungeon's rooms: each one's middle on the floor (rooms3D), or null */
		List<float[]> rooms;
		/** a ground's heights: (res+1)² points over size × size metres, the middle at 0,0 (height3D), or null */
		float[] heights; int res; float size;
		/** a figure's skeleton, skin, morph targets and motions (Figure3D), or null */
		GltfAnimation rig;
		/** a figure's bone names (node i+1 of rig), its morph targets' names (expressions), the hand poses it knows */
		List<String> bones,morphs,handPoses;
		/** the figure's skeleton as it was made (bone names and places) */
		Figure3D.Rig skeleton;
		/** where a held thing goes at a bone (a hand's grip), in the bone's space; by bone name */
		Map<String,float[]> sockets;
		/** the speed (m/s) a clip moves the figure at when played at speed 1 (a walk's steps), by clip name */
		Map<String,Float> paces;
		/** the look of the model's own material when the recipe chooses it (a figure's skin colour), or null */
		String ownLook;
		/** drawn with flat faces (a figure's lowpoly style) */
		boolean flat;
		Made(Render3DScene.Mesh mesh){ this.mesh=mesh; }
		Part part(String key){ for(Part p:parts)if(p.key.equals(key))return p; return null; }
		/** a point light under a part (or the model), the colour sRGB */
		void light(String key,String under,float[] at,float strength,int rgb){
			Part p=new Part(key,"Light",0,under,at,new float[3],null,(rgb>>16&255)+","+(rgb>>8&255)+","+(rgb&255),false);
			p.light=strength;
			parts.add(p);
		}
		/** a ground's height at x,z in the model (bilinear between the points), NaN off it */
		float heightAt(float x,float z){
			if(heights==null)return Float.NaN;
			float fx=(x/size+0.5f)*res,fz=(z/size+0.5f)*res;
			if(fx<0||fz<0||fx>res||fz>res)return Float.NaN;
			int ix=Math.min(res-1,(int)fx),iz=Math.min(res-1,(int)fz);
			float tx=fx-ix,tz=fz-iz;
			int w=res+1;
			float a=heights[iz*w+ix],b=heights[iz*w+ix+1],c=heights[(iz+1)*w+ix],d=heights[(iz+1)*w+ix+1];
			return (a+(b-a)*tx)*(1-tz)+(c+(d-c)*tx)*tz;
		}
	}

	private static final Map<String,Info> PRESETS=new LinkedHashMap<>();
	private static void add(Info i){ PRESETS.put(i.id,i); }
	private static Recipe3D.Param n(String name,float min,float max,float def){ return Recipe3D.Param.number(name,min,max,def,"m"); }
	private static Recipe3D.Param k(String name,float min,float max,float def){ return Recipe3D.Param.number(name,min,max,def,""); }
	private static Recipe3D.Param i(String name,int min,int max,int def){ return Recipe3D.Param.integer(name,min,max,def); }

	static final String[] FLOORS={"wood","tiles","carpet","stone","concrete","grass"};
	static final String[] WALLS={"plaster","brick","wood","concrete","stone","wallpaper"};
	static final String[] WALL_SIDES={"none","north","south","east","west"};

	static {
		// ---- background: rooms and the ground (§3.2, §3.3)
		add(new Info("room/box",BACKGROUND,"A room: floor, four walls and a ceiling, seen from inside","",Presets3D::room,
			n("width",1,50,5),n("depth",1,50,5),n("height",1.5f,20,2.6f),n("wall",0.02f,1,0.15f),Recipe3D.Param.flag("ceiling",true),
			Recipe3D.Param.flag("outside",false),Recipe3D.Param.choice("floor",FLOORS),Recipe3D.Param.choice("walls",WALLS),Recipe3D.Param.flag("lamp",true)));
		add(new Info("room/openings",BACKGROUND,"A room with a door that opens and windows","",Presets3D::room,
			n("width",1,50,5),n("depth",1,50,5),n("height",1.5f,20,2.6f),n("wall",0.02f,1,0.15f),Recipe3D.Param.flag("ceiling",true),
			Recipe3D.Param.flag("outside",false),Recipe3D.Param.choice("floor",FLOORS),Recipe3D.Param.choice("walls",WALLS),
			Recipe3D.Param.choice("door","south","north","east","west","none"),n("doorwidth",0.5f,3,0.9f),n("doorheight",1,4,2.05f),
			Recipe3D.Param.choice("windowwall","north","south","east","west","none"),i("windows",0,8,2),n("windowwidth",0.3f,4,1.2f),n("windowheight",0.3f,4,1.2f),n("sill",0,3,0.9f),
			Recipe3D.Param.flag("lamp",true)));
		add(new Info("room/corridor",BACKGROUND,"A corridor: straight, a corner (L), a T or a crossing","",Presets3D::corridor,
			Recipe3D.Param.choice("shape","straight","l","t","cross"),n("length",2,100,10),n("width",0.8f,10,2),n("height",1.5f,10,2.6f),
			n("wall",0.02f,1,0.15f),Recipe3D.Param.flag("ceiling",true),Recipe3D.Param.flag("ends",false),Recipe3D.Param.choice("floor",FLOORS),Recipe3D.Param.choice("walls",WALLS)));
		add(new Info("room/stage",BACKGROUND,"A stage: a floor with a curved back wall (a cyclorama)","",Presets3D::stage,
			Recipe3D.Param.choice("shape","square","round"),n("width",1,50,8),n("depth",1,50,6),n("height",0,2,0.3f),
			Recipe3D.Param.flag("backdrop",true),n("backheight",1,20,4),Recipe3D.Param.choice("floor",FLOORS)));
		add(new Info("ground/plane",BACKGROUND,"Flat ground","ground/grass",Presets3D::ground,
			n("width",1,1000,40),n("depth",1,1000,40),Recipe3D.Param.choice("look","grass","dirt","sand","asphalt","tiles","cobblestone","snow","grid"),n("tile",0.1f,50,2)));
		add(new Info("ground/terrain",BACKGROUND,"Hills from noise; flat where something is to stand","",Presets3D::terrain,
			n("size",4,2000,60),i("resolution",8,256,96),n("height",0,200,6),k("hills",1,32,3),i("octaves",1,8,5),k("roughness",0.2f,0.8f,0.5f),
			n("flatx",-1000,1000,0),n("flatz",-1000,1000,0),n("flatradius",0,1000,8),Recipe3D.Param.flag("colours",true),n("waterlevel",-200,200,-100)));
		add(new Info("ground/island",BACKGROUND,"An island: hills that go down into the sea at the edges","",Presets3D::terrain,
			n("size",4,2000,80),i("resolution",8,256,96),n("height",0,200,10),k("hills",1,32,3),i("octaves",1,8,5),k("roughness",0.2f,0.8f,0.5f),
			n("flatx",-1000,1000,0),n("flatz",-1000,1000,0),n("flatradius",0,1000,6),Recipe3D.Param.flag("colours",true),n("waterlevel",-200,200,0)));
		add(new Info("ground/water",BACKGROUND,"A water surface","water",Presets3D::water,n("width",1,2000,60),n("depth",1,2000,60),n("tile",0.1f,50,4)));

		// ---- main: shapes (§4.1)
		add(new Info("shape/box",MAIN,"A box","",r->one(Primitives3D.box(r.number("width")/2,r.number("height")/2,r.number("depth")/2)),n("width",0.01f,100,1),n("height",0.01f,100,1),n("depth",0.01f,100,1)));
		add(new Info("shape/sphere",MAIN,"A ball","",r->one(Primitives3D.sphere(r.number("radius"),r.integer("segments"),Math.max(2,r.integer("segments")/2))),n("radius",0.01f,100,0.5f),i("segments",3,256,32)));
		add(new Info("shape/cylinder",MAIN,"A cylinder","",r->one(Primitives3D.cylinder(r.number("radius"),r.number("height")/2,r.integer("segments"))),n("radius",0.01f,100,0.5f),n("height",0.01f,100,1),i("segments",3,256,32)));
		add(new Info("shape/capsule",MAIN,"A capsule","",r->one(Primitives3D.capsule(r.number("radius"),Math.max(0,r.number("height")/2-r.number("radius")),r.integer("segments"),8)),n("radius",0.01f,100,0.25f),n("height",0.02f,100,1),i("segments",3,256,24)));
		add(new Info("shape/plane",MAIN,"A flat square facing up","",r->one(Primitives3D.plane(r.number("width")/2,r.number("depth")/2,1,1)),n("width",0.01f,1000,1),n("depth",0.01f,1000,1)));
		add(new Info("shape/cone",MAIN,"A cone, or a cut cone with a top radius","",r->one(Shapes3D.cone(r.number("radius"),r.number("topradius"),r.number("height"),r.integer("segments"))),n("radius",0.01f,100,0.5f),n("topradius",0,100,0),n("height",0.01f,100,1),i("segments",3,256,32)));
		add(new Info("shape/torus",MAIN,"A ring (doughnut)","",r->one(Shapes3D.torus(r.number("radius"),r.number("thickness"),r.integer("segments"),r.integer("sides"))),n("radius",0.01f,100,0.4f),n("thickness",0.005f,50,0.2f),i("segments",3,256,48),i("sides",3,128,16)));
		add(new Info("shape/roundbox",MAIN,"A box with rounded edges","",r->one(Shapes3D.roundedBox(r.number("width"),r.number("height"),r.number("depth"),r.number("corner"),r.integer("segments"))),n("width",0.01f,100,1),n("height",0.01f,100,1),n("depth",0.01f,100,1),n("corner",0,50,0.1f),i("segments",1,16,4)));
		add(new Info("shape/wedge",MAIN,"A ramp, high at the back","",r->one(Shapes3D.wedge(r.number("width"),r.number("height"),r.number("depth"))),n("width",0.01f,100,1),n("height",0.01f,100,0.5f),n("depth",0.01f,100,1)));
		add(new Info("shape/stairs",MAIN,"Stairs going up toward the back","",r->one(Shapes3D.stairs(r.number("width"),r.number("height"),r.number("depth"),r.integer("steps"))),n("width",0.1f,100,1),n("height",0.05f,100,1.5f),n("depth",0.1f,100,2.5f),i("steps",1,64,8)));
		add(new Info("shape/arch",MAIN,"An arch over an opening","",r->one(Shapes3D.arch(r.number("width"),r.number("height"),r.number("thickness"),r.number("depth"),r.integer("segments"))),n("width",0.1f,100,2),n("height",0.1f,100,3),n("thickness",0.01f,50,0.3f),n("depth",0.01f,100,0.5f),i("segments",4,128,24)));
		add(new Info("shape/prism",MAIN,"A prism with flat sides","",r->one(Shapes3D.prism(r.number("radius"),r.number("height"),r.integer("sides"))),n("radius",0.01f,100,0.5f),n("height",0.01f,100,1),i("sides",3,64,6)));
		add(new Info("shape/hemisphere",MAIN,"Half a ball (a dome)","",r->one(Shapes3D.hemisphere(r.number("radius"),r.integer("segments"))),n("radius",0.01f,100,0.5f),i("segments",4,256,32)));
		add(new Info("shape/geosphere",MAIN,"A ball of near-equal triangles","",r->one(Shapes3D.geosphere(r.number("radius"),r.integer("detail"))),n("radius",0.01f,100,0.5f),i("detail",0,5,2)));
		add(new Info("shape/star",MAIN,"A thick star","plastic/yellow",r->one(Shapes3D.star(r.integer("points"),r.number("radius"),r.number("inner"),r.number("thickness"))),i("points",3,32,5),n("radius",0.01f,100,0.5f),n("inner",0.005f,100,0.22f),n("thickness",0.005f,50,0.12f)));
		add(new Info("shape/gem",MAIN,"A cut gem","glass",r->one(Shapes3D.gem(r.number("radius"),r.number("height"),r.integer("facets"))),n("radius",0.01f,100,0.3f),n("height",0.01f,100,0.4f),i("facets",3,64,8)));
		add(new Info("shape/tube",MAIN,"A pipe","metal/iron",r->one(Shapes3D.tube(r.number("radius"),r.number("wall"),r.number("height"),r.integer("segments"))),n("radius",0.01f,100,0.25f),n("wall",0.001f,50,0.03f),n("height",0.01f,100,1),i("segments",3,256,32)));
	}

	static {
		// version 2 (§4.2, §4.3, §6): decoration, buildings, vehicles, roads
		Decor3D.register();
		Build3D.register();
		Town3D.register();
		Human3D.register();
		Animals3D.register();
		Author3D.register();
	}
	/** Adds a preset (Decor3D and the other makers register theirs) */
	static void register(Info i){ PRESETS.put(i.id,i); }

	static List<Info> list(){ return new ArrayList<>(PRESETS.values()); }
	static Info info(String id){ return id==null?null:PRESETS.get(id.toLowerCase(java.util.Locale.ROOT)); }
	static Recipe3D.Kind kind(String id){ Info i=info(id); return i==null?null:i.kind; }
	static Recipe3D recipe(String text,List<String> problems){ return Recipe3D.parse(text,Presets3D::kind,problems); }

	private static final Map<String,Made> CACHE=java.util.Collections.synchronizedMap(new LinkedHashMap<String,Made>(16,0.75f,true){
		@Override protected boolean removeEldestEntry(Map.Entry<String,Made> e){ return size()>64; }
	});
	/** What a recipe makes (made once while it is used; the meshes are shared, so a node takes copies: Presets3D.copy) */
	static Made made(Recipe3D r){
		String key=r.canonical();
		Made m=CACHE.get(key);
		if(m==null){ m=PRESETS.get(r.kind.id).maker.make(r); CACHE.put(key,m); }
		return m;
	}
	/** A mesh of a node's own that shares a made mesh's arrays (its material slot is the node's) */
	static Render3DScene.Mesh copy(Render3DScene.Mesh m){
		return m==null?null:new Render3DScene.Mesh(m.positions,m.normals,m.uvs,m.indices,m.triangleSlots);
	}

	private static Made one(Render3DScene.Mesh m){ return new Made(m); }

	// ================================================================== rooms

	private static String floorLook(String f){
		switch(f){
			case "tiles": return "interior/tiles";
			case "carpet": return "interior/carpet";
			case "stone": return "stone/cobblestone";
			case "concrete": return "stone/concrete";
			case "grass": return "ground/grass";
			default: return "wood/planks";
		}
	}
	private static String wallLook(String w){
		switch(w){
			case "brick": return "stone/brick";
			case "wood": return "wood/panels";
			case "concrete": return "stone/concrete";
			case "stone": return "stone/rock";
			case "wallpaper": return "interior/wallpaper";
			default: return "interior/plaster";
		}
	}

	/** An opening in a wall: x from the wall's middle, y from the floor, its width and height */
	private record Hole(float x,float y,float w,float h){}

	/**
	 * A wall of length × height standing on y = 0 along X, its inside face at +Z (toward the room) at z = +thickness/2, with
	 * holes; the outside face too when `outside`. Its texture runs in metres along the wall.
	 */
	static Render3DScene.Mesh wall(float length,float height,float thickness,List<Hole> holes,boolean outside,float uvMetres){
		MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=uvMetres;
		float hz=thickness/2,hx=length/2;
		// break the face where holes start and end; cells outside every hole are wall
		java.util.TreeSet<Float> xs=new java.util.TreeSet<>(List.of(-hx,hx)),ys=new java.util.TreeSet<>(List.of(0f,height));
		for(Hole h:holes){
			float x0=Math.max(-hx,h.x-h.w/2),x1=Math.min(hx,h.x+h.w/2),y0=Math.max(0,h.y),y1=Math.min(height,h.y+h.h);
			xs.add(x0); xs.add(x1); ys.add(y0); ys.add(y1);
		}
		Float[] X=xs.toArray(new Float[0]),Y=ys.toArray(new Float[0]);
		for(int side=0;side<(outside?2:1);side++){
			float z=side==0?hz:-hz,fz=side==0?1:-1;
			for(int i=0;i+1<X.length;i++)for(int j=0;j+1<Y.length;j++){
				float cx=(X[i]+X[i+1])/2,cy=(Y[j]+Y[j+1])/2;
				if(inHole(holes,cx,cy))continue;
				float ax=(X[i+1]-X[i])/2,by=(Y[j+1]-Y[j])/2;
				if(ax<=0||by<=0)continue;
				b.rect(cx,cy,z,ax,0,0,0,by,0,0,0,fz,(side==0?X[i]:-X[i+1])+hx,height-Y[j+1]);
			}
		}
		// the sides of each hole, across the wall
		for(Hole h:holes){
			float x0=Math.max(-hx,h.x-h.w/2),x1=Math.min(hx,h.x+h.w/2),y0=Math.max(0,h.y),y1=Math.min(height,h.y+h.h);
			float my=(y0+y1)/2,mx=(x0+x1)/2;
			b.rect(x0,my,0,0,0,hz,0,(y1-y0)/2,0,1,0,0,0,0);
			b.rect(x1,my,0,0,0,-hz,0,(y1-y0)/2,0,-1,0,0,0,0);
			if(y1<height)b.rect(mx,y1,0,(x1-x0)/2,0,0,0,0,hz,0,-1,0,0,0);
			if(y0>0)b.rect(mx,y0,0,(x1-x0)/2,0,0,0,0,-hz,0,1,0,0,0);
		}
		b.rect(0,height,0,hx,0,0,0,0,-hz,0,1,0,0,0); // its top
		if(outside){ b.rect(-hx,height/2,0,0,0,-hz,0,height/2,0,-1,0,0,0,0); b.rect(hx,height/2,0,0,0,hz,0,height/2,0,1,0,0,0,0); }
		return b.mesh();
	}
	/** A wall with holes given as x,y,width,height each (Build3D's buildings) */
	static Render3DScene.Mesh wallMesh(float length,float height,float thickness,List<float[]> holes,boolean outside,float uvMetres){
		List<Hole> h=new ArrayList<>();
		for(float[] o:holes)h.add(new Hole(o[0],o[1],o[2],o[3]));
		return wall(length,height,thickness,h,outside,uvMetres);
	}
	private static boolean inHole(List<Hole> holes,float x,float y){
		for(Hole h:holes)if(x>h.x-h.w/2&&x<h.x+h.w/2&&y>h.y&&y<h.y+h.h)return true;
		return false;
	}

	/** The four walls' places: name, the length along it, centre x, z and turn about Y (its inside face toward the room) */
	private static float[][] wallPlaces(float w,float d,float t,boolean outside){
		float ext=outside?2*t:0;
		return new float[][]{
			{w+ext,0,-d/2-t/2,0},   // north
			{w+ext,0,d/2+t/2,180},  // south
			{d,w/2+t/2,0,-90},      // east
			{d,-w/2-t/2,0,90}};     // west
	}
	private static final String[] WALL_KEYS={"north","south","east","west"};
	private static final String[] WALL_NAMES={"North Wall","South Wall","East Wall","West Wall"};

	private static Made room(Recipe3D r){
		float w=r.number("width"),d=r.number("depth"),h=r.number("height"),t=r.number("wall");
		boolean outside=r.flag("outside"),openings=r.kind.id.equals("room/openings");
		Made m=new Made(null);
		String floor=floorLook(r.text("floor")),walls=wallLook(r.text("walls"));
		float ext=outside?2*t:0;
		MeshBuilder3D fb=new MeshBuilder3D(); fb.uvMetres=2;
		fb.box(0,-0.05f,0,(w+ext)/2,0.05f,(d+ext)/2,outside?0:~4);
		m.parts.add(new Part("floor","Floor",0,null,new float[]{0,0,0},new float[]{0,0,0},fb.mesh(),floor,false));
		if(r.flag("ceiling")){
			MeshBuilder3D cb=new MeshBuilder3D(); cb.uvMetres=2;
			cb.rect(0,0,0,(w+ext)/2,0,0,0,0,(d+ext)/2,0,-1,0,0,0);
			if(outside)cb.rect(0,t,0,(w+ext)/2,0,0,0,0,-(d+ext)/2,0,1,0,0,0);
			m.parts.add(new Part("ceiling","Ceiling",0,null,new float[]{0,h,0},new float[]{0,0,0},cb.mesh(),"interior/plaster",false));
		}
		if(r.flag("lamp")){
			// a lamp in the middle of the ceiling, with its light just under it (bright enough for the corners)
			MeshBuilder3D lb=new MeshBuilder3D();
			lb.add(Shapes3D.hemisphere(0.18f,24),Math3D.trs(new float[]{0,-0.045f,0},Math3D.quatFromEuler(180,0,0),new float[]{1,1,1}));
			m.parts.add(new Part("lamp","Lamp",0,null,new float[]{0,h,0},new float[]{0,0,0},lb.mesh(),"glow/warm",false));
			float reach=(float)Math.sqrt(w*w/4+d*d/4+h*h);
			m.light("lamp-light","lamp",new float[]{0,-0.25f,0},Math.max(3,reach*reach*0.55f),0xFFE6C8);
		}
		float[][] places=wallPlaces(w,d,t,outside);
		String doorWall=openings?r.text("door"):"none",windowWall=openings?r.text("windowwall"):"none";
		for(int k=0;k<4;k++){
			float[] pl=places[k];
			List<Hole> holes=new ArrayList<>();
			float len=pl[0];
			float inner=k<2?w:d; // the room's own length of this wall (its holes stay inside it)
			if(WALL_KEYS[k].equals(doorWall)){
				float dw=Math.min(r.number("doorwidth"),inner-0.2f),dh=Math.min(r.number("doorheight"),h-0.05f);
				// a door and a window on one wall: the door at the side
				float dx=WALL_KEYS[k].equals(windowWall)&&r.integer("windows")>0?-(inner/2-dw/2-0.3f):0;
				holes.add(new Hole(dx,0,dw,dh));
				door(m,WALL_KEYS[k],pl,dx,dw,dh,t);
			}
			if(WALL_KEYS[k].equals(windowWall)){
				int count=r.integer("windows");
				float ww=r.number("windowwidth"),wh=r.number("windowheight"),sill=r.number("sill");
				wh=Math.max(0.1f,Math.min(wh,h-sill-0.1f));
				float from=-inner/2,to=inner/2;
				if(!holes.isEmpty()){ Hole dh=holes.get(0); from=dh.x+dh.w/2+0.2f; }
				float span=to-from;
				ww=Math.min(ww,count>0?span/count-0.2f:ww);
				if(ww>0.1f)for(int i=0;i<count;i++){
					float x=from+span*(i+0.5f)/count;
					holes.add(new Hole(x,sill,ww,wh));
					window(m,WALL_KEYS[k],i+1,pl,x,sill,ww,wh,t);
				}
			}
			m.parts.add(new Part("wall-"+WALL_KEYS[k],WALL_NAMES[k],0,null,new float[]{pl[1],0,pl[2]},new float[]{0,pl[3],0},
				wall(len,h,t,holes,outside,1.5f),walls,false));
		}
		return m;
	}
	/** A door in a wall: its frame (round the opening) and its leaf, turning on hinges at its left (seen from inside) */
	private static void door(Made m,String wallKey,float[] pl,float x,float w,float h,float t){
		float trim=0.06f,depth=t+0.05f;
		MeshBuilder3D fb=new MeshBuilder3D();
		fb.box(-w/2-trim/2,h/2,0,trim/2,h/2,depth/2);
		fb.box(w/2+trim/2,h/2,0,trim/2,h/2,depth/2);
		fb.box(0,h+trim/2,0,w/2+trim,trim/2,depth/2);
		float[] at=onWall(pl,x,0);
		String frame="door-"+wallKey;
		m.parts.add(new Part(frame,"Door Frame",0,null,at,new float[]{0,pl[3],0},fb.mesh(),"wood/dark",false));
		MeshBuilder3D lb=new MeshBuilder3D();
		float lt=0.04f;
		lb.box(w/2,h/2,0,w/2-0.005f,h/2-0.005f,lt/2);
		Render3DScene.Mesh leaf=lb.mesh();
		m.parts.add(new Part(frame+"-leaf","Door",0,frame,new float[]{-w/2,0,0},new float[]{0,0,0},leaf,"wood/light",true));
		m.parts.add(new Part(frame+"-knob","Door Knob",0,frame+"-leaf",new float[]{w-0.08f,1.0f,lt/2+0.03f},new float[]{0,0,0},Primitives3D.sphere(0.03f,16,8),"metal/brass",false));
	}
	/** A window: its frame and the glass in it */
	private static void window(Made m,String wallKey,int number,float[] pl,float x,float sill,float w,float h,float t){
		float trim=0.05f,depth=t+0.05f;
		MeshBuilder3D fb=new MeshBuilder3D();
		fb.box(-w/2+trim/2,sill+h/2,0,trim/2,h/2,depth/2);
		fb.box(w/2-trim/2,sill+h/2,0,trim/2,h/2,depth/2);
		fb.box(0,sill+trim/2,0,w/2,trim/2,depth/2);
		fb.box(0,sill+h-trim/2,0,w/2,trim/2,depth/2);
		fb.box(0,sill+h/2,0,trim/4,h/2-trim,depth/4); // the bar down the middle
		String key="window-"+wallKey+"-"+number;
		m.parts.add(new Part(key,"Window",number,null,onWall(pl,x,0),new float[]{0,pl[3],0},fb.mesh(),"plastic/white",false));
		MeshBuilder3D gb=new MeshBuilder3D();
		gb.box(0,sill+h/2,0,w/2-trim,h/2-trim,0.004f);
		m.parts.add(new Part(key+"-glass","Glass",number,key,new float[]{0,0,0},new float[]{0,0,0},gb.mesh(),"glass",false));
	}
	/** A point on a wall's middle line (x along it) in the room */
	private static float[] onWall(float[] pl,float x,float y){
		double a=Math.toRadians(pl[3]);
		return new float[]{pl[1]+(float)(x*Math.cos(a)),y,pl[2]-(float)(x*Math.sin(a))};
	}

	private static Made corridor(Recipe3D r){
		String shape=r.text("shape");
		float len=r.number("length"),w=r.number("width"),h=r.number("height"),t=r.number("wall");
		boolean ends=r.flag("ends");
		// arms from the middle square: north, south, east, west
		boolean[] arm=switch(shape){ case "l"->new boolean[]{true,false,true,false}; case "t"->new boolean[]{false,true,true,true}; case "cross"->new boolean[]{true,true,true,true}; default->new boolean[]{true,true,false,false}; };
		float armLen=Math.max(0.1f,len/2-w/2);
		Made m=new Made(null);
		MeshBuilder3D fb=new MeshBuilder3D(); fb.uvMetres=2;
		MeshBuilder3D cb=new MeshBuilder3D(); cb.uvMetres=2;
		fb.box(0,-0.05f,0,w/2,0.05f,w/2,~4); cb.rect(0,h,0,w/2,0,0,0,0,w/2,0,-1,0,0,0);
		float[][] dirs={{0,-1},{0,1},{1,0},{-1,0}}; // north -Z, south +Z, east +X, west -X
		List<float[]> walls=new ArrayList<>(); // length, x, z, turn
		for(int a=0;a<4;a++){
			float dx=dirs[a][0],dz=dirs[a][1];
			if(arm[a]){
				float cx=dx*(w/2+armLen/2),cz=dz*(w/2+armLen/2);
				float hx=dx!=0?armLen/2:w/2,hz=dz!=0?armLen/2:w/2;
				fb.box(cx,-0.05f,cz,hx,0.05f,hz,~4); cb.rect(cx,h,cz,hx,0,0,0,0,hz,0,-1,0,0,0);
				// its two side walls
				for(int s=-1;s<=1;s+=2){
					float sx=dz!=0?s*(w/2+t/2):cx,sz=dx!=0?s*(w/2+t/2):cz;
					float turn=dz!=0?(s<0?90:-90):(s<0?0:180);
					walls.add(new float[]{armLen,sx,sz,turn});
				}
				if(ends){
					float ex=dx*(w/2+armLen+t/2),ez=dz*(w/2+armLen+t/2);
					walls.add(new float[]{w,ex,ez,dx>0?-90:dx<0?90:dz<0?0:180});
				}
			}else{
				// no arm: a wall across that side of the middle square
				walls.add(new float[]{w,dx*(w/2+t/2),dz*(w/2+t/2),dx>0?-90:dx<0?90:dz<0?0:180});
			}
		}
		m.parts.add(new Part("floor","Floor",0,null,new float[]{0,0,0},new float[]{0,0,0},fb.mesh(),floorLook(r.text("floor")),false));
		if(r.flag("ceiling"))m.parts.add(new Part("ceiling","Ceiling",0,null,new float[]{0,0,0},new float[]{0,0,0},cb.mesh(),"interior/plaster",false));
		String look=wallLook(r.text("walls"));
		for(int k=0;k<walls.size();k++){
			float[] wl=walls.get(k);
			m.parts.add(new Part("wall-"+(k+1),"Wall",k+1,null,new float[]{wl[1],0,wl[2]},new float[]{0,wl[3],0},wall(wl[0],h,t,List.of(),false,1.5f),look,false));
		}
		return m;
	}

	private static Made stage(Recipe3D r){
		float w=r.number("width"),d=r.number("depth"),h=r.number("height");
		boolean round=r.is("shape","round");
		Made m=new Made(null);
		Render3DScene.Mesh floor;
		if(round){
			MeshBuilder3D b=new MeshBuilder3D();
			b.add(Primitives3D.cylinder(1,0.5f,64),Math3D.trs(new float[]{0,h/2,0},Math3D.quatIdentity(),new float[]{w/2,Math.max(0.001f,h),d/2}));
			floor=b.mesh();
		}else{
			MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=2;
			b.box(0,h/2,0,w/2,Math.max(0.0005f,h/2),d/2);
			floor=b.mesh();
		}
		m.parts.add(new Part("floor","Stage",0,null,new float[]{0,0,0},new float[]{0,0,0},floor,floorLook(r.text("floor")),false));
		if(r.flag("backdrop")){
			// a back wall that bends down into the floor: no edge to be seen behind what stands on the stage
			float bh=r.number("backheight"),rad=Math.min(1.5f,bh/2);
			MeshBuilder3D b=new MeshBuilder3D();
			int seg=12;
			java.util.List<float[]> prof=new ArrayList<>(); // y, z along the profile from the floor's front of the curve up the back
			for(int i=0;i<=seg;i++){ double a=Math.PI/2*i/seg; prof.add(new float[]{rad-(float)Math.cos(a)*rad,-d/2+rad-(float)Math.sin(a)*rad}); }
			prof.add(new float[]{bh,-d/2});
			float hx=w/2;
			int[][] idx=new int[prof.size()][2];
			for(int i=0;i<prof.size();i++){
				float[] p=prof.get(i);
				float v=1-(float)i/(prof.size()-1);
				idx[i][0]=b.vertex(-hx,h+p[0],p[1],0,0,1,0,v); idx[i][1]=b.vertex(hx,h+p[0],p[1],0,0,1,1,v);
			}
			for(int i=0;i+1<prof.size();i++){
				float[] p=prof.get(i),q=prof.get(i+1);
				float dy=q[0]-p[0],dz=q[1]-p[1];
				// facing the stage: up and toward +Z
				b.quad(idx[i][0],idx[i][1],idx[i+1][1],idx[i+1][0],0,-dz,dy);
			}
			m.parts.add(new Part("backdrop","Backdrop",0,null,new float[]{0,0,0},new float[]{0,0,0},b.meshSmoothed(),"interior/plaster",false));
		}
		return m;
	}

	// ================================================================== the ground

	private static String groundLook(String look){
		switch(look){
			case "dirt": return "ground/dirt";
			case "sand": return "ground/sand";
			case "asphalt": return "ground/asphalt";
			case "tiles": return "interior/tiles";
			case "cobblestone": return "stone/cobblestone";
			case "snow": return "ground/snow";
			case "grid": return "ground/grid";
			default: return "ground/grass";
		}
	}
	/** The material a ground preset's look stands for (a ground/plane's own: its look parameter) */
	static String materialFor(Recipe3D r){
		if(r.kind.id.equals("ground/plane"))return groundLook(r.text("look"));
		Recipe3D.Param colour=r.kind.param("color");
		if(colour!=null&&colour.kind==Recipe3D.CHOICE&&r.kind.id.startsWith("vehicle/"))return "paint/"+r.text("color"); // (a vehicle's paint)
		Info i=info(r.kind.id);
		if(i!=null&&i.material.isEmpty()){ String own=made(r).ownLook; if(own!=null)return own; } // (a figure's skin, a dog's fur)
		return i==null?"":i.material;
	}

	private static Made ground(Recipe3D r){
		float w=r.number("width"),d=r.number("depth"),tile=r.number("tile");
		return one(Primitives3D.plane(w/2,d/2,w/tile,d/tile));
	}
	private static Made water(Recipe3D r){
		float w=r.number("width"),d=r.number("depth"),tile=r.number("tile");
		return one(Primitives3D.plane(w/2,d/2,w/tile,d/tile));
	}

	private static Made terrain(Recipe3D r){
		boolean island=r.kind.id.equals("ground/island");
		float size=r.number("size"),height=r.number("height"),rough=r.number("roughness");
		int res=r.integer("resolution"),hills=Math.max(1,Math.round(r.number("hills"))),oct=r.integer("octaves");
		float fx=r.number("flatx"),fz=r.number("flatz"),fr=r.number("flatradius");
		long seed=r.seed;
		int w=res+1;
		float[] hs=new float[w*w];
		// the flat place's height: the hills' there, so it is not a pit or a mesa
		float flatH=sample(seed,(fx/size+0.5f),(fz/size+0.5f),hills,oct,rough)*height;
		for(int j=0;j<w;j++)for(int i=0;i<w;i++){
			float u=(float)i/res,v=(float)j/res;
			float x=(u-0.5f)*size,z=(v-0.5f)*size;
			float hgt=sample(seed,u,v,hills,oct,rough)*height;
			if(island){
				float dx=u-0.5f,dz=v-0.5f,dist=(float)Math.sqrt(dx*dx+dz*dz)*2; // 0 in the middle, 1 at the edge's middle
				float fall=1-smoothstep(0.45f,0.95f,dist);
				hgt=hgt*0.7f*fall+height*0.45f*fall-height*0.25f*(1-fall);
			}
			if(fr>0){
				float dd=(float)Math.sqrt((x-fx)*(x-fx)+(z-fz)*(z-fz));
				float k=1-smoothstep(fr,fr*1.6f+1,dd);
				float target=island?Math.max(flatH,height*0.3f):flatH;
				hgt+=(target-hgt)*k;
			}
			hs[j*w+i]=hgt;
		}
		MeshBuilder3D b=new MeshBuilder3D();
		for(int j=0;j<w;j++)for(int i=0;i<w;i++){
			float x=((float)i/res-0.5f)*size,z=((float)j/res-0.5f)*size;
			float l=hs[j*w+Math.max(0,i-1)],rr=hs[j*w+Math.min(res,i+1)],u=hs[Math.max(0,j-1)*w+i],dn=hs[Math.min(res,j+1)*w+i];
			float step=size/res;
			float nx=(l-rr)/(2*step),nz=(u-dn)/(2*step),len=(float)Math.sqrt(nx*nx+1+nz*nz);
			b.vertex(x,hs[j*w+i],z,nx/len,1/len,nz/len,(float)i/res,(float)j/res);
		}
		for(int j=0;j<res;j++)for(int i=0;i<res;i++){
			int a=j*w+i;
			b.quad(a,a+w,a+w+1,a+1,0,1,0);
		}
		Made m=new Made(b.mesh());
		m.heights=hs; m.res=res; m.size=size;
		if(r.flag("colours")){
			int ts=512;
			int[] px=new int[ts*ts];
			float water=r.number("waterlevel");
			float lo=Float.MAX_VALUE,hi=-Float.MAX_VALUE; for(float hv:hs){ lo=Math.min(lo,hv); hi=Math.max(hi,hv); }
			for(int y=0;y<ts;y++)for(int x=0;x<ts;x++){
				float u=(x+0.5f)/ts,v=(y+0.5f)/ts;
				float hv=m.heightAt((u-0.5f)*size,(v-0.5f)*size);
				float step=size/res;
				float slope=Math.abs(m.heightAt((u-0.5f)*size+step,(v-0.5f)*size)-hv)/step+Math.abs(m.heightAt((u-0.5f)*size,(v-0.5f)*size+step)-hv)/step;
				float n=NoiseTexture.fbm(seed+77,u,v,32,3,0.5f);
				float t=(hv-lo)/Math.max(1e-3f,hi-lo)+(n-0.5f)*0.08f;
				int c;
				if(hv<water+0.3f*height/10+0.2f)c=NoiseTexture.mixColour(0xD8C89A,0xC2A66B,n);          // sand by the water
				else if(slope>1.1f)c=NoiseTexture.mixColour(0x8C8780,0x5F5A55,n);                       // rock on steep sides
				else if(t>0.85f&&height>15)c=NoiseTexture.mixColour(0xF4F6F8,0xD8DEE6,n);               // snow on the tops
				else c=NoiseTexture.mixColour(0x5E9A36,0x34661E,n*0.8f+t*0.4f);                          // grass
				px[y*ts+x]=c;
			}
			m.texture=px; m.textureSize=ts;
		}
		return m;
	}
	private static float sample(long seed,float u,float v,int hills,int oct,float rough){
		float sum=0,amp=1,total=0;
		for(int o=0;o<oct;o++){ sum+=NoiseTexture.gradient(seed+o*131,u,v,hills<<o)*amp; total+=amp; amp*=rough; }
		return sum/total+0.5f;
	}
	private static float smoothstep(float a,float b,float x){ float t=Math.max(0,Math.min(1,(x-a)/Math.max(1e-6f,b-a))); return t*t*(3-2*t); }
}
