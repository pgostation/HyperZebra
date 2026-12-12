import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The stack's look of its 3D (SHADER-SPEC-ja.md §11): exposure, tone mapping, colour grading, vignette, the ambient light
 * split into what comes from above and below, and the shader nodes use when they choose none. Every renderer applies it the
 * same way ({@link Shading3D#grade}, Shading3DWgsl, Shading3DGlsl): the defaults change no pixel.
 * <p>
 * Held by a stack as text (one name=value a line, only what differs from the defaults), and as one of these, immutable once
 * made, by every Render3DScene drawn for that stack.
 */
final class Look3D {
	static final int TONE_NONE=0,TONE_FILMIC=1;

	final float exposure,contrast,saturation,warmth,vignette;
	final int toneMap;
	/** sRGB RGB */
	final int tint,skyLight,groundLight;
	/** The default shader (Shaders3D: standard, toon, watercolor, rim, gradient, cel …: Shaders3D.canBeDefault) and its parameters / colour (null: its defaults) */
	final int shader;
	final float[] shaderParams;
	final Integer shaderColor;
	/** Two-colour dithering of the finished picture (Dither3D: NONE, ATKINSON, ORDERED), its dot in card pixels, its two colours (sRGB) */
	final int dither,ditherSize,ditherInk,ditherPaper;
	/** Bloom (Post3D): its strength (0: none), threshold (luminance 0..1), radius (card pixels); paper: its strength (0: none) and kind */
	final float bloom,bloomThreshold,bloomRadius,paper;
	final int paperKind;
	/** The preset it was made from, or "custom" */
	final String preset;

	// worked out once: the linear multiplier (exposure × tint × warmth), the hemisphere's linear colours
	final float mulR,mulG,mulB;
	final float skyR,skyG,skyB,groundR,groundG,groundB;
	/** Changes nothing in the colours (the grading can be skipped), and the ambient is flat */
	final boolean plainGrade,plainAmbient;

	static final Look3D DEFAULT=new Builder().build("standard");

	private Look3D(Builder b,String preset){
		exposure=b.exposure; contrast=b.contrast; saturation=b.saturation; warmth=b.warmth; vignette=b.vignette;
		toneMap=b.toneMap; tint=b.tint&0xffffff; skyLight=b.skyLight&0xffffff; groundLight=b.groundLight&0xffffff;
		shader=b.shader; shaderParams=b.shaderParams==null?null:b.shaderParams.clone(); shaderColor=b.shaderColor; this.preset=preset;
		dither=b.dither; ditherSize=b.ditherSize; ditherInk=b.ditherInk&0xffffff; ditherPaper=b.ditherPaper&0xffffff;
		bloom=b.bloom; bloomThreshold=b.bloomThreshold; bloomRadius=b.bloomRadius; paper=b.paper; paperKind=b.paperKind;
		float e=(float)Math.pow(2,exposure);
		float w=warmth;
		mulR=e*lin(tint>>16)*(1+0.12f*w); mulG=e*lin(tint>>8)*(1+0.02f*w); mulB=e*lin(tint)*(1-0.15f*w);
		skyR=lin(skyLight>>16); skyG=lin(skyLight>>8); skyB=lin(skyLight);
		groundR=lin(groundLight>>16); groundG=lin(groundLight>>8); groundB=lin(groundLight);
		plainGrade=exposure==0&&tint==0xffffff&&warmth==0&&toneMap==TONE_NONE&&saturation==1&&contrast==1&&vignette==0;
		plainAmbient=skyLight==0xffffff&&groundLight==0xffffff;
	}
	private static float lin(int c){ return Shading3D.SRGB_TO_LINEAR[c&255]; }

	/** Something to change and build again */
	static final class Builder {
		float exposure=0,contrast=1,saturation=1,warmth=0,vignette=0;
		int toneMap=TONE_NONE,tint=0xffffff,skyLight=0xffffff,groundLight=0xffffff;
		int shader=Shaders3D.STANDARD;
		float[] shaderParams;
		Integer shaderColor;
		int dither=Dither3D.NONE,ditherSize=1,ditherInk=0x000000,ditherPaper=0xffffff;
		float bloom=0,bloomThreshold=BLOOM_THRESHOLD,bloomRadius=BLOOM_RADIUS,paper=0;
		int paperKind=Post3D.WASHI;
		Builder(){}
		Builder(Look3D l){
			exposure=l.exposure; contrast=l.contrast; saturation=l.saturation; warmth=l.warmth; vignette=l.vignette;
			toneMap=l.toneMap; tint=l.tint; skyLight=l.skyLight; groundLight=l.groundLight;
			shader=l.shader; shaderParams=l.shaderParams==null?null:l.shaderParams.clone(); shaderColor=l.shaderColor;
			dither=l.dither; ditherSize=l.ditherSize; ditherInk=l.ditherInk; ditherPaper=l.ditherPaper;
			bloom=l.bloom; bloomThreshold=l.bloomThreshold; bloomRadius=l.bloomRadius; paper=l.paper; paperKind=l.paperKind;
		}
		Look3D build(String preset){ return new Look3D(this,preset); }
	}

	// ================================================================== presets

	static final float BLOOM_THRESHOLD=0.7f,BLOOM_RADIUS=12;
	static final String[] PRESETS={"standard","natural","film","picturebook","watercolor","retro","dusk","night","mono","hypercard"};

	/** A preset's look; null when there is none of that name */
	static Look3D preset(String id){
		Builder b=new Builder();
		switch(id.toLowerCase(Locale.ROOT)){
			case "standard": break;
			case "natural": // soft light from the sky, a little warmth, no blown highlights
				b.toneMap=TONE_FILMIC; b.exposure=0.4f; b.skyLight=0xE6F0FF; b.groundLight=0x8C8070; b.warmth=0.15f; b.saturation=1.05f; break;
			case "film":
				b.toneMap=TONE_FILMIC; b.exposure=0.5f; b.contrast=1.15f; b.saturation=0.9f; b.warmth=0.25f; b.vignette=0.35f;
				b.skyLight=0xDDE6F5; b.groundLight=0x6E6458; break;
			case "picturebook": // toon, bright and saturated
				b.toneMap=TONE_FILMIC; b.exposure=0.6f; b.saturation=1.15f; b.contrast=0.9f; b.skyLight=0xFFFFFF; b.groundLight=0xB4A8C8;
				b.shader=Shaders3D.TOON; break;
			case "watercolor": // watercolour on washi: soft steps, pigment pooled at the edges, lights that glow a little
				b.toneMap=TONE_FILMIC; b.exposure=0.5f; b.saturation=0.95f; b.contrast=0.9f; b.warmth=0.1f; b.skyLight=0xF4F0FF; b.groundLight=0xA898B8;
				b.shader=Shaders3D.WATERCOLOR; b.paper=0.6f; b.bloom=0.8f; b.bloomThreshold=0.75f; break;
			case "retro":
				b.contrast=1.25f; b.saturation=0.75f; b.warmth=0.45f; b.tint=0xFFF0D8; b.vignette=0.5f; break;
			case "dusk":
				b.toneMap=TONE_FILMIC; b.exposure=0.1f; b.warmth=0.4f; b.tint=0xFFEEE4; b.skyLight=0xFFD8C4; b.groundLight=0x4A3C50;
				b.vignette=0.3f; b.shader=Shaders3D.RIM; b.shaderColor=0xFF9A50; b.shaderParams=new float[]{0.6f,3}; break;
			case "night":
				b.toneMap=TONE_FILMIC; b.exposure=-0.6f; b.warmth=-0.6f; b.saturation=0.8f; b.skyLight=0x8FA0D0; b.groundLight=0x202030;
				b.vignette=0.45f; break;
			case "mono":
				b.toneMap=TONE_FILMIC; b.saturation=0; b.contrast=1.2f; b.vignette=0.3f; break;
			case "hypercard": // black and white dots, as a card on a classic Mac (Bill Atkinson's dithering)
				b.toneMap=TONE_FILMIC; b.exposure=0.1f; b.contrast=1.1f; b.skyLight=0xFFFFFF; b.groundLight=0x808080;
				b.dither=Dither3D.ATKINSON; break;
			default: return null;
		}
		return b.build(id.toLowerCase(Locale.ROOT));
	}

	// ================================================================== as text (the stack's <look3d>, the properties)

	/** The names of the stack's properties, lower case, and the text keys they are kept under */
	static final Map<String,String> PROPERTIES=new LinkedHashMap<>();
	static{
		for(String k:new String[]{"exposure","toneMap","contrast","saturation","warmth","tint","vignette","skyLight","groundLight",
				"defaultShader","defaultShaderParams","defaultShaderColor","dither","ditherSize","ditherInk","ditherPaper","bloom","paper"})
			PROPERTIES.put(k.toLowerCase(Locale.ROOT)+"3d",k);
	}

	/** One value as a script reads it (key as kept: exposure, toneMap …) */
	String get(String key){
		switch(key){
			case "exposure": return num(exposure);
			case "toneMap": return toneMap==TONE_FILMIC?"filmic":"none";
			case "contrast": return num(contrast);
			case "saturation": return num(saturation);
			case "warmth": return num(warmth);
			case "tint": return rgb(tint);
			case "vignette": return num(vignette);
			case "skyLight": return rgb(skyLight);
			case "groundLight": return rgb(groundLight);
			case "defaultShader": return Shaders3D.name(shader);
			case "defaultShaderParams": return Shaders3D.paramsText(shader,shaderParams);
			case "defaultShaderColor": return shaderColor==null?"":rgb(shaderColor);
			case "dither": return Dither3D.name(dither);
			case "ditherSize": return Integer.toString(ditherSize);
			case "ditherInk": return rgb(ditherInk);
			case "ditherPaper": return rgb(ditherPaper);
			case "bloom": return bloom==0?"":num(bloom)+","+num(bloomThreshold)+","+num(bloomRadius);
			case "paper": return paper==0?"":num(paper)+","+Post3D.paperName(paperKind);
		}
		return null;
	}

	/** This look with one value changed (empty: its default) */
	Look3D with(String key,String value){
		Builder b=new Builder(this);
		String v=value.trim();
		boolean clear=v.isEmpty();
		switch(key){
			case "exposure": b.exposure=clear?0:clamp(number(key,v),-3,3); break;
			case "toneMap":
				if(clear||v.equalsIgnoreCase("none"))b.toneMap=TONE_NONE;
				else if(v.equalsIgnoreCase("filmic"))b.toneMap=TONE_FILMIC;
				else throw new IllegalArgumentException("toneMap3D is none or filmic");
				break;
			case "contrast": b.contrast=clear?1:clamp(number(key,v),0.5f,2); break;
			case "saturation": b.saturation=clear?1:clamp(number(key,v),0,2); break;
			case "warmth": b.warmth=clear?0:clamp(number(key,v),-1,1); break;
			case "tint": b.tint=clear?0xffffff:colour(key,v); break;
			case "vignette": b.vignette=clear?0:clamp(number(key,v),0,1); break;
			case "skyLight": b.skyLight=clear?0xffffff:colour(key,v); break;
			case "groundLight": b.groundLight=clear?0xffffff:colour(key,v); break;
			case "defaultShader":{
				int s=clear?Shaders3D.STANDARD:Shaders3D.id(v);
				if(s<0||!Shaders3D.canBeDefault(s)){
					java.util.List<String> ok=new java.util.ArrayList<>();
					for(int i=0;i<Shaders3D.NAMES.length;i++)if(Shaders3D.canBeDefault(i))ok.add(Shaders3D.NAMES[i]);
					throw new IllegalArgumentException("defaultShader3D is one of: "+String.join(", ",ok));
				}
				if(s!=b.shader){ b.shaderParams=null; }
				b.shader=s; break;
			}
			case "defaultShaderParams": b.shaderParams=clear?null:Shaders3D.parseParams(b.shader,v); break;
			case "defaultShaderColor": b.shaderColor=clear?null:colour(key,v); break;
			case "dither":{
				int d=clear?Dither3D.NONE:Dither3D.id(v);
				if(d<0)throw new IllegalArgumentException("dither3D is none, atkinson or ordered");
				b.dither=d; break;
			}
			case "ditherSize": b.ditherSize=clear?1:Math.round(clamp(number(key,v),1,8)); break;
			case "ditherInk": b.ditherInk=clear?0x000000:colour(key,v); break;
			case "ditherPaper": b.ditherPaper=clear?0xffffff:colour(key,v); break;
			case "bloom":{ // strength[,threshold[,radius]]
				String[] p=v.split(",");
				b.bloom=clear?0:clamp(number(key,p[0]),0,4);
				b.bloomThreshold=clear||p.length<2||p[1].isBlank()?BLOOM_THRESHOLD:clamp(number(key,p[1]),0,1);
				b.bloomRadius=clear||p.length<3||p[2].isBlank()?BLOOM_RADIUS:clamp(number(key,p[2]),1,64);
				if(p.length>3)throw new IllegalArgumentException("bloom3D is strength,threshold,radius");
				break;
			}
			case "paper":{ // strength[,kind]
				String[] p=v.split(",");
				b.paper=clear?0:clamp(number(key,p[0]),0,1);
				int k=Post3D.WASHI;
				if(!clear&&p.length>1){ k=Post3D.paperId(p[1]); if(k<0)throw new IllegalArgumentException("paper3D's paper is washi, watercolor or canvas"); }
				if(p.length>2)throw new IllegalArgumentException("paper3D is strength,paper");
				b.paperKind=k;
				break;
			}
			default: throw new IllegalArgumentException(key);
		}
		Look3D l=b.build("custom");
		return l.withPresetName();
	}
	/** The preset's name when it is one exactly */
	private Look3D withPresetName(){
		for(String p:PRESETS){ Look3D q=preset(p); if(q.sameAs(this))return new Builder(this).build(p); }
		return this;
	}
	boolean sameAs(Look3D o){
		return exposure==o.exposure&&contrast==o.contrast&&saturation==o.saturation&&warmth==o.warmth&&vignette==o.vignette
			&&toneMap==o.toneMap&&tint==o.tint&&skyLight==o.skyLight&&groundLight==o.groundLight&&shader==o.shader
			&&java.util.Arrays.equals(Shaders3D.params(shader,shaderParams),Shaders3D.params(o.shader,o.shaderParams))
			&&java.util.Objects.equals(shaderColor,o.shaderColor)
			&&dither==o.dither&&ditherSize==o.ditherSize&&ditherInk==o.ditherInk&&ditherPaper==o.ditherPaper
			&&bloom==o.bloom&&bloomThreshold==o.bloomThreshold&&bloomRadius==o.bloomRadius&&paper==o.paper&&paperKind==o.paperKind;
	}

	/** As kept: one key=value a line, only what differs from the defaults (empty: the defaults) */
	String text(){
		StringBuilder sb=new StringBuilder();
		for(String key:PROPERTIES.values()){
			String v=get(key),d=DEFAULT.get(key);
			if(!v.equals(d))sb.append(key).append('=').append(v).append('\n');
		}
		return sb.toString();
	}
	/** From kept text; what it cannot read is left at the default */
	static Look3D parse(String text){
		Look3D l=DEFAULT;
		if(text==null)return l;
		// the shader first: its parameters are read by it
		String[] lines=text.replace("\r\n","\n").replace('\r','\n').split("\n");
		java.util.List<String[]> rest=new java.util.ArrayList<>();
		for(String line:lines){
			int eq=line.indexOf('=');
			if(eq<=0)continue;
			String k=line.substring(0,eq).trim(),v=line.substring(eq+1).trim();
			if(k.equals("defaultShader"))try{ l=l.with(k,v); }catch(RuntimeException e){}
			else rest.add(new String[]{k,v});
		}
		for(String[] kv:rest){
			if(!PROPERTIES.containsValue(kv[0]))continue;
			try{ l=l.with(kv[0],kv[1]); }catch(RuntimeException e){}
		}
		return l;
	}

	static String num(float f){
		if(f==Math.rint(f)&&Math.abs(f)<1e6)return Integer.toString((int)f);
		String s=String.format(Locale.ROOT,"%.4f",f);
		int end=s.length();
		while(end>0&&s.charAt(end-1)=='0')end--;
		if(end>0&&s.charAt(end-1)=='.')end--;
		return s.substring(0,end);
	}
	static String rgb(int c){ return (c>>16&255)+","+(c>>8&255)+","+(c&255); }
	private static float clamp(float v,float lo,float hi){ return Math.max(lo,Math.min(hi,v)); }
	private static float number(String key,String v){
		try{ float f=Float.parseFloat(v.trim()); if(Float.isFinite(f))return f; }catch(NumberFormatException e){}
		throw new IllegalArgumentException(key+"3D needs a number");
	}
	/** r,g,b 0..255 */
	static int colour(String key,String v){
		String[] p=v.split(",");
		if(p.length==3)try{
			int r=Integer.parseInt(p[0].trim()),g=Integer.parseInt(p[1].trim()),b=Integer.parseInt(p[2].trim());
			return Math.max(0,Math.min(255,r))<<16|Math.max(0,Math.min(255,g))<<8|Math.max(0,Math.min(255,b));
		}catch(NumberFormatException e){}
		throw new IllegalArgumentException(key+" needs a colour: red,green,blue from 0 to 255");
	}
}
