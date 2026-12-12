import java.util.ArrayList;
import java.util.List;

/**
 * The particles of an emitter3D node (PARTICLE-3D-SPEC-ja.md §3-§5): how it sends them out (its settings, the 2D emitter's
 * names with x,y,z in metres, y up) and the particles it has now. The particles are not objects: one float array, moved by
 * {@link Emitters3D} at 60 steps a second of the game clock, their random numbers from the emitter's seed (its node id unless
 * set), started again each time its scene is shown, so a replay, {@code hz movie} and the browser give the same particles.
 * <p>
 * Where they come out (its emitShape) and the way they go (direction, spread) turn and scale with the node; in space world a
 * particle stays where it came out (the node moving does not move it), in space local it moves with the node.
 */
final class Emitter3D {
	final ONode3D node;
	Emitter3D(ONode3D node){ this.node=node; }

	// ================================================================== settings (§3.2)

	double emitRate=20,duration;
	boolean deleteWhenDone;
	/** point, sphere (a = r), shell (a = r), box (a,b,c = w,h,d), disc (a = r), ring (a = r), line (a..f), cone (a = angle, b = r) */
	String shape="point";
	double[] shapeArgs=new double[6];
	double lifeMin=0.6,lifeMax=1.2,speedMin=0.5,speedMax=1;
	/** the way they go in the node (unit); outward: away from where they came out */
	double[] direction={0,1,0};
	boolean outward;
	/** the cone round the direction, degrees (180: every way) */
	double spread=20;
	double[] gravity={0,0,0};
	/** gravity the scene's (its physics gravity) */
	boolean sceneGravity;
	double drag;
	/** the wind (m/s) the particles come to at the drag's rate; null: none */
	double[] wind;
	/** turbulence: a smooth noise's push (m/s²) and how fine it is (its waves a metre) */
	double turbStrength,turbScale=1;
	double sizeStart=0.1,sizeEnd=0.02;
	int colorStart=0xFFFFFF,colorEnd=0xFFFFFF;
	double opacityStart=100,opacityEnd;
	double spinMin,spinMax;
	/** a shape of the atlas (circle …), or a texture (Scene3DTextures' values: assets/3d/<hash>.png, checker …, noise …) */
	String particle="circle";
	/** its picture's cells (a flipbook): columns, rows, frames a second (0: once through in a particle's life) */
	int frameCols=1,frameRows=1;
	double frameRate;
	/** each particle starts at a random cell */
	boolean frameRandom;
	/** camera, velocity, flat or up */
	String facing="camera";
	/** lit by the ambient and directional lights */
	boolean lit;
	double stretch=0.05;
	String blend="normal";
	/** world (a particle stays where it came out) or local (they move with the node) */
	String space="world";
	int maxParticles=4000,seed;
	double nearFadeFrom=0.15,nearFadeTo=0.4;
	double prewarm;
	/** what the particles meet (§5.3, stage 3): none, ground (a level: collideY) or physics (the scene's static bodies); only a
	 *  world-space emitter's (a local one's particles move with it: they meet nothing) */
	String collide="none";
	double collideY;
	/** how much of its speed into the surface a particle keeps, bounced back (0..1); its life left times collideLife at its
	 *  first hit (0: it goes there) */
	double collideBounce=0.3,collideLife=1;
	/** the emitter (its name, in this one's group first, then the scene) that sends subMin..subMax particles out where each
	 *  particle first hits ("": none) */
	String subEmitter="";
	int subMin=1,subMax=1;
	boolean emitting=true;
	String preset="";

	// ================================================================== the particles (a playing state: not kept)

	/** floats a particle: x, y, z, vx, vy, vz (world, or the node's own space when local), age, life, turn, spin, and spares */
	static final int STRIDE=14;
	/**
	 * The player's "tone down flashy effects" (PARTICLE-3D-SPEC-ja.md §7.3; StackSettings, the web player's Controls): half as
	 * many particles come out, and the added (glowing) ones are half as bright. A setting of the one watching, not the stack's.
	 */
	static volatile boolean calm;
	float[] parts=new float[0];
	int count;
	double owed,elapsed;
	/** seconds since its visit began (the turbulence's noise moves with it) */
	double clock;
	ParticleCore.Random random;
	boolean started,finished,emittedAny,toldDone;
	/** bumped by each step that moved anything (the picture's key) */
	int steps;
	/** where particles first hit in the last step (world x,y,z each), for its subEmitter (at most MAX_SPLASHES a step) */
	final List<double[]> splashes=new ArrayList<>();
	static final int MAX_SPLASHES=64;

	/** A setting not saved yet changes while kept ones are read (no drawing, no stack change) */
	boolean quiet;
	List<String[]> keptAttrs;

	void changed(){ if(!quiet)node.changed(); }

	// ================================================================== presets (§3.4)

	static final String[] SETTINGS={"emitRate","duration","deleteWhenDone","emitShape","lifetime","speed","direction","spread","gravity","drag",
		"wind","turbulence","size","color","opacity","spin","particle","particleFrames","particleFrameRandom","facing","stretch","blend","lit",
		"space","maxParticles","nearFade","prewarm","collide","collideBounce","collideLife","subEmitter","subEmitCount"};
	static final java.util.Map<String,String[]> PRESETS=new java.util.LinkedHashMap<>();
	/** Presets made of several emitters (§3.5): the named one's emitter emits nothing, the ones inside it do */
	static final java.util.Map<String,String[][]> GROUPS=new java.util.LinkedHashMap<>();
	static{
		PRESETS.put("fire",new String[]{"emitRate","60","emitShape","disc 0.12","lifetime","0.4,0.9","speed","0.4,0.9","spread","15",
			"gravity","0,0.6,0","size","0.35,0.08","color","255,210,90,230,40,0","opacity","90,0","blend","add"});
		PRESETS.put("smoke",new String[]{"emitRate","18","emitShape","sphere 0.1","lifetime","1.5,2.5","speed","0.2,0.5","spread","20",
			"gravity","0.05,0.15,0","drag","0.3","size","0.3,1.2","color","120,120,120,170,170,170","opacity","45,0","spin","-20,20","particle","puff"});
		PRESETS.put("explosion",new String[]{"emitRate","4000","duration","0.06","deleteWhenDone","true","emitShape","sphere 0.1","lifetime","0.3,0.8",
			"speed","2,7","direction","outward","spread","20","drag","0.85","size","0.4,0.08","color","255,240,160,230,60,0","opacity","100,0","blend","add"});
		PRESETS.put("sparkle",new String[]{"emitRate","14","emitShape","sphere 0.4","lifetime","0.4,0.9","speed","0.05,0.2","spread","180",
			"size","0.12,0","color","255,255,200","opacity","100,0","spin","90,180","particle","star","blend","add"});
		PRESETS.put("rain",new String[]{"emitRate","300","emitShape","box 20,0.2,20","lifetime","1.2,1.4","speed","9,11","direction","0,-1,0",
			"spread","2","size","0.04,0.04","color","160,190,255","opacity","70,50","particle","spark","facing","velocity","stretch","0.6"});
		PRESETS.put("snow",new String[]{"emitRate","120","emitShape","box 20,0.2,20","lifetime","8,10","speed","0.6,1.2","direction","0,-1,0",
			"spread","25","size","0.06,0.05","color","255,255,255","opacity","90,70"});
		PRESETS.put("dust",new String[]{"emitRate","25","emitShape","disc 0.2","lifetime","0.5,0.9","speed","0.2,0.6","spread","70",
			"gravity","0,-1.5,0","drag","0.5","size","0.08,0.2","color","190,170,140","opacity","60,0","particle","puff"});
		PRESETS.put("confetti",new String[]{"emitRate","3000","duration","0.1","deleteWhenDone","true","lifetime","2,3","speed","3,6",
			"spread","35","gravity","0,-4,0","drag","0.6","size","0.08,0.08","color","255,80,120,80,170,255","opacity","100,100",
			"spin","-360,360","particle","square"});
		PRESETS.put("trail",new String[]{"emitRate","50","lifetime","0.3,0.5","speed","0,0.1","spread","180","size","0.15,0",
			"color","120,200,255,60,90,255","opacity","70,0","blend","add"});
		PRESETS.put("bubbles",new String[]{"emitRate","6","emitShape","box 0.4,0.02,0.4","lifetime","2,3.5","speed","0.2,0.4","spread","10",
			"size","0.04,0.12","color","200,235,255","opacity","70,20","particle","ring"});
		PRESETS.put("magic",new String[]{"emitRate","40","emitShape","sphere 0.15","lifetime","0.6,1.2","speed","0.15,0.4","spread","180",
			"gravity","0,0.3,0","size","0.1,0.02","color","220,140,255,90,200,255","opacity","100,0","spin","-180,180","particle","star","blend","add"});
		PRESETS.put("hit",new String[]{"emitRate","3000","duration","0.04","deleteWhenDone","true","lifetime","0.15,0.35","speed","2,4",
			"spread","180","drag","0.9","size","0.08,0.02","color","255,255,255,255,200,60","opacity","100,0","particle","spark",
			"facing","velocity","stretch","0.08","blend","add"});
		// 3D's own (§3.4)
		PRESETS.put("fountain",new String[]{"emitRate","150","emitShape","disc 0.05","lifetime","1.2,1.6","speed","4,5","spread","8",
			"gravity","0,-9.81,0","size","0.06,0.03","color","200,225,255","opacity","80,30"});
		PRESETS.put("waterfall",new String[]{"emitRate","250","emitShape","line -1,0,0,1,0,0","direction","0,0,1","lifetime","1.5,2",
			"speed","0.5,0.8","spread","5","gravity","0,-9.81,0","size","0.12,0.3","color","220,235,255","opacity","60,0","particle","puff","prewarm","2"});
		PRESETS.put("campfire",new String[]{"emitRate","0"}); // (its particles are its three children's: GROUPS)
		PRESETS.put("fireflies",new String[]{"emitRate","3","emitShape","box 4,1.5,4","lifetime","4,7","speed","0,0.1","spread","180","drag","0.5",
			"turbulence","0.8,0.7","size","0.05,0.05","color","220,255,120","opacity","90,0","blend","add","prewarm","5"});
		PRESETS.put("jet",new String[]{"emitRate","200","emitShape","disc 0.05","direction","0,-1,0","lifetime","0.15,0.3","speed","6,8","spread","4",
			"size","0.15,0.35","color","255,240,200,80,120,255","opacity","90,0","blend","add","space","local"});
		PRESETS.put("portal",new String[]{"emitRate","0"}); // (its rings and sparks: GROUPS)
		PRESETS.put("leaves",new String[]{"emitRate","4","emitShape","box 6,0.5,6","direction","0,-1,0","lifetime","6,8","speed","0.3,0.6",
			"spread","30","gravity","0,-0.6,0","drag","0.6","wind","0.6,0,0.2","turbulence","1,0.8","size","0.12,0.12",
			"color","200,120,40,150,90,30","opacity","100,100","spin","-120,120","particle","square","lit","true","prewarm","4"});
		PRESETS.put("splash",new String[]{"emitRate","0"}); // (rain that splashes on the ground: GROUPS, stage 3)
		// the groups: the preset's emitter gets these emitters inside it (§3.5): name, position in it, then its settings
		GROUPS.put("campfire",new String[][]{
			{"Flames","0,0,0","emitRate","50","emitShape","disc 0.15","lifetime","0.4,0.8","speed","0.5,1","spread","10","gravity","0,0.8,0",
				"size","0.4,0.1","color","255,200,80,230,50,0","opacity","90,0","particle","puff","blend","add"},
			{"Smoke","0,0.6,0","emitRate","10","emitShape","sphere 0.1","lifetime","2,3","speed","0.3,0.6","spread","15","gravity","0,0.2,0",
				"drag","0.3","turbulence","0.4,0.6","size","0.3,1.4","color","90,90,90,150,150,150","opacity","40,0","spin","-20,20","particle","puff","lit","true"},
			{"Embers","0,0.1,0","emitRate","12","emitShape","disc 0.2","lifetime","1,2","speed","0.8,1.6","spread","25","gravity","0,0.3,0",
				"turbulence","1.5,1.2","size","0.03,0.01","color","255,190,90,255,80,20","opacity","100,0","blend","add"}});
		GROUPS.put("portal",new String[][]{
			{"Rings","0,0.02,0","emitRate","2","lifetime","1.5","speed","0","size","0.5,2.5","color","140,120,255","opacity","80,0",
				"particle","ring","facing","flat","blend","add"},
			{"Sparks","0,0.05,0","emitRate","40","emitShape","ring 1","lifetime","0.8,1.4","speed","0.3,0.8","spread","20","gravity","0,0.5,0",
				"size","0.08,0","color","200,160,255,90,200,255","opacity","100,0","spin","-180,180","particle","star","blend","add"}});
		// (the drops go where they meet the ground, each sending 2 to 4 droplets of Splashes up from there: §5.3)
		GROUPS.put("splash",new String[][]{
			{"Drops","0,4,0","emitRate","120","emitShape","box 6,0.2,6","lifetime","1,1.2","speed","8,9","direction","0,-1,0","spread","2",
				"gravity","0,-9.81,0","size","0.03,0.03","color","170,200,255","opacity","70,60","particle","spark","facing","velocity","stretch","0.5",
				"collide","ground 0","collideLife","0","subEmitter","Splashes","subEmitCount","2,4"},
			{"Splashes","0,0,0","emitRate","0","lifetime","0.3,0.5","speed","0.8,1.8","spread","45","gravity","0,-9.81,0","size","0.04,0.01",
				"color","200,220,255","opacity","80,0","collide","ground 0","collideBounce","0.2","maxParticles","2000"}});
	}

	/** Sets a preset: every setting back to its default, then the preset's */
	void applyPreset(String name) throws xTalkException {
		String key=name.trim().toLowerCase(java.util.Locale.ROOT);
		String[] p=PRESETS.get(key);
		if(p==null)throw new xTalkException("No such preset: {0}",name);
		String[][] had=GROUPS.get(preset);
		if(had!=null&&!GROUPS.containsKey(key)&&node!=null&&node.part()!=null){ // (a group's emitters go when another preset takes its place)
			java.util.Set<String> names=new java.util.HashSet<>();
			for(String[] m:had)names.add(m[0]);
			for(ONode3D c:node.children())if(c.kind==ONode3D.EMITTER&&names.contains(c.name))node.part().removeNode(c);
		}
		Emitter3D fresh=new Emitter3D(null);
		boolean was=quiet;
		quiet=true;
		try{
			for(String s:SETTINGS){ String k=s.toLowerCase(java.util.Locale.ROOT); setProperty(k,fresh.property(k)); }
			for(int i=0;i<p.length;i+=2)setProperty(p[i].toLowerCase(java.util.Locale.ROOT),p[i+1]);
		}finally{ quiet=was; }
		preset=key;
		changed();
		String[][] group=GROUPS.get(key);
		if(group!=null&&node!=null&&node.part()!=null)makeGroup(group);
	}
	/** The group's emitters inside this one's node, each from the defaults and its settings (those of the names there before go) */
	private void makeGroup(String[][] group) throws xTalkException {
		Scene3DPart p=node.part();
		java.util.Set<String> names=new java.util.HashSet<>();
		for(String[] m:group)names.add(m[0]);
		for(ONode3D c:node.children())if(c.kind==ONode3D.EMITTER&&names.contains(c.name))p.removeNode(c);
		for(String[] m:group){
			ONode3D c=p.addNode(ONode3D.EMITTER,m[0]);
			c.spawned=node.spawned;
			c.setParentNode(node);
			float[] at=ONode3D.numbers(m[1]);
			c.position=at!=null&&at.length==3?at:new float[]{0,0,0};
			c.rotation=new float[]{0,0,0,1};
			Emitter3D e=c.emitter;
			e.quiet=true;
			try{ for(int i=2;i+1<m.length;i+=2)e.setProperty(m[i].toLowerCase(java.util.Locale.ROOT),m[i+1]); }
			finally{ e.quiet=false; }
			c.changed();
			if(c.spawned)SpriteLayer.noteSpawned(c);
		}
	}
	/** The emitters inside this one's node (a group's: start, stop and delete reach them too) */
	private java.util.List<Emitter3D> inside(){
		java.util.List<Emitter3D> out=new ArrayList<>();
		if(node!=null&&node.part()!=null)for(ONode3D c:node.children())if(c.emitter!=null)out.add(c.emitter);
		return out;
	}

	// ================================================================== properties

	/** The names (lower case) of an emitter's own properties (besides a node's) */
	static final java.util.Set<String> PROPERTIES=java.util.Set.of("emitrate","duration","deletewhendone","emitshape","lifetime","speed",
		"direction","spread","gravity","drag","wind","turbulence","size","color","colour","opacity","spin","particle","particleframes",
		"particleframerandom","facing","stretch","blend","lit","space","maxparticles","seed","nearfade","prewarm","collide","collidebounce",
		"collidelife","subemitter","subemitcount","emitting","preset",
		"particlecount","properties");

	String property(String p){
		switch(p){
			case "emitrate": return num(emitRate);
			case "duration": return num(duration);
			case "deletewhendone": return Boolean.toString(deleteWhenDone);
			case "emitshape": return shapeText();
			case "lifetime": return range(lifeMin,lifeMax);
			case "speed": return range(speedMin,speedMax);
			case "direction": return outward?"outward":nums(direction);
			case "spread": return num(spread);
			case "gravity": return sceneGravity?"scene":nums(gravity);
			case "drag": return num(drag);
			case "wind": return wind==null?"":nums(wind);
			case "turbulence": return turbStrength==0?"0":num(turbStrength)+","+num(turbScale);
			case "size": return range(sizeStart,sizeEnd);
			case "color": case "colour": return colorStart==colorEnd?ParticleCore.rgb(colorStart):ParticleCore.rgb(colorStart)+","+ParticleCore.rgb(colorEnd);
			case "opacity": return range(opacityStart,opacityEnd);
			case "spin": return range(spinMin,spinMax);
			case "particle": return particle;
			case "particleframes": return frameCols*frameRows<=1&&frameRate==0?"1,1":frameCols+","+frameRows+(frameRate>0?","+num(frameRate):"");
			case "particleframerandom": return Boolean.toString(frameRandom);
			case "facing": return facing;
			case "stretch": return num(stretch);
			case "blend": return blend;
			case "lit": return Boolean.toString(lit);
			case "space": return space;
			case "maxparticles": return Integer.toString(maxParticles);
			case "seed": return Integer.toString(seed);
			case "nearfade": return range(nearFadeFrom,nearFadeTo);
			case "prewarm": return num(prewarm);
			case "collide": return collide.equals("ground")?"ground "+num(collideY):collide;
			case "collidebounce": return num(collideBounce);
			case "collidelife": return num(collideLife);
			case "subemitter": return subEmitter;
			case "subemitcount": return range(subMin,subMax);
			case "emitting": return Boolean.toString(emitting);
			case "preset": return preset;
			case "particlecount": synchronized(this){ return Integer.toString(count); }
			case "properties":{
				StringBuilder b=new StringBuilder();
				for(String a:ATTRIBUTE_NAMES){ if(b.length()>0)b.append('\n'); b.append(a).append(": ").append(property(a.toLowerCase(java.util.Locale.ROOT))); }
				return b.toString();
			}
		}
		return null;
	}
	private String shapeText(){
		double[] a=shapeArgs;
		switch(shape){
			case "sphere": case "shell": case "disc": case "ring": return shape+" "+num(a[0]);
			case "box": return "box "+num(a[0])+","+num(a[1])+","+num(a[2]);
			case "cone": return "cone "+num(a[0])+","+num(a[1]);
			case "line": return "line "+num(a[0])+","+num(a[1])+","+num(a[2])+","+num(a[3])+","+num(a[4])+","+num(a[5]);
			default: return "point";
		}
	}
	private static String range(double a,double b){ return a==b?num(a):num(a)+","+num(b); }
	static String num(double v){ return ONode3D.num(v); }
	private static String nums(double[] v){ StringBuilder b=new StringBuilder(); for(int i=0;i<v.length;i++){ if(i>0)b.append(','); b.append(num(v[i])); } return b.toString(); }

	/** Sets a property; false when it is not one of an emitter's own */
	boolean setProperty(String p,String value) throws xTalkException {
		String v=value==null?"":value.trim();
		if(!quiet&&keptAttrs!=null)for(String[] k:keptAttrs)if(k[0].equalsIgnoreCase(p)){ keptAttrs=XmlKeep.without(keptAttrs,k[0]); break; }
		switch(p){
			case "emitrate": emitRate=ParticleCore.atLeast0(ParticleCore.numbers(v,1,1,"emitRate")[0],"emitRate"); break;
			case "duration": duration=ParticleCore.atLeast0(ParticleCore.numbers(v,1,1,"duration")[0],"duration"); break;
			case "deletewhendone": deleteWhenDone=ParticleCore.bool(v,"deleteWhenDone"); break;
			case "emitshape": setShape(v); break;
			case "lifetime":{ double[] r=ParticleCore.range(v,"lifetime"); if(r[0]<=0||r[1]<=0)throw new xTalkException("{0} must be above 0","lifetime"); lifeMin=r[0]; lifeMax=r[1]; break; }
			case "speed":{ double[] r=ParticleCore.range(v,"speed"); speedMin=r[0]; speedMax=r[1]; break; }
			case "direction":{
				if(v.equalsIgnoreCase("outward")){ outward=true; break; }
				if(!v.contains(","))throw new xTalkException("The direction of an emitter3D is x,y,z (or outward)");
				double[] d=ParticleCore.numbers(v,3,3,"direction");
				double l=Math.sqrt(d[0]*d[0]+d[1]*d[1]+d[2]*d[2]);
				if(l<1e-9)throw new xTalkException("The direction of an emitter3D is x,y,z (or outward)");
				direction=new double[]{d[0]/l,d[1]/l,d[2]/l}; outward=false; break;
			}
			case "spread": spread=Math.max(0,Math.min(180,ParticleCore.numbers(v,1,1,"spread")[0])); break;
			case "gravity":{
				if(v.equalsIgnoreCase("scene")){ sceneGravity=true; break; }
				if(!v.contains(",")||v.split(",").length!=3)throw new xTalkException("The gravity of an emitter3D is x,y,z (or scene)");
				gravity=ParticleCore.numbers(v,3,3,"gravity"); sceneGravity=false; break;
			}
			case "drag": drag=Math.max(0,Math.min(1,ParticleCore.numbers(v,1,1,"drag")[0])); break;
			case "wind":{
				if(v.isEmpty()||v.equalsIgnoreCase("none")){ wind=null; break; }
				if(v.split(",").length!=3)throw new xTalkException("The wind of an emitter3D is x,y,z (m/s)");
				wind=ParticleCore.numbers(v,3,3,"wind"); break;
			}
			case "turbulence":{
				double[] t=ParticleCore.numbers(v.isEmpty()?"0":v,1,2,"turbulence");
				turbStrength=ParticleCore.atLeast0(t[0],"turbulence");
				turbScale=t.length>1?ParticleCore.atLeast0(t[1],"turbulence"):1;
				break;
			}
			case "size":{ double[] r=ParticleCore.range(v,"size"); sizeStart=ParticleCore.atLeast0(r[0],"size"); sizeEnd=ParticleCore.atLeast0(r[1],"size"); break; }
			case "color": case "colour":{ int[] c=ParticleCore.colors(v); colorStart=c[0]; colorEnd=c[1]; break; }
			case "opacity":{ double[] r=ParticleCore.range(v,"opacity"); opacityStart=Math.max(0,Math.min(100,r[0])); opacityEnd=Math.max(0,Math.min(100,r[1])); break; }
			case "spin":{ double[] r=ParticleCore.range(v,"spin"); spinMin=r[0]; spinMax=r[1]; break; }
			case "particle":{
				String s=v.isEmpty()?"circle":v.toLowerCase(java.util.Locale.ROOT);
				if(Particles3D.shapeOf(s)>=0){ particle=s; break; }
				// a picture: as a model's texture is set (kept in the stack once)
				// (read from a stack, or copied: already a kept texture's value; another word is a later HyperZebra's shape, kept as it was)
				String t;
				if(quiet){
					String l=v.toLowerCase(java.util.Locale.ROOT);
					if(!(v.startsWith(Scene3DAssets.FOLDER)||l.startsWith("checker ")||l.startsWith("noise ")))throw new xTalkException("particle is circle, square, spark, star, puff, ring, flare or a texture");
					t=v;
				}else t=Scene3DTextures.canonical(node==null?null:node.stack(),v);
				if(t.isEmpty()||t.equals("none")||t.equals("preset"))throw new xTalkException("particle is circle, square, spark, star, puff, ring, flare or a texture");
				particle=t; break;
			}
			case "particleframes":{
				double[] f=ParticleCore.numbers(v.isEmpty()?"1,1":v,2,3,"particleFrames");
				int c=(int)f[0],r=(int)f[1];
				if(c<1||r<1||c>64||r>64)throw new xTalkException("particleFrames is columns,rows[,frames a second] (1 to 64 each)");
				frameCols=c; frameRows=r; frameRate=f.length>2?ParticleCore.atLeast0(f[2],"particleFrames"):0; break;
			}
			case "particleframerandom": frameRandom=ParticleCore.bool(v,"particleFrameRandom"); break;
			case "lit": lit=ParticleCore.bool(v,"lit"); break;
			case "facing":{
				String s=v.isEmpty()?"camera":v.toLowerCase(java.util.Locale.ROOT);
				if(!s.equals("camera")&&!s.equals("velocity")&&!s.equals("flat")&&!s.equals("up"))throw new xTalkException("facing is camera, velocity, flat or up");
				facing=s; break;
			}
			case "stretch": stretch=ParticleCore.atLeast0(ParticleCore.numbers(v,1,1,"stretch")[0],"stretch"); break;
			case "blend":{
				String b=v.isEmpty()?"normal":v.toLowerCase(java.util.Locale.ROOT);
				if(!b.equals("normal")&&!b.equals("add"))throw new xTalkException("blend is normal or add");
				blend=b; break;
			}
			case "space":{
				String s=v.toLowerCase(java.util.Locale.ROOT);
				if(s.equals("stage"))s="world"; // (the 2D word)
				if(!s.equals("world")&&!s.equals("local"))throw new xTalkException("space is world or local");
				if(!s.equals(space)){ synchronized(this){ count=0; } }
				space=s; break;
			}
			case "maxparticles": maxParticles=(int)Math.max(1,Math.min(Emitters3D.CARD_MAX,ParticleCore.numbers(v,1,1,"maxParticles")[0])); break;
			case "seed": seed=(int)ParticleCore.numbers(v,1,1,"seed")[0]; break;
			case "nearfade":{
				double[] r=ParticleCore.range(v,"nearFade");
				nearFadeFrom=ParticleCore.atLeast0(Math.min(r[0],r[1]),"nearFade"); nearFadeTo=Math.max(r[0],r[1]); break;
			}
			case "prewarm": prewarm=Math.max(0,Math.min(Emitters3D.MAX_PREWARM,ParticleCore.numbers(v,1,1,"prewarm")[0])); break;
			case "collide":{
				String t=v.toLowerCase(java.util.Locale.ROOT);
				String usage="collide is none, ground [y] or physics";
				if(t.isEmpty()||t.equals("none")){ collide="none"; break; }
				if(t.equals("physics")){ collide="physics"; break; }
				if(t.equals("ground")||t.startsWith("ground ")){
					String rest=t.substring(6).trim();
					double y=0;
					if(!rest.isEmpty()){ try{ y=ParticleCore.numbers(rest,1,1,"collide")[0]; }catch(xTalkException x){ throw new xTalkException(usage); } }
					collide="ground"; collideY=y; break;
				}
				throw new xTalkException(usage);
			}
			case "collidebounce": collideBounce=Math.max(0,Math.min(1,ParticleCore.numbers(v,1,1,"collideBounce")[0])); break;
			case "collidelife": collideLife=ParticleCore.atLeast0(ParticleCore.numbers(v,1,1,"collideLife")[0],"collideLife"); break;
			case "subemitter": subEmitter=v; break;
			case "subemitcount":{
				double[] r=ParticleCore.range(v.isEmpty()?"1":v,"subEmitCount");
				int a=(int)Math.round(r[0]),b=(int)Math.round(r[1]);
				if(a<1||b<1||a>100||b>100)throw new xTalkException("subEmitCount is 1 to 100 (or a range like 1,3)");
				subMin=Math.min(a,b); subMax=Math.max(a,b); break;
			}
			case "emitting": if(ParticleCore.bool(v,"emitting"))start(); else stop(false); return true;
			case "preset": if(v.isEmpty()){ preset=""; break; } applyPreset(v); return true;
			case "particlecount": throw new xTalkException("{0} cannot be set","particleCount");
			case "properties":{
				for(String line:v.split("\r\n|\r|\n")){
					if(line.isBlank())continue;
					int c=line.indexOf(':');
					if(c<0)throw new xTalkException("properties are lines of name: value");
					String k=line.substring(0,c).trim().toLowerCase(java.util.Locale.ROOT);
					if(k.equals("properties")||k.equals("particlecount")||!PROPERTIES.contains(k))throw new xTalkException("Can't set the {0} of a {1}",k,"emitter3D");
					setProperty(k,line.substring(c+1).trim());
				}
				return true;
			}
			default: return false;
		}
		changed();
		return true;
	}
	private void setShape(String v) throws xTalkException {
		String t=v.trim();
		int sp=t.indexOf(' ');
		String kind=(sp<0?t:t.substring(0,sp)).toLowerCase(java.util.Locale.ROOT),rest=sp<0?"":t.substring(sp+1).trim();
		String usage="emitShape is point, sphere r, shell r, box w,h,d, disc r, ring r, cone angle,r or line x1,y1,z1,x2,y2,z2";
		double[] a=new double[6];
		switch(kind){
			case "": case "point": shape="point"; shapeArgs=a; return;
			case "sphere": case "shell": case "disc": case "ring": a[0]=Math.abs(ParticleCore.numbers(rest,1,1,"emitShape")[0]); break;
			case "box":{ double[] o=ParticleCore.numbers(rest,3,3,"emitShape"); a[0]=Math.abs(o[0]); a[1]=Math.abs(o[1]); a[2]=Math.abs(o[2]); break; }
			case "cone":{ double[] o=ParticleCore.numbers(rest,2,2,"emitShape"); a[0]=Math.max(0,Math.min(180,o[0])); a[1]=Math.abs(o[1]); break; }
			case "line": a=ParticleCore.numbers(rest,6,6,"emitShape"); break;
			default: throw new xTalkException(usage);
		}
		shape=kind; shapeArgs=a;
	}

	/** Its settings from another emitter (duplicate, a template) */
	void copyFrom(Emitter3D o){
		boolean was=quiet;
		quiet=true;
		try{ for(String a:ATTRIBUTE_NAMES){ String k=a.toLowerCase(java.util.Locale.ROOT); try{ setProperty(k,o.property(k)); }catch(xTalkException ignored){} } }
		finally{ quiet=was; }
		preset=o.preset; emitting=o.emitting;
		keptAttrs=o.keptAttrs==null?null:new ArrayList<>(o.keptAttrs);
	}

	// ================================================================== start, stop (§4.2)

	/** start emitter3D: it sends particles out again from its start (its duration counted afresh) */
	void start(){ synchronized(this){ emitting=true; finished=false; toldDone=false; elapsed=0; owed=0; } changed(); for(Emitter3D c:inside())c.start(); }
	/** stop emitter3D [now]: no more particles (now: those out go too); the emitters inside it too */
	void stop(boolean now){ synchronized(this){ emitting=false; if(now)count=0; } changed(); for(Emitter3D c:inside())c.stop(now); }

	/** A visit of its scene begins: no particles, its time and random numbers from the start */
	synchronized void reset(){
		count=0; owed=0; elapsed=0; clock=0; started=false; finished=false; emittedAny=false; toldDone=false;
		random=new ParticleCore.Random(seed!=0?seed:node.id);
		started=true;
	}

	// ================================================================== XML (a <emitter> in its <node3d>)

	/** The settings kept as attributes, in the order written (each only when not its default) */
	static final String[] ATTRIBUTE_NAMES={"emitRate","duration","deleteWhenDone","emitShape","lifetime","speed","direction","spread","gravity",
		"drag","wind","turbulence","size","color","opacity","spin","particle","particleFrames","particleFrameRandom","facing","stretch","blend",
		"lit","space","maxParticles","seed","nearFade","prewarm","collide","collideBounce","collideLife","subEmitter","subEmitCount","preset"};
	private static final java.util.Set<String> ATTRIBUTES;
	static{
		java.util.Set<String> a=new java.util.HashSet<>(java.util.Arrays.asList(ATTRIBUTE_NAMES));
		a.add("emitting");
		ATTRIBUTES=java.util.Collections.unmodifiableSet(a);
	}

	void writeXML(XmlOut w) throws XmlException {
		Emitter3D fresh=new Emitter3D(null);
		w.writeStartElement("emitter");
		for(String a:ATTRIBUTE_NAMES){
			if(keeps(a))continue; // (a value of a later HyperZebra, kept as it was read)
			String k=a.toLowerCase(java.util.Locale.ROOT),v=property(k);
			if(!v.equals(fresh.property(k)))w.writeAttribute(a,v);
		}
		if(!emitting)w.writeAttribute("emitting","false");
		XmlKeep.writeAttributes(w,keptAttrs);
		w.writeEndElement();
	}
	private boolean keeps(String a){
		if(keptAttrs!=null)for(String[] k:keptAttrs)if(k[0].equals(a))return true;
		return false;
	}
	void readXML(XmlIn r){
		List<String[]> bad=null;
		boolean was=quiet;
		quiet=true;
		try{
			for(String a:ATTRIBUTE_NAMES){
				String v=r.getAttributeValue(null,a);
				if(v==null)continue;
				try{ if(a.equals("preset"))preset=v.trim(); else setProperty(a.toLowerCase(java.util.Locale.ROOT),v); }
				catch(xTalkException x){ if(bad==null)bad=new ArrayList<>(); bad.add(new String[]{a,v}); } // (a value of a later HyperZebra: kept)
			}
		}finally{ quiet=was; }
		emitting=!"false".equals(r.getAttributeValue(null,"emitting"));
		keptAttrs=XmlKeep.unknownAttributes(r,ATTRIBUTES);
		if(bad!=null){ List<String[]> all=keptAttrs==null?new ArrayList<>():new ArrayList<>(keptAttrs); all.addAll(bad); keptAttrs=all; }
	}

	// ================================================================== moving them (§5)

	/** Whether it has particles or sends them out now (its scene's steps go on for it) */
	synchronized boolean busy(){ return count>0||node.isShown()&&emitting&&!finished&&emitRate>0; }

	/**
	 * One step of dt seconds: the particles grow older (the ones past their life go), slowed by the drag, pulled by the gravity
	 * and moved; then new ones out (at most room on the card); how many came out
	 */
	synchronized int step(double dt,int room,float[] sceneGravity){
		if(random==null)reset();
		float[] w=node.world();
		boolean local=space.equals("local");
		// the gravity in the particles' space
		double gx=sceneGravity()?sceneGravity[0]:gravity[0],gy=sceneGravity()?sceneGravity[1]:gravity[1],gz=sceneGravity()?sceneGravity[2]:gravity[2];
		double[] wd=wind;
		if(local){
			float[] inv=Math3D.invert(w);
			if(inv!=null){
				double ax=inv[0]*gx+inv[4]*gy+inv[8]*gz,ay=inv[1]*gx+inv[5]*gy+inv[9]*gz,az=inv[2]*gx+inv[6]*gy+inv[10]*gz; gx=ax; gy=ay; gz=az;
				if(wd!=null)wd=new double[]{inv[0]*wd[0]+inv[4]*wd[1]+inv[8]*wd[2],inv[1]*wd[0]+inv[5]*wd[1]+inv[9]*wd[2],inv[2]*wd[0]+inv[6]*wd[1]+inv[10]*wd[2]};
			}
		}
		splashes.clear();
		Physics3D world=null;
		if(collide.equals("physics")&&!local&&node.part()!=null){
			world=ScenePhysics3D.worldOf(node.part());
			if(world!=null)world.freshenForQueries();
		}
		move(dt,gx,gy,gz,wd,!local&&collide.equals("ground"),world);
		clock+=dt;
		int out=0;
		if(emitting&&!finished&&node.isShown()){
			double t=dt;
			if(duration>0)t=Math.max(0,Math.min(dt,duration-elapsed));
			owed+=emitRate*t*(calm?0.5:1);
			int n=(int)owed;
			owed-=n;
			elapsed+=dt;
			if(duration>0&&elapsed>=duration)finished=true;
			n=Math.max(0,Math.min(n,Math.min(maxParticles-count,room)));
			// (spread over the step: each one as if it came out at its own moment in it)
			for(int i=0;i<n;i++)add(w,local,null,dt*(n-i-0.5)/n*random.next(),gx,gy,gz);
			if(n>0)emittedAny=true;
			out=n;
		}
		if(count>0||out>0)steps++;
		return out;
	}
	private boolean sceneGravity(){ return sceneGravity; }

	/** Its subEmitter's emitter: the one of that name in its own group (next to it, or inside it) first, then its scene's */
	ONode3D subEmitterNode(){
		if(subEmitter.isEmpty()||node==null||node.part()==null)return null;
		ONode3D up=node.parentNode();
		for(ONode3D c:(up!=null?up:node).children())if(c.emitter!=null&&c!=node&&c.name.equalsIgnoreCase(subEmitter))return c;
		for(ONode3D c:node.children())if(c.emitter!=null&&c.name.equalsIgnoreCase(subEmitter))return c;
		ONode3D n=node.part().find(ONode3D.EMITTER,subEmitter,false);
		return n==node?null:n;
	}
	/** How many particles its subEmitter sends out at a hit (subMin..subMax, from its own random numbers) */
	synchronized int subCount(){ return subMin>=subMax?subMin:subMin+(int)Math.floor(random.next()*(subMax-subMin+1)); }

	/** emit n [at x,y,z]: n particles at once (fewer past its maxParticles or the card's room); how many came out */
	synchronized int emit(int n,double[] at,int room){
		if(random==null)reset();
		if(calm)n=(n+1)/2;
		n=Math.max(0,Math.min(n,Math.min(maxParticles-count,room)));
		float[] w=node.world();
		boolean local=space.equals("local");
		for(int i=0;i<n;i++)add(w,local,at,0,0,0,0);
		if(n>0){ emittedAny=true; steps++; }
		return n;
	}

	/** The particles one step on: older (past their life gone), toward the wind (or slowed) at the drag's rate, pushed by the
	 *  gravity and the turbulence, moved */
	private void move(double dt,double gx,double gy,double gz,double[] wd,boolean ground,Physics3D world){
		float[] p=parts;
		int w=0;
		double keep=drag<=0?1:Math.pow(1-Math.min(0.999999,drag),dt);
		float fdt=(float)dt;
		float ax=(float)(gx*dt),ay=(float)(gy*dt),az=(float)(gz*dt);
		// (v = wind + (v - wind) × keep: the drag pulls it to the wind's speed instead of to rest)
		float wx=wd==null?0:(float)(wd[0]*(1-keep)),wy=wd==null?0:(float)(wd[1]*(1-keep)),wz=wd==null?0:(float)(wd[2]*(1-keep));
		boolean turb=turbStrength>0;
		float tk=(float)(turbStrength*dt),ts=(float)turbScale,tt=(float)(clock*0.4*Math.max(0.25,turbScale));
		int nseed=seed!=0?seed:node==null?0:node.id;
		for(int i=0;i<count;i++){
			int k=i*STRIDE;
			float age=p[k+6]+fdt;
			if(age>=p[k+7])continue;
			float vx=(float)(p[k+3]*keep)+ax+wx,vy=(float)(p[k+4]*keep)+ay+wy,vz=(float)(p[k+5]*keep)+az+wz;
			if(turb){
				float x=p[k]*ts,y=p[k+1]*ts,z=p[k+2]*ts;
				vx+=tk*noise(nseed,x+tt,y,z);
				vy+=tk*noise(nseed+1,x,y+tt,z+17.3f);
				vz+=tk*noise(nseed+2,x+31.7f,y,z+tt);
			}
			float px=p[k],py=p[k+1],pz=p[k+2];
			float nx=px+vx*fdt,ny=py+vy*fdt,nz=pz+vz*fdt;
			float life=p[k+7];
			if(ground||world!=null){ // (§5.3: it meets the ground's level or a static body on its way this step)
				double hx=0,hy=0,hz=0,mx=0,my=1,mz=0,at=2;
				boolean hit=false;
				if(ground&&ny<collideY&&vy<0){
					at=py>collideY?(py-collideY)/(py-ny):0;
					hx=px+(nx-px)*at; hy=collideY; hz=pz+(nz-pz)*at; hit=true;
				}
				if(world!=null){
					Physics3D.Hit h=world.rayCastStatic(new double[]{px,py,pz},new double[]{nx-px,ny-py,nz-pz});
					if(h!=null&&h.fraction<at){ hx=h.point[0]; hy=h.point[1]; hz=h.point[2]; mx=h.normal[0]; my=h.normal[1]; mz=h.normal[2]; hit=true; }
				}
				if(hit){
					boolean first=p[k+11]==0;
					if(first){
						if(splashes.size()<MAX_SPLASHES&&!subEmitter.isEmpty())splashes.add(new double[]{hx,hy,hz});
						life=age+(life-age)*(float)collideLife;
						if(collideLife<=0||age>=life)continue; // (it goes where it hit)
					}
					// bounced: its speed into the surface back at collideBounce, along it slowed by the drag
					double into=vx*mx+vy*my+vz*mz;
					if(into<0){
						double tx=vx-into*mx,ty=vy-into*my,tz=vz-into*mz,slide=1-drag;
						vx=(float)(tx*slide-into*collideBounce*mx); vy=(float)(ty*slide-into*collideBounce*my); vz=(float)(tz*slide-into*collideBounce*mz);
					}
					// on the surface, a hair off it
					nx=(float)(hx+mx*1e-3); ny=(float)(hy+my*1e-3); nz=(float)(hz+mz*1e-3);
					p[k+11]+=1;
				}
			}
			int o=w*STRIDE;
			if(o!=k)System.arraycopy(p,k,p,o,STRIDE);
			p[o]=nx; p[o+1]=ny; p[o+2]=nz;
			p[o+3]=vx; p[o+4]=vy; p[o+5]=vz;
			p[o+6]=age; p[o+7]=life; p[o+8]+=p[o+9]*fdt;
			w++;
		}
		count=w;
	}

	/** One particle out: where the emit shape gives, the way the direction and spread give; moved on for `ahead` seconds */
	private void add(float[] w,boolean local,double[] at,double ahead,double gx,double gy,double gz){
		if(parts.length<(count+1)*STRIDE)parts=java.util.Arrays.copyOf(parts,Math.max(64,Math.min(maxParticles,Math.max(count*2,64)))*STRIDE);
		ParticleCore.Random r=random;
		double[] a=shapeArgs;
		double ox=0,oy=0,oz=0;
		double coneSpread=spread;
		switch(shape){
			case "sphere":{ double[] u=unitVector(r); double k=a[0]*Math.cbrt(r.next()); ox=u[0]*k; oy=u[1]*k; oz=u[2]*k; break; }
			case "shell":{ double[] u=unitVector(r); ox=u[0]*a[0]; oy=u[1]*a[0]; oz=u[2]*a[0]; break; }
			case "box": ox=(r.next()-0.5)*a[0]; oy=(r.next()-0.5)*a[1]; oz=(r.next()-0.5)*a[2]; break;
			case "disc":{ double k=a[0]*Math.sqrt(r.next()),t=r.next()*Math.PI*2; ox=k*Math.cos(t); oz=k*Math.sin(t); break; }
			case "ring":{ double t=r.next()*Math.PI*2; ox=a[0]*Math.cos(t); oz=a[0]*Math.sin(t); break; }
			case "cone":{ double k=a[1]*Math.sqrt(r.next()),t=r.next()*Math.PI*2; ox=k*Math.cos(t); oz=k*Math.sin(t); coneSpread=a[0]; break; }
			case "line":{ double u=r.next(); ox=a[0]+(a[3]-a[0])*u; oy=a[1]+(a[4]-a[1])*u; oz=a[2]+(a[5]-a[2])*u; break; }
			default: break;
		}
		// the way it goes, in the node's space
		double[] axis;
		if(outward){
			double l=Math.sqrt(ox*ox+oy*oy+oz*oz);
			axis=l>1e-9?new double[]{ox/l,oy/l,oz/l}:unitVector(r);
		}else axis=direction;
		double[] dir=inCone(axis,coneSpread,r);
		double sp=r.between(speedMin,speedMax);
		double vx=dir[0]*sp,vy=dir[1]*sp,vz=dir[2]*sp;
		double px,py,pz;
		if(at!=null&&!local){ px=at[0]+ox; py=at[1]+oy; pz=at[2]+oz; }
		else if(at!=null){ float[] inv=Math3D.invert(w); float[] q=inv==null?new float[]{(float)at[0],(float)at[1],(float)at[2]}:Math3D.transformPoint(inv,(float)at[0],(float)at[1],(float)at[2]); px=q[0]+ox; py=q[1]+oy; pz=q[2]+oz; }
		else if(local){ px=ox; py=oy; pz=oz; }
		else{ px=w[0]*ox+w[4]*oy+w[8]*oz+w[12]; py=w[1]*ox+w[5]*oy+w[9]*oz+w[13]; pz=w[2]*ox+w[6]*oy+w[10]*oz+w[14]; }
		if(!local){
			// the way it goes turned as the node is (its scale left out: a speed in metres a second)
			float[] q=node.worldRotation();
			float[] d=Math3D.rotate(q,new float[]{(float)vx,(float)vy,(float)vz});
			vx=d[0]; vy=d[1]; vz=d[2];
		}
		double life=r.between(lifeMin,lifeMax);
		double spin=Math.toRadians(r.between(spinMin,spinMax));
		double turn=particle.equals("circle")||particle.equals("spark")?0:r.next()*Math.PI*2;
		int k=count*STRIDE;
		float[] p=parts;
		vx+=gx*ahead; vy+=gy*ahead; vz+=gz*ahead;
		p[k]=(float)(px+vx*ahead); p[k+1]=(float)(py+vy*ahead); p[k+2]=(float)(pz+vz*ahead);
		p[k+3]=(float)vx; p[k+4]=(float)vy; p[k+5]=(float)vz;
		p[k+6]=(float)ahead; p[k+7]=(float)life; p[k+8]=(float)(turn+spin*ahead); p[k+9]=(float)spin;
		for(int i=10;i<STRIDE;i++)p[k+i]=0;
		int frames=frameCols*frameRows;
		if(frameRandom&&frames>1)p[k+10]=(float)Math.floor(r.next()*frames); // (its first cell)
		count++;
	}
	/** Smooth value noise (-1..1) in 3D from a seed: the turbulence's pushes, the same on every machine */
	static float noise(int seed,float x,float y,float z){
		int x0=(int)Math.floor(x),y0=(int)Math.floor(y),z0=(int)Math.floor(z);
		float fx=x-x0,fy=y-y0,fz=z-z0;
		float ux=fx*fx*(3-2*fx),uy=fy*fy*(3-2*fy),uz=fz*fz*(3-2*fz);
		float a=lerp(lerp(corner(seed,x0,y0,z0),corner(seed,x0+1,y0,z0),ux),lerp(corner(seed,x0,y0+1,z0),corner(seed,x0+1,y0+1,z0),ux),uy);
		float b=lerp(lerp(corner(seed,x0,y0,z0+1),corner(seed,x0+1,y0,z0+1),ux),lerp(corner(seed,x0,y0+1,z0+1),corner(seed,x0+1,y0+1,z0+1),ux),uy);
		return lerp(a,b,uz);
	}
	private static float lerp(float a,float b,float t){ return a+(b-a)*t; }
	private static float corner(int seed,int x,int y,int z){
		int h=seed*0x27d4eb2d^x*0x1b873593^y*0x5bd1e995^z*0x68e31da4;
		h^=h>>>15; h*=0x2c1b3c6d; h^=h>>>12; h*=0x297a2d39; h^=h>>>15;
		return (h&0xffffff)/(float)0x800000-1;
	}

	private static double[] unitVector(ParticleCore.Random r){
		double z=r.next()*2-1,t=r.next()*Math.PI*2,s=Math.sqrt(Math.max(0,1-z*z));
		return new double[]{s*Math.cos(t),z,s*Math.sin(t)};
	}
	/** A way within `deg` degrees of the axis, evenly over the cap (deg 180: every way) */
	private static double[] inCone(double[] a,double deg,ParticleCore.Random r){
		double cosMax=Math.cos(Math.toRadians(deg));
		double z=1-r.next()*(1-cosMax),t=r.next()*Math.PI*2,s=Math.sqrt(Math.max(0,1-z*z));
		// a basis round the axis
		double ux,uy,uz;
		if(Math.abs(a[1])<0.9){ ux=a[2]; uy=0; uz=-a[0]; }else{ ux=0; uy=-a[2]; uz=a[1]; }
		double ul=Math.sqrt(ux*ux+uy*uy+uz*uz); ux/=ul; uy/=ul; uz/=ul;
		double wx=a[1]*uz-a[2]*uy,wy=a[2]*ux-a[0]*uz,wz=a[0]*uy-a[1]*ux;
		double cx=s*Math.cos(t),cy=s*Math.sin(t);
		return new double[]{a[0]*z+ux*cx+wx*cy,a[1]*z+uy*cx+wy*cy,a[2]*z+uz*cx+wz*cy};
	}

	// ================================================================== what the renderer gets (§6.1)

	/** Its particles as the renderer draws them (world, colours and sizes for their age), or null when none */
	synchronized Render3DScene.Particles toRender(){
		if(count==0||!node.isShown())return null;
		Render3DScene.Particles ps=new Render3DScene.Particles();
		ps.blend=blend.equals("add")?Render3DScene.Particles.ADD:Render3DScene.Particles.NORMAL;
		double dim=calm&&ps.blend==Render3DScene.Particles.ADD?0.5:1; // (tone down flashy effects: the glow halved)
		ps.facing=switch(facing){
			case "velocity"->Render3DScene.Particles.FACE_VELOCITY;
			case "flat"->Render3DScene.Particles.FACE_FLAT;
			case "up"->Render3DScene.Particles.FACE_UP;
			default->Render3DScene.Particles.FACE_CAMERA;
		};
		int atlasShape=Particles3D.shapeOf(particle);
		ps.shape=Math.max(0,atlasShape);
		if(atlasShape<0){
			ps.texture=Scene3DTextures.texture(node.stack(),particle,true,false);
			ps.cols=frameCols; ps.rows=frameRows;
		}
		ps.lit=lit;
		int frames=ps.texture==null?1:frameCols*frameRows;
		ps.stretch=(float)stretch;
		ps.nearFade=new float[]{(float)nearFadeFrom,(float)nearFadeTo};
		ps.id=node.id;
		float[] w=node.world();
		ps.centre=new float[]{w[12],w[13],w[14]};
		boolean local=space.equals("local");
		float[] q=local?node.worldRotation():null;
		float[] d=new float[count*Particles3D.FLOATS];
		float[] p=parts;
		for(int i=0;i<count;i++){
			int k=i*STRIDE,o=i*Particles3D.FLOATS;
			float x=p[k],y=p[k+1],z=p[k+2],vx=p[k+3],vy=p[k+4],vz=p[k+5];
			if(local){
				float wx=w[0]*x+w[4]*y+w[8]*z+w[12],wy=w[1]*x+w[5]*y+w[9]*z+w[13],wz=w[2]*x+w[6]*y+w[10]*z+w[14];
				x=wx; y=wy; z=wz;
				float[] v=Math3D.rotate(q,new float[]{vx,vy,vz}); vx=v[0]; vy=v[1]; vz=v[2];
			}
			double t=Math.max(0,Math.min(1,p[k+6]/p[k+7]));
			d[o]=x; d[o+1]=y; d[o+2]=z; d[o+3]=vx; d[o+4]=vy; d[o+5]=vz;
			d[o+6]=(float)(sizeStart+(sizeEnd-sizeStart)*t);
			d[o+7]=p[k+8];
			d[o+8]=Particles3D.rgba(ParticleCore.mix(colorStart,colorEnd,t),(float)((opacityStart+(opacityEnd-opacityStart)*t)/100*dim));
			if(frames<=1)d[o+9]=ps.shape;
			else{ // (a flipbook: its cell by its age, from its first)
				int f=frameRate>0?(int)Math.floor(p[k+6]*frameRate):(int)Math.min(frames-1,Math.floor(t*frames));
				d[o+9]=Math.floorMod((int)p[k+10]+f,frames);
			}
		}
		ps.data=d; ps.count=count;
		return ps;
	}
}
