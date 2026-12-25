import java.util.ArrayList;

/**
 * A thing in a 3D scene (3D-BASIC-SPEC-ja.md §4.2): a model, a camera or a light. It is a HyperTalk object with a name, an id
 * that a new name does not change, and a script; its owner (parent) is the scene, a shape of kind scene3d, so messages go
 * node → scene → card → background → stack. Its HyperTalk words are model3D, camera3D, light3D and node3D.
 */
public class ONode3D extends OObject {
	static final int MODEL=0,CAMERA=1,LIGHT=2,EMITTER=3;
	static final String[] KIND_WORDS={"model3D","camera3D","light3D","emitter3D"};
	static final String[] KIND_NAMES={"model","camera","light","emitter"};
	/** an emitter3D's particles (PARTICLE-3D-SPEC-ja.md), null for the other kinds */
	final Emitter3D emitter;

	final int kind;
	float[] position={0,0,0};
	float[] rotation=Math3D.quatIdentity();
	float[] scale={1,1,1};
	boolean pickable=true;

	// a model: its shape, a primitive ("box 0.5,0.5,0.5", "plane 1,1,1,1", "sphere 0.5,24,12", "cylinder…", "capsule…")
	// or a model file of the stack (asset: assets/3d/<hash>.glb, Scene3DAssets; fileName: the file it came from)
	String primitive="box 0.5,0.5,0.5";
	/** 3D physics (3D-BASIC-SPEC-ja.md §14): none, static, dynamic or kinematic; its body's mass (kg), friction, bounce (0-1),
	 *  damping (1/s), collider (auto, box hx,hy,hz, sphere r, capsule r,halfHeight, hull) and the velocity it starts with
	 *  (m/s; angular: degrees/s) */
	String physics="none",collider="auto";
	static final java.util.List<String> PHYSICS=java.util.List.of("none","static","dynamic","kinematic","character","cloth","soft");
	float mass=1,friction=0.5f,bounce=0,damping=0.05f;
	float[] velocity={0,0,0},angularVelocity={0,0,0};
	/** a force (N) and a torque (N·m) acting every step until set empty (§14.1) */
	float[] force={0,0,0},torque={0,0,0};
	/** a joint (§14.1): none, fixed, hinge, ball, slider or distance; to which node (empty: the scene), at which world point
	 *  (null: the node's place) and along which world axis (hinge, slider) */
	String joint="none",jointTo="";
	float[] jointPoint,jointAxis={0,1,0};
	/** a joint's limits (min,max: a hinge's degrees, a slider's or a distance joint's metres; null: none) and motor
	 *  (speed,most: degrees or metres a second, at most this torque N·m or force N; null: none) */
	float[] jointLimits,jointMotor;
	/** a joint's spring (hertz, damping ratio; null: none) and what breaks it (force N, torque N·m; null: never) */
	float[] jointSpring,jointBreak;
	/** which collision group it is in (1-32) and which groups it meets (bits; -1: all) */
	int collisionGroup=1,collidesWith=-1;
	/** a character (physics character): how it walks (m/s), the highest ledge it steps onto (m), the steepest slope it stands on (degrees) */
	float[] walk={0,0,0};
	float stepHeight=0.3f,maxSlope=45;
	/** a cloth or a soft body (physics cloth / soft, Soft3D): which points stay where the node puts them, how little it
	 *  stretches and bends (0-1), the volume a soft body keeps (times its own; 0: none), how thick it is to what it meets (m)
	 *  and the wind on it (m/s) */
	String pinned="";
	/** a sound played from it (play … at, Scene3DSound): how loud (0-100) and how far it is heard (m) */
	float soundVolume=100,soundRange=20;
	float stiffness=1,bendStiffness=0.2f,pressure=1,thickness=0.02f;
	float[] wind={0,0,0};
	/** where its cloth (or soft body) is now: each vertex of the mesh and its normal, in the node (null: at rest) */
	private transient float[] softPositions,softNormals;
	private transient int softRevision;
	private transient Render3DScene.Mesh softDrawn,softFrom;
	private transient int softDrawnRevision=-1;
	String asset="",fileName="";
	/** A model a preset makes (3D-MODELER-SPEC-ja.md §2): its recipe, canonical (empty: not one); Scene3DPresets */
	String recipe="";
	/** A part of a preset's model (a room's wall): its part's key, its mesh made from the recipe of the model it is in */
	String partKey="";
	/** A door's part: how far it is open, 0 to 1 (Scene3DPresets turns it about its hinge) */
	float open;
	/** A preset's light: the strength its recipe gave it last (a changed recipe changes it unless the author did) */
	transient float presetIntensity=-1;
	/** A path preset's line shape (pathFrom3D: its reference), its path made from the shape's line; empty: none */
	String pathFrom="";
	/** what the shape looked like when the path was last made from it */
	transient String pathFromKey;
	/** Scripts of parts the recipe no longer makes (kept for the author) */
	String orphanScripts="";
	/** What the renderer gets of a preset's mesh (this node's own copy, sharing the made arrays) and what it was made from */
	transient Render3DScene.Mesh presetMesh;
	private transient String presetMeshOf;
	/** A mesh a script made (0.2), or null; read from scriptAsset when first needed */
	private ScriptMesh scriptMesh;
	/** Where the script mesh was last saved (assets/3d/<hash>.glb; "" none), and the revision it held then */
	private String scriptAsset="";
	private int scriptAssetRevision=-1;
	/** What the renderer draws of the script mesh, and the mesh revision it was made from */
	private transient Render3DScene.Mesh scriptDrawn;
	private transient int scriptDrawnRevision=-1;
	/** This model's changes to its material slots (OMaterial3D), by slot */
	final java.util.TreeMap<Integer,OMaterial3D> materials=new java.util.TreeMap<>();
	// its material (slot 1)
	int color=0xffcccccc;
	float metallic=0,roughness=0.8f;
	int emissive=0xff000000;
	boolean unlit,doubleSided,flat;
	/** Its texture's transparent pixels are holes (alphaMode MASK at 0.5) */
	boolean cutout;
	/** Its texture (Scene3DTextures: "", checker …, assets/3d/….png) and how it is sampled; a Phong highlight (specular < 0: none) */
	String texture="";
	/** The right eye's texture (VR-SPEC-ja.md §9: a spatial photo's or video's other eye; values as texture; empty: both
	 *  eyes see texture) */
	String rightTexture="";
	/**
	 * Its video (VR-SPEC-ja.md §9.6, Scene3DVideo): the stack's MP4 (its VIDE resource's id, 0 none) shown as its texture; its
	 * pictures side by side (the left half the left eye's, the right half the right eye's) or one for both eyes; whether it
	 * plays, from the start again at its end, how loud (0-100); what the MP4 is (width, height, length in ms, 1 with sound;
	 * null: not known here, so it cannot play)
	 */
	int video; boolean videoSideBySide,videoPlaying=true,videoLoop=true; int videoVolume=100; long[] videoInfo;
	/** a script's videoTime to go to (seconds; NaN: none), which Scene3DVideo takes */
	double videoSeek=Double.NaN;
	/** The normal, occlusion and emissive maps (Scene3DTextures, as texture; empty: none), 3D-BASIC-SPEC-ja.md §4.3 */
	String normalTexture="",occlusionTexture="",emissiveTexture="";
	boolean textureSmooth=true,textureRepeat=true;
	/** Its texture laid from three sides by the world position (mapping triplanar), a repeat every mappingSize metres */
	boolean triplanar; float mappingSize=2;
	/** How its texture moves: repeats a second along u and v (moving water); null: still */
	float[] flow;
	/** Its roughness map (Scene3DTextures, as texture; a made texture gives the roughness of its height): glTF's
	 *  metallic-roughness texture, roughness in green, metallic in blue */
	String roughnessTexture="";
	float specular=-1,shininess=32;
	/** A model casts a shadow when a light casts them (0.2) */
	boolean castsShadow=true;
	/** A trigger volume (Scene3DTriggers): enterTrigger3D / exitTrigger3D when models and cameras come in and go out */
	boolean trigger;

	// a made figure (3D-MODELER-SPEC-ja.md §5, Scene3DFigures): its expression ("smile,0.8"), hand poses ("grip,right"), the
	// point its head and eyes turn to (world; null: ahead)
	String expression="",handPose="";
	float[] gaze;
	/** Toon shading of every material of the model (steps of light, 0: none) and its outline ("width, r,g,b"; "": none) */
	int toonSteps;
	String outline="";
	/** The shader it draws every slot with (SHADER-SPEC-ja.md §12; a material3D's own wins in its slot). Its child nodes that
	 *  chose none are drawn with it too ({@link #inheritedShaders}) */
	Scene3DShaders shaders=new Scene3DShaders();
	/** The shader of the nearest node it is in that chose one (null: none), worked out by {@link #inheritShaders} each time the
	 *  scene is made: what it is drawn with when it chose none of its own. A script still reads its own (empty) shader */
	transient Scene3DShaders inheritedShaders;
	/** what the renderer draws for the outline (the mesh with its shell) and what it was made from */
	private transient Render3DScene.Mesh outlined,outlinedFrom;
	private transient int outlinedVersion;
	private transient String outlinedKey;
	/** the slots left out of it (a material turned see-through has no outline, and has one again when it is back) */
	private transient boolean[] outlinedLeftOut;
	/** The model's materials made toon or flat for every slot (a figure's clothes too), by the material they are made from */
	private final transient java.util.IdentityHashMap<Render3DScene.Material,Render3DScene.Material> wideMaterials=new java.util.IdentityHashMap<>();
	private transient String wideKey="";

	/** The recipe a baked model was made from (bake3D, 3D-MODELER-SPEC-ja.md §8.2); "": none */
	String bakedFrom="";

	/** The bone of its parent figure it is held at or fixed to (attach3D … at "rightHand"); "": none */
	String attachBone="";

	// a model from a file with animations (0.2): the clip it is posed in or plays ("": at rest), where in it (seconds, while it
	// does not play), how fast and whether it starts again at the end
	String animation="";
	float animationTime,animationSpeed=1;
	boolean animationLooping;
	/** Playing: the clip time is playFrom + (now - playStartNanos) x speed */
	transient boolean animationPlaying;
	private transient float playFrom;
	private transient long playStartNanos;
	/** The animationEnd3D message on its way (TTalk.sendLater's id; 0: none) */
	private transient long endTimer;
	/** How long a change of clip takes to blend from the pose it was in (seconds; 0: at once), 3D-RPG-SAMPLE-SPEC-ja.md §4.2 */
	float animationBlend;
	/** A blend under way: the clip it comes from (-1: at rest; -2: none), where in it, and when it began on the 3D clock */
	private transient int blendFrom=-2;
	private transient float blendFromTime;
	private transient long blendStart;

	// walking (walk … to, Walk3D, NavGrid3D; 3D-RPG-SAMPLE-SPEC-ja.md §4.1): its faces are floor others walk on, or it is in
	// their way; how fast it walks (m/s) and turns (degrees/s), how wide it is (m), the clips it plays walking and standing,
	// and how far one loop of its walk clip carries it (m; 0: the clip plays at its own speed)
	boolean walkable; // (OObject.obstacle)
	float walkSpeed=1.4f,turnSpeed=540,walkRadius=0.3f,walkStride;
	/** Whether a camera that follows comes in before it (FOLLOW-CAMERA-3D-SPEC-ja.md §4.2): BLOCKS_AUTO, BLOCKS_YES, BLOCKS_NO */
	int blocksCamera=BLOCKS_AUTO;
	static final int BLOCKS_AUTO=0,BLOCKS_YES=1,BLOCKS_NO=2;
	static final String[] BLOCKS_NAMES={"auto","true","false"};
	/** A physics character turns its +Z toward the way its walk goes, at its turnSpeed (FOLLOW-CAMERA-3D-SPEC-ja.md §3.1) */
	boolean turnToWalk;
	String walkAnimation="",idleAnimation="";
	/** This node's own copy of the file's mesh, in the pose last made */
	private transient Render3DScene.Mesh posed,posedFrom;
	private transient int posedClip=-2;
	private transient float posedTime=Float.NaN,posedBlend=1;
	private transient long posedBlendStart;
	private transient String posedState;
	/** The expression the file model's posed mesh was made with */
	private transient Object posedExpression;
	/** The bones its children are held at (a figure's hands close on them) */
	private String heldBy(){ StringBuilder b=new StringBuilder(); for(ONode3D c:children())if(!c.attachBone.isEmpty())b.append(c.attachBone).append(','); return b.toString(); }

	// a camera
	boolean orthographic;
	float fieldOfView=50,near=0.05f,far=1000,orthoHeight=4;
	/** Where in the card the camera draws (left, top, right, bottom), null: the whole card (3D-BASIC-SPEC-ja.md §4.2, 0.5) */
	int[] viewRect;
	/** The order cameras with a rect draw in: lower first (further back) */
	int layer;
	// following (FOLLOW-CAMERA-3D-SPEC-ja.md §3.1, Follow3D): what it follows ("": nothing; a 3D object's name or x,y,z), how
	// far from the point it looks at (m), how far down it looks and from which way round (degrees), where it looks from what
	// it follows (right, up, away as the camera sees it), whether it goes round behind it, the lags (across, up and down; the
	// turn round behind), how far ahead it looks (s), how far it may go before the camera moves (m), and the box the point it
	// looks at stays in (x1,y1,z1,x2,y2,z2, NaN: open; null: none)
	String followTarget="";
	float followDistance=5,followPitch=20,followYaw=0;
	/** (stage 3, §3.6) several to follow, one a line: how far it may go to see them all (followDistance's second number; NaN:
	 *  no such limit) */
	float followDistanceMax=Float.NaN;
	/** (stage 3, §3.5) what the picture alone is moved by: x,y,z, degrees x,y,z and the field of view (not kept) */
	float[] viewOffset=new float[7];
	float[] followOffset={0,1,0};
	int followBehind=FollowView3D.NONE;
	float[] followLag={0.9f};
	float followTurnLag=0.96f,followLookAhead=0,followDeadzone=0;
	float[] followBounds;
	// (stage 2: FOLLOW-CAMERA-3D-SPEC-ja.md §3.1, §3.3, §4.2) whether it comes in before walls between it and what it follows,
	// whether the player turns it (look x, look y, a drag), and how fast the stick turns it all the way over (degrees/s:
	// round, up and down; below 0 the other way)
	boolean followAvoid,followControl;
	float[] followTurnSpeed={150,100};

	// a light
	boolean pointLight;
	/** A spot light (pointLight too: it is at a place): its cone, degrees from the way it points (3D-BASIC-SPEC-ja.md §4.2) */
	boolean spotLight;
	float innerCone=0,outerCone=45;
	int lightColor=0xffffffff;
	float intensity=1,range=0;
	/** The light casts shadows (a directional or spot light one shadow view, a point light six; Shading3D.MAX_SHADOW_VIEWS) */
	boolean shadows;
	/** A light made from its model's file (KHR_lights_punctual): replaced when the model reads a file again */
	boolean fromFile;


	/** What the renderer gets (made again when the shape changes) */
	transient Render3DScene.Mesh mesh;
	private transient String meshOf;
	transient final Render3DScene.Material material=new Render3DScene.Material();
	transient final Render3DScene.Node renderNode=new Render3DScene.Node();

	ONode3D(OShape scene,int kind,int id){
		this.parent=scene; this.kind=kind; this.id=id;
		this.objectType=KIND_WORDS[kind].toLowerCase();
		this.scriptList=new ArrayList<>();
		if(kind==CAMERA)position=new float[]{0,1.6f,5};
		if(kind==LIGHT)rotation=Math3D.quatFromEuler(-50,30,0);
		emitter=kind==EMITTER?new Emitter3D(this):null;
		if(kind==EMITTER)pickable=false; // (particles are not hit by clicks: §3.1)
	}

	OShape scene(){ return (OShape)parent; }
	Scene3DPart part(){ return scene().scene3d; }

	@Override public String typeName(){
		// in a card's or background's 3D space: card model3D / bkgnd model3D, as card button (3D-BASIC-SPEC-ja.md §4.2)
		if(inWorld())return (scene().parent instanceof OBackground?"bkgnd ":"card ")+KIND_WORDS[kind];
		return KIND_WORDS[kind];
	}
	/** In a card's or background's 3D space (not a scene3D part) */
	boolean inWorld(){ return parent instanceof OShape s&&Scene3DWorld.is(s); }
	/** What the long name goes on with: the card (a background's node: the card it is seen on, as a background's button) */
	private OObject worldOwner(){
		OObject o=scene().parent;
		if(o instanceof OBackground bg&&bg.viewCard!=null)return bg.viewCard;
		return o;
	}
	@Override public String getLongName(){
		if(!inWorld())return super.getLongName();
		OObject o=worldOwner();
		return o==null?getShortName():getShortName()+" of "+o.getLongName();
	}
	@Override public String getLongId(){
		if(!inWorld())return super.getLongId();
		OObject o=worldOwner();
		return o==null?getIdName():getIdName()+" of "+o.getLongId();
	}
	@Override public String getShortShortName(){ return KIND_WORDS[kind]+(name.isEmpty()?" id "+id:" \""+name+"\""); }

	@Override public void setVisible(boolean visible){
		if(getVisible()==visible)return;
		super.setVisible(visible);
		changed();
	}

	void changed(){ Scene3DPart p=part(); if(p!=null){ p.nodeChanged(this); if(spawned)p.changedQuietly(); else p.changed(); } }
	/** The name the part's lookup index has this node under (Scene3DPart.find) */
	String indexedName;

	// ================================================================== on a background's scene (§8, 0.3)

	/** Of position, rotation, scale and visible, those every card shares (the others: each card's own on a background's scene) */
	final java.util.TreeSet<String> shared=new java.util.TreeSet<>();
	boolean isShared(String property){ return shared.contains(property); }
	/** Puts a card's own value of a property into the node (Scene3DPart.sync) */
	void setCardValue(String property,String text){
		float[] f=numbers(text);
		switch(property){
			case "position": if(f!=null&&f.length==3)position=f; break;
			case "rotation": if(f!=null&&f.length==4)rotation=Math3D.quatNormalize(f); break;
			case "scale": if(f!=null&&f.length==3)scale=f; break;
			case "visible": setVisibleInternal(text.equals("true")); break;
		}
	}
	private void sync(){ Scene3DPart p=part(); if(p!=null)p.sync(); }

	@Override public void setScript(String script){ super.setScript(script); changed(); }

	/** The world matrix (no hierarchy yet: the node's own transform) */
	float[] world(){
		sync();
		float[] m=local();
		ONode3D q=this,p=parentNode();
		for(int guard=0;p!=null&&guard<64;guard++){
			if(!q.attachBone.isEmpty()){ float[] b=Scene3DFigures.bone(p,q.attachBone); if(b!=null)m=Math3D.mul(b,m); }
			m=Math3D.mul(p.local(),m); q=p; p=p.parentNode();
		}
		return m;
	}
	/** What a timeline playing gives the node where it is drawn (Node3DTrack.prepare), or null: not kept with the stack */
	volatile java.util.EnumMap<Timeline.Property,Timeline.Key> animated;
	/** The expression weights (name: %) a timeline playing gives the node (EXPRESSION3D tracks: Node3DTrack.prepare), or null */
	volatile java.util.Map<String,Double> animatedExpressions;
	/** The node's own transform, in its parent's space (position, rotation and scale are these, or a timeline's in their place) */
	float[] local(){
		java.util.EnumMap<Timeline.Property,Timeline.Key> moved=animated;
		if(moved!=null){
			float[][] t=Node3DTrack.transform(this,moved);
			return Math3D.trs(t[0],spin==0?t[1]:Math3D.quatMul(t[1],spinTurn()),t[2]);
		}
		if(spin==0)return Math3D.trs(position,rotation,scale);
		// a wheel or a propeller turning (3D-MODELER-SPEC-ja.md §4.2): spin turns a second about its axis, by the 3D clock
		return Math3D.trs(position,Math3D.quatMul(rotation,spinTurn()),scale);
	}
	private float[] spinTurn(){
		double turns=GameClock.now()/1e9*spin;
		float deg=(float)((turns-Math.floor(turns))*360);
		char ax=spinAxis();
		return Math3D.quatAxisAngle(ax=='x'?1:0,ax=='y'?1:0,ax=='z'?1:0,deg);
	}
	/** turns a second (a wheel's, a propeller's); 0: still */
	float spin;
	/** the axis it spins about: its preset part's (a wheel: x), else y */
	char spinAxis(){
		if(!partKey.isEmpty()){
			Presets3D.Made m=Scene3DPresets.made(this);
			Presets3D.Part p=m==null?null:m.part(partKey);
			if(p!=null&&p.spinAxis!=0)return p.spinAxis;
		}
		return 'y';
	}

	// ================================================================== the hierarchy (0.2)

	/** The parent node's id (0: the scene itself) */
	int parentId;

	/** The node this one is placed in, or null (the scene) */
	ONode3D parentNode(){
		if(parentId==0)return null;
		Scene3DPart p=part();
		if(p==null)return null;
		for(ONode3D n:p.nodes)if(n.id==parentId&&n!=this)return n;
		return null;
	}
	/** Whether n is this node or one it is placed in, however deep */
	boolean isOrIsInside(ONode3D n){
		ONode3D q=this;
		for(int guard=0;q!=null&&guard<64;guard++){ if(q==n)return true; q=q.parentNode(); }
		return false;
	}
	/** The nodes placed directly in this one */
	java.util.List<ONode3D> children(){
		java.util.List<ONode3D> out=new java.util.ArrayList<>();
		Scene3DPart p=part();
		if(p!=null)for(ONode3D n:p.nodes)if(n.parentId==id&&n!=this)out.add(n);
		return out;
	}
	/** Shown: itself and every node it is in (a hidden parent hides what is in it) */
	@Override public boolean isShown(){
		ONode3D q=this;
		for(int guard=0;q!=null&&guard<64;guard++){ if(!q.getVisible())return false; q=q.parentNode(); }
		return true;
	}
	float[] worldPosition(){ float[] w=world(); return new float[]{w[12],w[13],w[14]}; }
	float[] worldRotation(){ return rotationOf(world()); }
	private static float[] rotationOf(float[] m){
		float[] x=unit(m[0],m[1],m[2]),y=unit(m[4],m[5],m[6]),z=unit(m[8],m[9],m[10]);
		return Math3D.quatFromBasis(x[0],x[1],x[2],y[0],y[1],y[2],z[0],z[1],z[2]);
	}
	private static float[] unit(float a,float b,float c){ float l=(float)Math.sqrt(a*a+b*b+c*c); return l>0?new float[]{a/l,b/l,c/l}:new float[]{0,0,0}; }

	/** The parent's world matrix (identity for the scene) */
	private float[] parentWorld(){ ONode3D p=parentNode(); return p==null?Math3D.identity():p.world(); }

	/** Puts the node where a world matrix says, in its parent's space (position, rotation, scale; no shear) */
	private void setWorld(float[] w){
		float[] inv=Math3D.invert(parentWorld());
		float[] l=inv==null?w:Math3D.mul(inv,w);
		position=new float[]{l[12],l[13],l[14]};
		float sx=(float)Math.sqrt(l[0]*l[0]+l[1]*l[1]+l[2]*l[2]),sy=(float)Math.sqrt(l[4]*l[4]+l[5]*l[5]+l[6]*l[6]),sz=(float)Math.sqrt(l[8]*l[8]+l[9]*l[9]+l[10]*l[10]);
		if(sx>0&&sy>0&&sz>0){
			// a mirrored matrix: one axis turned back
			float det=l[0]*(l[5]*l[10]-l[9]*l[6])-l[4]*(l[1]*l[10]-l[9]*l[2])+l[8]*(l[1]*l[6]-l[5]*l[2]);
			if(det<0)sx=-sx;
			scale=new float[]{sx,sy,sz};
			rotation=Math3D.quatFromBasis(l[0]/sx,l[1]/sx,l[2]/sx,l[4]/sy,l[5]/sy,l[6]/sy,l[8]/sz,l[9]/sz,l[10]/sz);
		}
	}
	/** Where physics put the node: a world position and rotation, in its parent's space, without telling the scene (it redraws once) */
	void setWorldPose(float[] p,float[] q){
		float[] inv=Math3D.invert(parentWorld());
		float[] lp=inv==null?p.clone():Math3D.transformPoint(inv,p[0],p[1],p[2]);
		float[] pr=parentNode()==null?Math3D.quatIdentity():parentNode().worldRotation();
		float[] lq=Math3D.quatNormalize(Math3D.quatMul(new float[]{-pr[0],-pr[1],-pr[2],pr[3]},q));
		position=lp; rotation=lq;
		Scene3DPart part=part();
		if(part!=null)part.nodeChanged(this);
	}
	void setWorldPosition(float[] p){
		float[] inv=Math3D.invert(parentWorld());
		position=inv==null?p.clone():Math3D.transformPoint(inv,p[0],p[1],p[2]);
		changed();
	}
	void setWorldRotation(float[] q){
		float[] pr=parentNode()==null?Math3D.quatIdentity():parentNode().worldRotation();
		float[] inv={-pr[0],-pr[1],-pr[2],pr[3]};
		rotation=Math3D.quatNormalize(Math3D.quatMul(inv,q));
		changed();
	}

	/** Places the node in another (null: the scene), where it is in the world staying as it is */
	void setParentNode(ONode3D p) throws xTalkException {
		if(p!=null&&(p.part()!=part()||p.isOrIsInside(this)))throw new xTalkException("A node cannot be put inside itself or another scene's node");
		float[] w=world();
		parentId=p==null?0:p.id;
		setWorld(w);
		changed();
	}

	/** A node named by the text a script gives: a name, "id 5", or a reference ("model3D id 5 of …", "model3D \"Body\"") */
	ONode3D nodeNamed(String text){ return nodeNamedIn(part(),text); }
	/** A node of a scene or space named as nodeNamed takes it */
	static ONode3D nodeNamedIn(Scene3DPart p,String text){
		String t=text.trim();
		if(p==null||t.isEmpty())return null;
		// (no regular expressions: the web core runs this too)
		String rest=t;
		String lower=rest.toLowerCase();
		for(String w:new String[]{"model3d ","camera3d ","light3d ","emitter3d ","node3d "})if(lower.startsWith(w)){ rest=rest.substring(w.length()).trim(); lower=rest.toLowerCase(); break; }
		if(lower.startsWith("id ")){
			String num=rest.substring(3).trim();
			int k=0;
			while(k<num.length()&&Character.isDigit(num.charAt(k)))k++;
			if(k>0)return p.find(-1,num.substring(0,k),true);
		}
		if(rest.startsWith("\"")){
			int close=rest.indexOf('"',1);
			if(close>0)return p.find(-1,rest.substring(1,close),false);
		}
		return p.find(-1,t,false);
	}

	/** A copy of this node and what is in it, with new ids, in the same parent (the same model file, scripts and changes) */
	ONode3D duplicate(){
		Scene3DPart p=part();
		ONode3D copy=copyInto(p,parentId);
		p.changed();
		return copy;
	}
	/** A copy of this node and what is in it, with new ids, in another scene or space (inside its node newParent, 0: none) */
	ONode3D copyTo(Scene3DPart p,int newParent){
		ONode3D copy=copyInto(p,newParent);
		p.changed();
		return copy;
	}
	private ONode3D copyInto(Scene3DPart p,int newParent){
		ONode3D c=new ONode3D(p.shape,kind,p.newNodeId());
		c.name=name; c.parentId=newParent;
		c.position=position.clone(); c.rotation=rotation.clone(); c.scale=scale.clone();
		c.setVisibleInternal(getVisible()); c.pickable=pickable; c.shared.addAll(shared);
		c.behaviorId=behaviorId;
		c.primitive=primitive; c.asset=asset; c.fileName=fileName;
		c.recipe=recipe; c.partKey=partKey; c.open=open; c.orphanScripts=orphanScripts; c.spin=spin; c.pathFrom=pathFrom;
		c.physics=physics; c.collider=collider; c.mass=mass; c.friction=friction; c.bounce=bounce; c.damping=damping;
		c.force=force.clone(); c.torque=torque.clone(); c.joint=joint; c.jointTo=jointTo;
		c.jointPoint=jointPoint==null?null:jointPoint.clone(); c.jointAxis=jointAxis.clone();
		c.jointLimits=jointLimits==null?null:jointLimits.clone(); c.jointMotor=jointMotor==null?null:jointMotor.clone();
		c.jointSpring=jointSpring==null?null:jointSpring.clone(); c.jointBreak=jointBreak==null?null:jointBreak.clone();
		c.collisionGroup=collisionGroup; c.collidesWith=collidesWith;
		c.walk=walk.clone(); c.stepHeight=stepHeight; c.maxSlope=maxSlope;
		c.soundVolume=soundVolume; c.soundRange=soundRange;
		c.pinned=pinned; c.stiffness=stiffness; c.bendStiffness=bendStiffness; c.pressure=pressure; c.thickness=thickness; c.wind=wind.clone();
		if(isScriptMesh()){ c.scriptMesh=scriptMesh().copy(); c.scriptAsset=scriptAsset; c.scriptAssetRevision=!scriptAsset.isEmpty()&&scriptMesh().revision==scriptAssetRevision?c.scriptMesh.revision:-1; }
		c.color=color; c.metallic=metallic; c.roughness=roughness; c.emissive=emissive; c.unlit=unlit; c.doubleSided=doubleSided; c.flat=flat; c.cutout=cutout;
		c.normalTexture=normalTexture; c.occlusionTexture=occlusionTexture; c.emissiveTexture=emissiveTexture;
		c.texture=texture; c.rightTexture=rightTexture; c.textureSmooth=textureSmooth; c.textureRepeat=textureRepeat; c.specular=specular; c.shininess=shininess;
		c.video=video; c.videoSideBySide=videoSideBySide; c.videoPlaying=videoPlaying; c.videoLoop=videoLoop; c.videoVolume=videoVolume;
		c.videoInfo=videoInfo==null?null:videoInfo.clone();
		c.triplanar=triplanar; c.mappingSize=mappingSize; c.flow=flow==null?null:flow.clone(); c.roughnessTexture=roughnessTexture;
		if(emitter!=null)c.emitter.copyFrom(emitter);
		c.orthographic=orthographic; c.fieldOfView=fieldOfView; c.near=near; c.far=far; c.orthoHeight=orthoHeight;
		c.viewRect=viewRect==null?null:viewRect.clone(); c.layer=layer;
		c.followTarget=followTarget; c.followDistance=followDistance; c.followPitch=followPitch; c.followYaw=followYaw;
		c.followDistanceMax=followDistanceMax;
		c.followOffset=followOffset.clone(); c.followBehind=followBehind; c.followLag=followLag.clone(); c.followTurnLag=followTurnLag;
		c.followLookAhead=followLookAhead; c.followDeadzone=followDeadzone; c.followBounds=followBounds==null?null:followBounds.clone();
		c.followAvoid=followAvoid; c.followControl=followControl; c.followTurnSpeed=followTurnSpeed.clone();
		c.blocksCamera=blocksCamera; c.turnToWalk=turnToWalk;
		c.keptAttrs=keptAttrs; c.keptXml=keptXml;
		c.animation=animation; c.animationTime=clipTime(); c.animationSpeed=animationSpeed; c.animationLooping=animationLooping;
		c.animationBlend=animationBlend; c.walkable=walkable; c.obstacle=obstacle; c.walkSpeed=walkSpeed; c.turnSpeed=turnSpeed;
		c.walkRadius=walkRadius; c.walkStride=walkStride; c.walkAnimation=walkAnimation; c.idleAnimation=idleAnimation;
		c.toonSteps=toonSteps; c.outline=outline; c.bakedFrom=bakedFrom; c.shaders=shaders.copy();
		c.expression=expression; c.handPose=handPose; c.gaze=gaze==null?null:gaze.clone(); c.attachBone=attachBone;
		c.pointLight=pointLight; c.spotLight=spotLight; c.innerCone=innerCone; c.outerCone=outerCone; c.fromFile=fromFile; c.lightColor=lightColor; c.intensity=intensity; c.range=range; c.shadows=shadows; c.castsShadow=castsShadow; c.trigger=trigger;
		for(OMaterial3D m:materials.values()){
			OMaterial3D d=c.materialObject(m.slot,true);
			d.color=m.color; d.emissive=m.emissive; d.alpha=m.alpha; d.metallic=m.metallic; d.roughness=m.roughness;
			d.unlit=m.unlit; d.doubleSided=m.doubleSided; d.cutout=m.cutout; d.flat=m.flat;
			d.normalTexture=m.normalTexture; d.occlusionTexture=m.occlusionTexture; d.emissiveTexture=m.emissiveTexture; d.roughnessTexture=m.roughnessTexture;
			d.texture=m.texture; d.rightTexture=m.rightTexture; d.textureSmooth=m.textureSmooth; d.textureRepeat=m.textureRepeat; d.specular=m.specular; d.shininess=m.shininess;
			d.shaders=m.shaders==null?null:m.shaders.copy();
		}
		if(userProps!=null)for(java.util.Map.Entry<String,String> e:userProps.entrySet())c.setUserProp(e.getKey(),e.getValue());
		States.copy(this,c); // (its state and states: STATE-MACHINE-SPEC-ja.md §3.2)
		if(scriptList!=null&&!String.join("",scriptList).isEmpty())c.setScript(String.join("\n",scriptList));
		synchronized(p){ p.nodes.add(c); }
		for(ONode3D child:children())child.copyInto(p,c.id);
		return c;
	}

	/** The stack the node is in */
	OStack stack(){ return scene()!=null&&scene().parent instanceof OCardBase cb?cb.stack:null; }

	/** The model of this node's file, or null (a primitive, or a file that cannot be read) */
	GltfReader.Model model(){
		if(kind!=MODEL||asset.isEmpty())return null;
		GltfReader.Model m=Scene3DAssets.model(stack(),asset);
		if(m!=null&&unnamedSlots){ unnamedSlots=false; for(OMaterial3D x:materials.values())x.named(); }
		return m;
	}
	/** Some material3D was made before the model's file had come (OMaterial3D: named when it is read) */
	boolean unnamedSlots;

	/** The mesh drawn: the file's, or the primitive's (made again when it changed); null when the file cannot be read; a cloth or
	 *  soft body: its own copy where the physics put its points */
	Render3DScene.Mesh mesh(){
		Render3DScene.Mesh m=restMesh();
		float[] sp=softPositions,sn=softNormals;
		if(m==null||sp==null||sp.length!=m.positions.length)return m;
		synchronized(this){
			if(softDrawn==null||softFrom!=m){ softDrawn=m.posable(); softFrom=m; softDrawnRevision=-1; }
			if(softDrawnRevision!=softRevision){
				System.arraycopy(sp,0,softDrawn.positions,0,sp.length);
				System.arraycopy(sn,0,softDrawn.normals,0,sn.length);
				softDrawn.moved();
				softDrawnRevision=softRevision;
			}
			return softDrawn;
		}
	}
	/** Where the physics put a cloth's (or soft body's) vertices and their normals, in the node (null: back at rest) */
	void setSoftShape(float[] positions,float[] normals){
		synchronized(this){
			if(positions==null&&softPositions==null)return;
			softPositions=positions; softNormals=normals; softRevision++;
		}
	}
	boolean hasSoftShape(){ return softPositions!=null; }
	/** The mesh at rest (as mesh() without a cloth's shape) */
	Render3DScene.Mesh restMesh(){
		if(kind!=MODEL)return null;
		if(!asset.isEmpty()){
			GltfReader.Model m=model();
			if(m==null)return null;
			int clip=m.animation==null||animation.isEmpty()?-1:m.animation.clip(animation);
			long now=Scene3DPart.poseTime();
			float bw=blendWeight(now);
			// its expression (shape keys: the property, a timeline's EXPRESSION3D tracks)
			java.util.Map<String,Float> face=m.animation==null||m.expressions.isEmpty()?java.util.Map.of()
				:Expressions3D.current(this,new java.util.ArrayList<>(m.expressions.keySet()));
			if(clip<0&&bw>=1&&face.isEmpty())return m.mesh;
			float t=clipTime(now);
			GltfAnimation.Adjust adjust=Expressions3D.adjust(m,face);
			synchronized(this){
				if(posed==null||posedFrom!=m.mesh){ posed=m.mesh.posable(); posedFrom=m.mesh; posedClip=-2; }
				if(clip!=posedClip||t!=posedTime||bw!=posedBlend||bw<1&&blendStart!=posedBlendStart||!face.equals(posedExpression)){
					if(bw<1)m.animation.pose(blendFrom,blendFromTime,clip,t,bw,posed,adjust); else m.animation.pose(clip,t,posed,adjust);
					posedClip=clip; posedTime=t; posedBlend=bw; posedBlendStart=blendStart; posedExpression=face;
				}
				return posed;
			}
		}
		ScriptMesh sm=scriptMesh();
		if(sm!=null){
			if(scriptDrawn==null||scriptDrawnRevision!=sm.revision){
				Render3DScene.Mesh m=sm.mesh();
				for(int i=0;i<sm.slotCount();i++)m.slots.add(material);
				scriptDrawn=m; scriptDrawnRevision=sm.revision;
			}
			return scriptDrawn;
		}
		if(!recipe.isEmpty()||!partKey.isEmpty()){
			String key=Scene3DPresets.meshKey(this);
			if(presetMesh==null||!key.equals(presetMeshOf)){
				presetMesh=Presets3D.copy(Scene3DPresets.meshOf(this));
				if(presetMesh!=null){
					presetMesh.slots.add(material);
					for(String look:Scene3DPresets.slotLooks(this))presetMesh.slots.add(Scene3DPresets.lookMaterial(look));
				}
				presetMeshOf=key;
				posed=null;
			}
			Presets3D.Made fig=presetMesh==null||!partKey.isEmpty()?null:Scene3DFigures.figure(this);
			if(fig==null)return presetMesh;
			// a figure: posed in its clip, its expression, hands and gaze
			int clip=animation.isEmpty()?-1:fig.rig.clip(animation);
			long now=Scene3DPart.poseTime();
			float t=clipTime(now),bw=blendWeight(now);
			String state=clip+"|"+t+"|"+bw+"|"+expression+"|"+animatedExpressions+"|"+handPose+"|"+(gaze==null?"":java.util.Arrays.toString(gaze)+java.util.Arrays.toString(world()))+"|"+heldBy();
			synchronized(this){
				if(posed==null||posedFrom!=presetMesh){ posed=presetMesh.posable(); posedFrom=presetMesh; posedState=null; }
				if(!state.equals(posedState)){
					if(bw<1)fig.rig.pose(blendFrom,blendFromTime,clip,t,bw,posed,Scene3DFigures.adjust(this,fig,clip,t));
					else fig.rig.pose(clip,t,posed,Scene3DFigures.adjust(this,fig,clip,t));
					posedState=state;
				}
				return posed;
			}
		}
		if(mesh==null||!primitive.equals(meshOf)){
			mesh=sharedPrimitiveMesh(primitive);
			meshOf=primitive;
			mesh.slots.clear(); mesh.slots.add(material);
		}
		return mesh;
	}

	/** A file model's mesh as script meshes write it (read only): its points x,y,z, or its triangles a,b,c[,slot] from 1 */
	private String meshText(boolean points){
		Render3DScene.Mesh m=restMesh();
		if(m==null)return "";
		StringBuilder b=new StringBuilder();
		if(points){
			for(int i=0;i+2<m.positions.length;i+=3){ if(b.length()>0)b.append('\n'); b.append(nums(m.positions[i],m.positions[i+1],m.positions[i+2])); }
		}else for(int t=0;t+2<m.indices.length;t+=3){
			if(t>0)b.append('\n');
			b.append(m.indices[t]+1).append(',').append(m.indices[t+1]+1).append(',').append(m.indices[t+2]+1);
			int slot=m.triangleSlots[t/3];
			if(slot!=0)b.append(',').append(slot+1);
		}
		return b.toString();
	}

	/** The geometry of the primitives made last, by their text: nodes with the same primitive share it (one buffer on the
	 *  graphics card, drawn one after the other without binding it again; one hit-test tree) */
	private static final java.util.LinkedHashMap<String,Render3DScene.Mesh> PRIMITIVES=new java.util.LinkedHashMap<>(64,0.75f,true){
		@Override protected boolean removeEldestEntry(java.util.Map.Entry<String,Render3DScene.Mesh> e){ return size()>256; }
	};
	/** A primitive's mesh of its own (slots, version) on the geometry shared by every node with that text */
	static Render3DScene.Mesh sharedPrimitiveMesh(String text){
		Render3DScene.Mesh shape;
		synchronized(PRIMITIVES){
			shape=PRIMITIVES.get(text);
			if(shape==null){ shape=primitiveMesh(text); PRIMITIVES.put(text,shape); }
		}
		return shape.sharingGeometry();
	}

	/** A primitive's mesh from its text ("box 0.5,1,0.05"); a box when the text is not one */
	static Render3DScene.Mesh primitiveMesh(String text){
		String[] w=text.trim().split("\\s+",2);
		float[] n=numbers(w.length>1?w[1]:"");
		switch(w[0].toLowerCase()){
			case "plane": return Primitives3D.plane(n.length>0?n[0]:1,n.length>1?n[1]:1,n.length>2?n[2]:1,n.length>3?n[3]:1,n.length>4?Math.max(1,(int)n[4]):1);
			case "sphere": return Primitives3D.sphere(n.length>0?n[0]:0.5f,n.length>1?round(n[1]):24,n.length>2?bands(n[2]):12);
			case "cylinder": return Primitives3D.cylinder(n.length>0?n[0]:0.5f,n.length>1?n[1]:0.5f,n.length>2?round(n[2]):24);
			case "capsule": return Primitives3D.capsule(n.length>0?n[0]:0.25f,n.length>1?n[1]:0.5f,n.length>2?round(n[2]):24,n.length>3?bands(n[3]):8);
			default:
				float hx=n.length>0?n[0]:0.5f;
				return Primitives3D.box(hx,n.length>1?n[1]:hx,n.length>2?n[2]:hx,n.length>3?Math.max(1,(int)n[3]):1);
		}
	}
	/** The most pieces round a sphere, cylinder or capsule, and bands from pole to pole (a stack's file cannot ask for millions) */
	static final int MAX_ROUND=512,MAX_BANDS=256;
	private static int round(float v){ return (int)Math.max(3,Math.min(MAX_ROUND,v)); }
	private static int bands(float v){ return (int)Math.max(2,Math.min(MAX_BANDS,v)); }
	/** Refuses a primitive that asks for too many pieces (a script's set of it), as the error a script gets */
	static void checkPieces(String text) throws xTalkException {
		String[] w=text.trim().split("\\s+",2);
		float[] n=numbers(w.length>1?w[1]:"");
		if(n==null)return;
		String k=w[0].toLowerCase(java.util.Locale.ROOT);
		int r=k.equals("sphere")?1:k.equals("cylinder")||k.equals("capsule")?2:-1, b=k.equals("sphere")?2:k.equals("capsule")?3:-1;
		if(r>=0&&n.length>r&&n[r]>MAX_ROUND||b>=0&&n.length>b&&n[b]>MAX_BANDS)
			throw new xTalkException("A {0} can have at most {1} pieces round and {2} bands",k,Integer.toString(MAX_ROUND),Integer.toString(MAX_BANDS));
		if(k.equals("box")&&n.length>3&&n[3]>128||k.equals("plane")&&n.length>4&&n[4]>256)
			throw new xTalkException("A {0} can be split at most {1} times",k,k.equals("box")?"128":"256");
	}
	static boolean isPrimitive(String text){
		String k=text.trim().split("\\s+",2)[0].toLowerCase();
		return k.equals("box")||k.equals("plane")||k.equals("sphere")||k.equals("cylinder")||k.equals("capsule");
	}

	/** How many material slots the model has */
	int slotCount(){
		if(kind!=MODEL)return 0;
		ScriptMesh sm=scriptMesh();
		if(sm!=null)return sm.slotCount();
		if(asset.isEmpty())return recipe.isEmpty()&&partKey.isEmpty()?1:1+Scene3DPresets.slotLooks(this).size();
		GltfReader.Model m=model();
		return m==null?0:m.mesh.slots.size();
	}
	/** A slot's material name in the file, or null when the file has still to come (a web page's later files) */
	String slotNameIfReady(int slot){
		if(kind==MODEL&&!asset.isEmpty()&&!Scene3DAssets.ready(stack(),asset))return null;
		return slotName(slot);
	}
	/** A slot's material name in the file (empty: none) */
	String slotName(int slot){
		if(asset.isEmpty()&&slot>0&&(!recipe.isEmpty()||!partKey.isEmpty())){ java.util.List<String> l=Scene3DPresets.slotLooks(this); return slot-1<l.size()?l.get(slot-1):""; }
		GltfReader.Model m=model();
		return m!=null&&slot>=0&&slot<m.materialNames.size()?m.materialNames.get(slot):"";
	}
	/** A slot's material before this model's changes */
	Render3DScene.Material baseMaterial(int slot){
		if(asset.isEmpty()&&slot>0&&(!recipe.isEmpty()||!partKey.isEmpty())){ // a preset's other slots: their material presets
			java.util.List<String> l=Scene3DPresets.slotLooks(this);
			return slot-1<l.size()?Scene3DPresets.lookMaterial(l.get(slot-1)):Render3DScene.DEFAULT_MATERIAL;
		}
		if(asset.isEmpty()){ updateMaterial(); return material; }
		GltfReader.Model gm=model();
		Render3DScene.Mesh m=gm==null?null:gm.mesh;
		return m!=null&&slot>=0&&slot<m.slots.size()?m.slots.get(slot):Render3DScene.DEFAULT_MATERIAL;
	}
	/** The material3D object of a slot (made when asked for, or when create) */
	OMaterial3D materialObject(int slot,boolean create){
		OMaterial3D m=materials.get(slot);
		if(m==null&&create){ m=new OMaterial3D(this,slot); materials.put(slot,m); }
		return m;
	}
	/** A slot by number (from 1) or material name, or -1 */
	int findSlot(String ref){
		String r=ref.trim();
		int n=slotCount();
		for(int i=0;i<n;i++)if(!slotName(i).isEmpty()&&slotName(i).equalsIgnoreCase(r))return i;
		if(r.matches("[0-9]+")){ int i=Integer.parseInt(r)-1; if(i>=0&&i<n)return i; }
		return -1;
	}
	/** The renderer's per-slot materials with this model's changes, or null when there are none */
	Render3DScene.Material[] overrides(){
		if(materials.isEmpty())return null;
		int n=slotCount();
		Render3DScene.Material[] out=null;
		for(OMaterial3D m:materials.values()){
			if(m.slot>=n||!m.overridesAnything())continue;
			if(out==null)out=new Render3DScene.Material[n];
			out[m.slot]=m.apply(baseMaterial(m.slot));
		}
		return out;
	}
	private static final java.util.Set<String> MATERIAL_PROPERTIES=java.util.Set.of("color","colour","alpha","metallic","roughness","emissive","unlit","doublesided","flat","cutout",
		"texture","righttexture","texturesmooth","texturerepeat","specular","normaltexture","occlusiontexture","emissivetexture","roughnesstexture");

	/** The renderer's material from this node's (colours sRGB → linear) */
	void updateMaterial(){
		Render3DScene.Material m=material;
		m.baseColor=new float[]{lin(color>>16),lin(color>>8),lin(color),(color>>>24)/255f};
		m.metallic=metallic; m.roughness=roughness;
		m.emissive=new float[]{lin(emissive>>16),lin(emissive>>8),lin(emissive)};
		m.unlit=unlit; m.doubleSided=doubleSided; m.flat=flat; m.cutout=cutout; m.cutoff=0.5f;
		m.baseTexture=texture.equals("preset")?Scene3DPresets.presetTexture(this,textureSmooth,textureRepeat):Scene3DTextures.texture(stack(),texture,textureSmooth,textureRepeat);
		m.rightTexture=Scene3DTextures.texture(stack(),rightTexture,textureSmooth,textureRepeat);
		m.normalTexture=Scene3DTextures.texture(stack(),normalTexture,textureSmooth,textureRepeat,NoiseTexture.NORMAL);
		m.occlusionTexture=Scene3DTextures.texture(stack(),occlusionTexture,textureSmooth,textureRepeat,NoiseTexture.OCCLUSION);
		m.emissiveTexture=Scene3DTextures.texture(stack(),emissiveTexture,textureSmooth,textureRepeat);
		m.metallicRoughnessTexture=Scene3DTextures.texture(stack(),roughnessTexture,textureSmooth,textureRepeat,NoiseTexture.ROUGHNESS);
		m.triplanar=triplanar; m.triplanarSize=mappingSize;
		if(flow!=null){ // moving: so far along by the 3D clock (a whole repeat away is the same place)
			double t=GameClock.now()/1e9;
			double ou=t*flow[0],ov=t*flow[1];
			m.uvOffsetU=(float)(ou-Math.floor(ou)); m.uvOffsetV=(float)(ov-Math.floor(ov));
		}else{ m.uvOffsetU=0; m.uvOffsetV=0; }
		// (an emissive map with no emissive colour glows as the picture: glTF multiplies the two)
		if(m.emissiveTexture!=null&&(emissive&0xffffff)==0)m.emissive=new float[]{1,1,1};
		m.specular=specular; m.shininess=shininess;
		Scene3DVideo.apply(this,m); // (its video's pictures in place of the textures once it has them)
		drawnShaders().applyTo(m,stack());
	}
	/** The shader it is drawn with: its own, else the one it takes from the node it is in */
	Scene3DShaders drawnShaders(){
		Scene3DShaders in=inheritedShaders;
		return shaders.chosen()||in==null?shaders:in;
	}
	/**
	 * Works out what each model takes from the nodes it is in (inheritedShaders): the shader of the nearest one that chose one.
	 * One pass with a map per space (a card's and its background's nodes have their own ids), not a parent search per node.
	 */
	static void inheritShaders(java.util.List<ONode3D> nodes){
		java.util.IdentityHashMap<Scene3DPart,java.util.HashMap<Integer,ONode3D>> byId=new java.util.IdentityHashMap<>();
		for(ONode3D n:nodes){ n.inheritedShaders=null; if(n.parentId!=0)byId.computeIfAbsent(n.part(),k->new java.util.HashMap<>()); }
		if(byId.isEmpty())return;
		for(ONode3D n:nodes){ java.util.HashMap<Integer,ONode3D> m=byId.get(n.part()); if(m!=null)m.put(n.id,n); }
		for(ONode3D n:nodes){
			if(n.kind!=MODEL||n.shaders.chosen()||n.parentId==0)continue;
			java.util.HashMap<Integer,ONode3D> m=byId.get(n.part());
			ONode3D up=m.get(n.parentId);
			for(int depth=0;up!=null&&up!=n&&depth<256;depth++){
				if(up.kind==MODEL&&up.shaders.chosen()){ n.inheritedShaders=up.shaders; break; }
				up=up.parentId==0?null:m.get(up.parentId);
			}
		}
	}
	/** A shader it is drawn with (or one of its slots') moves by itself: frames are due */
	boolean movingShader(){
		OStack st=stack();
		if(drawnShaders().moving(st))return true;
		for(OMaterial3D m:materials.values())if(m.shaders!=null&&m.shaders.moving(st))return true;
		return false;
	}
	/** specular as a script reads it: strength,shininess (empty: none) */
	static String specularText(float strength,float shininess){ return strength<0?"":num(strength)+","+num(shininess); }
	/** specular as a script sets it: strength[,shininess] or empty / none; {strength (-1 none), shininess} */
	static float[] specularValue(String p,String v,float shininess) throws xTalkException {
		if(v.isEmpty()||v.equalsIgnoreCase("none"))return new float[]{-1,shininess};
		float[] f=numbers(v);
		if(f==null||f.length<1||f.length>2)throw new xTalkException("specular needs a strength from 0 to 1, and a shininess from 1 to 1000");
		return new float[]{Math.max(0,Math.min(1,f[0])),f.length>1?Math.max(1,Math.min(1000,f[1])):shininess};
	}
	static float lin(int c){ return Shading3D.SRGB_TO_LINEAR[c&255]; }

	// ================================================================== a mesh made by a script (0.2)

	/** No longer a preset's model or part: its parts go (kept only where the author put things in them) */
	void clearPreset(){
		if(!recipe.isEmpty()){
			recipe="";
			Scene3DPresets.syncParts(this,new Presets3D.Made(null));
		}
		partKey=""; open=0; presetMesh=null; presetMeshOf=null;
		if(texture.equals("preset"))texture="";
	}
	/** The recipe set as it is (Scene3DPresets checked it): the model's file or script mesh goes */
	void setRecipeInternal(String canonical){
		recipe=canonical; partKey=""; asset=""; fileName=""; dropScriptMesh(); presetMesh=null; presetMeshOf=null;
	}
	/** A door of a preset's model (it turns by `open`) */
	boolean isHinge(){
		if(partKey.isEmpty())return false;
		Presets3D.Made m=Scene3DPresets.made(this);
		Presets3D.Part part=m==null?null:m.part(partKey);
		return part!=null&&part.hinge;
	}

	/** Whether this model's shape is a script's mesh */
	boolean isScriptMesh(){ return kind==MODEL&&(scriptMesh!=null||!scriptAsset.isEmpty()); }
	/** The script's mesh (read from the stack the first time), or null */
	ScriptMesh scriptMesh(){
		if(scriptMesh==null&&!scriptAsset.isEmpty()){
			byte[] b=Scene3DAssets.bytes(stack(),scriptAsset);
			try{ scriptMesh=b==null?new ScriptMesh():ScriptMesh.fromGlb(b); }
			catch(RuntimeException e){ scriptMesh=new ScriptMesh(); }
			scriptAssetRevision=scriptMesh.revision;
		}
		return scriptMesh;
	}
	/** Makes this model a script's mesh (empty), in place of its primitive or file */
	ScriptMesh makeScriptMesh(){
		if(scriptMesh()==null){ clearPreset(); scriptMesh=new ScriptMesh(); scriptAsset=""; scriptAssetRevision=-1; asset=""; fileName=""; materials.clear(); stopAnimation(); animation=""; }
		return scriptMesh;
	}
	/** bake3D: this model is the mesh now (its recipe or part gone, the recipe kept in bakedFrom) */
	void bakeInto(ScriptMesh sm,String from){
		recipe=""; partKey=""; open=0; presetMesh=null; presetMeshOf=null; posed=null;
		if(texture.equals("preset"))texture="";
		dropScriptMesh();
		scriptMesh=sm; asset=""; fileName=""; materials.clear(); stopAnimation(); animation=""; animationTime=0;
		expression=""; handPose=""; gaze=null;
		if(from!=null&&!from.isEmpty())bakedFrom=from;
		changed();
	}
	private void dropScriptMesh(){ scriptMesh=null; scriptAsset=""; scriptAssetRevision=-1; scriptDrawn=null; }

	private boolean meshProperty(String p,String v) throws xTalkException {
		switch(p){
			case "vertices": makeScriptMesh().setVertices(v); changed(); return true;
			case "triangles": makeScriptMesh().setTriangles(v); changed(); return true;
			case "normals": makeScriptMesh().setNormals(v); changed(); return true;
			case "uvs": makeScriptMesh().setUvs(v); changed(); return true;
		}
		return false;
	}

	/** add vertex x,y,z [normal nx,ny,nz] [uv u,v]: its number */
	int addVertex(float[] p,float[] n,float[] uv) throws xTalkException { int i=makeScriptMesh().addVertex(p,n,uv); changed(); return i; }
	/** add triangle a,b,c[,slot] (from 1): its number */
	int addTriangle(float[] v) throws xTalkException {
		if(v==null||(v.length!=3&&v.length!=4))throw new xTalkException("Use add triangle a,b,c[,slot] to model3D …");
		for(float x:v)if(x!=Math.rint(x))throw new xTalkException("Use add triangle a,b,c[,slot] to model3D …");
		int t=makeScriptMesh().addTriangle((int)v[0]-1,(int)v[1]-1,(int)v[2]-1,v.length==4?(int)v[3]-1:0);
		changed();
		return t;
	}

	/** The model's shape from OBJ text and its MTL (create model3D … from obj …): kept in the stack as a model file is */
	void setObjText(String obj,String mtl) throws xTalkException {
		OStack st=stack();
		try{ asset=Scene3DAssets.importObjText(st,obj,mtl); clearPreset(); }
		catch(IllegalArgumentException e){ throw new xTalkException("Cannot use the model: {0}",ModelError.text(e)); }
		catch(java.io.IOException e){ throw new xTalkException("Cannot keep the model: {0}",String.valueOf(e.getMessage())); }
		fileName=""; materials.clear(); dropScriptMesh(); changed();
	}

	/** The saved .glb of the script mesh (written when it changed); "" when the stack has no folder to keep it in */
	private String saveScriptMesh(){
		ScriptMesh sm=scriptMesh();
		if(sm==null)return "";
		if(sm.revision==scriptAssetRevision&&!scriptAsset.isEmpty())return scriptAsset;
		OStack st=stack();
		if(st==null||st.file==null)return "";
		try{ scriptAsset=Scene3DAssets.store(st,sm.toGlb()); scriptAssetRevision=sm.revision; }
		catch(java.io.IOException e){ return ""; }
		return scriptAsset;
	}

	// ================================================================== animation (0.2)

	/** The file's animations, or null */
	GltfAnimation rig(){
		if(asset.isEmpty())return Scene3DFigures.rig(this); // (a made figure's: Figure3D)
		GltfReader.Model m=model(); return m==null?null:m.animation;
	}
	/** The clips' names, in the file's order */
	java.util.List<String> animationNames(){
		java.util.List<String> out=new ArrayList<>();
		GltfAnimation r=rig();
		if(r!=null)for(GltfAnimation.Clip c:r.clips)out.add(c.name);
		return out;
	}
	/** The current clip's length in seconds (0 when there is none) */
	float animationDuration(){
		GltfAnimation r=rig();
		int c=r==null||animation.isEmpty()?-1:r.clip(animation);
		return c<0?0:r.clips.get(c).duration;
	}
	/** Where in the clip the pose is now, in seconds (a played clip that ran to its end stops there) */
	float clipTime(){ return clipTime(GameClock.now()); }
	/** The same at a time of the 3D clock (Scene3DPart.poseTime; before the clip was started: its start) */
	float clipTime(long now){
		if(!animationPlaying)return animationTime;
		float d=animationDuration();
		double t=playFrom+Math.max(0,now-playStartNanos)/1e9*animationSpeed; // (the 3D clock: still while the card is edited)
		if(d<=0){ animationPlaying=false; animationTime=0; return 0; }
		if(animationLooping)return (float)(((t%d)+d)%d);
		if(animationSpeed>=0?t>=d:t<=0){ animationPlaying=false; animationTime=animationSpeed>=0?d:0; return animationTime; }
		return (float)Math.max(0,Math.min(d,t));
	}
	/** Plays a clip from its start (the end when the speed is below 0); "" the first */
	void playAnimation(String clip,boolean looping) throws xTalkException {
		GltfAnimation r=rig();
		if(r==null||r.clips.isEmpty())throw new xTalkException("This model has no animations");
		// a figure's walk at a speed: "walk speed 1.4" (m/s) plays it as fast as its steps carry it that far
		java.util.regex.Matcher sp=java.util.regex.Pattern.compile("(?i)^(.*?)\\s+speed\\s+(-?[0-9.]+)\\s*$").matcher(clip);
		Float speed=null;
		if(sp.matches()&&r.clip(clip)<0){
			Presets3D.Made fig=Scene3DFigures.figure(this);
			Float pace=fig==null||fig.paces==null?null:fig.paces.get(sp.group(1).trim().toLowerCase(java.util.Locale.ROOT));
			if(pace==null)throw new xTalkException("Only a figure's walk or run has a speed: {0}",clip);
			try{ speed=Float.parseFloat(sp.group(2))/pace; }catch(NumberFormatException e){ throw new xTalkException("A speed is a number: {0}",clip); }
			clip=sp.group(1).trim();
		}
		int c=clip.trim().isEmpty()?0:r.clip(clip);
		if(c<0)throw new xTalkException("No such animation: {0}",clip);
		if(speed!=null)animationSpeed=speed;
		beginBlend();
		animation=r.clips.get(c).name;
		animationLooping=looping;
		startPlaying(animationSpeed>=0?0:r.clips.get(c).duration);
	}
	private void startPlaying(float from){
		playFrom=from; playStartNanos=GameClock.now(); animationPlaying=true;
		scheduleEnd();
		Scene3DPart.playing(this);
		changed();
	}
	/** The animationEnd3D message when a clip played once will reach its end (while the 3D clock stands still, when it goes on) */
	private void scheduleEnd(){
		if(endTimer!=0){ TTalk.cancelTimer(Long.toString(endTimer)); endTimer=0; }
		if(!animationPlaying||animationLooping||animationSpeed==0||GameClock.stopped())return;
		float d=animationDuration(),t=clipTime();
		if(!animationPlaying)return;
		double left=animationSpeed>0?(d-t)/animationSpeed:t/-animationSpeed;
		endTimer=TTalk.sendLater("animationEnd3D "+animation,this,Math.max(1,(long)(left*1e9)));
	}
	/** The 3D clock stopped (the card edited: the clip's end message waits) or goes on again (it is set for the time left) */
	void clockChanged(boolean stopped){
		if(stopped){ if(endTimer!=0){ TTalk.cancelTimer(Long.toString(endTimer)); endTimer=0; } }
		else scheduleEnd();
	}
	/** Stops where it is (the pose stays) */
	void stopAnimation(){
		if(animationPlaying){ animationTime=clipTime(); animationPlaying=false; }
		if(endTimer!=0){ TTalk.cancelTimer(Long.toString(endTimer)); endTimer=0; }
		changed();
	}
	/** Still moving (the tick: a frame is due) */
	boolean animationRunning(){ if(blendWeight()<1)return true; if(!animationPlaying)return false; clipTime(); return animationPlaying; }

	/** A change of clip begins: the pose it is in now is where the blend starts (animationBlend, 3D-RPG-SAMPLE-SPEC-ja.md §4.2) */
	private void beginBlend(){
		GltfAnimation r=animationBlend>0?rig():null;
		if(r==null){ blendFrom=-2; return; }
		int c=animation.isEmpty()?-1:r.clip(animation);
		blendFromTime=clipTime();
		blendFrom=c; blendStart=GameClock.now();
		Scene3DPart.playing(this);
	}
	/** How far the blend has gone, 0 to 1 (1: none under way) */
	float blendWeight(){ return blendWeight(GameClock.now()); }
	float blendWeight(long now){
		if(blendFrom==-2)return 1;
		float w=animationBlend<=0?1:(now-blendStart)/1e9f/animationBlend;
		if(w>=1){ blendFrom=-2; return 1; }
		return Math.max(0,w);
	}

	// ================================================================== walking (Walk3D)

	/** A walk begins: its walk clip, looping, as fast as the walk takes it */
	void walkStarted(Walk3D w){
		if(walkAnimation.isEmpty())return;
		GltfAnimation r=rig();
		int c=r==null?-1:r.clip(walkAnimation);
		if(c<0)return;
		float d=r.clips.get(c).duration;
		float sp=1;
		Presets3D.Made fig=Scene3DFigures.figure(this);
		Float pace=fig==null||fig.paces==null?null:fig.paces.get(r.clips.get(c).name.toLowerCase(java.util.Locale.ROOT));
		if(walkStride>0&&d>0)sp=walkSpeed*d/walkStride;
		else if(pace!=null&&pace>0)sp=walkSpeed/pace;
		boolean same=animationPlaying&&animation.equals(r.clips.get(c).name);
		if(same&&animationSpeed==sp)return;
		if(same){ float t=clipTime(); animationSpeed=sp; startPlaying(t); return; }
		animationSpeed=sp;
		try{ playAnimation(r.clips.get(c).name,true); }catch(xTalkException e){ /* (it has the clip) */ }
	}
	/** A walk ends or is stopped: its idle clip, or at rest when it has only a walk clip */
	void walkStopped(){
		GltfAnimation r=rig();
		if(r==null)return;
		int idle=idleAnimation.isEmpty()?-1:r.clip(idleAnimation);
		if(idle>=0){
			animationSpeed=1;
			try{ playAnimation(r.clips.get(idle).name,true); }catch(xTalkException e){ /* (it has the clip) */ }
		}else if(!walkAnimation.isEmpty()&&animation.equalsIgnoreCase(walkAnimation)){
			stopAnimation(); beginBlend(); animation=""; animationTime=0; animationSpeed=1; changed();
		}
	}
	/** A physics character's walk (m/s along the ground) set by its walk3D, its body told at once */
	void setWalkVelocity(float x,float z){
		walk=new float[]{x,0,z};
		Physics3D.Body b=ScenePhysics3D.bodyOf(this);
		if(b!=null){ b.walk[0]=x; b.walk[1]=0; b.walk[2]=z; if(x!=0||z!=0)b.wake(); }
	}
	/** Turned about Y to face yaw degrees (+Z ahead), where it is */
	void walkTurn(float yaw){ setWorldRotation(Math3D.quatAxisAngle(0,1,0,yaw)); }
	/** Where its walk has taken it: a world place, turned about Y to face yaw degrees (+Z ahead) */
	void walkPlace(float[] at,float yaw){
		setWorldPosition(at);
		setWorldRotation(Math3D.quatAxisAngle(0,1,0,yaw));
	}

	private boolean animationProperty(String p,String v) throws xTalkException {
		switch(p){
			case "animation":{
				stopAnimation();
				beginBlend();
				if(v.isEmpty()){ animation=""; animationTime=0; changed(); return true; }
				GltfAnimation r=rig();
				int c=r==null?-1:r.clip(v);
				if(c<0)throw new xTalkException("No such animation: {0}",v);
				animation=r.clips.get(c).name; animationTime=0; changed(); return true;
			}
			case "animationtime":{
				float t=number(p,v),d=animationDuration();
				t=Math.max(0,d>0?Math.min(d,t):0);
				if(animationPlaying)startPlaying(t); else { animationTime=t; changed(); }
				return true;
			}
			case "animationspeed":{
				float sp=number(p,v);
				if(animationPlaying){ float t=clipTime(); animationSpeed=sp; startPlaying(t); } else animationSpeed=sp;
				return true;
			}
			case "animationlooping":{
				boolean l=bool(p,v);
				if(animationPlaying){ float t=clipTime(); animationLooping=l; startPlaying(t); } else animationLooping=l;
				return true;
			}
			case "animationplaying":{
				boolean play=bool(p,v);
				if(!play){ stopAnimation(); return true; }
				if(animationPlaying)return true;
				if(animation.isEmpty()){ playAnimation("",animationLooping); return true; }
				float t=animationTime,d=animationDuration();
				if(!animationLooping&&(animationSpeed>=0?t>=d:t<=0))t=animationSpeed>=0?0:d; // at the end: from the start again
				startPlaying(t);
				return true;
			}
			case "animations": case "animationduration": throw new xTalkException("{0} cannot be set",p);
			case "expression":{
				java.util.List<String> names=Expressions3D.names(this);
				if(names==null)throw new xTalkException("Only a figure preset or a model with shape keys has an expression");
				String[] bad={null};
				if(Expressions3D.parse(names,v,bad)==null)throw new xTalkException("No such expression: {0}. Use one of: {1}",bad[0],String.join(", ",names));
				expression=v.trim(); changed(); return true;
			}
			case "handpose":{
				Presets3D.Made f=Scene3DFigures.figure(this);
				if(f==null||f.handPoses==null)throw new xTalkException("Only a figure with hands has a handPose");
				String[] bad={null};
				if(Scene3DFigures.handPose(f,v,bad)==null)throw new xTalkException("No such hand pose: {0}. Use one of: {1} (and left, right)",bad[0],String.join(", ",f.handPoses));
				handPose=v.trim(); changed(); return true;
			}
			case "gaze":{
				if(Scene3DFigures.figure(this)==null)throw new xTalkException("Only a figure preset has a gaze");
				gaze=v.isEmpty()?null:numbers(p,v,3); changed(); return true;
			}
			case "expressions": case "handposes": case "bones": throw new xTalkException("{0} cannot be set",p);
		}
		return false;
	}

	// ================================================================== text forms of the values

	static String num(double v){
		if(!Double.isFinite(v))return "0";
		double r=Math.round(v*10000)/10000.0+0.0; // (no "-0")
		if(r==Math.rint(r)&&Math.abs(r)<1e15)return Long.toString((long)r);
		String s=Double.toString(r);
		//(valueOf: the shortest decimal of the double; new BigDecimal(r) wrote its whole binary value, 0.0001 as 0.000100000000000000004792…)
		return s.contains("E")?java.math.BigDecimal.valueOf(r).stripTrailingZeros().toPlainString():s;
	}
	static String nums(float... v){
		StringBuilder b=new StringBuilder();
		for(int i=0;i<v.length;i++){ if(i>0)b.append(','); b.append(num(v[i])); }
		return b.toString();
	}
	/** Every digit a float has (saved values come back the same; num() rounds what scripts see) */
	static String exact(float[] v){
		StringBuilder b=new StringBuilder();
		for(int i=0;i<v.length;i++){
			if(i>0)b.append(',');
			float f=v[i];
			b.append(f==(long)f&&Math.abs(f)<1e9?Long.toString((long)f):Float.toString(f));
		}
		return b.toString();
	}
	static float[] numbers(String text){
		if(text==null||text.trim().isEmpty())return new float[0];
		String[] parts=text.split(",");
		float[] out=new float[parts.length];
		for(int i=0;i<parts.length;i++){
			try{ out[i]=Float.parseFloat(parts[i].trim()); }catch(NumberFormatException e){ return null; }
			if(!Float.isFinite(out[i]))return null;
		}
		return out;
	}
	/** from least to most numbers */
	static float[] numbersOf(String property,String text,int least,int most) throws xTalkException {
		float[] v=numbers(text);
		if(v==null||v.length<least||v.length>most)throw new xTalkException("{0} needs {1} numbers",property,least==most?Integer.toString(least):least+"-"+most);
		return v;
	}
	/** joint limits: a pair in order (min,max); a ball joint's cone alone, or cone,min,max */
	static float[] limitsOf(float[] l){
		if(l.length==2&&l[0]>l[1])return new float[]{l[1],l[0]};
		if(l.length==3&&l[1]>l[2])return new float[]{l[0],l[2],l[1]};
		return l;
	}
	/** collision groups as text: all, none, or the group numbers */
	static String groupsText(int bits){
		if(bits==-1)return "all";
		if(bits==0)return "none";
		StringBuilder b=new StringBuilder();
		for(int i=0;i<32;i++)if((bits&(1<<i))!=0){ if(b.length()>0)b.append(','); b.append(i+1); }
		return b.toString();
	}
	static int groupsOf(String text) throws xTalkException {
		String t=text.trim().toLowerCase(java.util.Locale.ROOT);
		if(t.isEmpty()||t.equals("all"))return -1;
		if(t.equals("none"))return 0;
		int bits=0;
		for(String g:t.split(",")){
			String x=g.trim();
			int n;
			try{ n=Integer.parseInt(x); }catch(NumberFormatException e){ n=0; }
			if(n<1||n>32)throw new xTalkException("collidesWith is all, none or group numbers from 1 to 32");
			bits|=1<<(n-1);
		}
		return bits;
	}

	static float[] numbers(String property,String text,int count) throws xTalkException {
		float[] v=numbers(text);
		if(v==null||v.length!=count)throw new xTalkException("{0} needs {1} numbers",property,count);
		return v;
	}
	static float number(String property,String text) throws xTalkException {
		float[] v=numbers(text);
		if(v==null||v.length!=1)throw new xTalkException("{0} requires a number",property);
		return v[0];
	}
	/** a number above 0 */
	static float positive(String property,String text) throws xTalkException {
		float f=number(property,text);
		if(!(f>0))throw new xTalkException("{0} must be above 0",property);
		return f;
	}
	static boolean bool(String property,String text) throws xTalkException {
		String t=text.trim();
		if(t.equalsIgnoreCase("true"))return true;
		if(t.equalsIgnoreCase("false"))return false;
		throw new xTalkException("{0} must be true or false",property);
	}
	/** A colour as an author types it: r,g,b (0-255), a name, #RGB / #RRGGBB / #AARRGGBB */
	static int colour(String property,String text) throws xTalkException {
		String t=text.trim();
		float[] v=numbers(t);
		if(v!=null&&v.length==3)return 0xff000000|clamp(v[0])<<16|clamp(v[1])<<8|clamp(v[2]);
		java.awt.Color c=OShape.color(t);
		if(c==null)throw new xTalkException("{0} needs a colour (r,g,b)",property);
		return c.getRGB();
	}
	private static int clamp(float v){ return Math.max(0,Math.min(255,Math.round(v))); }
	static String colourText(int argb){ return (argb>>16&255)+","+(argb>>8&255)+","+(argb&255); }

	// ================================================================== HyperTalk properties (§4.2)

	/** The value of a node property, or null when it is not one of these */
	String property(String p){
		sync();
		if(kind==MODEL)Walk3D.catchUp(this); // (a walker read where its walk has taken it)
		if(kind==CAMERA)Follow3D.catchUp(this); // (a camera that follows: where it is now)
		if(emitter!=null&&Emitter3D.PROPERTIES.contains(p))return emitter.property(p);
		switch(p){
			case "nodetype": return KIND_NAMES[kind];
			case "sharedproperties": return String.join(",",shared);
			case "template":{ OBehavior t=OBehavior.of(this); return t==null?"":t.getShortName(); }
			case "behavior": return OBehavior.nameOf(this);
			case "cardvalues":{ // this card's own values (a background's scene), one property a line
				Scene3DPart sp=part();
				OCard cd=sp!=null&&sp.onBackground()&&HZ.stack()!=null?HZ.stack().curCard:null;
				java.util.Map<String,String> own=cd==null||cd.scene3dCard==null?null:cd.scene3dCard.node(scene().id,id);
				if(own==null)return "";
				StringBuilder b=new StringBuilder();
				for(String k:Scene3DCardData.PROPERTIES)if(own.containsKey(k)&&!isShared(k)){ if(b.length()>0)b.append('\n'); b.append(k); }
				return b.toString();
			}
			case "position": case "loc3d": return nums(position);
			case "rotation": return nums(Math3D.eulerFromQuat(rotation));
			case "walkable": return Boolean.toString(walkable);
			case "obstacle": return Boolean.toString(obstacle);
			case "walking": return Boolean.toString(Walk3D.walking(this));
			case "walkspeed": return num(walkSpeed);
			case "turnspeed": return num(turnSpeed);
			case "walkradius": return num(walkRadius);
			case "walkstride": return num(walkStride);
			case "walkanimation": return walkAnimation;
			case "idleanimation": return idleAnimation;
			case "animationblend": return num(animationBlend);
			case "quaternion": return nums(rotation);
			case "transform": return nums(position[0],position[1],position[2],rotation[0],rotation[1],rotation[2],rotation[3]);
			case "scale": return scale[0]==scale[1]&&scale[1]==scale[2]?num(scale[0]):nums(scale);
			case "visible": return Boolean.toString(getVisible());
			case "pickable": return Boolean.toString(pickable);
			case "number": return Integer.toString(part()==null?0:part().numberOf(this));
			case "parent":{ ONode3D up=parentNode(); return up==null?"":up.getShortName(); }
			case "attachbone": return attachBone;
			case "children":{
				StringBuilder b=new StringBuilder();
				for(ONode3D c:children()){ if(b.length()>0)b.append('\n'); b.append(c.getShortName()); }
				return b.toString();
			}
			case "soundvolume": return num(soundVolume);
			case "soundrange": return num(soundRange);
			case "sound3d": return Scene3DSound.soundOf(this);
			case "worldposition": return nums(worldPosition());
			case "worldrotation": return nums(Math3D.eulerFromQuat(worldRotation()));
		}
		if(kind==MODEL&&!asset.isEmpty()&&MATERIAL_PROPERTIES.contains(p))return slotCount()==0?"":materialObject(0,true).property(p);
		if(kind==MODEL)switch(p){
			case "blockscamera": return BLOCKS_NAMES[blocksCamera];
			case "turntowalk": return Boolean.toString(turnToWalk);
			case "physics": return physics;
			case "mass": return num(mass);
			case "friction": return num(friction);
			case "bounce": return num(bounce);
			case "damping": return num(damping);
			case "collider": return collider;
			case "velocity":{ Physics3D.Body b=ScenePhysics3D.bodyOf(this); return b==null?nums(velocity):nums((float)b.velocity[0],(float)b.velocity[1],(float)b.velocity[2]); }
			case "angularvelocity":{ Physics3D.Body b=ScenePhysics3D.bodyOf(this); return b==null?nums(angularVelocity):nums((float)Math.toDegrees(b.spin[0]),(float)Math.toDegrees(b.spin[1]),(float)Math.toDegrees(b.spin[2])); }
			case "awake":{
				Soft3D soft=ScenePhysics3D.softOf(this);
				if(soft!=null)return Boolean.toString(soft.awake);
				Physics3D.Body b=ScenePhysics3D.bodyOf(this); return Boolean.toString(b!=null&&b.type==Physics3D.DYNAMIC&&b.awake);
			}
			case "force": return nums(force);
			case "torque": return nums(torque);
			case "joint": return joint;
			case "jointto": return jointTo;
			case "jointpoint": return jointPoint==null?"":nums(jointPoint);
			case "jointaxis": return nums(jointAxis);
			case "jointlimits": return jointLimits==null?"":nums(jointLimits);
			case "jointmotor": return jointMotor==null?"":nums(jointMotor);
			case "jointspring": return jointSpring==null?"":nums(jointSpring);
			case "jointbreak": return jointBreak==null?"":nums(jointBreak);
			case "collisiongroup": return Integer.toString(collisionGroup);
			case "collideswith": return groupsText(collidesWith);
			case "walk": return nums(walk);
			case "stepheight": return num(stepHeight);
			case "maxslope": return num(maxSlope);
			case "grounded":{ Physics3D.Body b=ScenePhysics3D.bodyOf(this); return Boolean.toString(b!=null&&b.character&&b.grounded); }
			case "pinned": return pinned;
			case "stiffness": return num(stiffness);
			case "bendstiffness": return num(bendStiffness);
			case "pressure": return num(pressure);
			case "thickness": return num(thickness);
			case "wind": return nums(wind);
			case "asset": return asset;
			case "file": return fileName;
			case "materials":{
				StringBuilder b=new StringBuilder();
				for(int i=0;i<slotCount();i++){ if(i>0)b.append('\n'); b.append(slotName(i)); }
				return b.toString();
			}
			case "modelproblem": return asset.isEmpty()||model()!=null?"":String.valueOf(Scene3DAssets.problem(stack(),asset));
			case "primitive": return isScriptMesh()?"mesh":asset.isEmpty()&&recipe.isEmpty()&&partKey.isEmpty()?primitive:"";
			case "recipe": return recipe;
			case "seed":{ Recipe3D r=recipe.isEmpty()?null:Presets3D.recipe(recipe,null); return r==null?"":Long.toString(r.seed); }
			case "preset":{ Recipe3D r=recipe.isEmpty()?null:Presets3D.recipe(recipe,null); return r==null?"":r.kind.id; }
			case "presetpart": return partKey;
			case "open": return isHinge()?num(open):"";
			case "orphanscripts": return orphanScripts;
			case "spin": return num(spin);
			case "path3d":{ Recipe3D r=recipe.isEmpty()?null:Presets3D.recipe(recipe,null); return r==null||r.kind.param("path")==null?"":r.text("path").replace(';','\n'); }
			case "pathfrom3d": return pathFrom;
			case "materialpreset": return "";
			case "vertices": return isScriptMesh()?scriptMesh().verticesText():!asset.isEmpty()?meshText(true):"";
			case "triangles": return isScriptMesh()?scriptMesh().trianglesText():!asset.isEmpty()?meshText(false):"";
			case "normals": return isScriptMesh()?scriptMesh().normalsText():"";
			case "uvs": return isScriptMesh()?scriptMesh().uvsText():"";
			case "color": case "colour": return colourText(color);
			case "alpha": return num((color>>>24)/255.0);
			case "metallic": return num(metallic);
			case "roughness": return num(roughness);
			case "emissive": return colourText(emissive);
			case "unlit": return Boolean.toString(unlit);
			case "doublesided": return Boolean.toString(doubleSided);
			case "flat": return Boolean.toString(flat);
			case "toonsteps": return Integer.toString(toonSteps);
			case "bakedfrom": return bakedFrom;
			case "shader": case "shaderparams": case "shadercolor": return shaders.property(p,stack());
			case "outline": return outline;
			case "cutout": return Boolean.toString(cutout);
			case "texture": return texture;
			case "righttexture": return rightTexture;
			case "video": return video==0?"":Integer.toString(video);
			case "videolayout": return videoSideBySide?"sideBySide":"mono";
			case "videoplaying": return Boolean.toString(videoPlaying);
			case "videoloop": return Boolean.toString(videoLoop);
			case "videovolume": return Integer.toString(videoVolume);
			case "videotime": return num(Scene3DVideo.time(this));
			case "videostate": return Scene3DVideo.state(this);
			case "normaltexture": return normalTexture;
			case "occlusiontexture": return occlusionTexture;
			case "emissivetexture": return emissiveTexture;
			case "texturesmooth": return Boolean.toString(textureSmooth);
			case "texturerepeat": return Boolean.toString(textureRepeat);
			case "mapping": return triplanar?"triplanar":"uv";
			case "mappingsize": return num(mappingSize);
			case "textureflow": return flow==null?"":nums(flow);
			case "roughnesstexture": return roughnessTexture;
			case "specular": return specularText(specular,shininess);
			case "castsshadow": return Boolean.toString(castsShadow);
			case "trigger": return Boolean.toString(trigger);
			case "occupants": return Scene3DTriggers.occupants(this);
			case "animations": return String.join("\n",animationNames());
			case "expression": return expression;
			case "handpose": return handPose;
			case "gaze": return gaze==null?"":nums(gaze);
			case "expressions":{ java.util.List<String> names=Expressions3D.names(this); return names==null?"":String.join("\n",names); }
			case "handposes":{ Presets3D.Made f=Scene3DFigures.figure(this); return f==null||f.handPoses==null?"":String.join("\n",f.handPoses); }
			case "bones":{ Presets3D.Made f=Scene3DFigures.figure(this); return f==null?"":String.join("\n",f.bones); }
			case "animation": return animation;
			case "animationtime": return num(clipTime());
			case "animationspeed": return num(animationSpeed);
			case "animationlooping": return Boolean.toString(animationLooping);
			case "animationplaying": return Boolean.toString(animationRunning());
			case "animationduration": return num(animationDuration());
		}
		if(kind==CAMERA)switch(p){
			case "projection": return orthographic?"orthographic":"perspective";
			case "fieldofview": return num(fieldOfView);
			case "near": return num(near);
			case "far": return num(far);
			case "height": return num(orthoHeight);
			case "rect": case "rectangle": return viewRect==null?"":viewRect[0]+","+viewRect[1]+","+viewRect[2]+","+viewRect[3];
			case "layer": return Integer.toString(layer);
			case "followtarget": return followTarget;
			case "following": return Boolean.toString(Follow3D.following(this));
			case "followdistance": return Float.isNaN(followDistanceMax)?num(followDistance):num(followDistance)+","+num(followDistanceMax);
			case "view": return nums(position)+","+nums(Math3D.eulerFromQuat(rotation))+","+num(fieldOfView);
			case "viewoffset": return nums(viewOffset);
			case "followpitch": return num(followPitch);
			case "followyaw": return num(followYaw);
			case "followoffset": return nums(followOffset);
			case "followbehind": return FollowView3D.BEHIND_NAMES[followBehind];
			case "followlag": return nums(followLag);
			case "followturnlag": return num(followTurnLag);
			case "followlookahead": return num(followLookAhead);
			case "followdeadzone": return num(followDeadzone);
			case "followbounds": return boundsText(followBounds);
			case "followavoid": return Boolean.toString(followAvoid);
			case "followcontrol": return Boolean.toString(followControl);
			case "followturnspeed": return nums(followTurnSpeed);
		}
		if(kind==LIGHT)switch(p){
			case "lighttype": return spotLight?"spot":pointLight?"point":"directional";
			case "innerconeangle": return num(innerCone);
			case "outerconeangle": return num(outerCone);
			case "color": case "colour": return colourText(lightColor);
			case "intensity": return num(intensity);
			case "range": return num(range);
			case "shadows": return Boolean.toString(shadows);
			case "direction": return nums(Math3D.rotate(rotation,new float[]{0,0,-1}));
		}
		return null;
	}

	/** Its turn now as a quaternion, in its parent or in the world (a walker's: where its walk has taken it) */
	float[] turnNow(boolean world){
		sync();
		if(kind==MODEL)Walk3D.catchUp(this);
		if(kind==CAMERA)Follow3D.catchUp(this);
		return (world?worldRotation():rotation).clone();
	}
	/** A tween's turn (Tweens), as set the rotation, quaternion or worldRotation does */
	void tweenTurn(float[] q,boolean world){
		sync();
		if(kind==MODEL)Walk3D.stop(this);
		if(kind==CAMERA)Follow3D.placed(this);
		if(world){ setWorldRotation(q); return; }
		rotation=Math3D.quatNormalize(q); changed();
	}
	/** A tween's position or scale (Tweens), as set the position or scale does, without the text */
	void tweenNumbers(String p,double[] v){
		sync();
		if(p.equals("view")&&v.length==7){
			Follow3D.placed(this);
			position=new float[]{(float)v[0],(float)v[1],(float)v[2]};
			rotation=Math3D.quatFromEuler((float)v[3],(float)v[4],(float)v[5]);
			fieldOfView=(float)Math.max(0.01,Math.min(179.99,v[6]));
			changed(); return;
		}
		if(p.equals("scale")){ float a=(float)v[0]; scale=v.length<3?new float[]{a,a,a}:new float[]{a,(float)v[1],(float)v[2]}; }
		else{ if(kind==MODEL)Walk3D.stop(this); if(kind==CAMERA)Follow3D.placed(this); position=new float[]{(float)v[0],(float)v[1],(float)v[2]}; }
		changed();
	}

	/** Sets a node property; false when it is not one of these */
	boolean setProperty(String p,String value) throws xTalkException {
		sync();
		String v=value.trim();
		if(emitter!=null&&Emitter3D.PROPERTIES.contains(p))return emitter.setProperty(p,v);
		if(emitter!=null&&p.equals("pickable"))throw new xTalkException("An emitter3D is never hit by clicks");
		switch(p){ // (a script that places a walker itself stops its walk)
			case "position","loc3d","rotation","quaternion","transform","worldposition","worldrotation","parent","walk" -> { if(kind==MODEL)Walk3D.stop(this); }
			default -> {}
		}
		switch(p){ // (a script that places a camera that follows sets it aside where it is: FOLLOW-CAMERA-3D-SPEC-ja.md §5)
			case "position","loc3d","rotation","quaternion","transform","worldposition","worldrotation","view" -> { if(kind==CAMERA)Follow3D.placed(this); }
			default -> {}
		}
		if(kind==MODEL)switch(p){
			case "blockscamera":{
				int k=java.util.Arrays.asList(BLOCKS_NAMES).indexOf(v.toLowerCase(java.util.Locale.ROOT));
				if(k<0)throw new xTalkException("blocksCamera is auto, true or false");
				blocksCamera=k; changed(); return true;
			}
			case "turntowalk": turnToWalk=bool(p,v); changed(); return true;
			case "walkable": walkable=bool(p,v); changed(); return true;
			case "obstacle": obstacle=bool(p,v); changed(); return true;
			case "walking":
				if(bool(p,v)){ if(!Walk3D.walking(this))throw new xTalkException("Use walk3D model3D … to … to set it walking"); }
				else Walk3D.stop(this);
				return true;
			case "walkspeed": walkSpeed=positive(p,v); return true;
			case "turnspeed": turnSpeed=positive(p,v); return true;
			case "walkradius": walkRadius=Math.max(0,number(p,v)); return true;
			case "walkstride": walkStride=Math.max(0,number(p,v)); return true;
			case "walkanimation": case "idleanimation":{
				if(!v.isEmpty()){
					GltfAnimation r=rig();
					int c=r==null?-1:r.clip(v);
					if(c<0)throw new xTalkException("No such animation: {0}",v);
					v=r.clips.get(c).name;
				}
				if(p.equals("walkanimation"))walkAnimation=v; else idleAnimation=v;
				return true;
			}
			case "animationblend": animationBlend=Math.max(0,number(p,v)); return true;
		}
		switch(p){
			case "sharedproperties":{
				java.util.TreeSet<String> s=new java.util.TreeSet<>();
				for(String w:v.split(",")){
					String k=w.trim().toLowerCase(java.util.Locale.ROOT);
					if(k.isEmpty())continue;
					if(k.equals("transform")){ s.add("position"); s.add("rotation"); s.add("scale"); continue; }
					if(!java.util.Arrays.asList(Scene3DCardData.PROPERTIES).contains(k))throw new xTalkException("sharedProperties takes position, rotation, scale and visible: {0}",w.trim());
					s.add(k);
				}
				shared.clear(); shared.addAll(s);
				Scene3DPart sp=part(); if(sp!=null)sp.resync();
				changed(); return true;
			}
			case "template":{ // a template3D (its script runs for this node), or empty: none. Its shape stays as it is
				if(v.isEmpty()){ OBehavior.assign(this,null); changed(); return true; }
				String ref=v;
				boolean byId=false;
				String lower=v.toLowerCase(java.util.Locale.ROOT);
				if(lower.startsWith("template3d ")){ ref=v.substring(11).trim(); if(ref.toLowerCase(java.util.Locale.ROOT).startsWith("id ")){ byId=true; ref=ref.substring(3); } }
				if(ref.length()>1&&ref.startsWith("\"")&&ref.endsWith("\""))ref=ref.substring(1,ref.length()-1);
				OBehavior t=Scene3DTemplates.find(stack(),ref,byId);
				if(t==null)throw new xTalkException("No such template3D: {0}",v);
				OBehavior.assign(this,t); changed(); return true;
			}
			case "behavior": OBehavior.setByName(this,v); changed(); return true;
			case "cardvalues":{ // empty: this card shows the background's values again
				if(!v.isEmpty())throw new xTalkException("cardValues can only be set to empty");
				Scene3DPart sp=part(); if(sp!=null)sp.clearCardValues(this);
				return true;
			}
			case "name": name=v; changed(); return true; // (changed: the part's lookup index sees the new name)
			case "position": case "loc3d": position=numbers(p,v,3); changed(); return true;
			case "rotation":{ float[] e=numbers(p,v,3); rotation=Math3D.quatFromEuler(e[0],e[1],e[2]); changed(); return true; }
			case "quaternion": rotation=Math3D.quatNormalize(numbers(p,v,4)); changed(); return true;
			case "transform":{
				float[] t=numbers(p,v,7);
				position=new float[]{t[0],t[1],t[2]}; rotation=Math3D.quatNormalize(new float[]{t[3],t[4],t[5],t[6]});
				changed(); return true;
			}
			case "scale":{
				float[] s=numbers(v);
				if(s!=null&&s.length==1)s=new float[]{s[0],s[0],s[0]};
				if(s==null||s.length!=3)throw new xTalkException("scale needs 1 or 3 numbers");
				scale=s; changed(); return true;
			}
			case "visible": setVisible(bool(p,v)); return true;
			case "pickable": pickable=bool(p,v); changed(); return true; // (changed: the part's last hit test is not kept)
			case "nodetype": throw new xTalkException("nodeType cannot be set");
			case "parent":{
				if(v.isEmpty()||v.equalsIgnoreCase("none")){ setParentNode(null); return true; }
				ONode3D up=nodeNamed(v);
				if(up==null)throw new xTalkException("No such node in this scene: {0}",v);
				setParentNode(up); return true;
			}
			case "attachbone":{
				if(v.isEmpty()){ attachBone=""; changed(); return true; }
				ONode3D up=parentNode();
				if(up==null||!Scene3DFigures.hasBone(up,v))throw new xTalkException("No such bone in the model3D it is in: {0}",v);
				attachBone=Scene3DFigures.figure(up).bones.get(Scene3DFigures.figure(up).bones.indexOf(v)); changed(); up.changed(); return true;
			}
			case "worldposition": setWorldPosition(numbers(p,v,3)); return true;
			case "soundvolume": soundVolume=Math.max(0,Math.min(100,number(p,v))); changed(); return true;
			case "soundrange": soundRange=Math.max(Scene3DSound.NEAR,number(p,v)); changed(); return true;
			case "sound3d": throw new xTalkException("{0} cannot be set",p);
			case "worldrotation":{ float[] e=numbers(p,v,3); setWorldRotation(Math3D.quatFromEuler(e[0],e[1],e[2])); return true; }
			case "children": throw new xTalkException("children cannot be set");
		}
		if(kind==MODEL&&!asset.isEmpty()&&MATERIAL_PROPERTIES.contains(p)){
			// a model from a file: its colour and finish set for every slot at once (material3D sets one)
			for(int i=0;i<slotCount();i++)materialObject(i,true).setProperty(p,value);
			return true;
		}
		if(kind==MODEL)switch(p){
			case "recipe":
				if(v.isEmpty()){ // what it makes stays as a primitive box: the parts go
					clearPreset(); changed(); return true;
				}
				Scene3DPresets.apply(this,v); return true;
			case "seed":{
				if(recipe.isEmpty())throw new xTalkException("The seed is a preset's: this model3D has no recipe");
				long sd;
				try{ sd=Long.parseLong(v.trim()); }catch(NumberFormatException e){ throw new xTalkException("A seed is a whole number"); }
				Recipe3D r=Presets3D.recipe(recipe,null);
				Scene3DPresets.apply(this,r.with(null,sd).canonical()); return true;
			}
			case "preset":
				throw new xTalkException("Set the recipe of a model3D to make it a preset's (set the recipe of model3D 1 to \"room/box\")");
			case "open":{
				if(!isHinge())throw new xTalkException("Only a door of a preset opens");
				open=Math.max(0,Math.min(1,number(p,v)));
				Presets3D.Made m=Scene3DPresets.made(this);
				Presets3D.Part part=m==null?null:m.part(partKey);
				float[] base=part==null?new float[3]:part.rotation;
				rotation=Math3D.quatMul(Math3D.quatFromEuler(base[0],base[1],base[2]),part==null?Math3D.quatAxisAngle(0,1,0,-95*open):part.hingeTurn(open));
				changed(); return true;
			}
			case "orphanscripts": orphanScripts=value; changed(); return true;
			case "spin": spin=number(p,v); if(spin!=0)Scene3DPart.playing(this); changed(); return true;
			case "path3d":{ // a road's, a fence's…: points x,y,z or x,z (on the ground), one a line or separated by ;
				Recipe3D r=recipe.isEmpty()?null:Presets3D.recipe(recipe,null);
				if(r==null||r.kind.param("path")==null)throw new xTalkException("Only a road, rail, fence, wall or river preset has a path3D");
				String pts=value.trim().replace("\r\n",";").replace('\n',';').replace('\r',';');
				if(r.kind.param("path").fit(pts)==null)throw new xTalkException("A path3D is points x,y,z (or x,z on the ground), one a line");
				pathFrom="";
				Scene3DPresets.apply(this,r.with(java.util.Map.of("path",pts),null).canonical()); return true;
			}
			case "pathfrom3d":{
				Recipe3D r=recipe.isEmpty()?null:Presets3D.recipe(recipe,null);
				if(r==null||r.kind.param("path")==null)throw new xTalkException("Only a road, rail, fence, wall or river preset has a path3D");
				if(v.isEmpty()){ pathFrom=""; changed(); return true; }
				OShape sh=Scene3DPresets.shapeNamed(this,v);
				if(sh==null)throw new xTalkException("No such shape: {0}",v);
				String pts=Scene3DPresets.pathOf(this,sh);
				if(pts==null)throw new xTalkException("The shape has no line to follow: {0}",v);
				pathFrom=v; pathFromKey=Scene3DPresets.shapeKey(sh);
				Scene3DPresets.apply(this,r.with(java.util.Map.of("path",pts),null).canonical()); return true;
			}
			case "materialpreset":{
				if(MaterialPresets3D.look(v)==null)throw new xTalkException("No such material preset: {0}. Use one of: {1}",v,String.join(", ",MaterialPresets3D.ids()));
				if(!asset.isEmpty()){ for(int i=0;i<slotCount();i++)materialObject(i,true).setProperty("preset",v); return true; }
				Scene3DPresets.lookInto(this,v); changed(); return true;
			}
			case "primitive":
				if(!isPrimitive(v))throw new xTalkException("primitive must be box, plane, sphere, cylinder or capsule (with its sizes)");
				checkPieces(v);
				clearPreset();
				primitive=v; asset=""; fileName=""; materials.clear(); dropScriptMesh(); changed(); return true;
			case "file":{
				OStack st=stack();
				if(st==null||st.file==null)throw new xTalkException("The stack has no folder to keep the model in");
				java.io.File f=Scene3DAssets.scriptFile(st,v);
				if(!UiHost.get().allowScriptFile(f,"READ"))throw new xTalkException("File access was denied: {0}",f.getPath());
				useFile(f);
				return true;
			}
			case "asset":{
				if(v.isEmpty()){ asset=""; fileName=""; materials.clear(); dropScriptMesh(); changed(); return true; }
				clearPreset();
				if(!v.startsWith(Scene3DAssets.FOLDER)||v.contains("..")||!v.endsWith(".glb"))throw new xTalkException("No such model in the stack: {0}",v);
				if(Scene3DAssets.model(stack(),v)==null)throw new xTalkException("Cannot use the model: {0}",String.valueOf(Scene3DAssets.problem(stack(),v)));
				if(!v.equals(asset)){ asset=v; materials.clear(); }
				dropScriptMesh();
				changed(); return true;
			}
			case "color": case "colour": color=(color&0xff000000)|(colour(p,v)&0xffffff); changed(); return true;
			case "alpha":{ float a=Math.max(0,Math.min(1,number(p,v))); color=(color&0xffffff)|Math.round(a*255)<<24; changed(); return true; }
			case "metallic": metallic=Math.max(0,Math.min(1,number(p,v))); changed(); return true;
			case "roughness": roughness=Math.max(0,Math.min(1,number(p,v))); changed(); return true;
			case "emissive": emissive=colour(p,v); changed(); return true;
			case "unlit": unlit=bool(p,v); changed(); return true;
			case "doublesided": doubleSided=bool(p,v); changed(); return true;
			case "flat": flat=bool(p,v); changed(); return true;
			case "bakedfrom": throw new xTalkException("{0} cannot be set",p);
			case "toonsteps":{ float s=number(p,v); toonSteps=Math.max(0,Math.min(8,Math.round(s))); changed(); return true; }
			case "shader": case "shaderparams": case "shadercolor": case "shadercolour":
				shaders.setProperty(p,value,stack());
				if(movingShader())Scene3DPart.playing(this);
				changed(); return true;
			case "outline":{
				if(!v.isEmpty()&&Scene3DFigures.outline(v)==null)throw new xTalkException("An outline is a width in metres (above 0), and maybe a colour: 0.01, 0,0,0");
				outline=v; changed(); return true;
			}
			case "cutout": cutout=bool(p,v); changed(); return true;
			case "texture":{ String t=Scene3DTextures.canonical(stack(),value); texture=t.equals("none")?"":t; changed(); return true; }
			case "righttexture":{ String t=Scene3DTextures.canonical(stack(),value); rightTexture=t.equals("none")?"":t; changed(); return true; }
			case "video":{
				OStack st=stack();
				int id=Scene3DVideo.resource(st,v);
				if(id<0)throw new xTalkException("No MP4 named {0} in this stack",v);
				if(id!=video){ video=id; videoInfo=id==0?null:UiHost.get().videoInfo(st,id); }
				changed(); return true;
			}
			case "videolayout":
				if(v.equalsIgnoreCase("sidebyside")||v.equalsIgnoreCase("side by side"))videoSideBySide=true;
				else if(v.equalsIgnoreCase("mono")||v.isEmpty())videoSideBySide=false;
				else throw new xTalkException("videoLayout is mono or sideBySide");
				changed(); return true;
			case "videoplaying": videoPlaying=bool(p,v); changed(); return true;
			case "videoloop": videoLoop=bool(p,v); changed(); return true;
			case "videovolume":{ float f=number(p,v); videoVolume=Math.max(0,Math.min(100,Math.round(f))); changed(); return true; }
			case "videotime":{ float f=number(p,v); videoSeek=Math.max(0,f); changed(); return true; }
			case "videostate": throw new xTalkException("{0} cannot be set",p);
			case "normaltexture":{ String t=Scene3DTextures.canonical(stack(),value); normalTexture=t.equals("none")?"":t; changed(); return true; }
			case "occlusiontexture":{ String t=Scene3DTextures.canonical(stack(),value); occlusionTexture=t.equals("none")?"":t; changed(); return true; }
			case "emissivetexture":{ String t=Scene3DTextures.canonical(stack(),value); emissiveTexture=t.equals("none")?"":t; changed(); return true; }
			case "texturesmooth": textureSmooth=bool(p,v); changed(); return true;
			case "texturerepeat": textureRepeat=bool(p,v); changed(); return true;
			case "mapping":
				if(v.equalsIgnoreCase("triplanar"))triplanar=true;
				else if(v.equalsIgnoreCase("uv")||v.isEmpty())triplanar=false;
				else throw new xTalkException("mapping is uv or triplanar");
				changed(); return true;
			case "mappingsize": mappingSize=Math.max(0.01f,number(p,v)); changed(); return true;
			case "textureflow":{
				if(v.isEmpty()||v.equalsIgnoreCase("none")){ flow=null; changed(); return true; }
				float[] f=numbers(p,v,2);
				flow=f[0]==0&&f[1]==0?null:f;
				if(flow!=null)Scene3DPart.playing(this);
				changed(); return true;
			}
			case "roughnesstexture":{ String t=Scene3DTextures.canonical(stack(),value); roughnessTexture=t.equals("none")?"":t; changed(); return true; }
			case "specular":{ float[] sp=specularValue(p,v,shininess); specular=sp[0]; shininess=sp[1]; changed(); return true; }
			case "castsshadow": castsShadow=bool(p,v); changed(); return true;
			case "trigger": trigger=bool(p,v); changed(); return true;
			case "physics":{
				String t=v.toLowerCase(java.util.Locale.ROOT);
				if(!PHYSICS.contains(t))throw new xTalkException("physics is none, static, dynamic, kinematic, character, cloth or soft");
				physics=t; changed(); return true;
			}
			case "mass": mass=Math.max(0.0001f,number(p,v)); changed(); return true;
			case "friction": friction=Math.max(0,number(p,v)); changed(); return true;
			case "bounce": bounce=Math.max(0,Math.min(1,number(p,v))); changed(); return true;
			case "damping": damping=Math.max(0,number(p,v)); changed(); return true;
			case "collider":{
				String c=v.isEmpty()?"auto":v;
				for(String part:c.split(";")){
					String w0=part.trim().split(" ",2)[0].toLowerCase(java.util.Locale.ROOT);
					if(!w0.equals("auto")&&!w0.equals("box")&&!w0.equals("sphere")&&!w0.equals("capsule")&&!w0.equals("hull")&&!w0.equals("mesh"))
						throw new xTalkException("collider is auto, box hx,hy,hz, sphere r, capsule r,halfHeight, hull or mesh");
					//its sizes (before " at x,y,z"): none below 0 (a negative box or radius gave the physics a negative mass)
					String sizes=part.trim().split(" ",2).length>1?part.trim().split(" ",2)[1]:"";
					int atAt=sizes.toLowerCase(java.util.Locale.ROOT).indexOf(" at ");
					if(sizes.toLowerCase(java.util.Locale.ROOT).startsWith("at "))sizes="";
					else if(atAt>=0)sizes=sizes.substring(0,atAt);
					float[] nums=numbers(sizes);
					if(nums!=null)for(float f:nums)if(f<0||!Float.isFinite(f))throw new xTalkException("A collider's sizes cannot be below 0: {0}",part.trim());
				}
				collider=c; changed(); return true;
			}
			case "velocity":{
				velocity=numbers(p,v,3);
				Physics3D.Body b=ScenePhysics3D.bodyOf(this);
				if(b!=null){ for(int k=0;k<3;k++)b.velocity[k]=velocity[k]; b.wake(); }
				return true;
			}
			case "angularvelocity":{
				angularVelocity=numbers(p,v,3);
				Physics3D.Body b=ScenePhysics3D.bodyOf(this);
				if(b!=null){ for(int k=0;k<3;k++)b.spin[k]=Math.toRadians(angularVelocity[k]); b.wake(); }
				return true;
			}
			case "force": force=v.isEmpty()?new float[3]:numbers(p,v,3); changed(); return true;
			case "torque": torque=v.isEmpty()?new float[3]:numbers(p,v,3); changed(); return true;
			case "joint":{
				String t=v.isEmpty()?"none":v.toLowerCase(java.util.Locale.ROOT);
				if(!java.util.List.of("none","fixed","hinge","ball","slider","distance").contains(t))
					throw new xTalkException("joint is none, fixed, hinge, ball, slider or distance");
				joint=t; changed(); return true;
			}
			case "jointto":{
				if(!v.isEmpty()&&nodeNamed(v)==null)throw new xTalkException("No such node in this scene: {0}",v);
				if(!v.isEmpty()&&nodeNamed(v)==this)throw new xTalkException("A node cannot be joined to itself");
				jointTo=v; changed(); return true;
			}
			case "jointpoint": jointPoint=v.isEmpty()?null:numbers(p,v,3); changed(); return true;
			case "jointlimits":{ jointLimits=v.isEmpty()?null:limitsOf(numbersOf(p,v,1,3)); changed(); return true; }
			case "jointmotor":{
				float[] m=v.isEmpty()?null:numbersOf(p,v,2,4);
				if(m!=null&&m.length==3)throw new xTalkException("jointMotor is speed,most (or x,y,z,most for a ball joint)");
				if(m!=null)m[m.length-1]=Math.max(0,m[m.length-1]);
				jointMotor=m; changed(); return true;
			}
			case "jointspring":{
				float[] f=v.isEmpty()?null:numbersOf(p,v,1,2);
				if(f!=null){ f=new float[]{Math.max(0,f[0]),f.length>1?Math.max(0,f[1]):0.7f}; if(f[0]==0)f=null; }
				jointSpring=f; changed(); return true;
			}
			case "jointbreak":{
				float[] f=v.isEmpty()?null:numbersOf(p,v,1,2);
				if(f!=null){ f=new float[]{Math.max(0,f[0]),f.length>1?Math.max(0,f[1]):0}; if(f[0]==0&&f[1]==0)f=null; }
				jointBreak=f; changed(); return true;
			}
			case "collisiongroup":{
				float g=number(p,v);
				if(g!=Math.rint(g)||g<1||g>32)throw new xTalkException("collisionGroup is a number from 1 to 32");
				collisionGroup=(int)g; changed(); return true;
			}
			case "collideswith": collidesWith=groupsOf(v); changed(); return true;
			case "walk":{ walk=v.isEmpty()?new float[3]:numbers(p,v,3); Physics3D.Body b=ScenePhysics3D.bodyOf(this); if(b!=null){ for(int k=0;k<3;k++)b.walk[k]=walk[k]; b.wake(); } return true; }
			case "stepheight": stepHeight=Math.max(0,number(p,v)); changed(); return true;
			case "maxslope": maxSlope=Math.max(0,Math.min(89,number(p,v))); changed(); return true;
			case "grounded": throw new xTalkException("{0} cannot be set",p);
			case "pinned":{
				if(!Soft3D.pinnedTextOk(v))throw new xTalkException("pinned is none, sides (top, bottom, left, right, front, back), corners or vertex numbers");
				pinned=v.trim(); changed(); return true;
			}
			case "stiffness": stiffness=Math.max(0,Math.min(1,number(p,v))); changed(); return true;
			case "bendstiffness": bendStiffness=Math.max(0,Math.min(1,number(p,v))); changed(); return true;
			case "pressure": pressure=Math.max(0,Math.min(10,number(p,v))); changed(); return true;
			case "thickness": thickness=Math.max(0.001f,Math.min(1,number(p,v))); changed(); return true;
			case "wind": wind=v.isEmpty()?new float[3]:numbers(p,v,3); changed(); return true;
			case "jointaxis":{ float[] a=numbers(p,v,3); if(Math.abs(a[0])+Math.abs(a[1])+Math.abs(a[2])==0)throw new xTalkException("jointAxis needs a direction"); jointAxis=a; changed(); return true; }
			case "awake":{
				Physics3D.Body b=ScenePhysics3D.bodyOf(this);
				if(b!=null){ if(bool(p,v))b.wake(); else if(b.type==Physics3D.DYNAMIC){ b.awake=false; b.velocity=new double[3]; b.spin=new double[3]; } }
				Soft3D soft=ScenePhysics3D.softOf(this);
				if(soft!=null){ if(bool(p,v))soft.wake(); else soft.awake=false; }
				return true;
			}
			case "occupants": throw new xTalkException("{0} cannot be set",p);
		}
		if(kind==MODEL&&animationProperty(p,v))return true;
		if(kind==MODEL&&meshProperty(p,v))return true;
		if(kind==CAMERA)switch(p){
			case "projection":
				if(v.equalsIgnoreCase("perspective"))orthographic=false;
				else if(v.equalsIgnoreCase("orthographic"))orthographic=true;
				else throw new xTalkException("projection must be perspective or orthographic");
				changed(); return true;
			case "fieldofview":{ float f=number(p,v); if(f<=0||f>=180)throw new xTalkException("fieldOfView must be between 0 and 180"); fieldOfView=f; changed(); return true; }
			case "view":{ // x,y,z, the rotation's degrees and the field of view at once (FOLLOW-CAMERA-3D-SPEC-ja.md §3.5)
				float[] f=numbers(p,v,7);
				if(f[6]<=0||f[6]>=180)throw new xTalkException("fieldOfView must be between 0 and 180");
				position=new float[]{f[0],f[1],f[2]}; rotation=Math3D.quatFromEuler(f[3],f[4],f[5]); fieldOfView=f[6];
				changed(); return true;
			}
			case "viewoffset":{ // what the picture alone is moved by (not kept: the stack is not changed by it)
				float[] f=v.isEmpty()?new float[7]:numbers(p,v,7);
				if(java.util.Arrays.equals(f,viewOffset))return true;
				viewOffset=f;
				Scene3DPart sp=part();
				if(sp!=null){ sp.nodeChanged(this); sp.changedQuietly(); }
				return true;
			}
			case "near":{ float f=number(p,v); if(f<=0)throw new xTalkException("near must be more than 0"); near=f; changed(); return true; }
			case "far": far=number(p,v); changed(); return true;
			case "height":{ float f=number(p,v); if(f<=0)throw new xTalkException("height must be more than 0"); orthoHeight=f; changed(); return true; }
			case "rect": case "rectangle":{
				if(v.isEmpty()){ viewRect=null; changed(); return true; }
				float[] f=numbers(p,v,4);
				int l=Math.round(Math.min(f[0],f[2])),t=Math.round(Math.min(f[1],f[3])),r=Math.round(Math.max(f[0],f[2])),b=Math.round(Math.max(f[1],f[3]));
				if(r-l<1||b-t<1)throw new xTalkException("A camera's rect must be at least 1 pixel wide and high");
				viewRect=new int[]{l,t,r,b}; changed(); return true;
			}
			case "layer": layer=Math.round(number(p,v)); changed(); return true;
		}
		if(kind==CAMERA&&followProperty(p,v))return true;
		if(kind==LIGHT)switch(p){
			case "lighttype":
				if(v.equalsIgnoreCase("point")){ pointLight=true; spotLight=false; }
				else if(v.equalsIgnoreCase("spot")){ pointLight=true; spotLight=true; }
				else if(v.equalsIgnoreCase("directional")){ pointLight=false; spotLight=false; }
				else throw new xTalkException("lightType must be directional, point or spot");
				changed(); return true;
			case "color": case "colour": lightColor=colour(p,v); changed(); return true;
			case "intensity": intensity=Math.max(0,number(p,v)); changed(); return true;
			case "range": range=Math.max(0,number(p,v)); changed(); return true;
			case "innerconeangle": innerCone=Math.max(0,Math.min(90,number(p,v))); if(innerCone>outerCone)outerCone=innerCone; changed(); return true;
			case "outerconeangle": outerCone=Math.max(0.1f,Math.min(90,number(p,v))); if(innerCone>outerCone)innerCone=outerCone; changed(); return true;
			case "shadows": shadows=bool(p,v); changed(); return true;
			case "direction":{
				float[] d=numbers(p,v,3);
				rotation=Math3D.quatLookAt(new float[]{0,0,0},d); changed(); return true;
			}
		}
		return false;
	}

	/** The file's punctual lights (glTF KHR_lights_punctual) and its cameras as light3D and camera3D nodes inside this model,
	 *  placed as in the file, so they move with it; those an earlier file made go first. */
	/** The model made from a file (a model the stack keeps, assets/3d): what set the file to … does once the file may be read */
	void useFile(java.io.File f) throws xTalkException {
		OStack st=stack();
		if(st==null||st.file==null)throw new xTalkException("The stack has no folder to keep the model in");
		try{ asset=Scene3DAssets.importFile(st,f); clearPreset(); }
		catch(IllegalArgumentException e){ throw new xTalkException("Cannot use the model: {0}",ModelError.text(e)); }
		catch(java.io.IOException e){ throw new xTalkException("Cannot read the model: {0}",String.valueOf(e.getMessage())); }
		fileName=f.getName(); materials.clear(); dropScriptMesh(); lightsFromFile(); changed();
	}

	void lightsFromFile(){
		OShape sc=scene();
		if(sc==null||sc.scene3d==null)return;
		for(ONode3D c:children())if((c.kind==LIGHT||c.kind==CAMERA)&&c.fromFile)sc.scene3d.removeNode(c);
		GltfReader.Model m=model();
		if(m==null)return;
		for(GltfReader.Camera fc:m.cameras){
			ONode3D n=sc.scene3d.addNode(CAMERA,fc.name==null?"":fc.name);
			n.parentId=id; n.fromFile=true;
			n.orthographic=fc.orthographic;
			if(fc.orthographic)n.orthoHeight=Math.max(1e-3f,2*fc.ymag);
			else n.fieldOfView=Math.max(1,Math.min(179,(float)Math.toDegrees(fc.yfov)));
			n.near=Math.max(1e-4f,fc.near);
			n.far=fc.far>n.near?fc.far:1000;
			n.position=fc.position.clone();
			n.rotation=fc.rotation.clone();
		}
		for(GltfReader.Light l:m.lights){
			ONode3D n=sc.scene3d.addNode(LIGHT,l.name==null?"":l.name);
			n.parentId=id; n.fromFile=true;
			n.pointLight=!"directional".equals(l.type);
			n.spotLight="spot".equals(l.type);
			if(n.spotLight){ n.innerCone=(float)Math.toDegrees(l.innerCone); n.outerCone=(float)Math.toDegrees(l.outerCone); }
			float[] c=l.color==null||l.color.length<3?new float[]{1,1,1}:l.color;
			n.lightColor=0xff000000|Shading3D.toSrgbByte(Math.min(1,c[0]))<<16|Shading3D.toSrgbByte(Math.min(1,c[1]))<<8|Shading3D.toSrgbByte(Math.min(1,c[2]));
			n.intensity=Math.max(0,l.intensity); n.range=Math.max(0,l.range);
			n.position=l.position.clone();
			if(!n.pointLight||n.spotLight)n.rotation=Math3D.quatLookAt(new float[]{0,0,0},l.direction);
		}
	}

	/** What the renderer draws: the mesh with its outline (when it has one), its materials toon or flat in every slot */
	void toRender(Render3DScene.Node r){
		r.mesh=mesh(); r.overrides=overrides();
		boolean wideFlat=flat&&!recipe.isEmpty();
		Scene3DShaders shaders=drawnShaders();
		if((toonSteps>0||wideFlat||shaders.chosen())&&r.mesh!=null){
			OStack st=stack();
			String key=toonSteps+"|"+wideFlat+"|"+shaders.key(st);
			if(!key.equals(wideKey)){ wideMaterials.clear(); wideKey=key; }
			int n=r.mesh.slots.size();
			if(wideMaterials.size()>n)wideMaterials.clear(); // (left from a mesh it no longer has)
			Render3DScene.Material[] made=r.overrides; // (a material3D's changes: made afresh each frame, so never kept)
			Render3DScene.Material[] o=new Render3DScene.Material[n];
			for(int i=0;i<n;i++){
				Render3DScene.Material src=r.material(i);
				if(src==null||src.sky||src.unlit&&!shaders.chosen()){ o[i]=src; continue; }
				Render3DScene.Material w=wideMaterials.get(src);
				if(w==null||w.version!=src.version||src==material){ // (its own material is written afresh each frame: updateMaterial)
					w=src.copy(); w.version=src.version;
					if(!src.unlit)w.toonSteps=toonSteps;
					w.flat=src.flat||wideFlat;
					if(src.shader<0)shaders.applyTo(w,st); // (a slot's own shader, from its material3D, wins)
					if(made==null||i>=made.length||made[i]!=src)wideMaterials.put(src,w);
				}
				o[i]=w;
			}
			r.overrides=o;
		}
		String line=outline.isEmpty()?toonOutline():outline;
		float[] ol=Scene3DFigures.outline(line);
		if(ol!=null&&r.mesh!=null){
			String key=line;
			Render3DScene.Mesh m=r.mesh;
			if(outlined==null||outlinedFrom!=m||!key.equals(outlinedKey)||outlined.vertexCount()!=m.vertexCount()*2||!Scene3DFigures.outlineFits(r,outlinedLeftOut)){
				outlined=Scene3DFigures.withOutline(m,r,ol[0],Scene3DFigures.outlineMaterial((int)ol[1]<<16|(int)ol[2]<<8|(int)ol[3]));
				outlinedFrom=m; outlinedVersion=m.version; outlinedKey=key; outlinedLeftOut=Scene3DFigures.outlineLeftOut(r);
			}else if(outlinedVersion!=m.version){ // (posed again: the same mesh moved, its outline follows in place)
				Scene3DFigures.reposeOutline(m,outlined,ol[0]);
				outlinedVersion=m.version;
			}
			r.mesh=outlined;
		}
	}
	/** The outline a shader with an outline parameter (toon, watercolor) gives a model with none of its own (the stack's
	 *  default shader when it chose none): "" when its shader has none or the width is 0 */
	String toonOutline(){
		int sh;float[] p;
		Scene3DShaders own=drawnShaders();
		if(own.chosen()){ OStack st=stack(); sh=own.drawnId(st); p=own.drawnParams(st); }
		else{ OStack st=stack(); Look3D l=st!=null?st.look3D:Look3D.DEFAULT; sh=l.shader; p=l.shaderParams; }
		int at=sh>=0?java.util.Arrays.asList(Shaders3D.paramNames(sh)).indexOf("outline"):-1;
		if(at<0)return "";
		float w=Shaders3D.params(sh,p)[at];
		return w>0?num(w)+", 25,25,35":"";
	}
	/** Held at a figure's bone (attach3D): placed in the figure, at the bone's grip, not turned */
	void attachTo(ONode3D figure,String bone) throws xTalkException {
		if(figure==this||figure.isOrIsInside(this))throw new xTalkException("A node cannot be attached to itself or to what is in it");
		setParentNode(figure);
		attachBone=Scene3DFigures.figure(figure).bones.get(Scene3DFigures.figure(figure).bones.indexOf(bone));
		position=new float[3]; rotation=Math3D.quatIdentity();
		changed(); figure.changed();
	}
	/** Turns the node toward a point (lookAt) */
	void lookAt(float[] target){
		if(kind==CAMERA)Follow3D.placed(this);
		rotation=Math3D.quatLookAt(position,target);
		changed();
	}

	// ================================================================== following (a camera3D: FOLLOW-CAMERA-3D-SPEC-ja.md §3.1)

	/** Sets one of a camera's follow… properties; false when p is not one */
	private boolean followProperty(String p,String v) throws xTalkException {
		switch(p){
			case "followtarget":{
				String t=v;
				if(t.length()>1&&t.startsWith("\"")&&t.endsWith("\"")&&t.indexOf('"',1)==t.length()-1)t=t.substring(1,t.length()-1).trim();
				// (several, one a line: it shows them all, §3.6)
				StringBuilder all=new StringBuilder();
				for(String line:t.split("\r\n|\r|\n")){
					String one=line.trim();
					if(one.length()>1&&one.startsWith("\"")&&one.endsWith("\"")&&one.indexOf('"',1)==one.length()-1)one=one.substring(1,one.length()-1).trim();
					if(one.isEmpty())continue;
					if(one.indexOf(',')>=0&&Follow3D.point(one)==null&&!one.contains("\""))throw new xTalkException("followTarget is 3D objects or points x,y,z, one a line");
					if(nodeNamed(one)==this)throw new xTalkException("A camera3D cannot follow itself");
					if(all.length()>0)all.append('\n');
					all.append(one);
				}
				t=all.toString();
				String was=followTarget;
				followTarget=t;
				Follow3D.targetSet(this,was,t);
				if(!t.isEmpty())Tweens.wasSet(this,"transform"); // (a tween that places it would set it aside again: the later one has it)
				return true;
			}
			case "following":{ boolean on=bool(p,v); if(on&&!followTarget.isEmpty())Tweens.wasSet(this,"transform"); Follow3D.setFollowing(this,on); return true; }
			case "followdistance":{ // how far; with a second number, how far it may go to show all it follows (§3.6)
				float[] f=numbers(v);
				if(f==null||f.length<1||f.length>2)throw new xTalkException("followDistance is a distance, or the nearest and the furthest (m)");
				for(float x:f)if(!(x>=0))throw new xTalkException("{0} cannot be below 0","followDistance");
				followDistance=f.length==2?Math.min(f[0],f[1]):f[0];
				followDistanceMax=f.length==2?Math.max(f[0],f[1]):Float.NaN;
				return true;
			}
			case "followpitch":{ float f=number("followPitch",v); if(f<-90||f>90)throw new xTalkException("followPitch is -90 to 90"); followPitch=f; return true; }
			case "followyaw": followYaw=number("followYaw",v); Follow3D.controlSet(this); return true;
			case "followoffset": followOffset=numbers("followOffset",v,3); return true;
			case "followbehind":{
				int k=java.util.Arrays.asList(FollowView3D.BEHIND_NAMES).indexOf(v.toLowerCase(java.util.Locale.ROOT));
				if(k<0)throw new xTalkException("followBehind is none, moving or front");
				followBehind=k; return true;
			}
			case "followlag":{
				float[] f=numbersOf("followLag",v,1,2);
				for(float x:f)if(!(x>=0&&x<=0.99f))throw new xTalkException("followLag is 0 to 0.99");
				followLag=f; return true;
			}
			case "followturnlag":{ float f=number("followTurnLag",v); if(!(f>=0&&f<=0.99f))throw new xTalkException("followTurnLag is 0 to 0.99"); followTurnLag=f; return true; }
			case "followlookahead":{ float f=number("followLookAhead",v); if(f<0)throw new xTalkException("{0} cannot be below 0","followLookAhead"); followLookAhead=f; return true; }
			case "followdeadzone":{ float f=number("followDeadzone",v); if(f<0)throw new xTalkException("{0} cannot be below 0","followDeadzone"); followDeadzone=f; return true; }
			case "followbounds":{
				float[] b=boundsOf(v);
				if(b==null)throw new xTalkException("followBounds is x1,y1,z1,x2,y2,z2 (an item left empty: no edge that way)");
				followBounds=b.length==0?null:b; return true;
			}
			case "followavoid": followAvoid=bool(p,v); return true;
			case "followcontrol": followControl=bool(p,v); Follow3D.controlSet(this); return true;
			case "followturnspeed":{ float[] f=numbersOf("followTurnSpeed",v,1,2); followTurnSpeed=f.length==2?f:new float[]{f[0],f[0]}; return true; }
		}
		return false;
	}
	/** followBounds from its text: six items, each a number or empty (NaN: open that way); empty: none (an empty array); null: not that */
	static float[] boundsOf(String text){
		String t=text.trim();
		if(t.isEmpty())return new float[0];
		String[] items=t.split(",",-1);
		if(items.length!=6)return null;
		float[] b=new float[6];
		boolean any=false;
		for(int i=0;i<6;i++){
			String x=items[i].trim();
			if(x.isEmpty()){ b[i]=Float.NaN; continue; }
			try{ b[i]=Float.parseFloat(x); }catch(NumberFormatException e){ return null; }
			if(!Float.isFinite(b[i]))return null;
			any=true;
		}
		return any?b:new float[0];
	}
	static String boundsText(float[] b){
		if(b==null)return "";
		StringBuilder t=new StringBuilder();
		for(int i=0;i<6;i++){ if(i>0)t.append(','); if(!Float.isNaN(b[i]))t.append(num(b[i])); }
		return t.toString();
	}
	/** Where following has put it: a world place and turn, the scene drawn again (the stack not changed: worked out afresh on each card) */
	void followPlace(float[] at,float[] turn){
		float[] inv=Math3D.invert(parentWorld());
		position=inv==null?at.clone():Math3D.transformPoint(inv,at[0],at[1],at[2]);
		float[] pr=parentNode()==null?Math3D.quatIdentity():parentNode().worldRotation();
		rotation=Math3D.quatNormalize(Math3D.quatMul(new float[]{-pr[0],-pr[1],-pr[2],pr[3]},turn));
		Scene3DPart part=part();
		if(part!=null){ part.nodeChanged(this); part.changedQuietly(); }
	}

	// ================================================================== saving (inside the scene's <scene3d>)

	/** The <node3d> attributes this version reads (the others are a later version's: kept); what writeXML writes is among them */
	static final java.util.Set<String> ATTRIBUTES=java.util.Set.of(
		"animation","animationBlend","animationLooping","animationSpeed","animationTime","asset","attachBone","bakedFrom","behavior",
		"bendStiffness","bounce","castsShadow","collider","collidesWith","collisionGroup","color","cutout","damping","doubleSided",
		"emissive","emissiveTexture","expression","far","fieldOfView","file","flat","force","friction","fromFile","gaze","handPose",
		"height","id","idleAnimation","innerConeAngle","intensity","joint","jointAxis","jointBreak","jointLimits","jointMotor",
		"jointPoint","jointSpring","jointTo","kind","layer","lightType","mapping","mappingSize","mass","maxSlope","mesh","meshAsset",
		"metallic","name","near","normalTexture","normals","obstacle","occlusionTexture","open","orphanScripts","outerConeAngle",
		"outline","parent","pathFrom3D","physics","pickable","pinned","position","presetPart","pressure","primitive","projection",
		"range","recipe","rightTexture","rotation","roughness","roughnessTexture","scale","shadows","shared","soundRange",
		"soundVolume","specular","spin","stepHeight","stiffness","texture","textureFlow","textureRepeat","textureSmooth","thickness",
		"toonSteps","torque","triangles","trigger","turnSpeed","unlit","uvs","vertices","video","videoInfo","videoLayout","videoLoop",
		"videoPlaying","videoVolume","viewRect","visible","walkAnimation","walkRadius","walkSpeed","walkStride","walkable","wind",
		"shader","shaderColor","shaderParams",
		"followTarget","followDistance","followPitch","followYaw","followOffset","followBehind","followLag","followTurnLag",
		"followLookAhead","followDeadzone","followBounds","followAvoid","followControl","followTurnSpeed","blocksCamera","turnToWalk",
		"followDistanceMax");
	/** What a later HyperZebra wrote in its <node3d> that this one does not know: written back as it was (FORMAT-VERSIONING-SPEC-ja.md) */
	java.util.List<String[]> keptAttrs;
	java.util.List<XmlKeep.Node> keptXml;

	void writeXML(XmlOut w) throws XmlException {
		w.writeStartElement("node3d");
		attr(w,"kind",KIND_NAMES[kind]); attr(w,"id",id); attr(w,"name",name);
		if(soundVolume!=100)attr(w,"soundVolume",num(soundVolume));
		if(soundRange!=20)attr(w,"soundRange",num(soundRange));
		if(parentId!=0)attr(w,"parent",parentId);
		if(behaviorId!=0)attr(w,"behavior",behaviorId); // its template3D (a shared behavior)
		// a background's scene: its own values, not the shown card's
		Object[] b=part()==null?null:part().baseOf(this);
		float[] pos=b==null?position:(float[])b[0],rot=b==null?rotation:(float[])b[1],scl=b==null?scale:(float[])b[2];
		boolean vis=b==null?getVisible():(Boolean)b[3];
		attr(w,"position",exact(pos)); attr(w,"rotation",exact(rot));
		if(scl[0]!=1||scl[1]!=1||scl[2]!=1)attr(w,"scale",exact(scl));
		if(!vis)attr(w,"visible",false);
		if(!shared.isEmpty())attr(w,"shared",String.join(",",shared));
		if(!pickable&&kind!=EMITTER)attr(w,"pickable",false);
		if(!attachBone.isEmpty())attr(w,"attachBone",attachBone);
		if(!partKey.isEmpty())attr(w,"presetPart",partKey); // a part of a preset's model (a room's wall, its lamp's light)
		if(kind==MODEL){
			if(!asset.isEmpty()){ attr(w,"asset",asset); if(!fileName.isEmpty())attr(w,"file",fileName); }
			attr(w,"primitive",primitive);
			if(!recipe.isEmpty())attr(w,"recipe",recipe);
			if(open!=0)attr(w,"open",num(open));
			if(!orphanScripts.isEmpty())attr(w,"orphanScripts",orphanScripts);
			// walking (3D-RPG-SAMPLE-SPEC-ja.md §4.1-4.2): only what differs from the defaults
			if(walkable)attr(w,"walkable",true);
			if(obstacle)attr(w,"obstacle",true);
			if(walkSpeed!=1.4f)attr(w,"walkSpeed",num(walkSpeed));
			if(turnSpeed!=540)attr(w,"turnSpeed",num(turnSpeed));
			if(walkRadius!=0.3f)attr(w,"walkRadius",num(walkRadius));
			if(walkStride!=0)attr(w,"walkStride",num(walkStride));
			if(blocksCamera!=BLOCKS_AUTO)attr(w,"blocksCamera",BLOCKS_NAMES[blocksCamera]);
			if(turnToWalk)attr(w,"turnToWalk",true);
			if(!walkAnimation.isEmpty())attr(w,"walkAnimation",walkAnimation);
			if(!idleAnimation.isEmpty())attr(w,"idleAnimation",idleAnimation);
			if(animationBlend!=0)attr(w,"animationBlend",num(animationBlend));
			if(spin!=0)attr(w,"spin",num(spin));
			if(!pathFrom.isEmpty())attr(w,"pathFrom3D",pathFrom);
			if(isScriptMesh()){
				attr(w,"mesh","script");
				String saved=saveScriptMesh();
				if(!saved.isEmpty())attr(w,"meshAsset",saved);
				else if(scriptMesh().vertexCount()>0){ // no folder to keep it in: the lines themselves
					ScriptMesh sm=scriptMesh();
					attr(w,"vertices",sm.verticesText()); attr(w,"triangles",sm.trianglesText());
					if(sm.normals!=null)attr(w,"normals",sm.normalsText());
					if(sm.uvs!=null)attr(w,"uvs",sm.uvsText());
				}
			}
			attr(w,"color",String.format("#%08X",color));
			attr(w,"metallic",num(metallic)); attr(w,"roughness",num(roughness));
			if((emissive&0xffffff)!=0)attr(w,"emissive",String.format("#%08X",emissive));
			if(unlit)attr(w,"unlit",true);
			if(doubleSided)attr(w,"doubleSided",true);
			if(flat)attr(w,"flat",true);
			if(toonSteps!=0)attr(w,"toonSteps",toonSteps);
			if(!bakedFrom.isEmpty())attr(w,"bakedFrom",bakedFrom);
			shaders.write(w);
			if(!outline.isEmpty())attr(w,"outline",outline);
			if(cutout)attr(w,"cutout",true);
			if(!texture.isEmpty())attr(w,"texture",texture);
			if(!rightTexture.isEmpty())attr(w,"rightTexture",rightTexture);
			if(video!=0){
				attr(w,"video",video);
				if(videoInfo!=null)attr(w,"videoInfo",videoInfo[0]+","+videoInfo[1]+","+videoInfo[2]+","+videoInfo[3]);
				if(videoSideBySide)attr(w,"videoLayout","sideBySide");
				if(!videoPlaying)attr(w,"videoPlaying",false);
				if(!videoLoop)attr(w,"videoLoop",false);
				if(videoVolume!=100)attr(w,"videoVolume",videoVolume);
			}
			if(!normalTexture.isEmpty())attr(w,"normalTexture",normalTexture);
			if(!occlusionTexture.isEmpty())attr(w,"occlusionTexture",occlusionTexture);
			if(!emissiveTexture.isEmpty())attr(w,"emissiveTexture",emissiveTexture);
			if(!textureSmooth)attr(w,"textureSmooth",false);
			if(triplanar){ attr(w,"mapping","triplanar"); if(mappingSize!=2)attr(w,"mappingSize",num(mappingSize)); }
			if(flow!=null)attr(w,"textureFlow",nums(flow));
			if(!roughnessTexture.isEmpty())attr(w,"roughnessTexture",roughnessTexture);
			if(!textureRepeat)attr(w,"textureRepeat",false);
			if(specular>=0)attr(w,"specular",num(specular)+","+num(shininess));
			if(!castsShadow)attr(w,"castsShadow",false);
			if(trigger)attr(w,"trigger",true);
			//the physics settings are kept also while physics is none (read back always: set before physics went on, they were lost)
			if(!physics.equals("none"))attr(w,"physics",physics);
			if(mass!=1)attr(w,"mass",num(mass));
			if(friction!=0.5f)attr(w,"friction",num(friction));
			if(bounce!=0)attr(w,"bounce",num(bounce));
			if(damping!=0.05f)attr(w,"damping",num(damping));
			if(!collider.equals("auto"))attr(w,"collider",collider);
			if(force[0]!=0||force[1]!=0||force[2]!=0)attr(w,"force",exact(force));
			if(torque[0]!=0||torque[1]!=0||torque[2]!=0)attr(w,"torque",exact(torque));
			if(collisionGroup!=1)attr(w,"collisionGroup",Integer.toString(collisionGroup));
			if(collidesWith!=-1)attr(w,"collidesWith",groupsText(collidesWith));
			{ // a character's
				if(stepHeight!=0.3f)attr(w,"stepHeight",num(stepHeight));
				if(maxSlope!=45)attr(w,"maxSlope",num(maxSlope));
			}
			{ // a cloth's or a soft body's
				if(!pinned.isEmpty())attr(w,"pinned",pinned);
				if(stiffness!=1)attr(w,"stiffness",num(stiffness));
				if(bendStiffness!=0.2f)attr(w,"bendStiffness",num(bendStiffness));
				if(pressure!=1)attr(w,"pressure",num(pressure));
				if(thickness!=0.02f)attr(w,"thickness",num(thickness));
				if(wind[0]!=0||wind[1]!=0||wind[2]!=0)attr(w,"wind",exact(wind));
			}
			if(!joint.equals("none")){
				attr(w,"joint",joint);
				if(!jointTo.isEmpty())attr(w,"jointTo",jointTo);
				if(jointPoint!=null)attr(w,"jointPoint",exact(jointPoint));
				if(jointAxis[0]!=0||jointAxis[1]!=1||jointAxis[2]!=0)attr(w,"jointAxis",exact(jointAxis));
				if(jointLimits!=null)attr(w,"jointLimits",exact(jointLimits));
				if(jointMotor!=null)attr(w,"jointMotor",exact(jointMotor));
				if(jointSpring!=null)attr(w,"jointSpring",exact(jointSpring));
				if(jointBreak!=null)attr(w,"jointBreak",exact(jointBreak));
			}
			if(!animation.isEmpty()){ attr(w,"animation",animation); float t=clipTime(); if(t!=0)attr(w,"animationTime",exact(new float[]{t})); }
			if(animationSpeed!=1)attr(w,"animationSpeed",exact(new float[]{animationSpeed}));
			if(animationLooping)attr(w,"animationLooping",true);
			if(!expression.isEmpty())attr(w,"expression",expression);
			if(!handPose.isEmpty())attr(w,"handPose",handPose);
			if(gaze!=null)attr(w,"gaze",exact(gaze));
		}else if(kind==CAMERA){
			if(orthographic){ attr(w,"projection","orthographic"); attr(w,"height",num(orthoHeight)); }
			if(viewRect!=null)attr(w,"viewRect",viewRect[0]+","+viewRect[1]+","+viewRect[2]+","+viewRect[3]);
			if(layer!=0)attr(w,"layer",layer);
			attr(w,"fieldOfView",num(fieldOfView)); attr(w,"near",num(near)); attr(w,"far",num(far));
			if(fromFile)attr(w,"fromFile",true);
			// following (only what is not as a new camera has it: FOLLOW-CAMERA-3D-SPEC-ja.md §6)
			if(!followTarget.isEmpty()){
				String[] ts=followTarget.split("\n");
				attr(w,"followTarget",ts[0]);
				for(int i=1;i<ts.length;i++)attr(w,"followTarget"+(i+1),ts[i]);
			}
			if(followDistance!=5)attr(w,"followDistance",num(followDistance));
			if(!Float.isNaN(followDistanceMax))attr(w,"followDistanceMax",num(followDistanceMax));
			if(followPitch!=20)attr(w,"followPitch",num(followPitch));
			if(followYaw!=0)attr(w,"followYaw",num(followYaw));
			if(followOffset[0]!=0||followOffset[1]!=1||followOffset[2]!=0)attr(w,"followOffset",nums(followOffset));
			if(followBehind!=FollowView3D.NONE)attr(w,"followBehind",FollowView3D.BEHIND_NAMES[followBehind]);
			if(followLag.length!=1||followLag[0]!=0.9f)attr(w,"followLag",nums(followLag));
			if(followTurnLag!=0.96f)attr(w,"followTurnLag",num(followTurnLag));
			if(followLookAhead!=0)attr(w,"followLookAhead",num(followLookAhead));
			if(followDeadzone!=0)attr(w,"followDeadzone",num(followDeadzone));
			if(followBounds!=null)attr(w,"followBounds",boundsText(followBounds));
			if(followAvoid)attr(w,"followAvoid",true);
			if(followControl)attr(w,"followControl",true);
			if(followTurnSpeed[0]!=150||followTurnSpeed[1]!=100)attr(w,"followTurnSpeed",nums(followTurnSpeed));
		}else if(kind==LIGHT){
			attr(w,"lightType",spotLight?"spot":pointLight?"point":"directional");
			if(spotLight){ attr(w,"innerConeAngle",num(innerCone)); attr(w,"outerConeAngle",num(outerCone)); }
			attr(w,"color",String.format("#%08X",lightColor)); attr(w,"intensity",num(intensity));
			if(range>0)attr(w,"range",num(range));
			if(shadows)attr(w,"shadows",true);
			if(fromFile)attr(w,"fromFile",true);
		}
		XmlKeep.writeAttributes(w,keptAttrs); // (a later HyperZebra's: FORMAT-VERSIONING-SPEC-ja.md)
		for(OMaterial3D m:materials.values())m.writeXML(w);
		if(emitter!=null)emitter.writeXML(w);
		writeUserProps(w);
		XmlKeep.write(w,keptXml,null);
		if(scriptList!=null&&!String.join("",scriptList).isEmpty()){ w.writeStartElement("script"); w.writeCharacters(String.join("\n",scriptList)); w.writeEndElement(); }
		w.writeEndElement();
	}
	private static void attr(XmlOut w,String key,Object value) throws XmlException { w.writeAttribute(key,String.valueOf(value)); }

	@SuppressWarnings("unchecked")
	static ONode3D readXML(XmlIn r,OShape scene){
		String k=r.getAttributeValue(null,"kind");
		int kind="camera".equals(k)?CAMERA:"light".equals(k)?LIGHT:"emitter".equals(k)?EMITTER:MODEL;
		ONode3D n=new ONode3D(scene,kind,intAttr(r,"id",0));
		n.name=str(r,"name","");
		n.parentId=intAttr(r,"parent",0);
		n.behaviorId=intAttr(r,"behavior",0);
		n.soundVolume=Math.max(0,Math.min(100,floatAttr(r,"soundVolume",100)));
		n.soundRange=Math.max(Scene3DSound.NEAR,floatAttr(r,"soundRange",20));
		float[] v=numbers(str(r,"position",""));if(v!=null&&v.length==3)n.position=v;
		v=numbers(str(r,"rotation",""));if(v!=null&&v.length==4)n.rotation=Math3D.quatNormalize(v);
		v=numbers(str(r,"scale",""));if(v!=null&&v.length==3)n.scale=v;
		n.setVisibleInternal(!"false".equals(r.getAttributeValue(null,"visible")));
		n.pickable=kind!=EMITTER&&!"false".equals(r.getAttributeValue(null,"pickable"));
		n.attachBone=str(r,"attachBone","");
		n.partKey=str(r,"presetPart","");
		for(String sk:str(r,"shared","").split(","))if(java.util.Arrays.asList(Scene3DCardData.PROPERTIES).contains(sk.trim()))n.shared.add(sk.trim());
		if(kind==MODEL){
			String prim=str(r,"primitive","box 0.5,0.5,0.5"); n.primitive=isPrimitive(prim)?prim:"box 0.5,0.5,0.5";
			// a preset's model (its recipe, read again as written: a recipe no preset makes leaves the primitive) or part
			n.walkable="true".equals(r.getAttributeValue(null,"walkable"));
			n.obstacle="true".equals(r.getAttributeValue(null,"obstacle"));
			n.walkSpeed=floatAttr(r,"walkSpeed",1.4f); if(!(n.walkSpeed>0))n.walkSpeed=1.4f;
			n.turnSpeed=floatAttr(r,"turnSpeed",540); if(!(n.turnSpeed>0))n.turnSpeed=540;
			n.walkRadius=Math.max(0,floatAttr(r,"walkRadius",0.3f));
			n.walkStride=Math.max(0,floatAttr(r,"walkStride",0));
			{ int bc=java.util.Arrays.asList(BLOCKS_NAMES).indexOf(str(r,"blocksCamera","auto")); n.blocksCamera=bc<0?BLOCKS_AUTO:bc; }
			n.turnToWalk="true".equals(r.getAttributeValue(null,"turnToWalk"));
			n.walkAnimation=str(r,"walkAnimation","");
			n.idleAnimation=str(r,"idleAnimation","");
			n.animationBlend=Math.max(0,floatAttr(r,"animationBlend",0));
			String rc=str(r,"recipe","");
			if(!rc.isEmpty()){ Recipe3D rr=Presets3D.recipe(rc,null); if(rr!=null)n.recipe=rr.canonical(); }
			n.open=Math.max(0,Math.min(1,floatAttr(r,"open",0)));
			n.orphanScripts=str(r,"orphanScripts","");
			n.spin=floatAttr(r,"spin",0);
			n.pathFrom=str(r,"pathFrom3D","");
			String asset=str(r,"asset","");
			if(asset.startsWith(Scene3DAssets.FOLDER)&&!asset.contains("..")&&asset.endsWith(".glb")){ n.asset=asset; n.fileName=str(r,"file",""); }
			if("script".equals(r.getAttributeValue(null,"mesh"))){
				String ma=str(r,"meshAsset","");
				if(ma.startsWith(Scene3DAssets.FOLDER)&&!ma.contains("..")&&ma.endsWith(".glb"))n.scriptAsset=ma; // (read when first drawn)
				else{
					n.scriptMesh=new ScriptMesh();
					try{
						n.scriptMesh.setVertices(str(r,"vertices","")); n.scriptMesh.setTriangles(str(r,"triangles",""));
						n.scriptMesh.setNormals(str(r,"normals","")); n.scriptMesh.setUvs(str(r,"uvs",""));
					}catch(xTalkException e){ n.scriptMesh=new ScriptMesh(); }
				}
			}
			n.color=argb(str(r,"color","#FFCCCCCC"),0xffcccccc);
			n.metallic=floatAttr(r,"metallic",0); n.roughness=floatAttr(r,"roughness",0.8f);
			n.emissive=argb(str(r,"emissive","#FF000000"),0xff000000);
			n.unlit="true".equals(r.getAttributeValue(null,"unlit"));
			n.doubleSided="true".equals(r.getAttributeValue(null,"doubleSided"));
			n.flat="true".equals(r.getAttributeValue(null,"flat"));
			n.toonSteps=Math.max(0,Math.min(8,(int)floatAttr(r,"toonSteps",0)));
			n.bakedFrom=str(r,"bakedFrom","");
			n.shaders=Scene3DShaders.read(r);
			{ String ol=str(r,"outline",""); n.outline=Scene3DFigures.outline(ol)==null?"":ol; }
			n.cutout="true".equals(r.getAttributeValue(null,"cutout"));
			String tx=str(r,"texture","");
			if(tx.equals("preset")||tx.startsWith("checker ")||tx.startsWith("noise ")||tx.startsWith(Scene3DAssets.FOLDER)&&!tx.contains(".."))n.texture=tx;
			n.rightTexture=mapAttr(r,"rightTexture");
			n.video=Math.max(0,(int)floatAttr(r,"video",0));
			if(n.video!=0){
				n.videoInfo=Scene3DVideo.info(str(r,"videoInfo",""));
				n.videoSideBySide="sideBySide".equalsIgnoreCase(str(r,"videoLayout",""));
				n.videoPlaying=!"false".equals(r.getAttributeValue(null,"videoPlaying"));
				n.videoLoop=!"false".equals(r.getAttributeValue(null,"videoLoop"));
				n.videoVolume=Math.max(0,Math.min(100,(int)floatAttr(r,"videoVolume",100)));
			}
			n.normalTexture=mapAttr(r,"normalTexture"); n.occlusionTexture=mapAttr(r,"occlusionTexture"); n.emissiveTexture=mapAttr(r,"emissiveTexture");
			n.textureSmooth=!"false".equals(r.getAttributeValue(null,"textureSmooth"));
			n.triplanar="triplanar".equals(r.getAttributeValue(null,"mapping"));
			n.mappingSize=Math.max(0.01f,floatAttr(r,"mappingSize",2));
			{ float[] f=numbers(str(r,"textureFlow","")); n.flow=f!=null&&f.length==2?f:null; }
			n.roughnessTexture=mapAttr(r,"roughnessTexture");
			n.textureRepeat=!"false".equals(r.getAttributeValue(null,"textureRepeat"));
			float[] sp=numbers(str(r,"specular",""));
			if(sp!=null&&sp.length==2){ n.specular=Math.max(0,Math.min(1,sp[0])); n.shininess=Math.max(1,Math.min(1000,sp[1])); }
			n.castsShadow=!"false".equals(r.getAttributeValue(null,"castsShadow"));
			n.trigger="true".equals(r.getAttributeValue(null,"trigger"));
			n.physics=str(r,"physics","none");
			if(!PHYSICS.contains(n.physics))n.physics="none";
			n.mass=Math.max(0.0001f,floatAttr(r,"mass",1));
			n.friction=Math.max(0,floatAttr(r,"friction",0.5f));
			n.bounce=Math.max(0,Math.min(1,floatAttr(r,"bounce",0)));
			n.damping=Math.max(0,floatAttr(r,"damping",0.05f));
			n.collider=str(r,"collider","auto");
			{ float[] f=numbers(str(r,"force","")); if(f!=null&&f.length==3)n.force=f; }
			{ float[] f=numbers(str(r,"torque","")); if(f!=null&&f.length==3)n.torque=f; }
			n.joint=str(r,"joint","none");
			if(!java.util.List.of("fixed","hinge","ball","slider","distance").contains(n.joint))n.joint="none";
			n.jointTo=str(r,"jointTo","");
			{ float[] f=numbers(str(r,"jointPoint","")); if(f!=null&&f.length==3)n.jointPoint=f; }
			{ float[] f=numbers(str(r,"jointAxis","")); if(f!=null&&f.length==3)n.jointAxis=f; }
			{ float[] f=numbers(str(r,"jointLimits","")); if(f!=null&&f.length>=1&&f.length<=3)n.jointLimits=limitsOf(f); }
			{ float[] f=numbers(str(r,"jointMotor","")); if(f!=null&&(f.length==2||f.length==4))n.jointMotor=f; }
			{ float[] f=numbers(str(r,"jointSpring","")); if(f!=null&&f.length==2)n.jointSpring=f; }
			{ float[] f=numbers(str(r,"jointBreak","")); if(f!=null&&f.length==2)n.jointBreak=f; }
			{ float g=floatAttr(r,"collisionGroup",1); n.collisionGroup=g>=1&&g<=32?(int)g:1; }
			try{ n.collidesWith=groupsOf(str(r,"collidesWith","all")); }catch(xTalkException e){ n.collidesWith=-1; }
			n.stepHeight=Math.max(0,floatAttr(r,"stepHeight",0.3f));
			n.maxSlope=Math.max(0,Math.min(89,floatAttr(r,"maxSlope",45)));
			n.pinned=Soft3D.pinnedTextOk(str(r,"pinned",""))?str(r,"pinned",""):"";
			n.stiffness=Math.max(0,Math.min(1,floatAttr(r,"stiffness",1)));
			n.bendStiffness=Math.max(0,Math.min(1,floatAttr(r,"bendStiffness",0.2f)));
			n.pressure=Math.max(0,Math.min(10,floatAttr(r,"pressure",1)));
			n.thickness=Math.max(0.001f,Math.min(1,floatAttr(r,"thickness",0.02f)));
			{ float[] f=numbers(str(r,"wind","")); if(f!=null&&f.length==3)n.wind=f; }
			n.animation=str(r,"animation","");
			n.animationTime=Math.max(0,floatAttr(r,"animationTime",0));
			n.animationSpeed=floatAttr(r,"animationSpeed",1);
			n.animationLooping="true".equals(r.getAttributeValue(null,"animationLooping"));
			n.expression=str(r,"expression",""); n.handPose=str(r,"handPose","");
			{ float[] f=numbers(str(r,"gaze","")); if(f!=null&&f.length==3)n.gaze=f; }
		}else if(kind==CAMERA){
			n.orthographic="orthographic".equals(r.getAttributeValue(null,"projection"));
			n.orthoHeight=floatAttr(r,"height",4); n.fieldOfView=floatAttr(r,"fieldOfView",50);
			n.near=floatAttr(r,"near",0.05f); n.far=floatAttr(r,"far",1000);
			float[] vr=numbers(str(r,"viewRect",""));
			if(vr!=null&&vr.length==4&&vr[2]>vr[0]&&vr[3]>vr[1])n.viewRect=new int[]{(int)vr[0],(int)vr[1],(int)vr[2],(int)vr[3]};
			n.layer=intAttr(r,"layer",0);
			n.fromFile="true".equals(r.getAttributeValue(null,"fromFile"));
			// following (a value this version cannot take: as a new camera has it)
			String ft=str(r,"followTarget","");
			n.followTarget=ft.indexOf('\n')<0&&ft.indexOf('\r')<0?ft.trim():"";
			for(int i=2;!n.followTarget.isEmpty();i++){ // (the others it shows, §3.6)
				String more=str(r,"followTarget"+i,"").trim();
				if(more.isEmpty())break;
				n.followTarget+="\n"+more;
			}
			n.followDistance=Math.max(0,floatAttr(r,"followDistance",5));
			{ float m=floatAttr(r,"followDistanceMax",Float.NaN); n.followDistanceMax=m>=0?Math.max(m,n.followDistance):Float.NaN; }
			n.followPitch=Math.max(-90,Math.min(90,floatAttr(r,"followPitch",20)));
			n.followYaw=floatAttr(r,"followYaw",0);
			{ float[] f=numbers(str(r,"followOffset","")); if(f!=null&&f.length==3)n.followOffset=f; }
			{ int fb=java.util.Arrays.asList(FollowView3D.BEHIND_NAMES).indexOf(str(r,"followBehind","none")); n.followBehind=fb<0?FollowView3D.NONE:fb; }
			{ float[] f=numbers(str(r,"followLag","")); if(f!=null&&f.length>=1&&f.length<=2){ boolean ok=true; for(float x:f)ok&=x>=0&&x<=0.99f; if(ok)n.followLag=f; } }
			n.followTurnLag=Math.max(0,Math.min(0.99f,floatAttr(r,"followTurnLag",0.96f)));
			n.followLookAhead=Math.max(0,floatAttr(r,"followLookAhead",0));
			n.followDeadzone=Math.max(0,floatAttr(r,"followDeadzone",0));
			{ float[] b=boundsOf(str(r,"followBounds","")); n.followBounds=b==null||b.length==0?null:b; }
			n.followAvoid="true".equals(r.getAttributeValue(null,"followAvoid"));
			n.followControl="true".equals(r.getAttributeValue(null,"followControl"));
			{ float[] f=numbers(str(r,"followTurnSpeed","")); if(f!=null&&(f.length==1||f.length==2)&&Float.isFinite(f[0])&&Float.isFinite(f[f.length-1]))n.followTurnSpeed=f.length==2?f:new float[]{f[0],f[0]}; }
		}else if(kind==LIGHT){
			String lt=r.getAttributeValue(null,"lightType");
			n.pointLight="point".equals(lt)||"spot".equals(lt);
			n.spotLight="spot".equals(lt);
			n.innerCone=Math.max(0,Math.min(90,floatAttr(r,"innerConeAngle",0)));
			n.outerCone=Math.max(0.1f,Math.min(90,floatAttr(r,"outerConeAngle",45)));
			n.lightColor=argb(str(r,"color","#FFFFFFFF"),0xffffffff);
			n.intensity=floatAttr(r,"intensity",1); n.range=floatAttr(r,"range",0);
			n.shadows="true".equals(r.getAttributeValue(null,"shadows"));
			n.fromFile="true".equals(r.getAttributeValue(null,"fromFile"));
		}
		n.keptAttrs=XmlKeep.unknownAttributes(r,ATTRIBUTES); // (a later HyperZebra's: written back as they were)
		if(n.keptAttrs!=null){ // (followTarget2, 3, …: the others a camera shows with its followTarget, known here)
			java.util.List<String[]> kept=new java.util.ArrayList<>();
			for(String[] at:n.keptAttrs)if(!at[0].matches("followTarget[0-9]+"))kept.add(at);
			n.keptAttrs=kept.isEmpty()?null:java.util.Collections.unmodifiableList(kept);
		}
		try{
			while(r.hasNext()){
				int e=r.next();
				if(e==XmlIn.START_ELEMENT){
					if(r.getLocalName().equals("script")){
						String script=r.getElementText();
						n.scriptList.clear();
						for(String line:script.split("\n",-1))n.scriptList.add(line);
						n.stringList=new ArrayList[n.scriptList.size()]; n.typeList=new ArrayList[n.scriptList.size()];
					}
					else if(r.getLocalName().equals("userProps"))n.readUserProps(r);
					else if(r.getLocalName().equals("material3d"))OMaterial3D.readXML(r,n);
					else if(r.getLocalName().equals("emitter")&&n.emitter!=null)n.emitter.readXML(r);
					else n.keptXml=XmlKeep.add(n.keptXml,r); // (written by a later HyperZebra: kept and written back)
				}
				else if(e==XmlIn.END_ELEMENT&&r.getLocalName().equals("node3d"))break;
			}
		}catch(Exception ignored){}
		return n;
	}
	private static String str(XmlIn r,String key,String fallback){ String v=r.getAttributeValue(null,key); return v==null?fallback:v; }
	/** A saved texture value (a checker or a picture of the stack's assets/3d), else empty */
	private static String mapAttr(XmlIn r,String key){
		String t=str(r,key,"");
		return t.startsWith("checker ")||t.startsWith("noise ")||t.startsWith(Scene3DAssets.FOLDER)&&!t.contains("..")?t:"";
	}
	private static int intAttr(XmlIn r,String key,int fallback){ try{ return Integer.parseInt(str(r,key,"")); }catch(Exception e){ return fallback; } }
	private static float floatAttr(XmlIn r,String key,float fallback){ try{ float f=Float.parseFloat(str(r,key,"")); return Float.isFinite(f)?f:fallback; }catch(Exception e){ return fallback; } }
	private static int argb(String s,int fallback){ java.awt.Color c=OShape.color(s); return c==null?fallback:c.getRGB(); }
}
