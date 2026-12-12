/**
 * The stack's look of its 3D as properties of the stack (SHADER-SPEC-ja.md §11): look3D (a preset), exposure3D, toneMap3D,
 * contrast3D, saturation3D, warmth3D, tint3D, vignette3D, skyLight3D, groundLight3D, defaultShader3D,
 * defaultShaderParams3D, defaultShaderColor3D, dither3D…, bloom3D, paper3D. Setting one draws the current card's 3D again at once.
 */
public final class Scene3DLook {
	private Scene3DLook(){}

	/** The property names (lower case) */
	public static final java.util.Set<String> NAMES;
	static{
		java.util.Set<String> n=new java.util.LinkedHashSet<>();
		n.add("look3d");
		n.addAll(Look3D.PROPERTIES.keySet());
		NAMES=java.util.Collections.unmodifiableSet(n);
	}

	/** One of the stack's look properties, or null when p is not one */
	public static String property(OStack st,String p){
		if(!NAMES.contains(p))return null;
		Look3D l=st.look3D;
		if(p.equals("look3d"))return l.preset;
		return l.get(Look3D.PROPERTIES.get(p));
	}

	/** Sets one; false when p is not one of them */
	public static boolean setProperty(OStack st,String p,String value) throws xTalkException {
		if(!NAMES.contains(p))return false;
		Look3D l;
		if(p.equals("look3d")){
			String v=value.trim();
			l=Look3D.preset(v.isEmpty()?"standard":v);
			if(l==null)throw new xTalkException("No such look: {0}. Use one of: {1}",v,String.join(", ",Look3D.PRESETS));
		}else{
			try{ l=st.look3D.with(Look3D.PROPERTIES.get(p),value); }
			catch(IllegalArgumentException e){ throw new xTalkException(e.getMessage()); }
		}
		set(st,l);
		return true;
	}

	/** The stack's look now this one: kept with the stack, and the current card's 3D drawn again */
	public static void set(OStack st,Look3D l){
		if(st.look3D.sameAs(l)&&st.look3D.preset.equals(l.preset))return;
		st.look3D=l;
		st.changed=true;
		redraw(st);
	}

	/** The current card's 3D (its space, its background's, every scene3D on them) drawn again */
	static void redraw(OStack st){
		OCard cd=st==null?null:st.curCard;
		if(cd==null)return;
		for(OCardBase owner:new OCardBase[]{cd,cd.bg}){
			if(owner==null)continue;
			Scene3DPart w=Scene3DWorld.of(owner,false);
			if(w!=null){ w.revision++; w.repaint(); }
			if(owner.shapeList!=null)for(OShape s:owner.shapeList)if(s.scene3d!=null){ s.scene3d.revision++; s.scene3d.repaint(); }
		}
	}

	// ================================================================== for the 3D look window (ui)

	public static String[] presets(){ return Look3D.PRESETS.clone(); }
	public static String[] defaultShaders(){
		java.util.List<String> l=new java.util.ArrayList<>();
		for(int i=0;i<Shaders3D.NAMES.length;i++)if(Shaders3D.canBeDefault(i))l.add(Shaders3D.NAMES[i]);
		return l.toArray(new String[0]);
	}
	/** The value of one setting (key as kept: exposure, toneMap, …) */
	public static String get(OStack st,String key){ return st.look3D.get(key); }
	/** One setting changed; an error message, or null */
	public static String change(OStack st,String key,String value){
		try{ set(st,st.look3D.with(key,value)); return null; }
		catch(IllegalArgumentException e){ return e.getMessage(); }
	}
	public static void preset(OStack st,String id){ Look3D l=Look3D.preset(id); if(l!=null)set(st,l); }
	public static String presetOf(OStack st){ return st.look3D.preset; }
	/** The whole look as text, and back (undo, Revert) */
	public static String text(OStack st){ return st.look3D.text(); }
	public static void restore(OStack st,String text){ set(st,Look3D.parse(text)); }
	/** A shader's parameter names, defaults and ranges (min, max, step), for the window */
	public static String[] paramNames(String shader){ int id=Shaders3D.id(shader); return id<0?new String[0]:Shaders3D.PARAMS[id].clone(); }
	public static float[] paramDefaults(String shader){ int id=Shaders3D.id(shader); return id<0?new float[0]:Shaders3D.DEFAULTS[id].clone(); }
	public static float[][] paramRanges(String shader){ int id=Shaders3D.id(shader); return id<0?new float[0][]:Shaders3D.RANGES[id]; }
	public static boolean hasColour(String shader){ int id=Shaders3D.id(shader); return id>=0&&Shaders3D.COLOURS[id]>=0; }
	/** The name its colour parameter has (shadow, color …; null: none) */
	public static String colourName(String shader){ int id=Shaders3D.id(shader); return id<0?null:Shaders3D.COLOUR_NAMES[id]; }
	public static String[] shaders(){ return Shaders3D.NAMES.clone(); }
	/** The same for a shader that may be the stack's own (H2): the built-in ones, then the stack's */
	public static String[] shaders(OStack st){ return Scene3DShaders.names(st).toArray(new String[0]); }
	/** The Shaders3D id that name draws with in that stack (-1: none) */
	static int shaderId(OStack st,String shader){
		int id=Shaders3D.id(shader);
		if(id>=0)return id;
		StackShaders3D s=StackShaders3D.peek(st);
		id=s==null?-1:s.id(shader);
		return id>=0&&Shaders3D.graph(id)!=null?id:-1;
	}
	public static boolean isOwnShader(OStack st,String shader){ return Shaders3D.id(shader)<0&&shaderId(st,shader)>=0; }
	public static String[] paramNames(OStack st,String shader){ int id=shaderId(st,shader); return id<0?new String[0]:Shaders3D.paramNames(id).clone(); }
	public static float[] paramDefaults(OStack st,String shader){ int id=shaderId(st,shader); return id<0?new float[0]:Shaders3D.defaults(id).clone(); }
	public static float[][] paramRanges(OStack st,String shader){ int id=shaderId(st,shader); return id<0?new float[0][]:Shaders3D.ranges(id); }
	public static boolean hasColour(OStack st,String shader){ int id=shaderId(st,shader); return id>=0&&Shaders3D.defaultColour(id)>=0; }
	public static String colourName(OStack st,String shader){ int id=shaderId(st,shader); return id<0?null:Shaders3D.colourName(id); }
	public static String[] dithers(){ return Dither3D.NAMES.clone(); }
	public static String[] papers(){ return Post3D.PAPERS.clone(); }
}
