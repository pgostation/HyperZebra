import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Material presets (3D-MODELER-SPEC-ja.md §7): a colour, metallic, roughness, see-through and glow, and maybe a made texture
 * (NoiseTexture) that also gives the bumps, set together by one name ({@code set the preset of material3D 1 of model3D
 * "Chair" to "metal/copper"}, a model's own material: {@code materialPreset}). Nothing of the preset itself is saved: setting
 * it writes the values, which the author may change afterwards.
 */
final class MaterialPresets3D {
	private MaterialPresets3D(){}

	/** One preset's values (colours sRGB 0xRRGGBB) */
	static final class Look {
		final String id;
		final int color; final float metallic,roughness,alpha; final int emissive;
		/** a made texture's text after "noise" (empty: none) and whether it gives the normal map too */
		final String texture; final boolean bumps;
		/** leaves and cloth: both sides drawn; leaves' see-through texture: cut out */
		boolean doubleSided,cutout;
		/** drawn in its colour without light (a toon figure's outline) */
		boolean unlit;
		Look(String id,int color,float metallic,float roughness,float alpha,int emissive,String texture,boolean bumps){
			this.id=id; this.color=color; this.metallic=metallic; this.roughness=roughness; this.alpha=alpha; this.emissive=emissive;
			this.texture=texture; this.bumps=bumps;
		}
		/** the texture value ("noise …" canonical, or empty) */
		String textureValue(){
			if(texture.isEmpty())return "";
			Recipe3D r=NoiseTexture.recipe(texture,null);
			return r==null?"":"noise "+r.canonical();
		}
		/** the colour a textured preset multiplies its texture by (white: the texture as it is) */
		int tint(){ return texture.isEmpty()?color:0xffffff; }
	}

	private static final Map<String,Look> LOOKS=new LinkedHashMap<>();
	private static void add(String id,int color,float metallic,float roughness){ add(id,color,metallic,roughness,1,0,"",false); }
	private static void add(String id,int color,float metallic,float roughness,float alpha,int emissive,String texture,boolean bumps){
		LOOKS.put(id,new Look(id,color,metallic,roughness,alpha,emissive,texture,bumps));
	}
	static {
		add("metal/gold",0xFFC35A,1,0.3f);
		add("metal/silver",0xF5F4F0,1,0.25f);
		add("metal/copper",0xF0A078,1,0.35f);
		add("metal/brass",0xE1BE6E,1,0.35f);
		add("metal/chrome",0xF0F0F0,1,0.05f);
		add("metal/iron",0xC4C7C7,1,0.5f,1,0,"metal",true);
		add("metal/rusty",0xFFFFFF,0.4f,0.85f,1,0,"rust",true);
		add("plastic/white",0xF0F0F0,0,0.4f);
		add("plastic/black",0x191919,0,0.35f);
		add("plastic/red",0xC81E1E,0,0.4f);
		add("plastic/blue",0x1E50C8,0,0.4f);
		add("plastic/yellow",0xF0C81E,0,0.4f);
		add("plastic/green",0x28A03C,0,0.4f);
		add("rubber",0x1E1E1E,0,0.95f);
		add("glass",0xE6F0F5,0,0.05f,0.25f,0,"",false);
		add("ceramic",0xF5F3EE,0,0.2f);
		add("wood/light",0xFFFFFF,0,0.7f,1,0,"wood",true);
		add("wood/dark",0xFFFFFF,0,0.6f,1,0,"wood color1 120,72,40, color2 60,34,18",true);
		add("wood/planks",0xFFFFFF,0,0.65f,1,0,"planks",true);
		add("wood/panels",0xFFFFFF,0,0.6f,1,0,"planks boards 6, pieces 1, direction vertical, color1 210,170,120, color2 160,118,72",true);
		add("interior/plaster",0xF2EFE8,0,0.9f);
		add("interior/wallpaper",0xFFFFFF,0,0.85f,1,0,"stripes stripes 12, width 0.5, color1 242,237,226, color2 230,222,207",false);
		add("interior/tiles",0xFFFFFF,0,0.3f,1,0,"tiles",true);
		add("interior/carpet",0xFFFFFF,0,1,1,0,"canvas threads 192, color1 150,60,60, color2 110,40,44",true);
		add("stone/marble",0xFFFFFF,0,0.3f,1,0,"marble",false);
		add("stone/granite",0xFFFFFF,0,0.6f,1,0,"granite",true);
		add("stone/rock",0xFFFFFF,0,0.9f,1,0,"rock",true);
		add("stone/brick",0xFFFFFF,0,0.9f,1,0,"brick",true);
		add("stone/concrete",0xFFFFFF,0,0.95f,1,0,"concrete",true);
		add("stone/cobblestone",0xFFFFFF,0,0.9f,1,0,"cobblestone",true);
		add("ground/grass",0xFFFFFF,0,1,1,0,"grass",true);
		add("ground/dirt",0xFFFFFF,0,1,1,0,"dirt",true);
		add("ground/sand",0xFFFFFF,0,1,1,0,"sand",true);
		add("ground/snow",0xFFFFFF,0,0.8f,1,0,"noise scale 16, octaves 5, contrast 0.4, color1 255,255,255, color2 200,212,228",true);
		add("ground/grid",0xFFFFFF,0,0.9f,1,0,"tiles tiles 2, gap 0.02, color1 150,150,150, color2 150,150,150, gapcolor 70,70,70",false);
		add("ground/asphalt",0xFFFFFF,0,0.9f,1,0,"asphalt",true);
		add("fabric/cloth",0xFFFFFF,0,1,1,0,"canvas",true);
		add("fabric/leather",0xFFFFFF,0,0.6f,1,0,"leather",true);
		add("water",0xFFFFFF,0,0.1f,0.75f,0,"water",true);
		// version 2 (decor, buildings, vehicles): paints, fabrics, nature
		add("paint/red",0xB4141E,0.3f,0.25f); add("paint/blue",0x1E3C96,0.3f,0.25f); add("paint/white",0xEDEDEA,0.3f,0.25f);
		add("paint/black",0x141416,0.3f,0.25f); add("paint/yellow",0xE6B414,0.3f,0.25f); add("paint/green",0x1E6E3C,0.3f,0.25f); add("paint/silver",0xB8BCC2,0.8f,0.3f);
		add("glass/tinted",0x1C2430,0.2f,0.05f,0.6f,0,"",false);
		add("fabric/red",0x9A2A2A,0,0.95f,1,0,"canvas threads 160, color1 170,52,52, color2 130,34,38",true);
		add("fabric/blue",0x2A4A8A,0,0.95f,1,0,"canvas threads 160, color1 60,90,160, color2 40,64,120",true);
		add("fabric/grey",0x8A8A8E,0,0.95f,1,0,"canvas threads 160, color1 150,150,156, color2 112,112,118",true);
		add("fabric/white",0xF0EEE8,0,0.95f,1,0,"canvas threads 160, color1 245,243,238, color2 222,220,214",true);
		add("paper",0xF4F0E4,0,0.9f); add("wax",0xF2EAD0,0,0.6f);
		add("nature/leaves",0x4C8A2E,0,0.85f,1,0,"cells cells 24, edge 0.02, color1 88,150,56, color2 50,100,30",false);
		add("nature/pine",0x2E5E34,0,0.9f,1,0,"cells cells 32, edge 0.02, color1 52,100,58, color2 30,64,38",false);
		add("nature/palm",0x5A9A3A,0,0.8f);
		add("nature/bark",0xFFFFFF,0,0.95f,1,0,"bark",true);
		add("nature/petals-red",0xD2283C,0,0.7f); add("nature/petals-yellow",0xF0C828,0,0.7f); add("nature/petals-white",0xF4F2EE,0,0.7f);
		add("nature/stem",0x3C7A28,0,0.8f); add("nature/mushroom",0xC0281E,0,0.6f);
		add("light/headlight",0xFFFFF0,0,0.2f,1,0xFFF4D0,"",false); add("light/tail",0xC01818,0,0.3f,1,0x900000,"",false);
		add("ceramic/terracotta",0xB4603C,0,0.8f); add("nature/cloud",0xF4F6FA,0,1); add("glow/green",0x30D060,0,0.3f,1,0x20C050,"",false);
		add("roof/tiles",0xFFFFFF,0,0.8f,1,0,"planks boards 14, pieces 5, gap 0.06, color1 176,72,48, color2 132,48,34",true);
		add("roof/slate",0xFFFFFF,0,0.7f,1,0,"planks boards 14, pieces 4, gap 0.06, color1 96,100,108, color2 62,66,74",true);
		add("roof/brown",0xFFFFFF,0,0.8f,1,0,"planks boards 14, pieces 5, gap 0.06, color1 120,80,52, color2 82,54,36",true);
		add("roof/green",0xFFFFFF,0,0.6f,1,0,"planks boards 14, pieces 1, gap 0.04, color1 70,120,96, color2 52,92,72",true);
		add("facade/office",0xFFFFFF,0,0.4f,1,0,"windows",false);
		add("glow/white",0xFFFFFF,0,1,1,0xFFFFFF,"",false);
		add("glow/warm",0xFFD8A0,0,1,1,0xFFB060,"",false);
		add("glow/blue",0xA0C8FF,0,1,1,0x4080FF,"",false);
	}

	private static void both(String id,boolean cutout){ Look l=LOOKS.get(id); l.doubleSided=true; l.cutout=cutout; }

	static { both("nature/leaves",false); both("nature/pine",false); both("nature/palm",false); both("nature/petals-red",false); both("nature/petals-yellow",false); both("nature/petals-white",false); }

	static List<String> ids(){ return List.copyOf(LOOKS.keySet()); }
	/** a preset by its id (case does not matter), or null */
	static Look look(String id){
		if(id==null)return null;
		String key=id.trim().toLowerCase(java.util.Locale.ROOT);
		Look l=LOOKS.get(key);
		return l!=null?l:made(key);
	}

	/** The looks a figure makes for itself (not listed among the presets) */
	private static final Map<String,Look> MADE=new LinkedHashMap<>();
	static {
		MADE.put("figure/eye",new Look("figure/eye",0xF6F6F2,0,0.15f,1,0,"",false));
		MADE.put("figure/pupil",new Look("figure/pupil",0x0C0C0E,0,0.05f,1,0,"",false));
		MADE.put("figure/mouth",new Look("figure/mouth",0x7A2E30,0,0.5f,1,0,"",false));
		MADE.put("figure/nose",new Look("figure/nose",0x222222,0,0.5f,1,0,"",false));
		Look outline=new Look("toon/outline",0x000000,0,1,1,0,"",false);
		outline.unlit=true;
		MADE.put("toon/outline",outline);
	}
	/**
	 * A look made from a colour: "skin r,g,b", "fabric r,g,b", "cloth r,g,b" (thicker), "leather r,g,b", "hair r,g,b",
	 * "fur r,g,b", "plain r,g,b" (an iris, a beak), "figure/iris r,g,b", "figure/brow r,g,b", "figure/skin r,g,b"; a figure's own pieces (figure/eye …, toon/outline); null when it is none
	 */
	private static Look made(String key){
		synchronized(MADE){
			Look l=MADE.get(key);
			if(l!=null)return l;
			int sp=key.indexOf(' ');
			if(sp<0)return null;
			String kind=key.substring(0,sp);
			float rough;
			switch(kind){
				case "skin": rough=0.55f; break;
				case "fabric": rough=0.95f; break;
				case "cloth": rough=0.85f; break;
				case "leather": rough=0.5f; break;
				case "hair": rough=0.6f; break;
				case "fur": rough=0.9f; break;
				case "plain": rough=0.35f; break;
				case "figure/iris": rough=0.12f; break; // (as "plain" and "hair", without an outline)
				case "figure/brow": rough=0.8f; break;
				case "figure/skin": rough=0.55f; break;
				default: return null;
			}
			String[] c=key.substring(sp+1).replace(" ","").split(",");
			if(c.length!=3)return null;
			int rgb;
			try{ rgb=clamp(c[0])<<16|clamp(c[1])<<8|clamp(c[2]); }catch(NumberFormatException e){ return null; }
			l=new Look(kind+" "+(rgb>>16&255)+","+(rgb>>8&255)+","+(rgb&255),rgb,0,rough,1,0,"",false);
			if(MADE.size()>512)MADE.clear(); // (a cache: a recipe makes the same text again)
			MADE.put(key,l);
			return l;
		}
	}
	private static int clamp(String v){ return Math.max(0,Math.min(255,Integer.parseInt(v.trim()))); }
}
